set shell := ["bash", "-eu", "-o", "pipefail", "-c"]

default:
    @just --list

# Build the development APK.
build: build-dev

# Build the development APK with the standard local debug key.
build-dev:
    ./gradlew assembleDebug

# Build the development APK with shared signing material from Vaultwarden.
build-dev-signed:
    ./scripts/with-android-signing development ./gradlew assembleDebug

# Build the signed release APK with signing material from Vaultwarden.
build-release:
    ./scripts/with-android-signing release ./gradlew assembleRelease

# Build the unsigned release APK expected by F-Droid.
build-fdroid:
    env -u ANDROID_VERSION_CODE -u ANDROID_KEYSTORE_PATH -u ANDROID_KEYSTORE_PASSWORD \
      -u ANDROID_KEY_ALIAS -u ANDROID_KEY_PASSWORD \
      ./gradlew --no-configuration-cache assembleRelease
    test -f app/build/outputs/apk/release/app-release-unsigned.apk

# Verify F-Droid text, image, and release-changelog metadata.
check-fdroid-metadata:
    source version.properties; \
      metadata=fastlane/metadata/android/en-US; \
      test -s "$metadata/title.txt"; \
      test "$(wc -m < "$metadata/title.txt")" -le 50; \
      test -s "$metadata/short_description.txt"; \
      test "$(wc -m < "$metadata/short_description.txt")" -le 80; \
      test -s "$metadata/full_description.txt"; \
      test "$(wc -m < "$metadata/full_description.txt")" -le 4000; \
      test -s "$metadata/changelogs/$VERSION_CODE.txt"; \
      test "$(wc -m < "$metadata/changelogs/$VERSION_CODE.txt")" -le 500; \
      test -s "$metadata/images/icon.png"; \
      for number in {1..13}; do \
        test -s "$metadata/images/phoneScreenshots/$number.png"; \
      done

# Run all JVM unit tests.
test:
    ./gradlew test

# Test development deployment device selection with fake ADB devices.
test-deploy-device:
    bash scripts/tests/with-android-device-test

# Run Android lint for the debug build.
lint:
    ./gradlew lintDebug

# Format Kotlin, Gradle, Markdown, YAML, and properties files.
format:
    ./gradlew spotlessApply

# Verify source formatting without changing files.
format-check:
    ./gradlew spotlessCheck

# Verify licenses for the complete production dependency graph.
license-check:
    ./gradlew :app:licensee

# Update all dependencies declared in the Gradle version catalog.
update-dependencies:
    ./gradlew --no-configuration-cache versionCatalogUpdate

# Run all host-side checks and build the debug APK.
check: check-fdroid-metadata test-deploy-device
    ./gradlew spotlessCheck test assembleDebug lintDebug :app:licensee

# Run all checks and build signed release packages with signing material from Vaultwarden.
release:
    ./scripts/with-android-signing release bash -ec '\
      ./gradlew --no-configuration-cache spotlessCheck test lintRelease :app:licensee assembleRelease; \
      ./gradlew --no-configuration-cache :app:bundleRelease'

# Show GitHub release download counts for APK and AAB assets as TSV.
release-downloads:
    @gh api --paginate 'repos/qownnotes/qownnotes-android/releases?per_page=100' \
      --jq '.[] | .tag_name as $tag | .assets[] | select(.name | endswith(".apk") or endswith(".aab")) | [$tag, .name, .download_count] | @tsv'

# Create the project-local API 36 emulator.
create-avd:
    mkdir -p "$DEVENV_ROOT/.devenv/state/avd"
    export ANDROID_AVD_HOME="$DEVENV_ROOT/.devenv/state/avd"; \
      if ! avdmanager list avd | grep -q "Name: qownnotes-api36"; then \
        echo no | avdmanager create avd --force --name qownnotes-api36 \
          --package "system-images;android-36;google_apis;x86_64" --device pixel_6; \
      fi

# Start the API 36 emulator. Keep this terminal open.
start-emulator: create-avd
    export ANDROID_AVD_HOME="$DEVENV_ROOT/.devenv/state/avd"; \
      unset LD_LIBRARY_PATH; \
      emulator -avd qownnotes-api36 -no-snapshot -no-boot-anim

alias kill-emulator := stop-emulator

# Stop the API 36 emulator. Other emulators and physical devices are left running.
stop-emulator:
    @stopped=0; \
      for serial in $(adb devices | awk '$1 ~ /^emulator-/ { print $1 }'); do \
        name="$(adb -s "$serial" emu avd name 2>/dev/null | head -n 1 | tr -d '\r')"; \
        if [ "$name" = "qownnotes-api36" ]; then \
          adb -s "$serial" emu kill; \
          stopped=1; \
        fi; \
      done; \
      if [ "$stopped" = 0 ]; then echo "The qownnotes-api36 emulator is not running."; fi

# Install and launch the development app on a connected device.
run: deploy-dev

