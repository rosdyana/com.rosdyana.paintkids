# Paint Kids

A finger-paint toy for toddlers on Android. The screen is a big sheet of paper; every finger paints its own smooth, thick stroke.
The palette strip has 8 colours, a **rainbow** brush (the colour cycles as you paint) and a **glitter** brush (sparkly specks plus twinkles that fade).
The **stamp** button turns taps into bouncy stamps (star, heart, circle, flower, sun, bear) with a soft pop.
The **clear** button needs a 1-second press-and-hold (a ring fills while you hold), then a chime plays and a wall of bubbles wipes the page.
There is no text in the app. Plain Java with no Gradle, no AndroidX, no libraries and no permissions; the APK is about 33 KB. All sounds are synthesized in code.

## Build / install
```
tools/test.sh                      # plain-JVM tests: stroke smoothing, hue cycling, rotation, stamps, hold-to-clear, layout, synth
tools/build.sh                     # -> build/paintkids.apk (needs build-tools 36.0.0 + platforms/android-36)
adb install -r build/paintkids.apk
adb shell am start -n com.pemudajawa.paintkids/.MainActivity
```

## Keeping a 3-year-old inside the app (screen pinning)
1. Settings > Security (or Security & privacy > More security) > **App pinning** (also called Screen pinning): turn it on.
   Also turn on **"Ask for PIN before unpinning"** (or "Lock device when unpinning") so a lucky swipe can't get out.
2. Open Paint Kids. The first time it opens, Android shows a "Pin this app?" prompt; accept it.
   (If you declined, pin it yourself: Overview > tap the app icon at the top of the card > Pin.)
3. To **unpin**:
   - Gesture navigation: **swipe up from the bottom and hold**.
   - 3-button navigation: **touch and hold Back and Overview together**.
   If you turned on "Ask for PIN before unpinning", enter the PIN.

The Back button/gesture is ignored on purpose.

## Using it
- **Colours:** tap a round swatch. The chosen one is bigger and has a dark ring. Bottom row, last two: rainbow (colour wheel) and glitter (purple with sparkles).
- **Stamp mode:** the round button at one end of the strip shows the next stamp shape. Tap it to switch between painting and stamping (it turns dark while stamping). Each tap on the paper places the next shape in the current colour.
- **Clear:** the trash-can button at the other end. Hold it for 1 second.
- The picture stays when the phone is rotated (it turns with the device, like paper), and when the app is paused and resumed. It is not saved to the gallery, because that would need a storage permission.

## Play Store release
```sh
# once: create the upload key (keep it and its password safe; back it up)
keytool -genkeypair -v -keystore ~/.android/paintkids-upload.jks -alias upload -keyalg RSA -keysize 2048 -validity 10000
# each release: bump android:versionCode in AndroidManifest.xml, then
tools/bundle.sh          # -> build/paintkids.aab, signed with the upload key (needs: brew install bundletool)
```
`KS_PASS` can hold the keystore password; if it is unset, jarsigner prompts. If the keystore is missing, the bundle is built **unsigned** and a warning is printed (Play rejects unsigned bundles).

The listing text, Play Console form answers, graphics and the privacy policy page are in [docs/store/](docs/store/).
The privacy page is served by GitHub Pages from `docs/`.

## License
Code: MIT (see LICENSE). The "Paint Kids" name and the store graphics are not licensed for reuse.
