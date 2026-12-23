package be.mygod.vpnhotspot.ui

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.Configuration
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import android.os.ext.SdkExtensions
import android.text.Html
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import android.widget.Toast
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.fromHtml
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.core.content.edit
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import be.mygod.librootkotlinx.io.awaitExit
import be.mygod.vpnhotspot.App.Companion.app
import be.mygod.vpnhotspot.BootReceiver
import be.mygod.vpnhotspot.BuildConfig
import be.mygod.vpnhotspot.LocalOnlyHotspotService
import be.mygod.vpnhotspot.R
import be.mygod.vpnhotspot.RepeaterService
import be.mygod.vpnhotspot.RoutingManager
import be.mygod.vpnhotspot.net.Routing.Ipv6Mode
import be.mygod.vpnhotspot.net.TetherOffloadManager
import be.mygod.vpnhotspot.net.monitor.Upstream
import be.mygod.vpnhotspot.net.monitor.Upstreams
import be.mygod.vpnhotspot.net.wifi.WifiDoubleLock
import be.mygod.vpnhotspot.root.Dump
import be.mygod.vpnhotspot.root.RootManager
import be.mygod.vpnhotspot.root.daemon.MasqueradeMode
import be.mygod.vpnhotspot.ui.theme.VpnHotspotPreviewSurface
import be.mygod.vpnhotspot.ui.theme.tonalOutlinedTextFieldColors
import be.mygod.vpnhotspot.util.Services
import be.mygod.vpnhotspot.util.UnblockCentral
import be.mygod.vpnhotspot.util.allInterfaceNames
import be.mygod.vpnhotspot.util.allRoutes
import be.mygod.vpnhotspot.util.globalNetworkRequestBuilder
import be.mygod.vpnhotspot.util.launchUrl
import be.mygod.vpnhotspot.util.readableMessage
import com.google.android.gms.oss.licenses.v2.OssLicensesMenuActivity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.PrintWriter
import java.net.InetAddress
import com.google.android.gms.oss.licenses.R as OssLicensesR

