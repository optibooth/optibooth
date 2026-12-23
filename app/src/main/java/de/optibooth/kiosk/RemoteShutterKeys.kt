package de.optibooth.kiosk

import android.view.KeyEvent

/**
 * Keys sent by Bluetooth selfie remotes (mostly VOLUME_UP / ENTER), presenters and the camera
 * key. Mapped to the shutter only while the live view is the active screen.
 */
object RemoteShutterKeys {
    private val KEYS = setOf(
        KeyEvent.KEYCODE_CAMERA,
        KeyEvent.KEYCODE_VOLUME_UP,
        KeyEvent.KEYCODE_VOLUME_DOWN,
        KeyEvent.KEYCODE_ENTER,
        KeyEvent.KEYCODE_NUMPAD_ENTER,
        KeyEvent.KEYCODE_SPACE,
        KeyEvent.KEYCODE_DPAD_CENTER,
        KeyEvent.KEYCODE_HEADSETHOOK,
        KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
        KeyEvent.KEYCODE_PAGE_DOWN
    )

    fun isShutterKey(keyCode: Int): Boolean = keyCode in KEYS
}
