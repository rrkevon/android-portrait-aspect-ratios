package com.rozhaustech.orientationlab

import android.opengl.Matrix

/**
 * Portrait / preview orientation math ported from Blackmagic Camera.
 * Used to compute the GL rotation that makes camera pixels upright in landscape.
 */
object LabBlackmagicOrientation {

    /**
     * Relative sensor-to-display orientation.
     * [displayDegrees] and [sensorOrientation] are 0/90/180/270.
     * [isBackCamera] matches Blackmagic `R0()` (back-facing).
     */
    fun relativeOrientation(
        displayDegrees: Int,
        sensorOrientation: Int,
        isBackCamera: Boolean,
    ): Int {
        val facing = if (isBackCamera) 1 else -1
        return (sensorOrientation - displayDegrees * facing + 360) % 360
    }

    /**
     * GL rotation that Blackmagic feeds into the texture matrix transform.
     *
     * Mapping: relative 0 → 270, 180 → 90, else (90/270) → 0.
     */
    fun globalRotation(
        displayDegrees: Int,
        sensorOrientation: Int,
        isBackCamera: Boolean,
        flipImage: Boolean = false,
    ): Int {
        val relative = relativeOrientation(displayDegrees, sensorOrientation, isBackCamera)
        var rotation = when (relative) {
            0 -> 270
            180 -> 90
            else -> 0
        }
        if (flipImage) {
            rotation = (rotation + 180) % 360
        }
        return rotation
    }

    /**
     * Rotate a 4x4 texture matrix about its center.
     */
    fun rotateTexMatrix(matrix: FloatArray, rotationDegrees: Float) {
        if (rotationDegrees == 0f) return
        Matrix.translateM(matrix, 0, 0.5f, 0.5f, 0f)
        Matrix.rotateM(matrix, 0, rotationDegrees, 0f, 0f, 1f)
        Matrix.translateM(matrix, 0, -0.5f, -0.5f, 0f)
    }

    /**
     * Center-scale tex matrix to match a crop aspect.
     * [surfaceAspectArg] is already conditioned by the caller.
     * [cropAspect] is typically previewWidth/previewHeight.
     * [axesSwapped] is true when globalRotation is 90 or 270.
     */
    fun cropTexMatrix(
        matrix: FloatArray,
        surfaceAspectArg: Float,
        cropAspect: Float,
        axesSwapped: Boolean,
    ) {
        val scaleX: Float
        val scaleY: Float
        if (cropAspect > surfaceAspectArg) {
            scaleX = surfaceAspectArg / cropAspect
            scaleY = 1f
        } else {
            scaleX = 1f
            scaleY = cropAspect / surfaceAspectArg
        }
        val sx: Float
        val sy: Float
        if (!axesSwapped) {
            sx = scaleY
            sy = scaleX
        } else {
            sx = scaleX
            sy = scaleY
        }
        Matrix.translateM(matrix, 0, 0.5f, 0.5f, 0f)
        Matrix.scaleM(matrix, 0, sx, sy, 1f)
        Matrix.translateM(matrix, 0, -0.5f, -0.5f, 0f)
    }
}