@Composable
fun SettingsScreen(snackbarHostState: SnackbarHostState) {
    val context = LocalContext.current
    val inspectionMode = LocalInspectionMode.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    var offloadEnabled by remember { mutableStateOf(!inspectionMode && TetherOffloadManager.enabled) }
    var offloadChanging by remember { mutableStateOf(false) }
    val primaryUpstream by if (inspectionMode) {
        remember { mutableStateOf<Upstream?>(null) }
    } else Upstreams.primary.collectAsStateWithLifecycle()
    val fallbackUpstream by if (inspectionMode) {
        remember { mutableStateOf<Upstream?>(null) }
    } else Upstreams.fallback.collectAsStateWithLifecycle()
    val primaryPreference by if (inspectionMode) {
        remember { mutableStateOf<String?>(null) }
    } else rememberPreferenceString(Upstreams.KEY_PRIMARY)
    val fallbackPreference by if (inspectionMode) {
        remember { mutableStateOf<String?>(null) }
    } else rememberPreferenceString(Upstreams.KEY_FALLBACK)
    var masqueradeMode by remember {
        mutableStateOf(if (inspectionMode) {
            MasqueradeMode.MASQUERADE_MODE_SIMPLE
        } else RoutingManager.masqueradeMode)
    }
    var disableIpv4 by remember {
        mutableStateOf(if (inspectionMode) false else RoutingManager.disableIpv4)
    }
    var ipv6Mode by remember {
        mutableStateOf(if (inspectionMode) Ipv6Mode.Block else RoutingManager.ipv6Mode)
    }
    var wifiLockMode by remember {
        mutableStateOf(if (inspectionMode) WifiDoubleLock.Mode.None else WifiDoubleLock.mode)
    }
    val autoStart by if (inspectionMode) {
        remember { mutableStateOf(false) }
    } else rememberPreferenceBoolean(BootReceiver.KEY, false)
    val autoRouteTethered by if (inspectionMode) {
        remember { mutableStateOf(true) }
    } else rememberPreferenceBoolean("service.autoRouteTethered", true)
    val useSystemTempHotspot by if (inspectionMode) {
        remember { mutableStateOf(false) }
    } else rememberPreferenceBoolean(LocalOnlyHotspotService.KEY_USE_SYSTEM, false)
    val routedPrefixPreference by if (inspectionMode) {
        remember { mutableStateOf<String?>(null) }
    } else rememberPreferenceString("service.ipv6.routed_prefix")
    val routedDnsPreference by if (inspectionMode) {
        remember { mutableStateOf<String?>(null) }
    } else rememberPreferenceString("service.ipv6.routed_dns")

    if (!inspectionMode) {
        LaunchedEffect(Unit) {
            WifiDoubleLock.mode = WifiDoubleLock.mode
            wifiLockMode = WifiDoubleLock.mode
            RoutingManager.masqueradeMode = RoutingManager.masqueradeMode
            masqueradeMode = RoutingManager.masqueradeMode
            RoutingManager.disableIpv4 = RoutingManager.disableIpv4
            disableIpv4 = RoutingManager.disableIpv4
            RoutingManager.ipv6Mode = RoutingManager.ipv6Mode
            ipv6Mode = RoutingManager.ipv6Mode
        }
        DisposableEffect(lifecycleOwner, offloadChanging) {
            fun refresh() {
                masqueradeMode = RoutingManager.masqueradeMode
                disableIpv4 = RoutingManager.disableIpv4
                ipv6Mode = RoutingManager.ipv6Mode
                wifiLockMode = WifiDoubleLock.mode
                if (!offloadChanging) offloadEnabled = TetherOffloadManager.enabled
            }
            val observer = object : DefaultLifecycleObserver {
                override fun onResume(owner: LifecycleOwner) = refresh()
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) refresh()
            onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
        }
    }
    SettingsList {
        preferenceGroup(key = R.string.settings_service_clean) {
            row(R.string.settings_service_clean) {
                PreferenceRow(
                    icon = R.drawable.ic_cleaning_services,
                    title = stringResource(R.string.settings_service_clean),
                    summary = stringResource(R.string.settings_service_clean_summary),
                    onClick = { if (!inspectionMode) RoutingManager.clean() },
                )
            }
        }
        preferenceGroup(title = R.string.settings_upstream) {
            row(R.string.settings_service_upstream) {
                val fallback = stringResource(R.string.settings_service_upstream_auto)
                TextPreferenceRow(
                    icon = R.drawable.ic_route,
                    title = R.string.settings_service_upstream,
                    value = primaryPreference.orEmpty(),
                    summary = upstreamSummary(
                        fallback = fallback,
                        preference = primaryPreference,
                        upstream = primaryUpstream,
                    ),
                    description = annotatedStringResource(R.string.settings_service_upstream_help),
                    placeholder = fallback,
                    onValueChange = {
                        if (!inspectionMode) app.pref.edit { putString(Upstreams.KEY_PRIMARY, it.ifBlank { null }) }
                    },
                )
            }
            row(R.string.settings_upstream_fallback) {
                val fallbackLabel = stringResource(R.string.settings_upstream_fallback_auto)
                TextPreferenceRow(
                    icon = R.drawable.ic_alt_route,
                    title = R.string.settings_upstream_fallback,
                    value = fallbackPreference.orEmpty(),
                    summary = upstreamSummary(
                        fallback = fallbackLabel,
                        preference = fallbackPreference,
                        upstream = fallbackUpstream,
                    ),
                    description = annotatedStringResource(R.string.settings_upstream_fallback_help),
                    placeholder = fallbackLabel,
                    onValueChange = {
                        if (!inspectionMode) {
                            app.pref.edit { putString(Upstreams.KEY_FALLBACK, it.ifBlank { null }) }
                        }
                    },
                )
            }
        }
        preferenceGroup(title = R.string.settings_downstream) {
            if (!disableIpv4) row(R.string.settings_service_masquerade) {
                ListPreferenceRow(
                    icon = R.drawable.ic_nat,
                    title = R.string.settings_service_masquerade,
                    entries = listOf(
                        stringResource(R.string.settings_service_masquerade_none),
                        stringResource(R.string.settings_service_masquerade_simple),
                        stringResource(R.string.settings_service_masquerade_netd),
                    ),
                    entrySummaries = listOf(
                        annotatedStringResource(R.string.settings_service_masquerade_none_summary),
                        annotatedStringResource(R.string.settings_service_masquerade_simple_summary),
                        annotatedStringResource(R.string.settings_service_masquerade_netd_summary),
                    ),
                    values = listOf(
                        MasqueradeMode.MASQUERADE_MODE_NONE,
                        MasqueradeMode.MASQUERADE_MODE_SIMPLE,
                        MasqueradeMode.MASQUERADE_MODE_NETD,
                    ),
                    selectedValue = masqueradeMode,
                    onValueChange = {
                        masqueradeMode = it
                        if (!inspectionMode) RoutingManager.masqueradeMode = it
                    },
                )
            }
            row(R.string.settings_service_disable_ipv4) {
                val ipv4ToggleEnabled = ipv6Mode != Ipv6Mode.Block
                PreferenceSwitchRow(
                    icon = R.drawable.ic_science_off,
                    title = stringResource(R.string.settings_service_disable_ipv4),
                    summary = stringResource(R.string.settings_service_disable_ipv4_summary),
                    checked = disableIpv4,
                    enabled = ipv4ToggleEnabled,
                    onDisabledClick = {
                        Toast.makeText(context, R.string.settings_service_disable_ipv4_blocked, Toast.LENGTH_SHORT).show()
                    },
                    onCheckedChange = {
                        RoutingManager.disableIpv4 = it
                        disableIpv4 = it
                    },
                )
            }
            if (ipv6Mode == Ipv6Mode.Routed) {
                row(R.string.settings_service_ipv6_routed_prefix) {
                    PrefixPreferenceRow(
                        icon = R.drawable.ic_broadcast_on_home,
                        title = stringResource(R.string.settings_service_ipv6_routed_prefix),
                        value = routedPrefixPreference.orEmpty(),
                        summary = if (routedPrefixPreference.isNullOrBlank()) {
                            stringResource(R.string.settings_service_ipv6_routed_prefix_auto)
                        } else {
                            routedPrefixPreference!!
                        },
                        description = stringResource(R.string.settings_service_ipv6_routed_prefix_description),
                        placeholder = stringResource(R.string.settings_service_ipv6_routed_prefix_placeholder),
                        onValueChange = {
                            if (!inspectionMode) {
                                app.pref.edit { putString("service.ipv6.routed_prefix", it.ifBlank { null }) }
                            }
                        },
                    )
                }
            }
            if (ipv6Mode == Ipv6Mode.Routed || ipv6Mode == Ipv6Mode.Nat) {
                row(R.string.settings_service_ipv6_routed_dns) {
                    DnsPreferenceRow(
                        icon = R.drawable.ic_dns,
                        title = stringResource(R.string.settings_service_ipv6_routed_dns),
                        value = routedDnsPreference.orEmpty(),
                        summary = if (routedDnsPreference.isNullOrBlank()) {
                            stringResource(R.string.settings_service_ipv6_routed_dns_auto)
                        } else {
                            routedDnsPreference!!
                        },
                        description = stringResource(R.string.settings_service_ipv6_routed_dns_description),
                        placeholder = stringResource(R.string.settings_service_ipv6_routed_dns_placeholder),
                        onValueChange = {
                            if (!inspectionMode) {
                                app.pref.edit { putString("service.ipv6.routed_dns", it.ifBlank { null }) }
                            }
                        },
                    )
                }
            }
            row(R.string.settings_service_ipv6_mode) {
                ListPreferenceRow(
                    icon = R.drawable.ic_counter_6,
                    title = R.string.settings_service_ipv6_mode,
                    entries = listOf(
                        stringResource(R.string.settings_service_ipv6_mode_system),
                        stringResource(R.string.settings_service_ipv6_mode_block),
                        stringResource(R.string.settings_service_ipv6_mode_nat),
                        stringResource(R.string.settings_service_ipv6_mode_routed),
                    ),
                    entrySummaries = listOf(
                        annotatedStringResource(R.string.settings_service_ipv6_mode_system_summary),
                        annotatedStringResource(R.string.settings_service_ipv6_mode_block_summary),
                        annotatedStringResource(R.string.settings_service_ipv6_mode_nat_summary),
                        annotatedStringResource(R.string.settings_service_ipv6_mode_routed_summary),
                    ),
                    values = listOf(Ipv6Mode.System, Ipv6Mode.Block, Ipv6Mode.Nat, Ipv6Mode.Routed),
                    selectedValue = ipv6Mode,
                    entryEnabled = { mode -> !(disableIpv4 && mode == Ipv6Mode.Block) },
                    onDisabledEntryClick = {
                        Toast.makeText(context, R.string.settings_service_ipv6_mode_block_disabled, Toast.LENGTH_SHORT).show()
                    },
                    onValueChange = {
                        ipv6Mode = it
                        if (!inspectionMode) RoutingManager.ipv6Mode = it
                    },
                )
            }
            row(R.string.settings_system_tether_offload) {
                SwitchPreferenceRow(
                    icon = R.drawable.ic_speed,
                    title = R.string.settings_system_tether_offload,
                    summary = stringResource(R.string.settings_system_tether_offload_summary),
                    checked = offloadEnabled,
                    enabled = !offloadChanging,
                    onCheckedChange = { enabled ->
                        if (inspectionMode) {
                            offloadEnabled = enabled
                            return@SwitchPreferenceRow
                        }
                        if (TetherOffloadManager.enabled == enabled) return@SwitchPreferenceRow
                        scope.launch {
                            offloadChanging = true
                            try {
                                TetherOffloadManager.setEnabled(enabled)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                Timber.w(e)
                                snackbarHostState.showLongSnackbar(e.readableMessage)
                            } finally {
                                offloadEnabled = TetherOffloadManager.enabled
                                offloadChanging = false
                            }
                        }
                    },
                )
            }
        }
        preferenceGroup(title = R.string.settings_misc) {
            row(R.string.settings_service_wifi_lock) {
                ListPreferenceRow(
                    icon = R.drawable.ic_wifi_lock,
                    title = R.string.settings_service_wifi_lock,
                    entries = listOf(
                        stringResource(R.string.settings_service_wifi_lock_none),
                        stringResource(R.string.settings_service_wifi_lock_high_perf_v29),
                        stringResource(R.string.settings_service_wifi_lock_low_latency),
                    ),
                    entrySummaries = listOf(
                        annotatedStringResource(R.string.settings_service_wifi_lock_none_summary),
                        annotatedStringResource(R.string.settings_service_wifi_lock_high_perf_v29_summary),
                        annotatedStringResource(R.string.settings_service_wifi_lock_low_latency_summary),
                    ),
                    values = listOf(
                        WifiDoubleLock.Mode.None,
                        WifiDoubleLock.Mode.HighPerf,
                        WifiDoubleLock.Mode.LowLatency,
                    ),
                    selectedValue = wifiLockMode,
                    onValueChange = {
                        wifiLockMode = it
                        if (!inspectionMode) WifiDoubleLock.mode = it
                    },
                )
            }
            if (!autoRouteTethered) row(R.string.settings_service_auto_start) {
                SwitchPreferenceRow(
                    icon = R.drawable.ic_power_settings_new,
                    title = R.string.settings_service_auto_start,
                    summary = stringResource(R.string.settings_service_auto_start_summary),
                    checked = autoStart,
                    onCheckedChange = { enabled ->
                        if (!inspectionMode) {
                            app.pref.edit { putBoolean(BootReceiver.KEY, enabled) }
                            scope.launch { BootReceiver.onUserSettingUpdated(enabled) }
                        }
                    },
                )
            }
            row(R.string.settings_service_auto_route_tethered) {
                SwitchPreferenceRow(
                    icon = R.drawable.ic_hub,
                    title = R.string.settings_service_auto_route_tethered,
                    summary = stringResource(R.string.settings_service_auto_route_tethered_summary),
                    checked = autoRouteTethered,
                    onCheckedChange = { enabled ->
                        if (!inspectionMode) {
                            app.pref.edit { putBoolean("service.autoRouteTethered", enabled) }
                        }
                    },
                )
            }
            if (Build.VERSION.SDK_INT >= 30) row(R.string.settings_service_temp_hotspot_use_system) {
                SwitchPreferenceRow(
                    icon = R.drawable.ic_content_copy,
                    title = R.string.settings_service_temp_hotspot_use_system,
                    summary = stringResource(if (Build.VERSION.SDK_INT >= 31) {
                        R.string.settings_service_temp_hotspot_use_system_summary
                    } else R.string.settings_service_temp_hotspot_use_system_summary_api30),
                    checked = useSystemTempHotspot,
                    onCheckedChange = {
                        if (!inspectionMode) {
                            app.pref.edit { putBoolean(LocalOnlyHotspotService.KEY_USE_SYSTEM, it) }
                        }
                    },
                )
            }
        }
        preferenceGroup(title = R.string.settings_help) {
            row(R.string.settings_misc_source) {
                PreferenceRow(
                    icon = R.drawable.ic_star,
                    title = stringResource(R.string.settings_misc_source),
                    summary = stringResource(R.string.settings_misc_source_summary),
                    onClick = {
                        if (!inspectionMode) {
                            context.launchUrl("https://github.com/Mygod/VPNHotspot/blob/master/README.md")
                        }
                    },
                )
            }
            row(R.string.settings_misc_logcat) {
                PreferenceRow(
                    icon = R.drawable.ic_bug_report,
                    title = stringResource(R.string.settings_misc_logcat),
                    summary = stringResource(R.string.settings_misc_logcat_summary),
                    onClick = {
                        if (!inspectionMode) scope.launch {
                            try {
                                shareLogcat(context)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                Timber.w(e)
                                snackbarHostState.showLongSnackbar(e.readableMessage)
                            }
                        }
                    },
                )
            }
            row(R.string.settings_misc_donate) {
                PreferenceRow(
                    icon = R.drawable.ic_volunteer_activism,
                    title = stringResource(R.string.settings_misc_donate),
                    summary = stringResource(R.string.settings_misc_donate_summary),
                    onClick = { if (!inspectionMode) context.launchUrl("https://mygod.be/donate/") },
                )
            }
            row(OssLicensesR.string.oss_license_title) {
                PreferenceRow(
                    icon = R.drawable.ic_license,
                    title = stringResource(OssLicensesR.string.oss_license_title),
                    summary = stringResource(OssLicensesR.string.preferences_license_summary),
                    onClick = {
                        if (!inspectionMode) {
                            context.startActivity(Intent(context, OssLicensesMenuActivity::class.java))
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun <T> ListPreferenceRow(
    @DrawableRes icon: Int,
    @StringRes title: Int,
    entries: List<String>,
    entrySummaries: List<AnnotatedString>,
    values: List<T>,
    selectedValue: T,
    entryEnabled: (T) -> Boolean = { true },
    onDisabledEntryClick: ((T) -> Unit)? = null,
    onValueChange: (T) -> Unit,
) {
    var selecting by rememberSaveable { mutableStateOf(false) }
    val selectedIndex = values.indexOf(selectedValue)
    PreferenceRow(
        icon = icon,
        title = stringResource(title),
        summary = entries.getOrElse(selectedIndex) { "" },
        onClick = { selecting = true },
    )
    if (selecting) PreferenceSelectionSheet(
        title = stringResource(title),
        entryCount = entries.size,
        selectedIndex = selectedIndex,
        entryLabel = entries::get,
        entrySummary = entrySummaries::getOrNull,
        entryEnabled = { values.getOrNull(it)?.let(entryEnabled) ?: true },
        onDisabledEntryClick = onDisabledEntryClick?.let { callback -> { values.getOrNull(it)?.let(callback) } },
        onDismissRequest = { selecting = false },
        onSelect = { values.getOrNull(it)?.let(onValueChange) },
    )
}

@Composable
private fun TextPreferenceRow(
    @DrawableRes icon: Int,
    @StringRes title: Int,
    value: String,
    summary: AnnotatedString,
    description: AnnotatedString,
    placeholder: String,
    onValueChange: (String) -> Unit,
) {
    var editing by rememberSaveable { mutableStateOf(false) }
    var draft by rememberTextFieldValueAtEnd(value, editing)
    var suggestionsExpanded by remember(editing) { mutableStateOf(false) }
    val suggestions by rememberInterfaceNameSuggestions(!LocalInspectionMode.current && editing)
    val filteredSuggestions = remember(suggestions, draft.text) {
        suggestions.filter { draft.text.isBlank() || it.contains(draft.text, ignoreCase = true) }
    }
    val titleText = stringResource(title)
    LaunchedEffect(editing, suggestions) {
        if (editing && suggestions.isNotEmpty()) suggestionsExpanded = true
    }
    PreferenceRow(
        icon = icon,
        title = titleText,
        summaryContent = { Text(summary) },
        onClick = { editing = true },
    )
    if (editing) {
        val focusRequester = rememberDialogFocusRequester()
        AlertDialog(
            onDismissRequest = { editing = false },
            title = { Text(titleText) },
            text = {
                val menuExpanded = suggestionsExpanded && filteredSuggestions.isNotEmpty()
                val menuScrollState = rememberScrollState()
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text(
                        text = description,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    ExposedDropdownMenuBox(
                        expanded = menuExpanded,
                        onExpandedChange = { suggestionsExpanded = it },
                    ) {
                        OutlinedTextField(
                            value = draft,
                            onValueChange = {
                                draft = it
                                suggestionsExpanded = true
                            },
                            modifier = Modifier
                                .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryEditable)
                                .fillMaxWidth()
                                .focusRequester(focusRequester)
                                .semantics { contentDescription = titleText },
                            placeholder = { Text(placeholder) },
                            trailingIcon = {
                                ExposedDropdownMenuDefaults.TrailingIcon(
                                    expanded = menuExpanded,
                                    modifier = Modifier.menuAnchor(ExposedDropdownMenuAnchorType.SecondaryEditable),
                                )
                            },
                            colors = tonalOutlinedTextFieldColors(),
                            shape = OutlinedTextFieldDefaults.roundedShape,
                            singleLine = true,
                        )
                        ExposedDropdownMenu(
                            expanded = menuExpanded,
                            onDismissRequest = { suggestionsExpanded = false },
                            modifier = Modifier.nonInteractiveVerticalScrollbar(menuScrollState.scrollIndicatorState),
                            scrollState = menuScrollState,
                        ) {
                            for (suggestion in filteredSuggestions) DropdownMenuItem(
                                text = { Text(suggestion) },
                                onClick = {
                                    draft = TextFieldValue(suggestion, TextRange(suggestion.length))
                                    suggestionsExpanded = false
                                },
                            )
                        }
                    }
                }
            },
            confirmButton = {
                DialogConfirmButton(onClick = {
                    onValueChange(draft.text)
                    editing = false
                }) {
                    Text(stringResource(android.R.string.ok))
                }
            },
            dismissButton = {
                DialogDismissButton(onClick = { editing = false }) {
                    Text(stringResource(android.R.string.cancel))
                }
            },
        )
    }
}

@Composable
private fun rememberInterfaceNameSuggestions(active: Boolean): State<List<String>> {
    val lifecycleOwner = LocalLifecycleOwner.current
    return produceState(initialValue = emptyList(), active, lifecycleOwner) {
        value = emptyList() // produceState keeps the last value across key changes
        if (!active) return@produceState
        val interfaceNames = mutableMapOf<Network, List<String>>()
        /**
         * Local networks, such as tethering downstreams and Wi-Fi P2P groups, are never upstream candidates;
         * see the same filter in [Upstreams].
         */
        val localNetworks = mutableSetOf<Network>()
        fun update() {
            value = interfaceNames.values.flatten().distinct().sorted()
        }
        open class Callback : ConnectivityManager.NetworkCallback() {
            override fun onLinkPropertiesChanged(network: Network, properties: LinkProperties) {
                if (network in localNetworks) return
                interfaceNames[network] = properties.allInterfaceNames
                update()
            }

            override fun onLost(network: Network) {
                localNetworks.remove(network)
                interfaceNames.remove(network)
                update()
            }
        }
        val callback = if (Upstreams.localNetworkCapabilitySupported) object : Callback() {
            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                if (networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_LOCAL_NETWORK)) {
                    localNetworks.add(network)
                }
            }
        } else Callback()
        var registered = false
        fun register() {
            if (!registered) {
                Services.registerNetworkCallback(globalNetworkRequestBuilder().apply {
                    removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_RESTRICTED)
                    removeCapability(NetworkCapabilities.NET_CAPABILITY_TRUSTED)
                    removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                }.build(), callback)
                registered = true
            }
        }
        fun unregister() {
            if (registered) {
                Services.connectivity.unregisterNetworkCallback(callback)
                registered = false
            }
        }
        val observer = object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) = register()
            override fun onStop(owner: LifecycleOwner) {
                unregister()
                localNetworks.clear()
                interfaceNames.clear()
                update()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) register()
        awaitDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            unregister()
        }
    }
}

@Composable
private fun SwitchPreferenceRow(
    @DrawableRes icon: Int,
    @StringRes title: Int,
    summary: String,
    checked: Boolean,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit,
) {
    PreferenceSwitchRow(
        icon = icon,
        title = stringResource(title),
        summary = summary,
        checked = checked,
        enabled = enabled,
        onCheckedChange = onCheckedChange,
    )
}

@Composable
private fun upstreamSummary(fallback: String, preference: String?, upstream: Upstream?) = AnnotatedString.fromHtml(
    stringResource(R.string.settings_upstream_current_summary,
        Html.escapeHtml(if (preference.isNullOrEmpty()) fallback else preference),
        mutableMapOf<String, Boolean>().let { interfaces ->
            for (route in upstream?.properties?.allRoutes ?: emptyList()) {
                interfaces.compute(route.`interface` ?: continue) { _, internet ->
                    internet == true || try {
                        route.matches(UPSTREAM_INTERNET_V4_ADDRESS) || route.matches(UPSTREAM_INTERNET_V6_ADDRESS)
                    } catch (e: RuntimeException) {
                        Timber.w(e)
                        false
                    }
                }
            }
            if (interfaces.isEmpty()) "\u2205" else buildString {
                interfaces.entries.forEachIndexed { index, (iface, internet) ->
                    if (index > 0) append(", ")
                    val escaped = Html.escapeHtml(iface)
                    if (internet) append("<b>").append(escaped).append("</b>") else append(escaped)
                }
            }
        }))

@Composable
private fun rememberPreferenceString(key: String): State<String?> {
    val pref = app.pref
    return produceState(initialValue = pref.getString(key, null), key) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { sharedPreferences, changed ->
            if (changed == key) value = sharedPreferences.getString(key, null)
        }
        pref.registerOnSharedPreferenceChangeListener(listener)
        awaitDispose { pref.unregisterOnSharedPreferenceChangeListener(listener) }
    }
}

