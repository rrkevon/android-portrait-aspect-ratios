package com.rozhaustech.orientationlab.gl

import android.opengl.GLES20
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Pass-through blitter for a regular GLES 2D texture with rotation + cover crop. */
internal class Texture2dProgram {
    private val handle = GlUtil.createProgram(VERTEX_SHADER, FRAGMENT_SHADER)
    private val position = GLES20.glGetAttribLocation(handle, "aPosition")
    private val textureCoord = GLES20.glGetAttribLocation(handle, "aTextureCoord")
    private val texture = GLES20.glGetUniformLocation(handle, "sTexture")
    private val alpha = GLES20.glGetUniformLocation(handle, "uAlpha")
    private val vertices = ByteBuffer.allocateDirect(COORDS.size * 4)
        .order(ByteOrder.nativeOrder()).asFloatBuffer().put(COORDS).apply { position(0) }
    private val texCoords = ByteBuffer.allocateDirect(8 * 4)
        .order(ByteOrder.nativeOrder()).asFloatBuffer()

    /**
     * Draw with optional rotation.
     * When [coverCrop] is true (default), aspect-preserving center crop is applied
     * after accounting for axis-swapping rotations. When false, full UVs are used.
     * [flipVertical] flips V after rotation (Bitmap→FBO vs TextureView orientation).
     */
    fun draw(
        textureId: Int,
        rotationDegrees: Int = 0,
        sourceWidth: Int = 1,
        sourceHeight: Int = 1,
        destinationWidth: Int = 1,
        destinationHeight: Int = 1,
        coverCrop: Boolean = true,
        flipVertical: Boolean = false,
    ) {
        val rotation = ((rotationDegrees % 360) + 360) % 360
        var uMin = 0f
        var uMax = 1f
        var vMin = 0f
        var vMax = 1f
        if (coverCrop) {
            val swapsAxes = rotation == 90 || rotation == 270
            val rotatedWidth = if (swapsAxes) sourceHeight else sourceWidth
            val rotatedHeight = if (swapsAxes) sourceWidth else sourceHeight
            val sourceAspect = rotatedWidth.toFloat() / rotatedHeight.coerceAtLeast(1)
            val destinationAspect = destinationWidth.toFloat() / destinationHeight.coerceAtLeast(1)
            if (sourceAspect > destinationAspect) {
                val visibleWidth = destinationAspect / sourceAspect
                uMin = (1f - visibleWidth) / 2f
                uMax = 1f - uMin
            } else if (sourceAspect < destinationAspect) {
                val visibleHeight = sourceAspect / destinationAspect
                vMin = (1f - visibleHeight) / 2f
                vMax = 1f - vMin
            }
        }

        val logicalCorners = floatArrayOf(
            uMin, vMin,
            uMax, vMin,
            uMin, vMax,
            uMax, vMax,
        )
        val coordinates = FloatArray(8)
        for (i in 0 until 4) {
            val u = logicalCorners[i * 2]
            val v = logicalCorners[i * 2 + 1]
            var (sourceU, sourceV) = when (rotation) {
                90 -> (1f - v) to u
                180 -> (1f - u) to (1f - v)
                270 -> v to (1f - u)
                else -> u to v
            }
            if (flipVertical) {
                sourceV = 1f - sourceV
            }
            coordinates[i * 2] = sourceU
            coordinates[i * 2 + 1] = sourceV
        }
        texCoords.clear()
        texCoords.put(coordinates)
        texCoords.position(0)
        GLES20.glUseProgram(handle)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textureId)
        GLES20.glUniform1i(texture, 0)
        GLES20.glUniform1f(alpha, 1f)
        GLES20.glEnableVertexAttribArray(position)
        GLES20.glVertexAttribPointer(position, 2, GLES20.GL_FLOAT, false, 0, vertices)
        GLES20.glEnableVertexAttribArray(textureCoord)
        GLES20.glVertexAttribPointer(textureCoord, 2, GLES20.GL_FLOAT, false, 0, texCoords)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(position)
        GLES20.glDisableVertexAttribArray(textureCoord)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
        GLES20.glUseProgram(0)
    }

    fun release() = GLES20.glDeleteProgram(handle)

    companion object {
        private val COORDS = floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)
        private const val VERTEX_SHADER = """
            attribute vec4 aPosition;
            attribute vec2 aTextureCoord;
            varying vec2 vTextureCoord;
            void main() {
                gl_Position = aPosition;
                vTextureCoord = aTextureCoord;
            }
        """
        private const val FRAGMENT_SHADER = """
            precision mediump float;
            varying vec2 vTextureCoord;
            uniform sampler2D sTexture;
            uniform float uAlpha;
            void main() {
                gl_FragColor = texture2D(sTexture, vTextureCoord) * uAlpha;
            }
        """
    }
}
