// SPDX-License-Identifier: Apache-2.0
package ks.tapsnooze;

/**
 * Detection thresholds per device. Echo Show 5 (2nd gen, "cronos") holds the values measured in Phase 0 and tuned in
 * Phase 1 on 2026-12-08. Echo Show 8 (1st gen, "crown") was measured on 2026-12-09 with a ringing alarm: every tap
 * raised the bass band by +35 to +46 dB, everything else (announcements, touching the screen, noise) by at most +22.
 * The bass threshold of 30 sits between the two. Generic is the fallback for anything else and asks for a louder,
 * bassier tap.
 *
 * Kiosk Satellite's own microphone stream (KS 2026.12.28, after its echo cancellation) needs its own minimum loudness:
 * on 2026-12-21 it ran 20 dB above the Android microphone on the Show 5 (the device's base gain) and held the ringing
 * alarm about 31 dB lower, so the alarm alone started no onset at all. Its minimum loudness is low and the same for
 * every device, because the gain differs by device and the bass rise does the work. Measured on the stream the same
 * day: on the Show 5 the alarm alone raised the bass by at most +25 and taps by +28 to +50, so 30 stays; on the
 * Show 8 taps clip at 0 dBFS and raised the bass by +21 to +44, the alarm, screen touches, a nightstand knock and
 * speech by at most +21, so it takes 27 there.
 */
final class Profile {
    static final String AUTO = "auto";
    static final double STREAM_MIN_LEVEL_DB = -40;
    static final Profile CRONOS = new Profile("cronos", -48, 15, 30, 25, STREAM_MIN_LEVEL_DB, 15, 30, 25);
    static final Profile CROWN = new Profile("crown", -40, 18, 30, 20, STREAM_MIN_LEVEL_DB, 18, 27, 20);
    static final Profile GENERIC = new Profile("generic", -40, 18, 35, 20, STREAM_MIN_LEVEL_DB, 18, 35, 20);
    static final Profile[] ALL = {CRONOS, CROWN, GENERIC};

    final String id;
    final double minLevelDb;
    final double jumpDb;
    final double bassRiseDb;
    final double bassBalanceDb;
    /** The same four for Kiosk Satellite's echo-cancelled microphone stream. */
    final double streamMinLevelDb;
    final double streamJumpDb;
    final double streamBassRiseDb;
    final double streamBassBalanceDb;

    private Profile(String id, double minLevelDb, double jumpDb, double bassRiseDb, double bassBalanceDb,
            double streamMinLevelDb, double streamJumpDb, double streamBassRiseDb, double streamBassBalanceDb) {
        this.id = id;
        this.minLevelDb = minLevelDb;
        this.jumpDb = jumpDb;
        this.bassRiseDb = bassRiseDb;
        this.bassBalanceDb = bassBalanceDb;
        this.streamMinLevelDb = streamMinLevelDb;
        this.streamJumpDb = streamJumpDb;
        this.streamBassRiseDb = streamBassRiseDb;
        this.streamBassBalanceDb = streamBassBalanceDb;
    }

    static Profile byId(String id) {
        for (Profile p : ALL) if (p.id.equals(id)) return p;
        return null;
    }

    /** The profile for a device codename from getDeviceInfo (Android Build.DEVICE), or Generic. */
    static Profile detect(String device) {
        Profile p = device == null ? null : byId(device.trim().toLowerCase(java.util.Locale.ROOT));
        return p == null ? GENERIC : p;
    }

    /** The profile setting (auto or an ID) applied to the detected device. */
    static Profile choose(String setting, String device) {
        Profile fixed = setting == null || AUTO.equals(setting) ? null : byId(setting);
        return fixed != null ? fixed : detect(device);
    }

    /** A threshold setting of 0 means "use the profile". */
    static double pick(double setting, double profile) {
        return setting == 0 ? profile : setting;
    }
}
