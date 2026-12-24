# Sony PTP codes

`SonyCodes.tsv` lists every Sony code found so far (properties, buttons, operations, events) for later features. It is not part of the APK. The driver constants must be in it (`SonyCodesTest`).

Columns: `code`, `kind`, `name`, `type`, `access`, `values`, `source_ids`, `confidence`, `note`. Numbers are decimal as sent by the camera; Sony's SDK numbers many of them differently.

- `high`: two independent origins agree, or seen on hardware. `medium`: one good origin. `low`: conflicting or a guess. If the note says "Value meanings unknown", the confidence covers the name only.
- `7M4: X of …` in a note is what our ILCE-7M4 (firmware 6.01) sent: the current value and all values it knows. `isEnabled`: 0 = does not apply right now (the value means nothing), 1 = can be changed, 2 = display only.
- Protocol 300 bodies send two value lists, first what is selectable right now, then everything they know (seen on ILCE-7M4 and ILCE-6700).
- The full list of a connected camera: *Settings → Camera → Live view & diagnostics*.

Facts only (codes, names, types, value meanings), collected 2026-12-24; no code or documentation text was copied. No row was read from an official Sony code table.

## How independence was judged

Every source falls into one origin group. `high` needs two groups that agree (or a value confirmed on hardware), so two projects of the same group count once.

- **P**: Sony's "Camera Control PTP 2/3 Reference" (Camera Remote Command), read by third parties and restated as code
- **S**: Sony's Camera Remote SDK (header and internal table), restated by a third party
- **A**: decompiled Sony Creators' App for Android
- **G**: libgphoto2
- **H**: answers of real cameras; good for type, access and offered values, not for meanings

P, S and A all originate at Sony but reached us on separate paths. No row was read from an official Sony code table directly.

## Source ids

| id | URL | licence | version | independent of libgphoto2 |
| --- | --- | --- | --- | --- |
| shingkai | https://github.com/shingkai/sony-camera-ptp | MIT or Apache-2.0 | 8686155, 2026-12-01 | yes (P). Names generated from Sony's PTP 2 and PTP 3 references 2.02.00, per its DEVELOPING.md. Protocol 300 part never ran on a camera |
| alphawire | https://github.com/watsonmw/alphawire | MIT | 8035061, 2026-12-22 | yes (P). Comments cite the Camera Control PTP Reference; other names than libgphoto2. Main source for value meanings on the wire |
| darkgrade | https://github.com/darkgrade/darkgrade | Apache-2.0 | 12d5bc1, 2026-12-22 | partly (P). Cites the PTP 3 reference, but takes exposure modes and some sequences from libgphoto2 |
| sohtamei | https://github.com/sohtamei/CrCmd.qrcode2 | Apache-2.0 | fc26395, 2025-08-23 | unknown. No provenance given; names look like Sony's. Contains errors (FE lock called AF lock) |
| mikefsq | https://github.com/mikefsq/ptp | MIT | 0fe3c68, 2026-09-05 | yes (S). Wire code to SDK property name plus SDK enums. **SDK enum numbers often differ from the wire** |
| sarnau | https://github.com/sarnau/sony-camera-protocol | no licence file | a7574af, 2026-08-09 | yes (A), plus own tests on ILCE-7RM5. Warns that decompiled event names are partly wrong |
| rock3r | https://github.com/rock3r/CameraSync | Apache-2.0 | c258147, 2026-10-16 | yes (A). Same app as sarnau, so not a second origin; descriptions untested, press/release swapped |
| gphoto2 | https://github.com/gphoto/libgphoto2 (camlibs/ptp2/ptp.h, config.c) | LGPL-2.1+ | 7119a5004f, 2026-12-21 | no, it is libgphoto2 (G) |
| Fireflaker | https://github.com/Fireflaker/Sony-Camera-Image-Edge-REPLACEMENT | none | 27a2d86, 2026-04-10 | no. States libgphoto2 and sequoia-ptpy as basis; adds an ILCE-6400 dump |
| dougforpres | https://github.com/dougforpres/SonyCamera | GPL-3.0 | a0eb4df, 2023-11-24 | probably yes. Own names, question marks and observations, no libgphoto2 names; origin not stated |
| rocc | https://github.com/simonmitchell/rocc | MIT | b8b2920, 2021-05-19 | unknown (some libgphoto2-like names). Used for 0xD278 only |
| MarecekW | https://github.com/MarecekW/simple-camera-remote | MIT | 8bc4c50, 2026-11-07 | mixed. Value names mostly from libgphoto2, each marked; the hardware results on ILCE-6700 are independent |
| MiniDiT-A7V | https://github.com/751K/MiniDiT (docs/camctl-a7v-property-map.md) | MIT | 47608a0, 2026-11-24 | mixed. Names from mikefsq and libgphoto2; values compared with the menus of an ILCE-7M5 are independent |
| tether-studio | https://github.com/moheshmohan/tether-studio (docs/PROTOCOL.md) | MIT | 485107c, 2026-11-24 | mixed. Uses libgphoto2, but observations on a ZV-E10 are its own |
| sonyhelp | https://helpguide.sony.net/ilc/2110/v1/en/contents/TP1000659438.html | Sony, all rights reserved | ILCE-7M4 Help Guide, read 2026-12-24 | yes, official. Menu behaviour only, no codes |
| dump | own ILCE-7M4, firmware 6.01, protocol 300 (local file, not published) | own data | 2026-12-24 | yes (H). Type, access, offered values |
| own-driver | SonyPtp.kt in this app | own | working copy | yes (H). Values confirmed on our ILCE-7M4 |
| a6700-dump | MarecekW repository, Tests/CameraFixtures/Resources/a6700-all-properties.bin | MIT | firmware 2.00, 2026-11-01 | yes (H). Raw 0x9209 answer, 351 records, decoded without rest |
| a7m3-dump | shingkai repository, tests/fixtures/ilce7m3 | MIT or Apache-2.0 | firmware not stated | yes (H). Protocol 200, includes control descriptors |
| rx100m4-dump | shingkai repository, tests/fixtures/rx100m4 | MIT or Apache-2.0 | firmware 1.30 | yes (H). Protocol 200 |
| gp-7m4-dump | libgphoto2 camlibs/ptp2/cameras/sony-a7m4.txt | LGPL-2.1+ | ILCE-7M4 1.00 | data yes (H), labels no. Its read/write flags are not reliable and 0xD218 is shown unsigned |
| gp-6000-dump | libgphoto2 camlibs/ptp2/cameras/sony-ilce6000.txt | LGPL-2.1+ | ILCE-6000 | data yes (H), labels no. Protocol 200 |

## Checked, not independent, not cited

- Wireshark `epan/dissectors/packet-usb-ptp.h` (GPL-2.0+): same names as libgphoto2.
- sequoia-ptpy, INDIGO, alpha-fairy: names follow libgphoto2.
- soundmaster1803/SAB: cites Sony's PTP 2 reference, but its type table contradicts every dump.
- openbooth, tethr, ptpwebcam, TimelapsePlus, alpha-gps: nothing beyond the sources above.
