package com.rozhaustech.orientationlab.gl

import android.opengl.EGL14
import android.opengl.EGLSurface
import android.view.Surface

/** EGL window surface bound to an Android [Surface] (TextureView, MediaRecorder, etc.). */
internal class EglWindowSurface(
    private val eglCore: EglCore,
    private val surface: Surface,
    private val releaseSurface: Boolean,
) {
    var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE
        private set

    init {
        eglSurface = eglCore.createWindowSurface(surface)
    }

    fun makeCurrent() = eglCore.makeCurrent(eglSurface)
    fun swapBuffers(): Boolean = eglCore.swapBuffers(eglSurface)
    fun setPresentationTime(nsecs: Long) = eglCore.setPresentationTime(eglSurface, nsecs)
    fun getWidth(): Int = eglCore.querySurface(eglSurface, EGL14.EGL_WIDTH)
    fun getHeight(): Int = eglCore.querySurface(eglSurface, EGL14.EGL_HEIGHT)

    fun release() {
        eglCore.releaseSurface(eglSurface)
        eglSurface = EGL14.EGL_NO_SURFACE
        if (releaseSurface) {
            try {
                surface.release()
            } catch (_: Exception) {
            }
        }
    }
}
