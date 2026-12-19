import com.pemudajawa.paintkids.HoldClear;
import com.pemudajawa.paintkids.Ink;
import com.pemudajawa.paintkids.Layout;
import com.pemudajawa.paintkids.Stamps;
import com.pemudajawa.paintkids.Synth;

/** Plain-JVM tests for everything in the app that has no android.* imports. */
public class PaintKidsTest {
    static int fails = 0, passes = 0;

    static void check(boolean ok, String msg) {
        if (!ok) { System.out.println("FAIL " + msg); fails++; }
        else { passes++; if (VERBOSE) System.out.println("PASS " + msg); }
    }
    static final boolean VERBOSE = System.getenv("VERBOSE") != null;

    static boolean close(double a, double b, double eps) { return Math.abs(a - b) <= eps; }

    public static void main(String[] a) {
        synth();
        smoothing();
        hue();
        rotation();
        stamps();
        hold();
        layout();
        System.out.println(passes + " passed, " + fails + " failed");
        System.out.println(fails == 0 ? "ALL PASSED" : fails + " FAILED");
        System.exit(fails == 0 ? 0 : 1);
    }

    // ---------------- synth ----------------
    static void synth() {
        short[][] s = Synth.renderAll();
        check(s.length == Synth.COUNT, "renderAll gives " + Synth.COUNT + " sounds");
        for (int i = 0; i < s.length; i++) {
            int peak = 0, sat = 0;
            for (short v : s[i]) { peak = Math.max(peak, Math.abs((int) v)); if (v == 32767 || v == -32768) sat++; }
            check(s[i].length > 0, "sound " + i + " non-empty (" + s[i].length + " samples)");
            check(peak > 0.5 * 32767 && peak <= 0.71 * 32767, "sound " + i + " peak " + peak + " in (0.5, 0.71] FS");
            check(sat == 0, "sound " + i + " has no saturated samples");
            check(Math.abs(s[i][s[i].length - 1]) < 200, "sound " + i + " ends near zero (no click)");
            check(Math.abs(s[i][0]) < 200, "sound " + i + " starts near zero (no click)");
        }
        for (int i = 0; i < Synth.POPS; i++) {
            short[] p = s[Synth.POP0 + i];
            check(p.length < 0.2 * Synth.SR, "pop " + i + " is short (" + p.length + ")");
            int half = p.length / 2;
            double f1 = zcHz(p, 0, half / 2), f2 = zcHz(p, half, p.length);
            check(f1 > f2, String.format("pop %d pitch falls (%.0f Hz -> %.0f Hz)", i, f1, f2));
        }
        for (int i = 1; i < Synth.POPS; i++) {
            check(zcHz(s[i], 0, 1500) > zcHz(s[i - 1], 0, 1500), "pop " + i + " higher than pop " + (i - 1));
        }
        short[] c = s[Synth.CHIME];
        check(c.length >= 0.8 * Synth.SR && c.length <= 1.2 * Synth.SR, "chime length " + c.length + " ~1 s");
        // the last note (C7) starts at 225 ms; energy there should rise relative to just before
        check(rms(c, (int) (0.23 * Synth.SR), 2000) > 0.3 * rms(c, (int) (0.01 * Synth.SR), 2000), "chime has later notes");
        check(rms(c, c.length - 3000, 3000) < 0.2 * rms(c, 0, 8000), "chime decays");
        short[] w = s[Synth.WHOOSH];
        check(rms(w, w.length / 2 - 2000, 4000) > 2 * rms(w, 0, 2000), "whoosh swells in the middle");

        // clear plays chime + whoosh together through the mixer (gain 0.8): must not clip
        int sum = 0;
        for (int i = 0; i < Math.max(c.length, w.length); i++) {
            int v = (i < c.length ? c[i] : 0) + (i < w.length ? w[i] : 0);
            sum = Math.max(sum, Math.abs((int) (v * 0.8)));
        }
        check(sum <= 32767, "chime + whoosh through mixer gain 0.8 peaks at " + sum + " <= 32767");

        int[] acc = new int[3];
        Synth.mixInto(acc, new short[]{30000, -30000, 5}, 0, 3);
        Synth.mixInto(acc, new short[]{1, 30000, -30000, 7}, 1, 3);
        check(acc[0] == 60000 && acc[1] == -60000 && acc[2] == 12, "mixInto sums at offset");
        check(Synth.clip(60000) == 32767 && Synth.clip(-60000) == -32768 && Synth.clip(-5) == -5, "clip");
    }

