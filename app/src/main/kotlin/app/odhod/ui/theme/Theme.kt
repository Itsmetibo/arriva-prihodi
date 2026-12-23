package app.odhod.ui.theme

import android.app.Activity
import android.content.Context
import android.os.Build
import android.os.PowerManager
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import app.odhod.data.settings.AppStyle
import app.odhod.data.settings.ThemeMode

// Warm transit slate-indigo + amber palette (explicitly distinct from Arriva turquoise).
private val LightColors = lightColorScheme(
    primary = Color(0xFF2C3E6B),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFDCE4FF),
    onPrimaryContainer = Color(0xFF0E1D42),
    secondary = Color(0xFF9C5700),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFFFDCBA),
    onSecondaryContainer = Color(0xFF331A00),
    tertiary = Color(0xFF5A4C72),
    onTertiary = Color(0xFFFFFFFF),
    background = Color(0xFFF9F9FC),
    onBackground = Color(0xFF1A1B20),
    surface = Color(0xFFF9F9FC),
    onSurface = Color(0xFF1A1B20),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF2F3FA),
    surfaceContainer = Color(0xFFECEEF6),
    surfaceContainerHigh = Color(0xFFE6E8F1),
    surfaceContainerHighest = Color(0xFFE0E2EC),
    surfaceVariant = Color(0xFFE3E5EE),
    onSurfaceVariant = Color(0xFF444752),
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFB3C5FF),
    onPrimary = Color(0xFF10244E),
    primaryContainer = Color(0xFF273966),
    onPrimaryContainer = Color(0xFFDCE4FF),
    secondary = Color(0xFFFFB964),
    onSecondary = Color(0xFF4F2A00),
    secondaryContainer = Color(0xFF723F00),
    onSecondaryContainer = Color(0xFFFFDCBA),
    tertiary = Color(0xFFCBBCE8),
    onTertiary = Color(0xFF33274A),
    background = Color(0xFF121318),
    onBackground = Color(0xFFE3E2E9),
    surface = Color(0xFF121318),
    onSurface = Color(0xFFE3E2E9),
    surfaceContainerLowest = Color(0xFF0C0D12),
    surfaceContainerLow = Color(0xFF191B22),
    surfaceContainer = Color(0xFF1E2028),
    surfaceContainerHigh = Color(0xFF282B34),
    surfaceContainerHighest = Color(0xFF333640),
    surfaceVariant = Color(0xFF444752),
    onSurfaceVariant = Color(0xFFC5C6D2),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
)

/** True-black variant for OLED screens: keeps accents, makes every background pure black. */
fun blackify(scheme: ColorScheme): ColorScheme = scheme.copy(
    background = Color.Black,
    surface = Color.Black,
    surfaceContainerLowest = Color.Black,
    surfaceContainerLow = Color.Black,
    surfaceContainer = Color.Black,
    surfaceContainerHigh = Color(0xFF121212),
    surfaceContainerHighest = Color(0xFF1A1A1A),
    surfaceVariant = Color(0xFF1A1A1A),
    surfaceDim = Color.Black,
    surfaceBright = Color(0xFF1A1A1A),
)

@Composable
fun OdhodTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    appStyle: AppStyle = AppStyle.GLASS,
    useWallpaperColors: Boolean = true,
    reduceBlur: Boolean = false,
    content: @Composable () -> Unit,
) {
    val darkTheme = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK, ThemeMode.BLACK -> true
    }
    val context = LocalContext.current
    val baseScheme = when {
        useWallpaperColors && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> DarkColors
        else -> LightColors
    }
    val isBlack = themeMode == ThemeMode.BLACK
    val colorScheme = if (isBlack) blackify(baseScheme) else baseScheme

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            val insetsController = WindowCompat.getInsetsController(window, view)
            insetsController.isAppearanceLightStatusBars = !darkTheme
            insetsController.isAppearanceLightNavigationBars = !darkTheme
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                // Prevent ColorOS/MIUI/AOSP from painting a grey scrim over our edge-to-edge nav bar.
                window.isNavigationBarContrastEnforced = false
            }
        }
    }

    val isPowerSave = remember(context) {
        runCatching {
            (context.getSystemService(Context.POWER_SERVICE) as? PowerManager)?.isPowerSaveMode == true
        }.getOrDefault(false)
    }
    // Real-time RenderEffect blur is hardware-accelerated on API 31+ (Android 12+); fall back cleanly
    // on older devices, Power Save mode, or when the user enables Reduce blur.
    val blurEnabled = !reduceBlur && !isPowerSave && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && appStyle != AppStyle.MATERIAL_YOU

    val glass = when (appStyle) {
        AppStyle.GLASS -> glassColors(colorScheme, dark = darkTheme, black = isBlack)
        AppStyle.FROSTED -> frostedColors(colorScheme, dark = darkTheme, black = isBlack)
        AppStyle.MATERIAL_YOU -> materialYouGlassFallback(colorScheme, dark = darkTheme, black = isBlack)
    }
    val typography = if (appStyle == AppStyle.MATERIAL_YOU) PixelTypography else OdhodTypography

    MaterialTheme(colorScheme = colorScheme, typography = typography) {
        CompositionLocalProvider(
            LocalGlass provides glass,
            LocalAppStyle provides appStyle,
            LocalBlurEnabled provides blurEnabled,
            content = content,
        )
    }
}
