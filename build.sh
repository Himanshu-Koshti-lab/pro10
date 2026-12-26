#!/bin/bash
# Builds and signs out/Pro10-Camera.apk. Needs a JDK and either
#   the Android SDK with build-tools and a platform (ANDROID_HOME, or ~/Android/Sdk), or
#   on Ubuntu/Debian, JDK 9-21 and: apt install aapt apksigner zipalign dalvik-exchange android-sdk-platform-23
set -e
cd "$(dirname "$0")"

# The signing key stays out of git. An update only installs over a copy signed with the same key, so never replace it by accident.
[ -z "$KEYSTORE_PASS" ] && [ -f pro10.keystore.pass ] && KEYSTORE_PASS=$(cat pro10.keystore.pass)
if [ -z "$KEYSTORE_PASS" ]; then echo "Set KEYSTORE_PASS to your signing key password first."; exit 1; fi
export KEYSTORE_PASS
if [ ! -f pro10.keystore ]; then
  if [ -z "$NEW_KEY" ]; then echo "pro10.keystore is missing. Put your signing key here, or run with NEW_KEY=1 to make a new one."; exit 1; fi
  keytool -genkeypair -keystore pro10.keystore -storepass:env KEYSTORE_PASS -alias pro10 -keyalg RSA -keysize 2048 -validity 12000 -dname "CN=Pro10 Camera"
  chmod 600 pro10.keystore
fi

newest() { ls -d "$@" 2>/dev/null | sort -V | tail -1; }
SDK=${ANDROID_HOME:-$HOME/Android/Sdk}
TOOLS=$(newest "$SDK"/build-tools/*)
[ -n "$TOOLS" ] && PATH="$TOOLS:$PATH"
JAR=${ANDROID_JAR:-$(newest /usr/lib/android-sdk/platforms/android-23/android.jar "$SDK"/platforms/*/android.jar)}
[ -f "$JAR" ] || { echo "No android.jar found. Install an Android platform or set ANDROID_JAR."; exit 1; }

rm -rf out && mkdir -p out/classes
javac -nowarn -source 8 -target 8 -Xlint:-options -bootclasspath "$JAR" -d out/classes src/com/pro10/camera/*.java
if command -v d8 >/dev/null; then d8 --release --min-api 29 --lib "$JAR" --output out $(find out/classes -name '*.class')
else dalvik-exchange --dex --min-sdk-version=26 --output=out/classes.dex out/classes; fi
aapt package -f -M AndroidManifest.xml -S res -A assets -I "$JAR" -F out/raw.apk
(cd out && aapt add raw.apk classes.dex >/dev/null)
zipalign -f 4 out/raw.apk out/aligned.apk
apksigner sign --min-sdk-version 24 --v1-signing-enabled true --v2-signing-enabled true --v3-signing-enabled true --ks pro10.keystore --ks-pass env:KEYSTORE_PASS --out out/Pro10-Camera.apk out/aligned.apk
rm -f out/Pro10-Camera.apk.idsig
ls -la out/Pro10-Camera.apk
