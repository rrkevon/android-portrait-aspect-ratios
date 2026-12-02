package com.rozhaustech.orientationlab

import android.util.Rational
import android.view.Surface

/**
 * Maps Filmic-style output aspect + UI rotation to mask, CameraX viewport, and encode rotation.
 */
data class ResolvedAspect(
    val screenApertureAspect: Float,
    val viewportRational: Rational,
    /** ViewPort rotation — landscape [Surface.ROTATION_90] for portrait-flat 16:9 guide mode. */
    val viewportRotation: Int,
    /** Preview use case [Preview.Builder.setTargetRotation]. */
    val previewTargetRotation: Int,
    /** VideoCapture [VideoCapture.Builder.setTargetRotation]. */
    val videoEncodeRotation: Int,
    val useViewportCrop: Boolean = true,
    /** Legacy Compose compensation — unused when [guidePortraitLandscape16x9]. */
    val previewCompensationDegrees: Float = 0f,
    /**
     * Phone upright (portrait activity); pipeline forced to landscape 16:9 per CameraX guide:
     * [Rational(16,9)] + [Surface.ROTATION_90], never [display.rotation] on use cases.
     */
    val guidePortraitLandscape16x9: Boolean = false,
)

object AspectResolver {
    private fun rotationToDegrees(rotation: Int): Int = when (rotation) {
        Surface.ROTATION_90 -> 90
        Surface.ROTATION_180 -> 180
        Surface.ROTATION_270 -> 270
        else -> 0
    }

    private fun previewCompensation(displayRotation: Int, viewportRotation: Int): Float {
        if (displayRotation == viewportRotation) return 0f
        return (rotationToDegrees(displayRotation) - rotationToDegrees(viewportRotation)).toFloat()
    }

    fun resolve(
        ratio: FrameGuideRatio,
        displayRotation: Int,
        @Suppress("UNUSED_PARAMETER") forceViewportCrop: Boolean = false,
    ): ResolvedAspect {
        val displayPortrait = isDisplayPortrait(displayRotation)
        val contentPortrait = ratio.heightRatio > ratio.widthRatio
        val screenAspect = ratio.widthRatio / ratio.heightRatio
        val displayRot = normalizeRotation(displayRotation)

        val (rational, viewRot, encodeRot) = when {
            displayPortrait && contentPortrait -> {
                Triple(ratio.toViewportRational(), displayRot, displayRot)
            }
            // Portrait + 16:9 — forced landscape CameraX crop (guide §A).
            // ViewPort rotation bakes 90° into pixels; targetRotation sets metadata.
            // Experiment: try ROTATION_270 on viewport to flip pixel rotation direction.
            displayPortrait && ratio == FrameGuideRatio.RATIO_16_9 -> {
                Triple(
                    ratio.toViewportRational(),
                    Surface.ROTATION_270,
                    Surface.ROTATION_90,
                )
            }
            displayPortrait && !contentPortrait -> {
                Triple(
                    ratio.toViewportRational(),
                    Surface.ROTATION_90,
                    Surface.ROTATION_90,
                )
            }
            !displayPortrait && contentPortrait -> {
                Triple(
                    Rational(
                        (ratio.heightRatio * 1000f).toInt().coerceAtLeast(1),
                        (ratio.widthRatio * 1000f).toInt().coerceAtLeast(1),
                    ),
                    displayRot,
                    displayRot,
                )
            }
            else -> {
                Triple(ratio.toViewportRational(), displayRot, displayRot)
            }
        }

        val guide = displayPortrait && ratio == FrameGuideRatio.RATIO_16_9
        return ResolvedAspect(
            screenApertureAspect = screenAspect,
            viewportRational = rational,
            viewportRotation = viewRot,
            previewTargetRotation = if (guide) Surface.ROTATION_90 else displayRot,
            videoEncodeRotation = encodeRot,
            useViewportCrop = true,
            previewCompensationDegrees = if (guide) {
                // Moto G 5G back cam: +90° makes wide 16:9 band upright on portrait UI.
                90f
            } else {
                previewCompensation(displayRot, viewRot)
            },
            guidePortraitLandscape16x9 = guide,
        )
    }

    private fun isDisplayPortrait(rotation: Int): Boolean =
        rotation == Surface.ROTATION_0 || rotation == Surface.ROTATION_180

    private fun normalizeRotation(rotation: Int): Int = when (rotation) {
        Surface.ROTATION_90, Surface.ROTATION_270, Surface.ROTATION_180, Surface.ROTATION_0 -> rotation
        else -> Surface.ROTATION_0
    }

    /** Display rotation fed into [resolve] — guide mode always assumes upright portrait. */
    fun displayRotationForResolve(
        activityPortraitLocked: Boolean,
        previewAspect: FrameGuideRatio,
        rawDisplayRotation: Int,
    ): Int = if (activityPortraitLocked && previewAspect == FrameGuideRatio.RATIO_16_9) {
        Surface.ROTATION_0
    } else {
        normalizeRotation(rawDisplayRotation)
    }
}