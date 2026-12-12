package com.example.littlestar.feature.phone

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.littlestar.domain.model.PracticeSession
import com.example.littlestar.domain.model.PracticeSessionStatus
import com.example.littlestar.domain.repository.PracticeRepository
import com.example.littlestar.domain.repository.SheetRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** 화면 표시용 연습 기록 항목(세션 + 곡 제목). */
data class PhoneHistoryItem(
    val session: PracticeSession,
    val sheetTitle: String,
)

/**
 * 휴대폰 모드의 연습 기록 조회 화면 상태.
 * 완료된 연습 세션을 곡 제목과 함께 최신순으로 제공한다.
 */
class PhoneHistoryViewModel(
    private val practiceRepository: PracticeRepository,
    sheetRepository: SheetRepository,
) : ViewModel() {

    val items: StateFlow<List<PhoneHistoryItem>> = combine(
        practiceRepository.observeAllSessions(),
        sheetRepository.observeAllSheets(),
    ) { sessions, sheets ->
        val titleById = sheets.associate { it.id to it.title }
        sessions
            .filter { it.status == PracticeSessionStatus.COMPLETED && it.durationSeconds != null }
            .map { session ->
                PhoneHistoryItem(
                    session = session,
                    sheetTitle = titleById[session.sheetMusicId] ?: "삭제된 곡",
                )
            }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun deleteSession(sessionId: Long) {
        viewModelScope.launch { practiceRepository.deleteSession(sessionId) }
    }
}