    static double zcHz(short[] x, int from, int to) {
        int zc = 0;
        for (int i = from + 1; i < to; i++) if ((x[i - 1] < 0) != (x[i] < 0)) zc++;
        return zc / 2.0 / ((to - from) / (double) Synth.SR);
    }

    static double rms(short[] x, int from, int n) {
        double e = 0;
        for (int i = from; i < from + n; i++) e += (double) x[i] * x[i];
        return Math.sqrt(e / n);
    }

    // ---------------- stroke smoothing ----------------
    static void smoothing() {
        float[] seg = new float[6];
        Ink.segment(0, 0, 10, 0, 20, 10, seg);
        check(seg[0] == 0 && seg[1] == 0, "segment starts at previous midpoint");
        check(seg[2] == 10 && seg[3] == 0, "segment control is the previous raw point");
        check(seg[4] == 15 && seg[5] == 5, "segment ends at midpoint of previous and new point");

        // consecutive segments join: end of one is start of the next, and tangents match (C1)
        float[] pts = {0, 0, 30, 5, 60, 40, 70, 90, 40, 120, 0, 110};
        float mx = pts[0], my = pts[1];
        float prevEndTx = Float.NaN, prevEndTy = Float.NaN;
        boolean joined = true, smooth = true;
        float[] last = null;
        for (int i = 2; i + 3 < pts.length; i += 2) {
            Ink.segment(mx, my, pts[i], pts[i + 1], pts[i + 2], pts[i + 3], seg);
            if (last != null && (last[4] != seg[0] || last[5] != seg[1])) joined = false;
            float stx = seg[2] - seg[0], sty = seg[3] - seg[1];   // start tangent
            if (!Float.isNaN(prevEndTx)) {
                double cross = prevEndTx * sty - prevEndTy * stx;
                double dot = prevEndTx * stx + prevEndTy * sty;
                if (Math.abs(cross) > 1e-3 * Math.hypot(stx, sty) * Math.hypot(prevEndTx, prevEndTy) || dot <= 0) smooth = false;
            }
            prevEndTx = seg[4] - seg[2]; prevEndTy = seg[5] - seg[3];
            last = seg.clone();
            mx = seg[4]; my = seg[5];
        }
        check(joined, "smoothed segments are continuous");
        check(smooth, "smoothed segments have matching tangents at joins");

        float[] p = new float[2];
        Ink.quadPoint(0, 0, 10, 0, 20, 10, 0, p);
        check(p[0] == 0 && p[1] == 0, "quadPoint t=0 is start");
        Ink.quadPoint(0, 0, 10, 0, 20, 10, 1, p);
        check(p[0] == 20 && p[1] == 10, "quadPoint t=1 is end");
        Ink.quadPoint(0, 0, 10, 0, 20, 10, 0.5f, p);
        check(close(p[0], 10, 1e-4) && close(p[1], 2.5, 1e-4), "quadPoint t=0.5");

        check(close(Ink.brushWidth(1080, 2400), 1080 * 0.035, 0.01), "brush width 3.5% of short side (portrait)");
        check(close(Ink.brushWidth(2400, 1080), 1080 * 0.035, 0.01), "brush width 3.5% of short side (landscape)");
        check(Ink.brushWidth(100, 100) >= 6, "brush width has a floor");
    }

