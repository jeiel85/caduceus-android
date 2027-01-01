"""Draws the still pictures the app shows before (or instead of) the moving staff: every state, night and day.

  python tools/staff/stills.py            app/src/main/res/drawable-nodpi/staff_<state>_<night|day>.webp
  python tools/staff/stills.py <dir> 2.625    sharper .png ones, for the screen and store pictures
The place of the staff is StaffSheet.place() in Staff.kt: change both together.
"""
import json, pathlib, sys, tempfile
from concurrent.futures import ThreadPoolExecutor
from PIL import Image
args = sys.argv[1:]
import importlib.util
here = pathlib.Path(__file__).parent
sys.argv = ["preview.py", "--none"]
spec = importlib.util.spec_from_file_location("preview", here / "preview.py"); preview = importlib.util.module_from_spec(spec); spec.loader.exec_module(preview)
ROOT = here.parents[1]
W, H = 900, 470
T = {"rest": 2.2, "think": 3.4, "work": 1.7, "write": 2.0, "ask": .9, "link": 1.2, "lost": 2.0, "unknown": 1.0}


def one(job):
    out, d, pose, day = job
    name = f"staff_{pose}_{'day' if day else 'night'}"
    with tempfile.TemporaryDirectory() as t:
        png = pathlib.Path(t) / "s.png"
        preview.draw([dict(pose=pose, day=day, w=W, h=H, d=d, top=139, foot=541, unit=156, fade0=130, fade1=0, t=T[pose])], png, 1)
        im = Image.open(png).convert("RGB").copy()
    if args: im.save(out / f"{name}.png"); return 0
    im.save(out / f"{name}.webp", quality=86, method=6); return (out / f"{name}.webp").stat().st_size


def main():
    out = pathlib.Path(args[0]) if args else ROOT / "app/src/main/res/drawable-nodpi"; d = float(args[1]) if len(args) > 1 else 1.55
    out.mkdir(parents=True, exist_ok=True)
    poses = json.loads((ROOT / "app/src/main/assets/staff/poses.json").read_text(encoding="utf8"))
    with ThreadPoolExecutor(3) as pool: total = sum(pool.map(one, [(out, d, p, day) for p in poses for day in (0, 1)]))
    print("drawn", f"{total >> 10} KB" if total else out)


main()
