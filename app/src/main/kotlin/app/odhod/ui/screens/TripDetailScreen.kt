package app.odhod.ui.screens

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.DirectionsWalk
import androidx.compose.material.icons.filled.DirectionsBus
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import app.odhod.ui.theme.GlassCard
import app.odhod.ui.components.LocalChromePadding
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.odhod.R
import app.odhod.core.model.Journey
import app.odhod.core.model.JourneyLeg
import app.odhod.core.model.LjubljanaTime
import app.odhod.reminders.ReminderNotificationHelper
import app.odhod.reminders.ScheduleReminderResult
import app.odhod.util.OdhodDateTimeFormatter
import java.time.Duration
import java.time.Instant

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TripDetailScreen(
    journey: Journey,
    fromLabel: String,
    toLabel: String,
    canSaveRoute: Boolean,
    isFavouriteRoute: Boolean,
    reminderFeedback: ScheduleReminderResult?,
    onBack: () -> Unit,
    onToggleFavourite: () -> Unit,
    onScheduleReminder: (leadMinutes: Int, allowInexactFallback: Boolean) -> Unit,
    onClearReminderFeedback: () -> Unit,
) {
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    val shareChooserTitle = stringResource(R.string.share_chooser_title)
    val depDate = LjubljanaTime.localDateOf(journey.departure)
    val dateStr = OdhodDateTimeFormatter.formatShortDate(depDate, locale)

    var showLeadPicker by remember { mutableStateOf(false) }
    var pendingLeadMinutes by remember { mutableStateOf<Int?>(null) }
    var notificationDeniedNotice by remember { mutableStateOf(false) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            notificationDeniedNotice = false
            showLeadPicker = true
        } else {
            notificationDeniedNotice = true
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        TopAppBar(
            colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent, scrolledContainerColor = Color.Transparent),
            title = {
                Column {
                    Text(text = stringResource(R.string.detail_title))
                    Text(
                        text = "$dateStr · ${OdhodDateTimeFormatter.formatTime24h(journey.departure)} → ${OdhodDateTimeFormatter.formatTime24h(journey.arrival)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            navigationIcon = {
                IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.cd_navigate_back),
                    )
                }
            },
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 16.dp + LocalChromePadding.current.calculateBottomPadding()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Action bar: Remind me, Share, Save route
            item {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = {
                            onClearReminderFeedback()
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                !ReminderNotificationHelper.hasNotificationPermission(context)
                            ) {
                                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                notificationDeniedNotice = false
                                showLeadPicker = true
                            }
                        },
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Icon(imageVector = Icons.Default.Notifications, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.size(6.dp))
                        Text(text = stringResource(R.string.action_remind_me))
                    }

                    OutlinedButton(
                        onClick = {
                            val shareText = buildShareText(context, journey, fromLabel, toLabel, dateStr)
                            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, shareText)
                            }
                            context.startActivity(
                                Intent.createChooser(sendIntent, shareChooserTitle),
                            )
                        },
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Icon(imageVector = Icons.Default.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.size(6.dp))
                        Text(text = stringResource(R.string.action_share))
                    }

                    if (canSaveRoute) {
                        OutlinedButton(
                            onClick = onToggleFavourite,
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Icon(
                                imageVector = if (isFavouriteRoute) Icons.Default.Star else Icons.Outlined.StarBorder,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.size(6.dp))
                            Text(
                                text = stringResource(
                                    if (isFavouriteRoute) R.string.action_route_saved else R.string.action_save_route,
                                ),
                            )
                        }
                    }
                }
            }

            // Reminder feedback banner (scheduled exact/inexact, in past, or notification permission denied)
            if (notificationDeniedNotice) {
                item {
                    GlassCard(
                        modifier = Modifier.fillMaxWidth(),
                        tint = MaterialTheme.colorScheme.secondaryContainer,
                    ) {
                        Text(
                            text = stringResource(R.string.reminder_notifications_denied),
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(12.dp),
                        )
                    }
                }
            }
            when (val fb = reminderFeedback) {
                is ScheduleReminderResult.Scheduled -> {
                    item {
                        val alertTime = LjubljanaTime.formatTime24h(Instant.ofEpochMilli(fb.entity.triggerEpochMs))
                        val msg = if (fb.entity.isInexact) {
                            stringResource(R.string.reminder_scheduled_inexact, alertTime)
                        } else {
                            stringResource(R.string.reminder_scheduled_exact, alertTime)
                        }
                        GlassCard(
                            modifier = Modifier.fillMaxWidth(),
                            tint = MaterialTheme.colorScheme.primaryContainer,
                        ) {
                            Text(
                                text = msg,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(12.dp),
                            )
                        }
                    }
                }
                is ScheduleReminderResult.InPast -> {
                    item {
                        GlassCard(
                            modifier = Modifier.fillMaxWidth(),
                            tint = MaterialTheme.colorScheme.errorContainer,
                        ) {
                            Text(
                                text = stringResource(R.string.reminder_past_error),
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(12.dp),
                            )
                        }
                    }
                }
                else -> Unit
            }

            itemsIndexed(journey.legs) { index, leg ->
                // Show transfer wait banner between two Ride legs (either directly or after a Walk)
                if (index > 0 && leg is JourneyLeg.Ride) {
                    val prev = journey.legs[index - 1]
                    val waitMin = Duration.between(prev.arrival, leg.departure).toMinutes().coerceAtLeast(0)
                    if (waitMin > 0 || prev is JourneyLeg.Ride) {
                        Text(
                            text = stringResource(R.string.detail_transfer_wait, waitMin),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.padding(start = 8.dp, bottom = 4.dp),
                        )
                    }
                }

                when (leg) {
                    is JourneyLeg.Ride -> RideLegCard(leg)
                    is JourneyLeg.Walk -> WalkLegCard(leg)
                }
            }
        }
    }

    if (showLeadPicker) {
        AlertDialog(
            onDismissRequest = { showLeadPicker = false },
            title = { Text(text = stringResource(R.string.reminder_dialog_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(5, 10, 15, 30).forEach { minutes ->
                        OutlinedButton(
                            onClick = {
                                showLeadPicker = false
                                pendingLeadMinutes = minutes
                                onScheduleReminder(minutes, false)
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp),
                        ) {
                            Text(
                                text = pluralStringResource(
                                    R.plurals.reminder_minutes_before,
                                    minutes,
                                    minutes,
                                ),
                            )
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showLeadPicker = false }) {
                    Text(text = stringResource(R.string.dialog_cancel))
                }
            },
        )
    }

    if (reminderFeedback is ScheduleReminderResult.ExactAlarmPermissionNeeded) {
        val chosenMinutes = pendingLeadMinutes ?: 10
        AlertDialog(
            onDismissRequest = onClearReminderFeedback,
            title = { Text(text = stringResource(R.string.reminder_exact_denied_title)) },
            text = { Text(text = stringResource(R.string.reminder_exact_denied_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        onClearReminderFeedback()
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            val settingsIntent = Intent(
                                Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                                Uri.parse("package:${context.packageName}"),
                            )
                            runCatching { context.startActivity(settingsIntent) }
                        }
                    },
                ) {
                    Text(text = stringResource(R.string.reminder_open_exact_settings))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        onScheduleReminder(chosenMinutes, true)
                    },
                ) {
                    Text(text = stringResource(R.string.reminder_use_inexact))
                }
            },
        )
    }
}