@Composable
internal fun rememberPreferenceBoolean(key: String, defaultValue: Boolean): State<Boolean> {
    val pref = app.pref
    return produceState(initialValue = pref.getBoolean(key, defaultValue), key, defaultValue) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { sharedPreferences, changed ->
            if (changed == key) value = sharedPreferences.getBoolean(key, defaultValue)
        }
        pref.registerOnSharedPreferenceChangeListener(listener)
        awaitDispose { pref.unregisterOnSharedPreferenceChangeListener(listener) }
    }
}

@Preview(name = "Settings", showBackground = true, widthDp = 420, heightDp = 720)
@Preview(
    name = "Settings - dark",
    showBackground = true,
    widthDp = 420,
    heightDp = 720,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
)
@Composable
private fun SettingsPreview() {
    VpnHotspotPreviewSurface {
        SettingsScreen(snackbarHostState = remember { SnackbarHostState() })
    }
}

@Composable
private fun PrefixPreferenceRow(
    @DrawableRes icon: Int,
    title: String,
    value: String,
    summary: String,
    description: String,
    placeholder: String,
    onValueChange: (String) -> Unit,
) {
    var editing by rememberSaveable { mutableStateOf(false) }
    var draft by rememberTextFieldValueAtEnd(value, editing)
    val focusRequester = rememberDialogFocusRequester()

    val draftText = draft.text.trim()
    val isValid = draftText.isEmpty() || try {
        val parts = draftText.split("/")
        val addr = android.net.InetAddresses.parseNumericAddress(parts[0])
        val len = parts.getOrNull(1)?.toIntOrNull() ?: 64
        addr is java.net.Inet6Address && len == 64
    } catch (_: Exception) {
        false
    }

    PreferenceRow(
        icon = icon,
        title = title,
        summaryContent = { Text(summary) },
        onClick = { editing = true },
    )

    if (editing) {
        AlertDialog(
            onDismissRequest = { editing = false },
            title = { Text(title) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = description,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it },
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(focusRequester),
                        placeholder = { Text(placeholder) },
                        colors = OutlinedTextFieldDefaults.tonalColors(),
                        shape = OutlinedTextFieldDefaults.roundedShape,
                        singleLine = true,
                        isError = !isValid,
                        supportingText = if (!isValid) {
                            { Text(stringResource(R.string.settings_service_ipv6_mode_routed_invalid_cidr), color = MaterialTheme.colorScheme.error) }
                        } else null,
                    )
                }
            },
            confirmButton = {
                DialogConfirmButton(
                    enabled = isValid,
                    onClick = {
                        onValueChange(draft.text.trim())
                        editing = false
                    },
                ) {
                    Text(stringResource(android.R.string.ok))
                }
            },
            dismissButton = {
                DialogDismissButton(onClick = { editing = false }) {
                    Text(stringResource(android.R.string.cancel))
                }
            },
        )
    }
}


