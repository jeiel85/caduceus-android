"""Makes docs/index.html (Korean), docs/en.html and docs/assets/staff.js, the page with the app's own moving staff.

  python tools/site/make.py      after tools/store/make.py --web has drawn docs/assets/screens/
Both languages come from one template, so they cannot drift apart. The shader and the gestures are the app's files.
"""
import json
import pathlib

ROOT = pathlib.Path(__file__).resolve().parents[2]
A = ROOT / "app/src/main/assets/staff"
REPO = "https://github.com/jeiel85/caduceus-android"; SITE = "https://jeiel85.github.io/caduceus-android/"
ONE_LINE = f"curl -fsSL {REPO}/releases/latest/download/caduceus-link.py | python3 -"

T = {  # key: (Korean, English)
    "title": ("Caduceus: 내 서버의 Hermes Agent를 폰에서", "Caduceus: your own Hermes Agent, on your phone"),
    "desc": ("직접 운영하는 Hermes Agent 서버에 연결하는 비공식 안드로이드 앱입니다. 대화, 명령 승인, 작업과 자동화를 폰에서 봅니다.", "An unofficial Android app for a Hermes Agent server you run yourself: conversations, command approvals, tasks and automations."),
    "other": ("English", "한국어"), "unofficial": ("셀프호스트 Hermes Agent용 비공식 안드로이드 앱", "An unofficial Android app for self-hosted Hermes Agent"),
    "h1": ("에이전트의 상태가<br>빛으로 보입니다", "See what your agent<br>is doing, as light"),
    "lead": ("Caduceus는 내 서버의 대시보드에 바로 연결합니다. 에이전트와 대화하고, 실행하려는 명령을 읽고 허락하고, 작업과 자동화의 결과를 봅니다.", "Caduceus connects straight to the dashboard on your server. Talk to your agents, read and approve the commands they want to run, and check on tasks and automations."),
    "apk": ("APK 내려받기", "Download the APK"), "src": ("소스 보기", "View the source"),
    "meta": ("Android 8.0 이상, 무료, 오픈소스(MIT). Google Play에서는 비공개 테스트 중입니다.", "Android 8.0 or later, free, open source (MIT). In closed testing on Google Play."),
    "say_rest": ("쉬고 있습니다", "At rest"), "say_think": ("생각하고 있습니다", "Thinking"), "say_work": ("도구를 쓰고 있습니다", "Using a tool"), "say_write": ("답을 쓰고 있습니다", "Writing"),
    "say_ask": ("허락을 기다립니다", "Waiting for you"), "say_lost": ("연결이 끊겼습니다", "Cut off"),
    "try": ("상태를 눌러 지팡이의 몸짓을 볼 수 있습니다.", "Press a state to see the staff act it out."),
    "truth_h": ("서버가 알려 준 것만 보여 줍니다", "Only what your server said"),
    "truth": ("지팡이의 몸짓마다 근거가 되는 서버의 말이 있습니다. 앱이 모르는 것은 흐린 지팡이와 글로 모른다고 표시합니다.", "Every gesture stands for something the server reported. When the app does not know, the staff is dim and the text says so."),
    "gate_h": ("명령을 끝까지 읽고,<br>허락할 만큼만 허락합니다", "Read the whole command,<br>allow as much as you mean"),
    "gate": ("승인 요청은 입력창 자리에 나오므로 대화를 어디까지 올려도 화면에 남습니다. 명령은 줄이지 않고 전부 보여 줍니다.", "An approval takes the place of the message box, so it stays on screen wherever you scroll. The command is never shortened."),
    "once": ("이번만 허용", "Allow once"), "once_d": ("이 명령 한 번만 실행합니다.", "Runs this command, this time."),
    "session": ("이 대화 동안 허용", "Allow for this conversation"), "session_d": ("이 대화에서 같은 종류의 명령을 다시 묻지 않습니다.", "Commands of this kind are not asked about again in this conversation."),
    "always": ("항상 허용", "Always allow"), "always_d": ("이 에이전트의 모든 대화에서 묻지 않습니다. 한 번 더 눌러야 합니다.", "Not asked in any conversation of this agent. Needs a second press."),
    "chat_h": ("대화가 편한 것이 먼저입니다", "A conversation that reads well"),
    "chat": ("글자를 쓰는 동안만 빛이 옆에서 흐르고, 읽을 때는 물러납니다. 마크다운과 코드, 눌러서 펼치는 도구 실행, 인용 답장, 사진과 파일, 음성 입력, 읽어 주기를 지원합니다. 텔레그램과 크론에서 시작한 대화도 이어서 볼 수 있습니다.", "Light runs beside the words while they are written and steps back while you read. Markdown and code, tool calls that unfold, quoted replies, photos and files, voice input, read aloud. Conversations started from Telegram or cron can be continued."),
    "work_h": ("나를 기다리는 일이 먼저 나옵니다", "What waits for you comes first"),
    "work": ("봇이 물어본 작업, 페어링 요청, 실패한 자동화가 홈의 맨 위에 모입니다. 작업은 칸반 보드의 카드로 맡기고 답하며, 자동화는 지금 실행하거나 잠시 멈출 수 있습니다.", "Tasks a bot asked about, pairing requests and failed automations gather at the top of Home. Tasks live on the Hermes kanban board; automations can be run now or paused."),
    "manage_h": ("서버를 살핍니다", "Look after the server"),
    "manage": ("모델별 사용량과 비용, CPU와 메모리와 디스크, 메신저 연결과 페어링, 스킬과 MCP 서버, 로그를 봅니다. 게이트웨이 재시작은 확인을 거칩니다.", "Usage and cost by model, CPU, memory and disk, messengers and pairing, skills and MCP servers, logs. Restarting the gateway asks first."),
    "safe_h": ("비밀번호는 암호화해 폰에만 저장합니다", "Secrets are encrypted and kept on the phone"),
    "safe": ("비밀번호와 토큰과 SSH 키는 Android Keystore로 암호화해 기기에만 저장하고 백업에서 뺍니다. 서버 안에서만 열린 대시보드에는 앱 안의 SSH 터널로 연결하고, 호스트 키가 바뀌면 막습니다. 광고와 분석 도구가 없습니다.", "Passwords, tokens and SSH keys are encrypted with the Android Keystore, kept on the device and left out of backups. Dashboards that only listen on the server are reached through a built-in SSH tunnel that stops when the host key changes. No ads, no analytics."),
    "qr_h": ("QR 하나로 연결합니다", "One QR code to connect"),
    "s1": ("서버에서 이 한 줄을 실행하면 주소와 아이디를 찾아 QR을 띄웁니다. 비밀번호는 넣지 않습니다.", "Run this line on the server. It finds the address and the username and prints a QR code. The password is left out."),
    "s1b": ("실행 전에 읽어 보기", "Read it first"), "s1c": ("브라우저에서 만들기", "Make one in the browser"),
    "s2": ("앱에서 QR 스캔을 누르거나 휴대폰 카메라로 찍습니다.", "Press Scan QR in the app, or use the phone’s camera."), "s3": ("비밀번호를 넣고 연결을 누릅니다.", "Type the password and press Connect."),
    "need_h": ("준비할 것", "What you need"),
    "n1": ("Hermes Agent v0.23 이상과 대시보드(<code>hermes dashboard</code>). 로그인은 <code>HERMES_DASHBOARD_BASIC_AUTH_USERNAME</code>과 <code>…_PASSWORD</code>로 정합니다.", "Hermes Agent v0.23 or later with its dashboard (<code>hermes dashboard</code>). Set the sign-in with <code>HERMES_DASHBOARD_BASIC_AUTH_USERNAME</code> and <code>…_PASSWORD</code>."),
    "n2": ("폰에서 서버에 닿는 길. Tailscale이라면 아래 한 줄로 사설망에만 엽니다. 앱 안의 SSH 터널을 써도 됩니다.", "A way for the phone to reach the server. With Tailscale this line opens it on your private network only. The built-in SSH tunnel works too."),
    "foot": ("Caduceus는 독립 비공식 클라이언트이며 Nous Research와 관계가 없습니다. Hermes Agent는 Nous Research의 프로젝트입니다.", "Caduceus is an independent, unofficial client and is not affiliated with Nous Research. Hermes Agent is a project of Nous Research."),
    "qr_page": ("연결 QR 만들기", "Make a connection QR"), "privacy": ("개인정보 처리방침", "Privacy policy"), "issues": ("문제 신고", "Report a problem"), "copy": ("복사", "Copy"), "copied": ("복사됨", "Copied"),
    "sample": ("화면의 대화와 서버 이름은 지어낸 것입니다.", "Conversations and server names in the pictures are made up."),
}

