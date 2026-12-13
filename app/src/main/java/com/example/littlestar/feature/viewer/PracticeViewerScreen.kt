package com.example.littlestar.feature.viewer

import androidx.core.content.edit
import androidx.activity.compose.BackHandler
import android.view.KeyEvent
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.CompositionLocalProvider
import com.example.littlestar.core.util.AppDiagnostics.Event
import com.example.littlestar.core.util.AppDiagnostics.Layout as ScoreLayout
import android.Manifest
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Bitmap
import com.example.littlestar.data.storage.SheetImages
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.lazy.rememberLazyListState
import com.example.littlestar.feature.study.LocalStudyNav
import com.example.littlestar.feature.study.studyViewModel
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.input.pointer.PointerEventPass
import kotlinx.coroutines.flow.collectLatest
import com.example.littlestar.core.util.AppDiagnostics
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.littlestar.core.design.components.PianoCard
import com.example.littlestar.core.design.components.PianoTopBar
import com.example.littlestar.core.design.components.ZoomableBox
import com.example.littlestar.core.design.theme.Dimens
import com.example.littlestar.core.util.formatDuration
import com.example.littlestar.core.util.WindowSizeClass
import com.example.littlestar.core.util.rememberWindowSizeClass
import com.example.littlestar.feature.practice.RoutineBar
import com.example.littlestar.data.audio.AudioRecorder
import com.example.littlestar.data.audio.MetronomePlayer
import com.example.littlestar.data.storage.InkStorage
import com.example.littlestar.data.storage.SheetFileStorage
import com.example.littlestar.di.LocalAppContainer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 연습 뷰어 화면.
 * 악보를 한 페이지씩 좌우로 넘기며, 시작 버튼을 누르면 연습 시간을 측정한다.
 * 연습이 끝나면 실제 연습 세션으로 저장된다.
 * 확대하면 한 손가락으로 악보 안에서 이동하고 축소하면 다시 쪽을 넘긴다.
 */
