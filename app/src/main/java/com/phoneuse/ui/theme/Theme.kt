package com.phoneuse.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.phoneuse.app.ThemeMode

/** Design tokens for the light and dark themes. */
@Immutable
data class PuColors(
    val dark: Boolean,
    val bg: Color,
    val surface: Color,
    val line: Color,
    val lineSoft: Color,
    val inputBorder: Color,
    val text: Color,
    val textSub: Color,
    /** Secondary body text (step lines, card bodies). */
    val text2: Color,
    val bubble: Color,
    /** Fill of primary buttons, send/stop and switches: the text colour. */
    val primary: Color,
    val onPrimary: Color,
    val accent: Color,
    val accentText: Color,
    val accentSoft: Color,
    val accentBorder: Color,
    val danger: Color,
    val dangerSoft: Color,
    val dangerBorder: Color,
    val money: Color,
    val moneySoft: Color,
    val moneyBorder: Color,
    val secure: Color,
    val secureSoft: Color,
    val secureBorder: Color,
    val success: Color,
    /** Sunken boxes inside cards (file lists, quoted content). */
    val sunken: Color,
    val chip: Color,
    val segmentBg: Color,
    val segmentOn: Color,
    val switchOff: Color,
    val radioOff: Color,
    val scrim: Color,
    val glow: Color,
    val agentDot: Color,
    val liveBg: Color,
    val liveBorder: Color,
    val liveText: Color,
    /** Memory purple: used-memory chips, the "기억했어요" line. */
    val memory: Color,
    val memorySoft: Color,
    val memoryText: Color,
    /** Background of a memory the app is not sure about ("맞나요?"). */
    val guessBg: Color,
)

val LightPu = PuColors(
    dark = false,
    bg = Color(0xFFFFFFFF),
    surface = Color(0xFFF7F7F8),
    line = Color(0xFFE5E5E5),
    lineSoft = Color(0xFFF0F0F0),
    inputBorder = Color(0xFFD9D9D9),
    text = Color(0xFF0D0D0D),
    textSub = Color(0xFF6E6E6E),
    text2 = Color(0xFF353535),
    bubble = Color(0xFFF1F1F1),
    primary = Color(0xFF0D0D0D),
    onPrimary = Color(0xFFFFFFFF),
    accent = Color(0xFF10A37F),
    accentText = Color(0xFF0B7A5C),
    accentSoft = Color(0xFFE8F5F1),
    accentBorder = Color(0xFFB9E2D4),
    danger = Color(0xFFB42318),
    dangerSoft = Color(0xFFFEF0EE),
    dangerBorder = Color(0xFFF3C9C3),
    money = Color(0xFF0B7A5C),
    moneySoft = Color(0xFFE8F5F1),
    moneyBorder = Color(0xFFB9E2D4),
    secure = Color(0xFF0D0D0D),
    secureSoft = Color(0xFFF7F7F8),
    secureBorder = Color(0xFFE5E5E5),
    success = Color(0xFF0D0D0D),
    sunken = Color(0xFFF7F7F8),
    chip = Color(0xFFF7F7F8),
    segmentBg = Color(0xFFEFEFEF),
    segmentOn = Color(0xFFFFFFFF),
    switchOff = Color(0xFFCFCFCF),
    radioOff = Color(0xFF9B9B9B),
    scrim = Color(0x5214161A),
    glow = Color(0xFF10A37F),
    agentDot = Color(0xFF10A37F),
    liveBg = Color(0xFFE8F5F1),
    liveBorder = Color(0xFFB9E2D4),
    liveText = Color(0xFF0B7A5C),
    memory = Color(0xFF6E6E6E),
    memorySoft = Color(0xFFF1F1F1),
    memoryText = Color(0xFF0D0D0D),
    guessBg = Color(0xFFF8FBFA),
)

