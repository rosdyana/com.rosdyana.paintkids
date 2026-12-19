package com.pemudajawa.paintkids;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.SweepGradient;
import android.os.Build;
import android.os.SystemClock;
import android.view.Display;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowInsets;

import java.util.Random;

/**
 * The whole UI: a finger-paint canvas plus a palette strip along the short edge.
 * Strokes are drawn incrementally into an offscreen Bitmap; only overlays (stamp pops,
 * twinkles, the wipe, the hold ring) animate. No text anywhere.
 */
final class PaintView extends View {
    static final int PAPER = 0xFFFFFDF7;
    static final int[] COLORS = {0xFFE53935, 0xFFFB8C00, 0xFFFDD835, 0xFF43A047, 0xFF1E88E5,
                                 0xFF8E24AA, 0xFFEC407A, 0xFF6D4C41};
    static final int RAINBOW = 8, GLITTER = 9;
    private static final int GLITTER_BASE = 0xFFB39DDB;
    private static final int[] GLITTER_DOTS = {0xFFFFC107, 0xFFFFFFFF, 0xFFFF4081, 0xFF18FFFF, 0xFF7C4DFF, 0xFFFFEB3B};
    private static final int[] BUBBLES = {0xFFB3E5FC, 0xFFFFCDD2, 0xFFFFF9C4, 0xFFC8E6C9, 0xFFE1BEE7};
    private static final int INK_DARK = 0xFF37474F;
    private static final long SELECT_MS = 320, WIPE_MS = 650, SHIMMER_MS = 1500;
    private static final int MAXPTR = 12, MAXS = 24, MAXT = 200;
    private static final int K_FREE = 0, K_DRAW = 1, K_UI = 2, K_CLEAR = 3;

    /** The picture survives the Activity being recreated (same process); holds no Context. */
    private static Bitmap sPic;
    private static int sRot;

    private final Mixer mixer;
    private final float dp;
    private final Random rnd = new Random();
    private final Layout lay = new Layout();
    private final HoldClear hold = new HoldClear();
    private int insL, insT, insR, insB;

    // picture
    private Bitmap pic;
    private Canvas pc;
    private int picRot;
    private float width, shortSide;

    // tool state
    private int sel = 0;
    private long selAt = -10000, stampBtnAt = -10000, lastTouchAt = -10000;
    private boolean stampMode;
    private int nextShape = Stamps.STAR;
    private float rainbowHue = 0;

    // pointers (slot arrays, looked up by pointer id)
    private final int[] pid = new int[MAXPTR], pkind = new int[MAXPTR];
    private final float[] lastX = new float[MAXPTR], lastY = new float[MAXPTR], midX = new float[MAXPTR], midY = new float[MAXPTR];
    private final float[] dist = new float[MAXPTR], hue0 = new float[MAXPTR], sparkleAcc = new float[MAXPTR];
    private final int[] ptool = new int[MAXPTR];
    private int clearOwner = -1;

    // pending stamps (popping, committed when the animation ends)
    private final float[] sx = new float[MAXS], sy = new float[MAXS], sr = new float[MAXS], srot = new float[MAXS];
    private final int[] sshape = new int[MAXS], scol = new int[MAXS];
    private final long[] st0 = new long[MAXS];
    private final boolean[] son = new boolean[MAXS];

    // twinkles (overlay only)
    private final float[] tx = new float[MAXT], ty = new float[MAXT], tsz = new float[MAXT];
    private final long[] tt0 = new long[MAXT], tlife = new long[MAXT];
    private final int[] tcol = new int[MAXT];
    private final boolean[] ton = new boolean[MAXT];

    // wipe
    private long wipeStart = -1;
    private float wipeDone;

    // drawing helpers (preallocated)
    private final Paint brush = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint starP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rainbowP = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path seg = new Path();
    private final float[] q = new float[6], pt = new float[2];
    private final RectF tmp = new RectF();
    private final Matrix mat = new Matrix();
    private final Path[] shapes = new Path[Stamps.COUNT];
    private final Path twinkle = new Path();
    private final Path trash = new Path();

