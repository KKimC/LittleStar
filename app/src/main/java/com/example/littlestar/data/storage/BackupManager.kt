package com.example.littlestar.data.storage

import android.content.Context
import androidx.room.withTransaction
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import com.example.littlestar.data.local.PianoFlowDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * 앱 데이터(Room DB + 악보 이미지 + 필기 + 녹음)를 단일 ZIP 파일로 백업/복원한다.
 *
 * 최신 백업 하나만 유지한다(같은 파일을 덮어쓴다).
 * DB는 WAL 모드이므로 .db와 함께 -wal 파일까지 함께 저장한다.
 */
class BackupManager(
    private val context: Context,
    private val archive: File? = null,
    private val lock: Mutex = Mutex(),
    private val source: PianoFlowDatabase? = null,
) {
    fun forArchive(file: File) = BackupManager(context, file, lock, source)

    private val backupFile: File
        get() = archive ?: File(context.getExternalFilesDir(null) ?: context.filesDir, BACKUP_FILE_NAME)

    /** DB 쓰기를 잠시 막고 파일을 담는다. ZIP을 끝까지 쓴 경우에만 이전 백업을 교체한다. */
    suspend fun backup(): Boolean = lock.withLock {
        withContext(Dispatchers.IO) {
            val temp = File(backupFile.parentFile, "backup.tmp")
            try {
                val database = source ?: PianoFlowDatabase.getInstance(context)
                database.withTransaction {
                    ZipOutputStream(temp.outputStream().buffered()).use { zip ->
                        addDatabaseFiles(zip)
                        addFiles(zip, "sheets")
                        addFiles(zip, "recordings")
                        addFiles(zip, "versions")
                    }
                }
                temp.renameTo(backupFile)
            } catch (e: Exception) {
                false
            } finally {
                temp.delete()
            }
        }
    }

    /** 백업 파일에서 복원하고 성공 여부를 반환한다. 복원 후 앱 재시작이 필요하다. */
    suspend fun restore(): Boolean = lock.withLock { restoreLocked() }

    private suspend fun restoreLocked(): Boolean = withContext(Dispatchers.IO) {
        if (!backupFile.exists()) return@withContext false
        runCatching {
            val staging = File(context.cacheDir, "restore").apply {
                deleteRecursively()
                mkdirs()
            }

            ZipInputStream(backupFile.inputStream()).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    require(entry.name.substringBefore('/') in setOf("sheets", "database", "recordings", "versions"))
                    require(entry.name.split('/').none { it == ".." } && !entry.name.startsWith('/'))
                    val target = File(staging, entry.name)
                    if (!target.canonicalPath.startsWith(staging.canonicalPath + File.separator)) {
                        throw SecurityException("잘못된 백업 파일 경로")
                    }
                    if (entry.isDirectory) {
                        target.mkdirs()
                    } else {
                        target.parentFile?.mkdirs()
                        target.outputStream().use { zip.copyTo(it) }
                    }
                    zip.closeEntry()
                    entry = zip.nextEntry
                }
            }

            val stagedDb = File(staging, "database/$DB_NAME")
            if (!stagedDb.exists()) {
                staging.deleteRecursively()
                return@withContext false
            }

            // 기존 백업에는 녹음 폴더가 없으므로 그 경우 로컬 녹음 파일은 보존한다.
            val dbPath = context.getDatabasePath(DB_NAME)
            val targets = mutableListOf(dbPath, File(dbPath.path + "-wal"), File(dbPath.path + "-shm"))
            targets += File(context.filesDir, "sheets")
            if (File(staging, "recordings").isDirectory) targets += File(context.filesDir, "recordings")
            if (File(staging, "versions").isDirectory) targets += File(context.filesDir, "versions")
            // SQLite가 WAL을 포함한 사본을 실제로 열 수 있어야만 원본을 교체한다.
            android.database.sqlite.SQLiteDatabase.openDatabase(stagedDb.path, null,
                android.database.sqlite.SQLiteDatabase.OPEN_READWRITE).use { copy ->
                copy.rawQuery("PRAGMA quick_check", null).use {
                    check(it.moveToFirst() && it.getString(0) == "ok")
                }
                copy.rawQuery("SELECT count(*) FROM sheet_music", null).use { check(it.moveToFirst()) }
                check(copy.version in 5..13)
            }
            val original = File(staging, "previous").apply { check(mkdir()) }
            if (source != null) source.close() else PianoFlowDatabase.closeInstance()
            val moved = mutableListOf<File>()
            try {
                targets.forEach { target ->
                    val source = if (target.parentFile == dbPath.parentFile) File(staging, "database/$DB_NAME" + target.name.removePrefix(dbPath.name))
                        else File(staging, target.name)
                    if (target.exists()) check(target.renameTo(File(original, target.name)))
                    moved += target
                    if (source.exists() && !target.name.endsWith("-shm")) check(source.renameTo(target))
                }
            } catch (e: Exception) {
                moved.asReversed().forEach { target ->
                    target.deleteRecursively()
                    val prior = File(original, target.name)
                    if (prior.exists()) check(prior.renameTo(target))
                }
                throw e
            }
            staging.deleteRecursively()
            true
        }.getOrDefault(false)
    }

    /** 마지막 백업 시각(epoch millis). 백업이 없으면 null. */
    fun lastBackupTimeMillis(): Long? =
        if (backupFile.exists()) backupFile.lastModified() else null

    private fun addDatabaseFiles(zip: ZipOutputStream) {
        val dbFile = context.getDatabasePath(DB_NAME)
        check(dbFile.isFile)
        listOf(dbFile, File(dbFile.path + "-wal"))
            .filter { it.exists() }
            .forEach { file ->
                zip.putNextEntry(ZipEntry("database/$DB_NAME" + file.name.removePrefix(dbFile.name)))
                file.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
    }

    private fun addFiles(zip: ZipOutputStream, folder: String) {
        zip.putNextEntry(ZipEntry("$folder/"))
        zip.closeEntry()
        val sheetsDir = File(context.filesDir, folder)
        if (!sheetsDir.exists()) return
        sheetsDir.walkTopDown()
            .filter { it.isFile && it.extension !in setOf("tmp", "part", "incoming") }
            .forEach { file ->
                val relative = file.relativeTo(context.filesDir).path.replace(File.separatorChar, '/')
                zip.putNextEntry(ZipEntry(relative))
                file.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
    }

    companion object {
        const val DB_NAME = "pianoflow.db"
        const val BACKUP_FILE_NAME = "pianoflow-backup.zip"
    }
}
