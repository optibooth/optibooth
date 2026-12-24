package de.optibooth.camera.driver.sony

import de.optibooth.camera.CameraLooks
import de.optibooth.core.Log
import de.optibooth.core.LogTags
import de.optibooth.settings.CameraLook
import de.optibooth.settings.SkinSmoothing

/** Creative Look and soft skin effect, both developed by the body into the JPEG and the live view. */
internal class SonyLook(private val sony: SonyPtp) {
    companion object {
        private const val TAG = LogTags.APP
        private const val MAX_TRIES = 3
        const val PROP_CREATIVE_LOOK = 0xD0FA
        const val PROP_SOFT_SKIN = 0xD178

        private val LOOKS = mapOf(
            CameraLook.STANDARD to 1L, CameraLook.PORTRAIT to 2L, CameraLook.NEUTRAL to 3L, CameraLook.VIVID to 4L,
            CameraLook.VIVID_BRIGHT to 5L, CameraLook.FILM to 6L, CameraLook.INSTANT to 7L, CameraLook.SOFT_BRIGHT to 8L,
            CameraLook.BLACK_WHITE to 9L, CameraLook.SEPIA to 10L
        )
        private val SKIN = mapOf(SkinSmoothing.OFF to 1L, SkinSmoothing.LOW to 2L, SkinSmoothing.MEDIUM to 3L, SkinSmoothing.HIGH to 4L)

        fun offered(props: Map<Int, SonyDeviceProp>) = CameraLooks(
            looks = LOOKS.filterValues { it in props[PROP_CREATIVE_LOOK]?.values.orEmpty() }.keys.toList(),
            skin = SKIN.filterValues { it in props[PROP_SOFT_SKIN]?.values.orEmpty() }.keys.toList()
        )
    }

    /** Property to the value it shall have; a value the body has not confirmed yet is sent again. */
    private val wanted = HashMap<Int, Long>()
    private var triesLeft = 0

    /** null = leave it as it is set on the body. */
    fun want(look: CameraLook?, skin: SkinSmoothing?) {
        wanted.clear()
        look?.let { wanted[PROP_CREATIVE_LOOK] = LOOKS.getValue(it) }
        skin?.let { wanted[PROP_SOFT_SKIN] = SKIN.getValue(it) }
        triesLeft = MAX_TRIES
        apply()
    }

    /** Uses the properties read last. Cheap once the body has confirmed everything. */
    fun apply() {
        if (triesLeft <= 0) return
        val open = wanted.filter { (code, value) -> sony.props[code]?.let { it.current != value } == true }
        if (open.isEmpty()) return
        triesLeft--
        if (sony.holdsFocus) {
            sony.holdFocus(false) // half-pressed, the body locks its settings and lists no choices
            sony.readAllExtProps()
        }
        for ((code, value) in open) {
            val prop = sony.props[code]?.takeIf { value in it.values } ?: continue
            sony.setExtProperty(code, prop.dataType, value)
        }
        if (triesLeft == 0) Log.w(TAG, "CAM_LOOK last try for ${open.keys.map { it.toString(16) }}")
    }
}
