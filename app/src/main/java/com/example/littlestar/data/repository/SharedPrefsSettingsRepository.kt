package com.example.littlestar.data.repository

import android.content.Context
import androidx.core.content.edit
import com.example.littlestar.domain.model.*
import kotlinx.coroutines.flow.map
import com.example.littlestar.domain.repository.SettingsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * SharedPreferences 기반 설정 저장소.
 * 값이 변경되면 StateFlow를 통해 구독자에게 즉시 반영된다.
 */
class SharedPrefsSettingsRepository(
    context: Context,
    private val study: StudyRepository,
) : SettingsRepository {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val appearance = MutableStateFlow(
        AppTheme.entries.firstOrNull { it.name == prefs.getString("theme", null) } ?: AppTheme.SYSTEM
    )
    override val theme = appearance.asStateFlow()

    override fun setTheme(value: AppTheme) {
        appearance.value = value
        prefs.edit { putString("theme", value.name) }
    }

    private val directory = MutableStateFlow(prefs.getLong("library_directory", 0L).takeIf { it > 0 })
    override val selectedDirectory = directory.asStateFlow()

    override fun selectDirectory(id: Long) {
        study.diagnostics.event(com.example.littlestar.core.util.AppDiagnostics.Event.FOLDER_SELECT, folder = id)
        directory.value = id
        prefs.edit { putLong("library_directory", id) }
    }

    override val dailyGoalMinutes: Flow<Int> = study.goal.map {
        if (it.type == GoalType.TIME || it.type == GoalType.BOTH) it.minutes else 0
    }
    override fun viewerMode(): String = prefs.getString("viewerMode", null) ?: "AUTO"
    override fun setViewerMode(value: String) { prefs.edit { putString("viewerMode", value) } }
    override fun lastPage(id: Long) = prefs.getInt("lastPage.$id", 0)
    override fun setLastPage(id: Long, page: Int) { prefs.edit { putInt("lastPage.$id", page) } }

    private val _appMode = MutableStateFlow(readAppMode())
    override val appMode: Flow<AppMode?> = _appMode.asStateFlow()

    override suspend fun setDailyGoal(minutes: Int) {
        val clamped = minutes.coerceIn(5, 300)
        study.changeGoal { it.copy(minutes = clamped) }
    }

    override suspend fun setAppMode(mode: AppMode) {
        _appMode.value = mode
        prefs.edit { putString(KEY_APP_MODE, mode.name) }
    }

    override fun currentAppMode(): AppMode? = _appMode.value

    private fun readAppMode(): AppMode? {
        val raw = prefs.getString(KEY_APP_MODE, null) ?: return null
        return runCatching { AppMode.valueOf(raw) }.getOrNull()
    }

    companion object {
        private const val PREFS_NAME = "pianoflow_settings"
        private const val KEY_DAILY_GOAL = "daily_goal_minutes"
        private const val KEY_APP_MODE = "app_mode"
        const val DEFAULT_DAILY_GOAL = 60

        // 새 목표가 저장되기 전에는 이전 버전에서 직접 지정한 시간 목표를 사용한다.
        fun initialGoal(context: Context): PracticeGoal {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            return PracticeGoal(
                type = if (prefs.contains(KEY_DAILY_GOAL)) GoalType.TIME else GoalType.FREE,
                minutes = prefs.getInt(KEY_DAILY_GOAL, DEFAULT_DAILY_GOAL),
            )
        }
    }
}
