package com.example.littlestar.feature.phone

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.littlestar.core.design.components.PianoCard
import com.example.littlestar.core.design.components.PianoTopBar
import com.example.littlestar.core.design.components.SectionTitle
import com.example.littlestar.core.design.theme.Dimens
import com.example.littlestar.core.util.formatPracticeTime
import com.example.littlestar.di.LocalAppContainer
import com.example.littlestar.domain.model.DashboardStats
import com.example.littlestar.domain.model.SheetDirectory
import com.example.littlestar.domain.model.SheetWithPractice
import com.example.littlestar.feature.library.SheetList
import com.example.littlestar.feature.metronome.MetronomeViewModel
import com.example.littlestar.feature.metronome.PhoneMetronomeCard

/**
 * 휴대폰 모드 홈 화면.
 * 연습 요약, 공유 메트로놈, 디렉토리별 악보 목록을 제공한다.
 * 종이 악보 연습을 바로 시작하거나 상세 화면에서 악보 뷰어를 열 수 있다.
 */
@Composable
fun PhoneHomeScreen(
    onOpenSettings: () -> Unit,
    onOpenSong: (Long) -> Unit,
    onOpenHistory: () -> Unit,
    onAddSheet: () -> Unit,
) {
    val container = LocalAppContainer.current
    val viewModel: PhoneHomeViewModel = viewModel {
        PhoneHomeViewModel(
            container.getDashboardStatsUseCase,
            container.getSheetsUseCase,
        )
    }
    // 홈/곡 화면이 공유하는 메트로놈 상태
    val metronomeViewModel: MetronomeViewModel = viewModel {
        MetronomeViewModel(container.metronomeController)
    }
    val stats by viewModel.stats.collectAsState()
    val library by viewModel.library.collectAsState()
    val metronome by metronomeViewModel.state.collectAsState()

    val effectiveDirectoryId = library.selectedId
    val scrollState = rememberScrollState()
    // 탭(디렉토리)을 바꾸면 목록 맨 위(1번)부터 보이도록 스크롤을 초기화한다.
    LaunchedEffect(effectiveDirectoryId) {
        scrollState.scrollTo(0)
    }

    Scaffold(
        bottomBar = { com.example.littlestar.feature.study.StudyBar() },
        containerColor = MaterialTheme.colorScheme.background,
        topBar = { PianoTopBar(title = "LittleStar", onSettings = onOpenSettings) },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onAddSheet,
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                icon = { Icon(Icons.Filled.DocumentScanner, contentDescription = null) },
                text = { Text("악보 추가") },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(scrollState)
                .padding(Dimens.ScreenPadding),
            verticalArrangement = Arrangement.spacedBy(Dimens.SectionSpacing),
        ) {
            com.example.littlestar.feature.study.TodayPlan()
            TodaySummaryCard(stats = stats, onOpenHistory = onOpenHistory)

            PhoneMetronomeCard(
                uiState = metronome,
                onTogglePlay = metronomeViewModel::toggle,
                onBpmChange = metronomeViewModel::setBpm,
            )

            library.latest?.let { latest ->
                com.example.littlestar.feature.library.RecentSheet(latest, onOpenSong)
            }
            SheetSection(
                directories = library.directories,
                selectedDirectoryId = effectiveDirectoryId,
                sheets = library.sheets,
                onSelectDirectory = viewModel::selectDirectory,
                onOpenSong = onOpenSong,
            )

            Spacer(Modifier.height(72.dp))
        }
    }
}

@Composable
private fun TodaySummaryCard(
    stats: DashboardStats?,
    onOpenHistory: () -> Unit,
) {
    PianoCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "이번 주 ${formatPracticeTime(stats?.weekSeconds ?: 0L)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onOpenHistory) { Text("연습 기록") }
        }
    }
}

@Composable
private fun SheetSection(
    directories: List<SheetDirectory>,
    selectedDirectoryId: Long?,
    sheets: List<SheetWithPractice>,
    onSelectDirectory: (Long) -> Unit,
    onOpenSong: (Long) -> Unit,
) {
    Column {
        SectionTitle("내 악보")
        Spacer(Modifier.height(Dimens.SmallSpacing))

        // 디렉토리 탭: 선택한 디렉토리의 목록만 보여준다.
        LazyRow(horizontalArrangement = Arrangement.spacedBy(Dimens.SmallSpacing)) {
            items(directories, key = { it.id }) { directory ->
                FilterChip(
                    selected = directory.id == selectedDirectoryId,
                    onClick = { onSelectDirectory(directory.id) },
                    label = { Text(directory.name) },
                )
            }
        }

        Spacer(Modifier.height(Dimens.SmallSpacing))

        if (sheets.isEmpty()) {
            Text(
                text = "이 디렉토리에 등록된 악보가 없습니다. 오른쪽 아래에서 악보를 추가해 보세요.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            SheetList(sheets = sheets, onSheetClick = onOpenSong)
        }
    }
}
