package com.example.littlestar.feature.phone

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.littlestar.core.design.components.PianoCard
import com.example.littlestar.core.design.components.PianoTopBar
import com.example.littlestar.core.design.components.SectionTitle
import com.example.littlestar.core.design.theme.Dimens
import com.example.littlestar.core.util.formatDate
import com.example.littlestar.core.util.formatDuration
import com.example.littlestar.core.util.formatPracticeTime
import com.example.littlestar.core.util.formatTime
import com.example.littlestar.feature.practice.RecordingUiState
import com.example.littlestar.feature.study.studyViewModel
import com.example.littlestar.feature.practice.RoutineBar
import com.example.littlestar.data.audio.AudioRecorder
import com.example.littlestar.di.LocalAppContainer
import com.example.littlestar.domain.model.PracticeSession
import com.example.littlestar.domain.model.PracticeSessionStatus
import com.example.littlestar.domain.model.Recording
import com.example.littlestar.feature.metronome.MetronomeViewModel
import com.example.littlestar.feature.metronome.PhoneMetronomeCard
import com.example.littlestar.feature.detail.PracticeTimerUiState
import com.example.littlestar.feature.detail.SheetDetailViewModel
import com.example.littlestar.feature.detail.SheetFolder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * 휴대폰 모드의 곡 화면.
 * 종이 악보용 연습 타이머, 녹음, 연습 기록 조회/삭제, 곡 삭제를 제공한다.
 */
