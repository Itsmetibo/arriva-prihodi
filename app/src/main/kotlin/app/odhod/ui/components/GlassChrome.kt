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
import app.odhod.ui.theme.LocalGlass
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect

/**
 * Space the screens must leave free so content is not hidden by the floating chrome:
 * top = status bar, bottom = navigation bar plus the floating tab bar when it is shown.
 */
val LocalChromePadding = staticCompositionLocalOf { PaddingValues() }

/** Height the floating tab bar takes above the navigation bar, margins included. */
val GlassTabBarSpace = 64.dp + 12.dp + 12.dp

data class GlassTab(val key: String, val label: String, val icon: ImageVector)

@Composable
private fun glassChromeStyle(): HazeStyle {
    val g = LocalGlass.current
    return HazeStyle(
        backgroundColor = g.backdropBottom,
        tints = listOf(HazeTint(g.chrome)),
        blurRadius = 24.dp,
        noiseFactor = 0.06f,
    )
}

/** Floating capsule tab bar made of real (blurred) glass; the selected tab sits in a lighter pill. */
@Composable
fun GlassTabBar(
    tabs: List<GlassTab>,
    selectedKey: String?,
    onSelect: (GlassTab) -> Unit,
    hazeState: HazeState,
    modifier: Modifier = Modifier,
) {
    val g = LocalGlass.current
    val pill = if (g.dark) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.06f)
    Row(
        modifier = modifier
            .navigationBarsPadding()
            .padding(start = 24.dp, end = 24.dp, bottom = 12.dp)
            .fillMaxWidth()
            .height(64.dp)
            .clip(CircleShape)
            .hazeEffect(state = hazeState, style = glassChromeStyle())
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
 * Soft fade behind the status bar so content scrolling under it stays out of the way (Apple's "scroll edge").
 * A plain gradient, not a progressive blur: progressive blur shaders crashed the emulator's GPU layer and are
 * a driver risk on real phones, while the fade costs nothing and looks almost the same.
 */
@Composable
fun GlassStatusStrip(modifier: Modifier = Modifier) {
    val top = LocalGlass.current.backdropTop
    Box(
        modifier = modifier
            .fillMaxWidth()
            .windowInsetsTopHeight(WindowInsets.statusBars.add(WindowInsets(top = 28.dp)))
            .background(
                Brush.verticalGradient(
                    0f to top.copy(alpha = 0.98f),
                    0.6f to top.copy(alpha = 0.9f),
                    1f to top.copy(alpha = 0f),
                ),
            ),
    )
}

/** Large, bold screen title (Apple-style) that scrolls with the content. */
@Composable
fun LargeTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.headlineLarge,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = modifier.padding(start = 4.dp, top = 12.dp, bottom = 4.dp),
    )
}

/** Two or more options in a glass capsule; the chosen one sits in a lighter pill. */
@Composable
fun GlassSegmented(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val g = LocalGlass.current
    val pill = if (g.dark) Color.White.copy(alpha = 0.16f) else Color.White
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(44.dp)
            .clip(CircleShape)
            .background(g.fill)
            .border(1.dp, Brush.verticalGradient(listOf(g.borderTop, g.borderBottom)), CircleShape)
            .padding(4.dp)
            .selectableGroup(),
    ) {
        options.forEachIndexed { index, label ->
            val selected = index == selectedIndex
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
                    color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** Width of the red "delete" area revealed behind a card swiped to the left; zero at rest. */
fun revealedSwipeWidthPx(offsetPx: Float): Float = (-offsetPx).coerceAtLeast(0f)
