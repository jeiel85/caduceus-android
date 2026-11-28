# Changelog

## Unreleased

## v0.1.2 - 2026-11-28

- One-line server setup: `curl -fsSL https://github.com/jeiel85/caduceus-android/releases/latest/download/caduceus-link.py | python3 -` finds the `tailscale serve` address and dashboard username and prints the connection QR in the terminal (built-in QR encoder, no `qrencode` needed). The script is attached to every release.
- Fix: "Scan QR" no longer gives up when Google Play services' first download of the scanner fails. Play services retries in the background, so the app keeps waiting (up to 3 minutes) and opens the scanner once it is ready; Back from the scanner no longer leaves a message behind.

## v0.1.1 - 2026-11-28

- New app icon (drawn with Codex image generation): geometric gold wings and diamond-tipped staff with teal and sky-blue serpents. Used for the launcher, themed (monochrome) icon, splash screen, in-app mark, store listing and website.

## v0.1.0 - 2026-11-28

First public build (MVP).

- Connect to a self-hosted Hermes Agent dashboard (v0.23+) with username/password using the native PKCE sign-in; tokens refresh automatically.
- Optional SSH tunnel (password or private key) with host-key pinning, for dashboards that only listen on the server.
- Home: gateway state, messaging platforms, automation summary, agent profiles.
- Chats: search, profile filter, resume existing sessions (Telegram, cron, terminal).
- Conversation: streaming replies with Markdown and code blocks, tool-call chips, stop, approval requests (once / session / always / deny), auto-reconnect.
- Automations: see failures, run now, pause and resume.
- Manage tab (parity review of the web dashboard): usage and cost by model with a daily chart, system stats with gateway restart, messaging platforms and pairing approvals (badge on Home and the tab), per-profile skills, MCP servers, logs.
- Quick connect: QR scan, phone-camera deep link (`caduceus://connect`), or pasted code; generators in `tools/caduceus-link.py` and on the website.
- Chats: rename, delete, swipe to delete. Automations: details sheet with prompt and recent runs.
- Interactions: haptics, press feedback, quick-start prompts, streaming caret, expandable tool calls, skeleton loading, animated charts and gauges.
- Multiple servers, dark/light theme, English and Korean with an in-app language switch.
- Clear, translated connection errors (wrong password, unreachable, SSH host key changed).
- Secrets encrypted with the Android Keystore and excluded from backups. No analytics.
