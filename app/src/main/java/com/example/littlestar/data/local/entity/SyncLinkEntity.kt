package com.example.littlestar.data.local.entity

import androidx.room.Entity
import androidx.room.Index

/**
 * 로컬 행(자동 증가 id)과 원격 문서(UUID remoteId)를 연결하는 매핑 테이블.
 *
 * - [lastHash]: 마지막으로 동기화된 로컬 값의 해시. 값이 달라지면 push 대상이다.
 * - [fileSynced]: 페이지 이미지/녹음 파일이 Storage에 업로드되었는지 여부.
 */
@Entity(
    tableName = "sync_link",
    primaryKeys = ["tableName", "localId"],
    indices = [Index(value = ["tableName", "remoteId"], unique = true)],
)
data class SyncLinkEntity(
    val tableName: String,
    val localId: Long,
    val remoteId: String,
    val lastHash: String?,
    val fileSynced: Boolean = false,
)
