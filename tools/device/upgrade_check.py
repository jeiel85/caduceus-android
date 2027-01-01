"""Installs the R8 release build over the last published one on a fresh device and uses it, against tools/fake-hermes.

    python tools/device/upgrade_check.py old.apk new.apk out_dir [adb serial]

Both APKs must be signed with the same (throwaway) key. What no unit test shows: that the R8 build starts (v0.3.0 did
not), that secrets sealed by the old version's Keystore key open in the new one, that the staff is drawn by a real GL
driver, and that an approval can be read and answered. It stops when the app is already installed: someone's data.
"""
import base64
import json
import os
import pathlib
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

from PIL import Image, ImageChops, ImageStat

OLD, NEW, OUT = sys.argv[1], sys.argv[2], pathlib.Path(sys.argv[3])
ADB = ["adb"] + (["-s", sys.argv[4]] if len(sys.argv) > 4 else [])
PKG = "com.jeiel85.caduceus"; PORT = os.environ.get("FAKE_PORT", "9119"); FAKE = pathlib.Path(__file__).resolve().parents[1] / "fake-hermes"
COMMAND = "rm -rf ~/projects/tmp-build"  # fake-hermes asks for this when a message says "delete"
NOT_READY = re.compile(r"Broken pipe|Can't find service|device offline|DeadSystemException")
OUT.mkdir(parents=True, exist_ok=True)


def adb(*a, check=True, raw=False):
    for left in range(5, -1, -1):
        r = subprocess.run(ADB + list(a), capture_output=True, timeout=180)
        if not (check and r.returncode and left and NOT_READY.search((r.stderr + r.stdout).decode("utf8", "replace"))): break
        time.sleep(6)
    if check and r.returncode: raise SystemExit(f"adb {' '.join(a)}: {(r.stderr + r.stdout).decode('utf8', 'replace')}")
    return r.stdout if raw else r.stdout.decode("utf8", "replace")


def shot(name):
    (OUT / f"{name}.png").write_bytes(adb("exec-out", "screencap", "-p", raw=True)); print("picture", name, flush=True)
    return Image.open(OUT / f"{name}.png").convert("RGB")


