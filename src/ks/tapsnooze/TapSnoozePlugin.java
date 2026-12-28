// SPDX-License-Identifier: Apache-2.0
// Microphone listener pattern adapted from ks-noise-wake (https://github.com/DanieldJonge/ks-noise-wake),
// Copyright Daniël de Jonge, Apache-2.0.
package ks.tapsnooze;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import me.jxl.kiosk.plugins.KioskPlugin;
import me.jxl.kiosk.plugins.PluginHost;

/**
 * Tap to Snooze: snoozes a ringing alarm when the device is tapped, and ends an alarm's sunrise the same way. It only
 * ever snoozes a ring or ends a sunrise, after which the alarm still rings at its time.
 *
 * The microphone is open only while alarm.state reports the phase "ringing" (docs/ks-api.md, "Alarms"), during the
 * phase "sunrise" when this Kiosk Satellite offers endAlarmSunrise, or while Calibration mode is on, which turns
 * itself off after a few minutes. Audio never leaves the listener thread: every
 * 2.5 ms block becomes a few numbers in {@link BandMeter} and {@link TapDetector} and is dropped. Only those numbers
 * and the decisions made from them are published as plugin readings. Calibration mode is a dry run: it shows what
 * would snooze and snoozes nothing, even while an alarm rings.
 */
public final class TapSnoozePlugin implements KioskPlugin {
    private static final long STATUS_INTERVAL_MS = 1000;
    /** The stream counts as paused after this long without audio, its first second of settling included. */
    static final long STREAM_STALL_MS = 3000;
    /** Onset lines are about 55 characters, so eight fit the 512 character limit of a reading. */
    private static final int TAP_LOG_LINES = 8;
    /** Onsets this far below the level threshold are too quiet to mention anywhere. */
    private static final double MENTION_BELOW_DB = 10;
    static final long CONFIRM_AFTER_SNOOZE_MS = 400;
    /** The speech follows the sound after this long, so the two do not overlap. */
    static final long SPEECH_AFTER_SOUND_MS = 1500;
    static final int MAX_SPEECH = 250;
    /** The longest the sunrise waits for its spoken confirmation to start before it ends anyway. */
    static final long SUNRISE_SPEECH_WAIT_MS = 6000;
    /**
     * An announcement from Home Assistant plays as intercom "listening"; its voice through the speaker made two false
     * snoozes on 2026-12-08, so taps are ignored while the intercom is busy and a moment after.
     */
    static final long INTERCOM_GRACE_MS = 1500;
    /** Keeps the sound picker to a size the settings page shows comfortably. */
    static final int MAX_SOUNDS = 150;

    static final String MODE_SOUND = "sound";
    static final String MODE_SPEECH = "speech";
    static final String MODE_BOTH = "both";
    static final String MODE_OFF = "off";
    static final String SOUND_BUILT_IN = "builtin";

    /** One complete, immutable set of settings, swapped atomically by configure. */
    static final class Config {
        final Map<String, Object> values;
        /** Tap to Snooze alarms: taps snooze a ringing alarm. */
        final boolean enabled;
        /** Tap to Snooze sunrise: taps end an alarm's sunrise. */
        final boolean sunrise;
        final boolean calibrate;
        final long calibrateMs;
        final String source;
        /**
         * Kiosk Satellite's echo-cancelled microphone stream first, the Android microphone as fallback. Off by default:
         * on Kiosk Satellite 2026.12.42 the alarm came through that stream in bursts and counted as a tap (measured on
         * an Echo Show 5 on 2026-12-28). The key was ksStream, on by default, in 0.10.0. Kiosk Satellite saves
         * defaults with the settings, so only a new key turns it off for those who updated.
         */
        final boolean stream;
        final String language;
        final String profile;
        final double minLevelDb;
        final double jumpDb;
        final double bassRiseDb;
        final double bassBalanceDb;
        final double snoozeDelayMs;
        final String confirmMode;
        /** A file in the sounds folder, or {@link ConfirmationPlayer#BUILT_IN}. */
        final String sound;
        /** As typed; empty means the default sentence in the speech language. */
        final String speechText;
        final double soundVolume;
        final double speechVolume;
        /** How an ended sunrise is confirmed: the same modes, with its own sentence. */
        final String sunriseMode;
        /** As typed; empty means the default sunrise sentence in the speech language. */
        final String sunriseText;
        final boolean confirmAnySnooze;
        final boolean tapLog;
        final boolean bassOnsets;

        Config(Map<String, Object> s) {
            values = Collections.unmodifiableMap(new HashMap<String, Object>(s));
            enabled = !Boolean.FALSE.equals(s.get("enabled"));
            sunrise = !Boolean.FALSE.equals(s.get("sunrise"));
            calibrate = Boolean.TRUE.equals(s.get("calibrate"));
            calibrateMs = (long) (Math.max(1, number(s, "calibrateMinutes", 5)) * 60000);
            source = text(s, "audioSource", Microphone.SOURCES[0]);
            stream = Boolean.TRUE.equals(s.get("echoCancelled"));
            language = text(s, "speechLanguage", Texts.AUTO);
            profile = text(s, "profile", Profile.AUTO);
            minLevelDb = number(s, "tapMinLevelDb", 0);
            jumpDb = number(s, "tapJumpDb", 0);
            bassRiseDb = number(s, "tapBassRiseDb", 0);
            bassBalanceDb = number(s, "tapBassBalanceDb", 0);
            snoozeDelayMs = number(s, "snoozeDelayMs", 500);
            String mode = text(s, "confirmMode", MODE_SOUND);
            confirmMode = MODE_SPEECH.equals(mode) || MODE_BOTH.equals(mode) || MODE_OFF.equals(mode) ? mode : MODE_SOUND;
            sunriseMode = mode(text(s, "confirmSunriseMode", MODE_SOUND));
            sunriseText = text(s, "sunriseText", "").trim();
            String picked = text(s, "confirmationSound", SOUND_BUILT_IN).trim();
            sound = SOUND_BUILT_IN.equals(picked) ? ConfirmationPlayer.BUILT_IN : picked;
            speechText = text(s, "confirmationText", "").trim();
            soundVolume = Math.max(5, Math.min(100, number(s, "confirmationSoundVolume", 25)));
            speechVolume = Math.max(5, Math.min(100, number(s, "confirmationSpeechVolume", 30)));
            confirmAnySnooze = Boolean.TRUE.equals(s.get("confirmAnySnooze"));
            tapLog = Boolean.TRUE.equals(s.get("tapLog"));
            bassOnsets = !Boolean.FALSE.equals(s.get("bassOnsets"));
        }

