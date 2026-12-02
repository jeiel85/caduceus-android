"""A local stand-in for a Hermes Agent v0.23 dashboard, for developing and testing Caduceus.

It speaks the same contract the app uses on a real server (verified against v0.23.4):
native PKCE sign-in, bearer REST routes, the `/api/ws` JSON-RPC gateway with streaming events
and an `approval` server request, plus an optional SSH server for the tunnel path.
All data is canned; nothing leaves this machine.

    python fake_hermes.py            # dashboard on 127.0.0.1:9119, SSH on 127.0.0.1:8022
    adb reverse tcp:9119 tcp:9119    # let an emulator/phone reach it as 127.0.0.1
    adb reverse tcp:8022 tcp:8022

Test credentials (dev only): dashboard `demo` / `demo-pass`, SSH `tunnel` / `tunnel-pass`.

Options (environment): FAKE_LANG=ko (Korean content), FAKE_SESSION_TOKEN=<token> (token sign-in
instead of a password), FAKE_PROXY_HEADER="Name: value" (an access proxy that wants that header),
FAKE_EXTRA_SESSIONS=<n> (more chats, to page the list), FAKE_ALERTS=<dir> (the host alert log folder
the app can watch, default /opt/alerts; add one with `curl -X POST "localhost:9119/fake/alert?profile=mail&text=hi"`), FAKE_PORT=<n> (dashboard port when Windows reserves 9119;
keep the app on 9119 with `adb reverse tcp:9119 tcp:<n>`), FAKE_NTFY_OWN=<profile> (that profile already has
its own NTFY_SERVER_URL/NTFY_TOPIC, which the app must leave alone), FAKE_ENV_LOCKED=<KEY> (`PUT /api/env`
refuses that key with 400, as a managed install does), FAKE_SSH_PORT=<n> (SSH port, default 8022), FAKE_STREAM=bursty (the reply arrives in large chunks
about half a second apart instead of 12 characters every 30 ms, as a gateway that batches tokens does).
`GET /fake/ntfy` shows every profile's NTFY_* keys and each cron job's `deliver`; `GET /fake/prompts` lists the
prompts received (a reply arrives with its `[Replying to…: "…"]` pointer, which the canned answers ignore); `image.attach_bytes` and
`file.attach` (listed by `GET /fake/files`), `slash.exec` / `command.dispatch` (/help /status /usage /model /compress, /retry and /undo through dispatch), `GET /api/media` and
`POST /api/audio/transcribe`, `GET /api/model/options` and `config.get` / `config.set` (model, reasoning; a model with "opus" in its name asks to confirm first) are answered; `PATCH /api/sessions/{id}` also takes `pinned` / `archived` and the session lists take `archived=only`; (a prompt containing "picture" / "사진 보여" answers with `MEDIA:` markers for a picture and a PDF) (a photo is counted in the next reply, a recording becomes a fixed sentence); `POST /fake/cron?profile=writer&name=New` adds a job. A prompt containing "ask" / "질문" gets a
`clarify` request; "rm " / "delete" / "삭제" an `approval`. Running a cron job from the app
marks it finished right away, so the background cron check (every 15 min, or forced with
`adb shell cmd jobscheduler run -f com.jeiel85.caduceus <job id>`) has a run to notify.
The kanban plugin (`/api/plugins/kanban/`, the Tasks tab) is faked in fake_kanban.py, with seeded cards
and a dispatcher that ticks every FAKE_KANBAN_TICK seconds (default 5); FAKE_NO_KANBAN=1 leaves it out.
"""
import asyncio
import base64
import hashlib
import json
import secrets
import time
import os
import re
import urllib.parse

from aiohttp import WSMsgType, web

USER, PASSWORD = "demo", "demo-pass"
SSH_USER, SSH_PASSWORD = "tunnel", "tunnel-pass"

pending = {}      # broker -> {challenge, redirect, state}
codes = {}        # code -> challenge
tokens = set()
tickets = set()
now = time.time()

PROFILES = [
    {"name": "default", "model": "claude-sonnet-5-5", "provider": "anthropic", "is_default": True, "gateway_running": True, "skill_count": 32, "description": ""},
    {"name": "research", "model": "claude-haiku-5-5", "provider": "anthropic", "is_default": False, "gateway_running": True, "skill_count": 18, "description": "Tool release watcher and web research"},
    {"name": "writer", "model": "claude-sonnet-5-5", "provider": "anthropic", "is_default": False, "gateway_running": True, "skill_count": 9, "description": "Drafts posts and announcements"},
    {"name": "dev", "model": "claude-sonnet-5-5", "provider": "anthropic", "is_default": False, "gateway_running": True, "skill_count": 21, "description": "CI and repository work"},
    {"name": "mail", "model": "claude-haiku-5-5", "provider": "anthropic", "is_default": False, "gateway_running": True, "skill_count": 4, "description": "Mail sorting"},
]
# profile.yaml display_name / ui_meta.hermes-bots.title, as /api/profiles returns them (v0.23.4).
BOT_NAMES = {"default": ("Atlas", "Atlas · Assistant"), "research": ("Scout", "Scout · Research"), "writer": ("Quill", "Quill · Writing"),
             "dev": ("Forge", "Forge · Dev"), "mail": ("Post", "Post · Mail")}
# Bots with a profile picture (profiles.get_asset), as flat colours.
AVATARS = {"default": (0xE0, 0x8A, 0x3C), "dev": (0x2E, 0x9E, 0x6B)}
UPLOADED = {}  # profile -> (bytes, mime) set through profiles.set_asset


def solid_png(r, g, b, size=96):
    """A size x size PNG of one colour, built with zlib (no image library needed)."""
    import struct, zlib
    def chunk(kind, data):
        return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data) & 0xFFFFFFFF)
    rows = b"".join(b"\x00" + bytes((r, g, b)) * size for _ in range(size))
    return (b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", size, size, 8, 2, 0, 0, 0))
            + chunk(b"IDAT", zlib.compress(rows)) + chunk(b"IEND", b""))
