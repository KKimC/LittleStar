package com.example.littlestar.data.storage

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.work.WorkManager
import java.io.File

/** 구버전의 예약과 쓰기 권한만 해제한다. 연결했던 문서와 가져온 악보는 수정하지 않는다. */
internal object RetiredIntegrationCleanup {
    // LibraryContext의 기본 보관함, 게스트 및 해시로 분리된 계정을 모두 포함한다.
    private val legacy = Regex("""(?:(?:guest|[a-f0-9]{64})_)?(?:coach_guest|coach_account|dots_pdf)""")

    fun run(context: Context) {
        val done = File(context.noBackupFilesDir, "retired-import-cleanup-v1")
        if (done.exists()) return
        // 계정을 바꿨더라도 이전 Worker의 기본 태그는 동일하다. 일반 동기화와 백업은 유지한다.
        WorkManager.getInstance(context)
            .cancelAllWorkByTag("com.example.littlestar.data.sync.DotsWorker").result.get()
        val prefsDir = File(context.dataDir, "shared_prefs")
        val names = prefsDir.list()?.map { it.removeSuffix(".bak").removeSuffix(".xml") }
            ?.filter(legacy::matches)?.distinct() ?: return
        for (name in names) {
            val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)
            prefs.getString("document", null)?.let { raw ->
                val uri = Uri.parse(raw)
                val resolver = context.contentResolver
                if (resolver.persistedUriPermissions.any { it.uri == uri && it.isWritePermission }) {
                    resolver.releasePersistableUriPermission(uri, Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                }
            }
            if (!context.deleteSharedPreferences(name)) return
        }
        done.createNewFile()
    }
}
