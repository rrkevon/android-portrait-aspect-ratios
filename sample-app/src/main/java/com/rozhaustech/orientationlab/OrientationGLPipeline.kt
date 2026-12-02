package com.rozhaustech.orientationlab

import android.content.Context
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.params.StreamConfigurationMap
import android.media.MediaRecorder
import android.opengl.EGL14
import android.opengl.EGLSurface
import android.opengl.GLES20
import android.os.Handler
import android.os.HandlerThread
import android.os.Environment
import android.util.Log
import android.util.Size
import android.view.Surface
import com.rozhaustech.orientationlab.gl.EglCore
import com.rozhaustech.orientationlab.gl.EglWindowSurface
import com.rozhaustech.orientationlab.gl.GlUtil
import com.rozhaustech.orientationlab.gl.OesTextureProgram
import com.rozhaustech.orientationlab.gl.Portrait16x9Program
import com.rozhaustech.orientationlab.gl.Portrait19x6Program
import com.rozhaustech.orientationlab.gl.Texture2dProgram
import java.io.File
import java.io.FileWriter
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Minimal GLES pipeline for portrait-flat 16:9 landscape video.
 *
 * Camera2 → SurfaceTexture (OES) → GLES rotate + 16:9 cover crop → Preview SurfaceView + MediaRecorder.
 *
 * This bakes rotation into pixels so recorded MP4s have upright landscape content
 * with rotation metadata 0 — unlike CameraX viewport/rotation which only sets metadata.
 */
