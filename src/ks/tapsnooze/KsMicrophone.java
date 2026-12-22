// SPDX-License-Identifier: Apache-2.0
package ks.tapsnooze;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import me.jxl.kiosk.plugins.MicrophoneFrame;
import me.jxl.kiosk.plugins.PluginHost;

/**
 * Kiosk Satellite's shared microphone stream (capability "microphone", KS 2026.12.28): 16 kHz mono after its echo
 * cancellation, noise suppression and gain. Measured on an Echo Show 5 on 2026-12-21, it holds a ringing alarm about
 * 31 dB lower than the Android microphone, while taps come through unchanged.
 *
 * Two things from that measurement are handled here. The stream starts with silence and a click in its first half
 * second, which the detector would take for a tap, so the first {@link #SETTLE_MS} are dropped. Frames can go missing
 * (4 of 1200 in that test); missing frames are not filled with silence, because the jump from silence back to the
 * alarm would look like an onset. The detector simply sees the next frame, and {@link #gaps()} counts them.
 */
final class KsMicrophone implements Microphone {
    static final long SETTLE_MS = 1000;
    /** read() returns 0 after this long without a frame, so the caller can notice a paused stream. */
    static final long POLL_MS = 100;

    private final PluginHost host;
    private final LinkedBlockingQueue<short[]> frames = new LinkedBlockingQueue<short[]>(64);
    private volatile String closedReason;
    private volatile boolean open;
    private boolean claimed;
    private volatile long gaps;
    private volatile long lastFrameNanos;
    private long firstNs = -1;
    private long expectedNs = -1;
    private short[] pending;
    private int pendingAt;

    KsMicrophone(PluginHost host) {
        this.host = host;
    }

    @Override
    public String open(String source) {
        Map<String, Object> options = new HashMap<String, Object>();
        // Hold the capture open for the plugin even where Voice Satellite is off.
        options.put("passive", false);
        try {
            open = true;
            claimed = true;
            host.openMicrophone(options, new PluginHost.MicrophoneListener() {
                @Override
                public void onFrame(MicrophoneFrame frame) {
                    accept(frame.timestampNanos(), frame.samples());
                }

                @Override
                public void onClosed(String reason) {
                    closedReason = reason;
                    open = false;
                }
            });
        } catch (RuntimeException e) {
            open = false;
            claimed = false;
            return String.valueOf(e.getMessage());
        }
        return null;
    }

    /** One frame from the microphone thread. Never blocks: when the reader falls behind, the frame is dropped. */
    void accept(long timestampNanos, short[] samples) {
        if (!open || samples.length == 0) return;
        lastFrameNanos = System.nanoTime();
        if (firstNs < 0) firstNs = timestampNanos;
        long frameNs = samples.length * 1000000000L / RATE;
        boolean missing = expectedNs >= 0 && timestampNanos - expectedNs > frameNs / 2;
        expectedNs = timestampNanos + frameNs;
        if (timestampNanos - firstNs < SETTLE_MS * 1000000L) return;
        if (missing) gaps++;
        if (!frames.offer(samples)) gaps++;
    }

    @Override
    public int read(short[] buffer) {
        if (pending == null) {
            String reason = closedReason;
            if (reason != null && frames.isEmpty()) return -1;
            try {
                pending = frames.poll(POLL_MS, TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return 0;
            }
            pendingAt = 0;
            if (pending == null) return 0;
        }
        int n = Math.min(buffer.length, pending.length - pendingAt);
        System.arraycopy(pending, pendingAt, buffer, 0, n);
        pendingAt += n;
        if (pendingAt >= pending.length) pending = null;
        return n;
    }

    /** Why Kiosk Satellite closed the stream, or null while it is open. */
    String closedReason() {
        return closedReason;
    }

    /** Frames missing from the stream so far, after the settling time. */
    long gaps() {
        return gaps;
    }

    /** System.nanoTime of the last frame, or 0 before the first. */
    long lastFrameNanos() {
        return lastFrameNanos;
    }

    @Override
    public void close() {
        open = false;
        if (!claimed) return;
        claimed = false;
        try {
            host.closeMicrophone();
        } catch (RuntimeException ignored) {
            // Already closed, or the session ended.
        }
    }
}
