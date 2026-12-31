# Architecture

```mermaid
flowchart TB
    UI["<b>ui/</b><br/>Compose screens"] --> VM["<b>OptiboothViewModel</b><br/>orchestrator, one controller per slice of the state"]
    VM --> CAM["<b>CameraController</b>"]
    VM --> LIB["<b>PhotoLibrary</b>"]
    VM --> COL["<b>CollageService</b>"]
    CAM --> USB["<b>ptp/ usb/ camera/driver/</b><br/>USB cameras (PTP)"]
    CAM --> CX["<b>camera/</b><br/>built-in cameras (CameraX)"]
    COL --> R["<b>render/</b><br/>collages, frames, looks"]
    LIB --> ST["<b>storage/ io/</b><br/>photos, thumbnails, atomic writes"]
    COL --> ST
    SH["<b>share/</b><br/>web server in the local network (Ktor)"] --> ST
```

## In detail

```
MainActivity ─ OptiboothScreen (Compose)                        ui/
      │
OptiboothViewModel ── orchestrator; each controller owns a slice of OptiboothUiState
  ├─ CaptureSessionController   countdown → shots / boomerang → review
  ├─ GalleryController          gallery + per-photo QR
  ├─ CollageEditorController    collage editor
  ├─ FrameEditorController      adaptive frame corrections
  ├─ EventProfileController     profiles, export/import
  ├─ PhotoPlaceController       photos moving between app and public folder, restore after a reinstall
  └─ GuestWifiController        manual network / app hotspot → WIFI: QR
      │
CameraController · PhotoLibrary · CollageService   (one CameraRepository behind all three)
  ├─ camera/ ptp/ usb/   UsbCameraProvider (PTP over USB) · driver/ (camera plugins) · OnboardCameraProvider (CameraX) · BoomerangEncoder
  ├─ render/             OverlayRenderer / CollageRenderer / GpuEffectsRenderer; render/frame/ frames of the app (data) and adaptive uploads
  ├─ collage/            editor models, clean sources + recipes
  └─ storage/ io/        PhotoStorage (photos, sources, recipes in Documents/Optibooth or in the app, thumbnails – deleted together; move and restore), AtomicFiles
share/   LocalPhotoServer (Ktor CIO): /share /photos /photo /thumb /gallery /wall /remote /frames
```

## Rules

- Layering (no package cycles, Compose only in `ui/`) is enforced by `PackageDependencyTest`.
- Persisted enum names are API: never rename entries of `CaptureMode`, `PhotoLook`, … (pinned by tests).
- Collage templates, collage styles, event profiles and camera models are data, not code paths: a new one is an entry in `render/CollageTemplates`, `render/CollageStyles`, `settings/EventProfiles` or `camera/driver/<vendor>/`.

## Camera drivers

`camera/driver/`: `CameraDrivers` looks a USB camera up by model → vendor → standard PTP. A vendor plugin is a `CameraVendor` (USB ids, model profiles as plain data) plus a `CameraDriver` (its protocol). A new model of a known vendor is one `Model(...)` entry, and only if it deviates from the vendor defaults. What differs between Sony generations is data in `SonyProfile`; the protocol version a body reports selects it, and the driver is made of building blocks the profile picks and parametrizes. *Settings → Camera → Live view & diagnostics* lists everything needed to write a profile for an unknown body. Known Sony codes with values and sources: `driver/sony/SonyCodes.tsv`.

Step by step: [cameras.md](cameras.md#add-a-camera).
