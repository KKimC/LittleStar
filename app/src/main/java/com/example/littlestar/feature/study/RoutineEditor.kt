package com.example.littlestar.feature.study

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.RemoveCircleOutline
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.littlestar.core.util.formatDuration
import com.example.littlestar.core.util.naturalCompare
import com.example.littlestar.domain.model.*

@Composable
internal fun StartRoutineDialog(state: StudyState, dismiss: () -> Unit, start: (Boolean) -> Unit) {
    val next = state.remaining.firstOrNull()
    AlertDialog(onDismissRequest = dismiss, title = { Text("어디서 시작할까요?") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (next != null) {
                val left = next.plan.minutes * 60L - (state.roundSeconds[next.id] ?: 0)
                Text(next.title, style = MaterialTheme.typography.titleMedium)
                Caption((if (left > 0) "남은 시간 ${formatDuration(left)}" else "자유 연습") +
                    " · 남은 곡 ${state.remaining.size}곡")
                Button({ start(false) }, Modifier.fillMaxWidth()) { Text("이어서 연습") }
            }
            OutlinedButton({ start(true) }, Modifier.fillMaxWidth()) { Text("처음부터 연습") }
            Caption("처음부터 시작하면 첫 곡부터 목표 시간을 새로 채워요. 오늘의 기록은 그대로 남아요.")
        }
    }, confirmButton = { TextButton(dismiss) { Text("취소") } })
}

@Composable
internal fun RoutineError(vm: StudyViewModel) {
    val message by vm.routineError.collectAsState()
    val close = vm::clearRoutineError
    message?.let {
        AlertDialog(onDismissRequest = close, text = { Text(it) },
            confirmButton = { TextButton(close) { Text("확인") } })
    }
}

private fun StudyState.rotationNotice(song: StudySong?): String? =
    if (routine?.done == true && song?.plan?.course == Course.HANON && song.plan.number in hanon)
        "이 자리를 바꾸면 하농 순환이 해제돼요." else null

@Composable
internal fun RoutineActions(
    song: StudySong, index: Int, state: StudyState, vm: StudyViewModel, folders: List<SheetDirectory>,
) {
    var editing by rememberSaveable { mutableStateOf(false) }
    var remove by rememberSaveable { mutableStateOf(false) }
    val busy by vm.routineBusy.collectAsState()
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        OutlinedButton({ editing = true }, enabled = !busy, modifier = Modifier.semantics {
            contentDescription = "${song.title} 곡 교체 및 시간 변경"
        }) { Text("곡 교체 · 시간 변경") }
        Spacer(Modifier.weight(1f))
        IconButton({ remove = true }, enabled = !busy) {
            Icon(Icons.Default.RemoveCircleOutline, "${song.title} 목록에서 빼기")
        }
    }
    if (editing) RoutineEditor(state, vm, song, folders) { editing = false }
    if (remove) AlertDialog(onDismissRequest = { remove = false },
        title = { Text("${index + 1}번째 곡을 뺄까요?") },
        text = { Text("${song.title}의 악보와 연습 기록은 남아요." + state.rotationNotice(song)?.let { "\n$it" }.orEmpty()) },
        confirmButton = { TextButton({ remove = false; vm.editRoutine(song.id, null) }) { Text("목록에서 빼기") } },
        dismissButton = { TextButton({ remove = false }) { Text("취소") } })
}

@Composable
internal fun RoutineEditor(
    state: StudyState, vm: StudyViewModel, original: StudySong?, folders: List<SheetDirectory>, dismiss: () -> Unit,
) {
    var selected by rememberSaveable { mutableStateOf(original?.id) }
    var query by rememberSaveable { mutableStateOf("") }
    var minutes by rememberSaveable { mutableStateOf((original?.plan?.minutes ?: 10).toString()) }
    val choice = state.byId[selected]
    val options = state.songs.filter {
        it.plan.visible && it.id !in state.currentIds && it.title.contains(query.trim(), true)
    }.sortedWith { a, b -> naturalCompare(a.title, b.title) }
    val swapping = original != null && selected != original.id
    val valid = choice != null && choice.plan.visible &&
        (selected == original?.id || selected !in state.currentIds) && minutes.toIntOrNull() in 0..999
    AlertDialog(onDismissRequest = dismiss,
        title = { Text(if (original == null) "연습곡 추가" else "곡 교체 · 시간 변경") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (swapping) Caption("${original?.title} →")
                Text(choice?.title ?: "연습할 곡을 선택하세요", style = MaterialTheme.typography.titleMedium)
                NumberBox("목표 시간 (분) · 0은 자유 연습", minutes, Modifier.fillMaxWidth()) { minutes = it }
                if (swapping) state.rotationNotice(original)?.let { Caption(it) }
                OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text(if (original == null) "곡 이름 검색" else "교체할 곡 검색") })
                LazyColumn(Modifier.heightIn(max = 240.dp)) {
                    if (options.isEmpty()) item { Caption("추가할 곡이 없습니다.") }
                    items(options, key = { it.id }) { song ->
                        Column(Modifier.fillMaxWidth().clickable { selected = song.id }.padding(vertical = 8.dp)) {
                            Text(song.title, style = MaterialTheme.typography.bodyLarge,
                                color = if (selected == song.id) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurface)
                            Caption(listOfNotNull(folders.find { it.id == song.sheet.directoryId }?.name,
                                song.plan.stage.label, if (song.pages == 0) "종이 악보" else "${song.pages}쪽").joinToString(" · "))
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton({
            vm.editRoutine(original?.id, selected, minutes.toInt())
            dismiss()
        }, enabled = valid) { Text(if (swapping) "교체하기" else "저장") } },
        dismissButton = { TextButton(dismiss) { Text("취소") } })
}
