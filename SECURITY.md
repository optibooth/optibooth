# Security

## Report a vulnerability

Please do not open a public issue. Use [Report a vulnerability](https://github.com/optibooth/optibooth/security/advisories/new) (only the maintainers see it) or write to optibooth.app@gmail.com.

Helpful: the version (*Settings → System → About*), the steps, and what an attacker gains. Please leave out photos of guests and working links.

Fixes go into the latest version only; there are no updates for older ones.

## What the app protects

Photos stay on the tablet. Guests load them from a web server inside the app. What the share server enforces:

- **Same subnet only**: a request is served only if the peer is inside the subnet of the interface it arrived on (hotspot, Wi-Fi, USB tethering); cellular and VPN interfaces are never served, forwarding headers are ignored.
- **Capability links**: every guest link is an unguessable HMAC token for exactly one photo, or for the photos picked together in the gallery of the booth; gallery, wall and remote have their own tokens. Links survive an app restart (key in the no-backup storage) until the operator revokes all of them; switching the guest gallery off (or the remote away from “everyone”) revokes its links for good. Guest gallery, photo wall and web remote are off by default.
- **Operator access**: frame management and operator gallery each have their own token, which stays in the address bar so the page can be passed on to a computer; no cookies. The frames link opens no photos and can be renewed.
- **Open access**: one switch turns the tokens off for all enabled pages (off by default, for trusted networks; event profiles never change it). Subnet check and feature switches still apply, and requests triggered by foreign websites are refused.
- **Browser hardening**: no inline script (CSP `script-src 'self'`), no framing, no referrers; uploaded SVG frames are sanitized and previewed sandboxed.
- **Limits**: remote trigger cooldown per device, capped guest gallery, limited live-wall connections per device.

Photos live in the public folder `Documents/Optibooth` (Android 11 and later; can be switched off), which other apps with file access can read and change: names in recipes are checked before they become paths. Deleting a photo in the app also deletes its thumbnails, sources and public copy; the single shots of a collage stay in the public folder and in the gallery of the booth until they are deleted there; the guest gallery on phones no longer lists them. Crash reports contain stack traces and versions only and are shared manually.

## Known limits

- The pages use plain HTTP: a tablet in a local network has no certificate browsers trust. Whoever can read the traffic of the Wi-Fi can read photos and links, so use an encrypted Wi-Fi (WPA2 or WPA3), not an open one.
- A link works for everybody who has it and is in the same network, until the operator revokes all links.
- Without an admin PIN everybody at the tablet can open the settings and delete or share photos.
