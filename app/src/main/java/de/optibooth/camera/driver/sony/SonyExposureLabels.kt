package de.optibooth.camera.driver.sony

import androidx.annotation.StringRes
import de.optibooth.R
import de.optibooth.camera.ExposureBias
import de.optibooth.camera.ExposureLabels
import de.optibooth.camera.ExposureParam
import java.util.Locale

/** Sony property values as text; pure so it can be unit-tested. */
internal object SonyExposureLabels : ExposureLabels {

    @StringRes
    override fun nameRes(param: ExposureParam, value: Long): Int? = when (param) {
        ExposureParam.MODE -> when (value and 0xFFFF) {
            0x8015L, 0x8016L, 0x8017L, 0x8018L, 0x8019L -> R.string.exposure_mode_scene
            else -> null
        }
        ExposureParam.WHITE_BALANCE -> when (value) {
            0x0004L -> R.string.wb_daylight
            0x8011L -> R.string.wb_shade
            0x8010L -> R.string.wb_cloudy
            0x0006L -> R.string.wb_incandescent
            0x8001L, 0x8002L, 0x8003L, 0x8004L, 0x0005L -> R.string.wb_fluorescent
            0x0007L -> R.string.wb_flash
            0x8012L -> R.string.wb_color_temperature
            0x8020L, 0x8021L, 0x8022L, 0x8023L -> R.string.wb_custom
            0x8030L -> R.string.wb_underwater
            else -> null
        }
        ExposureParam.FLASH -> when (value) {
            0x0002L -> R.string.flash_off
            0x0003L -> R.string.flash_fill
            0x0004L -> R.string.flash_red_eye
            0x8001L, 0x8031L, 0x8032L -> R.string.flash_slow_sync
            0x8003L -> R.string.flash_rear_sync
            0x8004L -> R.string.flash_wireless
            else -> null
        }
        else -> null
    }

    override fun label(param: ExposureParam, value: Long): String = when (param) {
        ExposureParam.MODE -> mode(value)
        ExposureParam.APERTURE -> aperture(value)
        ExposureParam.SHUTTER -> shutter(value)
        ExposureParam.ISO -> iso(value)
        ExposureParam.EV -> ExposureBias.label(value / 1000.0) // thousandths of an EV
        ExposureParam.WHITE_BALANCE -> whiteBalance(value)
        ExposureParam.FLASH -> flash(value)
    }

    fun aperture(v: Long): String =
        if (v <= 0 || v == 0xFFFEL) "f/–" else "f/" + String.format(Locale.US, "%.1f", v / 100.0).removeSuffix(".0")

    /** Sony shutter: high word numerator, low word denominator; 0 = Bulb. */
    fun shutter(v: Long): String {
        if (v == 0L) return "BULB"
        val num = (v ushr 16) and 0xFFFF
        val den = v and 0xFFFF
        if (num <= 0 || den <= 0) return "–"
        return when {
            num == 1L && den > 1 -> "1/$den"
            den == 1L -> "$num\""
            num % den == 0L -> "${num / den}\""
            else -> String.format(Locale.US, "%.1f\"", num.toDouble() / den)
        }
    }

    /** Sony ISO: 0xFFFFFF = Auto; the high byte carries flags (multi-frame NR), ignored here. */
    fun iso(v: Long): String {
        val base = v and 0xFFFFFF
        return if (base == 0xFFFFFFL || base == 0L) "ISO Auto" else "ISO $base"
    }

    /** The ILCE-7M4 sends 32 bits: flags in the high word (0x20003 = A), the PTP mode in the low one. */
    fun mode(v: Long): String = when (v and 0xFFFF) {
        0x0001L -> "M"
        0x0002L -> "P"
        0x0003L -> "A"
        0x0004L -> "S"
        0x8000L, 0x8001L -> "Auto"
        else -> "0x" + v.toString(16)
    }

    fun whiteBalance(v: Long): String = when (v) {
        0x0002L -> "Auto"
        else -> "0x" + v.toString(16)
    }

    fun flash(v: Long): String = when (v) {
        0x0001L -> "Auto"
        else -> "0x" + v.toString(16)
    }
}