SESSIONS = [
    {"id": "20261127_081204_a1", "title": "Today's IT news", "preview": "Top three stories with sources", "started_at": now - 3600, "message_count": 34, "source": "telegram"},
    {"id": "20261127_070000_b2", "title": "Morning briefing", "preview": "Weather, calendar and CI status", "started_at": now - 4 * 3600, "message_count": 2, "source": "cron"},
    {"id": "20261126_221500_c3", "title": "Fix flaky CI on markleaf", "preview": "Why does the instrumented test time out?", "started_at": now - 26 * 3600, "message_count": 18, "source": "tui"},
]
HISTORY = {
    "20261126_221500_c3": [
        {"role": "user", "text": "Why does the instrumented test time out?", "row_id": 1},
        {"role": "assistant", "text": "The emulator boots without **KVM** on that runner. Enable it:\n\n```yaml\n- name: Enable KVM\n  run: sudo udevadm trigger --name-match=kvm\n```", "row_id": 2},
    ],
}
CRON = [
    {"id": "e05e26f6f3b2", "name": "Morning briefing", "schedule_display": "30 7 * * *", "enabled": True, "paused_at": None, "profile_name": "default",
     "last_status": "ok", "last_run_at": "2026-11-28T07:30:04+09:00", "next_run_at": "2026-11-29T07:30:00+09:00", "last_error": None, "prompt": "...", "deliver": "telegram"},
    {"id": "a1b2c3d4e5f6", "name": "GitHub CI watch", "schedule_display": "every 30m", "enabled": True, "paused_at": None, "profile_name": "dev",
     "last_status": "error", "last_run_at": "2026-11-28T00:30:00+09:00", "next_run_at": "2026-11-28T01:00:00+09:00", "last_error": "gh: HTTP 403 (Actions read)", "prompt": "...", "deliver": "origin"},
    {"id": "0f9e8d7c6b5a", "name": "Weekly issue triage", "schedule_display": "0 9 * * 1", "enabled": True, "paused_at": "2026-11-20T10:00:00+09:00", "profile_name": "dev",
     "last_status": "ok", "last_run_at": "2026-11-17T09:00:00+09:00", "next_run_at": None, "last_error": None, "prompt": "...", "deliver": "local"},
]
# Each profile's .env as `PUT /api/env` writes it (hermes_cli/web_routers/config_env.py, v0.23.4).
ENV = {p["name"]: {} for p in PROFILES}
if os.environ.get("FAKE_NTFY_OWN") in ENV:
    ENV[os.environ["FAKE_NTFY_OWN"]].update({"NTFY_SERVER_URL": "https://ntfy.example.org", "NTFY_TOPIC": "users-own-topic"})
ENV_LOCKED = os.environ.get("FAKE_ENV_LOCKED")
# Files received by `file.attach` (name, size, type), for `GET /fake/files`.
FILES = []
SLASH_OUT = {
    "help": "/new  /stop  /retry  /undo  /model  /compress  /usage  /status",
    "status": "session: live\nmodel: claude-haiku-5-5\nmessages: 4",
    "usage": "input 12,480 tokens\noutput 2,960 tokens\ncost $0.021",
    "model": "model: claude-haiku-5-5",
    "compress": "Context compressed: 18,200 -> 6,400 tokens",
}
# Photos queued per live session by `image.attach_bytes` until the next prompt.
ATTACHED = {}
TURNS = {}


# Korean canned content for screenshots: FAKE_LANG=ko python fake_hermes.py
if os.environ.get("FAKE_LANG") == "ko":
    PROFILES[1]["description"] = "도구 릴리스 감시와 웹 조사"
    PROFILES[2]["description"] = "공지·게시글 초안 작성"
    BOT_NAMES.update({"default": ("드보라", "드보라 · 종합 비서"), "research": ("누가", "누가 · 리서치"), "writer": ("에스라", "에스라 · 글쓰기"),
                      "dev": ("브살렐", "브살렐 · 개발"), "mail": ("뵈뵈", "뵈뵈 · 메일")})
    SESSIONS[:] = [
        {"id": "20261127_081204_a1", "title": "오늘의 IT 뉴스", "preview": "중요한 소식 3개를 출처와 함께", "started_at": now - 3600, "message_count": 34, "source": "telegram"},
        {"id": "20261127_070000_b2", "title": "아침 브리핑", "preview": "날씨, 일정, CI 상태", "started_at": now - 4 * 3600, "message_count": 2, "source": "cron"},
        {"id": "20261126_221500_c3", "title": "markleaf CI 불안정 해결", "preview": "계측 테스트가 왜 시간 초과될까?", "started_at": now - 26 * 3600, "message_count": 18, "source": "tui"},
    ]
    HISTORY.clear()
    HISTORY["20261126_221500_c3"] = [
        {"role": "user", "text": "계측 테스트가 왜 시간 초과될까?", "row_id": 1},
        {"role": "assistant", "text": "그 러너에서 에뮬레이터가 **KVM** 없이 부팅됩니다. 이렇게 켜세요:\n\n```yaml\n- name: Enable KVM\n  run: sudo udevadm trigger --name-match=kvm\n```", "row_id": 2},
    ]
    for j, n in zip(CRON, ["아침 브리핑", "GitHub CI 감시", "주간 이슈 정리"]):
        j["name"] = n
    CRON[1]["schedule_display"] = "30분마다"
    ANSWER_KO = """**hermes-a1** 상태를 확인했습니다.

1. 게이트웨이가 `running` 상태이고 프로필은 3개입니다.
2. 텔레그램 봇이 모두 연결돼 있습니다.
3. 자동화 하나가 실패 중입니다: *GitHub CI 감시*

```bash
hermes -p dev cron list
```

자세한 내용은 [Hermes 문서](https://hermes-agent.nousresearch.com/)를 참고하세요."""
else:
    ANSWER_KO = None

# A chat owned by another profile: like a real multi-profile server, `/api/sessions` without
# `profile` lists only the default profile's, and `/api/profiles/sessions` lists every profile's.
SESSIONS.insert(0, {"id": "20261129_101500_r1", "profile": "research",
                    "title": "Threads 링크 내용 확인" if ANSWER_KO else "Check a Threads link",
                    "preview": "https://www.threads.com/...", "started_at": now - 600, "message_count": 4, "source": "tui"})


def b64url(b: bytes) -> str:
    return base64.urlsafe_b64encode(b).rstrip(b"=").decode()


# FAKE_SESSION_TOKEN=xyz: act like a dashboard using the deployment session-token provider
# (bearer REST + /api/ws?token=). FAKE_PROXY_HEADER="Name: value": act like an access proxy that
# answers 403 HTML to any request without that header.
SESSION_TOKEN = os.environ.get("FAKE_SESSION_TOKEN")
PORT = int(os.environ.get("FAKE_PORT", "9119"))
STREAM_BURSTY = os.environ.get("FAKE_STREAM") == "bursty"
PROXY_HEADER = tuple(x.strip() for x in os.environ["FAKE_PROXY_HEADER"].split(":", 1)) if os.environ.get("FAKE_PROXY_HEADER") else None


def bearer_ok(req: web.Request) -> bool:
    auth = req.headers.get("Authorization", "")
    return auth.startswith("Bearer ") and (auth[7:] in tokens or (SESSION_TOKEN is not None and auth[7:] == SESSION_TOKEN))


@web.middleware
async def gate(req, handler):
    if PROXY_HEADER and req.headers.get(PROXY_HEADER[0]) != PROXY_HEADER[1]:
        return web.Response(status=403, content_type="text/html", text="<html><body>Blocked by access proxy</body></html>")
    open_paths = {"/api/status", "/api/auth/providers", "/auth/native/authorize", "/auth/password-login", "/auth/native/token", "/auth/native/refresh", "/login", "/api/ws",
                  "/api/plugins/kanban/events"}
    if req.path.startswith("/api/") and req.path not in open_paths and not bearer_ok(req):
        return web.json_response({"detail": "Not authenticated"}, status=401)
    return await handler(req)


async def providers(_):
    if SESSION_TOKEN:
        return web.json_response({"providers": [{"name": "session-token", "display_name": "Deployment Session Token", "supports_password": False}]})
    return web.json_response({"providers": [{"name": "basic", "display_name": "Username & Password", "supports_password": True}]})


