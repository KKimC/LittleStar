package com.example.littlestar.core.design.components

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.center
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.toSize

// ContentScale.Fit으로 표시한 실제 이미지가 화면을 넘는 만큼만 이동한다.
// 세로로 긴 휴대폰이나 가로 두 쪽 보기에서 생기는 여백은 이동 범위에서 제외한다.
private fun Offset.bounded(size: IntSize, aspectRatio: Float, scale: Float): Offset {
    val width = minOf(size.width.toFloat(), size.height * aspectRatio)
    val height = minOf(size.height.toFloat(), size.width / aspectRatio)
    val limitX = ((width * scale - size.width) / 2f).coerceAtLeast(0f)
    val limitY = ((height * scale - size.height) / 2f).coerceAtLeast(0f)
    return Offset(x.coerceIn(-limitX, limitX), y.coerceIn(-limitY, limitY))
}

/**
 * 핀치 줌/팬을 지원하는 컨테이너.
 *
 * 줌이 안 된 상태(scale == 1)에서 한 손가락 드래그는 소모하지 않아서
 * 부모(HorizontalPager)의 좌우 스와이프가 정상 동작한다.
 * 확대된 상태에서는 한 손가락으로 팬하고, 두 손가락으로 핀치 줌/팬한다.
 */
@Composable
fun ZoomableBox(
    imageAspectRatio: Float,
    modifier: Modifier = Modifier,
    initialZoom: Float = 1f,
    onZoom: (Float) -> Unit = {},
    onTransformStart: (Float) -> Unit = {},
    content: @Composable () -> Unit,
) {
    var scale by remember { mutableFloatStateOf(initialZoom.coerceIn(1f, 5f)) }
    var offset by remember { mutableStateOf(Offset.Zero) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .clipToBounds()
            .onSizeChanged { offset = offset.bounded(it, imageAspectRatio, scale) }
            .pointerInput(imageAspectRatio) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    var transforming = false
                    do {
                        val event = awaitPointerEvent()
                        val fingers = event.changes.count { it.pressed }
                        // 확대 상태에서도 짧은 탭은 상위 뷰어가 처리하도록 남겨 둔다.
                        val drag = event.changes.first().position - down.position
                        if (fingers >= 2 || (scale > 1f && drag.getDistance() > viewConfiguration.touchSlop)) {
                            if (!transforming) onTransformStart(scale)
                            transforming = true
                        }
                        if (transforming) {
                            if (fingers > 0) {
                                val nextScale = (scale * event.calculateZoom()).coerceIn(1f, 5f)
                                val pan = event.calculatePan()
                                // 두 손가락 사이에 있던 음표가 핀치 도중에도 같은 위치에 남도록 한다.
                                val next = if (nextScale == scale) {
                                    offset + pan
                                } else {
                                    val pivot = event.calculateCentroid(useCurrent = false) - size.toSize().center
                                    pivot + (offset - pivot) * (nextScale / scale) + pan
                                }
                                offset = next.bounded(size, imageAspectRatio, nextScale)
                                scale = nextScale
                            }
                            event.changes.forEach { it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                    // 축소한 뒤 미세한 배율 차이 때문에 페이지 넘기기가 막히지 않게 한다.
                    if (scale < 1.02f) {
                        scale = 1f
                        offset = Offset.Zero
                    }
                    if (transforming) onZoom(scale)
                }
            },
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = offset.x
                    translationY = offset.y
                },
        ) {
            content()
        }
    }
}
