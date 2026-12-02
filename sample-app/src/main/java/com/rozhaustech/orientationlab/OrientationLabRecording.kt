package com.rozhaustech.orientationlab

import android.content.ContentValues
import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.Log
import androidx.camera.video.VideoRecordEvent

/**
 * Logs encoded width/height after finalize so adb tests can verify portrait deliverables.
 */
fun logRecordedDimensions(
    context: Context,
    uri: Uri?,
    label: String,
    viewportCropActive: Boolean,
) {
    if (uri == null) return
    runCatching {
        MediaMetadataRetriever().use { mmr ->
            mmr.setDataSource(context, uri)
            val w = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
            val h = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
            val rot = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
            Log.i(
                "OrientLab",
                "record label=$label crop=${if (viewportCropActive) 1 else 0} " +
                    "size=${w}x$h rotation=${rot ?: "0"} uri=$uri",
            )
        }
    }.onFailure {
        Log.w("OrientLab", "record metadata failed: $it")
    }
}