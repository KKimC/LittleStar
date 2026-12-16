package com.example.littlestar.feature.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.littlestar.di.LocalAppContainer
import com.example.littlestar.feature.sync.cloudViewModel

internal enum class SettingsPage(val title: String, val icon: ImageVector, val hint: String) {
    ACCOUNT("계정 및 동기화", Icons.Default.Cloud, "Google 로그인"),
    PRACTICE("연습 설정", Icons.Default.Piano, "일일 목표 · 녹음 중 메트로놈"),
    DISPLAY("화면 설정", Icons.Default.Contrast, "사용 모드 · 화면 테마"),
    LAKE("별빛 호수", Icons.Default.AutoAwesome, "표시 범위 · 움직임 줄이기"),
    DATA("데이터 관리", Icons.Default.Inventory2, "백업과 복원 · 저장 공간 · 휴지통"),
    ABOUT("앱 정보", Icons.Default.Info, "버전 · 진단 기록"),
}

@Composable
internal fun SettingsMenu(active: SettingsPage?, modifier: Modifier, open: (SettingsPage) -> Unit) {
    val app = LocalAppContainer.current
    val cloud by cloudViewModel().state.collectAsState()
    val colors = MaterialTheme.colorScheme
    val email = app.syncAuth.email()
    val alert = cloud.conflicts.isNotEmpty()
    Column(modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SettingsPage.entries.forEach { item ->
            val account = item == SettingsPage.ACCOUNT
            val current = item == active
            val tint = when {
                account && alert -> colors.error
                account || current -> colors.primary
                else -> colors.secondary
            }
            if (item == SettingsPage.PRACTICE || item == SettingsPage.DATA) {
                Text(if (item == SettingsPage.PRACTICE) "사용 환경" else "관리",
                    Modifier.padding(start = 6.dp, top = 10.dp, bottom = 2.dp),
                    style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant)
            }
            Surface(
                onClick = { open(item) },
                modifier = Modifier.fillMaxWidth().semantics { selected = current },
                shape = MaterialTheme.shapes.medium,
                color = if (current) colors.primaryContainer else colors.surface,
                border = BorderStroke(1.dp, if (current) colors.primary.copy(alpha = .55f) else colors.outlineVariant),
            ) {
                Row(Modifier.padding(horizontal = 14.dp, vertical = if (account) 18.dp else 13.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Surface(shape = CircleShape, color = tint.copy(alpha = .12f)) {
                        Icon(item.icon, null, Modifier.padding(9.dp).size(20.dp), tint = tint)
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(item.title, style = MaterialTheme.typography.titleSmall)
                        if (account && email != null) Text(email, style = MaterialTheme.typography.bodySmall,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val hint = when {
                            !account -> item.hint
                            !app.syncAuth.isConfigured() -> "이 기기에 저장"
                            !cloud.signed -> "Google 로그인으로 기기 연결"
                            alert -> "확인할 변경 ${cloud.conflicts.size}건"
                            else -> cloud.status()
                        }
                        Text(hint, style = MaterialTheme.typography.bodySmall,
                            color = if (account) tint else colors.onSurfaceVariant)
                    }
                    Icon(Icons.Default.ChevronRight, null, Modifier.size(18.dp), tint = colors.onSurfaceVariant)
                }
            }
        }
    }
}
