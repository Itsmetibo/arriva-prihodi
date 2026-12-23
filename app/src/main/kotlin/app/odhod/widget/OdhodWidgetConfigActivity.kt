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
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.OutlinedCard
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
import app.odhod.MainActivity
import app.odhod.R
import app.odhod.data.settings.AppSettings
import app.odhod.data.settings.SettingsRepository
import app.odhod.data.user.FavouriteRouteDao
import app.odhod.data.user.FavouriteRouteEntity
import app.odhod.data.user.WidgetConfigDao
import app.odhod.data.user.WidgetConfigEntity
import app.odhod.ui.theme.OdhodTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Route widget setup: shown when the widget is added and again from "Change widget settings" (reconfigure).
 * Pick the favourite route and the widget's look (Material You, Frosted, Glass, Solid); a live preview shows the result.
 */
@AndroidEntryPoint
class OdhodWidgetConfigActivity : AppCompatActivity() {
    @Inject lateinit var favouriteRouteDao: FavouriteRouteDao
    @Inject lateinit var widgetConfigDao: WidgetConfigDao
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
                var favourites by remember { mutableStateOf<List<FavouriteRouteEntity>?>(null) }
                var existing by remember { mutableStateOf<WidgetConfigEntity?>(null) }
                var selectedFavId by remember { mutableStateOf<Long?>(null) }
                var style by remember { mutableStateOf(WidgetStyle(look = WidgetLook.MATERIAL_YOU)) }
                val scope = rememberCoroutineScope()

                LaunchedEffect(Unit) {
                    val favs = favouriteRouteDao.getAll()
                    val current = widgetConfigDao.getByWidgetId(appWidgetId)
                    existing = current
                    selectedFavId = current?.favouriteRouteId?.takeIf { id -> favs.any { it.id == id } }
                        ?: favs.firstOrNull()?.id
                    if (current != null) style = current.style()
                    favourites = favs
                }

                Scaffold(
                    topBar = { TopAppBar(title = { Text(text = stringResource(R.string.widget_config_title)) }) },
                ) { innerPadding ->
                    val list = favourites
                    when {
                        list == null -> Box(modifier = Modifier.fillMaxSize().padding(innerPadding))
                        list.isEmpty() -> NoFavourites(
                            modifier = Modifier.padding(innerPadding),
                            onOpenApp = {
                                startActivity(Intent(this@OdhodWidgetConfigActivity, MainActivity::class.java))
                                finish()
                            },
                        )
                        else -> {
                            val selected = list.firstOrNull { it.id == selectedFavId } ?: list.first()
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
                                    RouteWidgetPreview(
                                        from = if (existing?.reversed == true) selected.toStationName else selected.fromStationName,
                                        to = if (existing?.reversed == true) selected.fromStationName else selected.toStationName,
                                        style = style,
                                    )
                                }
                                item { WidgetConfigSectionTitle(R.string.widget_section_route) }
                                items(list, key = { it.id }) { fav ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .selectable(
                                                selected = fav.id == selected.id,
                                                onClick = { selectedFavId = fav.id },
                                                role = Role.RadioButton,
                                            ),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        RadioButton(selected = fav.id == selected.id, onClick = null)
                                        Spacer(modifier = Modifier.width(12.dp))
                                        Text(
                                            text = stringResource(R.string.results_route_header, fav.fromStationName, fav.toStationName),
                                            style = MaterialTheme.typography.bodyLarge,
                                        )
                                    }
                                }
                                item {
                                    SharedWidgetStylePicker(style = style, onChange = { style = it })
                                }
                                item {
                                    Button(
                                        onClick = {
                                            scope.launch {
                                                val keepReversed = existing?.reversed == true &&
                                                    existing?.favouriteRouteId == selected.id
                                                widgetConfigDao.upsert(
                                                    WidgetConfigEntity(
                                                        appWidgetId = appWidgetId,
                                                        favouriteRouteId = selected.id,
                                                        fromStationName = selected.fromStationName,
                                                        toStationName = selected.toStationName,
                                                        look = style.look.name,
                                                        bgAlphaPercent = style.bgAlphaPercent,
                                                        accentIndex = style.accentIndex,
                                                        largeText = style.largeText,
                                                        reversed = keepReversed,
                                                    ),
                                                )
                                                WidgetRefreshWorker.schedulePeriodic(this@OdhodWidgetConfigActivity)
                                                runCatching {
                                                    val glanceId = GlanceAppWidgetManager(this@OdhodWidgetConfigActivity)
                                                        .getGlanceIdBy(appWidgetId)
                                                    OdhodWidget.refreshOne(this@OdhodWidgetConfigActivity, glanceId)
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
    }
}

@Composable
private fun NoFavourites(modifier: Modifier, onOpenApp: () -> Unit) {
    Box(modifier = modifier.fillMaxSize().padding(20.dp), contentAlignment = Alignment.TopCenter) {
        OutlinedCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(text = stringResource(R.string.widget_no_favourites), style = MaterialTheme.typography.bodyMedium)
                Button(onClick = onOpenApp, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text(text = stringResource(R.string.widget_open_app))
                }
            }
        }
    }
}

@Composable
private fun RouteWidgetPreview(from: String, to: String, style: WidgetStyle) {
    val scale = if (style.largeText) 1.2f else 1f
    WidgetPreviewFrame(style = style) { c ->
        Text(
            text = stringResource(R.string.results_route_header, from, to),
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
                    fontSize = (15 * scale).sp,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(modifier = Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(c.chipBg)
                        .padding(horizontal = 6.dp, vertical = 1.dp),
                ) {
                    Text(text = "···", color = c.chipText, fontSize = (12 * scale).sp)
                }
            }
        }
    }
}
