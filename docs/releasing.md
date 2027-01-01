# CI and releases

For maintainers. Building and testing on your own machine: [development.md](development.md).

- **CI** (`.github/workflows/ci.yml`): unit + screenshot tests, lint and a debug APK on every pull request and push to `main` (~10 min per run, superseded runs are cancelled, docs-only changes skip the build; `main` accepts a pull request only once it is green).
- **Releases** (`.github/workflows/release.yml`): pushing a tag `vX.Y.Z` builds a signed AAB (Google Play) and APK (sideloading) (`versionName` X.Y.Z, `versionCode` X·10000 + Y·100 + Z) and attaches them with SHA-256 checksums to a **draft** GitHub release with generated notes. A maintainer reviews and publishes the draft. The AAB is uploaded to the internal testing track on Google Play at the same time, with the release notes from `fastlane/metadata/android/<locale>/changelogs/default.txt`; with the repository variable `PLAY_CLOSED_TRACK` (the name of the closed test, `alpha` for the one Google creates) also to the closed test, where Google reviews it first. Production is promoted by hand in the Play Console. Needs the repository variable `PRIVACY_POLICY_URL` (shown in the app).
- **Store listing** (same workflow, after the upload): texts, icon, feature graphic, screenshots and the video (`video.txt` with a YouTube link) on Google Play follow `fastlane/metadata/android/<locale>/`; only what differs is sent. The files win: a text changed in the Play Console is overwritten with the next version, so change it here. Google reviews listing changes. Check the files before tagging: `python3 .github/scripts/play_listing.py --check`. Price, categories, content rating and data safety stay in the Play Console.
- **Main builds** (same workflow): every push to `main` (changes to docs, store texts and graphics only are skipped, ~8 min) builds a signed APK and publishes it directly as pre-release `main-<version>`, e.g. `main-1.2.0-31-gfbf7f07` (31 commits after `v1.2.0`). They keep the `versionCode` of the last tag, so they install over it and over each other. Only the three newest are kept, older ones are deleted with their tags. Versioned releases still come from tags only.
- **Website**: <https://optibooth.github.io> lives in its own repository, [optibooth.github.io](https://github.com/optibooth/optibooth.github.io). Its pictures are smaller copies of `store/github/src/`.

## Publish a version

```bash
git tag vX.Y.Z && git push origin vX.Y.Z
```

Note: an APK signed with the release key cannot be installed over a debug build – uninstall first (this deletes the photos on the device).

## One-time signing setup

To create a keystore from scratch (keep it and its passwords safe – losing it means users must uninstall to update):

```bash
keytool -genkeypair -v -keystore optibooth-release.jks -alias optibooth \
  -keyalg RSA -keysize 4096 -validity 10000
base64 -w0 optibooth-release.jks > keystore.b64
```

Add these repository secrets (*Settings → Secrets and variables → Actions*):

| Secret | Value |
| --- | --- |
| `SIGNING_KEYSTORE_BASE64` | contents of `keystore.b64` |
| `SIGNING_STORE_PASSWORD` | keystore password |
| `SIGNING_KEY_ALIAS` | alias used with `keytool` (`optibooth` above) |
| `SIGNING_KEY_PASSWORD` | key password; for a keystore created as above (PKCS12) the same as the keystore password |

## One-time Google Play setup

The workflow signs in with GitHub's own identity (Workload Identity Federation), so no Google key is stored anywhere. The app must already exist in the Play Console. In the [Google Cloud Shell](https://shell.cloud.google.com):

```bash
PROJECT_ID=optibooth-play-$RANDOM   # must be unique worldwide
gcloud projects create "$PROJECT_ID" && gcloud config set project "$PROJECT_ID"
gcloud services enable androidpublisher.googleapis.com iamcredentials.googleapis.com sts.googleapis.com
gcloud iam service-accounts create play-upload
gcloud iam workload-identity-pools create github --location=global
# Only the environment `google-play` of this repository, only version tags (IDs: `gh api repos/OWNER/REPO`)
gcloud iam workload-identity-pools providers create-oidc optibooth \
  --location=global --workload-identity-pool=github \
  --issuer-uri=https://token.actions.githubusercontent.com \
  --attribute-mapping="google.subject=assertion.sub,attribute.repository_id=assertion.repository_id" \
  --attribute-condition="assertion.repository_id=='1509155548' && assertion.repository_owner_id=='372510385' && assertion.environment=='google-play' && assertion.ref.startsWith('refs/tags/v')"
POOL=projects/$(gcloud projects describe "$PROJECT_ID" --format='value(projectNumber)')/locations/global/workloadIdentityPools/github
ACCOUNT=play-upload@$PROJECT_ID.iam.gserviceaccount.com
gcloud iam service-accounts add-iam-policy-binding "$ACCOUNT" --role=roles/iam.workloadIdentityUser \
  --member="principalSet://iam.googleapis.com/$POOL/attribute.repository_id/1509155548"
echo "PLAY_WORKLOAD_IDENTITY_PROVIDER=$POOL/providers/optibooth"
echo "PLAY_SERVICE_ACCOUNT=$ACCOUNT"
```

1. Save the two printed values as repository **variables** (*Settings → Secrets and variables → Actions → Variables*).
2. Play Console → *Users and permissions* → invite the service account's address, for this app only, with *Release apps to testing tracks* and *Manage store presence* (store listing). It does not need production access.
3. GitHub → *Settings → Environments* → `google-play`: allow deployments from tags `v*` only.
