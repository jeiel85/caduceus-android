package com.jeiel85.caduceus.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object Brand {
  val Night = Color(0xFF0B1020)
  val Navy = Color(0xFF141C38)
  val Gold = Color(0xFFE8B64C)
  val GoldSoft = Color(0xFFF6D78B)
  val Serpent = Color(0xFF7FD1C7)
  val Sky = Color(0xFF9DB4FF)
  val Coral = Color(0xFFFF8A80)
  val heroGradient = Brush.linearGradient(listOf(Color(0xFF1F2B5C), Color(0xFF0B1020)))
  val goldGradient = Brush.horizontalGradient(listOf(Color(0xFFF6D78B), Color(0xFFE8B64C), Color(0xFFC98E2B)))
}

private val Dark = darkColorScheme(
  primary = Brand.Gold, onPrimary = Color(0xFF2A1C00), primaryContainer = Color(0xFF4A3608), onPrimaryContainer = Brand.GoldSoft,
  secondary = Brand.Serpent, onSecondary = Color(0xFF003731), secondaryContainer = Color(0xFF14423D), onSecondaryContainer = Color(0xFFB8F0E7),
  tertiary = Brand.Sky, onTertiary = Color(0xFF0E1E5A), tertiaryContainer = Color(0xFF26346B), onTertiaryContainer = Color(0xFFDCE2FF),
  background = Brand.Night, onBackground = Color(0xFFE6E8F2),
  surface = Brand.Night, onSurface = Color(0xFFE6E8F2), surfaceVariant = Color(0xFF232B47), onSurfaceVariant = Color(0xFFB4BAD0),
  surfaceContainerLowest = Color(0xFF070B17), surfaceContainerLow = Color(0xFF10172C), surfaceContainer = Color(0xFF141C36),
  surfaceContainerHigh = Color(0xFF1B2442), surfaceContainerHighest = Color(0xFF232D4F),
  outline = Color(0xFF4B5372), outlineVariant = Color(0xFF2C3452), error = Brand.Coral, onError = Color(0xFF5C0F0A),
)

private val Light = lightColorScheme(
  primary = Color(0xFF7D5A0B), onPrimary = Color.White, primaryContainer = Color(0xFFFFDE9E), onPrimaryContainer = Color(0xFF281800),
  secondary = Color(0xFF00696A), onSecondary = Color.White, secondaryContainer = Color(0xFFB4EFEA), onSecondaryContainer = Color(0xFF00201F),
  tertiary = Color(0xFF4458A9), onTertiary = Color.White, tertiaryContainer = Color(0xFFDCE1FF), onTertiaryContainer = Color(0xFF00164F),
  background = Color(0xFFFAF7F0), onBackground = Color(0xFF1C1B17), surface = Color(0xFFFAF7F0), onSurface = Color(0xFF1C1B17),
  surfaceVariant = Color(0xFFECE3D2), onSurfaceVariant = Color(0xFF4D4639),
  surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFF5F1E8), surfaceContainer = Color(0xFFEFEBE1),
  surfaceContainerHigh = Color(0xFFE9E5DB), surfaceContainerHighest = Color(0xFFE3DFD5),
  outline = Color(0xFF7F7667), outlineVariant = Color(0xFFD1C5B4),
)

private val AppTypography = Typography().run {
  copy(
    headlineMedium = headlineMedium.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.3).sp),
    titleLarge = titleLarge.copy(fontWeight = FontWeight.SemiBold),
    titleMedium = titleMedium.copy(fontWeight = FontWeight.SemiBold),
    labelLarge = labelLarge.copy(fontWeight = FontWeight.SemiBold),
  )
}

val Mono = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp, lineHeight = 18.sp)

private val AppShapes = Shapes(
  extraSmall = RoundedCornerShape(8.dp), small = RoundedCornerShape(12.dp), medium = RoundedCornerShape(18.dp),
  large = RoundedCornerShape(24.dp), extraLarge = RoundedCornerShape(32.dp),
)

enum class ThemeMode { SYSTEM, DARK, LIGHT }

@Composable
fun CaduceusTheme(mode: ThemeMode = ThemeMode.SYSTEM, content: @Composable () -> Unit) {
  val dark = when (mode) { ThemeMode.SYSTEM -> isSystemInDarkTheme(); ThemeMode.DARK -> true; ThemeMode.LIGHT -> false }
  MaterialTheme(colorScheme = if (dark) Dark else Light, typography = AppTypography, shapes = AppShapes, content = content)
}