async def authorize(req):
    q = req.query
    if q.get("code_challenge_method") != "S256":
        return web.json_response({"detail": "code_challenge_method must be S256"}, status=400)
    broker = secrets.token_urlsafe(16)
    pending[broker] = {"challenge": q["code_challenge"], "redirect": q["redirect_uri"], "state": q.get("state", "")}
    resp = web.HTTPFound("/login")
    resp.set_cookie("hermes_pkce", broker, httponly=True, path="/")
    raise resp


async def password_login(req):
    body = await req.json()
    if body.get("username") != USER or body.get("password") != PASSWORD:
        return web.json_response({"detail": "Invalid credentials"}, status=401)
    broker = req.cookies.get("hermes_pkce", "")
    p = pending.pop(broker, None)
    if not p:
        return web.json_response({"detail": "no native flow"}, status=400)
    code = secrets.token_urlsafe(16)
    codes[code] = p["challenge"]
    nxt = p["redirect"] + "?" + urllib.parse.urlencode({"code": code, "state": p["state"]})
    return web.json_response({"ok": True, "next": nxt})


def mint():
    at = secrets.token_urlsafe(24)
    tokens.add(at)
    return {"access_token": at, "refresh_token": "rt-" + secrets.token_urlsafe(16), "token_type": "Bearer",
            "expires_at": int(time.time()) + 3600, "provider": "basic", "user_id": USER}


async def native_token(req):
    body = await req.json()
    challenge = codes.pop(body.get("code", ""), None)
    if not challenge or b64url(hashlib.sha256(body.get("code_verifier", "").encode()).digest()) != challenge:
        return web.json_response({"detail": "Invalid or expired authorization code."}, status=400)
    return web.json_response(mint())


async def native_refresh(req):
    body = await req.json()
    if not str(body.get("refresh_token", "")).startswith("rt-"):
        return web.json_response({"error": "session_expired"}, status=401)
    return web.json_response(mint())


async def status(_):
    return web.json_response({"version": "0.23.4", "gateway_running": True, "gateway_state": "running", "gateway_platforms": {
        "telegram": {"state": "connected", "needs_attention": False},
        "dev:telegram": {"state": "connected", "needs_attention": False},
        "api_server": {"state": "connected", "needs_attention": False},
        "discord": {"state": "disconnected", "needs_attention": True}}})


for p_ in PROFILES:
    p_["display_name"], p_["bot_title"] = BOT_NAMES[p_["name"]]
# A cron run of the dev bot a little while ago, so its conversation has something to continue.
SESSIONS.insert(0, {"id": "cron_a1b2c3d4e5f6_0", "profile": "dev", "title": "GitHub CI 감시 · Nov 30 11:00" if ANSWER_KO else "GitHub CI watch · Nov 30 11:00",
                    "preview": "[IMPORTANT: You are running as a scheduled cron job...", "started_at": now - 1800, "message_count": 4, "source": "cron"})

ALERT_DIR = os.environ.get("FAKE_ALERTS", "/opt/alerts").rstrip("/")
ALERTS = {}  # file name -> text, as scripts/notify-telegram.sh writes it


def add_alert(profile, text, at=None):
    t = time.localtime(at or time.time())
    name = time.strftime("alerts-%Y-%m-%d.log", t)
    tag = f" [{profile}]" if profile and profile != "default" else ""
    entry = "=== %s%s\n%s\n\n" % (time.strftime("%Y-%m-%d %H:%M:%S KST", t), tag, text)
    ALERTS[name] = ALERTS.get(name, "") + entry


add_alert("mail", "[개발] [GitHub] 새 토큰이 만들어졌습니다" if ANSWER_KO else "[dev] [GitHub] A new token was created", now - 5400)


async def fs_list(req):
    if req.query.get("path", "").rstrip("/") != ALERT_DIR:
        return web.json_response({"entries": [], "error": "ENOENT"})
    return web.json_response({"entries": [{"name": n, "path": f"{ALERT_DIR}/{n}", "isDirectory": False} for n in sorted(ALERTS)]})


async def fs_read_text(req):
    path = req.query.get("path", "")
    name = path.rsplit("/", 1)[-1]
    if path.rsplit("/", 1)[0] != ALERT_DIR or name not in ALERTS:
        return web.json_response({"detail": "Not found"}, status=404)
    text = ALERTS[name]
    return web.json_response({"binary": False, "byteSize": len(text.encode()), "language": "text", "mimeType": "text/plain", "path": path, "text": text, "truncated": False})


async def fake_alert(req):
    # Test helper (not a Hermes route): append to today's alert log like notify-telegram.sh does.
    add_alert(req.query.get("profile") or "default", req.query.get("text") or "test alert")
    return web.json_response({"ok": True})


async def profiles(_):
    return web.json_response({"profiles": PROFILES})


FILLER = [{"id": "20261101_%06d_f%d" % (i, i), "title": "Older chat %d" % (i + 1), "preview": "", "started_at": now - (30 + i) * 3600,
           "last_active": now - (30 + i) * 3600, "message_count": 2, "source": "telegram"} for i in range(int(os.environ.get("FAKE_EXTRA_SESSIONS", "0")))]


def owner(s_):
    return s_.get("profile", "default")


def tagged(rows):
    return [{**s_, "profile": owner(s_)} for s_ in rows]


def shelf(req, rows):
    # hermes_cli/web_routers/sessions.py `archived`: exclude (default) / only / include.
    which = req.query.get("archived", "exclude")
    return [s_ for s_ in rows if which == "include" or bool(s_.get("archived")) == (which == "only")]


async def model_options(req):
    # hermes_cli/web_routers/models.py: the providers signed in to and their models, as the picker lists them.
    return web.json_response({"model": MODEL["value"], "provider": "anthropic", "providers": [
        {"slug": "anthropic", "name": "Anthropic", "is_current": True, "models": ["claude-sonnet-5-5", "claude-haiku-5-5", "claude-opus-5-5"]},
        {"slug": "openrouter", "name": "OpenRouter", "is_current": False, "models": ["anthropic/claude-sonnet-5-5", "google/gemini-3-pro"]}]})


MODEL = {"value": "claude-sonnet-5-5", "reasoning": "medium"}


async def sessions(req):
    # No `profile` = the profile the server process runs as (default), as in hermes_cli/web_routers/sessions.py.
    profile = req.query.get("profile") or "default"
    q = req.query.get("q", "").lower()
    if q:
        return web.json_response({"results": tagged([s for s in SESSIONS if owner(s) == profile and q in (s["title"] + s["preview"]).lower()])})
    # Same paging contract as hermes_cli/web_routers/sessions.py (limit <= 100, offset, total).
    rows = shelf(req, tagged([s for s in SESSIONS if owner(s) == profile] + (FILLER if profile == "default" else [])))
    limit, offset = min(int(req.query.get("limit", "20")), 100), int(req.query.get("offset", "0"))
    return web.json_response({"sessions": rows[offset:offset + limit], "total": len(rows), "limit": limit, "offset": offset})


