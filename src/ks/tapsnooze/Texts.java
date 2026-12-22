// SPDX-License-Identifier: Apache-2.0
package ks.tapsnooze;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * The plugin's texts. Everything shown is English, like the settings page: Kiosk Satellite shows a plugin's manifest
 * as written and offers plugins no way to translate it (checked in the app source on 2026-12-09), so translating
 * only the rest would mix languages. Only the spoken confirmation has German too: its default sentence, the clock
 * time and the ordinal words follow the Speech language setting. Any language other than German gets English.
 */
final class Texts {
    static final String AUTO = "auto";

    private static final Map<String, String> EN = new HashMap<String, String>();
    private static final Map<String, String> DE = new HashMap<String, String>();

    /** Shown text: English only. */
    private static void put(String key, String en) {
        EN.put(key, en);
    }

    /** Spoken text: German and English. */
    private static void put(String key, String en, String de) {
        EN.put(key, en);
        DE.put(key, de);
    }

    static {
        put("entity.enabled", "Tap to Snooze alarms");
        put("entity.sunrise", "Tap to Snooze sunrise");
        put("entity.calibrate", "Calibration mode");
        put("entity.last", "Last detection");
        put("entity.ringSnoozes", "Snoozes of the current alarm");
        put("entity.calibration", "Calibration");
        put("entity.tapLog", "Tap log");

        put("choice.sound", "Sound");
        put("choice.speech", "Speech");
        put("choice.both", "Sound and speech");
        put("choice.off", "Nothing");
        put("choice.builtin", "Built-in sound");
        put("choice.auto", "Automatic");
        put("choice.autoProfile", "Automatic (%s)");
        put("choice.autoLanguage", "Automatic (device language)");
        put("choices.found", "%d sounds found.");

        put("profile.cronos", "Echo Show 5 (2nd gen)");
        put("profile.crown", "Echo Show 8 (1st gen)");
        put("profile.generic", "Generic");

        put("status.off", "Off. The microphone stays closed.");
        put("status.waiting", "Ready (%s). The microphone opens only while an alarm rings.");
        put("status.waitingBoth", "Ready (%s). The microphone opens only during an alarm's sunrise and while it rings.");
        put("status.waitingSunrise", "Ready (%s). The microphone opens only during an alarm's sunrise.");
        put("status.waitingNoSunrise",
                "Ready (%s), but this Kiosk Satellite cannot end a sunrise from a plugin. The microphone stays closed.");
        put("source.stream", "echo-cancelled stream");
        put("source.android", "Android microphone");
        put("source.fallback", "Android microphone, the stream is unavailable");
        put("status.listening", "Listening for a tap (%s).");
        put("status.listeningSunrise", "Listening for a tap during the sunrise (%s).");
        put("status.sunriseEnded", "Ended the sunrise at %s after a tap. The alarm still rings at its time.");
        put("status.sunriseSoundFailed", "Ended the sunrise, but the sound did not play: %s");
        put("status.sunriseSpeechFailed", "Ended the sunrise, but the confirmation was not spoken: %s");
        put("status.calibrating", "Calibration mode (%s): shows what would snooze, snoozes nothing. Turns off at %s.");
        put("status.micFailed", "Could not open the microphone: %s");
        put("status.micStopped", "The microphone stopped: %s");
        put("status.snoozed", "Snoozed the alarm at %s after a tap.");
        put("status.snoozeFailed", "Could not snooze: %s");
        put("status.soundFailed", "Snoozed, but the sound did not play: %s");
        put("status.speechFailed", "Snoozed, but the confirmation was not spoken: %s");
        put("status.noAlarms", "Could not follow alarms: %s");

        put("last.snoozed", "Tap at %s, snoozed");
        put("last.would", "Tap at %s, would snooze (calibration mode)");
        put("last.wouldOff", "Tap at %s, would not snooze: Tap to Snooze alarms is off (calibration mode)");
        put("last.wouldSunrise", "Tap at %s, would end the sunrise (calibration mode)");
        put("last.wouldSunriseOff", "Tap at %s, would leave the sunrise alone (calibration mode)");
        put("last.sunriseEnded", "Tap at %s, sunrise ended");
        put("last.sunriseGone", "Tap at %s ignored: the sunrise is over");
        put("last.sunriseFailed", "Ending the sunrise failed at %s: %s");
        put("last.gone", "Tap at %s ignored: the alarm no longer rings");
        put("last.intercom", "Tap at %s ignored: an announcement plays");
        put("last.failed", "Snooze failed at %s: %s");
        put("last.rejected", "Sound at %s rejected: %s");
        put("reason.quiet", "too quiet");
        put("reason.little bass", "too little bass");
        put("reason.treble heavy", "too much treble");

        put("cal.off", "Off. Turn on Calibration mode to see what the microphone hears.");
        put("cal.profile", "Profile: %s");
        put("cal.thresholds", "Thresholds: level %s dBFS, jump %s dB, bass %s dB");
        put("cal.background", "Background: %s dBFS, loudest %s dBFS");
        put("cal.none", "No sound yet. Tap the device.");
        put("cal.onset", "Last sound %s: %s dBFS, bass +%s dB");
        put("cal.yes", "Would snooze: yes");
        put("cal.no", "Would snooze: no (%s)");

        put("speech.default", "Snoozing until {time}.", "Schlummern bis {time}.");
        put("speech.sunrise", "Sunrise ended. Alarm at {time}.", "Sonnenaufgang beendet. Wecker um {time}.");
        put("time.pattern", "H:mm", "H 'Uhr' mm");
        put("time.fullHour", "H:mm", "H 'Uhr'");
        put("ordinals", "First,Second,Third,Fourth,Fifth,Sixth,Seventh,Eighth,Ninth,Tenth",
                "Erstes,Zweites,Drittes,Viertes,Fünftes,Sechstes,Siebtes,Achtes,Neuntes,Zehntes");
    }

    final String language;
    private final Map<String, String> table;

    private Texts(String language) {
        this.language = language;
        this.table = "de".equals(language) ? DE : EN;
    }

    /** The texts for a language setting: auto follows the device, anything but German is English. */
    static Texts of(String setting) {
        String lang = setting == null || AUTO.equals(setting) ? Locale.getDefault().getLanguage() : setting;
        return new Texts("de".equals(lang) ? "de" : "en");
    }

    String t(String key, Object... args) {
        String s = table.get(key);
        if (s == null) s = EN.get(key);
        if (s == null) return key;
        return args.length == 0 ? s : String.format(Locale.ROOT, s, args);
    }

    /** "Second" for 2, the count itself past ten. */
    String ordinal(int n) {
        String[] words = t("ordinals").split(",");
        return n >= 1 && n <= words.length ? words[n - 1] : String.valueOf(n) + ".";
    }

    /** A reason code from TapDetector in words. */
    String reason(String code) {
        String key = "reason." + code;
        return EN.containsKey(key) ? t(key) : code;
    }

    /** True for the spoken texts, which both languages have. */
    static boolean spoken(String key) {
        return EN.containsKey(key) && DE.containsKey(key);
    }
}
