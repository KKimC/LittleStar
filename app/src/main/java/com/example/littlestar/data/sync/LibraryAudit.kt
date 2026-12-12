package com.example.littlestar.data.sync

import android.graphics.BitmapFactory
import com.example.littlestar.data.local.PianoFlowDatabase
import com.example.littlestar.data.storage.SheetFileStorage

internal suspend fun auditLibrary(db: PianoFlowDatabase, files: SheetFileStorage): String {
    val sql = db.openHelper.readableDatabase
    val healthy = sql.query("PRAGMA quick_check").use { it.moveToFirst() && it.getString(0) == "ok" }
    val broken = sql.query("PRAGMA foreign_key_check").use { it.count }
    val songs = db.sheetMusicDao().getAllOnce().associateBy { it.id }
    val pages = db.sheetPageDao().getAllOnce()
    val links = db.syncDao().linksFor(SyncTable.PAGE.tableName).associateBy { it.localId }
    val missingLinks = db.syncDao().rows("exercises").count { it.song != 0L && it.song !in songs } +
        db.studyDao().allPlans().count { it.sheetId !in songs }
    val problems = mutableListOf<String>()
    val unique = mutableSetOf<String>()
    var duplicate = 0L
    for (page in pages) {
        val file = files.toFile(page.filePath)
        val label = "${songs[page.sheetMusicId]?.title ?: "미연결"} ${page.pageOrder}쪽"
        if (!file.isFile || file.length() == 0L) {
            problems += "$label 누락"
            continue
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        val digest = file.sha()
        if (!unique.add(digest)) duplicate += file.length()
        val prior = links[page.id]?.lastHash?.substringAfterLast('|')
        if (bounds.outWidth < 1 || bounds.outHeight < 1) problems += "$label 이미지 오류"
        else if (prior != null && digest != prior) problems += "$label 마지막 동기화본과 다름"
    }
    return listOf("DB ${if (healthy) "정상" else "확인 필요"} · 연결 오류 ${broken + missingLinks}건",
        "악보 ${pages.size}쪽 · 확인 필요 ${problems.size}쪽 · 중복 ${duplicate / 1024} KB")
        .plus(problems.take(10)).joinToString("\n")
}
