package com.example.littlestar.feature.settings

import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.example.littlestar.BuildConfig
import com.example.littlestar.core.design.components.PianoCard
import com.example.littlestar.core.design.components.SectionTitle
import com.example.littlestar.di.AppContainer
import com.example.littlestar.di.LocalAppContainer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.time.Instant

private suspend fun AppContainer.diagnosticsReport(): String {
    val snapshot = viewerDiagnostics.snapshot()
    val folderId = snapshot.sheet?.let { sheetRepository.getSheet(it)?.directoryId }
    val folder = folderId?.let { id -> sheetRepository.observeDirectories().first().find { it.id == id } }
    val selected = settingsRepository.selectedDirectory.first()
    return buildString {
        appendLine("LittleStar ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) · Android API ${Build.VERSION.SDK_INT}")
        appendLine("모드 · ${settingsRepository.currentAppMode()} · 동기화 로그인 ${syncAuth.isSignedIn()}")
        appendLine("자동 동기화 설정 · ${syncPreferences.autoSyncEnabled}")
        appendLine("마지막 동기화 · ${syncPreferences.lastSyncAt()?.let(Instant::ofEpochMilli) ?: "기록 없음"}")
        append(snapshot.describe(folder?.name, folder?.let { selected?.equals(it.id) }))
    }
}

@Composable
internal fun DiagnosticsCard() {
    val app = LocalAppContainer.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var preview by remember { mutableStateOf<String?>(null) }
    var pending by rememberSaveable { mutableStateOf<String?>(null) }
    var result by remember { mutableStateOf<String?>(null) }
    val save = rememberLauncherForActivityResult(CreateDocument("text/plain")) { uri ->
        val report = pending
        pending = null
        if (uri != null && report != null) scope.launch {
            val saved = withContext(Dispatchers.IO) {
                try {
                    val stream = context.contentResolver.openOutputStream(uri) ?: return@withContext false
                    stream.bufferedWriter().use { it.write(report) }
                    true
                } catch (_: IOException) {
                    false
                } catch (_: SecurityException) {
                    false
                }
            }
            result = if (saved) "저장했어요. 진단이 필요할 때만 파일을 공유하세요." else "파일을 저장하지 못했어요."
        }
    }
    PianoCard {
        SectionTitle("진단 기록")
        Text("마지막 전체 화면 악보의 조작 기록 최대 40개와 동기화 상태를 확인해요. 앱이 종료되면 기록은 사라져요.",
            style = MaterialTheme.typography.bodySmall)
        Text("곡명, 직접 만든 폴더 이름, 악보, 녹음, 계정 정보는 제외해요. 자동 전송하지 않아요.",
            style = MaterialTheme.typography.bodySmall)
        OutlinedButton({
            result = null
            scope.launch { preview = app.diagnosticsReport() }
        }) { Text("진단 기록 보기") }
        result?.let { Text(it) }
    }
    preview?.let { report ->
        AlertDialog(onDismissRequest = { preview = null }, title = { Text("진단 기록 미리보기") },
            text = {
                SelectionContainer(Modifier.verticalScroll(rememberScrollState())) {
                    Text(report, style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                TextButton({
                    pending = report
                    preview = null
                    save.launch("LittleStar-diagnostics.txt")
                }) { Text("진단 파일 저장") }
            },
            dismissButton = { TextButton({ preview = null }) { Text("닫기") } })
    }
}