    // ---------------- rainbow hue ----------------
    static void hue() {
        check(Ink.hueAt(0, 0, 100) == 0, "hue starts at start hue");
        check(close(Ink.hueAt(0, 50, 100), 180, 1e-3), "half a cycle is 180 degrees");
        check(close(Ink.hueAt(300, 100, 400), 30, 1e-3), "hue wraps past 360");
        check(close(Ink.hueAt(10, 1000, 100), 10, 1e-2), "ten whole cycles return to start");
        boolean inRange = true;
        for (int d = 0; d < 5000; d += 37) { float h = Ink.hueAt(123, d, 777); if (h < 0 || h >= 360) inRange = false; }
        check(inRange, "hue always in [0,360)");
        check(Ink.hsv(0, 1, 1) == 0xFFFF0000, "hsv red");
        check(Ink.hsv(120, 1, 1) == 0xFF00FF00, "hsv green");
        check(Ink.hsv(240, 1, 1) == 0xFF0000FF, "hsv blue");
        check(Ink.hsv(60, 1, 1) == 0xFFFFFF00, "hsv yellow");
        check(Ink.hsv(360, 1, 1) == 0xFFFF0000, "hsv 360 wraps to red");
        check(Ink.hsv(-120, 1, 1) == 0xFF0000FF, "hsv negative hue wraps");
        check(Ink.hsv(77, 0, 1) == 0xFFFFFFFF, "hsv zero saturation is white");
        check(Ink.hsv(200, 0.8f, 0.9f) >>> 24 == 0xFF, "hsv opaque");
        check(Ink.lerp(0xFF000000, 0xFFFFFFFF, 0.5f) == 0xFF808080, "lerp midpoint");
        check(Ink.lerp(0xFF123456, 0xFFABCDEF, 0) == 0xFF123456 && Ink.lerp(0xFF123456, 0xFFABCDEF, 1) == 0xFFABCDEF, "lerp ends");
    }

    // ---------------- picture rotation ----------------
    static void rotation() {
        // portrait 1080x2400 at ROTATION_0 -> device turned 90 CCW (ROTATION_90), screen 2400x1080
        float[] m = Ink.rotateMap(0, 1, 1080, 2400);
        // device top-right corner (1080,0) becomes the screen's top-left
        check(close(Ink.mapX(m, 1080, 0), 0, 1e-3) && close(Ink.mapY(m, 1080, 0), 0, 1e-3), "rot 0->90: top-right becomes top-left");
        // device top-left (0,0) becomes bottom-left of the landscape screen
        check(close(Ink.mapX(m, 0, 0), 0, 1e-3) && close(Ink.mapY(m, 0, 0), 1080, 1e-3), "rot 0->90: top-left becomes bottom-left");
        check(close(Ink.mapX(m, 0, 2400), 2400, 1e-3) && close(Ink.mapY(m, 0, 2400), 1080, 1e-3), "rot 0->90: bottom-left becomes bottom-right");
        // ROTATION_270: device turned clockwise; device bottom-left becomes the screen's top-left
        float[] m3 = Ink.rotateMap(0, 3, 1080, 2400);
        check(close(Ink.mapX(m3, 0, 2400), 0, 1e-3) && close(Ink.mapY(m3, 0, 2400), 0, 1e-3), "rot 0->270: bottom-left becomes top-left");
        // every rotation pair round-trips and keeps the picture inside the new screen
        boolean ok = true, inside = true;
        for (int r1 = 0; r1 < 4; r1++) {
            for (int r2 = 0; r2 < 4; r2++) {
                float w1 = (r1 & 1) == 0 ? 1080 : 2400, h1 = (r1 & 1) == 0 ? 2400 : 1080;
                float w2 = (r2 & 1) == 0 ? 1080 : 2400, h2 = (r2 & 1) == 0 ? 2400 : 1080;
                float[] f = Ink.rotateMap(r1, r2, w1, h1), g = Ink.rotateMap(r2, r1, w2, h2);
                float[][] probes = {{0, 0}, {w1, 0}, {0, h1}, {w1, h1}, {123, 456}};
                for (float[] q : probes) {
                    float x = Ink.mapX(f, q[0], q[1]), y = Ink.mapY(f, q[0], q[1]);
                    if (x < -1e-3 || y < -1e-3 || x > w2 + 1e-3 || y > h2 + 1e-3) inside = false;
                    if (!close(Ink.mapX(g, x, y), q[0], 1e-2) || !close(Ink.mapY(g, x, y), q[1], 1e-2)) ok = false;
                }
            }
        }
        check(ok, "rotation maps round-trip for all 16 rotation pairs");
        check(inside, "rotation maps keep the picture on screen");
        float[] id = Ink.rotateMap(2, 2, 1080, 2400);
        check(id[0] == 1 && id[1] == 0 && id[2] == 0 && id[3] == 0 && id[4] == 1 && id[5] == 0, "same rotation is identity");
    }

