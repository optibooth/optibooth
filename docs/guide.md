# Set up your booth

From the installation to the first guest · [Deutsche Fassung](guide.de.md)

All settings are behind the gear in the top right corner. The app runs on tablets and phones; for guests the larger screen is nicer.

## 1. Install

From Google Play the app installs and updates itself. With the APK for private use:

1. Open the [latest release](https://github.com/optibooth/optibooth/releases/latest) on the tablet and download the `.apk`.
2. Open the file. Android asks once whether your browser may install apps.

This version does not update itself. A newer APK installs over the old one and keeps photos and settings.

Uninstalling keeps the photos in *Documents/Optibooth* (Android 11 and later). After reinstalling, *Settings → System → Restore photos* brings them back: choose that folder. Android 10 keeps copies in *Pictures/Optibooth*; Android 8 and 9 lose the photos.

## 2. First start

Four short steps on the live picture: start the camera, pick the event, take the first photo, load it onto your phone. That way you see what your guests will see. You can skip them and change everything later; *Settings → System → Help & feedback → First steps* opens them again.

Android 17 and later also ask about devices nearby. That is the way phones reach the tablet for the download: allow it. If you skip the steps, the question comes with the first QR code.

## 3. Choose the camera

Nothing to do for the built-in camera. For a Sony Alpha follow [Set up a Sony Alpha](cameras.md#set-up-a-sony-alpha). Several cameras: tap the camera name in the top left corner.

## 4. Pick the event

*Settings → Event* has ready-made profiles: **Party**, **Christmas**, **New Year's Eve**, **Wedding** and **Birthday**. Enter your title ("Our summer party"), choose the template guests start with, and save it all as your own profile if you like. Profiles can be exported and imported, including their frames.

*Settings → Frame* shows the frames that suit the event; they print your title and the date. *One frame* puts the same frame on every photo, *Random* a different one each time, from the frames you mark. Frames with a paper of their own can wear nine other colors.

Guests choose the frame and its color where they choose the template, for a boomerang also its length (1 to 3 seconds). Collages start without frames; picking one there puts it on every photo of the collage, except in motifs like hearts and stars.

Own frames (PNG or SVG with transparency) go there as well. Leave the place for the photo transparent. If the frame closes around it, the photo is fitted into that opening; the live image shows the same crop. On photos of a very different format its corners stay as they are and the sides become shorter or longer. Anything else, like motifs in the corners, lies on the photo and is adapted to every format; *Adapt to formats* corrects what the app got wrong.

*Settings → Event → Attract mode* decides what an idle booth shows: **Floating photos**, the **Magic mirror** (the live picture in changing looks and frames) and **Print rain**. Mark several and they take turns; the mood is *Calm* or *Party*. As long as nobody has taken a photo, the mirror plays alone if it is marked; it needs a camera with a live view.

## 5. Let guests download their photos

Phones load the photos directly from the tablet, so both have to be in the same Wi-Fi. *Settings → Sharing → Guest Wi-Fi*:

| Option | Good for |
| --- | --- |
| **App hotspot** (Android 13 and later) | no Wi-Fi at the venue. The tablet opens its own network, without internet; name and password change on every start |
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

## 6. Make it guest-proof

*Settings → System*:

- **Admin PIN** protects the settings, deleting, sharing, importing and the choice of the camera.
- **Kiosk mode** keeps the app in the foreground. On a tablet used only as a booth, the full lock without Android's exit gesture needs one command from a computer:

  ```bash
  adb shell dpm set-device-owner de.optibooth/.kiosk.KioskAdminReceiver
  ```

  Android accepts this only on a device without accounts, best right after a factory reset. **It cannot be undone in the app:** to use the tablet for something else later, you have to reset it to factory settings. For trying out, the switch *Kiosk mode* alone is enough.
- **Automatic blackout** saves power and the display in quiet hours.

## 7. Test before the party

- [ ] Take a single photo and a collage.
- [ ] Scan the QR code with a phone that has never been in this Wi-Fi.
- [ ] Leave the booth alone for a minute: the show starts, a tap on the shutter takes a photo, one next to it leads back.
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
| "Another app is using the camera" | close video calls and other camera apps |
| The phone does not open the download page | same Wi-Fi? Mobile data and VPN off? Client isolation, see above |
| "Storage full" | copy the photos elsewhere, then delete them in the app |

Still stuck? *Settings → System → Help & feedback* writes a mail to us, with app version, device and camera filled in. The app log and, after a crash, a report are in the same tab and can be shared. Or open an [issue](https://github.com/optibooth/optibooth/issues/new/choose), but please **never attach photos of guests**.

## After the party

Photos and clips are in *Documents/Optibooth*, the unedited single shots in *Singles* inside it. Android 10: *Pictures/Optibooth* and *Movies/Optibooth*. On Android 8 and 9 they stay in the app only: share them from there. Copy them to a computer over USB before you use *Delete all*, which removes them there, too.

Deleting a photo with a file manager or the gallery app deletes it in the booth as well. If you delete only a collage in the app, its single shots stay in *Singles* and under *Gallery → Originals*.

To tidy up, hold a photo in the gallery or tap *Select*: mark single photos, a whole day or all, then delete, share or make a collage of up to four. *QR code* gives a guest all marked photos with one scan. When you delete collages, you can let their single shots go as well.
