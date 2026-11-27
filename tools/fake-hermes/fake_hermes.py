"""A local stand-in for a Hermes Agent v0.23 dashboard, for developing and testing Caduceus.

It speaks the same contract the app uses on a real server (verified against v0.23.4):
native PKCE sign-in, bearer REST routes, the `/api/ws` JSON-RPC gateway with streaming events
and an `approval` server request, plus an optional SSH server for the tunnel path.
All data is canned; nothing leaves this machine.

    python fake_hermes.py            # dashboard on 127.0.0.1:9119, SSH on 127.0.0.1:8022
    adb reverse tcp:9119 tcp:9119    # let an emulator/phone reach it as 127.0.0.1
    adb reverse tcp:8022 tcp:8022

Test credentials (dev only): dashboard `demo` / `demo-pass`, SSH `tunnel` / `tunnel-pass`.
"""
import asyncio
import base64
import hashlib
import json
import secrets
import time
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
]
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
     "last_status": "ok", "last_run_at": "2026-11-28T07:30:04+09:00", "next_run_at": "2026-11-29T07:30:00+09:00", "last_error": None, "prompt": "..."},
    {"id": "a1b2c3d4e5f6", "name": "GitHub CI watch", "schedule_display": "every 30m", "enabled": True, "paused_at": None, "profile_name": "dev",
     "last_status": "error", "last_run_at": "2026-11-28T00:30:00+09:00", "next_run_at": "2026-11-28T01:00:00+09:00", "last_error": "gh: HTTP 403 (Actions read)", "prompt": "..."},
    {"id": "0f9e8d7c6b5a", "name": "Weekly issue triage", "schedule_display": "0 9 * * 1", "enabled": True, "paused_at": "2026-11-20T10:00:00+09:00", "profile_name": "dev",
     "last_status": "ok", "last_run_at": "2026-11-17T09:00:00+09:00", "next_run_at": None, "last_error": None, "prompt": "..."},
]


def b64url(b: bytes) -> str:
    return base64.urlsafe_b64encode(b).rstrip(b"=").decode()


def bearer_ok(req: web.Request) -> bool:
    auth = req.headers.get("Authorization", "")
    return auth.startswith("Bearer ") and auth[7:] in tokens


@web.middleware
async def gate(req, handler):
    open_paths = {"/api/auth/providers", "/auth/native/authorize", "/auth/password-login", "/auth/native/token", "/auth/native/refresh", "/login", "/api/ws"}
    if req.path.startswith("/api/") and req.path not in open_paths and not bearer_ok(req):
        return web.json_response({"detail": "Not authenticated"}, status=401)
    return await handler(req)


async def providers(_):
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


async def profiles(_):
    return web.json_response({"profiles": PROFILES})


async def sessions(req):
    q = req.query.get("q", "").lower()
    items = [s for s in SESSIONS if q in (s["title"] + s["preview"]).lower()] if q else SESSIONS
    return web.json_response({"sessions": items})


async def cron_jobs(_):
    return web.json_response(CRON)


async def cron_action(req):
    job = next((j for j in CRON if j["id"] == req.match_info["id"]), None)
    if not job:
        return web.json_response({"detail": "not found"}, status=404)
    action = req.match_info["action"]
    if action == "pause":
        job["paused_at"] = "2026-11-28T01:00:00+09:00"
    elif action == "resume":
        job["paused_at"] = None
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


async def gateway_ws(req):
    if req.query.get("ticket") not in tickets:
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
        turn = secrets.token_hex(8)
        await event("message.start", sid, {"turn_id": turn})
        await event("session.title", sid, {"title": text[:40]})
        await event("thinking.delta", sid, {"text": "(¬_¬) cogitating..."})
        await asyncio.sleep(0.8)
        if "rm " in text or "delete" in text.lower():
            rid = "srq-" + secrets.token_hex(6)
            fut = asyncio.get_running_loop().create_future()
            answers[rid] = fut
            await send({"jsonrpc": "2.0", "id": rid, "method": "approval", "params": {
                "session_id": sid, "command": "rm -rf ~/projects/tmp-build", "description": "Delete a build directory",
                "choices": ["once", "session", "always", "deny"], "request_id": rid}})
            choice = (await fut).get("choice", "deny")
            reply = "Deleted the directory." if choice != "deny" else "Okay, I left it alone."
            await event("message.delta", sid, {"text": reply, "turn_id": turn})
            await event("message.complete", sid, {"text": reply, "status": "complete"})
            return
        await event("tool.start", sid, {"tool_id": "t1", "name": "terminal", "preview": "hermes status"})
        await asyncio.sleep(0.6)
        await event("tool.complete", sid, {"tool_id": "t1", "name": "terminal", "summary": "ok"})
        for i in range(0, len(ANSWER), 12):
            await event("message.delta", sid, {"text": ANSWER[i:i + 12], "turn_id": turn})
            await asyncio.sleep(0.03)
        await event("message.complete", sid, {"text": ANSWER, "status": "complete"})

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
            await send({"jsonrpc": "2.0", "id": mid, "result": {"session_id": secrets.token_hex(4), "resumed": sid, "messages": HISTORY.get(sid, []),
                                                                 "info": {"model": "claude-sonnet-5-5", "profile_name": "default"}, "running": False}})
        elif method == "prompt.submit":
            await send({"jsonrpc": "2.0", "id": mid, "result": {"status": "streaming"}})
            asyncio.create_task(run_turn(p["session_id"], p.get("text", "")))
        elif method in ("session.interrupt", "session.close"):
            await send({"jsonrpc": "2.0", "id": mid, "result": {"ok": True}})
        else:
            await send({"jsonrpc": "2.0", "id": mid, "error": {"code": -32601, "message": "unknown method"}})
    return ws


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
            return (dest_host, dest_port) == ("127.0.0.1", 9119)

    key = asyncssh.generate_private_key("ssh-ed25519")
    await asyncssh.create_server(Server, "127.0.0.1", port, server_host_keys=[key])
    print(f"ssh on 127.0.0.1:{port} (forwards only to 127.0.0.1:9119)")


def app():
    a = web.Application(middlewares=[gate])
    a.add_routes([
        web.get("/api/auth/providers", providers), web.get("/auth/native/authorize", authorize),
        web.get("/login", lambda r: web.Response(text="login form")),
        web.post("/auth/password-login", password_login), web.post("/auth/native/token", native_token),
        web.post("/auth/native/refresh", native_refresh), web.get("/api/status", status), web.get("/api/profiles", profiles),
        web.get("/api/sessions", sessions), web.get("/api/sessions/search", sessions), web.get("/api/cron/jobs", cron_jobs),
        web.post("/api/cron/jobs/{id}/{action}", cron_action), web.post("/api/auth/ws-ticket", ws_ticket), web.get("/api/ws", gateway_ws),
    ])
    return a


async def main():
    runner = web.AppRunner(app())
    await runner.setup()
    await web.TCPSite(runner, "127.0.0.1", 9119).start()
    print("fake hermes dashboard on http://127.0.0.1:9119")
    try:
        await start_ssh(8022)
    except ImportError:
        print("asyncssh not installed: SSH tunnel test disabled")
    await asyncio.Event().wait()


if __name__ == "__main__":
    asyncio.run(main())
