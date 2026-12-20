package com.example.littlestar.feature.sync

import android.graphics.BitmapFactory
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import com.example.littlestar.core.util.*
import com.example.littlestar.data.local.entity.CloudRow
import com.example.littlestar.data.sync.json
import com.example.littlestar.di.LocalAppContainer
import com.example.littlestar.feature.study.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

private fun Long.whenText() = "${formatDate(this)} ${formatTime(this)}"
private fun Long.bytesText() = when {
    this < 1024 -> "$this B"
    this < 1048576 -> "${(this + 1023) / 1024} KB"
    else -> String.format(Locale.KOREA, "%.1f MB", this / 1048576.0)
}
private fun CloudRow.sizeText() = json().optLong("bytes").bytesText()

private val fieldLabels = mapOf("stage" to "진도", "bpm" to "BPM", "targetBpm" to "목표 BPM",
    "hand" to "손", "section" to "구간", "assignment" to "숙제", "feedback" to "피드백",
    "minutes" to "목표 시간", "title" to "제목", "lessonNote" to "레슨 메모", "composer" to "작곡가",
    "repetitions" to "반복", "type" to "목표 유형", "archived" to "보관", "trashedAt" to "휴지통",
    "inRoutine" to "연습 목록", "position" to "순서", "memorized" to "암보", "directoryId" to "폴더 번호", "quietRecording" to "조용한 녹음")

@Composable
private fun Confirm(title: String, text: String, action: String, dismiss: () -> Unit, ok: () -> Unit) {
    AlertDialog(onDismissRequest = dismiss, title = { Text(title) }, text = { Text(text) },
        confirmButton = { TextButton({ dismiss(); ok() }) { Text(action) } },
        dismissButton = { TextButton(dismiss) { Text("취소") } })
}

