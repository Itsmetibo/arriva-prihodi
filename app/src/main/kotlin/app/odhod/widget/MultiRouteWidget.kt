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
import app.odhod.core.model.JourneyLeg
import app.odhod.core.model.LjubljanaTime
import app.odhod.core.routing.OriginSpec
import app.odhod.data.timetable.TimetableLoadState
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.Instant

@Serializable
data class MultiRouteRow(
    val fromName: String,
    val toName: String,
    val depTime: String?,
    val routeShortName: String,
    val isNextDay: Boolean = false,
)

@Serializable
data class MultiRouteSnapshot(
    val routes: List<MultiRouteRow>,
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
 * Multi-Route Commute Board widget: shows the next offline departure for up to 4 favourite routes
 * at once. Tapping any row opens Odhod straight to that route's results.
 */
class MultiRouteWidget : GlanceAppWidget() {
    override val stateDefinition = PreferencesGlanceStateDefinition
    override val sizeMode = SizeMode.Responsive(setOf(MEDIUM_SIZE, TALL_SIZE))

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val initial = computeSnapshot(context, id)
        writeSnapshotToState(context, id, initial)

        provideContent {
            val prefs = currentState<Preferences>()
            val snapshot = readSnapshotFromPrefs(prefs) ?: initial
            OdhodGlanceTheme {
                MultiRouteContent(context = context, snapshot = snapshot)
            }
        }
    }

    override suspend fun onDelete(context: Context, glanceId: GlanceId) {
        super.onDelete(context, glanceId)
        val ep = EntryPointAccessors.fromApplication(context.applicationContext, WidgetEntryPoint::class.java)
        val manager = GlanceAppWidgetManager(context)
        runCatching {
            val appWidgetId = manager.getAppWidgetId(glanceId)
            ep.multiWidgetConfigDao().deleteByWidgetId(appWidgetId)
        }
        WidgetRefreshWorker.cancelPeriodicIfNoWidgets(context, excludingGlanceId = glanceId)
    }

    companion object {
        private val KEY_SNAPSHOT_JSON = stringPreferencesKey("multi_widget_snapshot_v1")
        const val MAX_ROUTES = 4
        private val json = Json { ignoreUnknownKeys = true }

        suspend fun refreshOne(context: Context, glanceId: GlanceId) {
            val snapshot = computeSnapshot(context, glanceId)
            writeSnapshotToState(context, glanceId, snapshot)
            MultiRouteWidget().update(context, glanceId)
        }

        suspend fun refreshAll(context: Context) {
            val manager = GlanceAppWidgetManager(context)
            val ids = manager.getGlanceIds(MultiRouteWidget::class.java)
            for (glanceId in ids) {
                runCatching { refreshOne(context, glanceId) }
            }
        }

        private suspend fun writeSnapshotToState(
            context: Context,
            glanceId: GlanceId,
            snapshot: MultiRouteSnapshot,
        ) {
            updateAppWidgetState(context, PreferencesGlanceStateDefinition, glanceId) { prefs ->
                prefs.toMutablePreferences().apply {
                    this[KEY_SNAPSHOT_JSON] = json.encodeToString(snapshot)
                }
            }
        }

        private fun readSnapshotFromPrefs(prefs: Preferences): MultiRouteSnapshot? =
            prefs[KEY_SNAPSHOT_JSON]?.let { runCatching { json.decodeFromString<MultiRouteSnapshot>(it) }.getOrNull() }

        internal suspend fun computeSnapshot(context: Context, id: GlanceId): MultiRouteSnapshot {
            val now = Instant.now()
            val updatedTime = LjubljanaTime.formatTime24h(now)
            val ep = EntryPointAccessors.fromApplication(context.applicationContext, WidgetEntryPoint::class.java)
            val appWidgetId = GlanceAppWidgetManager(context).getAppWidgetId(id)
            val config = ep.multiWidgetConfigDao().getByWidgetId(appWidgetId)
            val style = config?.style() ?: WidgetStyle(look = WidgetLook.MATERIAL_YOU)
            val includeReverse = config?.includeReverse == true

            fun snapshotWith(rows: List<MultiRouteRow>) = MultiRouteSnapshot(
                routes = rows,
                updatedAtTime = updatedTime,
                look = style.look.name,
                bgAlphaPercent = style.bgAlphaPercent,
                accentIndex = style.accentIndex,
                largeText = style.largeText,
            )

            val favs = ep.favouriteRouteDao().getAll()
            if (favs.isEmpty()) return snapshotWith(emptyList())

            val pairs = buildList {
                for (fav in favs) {
                    add(fav.fromStationName to fav.toStationName)
                    if (includeReverse) add(fav.toStationName to fav.fromStationName)
                    if (size >= MAX_ROUTES) break
                }
            }.take(MAX_ROUTES)

            val repo = ep.timetableRepository()
            if (repo.state.value !is TimetableLoadState.Ready) {
                repo.initialize(ep.timetableUpdateManager())
            }
            val ready = repo.ensureLoaded() ?: return snapshotWith(emptyList())
            val appSettings = ep.settingsRepository().settingsFlow.first()
            val options = appSettings.toRoutingOptions(windowMinutes = 720)
            val today = LjubljanaTime.localDateOf(now)

            val rows = pairs.map { (fromName, toName) ->
                val from = ready.graph.stationInfoByName(fromName)
                val to = ready.graph.stationInfoByName(toName)
                if (from == null || to == null) {
                    MultiRouteRow(fromName, toName, null, "")
                } else {
                    val next = ready.engine.searchFromInstant(
                        origin = OriginSpec.Station(from.id),
                        destinationStationId = to.id,
                        windowStart = now,
                        options = options,
                    ).firstOrNull()
                    val firstRide = next?.legs?.filterIsInstance<JourneyLeg.Ride>()?.firstOrNull()
                    MultiRouteRow(
                        fromName = fromName,
                        toName = toName,
                        depTime = next?.let { LjubljanaTime.formatTime24h(it.departure) },
                        routeShortName = firstRide?.route?.shortName.orEmpty(),
                        isNextDay = next != null && LjubljanaTime.localDateOf(next.departure).isAfter(today),
                    )
                }
            }
            return snapshotWith(rows)
        }
    }
}

