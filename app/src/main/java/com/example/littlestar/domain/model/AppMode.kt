package com.example.littlestar.domain.model

/**
 * 앱 사용 모드.
 *  - [TABLET]: 악보 뷰어/필기 중심의 태블릿 UI
 *  - [PHONE] : 녹음·메트로놈·연습 기록 중심의 휴대폰 UI
 *
 * 최초 실행 시 사용자가 선택하며, 이후에는 로컬 설정에 저장되어 유지된다.
 */
enum class AppMode {
    TABLET,
    PHONE,
}
