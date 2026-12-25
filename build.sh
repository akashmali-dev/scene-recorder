#!/bin/bash
# Scene Recorder - build a debug-signed APK without Gradle.
# Requires: JDK 8+ and Android SDK (platform android-34, build-tools 34.0.0).
# Set ANDROID_HOME / JAVA_HOME if they are not on your PATH.
set -euo pipefail
cd "$(dirname "$0")"
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Android/Sdk}"
if [ -n "${JAVA_HOME:-}" ]; then export PATH="$JAVA_HOME/bin:$PATH"; fi
BT="$ANDROID_HOME/build-tools/34.0.0"
ANDROID_JAR="$ANDROID_HOME/platforms/android-34/android.jar"
rm -rf build && mkdir -p build/classes build/dex
javac -encoding UTF-8 -source 8 -target 8 -classpath "$ANDROID_JAR" -d build/classes \
  $(find src -name '*.java')
"$BT/d8" --min-api 29 --output build/dex $(find build/classes -name '*.class')
"$BT/aapt2" compile --dir res -o build/res.zip
"$BT/aapt2" link -o build/base.apk -I "$ANDROID_JAR" \
  --manifest AndroidManifest.xml \
  --min-sdk-version 29 --target-sdk-version 34 \
  --version-code 3 --version-name 3.0 build/res.zip
cd build/dex && zip -q ../base.apk classes.dex && cd ../..
"$BT/zipalign" -f 4 build/base.apk build/aligned.apk
# A fresh debug keystore is generated locally if missing. Never commit it.
if [ ! -f debug.keystore ]; then
  keytool -genkeypair -keystore debug.keystore -storepass android -keypass android \
    -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=Scene Recorder,O=Akash,C=IN"
fi
"$BT/apksigner" sign --ks debug.keystore --ks-pass pass:android --key-pass pass:android \
  --out scene-recorder-v3.apk build/aligned.apk
"$BT/apksigner" verify --verbose scene-recorder-v3.apk
"$BT/aapt2" dump badging scene-recorder-v3.apk | sed -n '1,5p'
ls -lh scene-recorder-v3.apk
echo BUILD_OK
