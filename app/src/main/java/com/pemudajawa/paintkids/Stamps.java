package com.pemudajawa.paintkids;

/** Pure stamp geometry and the pop animation curve (no android.* imports). */
public final class Stamps {
    private Stamps() {}

    public static final int STAR = 0, HEART = 1, CIRCLE = 2, FLOWER = 3, SUN = 4, BEAR = 5, COUNT = 6;
    /** Pop animation length; the stamp is committed to the picture when it ends. */
    public static final long POP_MS = 380;
    /** Stamp radius as a fraction of the view's short side. */
    public static final float RADIUS_FRAC = 0.095f;

    public static int next(int shape) {
        return (shape + 1) % COUNT;
    }

    /**
     * Bouncy scale for the pop: starts at 0, overshoots to about 1.25 and settles exactly at 1.
     * t is elapsed / POP_MS, clamped to [0,1].
     */
    public static float popScale(float t) {
        if (t <= 0) return 0;
        if (t >= 1) return 1;
        // damped spring: 1 - e^(-k t) cos(w t), normalised so popScale(1) == 1
        double k = 6.5, w = 11.0;
        double raw = 1 - Math.exp(-k * t) * Math.cos(w * t);
        double end = 1 - Math.exp(-k) * Math.cos(w);
        return (float) (raw / end);
    }

    /** Star polygon (points*2 vertices, first one straight up) in unit space. Returns {x0,y0,x1,y1,...}. */
    public static float[] star(int points, float outer, float inner) {
        float[] v = new float[points * 4];
        for (int k = 0; k < points * 2; k++) {
            double a = k * Math.PI / points - Math.PI / 2;
            float r = (k & 1) == 0 ? outer : inner;
            v[2 * k] = (float) Math.cos(a) * r;
            v[2 * k + 1] = (float) Math.sin(a) * r;
        }
        return v;
    }

    /** Centres of n petals of a flower at radius r, first one straight up. Returns {x0,y0,...}. */
    public static float[] ring(int n, float r, double phase) {
        float[] v = new float[n * 2];
        for (int k = 0; k < n; k++) {
            double a = k * 2 * Math.PI / n - Math.PI / 2 + phase;
            v[2 * k] = (float) Math.cos(a) * r;
            v[2 * k + 1] = (float) Math.sin(a) * r;
        }
        return v;
    }

    /** Sun ray triangles: n rays, each {tipX,tipY, baseLX,baseLY, baseRX,baseRY}, flattened. */
    public static float[] sunRays(int n, float inner, float outer, float halfWidthRad) {
        float[] v = new float[n * 6];
        for (int k = 0; k < n; k++) {
            double a = k * 2 * Math.PI / n - Math.PI / 2;
            v[6 * k] = (float) Math.cos(a) * outer;
            v[6 * k + 1] = (float) Math.sin(a) * outer;
            v[6 * k + 2] = (float) Math.cos(a - halfWidthRad) * inner;
            v[6 * k + 3] = (float) Math.sin(a - halfWidthRad) * inner;
            v[6 * k + 4] = (float) Math.cos(a + halfWidthRad) * inner;
            v[6 * k + 5] = (float) Math.sin(a + halfWidthRad) * inner;
        }
        return v;
    }
}
