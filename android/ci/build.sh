#!/usr/bin/env bash
# Builds the MGZ Guard APK on a GitHub runner without any third-party action:
# it discovers the preinstalled Android SDK, downloads a pinned Gradle, runs the
# unit tests and assembles the debug + release APKs into ./out.
set -euo pipefail

log() { printf '\n=== %s ===\n' "$*"; }

log "Environment"
uname -a
java -version 2>&1 | head -3
echo "ANDROID_HOME=${ANDROID_HOME:-<unset>}"
echo "ANDROID_SDK_ROOT=${ANDROID_SDK_ROOT:-<unset>}"

log "Locate Android SDK"
SDK=""
for candidate in "${ANDROID_HOME:-}" "${ANDROID_SDK_ROOT:-}" \
    /usr/local/lib/android/sdk /opt/android-sdk /usr/lib/android-sdk \
    "$HOME/Android/Sdk" "$HOME/android-sdk"; do
    if [ -n "$candidate" ] && [ -d "$candidate" ]; then
        SDK="$candidate"
        break
    fi
done
if [ -z "$SDK" ]; then
    echo "No Android SDK directory found. Candidates:"
    ls -d /usr/local/lib/android* /opt/*android* /usr/lib/*android* 2>/dev/null || true
    echo "::error title=android-sdk::No Android SDK directory found on the runner"
    exit 1
fi
echo "Using SDK: $SDK"
ls "$SDK"

SDKMANAGER="$(command -v sdkmanager || true)"
if [ -z "$SDKMANAGER" ]; then
    SDKMANAGER="$(find "$SDK" -maxdepth 5 -name sdkmanager -type f 2>/dev/null | head -n 1)"
fi
if [ -z "$SDKMANAGER" ]; then
    echo "::error title=android-sdk::sdkmanager not found under $SDK"
    exit 1
fi
echo "sdkmanager: $SDKMANAGER"

log "Accept licenses and install packages"
yes | "$SDKMANAGER" --licenses > /dev/null 2>&1 || true
"$SDKMANAGER" "platform-tools" "platforms;android-34" "build-tools;34.0.0" || true
ls "$SDK/platforms" "$SDK/build-tools" || true

echo "sdk.dir=$SDK" > local.properties

log "Install pinned Gradle 8.9"
GRADLE_VERSION=8.9
if ! command -v gradle > /dev/null 2>&1 || ! gradle --version 2>/dev/null | grep -q "Gradle ${GRADLE_VERSION}"; then
    curl -fsSL -o /tmp/gradle.zip "https://services.gradle.org/distributions/gradle-${GRADLE_VERSION}-bin.zip"
    unzip -q -o /tmp/gradle.zip -d "$HOME/gradle-dist"
    export PATH="$HOME/gradle-dist/gradle-${GRADLE_VERSION}/bin:$PATH"
fi
gradle --version

log "Unit tests"
gradle :app:testDebugUnitTest --no-daemon --console=plain --stacktrace

log "Signing key"
KEYSTORE_PATH="$PWD/ci-release.keystore"
rm -f "$KEYSTORE_PATH"
keytool -genkeypair -v \
    -keystore "$KEYSTORE_PATH" \
    -storepass mgzguard-ci-pass \
    -keypass mgzguard-ci-pass \
    -alias mgzguard \
    -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=MGZ Guard CI, OU=Build, O=tutaarena, L=Dubai, C=AE"

log "Assemble debug + release"
export MGZ_KEYSTORE="$KEYSTORE_PATH"
export MGZ_STORE_PASSWORD=mgzguard-ci-pass
export MGZ_KEY_ALIAS=mgzguard
export MGZ_KEY_PASSWORD=mgzguard-ci-pass
gradle :app:assembleDebug :app:assembleRelease --no-daemon --console=plain --stacktrace

log "Collect APKs"
mkdir -p out
cp app/build/outputs/apk/debug/*.apk out/MgzGuard-1.0.0-debug.apk
cp app/build/outputs/apk/release/*.apk out/MgzGuard-1.0.0-release.apk
ls -lh out
