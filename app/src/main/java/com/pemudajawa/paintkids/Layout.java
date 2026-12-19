package com.pemudajawa.paintkids;

/**
 * Palette layout (pure Java). The palette is a strip along a short edge of the screen:
 * the bottom in portrait, the left in landscape. Along the strip: the stamp toggle at the
 * near end, a 5 x 2 grid of swatches (8 colours, rainbow, glitter), and the clear button at
 * the far end, so colour picking never lands on clear. Everything sits inside the
 * display-cutout safe area.
 */
public final class Layout {
    public static final int SWATCHES = 10;
    /** Grid cells along the strip (5) plus two buttons of BUTTON_UNITS each. */
    static final float BUTTON_UNITS = 1.3f;
    static final float UNITS = 5 + 2 * BUTTON_UNITS;

    public boolean portrait;
    public float cell;
    /** Panel behind the palette: left, top, right, bottom. */
    public final float[] panel = new float[4];
    public final float[] swX = new float[SWATCHES], swY = new float[SWATCHES];
    public float swR;
    public float stampX, stampY, clearX, clearY, btnR;

    /** w x h is the full view, l/t/r/b the cutout safe insets. */
    public void compute(int w, int h, int l, int t, int r, int b) {
        float sw = w - l - r, sh = h - t - b;
        portrait = sh >= sw;
        float along = portrait ? sw : sh;          // strip length
        float longSide = portrait ? sh : sw;
        cell = Math.min(along / UNITS, longSide * 0.09f);
        float thick = 2 * cell;                    // two rows of swatches
        float pad = cell * 0.2f;
        swR = cell * 0.38f;
        btnR = Math.min(cell * BUTTON_UNITS * 0.42f, thick * 0.42f);
        float used = cell * (5 + 2 * BUTTON_UNITS);
        float start = (along - used) / 2;          // centre along the strip
        // positions in strip space: a = along the strip, c = across (0 at screen edge side)
        float gridA0 = start + cell * BUTTON_UNITS;
        float midC = pad + thick / 2;
        for (int i = 0; i < SWATCHES; i++) {
            int col = i % 5, row = i / 5;
            float a = gridA0 + cell * (col + 0.5f);
            float c = pad + cell * (row + 0.5f);
            put(i, a, c, w, h, l, t, b);
        }
        float sA = start + cell * BUTTON_UNITS / 2, cA = start + used - cell * BUTTON_UNITS / 2;
        if (portrait) {
            float y = h - b - midC;
            stampX = l + sA; stampY = y;
            clearX = l + cA; clearY = y;
            panel[0] = 0; panel[1] = h - b - thick - 2 * pad; panel[2] = w; panel[3] = h;
        } else {
            float x = l + midC;
            stampX = x; stampY = t + sA;
            clearX = x; clearY = t + cA;
            panel[0] = 0; panel[1] = 0; panel[2] = l + thick + 2 * pad; panel[3] = h;
        }
    }

    private void put(int i, float a, float c, int w, int h, int l, int t, int b) {
        if (portrait) {
            // row 0 is the upper row, row 1 nearer the bottom edge
            swX[i] = l + a;
            swY[i] = h - b - (2 * cell + cell * 0.4f) + c;
        } else {
            // in landscape the grid is 2 columns x 5 rows, row 0 nearer the left edge
            swX[i] = l + c;
            swY[i] = t + a;
        }
    }

    /** Index of the swatch under (x, y), or -1. */
    public int swatchAt(float x, float y) {
        float lim = cell * 0.55f;
        int best = -1;
        float bestD = lim * lim;
        for (int i = 0; i < SWATCHES; i++) {
            float dx = x - swX[i], dy = y - swY[i], d = dx * dx + dy * dy;
            if (d <= bestD) { bestD = d; best = i; }
        }
        return best;
    }

    public boolean onStamp(float x, float y) { return near(x, y, stampX, stampY, btnR * 1.2f); }
    public boolean onClear(float x, float y) { return near(x, y, clearX, clearY, btnR * 1.2f); }

    /** True if (x, y) is on the palette panel (touches there never paint). */
    public boolean onPanel(float x, float y) {
        return x >= panel[0] && x <= panel[2] && y >= panel[1] && y <= panel[3];
    }

    private static boolean near(float x, float y, float cx, float cy, float r) {
        float dx = x - cx, dy = y - cy;
        return dx * dx + dy * dy <= r * r;
    }
}
