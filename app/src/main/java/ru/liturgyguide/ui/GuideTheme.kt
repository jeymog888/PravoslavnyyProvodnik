package ru.liturgyguide.ui

import android.app.Activity
import android.view.View
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat

// The paper, ink and warm accent recur in the reader, calendar and source sheets.
internal val LightColors = lightColorScheme(
    primary = Color(0xFF155548), onPrimary = Color.White,
    primaryContainer = Color(0xFFE0EEE7), onPrimaryContainer = Color(0xFF123E34),
    secondary = Color(0xFF8A472D), onSecondary = Color.White,
    secondaryContainer = Color(0xFFF9E5D6), onSecondaryContainer = Color(0xFF622B18),
    tertiary = Color(0xFF835828), onTertiary = Color.White,
    background = Color(0xFFF8F6F0), onBackground = Color(0xFF212C28),
    surface = Color(0xFFFFFEFA), onSurface = Color(0xFF212C28),
    surfaceDim = Color(0xFFE6E2D9), surfaceBright = Color(0xFFFFFEFA),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFF4F2EB),
    surfaceContainer = Color(0xFFEDEBE3), surfaceContainerHigh = Color(0xFFE5E4DB),
    surfaceContainerHighest = Color(0xFFDCDED4),
    surfaceVariant = Color(0xFFE9ECE4), onSurfaceVariant = Color(0xFF505F59),
    outline = Color(0xFF727C75), outlineVariant = Color(0xFFD8DCD2),
    surfaceTint = Color(0xFF155548),
    inverseSurface = Color(0xFF20352D), inverseOnSurface = Color(0xFFF3F5EF), inversePrimary = Color(0xFFA8D7C8)
)
internal val DarkColors = darkColorScheme(
    primary = Color(0xFF9DD7C6), onPrimary = Color(0xFF073B32),
    primaryContainer = Color(0xFF1E3D35), onPrimaryContainer = Color(0xFFD6EDE4),
    secondary = Color(0xFFEDB291), onSecondary = Color(0xFF4A2718),
    secondaryContainer = Color(0xFF4D3024), onSecondaryContainer = Color(0xFFFDE0CD),
    tertiary = Color(0xFFE5BB84), onTertiary = Color(0xFF3F2B14),
    background = Color(0xFF111916), onBackground = Color(0xFFE6EBE6),
    surface = Color(0xFF1A2521), onSurface = Color(0xFFE6EBE6),
    surfaceDim = Color(0xFF111916), surfaceBright = Color(0xFF37443D),
    surfaceContainerLowest = Color(0xFF0F1613), surfaceContainerLow = Color(0xFF202C27),
    surfaceContainer = Color(0xFF283730), surfaceContainerHigh = Color(0xFF33413A),
    surfaceContainerHighest = Color(0xFF404E46),
    surfaceVariant = Color(0xFF333F39), onSurfaceVariant = Color(0xFFBCCAC2),
    outline = Color(0xFF93A49C), outlineVariant = Color(0xFF3A4B44),
    surfaceTint = Color(0xFF9DD7C6),
    inverseSurface = Color(0xFFE2ECE5), inverseOnSurface = Color(0xFF20352D), inversePrimary = Color(0xFF155548)
)
private val GuideTypography = Typography(
    displaySmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 34.sp, lineHeight = 40.sp),
    headlineLarge = TextStyle(fontFamily = FontFamily.Serif, fontWeight = FontWeight.SemiBold, fontSize = 30.sp, lineHeight = 36.sp),
    headlineMedium = TextStyle(fontFamily = FontFamily.Serif, fontWeight = FontWeight.SemiBold, fontSize = 27.sp, lineHeight = 34.sp),
    headlineSmall = TextStyle(fontFamily = FontFamily.Serif, fontWeight = FontWeight.Medium, fontSize = 24.sp, lineHeight = 30.sp),
    // Only overlong words in Russian UI headings are hyphenated. Body styles are also
    // used by Church Slavonic prayers and must not inherit a Russian dictionary.
    titleLarge = TextStyle(fontFamily = FontFamily.Serif, fontWeight = FontWeight.Medium, fontSize = 22.sp, lineHeight = 28.sp,
        localeList = LocaleList("ru"), hyphens = Hyphens.Auto, lineBreak = LineBreak.Simple),
    titleMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 18.sp, lineHeight = 25.sp),
    titleSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 16.sp, lineHeight = 23.sp),
    bodyLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 17.sp, lineHeight = 26.sp),
    bodyMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 16.sp, lineHeight = 24.sp),
    bodySmall = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 14.sp, lineHeight = 21.sp),
    labelLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 16.sp, lineHeight = 22.sp),
    labelMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 13.sp, lineHeight = 18.sp, letterSpacing = 0.2.sp),
    labelSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 17.sp)
)

@Composable
fun GuideTheme(dark: Boolean, content: @Composable () -> Unit) {
    val colors = if (dark) DarkColors else LightColors
    val view = LocalView.current
    if (!view.isInEditMode) SideEffect {
        val window = (view.context as? Activity)?.window
        if (window != null) {
            window.statusBarColor = Color.Transparent.toArgb()
            window.navigationBarColor = colors.background.toArgb()
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
    }
    MaterialTheme(
        colorScheme = colors, typography = GuideTypography,
        shapes = Shapes(small = RoundedCornerShape(12.dp), medium = RoundedCornerShape(16.dp), large = RoundedCornerShape(20.dp)),
        content = content
    )
}

/** Material 3 1.3 uses the system theme for its separate sheet window. The app's
 * explicitly selected theme may differ, so match that window to the actual surface. */
@Composable
internal fun GuideSheetSystemBars() {
    val view = LocalView.current
    val lightSurface = MaterialTheme.colorScheme.surfaceContainerLow.luminance() > .5f
    DisposableEffect(view, lightSurface) {
        val apply = Runnable {
            if (view.isAttachedToWindow) {
                val provider = generateSequence(view.parent) { it.parent }
                    .filterIsInstance<DialogWindowProvider>().firstOrNull()
                provider?.window?.let { window ->
                    WindowCompat.getInsetsController(window, window.decorView).apply {
                        isAppearanceLightStatusBars = lightSurface
                        isAppearanceLightNavigationBars = lightSurface
                    }
                }
            }
        }
        val listener = object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) { v.post(apply) }
            override fun onViewDetachedFromWindow(v: View) { v.removeCallbacks(apply) }
        }
        view.addOnAttachStateChangeListener(listener)
        view.post(apply)
        onDispose { view.removeCallbacks(apply); view.removeOnAttachStateChangeListener(listener) }
    }
}

/** Minimum touch area and upper bounds, never a fixed text height. */
internal object GuideMetrics {
    val target = 48.dp
    val readingWidth = 600.dp
    val sheetWidth = 640.dp
    val pageInset = 16.dp
    val rowGap = 12.dp
}
