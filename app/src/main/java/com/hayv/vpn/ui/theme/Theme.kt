package com.hayv.vpn.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import com.hayv.vpn.domain.model.AppLanguage

private val HayvDarkColorScheme = darkColorScheme(
    primary = HayvColors.ElectricBlue,
    onPrimary = HayvColors.TextPrimary,
    secondary = HayvColors.CyanAccent,
    onSecondary = HayvColors.BgBottom,
    tertiary = HayvColors.Emerald,
    background = HayvColors.BgBottom,
    onBackground = HayvColors.TextPrimary,
    surface = HayvColors.CardSurface,
    onSurface = HayvColors.TextPrimary,
    surfaceVariant = HayvColors.CardSurfaceElevated,
    onSurfaceVariant = HayvColors.TextSecondary,
    outline = HayvColors.CardBorder,
    error = HayvColors.RedAlert,
)

@Composable
fun HayvVpnTheme(
    language: AppLanguage,
    content: @Composable () -> Unit,
) {
    val direction = if (language.isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr
    CompositionLocalProvider(LocalLayoutDirection provides direction) {
        MaterialTheme(
            colorScheme = HayvDarkColorScheme,
            typography = hayvTypography(isPersian = language == AppLanguage.FA),
            content = content,
        )
    }
}
