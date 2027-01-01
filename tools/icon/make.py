"""The launcher icon and everything cut from it, out of design/icon-light/icon-codex.png.

  python tools/icon/make.py            writes the app's icons, the store icon and the web page's icons
The staff is light on a dark ground, so its own brightness is its shape: the ground is taken away and
the staff put back larger, on the app's night colour.
"""
import pathlib
import numpy as np
from PIL import Image, ImageFilter

ROOT = pathlib.Path(__file__).resolve().parents[2]; RES = ROOT / "app/src/main/res"
NIGHT = np.array([0x0A, 0x0D, 0x17], float); GLOW = np.array([0x22, 0x30, 0x5C], float)
S = 1024


def staff():
    a = np.asarray(Image.open(ROOT / "design/icon-light/icon-codex.png").convert("RGB").resize((S, S), Image.LANCZOS), float)
    ground = np.median(a[:40].reshape(-1, 3), 0); light = np.clip(a - ground, 0, 255)
    alpha = np.clip((light.max(2) - 5) / 120, 0, 1)
    ys, xs = np.where(light.max(2) > 90); cx = (xs.min() + xs.max()) / 2; cy = (ys.min() + ys.max()) / 2
    return light, alpha, (cx, cy, ys.max() - ys.min(), xs.max() - xs.min())


def placed(ch, box, tall, size=S, mode="F"):
    """One plane of the staff, [tall] of the canvas high, centred."""
    cx, cy, h, _ = box; k = h / (tall * S)
    im = Image.fromarray(ch.astype("float32"), mode)
    return np.asarray(im.transform((S, S), Image.AFFINE, (k, 0, cx - k * S / 2, 0, k, cy - k * S / 2), Image.BICUBIC), float)


def full(tall):
    light, _, box = staff()
    y, x = np.mgrid[0:S, 0:S] / S - .5
    halo = np.exp(-((x / .30) ** 2 + ((y + .02) / .36) ** 2))[..., None]
    base = NIGHT + GLOW * halo * .55
    lit = np.stack([placed(light[..., i], box, tall) for i in range(3)], 2)
    return Image.fromarray(np.clip(base + lit * (1 - base / 255), 0, 255).astype("uint8"))


def mask(tall, bold=0):
    _, alpha, box = staff(); a = np.clip(placed(alpha, box, tall) * 1.35, 0, 1)
    im = Image.fromarray((a * 255).astype("uint8"))
    for _ in range(bold): im = im.filter(ImageFilter.MaxFilter(5))
    white = Image.new("RGBA", (S, S), (255, 255, 255, 0)); white.putalpha(im); return white


def main():
    icon = full(.545)  # in the 108 dp canvas: 59 dp high, inside the 66 dp every launcher shows
    for name, px in (("mdpi", 108), ("hdpi", 162), ("xhdpi", 216), ("xxhdpi", 324), ("xxxhdpi", 432)):
        icon.resize((px, px), Image.LANCZOS).save(RES / f"mipmap-{name}/ic_launcher_full.png", optimize=True)
    mask(.52, 1).resize((432, 432), Image.LANCZOS).save(RES / "drawable-nodpi/ic_launcher_mono.png", optimize=True)
    small = mask(.90, 2)  # 24 dp high in the status bar: thicker, or the lines fall apart
    for name, px in (("mdpi", 24), ("hdpi", 36), ("xhdpi", 48), ("xxhdpi", 72), ("xxxhdpi", 96)):
        small.resize((px, px), Image.LANCZOS).save(RES / f"drawable-{name}/ic_stat_notify.png", optimize=True)
    store = full(.74)
    for loc in ("ko-KR", "en-US"): store.resize((512, 512), Image.LANCZOS).save(ROOT / f"fastlane/metadata/android/{loc}/images/icon.png", optimize=True)
    store.resize((512, 512), Image.LANCZOS).save(ROOT / "fastlane/metadata/android/src/icon-512.png", optimize=True)
    store.resize((256, 256), Image.LANCZOS).save(ROOT / "docs/assets/icon.png", optimize=True)
    store.resize((180, 180), Image.LANCZOS).save(ROOT / "docs/assets/apple-touch-icon.png", optimize=True)
    icon.save(ROOT / "design/icon-light/icon-1024.png", optimize=True)


main()