@Composable
private fun DnsPreferenceRow(
    @DrawableRes icon: Int,
    title: String,
    value: String,
    summary: String,
    description: String,
    placeholder: String,
    onValueChange: (String) -> Unit,
) {
    var editing by rememberSaveable { mutableStateOf(false) }
    var draft by rememberTextFieldValueAtEnd(value, editing)
    val focusRequester = rememberDialogFocusRequester()

    val draftText = draft.text.trim()
    val isValid = draftText.isEmpty() || try {
        val addr = android.net.InetAddresses.parseNumericAddress(draftText)
        addr is java.net.Inet6Address
    } catch (_: Exception) {
        false
    }

    PreferenceRow(
        icon = icon,
        title = title,
        summaryContent = { Text(summary) },
        onClick = { editing = true },
    )

    if (editing) {
        AlertDialog(
            onDismissRequest = { editing = false },
            title = { Text(title) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = description,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it },
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(focusRequester),
                        placeholder = { Text(placeholder) },
                        colors = OutlinedTextFieldDefaults.tonalColors(),
                        shape = OutlinedTextFieldDefaults.roundedShape,
                        singleLine = true,
                        isError = !isValid,
                        supportingText = if (!isValid) {
                            { Text(stringResource(R.string.settings_service_ipv6_mode_routed_invalid_dns), color = MaterialTheme.colorScheme.error) }
                        } else null,
                    )
                }
            },
            confirmButton = {
                DialogConfirmButton(
                    enabled = isValid,
                    onClick = {
                        onValueChange(draft.text.trim())
                        editing = false
                    },
                ) {
                    Text(stringResource(android.R.string.ok))
                }
            },
            dismissButton = {
                DialogDismissButton(onClick = { editing = false }) {
                    Text(stringResource(android.R.string.cancel))
                }
            },
        )
    }
}

