# 결정 기록

되돌리기 어려운 결정만 적습니다.

## D-001 앱 이름·패키지명 (2026-11-28)
- **결정:** 앱 이름 `Caduceus`, `applicationId` `com.jeiel85.caduceus`.
- **이유:** Nous가 Hermes 브랜드를 흉내 낸 앱을 경고하고 있고, Play 사칭 정책에도 걸릴 수 있어 이름에 Hermes를 넣지 않았습니다. 스토어 설명에만 "for Hermes Agent"로 호환 대상을 밝힙니다. 패키지명은 전역 규칙(`com.jeiel85.<앱이름>`)을 따랐습니다.
- **알려진 충돌:** 같은 이름의 Hermes용 PWA(`SunnySydeUp/caduceus-dashboard`, ★1, 2026-11-24 생성)가 있습니다. 패키지·플랫폼이 다르고, 스토어 제목에 부제를 붙여 구분합니다.
- **되돌리기:** 패키지명은 Play에 올린 뒤 바꿀 수 없습니다.

## D-002 아키텍처: MVVM 단일 모듈, DI 프레임워크 없음 (2026-11-28)
- **대안:** MVC, MVP, MVI, Clean Architecture(멀티 모듈), Hilt.
- **결정:** Compose + ViewModel(StateFlow), `data/`와 `ui/` 패키지 분리, `AppContainer` 수동 주입.
- **이유:** 설계서 §4.1. 화면 5개, 의존 객체 4개 규모에서 UseCase 계층과 DI 프레임워크는 전달 코드만 늘립니다.

## D-003 서버 연동: 대시보드 API만 사용, 서버 플러그인 없음 (2026-11-28)
- **대안:** Hermes API 서버(:8642, OpenAI 호환 SSE), 별도 Relay 플러그인, SSH로 CLI 실행.
- **결정:** `hermes dashboard`의 네이티브 로그인 + REST + `/api/ws` JSON-RPC.
- **이유:** 서버에 아무것도 설치하지 않아도 되고, 승인·크론·세션·프로필을 모두 다룰 수 있는 유일한 공개 경로입니다. 공식 데스크톱 앱과 같은 프로토콜이라 앞으로도 유지될 가능성이 큽니다.
- **비용:** 앱이 닫혀 있을 때 푸시를 받을 길이 없습니다(로드맵 v0.2 이후).

## D-004 배포 채널별 빌드·키 분리 (2026-11-28)
- **결정:** product flavor `play`/`github`. 키는 채널마다 따로(Play 업로드 키, GitHub APK 키). GitHub 빌드만 업데이트 확인 코드를 갖고, 그것도 릴리스 페이지를 여는 것까지만 합니다(`REQUEST_INSTALL_PACKAGES` 없음). Play 빌드에는 업데이트 코드가 없습니다.
- **이유:** 전역 배포 규칙. 앱 내 APK 설치는 권한 범위가 넓고 Play 정책상 GitHub 빌드에도 꼭 필요하지 않아 MVP에서는 넣지 않았습니다.
- **변경(v0.2.1):** GitHub 빌드에 앱 내 자동 업데이트를 넣었습니다(D-012). Play 빌드에는 여전히 업데이트 코드·권한이 없습니다.
- **변경(v0.4.0):** Play 빌드가 Google Play에 새 버전을 묻고 Play 등록정보로 안내합니다(D-014). 설치 코드·권한은 여전히 없습니다.

## D-005 비밀값 저장: Android Keystore AES-GCM (2026-11-28)
- **대안:** EncryptedSharedPreferences(지원 중단), 비밀번호 저장 안 함.
- **결정:** Keystore의 내보낼 수 없는 AES-256 키로 비밀번호·토큰·SSH 키를 암호화해 SharedPreferences에 저장. 백업·기기 이전 제외.
- **이유:** 토큰 수명이 짧아(약 15시간) 비밀번호 없이는 매일 다시 로그인해야 합니다. 저장 형식을 바꾸면 기존 사용자가 다시 로그인해야 하므로 형식에 버전(`servers.v1`, 키 별칭 `.v1`)을 붙였습니다.

## D-006 SSH 라이브러리: JSch(mwiede 포크) + Bouncy Castle (2026-11-28)
- **대안:** sshj, Apache MINA SSHD.
- **결정:** `com.github.mwiede:jsch` 0.2.21, `bcprov-jdk18on` 1.79. 앱 시작 시 안드로이드의 축소판 BC 공급자를 전체 BC로 교체합니다.
- **이유:** 포트포워딩만 필요하고, 의존성이 작고, F-Droid의 다른 Hermes 클라이언트도 같은 조합으로 검증했습니다. 호스트 키 TOFU는 `HostKeyRepository`로 키 교환 중에 검사합니다.

