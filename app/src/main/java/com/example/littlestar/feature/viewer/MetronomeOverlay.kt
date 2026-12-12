package com.example.littlestar.feature.viewer

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.example.littlestar.feature.metronome.METRONOME_MAX_BPM
import com.example.littlestar.feature.metronome.METRONOME_MIN_BPM
import com.example.littlestar.feature.metronome.MetronomeUiState
import kotlin.math.roundToInt

/**
 * 악보 위에 떠다니는 메트로놈 오버레이.
 *
 * - 동그란 버튼을 드래그해 원하는 위치로 옮길 수 있다.
 * - 버튼을 탭하면 BPM 입력과 재생/정지 패널이 열린다.
 * - 재생 중에는 박자마다 버튼이 살짝 커지는 펄스로 박자를 보여준다.
 */
@Composable
fun MetronomeOverlay(
    uiState: MetronomeUiState,
    onTogglePlay: () -> Unit,
    onBpmChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val buttonSize = 56.dp
    val buttonSizePx = with(density) { buttonSize.toPx() }
    val marginPx = with(density) { 16.dp.toPx() }
    val panelWidth = 280.dp
    val panelWidthPx = with(density) { panelWidth.toPx() }
    val panelGapPx = with(density) { 8.dp.toPx() }
    // 패널 높이를 정확히 알 수 없으므로 대략값으로 위/아래 배치를 결정한다.
    val panelEstimatePx = with(density) { 230.dp.toPx() }

    var expanded by rememberSaveable { mutableStateOf(false) }
    // 버튼 위치(px). NaN이면 아직 초기화 전이라 화면 크기 기준으로 계산한다.
    var posX by rememberSaveable { mutableFloatStateOf(Float.NaN) }
    var posY by rememberSaveable { mutableFloatStateOf(Float.NaN) }

    // 재생 중 박자마다 커졌다 작아지는 펄스 애니메이션.
    val pulse = remember { Animatable(1f) }
    LaunchedEffect(uiState.beat, uiState.isPlaying) {
        if (uiState.isPlaying) {
            pulse.snapTo(1.12f)
            pulse.animateTo(1f, animationSpec = tween(140))
        } else {
            pulse.snapTo(1f)
        }
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val maxWidthPx = with(density) { maxWidth.toPx() }
        val maxHeightPx = with(density) { maxHeight.toPx() }
        val maxButtonX = (maxWidthPx - buttonSizePx - marginPx).coerceAtLeast(marginPx)
        val maxButtonY = (maxHeightPx - buttonSizePx - marginPx).coerceAtLeast(marginPx)

        // 최초 위치는 오른쪽 중하단. (화면 크기를 안 뒤 한 번만 설정)
        LaunchedEffect(maxWidthPx, maxHeightPx) {
            if (posX.isNaN()) posX = maxButtonX
            if (posY.isNaN()) posY = (maxHeightPx * 0.6f).coerceIn(marginPx, maxButtonY)
        }

        val currentX = (if (posX.isNaN()) maxButtonX else posX).coerceIn(marginPx, maxButtonX)
        val currentY = (if (posY.isNaN()) maxHeightPx * 0.6f else posY).coerceIn(marginPx, maxButtonY)

        if (expanded) {
            val panelMaxX = (maxWidthPx - panelWidthPx - marginPx).coerceAtLeast(marginPx)
            val panelX = currentX.coerceIn(marginPx, panelMaxX)
            val spaceAbove = currentY - marginPx
            val panelY = if (spaceAbove >= panelEstimatePx) {
                currentY - panelEstimatePx
            } else {
                (currentY + buttonSizePx + panelGapPx)
                    .coerceAtMost((maxHeightPx - panelEstimatePx).coerceAtLeast(marginPx))
            }

            MetronomePanel(
                uiState = uiState,
                onTogglePlay = onTogglePlay,
                onBpmChange = onBpmChange,
                modifier = Modifier
                    .offset { IntOffset(panelX.roundToInt(), panelY.roundToInt()) }
                    .width(panelWidth),
            )
        }

        // 드래그 가능한 동그란 버튼
        Box(
            modifier = Modifier
                .offset { IntOffset(currentX.roundToInt(), currentY.roundToInt()) }
                .size(buttonSize)
                .graphicsLayer {
                    scaleX = pulse.value
                    scaleY = pulse.value
                }
                .shadow(6.dp, CircleShape)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surface)
                .border(
                    width = 1.dp,
                    color = if (uiState.isPlaying) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.outlineVariant
                    },
                    shape = CircleShape,
                )
                .pointerInput(maxWidthPx, maxHeightPx) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        var dragged = false
                        var total = Offset.Zero
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break
                            val delta = change.positionChange()
                            total += delta
                            if (!dragged && total.getDistance() > viewConfiguration.touchSlop) {
                                dragged = true
                            }
                            if (dragged) {
                                change.consume()
                                val baseX = if (posX.isNaN()) currentX else posX
                                val baseY = if (posY.isNaN()) currentY else posY
                                posX = (baseX + delta.x).coerceIn(marginPx, maxButtonX)
                                posY = (baseY + delta.y).coerceIn(marginPx, maxButtonY)
                            }
                        }
                        // 거의 움직이지 않았으면 탭으로 간주해 패널을 토글한다.
                        if (!dragged) {
                            expanded = !expanded
                        }
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Filled.GraphicEq,
                contentDescription = "메트로놈",
                tint = if (uiState.isPlaying) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.size(28.dp),
            )
        }
    }
}

