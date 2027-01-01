package com.jeiel85.caduceus.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.jeiel85.caduceus.R

/**
 * The colours, and what each of them means. They are the staff's own (`assets/staff/inks.json`) and mean
 * the same on every screen: [you] is what the user does, [agent] what the agent does, [rod] the link
 * to the server, [gate] something that stands still until the user answers.
 */
@Immutable
data class Lume(
  val dark: Boolean,
  val ground: Color, val raised: Color, val high: Color, val sunk: Color,
  val ink: Color, val soft: Color, val faint: Color, val hair: Color,
  val you: Color, val onYou: Color, val youWash: Color,
  val agent: Color, val agentWash: Color,
  val rod: Color, val rodWash: Color,
  val gate: Color, val onGate: Color, val gateWash: Color,
  val bad: Color, val badWash: Color,
)

val NightLume = Lume(
  dark = true,
  ground = Color(0xFF0A0D13), raised = Color(0xFF131823), high = Color(0xFF1C2331), sunk = Color(0xFF05070B),
  ink = Color(0xFFF2F4F9), soft = Color(0xFFB3BBCC), faint = Color(0xFF8790A4), hair = Color(0xFF262E3D),
  you = Color(0xFFA5B7FF), onYou = Color(0xFF0B1434), youWash = Color(0xFF1B2444),
  agent = Color(0xFF66E5C9), agentWash = Color(0xFF10302C),
  rod = Color(0xFFFFD9A0), rodWash = Color(0xFF32281A),
  gate = Color(0xFFFF9166), onGate = Color(0xFF2B0F03), gateWash = Color(0xFF381B10),
  bad = Color(0xFFFF8C8C), badWash = Color(0xFF3A1719),
)

val DayLume = Lume(
  dark = false,
  ground = Color(0xFFF1F4F8), raised = Color(0xFFFFFFFF), high = Color(0xFFE2E8F1), sunk = Color(0xFFE7ECF4),
  ink = Color(0xFF0F1420), soft = Color(0xFF424C61), faint = Color(0xFF5B667C), hair = Color(0xFFCFD7E3),
  you = Color(0xFF3247C9), onYou = Color(0xFFFFFFFF), youWash = Color(0xFFDEE4FF),
  agent = Color(0xFF056C5C), agentWash = Color(0xFFCFF1EA),
  rod = Color(0xFF7D5510), rodWash = Color(0xFFF6E7CB),
  gate = Color(0xFFB2380B), onGate = Color(0xFFFFFFFF), gateWash = Color(0xFFFFE2D6),
  bad = Color(0xFFB0242A), badWash = Color(0xFFFFDFDF),
)

val LocalLume = staticCompositionLocalOf { NightLume }

/** The colours of the theme around: `lume.agent`. */
val lume: Lume @Composable get() = LocalLume.current

private fun Lume.scheme() = (if (dark) darkColorScheme() else lightColorScheme()).copy(
  primary = you, onPrimary = onYou, primaryContainer = youWash, onPrimaryContainer = ink,
  secondary = agent, onSecondary = if (dark) Color(0xFF00382F) else Color.White, secondaryContainer = agentWash, onSecondaryContainer = ink,
  tertiary = gate, onTertiary = onGate, tertiaryContainer = gateWash, onTertiaryContainer = ink,
  background = ground, onBackground = ink, surface = ground, onSurface = ink, surfaceVariant = high, onSurfaceVariant = soft,
  surfaceContainerLowest = sunk, surfaceContainerLow = raised, surfaceContainer = raised, surfaceContainerHigh = if (dark) Color(0xFF181F2C) else Color(0xFFF8FAFD), surfaceContainerHighest = high,
  surfaceTint = Color.Transparent, outline = faint, outlineVariant = hair,
  error = bad, onError = if (dark) Color(0xFF3B0508) else Color.White, errorContainer = badWash, onErrorContainer = ink,
  inverseSurface = if (dark) Color(0xFFE4E9F2) else Color(0xFF1B2230), inverseOnSurface = if (dark) Color(0xFF12161F) else Color(0xFFF1F4F8), inversePrimary = if (dark) Color(0xFF3247C9) else Color(0xFFA5B7FF),
)

