package com.example.littlestar.feature.study

import androidx.core.content.edit
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.littlestar.core.design.components.*
import com.example.littlestar.core.util.naturalCompare
import com.example.littlestar.di.LocalAppContainer
import com.example.littlestar.domain.model.*

@Composable
fun StudyLibrary(state: StudyState, vm: StudyViewModel, openTrash: Boolean = false) {
    val nav = LocalStudyNav.current
    RoutineError(vm)
    val app = LocalAppContainer.current
    val dirs by vm.directories.collectAsState()
    val cloud by com.example.littlestar.feature.sync.cloudViewModel().state.collectAsState()
    val selected by app.settingsRepository.selectedDirectory.collectAsState(null)
    var filter by rememberSaveable { mutableStateOf(if (openTrash) "휴지통" else "전체") }
    var query by rememberSaveable { mutableStateOf("") }
    var edit by rememberSaveable { mutableStateOf<Long?>(null) }
    var empty by rememberSaveable { mutableStateOf(false) }
    var days by rememberSaveable { mutableIntStateOf(app.practicePrefs.getInt("trash_days", 30)) }
    val expired = state.songs.filter { (it.plan.trashedAt ?: Long.MAX_VALUE) <=
        System.currentTimeMillis() - days * 86400000L }
    var purge by rememberSaveable { mutableStateOf<Long?>(null) }
    var create by rememberSaveable { mutableStateOf("") }
    val list = rememberLazyListState()
    val visible = state.songs.filter { s ->
        val p = s.plan
        s.title.contains(query.trim(), true) && when (filter) {
            "보관" -> p.archived && p.trashedAt == null
            "휴지통" -> p.trashedAt != null
            "현재 연습" -> s.id in state.currentIds
            "전체" -> p.visible
            "레퍼토리" -> p.visible && p.stage == Stage.KEEP
            else -> p.visible && s.sheet.directoryId == selected
        }
    }.sortedWith { a, b ->
        val group = a.sheet.directoryId.compareTo(b.sheet.directoryId)
        if (group != 0) group else naturalCompare(a.title, b.title)
    }
    LaunchedEffect(filter, selected, query) { list.scrollToItem(0) }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            TextButton(nav::scan) { Text("악보 촬영") }
            TextButton({ create = "종이 악보" }) { Text("종이 악보 추가") }
            TextButton({ create = "교재" }) { Text("새 교재") }
        }
        OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), label = { Text("곡 이름 검색") },
            singleLine = true)
        Choices(listOf("전체", "현재 연습", "레퍼토리", "보관", "휴지통"), filter, { it }) { filter = it }
        if (filter == "휴지통") {
            Choices(listOf(30, 90, 180, 365), days, { "${it}일" }) {
                days = it
                app.practicePrefs.edit { putInt("trash_days", it) }
            }
            Caption("기간이 지난 곡도 직접 삭제하기 전까지 복원할 수 있어요.")
            TextButton({ empty = true }, enabled = expired.isNotEmpty()) { Text("기간 지난 ${expired.size}곡 정리") }
        }
        if (filter == "전체" || filter == "교재") {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                dirs.forEach { d ->
                    FilterChip(filter == "교재" && d.id == selected,
                        { app.getSheetsUseCase.selectDirectory(d.id); filter = "교재" }, { Text(d.name) })
                }
            }
        }
        Caption("총 ${visible.size}곡  ·  통과 ${visible.count { it.plan.stage == Stage.PASS }}곡")
        LazyColumn(Modifier.weight(1f), state = list, contentPadding = PaddingValues(bottom = 24.dp)) {
            items(visible, key = { it.id }) { song ->
                val p = song.plan
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.weight(1f).clickable(enabled = p.trashedAt == null) { nav.open(song.id) }
                        .padding(vertical = 14.dp)) {
                        Text(song.title, style = MaterialTheme.typography.titleSmall)
                        dirs.firstOrNull { it.id == song.sheet.directoryId }?.let { Caption("저장 폴더 · ${it.name}") }
                        Caption("${p.course.label} · ${p.stage.label} · " +
                            (if (song.pages == 0) "종이 악보" else "${song.pages}쪽") +
                            if (cloud.signed) " · ${cloud.status(song.id)}" else "")
                    }
                    if (p.trashedAt != null || p.archived) {
                        TextButton({ vm.change(song) { it.copy(trashedAt = null, archived = false) } }) { Text("복원") }
                        if (p.trashedAt != null) TextButton({ purge = song.id }) { Text("영구 삭제") }
                    } else {
                        if (song.id !in state.currentIds) IconButton({ vm.editRoutine(null, song.id) }) {
                            Icon(Icons.Default.AddCircleOutline, "${song.title} 연습 목록에 추가")
                        }
                        TextButton({ edit = song.id }) { Text("진도") }
                        IconButton({ vm.change(song) { it.copy(archived = true) } }) {
                            Icon(Icons.Default.Archive, "${song.title} 보관")
                        }
                    }
                }
                HorizontalDivider()
            }
            if (visible.isEmpty()) item { Text("해당하는 곡이 없습니다.", Modifier.padding(vertical = 24.dp)) }
        }
    }
    edit?.let { state.byId[it] }?.let { song ->
        PlanDialog(song, { edit = null }) { updated ->
            vm.change(song) { updated.copy(inRoutine = it.inRoutine, position = it.position) }
            edit = null
        }
    }
    if (empty) AlertDialog(onDismissRequest = { empty = false }, title = { Text("${days}일 지난 곡 영구 삭제") },
        text = { Text("검색과 관계없이 휴지통의 ${expired.size}곡과 모든 연습 기록이 사라져요. 되돌릴 수 없어요.") },
        confirmButton = { TextButton({ expired.forEach { vm.purge(it.id) }; empty = false }) { Text("영구 삭제") } },
        dismissButton = { TextButton({ empty = false }) { Text("취소") } })
    purge?.let { id ->
        AlertDialog(onDismissRequest = { purge = null }, title = { Text("영구 삭제") },
            text = { Text("${state.byId[id]?.title}의 악보, 필기, 연습 기록, 녹음이 삭제됩니다. 이 작업은 되돌릴 수 없습니다.") },
            confirmButton = { TextButton({ vm.purge(id); purge = null }) { Text("영구 삭제") } },
            dismissButton = { TextButton({ purge = null }) { Text("취소") } })
    }
    if (create.isNotBlank()) {
        var name by rememberSaveable { mutableStateOf("") }
        var chosenFolder by rememberSaveable { mutableStateOf<Long?>(null) }
        val folder = dirs.firstOrNull { it.id == chosenFolder } ?: dirs.suggestNewSheetFolder(selected)
        AlertDialog(onDismissRequest = { create = "" }, title = { Text("$create 추가") },
            text = { Column {
                OutlinedTextField(name, { name = it }, label = { Text("이름") }, singleLine = true)
                if (create != "교재") {
                    Caption(folder?.let { "저장 위치 · ${it.name}" } ?: "저장 위치를 선택하세요")
                    Choices(dirs, folder, { it.name }) { chosenFolder = it.id }
                    Caption("이미지 없이 연습을 시작하고 나중에 촬영할 수 있어요.")
                }
            } },
            confirmButton = { TextButton({
                if (create == "교재") { vm.newDirectory(name); filter = "교재" }
                else folder?.let { vm.addPaper(name, it.id, nav::open) }
                create = ""
            }, enabled = name.isNotBlank() && (create == "교재" || folder != null)) { Text("추가") } },
            dismissButton = { TextButton({ create = "" }) { Text("취소") } })
    }
}