async def profiles_sessions(req):
    # hermes_cli/web_routers/profiles.py: every profile's sessions, tagged with their owner, newest first.
    rows = shelf(req, sorted(tagged(SESSIONS + FILLER), key=lambda s_: s_.get("last_active") or s_["started_at"], reverse=True))
    limit, offset = min(int(req.query.get("limit", "20")), 500), int(req.query.get("offset", "0"))
    return web.json_response({"sessions": rows[offset:offset + limit], "total": len(rows), "limit": limit, "offset": offset, "errors": []})


async def cron_jobs(_):
    return web.json_response(CRON)


# The cronjob tool's editable fields (hermes_cli/web_routers/cron.py _DASHBOARD_UPDATABLE_FIELDS, abridged).
CRON_UPDATABLE = {"name", "prompt", "schedule", "deliver", "failure_deliver", "enabled"}


async def cron_update(req):
    job = next((j for j in CRON if j["id"] == req.match_info["id"]), None)
    if not job:
        return web.json_response({"detail": "Job not found"}, status=404)
    updates = (await req.json()).get("updates")
    if not isinstance(updates, dict):
        return web.json_response({"detail": "updates must be an object"}, status=422)
    bad = sorted(set(updates) - CRON_UPDATABLE)
    if bad:
        return web.json_response({"detail": "Cron job field(s) cannot be updated: " + ", ".join(bad)}, status=400)
    if "deliver" in updates:
        # cron/job_args.py _normalize_deliver_param, then `or "local"`.
        d = updates["deliver"]
        d = ",".join(x.strip() for x in d if str(x).strip()) if isinstance(d, list) else str(d or "").strip()
        updates["deliver"] = d or "local"
    job.update(updates)
    return web.json_response(job)


def env_profile(req, body=None):
    name = (body or {}).get("profile") or req.query.get("profile") or "default"
    return name if name in ENV else None


async def env_get(req):
    profile = env_profile(req)
    if profile is None:
        return web.json_response({"detail": "Profile not found"}, status=404)
    # Every catalog key is listed with is_set; NTFY_* come from the ntfy plugin manifest.
    keys = {"OPENROUTER_API_KEY", "NTFY_TOPIC", "NTFY_SERVER_URL", "NTFY_TOKEN"} | set(ENV[profile])
    return web.json_response({k: {"is_set": bool(ENV[profile].get(k)), "redacted_value": ("..." + ENV[profile][k][-2:]) if ENV[profile].get(k) else None}
                              for k in sorted(keys)})


async def env_put(req):
    body = await req.json()
    profile, key = env_profile(req, body), str(body.get("key", ""))
    if profile is None:
        return web.json_response({"detail": "Profile not found"}, status=404)
    if not key.replace("_", "").isalnum() or key[:1].isdigit():
        return web.json_response({"detail": f"Invalid environment variable name: {key!r}"}, status=400)
    if key == ENV_LOCKED:
        return web.json_response({"detail": f"{key} is managed by your administrator and cannot be changed here."}, status=400)
    ENV[profile][key] = str(body.get("value", "")).replace(chr(10), "")
    return web.json_response({"ok": True, "key": key})


async def env_delete(req):
    body = await req.json()
    profile, key = env_profile(req, body), str(body.get("key", ""))
    if profile is None:
        return web.json_response({"detail": "Profile not found"}, status=404)
    if key not in ENV[profile]:
        return web.json_response({"detail": f"{key} not found in .env"}, status=404)
    del ENV[profile][key]
    return web.json_response({"ok": True, "key": key, "removed": True, "found": True})


MEDIA_HOME = "/home/hermes/.hermes"


async def media(req):
    # hermes_cli/web_routers/files.py: pictures under the Hermes home's images/screenshots/cache only.
    path = req.query.get("path", "")
    if not any(path.startswith(MEDIA_HOME + "/" + d + "/") for d in ("images", "screenshots", "cache")):
        return web.json_response({"detail": "Path not allowed"}, status=403)
    if path.rsplit(".", 1)[-1].lower() not in ("png", "jpg", "jpeg", "gif", "webp", "bmp"):
        return web.json_response({"detail": "Unsupported media type"}, status=415)
    return web.json_response({"data_url": "data:image/png;base64," + base64.b64encode(solid_png(46, 125, 107, 240)).decode()})


async def fake_files(_):
    return web.json_response({"files": FILES})


async def audio_transcribe(req):
    body = await req.json()
    if not str(body.get("data_url", "")).startswith("data:audio/"):
        return web.json_response({"detail": "Invalid audio payload"}, status=400)
    return web.json_response({"ok": True, "transcript": "내일 일정 알려줘" if ANSWER_KO else "what is on my schedule tomorrow", "provider": "fake"})


PROMPTS = []


async def fake_prompts(_):
    return web.json_response(PROMPTS)


async def fake_ntfy(_):
    return web.json_response({"env": {p: {k: v for k, v in e.items() if k.startswith("NTFY_")} for p, e in ENV.items()},
                              "deliver": {j["id"]: [j["profile_name"], j.get("deliver")] for j in CRON}})


async def fake_cron(req):
    job = {"id": secrets.token_hex(6), "name": req.query.get("name") or "New job", "schedule_display": "0 8 * * *", "enabled": True,
           "paused_at": None, "profile_name": req.query.get("profile") or "default", "last_status": None, "last_run_at": None,
           "next_run_at": None, "last_error": None, "prompt": "...", "deliver": req.query.get("deliver") or "telegram"}
    CRON.append(job)
    return web.json_response(job)


async def cron_action(req):
    job = next((j for j in CRON if j["id"] == req.match_info["id"]), None)
    if not job:
        return web.json_response({"detail": "not found"}, status=404)
    action = req.match_info["action"]
    if action == "pause":
        job["paused_at"] = "2026-11-28T01:00:00+09:00"
    elif action == "resume":
        job["paused_at"] = None
    elif action == "trigger":
        # Finishes at once (a real run takes a while): the next background check reports it.
        job["last_run_at"] = time.strftime("%Y-%m-%dT%H:%M:%S%z")
        job["last_status"], job["last_error"] = "ok", None
        if job["id"] == CI_ID:
            # A monitor job, as on hermes-a1: fires cycle through a new failure (an agent run with a
            # session), an unchanged tick as older Hermes lists it (only its output doc), and the same
            # tick as current Hermes lists it (an empty session ended "cron_suppressed").
            CI_FIRES.append((("session", "doc", "suppressed")[len(CI_FIRES) % 3], time.time()))
    return web.json_response({"ok": True})


async def ws_ticket(_):
    t = secrets.token_urlsafe(16)
    tickets.add(t)
    return web.json_response({"ticket": t, "ttl_seconds": 30})


ANSWER = """Here is what I found on **hermes-a1**:

1. The gateway is `running` with 3 profiles.
2. Telegram bots are connected.
3. One automation is failing: *GitHub CI watch*.

```bash
hermes -p dev cron list
```

See [the Hermes docs](https://hermes-agent.nousresearch.com/) for more."""


def answer_text():
    return ANSWER_KO or ANSWER


