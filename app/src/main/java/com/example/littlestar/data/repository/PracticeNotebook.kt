package com.example.littlestar.data.repository

import androidx.room.withTransaction
import com.example.littlestar.data.local.PianoFlowDatabase
import com.example.littlestar.data.local.entity.CloudRow
import com.example.littlestar.data.sync.*
import com.example.littlestar.domain.model.*
import kotlinx.coroutines.flow.*
import org.json.JSONObject

/** 하나의 과제와 한 번의 연습 결과를 별개로 저장해서 목표를 바꿔도 기록을 보존한다. */
class PracticeNotebook(private val db: PianoFlowDatabase, private val changed: () -> Unit) {
    private val dao = db.syncDao()
    val selection = MutableStateFlow<Map<Long, Exercise>>(emptyMap())
    fun select(song: Long, task: Exercise?) {
        require(task == null || task.song == song && task.type == EntryType.TASK)
        selection.update { if (task == null) it - song else it + (song to task) }
    }

    val entries = dao.observeExercises().map { rows -> rows.mapNotNull(::decode) }.distinctUntilChanged()
    internal suspend fun globalEntries() = dao.exercises(0).mapNotNull(::decode)

    private fun decode(row: CloudRow): Exercise? {
        val data = row.json()
        if (data.optBoolean("removed")) return null
        val type = EntryType.entries.find { it.name == data.optString("type") } ?: return null
        return Exercise(row.song, type, data.optString("title"), row.id, data.optInt("page", 1),
            data.optString("hand", "양손"), data.optInt("target").takeIf { it > 0 }, data.optInt("goal"),
            data.optBoolean("done"), data.optString("task").ifBlank { null }, data.optLong("date", row.at),
            data.optInt("seconds"), data.optInt("actual").takeIf { it > 0 },
            Outcome(data.optInt("success"), data.optInt("failed"), data.optString("difficulty"), data.optInt("rest")))
    }

    internal suspend fun write(e: Exercise, remove: Boolean = false) {
        val info = JSONObject().put("type", e.type.name).put("title", e.title).put("page", e.page)
            .put("hand", e.hand).put("target", e.targetBpm).put("goal", e.goal).put("done", e.done)
            .put("date", e.at).put("task", e.task).put("seconds", e.seconds).put("actual", e.actual)
            .put("success", e.outcome.success).put("failed", e.outcome.failed).put("difficulty", e.outcome.difficulty)
            .put("rest", e.outcome.restSeconds).put("removed", remove)
        dao.save(CloudRow("exercises", e.id, e.song, now(), info.toString(), true))
    }

    suspend fun save(e: Exercise, remove: Boolean = false) {
        db.withTransaction {
            if (e.song != 0L && db.sheetMusicDao().getById(e.song) == null) return@withTransaction
            write(e, remove)
            db.queue(e.song, "구간 과제와 연습 노트")
        }
        if (selection.value[e.song]?.id == e.id) select(e.song, e.takeUnless { remove || e.done })
        changed()
    }
}
