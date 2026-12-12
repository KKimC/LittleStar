# Dots에서 PDF로 악보 추가하기

## 사진을 보내기 전에

1. 책을 펴고 한 면씩 정면에서 찍는다. 인쇄된 쪽수, 가장자리 필기, 첫 음자리표와 끝 세로줄이 들어오게 한다. 제본 쪽을 평평하게 펴고 휴대폰 그림자가 지지 않게 하면 좋다.
2. LittleStar **설정 → ChatGPT Dots 연습 코치 → Dots 악보함 → Dots 악보 요청문 복사**를 누른다. Dots 대화에 요청문과 사진을 함께 보낸다. 이 요청문은 연습 요약을 포함하지 않는다.
3. Dots에 PDF 도구로 원근과 밝기를 보정하고 원본과 모든 쪽을 대조하도록 요청한다. 손글씨와 음표는 그대로 보존한다. 한 곡당 암호 없는 PDF 한 개를 사용한다. PDF 생성과 업로드에는 해당 도구가 지원되는 Dots 환경이 필요하다.

## 바로 등록하기

Dots가 만든 PDF를 Android에서 **공유 → LittleStar** 또는 **연결 앱 → LittleStar**로 연다. 기기에서 직접 **악보 추가 → PDF 악보 가져오기**를 사용해도 된다. 미리보기에서 쪽 순서와 제목, 저장 위치를 확인하고 저장한다. LittleStar의 Drive 전체 읽기 권한은 이 과정에 필요하지 않다.

- 파일명은 `LittleStar - 곡 제목.pdf`로 정한다. 예를 들어 `LittleStar - 간추린 체르니 100 10번 - 6도와 3도 겹음 연습.pdf`처럼 교재 순번을 먼저 적는다. 교재 그림 속 순번과 우측 상단의 원곡 번호는 다를 수 있다.
- 간추린 체르니 100의 1~30번 중 보이는 빈 악보가 있으면 기존 곡에 등록하는 선택지가 나온다. 빈 칸에 넣으면 그 곡의 숙제와 진도가 유지된다. 해당 선택을 해제하면 새 곡으로 저장할 수 있다.
- 선생님이 한 쪽에만 표시했다면 그 면만 PDF로 만들어 기존 곡에서 해당 쪽의 교체를 선택한다. 나머지 쪽은 유지된다. 필기 위치가 맞도록 기존 악보와 같은 범위로 자른다. 여러 쪽은 페이지 추가 또는 전체 교체에서 가져온다.
- 원본은 사용자가 보관하고 앱은 연습에 쓸 이미지를 순서대로 저장한다. 변환 기준은 긴 변 2,560픽셀, 최대 20쪽, PDF 40MB, 변환된 이미지 합계 24MB이다. 초과하면 파일을 나눈다.

## 선택 사항인 Drive 자동 등록

