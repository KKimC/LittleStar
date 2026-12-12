package com.example.littlestar.feature.study

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.asImageBitmap
import com.example.littlestar.data.storage.LessonPreview
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
internal fun ReceiveLesson(vm: StudyViewModel) {
    val inbox by vm.inbox.collectAsState()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(vm::readLesson)
    }
    HorizontalDivider(Modifier.padding(vertical = 8.dp))
    if (inbox.lessons) {
        if (inbox.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        inbox.message?.let { Caption(it) }
        OutlinedButton(vm::checkLessons, Modifier.fillMaxWidth(), enabled = !inbox.busy) {
            Text("Dots 레슨 지금 확인")
        }
    } else {
        Caption("수업이 끝나면 Dots에 사진과 숙제를 보내세요. 설정의 Dots 악보함에서 요청문을 복사할 수 있어요.")
    }
    TextButton({ picker.launch(arrayOf("application/zip", "application/x-zip-compressed")) }) {
        Text("Dots 레슨 ZIP 가져오기")
    }
}

@Composable
internal fun LessonImportDialog(vm: StudyViewModel) {
    val state by vm.lessonImport.collectAsState()
    val preview = state.preview
    if (!state.busy && preview == null && state.message == null) return
    AlertDialog(
        onDismissRequest = vm::closeImport,
        title = { Text(if (preview != null) "레슨 반영 전 확인" else "Dots 레슨") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (state.busy) {
                    Text("레슨과 악보를 처리하고 있어요.")
                    LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 12.dp))
                }
                state.message?.let { Text(it) }
                preview?.let {
                    LessonPages(it)
                    Text(it.summary)
                }
            }
        },
        confirmButton = {
            if (preview != null) Button(vm::acceptLesson) { Text("레슨과 악보 반영") }
            else if (!state.busy) TextButton(vm::closeImport) { Text("확인") }
        },
        dismissButton = {
            if (preview != null) TextButton(vm::closeImport) { Text("취소") }
        },
    )
}

@Composable
private fun LessonPages(preview: LessonPreview) {
    val pages = remember(preview) {
        preview.lesson.changes.zip(preview.targets).flatMap { (line, target) ->
            line.score?.pages.orEmpty().mapIndexed { i, bytes ->
                val order = line.replace.getOrNull(i) ?: (i + 1)
                "${target.title} · ${order}쪽" to bytes
            }
        }
    }
    if (pages.isEmpty()) return
    var index by rememberSaveable(preview.lesson.id) { mutableIntStateOf(0) }
    val (label, data) = pages[index.coerceIn(pages.indices)]
    val image by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, data) {
        value = null
        value = withContext(Dispatchers.Default) {
            val options = BitmapFactory.Options().apply { inSampleSize = 2 }
            BitmapFactory.decodeByteArray(data, 0, data.size, options)?.asImageBitmap()
        }
    }
    Text(label, style = MaterialTheme.typography.titleSmall)
    Box(Modifier.fillMaxWidth().height(240.dp), contentAlignment = Alignment.Center) {
        image?.let { Image(it, contentDescription = label, modifier = Modifier.fillMaxSize()) }
            ?: CircularProgressIndicator()
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically) {
        TextButton({ index-- }, enabled = index > 0) { Text("이전 쪽") }
        Text("${index + 1} / ${pages.size}")
        TextButton({ index++ }, enabled = index < pages.lastIndex) { Text("다음 쪽") }
    }
}