    PaintView(Context c, Mixer m) {
        super(c);
        mixer = m;
        dp = c.getResources().getDisplayMetrics().density;
        for (int i = 0; i < MAXPTR; i++) pid[i] = -1;
        brush.setStyle(Paint.Style.STROKE);
        brush.setStrokeCap(Paint.Cap.ROUND);
        brush.setStrokeJoin(Paint.Join.ROUND);
        fill.setStyle(Paint.Style.FILL);
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeCap(Paint.Cap.ROUND);
        starP.setStyle(Paint.Style.FILL_AND_STROKE);
        starP.setStrokeJoin(Paint.Join.ROUND);
        starP.setStrokeWidth(0.14f); // unit space: rounds the star's points
        rainbowP.setStyle(Paint.Style.FILL);
        buildShapes();
        setKeepScreenOn(true);
        setHapticFeedbackEnabled(true);
    }

    // ================= shapes (unit space, roughly -1..1) =================

    private static void poly(Path p, float[] v) {
        p.moveTo(v[0], v[1]);
        for (int k = 2; k < v.length; k += 2) p.lineTo(v[k], v[k + 1]);
        p.close();
    }

    private void oval(Path p, Path.Op op, float cx, float cy, float rx, float ry) {
        Path o = new Path();
        tmp.set(cx - rx, cy - ry, cx + rx, cy + ry);
        o.addOval(tmp, Path.Direction.CW);
        p.op(o, op);
    }

    private void buildShapes() {
        final Path.Op U = Path.Op.UNION, D = Path.Op.DIFFERENCE;
        Path star = new Path();
        poly(star, Stamps.star(5, 0.92f, 0.42f));
        star.offset(0, 0.06f);
        shapes[Stamps.STAR] = star;

        Path heart = new Path();
        heart.moveTo(0, 0.85f);
        heart.cubicTo(-1.25f, 0.05f, -0.85f, -0.95f, 0, -0.35f);
        heart.cubicTo(0.85f, -0.95f, 1.25f, 0.05f, 0, 0.85f);
        heart.close();
        shapes[Stamps.HEART] = heart;

        Path circle = new Path();
        circle.addCircle(0, 0, 0.85f, Path.Direction.CW);
        shapes[Stamps.CIRCLE] = circle;

        Path flower = new Path();
        float[] petals = Stamps.ring(5, 0.52f, 0);
        for (int k = 0; k < 5; k++) flower.addCircle(petals[2 * k], petals[2 * k + 1], 0.4f, Path.Direction.CW);
        flower.addCircle(0, 0, 0.45f, Path.Direction.CW);
        shapes[Stamps.FLOWER] = flower;

        Path sun = new Path();
        sun.addCircle(0, 0, 0.56f, Path.Direction.CW);
        float[] rays = Stamps.sunRays(10, 0.62f, 0.98f, 0.17f);
        for (int k = 0; k < 10; k++) {
            Path t = new Path();
            t.moveTo(rays[6 * k], rays[6 * k + 1]);
            t.lineTo(rays[6 * k + 2], rays[6 * k + 3]);
            t.lineTo(rays[6 * k + 4], rays[6 * k + 5]);
            t.close();
            sun.op(t, U);
        }
        oval(sun, D, -0.2f, -0.1f, 0.075f, 0.09f);
        oval(sun, D, 0.2f, -0.1f, 0.075f, 0.09f);
        Path smile = new Path();                      // crescent smile
        oval(smile, U, 0, 0.12f, 0.27f, 0.22f);
        oval(smile, D, 0, 0.04f, 0.3f, 0.2f);
        sun.op(smile, D);
        shapes[Stamps.SUN] = sun;

        Path bear = new Path();
        oval(bear, U, 0, 0.12f, 0.72f, 0.66f);
        oval(bear, U, -0.55f, -0.5f, 0.27f, 0.27f);
        oval(bear, U, 0.55f, -0.5f, 0.27f, 0.27f);
        oval(bear, D, -0.55f, -0.5f, 0.12f, 0.12f);
        oval(bear, D, 0.55f, -0.5f, 0.12f, 0.12f);
        oval(bear, D, -0.25f, -0.02f, 0.085f, 0.1f);
        oval(bear, D, 0.25f, -0.02f, 0.085f, 0.1f);
        oval(bear, D, 0, 0.38f, 0.32f, 0.23f);
        oval(bear, U, 0, 0.38f, 0.25f, 0.17f);
        oval(bear, D, 0, 0.32f, 0.1f, 0.065f);
        shapes[Stamps.BEAR] = bear;

        poly(twinkle, Stamps.star(4, 1, 0.28f));

        // trash can for the clear button, unit space
        trash.addRoundRect(new RectF(-0.62f, -0.62f, 0.62f, -0.44f), 0.08f, 0.08f, Path.Direction.CW);
        trash.addRoundRect(new RectF(-0.18f, -0.78f, 0.18f, -0.58f), 0.07f, 0.07f, Path.Direction.CW);
        Path body = new Path();
        body.moveTo(-0.5f, -0.36f); body.lineTo(0.5f, -0.36f); body.lineTo(0.4f, 0.74f); body.lineTo(-0.4f, 0.74f); body.close();
        for (int k = -1; k <= 1; k++) {
            Path slot = new Path();
            slot.addRoundRect(new RectF(k * 0.22f - 0.05f, -0.2f, k * 0.22f + 0.05f, 0.56f), 0.05f, 0.05f, Path.Direction.CW);
            body.op(slot, Path.Op.DIFFERENCE);
        }
        trash.op(body, Path.Op.UNION);
    }

