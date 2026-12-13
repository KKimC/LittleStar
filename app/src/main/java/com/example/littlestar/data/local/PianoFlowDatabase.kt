package com.example.littlestar.data.local

import android.content.Context
import androidx.room.Database
import com.example.littlestar.data.local.dao.StudyDao
import com.example.littlestar.data.local.entity.*
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.littlestar.data.local.dao.PracticeSessionDao
import com.example.littlestar.data.local.dao.RecordingDao
import com.example.littlestar.data.local.dao.SheetDirectoryDao
import com.example.littlestar.data.local.dao.SheetMusicDao
import com.example.littlestar.data.local.dao.SheetPageDao
import com.example.littlestar.data.local.dao.SyncDao
import com.example.littlestar.data.local.entity.PracticeSessionEntity
import com.example.littlestar.data.local.entity.RecordingEntity
import com.example.littlestar.data.local.entity.SheetDirectoryEntity
import com.example.littlestar.data.local.entity.SheetMusicEntity
import com.example.littlestar.data.local.entity.SheetPageEntity
import com.example.littlestar.data.local.entity.SyncLinkEntity
import com.example.littlestar.data.local.entity.SyncStateEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

@Database(
    entities = [
        SheetDirectoryEntity::class,
        SheetMusicEntity::class,
        SheetPageEntity::class,
        PracticeSessionEntity::class,
        RecordingEntity::class,
        SyncLinkEntity::class,
        SyncStateEntity::class,
        CloudRow::class, PlanRow::class, GoalRow::class, LessonRow::class, LessonItemRow::class,
    ],
    version = 14,
    exportSchema = false,
)
@TypeConverters(Converters::class)
abstract class PianoFlowDatabase : RoomDatabase() {
    abstract fun sheetDirectoryDao(): SheetDirectoryDao
    abstract fun sheetMusicDao(): SheetMusicDao
    abstract fun sheetPageDao(): SheetPageDao
    abstract fun practiceSessionDao(): PracticeSessionDao
    abstract fun recordingDao(): RecordingDao
    abstract fun studyDao(): StudyDao
    abstract fun syncDao(): SyncDao

    companion object {
        private const val DB_NAME = "pianoflow.db"

        @Volatile private var instance: PianoFlowDatabase? = null

        private val seedScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        fun getInstance(context: Context): PianoFlowDatabase =
            instance ?: synchronized(this) {
                instance ?: build(context).also { instance = it }
            }

        /** 복원 전에 현재 DB를 닫고 싱글턴을 초기화한다. */
        fun closeInstance() {
            synchronized(this) {
                instance?.close()
                instance = null
            }
        }

        private fun build(context: Context): PianoFlowDatabase =
            Room.databaseBuilder(context, PianoFlowDatabase::class.java, context.getDatabasePath(DB_NAME).absolutePath)
                .addMigrations(MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11, MIGRATION_11_12, MIGRATION_12_13, MIGRATION_13_14)
                .addCallback(object : RoomDatabase.Callback() {
                    // onOpen은 DB를 열 때마다 호출된다. SeedData.seed가 내부에서
                    // count 검사를 하므로 데이터가 없을 때만 시드된다.
                    override fun onOpen(db: SupportSQLiteDatabase) {
                        super.onOpen(db)
                        seedScope.launch { instance?.let { SeedData.seed(it) } }
                    }
                })
                .build()
    }
}
