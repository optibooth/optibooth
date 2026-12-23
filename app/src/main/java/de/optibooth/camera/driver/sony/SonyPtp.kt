package de.optibooth.camera.driver.sony

import de.optibooth.core.Log
import de.optibooth.camera.FocusArea
import de.optibooth.core.LogTags
import de.optibooth.ptp.PtpResponseException
import de.optibooth.ptp.PtpSession
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Sony's PTP extension ("SDIO") for remote control over [ptp]. Session thread only. */
class SonyPtp(private val ptp: PtpSession) {
    companion object {
        private const val TAG = LogTags.APP

        const val OP_SDIO_CONNECT = 0x9201
        const val OP_SDIO_GET_EXT_DEVICE_INFO = 0x9202
        const val OP_SDIO_SET_EXT_PROP = 0x9205
        const val OP_SDIO_CONTROL_DEVICE = 0x9207
        const val OP_SDIO_GET_ALL_EXT_PROPS = 0x9209

        // Control codes (buttons)
        const val CTRL_AF_S1 = 0xD2C1
        const val CTRL_SHUTTER_S2 = 0xD2C2
        const val CTRL_AF_ON = 0xD2C4
        const val CTRL_REMOTE_TOUCH = 0xD2E4
        const val CTRL_REMOTE_TOUCH_CANCEL = 0xD2E5
        const val CTRL_UP = 1
        const val CTRL_DOWN = 2

        // Properties
        const val PROP_FOCUS_MODE = 0x500A
        const val FOCUS_MODE_AF_C = 0x8004L
        const val PROP_FOCUS_FOUND = 0xD213
        const val PROP_SUBJECT_RECOGNITION = 0xD157 // 1 = off, 2 = on
        const val PROP_RECOGNITION_TARGET = 0xD158 // ILCE-7M4: 1 = human, 3 = animal, 4 = bird
        const val PROP_FACE_FRAME_DISPLAY = 0xD1B8 // 1 = off, 2 = on
        const val PROP_PHOTOS_IN_RAM = 0xD215 // high bit set: a photo is ready
        const val PROP_LIVE_VIEW_STATUS = 0xD221
        const val PROP_REMOTE_TOUCH_CANCEL_ENABLED = 0xD285
        const val PROP_PC_SAVE_IMAGE_SIZE = 0xD268 // Sony ver 300 (ILCE-7M4): UINT8 (1=Original, 2=2M)
        const val PROP_PC_SAVE_IMAGE_SIZE_LEGACY = 0xD220 // Older Sony models: UINT16
        const val PC_SAVE_ORIGINAL = 1
        const val PC_SAVE_2M = 2

        /** ILCE-7M4 generation. Older bodies answer the same request with version 200. */
        const val PROTOCOL_300 = 300
        private const val PHOTO_READY = 0x8000L
        private const val INIT_TIMEOUT_MS = 25_000
        private const val LEGACY_HOLD_MS = 3_000L
        private const val FOCUS_RELEASE_MS = 800L
        private const val WAIT_STEP_MS = 10L

        /** Values of [PROP_FOCUS_FOUND]: single and continuous AF. */
        private val FOCUS_LOCKED = setOf(2, 6)

        /** People in front of the booth: focus on faces and eyes, and report them with the live view. */
        private val FACE_SETTINGS = listOf(PROP_SUBJECT_RECOGNITION to 2L, PROP_RECOGNITION_TARGET to 1L, PROP_FACE_FRAME_DISPLAY to 2L)

        // Special object handles
        const val HANDLE_PHOTO_IN_RAM = 0xFFFFC001.toInt()
        const val HANDLE_LIVE_VIEW = 0xFFFFC002.toInt()

        internal fun findExtProperty(data: ByteArray, code: Int): ByteArray? {
            val lo = (code and 0xFF).toByte()
            val hi = ((code ushr 8) and 0xFF).toByte()
            for (i in 8 until data.size - 16) {
                if (data[i] == lo && data[i + 1] == hi && data[i + 3] == 0.toByte() && data[i + 2] in 1..6) {
                    return data.copyOfRange(i, minOf(i + 32, data.size))
                }
            }
            return null
        }

        internal fun parseProtocolVersion(data: ByteArray?): Int? = data?.takeIf { it.size >= 6 }
            ?.let { ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN).short.toInt() and 0xFFFF }