async def gateway_ws(req):
    by_token = SESSION_TOKEN is not None and req.query.get("token") == SESSION_TOKEN
    if not by_token and req.query.get("ticket") not in tickets:
        return web.Response(status=403)
    tickets.discard(req.query.get("ticket"))
    ws = web.WebSocketResponse()
    await ws.prepare(req)
    answers = {}

    async def send(obj):
        await ws.send_str(json.dumps(obj))

    async def event(t, sid, payload=None):
        await send({"jsonrpc": "2.0", "method": "event", "params": {"type": t, "session_id": sid, **({"payload": payload} if payload is not None else {})}})

    async def run_turn(sid, text):
        # One turn at a time per session: a prompt sent during a turn runs after it (busy_input_mode "queue").
        async with TURNS.setdefault(sid, asyncio.Lock()):
            await one_turn(sid, text)

    async def one_turn(sid, text):
        turn = secrets.token_hex(8)
        await event("message.start", sid, {"turn_id": turn})
        await event("session.title", sid, {"title": text[:40]})
        await event("thinking.delta", sid, {"text": "(¬_¬) cogitating..."})
        await asyncio.sleep(0.8)
        if "rm " in text or "delete" in text.lower() or "삭제" in text or "지워" in text or "자동화" in text:
            rid = "srq-" + secrets.token_hex(6)
            fut = asyncio.get_running_loop().create_future()
            answers[rid] = fut
            await send({"jsonrpc": "2.0", "id": rid, "method": "approval", "params": {
                "session_id": sid, "command": "hermes -p dev cron run a1b2c3d4e5f6" if "자동화" in text else "rm -rf ~/projects/tmp-build", "description": ("실패한 크론 작업 다시 실행" if "자동화" in text else "빌드 디렉터리 삭제") if ANSWER_KO else "Delete a build directory",
                "choices": ["once", "session", "always", "deny"], "request_id": rid}})
            choice = (await fut).get("choice", "deny")
            reply = (("GitHub CI 감시를 다시 실행했습니다. 이번에는 성공했습니다." if "자동화" in text else "디렉터리를 지웠습니다.") if choice != "deny" else "알겠습니다. 그대로 두었습니다.") if ANSWER_KO else ("Deleted the directory." if choice != "deny" else "Okay, I left it alone.")
            await event("message.delta", sid, {"text": reply, "turn_id": turn})
            await event("message.complete", sid, {"text": reply, "status": "complete"})
            return
        if "ask" in text.lower() or "질문" in text:
            rid = "srq-" + secrets.token_hex(6)
            fut = asyncio.get_running_loop().create_future()
            answers[rid] = fut
            await send({"jsonrpc": "2.0", "id": rid, "method": "clarify", "params": {"session_id": sid, "questions": [
                {"qid": "q0", "question": "Which branch should I deploy?", "choices": ["main (Recommended)", "dev"]},
                {"qid": "q1", "question": "Notify which channels?", "choices": ["Telegram", "Threads"], "multi_select": True},
                {"qid": "q2", "question": "Anything to add to the notes?"}]}})
            got = (await fut).get("answers")
            reply = ("You answered: " + json.dumps(got, ensure_ascii=False)) if got else "Okay, I'll decide myself."
            await event("message.delta", sid, {"text": reply, "turn_id": turn})
            await event("message.complete", sid, {"text": reply, "status": "complete"})
            return
        if "picture" in text.lower() or "사진 보여" in text:
            # A file to deliver is a MEDIA: marker in the text; only the messaging platforms turn it into an upload.
            reply = ("차트를 만들었습니다.\n\nMEDIA:" if ANSWER_KO else "Here is the chart.\n\nMEDIA:") + MEDIA_HOME + "/cache/chart.png\nMEDIA:" + MEDIA_HOME + "/cache/report.pdf"
            await event("message.delta", sid, {"text": reply, "turn_id": turn})
            await event("message.complete", sid, {"text": reply, "status": "complete"})
            return
        await event("tool.start", sid, {"tool_id": "t1", "name": "terminal", "preview": "hermes status"})
        await asyncio.sleep(0.6)
        await event("tool.complete", sid, {"tool_id": "t1", "name": "terminal", "summary": "ok"})
        text_out = answer_text()
        size, pause = (48, 0.5) if STREAM_BURSTY else (12, 0.03)
        for i in range(0, len(text_out), size):
            await event("message.delta", sid, {"text": text_out[i:i + size], "turn_id": turn})
            await asyncio.sleep(pause)
        await event("message.complete", sid, {"text": text_out, "status": "complete"})

    await event("gateway.ready", "", {"skin": {"name": "default"}})
    async for msg in ws:
        if msg.type != WSMsgType.TEXT:
            continue
        m = json.loads(msg.data)
        if "method" not in m and m.get("id") in answers:
            answers.pop(m["id"]).set_result(m.get("result") or {})
            continue
        mid, method, p = m.get("id"), m.get("method"), m.get("params", {})
        if method == "client.capabilities":
            await send({"jsonrpc": "2.0", "id": mid, "result": {"server_requests": ["approval"]}})
        elif method == "session.create":
            await send({"jsonrpc": "2.0", "id": mid, "result": {"session_id": secrets.token_hex(4), "stored_session_id": "20261128_" + secrets.token_hex(3),
                                                                 "messages": [], "info": {"model": "claude-haiku-5-5", "profile_name": p.get("profile") or "default"}}})
        elif method == "session.resume":
            sid = p.get("session_id")
            # A cron run resumes with its prompt and answer, as a real gateway's stored transcript does.
            msgs = HISTORY.get(sid) or ([{"role": "user", "text": "[IMPORTANT: You are running as a scheduled cron job...]", "row_id": 1},
                                         {"role": "assistant", "text": "🔴 CI 실패\n\n- markleaf | Android CI | main — 계측 테스트 시간 초과" if ANSWER_KO else "🔴 CI failed\n\n- markleaf | Android CI | main", "row_id": 2}]
                                        if sid and sid.startswith("cron_") else [])
            await send({"jsonrpc": "2.0", "id": mid, "result": {"session_id": secrets.token_hex(4), "resumed": sid, "messages": msgs,
                                                                 "info": {"model": "claude-sonnet-5-5", "profile_name": "default"}, "running": False}})
        elif method == "image.attach_bytes":
            raw = base64.b64decode(p.get("content_base64") or "", validate=True)
            ATTACHED.setdefault(p.get("session_id"), []).append(len(raw))
            await send({"jsonrpc": "2.0", "id": mid, "result": {"attached": True, "count": len(ATTACHED[p.get("session_id")]), "bytes": len(raw),
                                                                 "text": "[User attached image: upload_%d.jpg]" % len(raw)}})
        elif method == "file.attach":
            # tui_gateway/methods_prompt.py: the file lands in the session's workspace and the prompt names it.
            head, _, data = (p.get("data_url") or "").partition(",")
            raw = base64.b64decode(data, validate=True)
            name = os.path.basename(p.get("name") or "file")
            FILES.append({"name": name, "bytes": len(raw), "mime": head[5:].split(";")[0]})
            await send({"jsonrpc": "2.0", "id": mid, "result": {"attached": True, "name": name, "path": "/workspace/uploads/" + name,
                                                                 "ref_path": "uploads/" + name, "ref_text": "@file:uploads/" + name, "uploaded": True}})
        elif method == "config.get":
            # tui_gateway/methods_config.py: only the key the app reads.
            if p.get("key") == "reasoning":
                await send({"jsonrpc": "2.0", "id": mid, "result": {"value": MODEL["reasoning"], "display": "show"}})
            else:
                await send({"jsonrpc": "2.0", "id": mid, "error": {"code": 4002, "message": "unknown config key: " + str(p.get("key"))}})
        elif method == "config.set":
            # tui_gateway/methods_config_set.py: session-scoped model and reasoning. An opus pick asks to confirm first.
            key, value = p.get("key"), str(p.get("value") or "")
            if key == "reasoning":
                if value not in ("none", "minimal", "low", "medium", "high", "xhigh", "max", "ultra"):
                    await send({"jsonrpc": "2.0", "id": mid, "error": {"code": 4002, "message": "unknown reasoning value: " + value}})
                else:
                    MODEL["reasoning"] = value
                    await send({"jsonrpc": "2.0", "id": mid, "result": {"key": key, "value": value}})
            elif key == "model":
                name = value.split(" --provider ")[0].strip()
                if "opus" in name and not p.get("confirm_expensive_model"):
                    await send({"jsonrpc": "2.0", "id": mid, "result": {"key": key, "value": MODEL["value"], "warning": "", "confirm_required": True,
                                                                       "confirm_message": name + " costs about five times as much per token. Switch anyway?"}})
                else:
                    MODEL["value"] = name
                    await send({"jsonrpc": "2.0", "id": mid, "result": {"key": key, "value": name, "warning": "", "confirm_required": False, "scope": "session"}})
                    await send({"jsonrpc": "2.0", "method": "event", "params": {"type": "session.info", "session_id": p.get("session_id"), "payload": {"model": name}}})
            else:
                await send({"jsonrpc": "2.0", "id": mid, "error": {"code": 4002, "message": "unknown config key: " + str(key)}})
        elif method == "slash.exec":
            # tui_gateway/methods_tools.py: text for most commands; some must go through command.dispatch (4018).
            word = (p.get("command") or "").strip().lstrip("/").split(" ")[0].lower()
            if word in ("retry", "undo"):
                await send({"jsonrpc": "2.0", "id": mid, "error": {"code": 4018, "message": "use command.dispatch"}})
            elif word in SLASH_OUT:
                await send({"jsonrpc": "2.0", "id": mid, "result": {"output": SLASH_OUT[word]}})
            else:
                await send({"jsonrpc": "2.0", "id": mid, "error": {"code": 4004, "message": "unknown command: /" + word}})
        elif method == "command.dispatch":
            last = PROMPTS[-1] if PROMPTS else "hello"
            if p.get("name") == "retry":
                await send({"jsonrpc": "2.0", "id": mid, "result": {"type": "send", "message": last}})
            elif p.get("name") == "undo":
                await send({"jsonrpc": "2.0", "id": mid, "result": {"type": "prefill", "message": last, "notice": "Took back the last exchange."}})
            else:
                await send({"jsonrpc": "2.0", "id": mid, "error": {"code": 4018, "message": "not a quick/plugin/skill command: " + str(p.get("name"))}})
        elif method == "prompt.submit":
            if os.environ.get("FAKE_BUSY_REFUSES") and p["session_id"] in TURNS and TURNS[p["session_id"]].locked():
                # An older Hermes: no message while a turn runs.
                await send({"jsonrpc": "2.0", "id": mid, "error": {"code": 4009, "message": "session busy"}})
                continue
            queued = p["session_id"] in TURNS and TURNS[p["session_id"]].locked()
            await send({"jsonrpc": "2.0", "id": mid, "result": {"status": "queued" if queued else "streaming"}})
            sent = ATTACHED.pop(p["session_id"], [])
            PROMPTS.append(p.get("text", ""))
            # A reply's quoted message must not steer the canned answer ("ask", "rm " inside the quote).
            p["text"] = re.sub(r'^\[Replying to.*?: ".*?"]\n\n', "", p.get("text", ""), flags=re.S)
            asyncio.create_task(run_turn(p["session_id"], p.get("text", "") + ((" [%d photo(s), %d bytes]" % (len(sent), sum(sent))) if sent else "")))
        elif method == "profiles.get_asset":
            # Two bots have a picture (a flat-colour PNG), the others none, as on a real server;
            # one set from the app (profiles.set_asset) replaces it.
            name = p.get("name")
            if name in UPLOADED:
                blob, mime = UPLOADED[name]
                res = {"found": True, "mime": mime, "data": "data:%s;base64,%s" % (mime, base64.b64encode(blob).decode())}
            else:
                rgb = AVATARS.get(name)
                res = {"found": False} if rgb is None else {"found": True, "mime": "image/png", "data": "data:image/png;base64," + base64.b64encode(solid_png(*rgb)).decode()}
            await send({"jsonrpc": "2.0", "id": mid, "result": res})
        elif method == "profiles.set_asset":
            name = p.get("name")
            if p.get("clear"):
                UPLOADED.pop(name, None); AVATARS.pop(name, None)
                await send({"jsonrpc": "2.0", "id": mid, "result": {"ok": True, "asset": "avatar", "size": 0, "removed": 1}})
            else:
                m = re.match(r"^data:(image/(?:png|jpeg|webp));base64,(.*)$", p.get("data") or "", re.S)
                blob = base64.b64decode(m.group(2) if m else (p.get("data") or ""))
                UPLOADED[name] = (blob, m.group(1) if m else "image/jpeg")
                await send({"jsonrpc": "2.0", "id": mid, "result": {"ok": True, "asset": "avatar", "size": len(blob)}})
        elif method in ("session.interrupt", "session.close"):
            await send({"jsonrpc": "2.0", "id": mid, "result": {"ok": True}})
        else:
            await send({"jsonrpc": "2.0", "id": mid, "error": {"code": -32601, "message": "unknown method"}})
    return ws


