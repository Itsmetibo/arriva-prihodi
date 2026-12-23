package app.odhod.widget

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.odhod.R
import app.odhod.core.model.StationInfo
import app.odhod.data.settings.AppSettings
import app.odhod.data.settings.SettingsRepository
import app.odhod.data.timetable.TimetableLoadState
import app.odhod.data.timetable.TimetableRepository
import app.odhod.data.timetable.TimetableUpdateManager
import app.odhod.data.user.FavouriteRouteDao
import app.odhod.data.user.FavouriteStationDao
import app.odhod.data.user.StationWidgetConfigDao
import app.odhod.data.user.StationWidgetConfigEntity
import app.odhod.ui.theme.OdhodTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Configuration activity for [StationBoardWidget]: pick any Arriva station (diacritics-insensitive
 * offline search with favourite stations ranked first) and pick the widget look.
 */
@AndroidEntryPoint
class StationWidgetConfigActivity : AppCompatActivity() {
    @Inject lateinit var stationWidgetConfigDao: StationWidgetConfigDao
    @Inject lateinit var favouriteStationDao: FavouriteStationDao
    @Inject lateinit var favouriteRouteDao: FavouriteRouteDao
    @Inject lateinit var timetableRepository: TimetableRepository
    @Inject lateinit var timetableUpdateManager: TimetableUpdateManager
    @Inject lateinit var settingsRepository: SettingsRepository

    @OptIn(ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setResult(RESULT_CANCELED)

        val appWidgetId = intent?.extras?.getInt(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID,
        ) ?: AppWidgetManager.INVALID_APPWIDGET_ID

        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }

        setContent {
            val appSettings by settingsRepository.settingsFlow.collectAsStateWithLifecycle(initialValue = AppSettings())
            OdhodTheme(
                themeMode = appSettings.themeMode,
                appStyle = appSettings.appStyle,
                useWallpaperColors = appSettings.useWallpaperColors,
                reduceBlur = appSettings.reduceBlur,
            ) {
                var query by remember { mutableStateOf("") }
                var stations by remember { mutableStateOf<List<StationInfo>>(emptyList()) }
                var favIds by remember { mutableStateOf<Set<Int>>(emptySet()) }
                var selectedStationName by remember { mutableStateOf<String?>(null) }
                var style by remember { mutableStateOf(WidgetStyle(look = WidgetLook.MATERIAL_YOU)) }
                val scope = rememberCoroutineScope()

                LaunchedEffect(Unit) {
                    if (timetableRepository.state.value !is TimetableLoadState.Ready) {
                        timetableRepository.initialize(timetableUpdateManager)
                    }
                    val ready = timetableRepository.ensureLoaded() ?: return@LaunchedEffect
                    val favStationNames = favouriteStationDao.observeAll().first().map { it.stationName }
                    val favRouteStationNames = favouriteRouteDao.getAll().flatMap {
                        listOf(it.fromStationName, it.toStationName)
                    }
                    val resolvedFavIds = (favStationNames + favRouteStationNames)
                        .mapNotNull { ready.graph.stationInfoByName(it)?.id }
                        .toHashSet()
                    favIds = resolvedFavIds
                    val existing = stationWidgetConfigDao.getByWidgetId(appWidgetId)
                    if (existing != null) {
                        selectedStationName = existing.stationName
                        style = existing.style()
                    }
                    val initialMatches = ready.graph.searchStations("", favouriteStationIds = resolvedFavIds, limit = 6)
                    stations = initialMatches
                    if (selectedStationName == null) {
                        selectedStationName = initialMatches.firstOrNull()?.name
                    }
                }

                LaunchedEffect(query, favIds) {
                    val ready = timetableRepository.state.value as? TimetableLoadState.Ready ?: return@LaunchedEffect
                    val limit = if (query.isBlank()) 6 else 12
                    stations = ready.graph.searchStations(query, favouriteStationIds = favIds, limit = limit)
                }

                Scaffold(
                    topBar = { TopAppBar(title = { Text(text = stringResource(R.string.widget_station_config_title)) }) },
                ) { innerPadding ->
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            start = 16.dp,
                            end = 16.dp,
                            top = innerPadding.calculateTopPadding() + 8.dp,
                            bottom = innerPadding.calculateBottomPadding() + 16.dp,
                        ),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        item {
                            StationWidgetPreview(
                                stationName = selectedStationName ?: stringResource(R.string.widget_station_label),
                                style = style,
                            )
                        }
                        item { WidgetConfigSectionTitle(R.string.widget_section_station) }
                        item {
                            OutlinedTextField(
                                value = query,
                                onValueChange = { query = it },
                                singleLine = true,
                                placeholder = { Text(text = stringResource(R.string.picker_search_hint)) },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        items(stations, key = { it.id }) { st ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .selectable(
                                        selected = st.name == selectedStationName,
                                        onClick = { selectedStationName = st.name },
                                        role = Role.RadioButton,
                                    ),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                RadioButton(selected = st.name == selectedStationName, onClick = null)
                                Spacer(modifier = Modifier.width(12.dp))
                                Text(text = st.name, style = MaterialTheme.typography.bodyLarge)
                            }
                        }
                        item {
                            SharedWidgetStylePicker(style = style, onChange = { style = it })
                        }
                        item {
                            Button(
                                enabled = selectedStationName != null,
                                onClick = {
                                    val chosen = selectedStationName ?: return@Button
                                    scope.launch {
                                        stationWidgetConfigDao.upsert(
                                            StationWidgetConfigEntity(
                                                appWidgetId = appWidgetId,
                                                stationName = chosen,
                                                look = style.look.name,
                                                bgAlphaPercent = style.bgAlphaPercent,
                                                accentIndex = style.accentIndex,
                                                largeText = style.largeText,
                                            ),
                                        )
                                        WidgetRefreshWorker.schedulePeriodic(this@StationWidgetConfigActivity)
                                        runCatching {
                                            val glanceId = GlanceAppWidgetManager(this@StationWidgetConfigActivity)
                                                .getGlanceIdBy(appWidgetId)
                                            StationBoardWidget.refreshOne(this@StationWidgetConfigActivity, glanceId)
                                        }
                                        setResult(
                                            RESULT_OK,
                                            Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId),
                                        )
                                        finish()
                                    }
                                },
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                            ) {
                                Text(text = stringResource(R.string.widget_save))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StationWidgetPreview(stationName: String, style: WidgetStyle) {
    val scale = if (style.largeText) 1.2f else 1f
    WidgetPreviewFrame(style = style) { c ->
        Text(
            text = stationName,
            color = c.accent,
            fontSize = (14 * scale).sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
        Spacer(modifier = Modifier.height(6.dp))
        repeat(3) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 2.dp)) {
                Text(
                    text = "--:--",
                    color = c.text,
                    fontSize = (14 * scale).sp,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(modifier = Modifier.width(6.dp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(c.chipBg)
                        .padding(horizontal = 6.dp, vertical = 1.dp),
                ) {
                    Text(text = "···", color = c.chipText, fontSize = (12 * scale).sp)
                }
                Spacer(modifier = Modifier.width(6.dp))
                Text(text = "→ …", color = c.muted, fontSize = (12 * scale).sp)
            }
        }
    }
}
