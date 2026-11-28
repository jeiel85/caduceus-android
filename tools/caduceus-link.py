#!/usr/bin/env python3
"""Print a QR code and connection code for the Caduceus app (standard library only).

Run it on the Hermes server (or any machine) and scan the QR with the app's "Scan QR" button
or the phone camera:

    python3 caduceus-link.py --url https://myhost.tailnet.ts.net:9443
    python3 caduceus-link.py --ssh ubuntu@myhost --remote 127.0.0.1:9119
    python3 caduceus-link.py --url https://… --include-password   # also embeds the password

The dashboard username defaults to $HERMES_DASHBOARD_BASIC_AUTH_USERNAME. The password is left
out unless --include-password is given (a QR on screen can be photographed); with that flag it
comes from $HERMES_DASHBOARD_BASIC_AUTH_PASSWORD or a prompt.

QR rendering uses `qrencode` if installed, else the Python `qrcode` package if installed, else it
prints a link to the setup page that draws the QR locally in your browser (the code stays in
the URL fragment, which browsers never send to the server).
"""
import argparse
import base64
import getpass
import json
import os
import shutil
import subprocess
import sys

SETUP_PAGE = "https://jeiel85.github.io/caduceus-android/connect.html"


def build(args) -> str:
    payload = {"v": 1, "n": args.name, "u": args.url or "", "l": args.user or ""}
    if args.include_password:
        pw = os.environ.get("HERMES_DASHBOARD_BASIC_AUTH_PASSWORD") or getpass.getpass("Dashboard password: ")
        payload["p"] = pw
    if args.ssh:
        user, _, hostport = args.ssh.rpartition("@")
        host, _, port = hostport.partition(":")
        rhost, _, rport = (args.remote or "127.0.0.1:9119").partition(":")
        payload["s"] = {"h": host, "o": int(port or 22), "l": user or getpass.getuser(), "r": rhost, "q": int(rport or 9119)}
    if not payload["u"] and "s" not in payload:
        sys.exit("Give --url (dashboard address) or --ssh user@host.")
    raw = json.dumps(payload, separators=(",", ":")).encode()
    return base64.urlsafe_b64encode(raw).decode().rstrip("=")


def show_qr(text: str) -> bool:
    if shutil.which("qrencode"):
        subprocess.run(["qrencode", "-t", "ansiutf8", "-m", "2", text], check=False)
        return True
    try:
        import qrcode  # type: ignore
    except ImportError:
        return False
    q = qrcode.QRCode(border=2)
    q.add_data(text)
    q.print_ascii(invert=True)
    return True


def main():
    p = argparse.ArgumentParser(description="Caduceus connection QR / code")
    p.add_argument("--url", help="dashboard address the phone can reach, e.g. https://host.tailnet.ts.net:9443")
    p.add_argument("--user", default=os.environ.get("HERMES_DASHBOARD_BASIC_AUTH_USERNAME"), help="dashboard username")
    p.add_argument("--name", default=os.uname().nodename if hasattr(os, "uname") else "Hermes", help="display name in the app")
    p.add_argument("--ssh", help="connect through SSH instead: user@host[:port]")
    p.add_argument("--remote", help="dashboard address as seen from the SSH host (default 127.0.0.1:9119)")
    p.add_argument("--include-password", action="store_true", help="embed the dashboard password in the code")
    args = p.parse_args()

    code = build(args)
    link = "caduceus://connect?d=" + code
    print()
    if not show_qr(link):
        print("No QR renderer found (install `qrencode`). Open this page to see the QR; it is drawn in your browser:")
        print("  " + SETUP_PAGE + "#d=" + code)
    print()
    print("Connection code (paste into Caduceus -> Paste code):")
    print("  " + link)
    if args.include_password:
        print("\nThis code contains your password. Don't share screenshots of it.")


if __name__ == "__main__":
    main()
