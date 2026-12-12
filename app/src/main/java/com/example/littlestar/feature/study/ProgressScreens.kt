package com.example.littlestar.feature.study

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.littlestar.core.design.components.*
import com.example.littlestar.core.util.*
import com.example.littlestar.data.audio.AudioPlayer
import com.example.littlestar.di.LocalAppContainer
import com.example.littlestar.domain.model.*
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.temporal.TemporalAdjusters

@Composable
fun StatisticsScreen(state: StudyState) {
    val nav = LocalStudyNav.current
    var period by rememberSaveable { mutableStateOf("지난 레슨 이후") }
    val monday = state.today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    val rows = when (period) {
        "오늘" -> state.practicedToday
        "이번 주" -> state.sessions.filter { it.startedAt.localDay() >= monday }
        "지난 레슨 이후" -> state.sinceLesson
        else -> state.sessions
    }
    val perSong = rows.groupBy { it.sheetMusicId }
    val books by studyViewModel().directories.collectAsState()
    val grouped = rows.groupBy { state.byId[it.sheetMusicId]?.sheet?.directoryId }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            Choices(listOf("지난 레슨 이후", "오늘", "이번 주", "전체"), period, { it }) { period = it }
            if (period == "지난 레슨 이후") Caption(state.lessons.firstOrNull()?.let {
                "${formatDate(it.date)} ${formatTime(it.date)}부터" } ?: "첫 레슨 전 · 전체 기록")
        }
        item {
            PianoCard {
                SectionTitle("${rows.days()}일 · ${perSong.size}곡 · ${formatPracticeTime(rows.seconds())}")
                grouped.entries.sortedByDescending { it.value.seconds() }.forEach { (folder, records) ->
                    Text("${books.find { it.id == folder }?.name ?: "기타"}   ${formatPracticeTime(records.seconds())}",
                        Modifier.padding(top = 14.dp))
                    LinearProgressIndicator(progress = { records.seconds().toFloat() / rows.seconds().coerceAtLeast(1) },
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
                }
                if (rows.isEmpty()) Caption("이 기간에 마친 연습이 없습니다.")
            }
        }
        item {
            PianoCard {
                SectionTitle("교재 진도")
                books.forEach { dir ->
                    val songs = state.songs.filter { it.sheet.directoryId == dir.id && it.plan.trashedAt == null && !it.sheet.legacyCzerny() }
                    if (songs.isNotEmpty()) {
                        val done = songs.count { it.plan.stage in listOf(Stage.PASS, Stage.KEEP) }
                        val active = songs.count { it.plan.active }
                        Text("${dir.name}  ·  $done / ${songs.size}곡 통과", Modifier.padding(top = 10.dp))
                        Caption("연습 중 ${active}곡")
                    }
                }
            }
        }
        item { Growth(state, rows) }
        items(perSong.entries.sortedByDescending { it.value.seconds() }, key = { it.key }) { (id, records) ->
            val song = state.byId[id]
            PianoCard(Modifier.clickable(enabled = song?.plan?.trashedAt == null && song != null) { nav.open(id) }) {
                SectionTitle(song?.title ?: "이전 곡")
                Caption("${records.days()}일 · ${records.size}회 · ${formatPracticeTime(records.seconds())}")
                records.groupBy { it.section to it.hand }.forEach { (area, logs) ->
                    if (logs.count { it.bpm != null } >= 2) Caption(
                        "${area.first ?: "전체"} · ${area.second.orEmpty()}  ${logs.tempoChange()}")
                }
                val bpms = records.filter { it.bpm != null }.take(10).reversed()
                if (bpms.isNotEmpty()) {
                    Text("최근 연습 BPM", Modifier.padding(top = 10.dp))
                    bpms.forEach { row ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Caption(formatDate(row.startedAt).drop(5), Modifier.width(55.dp))
                            LinearProgressIndicator(progress = { (row.bpm ?: 0) / 240f }, modifier = Modifier.weight(1f))
                            Text("  ${row.bpm}")
                        }
                    }
                }
                records.take(3).forEach { row ->
                    Caption(listOfNotNull(formatDate(row.startedAt), row.section, row.hand,
                        row.repetitions?.let { "${it}회" }, row.dailyMemo).joinToString(" · "))
                }
            }
        }
    }
}