        internal fun parseSonyExtInfo(data: ByteArray?): IntArray {
            if (data == null || data.size < 6) return intArrayOf()
            val buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
            val ver = buf.short.toInt() and 0xFFFF
            val count = buf.int.coerceAtLeast(0)
            Log.i(TAG, "PTP_SONY_EXT_INFO ver=$ver count=$count bytes=${data.size}")
            val available = (data.size - 6) / 2
            return IntArray(minOf(count, available)) { buf.short.toInt() and 0xFFFF }
        }
    }

    /** Set by [handshake]. */
    var protocolVersion = PROTOCOL_300
        private set
    private var propertyCodes: Set<Int> = emptySet()

    val isLegacy: Boolean get() = protocolVersion < PROTOCOL_300

    /** Properties and buttons of the last [readAllExtProps]. */
    private var known: Set<Int> = emptySet()

    /** Buttons held down by us: always let go again, whatever the body lists by then. */
    private val pressed = HashSet<Int>()

    /** Bodies without live view over USB (ILCE-6000) stall both pipes when asked for a frame. */
    val offersLiveView: Boolean get() = !isLegacy || PROP_LIVE_VIEW_STATUS in propertyCodes

    /** Older bodies must not be sent what they do not list; protocol 300 is used as tested. */
    private fun accepts(code: Int) = !isLegacy || code in known

    fun handshake() {
        val r1 = ptp.transceive(OP_SDIO_CONNECT, intArrayOf(1, 0, 0))
        if (!r1.isOk) throw PtpResponseException("SDIOConnect(1)", r1.code)

        val r2 = ptp.transceive(OP_SDIO_CONNECT, intArrayOf(2, 0, 0))
        if (!r2.isOk) throw PtpResponseException("SDIOConnect(2)", r2.code)

        val extInfo = awaitExtInfo()
        protocolVersion = parseProtocolVersion(extInfo) ?: PROTOCOL_300
        propertyCodes = parseSonyExtInfo(extInfo).toHashSet()

        val r3 = ptp.transceive(OP_SDIO_CONNECT, intArrayOf(3, 0, 0))
        if (!r3.isOk) throw PtpResponseException("SDIOConnect(3)", r3.code)
        if (isLegacy) {
            readAllExtProps()
            // If the app died during a shot, the body still holds both buttons and ignores the next press.
            controlDevice(CTRL_SHUTTER_S2, CTRL_UP)
            controlDevice(CTRL_AF_S1, CTRL_UP)
        }
    }

    /**
     * Older bodies answer with an empty list or after more than 10 s (ILCE-6000) while they switch
     * to remote control. Giving up earlier restarts the switch, and the body never gets ready.
     */
    private fun awaitExtInfo(): ByteArray? {
        val deadline = System.currentTimeMillis() + INIT_TIMEOUT_MS
        while (true) {
            val r = ptp.transceive(OP_SDIO_GET_EXT_DEVICE_INFO, intArrayOf(PROTOCOL_300), timeoutMs = INIT_TIMEOUT_MS)
            if (!r.isOk) throw PtpResponseException("SDIOGetExtDeviceInfo", r.code)
            if (parseProtocolVersion(r.data) != null || System.currentTimeMillis() > deadline) return r.data
            Thread.sleep(50)
        }
    }

    /** Presses or releases a button; a button an older body does not have is skipped. */
    fun controlDevice(controlCode: Int, value: Int): Int {
        if (value == CTRL_UP) {
            if (!pressed.remove(controlCode) && !accepts(controlCode)) return PtpSession.RC_OPERATION_NOT_SUPPORTED
        } else {
            if (!accepts(controlCode)) return PtpSession.RC_OPERATION_NOT_SUPPORTED
            pressed += controlCode
        }
        val data = ByteBuffer.allocate(2).order(ByteOrder.LITTLE_ENDIAN)
            .putShort(value.toShort())
            .array()
        val resp = ptp.transceive(OP_SDIO_CONTROL_DEVICE, intArrayOf(controlCode), dataOut = data)
        return resp.code
    }

    fun setExtPropertyUInt8(propCode: Int, value: Int): Int {
        val data = byteArrayOf((value and 0xFF).toByte())
        val resp = ptp.transceive(OP_SDIO_SET_EXT_PROP, intArrayOf(propCode), dataOut = data)
        Log.i(TAG, "SET_EXT_PROP_U8 code=0x${propCode.toString(16)} val=$value rc=0x${resp.code.toString(16)}")
        return resp.code
    }

    fun setExtPropertyUInt16(propCode: Int, value: Int): Int {
        val data = ByteBuffer.allocate(2).order(ByteOrder.LITTLE_ENDIAN)
            .putShort(value.toShort())
            .array()
        val resp = ptp.transceive(OP_SDIO_SET_EXT_PROP, intArrayOf(propCode), dataOut = data)
        Log.i(TAG, "SET_EXT_PROP code=0x${propCode.toString(16)} val=$value rc=0x${resp.code.toString(16)}")
        return resp.code
    }

    /** All Sony extended device properties (0x9209), decoded; null if the body refuses. */
    fun readAllExtProps(): Map<Int, SonyDeviceProp>? {
        val resp = ptp.transceive(OP_SDIO_GET_ALL_EXT_PROPS, intArrayOf(0), timeoutMs = 3000)
        val data = resp.data
        if (!resp.isOk || data == null) return null
        return runCatching { SonyDeviceProps.parse(data, twoEnumLists = !isLegacy) }.getOrNull()
            ?.also { if (it.isNotEmpty()) known = it.keys } // an empty answer says nothing about the body
    }

    /**
     * Whether the body holds a photo for download. Older bodies stall when asked for a photo that
     * is not there yet, so they are asked for the counter first.
     */
    fun mayHavePhoto(): Boolean {
        if (!isLegacy) return true
        val counter = readAllExtProps()?.get(PROP_PHOTOS_IN_RAM)?.current ?: return false
        return counter and PHOTO_READY != 0L
    }

    /** SDIOSetExtDevicePropValue with the property's own data width. Returns the PTP response code. */
    fun setExtProperty(propCode: Int, dataType: Int, value: Long): Int {
        val payload = SonyDeviceProps.encodeValue(dataType, value) ?: return -1
        val resp = ptp.transceive(OP_SDIO_SET_EXT_PROP, intArrayOf(propCode), dataOut = payload)
        Log.i(TAG, "SET_EXT_PROP code=0x${propCode.toString(16)} type=0x${dataType.toString(16)} val=$value rc=0x${resp.code.toString(16)}")
        return resp.code
    }

    fun setPcSaveImageSize(original: Boolean): Boolean {
        if (!accepts(PROP_PC_SAVE_IMAGE_SIZE) && !accepts(PROP_PC_SAVE_IMAGE_SIZE_LEGACY)) return false
        val v = if (original) PC_SAVE_ORIGINAL else PC_SAVE_2M
        if (setExtPropertyUInt8(PROP_PC_SAVE_IMAGE_SIZE, v) == PtpSession.RC_OK) {
            return true
        }
        return setExtPropertyUInt16(PROP_PC_SAVE_IMAGE_SIZE_LEGACY, v) == PtpSession.RC_OK
    }

    fun setRemoteTouchFocus(xNorm: Float, yNorm: Float): Boolean {
        if (!accepts(CTRL_REMOTE_TOUCH)) return false
        val x = (xNorm.coerceIn(0f, 1f) * 639f).toInt()
        val y = (yNorm.coerceIn(0f, 1f) * 479f).toInt()
        val packed = ((x and 0xFFFF) shl 16) or (y and 0xFFFF)
        val data = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(packed).array()
        val respTouch = ptp.transceive(OP_SDIO_CONTROL_DEVICE, intArrayOf(CTRL_REMOTE_TOUCH), dataOut = data)
        Log.i(TAG, "REMOTE_TOUCH_AF_D2E4 x=$x y=$y rc=0x${respTouch.code.toString(16)}")
        return respTouch.code == PtpSession.RC_OK
    }

    /** Ends the touch focus, which the body otherwise holds on the last touched point, even across app restarts (ILCE-7M4). */
    fun cancelRemoteTouch() {
        // Only bodies that hold a touch focus right now offer to cancel it.
        if (readAllExtProps()?.get(PROP_REMOTE_TOUCH_CANCEL_ENABLED)?.current != 1L) return
        try {
            controlDevice(CTRL_REMOTE_TOUCH_CANCEL, CTRL_DOWN)
        } finally {
            val rc = controlDevice(CTRL_REMOTE_TOUCH_CANCEL, CTRL_UP)
            Log.i(TAG, "REMOTE_TOUCH_CANCEL rc=0x${rc.toString(16)}")
        }
    }

    fun buildPtpDiagnostics(): String {
        val sb = StringBuilder()
        val resp = ptp.transceive(OP_SDIO_GET_ALL_EXT_PROPS, intArrayOf(0), timeoutMs = 2500)
        val data = resp.data
        sb.appendLine("0x9209 rc=0x${resp.code.toString(16)} bytes=${data?.size ?: 0}")
        if (data != null) {
            findExtProperty(data, 0x500A)?.let { s ->
                val cur = ((s[9].toInt() and 0xFF) shl 8) or (s[8].toInt() and 0xFF)
                sb.appendLine("FocusMode (0x500A): 0x${cur.toString(16)}")
            }
            findExtProperty(data, 0xD22C)?.let { s ->
                val cur = ((s[9].toInt() and 0xFF) shl 8) or (s[8].toInt() and 0xFF)
                val num1 = ((s[12].toInt() and 0xFF) shl 8) or (s[11].toInt() and 0xFF)
                val enabled = (0 until minOf(num1, 8)).map { idx ->
                    val off = 13 + idx * 2
                    if (off + 1 < s.size) {
                        val v = ((s[off + 1].toInt() and 0xFF) shl 8) or (s[off].toInt() and 0xFF)
                        "0x${v.toString(16)}"
                    } else "?"
                }
                sb.appendLine("FocusArea (0xD22C): cur=0x${cur.toString(16)} enabled=$enabled")
            }
            findExtProperty(data, 0xD213)?.let { s ->
                val cur = s[7].toInt() and 0xFF
                sb.appendLine("FocusFound (0xD213): $cur (2/6=Locked)")
            }
            findExtProperty(data, 0xD268)?.let { s ->
                val cur = s[7].toInt() and 0xFF
                sb.appendLine("PCSaveSize (0xD268): $cur (1=Orig, 2=2M)")
            } ?: findExtProperty(data, 0xD220)?.let { s ->
                val cur = ((s[9].toInt() and 0xFF) shl 8) or (s[8].toInt() and 0xFF)
                sb.appendLine("PCSaveSize (0xD220): $cur (1=Orig, 2=2M)")
            }
        }
        return sb.toString().trim()
    }

    fun readFocusFound(): Int {
        val resp = ptp.transceive(OP_SDIO_GET_ALL_EXT_PROPS, intArrayOf(0), timeoutMs = 1500)
        val data = resp.data ?: return 0
        val prop = findExtProperty(data, PROP_FOCUS_FOUND) ?: return 0
        return prop[7].toInt() and 0xFF
    }

    /** Keeps the viewfinder running while the body focuses, see [de.optibooth.camera.driver.CameraDriver.onWaiting]. */
    var whileWaiting: () -> Unit = {}

    private fun waitForFocusLock(timeoutMs: Long = 1500L): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val state = readFocusFound()
            if (state in FOCUS_LOCKED) {
                Log.i(TAG, "AF_LOCKED focusFound=$state")
                return true
            }
            whileWaiting()
            Thread.sleep(WAIT_STEP_MS)
        }
        val last = readFocusFound()
        Log.w(TAG, "AF_LOCK_TIMEOUT focusFound=$last")
        return false
    }

    /** The shutter button is half-pressed by [holdFocus]. */
    val holdsFocus: Boolean get() = CTRL_AF_S1 in pressed

    /** Half-presses the shutter button until released: in continuous AF the body then follows the subject. */
    fun holdFocus(hold: Boolean) {
        if (hold == holdsFocus) return
        controlDevice(CTRL_AF_S1, if (hold) CTRL_DOWN else CTRL_UP)
        if (!hold) awaitFocusReleased()
    }

    /**
     * The body reports the old lock for a moment after the release. Taken for a new one, the shutter
     * would be pressed before the body has focused, and it refuses the photo.
     */
    private fun awaitFocusReleased() {
        val deadline = System.currentTimeMillis() + FOCUS_RELEASE_MS
        while (readFocusFound() in FOCUS_LOCKED && System.currentTimeMillis() < deadline) {
            whileWaiting()
            Thread.sleep(WAIT_STEP_MS)
        }
    }

    fun triggerAfOnly(timeoutMs: Long = 1500L): Boolean {
        var rcAfDown = -1
        var rcAflDown = -1
        var rcAflUp = -1
        var rcAfUp = -1
        var locked = false
        try {
            rcAfDown = controlDevice(CTRL_AF_S1, CTRL_DOWN)
            rcAflDown = controlDevice(CTRL_AF_ON, CTRL_DOWN)
            locked = waitForFocusLock(timeoutMs)
        } finally {
            rcAflUp = runCatching { controlDevice(CTRL_AF_ON, CTRL_UP) }.getOrDefault(-1)
            rcAfUp = runCatching { controlDevice(CTRL_AF_S1, CTRL_UP) }.getOrDefault(-1)
        }
        Log.i(
            TAG,
            "AF_ONLY locked=$locked s1=0x${rcAfDown.toString(16)}/0x${rcAfUp.toString(16)} " +
                "afl=0x${rcAflDown.toString(16)}/0x${rcAflUp.toString(16)}"
        )
        return locked
    }

    fun triggerShutterOnly(shutterHoldMs: Long = 120): Boolean {
        var rcShDown = -1
        var rcShUp = -1
        try {
            rcShDown = controlDevice(CTRL_SHUTTER_S2, CTRL_DOWN)
            holdShutter(shutterHoldMs)
        } finally {
            rcShUp = runCatching { controlDevice(CTRL_SHUTTER_S2, CTRL_UP) }.getOrDefault(-1)
        }
        Log.i(TAG, "SHUTTER_ONLY rcShDown=0x${rcShDown.toString(16)} rcShUp=0x${rcShUp.toString(16)}")
        return rcShDown == PtpSession.RC_OK && rcShUp == PtpSession.RC_OK
    }

    /**
     * Older bodies release only once the focus is found, and not at all if the button is let go
     * before that: hold it until the photo is there.
     */
    private fun holdShutter(holdMs: Long) {
        if (!isLegacy) {
            Thread.sleep(holdMs)
            return
        }
        val deadline = System.currentTimeMillis() + LEGACY_HOLD_MS
        while (!mayHavePhoto() && System.currentTimeMillis() < deadline) Thread.sleep(40)
    }

    data class ShutterResult(val fired: Boolean, val afLocked: Boolean?)

    /**
     * Half-press AF, then full press. With [fireWithoutLock] the shutter is released even if AF
     * did not lock in time: a slightly soft photo beats a lost one (and a lost collage) at an event.
     * Whether the body actually fires without lock depends on its "AF-S priority" setting.
     */
    fun triggerAfAndShutter(
        afTimeoutMs: Long = 1500L,
        shutterHoldMs: Long = 120,
        fireWithoutLock: Boolean = true,
        /** Called with the button still half-pressed: the body shows its focus only until then. */
        onAfResult: ((locked: Boolean) -> Unit)? = null,
        onShutterDown: (() -> Unit)? = null
    ): ShutterResult {
        var rcAfDown = -1
        var rcShDown = -1
        var rcShUp = -1
        var rcAfUp = -1
        var locked = false
        var shutterPressed = false
        try {
            rcAfDown = if (holdsFocus) PtpSession.RC_OK else controlDevice(CTRL_AF_S1, CTRL_DOWN)
            controlDevice(CTRL_AF_ON, CTRL_DOWN)
            locked = waitForFocusLock(afTimeoutMs)
            onAfResult?.invoke(locked)
            if (!locked && !fireWithoutLock) {
                return ShutterResult(fired = false, afLocked = false)
            }
            onShutterDown?.invoke()
            shutterPressed = true
            rcShDown = controlDevice(CTRL_SHUTTER_S2, CTRL_DOWN)
            holdShutter(shutterHoldMs)
        } finally {
            if (shutterPressed) {
                rcShUp = runCatching { controlDevice(CTRL_SHUTTER_S2, CTRL_UP) }.getOrDefault(-1)
            }
            runCatching { controlDevice(CTRL_AF_ON, CTRL_UP) }
            rcAfUp = runCatching { controlDevice(CTRL_AF_S1, CTRL_UP) }.getOrDefault(-1)
        }
        Log.i(
            TAG,
            "PTP_TRIGGER locked=$locked rcAfDown=0x${rcAfDown.toString(16)} rcShDown=0x${rcShDown.toString(16)} " +
                "rcShUp=0x${rcShUp.toString(16)} rcAfUp=0x${rcAfUp.toString(16)}"
        )
        return ShutterResult(fired = rcShDown == PtpSession.RC_OK && rcShUp == PtpSession.RC_OK, afLocked = locked)
    }

    @Volatile
    private var lvHeaderLogged = false

    /** Response code of the last live-view request, for the log when the stream dries up. */
    @Volatile
    var lastLiveViewRc = PtpSession.RC_OK
        private set

    private val faceTracker = SonyFaceTracker()

    /** Faces in the last [getLiveViewJpeg]. */
    var faces: List<FocusArea> = emptyList()
        private set

    /**
     * Lets the body find and follow faces by itself, whatever it was set to before: left on
     * "animal" it ignores people, and without the frame display it reports faces only once focused.
     */
    fun followFaces() {
        if (isLegacy) return
        controlDevice(CTRL_AF_S1, CTRL_UP) // still held if the app died while following a face
        val props = readAllExtProps() ?: return
        for ((code, value) in FACE_SETTINGS) {
            val prop = props[code] ?: continue
            if (prop.current != value && prop.writable && value in prop.values) setExtProperty(code, prop.dataType, value)
        }
    }

    /** Areas the body has in focus right now; costs one live-view frame. Empty if it does not tell. */
    fun readFocusAreas(): List<FocusArea> {
        if (isLegacy) return emptyList()
        val frames = SonyFocusFrames.parse(readLiveViewObject() ?: return emptyList())
        val areas = faceTracker.update(frames.faces).filter { it.sharp }.ifEmpty { listOfNotNull(FocusArea.around(frames.fields)) }
        Log.i(TAG, "AF_AREAS n=${areas.size} first=${areas.firstOrNull()}")
        return areas
    }

    private fun readLiveViewObject(): ByteArray? {
        val infoResp = ptp.transceive(PtpSession.OP_GET_OBJECT_INFO, intArrayOf(HANDLE_LIVE_VIEW))
        lastLiveViewRc = infoResp.code
        if (!infoResp.isOk) {
            return null
        }
        val objResp = ptp.transceive(PtpSession.OP_GET_OBJECT, intArrayOf(HANDLE_LIVE_VIEW))
        lastLiveViewRc = objResp.code
        return objResp.data?.takeIf { objResp.isOk && it.size >= 16 }
    }

    fun getLiveViewJpeg(): ByteArray? {
        val raw = readLiveViewObject() ?: return null
        if (!isLegacy) {
            val now = faceTracker.update(SonyFocusFrames.parse(raw).faces)
            if (now.map { it.sharp } != faces.map { it.sharp }) Log.i(TAG, "FACES n=${now.size} sharp=${now.count { it.sharp }} held=$holdsFocus")
            faces = now
        }
        val hdr = ByteBuffer.wrap(raw, 0, 8).order(ByteOrder.LITTLE_ENDIAN)
        val jpegOffset = hdr.int
        val jpegSize = hdr.int
        if (!lvHeaderLogged) {
            lvHeaderLogged = true
            val hex = raw.take(24).joinToString(" ") { "%02x".format(it) }
            Log.i(TAG, "PTP_LV_HDR rawSize=${raw.size} off=$jpegOffset sz=$jpegSize hex=[$hex]")
        }
        // Long math: a corrupt header (e.g. size near Int.MAX_VALUE) must not overflow into a "valid" range.
        if (jpegOffset >= 8 && jpegSize > 4 && jpegOffset.toLong() + jpegSize.toLong() <= raw.size &&
            raw[jpegOffset] == 0xFF.toByte() && raw[jpegOffset + 1] == 0xD8.toByte()
        ) {
            return raw.copyOfRange(jpegOffset, jpegOffset + jpegSize)
        }
        var soi = -1
        for (i in 0 until raw.size - 1) {
            if (raw[i] == 0xFF.toByte() && raw[i + 1] == 0xD8.toByte()) {
                soi = i
                break
            }
        }
        if (soi < 0) return null
        // Scan backwards from end for EOI (FF D9)
        var eoi = -1
        for (i in raw.size - 2 downTo soi + 2) {
            if (raw[i] == 0xFF.toByte() && raw[i + 1] == 0xD9.toByte()) {
                eoi = i + 2
                break
            }
        }
        return if (eoi > soi) raw.copyOfRange(soi, eoi) else raw.copyOfRange(soi, raw.size)
    }
}
