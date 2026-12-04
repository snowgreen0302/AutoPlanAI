# AUTO PLAN AI

> 메신저로 잡은 약속을 온디바이스 AI로 자동 감지해 대중교통 경로 탐색, 기상·출발 알람, 기본 캘린더 등록, 실시간 GPS 기반 ETA 응답까지 한 번에 처리하는 안드로이드 앱입니다.

![Kotlin](https://img.shields.io/badge/Kotlin-7F52FF?style=flat-square&logo=kotlin&logoColor=white)
![Android](https://img.shields.io/badge/Android-3DDC84?style=flat-square&logo=android&logoColor=white)
![PyTorch Mobile](https://img.shields.io/badge/PyTorch_Mobile-EE4C2C?style=flat-square&logo=pytorch&logoColor=white)
![TMAP API](https://img.shields.io/badge/TMAP_Transit_API-0064FF?style=flat-square&logoColor=white)

---

## 기획 배경

평소 카카오톡이나 디스코드로 약속을 잡고 나면 캘린더에 따로 옮겨 적고, 지도 앱으로 얼마나 걸리는지 검색한 다음, 준비 시간까지 계산해서 알람을 맞추는 과정이 꽤 번거로웠습니다. 약속 당일에 상대방에게 "어디쯤이야?"라고 연락이 오면 이동 중에 또 지도를 켜서 남은 시간을 확인하고 답장해야 하는 불편함도 있었고요.

그래서 **"메신저 알림만 오면 알아서 약속을 파악하고, 출발·기상 알람부터 캘린더 등록, 도착 예정 시간(ETA) 답장까지 자동으로 처리해 주는 모바일 에이전트가 있으면 어떨까?"** 하는 생각에서 이 프로젝트를 시작하게 되었습니다. 개인 메시지 내용을 외부 서버로 보내지 않기 위해 AI 모델은 스마트폰 내부에서 직접 돌아가는 **온디바이스(On-Device)** 방식으로 구현했습니다.

---

## 주요 기능

### 1. 백그라운드 메신저 약속 자동 감지
* 카카오톡, 디스코드, 기본 문자(삼성/구글 메시지) 알림을 `NotificationListenerService`로 백그라운드에서 상시 감지합니다.
* 앱을 종료해 둔 상태에서도 약속 메시지가 오면 자동으로 일정을 등록하고 상단 알림으로 알려줍니다.
* 그룹 요약 알림이나 짧은 시간 내 반복되는 중복 알림을 걸러내어 같은 일정이 여러 번 등록되지 않도록 처리했습니다.

### 2. 온디바이스 AI 추론 (KoELECTRA 3-Head)
* Google Colab에서 학습한 KoELECTRA 기반 3-Head 멀티태스크 모델을 PyTorch Mobile(`.ptl`)로 변환해 앱 내부에 탑재했습니다.
* 하나의 메시지가 들어오면 아래 3가지를 동시에 분석합니다.
  * **의도 분류 (Intent):** 약속 잡기 / 위치 질문(ETA) / 일상 대화 구분
  * **정보 추출 (Slot NER):** 날짜, 시간, 장소 등 약속 핵심 정보 추출
  * **말투 판별 (Reply Style):** 상대방과의 관계에 맞는 응답 말투 파악
* 앱 내 **AI 시뮬레이터 탭**에서 원하는 문장을 직접 넣어 추론 결과를 바로 테스트해 볼 수 있습니다.

### 3. TMAP 대중교통 경로 탐색 & 스마트 역산 알람
* 설정해 둔 기본 출발지(집 주소)에서 약속 장소까지의 TMAP 대중교통 최적 경로, 소요 시간, 환승 횟수, 예상 요금을 자동으로 가져옵니다.
* `약속 시각 - (대중교통 이동 시간 + 개인 준비 시간 + 여유 시간)`을 계산해 **집 출발 시각**과 **자동 기상 알람 시각**을 역산합니다.

### 4. 앱 내 날짜별 알람 관리 & 전체 화면 알람
* 안드로이드 기본 시계 앱은 요일별 반복 설정 위주라 다음 주·다음 달의 특정 날짜 일정을 관리하기에 한계가 있었습니다.
* 이를 해결하기 위해 앱 내부에 **알람 관리 탭**을 별도로 구현해, 정확한 날짜(`YYYY.MM.DD`)별 기상·출발 알람을 확인하고 개별 ON/OFF 및 알람 소리 변경(`RingtoneManager`)이 가능하도록 만들었습니다.
* 알람 시각이 되면 `FullScreenIntent`를 통해 전체 화면 알람과 진동·알람음이 울리며, 5분 뒤 다시 알림(스누즈)과 끄기 기능을 지원합니다.

### 5. 실시간 GPS 기반 ETA 자동 응답 & 기본 캘린더 연동
* 일정 등록과 알람 역산은 **집 주소** 기준으로 계산하되, `"어디쯤이야?"` 같은 위치 질문에 대한 ETA 응답은 스마트폰의 **실시간 현재 위치(`FUSED_PROVIDER`)**를 기준으로 계산합니다.
* 일정별로 상대방 관계(교수님, 상사, 선배/지인, 친구, 가족 등)를 지정해 두면 그에 맞는 자연스러운 말투로 도착 예정 시간 답변을 생성합니다.
* 앱에서 일정을 추가·수정·삭제하면 `CalendarContract`를 통해 스마트폰 기본 캘린더(삼성/구글 캘린더)에도 자동으로 동기화됩니다.
* 설정에서 준비 시간이나 집 주소를 바꾸면 기존에 등록된 일정, 알람, 캘린더, 바탕화면 위젯까지 즉시 재계산되어 반영됩니다.

---

## 기술 스택

| 구분 | 사용 기술 |
| :--- | :--- |
| **Language** | Kotlin |
| **UI / Layout** | Android XML, Material Design 3, ViewBinding, AppWidget |
| **On-Device AI** | PyTorch Mobile (`torchscript`), KoELECTRA-small (3-Head Multi-task) |
| **AI Training** | Python, PyTorch, HuggingFace Transformers (Google Colab) |
| **API & Location** | TMAP 대중교통 API, Android `LocationManager` (`FUSED_PROVIDER`) |
| **System Integration** | `NotificationListenerService`, `AlarmManager`, `CalendarContract` |

---

## 프로젝트 구조

```text
AutoPlanAI/
├── app/
│   └── src/main/
│       ├── assets/                  # 온디바이스 AI 모델 (.ptl) 및 vocab.txt
│       └── java/com/autoplan/ai/
│           ├── ai/                  # KoELECTRA 추론기 (싱글톤), ETA 답변 생성기
│           ├── alarm/               # 날짜별 알람 스케줄러, 전체 화면 알람 UI, 사운드 관리
│           ├── calendar/            # 기본 캘린더 자동 동기화 (CalendarContract)
│           ├── data/                # 일정 데이터 모델 및 로컬 저장소
│           ├── service/             # 메신저 백그라운드 알림 감지 서비스
│           ├── transit/             # TMAP 대중교통 경로 및 좌표 검색 API 연동
│           ├── ui/                  # 홈, 알람 관리, AI 시뮬레이터, 설정 화면
│           ├── util/                # 권한 체크, 실시간 GPS 위치 조회
│           └── widget/              # 바탕화면 홈 위젯
└── Colab_AI_Training/
    └── AutoPlanAI_Train.ipynb       # KoELECTRA 3-Head 모델 학습 및 모바일 변환 노트북
```

---

## 개발 중 트러블슈팅

* **온디바이스 모델 중복 로드로 인한 OOM(메모리 초과) 크래시**
  * 초기에는 화면(Fragment)이나 백그라운드 서비스가 열릴 때마다 약 54MB 크기의 `.ptl` 모델을 새로 로드해 앱이 강제 종료되는 문제가 있었습니다.
  * 이를 해결하기 위해 `AppointmentClassifier`를 앱 전체에서 단 1회만 모델을 로드하는 **싱글톤 패턴**으로 변경하고, 추론 작업을 백그라운드 스레드(`Dispatchers.Default`)로 분리해 안정성을 확보했습니다.
* **최신 안드로이드 환경에서 실시간 GPS 갱신 지연**
  * `GPS_PROVIDER`만 우선 조회할 경우 에뮬레이터나 실내 환경에서 이전 캐시 좌표가 계속 반환되는 현상이 있었습니다.
  * Android 12 이상에서 Google 지도와 동일하게 `FUSED_PROVIDER`를 최우선으로 조회하도록 수정해 실시간 이동에 따른 ETA 정확도를 높였습니다.
* **메신저 알림 중복 수신 문제**
  * 카카오톡과 디스코드는 메시지 1건에도 그룹 요약 알림(`FLAG_GROUP_SUMMARY`)이나 상태 갱신 알림이 연속으로 들어오는 경우가 많았습니다.
  * 요약/진행 중 알림을 필터링하고 15초 슬라이딩 캐시를 적용해 동일 약속이 중복 등록되는 문제를 막았습니다.

---

## 실행 방법

1. 이 저장소를 클론하고 Android Studio에서 프로젝트를 엽니다.
   ```bash
   git clone https://github.com/snowgreen0302/AutoPlanAI.git
   ```
2. `app/src/main/assets/` 폴더 안에 학습된 모델 파일(`auto_plan_v2_mobile.ptl`, `vocab.txt`)이 있는지 확인합니다.
3. 프로젝트 루트의 `local.properties` 파일 맨 아래에 발급받은 TMAP API 키를 추가합니다. (`local.properties`는 `.gitignore`로 GitHub 업로드에서 제외되어 있습니다.)
   ```properties
   TMAP_API_KEY=여기에_발급받은_TMAP_API_키_입력
   ```
4. Gradle Sync 후 안드로이드 기기 또는 에뮬레이터에서 실행합니다.
5. 최초 실행 시 안내되는 필수 권한(위치, 알림 표시, 알림 접근, 기본 캘린더)을 허용하고, 백그라운드 상시 감지를 위해 설정 탭에서 **배터리 최적화 제외**를 활성화합니다.