#!/usr/bin/env python3
"""Print a QR code and connection code for the Caduceus app (standard library only).

One line on the Hermes server finds the address and username by itself and prints a QR:

    curl -fsSL https://github.com/jeiel85/caduceus-android/releases/latest/download/caduceus-link.py | python3 -

Scan it with the app's "Scan QR" button or the phone camera, or paste the printed code.

Options (after `python3 -` when piped):

    --url https://host.tailnet.ts.net:9443    use this dashboard address instead of detecting it
    --ssh ubuntu@203.0.113.5 [--remote 127.0.0.1:9119]
                                             connect through the app's SSH tunnel instead
    --user NAME / --name LABEL / --port 9119 dashboard username, label in the app, dashboard port
    --include-password                       also embed the dashboard password (a QR on screen
                                             can be photographed, so it is off by default)

Detection, in order: the HTTPS address of a `tailscale serve` rule that points at the dashboard
port; else the dashboard port on this machine's Tailscale IP. The username comes from
$HERMES_DASHBOARD_BASIC_AUTH_USERNAME, then from a running Hermes Docker container, then from
~/.hermes/.env. Nothing is sent anywhere: the script only reads local state and prints.
"""
import argparse
import base64
import getpass
import json
import os
import socket
import ssl
import subprocess
import sys
import urllib.error
import urllib.parse
import urllib.request

SETUP_PAGE = "https://jeiel85.github.io/caduceus-android/connect.html"
USER_VAR = "HERMES_DASHBOARD_BASIC_AUTH_USERNAME"
PASS_VAR = "HERMES_DASHBOARD_BASIC_AUTH_PASSWORD"


# ---------------------------------------------------------------- connection code

def build(name, url, user, password=None, ssh=None, remote=None, login=None) -> str:
    """base64url(JSON) in the format the app reads (docs/DESIGN.md §5.5, ConnectLinkTest)."""
    payload = {"v": 1, "n": name, "u": url or "", "l": user or ""}
    if password:
        payload["p"] = password
    if ssh:
        suser, _, hostport = ssh.rpartition("@")
        host, _, port = hostport.partition(":")
        rhost, _, rport = (remote or "127.0.0.1:9119").partition(":")
        payload["s"] = {"h": host, "o": int(port or 22), "l": suser or login or getpass.getuser(),
                        "r": rhost, "q": int(rport or 9119)}
    raw = json.dumps(payload, separators=(",", ":")).encode()
    return base64.urlsafe_b64encode(raw).decode().rstrip("=")


# ---------------------------------------------------------------- detection

def run(cmd):
    """stdout of a command, or None if it is missing, fails or hangs."""
    try:
        p = subprocess.run(cmd, stdout=subprocess.PIPE, stderr=subprocess.DEVNULL,
                           universal_newlines=True, timeout=10)
    except (OSError, subprocess.TimeoutExpired):
        return None
    return p.stdout if p.returncode == 0 else None


def run_maybe_sudo(cmd):
    # Never prompts: `sudo -n` fails at once when a password would be needed.
    out = run(cmd)
    return out if out is not None else run(["sudo", "-n"] + cmd)


def proxy_port(target):
    """Port of a `tailscale serve` proxy target such as http://127.0.0.1:9119, 127.0.0.1:9119 or 9119."""
    t = str(target).strip()
    if t.isdigit():
        return int(t)
    if "://" not in t:
        t = "http://" + t
    try:
        return urllib.parse.urlsplit(t).port
    except ValueError:
        return None


def serve_urls(status, port):
    """HTTPS addresses in `tailscale serve status --json` output whose proxy goes to `port`."""
    urls = []
    for hostport, conf in sorted((status or {}).get("Web", {}).items()):
        handlers = (conf or {}).get("Handlers", {}) or {}
        h = handlers.get("/") or {}
        if proxy_port(h.get("Proxy", "")) == port:
            urls.append("https://" + (hostport[:-4] if hostport.endswith(":443") else hostport))
    return urls


def port_open(host, port):
    try:
        with socket.create_connection((host, port), timeout=2):
            return True
    except OSError:
        return False


