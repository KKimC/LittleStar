package com.example.littlestar.data.local.entity

import androidx.room.Entity

/** 기기 내부용 상태와 클라우드 부가 자료. song은 이 DB에서만 유효한 로컬 ID다. */
@Entity(tableName = "cloud_journal", primaryKeys = ["kind", "id"])
data class CloudRow(
    val kind: String,
    val id: String,
    val song: Long,
    val at: Long,
    val payload: String,
    val dirty: Boolean = false,
)
