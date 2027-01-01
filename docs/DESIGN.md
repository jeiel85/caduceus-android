# Caduceus 설계서

셀프호스트 Hermes Agent용 비공식 안드로이드 클라이언트의 설계서입니다.
작성일은 2026-11-28이고, 기준 서버는 Hermes Agent v0.23.4(Docker, hermes-a1)입니다.

> Caduceus는 Nous Research의 공식 앱이 아닙니다. 앱 이름과 아이콘에 Hermes 상표를 쓰지 않고, 설명에만 "for Hermes Agent"로 호환 대상을 밝힙니다.

---

## 1. 문제와 목표

### 1.1 해결할 문제
- Hermes Agent를 내 서버(Docker, VPS, 홈랩)에 올려 두면 폰에서 쓸 수 있는 길이 메신저 봇(Telegram 등)이나 웹 대시보드뿐입니다.
- 메신저 봇으로는 승인 요청, 크론 관리, 세션 이어보기, 상태 확인이 불편합니다. 웹 대시보드는 모바일 화면에 맞지 않습니다.
- 공식 모바일 앱(Hermes Mobile)은 대기자 명단 단계입니다. 셀프호스트 연결이 되는지도 공개 문서로 확인되지 않습니다(2026-11-28 기준).

### 1.2 목표
1. **내 서버에 바로 붙습니다.** 서버에 아무것도 설치하지 않고, Hermes가 이미 제공하는 대시보드 API(`hermes dashboard`)만 씁니다.
2. **폰에서 하는 일 세 가지를 잘합니다.** 대화(스트리밍), 승인(위험 명령 허용/거부), 자동화(크론 상태·즉시 실행·일시정지)입니다.
3. **안전하게 연결합니다.** Tailscale/HTTPS를 기본으로 권장하고, 대시보드를 밖에 열지 않아도 되도록 앱 안 SSH 터널을 둡니다. 비밀값은 기기 안에서만 암호화해 보관합니다.

### 1.3 성공 기준 (MVP)
- 새 서버를 처음 연결하는 데 1분 이내(주소·아이디·비밀번호 입력 → 홈 화면).
- 홈 화면에서 게이트웨이·메시징·크론 실패를 한눈에 봅니다.
- 승인 요청이 오면 앱에서 바로 허용/거부하고, 그 결과가 에이전트에 반영됩니다.
- 측정: 비공개 테스트 트랙 피드백과 GitHub 이슈. 앱은 사용 통계를 수집하지 않습니다.

---

## 2. 벤치마킹

조사 범위는 공식 앱, 커뮤니티 클라이언트, 그리고 Hermes 밖의 에이전트 원격 앱입니다. 근거는 각 저장소 README와 리뷰 글이며 설치는 하지 않았습니다.

### 2.1 Hermes 클라이언트

| 앱 | 플랫폼·소스 | 연결 방식 | 강점 | 약점 |
|---|---|---|---|---|
| Hermes Mobile (Nous 공식, 베타) | iOS·Android, 비공개 | Nous Cloud, 셀프호스트 Webapp(:9120) | 기능 범위가 가장 넓음(스킬 허브, 메모리 그래프, 칸반, SSH 터미널) | 대기자 명단, 셀프호스트 문서 없음, 지연·재접속 불만 |
| Hermes Mobile (F-Droid `com.m57.hermescontrol`) | Android, Apache-2.0, ★510 | 대시보드 REST + `/api/ws`, 비밀번호·토큰·mTLS·CF Access, JSch SSH 터널 | 대시보드 API를 거의 다 덮음 | 화면이 많아 복잡, HTTP에서 Secure 쿠키 버그 이력 |
| Hermex | iOS, MIT, ★1.9k | 대시보드 :9119, Tailscale Serve 권장 | 스티어·승인·세션 고정·Live Activities | iOS 전용, 푸시는 별도 플러그인 필요 |
| Hermes Fleet | iOS, MIT | `/fleet pair` 코드 짝맺기 | 재접속 후 스트리밍 이어받기, 무엇을 승인하는지 보여 주는 화면 | 푸시·오프라인 미구현 |
| Kyllene | KMP, MIT, ★350 | 대시보드 직결 | 알림에서 바로 승인, 암호화 오프라인 캐시, 앱 잠금 | 칸반 없음 |
| Ares | Flutter, MIT, ★573 | API 서버(:8642) SSE + 대시보드 | FCM·UnifiedPush | 서명 안 된 APK 이력 |
| Hermes-Relay | Kotlin, MIT, ★463 | 대시보드 + 별도 Relay 플러그인 | QR 짝맺기, TOFU 핀닝 | 서버에 플러그인 설치 필요 |
| Hermes Conduit | iOS, ★706 | HTTP Basic 프록시 문서화 | 대시보드 여러 개 결합 | iOS 전용 |

### 2.2 Hermes 밖의 참고 앱
- **Claude Code Remote Control / Happy Coder**: 작업 완료·결정 필요 시 푸시, 세션 딥링크, QR 짝맺기.
- **Termius**: SSH 키 관리, 생체 잠금, 포트포워딩 UX.
- **ChatGPT·Claude 앱**: 스트리밍 표시, 코드 블록 복사, 음성 입력.

### 2.3 시사점
- **연결이 가장 큰 진입 장벽입니다.** 401이 프록시에서 났는지 Hermes에서 났는지, WebSocket 업그레이드가 막혔는지를 사용자가 알 수 없습니다. 연결 단계를 보여 주고 원인별로 안내하면 차별점이 됩니다.
- **승인은 폰에서 가장 가치가 큰 기능입니다.** 에이전트가 승인 대기로 멈춰 있는 시간을 줄여 줍니다.
- **화면 수를 늘리기보다 자주 하는 일을 짧게 만듭니다.** 기능이 많은 앱일수록 "복잡하다"는 평이 따라옵니다.

### 2.4 다른 클라이언트 재조사 (2026-12-03)
각 앱의 README·스토어 페이지에 적힌 것만 옮겼습니다(직접 설치해 보지는 않았습니다).

