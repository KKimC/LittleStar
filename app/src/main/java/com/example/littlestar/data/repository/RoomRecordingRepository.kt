package com.example.littlestar.data.repository

import com.example.littlestar.core.util.AppDiagnostics
import com.example.littlestar.core.util.AppDiagnostics.Operation
import com.example.littlestar.data.local.dao.RecordingDao
import com.example.littlestar.domain.model.Recording
import com.example.littlestar.domain.repository.RecordingRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class RoomRecordingRepository(
    private val recordingDao: RecordingDao,
    private val diagnostics: AppDiagnostics = AppDiagnostics(),
    private val changed: suspend (Long, String) -> Unit = { _, _ -> },
) : RecordingRepository {

    override fun observeRecordings(sheetId: Long): Flow<List<Recording>> =
        recordingDao.observeBySheet(sheetId).map { list -> list.map { it.toDomain() } }

    override suspend fun insertRecording(recording: Recording): Long =
        diagnostics.measure(Operation.RECORD_SAVE, recording.sheetMusicId) {
            recordingDao.insert(recording.toEntity()).also { changed(recording.sheetMusicId, "연습 녹음") }
        }

    override suspend fun deleteRecording(recordingId: Long) {
        val id = recordingDao.getById(recordingId)?.sheetMusicId
        diagnostics.measure(Operation.RECORD_DELETE, id) {
            recordingDao.deleteById(recordingId)
            if (id != null) changed(id, "연습 녹음 삭제")
        }
    }

    override suspend fun getRecording(recordingId: Long): Recording? =
        recordingDao.getById(recordingId)?.toDomain()

    override suspend fun setRepresentativeRecording(sheetId: Long, recordingId: Long) {
        recordingDao.setRepresentativeForSheet(sheetId, recordingId)
        changed(sheetId, "대표 녹음")
    }

    override suspend fun clearRepresentativeRecording(sheetId: Long) {
        recordingDao.clearRepresentative(sheetId)
        changed(sheetId, "대표 녹음")
    }
}
