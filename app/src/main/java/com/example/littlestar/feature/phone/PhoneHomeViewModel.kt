package com.example.littlestar.feature.phone

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.littlestar.domain.model.DashboardStats
import com.example.littlestar.domain.usecase.Library
import com.example.littlestar.domain.usecase.GetDashboardStatsUseCase
import com.example.littlestar.domain.usecase.GetSheetsUseCase
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn

/**
 * 휴대폰 홈 상태.
 * 디렉토리(탭)를 선택하면 해당 디렉토리의 악보 목록만 보여준다.
 * (메트로놈은 AppContainer의 공유 컨트롤러를 사용한다.)
 */
class PhoneHomeViewModel(
    getDashboardStats: GetDashboardStatsUseCase,
    private val getSheets: GetSheetsUseCase,
) : ViewModel() {

    val stats: StateFlow<DashboardStats?> = getDashboardStats()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val library = getSheets.library()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), Library())

    fun selectDirectory(id: Long) = getSheets.selectDirectory(id)
}
