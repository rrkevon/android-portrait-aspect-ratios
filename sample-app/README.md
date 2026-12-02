# Portrait aspect ratio lab (sample app)

Runnable reference for the guides in the repo root. **Camera2 → GLES → SurfaceView preview + MediaRecorder**, portrait or landscape UI, eight aspect chips, adaptive preview band.

## Build

From the repository root (not this folder):

```bash
./gradlew :sample-app:assembleDebug
```

APK: `sample-app/build/outputs/apk/debug/sample-app-debug.apk`

## Permissions

Camera and microphone (optional for audio). Recordings go to `DCIM/ProdAssistOrientationLab/` on the device.

## Key classes

| File | Role |
|------|------|
| `OrientationGLPipeline.kt` | Camera2 + EGL; `renderPortrait16x9`, `renderPortrait19x6`, `renderPortraitOther` |
| `gl/Portrait16x9Program.kt` | Frozen 16:9 OES draw |
| `gl/Portrait19x6Program.kt` | Frozen 19:6 OES draw |
| `gl/OesTextureProgram.kt` | Shared draw for remaining ratios |
| `Portrait16x9.kt`, `Portrait19x6.kt`, `PortraitOtherRatios.kt` | Encode dimensions |
| `Mp4TimestampRebase.kt` | PTS rebase after `MediaRecorder.stop()` |
| `OrientationLabScreen.kt` | Compose aspect bands |

## Launch extras (testing)

```bash
adb shell am start -n com.rozhaustech.portraitaspectratios.lab/com.rozhaustech.orientationlab.MainActivity \
  --es lab_orient PORTRAIT --es lab_aspect RATIO_19_6 --ez lab_auto_record true --el lab_auto_record_ms 2500
```

`lab_aspect` values match `FrameGuideRatio` enum names (e.g. `RATIO_16_9`, `RATIO_9_16`).

Synced from [ProdAssist](https://github.com/rrkevon/prodassist) `orientation-lab` on branch `side`. Legacy CameraX helpers (`AspectResolver`, etc.) are omitted here; the live path is Camera2 + GLES only (see guides).

Set `sdk.dir` in `local.properties` (Android Studio creates this automatically).