private suspend fun shareLogcat(context: Context) {
    val logUri = withContext(Dispatchers.IO) {
        val logDir = File(context.cacheDir, "log")
        logDir.mkdir()
        val logFile = File.createTempFile("vpnhotspot-", ".log", logDir)
        logFile.outputStream().use { out ->
            PrintWriter(out.bufferedWriter()).use { writer ->
                writer.println("${BuildConfig.VERSION_CODE} is running on API ${Build.VERSION.SDK_INT}")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    writer.println("S extension ${SdkExtensions.getExtensionVersion(Build.VERSION_CODES.S)}")
                }
                writer.println()
            }
        }
        UnblockCentral.openPidFd
        try {
            ProcessBuilder(Dump.LOGCAT, "-d").apply {
                redirectInput(ProcessBuilder.Redirect.from(File("/dev/null")))
                redirectErrorStream(true)
                redirectOutput(ProcessBuilder.Redirect.appendTo(logFile))
            }.start().awaitExit()
        } catch (e: IOException) {
            Timber.w(e)
            logFile.appendText(e.stackTraceToString())
        }
        try {
            RootManager.use {
                it.execute(Dump(logFile.absolutePath))
            }
        } catch (e: Exception) {
            if (e !is CancellationException) Timber.w(e)
            PrintWriter(FileOutputStream(logFile, true)).use { e.printStackTrace(it) }
        }
        FileProvider.getUriForFile(context, "be.mygod.vpnhotspot.log", logFile)
    }
    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND)
        .setType("text/x-log")
        .setFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        .putExtra(Intent.EXTRA_STREAM, logUri), null))
}

private val UPSTREAM_INTERNET_V4_ADDRESS = InetAddress.getByAddress(byteArrayOf(8, 8, 8, 8))
private val UPSTREAM_INTERNET_V6_ADDRESS = InetAddress.getByAddress(byteArrayOf(
    0x20, 0x01, 0x48, 0x60, 0x48, 0x60, 0, 0,
    0, 0, 0, 0, 0, 0, 0x88.toByte(), 0x88.toByte(),
))
