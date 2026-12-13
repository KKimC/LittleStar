package com.example.littlestar

import android.os.Bundle
import com.example.littlestar.core.util.AppDiagnostics.Event
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.luminance
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.example.littlestar.core.design.theme.PianoFlowTheme
import com.example.littlestar.core.navigation.AppRoot
import com.example.littlestar.di.AppContainer
import com.example.littlestar.di.LocalAppContainer

class MainActivity : ComponentActivity() {
    override fun onStart() {
        super.onStart()
        val container = (application as PianoFlowApplication).container
        container.diagnostics.event(Event.FOREGROUND)
        container.live.start()
        container.dots.onOpen(container.appScope)
    }

    override fun onStop() {
        val container = (application as PianoFlowApplication).container
        container.diagnostics.event(Event.BACKGROUND)
        container.live.stop()
        super.onStop()
    }

    private fun sharedScore(): android.net.Uri? {
        if (intent.type !in setOf("application/pdf", "application/zip", "application/x-zip-compressed")) return null
        val uri = when (intent.action) {
            android.content.Intent.ACTION_VIEW -> intent.data
            android.content.Intent.ACTION_SEND -> androidx.core.content.IntentCompat.getParcelableExtra(
                intent, android.content.Intent.EXTRA_STREAM, android.net.Uri::class.java)
                ?: intent.clipData?.takeIf { it.itemCount == 1 }?.getItemAt(0)?.uri
            else -> null
        }
        return uri?.takeIf { it.scheme == "content" }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // 앱 전체에서 시스템 바(상태바/내비게이션 바)를 숨기고,
        // 화면 하단에서 스와이프로 끌어올릴 때만 일시적으로 표시한다.
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
        setContent {
            val appContainer: AppContainer = (application as PianoFlowApplication).container
            val theme by appContainer.settingsRepository.theme.collectAsState()
            PianoFlowTheme(theme) {
                val lightBackground = MaterialTheme.colorScheme.background.luminance() > .5f
                SideEffect {
                    controller.isAppearanceLightStatusBars = lightBackground
                    controller.isAppearanceLightNavigationBars = lightBackground
                }
                CompositionLocalProvider(LocalAppContainer provides appContainer) {
                    AppRoot(sharedScore(), sharedLesson = intent.type != "application/pdf")
                }
            }
        }
    }
}
