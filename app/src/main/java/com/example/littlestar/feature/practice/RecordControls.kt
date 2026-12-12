package com.example.littlestar.feature.practice

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.littlestar.feature.study.*

@Composable
internal fun RecordControls(clock: PracticeClock) {
    val result by clock.record.collectAsState()
    val paused by clock.paused.collectAsState()
    var details by rememberSaveable { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        verticalAlignment = Alignment.CenterVertically) {
        TextButton(clock::toggleRest) { Text(if (paused) "연습 재개" else "휴식") }
        TextButton({ clock.record.value = result.copy(success = result.success + 1) }) { Text("성공 ${result.success} +") }
        TextButton({ clock.record.value = result.copy(failed = result.failed + 1) }) { Text("실패 ${result.failed} +") }
        TextButton({ details = true }) { Text("실제 기록") }
        clock.task?.let { Caption("${it.title} · ${it.hand}") }
    }
    if (!details) return
    var tempo by rememberSaveable { mutableStateOf(result.bpm?.toString().orEmpty()) }
    val valid = tempo.isBlank() || tempo.toIntOrNull() in 30..240
    AlertDialog(onDismissRequest = { details = false }, title = { Text("이번 연습") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                clock.task?.let { Text("${it.title} · ${it.hand} · 목표 ${it.goal}회") }
                Caption("반복 횟수는 성공과 실패를 더해요. 입력하지 않으면 빈칸으로 남아요.")
                TextButton({ clock.record.value = result.copy(success = (result.success - 1).coerceAtLeast(0)) }) {
                    Text("성공 ${result.success}회  −1")
                }
                TextButton({ clock.record.value = result.copy(failed = (result.failed - 1).coerceAtLeast(0)) }) {
                    Text("실패 ${result.failed}회  −1")
                }
                OutlinedTextField(tempo, { tempo = it.filter(Char::isDigit).take(3) },
                    label = { Text("실제 BPM · 30~240") }, isError = !valid, singleLine = true)
                Choices(listOf("", "쉬움", "보통", "어려움"), result.difficulty, { it.ifEmpty { "미정" } }) {
                    clock.record.value = result.copy(difficulty = it)
                }
                Caption("BPM을 비우면 사용한 메트로놈 값이 기록돼요. 휴식은 연습 시간에서 빼요.")
            }
        }, confirmButton = { TextButton({
            clock.record.value = result.copy(bpm = tempo.toIntOrNull())
            details = false
        }, enabled = valid) { Text("확인") } })
}
