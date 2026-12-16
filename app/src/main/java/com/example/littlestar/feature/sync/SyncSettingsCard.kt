package com.example.littlestar.feature.sync

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.littlestar.core.design.components.PianoCard
import com.example.littlestar.core.design.components.SectionTitle
import com.example.littlestar.core.util.formatDate
import com.example.littlestar.core.util.formatTime
import com.example.littlestar.data.sync.SyncScheduler
import com.example.littlestar.di.LocalAppContainer
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

/**
 * 설정 화면의 Firebase 동기화 카드.
 * google-services.json이 없으면 안내 문구만 보여주고, 있으면 로그인/동기화 UI를 제공한다.
 */
@Composable
fun SyncSettingsCard() {
    val container = LocalAppContainer.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val viewModel: SyncViewModel = viewModel {
        SyncViewModel(container.syncEngine, container.syncPreferences, container.syncAuth)
    }
    val uiState by viewModel.state.collectAsState()

    val cloud = cloudViewModel()
    val state by cloud.state.collectAsState()
    val working by cloud.working.collectAsState()
    val busy = state.busy || uiState.running || working
    val webClientId = remember { container.syncAuth.webClientId() }
    val googleClient = remember(webClientId) {
        if (webClientId == null) {
            null
        } else {
            GoogleSignIn.getClient(
                context,
                GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
                    .requestEmail()
                    .requestIdToken(webClientId)
                    .build(),
            )
        }
    }
    val signInLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val data = result.data
        if (data != null) {
            scope.launch {
                runCatching { GoogleSignIn.getSignedInAccountFromIntent(data).await() }
                    .onSuccess { account ->
                        val idToken = account.idToken
                        if (idToken != null) viewModel.signInWithGoogleIdToken(idToken) { com.example.littlestar.feature.settings.restartApp(context) } else viewModel.signInError()
                    }
                    .onFailure { if (result.resultCode != android.app.Activity.RESULT_CANCELED) viewModel.signInError() }
            }
        }
    }

    LaunchedEffect(uiState.signedIn, uiState.autoSync) {
        cloud.refresh()
        if (uiState.signedIn && uiState.autoSync) SyncScheduler.enablePeriodic(context)
        else SyncScheduler.disablePeriodic(context)
        container.live.refresh()
    }

    PianoCard {
        SectionTitle(if (uiState.signedIn) "Google 계정" else "기기 간 동기화")
        Spacer(Modifier.height(8.dp))
        when {
            !uiState.configured -> SyncHint("이 버전에서는 기기에만 저장돼요. 백업은 데이터 관리에서 할 수 있어요.")
            !uiState.signedIn -> {
                SyncHint("휴대폰과 태블릿에서 같은 Google 계정으로 로그인하면 악보와 필기, 레슨, 연습 기록을 함께 볼 수 있어요.")
                Spacer(Modifier.height(14.dp))
                Button(
                    onClick = { googleClient?.let { signInLauncher.launch(it.signInIntent) } },
                    enabled = googleClient != null,
                ) { Text("Google 로그인") }
                SyncHint(if (googleClient == null) "이 버전에서는 Google 로그인을 사용할 수 없어요."
                    else "로그인하면 앱을 다시 열어 계정 보관함으로 전환해요.")
            }
            else -> {
                Text(uiState.email ?: "로그인됨")
                SyncHint("로그아웃하면 앱을 다시 열어 별도의 게스트 보관함으로 전환해요.")
                TextButton(onClick = {
                    viewModel.signOut()
                    googleClient?.signOut()
                    com.example.littlestar.feature.settings.restartApp(context)
                }, enabled = !busy) { Text("로그아웃") }
            }
        }
        if (!uiState.signedIn) uiState.message?.let { SyncHint(it) }
    }

    if (uiState.signedIn) PianoCard {
        SectionTitle(if (busy) "작업 중" else state.status())
        val last = listOfNotNull(state.last, uiState.lastSyncAt).maxOrNull()
        SyncHint(if (last == null) "아직 동기화한 기록이 없어요." else
            "마지막 동기화 · ${formatDate(last)} ${formatTime(last)}")
        Spacer(Modifier.height(12.dp))
        Button(viewModel::syncNow, Modifier.fillMaxWidth(), enabled = !busy) {
            Text(if (uiState.running) "동기화 중…" else "지금 동기화")
        }
        uiState.message?.let { SyncHint(it) }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("자동 동기화", Modifier.weight(1f))
            Switch(checked = uiState.autoSync, onCheckedChange = viewModel::setAutoSync,
                modifier = Modifier.semantics { contentDescription = "자동 동기화 전환" })
        }
        SyncHint(if (uiState.autoSync) "변경한 내용을 자동으로 보내고, 연결이 끊기면 다시 연결될 때 이어서 보내요."
            else "두 기기에서 차례로 ‘지금 동기화’를 누르세요. 변경한 기기에서 먼저 시작하세요.")
    }

    PianoCard {
        CloudPanel(signed = uiState.signedIn, data = false) {
            if (uiState.signedIn) {
                OutlinedButton(viewModel::resyncAll, enabled = !busy) { Text("전체 다시 동기화") }
                SyncHint("누락된 악보나 기록이 있을 때 전체 자료를 다시 확인해요.")
            }
        }
    }
}

@Composable
private fun SyncHint(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