@Composable
internal fun CloudPanel(signed: Boolean, data: Boolean, advancedActions: @Composable () -> Unit = {}) {
    val vm = cloudViewModel()
    val app = LocalAppContainer.current
    val state by vm.state.collectAsState()
    val message by (if (data) vm.dataMessage else vm.message).collectAsState()
    val working by vm.working.collectAsState()
    val days by vm.retention.collectAsState()
    val study by studyViewModel().state.collectAsState()
    val busy = working || state.busy
    var section by rememberSaveable { mutableStateOf("") }
    var restore by remember { mutableStateOf<CloudRow?>(null) }
    var remove by remember { mutableStateOf<List<CloudRow>>(emptyList()) }
    var make by remember { mutableStateOf(false) }
    var advanced by rememberSaveable { mutableStateOf(false) }
    val inspection by vm.inspection.collectAsState()
    val options = buildList {
        if (data) {
            if (signed) add("클라우드 백업")
            add("저장 공간")
        } else {
            if (signed) add("연결 기기")
            if (state.conflicts.isNotEmpty() || advanced) add("변경 확인")
            if (advanced) {
                add("전송 대기")
                add("악보 이력")
            }
        }
    }
    if (data) {
        Text("보관함 관리", style = MaterialTheme.typography.titleMedium)
    } else {
        if (state.conflicts.isNotEmpty()) {
            Text("확인할 변경 ${state.conflicts.size}건", color = MaterialTheme.colorScheme.error)
            val photos = state.photoConflicts.size
            val other = state.conflicts.size - photos
            Caption(listOfNotNull(
                "사진 ${photos}건".takeIf { photos > 0 },
                "기타 변경 ${other}건".takeIf { other > 0 },
            ).joinToString(" · ") + "  |  같은 쪽의 이전 버전도 따로 세요.")
        }
        if (signed && state.queue.isNotEmpty()) {
            val songs = state.queue.count { it.song != 0L }
            Caption("전송 대기 · " + listOfNotNull(
                "${songs}곡".takeIf { songs > 0 },
                "보관함".takeIf { songs < state.queue.size },
            ).joinToString(" 및 "))
        }
        TextButton({
            advanced = !advanced
            if (!advanced && section != "연결 기기" && section != "변경 확인") section = ""
        }, Modifier.fillMaxWidth()) {
            Text(if (advanced) "고급 설정 접기" else "고급 설정", Modifier.weight(1f))
            Icon(if (advanced) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null)
        }
        if (advanced) {
            Caption("이전 악보 ${state.versions.size}개")
            advancedActions()
            OutlinedButton(vm::inspect, enabled = !busy) { Text("악보·기록 무결성 검사") }
            if (inspection.isNotEmpty()) Caption(inspection)
        }
    }
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        options.forEach { label ->
            FilterChip(selected = label == section, onClick = { section = if (label == section) "" else label },
                label = { Text(label) })
        }
    }
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (message.isNotBlank()) Text(message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
    fun title(id: Long) = study.byId[id]?.title ?: "보관함"
    when (section.takeIf { it in options }) {
        "전송 대기" -> {
            if (state.queue.isEmpty()) Caption("전송을 기다리는 변경이 없어요.")
            if (!signed) Caption("Google 로그인 후 기기에 저장한 변경을 보낼 수 있어요.")
            state.queue.forEach { row ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(title(row.song))
                        Caption(row.json().optString("label").ifBlank {
                            when (row.kind) {
                                "practicePosition" -> "이어보기 위치"
                                "pageVersions" -> "악보 이력"
                                "backups" -> "백업 정리"
                                else -> "변경 사항"
                            }
                        } + " · " + row.at.whenText())
                    }
                    TextButton({ vm.retry(row.song.takeIf { it > 0 }) }, enabled = signed && !busy && state.online) {
                        Text("다시 전송")
                    }
                }
            }
        }
        "변경 확인" -> {
            if (state.conflicts.isEmpty()) Caption("선택이 필요한 변경이 없어요.")
            KeepPhotosButton(state.photoConflicts, busy, vm::keepPhotos)
            state.changes.forEach { row ->
                val data = row.json()
                val key = data.optString("field")
                val label = fieldLabels[key] ?: key
                Text("${title(row.song)} · $label", style = MaterialTheme.typography.titleSmall)
                Caption("같은 항목이 두 기기에서 바뀌었어요. 유지할 값을 고르세요.")
                for (other in listOf(false, true)) {
                    val value = data.optString(if (other) "other" else "mine").takeUnless { it == "null" || it.isBlank() }
                    val display = when {
                        value == null -> "비어 있음"
                        key == "inRoutine" -> if (value == "true") "목록에 포함" else "목록에서 제외"
                        key == "trashedAt" -> "휴지통으로 이동"
                        key == "stage" -> com.example.littlestar.domain.model.Stage.entries.find { it.name == value }?.label ?: value
                        else -> value
                    }
                    OutlinedButton({ vm.choose(row, other) }, Modifier.fillMaxWidth(), enabled = !busy) {
                        Text((if (other) "두 번째 값  ·  " else "첫 번째 값  ·  ") + display)
                    }
                }
            }
            VersionList(state.pageConflicts, vm, busy)
        }
        "악보 이력" -> {
            if (state.versions.isEmpty()) Caption("악보를 교체하면 이전 사진과 필기가 여기에 보관돼요.")
            VersionList(state.versions, vm, busy)
        }
        "연결 기기" -> {
            Caption("이 계정으로 동기화한 기기의 최근 성공 시각이에요.")
            state.devices.forEach { device ->
                val suffix = if (device.id == app.syncPreferences.deviceId) " · 이 기기" else ""
                Text(device.json().optString("name") + suffix)
                Caption(device.at.whenText())
            }
            if (state.devices.isEmpty()) Caption("먼저 지금 동기화를 실행해 주세요.")
        }
        "클라우드 백업" -> {
            val interval by vm.interval.collectAsState()
            Text("이 기기에서 자동 백업")
            Caption("데이터 요금이 없는 네트워크에서 배터리가 충분할 때 실행돼요. 선택하면 첫 백업을 예약해요.")
            Choices(listOf(0, 1, 7), interval, { when (it) { 0 -> "끄기"; 1 -> "매일"; else -> "매주" } }, vm::schedule)
            Caption("현재 악보와 필기, 레슨, 연습 기록 및 개인 연습 녹음을 날짜별로 보관해요.")
            Button({ make = true }, enabled = !busy && state.online) { Text("클라우드에 백업") }
            for (row in state.backups) {
                HorizontalDivider()
                Text(row.at.whenText())
                Caption("${row.json().optString("device")} · ${row.sizeText()}")
                Row {
                    TextButton({ restore = row }, enabled = !busy && state.online) { Text("백업 복원") }
                    TextButton({ remove = listOf(row) }, enabled = !busy && state.online) { Text("삭제") }
                }
            }
        }
        "저장 공간" -> {
            val versions = state.versions.filterNot { it.dirty }.sumOf { it.json().optLong("bytes") }
            val backups = state.backups.sumOf { it.json().optLong("bytes") }
            if (signed) {
                Text("클라우드 보관 파일  ${(versions + backups).bytesText()}")
                Caption("악보 이력 ${versions.bytesText()}  ·  백업 ${backups.bytesText()}")
            }
            val active by produceState<Long?>(null, versions, backups, state.last) {
                value = app.cloud.localBytes()
            }
            active?.let { Caption("이 기기의 악보·필기·연습 녹음  ${it.bytesText()}") }
            if (signed) {
                Caption("현재 원본은 보관 파일 정리에서 제외돼요.")
                Text("보관 기간", Modifier.padding(top = 10.dp))
                Choices(listOf(30, 90, 180, 365), days, { "${it}일" }, vm::days)
                val expired = state.expired(days)
                Caption("최근 백업 한 개와 미해결 충돌은 남겨요. 확인을 눌러야 파일을 삭제해요.")
                OutlinedButton({ remove = expired }, enabled = expired.isNotEmpty() && !busy && state.online) {
                    Text("${expired.size}개 정리 · ${expired.sumOf { it.json().optLong("bytes") }.bytesText()}")
                }
            }
        }
    }
    if (make) Confirm("클라우드에 백업", "현재 기기의 자료를 계정에 업로드해요. 파일 크기에 따라 데이터가 많이 사용될 수 있어요.",
        "백업", { make = false }, vm::backup)
    restore?.let { row ->
        Confirm("${row.at.whenText()} 백업 복원",
            "현재 보관함을 기기 백업에 저장한 후 선택한 백업으로 교체해요. 이전 기기 백업은 덮어써요. 복원 후 앱이 재시작되고 자동 동기화가 꺼져요. 다시 켜면 서버의 변경이 반영될 수 있어요.",
            "복원", { restore = null }) { vm.restore(row) }
    }
    if (remove.isNotEmpty()) {
        val selected = remove
        Confirm("보관 파일 ${selected.size}개 삭제",
            "선택한 이전 악보 또는 백업을 클라우드에서 영구 삭제해요. 다른 기기에서도 해당 이력이 사라져요. 현재 악보는 유지돼요.",
            "삭제", { remove = emptyList() }) { vm.remove(selected) }
    }
}

