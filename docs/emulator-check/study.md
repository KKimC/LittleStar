# LittleStar 레슨과 매일 연습 검증

> 이 문서는 Room 10 시점의 검사 기록이다. 이후 추가한 충돌 선택, 악보 이력, 백업, 실시간 수신과 최신 검사는 [동기화 안내](firebase.md)에 정리했다.

2026년 12월 12일 · Android API 37 · Room 10 · 디버그 APK

**휴대폰과 태블릿에서 각각 14개, 태블릿 세로 화면에서 악보 검사 4개, 두 기기 사이의 전송 4단계가 모두 통과했다.** [실행 로그와 APK 해시](study/checks.txt)에서 확인할 수 있다. 아래 화면은 테스트용으로 만든 곡과 악보를 사용해 에뮬레이터에서 캡처했다. 일부 화면은 동작을 점검한 중간 빌드에서 찍어 최종 빌드와 버튼 배치가 조금 다를 수 있다.

## 학원에서 휴대폰으로 레슨 기록하기

1. **레슨 → 레슨 시작**을 누르면 오늘 연습 목록의 곡들이 들어온다. 이번에 보지 않은 하농 등은 **이번 레슨 제외**를 선택하면 기존 진도가 유지된다. 레슨일과 다음 날짜는 직접 고를 수 있고, 일정이 없으면 **미정**으로 둔다.
2. 곡마다 선생님 피드백과 숙제를 쓰고 통과, 재연습, 예습 등을 선택한다. [체르니 1번 통과, 2번 재연습, 3번 예습](study/czFinal.png)을 확인했다. 새 번호는 직접 추가하며 일주일이 지나도 자동으로 넘어가지 않는다.
3. **숙제할 곡 추가**에서 이미 있는 곡을 고르거나 [새 악보를 등록](study/lssave.png)한다. [기존 메모와 두 곡](study/lsbefore.png)이 유지되고 [새 곡이 숙제에 추가](study/lsadded.png)됐다. [저장 직전 확인](study/lsconfirm.png)에서 사진 없는 곡만 촬영 안내가 보였다. 종이 악보만으로도 저장할 수 있다. [저장한 레슨 두 건](study/lsfinal.png)은 이력에 각각 남았다.
4. 선생님이 악보에 표시한 날은 기존 곡의 해당 쪽 아래 **2쪽 교체**처럼 쪽 번호가 붙은 버튼을 누른다. [기존 2쪽과 새 사진 비교](study/pNew3.png) 후 [1쪽과 교체된 2쪽](study/pAfter3.png)을 확인했다. 사진 자체가 추가되는 경우에만 **페이지 추가**를 쓴다. 새 사진을 기존과 비슷하게 자르면 앱에서 덧쓴 필기와 음표의 위치가 잘 맞는다.
5. 종이책으로 연습할 때는 [휴대폰 홈](study/lastHome0.png)에서 재생 버튼을 누른다. [체르니 2번 연습 메모](study/qpaperMemo.png)를 입력하고 [다음 곡](study/qpaper2.png)으로 넘어갔다. [지난 레슨 이후 통계](study/checkMemo.png)에서 2번 10초와 메모, 3번 6초와 왼손 설정이 분리되어 저장된 것을 확인했다.

레슨 화면에는 녹음 기능이 없다. 곡별로 남기는 개인 연습 녹음은 유지했다.

## 집에서 태블릿으로 연습하기

[하농 60곡](study/hanonQ.png) 중 1번을 휴대폰 모드에서 연습 목록에 추가하고 같은 기기의 모드를 바꿨다. [태블릿 홈](study/mixedHome.png)에 하농, 체르니, 연주곡이 순서대로 나타났다. 목록 편집에서 직접 순서를 바꿀 수 있다.

| 연습 순서 | 에뮬레이터에서 확인한 결과 |
|---|---|
| [하농 1번](study/mixed1.png) | 한 쪽 악보에서 타이머와 다음 곡 버튼을 확인했다. |
| [체르니 1번](study/mixed2.png) | 사진이 없어도 타이머가 작동하고 이전 곡과 다음 곡으로 이동할 수 있었다. |
| [연주곡 Sonata](study/mixed3.png) | 두 쪽 펼침에서 저장된 빨간 필기가 보였다. 종료 후 [세 곡 모두 완료](study/mixedDone.png)로 표시됐다. |

