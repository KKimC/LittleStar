package com.example.littlestar.feature.dashboard

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.littlestar.core.design.components.SectionTitle
import com.example.littlestar.core.util.isWideLayout
import com.example.littlestar.domain.model.SheetDirectory
import com.example.littlestar.domain.model.Stage
import com.example.littlestar.feature.library.RecentSheet
import com.example.littlestar.feature.library.SheetList
import com.example.littlestar.feature.library.SheetRow
import com.example.littlestar.feature.study.studyViewModel

@Composable
internal fun HomeLibrary(
    uiState: DashboardUiState,
    onDirectory: (SheetDirectory) -> Unit,
    add: () -> Unit,
    sort: (SheetSortOrder) -> Unit,
    open: (Long) -> Unit,
) {
    val wide = isWideLayout()
    Surface(
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = if (wide) Modifier.fillMaxSize() else Modifier.fillMaxWidth(),
    ) {
        Column {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically) {
                SectionTitle("악보 보관함", Modifier.weight(1f))
                SheetSortOrder.entries.forEach { order ->
                    FilterChip(uiState.sortOrder == order, { sort(order) },
                        { Text(if (order == SheetSortOrder.NAME) "이름순" else "최신순") },
                        modifier = Modifier.padding(start = 6.dp))
                }
            }
            HorizontalDivider()
            if (wide) {
                Row(Modifier.fillMaxSize()) {
                    BookRail(uiState, onDirectory, add, Modifier.fillMaxWidth(.32f))
                    VerticalDivider()
                    // 폴더는 그대로 두고 해당 교재의 악보만 스크롤한다.
                    val list = rememberLazyListState()
                    LaunchedEffect(uiState.selectedDirectoryId, uiState.sortOrder) { list.scrollToItem(0) }
                    LazyColumn(Modifier.weight(1f), state = list, contentPadding = PaddingValues(14.dp)) {
                        uiState.latest?.let { recent -> item { RecentSheet(recent, open) } }
                        if (uiState.sheets.isEmpty()) item { EmptyFolder() }
                        items(uiState.sheets, key = { it.sheet.id }) { row ->
                            SheetRow(row) { open(row.sheet.id) }
                            HorizontalDivider()
                        }
                    }
                }
            } else {
                Column(Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
                    val list = rememberLazyListState()
                    LaunchedEffect(uiState.selectedDirectoryId) {
                        val index = uiState.directories.indexOfFirst { it.id == uiState.selectedDirectoryId }
                        if (index >= 0 && list.layoutInfo.visibleItemsInfo.none { it.index == index }) list.scrollToItem(index)
                    }
                    LazyRow(state = list, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(uiState.directories, key = { it.id }) { folder ->
                            val selected = folder.id == uiState.selectedDirectoryId
                            FilterChip(selected, { onDirectory(folder) }, { Text(folder.name) },
                                trailingIcon = if (selected) { { Text("⋯") } } else null)
                        }
                        item { TextButton(add) { Text("+ 새 폴더") } }
                    }
                    uiState.latest?.let { RecentSheet(it, open) }
                    if (uiState.sheets.isEmpty()) EmptyFolder()
                    SheetList(uiState.sheets, open)
                }
            }
        }
    }
}

@Composable
private fun EmptyFolder() {
    Text("이 폴더에는 아직 악보가 없어요.", Modifier.padding(vertical = 24.dp),
        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun BookRail(
    uiState: DashboardUiState,
    onDirectory: (SheetDirectory) -> Unit,
    add: () -> Unit,
    modifier: Modifier,
) {
    val study by studyViewModel().state.collectAsState()
    val grouped = remember(study.songs) { study.songs.filter { it.plan.visible }.groupBy { it.sheet.directoryId } }
    val colors = MaterialTheme.colorScheme
    Surface(color = colors.surface, modifier = modifier) {
        val rail = rememberLazyListState()
        LaunchedEffect(uiState.selectedDirectoryId) {
            val index = uiState.directories.indexOfFirst { it.id == uiState.selectedDirectoryId }
            if (index >= 0 && rail.layoutInfo.visibleItemsInfo.none { it.index == index }) rail.scrollToItem(index)
        }
        LazyColumn(Modifier.fillMaxHeight(), state = rail, contentPadding = PaddingValues(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(uiState.directories, key = { it.id }) { folder ->
                val selected = folder.id == uiState.selectedDirectoryId
                val songs = grouped[folder.id].orEmpty()
                val passed = songs.count { it.plan.stage == Stage.PASS || it.plan.stage == Stage.KEEP }
                Surface(
                    selected = selected, onClick = { onDirectory(folder) },
                    shape = MaterialTheme.shapes.medium,
                    color = if (selected) colors.primaryContainer else colors.surface,
                    contentColor = if (selected) colors.onPrimaryContainer else colors.onSurface,
                ) {
                    Column(Modifier.fillMaxWidth().padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(if (selected) Icons.Filled.Folder else Icons.Outlined.Folder,
                                null, Modifier.size(21.dp), tint = colors.primary)
                            Spacer(Modifier.weight(1f))
                            if (selected) Icon(Icons.Default.MoreHoriz, "폴더 관리", Modifier.size(20.dp))
                        }
                        Text(folder.name, Modifier.padding(top = 7.dp), style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold)
                        Text(if (songs.isEmpty()) "비어 있음" else "통과 $passed / ${songs.size}곡",
                            Modifier.padding(top = 2.dp), style = MaterialTheme.typography.bodySmall)
                        if (songs.isNotEmpty()) {
                            LinearProgressIndicator(progress = { passed.toFloat() / songs.size },
                                modifier = Modifier.padding(top = 9.dp).height(4.dp).fillMaxWidth(),
                                trackColor = colors.primary.copy(alpha = .14f), drawStopIndicator = {})
                        }
                    }
                }
            }
            item {
                TextButton(onClick = add, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Default.Add, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("새 폴더")
                }
            }
        }
    }
}
