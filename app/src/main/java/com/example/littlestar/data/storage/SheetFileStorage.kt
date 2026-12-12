package com.example.littlestar.data.storage

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/**
 * 악보 이미지 파일을 앱 내부 저장소(filesDir/sheets)에 관리한다.
 *
 * 저장 구조:
 * ```
 * filesDir/sheets/sheet-{id}/{batch}-1.jpg
 * ```
 * Room에는 절대 경로가 아니라 "sheets/sheet-{id}/page-001.jpg" 형태의
 * 상대 경로만 저장한다.
 */
class SheetFileStorage(private val context: Context) {

    private val filesDir: File get() = context.filesDir

    /** 악보 id에 해당하는 상대 디렉터리 경로 */
    fun relativeDir(sheetId: Long): String = "sheets/sheet-$sheetId"

    /** 페이지 상대 경로 (pageOrder는 1부터) */
    fun pageRelativePath(sheetId: Long, pageOrder: Int): String =
        "sheets/sheet-$sheetId/page-%03d.jpg".format(pageOrder)

    /** 상대 경로를 절대 File로 변환 */
    fun toFile(relativePath: String): File = File(filesDir, relativePath)

    /** 교체하는 동안 기존 이미지는 그대로 두고, 새 파일을 모두 쓴 뒤 DB를 바꾼다. */
    suspend fun savePages(sheetId: Long, images: List<ByteArray>, start: Int = 0): List<String> =
        withContext(Dispatchers.IO) {
            require(images.isNotEmpty())
            val batch = UUID.randomUUID()
            val paths = images.indices.map { "${relativeDir(sheetId)}/$batch-${start + it + 1}.jpg" }
            try {
                toFile(relativeDir(sheetId)).mkdirs()
                images.forEachIndexed { index, bytes ->
                    require(bytes.isNotEmpty())
                    toFile(paths[index]).writeBytes(bytes)
                }
                paths
            } catch (e: Exception) {
                paths.forEach { toFile(it).delete() }
                throw e
            }
        }

    suspend fun removePages(paths: List<String>) = withContext(Dispatchers.IO) {
        paths.forEach { toFile(it).delete() }
    }

    suspend fun deleteSheet(sheetId: Long) = withContext(Dispatchers.IO) {
        toFile(relativeDir(sheetId)).deleteRecursively()
    }
}
