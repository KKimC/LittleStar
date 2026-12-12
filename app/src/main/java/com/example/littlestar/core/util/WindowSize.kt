package com.example.littlestar.core.util

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalDensity

/**
 * 화면 크기 구분. Compose에서 제공하는 Window Size Class 개념을
 * 실제 앱 창의 너비로 구분한다.
 *
 *  - Compact  : 폰 세로
 *  - Medium   : 폰 가로 / 작은 태블릿 세로
 *  - Expanded : 태블릿 가로 (넓은 화면)
 */
enum class WindowSizeClass {
    Compact,
    Medium,
    Expanded,
}

@Composable
fun rememberWindowSizeClass(): WindowSizeClass {
    val widthDp = LocalWindowInfo.current.containerSize.width / LocalDensity.current.density
    return when {
        widthDp >= 840 -> WindowSizeClass.Expanded
        widthDp >= 600 -> WindowSizeClass.Medium
        else -> WindowSizeClass.Compact
    }
}

/** 가로(넓은) 화면에서 나란히 배치할지 여부 */
@Composable
fun isWideLayout(): Boolean =
    rememberWindowSizeClass() == WindowSizeClass.Expanded
