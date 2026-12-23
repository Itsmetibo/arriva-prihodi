package app.odhod.widget

import android.content.Context
import android.content.res.Configuration
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.ImageProvider
import androidx.glance.appwidget.cornerRadius
import androidx.glance.background
import androidx.glance.layout.padding
import androidx.glance.material3.ColorProviders
import androidx.glance.text.FontWeight as GlanceFontWeight
import androidx.glance.text.Text as GlanceText
import androidx.glance.text.TextStyle as GlanceTextStyle
import androidx.glance.unit.ColorProvider
import app.odhod.R

private val FallbackGlanceColorProviders = ColorProviders(
    light = lightColorScheme(
        primary = Color(0xFF2C3E6B),
        onPrimary = Color(0xFFFFFFFF),
        primaryContainer = Color(0xFFDCE4FF),
        onPrimaryContainer = Color(0xFF0E1D42),
        secondary = Color(0xFF9C5700),
        onSecondary = Color(0xFFFFFFFF),
        secondaryContainer = Color(0xFFFFDCBA),
        onSecondaryContainer = Color(0xFF331A00),
        surface = Color(0xFFF2F3FA),
        onSurface = Color(0xFF191C22),
        surfaceVariant = Color(0xFFE6E8F1),
        onSurfaceVariant = Color(0xFF565E71),
    ),
    dark = darkColorScheme(
        primary = Color(0xFFB3C5FF),
        onPrimary = Color(0xFF10244E),
        primaryContainer = Color(0xFF273966),
        onPrimaryContainer = Color(0xFFDCE4FF),
        secondary = Color(0xFFFFB964),
        onSecondary = Color(0xFF4F2A00),
        secondaryContainer = Color(0xFF723F00),
        onSecondaryContainer = Color(0xFFFFDCBA),
        surface = Color(0xFF1E2028),
        onSurface = Color(0xFFE3E2E9),
        surfaceVariant = Color(0xFF282B34),
        onSurfaceVariant = Color(0xFFA9ADBA),
    ),
)

@Composable
internal fun OdhodGlanceTheme(content: @Composable () -> Unit) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        GlanceTheme(content = content)
    } else {
        GlanceTheme(colors = FallbackGlanceColorProviders, content = content)
    }
}

internal data class ResolvedGlanceColors(
    val accent: ColorProvider,
    val text: ColorProvider,
    val muted: ColorProvider,
    val chipBg: ColorProvider,
    val chipText: ColorProvider,
    val cornerRadius: Dp,
    val bgModifier: GlanceModifier,
)

private fun argbProvider(value: Long): ColorProvider = ColorProvider(Color(value.toInt()))

@Composable
internal fun resolveGlanceColors(context: Context, style: WidgetStyle): ResolvedGlanceColors {
    val systemDark = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
        Configuration.UI_MODE_NIGHT_YES
    val palette = resolvePalette(style, systemDark)
    if (palette.useDynamicMaterialColors) {
        val m3 = GlanceTheme.colors
        return ResolvedGlanceColors(
            accent = m3.primary,
            text = m3.onSurface,
            muted = m3.onSurfaceVariant,
            chipBg = m3.primaryContainer,
            chipText = m3.onPrimaryContainer,
            cornerRadius = 26.dp,
            bgModifier = GlanceModifier.background(m3.widgetBackground),
        )
    }
    val bgMod = when (palette.glass) {
        GlassBackground.DARK -> GlanceModifier.background(ImageProvider(R.drawable.widget_glass_dark))
        GlassBackground.LIGHT -> GlanceModifier.background(ImageProvider(R.drawable.widget_glass_light))
        GlassBackground.FROSTED_DARK -> GlanceModifier.background(ImageProvider(R.drawable.widget_frosted_dark))
        GlassBackground.FROSTED_LIGHT -> GlanceModifier.background(ImageProvider(R.drawable.widget_frosted_light))
        null -> GlanceModifier.background(argbProvider(palette.bg))
    }
    val radius = when (palette.glass) {
        GlassBackground.FROSTED_DARK, GlassBackground.FROSTED_LIGHT -> 24.dp
        GlassBackground.DARK, GlassBackground.LIGHT -> 22.dp
        null -> 16.dp
    }
    return ResolvedGlanceColors(
        accent = argbProvider(palette.accent),
        text = argbProvider(palette.text),
        muted = argbProvider(palette.muted),
        chipBg = argbProvider(palette.chipBg),
        chipText = argbProvider(palette.chipText),
        cornerRadius = radius,
        bgModifier = bgMod,
    )
}

@Composable
internal fun GlanceRouteChip(
    name: String,
    colors: ResolvedGlanceColors,
    scale: Float,
) {
    GlanceText(
        text = name,
        style = GlanceTextStyle(color = colors.chipText, fontSize = (12 * scale).sp, fontWeight = GlanceFontWeight.Medium),
        modifier = GlanceModifier
            .background(colors.chipBg)
            .cornerRadius(6.dp)
            .padding(horizontal = 6.dp, vertical = 1.dp),
    )
}

