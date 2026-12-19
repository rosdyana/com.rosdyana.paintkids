package com.pemudajawa.paintkids;

/**
 * Press-and-hold state machine for the clear button (pure Java).
 * press -> progress fills over HOLD_MS -> update() returns true exactly once -> stays fired
 * until release. Releasing early drains the ring back to empty over DRAIN_MS.
 */
public final class HoldClear {
    public static final long HOLD_MS = 1000;
    public static final long DRAIN_MS = 250;

    private boolean holding, fired;
    private long pressAt;
    private long releaseAt = Long.MIN_VALUE / 4;
    private float releaseProgress;

    public void press(long now) {
        if (holding) return;
        holding = true;
        fired = false;
        // resume from what is left of a draining ring so quick re-taps do not restart from zero
        float left = drainLeft(now);
        pressAt = now - (long) (left * HOLD_MS);
    }

    public void release(long now) {
        if (!holding) return;
        releaseProgress = fired ? 0 : rawProgress(now);
        releaseAt = now;
        holding = false;
        fired = false;
    }

    /** Hard reset (touch cancel, pause). */
    public void cancel() {
        holding = false;
        fired = false;
        releaseProgress = 0;
    }

    /** Returns true exactly once, at the moment the hold reaches HOLD_MS. */
    public boolean update(long now) {
        if (holding && !fired && now - pressAt >= HOLD_MS) {
            fired = true;
            return true;
        }
        return false;
    }

    public boolean isHolding() { return holding; }
    public boolean hasFired() { return fired; }

    /** Ring fill to draw, 0..1. */
    public float progress(long now) {
        if (holding) return fired ? 1 : rawProgress(now);
        return drainLeft(now);
    }

    /** True while the ring needs redrawing. */
    public boolean isAnimating(long now) {
        return holding || drainLeft(now) > 0;
    }

    private float rawProgress(long now) {
        float p = (now - pressAt) / (float) HOLD_MS;
        return p < 0 ? 0 : Math.min(1, p);
    }

    private float drainLeft(long now) {
        if (releaseProgress <= 0) return 0;
        float d = (now - releaseAt) / (float) DRAIN_MS;
        float v = releaseProgress * (1 - d);
        return v < 0 ? 0 : v;
    }
}
