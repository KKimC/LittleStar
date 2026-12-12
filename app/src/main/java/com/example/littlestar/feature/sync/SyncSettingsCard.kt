package com.example.littlestar.feature.sync

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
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
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.littlestar.core.design.components.PianoCard
import com.example.littlestar.core.design.components.SectionTitle
import com.example.littlestar.core.design.theme.Dimens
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

    val busy by container.cloud.running.collectAsState()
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
        if (uiState.signedIn && uiState.autoSync) SyncScheduler.enablePeriodic(context)
        else SyncScheduler.disablePeriodic(context)
        container.live.refresh()
    }

    PianoCard {
        SectionTitle("동기화")
        Text("로그인·로그아웃 시 앱을 다시 열어 계정별 보관함으로 전환해요. 로그아웃 후 자료는 게스트 보관함에 남아요.")
        Spacer(Modifier.height(Dimens.SmallSpacing))

        if (!uiState.configured) {
            Text(
                text = "Firebase 설정 파일(google-services.json)이 없어 동기화가 비활성 상태입니다.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            CloudPanel(false)
            return@PianoCard
        }

        if (!uiState.signedIn) {
            Text(
                text = "두 기기에서 같은 Google 계정으로 로그인하세요. 바로 옮기려면 원본 기기에서 먼저 동기화한 뒤 다른 기기에서 동기화하세요. 레슨과 진도, 연습 기록, 악보와 필기도 함께 동기화됩니다.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(Dimens.SmallSpacing))
            Button(
                onClick = { googleClient?.let { signInLauncher.launch(it.signInIntent) } },
                enabled = googleClient != null,
            ) {
                Text("Google 로그인")
            }
            if (googleClient == null) {
                Spacer(Modifier.height(Dimens.TinySpacing))
                Text(
                    text = "google-services.json에 웹 OAuth 클라이언트(default_web_client_id)가 필요합니다.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.secondary,
                )
            }
        } else {
            Text(
                text = uiState.email ?: "로그인됨",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(Dimens.SmallSpacing))
            Row(horizontalArrangement = Arrangement.spacedBy(Dimens.SmallSpacing)) {
                Button(onClick = viewModel::syncNow, enabled = !uiState.running && !busy) {
                    Text(if (uiState.running) "동기화 중..." else "지금 동기화")
                }
                OutlinedButton(onClick = { viewModel.signOut(); googleClient?.signOut(); com.example.littlestar.feature.settings.restartApp(context) }, enabled = !uiState.running && !busy) {
                    Text("로그아웃")
                }
            }
            TextButton(onClick = viewModel::resyncAll, enabled = !uiState.running && !busy) {
                Text("전체 다시 동기화")
            }
        }

        Spacer(Modifier.height(Dimens.SmallSpacing))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "자동 동기화",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            Switch(
                checked = uiState.autoSync,
                onCheckedChange = { enabled ->
                    viewModel.setAutoSync(enabled)
                },
            )
        }

        Text(
            text = "앱을 사용하는 동안 다른 기기의 변경을 감지해요. 연결이 돌아오면 전송을 재개하고 백그라운드에서도 주기적으로 확인해요.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        CloudPanel(uiState.signedIn)

        uiState.lastSyncAt?.let { last ->
            Spacer(Modifier.height(Dimens.TinySpacing))
            Text(
                text = "마지막 동기화: ${formatDate(last)} ${formatTime(last)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        uiState.message?.let { msg ->
            Spacer(Modifier.height(Dimens.TinySpacing))
            Text(
                text = msg,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}
