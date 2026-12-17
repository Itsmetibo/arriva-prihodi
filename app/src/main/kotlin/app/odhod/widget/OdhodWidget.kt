package app.odhod.widget

import android.content.Context
import androidx.glance.layout.size
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.SizeMode
import androidx.glance.LocalSize
import androidx.glance.ImageProvider
import androidx.glance.Image
import androidx.glance.ColorFilter
import androidx.compose.ui.unit.DpSize
import android.content.res.Configuration
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.background
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import app.odhod.MainActivity
import app.odhod.R
import app.odhod.core.model.JourneyLeg
import app.odhod.core.model.LjubljanaTime
import app.odhod.core.routing.OriginSpec
import app.odhod.data.settings.SettingsRepository
import app.odhod.data.timetable.TimetableLoadState
import app.odhod.data.timetable.TimetableRepository
import app.odhod.data.timetable.TimetableUpdateManager
import app.odhod.data.user.WidgetConfigDao
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.Instant

@Serializable
data class WidgetDepartureRow(
    val depTime: String,
    val routeShortName: String,
    val transfers: Int,
    val isNextDay: Boolean = false,
)

@Serializable
data class WidgetSnapshot(
    val fromName: String?,
    val toName: String?,
    val departures: List<WidgetDepartureRow>,
    val updatedAtTime: String,
    val look: String = "SYSTEM",
    val bgAlphaPercent: Int = 100,
    val accentIndex: Int = 0,
    val largeText: Boolean = false,
) {
    val style: WidgetStyle
        get() = WidgetStyle(
            look = runCatching { WidgetLook.valueOf(look) }.getOrDefault(WidgetLook.SYSTEM),
            bgAlphaPercent = bgAlphaPercent,
            accentIndex = accentIndex,
            largeText = largeText,
        )
}

@EntryPoint
@InstallIn(SingletonComponent::class)
interface WidgetEntryPoint {
    fun widgetConfigDao(): WidgetConfigDao
    fun timetableRepository(): TimetableRepository
    fun timetableUpdateManager(): TimetableUpdateManager
    fun settingsRepository(): SettingsRepository
}

class OdhodWidget : GlanceAppWidget() {
    override val stateDefinition = PreferencesGlanceStateDefinition

    override val sizeMode = SizeMode.Responsive(setOf(SMALL_SIZE, SMALL_WIDE_SIZE, MEDIUM_SIZE, TALL_SIZE))

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val initial = computeSnapshot(context, id)
        writeSnapshotToState(context, id, initial)

