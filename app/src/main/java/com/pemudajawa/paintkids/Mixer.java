package com.pemudajawa.paintkids;

import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.os.Build;
import android.os.Process;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReferenceArray;

/** One streaming AudioTrack fed by a daemon thread that sums up to 8 voices. */
final class Mixer implements Runnable {
    private static final int BLOCK = 256;
    private static final int VOICES = 8;
    private static final int RING = 64; // power of two
    private static final float GAIN = 0.8f;

    private final AtomicReferenceArray<short[]> sounds;

    Mixer(short[][] initial) {
        sounds = new AtomicReferenceArray<>(initial.length);
        for (int i = 0; i < initial.length; i++) sounds.set(i, initial[i]);
    }

    /** Publishes a sound that finished loading later (any thread). */
    void setSound(int idx, short[] pcm) {
        if (idx >= 0 && idx < sounds.length()) sounds.set(idx, pcm);
    }

    // UI thread -> audio thread trigger ring (single producer, single consumer)
    private final int[] ring = new int[RING];
    private final AtomicInteger writeIdx = new AtomicInteger();
    private int readIdx; // audio thread only

    // voices (audio thread only)
    private final int[] vSound = new int[VOICES];
    private final int[] vPos = new int[VOICES];
    private final long[] vSeq = new long[VOICES];
    private final boolean[] vOn = new boolean[VOICES];
    private long seq;

    private final int[] acc = new int[BLOCK];
    private final short[] out = new short[BLOCK];

    private volatile boolean running;
    private Thread thread;
    private AudioTrack track;

    synchronized void start() {
        if (running) return;
        int rate = Synth.SR;
        int min = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT);
        int buf = Math.max(min, BLOCK * 2 * 2);
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                track = new AudioTrack.Builder()
                        .setAudioAttributes(new AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_GAME)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                                .build())
                        .setAudioFormat(new AudioFormat.Builder()
                                .setSampleRate(rate)
                                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                                .build())
                        .setBufferSizeInBytes(buf)
                        .setTransferMode(AudioTrack.MODE_STREAM)
                        .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
                        .build();
            } else {
                track = new AudioTrack(AudioManager.STREAM_MUSIC, rate, AudioFormat.CHANNEL_OUT_MONO,
                        AudioFormat.ENCODING_PCM_16BIT, buf, AudioTrack.MODE_STREAM);
            }
            track.play();
        } catch (RuntimeException e) {
            if (track != null) { try { track.release(); } catch (RuntimeException ignored) { } }
            track = null;
            return;
        }
        // drop stale triggers and voices from before the pause
        readIdx = writeIdx.get();
        for (int i = 0; i < VOICES; i++) vOn[i] = false;
        running = true;
        thread = new Thread(this, "mixer");
        thread.setDaemon(true);
        thread.start();
    }

    synchronized void stop() {
        if (!running) return;
        running = false;
        try { thread.join(500); } catch (InterruptedException ignored) { }
        thread = null;
        try { track.pause(); track.flush(); } catch (RuntimeException ignored) { }
        track.release();
        track = null;
    }

    /** Safe from the UI thread: never blocks. */
    void trigger(int sound) {
        if (sound < 0 || sound >= sounds.length() || sounds.get(sound) == null) return;
        int w = writeIdx.get();
        ring[w & (RING - 1)] = sound;
        writeIdx.set(w + 1);
    }

    @Override
    public void run() {
        try { Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO); } catch (RuntimeException ignored) { }
        final AudioTrack t = track;
        while (running) {
            drain();
            for (int i = 0; i < BLOCK; i++) acc[i] = 0;
            for (int v = 0; v < VOICES; v++) {
                if (!vOn[v]) continue;
                short[] s = sounds.get(vSound[v]);
                if (s == null) { vOn[v] = false; continue; }
                int n = Math.min(BLOCK, s.length - vPos[v]);
                Synth.mixInto(acc, s, vPos[v], n);
                vPos[v] += n;
                if (vPos[v] >= s.length) vOn[v] = false;
            }
            for (int i = 0; i < BLOCK; i++) out[i] = Synth.clip((int) (acc[i] * GAIN));
            int off = 0;
            while (off < BLOCK && running) {
                int w = t.write(out, off, BLOCK - off);
                if (w < 0) return;
                off += w;
            }
        }
    }

    private void drain() {
        int w = writeIdx.get();
        if (w - readIdx > RING) readIdx = w - RING;
        while (readIdx != w) {
            int sound = ring[readIdx & (RING - 1)];
            readIdx++;
            int slot = -1;
            for (int v = 0; v < VOICES; v++) if (!vOn[v]) { slot = v; break; }
            if (slot < 0) { // steal oldest
                slot = 0;
                for (int v = 1; v < VOICES; v++) if (vSeq[v] < vSeq[slot]) slot = v;
            }
            vSound[slot] = sound;
            vPos[slot] = 0;
            vSeq[slot] = ++seq;
            vOn[slot] = true;
        }
    }
}
