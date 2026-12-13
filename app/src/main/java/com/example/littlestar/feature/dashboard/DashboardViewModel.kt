package com.example.littlestar.feature.dashboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.littlestar.domain.model.DashboardStats
import com.example.littlestar.domain.model.SheetDirectory
import com.example.littlestar.domain.model.SheetMusic
import com.example.littlestar.domain.model.SheetWithPractice
import com.example.littlestar.domain.repository.SheetRepository
import com.example.littlestar.domain.usecase.DeleteDirectoryUseCase
import com.example.littlestar.domain.usecase.GetDashboardStatsUseCase
import com.example.littlestar.domain.usecase.GetSheetsUseCase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.YearMonth

/** 악보 목록 정렬 기준 */
enum class SheetSortOrder { NAME, LATEST }

data class DashboardUiState(
    val stats: DashboardStats? = null,
    val directories: List<SheetDirectory> = emptyList(),
    val selectedDirectoryId: Long? = null,
    val sheets: List<SheetWithPractice> = emptyList(),
    val latest: SheetWithPractice? = null,
    val recentSheet: SheetMusic? = null,
    val displayedMonth: YearMonth = YearMonth.now(),
    val sortOrder: SheetSortOrder = SheetSortOrder.NAME,
)

class DashboardViewModel(
    getDashboardStats: GetDashboardStatsUseCase,
    private val getSheets: GetSheetsUseCase,
    private val sheetRepository: SheetRepository,
    private val deleteDirectoryUseCase: DeleteDirectoryUseCase,
) : ViewModel() {

    private data class Selection(
        val month: YearMonth = YearMonth.now(),
        val sortOrder: SheetSortOrder = SheetSortOrder.NAME,
    )

    private val selection = MutableStateFlow(Selection())

    val uiState: StateFlow<DashboardUiState> = combine(
        getDashboardStats(),
        getSheets.library(),
        selection,
    ) { stats, library, sel ->
        DashboardUiState(
            stats = stats,
            recentSheet = library.sheets.asSequence()
                .map { it.sheet }
                .filter { it.id in stats.lastPracticeBySheet }
                .maxByOrNull { stats.lastPracticeBySheet.getValue(it.id) },
            directories = library.directories,
            selectedDirectoryId = library.selectedId,
            latest = library.latest,
            sheets = when (sel.sortOrder) {
                SheetSortOrder.NAME -> library.sheets
                SheetSortOrder.LATEST -> library.sheets.sortedByDescending { it.sheet.createdAt }
            },
            displayedMonth = sel.month,
            sortOrder = sel.sortOrder,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DashboardUiState())

    fun selectDirectory(id: Long) {
        getSheets.selectDirectory(id)
    }

    fun addDirectory(name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            val id = getSheets.addDirectory(trimmed)
            getSheets.selectDirectory(id)
        }
    }

    fun renameDirectory(id: Long, name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch { sheetRepository.renameDirectory(id, trimmed) }
    }

    fun deleteDirectory(id: Long) {
        viewModelScope.launch {
            if (sheetRepository.getSheets(id).isEmpty()) deleteDirectoryUseCase(id)
        }
    }

    fun setSortOrder(order: SheetSortOrder) {
        selection.update { it.copy(sortOrder = order) }
    }

    fun previousMonth() { selection.update { it.copy(month = it.month.minusMonths(1)) } }

    fun nextMonth() { selection.update { it.copy(month = it.month.plusMonths(1)) } }
}
