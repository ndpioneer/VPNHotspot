package be.mygod.vpnhotspot.ui.apconfiguration

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import be.mygod.vpnhotspot.R
import be.mygod.vpnhotspot.net.wifi.WifiCountryCodeManager
import be.mygod.vpnhotspot.ui.PreferenceRow
import be.mygod.vpnhotspot.ui.VpnHotspotModalBottomSheet
import be.mygod.vpnhotspot.ui.annotatedStringResource
import be.mygod.vpnhotspot.ui.modalBottomSheetListContentPadding
import java.util.Locale

@Composable
fun CountryCodeApRow() {
    val currentCode by WifiCountryCodeManager.countryCodeFlow.collectAsStateWithLifecycle()
    var selecting by rememberSaveable { mutableStateOf(false) }

    val countries = remember { WifiCountryCodeManager.availableCountries }
    val currentCountry = remember(currentCode) {
        currentCode?.let { code -> countries.firstOrNull { it.code.equals(code, ignoreCase = true) } }
    }

    val summaryText = if (currentCode.isNullOrEmpty()) {
        stringResource(R.string.wifi_country_code_system_default)
    } else {
        val flag = currentCountry?.emoji ?: WifiCountryCodeManager.countryCodeToEmoji(currentCode.orEmpty())
        val name = currentCountry?.name ?: currentCode.orEmpty()
        "$flag $currentCode — $name"
    }

    PreferenceRow(
        icon = R.drawable.ic_public,
        title = stringResource(R.string.wifi_country_code_title),
        summary = summaryText,
        onClick = { selecting = true },
    )

    if (selecting) {
        CountryCodeSelectionSheet(
            currentCode = currentCode,
            countries = countries,
            onDismiss = { selecting = false },
            onSelect = { selected ->
                WifiCountryCodeManager.countryCode = selected
                selecting = false
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CountryCodeSelectionSheet(
    currentCode: String?,
    countries: List<WifiCountryCodeManager.CountryInfo>,
    onDismiss: () -> Unit,
    onSelect: (String?) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    val trimmedQuery = remember(query) { query.trim().lowercase(Locale.ROOT) }

    val filtered = remember(trimmedQuery, countries) {
        if (trimmedQuery.isEmpty()) countries
        else countries.filter {
            it.code.lowercase(Locale.ROOT).contains(trimmedQuery) ||
                it.name.lowercase(Locale.ROOT).contains(trimmedQuery)
        }
    }

    VpnHotspotModalBottomSheet(onDismissRequest = onDismiss, skipPartiallyExpanded = true) {
        Text(
            text = stringResource(R.string.wifi_country_code_title),
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
            style = MaterialTheme.typography.titleLarge,
        )
        Text(
            text = annotatedStringResource(R.string.wifi_country_code_help),
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text(stringResource(R.string.wifi_country_code_search_hint)) },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 8.dp),
            singleLine = true,
            trailingIcon = if (query.isNotEmpty()) {
                {
                    IconButton(onClick = { query = "" }) {
                        Icon(painterResource(R.drawable.ic_close), contentDescription = null)
                    }
                }
            } else null,
        )

        val listState = rememberLazyListState()
        val totalCount = if (trimmedQuery.isEmpty()) filtered.size + 1 else filtered.size
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 280.dp)
                .weight(1f, fill = false)
                .imePadding(),
            contentPadding = modalBottomSheetListContentPadding(),
            verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(
                androidx.compose.material3.ListItemDefaults.SegmentedGap
            ),
        ) {
            if (trimmedQuery.isEmpty()) {
                item(key = "__system_default__") {
                    be.mygod.vpnhotspot.ui.PreferenceSelectionRow(
                        index = 0,
                        count = totalCount,
                        selected = currentCode.isNullOrEmpty(),
                        title = stringResource(R.string.wifi_country_code_system_default),
                    ) {
                        onSelect(null)
                    }
                }
            }

            items(filtered.size, key = { filtered[it].code }) { i ->
                val country = filtered[i]
                val index = if (trimmedQuery.isEmpty()) i + 1 else i
                val isSelected = currentCode.equals(country.code, ignoreCase = true)
                be.mygod.vpnhotspot.ui.PreferenceSelectionRow(
                    index = index,
                    count = totalCount,
                    selected = isSelected,
                    title = "${country.emoji}  ${country.code} — ${country.name}",
                ) {
                    onSelect(country.code)
                }
            }
        }
    }
}
