package com.example.littlestar.feature.mode

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.Tablet
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.littlestar.core.design.components.PianoCard
import com.example.littlestar.core.design.components.LittleStarMark
import com.example.littlestar.core.design.components.skyBackdrop
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.example.littlestar.core.design.theme.Dimens
import com.example.littlestar.domain.model.AppMode

/**
 * 최초 실행 시 사용 모드를 고르는 화면.
 * 선택하면 로컬 설정에 저장되고, 이후 실행부터는 이 화면을 건너뛴다.
 * (설정 화면에서 언제든 변경 가능)
 */
@Composable
fun ModeSelectScreen(
    onSelect: (AppMode) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .skyBackdrop()
            .verticalScroll(rememberScrollState())
            .padding(Dimens.ScreenPadding),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        LittleStarMark(Modifier.size(60.dp))
        Spacer(Modifier.height(Dimens.ItemSpacing))
        Text(
            text = "LittleStar",
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(Dimens.SmallSpacing))
        Text(
            text = "사용할 기기를 선택하세요",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )

        Spacer(Modifier.height(Dimens.SectionSpacing))

        Column(
            modifier = Modifier.widthIn(max = 520.dp),
            verticalArrangement = Arrangement.spacedBy(Dimens.ItemSpacing),
        ) {
            ModeCard(
                icon = Icons.Filled.Tablet,
                title = "태블릿",
                description = "악보 뷰어 · 필기 · 녹음 · 메트로놈",
                onClick = { onSelect(AppMode.TABLET) },
            )
            ModeCard(
                icon = Icons.Filled.Smartphone,
                title = "휴대폰",
                description = "녹음 · 메트로놈 · 연습 기록 · 악보 관리",
                onClick = { onSelect(AppMode.PHONE) },
            )
        }
    }
}

@Composable
private fun ModeCard(
    icon: ImageVector,
    title: String,
    description: String,
    onClick: () -> Unit,
) {
    PianoCard(modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(40.dp),
            )
            Spacer(Modifier.width(Dimens.ItemSpacing))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
