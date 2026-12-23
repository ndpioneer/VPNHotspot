package be.mygod.vpnhotspot

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Application
import android.content.ActivityNotFoundException
import android.app.ForegroundServiceStartNotAllowedException
import android.content.ClipboardManager
import android.content.ContentProvider
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ProviderInfo
import android.content.res.Configuration
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.ServiceSpecificException
import android.os.StrictMode
import android.os.SystemProperties
import android.os.ext.SdkExtensions
import android.provider.Settings
import android.system.Os
import android.util.Log
import android.widget.Toast
import androidx.annotation.Size
import androidx.browser.customtabs.CustomTabColorSchemeParams
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.material3.Typography
import androidx.core.content.getSystemService
import be.mygod.librootkotlinx.NoShellException
import be.mygod.vpnhotspot.room.AppDatabase
import be.mygod.vpnhotspot.root.RootManager
import be.mygod.vpnhotspot.ui.theme.vpnHotspotColorScheme
import be.mygod.vpnhotspot.util.CrashlyticsKeyProvider
import be.mygod.vpnhotspot.util.DeviceStorageApp
import be.mygod.vpnhotspot.util.InPlaceExecutor
import be.mygod.vpnhotspot.util.Services
import be.mygod.vpnhotspot.util.findCause
import be.mygod.vpnhotspot.util.getRootCause
import be.mygod.vpnhotspot.util.privateLookup
import be.mygod.vpnhotspot.widget.SmartSnackbar
import com.google.android.gms.dynamite.DynamiteModule
import com.google.android.gms.oss.licenses.v2.OssLicensesMenuActivity
import kotlinx.coroutines.DEBUG_PROPERTY_NAME
import kotlinx.coroutines.DEBUG_PROPERTY_VALUE_ON
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.launch
import timber.log.Timber
import java.lang.invoke.MethodType
import java.util.Locale

class App : Application() {
    companion object {
        @SuppressLint("StaticFieldLeak")
        lateinit var app: App
    }

    init {
        // overhead of debug mode is minimal: https://github.com/Kotlin/kotlinx.coroutines/blob/f528898/docs/debugging.md#debug-mode
        System.setProperty(DEBUG_PROPERTY_NAME, DEBUG_PROPERTY_VALUE_ON)
    }

    override fun attachBaseContext(base: Context?) {
        super.attachBaseContext(base)
        app = this
        deviceStorage = DeviceStorageApp(this)
        @Suppress("DEPRECATION")
        deviceStorage.moveSharedPreferencesFrom(this,
            android.preference.PreferenceManager.getDefaultSharedPreferencesName(this))
        deviceStorage.moveDatabaseFrom(this, AppDatabase.DB_NAME)
        Services.init { this }
    }

