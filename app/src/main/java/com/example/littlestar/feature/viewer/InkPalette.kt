package com.example.littlestar.feature.viewer

import androidx.compose.ui.graphics.Color

/** 필기 브러시 종류 */
enum class InkBrushType(val label: String) {
    PEN("펜"),
    MARKER("마커"),
    HIGHLIGHTER("형광펜"),
}

/** 필기는 악보 자체에 남으므로 화면 테마에 관계없이 같은 색으로 그린다. */
internal enum class InkSwatch(val label: String, val color: Color) {
    GRAPHITE("진회색", Color(0xFF303B32)),
    SAGE("녹색", Color(0xFF718A78)),
    BLACK("검정", Color(0xFF000000)),
    RED("빨강", Color(0xFFE05252)),
    BLUE("파랑", Color(0xFF2F6FBF)),
    GOLD("주황", Color(0xFFE8A33D)),
}

/** 굵기 범위 */
const val INK_MIN_SIZE = 1f
const val INK_MAX_SIZE = 16f
