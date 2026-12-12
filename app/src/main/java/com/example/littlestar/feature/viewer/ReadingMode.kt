package com.example.littlestar.feature.viewer

import androidx.core.content.edit
import com.example.littlestar.core.util.AppDiagnostics.Event
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.example.littlestar.core.design.components.ZoomableBox
import com.example.littlestar.data.storage.SheetImages
import com.example.littlestar.di.LocalAppContainer
import com.example.littlestar.domain.model.SheetPage

enum class ReadingMode(val label: String) {
    AUTO("화면 방향에 맞춤"), SINGLE("한 쪽씩"), SCROLL("세로 연속"), SPREAD("두 쪽 펼침")
}

@Composable
internal fun ModeChooser(mode: ReadingMode, select: (ReadingMode) -> Unit, dismiss: () -> Unit) {
    AlertDialog(onDismissRequest = dismiss, title = { Text("악보 보기 방식") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            ReadingMode.entries.forEach { option ->
                Row(Modifier.fillMaxWidth().clickable { select(option) }.padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(option == mode, onClick = null)
                    Text(option.label, Modifier.padding(start = 12.dp))
                }
            }
            Text("두 쪽 펼침은 가로 화면에서 적용됩니다. 직접 필기하려면 한 쪽씩 보기를 선택하세요.",
                style = MaterialTheme.typography.bodySmall)
        }
    }, confirmButton = { TextButton(dismiss) { Text("닫기") } })
}

/** 각 이미지 비율에 맞춰 연속 표시하고 화면을 벗어난 비트맵은 해제한다. */
@Composable
internal fun ContinuousPages(
    pages: List<SheetPage>,
    list: LazyListState,
    toggle: (Int?) -> Unit,
) {
    val app = LocalAppContainer.current
    // 쪽 내부의 clickable이 처리하지 않는 쪽 사이 여백에서도 메뉴를 연다.
    LazyColumn(Modifier.fillMaxSize().scoreTaps(true) { toggle(null) },
        state = list, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        itemsIndexed(pages, key = { _, page -> page.id }) { index, page ->
            var loading by remember(page.filePath) { mutableStateOf(true) }
            val bitmap by produceState<android.graphics.Bitmap?>(null, page.filePath) {
                val start = app.diagnostics.now()
                value = SheetImages.load(app.sheetFileStorage.toFile(page.filePath), 3072)
                app.diagnostics.image(page.sheetMusicId, index + 1, value != null, app.diagnostics.now() - start)
                loading = false
            }
            val image = bitmap
            val ratio = if (image == null) 0.714f else image.width.toFloat() / image.height
            Box(Modifier.fillMaxWidth().aspectRatio(ratio).background(MaterialTheme.colorScheme.surface)
                .clickable(onClickLabel = "도구 표시 전환", onClick = { toggle(index) }), contentAlignment = Alignment.Center) {
                if (image == null) Text(if (loading) "이미지 확인 중" else "${index+1}쪽을 열지 못했습니다")
                else ZoomableBox(ratio, initialZoom = app.practicePrefs.getFloat("zoom.${page.sheetMusicId}", 1f),
                    onTransformStart = { app.diagnostics.gesture(Event.ZOOM_START, index + 1, it) },
                    onZoom = {
                        app.diagnostics.gesture(Event.ZOOM_END, index + 1, it)
                        app.practicePrefs.edit { putFloat("zoom.${page.sheetMusicId}", it) }
                    }) {
                    Image(image.asImageBitmap(), "악보 ${index+1}쪽", Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                    SavedInk(page.sheetMusicId, page.pageOrder, ratio, page.filePath)
                }
            }
        }
    }
}
