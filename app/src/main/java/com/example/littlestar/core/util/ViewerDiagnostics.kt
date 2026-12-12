package com.example.littlestar.core.util

import java.time.LocalTime
import java.time.temporal.ChronoUnit

/** 현재 보관함의 마지막 악보만 메모리에 유지한다. 파일 경로와 사용자 입력은 받지 않는다. */
internal class ViewerDiagnostics {
    enum class Event { VIEW, TAP_PREVIOUS, TAP_MENU, TAP_NEXT, IMAGE_ERROR }
    enum class Layout { SINGLE, SPREAD, SCROLL, PAPER }

    private val events = ArrayDeque<String>()
    private var current: Long? = null

    @Synchronized
    fun record(sheet: Long, event: Event, layout: Layout, page: Int, total: Int,
               landscape: Boolean, running: Boolean, controls: Boolean, ink: Boolean) {
        if (sheet != current) {
            events.clear()
            current = sheet
        }
        if (events.size == 40) events.removeFirst()
        val time = LocalTime.now().truncatedTo(ChronoUnit.SECONDS)
        val orientation = if (landscape) "landscape" else "portrait"
        events.addLast("$time $event $layout $orientation $page/$total running=$running menu=$controls ink=$ink")
    }

    @Synchronized
    fun snapshot() = Snapshot(current, events.toList())

    class Snapshot(val sheet: Long?, private val lines: List<String>) {
        fun describe(folder: String?, matchesSelection: Boolean?): String = buildString {
            if (sheet == null) {
                appendLine("이번 실행에서 전체 화면 악보를 연 기록이 없어요.")
                return@buildString
            }
            val category = when (folder) {
                "간추린 체르니 100", "프린트 악보", "하농", "연주곡", "Dots 악보함" -> folder
                null -> "확인 불가"
                else -> "기타 폴더"
            }
            appendLine("마지막 악보 저장 폴더 · $category")
            matchesSelection?.let { appendLine("현재 선택 폴더와 일치 · $it") }
            lines.forEach { appendLine(it) }
        }
    }
}
