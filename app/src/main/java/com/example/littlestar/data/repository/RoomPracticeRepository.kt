package com.example.littlestar.data.repository

import com.example.littlestar.data.local.dao.PracticeSessionDao
import com.example.littlestar.domain.model.PracticeSession
import com.example.littlestar.domain.model.SheetPracticeTotal
import com.example.littlestar.domain.repository.PracticeRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class RoomPracticeRepository(
    private val practiceSessionDao: PracticeSessionDao,
    private val removeSession: (suspend (Long) -> Unit)? = null,
    private val changed: suspend (Long, String) -> Unit = { _, _ -> },
) : PracticeRepository {

    override fun observeSessions(sheetId: Long): Flow<List<PracticeSession>> =
        practiceSessionDao.observeBySheet(sheetId).map { list -> list.map { it.toDomain() } }

    override fun observeAllSessions(): Flow<List<PracticeSession>> =
        practiceSessionDao.observeAll().map { list -> list.map { it.toDomain() } }

    override fun observeTotalsBySheet(): Flow<List<SheetPracticeTotal>> =
        practiceSessionDao.observeTotalsBySheet()

    override suspend fun insertSession(session: PracticeSession): Long =
        practiceSessionDao.insert(session.toEntity())

    override suspend fun updateSession(session: PracticeSession) =
        practiceSessionDao.update(session.toEntity())

    override suspend fun deleteSession(sessionId: Long) {
        if (removeSession != null) return removeSession.invoke(sessionId)
        val song = practiceSessionDao.songId(sessionId)
        practiceSessionDao.deleteById(sessionId)
        if (song != null) changed(song, "연습 기록 삭제")
    }

    override suspend fun interruptRunningSessions() {
        for (row in practiceSessionDao.recoverable()) {
            practiceSessionDao.update(row.copy(status = com.example.littlestar.domain.model.PracticeSessionStatus.COMPLETED))
            changed(row.sheetMusicId, "중단 전까지 연습 기록 복구")
        }
        practiceSessionDao.interruptAllRunning()
    }
}
