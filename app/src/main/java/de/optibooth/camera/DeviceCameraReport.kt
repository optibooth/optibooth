package de.optibooth.camera

import android.content.Context
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraExtensionCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Build
import android.util.Size

/** What the camera of this device offers to apps, for the shared diagnostics: devices differ a lot. */
internal object DeviceCameraReport {

    fun of(context: Context, cameraId: String, chars: CameraCharacteristics): String = buildString {
        appendLine("${Build.MANUFACTURER} ${Build.MODEL} | Android ${Build.VERSION.RELEASE} | Media class ${mediaClass()}")
        val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        fun largest(format: Int) = map?.getOutputSizes(format)?.maxByOrNull { it.width.toLong() * it.height } ?: "-"
        appendLine("Largest JPEG: ${largest(ImageFormat.JPEG)} | YUV: ${largest(ImageFormat.YUV_420_888)} | RAW: ${largest(ImageFormat.RAW_SENSOR)}")
        appendLine("Slow high resolution: ${map?.getHighResolutionOutputSizes(ImageFormat.JPEG)?.joinToString().orEmpty().ifEmpty { "-" }}")
        appendLine("YUV 4:3: ${map?.getOutputSizes(ImageFormat.YUV_420_888)?.filter { it.isFourToThree() }?.joinToString().orEmpty()}")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) appendLine("Ultra HDR: ${largest(ImageFormat.JPEG_R)}")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) appendLine("Sensor: ${chars.get(CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE_MAXIMUM_RESOLUTION) ?: "-"} at most")
        fun modes(name: String, key: CameraCharacteristics.Key<IntArray>) = appendLine("$name: ${chars.get(key)?.joinToString(" ") ?: "-"}")
        modes("Tone mapping", CameraCharacteristics.TONEMAP_AVAILABLE_TONE_MAP_MODES)
        appendLine("Frame rates: ${chars.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)?.joinToString { "${it.lower}-${it.upper}" } ?: "-"}")
        modes("Exposure modes (6 = low light boost)", CameraCharacteristics.CONTROL_AE_AVAILABLE_MODES)
        modes("Scene modes (1 = faces, 18 = HDR)", CameraCharacteristics.CONTROL_AVAILABLE_SCENE_MODES)
        modes("Capabilities", CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) appendLine("Zoom: ${chars.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)}")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) appendLine("Extensions: ${extensions(context, cameraId)}")
    }

    private fun Size.isFourToThree() = width * 3 == height * 4

    private fun mediaClass(): String =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Build.VERSION.MEDIA_PERFORMANCE_CLASS.toString() else "-"

    @androidx.annotation.RequiresApi(Build.VERSION_CODES.S)
    private fun extensions(context: Context, cameraId: String): String {
        val offered = context.getSystemService(CameraManager::class.java).getCameraExtensionCharacteristics(cameraId).supportedExtensions
        return offered.joinToString {
            when (it) {
                CameraExtensionCharacteristics.EXTENSION_AUTOMATIC -> "auto"
                CameraExtensionCharacteristics.EXTENSION_FACE_RETOUCH -> "face retouch"
                CameraExtensionCharacteristics.EXTENSION_BOKEH -> "bokeh"
                CameraExtensionCharacteristics.EXTENSION_HDR -> "HDR"
                CameraExtensionCharacteristics.EXTENSION_NIGHT -> "night"
                else -> "$it"
            }
        }.ifEmpty { "none" }
    }
}
