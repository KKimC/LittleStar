package com.example.littlestar.domain.model

/**
 * 악보 보관함의 디렉토리(폴더).
 * 사용자가 자유롭게 추가/관리할 수 있다.
 */
data class SheetDirectory(
    val id: Long,
    val name: String,
    val sortOrder: Int,
)

const val CZERNY_FOLDER = "간추린 체르니 100"
const val PRINT_FOLDER = "프린트 악보"

// 보관함을 둘러본 것만으로 새 악보가 체르니 교재에 들어가지 않게 한다.
// 프린트 폴더를 삭제하거나 이름을 바꿨다면 임의의 첫 폴더 대신 직접 선택한다.
fun List<SheetDirectory>.suggestNewSheetFolder(lastViewed: Long?): SheetDirectory? =
    firstOrNull { it.id == lastViewed && it.name != CZERNY_FOLDER }
        ?: singleOrNull { it.name == PRINT_FOLDER }
