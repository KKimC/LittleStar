package com.example.littlestar.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * 증분 동기화 커서 등 전역 상태 저장용 키-값 테이블.
 * 예: key="cursor.sheets", value=마지막으로 pull한 updatedAt
 */
@Entity(tableName = "sync_state")
data class SyncStateEntity(
    @PrimaryKey val key: String,
    val value: Long,
)
