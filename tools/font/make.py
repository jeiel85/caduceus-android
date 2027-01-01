"""Makes the app's fonts from two SIL OFL 1.1 fonts, keeping only the letters it needs.

  python tools/font/make.py <Pretendard variable .ttf> <JetBrainsMono Regular .ttf> <JetBrainsMono SemiBold .ttf>

Hangul outside KS X 1001 and other scripts are drawn by the system font. The names are changed because
the letters were cut down (OFL reserved font names). Licences: design/fonts/.
"""
import pathlib
import sys

from fontTools import subset
from fontTools.ttLib import TTFont
from fontTools.ttLib.tables._g_l_y_f import Glyph

ROOT = pathlib.Path(__file__).resolve().parents[2]
RES, WEB = ROOT / "app/src/main/res/font", ROOT / "docs/assets"
HANGUL = [ord(bytes((a, b)).decode("euc-kr")) for a in range(0xB0, 0xC9) for b in range(0xA1, 0xFF)]
COMMON = list(range(0x20, 0x7F)) + list(range(0xA0, 0x180)) + list(map(ord, "‘’“”–—…·•→←↑↓−×÷≈≠≤≥°′″₩€※○●✓✗"))


def cut(src, out, family, keep, features, joiner=False, web=None):
    f = TTFont(src)
    o = subset.Options(); o.layout_features = features; o.name_IDs = ["*"]; o.notdef_outline = True; o.hinting = False
    s = subset.Subsetter(o); s.populate(unicodes=keep); s.subset(f)
    for n in f["name"].names:
        if n.nameID in (1, 3, 4, 6, 16, 18, 21, 25):
            n.string = family.replace(" ", "") if n.nameID in (3, 6, 25) else family
    if joiner:  # U+2060 keeps a Korean word on one line; without it in the font every word would change fonts twice
        f.setGlyphOrder(f.getGlyphOrder() + ["joiner"])
        f["glyf"]["joiner"], f["hmtx"]["joiner"], f["gvar"].variations["joiner"] = Glyph(), (0, 0), []
        for t in f["cmap"].tables:
            if t.isUnicode():
                t.cmap[0x2060] = "joiner"
    out.parent.mkdir(parents=True, exist_ok=True); f.save(out)
    if web:
        f.flavor = "woff2"; web.parent.mkdir(parents=True, exist_ok=True); f.save(web)
    print(out.name, out.stat().st_size >> 10, "KB", len(f.getBestCmap()), "letters", [(a.axisTag, a.minValue, a.maxValue) for a in f["fvar"].axes] if "fvar" in f else "")


sans, mono, mono_bold = sys.argv[1:4]
cut(sans, RES / "caduceus_sans.ttf", "Caduceus Sans", HANGUL + COMMON + list(range(0x3131, 0x3164)) + list(map(ord, "「」『』《》〈〉、。")), ["kern", "tnum", "ccmp", "locl", "mark", "mkmk", "calt", "case"], True, WEB / "caduceus-sans.woff2")
BOX = list(range(0x2500, 0x25A0)) + list(map(ord, "…·•→←↑↓└├│─✓✗"))
for src, name in ((mono, "caduceus_mono"), (mono_bold, "caduceus_mono_semibold")):
    # No ligatures: a command shows exactly the characters it has.
    cut(src, RES / f"{name}.ttf", "Caduceus Mono", COMMON + BOX, ["ccmp", "locl", "mark", "mkmk"])
