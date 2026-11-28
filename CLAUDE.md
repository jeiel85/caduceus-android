# Caduceus (caduceus-android)

Unofficial Android client for self-hosted Hermes Agent. Design: `docs/DESIGN.md`. Decisions: `docs/DECISIONS.md`. Release: `docs/RELEASE.md`.

## Architecture
MVVM, single module, Jetpack Compose. `data/` (auth, REST, WS JSON-RPC, SSH tunnel, encrypted store) has no UI dependency; `ui/` holds screens + ViewModels; `update/` is per flavor. Keep this split; update DESIGN.md §4 when it changes.

## Channels
- Flavors `play` / `github`, same `applicationId` `com.jeiel85.caduceus`, different keys (`.keystore/`, git-ignored, backed up to `G:\내 드라이브\모바일 앱 개발\Caduceus\릴리즈 키스토어\`).
- Play: app "Caduceus: Agent Console" (Play app id 4975860865711481916, EL Studio, default language ko-KR). Track: **closed testing alpha** only (production not set up). v0.1.0 (versionCode 1) was uploaded through the console as a **draft** on 2026-11-28 because the API still returned 403 right after granting the service account; use the global `play-publish` skill from the next version. Store listing, data safety, content rating and testers are not filled in yet, so the draft cannot be sent for review.

## Testing
- Unit: `./gradlew testGithubDebugUnitTest testPlayDebugUnitTest` (Robolectric, sdk=34 pinned).
- UI: `tools/fake-hermes/fake_hermes.py` (dashboard :9119, SSH :8022; test creds in its docstring) + `adb reverse`. Emulator used so far: `bebecup-phone-api36`.
- Never type the real hermes-a1 dashboard password into the app from automation; the user signs in on their own device.
- Protocol reference is Hermes v0.23.4 source on hermes-a1 (`docker exec hermes … /opt/hermes/hermes_cli/web_routers`, `tui_gateway/`).
