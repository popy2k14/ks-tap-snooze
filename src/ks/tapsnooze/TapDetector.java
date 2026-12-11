// SPDX-License-Identifier: Apache-2.0
package ks.tapsnooze;

/**
 * Decides from block levels alone whether a tap or slap hit the device. Pure Java, tested without a device.
 *
 * Phase 0 on an Echo Show 5 (measurements/phase0-summary.md) showed what sets a tap on the housing apart:
 * it rises within about 10 ms, it is loud in absolute terms, and it carries strong bass. Claps and the alarm
 * tone's own sharp edges rise just as fast but bring far less bass than higher bands, so a tap must lift the band
 * below 150 Hz about as much as the bands above it. Each band is compared with its own loudest level of the last
 * 50 ms, so a ringing alarm (little bass, loud mids) raises the bar where it is loud and nowhere else.
 *
 * An onset starts when the full band level jumps. With bass onsets on, a jump in the band below 150 Hz alone starts
 * one too: on 2026-12-09 light taps on top never made the full band jump over the ringing alarm, whose sound sits
 * between 150 and 1500 Hz, so they were never even judged.
 */
final class TapDetector {
    /** How far back the reference reaches, and the blocks just before the onset that it leaves out. */
    static final double REFERENCE_MS = 50;
    static final double GAP_MS = 5;
    /** The onset is judged on its loudest blocks within this window. */
    static final double WINDOW_MS = 10;
    static final double REFRACTORY_MS = 300;
    /**
     * An onset this loud with enough bass is a tap whatever its treble. Slaps on top hit the microphone holes, clip
     * and then lift the treble most (Phase 1 dry run, 2026-12-08); the alarm itself stayed below -25 dBFS.
     */
    static final double LOUD_DB = -12;

    /** One accepted or rejected onset, already reduced to numbers. */
    static final class Onset {
        long seq;
        double atMs;
        double levelDb;
        double jumpDb;
        final double[] bandRiseDb = new double[BandMeter.BANDS];
        boolean tap;
        String reason = "";
        /** Started by a jump in the bass band alone, not in the full band. */
        boolean bassStarted;

        /** Bass rise minus the largest rise above 150 Hz. Negative means the sound lifted the bass least. */
        double bassBalanceDb() {
            return bandRiseDb[0] - Math.max(bandRiseDb[1], Math.max(bandRiseDb[2], bandRiseDb[3]));
        }
    }

    interface Listener {
        void onOnset(Onset onset);
    }

    private final int history;
    private final int gap;
    private final int window;
    private final int refractory;
    private final Listener listener;
    private volatile double minLevelDb;
    private volatile double jumpDb;
    private volatile double bassRiseDb;
    private volatile double bassBalanceDb;
    private volatile boolean bassOnsets = true;

    // Ring buffer of past block levels: full band, then each band.
    private final double[][] past;
    private int filled;
    private int next;

    private Onset current;
    private final double[] refBand = new double[BandMeter.BANDS];
    private int windowLeft;
    private int quietLeft;
    private long seq;
    private long blocks;

    TapDetector(double minLevelDb, double jumpDb, double bassRiseDb, double bassBalanceDb, Listener listener) {
        double block = BandMeter.BLOCK_MS;
        gap = (int) Math.round(GAP_MS / block);
        history = (int) Math.round(REFERENCE_MS / block) + gap;
        window = (int) Math.round(WINDOW_MS / block);
        refractory = (int) Math.round(REFRACTORY_MS / block);
        past = new double[history][BandMeter.BANDS + 1];
        this.listener = listener;
        configure(minLevelDb, jumpDb, bassRiseDb, bassBalanceDb);
    }

    /** Whether a jump in the bass band alone starts an onset. */
    void bassOnsets(boolean on) {
        bassOnsets = on;
    }

    void configure(double minLevelDb, double jumpDb, double bassRiseDb, double bassBalanceDb) {
        this.minLevelDb = minLevelDb;
        this.jumpDb = jumpDb;
        this.bassRiseDb = bassRiseDb;
        this.bassBalanceDb = bassBalanceDb;
    }

    /** One 2.5 ms block: its full band level and its band levels, in dBFS. */
    void block(double level, double[] band) {
        blocks++;
        Onset o = current;
        if (o != null) {
            if (level > o.levelDb) o.levelDb = level;
            for (int b = 0; b < band.length; b++) o.bandRiseDb[b] = Math.max(o.bandRiseDb[b], band[b] - refBand[b]);
            if (--windowLeft == 0) finish(o);
        } else if (quietLeft > 0) {
            quietLeft--;
        } else if (filled == history) {
            double ref = reference(0);
            boolean full = level >= ref + jumpDb;
            if (full || bassOnsets && band[0] >= reference(1) + jumpDb) {
                o = new Onset();
                o.seq = ++seq;
                o.atMs = blocks * BandMeter.BLOCK_MS;
                o.levelDb = level;
                o.jumpDb = level - ref;
                o.bassStarted = !full;
                for (int b = 0; b < band.length; b++) {
                    refBand[b] = reference(b + 1);
                    o.bandRiseDb[b] = band[b] - refBand[b];
                }
                current = o;
                windowLeft = window - 1;
                if (windowLeft == 0) finish(o);
            }
        }
        double[] row = past[next];
        row[0] = level;
        System.arraycopy(band, 0, row, 1, band.length);
        next = (next + 1) % history;
        if (filled < history) filled++;
    }

    /** Loudest level of one column over the reference span, leaving out the newest blocks. */
    private double reference(int column) {
        double max = BandMeter.SILENCE_DB;
        // next points at the oldest row; the newest gap rows are skipped.
        for (int k = 0; k < history - gap; k++) {
            double v = past[(next + k) % history][column];
            if (v > max) max = v;
        }
        return max;
    }

    private void finish(Onset o) {
        current = null;
        if (o.levelDb < minLevelDb) o.reason = "quiet";
        else if (o.bandRiseDb[0] < bassRiseDb) o.reason = "little bass";
        else if (o.levelDb < LOUD_DB && o.bassBalanceDb() < -bassBalanceDb) o.reason = "treble heavy";
        else o.tap = true;
        quietLeft = o.tap ? refractory : 0;
        listener.onOnset(o);
    }
}