# Prefer a USB device, or select a device interactively, then install and launch.
deploy-dev:
    @./scripts/with-android-device {{ just_executable() }} _deploy-dev

[private]
_deploy-dev: _wait-for-android
    ./gradlew assembleDebug
    @{{ just_executable() }} _check-dev-signer deploy-dev-signed
    adb install -r app/build/outputs/apk/debug/app-debug.apk
    adb shell am start -n org.qownnotes.mobile.dev/org.qownnotes.mobile.MainActivity

# Uninstall the development app and its local data from a connected device.
uninstall-dev: _wait-for-android
    adb uninstall org.qownnotes.mobile.dev

# Prefer a USB device, or select a device, then deploy the shared-key-signed app.
deploy-dev-signed:
    @./scripts/with-android-device {{ just_executable() }} _deploy-dev-signed

[private]
_deploy-dev-signed: _wait-for-android
    ./scripts/with-android-signing development ./gradlew assembleDebug
    @{{ just_executable() }} _check-dev-signer deploy-dev
    adb install -r app/build/outputs/apk/debug/app-debug.apk
    adb shell am start -n org.qownnotes.mobile.dev/org.qownnotes.mobile.MainActivity

# Android refuses to update an app signed with another key and Gradle reports that as a stack trace,
# so compare the built and installed signers first and explain the ways forward instead.
[private]
_check-dev-signer other-recipe:
    #!/usr/bin/env bash
    set -euo pipefail
    apk=app/build/outputs/apk/debug/app-debug.apk
    installed="$(adb shell pm path org.qownnotes.mobile.dev 2>/dev/null | tr -d '\r' \
      | sed -n 's/^package:\(.*\/base\.apk\)$/\1/p' | head -n 1 || true)"
    [ -n "$installed" ] || exit 0
    build_tools="$(ls -d "$ANDROID_HOME"/build-tools/*/ | sort -V | tail -n 1)"
    temporary="$(mktemp -d)"
    trap 'rm -rf "$temporary"' EXIT
    # Some devices do not allow reading installed packages. Gradle then reports any mismatch.
    adb pull "$installed" "$temporary/installed.apk" >/dev/null 2>&1 || exit 0
    signer() { "$build_tools/apksigner" verify --print-certs "$1" | grep 'SHA-256 digest' | sort; }
    [ "$(signer "$temporary/installed.apk")" != "$(signer "$apk")" ] || exit 0
    printf '%s\n' \
      "The installed QOwnNotes Dev app is signed with a different key than this build," \
      "and Android only updates an app with the key it was installed with. Either:" \
      "" \
      "  just {{other-recipe}}" \
      "      Install with the other development key and keep the app's data." \
      "" \
      "  just uninstall-dev" \
      "      Remove the app first. This deletes its local data, including unsynced changes." >&2
    exit 1

# Prefer a USB device, or select a device, then deploy the signed release app.
deploy-release:
    @./scripts/with-android-device {{ just_executable() }} _deploy-release

[private]
_deploy-release: _wait-for-android
    ./scripts/with-android-signing release ./gradlew assembleRelease installRelease
    adb shell am start -n org.qownnotes.mobile/.MainActivity

# Run instrumented tests on a connected device.
device-test: _wait-for-android
    ./gradlew connectedDebugAndroidTest

# Capture deterministic F-Droid screenshots on the connected Android device.
capture-fdroid-screenshots: _wait-for-android
    adb shell cmd uimode night no
    adb shell settings put system font_scale 1.0
    adb shell settings put system accelerometer_rotation 0
    adb shell settings put system user_rotation 0
    ./gradlew --no-daemon --no-configuration-cache :app:connectedDebugAndroidTest \
      -Pandroid.testInstrumentationRunnerArguments.class=org.qownnotes.mobile.FdroidScreenshotTest
    screenshots=(app/build/outputs/connected_android_test_additional_output/debugAndroidTest/connected/*/fdroid); \
      test "${#screenshots[@]}" -eq 1; \
      for number in {1..13}; do \
        test -s "${screenshots[0]}/$number.png"; \
      done

# Replace the checked-in store screenshots with a fresh deterministic capture.
update-fdroid-screenshots: capture-fdroid-screenshots
    screenshots=(app/build/outputs/connected_android_test_additional_output/debugAndroidTest/connected/*/fdroid); \
      destination=fastlane/metadata/android/en-US/images/phoneScreenshots; \
      for number in {1..13}; do \
        install -m 0644 "${screenshots[0]}/$number.png" "$destination/$number.png"; \
      done

# Wait until Android and its package manager are ready, not only ADB.
[private]
_wait-for-android:
    adb wait-for-device
    timeout 300 bash -c 'until [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d "\r")" = "1" ] && adb shell cmd package path android >/dev/null 2>&1; do sleep 2; done'

# Remove Gradle build outputs.
clean:
    ./gradlew clean