    // ================= layout and the picture bitmap =================

    @Override
    public WindowInsets onApplyWindowInsets(WindowInsets in) {
        int l = 0, t = 0, r = 0, b = 0;
        if (Build.VERSION.SDK_INT >= 28 && in.getDisplayCutout() != null) {
            l = in.getDisplayCutout().getSafeInsetLeft();
            t = in.getDisplayCutout().getSafeInsetTop();
            r = in.getDisplayCutout().getSafeInsetRight();
            b = in.getDisplayCutout().getSafeInsetBottom();
        }
        if (l != insL || t != insT || r != insR || b != insB) {
            insL = l; insT = t; insR = r; insB = b;
            if (getWidth() > 0) { relayout(getWidth(), getHeight()); invalidate(); }
        }
        return in;
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        if (w <= 0 || h <= 0) return;
        syncPicture(w, h);
        relayout(w, h);
    }

    /**
     * Makes the picture bitmap match the view size and display rotation. When the rotation
     * changed, the old picture is turned so it stays fixed to the device like a sheet of paper
     * (scaled down to fit if the new size is not an exact swap). A 180 degree flip changes no
     * size, so this is also called on every touch-down.
     */
    private void syncPicture(int w, int h) {
        int rot = displayRotation();
        if (pic == null && sPic != null) { pic = sPic; picRot = sRot; }
        if (pic != null && pic.getWidth() == w && pic.getHeight() == h && picRot == rot) {
            if (pc == null) pc = new Canvas(pic);
        } else {
            Bitmap nb = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            Canvas nc = new Canvas(nb);
            nc.drawColor(PAPER);
            if (pic != null) {
                int pw = pic.getWidth(), ph = pic.getHeight();
                int delta = (rot - picRot) & 3;
                if (delta != 0) {
                    float[] m = Ink.rotateMap(picRot, rot, pw, ph);
                    mat.setValues(new float[]{m[0], m[1], m[2], m[3], m[4], m[5], 0, 0, 1});
                    float rw = (delta & 1) == 1 ? ph : pw, rh = (delta & 1) == 1 ? pw : ph;
                    float sc = Math.min(1f, Math.min(w / rw, h / rh));
                    if (sc < 0.999f) mat.postScale(sc, sc);
                    nc.drawBitmap(pic, mat, null);
                } else {
                    nc.drawBitmap(pic, 0, 0, null); // other size change (split screen): keep top-left
                }
            }
            pic = nb;
            pc = nc;
        }
        picRot = rot;
        sPic = pic;
        sRot = rot;
    }

    private int displayRotation() {
        Display d = getDisplay();
        return d != null ? d.getRotation() : picRot;
    }