@Composable
fun PracticeViewerScreen(
    sheetId: Long,
    onBack: () -> Unit,
    autoStart: Boolean = false,
    routineIds: LongArray? = null,
) {
    val container = LocalAppContainer.current
    val context = LocalContext.current
    val viewModel: PracticeViewerViewModel = viewModel {
        PracticeViewerViewModel(
            sheetId,
            container.getSheetDetailUseCase,
            container.practiceRepository,
            container.recordingRepository,
            container.recordingFileStorage,
            AudioRecorder(context.applicationContext),
            container.appScope,
            MetronomePlayer(),
            container.study,
        )
    }
    val uiState by viewModel.uiState.collectAsState()
    val recordingUiState by viewModel.recordingUiState.collectAsState()
    androidx.compose.runtime.LaunchedEffect(recordingUiState.message) {
        recordingUiState.message?.let {
            android.widget.Toast.makeText(context, it, android.widget.Toast.LENGTH_SHORT).show()
            viewModel.consumeAudioMessage()
        }
    }
    val metronomeUiState by viewModel.metronomeUiState.collectAsState()

    val settings = container.settingsRepository
    val nav = LocalStudyNav.current
    val study by studyViewModel().state.collectAsState()
    val queue = remember(study, routineIds) { study.practiceQueue(routineIds) }
    val position = queue.indexOfFirst { it.id == sheetId }
    var mode by rememberSaveable { mutableStateOf(
        ReadingMode.entries.find { it.name == settings.viewerMode() } ?: ReadingMode.AUTO
    ) }
    var choose by rememberSaveable { mutableStateOf(false) }
    var tools by rememberSaveable(sheetId) { mutableStateOf(false) }
    var speed by rememberSaveable(sheetId) { mutableIntStateOf(0) }
    var first by rememberSaveable(sheetId) { mutableIntStateOf(0) }
    var last by rememberSaveable(sheetId) { mutableIntStateOf(0) }
    var layer by rememberSaveable(sheetId) { mutableIntStateOf(0) }
    var mask by rememberSaveable(sheetId) { mutableIntStateOf(7) }
    val range = if (first in 1..last && last <= uiState.pages.size) first..last else null
    val loop = range?.let { it.first - 1..it.last - 1 }
    val continuous = mode == ReadingMode.SCROLL && uiState.pages.isNotEmpty()
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val twoPageMode = range == null && (mode == ReadingMode.AUTO || mode == ReadingMode.SPREAD) &&
        landscape && uiState.pages.size > 1
    val spreadCount = if (twoPageMode) (uiState.pageCount + 1) / 2 else uiState.pageCount
    val effectiveInkEnabled = uiState.inkEnabled && !twoPageMode && !continuous
    var currentSheetPage by rememberSaveable(sheetId) { mutableIntStateOf(settings.lastPage(sheetId)) }
    LaunchedEffect(sheetId, currentSheetPage, uiState.pages.size) {
        if (currentSheetPage in uiState.pages.indices) {
            delay(700)
            container.rememberPage(sheetId, currentSheetPage)
        }
    }
    val pagerState = rememberPagerState(pageCount = { spreadCount })
    val listState = rememberLazyListState()
    val current = if (continuous) currentSheetPage else pagerState.currentPage

    // 모드 전환과 회전 때 이전 화면의 쪽 번호를 먼저 복원하고 실제 이동을 기록한다.
    LaunchedEffect(twoPageMode, continuous, uiState.pages.size, loop) {
        if (uiState.pages.isEmpty()) return@LaunchedEffect
        currentSheetPage = currentSheetPage.coerceIn(0, uiState.pages.lastIndex)
        if (loop != null && currentSheetPage !in loop) currentSheetPage = loop.first
        val step = if (twoPageMode) 2 else 1
        if (continuous) listState.scrollToItem(currentSheetPage)
        else pagerState.scrollToPage(currentSheetPage / step)
        snapshotFlow {
            if (!continuous) pagerState.settledPage
            else if (!listState.isScrollInProgress && speed == 0) currentSheetPage
            else {
                val info = listState.layoutInfo
                val middle = (info.viewportStartOffset + info.viewportEndOffset) / 2
                when {
                    !listState.canScrollForward -> uiState.pages.lastIndex
                    !listState.canScrollBackward -> 0
                    else -> info.visibleItemsInfo.firstOrNull { it.offset + it.size > middle }?.index
                        ?: listState.firstVisibleItemIndex
                }
            }
        }.collect { index ->
            if (loop != null && index !in loop) {
                val target = turnPage(index, loop)
                if (continuous) listState.scrollToItem(target) else pagerState.scrollToPage(target)
                currentSheetPage = target
            } else if (currentSheetPage / step != index && index in 0 until spreadCount) {
                currentSheetPage = index * step
                container.rememberPage(sheetId, currentSheetPage)
            }
        }
    }
    val diagnostics = container.diagnostics
    LaunchedEffect(sheetId, continuous, twoPageMode, listState, pagerState) {
        var moving = false
        snapshotFlow {
            if (continuous) listState.isScrollInProgress else pagerState.isScrollInProgress
        }.collectLatest { scrolling ->
            if (scrolling) {
                moving = true
                diagnostics.gesture(Event.SCROLL_START, currentSheetPage + 1)
                // 프레임마다 오프셋을 구독하지 않고 상세 모드일 때만 0.5초에 한 번 조회한다.
                if (continuous && diagnostics.detailed()) withContext(Dispatchers.Main.immediate) {
                    // 화면 애니메이션 시계와 독립적으로 실제 경과 시간을 사용한다.
                    while (diagnostics.detailed()) {
                        delay(500)
                        if (listState.isScrollInProgress) {
                            diagnostics.gesture(Event.SCROLL_SAMPLE, listState.firstVisibleItemIndex + 1,
                                offset = listState.firstVisibleItemScrollOffset)
                        }
                    }
                }
            } else if (moving) {
                moving = false
                diagnostics.gesture(Event.SCROLL_END, currentSheetPage + 1)
            }
        }
    }
    val scope = rememberCoroutineScope()
    var showMemoDialog by rememberSaveable { mutableStateOf(false) }
    var showExitDialog by rememberSaveable { mutableStateOf(false) }
    var showLessonNote by rememberSaveable { mutableStateOf(false) }
    var inkClearSignal by rememberSaveable { mutableIntStateOf(0) }
    var inkUndoSignal by rememberSaveable { mutableIntStateOf(0) }
    var controlsVisible by rememberSaveable { mutableStateOf(false) }

    val layout = when {
        uiState.pages.isEmpty() -> ScoreLayout.PAPER
        continuous -> ScoreLayout.SCROLL
        twoPageMode -> ScoreLayout.SPREAD
        else -> ScoreLayout.SINGLE
    }
    fun trace(event: Event, index: Int = currentSheetPage) {
        container.diagnostics.record(sheetId, event, layout,
            if (uiState.pages.isEmpty()) 0 else index + 1, uiState.pages.size,
            landscape, uiState.isRunning, controlsVisible, effectiveInkEnabled)
    }
    LaunchedEffect(sheetId, uiState.title, layout, landscape, currentSheetPage, uiState.pages.size,
        uiState.isRunning, controlsVisible, effectiveInkEnabled) {
        if (uiState.title.isNotBlank()) trace(Event.VIEW)
    }
    fun toggleMenu() {
        controlsVisible = !controlsVisible
        trace(Event.TAP_MENU)
    }

    // 사진 없이 종이 악보로 연습하면 타이머를 바로 보여 준다.
    LaunchedEffect(uiState.title, uiState.pages.isEmpty()) {
        if (uiState.title.isNotBlank() && uiState.pages.isEmpty()) controlsVisible = true
    }

    // 연습 시작 버튼으로 진입하면 자동으로 연습을 시작한다.
    var started by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (autoStart && !started) {
            started = true
            viewModel.startPractice()
        }
    }

    // 컨트롤이 보이는 상태에서 연습/녹음/필기 중이 아니라면 일정 시간 뒤 자동으로 숨긴다.
    LaunchedEffect(controlsVisible, uiState.isRunning, recordingUiState.isRecording, effectiveInkEnabled, choose, tools, uiState.pages.isEmpty()) {
        if (uiState.pages.isNotEmpty() && controlsVisible && !uiState.isRunning && !recordingUiState.isRecording && !effectiveInkEnabled && !choose && !tools) {
            delay(4_000)
            controlsVisible = false
        }
    }

    fun goToSpread(request: Int) {
        val index = turnPage(request, loop)
        if (index in 0 until spreadCount) {
            scope.launch {
                if (continuous) {
                    listState.animateScrollToItem(index)
                    currentSheetPage = index
                    container.rememberPage(sheetId, index)
                }
                else pagerState.animateScrollToPage(index)
            }
        } else trace(Event.TURN_BLOCKED)
    }

    // 시스템 바는 MainActivity에서 앱 전체에 대해 숨김 처리한다.
    // 여기서는 화면을 벗어날 때 복원만 담당한다.

    var switching by remember { mutableStateOf(false) }
    fun requestExit() {
        if (switching) return
        if (uiState.isRunning) {
            showExitDialog = true
        } else {
            onBack()
        }
    }

    fun switchSong(index: Int) {
        val song = queue.getOrNull(index) ?: return
        if (switching) return
        switching = true
        scope.launch(Dispatchers.Main.immediate) {
            if (recordingUiState.isRecording) viewModel.stopRecording()
            if (uiState.isRunning) viewModel.stopPractice()
            nav.switchSong(song.id, routineIds)
        }
    }
    fun finishRoutine() {
        if (switching) return
        switching = true
        scope.launch(Dispatchers.Main.immediate) {
            if (recordingUiState.isRecording) viewModel.stopRecording()
            viewModel.stopPractice()
            onBack()
        }
    }
    if (choose) ModeChooser(mode, { value ->
        if (uiState.inkEnabled) viewModel.toggleInk()
        if (value != ReadingMode.SCROLL) speed = 0
        if (value == ReadingMode.SPREAD || value == ReadingMode.AUTO) first = 0
        mode = value
        settings.setViewerMode(value.name)
        choose = false
    }, { choose = false })
    val focus = remember { FocusRequester() }
    LaunchedEffect(tools, choose, showMemoDialog, showExitDialog) {
        if (!tools && !choose && !showMemoDialog && !showExitDialog) focus.requestFocus()
    }
    val density = LocalDensity.current.density
    val obscured = tools || choose || showMemoDialog || showExitDialog || showLessonNote
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current
    LaunchedEffect(speed, continuous, obscured, loop, lifecycle) {
        if (speed == 0 || !continuous || obscured) return@LaunchedEffect
        lifecycle.lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) {
            while (speed > 0) {
                delay(32)
                if (listState.isScrollInProgress) continue
                val end = loop?.last?.let { index ->
                    val info = listState.layoutInfo
                    info.visibleItemsInfo.firstOrNull { it.index == index }?.let {
                        it.offset + it.size <= info.viewportEndOffset
                    }
                } == true
                if (listState.layoutInfo.visibleItemsInfo.isEmpty()) continue
                if (end || !listState.canScrollForward) {
                    if (loop != null) {
                        listState.scrollToItem(loop.first)
                        currentSheetPage = loop.first
                    } else speed = 0
                } else {
                    listState.scrollBy(speed * density * 0.032f)
                }
            }
        }
    }
    if (tools) uiState.pages.getOrNull(currentSheetPage)?.let { page ->
        ScoreTools(page, currentSheetPage + 1, uiState.pages.size, study.exercises, Layers(layer, mask),
            changeLayers = { layer = it.active; mask = it.mask },
            range = range, repeat = { pages ->
                first = pages?.first ?: 0
                last = pages?.last ?: 0
                if (pages != null) {
                    if (pages == range) goToSpread(first - 1)
                    currentSheetPage = first - 1
                    if (!continuous) mode = ReadingMode.SINGLE
                }
                tools = false
            },
            speed = speed, scroll = {
                if (uiState.inkEnabled) viewModel.toggleInk()
                speed = it
                mode = ReadingMode.SCROLL
                tools = false
                if (it > 0) controlsVisible = false
            },
            jump = { target ->
                if (range != null && target !in range) first = 0
                currentSheetPage = target - 1
                if (continuous) scope.launch { listState.scrollToItem(target - 1) }
                else scope.launch { pagerState.scrollToPage((target - 1) / if (twoPageMode) 2 else 1) }
                tools = false
            }, dismiss = { tools = false })
    }
    BackHandler(onBack = ::requestExit)

    Scaffold(
        modifier = Modifier.onPreviewKeyEvent { key ->
            val event = key.nativeKeyEvent
            val step = when (event.keyCode) {
                KeyEvent.KEYCODE_PAGE_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_DOWN -> 1
                KeyEvent.KEYCODE_PAGE_UP, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_UP -> -1
                else -> 0
            }
            if (step == 0 || obscured || uiState.pages.isEmpty()) false else {
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) goToSpread(current + step)
                true
            }
        }.focusRequester(focus).focusable(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            AnimatedVisibility(visible = controlsVisible) {
                PianoTopBar(title = uiState.title.ifBlank { "연습" }, onBack = ::requestExit,
                    action = {
                        if (uiState.pages.isNotEmpty()) TextButton({ tools = true }) {
                            Text(if (speed > 0) "스크롤 $speed" else "악보 도구")
                        }
                    })
            }
        },
    ) { innerPadding ->
        val immersive = !controlsVisible
        Box(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(horizontal = if (immersive) 0.dp else Dimens.ScreenPadding),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .then(if (effectiveInkEnabled) Modifier else Modifier.observeScoreTouches(diagnostics)),
                ) {
                    CompositionLocalProvider(LocalLayers provides Layers(layer, mask)) {
                        if (continuous) ContinuousPages(uiState.pages, listState) { tapped ->
                            if (speed > 0) speed = 0
                            if (tapped != null) {
                                currentSheetPage = tapped
                                container.rememberPage(sheetId, tapped)
                            }
                            toggleMenu()
                        }
                        else HorizontalPager(
                            state = pagerState,
                            userScrollEnabled = !effectiveInkEnabled,
                            modifier = Modifier.fillMaxSize(),
                        ) { spread ->
                            // 두 쪽 사이와 마지막 빈 반쪽도 같은 악보 화면에 속한다.
                            val columns = if (twoPageMode) 2 else 1
                            Row(Modifier.fillMaxSize().scoreTaps(!effectiveInkEnabled) { x ->
                                val edge = 1f / (3 * columns)
                                when {
                                    x < edge -> {
                                        trace(Event.TAP_PREVIOUS)
                                        goToSpread(spread - 1)
                                    }
                                    x > 1f - edge -> {
                                        trace(Event.TAP_NEXT)
                                        goToSpread(spread + 1)
                                    }
                                    else -> toggleMenu()
                                }
                            }) {
                                repeat(columns) { column ->
                                    val index = spread * columns + column
                                    val page = uiState.pages.getOrNull(index)
                                    if (column > 0 && page == null) {
                                        Spacer(Modifier.weight(1f))
                                    } else SheetPageContent(
                                        sheetId = sheetId,
                                        filePath = page?.filePath,
                                        pageNumber = index + 1,
                                        pageOrder = page?.pageOrder ?: (index + 1),
                                        storage = container.sheetFileStorage,
                                        inkStorage = container.inkStorage,
                                        inkEnabled = effectiveInkEnabled && spread == pagerState.currentPage,
                                        inkBrushType = uiState.inkBrushType,
                                        inkColor = uiState.inkColor,
                                        inkSize = uiState.inkSize,
                                        inkClearSignal = inkClearSignal,
                                        inkUndoSignal = inkUndoSignal,
                                        saveScope = container.appScope,
                                        modifier = Modifier.weight(1f),
                                        fullWidth = twoPageMode,
                                        immersive = immersive,
                                    )
                                }
                            }
                        }
                    }
                    // 악보창 안에 배치된 메트로놈 (드래그로 이동, 탭으로 BPM 패널)
                    MetronomeOverlay(
                        uiState = metronomeUiState,
                        onTogglePlay = { diagnostics.event(Event.METRONOME, sheetId); viewModel.toggleMetronome() },
                        onBpmChange = viewModel::setMetronomeBpm,
                        modifier = Modifier.fillMaxSize(),
                    )
                }

                Spacer(Modifier.height(Dimens.SmallSpacing))

                AnimatedVisibility(visible = controlsVisible) {
                    PageNavigator(
                        currentPage = current,
                        mode = mode, choose = { choose = true },
                        previousSong = if (position > 0) ({ switchSong(position - 1) }) else null,
                        nextSong = if ((routineIds == null || !uiState.isRunning) &&
                            position >= 0 && position < queue.lastIndex) ({ switchSong(position + 1) }) else null,
                        looping = loop != null,
                        pageCount = spreadCount,
                        totalPages = uiState.pages.size,
                        twoPageMode = twoPageMode,
                        onPrevious = { goToSpread(current - 1) },
                        onNext = { goToSpread(current + 1) },
                    )
                }

                AnimatedVisibility(visible = controlsVisible) {
                    Column {
                        Spacer(Modifier.height(Dimens.ItemSpacing))

                        ViewerToolbar(
                            isRecording = recordingUiState.isRecording,
                            recordingElapsedSeconds = recordingUiState.recordingElapsedSeconds,
                            inkEnabled = effectiveInkEnabled,
                            showInk = uiState.pages.isNotEmpty() && !twoPageMode && !continuous,
                            onToggleRecording = {
                                diagnostics.event(Event.RECORD, sheetId)
                                if (recordingUiState.isRecording) {
                                    viewModel.stopRecording()
                                } else {
                                    viewModel.startRecording()
                                }
                            },
                            onToggleInk = { diagnostics.event(Event.INK, sheetId); mask = mask or (1 shl layer); viewModel.toggleInk() },
                            onUndo = { inkUndoSignal++ },
                            onClear = { inkClearSignal++ },
                            onShowLessonNote = { showLessonNote = true },
                        )

                        if (effectiveInkEnabled) {
                            Spacer(Modifier.height(Dimens.ItemSpacing))
                            InkPalette(
                                brushType = uiState.inkBrushType,
                                color = uiState.inkColor,
                                size = uiState.inkSize,
                                onBrushTypeChange = viewModel::setInkBrushType,
                                onColorChange = viewModel::setInkColor,
                                onSizeChange = viewModel::setInkSize,
                            )
                        }

                        Spacer(Modifier.height(Dimens.ItemSpacing))

                        if (uiState.isRunning) com.example.littlestar.feature.practice.RecordControls(viewModel.clock)
                        PracticeControls(
                            clock = viewModel.clock,
                            isRunning = uiState.isRunning,
                            elapsedSeconds = uiState.elapsedSeconds,
                            onStart = viewModel::startPractice,
                            onStop = { scope.launch(Dispatchers.Main.immediate) { viewModel.stopPractice() } },
                            onMemo = { showMemoDialog = true },
                        )
                    }
                }

                Spacer(Modifier.height(Dimens.ScreenPadding))
            }
            if (routineIds != null && uiState.isRunning && position >= 0) {
                Box(Modifier.align(Alignment.TopCenter).padding(top = innerPadding.calculateTopPadding())) {
                    RoutineBar(queue, position, study.roundSeconds[sheetId] ?: 0L,
                        uiState.elapsedSeconds, visible = controlsVisible, enabled = !switching,
                        next = { switchSong(position + 1) }, finish = ::finishRoutine)
                }
            }
        }
    }

    if (showMemoDialog) {
        var draft by rememberSaveable { mutableStateOf(uiState.memoText) }
        MemoDialog(
            text = draft,
            onTextChange = { draft = it },
            onConfirm = {
                viewModel.updateMemo(draft)
                showMemoDialog = false
            },
            onDismiss = { showMemoDialog = false },
        )
    }

    if (showLessonNote) {
        LessonNoteDialog(
            note = listOfNotNull(study.byId[sheetId]?.plan?.feedback?.takeIf { it.isNotBlank() },
                study.byId[sheetId]?.plan?.assignment?.takeIf { it.isNotBlank() }, uiState.lessonNote).joinToString("\n"),
            onDismiss = { showLessonNote = false },
        )
    }

    if (showExitDialog) {
        AlertDialog(
            onDismissRequest = { showExitDialog = false },
            title = { Text("연습이 진행 중입니다") },
            text = { Text("연습을 종료하시겠습니까?") },
            confirmButton = {
                TextButton(
                    onClick = {
                        scope.launch(Dispatchers.Main.immediate) {
                            viewModel.stopPractice()
                            showExitDialog = false
                            onBack()
                        }
                    },
                ) {
                    Text("연습 종료")
                }
            },
            dismissButton = {
                TextButton(onClick = { showExitDialog = false }) {
                    Text("계속 연습")
                }
            },
        )
    }
}

