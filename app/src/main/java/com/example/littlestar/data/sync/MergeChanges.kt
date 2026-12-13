package com.example.littlestar.data.sync

import androidx.room.withTransaction
import com.example.littlestar.data.local.PianoFlowDatabase
import com.example.littlestar.data.local.entity.*
import com.example.littlestar.domain.model.*
import org.json.JSONObject
import java.util.UUID

internal fun JSONObject.valuesMap(): Map<String, Any?> = keys().asSequence().associateWith { key ->
    if (isNull(key)) null else get(key)
}
internal fun CloudRow.json() = JSONObject(payload)
internal fun newKey() = UUID.randomUUID().toString()
internal fun now() = System.currentTimeMillis()

internal fun Plan.fields() = mapOf(
    "course" to course.name, "number" to number, "stage" to stage.name, "position" to position,
    "inRoutine" to inRoutine,
    "minutes" to minutes, "targetBpm" to targetBpm, "bpm" to bpm, "section" to section,
    "hand" to hand, "repetitions" to repetitions, "memorized" to memorized, "feedback" to feedback,
    "assignment" to assignment, "startedAt" to startedAt, "archived" to archived, "trashedAt" to trashedAt,
)
internal fun PracticeGoal.fields() = mapOf("type" to type.name, "minutes" to minutes, "quietRecording" to quietRecording)
internal fun SheetMusicEntity.fields() = mapOf(
    "title" to title, "composer" to composer, "lessonNote" to lessonNote, "directoryId" to directoryId,
)
private fun Map<String, Any?>.int(k: String) = (get(k) as? Number)?.toInt()
private fun Map<String, Any?>.long(k: String) = (get(k) as? Number)?.toLong()
private fun Map<String, Any?>.plan(rev: Long) = Plan(
    Course.valueOf(getValue("course").toString()), int("number"), Stage.valueOf(getValue("stage").toString()),
    int("position") ?: 0, int("minutes") ?: 0, int("targetBpm"), int("bpm"),
    this["section"] as? String ?: "", this["hand"] as? String ?: "양손", int("repetitions") ?: 0,
    this["memorized"] == true, this["feedback"] as? String ?: "", this["assignment"] as? String ?: "",
    long("startedAt"), this["archived"] == true, long("trashedAt"), rev,
    inRoutine = this["inRoutine"] as? Boolean ?: Stage.valueOf(getValue("stage").toString()).active,
)
private fun Map<String, Any?>.goal(rev: Long) =
    PracticeGoal(GoalType.valueOf(getValue("type").toString()), int("minutes") ?: 60, this["quietRecording"] != false, rev)

internal fun SheetMusicEntity.applyFields(f: Map<String, Any?>) = copy(
    title = f["title"] as String, composer = f["composer"] as? String, lessonNote = f["lessonNote"] as? String,
    directoryId = f.long("directoryId") ?: directoryId, updatedAt = now(),
)

internal suspend fun PianoFlowDatabase.queue(song: Long, label: String) {
    syncDao().save(CloudRow("pending", song.toString(), song, now(), JSONObject().put("label", label).toString()))
}

/** 마지막으로 양쪽에서 확인한 값과 비교한다. 충돌난 필드만 두 후보를 보관한다. */
internal class MergeChanges(private val db: PianoFlowDatabase) {
    private val links = db.syncDao()
    private val study = db.studyDao()
    suspend fun baseline(kind: String, id: Long, fields: Map<String, Any?>) {
        links.save(CloudRow("base", "$kind/$id", id, now(), JSONObject(fields).toString()))
    }

    suspend fun combine(
        kind: String, id: Long, local: Map<String, Any?>?, remote: Map<String, Any?>, dirty: Boolean,
    ): Map<String, Any?> {
        val before = links.row("base", "$kind/$id")?.json()?.valuesMap()
        baseline(kind, id, remote)
        if (local == null || !dirty) return remote
        val result = remote.toMutableMap()
        for ((key, mine) in local) {
            val other = remote[key]
            if (mine?.toString() == other?.toString() && (mine == null) == (other == null)) continue
            if (before != null && before[key]?.toString() == mine?.toString()) continue
            // 시작일은 두 기기에서 연습을 시작한 시각 중 이른 쪽을 사용한다.
            if (key == "startedAt" && mine is Number && other is Number) {
                result[key] = minOf(mine.toLong(), other.toLong())
                continue
            }
            result[key] = mine
            if (before == null || before[key]?.toString() != other?.toString()) {
                val data = JSONObject(mapOf("scope" to kind, "field" to key, "mine" to mine, "other" to other))
                // 폴더의 로컬 번호는 상대방에게 보내지 않는다.
                links.save(CloudRow("conflicts", newKey(), id, now(), data.toString(), key != "directoryId"))
            }
        }
        return result
    }

    suspend fun receive(kind: String, id: Long, record: RemoteRecord): Int = db.withTransaction {
        val isPlan = kind == "plans"
        val key = if (isPlan) "plan.$id" else "goal"
        val rev = record.fields.long("revision") ?: record.updatedAt
        val plan = if (isPlan) study.plan(id)?.plan else null
        val goal = if (!isPlan) study.currentGoal()?.goal else null
        val remote = if (isPlan) record.fields.plan(rev).fields() else record.fields.goal(rev).fields()
        val local = plan?.fields() ?: goal?.fields()
        val at = plan?.updatedAt ?: goal?.updatedAt
        val prior = links.getState(key)
        val merged = combine(kind, id, local, remote, at != null && at != prior)
        val unsent = merged.any { (k, v) -> v?.toString() != remote[k]?.toString() }
        val stamp = if (unsent) maxOf(now(), rev + 1, (at ?: 0) + 1) else rev
        links.setState(SyncStateEntity(key, rev))
        if (isPlan) {
            val next = merged.plan(stamp)
            if (next == plan) return@withTransaction 0
            study.put(PlanRow(id, next))
        } else {
            val next = merged.goal(stamp)
            if (next == goal) return@withTransaction 0
            study.putGoal(GoalRow(goal = next))
        }
        if (local != null && local.all { (k, v) -> v?.toString() == merged[k]?.toString() }) 0 else 1
    }

    suspend fun choose(row: CloudRow, other: Boolean) = db.withTransaction {
        check(links.row(row.kind, row.id) == row) { "변경 내역을 다시 확인해 주세요." }
        val data = row.json()
        val field = data.getString("field")
        val value = data.valuesMap()[if (other) "other" else "mine"]
        val id = row.song
        when (data.getString("scope")) {
            "plans" -> {
                val old = requireNotNull(study.plan(id)).plan
                study.put(PlanRow(id, (old.fields() + (field to value)).plan(maxOf(now(), old.updatedAt + 1))))
            }
            "goals" -> {
                val old = requireNotNull(study.currentGoal()).goal
                study.putGoal(GoalRow(goal = (old.fields() + (field to value)).goal(maxOf(now(), old.updatedAt + 1))))
            }
            "sheets" -> {
                val old = requireNotNull(db.sheetMusicDao().getById(id))
                db.sheetMusicDao().update(old.applyFields(old.fields() + (field to value)))
            }
            else -> error("지원하지 않는 변경 내역입니다.")
        }
        if (field == "directoryId") links.drop(row.kind, row.id)
        else links.save(row.copy(dirty = true, at = now(), payload = data.put("removed", true).toString()))
        db.queue(id, "선택한 변경 사항")
    }
}