# ── management routes (Manage tab) ──────────────────────────────────────────────
PAIRING = {"pending": [{"platform": "telegram", "request_id": "req-7f3a", "user_id": "551203", "user_name": "minji", "age_minutes": 4}],
           "approved": [{"platform": "telegram", "user_id": "100200", "user_name": "jeiel"}]}
SKILLS = [
    {"name": "web-research", "description": "Search the web and summarize sources", "category": "research", "locked": False, "enabled": True, "usage": 42},
    {"name": "github-ci", "description": "Inspect failing GitHub Actions runs", "category": "devops", "locked": False, "enabled": True, "usage": 17},
    {"name": "threads-publish", "description": "Draft and publish Threads posts", "category": "writing", "locked": False, "enabled": False, "usage": 3},
    {"name": "hermes-agent", "description": "Use and configure Hermes itself", "category": "core", "locked": True, "enabled": True, "usage": 7},
]
MCP = [{"name": "searxng", "enabled": True, "url": "http://searxng:8080/mcp"}, {"name": "filesystem", "enabled": False, "command": "npx @modelcontextprotocol/server-filesystem /opt/workspace"}]


async def usage(req):
    days = int(req.query.get("days", "7"))
    daily = [{"day": "2026-11-%02d" % (28 - i), "input_tokens": 900 + i * 37 % 500, "output_tokens": 4000 + (i * 977) % 9000,
              "estimated_cost": round(0.05 + ((i * 13) % 20) / 100, 2), "sessions": 3 + i % 5} for i in range(days)][::-1]
    return web.json_response({"daily": daily, "by_model": [
        {"model": "claude-sonnet-5-5", "input_tokens": 8000, "output_tokens": 52000, "estimated_cost": 0.82, "sessions": 21},
        {"model": "claude-haiku-5-5", "input_tokens": 3000, "output_tokens": 15000, "estimated_cost": 0.19, "sessions": 26}],
        "totals": {"total_input": 11000, "total_output": 67000, "total_cache_read": 2289303, "total_estimated_cost": 1.01,
                   "total_actual_cost": 0, "total_sessions": 47, "total_api_calls": 104}, "period_days": days})


