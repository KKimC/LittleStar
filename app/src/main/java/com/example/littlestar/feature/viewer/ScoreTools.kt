package com.example.littlestar.feature.viewer

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import com.example.littlestar.data.storage.PageEdit
import com.example.littlestar.data.storage.PageEditor
import com.example.littlestar.di.LocalAppContainer
import com.example.littlestar.domain.model.*
import com.example.littlestar.feature.study.*
import kotlinx.coroutines.*

internal data class Layers(val active: Int = 0, val mask: Int = 7) {
    fun visible(layer: Int) = mask and (1 shl layer) != 0
}

internal val LocalLayers = compositionLocalOf { Layers() }

internal fun turnPage(request: Int, range: IntRange?): Int = when {
    range == null -> request
    request < range.first -> range.last
    request > range.last -> range.first
    else -> request
}

@Composable
internal fun ScoreTools(
    page: SheetPage, number: Int, total: Int, entries: List<Exercise>, layers: Layers,
    changeLayers: (Layers) -> Unit, range: IntRange?, repeat: (IntRange?) -> Unit,
    speed: Int, scroll: (Int) -> Unit, jump: (Int) -> Unit, dismiss: () -> Unit,
) {
    var tab by rememberSaveable { mutableStateOf("책갈피") }
    val vm = studyViewModel()
    val id = page.sheetMusicId
    AlertDialog(onDismissRequest = dismiss, title = { Text("악보 도구 · ${number}쪽") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Choices(listOf("책갈피", "넘김", "필기층", "쪽 편집"), tab, { it }) { tab = it }
            when (tab) {
                "책갈피" -> {
                    var title by rememberSaveable { mutableStateOf("") }
                    OutlinedTextField(title, { title = it.take(100) }, singleLine = true, label = { Text("마디 또는 이름") })
                    Button({
                        vm.saveEntry(Exercise(id, EntryType.BOOKMARK, title.trim(), page = number))
                        title = ""
                    }, enabled = title.isNotBlank()) { Text("현재 쪽 저장") }
                    for (entry in entries.filter { it.song == id && it.type in listOf(EntryType.BOOKMARK, EntryType.TASK) }) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TextButton({ jump(entry.page) }, Modifier.weight(1f), enabled = entry.page in 1..total) {
                                Text("${entry.page}쪽 · ${entry.title}")
                            }
                            if (entry.type == EntryType.BOOKMARK) TextButton({ vm.saveEntry(entry, true) }) { Text("삭제") }
                            else Caption("구간 과제")
                        }
                    }
                }
                "넘김" -> {
                    var first by rememberSaveable { mutableStateOf((range?.first ?: number).toString()) }
                    var last by rememberSaveable { mutableStateOf((range?.last ?: total).toString()) }
                    Caption("쪽 범위 반복 · 한 쪽씩 또는 세로 연속으로 사용해요.")
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        NumberBox("첫 쪽", first, Modifier.weight(1f)) { first = it }
                        NumberBox("끝 쪽", last, Modifier.weight(1f)) { last = it }
                    }
                    val start = first.toIntOrNull() ?: 0
                    val end = last.toIntOrNull() ?: 0
                    Row {
                        TextButton({ repeat(start..end) }, enabled = start in 1..total && end in start..total) { Text("반복 시작") }
                        if (range != null) TextButton({ repeat(null) }) { Text("반복 해제") }
                    }
                    var value by rememberSaveable { mutableFloatStateOf(if (speed > 0) speed.toFloat() else 35f) }
                    Text("자동 스크롤 · 초당 ${value.toInt()} dp")
                    Slider(value, { value = it }, valueRange = 5f..150f)
                    Row {
                        Button({ scroll(value.toInt()) }) { Text(if (speed > 0) "속도 변경" else "자동 스크롤 시작") }
                        if (speed > 0) TextButton({ scroll(0) }) { Text("정지") }
                    }
                    Caption("블루투스 페달은 Page Up/Down 또는 방향키를 전송하는 모드로 연결하세요.")
                }
                "필기층" -> {
                    Caption("표시할 필기층을 선택하세요. 쓰기, 실행 취소, 지우기는 선택한 한 층에만 적용돼요.")
                    listOf("내 필기", "선생님", "운지").forEachIndexed { index, label ->
                        val bit = 1 shl index
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(layers.visible(index), { changeLayers(layers.copy(mask = layers.mask xor bit)) })
                            Text(label, Modifier.weight(1f))
                            FilterChip(layers.active == index, { changeLayers(Layers(index, layers.mask or bit)) },
                                label = { Text(if (layers.active == index) "선택됨" else "선택") })
                        }
                    }
                    Caption("한 쪽씩 보기에서 펜을 켜면 선택한 층에 쓸 수 있어요.")
                }
                else -> EditPage(page, dismiss)
            }
        }
    }, confirmButton = { TextButton(dismiss) { Text("닫기") } })
}

@Composable
private fun EditPage(page: SheetPage, dismiss: () -> Unit) {
    val app = LocalAppContainer.current
    val file = app.sheetFileStorage.toFile(page.filePath)
    val scope = rememberCoroutineScope()
    var rotate by rememberSaveable { mutableIntStateOf(0) }
    var trim by rememberSaveable { mutableStateOf(false) }
    var margin by rememberSaveable { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val edit = PageEdit(rotate, trim, margin)
    val preview by produceState<android.graphics.Bitmap?>(null, edit, page.filePath) {
        value = null
        delay(120)
        value = runCatching { PageEditor.render(file, edit, true) }.getOrNull()
    }
    preview?.let { Image(it.asImageBitmap(), "편집 미리보기", Modifier.fillMaxWidth().height(195.dp)) }
    Row {
        TextButton({ rotate = (rotate + 90) % 360 }) { Text("90° 회전") }
        FilterChip(trim, { trim = !trim }, label = { Text("자동 여백 제거") })
    }
    Text("가장자리 자르기  $margin%")
    Slider(margin.toFloat(), { margin = it.toInt() }, valueRange = 0f..15f, steps = 14)
    Caption("편집 전 원본은 악보 이력에 보관해요. 앱 필기가 있는 쪽은 위치 보호를 위해 편집을 제한해요.")
    if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
    Button({
        busy = true
        scope.launch {
            try {
                val ink = app.sheetFileStorage.toFile(app.inkStorage.inkRelativePath(page.sheetMusicId, page.pageOrder))
                val encoded = PageEditor.encode(file, edit)
                check(!ink.exists()) { "이 쪽에 필기가 남아 있어요." }
                check(app.replaceSheetPagesUseCase.replaceOne(page, encoded)) { "쪽이 변경되었어요. 다시 열어 주세요." }
                dismiss()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = (e as? IllegalStateException)?.message ?: "이미지를 편집할 수 없어요."
            } finally { busy = false }
        }
    }, enabled = !busy && preview != null && edit != PageEdit()) { Text("이 쪽에 적용") }
}
