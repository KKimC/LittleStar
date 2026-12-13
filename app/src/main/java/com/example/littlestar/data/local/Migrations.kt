package com.example.littlestar.data.local

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Room DB 마이그레이션 정의.
 *
 * 스키마를 바꿀 때는 반드시 이곳에 Migration을 추가하고,
 * [PianoFlowDatabase.build]에서 .addMigrations(...)로 등록해야 한다.
 * 파괴적 마이그레이션(fallbackToDestructiveMigration)은 사용하지 않는다.
 */

/** v5 -> v6: 녹음(recording) 테이블 추가 */
val MIGRATION_5_6 = object : Migration(5, 6) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `recording` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `sheetMusicId` INTEGER NOT NULL,
                `fileName` TEXT NOT NULL,
                `durationSeconds` INTEGER NOT NULL,
                `createdAt` INTEGER NOT NULL,
                FOREIGN KEY(`sheetMusicId`) REFERENCES `sheet_music`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_recording_sheetMusicId` ON `recording` (`sheetMusicId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_recording_createdAt` ON `recording` (`createdAt`)")
    }
}

/** v6 -> v7: recording 테이블에 대표 녹음 컬럼 추가 */
val MIGRATION_6_7 = object : Migration(6, 7) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `recording` ADD COLUMN `isRepresentative` INTEGER NOT NULL DEFAULT 0")
    }
}

/**
 * v8 -> v9: 기존 사용자 DB에 "하농" 그룹과 1~60번 빈 악보를 1회 추가한다.
 * (이미 있으면 중복 삽입하지 않는다.)
 */
val MIGRATION_8_9 = object : Migration(8, 9) {
    override fun migrate(db: SupportSQLiteDatabase) {
        val now = System.currentTimeMillis()

        db.execSQL(
            "INSERT INTO `sheet_directory` (`name`, `sortOrder`) " +
                "SELECT '하농', 3 WHERE NOT EXISTS (SELECT 1 FROM `sheet_directory` WHERE `name` = '하농')"
        )

        val hanonCount = db.query(
            "SELECT COUNT(*) FROM `sheet_music` WHERE `directoryId` = " +
                "(SELECT `id` FROM `sheet_directory` WHERE `name` = '하농' LIMIT 1)"
        ).use { cursor ->
            if (cursor.moveToFirst()) cursor.getInt(0) else 0
        }

        if (hanonCount == 0) {
            for (n in 1..60) {
                db.execSQL(
                    "INSERT INTO `sheet_music` " +
                        "(`title`, `composer`, `directoryId`, `czernyNumber`, `lessonNote`, `createdAt`, `updatedAt`) " +
                        "SELECT ?, '하농', `id`, NULL, NULL, ?, ? " +
                        "FROM `sheet_directory` WHERE `name` = '하농' LIMIT 1",
                    arrayOf("하농 ${n}번", now, now)
                )
            }
        }
    }
}

/** v7 -> v8: 증분 동기화용 매핑/커서 테이블 추가 */
val MIGRATION_7_8 = object : Migration(7, 8) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `sync_link` (
                `tableName` TEXT NOT NULL,
                `localId` INTEGER NOT NULL,
                `remoteId` TEXT NOT NULL,
                `lastHash` TEXT,
                `fileSynced` INTEGER NOT NULL DEFAULT 0,
                PRIMARY KEY(`tableName`, `localId`)
            )
            """.trimIndent()
        )
        db.execSQL(
            "CREATE UNIQUE INDEX IF NOT EXISTS `index_sync_link_tableName_remoteId` " +
                "ON `sync_link` (`tableName`, `remoteId`)"
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `sync_state` (
                `key` TEXT NOT NULL,
                `value` INTEGER NOT NULL,
                PRIMARY KEY(`key`)
            )
            """.trimIndent()
        )
    }
}

/** 기존 악보, 연습, 녹음 및 원격 ID를 그대로 유지한다. */
val MIGRATION_9_10 = object : Migration(9, 10) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("""CREATE TABLE practice_plan (
            sheetId INTEGER NOT NULL PRIMARY KEY, course TEXT NOT NULL, number INTEGER,
            stage TEXT NOT NULL, position INTEGER NOT NULL, minutes INTEGER NOT NULL,
            targetBpm INTEGER, bpm INTEGER, section TEXT NOT NULL, hand TEXT NOT NULL,
            repetitions INTEGER NOT NULL, memorized INTEGER NOT NULL, feedback TEXT NOT NULL,
            assignment TEXT NOT NULL, startedAt INTEGER, archived INTEGER NOT NULL,
            trashedAt INTEGER, updatedAt INTEGER NOT NULL,
            FOREIGN KEY(sheetId) REFERENCES sheet_music(id) ON DELETE CASCADE)""")
        db.execSQL("""CREATE TABLE practice_goal (
            id INTEGER NOT NULL PRIMARY KEY, type TEXT NOT NULL, minutes INTEGER NOT NULL,
            quietRecording INTEGER NOT NULL, updatedAt INTEGER NOT NULL)""")
        db.execSQL("""CREATE TABLE lesson (id TEXT NOT NULL PRIMARY KEY, date INTEGER NOT NULL,
            nextDay INTEGER, note TEXT NOT NULL, uploaded INTEGER NOT NULL)""")
        db.execSQL("""CREATE TABLE lesson_item (lessonId TEXT NOT NULL, position INTEGER NOT NULL,
            sheetId INTEGER NOT NULL, title TEXT NOT NULL, stage TEXT NOT NULL, feedback TEXT NOT NULL,
            assignment TEXT NOT NULL, PRIMARY KEY(lessonId,position),
            FOREIGN KEY(lessonId) REFERENCES lesson(id) ON DELETE CASCADE)""")
        for (column in listOf("bpm INTEGER", "section TEXT", "hand TEXT", "repetitions INTEGER")) {
            db.execSQL("ALTER TABLE practice_session ADD COLUMN $column")
        }
        db.execSQL("""INSERT INTO sheet_directory(name, sortOrder)
            SELECT '연주곡', COALESCE((SELECT MAX(sortOrder) FROM sheet_directory),0)+1
            WHERE NOT EXISTS (SELECT 1 FROM sheet_directory WHERE name='연주곡')""")
    }
}

/** 기존 원격 ID와 연습 기록을 유지하며 오프라인 변경 및 복구 이력만 추가한다. */
val MIGRATION_10_11 = object : Migration(10, 11) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("""CREATE TABLE cloud_journal (
            kind TEXT NOT NULL, id TEXT NOT NULL, song INTEGER NOT NULL, at INTEGER NOT NULL,
            payload TEXT NOT NULL, dirty INTEGER NOT NULL, PRIMARY KEY(kind, id))""")
    }
}

val MIGRATION_11_12 = object : Migration(11, 12) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE lesson ADD COLUMN week TEXT NOT NULL DEFAULT ''")
    }
}

// 업데이트 직전의 목록을 한 번만 옮긴다. 이후에는 레슨 진도가 바뀌어도 소속을 유지한다.
val MIGRATION_12_13 = object : Migration(12, 13) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE practice_plan ADD COLUMN inRoutine INTEGER NOT NULL DEFAULT 0")
        db.execSQL("UPDATE practice_plan SET inRoutine = 1 WHERE stage IN ('WORK','CHECK','PREVIEW','AGAIN','REVIEW')")
    }
}

val MIGRATION_13_14 = object : Migration(13, 14) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE practice_session ADD COLUMN lakeTrace TEXT")
        db.execSQL("ALTER TABLE practice_session ADD COLUMN memoVersion TEXT")
    }
}
