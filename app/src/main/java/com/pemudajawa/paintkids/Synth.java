package com.pemudajawa.paintkids;

import java.util.Random;

/** Pure-Java PCM generators (mono, 44.1 kHz). No android.* imports so it runs on a plain JVM. */
public final class Synth {
    public static final int SR = 44100;
    /** 0-2 stamp pops (three pitches), 3 clear chime, 4 clear whoosh. */
    public static final int POP0 = 0, POPS = 3, CHIME = 3, WHOOSH = 4, COUNT = 5;
    /** Peak of every rendered sound, as a fraction of full scale (about -3 dB). */
    public static final double PEAK = 0.70;
    /** Chime arpeggio: C6 E6 G6 C7 (C major, always cheerful). */
    public static final double[] CHIME_HZ = {1046.50, 1318.51, 1567.98, 2093.00};
    public static final double[] POP_PITCH = {1.0, 1.19, 1.41};

    private Synth() {}

    public static short[][] renderAll() {
        short[][] s = new short[COUNT][];
        for (int i = 0; i < POPS; i++) s[POP0 + i] = pop(POP_PITCH[i]);
        s[CHIME] = chime();
        s[WHOOSH] = whoosh();
        return s;
    }

    /** Adds src[srcPos .. srcPos+n) into acc[0 .. n). */
    public static void mixInto(int[] acc, short[] src, int srcPos, int n) {
        for (int i = 0; i < n; i++) acc[i] += src[srcPos + i];
    }

    public static short clip(int v) {
        if (v > 32767) return 32767;
        if (v < -32768) return -32768;
        return (short) v;
    }

    /** Soft bubble pop: a sine whose pitch drops fast, with a short attack so it never clicks. */
    static short[] pop(double pitch) {
        int n = (int) (0.14 * SR);
        double[] x = new double[n];
        double ph = 0;
        for (int i = 0; i < n; i++) {
            double t = (double) i / SR;
            double f = pitch * (260 + 520 * Math.exp(-t * 38));
            ph += 2 * Math.PI * f / SR;
            double env = Math.min(1, t / 0.002) * Math.exp(-t * 30);
            x[i] = (Math.sin(ph) + 0.25 * Math.sin(2 * ph)) * env * fadeTail(i, n);
        }
        return norm(x);
    }

    /** Four bell-like notes rising, 75 ms apart, each with a soft inharmonic partial. */
    static short[] chime() {
        int n = (int) (1.1 * SR);
        double[] x = new double[n];
        for (int k = 0; k < CHIME_HZ.length; k++) {
            double f = CHIME_HZ[k];
            int start = (int) (k * 0.075 * SR);
            for (int i = start; i < n; i++) {
                double t = (double) (i - start) / SR;
                double env = Math.min(1, t / 0.004) * Math.exp(-t * 5.5);
                double w = 2 * Math.PI * f * t;
                x[i] += (Math.sin(w) + 0.3 * Math.sin(2.76 * w) * Math.exp(-t * 9)) * env * 0.6;
            }
        }
        for (int i = 0; i < n; i++) x[i] *= fadeTail(i, n);
        return norm(x);
    }

    /** Soft wipe: low-passed noise with a cutoff that sweeps up then down. */
    static short[] whoosh() {
        int n = (int) (0.55 * SR);
        double[] x = new double[n];
        Random r = new Random(5);
        double lp1 = 0, lp2 = 0;
        for (int i = 0; i < n; i++) {
            double t = (double) i / n;
            double sweep = Math.sin(Math.PI * t);                // 0 -> 1 -> 0
            double a = 0.02 + 0.25 * sweep * sweep;              // one-pole coefficient
            double w = r.nextDouble() * 2 - 1;
            lp1 += a * (w - lp1);
            lp2 += a * (lp1 - lp2);
            x[i] = lp2 * sweep * fadeTail(i, n);
        }
        return norm(x);
    }

    private static double fadeTail(int i, int n) {
        int f = 64;
        return i > n - f ? (double) (n - i) / f : 1;
    }

    private static short[] norm(double[] x) {
        double max = 0;
        for (double v : x) max = Math.max(max, Math.abs(v));
        double g = max > 0 ? PEAK * 32767 / max : 0;
        short[] s = new short[x.length];
        for (int i = 0; i < x.length; i++) s[i] = (short) Math.round(x[i] * g);
        return s;
    }
}
