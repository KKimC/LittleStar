package com.example.littlestar

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.littlestar.data.local.PianoFlowDatabase
import com.example.littlestar.data.sync.FirebaseSyncStore
import com.example.littlestar.data.sync.SyncEngine
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.storage.FirebaseStorage
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertNull
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** 두 테스트 전용 AVD에서 번갈아 호출한다. 실제 Firebase 프로젝트와 로그인은 사용하지 않는다. */
@RunWith(AndroidJUnit4::class)
class DeviceSyncTest {
    @Test
    fun exchangeWithEmulatorSuite() {
        val args = InstrumentationRegistry.getArguments()
        assumeTrue(args.getString("localSync") == "true")
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as PianoFlowApplication
        val project = "demo-littlestar"
        val options = FirebaseOptions.Builder()
            .setApplicationId("1:123456789:android:0000000000000000")
            .setProjectId(project)
            .setApiKey("fake-emulator-key")
            .setStorageBucket("$project.appspot.com")
            .build()
        val local = FirebaseApp.initializeApp(app, options, "local-test")
        val host = "127.0.0.1"
        val auth = FirebaseAuth.getInstance(local)
        auth.useEmulator(host, 19099)
        FirebaseFirestore.getInstance(local).useEmulator(host, 18080)
        FirebaseStorage.getInstance(local).useEmulator(host, 19199)
        val db = PianoFlowDatabase.getInstance(app)
        val engine = SyncEngine(db, app.container.sheetFileStorage, app.container.recordingFileStorage,
            FirebaseSyncStore(app, local))
        runBlocking {
            withTimeout(120_000) {
                val email = "pair@example.test"
                if (args.getString("createUser") == "true") {
                    auth.createUserWithEmailAndPassword(email, "emulator-only").await()
                } else {
                    auth.signInWithEmailAndPassword(email, "emulator-only").await()
                }
                if (args.getString("pagination") == "true") {
                    val firestore = FirebaseFirestore.getInstance(local)
                    val docs = firestore.collection("users").document(auth.currentUser!!.uid)
                        .collection("test_batch_v3")
                    val batch = firestore.batch()
                    repeat(205) { batch.set(docs.document(it.toString()), mapOf("updatedAt" to 1L)) }
                    batch.commit().await()
                    val result = FirebaseSyncStore(app, local).pull("test_batch", 0)
                    check(result.map { it.remoteId }.distinct().size == 205)
                }
                val result = engine.sync(full = args.getString("full") == "true")
                assertNull(result.error)
                args.getString("title")?.let { title ->
                    val sheet = db.sheetMusicDao().getAllOnce().single { it.title == title }
                    val pages = db.sheetPageDao().getForSheetOnce(sheet.id)
                    check(pages.size == args.getString("pages")!!.toInt())
                    pages.forEachIndexed { i, page ->
                        check(page.pageOrder == i + 1)
                        check(app.container.sheetFileStorage.toFile(page.filePath).length() > 0)
                    }
                }
            }
        }
    }
}