async def system_stats(_):
    return web.json_response({"os": "Linux", "os_release": "7.0.0-oracle", "arch": "aarch64", "hermes_version": "0.23.4", "cpu_count": 2,
        "memory": {"total": 12504403968, "used": 2333655040}, "disk": {"total": 47321268224, "used": 26132000768},
        "cpu_percent": 12.5, "load_avg": [0.31], "uptime_seconds": 299662})


async def update_check(_):
    return web.json_response({"current_version": "0.23.4", "update_available": False, "message": "Hermes updates are managed outside this container."})


async def gateway_restart(_):
    return web.json_response({"ok": True, "pid": 1234, "name": "gateway-restart"})


async def platforms(_):
    return web.json_response({"platforms": [
        {"id": "telegram", "name": "Telegram", "enabled": True, "configured": True, "state": "connected", "error_message": None},
        {"id": "discord", "name": "Discord", "enabled": True, "configured": True, "state": "error", "error_message": "401 Unauthorized: token was reset"},
        {"id": "slack", "name": "Slack", "enabled": False, "configured": False, "state": "disabled", "error_message": None}]})


async def pairing(_):
    return web.json_response(PAIRING)


async def pairing_approve(req):
    body = await req.json()
    r = next((x for x in PAIRING["pending"] if x["request_id"] == body.get("request_id")), None)
    if not r:
        return web.json_response({"detail": "not found"}, status=404)
    PAIRING["pending"].remove(r)
    PAIRING["approved"].append({"platform": r["platform"], "user_id": r["user_id"], "user_name": r["user_name"]})
    return web.json_response({"ok": True})


async def pairing_revoke(req):
    body = await req.json()
    PAIRING["approved"][:] = [u for u in PAIRING["approved"] if u["user_id"] != body.get("user_id")]
    return web.json_response({"ok": True})


async def skills(_):
    return web.json_response(SKILLS)


async def skill_toggle(req):
    body = await req.json()
    for sk in SKILLS:
        if sk["name"] == body["name"]:
            sk["enabled"] = body["enabled"]
    return web.json_response({"ok": True})


async def mcp_servers(_):
    return web.json_response({"servers": MCP})


async def mcp_enabled(req):
    body = await req.json()
    for m in MCP:
        if m["name"] == req.match_info["name"]:
            m["enabled"] = body["enabled"]
    return web.json_response({"ok": True})


async def logs(req):
    lvl = req.query.get("level")
    lines = [
        "2026-11-28 01:30:00,101 INFO gateway.run: telegram connected",
        "2026-11-28 01:30:12,442 INFO agent.loop: session 20261128_0130 started (claude-haiku-5-5)",
        "2026-11-28 01:31:02,019 WARNING tools.web: search backend slow (2.4s)",
        "2026-11-28 01:32:40,877 ERROR gateway.discord: 401 Unauthorized: token was reset",
        "2026-11-28 01:33:05,300 INFO cron.scheduler: next run 'Morning briefing' at 07:30",
    ]
    if lvl:
        lines = [l for l in lines if f" {lvl} " in l]
    return web.json_response({"file": req.query.get("file", "agent"), "lines": lines})


async def session_patch(req):
    # The owning profile comes in the body; without it the server looks in its own (default) store.
    body = await req.json()
    hit = next((s_ for s_ in SESSIONS if s_["id"] == req.match_info["id"] and owner(s_) == (body.get("profile") or "default")), None)
    if not hit:
        return web.json_response({"detail": "not_found"}, status=404)
    hit["title"] = body.get("title", hit["title"])
    # The same route sets the sidebar flags (pinned, archived).
    for flag in ("pinned", "archived"):
        if body.get(flag) is not None:
            hit[flag] = bool(body[flag])
    return web.json_response({"ok": True})


async def session_delete(req):
    profile = req.query.get("profile") or "default"
    SESSIONS[:] = [s_ for s_ in SESSIONS if not (s_["id"] == req.match_info["id"] and owner(s_) == profile)]
    return web.json_response({"ok": True})


async def session_messages(req):
    # A cron run's transcript: the prompt, a tool step, then the final answer (newest last).
    ko = bool(ANSWER_KO)
    if req.match_info["id"].startswith(f"cron_{CI_ID}_"):
        answer = ("🔴 CI 실패\n\n- markleaf | Android CI | main — 계측 테스트 시간 초과(KVM 없음)\n- caduceus | release | v0.4.2 — 서명 키 비밀값 없음" if ko
                  else "🔴 CI failed\n\n- markleaf | Android CI | main — instrumented tests timed out (no KVM)\n- caduceus | release | v0.4.2 — signing key secret missing")
        return web.json_response({"session_id": req.match_info["id"], "messages": [
            {"id": 1, "role": "user", "content": "..."}, {"id": 2, "role": "assistant", "content": answer}]})
    sid = req.match_info["id"]
    convo = next((s_ for s_ in SESSIONS if s_["id"] == sid and s_["source"] != "cron"), None)
    if convo is not None:
        # A chat: its stored history, else a short exchange, with timestamps as v0.23.4 rows carry them.
        rows = HISTORY.get(sid) or [{"role": "user", "text": convo["preview"] or convo["title"]},
                                    {"role": "assistant", "text": "네, 확인했습니다." if ko else "Sure, done."}]
        return web.json_response({"session_id": sid, "messages": [
            {"id": i + 1, "role": r["role"], "content": r["text"], "timestamp": convo["started_at"] + i * 30} for i, r in enumerate(rows)]})
    answer = ("## 아침 브리핑\n\n- 날씨: 맑음, 최고 **12도**\n- 일정: 10시 팀 회의\n- CI: markleaf `main` 통과" if ko
              else "## Morning briefing\n\n- Weather: sunny, high **12°C**\n- Calendar: team meeting at 10\n- CI: markleaf `main` passing")
    return web.json_response({"session_id": req.match_info["id"], "messages": [
        {"id": 1, "role": "user", "content": "..."},
        {"id": 2, "role": "assistant", "content": "", "tool_calls": [{"id": "t1"}]},
        {"id": 3, "role": "tool", "content": "{}"},
        {"id": 4, "role": "assistant", "content": answer}]})


