<p align="center">
  <picture>
    <source media="(prefers-reduced-motion: reduce)" srcset="docs/images/hero.webp">
    <img src="docs/images/banner.webp" alt="Hold still: four friends in front of a curtain while paper windows with hearts, stars and balloons race past them. Flash. Optibooth, the photo booth for your party" width="100%">
  </picture>
</p>

<p align="center">
  <a href="https://github.com/optibooth/optibooth/releases/latest"><img src="https://img.shields.io/github/v/release/optibooth/optibooth?label=release&color=C9A86A&labelColor=1B222C" alt="Latest release"></a>
  <a href="https://github.com/optibooth/optibooth/actions/workflows/ci.yml"><img src="https://img.shields.io/github/actions/workflow/status/optibooth/optibooth/ci.yml?branch=main&label=CI&labelColor=1B222C" alt="CI status"></a>
  <img src="https://img.shields.io/badge/Android-8.0%2B-3DDC84?labelColor=1B222C&logo=android&logoColor=white" alt="Android 8.0 or later">
  <a href="LICENSING.md"><img src="https://img.shields.io/badge/private_use-free-C9A86A?labelColor=1B222C" alt="Free for private use"></a>
</p>

<p align="center">
  <b><a href="https://github.com/optibooth/optibooth/releases/latest">Download</a></b> ·
  <a href="https://optibooth.github.io">Website</a> ·
  <a href="docs/guide.md">Set up your booth</a> ·
  <a href="docs/cameras.md">Cameras</a> ·
  <a href="docs/development.md">Development</a>
</p>

Optibooth turns an Android tablet into a photo booth for weddings, birthdays and parties. It uses the tablet's camera or a **Sony Alpha over USB**, builds collages and boomerangs, and gives every guest their picture by **QR code over the local Wi-Fi**. No cloud, no account, no ads, no internet.

https://github.com/user-attachments/assets/a36b524c-8318-4305-b255-e1ac87ceb3dc

## From smile to phone

| 1 · Pick a template | 2 · Pose | 3 · Look at the collage | 4 · Scan and keep |
| :---: | :---: | :---: | :---: |
| ![The collage with the live image in it, the other templates, four styles and nine colors](docs/images/screen-templates.webp) | ![Countdown inside the collage](docs/images/screen-immersive.webp) | ![Finished collage with the choice of another style and color](docs/images/screen-finished.webp) | ![QR codes for the Wi-Fi and the photo](docs/images/screen-qr.webp) |

## What guests take home

Photo strips, polaroids, large pictures, and motifs for the occasion: a tree and baubles, rings, hearts, balloons, a countdown. Each in four styles (magazine, analog, festive, winter forest) and nine colors, with your title on them. Guests pick the style before the photo and can still change it afterwards. These are files the app saved, only scaled down.

![Ten finished collages: polaroids with tape, stars on plum, a 3-2-1 countdown for New Year, a story, golden rings, a film strip, a large picture with three small ones, balloons, hearts, and baubles in a winter forest](docs/images/prints.webp)

<sub>The people in the pictures are AI-generated.</sub>

## Features

**📸 Capture**
- Sony Alpha over USB with live view, tap to focus, exposure control and the looks of the camera, or the built-in camera in full resolution with Ultra HDR where the device offers it
- Collages in four styles and nine colors, single photos and **boomerangs**, with photo looks and, if you like, crops centered on faces
- 47 frames, 14 to 15 for each kind of event, with your title and the date, 31 of them in ten colors; your own PNG or SVG frames work too
- Shutter on the screen, by Bluetooth remote, volume key or phone

**🎉 For guests**
- A QR code per photo or for several at once, on request with a first code that joins the Wi-Fi. On Android 13 and later the app can open its own hotspot
- **Photo wall:** a live slideshow for a TV or laptop
- **Attract mode:** an idle booth invites people over with floating photos, a magic mirror or falling prints

