#!/usr/bin/env bash
set -euo pipefail
# Independent dependency-free build fallback: official Android SDK + Kotlin distribution in Gradle 8.7.
# Set JAVA_HOME to a JDK, ANDROID_HOME to SDK with Android 35 + build-tools 35.0.0,
# GRADLE_HOME to unpacked Gradle 8.7 (contains Kotlin 1.9.22 compiler and stdlib).
cd "$(dirname "$0")/.."
: "${JAVA_HOME:?Set JAVA_HOME to a JDK}"
: "${ANDROID_HOME:?Set ANDROID_HOME}"
: "${GRADLE_HOME:?Set GRADLE_HOME to Gradle 8.7 directory}"
export PATH="$JAVA_HOME/bin:$PATH"
SDK="$ANDROID_HOME"; G="$GRADLE_HOME"; B="$SDK/build-tools/35.0.0"; A="$SDK/platforms/android-35/android.jar"
STDLIB="$G/lib/kotlin-stdlib-1.9.22.jar"
WORK="$(pwd)/build/manual"
mkdir -p "$WORK"; rm -rf "$WORK/classes" "$WORK/dex"; mkdir -p "$WORK/classes" "$WORK/dex"
find app/src/main/java -name '*.kt' | sort > "$WORK/sources"
java -cp "$G/lib/*" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -jvm-target 17 -classpath "$A:$STDLIB" -d "$WORK/classes" @"$WORK/sources"
"$B/aapt2" compile --dir app/src/main/res -o "$WORK/resources.zip"
sed 's/<manifest xmlns:android=/<manifest package="dev.arib.canonpocket" xmlns:android=/' app/src/main/AndroidManifest.xml > "$WORK/AndroidManifest.xml"
"$B/aapt2" link -o "$WORK/resources.apk" -I "$A" --manifest "$WORK/AndroidManifest.xml" -A app/src/main/assets --min-sdk-version 26 --target-sdk-version 35 --version-code 3 --version-name 0.1.2-hardware-alpha "$WORK/resources.zip"
jar cf "$WORK/app.jar" -C "$WORK/classes" .
"$B/d8" --release --min-api 26 --lib "$A" --output "$WORK/dex" "$WORK/app.jar" "$STDLIB"
cp "$WORK/resources.apk" "$WORK/unsigned.apk"
(cd "$WORK/dex" && zip -q "$WORK/unsigned.apk" classes*.dex)
"$B/zipalign" -f 4 "$WORK/unsigned.apk" "$WORK/aligned.apk"
KEY="${DEBUG_KEYSTORE:-$HOME/.android/debug.keystore}"
mkdir -p "$(dirname "$KEY")"
if [ ! -f "$KEY" ]; then keytool -genkeypair -keystore "$KEY" -storepass android -keypass android -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Android Debug,O=Android,C=US" >/dev/null; fi
"$B/apksigner" sign --ks "$KEY" --ks-pass pass:android --key-pass pass:android --out "$WORK/CanonPocket-hardware-alpha.apk" "$WORK/aligned.apk"
"$B/apksigner" verify --verbose "$WORK/CanonPocket-hardware-alpha.apk"
"$B/aapt2" dump badging "$WORK/CanonPocket-hardware-alpha.apk" | head -12
