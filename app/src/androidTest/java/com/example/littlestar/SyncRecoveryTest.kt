package com.example.littlestar

import android.content.Context
import android.content.ContextWrapper
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.littlestar.data.local.PianoFlowDatabase
import com.example.littlestar.data.local.entity.SheetDirectoryEntity
import com.example.littlestar.data.local.entity.SheetMusicEntity
import com.example.littlestar.data.local.entity.SheetPageEntity
import com.example.littlestar.data.storage.RecordingFileStorage
import com.example.littlestar.data.storage.SheetFileStorage
import com.example.littlestar.data.sync.RemoteRecord
import com.example.littlestar.data.sync.SyncEngine
import com.example.littlestar.data.sync.SyncStore
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

/** 네트워크 실패 지점은 직접 지정하고 DB, 트랜잭션, 파일은 실제 Android 구현으로 검증한다. */
@RunWith(AndroidJUnit4::class)
class SyncRecoveryTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val temp = File(context.cacheDir, UUID.randomUUID().toString()).apply { mkdirs() }
    private val remote = TestStore()
    private val phone = Device("phone")
    private val tablet = Device("tablet")

    private inner class Device(name: String) {
        val db = Room.inMemoryDatabaseBuilder(context, PianoFlowDatabase::class.java).build()
        val local = object : ContextWrapper(context) {
            override fun getFilesDir() = File(temp, name)
        }
        val files = SheetFileStorage(local)
        val log = com.example.littlestar.core.util.AppDiagnostics()
        val engine = SyncEngine(db, files, RecordingFileStorage(local), remote, diagnostics = log)
        suspend fun add(created: Long = 1L): Long {
            val dir = db.sheetDirectoryDao().getAllOnce().firstOrNull()?.id
                ?: db.sheetDirectoryDao().insert(SheetDirectoryEntity(name = "악보", sortOrder = 1))
            return db.sheetMusicDao().insert(SheetMusicEntity(
                title = "Sonata", composer = null, directoryId = dir, czernyNumber = null,
                lessonNote = null, createdAt = created, updatedAt = created,
            ))
        }
        suspend fun replace(id: Long, content: String) {
            val path = files.savePages(id, listOf(content.toByteArray())).single()
            db.sheetPageDao().replaceForSheet(id, listOf(
                SheetPageEntity(sheetMusicId = id, pageOrder = 1, filePath = path),
            ))
        }
        suspend fun page() = files.toFile(db.sheetPageDao().getAllOnce().single().filePath)
        suspend fun sync(full: Boolean = false) {
            val result = engine.sync(full)
            assertNull(result.error)
        }
    }

    @After fun close() {
        phone.db.close()
        tablet.db.close()
        temp.deleteRecursively()
    }

    @Test fun songPurgeAlsoRemovesExercisePayload() = runBlocking {
        val song = phone.add()
        val notes = com.example.littlestar.data.repository.PracticeNotebook(phone.db) {}
        notes.save(com.example.littlestar.domain.model.Exercise(song,
            com.example.littlestar.domain.model.EntryType.QUESTION, "finger position"))
        phone.sync()
        tablet.sync()
        check(tablet.db.syncDao().rows("exercises").size == 1)
        phone.db.sheetMusicDao().deleteById(song)
        phone.sync()
        val deleted = remote.pull("exercises", 0L).single()
        check(deleted.deletedAt != null && deleted.fields["payload"] == "{}")
        tablet.sync()
        check(tablet.db.syncDao().rows("exercises").isEmpty())
    }

    @Test fun detailedTransfersMatchWithoutRemoteIdOrTitle() = runBlocking {
        phone.log.detail(true)
        tablet.log.detail(true)
        phone.add()
        phone.sync()
        tablet.sync()
        val upload = phone.log.snapshot().text()
        val download = tablet.log.snapshot().text()
        val match = upload.substringAfter("SHEET_UP match=", "").substringBefore(" ")
        check(match.isNotBlank() && "SHEET_DOWN match=$match " in download)
        val id = remote.pull("sheets", 0).single().remoteId
        check(listOf(upload, download).none { "Sonata" in it || id in it })
    }

    @Test fun duplicatePagesShareOneUploadAndAuditFlagsDamage() = runBlocking {
        phone.replace(phone.add(), "same")
        phone.replace(phone.add(2L), "same")
        phone.sync()
        check(remote.uploads == 1)
        check(phone.engine.cloud.inspect().contains("확인 필요 2쪽"))
        tablet.sync()
        check(tablet.db.sheetPageDao().getAllOnce().size == 2)
    }

    @Test fun failedUploadDoesNotPublishEmptyPage() = runBlocking {
        phone.replace(phone.add(), "A")
        remote.failUpload = true
        assertFalse(phone.engine.sync().success)
        assertTrue(remote.pull("pages", 0).isEmpty())
        remote.failUpload = false
        phone.sync()
        tablet.sync()
        val trace = phone.log.snapshot().text()
        check("SYNC FAIL" in trace && "SYNC OK" in trace && "pushed=" in trace && "Sonata" !in trace)
        check("SYNC OK" in tablet.log.snapshot().text() && "SYNC FAIL" !in tablet.log.snapshot().text())
        assertEquals("A", tablet.page().readText())
    }

    @Test fun failedDownloadRetriesAndReplacesSamePageNumber() = runBlocking {
        val id = phone.add()
        phone.replace(id, "original")
        phone.sync()
        tablet.sync()
        phone.replace(id, "rescan")
        phone.sync()
        remote.failDownload = true
        assertFalse(tablet.engine.sync().success)
        assertEquals("original", tablet.page().readText())
        remote.failDownload = false
        tablet.sync()
        assertEquals("rescan", tablet.page().readText())
        tablet.page().delete()
        tablet.sync()
        assertEquals("rescan", tablet.page().readText())
    }

    @Test fun sameTitlesAndParallelRunsKeepSeparateSongs() = runBlocking {
        phone.replace(phone.add(1), "A")
        phone.replace(phone.add(2), "B")
        awaitAll(async { phone.sync() }, async { phone.sync() })
        tablet.sync()
        tablet.sync(full = true)
        assertEquals(2, tablet.db.sheetMusicDao().count())
        assertEquals(2, tablet.db.sheetPageDao().getAllOnce().size)
        assertEquals(2, remote.pull("sheets", 0).size)
    }

    @Test fun localEditSurvivesOwnEchoAndDeletionPropagates() = runBlocking {
        val id = phone.add()
        phone.replace(id, "First")
        phone.sync()
        tablet.sync()
        phone.db.sheetMusicDao().updateLessonNote(id, "legato", System.currentTimeMillis())
        phone.sync()
        tablet.sync()
        assertEquals("legato", tablet.db.sheetMusicDao().getAllOnce().single().lessonNote)
        phone.db.sheetMusicDao().deleteById(id)
        phone.sync()
        tablet.sync()
        assertEquals(0, tablet.db.sheetMusicDao().count())
        assertTrue(tablet.db.sheetPageDao().getAllOnce().isEmpty())
    }

    @Test fun movingThenDeletingOldFolderDoesNotCascadeToMovedSong() = runBlocking {
        val id = phone.add()
        phone.replace(id, "First")
        phone.sync()
        tablet.sync()
        val folders = phone.db.sheetDirectoryDao()
        val old = folders.getAllOnce().single().id
        val new = folders.insert(SheetDirectoryEntity(name = "Etudes", sortOrder = 2))
        phone.db.sheetMusicDao().moveToDirectory(id, new)
        folders.deleteById(old)
        phone.sync()
        tablet.sync()
        assertEquals("Etudes", tablet.db.sheetDirectoryDao().getAllOnce().single().name)
        assertEquals("First", tablet.page().readText())
    }

    @Test fun concurrentFirstPagesAreBothKept() = runBlocking {
        val id = phone.add()
        phone.sync()
        tablet.sync()
        phone.replace(id, "A")
        tablet.replace(tablet.db.sheetMusicDao().getAllOnce().single().id, "B")
        phone.sync()
        tablet.sync()
        phone.sync()
        listOf(phone, tablet).forEach { device ->
            val pages = device.db.sheetPageDao().getAllOnce()
            assertEquals(listOf(1, 2), pages.map { it.pageOrder })
            assertEquals(listOf("A", "B"), pages.map { device.files.toFile(it.filePath).readText() })
        }
    }

    @Test fun failedMetadataWriteCanBeRetried() = runBlocking {
        phone.add()
        remote.failWrite = true
        assertFalse(phone.engine.sync().success)
        remote.failWrite = false
        phone.sync()
        tablet.sync()
        assertEquals(1, tablet.db.sheetMusicDao().count())
    }

    @Test fun isolatedRetryLeavesOtherSongInQueue() = runBlocking {
        val a = phone.add(4)
        val b = phone.add(5)
        phone.replace(a, "A")
        phone.replace(b, "B")
        phone.engine.cloud.queue(a, "A")
        phone.engine.cloud.queue(b, "B")
        remote.failUpload = true
        check(!phone.engine.sync(song = a).success)
        remote.failUpload = false
        check(phone.engine.sync(song = a).success)
        check(phone.db.syncDao().rows("pending").single().song == b)
        check(remote.pull("pages", 0).size == 1)
        phone.sync()
        tablet.sync()
        check(tablet.db.sheetMusicDao().count() == 2)
    }

    @Test fun concurrentPhotoAndInkHaveRecoverableCopies() = runBlocking {
        val id = phone.add()
        phone.replace(id, "start")
        phone.sync()
        tablet.sync()
        phone.page().writeText("A")
        tablet.page().writeText("B")
        val ink = File(tablet.page().parentFile, "page-001-ink.dat")
        ink.writeText("blue")
        File(phone.page().parentFile, "page-001-ink.dat").writeText("red")
        phone.sync()
        tablet.sync()
        check(tablet.page().readText() == "A")
        check(ink.readText() == "red")
        val row = tablet.db.syncDao().rows("pageVersions").single { it.payload.contains("사진 충돌") }
        check(tablet.engine.cloud.compare(row).second.decodeToString() == "B")
        tablet.engine.cloud.restoreVersion(row)
        check(tablet.page().readText() == "B" && ink.readText() == "blue")
        tablet.sync()
        phone.sync()
        check(phone.page().readText() == "B")
    }

    @Test fun changedSheetSurvivesRemotePurge() = runBlocking {
        val id = phone.add()
        phone.replace(id, "start")
        phone.sync()
        tablet.sync()
        tablet.page().writeText("unsent")
        phone.db.sheetMusicDao().deleteById(id)
        phone.sync()
        tablet.sync()
        check(tablet.page().readText() == "unsent")
        check(tablet.db.syncDao().rows("notice").isNotEmpty())
        phone.sync()
        check(phone.page().readText() == "unsent")
    }

    private class TestStore : SyncStore {
        var uploads = 0
        var failUpload = false
        var failDownload = false
        var failWrite = false
        private val blobs = mutableMapOf<String, ByteArray>()
        private val docs = mutableMapOf<Pair<String, String>, RemoteRecord>()
        private var time = 0L
        override fun isConfigured() = true
        override fun currentUid() = "test"
        override suspend fun pull(collection: String, since: Long, limit: Int) =
            docs.filterKeys { it.first == collection }.values.filter { it.updatedAt > since }
        override suspend fun upsert(collection: String, remoteId: String, fields: Map<String, Any?>) {
            check(!failWrite)
            val key = collection to remoteId
            val data = docs[key]?.fields.orEmpty() + fields
            docs[key] = RemoteRecord(remoteId, ++time, data["deletedAt"] as? Long, data)
        }
        override suspend fun uploadBytes(path: String, bytes: ByteArray) {
            uploads++
            check(!failUpload)
            blobs[path] = bytes
        }
        override suspend fun downloadBytes(path: String): ByteArray? = if (failDownload) null else blobs[path]
    }
}