    private void relayout(int w, int h) {
        lay.compute(w, h, insL, insT, insR, insB);
        shortSide = Math.min(w, h);
        width = Ink.brushWidth(w, h);
        brush.setStrokeWidth(width);
        int[] cols = new int[13];
        for (int k = 0; k < 13; k++) cols[k] = Ink.hsv(k * 30, 0.85f, 0.97f);
        rainbowP.setShader(new SweepGradient(lay.swX[RAINBOW], lay.swY[RAINBOW], cols, null));
    }

    // ================= touch =================

    private int slotOf(int id) {
        for (int i = 0; i < MAXPTR; i++) if (pid[i] == id) return i;
        return -1;
    }

    private int alloc(int id) {
        int s = slotOf(id);
        if (s >= 0) return s;
        for (int i = 0; i < MAXPTR; i++) if (pid[i] < 0) { pid[i] = id; pkind[i] = K_FREE; return i; }
        return -1;
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (pic == null) return true;
        long now = SystemClock.uptimeMillis();
        lastTouchAt = now;
        int a = e.getActionMasked();
        switch (a) {
            case MotionEvent.ACTION_DOWN:
                if (displayRotation() != picRot) { syncPicture(getWidth(), getHeight()); relayout(getWidth(), getHeight()); }
                // fall through
            case MotionEvent.ACTION_POINTER_DOWN: {
                int idx = e.getActionIndex();
                int s = alloc(e.getPointerId(idx));
                if (s >= 0) down(s, e.getX(idx), e.getY(idx), now);
                break;
            }
            case MotionEvent.ACTION_MOVE: {
                int hs = e.getHistorySize();
                for (int p = 0; p < e.getPointerCount(); p++) {
                    int s = slotOf(e.getPointerId(p));
                    if (s < 0) continue;
                    if (pkind[s] == K_DRAW) {
                        for (int k = 0; k < hs; k++) addPoint(s, e.getHistoricalX(p, k), e.getHistoricalY(p, k), now);
                        addPoint(s, e.getX(p), e.getY(p), now);
                    } else if (pkind[s] == K_CLEAR) {
                        float x = e.getX(p), y = e.getY(p);
                        float dx = x - lay.clearX, dy = y - lay.clearY, lim = lay.btnR * 1.8f;
                        if (dx * dx + dy * dy > lim * lim) { // slid off the button: let go
                            if (pid[s] == clearOwner) { hold.release(now); clearOwner = -1; }
                            pkind[s] = K_UI;
                        }
                    }
                }
                break;
            }
            case MotionEvent.ACTION_POINTER_UP:
            case MotionEvent.ACTION_UP: {
                int idx = e.getActionIndex();
                int s = slotOf(e.getPointerId(idx));
                if (s >= 0) up(s, e.getX(idx), e.getY(idx), now);
                if (a == MotionEvent.ACTION_UP) resetPointers(now);
                break;
            }
            case MotionEvent.ACTION_CANCEL:
                resetPointers(now);
                hold.cancel();
                break;
            default:
                break;
        }
        invalidate();
        return true;
    }

    private void down(int s, float x, float y, long now) {
        if (lay.onClear(x, y)) {
            pkind[s] = K_CLEAR;
            if (!hold.isHolding()) { hold.press(now); clearOwner = pid[s]; }
            haptic(HapticFeedbackConstants.VIRTUAL_KEY);
        } else if (lay.onStamp(x, y)) {
            pkind[s] = K_UI;
            stampMode = !stampMode;
            stampBtnAt = now;
            haptic(HapticFeedbackConstants.VIRTUAL_KEY);
        } else if (lay.swatchAt(x, y) >= 0) {
            pkind[s] = K_UI;
            sel = lay.swatchAt(x, y);
            selAt = now;
            haptic(HapticFeedbackConstants.VIRTUAL_KEY);
        } else if (lay.onPanel(x, y)) {
            pkind[s] = K_UI;                      // touches that start on the palette never paint
        } else if (stampMode) {
            pkind[s] = K_UI;
            placeStamp(x, y, now);
        } else {
            pkind[s] = K_DRAW;
            startStroke(s, x, y, now);
        }
    }

