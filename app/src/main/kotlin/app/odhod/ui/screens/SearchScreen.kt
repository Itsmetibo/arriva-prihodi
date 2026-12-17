package app.odhod.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import app.odhod.ui.theme.GlassCard
import app.odhod.ui.theme.GlassShape
import app.odhod.ui.components.revealedSwipeWidthPx
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import app.odhod.ui.components.LargeTitle
import app.odhod.ui.components.LocalChromePadding
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.odhod.R
import app.odhod.core.model.LjubljanaTime
import app.odhod.data.settings.AppSettings
import app.odhod.data.timetable.TimetableLoadState
import app.odhod.data.user.RecentSearchEntity
import app.odhod.ui.FavouriteRouteWithNext
import app.odhod.ui.PickerTarget
import app.odhod.ui.SearchUiState
import app.odhod.util.OdhodDateTimeFormatter
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SearchScreen(
    searchState: SearchUiState,
    timetableState: TimetableLoadState,
    settings: AppSettings,
    favourites: List<FavouriteRouteWithNext>,
    recents: List<RecentSearchEntity>,
    onPickStation: (PickerTarget) -> Unit,
    onSwapStations: () -> Unit,
    onSelectDate: (LocalDate) -> Unit,
    onSelectTime: (LocalTime) -> Unit,
    onSearch: () -> Unit,
    onOpenRoute: (String, String) -> Unit,
    onDeleteFavourite: (Long) -> Unit,
    onDeleteRecent: (Long) -> Unit,
    onDismissAppUpdate: (String) -> Unit,
    onRetryLoad: () -> Unit,
) {
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    val today = LjubljanaTime.today()
    val tomorrow = today.plusDays(1)

    var showDatePicker by remember { mutableStateOf(false) }
    var showTimePicker by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = LocalChromePadding.current.calculateTopPadding(), bottom = 16.dp + LocalChromePadding.current.calculateBottomPadding()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { LargeTitle(text = stringResource(R.string.search_title)) }
            // Timetable loading / error banner
            when (timetableState) {
                is TimetableLoadState.Loading -> {
                    item {
                        GlassCard(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier.padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                                Text(text = stringResource(R.string.search_loading_timetable))
                            }
                        }
                    }
                }
                is TimetableLoadState.Error -> {
                    item {
                        GlassCard(
                            modifier = Modifier.fillMaxWidth(),
                            tint = MaterialTheme.colorScheme.errorContainer,
                        ) {
                            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = stringResource(R.string.search_timetable_error, timetableState.message),
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                )
                                Button(onClick = onRetryLoad) {
                                    Text(text = stringResource(R.string.search_retry))
                                }
                            }
                        }
                    }
                }
                is TimetableLoadState.Ready -> {
                    // Freshness indicator: > feedEnd hard warning, > 14d banner, > 7d subtle line
                    val meta = timetableState.metadata
                    val builtDate = runCatching { LjubljanaTime.localDateOf(Instant.parse(meta.builtAtUtc)) }
                        .getOrDefault(today)
                    val ageDays = ChronoUnit.DAYS.between(builtDate, today).coerceAtLeast(0)

                    if (today.isAfter(meta.feedEnd)) {
                        item {
                            GlassCard(
                                modifier = Modifier.fillMaxWidth(),
                                tint = MaterialTheme.colorScheme.errorContainer,
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Warning,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onErrorContainer,
                                    )
                                    Text(
                                        text = stringResource(
                                            R.string.freshness_expired,
                                            OdhodDateTimeFormatter.formatFullDate(meta.feedEnd, locale),
                                        ),
                                        color = MaterialTheme.colorScheme.onErrorContainer,
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                }
                            }
                        }
                    } else if (ageDays > 14) {
                        val ageInt = ageDays.toInt()
                        item {
                            GlassCard(
                                modifier = Modifier.fillMaxWidth(),
                                tint = MaterialTheme.colorScheme.secondaryContainer,
                            ) {
                                Text(
                                    text = pluralStringResource(R.plurals.freshness_stale_14d, ageInt, ageInt),
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.padding(12.dp),
                                )
                            }
                        }
                    } else if (ageDays > 7) {
                        val ageInt = ageDays.toInt()
                        item {
                            Text(
                                text = pluralStringResource(R.plurals.freshness_stale_7d, ageInt, ageInt),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            // Schema-too-new banner
            if (settings.schemaTooNew) {
                item {
                    GlassCard(
                        modifier = Modifier.fillMaxWidth(),
                        tint = MaterialTheme.colorScheme.secondaryContainer,
                    ) {
                        Text(
                            text = stringResource(R.string.banner_schema_too_new),
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(12.dp),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }

            // Dismissible App Update banner (links to GitHub Release APK, never auto-installs)
            settings.visibleAppUpdate?.let { (tag, url) ->
                item {
                    GlassCard(
                        modifier = Modifier.fillMaxWidth(),
                        tint = MaterialTheme.colorScheme.primaryContainer,
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = stringResource(R.string.banner_app_update, tag.removePrefix("app-v")),
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TextButton(onClick = {
                                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
                                    runCatching { context.startActivity(intent) }
                                }) {
                                    Text(text = stringResource(R.string.action_download_update))
                                }
                                TextButton(onClick = { onDismissAppUpdate(tag) }) {
                                    Text(text = stringResource(R.string.action_dismiss))
                                }
                            }
                        }
                    }
                }
            }

            // Main Search Card
            item {
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                val fromValue = when {
                                    searchState.useMyLocationAsOrigin && searchState.isLocatingOrigin ->
                                        stringResource(R.string.search_locating_my_location)
                                    searchState.useMyLocationAsOrigin ->
                                        stringResource(R.string.search_my_location)
                                    else -> searchState.fromStation?.name
                                }
                                StationFieldButton(
                                    label = stringResource(R.string.search_from_label),
                                    value = fromValue,
                                    placeholder = stringResource(R.string.search_from_placeholder),
                                    onClick = { onPickStation(PickerTarget.FROM) },
                                )
                                HorizontalDivider()
                                StationFieldButton(
                                    label = stringResource(R.string.search_to_label),
                                    value = searchState.toStation?.name,
                                    placeholder = stringResource(R.string.search_to_placeholder),
                                    onClick = { onPickStation(PickerTarget.TO) },
                                )
                            }
                            IconButton(
                                onClick = onSwapStations,
                                enabled = !searchState.useMyLocationAsOrigin,
                                modifier = Modifier.size(48.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.SwapVert,
                                    contentDescription = stringResource(R.string.cd_swap_stations),
                                )
                            }
                        }

                        if (searchState.sameStationError) {
                            Text(
                                text = stringResource(R.string.search_same_station_error),
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        if (searchState.originLocationError) {
                            Text(
                                text = stringResource(R.string.search_location_unavailable),
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }

                        // Date + Time chips (FlowRow survives 200% font scale cleanly)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            FilterChip(
                                selected = searchState.selectedDate == today,
                                onClick = { onSelectDate(today) },
                                label = { Text(text = stringResource(R.string.chip_today)) },
                            )
                            FilterChip(
                                selected = searchState.selectedDate == tomorrow,
                                onClick = { onSelectDate(tomorrow) },
                                label = { Text(text = stringResource(R.string.chip_tomorrow)) },
                            )
                            val customSelected = searchState.selectedDate != today && searchState.selectedDate != tomorrow
                            FilterChip(
                                selected = customSelected,
                                onClick = { showDatePicker = true },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Default.CalendarMonth,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                },
                                label = {
                                    Text(
                                        text = if (customSelected) {
                                            OdhodDateTimeFormatter.formatShortDate(searchState.selectedDate, locale)
                                        } else {
                                            stringResource(R.string.chip_pick_date)
                                        },
                                    )
                                },
                            )
                            FilterChip(
                                selected = true,
                                onClick = { showTimePicker = true },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Default.AccessTime,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                },
                                label = {
                                    Text(
                                        text = stringResource(
                                            R.string.chip_time_prefix,
                                            OdhodDateTimeFormatter.formatTime24h(searchState.selectedTime),
                                        ),
                                    )
                                },
                            )
                        }

                        val ready = timetableState is TimetableLoadState.Ready
                        val hasOrigin = searchState.fromStation != null ||
                            (searchState.useMyLocationAsOrigin && searchState.myLocationCoords != null)
                        Button(
                            onClick = onSearch,
                            enabled = ready && hasOrigin && searchState.toStation != null,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 52.dp)
                                .testTag("search_submit_button"),
                        ) {
                            Icon(imageVector = Icons.Default.Search, contentDescription = null)
                            Spacer(modifier = Modifier.size(8.dp))
                            Text(
                                text = stringResource(R.string.action_search),
                                style = MaterialTheme.typography.titleMedium,
                            )
                        }
                    }
                }
            }

            // Favourites section
            if (favourites.isNotEmpty()) {
                item {
                    Text(
                        text = stringResource(R.string.section_favourites),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                items(favourites, key = { "fav_${it.entity.id}" }) { fav ->
                    SwipeToDeleteContainer(onDelete = { onDeleteFavourite(fav.entity.id) }) {
                        GlassCard(
                            modifier = Modifier.fillMaxWidth(),
                            onClick = { onOpenRoute(fav.entity.fromStationName, fav.entity.toStationName) },
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Star,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.secondary,
                                    modifier = Modifier.padding(end = 10.dp),
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = stringResource(
                                            R.string.results_route_header,
                                            fav.entity.fromStationName,
                                            fav.entity.toStationName,
                                        ),
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = FontWeight.Medium,
                                    )
                                    val subtitle = if (fav.nextDepartureTime != null && fav.nextRouteShortName != null) {
                                        stringResource(
                                            R.string.favourite_next_departure,
                                            fav.nextDepartureTime,
                                            fav.nextRouteShortName,
                                        )
                                    } else {
                                        stringResource(R.string.favourite_no_departure_soon)
                                    }
                                    Text(
                                        text = subtitle,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                IconButton(
                                    onClick = { onDeleteFavourite(fav.entity.id) },
                                    modifier = Modifier.size(48.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = stringResource(R.string.cd_delete_item),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Recent searches section
            if (recents.isNotEmpty()) {
                item {
                    Text(
                        text = stringResource(R.string.section_recents),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                items(recents, key = { "rec_${it.id}" }) { rec ->
                    SwipeToDeleteContainer(onDelete = { onDeleteRecent(rec.id) }) {
                        GlassCard(
                            modifier = Modifier.fillMaxWidth(),
                            onClick = { onOpenRoute(rec.fromStationName, rec.toStationName) },
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = Icons.Default.History,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(end = 10.dp),
                                )
                                Text(
                                    text = stringResource(
                                        R.string.results_route_header,
                                        rec.fromStationName,
                                        rec.toStationName,
                                    ),
                                    style = MaterialTheme.typography.bodyLarge,
                                    modifier = Modifier.weight(1f),
                                )
                                IconButton(
                                    onClick = { onDeleteRecent(rec.id) },
                                    modifier = Modifier.size(48.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = stringResource(R.string.cd_delete_item),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showDatePicker) {
        val initialMillis = searchState.selectedDate.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val dpState = rememberDatePickerState(initialSelectedDateMillis = initialMillis)
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    dpState.selectedDateMillis?.let { millis ->
                        val picked = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()
                        onSelectDate(picked)
                    }
                    showDatePicker = false
                }) {
                    Text(text = stringResource(R.string.dialog_ok))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) {
                    Text(text = stringResource(R.string.dialog_cancel))
                }
            },
        ) {
            DatePicker(state = dpState)
        }
    }

    if (showTimePicker) {
        val tpState = rememberTimePickerState(
            initialHour = searchState.selectedTime.hour,
            initialMinute = searchState.selectedTime.minute,
            is24Hour = true,
        )
        AlertDialog(
            onDismissRequest = { showTimePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    onSelectTime(LocalTime.of(tpState.hour, tpState.minute))
                    showTimePicker = false
                }) {
                    Text(text = stringResource(R.string.dialog_ok))
                }
            },
            dismissButton = {
                TextButton(onClick = { showTimePicker = false }) {
                    Text(text = stringResource(R.string.dialog_cancel))
                }
            },
            text = { TimePicker(state = tpState) },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SwipeToDeleteContainer(
    onDelete: () -> Unit,
    content: @Composable () -> Unit,
) {
    val state = rememberSwipeToDismissBoxState()
    LaunchedEffect(state.currentValue) {
        if (state.currentValue == SwipeToDismissBoxValue.EndToStart) {
            onDelete()
        }
    }
    SwipeToDismissBox(
        state = state,
        enableDismissFromStartToEnd = false,
        enableDismissFromEndToStart = true,
        backgroundContent = {
            val revealed = with(LocalDensity.current) {
                revealedSwipeWidthPx(runCatching { state.requireOffset() }.getOrDefault(0f)).toDp()
            }
            if (revealed > 0.dp) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.CenterEnd) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .width(revealed)
                            .background(MaterialTheme.colorScheme.errorContainer, GlassShape)
                            .padding(horizontal = 20.dp),
                        contentAlignment = Alignment.CenterEnd,
                    ) {
                        Icon(
                            imageVector = Icons.Default.Delete,
                            contentDescription = stringResource(R.string.cd_delete_item),
                            tint = MaterialTheme.colorScheme.onErrorContainer,
                        )
                    }
                }
            }
        },
        content = { content() },
    )
}

@Composable
private fun StationFieldButton(
    label: String,
    value: String?,
    placeholder: String,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clickable(onClick = onClick)
            .semantics(mergeDescendants = true) {}
            .padding(vertical = 4.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = value ?: placeholder,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = if (value != null) FontWeight.Medium else FontWeight.Normal,
            color = if (value != null) {
                MaterialTheme.colorScheme.onSurface
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
