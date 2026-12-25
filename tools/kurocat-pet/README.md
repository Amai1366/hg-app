# HUE KuroCat local visual scene

This is a **visual-only** derivative of the official [qianyiai/KuroCat](https://github.com/qianyiai/KuroCat) project, pinned to commit [1129f5989c2c2265a78727ef3dec11b15df46c30](https://github.com/qianyiai/KuroCat/tree/1129f5989c2c2265a78727ef3dec11b15df46c30) (MIT, Copyright (c) 2026 KuroCat Contributors). The original MIT text is in `KuroCat-LICENSE.txt`. HUE-specific assembly and UI controller code is GPL-3.0-only. Three.js 0.187.0 is the exact runtime package in upstream's package lock and is MIT; `Three.js-LICENSE.txt` is unmodified. No community skins, external art, sound, social features, account, system input, screen capture, desktop monitoring, keyboard, mouse, or networking code is used.

## Source mapping

| Local file | Upstream source |
| --- | --- |
| `src/upstream/catSkins.ts` | [src/catSkins.ts](https://github.com/qianyiai/KuroCat/blob/1129f5989c2c2265a78727ef3dec11b15df46c30/src/catSkins.ts), static contour and palette types/resolution |
| `src/upstream/builtinCats.ts` | [src/builtinCats.ts](https://github.com/qianyiai/KuroCat/blob/1129f5989c2c2265a78727ef3dec11b15df46c30/src/builtinCats.ts), only first three built-in definitions (black / ragdoll / orange-tabby) |
| `src/upstream/furShader3d.ts` | [src/furShader3d.ts](https://github.com/qianyiai/KuroCat/blob/1129f5989c2c2265a78727ef3dec11b15df46c30/src/furShader3d.ts), GPU base fur and exact volumetric hair-shell material. Added missing `uChinRest` declaration to shell vertex shader (uniform already exists in original); unchanged remaining shader code. |
| `src/upstream/geometry.ts` | [src/keyboard3d.ts](https://github.com/qianyiai/KuroCat/blob/1129f5989c2c2265a78727ef3dec11b15df46c30/src/keyboard3d.ts), **only** the math, static geometry merger and tapered tube functions (roughly lines 87–271; no keyboard device behavior); [src/catEngine3d.ts](https://github.com/qianyiai/KuroCat/blob/1129f5989c2c2265a78727ef3dec11b15df46c30/src/catEngine3d.ts) lines 130–190, clean limb geometry and caps |
| `src/upstream/catGeometry.ts` | `src/catEngine3d.ts` original mochi-pear lathe profile and contour geometry (roughly 3086–4044): original rounded paw, curved face surface, nose/mouth/whisker, ear, Ragdoll cheek tufts and chest ruff. Extracted into a small geometry-only class, preserving source math. |
| `src/upstream/face.ts` | `src/catEngine3d.ts` lines 484–800, original generated contact shadow, blush and analytical eyes shader |
| `src/model.ts` | HUE adaptation + original pose and assembly formulas from `src/catEngine3d.ts` constructor, body/eye/arm/tail update, wave/cheer/yawn/think sections (not entire engine), coordinated visually with FurShaderSystem. Three pure native built-in cat skins only. |
| `src/main.ts` | HUE local state contract, bounded foreground rendering, fallback and context/lifecycle handling. |

## Reproducible build

Run from this directory with Node 24 and npm 11 (verified Node 24.19.0, npm 11.17.0):

```sh
npm ci --ignore-scripts
npm run build
```

The lockfile pins Three.js to **0.187.0** and build-only esbuild to **0.25.12** with npm integrity values. No upstream npm scripts, release binaries or app packages need to be run. The output is the classic, bundled IIFE `app/src/main/assets/kurocat-pet/pet.js` plus local HTML and license files. Android never installs npm packages or downloads model content. The app uses the checked-in generated assets; no Node installation is required for Android builds. The static PNG fallback images were generated using the exact WebGL renderer in `render_test.py`; run that optional QA tool after changing rendering. Browser GPU/driver rasterization may vary by device. PNGs are transparent, only the rendered cat and contact shadow are included.

## Local host contract

`window.huePet.ready` becomes true upon a successfully drawn WebGL frame or decoded local fallback PNG. `mode` is `loading` / `webgl` / `fallback`. The host calls `setState(kind, motion, actionId, reducedMotion, active)`. Existing storage keys `CAT`, `RABBIT`, `BEAR` select orange-tabby, ragdoll, black respectively; aliases ORANGE, RAGDOLL, BLACK are accepted. Motion is IDLE, PET, GREET, THINK, HAPPY or YAWN. `actionId` restarts scripted actions. Reduced motion displays a still expressive pose; inactive/hidden stops the update timer. WebGL is not required for app startup; no WebGL or context loss switches to the corresponding built-in static fallback. No network requests, bridge, screen/keyboard/desktop monitoring, or additional permissions. The local HTML CSP denies network connections and third-party scripts.

## Optional local rendering QA

```sh
python -m pip install -r qa-requirements.txt
python render_test.py --browser "C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe" --out ../../.artifacts/kurocat-review
```

The browser is a disposable headless test process (not the user's profile). The QA script denies external URLs, checks transparent bounds, screenshots all character/action combinations and tests pause/reduced-motion/WebGL-disabled fallback. Use `--write-fallbacks` only when intentionally regenerating the three checked-in PNGs. QA tools Playwright/Pillow are not bundled in the Android app. This Desktop WebGL test is not a guarantee of Android WebView hardware acceleration; validate the Android foreground entry separately.
