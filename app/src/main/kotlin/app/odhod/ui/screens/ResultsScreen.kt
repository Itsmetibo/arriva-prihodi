package app.odhod.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.DirectionsWalk
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import app.odhod.ui.theme.GlassCard
import app.odhod.ui.components.LocalChromePadding
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import app.odhod.util.minutesUntil
import java.time.Instant
import kotlinx.coroutines.delay
import androidx.compose.runtime.produceState
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.odhod.R
import app.odhod.core.model.Journey
import app.odhod.core.model.JourneyLeg
import app.odhod.core.model.LjubljanaTime
import app.odhod.ui.ResultsUiState
import app.odhod.util.OdhodDateTimeFormatter
import java.time.Duration

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ResultsScreen(
    state: ResultsUiState,
    onBack: () -> Unit,
    onToggleFavourite: () -> Unit,
    onEarlier: () -> Unit,
    onLater: () -> Unit,
    onTryTomorrow: () -> Unit,
    onJourneyClick: (Journey) -> Unit,
) {
    val locale = LocalConfiguration.current.locales[0]
    val windowDate = LjubljanaTime.localDateOf(state.windowStart)
    val dateLabel = OdhodDateTimeFormatter.formatShortDate(windowDate, locale)
    val startTimeLabel = OdhodDateTimeFormatter.formatTime24h(state.windowStart)
    val listState = rememberLazyListState()
    LaunchedEffect(state.windowStart, state.fromLabel, state.toLabel, state.isLoading) {
        if (!state.isLoading) {
            listState.scrollToItem(0)
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        TopAppBar(
            colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent, scrolledContainerColor = Color.Transparent),
            title = {
                Column {
                    Text(
                        text = stringResource(R.string.results_route_header, state.fromLabel, state.toLabel),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "$dateLabel · ${stringResource(R.string.chip_time_prefix, startTimeLabel)}",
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
            actions = {
                if (state.fromStationId != null && state.toStationId != null) {
                    IconButton(onClick = onToggleFavourite, modifier = Modifier.size(48.dp)) {
                        Icon(
                            imageVector = if (state.isFavouriteRoute) Icons.Default.Star else Icons.Outlined.StarBorder,
                            contentDescription = stringResource(R.string.cd_toggle_favourite_route),
                            tint = if (state.isFavouriteRoute) {
                                MaterialTheme.colorScheme.secondary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                }
            },
        )

        if (state.isLoading) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 16.dp + LocalChromePadding.current.calculateBottomPadding()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item {
                    OutlinedButton(
                        onClick = onEarlier,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp),
                    ) {
                        Text(text = stringResource(R.string.results_earlier))
                    }
                }

                if (state.journeys.isEmpty()) {
                    item {
                        GlassCard(modifier = Modifier.fillMaxWidth()) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.results_empty_title),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = stringResource(R.string.results_empty_suggestion),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Spacer(modifier = Modifier.size(4.dp))
                                OutlinedButton(
                                    onClick = onTryTomorrow,
                                    modifier = Modifier.heightIn(min = 48.dp),
                                ) {
                                    Text(text = stringResource(R.string.results_try_tomorrow))
                                }
                            }
                        }
                    }
                } else {
                    items(
                        items = state.journeys,
                        key = { j ->
                            val firstTrip = j.legs.filterIsInstance<JourneyLeg.Ride>().firstOrNull()?.tripId.orEmpty()
                            "${j.departure.epochSecond}_${j.arrival.epochSecond}_${j.transfers}_${j.totalWalkMeters}_$firstTrip"
                        },
                    ) { journey ->
                        JourneyResultCard(
                            journey = journey,
                            onClick = { onJourneyClick(journey) },
                        )
                    }
                }

                item {
                    OutlinedButton(
                        onClick = onLater,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp),
                    ) {
                        Text(text = stringResource(R.string.results_later))
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun JourneyResultCard(
    journey: Journey,
    onClick: () -> Unit,
) {
    val depStr = OdhodDateTimeFormatter.formatTime24h(journey.departure)
    val arrStr = OdhodDateTimeFormatter.formatTime24h(journey.arrival)
    val depDate = LjubljanaTime.localDateOf(journey.departure)
    val arrDate = LjubljanaTime.localDateOf(journey.arrival)
    val crossesDay = arrDate.isAfter(depDate)

    val durationMin = Duration.between(journey.departure, journey.arrival).toMinutes().coerceAtLeast(0)
    val durationText = if (durationMin >= 60) {
        stringResource(R.string.results_duration_hours_minutes, durationMin / 60, durationMin % 60)
    } else {
        stringResource(R.string.results_duration_minutes, durationMin)
    }

    val transfersText = if (journey.transfers == 0) {
        stringResource(R.string.results_direct)
    } else {
        pluralStringResource(R.plurals.transfers_count, journey.transfers, journey.transfers)
    }

    val rides = journey.legs.filterIsInstance<JourneyLeg.Ride>()

    GlassCard(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("journey_card"),
        onClick = onClick,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "$depStr → $arrStr",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    if (crossesDay) {
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            shape = MaterialTheme.shapes.small,
                        ) {
                            Text(
                                text = stringResource(R.string.results_next_day_badge),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
                DepartureCountdownText(departure = journey.departure)
                Text(
                    text = durationText,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold,
                )
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                rides.forEach { ride ->
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = MaterialTheme.shapes.small,
                    ) {
                        Text(
                            text = ride.route.shortName.ifBlank { ride.route.longName },
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                }
                Text(
                    text = transfersText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (journey.hasWalk) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.DirectionsWalk,
                        contentDescription = stringResource(R.string.cd_walk_included),
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // Show factual last-stop direction of the first ride (never labeled as headsign)
            rides.firstOrNull()?.let { first ->
                Text(
                    text = stringResource(R.string.detail_direction, first.lastStationName),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * Isolated leaf composable for the live "in N min" countdown: recomposes only this label every
 * 20 seconds (and only while the departure is within 65 minutes), keeping the surrounding list idle.
 */
@Composable
private fun DepartureCountdownText(departure: Instant) {
    val countdownMinutes by produceState(
        initialValue = minutesUntil(Instant.now(), departure),
        key1 = departure,
    ) {
        while (true) {
            val now = Instant.now()
            val mins = minutesUntil(now, departure)
            value = mins
            val secsUntil = Duration.between(now, departure).seconds
            if (secsUntil < -60L || secsUntil > 3_900L) break
            delay(20_000L)
        }
    }
    val mins = countdownMinutes ?: return
    Text(
        text = if (mins == 0) {
            stringResource(R.string.departs_now)
        } else {
            pluralStringResource(R.plurals.departs_in_minutes, mins, mins)
        },
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.secondary,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.testTag("countdown"),
    )
}
