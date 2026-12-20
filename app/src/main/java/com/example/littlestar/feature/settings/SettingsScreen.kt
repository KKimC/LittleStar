package com.example.littlestar.feature.settings

import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.littlestar.BuildConfig
import com.example.littlestar.core.design.components.PianoCard
import com.example.littlestar.core.design.components.PianoTopBar
import com.example.littlestar.core.design.components.SectionTitle
import com.example.littlestar.core.design.theme.Dimens
import com.example.littlestar.core.util.*
import com.example.littlestar.di.LocalAppContainer
import com.example.littlestar.domain.model.AppMode
import com.example.littlestar.domain.model.AppTheme
import com.example.littlestar.domain.model.GoalType
import com.example.littlestar.domain.model.PracticeGoal
import com.example.littlestar.feature.lake.LakeSettings
import com.example.littlestar.feature.study.Choices
import com.example.littlestar.feature.study.LocalStudyNav
import com.example.littlestar.feature.sync.CloudPanel
import com.example.littlestar.feature.sync.SyncSettingsCard
import com.example.littlestar.feature.sync.cloudViewModel
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(onBack: () -> Unit, openSync: Boolean = false) {
    val app = LocalAppContainer.current
    val model = viewModel { SettingsViewModel(app.settingsRepository) }
    val nav = LocalStudyNav.current
    val split = !nav.phone && rememberWindowSizeClass() != WindowSizeClass.Compact
    var selected by rememberSaveable { mutableStateOf(if (openSync) SettingsPage.ACCOUNT else null) }
    val page = selected ?: SettingsPage.ACCOUNT.takeIf { split }
    val menuScroll = rememberScrollState()
    val detailOnly = !split && page != null
    val back: () -> Unit = { if (detailOnly) selected = null else onBack() }
    BackHandler(enabled = detailOnly, onBack = back)

    // 클라우드 복원 중 다른 설정을 열어도 복원 완료 시 보관함을 다시 연다.
    val cloud = cloudViewModel()
    val restarting by cloud.restart.collectAsState()
    val restoring by cloud.restoring.collectAsState()
    val context = LocalContext.current
    LaunchedEffect(restarting) { if (restarting) restartApp(context) }

    if (restoring) AlertDialog(
        onDismissRequest = {},
        title = { Text("보관함을 복원하고 있어요") },
        text = { LinearProgressIndicator(Modifier.fillMaxWidth()) },
        confirmButton = {},
    )

    Scaffold(topBar = { PianoTopBar(if (split) "설정" else page?.title ?: "설정", onBack = back) }) { insets ->
        Row(Modifier.padding(insets).fillMaxSize(), horizontalArrangement = Arrangement.Center) {
            if (!detailOnly) {
                val width = if (split) Modifier.weight(.37f) else Modifier.widthIn(max = 560.dp)
                SettingsMenu(page, width.fillMaxHeight().verticalScroll(menuScroll)) { selected = it }
            }
            if (split) VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            if (page != null) key(page) {
                val width = if (split) Modifier.weight(.63f) else Modifier.widthIn(max = 640.dp)
                Column(
                    width.fillMaxSize().verticalScroll(rememberScrollState()).padding(if (split) 24.dp else 16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    if (split) Text(page.title, style = MaterialTheme.typography.headlineSmall)
                    when (page) {
                        SettingsPage.ACCOUNT -> SyncSettingsCard()
                        SettingsPage.PRACTICE -> PracticeSettings(model)
                        SettingsPage.DISPLAY -> DisplaySettings(model)
                        SettingsPage.LAKE -> PianoCard { LakeSettings() }
                        SettingsPage.DATA -> {
                            LocalBackup()
                            PianoCard { CloudPanel(signed = app.syncAuth.isSignedIn(), data = true) }
                            OutlinedButton(nav::trash, Modifier.fillMaxWidth()) { Text("악보 휴지통 열기") }
                            if (BuildConfig.DEBUG) HanonImport()
                        }
                        SettingsPage.ABOUT -> {
                            PianoCard {
                                SectionTitle("LittleStar")
                                Text("버전 ${BuildConfig.VERSION_NAME}", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                UpdateNotice(settings = true)
                            }
                            DiagnosticsCard()
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PracticeSettings(viewModel: SettingsViewModel) {
    val container = LocalAppContainer.current
    val goal by container.study.goal.collectAsState(PracticeGoal())
    PianoCard {
        SectionTitle("일일 연습 목표")
        Spacer(Modifier.height(Dimens.ItemSpacing))
        Choices(
            GoalType.entries.toList(), goal.type, { it.label }
        ) { type -> container.appScope.launch { container.study.changeGoal { it.copy(type = type) } } }
        if (goal.type == GoalType.TIME ||
            goal.type == GoalType.BOTH) {
            Text(
                text = formatMinutes(goal.minutes),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.primary,
            )
            Slider(
                value = goal.minutes.toFloat(),
                onValueChange = { viewModel.setDailyGoal(it.toInt()) },
                valueRange = 5f..300f,
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                text = "매일 이 시간만큼 연습하는 것을 목표로 합니다.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (goal.type == GoalType.FREE)
            Text("시간과 곡 수를 기록하고 목표는 적용하지 않아요.")
        if (goal.type in listOf(GoalType.SONGS, GoalType.BOTH))
            Text("연습 목록의 모든 곡을 연습하세요. 곡별 목표 시간이 있으면 그 시간까지 계산합니다.")
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("녹음 시작 시 메트로놈 끄기", Modifier.weight(1f))
            Switch(goal.quietRecording, { value -> container.appScope.launch {
                container.study.changeGoal { it.copy(quietRecording = value) }
            } })
        }
    }
}

@Composable
private fun DisplaySettings(viewModel: SettingsViewModel) {
    val uiState by viewModel.uiState.collectAsState()
    PianoCard {
        SectionTitle("사용 모드")
        Spacer(Modifier.height(Dimens.SmallSpacing))
        Row(horizontalArrangement = Arrangement.spacedBy(Dimens.SmallSpacing)) {
            FilterChip(
                selected = uiState.appMode == AppMode.TABLET,
                onClick = { viewModel.setAppMode(AppMode.TABLET) },
                label = { Text("태블릿") },
            )
            FilterChip(
                selected = uiState.appMode == AppMode.PHONE,
                onClick = { viewModel.setAppMode(AppMode.PHONE) },
                label = { Text("휴대폰") },
            )
        }
        Spacer(Modifier.height(Dimens.TinySpacing))
        Text(
            text = "사용 모드를 바꾸면 화면 구성이 바로 변경됩니다.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    PianoCard {
        val theme by viewModel.theme.collectAsState()
        SectionTitle("화면 테마")
        Spacer(Modifier.height(Dimens.SmallSpacing))
        Choices(
            AppTheme.entries, theme, { it.label }, viewModel::setTheme
        )
        Text("기본 테마는 밤하늘이에요. 이 기기에만 적용되며 악보와 필기 색은 그대로 유지돼요.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun HanonImport() {
    val container = LocalAppContainer.current
    val scope = rememberCoroutineScope()
    var hanonMessage by remember { mutableStateOf<String?>(null) }
    PianoCard {
        SectionTitle("하농 이미지 가져오기 (디버그)")
        Spacer(Modifier.height(Dimens.SmallSpacing))
        Text(
            text = "기기 외부 앱 폴더(Android/data/.../files/hanon-import)의 " +
                "N01~N60 이미지를 하농 악보 페이지로 넣습니다.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(Dimens.SmallSpacing))
        Button(onClick = {
            scope.launch {
                val result = container.hanonImporter.import()
                hanonMessage =
                    "가져옴 ${result.imported} · 건너뜀 ${result.skipped} · 없음 ${result.missing}"
            }
        }) {
            Text("하농 이미지 가져오기")
        }
        hanonMessage?.let {
            Spacer(Modifier.height(Dimens.SmallSpacing))
            Text(
                text = it,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@Composable
private fun LocalBackup() {
    val vm = cloudViewModel()
    val lastBackup by vm.deviceBackupAt.collectAsState()
    val backupMessage by vm.backupMessage.collectAsState()
    val working by vm.working.collectAsState()
    val state by vm.state.collectAsState()
    val busy = working || state.busy
    var showRestoreConfirm by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(vm) { vm.refreshBackupTime() }

    PianoCard {
        SectionTitle("이 기기에 백업")
        Spacer(Modifier.height(Dimens.SmallSpacing))
        Text(
            text = "악보, 레슨과 진도, 연습 기록, 필기와 연습 녹음을 이 기기에 백업합니다. 최신 백업 하나만 유지합니다.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        lastBackup?.let {
            Spacer(Modifier.height(Dimens.TinySpacing))
            Text(
                text = "마지막 백업 · ${formatDate(it)} ${formatTime(it)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(Dimens.SmallSpacing))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = vm::backupDevice, enabled = !busy) { Text("지금 백업") }
            OutlinedButton(onClick = { showRestoreConfirm = true }, enabled = !busy) { Text("백업 복원") }
        }
        backupMessage.takeIf { it.isNotBlank() }?.let {
            Spacer(Modifier.height(Dimens.SmallSpacing))
            Text(
                text = it,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }

    if (showRestoreConfirm) {
        AlertDialog(
            onDismissRequest = { showRestoreConfirm = false },
            title = { Text("백업 복원") },
            text = { Text("현재 데이터가 최신 백업의 내용으로 교체됩니다. 복원 후 앱이 재시작됩니다. 계속할까요?") },
            confirmButton = {
                TextButton(onClick = {
                    showRestoreConfirm = false
                    vm.restore()
                }) { Text("복원") }
            },
            dismissButton = {
                TextButton(onClick = { showRestoreConfirm = false }) { Text("취소") }
            },
        )
    }
}

/** 복원 완료 후 앱을 재시작하여 복원된 데이터를 로드한다. */
internal fun restartApp(context: Context) {
    val launchIntent = context.packageManager.getLaunchIntentForPackage(context.packageName)
    launchIntent?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
    context.startActivity(launchIntent)
    Runtime.getRuntime().exit(0)
}
