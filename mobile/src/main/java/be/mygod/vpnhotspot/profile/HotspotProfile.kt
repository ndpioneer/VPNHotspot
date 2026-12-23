package be.mygod.vpnhotspot.profile

import android.net.wifi.SoftApConfiguration
import android.net.wifi.SoftApInfo
import android.os.Build
import be.mygod.vpnhotspot.net.wifi.SoftApConfigurationCompat
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class ProfileSnapshot(
    val ssid: String = "",
    val securityType: Int = SoftApConfiguration.SECURITY_TYPE_OPEN,
    val passphrase: String? = null,
    val isHiddenSsid: Boolean = false,
    val primaryBand: Int = SoftApConfiguration.BAND_2GHZ,
    val primaryChannel: Int = 0,
    val secondaryBand: Int = -1,
    val secondaryChannel: Int = 0,
    val autoShutdown: Boolean = true,
    val shutdownTimeoutMillis: Long = 0,
    val bridgedModeOpportunisticShutdown: Boolean = true,
    val bridgedTimeout: Long = -1L,
    val bandOptimization: Boolean? = null,
    val maxClients: Int = 0,
    val macRandomization: Int = SoftApConfigurationCompat.RANDOMIZATION_PERSISTENT,
    val maxChannelBandwidth: Int = SoftApInfo.CHANNEL_WIDTH_AUTO,
    val ieee80211ax: Boolean = true,
    val ieee80211be: Boolean = true,
    val clientIsolation: Boolean = false,
    // Network & Routing
    val countryCode: String? = null,
    val disableIpv4: Boolean = false,
    val ipv6Mode: String = "System",
    val routedIpv6Prefix: String? = null,
    val routedIpv6Dns: String? = null,
    val upstream: String? = null,
    val fallbackUpstream: String? = null,
    val wifiLockMode: String? = null,
    val staticIpActive: Boolean = false,
    val staticIps: String? = null,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("ssid", ssid)
        put("securityType", securityType)
        putOpt("passphrase", PassphraseCrypto.encrypt(passphrase))
        put("isHiddenSsid", isHiddenSsid)
        put("primaryBand", primaryBand)
        put("primaryChannel", primaryChannel)
        put("secondaryBand", secondaryBand)
        put("secondaryChannel", secondaryChannel)
        put("autoShutdown", autoShutdown)
        put("shutdownTimeoutMillis", shutdownTimeoutMillis)
        put("bridgedModeOpportunisticShutdown", bridgedModeOpportunisticShutdown)
        put("bridgedTimeout", bridgedTimeout)
        if (bandOptimization != null) put("bandOptimization", bandOptimization)
        put("maxClients", maxClients)
        put("macRandomization", macRandomization)
        put("maxChannelBandwidth", maxChannelBandwidth)
        put("ieee80211ax", ieee80211ax)
        put("ieee80211be", ieee80211be)
        put("clientIsolation", clientIsolation)
        putOpt("countryCode", countryCode)
        put("disableIpv4", disableIpv4)
        put("ipv6Mode", ipv6Mode)
        putOpt("routedIpv6Prefix", routedIpv6Prefix)
        putOpt("routedIpv6Dns", routedIpv6Dns)
        putOpt("upstream", upstream)
        putOpt("fallbackUpstream", fallbackUpstream)
        putOpt("wifiLockMode", wifiLockMode)
        put("staticIpActive", staticIpActive)
        putOpt("staticIps", staticIps)
    }

    companion object {
        fun fromJson(json: JSONObject): ProfileSnapshot = ProfileSnapshot(
            ssid = json.optString("ssid", ""),
            securityType = json.optInt("securityType", SoftApConfiguration.SECURITY_TYPE_OPEN),
            passphrase = PassphraseCrypto.decrypt(json.optString("passphrase").ifEmpty { null }),
            isHiddenSsid = json.optBoolean("isHiddenSsid", false),
            primaryBand = json.optInt("primaryBand", SoftApConfiguration.BAND_2GHZ),
            primaryChannel = json.optInt("primaryChannel", 0),
            secondaryBand = json.optInt("secondaryBand", -1),
            secondaryChannel = json.optInt("secondaryChannel", 0),
            autoShutdown = json.optBoolean("autoShutdown", true),
            shutdownTimeoutMillis = json.optLong("shutdownTimeoutMillis", 0),
            bridgedModeOpportunisticShutdown = json.optBoolean("bridgedModeOpportunisticShutdown", true),
            bridgedTimeout = json.optLong("bridgedTimeout", -1L),
            bandOptimization = if (json.has("bandOptimization")) json.getBoolean("bandOptimization") else null,
            maxClients = json.optInt("maxClients", 0),
            macRandomization = json.optInt("macRandomization", SoftApConfigurationCompat.RANDOMIZATION_PERSISTENT),
            maxChannelBandwidth = json.optInt("maxChannelBandwidth", SoftApInfo.CHANNEL_WIDTH_AUTO),
            ieee80211ax = json.optBoolean("ieee80211ax", true),
            ieee80211be = json.optBoolean("ieee80211be", true),
            clientIsolation = json.optBoolean("clientIsolation", false),
            countryCode = json.optString("countryCode").ifEmpty { null },
            disableIpv4 = json.optBoolean("disableIpv4", false),
            ipv6Mode = json.optString("ipv6Mode", "System"),
            routedIpv6Prefix = json.optString("routedIpv6Prefix").ifEmpty { null },
            routedIpv6Dns = json.optString("routedIpv6Dns").ifEmpty { null },
            upstream = json.optString("upstream").ifEmpty { null },
            fallbackUpstream = json.optString("fallbackUpstream").ifEmpty { null },
            wifiLockMode = json.optString("wifiLockMode").ifEmpty { null },
            staticIpActive = json.optBoolean("staticIpActive", false),
            staticIps = json.optString("staticIps").ifEmpty { null },
        )
    }
}

data class HotspotProfile(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val snapshot: ProfileSnapshot,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("snapshot", snapshot.toJson())
    }

    fun matches(current: ProfileSnapshot): Boolean = snapshot == current

    companion object {
        fun fromJson(json: JSONObject): HotspotProfile = HotspotProfile(
            id = json.optString("id", UUID.randomUUID().toString()),
            name = json.optString("name", "Untitled Profile"),
            snapshot = ProfileSnapshot.fromJson(json.getJSONObject("snapshot")),
        )

        fun listToJson(list: List<HotspotProfile>): String {
            val array = JSONArray()
            for (item in list) array.put(item.toJson())
            return array.toString()
        }

        fun listFromJson(jsonString: String?): List<HotspotProfile> {
            if (jsonString.isNullOrBlank()) return emptyList()
            return try {
                val array = JSONArray(jsonString)
                (0 until array.length()).map { fromJson(array.getJSONObject(it)) }
            } catch (_: Exception) {
                emptyList()
            }
        }
    }
}
