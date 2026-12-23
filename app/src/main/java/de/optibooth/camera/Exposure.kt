package de.optibooth.camera

import androidx.annotation.StringRes
import kotlin.math.abs
import kotlin.math.roundToInt

/** Exposure parameters a provider may expose. Declaration order = UI order. */
enum class ExposureParam {
    MODE,
    APERTURE,
    SHUTTER,
    ISO,
    EV,
    WHITE_BALANCE,
    FLASH
}

/** Turns the native value codes of one camera protocol into labels. Implementations are immutable. */
interface ExposureLabels {
    /** Name of a symbolic value (scene mode, white balance, flash); null = [label] is language-neutral. */
    @StringRes
    fun nameRes(param: ExposureParam, value: Long): Int? = null

    /** Language-neutral text of a value; symbolic values are named by [nameRes]. */
    fun label(param: ExposureParam, value: Long): String
}

/** One controllable exposure parameter. Values are provider-native codes, readable through [labels]. */
data class ExposureControl(
    val param: ExposureParam,
    val current: Long,
    val options: List<Long>,
    /** False when the body dictates the value (mode dial, auto mode) – show, but don't offer changes. */
    val writable: Boolean,
    val labels: ExposureLabels
) {
    fun label(value: Long = current): String = labels.label(param, value)

    @StringRes
    fun nameRes(value: Long = current): Int? = labels.nameRes(param, value)
}

data class ExposureState(val controls: List<ExposureControl>) {
    operator fun get(param: ExposureParam): ExposureControl? = controls.firstOrNull { it.param == param }

    /** Short status line for the live view ("f/2.8 • 1/125 • ISO 800"). */
    fun summary(): String = listOf(ExposureParam.APERTURE, ExposureParam.SHUTTER, ExposureParam.ISO)
        .mapNotNull { get(it)?.label() }
        .joinToString(" • ")
}

/** Exposure bias in EV, shared by all protocols; pure so it can be unit-tested. */
object ExposureBias {
    /**
     * CameraX EV indices offered to the operator: on the familiar 1/3 EV grid even when the device
     * steps finer (e.g. 1/6 EV), plus [current] if it sits between grid points.
     */
    fun indexOptions(lower: Int, upper: Int, step: Float, current: Int): List<Long> {
        val stride = if (step > 0f && step < 1f / 3f) maxOf(1, Math.round((1f / 3f) / step)) else 1
        return (lower..upper).filter { it % stride == 0 || it == current }.map { it.toLong() }
    }

    fun label(ev: Double): String {
        if (abs(ev) < 0.05) return "±0 EV"
        val sign = if (ev > 0) "+" else "−"
        val a = abs(ev)
        val whole = a.toInt()
        val thirds = ((a - whole) * 3).roundToInt()
        val text = when {
            thirds == 0 -> "$whole"
            thirds == 3 -> "${whole + 1}"
            whole == 0 -> "$thirds/3"
            else -> "$whole $thirds/3"
        }
        return "$sign$text EV"
    }
}

/** CameraX: the exposure bias is an index in [step] EV units. */
data class EvIndexLabels(val step: Float) : ExposureLabels {
    override fun label(param: ExposureParam, value: Long): String = ExposureBias.label(value * step.toDouble())
}