def detect_url(port):
    """(url, how) or (None, reason)."""
    if run(["tailscale", "version"]) is None:
        return None, "Tailscale is not installed on this machine"
    out = run_maybe_sudo(["tailscale", "serve", "status", "--json"])
    if out:
        try:
            urls = serve_urls(json.loads(out), port)
        except ValueError:
            urls = []
        if urls:
            return urls[0], "tailscale serve"
    ip = (run(["tailscale", "ip", "-4"]) or "").strip().splitlines()
    if ip and port_open(ip[0], port):
        return "http://%s:%d" % (ip[0], port), "Tailscale IP (traffic is encrypted by Tailscale)"
    return None, "no `tailscale serve` rule points at port %d and the port is not open on the Tailscale IP" % port


def hermes_container_env():
    """Environment of the first running container that looks like Hermes, else {}."""
    ps = run_maybe_sudo(["docker", "ps", "--format", "{{.ID}} {{.Image}} {{.Names}}"])
    for line in (ps or "").splitlines():
        cid, _, rest = line.partition(" ")
        if "hermes" not in rest.lower():
            continue
        raw = run_maybe_sudo(["docker", "inspect", "-f", "{{json .Config.Env}}", cid])
        try:
            pairs = json.loads(raw or "[]") or []
        except ValueError:
            continue
        env = dict(p.split("=", 1) for p in pairs if "=" in p)
        if USER_VAR in env:
            return env
    return {}


def dotenv(path):
    env = {}
    try:
        with open(os.path.expanduser(path), encoding="utf-8") as f:
            for line in f:
                line = line.strip()
                if line.startswith("export "):
                    line = line[7:]
                if "=" in line and not line.startswith("#"):
                    k, v = line.split("=", 1)
                    env[k.strip()] = v.strip().strip("'\"")
    except OSError:
        pass
    return env


def credentials_sources():
    """Places that may hold the dashboard sign-in, in order (each read lazily)."""
    yield "environment", lambda: os.environ
    yield "Docker container", hermes_container_env
    yield "~/.hermes/.env", lambda: dotenv("~/.hermes/.env")


def detect(var):
    for where, load in credentials_sources():
        value = load().get(var)
        if value:
            return value, where
    return None, None


def reachable(url):
    """True if anything answers HTTP at the dashboard address (401 counts: it is up)."""
    try:
        urllib.request.urlopen(url.rstrip("/") + "/api/status", timeout=5, context=ssl.create_default_context())
        return True
    except urllib.error.HTTPError:
        return True
    except (urllib.error.URLError, OSError, ValueError):
        return False


# ---------------------------------------------------------------- QR code (byte mode, ISO/IEC 18004)

# Per error-correction level L, M, Q, H; index = version (1..40).
_ECC_PER_BLOCK = (
    (-1, 7, 10, 15, 20, 26, 18, 20, 24, 30, 18, 20, 24, 26, 30, 22, 24, 28, 30, 28, 28, 28, 28, 30, 30, 26, 28, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30),
    (-1, 10, 16, 26, 18, 24, 16, 18, 22, 22, 26, 30, 22, 22, 24, 24, 28, 28, 26, 26, 26, 26, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28),
    (-1, 13, 22, 18, 26, 18, 24, 18, 22, 20, 24, 28, 26, 24, 20, 30, 24, 28, 28, 26, 30, 28, 30, 30, 30, 30, 28, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30),
    (-1, 17, 28, 22, 16, 22, 28, 26, 26, 24, 28, 24, 28, 22, 24, 24, 30, 28, 28, 26, 28, 30, 24, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30),
)
_NUM_BLOCKS = (
    (-1, 1, 1, 1, 1, 1, 2, 2, 2, 2, 4, 4, 4, 4, 4, 6, 6, 6, 6, 7, 8, 8, 9, 9, 10, 12, 12, 12, 13, 14, 15, 16, 17, 18, 19, 19, 20, 21, 22, 24, 25),
    (-1, 1, 1, 1, 2, 2, 4, 4, 4, 5, 5, 5, 8, 9, 9, 10, 10, 11, 13, 14, 16, 17, 17, 18, 20, 21, 23, 25, 26, 28, 29, 31, 33, 35, 37, 38, 40, 43, 45, 47, 49),
    (-1, 1, 1, 2, 2, 4, 4, 6, 6, 8, 8, 8, 10, 12, 16, 12, 17, 16, 18, 21, 20, 23, 23, 25, 27, 29, 34, 34, 35, 38, 40, 43, 45, 48, 51, 53, 56, 59, 62, 65, 68),
    (-1, 1, 1, 2, 4, 4, 4, 5, 6, 8, 8, 11, 11, 16, 16, 18, 16, 19, 21, 25, 25, 25, 34, 30, 32, 35, 37, 40, 42, 45, 48, 51, 54, 57, 60, 63, 66, 70, 74, 77, 81),
)
_FORMAT_ECL = (1, 0, 3, 2)  # L, M, Q, H as written in the format bits


