package com.example.littlestar.feature.scanner

import com.example.littlestar.core.util.AppDiagnostics
import com.example.littlestar.core.util.AppDiagnostics.Operation
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.littlestar.domain.model.SheetDirectory
import com.example.littlestar.domain.usecase.AppendSheetPagesUseCase
import com.example.littlestar.domain.usecase.ReplaceSheetPagesUseCase
import com.example.littlestar.domain.usecase.SaveScannedSheetUseCase
import com.example.littlestar.domain.usecase.GetSheetsUseCase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ScannerUiState(
    val pages: List<ByteArray> = emptyList(),
    val emptySlot: Long? = null,
    val fillSlot: Boolean = false,
    val pdfDigest: String? = null,
    val original: com.example.littlestar.domain.model.SheetPage? = null,
    val title: String = "",
    val composer: String = "",
    val isSaving: Boolean = false,
    val isReading: Boolean = false,
    val error: String? = null,
    val savedSheetId: Long? = null,
    val directories: List<SheetDirectory> = emptyList(),
    val selectedDirectoryId: Long? = null,
)

class ScannerViewModel internal constructor(
    private val saveScannedSheetUseCase: SaveScannedSheetUseCase,
    private val replaceSheetPagesUseCase: ReplaceSheetPagesUseCase,
    private val appendSheetPagesUseCase: AppendSheetPagesUseCase,
    private val getSheets: GetSheetsUseCase,
    private val replaceSheetId: Long?,
    private val appendSheetId: Long?,
    private val replacePageId: Long?,
    private val pdf: com.example.littlestar.data.storage.ScorePdf,
    private val diagnostics: AppDiagnostics,
    private val inbox: com.example.littlestar.data.storage.ScoreInbox,
) : ViewModel() {

    private val _uiState = MutableStateFlow(ScannerUiState())
    val uiState: StateFlow<ScannerUiState> = _uiState.asStateFlow()

    val isReplaceMode: Boolean get() = replaceSheetId != null
    val isAppendMode: Boolean get() = appendSheetId != null

    init {
        if (replacePageId != null && replaceSheetId != null) viewModelScope.launch {
            val page = replaceSheetPagesUseCase.page(replaceSheetId, replacePageId)
            _uiState.update { it.copy(original = page, error = if (page == null) "페이지를 다시 선택해 주세요." else null) }
        }
        viewModelScope.launch {
            getSheets.library().collect { library ->
                val dirs = library.directories
                _uiState.update { state ->
                    val selected = state.selectedDirectoryId
                        ?.takeIf { id -> dirs.any { it.id == id } }
                        ?: library.selectedId
                    state.copy(directories = dirs, selectedDirectoryId = selected)
                }
            }
        }
    }

    private var sharedHandled = false

    fun addPdf(uri: android.net.Uri, shared: Boolean = false) {
        val state = _uiState.value
        if (state.isSaving || state.isReading || state.pages.isNotEmpty() || (shared && sharedHandled)) return
        if (shared) sharedHandled = true
        _uiState.update { it.copy(isReading = true, error = null) }
        viewModelScope.launch {
            try {
                val score = pdf.read(uri, if (replacePageId != null) 1 else 20)
                val slot = if (!isReplaceMode && !isAppendMode && state.title.isBlank())
                    inbox.emptySlot(score.title) else null
                _uiState.update { it.copy(pages = score.pages, title = it.title.ifBlank { score.title },
                    pdfDigest = score.digest, emptySlot = slot, fillSlot = slot != null) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val reason = if (e is IllegalStateException || e is IllegalArgumentException) e.message else null
                _uiState.update { it.copy(error = reason ?: "PDF를 읽지 못했어요. 파일을 저장한 뒤 다시 선택하세요.") }
            } finally {
                _uiState.update { it.copy(isReading = false) }
            }
        }
    }

    fun addImages(count: Int, read: suspend (Int) -> ByteArray) {
        val state = _uiState.value
        if (state.isSaving || state.isReading || count == 0) return
        if (replacePageId != null && count + state.pages.size != 1) {
            _uiState.update { it.copy(error = "교체할 이미지 한 장만 선택하세요.") }
            return
        }
        if (count + state.pages.size > 20) {
            _uiState.update { it.copy(error = "한 번에 최대 20장까지 추가할 수 있습니다.") }
            return
        }
        _uiState.update { it.copy(isReading = true, error = null) }
        viewModelScope.launch {
            try {
                val pages = diagnostics.measure(Operation.PHOTO_READ, count = count) { List(count) { read(it) } }
                _uiState.update { it.copy(pages = it.pages + pages, emptySlot = null, fillSlot = false, pdfDigest = null) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(error = "가져오기 실패 · ${e.message.orEmpty()}") }
            } finally {
                _uiState.update { it.copy(isReading = false) }
            }
        }
    }

    fun removePage(index: Int) {
        _uiState.update { state ->
            if (state.isReading || state.isSaving) state
            else state.copy(pages = state.pages.filterIndexed { i, _ -> i != index }, error = null,
                emptySlot = null, fillSlot = false, pdfDigest = null,
                title = if (state.pdfDigest != null && state.pages.size == 1) "" else state.title)
        }
    }

    fun useSlot(value: Boolean) { _uiState.update { it.copy(fillSlot = value && it.emptySlot != null) } }
    fun updateTitle(title: String) { _uiState.update { it.copy(title = title, emptySlot = null, fillSlot = false) } }
    fun updateComposer(composer: String) { _uiState.update { it.copy(composer = composer) } }
    fun selectDirectory(id: Long) { _uiState.update { it.copy(selectedDirectoryId = id) } }

    fun save() {
        val state = _uiState.value
        if (state.isSaving || state.isReading || state.pages.isEmpty()) return
        _uiState.update { it.copy(isSaving = true, error = null) }
        viewModelScope.launch {
            try {
                val id = diagnostics.measure(Operation.SCAN_SAVE, replaceSheetId ?: appendSheetId,
                    state.selectedDirectoryId.takeIf { !isReplaceMode && !isAppendMode && !state.fillSlot }, state.pages.size) {
                    savePages(state)
                } ?: return@launch
                _uiState.update { it.copy(savedSheetId = id) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(isSaving = false, error = "저장하지 못했습니다. 저장 공간과 폴더를 확인하세요.") }
            }
        }
    }

    private suspend fun savePages(state: ScannerUiState): Long? {
        return when {
            state.fillSlot && state.emptySlot != null -> {
                val score = com.example.littlestar.domain.model.PdfScore(
                    state.title, state.pages, requireNotNull(state.pdfDigest))
                inbox.fillSlot(score, state.emptySlot) ?: run {
                    _uiState.update { it.copy(isSaving = false, fillSlot = false, emptySlot = null,
                        error = "이미 등록했거나 교재가 변경됐어요. 기존 악보를 확인해 주세요.") }
                    diagnostics.event(AppDiagnostics.Event.PAGE_CONFLICT)
                    return null
                }
            }
            appendSheetId != null -> {
                check(appendSheetPagesUseCase(appendSheetId, state.pages))
                appendSheetId
            }
            replaceSheetId != null && replacePageId != null -> {
                val page = requireNotNull(state.original)
                if (!replaceSheetPagesUseCase.replaceOne(page, state.pages.single())) {
                    _uiState.update { it.copy(isSaving = false, error = "페이지가 변경됐어요. 돌아가서 다시 선택해 주세요.") }
                    diagnostics.event(AppDiagnostics.Event.PAGE_CONFLICT)
                    return null
                }
                replaceSheetId
            }
            replaceSheetId != null -> {
                replaceSheetPagesUseCase(replaceSheetId, state.pages)
                replaceSheetId
            }
            else -> {
                val directoryId = requireNotNull(state.selectedDirectoryId)
                val newId = saveScannedSheetUseCase(
                    state.title.trim(), state.composer.trim().ifBlank { null }, directoryId, state.pages,
                )
                getSheets.selectDirectory(directoryId)
                newId
            }
        }
    }

    fun consumeSaved() { _uiState.update { it.copy(savedSheetId = null) } }
}
