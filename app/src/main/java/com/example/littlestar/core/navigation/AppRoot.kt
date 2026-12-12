package com.example.littlestar.core.navigation

import com.example.littlestar.core.util.AppDiagnostics
import com.example.littlestar.core.util.AppDiagnostics.Event
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import com.example.littlestar.feature.study.*
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.navigation.compose.rememberNavController
import com.example.littlestar.di.LocalAppContainer
import com.example.littlestar.domain.model.AppMode
import com.example.littlestar.feature.mode.ModeSelectScreen
import kotlinx.coroutines.launch

@Composable
private fun ObserveScreens(nav: androidx.navigation.NavHostController, log: AppDiagnostics) {
    androidx.compose.runtime.LaunchedEffect(nav) {
        nav.currentBackStackEntryFlow.collect { entry ->
            val start = log.now()
            androidx.compose.runtime.withFrameNanos { }
            log.screen(entry.destination.route, entry.arguments?.getString("section"), log.now() - start)
        }
    }
}

@Composable
private fun OpenSharedFile(nav: androidx.navigation.NavHostController, uri: android.net.Uri?, lesson: Boolean) {
    if (uri == null) return
    val opened = androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(uri) {
        if (!opened.value) {
            nav.navigate(if (lesson) "study/LESSON" else Routes.SCANNER)
            nav.currentBackStackEntry?.savedStateHandle?.set(if (lesson) "sharedLesson" else "sharedPdf", uri)
            opened.value = true
        }
    }
}

/**
 * 앱 최상위 진입점.
 * 저장된 사용 모드에 따라 최초 선택 화면 / 태블릿 UI / 휴대폰 UI를 렌더링한다.
 * 설정에서 모드를 바꾸면 Flow 갱신으로 즉시 해당 UI로 전환된다.
 */
@Composable
fun AppRoot(sharedScore: android.net.Uri? = null, sharedLesson: Boolean = false) {
    val container = LocalAppContainer.current
    val mode by container.settingsRepository.appMode.collectAsState(
        initial = container.settingsRepository.currentAppMode()
    )
    val scope = rememberCoroutineScope()

    androidx.compose.runtime.LaunchedEffect(mode) {
        mode?.let { container.diagnostics.event(if (it == AppMode.PHONE) Event.PHONE else Event.TABLET) }
        if (mode != AppMode.PHONE) container.metronomeController.stop()
    }
    when (mode) {
        null -> ModeSelectScreen(
            onSelect = { selected ->
                scope.launch { container.settingsRepository.setAppMode(selected) }
            },
        )

        AppMode.TABLET -> {
            val navController = rememberNavController()
            ObserveScreens(navController, container.diagnostics)
            CompositionLocalProvider(LocalStudyNav provides StudyNavigation(navController, false)) {
                AppNavHost(navController = navController)
                OpenSharedFile(navController, sharedScore, sharedLesson)
            }
        }

        AppMode.PHONE -> {
            val navController = rememberNavController()
            ObserveScreens(navController, container.diagnostics)
            CompositionLocalProvider(LocalStudyNav provides StudyNavigation(navController, true)) {
                PhoneNavHost(navController = navController)
                OpenSharedFile(navController, sharedScore, sharedLesson)
            }
        }
    }
}
