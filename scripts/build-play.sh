#!/bin/sh
# Build the Google Play bundle (build type "play": no self-update) signed with the Play upload key.
#   scripts/build-play.sh             -> .local/play/still-<version>.aab
# The upload key lives in .local/play-upload.jks with its password in .local/play-upload-password (both 0600,
# created on first run, like release.py does for the sideload key). Keep both backed up privately; if the
# upload key is lost, Play Console can reset it, unlike the app signing key Google holds.
# STILL_LOCAL overrides .local (e.g. a scratch folder for a throwaway test build). Passwords are never printed.
set -eu
root=$(cd "$(dirname "$0")/.." && pwd)
local_dir=${STILL_LOCAL:-$root/.local}
mkdir -p "$local_dir" && chmod 700 "$local_dir"
keystore=$local_dir/play-upload.jks
password_file=$local_dir/play-upload-password
umask 077
if [ ! -s "$password_file" ]; then
    openssl rand -hex 32 > "$password_file"
fi
STILL_PLAY_STORE_PASSWORD=$(tr -d '\n' < "$password_file")
export STILL_PLAY_STORE_PASSWORD
STILL_PLAY_KEYSTORE=$keystore
export STILL_PLAY_KEYSTORE
if [ ! -f "$keystore" ]; then
    keytool -genkeypair -keystore "$keystore" -storepass:env STILL_PLAY_STORE_PASSWORD -keypass:env STILL_PLAY_STORE_PASSWORD \
        -alias upload -keyalg RSA -keysize 3072 -validity 10000 -dname 'CN=Still Play upload' >/dev/null
    echo "Created a new Play upload key: $keystore"
fi
"$root/android/gradlew" -p "$root/android" :app:bundlePlay --console=plain
aab=$root/android/app/build/outputs/bundle/play/app-play.aab
version=$(sed -n "s/.*stillVersionName') ?: '\([^']*\)'.*/\1/p" "$root/android/app/build.gradle")
version=${STILL_VERSION_NAME:-$version}
out=$local_dir/play; mkdir -p "$out"
cp "$aab" "$out/still-$version.aab"
# Sanity: the bundle must not ask for anything Play forbids for this app.
manifest=$(unzip -p "$out/still-$version.aab" base/manifest/AndroidManifest.xml | strings)
for p in REQUEST_INSTALL_PACKAGES UPDATE_PACKAGES_WITHOUT_USER_ACTION USE_EXACT_ALARM InstallReceiver; do
    if printf '%s' "$manifest" | grep -q "$p"; then echo "The Play bundle still contains $p; not uploading this." >&2; exit 1; fi
done
echo "Play bundle: $out/still-$version.aab"
# The certificate fingerprint is public; Play Console shows it under Test and release > App integrity > App signing.
keytool -list -keystore "$keystore" -storepass:env STILL_PLAY_STORE_PASSWORD -alias upload | sed -n 's/^Certificate fingerprint (SHA-256): /Upload key SHA-256: /p'