        boolean sound() {
            return MODE_SOUND.equals(confirmMode) || MODE_BOTH.equals(confirmMode);
        }

        boolean speech() {
            return MODE_SPEECH.equals(confirmMode) || MODE_BOTH.equals(confirmMode);
        }

        boolean sunriseSound() {
            return MODE_SOUND.equals(sunriseMode) || MODE_BOTH.equals(sunriseMode);
        }

        boolean sunriseSpeech() {
            return MODE_SPEECH.equals(sunriseMode) || MODE_BOTH.equals(sunriseMode);
        }

        private static String mode(String m) {
            return MODE_SPEECH.equals(m) || MODE_BOTH.equals(m) || MODE_OFF.equals(m) ? m : MODE_SOUND;
        }

        private static String text(Map<String, Object> s, String key, String fallback) {
            Object v = s.get(key);
            return v instanceof String && !((String) v).isEmpty() ? (String) v : fallback;
        }

        private static double number(Map<String, Object> s, String key, double fallback) {
            Object v = s.get(key);
            return v instanceof Number ? ((Number) v).doubleValue() : fallback;
        }
    }

    /** The thresholds in use: the device profile, with each setting that is not 0 taking precedence. */
    static final class Thresholds {
        final Profile profile;
        final double minLevelDb;
        final double jumpDb;
        final double bassRiseDb;
        final double bassBalanceDb;
        /** For Kiosk Satellite's microphone stream rather than the Android microphone. */
        final boolean stream;

        Thresholds(Config c, String device) {
            this(c, device, false);
        }

        Thresholds(Config c, String device, boolean stream) {
            profile = Profile.choose(c.profile, device);
            this.stream = stream;
            minLevelDb = Profile.pick(c.minLevelDb, stream ? profile.streamMinLevelDb : profile.minLevelDb);
            jumpDb = Profile.pick(c.jumpDb, stream ? profile.streamJumpDb : profile.jumpDb);
            bassRiseDb = Profile.pick(c.bassRiseDb, stream ? profile.streamBassRiseDb : profile.bassRiseDb);
            bassBalanceDb = Profile.pick(c.bassBalanceDb, stream ? profile.streamBassBalanceDb : profile.bassBalanceDb);
        }
    }

    private final Microphone.Factory microphones;
    private final Microphone.StreamFactory streams;
    private final ConfirmationPlayer.Factory confirmations;
    /** Whether the open microphone is Kiosk Satellite's stream; picks the thresholds. */
    private volatile boolean streamActive;
    /** What the open microphone is, for the status: null while closed. */
    private volatile String sourceLabel;
    private volatile PluginHost host;
    private volatile Config config = new Config(Collections.<String, Object>emptyMap());
    /** Everything shown is English: KS shows a plugin's settings page as written, so the rest matches it. */
    private final Texts texts = Texts.of("en");
    /** The spoken confirmation follows the speech language: the default sentence, {time} and {nth}. */
    private volatile Texts speech = Texts.of(Texts.AUTO);
    /** Android's device codename from getDeviceInfo, such as "cronos". Null until known. */
    private volatile String device;
    private volatile Thresholds thresholds = new Thresholds(config, null);
    private volatile String phase = "idle";
    /** True once getHostApi lists endAlarmSunrise (Kiosk Satellite 2026.12.16 and later). */
    private volatile boolean sunriseSupported;
    /** True from a tap during the sunrise until the phase changes, so one sunrise is ended once. */
    private boolean sunriseRequested;
    /** Counts sunrises, so a delayed tap never reaches a later one. */
    private int sunrises;
    private boolean phaseEventSeen;
    private Listener listener;
    private ScheduledExecutorService timer;
    private ScheduledFuture<?> calibrationEnd;
    private long calibrationEndsAt;
    /** True from the snooze request until the alarm leaves the ringing phase, so one ring is snoozed once. */
    private boolean snoozeRequested;
    /** True from sending snoozeAlarm until the ring ends, so the snoozed phase that follows is known as ours. */
    private boolean snoozeSent;
    /** Counts rings, so a delayed snooze never reaches a later ring. */
    private int rings;
    /** The alarm time of the current ring; it stays the same across its snoozes. */
    private String ringAt;
    private int ringSnoozes;
    private volatile String lastDetection = "–";
    /** Kept across rings, so a false snooze still shows what caused it after the microphone closed. */
    private final ArrayDeque<String> tapLog = new ArrayDeque<String>();
    private volatile String intercom = "idle";
    private volatile long intercomQuietSince;

    public TapSnoozePlugin() {
        this(new Microphone.Factory() {
            @Override
            public Microphone create() {
                return new AndroidMicrophone();
            }
        }, new Microphone.StreamFactory() {
            @Override
            public Microphone create(PluginHost host) {
                return new KsMicrophone(host);
            }
        }, new ConfirmationPlayer.Factory() {
            @Override
            public ConfirmationPlayer create() {
                return new AndroidConfirmationPlayer();
            }
        });
    }

    TapSnoozePlugin(Microphone.Factory microphones, Microphone.StreamFactory streams,
            ConfirmationPlayer.Factory confirmations) {
        this.microphones = microphones;
        this.streams = streams;
        this.confirmations = confirmations;
    }

