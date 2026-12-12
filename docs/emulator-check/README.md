# LittleStar 휴대폰·태블릿 검증 기록

[ChatGPT Dots로 연습 기록 읽기](dots.md)에 요약 파일 설정, 공유 범위와 두 기기 검증 결과를 정리했다.

**현재 버전**의 구간 연습, 하농 루틴, 레슨 준비, 악보 도구와 계정별 백업은 [연습 흐름과 검증 결과](practice.md)에서 확인할 수 있다.

> 아래는 레슨 기능을 추가하기 전의 검사 기록이다. 최신 앱의 전체 화면 보기, 연속 스크롤, 필기 동기화와 레슨 검증은 [새 버전 검증 보고서](study.md)에 정리했다.

2026년 12월 12일 · Android API 37 · 디버그 빌드

휴대폰에서 등록한 악보가 태블릿에 보이지 않는 현상을 두 경로로 재현했다. 한 기기에서 모드를 바꿀 때는 폴더 선택이 초기화됐다. 두 기기 간 전송에서는 같은 쪽 번호의 이미지를 교체해도 기존 파일이 남았다. 수정한 후 두 기기에서 확인한 이미지 6개와 녹음 4개의 SHA-256 값이 모두 일치했다.

## 재현과 수정 결과

| 상황 | 수정 전 | 수정 후 |
|---|---|---|
| 프린트 악보 폴더에서 악보 추가 | [스캐너가 체르니 폴더를 선택](pscan.png) | [선택한 저장 위치 유지](newscan.png). 모드를 바꿔도 선택한 폴더를 열고, 최근 등록한 곡은 별도 링크로 표시 |
| 휴대폰에서 Sonata 등록 후 1쪽 추가 | 곡 화면에서 페이지 확인이 어려움 | [휴대폰 2쪽 미리보기](phoneSonata.png)와 [태블릿 가로 펼침](spread.png)에서 같은 순서 확인 |
| 태블릿에서 Waltz 등록 후 휴대폰으로 전송 | 이미지 전송 결과를 파일 단위로 확인할 수 없었음 | [태블릿에서 3번 이미지 저장](tsaved.png), [휴대폰에서 열기](wphone.png), [녹음 수신](wrphone2.png) |
| 같은 악보의 1쪽만 교체 | 양쪽 모두 성공으로 표시했지만 원본은 68078a77…, 수신 기기는 7ef93cd4…로 서로 달랐음 | [2번 이미지로 재스캔](finalRescan.png) 후 [태블릿](rescanOnTablet.png)과 [휴대폰](rescanOnPhone.png)에서 모두 68078a77…로 확인. 기존 녹음 유지 |
| 태블릿에서 테스트 곡 Waltz 삭제 | 연관 파일 정리 누락 가능 | [휴대폰](goneP2.png)과 [태블릿](goneT2.png)에서 Sonata만 남고 두 기기 내부의 해당 악보·녹음 폴더가 함께 사라짐 |

[파일별 SHA-256 및 마지막 동기화 로그](checksums.txt)는 Waltz 삭제 직전에 수집했다. 두 기기 모두 마지막 재실행에서 올림 0, 내려받음 0, 대기 0을 기록했다. 필기 파일은 태블릿에만 남았다. 클라우드에서 삭제한 항목은 삭제 상태로 기록되며 원격 저장소의 파일 영구 삭제는 확인 범위에 포함하지 않았다.

## 악보 안에서 스크롤과 페이지 넘기기

2026년 12월 12일 추가 점검. 앱에 저장해 둔 2쪽짜리 Sonata를 직접 열어 ADB 터치 입력으로 조작했다. 추가로 7쪽짜리 테스트 악보 Etude를 앱의 악보 저장 기능으로 등록해 두 손가락 확대와 반복 스와이프를 에뮬레이터에서 실행했다. 두 곡은 테스트용이며 사용자 개인 악보는 사용하지 않았다.

