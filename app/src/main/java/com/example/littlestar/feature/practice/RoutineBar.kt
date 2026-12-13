package com.example.littlestar.feature.practice

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.littlestar.core.util.formatDuration
import com.example.littlestar.domain.model.StudySong

/** 목표에 도달해도 타이머와 악보를 그대로 유지한다. 이동과 저장은 버튼을 누를 때만 한다. */
@Composable
internal fun RoutineBar(
    queue: List<StudySong>, position: Int, previousSeconds: Long, elapsed: Long,
    visible: Boolean, enabled: Boolean, next: () -> Unit, finish: () -> Unit,
) {
    val song = queue[position]
    val upcoming = queue.getOrNull(position + 1)
    val minutes = song.plan.minutes
    val left = minutes * 60L - previousSeconds - elapsed
    val reached = minutes > 0 && left <= 0
    var dismissed by rememberSaveable(song.id, minutes) { mutableStateOf(false) }
    val notify = reached && !dismissed
    if (!visible && !notify) return
    Surface(
        modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth(),
        color = if (notify) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
        shadowElevation = 2.dp, shape = MaterialTheme.shapes.medium,
    ) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                val status = when {
                    reached -> "${minutes}분 목표 달성"
                    minutes == 0 -> "자유 연습"
                    else -> "${formatDuration(left)} 남음"
                }
                Text("${position + 1}/${queue.size} · $status", style = MaterialTheme.typography.labelLarge,
                    modifier = if (notify) Modifier.semantics { liveRegion = LiveRegionMode.Polite } else Modifier)
                Text(upcoming?.let { "다음 · ${it.title}" } ?: "마지막 곡", style = MaterialTheme.typography.bodySmall,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (notify) TextButton({ dismissed = true }) { Text("계속 연습") }
            Button(if (upcoming == null) finish else next, enabled = enabled,
                contentPadding = PaddingValues(horizontal = 14.dp)) {
                Text(if (upcoming == null) "연습 마치기" else "다음 곡")
            }
        }
    }
}