    @Override
    public synchronized void start(PluginHost host, Map<String, Object> settings) {
        this.host = host;
        timer = Executors.newSingleThreadScheduledExecutor(new ThreadFactory() {
            @Override
            public Thread newThread(Runnable r) {
                Thread t = new Thread(r, "Tap to Snooze timer");
                t.setDaemon(true);
                return t;
            }
        });
        apply(new Config(settings));
        publishEntities();
        publishChoices();
        publishText("last_detection", "entity.last", lastDetection);
        publishRingSnoozes();
        try {
            host.subscribe("alarm.state");
        } catch (RuntimeException e) {
            status(texts.t("status.noAlarms", e.getMessage()), true);
            return;
        }
        try {
            host.subscribe("intercom.state");
        } catch (RuntimeException ignored) {
            // Without it, taps are not held back during announcements.
        }
        host.executeCommand("getAlarmState", Collections.<String, Object>emptyMap(), (ok, data, error) -> {
            synchronized (TapSnoozePlugin.this) {
                if (ok && data instanceof Map && !phaseEventSeen) onAlarmState((Map<?, ?>) data);
            }
        });
        readDevice();
        readHostApi();
        scheduleCalibrationEnd(config);
        update();
    }

    @Override
    public synchronized void configure(Map<String, Object> settings) {
        Config previous = config;
        Config next = new Config(settings);
        apply(next);
        if (previous.enabled != next.enabled || previous.sunrise != next.sunrise
                || previous.calibrate != next.calibrate || previous.tapLog != next.tapLog) publishEntities();
        if (!previous.profile.equals(next.profile)) publishChoices();
        if (previous.calibrate != next.calibrate || previous.calibrateMs != next.calibrateMs) scheduleCalibrationEnd(next);
        // A new source needs the microphone opened again. Thresholds apply to the running listener.
        if (listener != null && (!next.source.equals(previous.source) || next.stream != previous.stream)) {
            stopListening();
        }
        update();
    }

    private void apply(Config c) {
        config = c;
        speech = Texts.of(c.language);
        thresholds = new Thresholds(c, device, streamActive);
    }

    @Override
    public void execute(String command, Map<String, Object> arguments) {
        // No commands: everything is in the settings and the Home Assistant switches.
    }

    @Override
    public synchronized void onEvent(String event, Map<String, Object> payload) {
        if ("ks.alarm.state".equals(event)) {
            phaseEventSeen = true;
            onAlarmState(payload);
        } else if ("ks.intercom.state".equals(event)) {
            Object st = payload.get("state");
            String next = st instanceof String ? (String) st : "idle";
            if (intercomBusy(intercom) && !intercomBusy(next)) intercomQuietSince = System.nanoTime();
            intercom = next;
        } else if ("switch.enabled".equals(event) && payload.get("on") instanceof Boolean) {
            change("enabled", (Boolean) payload.get("on"));
        } else if ("switch.sunrise".equals(event) && payload.get("on") instanceof Boolean) {
            change("sunrise", (Boolean) payload.get("on"));
        } else if ("switch.calibrate".equals(event) && payload.get("on") instanceof Boolean) {
            change("calibrate", (Boolean) payload.get("on"));
        } else if ("settings.choices".equals(event)) {
            int sounds = publishChoices();
            Object run = payload.get("run");
            if (run instanceof String) {
                try {
                    host.setupResult((String) run, "success", texts.t("choices.found", sounds));
                } catch (RuntimeException ignored) {
                    // The run ended or this KS has no setup controls.
                }
            }
        }
    }

    @Override
    public void stop() {
        ScheduledExecutorService t;
        synchronized (this) {
            stopListening();
            host = null;
            t = timer;
            timer = null;
        }
        if (t != null) t.shutdownNow();
    }

    String phase() {
        return phase;
    }

    synchronized boolean listening() {
        return listener != null;
    }

    Thresholds thresholds() {
        return thresholds;
    }

    boolean sunriseSupported() {
        return sunriseSupported;
    }

    /**
     * Asks Kiosk Satellite which commands it offers. Older releases (2026.12.15 and before) have no endAlarmSunrise:
     * there the microphone stays closed during a sunrise, exactly as before.
     */
    private void readHostApi() {
        PluginHost h = host;
        if (h == null) return;
        try {
            h.executeCommand("getHostApi", Collections.<String, Object>emptyMap(), (ok, data, error) -> {
                Object commands = ok && data instanceof Map ? ((Map<?, ?>) data).get("commands") : null;
                synchronized (TapSnoozePlugin.this) {
                    sunriseSupported = commands instanceof List && ((List<?>) commands).contains("endAlarmSunrise");
                    update();
                }
            });
        } catch (RuntimeException ignored) {
            // Without the list, the sunrise is left alone.
        }
    }

    private void readDevice() {
        PluginHost h = host;
        if (h == null) return;
        try {
            h.executeCommand("getDeviceInfo", Collections.<String, Object>emptyMap(), (ok, data, error) -> {
                Object d = ok && data instanceof Map ? ((Map<?, ?>) data).get("device") : null;
                synchronized (TapSnoozePlugin.this) {
                    device = d instanceof String ? (String) d : "";
                    apply(config);
                    publishChoices();
                    update();
                }
            });
        } catch (RuntimeException ignored) {
            // The Generic profile stays.
        }
    }

    private void onAlarmState(Map<?, ?> state) {
        Object p = state.get("phase");
        String next = p instanceof String ? (String) p : "idle";
        Object at = state.get("at");
        if ("ringing".equals(next) && !"ringing".equals(phase)) rings++;
        if ("sunrise".equals(next) && !"sunrise".equals(phase)) sunrises++;
        boolean snoozedNow = "ringing".equals(phase) && "snoozed".equals(next);
        boolean ours = snoozeSent;
        phase = next;
        if (!"ringing".equals(phase)) {
            snoozeRequested = false;
            snoozeSent = false;
        }
        if (!"sunrise".equals(phase)) sunriseRequested = false;
        if ("ringing".equals(next) || "snoozed".equals(next)) {
            // KS keeps "at" through the snoozes of one ring, so a new value is a new ring.
            String a = at instanceof String ? (String) at : "";
            if (!a.equals(ringAt)) {
                ringAt = a;
                ringSnoozes = 0;
                publishRingSnoozes();
            }
        } else if (ringAt != null) {
            ringAt = null;
            ringSnoozes = 0;
            publishRingSnoozes();
        }
        if (snoozedNow) {
            ringSnoozes++;
            publishRingSnoozes();
            // Every snooze is confirmed here, when KS reports it, whoever asked for it.
            if (ours || config.confirmAnySnooze) scheduleConfirm(ringSnoozes);
        }
        update();
    }

