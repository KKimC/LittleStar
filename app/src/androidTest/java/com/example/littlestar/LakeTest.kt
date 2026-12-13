package com.example.littlestar

import androidx.test.platform.app.InstrumentationRegistry
import com.example.littlestar.data.storage.readAtlas
import com.example.littlestar.data.local.MIGRATION_13_14
import com.example.littlestar.domain.lake.*
import com.example.littlestar.domain.model.*
import java.time.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class LakeTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val atlas = readAtlas(inst.targetContext.assets)
    private fun resource(file: String) = inst.context.assets.open("lake/$file").bufferedReader().use { it.readText() }
    private val cases = JSONObject(resource("cases.json"))
    private val month = YearMonth.parse(cases.getString("month"))
    private val base = month.atDay(1).atStartOfDay(lakeZone).toInstant().toEpochMilli()
    private fun row(id: Long, start: Long, ms: Long, song: Long = 1) = PracticeSession(
        id, song, start, 0, start + ms, (ms / 1000).toInt(), null, PracticeSessionStatus.COMPLETED,
        lakeTrace = "session-$id|0:$ms")

    @Test fun traceAndDays() {
        val spans = cases.getJSONArray("spans")
        repeat(spans.length()) { i ->
            val c = spans.getJSONObject(i)
            val intervals = c.getJSONArray("intervals")
            val result = lakeDays(List(intervals.length()) { j ->
                val pair = intervals.getJSONArray(j)
                row(j.toLong(), base + pair.getLong(0), pair.getLong(1) - pair.getLong(0))
            })
            assertEquals(c.getString("id"), c.getJSONArray("ms").length(), result.size)
            result.forEachIndexed { j, day ->
                assertEquals(c.getJSONArray("ms").getLong(j), day.net)
                assertEquals(c.getJSONArray("stars").getInt(j) == 1, day.star)
            }
        }
        val trace = ActiveTrace()
        trace.pause(40_000)
        trace.resume(120_000)
        val active = row(1, base, 140_000).copy(lakeTrace = trace.snapshot(140_000))
        assertEquals(60_000L, lakeDays(listOf(active, active)).single().net)
        val a = row(3, base, 600_000, 1)
        val b = row(2, base + 300_000, 600_000, 2)
        val day = lakeDays(listOf(b, a)).single()
        assertEquals(mapOf(1L to 600_000L, 2L to 300_000L), day.songs)
        assertTrue(day.overlap)
        assertEquals(600_000L, lakeDays(listOf(b)).single().net)
        val dst = ZoneId.of("America/New_York")
        val start = LocalDate.of(2027, 3, 14).atStartOfDay(dst).toInstant().toEpochMilli()
        assertEquals(listOf(82_800_000L, 3_600_000L), lakeDays(listOf(row(1, start, 86_400_000)), dst).map { it.net })
    }

    @Test fun atlasCases() {
        val monthly = cases.getJSONArray("monthly")
        val full = lakeDays(List(31) { row(it.toLong(), base + it * 86_400_000L, 60_000) })
        repeat(monthly.length()) {
            val c = monthly.getJSONObject(it)
            val sky = atlas.project(month, full.take(c.getInt("n")))
            assertEquals(c.getInt("edges"), sky.edges.size)
            assertEquals(c.getBoolean("complete"), sky.complete)
        }
        val three = full.filter { it.date.dayOfMonth in listOf(3, 12, 27) }
        val after = atlas.project(month, three.filterNot { it.date.dayOfMonth == 12 })
        assertEquals(listOf(3, 27), after.dates.map { it.dayOfMonth })
        assertEquals(Point(54f, 68f), after.positions[1])
        assertEquals(Point(120.5f, 139.5f), after.positions.first().fit(640f, 360f))
        assertEquals(after.dates, after.hits(40f, 80f, 320f, 240f, 24f))
        assertEquals(atlas.project(month, three), atlas.project(month, three.reversed()))
        var checks = 0
        repeat(60) { i ->
            val m = YearMonth.of(2027, 1).plusMonths(i.toLong())
            for (n in 0..m.lengthOfMonth()) {
                val sky = atlas.project(m, List(n) { full[it].copy(date = m.atDay(it + 1)) })
                assertEquals(n, sky.positions.size)
                assertEquals(n >= 12, sky.complete)
                assertTrue(sky.edges.all { it.first < n && it.second < n })
                checks++
            }
        }
        assertEquals(1886, checks)
    }

    @Test fun fiveYears() {
        fun csv(file: String) = resource(file).trim().lines().drop(1).map { it.split(',') }
        val from = LocalDate.of(2027, 1, 1)
        val songs = (1L..3L).map { id ->
            val sheet = SheetMusic(id, "곡 $id", if (id == 1L) "하농" else null, 0,
                if (id == 2L) 10 else null, null, 0, 0)
            StudySong(sheet, 1, sheet.defaultPlan())
        }
        for ((scenario, months) in csv("months.csv").groupBy { it.first() }) {
            val sessions = buildList {
                repeat(1826) { index ->
                    val d = from.plusDays(index.toLong())
                    val at = d.atStartOfDay(lakeZone).toInstant().toEpochMilli()
                    val weekday = d.dayOfWeek.value in listOf(1, 3, 5)
                    when (scenario) {
                        "매일 5분" -> add(row(at, at, 300_000, 2))
                        "체르니 장기 반복" -> if (!weekday) add(row(at, at, 1_200_000, 2))
                        else -> {
                            if (scenario.startsWith("월") && !weekday) return@repeat
                            if (scenario.startsWith("4월") && d.year == 2027 && d.monthValue == 4) return@repeat
                            repeat(3) { add(row(at + it, at + it * 600_000, 600_000, it + 1L)) }
                        }
                    }
                }
            }
            val archive = LakeArchive(StudyState(songs, sessions), atlas, from.plusDays(1825))
            for (m in months) {
                val sky = archive.sky(YearMonth.parse(m[1]))
                assertEquals(m.toString(), m[2].toInt(), sky.count)
                assertEquals(m[5] == "1", sky.complete)
            }
            val expected = csv("unlocks.csv").filter { it.first() == scenario }.flatMap { r ->
                r[2].split('+').map { it to LocalDate.parse(r[1]) }
            }.toMap()
            assertEquals(scenario, expected, archive.badges.associate { it.id to it.date })
            for (r in csv("simulation.csv").filter { it.first() == scenario }) {
                val date = LocalDate.parse(r[2])
                assertEquals(r[3].toInt(), archive.stars.count { it <= date })
                assertEquals(r[4].toLong(), archive.days.filter { it.date <= date }.sumOf { it.net } / 60_000)
                assertEquals(r[6].toInt(), archive.months.values.count { it.complete && it.dates[11] <= date })
                assertEquals(r[8].toInt(), archive.badges.count { it.date <= date })
            }
        }
    }

    @Test fun milestonesAndPrivacy() {
        val items = (1L..31L).map { id ->
            val sheet = SheetMusic(id, "테스트 곡명 $id", null, 0, id.toInt(), null, 0, 0)
            StudySong(sheet, 1, sheet.defaultPlan())
        }
        val lines = items.map { LessonItem(it.id, it.title, Stage.PASS, "레슨 피드백", "") }
        val lesson = Lesson("first", base + 30_000, null, "", lines)
        val stage = items.take(10).map { Exercise(it.id, EntryType.LAKE, "KEEP", task = "stage", at = base + 90_000) }
        val review = Exercise(1, EntryType.LAKE, "REVIEW", task = "stage", at = base + 120_000)
        val state = StudyState(songs = items, lessons = listOf(lesson, lesson.copy(id = "again", date = base + 60_000)),
            exercises = stage + review, recordings = listOf(
                Recording(1, 1, "secret-local-path", 8, base, false),
                Recording(2, 1, "secret-local-path", 5, base + 86_400_000, false)))
        val first = LakeArchive(state, atlas, month.atDay(2))
        assertTrue(first.stars.isEmpty())
        assertEquals(30, first.graduates.size)
        assertEquals(7, first.badges.count { it.id.startsWith("M") })
        val full = LakeArchive(state.copy(sessions = listOf(
            row(1, base, 60_000).copy(section = "세 마디", hand = "왼손", dailyMemo = "개인 메모"),
            row(2, base + 86_400_000, 60_000))), atlas, month.atDay(2))
        assertEquals(8, full.badges.count { it.id.startsWith("M") })
        assertEquals(30_000L, full.beforePass.getValue(1).single().net)
        val report = LakeReport(full, month.atDay(1), month.atDay(2))
        val plain = report.preview(ReportOptions())
        val detailed = report.preview(ReportOptions(true, true, true, true))
        for (term in listOf("테스트 곡명", "세 마디", "왼손", "개인 메모", "레슨 피드백")) {
            assertFalse(plain.contains(term))
            assertTrue(detailed.contains(term))
        }
        assertFalse(detailed.contains("secret-local-path"))
        assertEquals(2, report.stars)
    }

    @Test fun deletionAndReturnKeepTheTitle() {
        val days = List(12) { row(it.toLong(), base + it * 86_400_000L, 60_000) }
        val state = StudyState(sessions = days, exercises = listOf(
            Exercise(0, EntryType.LAKE, "나의 겨울", id = "name-2026-12"),
            Exercise(0, EntryType.LAKE, "", id = "seen-shape-2026-12")))
        val first = LakeArchive(state, atlas, month.atDay(19))
        assertNull(first.welcome)
        val missing = LakeArchive(state.copy(sessions = days.dropLast(1)), atlas, month.atDay(19))
        assertEquals(month.atDay(11), missing.welcome)
        assertFalse(missing.current.complete)
        assertEquals("나의 겨울", missing.current.title)
        val again = LakeArchive(state.copy(sessions = days.reversed()), atlas, month.atDay(19))
        assertEquals(first.current, again.current)
        assertTrue("seen-shape-2026-12" in again.meta)
    }

    @Test fun migrationPreservesOldRows() {
        val db = android.database.sqlite.SQLiteDatabase.create(null)
        db.use {
            db.execSQL("CREATE TABLE practice_session(id INTEGER PRIMARY KEY, dailyMemo TEXT)")
            db.execSQL("INSERT INTO practice_session VALUES (1,'기존 기록')")
            val support = java.lang.reflect.Proxy.newProxyInstance(javaClass.classLoader,
                arrayOf(androidx.sqlite.db.SupportSQLiteDatabase::class.java)) { _, method, args ->
                check(method.name == "execSQL")
                db.execSQL(args!![0] as String)
            } as androidx.sqlite.db.SupportSQLiteDatabase
            MIGRATION_13_14.migrate(support)
            db.rawQuery("SELECT dailyMemo, lakeTrace, memoVersion FROM practice_session", null).use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals("기존 기록", cursor.getString(0))
                assertTrue(cursor.isNull(1) && cursor.isNull(2))
            }
        }
    }
}
