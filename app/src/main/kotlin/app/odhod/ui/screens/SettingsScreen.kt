package app.odhod.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import app.odhod.ui.theme.GlassCard
import app.odhod.ui.components.LargeTitle
import app.odhod.ui.components.LocalChromePadding
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import android.os.Build
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.os.LocaleListCompat
import app.odhod.BuildConfig
import app.odhod.util.SEARCH_OFFSET_CHOICES
import app.odhod.R
import app.odhod.config.ExternalLinks
import app.odhod.core.model.LjubljanaTime
import app.odhod.data.settings.AppSettings
import app.odhod.data.settings.AppStyle
import app.odhod.data.settings.ThemeMode
import app.odhod.data.timetable.TimetableLoadState
import app.odhod.data.timetable.TimetableUpdateResult
import app.odhod.data.user.DepartureReminderEntity
import app.odhod.oem.OemCompatibility
import app.odhod.oem.OemFamily
import app.odhod.ui.ManualUpdateUiState
import app.odhod.util.OdhodDateTimeFormatter
import java.time.Instant
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    settings: AppSettings,
    timetableState: TimetableLoadState,
    manualUpdateState: ManualUpdateUiState,
    reminders: List<DepartureReminderEntity>,
    onSetThemeMode: (ThemeMode) -> Unit,
    onSetAppStyle: (AppStyle) -> Unit,
    onSetUseWallpaperColors: (Boolean) -> Unit,
    onSetReduceBlur: (Boolean) -> Unit,
    onSetMaxTransfers: (Int) -> Unit,
    onSetMinTransferMinutes: (Int) -> Unit,
    onSetMaxWalkMeters: (Int) -> Unit,
    onSetSearchOffsetMinutes: (Int) -> Unit,
    onCheckUpdatesNow: () -> Unit,
    onCancelReminder: (Long) -> Unit,
) {
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]

    val currentLocaleTag = AppCompatDelegate.getApplicationLocales().toLanguageTags()
    var selectedLang by remember(currentLocaleTag) {
        mutableStateOf(
            when {
                currentLocaleTag.startsWith("sl") -> "sl"
                currentLocaleTag.startsWith("en") -> "en"
                else -> "system"
            },
        )
    }

    Column(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = LocalChromePadding.current.calculateTopPadding(), bottom = 16.dp + LocalChromePadding.current.calculateBottomPadding()),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item { LargeTitle(text = stringResource(R.string.settings_title)) }
            // Appearance & Language
            item {
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.settings_section_general),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = stringResource(R.string.settings_language),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(
                                "system" to R.string.settings_language_system,
                                "sl" to R.string.settings_language_sl,
                                "en" to R.string.settings_language_en,
                            ).forEach { (tag, labelRes) ->
                                FilterChip(
                                    selected = selectedLang == tag,
                                    onClick = {
                                        selectedLang = tag
                                        val locales = if (tag == "system") {
                                            LocaleListCompat.getEmptyLocaleList()
                                        } else {
                                            LocaleListCompat.forLanguageTags(tag)
                                        }
                                        AppCompatDelegate.setApplicationLocales(locales)
                                    },
                                    label = { Text(text = stringResource(labelRes)) },
                                )
                            }
                        }

                        HorizontalDivider()

                        Text(
                            text = stringResource(R.string.settings_style),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(
                                AppStyle.GLASS to R.string.settings_style_glass,
                                AppStyle.FROSTED to R.string.settings_style_frosted,
                                AppStyle.MATERIAL_YOU to R.string.settings_style_material_you,
                            ).forEach { (style, labelRes) ->
                                FilterChip(
                                    selected = settings.appStyle == style,
                                    onClick = { onSetAppStyle(style) },
                                    label = { Text(text = stringResource(labelRes)) },
                                )
                            }
                        }

                        HorizontalDivider()

                        Text(
                            text = stringResource(R.string.settings_theme),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(
                                ThemeMode.SYSTEM to R.string.settings_theme_system,
                                ThemeMode.LIGHT to R.string.settings_theme_light,
                                ThemeMode.DARK to R.string.settings_theme_dark,
                                ThemeMode.BLACK to R.string.settings_theme_black,
                            ).forEach { (mode, labelRes) ->
                                FilterChip(
                                    selected = settings.themeMode == mode,
                                    onClick = { onSetThemeMode(mode) },
                                    label = { Text(text = stringResource(labelRes)) },
                                )
                            }
                        }
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .toggleable(
                                        value = settings.useWallpaperColors,
                                        role = Role.Switch,
                                        onValueChange = onSetUseWallpaperColors,
                                    ),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(end = 12.dp),
                                ) {
                                    Text(
                                        text = stringResource(R.string.settings_wallpaper_colors),
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                    Text(
                                        text = stringResource(R.string.settings_wallpaper_colors_hint),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Switch(
                                    checked = settings.useWallpaperColors,
                                    onCheckedChange = null,
                                )
                            }
                        }
                        if (settings.appStyle != AppStyle.MATERIAL_YOU && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .toggleable(
                                        value = settings.reduceBlur,
                                        role = Role.Switch,
                                        onValueChange = onSetReduceBlur,
                                    ),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(end = 12.dp),
                                ) {
                                    Text(
                                        text = stringResource(R.string.settings_reduce_blur),
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                    Text(
                                        text = stringResource(R.string.settings_reduce_blur_hint),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Switch(
                                    checked = settings.reduceBlur,
                                    onCheckedChange = null,
                                )
                            }
                        }
                    }
                }
            }

            // Routing preferences
            item {
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.settings_section_routing),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )

                        Text(text = stringResource(R.string.settings_max_transfers, settings.maxTransfers))
                        Slider(
                            value = settings.maxTransfers.toFloat(),
                            onValueChange = { onSetMaxTransfers(it.roundToInt()) },
                            valueRange = 0f..4f,
                            steps = 3,
                        )

                        Text(text = stringResource(R.string.settings_min_transfer, settings.minTransferMinutes))
                        Slider(
                            value = settings.minTransferMinutes.toFloat(),
                            onValueChange = { onSetMinTransferMinutes(it.roundToInt()) },
                            valueRange = 1f..10f,
                            steps = 8,
                        )

                        Text(text = stringResource(R.string.settings_max_walk, settings.maxWalkMeters))
                        Slider(
                            value = settings.maxWalkMeters.toFloat(),
                            onValueChange = {
                                val snapped = ((it / 50f).roundToInt() * 50).coerceIn(200, 1000)
                                onSetMaxWalkMeters(snapped)
                            },
                            valueRange = 200f..1000f,
                            steps = 15,
                        )
                        HorizontalDivider()
                        Text(
                            text = stringResource(R.string.settings_search_from),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SEARCH_OFFSET_CHOICES.forEach { minutes ->
                                FilterChip(
                                    selected = settings.searchOffsetMinutes == minutes,
                                    onClick = { onSetSearchOffsetMinutes(minutes) },
                                    label = {
                                        Text(
                                            text = if (minutes == 0) {
                                                stringResource(R.string.settings_search_from_now)
                                            } else {
                                                pluralStringResource(R.plurals.departs_in_minutes, minutes, minutes)
                                            },
                                        )
                                    },
                                )
                            }
                        }
                        Text(
                            text = stringResource(R.string.settings_same_station_note),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            // Timetable Data & Update Check
            item {
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.settings_section_timetable),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        if (timetableState is TimetableLoadState.Ready) {
                            val meta = timetableState.metadata
                            val builtDate = OdhodDateTimeFormatter.formatFullDateFromUtcIso(meta.builtAtUtc, locale)
                            Text(
                                text = stringResource(R.string.settings_timetable_info, builtDate, meta.feedVersion),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Text(
                                text = stringResource(
                                    R.string.settings_timetable_validity,
                                    OdhodDateTimeFormatter.formatFullDate(meta.feedStart, locale),
                                    OdhodDateTimeFormatter.formatFullDate(meta.feedEnd, locale),
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }

                        Button(
                            onClick = onCheckUpdatesNow,
                            enabled = manualUpdateState !is ManualUpdateUiState.Checking,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp),
                        ) {
                            Text(
                                text = stringResource(
                                    if (manualUpdateState is ManualUpdateUiState.Checking) {
                                        R.string.settings_checking_updates
                                    } else {
                                        R.string.settings_check_updates
                                    },
                                ),
                            )
                        }

                        if (manualUpdateState is ManualUpdateUiState.Done) {
                            val statusText = when (val r = manualUpdateState.result) {
                                is TimetableUpdateResult.UpToDate -> stringResource(R.string.settings_update_up_to_date)
                                is TimetableUpdateResult.Updated -> stringResource(R.string.settings_update_success, r.feedVersion)
                                is TimetableUpdateResult.SchemaTooNew -> stringResource(R.string.settings_update_schema_new)
                                is TimetableUpdateResult.NetworkError -> stringResource(R.string.settings_update_offline)
                                is TimetableUpdateResult.ChecksumMismatch,
                                is TimetableUpdateResult.ValidationFailed,
                                is TimetableUpdateResult.RestoredFromBackup,
                                -> stringResource(R.string.settings_update_retry_later)
                            }
                            Text(
                                text = statusText,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
            }

            // Active Departure Reminders
            item {
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.settings_section_reminders),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        if (reminders.isEmpty()) {
                            Text(
                                text = stringResource(R.string.settings_reminders_none),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            reminders.forEachIndexed { idx, reminder ->
                                if (idx > 0) HorizontalDivider()
                                val depInstant = Instant.ofEpochSecond(reminder.departureEpochSec)
                                val depTime = OdhodDateTimeFormatter.formatTime24h(depInstant)
                                val depDate = OdhodDateTimeFormatter.formatShortDate(
                                    LjubljanaTime.localDateOf(depInstant),
                                    locale,
                                )
                                val alertTime = OdhodDateTimeFormatter.formatTime24h(
                                    Instant.ofEpochMilli(reminder.triggerEpochMs),
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(2.dp),
                                    ) {
                                        Text(
                                            text = stringResource(
                                                R.string.settings_reminder_row_title,
                                                reminder.routeShortName,
                                                reminder.fromStationName,
                                                reminder.toStationName,
                                            ),
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium,
                                        )
                                        Text(
                                            text = stringResource(
                                                R.string.settings_reminder_row_subtitle,
                                                "$depDate $depTime",
                                                alertTime,
                                            ),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        if (reminder.isInexact) {
                                            Text(
                                                text = stringResource(R.string.settings_reminders_inexact_note),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.secondary,
                                            )
                                        }
                                    }
                                    TextButton(
                                        onClick = { onCancelReminder(reminder.id) },
                                        modifier = Modifier.heightIn(min = 48.dp),
                                    ) {
                                        Text(text = stringResource(R.string.settings_reminders_cancel))
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Background & Phone Compatibility (Realme / ColorOS, Xiaomi / HyperOS, Vivo, Huawei / Honor, etc.)
            item {
                val oemFamily = remember { OemCompatibility.detectOemFamily() }
                val ignoringBattery = remember(context) { OemCompatibility.isIgnoringBatteryOptimizations(context) }
                val hasAutoStart = remember(context, oemFamily) {
                    OemCompatibility.findAutoStartIntent(context, oemFamily) != null
                }
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.settings_section_background),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = stringResource(
                                if (ignoringBattery) {
                                    R.string.settings_battery_unrestricted
                                } else {
                                    R.string.settings_battery_restricted
                                },
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (ignoringBattery) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                        val oemTipRes = when (oemFamily) {
                            OemFamily.REALME_OPPO_ONEPLUS -> R.string.settings_oem_tip_realme_oppo
                            OemFamily.XIAOMI_HYPEROS -> R.string.settings_oem_tip_xiaomi
                            OemFamily.VIVO_IQOO -> R.string.settings_oem_tip_vivo
                            OemFamily.HUAWEI_HONOR -> R.string.settings_oem_tip_huawei
                            OemFamily.SAMSUNG, OemFamily.GENERIC -> R.string.settings_oem_tip_generic
                        }
                        Text(
                            text = stringResource(oemTipRes),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedButton(
                                onClick = { OemCompatibility.openBatterySettings(context) },
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) {
                                Text(text = stringResource(R.string.settings_open_battery_settings))
                            }
                            if (hasAutoStart) {
                                OutlinedButton(
                                    onClick = { OemCompatibility.openAutoStartOrAppSettings(context, oemFamily) },
                                    modifier = Modifier.heightIn(min = 48.dp),
                                ) {
                                    Text(text = stringResource(R.string.settings_open_autostart_settings))
                                }
                            }
                        }
                    }
                }
            }

            // About Card (Required Attribution, Unofficial Disclaimer, Privacy, Ticket Prices Link)
            item {
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.settings_section_about),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = stringResource(R.string.about_version, BuildConfig.VERSION_NAME),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Text(
                            text = stringResource(R.string.about_unofficial),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                        )
                        Text(
                            text = stringResource(R.string.about_data_attribution),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = stringResource(R.string.about_map_attribution),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = stringResource(R.string.about_privacy),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        OutlinedButton(
                            onClick = {
                                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(ExternalLinks.ARRIVA_TICKET_PRICES_URL))
                                runCatching { context.startActivity(intent) }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp),
                        ) {
                            Text(text = stringResource(R.string.about_ticket_prices_link))
                        }
                    }
                }
            }
        }
    }
}