    /** Saves one setting from a switch or the calibration timer and applies it. */
    private synchronized void change(String key, Object value) {
        PluginHost h = host;
        if (h == null) return;
        Map<String, Object> next = new HashMap<String, Object>(config.values);
        next.put(key, value);
        try {
            h.updateSettings(Collections.<String, Object>singletonMap(key, value));
        } catch (RuntimeException e) {
            status(e.getMessage(), true);
            publishEntities();
            return;
        }
        // Saving settings does not call configure, so apply the change here.
        configure(next);
        publishEntities();
    }

    /** Lists the pickers' choices. Returns how many sounds the sounds folder holds. */
    private int publishChoices() {
        PluginHost h = host;
        if (h == null) return 0;
        Texts t = texts;
        List<String> sounds = new ArrayList<String>();
        try {
            for (String name : confirmations.create().sounds()) {
                if (sounds.size() >= MAX_SOUNDS) break;
                if (!name.isEmpty() && !SOUND_BUILT_IN.equals(name) && name.length() <= 512) sounds.add(name);
            }
        } catch (RuntimeException ignored) {
            // No sounds folder: the built-in sound is still there.
        }
        String[] soundIds = new String[sounds.size() + 1];
        String[] soundLabels = new String[soundIds.length];
        soundIds[0] = SOUND_BUILT_IN;
        soundLabels[0] = t.t("choice.builtin");
        for (int i = 0; i < sounds.size(); i++) {
            soundIds[i + 1] = sounds.get(i);
            soundLabels[i + 1] = label(sounds.get(i));
        }
        String[] profileIds = new String[Profile.ALL.length + 1];
        String[] profileLabels = new String[profileIds.length];
        profileIds[0] = Profile.AUTO;
        profileLabels[0] = t.t("choice.autoProfile", t.t("profile." + Profile.detect(device).id));
        for (int i = 0; i < Profile.ALL.length; i++) {
            profileIds[i + 1] = Profile.ALL[i].id;
            profileLabels[i + 1] = t.t("profile." + Profile.ALL[i].id);
        }
        try {
            String[] modes = {MODE_SOUND, MODE_SPEECH, MODE_BOTH, MODE_OFF};
            String[] modeLabels = {t.t("choice.sound"), t.t("choice.speech"), t.t("choice.both"), t.t("choice.off")};
            h.setSettingChoices("confirmMode", modes, modeLabels);
            h.setSettingChoices("confirmSunriseMode", modes, modeLabels);
            h.setSettingChoices("confirmationSound", soundIds, soundLabels);
            h.setSettingChoices("profile", profileIds, profileLabels);
            h.setSettingChoices("speechLanguage", new String[] {Texts.AUTO, "de", "en"},
                    new String[] {t.t("choice.autoLanguage"), "German", "English"});
        } catch (RuntimeException ignored) {
            // A KS without plugin choices shows the IDs as they are.
        }
        return sounds.size();
    }

    /** A file name without its extension, cut to the 80 characters a choice label may have. */
    static String label(String file) {
        int dot = file.lastIndexOf('.');
        String name = dot > 0 ? file.substring(0, dot) : file;
        return name.length() > 80 ? name.substring(0, 80) : name;
    }

    private void scheduleCalibrationEnd(Config c) {
        if (calibrationEnd != null) calibrationEnd.cancel(false);
        calibrationEnd = null;
        if (!c.calibrate || timer == null) return;
        calibrationEndsAt = System.currentTimeMillis() + c.calibrateMs;
        calibrationEnd = timer.schedule(new Runnable() {
            @Override
            public void run() {
                change("calibrate", false);
            }
        }, c.calibrateMs, TimeUnit.MILLISECONDS);
    }

    /**
     * True while the microphone may be open: hard rule, a ringing alarm with Tap to Snooze alarms on, a sunrise with
     * Tap to Snooze sunrise on when Kiosk Satellite can end it, or explicit calibration.
     */
    static boolean micAllowed(Config c, String phase, boolean sunriseSupported) {
        if (!c.enabled && !c.sunrise) return false;
        if (c.calibrate) return true;
        if ("ringing".equals(phase)) return c.enabled;
        return "sunrise".equals(phase) && c.sunrise && sunriseSupported;
    }

    boolean anyOn(Config c) {
        return c.enabled || c.sunrise;
    }

    /** Open or close the microphone to match the current state, and say so in the status. */
    private synchronized void update() {
        boolean listen = host != null && micAllowed(config, phase, sunriseSupported);
        if (listen && listener == null) {
            listener = new Listener(config.source);
            listener.start();
        } else if (!listen && listener != null) {
            stopListening();
        }
        if (!listen) {
            status(anyOn(config) ? texts.t(waitingKey(), profileName()) : texts.t("status.off"), false);
        } else {
            status(statusListening(), false);
        }
        if (!config.calibrate) publishText("calibration", "entity.calibration", texts.t("cal.off"));
    }

    /** Says when the microphone opens with the switches as they are. */
    private String waitingKey() {
        boolean sunrise = config.sunrise && sunriseSupported;
        if (config.enabled && sunrise) return "status.waitingBoth";
        if (sunrise) return "status.waitingSunrise";
        if (config.enabled) return "status.waiting";
        return "status.waitingNoSunrise";
    }

