package com.example.homepet.ui.theme

import android.app.Activity
import android.provider.Settings
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat

enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** Spacing scale in 4dp steps. */
object Spacing {
    val xs: Dp = 4.dp
    val sm: Dp = 8.dp
    val md: Dp = 12.dp
    val lg: Dp = 16.dp
    val xl: Dp = 20.dp
    val xxl: Dp = 24.dp
    val xxxl: Dp = 32.dp
}

/** True when the user turned animations off in system settings. */
val LocalReduceMotion = staticCompositionLocalOf { false }

private val LightColors = lightColorScheme(
    primary = Color(0xFF7551DB), onPrimary = Color.White,
    primaryContainer = Color(0xFFE9E2FF), onPrimaryContainer = Color(0xFF2A1A5E),
    secondary = Color(0xFF8C78C9), onSecondary = Color.White,
    secondaryContainer = Color(0xFFEDE7FA), onSecondaryContainer = Color(0xFF2E2547),
    tertiary = Color(0xFF8A5100), onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFFDCBE), onTertiaryContainer = Color(0xFF2C1600),
    background = Color(0xFFF8F7FC), onBackground = Color(0xFF211B35),
    surface = Color(0xFFFFFFFF), onSurface = Color(0xFF211B35),
    surfaceVariant = Color(0xFFF0ECF8), onSurfaceVariant = Color(0xFF6E687B),
    outline = Color(0xFF7C7589), outlineVariant = Color(0xFFDCD6E8),
    error = Color(0xFFBA1A1A), onError = Color.White,
    errorContainer = Color(0xFFFFDAD6), onErrorContainer = Color(0xFF410002),
    surfaceContainerLowest = Color(0xFFFFFFFF), surfaceContainerLow = Color(0xFFFBFAFE),
    surfaceContainer = Color(0xFFF4F1FA), surfaceContainerHigh = Color(0xFFF0ECF8),
    surfaceContainerHighest = Color(0xFFEAE5F4)
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFB6A0FF), onPrimary = Color(0xFF2B1766),
    primaryContainer = Color(0xFF403568), onPrimaryContainer = Color(0xFFE9E2FF),
    secondary = Color(0xFFC6B5F5), onSecondary = Color(0xFF2E2547),
    secondaryContainer = Color(0xFF3D3556), onSecondaryContainer = Color(0xFFEDE7FA),
    tertiary = Color(0xFFFFB870), onTertiary = Color(0xFF4A2800),
    tertiaryContainer = Color(0xFF693C00), onTertiaryContainer = Color(0xFFFFDCBE),
    background = Color(0xFF171522), onBackground = Color(0xFFF4F0FF),
    surface = Color(0xFF211E2C), onSurface = Color(0xFFF4F0FF),
    surfaceVariant = Color(0xFF302B3D), onSurfaceVariant = Color(0xFFC3BDCE),
    outline = Color(0xFF8A8398), outlineVariant = Color(0xFF514A60),
    error = Color(0xFFFFB4AB), onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A), onErrorContainer = Color(0xFFFFDAD6),
    surfaceContainerLowest = Color(0xFF120F1C), surfaceContainerLow = Color(0xFF1C1927),
    surfaceContainer = Color(0xFF252231), surfaceContainerHigh = Color(0xFF302B3D),
    surfaceContainerHighest = Color(0xFF3A3548)
)

/** Display = screen titles, Headline = sections, Title = cards, Body = text, Label = buttons/tabs. */
private val MimoTypography = Typography(
    displaySmall = TextStyle(fontSize = 30.sp, lineHeight = 36.sp, fontWeight = FontWeight.SemiBold),
    headlineSmall = TextStyle(fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.Medium),
    titleLarge = TextStyle(fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.Medium),
    titleMedium = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium),
    titleSmall = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 16.sp),
    labelLarge = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium),
    labelMedium = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(fontSize = 11.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium)
)

private val MimoShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun MimoTheme(mode: ThemeMode, content: @Composable () -> Unit) {
    val dark = when (mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val ctx = LocalContext.current
    val reduce = remember {
        Settings.Global.getFloat(ctx.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            val c = WindowCompat.getInsetsController(window, view)
            c.isAppearanceLightStatusBars = !dark
            c.isAppearanceLightNavigationBars = !dark
        }
    }
    CompositionLocalProvider(LocalReduceMotion provides reduce) {
        MaterialTheme(
            colorScheme = if (dark) DarkColors else LightColors,
            typography = MimoTypography, shapes = MimoShapes, content = content
        )
    }
}
