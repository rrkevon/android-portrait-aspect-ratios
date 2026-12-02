# Post-process with Media3 Transformer

If you record **1920×1080** with rotation 0 and need a exact **19:6** (or other) output without a custom GL record size:

1. Center-crop in NDC (see public Media3 `Crop` effect).
2. `Presentation.createForWidthAndHeight(1904, 600, LAYOUT_SCALE_TO_FIT)`.

Example vertical half-range when input is already landscape 16:9:

- Target aspect 19/6 ≈ 3.167; source 16/9 ≈ 1.778  
- Keep vertical fraction ≈ (16/9) / (19/6) ≈ **0.561** in NDC (±0.561 top/bottom).

Use when:

- Camera2 GL record size is unsupported on a device.
- You ingest footage from another app that only exports 16:9.

Downside: not WYSIWYG with a live custom preview unless preview mimics the same crop math.