## D-007 라이선스: MIT (2026-11-28)

## D-008 빠른 연결 형식: `caduceus://connect?d=` + base64url JSON, 버전 1 (2026-11-28)
- **대안:** 서버 플러그인으로 1회용 페어링 코드 발급(Hermex·Fleet 방식), Hermes 네이티브 로그인 브라우저 흐름.
- **결정:** 서버에 아무것도 설치하지 않는 원칙(D-003)을 지키려고, 연결 정보 자체를 QR·코드에 담습니다. 비밀번호는 기본 제외.
- **되돌리기 어려운 이유:** 이미 인쇄·공유된 QR과 스크립트가 이 형식을 씁니다. 바꿀 때는 `v`를 올리고 1도 계속 읽습니다(`ConnectLinkTest`가 스크립트 출력을 고정).

## D-009 QR 스캐너: Google Play services 코드 스캐너 (2026-11-28)
- **대안:** CameraX + ML Kit 번들, ZXing.
- **결정:** `play-services-code-scanner`. 카메라 권한이 필요 없고 앱 크기가 늘지 않습니다.
- **비용:** Play services가 없는 기기(일부 커스텀 ROM, 향후 F-Droid 빌드)에서는 스캐너가 열리지 않습니다. 이때는 휴대폰 카메라 딥링크나 코드 붙여넣기로 연결합니다. F-Droid 채널을 만들 때 다시 검토합니다.

## D-010 백그라운드 승인 알림: 포그라운드 서비스 없이 (2026-11-28)
- **대안:** 대화 중 포그라운드 서비스로 소켓 유지, 서버 플러그인 + 푸시(FCM·ntfy).
- **결정:** 앱 프로세스가 소켓을 쥐고 있는 동안에만, 앱이 백그라운드일 때 승인·질문 알림을 띄웁니다. 승인 알림에는 이번만 허용/거부 버튼을 둡니다.
- **이유:** Android 14+의 포그라운드 서비스는 유형 선언과 Play Console 권한 신고가 필요하고, 대화 앱의 용도(`remoteMessaging` 등)가 이 앱에 딱 맞지 않습니다. 푸시는 서버에 아무것도 설치하지 않는 원칙(D-003)과 부딪힙니다.
- **비용:** 시스템이 프로세스를 정리하면 알림이 오지 않습니다(돌아오면 `open_requests`로 카드는 다시 뜹니다). 실사용에서 놓침이 잦으면 포그라운드 서비스를 다시 검토합니다.

## D-011 프록시 앞단 지원: HTTP Basic 대신 세션 토큰 + 프록시 헤더 (2026-11-28)
- **대안:** 리버스 프록시 HTTP Basic 인증(백로그 원안).
- **결정:** Hermes의 배포 세션 토큰(`session-token` 공급자) 로그인과, 연결마다 저장하는 추가 헤더(Cloudflare Access `CF-Access-Client-Id/Secret` 등)를 지원합니다.
- **이유:** 프록시 Basic은 `Authorization` 헤더를 쓰는데, 같은 헤더로 Hermes Bearer 토큰을 보내야 해서 둘을 함께 쓸 수 없습니다. Hermes Desktop도 같은 이유로 추가 헤더에서 `Authorization`을 빼고 토큰·추가 헤더 방식만 둡니다(apps/desktop README, v0.23.4).
- **되돌리기 어려운 부분:** 저장 형식에 `auth`(PASSWORD/TOKEN) 필드와 비밀값 `SESSION_TOKEN`·`EXTRA_HEADERS`(JSON)를 더했습니다. 필드가 없으면 PASSWORD로 읽습니다.

