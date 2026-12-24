package dev.tsnetandroid

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import tsnetandroid.NetworkSource
import java.net.NetworkInterface

/**
 * Supplies network-interface snapshots to the Go bridge, and watches for
 * default-network changes.
 *
 * Android denies app UIDs access to NETLINK_ROUTE, so Go's net.Interfaces
 * fails with "netlinkrib: permission denied" inside an app sandbox. tsnet
 * therefore needs the interface list from Android itself: this class reads
 * it from [ConnectivityManager] on every call and returns it as the JSON
 * shape the bridge decodes:
 *
 *     {"default":"wlan0","interfaces":[
 *       {"name":"wlan0","index":12,"mtu":1500,"addresses":["192.168.1.5/24"]}]}
 *
 * This mirrors the mechanism the official Tailscale Android app uses.
 *
 * Snapshots alone are polling-shaped: tsnet only re-reads them when it
 * asks, so a Wi-Fi <-> cellular handover could leave WireGuard sockets
 * bound to the old interface until a write failed. [startWatching]
 * therefore registers a [ConnectivityManager.NetworkCallback]; when the
 * default route interface or gateway actually changes, [onDefaultRouteChanged]
 * fires so the bridge can update netmon and force a rebind/restun.
 */
internal class AndroidNetwork(context: Context) : NetworkSource {

    private val connectivity: ConnectivityManager? =
        context.applicationContext.getSystemService(ConnectivityManager::class.java)

    /** Default route interface name + gateway IP (either may be empty). */
    data class DefaultRoute(val interfaceName: String, val gateway: String)

    // allNetworks is deprecated but still the simplest way to enumerate
    // every interface (Wi-Fi, cellular, VPN) in one snapshot.
    @Suppress("DEPRECATION")
    override fun snapshot(): String {
        val cm = connectivity ?: return EMPTY
        return runCatching {
            val interfaces = JSONArray()
            val seen = mutableSetOf<String>()
            // Active network first, then the rest, de-duplicated by name.
            for (network in listOfNotNull(cm.activeNetwork) + cm.allNetworks) {
                val props = cm.getLinkProperties(network) ?: continue
                val name = props.interfaceName ?: continue
                if (!seen.add(name)) continue
                val addresses = JSONArray()
                for (link in props.linkAddresses) {
                    // Strip any IPv6 zone id ("%wlan0"); Go wants a prefix.
                    val host = link.address.hostAddress?.substringBefore('%')
                        ?: continue
                    addresses.put("$host/${link.prefixLength}")
                }
                interfaces.put(JSONObject().apply {
                    put("name", name)
                    put("index", interfaceIndex(name))
                    put("mtu", props.mtu)
                    put("addresses", addresses)
                })
            }
            JSONObject()
                .put("default", defaultRoute().interfaceName)
                .put("interfaces", interfaces)
                .toString()
        }.getOrDefault(EMPTY)
    }

    /**
     * The underlying default route: first non-VPN internet network
     * (Wi-Fi/cellular/ethernet), so an official Tailscale VPN tunnel
     * never masquerades as the physical default route. Falls back to
     * the active network when nothing better exists.
     */
    @Suppress("DEPRECATION")
    fun defaultRoute(): DefaultRoute {
        val cm = connectivity ?: return DefaultRoute("", "")
        return runCatching {
            val candidates = (listOfNotNull(cm.activeNetwork) + cm.allNetworks)
                .distinct()
            val physical = candidates.firstOrNull { network ->
                val caps = cm.getNetworkCapabilities(network) ?: return@firstOrNull false
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                    caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            }
            val chosen = physical ?: cm.activeNetwork
            val props = chosen?.let(cm::getLinkProperties)
                ?: return DefaultRoute("", "")
            DefaultRoute(props.interfaceName.orEmpty(), gatewayOf(props))
        }.getOrDefault(DefaultRoute("", ""))
    }

    private fun gatewayOf(props: LinkProperties): String =
        props.routes.firstOrNull { it.isDefaultRoute && it.gateway != null }
            ?.gateway?.hostAddress?.substringBefore('%').orEmpty()

    private fun interfaceIndex(name: String): Int =
        runCatching { NetworkInterface.getByName(name)?.index }.getOrNull() ?: 0

    // -- default-network watching -----------------------------------------

    private var callback: ConnectivityManager.NetworkCallback? = null
    private var lastRoute: DefaultRoute? = null
    private val handler = Handler(Looper.getMainLooper())
    private var pendingCheck: Runnable? = null

    /**
     * Starts watching for default-route changes. [onDefaultRouteChanged]
     * is called (debounced, on the main thread) only when the interface
     * name or gateway actually changes — not for the initial state and
     * not for unrelated capability churn. Safe to call repeatedly.
     */
    fun startWatching(onDefaultRouteChanged: (DefaultRoute) -> Unit) {
        val cm = connectivity ?: return
        if (callback != null) return
        lastRoute = defaultRoute()
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) = scheduleCheck(onDefaultRouteChanged)
            override fun onLost(network: Network) = scheduleCheck(onDefaultRouteChanged)
            override fun onLinkPropertiesChanged(network: Network, props: LinkProperties) =
                scheduleCheck(onDefaultRouteChanged)
            override fun onCapabilitiesChanged(
                network: Network,
                caps: NetworkCapabilities,
            ) = scheduleCheck(onDefaultRouteChanged)
        }
        callback = cb
        // Physical networks only: the embedded node rides the device's
        // real connection, and a VPN tunnel appearing/disappearing is
        // not a handover for it.
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .build()
        runCatching { cm.registerNetworkCallback(request, cb) }
            .onFailure { callback = null }
    }

    fun stopWatching() {
        val cm = connectivity
        val cb = callback
        callback = null
        pendingCheck?.let(handler::removeCallbacks)
        pendingCheck = null
        if (cm != null && cb != null) {
            runCatching { cm.unregisterNetworkCallback(cb) }
        }
    }

    /** Coalesces the burst of callbacks a handover produces. */
    private fun scheduleCheck(onDefaultRouteChanged: (DefaultRoute) -> Unit) {
        pendingCheck?.let(handler::removeCallbacks)
        val check = Runnable {
            pendingCheck = null
            val now = defaultRoute()
            if (now != lastRoute) {
                lastRoute = now
                onDefaultRouteChanged(now)
            }
        }
        pendingCheck = check
        handler.postDelayed(check, DEBOUNCE_MS)
    }

    private companion object {
        const val EMPTY = """{"default":"","interfaces":[]}"""
        const val DEBOUNCE_MS = 500L
    }
}
