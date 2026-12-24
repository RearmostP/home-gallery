package dev.tsnetandroid

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import tsnetandroid.StreamCallback
import tsnetandroid.Tsnetandroid
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

/**
 * An embedded Tailscale node (tsnet) living inside your app.
 *
 * The node joins a tailnet as its own device and can make HTTP requests to
 * tailnet hosts (MagicDNS names, 100.x addresses, Tailscale Serve HTTPS)
 * through its own dialer. It does not create a VPN interface and does not
 * change device routing, so it coexists with the official Tailscale app.
 *
 * Typical use:
 * ```
 * val client = TsnetClient(context, TsnetClient.Config(hostname = "my-app"))
 * client.start()                       // or start(authKey = "tskey-auth-...")
 * client.statusFlow().collect { status ->
 *     if (status.needsLogin) openInBrowser(status.authUrl)
 *     if (status.isConnected) { /* ready */ }
 * }
 * val result = client.fetch("https://my-server.tailnet.ts.net/api/status")
 * ```
 *
 * Only one node can run per process (the Go bridge holds a singleton);
 * create one client and share it. All suspend functions are main-safe.
 */
class TsnetClient(
    context: Context,
    private val config: Config = Config(),
) {
    data class Config(
        /** Device name shown in the tailnet admin console. */
        val hostname: String = "android-app",
        /**
         * Directory holding node state (keys, login session). Defaults to
         * `filesDir/tsnet`. Reusing the same directory keeps the node
         * logged in as the same device across launches.
         */
        val stateDir: File? = null,
        /** Writable scratch dir for tsnet logs/temp files. Defaults to cacheDir. */
        val cacheDir: File? = null,
        /** Coordination server URL, e.g. for Headscale. Empty = Tailscale. */
        val controlUrl: String = "",
        /** Ephemeral nodes are removed from the tailnet after disconnecting. */
        val ephemeral: Boolean = false,
        /**
         * Keep the node alive in the background with a foreground service
         * (and its mandatory notification) while started.
         */
        val foregroundService: Boolean = false,
        /** Notification title when [foregroundService] is on. */
        val notificationTitle: String = "Tailscale",
        /** Notification text when [foregroundService] is on. */
        val notificationText: String = "Embedded Tailscale node is running",
        /**
         * Tags to advertise, e.g. ["tag:gallery"]. Use with a tagged
         * auth key on a fresh state dir so the node joins as a tagged
         * device, not as the key owner's personal device.
         */
        val advertiseTags: List<String> = emptyList(),
    )

    private val appContext: Context = context.applicationContext
    private val lifecycleMutex = Mutex()
    private val androidNetwork = AndroidNetwork(appContext)

    /**
     * Set once the netmap is known to have arrived; reset on start/stop
     * and on default-network changes so the next request re-waits
     * briefly instead of racing setup/rebind.
     */
    private val readyOnce = AtomicBoolean(false)

    /** True when the node object exists (not necessarily connected). */
    val isRunning: Boolean
        get() = runCatching { Tsnetandroid.isRunning() }.getOrDefault(false)

    /**
     * Starts the node and returns as soon as it is initializing; watch
     * [status]/[statusFlow] for progress.
     *
     * @param authKey optional Tailscale auth key. When null/empty and no
     *   saved login exists, [TsnetStatus.authUrl] will carry a browser
     *   login URL. **An auth key joins the tailnet of the account that
     *   created it** — the node appears as that account's device, with
     *   that account's ACLs, unless the key is tagged and
     *   [Config.advertiseTags] names the tag. Never ship a personal auth
     *   key in an app you distribute; prefer browser login or a per-user
     *   key.
     *
     *   An auth key only takes effect on a fresh state dir: if saved
     *   state already holds a login, tsnet reuses that identity and
     *   ignores the key, and if the node is already running this call
     *   returns without doing anything. To switch login method, call
     *   [logout], [stop], delete the state dir, then start again.
     */
    suspend fun start(authKey: String? = null) {
        lifecycleMutex.withLock {
            if (isRunning) return
            withContext(Dispatchers.IO) {
                val cache = config.cacheDir ?: appContext.cacheDir
                val state = config.stateDir ?: File(appContext.filesDir, "tsnet")
                runBridge("configure Android network") {
                    // Must happen before Start: registers the interface
                    // snapshot getter and points TS_LOGS_DIR/TMPDIR at the
                    // app sandbox.
                    Tsnetandroid.configureAndroidNetwork(
                        androidNetwork, cache.absolutePath,
                    )
                }
                runBridge("start tsnet") {
                    Tsnetandroid.startWithTags(
                        state.absolutePath,
                        config.hostname,
                        authKey?.trim().orEmpty(),
                        config.controlUrl.trim(),
                        config.ephemeral,
                        config.advertiseTags.joinToString(","),
                    )
                }
            }
            readyOnce.set(false)
            // Wi-Fi <-> cellular handover: update netmon's default
            // route and force a magicsock rebind/restun in the bridge,
            // instead of waiting for a socket write to fail.
            androidNetwork.startWatching { route ->
                readyOnce.set(false)
                Thread {
                    runCatching {
                        Tsnetandroid.notifyNetworkChange(
                            route.interfaceName, route.gateway,
                        )
                    }
                }.start()
            }
            if (config.foregroundService) {
                TsnetForegroundService.start(
                    appContext, config.notificationTitle, config.notificationText,
                )
            }
        }
    }

    /** Stops the node and cancels in-flight streams. Safe to call when stopped. */
    suspend fun stop() {
        lifecycleMutex.withLock {
            androidNetwork.stopWatching()
            readyOnce.set(false)
            withContext(Dispatchers.IO) {
                runCatching { Tsnetandroid.stop() }
            }
            if (config.foregroundService) {
                TsnetForegroundService.stop(appContext)
            }
        }
    }

    /**
     * Deregisters the node from the tailnet (best effort). Call before
     * [stop] on a real disconnect or login-method switch, then delete
     * the state dir, so the previous identity cannot come back.
     */
    suspend fun logout() {
        withContext(Dispatchers.IO) {
            runCatching { Tsnetandroid.logout() }
        }
    }

    /** One-shot status snapshot. */
    suspend fun status(): TsnetStatus = withContext(Dispatchers.IO) {
        parseStatus(runCatching { Tsnetandroid.status() }.getOrDefault(""))
    }

    /**
     * Polls [status] every [intervalMs] and emits each snapshot. Collect
     * this to drive a connect screen: open [TsnetStatus.authUrl] in the
     * browser when it appears, enable your UI when
     * [TsnetStatus.isConnected] becomes true.
     */
    fun statusFlow(intervalMs: Long = 1_000): Flow<TsnetStatus> = flow {
        while (true) {
            emit(status())
            delay(intervalMs)
        }
    }.flowOn(Dispatchers.IO)

    /**
     * Waits until the netmap has arrived ([TsnetStatus.ready]: backend
     * Running and self online or a peer known), up to [timeoutMs].
     * Returns the last status seen either way — check `ready` on it.
     *
     * "Running" alone is not enough: a request issued the moment the
     * backend flips to Running can race MagicDNS/netmap setup and fail
     * spuriously. Request methods call this automatically before the
     * first request after start (and after a network handover); call it
     * yourself when you need readiness for something else.
     *
     * Returns immediately when stopped or waiting for login — there is
     * no netmap to wait for until the user signs in.
     */
    suspend fun awaitReady(timeoutMs: Long = 15_000): TsnetStatus {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (true) {
            val st = status()
            if (st.ready) {
                readyOnce.set(true)
                return st
            }
            if (!st.running || st.needsLogin ||
                System.currentTimeMillis() >= deadline
            ) {
                return st
            }
            delay(250)
        }
    }

    /**
     * Best-effort readiness gate before a request: waits for the netmap
     * once per start/handover, then never again until reset. On timeout
     * the request proceeds anyway and reports its own error, preserving
     * the previous failure behavior.
     */
    private suspend fun ensureReadyBeforeRequest() {
        if (readyOnce.get() || !isRunning) return
        awaitReady()
    }

    /**
     * HTTP GET through the tailnet only (never the device network).
     * [url] may use a MagicDNS name or a 100.x address.
     */
    suspend fun fetch(url: String): HttpResult {
        ensureReadyBeforeRequest()
        return withContext(Dispatchers.IO) {
        parseResult(runCatching { Tsnetandroid.fetch(url) }
            .getOrElse { errorJson(it) })
        }
    }

    /**
     * HTTP request of any method through the tailnet.
     * [body] defaults to a JSON content type when non-empty and no
     * Content-Type header is given.
     */
    suspend fun request(
        method: String,
        url: String,
        headers: Map<String, String> = emptyMap(),
        body: String = "",
        timeoutSec: Int = 60,
    ): HttpResult = run {
        ensureReadyBeforeRequest()
        withContext(Dispatchers.IO) {
        parseResult(runCatching {
            Tsnetandroid.request(
                method, url, headersJson(headers), body, timeoutSec.toLong(),
            )
        }.getOrElse { errorJson(it) })
        }
    }

    /**
     * Like [request] but the request body is raw bytes, for binary
     * uploads (photos, files) without base64 inflation. Set
     * Content-Type via [headers].
     */
    suspend fun requestBytes(
        method: String,
        url: String,
        headers: Map<String, String> = emptyMap(),
        body: ByteArray,
        timeoutSec: Int = 60,
    ): HttpResult = run {
        ensureReadyBeforeRequest()
        withContext(Dispatchers.IO) {
        parseResult(runCatching {
            Tsnetandroid.requestBytes(
                method, url, headersJson(headers), body, timeoutSec.toLong(),
            )
        }.getOrElse { errorJson(it) })
        }
    }

    /**
     * Like [request] but returns the raw body bytes (images, files).
     * Throws [TsnetException] on transport errors and non-2xx responses.
     */
    suspend fun fetchBytes(
        method: String = "GET",
        url: String,
        headers: Map<String, String> = emptyMap(),
        body: String = "",
        timeoutSec: Int = 120,
    ): ByteArray = run {
        ensureReadyBeforeRequest()
        withContext(Dispatchers.IO) {
        try {
            Tsnetandroid.fetchBytes(
                method, url, headersJson(headers), body, timeoutSec.toLong(),
            )
        } catch (e: Exception) {
            throw TsnetException(e.message ?: "fetchBytes failed", e)
        }
        }
    }

    /**
     * Streaming HTTP request: emits response lines as they arrive
     * (Server-Sent Events / line-delimited bodies). Cancelling collection
     * aborts the request. Non-2xx responses fail the flow with
     * [TsnetException]. Several streams may run concurrently.
     */
    fun stream(
        method: String = "POST",
        url: String,
        headers: Map<String, String> = emptyMap(),
        body: String = "",
    ): Flow<String> = callbackFlow {
        val id = UUID.randomUUID().toString()
        val cancelled = AtomicBoolean(false)
        val callback = object : StreamCallback {
            override fun onChunk(chunk: String) {
                trySend(chunk)
            }

            override fun onDone(status: Long) {
                close()
            }

            override fun onError(message: String) {
                // A deliberate cancel surfaces as a context error; swallow it.
                if (cancelled.get()) close()
                else close(TsnetException(message))
            }
        }
        // StreamRequest blocks until the response ends: run it off-thread.
        val job = CoroutineScope(Dispatchers.IO).launch {
            ensureReadyBeforeRequest()
            runCatching {
                Tsnetandroid.streamRequest(
                    id, method, url, headersJson(headers), body, callback,
                )
            }.onFailure {
                if (!cancelled.get()) {
                    close(TsnetException(it.message ?: "stream failed", it))
                }
            }
        }
        awaitClose {
            cancelled.set(true)
            runCatching { Tsnetandroid.cancelStream(id) }
            job.cancel()
        }
    }

    // -- internals ---------------------------------------------------------

    private inline fun runBridge(what: String, block: () -> Unit) {
        try {
            block()
        } catch (e: Exception) {
            throw TsnetException("Failed to $what: ${e.message}", e)
        }
    }

    private fun headersJson(headers: Map<String, String>): String =
        if (headers.isEmpty()) ""
        else JSONObject().apply { headers.forEach { (k, v) -> put(k, v) } }.toString()

    private fun errorJson(e: Throwable): String =
        JSONObject().put("error", e.message ?: "request failed").toString()

    private fun parseResult(json: String): HttpResult {
        val obj = runCatching { JSONObject(json) }.getOrNull()
            ?: return HttpResult(0, "", "invalid bridge response")
        return HttpResult(
            status = obj.optInt("status"),
            body = obj.optString("body"),
            error = obj.optString("error"),
        )
    }

    private fun parseStatus(json: String): TsnetStatus {
        val obj = runCatching { JSONObject(json) }.getOrNull()
            ?: return TsnetStatus.STOPPED
        val ipsArray: JSONArray? = obj.optJSONArray("ips")
        val ips = if (ipsArray == null) emptyList()
        else List(ipsArray.length()) { ipsArray.optString(it) }
        return TsnetStatus(
            running = obj.optBoolean("running"),
            state = obj.optString("state", "Stopped"),
            authUrl = obj.optString("authURL"),
            ips = ips,
            dnsName = obj.optString("dnsName"),
            hostname = obj.optString("hostname"),
            lastLog = obj.optString("lastLog"),
            error = obj.optString("error"),
            peerCount = obj.optInt("peerCount"),
            selfOnline = obj.optBoolean("selfOnline"),
            ready = obj.optBoolean("ready"),
            tags = obj.optJSONArray("tags")?.let { arr ->
                List(arr.length()) { arr.optString(it) }
            } ?: emptyList(),
            loginName = obj.optString("loginName"),
        )
    }
}
