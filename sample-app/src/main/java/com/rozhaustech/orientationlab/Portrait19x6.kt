package com.rozhaustech.orientationlab

/**
 * Portrait 19:6 only. Separate from [Portrait16x9] so the widescreen
 * preview, draw, and 1920×1080 file cannot be changed from here.
 *
 * 1904×600 is 19:6 with both sides divisible by 16, which hardware
 * H.264 encoders accept. 1904/600 is 3.173; 19/6 is 3.167.
 */
object Portrait19x6 {
    const val WIDTH = 1904
    const val HEIGHT = 600
    const val APERTURE = 19f / 6f
}
