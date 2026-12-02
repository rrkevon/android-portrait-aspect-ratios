package com.rozhaustech.orientationlab.gl

import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.Matrix
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/**
 * Shared camera draw for aspect ratios other than portrait 16:9.
 * Portrait widescreen uses [Portrait16x9Program] and must not be switched over to this class.
 */
internal class OesTextureProgram {
    private val programHandle = GlUtil.createProgram(VERTEX_SHADER, FRAGMENT_SHADER)
    private val aPositionLoc = GLES20.glGetAttribLocation(programHandle, "aPosition")
    private val aTextureCoordLoc = GLES20.glGetAttribLocation(programHandle, "aTextureCoord")
    private val uMVPMatrixLoc = GLES20.glGetUniformLocation(programHandle, "uMVPMatrix")
    private val uSTMatrixLoc = GLES20.glGetUniformLocation(programHandle, "uSTMatrix")
    private val uTextureLoc = GLES20.glGetUniformLocation(programHandle, "sTexture")
    private val vertexBuffer = createBuffer(FULL_RECTANGLE_COORDS)
    private val texBuffer = createBuffer(FULL_RECTANGLE_TEX_COORDS)
    private val mvpMatrix = FloatArray(16).also { Matrix.setIdentityM(it, 0) }

    init {
        if (programHandle == 0) throw RuntimeException("failed to create OesTextureProgram")
    }

    /**
     * Draw OES texture to current viewport with rotation baked into [stMatrix].
     * [coverCrop] applies aspect-preserving center crop via UV adjustment.
     */
    fun draw(
        textureId: Int,
        stMatrix: FloatArray,
        sourceWidth: Int,
        sourceHeight: Int,
        destinationWidth: Int,
        destinationHeight: Int,
        coverCrop: Boolean = true,
    ) {
        GLES20.glUseProgram(programHandle)
        GlUtil.checkGlError("glUseProgram")
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, textureId)
        GLES20.glUniform1i(uTextureLoc, 0)

        GLES20.glUniformMatrix4fv(uMVPMatrixLoc, 1, false, mvpMatrix, 0)
        GLES20.glUniformMatrix4fv(uSTMatrixLoc, 1, false, stMatrix, 0)

        // Compute cover-crop UVs if requested
        if (coverCrop) {
            val rotation = extractRotationFromStMatrix(stMatrix)
            val swapsAxes = rotation == 90 || rotation == 270
            val rotatedWidth = if (swapsAxes) sourceHeight.toFloat() else sourceWidth.toFloat()
            val rotatedHeight = if (swapsAxes) sourceWidth.toFloat() else sourceHeight.toFloat()
            val sourceAspect = rotatedWidth / rotatedHeight.coerceAtLeast(1f)
            val destinationAspect = destinationWidth.toFloat() / destinationHeight.coerceAtLeast(1)
            var uMin = 0f
            var uMax = 1f
            var vMin = 0f
            var vMax = 1f
            if (sourceAspect > destinationAspect) {
                val visibleWidth = destinationAspect / sourceAspect
                uMin = (1f - visibleWidth) / 2f
                uMax = 1f - uMin
            } else if (sourceAspect < destinationAspect) {
                val visibleHeight = sourceAspect / destinationAspect
                vMin = (1f - visibleHeight) / 2f
                vMax = 1f - vMin
            }
            val uvCoords = floatArrayOf(
                uMin, vMin,
                uMax, vMin,
                uMin, vMax,
                uMax, vMax,
            )
            val texBuf = ByteBuffer.allocateDirect(uvCoords.size * 4)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer()
                .put(uvCoords)
                .apply { position(0) }
            GLES20.glEnableVertexAttribArray(aTextureCoordLoc)
            GLES20.glVertexAttribPointer(aTextureCoordLoc, 2, GLES20.GL_FLOAT, false, 8, texBuf)
        } else {
            GLES20.glEnableVertexAttribArray(aTextureCoordLoc)
            GLES20.glVertexAttribPointer(aTextureCoordLoc, 2, GLES20.GL_FLOAT, false, 8, texBuffer)
        }

        GLES20.glEnableVertexAttribArray(aPositionLoc)
        GLES20.glVertexAttribPointer(aPositionLoc, 2, GLES20.GL_FLOAT, false, 8, vertexBuffer)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GlUtil.checkGlError("glDrawArrays")
        GLES20.glDisableVertexAttribArray(aPositionLoc)
        GLES20.glDisableVertexAttribArray(aTextureCoordLoc)
        GLES20.glActiveTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, 0)
        GLES20.glUseProgram(0)
    }

    /** Extract approximate rotation degrees (0/90/180/270) from an ST matrix. */
    private fun extractRotationFromStMatrix(stMatrix: FloatArray): Int {
        // The ST matrix from SurfaceTexture encodes rotation in specific elements.
        // For 90/270 rotations, elements [0] and [5] (scale) are swapped signs.
        // We check the sign pattern to determine rotation.
        val m0 = stMatrix[0]
        val m5 = stMatrix[5]
        val m1 = stMatrix[1]
        val m4 = stMatrix[4]
        return when {
            m0 > 0.5f && m5 > 0.5f && Math.abs(m1) < 0.1f && Math.abs(m4) < 0.1f -> 0
            m0 < -0.5f && m5 < -0.5f && Math.abs(m1) < 0.1f && Math.abs(m4) < 0.1f -> 180
            Math.abs(m0) < 0.1f && Math.abs(m5) < 0.1f && m1 > 0.5f && m4 > 0.5f -> 90
            Math.abs(m0) < 0.1f && Math.abs(m5) < 0.1f && m1 < -0.5f && m4 < -0.5f -> 270
            else -> 0
        }
    }

    fun release() {
        GLES20.glDeleteProgram(programHandle)
    }

    companion object {
        private fun createBuffer(values: FloatArray): FloatBuffer =
            ByteBuffer.allocateDirect(values.size * 4)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer()
                .put(values)
                .apply { position(0) }

        private val FULL_RECTANGLE_COORDS = floatArrayOf(
            -1f, -1f,
            1f, -1f,
            -1f, 1f,
            1f, 1f,
        )
        private val FULL_RECTANGLE_TEX_COORDS = floatArrayOf(
            0f, 0f,
            1f, 0f,
            0f, 1f,
            1f, 1f,
        )

        private const val VERTEX_SHADER = """
            uniform mat4 uMVPMatrix;
            uniform mat4 uSTMatrix;
            attribute vec4 aPosition;
            attribute vec4 aTextureCoord;
            varying vec2 vTextureCoord;
            void main() {
                gl_Position = uMVPMatrix * aPosition;
                vTextureCoord = (uSTMatrix * aTextureCoord).xy;
            }
        """

        private const val FRAGMENT_SHADER = """
            #extension GL_OES_EGL_image_external : require
            precision highp float;
            varying vec2 vTextureCoord;
            uniform samplerExternalOES sTexture;
            void main() {
                gl_FragColor = texture2D(sTexture, vTextureCoord);
            }
        """
    }
}
