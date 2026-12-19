# Paint Kids design notes

## Shape of the code
Plain Java and the Android framework only (no Gradle, AndroidX or libraries), built by `tools/build.sh` / `tools/bundle.sh` exactly like Drum Pad Kids.
- `MainActivity`: kid-proofing (immersive, keep-screen-on, Back swallowed with `OnBackInvokedCallback` on API 33+ and an `onBackPressed` no-op, `startLockTask()` once), audio focus, mixer lifecycle.
- `PaintView`: the whole UI (picture bitmap, touch, overlays, palette).
- `Mixer`: copied from Drum Pad. One streaming low-latency AudioTrack, 8 voices, and a lock-free trigger ring that the UI thread writes to.
- Pure Java, with no `android.*` imports, all covered by `tools/test.sh` on a plain JVM:
  - `Ink`: midpoint quadratic smoothing, brush width, rainbow hue, HSV to ARGB, the rotation map.
  - `Stamps`: shape ids, pop curve, star/petal/sun-ray geometry.
  - `HoldClear`: the clear button's state machine.
  - `Layout`: palette geometry and hit testing.
  - `Synth`: the sounds.

## Painting
- Each pointer **id** gets a slot (12 max). Slots are looked up by id, never by index.
- ACTION_MOVE consumes the historical samples too, so fast strokes stay round.
- **Smoothing.** Each new raw point q, with p the previous raw point, adds one quadratic segment. The segment runs from the previous midpoint to mid(p, q), with p as the control point. Consecutive segments therefore share endpoints and tangents (C1). The tests check this.
- Each segment is drawn **once** into the offscreen ARGB_8888 picture bitmap with a round-cap, round-join stroke. Width is 3.5% of the short side, with a floor of 6 px.
- ACTION_DOWN paints a dot. UP adds a final straight piece from the last midpoint to the finger.
- Points closer than 1.5 dp are skipped.
- **Rainbow:** hue = start hue + 360 * distance / (1.6 * short side), wrapped to [0, 360), at S 0.85 / V 0.97. Each segment gets its own opaque colour, so overlapping caps blend seamlessly. Every new rainbow stroke starts 47 degrees further round the wheel.
- **Glitter:**
  - The base stroke is lilac `#B39DDB`.
  - About every 0.35 x brush width, 2 permanent specks (gold, white, pink, cyan, violet, yellow) go into the bitmap at a random point of the current curve.
  - One time in three, an overlay twinkle is added too: a 4-point star that grows and shrinks over 450 to 800 ms, from a pool of 200.
- Touches that start on the palette panel never paint. A stroke that starts on the paper may run under the panel; that part of the paper is simply covered.

## Stamps
- Stamp mode is a toggle. In stamp mode each ACTION_DOWN on the paper places the next shape in a fixed cycle: star, heart, circle (with a shine), flower (with a lighter centre), smiling sun, bear face.
- Each stamp gets the current colour, a radius of 9.5% of the short side (±10%) and a ±15 degree tilt.
- Rainbow gives a new hue per stamp. Glitter gives gold plus a burst of twinkles.
- The stamp button shows the shape that comes next.
- **Pop animation:** a damped spring, normalised to end at exactly 1.0 and overshooting to about 1.25, lasting 380 ms in a pool of 24. The stamp is drawn as an overlay while it pops, then committed into the bitmap, which happens before the frame's bitmap draw so it never flickers. If the pool is full, the oldest pop is committed early.
- Eyes, smiles and the bear's muzzle are `Path.op` DIFFERENCE cut-outs, so the picture underneath shows through.
- **Sound:** one of three synthesized pops at random pitch (1, 1.19 and 1.41 times).

## Clear
- `HoldClear` drives the clear button.
  - The ring fills over 1000 ms. `update()` fires **exactly once** per hold.
  - Letting go early drains the ring over 250 ms, and a quick re-press resumes from what is left.
  - A second finger on the button does not restart the hold. Sliding the finger away (1.8 x the button radius), ACTION_CANCEL and onPause all release or cancel it.
