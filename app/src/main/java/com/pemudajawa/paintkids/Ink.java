package com.pemudajawa.paintkids;

/**
 * Pure stroke math (no android.* imports so tools/test.sh runs it on a plain JVM):
 * quadratic midpoint smoothing, brush width, rainbow hue cycling, HSV to ARGB,
 * and the device-fixed rotation mapping used to keep the picture when the screen rotates.
 */
public final class Ink {
    private Ink() {}

    /** Brush width as a fraction of the short side of the view. */
    public static final float WIDTH_FRAC = 0.035f;
    /** Rainbow: one full trip round the colour wheel every this many short-sides of travel. */
    public static final float HUE_CYCLE_SHORT_SIDES = 1.6f;

    public static float brushWidth(int w, int h) {
        return Math.max(6f, Math.min(w, h) * WIDTH_FRAC);
    }

    /**
     * Midpoint quadratic smoothing. Given the previous point p (control) and the new point q,
     * the curve segment runs from the previous midpoint to mid(p, q), with p as control point.
     * Writes {startX, startY, ctrlX, ctrlY, endX, endY} into out.
     */
    public static void segment(float midX, float midY, float px, float py, float qx, float qy, float[] out) {
        out[0] = midX;
        out[1] = midY;
        out[2] = px;
        out[3] = py;
        out[4] = (px + qx) * 0.5f;
        out[5] = (py + qy) * 0.5f;
    }

    /** Point on the quadratic Bezier (a, c, b) at t in [0,1]. Writes {x, y} into out. */
    public static void quadPoint(float ax, float ay, float cx, float cy, float bx, float by, float t, float[] out) {
        float u = 1 - t;
        out[0] = u * u * ax + 2 * u * t * cx + t * t * bx;
        out[1] = u * u * ay + 2 * u * t * cy + t * t * by;
    }

    /** Hue (degrees, [0,360)) after travelling dist pixels from startHue, one cycle per cycleLen pixels. */
    public static float hueAt(float startHue, float dist, float cycleLen) {
        float h = startHue + 360f * dist / cycleLen;
        h %= 360f;
        if (h < 0) h += 360f;
        return h;
    }

    /** HSV (h in degrees, s and v in 0..1) to opaque ARGB. */
    public static int hsv(float h, float s, float v) {
        h %= 360f;
        if (h < 0) h += 360f;
        float c = v * s;
        float hp = h / 60f;
        float x = c * (1 - Math.abs(hp % 2 - 1));
        float r, g, b;
        if (hp < 1) { r = c; g = x; b = 0; }
        else if (hp < 2) { r = x; g = c; b = 0; }
        else if (hp < 3) { r = 0; g = c; b = x; }
        else if (hp < 4) { r = 0; g = x; b = c; }
        else if (hp < 5) { r = x; g = 0; b = c; }
        else { r = c; g = 0; b = x; }
        float m = v - c;
        int ri = Math.round((r + m) * 255), gi = Math.round((g + m) * 255), bi = Math.round((b + m) * 255);
        return 0xFF000000 | (ri << 16) | (gi << 8) | bi;
    }

    /** Linear blend of two ARGB colours. */
    public static int lerp(int a, int b, float t) {
        int aa = a >>> 24, ar = (a >> 16) & 255, ag = (a >> 8) & 255, ab = a & 255;
        int ba = b >>> 24, br = (b >> 16) & 255, bg = (b >> 8) & 255, bb = b & 255;
        return (Math.round(aa + (ba - aa) * t) << 24) | (Math.round(ar + (br - ar) * t) << 16)
                | (Math.round(ag + (bg - ag) * t) << 8) | Math.round(ab + (bb - ab) * t);
    }

    /**
     * Affine map from device-natural coordinates (u, v) to screen coordinates for a display
     * rotation r (0..3 = Surface.ROTATION_0..270), natural size w0 x h0. Returns
     * {a, b, c, d, e, f} with x = a*u + b*v + c, y = d*u + e*v + f.
     * ROTATION_90 means the device was turned 90 degrees counter-clockwise, so the
     * screen's top-left is the device's top-right corner.
     */
    public static float[] deviceToScreen(int r, float w0, float h0) {
        switch (r & 3) {
            case 1: return new float[]{0, 1, 0, -1, 0, w0};
            case 2: return new float[]{-1, 0, w0, 0, -1, h0};
            case 3: return new float[]{0, -1, h0, 1, 0, 0};
            default: return new float[]{1, 0, 0, 0, 1, 0};
        }
    }

    /**
     * Map from screen coordinates at rotation r1 to screen coordinates at rotation r2, so a
     * picture stays fixed to the physical device (like paper) when the phone is turned.
     * w1 x h1 is the screen size at r1. Same {a..f} layout as deviceToScreen.
     */
    public static float[] rotateMap(int r1, int r2, float w1, float h1) {
        boolean odd = (r1 & 1) == 1;
        float w0 = odd ? h1 : w1, h0 = odd ? w1 : h1;
        float[] s1 = deviceToScreen(r1, w0, h0), s2 = deviceToScreen(r2, w0, h0);
        // s1 is a rotation by a multiple of 90 degrees: its inverse linear part is the transpose
        float ia = s1[0], ib = s1[3], id = s1[1], ie = s1[4];
        float ic = -(ia * s1[2] + ib * s1[5]), iff = -(id * s1[2] + ie * s1[5]);
        // s2 after inverse(s1)
        return new float[]{
                s2[0] * ia + s2[1] * id, s2[0] * ib + s2[1] * ie, s2[0] * ic + s2[1] * iff + s2[2],
                s2[3] * ia + s2[4] * id, s2[3] * ib + s2[4] * ie, s2[3] * ic + s2[4] * iff + s2[5]};
    }

    public static float mapX(float[] m, float x, float y) { return m[0] * x + m[1] * y + m[2]; }
    public static float mapY(float[] m, float x, float y) { return m[3] * x + m[4] * y + m[5]; }
}
