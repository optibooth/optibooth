package de.optibooth.camera.driver.sony

import de.optibooth.camera.ExposureControl
import de.optibooth.camera.ExposureParam
import de.optibooth.camera.ExposureState

/** Maps Sony device properties to [ExposureControl]s (pure; unit-tested with synthetic datasets). */
internal object SonyExposure {
    const val PROP_WHITE_BALANCE = 0x5005
    const val PROP_F_NUMBER = 0x5007
    const val PROP_FLASH_MODE = 0x500C
    const val PROP_EXPOSURE_MODE = 0x500E
    const val PROP_EXPOSURE_BIAS = 0x5010
    const val PROP_SHUTTER_SPEED = 0xD20D
    const val PROP_ISO = 0xD21E

    private const val MAX_RANGE_OPTIONS = 61

    val codes: Map<ExposureParam, Int> = linkedMapOf(
        ExposureParam.MODE to PROP_EXPOSURE_MODE,
        ExposureParam.APERTURE to PROP_F_NUMBER,
        ExposureParam.SHUTTER to PROP_SHUTTER_SPEED,
        ExposureParam.ISO to PROP_ISO,
        ExposureParam.EV to PROP_EXPOSURE_BIAS,
        ExposureParam.WHITE_BALANCE to PROP_WHITE_BALANCE,
        ExposureParam.FLASH to PROP_FLASH_MODE
    )

    fun toState(props: Map<Int, SonyDeviceProp>): ExposureState? {
        val controls = codes.mapNotNull { (param, code) ->
            val p = props[code] ?: return@mapNotNull null
            val options = when {
                p.values.isNotEmpty() -> p.values.distinct()
                p.range != null && (p.range.last - p.range.first) / p.rangeStep < MAX_RANGE_OPTIONS ->
                    (p.range.first..p.range.last step p.rangeStep).toList()
                else -> listOf(p.current)
            }
            ExposureControl(
                param = param,
                current = p.current,
                options = if (p.current in options) options else listOf(p.current) + options,
                // The exposure mode follows the body's dial on most Alphas: always display-only.
                writable = param != ExposureParam.MODE && p.writable && options.size > 1,
                labels = SonyExposureLabels
            )
        }
        return if (controls.isEmpty()) null else ExposureState(controls)
    }
}