- 곡의 **연습 설정**에 악장·마디, 손, 반복 횟수, 현재·목표 BPM, 목표 시간, 암보와 숙제를 적을 수 있다. [통계에서 연습 메모와 BPM 80](study/statP.png)을 확인했다. 손과 반복 횟수는 설정값을 기록하며 실제 연주를 자동으로 감지하지 않는다.
- [일일 목표](study/settingsfinal.png)는 자유 연습, 시간, 곡별, 복합 중 선택한다. 새 설치는 [자유 연습](study/goalfree.png)으로 시작한다. 기존에 직접 지정한 시간 목표는 유지한다. 곡별 목표 시간이 비어 있으면 1초 이상 연습을 마쳤을 때 체크된다.
- **녹음**에서 같은 곡의 두 연습 녹음을 지정해 [A 재생](study/playA.png)에서 [B 재생](study/playB.png)으로 바꿨다. 같은 날짜의 녹음은 버튼에 시각을 표시한다. 대표 녹음은 한 곡에 하나다.
- [휴지통](study/trashQa.png)에 넣은 연습곡을 [복원](study/restored.png)했을 때 한 쪽 사진과 연습 상태가 유지됐다. 영구 삭제하면 곡과 연결된 악보·필기·세션·녹음을 지우며 과거 레슨에 적힌 제목과 숙제는 남는다.

## 악보 안에서의 조작

휴대폰은 곡에서 [전체 화면 악보 보기](study/pReadMode.png), 태블릿은 **연습 시작**으로 들어간다. 악보 가운데를 누르면 도구가 열린다. 두 쪽 펼침에서는 양쪽 페이지의 가운데, 두 쪽 사이와 마지막 빈 반쪽의 가운데를 눌러도 메뉴가 열린다. 펼침의 가장 왼쪽과 오른쪽을 누르면 장을 넘긴다. [보기 방식](study/modmenu.png)에서 화면 방향에 맞춤, 한 쪽씩, 세로 연속, 두 쪽 펼침을 고른다. 직접 필기할 때는 한 쪽 보기를 선택한다.

| 검사 | 결과 |
|---|---|
| 세로 연속 | 7쪽짜리 테스트 악보를 [위로 쓸어](study/d0-continuous.png) 맨 아래까지 내렸다. [휴대폰](study/d0-continuous-last.png), [태블릿 가로](study/d2-continuous-last.png), [태블릿 세로](study/vertical-continuous-last.png)에서 마지막 마디와 아래쪽 양 모서리를 확인했다. |
| 쪽 전환과 재진입 | 마지막 쪽에서 도구를 열고 한 쪽 보기로 바꿔도 7쪽이 유지됐다. 6쪽으로 이동해 [가로 펼침 5~6쪽](study/d2-mode-spread.png)을 확인하고 나갔다가 다시 열어 6쪽을 확인했다. |
| 확대와 이동 | 두 손가락으로 확대하고 상하좌우로 밀어 네 모서리의 색 표시를 검사했다. [오른쪽 아래 확대](study/d2-bottom-right.png)를 포함해 1~7쪽 왕복을 확인했다. |
| 필기 위치 | [펜 도구로 그린 선](study/drawt.png)이 [한 쪽 전체 화면](study/aligned0.png)과 [두 쪽 펼침](study/aligned2.png)에서 같은 음표에 맞았다. [다른 곡에서 재진입](study/tnext.png)해도 필기가 유지됐다. |

## 기기 간 전송과 데이터 보존

같은 기기의 두 모드는 로컬 보관함을 공유한다. 서로 다른 기기에서는 양쪽에 같은 버전의 앱을 설치하고 같은 Google 계정으로 로그인한다. 바로 반영하려면 학원에서 휴대폰의 **설정 → 지금 동기화**가 끝난 뒤 집에서 태블릿의 **지금 동기화**를 누른다. 반대 방향으로 옮길 때는 태블릿을 먼저 동기화한다.

- 기존 에뮬레이터 두 대에서 Room 9에서 10으로 올린 직후 DB를 확인했다. 각각 이미지 5장과 녹음 3건, 휴대폰 세션 3건과 태블릿 세션 6건이 있었다. 두 DB에서 SQLite 무결성 검사와 외래 키 검사를 통과했다.
- 새 설치는 간추린 체르니 100을 1~30번만 생성한다. 이전 설치의 잘못된 기본 31~40번은 원격 연결을 잃지 않도록 DB에 두고 빈 항목은 숨긴다. 사용한 항목은 **악보 → 보관 → 복원**으로 찾을 수 있다. 30번에서 31번을 제안하지 않는다.
- 별도의 테스트 DB와 로컬 Firebase Auth·Firestore·Storage를 연결했다. 휴대폰에서 세 장의 PNG, 필기, 숙제, 피드백, 목표를 저장했다. 태블릿에서 읽고 왼손 85 BPM 연습 기록을 올렸다. 휴대폰에서 이를 수신하고 2쪽만 교체한 뒤 태블릿에서 새 이미지를 받았다. 각 단계에서 세 장의 바이트, 필기 획과 크기, 재실행 시 추가 전송 0건을 검사했다. 한 쪽을 바꿔도 양옆 페이지와 교체한 쪽의 ID는 유지됐다.
- 이후 사용자가 브라우저에서 Google 계정에 로그인한 뒤 [운영 Firebase 검사](../../tools/firebase-check/README.md)를 진행했다. 휴대폰과 태블릿 에뮬레이터에서 앱의 동기화 코드를 실행했다. 두 기기의 곡 ID를 다르게 설정했고, 개인 보관함과 분리된 경로에서 합성 이미지와 1초 무음 파일을 사용했다. [4단계 통과 및 자료 삭제 기록](../../tools/firebase-check/production-result.txt)을 확인했다.
- 운영 환경에서 Firebase 웹 SDK의 직접 다운로드는 시간 초과가 발생했다. 재검사 때는 PC 검사 서버가 해당 파일의 다운로드 링크로 6건을 받아 Android에 전달했다. Android용 Firebase SDK의 직접 연결은 로컬 Firebase에서 확인했다. 실제 기기의 앱 내 Google 로그인, 운영 경로의 직접 전송과 백그라운드 전송 시각은 별도 확인 대상이다.
- 화면 검사에서는 파일 선택으로 이미지 교체를 검증했다. 실물 악보 촬영 시 자동 테두리 인식, S펜 필압, 마이크 음질은 확인하지 않았다.
- 같은 곡을 양쪽에서 동시에 수정하면 변경이 자동으로 합쳐지지 않는다. 진도와 목표는 수정 시각을 비교한다. 이전 버전에 저장된 필기는 당시 화면 크기 정보가 없어 다른 기기에서 위치가 어긋날 수 있다. 다크 모드와 두 알림 항목은 기존처럼 비활성 상태다.

