"""Checks an R8 mapping for constructors that are only ever called by reflection.

    python3 tools/check_r8_keep.py app/build/outputs/mapping/playRelease/mapping.txt [...]

R8 removing one of these does not fail the build; the app crashes at start instead. That is what
happened in v0.2.1 (GitHub) and v0.3.0 (Play): WorkDatabase_Impl lost its no-arg constructor and
androidx.startup.InitializationProvider threw NoSuchMethodException (app/proguard-rules.pro).
"""
from __future__ import annotations

import sys
from pathlib import Path

# class -> constructor signature, as R8 writes it in mapping.txt ("void <init>(...)").
REQUIRED = {
    # Room.databaseBuilder() instantiates "<database>_Impl" reflectively.
    "androidx.work.impl.WorkDatabase_Impl": "void <init>()",
    # WorkManager's default WorkerFactory instantiates workers reflectively.
    "com.jeiel85.caduceus.watch.ActivityWorker": "void <init>(android.content.Context,androidx.work.WorkerParameters)",
    # The one-switch ntfy setup's background pass (D-017).
    "com.jeiel85.caduceus.push.NtfySyncWorker": "void <init>(android.content.Context,androidx.work.WorkerParameters)",
    # Fills an ntfy notification with the full answer or result (D-018).
    "com.jeiel85.caduceus.push.PushDetailWorker": "void <init>(android.content.Context,androidx.work.WorkerParameters)",
    # Answers a kanban question from its notification's Reply (D-022).
    "com.jeiel85.caduceus.ui.notify.TaskReplyWorker": "void <init>(android.content.Context,androidx.work.WorkerParameters)",
    # Both builds have an update worker of this name (GitHub: D-012, Play: D-014).
    "com.jeiel85.caduceus.update.UpdateWorker": "void <init>(android.content.Context,androidx.work.WorkerParameters)",
}


def constructors(mapping: str) -> dict[str, set[str]]:
    """Kept constructor signatures per class (classes renamed or removed are simply absent)."""
    found: dict[str, set[str]] = {}
    current = None
    for line in mapping.splitlines():
        if not line.startswith(" ") and " -> " in line and line.endswith(":"):
            current = line.split(" -> ", 1)[0]
            continue
        if current and "<init>(" in line and line.rstrip().endswith("-> <init>"):
            # "    1:4:void <init>():45:45 -> <init>" → "void <init>()"
            sig = line.strip().split(" -> ")[0]
            sig = sig.split(":", 2)[2] if sig[:1].isdigit() else sig
            sig = sig[: sig.index(")") + 1]
            found.setdefault(current, set()).add(sig)
    return found


def missing(mapping: str, required: dict[str, str] = REQUIRED) -> list[str]:
    kept = constructors(mapping)
    return [f"{cls}: {sig}" for cls, sig in required.items() if sig not in kept.get(cls, set())]


def main(argv: list[str]) -> int:
    if not argv:
        print(__doc__, file=sys.stderr)
        return 2
    failed = False
    for path in argv:
        gone = missing(Path(path).read_text(encoding="utf-8"))
        for g in gone:
            print(f"{path}: R8 removed a reflectively used constructor: {g}", file=sys.stderr)
        failed = failed or bool(gone)
    if not failed:
        print(f"R8 kept every reflectively used constructor ({len(argv)} mapping file(s)).")
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
