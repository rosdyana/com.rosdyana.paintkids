#!/bin/sh
# Builds the Play Store bundle with only the SDK build-tools and bundletool: no Gradle.
# Usage: tools/bundle.sh            -> build/paintkids.aab (signed with the upload key)
# Env:   UPLOAD_KEYSTORE (default ~/.android/paintkids-upload.jks), alias "upload".
#        KS_PASS: keystore password. If unset, jarsigner prompts for it.
#        ANDROID_HOME, BUILD_TOOLS (default 36.0.0), PLATFORM (default android-36)
# Bump android:versionCode in AndroidManifest.xml before every upload.
set -e
cd "$(dirname "$0")/.."
SDK="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
BT="$SDK/build-tools/${BUILD_TOOLS:-36.0.0}"
JAR="$SDK/platforms/${PLATFORM:-android-36}/android.jar"
KS="${UPLOAD_KEYSTORE:-$HOME/.android/paintkids-upload.jks}"
OUT=build/aab
AAB=build/paintkids.aab
command -v bundletool >/dev/null || { echo "bundletool missing: brew install bundletool" >&2; exit 1; }
rm -rf "$OUT" "$AAB" && mkdir -p "$OUT/classes" "$OUT/base/manifest" "$OUT/base/dex" "$OUT/proto"

# resources in protobuf format (what bundles need)
"$BT/aapt2" compile --dir app/src/main/res -o "$OUT/res.zip"
ASSETS=""
[ -d app/src/main/assets ] && ASSETS="-A app/src/main/assets"
"$BT/aapt2" link --proto-format -o "$OUT/proto.apk" -I "$JAR" $ASSETS \
  --manifest app/src/main/AndroidManifest.xml "$OUT/res.zip"

javac -encoding UTF-8 --release 11 -nowarn -classpath "$JAR" -d "$OUT/classes" $(find app/src/main/java -name '*.java')
"$BT/d8" --release --min-api 24 --lib "$JAR" --output "$OUT/base/dex" $(find "$OUT/classes" -name '*.class')

# lay the module out as bundletool expects: manifest/, dex/, res/, assets/, resources.pb
(cd "$OUT/proto" && unzip -q ../proto.apk)
mv "$OUT/proto/AndroidManifest.xml" "$OUT/base/manifest/"
mv "$OUT/proto/resources.pb" "$OUT/base/"
[ -d "$OUT/proto/res" ] && mv "$OUT/proto/res" "$OUT/base/"
[ -d "$OUT/proto/assets" ] && mv "$OUT/proto/assets" "$OUT/base/"
(cd "$OUT/base" && zip -q -r -X ../base.zip .)

bundletool build-bundle --modules="$OUT/base.zip" --output="$AAB"
bundletool validate --bundle="$AAB" >/dev/null

if [ -f "$KS" ]; then
  if [ -n "$KS_PASS" ]; then
    jarsigner -sigalg SHA256withRSA -digestalg SHA-256 -keystore "$KS" -storepass:env KS_PASS "$AAB" upload >/dev/null
  else
    jarsigner -sigalg SHA256withRSA -digestalg SHA-256 -keystore "$KS" "$AAB" upload
  fi
  jarsigner -verify "$AAB" >/dev/null && echo "signed with $KS"
else
  echo "WARNING: $KS not found, bundle is UNSIGNED (Play rejects it). Create the upload key with:" >&2
  echo "  keytool -genkeypair -v -keystore $KS -alias upload -keyalg RSA -keysize 2048 -validity 10000" >&2
fi
ls -l "$AAB"
