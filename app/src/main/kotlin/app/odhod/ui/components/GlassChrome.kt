package app.odhod.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.odhod.data.settings.AppStyle
import app.odhod.ui.theme.LocalAppStyle
import app.odhod.ui.theme.LocalBlurEnabled
import app.odhod.ui.theme.LocalGlass
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect

/**
 * Space the screens must leave free so content is not hidden by the floating/bottom chrome:
 * top = status bar, bottom = navigation bar plus the active tab bar when shown.
 */
val LocalChromePadding = staticCompositionLocalOf { PaddingValues() }

/** Height the floating Glass/Frosted tab bar takes above the navigation bar, margins included. */
val GlassTabBarSpace = 64.dp + 12.dp + 12.dp

/** Height the Material You / Pixel OS NavigationBar takes above the system navigation bar. */
val MaterialNavBarSpace = 80.dp

data class GlassTab(val key: String, val label: String, val icon: ImageVector)

@Composable
private fun glassChromeStyle(): HazeStyle {
    val g = LocalGlass.current
    val frosted = LocalAppStyle.current == AppStyle.FROSTED
    return HazeStyle(
        backgroundColor = g.backdropBottom,
        tints = listOf(HazeTint(g.chrome)),
        blurRadius = if (frosted) 30.dp else 24.dp,
        noiseFactor = if (frosted) 0.12f else 0.06f,
    )
}

/**
 * Adaptive bottom navigation bar:
 * - [AppStyle.MATERIAL_YOU]: authentic Pixel OS / Material 3 [NavigationBar] with tonal pill indicator.
 * - [AppStyle.GLASS] / [AppStyle.FROSTED]: floating translucent capsule with real Haze blur when
 *   [liveBlurAllowed] and [LocalBlurEnabled] are true, falling back cleanly to a high-frost translucent
 *   panel over MapLibre or when blur is reduced.
 */
@Composable
fun GlassTabBar(
    tabs: List<GlassTab>,
    selectedKey: String?,
    onSelect: (GlassTab) -> Unit,
    hazeState: HazeState,
    modifier: Modifier = Modifier,
    liveBlurAllowed: Boolean = true,
) {
    val style = LocalAppStyle.current
    if (style == AppStyle.MATERIAL_YOU) {
        val g = LocalGlass.current
        NavigationBar(
            modifier = modifier.fillMaxWidth(),
            containerColor = g.chrome,
            tonalElevation = 0.dp,
        ) {
            tabs.forEach { tab ->
                val selected = tab.key == selectedKey
                NavigationBarItem(
                    selected = selected,
                    onClick = { onSelect(tab) },
                    icon = { Icon(imageVector = tab.icon, contentDescription = null) },
                    label = { Text(text = tab.label, maxLines = 1) },
                )
            }
        }
        return
    }

    val g = LocalGlass.current
    val useBlur = liveBlurAllowed && LocalBlurEnabled.current
    val frosted = style == AppStyle.FROSTED
    val pill = when {
        frosted && g.dark -> Color.White.copy(alpha = 0.20f)
        frosted -> Color.White.copy(alpha = 0.82f)
        g.dark -> Color.White.copy(alpha = 0.14f)
        else -> Color.Black.copy(alpha = 0.06f)
    }
    val surfaceMod = if (useBlur) {
        Modifier.hazeEffect(state = hazeState, style = glassChromeStyle())
    } else {
        val fallbackAlpha = if (frosted) 0.82f else 0.88f
        Modifier.background(g.chrome.copy(alpha = fallbackAlpha))
    }
    val sheenMod = if (frosted && g.sheenTop.alpha > 0f) {
        Modifier.background(Brush.verticalGradient(0f to g.sheenTop, 0.55f to Color.Transparent))
    } else {
        Modifier
    }

    Row(
        modifier = modifier
            .navigationBarsPadding()
            .padding(start = 24.dp, end = 24.dp, bottom = 12.dp)
            .fillMaxWidth()
            .height(64.dp)
            .clip(CircleShape)
            .then(surfaceMod)
            .then(sheenMod)
            .border(1.dp, Brush.verticalGradient(listOf(g.borderTop, g.borderBottom)), CircleShape)
            .padding(5.dp)
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        tabs.forEach { tab ->
            val selected = tab.key == selectedKey
            val color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(CircleShape)
                    .background(if (selected) pill else Color.Transparent)
                    .selectable(selected = selected, role = Role.Tab, onClick = { onSelect(tab) }),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Icon(imageVector = tab.icon, contentDescription = null, tint = color)
                Spacer(Modifier.height(2.dp))
                Text(
                    text = tab.label,
                    color = color,
                    fontSize = 11.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1,
                )
            }
        }
    }
}

/**
 * Soft fade behind the status bar so content scrolling under it stays out of the way.
 * Uses a plain gradient (never progressive blur shaders, which are driver-risky on mid-range GPUs).
 */
@Composable
fun GlassStatusStrip(modifier: Modifier = Modifier) {
    val top = LocalGlass.current.backdropTop
    val isMaterial = LocalAppStyle.current == AppStyle.MATERIAL_YOU
    Box(
        modifier = modifier
            .fillMaxWidth()
            .windowInsetsTopHeight(WindowInsets.statusBars.add(WindowInsets(top = if (isMaterial) 12.dp else 28.dp)))
            .background(
                Brush.verticalGradient(
                    0f to top.copy(alpha = 0.98f),
                    0.65f to top.copy(alpha = if (isMaterial) 0.94f else 0.9f),
                    1f to top.copy(alpha = 0f),
                ),
            ),
    )
}

/** Large, bold screen title that scrolls with the content. */
@Composable
fun LargeTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.headlineLarge,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = modifier.padding(start = 4.dp, top = 12.dp, bottom = 4.dp),
    )
}

/** Two or more options in an adaptive capsule; switches cleanly between Material You, Glass, and Frosted. */
@Composable
fun GlassSegmented(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val style = LocalAppStyle.current
    val g = LocalGlass.current
    val containerColor = when (style) {
        AppStyle.MATERIAL_YOU -> MaterialTheme.colorScheme.surfaceContainerHigh
        else -> g.fill
    }
    val pill = when (style) {
        AppStyle.MATERIAL_YOU -> MaterialTheme.colorScheme.primaryContainer
        AppStyle.FROSTED -> if (g.dark) Color.White.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.92f)
        AppStyle.GLASS -> if (g.dark) Color.White.copy(alpha = 0.16f) else Color.White
    }
    val borderMod = if (style == AppStyle.MATERIAL_YOU) {
        Modifier
    } else {
        Modifier.border(1.dp, Brush.verticalGradient(listOf(g.borderTop, g.borderBottom)), CircleShape)
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(44.dp)
            .clip(CircleShape)
            .background(containerColor)
            .then(borderMod)
            .padding(4.dp)
            .selectableGroup(),
    ) {
        options.forEachIndexed { index, label ->
            val selected = index == selectedIndex
            val labelColor = when {
                selected && style == AppStyle.MATERIAL_YOU -> MaterialTheme.colorScheme.onPrimaryContainer
                selected -> MaterialTheme.colorScheme.onSurface
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(CircleShape)
                    .background(if (selected) pill else Color.Transparent)
                    .selectable(selected = selected, role = Role.Tab, onClick = { onSelect(index) }),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    color = labelColor,
                )
            }
        }
    }
}

/** Width of the red "delete" area revealed behind a card swiped to the left; zero at rest. */
fun revealedSwipeWidthPx(offsetPx: Float): Float = (-offsetPx).coerceAtLeast(0f)
