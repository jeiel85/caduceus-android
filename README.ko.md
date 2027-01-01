<h1 align="center">Caduceus</h1>
<p align="center"><b>셀프호스트 <a href="https://github.com/NousResearch/hermes-agent">Hermes Agent</a>를 손안에서.</b><br>
에이전트와 대화하고, 실행하려는 명령을 읽고 승인하고, 작업과 자동화를 봅니다.</p>

<p align="center">
<img src="docs/assets/screens/ko/home.webp" width="200" alt="홈: 빛의 지팡이와 나를 기다리는 것">
<img src="docs/assets/screens/ko/approval.webp" width="200" alt="승인: 명령 전문과 세 가지 허락 범위">
<img src="docs/assets/screens/ko/chat.webp" width="200" alt="답을 쓰고 있는 대화">
<img src="docs/assets/screens/ko/tasks-day.webp" width="200" alt="작업: 나를 기다리는 일">
</p>

> **비공식 앱입니다.** Caduceus는 독립 클라이언트이며 Nous Research와 관계가 없습니다.

[English README](README.md) · [웹사이트](https://jeiel85.github.io/caduceus-android/) · [설계서](docs/DESIGN.md)

## 할 수 있는 일

- **에이전트의 상태를 빛으로 봅니다.** 홈과 대화에서 빛의 지팡이가 쉼, 생각, 도구 실행, 답 쓰기, 기다림, 끊김을 몸짓으로 보여 줍니다. 서버가 알려 준 것만 그리고, 모르면 모른다고 표시합니다.
- **내 서버에 바로 연결합니다.** `hermes dashboard`가 이미 제공하는 API만 쓰므로 서버에 따로 설치할 것이 없습니다.
- **대화를 스트리밍으로 봅니다.** 프로필(에이전트)별 새 대화, 마크다운·코드 블록, 도구 실행 표시, 멈추기, 기존 세션 이어하기(텔레그램·크론에서 시작한 대화 포함).
- **폰에서 승인하고 답합니다.** 에이전트가 명령 전에 물어보면 입력창 자리에서 명령 전문을 읽고 이번만/이 대화 동안/항상 허용하거나 거부합니다. 요청이 겹치면 차례로 묻습니다. 선택을 묻는 질문(`clarify`)에는 보기를 고르거나 직접 답합니다. 앱이 백그라운드에 있으면 알림으로 알려 주고, 승인은 알림에서 바로 할 수 있습니다.
- **끝나면 알려 줍니다.** 백그라운드에서 끝난 답변과 크론 작업 결과를 알림으로 받습니다(약 15분마다 확인, 또는 Hermes 내장 ntfy 플랫폼으로 바로). 위쪽 종 아이콘의 알림 센터에 30일 동안 남습니다.
- **자동화를 한눈에 봅니다.** 실패한 크론 작업 확인, 지금 실행, 일시정지·재개.
- **관리 탭.** 모델별 사용량·비용, CPU·메모리·디스크와 게이트웨이 재시작, 텔레그램 페어링 승인(배지 표시), 스킬·MCP 서버 켜기·끄기, 로그.
- **QR 한 번으로 연결.** `tools/caduceus-link.py`나 [연결 QR 만들기 페이지](https://jeiel85.github.io/caduceus-android/connect.html)에서 만든 QR을 앱이나 카메라로 찍거나 코드를 붙여넣습니다.
- **서버 상태를 봅니다.** 게이트웨이, 메시징 플랫폼별 상태, Hermes 버전.
- **안전하게 연결합니다.** Tailscale·HTTPS를 기본으로 하고, 서버 안에서만 열린 대시보드에는 앱 안 **SSH 터널**(비밀번호·개인 키, 호스트 키 고정)을 씁니다. 접근 프록시 뒤라면 배포 세션 토큰으로 로그인하고 프록시가 요구하는 헤더(Cloudflare Access 서비스 토큰 등)를 넣습니다.
- **연결 오류를 구분해 알려 줍니다.** 프록시가 막은 것과 비밀번호가 틀린 것, Hermes가 아닌 서버, 오래된 Hermes, WebSocket을 막는 프록시를 따로 알려 줍니다.
- **개인정보를 지킵니다.** 비밀번호·토큰·SSH 키는 Android Keystore로 암호화하고 백업에서 뺍니다. 분석·광고·추적이 없습니다.
- 좌우로 밀어 탭 이동, 왼쪽으로 밀어 답장, 눌러서 펼치는 도구 실행, 햅틱. 글꼴 200%까지 쓸 수 있습니다.
- 여러 서버, 다크·라이트 테마, 한국어·영어(앱에서 바로 전환).
- **스스로 업데이트합니다**(GitHub 빌드). GitHub 릴리스를 확인해 APK를 검증하고 설치하며, Android 12 이상에서는 앱을 쓰지 않는 동안 자동으로 설치합니다. Play 빌드는 Google Play에 새 버전을 물어 알려 주고, 설치는 Google Play가 합니다.

## 필요한 것

- Hermes Agent **v0.23 이상**, 대시보드 실행(`hermes dashboard`), 아이디·비밀번호 로그인(`HERMES_DASHBOARD_BASIC_AUTH_USERNAME` / `…_PASSWORD`) 또는 배포 세션 토큰(`HERMES_DASHBOARD_SESSION_TOKEN`).
- 폰에서 서버에 닿는 길: Tailscale(권장), 내부망, 또는 SSH.

```bash
tailscale serve --bg --https=9443 http://127.0.0.1:9119
```

그다음 서버에서 이 한 줄로 연결 QR을 띄웁니다(파이썬 표준 라이브러리만 쓰므로 설치할 것이 없습니다. 실행 전에 [스크립트](tools/caduceus-link.py)를 확인할 수 있습니다).

```bash
curl -fsSL https://github.com/jeiel85/caduceus-android/releases/latest/download/caduceus-link.py | python3 -
```

`tailscale serve` 주소(없으면 Tailscale IP의 대시보드 포트)와 대시보드 아이디(환경 변수, 실행 중인 Hermes Docker 컨테이너, `~/.hermes/.env`)를 찾아 QR과 붙여넣을 코드를 출력합니다. 비밀번호는 `--include-password`를 붙일 때만 넣습니다. `python3 - --url …`, `--ssh user@host`, `--user`, `--name`, `--port`로 직접 정할 수도 있습니다.

## 설치

| 채널 | 방법 | 업데이트 |
|---|---|---|
| GitHub | [Releases](https://github.com/jeiel85/caduceus-android/releases/latest)에서 APK 받기 | 관리 → 앱 설정 → 업데이트 확인 |
| Google Play | 비공개 테스트(alpha) | Play 스토어(새 버전이 나오면 앱이 알려 줌) |

두 빌드는 서명 키가 달라 서로 덮어 설치할 수 없습니다. 채널을 바꾸려면 먼저 앱을 지우세요.

## 구조

Jetpack Compose 기반 MVVM, 단일 모듈입니다. 패턴을 고른 이유와 모듈별 책임은 [설계서 §4](docs/DESIGN.md)에 있습니다.

## 라이선스

[MIT](LICENSE). 글꼴은 Pretendard와 JetBrains Mono에서 쓰는 글자만 담은 것이며 SIL Open Font License 1.1을 따릅니다([design/fonts](design/fonts)). "Hermes Agent"는 Nous Research의 프로젝트이고, 이 앱은 그 공개 대시보드 API만 씁니다.
