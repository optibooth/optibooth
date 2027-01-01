#!/usr/bin/env python3
"""Brings the store listing on Google Play in line with fastlane/metadata/android/.

Usage: PLAY_ACCESS_TOKEN=... play_listing.py      sends what differs
       play_listing.py --check                    only checks the files, needs no token

Per locale: title.txt, short_description.txt, full_description.txt, video.txt (YouTube link), images/icon.png,
images/featureGraphic.png and the folders images/{phone,sevenInch,tenInch}Screenshots (shown in the
order of the file names). The files win over changes made in the Play Console. Without a file or
folder, that part of the listing stays as it is. Like in play_upload.py everything is one "edit":
a failed run changes nothing.
"""
import argparse
import hashlib
import json
import os
import struct
import sys

from play_upload import APP, METADATA, PlayError, call

TEXTS = {"title": 30, "shortDescription": 80, "fullDescription": 4000, "video": 200}  # characters Google Play allows
FILES = {"title": "title.txt", "shortDescription": "short_description.txt", "fullDescription": "full_description.txt",
         "video": "video.txt"}
VIDEO = "https://www.youtube.com/watch?v="
SINGLE = {"icon": (512, 512, 1024 * 1024), "featureGraphic": (1024, 500, 15 * 1024 * 1024)}  # width, height, bytes
SCREENSHOTS = ("phoneScreenshots", "sevenInchScreenshots", "tenInchScreenshots")
MIN_SCREENSHOTS, MAX_SCREENSHOTS = 2, 8
MAX_BYTES = 8 * 1024 * 1024
TYPES = {b"\x89PNG": "image/png", b"\xff\xd8\xff": "image/jpeg"}

HINTS = {
    401: "The access token was refused: check PLAY_SERVICE_ACCOUNT.",
    403: "Play Console > Users and permissions: the service account needs 'Manage store presence' for this app. "
         "New permissions can take a while; then re-run this job.",
}


def content_type(data):
    return next((mime for magic, mime in TYPES.items() if data.startswith(magic)), None)


def read_locale(folder, problems):
    texts, images = {}, {}
    for field, name in FILES.items():
        file = folder / name
        if not file.is_file():
            continue
        text = file.read_text(encoding="utf-8").strip()
        if not 0 < len(text) <= TEXTS[field]:
            problems.append((file, f"{len(text)} characters, Google Play wants 1 to {TEXTS[field]}."))
        if field == "video" and not text.startswith(VIDEO):
            problems.append((file, f"Google Play wants a link that starts with {VIDEO}"))
        texts[field] = text
    for kind in (*SINGLE, *SCREENSHOTS):
        files = sorted((folder / "images").glob(f"{kind}.*" if kind in SINGLE else f"{kind}/*"))
        if not files:
            continue
        if kind in SINGLE and len(files) > 1:
            problems.append((files[1], f"more than one {kind}."))
        if kind in SCREENSHOTS and not MIN_SCREENSHOTS <= len(files) <= MAX_SCREENSHOTS:
            problems.append((files[0], f"{len(files)} {kind}, Google Play wants {MIN_SCREENSHOTS} to {MAX_SCREENSHOTS}."))
        images[kind] = [file.read_bytes() for file in files]
        for file, data in zip(files, images[kind]):
            width, height, limit = SINGLE.get(kind, (None, None, MAX_BYTES))
            if not content_type(data) or len(data) > limit:
                problems.append((file, f"Google Play wants PNG or JPEG of at most {limit // 1024 // 1024} MB."))
            elif width and data.startswith(b"\x89PNG") and struct.unpack(">II", data[16:24]) != (width, height):
                problems.append((file, f"Google Play wants {width} x {height} pixels."))
    return texts, images


def read_files():
    problems = []
    wanted = {folder.name: read_locale(folder, problems) for folder in sorted(METADATA.iterdir()) if folder.is_dir()}
    if not wanted:
        sys.exit(f"::error::No locales in {METADATA}: run this from the root of the repository.")
    for file, problem in problems:
        print(f"::error file={file}::{problem}")
    if problems:
        sys.exit(1)
    return wanted


def sync(token, wanted):
    """Returns what was changed; commits only if there is something."""
    edit = f"{APP}/edits/" + call(token, "POST", f"{APP}/edits", b"{}")["id"]
    online = {entry["language"]: entry for entry in call(token, "GET", f"{edit}/listings").get("listings", [])}
    changes = []
    for locale, (texts, images) in wanted.items():
        current = online.get(locale, {})
        fields = [field for field, text in texts.items() if current.get(field, "").strip() != text]
        if fields:
            # What has no file here is sent back as it was.
            call(token, "PUT", f"{edit}/listings/{locale}",
                 json.dumps({**current, "language": locale, **texts}).encode())
            changes.append(f"{locale}: {', '.join(fields)}")
        for kind, pictures in images.items():
            path = f"{edit}/listings/{locale}/{kind}"
            there = [image.get("sha256", "").lower() for image in call(token, "GET", path).get("images", [])]
            if there == [hashlib.sha256(data).hexdigest() for data in pictures]:
                continue
            call(token, "DELETE", path)
            for data in pictures:
                call(token, "POST", f"/upload{path}?uploadType=media", data, content_type(data), timeout=120)
            changes.append(f"{locale}: {len(pictures)} x {kind}")
    if changes:
        try:
            call(token, "POST", f"{edit}:commit", b"")
        except PlayError as error:
            # After a rejection Google wants a human to send the changes for review.
            if "changesNotSentForReview" not in error.message:
                raise
            call(token, "POST", f"{edit}:commit?changesNotSentForReview=true", b"")
            print("::warning::Google waits for you: Play Console > Publishing overview > send the changes for review.")
    else:
        call(token, "DELETE", edit)
    return changes


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--check", action="store_true", help="only check the files")
    args = parser.parse_args()
    wanted = read_files()
    if args.check:
        print(f"Fine: {', '.join(wanted)}")
        return
    token = os.environ.get("PLAY_ACCESS_TOKEN") or sys.exit("::error::PLAY_ACCESS_TOKEN is empty.")
    try:
        changes = sync(token, wanted)
    except PlayError as error:
        sys.exit(f"::error::{error} {HINTS.get(error.status, '')}".rstrip())
    for change in changes:
        print(change)
    print("::notice::Store listing: " + (f"{len(changes)} changes sent to Google Play." if changes else "nothing to change."))


if __name__ == "__main__":
    main()
