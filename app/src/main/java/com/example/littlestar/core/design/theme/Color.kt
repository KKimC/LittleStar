package com.example.littlestar.core.design.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

// 별빛 호수, 앱 테마, 홈 일러스트가 같은 밤하늘 색을 공유한다.
// 앱 시작 전 창 배경과 아이콘의 기준색도 res/values/colors.xml에 맞춘다.
internal object Sky {
    val Night = Color(0xFF0C172B)
    val Lake = Color(0xFF14233A)
    val Moon = Color(0xFFF8F7F3)
    val Mist = Color(0xFFB0C0D8)
    val Frost = Color(0xFFDBE9FF)
    val DeepBlue = Color(0xFF14243F)
    val Rim = Color(0xFF2C405A)
    val Gold = Color(0xFFFFE1A3)
}

internal val NightSkyScheme = darkColorScheme(
    primary = Color(0xFFB5D6FF),
    onPrimary = Sky.DeepBlue,
    primaryContainer = Color(0xFF284769),
    onPrimaryContainer = Sky.Frost,
    inversePrimary = Color(0xFF295884),
    secondary = Color(0xFFC3CAEF),
    onSecondary = Color(0xFF1D2847),
    secondaryContainer = Color(0xFF303F62),
    onSecondaryContainer = Color(0xFFE0E6FF),
    tertiary = Sky.Gold,
    onTertiary = Color(0xFF382707),
    tertiaryContainer = Color(0xFF52412A),
    onTertiaryContainer = Color(0xFFFFEACA),
    background = Sky.Night,
    onBackground = Sky.Moon,
    surface = Sky.Lake,
    onSurface = Sky.Moon,
    surfaceDim = Sky.Night,
    surfaceBright = Color(0xFF304460),
    surfaceVariant = Color(0xFF233751),
    onSurfaceVariant = Sky.Mist,
    surfaceTint = Color(0xFFB5D6FF),
    surfaceContainerLowest = Color(0xFF081224),
    surfaceContainerLow = Color(0xFF101E34),
    surfaceContainer = Color(0xFF192B45),
    surfaceContainerHigh = Color(0xFF20344F),
    surfaceContainerHighest = Color(0xFF293E5C),
    inverseSurface = Sky.Frost,
    inverseOnSurface = Sky.Night,
    outline = Color(0xFF859BB8),
    outlineVariant = Sky.Rim,
    error = Color(0xFFFFB4AC),
    onError = Color(0xFF530F13),
    errorContainer = Color(0xFF70272A),
    onErrorContainer = Color(0xFFFFDAD6),
)

// 밝은 화면을 선택해도 같은 파란색 계열과 금색 강조를 유지한다.
internal val MoonlightScheme = lightColorScheme(
    primary = Color(0xFF275888),
    onPrimary = Color.White,
    primaryContainer = Sky.Frost,
    onPrimaryContainer = Sky.DeepBlue,
    inversePrimary = Color(0xFFB5D6FF),
    secondary = Color(0xFF46557E),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE0E6FF),
    onSecondaryContainer = Color(0xFF222E51),
    tertiary = Color(0xFF805312),
    onTertiary = Color.White,
    tertiaryContainer = Sky.Gold,
    onTertiaryContainer = Color(0xFF432D0B),
    background = Color(0xFFF1F5FC),
    onBackground = Sky.DeepBlue,
    surface = Color.White,
    onSurface = Sky.DeepBlue,
    surfaceDim = Color(0xFFD3DDEC),
    surfaceBright = Color.White,
    surfaceVariant = Color(0xFFE6ECF6),
    onSurfaceVariant = Color(0xFF465774),
    surfaceTint = Color(0xFF275888),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFEDF3FC),
    surfaceContainer = Color(0xFFE7EFFA),
    surfaceContainerHigh = Color(0xFFE0EAF7),
    surfaceContainerHighest = Color(0xFFD8E4F4),
    inverseSurface = Sky.Lake,
    inverseOnSurface = Sky.Moon,
    outline = Color(0xFF667B96),
    outlineVariant = Color(0xFFCED9EB),
    error = Color(0xFFA22329),
    onError = Color.White,
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF530F13),
)