    // ---------------- stamps ----------------
    static void stamps() {
        check(Stamps.popScale(0) == 0, "pop starts at 0");
        check(Stamps.popScale(1) == 1 && Stamps.popScale(2) == 1, "pop settles at exactly 1");
        float max = 0;
        for (int i = 0; i <= 100; i++) max = Math.max(max, Stamps.popScale(i / 100f));
        check(max > 1.1f && max < 1.4f, "pop overshoots to " + max);
        check(Stamps.popScale(0.95f) > 0.9f && Stamps.popScale(0.95f) < 1.1f, "pop nearly settled at 95%");
        int s = Stamps.STAR;
        boolean[] seen = new boolean[Stamps.COUNT];
        for (int i = 0; i < Stamps.COUNT; i++) { seen[s] = true; s = Stamps.next(s); }
        boolean all = true;
        for (boolean b : seen) all &= b;
        check(all && s == Stamps.STAR, "stamp shapes cycle through all " + Stamps.COUNT);

        float[] st = Stamps.star(5, 1, 0.45f);
        check(st.length == 20, "5-point star has 10 vertices");
        check(close(st[0], 0, 1e-6) && close(st[1], -1, 1e-6), "star first point straight up");
        boolean radii = true;
        for (int k = 0; k < 10; k++) {
            double r = Math.hypot(st[2 * k], st[2 * k + 1]);
            if (!close(r, (k & 1) == 0 ? 1 : 0.45, 1e-5)) radii = false;
        }
        check(radii, "star alternates outer/inner radius");
        float[] ring = Stamps.ring(5, 0.5f, 0);
        double sx = 0, sy = 0;
        for (int k = 0; k < 5; k++) { sx += ring[2 * k]; sy += ring[2 * k + 1]; }
        check(close(sx, 0, 1e-5) && close(sy, 0, 1e-5), "flower petals are centred");
        float[] rays = Stamps.sunRays(8, 0.6f, 1, 0.2f);
        boolean rayOk = rays.length == 48;
        for (int k = 0; k < 8 && rayOk; k++) {
            rayOk = close(Math.hypot(rays[6 * k], rays[6 * k + 1]), 1, 1e-5)
                    && close(Math.hypot(rays[6 * k + 2], rays[6 * k + 3]), 0.6, 1e-5);
        }
        check(rayOk, "sun rays reach from inner to outer radius");
        check(Stamps.RADIUS_FRAC * 1080 > 60, "stamp is big on a phone");
    }

    // ---------------- hold to clear ----------------
    static void hold() {
        HoldClear h = new HoldClear();
        check(!h.update(0) && h.progress(0) == 0 && !h.isAnimating(0), "idle does nothing");
        h.press(1000);
        check(h.isHolding(), "press starts holding");
        check(!h.update(1500) && close(h.progress(1500), 0.5, 1e-3), "half way after 500 ms");
        check(!h.update(1999), "not yet at 999 ms");
        check(h.update(2000), "fires at 1000 ms");
        check(!h.update(2100) && !h.update(5000), "fires exactly once while still held");
        check(h.progress(2500) == 1, "ring stays full after firing");
        h.release(5000);
        check(!h.isHolding() && h.progress(5000) == 0, "release after firing resets the ring");

        h.press(10000);
        h.release(10600);  // let go early at 60%
        check(close(h.progress(10600), 0.6, 1e-3), "early release keeps 60% for a moment");
        check(h.progress(10600 + HoldClear.DRAIN_MS) == 0, "ring drains to empty");
        check(h.isAnimating(10700) && !h.isAnimating(10600 + HoldClear.DRAIN_MS + 1), "animating only while draining");
        check(!h.update(20000), "an early release never fires later");

        h.press(30000);
        h.release(30400);  // 40%
        h.press(30400);    // immediate re-press resumes from 40%
        check(!h.update(30999) && h.update(31000), "re-press resumes from the draining ring");
        h.cancel();
        check(!h.isHolding() && h.progress(31000) == 0 && !h.update(40000), "cancel clears everything");

        h.press(50000);
        h.press(50900);    // a second finger on the button does not restart the timer
        check(h.update(51000), "second press while holding is ignored");
    }

