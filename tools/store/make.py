"""The store's screenshots and feature graphic, from real screens of the app.

  1. bash gradlew :app:testGithubDebugUnitTest --tests '*ScreensTest' -Pshots=home,... -Plooks=store,storeen   (see SHOTS below)
  2. python tools/store/make.py            fastlane/metadata/android/<locale>/images/...
     python tools/store/make.py --web      docs/assets/screens/...

One thread of light runs through all pictures of a row, so they read as one when swiped in the store.
"""
import pathlib
import subprocess
import sys
import tempfile

from PIL import Image

ROOT = pathlib.Path(__file__).resolve().parents[2]
SHOTS = ROOT / "app/build/shots"; STILLS = ROOT / "app/build/stills"
CHROME = r"C:\Program Files\Google\Chrome\Application\chrome.exe"
W, H = 1080, 1920
ROW = [  # scene, night or day, Korean, English
    ("home", "night", "에이전트의 상태가<br>빛으로 보입니다", "See your agent’s state<br>as light"),
    ("approval", "night", "명령을 끝까지 읽고<br>허락할 만큼만 허락합니다", "Read the whole command,<br>allow as much as you mean"),
    ("chat-writing", "night", "내 서버의 에이전트와<br>바로 이야기합니다", "Talk straight to the agent<br>on your own server"),
    ("bots", "day", "봇마다 대화방이<br>하나씩 있습니다", "Every bot has<br>a conversation of its own"),
    ("tasks", "day", "나를 기다리는 일이<br>먼저 나옵니다", "What waits for you<br>comes first"),
    ("cron", "day", "자동화가 잘 돌았는지<br>한 번에 확인합니다", "Check every automation<br>in one look"),
    ("usage", "night", "모델별 사용량과 비용을<br>날마다 봅니다", "Usage and cost,<br>by model and by day"),
    ("connect", "night", "QR 하나로<br>내 서버에 연결합니다", "One QR code<br>connects your server"),
]
FILES = {"home": "home", "approval": "approval", "chat-writing": "chat", "bots": "chats", "tasks": "tasks", "cron": "automations", "usage": "usage", "connect": "connect"}

PAGE = """<!doctype html><meta charset=utf8><style>
@font-face{font-family:C;src:url("%(font)s");font-weight:400 700}
*{margin:0;box-sizing:border-box}body{width:%(w)dpx;height:%(h)dpx;overflow:hidden;font-family:C;position:relative;background:#0A0D13}
.p{position:absolute;top:0;width:1080px;height:1920px;overflow:hidden}
.night{background:radial-gradient(900px 700px at 50%% 18%%,#18213C,#0A0D13 75%%)}.day{background:radial-gradient(1000px 800px at 50%% 16%%,#C9D6F7,#F1F4F8 78%%)}
canvas{position:absolute;left:0;top:0}
h1{position:absolute;left:0;right:0;top:112px;text-align:center;font-weight:700;font-size:%(size)dpx;line-height:1.24;letter-spacing:-.028em;word-break:keep-all}
.night h1{color:#F2F4F9}.day h1{color:#0F1420}
.s{position:absolute;left:130px;top:500px;width:820px;border-radius:64px 64px 0 0;overflow:hidden;box-shadow:0 0 0 3px #2A3346,0 40px 120px #0009}.day .s{box-shadow:0 0 0 3px #C3CDDD,0 40px 120px #3A4B7A44}
.s img{display:block;width:820px}
</style><body>%(body)s<canvas id=c width=%(w)d height=%(h)d></canvas><div id=top>%(top)s</div><script>
// Two streams around a rod, lying on its side and crossing every picture at the same height.
const g=c.getContext('2d'),Y=418,W=%(w)d,days=%(days)s;
function ink(x,n,d){const i=Math.min(days.length-1,Math.floor(x/1080));return days[i]?d:n}
function line(f,n,d,w,glow){for(let x=0;x<W;x+=6){g.beginPath();g.moveTo(x,f(x));g.lineTo(x+7,f(x+7));const col=ink(x,n,d);if(glow&&!ink(x,0,1)){g.strokeStyle=col+'22';g.lineWidth=w*6;g.stroke()}g.strokeStyle=col;g.lineWidth=w;g.stroke()}}
g.lineCap='round';
const amp=x=>10+15*Math.pow(Math.sin(Math.PI*x/1080),2),ph=x=>x*Math.PI*2/360;
line(x=>Y+Math.sin(ph(x))*amp(x),'#A5B7FF','#3247C9',5,1);line(x=>Y-Math.sin(ph(x))*amp(x),'#66E5C9','#0A8A74',5,1);line(x=>Y,'#FFD9A0','#9A6A15',3.5,0);
for(let i=0;i<days.length;i++){const x=i*1080+540,col=days[i]?'#7D5510':'#FFD9A0';const r=g.createRadialGradient(x,Y,0,x,Y,70);r.addColorStop(0,col+'88');r.addColorStop(1,col+'00');g.fillStyle=r;g.fillRect(x-70,Y-70,140,140);g.fillStyle=col;g.beginPath();g.arc(x,Y,13,0,7);g.fill();g.fillStyle='#fffc';g.beginPath();g.arc(x,Y,5,0,7);g.fill()}
</script>"""

