package be.mygod.vpnhotspot.ui.profile

import android.widget.Toast
import be.mygod.vpnhotspot.App

import android.net.wifi.SoftApConfiguration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import be.mygod.vpnhotspot.R
import be.mygod.vpnhotspot.net.wifi.WifiCountryCodeManager
import be.mygod.vpnhotspot.profile.HotspotProfile
import be.mygod.vpnhotspot.profile.ProfileManager
import be.mygod.vpnhotspot.profile.ProfileSnapshot
import be.mygod.vpnhotspot.ui.PreferenceRow
import be.mygod.vpnhotspot.ui.VpnHotspotModalBottomSheet
import be.mygod.vpnhotspot.ui.modalBottomSheetListContentPadding
import be.mygod.vpnhotspot.ui.nonInteractiveVerticalScrollbar
import be.mygod.vpnhotspot.ui.showLongSnackbar
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

@Composable
fun ProfilePreferenceRow(
    snackbarHostState: SnackbarHostState,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    var showSheet by rememberSaveable { mutableStateOf(false) }
    val activeProfile by ProfileManager.activeProfile.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        ProfileManager.refreshCurrent()
    }

    val summary = if (activeProfile != null) {
        "${stringResource(R.string.profiles_active)}: ${activeProfile?.name}"
    } else {
        stringResource(R.string.profiles_custom)
    }

    PreferenceRow(
        modifier = modifier,
        icon = R.drawable.ic_style,
        title = stringResource(R.string.profiles_title),
        summary = summary,
        onClick = { showSheet = true },
    )

    if (showSheet) {
        ProfileSelectorSheet(
            parentScope = scope,
            activeProfile = activeProfile,
            snackbarHostState = snackbarHostState,
            onDismiss = { showSheet = false },
        )
    }
}

@Composable
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
fun ProfileSelectorSheet(
    parentScope: CoroutineScope,
    activeProfile: HotspotProfile?,
    snackbarHostState: SnackbarHostState,
    onDismiss: () -> Unit,
) {
    val profiles by ProfileManager.profiles.collectAsStateWithLifecycle()
    var showSaveDialog by rememberSaveable { mutableStateOf(false) }
    var profileToDelete by remember { mutableStateOf<HotspotProfile?>(null) }
    val listState = rememberLazyListState()

    VpnHotspotModalBottomSheet(onDismissRequest = onDismiss) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = stringResource(R.string.profiles_title),
                style = MaterialTheme.typography.titleLarge,
            )
            OutlinedButton(onClick = { showSaveDialog = true }) {
                Icon(
                    painter = painterResource(R.drawable.ic_save),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.profiles_save_current))
            }
        }

        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false),
            contentPadding = modalBottomSheetListContentPadding(),
            verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
        ) {
            if (profiles.isEmpty()) {
                item {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainer,
                        ),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_style),
                                contentDescription = null,
                                modifier = Modifier.size(40.dp),
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                text = stringResource(R.string.profiles_empty),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            } else {
                itemsIndexed(profiles, key = { _, profile -> profile.id }) { index, profile ->
                    val isActive = activeProfile?.id == profile.id
                    ProfileItemRow(
                        index = index,
                        count = profiles.size,
                        profile = profile,
                        isActive = isActive,
                        onSelect = {
                            onDismiss()
                            parentScope.launch {
                                val success = ProfileManager.applyProfile(profile, snackbarHostState)
                                if (success) {
                                    Toast.makeText(App.app, App.app.getString(R.string.profiles_applied, profile.name), Toast.LENGTH_SHORT).show()
                                }
                            }
                        },
                        onDelete = { profileToDelete = profile },
                    )
                }
            }
        }
    }

    if (showSaveDialog) {
        SaveProfileDialog(
            defaultName = activeProfile?.name.orEmpty(),
            onDismiss = { showSaveDialog = false },
            onConfirm = { name ->
                parentScope.launch {
                    val current = ProfileManager.captureCurrentSnapshot()
                    ProfileManager.saveProfile(name, current)
                    showSaveDialog = false
                    Toast.makeText(App.app, App.app.getString(R.string.profiles_saved, name), Toast.LENGTH_SHORT).show()
                }
            },
        )
    }

    profileToDelete?.let { profile ->
        AlertDialog(
            onDismissRequest = { profileToDelete = null },
            title = { Text(stringResource(R.string.profiles_delete_confirm, profile.name)) },
            confirmButton = {
                TextButton(onClick = {
                    ProfileManager.deleteProfile(profile.id)
                    profileToDelete = null
                }) {
                    Text(stringResource(android.R.string.ok))
                }
            },
            dismissButton = {
                TextButton(onClick = { profileToDelete = null }) {
                    Text(stringResource(android.R.string.cancel))
                }
            },
        )
    }
}

@Composable
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private fun ProfileItemRow(
    index: Int,
    count: Int,
    profile: HotspotProfile,
    isActive: Boolean,
    onSelect: () -> Unit,
    onDelete: () -> Unit,
) {
    val snap = profile.snapshot
    val summaryDetails = remember(snap) { formatProfileSummary(snap) }

    SegmentedListItem(
        selected = isActive,
        onClick = onSelect,
        shapes = ListItemDefaults.segmentedShapes(index, count),
        modifier = Modifier.fillMaxWidth(),
        colors = ListItemDefaults.segmentedColors(
            containerColor = if (isActive) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
            } else {
                MaterialTheme.colorScheme.surfaceContainer
            },
        ),
        leadingContent = {
            RadioButton(
                selected = isActive,
                onClick = null,
            )
        },
        supportingContent = if (summaryDetails.isNotEmpty()) {
            {
                Text(
                    text = summaryDetails,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else null,
        trailingContent = {
            IconButton(onClick = onDelete) {
                Icon(
                    painter = painterResource(R.drawable.ic_delete),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(20.dp),
                )
            }
        },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = profile.name,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = if (isActive) FontWeight.Bold else FontWeight.Normal,
            )
            if (isActive) {
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "• ${stringResource(R.string.profiles_active)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

@Composable
private fun SaveProfileDialog(
    defaultName: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var name by rememberSaveable { mutableStateOf(defaultName) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.profiles_save_current)) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(stringResource(R.string.profiles_profile_name)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(name) },
                enabled = name.isNotBlank(),
            ) {
                Text(stringResource(R.string.wifi_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(android.R.string.cancel))
            }
        },
    )
}

private fun formatProfileSummary(snap: ProfileSnapshot): String = buildList {
    if (snap.ssid.isNotEmpty()) add(snap.ssid)
    val security = when (snap.securityType) {
        SoftApConfiguration.SECURITY_TYPE_OPEN -> "Open"
        SoftApConfiguration.SECURITY_TYPE_WPA2_PSK -> "WPA2"
        SoftApConfiguration.SECURITY_TYPE_WPA3_SAE -> "WPA3"
        SoftApConfiguration.SECURITY_TYPE_WPA3_SAE_TRANSITION -> "WPA2/WPA3"
        else -> null
    }
    if (security != null) add(security)

    if (snap.countryCode != null) {
        val flag = WifiCountryCodeManager.countryCodeToEmoji(snap.countryCode)
        add("$flag ${snap.countryCode}")
    }

    if (snap.disableIpv4) add("IPv6 only")
    else if (snap.ipv6Mode.isNotEmpty()) add("IPv6: ${snap.ipv6Mode}")

    if (snap.staticIpActive) add("Static IP")
}.joinToString(" • ")
