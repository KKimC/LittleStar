package com.example.littlestar.domain.repository

import com.example.littlestar.domain.model.AppMode
import com.example.littlestar.domain.model.AppTheme
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.Flow

/**
 * 앱 설정(일일 연습 목표, 사용 모드 등) 제공 계약.
 */
interface SettingsRepository {
    val theme: StateFlow<AppTheme>
    fun setTheme(value: AppTheme)

    fun viewerMode(): String
    fun setViewerMode(value: String)
    fun lastPage(id: Long): Int
    fun setLastPage(id: Long, page: Int)
    val selectedDirectory: Flow<Long?>
    fun selectDirectory(id: Long)

    val dailyGoalMinutes: Flow<Int>
    suspend fun setDailyGoal(minutes: Int)

    /** 사용자가 선택한 사용 모드. 아직 선택하지 않았으면 null을 방출한다. */
    val appMode: Flow<AppMode?>
    suspend fun setAppMode(mode: AppMode)

    /** 최초 화면 분기를 위해 현재 모드를 동기적으로 읽는다. */
    fun currentAppMode(): AppMode?
}
