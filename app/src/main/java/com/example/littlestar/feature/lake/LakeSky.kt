package com.example.littlestar.feature.lake

import android.os.PowerManager
import android.provider.Settings
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import kotlinx.coroutines.launch
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.*
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.*
import androidx.compose.ui.unit.*
import com.example.littlestar.R
import com.example.littlestar.core.design.theme.Sky as SkyColors
import com.example.littlestar.domain.lake.*
import java.time.LocalDate

// 밝은 테마에서도 호수의 그림과 별은 같은 명암으로 표시한다.
internal val night = SkyColors.Night
internal val surface = SkyColors.Lake
internal val ink = SkyColors.Moon
internal val mist = SkyColors.Mist
internal val frost = SkyColors.Frost
internal val gold = SkyColors.Gold
internal val rim = SkyColors.Rim
internal val rounded = RoundedCornerShape(16.dp)

@Composable
internal fun Stars(sky: Sky, modifier: Modifier, selected: LocalDate? = null, mini: Boolean = false,
                   birthMs: () -> Float = { 2000f }, select: ((List<LocalDate>) -> Unit)? = null) {
    val touch = if (select == null) Modifier else Modifier.pointerInput(sky) {
        detectTapGestures { tap ->
            val candidates = sky.hits(tap.x, tap.y, size.width.toFloat(), size.height.toFloat(), 24.dp.toPx())
            if (candidates.isNotEmpty()) select(candidates)
        }
    }
    val halo = Color(sky.halo.toInt())
    Canvas(modifier.then(touch).drawWithCache {
        val points = sky.positions.map { p -> p.fit(size.width, size.height).let { Offset(it.x, it.y) } }
        val factor = if (mini) .48f else 1f
        val radii = List(points.size) { i -> if (i == 0 || i == 3 || i == 7 || i == 11) 3.6.dp.toPx() * factor else 2.7.dp.toPx() * factor }
        val glows = points.mapIndexed { i, p -> Brush.radialGradient(
            listOf(halo.copy(.82f), halo.copy(.40f), halo.copy(.12f), halo.copy(0f)), p, radii[i] * 6.3f) }
        onDrawBehind {
            val time = birthMs()
            val last = points.lastIndex
            for ((a, b) in sky.edges) {
                val start = if (a == last) b else a
                val end = if (a == last) a else b
                val progress = if (end == last) ((time - 260) / 420).coerceIn(0f, 1f) else 1f
                drawLine(Color(0xFFD8E7FF).copy(if (a < 12) .87f else .62f), points[start],
                    points[start] + (points[end] - points[start]) * progress, 1.15.dp.toPx() * factor)
            }
            points.forEachIndexed { i, p ->
                val t = if (i == last) (time / 520).coerceIn(0f, 1f) else 1f
                val r = radii[i]
                drawCircle(glows[i], r * 6.3f, p, t)
                if (r > 3.dp.toPx() * factor) {
                    for (axis in listOf(Offset(0f, r * 2.9f), Offset(r * 2.1f, 0f))) {
                        drawLine(ink.copy(.85f * t), p - axis, p + axis, .95.dp.toPx() * factor)
                    }
                }
                drawCircle(Color(0xFFFFFEF6), r * t, p)
                if (sky.dates[i] == selected) drawCircle(gold, 11.5.dp.toPx(), p, style = Stroke(1.5.dp.toPx()))
                if (i == last && i >= 12 && time < 760)
                    drawCircle(halo.copy(1f - time / 760), time / 760 * 24.dp.toPx(), p, style = Stroke(1.dp.toPx()))
            }
        }
    }) {}
}

@Composable
internal fun Scene(sky: Sky, modifier: Modifier, caption: String?, selected: LocalDate? = null,
                   celebration: Finish? = null, reduce: Boolean = true, visible: Boolean = true,
                   select: ((List<LocalDate>) -> Unit)? = null) {
    val context = LocalContext.current
    val motion = remember(celebration, reduce) {
        celebration?.birth == true && !reduce &&
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f &&
            !context.getSystemService(PowerManager::class.java).isPowerSaveMode
    }
    val time = remember(celebration, motion) { Animatable(if (motion) 0f else 2000f) }
    LaunchedEffect(time) {
        if (motion) {
            val end = if (celebration?.shape == true) 1540 else 760
            time.animateTo(end.toFloat(), tween(end, easing = LinearEasing))
        }
    }
    Box(modifier.clip(rounded).background(night)) {
        Image(painterResource(R.drawable.lake), null, Modifier.matchParentSize(),
            contentScale = ContentScale.FillBounds)
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(
            night.copy(.75f), night.copy(.13f), Color.Transparent, night.copy(.91f)))))
        Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Text(sky.title, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold,
                fontSize = 24.sp, lineHeight = 31.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                color = if (celebration?.shape == true) gold else ink)
            Text("${sky.month.monthValue}월  ·  별 ${sky.count}개  ·  ${duration(sky.ms)}",
                color = frost, style = MaterialTheme.typography.bodyMedium)
            if (visible) Stars(sky, Modifier.fillMaxWidth().weight(1f).testTag("lake-stars"),
                selected, birthMs = { time.value }, select = select)
            else Spacer(Modifier.weight(1f))
            if (caption != null) Text(caption, color = ink, style = MaterialTheme.typography.bodyMedium)
        }
        if (motion && time.isRunning) {
            val scope = rememberCoroutineScope()
            TextButton({ scope.launch { time.snapTo(2000f) } }, Modifier.align(Alignment.TopEnd)) {
                Text("건너뛰기", color = frost)
            }
        }
    }
}
