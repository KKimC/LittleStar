package com.example.littlestar.core.navigation

/**
 * 앱 전체 화면 경로 정의.
 * Navigation Compose의 route 문자열과, 인자를 포함한 경로를 만드는 헬퍼를 제공한다.
 */
object Routes {
    const val DASHBOARD = "dashboard"
    const val SETTINGS = "settings"
    const val LAKE = "lake"
    const val SCANNER = "scanner"

    const val SCANNER_REPLACE = "scanner_replace/{sheetId}"
    const val SCANNER_APPEND = "scanner_append/{sheetId}"

    const val SHEET_DETAIL = "sheet_detail/{sheetId}"
    const val PRACTICE_VIEWER = "practice_viewer/{sheetId}?autoStart={autoStart}"

    // 휴대폰 모드
    const val PHONE_HOME = "phone_home"
    const val PHONE_SONG = "phone_song/{sheetId}?autoStart={autoStart}"
    const val PHONE_HISTORY = "phone_history"

    const val ARG_SHEET_ID = "sheetId"
    const val ARG_AUTO_START = "autoStart"

    fun sheetDetail(sheetId: Long): String = "sheet_detail/$sheetId"
    fun practiceViewer(sheetId: Long, autoStart: Boolean = false): String =
        "practice_viewer/$sheetId?autoStart=$autoStart"
    fun scannerReplace(sheetId: Long): String = "scanner_replace/$sheetId"
    fun scannerAppend(sheetId: Long): String = "scanner_append/$sheetId"
    fun phoneSong(sheetId: Long, autoStart: Boolean = false): String = "phone_song/$sheetId?autoStart=$autoStart"
}
