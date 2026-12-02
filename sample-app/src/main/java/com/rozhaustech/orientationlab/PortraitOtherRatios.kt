package com.rozhaustech.orientationlab

/**
 * Encode sizes for portrait ratios other than 16:9 and 19:6.
 * Those two stay in [Portrait16x9] and [Portrait19x6].
 *
 * Sizes are even, and divisible by 16 where the ratio allows it,
 * so the H.264 encoder on the phone can accept them.
 */
object PortraitOtherRatios {
    fun size(ratio: FrameGuideRatio): Pair<Int, Int> = when (ratio) {
        FrameGuideRatio.RATIO_17_9 -> 1904 to 1008
        FrameGuideRatio.RATIO_2_39_1 -> 1912 to 800
        FrameGuideRatio.RATIO_1_85_1 -> 1776 to 960
        FrameGuideRatio.RATIO_4_3 -> 1440 to 1080
        FrameGuideRatio.RATIO_1_1 -> 1080 to 1080
        FrameGuideRatio.RATIO_9_16 -> 608 to 1080
        else -> error("PortraitOtherRatios is not used for ${ratio.label}")
    }

    fun aperture(ratio: FrameGuideRatio): Float {
        val (width, height) = size(ratio)
        return width.toFloat() / height
    }
}
