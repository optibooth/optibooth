package de.optibooth.camera.driver.sony

import de.optibooth.camera.FocusProblem
import de.optibooth.core.Log
import de.optibooth.core.LogTags
import de.optibooth.ptp.PtpSession

/**
 * Keeps the body on the settings that let it focus on the faces in front of the booth. They can
 * change at any time on the body itself, so [check] is called again and again.
 */
internal class SonyFocusSetup(private val sony: SonyPtp) {
    private companion object {
        const val TAG = LogTags.APP
    }

    /** Value a setting had when the app tried to change it: a body that keeps it is not asked again and again. */
    private val tried = HashMap<Int, Long>()
    private var pointCancelTried = false
    private var problems: Set<FocusProblem> = emptySet()

    /** In any other focus mode a held button would keep the distance of the first moment. */
    var isContinuous = false
        private set

    /** @param pointWanted the focus point on the body is ours and in use. @return what is still wrong */
    fun check(pointWanted: Boolean): Set<FocusProblem> {
        val settings = sony.profile.focusSettings.ifEmpty { return emptySet() }
        var props = sony.readAllExtProps()?.takeIf { it.isNotEmpty() } ?: return problems
        if (sony.holdsFocus && settings.any { it.property.isToBeSet(props) }) {
            sony.holdFocus(false) // half-pressed, the body locks its settings
            props = sony.readAllExtProps()?.takeIf { it.isNotEmpty() } ?: return problems
        }
        val found = settings.mapNotNullTo(LinkedHashSet()) { setting -> setting.problem.takeIf { !correct(setting.property, props) } }
        if (props[SonyPtp.PROP_FOCUS_MODE]?.current == SonyPtp.FOCUS_MODE_MANUAL) {
            found -= FocusProblem.NOT_CONTINUOUS
            found += FocusProblem.MANUAL_FOCUS
        }
        isContinuous = props.containsKey(SonyPtp.PROP_FOCUS_MODE) && found.none { it == FocusProblem.MANUAL_FOCUS || it == FocusProblem.NOT_CONTINUOUS }
        if (!pointWanted && !releasePoint(props)) found += FocusProblem.FOCUS_POINT
        if (found != problems) Log.w(TAG, "FOCUS_SETUP problems=$found")
        problems = found
        return found
    }

    private fun SonyProfile.PropertyValue.isToBeSet(props: Map<Int, SonyDeviceProp>): Boolean {
        val prop = props[code] ?: return false
        return prop.current != value && tried[code] != prop.current && !prop.isManualFocus && value in prop.values
    }

    private val SonyDeviceProp.isManualFocus get() = code == SonyPtp.PROP_FOCUS_MODE && current == SonyPtp.FOCUS_MODE_MANUAL

    /** @return false if the body stays on another value; a setting it does not have is fine. */
    private fun correct(setting: SonyProfile.PropertyValue, props: Map<Int, SonyDeviceProp>): Boolean {
        val prop = props[setting.code] ?: return true
        if (prop.current == setting.value) {
            tried -= setting.code
            return true
        }
        if (!setting.isToBeSet(props) || !prop.writable) return false
        tried[setting.code] = prop.current
        return sony.setExtProperty(setting.code, prop.dataType, setting.value) == PtpSession.RC_OK
    }

    /**
     * A point outranks every face. Half-pressed, the body does not tell that it holds one, so this
     * only finds it after a release.
     */
    private fun releasePoint(props: Map<Int, SonyDeviceProp>): Boolean {
        if (sony.holdsFocus) return FocusProblem.FOCUS_POINT !in problems
        if (props[SonyPtp.PROP_REMOTE_TOUCH_CANCEL_ENABLED]?.current != 1L) {
            pointCancelTried = false
            return true
        }
        if (pointCancelTried) return false
        pointCancelTried = true
        sony.cancelRemoteTouch()
        return true
    }
}