        provideContent {
            val prefs = currentState<Preferences>()
            val snapshot = readSnapshotFromPrefs(prefs) ?: initial
            OdhodWidgetContent(context = context, snapshot = snapshot)
        }
    }

    override suspend fun onDelete(context: Context, glanceId: GlanceId) {
        super.onDelete(context, glanceId)
        val ep = EntryPointAccessors.fromApplication(context.applicationContext, WidgetEntryPoint::class.java)
        val manager = GlanceAppWidgetManager(context)
        runCatching {
            val appWidgetId = manager.getAppWidgetId(glanceId)
            ep.widgetConfigDao().deleteByWidgetId(appWidgetId)
        }
        val remaining = runCatching { manager.getGlanceIds(OdhodWidget::class.java) }.getOrDefault(emptyList())
        if (remaining.none { it != glanceId }) {
            WidgetRefreshWorker.cancelPeriodic(context)
        }
    }

    companion object {
        private val KEY_SNAPSHOT_JSON = stringPreferencesKey("widget_snapshot_v2")
        const val MAX_ROWS = 6
        private val json = Json { ignoreUnknownKeys = true }

        suspend fun refreshOne(context: Context, glanceId: GlanceId) {
            val snapshot = computeSnapshot(context, glanceId)
            writeSnapshotToState(context, glanceId, snapshot)
            OdhodWidget().update(context, glanceId)
        }

        suspend fun refreshAll(context: Context) {
            val manager = GlanceAppWidgetManager(context)
            val ids = manager.getGlanceIds(OdhodWidget::class.java)
            for (glanceId in ids) {
                runCatching { refreshOne(context, glanceId) }
            }
        }

        private suspend fun writeSnapshotToState(
            context: Context,
            glanceId: GlanceId,
            snapshot: WidgetSnapshot,
        ) {
            updateAppWidgetState(context, PreferencesGlanceStateDefinition, glanceId) { prefs ->
                prefs.toMutablePreferences().apply {
                    this[KEY_SNAPSHOT_JSON] = json.encodeToString(snapshot)
                }
            }
        }

        private fun readSnapshotFromPrefs(prefs: Preferences): WidgetSnapshot? =
            prefs[KEY_SNAPSHOT_JSON]?.let { runCatching { json.decodeFromString<WidgetSnapshot>(it) }.getOrNull() }

        internal suspend fun computeSnapshot(context: Context, id: GlanceId): WidgetSnapshot {
            val now = Instant.now()
            val updatedTime = LjubljanaTime.formatTime24h(now)
            val ep = EntryPointAccessors.fromApplication(context.applicationContext, WidgetEntryPoint::class.java)
            val appWidgetId = GlanceAppWidgetManager(context).getAppWidgetId(id)
            val config = ep.widgetConfigDao().getByWidgetId(appWidgetId)
                ?: return WidgetSnapshot(
                    fromName = null,
                    toName = null,
                    departures = emptyList(),
                    updatedAtTime = updatedTime,
                )
            val style = config.style()
            // Reversed widgets show the favourite route the other way round (e.g. home -> work).
            val fromName = if (config.reversed) config.toStationName else config.fromStationName
            val toName = if (config.reversed) config.fromStationName else config.toStationName
            fun snapshotWith(rows: List<WidgetDepartureRow>) = WidgetSnapshot(
                fromName = fromName,
                toName = toName,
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

            val from = ready.graph.stationInfoByName(fromName)
            val to = ready.graph.stationInfoByName(toName)
            if (from == null || to == null) return snapshotWith(emptyList())

            val appSettings = ep.settingsRepository().settingsFlow.first()
            // 12-hour lookahead so even late at night the next 3 departures (including early next morning) show
            val options = appSettings.toRoutingOptions(windowMinutes = 720)
            val journeys = ready.engine.searchFromInstant(
                origin = OriginSpec.Station(from.id),
                destinationStationId = to.id,
                windowStart = now,
                options = options,
            ).take(MAX_ROWS)

            val today = LjubljanaTime.localDateOf(now)
            val rows = journeys.map { j ->
                val firstRide = j.legs.filterIsInstance<JourneyLeg.Ride>().firstOrNull()
                WidgetDepartureRow(
                    depTime = LjubljanaTime.formatTime24h(j.departure),
                    routeShortName = firstRide?.route?.shortName.orEmpty(),
                    transfers = j.transfers,
                    isNextDay = LjubljanaTime.localDateOf(j.departure).isAfter(today),
                )
            }
            return snapshotWith(rows)
        }
    }
}

private val SMALL_SIZE = DpSize(110.dp, 40.dp)
private val SMALL_WIDE_SIZE = DpSize(250.dp, 40.dp)
private val MEDIUM_SIZE = DpSize(180.dp, 110.dp)
private val TALL_SIZE = DpSize(250.dp, 200.dp)

private fun argb(value: Long): ColorProvider = ColorProvider(Color(value.toInt()))

