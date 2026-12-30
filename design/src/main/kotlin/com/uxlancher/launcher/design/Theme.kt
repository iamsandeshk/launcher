package com.uxlancher.launcher.design

import android.os.Build
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.uxlancher.launcher.core.LauncherSettings
import com.uxlancher.launcher.core.ThemeMode

/** Colours which Material has no role for. Values were sampled from the reference design. */
@Immutable
data class UxColors(
    val dark: Boolean,
    val skyTop: Color, val skyMid: Color, val skyBottom: Color,
    val ink: Color, val inkSoft: Color, val inkFaint: Color,
    val glassTint: Color, val glassStrong: Color, val glassEdge: Color,
    val pill: Color, val onPill: Color, val accent: Color, val tagPurple: Color, val tagBlue: Color,
    val drawer: Color, val drawerField: Color, val drawerDock: Color,
)

val LightUx = UxColors(
    dark = false,
    skyTop = Color(0xFFD2D5DE), skyMid = Color(0xFFB9BECD), skyBottom = Color(0xFF8D9CB9),
    ink = Color(0xFF0B0D12), inkSoft = Color(0xFF3F4554), inkFaint = Color(0xFF5E6474),
    glassTint = Color(0x66F1F3FA), glassStrong = Color(0xB3E9ECF5), glassEdge = Color(0xCCFFFFFF),
    pill = Color(0xFF050608), onPill = Color.White, accent = Color(0xFF0B6BCB), tagPurple = Color(0xFFB10FC0), tagBlue = Color(0xFF0C86D6),
    drawer = Color(0xFFFFFFFF), drawerField = Color(0xFFEDEDEE), drawerDock = Color(0xFFE3E3E5),
)
val DarkUx = UxColors(
    dark = true,
    skyTop = Color(0xFF23262F), skyMid = Color(0xFF1A1E2A), skyBottom = Color(0xFF10172A),
    ink = Color(0xFFF3F5FA), inkSoft = Color(0xFFC0C6D4), inkFaint = Color(0xFFA0A7B8),
    glassTint = Color(0x4D3A4154), glassStrong = Color(0xA6303647), glassEdge = Color(0x59FFFFFF),
    pill = Color(0xFFF3F5FA), onPill = Color(0xFF0B0D12), accent = Color(0xFF7DBBFF), tagPurple = Color(0xFFE07BEB), tagBlue = Color(0xFF6CBDF5),
    drawer = Color(0xFF0E1016), drawerField = Color(0xFF22252E), drawerDock = Color(0xFF2A2D37),
)

val LocalUx = staticCompositionLocalOf { LightUx }
/** True when the user, or the system's "remove animations" setting, asks for less motion. */
val LocalReduceMotion = staticCompositionLocalOf { false }

private val type = Typography().let { t ->
    fun TextStyle.tight(w: FontWeight) = copy(fontWeight = w, letterSpacing = (-0.2).sp)
    t.copy(headlineLarge = t.headlineLarge.tight(FontWeight.Medium), headlineMedium = t.headlineMedium.tight(FontWeight.Medium),
        headlineSmall = t.headlineSmall.tight(FontWeight.Medium), titleLarge = t.titleLarge.tight(FontWeight.Medium), titleMedium = t.titleMedium.tight(FontWeight.SemiBold))
}

@Composable
fun UxTheme(settings: LauncherSettings = LauncherSettings(), content: @Composable () -> Unit) {
    val dark = when (settings.theme) { ThemeMode.SYSTEM -> isSystemInDarkTheme(); ThemeMode.LIGHT -> false; ThemeMode.DARK -> true }
    val ctx = LocalContext.current
    val base = if (dark) DarkUx else LightUx
    val scheme = when {
        settings.dynamicColor && Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        dark -> darkColorScheme(primary = base.accent, onPrimary = Color(0xFF00274B), background = Color(0xFF12141B), surface = Color(0xFF12141B), onSurface = base.ink, onSurfaceVariant = base.inkSoft,
            surfaceContainer = Color(0xFF1C1F29), surfaceContainerHigh = Color(0xFF252936), secondaryContainer = Color(0xFF2B3A52), onSecondaryContainer = Color(0xFFD6E6FF))
        else -> lightColorScheme(primary = base.accent, background = Color(0xFFF1F2F7), surface = Color(0xFFF1F2F7), onSurface = base.ink, onSurfaceVariant = base.inkSoft,
            surfaceContainer = Color.White, surfaceContainerHigh = Color(0xFFE6E8F0), secondaryContainer = Color(0xFFD5E5F8), onSecondaryContainer = Color(0xFF06294B))
    }
    val ux = if (settings.dynamicColor && Build.VERSION.SDK_INT >= 31) base.copy(
        accent = scheme.primary, tagPurple = scheme.tertiary, tagBlue = scheme.primary,
        skyTop = scheme.surfaceContainerHigh, skyMid = scheme.surfaceContainerHighest, skyBottom = if (dark) scheme.primaryContainer else scheme.primaryFixedDim,
        glassTint = scheme.surfaceBright.copy(alpha = base.glassTint.alpha), glassStrong = scheme.surfaceBright.copy(alpha = base.glassStrong.alpha),
    ) else base
    val systemOff = android.provider.Settings.Global.getFloat(ctx.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    CompositionLocalProvider(LocalUx provides ux, LocalReduceMotion provides (settings.reduceMotion || systemOff)) {
        MaterialTheme(colorScheme = scheme, typography = type, content = content)
    }
}

/** Shared springs. All of them can be retargeted mid-flight and keep the finger's velocity. */
object Springs {
    fun <T> follow() = spring<T>(dampingRatio = 0.86f, stiffness = 700f)
    fun <T> settle() = spring<T>(dampingRatio = 0.82f, stiffness = 380f)
    fun <T> bouncy() = spring<T>(dampingRatio = 0.62f, stiffness = 420f)
    fun <T> gentle() = spring<T>(dampingRatio = 0.9f, stiffness = 180f)
    fun <T> instant() = spring<T>(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessHigh)
    @Composable fun <T> pick(normal: androidx.compose.animation.core.SpringSpec<T>) = if (LocalReduceMotion.current) instant() else normal
}
