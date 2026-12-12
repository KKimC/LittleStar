package com.example.littlestar.feature.study

import androidx.core.content.edit
import android.content.SharedPreferences
import com.example.littlestar.domain.model.*
import java.time.LocalDate
import org.json.JSONArray
import org.json.JSONObject

/** 작성 중인 내용은 이 기기의 계정별 보관함에만 남는다. 저장한 레슨만 동기화한다. */
internal class LessonDraftStore(private val prefs: SharedPreferences) {
    fun write(draft: LessonDraft?) {
        val value = draft?.let { d ->
            val lines = JSONArray()
            for (item in d.lines) lines.put(JSONObject().put("id", item.sheetId).put("title", item.title)
                .put("stage", item.stage.name).put("feedback", item.feedback).put("assignment", item.assignment))
            JSONObject().put("started", d.started).put("date", d.day.toEpochDay()).put("next", d.next?.toEpochDay())
                .put("note", d.note).put("lines", lines).toString()
        }
        prefs.edit { putString("lesson_draft", value) }
    }

    fun read(): LessonDraft? = runCatching {
        val json = JSONObject(prefs.getString("lesson_draft", null) ?: return null)
        val lines = json.getJSONArray("lines")
        LessonDraft(json.getLong("started"), LocalDate.ofEpochDay(json.getLong("date")),
            if (json.has("next")) LocalDate.ofEpochDay(json.getLong("next")) else null,
            json.getString("note"), List(lines.length()) { index ->
                val line = lines.getJSONObject(index)
                LessonItem(line.getLong("id"), line.getString("title"), Stage.valueOf(line.getString("stage")),
                    line.getString("feedback"), line.getString("assignment"))
            })
    }.getOrNull()
}
