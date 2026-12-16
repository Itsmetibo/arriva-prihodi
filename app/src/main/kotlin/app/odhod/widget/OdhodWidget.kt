package app.odhod.widget

import android.content.Context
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

data class WidgetSnapshot(
    val fromName: String?,
    val toName: String?,
    val departures: List<WidgetDepartureRow>,
    val updatedAtTime: String,
)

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
        private val KEY_FROM = stringPreferencesKey("widget_from")
        private val KEY_TO = stringPreferencesKey("widget_to")
        private val KEY_DEPS_JSON = stringPreferencesKey("widget_deps_json")
        private val KEY_UPDATED_AT = stringPreferencesKey("widget_updated_at")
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
                    if (snapshot.fromName != null) this[KEY_FROM] = snapshot.fromName else remove(KEY_FROM)
                    if (snapshot.toName != null) this[KEY_TO] = snapshot.toName else remove(KEY_TO)
                    this[KEY_DEPS_JSON] = json.encodeToString(snapshot.departures)
                    this[KEY_UPDATED_AT] = snapshot.updatedAtTime
                }
            }
        }

        private fun readSnapshotFromPrefs(prefs: Preferences): WidgetSnapshot? {
            val updated = prefs[KEY_UPDATED_AT] ?: return null
            val deps = prefs[KEY_DEPS_JSON]?.let {
                runCatching { json.decodeFromString<List<WidgetDepartureRow>>(it) }.getOrNull()
            }.orEmpty()
            return WidgetSnapshot(
                fromName = prefs[KEY_FROM],
                toName = prefs[KEY_TO],
                departures = deps,
                updatedAtTime = updated,
            )
        }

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

            val repo = ep.timetableRepository()
            if (repo.state.value !is TimetableLoadState.Ready) {
                repo.initialize(ep.timetableUpdateManager())
            }
            val ready = repo.ensureLoaded()
                ?: return WidgetSnapshot(
                    fromName = config.fromStationName,
                    toName = config.toStationName,
                    departures = emptyList(),
                    updatedAtTime = updatedTime,
                )

            val from = ready.graph.stationInfoByName(config.fromStationName)
            val to = ready.graph.stationInfoByName(config.toStationName)
            if (from == null || to == null) {
                return WidgetSnapshot(
                    fromName = config.fromStationName,
                    toName = config.toStationName,
                    departures = emptyList(),
                    updatedAtTime = updatedTime,
                )
            }

            val appSettings = ep.settingsRepository().settingsFlow.first()
            // 12-hour lookahead so even late at night the next 3 departures (including early next morning) show
            val options = appSettings.toRoutingOptions(windowMinutes = 720)
            val journeys = ready.engine.searchFromInstant(
                origin = OriginSpec.Station(from.id),
                destinationStationId = to.id,
                windowStart = now,
                options = options,
            ).take(3)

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
            return WidgetSnapshot(
                fromName = config.fromStationName,
                toName = config.toStationName,
                departures = rows,
                updatedAtTime = updatedTime,
            )
        }
    }
}

@Composable
private fun OdhodWidgetContent(
    context: Context,
    snapshot: WidgetSnapshot,
) {
    val openIntent = Intent(context, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        if (snapshot.fromName != null && snapshot.toName != null) {
            putExtra(MainActivity.EXTRA_WIDGET_FROM, snapshot.fromName)
            putExtra(MainActivity.EXTRA_WIDGET_TO, snapshot.toName)
        }
    }

    val bgColor = ColorProvider(Color(0xFFF7F8FC))
    val primaryColor = ColorProvider(Color(0xFF2C3E6B))
    val chipBgColor = ColorProvider(Color(0xFFDCE4F7))
    val onSurfaceColor = ColorProvider(Color(0xFF191C22))
    val mutedColor = ColorProvider(Color(0xFF565E71))

    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(bgColor)
            .cornerRadius(16.dp)
            .clickable(actionStartActivity(openIntent))
            .padding(12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        if (snapshot.fromName == null || snapshot.toName == null) {
            Text(
                text = context.getString(R.string.app_name),
                style = TextStyle(color = primaryColor, fontSize = 15.sp, fontWeight = FontWeight.Bold),
            )
            Spacer(modifier = GlanceModifier.height(6.dp))
            Text(
                text = context.getString(R.string.widget_no_favourites),
                style = TextStyle(color = mutedColor, fontSize = 12.sp),
            )
            return@Column
        }

        Text(
            text = context.getString(R.string.results_route_header, snapshot.fromName, snapshot.toName),
            style = TextStyle(color = primaryColor, fontSize = 14.sp, fontWeight = FontWeight.Bold),
            maxLines = 1,
        )
        Spacer(modifier = GlanceModifier.height(6.dp))

        if (snapshot.departures.isEmpty()) {
            Text(
                text = context.getString(R.string.widget_no_departures),
                style = TextStyle(color = mutedColor, fontSize = 12.sp),
            )
        } else {
            for (row in snapshot.departures) {
                val transferText = if (row.transfers == 0) {
                    context.getString(R.string.results_direct)
                } else {
                    context.resources.getQuantityString(
                        R.plurals.transfers_count,
                        row.transfers,
                        row.transfers,
                    )
                }
                Row(
                    modifier = GlanceModifier
                        .fillMaxWidth()
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = row.depTime,
                        style = TextStyle(color = onSurfaceColor, fontSize = 14.sp, fontWeight = FontWeight.Bold),
                    )
                    if (row.isNextDay) {
                        Spacer(modifier = GlanceModifier.width(4.dp))
                        Text(
                            text = context.getString(R.string.results_next_day_badge),
                            style = TextStyle(color = primaryColor, fontSize = 11.sp, fontWeight = FontWeight.Medium),
                        )
                    }
                    Spacer(modifier = GlanceModifier.width(8.dp))
                    if (row.routeShortName.isNotBlank()) {
                        Text(
                            text = row.routeShortName,
                            style = TextStyle(color = primaryColor, fontSize = 12.sp, fontWeight = FontWeight.Medium),
                            modifier = GlanceModifier
                                .background(chipBgColor)
                                .cornerRadius(4.dp)
                                .padding(horizontal = 6.dp, vertical = 1.dp),
                        )
                        Spacer(modifier = GlanceModifier.width(8.dp))
                    }
                    Text(
                        text = transferText,
                        style = TextStyle(color = mutedColor, fontSize = 12.sp),
                        maxLines = 1,
                    )
                }
            }
        }

        Spacer(modifier = GlanceModifier.defaultWeight())
        Text(
            text = context.getString(R.string.widget_updated_at, snapshot.updatedAtTime),
            style = TextStyle(color = mutedColor, fontSize = 11.sp),
        )
    }
}
