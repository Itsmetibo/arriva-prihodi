package app.odhod.widget

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.selection.toggleable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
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
import app.odhod.data.settings.AppSettings
import app.odhod.data.settings.SettingsRepository
import app.odhod.data.user.FavouriteRouteDao
import app.odhod.data.user.MultiWidgetConfigDao
import app.odhod.data.user.MultiWidgetConfigEntity
import app.odhod.ui.theme.OdhodTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Configuration activity for [MultiRouteWidget]: choose look (Material You, Frosted, Glass, Solid)
 * and whether to also display return directions alongside your starred routes.
 */
@AndroidEntryPoint
class MultiRouteWidgetConfigActivity : AppCompatActivity() {
    @Inject lateinit var multiWidgetConfigDao: MultiWidgetConfigDao
    @Inject lateinit var favouriteRouteDao: FavouriteRouteDao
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
                var style by remember { mutableStateOf(WidgetStyle(look = WidgetLook.MATERIAL_YOU)) }
                var includeReverse by remember { mutableStateOf(false) }
                var previewRoutes by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
                val scope = rememberCoroutineScope()

                LaunchedEffect(Unit) {
                    val existing = multiWidgetConfigDao.getByWidgetId(appWidgetId)
                    if (existing != null) {
                        style = existing.style()
                        includeReverse = existing.includeReverse
                    }
                    previewRoutes = favouriteRouteDao.getAll().take(3).map { it.fromStationName to it.toStationName }
                }

                Scaffold(
                    topBar = { TopAppBar(title = { Text(text = stringResource(R.string.widget_multi_config_title)) }) },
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
                            MultiRouteWidgetPreview(previewRoutes = previewRoutes, style = style)
                        }
                        item {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .toggleable(
                                        value = includeReverse,
                                        role = Role.Switch,
                                        onValueChange = { includeReverse = it },
                                    ),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(end = 12.dp),
                                ) {
                                    Text(
                                        text = stringResource(R.string.widget_multi_include_reverse),
                                        style = MaterialTheme.typography.bodyLarge,
                                    )
                                    Text(
                                        text = stringResource(R.string.widget_multi_include_reverse_hint),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Switch(checked = includeReverse, onCheckedChange = null)
                            }
                        }
                        item {
                            SharedWidgetStylePicker(style = style, onChange = { style = it })
                        }
                        item {
                            Button(
                                onClick = {
                                    scope.launch {
                                        multiWidgetConfigDao.upsert(
                                            MultiWidgetConfigEntity(
                                                appWidgetId = appWidgetId,
                                                look = style.look.name,
                                                bgAlphaPercent = style.bgAlphaPercent,
                                                accentIndex = style.accentIndex,
                                                largeText = style.largeText,
                                                includeReverse = includeReverse,
                                            ),
                                        )
                                        WidgetRefreshWorker.schedulePeriodic(this@MultiRouteWidgetConfigActivity)
                                        runCatching {
                                            val glanceId = GlanceAppWidgetManager(this@MultiRouteWidgetConfigActivity)
                                                .getGlanceIdBy(appWidgetId)
                                            MultiRouteWidget.refreshOne(this@MultiRouteWidgetConfigActivity, glanceId)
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
private fun MultiRouteWidgetPreview(
    previewRoutes: List<Pair<String, String>>,
    style: WidgetStyle,
) {
    val scale = if (style.largeText) 1.15f else 1f
    val sampleRows = if (previewRoutes.isNotEmpty()) {
        previewRoutes
    } else {
        listOf("Kranj AP" to "Ljubljana AP", "Ljubljana AP" to "Kranj AP")
    }
    WidgetPreviewFrame(style = style) { c ->
        Text(
            text = stringResource(R.string.widget_multi_label),
            color = c.accent,
            fontSize = (14 * scale).sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
        Spacer(modifier = Modifier.height(6.dp))
        sampleRows.forEach { (from, to) ->
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.results_route_header, from, to),
                    color = c.text,
                    fontSize = (13 * scale).sp,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                )
                Spacer(modifier = Modifier.width(6.dp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(c.chipBg)
                        .padding(horizontal = 6.dp, vertical = 1.dp),
                ) {
                    Text(text = "···", color = c.chipText, fontSize = (11 * scale).sp)
                }
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "--:--",
                    color = c.accent,
                    fontSize = (14 * scale).sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}