## D-012 GitHub 빌드 앱 내 자동 업데이트 (2026-11-29)
- **대안:** 지금처럼 릴리스 페이지만 열기(D-004), GitHub API `releases/latest`의 APK를 바로 설치.
- **결정:** 다른 사이드로드 앱(BebeCup·Homebase·Markleaf)과 같은 방식. 릴리스마다 워크플로가 `update.json`(`versionCode`, `versionName`, `apk`, `sha256`, `size`)을 첨부하고, 앱은 `releases/latest/download/update.json`을 읽습니다. APK 주소는 앱이 저장소·`v<versionName>`·파일 이름으로 직접 만듭니다. 받은 APK는 크기·SHA-256·패키지·versionCode를 확인하고, 설치본이 GitHub 키(`UPDATE_SIGNER_SHA256`)로 서명돼 있을 때만 PackageInstaller 세션으로 설치합니다. 앱이 앞에 올 때(6시간에 한 번)와 12시간마다 WorkManager로 확인하고, Android 12 이상에서는 앱을 쓰지 않는 동안 확인 없이 설치합니다(설정에서 끌 수 있음). 그 밖에는 배너·알림으로 알립니다.
- **권한:** GitHub 빌드에만 `REQUEST_INSTALL_PACKAGES`, `UPDATE_PACKAGES_WITHOUT_USER_ACTION`, `ENFORCE_UPDATE_OWNERSHIP`. Play 빌드는 그대로 Play가 업데이트합니다(전역 채널 규칙).
- **되돌리기 어려운 부분:** `update.json` 형식은 이미 설치된 앱이 읽는 공개 계약이라 바꾸지 않습니다. GitHub 키를 바꾸면 워크플로의 `GITHUB_APK_SHA256`과 `app/build.gradle.kts`의 `UPDATE_SIGNER_SHA256`을 함께 고칩니다. 업데이터가 없는 v0.2.0 이하는 한 번은 직접 설치해야 합니다.

## D-013 끝난 일 알림: 15분 크론 확인 + ntfy(UnifiedPush) 즉시 전달 (2026-11-29)
- **문제:** writer 프로필 크론 결과가 텔레그램에는 왔는데 앱에는 오지 않았습니다(사용자 보고). 앱은 열어 둔 대화의 승인·질문만 알렸고(D-010), FCM은 없습니다.
- **대안:** FCM(공개 APK는 Firebase 서비스 계정 키를 서버에 나눠 주거나 중계 서버가 필요해 D-003과 충돌), 포그라운드 서비스로 상주 연결(D-010의 이유 그대로), ntfy만 쓰기(Hermes 설정을 바꾸기 전에는 아무것도 오지 않음), 15분 확인만 쓰기(늦음).
- **결정:** 둘 다 둡니다. ① WorkManager가 약 15분마다 저장된 서버(SSH 터널 제외)의 `/api/cron/jobs`를 읽어 `last_run_at`이 바뀐 작업을 알립니다. 첫 확인은 기준만 기록하고, 앱이 그 서버에 온라인이면 그 연결을 다시 씁니다. ② 설정에서 ntfy 같은 UnifiedPush 배포자에 등록하면, Hermes v0.23.4에 내장된 ntfy 플랫폼(`plugins/platforms/ntfy`)이 크론 결과를 그 토픽으로 보내고(`--deliver telegram,ntfy:<토픽>`) 앱이 바로 알립니다. Hermes 크론 전달문의 `(job_id: …)`로 작업을 알아보고, 30분 안에 같은 작업을 두 경로가 모두 알리면 먼저 온 것만 보입니다. 백그라운드에서 끝난 대화 답변도 알립니다(소켓이 살아 있는 동안).
- **이유:** 서버에 아무것도 설치하지 않습니다. ntfy는 Hermes가 이미 가진 기능을 설정만 하면 되고, Homebase가 쓰는 라이브러리 없는 UnifiedPush 수신을 그대로 옮겼습니다. 15분 확인은 Hermes 설정 없이도 바로 동작합니다.
- **비용:** 15분 확인은 Doze에서 더 늦어질 수 있고, 저장된 비밀번호·토큰으로 백그라운드 로그인을 합니다. WorkManager가 Play 빌드에도 들어가지만 포그라운드 서비스 항목과 권한은 매니페스트에서 뺐습니다(D-010 유지). ntfy.sh를 쓰면 크론 결과가 평문으로 ntfy.sh를 지납니다(텔레그램과 같은 수준).

## D-014 Play 빌드 새 버전 안내: Play In-App Updates API로 묻고 등록정보 열기 (2026-11-29)
- **문제:** Play 빌드에는 업데이트 코드가 없어(D-004), Play 자동 업데이트를 끈 테스터는 새 버전이 나온 줄 몰랐습니다. 사용자가 Homebase·AI 사용량 앱처럼 맞춰 달라고 했습니다.
- **대안:** 그대로 두기, Play의 즉시·유연 업데이트 흐름(`startUpdateFlowForResult`)으로 앱 안에서 받기, GitHub `update.json`을 읽어 Play 빌드에도 알리기(Play에 아직 없는 버전을 알리게 됨).
- **결정:** 두 앱과 같은 방식. `com.google.android.play:app-update` 2.1.0(Play 빌드만)으로 휴대폰의 Google Play 앱에 묻고, 더 높은 versionCode가 있으면 배너·설정 줄·버전마다 한 번의 알림(조용한 `app_update` 채널)으로 Play 등록정보를 엽니다. 앱이 앞에 올 때 6시간에 한 번, WorkManager로 12시간마다 확인하며 설정에서 알림을 끌 수 있습니다. 설치는 Play가 합니다.
- **이유:** Play가 테스트 트랙까지 알고 있어 이 사용자에게 실제로 열린 버전만 알립니다. 앱이 직접 접속하는 곳이 없고, 업데이트 흐름 UI를 따로 만들지 않아도 됩니다.
- **비용:** Play에서 설치한 사본에서만 답이 옵니다(사이드로드·디버그는 "Play로 확인할 수 없음"). 디버그 빌드는 `--ei caduceus.fakeStoreUpdate <versionCode>`로 흉내 냅니다. 두 빌드의 워커 이름이 같아(`update.UpdateWorker`) `tools/check_r8_keep.py` 한 목록으로 확인합니다.

