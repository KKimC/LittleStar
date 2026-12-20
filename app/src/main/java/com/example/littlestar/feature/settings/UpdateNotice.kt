package com.example.littlestar.feature.settings

import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.littlestar.BuildConfig
import com.example.littlestar.core.design.components.PianoCard
import com.example.littlestar.di.AppContainer
import com.example.littlestar.di.LocalAppContainer
import kotlinx.coroutines.launch

internal class UpdateViewModel(private val app: AppContainer) : ViewModel() {
    val state = app.appUpdates.state

    fun check(manual: Boolean = false) {
        app.appScope.launch { app.appUpdates.check(manual) }
    }

    fun automatic(value: Boolean) {
        app.appUpdates.automatic(value)
        if (value) check()
    }
}

@Composable
internal fun UpdateNotice(settings: Boolean = false) {
    if (!BuildConfig.DEBUG || BuildConfig.APK_FOLDER.isEmpty()) return
    val app = LocalAppContainer.current
    val vm: UpdateViewModel = viewModel { UpdateViewModel(app) }
    val state by vm.state.collectAsState()
    if (!settings) LaunchedEffect(vm) { vm.check() }
    if (settings) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("새 버전 자동 확인", Modifier.weight(1f))
            Switch(checked = state.automatic, onCheckedChange = vm::automatic)
        }
        Text(when {
            state.checking -> "버전을 확인하고 있어요."
            state.failed -> "버전을 확인할 수 없어요. 잠시 후 다시 시도해 주세요."
            state.checked && state.available == null -> "최신 버전을 사용하고 있어요."
            else -> "홈을 열 때 하루 한 번 새 버전을 확인할 수 있어요."
        }, style = MaterialTheme.typography.bodySmall)
        TextButton({ vm.check(manual = true) }, enabled = !state.checking) { Text("지금 업데이트 확인") }
    }
    val name = state.available ?: return
    if (settings || state.automatic) {
        val context = LocalContext.current
        val opener = LocalUriHandler.current
        @Composable fun Download() {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("새 버전 $name", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                TextButton({
                    try {
                        opener.openUri(BuildConfig.APK_FOLDER)
                    } catch (_: IllegalArgumentException) {
                        Toast.makeText(context, "다운로드 링크를 열 앱이 없어요.", Toast.LENGTH_SHORT).show()
                    }
                }) { Text("다운로드 폴더 열기") }
            }
            Text("LittleStar $name APK를 받아 업데이트를 눌러 주세요.", style = MaterialTheme.typography.bodySmall)
        }
        if (settings) Download() else PianoCard { Download() }
    }
}
