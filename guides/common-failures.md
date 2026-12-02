# Common failures

## “Everything looks like 9:16 stretched into the frame”

**Cause:** Changed the draw path for all ratios at once — MVP scale on the quad, or FBO intermediate without cover-crop on the OES pass.

**Fix:** Restore UV-based cover-crop with identity MVP. Isolate 16:9 in its own program class and render function; add ratios without editing that class.

## First frame frozen forever in gallery players

**Cause:** `eglPresentationTimeANDROID` used timestamps starting near 0 while the camera clock is **CLOCK_MONOTONIC** (hours since boot). MediaRecorder drops early frames; container `start_time` is huge.

**Fix:** Submit **raw** `SurfaceTexture.timestamp` while recording (strictly increasing). After `stop()`, remux with first PTS subtracted per track.

## Empty or tiny MP4 (audio only)

**Cause:** Recording enabled only after `start()` **and** relative PTS below encoder’s baseline.

**Fix:** Attach recorder EGL surface before `start()`; enable GL writes when the surface is ready; keep monotonic PTS.

## Person sideways in 16:9

**Cause:** Extra +90° bake on Moto-style mounts where ST matrix already accounts for sensor.

**Fix:** `globalRotation(displayDegrees = 0, sensorOrientation, back = true)` → often **0**. Verify on device before locking.

## Preview does not match file

**Cause:** Different draw paths for preview vs record; or preview `fillMaxSize()` instead of aspect-constrained band.

**Fix:** One `draw(..., coverCrop = true)` with dest size = each surface’s width/height; UI band uses same aspect as encode W/H.

## Aspect chip breaks camera after switch

**Cause:** Old `SurfaceView` `surfaceDestroyed` tears down EGL for the new surface.

**Fix:** Pass `Surface` into `releasePreviewSurface(surface)` and no-op if it is not the bound surface.

## Encoder rejects size

**Cause:** Odd width/height or unsupported combination.

**Fix:** Use even dimensions; prefer multiples of 16 (see [encode-sizes.md](encode-sizes.md)). Catch `prepare()` failure and log `MediaCodecInfo.VideoCapabilities`.