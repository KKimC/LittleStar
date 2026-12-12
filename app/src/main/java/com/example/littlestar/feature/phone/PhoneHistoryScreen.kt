package com.example.littlestar.feature.phone

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.littlestar.core.design.components.PianoCard
import com.example.littlestar.core.design.components.PianoTopBar
import com.example.littlestar.core.design.theme.Dimens
import com.example.littlestar.core.util.formatDate
import com.example.littlestar.core.util.formatPracticeTime
import com.example.littlestar.core.util.formatTime
import com.example.littlestar.di.LocalAppContainer
import com.example.littlestar.domain.model.PracticeSession

/**
 * 휴대폰 모드의 연습 기록 조회 화면.
 * 완료된 연습 세션을 날짜별로 묶어 보여주고, 개별 삭제할 수 있다.
 */
@Composable
fun PhoneHistoryScreen(onBack: () -> Unit) {
    val container = LocalAppContainer.current
    val viewModel: PhoneHistoryViewModel = viewModel {
        PhoneHistoryViewModel(container.practiceRepository, container.sheetRepository)
    }
    val items by viewModel.items.collectAsState()
    var pendingDelete by remember { mutableStateOf<PracticeSession?>(null) }

    val totalSeconds = items.sumOf { (it.session.durationSeconds ?: 0).toLong() }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = { PianoTopBar(title = "연습 기록", onBack = onBack) },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(Dimens.ScreenPadding),
            verticalArrangement = Arrangement.spacedBy(Dimens.SectionSpacing),
        ) {
            PianoCard {
                Text(
                    text = "총 연습 시간",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(Dimens.TinySpacing))
                Text(
                    text = formatPracticeTime(totalSeconds),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(Dimens.TinySpacing))
                Text(
                    text = "총 ${items.size}회",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (items.isEmpty()) {
                Text(
                    text = "아직 연습 기록이 없습니다.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                items
                    .groupBy { formatDate(it.session.startedAt) }
                    .forEach { (date, dayItems) ->
                        Column(verticalArrangement = Arrangement.spacedBy(Dimens.SmallSpacing)) {
                            Text(
                                text = date,
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            PianoCard {
                                dayItems.forEachIndexed { index, item ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = item.sheetTitle,
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurface,
                                            )
                                            Text(
                                                text = listOfNotNull(
                                                formatTime(item.session.startedAt), item.session.dailyMemo,
                                            ).joinToString(" · "),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                        Text(
                                            text = formatPracticeTime((item.session.durationSeconds ?: 0).toLong()),
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.primary,
                                        )
                                        IconButton(onClick = { pendingDelete = item.session }) {
                                            Icon(
                                                imageVector = Icons.Filled.Delete,
                                                contentDescription = "기록 삭제",
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                    if (index != dayItems.lastIndex) {
                                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                    }
                                }
                            }
                        }
                    }
            }
        }
    }

    pendingDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("이 기록을 삭제할까요?") },
            text = { Text("삭제한 연습 기록은 되돌릴 수 없습니다.") },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.deleteSession(target.id)
                    pendingDelete = null
                }) { Text("삭제") }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text("취소") }
            },
        )
    }
}
