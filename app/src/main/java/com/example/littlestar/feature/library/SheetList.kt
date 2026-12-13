package com.example.littlestar.feature.library

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material3.Icon
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import com.example.littlestar.data.storage.SheetImages
import com.example.littlestar.di.LocalAppContainer
import kotlinx.coroutines.flow.collectLatest
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.littlestar.core.design.theme.Dimens
import com.example.littlestar.core.util.formatMinutes
import com.example.littlestar.domain.model.SheetWithPractice

/**
 * 악보 목록. 한 곡을 탭하면 상세 화면으로 이동한다.
 * 홈에서 선택한 교재의 목록을 표시한다.
 */
@Composable
fun SheetList(
    sheets: List<SheetWithPractice>,
    onSheetClick: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        sheets.forEachIndexed { index, sheet ->
            SheetRow(sheet = sheet, onClick = { onSheetClick(sheet.sheet.id) })
            if (index != sheets.lastIndex) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
        }
    }
}

/** 선택한 폴더에서 가장 최근 등록한 악보. */
@Composable
fun RecentSheet(item: SheetWithPractice, open: (Long) -> Unit) {
    val container = LocalAppContainer.current
    Row(
        Modifier.fillMaxWidth().padding(vertical = 6.dp).clip(MaterialTheme.shapes.small)
            .background(MaterialTheme.colorScheme.primaryContainer).clickable { open(item.sheet.id) }
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 홈에서는 최근 악보의 첫 쪽만 작은 크기로 읽고, 폴더를 전환하면 이전 이미지를 비운다.
        key(item.sheet.id) {
            val cover by produceState<android.graphics.Bitmap?>(null, container) {
                container.sheetRepository.observePages(item.sheet.id).collectLatest { pages ->
                    value = pages.firstOrNull()?.let {
                        SheetImages.load(container.sheetFileStorage.toFile(it.filePath), 240)
                    }
                }
            }
            cover?.let { bitmap ->
                Image(bitmap.asImageBitmap(), null, Modifier.size(40.dp, 54.dp))
                Spacer(Modifier.width(12.dp))
            }
        }
        Text(
            text = "최근 등록 · ${item.sheet.title}  (${item.pageCount}쪽)",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
            maxLines = 2,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun SheetRow(
    sheet: SheetWithPractice,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = Dimens.ItemSpacing),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val digital = sheet.pageCount > 0
        val colors = MaterialTheme.colorScheme
        Box(Modifier.size(36.dp, 42.dp).clip(MaterialTheme.shapes.extraSmall)
            .background(if (digital) colors.primaryContainer else colors.surfaceVariant),
            contentAlignment = Alignment.Center) {
            Icon(if (digital) Icons.Filled.LibraryMusic else Icons.Outlined.Description,
                null, Modifier.size(20.dp), tint = if (digital) colors.primary else colors.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = sheet.sheet.title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            sheet.sheet.composer?.let { composer ->
                Spacer(Modifier.height(2.dp))
                Text(
                    text = composer,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (sheet.totalPracticeMinutes > 0) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "누적 연습 ${formatMinutes(sheet.totalPracticeMinutes)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }

        Text(
            text = if (digital) "${sheet.pageCount}쪽" else "종이 악보",
            modifier = Modifier.padding(start = 6.dp),
            style = MaterialTheme.typography.labelMedium,
            color = if (sheet.pageCount > 0) {
                MaterialTheme.colorScheme.onSurfaceVariant
            } else {
                MaterialTheme.colorScheme.secondary
            },
        )
    }
}