CI_ID = "a1b2c3d4e5f6"
CI_FIRES = []  # (kind, started_at), oldest first


def ci_runs():
    rows = []
    for n, (kind, t) in reversed(list(enumerate(CI_FIRES))):
        if kind == "session":
            rows.append({"id": f"cron_{CI_ID}_{n}", "source": "cron", "started_at": t, "end_reason": "completed", "message_count": 4})
        elif kind == "suppressed":
            # cron/scheduler_session_cleanup._end_suppressed_cron_session: the session wins over the doc.
            title = f"{CRON[1]['name']} · {time.strftime('%b %d %H:%M', time.localtime(t))}"
            rows.append({"id": f"local-{CI_ID}{n:04d}", "source": "cron", "title": title, "preview": "",
                         "started_at": t, "ended_at": t, "end_reason": "cron_suppressed", "message_count": 0})
        else:
            # Hermes v0.23.4 cron/scheduler._apply_monitor_gate doc, as the runs list previews it (180 chars, one line).
            when = time.strftime("%Y-%m-%d %H:%M:%S", time.localtime(t))
            preview = f"# Cron Job: {CRON[1]['name']} **Job ID:** {CI_ID} **Run Time:** {when} **Mode:** monitor **Status:** no_change (agent run suppressed)"
            rows.append({"id": f"cron_output:{CI_ID}:{n}", "source": "cron_output", "title": preview, "preview": preview,
                         "started_at": t, "ended_at": t, "message_count": 0})
    return rows


async def cron_runs(req):
    if req.match_info["id"] == CI_ID:
        return web.json_response({"runs": ci_runs(), "limit": 20})
    if req.match_info["id"] == CRON[2]["id"]:
        # A script-only (no_agent) run: no session, only its output doc.
        preview = (f"# Cron Job: {CRON[2]['name']} **Job ID:** {CRON[2]['id']} **Run Time:** 2026-11-17 09:00:00 "
                   "**Mode:** no_agent (script) --- open issues: 42, untouched for 30+ days: 7")
        return web.json_response({"runs": [{"id": f"cron_output:{CRON[2]['id']}:2026-11-17_09-00-00", "source": "cron_output",
                                            "title": preview, "preview": preview, "started_at": now - 13 * 86400, "message_count": 0}]})
    return web.json_response({"runs": [
        {"id": "20261128_073000_r1", "started_at": now - 2 * 3600, "end_reason": "completed", "message_count": 2},
        {"id": "20261127_073000_r0", "started_at": now - 26 * 3600, "end_reason": "completed", "message_count": 2}]})


MANAGE_ROUTES = [
    ("GET", "/api/analytics/usage", usage), ("GET", "/api/system/stats", system_stats), ("GET", "/api/hermes/update/check", update_check),
    ("POST", "/api/gateway/restart", gateway_restart), ("GET", "/api/messaging/platforms", platforms), ("GET", "/api/pairing", pairing),
    ("POST", "/api/pairing/approve", pairing_approve), ("POST", "/api/pairing/revoke", pairing_revoke), ("GET", "/api/skills", skills),
    ("PUT", "/api/skills/toggle", skill_toggle), ("GET", "/api/mcp/servers", mcp_servers), ("PUT", "/api/mcp/servers/{name}/enabled", mcp_enabled),
    ("GET", "/api/logs", logs), ("PATCH", "/api/sessions/{id}", session_patch), ("DELETE", "/api/sessions/{id}", session_delete),
    ("GET", "/api/cron/jobs/{id}/runs", cron_runs), ("GET", "/api/sessions/{id}/messages", session_messages),
    ("PUT", "/api/cron/jobs/{id}", cron_update), ("GET", "/api/env", env_get), ("PUT", "/api/env", env_put),
    ("DELETE", "/api/env", env_delete), ("POST", "/api/audio/transcribe", audio_transcribe), ("GET", "/api/media", media), ("GET", "/api/model/options", model_options), ("GET", "/fake/files", fake_files), ("GET", "/fake/ntfy", fake_ntfy), ("GET", "/fake/prompts", fake_prompts), ("POST", "/fake/cron", fake_cron),
]


async def start_ssh(port: int):
    import asyncssh

    class Server(asyncssh.SSHServer):
        def begin_auth(self, username):
            return True

        def password_auth_supported(self):
            return True

        def validate_password(self, username, password):
            return username == SSH_USER and password == SSH_PASSWORD

        def connection_requested(self, dest_host, dest_port, orig_host, orig_port):
            return (dest_host, dest_port) == ("127.0.0.1", PORT)

    key = asyncssh.generate_private_key("ssh-ed25519")
    await asyncssh.create_server(Server, "127.0.0.1", port, server_host_keys=[key])
    print(f"ssh on 127.0.0.1:{port} (forwards only to 127.0.0.1:{PORT})")


def app():
    a = web.Application(middlewares=[gate])
    a.add_routes([
        web.get("/api/auth/providers", providers), web.get("/auth/native/authorize", authorize),
        web.get("/login", lambda r: web.Response(text="login form")),
        web.post("/auth/password-login", password_login), web.post("/auth/native/token", native_token),
        web.post("/auth/native/refresh", native_refresh), web.get("/api/status", status), web.get("/api/profiles", profiles),
        web.get("/api/sessions", sessions), web.get("/api/sessions/search", sessions), web.get("/api/profiles/sessions", profiles_sessions), web.get("/api/cron/jobs", cron_jobs),
        web.post("/api/cron/jobs/{id}/{action}", cron_action), web.post("/api/auth/ws-ticket", ws_ticket), web.get("/api/ws", gateway_ws),
        web.get("/api/fs/list", fs_list), web.get("/api/fs/read-text", fs_read_text), web.post("/fake/alert", fake_alert),
    ])
    for method, path, h in MANAGE_ROUTES:
        a.router.add_route(method, path, h)
    if KANBAN:
        for method, path, h in fake_kanban.routes(tickets, SESSION_TOKEN):
            a.router.add_route(method, path, h)
    return a


KANBAN = os.environ.get("FAKE_NO_KANBAN") != "1"
if KANBAN:
    import fake_kanban


async def main():
    if KANBAN:
        fake_kanban.seed()
        asyncio.get_running_loop().create_task(fake_kanban.dispatcher())
    runner = web.AppRunner(app())
    await runner.setup()
    await web.TCPSite(runner, "127.0.0.1", PORT).start()
    print(f"fake hermes dashboard on http://127.0.0.1:{PORT}")
    try:
        await start_ssh(int(os.environ.get("FAKE_SSH_PORT", "8022")))
    except ImportError:
        print("asyncssh not installed: SSH tunnel test disabled")
    except OSError as e:
        print(f"SSH port busy ({e.strerror}): SSH tunnel test disabled; set FAKE_SSH_PORT")
    await asyncio.Event().wait()


if __name__ == "__main__":
    asyncio.run(main())
