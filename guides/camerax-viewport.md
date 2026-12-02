# CameraX + ViewPort (alternative)

Use this when the app is already on **CameraX** and you can bind preview + video in one `UseCaseGroup`.

## Portrait phone, landscape-shaped output

While the activity stays portrait:

1. Set **`setTargetRotation(Surface.ROTATION_90)`** on **both** `Preview` and `VideoCapture` — **not** `display.rotation`.
2. Do **not** use `OrientationEventListener` to push rotation back to 0.
3. Build a `ViewPort` with your rational (e.g. `Rational(19, 6)`) and the **same** forced rotation.
4. `setScaleType(ViewPort.FILL_CENTER)`.
5. Bind with `UseCaseGroup` so preview and record share the **same** crop.

## Compose UI

Same as the main README: black full-screen `Box`, inner `fillMaxWidth().aspectRatio(19f/6f)` (or target ratio). Prefer `PreviewView.ImplementationMode.COMPATIBLE` if you see clipping with `SurfaceView`.

## Limits

- `setTargetAspectRatio()` only supports 4:3 and 16:9 — **conflicts** with custom viewports.
- Some devices still emit 16:9 containers with crop metadata; use **Media3 Transformer** if you need exact pixel dimensions ([postprocess-media3.md](postprocess-media3.md)).

Full CameraX sample (19:6) is in many public guides; conceptually identical to forcing `ROTATION_90` + `Rational(19, 6)` viewport.

## When CameraX is not enough

If you need **pixel-perfect rotation-0 files** and identical preview/record behavior across exotic ratios on a portrait-locked activity, the **Camera2 + GLES** path in [camera2-gles.md](camera2-gles.md) matched hardware encoders and WYSIWYG on test devices.