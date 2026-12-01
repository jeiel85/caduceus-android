"""Fake Hermes kanban plugin (`/api/plugins/kanban/`), mounted by fake_hermes.py.

Mirrors the v0.23.4 plugin's REST shapes (plugins/kanban/dashboard/plugin_api.py) closely enough for
the app: `GET /board`, `GET/PATCH/DELETE /tasks/{id}`, `POST /tasks`, `POST /tasks/{id}/comments`,
`GET /workflow`, and the `/events` WebSocket (`{"events": [...], "cursor": n}` frames). A small
dispatcher stands in for the gateway's: every FAKE_KANBAN_TICK seconds (default 5) it promotes `todo`
cards whose parents are done, claims assigned `ready` cards, and a few seconds later finishes them,
or blocks them with a question when the title or body contains "ask" / "질문" and nobody has
answered yet. Unassigned `ready` cards and `scheduled` cards are left alone, as on a server without
`kanban.default_assignee`.

    curl -X POST "localhost:9119/fake/kanban?title=Hi&assignee=research"   # add a ready card
"""
import asyncio
import json
import os
import time

from aiohttp import web

KO = os.environ.get("FAKE_LANG") == "ko"
TICK = float(os.environ.get("FAKE_KANBAN_TICK", "5"))
RUN_SECONDS = 6

COLUMNS = ["triage", "todo", "scheduled", "ready", "running", "blocked", "review", "done"]
MANUAL = {
    "triage": ["ready", "todo"], "todo": ["ready", "scheduled", "triage"], "scheduled": ["ready", "todo", "triage"],
    "ready": ["blocked", "done", "review", "scheduled", "todo", "triage"],
    "running": ["blocked", "done", "ready", "review", "scheduled", "todo", "triage"],
    "blocked": ["done", "ready", "scheduled", "todo", "triage"], "review": ["done", "ready", "todo", "triage"],
    "done": ["ready", "todo", "triage"], "archived": ["ready", "todo", "triage"],
}
WORKFLOW = {
    "columns": [{"key": c, "label": c.title(), "icon": "?", "drag_target": c not in ("scheduled", "running", "review")} for c in COLUMNS],
    "manual": MANUAL, "archived": "archived",
}

tasks = {}      # id -> task dict (the plugin's _task_dict fields the app reads)
comments = []   # {id, task_id, author, body, created_at}
events = []     # {id, task_id, run_id, kind, payload, created_at}
links = []      # (parent_id, child_id)
runs = []       # {id, task_id, profile, status, outcome, summary, error, started_at, ended_at}
_seq = {"task": 0, "event": 0, "comment": 0, "run": 0}


def _next(kind):
    _seq[kind] += 1
    return _seq[kind]


def _now():
    return int(time.time())


def event(task_id, kind, payload=None, run_id=None, at=None):
    events.append({"id": _next("event"), "task_id": task_id, "run_id": run_id, "kind": kind, "payload": payload, "created_at": at or _now()})


def new_task(title, body=None, assignee=None, status="ready", parents=(), at=None, **extra):
    at = at or _now()
    tid = "t_%08x" % (0x5eed0000 + _next("task"))
    t = {
        "id": tid, "title": title, "body": body, "assignee": assignee, "status": status, "priority": 0, "created_by": "dashboard",
        "created_at": at, "started_at": None, "completed_at": None, "result": None, "block_kind": None, "block_recurrences": 0,
        "consecutive_failures": 0, "last_failure_error": None, "current_run_id": None, "worker_pid": None,
    }
    t.update(extra)
    tasks[tid] = t
    for p in parents:
        links.append((p, tid))
    event(tid, "created", {"assignee": assignee, "status": status, "parents": list(parents)}, at=at)
    return t


def latest_summary(tid):
    done = [r for r in runs if r["task_id"] == tid and r["summary"]]
    return done[-1]["summary"] if done else None


def card(t, preview=True):
    d = dict(t)
    s = latest_summary(t["id"])
    d["latest_summary"] = (s[:200] if preview and s else s)
    cur = next((r for r in runs if r["id"] == t["current_run_id"]), None)
    d["current_run_started_at"] = cur["started_at"] if cur else None
    d["link_counts"] = {"parents": sum(1 for p, c in links if c == t["id"]), "children": sum(1 for p, c in links if p == t["id"])}
    d["comment_count"] = sum(1 for c in comments if c["task_id"] == t["id"])
    kids = [tasks[c] for p, c in links if p == t["id"] and c in tasks]
    d["progress"] = {"done": sum(1 for k in kids if k["status"] == "done"), "total": len(kids)} if kids else None
    if t["consecutive_failures"] >= 2 and t["status"] != "done":
        d["warnings"] = {"count": 1, "highest_severity": "error"}
    return d


