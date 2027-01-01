"""Draws the app's staff shader on this PC's GPU, one picture per state, side by side.

  python tools/staff/preview.py out.png [zoom] pose:work,t:3 pose:ask,day:1,w:412,h:460 ...
  python tools/staff/preview.py --stills <dir> name=pose:work,w:412,h:460 ...      one file each

Keys: pose, t (seconds), day (0/1), w h (dp), d (density), x top foot unit fade0 fade1 (dp), turn flow.
"""
import json, pathlib, subprocess, sys, tempfile
from PIL import Image

ROOT = pathlib.Path(__file__).resolve().parents[2]
A = ROOT / "app/src/main/assets/staff"
CHROME = r"C:\Program Files\Google\Chrome\Application\chrome.exe"


def spec(s):
    return {k: (v if k == "pose" else float(v)) for k, v in (kv.split(":") for kv in s.split(","))}


def size(s, zoom):
    d = s.get("d", 2.625) * zoom
    return round(s.get("w", 412) * d), round(s.get("h", 460) * d)


def draw(shots, out, zoom, per=4):
    rows = [shots[i:i + per] for i in range(0, len(shots), per)]
    w = max(sum(size(s, zoom)[0] for s in r) for r in rows)
    h = sum(max(size(s, zoom)[1] for s in r) for r in rows)
    src = {p.name: p.read_text(encoding="utf8") for p in A.iterdir()}
    html = ("<meta charset=utf8><style>*{margin:0}body{background:#000;font-size:0;width:%dpx}canvas{float:left}pre{color:#f66;font:14px monospace;white-space:pre-wrap}</style><body><script>"
            "const SRC=%s,SHOTS=%s,ZOOM=%s,PER=%d;%s</script>") % (w, json.dumps(src), json.dumps(shots), zoom, per, (ROOT / "tools/staff/preview.js").read_text(encoding="utf8"))
    err = ""
    for _ in range(3):  # with little memory left, Chrome sometimes takes the picture before it has drawn
        with tempfile.TemporaryDirectory(ignore_cleanup_errors=True) as t:
            page = pathlib.Path(t) / "p.html"; page.write_text(html, encoding="utf8")
            r = subprocess.run([CHROME, "--headless=new", "--use-angle=d3d11", "--ignore-gpu-blocklist", "--hide-scrollbars", "--no-first-run", "--disable-extensions",
                                f"--user-data-dir={t}/u", f"--window-size={w},{h}", "--virtual-time-budget=15000", "--timeout=40000", f"--screenshot={out}", page.as_uri()],
                               capture_output=True, text=True, encoding="utf8", errors="replace", timeout=90)
            err = r.stderr
        if pathlib.Path(out).exists() and max(hi for _, hi in Image.open(out).convert("RGB").getextrema()) > 0:
            return
    sys.exit("not drawn: " + err[-1500:])


def main():
    args = sys.argv[1:]
    if args[0] == "--stills":
        to = pathlib.Path(args[1]); to.mkdir(parents=True, exist_ok=True)
        for a in args[2:]:
            name, s = a.split("=", 1); draw([spec(s)], to / f"{name}.png", 1)
        return
    out = pathlib.Path(args.pop(0)).resolve(); zoom = float(args.pop(0)) if ":" not in args[0] else .5
    draw([spec(a) for a in args], out, zoom)


if "--none" not in sys.argv: main()