@Composable
private fun MetronomePanel(
    uiState: MetronomeUiState,
    onTogglePlay: () -> Unit,
    onBpmChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    // uiState.bpm이 바뀌면(직접 입력 또는 +/-) 입력창도 동기화한다.
    var bpmText by remember(uiState.bpm) { mutableStateOf(uiState.bpm.toString()) }

    fun onTextChange(raw: String) {
        val digits = raw.filter { it.isDigit() }.take(3)
        bpmText = digits
        val value = digits.toIntOrNull()
        // 범위 안의 값만 즉시 반영하고, 범위를 벗어난 입력은 표시만 한다.
        if (value != null && value in METRONOME_MIN_BPM..METRONOME_MAX_BPM) {
            onBpmChange(value)
        }
    }

    Card(
        modifier = modifier,
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 8.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = "메트로놈",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )

            Spacer(Modifier.height(12.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                IconButton(
                    onClick = { onBpmChange(uiState.bpm - 5) },
                    enabled = uiState.bpm > METRONOME_MIN_BPM,
                ) {
                    Icon(Icons.Filled.Remove, contentDescription = "BPM 낮추기")
                }
                OutlinedTextField(
                    value = bpmText,
                    onValueChange = ::onTextChange,
                    singleLine = true,
                    modifier = Modifier.width(132.dp),
                    textStyle = LocalTextStyle.current.copy(textAlign = TextAlign.Center),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
                IconButton(
                    onClick = { onBpmChange(uiState.bpm + 5) },
                    enabled = uiState.bpm < METRONOME_MAX_BPM,
                ) {
                    Icon(Icons.Filled.Add, contentDescription = "BPM 높이기")
                }
            }

            Spacer(Modifier.height(4.dp))

            Text(
                text = "BPM",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Spacer(Modifier.height(12.dp))

            Button(
                onClick = onTogglePlay,
                modifier = Modifier.fillMaxWidth().height(48.dp),
            ) {
                Icon(
                    imageVector = if (uiState.isPlaying) Icons.Filled.Stop else Icons.Filled.PlayArrow,
                    contentDescription = null,
                )
                Spacer(Modifier.width(8.dp))
                Text(if (uiState.isPlaying) "정지" else "재생")
            }
        }
    }
}