def start_run(t, at=None):
    r = {"id": _next("run"), "task_id": t["id"], "profile": t["assignee"], "status": "running", "outcome": None, "summary": None,
         "error": None, "started_at": at or _now(), "ended_at": None}
    runs.append(r)
    t.update(status="running", current_run_id=r["id"], started_at=t["started_at"] or r["started_at"])
    event(t["id"], "claimed", {"run_id": r["id"]}, run_id=r["id"], at=r["started_at"])
    return r


def end_run(t, status, summary=None, error=None):
    r = next((r for r in runs if r["id"] == t["current_run_id"]), None)
    if r:
        r.update(status=status, outcome=status, summary=summary, error=error, ended_at=_now())
    t["current_run_id"] = None
    return r["id"] if r else None


def parents_done(tid):
    return all(tasks.get(p, {}).get("status") in ("done", "archived") for p, c in links if c == tid)


def wants_question(t):
    text = (t["title"] + " " + (t["body"] or "")).lower()
    if "ask" not in text and "질문" not in text:
        return False
    blocked_before = any(e["task_id"] == t["id"] and e["kind"] == "blocked" for e in events)
    return not blocked_before


def finish_text(t):
    if KO:
        return f"'{t['title']}' 작업을 끝냈습니다. 요청한 내용을 정리해 결과로 남겼습니다."
    return f"Finished \"{t['title']}\" and left the outcome here."


async def dispatcher():
    while True:
        await asyncio.sleep(TICK)
        now = _now()
        for t in list(tasks.values()):
            if t["status"] == "todo" and parents_done(t["id"]):
                t["status"] = "ready"
                event(t["id"], "promoted")
            elif t["status"] == "ready" and t["assignee"]:
                start_run(t)
            elif t["status"] == "running":
                r = next((r for r in runs if r["id"] == t["current_run_id"]), None)
                if r is None or now - r["started_at"] < t.get("run_seconds", RUN_SECONDS):
                    continue
                if wants_question(t):
                    q = ("한국어만 쓸까요, 영어도 같이 쓸까요?" if KO else "Korean only, or English as well?")
                    run_id = end_run(t, "blocked", summary=q)
                    t.update(status="blocked", block_kind="needs_input")
                    event(t["id"], "blocked", {"reason": q, "kind": "needs_input"}, run_id=run_id)
                else:
                    s = finish_text(t)
                    run_id = end_run(t, "completed", summary=s)
                    t.update(status="done", completed_at=_now())
                    event(t["id"], "completed", {"summary": s, "result_len": 0}, run_id=run_id)


