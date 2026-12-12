# LittleStar 동기화 검사

휴대폰과 태블릿 AVD에서 LittleStar의 Room, SyncEngine과 StudySync를 실행한다. 브라우저의 Firebase 웹 SDK가 Firestore와 Storage 전송을 맡는다. PC에서 한 번 로그인하면 양쪽 AVD가 같은 계정의 별도 테스트 경로를 사용한다. Google 로그인과 Firebase 인증 토큰은 브라우저가 관리한다. Android 에뮬레이터는 실제 사용자 ID나 인증 토큰을 받지 않는다.

운영 검사에서는 웹 SDK로 파일을 통째로 받는다. 재시도 시간이 초과된 경우에만 PC의 검사 서버가 해당 테스트 파일의 다운로드 링크를 받아 파일을 읽는다. 이 링크에는 사용자 ID가 포함된 경로와 해당 파일용 토큰이 있다. 서버는 지정한 버킷에서 이번 실행의 요청과 일치하는 파일만 받고 링크를 기록하지 않는다. 권한 오류가 나면 검사를 중단한다. 로컬 리허설에서는 이 대체 경로를 항상 검사한다.

이 방식은 Android의 Google 로그인 UI, Android용 Firebase SDK의 운영 환경 연결이나 WorkManager의 자동 실행 시각까지 검증하지 않는다. Android용 Firebase SDK와 로컬 서버의 직접 연결은 [기기 간 동기화 검사](../../docs/emulator-check/firebase.md)로 확인한다. 두 전송 방식 모두 앱 본체와 분리한 테스트 DB를 쓴다.

## 2026년 12월 12일 운영 검사 결과

**두 Android 에뮬레이터에서 4단계를 통과했다.** [운영 실행 기록](production-result.txt)의 시간은 UTC 기준이다. 15시 25분 03초 한국 시각에 검사 자료 삭제까지 확인했다. 문서 쓰기 33회, 조회 결과 누적 60건, 파일 올리기 11회, 내려받기 9회로 집계됐다. 이 값은 테스트에서 집계한 작업과 조회 결과로, 과금 내역이나 고유 문서 수를 나타내지 않는다.

첫 실행은 태블릿의 첫 파일을 받는 도중 웹 SDK의 재시도 한도를 초과해 중단했다. 해당 실행에서 만든 자료는 삭제했다. 재검사에서도 직접 내려받기는 시간 초과가 발생해 최종 검사에서 9건 모두 PC 검사 서버를 통해 받았다. 이 변경은 검사 도구에만 적용했다. 운영 Firebase 보안 규칙과 앱의 전송 방식은 변경하지 않았다.

기기 간 작업은 [StudyExchangeTest](../../app/src/androidTest/java/com/example/littlestar/StudyExchangeTest.kt)에서 확인한다. [실시간 자동 수신](../../app/src/androidTest/java/com/example/littlestar/LiveCloudJourneyTest.kt)은 로컬 Firebase에서만 검사한다.

## 준비와 실행

프로젝트 루트에서 실행한다. adb와 Node.js를 사용할 수 있어야 한다. 검사 서버는 LSPhone과 LSTablet이라는 전용 AVD의 이름과 포트를 확인한다. 테스트 APK를 갱신하면 기존 앱 실행이 중단되므로 실물 기기는 대상으로 지정하지 않는다.

```powershell
.\gradlew.bat :app:assembleDebug :app:assembleDebugAndroidTest
foreach ($id in 'emulator-5560','emulator-5562') {
    adb -s $id install -r app/build/outputs/apk/debug/app-debug.apk
    adb -s $id install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
}
npm ci --ignore-scripts --prefix tools/firebase-check
```

- **로컬 검사**는 demo-littlestar의 Auth 19099, Firestore 18080, Storage 19199를 켜 두고 `node tools/firebase-check/server.cjs`를 실행한다. 브라우저에서 [검사 화면](http://localhost:18262/)을 열면 자동으로 시작한다. [로컬 결과](local-result.txt)는 운영 서버 결과와 별개다.
- **운영 검사**는 먼저 PowerShell에서 `$env:LITTLESTAR_QA_PROJECT`를 확인한 Firebase 프로젝트 ID로 설정한다. `node tools/firebase-check/server.cjs --live`로 시작한다. [검사 화면](http://localhost:18262/)이 운영 프로젝트를 표시하는지 확인한다. Google 로그인 후 검사를 누르고 LittleStar에 연결한 계정을 선택한다. 처음 로그인하는 계정은 Firebase Auth에 사용자가 생성될 수 있다. 검사가 끝날 때까지 탭을 열어 둔다.
- 서버는 이 PC의 루프백 포트 18261과 18262만 사용한다. 아직 검사를 시작하지 않았으면 2시간 뒤 종료된다. `--close-avds`를 추가하면 종료 시 이 검사에 사용한 전용 AVD도 종료한다.

## 검증 내용과 정리

1. 휴대폰에서 테스트 곡 1개에 PNG 3장, 펜 획, 피드백, 숙제, 연습 목표와 이어볼 쪽을 저장한다.
2. 태블릿에서 같은 곡을 다른 로컬 ID로 연결한다. 레슨 도착과 이어볼 쪽을 확인하고 연습 구간 B, 왼손 85 BPM 연습 기록, 1초 무음 파일을 보낸다.
3. 휴대폰에서 동기화 전에 숙제와 구간 A를 지정하고 악보 2쪽만 교체한다. 예전 쪽 정보로 재교체가 거부되는지 확인한다. 동기화 후 새 숙제와 태블릿의 BPM이 모두 남아야 하고, 구간은 두 후보를 보관해야 한다. 해당 실행 전용 Room DB와 합성 파일로 백업을 만든다.
4. 태블릿에서 세 이미지 바이트, 필기, 기록과 무음 파일을 대조한다. 교체 전 사진과 필기를 복원하고 구간 B를 선택한다. 두 번째 테스트 백업을 만들어 삭제한 뒤, 휴대폰 백업을 복원하고 Room을 다시 열어 교체된 2쪽과 구간 A, 필기, 85 BPM을 검증한다. 각 단계에서 변경 없는 동기화의 올림과 내려받음은 모두 0건이어야 한다.

Firestore는 `users/{uid}/qa_{실행번호}_{컬렉션}_v3`, Storage는 `users/{uid}/v3/{분류}/qa_{실행번호}_{파일명}`만 사용한다. 실행번호는 매번 무작위로 생성한다. 검사 종료 시 이번 실행의 문서와 파일 목록만 정리하고 서버에서 다시 확인한다. 브라우저나 네트워크가 중간에 끊기면 일부 테스트 자료가 남을 수 있다. 삭제 오류가 뜨면 같은 탭의 정리 재시도 버튼을 사용한다. 기존 보관함과 보안 규칙은 변경하지 않는다.
