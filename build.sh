#!/bin/bash
# Builds Pro10-Camera.apk. Needs: JDK 9-21, and on Ubuntu/Debian: apt install aapt apksigner zipalign dalvik-exchange android-sdk-platform-23
set -e
cd "$(dirname "$0")"
JAR=${ANDROID_JAR:-/usr/lib/android-sdk/platforms/android-23/android.jar}
rm -rf out && mkdir -p out/classes
javac -nowarn -source 8 -target 8 -Xlint:-options -bootclasspath "$JAR" -d out/classes src/com/pro10/camera/*.java
dalvik-exchange --dex --min-sdk-version=26 --output=out/classes.dex out/classes
aapt package -f -M AndroidManifest.xml -S res -A assets -I "$JAR" -F out/raw.apk
(cd out && aapt add raw.apk classes.dex >/dev/null)
zipalign -f 4 out/raw.apk out/aligned.apk
# The signing key stays out of git. Put your own pro10.keystore here, or one is made on the first build.
if [ -z "$KEYSTORE_PASS" ]; then echo "Set KEYSTORE_PASS to your signing key password first."; exit 1; fi
export KEYSTORE_PASS
[ -f pro10.keystore ] || keytool -genkeypair -keystore pro10.keystore -storepass:env KEYSTORE_PASS -alias pro10 -keyalg RSA -keysize 2048 -validity 12000 -dname "CN=Pro10 Camera"
apksigner sign --min-sdk-version 24 --v1-signing-enabled true --v2-signing-enabled true --v3-signing-enabled true --ks pro10.keystore --ks-pass env:KEYSTORE_PASS --out out/Pro10-Camera.apk out/aligned.apk
rm -f out/Pro10-Camera.apk.idsig
ls -la out/Pro10-Camera.apk