def seed():
    now = _now()
    if KO:
        rn = new_task("markleaf 릴리스 노트 초안", "v1.4.0 변경 7건으로 스토어 '새로운 기능' 초안을 써 주세요. 쓰기 전에 언어를 질문하세요.", "writer", "running", at=now - 900)
        start_run(rn, at=now - 880)
        q = "영문 노트도 같이 쓸까요, 한국어만 쓸까요?"
        run_id = end_run(rn, "blocked", summary=q)
        rn.update(status="blocked", block_kind="needs_input")
        event(rn["id"], "blocked", {"reason": q, "kind": "needs_input"}, run_id=run_id, at=now - 860)
        ci = new_task("CI 실패 원인 정리", "bebecup-android 최근 CI 실패 로그를 읽고 원인을 정리해 주세요.", "dev", "running", at=now - 3600)
        start_run(ci, at=now - 3500)
        end_run(ci, "timed_out", error="worker timed out after 600s")
        ci.update(status="blocked", consecutive_failures=2, last_failure_error="worker timed out after 600s")
        event(ci["id"], "timed_out", {"error": "worker timed out after 600s"}, at=now - 2900)
        new_task("Play 스크린샷 en 교체", None, None, "scheduled", at=now - 7200)
        # Stays running for a while, so the board shows work in progress.
        news = new_task("이번 주 AI 도구 소식 요약", "릴리스 노트 위주로 5개만 골라 주세요.", "research", "running", at=now - 300, run_seconds=900)
        start_run(news, at=now - 250)
        new_task("요약에서 한 줄 메모", None, "mail", "todo", parents=[news["id"]], at=now - 290)
        new_task("bebecup 의존성 업데이트", "Gradle 플러그인과 Compose BOM만 올려 주세요.", "dev", "scheduled", at=now - 5000)
        st = new_task("서버 상태 3줄 요약", "df, free, uptime만 쓰세요.", "research", "running", at=now - 86400)
        start_run(st, at=now - 86380)
        s = "디스크 58% 사용(19G 여유), 메모리 여유 8.5Gi/11Gi, 6일째 무중단 가동."
        run_id = end_run(st, "completed", summary=s)
        st.update(status="done", completed_at=now - 86350)
        event(st["id"], "completed", {"summary": s}, run_id=run_id, at=now - 86350)
    else:
        rn = new_task("Draft markleaf release notes", "Write the store's What's new for v1.4.0 (7 changes). Ask which languages first.", "writer", "running", at=now - 900)
        start_run(rn, at=now - 880)
        q = "English notes as well, or Korean only?"
        run_id = end_run(rn, "blocked", summary=q)
        rn.update(status="blocked", block_kind="needs_input")
        event(rn["id"], "blocked", {"reason": q, "kind": "needs_input"}, run_id=run_id, at=now - 860)
        ci = new_task("Find why CI fails", "Read bebecup-android's recent CI logs and explain the failure.", "dev", "running", at=now - 3600)
        start_run(ci, at=now - 3500)
        end_run(ci, "timed_out", error="worker timed out after 600s")
        ci.update(status="blocked", consecutive_failures=2, last_failure_error="worker timed out after 600s")
        event(ci["id"], "timed_out", {"error": "worker timed out after 600s"}, at=now - 2900)
        new_task("Replace the English Play screenshots", None, None, "scheduled", at=now - 7200)
        news = new_task("Sum up this week's AI tool news", "Pick five, release notes first.", "research", "running", at=now - 300, run_seconds=900)
        start_run(news, at=now - 250)
        new_task("One-line memo from the summary", None, "mail", "todo", parents=[news["id"]], at=now - 290)
        new_task("Update bebecup dependencies", "Only the Gradle plugin and the Compose BOM.", "dev", "scheduled", at=now - 5000)
        st = new_task("Server status in three lines", "Use df, free and uptime only.", "research", "running", at=now - 86400)
        start_run(st, at=now - 86380)
        s = "Disk 58% used (19G free), 8.5Gi of 11Gi memory free, up 6 days."
        run_id = end_run(st, "completed", summary=s)
        st.update(status="done", completed_at=now - 86350)
        event(st["id"], "completed", {"summary": s}, run_id=run_id, at=now - 86350)


def _task_or_404(tid):
    t = tasks.get(tid)
    if t is None:
        raise web.HTTPNotFound(text=json.dumps({"detail": f"task {tid} not found"}), content_type="application/json")
    return t


def _conflict(detail):
    return web.json_response({"detail": detail}, status=409)


async def board(_):
    cols = {c: [] for c in COLUMNS}
    for t in tasks.values():
        if t["status"] in cols:
            cols[t["status"]].append(card(t))
    cols["done"].sort(key=lambda d: -(d["completed_at"] or 0))
    assignees = ["default", "research", "writer", "dev", "mail"]
    return web.json_response({
        "columns": [{"name": c, "tasks": cols[c]} for c in COLUMNS], "tenants": [], "assignees": assignees,
        "latest_event_id": events[-1]["id"] if events else 0, "now": _now(),
    })


async def task_get(req):
    t = _task_or_404(req.match_info["id"])
    tid = t["id"]
    parent_ids = [p for p, c in links if c == tid]
    child_ids = [c for p, c in links if p == tid]
    return web.json_response({
        "task": card(t, preview=False),
        "comments": [c for c in comments if c["task_id"] == tid],
        "events": [e for e in events if e["task_id"] == tid],
        "attachments": [],
        "links": {"parents": parent_ids, "children": child_ids},
        "link_tasks": [{"id": i, "title": tasks[i]["title"], "status": tasks[i]["status"]} for i in parent_ids + child_ids if i in tasks],
        "runs": [r for r in runs if r["task_id"] == tid],
    })


async def task_create(req):
    b = await req.json()
    if not (b.get("title") or "").strip():
        return web.json_response({"detail": "title is required"}, status=400)
    parents = b.get("parents") or []
    status = "triage" if b.get("triage") else ("ready" if all(tasks.get(p, {}).get("status") == "done" for p in parents) else "todo")
    t = new_task(b["title"].strip(), b.get("body"), b.get("assignee") or None, status, parents=parents)
    t["created_by"] = "dashboard"
    return web.json_response({"task": card(t)})


