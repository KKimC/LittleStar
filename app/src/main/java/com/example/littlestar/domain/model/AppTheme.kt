package com.example.littlestar.domain.model

enum class AppTheme(val label: String) {
    DARK("밤하늘"), LIGHT("라이트"), SYSTEM("시스템 설정");

    companion object {
        fun fromStored(name: String?) = entries.firstOrNull { it.name == name } ?: DARK
    }
}
