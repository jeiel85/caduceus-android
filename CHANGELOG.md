# Changelog

## v0.1.0 - 2026-11-28

First public build (MVP).

- Connect to a self-hosted Hermes Agent dashboard (v0.23+) with username/password using the native PKCE sign-in; tokens refresh automatically.
- Optional SSH tunnel (password or private key) with host-key pinning, for dashboards that only listen on the server.
- Home: gateway state, messaging platforms, automation summary, agent profiles.
- Chats: search, profile filter, resume existing sessions (Telegram, cron, terminal).
- Conversation: streaming replies with Markdown and code blocks, tool-call chips, stop, approval requests (once / session / always / deny), auto-reconnect.
- Automations: see failures, run now, pause and resume.
- Multiple servers, dark/light theme, English and Korean.
- Secrets encrypted with the Android Keystore and excluded from backups. No analytics.