@OptIn(ExperimentalTextApi::class)
private fun weight(w: Int) = Font(R.font.caduceus_sans, FontWeight(w), variationSettings = FontVariation.Settings(FontVariation.weight(w)))

/** Pretendard, cut down (tools/font/make.py); scripts it lacks come from the phone. */
val Sans = FontFamily(weight(400), weight(500), weight(600), weight(700))
val MonoFamily = FontFamily(Font(R.font.caduceus_mono, FontWeight.Normal), Font(R.font.caduceus_mono_semibold, FontWeight.SemiBold))

private fun type(size: Int, line: Int, w: Int, spacing: Float = 0f, balance: Boolean = false) = TextStyle(
  fontFamily = Sans, fontSize = size.sp, lineHeight = line.sp, fontWeight = FontWeight(w), letterSpacing = if (spacing == 0f) TextUnit.Unspecified else spacing.em,
  platformStyle = PlatformTextStyle(includeFontPadding = false), lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
  // Korean and Japanese lines end between words on Android 13 and later, as headings do.
  lineBreak = if (balance) LineBreak.Heading else LineBreak.Paragraph.copy(wordBreak = LineBreak.WordBreak.Phrase),
)

private val AppTypography = Typography(
  displayLarge = type(52, 60, 700, -.03f, true), displayMedium = type(44, 52, 700, -.03f, true), displaySmall = type(34, 42, 700, -.025f, true), headlineLarge = type(30, 38, 700, -.022f, true),
  headlineMedium = type(26, 34, 700, -.02f, true), headlineSmall = type(22, 30, 700, -.018f, true),
  titleLarge = type(20, 28, 700, -.015f, true), titleMedium = type(17, 25, 600, -.01f), titleSmall = type(15, 22, 600, -.005f),
  bodyLarge = type(16, 26, 400), bodyMedium = type(15, 23, 400), bodySmall = type(13, 20, 400),
  labelLarge = type(15, 20, 600, -.005f), labelMedium = type(13, 18, 500), labelSmall = type(12, 16, 500),
)

/** Commands, logs, ids: every character as it is, no ligatures. */
val Mono = TextStyle(fontFamily = MonoFamily, fontSize = 13.sp, lineHeight = 20.sp, platformStyle = PlatformTextStyle(includeFontPadding = false), lineBreak = LineBreak.Simple)

private val AppShapes = Shapes(
  extraSmall = RoundedCornerShape(10.dp), small = RoundedCornerShape(12.dp), medium = RoundedCornerShape(16.dp),
  large = RoundedCornerShape(22.dp), extraLarge = RoundedCornerShape(28.dp),
)

enum class ThemeMode { SYSTEM, DARK, LIGHT }

@Composable
fun CaduceusTheme(mode: ThemeMode = ThemeMode.SYSTEM, content: @Composable () -> Unit) {
  val dark = when (mode) { ThemeMode.SYSTEM -> isSystemInDarkTheme(); ThemeMode.DARK -> true; ThemeMode.LIGHT -> false }
  val lume = if (dark) NightLume else DayLume
  val view = LocalView.current
  // The app's theme can differ from the phone's: the clock and the gesture bar follow the app.
  if (!view.isInEditMode) SideEffect {
    (view.context as? Activity)?.window?.let { w ->
      WindowCompat.getInsetsController(w, view).run { isAppearanceLightStatusBars = !dark; isAppearanceLightNavigationBars = !dark }
    }
  }
  CompositionLocalProvider(LocalLume provides lume) {
    MaterialTheme(colorScheme = lume.scheme(), typography = AppTypography, shapes = AppShapes, content = content)
  }
}
