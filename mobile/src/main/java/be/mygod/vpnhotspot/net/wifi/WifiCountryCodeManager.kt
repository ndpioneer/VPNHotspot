package be.mygod.vpnhotspot.net.wifi

import androidx.core.content.edit
import be.mygod.vpnhotspot.App.Companion.app
import be.mygod.vpnhotspot.root.ForceWifiCountryCode
import be.mygod.vpnhotspot.net.TetherStates
import be.mygod.vpnhotspot.net.TetherType
import be.mygod.vpnhotspot.root.RootManager
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import timber.log.Timber
import java.util.Locale

object WifiCountryCodeManager {
    const val KEY_COUNTRY_CODE = "service.wifiCountryCode"

    data class CountryInfo(
        val code: String,
        val name: String,
        val emoji: String,
    )

    private val _countryCode = MutableStateFlow(app.pref.getString(KEY_COUNTRY_CODE, null)?.ifEmpty { null })
    val countryCodeFlow = _countryCode.asStateFlow()

    var countryCode: String?
        get() = _countryCode.value
        set(value) {
            val sanitized = value?.trim()?.uppercase(Locale.ROOT)?.ifEmpty { null }
            if (_countryCode.value == sanitized) return
            _countryCode.value = sanitized
            app.pref.edit {
                if (sanitized == null) remove(KEY_COUNTRY_CODE)
                else putString(KEY_COUNTRY_CODE, sanitized)
            }
        }

    @Volatile
    private var isOverridden = false

    fun countryCodeToEmoji(code: String): String {
        if (code.length != 2) return ""
        val upper = code.uppercase(Locale.ROOT)
        val firstChar = upper[0]
        val secondChar = upper[1]
        if (firstChar !in 'A'..'Z' || secondChar !in 'A'..'Z') return ""
        val first = Character.toChars(firstChar.code - 'A'.code + 0x1F1E6)
        val second = Character.toChars(secondChar.code - 'A'.code + 0x1F1E6)
        return String(first) + String(second)
    }

    val availableCountries: List<CountryInfo> by lazy {
        Locale.getISOCountries().map { code ->
            val locale = Locale.Builder().setRegion(code).build()
            CountryInfo(
                code = code,
                name = locale.getDisplayCountry(Locale.getDefault()).ifEmpty { code },
                emoji = countryCodeToEmoji(code),
            )
        }.sortedBy { it.name.lowercase(Locale.getDefault()) }
    }

    suspend fun applyBeforeStart() {
        val code = countryCode
        if (code != null) {
            try {
                RootManager.use { it.execute(ForceWifiCountryCode(code)) }
                isOverridden = true
                Timber.i("Forced Wi-Fi country code to: $code")
            } catch (e: Exception) {
                Timber.w(e, "Failed to force Wi-Fi country code to $code")
            }
        } else {
            // System default: clear any forced country code from previous profile/session
            try {
                RootManager.use { it.execute(ForceWifiCountryCode(null)) }
                isOverridden = false
                Timber.i("Reset Wi-Fi country code override to system default")
            } catch (e: Exception) {
                Timber.w(e, "Failed to reset forced Wi-Fi country code to system default")
            }
        }
    }

    suspend fun revertAfterStop() {
        if (!isOverridden) return
        // Wait for asynchronous tether teardown to complete (up to 1.5s)
        for (i in 0 until 15) {
            val wifiActive = try {
                TetherStates.flow.first().tethered.any { TetherType.ofInterface(it) == TetherType.WIFI }
            } catch (_: Exception) { false } || WifiApManager.isWifiApEnabled
            if (!wifiActive) break
            delay(100)
        }
        // Do not revert if Wi-Fi hotspot is still active!
        val stillActive = try {
            TetherStates.flow.first().tethered.any { TetherType.ofInterface(it) == TetherType.WIFI }
        } catch (_: Exception) { false } || WifiApManager.isWifiApEnabled
        if (stillActive) {
            Timber.i("Skipping country code revert because Wi-Fi AP is still active")
            return
        }
        try {
            RootManager.use { it.execute(ForceWifiCountryCode(null)) }
            isOverridden = false
            Timber.i("Reset Wi-Fi country code override")
        } catch (e: Exception) {
            Timber.w(e, "Failed to reset forced Wi-Fi country code")
        }
    }
}
