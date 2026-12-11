// SPDX-License-Identifier: Apache-2.0
package ks.tapsnooze;

/**
 * Turns 16-bit mono PCM into derived numbers only: the level of every 2.5 ms block, overall and in four frequency
 * bands, and a running background level. Pure Java, so it is tested without a device. No audio is kept: each block of
 * samples is reduced to a few sums and then dropped.
 *
 * Four bands, each a pair of cascaded biquads (4th order): band 0 low-pass below 150 Hz, band 1 band-pass 150 to
 * 400 Hz, band 2 band-pass 400 to 1500 Hz and band 3 high-pass above 1500 Hz. Good enough to compare sounds.
 */
final class BandMeter {
    static final double SILENCE_DB = -120;
    static final double BLOCK_MS = 2.5;
    static final int BANDS = 4;
    /** The background follows a quieter level within about 0.2 s and a louder one within about 2 s. */
    private static final double FALL_TAU_MS = 200;
    private static final double RISE_TAU_MS = 2000;

    /** Receives every block's levels in dBFS. */
    interface BlockListener {
        void onBlock(double levelDb, double[] bandDb);
    }

    private final int blockSamples;
    private final Biquad[][] filters = new Biquad[BANDS][];
    private final double fall;
    private final double rise;
    private final BlockListener listener;

    private int filled;
    private double sumSq;
    private final double[] bandSumSq = new double[BANDS];
    private double floorDb = Double.NaN;
    private double windowMaxDb = SILENCE_DB;

    BandMeter(int rate, BlockListener listener) {
        this.blockSamples = Math.max(1, (int) Math.round(rate * BLOCK_MS / 1000));
        double low = Math.sqrt(150 * 400.0), mid = Math.sqrt(400 * 1500.0);
        filters[0] = new Biquad[] {Biquad.lowPass(150, 0.7071, rate), Biquad.lowPass(150, 0.7071, rate)};
        filters[1] = new Biquad[] {Biquad.bandPass(low, low / 250, rate), Biquad.bandPass(low, low / 250, rate)};
        filters[2] = new Biquad[] {Biquad.bandPass(mid, mid / 1100, rate), Biquad.bandPass(mid, mid / 1100, rate)};
        filters[3] = new Biquad[] {Biquad.highPass(1500, 0.7071, rate), Biquad.highPass(1500, 0.7071, rate)};
        fall = 1 - Math.exp(-BLOCK_MS / FALL_TAU_MS);
        rise = 1 - Math.exp(-BLOCK_MS / RISE_TAU_MS);
        this.listener = listener;
    }

    static double db(double rms) {
        if (rms <= 0) return SILENCE_DB;
        return Math.max(SILENCE_DB, 20 * Math.log10(rms / 32768.0));
    }

    void feed(short[] buffer, int count) {
        for (int i = 0; i < count; i++) {
            double x = buffer[i];
            sumSq += x * x;
            for (int b = 0; b < BANDS; b++) {
                double y = filters[b][1].process(filters[b][0].process(x));
                bandSumSq[b] += y * y;
            }
            if (++filled == blockSamples) block();
        }
    }

    private void block() {
        double level = db(Math.sqrt(sumSq / filled));
        double[] band = new double[BANDS];
        for (int b = 0; b < BANDS; b++) band[b] = db(Math.sqrt(bandSumSq[b] / filled));
        filled = 0;
        sumSq = 0;
        java.util.Arrays.fill(bandSumSq, 0);
        if (level > windowMaxDb) windowMaxDb = level;
        floorDb = Double.isNaN(floorDb) ? level : floorDb + (level < floorDb ? fall : rise) * (level - floorDb);
        if (listener != null) listener.onBlock(level, band);
    }

    /** The running background level in dBFS. */
    double floorDb() {
        return Double.isNaN(floorDb) ? SILENCE_DB : floorDb;
    }

    /** The loudest block since the last call, then starts a new window. */
    double takeMaxDb() {
        double m = windowMaxDb;
        windowMaxDb = SILENCE_DB;
        return m;
    }
}
