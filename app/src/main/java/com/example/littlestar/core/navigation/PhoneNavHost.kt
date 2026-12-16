package com.example.littlestar.core.navigation

import androidx.compose.runtime.Composable
import com.example.littlestar.feature.study.studyGraph
import com.example.littlestar.feature.study.ROUTINE_IDS
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import com.example.littlestar.feature.phone.PhoneHistoryScreen
import com.example.littlestar.feature.phone.PhoneHomeScreen
import com.example.littlestar.feature.phone.PhoneSongScreen
import com.example.littlestar.feature.scanner.ScannerScreen
import com.example.littlestar.feature.settings.SettingsScreen

/**
 * 휴대폰 모드 네비게이션 그래프.
 * 홈 -> 곡(연습/녹음) 과 홈 -> 연습 기록 / 설정 / 악보 추가 흐름을 정의한다.
 * 종이 악보로 연습하거나 전체 화면 뷰어를 선택할 수 있다.
 */
@Composable
fun PhoneNavHost(
    navController: NavHostController,
) {
    NavHost(
        navController = navController,
        startDestination = Routes.PHONE_HOME,
    ) {
        studyGraph()
        composable(Routes.PHONE_HOME) {
            PhoneHomeScreen(
                onOpenSettings = { navController.navigate(Routes.SETTINGS) },
                onOpenSong = { sheetId -> navController.navigate(Routes.phoneSong(sheetId)) },
                onOpenHistory = { navController.navigate(Routes.PHONE_HISTORY) },
                onAddSheet = { navController.navigate(Routes.SCANNER) },
            )
        }

        composable(
            route = Routes.PHONE_SONG,
            arguments = listOf(navArgument(Routes.ARG_SHEET_ID) { type = NavType.LongType },
                navArgument(Routes.ARG_AUTO_START) { type = NavType.BoolType; defaultValue = false }),
        ) { backStackEntry ->
            val sheetId = backStackEntry.arguments?.getLong(Routes.ARG_SHEET_ID) ?: 0L
            PhoneSongScreen(
                sheetId = sheetId,
                routineIds = backStackEntry.savedStateHandle[ROUTINE_IDS],
                autoStart = backStackEntry.arguments?.getBoolean(Routes.ARG_AUTO_START) == true,
                onBack = { navController.popBackStack() },
                onAppendPages = { navController.navigate(Routes.scannerAppend(sheetId)) },
            )
        }

        composable(Routes.PRACTICE_VIEWER, arguments = listOf(
            navArgument(Routes.ARG_SHEET_ID) { type = NavType.LongType },
            navArgument(Routes.ARG_AUTO_START) { type = NavType.BoolType; defaultValue = false },
        )) { entry ->
            com.example.littlestar.feature.viewer.PracticeViewerScreen(
                sheetId = requireNotNull(entry.arguments).getLong(Routes.ARG_SHEET_ID),
                onBack = { navController.popBackStack() },
            )
        }

        composable(Routes.PHONE_HISTORY) {
            PhoneHistoryScreen(onBack = { navController.popBackStack() })
        }

        composable(Routes.SETTINGS) { entry ->
            SettingsScreen(
                onBack = { navController.popBackStack() },
                openSync = entry.savedStateHandle[com.example.littlestar.feature.study.OPEN_SYNC] ?: false,
            )
        }

        composable(
            route = Routes.SCANNER_APPEND,
            arguments = listOf(navArgument(Routes.ARG_SHEET_ID) { type = NavType.LongType }),
        ) { backStackEntry ->
            val sheetId = backStackEntry.arguments?.getLong(Routes.ARG_SHEET_ID) ?: 0L
            ScannerScreen(
                appendSheetId = sheetId,
                onBack = { navController.popBackStack() },
                onSaved = { navController.popBackStack() },
            )
        }
    }
}