@Composable
private fun KeepPhotosButton(rows: List<CloudRow>, busy: Boolean, keep: (List<CloudRow>) -> Unit) {
    // 더 보기에 숨겨진 사진을 포함하되, 창을 연 이후 새로 도착한 사진은 선택하지 않는다.
    var selection by remember { mutableStateOf<List<CloudRow>?>(null) }
    if (rows.size > 1) {
        Button({ selection = rows }, Modifier.fillMaxWidth(), enabled = !busy) {
            Text("사진 ${rows.size}건 현재 유지")
        }
    }
    selection?.let { selected ->
        val groups = remember(selected) { selected.groupBy { it.song } }
        val pageCount = remember(selected) { selected.distinctBy { it.song to it.json().optInt("order") }.size }
        val inkCount = remember(selected) { selected.count { it.json().optBoolean("ink") } }
        var expanded by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { selection = null },
            title = { Text("현재 악보를 유지할까요?") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("${groups.size}곡 · ${pageCount}쪽 · 사진 ${selected.size}건\n이전 사진 중 필기 포함 ${inkCount}건")
                    Text("현재 악보와 필기는 그대로 두고 이전 사진은 ‘악보 이력’에 보관해요.")
                    Text("필기 충돌, 삭제, 진도, 숙제는 제외해요. 서로 다른 사진도 포함될 수 있어요.")
                    TextButton({ expanded = !expanded }) { Text(if (expanded) "대상 접기" else "대상 곡과 쪽 보기") }
                    if (expanded) groups.values.forEach { group ->
                        val orders = group.map { it.json().optInt("order") }.distinct().sorted()
                        Text("${group.first().json().optString("title", "악보")} · ${orders.joinToString(", ")}쪽")
                    }
                }
            },
            confirmButton = {
                TextButton({ selection = null; keep(selected) }, enabled = !busy) {
                    Text("${selected.size}건 유지")
                }
            },
            dismissButton = { TextButton({ selection = null }) { Text("취소") } },
        )
    }
}