class OrientationGLPipeline(
    private val context: Context,
) {
    companion object {
        private const val TAG = "OrientLabGL"
    }

    private fun debugLog(msg: String) {
        try {
            val logDir = context.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS)
            val logFile = File(logDir, "orientlab_debug.txt")
            val timestamp = java.text.SimpleDateFormat("HH:mm:ss.SS", java.util.Locale.US).format(java.util.Date())
            FileWriter(logFile, true).use { w ->
                w.write("[$timestamp] $msg\n")
            }
        } catch (_: Exception) {}
        Log.i(TAG, msg)
    }

    // ---------- GL thread ----------
    private val glThread = HandlerThread("OrientLabGL").also { it.start() }
    private val glHandler: Handler = Handler(glThread.looper)
    private var eglCore: EglCore? = null
    private var pbufferSurface: EGLSurface? = null
    private var portrait16x9: Portrait16x9Program? = null
    private var portrait19x6: Portrait19x6Program? = null
    /** Shared upright draw for every ratio except 16:9 and 19:6. */
    private var otherRatios: OesTextureProgram? = null
    private var blitProgram: Texture2dProgram? = null

    // ---------- Camera2 ----------
    private var cameraManager: CameraManager? = null
    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var cameraTexture: SurfaceTexture? = null
    private var cameraInputSurface: Surface? = null
    private var oesTextureId = 0
    private val stMatrix = FloatArray(16)
    private val cameraSize = Size(1920, 1080) // camera input: 16:9 landscape after rotation
    private var cameraId = ""

    // ---------- Output surfaces ----------
    private var previewSurface: Surface? = null
    private var previewWindow: EglWindowSurface? = null
    private var recorderSurface: Surface? = null
    private var recorderWindow: EglWindowSurface? = null

    // ---------- Rotation + crop ----------
    /** Rotation degrees (0/90/180/270) to bake into pixels via GLES. */
    private var bakeRotationDegrees = 0
    private var sensorOrientation = 90
    @Volatile private var displayRotation = Surface.ROTATION_0
    /** True when rotation swaps axes (90/270). */
    private val axesSwapped get() = bakeRotationDegrees == 90 || bakeRotationDegrees == 270

    // ---------- State ----------
    @Volatile private var released = false
    private val releasedLock = AtomicBoolean(false)
    private val previewSurfaceReady = AtomicBoolean(false)
    /** 0 = portrait 16:9, 1 = portrait 19:6, 2 = any other ratio. */
    private val drawMode = java.util.concurrent.atomic.AtomicInteger(0)
    private var boundPreviewSurface: Surface? = null
    private val recorderSurfaceReady = AtomicBoolean(false)
    /** True only while a recorder surface is attached. */
    private val recordingEnabled = AtomicBoolean(false)
    private var lastRecordPtsNs = -1L
    private val recorderFramesSubmitted = java.util.concurrent.atomic.AtomicInteger(0)
    /** Signaled when GL pipeline init (EglCore, programs) is complete. */
    private val glInitialized = java.util.concurrent.CountDownLatch(1)
    private var frameCount = 0L

    private val pipelineStarted = AtomicBoolean(false)

    fun start(previewSurface: Surface, recorderSurface: Surface? = null) {
        this.previewSurface = previewSurface
        this.recorderSurface = recorderSurface
        if (!pipelineStarted.compareAndSet(false, true)) return
        released = false
        releasedLock.set(false)
        cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        glHandler.post { initPipelineLocked() }
    }

    private fun initPipelineLocked() {
        if (releasedLock.get()) return
        try {
            eglCore = EglCore(recordable = true)
            pbufferSurface = eglCore!!.createPbufferSurface(1, 1)
            eglCore!!.makeCurrent(pbufferSurface!!)
            portrait16x9 = Portrait16x9Program()
            portrait19x6 = Portrait19x6Program()
            otherRatios = OesTextureProgram()
            blitProgram = Texture2dProgram()
            debugLog("EGL pipeline initialized")
            // Keep the GL context current — the camera texture is created next.
            startCamera2Locked()
            eglCore?.makeNothingCurrent()
            glInitialized.countDown()
        } catch (e: Exception) {
            debugLog("initPipelineLocked failed: ${e.message}")
            glInitialized.countDown()
        }
    }

    private fun startCamera2Locked() {
        try {
            val ids = cameraManager!!.getCameraIdList()
            // Prefer back camera
            cameraId = ids.firstOrNull { id ->
                cameraManager!!.getCameraCharacteristics(id)
                    .get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
            } ?: ids[0]

            val characteristics = cameraManager!!.getCameraCharacteristics(cameraId)
            sensorOrientation = characteristics.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90
            debugLog("Camera $cameraId sensorOrientation=$sensorOrientation")
            updateBakeRotationLocked()

            // Camera input surface via SurfaceTexture (OES)
            oesTextureId = GlUtil.createExternalTextureId()
            cameraTexture = SurfaceTexture(oesTextureId).also { st ->
                st.setDefaultBufferSize(cameraSize.width, cameraSize.height)
                st.setOnFrameAvailableListener({ onCameraFrameAvailable() }, glHandler)
            }
            cameraInputSurface = Surface(cameraTexture)

            cameraManager!!.openCamera(cameraId, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    cameraDevice = camera
                    debugLog("Camera opened")
                    createCaptureSession()
                }
                override fun onDisconnected(camera: CameraDevice) {
                    debugLog("Camera disconnected")
                    camera.close()
                }
                override fun onError(camera: CameraDevice, error: Int) {
                    debugLog("Camera error: $error")
                }
            }, glHandler)
        } catch (e: CameraAccessException) {
            debugLog("startCamera2Locked failed: ${e.message}")
        }
    }

    private fun createCaptureSession() {
        try {
            // Use legacy createCaptureSession with list of surfaces
            cameraDevice!!.createCaptureSession(
                listOf(cameraInputSurface!!),
                object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(session: CameraCaptureSession) {
                        captureSession = session
                        debugLog("Capture session configured")
                        startRepeatingRequests()
                    }
                    override fun onConfigureFailed(session: CameraCaptureSession) {
                        debugLog("Capture session configuration failed")
                    }
                },
                glHandler,
            )
        } catch (e: CameraAccessException) {
            debugLog("createCaptureSession failed: ${e.message}")
        }
    }

    private fun startRepeatingRequests() {
        try {
            val requestBuilder = cameraDevice!!.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW)
            requestBuilder.addTarget(cameraInputSurface!!)
            requestBuilder.set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO as Int)
            val request = requestBuilder.build()
            captureSession!!.setRepeatingRequest(request, null, glHandler)
            debugLog("Repeating capture requests started")
        } catch (e: CameraAccessException) {
            Log.e(TAG, "startRepeatingRequests failed", e)
        }
    }

    /** Called on GL thread when SurfaceTexture has a new frame. */
    private fun onCameraFrameAvailable() {
        if (releasedLock.get()) return
        val st = cameraTexture ?: return
        val core = eglCore ?: return
        if (frameCount < 3) debugLog("onCameraFrameAvailable")
        try {
            core.makeCurrent(pbufferSurface!!)
            st.updateTexImage()
            st.getTransformMatrix(stMatrix)
        } catch (e: Exception) {
            debugLog("updateTexImage failed: ${e.message}")
            return
        }

        frameCount++
        if (frameCount <= 20 || frameCount % 100L == 0L) debugLog("Frame $frameCount available, rendering...")
        // 16:9 and 19:6 stay on their own functions.
        when (drawMode.get()) {
            1 -> renderPortrait19x6(st)
            2 -> renderPortraitOther(st)
            else -> renderPortrait16x9(st)
        }
    }

    /** Portrait 16:9 only. Preview band and 1920×1080 file share this draw. */
    private fun renderPortrait16x9(st: SurfaceTexture) {
        if (releasedLock.get()) return
        val core = eglCore ?: return
        val oesProg = portrait16x9 ?: return

        try {
            core.makeCurrent(pbufferSurface!!)

            // Build combined ST matrix: sensor transform + bake rotation
            val combinedMatrix = FloatArray(16)
            System.arraycopy(stMatrix, 0, combinedMatrix, 0, 16)
            LabBlackmagicOrientation.rotateTexMatrix(combinedMatrix, bakeRotationDegrees.toFloat())

            // ----- Preview output -----
            if (previewSurfaceReady.get() && previewWindow != null) {
                try {
                    previewWindow!!.makeCurrent()
                    val w = previewWindow!!.getWidth().coerceAtLeast(1)
                    val h = previewWindow!!.getHeight().coerceAtLeast(1)
                    GLES20.glViewport(0, 0, w, h)
                    GLES20.glClearColor(0f, 0f, 0f, 1f)
                    GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
                    oesProg.draw(
                        textureId = oesTextureId,
                        stMatrix = combinedMatrix,
                        sourceWidth = cameraSize.width,
                        sourceHeight = cameraSize.height,
                        destinationWidth = w,
                        destinationHeight = h,
                        coverCrop = true,
                    )
                    previewWindow!!.swapBuffers()
                } catch (e: Exception) {
                    Log.w(TAG, "Preview draw failed", e)
                }
            }

            // ----- Recorder output -----
            if (recordingEnabled.get() && recorderSurfaceReady.get() && recorderWindow != null) {
                try {
                    recorderWindow!!.makeCurrent()
                    val w = recorderWindow!!.getWidth().coerceAtLeast(1)
                    val h = recorderWindow!!.getHeight().coerceAtLeast(1)
                    GLES20.glViewport(0, 0, w, h)
                    GLES20.glClearColor(0f, 0f, 0f, 1f)
                    GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
                    oesProg.draw(
                        textureId = oesTextureId,
                        stMatrix = combinedMatrix,
                        sourceWidth = cameraSize.width,
                        sourceHeight = cameraSize.height,
                        destinationWidth = w,
                        destinationHeight = h,
                        coverCrop = true,
                    )
                    // Must stay on the camera's monotonic clock. A zero-based clock
                    // is treated as "before record start" and every frame is dropped.
                    // The saved file is shifted back to 0 after stop.
                    var pts = st.timestamp
                    if (pts <= 0L) pts = System.nanoTime()
                    if (pts <= lastRecordPtsNs) pts = lastRecordPtsNs + 33_000_000L
                    lastRecordPtsNs = pts
                    recorderWindow!!.setPresentationTime(pts)
                    val swapped = recorderWindow!!.swapBuffers()
                    val n = recorderFramesSubmitted.incrementAndGet()
                    if (n <= 2 || !swapped) {
                        debugLog("recorder frame=$n pts=$pts swapped=$swapped")
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Recorder draw failed", e)
                }
            }

            core.makeNothingCurrent()
        } catch (e: Exception) {
            Log.e(TAG, "renderFrame failed", e)
            core.makeNothingCurrent()
        }
    }

    /** Portrait 19:6 only. Same upright bake as 16:9; the short strip center-crops. */
    private fun renderPortrait19x6(st: SurfaceTexture) {
        if (releasedLock.get()) return
        val core = eglCore ?: return
        val oesProg = portrait19x6 ?: return

        try {
            core.makeCurrent(pbufferSurface!!)

            val combinedMatrix = FloatArray(16)
            System.arraycopy(stMatrix, 0, combinedMatrix, 0, 16)
            LabBlackmagicOrientation.rotateTexMatrix(combinedMatrix, bakeRotationDegrees.toFloat())

            if (previewSurfaceReady.get() && previewWindow != null) {
                try {
                    previewWindow!!.makeCurrent()
                    val w = previewWindow!!.getWidth().coerceAtLeast(1)
                    val h = previewWindow!!.getHeight().coerceAtLeast(1)
                    if (frameCount <= 5) debugLog("19:6 preview $w x $h")
                    GLES20.glViewport(0, 0, w, h)
                    GLES20.glClearColor(0f, 0f, 0f, 1f)
                    GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
                    oesProg.draw(
                        textureId = oesTextureId,
                        stMatrix = combinedMatrix,
                        sourceWidth = cameraSize.width,
                        sourceHeight = cameraSize.height,
                        destinationWidth = w,
                        destinationHeight = h,
                        coverCrop = true,
                    )
                    previewWindow!!.swapBuffers()
                } catch (e: Exception) {
                    Log.w(TAG, "19:6 preview draw failed", e)
                }
            }

            if (recordingEnabled.get() && recorderSurfaceReady.get() && recorderWindow != null) {
                try {
                    recorderWindow!!.makeCurrent()
                    val w = recorderWindow!!.getWidth().coerceAtLeast(1)
                    val h = recorderWindow!!.getHeight().coerceAtLeast(1)
                    if (frameCount <= 5) debugLog("19:6 record $w x $h")
                    GLES20.glViewport(0, 0, w, h)
                    GLES20.glClearColor(0f, 0f, 0f, 1f)
                    GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
                    oesProg.draw(
                        textureId = oesTextureId,
                        stMatrix = combinedMatrix,
                        sourceWidth = cameraSize.width,
                        sourceHeight = cameraSize.height,
                        destinationWidth = w,
                        destinationHeight = h,
                        coverCrop = true,
                    )
                    var pts = st.timestamp
                    if (pts <= 0L) pts = System.nanoTime()
                    if (pts <= lastRecordPtsNs) pts = lastRecordPtsNs + 33_000_000L
                    lastRecordPtsNs = pts
                    recorderWindow!!.setPresentationTime(pts)
                    val swapped = recorderWindow!!.swapBuffers()
                    val n = recorderFramesSubmitted.incrementAndGet()
                    if (n <= 2 || !swapped) {
                        debugLog("19:6 recorder frame=$n pts=$pts swapped=$swapped")
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "19:6 recorder draw failed", e)
                }
            }

            core.makeNothingCurrent()
        } catch (e: Exception) {
            Log.e(TAG, "renderPortrait19x6 failed", e)
            core.makeNothingCurrent()
        }
    }

    /** Remaining portrait ratios. Same upright bake; the frame size center-crops. */
    private fun renderPortraitOther(st: SurfaceTexture) {
        if (releasedLock.get()) return
        val core = eglCore ?: return
        val oesProg = otherRatios ?: return

        try {
            core.makeCurrent(pbufferSurface!!)

            val combinedMatrix = FloatArray(16)
            System.arraycopy(stMatrix, 0, combinedMatrix, 0, 16)
            LabBlackmagicOrientation.rotateTexMatrix(combinedMatrix, bakeRotationDegrees.toFloat())

            if (previewSurfaceReady.get() && previewWindow != null) {
                try {
                    previewWindow!!.makeCurrent()
                    val w = previewWindow!!.getWidth().coerceAtLeast(1)
                    val h = previewWindow!!.getHeight().coerceAtLeast(1)
                    if (frameCount <= 5) debugLog("other preview $w x $h")
                    GLES20.glViewport(0, 0, w, h)
                    GLES20.glClearColor(0f, 0f, 0f, 1f)
                    GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
                    oesProg.draw(
                        textureId = oesTextureId,
                        stMatrix = combinedMatrix,
                        sourceWidth = cameraSize.width,
                        sourceHeight = cameraSize.height,
                        destinationWidth = w,
                        destinationHeight = h,
                        coverCrop = true,
                    )
                    previewWindow!!.swapBuffers()
                } catch (e: Exception) {
                    Log.w(TAG, "other preview draw failed", e)
                }
            }

            if (recordingEnabled.get() && recorderSurfaceReady.get() && recorderWindow != null) {
                try {
                    recorderWindow!!.makeCurrent()
                    val w = recorderWindow!!.getWidth().coerceAtLeast(1)
                    val h = recorderWindow!!.getHeight().coerceAtLeast(1)
                    if (frameCount <= 5) debugLog("other record $w x $h")
                    GLES20.glViewport(0, 0, w, h)
                    GLES20.glClearColor(0f, 0f, 0f, 1f)
                    GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
                    oesProg.draw(
                        textureId = oesTextureId,
                        stMatrix = combinedMatrix,
                        sourceWidth = cameraSize.width,
                        sourceHeight = cameraSize.height,
                        destinationWidth = w,
                        destinationHeight = h,
                        coverCrop = true,
                    )
                    var pts = st.timestamp
                    if (pts <= 0L) pts = System.nanoTime()
                    if (pts <= lastRecordPtsNs) pts = lastRecordPtsNs + 33_000_000L
                    lastRecordPtsNs = pts
                    recorderWindow!!.setPresentationTime(pts)
                    val swapped = recorderWindow!!.swapBuffers()
                    val n = recorderFramesSubmitted.incrementAndGet()
                    if (n <= 2 || !swapped) {
                        debugLog("other recorder frame=$n pts=$pts swapped=$swapped")
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "other recorder draw failed", e)
                }
            }

            core.makeNothingCurrent()
        } catch (e: Exception) {
            Log.e(TAG, "renderPortraitOther failed", e)
            core.makeNothingCurrent()
        }
    }

    // ---------- Public API ----------

    /** Called when the preview SurfaceView surface is created. */
    fun setPreviewSurface(surface: Surface, width: Int, height: Int) {
        // Wait for GL pipeline init to complete (eglCore must be non-null)
        try { glInitialized.await() } catch (_: InterruptedException) { Thread.currentThread().interrupt() }
        if (releasedLock.get()) return
        glHandler.post {
            if (releasedLock.get()) return@post
            boundPreviewSurface = surface
            previewWindow?.release()
            previewWindow = EglWindowSurface(eglCore!!, surface, releaseSurface = false)
            previewSurfaceReady.set(true)
            debugLog("Preview surface ready $width x $height")
        }
    }

    /** Called when the preview SurfaceView surface is destroyed. Ignores a surface that was already replaced. */
    fun releasePreviewSurface(surface: Surface) {
        glHandler.post {
            if (boundPreviewSurface !== surface) {
                debugLog("Ignored stale preview release")
                return@post
            }
            boundPreviewSurface = null
            previewSurfaceReady.set(false)
            previewWindow?.release()
            previewWindow = null
        }
    }

    /**
     * 0 keeps the portrait 16:9 draw. 1 uses 19:6. 2 uses the shared draw
     * for the remaining ratios. The destination size does the crop.
     */
    fun setDrawMode(mode: Int) {
        drawMode.set(mode)
        debugLog("drawMode=$mode")
    }

    private fun displayRotationToDegrees(rotation: Int): Int = when (rotation) {
        Surface.ROTATION_90 -> 90
        Surface.ROTATION_180 -> 180
        Surface.ROTATION_270 -> 270
        else -> 0
    }

    private fun updateBakeRotationLocked() {
        val displayDegrees = displayRotationToDegrees(displayRotation)
        bakeRotationDegrees = LabBlackmagicOrientation.globalRotation(
            displayDegrees,
            sensorOrientation,
            isBackCamera = true,
        )
        debugLog(
            "displayRotation=$displayRotation bakeRotationDegrees=$bakeRotationDegrees " +
                "sensorOrientation=$sensorOrientation",
        )
    }

    /** Portrait vs landscape UI; updatable when the user turns the phone. */
    fun setDisplayRotation(rotation: Int) {
        displayRotation = rotation
        glHandler.post { updateBakeRotationLocked() }
    }

    fun bakeRotationDegrees(): Int = bakeRotationDegrees

    /** Start or stop sending frames into the encoder. Call start only after MediaRecorder.start(). */
    fun setRecordingEnabled(enabled: Boolean) {
        val latch = java.util.concurrent.CountDownLatch(1)
        glHandler.post {
            recordingEnabled.set(enabled)
            if (!enabled) {
                lastRecordPtsNs = -1L
            }
            debugLog("recordingEnabled=$enabled frames=${recorderFramesSubmitted.get()}")
            latch.countDown()
        }
        latch.await()
    }

    /** Attach the encoder input surface. Returns after the GL window exists so [MediaRecorder.start] is safe. */
    fun setRecorderSurface(surface: Surface, width: Int, height: Int) {
        try { glInitialized.await() } catch (_: InterruptedException) { Thread.currentThread().interrupt() }
        val latch = java.util.concurrent.CountDownLatch(1)
        glHandler.post {
            try {
                if (!releasedLock.get() && eglCore != null) {
                    recorderWindow?.release()
                    recorderWindow = EglWindowSurface(eglCore!!, surface, releaseSurface = false)
                    recorderFramesSubmitted.set(0)
                    lastRecordPtsNs = -1L
                    recorderSurfaceReady.set(true)
                    recordingEnabled.set(true)
                    debugLog("Recorder surface ready $width x $height")
                }
            } catch (e: Exception) {
                debugLog("setRecorderSurface failed: ${e.message}")
                recorderSurfaceReady.set(false)
            } finally {
                latch.countDown()
            }
        }
        latch.await()
    }

    /** Create a SurfaceTexture + Surface for MediaRecorder, returns the Surface to pass to setOutputSurface. */
    fun prepareRecorderSurface(width: Int, height: Int): Surface {
        try { glInitialized.await() } catch (_: InterruptedException) { Thread.currentThread().interrupt() }
        val result = AtomicReference<Surface?>(null)
        val latch = java.util.concurrent.CountDownLatch(1)
        glHandler.post {
            if (releasedLock.get()) {
                latch.countDown()
                return@post
            }
            // Create an external texture + SurfaceTexture for MediaRecorder to consume
            val texId = GlUtil.createExternalTextureId()
            val st = SurfaceTexture(texId).also { sTex ->
                sTex.setDefaultBufferSize(width, height)
            }
            val surface = Surface(st)
            recorderSurface = surface
            recorderWindow?.release()
            recorderWindow = EglWindowSurface(eglCore!!, surface, releaseSurface = false)
            recorderSurfaceReady.set(true)
            result.set(surface)
            Log.i(TAG, "Prepared recorder surface $width x $height, texId=$texId")
            latch.countDown()
        }
        latch.await()
        return result.get() ?: throw IllegalStateException("Failed to create recorder surface")
    }

    /** Release recorder surface (stop recording). */
    fun releaseRecorderSurface() {
        glHandler.post {
            recordingEnabled.set(false)
            recorderSurfaceReady.set(false)
            lastRecordPtsNs = -1L
            recorderWindow?.release()
            recorderWindow = null
            recorderSurface?.release()
            recorderSurface = null
        }
    }

    /** Set bake rotation degrees (0/90/180/270). */
    fun setBakeRotation(degrees: Int) {
        bakeRotationDegrees = ((degrees % 360) + 360) % 360
    }

    fun release() {
        if (releasedLock.getAndSet(true)) return
        glHandler.post {
            try {
                captureSession?.stopRepeating()
                captureSession?.close()
            } catch (_: Exception) {}
            captureSession = null
            try {
                cameraDevice?.close()
            } catch (_: Exception) {}
            cameraDevice = null
            cameraManager = null

            previewWindow?.release()
            previewWindow = null
            recorderWindow?.release()
            recorderWindow = null
            recorderSurface?.release()
            recorderSurface = null

            cameraTexture?.release()
            cameraTexture = null
            cameraInputSurface?.release()
            cameraInputSurface = null
            if (oesTextureId != 0) {
                GLES20.glDeleteTextures(1, intArrayOf(oesTextureId), 0)
                oesTextureId = 0
            }

            portrait16x9?.release()
            portrait16x9 = null
            portrait19x6?.release()
            portrait19x6 = null
            otherRatios?.release()
            otherRatios = null
            blitProgram?.release()
            blitProgram = null

            pbufferSurface?.let { eglCore?.releaseSurface(it) }
            pbufferSurface = null
            eglCore?.release()
            eglCore = null

            glThread.quitSafely()
        }
    }
}