@Composable
private fun OdhodWidgetContent(
    context: Context,
    snapshot: WidgetSnapshot,
) {
    val size = LocalSize.current
    val systemDark = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
        Configuration.UI_MODE_NIGHT_YES
    val palette = resolvePalette(snapshot.style, systemDark)
    val scale = if (snapshot.largeText) 1.2f else 1f
    val accent = argb(palette.accent)
    val text = argb(palette.text)
    val muted = argb(palette.muted)
    val chipBg = argb(palette.chipBg)

    val openIntent = Intent(context, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        if (snapshot.fromName != null && snapshot.toName != null) {
            putExtra(MainActivity.EXTRA_WIDGET_FROM, snapshot.fromName)
            putExtra(MainActivity.EXTRA_WIDGET_TO, snapshot.toName)
        }
    }
    val compact = size.height < 100.dp
    val maxRows = when {
        compact -> 1
        size.height < 180.dp -> 3
        else -> OdhodWidget.MAX_ROWS
    }
    val showButtons = size.width >= 180.dp && snapshot.fromName != null

    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .then(
                when (palette.glass) {
                    GlassBackground.DARK -> GlanceModifier.background(ImageProvider(R.drawable.widget_glass_dark))
                    GlassBackground.LIGHT -> GlanceModifier.background(ImageProvider(R.drawable.widget_glass_light))
                    null -> GlanceModifier.background(argb(palette.bg))
                },
            )
            .cornerRadius(if (palette.glass != null) 22.dp else 16.dp)
            .clickable(actionStartActivity(openIntent))
            .padding(horizontal = 12.dp, vertical = if (compact) 6.dp else 10.dp),
        verticalAlignment = if (compact) Alignment.CenterVertically else Alignment.Top,
    ) {
        if (snapshot.fromName == null || snapshot.toName == null) {
            Text(
                text = context.getString(R.string.app_name),
                style = TextStyle(color = accent, fontSize = (15 * scale).sp, fontWeight = FontWeight.Bold),
            )
            if (!compact) {
                Spacer(modifier = GlanceModifier.height(6.dp))
                Text(
                    text = context.getString(R.string.widget_no_favourites),
                    style = TextStyle(color = muted, fontSize = (12 * scale).sp),
                )
            }
            return@Column
        }
        val routeHeader = context.getString(R.string.results_route_header, snapshot.fromName, snapshot.toName)

        if (!compact) {
            Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = routeHeader,
                    style = TextStyle(color = accent, fontSize = (14 * scale).sp, fontWeight = FontWeight.Bold),
                    maxLines = 1,
                    modifier = GlanceModifier.defaultWeight(),
                )
                if (showButtons) WidgetButtons(context, muted)
            }
            Spacer(modifier = GlanceModifier.height(6.dp))
        }

        val rows = snapshot.departures.take(maxRows)
        if (rows.isEmpty()) {
            Text(
                text = context.getString(R.string.widget_no_departures),
                style = TextStyle(color = muted, fontSize = (12 * scale).sp),
                maxLines = 1,
            )
        } else if (compact) {
            // Small widget: the next bus in large type, the route name beside it.
            val row = rows.first()
            Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = row.depTime,
                    style = TextStyle(color = text, fontSize = (24 * scale).sp, fontWeight = FontWeight.Bold),
                )
                if (row.isNextDay) {
                    Spacer(modifier = GlanceModifier.width(4.dp))
                    Text(
                        text = context.getString(R.string.results_next_day_badge),
                        style = TextStyle(color = accent, fontSize = (11 * scale).sp, fontWeight = FontWeight.Medium),
                    )
                }
                Spacer(modifier = GlanceModifier.width(8.dp))
                Column(modifier = GlanceModifier.defaultWeight()) {
                    if (row.routeShortName.isNotBlank()) {
                        RouteChip(row.routeShortName, accent, chipBg, scale)
                    }
                    Text(
                        text = routeHeader,
                        style = TextStyle(color = muted, fontSize = (11 * scale).sp),
                        maxLines = 1,
                    )
                }
                if (showButtons) WidgetButtons(context, muted)
            }
        } else {
            for (row in rows) {
                val transferText = if (row.transfers == 0) {
                    context.getString(R.string.results_direct)
                } else {
                    context.resources.getQuantityString(R.plurals.transfers_count, row.transfers, row.transfers)
                }
                Row(
                    modifier = GlanceModifier.fillMaxWidth().padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = row.depTime,
                        style = TextStyle(color = text, fontSize = (15 * scale).sp, fontWeight = FontWeight.Bold),
                    )
                    if (row.isNextDay) {
                        Spacer(modifier = GlanceModifier.width(4.dp))
                        Text(
                            text = context.getString(R.string.results_next_day_badge),
                            style = TextStyle(color = accent, fontSize = (11 * scale).sp, fontWeight = FontWeight.Medium),
                        )
                    }
                    Spacer(modifier = GlanceModifier.width(8.dp))
                    if (row.routeShortName.isNotBlank()) {
                        RouteChip(row.routeShortName, accent, chipBg, scale)
                        Spacer(modifier = GlanceModifier.width(8.dp))
                    }
                    Text(
                        text = transferText,
                        style = TextStyle(color = muted, fontSize = (12 * scale).sp),
                        maxLines = 1,
                    )
                }
            }
        }

        if (!compact) {
            Spacer(modifier = GlanceModifier.defaultWeight())
            Text(
                text = context.getString(R.string.widget_updated_at, snapshot.updatedAtTime),
                style = TextStyle(color = muted, fontSize = (11 * scale).sp),
            )
        }
    }
}

@Composable
private fun RouteChip(name: String, accent: ColorProvider, chipBg: ColorProvider, scale: Float) {
    Text(
        text = name,
        style = TextStyle(color = accent, fontSize = (12 * scale).sp, fontWeight = FontWeight.Medium),
        modifier = GlanceModifier
            .background(chipBg)
            .cornerRadius(4.dp)
            .padding(horizontal = 6.dp, vertical = 1.dp),
    )
}

@Composable
private fun WidgetButtons(context: Context, tint: ColorProvider) {
    Image(
        provider = ImageProvider(R.drawable.ic_widget_swap),
        contentDescription = context.getString(R.string.widget_cd_reverse),
        colorFilter = ColorFilter.tint(tint),
        modifier = GlanceModifier.size(36.dp).padding(6.dp).clickable(actionRunCallback<ReverseRouteAction>()),
    )
    Image(
        provider = ImageProvider(R.drawable.ic_widget_refresh),
        contentDescription = context.getString(R.string.widget_cd_refresh),
        colorFilter = ColorFilter.tint(tint),
        modifier = GlanceModifier.size(36.dp).padding(6.dp).clickable(actionRunCallback<RefreshWidgetAction>()),
    )
}