    private String statusListening() {
        if (!config.calibrate) {
            return texts.t("sunrise".equals(phase) ? "status.listeningSunrise" : "status.listening", listeningName());
        }
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(calibrationEndsAt);
        String end = String.format(Locale.ROOT, "%02d:%02d", c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE));
        return texts.t("status.calibrating", listeningName(), end);
    }

    /** The profile and, once the microphone is open, which one: "Echo Show 5 (2nd gen), echo-cancelled stream". */
    private String listeningName() {
        String s = sourceLabel;
        return s == null ? profileName() : profileName() + ", " + s;
    }

    /** Called by the listener when it opened a microphone or fell back to another one. */
    private synchronized void opened(Listener l, boolean stream, String label) {
        if (listener != l) return;
        streamActive = stream;
        sourceLabel = label;
        apply(config);
        status(statusListening(), false);
    }

    String profileName() {
        return texts.t("profile." + thresholds.profile.id);
    }

    /** Idle, ended and missed leave the speaker free; every other intercom state may play sound. */
    static boolean intercomBusy(String state) {
        return !"idle".equals(state) && !"ended".equals(state) && !"missed".equals(state);
    }

    /** True while the intercom plays or just stopped playing, so its sound cannot pass for a tap. */
    boolean intercomMasking() {
        if (intercomBusy(intercom)) return true;
        return intercomQuietSince != 0 && System.nanoTime() - intercomQuietSince < INTERCOM_GRACE_MS * 1000000L;
    }

    /**
     * A tap was heard. Snoozes a ringing alarm once, unless Calibration mode makes this a dry run.
     *
     * It waits the snooze delay first and then reads the alarm state afresh: a finger on the screen sounds like a
     * tap, and when that finger presses Stop, KS should get to stop the alarm before the plugin snoozes it.
     */
    private synchronized void onTap() {
        if (host == null || !anyOn(config)) return;
        final String heard = clock();
        if (intercomMasking()) {
            last("last.intercom", heard);
            return;
        }
        if ("sunrise".equals(phase)) {
            onSunriseTap(heard);
            return;
        }
        if (config.calibrate) {
            last(config.enabled ? "last.would" : "last.wouldOff", heard);
            return;
        }
        if (!config.enabled || !"ringing".equals(phase) || snoozeRequested) return;
        snoozeRequested = true;
        final int ring = rings;
        long delay = Math.max(0, Math.round(config.snoozeDelayMs));
        try {
            timer.schedule(new Runnable() {
                @Override
                public void run() {
                    checkAndSnooze(ring, heard);
                }
            }, delay, TimeUnit.MILLISECONDS);
        } catch (RuntimeException e) {
            // The timer is shut down: the plugin is stopping.
            snoozeRequested = false;
        }
    }

    /**
     * A tap during the sunrise ends it after the same delay as a snooze, so a finger that dismisses the screensaver
     * (which ends the sunrise as well) is left to Kiosk Satellite. The alarm still rings at its time.
     */
    private void onSunriseTap(final String heard) {
        if (!config.sunrise || !sunriseSupported) {
            if (config.calibrate) last("last.wouldSunriseOff", heard);
            return;
        }
        if (config.calibrate) {
            last("last.wouldSunrise", heard);
            return;
        }
        if (sunriseRequested) return;
        sunriseRequested = true;
        final int sunrise = sunrises;
        long delay = Math.max(0, Math.round(config.snoozeDelayMs));
        try {
            timer.schedule(new Runnable() {
                @Override
                public void run() {
                    checkAndEndSunrise(sunrise, heard);
                }
            }, delay, TimeUnit.MILLISECONDS);
        } catch (RuntimeException e) {
            sunriseRequested = false;
        }
    }

    private void checkAndEndSunrise(final int sunrise, final String heard) {
        PluginHost h = host;
        if (h == null) return;
        try {
            h.executeCommand("getAlarmState", Collections.<String, Object>emptyMap(), (ok, data, error) -> {
                Object p = ok && data instanceof Map ? ((Map<?, ?>) data).get("phase") : null;
                Object at = ok && data instanceof Map ? ((Map<?, ?>) data).get("at") : null;
                endSunriseIfGoing(sunrise, heard, p instanceof String ? (String) p : null,
                        at instanceof String ? (String) at : null);
            });
        } catch (RuntimeException e) {
            endSunriseIfGoing(sunrise, heard, null, null);
        }
    }

    /**
     * Ends a sunrise that is still going. KS speaks only while an alarm is going, and an ended sunrise is not one, so
     * a spoken confirmation starts first (after the sound, if any) and the sunrise ends once it plays. The words go
     * on after the end. Without speech the sunrise ends at once and the sound follows.
     */
    private synchronized void endSunriseIfGoing(int sunrise, final String heard, String current, final String ringAt) {
        PluginHost h = host;
        if (h == null) return;
        String now = current != null ? current : phase;
        if (sunrise != sunrises || !"sunrise".equals(now)) {
            last("last.sunriseGone", heard);
            return;
        }
        if (config.calibrate) {
            last("last.wouldSunrise", heard);
            return;
        }
        if (!config.sunrise) return;
        final Config c = config;
        if (!c.sunriseSpeech()) {
            endSunrise(sunrise, heard, c.sunriseSound());
            return;
        }
        if (c.sunriseSound()) playSoundLater(c, 0, "status.sunriseSoundFailed");
        final java.util.concurrent.atomic.AtomicBoolean done = new java.util.concurrent.atomic.AtomicBoolean();
        final Runnable end = new Runnable() {
            @Override
            public void run() {
                if (done.compareAndSet(false, true)) endSunrise(sunrise, heard, false);
            }
        };
        try {
            timer.schedule(new Runnable() {
                @Override
                public void run() {
                    saySunrise(c, ringAt, end);
                }
            }, c.sunriseSound() ? SPEECH_AFTER_SOUND_MS : 0, TimeUnit.MILLISECONDS);
            // Home Assistant may be slow or gone: the sunrise ends regardless.
            timer.schedule(end, SUNRISE_SPEECH_WAIT_MS + (c.sunriseSound() ? SPEECH_AFTER_SOUND_MS : 0),
                    TimeUnit.MILLISECONDS);
        } catch (RuntimeException e) {
            end.run();
        }
    }

    /** Says the sunrise sentence, then runs end whether it played or not. */
    private void saySunrise(Config c, String ringAt, final Runnable end) {
        PluginHost h = host;
        if (h == null) return;
        Texts t = speech;
        String template = c.sunriseText.isEmpty() ? t.t("speech.sunrise") : c.sunriseText;
        String text = speech(t, template, ringAt, System.currentTimeMillis(), 0);
        if (text.isEmpty()) {
            end.run();
            return;
        }
        Map<String, Object> args = new HashMap<String, Object>();
        args.put("text", text);
        args.put("percent", String.valueOf(Math.round(c.speechVolume)));
        try {
            h.executeCommand("sayAlarm", args, (said, d, sayError) -> {
                if (!said) status(texts.t("status.sunriseSpeechFailed", sayError), true);
                end.run();
            });
        } catch (RuntimeException e) {
            end.run();
        }
    }

    private synchronized void endSunrise(final int sunrise, final String heard, final boolean soundAfter) {
        PluginHost h = host;
        if (h == null) return;
        try {
            h.executeCommand("endAlarmSunrise", Collections.<String, Object>emptyMap(), (ok, data, error) -> {
                synchronized (TapSnoozePlugin.this) {
                    if (ok) {
                        last("last.sunriseEnded", heard);
                        status(texts.t("status.sunriseEnded", heard), false);
                        if (soundAfter) playSoundLater(config, CONFIRM_AFTER_SNOOZE_MS, "status.sunriseSoundFailed");
                    } else if ("no sunrise is going".equals(error)) {
                        last("last.sunriseGone", heard);
                    } else {
                        // An older Kiosk Satellite: leave the sunrise alone from now on, as before this feature.
                        if (error != null && error.contains("not available")) sunriseSupported = false;
                        if (sunrise == sunrises) sunriseRequested = false;
                        last("last.sunriseFailed", heard, error);
                        update();
                    }
                }
            });
        } catch (RuntimeException e) {
            if (sunrise == sunrises) sunriseRequested = false;
            last("last.sunriseFailed", heard, e.getMessage());
        }
    }

    /** Plays the confirmation sound off the plugin lock, since preparing a sound file reads storage. */
    private void playSoundLater(final Config c, long delayMs, final String failedKey) {
        ScheduledExecutorService t = timer;
        if (t == null) return;
        try {
            t.schedule(new Runnable() {
                @Override
                public void run() {
                    String error = confirmations.create().play(c.sound, c.soundVolume / 100);
                    if (error != null) status(texts.t(failedKey, error), true);
                }
            }, delayMs, TimeUnit.MILLISECONDS);
        } catch (RuntimeException ignored) {
            // The plugin is stopping.
        }
    }

    /** After the delay: snooze only if the same ring is still ringing, as KS reports it right now. */
    private void checkAndSnooze(final int ring, final String heard) {
        PluginHost h = host;
        if (h == null) return;
        try {
            h.executeCommand("getAlarmState", Collections.<String, Object>emptyMap(), (ok, data, error) -> {
                Object p = ok && data instanceof Map ? ((Map<?, ?>) data).get("phase") : null;
                snoozeIfRinging(ring, heard, p instanceof String ? (String) p : null);
            });
        } catch (RuntimeException e) {
            snoozeIfRinging(ring, heard, null);
        }
    }

    private synchronized void snoozeIfRinging(int ring, final String heard, String current) {
        PluginHost h = host;
        if (h == null) return;
        String now = current != null ? current : phase;
        if (ring != rings || !"ringing".equals(now)) {
            last("last.gone", heard);
            return;
        }
        if (config.calibrate) {
            // Calibration mode was turned on during the delay: it never snoozes.
            last("last.would", heard);
            return;
        }
        // Set before the request: KS may report the snoozed phase before it answers.
        snoozeSent = true;
        try {
            h.executeCommand("snoozeAlarm", Collections.<String, Object>emptyMap(), (ok, data, error) -> {
                synchronized (TapSnoozePlugin.this) {
                    if (ok) {
                        last("last.snoozed", heard);
                        status(texts.t("status.snoozed", heard), false);
                    } else if ("no alarm is ringing".equals(error)) {
                        // KS stopped or snoozed it in the meantime: nothing left to do.
                        last("last.gone", heard);
                    } else {
                        snoozeSent = false;
                        if (ring == rings) snoozeRequested = false;
                        last("last.failed", heard, error);
                        status(texts.t("status.snoozeFailed", error), true);
                    }
                }
            });
        } catch (RuntimeException e) {
            snoozeSent = false;
            if (ring == rings) snoozeRequested = false;
            status(texts.t("status.snoozeFailed", e.getMessage()), true);
        }
    }

    /**
     * Runs the confirmation off the plugin lock, since preparing a sound file reads storage, and a moment after the
     * snooze: the built-in sound came out choppy once when it started together with a snooze from the screen.
     */
    private void scheduleConfirm(final int count) {
        ScheduledExecutorService t = timer;
        if (t == null) return;
        try {
            t.schedule(new Runnable() {
                @Override
                public void run() {
                    confirm(count);
                }
            }, CONFIRM_AFTER_SNOOZE_MS, TimeUnit.MILLISECONDS);
        } catch (RuntimeException ignored) {
            // The plugin is stopping.
        }
    }

    /** Confirms a snooze the way the settings ask: a sound, a sentence, both or nothing. */
    private void confirm(final int count) {
        final Config c = config;
        if (c.sound()) {
            String error = confirmations.create().play(c.sound, c.soundVolume / 100);
            if (error != null) status(texts.t("status.soundFailed", error), true);
        }
        if (!c.speech()) return;
        long wait = c.sound() ? SPEECH_AFTER_SOUND_MS : 0;
        ScheduledExecutorService t = timer;
        if (t == null) return;
        try {
            t.schedule(new Runnable() {
                @Override
                public void run() {
                    say(c, count);
                }
            }, wait, TimeUnit.MILLISECONDS);
        } catch (RuntimeException ignored) {
            // The plugin is stopping.
        }
    }

    /** Reads the snooze end from KS for {time} and {minutes}, then says the text in the Alarms voice. */
    private void say(final Config c, final int count) {
        final PluginHost h = host;
        if (h == null) return;
        final Texts t = speech;
        h.executeCommand("getAlarmState", Collections.<String, Object>emptyMap(), (ok, data, error) -> {
            Object until = ok && data instanceof Map ? ((Map<?, ?>) data).get("snoozedUntil") : null;
            String template = c.speechText.isEmpty() ? t.t("speech.default") : c.speechText;
            String text = speech(t, template, until instanceof String ? (String) until : null,
                    System.currentTimeMillis(), count);
            if (text.isEmpty()) return;
            Map<String, Object> args = new HashMap<String, Object>();
            args.put("text", text);
            // KS reads the percent as text, like setVolume's.
            args.put("percent", String.valueOf(Math.round(c.speechVolume)));
            h.executeCommand("sayAlarm", args, (said, d, sayError) -> {
                if (!said) status(texts.t("status.speechFailed", sayError), true);
            });
        });
    }

    /**
     * The confirmation text with its placeholders filled in: {time} the snooze end as a local clock time, {minutes}
     * the minutes until then, {count} how often this ring was snoozed and {nth} the same as an ordinal word.
     * snoozedUntil is an ISO 8601 UTC time from KS. A placeholder that cannot be known becomes empty.
     */
    static String speech(Texts t, String template, String snoozedUntil, long nowMs, int count) {
        String text = template.length() > MAX_SPEECH ? template.substring(0, MAX_SPEECH) : template;
        long until = parseUtc(snoozedUntil);
        String minutes = until < 0 ? "" : String.valueOf(Math.max(1, Math.round((until - nowMs) / 60000.0)));
        String time = until < 0 ? "" : spokenTime(t, until);
        text = text.replace("{time}", time).replace("{minutes}", minutes)
                .replace("{count}", count > 0 ? String.valueOf(count) : "")
                .replace("{nth}", count > 0 ? t.ordinal(count) : "");
        return text.replaceAll("\\s{2,}", " ").trim();
    }

    /** A local clock time the way it is said: "6 Uhr 10" or "6 Uhr" in German, "6:10" in English. */
    static String spokenTime(Texts t, long ms) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(ms);
        String pattern = c.get(Calendar.MINUTE) == 0 ? t.t("time.fullHour") : t.t("time.pattern");
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat(pattern, Locale.ROOT);
        return f.format(c.getTime());
    }

    /** Milliseconds since 1970 for a time like 2026-12-08T18:37:16.975Z, or -1. Seconds are enough here. */
    static long parseUtc(String iso) {
        if (iso == null || iso.length() < 19) return -1;
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.ROOT);
        f.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
        try {
            return f.parse(iso.substring(0, 19)).getTime();
        } catch (java.text.ParseException e) {
            return -1;
        }
    }

    private synchronized void stopListening() {
        Listener l = listener;
        listener = null;
        sourceLabel = null;
        if (l != null) l.shutdown();
    }

    private void publishEntities() {
        PluginHost h = host;
        if (h == null) return;
        Texts t = texts;
        try {
            h.publishSwitch("enabled", t.t("entity.enabled"), config.enabled);
            h.publishSwitch("sunrise", t.t("entity.sunrise"), config.sunrise);
            h.publishSwitch("calibrate", t.t("entity.calibrate"), config.calibrate);
        } catch (RuntimeException e) {
            status(e.getMessage(), true);
        }
        if (config.tapLog) {
            synchronized (tapLog) {
                publishText("tap_log", "entity.tapLog", joined(tapLog));
            }
        } else {
            try {
                h.removeTextSensor("tap_log");
            } catch (RuntimeException ignored) {
                // Never published.
            }
        }
    }

    private void publishRingSnoozes() {
        PluginHost h = host;
        if (h == null) return;
        Map<String, Object> meta = new LinkedHashMap<String, Object>();
        meta.put("unit", "");
        meta.put("stateClass", "measurement");
        meta.put("accuracyDecimals", 0);
        try {
            h.publishSensor("ring_snoozes", texts.t("entity.ringSnoozes"), meta, (double) ringSnoozes);
        } catch (RuntimeException ignored) {
            // The session ended.
        }
    }

    /** Sets the Last detection reading from a text key and its arguments. */
    private void last(String key, Object... args) {
        lastDetection = texts.t(key, args);
        publishText("last_detection", "entity.last", lastDetection);
    }

    private void publishText(String key, String nameKey, String value) {
        PluginHost h = host;
        if (h == null) return;
        try {
            h.publishTextSensor(key, texts.t(nameKey), value.length() > 512 ? value.substring(0, 512) : value);
        } catch (RuntimeException ignored) {
            // The session ended or the entity limit was hit.
        }
    }

    private void status(String message, boolean error) {
        PluginHost h = host;
        if (h == null) return;
        try {
            h.status(message, error);
        } catch (RuntimeException ignored) {
            // The session ended.
        }
    }

    static String f1(double v) {
        return String.format(Locale.ROOT, "%.1f", v);
    }

    static String f0(double v) {
        return String.format(Locale.ROOT, "%.0f", v);
    }

    static String signed(double v) {
        return String.format(Locale.ROOT, "%+.0f", v);
    }

    static String clock() {
        Calendar c = Calendar.getInstance();
        return String.format(Locale.ROOT, "%02d:%02d:%02d", c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE),
                c.get(Calendar.SECOND));
    }

    static String clockMs() {
        Calendar c = Calendar.getInstance();
        return String.format(Locale.ROOT, "%02d:%02d:%02d.%03d", c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE),
                c.get(Calendar.SECOND), c.get(Calendar.MILLISECOND));
    }

    private static String joined(Iterable<String> lines) {
        StringBuilder b = new StringBuilder();
        for (String s : lines) b.append(b.length() == 0 ? "" : "\n").append(s);
        return b.toString();
    }

    /** One compact log line per onset: level, jump, band rises and the verdict. tools/deploy.py parses this format. */
    static String tapLine(TapDetector.Onset o, String clock) {
        StringBuilder b = new StringBuilder();
        b.append('T').append(o.seq).append(' ').append(clock)
                .append(" lv").append(f1(o.levelDb))
                .append(" j").append(f1(o.jumpDb))
                .append(" R");
        for (int k = 0; k < BandMeter.BANDS; k++) b.append(k == 0 ? "" : "/").append(signed(o.bandRiseDb[k]));
        b.append(o.tap ? " TAP" : " no:" + o.reason);
        if (o.bassStarted) b.append(" (bass)");
        return b.toString();
    }

    /** What Calibration mode shows: profile, thresholds, background, the last sound and whether it would snooze. */
    static String calibrationText(Texts t, Thresholds th, double floorDb, double loudestDb, TapDetector.Onset last,
            String lastClock) {
        StringBuilder b = new StringBuilder();
        b.append(t.t("cal.profile", t.t("profile." + th.profile.id))).append('\n');
        b.append(t.t("cal.thresholds", f0(th.minLevelDb), f0(th.jumpDb), f0(th.bassRiseDb))).append('\n');
        b.append(t.t("cal.background", f0(floorDb), f0(loudestDb))).append('\n');
        if (last == null) {
            b.append(t.t("cal.none"));
        } else {
            b.append(t.t("cal.onset", lastClock, f0(last.levelDb), f0(last.bandRiseDb[0]))).append('\n');
            b.append(last.tap ? t.t("cal.yes") : t.t("cal.no", t.reason(last.reason)));
        }
        return b.toString();
    }

    /** Reads the microphone on its own thread so plugin callbacks never wait for audio. */
    private final class Listener extends Thread {
        private final String source;
        private volatile boolean stopping;
        private TapDetector.Onset lastOnset;
        private String lastOnsetClock;

        Listener(String source) {
            super("Tap to Snooze microphone");
            this.source = source;
            setDaemon(true);
        }

        void shutdown() {
            stopping = true;
            interrupt();
            try {
                // A read returns within one 20 ms chunk.
                join(1500);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }

        @Override
        public void run() {
            // This thread runs inside the Kiosk Satellite process, so anything escaping it would take the app down.
            Microphone mic = null;
            try {
                PluginHost h = host;
                if (config.stream && h != null) {
                    Microphone ks = streams.create(h);
                    String error = ks.open(source);
                    if (error == null) {
                        mic = ks;
                        opened(this, true, texts.t("source.stream"));
                        long started = System.nanoTime();
                        boolean stalled = listen(mic, true);
                        long seconds = (System.nanoTime() - started) / 1000000000L;
                        if (ks instanceof KsMicrophone) logStream((KsMicrophone) ks, seconds, stalled);
                        mic.close();
                        mic = null;
                        if (!stalled || stopping) return;
                        opened(this, false, texts.t("source.fallback"));
                    } else {
                        ks.close();
                        opened(this, false, texts.t("source.fallback"));
                    }
                } else {
                    opened(this, false, texts.t("source.android"));
                }
                mic = microphones.create();
                String error = mic.open(source);
                if (error != null) {
                    status(texts.t("status.micFailed", source + ": " + error), true);
                    return;
                }
                listen(mic, false);
            } catch (Throwable t) {
                if (!stopping) status(texts.t("status.micStopped", String.valueOf(t)), true);
            } finally {
                if (mic != null) mic.close();
            }
        }

        /** Notes in the Kiosk Satellite log how the stream went: numbers only. */
        private void logStream(KsMicrophone ks, long seconds, boolean stalled) {
            PluginHost h = host;
            if (h == null) return;
            String closed = ks.closedReason();
            try {
                h.log("stream " + seconds + " s, " + ks.gaps() + " missing frames"
                        + (stalled ? ", stalled" + (closed != null ? " (" + closed + ")" : "") + ", Android microphone instead" : ""));
            } catch (RuntimeException ignored) {
                // The session ended.
            }
        }

        /**
         * Feeds the detector until stopped. For the stream, returns true when it closed or sent nothing for
         * {@link #STREAM_STALL_MS} (muted, a web page took the microphone, Battery Saver), so the caller can go on
         * with the Android microphone.
         */
        private boolean listen(Microphone mic, boolean stream) {
            Thresholds th = thresholds;
            final TapDetector detector = new TapDetector(th.minLevelDb, th.jumpDb, th.bassRiseDb, th.bassBalanceDb,
                    new TapDetector.Listener() {
                        @Override
                        public void onOnset(TapDetector.Onset o) {
                            report(o);
                        }
                    });
            BandMeter meter = new BandMeter(Microphone.RATE, new BandMeter.BlockListener() {
                @Override
                public void onBlock(double levelDb, double[] bandDb) {
                    detector.block(levelDb, bandDb);
                }
            });
            short[] buffer = new short[Microphone.RATE / 50];
            long lastStatus = System.nanoTime();
            long lastData = lastStatus;
            while (!stopping) {
                int count = mic.read(buffer);
                if (stopping) return false;
                if (count < 0) {
                    if (stream) return true;
                    status(texts.t("status.micStopped", "Android error " + count), true);
                    return false;
                }
                if (count == 0) {
                    if (stream && System.nanoTime() - lastData > STREAM_STALL_MS * 1000000L) return true;
                    continue;
                }
                lastData = System.nanoTime();
                th = thresholds;
                detector.configure(th.minLevelDb, th.jumpDb, th.bassRiseDb, th.bassBalanceDb);
                detector.bassOnsets(config.bassOnsets);
                meter.feed(buffer, count);
                long now = System.nanoTime();
                if (now - lastStatus >= STATUS_INTERVAL_MS * 1000000L) {
                    lastStatus = now;
                    double loudest = meter.takeMaxDb();
                    if (config.calibrate) {
                        publishText("calibration", "entity.calibration",
                                calibrationText(texts, th, meter.floorDb(), loudest, lastOnset, lastOnsetClock));
                    }
                }
            }
            return false;
        }

        /** Acts on taps and mentions the other onsets loud enough to matter. Quiet ones would only flood the readings. */
        private void report(TapDetector.Onset o) {
            if (o.levelDb < thresholds.minLevelDb - MENTION_BELOW_DB) return;
            String heard = clock();
            lastOnset = o;
            lastOnsetClock = heard;
            if (config.tapLog) {
                String line = tapLine(o, clockMs()) + (o.tap && intercomMasking() ? " (intercom)" : "");
                String text;
                // The log outlives this listener; a closing listener and a new one may briefly overlap.
                synchronized (tapLog) {
                    tapLog.addLast(line);
                    while (tapLog.size() > TAP_LOG_LINES) tapLog.removeFirst();
                    text = joined(tapLog);
                }
                publishText("tap_log", "entity.tapLog", text);
            }
            if (o.tap) onTap();
            else if (config.calibrate || o.levelDb >= thresholds.minLevelDb) last("last.rejected", heard, texts.reason(o.reason));
        }
    }
}