/** 악보 영역만 관찰한다. 입력을 소비하지 않고 손가락 이동 경로와 필기 획도 수집하지 않는다. */
private fun Modifier.observeScoreTouches(log: AppDiagnostics): Modifier {
    if (!log.detailed()) return this
    return pointerInput(log) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val x = down.position.x / size.width.coerceAtLeast(1)
            val y = down.position.y / size.height.coerceAtLeast(1)
            log.touch(Event.TOUCH, x, y)
            while (true) {
                val changes = awaitPointerEvent(PointerEventPass.Initial).changes
                if (changes.size > 1) {
                    log.touch(Event.MULTITOUCH, x, y)
                    break
                }
                val move = changes.firstOrNull() ?: break
                if ((move.position - down.position).getDistance() > viewConfiguration.touchSlop) {
                    log.touch(Event.DRAG, x, y)
                    break
                }
                if (!move.pressed) break
            }
        }
    }
}

/** 자식의 확대·이동, 상위의 스와이프, 필기와 경쟁하지 않는 한 손가락 탭. */
@Composable
internal fun Modifier.scoreTaps(enabled: Boolean, onTap: (Float) -> Unit): Modifier {
    val tap by rememberUpdatedState(onTap)
    if (!enabled) return this
    return pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown()
            down.consume()
            while (true) {
                val change = awaitPointerEvent().changes.singleOrNull() ?: break
                if (change.isConsumed || change.id != down.id ||
                    (change.position - down.position).getDistance() > viewConfiguration.touchSlop
                ) break
                if (!change.pressed) {
                    change.consume()
                    tap(down.position.x / size.width)
                    break
                }
            }
        }
    }
}