## 재현 방법

전용 테스트 AVD의 휴대폰은 1080×2340, 태블릿은 1920×1200과 1200×1920으로 실행했다. 아래 계측 테스트는 화면 모드와 테스트용 데이터를 변경하므로 전용 AVD에서 실행한다.

```powershell
.\gradlew.bat :app:assembleDebug :app:assembleDebugAndroidTest :app:testDebugUnitTest :app:lintDebug
$runner = 'com.example.littlestar.test/androidx.test.runner.AndroidJUnitRunner'
$classes = 'StudyWorkflowTest','SyncRecoveryTest','SheetGesturesTest','ModeJourneyTest'
$tests = ($classes | ForEach-Object { "com.example.littlestar.$_" }) -join ','
foreach ($serial in 'emulator-5560','emulator-5562') {
    adb -s $serial install -r app/build/outputs/apk/debug/app-debug.apk
    adb -s $serial install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
    adb -s $serial shell am instrument -w -e modeJourney true -e scoreGestures true -e captureScore true -e class $tests $runner
}
adb -s emulator-5562 shell wm user-rotation lock 1
adb -s emulator-5562 shell am instrument -w -e scoreGestures true -e class com.example.littlestar.SheetGesturesTest $runner
adb -s emulator-5562 shell wm user-rotation lock 0
```

교차 전송 검사는 demo-littlestar 프로젝트로 로컬 Firebase 에뮬레이터를 먼저 실행한다. Auth는 19099, Firestore는 18080, Storage는 19199를 사용했다. 테스트용 계정이 자신의 users/{uid} 하위 파일에 접근할 수 있어야 한다. 테스트마다 새 키를 사용한다.

```powershell
foreach ($serial in 'emulator-5560','emulator-5562') {
    foreach ($port in 19099,18080,19199) { adb -s $serial reverse tcp:$port tcp:$port }
}
$key = [guid]::NewGuid().ToString('N')
foreach ($step in 1..4) {
    $serial = if ($step % 2 -eq 1) { 'emulator-5560' } else { 'emulator-5562' }
    adb -s $serial shell am instrument -w -e studyStep $step -e studyPair $key -e class com.example.littlestar.StudyExchangeTest $runner
}
```

[이전 버전의 악보·녹음 전송과 오류 복구 검사](README.md)

### 폴더와 악보 메뉴 확인

- 홈의 **최근 등록**은 선택한 폴더 안에서 페이지가 있는 곡만 보여 준다. **전체** 검색 결과와 곡 상세의 **저장 폴더**가 실제 위치다. 연습 진도의 분류와 저장 폴더는 별개다.
- 전체 화면에서 문제를 재현한 다음 다른 곡을 열거나 앱을 종료하기 전에 **설정 → 진단 기록 보기 → 진단 파일 저장**으로 이동한다. 미리보기를 검토하고 저장한 파일을 필요할 때만 공유한다.
- 앱은 마지막으로 연 전체 화면 악보의 상태와 동작을 메모리에 최대 40개 보관한다. `TAP_MENU`는 메뉴 전환, `TAP_PREVIOUS`와 `TAP_NEXT`는 장 넘김 요청이다. 기본 폴더 이름과 현재 선택 폴더 일치 여부, 동기화 상태도 확인할 수 있다. 곡명과 직접 만든 폴더 이름은 기록에 넣지 않는다. 앱이 강제로 종료된 경우에는 이 기록이 남지 않는다.