**🛠️ For you**
- **Event profiles** with template, frame, title and timing, to switch, export and import
- Admin PIN, kiosk mode, power saving, collage and frame editor
- **Looks after itself:** reconnects a stalled camera, repeats a failed collage photo, returns to the start when guests walk away, and warns before the storage is full
- App and guest pages in English and German

| Frames | Attract mode | Event profiles | Gallery |
| :---: | :---: | :---: | :---: |
| ![A bridal couple in a frame of paper roses, with more frames and their colors below](docs/images/screen-frames.webp) | ![A collage with balloons floats through the picture with confetti, above the line "Tap for your photo"](docs/images/screen-attract.webp) | ![Settings with the event profiles](docs/images/screen-settings-event.webp) | ![Gallery with photos and collages, grouped by day](docs/images/screen-gallery.webp) |

## Get started

1. Download the `.apk` from the [latest release](https://github.com/optibooth/optibooth/releases/latest) on your tablet and open it. Android 8.0 or later, 64-bit.
2. The first steps lead from the camera and the event to your first photo on your own phone.
3. Set a PIN, done.

The [setup guide](docs/guide.md) ([auf Deutsch](docs/guide.de.md)) covers all of it, with a checklist for the day before.

### Which cameras work?

| Camera | Live view | Photos | |
| --- | :---: | :---: | --- |
| Built-in camera | ✅ | ✅ | tested |
| Sony α7 IV | ✅ | ✅ | tested |
| Sony α6000 | – | ✅ | tested, no live view over USB |
| Other Sony Alpha, other USB cameras | ? | ? | [untested, reports welcome](docs/cameras.md) |

## How it works

```mermaid
flowchart LR
    C["📷 Sony Alpha<br/>or built-in camera"] -- USB --> T["<b>Tablet with Optibooth</b><br/>live view · collages · storage"]
    R["📱 Web remote"] -. Wi-Fi .-> T
    T -- "QR code + Wi-Fi" --> P["📱 Guests' phones"]
    T -. Wi-Fi .-> W["📺 Photo wall"]
```

The tablet is camera control, photo lab and web server in one. Phones need no app, a browser is enough.

**Privacy:** photos stay on the tablet. It answers only devices in its own network, and every guest link opens exactly one photo, or the photos you picked for that guest, through an unguessable code. Gallery, photo wall and remote are off until you switch them on. More: [security model](SECURITY.md#what-the-app-protects) · [privacy policy](docs/privacy-policy.md)

## Why Optibooth?

I vibecoded this app for Christmas because every existing photo booth option I found was either not guaranteed to be compatible with my setup, didn't fit my requirements, or was simply too expensive. Since the result turned out so well, I wanted to share it.

## Price and license

- **Private use: free**, right here on GitHub.
- **Companies and commercial use** need the Google Play version (one-time €4.99, with automatic updates). It is being tested and **not in the store yet**. Until then, please [ask](mailto:optibooth.app@gmail.com).

The source code is public so that everybody can check what the app does. It is not open source: reading is fine, reusing or passing it on is not. Details: [LICENSING.md](LICENSING.md), [PolyForm Strict 1.0.0](LICENSE).

Third-party libraries keep their own licenses (Apache 2.0: AndroidX, Kotlin, Ktor, Coil, Hilt, ZXing, Roborazzi, androidsvg; MIT: Robolectric; ML Kit: Google APIs Terms). Graphics and fonts: [ASSETS.md](app/src/main/assets/licenses/ASSETS.md).

## Take part

- 🐛 [Report a problem or suggest something](https://github.com/optibooth/optibooth/issues/new/choose)
- 📷 [Tell us whether your camera works](https://github.com/optibooth/optibooth/issues/new?template=camera_report.yml)
- 🔧 Pull requests: [CONTRIBUTING.md](CONTRIBUTING.md) · [Architecture](docs/architecture.md) · [Development](docs/development.md) · [CI and releases](docs/releasing.md)