    override fun onCreate() {
        super.onCreate()
        val isDebug = try {
            when {
                packageManager.hasSigningCertificate(packageName, byteArrayOf(0x72, 0x4f, 0xff.toByte(), 0xe1.toByte(), 0x7e, 0x11, 0x88.toByte(), 0x53, 0x3c, 0x0d, 0x6a, 0x7a, 0xf3.toByte(), 0xc1.toByte(), 0xdc.toByte(), 0x12, 0x94.toByte(), 0x7c, 0xb5.toByte(), 0x54, 0x32, 0x3a, 0xf2.toByte(), 0xb1.toByte(), 0x87.toByte(), 0xc1.toByte(), 0xf5.toByte(), 0xec.toByte(), 0x19, 0x63, 0xf2.toByte(), 0xb7.toByte()), PackageManager.CERT_INPUT_SHA256) -> false
                packageManager.hasSigningCertificate(packageName, byteArrayOf(0x60, 0xca.toByte(), 0x99.toByte(), 0x8a.toByte(), 0x3d, 0xba.toByte(), 0xde.toByte(), 0x0a, 0xa7.toByte(), 0xe2.toByte(), 0x8e.toByte(), 0x55, 0x23, 0x6b, 0x08, 0x22, 0x9c.toByte(), 0xdd.toByte(), 0xe1.toByte(), 0xb3.toByte(), 0x76, 0xf7.toByte(), 0x47, 0x43, 0x23, 0x8b.toByte(), 0xad.toByte(), 0x2f, 0x25, 0x44, 0xc8.toByte(), 0x1a), PackageManager.CERT_INPUT_SHA256) -> true
                else -> null
            }
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }

        Timber.plant(object : Timber.DebugTree() {
            @SuppressLint("LogNotTimber")
            override fun log(priority: Int, tag: String?, message: String, t: Throwable?) {
                if (t == null) {
                    if (priority != Log.DEBUG || BuildConfig.DEBUG) Log.println(priority, tag, message)
                } else {
                    if (priority >= Log.WARN || priority == Log.DEBUG) Log.println(priority, tag, message)

                }
            }
        })
        StrictMode.setThreadPolicy(StrictMode.ThreadPolicy.Builder().apply {
            if (BuildConfig.DEBUG) detectAll() else detectNetwork()
        }.penaltyListener(InPlaceExecutor) { Timber.w(it, "StrictMode thread policy violation") }.build())
        StrictMode.setVmPolicy(StrictMode.VmPolicy.Builder().apply {
            if (BuildConfig.DEBUG) detectAll() else detectFileUriExposure()
        }.penaltyListener(InPlaceExecutor) { Timber.w(it, "StrictMode VM policy violation") }.build())
        ServiceNotification.updateNotificationChannels()
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            /**
             * Without this, the licenses screen uses its own static Theme.Material3.DayNight colors. Its theme
             * lives in process-static fields, so it is set right before every creation of the screen, including
             * restores into a fresh process and recreation after the system palette changes.
             */
            override fun onActivityPreCreated(activity: Activity, savedInstanceState: Bundle?) {
                if (activity is OssLicensesMenuActivity) OssLicensesMenuActivity.setTheme(
                    vpnHotspotColorScheme(activity, false), vpnHotspotColorScheme(activity, true), Typography())
            }
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityStarted(activity: Activity) {
                visibleActivities++
            }
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) {
                visibleActivities--
            }
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
        initAutoRouteMonitor()
    }

    private var visibleActivities = 0
    val isForeground get() = visibleActivities > 0

    private fun initAutoRouteMonitor() {
        kotlinx.coroutines.GlobalScope.launch(kotlinx.coroutines.Dispatchers.Main.immediate) {
            be.mygod.vpnhotspot.net.TetherStates.flow.collect { states ->
                if (states.tethered.isNotEmpty() && pref.getBoolean("service.autoRouteTethered", true)) {
                    if (!isForeground) {
                        Timber.d("Skipping background FGS start for TetheringService (app is in background)")
                        return@collect
                    }
                    try {
                        androidx.core.content.ContextCompat.startForegroundService(
                            this@App,
                            Intent(this@App, TetheringService::class.java),
                        )
                    } catch (e: IllegalStateException) {
                        if (Build.VERSION.SDK_INT >= 31 && e is ForegroundServiceStartNotAllowedException) {
                            Timber.w("ForegroundServiceStartNotAllowedException suppressed in initAutoRouteMonitor")
                        } else {
                            Timber.w(e)
                        }
                    }
                }
            }
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        ServiceNotification.updateNotificationChannels()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level == TRIM_MEMORY_RUNNING_CRITICAL || level >= TRIM_MEMORY_BACKGROUND) GlobalScope.launch {
            RootManager.closeExisting()
        }
    }

    /**
     * This method is used to log "expected" and well-handled errors, i.e. we care less about logs, etc.
     * logException is inappropriate sometimes because it flushes all logs that could be used to investigate other bugs.
     */
    class EventBuilder {
        fun param(key: String, value: String) {}
    }

    fun logEvent(event: String, block: EventBuilder.() -> Unit = {}) {
        // Analytics disabled
    }

    /**
     * LOH also requires location to be turned on. So does p2p for some reason. Source:
     * https://android.googlesource.com/platform/frameworks/opt/net/wifi/+/53e0284/service/java/com/android/server/wifi/WifiServiceImpl.java#1204
     * https://android.googlesource.com/platform/frameworks/opt/net/wifi/+/53e0284/service/java/com/android/server/wifi/WifiSettingsStore.java#228
     */
    inline fun <reified T> startServiceWithLocation(context: Context) {
        if (Build.VERSION.SDK_INT < 33 && location?.isLocationEnabled != true) try {
            context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
            Toast.makeText(context, R.string.tethering_location_off, Toast.LENGTH_LONG).show()
        } catch (e: ActivityNotFoundException) {
            app.logEvent("location_settings") { param("message", e.toString()) }
            SmartSnackbar.make(R.string.tethering_location_off).show()
        } else context.startForegroundService(Intent(context, T::class.java))
    }

    lateinit var deviceStorage: Application
    val english by lazy {
        createConfigurationContext(Configuration(resources.configuration).apply {
            setLocale(Locale.ENGLISH)
        })
    }
    @Suppress("DEPRECATION")
    val pref by lazy { android.preference.PreferenceManager.getDefaultSharedPreferences(deviceStorage) }
    val clipboard by lazy { getSystemService<ClipboardManager>()!! }
    val location by lazy { getSystemService<LocationManager>() }

    val hasTouch by lazy { packageManager.hasSystemFeature("android.hardware.faketouch") }
    val customTabsIntent by lazy {
        CustomTabsIntent.Builder().apply {
            setColorScheme(CustomTabsIntent.COLOR_SCHEME_SYSTEM)
            setColorSchemeParams(CustomTabsIntent.COLOR_SCHEME_LIGHT, CustomTabColorSchemeParams.Builder().apply {
                setToolbarColor(resources.getColor(R.color.light_colorPrimary, theme))
            }.build())
            setColorSchemeParams(CustomTabsIntent.COLOR_SCHEME_DARK, CustomTabColorSchemeParams.Builder().apply {
                setToolbarColor(resources.getColor(R.color.dark_colorPrimary, theme))
            }.build())
        }.build()
    }
}