    private void up(int s, float x, float y, long now) {
        if (pkind[s] == K_DRAW) {
            addPoint(s, x, y, now);
            endStroke(s);
        } else if (pkind[s] == K_CLEAR && pid[s] == clearOwner) {
            hold.release(now);
            clearOwner = -1;
        }
        pid[s] = -1;
        pkind[s] = K_FREE;
    }

    private void resetPointers(long now) {
        for (int i = 0; i < MAXPTR; i++) { pid[i] = -1; pkind[i] = K_FREE; }
        if (clearOwner >= 0) { hold.release(now); clearOwner = -1; }
    }

    /** Called from onPause: drop touches, finish anything half-done so the picture is stable. */
    void pauseReset() {
        long now = SystemClock.uptimeMillis();
        for (int i = 0; i < MAXPTR; i++) {
            if (pkind[i] == K_DRAW) endStroke(i);
            pid[i] = -1; pkind[i] = K_FREE;
        }
        clearOwner = -1;
        hold.cancel();
        for (int i = 0; i < MAXS; i++) if (son[i]) commitStamp(i);
        if (wipeStart >= 0) { if (pc != null) pc.drawColor(PAPER); wipeStart = -1; }
        for (int i = 0; i < MAXT; i++) ton[i] = false;
        selAt = stampBtnAt = lastTouchAt = now - 10000;
    }

    private void haptic(int kind) {
        performHapticFeedback(kind);
    }

    // ================= strokes =================

    private int toolColor(int s) {
        if (ptool[s] == RAINBOW) return Ink.hsv(Ink.hueAt(hue0[s], dist[s], shortSide * Ink.HUE_CYCLE_SHORT_SIDES), 0.85f, 0.97f);
        if (ptool[s] == GLITTER) return GLITTER_BASE;
        return COLORS[ptool[s]];
    }

    private void startStroke(int s, float x, float y, long now) {
        ptool[s] = sel;
        lastX[s] = midX[s] = x;
        lastY[s] = midY[s] = y;
        dist[s] = 0;
        sparkleAcc[s] = 0;
        hue0[s] = rainbowHue;
        if (sel == RAINBOW) rainbowHue = (rainbowHue + 47) % 360;
        fill.setColor(toolColor(s));
        pc.drawCircle(x, y, width / 2, fill);
        if (ptool[s] == GLITTER) { sprinkle(x, y, 3); spawnTwinkle(x, y, now); }
    }

    private void addPoint(int s, float x, float y, long now) {
        float dx = x - lastX[s], dy = y - lastY[s];
        float step = 1.5f * dp;
        if (dx * dx + dy * dy < step * step) return;
        Ink.segment(midX[s], midY[s], lastX[s], lastY[s], x, y, q);
        float d = (float) Math.sqrt(dx * dx + dy * dy);
        brush.setColor(toolColor(s));
        seg.rewind();
        seg.moveTo(q[0], q[1]);
        seg.quadTo(q[2], q[3], q[4], q[5]);
        pc.drawPath(seg, brush);
        if (ptool[s] == GLITTER) {
            sparkleAcc[s] += d;
            float every = width * 0.35f;
            while (sparkleAcc[s] >= every) {
                sparkleAcc[s] -= every;
                Ink.quadPoint(q[0], q[1], q[2], q[3], q[4], q[5], rnd.nextFloat(), pt);
                sprinkle(pt[0], pt[1], 2);
                if (rnd.nextInt(3) == 0) spawnTwinkle(pt[0], pt[1], now);
            }
        }
        dist[s] += d;
        lastX[s] = x; lastY[s] = y;
        midX[s] = q[4]; midY[s] = q[5];
    }

    private void endStroke(int s) {
        if (midX[s] == lastX[s] && midY[s] == lastY[s]) return;
        brush.setColor(toolColor(s));
        pc.drawLine(midX[s], midY[s], lastX[s], lastY[s], brush);
    }