- When it fires:
  - The chime plays: C6 E6 G6 C7 bell notes 75 ms apart, about 1.1 s in all.
  - A soft whoosh plays: noise through a two-pole low-pass whose cutoff sweeps up and down.
  - A long-press haptic.
  - A 650 ms smoothstep wipe. A wall of pastel bubbles crosses the screen left to right, and the bitmap is painted with paper colour behind it frame by frame, with twinkles at the wave front. The page is fully cleared at the end.
- Pending stamps are dropped when the wipe starts.

## The picture survives
- The activity handles every common config change itself (`configChanges` includes orientation, screenSize, smallestScreenSize, screenLayout, uiMode, density, locale and others), so the view and its bitmap live on.
- **Rotation.** On a 90 degree turn the view gets a swapped size. A new w x h bitmap is made, and the old one is drawn into it through `Ink.rotateMap(oldRotation, newRotation)`, so the picture stays fixed to the **device** like a sheet of paper. Display rotation N means the content is rotated to compensate a physical counter-clockwise turn of N x 90 degrees, so at ROTATION_90 the screen's top-left is the device's top-right. All 16 rotation pairs are tested to round-trip and stay on screen.
  - If the new size is not an exact swap (bars, split screen), the turned picture is scaled down to fit. Size changes without a rotation keep the top-left.
  - A direct 180 degree flip produces no size or config change, so the rotation is also re-checked on every ACTION_DOWN, which turns the picture then.
  - The direction convention follows the `Display.getRotation()` docs. The tests prove the maps are self-consistent, but the direction has not been checked on a real device.
- A static `Bitmap` reference (no Context) brings the picture back if the activity is ever recreated in the same process.
- `onPause` ends strokes, commits pending stamps, finishes a running wipe and resets the hold, so nothing is left half-done.
- Nothing is saved to storage. Saving to the gallery would need a permission.

## Performance
- Strokes are rasterised once into the bitmap. A frame is one bitmap blit plus the small overlays and the palette.
- `postInvalidateOnAnimation()` runs only while something is live: a twinkle, a pop, the wipe, the hold ring, a swatch bounce, or the selected glitter swatch's shimmer (only for 1.5 s after the last touch, then it is drawn still).
- Touch moves call `invalidate()`.
- All pools and paints are preallocated. Nothing allocates per touch event except the segment `Path.rewind()`.
- The bitmap is the screen size, not a larger square, to keep the per-frame texture upload small.

## Palette layout
- The strip runs along a short edge: bottom in portrait, left in landscape. Everything sits inside the display-cutout safe insets (`onApplyWindowInsets`), so nothing is under a punch-hole camera.
- Along the strip are the stamp toggle, then a 5 x 2 grid of swatches, then the clear button. Clear is at the far end, so picking colours never lands on it.
- Row 1: red, orange, yellow, green, blue. Row 2: purple, pink, brown, rainbow, glitter.
- Sizing:
  - cell = min(strip length / 7.6, 0.09 x long side). That is about 51 dp on a 411 dp-wide phone.
  - Swatch radius is 0.38 cell, and the selected swatch is drawn 1.2x with a dark ring.
  - Button radius is 0.546 cell.
  - The strip is 2.4 cells thick, which is at most about 22% of the long side.
- Tests check the following for 7 screen sizes x 4 inset cases:
  - controls stay inside the safe area and don't overlap (selected swatch included)
  - hit testing works
  - the strip edge and thickness are as above

## Kid-proofing
- Immersive sticky fullscreen and keep-screen-on.
- Back is ignored, including predictive back on API 33+.
- `startLockTask()` runs once on the first resume (Android's own pin prompt).
- Audio focus is requested and the volume keys control media volume.
- No permissions, no network, no text.