1. LittleStar와 Dots에 같은 Google 계정을 연결한다. [Dots의 앱 연결 안내](https://help.openai.com/en/articles/20001530-getting-started-with-your-dot)를 참고한다. Dots에서 Drive 업로드가 가능해야 한다.
2. 내 Drive에 비공개 전용 폴더를 만들고 폴더 링크를 복사한다. LittleStar **Dots 악보함 → Drive 자동 등록 설정**에 붙여 넣고 권한을 검토한다. **한 기기에서만 켠다.** 나머지 기기에는 기존 Firebase 동기화로 등록된 악보를 전달한다.
3. Google의 [Drive 읽기 전용 권한](https://developers.google.com/workspace/drive/api/guides/api-specific-auth)은 Drive 전체 파일을 볼 수 있는 범위다. 앱은 지정한 본인 소유 폴더의 바로 아래에 본인이 소유한 `LittleStar - `로 시작하는 PDF만 가져온다. 다른 앱이 만든 PDF를 읽기 위해 이 권한을 사용한다. Drive의 원본 파일은 수정하거나 삭제하지 않는다.
4. **연결하고 가져오기**는 해당 폴더에 이미 있는 파일도 처리한다. 연결 후 **Dots 악보 요청문 복사**를 다시 누르면 업로드할 폴더 링크까지 들어간다. 이 요청문을 Dots에 보낸다. 실제 등록 결과는 LittleStar에서 확인한다.
5. 앱을 열면 직전 확인 후 1분 이상 지난 경우 새 파일을 확인한다. 백그라운드는 네트워크 연결 시 30분 주기로 예약한다. Android가 실행을 늦출 수 있다. **지금 악보 확인**을 누르면 즉시 확인한다. [WorkManager의 실행 주기 안내](https://developer.android.com/develop/background-work/background-tasks/persistent/getting-started/define-work)
6. 제목에 맞는 빈 체르니 칸을 우선 사용한다. 그 밖에는 **Dots 악보함**에 새 악보로 보관한다. 자동 등록은 같은 기기의 같은 보관함에서 PDF 내용의 SHA-256으로 중복을 막는다. 제목이 같아도 PDF 내용이 달라지면 새 악보로 남긴다. 이미 받은 파일을 삭제한 뒤 다시 등록하려면 직접 가져온다.
7. 한 번에 새 악보 5개까지 처리하고, 목록은 최신 1,000개까지 확인한다. **자동 등록 해제**를 누르면 이후 확인을 중단한다. 기존 악보와 원본은 남는다. Google 계정에 부여한 권한과 ChatGPT의 Drive 연결은 각각 관리한다.

## 개발 환경

Google Cloud 프로젝트에 Google Drive API 활성화, Android 앱 패키지 및 서명에 맞는 OAuth 클라이언트와 `drive.readonly` 동의 설정이 필요하다. 계정이 테스트 사용자인지, 공개 배포 시 권한 검증이 필요한지 확인한다. [Google Android 권한 요청 안내](https://developer.android.com/identity/authorization)를 참고한다. Firebase 로그인과 Drive 읽기는 별도의 승인이다. 앱은 Drive 토큰을 파일에 저장하지 않는다.

## 에뮬레이터 확인

Android API 37의 전용 휴대폰과 가로 태블릿에서 검증했다. `ScorePdfTest`는 테스트용 PDF와 가상 파일 목록, 실제 Android PDF 렌더러 및 임시 Room DB를 사용한다. 잘못된 PDF, 21쪽 파일, 한 쪽 교체 시 여러 쪽 선택, 동일 PDF 중복, 제목이 같은 수정본, 빈 교재와 기존 메모 보존을 확인한다.

`SheetGesturesTest#localPdfPractice`는 로그아웃된 테스트 기기의 앱 캐시에 각 두 쪽인 `qa-score-1.pdf`와 `qa-score-2.pdf`를 준비한 뒤 `scoreGestures=true`, `pdfMode=PHONE` 또는 `TABLET`로 실행한다. 두 곡을 차례로 등록하고 실제 연습 뷰어에서 세로 연속 보기로 두 번째 쪽까지 스크롤한다. 원본 PDF와 해당 화면 캡처는 저장소에 포함하지 않는다.

2026년 12월 12일 디버그 빌드에서 각 기기의 기존 회귀 검사 25개와 별도 PDF 검사 3개가 통과했다. 휴대폰의 실제 악보 검사에서 한 번 Compose 테스트 도중 스레드 오류가 발생해 단독으로 다시 실행해 통과했다. 합성 PDF로 Android 열기 및 읽기 권한을 포함한 공유 요청에서 교재 빈 칸 선택을 확인했다. 단위 테스트 11개와 로컬 Firebase 왕복 4단계, 실시간 동기화 및 백업 검사가 통과했다. Lint 오류는 0개, 기존 경고는 25개다.

운영 Google 계정의 권한 승인, 실제 Dots의 PDF 생성·업로드와 Drive에서 자동 수신하는 전체 과정은 확인하지 않았다.