@Composable
internal fun VersionList(rows: List<CloudRow>, vm: CloudViewModel, busy: Boolean) {
    var compare by remember { mutableStateOf<CloudRow?>(null) }
    var recover by remember { mutableStateOf<CloudRow?>(null) }
    val message by vm.message.collectAsState()
    val previews by vm.previews.collectAsState()
    val working by vm.working.collectAsState()
    var limit by remember { mutableIntStateOf(8) }
    for (row in rows.take(limit)) {
        val info = row.json()
        HorizontalDivider(Modifier.padding(vertical = 6.dp))
        Text("${info.optString("title")} · ${info.optInt("order")}쪽", style = MaterialTheme.typography.titleSmall)
        Caption("${row.at.whenText()} · ${info.optString("reason")}" + if (info.optBoolean("ink")) " · 필기 포함" else "")
        FlowRow(Modifier.fillMaxWidth()) {
            TextButton({ compare = row; vm.preview(row) }, enabled = !busy && !working && row.song > 0) { Text("비교") }
            TextButton({ recover = row }, enabled = !busy && !working && row.song > 0) { Text("이 버전 복원") }
            if (info.optBoolean("conflict")) TextButton({ vm.keep(row) }, enabled = !busy && !working) { Text("현재 유지") }
        }
    }
    if (rows.size > limit) TextButton({ limit += 8 }) { Text("더 보기") }
    compare?.let { row ->
        AlertDialog(onDismissRequest = { compare = null }, title = { Text("악보 사진 비교") }, text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (working) LinearProgressIndicator()
                else if (previews == null) Text(message)
                else {
                    Text("현재 사진")
                    PreviewImage(previews?.first)
                    Text("${row.at.whenText()} 저장본")
                    PreviewImage(previews?.second)
                    Caption("사진만 표시해요. 복원할 때는 당시 필기도 함께 적용돼요.")
                }
            }
        }, confirmButton = { TextButton({ compare = null; recover = row }, enabled = !working && previews != null) {
            Text("이 버전 복원")
        } }, dismissButton = { TextButton({ compare = null }) { Text("닫기") } })
    }
    recover?.let { row ->
        Confirm("${row.json().optInt("order")}쪽 복원", "이 쪽의 사진과 필기를 당시 상태로 되돌려요. 지금 상태도 이력에 남겨요.",
            "복원", { recover = null }) { vm.recover(row) }
    }
}

@Composable
private fun PreviewImage(bytes: ByteArray?) {
    if (bytes == null) { Caption("현재 사진 없음"); return }
    val bitmap by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, bytes) {
        value = withContext(Dispatchers.Default) {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
            while (maxOf(opts.outHeight, opts.outWidth) / opts.inSampleSize.coerceAtLeast(1) > 1440) {
                opts.inSampleSize = opts.inSampleSize.coerceAtLeast(1) * 2
            }
            opts.inJustDecodeBounds = false
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)?.asImageBitmap()
        }
    }
    bitmap?.let { Image(it, "악보 미리보기", Modifier.fillMaxWidth().heightIn(max = 350.dp)) }
}