    /** Permanent glitter specks inside the stroke. */
    private void sprinkle(float x, float y, int n) {
        for (int k = 0; k < n; k++) {
            double ang = rnd.nextDouble() * Math.PI * 2;
            float r = rnd.nextFloat() * width * 0.48f;
            fill.setColor(GLITTER_DOTS[rnd.nextInt(GLITTER_DOTS.length)]);
            pc.drawCircle(x + (float) Math.cos(ang) * r, y + (float) Math.sin(ang) * r, (1.2f + rnd.nextFloat() * 1.8f) * dp, fill);
        }
    }

    private void spawnTwinkle(float x, float y, long now) {
        for (int i = 0; i < MAXT; i++) {
            if (!ton[i]) {
                ton[i] = true;
                tx[i] = x + (rnd.nextFloat() - 0.5f) * width;
                ty[i] = y + (rnd.nextFloat() - 0.5f) * width;
                tsz[i] = (6 + rnd.nextFloat() * 8) * dp;
                tt0[i] = now + rnd.nextInt(80);
                tlife[i] = 450 + rnd.nextInt(350);
                tcol[i] = rnd.nextInt(3) == 0 ? 0xFFFFFFFF : 0xFFFFD54F;
                return;
            }
        }
    }

    // ================= stamps =================

    private int currentColor() {
        if (sel == RAINBOW) return Ink.hsv(rainbowHue, 0.85f, 0.97f);
        if (sel == GLITTER) return 0xFFFFC107;
        return COLORS[sel];
    }

    private void placeStamp(float x, float y, long now) {
        int slot = -1;
        for (int i = 0; i < MAXS; i++) if (!son[i]) { slot = i; break; }
        if (slot < 0) { // pool full: commit the oldest
            slot = 0;
            for (int i = 1; i < MAXS; i++) if (st0[i] < st0[slot]) slot = i;
            commitStamp(slot);
        }
        son[slot] = true;
        sx[slot] = x; sy[slot] = y;
        sshape[slot] = nextShape;
        nextShape = Stamps.next(nextShape);
        scol[slot] = currentColor();
        if (sel == RAINBOW) rainbowHue = (rainbowHue + 53) % 360;
        sr[slot] = shortSide * Stamps.RADIUS_FRAC * (0.9f + rnd.nextFloat() * 0.2f);
        srot[slot] = (rnd.nextFloat() - 0.5f) * 30;
        st0[slot] = now;
        mixer.trigger(Synth.POP0 + rnd.nextInt(Synth.POPS));
        haptic(HapticFeedbackConstants.VIRTUAL_KEY);
        if (sel == GLITTER) for (int k = 0; k < 8; k++) spawnTwinkle(x + (rnd.nextFloat() - 0.5f) * sr[slot], y + (rnd.nextFloat() - 0.5f) * sr[slot], now);
    }

    private void commitStamp(int i) {
        son[i] = false;
        if (pc != null) drawStamp(pc, sshape[i], sx[i], sy[i], sr[i], srot[i], scol[i]);
    }

    private void drawStamp(Canvas c, int shape, float x, float y, float r, float rot, int col) {
        if (r <= 0.5f) return;
        c.save();
        c.translate(x, y);
        c.rotate(rot);
        c.scale(r, r);
        if (shape == Stamps.STAR) {
            starP.setColor(col);
            c.drawPath(shapes[shape], starP);
        } else {
            fill.setColor(col);
            c.drawPath(shapes[shape], fill);
        }
        if (shape == Stamps.FLOWER) {
            fill.setColor(Ink.lerp(col, 0xFFFFFFFF, 0.6f));
            c.drawCircle(0, 0, 0.27f, fill);
        } else if (shape == Stamps.CIRCLE) {
            fill.setColor(0x80FFFFFF);
            tmp.set(-0.55f, -0.6f, -0.1f, -0.3f);
            c.drawOval(tmp, fill);
        }
        c.restore();
    }

    // ================= clear =================

    private void startWipe(long now) {
        wipeStart = now;
        wipeDone = 0;
        for (int i = 0; i < MAXS; i++) son[i] = false;
        mixer.trigger(Synth.WHOOSH);
        mixer.trigger(Synth.CHIME);
        haptic(HapticFeedbackConstants.LONG_PRESS);
    }

