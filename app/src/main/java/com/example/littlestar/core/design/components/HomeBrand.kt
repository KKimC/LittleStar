package com.example.littlestar.core.design.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.littlestar.core.design.theme.*
import com.example.littlestar.core.util.isWideLayout

// 홈과 기기 선택 화면에만 은은한 푸른빛을 더한다. 악보 영역에는 그리지 않는다.
@Composable
internal fun Modifier.skyBackdrop(): Modifier {
    val colors = MaterialTheme.colorScheme
    return drawWithCache {
        val glow = Brush.verticalGradient(
            listOf(colors.primaryContainer.copy(alpha = .42f), colors.primaryContainer.copy(alpha = 0f)),
            endY = 360.dp.toPx(),
        )
        onDrawBehind {
            drawRect(colors.background)
            drawRect(glow)
        }
    }
}

@Composable
internal fun LittleStarMark(modifier: Modifier) {
    BoxWithConstraints(modifier.background(
        Brush.linearGradient(listOf(Sky.Rim, Sky.Night)), MaterialTheme.shapes.small,
    )) {
        val unit = maxWidth / 36
        Icon(Icons.Default.MusicNote, null,
            Modifier.size(unit * 25).align(Alignment.Center).offset(unit * -2, unit),
            tint = Sky.Moon)
        Canvas(Modifier.size(unit * 11).align(Alignment.TopEnd).offset(unit * -3, unit * 4)) {
            sparkle(center, size.width / 2)
        }
    }
}

@Composable
fun HomeBar(onSettings: () -> Unit, scan: (() -> Unit)? = null) {
    val wide = isWideLayout()
    Row(
        Modifier.fillMaxWidth().padding(start = if (wide) Dimens.ScreenPadding else Dimens.CompactPadding,
            end = if (wide) 16.dp else 8.dp).heightIn(min = if (wide) 76.dp else 64.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LittleStarMark(Modifier.size(36.dp))
        Text("LittleStar", Modifier.padding(start = 10.dp).weight(1f),
            style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        if (scan != null) {
            FilledTonalButton(onClick = scan, shape = MaterialTheme.shapes.small) {
                Icon(Icons.Default.DocumentScanner, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("악보 스캔")
            }
            Spacer(Modifier.width(8.dp))
        }
        IconButton(onClick = onSettings) {
            Icon(Icons.Outlined.Settings, "설정", tint = MaterialTheme.colorScheme.onSurface)
        }
    }
}

private fun DrawScope.sparkle(at: Offset, r: Float) {
    val (x, y) = at
    drawPath(Path().apply {
        moveTo(x, y - r)
        quadraticTo(x + r * .12f, y - r * .12f, x + r, y)
        quadraticTo(x + r * .12f, y + r * .12f, x, y + r)
        quadraticTo(x - r * .12f, y + r * .12f, x - r, y)
        quadraticTo(x - r * .12f, y - r * .12f, x, y - r)
        close()
    }, Sky.Gold)
}

/** 오른쪽 영역에만 그려 글자 크기를 키워도 악보와 안내 문구가 겹치지 않는다. */
@Composable
internal fun PianoArtwork(modifier: Modifier) {
    Canvas(modifier) {
        val factor = size.width / 160f
        scale(factor, factor, pivot = Offset.Zero) {
            val h = size.height / factor
            val pivot = Offset(108f, h - 42f)
            drawCircle(Sky.Rim, 88f, pivot)
            for (i in 0..4) {
                drawCircle(Sky.Mist.copy(alpha = .17f), 94f + 6 * i, pivot, style = Stroke(.8f))
            }
            sparkle(Offset(33f, h - 100f), 9f)
            sparkle(Offset(128f, h - 116f), 5f)
            sparkle(Offset(56f, h - 113f), 3.5f)
            drawCircle(Sky.Gold, 2f, Offset(14f, h - 74f))
            rotate(-26f, pivot) {
                val x = 16f
                val y = h - 76f
                val black = Sky.Night
                drawRoundRect(black, Offset(x - 6, y - 12), Size(220f, 95f), CornerRadius(8f))
                drawLine(Sky.Gold, Offset(x, y - 5), Offset(227f, y - 5), 1.6f)
                repeat(12) { i ->
                    val start = Offset(x + 17 * i, y)
                    drawRoundRect(Sky.Mist, start, Size(16f, 75f), CornerRadius(2f))
                    drawRoundRect(Sky.Moon, start, Size(16f, 71f), CornerRadius(2f))
                }
                repeat(11) { i ->
                    if (i % 7 != 2 && i % 7 != 6) {
                        val start = Offset(x + 11 + 17 * i, y)
                        drawRoundRect(black, start, Size(11f, 45f), CornerRadius(1.8f))
                        drawRoundRect(Sky.Rim, start + Offset(2f, 0f), Size(7f, 40f), CornerRadius(1f))
                    }
                }
            }
        }
    }
}