@Composable
fun PhoneSongScreen(
    sheetId: Long,
    onBack: () -> Unit,
    onAppendPages: () -> Unit,
    autoStart: Boolean = false,
    routineIds: LongArray? = null,
) {
    val container = LocalAppContainer.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val viewModel: SheetDetailViewModel = viewModel {
        SheetDetailViewModel(
            sheetId,
            container.getSheetDetailUseCase,
            container.sheetRepository,
            container.practiceRepository,
            container.study,
            container.metronomeController,
            container.recordingRepository,
            container.recordingFileStorage,
            AudioRecorder(context.applicationContext),
            container.appScope,
        )
    }
    // 홈과 공유하는 메트로놈 (연습 중에도 곡 화면에서 조작 가능)
    val metronomeViewModel: MetronomeViewModel = viewModel {
        MetronomeViewModel(container.metronomeController)
    }
    val uiState by viewModel.uiState.collectAsState()
    val recordings by viewModel.recordings.collectAsState()
    val recordingUiState by viewModel.recordingUiState.collectAsState()
    androidx.compose.runtime.LaunchedEffect(recordingUiState.message) {
        recordingUiState.message?.let {
            android.widget.Toast.makeText(context, it, android.widget.Toast.LENGTH_SHORT).show()
            viewModel.consumeAudioMessage()
        }
    }
    val practiceTimer by viewModel.practiceTimer.collectAsState()
    val metronome by metronomeViewModel.state.collectAsState()
    val detail = uiState.detail
    var launched by rememberSaveable { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(autoStart, detail != null) {
        if (!launched && autoStart && detail != null) {
            launched = true
            viewModel.startPractice()
        }
    }
    androidx.compose.runtime.LaunchedEffect(sheetId, practiceTimer.isRunning) {
        if (practiceTimer.isRunning) container.rememberPage(sheetId, container.settingsRepository.lastPage(sheetId))
    }
    val nav = com.example.littlestar.feature.study.LocalStudyNav.current

    var memo by rememberSaveable(sheetId) { mutableStateOf("") }
    var showDeleteSheet by rememberSaveable { mutableStateOf(false) }
    val study by studyViewModel().state.collectAsState()
    val queue = remember(study, routineIds) { study.practiceQueue(routineIds) }
    val position = queue.indexOfFirst { it.id == sheetId }
    var switching by remember { mutableStateOf(false) }
    fun switchTo(index: Int) {
        val song = queue.getOrNull(index) ?: return
        if (switching) return
        switching = true
        scope.launch(Dispatchers.Main.immediate) {
            if (recordingUiState.isRecording) viewModel.stopRecording()
            if (practiceTimer.isRunning) viewModel.stopPractice(memo)
            container.metronomeController.stop()
            nav.switchPaperSong(song.id, routineIds)
        }
    }

    // 연습 중 뒤로 가면 세션을 저장하고 나간다.
    fun handleBack() {
        if (switching) return
        if (practiceTimer.isRunning) {
            switching = true
            scope.launch(Dispatchers.Main.immediate) {
                if (recordingUiState.isRecording) viewModel.stopRecording()
                viewModel.stopPractice(memo)
                onBack()
            }
        } else {
            onBack()
        }
    }

    BackHandler(onBack = ::handleBack)

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Column {
                PianoTopBar(title = "곡 상세", onBack = ::handleBack)
                if (routineIds != null && practiceTimer.isRunning && position >= 0) {
                    RoutineBar(queue, position, study.roundSeconds[sheetId] ?: 0L,
                        practiceTimer.elapsedSeconds, visible = true, enabled = !switching,
                        next = { switchTo(position + 1) }, finish = ::handleBack)
                }
            }
        },
    ) { innerPadding ->
        if (detail == null) {
            Text(
                text = "곡 정보를 찾을 수 없습니다.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(innerPadding).padding(Dimens.ScreenPadding),
            )
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .verticalScroll(rememberScrollState())
                    .padding(Dimens.ScreenPadding),
                verticalArrangement = Arrangement.spacedBy(Dimens.SectionSpacing),
            ) {
                SongHeader(
                    title = detail.sheet.title,
                    folder = { SheetFolder(detail.sheet, viewModel) },
                    composer = detail.sheet.composer,
                    totalSeconds = detail.practiceSessions.sumOf { (it.durationSeconds ?: 0).toLong() },
                )

                if (!detail.sheet.lessonNote.isNullOrBlank()) {
                    PianoCard {
                        SectionTitle("레슨 노트")
                        Spacer(Modifier.height(Dimens.SmallSpacing))
                        Text(
                            text = detail.sheet.lessonNote,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }

                if (detail.pages.isNotEmpty()) {
                    com.example.littlestar.feature.detail.SectionPages(
                        detail.pages, container.sheetFileStorage,
                    )
                }
                OutlinedButton(
                    onClick = onAppendPages,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("페이지 추가")
                }

                if (detail.pages.isNotEmpty()) {
                    OutlinedButton({
                        container.metronomeController.stop()
                        nav.read(sheetId)
                    }, Modifier.fillMaxWidth(), enabled = !practiceTimer.isRunning && !recordingUiState.isRecording) {
                        Text(if (practiceTimer.isRunning || recordingUiState.isRecording) "연습과 녹음 종료 후 전체 화면 보기" else "전체 화면 악보 보기")
                    }
                }
                if (practiceTimer.isRunning) com.example.littlestar.feature.practice.RecordControls(viewModel.clock)
                if (practiceTimer.isRunning) androidx.compose.material3.OutlinedTextField(
                    memo, { memo = it }, Modifier.fillMaxWidth(), label = { Text("연습 메모") },
                )
                PracticeTimerCard(
                    clock = viewModel.clock,
                    timer = practiceTimer,
                    onStart = viewModel::startPractice,
                    onStop = { scope.launch(Dispatchers.Main.immediate) { viewModel.stopPractice(memo); memo = "" } },
                )

                if (position >= 0 && queue.size > 1) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically) {
                        TextButton({ switchTo(position - 1) }, enabled = !switching && position > 0) { Text("이전 곡") }
                        Text("${position + 1} / ${queue.size}곡")
                        if (routineIds == null || !practiceTimer.isRunning) {
                            TextButton({ switchTo(position + 1) }, enabled = !switching && position < queue.lastIndex) { Text("다음 곡") }
                        } else Spacer(Modifier.width(72.dp))
                    }
                }

                PhoneMetronomeCard(
                    uiState = metronome,
                    onTogglePlay = viewModel::toggleBeat,
                    onBpmChange = viewModel::setBpm,
                )

                com.example.littlestar.feature.study.SongPlanCard(sheetId, viewModel::applyPlanBpm, practiceTimer.isRunning || recordingUiState.isRecording)
                RecordingSection(
                    recordings = recordings,
                    uiState = recordingUiState,
                    onStartRecording = viewModel::startRecording,
                    onStopRecording = viewModel::stopRecording,
                    onTogglePlayback = viewModel::togglePlayback,
                    onDeleteRecording = viewModel::deleteRecording,
                )

                RecordsSection(
                    // 진행 중(RUNNING)인 세션은 목록에 0분으로 보이지 않도록 제외한다.
                    sessions = detail.practiceSessions.filter {
                        it.status == PracticeSessionStatus.COMPLETED
                    },
                    onDeleteSession = viewModel::deleteSession,
                )

                OutlinedButton(
                    onClick = { showDeleteSheet = true },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Filled.Delete, contentDescription = null)
                    Spacer(Modifier.width(Dimens.SmallSpacing))
                    Text("곡 삭제")
                }
            }
        }
    }

    if (showDeleteSheet) {
        AlertDialog(
            onDismissRequest = { showDeleteSheet = false },
            title = { Text("곡 삭제") },
            text = { Text("곡과 연결된 기록을 휴지통으로 옮깁니다. 악보 탭에서 복원할 수 있어요.") },
            confirmButton = {
                TextButton(onClick = {
                    showDeleteSheet = false
                    scope.launch(Dispatchers.Main.immediate) {
                        if (practiceTimer.isRunning) viewModel.stopPractice(memo)
                        viewModel.deleteSheet()
                        onBack()
                    }
                }) { Text("삭제") }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteSheet = false }) { Text("취소") }
            },
        )
    }
}

