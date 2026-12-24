package dev.tsnetandroid

/** Snapshot of the embedded node's state, parsed from the Go bridge. */
data class TsnetStatus(
    /** True when the node object exists (not necessarily connected). */
    val running: Boolean,
    /**
     * Backend state as reported by Tailscale: "Stopped", "Starting",
     * "NeedsLogin", "NeedsMachineAuth", "Running", "Error", ...
     * The node is usable for requests when this is "Running".
     */
    val state: String,
    /** Browser login URL while [state] is "NeedsLogin"; empty otherwise. */
    val authUrl: String,
    /** Tailscale IPs assigned to this node (100.x / fd7a:...), once known. */
    val ips: List<String>,
    /** MagicDNS name of this node, e.g. "my-app.tailnet.ts.net". */
    val dnsName: String,
    /** Device name as registered in the tailnet. */
    val hostname: String,
    /** Most recent log line from the Go side, for diagnostics. */
    val lastLog: String,
    /** Last error, if any. */
    val error: String,
    /** How many peers the current netmap knows about. */
    val peerCount: Int = 0,
    /** Whether control considers this node online. */
    val selfOnline: Boolean = false,
    /**
     * Netmap has arrived (Running + self online or a known peer).
     * Requests before this can race MagicDNS setup; see
     * [TsnetClient.awaitReady].
     */
    val ready: Boolean = false,
    /** Tags on this node, e.g. ["tag:gallery"]; empty = personal device. */
    val tags: List<String> = emptyList(),
    /** Owning account login name; empty for a tagged node. */
    val loginName: String = "",
) {
    val isConnected: Boolean get() = state == "Running"
    val needsLogin: Boolean get() = state == "NeedsLogin" && authUrl.isNotEmpty()

    companion object {
        val STOPPED = TsnetStatus(
            running = false, state = "Stopped", authUrl = "", ips = emptyList(),
            dnsName = "", hostname = "", lastLog = "", error = "",
        )
    }
}

/** Result of an HTTP request made through the tailnet. */
data class HttpResult(
    /** HTTP status code, or 0 when the request never completed. */
    val status: Int,
    /** Response body as text (capped at 4 MiB by the Go bridge). */
    val body: String,
    /** Transport error message; empty when an HTTP response was received. */
    val error: String = "",
) {
    val isSuccess: Boolean get() = error.isEmpty() && status in 200..299
}

/** Thrown for bridge-level failures (start/stop/binary fetch/stream). */
class TsnetException(message: String, cause: Throwable? = null) :
    RuntimeException(message, cause)