## D-015 Hermes 밖 서버 알림: 호스트 알림 로그 읽기 + ntfy 보완 (2026-11-30)
- **문제:** 텔레그램에는 메일 분류(뵈뵈)·markleaf 이슈 봇·서버 감시(브살렐) 알림이 오는데 앱에는 오지 않았습니다(사용자 보고). 이 알림은 hermes-setting의 `notify-telegram.sh`가 Bot API로 직접 보내 Hermes 크론·세션에 남지 않으므로, D-013의 15분 크론 확인으로는 볼 수 없습니다.
- **대안:** ntfy만 쓰기(ntfy 앱 설치·토픽 등록 전에는 아무것도 오지 않음), 알림 스크립트가 Hermes 세션에 기록(Hermes 내부 형식에 의존), 서버 플러그인(D-003과 충돌).
- **결정:** 사용자가 정한 대로 "크론이 기본, ntfy는 보완". ① 15분 확인이 설정한 폴더(예: `/opt/alerts`)의 최신 `alerts-YYYY-MM-DD.log` 두 개를 대시보드 `/api/fs/list`·`/api/fs/read-text`로 읽어, 지난번 위치(파일 이름·건수) 뒤의 새 알림을 머리줄의 `[프로필]` 봇 이름으로 알립니다. 첫 확인은 위치만 기록합니다. ② 보내는 쪽이 ntfy 토픽에 `{"type":"caduceus.alert","profile","text"}`를 보내면 바로 알리고, 같은 본문은 30분 안에 한 번만(`RecentAlerts.alertKey`) 알립니다.
- **되돌리기 어려운 부분:** 로그 형식(`=== <시각>[ [프로필]]` + 본문 + 빈 줄)과 ntfy JSON은 hermes-setting 스크립트와 앱 사이의 계약입니다. 태그 없는 줄은 기본 봇으로 읽어 이전 기록과 호환됩니다.
- **비용:** 대시보드 파일 읽기 권한에 기대므로, 관리형 배포처럼 읽기 범위가 잠긴 서버에서는 403으로 조용히 건너뜁니다. 알림 본문(메일 제목 등)이 휴대폰 알림 센터에 30일 남습니다.

## D-016 텔레그램식 봇 대화: 봇 목록·봇 대화방, 이름은 `profile.yaml` (2026-11-30)
- **문제:** 크론 실행마다 세션이 하나씩 생겨 대화 목록이 잘게 쪼개졌고, 텔레그램처럼 봇 하나에서 이어 묻고 답하기가 어려웠습니다. 봇 이름도 텔레그램에만 있었습니다(사용자 요청).
- **대안:** 서버에서 세션을 합치기(Hermes 저장 형식 변경), 텔레그램 세션에 앱에서 이어 쓰기(텔레그램 게이트웨이가 같은 세션을 쥐고 있어 겹쳐 쓰기 위험), 앱 안에서 이름 직접 지정(텔레그램과 따로 관리).
- **결정:** 앱에서만 합쳐 보여 줍니다. 대화 탭은 프로필마다 한 줄이고, 대화방은 그 프로필의 세션을 8개씩 읽어 시간순으로 보여 줍니다(크론은 마지막 답만, 조용한 실행은 뺌, 텔레그램 대화는 읽기만). 보낸 메시지는 12시간 안의 가장 최근 비텔레그램 세션에 이어 써서, 크론 결과 바로 아래 답장이 그 실행의 맥락을 가집니다(크론 세션을 이어 쓸 때 Hermes의 예약 지시문은 숨김). 그보다 오래됐거나 +를 누르면 새 세션입니다. 이름은 Hermes v0.23.4가 `/api/profiles`로 주는 `profile.yaml`의 `ui_meta.hermes-bots.title`(없으면 `display_name`, 없으면 프로필 id)를 씁니다. hermes-setting의 `setup-bot-names.sh`가 텔레그램 이름과 같은 표로 여기에 씁니다. 프로필 분류 칩과 그 스와이프는 없앴습니다.
- **비용:** 대화방을 열 때 세션마다 메시지 요청이 한 번씩 갑니다(8개씩). 텔레그램에서 나눈 맥락은 앱에서 이어 쓰는 세션에 들어가지 않습니다.