    // ================= drawing =================

    @Override
    protected void onDraw(Canvas c) {
        if (pic == null) return;
        long now = SystemClock.uptimeMillis();
        boolean live = false;

        if (hold.update(now)) startWipe(now);

        // wipe: erase the picture behind a moving wall of bubbles
        float band = shortSide * 0.14f;
        float wipeX = -1;
        if (wipeStart >= 0) {
            live = true;
            float t = (now - wipeStart) / (float) WIPE_MS;
            float e = t >= 1 ? 1 : t * t * (3 - 2 * t);
            wipeX = e * (getWidth() + band * 2) - band;
            if (wipeX > wipeDone) {
                fill.setColor(PAPER);
                pc.drawRect(wipeDone, 0, Math.min(wipeX, getWidth()), getHeight(), fill);
                wipeDone = wipeX;
            }
            if (t >= 1) { pc.drawColor(PAPER); wipeStart = -1; }
            else if (rnd.nextInt(2) == 0) spawnTwinkle(wipeX + band * 0.3f, rnd.nextFloat() * getHeight(), now);
        }

        // finished pops become part of the picture before it is drawn
        for (int i = 0; i < MAXS; i++) if (son[i] && now - st0[i] >= Stamps.POP_MS) commitStamp(i);

        c.drawBitmap(pic, 0, 0, null);

        // stamps popping in
        for (int i = 0; i < MAXS; i++) {
            if (!son[i]) continue;
            live = true;
            float t = (now - st0[i]) / (float) Stamps.POP_MS;
            drawStamp(c, sshape[i], sx[i], sy[i], sr[i] * Stamps.popScale(t), srot[i], scol[i]);
        }

        if (wipeStart >= 0 && wipeX > -band) {
            int n = (int) (getHeight() / (band * 0.7f)) + 2;
            for (int k = 0; k < n; k++) {
                float yy = k * band * 0.7f;
                float wob = (float) Math.sin(k * 1.7 + now * 0.02) * band * 0.15f;
                fill.setColor(BUBBLES[k % BUBBLES.length]);
                c.drawCircle(wipeX + wob, yy, band * (0.45f + 0.1f * (float) Math.sin(k * 2.3 + now * 0.015)), fill);
            }
        }

        // twinkles
        for (int i = 0; i < MAXT; i++) {
            if (!ton[i]) continue;
            long e = now - tt0[i];
            if (e > tlife[i]) { ton[i] = false; continue; }
            live = true;
            if (e < 0) continue;
            float t = e / (float) tlife[i];
            float s = tsz[i] * (float) Math.sin(Math.PI * t);
            c.save();
            c.translate(tx[i], ty[i]);
            c.rotate(t * 90);
            c.scale(s, s);
            fill.setColor(tcol[i]);
            c.drawPath(twinkle, fill);
            c.restore();
        }

        live |= drawPalette(c, now);
        if (live) postInvalidateOnAnimation();
    }

