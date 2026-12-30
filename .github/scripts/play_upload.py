#!/usr/bin/env python3
"""Uploads a release bundle to one or more Google Play testing tracks (Android Publisher API v3).

Usage: PLAY_ACCESS_TOKEN=... play_upload.py AAB VERSION_NAME [--track internal ...]

Everything happens in one Play "edit", which only takes effect when it is committed: a failed run
leaves nothing behind and can be repeated. Release notes come from fastlane/metadata/android/<locale>/.
"""
import argparse
import json
import os
import pathlib
import sys
import urllib.error
import urllib.parse
import urllib.request

PACKAGE = "de.optibooth"
HOST = "https://androidpublisher.googleapis.com"
APP = f"/androidpublisher/v3/applications/{PACKAGE}"
METADATA = pathlib.Path("fastlane/metadata/android")
MAX_NOTES = 500

HINTS = {
    401: "The access token was refused: check PLAY_SERVICE_ACCOUNT and that the Google Play Android Developer API is enabled.",
    403: "Play Console > Users and permissions: the service account needs 'Release apps to testing tracks' for this app. "
         "New permissions can take a while. A version code that was already used needs a new version tag.",
    404: "Google Play does not know the app for this account: check the invitation of the service account. If it is "
         "correct, upload the first bundle by hand (Play Console > Internal testing), then every later one runs here.",
}


class PlayError(Exception):
    def __init__(self, status, message):
        super().__init__(f"Google Play answered {status}: {message}")
        self.status = status
        self.message = message


def call(token, method, path, body=None, content_type="application/json", timeout=60):
    request = urllib.request.Request(HOST + path, data=body, method=method)
    request.add_header("Authorization", f"Bearer {token}")
    if body is not None:
        request.add_header("Content-Type", content_type)
    try:
        with urllib.request.urlopen(request, timeout=timeout) as response:
            return json.loads(response.read() or b"{}")
    except urllib.error.HTTPError as error:
        text = error.read().decode("utf-8", "replace")
        try:
            text = json.loads(text)["error"]["message"]
        except (ValueError, KeyError, TypeError):
            pass
        raise PlayError(error.code, text) from None


def release_notes():
    notes = []
    for file in sorted(METADATA.glob("*/changelogs/default.txt")):
        text = file.read_text(encoding="utf-8").strip()
        if len(text) > MAX_NOTES:
            sys.exit(f"::error file={file}::{len(text)} characters, Google Play allows {MAX_NOTES}.")
        if text:
            notes.append({"language": file.parent.parent.name, "text": text})
    return notes


def upload(token, bundle, name, tracks, status, notes):
    edit = call(token, "POST", f"{APP}/edits", b"{}")["id"]
    code = call(token, "POST", f"/upload{APP}/edits/{edit}/bundles?uploadType=media", bundle,
                "application/octet-stream", timeout=600)["versionCode"]
    release = {"name": name, "versionCodes": [str(code)], "status": status, "releaseNotes": notes}
    for track in tracks:
        call(token, "PUT", f"{APP}/edits/{edit}/tracks/{urllib.parse.quote(track, safe='')}",
             json.dumps({"track": track, "releases": [release]}).encode())
    call(token, "POST", f"{APP}/edits/{edit}:commit", b"")
    return code


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("aab", type=pathlib.Path)
    parser.add_argument("version_name")
    parser.add_argument("--track", nargs="+", default=["internal"])
    args = parser.parse_args()
    if "production" in args.track:
        sys.exit("::error::This script serves tests only, production is released in the Play Console.")
    where = " and ".join(f"'{track}'" for track in args.track)
    token = os.environ.get("PLAY_ACCESS_TOKEN") or sys.exit("::error::PLAY_ACCESS_TOKEN is empty.")
    bundle, notes = args.aab.read_bytes(), release_notes()

    def attempt(status):
        return upload(token, bundle, args.version_name, args.track, status, notes)

    try:
        try:
            code = attempt("completed")
            print(f"::notice::{args.version_name} ({code}) is handed over to {where}.")
        except PlayError as error:
            # Google accepts only draft releases for an app that is not set up completely yet.
            if "draft app" not in error.message.lower():
                raise
            code = attempt("draft")
            print(f"::warning::{args.version_name} ({code}) is in {where} as a draft, because the app "
                  "itself is still a draft: start the rollout once in the Play Console.")
    except PlayError as error:
        sys.exit(f"::error::{error} {HINTS.get(error.status, '')}".rstrip())


if __name__ == "__main__":
    main()
