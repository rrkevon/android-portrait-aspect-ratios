package com.rozhaustech.orientationlab

import android.content.pm.ActivityInfo

/** Filmic Pro–style UI orientation (activity [requestedOrientation]). */
enum class OrientationMode(val label: String) {
    /** Free rotate with sensor. */
    AUTO("Auto"),
    /** Landscape edge. */
    LANDSCAPE("Landscape"),
    /** Portrait edge. */
    PORTRAIT("Portrait"),
    /** Freeze to rotation when selected. */
    LOCK_CURRENT("Lock"),
}

enum class LockedScreenOrientation(val activityInfoValue: Int, val label: String) {
    PORTRAIT(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, "Portrait"),
    LANDSCAPE(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE, "Landscape"),
    PORTRAIT_REVERSED(ActivityInfo.SCREEN_ORIENTATION_REVERSE_PORTRAIT, "Portrait rev."),
    LANDSCAPE_REVERSED(ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE, "Landscape rev."),
}

/** Cinematic / social aspect presets (preview mask + CameraX viewport crop on record). */
enum class FrameGuideRatio(val widthRatio: Float, val heightRatio: Float, val label: String) {
    RATIO_16_9(16f, 9f, "16:9"),
    RATIO_19_6(19f, 6f, "19:6"),
    RATIO_17_9(17f, 9f, "17:9"),
    RATIO_2_39_1(2.39f, 1f, "2.39:1"),
    RATIO_1_85_1(1.85f, 1f, "1.85:1"),
    RATIO_4_3(4f, 3f, "4:3"),
    RATIO_1_1(1f, 1f, "1:1"),
    RATIO_9_16(9f, 16f, "9:16"),
}

fun FrameGuideRatio.toViewportRational(): android.util.Rational {
    val w = (widthRatio * 1000f).toInt().coerceAtLeast(1)
    val h = (heightRatio * 1000f).toInt().coerceAtLeast(1)
    return android.util.Rational(w, h)
}

fun OrientationMode.toActivityOrientation(locked: LockedScreenOrientation): Int = when (this) {
    OrientationMode.AUTO -> ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
    OrientationMode.LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
    OrientationMode.PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
    OrientationMode.LOCK_CURRENT -> locked.activityInfoValue
}