    private boolean drawPalette(Canvas c, long now) {
        boolean live = false;
        float rad = lay.cell * 0.45f;
        float[] p = lay.panel;
        // soft shadow then the panel, rounded only on the canvas side
        fill.setColor(0x1F000000);
        if (lay.portrait) tmp.set(p[0], p[1] - 3 * dp, p[2], p[3] + rad);
        else tmp.set(p[0] - rad, p[1], p[2] + 3 * dp, p[3]);
        c.drawRoundRect(tmp, rad, rad, fill);
        fill.setColor(0xFFF2ECE4);
        if (lay.portrait) tmp.set(p[0], p[1], p[2], p[3] + rad);
        else tmp.set(p[0] - rad, p[1], p[2], p[3]);
        c.drawRoundRect(tmp, rad, rad, fill);

        // swatches
        for (int i = 0; i < Layout.SWATCHES; i++) {
            float r = lay.swR;
            if (i == sel) {
                float e = (now - selAt) / (float) SELECT_MS;
                float bounce = e < 1 ? (float) (Math.exp(-e * 4) * Math.sin(e * 14)) * 0.12f : 0;
                if (e < 1) live = true;
                r *= 1.2f + bounce;
            }
            float x = lay.swX[i], y = lay.swY[i];
            fill.setColor(0x26000000);
            c.drawCircle(x, y + 2 * dp, r, fill);
            if (i == RAINBOW) {
                c.drawCircle(x, y, r, rainbowP);
            } else if (i == GLITTER) {
                boolean shimmering = i == sel && now - Math.max(selAt, lastTouchAt) < SHIMMER_MS;
                fill.setColor(0xFF4527A0);
                c.drawCircle(x, y, r, fill);
                for (int k = 0; k < 5; k++) {
                    float tw = shimmering ? (float) (0.6 + 0.4 * Math.sin(now * 0.004 + k * 1.3)) : 1;
                    float gx = x + r * 0.5f * (float) Math.cos(k * 1.26 + 0.4), gy = y + r * 0.5f * (float) Math.sin(k * 1.26 + 0.4);
                    if (k == 4) { gx = x; gy = y; }
                    c.save();
                    c.translate(gx, gy);
                    float sc = r * (k == 4 ? 0.42f : 0.24f) * (i == sel ? tw : 1);
                    c.scale(sc, sc);
                    fill.setColor(k % 2 == 0 ? 0xFFFFD54F : 0xFFFFFFFF);
                    c.drawPath(twinkle, fill);
                    c.restore();
                }
                if (i == sel && now - Math.max(selAt, lastTouchAt) < SHIMMER_MS) live = true;
            } else {
                fill.setColor(COLORS[i]);
                c.drawCircle(x, y, r, fill);
            }
            ring.setColor(0xFFFFFFFF);
            ring.setStrokeWidth(r * 0.12f);
            c.drawCircle(x, y, r, ring);
            if (i == sel) {
                ring.setColor(INK_DARK);
                ring.setStrokeWidth(3.5f * dp);
                c.drawCircle(x, y, r + 5 * dp, ring);
            }
        }

        // stamp toggle: shows the next stamp shape in the current colour
        float bx = lay.stampX, by = lay.stampY, br = lay.btnR;
        float e = (now - stampBtnAt) / (float) SELECT_MS;
        if (e < 1) { live = true; br *= 1 + (float) (Math.exp(-e * 4) * Math.sin(e * 14)) * 0.1f; }
        fill.setColor(0x26000000);
        c.drawCircle(bx, by + 2 * dp, br, fill);
        fill.setColor(stampMode ? INK_DARK : 0xFFFFFFFF);
        c.drawCircle(bx, by, br, fill);
        if (stampMode) {
            ring.setColor(currentColor());
            ring.setStrokeWidth(br * 0.1f);
            c.drawCircle(bx, by, br * 0.92f, ring);
        }
        drawStamp(c, nextShape, bx, by, br * (stampMode ? 0.58f : 0.5f), 0, currentColor());

        // clear: trash can with a ring that fills while held
        float cx = lay.clearX, cy = lay.clearY, cr = lay.btnR;
        float prog = hold.progress(now);
        if (hold.isAnimating(now)) live = true;
        fill.setColor(0x26000000);
        c.drawCircle(cx, cy + 2 * dp, cr, fill);
        fill.setColor(prog > 0 ? Ink.lerp(0xFFFFFFFF, 0xFFFFE0B2, prog) : 0xFFFFFFFF);
        c.drawCircle(cx, cy, cr, fill);
        c.save();
        c.translate(cx, cy);
        float ts = cr * 0.55f * (1 + 0.08f * prog);
        c.scale(ts, ts);
        fill.setColor(0xFF78909C);
        c.drawPath(trash, fill);
        c.restore();
        if (prog > 0) {
            float rw = cr * 0.16f;
            tmp.set(cx - cr + rw / 2, cy - cr + rw / 2, cx + cr - rw / 2, cy + cr - rw / 2);
            ring.setStrokeWidth(rw);
            ring.setColor(0x33FF7043);
            c.drawOval(tmp, ring);
            ring.setColor(0xFFFF7043);
            c.drawArc(tmp, -90, 360 * prog, false, ring);
        }
        return live;
    }
}