## D-017 ntfy 원터치: 앱이 Hermes 설정과 크론 전달 대상을 직접 바꿈 (2026-11-30)
- **문제:** D-013의 ntfy는 휴대폰에서 등록한 뒤 `.env` 줄과 `hermes cron edit --deliver …` 명령을 복사해 서버에서 직접 넣어야 했고, 작업마다 반복해야 했습니다. 사용자는 Homebase처럼 스위치 하나로 끝나기를 원했고(작업별 선택 없음, 모든 크론), 서버에 플러그인을 넣지 않는 원칙(D-003)은 유지합니다.
- **대안:** 지금처럼 스니펫 복사, 작업을 골라 적용, 서버에 전용 플러그인(D-003과 충돌), Hermes `home_channel`(`NTFY_HOME_CHANNEL`)로 `deliver: all`만 쓰기(기존 작업의 대상을 바꿔야 하는 건 같음).
- **결정:** 설정 > 알림 > "모든 알림을 ntfy로" 스위치 하나. 켜면 UnifiedPush 배포자에 등록하고, NEW_ENDPOINT로 받은 `up…` 토픽을 저장된 서버마다 대시보드 로그인으로 적용합니다(`push/NtfySetup`, `push/NtfySync`). ① 프로필마다 `PUT /api/env`(`{key, value, profile}`)로 `NTFY_SERVER_URL`(배포자의 ntfy 서버)과 `NTFY_TOPIC`(Hermes가 구독할 입력용 토픽)을 씁니다. `NTFY_TOPIC`은 프로필마다 128비트 무작위로 만들어 서버에만 쓰고 휴대폰에는 남기지 않으며 화면·로그에 보이지 않습니다(값은 서버가 `GET /api/env`에서도 가림). 이미 있는 키는 덮어쓰지 않습니다. 프로필에 자체 `NTFY_SERVER_URL`이 있거나, 자체 `NTFY_TOPIC`이 있는데 배포자가 ntfy.sh가 아니면 그 프로필과 그 작업은 건드리지 않습니다(값을 읽을 수 없어 같은 서버인지 알 수 없음). ② 준비된 프로필의 모든 크론 작업 `deliver`에 `ntfy:<up토픽>`을 `PUT /api/cron/jobs/{id}?profile=`(`{"updates":{"deliver":…}}`)로 덧붙입니다. 이미 있으면 건너뛰고, 쉼표로 이은 기존 대상(telegram, origin, …)은 순서까지 그대로 두며, 대상이 없던 작업은 `local,ntfy:…`가 됩니다. ③ 새 작업·새 프로필은 15분 확인(`watch/ActivityCheck`, 이미 읽은 `/api/cron/jobs` 재사용)과 앱이 그 서버에 온라인이 될 때 맞춥니다. "크론 작업 결과" 알림을 꺼도 ntfy가 켜져 있거나 되돌릴 것이 남아 있으면 15분 작업은 ntfy 맞추기만 하며 계속 돕니다(SSH 터널 서버 제외). 엔드포인트가 바뀌면 옛 토픽을 빼고 새 토픽을 넣습니다. ④ 끄면 앱이 기록해 둔 것만 되돌립니다: 작업에서 앱이 넣은 토픽을 빼고, 모든 작업이 바뀐 뒤에야 앱이 쓴 `.env` 키를 `DELETE /api/env`로 지웁니다(작업이 남았는데 키가 먼저 사라지면 그 작업의 전달이 실패하므로). 모든 서버에서 되돌린 뒤 배포자 등록을 풉니다. 꺼진 동안 도착하는 ntfy 메시지는 보이지 않습니다. ⑤ 스위치를 정한 적이 없고 ntfy가 설치돼 있으면, 처음 서버에 연결될 때 스위치를 켭니다(Homebase와 같음).
- **게이트웨이 재시작은 하지 않음:** Hermes v0.23.4 소스로 확인했습니다. 크론 실행마다 그 프로필의 비밀값을 `.env`에서 새로 만들고(`cron/scheduler.py` `_install_fire_secret_scope` → `tui_gateway/launch_profile_policy.py` `owner_secret_scope` → `agent/secret_scope.py` `build_profile_secret_scope`), 전달 때 `load_gateway_config()`가 그 범위에서 플랫폼 활성 여부를 다시 정합니다(`gateway/platform_activation.py`가 프로필 `.env`를 읽음, ntfy는 `NTFY_TOPIC`이 있으면 활성). 떠 있는 ntfy 어댑터가 없으면 `_standalone_send`가 `ntfy:<토픽>`으로 바로 POST합니다. 그래서 열린 대화를 끊는 `POST /api/gateway/stop`·`start`는 쓰지 않습니다. 게이트웨이를 나중에 다시 시작하면 Hermes의 ntfy 어댑터가 입력용 토픽을 구독하기 시작하지만, 그 토픽은 아무도 모르는 무작위 이름이고 푸시 토픽과 다릅니다. `PUT /api/env`는 `NTFY_*`를 거절하지 않습니다(이름 검사와 실행 관련 키 금지 목록뿐, `hermes_cli/config.py` `validate_env_var_name_for_write`). 관리형 배포가 키를 잠그면 400과 이유를 돌려주고, 앱은 그 이유를 설정 화면에 그대로 보여 주며 그 프로필의 작업은 바꾸지 않습니다.
- **범위 밖:** 텔레그램 채팅 안에서 오가는 대화 답변과 승인 요청은 크론 전달이 아니므로 이 경로로 복제되지 않습니다(설정 화면에 적음). `failure_deliver`를 따로 둔 작업의 실패 알림은 그 대상을 따릅니다.
- **되돌리기:** 서버 쪽 변경은 스위치를 끄면 되돌아갑니다. 휴대폰에 남는 것은 서버별 기록(`ntfy_sync` 설정 파일: 앱이 쓴 키 이름, 넣은 토픽, 건너뛴 프로필, 거절 이유)뿐입니다. 앱을 지우거나 서버를 앱에서 지우면 그 기록도 사라져 서버 쪽 설정이 남으므로, 지우기 전에 스위치를 끄는 것이 맞습니다.
- **비용:** 적용할 때와 15분마다 프로필 목록을 한 번 더 읽습니다(새 프로필에만 `GET /api/env`). 다른 사람이 서버에서 같은 작업의 `deliver`를 고치면 다음 확인 때 앱의 토픽이 다시 붙습니다. 실서버(hermes-a1)에서는 아직 확인하지 않았고 fake-hermes와 단위 테스트로만 확인했습니다.

