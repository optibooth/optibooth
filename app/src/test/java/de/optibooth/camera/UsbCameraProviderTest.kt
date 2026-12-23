package de.optibooth.camera

import de.optibooth.usb.UsbConnectException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UsbCameraProviderTest {

    @Test
    fun permissionDenialNeverSchedulesAutomaticRetry() {
        // Regression: a denial used to trigger a reconnect every second, re-opening the system
        // dialog in a loop that locked the kiosk.
        val err = UsbConnectException.PermissionDenied("/dev/bus/usb/001/002")
        assertNull(UsbCameraProvider.retryDelayFor(err))
        val state = UsbCameraProvider.stateForConnectFailure(err)
        assertTrue(state is CameraState.Error)
        assertEquals(CameraErrorReason.USB_PERMISSION_DENIED, (state as CameraState.Error).reason)
    }

    @Test
    fun missingCameraIsPolledSlowlyAndShownAsDisconnected() {
        val err = UsbConnectException.NotFound()
        assertEquals(CameraState.Disconnected, UsbCameraProvider.stateForConnectFailure(err))
        assertTrue(UsbCameraProvider.retryDelayFor(err)!! >= 5_000L)
    }

    @Test
    fun massStorageModeIsReportedAsWrongUsbMode() {
        val state = UsbCameraProvider.stateForConnectFailure(UsbConnectException.NoPtpInterface("ILCE-7M4"))
        assertEquals(CameraErrorReason.USB_WRONG_MODE, (state as CameraState.Error).reason)
    }
}
