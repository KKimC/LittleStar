package com.example.littlestar.domain.model

data class PdfScore(val title: String, val pages: List<ByteArray>, val digest: String)

const val SCORE_PREFIX = "LittleStar - "

fun scoreName(name: String): String = name.substringBeforeLast('.', name)
    .removePrefix(SCORE_PREFIX).replace(Regex("""[\p{C}\\/]+"""), " ").trim().take(100)

fun condensedNumber(title: String): Int? =
    Regex("""^간추린\s*체르니\s*100\s+(\d{1,2})\s*번(?:\s|$)""")
        .find(title)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 1..30 }
