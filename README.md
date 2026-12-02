# Portrait & landscape aspect ratios on Android

How to preview and record custom aspect video (16:9, 19:6, 2.39:1, 4:3, 1:1, 9:16, and more) while the phone is held **upright in portrait** *or* **turned to landscape**, with **rotation metadata 0** and upright pixels in the file.

This repo is a **field guide**, not a full app. It is based on a working **Camera2 → OpenGL ES → SurfaceView + MediaRecorder** pipeline tested on a **Moto G 5G** (Android 15, back camera sensor orientation 90°). A reference implementation lives in the [ProdAssist](https://github.com/rrkevon/prodassist) `orientation-lab` module (`side` branch).

## Who this is for

- You want Filmic / Blackmagic–style **horizontal viewfinder bands** on a portrait screen.
- You need **rotation metadata 0** in the MP4 with **upright pixels** (players must not rotate again).
- Standard CameraX `AspectRatio` (only 4:3 and 16:9) is not enough for 19:6, 2.39:1, etc.

## Mental model

| What users see | What you build |
|----------------|----------------|
| Phone held portrait, flat on a desk | `SENSOR_PORTRAIT` (or lock), display rotation **0** |
| Phone held landscape naturally | `SENSOR_LANDSCAPE` + bake from `Display.getRotation()` |
| A wide or tall **strip** in the middle of the screen | `fillMaxWidth` or `fillMaxHeight` + `aspectRatio(W÷H)` — see [landscape-orientation.md](guides/landscape-orientation.md) |
| Saved video matches the strip (WYSIWYG) | Same GLES **cover-crop** draw to preview `Surface` and `MediaRecorder.surface` |
| Person and room upright in the file | Bake rotation in GL; **`MediaRecorder.setOrientationHint(0)`** |

The camera still delivers a **1920×1080-class** buffer. You do **not** ask the ISP for “19:6 native.” You **center-crop in UV space** (or equivalent) into each target aspect.

## Choose your stack

| Stack | When to use | Guide |
|-------|-------------|--------|
| **Camera2 + GLES** (recommended here) | Full control, custom ratios, one draw path for preview and record | [camera2-gles.md](guides/camera2-gles.md) |
| **CameraX + ViewPort** | Greenfield CameraX, shared crop via `UseCaseGroup` | [camerax-viewport.md](guides/camerax-viewport.md) |
| **Record 16:9 + Media3 crop** | Post-process only | [postprocess-media3.md](guides/postprocess-media3.md) |

## Encode sizes (verified on Moto G 5G)

Widths and heights are **even** and mostly **multiples of 16** so H.264 encoders accept them. `orientationHint` = **0** for all.

| Label | Width × height | Notes |
|-------|----------------|--------|
| 16:9 | 1920 × 1080 | Baseline widescreen |
| 19:6 | 1904 × 600 | Ultra-wide |
| 17:9 | 1904 × 1008 | |
| 2.39:1 | 1912 × 800 | |
| 1.85:1 | 1776 × 960 | |
| 4:3 | 1440 × 1080 | |
| 1:1 | 1080 × 1080 | |
| 9:16 | 608 × 1080 | Tall strip inside portrait UI |

Full table and math: [encode-sizes.md](guides/encode-sizes.md).

## UI (Jetpack Compose)

Center a letterboxed band in a black `Box`. In portrait, wide targets usually use `fillMaxWidth().aspectRatio(targetAspect)`. In landscape, tall targets (9:16, 4:3) may need `fillMaxHeight()` instead. The sample app uses screen width÷height to pick. See [landscape-orientation.md](guides/landscape-orientation.md).

Do **not** use `fillMaxSize()` on the camera view — it stretches or zooms wrong.

## Critical do-nots (learned the hard way)

1. **Do not** replace UV cover-crop with **MVP scale on the quad** for multiple ratios — every shape including 16:9 looked like **9:16 stretched into the frame**.
2. **Do not** draw OES into an FBO with `coverCrop = false` then blit — 16:9 broke even when the final viewport was 16:9.
3. **Do not** feed the encoder **zero-based PTS** from frame 0 on a monotonic camera clock — MediaRecorder drops all video; fix with **raw monotonic timestamps** during record and **rebasing PTS to 0** after `stop()` (see camera2-gles guide).
4. **Do not** add an extra +90° bake on top of `SurfaceTexture` when the sensor already accounts for mount (Moto G 5G needed **bake 0** for upright picture).
5. **Isolate 16:9** in its own shader class and draw function before adding other ratios so later work cannot change the working path.

Details: [common-failures.md](guides/common-failures.md).

## Verification checklist

1. **ffprobe**: `start_time` ≈ 0 after rebase; width/height match table; rotation tag **0** (or absent).
2. **Visual**: objects upright; wide ratios lose top/bottom; tall ratios lose left/right — not squashed.
3. **WYSIWYG**: preview strip edges match exported MP4 edges.
4. **Switching aspects**: swapping `SurfaceView` on aspect change must **ignore stale `surfaceDestroyed`** callbacks (compare `Surface` identity).

## Sample app (source)

This repository includes a **standalone Gradle project** you can open in Android Studio:

```bash
git clone https://github.com/rrkevon/android-portrait-aspect-ratios.git
cd android-portrait-aspect-ratios
./gradlew :sample-app:assembleDebug
```

Module: [`sample-app/`](sample-app/) — same implementation as ProdAssist **orientation-lab**, packaged for public use (`applicationId` `com.rozhaustech.portraitaspectratios.lab`). See [sample-app/README.md](sample-app/README.md).

ProdAssist copy (`com.rozhaustech.prodassist.lab` on branch `side`):

- `Portrait16x9.kt` / `Portrait16x9Program.kt` — frozen 16:9 path  
- `Portrait19x6.kt` / `Portrait19x6Program.kt` — frozen 19:6 path  
- `PortraitOtherRatios.kt` — encode sizes for remaining chips  
- `OesTextureProgram.kt` — shared draw for 17:9 … 9:16 only  
- `OrientationGLPipeline.kt` — `renderPortrait16x9`, `renderPortrait19x6`, `renderPortraitOther`  
- `Mp4TimestampRebase.kt` — post-stop timestamp fix  

## License

MIT — see [LICENSE](LICENSE).

## Contributing

Issues and PRs welcome. If you validate sizes on another device, note **model, Android version, and `SENSOR_ORIENTATION`** in the PR.