FEATURE = """<!doctype html><meta charset=utf8><style>@font-face{font-family:C;src:url("%(font)s");font-weight:400 700}*{margin:0}
body{width:1024px;height:500px;overflow:hidden;background:#0A0D13;font-family:C;position:relative;color:#F2F4F9}
img{position:absolute;height:640px;right:-300px;top:-52px}
.v{position:absolute;inset:0;background:linear-gradient(90deg,#0A0D13 22%%,#0A0D1300 60%%)}
div.t{position:absolute;left:72px;top:150px}h1{font-size:82px;letter-spacing:-.035em;line-height:1.05}p{font-size:29px;line-height:1.5;color:#B3BBCC;margin-top:20px;letter-spacing:-.01em;word-break:keep-all}
</style><body><img src="%(staff)s"><div class=v></div><div class=t><h1>Caduceus</h1><p>%(words)s</p></div>"""


def shot(html, out, w, h):
    for _ in range(3):
        with tempfile.TemporaryDirectory(ignore_cleanup_errors=True) as t:
            page = pathlib.Path(t) / "p.html"; page.write_text(html, encoding="utf8")
            r = subprocess.run([CHROME, "--headless=new", "--hide-scrollbars", "--no-first-run", "--disable-extensions", "--allow-file-access-from-files", f"--user-data-dir={t}/u", f"--window-size={w},{h}",
                                "--virtual-time-budget=8000", "--timeout=40000", f"--screenshot={out}", page.as_uri()], capture_output=True, text=True, encoding="utf8", errors="replace", timeout=90)
        if pathlib.Path(out).exists() and max(hi for _, hi in Image.open(out).convert("RGB").getextrema()) > 0: return
    sys.exit("not drawn: " + r.stderr[-800:])


def save(im, to):
    to.parent.mkdir(parents=True, exist_ok=True); im.convert("RGB").save(to, optimize=True)


def main():
    font = (ROOT / "docs/assets/caduceus-sans.woff2").as_uri()
    if "--web" in sys.argv:
        for lang, look in (("ko/", ""), ("", "en")):
            for scene, _, _, _ in ROW:
                for day in ("night", "day"):
                    src = SHOTS / f"{scene}-store{look}{'day' if day == 'day' else ''}.png"
                    im = Image.open(src).convert("RGB").resize((720, round(720 * Image.open(src).height / Image.open(src).width)), Image.LANCZOS)
                    to = ROOT / f"docs/assets/screens/{lang}{FILES[scene]}{'-day' if day == 'day' else ''}.webp"; to.parent.mkdir(parents=True, exist_ok=True); im.save(to, quality=84, method=6)
        return
    with tempfile.TemporaryDirectory(ignore_cleanup_errors=True) as t:
        for loc, i, look, size in (("ko-KR", 2, "", 74), ("en-US", 3, "en", 70)):
            body = top = ""
            for n, row in enumerate(ROW):
                scene, kind = row[0], row[1]; src = (SHOTS / f"{scene}-store{look}{'day' if kind == 'day' else ''}.png").as_uri()
                body += f'<div class="p {kind}" style="left:{n * W}px"></div>'
                top += f'<div class="p {kind}" style="left:{n * W}px;background:none"><h1>{row[i]}</h1><div class=s><img src="{src}"></div></div>'
            html = PAGE % dict(font=font, w=W * len(ROW), h=H, body=body, top=top, size=size, days=str([int(r[1] == "day") for r in ROW]))
            png = pathlib.Path(t) / f"{loc}.png"; shot(html, png, W * len(ROW), H); im = Image.open(png)
            to = ROOT / f"fastlane/metadata/android/{loc}/images/phoneScreenshots"
            for old in to.glob("*.png"): old.unlink()
            for n, row in enumerate(ROW): save(im.crop((n * W, 0, (n + 1) * W, H)), to / f"{n + 1}_{FILES[row[0]]}.png")
            words = "내 서버의 Hermes Agent를<br>폰에서 씁니다. 비공식 앱입니다." if loc == "ko-KR" else "Your own Hermes Agent server,<br>in your pocket. Unofficial app."
            f = pathlib.Path(t) / "f.png"; shot(FEATURE % dict(font=font, staff=(STILLS / "staff_work_night.png").as_uri(), words=words), f, 1024, 500)
            save(Image.open(f), ROOT / f"fastlane/metadata/android/{loc}/images/featureGraphic.png")
    print("made")


main()
