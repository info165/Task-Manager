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
  primary = CobaltPrimary,
  onPrimary = Color.White,
  primaryContainer = CobaltContainer,
  onPrimaryContainer = OnCobaltContainer,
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
  error = StatusDanger,
  onError = Color.White,
  errorContainer = StatusDangerContainer,
  onErrorContainer = StatusDanger,
)

private val DarkColorScheme = darkColorScheme(
  primary = DarkCobaltPrimary,
  onPrimary = Color(0xFF001C55),
  primaryContainer = DarkCobaltContainer,
  onPrimaryContainer = Color(0xFFD6E4FF),
  secondary = SkySecondary,
  onSecondary = Color(0xFF00254D),
  secondaryContainer = Color(0xFF0C3B6E),
  onSecondaryContainer = Color(0xFFD1E9FF),
  tertiary = Color(0xFF98A2B3),
  background = DarkSurfaceCanvas,
  onBackground = Color(0xFFF2F4F7),
  surface = DarkSurfaceCard,
  onSurface = Color(0xFFF2F4F7),
  surfaceVariant = DarkSurfaceElevated,
  onSurfaceVariant = Color(0xFFD0D5DD),
  outline = Color(0xFF344054),
  outlineVariant = Color(0xFF1D2939),
  error = Color(0xFFF97066),
  onError = Color(0xFF550600),
  errorContainer = Color(0xFF55160C),
  onErrorContainer = Color(0xFFFECDCA),
)

val AppShapes = Shapes(
  extraSmall = RoundedCornerShape(6.dp),
  small = RoundedCornerShape(10.dp),
  medium = RoundedCornerShape(16.dp),
  large = RoundedCornerShape(20.dp),
  extraLarge = RoundedCornerShape(24.dp),
)

@Composable
fun FunscholarTheme(
  darkTheme: Boolean = isSystemInDarkTheme(),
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
