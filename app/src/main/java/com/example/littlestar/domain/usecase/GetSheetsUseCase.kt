package com.example.littlestar.domain.usecase

import com.example.littlestar.core.util.naturalCompare
import com.example.littlestar.domain.repository.SettingsRepository
import com.example.littlestar.domain.model.SheetDirectory
import com.example.littlestar.domain.model.legacyCzerny
import com.example.littlestar.domain.model.Plan
import com.example.littlestar.domain.model.SheetWithPractice
import com.example.littlestar.domain.repository.PracticeRepository
import com.example.littlestar.domain.repository.SheetRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

data class Library(
    val directories: List<SheetDirectory> = emptyList(),
    val selectedId: Long? = null,
    val sheets: List<SheetWithPractice> = emptyList(),
    val latest: SheetWithPractice? = null,
    val visibleIds: Set<Long> = emptySet(),
)

/**
 * 악보 보관함 조회 유스케이스.
 * 디렉토리 목록과, 곡 정보 + 누적 연습 시간 + 등록 페이지 수를 합친 목록을 제공한다.
 */
class GetSheetsUseCase(
    private val sheetRepository: SheetRepository,
    private val practiceRepository: PracticeRepository,
    private val settings: SettingsRepository,
    private val plans: Flow<Map<Long, Plan>>,
) {
    // 화면을 바꾸거나 다시 열어도 보관함과 스캐너가 같은 폴더를 가리킨다.
    fun selectDirectory(id: Long) = settings.selectDirectory(id)

    fun library(): Flow<Library> = combine(
        directories(), settings.selectedDirectory, allSheets(), plans,
    ) { dirs, selected, songs, plans ->
        val all = songs.filter { plans[it.sheet.id]?.visible ?: !it.sheet.legacyCzerny() }
        val id = selected?.takeIf { key -> dirs.any { it.id == key } }
            ?: all.latestScore()?.sheet?.directoryId ?: dirs.firstOrNull()?.id
        val visible = all.filter { it.sheet.directoryId == id }
            .sortedWith { a, b -> naturalCompare(a.sheet.title, b.sheet.title) }
        Library(dirs, id, visible, visible.latestScore(), all.map { it.sheet.id }.toSet())
    }

    private fun List<SheetWithPractice>.latestScore() =
        asSequence().filter { it.pageCount > 0 }.maxByOrNull { it.sheet.createdAt }

    fun directories(): Flow<List<SheetDirectory>> = sheetRepository.observeDirectories()

    suspend fun addDirectory(name: String): Long = sheetRepository.insertDirectory(name)

    fun allSheets(): Flow<List<SheetWithPractice>> = combine(
        sheetRepository.observeAllSheets(),
        practiceRepository.observeTotalsBySheet(),
        sheetRepository.observePageCounts(),
    ) { sheets, totals, pageCounts ->
        val totalMap = totals.associate { it.sheetMusicId to (it.totalSeconds ?: 0L) }
        val countMap = pageCounts.associate { it.sheetMusicId to it.count }
        sheets.map { sheet ->
            SheetWithPractice(
                sheet = sheet,
                totalPracticeMinutes = ((totalMap[sheet.id] ?: 0L) / 60L).toInt(),
                pageCount = countMap[sheet.id] ?: 0,
            )
        }
    }
}
