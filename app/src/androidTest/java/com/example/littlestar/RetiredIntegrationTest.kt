package com.example.littlestar

import android.content.ContextWrapper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.littlestar.data.storage.RetiredIntegrationCleanup
import java.io.File
import java.util.UUID
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RetiredIntegrationTest {
    @Test fun upgradeRemovesOnlyOldConnectionSettings() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val key = UUID.randomUUID().toString()
        val root = app.cacheDir.resolve(key).apply { mkdirs() }
        val names = listOf("coach_guest", "guest_coach_account", "${"a".repeat(64)}_dots_pdf")
        val kept = listOf("practice_tools", "sync", "library_index", "unrelated_coach_guest")
        // 테스트 보관함에서만 설정 파일을 흉내 낸다.
        val context = object : ContextWrapper(app) {
            override fun getDataDir() = root
            override fun getNoBackupFilesDir() = root
            override fun getSharedPreferences(name: String, mode: Int) = app.getSharedPreferences("$key-$name", mode)
            override fun deleteSharedPreferences(name: String) = app.deleteSharedPreferences("$key-$name")
        }
        try {
            val directory = File(root, "shared_prefs").apply { mkdirs() }
            for (name in names + kept) {
                directory.resolve("$name.xml").createNewFile()
                check(context.getSharedPreferences(name, 0).edit().putBoolean("sample", true).commit())
            }
            RetiredIntegrationCleanup.run(context)
            RetiredIntegrationCleanup.run(context)
            check(names.none { context.getSharedPreferences(it, 0).contains("sample") })
            check(kept.all { context.getSharedPreferences(it, 0).contains("sample") })
        } finally {
            for (name in names + kept) context.deleteSharedPreferences(name)
            root.deleteRecursively()
        }
    }
}