def _raw_modules(ver):
    n = (16 * ver + 128) * ver + 64
    if ver >= 2:
        k = ver // 7 + 2
        n -= (25 * k - 10) * k - 55
        if ver >= 7:
            n -= 36
    return n


def _data_codewords(ver, ecl):
    return _raw_modules(ver) // 8 - _ECC_PER_BLOCK[ecl][ver] * _NUM_BLOCKS[ecl][ver]


def _gf_mul(x, y):
    z = 0
    for i in reversed(range(8)):
        z = (z << 1) ^ ((z >> 7) * 0x11D)
        z ^= ((y >> i) & 1) * x
    return z


def _rs_divisor(degree):
    result = [0] * (degree - 1) + [1]
    root = 1
    for _ in range(degree):
        for j in range(degree):
            result[j] = _gf_mul(result[j], root)
            if j + 1 < degree:
                result[j] ^= result[j + 1]
        root = _gf_mul(root, 0x02)
    return result


def _rs_remainder(data, divisor):
    result = [0] * len(divisor)
    for b in data:
        factor = b ^ result.pop(0)
        result.append(0)
        for i, coef in enumerate(divisor):
            result[i] ^= _gf_mul(coef, factor)
    return result


def _alignment_positions(ver):
    if ver == 1:
        return []
    size = ver * 4 + 17
    k = ver // 7 + 2
    step = (ver * 8 + k * 3 + 5) // (k * 4 - 4) * 2
    return [6] + sorted(size - 7 - i * step for i in range(k - 1))


def qr_matrix(text):
    """Square list of rows of booleans (True = dark) for `text`, smallest version, ECC >= M."""
    return _qr(text)[0]