    // ---------------- palette layout ----------------
    static void layout() {
        int[][] sizes = {{1080, 2400}, {2400, 1080}, {720, 1280}, {1280, 720}, {1600, 2560}, {2560, 1600}, {1080, 1080}};
        int[][] insets = {{0, 0, 0, 0}, {0, 110, 0, 0}, {110, 0, 0, 0}, {0, 0, 110, 0}};
        for (int[] sz : sizes) {
            for (int[] in : insets) {
                Layout L = new Layout();
                L.compute(sz[0], sz[1], in[0], in[1], in[2], in[3]);
                String tag = sz[0] + "x" + sz[1] + " insets " + in[0] + "," + in[1] + "," + in[2] + "," + in[3];
                float l = in[0], t = in[1], r = sz[0] - in[2], b = sz[1] - in[3];
                boolean inside = true;
                float big = 1.25f; // the selected swatch is drawn larger
                for (int i = 0; i < Layout.SWATCHES; i++) {
                    inside &= L.swX[i] - L.swR * big >= l && L.swX[i] + L.swR * big <= r
                            && L.swY[i] - L.swR * big >= t && L.swY[i] + L.swR * big <= b;
                }
                inside &= L.stampX - L.btnR >= l && L.stampX + L.btnR <= r && L.stampY - L.btnR >= t && L.stampY + L.btnR <= b;
                inside &= L.clearX - L.btnR >= l && L.clearX + L.btnR <= r && L.clearY - L.btnR >= t && L.clearY + L.btnR <= b;
                check(inside, "everything inside the safe area, " + tag);

                // no two controls overlap (selected swatch at full enlarged size)
                int n = Layout.SWATCHES + 2;
                float[] xs = new float[n], ys = new float[n], rs = new float[n];
                for (int i = 0; i < Layout.SWATCHES; i++) { xs[i] = L.swX[i]; ys[i] = L.swY[i]; rs[i] = L.swR * big; }
                xs[10] = L.stampX; ys[10] = L.stampY; rs[10] = L.btnR;
                xs[11] = L.clearX; ys[11] = L.clearY; rs[11] = L.btnR;
                boolean apart = true;
                for (int i = 0; i < n; i++) for (int j = i + 1; j < n; j++)
                    apart &= Math.hypot(xs[i] - xs[j], ys[i] - ys[j]) >= rs[i] + rs[j];
                check(apart, "no controls overlap, " + tag);

                // hit testing finds each swatch and buttons at their centres, nothing in mid-canvas
                boolean hits = true;
                for (int i = 0; i < Layout.SWATCHES; i++) hits &= L.swatchAt(L.swX[i], L.swY[i]) == i && L.onPanel(L.swX[i], L.swY[i]);
                hits &= L.onStamp(L.stampX, L.stampY) && L.onClear(L.clearX, L.clearY) && !L.onClear(L.stampX, L.stampY);
                hits &= L.swatchAt(L.clearX, L.clearY) < 0 && L.swatchAt(L.stampX, L.stampY) < 0;
                float cx = (l + r) / 2, cy = (t + b) / 2;
                if (L.portrait) cy = t + (b - t) * 0.3f; else cx = l + (r - l) * 0.7f;
                hits &= !L.onPanel(cx, cy) && L.swatchAt(cx, cy) < 0 && !L.onStamp(cx, cy) && !L.onClear(cx, cy);
                check(hits, "hit testing, " + tag);

                // palette along the short edge; clear far from the swatches' first column
                boolean edge = L.portrait ? L.panel[3] == sz[1] && L.panel[1] > sz[1] * 0.75f
                                          : L.panel[0] == 0 && L.panel[2] - in[0] < sz[0] * 0.25f;
                check(edge, "palette on the short edge (" + (L.portrait ? "bottom" : "left") + "), " + tag);
                float thick = L.portrait ? L.panel[3] - L.panel[1] : L.panel[2] - L.panel[0];
                float longSide = L.portrait ? sz[1] : sz[0];
                check(thick <= longSide * 0.22f + in[3] + in[0], "palette leaves most of the screen for painting, " + tag);
            }
        }
        Layout P = new Layout();
        P.compute(1080, 2400, 0, 0, 0, 0);
        check(P.portrait && P.cell >= 135, "phone portrait cell " + P.cell + " px (>= ~51 dp at 2.625x)");
        check(P.clearX > P.swX[4] && P.stampX < P.swX[0], "stamp and clear at opposite ends of the strip");
    }
}
