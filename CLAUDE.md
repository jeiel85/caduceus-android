# Caduceus (caduceus-android)

Unofficial Android client for self-hosted Hermes Agent. Design: `docs/DESIGN.md`. Decisions: `docs/DECISIONS.md`. Release: `docs/RELEASE.md`.

## Architecture
MVVM, single module, Jetpack Compose. `data/` (auth, REST, WS JSON-RPC, SSH tunnel, encrypted store) has no UI dependency; `ui/` holds screens + ViewModels; `update/` is per flavor. Keep this split; update DESIGN.md §4 when it changes.

## Channels
- Flavors `play` / `github`, same `applicationId` `com.jeiel85.caduceus`, different keys (`.keystore/`, git-ignored, backed up to `G:\내 드라이브\모바일 앱 개발\Caduceus\릴리즈 키스토어\`).
- Play track: **closed testing alpha** only (production not set up). Upload with the global `play-publish` skill.

## Testing
- Unit: `./gradlew testGithubDebugUnitTest testPlayDebugUnitTest` (Robolectric, sdk=34 pinned).
- UI: `tools/fake-hermes/fake_hermes.py` (dashboard :9119, SSH :8022; test creds in its docstring) + `adb reverse`. Emulator used so far: `bebecup-phone-api36`.
- Never type the real hermes-a1 dashboard password into the app from automation; the user signs in on their own device.
- Protocol reference is Hermes v0.23.4 source on hermes-a1 (`docker exec hermes … /opt/hermes/hermes_cli/web_routers`, `tui_gateway/`).