| 확인한 동작 | 결과 |
|---|---|
| 확대 후 같은 방향으로 네 번 밀기 | [수정 전에는 왼쪽 악보 전체가 화면에서 사라졌다](before-bottom-right.png). [수정 후에는 마지막 마디와 오른쪽 아래 표시가 보인다](landscape-bottom-right.png). [세로 화면 왼쪽 위](portrait-top-left.png)를 포함해 네 모서리마다 색 표시를 검사했다. |
| 기본 배율에서 오른쪽·가운데를 위로 쓸기 | [원래 1쪽](ptr3.png)에서 [2쪽으로 넘어가거나](ptr4.png) [도구가 열리던 현상](ptr5.png)을 수정했다. [두 번 쓸어도 1쪽 유지](ptrFixed3.png), [좌우로 넘기면 2쪽 표시](ptrFixed4.png)를 확인했다. |
| 한 쪽·두 쪽 보기 | 1쪽에서 7쪽까지 왕복하고 양 끝에서 한 번 더 밀어 경계를 확인했다. [세로 마지막 쪽](portrait-last.png)과 [가로 마지막 펼침](landscape-last.png)에서 7쪽이 보인다. 가로 홀수 마지막 펼침 오른쪽은 빈칸이다. |
| 도구와 필기 | 확대 중 가운데 탭으로 도구를 열고 닫았다. 기본 배율에서 [필기를 켜면 1쪽에 선이 그어지고](ptrInk.png) 실행 취소 후 [필기를 끄면 같은 드래그로 2쪽으로 넘어갔다](ptrInkOff.png). |
| 휴대폰 모드 | [미리보기 목록에서 7쪽으로 이동](phone-last.png) 후 1쪽으로 돌아왔다. 곡 상세 화면을 아래 끝까지 내리고 다시 올렸다. 이때의 전체 화면 뷰어는 태블릿 모드에서만 제공했다. |

기본 배율은 좌우로 쪽을 넘기는 방식이다. 두 손가락으로 확대하면 한 손가락으로 상하좌우를 살펴볼 수 있다. 이후 버전에서 세로 연속 보기를 추가했다. 실제 기기의 프레임 속도와 터치 지연은 측정하지 않았다.

[검사 기록과 캡처 해시](gestures.txt)에서 Orig는 수정 전 실패, Updated는 수정 후 결과다. 휴대폰 크기에서 태블릿 모드를 선택한 경우와 태블릿 세로·가로 각각에서 최초 화면, 축소 직후, 마지막 쪽에서 1쪽으로 복귀한 화면의 해시가 일치했다.

아래의 APK 설치 후 전용 테스트 기기에서 다음 명령으로 재현할 수 있다. 태블릿 가로·세로 각각에서 뷰어만 검사할 때는 클래스명 뒤에 `#zoomPanThenTurn`을 붙인다.

```powershell
adb -s $serial shell am instrument -w -e class com.example.littlestar.SheetGesturesTest -e scoreGestures true -e captureScore true $runner
```

## 화면별 확인 범위

- 휴대폰은 최초 모드 선택, 폴더 이동, [ML Kit 가상 카메라 촬영과 자르기](cam3.png), 파일 선택, 악보 등록과 페이지 추가, 메트로놈 BPM 조절·재생·정지, 타이머 시작·종료, 마이크 권한, 녹음·재생, 녹음 중 뒤로 가기, [연습 기록과 메모](phistfix.png), 기록·곡 삭제를 확인했다.
- 태블릿은 [대시보드와 최신순 정렬](tsort.png), 목표 변경, 월 이동, 날짜별 기록, 이어서 연습하기 카드 표시, 폴더 생성·이름 변경, 악보 이동, 레슨 노트, [세로 페이지 이동](turn.png), 가로 두 쪽 보기, 핀치 확대, 회전, 연습 메모, 메트로놈을 확인했다. [필기](reink.png)는 펜·마커·형광펜, 색상·굵기, 지우기, 재진입, 실행 취소를 확인했다. 녹음은 뷰어와 상세 화면에서 시작하고, [대표 지정과 내보낸 녹음 다시 가져오기](timported.png), 삭제를 확인했다.
- 공통 기능은 모드 전환, 앱 재실행, 일일 목표와 통계, 백업 ZIP 생성, 테스트 곡 삭제 후 [백업 복원과 재시작](afterRestore.png)을 확인했다. 복원한 녹음의 해시가 원본과 일치했다. 하농 이미지 가져오기는 디버그 메뉴에서 N01.jpg 등록 및 재실행 시 건너뛰기를 확인했다.
- 중간 빌드에서 이미지 축소 비율 초기값 때문에 미리보기가 종료되는 오류를 발견했다. 초기값 수정 후 같은 기기에서 가져오기와 상세 화면을 다시 확인했다.

## 실행 환경과 자동 검사

