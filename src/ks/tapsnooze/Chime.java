// SPDX-License-Identifier: Apache-2.0
package ks.tapsnooze;

/** The built-in snooze sound: two soft falling notes. Pure Java, so its shape is tested without a device. */
final class Chime {
    static final double[] NOTES_HZ = {880, 659.25};
    static final double NOTE_MS = 260;
    static final double PEAK = 0.5;

    private Chime() {}

    static short[] samples(int rate) {
        int note = (int) Math.round(rate * NOTE_MS / 1000);
        short[] out = new short[note * NOTES_HZ.length];
        int attack = rate / 200; // 5 ms, so the start does not click
        for (int n = 0; n < NOTES_HZ.length; n++) {
            for (int i = 0; i < note; i++) {
                double t = i / (double) rate;
                double env = Math.min(1, i / (double) attack) * Math.exp(-t * 1000 / 90);
                double v = PEAK * env * (Math.sin(2 * Math.PI * NOTES_HZ[n] * t) + 0.3 * Math.sin(4 * Math.PI * NOTES_HZ[n] * t)) / 1.3;
                out[n * note + i] = (short) Math.round(v * 32767);
            }
        }
        return out;
    }
}
