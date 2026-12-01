package org.lifedroid.collect

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.TrafficStats
import android.net.wifi.WifiManager
import kotlinx.serialization.Serializable
import org.lifedroid.core.config.LifeDroidConfig
import org.lifedroid.core.log.Streams
import org.lifedroid.permissions.Requirement

class NetworkCollector : Collector(Streams.NETWORK) {

    @Serializable
    private data class Last(
        val type: String? = null,
        val metered: Boolean? = null,
        val wifi: String? = null,
        val rxTotal: Long = -1,
        val txTotal: Long = -1,
    )

    private var callback: ConnectivityManager.NetworkCallback? = null
    private var manager: ConnectivityManager? = null

    override fun isEnabled(config: LifeDroidConfig) = config.collectors.network.enabled

    override fun optionalRequirements(config: LifeDroidConfig) =
        if (config.collectors.network.includeWifiName) listOf(Requirement.LOCATION, Requirement.LOCATION_ENABLED) else emptyList()

    override fun intervalSeconds(config: LifeDroidConfig) = config.collectors.network.intervalSeconds

    /** Connection changes trigger an immediate sample. */
    override fun start(scope: CollectorScope) {
        val cm = scope.context.getSystemService(ConnectivityManager::class.java)
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) = scope.requestPoll()
            override fun onLost(network: Network) = scope.requestPoll()
        }
        cm.registerDefaultNetworkCallback(cb)
        callback = cb
        manager = cm
    }

    override fun stop() {
        callback?.let { runCatching { manager?.unregisterNetworkCallback(it) } }
        callback = null
        manager = null
    }

    override suspend fun poll(scope: CollectorScope) {
        val cfg = scope.config.collectors.network
        val cm = scope.context.getSystemService(ConnectivityManager::class.java)
        val caps = cm.activeNetwork?.let(cm::getNetworkCapabilities)
        val type = when {
            caps == null -> "none"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "vpn"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "cellular"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "ethernet"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_BLUETOOTH) -> "bluetooth"
            else -> "other"
        }
        val metered = caps?.let { !it.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) }
        val wifiInfo = if (type == "wifi" && (cfg.includeWifiName || cfg.includeSignal)) wifiInfo(scope.context) else null
        val wifiName = if (cfg.includeWifiName) wifiInfo?.first else null

        val last = scope.state.read(STATE, Last.serializer()) ?: Last()
        if (cfg.onlyOnChange && last.type == type && last.metered == metered && last.wifi == wifiName) return

        val rxTotal = TrafficStats.getTotalRxBytes()
        val txTotal = TrafficStats.getTotalTxBytes()
        fun delta(total: Long, previous: Long) =
            if (total < 0 || previous < 0 || total < previous) null else total - previous // reset on reboot

        scope.emit(
            buildMap {
                put("type", type)
                put("metered", metered)
                put("wifi", wifiName)
                if (cfg.includeSignal) put("rssi", wifiInfo?.second)
                if (cfg.includeTraffic) {
                    put("rx", delta(rxTotal, last.rxTotal))
                    put("tx", delta(txTotal, last.txTotal))
                }
            },
        )
        scope.state.write(STATE, Last.serializer(), Last(type, metered, wifiName, rxTotal, txTotal))
    }

    /** SSID and RSSI of the current Wi-Fi network. The SSID is only available with location permission. */
    @Suppress("DEPRECATION") // The replacement needs a network callback with location info; this is equivalent for reading.
    private fun wifiInfo(context: Context): Pair<String?, Int?>? {
        val info = context.applicationContext.getSystemService(WifiManager::class.java)?.connectionInfo ?: return null
        val ssid = info.ssid?.removeSurrounding("\"")?.takeIf { it.isNotEmpty() && it != "<unknown ssid>" }
        val rssi = info.rssi.takeIf { it in -127..0 }
        return ssid to rssi
    }

    private companion object {
        const val STATE = "collector-network"
    }
}
