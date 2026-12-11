// SPDX-License-Identifier: Apache-2.0
package ks.tapsnooze;

/**
 * Detection thresholds per device. Echo Show 5 (2nd gen, "cronos") holds the values measured in Phase 0 and tuned in
 * Phase 1 on 2026-12-08. Echo Show 8 (1st gen, "crown") was measured on 2026-12-09 with a ringing alarm: every tap
 * raised the bass band by +35 to +46 dB, everything else (announcements, touching the screen, noise) by at most +22.
 * The bass threshold of 30 sits between the two. Generic is the fallback for anything else and asks for a louder,
 * bassier tap.
 */
final class Profile {
    static final String AUTO = "auto";
    static final Profile CRONOS = new Profile("cronos", -48, 15, 30, 25);
    static final Profile CROWN = new Profile("crown", -40, 18, 30, 20);
    static final Profile GENERIC = new Profile("generic", -40, 18, 35, 20);
    static final Profile[] ALL = {CRONOS, CROWN, GENERIC};

    final String id;
    final double minLevelDb;
    final double jumpDb;
    final double bassRiseDb;
    final double bassBalanceDb;

    private Profile(String id, double minLevelDb, double jumpDb, double bassRiseDb, double bassBalanceDb) {
        this.id = id;
        this.minLevelDb = minLevelDb;
        this.jumpDb = jumpDb;
        this.bassRiseDb = bassRiseDb;
        this.bassBalanceDb = bassBalanceDb;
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