async def task_patch(req):
    t = _task_or_404(req.match_info["id"])
    b = await req.json()
    tid = t["id"]
    if "assignee" in b and b["assignee"] is not None:
        if t["status"] == "running":
            return _conflict(f"cannot reassign {tid}: currently running (claimed).")
        t.update(assignee=b["assignee"] or None, consecutive_failures=0)
        event(tid, "assigned", {"assignee": t["assignee"]})
    s = b.get("status")
    if s:
        src = t["status"]
        if s == "running":
            return web.json_response({"detail": "Cannot set status to 'running' directly; use the dispatcher/claim path"}, status=400)
        if s == "archived":
            t["status"] = "archived"
            event(tid, "archived")
        elif s not in MANUAL.get(src, []):
            return _conflict(f"status transition to {s!r} not valid from current state")
        elif s == "done":
            evidence = (b.get("result") or "").strip() or (b.get("summary") or "").strip() or (t["result"] or "").strip()
            if not evidence and src != "review":
                return web.json_response({"detail": "completion needs a non-empty result or summary"}, status=400)
            if not parents_done(tid):
                return _conflict(f"cannot move {tid} to 'done': unsatisfied parent dependencies")
            if b.get("result"):
                t["result"] = b["result"]
            run_id = end_run(t, "completed", summary=b.get("summary") or b.get("result"))
            if run_id is None and (b.get("summary") or b.get("result")):
                r = {"id": _next("run"), "task_id": tid, "profile": t["assignee"], "status": "completed", "outcome": "completed",
                     "summary": b.get("summary") or b.get("result"), "error": None, "started_at": _now(), "ended_at": _now()}
                runs.append(r)
                run_id = r["id"]
            t.update(status="done", completed_at=_now())
            event(tid, "completed", {"summary": b.get("summary")}, run_id=run_id)
        elif s == "scheduled":
            if src == "running":
                end_run(t, "scheduled")
            t["status"] = "scheduled"
            event(tid, "scheduled", {"reason": b.get("block_reason")})
        elif s == "ready" and src in ("blocked", "scheduled"):
            t["status"] = "ready" if parents_done(tid) else "todo"
            event(tid, "unblocked")
        elif s == "ready" and not parents_done(tid):
            return _conflict("Cannot move to 'ready': blocked by parent(s) not done")
        else:
            if src == "running":
                end_run(t, "reclaimed")
            t["status"] = s
            event(tid, "status", {"status": s})
    if b.get("title"):
        t["title"] = b["title"].strip()
    if "body" in b and b["body"] is not None:
        t["body"] = b["body"]
    return web.json_response({"task": card(t)})


async def task_delete(req):
    tid = req.match_info["id"]
    if tasks.pop(tid, None) is None:
        return web.json_response({"detail": f"task {tid} not found"}, status=404)
    links[:] = [(p, c) for p, c in links if tid not in (p, c)]
    return web.json_response({"deleted": True, "task_id": tid})


async def comment_add(req):
    t = _task_or_404(req.match_info["id"])
    b = await req.json()
    if not (b.get("body") or "").strip():
        return web.json_response({"detail": "body is required"}, status=400)
    comments.append({"id": _next("comment"), "task_id": t["id"], "author": b.get("author") or "dashboard", "body": b["body"], "created_at": _now()})
    event(t["id"], "commented", {"author": b.get("author") or "dashboard", "len": len(b["body"])})
    return web.json_response({"ok": True})


async def workflow(_):
    return web.json_response(WORKFLOW)


def events_ws(tickets, session_token):
    async def handler(req):
        by_token = session_token is not None and req.query.get("token") == session_token
        if not by_token and req.query.get("ticket") not in tickets:
            return web.Response(status=403)
        tickets.discard(req.query.get("ticket"))
        ws = web.WebSocketResponse()
        await ws.prepare(req)
        since = req.query.get("since")
        cursor = int(since) if since and since.isdigit() else (events[-1]["id"] if events else 0)
        while not ws.closed:
            fresh = [e for e in events if e["id"] > cursor]
            if fresh:
                cursor = fresh[-1]["id"]
                await ws.send_str(json.dumps({"events": fresh, "cursor": cursor}))
            try:
                msg = await ws.receive(timeout=1.0)
                if msg.type in (web.WSMsgType.CLOSE, web.WSMsgType.CLOSED, web.WSMsgType.ERROR):
                    break
            except asyncio.TimeoutError:
                pass
        return ws
    return handler


async def fake_add(req):
    q = req.query
    t = new_task(q.get("title", "New task"), q.get("body"), q.get("assignee") or None, q.get("status", "ready"))
    return web.json_response({"task": card(t)})


def routes(tickets, session_token):
    base = "/api/plugins/kanban"
    return [
        ("GET", base + "/board", board), ("GET", base + "/tasks/{id}", task_get), ("POST", base + "/tasks", task_create),
        ("PATCH", base + "/tasks/{id}", task_patch), ("DELETE", base + "/tasks/{id}", task_delete),
        ("POST", base + "/tasks/{id}/comments", comment_add), ("GET", base + "/workflow", workflow),
        ("GET", base + "/events", events_ws(tickets, session_token)), ("POST", "/fake/kanban", fake_add),
    ]