@Composable
internal fun WidgetConfigSectionTitle(res: Int) {
    Text(
        text = stringResource(res),
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SharedWidgetStylePicker(
    style: WidgetStyle,
    onChange: (WidgetStyle) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        WidgetConfigSectionTitle(R.string.widget_section_look)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                WidgetLook.MATERIAL_YOU to R.string.widget_look_material_you,
                WidgetLook.FROSTED to R.string.widget_look_frosted,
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

        val isSolid = style.look != WidgetLook.GLASS &&
            style.look != WidgetLook.FROSTED &&
            style.look != WidgetLook.MATERIAL_YOU
        if (isSolid) {
            WidgetConfigSectionTitle(R.string.widget_section_background)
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

        if (style.look != WidgetLook.MATERIAL_YOU) {
            WidgetConfigSectionTitle(R.string.widget_section_accent)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                WIDGET_ACCENTS.forEachIndexed { index, argb ->
                    val selected = style.accentIndex == index
                    val description = stringResource(R.string.widget_accent_cd, index + 1)
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(Color(argb.toInt()))
                            .border(
                                width = if (selected) 3.dp else 0.dp,
                                color = MaterialTheme.colorScheme.onSurface,
                                shape = CircleShape,
                            )
                            .semantics {
                                contentDescription = description
                                this.selected = selected
                            }
                            .clickable(
                                role = Role.RadioButton,
                                onClick = { onChange(style.copy(accentIndex = index)) },
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (selected) {
                            Icon(imageVector = Icons.Default.Check, contentDescription = null, tint = Color.White)
                        } else {
                            Spacer(modifier = Modifier.size(1.dp))
                        }
                    }
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .toggleable(
                    value = style.largeText,
                    role = Role.Switch,
                    onValueChange = { onChange(style.copy(largeText = it)) },
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.widget_large_text),
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.weight(1f),
            )
            Switch(checked = style.largeText, onCheckedChange = null)
        }
    }
}

internal data class PreviewColors(
    val accent: Color,
    val text: Color,
    val muted: Color,
    val chipBg: Color,
    val chipText: Color,
)

@Composable
internal fun WidgetPreviewFrame(
    style: WidgetStyle,
    content: @Composable ColumnScope.(PreviewColors) -> Unit,
) {
    val systemDark = isSystemInDarkTheme()
    val palette = resolvePalette(style, systemDark = systemDark)
    val context = LocalContext.current
    val previewColors = if (palette.useDynamicMaterialColors && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val dyn = if (systemDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        PreviewColors(
            accent = dyn.primary,
            text = dyn.onSurface,
            muted = dyn.onSurfaceVariant,
            chipBg = dyn.primaryContainer,
            chipText = dyn.onPrimaryContainer,
        )
    } else {
        PreviewColors(
            accent = Color(palette.accent.toInt()),
            text = Color(palette.text.toInt()),
            muted = Color(palette.muted.toInt()),
            chipBg = Color(palette.chipBg.toInt()),
            chipText = Color(palette.chipText.toInt()),
        )
    }
    val dynamicBg = if (palette.useDynamicMaterialColors && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val dyn = if (systemDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dyn.surfaceContainerLow
    } else {
        Color(palette.bg.toInt())
    }
    val corner = when {
        palette.useDynamicMaterialColors -> 26.dp
        palette.glass == GlassBackground.FROSTED_DARK || palette.glass == GlassBackground.FROSTED_LIGHT -> 24.dp
        palette.glass != null -> 22.dp
        else -> 16.dp
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        WidgetConfigSectionTitle(R.string.widget_preview)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(Brush.linearGradient(listOf(Color(0xFF6B7EB0), Color(0xFF425478), Color(0xFF1F263B))))
                .padding(20.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(corner))
                    .then(
                        when (palette.glass) {
                            GlassBackground.DARK -> Modifier
                                .background(Color(0x8C121520))
                                .background(Brush.verticalGradient(0f to Color(0x24FFFFFF), 0.5f to Color.Transparent))
                                .border(1.dp, Color(0x40FFFFFF), RoundedCornerShape(corner))
                            GlassBackground.LIGHT -> Modifier
                                .background(Color(0x99FFFFFF))
                                .background(Brush.verticalGradient(0f to Color(0x80FFFFFF), 0.5f to Color.Transparent))
                                .border(1.dp, Color(0xCCFFFFFF), RoundedCornerShape(corner))
                            GlassBackground.FROSTED_DARK -> Modifier
                                .background(Color(0xAD101726))
                                .background(Brush.verticalGradient(0f to Color(0x3BFFFFFF), 0.5f to Color(0x1AFFFFFF), 1f to Color(0x14FFFFFF)))
                                .border(1.5.dp, Color(0x73FFFFFF), RoundedCornerShape(corner))
                            GlassBackground.FROSTED_LIGHT -> Modifier
                                .background(Color(0xB8F4F8FF))
                                .background(Brush.verticalGradient(0f to Color(0x99FFFFFF), 0.5f to Color(0x40F0F5FF), 1f to Color(0x4DE4ECFA)))
                                .border(1.5.dp, Color(0xF2FFFFFF), RoundedCornerShape(corner))
                            null -> Modifier.background(dynamicBg)
                        },
                    )
                    .padding(14.dp),
                content = { content(previewColors) },
            )
        }
    }
}
