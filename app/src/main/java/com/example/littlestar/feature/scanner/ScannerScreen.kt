package com.example.littlestar.feature.scanner

import android.app.Activity
import androidx.compose.runtime.produceState
import com.example.littlestar.data.storage.SheetImages
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.littlestar.core.design.components.PianoTopBar
import com.example.littlestar.core.design.theme.Dimens
import com.example.littlestar.di.LocalAppContainer
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult

/**
 * 악보 스캔 화면.
 * ML Kit Document Scanner로 페이지를 촬영하고, 제목/작곡가를 입력한 뒤
 * SaveScannedSheetUseCase를 통해 새 악보로 저장한다.
 */
@Composable
fun ScannerScreen(
    onBack: () -> Unit,
    onSaved: (Long) -> Unit,
    replaceSheetId: Long? = null,
    appendSheetId: Long? = null,
    replacePageId: Long? = null,
    sharedPdf: android.net.Uri? = null,
) {
    val container = LocalAppContainer.current
    val viewModel: ScannerViewModel = viewModel {
        ScannerViewModel(
            container.saveScannedSheetUseCase,
            container.replaceSheetPagesUseCase,
            container.appendSheetPagesUseCase,
            container.getSheetsUseCase,
            replaceSheetId,
            appendSheetId,
            replacePageId,
            container.scorePdf,
            container.diagnostics,
            container.scoreInbox,
        )
    }
    val uiState by viewModel.uiState.collectAsState()

    val context = LocalContext.current
    val app = context.applicationContext
    val single = replacePageId != null
    val busy = uiState.isSaving || uiState.isReading || (single && uiState.original == null)
    var confirmAll by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    androidx.activity.compose.BackHandler(enabled = uiState.isSaving) { }

    // ML Kit 문서 스캐너 클라이언트. 갤러리 가져오기도 허용하고, 최대 20페이지까지 JPEG로 스캔한다.
    val scanner = remember {
        GmsDocumentScanning.getClient(
            GmsDocumentScannerOptions.Builder()
                .setGalleryImportAllowed(true)
                .setPageLimit(if (single) 1 else 20)
                .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_JPEG)
                .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
                .build()
        )
    }

    var errorMessage by remember { mutableStateOf<String?>(null) }

    // ML Kit 문서 스캐너를 쓸 수 없는 기기/환경에서도 악보 이미지를 추가할 수 있도록
    // 갤러리/파일에서 이미지 여러 장을 선택하는 경로를 제공한다.
    val imagePickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        viewModel.addImages(uris.size) { SheetImages.read(app, uris[it]) }
    }

    val pdfPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.addPdf(uri)
    }
    LaunchedEffect(sharedPdf) {
        if (sharedPdf != null) viewModel.addPdf(sharedPdf, shared = true)
    }

    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val scanResult = GmsDocumentScanningResult.fromActivityResultIntent(result.data)
            val uris = scanResult?.pages?.map { it.imageUri }
            if (!uris.isNullOrEmpty()) {
                viewModel.addImages(uris.size) { SheetImages.read(app, uris[it]) }
            }
        }
    }

    fun startScan() {
        val activity = context as? Activity
        if (activity == null) {
            errorMessage = "스캐너를 시작할 수 없습니다."
            return
        }
        scanner.getStartScanIntent(activity)
            .addOnSuccessListener { intentSender ->
                launcher.launch(IntentSenderRequest.Builder(intentSender).build())
            }
            .addOnFailureListener { e ->
                errorMessage = "스캐너를 시작할 수 없습니다: ${e.message}"
            }
    }

    LaunchedEffect(uiState.savedSheetId) {
        uiState.savedSheetId?.let {
            container.markChanged(it, "악보 사진")
            viewModel.consumeSaved()
            onSaved(it)
        }
    }

    if (confirmAll) androidx.compose.material3.AlertDialog(
        onDismissRequest = { confirmAll = false }, title = { Text("전체 페이지 교체") },
        text = { Text("기존 페이지 전체가 새 이미지 ${uiState.pages.size}장으로 바뀝니다. 한 쪽만 바꾸려면 곡 화면에서 해당 쪽을 선택하세요.") },
        confirmButton = { androidx.compose.material3.TextButton({ confirmAll = false; viewModel.save() }) { Text("전체 교체") } },
        dismissButton = { androidx.compose.material3.TextButton({ confirmAll = false }) { Text("취소") } },
    )
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            PianoTopBar(
                title = when {
                    single -> "한 쪽 다시 촬영"
                    viewModel.isAppendMode -> "페이지 추가"
                    viewModel.isReplaceMode -> "페이지 다시 스캔"
                    else -> "악보 스캔"
                },
                onBack = { if (!uiState.isSaving) onBack() },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(Dimens.ScreenPadding),
            verticalArrangement = Arrangement.spacedBy(Dimens.ItemSpacing),
        ) {
            if (uiState.isReading) {
                CircularProgressIndicator()
                Text("악보를 불러오는 중이에요.")
            }
            (uiState.error ?: errorMessage)?.let { message ->
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            uiState.original?.let { page ->
                Text("${page.pageOrder}쪽만 교체합니다. 나머지 페이지와 연습 기록은 유지됩니다.")
                val original by produceState<android.graphics.Bitmap?>(null, page) {
                    value = SheetImages.load(container.sheetFileStorage.toFile(page.filePath), 768)
                }
                original?.let {
                    Text("기존 ${page.pageOrder}쪽", style = MaterialTheme.typography.labelMedium)
                    Image(it.asImageBitmap(), "기존 악보", Modifier.fillMaxWidth().height(158.dp), contentScale = ContentScale.Fit)
                }
                Text("필기는 유지됩니다. 기존 악보와 같은 범위로 잘라 주세요.", style = MaterialTheme.typography.bodySmall)
            }
            if (uiState.pages.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = Dimens.SectionSpacing),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = "촬영한 사진이나 Dots가 정리한 PDF를 악보로 등록하세요.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(Dimens.ItemSpacing))
                    Button(enabled = !busy, onClick = { startScan() }) {
                        Text("스캔 시작")
                    }
                    Spacer(Modifier.height(Dimens.SmallSpacing))
                    OutlinedButton(enabled = !busy, onClick = {
                        imagePickerLauncher.launch(arrayOf("image/*"))
                    }) {
                        Text("갤러리/파일에서 선택")
                    }
                    OutlinedButton(enabled = !busy, onClick = { pdfPicker.launch(arrayOf("application/pdf")) }) {
                        Text("PDF 악보 가져오기")
                    }
                    Text(if (single) "교체할 한 쪽만 담은 PDF를 선택하세요." else "한 파일 최대 20쪽 · 40MB",
                        style = MaterialTheme.typography.bodySmall)
                }
            } else {
                uiState.pages.forEachIndexed { index, bytes ->
                    val bitmap by produceState<android.graphics.Bitmap?>(null, bytes) {
                        value = SheetImages.preview(bytes)
                    }
                    Text(
                        text = if (single) "새 이미지" else "페이지 ${index + 1}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    bitmap?.let { preview ->
                        Image(
                            bitmap = preview.asImageBitmap(),
                            contentDescription = "페이지 ${index + 1}",
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(220.dp),
                            contentScale = ContentScale.Fit,
                        )
                    }
                    androidx.compose.material3.TextButton(
                        enabled = !busy, onClick = { viewModel.removePage(index) },
                    ) { Text("이 페이지 빼기") }
                }
                Spacer(Modifier.height(Dimens.SmallSpacing))
                if (!single) OutlinedButton(
                    enabled = !busy,
                    onClick = { imagePickerLauncher.launch(arrayOf("image/*")) },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("이미지 추가")
                }
            }

            if (uiState.emptySlot != null) {
                val number = com.example.littlestar.domain.model.condensedNumber(uiState.title)
                Text(uiState.title)
                FilterChip(selected = uiState.fillSlot, enabled = !busy,
                    onClick = { viewModel.useSlot(!uiState.fillSlot) },
                    label = { Text("간추린 체르니 ${number}번 빈 악보에 등록") })
                if (uiState.fillSlot) Text("기존 진도와 숙제가 유지돼요. 선택을 해제하면 새 악보로 저장해요.")
            }
            if (!viewModel.isReplaceMode && !viewModel.isAppendMode && !uiState.fillSlot) {
                OutlinedTextField(
                    value = uiState.title,
                    onValueChange = viewModel::updateTitle,
                    label = { Text("악보 제목") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )

                OutlinedTextField(
                    value = uiState.composer,
                    onValueChange = viewModel::updateComposer,
                    label = { Text("작곡가 (선택)") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )

                Text(
                    text = uiState.directories.firstOrNull { it.id == uiState.selectedDirectoryId }
                        ?.let { "저장 위치 · ${it.name}" } ?: "저장 위치를 선택하세요",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                if (uiState.directories.isEmpty()) {
                    Text("저장할 폴더가 없습니다. 태블릿 모드의 악보 보관함에서 폴더를 추가하세요.")
                }
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(Dimens.SmallSpacing),
                ) {
                    items(uiState.directories, key = { it.id }) { directory ->
                        FilterChip(
                            selected = directory.id == uiState.selectedDirectoryId,
                            enabled = !busy,
                            onClick = { viewModel.selectDirectory(directory.id) },
                            label = { Text(directory.name) },
                        )
                    }
                }
            }

            Button(
                onClick = { if (viewModel.isReplaceMode && !single) confirmAll = true else viewModel.save() },
                enabled = if (viewModel.isReplaceMode || viewModel.isAppendMode || uiState.fillSlot) {
                    !busy && uiState.pages.isNotEmpty()
                } else {
                    uiState.selectedDirectoryId != null && !busy && uiState.pages.isNotEmpty()
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (uiState.isSaving) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                    )
                } else {
                    Text(when {
                        single -> "${uiState.original?.pageOrder ?: ""}쪽 교체"
                        viewModel.isReplaceMode -> "전체 교체"
                        viewModel.isAppendMode -> "페이지 추가"
                        else -> "저장"
                    })
                }
            }
        }
    }
}
