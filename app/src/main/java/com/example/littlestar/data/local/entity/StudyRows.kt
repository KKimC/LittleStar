package com.example.littlestar.data.local.entity

import androidx.room.*
import com.example.littlestar.domain.model.Plan
import com.example.littlestar.domain.model.PracticeGoal
import com.example.littlestar.domain.model.Stage

@Entity(tableName = "practice_plan", foreignKeys = [ForeignKey(
    entity = SheetMusicEntity::class, parentColumns = ["id"], childColumns = ["sheetId"], onDelete = ForeignKey.CASCADE
)])
data class PlanRow(@PrimaryKey val sheetId: Long, @Embedded val plan: Plan)

@Entity(tableName = "practice_goal")
data class GoalRow(@PrimaryKey val id: Int = 1, @Embedded val goal: PracticeGoal)

@Entity(tableName = "lesson")
data class LessonRow(
    @PrimaryKey val id: String, val date: Long, val nextDay: Long?, val note: String, val uploaded: Boolean,
    @ColumnInfo(defaultValue = "''") val week: String = "",
)

// 곡을 영구 삭제해도 레슨 당시 제목과 숙제는 남긴다.
@Entity(tableName = "lesson_item", primaryKeys = ["lessonId", "position"], foreignKeys = [ForeignKey(
    entity = LessonRow::class, parentColumns = ["id"], childColumns = ["lessonId"], onDelete = ForeignKey.CASCADE
)])
data class LessonItemRow(
    val lessonId: String, val position: Int, val sheetId: Long, val title: String,
    val stage: Stage, val feedback: String, val assignment: String,
)

data class LessonWithItems(
    @Embedded val lesson: LessonRow,
    @Relation(parentColumn = "id", entityColumn = "lessonId") val items: List<LessonItemRow>,
)