| 앱 | 플랫폼 | 연결 | 우리에게 없는 것 |
|---|---|---|---|
| [Hermes Mobile](https://github.com/Hy4ri/hermes-mobile) (F-Droid, ★527) | Android | 대시보드 REST + WS, mTLS·CF Access·SSH 터널 | 알림에서 바로 답장, 앱 잠금, 크론 생성·편집, env 키 편집, 테마 7종, 런처 바로가기(새 대화·기록) |
| [Ares](https://github.com/rusty4444/ares) (★605) | Android·iOS·데스크톱 | API 서버(:8642) 또는 대시보드 `/api/ws` | 세션 고정·분기·내보내기, 채팅별 모델·생각 강도, 초안 보존, 넓은 화면 2단, 대시보드 자동 탐색 |
| [Kyllene](https://github.com/Giton22/kyllene) (★429) | Android·Wear OS | 대시보드 직결, SSO | 연결 진단 버튼, 메시지 편집·재생성, 채팅별 비용·컨텍스트, 암호화 오프라인 사본, 생체 잠금, 워치 |
| [Console](https://github.com/xP3ta/hermes-console) (★148) | Android | 대시보드, 서버 명령 한 줄 → QR | 여러 프로필 방(그룹 대화), SSH 터미널·SFTP |
| [Hermes Pocket](https://github.com/traveler3022/Hermes-Pocket) | Android | 폰 안에서 실행 또는 서버 | 체크포인트 되돌리기, 그룹 대화, HTML 위젯 표시 |
| [Hermex](https://github.com/uzairansaruzi/hermex) (★2.0k) | iOS | 대시보드, Tailscale Serve | 세션 고정·보관·내보내기, 메모리·SOUL 편집, 공유 확장, 오프라인 캐시, Live Activities |
| [HUI+](https://github.com/robbyczgw-cla/hermes-ui-plus) | Android·PWA | 자체 브리지 | 승인 카드의 위험도 표시, 폼·투표형 답변, 공유 시트 |
| ScarfGo, ERMIS, Onepilot, Hermes Wear Kit | iOS·Wear OS | SSH 또는 호스팅 | (채팅 중심이 아니거나 유료·호스팅형) |

**우리가 이미 가진 것**: 스트리밍·도구 표시, 승인·질문, 작업 중 보내기, 사진·파일 첨부, 음성 입력·읽어 주기, 슬래시 명령, 인용 답장, 프로필별 봇 대화, 서버 여러 개, 크론(실행·일시정지·이력), 칸반, 스킬·MCP 토글, 사용량, 로그, QR 설정, SSH 터널, ntfy(UnifiedPush) 알림, 알림에서 작업 답하기, 대화 바로가기.

**여러 앱에 있는데 우리에게 없는 것(흔한 순)**: 메모리 보기·편집, 크론 생성·편집, 오프라인 캐시, 넓은 화면 2단, 테마 여러 종. 구현 여부는 `docs/BACKLOG.md`의 제안 절에 적습니다. 채팅별 모델·생각 강도 고르기, 세션 고정·보관·내보내기(글로 공유), 앱 잠금, 다른 앱에서 공유받기, 연결 점검은 v0.17.0에서 넣었습니다(D-026~D-028).

---

## 3. 기능 목록

우선순위: **P0** = MVP(v0.1.0, 이번 배포), **P1** = 다음 마이너, **P2** = 이후 검토, **D** = 차별화 기능.

### 3.1 연결·계정
| 기능 | 우선순위 | 비고 |
|---|---|---|
| 대시보드 주소 + 아이디/비밀번호 로그인(네이티브 PKCE) | P0 | `/auth/native/*`, 브라우저 없이 처리 |
| 토큰 자동 갱신, 만료 시 저장된 비밀번호로 재로그인 | P0 | |
| 여러 서버 저장·전환 | P0 | |
| SSH 터널(비밀번호·개인 키, 호스트 키 TOFU 고정) | P0 | JSch + Bouncy Castle |
| 공용망 http 주소 경고 | P0 | Tailscale(100.64/10, *.ts.net)·사설망은 예외 |
| 연결 단계 표시(SSH → 접속 → 로그인 → 상태) | P0 | |
| 연결 진단(프록시 401 vs Hermes 401, Hermes가 아닌 서버, WS 업그레이드 차단, 버전 미달) | v0.2, D | §5.1 |
| 저장된 서버 연결 점검(설정의 서버 줄 버튼: 새로 연결해 서버에 닿기 → 로그인 → API 왕복 시간 → 대화 소켓을 단계별로 표시) | v0.17 (D-028) | 점검이 끝나면 쓰던 서버로 되돌아감 |
| 배포 세션 토큰 로그인(`HERMES_DASHBOARD_SESSION_TOKEN`) | v0.2 | D-011. HTTP Basic 대신 |
| 프록시 헤더(Cloudflare Access 서비스 토큰 등, 연결마다 암호화 저장) | v0.2 | D-011 |
| Keystore 키 분실 감지 → 다시 로그인 안내 | v0.2 | |
| QR·연결 코드·딥링크로 서버 추가(`caduceus-link.py`, 설정 페이지) | P0, D | §5.5 |
| mTLS·사설 CA | P2 | |
| OAuth 공급자(Nous 로그인) 브라우저 흐름 | P2 | Custom Tabs + 루프백 |

### 3.2 대화
| 기능 | 우선순위 | 비고 |
|---|---|---|
| 프로필(에이전트)별 새 대화 | P0 | `session.create {profile}` |
| 스트리밍 응답(`message.delta`), 생각 중 표시 | P0 | |
| 도구 실행 칩(`tool.start/complete`) | P0 | |
| 마크다운 렌더링(제목·목록·코드·인용·링크), 복사 | P0 | |
| 승인 패널(이번만/이 대화 동안/항상/거부) | P0, D | 서버→클라이언트 `approval` 요청. v1.0부터 입력창 자리에서 전문을 보여 주고, 겹친 승인은 줄을 세움(D-035) |
| 멈추기(`session.interrupt`) | P0 | |
| 기존 대화 이어하기(`session.resume`, 기록 표시) | P0 | 텔레그램·크론 세션 포함 |
| 끊김 감지 후 자동 재연결(지수 백오프 1→30초, 지금 다시 시도) | P0, v0.2 | 업그레이드 거절은 자동 재시도 안 함 |
| 봇이 일하는 중에도 보내기: 입력한 것이 있으면 멈춤 버튼 자리가 보내기가 됨. Hermes가 실행 중인 턴을 고치거나(redirect) 턴 뒤에 이어 실행(`display.busy_input_mode`). "session busy"(4009)로 거절하는 옛 Hermes에서는 앱이 들고 있다가 턴이 끝나면 보냄 | D-024 | 들고 있던 메시지는 대화방을 나가면 보내지 않음 |
| 대기 중인 메시지 표시("지금 답이 끝나면 처리됩니다"), 앱이 들고 있는 메시지 취소, 고쳐진 턴의 답을 내 메시지 아래에 | D-025 | 서버가 줄 세운 메시지는 취소 불가 |
| 스티어 전용 버튼(`session.steer`) | P2 | |
| 사진 첨부(시스템 선택기, 최대 4장, `image.attach_bytes`) | v0.8 (D-018) |
| 파일 첨부(첨부 버튼 → 사진/파일, 최대 4개·파일당 20 MB, `file.attach` → `@file:` 참조) | D-025 | |
| 봇이 보낸 사진·파일(`MEDIA:` 표식·마크다운 이미지 → 말풍선 아래; 서버 그림은 `/api/media`, 웹 그림은 눌러서) | D-025 | 그림이 아닌 파일은 이름만 |
| 슬래시 명령(`/` 입력 시 목록; `/new`·`/stop`은 앱, 나머지는 `slash.exec` → `command.dispatch`) | D-025 | |
| 음성 입력(마이크 버튼 → `/api/audio/transcribe` → 입력창) | v0.8 (D-018) |
| 읽어 주기(답 말풍선의 스피커, 휴대폰 음성 엔진) | D-025 | |
| 질문 응답(`clarify`: 1~5문항, 단일·다중 선택, 직접 입력, 건너뛰기) | v0.2 | §5.2 |
| sudo·비밀값 요청 | P2 | 정중히 거절(-32601) |
| 채팅별 모델·생각 강도(대화 메뉴 → 시트: `/api/model/options`의 공급자별 모델, `config.set model`·`reasoning`, 이 대화에만 적용, 비싼 모델은 Hermes가 확인을 요청) | v0.17 (D-028) | 모델 목록이 없는 서버는 안내만 |
| 대화 공유하기(대화 메뉴: 이전 부분을 포함한 글 전체를 공유 시트로, 누가 썼는지 표시) | v0.17 (D-028) | 10만 자에서 자름 |
| 다른 앱에서 공유받기(글·사진·파일 → 봇 고르기 → 그 봇 대화의 입력창에 넣음, 보내기는 사용자가) | v0.17 (D-027) | |
| 세션 분기, 서버의 JSON 내보내기 | P2 | |
| 표 렌더링(GFM 파이프 표, 가로 스크롤) | v0.2 | |
| 수식, 이미지 미리보기 | P2 | |

### 3.3 대화 목록
| 기능 | 우선순위 |
|---|---|
| 봇(프로필)별 목록: 텔레그램처럼 봇마다 한 줄(이름·최근 내용·시각·안 읽은 수), 최근 활동 순. 프로필 분류 칩은 없앰(D-016) | v0.6 |
| 봇 대화방: 그 봇의 크론 결과(답만)·텔레그램 대화·앱 대화·서버 알림을 시간순 한 타임라인으로, 위로 "이전 내용 더 보기". 보내면 12시간 안의 가장 최근 세션(텔레그램 제외)에 이어 씀. 위 오른쪽 +로 새 대화 | v0.6 |
| "대화마다 따로 보기"로 예전 세션 목록(출처 아이콘·이름 바꾸기·삭제), 검색(`/api/sessions/search`)은 세션 단위 | P0 |
| 대화 행 밀어서 삭제는 탭 스와이프와 겹쳐 뺐고, 삭제는 길게 누르기 메뉴 | v0.5 |
| 당겨서 새로고침 | P0 |
| 무한 스크롤(`offset`, 50개씩), 고정 표시, 최근 활동 시각 | v0.2 |
| 고정·보관 변경("대화마다 따로 보기"의 메뉴: 고정·고정 해제, 보관·목록으로 되돌리기, "보관한 대화" 보기; `PATCH /api/sessions/{id}`의 `pinned`·`archived`, 목록의 `archived=only`) | v0.17 (D-028) |
| 암호화 오프라인 캐시(마지막 목록·대화 읽기 전용) | P2 |

### 3.4 홈(상태)
| 기능 | 우선순위 |
|---|---|
| 서버 이름·Hermes 버전·게이트웨이 상태 | P0 |
| 메시징 플랫폼별 상태 점(연결/주의/꺼짐) | P0 |
| 크론 요약(활성·일시정지·실패 수) | P0 |
| 프로필 카드(모델·스킬 수·설명)와 새 대화 버튼 | P0 |
| "오늘" 인박스: 승인 대기·크론 실패·칸반 블록을 한 피드로 | P1, D |
| "나를 기다리는 작업 n개" 카드(누르면 작업 탭의 첫 묶음) | v0.12 |
| 시스템 지표(`/api/system/stats`), 업데이트 확인(`/api/hermes/update/check`) | P1 |
| 게이트웨이 재시작·백업 다운로드(확인 대화상자 필수) | P2 |

### 3.5 자동화(크론)
| 기능 | 우선순위 |
|---|---|
| 작업 목록(일정, 프로필, 최근 상태, 다음 실행, 최근 오류) | P0 |
| 지금 실행·일시정지·재개 | P0 |
| 실행 이력(`/api/cron/jobs/{id}/runs`, `profile` 힌트)과 그 세션 열기. 출력 문서 행(`cron_output:`)은 열지 않고 "보낸 내용 없음"(조용한 실행) 또는 "출력만 남김"과 본문을 표시 | P1 |
| 생성·수정·삭제, 블루프린트로 만들기 | P2 |

### 3.6 관리 탭 (웹 대시보드 대조, 2026-11-28)
웹 대시보드(v0.23.4)의 19개 페이지를 하나씩 대조했습니다. 폰에서 쓸 가치가 있는 것은 관리 탭에 넣고, 비밀값을 편집하거나 화면이 넓어야 하는 것은 웹에 남겼습니다.

| 대시보드 페이지 | 앱 | 우선순위 | 비고 |
|---|---|---|---|
| Chat / Sessions | 대화·대화 목록(검색·필터·이름 바꾸기·삭제) | P0 | |
| Cron | 자동화(지금 실행·일시정지·재개·상세·실행 이력) | P0 | 생성·수정은 P2 |
| Analytics | 사용량·비용(1/7/30일, 모델별, 일별 그래프) | P0 | `/api/analytics/usage` |
| System | 시스템(CPU·메모리·디스크·가동 시간·업데이트 확인·게이트웨이 재시작) | P0 | 재시작은 확인 대화상자 |
| Channels / Pairing | 메시징·페어링(플랫폼 상태·오류, 대기 요청 승인, 연결 해제) | P0, D | 홈 배너·탭 배지 |
| Skills | 스킬(프로필별 켜기·끄기, 검색) | P0 | 잠긴 스킬은 비활성 |
| MCP | MCP 서버 켜기·끄기 | P0 | 추가·삭제는 웹 |
| Logs | 로그(에이전트·오류·게이트웨이, 수준 필터, 색상 구분) | P0 | |
| Profiles | 홈의 에이전트 카드(모델·스킬 수·설명) | P0 | SOUL·모델 변경은 P2 |
| Kanban(플러그인) | 작업 탭 | v0.12 | §3.9. 보드 만들기·오케스트레이션 설정·모델 지정·작업 폴더·첨부 올리기는 웹 |
| Config / Env / Models / OAuth | — | 웹 전용 | API 키·비밀값을 폰에서 편집하지 않음 |
| Files / Plugins / Webhooks / Profile builder / Docs | — | 웹 전용 | 넓은 화면·파일 작업 |

### 3.7 알림 (D)
| 기능 | 우선순위 | 비고 |
|---|---|---|
| 앱이 백그라운드에 있을 때 승인·질문 알림 | v0.2 | 포그라운드 서비스 없이(D-010). 프로세스가 살아 있는 동안만 |
| 알림에서 바로 이번만 허용/거부 | v0.2, D | |
| 백그라운드에서 끝난 답변 알림(누르면 그 대화) | v0.3 | 소켓이 살아 있는 동안(D-010과 같음) |
| 크론 작업 결과 알림 | v0.3 | 15분마다 `/api/cron/jobs`의 `last_run_at` 비교(WorkManager, D-013). SSH 터널 서버 제외. 설정에서 끔 |
| 알림에 실행 결과 담기 | v0.4.2, v0.5 | 그 실행의 최신 행(`/runs?limit=1&profile=`)이 세션이면 마지막 답변, 출력 문서(`cron_output:`, 스크립트 전용·모니터)면 그 미리보기의 본문. 알림은 작업 이름(굵게) 다음 결과, 성공한 실행의 상태 줄은 결과가 없을 때만(v0.13, D-021. 전에는 접힌 알림에 결과의 줄을 ` · `로 이어 한 줄) |
| 조용한 실행은 알리지 않음 | v0.5 | Hermes가 아무것도 보내지 않은 실행(답이 `[SILENT]`, 모니터 출력 변화 없음, 스크립트 출력 없음)은 `last_status`가 `ok`일 때 알리지 않음. 2시간마다 도는 "GitHub CI 감시"가 매번 "완료"만 알리던 원인 |
| ntfy(UnifiedPush)로 크론 결과 즉시 받기 | v0.3 | Hermes 내장 ntfy 플랫폼이 보내고 ntfy 앱이 전달(D-013). 15분 확인과 같은 실행은 한 번만 알림 |
| ntfy 원터치 설정("모든 알림을 ntfy로") | v0.7 | 스위치 하나로 등록 → 서버마다 `PUT /api/env`(프로필별 `NTFY_SERVER_URL`·무작위 `NTFY_TOPIC`) → 모든 크론 `deliver`에 `ntfy:<up토픽>` 덧붙이기(`PUT /api/cron/jobs/{id}`). 새 작업은 15분 확인·연결 때 맞춤, 끄면 앱이 넣은 것만 되돌림. 자체 ntfy 설정이 있는 프로필은 건드리지 않고, 서버가 거절하면 이유를 화면에 표시. 게이트웨이 재시작 없음(크론 실행마다 `.env`를 다시 읽음). 처음 연결 때 ntfy가 설치돼 있으면 켜짐(D-017) |
| Hermes를 거치지 않는 서버 알림(메일 분류·저장소 감시 등) | v0.6 | 설정의 "서버 알림 로그" 폴더(`alerts-YYYY-MM-DD.log`, 머리줄 `[프로필]`)를 15분 확인 때 `/api/fs/list`·`read-text`로 읽음. ntfy로 `caduceus.alert` JSON이 오면 즉시, 두 경로 중복은 한 번만(D-015) |
| 알림을 봇 이름으로 | v0.6 | `profile.yaml`의 `bot_title`/`display_name`(D-016). 누르면 그 봇 대화방 |
| 텔레그램처럼 봇이 보낸 대화 알림 | v0.13 | 봇 사진(없으면 첫 글자)·봇 이름이 제목, 크론은 작업 이름 굵게 + 결과. Android 11+ 대화 구역(봇별 장기 바로가기). 사진은 이 휴대폰에 캐시(D-021) |
| 앱을 닫은 동안 대화 알림(답변 끝남·승인·질문) | v0.8 | 서버 셸 훅(`on_session_end`, `on_human_input_request`)이 ntfy 토픽으로 이벤트(본문 없음)를 보냄. 훅은 hermes-setting `scripts/setup-chat-alerts.sh`가 서버에 설치하고, 앱은 "모든 알림을 ntfy로"가 켜져 있으면 받아 알림으로 보여 줌(D-018). `hooks.outbound`는 앱 대화에서 발화하지 않아 쓰지 않음 |
| ntfy 크론 결과를 전체 본문으로 | v0.8 | ntfy가 자른 본문을 앱이 서버에서 읽어 같은 알림에 채움(D-018) |
| 작업(칸반) 알림: 봇이 질문함·작업이 멈춤·봇이 끝냄. 담당 봇이 보낸 메시지로, 누르면 그 카드. 질문은 머리 위 알림에 "답하기"(댓글 + 재개). 내 할 일은 끝나도 알리지 않음 | v0.14 | D-022. 15분 확인이 보드를 지난번과 비교(첫 확인은 기록만). "모든 알림을 ntfy로" + 서버 훅(`kanban_task_completed`·`kanban_task_blocked`, hermes-setting `setup-chat-alerts.sh`)이면 즉시. 같은 소식은 `RecentAlerts`로 한 번. 설정 > 알림 > "작업 알림"(기본 켜짐) |
| FCM 푸시 | 보류 | 서버에 Firebase 키·중계가 필요(D-003, D-013) |

### 3.8 앱 공통
| 기능 | 우선순위 |
|---|---|
| 다크/라이트/시스템 테마, 빛의 색(§6) | P0, v1.0 (D-034) |
| 한국어·영어 | P0 |
| 한 손 이동: 본문을 좌우로 밀어 탭 이동(v0.6부터 대화 탭에도 분류가 없어 탭만 이동) | v0.5 |
| 텔레그램식 탭 스와이프: 네 탭이 `HorizontalPager` 페이지라 끄는 동안 옆 탭이 이미 그려진 채 손가락을 따라옴(양옆 한 장씩 미리 구성). 놓으면 빠르게 튕긴 쪽으로 넘어가고, 느리게 놓으면 화면을 더 차지한 탭으로 돌아감. 아래 빛줄의 구슬은 스크롤 위치를 따라 아이콘 사이를 미끄러지고, 제목·선택 아이콘은 손가락 아래에서는 반을 넘긴 탭, 놓은 뒤·탭을 누른 뒤에는 도착할 탭을 보임. 가로로 스크롤되는 자식은 제 드래그를 먼저 쓰고 남은 만큼만 페이지가 움직임. 탭을 누르면 그 탭까지 미끄러져 이동(스와이프로 넘어갈 때만 진동). 마지막 탭은 대화방 등에서 돌아와도·화면 회전에도 유지 (`ui/TabPager.kt`, `AppRoot.MainScaffold`) | v0.6.1 |
| GitHub 빌드 앱 내 자동 업데이트(`update.json`, SHA-256·서명 확인, 12시간마다 확인, 안 쓸 때 자동 설치) | v0.2.1 (D-012) |
| 앱 잠금(설정 → 보안): 앱을 열 때와 1분 넘게 떠났다 돌아올 때 지문·얼굴 또는 화면 잠금 확인. 잠긴 동안 앱 화면은 구성에서 빠지고, Android 13 이상은 최근 앱 미리보기도 가림 | v0.17 (D-026) |
| 화면 캡처 차단 옵션 | P1 |
| 홈 화면 위젯(크론 실패·승인 대기) | P2 |
| 태블릿 2단 레이아웃 | P2 |

### 3.9 작업(칸반) (D-020)
헤르메스 칸반은 카드마다 담당 봇(프로필)을 정해 두면 게이트웨이 안의 디스패처가 60초마다 준비된 카드를 집어 그 봇을 실행하는 작업판입니다(대시보드 플러그인 `kanban`). 2026-12-01 hermes-a1에서 카드 3장을 돌려 흐름을 확인했습니다(시작까지 35~55초, 실행 20초 안팎, 질문 → 댓글 답 → 재개).

| 기능 | 우선순위 | 비고 |
|---|---|---|
| 작업 탭: 서버의 여덟 열을 휴대폰용 네 묶음으로(나를 기다림 / 진행 중 / 대기 / 끝남). 묶음 안은 소제목(봇이 물어봄·멈춤·내 할 일 / 작업 중·검토 중 / 1분 안에 시작·앞 작업을 기다림·보류·아이디어 / 끝난 작업)으로 나누고 서버의 순서를 따름 | v0.12 | `ui/kanban/KanbanRules` |
| 보드 보기: 한 화면에 한 열, 다음 열이 옆에 보임, 위의 열 칩으로 바로 이동. 전환 아이콘은 상단 바(알림 종 왼쪽)에 두어 칩 줄이 화면 폭을 다 씀(칩이 아이콘에 잘리던 문제, v0.16.1). 칩 줄은 카드와 같은 16dp 선에서 시작하고 선택된 칩을 따라 움직임 | v0.12 | 작업 탭 페이지 안의 가로 페이저(자식이 드래그를 먼저 씀) |
| 작업 탭 안의 좌우 밀기: 목록도 네 묶음이 가로 페이저라 밀면 옆 묶음으로 넘어가고 위 칩이 따라감(보드의 열과 같은 방식). 한 번의 드래그는 묶음·열이나 메인 탭 중 하나만 움직임: 안쪽이 움직인 드래그는 끝 묶음에 닿아도 옆 탭으로 넘어가지 않고, 첫·끝 묶음에서 시작한 드래그만 옆 탭으로 감. 칩 줄 위의 가로 드래그는 탭을 넘기지 않음 | D-024 | `ui/TabPager.kt` `InnerSwipeGuard`·`KeepSidewaysDrag` |
| 카드: 담당 봇 아바타, 제목, 작업 중 경과 분, 질문·멈춘 이유·결과 미리보기, 하위 진행률·댓글 수·실패 횟수·확인 필요 칩. 사람을 기다리는 줄은 주황, 실패한 줄은 빨강 바탕 | v0.12 | 카드 스와이프는 탭 스와이프와 겹쳐 두지 않음(v0.5와 같은 이유) |
| 카드 상세: 상태·담당 봇·경과, 결과(끝남·검토 중일 때만, 마크다운·선택 가능), 요청 내용(길면 접기), 앞 작업·하위 작업, 기록 타임라인(만듦·시작·봇이 물어봄·댓글·재개·끝남·실패 등. 워커 내부 이벤트는 뺌) | v0.12 | 결과는 `result`, 없으면 마지막 실행 요약 |
| 막힌 카드: 입력창이 "봇에게 답하기"가 되고 "보내고 재개"가 댓글과 재개(Ready)를 한 번에 | v0.12, D | |
| 댓글(실행 중인 봇에게도 전달됨), 시작하기(보류·아이디어), 보류하기, 완료(결과 한 줄 입력. 내 할 일은 "직접 완료"가 채워져 있음), 담당 바꾸기(실행 중 제외), 보관, 삭제(확인) | v0.12 | 이동은 서버 `/workflow`가 허용하는 것만 |
| 새 작업: 제목 + 맡길 봇("나만" 포함) + 언제(바로 시작/보류), 설명은 펼쳐서. 버튼이 결과를 말함("에스라에게 맡기기", "보류로 추가", "할 일에 추가") | v0.12 | "아이디어"(Triage)는 기본 설정에서 자동으로 쪼개져 실행되므로 넣지 않음 |
| 실시간: 작업 탭이나 카드 상세가 보이는 동안 `/api/plugins/kanban/events` 소켓의 변화로 다시 읽음(끊기면 2→30초 백오프, 소켓을 못 열면 20초마다 읽기) | v0.12 | |
| 탭 배지·홈 카드: 나를 기다리는 카드 수 | v0.12 | |
| 빈 묶음·빈 보드·오류 안내는 화면 가운데에 표시 | v0.16.1 | 당겨서 새로고침은 그대로 |
| 칸반 알림(끝남·질문·멈춤), 알림에서 답하기 | v0.14 | §3.7, D-022. Hermes의 홈 채널 구독(`home-subscribe`)은 쓰지 않음: 카드마다 구독해야 하고 사람이 읽는 글만 보냄 |
| 봇 대화방에서 그 봇의 작업 보기·맡기기, 하위 작업 만들기·쪼개기, 실행 멈추기, 보드 고르기 | 이후 | |

---

## 4. 아키텍처

### 4.1 패턴 선택: MVVM (단일 모듈)
- **MVC를 먼저 검토했습니다.** 안드로이드에서는 Activity가 컨트롤러와 뷰를 겸하게 되어 책임이 섞이고, Compose와도 맞지 않아 쓰지 않습니다.
- **MVVM을 고른 이유**
  - Jetpack Compose는 상태(StateFlow)를 구독해 화면을 그리는 구조라 ViewModel과 자연스럽게 맞습니다.
  - 화면 회전·프로세스 재생성에도 ViewModel이 연결과 대화 상태를 유지합니다.
  - 데이터 계층(`data/`)이 안드로이드 UI에 의존하지 않아, 인증·프로토콜·파서를 단위 테스트할 수 있습니다.
- **Clean Architecture(도메인 계층·UseCase 분리)는 지금 규모에서 과합니다.** 화면이 다섯 개이고 각 기능이 API 호출 한두 개라, UseCase 계층은 전달만 하는 코드가 됩니다. 기능이 늘어 한 ViewModel이 여러 API를 조합하기 시작하면 그때 도입합니다.
- **DI 프레임워크(Hilt 등)를 쓰지 않습니다.** 의존 객체가 4개(OkHttp, 저장소, 연결, 설정)라 `AppContainer` 한 곳에서 직접 만듭니다.

### 4.2 모듈(패키지)별 책임

```
com.jeiel85.caduceus
├── CaduceusApp, AppContainer     앱 시작, 의존 객체 생성, BC 보안 공급자 등록
├── MainActivity                  스플래시, 엣지투엣지, 테마 적용
├── data/                         ── 안드로이드 UI에 의존하지 않는 계층 ──
│   ├── model/Models.kt           서버 설정·토큰·상태·세션·크론·메시지 등 값 객체
│   ├── model/Kanban.kt           칸반 카드·상세·이벤트·이동 표(KanbanWorkflow)
│   ├── net/HermesAuth.kt         네이티브 PKCE 로그인·토큰 갱신
│   ├── net/HermesApi.kt          대시보드 REST 호출(상태·프로필·세션·크론·WS 티켓)
│   ├── net/KanbanApi.kt          칸반 플러그인 REST(보드·카드·댓글·이동)와 서버 규칙을 감싼 동작(만들기·답하기·완료), 응답 해석
│   ├── net/HermesSocket.kt       /api/ws JSON-RPC 2.0: 요청/응답, 이벤트, 서버 요청, 업그레이드 거절 구분
│   ├── net/ProxyHeaders.kt       프록시 헤더 파싱·주입, 프록시 응답 판별, 버전 비교
│   ├── ssh/SshTunnel.kt          SSH 로컬 포트포워딩, 호스트 키 TOFU
│   ├── store/SecretBox.kt        Android Keystore AES-GCM 암호화
│   ├── store/ServerStore.kt      서버 목록(JSON)과 암호화된 비밀값 보관
│   ├── store/BotNames.kt         서버별 봇 이름(백그라운드 알림용, 이 휴대폰에만)
│   ├── store/BotAvatars.kt       서버별 봇 사진 192px PNG(백그라운드 알림용, 이 휴대폰에만, D-021)
│   ├── Connection.kt             활성 서버와의 링크: 터널 → 로그인 → API/소켓 수명 관리
│   └── ConnectionCheck.kt        연결 점검의 단계 규칙(끝난 연결 상태 → 서버에 닿기·로그인·API·대화 소켓)
├── ui/                           ── 화면과 상태 ──
│   ├── AppViewModels.kt          MainViewModel(서버·연결·테마), DashboardViewModel(홈·목록·크론)
│   ├── AppRoot.kt                라우팅(메인 탭 / 대화 / 연결), 화면 전환
│   ├── MainTabs.kt               다섯 탭과 아래 빛줄(TabLine), 연결이 없을 때의 안내(Offline)
│   ├── staff/                    빛의 지팡이(§6.1~6.2): Mood(무엇을 연기할지), StaffPose(자세 숫자·움직임 StaffStage), StaffRenderer·StaffView(GL), Staff·StaffLine(화면용 컴포저블: 전체·작은 표식·세로 빛줄·승인 매듭)
│   ├── kit/Kit.kt                모든 화면이 같이 쓰는 부품: 제목 줄, 버튼, 구슬과 빛줄 줄(OnRail), 고르기, 입력칸, 스위치, 안내
│   ├── TabPager.kt               메인 탭 페이저(손가락을 따라오는 탭 스와이프), 하단 바 표시 위치 규칙
│   ├── connect/ConnectScreen     서버 추가·편집, SSH 설정
│   ├── home/                     HomeScreen(지팡이·나를 기다리는 것), SessionsScreen(봇 줄·세션 줄), CronScreen(자동화), BotAvatar
│   ├── chat/ChatViewModel        한 대화의 소켓 이벤트 → 화면 상태, 재연결 백오프, 승인·질문 응답
│   ├── chat/ChatExtras           슬래시 명령 인식·목록, 파일 참조, 답 속 매체 표식 분리(UI 의존 없음, D-025)
│   ├── chat/ChatMedia            파일 읽기, 봇이 보낸 그림 표시, 읽어 주기(TextToSpeech)
│   ├── chat/ModelSheet           모델·생각 강도 시트와 규칙(ModelPick), 대화를 글로 만들기(ChatExport) (D-028)
│   ├── chat/ShareIntake          다른 앱이 공유한 것 해석(SharedContent), 보낼 봇 고르기 (D-027)
│   ├── lock/AppLock              앱 잠금 상태 규칙(시작·1분 부재), 잠금 화면, 설정 스위치 (D-026)
│   ├── chat/BotThread            봇 목록·봇 대화방 규칙(주 대화·크론 바로 아래 답장, 크론은 답만, 서버 알림 로그와 휴대폰 알림 합치기), ThreadViewModel(이전 세션 페이지·알림 로그 읽기)
│   ├── notify/InputNotifier      백그라운드 승인·질문 알림, 알림 버튼 수신기
│   ├── notify/TaskReply          작업 질문 알림의 "답하기"(RemoteInput → 수신기 → TaskReplyWorker가 저장된 로그인으로 댓글 + 재개)
│   ├── notify/ActivityNotifier   끝난 답변·크론 결과·ntfy 메시지 알림(봇이 보낸 MessagingStyle·봇별 대화 바로가기, D-021), 누르면 열 대화(OpenChat)
│   ├── notify/NotificationAsk    알림 권한 요청·상태·시스템 설정 열기
│   ├── notify/AlertHistory       알림 센터 목록(30일·200개, 이 휴대폰에만), 목록 규칙(AlertHistoryLog)
│   ├── notify/NotificationCenterScreen 알림 센터 화면, 메인 화면의 종 아이콘(새 알림 수)
│   ├── chat/ChatScreen           대화 화면의 틀(목록 따라가기, 인용 이동, 승인·질문이 입력창 자리를 차지)
│   ├── chat/ChatRows, WritingLight, Markdown  말풍선·답·도구 줄, 쓰는 중의 빛, 마크다운 파서·렌더러
│   ├── chat/Composer             입력창(사진·파일·음성·슬래시·인용)
│   ├── chat/Gate                 승인·질문 패널과 규칙(GateRules, D-035). 겹친 승인의 줄은 ChatViewModel의 ApprovalLine
│   ├── kanban/                   작업 탭: KanbanRules(네 묶음·타임라인 규칙), KanbanViewModel(보드·상세·이벤트 소켓·동작), KanbanScreen(목록·보드 보기·새 작업 시트), TaskDetailScreen
│   ├── settings/SettingsScreen   서버 관리, 테마, 알림(크론·서버 알림 로그·ntfy 스위치와 서버별 적용 상태), 정보
│   ├── components/               누름 반동·햅틱·스켈레톤·밀어서 삭제, 시각·출처·상태를 말로 바꾸기
│   └── theme/                    빛의 색(Lume)·글꼴·모양
├── watch/                        CronWatch(실행 비교 규칙), AlertLog(서버 알림 로그 해석·비교), ActivityCheck(저장된 서버 한 바퀴 확인: 크론·서버 알림 로그·칸반), ActivityWorker(15분 WorkManager·설정), KanbanWatch(보드 비교·알릴 카드·중복 키)
├── push/                         UnifiedPush(라이브러리 없는 등록·확인 응답), PushState, PushReceiver(토큰 확인), PushMessage(Hermes 크론 전달문 해석), RecentAlerts(중복 알림 막기), HookEvent·HookAlerts(서버 셸 훅 이벤트 해석·알림, D-018), PushDetailWorker(알림을 전체 답변·결과로 채움), NtfySetup(한 서버에 ntfy 적용·되돌리기 규칙, `deliver` 편집, 앱이 바꾼 것의 기록 NtfyRecord), NtfySync(스위치·서버별 기록·오류, 저장된 서버 전체 맞추기, NtfySyncWorker 일회성 WorkManager)
└── update/                       채널별 구현. play: StoreUpdates(Play In-App Updates로 묻기·등록정보 열기, D-014), UpdateWorker(12시간 확인·알림), UpdateSection(설정·배너). github: UpdateModel(update.json·상태·정책), GithubUpdates(확인·다운로드·검증·설치), UpdateWorker(12시간 확인·알림·설치 결과), UpdateSection(설정·배너)
```

- **흐름:** 화면 → ViewModel → `Connection`/`HermesApi`/`HermesSocket` → 서버. 반대 방향은 StateFlow 구독뿐입니다.
- **입력 처리와 흐름 제어 분리:** 화면은 입력을 콜백으로 넘기기만 하고, 언제 무엇을 호출할지는 ViewModel이 정합니다.
- **데이터 접근과 업무 처리 분리:** JSON 파싱과 HTTP는 `data/net`에만 있고, ViewModel은 값 객체만 다룹니다.

### 4.3 테스트 전략
| 대상 | 방법 |
|---|---|
| 네이티브 로그인 계약(쿠키·PKCE·코드 교환·만료) | MockWebServer로 v0.23.4 응답 재현 (`AuthFlowTest`) |
| 마크다운 파서, 주소 정규화, 사설망 판정, 저장 형식 왕복, JSON-RPC 분배 | Robolectric 단위 테스트 (`CoreLogicTest`) |
| 토큰 로그인, 프록시 헤더·진단, 키 분실, 세션 페이지, 백오프, clarify, 표 | MockWebServer + Robolectric (`RefinementTest`) |
| ntfy 원터치(적용·되돌리기, 자체 설정 보존, 거절·중단 처리, 15분 확인의 새 작업) | MockWebServer로 `/api/env`·`PUT /api/cron/jobs` 재현 (`NtfySetupTest`) |
| 칸반(실서버 응답 해석, 결과 대체, 타임라인, 네 묶음, 이동 표, 만들기·완료·답하기 순서, 거절 이유) | hermes-a1에서 저장한 응답(`src/test/resources/kanban`) + MockWebServer (`KanbanTest`) |
| 작업 알림(알릴 변화, 첫 확인, 두 번째 질문, 내 할 일, 중복 키, 15분 확인, 칸반 없는 서버, ntfy 훅 이벤트, 모르는 훅 무시, 알림·답하기 버튼·알림 센터) | Robolectric + MockWebServer (`KanbanAlertsTest`). 에뮬레이터에서 15분 확인·답하기·알림에서 카드 열기 확인(2026-12-01) |
| GitHub 채널 버전 비교 | 채널 전용 단위 테스트 |
| 승인 패널(전문이 보임·긴 명령·서버가 준 선택지만·"항상" 두 단계·0.45초 막기·한 번만 답·끊긴 동안 꺼짐), 겹친 승인의 줄 | Compose 시험 (`chat/ApprovalGateTest`, `chat/ApprovalLineTest`) |
| 지팡이(상태 → 자세, 쉬면 멈춤, 움직임 줄이기, 느린 GPU에서 물러나기, 그래픽 드라이버가 앱을 죽일 때 그림으로 대신하기) | 단위 시험 (`staff/StaffMotionTest`, `staff/StaffPaceTest`). 셰이더는 `tools/staff/preview.py`로 눈으로 확인 |
| 모든 화면이 360dp 폭·글꼴 200%에서 그려짐, 글자 대비 | `screens/ScreensTest`(`-Pshots=`를 주면 그림으로 저장), `theme/ContrastTest` |
| 탭 스와이프(빠른 짧은 튕김·느린 드래그·가로 스크롤 자식), 하단 바 표시 위치 | Robolectric + Compose 터치 입력 (`TabPagerGestureTest`, `TabPagerTest`). 에뮬레이터 `input swipe`는 앱이 이벤트를 읽는 시점으로 시각이 찍혀 놓는 속도가 0으로 잡히므로 튕김 판정은 이 테스트로 확인 |
| 화면·흐름 전체 | `tools/fake-hermes`(가짜 대시보드 + SSH 서버) + 에뮬레이터 |
| 실서버 프로토콜 | hermes-a1에서 프로브 스크립트로 로그인·REST·WS·스트리밍 확인(2026-11-27) |

---

## 5. 서버 연동 상세 (Hermes v0.23.4에서 확인)

### 5.1 로그인 (RFC 8252 네이티브 앱 흐름)
1. `GET /api/auth/providers` → 비밀번호 공급자(`basic`)가 있는지 확인합니다. 빈 목록이면 인증 없는 대시보드(루프백·`--insecure`)로 봅니다.
2. `GET /auth/native/authorize?provider=basic&code_challenge=<S256>&code_challenge_method=S256&redirect_uri=http://127.0.0.1:53682/callback&state=<랜덤>`
   → 302 `/login`, PKCE 쿠키 설정.
3. `POST /auth/password-login {provider, username, password}` (위 쿠키 포함)
   → `{"ok":true,"next":"http://127.0.0.1:53682/callback?code=…&state=…"}`.
   루프백 주소에서 실제로 대기하지 않고 `next`에서 코드만 꺼냅니다. `state`가 다르면 중단합니다.
4. `POST /auth/native/token {code, code_verifier}` → `{access_token, refresh_token, expires_at, provider}`.
5. 이후 모든 REST 호출에 `Authorization: Bearer <access_token>`을 붙입니다. 만료 60초 전이나 401을 받으면 `POST /auth/native/refresh`로 갱신하고, 그것도 실패하면 저장된 비밀번호로 1~4를 다시 합니다.

- **세션 토큰 방식(v0.2):** 대시보드가 `session-token` 공급자(`HERMES_DASHBOARD_SESSION_TOKEN`)를 쓰면 1~4 없이 그 토큰을 `Authorization: Bearer`로, WS는 `/api/ws?token=`으로 보냅니다. 공급자 목록이 `session-token`뿐인데 비밀번호 방식을 고르면 토큰 방식을 쓰라고 안내합니다.
- **연결 전 확인(v0.2):** 로그인 전에 공개 경로 `GET /api/status`로 버전을 읽어 v0.23 미만이면 멈춥니다. 응답이 JSON이 아니거나, `WWW-Authenticate`가 Bearer가 아니거나, 다른 호스트로 리디렉션되면 Hermes가 아닌 프록시가 답한 것으로 보고(401~407이면 `proxy_auth`, 그 밖은 `not_hermes`) 원인을 따로 알립니다. `/api/status`는 공개라 연결 성공 전에 `GET /api/profiles`로 자격 증명을 한 번 확인합니다.
- **프록시 헤더:** 연결마다 저장한 헤더를 그 대시보드 호스트·포트로 가는 HTTP·WS 요청에만 붙입니다(REST는 네트워크 인터셉터라 리디렉션 홉마다 검사해 다른 호스트·포트로 새지 않음. OkHttp는 WebSocket에 네트워크 인터셉터를 돌리지 않으므로 업그레이드 요청에는 직접 붙이고 리디렉션을 끔). `Authorization`·`Cookie`·`Host`·`Origin`·`Referer`·`X-Hermes-Session-Token`·`Sec-WebSocket-*` 등은 받지 않습니다(Hermes Desktop의 Extra gateway headers와 같은 규칙).

### 5.2 실시간 대화 (`/api/ws`)
- `POST /api/auth/ws-ticket` → 30초 1회용 티켓. `ws(s)://<origin>/api/ws?ticket=<티켓>`으로 연결합니다.
- 연결 직후 서버가 `gateway.ready` 이벤트를 보냅니다. 클라이언트는 `client.capabilities {server_requests: true}`를 보내야 승인 요청을 받습니다(보내지 않으면 서버가 즉시 실패 처리).
- 프레임은 JSON-RPC 2.0입니다.
  - 요청: `session.create {profile}`, `session.resume {session_id, profile}`, `prompt.submit {session_id, text}`, `session.interrupt`, `session.close`.
  - 이벤트: `{"method":"event","params":{"type":…,"session_id":…,"payload":{…}}}`.
    쓰는 유형: `message.start/delta/complete`, `thinking.delta`, `tool.start/complete`, `session.title`, `session.info`, `status.update`, `request.cancel`, `error`.
  - 서버 요청: `{"id":"srq-…","method":"approval","params":{command, description, choices}}`.
    답: `{"id":"srq-…","result":{"choice":"once|session|always|deny"}}`.
  - 질문(v0.2): `{"method":"clarify","params":{session_id, questions:[{qid, question, choices?, multi_select?}]}}`. 첫 선택지 끝의 `(Recommended)`는 추천 표시입니다.
    답: `{"result":{"answers":{"q0":"main","q1":["bug","ui"],"q2":null},"outcome":"submitted"}}`(다중 선택은 배열, 답하지 않은 문항은 null). 건너뛰기는 `{"result":{}}`. 문항별 `clarify.lock`은 쓰지 않고 한 번에 답합니다(tui_gateway/server_requests.py `settle_batch`).
  - 처리하지 않는 요청(`sudo`, `secret` 등)에는 `-32601` 오류로 답해 에이전트가 기다리지 않게 합니다.
  - 재연결: `session.resume` 결과의 `open_requests`(아직 답하지 않은 승인·질문)를 방금 받은 것처럼 다시 띄웁니다.
  - 업그레이드가 101이 아닌 4xx(408·429 제외)를 받으면 401/403은 `ws_auth`, 그 밖은 프록시가 WebSocket을 막은 것(`ws_blocked`)으로 보고 자동 재시도하지 않습니다. 5xx·408·429는 백엔드 재시작 중으로 보고 백오프로 다시 시도합니다.
  - `session.resume` 거절(`tui_gateway/methods_session.py` `_resume_guard`)도 다시 시도하지 않습니다. `4132`는 kanban 워커 세션(목록의 `source: "kanban"`, 작업 탭 카드의 실행 기록)이라 디스패처만 이어 갈 수 있다는 뜻이고, 앱은 REST로 읽은 기록을 읽기 전용으로 보이며 새 대화를 권합니다. `4130`(너무 길어 이어 갈 수 없음)은 서버 문구를 그대로 보입니다. 봇 대화는 처음부터 `kanban` 세션을 이어 갈 대상으로 고르지 않습니다(기록에는 "작업 · 제목"으로 남김).
- `session.create`는 실시간 id(`session_id`)와 저장 id(`stored_session_id`)를 따로 줍니다. 목록·이어하기에는 저장 id를 씁니다.
- 이벤트는 그 소켓이 연 세션 것만 옵니다. 봇의 다른 세션(크론·작업 실행)에 메시지가 생겨도 알려 주지 않으므로, 열린 봇 대화는 앱이 앞에 있는 동안 20초마다·알림이 올 때 `GET /api/sessions` 첫 페이지를 다시 읽어 새로 온 것을 대화 끝에 붙입니다(D-023).

### 5.3 SSH 터널
- 대상: 대시보드가 서버 루프백(127.0.0.1:9119)에서만 열려 있는 구성.
- 앱이 `127.0.0.1:<임시 포트> → remoteHost:remotePort` 로컬 포워딩을 열고, 그 주소로 HTTP/WS를 그대로 씁니다.
- 호스트 키는 처음 본 SHA-256 지문을 저장하고(TOFU), 이후 다르면 **키 교환 단계에서** 연결을 끊습니다. 비밀번호나 키가 가짜 서버로 가지 않습니다.
- 인증: 비밀번호 또는 개인 키(OpenSSH/PEM, 암호 지원). Ed25519는 Bouncy Castle 공급자로 처리합니다.

### 5.4 REST
| 용도 | 경로 |
|---|---|
| 상태 | `GET /api/status` |
| 프로필 | `GET /api/profiles` |
| 세션 목록·검색 | `GET /api/sessions?order=recent&limit=(≤100)&offset=&profile=` → `{sessions, total}`, `GET /api/sessions/search?q=`(페이지 없음) |
| 크론 | `GET /api/cron/jobs`, `POST /api/cron/jobs/{id}/trigger|pause|resume`, `PUT /api/cron/jobs/{id}?profile=` `{"updates":{"deliver":…}}`(ntfy 원터치, D-017) |
| 프로필 `.env` | `GET /api/env?profile=`(키별 `is_set`만 읽음), `PUT /api/env` `{key, value, profile}`, `DELETE /api/env` `{key, profile}`(없으면 404) — ntfy 원터치에서 `NTFY_SERVER_URL`·`NTFY_TOPIC`만 |
| WS 티켓 | `POST /api/auth/ws-ticket` |
| 칸반(플러그인, 서버의 현재 보드) | `GET /api/plugins/kanban/board`, `GET·PATCH·DELETE …/tasks/{id}`, `POST …/tasks`, `POST …/tasks/{id}/comments`, `GET …/workflow`, WS `…/events?ticket=&since=`(`{events, cursor}` 프레임). 같은 인증 미들웨어(Bearer) |

---

### 5.5 빠른 연결(QR·코드·딥링크)
- 형식: `caduceus://connect?d=<base64url(JSON)>`. JSON 키는 `v`(=1), `n` 이름, `u` 대시보드 주소, `l` 아이디, `p` 비밀번호(선택), `s` SSH(`h` 호스트, `o` 포트, `l` 사용자, `r`·`q` 서버 기준 대시보드 주소).
- 생성: `tools/caduceus-link.py`(표준 라이브러리만, QR 인코더 내장. 릴리스에 같은 이름으로 첨부해 `curl -fsSL …/releases/latest/download/caduceus-link.py | python3 -` 한 줄로 실행. 주소는 대시보드 포트로 향하는 `tailscale serve` 규칙 → Tailscale IP 순으로, 아이디는 환경 변수 → Hermes Docker 컨테이너 → `~/.hermes/.env` 순으로 찾음. 비밀번호는 읽어도 `--include-password` 없이는 넣지 않음) 또는 `docs/connect.html`(브라우저 안에서만 QR을 그림, `#d=`로 받은 코드도 표시).
- 읽기: 앱의 QR 스캔(Google 코드 스캐너, 카메라 권한 불필요, 처음엔 모듈을 내려받음. 첫 다운로드가 실패해도 Play services가 뒤에서 다시 받으므로 `ui/connect/QrScanner.kt`가 최대 3분 동안 모듈을 확인하다가 준비되면 스캐너를 엶. 기다리는 동안 진행 표시와 취소 버튼을 보여 주고, Play services가 없거나, 모듈을 받아야 하는데 Play 스토어가 없으면 기다리지 않고 바로 알림(이미 받은 모듈은 Play 스토어 없이도 엶). 실패 안내에는 `timeout`·`api-17`·`no-play-store` 같은 짧은 원인 코드를 붙여 테스터 제보로 원인을 알 수 있게 함. 스캐너가 열린 뒤의 실패는 "읽지 못함"으로 따로 안내함: Play services 26.45는 뒤로가기를 취소가 아니라 오류(`mlkit-13`)로 돌려줌. 스캔은 `ConnectScanViewModel`에서 돌아 화면 회전에도 이어지고, 연결 화면의 비밀이 아닌 입력값은 `rememberSaveable`로 남김(비밀번호·키·프록시 헤더는 저장 상태에 넣지 않음)), 휴대폰 카메라 앱이 여는 딥링크, 코드 붙여넣기(클립보드 자동 감지).
- 비밀번호는 기본으로 넣지 않습니다. `--include-password`나 체크박스를 고를 때만 넣고, 화면 공유 경고를 띄웁니다.
- 읽은 값은 연결 화면을 채우기만 하고, 연결은 사용자가 누릅니다.

## 6. 화면 설계

### 6.1 하나의 물건: 빛의 지팡이 (v1.0, D-034)
앱 전체를 빛으로 된 지팡이 하나로 그립니다. 홈에서는 지팡이 전체가, 다른 화면에서는 그 기둥이 왼쪽 세로 빛줄로 이어집니다.

| 빛 | 뜻 | 코드 |
|---|---|---|
| 금빛 기둥 `rod` | 서버와 이어짐 | 모든 목록의 세로 빛줄, 아래 탭의 가로 빛줄 |
| 파랑 `you` | 내가 하는 일(보내기, 고르기, 누를 수 있는 것) | 내 말풍선, 주 버튼, 켜진 스위치 |
| 초록 `agent` | 에이전트가 하는 일 | 답, 도구 실행, 새 답변, 잘 끝난 실행 |
| 주황 `gate` | 멈추고 나를 기다림 | 승인, 페어링 요청, 봇이 물어본 작업, 배지 |
| 빨강 `bad` | 실패 | 실패한 자동화, 끊긴 플랫폼, 지우기 |

- 색에만 기대지 않습니다. 같은 뜻을 글자로도 적고, 구슬은 꺼짐·멈춤일 때 속이 빕니다.
- 목록의 줄은 카드 틀 없이 구슬로 빛줄에 매달립니다(`kit/OnRail`). 바탕색이 있는 줄은 답이나 확인이 필요한 줄뿐입니다.
- 글꼴은 Pretendard(본문)와 JetBrains Mono(명령·로그)이고, 글자 바로 옆의 꾸밈은 에이전트가 움직일 때만 밝아집니다.

### 6.2 지팡이의 몸짓 (`ui/staff/Mood`)
| 자세 | 몸짓 | 근거 |
|---|---|---|
| REST | 날개를 반쯤 편 채 느리게 숨 쉬다 18초 뒤 멈춤 | 턴이 끝남. 홈: 게이트웨이가 실행 중이고 실행 중인 작업이 없음 |
| THINK | 구슬이 밝아졌다 어두워짐 | 턴이 시작됐고 글자도 도구도 아직 없음 |
| WORK | 두 줄기가 벌어져 돌고 빛 알갱이가 위로 오름 | 끝나지 않은 도구가 있음. 홈: 칸반에서 실행 중인 카드가 있음 |
| WRITE | 빛 알갱이가 아래(글)로 흐름 | 답이 도착하는 중 |
| ASK | 모든 것이 멈추고 두 줄기가 주황 매듭에서 묶임 | 승인이나 질문을 기다림 |
| LINK | 기둥이 아래부터 단계만큼 켜짐 | 연결 단계(SSH → 접속 → 로그인 → 상태) |
| LOST | 줄기가 흩어지고 빛이 꺼짐 | 연결이 끊김, 게이트웨이가 멈춤 |
| UNKNOWN | 흐린 회색 | 아직 모름 |

### 6.3 화면
| 화면 | 구성 | 주요 동작 |
|---|---|---|
| 연결 | 꺼진 지팡이(연결하는 동안 단계만큼 켜짐), QR 스캔, 코드 붙여넣기, 직접 입력(이름·주소·로그인 방식·SSH 터널·프록시 헤더) | 저장하고 연결, 실패 이유 표시 |
| 홈 | 지팡이, 서버 이름과 상태 한 문장, 나를 기다리는 것(작업·페어링·실패한 자동화), 에이전트 목록, 메신저 상태 | 당겨서 새로고침, 에이전트별 새 대화 |
| 대화 목록 | 검색, 봇 줄(아바타·이름·최근 내용·시각·안 읽은 수), "대화마다 따로 보기" | 봇 대화방 열기, 세션 이어하기·고정·보관 |
| 대화 | 제목 줄(작은 지팡이와 상태 말), 왼쪽 빛줄, 내 말풍선, 답(마크다운), 도구 줄, 입력창 또는 승인·질문 패널 | 보내기, 멈추기, 승인, 복사, 답장, 공유, 읽어 주기 |
| 작업 | 묶음(수)·보드 보기 전환, 소제목별 줄, 제목 줄의 새 작업 | 카드 열기, 새 작업(시트) |
| 작업 상세 | 상태·담당·경과, 결과, 요청 내용, 앞·하위 작업, 기록, 입력창(댓글 / 보내고 재개) | 답하기, 시작하기, 완료 |
| 자동화 | 작업 줄(상태·일정·프로필·다음/최근 실행·오류) | 지금 실행, 일시정지/재개, 상세·실행 이력 |
| 관리 | 메시징·페어링, 사용량, 시스템, 스킬, MCP, 로그, 앱 설정 | 각 페이지 당겨서 새로고침, 오류 표시 |
| 알림 센터 | 시간순 알림, 새 알림 표시 | 대화·작업 열기, 밀어서 삭제, 모두 지우기 |
| 앱 설정 | 서버 목록, 테마, 언어, 앱 잠금, 알림, 업데이트, 정보 | 언어 바꾸면 즉시 다시 그림 |
| 잠금 | 흐린 지팡이, 잠금 해제 | 지문·얼굴 또는 화면 잠금 |

### 6.4 승인 패널 (D-035)
- 입력창 자리를 차지하므로 대화를 어디까지 올려도 보입니다. 접으면 한 줄로 남습니다.
- 자리를 쓰는 순서: 모두 제 크기 → 선택지를 좁힘 → 명령만 스크롤("명령이 더 있어요") → 글자가 아주 크면 전체 스크롤. 명령은 어느 경우에도 잘라 내지 않습니다.
- 허락은 빛의 길이로 갈립니다: 점(이번만), 끝이 있는 선(이 대화 동안), 패널 밖으로 나가는 선(항상). "항상"은 다른 자리에서 한 번 더 누릅니다.
- 나타난 뒤 0.45초 동안, 연결이 끊긴 동안, 이미 답한 뒤에는 눌리지 않습니다.

### 6.5 인터랙션과 접근성
- 누름 반동과 햅틱(탭은 가볍게, 보내기·승인·확인은 단단하게). 떠 있는 버튼은 대화의 "최신 메시지로"뿐이고, 목록 위에 겹치는 것은 없습니다.
- 말풍선을 왼쪽으로 밀어 답장(기준점에서 햅틱), 인용을 눌러 원문으로 이동, 도구 줄을 눌러 결과 펼치기.
- 누르는 곳은 48dp 이상(알약 모양 고르기는 40dp), 글자 대비는 4.5:1 이상(`theme/ContrastTest`), 글꼴 200%와 360dp 폭에서 잘리지 않게 합니다(`screens/ScreensTest`가 그 크기로 모든 화면을 그려 봄).
- 움직임 줄이기와 절전 모드에서는 지팡이의 자세만 바뀌고 계속 움직이는 것은 없습니다.

### 6.6 화면 그림 뽑기
기기 없이 실제 화면을 그립니다: `./gradlew testGithubDebugUnitTest --tests '*ScreensTest' -Pshots=home,approval -Plooks=night,day` → `app/build/shots/`. 지팡이는 `python tools/staff/preview.py`로 봅니다. 스토어 그림은 `tools/store/make.py`, 소개 페이지는 `tools/site/make.py`, 아이콘은 `tools/icon/make.py`가 만듭니다.

---

## 7. 보안·개인정보
- **저장:** 서버 목록(비밀 아님)은 앱 전용 SharedPreferences에, 비밀번호·토큰·SSH 키는 Android Keystore의 AES-256-GCM 키로 암호화해 둡니다. 키는 기기 밖으로 나가지 않습니다.
- **백업 제외:** 클라우드 백업과 기기 이전 모두에서 앱 데이터를 뺍니다(`data_extraction_rules.xml`, `allowBackup=false`).
- **전송:** https와 사설망(Tailscale 100.64.0.0/10, *.ts.net, RFC1918, 루프백) http만 경고 없이 씁니다. 공용망 http는 연결 화면에서 경고합니다. 평문 허용은 SSH 터널(127.0.0.1)과 사설망 때문이며, 이 이유를 `network_security_config.xml`에 적어 두었습니다.
- **수집하지 않음:** 분석·광고·충돌 보고 SDK가 없습니다. 앱은 사용자가 입력한 서버와, GitHub 빌드에서는 업데이트 확인용 GitHub 릴리스(`update.json`, 새 APK)에만 접속합니다.
- **승인 표시:** 서버가 가린(redacted) 명령을 그대로 보여 주고, 앱이 따로 해석하지 않습니다.
- **앱 잠금(선택, D-026):** 켜면 앱 화면이 휴대폰의 지문·얼굴·화면 잠금 뒤에 놓입니다. 인증은 Android가 하고 앱은 성공 여부만 받습니다. 알림 내용과 알림에서 답하기는 잠금 대상이 아닙니다(휴대폰 잠금 화면의 알림 설정을 따름). 저장된 비밀값의 암호화(Keystore)는 잠금과 무관하게 그대로입니다.
- **공유받기(D-027):** 다른 앱이 넘긴 글·사진·파일은 사용자가 봇을 고르고 보내기를 눌러야 서버로 갑니다. `content://` 주소만 받고 `file://` 경로는 버립니다.
- **세션 토큰·프록시 헤더:** 비밀번호와 같이 Keystore로 암호화해 둡니다. 연결 화면은 저장된 헤더의 이름만 보여 줍니다.
- **알림:** 승인·질문·답변·크론 알림은 기기 안에서 만듭니다. 크론 확인은 사용자가 저장한 서버에만 접속합니다(앱에 저장된 로그인 사용, SSH 터널 서버 제외). Android 13 이상에서는 앱을 처음 열 때(크론 알림이 켜져 있으면)나 첫 메시지를 보낼 때 한 번 알림 권한을 묻습니다.
- **ntfy(선택):** 켜면 Hermes가 ntfy 서버의 토픽으로 크론 결과를 평문으로 보내고 ntfy 앱이 Caduceus에 넘깁니다. 내용이 그 ntfy 서버를 지나므로 ntfy.sh 대신 자체 서버를 쓸 수 있고, 토픽 이름이 유일한 비밀입니다. Caduceus는 자신이 등록한 토큰이 붙은 방송만 받습니다. Hermes가 받는 쪽 토픽(`NTFY_TOPIC`)은 푸시 토픽과 다른 무작위 이름이라, 폰에 오는 내용이 에이전트 입력으로 되돌아가지 않습니다. 원터치 설정(D-017)에서 앱은 이 토픽을 프로필마다 128비트 무작위로 만들어 서버에만 쓰고 휴대폰에는 남기지 않으며, 푸시 토픽도 화면에 보여 주지 않습니다. 앱이 서버에 쓰는 것은 `NTFY_SERVER_URL`·`NTFY_TOPIC`과 크론 `deliver`의 `ntfy:` 대상뿐이고, 무엇을 썼는지 기록해 끌 때 그것만 지웁니다.

---

## 8. 배포 채널
| 채널 | 빌드 | 서명 키 | 업데이트 |
|---|---|---|---|
| GitHub Releases | `githubRelease` APK | GitHub 전용 키 | 앱 내 업데이터(D-012): 배너·설정에서 받아 설치, 12시간마다 확인, Android 12+는 앱을 안 쓸 때 자동 설치 |
| Google Play (비공개 테스트 alpha) | `playRelease` AAB | Play 업로드 키(Play 앱 서명) | Play 스토어 |

- 두 채널은 서명이 달라 서로 덮어 설치할 수 없습니다. 채널을 바꾸려면 지우고 다시 설치합니다.
- `applicationId`는 `com.jeiel85.caduceus`, 디버그는 `.debug`가 붙습니다.

---

## 9. 로드맵
- **v0.1 (2026-11-28):** 3.x의 P0 전부(관리 탭, 빠른 연결, 인터랙션, 언어 선택 포함).
- **v0.2 (2026-11-28):** 백그라운드 승인·질문 알림과 알림 속 허용/거부, `clarify` 응답, 연결 진단, 세션 토큰 로그인·프록시 헤더(D-011), 재연결 백오프, 대화 목록 무한 스크롤, 표 렌더링.
- **v0.3 (2026-11-29):** 끝난 답변 알림, 크론 결과 알림(15분 확인 + ntfy 즉시, D-013), 알림에서 대화 열기.
- **v0.6 (2026-11-30):** 텔레그램처럼 봇별 대화 목록·대화방, 봇 이름 동기화(`profile.yaml`), 서버 알림 로그·ntfy로 Hermes 밖 알림 받기(D-015, D-016).
- **이후:** 첨부, 봇 아바타(Hermes 프로필 아바타 자산).
- **텔레그램 대체 3차(D-025, 2026-12-02):** 파일 첨부, 봇이 보낸 사진 보기, 슬래시 명령, 대기 메시지 표시·취소, 읽어 주기. 남은 것은 `docs/BACKLOG.md`.
- **v0.4:** "오늘" 인박스, 앱 잠금, 오프라인 캐시.
- **이후:** 칸반, 스킬·메모리 관리, 위젯, 태블릿 레이아웃.

## 10. 위험과 대응
| 위험 | 대응 |
|---|---|
| Hermes가 대시보드 API를 바꿈(빠른 릴리스 주기) | 연결 시 `/api/status` 버전 확인, 모르는 이벤트·필드는 무시, 실패 시 버전 안내. `tools/fake-hermes`를 새 버전에 맞춰 갱신 |
| 공식 앱이 셀프호스트를 지원하게 됨 | 셀프호스트 운영자용 기능(SSH 터널, 크론 운영, 연결 진단)에 집중 |
| 이름 충돌(같은 이름의 Hermes PWA `caduceus-dashboard`, ★1) | 패키지명이 겹치지 않음. 스토어 이름에 "for Hermes Agent"를 붙여 구분 |
| Play 사칭 정책 | 이름·아이콘에 Hermes·Nous 상표를 쓰지 않고, 비공식임을 앱·스토어·README에 명시 |
