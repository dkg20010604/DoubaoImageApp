package com.doubao.imageapp.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val LightColors = lightColorScheme(
  primary = BrandPrimaryLight,
  onPrimary = BrandOnPrimaryLight,
  primaryContainer = BrandPrimaryContainerLight,
  onPrimaryContainer = BrandOnPrimaryContainerLight,
  secondary = BrandSecondaryLight,
  onSecondary = BrandOnSecondaryLight,
  secondaryContainer = BrandSecondaryContainerLight,
  onSecondaryContainer = BrandOnSecondaryContainerLight,
  tertiary = BrandTertiaryLight,
  onTertiary = BrandOnTertiaryLight,
  tertiaryContainer = BrandTertiaryContainerLight,
  onTertiaryContainer = BrandOnTertiaryContainerLight,
  background = BrandSurfaceLight,
  onBackground = BrandOnSurfaceLight,
  surface = BrandSurfaceLight,
  onSurface = BrandOnSurfaceLight,
  surfaceVariant = BrandSurfaceVariantLight,
  onSurfaceVariant = BrandOnSurfaceVariantLight,
  surfaceContainerLowest = BrandSurfaceContainerLowestLight,
  surfaceContainerLow = BrandSurfaceContainerLowLight,
  surfaceContainer = BrandSurfaceContainerLight,
  surfaceContainerHigh = BrandSurfaceContainerHighLight,
  surfaceContainerHighest = BrandSurfaceContainerHighestLight,
  outline = BrandOutlineLight,
  outlineVariant = BrandOutlineVariantLight,
  error = BrandErrorLight,
  onError = BrandOnErrorLight,
  errorContainer = BrandErrorContainerLight,
  onErrorContainer = BrandOnErrorContainerLight,
)

private val DarkColors = darkColorScheme(
  primary = BrandPrimaryDark,
  onPrimary = BrandOnPrimaryDark,
  primaryContainer = BrandPrimaryContainerDark,
  onPrimaryContainer = BrandOnPrimaryContainerDark,
  secondary = BrandSecondaryDark,
  onSecondary = BrandOnSecondaryDark,
  secondaryContainer = BrandSecondaryContainerDark,
  onSecondaryContainer = BrandOnSecondaryContainerDark,
  tertiary = BrandTertiaryDark,
  onTertiary = BrandOnTertiaryDark,
  tertiaryContainer = BrandTertiaryContainerDark,
  onTertiaryContainer = BrandOnTertiaryContainerDark,
  background = BrandSurfaceDark,
  onBackground = BrandOnSurfaceDark,
  surface = BrandSurfaceDark,
  onSurface = BrandOnSurfaceDark,
  surfaceVariant = BrandSurfaceVariantDark,
  onSurfaceVariant = BrandOnSurfaceVariantDark,
  surfaceContainerLowest = BrandSurfaceContainerLowestDark,
  surfaceContainerLow = BrandSurfaceContainerLowDark,
  surfaceContainer = BrandSurfaceContainerDark,
  surfaceContainerHigh = BrandSurfaceContainerHighDark,
  surfaceContainerHighest = BrandSurfaceContainerHighestDark,
  outline = BrandOutlineDark,
  outlineVariant = BrandOutlineVariantDark,
  error = BrandErrorDark,
  onError = BrandOnErrorDark,
  errorContainer = BrandErrorContainerDark,
  onErrorContainer = BrandOnErrorContainerDark,
)

/** 圆角偏大，是现代 App 观感里最省力也最有效的一招 */
private val AppShapes = Shapes(
  extraSmall = RoundedCornerShape(8.dp),
  small = RoundedCornerShape(12.dp),
  medium = RoundedCornerShape(18.dp),
  large = RoundedCornerShape(24.dp),
  extraLarge = RoundedCornerShape(32.dp),
)

private val AppTypography = Typography(
  displaySmall = TextStyle(
    fontFamily = FontFamily.Default,
    fontWeight = FontWeight.Bold,
    fontSize = 32.sp,
    lineHeight = 38.sp,
    letterSpacing = (-0.5).sp,
  ),
  headlineMedium = TextStyle(
    fontFamily = FontFamily.Default,
    fontWeight = FontWeight.SemiBold,
    fontSize = 26.sp,
    lineHeight = 32.sp,
    letterSpacing = (-0.3).sp,
  ),
  titleLarge = TextStyle(
    fontFamily = FontFamily.Default,
    fontWeight = FontWeight.SemiBold,
    fontSize = 20.sp,
    lineHeight = 26.sp,
    letterSpacing = 0.sp,
  ),
  titleMedium = TextStyle(
    fontFamily = FontFamily.Default,
    fontWeight = FontWeight.SemiBold,
    fontSize = 16.sp,
    lineHeight = 22.sp,
    letterSpacing = 0.1.sp,
  ),
  bodyLarge = TextStyle(
    fontFamily = FontFamily.Default,
    fontWeight = FontWeight.Normal,
    fontSize = 16.sp,
    lineHeight = 24.sp,
    letterSpacing = 0.2.sp,
  ),
  bodyMedium = TextStyle(
    fontFamily = FontFamily.Default,
    fontWeight = FontWeight.Normal,
    fontSize = 14.sp,
    lineHeight = 21.sp,
    letterSpacing = 0.2.sp,
  ),
  bodySmall = TextStyle(
    fontFamily = FontFamily.Default,
    fontWeight = FontWeight.Normal,
    fontSize = 12.sp,
    lineHeight = 18.sp,
    letterSpacing = 0.3.sp,
  ),
  labelLarge = TextStyle(
    fontFamily = FontFamily.Default,
    fontWeight = FontWeight.SemiBold,
    fontSize = 14.sp,
    lineHeight = 20.sp,
    letterSpacing = 0.3.sp,
  ),
)

@Composable
fun DoubaoImageTheme(
  darkTheme: Boolean = isSystemInDarkTheme(),
  content: @Composable () -> Unit,
) {
  MaterialTheme(
    colorScheme = if (darkTheme) DarkColors else LightColors,
    shapes = AppShapes,
    typography = AppTypography,
    content = content,
  )
}

/** CTA 渐变：亮/暗两套端点，用 [isDark] 取色 */
fun gradientColors(isDark: Boolean): List<Color> =
  if (isDark) listOf(GradientStartDark, GradientEndDark)
  else listOf(GradientStartLight, GradientEndLight)
