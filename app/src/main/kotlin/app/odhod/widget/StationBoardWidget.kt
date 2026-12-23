package app.odhod.widget

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import app.odhod.MainActivity
import app.odhod.R
import app.odhod.core.model.LjubljanaTime
import app.odhod.data.timetable.TimetableLoadState
import dagger.hilt.android.EntryPointAccessors
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.Instant

@Serializable
data class StationBoardRow(
    val depTime: String,
    val routeShortName: String,
    val lastStationName: String,
    val isNextDay: Boolean = false,
)

@Serializable
data class StationBoardSnapshot(
    val stationName: String?,
    val departures: List<StationBoardRow>,
    val updatedAtTime: String,
    val look: String = "MATERIAL_YOU",
    val bgAlphaPercent: Int = 100,
    val accentIndex: Int = 0,
    val largeText: Boolean = false,
) {
    val style: WidgetStyle
        get() = WidgetStyle(
            look = runCatching { WidgetLook.valueOf(look) }.getOrDefault(WidgetLook.MATERIAL_YOU),
            bgAlphaPercent = bgAlphaPercent,
            accentIndex = accentIndex,
            largeText = largeText,
        )
}

/**
 * Station Departure Board widget: displays upcoming offline Arriva departures from any chosen station
 * with line chips and factual "→ last stop" direction. Tapping opens Odhod pre-filled with that station.
 */
class StationBoardWidget : GlanceAppWidget() {
    override val stateDefinition = PreferencesGlanceStateDefinition
    override val sizeMode = SizeMode.Responsive(setOf(SMALL_SIZE, MEDIUM_SIZE, TALL_SIZE))

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val initial = computeSnapshot(context, id)
        writeSnapshotToState(context, id, initial)

        provideContent {
            val prefs = currentState<Preferences>()
            val snapshot = readSnapshotFromPrefs(prefs) ?: initial
            OdhodGlanceTheme {
                StationBoardContent(context = context, snapshot = snapshot)
            }
        }
    }

    override suspend fun onDelete(context: Context, glanceId: GlanceId) {
        super.onDelete(context, glanceId)
        val ep = EntryPointAccessors.fromApplication(context.applicationContext, WidgetEntryPoint::class.java)
        val manager = GlanceAppWidgetManager(context)
        runCatching {
            val appWidgetId = manager.getAppWidgetId(glanceId)
            ep.stationWidgetConfigDao().deleteByWidgetId(appWidgetId)
        }
        WidgetRefreshWorker.cancelPeriodicIfNoWidgets(context, excludingGlanceId = glanceId)
    }

    companion object {
        private val KEY_SNAPSHOT_JSON = stringPreferencesKey("station_widget_snapshot_v1")
        const val MAX_ROWS = 6
        private val json = Json { ignoreUnknownKeys = true }

        suspend fun refreshOne(context: Context, glanceId: GlanceId) {
            val snapshot = computeSnapshot(context, glanceId)
            writeSnapshotToState(context, glanceId, snapshot)
            StationBoardWidget().update(context, glanceId)
        }

        suspend fun refreshAll(context: Context) {
            val manager = GlanceAppWidgetManager(context)
            val ids = manager.getGlanceIds(StationBoardWidget::class.java)
            for (glanceId in ids) {
                runCatching { refreshOne(context, glanceId) }
            }
        }

        private suspend fun writeSnapshotToState(
            context: Context,
            glanceId: GlanceId,
            snapshot: StationBoardSnapshot,
        ) {
            updateAppWidgetState(context, PreferencesGlanceStateDefinition, glanceId) { prefs ->
                prefs.toMutablePreferences().apply {
                    this[KEY_SNAPSHOT_JSON] = json.encodeToString(snapshot)
                }
            }
        }

        private fun readSnapshotFromPrefs(prefs: Preferences): StationBoardSnapshot? =
            prefs[KEY_SNAPSHOT_JSON]?.let { runCatching { json.decodeFromString<StationBoardSnapshot>(it) }.getOrNull() }

        internal suspend fun computeSnapshot(context: Context, id: GlanceId): StationBoardSnapshot {
            val now = Instant.now()
            val updatedTime = LjubljanaTime.formatTime24h(now)
            val ep = EntryPointAccessors.fromApplication(context.applicationContext, WidgetEntryPoint::class.java)
            val appWidgetId = GlanceAppWidgetManager(context).getAppWidgetId(id)
            val config = ep.stationWidgetConfigDao().getByWidgetId(appWidgetId)
                ?: return StationBoardSnapshot(
                    stationName = null,
                    departures = emptyList(),
                    updatedAtTime = updatedTime,
                )
            val style = config.style()
            fun snapshotWith(rows: List<StationBoardRow>) = StationBoardSnapshot(
                stationName = config.stationName,
                departures = rows,
                updatedAtTime = updatedTime,
                look = style.look.name,
                bgAlphaPercent = style.bgAlphaPercent,
                accentIndex = style.accentIndex,
                largeText = style.largeText,
            )

            val repo = ep.timetableRepository()
            if (repo.state.value !is TimetableLoadState.Ready) {
                repo.initialize(ep.timetableUpdateManager())
            }
            val ready = repo.ensureLoaded() ?: return snapshotWith(emptyList())
            val station = ready.graph.stationInfoByName(config.stationName) ?: return snapshotWith(emptyList())

            val deps = ready.graph.nextDeparturesFromStation(
                stationId = station.id,
                fromInstant = now,
                windowMinutes = 720,
                limit = MAX_ROWS,
            )
            val today = LjubljanaTime.localDateOf(now)
            val rows = deps.map { d ->
                StationBoardRow(
                    depTime = LjubljanaTime.formatTime24h(d.departure),
                    routeShortName = d.route.shortName.ifBlank { d.route.longName },
                    lastStationName = d.lastStationName,
                    isNextDay = LjubljanaTime.localDateOf(d.departure).isAfter(today),
                )
            }
            return snapshotWith(rows)
        }
    }
}

