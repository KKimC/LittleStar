package com.example.littlestar.core.design.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.example.littlestar.domain.model.AppTheme

@Composable
fun PianoFlowTheme(theme: AppTheme = AppTheme.DARK, content: @Composable () -> Unit) {
    val dark = when (theme) {
        AppTheme.SYSTEM -> isSystemInDarkTheme()
        AppTheme.LIGHT -> false
        AppTheme.DARK -> true
    }
    val colors = if (dark) NightSkyScheme else MoonlightScheme
    MaterialTheme(colorScheme = colors, typography = Typography, shapes = Shapes) {
        // 첫 실행의 모드 선택 화면과 내비게이션 전환 중에도 같은 배경을 사용한다.
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = colors.background,
            contentColor = colors.onBackground,
            content = content,
        )
    }
}