CSS = """@font-face{font-family:Caduceus;src:url(caduceus-sans.woff2) format("woff2");font-weight:400 700;font-display:swap}
:root{--ground:#F1F4F8;--raised:#fff;--ink:#0F1420;--soft:#424C61;--hair:#CFD7E3;--you:#3247C9;--onyou:#fff;--agent:#056C5C;--rod:#7D5510;--gate:#B2380B;--sunk:#E7ECF4;color-scheme:light}
@media(prefers-color-scheme:dark){:root{--ground:#0A0D13;--raised:#131823;--ink:#F2F4F9;--soft:#B3BBCC;--hair:#262E3D;--you:#A5B7FF;--onyou:#0B1434;--agent:#66E5C9;--rod:#FFD9A0;--gate:#FF9166;--sunk:#05070B;color-scheme:dark}}
*{box-sizing:border-box}html{scroll-behavior:smooth;-webkit-text-size-adjust:100%}
body{margin:0;background:var(--ground);color:var(--ink);font:17px/1.68 Caduceus,system-ui,sans-serif;word-break:keep-all;overflow-wrap:break-word;letter-spacing:-.005em}
a{color:var(--you);text-underline-offset:3px}a:focus-visible,button:focus-visible{outline:3px solid var(--you);outline-offset:3px}
h1,h2{line-height:1.2;letter-spacing:-.03em;margin:0;text-wrap:balance}h1{font-size:clamp(38px,6.4vw,70px)}h2{font-size:clamp(28px,4vw,44px)}p{margin:0}
.wrap{max-width:1120px;margin:0 auto;padding:0 24px}
header{position:relative;z-index:2;display:flex;align-items:center;justify-content:space-between;padding:20px 0;font-weight:600}
header a{color:var(--ink);text-decoration:none}header .b{display:flex;align-items:center;gap:10px;font-size:19px}header img{width:32px;height:32px;border-radius:8px}nav a{margin-left:20px;font-size:15px}
.hero{position:relative;overflow:hidden;min-height:min(860px,100svh)}
.hero canvas,.hero .still{position:absolute;inset:0;width:100%;height:100%;object-fit:cover}
.hero .wrap{position:relative;z-index:1}.say{padding-top:clamp(20px,9vh,90px);max-width:560px}
.say h1{max-width:none;margin-right:-90px}.say .eyebrow{color:var(--ink);font-weight:600;margin-bottom:14px}.say .lead{color:color-mix(in srgb,var(--ink) 82%,var(--ground));font-size:19px;margin:22px 0 28px}
.btns{display:flex;flex-wrap:wrap;gap:12px}.btn{display:inline-flex;align-items:center;min-height:52px;padding:0 24px;border-radius:30px;font-weight:600;text-decoration:none;border:1.5px solid var(--hair);color:var(--ink);background:var(--raised)}
.btn.on{background:var(--you);border-color:var(--you);color:var(--onyou)}.meta{color:color-mix(in srgb,var(--ink) 78%,var(--ground));font-size:15px;margin-top:18px}
.states{display:flex;flex-wrap:wrap;gap:8px;margin:34px 0 8px}.states button{font:600 15px/1 Caduceus,system-ui,sans-serif;min-height:44px;padding:0 16px;border-radius:24px;border:1.5px solid var(--hair);background:color-mix(in srgb,var(--ground) 72%,transparent);color:var(--ink);cursor:pointer}
.states button[aria-pressed=true]{border-color:var(--you);background:color-mix(in srgb,var(--you) 20%,var(--ground))}.try{color:color-mix(in srgb,var(--ink) 78%,var(--ground));font-size:14px;padding-bottom:56px}
main{position:relative}
main::before{content:"";position:absolute;top:0;bottom:0;left:max(24px,calc(50% - 536px));width:2px;background:linear-gradient(var(--rod),color-mix(in srgb,var(--rod) 35%,transparent));opacity:.6}
section{position:relative;padding:72px 0}section .wrap{padding-left:64px}
section h2::before{content:"";position:absolute;left:max(17px,calc(50% - 543px));margin-top:.42em;width:16px;height:16px;border-radius:50%;background:var(--c,var(--rod));box-shadow:0 0 0 6px var(--ground),0 0 26px var(--c,var(--rod))}
section p{color:var(--soft);margin-top:18px;max-width:36em}
.two{display:grid;grid-template-columns:1fr minmax(240px,340px);gap:64px;align-items:center}
.ph{display:block;width:100%;height:auto;border-radius:34px;border:2px solid var(--hair)}
.reach{list-style:none;padding:0;margin:32px 0 0;max-width:520px}.reach li{padding:16px 0 18px;border-top:1px solid var(--hair)}.reach b{font-size:18px}.reach span{display:block;color:var(--soft);font-size:15px}
.reach i{display:block;height:14px;margin-top:10px;position:relative}.reach i::before{content:"";position:absolute;left:0;top:2px;width:11px;height:11px;border-radius:50%;background:var(--c)}.reach i::after{content:"";position:absolute;left:5px;top:6px;height:3px;width:var(--w);background:var(--c);border-radius:2px}
.row{display:flex;gap:18px;overflow-x:auto;padding:36px 0 8px;scroll-snap-type:x proximity}.row picture{flex:0 0 min(260px,62vw);scroll-snap-align:start}
ol.steps{margin:28px 0 0;padding:0;list-style:none;counter-reset:s;max-width:720px}ol.steps li{counter-increment:s;padding:16px 0 16px 48px;position:relative;border-top:1px solid var(--hair);color:var(--soft)}ol.steps li::before{content:counter(s);position:absolute;left:6px;top:16px;font-weight:700;color:var(--you)}
pre{position:relative;margin:12px 0;padding:16px 84px 16px 18px;border-radius:14px;background:var(--sunk);color:var(--ink);font:14px/1.6 ui-monospace,Consolas,monospace;overflow-x:auto;white-space:pre-wrap;word-break:break-all}
pre button{position:absolute;right:8px;top:8px;min-height:36px;padding:0 14px;border-radius:18px;border:1.5px solid var(--hair);background:var(--raised);color:var(--ink);font:600 13px Caduceus,system-ui,sans-serif;cursor:pointer}
code{font-family:ui-monospace,Consolas,monospace;font-size:.9em}footer{padding:48px 0 64px;color:var(--soft);font-size:15px}footer .l{display:flex;flex-wrap:wrap;gap:8px 20px;margin-top:12px}
@media(max-width:820px){.hero canvas,.hero .still{height:52svh}.say h1{margin-right:0}.two{grid-template-columns:1fr;gap:36px}.two .ph{max-width:280px}.say{padding-top:46svh}.say .eyebrow{font-size:15px}section{padding:52px 0}section .wrap{padding-left:56px}.hero{min-height:0}nav a{margin-left:14px}}
"""

