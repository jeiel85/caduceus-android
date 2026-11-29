# Caduceus (caduceus-android)

Unofficial Android client for self-hosted Hermes Agent. Design: `docs/DESIGN.md`. Decisions: `docs/DECISIONS.md`. Release: `docs/RELEASE.md`.

## Architecture
MVVM, single module, Jetpack Compose. `data/` (auth, REST, WS JSON-RPC, SSH tunnel, encrypted store) has no UI dependency; `ui/` holds screens + ViewModels; `update/` is per flavor; `watch/` (15-min cron check) and `push/` (UnifiedPush/ntfy) feed `ui/notify/ActivityNotifier` (D-013). Keep this split; update DESIGN.md §4 when it changes.

## Channels
- GitHub build updates itself (`app/src/github/.../update/`, `update.json` on every release, D-012); the Play build has no update code.
- Flavors `play` / `github`, same `applicationId` `com.jeiel85.caduceus`, different keys (`.keystore/`, git-ignored, backed up to `G:\내 드라이브\모바일 앱 개발\Caduceus\릴리즈 키스토어\`).
- Play: app "Caduceus: Agent Console" (Play app id 4975860865711481916, EL Studio, default language ko-KR). Track: **closed testing alpha** only (production not set up). v0.1.0 (versionCode 1) was uploaded through the console on 2026-11-28 (the API returned 403 because the service-account grant had not actually been saved; the "update user?" confirmation must be accepted). The grant was fixed the same day; from v0.1.1 (versionCode 2) uploads go through the global `play-publish` skill. Store listing: ko-KR (default) + en-US (added 2026-11-28; en screenshots from v0.1.1 via fake-hermes) (category Productivity, contact = same as the other EL Studio apps); data safety declares only the ML Kit code-scanner diagnostics + device IDs (analytics, optional); login details point reviewers at `tools/fake-hermes`; IARC all ages ("online content: yes"); Alpha testers = Google Groups `closedtestpro` + `sitdory-tester`, 178 countries, feedback = GitHub issues. v0.1.1 with the new icon and listing graphics was sent for review on 2026-11-28 (managed publishing is off, so approved changes go live to testers). v0.1.2 (versionCode 3, QR scanner fix) went to alpha via `play-publish` on 2026-11-28, using the AAB artifact from the tag workflow; v0.2.0 (versionCode 4), v0.2.1 (versionCode 5, in-app updater) and v0.2.2 (versionCode 6, QR scan hardening) v0.3.0 (versionCode 7, cron/reply notifications + ntfy; crashed at start, see #11) and v0.3.1 (versionCode 8, the R8 fix) the same way on 2026-11-29. Listing sources: `fastlane/metadata/android/` (`src/` holds the HTML used to render the feature graphic). Icon artwork: `design/icon-codex/`. Listing text/graphics must be edited in the Play Console UI: the service account only has release permissions (no "manage store presence"), so `edits.commit` with listing changes returns 403.

## Testing
- Unit: `./gradlew testGithubDebugUnitTest testPlayDebugUnitTest` (Robolectric, sdk=34 pinned).
- UI: `tools/fake-hermes/fake_hermes.py` (dashboard :9119, SSH :8022; test creds in its docstring) + `adb reverse`. Emulator used so far: `bebecup-phone-api36` (google_apis, no Play Store: the QR scanner module cannot download there). For Play services flows such as the QR scanner use `caduceus-play-api36` (google_apis_playstore).
- Never type the real hermes-a1 dashboard password into the app from automation; the user signs in on their own device.
- Protocol reference is Hermes v0.23.4 source on hermes-a1 (`docker exec hermes … /opt/hermes/hermes_cli/web_routers`, `tui_gateway/`).