private val SMALL_SIZE = DpSize(110.dp, 40.dp)
private val MEDIUM_SIZE = DpSize(180.dp, 110.dp)
private val TALL_SIZE = DpSize(250.dp, 200.dp)

@Composable
private fun StationBoardContent(
    context: Context,
    snapshot: StationBoardSnapshot,
) {
    val size = LocalSize.current
    val colors = resolveGlanceColors(context, snapshot.style)
    val scale = if (snapshot.largeText) 1.2f else 1f
    val compact = size.height < 100.dp
    val maxRows = when {
        compact -> 1
        size.height < 180.dp -> 3
        else -> StationBoardWidget.MAX_ROWS
    }

    val openIntent = Intent(context, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        if (snapshot.stationName != null) {
            putExtra(MainActivity.EXTRA_WIDGET_STATION, snapshot.stationName)
        }
    }

    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .then(colors.bgModifier)
            .cornerRadius(colors.cornerRadius)
            .clickable(actionStartActivity(openIntent))
            .padding(horizontal = 12.dp, vertical = if (compact) 6.dp else 10.dp),
        verticalAlignment = if (compact) Alignment.CenterVertically else Alignment.Top,
    ) {
        if (snapshot.stationName == null) {
            Text(
                text = context.getString(R.string.widget_station_label),
                style = TextStyle(color = colors.accent, fontSize = (15 * scale).sp, fontWeight = FontWeight.Bold),
            )
            return@Column
        }

        if (!compact) {
            Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = snapshot.stationName,
                    style = TextStyle(color = colors.accent, fontSize = (14 * scale).sp, fontWeight = FontWeight.Bold),
                    maxLines = 1,
                    modifier = GlanceModifier.defaultWeight(),
                )
                Image(
                    provider = ImageProvider(R.drawable.ic_widget_refresh),
                    contentDescription = context.getString(R.string.widget_cd_refresh),
                    colorFilter = ColorFilter.tint(colors.muted),
                    modifier = GlanceModifier
                        .size(36.dp)
                        .padding(6.dp)
                        .clickable(actionRunCallback<RefreshStationWidgetAction>()),
                )
            }
            Spacer(modifier = GlanceModifier.height(4.dp))
        }

        val rows = snapshot.departures.take(maxRows)
        if (rows.isEmpty()) {
            Text(
                text = context.getString(R.string.widget_no_departures),
                style = TextStyle(color = colors.muted, fontSize = (12 * scale).sp),
                maxLines = 1,
            )
        } else if (compact) {
            val row = rows.first()
            Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = row.depTime,
                    style = TextStyle(color = colors.text, fontSize = (22 * scale).sp, fontWeight = FontWeight.Bold),
                )
                Spacer(modifier = GlanceModifier.width(8.dp))
                Column(modifier = GlanceModifier.defaultWeight()) {
                    if (row.routeShortName.isNotBlank()) {
                        GlanceRouteChip(row.routeShortName, colors, scale)
                    }
                    Text(
                        text = context.getString(R.string.detail_direction, row.lastStationName),
                        style = TextStyle(color = colors.muted, fontSize = (11 * scale).sp),
                        maxLines = 1,
                    )
                }
            }
        } else {
            for (row in rows) {
                Row(
                    modifier = GlanceModifier.fillMaxWidth().padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = row.depTime,
                        style = TextStyle(color = colors.text, fontSize = (14 * scale).sp, fontWeight = FontWeight.Bold),
                    )
                    if (row.isNextDay) {
                        Spacer(modifier = GlanceModifier.width(4.dp))
                        Text(
                            text = context.getString(R.string.results_next_day_badge),
                            style = TextStyle(color = colors.accent, fontSize = (10 * scale).sp, fontWeight = FontWeight.Medium),
                        )
                    }
                    Spacer(modifier = GlanceModifier.width(6.dp))
                    if (row.routeShortName.isNotBlank()) {
                        GlanceRouteChip(row.routeShortName, colors, scale)
                        Spacer(modifier = GlanceModifier.width(6.dp))
                    }
                    Text(
                        text = context.getString(R.string.detail_direction, row.lastStationName),
                        style = TextStyle(color = colors.muted, fontSize = (12 * scale).sp),
                        maxLines = 1,
                        modifier = GlanceModifier.defaultWeight(),
                    )
                }
            }
        }

        if (!compact) {
            Spacer(modifier = GlanceModifier.defaultWeight())
            Text(
                text = context.getString(R.string.widget_updated_at, snapshot.updatedAtTime),
                style = TextStyle(color = colors.muted, fontSize = (11 * scale).sp),
            )
        }
    }
}
