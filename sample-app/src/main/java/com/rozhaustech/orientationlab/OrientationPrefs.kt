package com.rozhaustech.orientationlab

import android.content.Context

class OrientationPrefs(context: Context) {
    private val prefs = context.getSharedPreferences("orientation_lab", Context.MODE_PRIVATE)

    var orientationMode: OrientationMode
        get() = runCatching {
            OrientationMode.valueOf(
                prefs.getString(KEY_ORIENTATION, OrientationMode.LANDSCAPE.name)!!,
            )
        }.getOrDefault(OrientationMode.LANDSCAPE)
        set(value) = prefs.edit().putString(KEY_ORIENTATION, value.name).apply()

    var lockedOrientation: LockedScreenOrientation
        get() = runCatching {
            LockedScreenOrientation.valueOf(
                prefs.getString(KEY_LOCKED, LockedScreenOrientation.LANDSCAPE.name)!!,
            )
        }.getOrDefault(LockedScreenOrientation.LANDSCAPE)
        set(value) = prefs.edit().putString(KEY_LOCKED, value.name).apply()

    var previewAspect: FrameGuideRatio
        get() = runCatching {
            FrameGuideRatio.valueOf(
                prefs.getString(KEY_ASPECT, FrameGuideRatio.RATIO_16_9.name)!!,
            )
        }.getOrDefault(FrameGuideRatio.RATIO_16_9)
        set(value) = prefs.edit().putString(KEY_ASPECT, value.name).apply()

    companion object {
        private const val KEY_ORIENTATION = "orientation_mode"
        private const val KEY_LOCKED = "locked_orientation"
        private const val KEY_ASPECT = "preview_aspect"
    }
}