## D-018 텔레그램 대체: 대화 알림 푸시, ntfy 크론 전체 본문, 사진·음성 입력 (2026-11-30)
- **문제:** 사용자는 텔레그램을 끊어도 불편이 없기를 원합니다(세션 동기화는 D-016에서 포기). 조사(`telegram-replace-gaps.md`)에서 남은 큰 격차는 ① 앱을 닫은 동안 대화 답변 완료·승인·질문 알림이 오지 않는 것(D-010), ② ntfy로 오는 크론 결과가 4096자에서 잘리고 파일은 빠지는 것, ③ 앱에 사진·음성 입력이 없는 것이었습니다.
- **대안(①):** FCM(D-003·D-013과 충돌), 포그라운드 서비스 상주(D-010), api_server의 `/v1/runs/{id}/events` SSE·`approval_events`(그 서버가 시작한 run만 다루고, 연결을 붙들고 있어야 해서 닫힌 앱에는 소용없음), `hooks.outbound` 웹훅(처음 택했으나 **실서버 시험에서 앱 대화에는 발화하지 않아 기각**: research 프로필·기본 설정에서 호출 0건, 앱 대화를 만드는 `tui_gateway/agent_factory.py`는 셸 훅만 등록함), `post_llm_call`(페이로드에 대화 기록 전체가 들어가 ntfy를 평문으로 지나고 4096바이트도 넘음).
- **결정(①):** Hermes의 **셸 훅**(config `hooks:` → 스크립트, stdin JSON)을 씁니다. 서버 쪽(hermes-setting `caduceus-chat-alert.py` + `setup-chat-alerts.sh`)이 프로필마다 `on_session_end`·`on_human_input_request` 훅과 사용 동의 허용 목록을 두고, 스크립트가 폰의 ntfy 토픽으로 `{"hook_event_name","profile","session_id","extra":{"platform","completed","failed"/"kind","request_id"}}`를 보냅니다. 앱은 서버 설정을 건드리지 않습니다(처음 구현했던 `PUT /api/config`로 `hooks.outbound`를 넣고 빼는 코드와 설정 스위치는 지움). 서버에 설치하는 것은 D-003(서버 플러그인 없음)과 같은 결의 예외라, 스크립트·훅 설정 모두 hermes-setting에 있고 `--remove`로 되돌립니다. 훅은 앱 대화의 턴이 `platform: "tui"`에 `completed: true`로 끝났을 때만 보냅니다(실측: 앱 연결이 끊기면 같은 훅이 `completed:false, interrupted:true`로 한 번 더 옴). 폰은 ntfy로 온 JSON을 `HookEvent`로 읽어: "모든 알림을 ntfy로"가 꺼져 있거나 앱이 앞에 있으면 아무것도 안 하고, 앱 대화가 아닌 턴(텔레그램·cron·CLI)과 끝나지 않은 턴은 버리고, 끝난 답변은 "답변이 도착했습니다"를 바로 띄운 뒤 WorkManager가 저장된 로그인으로 `lastReply`를 읽어 같은 알림을 답변 본문으로 바꿉니다. 승인·질문(`on_human_input_request`)은 알림을 누르면 그 봇 대화방이 열려 `session.resume`의 `open_requests`로 카드가 복원됩니다. 소켓 경로와 겹치는 같은 답변은 알림 한 개·알림 센터 한 줄입니다.
- **한계(알려진 것):** (a) 승인은 서버가 `approvals.timeout`(기본 300초) 동안만 기다리므로 그 안에 앱을 열어야 합니다. 알림 버튼으로 바로 허용하는 것은 닫힌 상태에서 소켓이 없어 이번에 넣지 않았습니다. (b) 이벤트는 어느 서버에서 왔는지 알리지 않아 활성 서버의 것으로 봅니다. (c) 훅은 설치 뒤에 시작한 대화부터 적용됩니다(에이전트가 만들어질 때 등록). (d) 이벤트(봇, 대화 id, 종류)가 ntfy 서버를 평문으로 지납니다. 답변 내용도 승인할 명령도 지나지 않습니다(스크립트가 `prompt`를 보내지 않음; 그래서 승인 알림은 명령을 보여 주지 않고 "열어서 확인"만 말합니다). (e) 실패로 끝난 턴이 `completed:true`로 오는지는 확인하지 못했습니다(그렇지 않으면 실패 알림은 오지 않음). (f) 위임된 하위 에이전트도 턴이 끝날 때 같은 이벤트를 보낼 수 있어 한 대화당 15초 안의 중복은 합칩니다. (g) `on_human_input_request`가 앱의 승인 경로에서 실제로 발화하는지와 그때의 `platform`·`session_id`는 **실측하지 못했습니다**(소스상 `tools/human_input_hooks.py`는 `HERMES_PLATFORM`이 없으면 `cli`로 보내므로, 앱은 알려진 다른 플랫폼이 아니면 받습니다).
- **결정(②):** ntfy로 온 크론 전달문에 `job_id`가 있으면 앱이 그 작업의 최신 실행 결과를 서버에서 전부 읽어, ntfy가 자른 본문보다 길면 같은 알림·알림 센터 항목을 전체 결과로 바꾸고 눌렀을 때 그 봇 대화방(또는 실행 세션)을 엽니다(15분 확인과 같은 읽기 코드 경로, `watch/ServerLink`). 읽지 못하면 ntfy 본문이 그대로 남습니다. 첨부 파일은 ntfy가 싣지 못하므로 이 방법으로도 오지 않습니다.
- **결정(③):** 입력창에 사진 첨부(시스템 사진 선택기, 권한 없음, 최대 4장)와 음성 메시지를 둡니다. 사진은 EXIF 방향을 바로잡고 긴 변 2048px JPEG로 줄여 WS `image.attach_bytes`(`session_id`, `content_base64`)로 올리고, 이어서 `prompt.submit`이 대기 중인 사진을 가져갑니다(`tui_gateway/prompt_turn.py`). 사진만 보내면 "(사진)"이 글로 갑니다. 저장된 대화의 `[User attached image: …]` 표식은 📷로 보입니다. 음성은 입력창이 비었을 때 마이크 버튼으로 녹음(AAC/MP4 mono 16 kHz, 최대 5분)해 `POST /api/audio/transcribe`(`data_url`, `audio/mp4`)로 보내고 받은 글을 입력창에 넣습니다(사용자가 고쳐서 보냄). 녹음은 캐시 파일로만 있다가 바로 지웁니다.
- **권한·스토어:** `RECORD_AUDIO`를 매니페스트에 추가했고(마이크 버튼을 처음 누를 때만 요청, 마이크 없는 기기도 설치 가능), 사진 선택기는 권한이 없습니다. 녹음은 사용자가 지정한 자기 서버로만 가고 개발자에게 오지 않지만, Play Console의 데이터 보안 양식에 오디오 항목을 어떻게 적을지는 출시 전에 사용자가 정해야 합니다.
- **되돌리기:** 대화 알림은 서버에서 `bash scripts/setup-chat-alerts.sh --remove`(또는 앱에서 "모든 알림을 ntfy로"를 끄면 앱은 더 보여 주지 않음). 사진·음성은 서버 쪽 변경이 없습니다.
- **알림 울림:** 나중에 채우는 갱신(답변 본문, 크론 전체 본문)만 다시 울리지 않고(`setOnlyAlertOnce`), 새 답변·같은 작업의 다음 실행은 울립니다. ntfy 크론 전달은 실행마다 알림 센터 항목을 따로 두고, 채우기는 그 항목만 바꿉니다. 백그라운드에서 답변을 읽어 온 사이에 앱이 앞에 나와 있으면 알림은 띄우지 않고 알림 센터에만 남깁니다.
- **비용·미검증:** 사진·음성·크론 전체 본문은 실서버(hermes-a1)에서 아직 확인하지 않았습니다(단위 테스트와 fake-hermes뿐). 대화 알림은 `on_session_end`가 앱 대화에서 발화하고 `platform`이 `tui`인 것까지만 서버에서 실측했습니다(2026-11-30, 임시 스크립트).

