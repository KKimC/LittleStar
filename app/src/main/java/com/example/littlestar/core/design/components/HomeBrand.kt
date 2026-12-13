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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.littlestar.core.design.theme.*
import com.example.littlestar.core.util.isWideLayout

@Composable
fun HomeBar(onSettings: () -> Unit, scan: (() -> Unit)? = null) {
    val wide = isWideLayout()
    Row(
        Modifier.fillMaxWidth().padding(start = if (wide) Dimens.ScreenPadding else Dimens.CompactPadding,
            end = if (wide) 16.dp else 8.dp).heightIn(min = if (wide) 76.dp else 64.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(36.dp).background(PianoInk, MaterialTheme.shapes.small)) {
            Icon(Icons.Default.MusicNote, null, Modifier.size(25.dp).align(Alignment.Center).offset((-2).dp, 1.dp),
                tint = Ivory)
            Canvas(Modifier.size(11.dp).align(Alignment.TopEnd).offset((-3).dp, 4.dp)) {
                sparkle(center, size.width / 2)
            }
        }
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
    }, PianoGold)
}

/** 오른쪽 영역에만 그려 글자 크기를 키워도 악보와 안내 문구가 겹치지 않는다. */
@Composable
internal fun PianoArtwork(modifier: Modifier) {
    Canvas(modifier) {
        val factor = size.width / 160f
        scale(factor, factor, pivot = Offset.Zero) {
            val h = size.height / factor
            val pivot = Offset(108f, h - 42f)
            drawCircle(Color(0xFF236353), 88f, pivot)
            for (i in 0..4) {
                drawCircle(PianoMist.copy(alpha = .17f), 94f + 6 * i, pivot, style = Stroke(.8f))
            }
            sparkle(Offset(33f, h - 100f), 9f)
            sparkle(Offset(128f, h - 116f), 5f)
            sparkle(Offset(56f, h - 113f), 3.5f)
            drawCircle(PianoGold, 2f, Offset(14f, h - 74f))
            rotate(-26f, pivot) {
                val x = 16f
                val y = h - 76f
                val black = Color(0xFF102E2A)
                drawRoundRect(black, Offset(x - 6, y - 12), Size(220f, 95f), CornerRadius(8f))
                drawLine(PianoGold, Offset(x, y - 5), Offset(227f, y - 5), 1.6f)
                repeat(12) { i ->
                    val start = Offset(x + 17 * i, y)
                    drawRoundRect(Color(0xFFB7C9B7), start, Size(16f, 75f), CornerRadius(2f))
                    drawRoundRect(Ivory, start, Size(16f, 71f), CornerRadius(2f))
                }
                repeat(11) { i ->
                    if (i % 7 != 2 && i % 7 != 6) {
                        val start = Offset(x + 11 + 17 * i, y)
                        drawRoundRect(black, start, Size(11f, 45f), CornerRadius(1.8f))
                        drawRoundRect(Color(0xFF37574E), start + Offset(2f, 0f), Size(7f, 40f), CornerRadius(1f))
                    }
                }
            }
        }
    }
}
