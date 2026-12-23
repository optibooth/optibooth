package de.optibooth.kiosk

import android.app.admin.DeviceAdminReceiver

/**
 * Device-admin component for dedicated booth tablets. Only active after explicit provisioning
 * (`adb shell dpm set-device-owner de.optibooth/.kiosk.KioskAdminReceiver`); then the
 * kiosk mode is a full lock task instead of user-cancellable screen pinning.
 */
class KioskAdminReceiver : DeviceAdminReceiver()
