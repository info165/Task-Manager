package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val LightColorScheme = lightColorScheme(
  primary = CorporateBlue,
  onPrimary = Color.White,
  primaryContainer = CorporateBlueContainer,
  onPrimaryContainer = OnCorporateBlueContainer,
  secondary = SkySecondary,
  onSecondary = Color.White,
  secondaryContainer = SkyContainer,
  onSecondaryContainer = OnSkyContainer,
  tertiary = SlateTertiary,
  onTertiary = Color.White,
  tertiaryContainer = SlateContainer,
  onTertiaryContainer = InkPrimary,
  background = SurfaceCanvas,
  onBackground = InkPrimary,
  surface = SurfaceWhite,
  onSurface = InkPrimary,
  surfaceVariant = SurfaceSubtle,
  onSurfaceVariant = InkSecondary,
  outline = OutlineBorder,
  outlineVariant = OutlineSubtle,
  error = StatusOverdue,
  onError = Color.White,
  errorContainer = StatusOverdueContainer,
  onErrorContainer = StatusOverdue,
)

private val DarkColorScheme = darkColorScheme(
  primary = DarkCobaltPrimary,
  onPrimary = Color(0xFF08204D),
  primaryContainer = DarkCobaltContainer,
  onPrimaryContainer = Color(0xFFDBEAFE),
  secondary = SkySecondary,
  onSecondary = Color(0xFF00254D),
  secondaryContainer = Color(0xFF0C3B6E),
  onSecondaryContainer = Color(0xFFD1E9FF),
  tertiary = Color(0xFF94A3B8),
  background = DarkSurfaceCanvas,
  onBackground = Color(0xFFF1F5F9),
  surface = DarkSurfaceCard,
  onSurface = Color(0xFFF1F5F9),
  surfaceVariant = DarkSurfaceElevated,
  onSurfaceVariant = Color(0xFFCBD5E1),
  outline = Color(0xFF334155),
  outlineVariant = Color(0xFF1E293B),
  error = Color(0xFFF87171),
  onError = Color(0xFF450A0A),
  errorContainer = Color(0xFF7F1D1D),
  onErrorContainer = Color(0xFFFEE2E2),
)

val AppShapes = Shapes(
  extraSmall = RoundedCornerShape(6.dp),
  small = RoundedCornerShape(10.dp),
  medium = RoundedCornerShape(14.dp),
  large = RoundedCornerShape(18.dp),
  extraLarge = RoundedCornerShape(24.dp),
)

@Composable
fun FunscholarTheme(
  darkTheme: Boolean = false,
  content: @Composable () -> Unit,
) {
  val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
  MaterialTheme(
    colorScheme = colorScheme,
    typography = AppTypography,
    shapes = AppShapes,
    content = content,
  )
}
