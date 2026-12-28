# Set up your booth

From the download to the first guest. All settings are behind the gear in the top right corner.

## 1. Install

1. Open the [latest release](https://github.com/optibooth/optibooth/releases/latest) on the tablet and download the `.apk`.
2. Open the file. Android asks once whether your browser may install apps.
3. Start Optibooth and allow what it asks for: camera, nearby devices and local network (for the download over Wi-Fi).

The app does not update itself. A newer APK installs over the old one and keeps photos and settings. Uninstalling removes the photos inside the app; the copies in *Pictures/Optibooth* stay.

## 2. Choose the camera

Nothing to do for the built-in camera. For a Sony Alpha follow [Set up a Sony Alpha](cameras.md#set-up-a-sony-alpha). Several cameras: tap the camera name in the top left corner.

## 3. Pick the event

*Settings → Event* has ready-made profiles: **Party**, **Christmas**, **New Year's Eve**, **Wedding** and **Birthday**. Enter your title ("Anna & Ben"), choose the template guests start with, and save it all as your own profile if you like. Profiles can be exported and imported, including their frames.

Own frames (PNG or SVG with transparency) go under *Settings → Frame*. The app adapts them to every format; *Adapt to formats* corrects what it got wrong.

## 4. Let guests download their photos

Phones load the photos directly from the tablet, so both have to be in the same Wi-Fi. *Settings → Sharing → Guest Wi-Fi*:

| Option | Good for |
| --- | --- |
| **App hotspot** | no Wi-Fi at the venue. The tablet opens its own network, without internet; name and password change on every start |
| **Own Wi-Fi** | a venue router, a travel router or the hotspot of the tablet. Enter name and password once |
| **Off** | everybody is in the same Wi-Fi anyway |

With one of the first two, guests get two QR codes one after the other: ① join the Wi-Fi, ② load the photo.

> [!TIP]
> Many guest networks in hotels and restaurants keep devices apart ("client isolation"), then the download cannot work. Use the app hotspot or your own router.

In its Wi-Fi the booth also answers to `http://optibooth.local:8080`.

Also under *Sharing*, all off by default:

- **Guests may view all photos:** a gallery on their phones.
- **Photo wall:** a live slideshow for a TV or laptop in the same Wi-Fi.
- **Remote shutter:** phones take the photo and, if you allow it, choose template, frame and look.

## 5. Make it guest-proof

*Settings → System*:

- **Admin PIN** protects the settings, deleting, sharing, importing and the choice of the camera.
- **Kiosk mode** keeps the app in the foreground. On a tablet used only as a booth, the full lock without Android's exit gesture needs one command from a computer:

  ```bash
  adb shell dpm set-device-owner de.optibooth/.kiosk.KioskAdminReceiver
  ```

  Android accepts this only on a device without accounts, best right after a factory reset.
- **Automatic blackout** saves power and the display in quiet hours.

## 6. Test before the party

- [ ] Take a single photo and a collage.
- [ ] Scan the QR code with a phone that has never been in this Wi-Fi.
- [ ] Leave the booth alone for a minute: the slideshow starts, a tap leads back.
- [ ] Pull the camera cable and plug it in again: the live view returns.
- [ ] Check the free storage under *Settings → System*.
- [ ] Tablet and camera have power.

## If something goes wrong

| What you see | What helps |
| --- | --- |
| Camera is not found | USB mode *PC Remote*, a data cable, camera on; then *Settings → Camera → Reconnect camera* |
| "no JPEG received" | set the camera to JPEG or RAW+JPEG |
| "Camera saves to its card only" | save destination *PC + camera* |
| "the camera found no focus" | more light or more distance; or switch off *Autofocus before shutter* |
| The phone does not open the download page | same Wi-Fi? Mobile data and VPN off? Client isolation, see above |
| "Storage full" | copy the photos elsewhere, then delete them in the app |

Still stuck? *Settings → System* has an app log and, after a crash, a report. Both can be shared. Open an [issue](https://github.com/optibooth/optibooth/issues/new/choose), but please **never attach photos of guests**.

## After the party

The photos are in *Pictures/Optibooth*, clips in *Movies/Optibooth* (Android 10 and later). Copy them to a computer over USB before you use *Delete all*, which removes these copies, too.
