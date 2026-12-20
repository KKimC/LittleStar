package com.example.littlestar

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.littlestar.data.repository.AppUpdates
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AppUpdatesTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val key = "updates-${UUID.randomUUID()}"
    private val prefs = context.getSharedPreferences(key, 0)

    @After fun clear() {
        context.deleteSharedPreferences(key)
    }

    @Test fun checkOnlyNewerVersionsAndRememberChoice() = runBlocking {
        var count = 0
        var code = BuildConfig.VERSION_CODE + 1
        val updates = AppUpdates(prefs) {
            count++
            """{"versionCode":$code,"versionName":"9.9.9"}"""
        }
        updates.check()
        updates.check()
        check(count == 1 && updates.state.value.available == "9.9.9")
        val failed = AppUpdates(prefs) { "invalid" }
        failed.check(manual = true)
        check(failed.state.value.failed && failed.state.value.available == "9.9.9")
        updates.automatic(false)
        prefs.edit().remove("last").apply()
        updates.check()
        check(count == 1 && !AppUpdates(prefs).state.value.automatic)
        code = BuildConfig.VERSION_CODE
        updates.check(manual = true)
        check(count == 2 && updates.state.value.available == null && updates.state.value.checked)
    }

    @Test fun publishedVersionFeed() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("checkPublishedVersion") == "true")
        val updates = AppUpdates(prefs)
        updates.check(manual = true)
        check(!updates.state.value.failed)
        check(prefs.getInt("code", 0) == BuildConfig.VERSION_CODE)
        check(prefs.getString("name", null) == BuildConfig.VERSION_NAME)
    }
}