@Composable
fun RecordingsScreen(state: StudyState) {
    val app = LocalAppContainer.current
    val nav = LocalStudyNav.current
    var query by rememberSaveable { mutableStateOf("") }
    var starred by rememberSaveable { mutableStateOf(false) }
    var a by rememberSaveable { mutableStateOf<Long?>(null) }
    var b by rememberSaveable { mutableStateOf<Long?>(null) }
    var playing by remember { mutableStateOf<Long?>(null) }
    var error by remember { mutableStateOf(false) }
    val player = remember { AudioPlayer() }
    DisposableEffect(player) { onDispose { player.stop() } }
    fun play(record: Recording) {
        val stop = playing == record.id
        player.stop()
        playing = null
        error = false
        if (!stop) try {
            app.metronomeController.stop()
            player.play(app.recordingFileStorage.toFile(record.fileName)) { playing = null }
            playing = record.id
        } catch (_: Exception) {
            player.stop()
            error = true
        }
    }
    val all = state.recordings.filter { state.byId[it.sheetMusicId]?.plan?.trashedAt == null }
    val filtered = all.filter { record ->
        (!starred || record.isRepresentative) && state.byId[record.sheetMusicId]?.title?.contains(query, true) == true
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(query, { query = it }, Modifier.weight(1f), label = { Text("곡 이름 검색") }, singleLine = true)
            FilterChip(starred, { starred = !starred }, { Text("대표 녹음") })
        }
        Caption("연습 녹음 두 개를 A와 B에 지정한 뒤 번갈아 들어 보세요.", Modifier.padding(vertical = 10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("A" to a, "B" to b).forEach { (label, id) ->
                val record = all.find { it.id == id }
                val sameDay = a != null && b != null && all.find { it.id == a }?.createdAt?.localDay() ==
                    all.find { it.id == b }?.createdAt?.localDay()
                Button({ record?.let(::play) }, Modifier.weight(1f), enabled = record != null) {
                    Text(if (record == null) "$label 선택" else "$label  ${if (sameDay) formatTime(record.createdAt) else formatDate(record.createdAt).drop(5)}  " +
                        if (playing == id) "정지" else "재생")
                }
            }
        }
        if (error) Text("녹음을 열지 못했어요. 동기화 상태를 확인하세요.", color = MaterialTheme.colorScheme.error)
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (filtered.isEmpty()) item { Text("해당하는 연습 녹음이 없습니다.") }
            items(filtered, key = { it.id }) { rec ->
                PianoCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SectionTitle(state.byId[rec.sheetMusicId]?.title.orEmpty(),
                            Modifier.weight(1f).clickable { nav.open(rec.sheetMusicId) })
                        TextButton({
                            app.appScope.launch {
                                if (rec.isRepresentative) app.recordingRepository.clearRepresentativeRecording(rec.sheetMusicId)
                                else app.recordingRepository.setRepresentativeRecording(rec.sheetMusicId, rec.id)
                            }
                        }) { Text(if (rec.isRepresentative) "★ 대표" else "☆ 대표 지정") }
                    }
                    Caption("${formatDate(rec.createdAt)}  ${formatTime(rec.createdAt)}  ·  ${formatDuration(rec.durationSeconds.toLong())}")
                    val session = state.perSong[rec.sheetMusicId]?.firstOrNull {
                        rec.createdAt in it.startedAt..(it.endedAt ?: it.startedAt)
                    }
                    if (session != null) Caption(listOfNotNull(session.section, session.bpm?.let { "$it BPM" },
                        session.hand, session.dailyMemo).joinToString(" · "))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton({ play(rec) }) { Text(if (playing == rec.id) "정지" else "재생") }
                        FilterChip(rec.id == a, { a = if (a == rec.id) null else rec.id; if (b == rec.id) b = null }, { Text("A") })
                        FilterChip(rec.id == b, { b = if (b == rec.id) null else rec.id; if (a == rec.id) a = null }, { Text("B") })
                    }
                }
            }
        }
    }
}