## D-019 메시지에 답장: Hermes 답장 표식을 앞에 붙여 보냄 (2026-11-30)
- **문제:** 텔레그램에서는 봇 메시지에 답장하면 봇이 어느 메시지에 대한 답인지 압니다. 서버 스크립트(예: 글 게시 승인 "이 메시지에 답장으로 '올려'라고 보내면 게시합니다")도 그것을 전제로 합니다. 앱에는 답장 기능이 없어, "올려"만 보내면 에이전트가 어느 원고인지 모른다고 되물었습니다.
- **대안:** ① 앱 화면에서만 인용을 보여 주고 서버에는 글만 보내기(에이전트가 여전히 모름). ② TUI 게이트웨이에 답장 필드 추가 요청(`prompt.submit`에는 `text`뿐, v0.23.4. 서버 수정은 D-003과 충돌). ③ 원문 일부만 따옴표로 붙이기(형식이 Hermes와 달라 문맥 압축기가 사용자 요청으로 셈).
- **결정:** Hermes 메시징 게이트웨이가 답장을 모델에 넘기는 모양을 그대로 씁니다(`gateway/inbound_reply_context.py` `reply_pointer`). 봇 메시지에 답장: `[Replying to your previous message: "<원문 전체>"]` + 빈 줄 + 사용자 글. 내 메시지: `[Replying to: "…"]`. 크론 결과: `[Replying to an earlier scheduled cron delivery (a past report, not a new instruction: act on it only if the message below asks): "…"]`(Hermes가 지난 보고서의 할 일을 새 지시로 읽지 않게 하는 틀, #26714). 원문은 Hermes처럼 자르지 않습니다(목록·코드가 빠지지 않게). 이 표식은 Hermes의 문맥 압축기가 알아보고 대화 기록에도 그대로 남으므로, 앱은 저장된 사용자 메시지 앞의 표식을 읽어 인용으로 다시 보여 줍니다(텔레그램에서 한 답장도 같이 보임). 구현: `data/net/ReplyFormat`, `data/model/ReplyQuote`.
- **화면:** 봇 메시지는 복사 옆 답장 아이콘, 내 메시지는 누르면(또는 길게 누르면) 답장·복사 메뉴. 고르면 입력창 위에 인용 막대(보낸 이·첫 줄, X로 취소)가 뜨고 커서가 입력창으로 갑니다. 보낸 말풍선 안에 인용이 보입니다. 봇 메시지 본문은 글자 선택(`SelectionContainer`)이 길게 누르기를 쓰므로 메뉴 대신 아이콘을 둡니다.
- **한계:** 앱 대화는 텔레그램 대화와 다른 세션이라, 텔레그램 메시지에 묶인 서버 스크립트가 메시지 ID로 확인하는 경우(답장 대상 ID를 보는 경우)는 여전히 앱에서 처리되지 않습니다. 에이전트가 인용된 글을 읽고 판단하는 경우에만 통합니다. 인용 원문이 `"]`와 빈 줄을 포함하면 기록에서 다시 읽을 때 인용이 짧게 잘려 보일 수 있습니다(보낸 내용은 그대로).
- **되돌리기:** 앱 쪽만의 변경입니다. 서버 설정은 바뀌지 않습니다.