def nodes():
    """The words on screen and where they are. Empty while the screen is too busy to be read."""
    adb("shell", "rm -f /sdcard/w.xml; uiautomator dump /sdcard/w.xml", check=False); text = adb("exec-out", "cat", "/sdcard/w.xml", check=False)
    if "<hierarchy" not in text: return []
    found = []
    for n in ET.fromstring(text[text.index("<hierarchy"):text.rindex(">") + 1]).iter("node"):
        x0, y0, x1, y1 = map(int, re.findall(r"-?\d+", n.get("bounds"))); label = n.get("text") or n.get("content-desc")
        if label and x1 > x0 and y1 > y0: found.append((label, (x0 + x1) // 2, (y0 + y1) // 2))
    # A fresh emulator's own launcher can be too slow and say so over everything. About this app it would be a finding.
    slow = next((n[0] for n in found if "isn't responding" in n[0]), None)
    if slow:
        if "Caduceus" in slow: raise SystemExit(slow)
        print("put away:", slow, flush=True); _, x, y = next(n for n in found if n[0] == "Wait"); adb("shell", "input", "tap", str(x), str(y)); return []
    return found


def wait(pattern, seconds=60):
    end = time.time() + seconds; seen = []
    while time.time() < end:
        seen = nodes() or seen; hit = [n for n in seen if re.search(pattern, n[0])]
        if hit: return hit
        time.sleep(1)
    shot("stuck"); logs(); raise SystemExit(f'"{pattern}" did not show in {seconds} s. On screen: {[n[0] for n in seen]}')


def tap(pattern, seconds=60):
    label, x, y = wait(pattern, seconds)[-1]; adb("shell", "input", "tap", str(x), str(y)); print("tapped", label.replace("\n", " "), flush=True)


def seek(pattern):
    """Taps it, scrolling down for it when it is further below."""
    for _ in range(8):
        if [n for n in nodes() if re.search(pattern, n[0])]: return tap(pattern)
        w, h = map(int, re.findall(r"(\d+)x(\d+)", adb("shell", "wm", "size"))[-1]); adb("shell", "input", "swipe", str(w // 2), str(h * 7 // 10), str(w // 2), str(h * 4 // 10), "300"); time.sleep(1)
    return tap(pattern, 5)


def back(): adb("shell", "input", "keyevent", "4"); time.sleep(1)


def start(): adb("shell", "am", "start", "-W", "-n", f"{PKG}/.MainActivity")


def say(text):
    tap("^Message Hermes"); time.sleep(1); adb("shell", "input", "text", text.replace(" ", "%s")); time.sleep(1); tap("^Send$")


def logs():
    log = adb("logcat", "-d", "-v", "time"); (OUT / "logcat.txt").write_text("\n".join(line for line in log.splitlines() if re.search(r"caduceus|AndroidRuntime|libEGL|Staff", line)), encoding="utf8")
    bad = [line for line in log.splitlines() if re.search(r"FATAL EXCEPTION|ANR in " + PKG, line)]
    if any("ANR in" in line for line in bad):  # where it was stuck; an emulator without Google Play lets us read it
        adb("root", check=False); time.sleep(3); (OUT / "anr.txt").write_text(adb("shell", "cat /data/anr/*", check=False)[:400_000], encoding="utf8")
    if bad: raise SystemExit("the log has errors:\n" + log[log.index("FATAL EXCEPTION"):][:3000] if "FATAL EXCEPTION" in log else "\n".join(bad))


def serve(): return subprocess.Popen([sys.executable, str(FAKE / "fake_hermes.py")], stdout=open(OUT / "fake.txt", "a"), stderr=subprocess.STDOUT)


if f"package:{PKG}" in adb("shell", "pm", "list", "packages", PKG).split(): raise SystemExit("the app is already installed here: stopped")
server = serve()
try:
    # What is checked is this app's log, so other apps' error windows only stand in the way.
    adb("shell", "settings", "put", "global", "hide_error_dialogs", "1")
    time.sleep(3); adb("reverse", "tcp:9119", f"tcp:{PORT}"); adb("logcat", "-c")
    # The published version: connect, choose a theme, so there is something to carry over.
    adb("install", "-g", OLD); print("old", re.search(r"versionName=\S+", adb("shell", "dumpsys", "package", PKG))[0], flush=True)
    link = base64.urlsafe_b64encode(json.dumps({"v": 1, "n": "Check server", "u": "http://127.0.0.1:9119", "l": "demo", "p": "demo-pass"}).encode()).decode().rstrip("=")
    adb("shell", "am", "start", "-W", "-a", "android.intent.action.VIEW", "-d", f"'caduceus://connect?d={link}'", PKG)
    wait("^Connect a Hermes server$"); seek("^Connect$"); wait("^Manage$", 90); time.sleep(3); shot("1-old-home")
    tap("^Manage$"); time.sleep(1); seek("^App settings$"); time.sleep(1); seek("^Light$"); time.sleep(1); shot("2-old-settings"); adb("shell", "am", "force-stop", PKG)
    # Over it, without touching the data.
    adb("install", "-r", "-g", NEW); print("new", re.search(r"versionName=\S+", adb("shell", "dumpsys", "package", PKG))[0], flush=True)
    start(); wait("Gateway running", 90); time.sleep(3)
    home = shot("3-new-home"); logs()
    if not [n for n in nodes() if n[0] == "Check server"]: raise SystemExit("the saved server is not on Home")
    if ImageStat.Stat(home.convert("L")).mean[0] < 110: raise SystemExit("the saved light theme was lost")
    print("signed in with the saved password, in the saved theme", flush=True)
    for n, t in enumerate(("Chats", "Tasks", "Automations", "Manage")): tap(f"^{t}$"); time.sleep(3); shot(f"4-{n + 1}-{t.lower()}")
    # An approval: the whole command on screen, "always" only in two presses, one answer.
    tap("^Chats$"); time.sleep(1); rows = sorted((n for n in nodes() if 0 < n[1]), key=lambda n: n[2]); bot = rows[max(i for i, n in enumerate(rows) if "Search" in n[0]) + 1]; print("opening", bot[0], flush=True); adb("shell", "input", "tap", str(bot[1]), str(bot[2]))
    say("delete the tmp folder"); wait("^Waiting for your OK$"); wait(re.escape(COMMAND)); time.sleep(1); shot("5-approval")
    _, x, y = wait("^Commands of this kind")[-1]; adb("shell", "input", "tap", str(x), str(y)); wait("^Run these without asking"); shot("6-approval-always")
    # The same spot again must not be the second press: it goes back.
    adb("shell", "input", "tap", str(x), str(y)); wait("^Always allow"); time.sleep(1)
    if [n for n in nodes() if re.search("^Run these without asking", n[0])]: raise SystemExit("a second tap on the same spot did not go back")
    tap("^Allow once"); wait("Deleted the directory"); time.sleep(1); shot("7-answered")
    say("delete it again"); wait("^Waiting for your OK$"); time.sleep(1); tap("^Deny$"); wait("left it alone"); shot("8-denied")
    say("how is the server"); time.sleep(1.2); shot("9-writing")
    # The link goes while an approval waits: it says so and takes no answer.
    time.sleep(8); say("delete the last one"); wait("^Waiting for your OK$"); server.kill(); server.wait(); wait("The link to the server is down", 60); shot("10-approval-cut-off"); server = serve()
    back(); back(); adb("shell", "am", "force-stop", PKG)
    # Dark, with animations: the staff moves on this device's GL.
    adb("shell", "settings", "put", "global", "animator_duration_scale", "1"); start(); tap("^Manage$", 90); time.sleep(1); seek("^App settings$"); time.sleep(1); seek("^Dark$"); time.sleep(1); shot("11-settings-dark"); back(); tap("^Home$"); time.sleep(4)
    a = shot("12-home-dark"); time.sleep(.7); b = shot("13-home-dark-later"); box = (0, a.height // 12, a.width, a.height // 3)
    print("the staff moved (an emulator has no GPU, so it may stand still):", ImageStat.Stat(ImageChops.difference(a.crop(box), b.crop(box))).sum, flush=True)
    adb("shell", "settings", "put", "system", "font_scale", "2.0"); time.sleep(4); shot("14-home-200"); adb("shell", "settings", "put", "system", "font_scale", "1.0")
    print("\n".join(line for line in adb("shell", "dumpsys", "gfxinfo", PKG).splitlines() if re.search("Total frames|Janky frames:|percentile", line)), flush=True)
    logs(); print("the release build took over and works", flush=True)
finally:
    server.kill(); adb("uninstall", PKG, check=False)
