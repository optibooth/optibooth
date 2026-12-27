package de.optibooth.camera

import android.graphics.Bitmap
import android.graphics.ColorSpace
import android.graphics.Rect
import android.hardware.HardwareBuffer
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.graphics.opengl.FrameBuffer
import androidx.graphics.opengl.egl.EGLConfigAttributes
import androidx.graphics.opengl.egl.EGLManager
import androidx.opengl.EGLExt
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Turns live frames that only exist in graphics memory into upright bitmaps, without the CPU touching a
 * pixel. This is the one kind of live view that every camera with Ultra HDR photos delivers next to them.
 *
 * Everything runs on the thread that created the object. A few bitmaps take turns: whoever keeps a frame
 * has to copy it.
 */
@RequiresApi(Build.VERSION_CODES.Q)
internal class GpuLiveFrames : AutoCloseable {

    private class Slot(val target: FrameBuffer, val bitmap: Bitmap)

    private val egl = EGLManager()
    private val program: Int
    private val texture: Int
    private val corners = floats(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)
    private val slots = arrayOfNulls<Slot>(SLOTS)
    private var next = 0

    init {
        egl.initialize()
        egl.createContext(checkNotNull(egl.loadConfig(EGLConfigAttributes.RGBA_8888)) { "no EGL configuration" })
        program = link(VERTEX, FRAGMENT)
        texture = IntArray(1).also { GLES20.glGenTextures(1, it, 0) }[0]
    }

    /** [crop]: the valid part of [source]; [rotationDegrees]: clockwise, until the picture stands upright. */
    fun convert(source: HardwareBuffer, crop: Rect, rotationDegrees: Int): Bitmap {
        val turned = rotationDegrees == 90 || rotationDegrees == 270
        val slot = slot(if (turned) crop.height() else crop.width(), if (turned) crop.width() else crop.height())
        val image = checkNotNull(egl.eglSpec.eglCreateImageFromHardwareBuffer(source)) { "live frame is not usable as a texture" }
        try {
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(EXTERNAL, texture)
            GLES20.glTexParameteri(EXTERNAL, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(EXTERNAL, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(EXTERNAL, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(EXTERNAL, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            EGLExt.glEGLImageTargetTexture2DOES(EXTERNAL, image)

            slot.target.makeCurrent()
            GLES20.glViewport(0, 0, slot.bitmap.width, slot.bitmap.height)
            GLES20.glUseProgram(program)
            attribute("position", corners)
            attribute("spot", sensorCorners(source, crop, rotationDegrees))
            GLES20.glUniform1i(GLES20.glGetUniformLocation(program, "frame"), 0)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            // The camera takes its buffer back and the screen reads ours right after this.
            GLES20.glFinish()
            val error = GLES20.glGetError()
            check(error == GLES20.GL_NO_ERROR) { "GL error 0x${error.toString(16)}" }
        } finally {
            egl.eglSpec.eglDestroyImageKHR(image)
        }
        return slot.bitmap
    }

    /** For the corners of the upright picture, first row first as in a bitmap: where they are in [source]. */
    private fun sensorCorners(source: HardwareBuffer, crop: Rect, rotationDegrees: Int) = floats(
        *listOf(0f to 0f, 1f to 0f, 0f to 1f, 1f to 1f).flatMap { (x, y) ->
            val (sx, sy) = SensorPoint.of(x, y, rotationDegrees)
            listOf((crop.left + sx * crop.width()) / source.width, (crop.top + sy * crop.height()) / source.height)
        }.toFloatArray()
    )

    private fun slot(width: Int, height: Int): Slot {
        next = (next + 1) % slots.size
        slots[next]?.let { if (it.bitmap.width == width && it.bitmap.height == height) return it else it.target.close() }
        val usage = HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE or HardwareBuffer.USAGE_GPU_COLOR_OUTPUT
        val buffer = HardwareBuffer.create(width, height, HardwareBuffer.RGBA_8888, 1, usage)
        val bitmap = checkNotNull(Bitmap.wrapHardwareBuffer(buffer, ColorSpace.get(ColorSpace.Named.SRGB))) { "no bitmap for the live view" }
        return Slot(FrameBuffer(egl.eglSpec, buffer), bitmap).also { slots[next] = it }
    }

    private fun attribute(name: String, values: java.nio.FloatBuffer) {
        val at = GLES20.glGetAttribLocation(program, name)
        GLES20.glEnableVertexAttribArray(at)
        GLES20.glVertexAttribPointer(at, 2, GLES20.GL_FLOAT, false, 0, values)
    }

    /** The bitmaps handed out stay valid as long as someone holds them. */
    override fun close() {
        slots.forEach { it?.target?.close() }
        slots.fill(null)
        GLES20.glDeleteTextures(1, intArrayOf(texture), 0)
        GLES20.glDeleteProgram(program)
        egl.release()
    }

    private companion object {
        /** One on screen, one about to be drawn, one being filled, one spare. */
        const val SLOTS = 4
        const val EXTERNAL = GLES11Ext.GL_TEXTURE_EXTERNAL_OES

        const val VERTEX = """
            attribute vec2 position;
            attribute vec2 spot;
            varying vec2 at;
            void main() {
                gl_Position = vec4(position, 0.0, 1.0);
                at = spot;
            }
        """
        const val FRAGMENT = """
            #extension GL_OES_EGL_image_external : require
            precision mediump float;
            uniform samplerExternalOES frame;
            varying highp vec2 at;
            void main() {
                gl_FragColor = vec4(texture2D(frame, at).rgb, 1.0);
            }
        """

        fun floats(vararg values: Float): java.nio.FloatBuffer =
            ByteBuffer.allocateDirect(values.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().put(values).apply { rewind() }

        fun link(vertex: String, fragment: String): Int {
            val program = GLES20.glCreateProgram()
            for ((type, source) in listOf(GLES20.GL_VERTEX_SHADER to vertex, GLES20.GL_FRAGMENT_SHADER to fragment)) {
                val shader = GLES20.glCreateShader(type)
                GLES20.glShaderSource(shader, source.trimIndent())
                GLES20.glCompileShader(shader)
                val ok = IntArray(1).also { GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, it, 0) }[0]
                check(ok != 0) { "shader: ${GLES20.glGetShaderInfoLog(shader)}" }
                GLES20.glAttachShader(program, shader)
                GLES20.glDeleteShader(shader)
            }
            GLES20.glLinkProgram(program)
            val ok = IntArray(1).also { GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, it, 0) }[0]
            check(ok != 0) { "program: ${GLES20.glGetProgramInfoLog(program)}" }
            return program
        }
    }
}
