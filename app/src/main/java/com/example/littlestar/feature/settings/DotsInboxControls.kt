package com.example.littlestar.feature.settings

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.littlestar.core.util.formatDate
import com.example.littlestar.core.util.formatTime
import com.example.littlestar.domain.model.dotsPdfRequest
import com.example.littlestar.domain.model.dotsLessonRequest
import com.example.littlestar.domain.model.driveFolderId
import kotlinx.coroutines.launch

@Composable
internal fun DotsInboxControls(vm: CoachViewModel) {
    val state by vm.inbox.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var link by rememberSaveable { mutableStateOf("") }
    var dialog by rememberSaveable { mutableStateOf(false) }
    var lessonConsent by rememberSaveable { mutableStateOf(false) }
    var pending by rememberSaveable { mutableStateOf<String?>(null) }
    val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        val id = pending
        pending = null
        if (result.resultCode == Activity.RESULT_OK && id != null) scope.launch { vm.connectDrive(id, false) }
    }
    fun connect(id: String) {
        scope.launch {
            val request = vm.connectDrive(id, true) ?: return@launch
            pending = id
            consent.launch(IntentSenderRequest.Builder(request).build())
        }
    }

    Text("Dots 악보함", style = MaterialTheme.typography.titleMedium)
    Text("사진과 요청문을 Dots에 보내세요. 완성된 PDF를 LittleStar로 공유하거나 악보 추가에서 가져올 수 있어요.",
        style = MaterialTheme.typography.bodySmall)
    TextButton({ copy(context, dotsPdfRequest(state.folder)) }) { Text("Dots 악보 요청문 복사") }
    Text("아래 요청문을 Dots에 한 번 보내 두세요. 수업 후에는 같은 대화에 사진과 통과·재연습·숙제를 함께 보내세요. 받은 ZIP은 레슨 탭에서 열 수 있어요.",
        style = MaterialTheme.typography.bodySmall)
    OutlinedButton({ copy(context, dotsLessonRequest(state.folder.takeIf { state.lessons })) }) {
        Text("Dots 레슨 요청문 복사")
    }
    if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    state.message?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
    val folder = state.folder
    if (folder == null) {
        OutlinedButton({ dialog = true }, enabled = !state.busy) { Text("Drive 자동 등록 설정") }
    } else {
        Text("자동 등록 중 · 마지막 확인 ${formatDate(state.checked)} ${formatTime(state.checked)}",
            style = MaterialTheme.typography.bodySmall)
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text("레슨과 악보 교체도 자동 반영", Modifier.weight(1f))
            Switch(checked = state.lessons, enabled = !state.busy, onCheckedChange = {
                if (it) lessonConsent = true else vm.allowLessons(false)
            })
        }
        Text(if (state.lessons) "레슨 요청문을 다시 복사하세요. 연결된 폴더 링크가 포함돼요."
            else "지금은 PDF만 자동 등록해요. 레슨 ZIP은 직접 열어 확인할 수 있어요.",
            style = MaterialTheme.typography.bodySmall)
        FlowRow {
            OutlinedButton({ connect(folder) }, enabled = !state.busy) { Text("지금 악보 확인") }
            TextButton({ link = ""; vm.unlinkDrive() }, enabled = !state.busy) { Text("자동 등록 해제") }
        }
    }
    if (lessonConsent) {
        AlertDialog(onDismissRequest = { lessonConsent = false }, title = { Text("레슨 자동 반영") },
            text = {
                Text("이 기기 한 대에서만 켜세요. 연결한 내 Drive 폴더의 기존 파일을 포함해 LittleStar-Lesson-으로 시작하는 내 레슨 ZIP을 확인해요. 매번 묻지 않고 진도·숙제와 지정된 악보 쪽을 바꿔요. 이전 사진과 필기는 교체 이력에 보관해요. 동기화를 켜면 다른 기기에도 반영돼요. 신뢰하는 비공개 폴더만 사용하세요.")
            },
            confirmButton = {
                TextButton({ lessonConsent = false; vm.allowLessons(true) }) { Text("켜고 확인하기") }
            },
            dismissButton = { TextButton({ lessonConsent = false }) { Text("취소") } })
    }
    if (dialog) {
        val folderId = driveFolderId(link)
        AlertDialog(onDismissRequest = { dialog = false }, title = { Text("PDF 자동 등록") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("한 기기에만 설정하세요. 앱을 열 때와 약 30분 간격으로 내 Drive 폴더를 확인하고 ‘LittleStar - 곡 제목.pdf’를 새 악보로 등록해요. 간추린 체르니는 번호가 맞는 빈 칸을 먼저 쓰고, 나머지는 Dots 악보함에 넣어요. 폴더의 기존 PDF도 대상이에요.")
                    Text("Google은 Drive 전체 파일 읽기 권한을 요청해요. 지정한 폴더의 내 PDF를 가져오고, 레슨 ZIP은 별도로 켰을 때만 가져와요. 원치 않으면 직접 공유를 사용하세요.")
                    if (!vm.canLink) {
                        Text("먼저 아래 동기화에서 Google 계정으로 로그인하세요.")
                    } else {
                        Text("같은 계정에 비공개 전용 폴더를 만든 뒤 링크를 복사하세요. 연결 후 악보 요청문을 다시 복사해 Dots에 보내세요.")
                        OutlinedTextField(link, { link = it.trim() }, label = { Text("내 Drive 폴더 링크") },
                            singleLine = true, isError = link.isNotEmpty() && folderId == null)
                    }
                }
            },
            confirmButton = {
                TextButton({ dialog = false; folderId?.let(::connect) },
                    enabled = vm.canLink && folderId != null) { Text("연결하고 가져오기") }
            }, dismissButton = { TextButton({ dialog = false }) { Text("닫기") } })
    }
}