| 항목 | 결과 |
|---|---|
| Android 에뮬레이터 | 전용 가상 기기 2대. 휴대폰 1080×2340, 420 dpi. 태블릿 1920×1200, 240 dpi. Google Play x86_64, 16 KB 페이지 |
| 실제 전송 시험 | Firebase Android SDK로 로컬 Authentication, Firestore, Storage 에뮬레이터에 연결. 두 앱에서 같은 테스트 계정 사용. 동일 시각 문서 205개 수신 확인 |
| SyncRecoveryTest | 양쪽 각각 7개 통과. 업로드·다운로드·문서 저장 실패, 파일 누락 복구, 동명 악보 및 중복 실행, 메모 변경과 삭제, 이동 후 폴더 삭제, 양쪽의 동시 페이지 추가 |
| ModeJourneyTest | 양쪽 각각 1개 통과. 두 모드 간 이동, 시작 직후 종료, 핀치 확대 전후 픽셀 비교, 화면 재생성, 연습 기록 2개 확인 |
| 빌드와 검사 | 디버그 앱 및 계측 APK 빌드 성공. JVM 테스트 3개 통과(기존 예제 1개 포함). Android Lint 오류 0개, 경고 32개 |

[계측 테스트 실행 기록](instrumentation.txt)에서 recover0과 journey0은 휴대폰, recover2와 journey2는 태블릿이다. pair와 waltz는 같은 전송 테스트를 기기별로 번갈아 실행한 기록이다. 테스트마다 실행한 횟수와 독립적인 검증 항목을 구분했다.

## 다시 확인하는 방법

실제 계정에 로그인하지 않은 테스트용 AVD를 사용한다. ModeJourneyTest는 앱에 테스트 폴더와 악보를 생성한 다음 정리하며, 선택한 모드와 폴더를 변경한다. DeviceSyncTest는 테스트용 계정과 기기의 앱 데이터를 동기화하므로 빈 테스트 기기에서만 실행한다.

```powershell
.\gradlew.bat :app:assembleDebug :app:assembleDebugAndroidTest :app:testDebugUnitTest :app:lintDebug
$serial = 'emulator-5560'
$runner = 'com.example.littlestar.test/androidx.test.runner.AndroidJUnitRunner'
adb -s $serial install -r app/build/outputs/apk/debug/app-debug.apk
adb -s $serial install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb -s $serial shell am instrument -w -e class com.example.littlestar.SyncRecoveryTest $runner
adb -s $serial shell am instrument -w -e class com.example.littlestar.ModeJourneyTest -e modeJourney true $runner
```

기기 간 테스트는 로컬 Firebase 프로젝트 demo-littlestar에서 Auth 19099, Firestore 18080, Storage 19199로 시작한다. 테스트 계정이 자신의 users/{uid} 하위 경로만 읽고 쓸 수 있게 구성한다. 양쪽 기기에서 각 포트를 adb reverse로 연결한다. 한쪽 앱에서 Sonata를 등록하고 2쪽까지 추가한 뒤 아래 명령을 원본, 수신 기기 순으로 실행한다. 최초 계정 생성 이후에는 createUser 인자를 뺀다.

```powershell
foreach ($port in 19099,18080,19199) { adb -s $serial reverse tcp:$port tcp:$port }
adb -s $serial shell am instrument -w -e class com.example.littlestar.DeviceSyncTest -e localSync true -e createUser true -e title Sonata -e pages 2 -e pagination true $runner
```

## 실제 기기에서의 사용과 한계

같은 기기에서는 설정에서 모드를 전환하면 로컬 보관함을 공유한다. 다른 기기에서는 같은 Google 계정으로 로그인하고, 즉시 전송하려면 원본 기기에서 **지금 동기화** 완료 후 수신 기기에서 **지금 동기화**를 실행한다. 누락된 파일은 원본 기기를 먼저 확인한 뒤 **전체 다시 동기화**로 복구를 시도한다. 동기화한 보관함은 다른 계정에 섞여 올라가지 않도록 계정을 확인한다.

- 운영 Google 로그인, 실제 프로젝트의 접근 권한과 저장 용량, 실제 네트워크에서 WorkManager가 실행되는 시각은 확인하지 않았다. 로컬 Firebase는 계측 테스트로 동기화 엔진을 호출했다.
- 실물 S펜의 필압, 실제 마이크의 음질과 메트로놈의 청감·정밀도, 구형 Android 기기와 과거 버전별 DB 이전은 검증하지 않았다.
- 이 검사 시점의 필기는 기기별 로컬 데이터였다. 다크 모드, 연습 알림, 연습 종료 알림은 기존 앱에서 비활성으로 표시되며 이번 작업에서 새로 구현하지 않았다.
- 동일한 레슨 노트를 두 기기에서 동시에 수정하거나 기기 시계가 크게 어긋나는 상황의 충돌 해결은 보장하지 않는다. 기존 백업에 들어 있지 않았던 녹음 파일은 백업만으로 복구할 수 없다.
