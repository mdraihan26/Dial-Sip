package com.example.service

import android.annotation.SuppressLint
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import com.example.sip.NetworkTier

data class SimSlotInfo(
    val subscriptionId: Int,
    val slotIndex: Int,
    val displayName: String,
    val carrierName: String
)

class NetworkAndSimMonitor(
    private val context: Context,
    private val onNetworkChanged: (tier: NetworkTier, changed: Boolean) -> Unit
) {
    private val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private var lastNetworkHandle: Long = -1L
    private var lastTier: NetworkTier? = null
    private var registered = false

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            val handle = network.networkHandle
            val tier = detectCurrentTier()
            val handleChanged = lastNetworkHandle != -1L && lastNetworkHandle != handle
            val recovered = lastTier == NetworkTier.NONE && tier != NetworkTier.NONE
            lastNetworkHandle = handle
            lastTier = tier
            onNetworkChanged(tier, handleChanged || recovered)
        }

        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
            val handle = network.networkHandle
            val tier = classifyCapabilities(caps)
            val handleChanged = lastNetworkHandle != -1L && lastNetworkHandle != handle
            val tierChanged = lastTier != null && lastTier != tier
            val recovered = lastTier == NetworkTier.NONE && tier != NetworkTier.NONE
            if (!handleChanged && !tierChanged) return
            lastNetworkHandle = handle
            lastTier = tier
            onNetworkChanged(tier, handleChanged || recovered)
        }

        override fun onLost(network: Network) {
            val tier = detectCurrentTier()
            lastTier = tier
            if (tier == NetworkTier.NONE) {
                lastNetworkHandle = -1L
            }
            onNetworkChanged(tier, true)
        }
    }

    fun start() {
        if (registered) return
        runCatching {
            cm.registerDefaultNetworkCallback(callback)
            registered = true
        }
        onNetworkChanged(detectCurrentTier(), false)
    }

    fun stop() {
        if (!registered) return
        runCatching { cm.unregisterNetworkCallback(callback) }
        registered = false
    }

    fun detectCurrentTier(): NetworkTier {
        val active = cm.activeNetwork ?: return NetworkTier.NONE
        val caps = cm.getNetworkCapabilities(active) ?: return NetworkTier.NONE
        return classifyCapabilities(caps)
    }

    @SuppressLint("MissingPermission")
    private fun classifyCapabilities(caps: NetworkCapabilities): NetworkTier {
        if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
            return NetworkTier.NONE
        }
        return when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> NetworkTier.WIFI
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> {
                val tm = context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
                val netType = runCatching {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) tm?.dataNetworkType else @Suppress("DEPRECATION") tm?.networkType
                }.getOrNull() ?: TelephonyManager.NETWORK_TYPE_UNKNOWN
                when (netType) {
                    TelephonyManager.NETWORK_TYPE_GPRS,
                    TelephonyManager.NETWORK_TYPE_EDGE,
                    TelephonyManager.NETWORK_TYPE_CDMA,
                    TelephonyManager.NETWORK_TYPE_1xRTT,
                    TelephonyManager.NETWORK_TYPE_IDEN,
                    TelephonyManager.NETWORK_TYPE_GSM -> NetworkTier.GEN_2G
                    TelephonyManager.NETWORK_TYPE_UMTS,
                    TelephonyManager.NETWORK_TYPE_EVDO_0,
                    TelephonyManager.NETWORK_TYPE_EVDO_A,
                    TelephonyManager.NETWORK_TYPE_HSDPA,
                    TelephonyManager.NETWORK_TYPE_HSUPA,
                    TelephonyManager.NETWORK_TYPE_HSPA,
                    TelephonyManager.NETWORK_TYPE_EVDO_B,
                    TelephonyManager.NETWORK_TYPE_EHRPD,
                    TelephonyManager.NETWORK_TYPE_HSPAP,
                    TelephonyManager.NETWORK_TYPE_TD_SCDMA -> NetworkTier.GEN_3G
                    TelephonyManager.NETWORK_TYPE_LTE,
                    TelephonyManager.NETWORK_TYPE_NR,
                    TelephonyManager.NETWORK_TYPE_IWLAN -> NetworkTier.GEN_4G_5G
                    else -> {
                        val downKbps = caps.linkDownstreamBandwidthKbps
                        when {
                            downKbps in 1..250 -> NetworkTier.GEN_2G
                            downKbps in 251..2000 -> NetworkTier.GEN_3G
                            else -> NetworkTier.GEN_4G_5G
                        }
                    }
                }
            }
            else -> NetworkTier.OTHER
        }
    }

    @SuppressLint("MissingPermission")
    fun readActiveSims(): List<SimSlotInfo> {
        return runCatching {
            val sm = context.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as? SubscriptionManager
                ?: return emptyList()
            sm.activeSubscriptionInfoList.orEmpty().map { info ->
                SimSlotInfo(
                    subscriptionId = info.subscriptionId,
                    slotIndex = info.simSlotIndex,
                    displayName = info.displayName?.toString().orEmpty().ifBlank { "SIM ${info.simSlotIndex + 1}" },
                    carrierName = info.carrierName?.toString().orEmpty().ifBlank { "Unknown carrier" }
                )
            }
        }.getOrDefault(emptyList())
    }
}
