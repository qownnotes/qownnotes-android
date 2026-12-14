# QOwnNotes Mobile

QOwnNotes Mobile is an Android-first, offline-capable Markdown notes application. It preserves key
QOwnNotes behavior while synchronizing through the Nextcloud Notes API. Notes can also be kept in a
local folder on the device, for example one shared with QOwnNotes desktop through Syncthing.

QOwnNotes Mobile is free software licensed under the
[GNU General Public License version 3 only](LICENSE). See the [privacy policy](PRIVACY.md) for how
local, Nextcloud, and remote-image data are handled.

## Installation

[![Get it on F-Droid](https://f-droid.org/badge/get-it-on.png)](https://f-droid.org/en/packages/org.qownnotes.mobile/) [![Get it on Obtainium](https://raw.githubusercontent.com/ImranR98/Obtainium/main/assets/graphics/badge_obtainium.png)](https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/%7B%22id%22%3A%22org.qownnotes.mobile%22%2C%22url%22%3A%22https%3A%2F%2Fgithub.com%2Fqownnotes%2Fqownnotes-android%22%2C%22author%22%3A%22qownnotes%22%2C%22name%22%3A%22QOwnNotes%22%7D)

## Features

- Import one or more accounts from the Nextcloud Files Android app through Single Sign-On.
- Choose a Nextcloud account's note folder by browsing your files. Other folders that already
  hold notes, such as a localized Nextcloud Notes folder next to the QOwnNotes desktop `Notes`
  folder, are suggested, and nothing is switched or moved without your choice.
- Use a folder on the device as an account without Nextcloud. Its Markdown files and subfolders
  are notes and categories, laid out like a QOwnNotes desktop note folder.
- Read, search, create, rename, edit, and delete notes while keeping Room as the offline source of
  truth.
- Synchronize with Nextcloud Notes API 1.2 or newer using incremental pulls, ETags, conflict-safe
  updates, and durable pending changes.
- Long-press notes to select several and move them to the Nextcloud trash bin together.
- Move or copy individual or selected notes to existing or new subfolders when **Use subfolders**
  is enabled, including duplicating notes in the same folder.
- Browse and restore server note versions and remotely trashed notes when the Nextcloud
  QOwnNotesAPI app is installed.
- Favorite notes with a star and keep them above other notes, including while offline.
- Browse nested Nextcloud categories as a folder tree with note counts and an optional
  subfolder view, with per-account selections and folder-scoped search that work offline.
- Browse and search QOwnNotes-style bookmarks from an account-specific Markdown note, with
  `Bookmarks.md` used by default and optional tag filtering. Edit or delete bookmarks directly,
  including while offline. Share a web page to **QOwnNotes** and choose **Save as bookmark** to add it
  with its page title fetched automatically.
- Create a note from text shared by another Android application.
- Share a file from another app to create a note or append it to an existing note. Shared files
  up to 32 MiB are saved locally before synchronization.
- Record audio notes from the note-list menu or home-screen note-list widget, with offline saving
  and background upload of M4A attachments. Recording requires microphone permission and stops
  when the recording screen is left; each recording is limited to 10 MiB. Recordings can be played
  back before saving, and audio links in notes play in the app or another app of your choice.
- Render CommonMark and GitHub Flavored Markdown, QOwnNotes task states, wiki links, note embeds,
  legacy `note://` links, tables, fenced code, and safe remote images.
- Edit highlighted Markdown source with formatting actions, undo and redo, cursor preservation, and
  local draft persistence.
- Insert web links from a clipboard-prefilled dialog with automatic page titles and editable labels.
- Find text inside an open note, select and copy rendered text, and adjust the note text size.
- Tap an image in a note to view it full screen with pinch and double-tap zoom, panning, and
  swipe-to-close, copy it to the clipboard, or annotate it with pen, highlighter, arrows,
  rectangles, and text, then add the annotated copy to the note or replace the original with it.
- Reorder checkbox blocks by dragging their handles, or long-press a block to delete it together
  with nested items and continuation text after confirmation.
- Detect read-only and QOwnNotes-encrypted notes and fail closed for unsafe HTML, links, images, and
  filesystem access.
- Use light and dark themes on Android 9 and newer.

The production application is named **QOwnNotes** and uses `org.qownnotes.mobile`. Development
builds are named **QOwnNotes Dev** and use `org.qownnotes.mobile.dev`, so both can be installed on
the same device. See [`CHANGELOG.md`](CHANGELOG.md) for release details.

## Screenshots

| Note list | Note view | Note edit | Setup |
| --- | --- | --- | --- |
| ![Note list](fastlane/metadata/android/en-US/images/phoneScreenshots/1.png) | ![Note view](fastlane/metadata/android/en-US/images/phoneScreenshots/2.png) | ![Note edit](fastlane/metadata/android/en-US/images/phoneScreenshots/3.png) | ![Setup with a Nextcloud account or a local folder](fastlane/metadata/android/en-US/images/phoneScreenshots/4.png) |

| Deck cards | Edit Deck card | Create Deck card | Note trash |
| --- | --- | --- | --- |
| ![Browse Nextcloud Deck cards](fastlane/metadata/android/en-US/images/phoneScreenshots/5.png) | ![Edit a Nextcloud Deck card](fastlane/metadata/android/en-US/images/phoneScreenshots/6.png) | ![Create a Deck card and link it into a note](fastlane/metadata/android/en-US/images/phoneScreenshots/7.png) | ![Browse and restore trashed notes](fastlane/metadata/android/en-US/images/phoneScreenshots/8.png) |

| Note versions | Desktop-compatible tags | Note sharing |
| --- | --- | --- |
| ![Search and restore note versions](fastlane/metadata/android/en-US/images/phoneScreenshots/9.png) | ![Assign QOwnNotes desktop tags](fastlane/metadata/android/en-US/images/phoneScreenshots/10.png) | ![Manage a password-protected Nextcloud share](fastlane/metadata/android/en-US/images/phoneScreenshots/11.png) |

| Note embeds | Offline LaTeX math |
| --- | --- |
| <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/12.png" alt="Weekly review with a checklist embedded from the release plan" width="260"> | <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/13.png" alt="Note preview with typeset Euler’s identity and the Gaussian integral" width="260"> |

## Nextcloud Account Setup

Install the Nextcloud Files Android app, sign in to the desired server there,
then choose **Add Nextcloud account** in QOwnNotes Mobile. The app requires the
QOwnNotes for Nextcloud server app, or the legacy Nextcloud Notes app with Notes API 1.2 or newer.
The server app is discovered automatically, with fallback to the legacy Notes and QOwnNotesAPI apps.
Downloaded notes and
account metadata remain available offline; credentials stay in Nextcloud's SSO
integration and are not copied into the QOwnNotes database.

Use **Remove** in an account's note list to delete that account reference, its
synchronization history, and its cached notes from QOwnNotes Mobile. This does
not remove the account from Nextcloud Files or delete notes from the server.

Use **New** to create a QOwnNotes-compatible note or **Edit** while viewing a
writable note. Drafts are stored locally first and synchronized through the
Nextcloud Notes API; updates use the last known ETag to avoid blindly
overwriting a concurrent server edit.

### Editing Offline

Editing does not wait for Nextcloud. Changes are cached immediately while the app is running and
written to Room after a 500 ms pause, at least every five seconds during continuous typing, when
the editor loses focus, when editing finishes, or when the screen stops. A persisted edit remains
visible after restarting the app and stays queued if synchronization cannot reach the server. A
connected-network WorkManager job retries transient failures with backoff, even after the app
process is restarted. A later edit or manual refresh also requests synchronization.

Enable **Clean trailing spaces on save** in Settings to remove single trailing spaces only from
edited lines. It is off by default. Untouched lines and two or more trailing spaces for Markdown
hard line breaks are preserved. Cleanup does not change the text or cursor in the active editor;
recovery checkpoints retain the exact draft.

Updates use the last known ETag. If the server copy changed in the meantime, the app keeps the
local text and marks the note as conflicted instead of overwriting the server. Choose **Resolve
conflict** in the editor or note view to compare versions, merge independent changes, load the server
version, or first preserve the local version as a new note. Opening resolution from the editor saves
the latest draft first. If the server cannot be reached, the local conflict remains untouched.
Authentication, permission, conflict, missing-note, storage, and malformed-response failures do not
retry indefinitely; the app keeps the local state and reports that attention is required. Because
the live draft cache is in memory, an abrupt process kill can lose only the characters entered since
the latest idle or periodic Room checkpoint.

If a server note disappears while local edits are pending, the note remains on the device and can
be recreated as a new server note or discarded explicitly. If a note becomes read-only while local
content changes are pending, the app can first preserve those changes as a new writable note before
adopting the read-only server version.

## Local Folder Setup

Choose **Use a local folder** on the first screen, or **Add local folder** in the account menu or
account management, and select a folder in the system folder picker. QOwnNotes Mobile keeps access
to that folder only; it needs no storage permission. The folder can be the one QOwnNotes desktop
uses, synchronized to the phone with Syncthing or another file synchronizer.

- `.md` and `.txt` files are notes, subfolders are categories, and new notes are created as `.md`
  files. Hidden files and folders and the top-level `media` and `attachments` folders hold no notes.
- Images and attachments are read from and added to `media/` and `attachments/`, and tags use the
  folder's `notes.sqlite` when QOwnNotes desktop created one.
- Edits are saved in the app first and written to the files right after, without a network
  connection. Refreshing, or opening the app, picks up files changed by other programs. If a file
  changed in the folder while a local edit was pending, the note becomes a conflict instead of
  overwriting the file.
- Deleted notes move to the app's own trash, where they can be restored. Favorites are kept in the
  app. Removing the folder account removes both from the device but never deletes note files.
- Note versions, sharing, and Nextcloud Deck need a Nextcloud server and are not offered.

## NixOS Recipes

### Enter The Development Environment

```sh
devenv shell
```

The first invocation downloads JDK 17, the Android SDK, build tools, platform

List the available recipes:

```sh
just
```

### Build The Development APK

```sh
just build-dev
```

`just build` is an alias for `just build-dev`. Android's standard local debug key signs the APK, so
this build does not require signing secrets.

The APK is written to:

```text
app/build/outputs/apk/debug/app-debug.apk
```

### Run On The Emulator

Create the project-local emulator once:

```sh
just create-avd
```

Start it in one `devenv shell`:

```sh
just start-emulator
```

In another `devenv shell`, install and launch the development app. Select the emulator from
the device selector, or target it explicitly. The recipe waits until Android's package manager
is ready:

```sh
just deploy-dev
```

`just run` is an alias for `just deploy-dev`.

To target an emulator explicitly, use its serial from `adb devices -l`, for example:

```sh
ANDROID_SERIAL=emulator-5554 just deploy-dev
```

Stop the emulator when you are done. Other emulators and connected devices keep running:

```sh
just stop-emulator
```

`just kill-emulator` is an alias for `just stop-emulator`.

### Run On A Physical Android Device

Enable ADB access in the NixOS configuration and rebuild the system:

```nix
{
  programs.adb.enable = true;
  users.users.<username>.extraGroups = [ "adbusers" ];
}
```

Enable USB debugging on the device, connect it, accept the authorization
prompt, and verify the connection:

```sh
adb devices
```

Install and launch the development app:

```sh
just deploy-dev
```

`deploy-dev`, `deploy-dev-signed`, and `deploy-release` automatically target the sole authorized
USB-connected physical device, even when emulators or wireless devices are also connected. Otherwise, a numbered
selector lists ready devices with their serials and model details. Enter a number to choose or `q`
to cancel. Offline and unauthorized devices cannot be selected.

Set `ANDROID_SERIAL` to override automatic selection. In non-interactive shells, it is required
unless there is exactly one ready USB-connected physical device:

```sh
ANDROID_SERIAL=<device-serial> just deploy-dev
```

After configuring the release signing variables described below, build and deploy the production
application over USB with:

```sh
just build-release
just deploy-release
```

### Run JVM Tests

```sh
just test
```

### Format Sources

```sh
just format
just format-check
```

### Check Dependency Licenses

```sh
just license-check
```

See [Third-party notices](docs/third-party-notices.md) for the math renderer and its bundled fonts.

### Run Android Device Tests

With an emulator or physical device running:

```sh
just device-test
```

CI runs the same instrumentation suite on API 36 emulators: three app shards and a separate
library job. Jobs build APKs before starting the emulator, run tests once without blanket retries,
and upload separate reports even when another shard fails. Build and test steps each have a
20-minute limit within the 45-minute job budget, leaving time to upload diagnostics. Dependabot
branches run CI on pull requests only, rather than duplicating it on branch pushes.

To reproduce one app shard locally (use shard indices `0`, `1`, and `2` to cover the suite):

```sh
./gradlew --no-configuration-cache :app:connectedDebugAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.numShards=3 \
  -Pandroid.testInstrumentationRunnerArguments.shardIndex=0
```

Real Nextcloud SSO interoperability remains a manual test because it requires an installed
and authenticated Nextcloud Files app.

### Run All Host-Side Checks

```sh
just check
```

This includes deployment-selection tests with fake ADB devices. Run those separately with
`just test-deploy-device`; no connected device or Android build is needed. The interactive tests
use util-linux `script`, included in the development environment.

### Build Signed Development And Release Variants

Routine development builds and deployments use Android's standard local debug key and do not access
Vaultwarden. Shared-key development builds and release builds retrieve signing files from a private
Vaultwarden instance. Create one item for each signing identity with these attachments:

```text
Development item:
qownnotes-development.jks
qownnotes-development.env

Release item:
qownnotes-release.jks
qownnotes-release.env
```

The development dotenv attachment must contain:

```dotenv
ANDROID_DEV_KEYSTORE_PASSWORD=...
ANDROID_DEV_KEY_ALIAS=...
ANDROID_DEV_KEY_PASSWORD=...
```

The release dotenv attachment must contain:

```dotenv
ANDROID_KEYSTORE_PASSWORD=...
ANDROID_KEY_ALIAS=...
ANDROID_KEY_PASSWORD=...
```

Configure the Bitwarden CLI for Vaultwarden and log in once:

```sh
bw logout
bw config server https://vaultwarden.example.com
bw login
just build-dev-signed
just deploy-dev-signed
just build-release
just deploy-release
just release
```

Use the shared-key development recipes only when installing over a development APK signed by CI or
another machine with that key. Switching an existing installation between the shared key and the
standard local debug key requires uninstalling it first, which clears that development app's data.
`just deploy-dev` and `just deploy-dev-signed` detect this before installing and name both options.

When the vault is locked, a signing recipe runs `bw unlock --raw` and prompts for the master
password itself. The resulting `BW_SESSION` exists only inside the wrapper, so it does not need to
be exported manually or stored in shell configuration. An already exported `BW_SESSION` is still
accepted for automation.

The public `devenv.nix` configuration sets `VAULTWARDEN_DEV_SIGNING_ITEM` and
`VAULTWARDEN_SIGNING_ITEM` to the item names above. The variables may instead contain item UUIDs and
may name the same item when all four attachments are stored together. Attachment names can be
overridden locally:

```text
VAULTWARDEN_DEV_KEYSTORE_ATTACHMENT
VAULTWARDEN_DEV_SIGNING_ENV_ATTACHMENT
VAULTWARDEN_KEYSTORE_ATTACHMENT
VAULTWARDEN_SIGNING_ENV_ATTACHMENT
```

The signing wrapper downloads the selected attachments into a private temporary directory, uses
the matching SecretSpec profile to validate and inject the dotenv values, sets the corresponding
keystore path, and removes both files when Gradle exits. It never sources the downloaded dotenv file
as shell code, and Gradle does not inherit the Vaultwarden session or item configuration.

The reproducible `devenv` shell provides `bw`, `jq`, and `secretspec`. Outside that shell, install
the Bitwarden Password Manager CLI, `jq`, and SecretSpec separately. These tools are not needed for
routine development recipes. GitHub Actions continues using its existing `ANDROID_DEV_*` and
`ANDROID_*` repository secrets. When either complete signing environment is already present, the
wrapper skips Vaultwarden and SecretSpec.

The signed outputs are written to:

```text
app/build/outputs/apk/debug/app-debug.apk
app/build/outputs/apk/release/app-release.apk
app/build/outputs/bundle/release/app-release.aab
```

CI runs checks and uploads a debug APK for every pushed branch except `release`, and for pull
requests. A push to the `release` branch instead runs the dedicated release workflow, which reads
the committed version, runs the checks, builds signed packages, extracts that version's section
from `CHANGELOG.md`, and publishes an immutable GitHub release tagged `v<version>`. Before pushing
to the release branch, update both values in `version.properties` and add the matching changelog
section. Releases from `26.10.10` use QOwnNotes desktop-style `YY.M.N` version names, such as `26.10.10`
and `26.10.11`, with a counter starting at `0` each month; Android version codes keep increasing
independently. Follow the complete preparation, publication, verification, and F-Droid checklist in
[`docs/releasing.md`](docs/releasing.md). Configure the following GitHub Actions repository secrets:

```text
ANDROID_KEYSTORE_BASE64
ANDROID_KEYSTORE_PASSWORD
ANDROID_KEY_ALIAS
ANDROID_KEY_PASSWORD
```

If QOwnNotes Mobile has already been distributed, use its existing release or upload key. Android
will not accept updates signed by a replacement key. For a first release, create and configure a
key from the repository root with:

```sh
mkdir -p .signing
keytool -genkeypair \
  -keystore .signing/qownnotes-release.jks \
  -storetype PKCS12 \
  -alias qownnotes-release \
  -keyalg RSA \
  -keysize 4096 \
  -validity 10000
base64 -w 0 .signing/qownnotes-release.jks | gh secret set ANDROID_KEYSTORE_BASE64
printf '%s' 'qownnotes-release' | gh secret set ANDROID_KEY_ALIAS
gh secret set ANDROID_KEYSTORE_PASSWORD
gh secret set ANDROID_KEY_PASSWORD
```

The final two commands prompt without putting the passwords in shell history. PKCS12 normally uses
the same password for the keystore and key. Store the `.jks` file and password in a durable password
manager backup; losing them can prevent future application updates.

Pushes to `main` also replace the GitHub prerelease tagged `continuous` with a signed **QOwnNotes
Dev** APK and its SHA-256 checksum. Use a separate development key so publishing continuous builds
does not expose the stable release key to the `main` workflow. Configure these additional secrets:

```text
ANDROID_DEV_KEYSTORE_BASE64
ANDROID_DEV_KEYSTORE_PASSWORD
ANDROID_DEV_KEY_ALIAS
ANDROID_DEV_KEY_PASSWORD
```

Create and configure a development key from the repository root with `keytool` and the GitHub CLI:

```sh
mkdir -p .signing
keytool -genkeypair \
  -keystore .signing/qownnotes-development.jks \
  -storetype PKCS12 \
  -alias qownnotes-development \
  -keyalg RSA \
  -keysize 4096 \
  -validity 10000
base64 -w 0 .signing/qownnotes-development.jks | gh secret set ANDROID_DEV_KEYSTORE_BASE64
printf '%s' 'qownnotes-development' | gh secret set ANDROID_DEV_KEY_ALIAS
gh secret set ANDROID_DEV_KEYSTORE_PASSWORD
gh secret set ANDROID_DEV_KEY_PASSWORD
```

The final two commands prompt for the passwords without putting them in shell history. PKCS12
normally uses the same password for the keystore and key, so enter the password chosen by `keytool`
for both secrets. Keep the `.jks` file and its password in a secure backup: every continuous APK
must use the same key for Android to accept it as an update. The `.signing/` directory is ignored by
Git.

The Base64 variables contain the binary keystores in a text form GitHub Actions can store. The
keystore-password, alias, and key-password variables select and unlock the private key inside each
keystore. `ANDROID_KEYSTORE_PATH` and `ANDROID_DEV_KEYSTORE_PATH` are local or temporary file paths,
not repository secrets. `ANDROID_VERSION_CODE` is also not a secret: continuous CI sets it to the
current Unix timestamp so every development build has a higher Android version code.

### F-Droid Releases

Build the unsigned release APK expected by F-Droid without loading any signing credentials:

```sh
just build-fdroid
```

The stable release workflow runs this unsigned build before creating the signed GitHub release and
its immutable `v<version>` tag. F-Droid does not accept direct deployment from the upstream GitHub
workflow: its own infrastructure checks out that tag, rebuilds the APK from source, signs it, and
publishes it. After the initial `fdroiddata` submission is accepted, F-Droid's tag-based update
check can discover later release tags automatically.

Each stable release must include a store changelog at
`fastlane/metadata/android/en-US/changelogs/<versionCode>.txt`. The release workflow verifies that
the file exists and is no longer than F-Droid's 500-character limit. Store descriptions and images
are maintained under `fastlane/metadata/android/en-US/`.

Regenerate the shared F-Droid and README screenshot gallery from fixed test data on a connected
emulator or device:

```sh
just update-fdroid-screenshots
```

If multiple devices are connected, set `ANDROID_SERIAL` to the emulator’s serial from `adb devices`.
The instrumentation tests capture only the application window and use no real account or server
data. Device-test CI also uploads the captures with the Android test artifacts for review. When the
visible UI changes, run the update recipe, review all 13 PNGs, and check them in.

The initial submission still requires a one-time merge request to the
[`fdroiddata`](https://gitlab.com/fdroid/fdroiddata) repository for
`metadata/org.qownnotes.mobile.yml`. Use `GPL-3.0-only` as the license, the HTTPS source repository
URL, a full commit hash for the release tag, `gradle: yes`, and these update settings:

```yaml
AutoUpdateMode: Version
UpdateCheckMode: Tags ^v[0-9].*$
UpdateCheckData: version.properties|VERSION_CODE=(\d+)|.|VERSION_NAME=(.*)
```

Normal F-Droid builds use an F-Droid signing key, so users cannot switch between GitHub and F-Droid
APK installations without reinstalling. Supporting the same developer signature on both channels
requires arranging a reproducible-build submission with F-Droid before its first publication. The
release workflow uses `apksigcopier` to ensure the signed GitHub APK matches its unsigned source
build apart from the signature. A reproducible F-Droid submission must additionally provide the
GitHub APK URL through `Binaries`, pin the release signing certificate with
`AllowedAPKSigningKeys`, and pass the same comparison in F-Droid's independent build environment.
The current stable signing certificate SHA-256 fingerprint is
`c1e358ca679e6198d4116eca81456cf9527f44942244c033967b5e637db187aa`, and the binary URL pattern is:

```yaml
Binaries: https://github.com/qownnotes/qownnotes-android/releases/download/v%v/QOwnNotes-Mobile-%v.apk
AllowedAPKSigningKeys: c1e358ca679e6198d4116eca81456cf9527f44942244c033967b5e637db187aa
```

### Clean Build Outputs

```sh
just clean
```