JS = """// Made by tools/site/make.py from the app's own files (app/src/main/assets/staff). Do not edit by hand.
(function(){
var F=%s,P=JSON.parse(F["poses.json"]),K=JSON.parse(F["inks.json"]);
var c=document.getElementById("staff"),g=c&&c.getContext("webgl2",{antialias:false,alpha:false});if(!g)return;
var p=g.createProgram();[["staff.vert",g.VERTEX_SHADER],["staff.frag",g.FRAGMENT_SHADER]].forEach(function(a){var o=g.createShader(a[1]);g.shaderSource(o,F[a[0]]);g.compileShader(o);g.attachShader(p,o)});
g.linkProgram(p);if(!g.getProgramParameter(p,g.LINK_STATUS))return;g.useProgram(p);
g.bindBuffer(g.ARRAY_BUFFER,g.createBuffer());g.bufferData(g.ARRAY_BUFFER,new Float32Array([-1,-1,1,-1,-1,1,1,1]),g.STATIC_DRAW);g.enableVertexAttribArray(0);g.vertexAttribPointer(0,2,g.FLOAT,false,0,0);
var L={};function u(n){var v=[].slice.call(arguments,1);L[n]=L[n]||g.getUniformLocation(p,n);g["uniform"+v.length+"f"].apply(g,[L[n]].concat(v))}
function rgb(h){return[0,2,4].map(function(i){return parseInt(h.slice(i,i+2),16)/255})}
var dark=matchMedia("(prefers-color-scheme: dark)"),calm=matchMedia("(prefers-reduced-motion: reduce)"),pose="rest",now=null,turn=.9,flow=0,last=0,T=0,seen=true;
function flat(o){return[].concat(o.light,o.coil,o.flow,o.wing,o.gone,o.pace)}
function frame(ms){
  var dt=Math.min(.05,(ms-last)/1000||0);last=ms;T+=dt;var to=flat(P[pose]),k=calm.matches||!now?1:1-Math.exp(-dt*3);
  now=now?now.map(function(v,i){return v+(to[i]-v)*k}):to.slice();var n=now,ask=pose=="ask";
  var b=.5+.5*Math.sin(T*(ask?2.1:1.7));
  if(ask){var at=-n[4]*(n[9]+.07)*6.28318;at+=Math.round((turn-at)/Math.PI)*Math.PI;turn+=(at-turn)*(calm.matches?1:1-Math.exp(-dt*6))}else if(!calm.matches)turn+=n[14]*dt;
  if(!calm.matches)flow+=n[15]*dt;
  var r=c.getBoundingClientRect(),d=Math.min(devicePixelRatio||1,1.5),W=Math.round(r.width*d),H=Math.round(r.height*d);if(c.width!=W||c.height!=H){c.width=W;c.height=H}
  var narrow=r.width<821,i=K[dark.matches?"night":"day"],unit=narrow?Math.min(120,r.width*.3,r.height*.25):Math.min(210,r.height*.25);
  u("uSize",r.width,r.height);u("uRod",narrow?r.width/2:r.width*.73,narrow?96:r.height*.2,r.height*1.02,unit);u("uFade",150,0);u("uTime",T);u("uDay",dark.matches?0:1);
  u.apply(0,["uGround"].concat(rgb(i.ground)));u.apply(0,["uHaze"].concat(rgb(i.haze)));u.apply(0,["uRodInk"].concat(rgb(i.rod)));u.apply(0,["uYou"].concat(rgb(i.you)));u.apply(0,["uAgent"].concat(rgb(i.agent)));u.apply(0,["uGateInk"].concat(rgb(i.gate)));
  u("uLight",n[0],n[1]*(pose=="think"?.75+.35*b:1),n[2],b);u("uCoil",n[4],n[5],n[6],turn);u("uFlow",flow,n[7],n[8],n[9]);u("uWing",n[10],n[11],calm.matches?0:Math.sin(T*1.3)*.5*n[16]);u("uGone",n[12],n[13]);
  g.viewport(0,0,W,H);g.drawArrays(g.TRIANGLE_STRIP,0,4);if(seen&&!calm.matches&&!document.hidden)requestAnimationFrame(frame)
}
function go(){last=performance.now();requestAnimationFrame(frame)}
document.querySelectorAll(".states button").forEach(function(b){b.onclick=function(){pose=b.dataset.pose;document.querySelectorAll(".states button").forEach(function(o){o.setAttribute("aria-pressed",o==b)});if(calm.matches)go()}});
new IntersectionObserver(function(e){var was=seen;seen=e[0].isIntersecting;if(seen&&!was)go()}).observe(c);
document.addEventListener("visibilitychange",function(){if(!document.hidden&&seen)go()});dark.addEventListener("change",go);addEventListener("resize",function(){if(calm.matches)go()});
c.style.opacity=1;go();
})();
document.querySelectorAll("pre[data-copy]").forEach(function(pre){var t=pre.textContent,b=document.createElement("button"),w=pre.dataset.copy.split("|");b.type="button";b.textContent=w[0];pre.appendChild(b);
b.onclick=function(){navigator.clipboard.writeText(t).then(function(){b.textContent=w[1];setTimeout(function(){b.textContent=w[0]},1600)})}});
"""


