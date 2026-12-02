package com.rozhaustech.orientationlab

import android.content.ContentValues
import android.content.Context
import android.media.MediaMetadataRetriever
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.util.Log
import android.view.Surface
import androidx.lifecycle.ViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import java.io.FileWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class LabUiState(
    val orientationMode: OrientationMode = OrientationMode.PORTRAIT,
    val lockedOrientation: LockedScreenOrientation = LockedScreenOrientation.PORTRAIT,
    val previewAspect: FrameGuideRatio = FrameGuideRatio.RATIO_16_9,
    val displayRotation: Int = android.view.Surface.ROTATION_0,
    val hudLine: String = "",
    val cameraBound: Boolean = false,
    val recording: Boolean = false,
    val lastRecordingPath: String? = null,
    val recordMessage: String? = null,
    /** Width÷height of visible aperture on screen (mask + viewport). */
    val screenApertureAspect: Float = 16f / 9f,
    val viewportCropActive: Boolean = true,
    val cropHint: String? = null,
    /** GLES bake rotation degrees (0/90/180/270) applied to pixels. */
    val previewCompensationDegrees: Float = 90f,
    /** Portrait UI + 16:9 — fixed landscape GLES pipeline. */
    val guidePortraitLandscape16x9: Boolean = true,
    /** Portrait UI + 19:6 strip. Never true at the same time as 16:9. */
    val guidePortrait19x6: Boolean = false,
)

