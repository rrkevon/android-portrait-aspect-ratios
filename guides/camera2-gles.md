# Camera2 + OpenGL ES (production recipe)

This is the path that produced **upright, rotation-0** MP4s for every aspect in portrait on Moto G 5G.

## Pipeline

```
Camera2 (1920×1080 buffer)
  → SurfaceTexture (OES, GL_TEXTURE_EXTERNAL_OES)
  → combine ST matrix + optional bake rotation (often 0°)
  → OES fragment shader + UV cover-crop to destination aspect
  → EGLWindowSurface (preview SurfaceView)
  → EGLWindowSurface (MediaRecorder input), same draw
  → H.264 + AAC → MediaStore
  → optional Mp4TimestampRebase (PTS → 0)
```

## Camera2

- Pick back camera; read `CameraCharacteristics.SENSOR_ORIENTATION` (90 on many phones).
- `SurfaceTexture.setDefaultBufferSize(1920, 1080)` (or largest 16:9 from `StreamConfigurationMap`).
- Repeating preview request targeting the GL consumer `Surface`.
- Run camera callbacks on the **same Handler** as the GL thread that calls `updateTexImage()`.

## Rotation / bake

`SurfaceTexture.getTransformMatrix()` already includes sensor mounting. On Moto G 5G with portrait-locked activity:

- On **portrait-flat** (display rotation 0), Moto G 5G often needs **bake 0**.
- With **landscape UI**, pass **`displayDegrees` from `Display.getRotation()`** and call `globalRotation(...)` whenever rotation changes.
- Do **not** add an extra +90° on top of the correct bake — that laid the picture on its side.

See [landscape-orientation.md](landscape-orientation.md).

Apply bake with a matrix multiply on the ST matrix before the shader uses it.

## Draw (the part that must stay stable)

**Working approach:** identity MVP, full-screen quad, adjust **texture coordinates** for aspect-preserving **center crop** (`coverCrop = true`):

- Compare **rotated** source aspect (swap W/H if ST matrix is 90°/270°) to **destination** aspect (preview pixel size or encoder size).
- If source is wider than dest → crop **U** (sides).
- If source is taller than dest → crop **V** (top/bottom).

**Broken approaches to avoid:** scaling the quad via MVP; rendering to FBO without crop then blitting.

Shader pattern:

```glsl
vTextureCoord = (uSTMatrix * aTextureCoord).xy;
```

## Preview vs record

Use the **same** `draw(...)` call for preview and recorder with `destinationWidth/Height` set to each surface’s size. Preview band is usually ~1080 px wide; recorder uses the table in [encode-sizes.md](encode-sizes.md).

Enable drawing to the recorder surface when the EGL window exists (before or with `MediaRecorder.start()`). Use **camera monotonic** `SurfaceTexture.timestamp` for `eglPresentationTimeANDROID` (nanoseconds).

## MediaRecorder

```kotlin
recorder.setVideoSource(MediaRecorder.VideoSource.SURFACE)
recorder.setVideoSize(width, height)  // per ratio
recorder.setOrientationHint(0)        // pixels already upright
recorder.prepare()
val surface = recorder.surface
// attach to GL, then start()
```

Do not pass `content://` strings to `setOutputFile` — use a `ParcelFileDescriptor` from MediaStore.

After `stop()`:

1. Disable GL draws to encoder.
2. `release()` recorder and close PFD.
3. Run **rebasing mux** subtracting first PTS per track so players start at 0.

## Aspect switching in one activity

When Compose removes one `SurfaceView` and adds another (different `aspectRatio`):

- Track `boundPreviewSurface` and ignore `surfaceDestroyed` if it is not the current surface.
- Start the GL pipeline only once (`compareAndSet`); reuse camera across aspect changes.

## Isolation pattern (multi-ratio apps)

| Ratio | Preview composable | GL program | Record size |
|-------|-------------------|------------|-------------|
| 16:9 | `aspectRatio(16/9)` band | **Dedicated** class | 1920×1080 |
| 19:6 | `aspectRatio(19/6)` band | **Dedicated** copy of shader | 1904×600 |
| Others | dynamic `aspectRatio` | **Shared** OES program | `PortraitOtherRatios.size()` |

Dispatch:

```kotlin
when (drawMode) {
    0 -> renderPortrait16x9(st)  // never edit for new ratios
    1 -> renderPortrait19x6(st)
    else -> renderPortraitOther(st)
}
```

## Device verification (Moto G 5G)

- Preview 16:9 band ~1080×608; record 1920×1080.
- 19:6 and all other table sizes recorded with `rotation=0`, `start_time=0` after rebase.
- Person at desk upright; wide ratios crop ceiling/floor; 9:16 crops sides.