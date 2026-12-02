# Landscape UI (phone turned on its side)

The same **encode sizes** and **isolated draw paths** as portrait work when the activity is allowed to rotate to landscape. The lab wires **Filmic-style orientation chips** to `ActivityInfo` and updates GL bake when `Display.getRotation()` changes.

## Activity orientation

```kotlin
requestedOrientation = orientationMode.toActivityOrientation(lockedOrientation)
```

| Mode | Typical `requestedOrientation` |
|------|--------------------------------|
| Portrait | `SENSOR_PORTRAIT` |
| Landscape | `SENSOR_LANDSCAPE` |
| Auto | `FULL_SENSOR` |
| Lock | Freeze current edge (portrait / landscape / reversed) |

Declare `android:configChanges="orientation|screenSize|..."` and call `onDisplayRotation()` from `onConfigurationChanged` and `onResume` so the GLES pipeline updates without losing the camera session.

## Preview band (Compose)

Portrait-wide ratios usually use `fillMaxWidth().aspectRatio(A)`.

On a **landscape** screen (width > height), a tall ratio such as **9:16** must use **`fillMaxHeight().aspectRatio(A)`** instead, or the strip will be wrong.

Rule used in the sample:

```kotlin
val screenAspect = screenWidthDp.toFloat() / screenHeightDp
val bandModifier = if (targetAspect >= screenAspect) {
    Modifier.fillMaxWidth().aspectRatio(targetAspect)
} else {
    Modifier.fillMaxHeight().aspectRatio(targetAspect)
}
```

## GL bake vs display rotation

`SurfaceTexture` already includes sensor mounting. Extra bake comes from **Blackmagic `globalRotation(displayDegrees, sensorOrientation, backCamera)`** where `displayDegrees` is derived from `Display.getRotation()` (0 / 90 / 180 / 270).

- **Portrait flat**, Moto G 5G back camera: often **bake 0** (upright at the desk).
- **Landscape natural hold**: bake updates (e.g. **270°** on the same device) so pixels stay upright while `MediaRecorder.setOrientationHint(0)` stays **0**.

Do not hardcode `displayDegrees = 0` once landscape is supported — update bake when rotation changes.

## Recording

Encode dimensions are **unchanged** from portrait (1920×1080, 1904×600, 608×1080, etc.). Preview and recorder still share one cover-crop draw per frame.

## Launch extra (testing)

```bash
adb shell am start -n com.rozhaustech.portraitaspectratios.lab/com.rozhaustech.orientationlab.MainActivity \
  --es lab_orient LANDSCAPE --es lab_aspect RATIO_16_9 --ez lab_auto_record true
```

## Verification

Same checklist as portrait: `ffprobe` width/height, rotation 0, `start_time` 0 after PTS rebase, preview edges match the MP4.