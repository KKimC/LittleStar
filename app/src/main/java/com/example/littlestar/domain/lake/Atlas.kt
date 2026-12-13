package com.example.littlestar.domain.lake

import java.time.LocalDate
import java.time.YearMonth

data class Point(val x: Float, val y: Float) {
    fun fit(width: Float, height: Float): Point {
        val scale = minOf(width / 320, height / 240)
        return Point(width / 2 + (x - 160) * scale, height / 2 + (y - 120) * scale)
    }
}
data class Template(val name: String, val positions: List<Point>, val edges: List<Pair<Int, Int>>) {
    init {
        require(positions.size == 31 && positions.distinct().size == 31 && name.isNotBlank())
        require(positions.all { it.x in 0f..320f && it.y in 0f..240f })
        require(edges.all { (a, b) -> a in positions.indices && b in positions.indices && a != b })
    }
}
data class Sky(val month: YearMonth, val title: String, val shape: String, val dates: List<LocalDate>,
               val positions: List<Point>, val edges: List<Pair<Int, Int>>, val ms: Long, val halo: Long) {
    val count get() = dates.size
    val complete get() = count >= 12
    fun hits(x: Float, y: Float, width: Float, height: Float, radius: Float) =
        positions.mapIndexedNotNull { i, p ->
            val v = p.fit(width, height)
            val d = (x - v.x) * (x - v.x) + (y - v.y) * (y - v.y)
            if (d <= radius * radius) dates[i] to d else null
        }.sortedWith(compareBy({ it.second }, { it.first })).map { it.first }
}
class Atlas(val templates: List<Template>, val colors: List<Long>) {
    init { require(templates.size == 12 && colors.size == 5) }
    fun project(month: YearMonth, days: List<LakeDay>, name: String? = null): Sky {
        val template = templates[month.monthValue - 1]
        val facts = days.filter { YearMonth.from(it.date) == month }.distinctBy { it.date }
        val dates = facts.filter { it.star }.map { it.date }.sorted()
        return Sky(month, name?.takeIf { it.isNotBlank() } ?: template.name, template.name, dates,
            template.positions.take(dates.size), template.edges.filter { it.first < dates.size && it.second < dates.size },
            facts.sumOf { it.net }, colors[Math.floorMod(month.year - 2026, 5)])
    }
}
