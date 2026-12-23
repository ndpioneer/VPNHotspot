package be.mygod.vpnhotspot.profile

import android.content.SharedPreferences
import android.net.TetheringManager
import android.os.Build
import android.util.SparseIntArray
import androidx.compose.material3.SnackbarHostState
import androidx.core.content.edit
import be.mygod.vpnhotspot.App.Companion.app
import be.mygod.vpnhotspot.StaticIpSetter
import be.mygod.vpnhotspot.net.TetherStates
import be.mygod.vpnhotspot.net.TetherType
import be.mygod.vpnhotspot.net.TetheringManagerCompat
import kotlinx.coroutines.flow.first
import be.mygod.vpnhotspot.net.monitor.Upstreams
import be.mygod.vpnhotspot.net.wifi.SoftApConfigurationCompat
import be.mygod.vpnhotspot.net.wifi.SoftApConfigurationCompat.Companion.toCompat
import be.mygod.vpnhotspot.net.wifi.WifiApManager
import be.mygod.vpnhotspot.net.wifi.WifiCountryCodeManager
import be.mygod.vpnhotspot.net.wifi.WifiDoubleLock
import be.mygod.vpnhotspot.net.wifi.WifiSsidCompat
import be.mygod.vpnhotspot.root.RootManager
import be.mygod.vpnhotspot.root.WifiApCommands
import be.mygod.vpnhotspot.ui.apconfiguration.applySystemApConfiguration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber

