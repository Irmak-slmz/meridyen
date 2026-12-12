package com.smartcane.app.presentation.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/*
 * Yüksek kontrastlı palet. Tüm metin/arka plan çiftleri WCAG AA (≥ 4.5:1) üzerinde seçildi.
 * Dinamik renk (Material You) bilinçli olarak kapalıdır: duvar kağıdından türeyen renkler
 * kontrastı düşürebilir.
 */
private val Navy950 = Color(0xFF0B1220)
private val Navy900 = Color(0xFF151F30)
private val Navy800 = Color(0xFF202C3D)
private val Amber = Color(0xFFFFC629)
private val AmberDark = Color(0xFF7A5300)
private val Cream = Color(0xFFF7F4EC)
private val Ink = Color(0xFF0B1220)
private val Mint = Color(0xFF25D9C3)
private val MintDark = Color(0xFF00695D)
private val Coral = Color(0xFFFF8178)
private val CoralDark = Color(0xFFB00020)

private val DarkColors = darkColorScheme(
    primary = Mint, onPrimary = Ink,
    secondary = Color(0xFF9CC8FF), onSecondary = Ink,
    tertiary = Amber, onTertiary = Ink,
    error = Coral, onError = Ink,
    background = Navy950, onBackground = Color.White,
    surface = Navy900, onSurface = Color.White,
    surfaceVariant = Navy800, onSurfaceVariant = Color(0xFFD5DCEA),
    outline = Color(0xFFAAB7C8),
)

private val LightColors = lightColorScheme(
    primary = AmberDark, onPrimary = Color.White,
    secondary = MintDark, onSecondary = Color.White,
    tertiary = Color(0xFF0B4F9C), onTertiary = Color.White,
    error = CoralDark, onError = Color.White,
    background = Cream, onBackground = Ink,
    surface = Color.White, onSurface = Ink,
    surfaceVariant = Color(0xFFE9E4D6), onSurfaceVariant = Color(0xFF2E3445),
    outline = Color(0xFF5B6478),
)

/** Görme zorluğu yaşayan kullanıcılar için büyütülmüş tipografi. sp birimi sistem ölçeğine uyar. */
private val SmartCaneTypography = Typography(
    displaySmall = TextStyle(fontSize = 34.sp, lineHeight = 40.sp, fontWeight = FontWeight.Black),
    headlineSmall = TextStyle(fontSize = 26.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold),
    titleLarge = TextStyle(fontSize = 24.sp, lineHeight = 30.sp, fontWeight = FontWeight.Bold),
    titleMedium = TextStyle(fontSize = 21.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 19.sp, lineHeight = 27.sp),
    bodyMedium = TextStyle(fontSize = 17.sp, lineHeight = 24.sp),
    labelLarge = TextStyle(fontSize = 21.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold),
)

@Composable
fun SmartCaneTheme(darkTheme: Boolean = true, content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = SmartCaneTypography,
        content = content,
    )
}
