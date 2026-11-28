# App icon (v0.1.1)

Drawn with Codex CLI image generation (`codex exec --enable image_generation`, prompt in `prompt.md`, Codex's own notes in `generation-notes.md`). Codex made three variants; `icon-1024.png` is variant 3, which Codex and we picked. `variant-1.png` and `variant-2.png` are the alternatives.

Derived assets (regenerate from `icon-1024.png` if the artwork changes):
- `app/src/main/res/mipmap-*/ic_launcher_full.png` — adaptive-icon background layer (108dp), also the splash icon. Motif spans ~46-49% of the canvas, inside the 66% safe zone.
- `app/src/main/res/drawable-nodpi/ic_launcher_mono.png` — themed-icon mask.
- `app/src/main/res/drawable-nodpi/brand_mark.png` — motif cut out on transparent, used by `BrandMark`.
- `fastlane/metadata/android/*/images/icon.png`, `featureGraphic.png` (from `fastlane/metadata/android/src/feature*.html`), `docs/assets/icon.png`, `docs/assets/apple-touch-icon.png`.