class OrientationViewModel(
    private val appContext: Context,
) : ViewModel() {
    private val _state = MutableStateFlow(
        LabUiState(),
    )
    val state: StateFlow<LabUiState> = _state.asStateFlow()

    private val glPipeline = OrientationGLPipeline(appContext)
    private var mediaRecorder: MediaRecorder? = null
    private var recorderPfd: ParcelFileDescriptor? = null
    private var recordingUri: Uri? = null
    private var previewSurface: Surface? = null

    private var cameraPermissionGranted = false
    private var micPermissionGranted = false

    // Main-thread handler for MediaRecorder operations
    private val mainHandler = Handler(Looper.getMainLooper())

    private fun debugLog(msg: String) {
        try {
            val logDir = appContext.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS)
            val logFile = File(logDir, "orientlab_debug.txt")
            val timestamp = SimpleDateFormat("HH:mm:ss.SS", Locale.US).format(Date())
            FileWriter(logFile, true).use { w ->
                w.write("[$timestamp] VM: $msg\n")
            }
        } catch (_: Exception) {}
        Log.i("OrientLabVM", msg)
    }

    fun applyLaunchOverrides(
        orientation: OrientationMode?,
        aspect: FrameGuideRatio?,
        forceCrop: Boolean = false,
    ) {
        var next = _state.value
        if (aspect != null) {
            next = next.copy(previewAspect = aspect)
        }
        if (orientation != null) {
            next = next.copy(orientationMode = orientation)
        }
        val shaped = shapeFor(next.previewAspect)
        glPipeline.setDrawMode(shaped.drawMode)
        next = next.copy(
            screenApertureAspect = shaped.aperture,
            guidePortraitLandscape16x9 = shaped.drawMode == 0,
            guidePortrait19x6 = shaped.drawMode == 1,
        )
        _state.value = next.copy(hudLine = buildHud(next))
    }

    /** Every shape chip. 16:9 and 19:6 keep their own preview and file size. */
    fun onAspect(ratio: FrameGuideRatio) {
        if (_state.value.recording) return
        val shaped = shapeFor(ratio)
        glPipeline.setDrawMode(shaped.drawMode)
        _state.update {
            val next = it.copy(
                previewAspect = ratio,
                screenApertureAspect = shaped.aperture,
                guidePortraitLandscape16x9 = shaped.drawMode == 0,
                guidePortrait19x6 = shaped.drawMode == 1,
            )
            next.copy(hudLine = buildHud(next))
        }
    }

    fun onOrientationMode(mode: OrientationMode) {
        if (_state.value.recording) return
        _state.update {
            val next = it.copy(orientationMode = mode)
            next.copy(hudLine = buildHud(next))
        }
    }

    fun captureLockFromDisplay(displayRotation: Int) {
        val locked = when (displayRotation) {
            android.view.Surface.ROTATION_180 -> LockedScreenOrientation.PORTRAIT_REVERSED
            android.view.Surface.ROTATION_270 -> LockedScreenOrientation.LANDSCAPE_REVERSED
            android.view.Surface.ROTATION_90 -> LockedScreenOrientation.LANDSCAPE
            else -> LockedScreenOrientation.PORTRAIT
        }
        _state.update {
            val next = it.copy(
                orientationMode = OrientationMode.LOCK_CURRENT,
                lockedOrientation = locked,
            )
            next.copy(hudLine = buildHud(next))
        }
    }

    fun onDisplayRotation(rotation: Int) {
        glPipeline.setDisplayRotation(rotation)
        val bake = glPipeline.bakeRotationDegrees()
        _state.update {
            val next = it.copy(
                displayRotation = rotation,
                previewCompensationDegrees = bake.toFloat(),
            )
            next.copy(hudLine = buildHud(next))
        }
    }

    fun activityOrientationRequest(): Int =
        _state.value.orientationMode.toActivityOrientation(_state.value.lockedOrientation)

    private data class AspectShape(val drawMode: Int, val aperture: Float, val width: Int, val height: Int)

    /** 0 = 16:9 draw, 1 = 19:6 draw, 2 = shared draw for the rest. */
    private fun shapeFor(ratio: FrameGuideRatio): AspectShape = when (ratio) {
        FrameGuideRatio.RATIO_16_9 -> AspectShape(
            0,
            Portrait16x9.APERTURE,
            Portrait16x9.WIDTH,
            Portrait16x9.HEIGHT,
        )
        FrameGuideRatio.RATIO_19_6 -> AspectShape(
            1,
            Portrait19x6.APERTURE,
            Portrait19x6.WIDTH,
            Portrait19x6.HEIGHT,
        )
        else -> {
            val (width, height) = PortraitOtherRatios.size(ratio)
            AspectShape(2, width.toFloat() / height, width, height)
        }
    }

    fun setCameraPermissionGranted(granted: Boolean) {
        cameraPermissionGranted = granted
    }

    fun setMicPermissionGranted(granted: Boolean) {
        micPermissionGranted = granted
    }

    fun onPreviewSurfaceCreated(surface: Surface, width: Int, height: Int) {
        previewSurface = surface
        glPipeline.start(surface)
        glPipeline.setPreviewSurface(surface, width, height)
        _state.update { it.copy(cameraBound = true, hudLine = buildHud(it)) }
        debugLog("GLES preview surface created $width x $height, cameraBound=true")
    }

    fun onPreviewSurfaceDestroyed(surface: Surface) {
        if (previewSurface === surface) previewSurface = null
        glPipeline.releasePreviewSurface(surface)
        if (previewSurface == null) {
            _state.update { it.copy(cameraBound = false, hudLine = buildHud(it)) }
        }
    }

    fun toggleRecording() {
        debugLog("toggleRecording called, mediaRecorder=$mediaRecorder")
        val current = mediaRecorder
        if (current != null) {
            stopRecording()
            return
        }
        startRecording()
    }

    private fun startRecording() {
        debugLog("startRecording called, micPermissionGranted=$micPermissionGranted, previewSurface=$previewSurface")
        if (previewSurface == null) {
            _state.update { it.copy(recordMessage = "Camera not ready") }
            return
        }

        mainHandler.post {
            try {
                val name = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                val contentValues = ContentValues().apply {
                    put(MediaStore.Video.Media.DISPLAY_NAME, "OrientLab_$name")
                    put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        put(
                            MediaStore.Video.Media.RELATIVE_PATH,
                            "DCIM/ProdAssistOrientationLab",
                        )
                    }
                }
                val collection = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)

                val outputUri = appContext.contentResolver.insert(collection, contentValues)
                    ?: throw RuntimeException("Failed to create MediaStore entry")
                val pfd = appContext.contentResolver.openFileDescriptor(outputUri, "w")
                    ?: throw RuntimeException("Failed to open recording file")
                recorderPfd = pfd
                recordingUri = outputUri

                val recorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    MediaRecorder(appContext)
                } else {
                    @Suppress("DEPRECATION")
                    MediaRecorder()
                }
                if (micPermissionGranted) {
                    recorder.setAudioSource(MediaRecorder.AudioSource.MIC)
                }
                recorder.setVideoSource(MediaRecorder.VideoSource.SURFACE)
                recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                recorder.setVideoEncoder(MediaRecorder.VideoEncoder.H264)
                if (micPermissionGranted) {
                    recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                }
                val shaped = shapeFor(_state.value.previewAspect)
                val videoWidth = shaped.width
                val videoHeight = shaped.height
                recorder.setVideoEncodingBitRate(12_000_000)
                recorder.setVideoFrameRate(30)
                recorder.setVideoSize(videoWidth, videoHeight)
                if (micPermissionGranted) {
                    recorder.setAudioSamplingRate(48_000)
                    recorder.setAudioEncodingBitRate(128_000)
                }
                recorder.setOutputFile(pfd.fileDescriptor)
                // Pixels are rotated in GL. Metadata stays 0 so players do not rotate again.
                recorder.setOrientationHint(0)
                recorder.prepare()
                val encoderSurface = recorder.surface
                glPipeline.setRecorderSurface(encoderSurface, videoWidth, videoHeight)
                recorder.start()
                mediaRecorder = recorder
                glPipeline.setRecordingEnabled(true)

                _state.update {
                    it.copy(
                        recording = true,
                        recordMessage = "Recording…",
                        lastRecordingPath = null,
                        hudLine = buildHud(it.copy(recording = true)),
                    )
                }
                debugLog("Recording started (${videoWidth}x${videoHeight}, orientationHint=0)")
            } catch (e: Exception) {
                Log.e("OrientLab", "startRecording failed", e)
                debugLog("startRecording failed: ${e.message}")
                runCatching { mediaRecorder?.release() }
                mediaRecorder = null
                glPipeline.releaseRecorderSurface()
                runCatching { recorderPfd?.close() }
                recorderPfd = null
                recordingUri?.let { runCatching { appContext.contentResolver.delete(it, null, null) } }
                recordingUri = null
                _state.update {
                    it.copy(recordMessage = "Record failed: ${e.message}")
                }
            }
        }
    }

    private fun stopRecording() {
        mainHandler.post {
            val recorder = mediaRecorder
            if (recorder == null) return@post
            glPipeline.setRecordingEnabled(false)
            try {
                recorder.stop()
                recorder.release()
            } catch (e: Exception) {
                Log.w("OrientLab", "stopRecording cleanup", e)
                debugLog("stopRecording cleanup: ${e.javaClass.simpleName}: ${e.message}")
            }
            mediaRecorder = null
            glPipeline.releaseRecorderSurface()
            runCatching { recorderPfd?.close() }
            recorderPfd = null
            val saved = recordingUri
            recordingUri = null
            if (saved != null) {
                val rebaseMsg = runCatching { Mp4TimestampRebase.rebaseToZero(appContext, saved) }
                    .getOrElse { "rebase failed: ${it.message}" }
                debugLog(rebaseMsg)
            }
            logSavedClip(saved)

            _state.update {
                it.copy(
                    recording = false,
                    recordMessage = if (saved != null) "Saved: $saved" else "Saved",
                    lastRecordingPath = saved?.toString(),
                    hudLine = buildHud(it.copy(recording = false)),
                )
            }
            debugLog("Recording stopped uri=$saved")
        }
    }

    private fun logSavedClip(uri: Uri?) {
        if (uri == null) return
        runCatching {
            MediaMetadataRetriever().use { mmr ->
                mmr.setDataSource(appContext, uri)
                val w = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                val h = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                val rot = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION) ?: "0"
                val label = _state.value.previewAspect.label
                Log.i("OrientLab", "record label=$label crop=1 size=${w}x$h rotation=$rot uri=$uri")
            }
        }.onFailure { Log.w("OrientLab", "record metadata failed: $it") }
    }

    fun clearRecordMessage() {
        _state.update { it.copy(recordMessage = null) }
    }

    fun buildHud(s: LabUiState): String {
        val rot = when (s.displayRotation) {
            android.view.Surface.ROTATION_90 -> "90°"
            android.view.Surface.ROTATION_180 -> "180°"
            android.view.Surface.ROTATION_270 -> "270°"
            else -> "0°"
        }
        val guide = when {
            s.guidePortrait19x6 -> "  guide=P19x6"
            s.guidePortraitLandscape16x9 -> "  guide=P16x9"
            else -> ""
        }
        return "orient=${s.orientationMode.label}  lock=${s.lockedOrientation.label}  " +
            "aspect=${s.previewAspect.label}  displayRot=$rot$guide  " +
            "previewOff=${s.previewCompensationDegrees.toInt()}°  gles=ON"
    }

    override fun onCleared() {
        stopRecording()
        glPipeline.release()
        super.onCleared()
    }
}