def _qr(text):
    """(matrix, version, ecc level index L=0..H=3, mask)."""
    data = text.encode("utf-8")
    for ver in range(1, 41):
        bits_len = 4 + (8 if ver <= 9 else 16) + 8 * len(data)
        if bits_len <= _data_codewords(ver, 1) * 8:
            break
    else:
        raise ValueError("text too long for a QR code")
    ecl = 1
    for better in (2, 3):  # raise the error-correction level while it still fits this version
        if bits_len <= _data_codewords(ver, better) * 8:
            ecl = better

    # Data bits: byte mode, count, bytes, terminator, padding.
    bits = []

    def put(value, n):
        bits.extend((value >> i) & 1 for i in reversed(range(n)))

    put(0b0100, 4)
    put(len(data), 8 if ver <= 9 else 16)
    for b in data:
        put(b, 8)
    capacity = _data_codewords(ver, ecl) * 8
    put(0, min(4, capacity - len(bits)))
    put(0, -len(bits) % 8)
    pad = 0xEC
    while len(bits) < capacity:
        put(pad, 8)
        pad ^= 0xEC ^ 0x11
    codewords = [int("".join(map(str, bits[i:i + 8])), 2) for i in range(0, len(bits), 8)]

    # Split into blocks, add Reed-Solomon codewords, interleave.
    nblocks = _NUM_BLOCKS[ecl][ver]
    ecc_len = _ECC_PER_BLOCK[ecl][ver]
    raw = _raw_modules(ver) // 8
    short = nblocks - raw % nblocks
    short_len = raw // nblocks
    divisor = _rs_divisor(ecc_len)
    blocks, k = [], 0
    for i in range(nblocks):
        n = short_len - ecc_len + (0 if i < short else 1)
        block = codewords[k:k + n]
        k += n
        blocks.append((block, _rs_remainder(block, divisor)))
    final = []
    for i in range(short_len - ecc_len + 1):
        final.extend(b[i] for b, _ in blocks if i < len(b))
    for i in range(ecc_len):
        final.extend(e[i] for _, e in blocks)

    size = ver * 4 + 17
    mod = [[False] * size for _ in range(size)]
    fn = [[False] * size for _ in range(size)]

    def setf(x, y, dark):
        mod[y][x] = dark
        fn[y][x] = True

    for i in range(size):
        setf(6, i, i % 2 == 0)
        setf(i, 6, i % 2 == 0)
    for cx, cy in ((3, 3), (size - 4, 3), (3, size - 4)):
        for dy in range(-4, 5):
            for dx in range(-4, 5):
                x, y = cx + dx, cy + dy
                if 0 <= x < size and 0 <= y < size:
                    setf(x, y, max(abs(dx), abs(dy)) not in (2, 4))
    pos = _alignment_positions(ver)
    last = len(pos) - 1
    for i, ax in enumerate(pos):
        for j, ay in enumerate(pos):
            if (i, j) in ((0, 0), (0, last), (last, 0)):
                continue
            for dy in range(-2, 3):
                for dx in range(-2, 3):
                    setf(ax + dx, ay + dy, max(abs(dx), abs(dy)) != 1)

    def draw_format(mask):
        d = _FORMAT_ECL[ecl] << 3 | mask
        rem = d
        for _ in range(10):
            rem = (rem << 1) ^ ((rem >> 9) * 0x537)
        f = (d << 10 | rem) ^ 0x5412
        bit = lambda i: (f >> i) & 1 == 1
        for i in range(6):
            setf(8, i, bit(i))
        setf(8, 7, bit(6))
        setf(8, 8, bit(7))
        setf(7, 8, bit(8))
        for i in range(9, 15):
            setf(14 - i, 8, bit(i))
        for i in range(8):
            setf(size - 1 - i, 8, bit(i))
        for i in range(8, 15):
            setf(8, size - 15 + i, bit(i))
        setf(8, size - 8, True)

    draw_format(0)  # reserves the format area; redrawn with the chosen mask below
    if ver >= 7:
        rem = ver
        for _ in range(12):
            rem = (rem << 1) ^ ((rem >> 11) * 0x1F25)
        v = ver << 12 | rem
        for i in range(18):
            dark = (v >> i) & 1 == 1
            a, b = size - 11 + i % 3, i // 3
            setf(a, b, dark)
            setf(b, a, dark)

    i = 0
    right = size - 1
    while right >= 1:
        if right == 6:
            right = 5
        for vert in range(size):
            for j in range(2):
                x = right - j
                y = size - 1 - vert if ((right + 1) & 2) == 0 else vert
                if not fn[y][x] and i < len(final) * 8:
                    mod[y][x] = (final[i >> 3] >> (7 - (i & 7))) & 1 == 1
                    i += 1
        right -= 2

    masks = (
        lambda x, y: (x + y) % 2 == 0,
        lambda x, y: y % 2 == 0,
        lambda x, y: x % 3 == 0,
        lambda x, y: (x + y) % 3 == 0,
        lambda x, y: (x // 3 + y // 2) % 2 == 0,
        lambda x, y: x * y % 2 + x * y % 3 == 0,
        lambda x, y: (x * y % 2 + x * y % 3) % 2 == 0,
        lambda x, y: ((x + y) % 2 + x * y % 3) % 2 == 0,
    )

    def masked(m):
        f = masks[m]
        return [[mod[y][x] ^ (not fn[y][x] and f(x, y)) for x in range(size)] for y in range(size)]

    best = None
    for m in range(8):
        draw_format(m)
        grid = masked(m)
        score = _penalty(grid)
        if best is None or score < best[0]:
            best = (score, m)
    draw_format(best[1])
    return masked(best[1]), ver, ecl, best[1]


def _penalty(g):
    n = len(g)
    score = 0
    lines = g + [list(col) for col in zip(*g)]
    finder = ([True, False, True, True, True, False, True, False, False, False, False],
              [False, False, False, False, True, False, True, True, True, False, True])
    for line in lines:
        run_len = 1
        for a, b in zip(line, line[1:]):
            if a == b:
                run_len += 1
            else:
                if run_len >= 5:
                    score += run_len - 2
                run_len = 1
        if run_len >= 5:
            score += run_len - 2
        for i in range(n - 10):
            if line[i:i + 11] in finder:
                score += 40
    for y in range(n - 1):
        for x in range(n - 1):
            if g[y][x] == g[y][x + 1] == g[y + 1][x] == g[y + 1][x + 1]:
                score += 3
    dark = sum(map(sum, g))
    score += abs(dark * 20 - n * n * 10) // (n * n) * 10
    return score


def qr_lines(text, border=4):
    """Terminal rows: two modules per character cell, black on white whatever the theme."""
    m = qr_matrix(text)
    size = len(m) + 2 * border
    full = [[False] * size for _ in range(border)]
    full += [[False] * border + row + [False] * border for row in m]
    full += [[False] * size for _ in range(border + 1)]  # +1: even number of rows
    glyph = {(False, False): " ", (True, False): "▀", (False, True): "▄", (True, True): "█"}
    out = []
    for y in range(0, size + (size % 2), 2):
        row = "".join(glyph[(full[y][x], full[y + 1][x])] for x in range(size))
        out.append("\x1b[30;107m" + row + "\x1b[0m")
    return out


# ---------------------------------------------------------------- main

def say(text=""):
    # Write UTF-8 even under LANG=C, where Python's default stdout encoding cannot print blocks.
    sys.stdout.buffer.write((text + "\n").encode("utf-8"))
    sys.stdout.flush()


def main():
    p = argparse.ArgumentParser(prog="caduceus-link", description="Caduceus connection QR / code")
    p.add_argument("--url", help="dashboard address the phone can reach (skips detection)")
    p.add_argument("--ssh", help="connect through the app's SSH tunnel instead: user@host[:port]")
    p.add_argument("--remote", help="dashboard address as seen from the SSH host (default 127.0.0.1:<port>)")
    p.add_argument("--user", help="dashboard username (default: detected)")
    p.add_argument("--name", default=socket.gethostname() or "Hermes", help="label in the app (default: host name)")
    p.add_argument("--port", type=int, default=9119, help="dashboard port on this machine (default 9119)")
    p.add_argument("--include-password", action="store_true", help="embed the dashboard password in the code")
    p.add_argument("--no-qr", action="store_true", help="print only the code and link")
    args = p.parse_args()

    url, how = args.url, "--url"
    if args.ssh:
        url, how = "", "SSH tunnel to " + args.ssh
    elif not url:
        url, how = detect_url(args.port)
        if not url:
            say("Could not find an address your phone can reach: %s." % how)
            say()
            say("Pick one, then run this again:")
            say("  - Tailscale (recommended), on this server:")
            say("      sudo tailscale serve --bg --https=9443 http://127.0.0.1:%d" % args.port)
            say("  - Give the address yourself:   ... | python3 - --url https://<address>")
            say("  - Use the app's SSH tunnel:    ... | python3 - --ssh <user>@<public IP>")
            sys.exit(1)

    user, user_from = args.user, "--user"
    if not user:
        user, user_from = detect(USER_VAR)

    password = None
    if args.include_password:
        password, _ = detect(PASS_VAR)
        password = password or getpass.getpass("Dashboard password: ")  # reads the terminal, not the pipe

    code = build(args.name, url, user, password, args.ssh, args.remote or "127.0.0.1:%d" % args.port)
    link = "caduceus://connect?d=" + code

    say()
    say("  Name      " + args.name)
    say("  Address   " + (url or "(through SSH)") + "   [" + how + "]")
    say("  Username  " + (user + "   [" + user_from + "]" if user else "(not found - you'll type it in the app)"))
    if url and not reachable(url):
        say("  Note      nothing answered at that address from this machine; check the dashboard is running.")
    say()
    if not args.no_qr:
        for line in qr_lines(link):
            say("  " + line)
        say()
    say("Scan with Caduceus -> Scan QR (or the phone camera), or paste this code in the app:")
    say("  " + link)
    say()
    say("No QR above? Open this page; it draws the QR in your browser and never sends the code anywhere:")
    say("  " + SETUP_PAGE + "#d=" + code)
    if password:
        say()
        say("This code contains your password. Don't share screenshots of it.")
    else:
        say()
        say("The password is not in the code; you'll enter it in the app.")


if __name__ == "__main__":
    main()
