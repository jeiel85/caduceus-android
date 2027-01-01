# App icon (v1.0.0)

Drawn with Codex image generation from a picture of the app's own staff (`prompt.md`; variant B of three). `icon-codex.png` is what Codex drew.

`python tools/icon/make.py` takes the staff off its ground, places it larger on the app's night colour and writes:
- `app/src/main/res/mipmap-*/ic_launcher_full.png`: the adaptive icon's background layer (108 dp), also the splash icon. The staff is 59 dp high, inside the 66 dp every launcher shows.
- `app/src/main/res/drawable-nodpi/ic_launcher_mono.png`: the themed icon's mask.
- `app/src/main/res/drawable-*dpi/ic_stat_notify.png`: the notification icon, drawn larger and a little bolder.
- `fastlane/metadata/android/*/images/icon.png`, `docs/assets/icon.png`, `docs/assets/apple-touch-icon.png`, and `icon-1024.png` here.

The icon before 1.0.0 is in `design/icon-codex/`.
