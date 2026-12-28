# Cameras

| Camera | Live view | Photos | Status |
| --- | :---: | :---: | --- |
| Built-in front and back camera | ✅ | ✅ | tested; full resolution, Ultra HDR where the device offers it |
| Sony α7 IV (ILCE-7M4) | ✅ | ✅ | tested, all functions |
| Sony α6000 (ILCE-6000) | – | ✅ | tested; its USB port offers no live view |
| Other Sony Alpha with *PC Remote* | probably | probably | untested, the app says so |
| Other USB cameras with remote release (PTP) | – | maybe | untested |

Tried another one? A [camera report](https://github.com/optibooth/optibooth/issues/new?template=camera_report.yml) helps everybody, whether it worked or not.

## Set up a Sony Alpha

1. Connect camera and tablet with a USB cable that carries data, not only power. The tablet's port must support USB host mode (OTG).
2. On the α7 IV: *Menu → Network → USB connection → PC Remote*. Older bodies have the USB mode in another menu.
3. File format **JPEG** or **RAW+JPEG**. With RAW alone no photo reaches the booth.
4. Save destination **PC + camera**. With "camera only" the photos stay on the card.
5. Focus mode **AF-C**, focus area **Wide**, subject recognition for people on.
6. Turn the mode dial to a photo mode, not to movie.
7. Allow the USB access when Android asks.

The app checks most of this itself and names what is wrong on the camera pill in the top left corner.

For a long evening both need power: a dummy battery or USB power for the camera, a charger for the tablet. If the tablet has only one USB port, use a USB-C hub with power delivery.

## What the app controls on a Sony

- **Exposure:** aperture, shutter speed, ISO, exposure compensation, white balance and flash. Values the mode dial dictates are shown locked.
- **Looks of the camera** (Creative Looks) and its soft skin effect.
- **Focus:** tap to focus; faces are followed.
- **Health:** battery, temperature, memory card and save destination, with warnings in the app and on the web remote.
- **Clock:** follows the tablet.
- **Boomerangs** from burst photos, about 10 per second; nothing stays on the card.

What is available depends on the body and its settings.

## Add a camera

1. Connect the camera over USB and open *Settings → Camera → Live view & diagnostics* to inspect USB IDs, PTP operations, and properties.
2. **Known vendor** (e.g. Sony): add a `Model(...)` entry in `app/src/main/java/de/optibooth/camera/driver/<vendor>/<Vendor>Vendor.kt` (keep `tested = false` until verified on real hardware).
3. **New vendor**: implement `CameraVendor` and `CameraDriver` under `camera/driver/<vendor>/` and register it in `CameraDrivers.VENDORS`.
4. Open a PR with the diagnostics output if you want support added or verified.

How the drivers work: [architecture.md](architecture.md#camera-drivers). Known Sony codes with values and sources: [`SonyCodes.md`](../app/src/main/java/de/optibooth/camera/driver/sony/SonyCodes.md).