@Composable
private fun SongHeader(
    title: String,
    composer: String?,
    folder: @Composable () -> Unit,
    totalSeconds: Long,
) {
    Column {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
        )
        folder()
        composer?.let {
            Spacer(Modifier.height(2.dp))
            Text(
                text = it,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(Dimens.SmallSpacing))
        Text(
            text = "누적 연습 ${formatPracticeTime(totalSeconds)}",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

@Composable
private fun PracticeTimerCard(
    clock: com.example.littlestar.feature.practice.PracticeClock,
    timer: PracticeTimerUiState,
    onStart: () -> Unit,
    onStop: () -> Unit,
) {
    PianoCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (timer.isRunning) "연습 중" else "연습 시간",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (timer.isRunning) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
                Spacer(Modifier.height(Dimens.TinySpacing))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(formatDuration(timer.elapsedSeconds), style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface)
                    if (timer.isRunning) com.example.littlestar.feature.lake.TimerStar(clock)
                }
            }
            if (timer.isRunning) {
                OutlinedButton(onClick = onStop) {
                    Icon(Icons.Filled.Stop, contentDescription = null)
                    Spacer(Modifier.width(Dimens.SmallSpacing))
                    Text("종료")
                }
            } else {
                Button(onClick = onStart) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null)
                    Spacer(Modifier.width(Dimens.SmallSpacing))
                    Text("시작")
                }
            }
        }
    }
}

@Composable
private fun RecordingSection(
    recordings: List<Recording>,
    uiState: RecordingUiState,
    onStartRecording: () -> Unit,
    onStopRecording: () -> Unit,
    onTogglePlayback: (Recording) -> Unit,
    onDeleteRecording: (Recording) -> Unit,
) {
    val context = LocalContext.current
    var pendingDelete by remember { mutableStateOf<Recording?>(null) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) onStartRecording()
        else android.widget.Toast.makeText(context, "녹음하려면 마이크 권한이 필요합니다.", android.widget.Toast.LENGTH_SHORT).show()
    }

    fun requestStart() {
        val hasPermission = ContextCompat.checkSelfPermission(
            context, Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (hasPermission) {
            onStartRecording()
        } else {
            permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    Column {
        SectionTitle("녹음")
        Spacer(Modifier.height(Dimens.SmallSpacing))

        if (uiState.isRecording) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PianoCard(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Dimens.SmallSpacing),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Mic,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = "녹음 중 ${formatDuration(uiState.recordingElapsedSeconds)}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
                Spacer(Modifier.width(Dimens.SmallSpacing))
                IconButton(
                    onClick = onStopRecording,
                    modifier = Modifier
                        .clip(MaterialTheme.shapes.medium)
                        .background(MaterialTheme.colorScheme.primary),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Stop,
                        contentDescription = "녹음 중지",
                        tint = MaterialTheme.colorScheme.onPrimary,
                    )
                }
            }
        } else {
            Button(
                onClick = { requestStart() },
                modifier = Modifier.fillMaxWidth().height(48.dp),
            ) {
                Icon(Icons.Filled.Mic, contentDescription = null)
                Spacer(Modifier.width(Dimens.SmallSpacing))
                Text("녹음 시작")
            }
        }

        Spacer(Modifier.height(Dimens.SmallSpacing))

        if (recordings.isEmpty()) {
            Text(
                text = "아직 녹음이 없습니다.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            PianoCard {
                recordings.forEachIndexed { index, recording ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(onClick = { onTogglePlayback(recording) }) {
                            val isPlaying = uiState.playingRecordingId == recording.id
                            Icon(
                                imageVector = if (isPlaying) Icons.Filled.Stop else Icons.Filled.PlayArrow,
                                contentDescription = if (isPlaying) "재생 중지" else "재생",
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                        Spacer(Modifier.width(Dimens.SmallSpacing))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = formatDate(recording.createdAt),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = formatTime(recording.createdAt),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text(
                            text = formatDuration(recording.durationSeconds.toLong()),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        IconButton(onClick = { pendingDelete = recording }) {
                            Icon(
                                imageVector = Icons.Filled.Delete,
                                contentDescription = "녹음 삭제",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (index != recordings.lastIndex) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                }
            }
        }
    }

    pendingDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("이 녹음을 삭제할까요?") },
            text = { Text("삭제한 녹음은 되돌릴 수 없습니다.") },
            confirmButton = {
                TextButton(onClick = {
                    onDeleteRecording(target)
                    pendingDelete = null
                }) { Text("삭제") }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text("취소") }
            },
        )
    }
}

@Composable
private fun RecordsSection(
    sessions: List<PracticeSession>,
    onDeleteSession: (Long) -> Unit,
) {
    var pendingDelete by remember { mutableStateOf<PracticeSession?>(null) }

    Column {
        SectionTitle("연습 기록")
        Spacer(Modifier.height(Dimens.SmallSpacing))
        if (sessions.isEmpty()) {
            Text(
                text = "아직 연습 기록이 없습니다.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            PianoCard {
                sessions.forEachIndexed { index, session ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = formatDate(session.startedAt),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = listOfNotNull(
                                formatTime(session.startedAt), session.dailyMemo,
                            ).joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text(
                            text = formatPracticeTime((session.durationSeconds ?: 0).toLong()),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        IconButton(onClick = { pendingDelete = session }) {
                            Icon(
                                imageVector = Icons.Filled.Delete,
                                contentDescription = "기록 삭제",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (index != sessions.lastIndex) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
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
                    onDeleteSession(target.id)
                    pendingDelete = null
                }) { Text("삭제") }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text("취소") }
            },
        )
    }
}