def page(ko):
    t = {k: v[0 if ko else 1] for k, v in T.items()}; dir_ = "assets/screens/ko/" if ko else "assets/screens/"

    def pic(name, alt, lazy=True):
        return f'<picture><source srcset="{dir_}{name}.webp" media="(prefers-color-scheme: dark)"><img class="ph" src="{dir_}{name}-day.webp" width="720" height="1402" alt="{alt}"{" loading=lazy" if lazy else ""}></picture>'
    moods = "".join(f'<button type="button" data-pose="{m}" aria-pressed="{"true" if m == "rest" else "false"}">{t["say_" + m]}</button>' for m in ("rest", "think", "work", "write", "ask", "lost"))
    copy = f'{t["copy"]}|{t["copied"]}'
    return f"""<!doctype html>
<!-- Made by tools/site/make.py. Edit that file, not this one. -->
<html lang="{'ko' if ko else 'en'}">
<head>
<meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1">
<title>{t['title']}</title><meta name="description" content="{t['desc']}">
<meta name="theme-color" content="#0A0D13" media="(prefers-color-scheme: dark)"><meta name="theme-color" content="#F1F4F8">
<link rel="icon" href="assets/icon.png" type="image/png"><link rel="apple-touch-icon" href="assets/apple-touch-icon.png"><link rel="alternate" hreflang="{'en' if ko else 'ko'}" href="{SITE}{'en.html' if ko else ''}">
<meta property="og:title" content="{t['title']}"><meta property="og:description" content="{t['desc']}"><meta property="og:image" content="{SITE}assets/{'card-ko' if ko else 'card'}.png">
<link rel="stylesheet" href="assets/site.css">
</head>
<body>
<div class="hero">
<picture><source srcset="assets/staff-night.webp" media="(prefers-color-scheme: dark)"><img class="still" src="assets/staff-day.webp" alt=""></picture>
<canvas id="staff" aria-hidden="true" style="opacity:0"></canvas>
<div class="wrap">
<header><a class="b" href="{'./' if ko else 'en.html'}"><img src="assets/icon.png" alt="">Caduceus</a><nav><a href="{REPO}">GitHub</a><a href="{'en.html' if ko else './'}" lang="{'en' if ko else 'ko'}">{t['other']}</a></nav></header>
<div class="say"><p class="eyebrow">{t['unofficial']}</p><h1>{t['h1']}</h1><p class="lead">{t['lead']}</p>
<div class="btns"><a class="btn on" href="{REPO}/releases/latest">{t['apk']}</a><a class="btn" href="connect.html">{t['qr_page']}</a></div><p class="meta">{t['meta']}</p>
<div class="states" role="group" aria-label="{t['try']}">{moods}</div><p class="try">{t['try']}</p></div>
</div></div>
<main>
<section style="--c:var(--rod)"><div class="wrap"><h2>{t['truth_h']}</h2><p>{t['truth']}</p></div></section>
<section style="--c:var(--gate)"><div class="wrap two"><div><h2>{t['gate_h']}</h2><p>{t['gate']}</p>
<ul class="reach"><li style="--c:var(--you);--w:0"><b>{t['once']}</b><span>{t['once_d']}</span><i></i></li><li style="--c:var(--rod);--w:52%"><b>{t['session']}</b><span>{t['session_d']}</span><i></i></li><li style="--c:var(--gate);--w:100%"><b>{t['always']}</b><span>{t['always_d']}</span><i></i></li></ul></div>{pic('approval', t['gate_h'].replace('<br>', ' '))}</div></section>
<section style="--c:var(--agent)"><div class="wrap two"><div><h2>{t['chat_h']}</h2><p>{t['chat']}</p></div>{pic('chat', t['chat_h'])}</div></section>
<section style="--c:var(--gate)"><div class="wrap"><h2>{t['work_h']}</h2><p>{t['work']}</p><div class="row">{pic('home', t['work_h'])}{pic('chats', '')}{pic('tasks', '')}{pic('automations', '')}</div></div></section>
<section style="--c:var(--you)"><div class="wrap two"><div><h2>{t['manage_h']}</h2><p>{t['manage']}</p></div>{pic('usage', t['manage_h'])}</div></section>
<section style="--c:var(--rod)"><div class="wrap"><h2>{t['safe_h']}</h2><p>{t['safe']}</p></div></section>
<section id="connect" style="--c:var(--you)"><div class="wrap two"><div><h2>{t['qr_h']}</h2>
<ol class="steps"><li>{t['s1']}<pre data-copy="{copy}">{ONE_LINE}</pre><a href="{REPO}/blob/main/tools/caduceus-link.py">{t['s1b']}</a>, <a href="connect.html">{t['s1c']}</a></li><li>{t['s2']}</li><li>{t['s3']}</li></ol></div>{pic('connect', t['qr_h'])}</div></section>
<section id="setup" style="--c:var(--agent)"><div class="wrap"><h2>{t['need_h']}</h2><ol class="steps"><li>{t['n1']}</li><li>{t['n2']}<pre data-copy="{copy}">tailscale serve --bg --https=9443 http://127.0.0.1:9119</pre></li></ol></div></section>
</main>
<footer><div class="wrap"><p>{t['foot']}</p><p>{t['sample']}</p><div class="l"><a href="connect.html">{t['qr_page']}</a><a href="privacy.html{'#ko' if ko else ''}">{t['privacy']}</a><a href="{REPO}/issues">{t['issues']}</a><a href="{REPO}">{t['src']}</a><span>© 2026-2027 jeiel85</span></div></div></footer>
<script src="assets/staff.js" defer></script>
</body>
</html>
"""


def main():
    docs = ROOT / "docs"
    w = lambda p, s: p.write_text(s, encoding="utf8", newline="\n")
    w(docs / "index.html", page(True)); w(docs / "en.html", page(False)); w(docs / "assets/site.css", CSS)
    w(docs / "assets/staff.js", JS % json.dumps({p.name: p.read_text(encoding="utf8") for p in sorted(A.iterdir())}))
    from PIL import Image
    for k in ("night", "day"): Image.open(ROOT / f"app/src/main/res/drawable-nodpi/staff_rest_{k}.webp").save(docs / f"assets/staff-{k}.webp", quality=84, method=6)
    for loc, name in (("ko-KR", "card-ko"), ("en-US", "card")): Image.open(ROOT / f"fastlane/metadata/android/{loc}/images/featureGraphic.png").save(docs / f"assets/{name}.png", optimize=True)
    print("made docs/index.html, docs/en.html")


main()
