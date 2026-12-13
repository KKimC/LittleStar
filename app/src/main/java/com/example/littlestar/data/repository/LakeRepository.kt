package com.example.littlestar.data.repository

import android.content.SharedPreferences
import android.content.res.AssetManager
import com.example.littlestar.data.storage.readAtlas
import com.example.littlestar.domain.lake.*
import com.example.littlestar.domain.model.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.time.*

class LakeRepository(assets: AssetManager, private val prefs: SharedPreferences, private val study: StudyRepository,
                     scope: CoroutineScope, clock: Clock = Clock.system(lakeZone)) {
    val level = MutableStateFlow(prefs.getInt("lake_level", 4))
    val reduce = MutableStateFlow(prefs.getBoolean("lake_reduce", false))
    fun setLevel(value: Int) {
        prefs.edit().putInt("lake_level", value).apply()
        level.value = value
    }
    fun reduceMotion(value: Boolean) {
        prefs.edit().putBoolean("lake_reduce", value).apply()
        reduce.value = value
    }
    private val atlas by lazy { readAtlas(assets) }
    private val dates = flow {
        while (true) {
            emit(LocalDate.now(clock))
            delay(30_000)
        }
    }.distinctUntilChanged()
    val archive = study.state.combine(dates) { state, today ->
        LakeArchive(state, atlas, today, clock.zone)
    }.flowOn(Dispatchers.Default).stateIn(scope, SharingStarted.WhileSubscribed(5_000), null)

    suspend fun title(month: YearMonth, name: String) {
        study.notebook.save(Exercise(0, EntryType.LAKE, name.trim(), id = "name-$month"))
    }

    suspend fun goal(period: String, from: LocalDate, target: Int) {
        study.notebook.save(Exercise(0, EntryType.LAKE, period, id = "goal-$period-$from",
            goal = target, at = from.atStartOfDay(lakeZone).toInstant().toEpochMilli(), task = "goal"))
    }
}