object ProfileManager : SharedPreferences.OnSharedPreferenceChangeListener {
    private val _isTransitioning = kotlinx.coroutines.flow.MutableStateFlow(false)
    val isTransitioning = _isTransitioning.asStateFlow()
    private const val KEY_PROFILES = "service.hotspotProfiles"
    val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())

    private val _profiles = MutableStateFlow<List<HotspotProfile>>(
        HotspotProfile.listFromJson(app.pref.getString(KEY_PROFILES, null))
    )
    val profiles = _profiles.asStateFlow()

    private val _activeProfile = MutableStateFlow<HotspotProfile?>(null)
    val activeProfile = _activeProfile.asStateFlow()

    private val _currentSnapshot = MutableStateFlow<ProfileSnapshot?>(null)
    val currentSnapshot = _currentSnapshot.asStateFlow()

    init {
        app.pref.registerOnSharedPreferenceChangeListener(this)
        scope.launch {
            WifiCountryCodeManager.countryCodeFlow.collect { refreshCurrent() }
        }
        scope.launch {
            StaticIpSetter.active.collect { refreshCurrent() }
        }
    }

    override fun onSharedPreferenceChanged(sharedPreferences: SharedPreferences?, key: String?) {
        when (key) {
            KEY_PROFILES -> {
                _profiles.value = HotspotProfile.listFromJson(app.pref.getString(KEY_PROFILES, null))
                refreshActive()
            }
            "service.disableIpv4",
            "service.ipv6Mode",
            "service.ipv6.routed_prefix",
            "service.ipv6.routed_dns",
            Upstreams.KEY_PRIMARY,
            Upstreams.KEY_FALLBACK,
            "service.wifiLock",
            "service.staticIp" -> refreshCurrent()
        }
    }

    fun refreshCurrent() {
        if (_isTransitioning.value) return
        scope.launch {
            val snapshot = captureCurrentSnapshot()
            _currentSnapshot.value = snapshot
            refreshActive(snapshot)
        }
    }

    private fun refreshActive(snapshot: ProfileSnapshot? = _currentSnapshot.value) {
        if (snapshot == null) return
        _activeProfile.value = _profiles.value.firstOrNull { it.matches(snapshot) }
    }

    fun saveProfile(name: String, snapshot: ProfileSnapshot) {
        val trimmed = name.trim()
        val currentList = _profiles.value.toMutableList()
        val index = currentList.indexOfFirst { it.name.equals(trimmed, ignoreCase = true) }
        val newProfile = HotspotProfile(
            id = if (index >= 0) currentList[index].id else java.util.UUID.randomUUID().toString(),
            name = trimmed,
            snapshot = snapshot,
        )
        if (index >= 0) {
            currentList[index] = newProfile
        } else {
            currentList.add(newProfile)
        }
        updateProfiles(currentList)
    }

    fun deleteProfile(id: String) {
        val currentList = _profiles.value.toMutableList()
        if (currentList.removeAll { it.id == id }) {
            updateProfiles(currentList)
        }
    }

    private fun updateProfiles(list: List<HotspotProfile>) {
        _profiles.value = list
        app.pref.edit { putString(KEY_PROFILES, HotspotProfile.listToJson(list)) }
        refreshActive()
    }

    suspend fun captureCurrentSnapshot(): ProfileSnapshot = withContext(Dispatchers.IO) {
        val softAp = try {
            if (Build.VERSION.SDK_INT < 30) @Suppress("DEPRECATION") {
                WifiApManager.configurationLegacy?.toCompat()
            } else WifiApManager.configuration.toCompat()
        } catch (_: Exception) {
            try {
                if (Build.VERSION.SDK_INT < 30) @Suppress("DEPRECATION") {
                    RootManager.use { it.execute(WifiApCommands.GetConfigurationLegacy()) }?.toCompat()
                } else RootManager.use { it.execute(WifiApCommands.GetConfiguration()) }.toCompat()
            } catch (e: Exception) {
                Timber.w(e)
                null
            }
        } ?: SoftApConfigurationCompat()

        val pBand = if (softAp.channels.size() > 0) softAp.channels.keyAt(0) else 0
        val pChannel = if (softAp.channels.size() > 0) softAp.channels.valueAt(0) else 0
        val sBand = if (softAp.channels.size() > 1) softAp.channels.keyAt(1) else -1
        val sChannel = if (softAp.channels.size() > 1) softAp.channels.valueAt(1) else 0

        ProfileSnapshot(
            ssid = softAp.ssid?.toString().orEmpty(),
            securityType = softAp.securityType,
            passphrase = softAp.passphrase?.ifEmpty { null },
            isHiddenSsid = softAp.isHiddenSsid,
            primaryBand = pBand,
            primaryChannel = pChannel,
            secondaryBand = sBand,
            secondaryChannel = sChannel,
            autoShutdown = softAp.isAutoShutdownEnabled,
            shutdownTimeoutMillis = softAp.shutdownTimeoutMillis,
            bridgedModeOpportunisticShutdown = softAp.isBridgedModeOpportunisticShutdownEnabled,
            bridgedTimeout = softAp.bridgedModeOpportunisticShutdownTimeoutMillis,
            bandOptimization = softAp.isBandOptimizationEnabled,
            maxClients = softAp.maxNumberOfClients,
            macRandomization = softAp.macRandomizationSetting,
            maxChannelBandwidth = softAp.maxChannelBandwidth,
            ieee80211ax = softAp.isIeee80211axEnabled,
            ieee80211be = softAp.isIeee80211beEnabled,
            clientIsolation = softAp.isClientIsolationEnabled,
            countryCode = WifiCountryCodeManager.countryCode?.ifEmpty { null },
            disableIpv4 = app.pref.getBoolean("service.disableIpv4", false),
            ipv6Mode = app.pref.getString("service.ipv6Mode", "System") ?: "System",
            routedIpv6Prefix = app.pref.getString("service.ipv6.routed_prefix", null)?.ifEmpty { null },
            routedIpv6Dns = app.pref.getString("service.ipv6.routed_dns", null)?.ifEmpty { null },
            upstream = app.pref.getString(Upstreams.KEY_PRIMARY, null)?.ifEmpty { null },
            fallbackUpstream = app.pref.getString(Upstreams.KEY_FALLBACK, null)?.ifEmpty { null },
            wifiLockMode = try { WifiDoubleLock.mode.name } catch (_: Exception) { null },
            staticIpActive = StaticIpSetter.iface?.interfaceAddresses?.any { !it.address.isLoopbackAddress } == true,
            staticIps = StaticIpSetter.ips.trim().ifEmpty { null },
        )
    }

    suspend fun applyProfile(profile: HotspotProfile, snackbarHostState: SnackbarHostState): Boolean {
        _isTransitioning.value = true
        try {
            return doApplyProfile(profile, snackbarHostState)
        } finally {
            _isTransitioning.value = false
            refreshCurrent()
        }
    }

    private suspend fun doApplyProfile(profile: HotspotProfile, snackbarHostState: SnackbarHostState): Boolean {
        val snap = profile.snapshot
        val current = captureCurrentSnapshot()

        val currentTethered = try { TetherStates.flow.first().tethered } catch (_: Exception) { emptySet() }
        val wasWifiApEnabled = currentTethered.any { TetherType.ofInterface(it) == TetherType.WIFI } || WifiApManager.isWifiApEnabled
        if (wasWifiApEnabled) {
            try {
                TetheringManagerCompat.stopTethering(TetheringManager.TETHERING_WIFI)
                withTimeoutOrNull(3000) {
                    TetherStates.flow.first { states ->
                        !states.tethered.any { TetherType.ofInterface(it) == TetherType.WIFI } && !WifiApManager.isWifiApEnabled
                    }
                }
            } catch (e: Exception) {
                Timber.w(e, "Failed to stop Wi-Fi tethering during profile switch")
            }
        }

        // 1. Rebuild and apply SoftAP configuration
        val channels = SparseIntArray(2).apply {
            append(snap.primaryBand, snap.primaryChannel)
            if (snap.secondaryBand >= 0) append(snap.secondaryBand, snap.secondaryChannel)
        }
        val softAp = SoftApConfigurationCompat(
            ssid = WifiSsidCompat.fromUtf8Text(snap.ssid),
            securityType = snap.securityType,
            passphrase = snap.passphrase,
            isHiddenSsid = snap.isHiddenSsid,
            channels = channels,
            isAutoShutdownEnabled = snap.autoShutdown,
            shutdownTimeoutMillis = snap.shutdownTimeoutMillis,
            isBridgedModeOpportunisticShutdownEnabled = snap.bridgedModeOpportunisticShutdown,
            bridgedModeOpportunisticShutdownTimeoutMillis = snap.bridgedTimeout,
            isBandOptimizationEnabled = snap.bandOptimization,
            maxNumberOfClients = snap.maxClients,
            macRandomizationSetting = snap.macRandomization,
            maxChannelBandwidth = snap.maxChannelBandwidth,
            isIeee80211axEnabled = snap.ieee80211ax,
            isIeee80211beEnabled = snap.ieee80211be,
            isClientIsolationEnabled = snap.clientIsolation,
        )

        val applied = applySystemApConfiguration(softAp, snackbarHostState)

        // 2. Apply Preferences & Country Code
        WifiCountryCodeManager.countryCode = snap.countryCode
        app.pref.edit {
            putBoolean("service.disableIpv4", snap.disableIpv4)
            putString("service.ipv6Mode", snap.ipv6Mode)
            if (snap.routedIpv6Prefix != null) putString("service.ipv6.routed_prefix", snap.routedIpv6Prefix)
            else remove("service.ipv6.routed_prefix")
            if (snap.routedIpv6Dns != null) putString("service.ipv6.routed_dns", snap.routedIpv6Dns)
            else remove("service.ipv6.routed_dns")
            if (snap.upstream != null) putString(Upstreams.KEY_PRIMARY, snap.upstream)
            else remove(Upstreams.KEY_PRIMARY)
            if (snap.fallbackUpstream != null) putString(Upstreams.KEY_FALLBACK, snap.fallbackUpstream)
            else remove(Upstreams.KEY_FALLBACK)
            if (snap.wifiLockMode != null) putString("service.wifiLock", snap.wifiLockMode)
            else remove("service.wifiLock")
        }

        // 3. Static IP
        if (!snap.staticIps.isNullOrBlank()) {
            StaticIpSetter.ips = snap.staticIps
        }
        if (snap.staticIpActive != current.staticIpActive) {
            StaticIpSetter.enable(snap.staticIpActive)
        }

        // 4. Restart Wi-Fi tethering if it was running
        if (wasWifiApEnabled) {
            try {
                delay(300)
                TetheringManagerCompat.startTethering(TetheringManager.TETHERING_WIFI, true)
                // Wait for Wi-Fi tethering to appear in TetherStates (up to 6s for country code / HAL channel recalibration)
                withTimeoutOrNull(6000) {
                    TetherStates.flow.first { states ->
                        states.tethered.any { TetherType.ofInterface(it) == TetherType.WIFI }
                    }
                }
                // Settle delay so UI Compose tree re-renders with active state before transition lock releases
                delay(400)
            } catch (e: Exception) {
                Timber.w(e, "Failed to restart Wi-Fi tethering after profile switch")
            }
        }

        return applied
    }
}
