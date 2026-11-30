<p align="center"><img src="docs/assets/icon.png" width="96" alt=""></p>

<h1 align="center">Caduceus</h1>
<p align="center"><b>A pocket console for your self-hosted <a href="https://github.com/NousResearch/hermes-agent">Hermes Agent</a>.</b><br>
Chat with your agents, approve risky commands, and keep an eye on automations — from your phone.</p>

<p align="center">
<a href="https://github.com/jeiel85/caduceus-android/releases/latest"><img alt="Release" src="https://img.shields.io/github/v/release/jeiel85/caduceus-android"></a>
<img alt="Android 8.0+" src="https://img.shields.io/badge/Android-8.0%2B-3DDC84">
<img alt="License" src="https://img.shields.io/github/license/jeiel85/caduceus-android">
</p>

<p align="center">
<img src="docs/assets/screens/home.png" width="200" alt="Home">
<img src="docs/assets/screens/chat.png" width="200" alt="Chat">
<img src="docs/assets/screens/approval.png" width="200" alt="Approval">
<img src="docs/assets/screens/automations.png" width="200" alt="Automations">
</p>

> **Unofficial.** Caduceus is an independent client and is not affiliated with or endorsed by Nous Research.

[한국어 README](README.ko.md) · [Website](https://jeiel85.github.io/caduceus-android/) · [Design doc (KO)](docs/DESIGN.md)

## What it does

- **Connects straight to your server.** Uses the dashboard API that `hermes dashboard` already serves — nothing to install on the server.
- **Streams conversations** with any profile (agent): Markdown, code blocks, tool-call chips, stop button, and resuming existing sessions (including ones started from Telegram or cron).
- **Approvals and questions on your phone.** When the agent asks before running a dangerous command, allow once / for the session / always, or deny. When it asks you to choose (`clarify`), pick options or type an answer. If Caduceus is in the background, a notification tells you, and approvals can be answered from it.
- **Know when the agent is done.** Replies that finish in the background and cron job results become notifications (checked about every 15 minutes, or instantly through ntfy with Hermes' built-in ntfy platform). The notification center (bell at the top) keeps them for 30 days.
- **Automations at a glance.** See which cron jobs are failing, run one now, pause or resume.
- **Manage tab.** Usage and cost by model, CPU/memory/disk and gateway restart, Telegram pairing approvals (with a badge), skills and MCP servers on/off, logs.
- **One-scan setup.** `tools/caduceus-link.py` or the [setup page](https://jeiel85.github.io/caduceus-android/connect.html) makes a QR; scan it in the app or with the phone camera, or paste the code.
- **Server health.** Gateway state, every messaging platform, Hermes version.
- **Safe connections.** Tailscale / HTTPS by default, plus a built-in **SSH tunnel** (password or private key, host-key pinning) for dashboards that only listen on the server's loopback. Behind an access proxy, sign in with a deployment session token and add the headers the proxy needs (e.g. Cloudflare Access service tokens).
- **Clear connection errors.** Tells a proxy refusal apart from a wrong password, spots a non-Hermes server, an old Hermes, and a proxy that blocks WebSockets.
- **Private by design.** Passwords, tokens and SSH keys are encrypted with the Android Keystore and excluded from backups. No analytics, no ads, no tracking.
- Swipe sideways to move between tabs (on Chats, between profiles first); haptics, swipe to delete in the notification center, tap-to-expand tool calls, animated charts and quick-start prompts.
- Multiple servers, dark/light themes, English and Korean (switchable in the app).
- **Updates itself** (GitHub build): checks GitHub Releases, verifies the APK and installs it, automatically while you are not using the app on Android 12+. The Play build asks Google Play and points you to the listing when a new version is out; Google Play installs it.

## Requirements

- Hermes Agent **v0.23 or later** with the dashboard running (`hermes dashboard`) and either a username/password sign-in (`HERMES_DASHBOARD_BASIC_AUTH_USERNAME` / `…_PASSWORD`) or a deployment session token (`HERMES_DASHBOARD_SESSION_TOKEN`).
- A way for the phone to reach it: Tailscale (recommended), your LAN, or SSH.

Typical Tailscale setup on the server:

```bash
tailscale serve --bg --https=9443 http://127.0.0.1:9119
```

Then print a connection QR on the server with one line (standard-library Python, nothing to install; [read it first](tools/caduceus-link.py) if you like):

```bash
curl -fsSL https://github.com/jeiel85/caduceus-android/releases/latest/download/caduceus-link.py | python3 -
```

It finds the `tailscale serve` address (or the dashboard port on the Tailscale IP) and the dashboard username (environment, a running Hermes Docker container, or `~/.hermes/.env`), then prints a QR and a code to paste. The password stays out unless you add `--include-password`. Override anything with `python3 - --url …`, `--ssh user@host`, `--user`, `--name`, `--port`. Scan it in the app, or just type the address.

## Install

| Channel | How | Updates |
|---|---|---|
| GitHub | Download the APK from [Releases](https://github.com/jeiel85/caduceus-android/releases/latest) | Manage → App settings → Check for updates |
| Google Play | Closed testing (alpha) — ask to join | Play Store (the app tells you when one is out) |

The two builds are signed with different keys, so one cannot be installed over the other. To switch channel, uninstall first.

## Architecture

MVVM on Jetpack Compose in a single module (see [docs/DESIGN.md §4](docs/DESIGN.md)):

| Package | Responsibility |
|---|---|
| `data/net` | `HermesAuth` (native PKCE sign-in), `HermesApi` (REST), `HermesSocket` (`/api/ws` JSON-RPC 2.0) |
| `data/ssh` | `SshTunnel` — local port forward with trust-on-first-use host keys (JSch + Bouncy Castle) |
| `data/store` | `SecretBox` (Keystore AES-GCM), `ServerStore` (servers + sealed secrets) |
| `data/Connection` | One live link: tunnel → origin → tokens → REST/WS |
| `ui/*` | Screens and ViewModels (connect, home, chats, chat, automations, settings) |
| `update/` | Per-channel: GitHub build checks Releases and installs; Play build asks Google Play |

## Build

```bash
./gradlew testGithubDebugUnitTest testPlayDebugUnitTest
./gradlew assembleGithubDebug
```

For UI work without a real server, run the bundled fake dashboard (canned data, test credentials `demo` / `demo-pass`):

```bash
pip install aiohttp asyncssh
python tools/fake-hermes/fake_hermes.py
adb reverse tcp:9119 tcp:9119   # then connect to http://127.0.0.1:9119
```

Release process: [docs/RELEASE.md](docs/RELEASE.md).

## License

[MIT](LICENSE). "Hermes Agent" is a project of Nous Research; this app only talks to its public dashboard API.
