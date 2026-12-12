package com.example.littlestar.feature.sync

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.CloudQueue
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.littlestar.core.util.*
import com.example.littlestar.data.sync.json
import com.example.littlestar.di.LocalAppContainer
import com.example.littlestar.domain.model.StudyState
import com.example.littlestar.feature.study.*

@Composable
internal fun cloudViewModel(): CloudViewModel {
    val app = LocalAppContainer.current
    val vm: CloudViewModel = viewModel { CloudViewModel(app) }
    LaunchedEffect(vm) { vm.refresh() }
    return vm
}

@Composable
internal fun CloudBadge(state: CloudState, song: Long? = null, tap: () -> Unit) {
    val pending = state.queue.any { song == null || song == it.song }
    val alert = state.conflicts.any { song == null || song == it.song }
    val color = if (alert) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
    Surface(onClick = tap, shape = MaterialTheme.shapes.large, color = color.copy(alpha = .08f), contentColor = color) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            Icon(when {
                !state.online || !state.signed -> Icons.Default.CloudOff
                pending || alert || state.busy || state.last == null -> Icons.Default.CloudQueue
                else -> Icons.Default.CloudDone
            }, null, Modifier.size(17.dp))
            Text(state.status(song) + if (song == null && pending) " · ${state.queue.size}건" else "",
                style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
fun HomeCloud(study: StudyState) {
    val vm = cloudViewModel()
    val cloud by vm.state.collectAsState()
    val nav = LocalStudyNav.current
    if (!cloud.signed) return
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 6.dp)) {
        CloudBadge(cloud, tap = nav::settings)
        Spacer(Modifier.weight(1f))
        cloud.last?.let { Caption("최근 ${formatTime(it)}") }
    }
    val recent = cloud.positions.firstOrNull { study.byId[it.song]?.plan?.visible == true }
    if (recent != null) {
        val song = study.byId.getValue(recent.song)
        val p = song.plan
        val memo = study.perSong[song.id]?.maxByOrNull { it.startedAt }?.dailyMemo
        Surface(onClick = { if (song.pages > 0) nav.read(song.id) else nav.open(song.id) },
            shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.secondaryContainer,
            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
            Column(Modifier.padding(12.dp)) {
                Text("이어보기 · ${song.title}", style = MaterialTheme.typography.titleSmall)
                val index = (recent.json().optInt("index") + 1).coerceAtMost(song.pages)
                Text(listOfNotNull(if (index > 0) "${index}쪽" else "종이 악보", p.section.ifBlank { null },
                    p.hand, p.bpm?.let { "$it BPM" }).joinToString(" · "), style = MaterialTheme.typography.bodySmall)
                if (!memo.isNullOrBlank()) Text(memo, maxLines = 2, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
    cloud.notices.take(3).forEach { row ->
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(row.json().optString("label"), Modifier.weight(1f).clickable {
                if (study.byId.containsKey(row.song)) nav.open(row.song) else nav.go(Tab.LESSON)
                vm.dismiss(row)
            }.padding(vertical = 10.dp), style = MaterialTheme.typography.bodyMedium)
            TextButton({ vm.dismiss(row) }) { Text("확인") }
        }
    }
    if (cloud.notices.isNotEmpty()) study.current.firstOrNull { !study.done(it) }?.let { song ->
        FilledTonalButton({ nav.practice(song.id) }) { Text("오늘의 연습 시작") }
    }
}

@Composable
fun SongCloud(id: Long) {
    val vm = cloudViewModel()
    val cloud by vm.state.collectAsState()
    val nav = LocalStudyNav.current
    val rows = cloud.versions.filter { it.song == id }
    var open by remember(id) { mutableStateOf(false) }
    if (!cloud.signed && rows.isEmpty()) return
    Row(verticalAlignment = Alignment.CenterVertically) {
        CloudBadge(cloud, id, nav::settings)
        if (rows.isNotEmpty()) TextButton({ open = !open }) { Text("이전 악보 ${rows.size}개") }
    }
    if (open) {
        val message by vm.message.collectAsState()
        if (message.isNotBlank()) Caption(message)
        VersionList(rows, vm, cloud.busy)
    }
}
