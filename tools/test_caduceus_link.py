"""Tests for caduceus-link.py: python3 tools/test_caduceus_link.py"""
import importlib.util
import os
import tempfile
import unittest

_spec = importlib.util.spec_from_file_location("caduceus_link", os.path.join(os.path.dirname(__file__), "caduceus-link.py"))
link = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(link)


class BuildTest(unittest.TestCase):
    # Same fixtures as app/src/test/.../ConnectLinkTest.kt: the app must keep reading these.
    def test_url_code(self):
        self.assertEqual(
            link.build("My Hermes", "https://host.tailnet.ts.net:9443", "demo"),
            "eyJ2IjoxLCJuIjoiTXkgSGVybWVzIiwidSI6Imh0dHBzOi8vaG9zdC50YWlsbmV0LnRzLm5ldDo5NDQzIiwibCI6ImRlbW8ifQ")

    def test_ssh_code(self):
        self.assertEqual(
            link.build("A1", "", "demo", None, "ubuntu@hermes-a1:2200", "127.0.0.1:9119"),
            "eyJ2IjoxLCJuIjoiQTEiLCJ1IjoiIiwibCI6ImRlbW8iLCJzIjp7ImgiOiJoZXJtZXMtYTEiLCJvIjoyMjAwLCJsIjoidWJ1bnR1IiwiciI6IjEyNy4wLjAuMSIsInEiOjkxMTl9fQ")


class DetectTest(unittest.TestCase):
    def test_serve_urls_match_dashboard_port(self):
        status = {"TCP": {"443": {"HTTPS": True}, "9443": {"HTTPS": True}},
                  "Web": {"box.tail1.ts.net:9443": {"Handlers": {"/": {"Proxy": "http://100.64.0.1:9119"}}},
                          "box.tail1.ts.net:8443": {"Handlers": {"/": {"Proxy": "http://127.0.0.1:9120"}}},
                          "box.tail1.ts.net:443": {"Handlers": {"/": {"Proxy": "127.0.0.1:9119"}}}}}
        self.assertEqual(link.serve_urls(status, 9119), ["https://box.tail1.ts.net", "https://box.tail1.ts.net:9443"])
        self.assertEqual(link.serve_urls(status, 1234), [])
        self.assertEqual(link.serve_urls({}, 9119), [])

    def test_proxy_port_forms(self):
        self.assertEqual(link.proxy_port("http://127.0.0.1:9119"), 9119)
        self.assertEqual(link.proxy_port("127.0.0.1:9119"), 9119)
        self.assertEqual(link.proxy_port("9119"), 9119)
        self.assertIsNone(link.proxy_port("text:/srv/hi"))

    def test_dotenv(self):
        with tempfile.NamedTemporaryFile("w", suffix=".env", delete=False) as f:
            f.write("# c\nexport HERMES_DASHBOARD_BASIC_AUTH_USERNAME='admin'\nOTHER=1\n")
        try:
            self.assertEqual(link.dotenv(f.name)["HERMES_DASHBOARD_BASIC_AUTH_USERNAME"], "admin")
        finally:
            os.unlink(f.name)
        self.assertEqual(link.dotenv("/nonexistent/.env"), {})


class QrTest(unittest.TestCase):
    def test_structure(self):
        text = "caduceus://connect?d=" + link.build("My Hermes", "https://host.tailnet.ts.net:9443", "demo")
        m, ver, ecl, mask = link._qr(text)
        self.assertEqual(len(m), ver * 4 + 17)
        self.assertTrue(all(len(r) == len(m) for r in m))
        for cx, cy in ((3, 3), (len(m) - 4, 3), (3, len(m) - 4)):  # finder centres are dark
            self.assertTrue(m[cy][cx])
        self.assertGreaterEqual(ecl, 1)  # at least level M

    def test_terminal_rows_are_even_and_coloured(self):
        rows = link.qr_lines("hello")
        self.assertTrue(all(r.startswith("\x1b[30;107m") for r in rows))


if __name__ == "__main__":
    unittest.main()