/** 악보 한 페이지. 실제 이미지가 있으면 표시하고, 없으면 플레이스홀더를 보여준다. */
@Composable
private fun SheetPageContent(
    sheetId: Long,
    filePath: String?,
    pageNumber: Int,
    pageOrder: Int,
    storage: SheetFileStorage,
    inkStorage: InkStorage,
    inkEnabled: Boolean,
    inkBrushType: InkBrushType,
    inkColor: androidx.compose.ui.graphics.Color,
    inkSize: Float,
    inkClearSignal: Int,
    inkUndoSignal: Int,
    saveScope: kotlinx.coroutines.CoroutineScope,
    modifier: Modifier = Modifier,
    fullWidth: Boolean = false,
    immersive: Boolean = false,
) {
    var bitmap by remember(filePath) { mutableStateOf<Bitmap?>(null) }
    var loading by remember(filePath) { mutableStateOf(filePath != null) }
    val diagnostics = LocalAppContainer.current.diagnostics
    LaunchedEffect(filePath) {
        val start = diagnostics.now()
        bitmap = withContext(Dispatchers.IO) {
            filePath?.let { SheetImages.load(storage.toFile(it), 4096) }
        }
        if (filePath != null) diagnostics.image(sheetId, pageNumber, bitmap != null, diagnostics.now() - start)
        loading = false
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(if (immersive) 0.dp else Dimens.SmallSpacing),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(vertical = if (immersive) 0.dp else Dimens.SmallSpacing)
                .then(if (fullWidth || immersive) Modifier else Modifier.width(600.dp))
                .background(
                    color = MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(if (immersive) 0.dp else 12.dp),
                )
                .border(
                    BorderStroke(
                        width = if (immersive) 0.dp else 1.dp,
                        color = MaterialTheme.colorScheme.outlineVariant,
                    ),
                    RoundedCornerShape(if (immersive) 0.dp else 12.dp),
                ),
            contentAlignment = Alignment.Center,
        ) {
            val image = bitmap
            if (image != null) {
                androidx.compose.runtime.key(inkEnabled, filePath) {
                val prefs = LocalAppContainer.current.practicePrefs
                ZoomableBox(
                    initialZoom = if (inkEnabled) 1f else prefs.getFloat("zoom.$sheetId", 1f),
                    onTransformStart = { diagnostics.gesture(Event.ZOOM_START, pageNumber, it) },
                    onZoom = {
                        diagnostics.gesture(Event.ZOOM_END, pageNumber, it)
                        if (!inkEnabled) prefs.edit { putFloat("zoom.$sheetId", it) }
                    },
                    imageAspectRatio = image.width.toFloat() / image.height,
                    modifier = Modifier.padding(if (immersive) 0.dp else Dimens.SmallSpacing),
                ) {
                    Image(
                        bitmap = image.asImageBitmap(),
                        contentDescription = "악보 ${pageNumber}쪽",
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Fit,
                    )
                    if (!inkEnabled) SavedInk(sheetId, pageOrder, image.width.toFloat() / image.height, filePath.orEmpty())
                }
                }
            } else {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = Icons.Filled.MusicNote,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(48.dp),
                    )
                    Spacer(Modifier.height(Dimens.ItemSpacing))
                    Text(
                        text = when {
                            loading -> "악보를 여는 중입니다"
                            filePath == null -> "종이 악보로 연습"
                            else -> "이미지를 열 수 없습니다"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(Modifier.height(Dimens.TinySpacing))
                    Text(
                        text = when {
                            loading -> ""
                            filePath == null -> "이미지는 곡 상세 화면에서 언제든 추가할 수 있어요."
                            else -> "설정에서 전체 다시 동기화를 실행해 보세요."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            }

            if (inkEnabled && image != null) {
                InkOverlay(
                    aspect = image.width.toFloat() / image.height,
                    sheetId = sheetId,
                    pageOrder = pageOrder,
                    inkStorage = inkStorage,
                    brushType = inkBrushType,
                    color = inkColor,
                    size = inkSize,
                    clearSignal = inkClearSignal,
                    undoSignal = inkUndoSignal,
                    saveScope = saveScope,
                    modifier = Modifier.matchParentSize().padding(if (immersive) 0.dp else Dimens.SmallSpacing),
                )
            }
        }
    }
}

@Composable
private fun PageNavigator(
    currentPage: Int,
    looping: Boolean,
    mode: ReadingMode,
    choose: () -> Unit,
    previousSong: (() -> Unit)?,
    nextSong: (() -> Unit)?,
    pageCount: Int,
    totalPages: Int,
    twoPageMode: Boolean,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
) {
    val label = if (twoPageMode) {
        val start = currentPage * 2 + 1
        val end = (currentPage * 2 + 2).coerceAtMost(totalPages)
        if (start == end) "$start / $totalPages" else "$start-$end / $totalPages"
    } else {
        "${currentPage + 1} / $pageCount"
    }

    // 작은 화면에서는 곡 전환과 쪽 탐색을 구분한다. 종이 악보에는 쪽 탐색이 없다.
    val separate = rememberWindowSizeClass() == WindowSizeClass.Compact &&
        (previousSong != null || nextSong != null) && totalPages > 0
    Column {
        if (separate) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            if (previousSong != null) TextButton(previousSong) { Text("이전 곡") } else Spacer(Modifier.width(1.dp))
            if (nextSong != null) TextButton(nextSong) { Text("다음 곡") }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            if (!separate && previousSong != null) TextButton(previousSong) { Text("이전 곡") }
            if (totalPages > 0) {
                IconButton(onClick = onPrevious, enabled = looping || currentPage > 0) {
                    Icon(Icons.Filled.ChevronLeft, "이전 페이지", tint = MaterialTheme.colorScheme.onSurface)
                }
                Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(choose) { Text(if (mode == ReadingMode.AUTO) "보기 방식" else mode.label) }
                IconButton(onClick = onNext, enabled = looping || currentPage < pageCount - 1) {
                    Icon(Icons.Filled.ChevronRight, "다음 페이지", tint = MaterialTheme.colorScheme.onSurface)
                }
            } else Spacer(Modifier.weight(1f))
            if (!separate && nextSong != null) TextButton(nextSong) { Text("다음 곡") }
        }
    }
}

@Composable
private fun ViewerToolbar(
    isRecording: Boolean,
    recordingElapsedSeconds: Long,
    inkEnabled: Boolean,
    showInk: Boolean = true,
    onToggleRecording: () -> Unit,
    onToggleInk: () -> Unit,
    onUndo: () -> Unit,
    onClear: () -> Unit,
    onShowLessonNote: () -> Unit,
) {
    val context = LocalContext.current

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) onToggleRecording()
        else android.widget.Toast.makeText(context, "녹음하려면 마이크 권한이 필요합니다.", android.widget.Toast.LENGTH_SHORT).show()
    }

    fun requestRecord() {
        val hasPermission = ContextCompat.checkSelfPermission(
            context, Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (hasPermission) {
            onToggleRecording()
        } else {
            permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Dimens.SmallSpacing),
    ) {
        // 녹음 토글
        if (isRecording) {
            Text(
                text = formatDuration(recordingElapsedSeconds),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        IconButton(onClick = { requestRecord() }) {
            Icon(
                imageVector = if (isRecording) Icons.Filled.Stop else Icons.Filled.Mic,
                contentDescription = if (isRecording) "녹음 중지" else "녹음 시작",
                tint = if (isRecording) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        // 레슨 노트 보기
        IconButton(onClick = onShowLessonNote) {
            Icon(
                imageVector = Icons.Filled.Description,
                contentDescription = "레슨 노트 보기",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Spacer(Modifier.weight(1f))

        // 필기 토글
        if (showInk) {
            IconButton(onClick = onToggleInk) {
                Icon(
                    imageVector = Icons.Filled.Brush,
                    contentDescription = "필기 켜기/끄기",
                    tint = if (inkEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (inkEnabled) {
                IconButton(onClick = onUndo) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Undo,
                        contentDescription = "실행 취소",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onClear) {
                    Icon(
                        imageVector = Icons.Filled.DeleteSweep,
                        contentDescription = "선택한 필기층 지우기",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun PracticeControls(
    clock: com.example.littlestar.feature.practice.PracticeClock,
    isRunning: Boolean,
    elapsedSeconds: Long,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onMemo: () -> Unit,
) {
    PianoCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (isRunning) "진행 중" else "연습 시간",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (isRunning) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(Dimens.TinySpacing))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(formatDuration(elapsedSeconds), style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface)
                    if (isRunning) com.example.littlestar.feature.lake.TimerStar(clock)
                }
            }

            if (isRunning) {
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

            Spacer(Modifier.width(Dimens.SmallSpacing))

            IconButton(onClick = onMemo) {
                Icon(
                    imageVector = Icons.Filled.Edit,
                    contentDescription = "메모",
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

@Composable
private fun InkPalette(
    brushType: InkBrushType,
    color: Color,
    size: Float,
    onBrushTypeChange: (InkBrushType) -> Unit,
    onColorChange: (Color) -> Unit,
    onSizeChange: (Float) -> Unit,
) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Dimens.SmallSpacing),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            InkBrushType.entries.forEach { type ->
                FilterChip(
                    selected = brushType == type,
                    onClick = { onBrushTypeChange(type) },
                    label = { Text(type.label) },
                )
            }
        }

        Spacer(Modifier.height(Dimens.SmallSpacing))

        FlowRow(Modifier.fillMaxWidth().selectableGroup()) {
            InkSwatch.entries.forEach { swatch ->
                val selected = swatch.color == color
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .selectable(selected, role = Role.RadioButton) { onColorChange(swatch.color) }
                        .semantics { contentDescription = "필기 색상 ${swatch.label}" },
                    contentAlignment = Alignment.Center,
                ) {
                    // 어두운 잉크도 배경과 구분하고, 선택 링과 실제 색 사이에 여백을 둔다.
                    if (selected) Box(Modifier.size(38.dp).border(2.dp, MaterialTheme.colorScheme.primary, CircleShape))
                    Box(Modifier.size(28.dp).background(swatch.color, CircleShape)
                        .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape))
                }
            }
        }

        Spacer(Modifier.height(Dimens.SmallSpacing))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "굵기",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Slider(
                value = size,
                onValueChange = onSizeChange,
                valueRange = INK_MIN_SIZE..INK_MAX_SIZE,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun MemoDialog(
    onConfirm: () -> Unit,
    text: String,
    onTextChange: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("연습 메모") },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = onTextChange,
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("메모를 입력하세요") },
                minLines = 3,
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text("확인") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("취소") }
        },
    )
}

@Composable
private fun LessonNoteDialog(
    note: String?,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("레슨 노트") },
        text = {
            if (note.isNullOrBlank()) {
                Text(
                    text = "레슨 노트가 없습니다.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Text(
                    text = note,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("확인") }
        },
    )
}
