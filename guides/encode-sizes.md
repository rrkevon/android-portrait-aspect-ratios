# Encode sizes and aspect math

Target: **stored** width ÷ height ≈ label aspect, with dimensions friendly to **H.264** (even, prefer ÷16).

## Table (Moto G 5G validated)

| Label | w/h (float) | Encode (W×H) | w÷h |
|-------|-------------|--------------|-----|
| 16:9 | 1.777… | 1920×1080 | 1.778 |
| 19:6 | 3.167… | 1904×600 | 3.173 |
| 17:9 | 1.888… | 1904×1008 | 1.889 |
| 2.39:1 | 2.39 | 1912×800 | 2.390 |
| 1.85:1 | 1.85 | 1776×960 | 1.850 |
| 4:3 | 1.333… | 1440×1080 | 1.333 |
| 1:1 | 1.0 | 1080×1080 | 1.000 |
| 9:16 | 0.5625 | 608×1080 | 0.563 |

Kotlin source for “other” ratios:

```kotlin
fun size(ratio: FrameGuideRatio): Pair<Int, Int> = when (ratio) {
    RATIO_17_9 -> 1904 to 1008
    RATIO_2_39_1 -> 1912 to 800
    RATIO_1_85_1 -> 1776 to 960
    RATIO_4_3 -> 1440 to 1080
    RATIO_1_1 -> 1080 to 1080
    RATIO_9_16 -> 608 to 1080
    else -> error("use dedicated 16:9 / 19:6 types")
}
```

## Cover-crop from 16:9 source

Source after bake is treated as **16:9 landscape** (1920×1080). Destination aspect **D** = W/H.

- If **16/9 > D** (dest narrower than 16:9, e.g. 9:16): crop **horizontal** field of view in UV space.
- If **16/9 < D** (dest wider than 16:9, e.g. 19:6): crop **vertical** field of view.

The same logic runs automatically when `destinationWidth` and `destinationHeight` are passed into the OES `draw()` cover-crop.

## 19:6 note

Guides often cite **1904×600** or **1920×606**. We used **1904×600** (both divisible by 16). Slightly different from exact 19/6 = 3.1667; visually negligible.

## Checking on device

```bash
ffprobe -v error -select_streams v:0 -show_entries stream=width,height \
  -show_entries stream_tags=rotate -of json file.mp4
```

Expect `rotate` absent or 0; duration `start_time` 0 after rebasing mux.