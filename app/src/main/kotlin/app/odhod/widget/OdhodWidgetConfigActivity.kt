package app.odhod.widget

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.appwidget.GlanceAppWidgetManager
import app.odhod.MainActivity
import app.odhod.R
import app.odhod.data.user.FavouriteRouteDao
import app.odhod.data.user.FavouriteRouteEntity
import app.odhod.data.user.WidgetConfigDao
import app.odhod.data.user.WidgetConfigEntity
import app.odhod.ui.theme.OdhodTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Widget setup: shown when the widget is added and again from "Change widget settings" (reconfigure).
 * Pick the favourite route and the widget's look; a live preview shows the result.
 */
@AndroidEntryPoint
class OdhodWidgetConfigActivity : AppCompatActivity() {
    @Inject lateinit var favouriteRouteDao: FavouriteRouteDao
    @Inject lateinit var widgetConfigDao: WidgetConfigDao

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
            OdhodTheme {
                var favourites by remember { mutableStateOf<List<FavouriteRouteEntity>?>(null) }
                var existing by remember { mutableStateOf<WidgetConfigEntity?>(null) }
                var selectedFavId by remember { mutableStateOf<Long?>(null) }
                var style by remember { mutableStateOf(WidgetStyle(look = WidgetLook.GLASS)) } // Glass is the default for new widgets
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
                                modifier = Modifier.fillMaxSize().padding(innerPadding),
                                contentPadding = PaddingValues(16.dp),
                                verticalArrangement = Arrangement.spacedBy(16.dp),
                            ) {
                                item {
                                    WidgetPreview(
                                        from = if (existing?.reversed == true) selected.toStationName else selected.fromStationName,
                                        to = if (existing?.reversed == true) selected.fromStationName else selected.toStationName,
                                        style = style,
                                    )
                                }
                                item { SectionTitle(R.string.widget_section_route) }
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
                                    StylePicker(style = style, onChange = { style = it })
                                }
                                item {
                                    Button(
                                        onClick = {
                                            scope.launch {
                                                // Keep the widget's direction when only the look changes.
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
private fun SectionTitle(res: Int) {
    Text(
        text = stringResource(res),
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
    )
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StylePicker(style: WidgetStyle, onChange: (WidgetStyle) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionTitle(R.string.widget_section_look)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                WidgetLook.GLASS to R.string.widget_look_glass,
                WidgetLook.SYSTEM to R.string.widget_look_system,
                WidgetLook.LIGHT to R.string.widget_look_light,
                WidgetLook.DARK to R.string.widget_look_dark,
                WidgetLook.BLACK to R.string.widget_look_black,
            ).forEach { (look, label) ->
                FilterChip(
                    selected = style.look == look,
                    onClick = { onChange(style.copy(look = look)) },
                    label = { Text(text = stringResource(label)) },
                )
            }
        }

        // Glass has its own fixed translucency, so the background choice applies to the solid looks only.
        if (style.look != WidgetLook.GLASS) {
            SectionTitle(R.string.widget_section_background)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                WIDGET_BG_ALPHAS.forEach { alpha ->
                    FilterChip(
                        selected = style.bgAlphaPercent == alpha,
                        onClick = { onChange(style.copy(bgAlphaPercent = alpha)) },
                        label = {
                            Text(
                                text = when (alpha) {
                                    100 -> stringResource(R.string.widget_bg_filled)
                                    0 -> stringResource(R.string.widget_bg_clear)
                                    else -> stringResource(R.string.widget_bg_percent, alpha)
                                },
                            )
                        },
                    )
                }
            }
        }

        SectionTitle(R.string.widget_section_accent)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            WIDGET_ACCENTS.forEachIndexed { index, argb ->
                val selected = style.accentIndex == index
                val description = stringResource(R.string.widget_accent_cd, index + 1)
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(Color(argb.toInt()))
                        .border(
                            width = if (selected) 3.dp else 0.dp,
                            color = MaterialTheme.colorScheme.onSurface,
                            shape = CircleShape,
                        )
                        .selectable(
                            selected = selected,
                            onClick = { onChange(style.copy(accentIndex = index)) },
                            role = Role.RadioButton,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    if (selected) {
                        Icon(imageVector = Icons.Default.Check, contentDescription = description, tint = Color.White)
                    } else {
                        Spacer(modifier = Modifier.size(1.dp))
                    }
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clickable { onChange(style.copy(largeText = !style.largeText)) },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.widget_large_text),
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.weight(1f),
            )
            Switch(checked = style.largeText, onCheckedChange = { onChange(style.copy(largeText = it)) })
        }
    }
}

/**
 * Approximate preview of the home-screen widget, drawn over a wallpaper-like gradient so the
 * background opacity is visible. Times are placeholders: no departures are invented here.
 */
@Composable
private fun WidgetPreview(from: String, to: String, style: WidgetStyle) {
    val palette = resolvePalette(style, systemDark = isSystemInDarkTheme())
    val scale = if (style.largeText) 1.2f else 1f
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle(R.string.widget_preview)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(Brush.linearGradient(listOf(Color(0xFF7E8BB0), Color(0xFF20263A))))
                .padding(20.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(if (palette.glass != null) 22.dp else 16.dp))
                    .then(
                        when (palette.glass) {
                            // Mirrors res/drawable/widget_glass_dark.xml and widget_glass_light.xml.
                            GlassBackground.DARK -> Modifier
                                .background(Color(0x8C121520))
                                .background(Brush.verticalGradient(0f to Color(0x24FFFFFF), 0.5f to Color.Transparent))
                                .border(1.dp, Color(0x40FFFFFF), RoundedCornerShape(22.dp))
                            GlassBackground.LIGHT -> Modifier
                                .background(Color(0x99FFFFFF))
                                .background(Brush.verticalGradient(0f to Color(0x80FFFFFF), 0.5f to Color.Transparent))
                                .border(1.dp, Color(0xCCFFFFFF), RoundedCornerShape(22.dp))
                            null -> Modifier.background(Color(palette.bg.toInt()))
                        },
                    )
                    .padding(12.dp),
            ) {
                Text(
                    text = stringResource(R.string.results_route_header, from, to),
                    color = Color(palette.accent.toInt()),
                    fontSize = (14 * scale).sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                )
                Spacer(modifier = Modifier.height(6.dp))
                repeat(3) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 2.dp)) {
                        Text(
                            text = "--:--",
                            color = Color(palette.text.toInt()),
                            fontSize = (15 * scale).sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(Color(palette.chipBg.toInt()))
                                .padding(horizontal = 6.dp, vertical = 1.dp),
                        ) {
                            Text(text = "···", color = Color(palette.accent.toInt()), fontSize = (12 * scale).sp)
                        }
                    }
                }
            }
        }
    }
}
