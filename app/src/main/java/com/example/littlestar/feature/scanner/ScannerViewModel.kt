package com.example.littlestar.feature.scanner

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

class ScannerViewModel(
    private val saveScannedSheetUseCase: SaveScannedSheetUseCase,
    private val replaceSheetPagesUseCase: ReplaceSheetPagesUseCase,
    private val appendSheetPagesUseCase: AppendSheetPagesUseCase,
    private val getSheets: GetSheetsUseCase,
    private val replaceSheetId: Long?,
    private val appendSheetId: Long?,
    private val replacePageId: Long?,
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
                val pages = List(count) { read(it) }
                _uiState.update { it.copy(pages = it.pages + pages) }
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
            else state.copy(pages = state.pages.filterIndexed { i, _ -> i != index }, error = null)
        }
    }

    fun updateTitle(title: String) { _uiState.update { it.copy(title = title) } }
    fun updateComposer(composer: String) { _uiState.update { it.copy(composer = composer) } }
    fun selectDirectory(id: Long) { _uiState.update { it.copy(selectedDirectoryId = id) } }

    fun save() {
        val state = _uiState.value
        if (state.isSaving || state.isReading || state.pages.isEmpty()) return
        _uiState.update { it.copy(isSaving = true, error = null) }
        viewModelScope.launch {
            try {
                val id = when {
                    appendSheetId != null -> {
                        check(appendSheetPagesUseCase(appendSheetId, state.pages))
                        appendSheetId
                    }
                    replaceSheetId != null && replacePageId != null -> {
                        val page = requireNotNull(state.original)
                        if (!replaceSheetPagesUseCase.replaceOne(page, state.pages.single())) {
                            _uiState.update { it.copy(isSaving = false, error = "페이지가 변경됐어요. 돌아가서 다시 선택해 주세요.") }
                            return@launch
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
                _uiState.update { it.copy(savedSheetId = id) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(isSaving = false, error = "저장하지 못했습니다. 저장 공간과 폴더를 확인하세요.") }
            }
        }
    }

    fun consumeSaved() { _uiState.update { it.copy(savedSheetId = null) } }
}
