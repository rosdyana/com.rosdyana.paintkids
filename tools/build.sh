#!/bin/sh
# Builds a signed APK with only the Android SDK build-tools: no Gradle, no libraries.
# Usage: tools/build.sh            -> build/paintkids.apk
# Env:   ANDROID_HOME (default ~/Library/Android/sdk), BUILD_TOOLS (default 36.0.0), PLATFORM (default android-36)
set -e
cd "$(dirname "$0")/.."
SDK="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
BT="$SDK/build-tools/${BUILD_TOOLS:-36.0.0}"
JAR="$SDK/platforms/${PLATFORM:-android-36}/android.jar"
OUT=build/apk
rm -rf "$OUT" && mkdir -p "$OUT/res" "$OUT/classes" "$OUT/dex"

"$BT/aapt2" compile --dir app/src/main/res -o "$OUT/res/res.zip"
ASSETS=""
[ -d app/src/main/assets ] && ASSETS="-A app/src/main/assets"
"$BT/aapt2" link -o "$OUT/unsigned.apk" -I "$JAR" $ASSETS \
  --manifest app/src/main/AndroidManifest.xml "$OUT/res/res.zip"

javac -encoding UTF-8 --release 11 -nowarn -classpath "$JAR" -d "$OUT/classes" $(find app/src/main/java -name '*.java')
"$BT/d8" --release --min-api 24 --lib "$JAR" --output "$OUT/dex" $(find "$OUT/classes" -name '*.class')
(cd "$OUT/dex" && zip -q -X ../unsigned.apk classes.dex)

"$BT/zipalign" -f -p 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"
KS="${KEYSTORE:-$HOME/.android/debug.keystore}"
if [ ! -f "$KS" ]; then
  mkdir -p "$(dirname "$KS")"
  keytool -genkeypair -keystore "$KS" -storepass android -alias androiddebugkey -keypass android \
    -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Android Debug,O=Android,C=US"
fi
"$BT/apksigner" sign --ks "$KS" --ks-pass pass:android --key-pass pass:android \
  --out build/paintkids.apk "$OUT/aligned.apk"
ls -l build/paintkids.apk
