package com.example.littlestar.feature.viewer

import android.graphics.Matrix
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.ink.authoring.compose.InProgressStrokes
import androidx.ink.brush.Brush
import androidx.ink.brush.StockBrushes
import androidx.ink.rendering.android.canvas.CanvasStrokeRenderer
import com.example.littlestar.data.storage.InkMark
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import com.example.littlestar.di.LocalAppContainer
import com.example.littlestar.data.storage.InkStorage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch

/**
 * 악보 페이지 위 필기 오버레이. AndroidX Ink 기반.
 * 필압 반영(압력 펜 브러시) + 저지연 렌더 + undo/clear + 페이지별 저장/복원을 지원한다.
 */
@Composable
fun InkOverlay(
    sheetId: Long,
    pageOrder: Int,
    inkStorage: InkStorage,
    aspect: Float,
    brushType: InkBrushType,
    color: Color,
    size: Float,
    clearSignal: Int,
    undoSignal: Int,
    saveScope: CoroutineScope,
    modifier: Modifier = Modifier,
) {
    val layers = LocalLayers.current
    val finishedStrokes = remember(sheetId, pageOrder) { mutableStateListOf<InkMark>() }
    val app = LocalAppContainer.current
    var viewport by remember { mutableStateOf(IntSize.Zero) }
    var loaded by remember(sheetId, pageOrder) { mutableStateOf(false) }
    var lastClear by remember(sheetId, pageOrder) { mutableIntStateOf(clearSignal) }
    var lastUndo by remember(sheetId, pageOrder) { mutableIntStateOf(undoSignal) }


    fun save() {
        val snapshot = finishedStrokes.toList()
        saveScope.launch(start = CoroutineStart.UNDISPATCHED) {
            inkStorage.saveStrokes(sheetId, pageOrder, snapshot)
            app.markChanged(sheetId, "${pageOrder}쪽 필기")
        }
    }

    // 페이지 진입 시 기존 필기 로드
    LaunchedEffect(sheetId, pageOrder) {
        finishedStrokes.addAll(inkStorage.loadStrokes(sheetId, pageOrder))
        loaded = true
    }

    // 화면이 다시 구성될 때 이전 페이지의 지우기/실행 취소 명령을 재실행하지 않는다.
    LaunchedEffect(clearSignal, undoSignal) {
        if (loaded && lastClear != clearSignal) {
            finishedStrokes.removeAll { it.layer == layers.active }
            save()
        } else if (loaded && lastUndo != undoSignal && finishedStrokes.isNotEmpty()) {
            val last = finishedStrokes.indexOfLast { it.layer == layers.active }
            if (last >= 0) finishedStrokes.removeAt(last)
            save()
        }
        lastClear = clearSignal
        lastUndo = undoSignal
    }

    if (!loaded) return
    Box(modifier = modifier.onSizeChanged { viewport = it }) {
        // key()로 브러시 설정이 바뀌면 InProgressStrokes를 재생성해 새 브러시가 즉시 반영되게 한다.
        key(brushType, color, size, layers.active) {
            val family = when (brushType) {
                InkBrushType.PEN -> StockBrushes.pressurePen()
                InkBrushType.MARKER -> StockBrushes.marker()
                InkBrushType.HIGHLIGHTER -> StockBrushes.highlighter()
            }
            val effectiveColor = if (brushType == InkBrushType.HIGHLIGHTER) {
                color.copy(alpha = 0.45f)
            } else {
                color
            }
            val brush = Brush.createWithColorIntArgb(
                family = family,
                colorIntArgb = effectiveColor.toArgb(),
                size = size,
                epsilon = 0.1f,
            )
            InProgressStrokes(
                defaultBrush = brush,
                onStrokesFinished = { strokes ->
                    val w = minOf(viewport.width.toFloat(), viewport.height * aspect)
                    val h = w / aspect
                    finishedStrokes.addAll(strokes.map {
                        InkMark(it, (viewport.width - w) / 2, (viewport.height - h) / 2, w, h, layers.active)
                    })
                    save()
                },
            )
        }
        DrawInk(finishedStrokes, aspect)
    }
}

@Composable
internal fun SavedInk(sheetId: Long, pageOrder: Int, aspect: Float, source: String) {
    val storage = LocalAppContainer.current.inkStorage
    var marks by remember(sheetId, pageOrder, source) { mutableStateOf(emptyList<InkMark>()) }
    LaunchedEffect(sheetId, pageOrder, source) { marks = storage.loadStrokes(sheetId, pageOrder) }
    if (marks.isNotEmpty()) DrawInk(marks, aspect)
}

@Composable
private fun DrawInk(marks: List<InkMark>, aspect: Float) {
    val layers = LocalLayers.current
    val renderer = remember { CanvasStrokeRenderer.create() }
    val matrix = remember { Matrix() }
    Canvas(Modifier.fillMaxSize()) {
        val width = minOf(size.width, size.height * aspect)
        val height = width / aspect
        drawIntoCanvas { canvas ->
            marks.forEach { mark ->
                if (!layers.visible(mark.layer)) return@forEach
                matrix.reset()
                if (mark.width > 0f && mark.height > 0f) {
                    matrix.setScale(width / mark.width, height / mark.height)
                    matrix.postTranslate((size.width - width) / 2 - mark.left * width / mark.width,
                        (size.height - height) / 2 - mark.top * height / mark.height)
                }
                // Ink는 전달한 행렬로 획의 해상도를 계산한다. 실제 좌표 변환은 Canvas에 적용한다.
                val native = canvas.nativeCanvas
                val saveCount = native.save()
                try {
                    native.concat(matrix)
                    renderer.draw(native, mark.stroke, matrix)
                } finally {
                    native.restoreToCount(saveCount)
                }
            }
        }
    }
}