@Composable
private fun RideLegCard(leg: JourneyLeg.Ride) {
    var expanded by remember { mutableStateOf(false) }

    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.DirectionsBus,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = MaterialTheme.shapes.small,
                ) {
                    Text(
                        text = leg.route.shortName.ifBlank { leg.route.longName },
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
                Text(
                    text = stringResource(R.string.detail_direction, leg.lastStationName),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            // Departure row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = leg.fromStationName,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = OdhodDateTimeFormatter.formatTime24h(leg.departure),
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Bold,
                )
            }

            // Expandable intermediate stops
            if (leg.intermediateStops.isNotEmpty()) {
                val stopsLabel = pluralStringResource(
                    R.plurals.stops_count,
                    leg.intermediateStops.size,
                    leg.intermediateStops.size,
                )
                TextButton(
                    onClick = { expanded = !expanded },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Icon(
                        imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = null,
                    )
                    Spacer(modifier = Modifier.size(4.dp))
                    Text(
                        text = if (expanded) {
                            "${stringResource(R.string.detail_hide_stops)} ($stopsLabel)"
                        } else {
                            "${stringResource(R.string.detail_show_stops)} ($stopsLabel)"
                        },
                    )
                }

                if (expanded) {
                    HorizontalDivider()
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        for (stop in leg.intermediateStops) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 12.dp, top = 2.dp, bottom = 2.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = stop.stationName,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    text = OdhodDateTimeFormatter.formatTime24h(stop.departure),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                    HorizontalDivider()
                }
            }

            // Arrival row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = leg.toStationName,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = OdhodDateTimeFormatter.formatTime24h(leg.arrival),
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

@Composable
private fun WalkLegCard(leg: JourneyLeg.Walk) {
    val mins = (leg.seconds / 60).coerceAtLeast(0)
    val label = if (mins > 0) {
        stringResource(R.string.detail_walk_leg, mins, leg.meters)
    } else {
        stringResource(R.string.detail_walk_leg_short, leg.meters)
    }
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.DirectionsWalk,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                )
                if (leg.fromLabel != leg.toStationName) {
                    Text(
                        text = "${leg.fromLabel} → ${leg.toStationName}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

private fun buildShareText(
    context: Context,
    journey: Journey,
    fromLabel: String,
    toLabel: String,
    dateStr: String,
): String {
    val sb = StringBuilder()
    sb.appendLine(context.getString(R.string.share_header, fromLabel, toLabel, dateStr))
    for (leg in journey.legs) {
        when (leg) {
            is JourneyLeg.Ride -> sb.appendLine(
                context.getString(
                    R.string.share_ride_line,
                    leg.route.shortName.ifBlank { leg.route.longName },
                    leg.lastStationName,
                    leg.fromStationName,
                    OdhodDateTimeFormatter.formatTime24h(leg.departure),
                    leg.toStationName,
                    OdhodDateTimeFormatter.formatTime24h(leg.arrival),
                ),
            )
            is JourneyLeg.Walk -> sb.appendLine(
                context.getString(
                    R.string.share_walk_line,
                    (leg.seconds / 60).coerceAtLeast(1),
                    leg.meters,
                    leg.fromLabel,
                    leg.toStationName,
                ),
            )
        }
    }
    return sb.toString().trim()
}
