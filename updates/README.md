# LittleStar 개인 APK 업데이트

홈에서 새 버전을 확인하는 기능은 다운로드 폴더를 지정한 디버그 빌드에만 켜진다.
홈에 들어오면 마지막 성공 후 24시간이 지났을 때 GitHub의 `debug.json`을 확인한다.
앱 정보에서 자동 확인을 끄거나 직접 확인할 수 있다. 악보와 계정 정보는 보내지 않는다.
앱이 읽는 값은 버전 코드와 표시 이름뿐이다. 다운로드 폴더는 빌드할 때 정하고 설치는 Android에서 직접 승인한다.

## 다음 버전 배포

1. `app/build.gradle.kts`에서 `versionCode`와 `versionName`을 올린다. 기존 설치와 같은 서명 키를 사용한다.
2. 이전 빌드와 동일한 비공개 다운로드 폴더의 HTTPS 주소를 로컬 환경 변수 `ORG_GRADLE_PROJECT_littleStarApkFolder`에 지정한다. 주소나 서명 키는 저장소에 넣지 않는다.
3. `./gradlew :app:assembleDebug :app:assembleDebugAndroidTest :app:testDebugUnitTest`를 실행하고 폰과 태블릿에서 업그레이드를 확인한다.
4. 버전을 이름에 넣은 APK를 해당 폴더에 올리고 접근 권한과 파일을 확인한다.
5. 배포한 값으로 `updates/debug.json`을 갱신하고 `codex/frontend-refresh` 브랜치에 푸시한다. 기존 APK가 이 경로를 참조하므로 브랜치를 정리할 때도 경로를 유지한다.
6. 에뮬레이터에서 `AppUpdatesTest#publishedVersionFeed`를 `-e checkPublishedVersion true`로 실행해 공개 버전과 빌드가 일치하는지 확인한다.
