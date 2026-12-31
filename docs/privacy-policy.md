# Privacy policy – Optibooth (Android app)

Last updated: 29 December 2026 · [Deutsche Fassung](privacy-policy.de.md)

<!-- Keep privacy-policy.md and privacy-policy.de.md in sync. Hosted at the URL in the repository variable PRIVACY_POLICY_URL. -->

## 1. App provider

Optibooth
Email: optibooth.app@gmail.com

The provider makes the app available. The provider runs no servers for the app and receives no photos, clips, settings or other data from it, unless you write to them (section 6).

## 2. Principle: processing on the device only

Optibooth is a photo booth app for events. It works without a cloud, without a user account, without ads and without analytics or tracking services. All photos, clips and settings stay on the tablet the app runs on, unless someone shares them (sections 4 and 6).

Whoever runs the app at an event (the **operator**, e.g. a host or organizer) decides which pictures are taken, how long they are stored and with whom they are shared. The operator is therefore the controller of the guests' photos within the meaning of the GDPR. Guests contact the operator with questions about their pictures.

## 3. Data stored on the device

| Data | Purpose | Retention |
| --- | --- | --- |
| Photos, collages, boomerang clips, the single shots they are made of, and how each was made (template, frame, title) | core function of the photo booth; in the public folder also use outside the app, e.g. in the gallery app | Android 11 and later: in the public folder `Documents/Optibooth` (on by default; the settings can keep them in the app only) until deleted in the app or with another app, **also after uninstalling**; single shots of a collage remain there when only the collage is deleted, and go when they or all photos are deleted in the app. In the app only: until deleted or the app is uninstalled |
| Android 10 and photos of older app versions: copy of the photos and clips, and of the single shots of each collage, in the public folders `Pictures/Optibooth` and `Movies/Optibooth` (on by default, can be switched off in the settings) | pictures can be used outside the app, e.g. in the gallery app | until deleted in the app or in the gallery; from Android 11 on the app removes its copies once the photos are in `Documents/Optibooth`; single shots of a collage remain when only the collage is deleted in the app, and go when all photos are deleted in the app or in the gallery; **remains after uninstalling** |
| Settings, event profiles, own frames | configuration of the photo booth | until changed or the app is uninstalled |
| Admin PIN (salted hash only) | protects the settings | until changed or the app is uninstalled |
| Crash log (error message, app and Android version) | troubleshooting by the operator | until the operator dismisses it; shared only if the operator actively sends it via "Share report" |
| App log (what the app, camera and local network did; file names of photos, no pictures, no texts entered by guests) | troubleshooting by the operator | overwritten continuously (at most about 2 MB) or until the operator clears it; shared only if the operator actively sends it via "Share log" |

The app excludes all data from Android cloud backups and device transfers. Uninstalling the app deletes all data except the files in public folders. After reinstalling, the app can access them only if the operator picks the folder. Other apps with access to photos or files can read them, and a gallery or backup app may upload them to its own cloud, depending on the settings of the device.

## 4. Sharing on the local network

If sharing via QR code is switched on, the app provides photos on the local network (Wi-Fi) through a built-in web server:

- Guests download their photo directly from the tablet using a QR code with a random link that cannot be guessed. The operator can revoke all links at any time.
- The operator can switch this link protection off for trusted networks; then every device on the local network can open the enabled pages.
- Optional (switched on by the operator): guest gallery, photo wall for a screen, remote shutter via smartphone, upload of own frames.
- The server only answers devices on the same local network; nothing is transmitted over the internet.
- Optionally the app opens its own local Wi-Fi (hotspot without internet access) for guests.

Guests download the pictures themselves; the provider receives none of this data.

## 5. Face detection for cropping (Google ML Kit)

If the operator switches it on (off by default), the app detects where faces are in a picture to crop pictures in collages around them. It uses the face detection of Google ML Kit for this. Detection runs entirely on the device. Faces are **not** identified or recognized, and no facial features are stored or transmitted.

If the device is connected to the internet, ML Kit sends technical diagnostics and usage data to Google: device information (manufacturer, model, Android version), app information (package name, version), an installation identifier that according to Google is not intended to identify people or devices, performance metrics, configuration and error codes. This does not include pictures. The transmission is encrypted (HTTPS); according to Google, this data is not passed on to third parties. The legal basis is the legitimate interest in stable operation (Art. 6(1)(f) GDPR). Details: <https://developers.google.com/ml-kit/android-data-disclosure>

## 6. Sharing with other apps

Only after an explicit tap on a share button does the app hand a photo to another app through Android's share function. In the same way the operator can share the crash log, the app log and the camera diagnostics (technical data of the connected camera such as model, firmware and supported functions; no serial number, no pictures). Processing in the target app is subject to that app's privacy policy.

"Send feedback" opens your mail app with a message to the provider. App version, device model, Android version and the name of the connected camera are filled in; after a crash, "Send report" adds the crash log. You can change or delete all of it. Only when you send the mail does the provider receive it together with your mail address, uses it to answer and to improve the app, and deletes it once that is done (Art. 6(1)(f) GDPR).

## 7. Permissions

| Permission | Used for |
| --- | --- |
| Camera | taking pictures with the tablet's camera |
| USB | controlling a connected system camera |
| Internet, local network, network/Wi-Fi state | built-in web server for the QR download on the local network |
| Nearby Wi-Fi devices (Android 13 and later) | only for the app's optional guest Wi-Fi; Android requires this permission for it. The app does not ask for your location. |
| Device administrator (optional) | kiosk mode, which locks the photo booth to the app; only after explicit setup by the operator |

## 8. Children

The app is aimed at event operators, not at children. If children are photographed at an event, the operator is responsible for obtaining the consent of their legal guardians.

## 9. Your rights

Under the GDPR you have the right of access, rectification, erasure, restriction of processing, data portability and objection, as well as the right to lodge a complaint with a data protection supervisory authority. As the provider receives no data from the app, requests about photos go to the respective operator of the photo booth; questions about the app go to the contact address in section 1.

## 10. Changes

This policy is updated when the app changes. The version published at the address linked on Google Play applies.