private val MEDIUM_SIZE = DpSize(180.dp, 110.dp)
private val TALL_SIZE = DpSize(250.dp, 200.dp)

@Composable
private fun MultiRouteContent(
    context: Context,
    snapshot: MultiRouteSnapshot,
) {
    val size = LocalSize.current
    val colors = resolveGlanceColors(context, snapshot.style)
    val scale = if (snapshot.largeText) 1.15f else 1f
    val maxRows = if (size.height < 160.dp) 2 else MultiRouteWidget.MAX_ROUTES

    val openAppIntent = Intent(context, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
    }

    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .then(colors.bgModifier)
            .cornerRadius(colors.cornerRadius)
            .clickable(actionStartActivity(openAppIntent))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = context.getString(R.string.widget_multi_label),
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
                    .clickable(actionRunCallback<RefreshMultiWidgetAction>()),
            )
        }
        Spacer(modifier = GlanceModifier.height(4.dp))

        val rows = snapshot.routes.take(maxRows)
        if (rows.isEmpty()) {
            Text(
                text = context.getString(R.string.widget_no_favourites),
                style = TextStyle(color = colors.muted, fontSize = (12 * scale).sp),
            )
        } else {
            for (row in rows) {
                val rowIntent = Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    putExtra(MainActivity.EXTRA_WIDGET_FROM, row.fromName)
                    putExtra(MainActivity.EXTRA_WIDGET_TO, row.toName)
                }
                Row(
                    modifier = GlanceModifier
                        .fillMaxWidth()
                        .clickable(actionStartActivity(rowIntent))
                        .padding(vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = context.getString(R.string.results_route_header, row.fromName, row.toName),
                        style = TextStyle(color = colors.text, fontSize = (13 * scale).sp, fontWeight = FontWeight.Medium),
                        maxLines = 1,
                        modifier = GlanceModifier.defaultWeight(),
                    )
                    Spacer(modifier = GlanceModifier.width(6.dp))
                    if (row.routeShortName.isNotBlank()) {
                        GlanceRouteChip(row.routeShortName, colors, scale)
                        Spacer(modifier = GlanceModifier.width(6.dp))
                    }
                    Text(
                        text = row.depTime ?: "—",
                        style = TextStyle(color = colors.accent, fontSize = (14 * scale).sp, fontWeight = FontWeight.Bold),
                    )
                    if (row.isNextDay) {
                        Spacer(modifier = GlanceModifier.width(3.dp))
                        Text(
                            text = context.getString(R.string.results_next_day_badge),
                            style = TextStyle(color = colors.muted, fontSize = (10 * scale).sp),
                        )
                    }
                }
            }
        }

        Spacer(modifier = GlanceModifier.defaultWeight())
        Text(
            text = context.getString(R.string.widget_updated_at, snapshot.updatedAtTime),
            style = TextStyle(color = colors.muted, fontSize = (11 * scale).sp),
        )
    }
}