val DarkPu = PuColors(
    dark = true,
    bg = Color(0xFF212121),
    surface = Color(0xFF2F2F2F),
    line = Color(0xFF424242),
    lineSoft = Color(0xFF383838),
    inputBorder = Color(0xFF4A4A4A),
    text = Color(0xFFF5F5F5),
    textSub = Color(0xFFB4B4B4),
    text2 = Color(0xFFD7D7D7),
    bubble = Color(0xFF424242),
    primary = Color(0xFFF5F5F5),
    onPrimary = Color(0xFF212121),
    accent = Color(0xFF10A37F),
    accentText = Color(0xFF61D7B0),
    accentSoft = Color(0xFF173C32),
    accentBorder = Color(0xFF2A6B58),
    danger = Color(0xFFFF8A7A),
    dangerSoft = Color(0xFF3A1B18),
    dangerBorder = Color(0xFF5C2A24),
    money = Color(0xFF61D7B0),
    moneySoft = Color(0xFF173C32),
    moneyBorder = Color(0xFF2A6B58),
    secure = Color(0xFFF5F5F5),
    secureSoft = Color(0xFF2F2F2F),
    secureBorder = Color(0xFF424242),
    success = Color(0xFFF5F5F5),
    sunken = Color(0xFF2A2A2A),
    chip = Color(0xFF2A2A2A),
    segmentBg = Color(0xFF2A2A2A),
    segmentOn = Color(0xFF454545),
    switchOff = Color(0xFF4A4A4A),
    radioOff = Color(0xFF777777),
    scrim = Color(0x8C000000),
    glow = Color(0xFF10A37F),
    agentDot = Color(0xFF10A37F),
    liveBg = Color(0xFF173C32),
    liveBorder = Color(0xFF2A6B58),
    liveText = Color(0xFF61D7B0),
    memory = Color(0xFFB4B4B4),
    memorySoft = Color(0xFF333333),
    memoryText = Color(0xFFF5F5F5),
    guessBg = Color(0xFF263B35),
)

val LocalPu = staticCompositionLocalOf { LightPu }

/** Shorthand for the current palette. */
val pu: PuColors
    @Composable get() = LocalPu.current

/** System typography keeps the interface close to the mobile ChatGPT visual language and avoids runtime font downloads. */
val PlexSans = FontFamily.Default

/** System monospace for times, distances and counts. */
val PlexMono = FontFamily.Monospace

/** Tabular figures, as the boards' `.mono` class. */
val MonoStyle = TextStyle(fontFamily = PlexMono, fontFeatureSettings = "tnum")

private val BaseText = TextStyle(fontFamily = PlexSans, fontSize = 15.sp, lineHeight = 24.sp)

private val PuTypography = Typography().let { t ->
    Typography(
        displayLarge = t.displayLarge.copy(fontFamily = PlexSans),
        displayMedium = t.displayMedium.copy(fontFamily = PlexSans),
        displaySmall = t.displaySmall.copy(fontFamily = PlexSans),
        headlineLarge = t.headlineLarge.copy(fontFamily = PlexSans),
        headlineMedium = t.headlineMedium.copy(fontFamily = PlexSans),
        headlineSmall = t.headlineSmall.copy(fontFamily = PlexSans),
        titleLarge = t.titleLarge.copy(fontFamily = PlexSans),
        titleMedium = t.titleMedium.copy(fontFamily = PlexSans),
        titleSmall = t.titleSmall.copy(fontFamily = PlexSans),
        bodyLarge = BaseText,
        bodyMedium = BaseText,
        bodySmall = t.bodySmall.copy(fontFamily = PlexSans),
        labelLarge = t.labelLarge.copy(fontFamily = PlexSans),
        labelMedium = t.labelMedium.copy(fontFamily = PlexSans),
        labelSmall = t.labelSmall.copy(fontFamily = PlexSans),
    )
}

@Composable
fun isDark(mode: ThemeMode): Boolean = when (mode) {
    ThemeMode.SYSTEM -> isSystemInDarkTheme()
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
}

/** [fontScale]: Settings "글자 크기", on top of the system font size. */
@Composable
fun PhoneUseTheme(dark: Boolean, fontScale: Float = 1f, content: @Composable () -> Unit) {
    val c = if (dark) DarkPu else LightPu
    val scheme = if (dark) {
        darkColorScheme(
            primary = c.primary, onPrimary = c.onPrimary, background = c.bg, onBackground = c.text,
            surface = c.surface, onSurface = c.text, onSurfaceVariant = c.textSub, outline = c.inputBorder,
            outlineVariant = c.line, error = c.danger, surfaceContainerLow = c.surface, surfaceContainer = c.surface,
            surfaceContainerHigh = c.surface, surfaceContainerHighest = c.surface, scrim = Color.Black,
        )
    } else {
        lightColorScheme(
            primary = c.primary, onPrimary = c.onPrimary, background = c.bg, onBackground = c.text,
            surface = c.surface, onSurface = c.text, onSurfaceVariant = c.textSub, outline = c.inputBorder,
            outlineVariant = c.line, error = c.danger, surfaceContainerLow = c.surface, surfaceContainer = c.surface,
            surfaceContainerHigh = c.surface, surfaceContainerHighest = c.surface, scrim = Color.Black,
        )
    }
    val selection = TextSelectionColors(handleColor = c.accent, backgroundColor = c.accent.copy(alpha = 0.3f))
    MaterialTheme(colorScheme = scheme, typography = PuTypography) {
        CompositionLocalProvider(
            LocalPu provides c,
            androidx.compose.foundation.text.selection.LocalTextSelectionColors provides selection,
        ) {
            if (fontScale == 1f) {
                content()
            } else {
                val d = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(d.density, d.fontScale * fontScale), content = content)
            }
        }
    }
}
