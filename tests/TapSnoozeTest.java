// SPDX-License-Identifier: Apache-2.0
package ks.tapsnooze;

import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import me.jxl.kiosk.plugins.PluginHost;

public final class TapSnoozeTest {
    static class Host implements PluginHost {
        final List<String> commands = new CopyOnWriteArrayList<>();
        final List<String> subscriptions = new CopyOnWriteArrayList<>();
        final List<String> statuses = new CopyOnWriteArrayList<>();
        final Map<String, String> texts = Collections.synchronizedMap(new HashMap<String, String>());
        final List<Map<String, Object>> updates = new CopyOnWriteArrayList<>();
        final List<Map<String, Object>> said = new CopyOnWriteArrayList<>();
        final Map<String, String[]> choices = Collections.synchronizedMap(new HashMap<String, String[]>());
        final Map<String, Double> sensors = Collections.synchronizedMap(new HashMap<String, Double>());
        final Map<String, String> names = Collections.synchronizedMap(new HashMap<String, String>());
        final List<String> results = new CopyOnWriteArrayList<>();
        volatile String alarmPhase = "idle";
        volatile String snoozedUntil;
        volatile String alarmAt;
        volatile String device = "cronos";
        /** Kiosk Satellite 2026.12.16 and later list endAlarmSunrise; older ones refuse it. */
        volatile boolean listsSunrise;
        volatile boolean sunriseWorks = true;

        public void executeCommand(String command, Map<String, Object> arguments, CommandCallback callback) {
            commands.add(command);
            if ("getAlarmState".equals(command)) {
                Map<String, Object> state = new HashMap<>();
                state.put("phase", alarmPhase);
                state.put("snoozedUntil", snoozedUntil);
                state.put("at", alarmAt);
                callback.onResult(true, state, null);
            } else if ("getHostApi".equals(command)) {
                List<String> names = new ArrayList<>(Arrays.asList("getHostApi", "getAlarmState", "snoozeAlarm", "sayAlarm"));
                if (listsSunrise) names.add("endAlarmSunrise");
                callback.onResult(true, Collections.singletonMap("commands", names), null);
            } else if ("endAlarmSunrise".equals(command)) {
                if (!listsSunrise || !sunriseWorks) {
                    callback.onResult(false, null, "Command is not available through this plugin session");
                } else if (!"sunrise".equals(alarmPhase)) {
                    callback.onResult(false, null, "no sunrise is going");
                } else {
                    alarmPhase = "idle";
                    callback.onResult(true, null, null);
                }
            } else if ("getDeviceInfo".equals(command)) {
                callback.onResult(true, Collections.singletonMap("device", device), null);
            } else {
                if ("sayAlarm".equals(command)) said.add(new HashMap<>(arguments));
                callback.onResult(true, null, null);
            }
        }
        public void subscribe(String event) { subscriptions.add(event); }
        public void status(String message, boolean error) { statuses.add((error ? "ERROR " : "") + message); }
        public void showWindow(String title, String message, String button) {}
        public void hideWindow() {}
        public void log(String message) {}
        public void publishSwitch(String key, String name, boolean state) { names.put("switch." + key, name); }
        public void publishTextSensor(String key, String name, String state) {
            texts.put(key, state);
            names.put("text_sensor." + key, name);
        }
        public void removeTextSensor(String key) { texts.remove(key); }
        public void publishSensor(String key, String name, Map<String, Object> metadata, Double state) {
            sensors.put(key, state);
            names.put("sensor." + key, name);
        }
        public void setSettingChoices(String key, String[] ids, String[] labels) {
            choices.put(key, ids);
            choices.put(key + ".labels", labels);
        }
        public boolean setupResult(String run, String state, String message) {
            results.add(run + " " + state + " " + message);
            return true;
        }
        public void updateSettings(Map<String, Object> values) { updates.add(new HashMap<>(values)); }
        String lastStatus() { return statuses.isEmpty() ? "" : statuses.get(statuses.size() - 1); }
    }

    /** Fake microphone: quiet noise, with a count of how many are open right now. Set taps to play some taps. */
    static final class Mic implements Microphone {
        static final AtomicInteger open = new AtomicInteger();
        static final List<String> opened = new CopyOnWriteArrayList<>();
        static final AtomicInteger taps = new AtomicInteger();
        private final Random random = new Random(1);
        private boolean isOpen;
        private int reads;

        public String open(String source) {
            opened.add(source);
            open.incrementAndGet();
            isOpen = true;
            return null;
        }
        public int read(short[] buffer) {
            try {
                Thread.sleep(5);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            for (int i = 0; i < buffer.length; i++) buffer[i] = (short) (random.nextGaussian() * 30);
            // Leave the detector a few reads of background before each tap.
            if (++reads > 10 && taps.get() > 0) {
                taps.decrementAndGet();
                reads = 0;
                tap(buffer, 0, 3000, 99);
            }
            return buffer.length;
        }
        public void close() {
            if (isOpen) open.decrementAndGet();
            isOpen = false;
        }
    }

    public static void main(String[] args) throws Exception {
        Locale.setDefault(Locale.ENGLISH);
        micOnlyWhileRinging();
        calibrationOpensMicAndTurnsOff();
        disabledKeepsMicClosed();
        bandMeterSplitsLowAndHigh();
        detectorAcceptsTaps();
        detectorRejectsClapsRumbleAndQuietTaps();
        detectorAcceptsClippedSlap();
        detectorHearsTapsThroughAlarm();
        bassOnsetsHearLightTapsThroughAlarm();
        tapSnoozesRingingAlarmOnce();
        tapEndsSunrise();
        sunriseSpeechStartsBeforeTheEnd();
        sunriseFollowsItsSwitch();
        sunriseLeftAloneOnOlderKiosk();
        calibrationNeverSnoozes();
        stoppedDuringDelayIsLeftAlone();
        calibrationDuringDelayNeverSnoozes();
        announcementMasksTaps();
        snoozeIsConfirmed();
        otherSnoozesConfirmedOnlyWhenAsked();
        pickersAreListed();
        speechTextIsFilledIn();
        profilesPickThresholds();
        calibrationShowsVerdict();
        ringSnoozesAreCounted();
        shownTextsAreEnglishSpeechFollowsLanguage();
        streamIsUsedWhenTurnedOn();
        streamIsOffByDefault();
        pausedStreamFallsBackToAndroid();
        missingStreamFallsBackToAndroid();
        ksMicrophoneSettlesAndCountsGaps();
        System.out.println("TapSnoozeTest passed");
    }

    /** Fake confirmation player: records what it was asked to play. */
    static final class Confirm implements ConfirmationPlayer {
        static final List<String> played = new CopyOnWriteArrayList<>();
        public String play(String sound, double volume) {
            played.add("[" + sound + "]@" + Math.round(volume * 100));
            return null;
        }
        public List<String> sounds() {
            return Arrays.asList("chime.ogg", "State_Bluetooth connected_quiter.mp3");
        }
    }

    static TapSnoozePlugin plugin() {
        // The test host has no openMicrophone, like a kiosk without the capability: the real stream falls back.
        return new TapSnoozePlugin(Mic::new, KsMicrophone::new, Confirm::new);
    }

    /** Fake Kiosk Satellite stream: works like Mic, or stays silent (paused) with stall set. */
    static final class StreamMic implements Microphone {
        static final AtomicInteger open = new AtomicInteger();
        static volatile boolean stall;
        private final Mic inner = new Mic();
        private boolean isOpen;

        public String open(String source) {
            open.incrementAndGet();
            isOpen = true;
            return null;
        }
        public int read(short[] buffer) {
            if (!stall) return inner.read(buffer);
            try {
                Thread.sleep(20);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return 0;
        }
        public void close() {
            if (isOpen) open.decrementAndGet();
            isOpen = false;
        }
    }

    static TapSnoozePlugin streamPlugin() {
        return new TapSnoozePlugin(Mic::new, h -> new StreamMic(), Confirm::new);
    }

    static Map<String, Object> settings(Object... pairs) {
        Map<String, Object> s = new HashMap<>();
        for (int i = 0; i < pairs.length; i += 2) s.put((String) pairs[i], pairs[i + 1]);
        return s;
    }

    static void phase(TapSnoozePlugin p, String phase) {
        p.onEvent("ks.alarm.state", Collections.<String, Object>singletonMap("phase", phase));
    }

    static void waitFor(java.util.function.BooleanSupplier condition, String what) throws InterruptedException {
        for (int i = 0; i < 200 && !condition.getAsBoolean(); i++) Thread.sleep(10);
        check(condition.getAsBoolean(), what);
    }

    static void micOnlyWhileRinging() throws Exception {
        Host host = new Host();
        TapSnoozePlugin p = plugin();
        p.start(host, settings());
        check(host.subscriptions.contains("alarm.state"), "subscribes to alarm.state");
        check(!p.listening(), "closed while idle");
        phase(p, "sunrise");
        check(!p.listening(), "closed during sunrise");
        phase(p, "ringing");
        waitFor(() -> Mic.open.get() == 1, "mic opens while ringing");
        phase(p, "snoozed");
        check(!p.listening() && Mic.open.get() == 0, "mic closes when snoozed");
        phase(p, "ringing");
        waitFor(() -> Mic.open.get() == 1, "mic opens again on the next ring");
        phase(p, "idle");
        check(Mic.open.get() == 0, "mic closes when the alarm ends");
        check(!host.commands.contains("snoozeAlarm"), "a quiet room never snoozes");
        p.stop();
    }

    static void calibrationOpensMicAndTurnsOff() throws Exception {
        Host host = new Host();
        TapSnoozePlugin p = plugin();
        p.start(host, settings("calibrate", true, "calibrateMinutes", 1));
        waitFor(() -> Mic.open.get() == 1, "calibration opens the mic without an alarm");
        p.onEvent("switch.calibrate", Collections.<String, Object>singletonMap("on", false));
        check(Mic.open.get() == 0, "turning calibration off closes the mic");
        check(host.updates.contains(Collections.singletonMap("calibrate", false)), "switch saves the setting");
        p.stop();
        check(Mic.open.get() == 0, "stop releases the mic");
    }

    static void disabledKeepsMicClosed() throws Exception {
        Host host = new Host();
        TapSnoozePlugin p = plugin();
        p.start(host, settings("enabled", false));
        phase(p, "ringing");
        Thread.sleep(50);
        check(Mic.open.get() == 0 && !p.listening(), "disabled keeps the mic closed while ringing");
        p.stop();
    }

    // Analyzer tests use synthetic signals at 16 kHz.
    static final int RATE = 16000;

    static short[] noise(int ms, double level, long seed) {
        Random r = new Random(seed);
        short[] s = new short[RATE * ms / 1000];
        for (int i = 0; i < s.length; i++) s[i] = (short) (r.nextGaussian() * level);
        return s;
    }

    /** Adds a decaying sine burst at startMs. */
    static void burst(short[] s, int startMs, double freq, double amp, double decayMs) {
        int start = RATE * startMs / 1000;
        for (int i = start; i < s.length; i++) {
            double t = (i - start) / (double) RATE;
            double v = s[i] + amp * Math.exp(-t * 1000 / decayMs) * Math.sin(2 * Math.PI * freq * t);
            s[i] = (short) Math.max(-32768, Math.min(32767, v));
        }
    }

    /** Loudest block per band while feeding a signal. */
    static double[] bandPeaks(short[] signal) {
        double[] peak = {-200, -200, -200, -200};
        BandMeter m = new BandMeter(RATE, (level, band) -> {
            for (int k = 0; k < band.length; k++) peak[k] = Math.max(peak[k], band[k]);
        });
        for (int i = 0; i < signal.length; i += 320) m.feed(Arrays.copyOfRange(signal, i, Math.min(signal.length, i + 320)), Math.min(320, signal.length - i));
        return peak;
    }

    static void bandMeterSplitsLowAndHigh() {
        short[] tap = noise(3000, 30, 2);
        burst(tap, 2000, 90, 8000, 15);
        double[] t = bandPeaks(tap);
        check(t[0] > t[3] + 20, "a 90 Hz thump is low: " + t[0] + " vs " + t[3]);
        short[] clap = noise(3000, 30, 3);
        burst(clap, 2000, 3000, 8000, 10);
        double[] c = bandPeaks(clap);
        check(c[3] > c[0] + 20, "a 3 kHz click is high: " + c[3] + " vs " + c[0]);
        BandMeter m = new BandMeter(RATE, (level, band) -> { });
        short[] quiet = noise(2000, 30, 4);
        m.feed(quiet, quiet.length);
        check(Math.abs(m.floorDb() - BandMeter.db(30)) < 3, "background level: " + m.floorDb());
        check(m.takeMaxDb() >= m.floorDb() && m.takeMaxDb() == BandMeter.SILENCE_DB, "loudest resets once taken");
    }

    // Tap detector tests. Levels follow Phase 0: room noise about -85 dBFS, light taps -50 to -3 dBFS.

    static double amp(double dbfs) {
        return 32768 * Math.pow(10, dbfs / 20);
    }

    /** A tap on the housing: a decaying thump around 90 Hz plus a short broadband click, peak about dbfs. */
    static void tap(short[] s, int start, double peak, long seed) {
        Random r = new Random(seed);
        for (int i = start; i < s.length; i++) {
            double t = (i - start) / (double) RATE;
            double v = s[i] + peak * Math.exp(-t * 1000 / 20) * Math.sin(2 * Math.PI * 90 * t)
                    + peak * 0.5 * Math.exp(-t * 1000 / 4) * r.nextGaussian();
            s[i] = (short) Math.max(-32768, Math.min(32767, v));
        }
    }

    static void tapAt(short[] s, int ms, double dbfs, long seed) {
        tap(s, RATE * ms / 1000, amp(dbfs), seed);
    }

    static List<TapDetector.Onset> detect(short[] signal) {
        return detect(signal, false);
    }

    static List<TapDetector.Onset> detect(short[] signal, boolean bass) {
        List<TapDetector.Onset> onsets = new ArrayList<>();
        TapDetector d = new TapDetector(-48, 15, 30, 25, onsets::add);
        d.bassOnsets(bass);
        BandMeter a = new BandMeter(RATE, d::block);
        for (int i = 0; i < signal.length; i += 320) a.feed(Arrays.copyOfRange(signal, i, Math.min(signal.length, i + 320)), Math.min(320, signal.length - i));
        return onsets;
    }

    static List<TapDetector.Onset> taps(List<TapDetector.Onset> onsets) {
        List<TapDetector.Onset> t = new ArrayList<>();
        for (TapDetector.Onset o : onsets) if (o.tap) t.add(o);
        return t;
    }

    static void detectorAcceptsTaps() {
        short[] s = noise(4000, amp(-85), 10);
        tapAt(s, 1000, -40, 11);
        tapAt(s, 1150, -40, 12); // within the refractory time: the same tap
        tapAt(s, 2000, -10, 13);
        tapAt(s, 3000, -3, 14);
        List<TapDetector.Onset> t = taps(detect(s));
        check(t.size() == 3, "three taps, got " + t.size());
        check(Math.abs(t.get(0).atMs - 1000) < 15, "tap found at its onset: " + t.get(0).atMs);
        check(TapSnoozePlugin.tapLine(t.get(0), "x").endsWith(" TAP"), "tap line: " + TapSnoozePlugin.tapLine(t.get(0), "x"));
    }

    /** A slap that clips: strong bass, but the clipped click lifts the treble far more. */
    static void detectorAcceptsClippedSlap() {
        short[] s = noise(3000, amp(-85), 40);
        burst(s, 1000, 90, amp(-45), 20);
        for (int i = RATE, k = 0; i < RATE + RATE / 20; i++, k++) {
            double t = k / (double) RATE;
            double v = s[i] + 60000 * Math.min(1, t / 0.001) * Math.exp(-t * 1000 / 8) * Math.sin(2 * Math.PI * 4000 * t);
            s[i] = (short) Math.max(-32768, Math.min(32767, v));
        }
        List<TapDetector.Onset> o = detect(s);
        check(!o.isEmpty() && o.get(0).bassBalanceDb() < -25, "treble heavy slap: " + (o.isEmpty() ? "" : TapSnoozePlugin.tapLine(o.get(0), "")));
        check(o.get(0).tap, "a loud treble heavy slap is a tap");
    }

    static void detectorRejectsClapsRumbleAndQuietTaps() {
        // A clap a metre away: treble that builds up over a few milliseconds and brings almost no bass.
        short[] clap = noise(3000, amp(-85), 20);
        for (int i = RATE, k = 0; i < RATE + RATE / 20; i++, k++) {
            double t = k / (double) RATE;
            clap[i] += (short) (amp(-20) * Math.min(1, t / 0.003) * Math.exp(-t * 1000 / 10) * Math.sin(2 * Math.PI * 3000 * t));
        }
        List<TapDetector.Onset> c = detect(clap);
        check(taps(c).isEmpty(), "a clap is not a tap: " + (c.isEmpty() ? "" : TapSnoozePlugin.tapLine(c.get(0), "")));
        check(!c.isEmpty() && c.get(0).reason.length() > 0, "the clap onset is rejected with a reason");

        short[] rumble = noise(3000, amp(-85), 21);
        burst(rumble, 1000, 60, amp(-60), 40);
        check(taps(detect(rumble)).isEmpty(), "room rumble is not a tap");

        short[] faint = noise(3000, amp(-85), 22);
        tapAt(faint, 1000, -62, 23);
        List<TapDetector.Onset> f = detect(faint);
        check(taps(f).isEmpty(), "a tap below the level is ignored");
        check(!f.isEmpty() && "quiet".equals(f.get(0).reason), "rejected as quiet");
    }

    /**
     * An alarm-like tone: 800 and 1600 Hz pulsed every 120 ms, peaks about -25 dBFS. Each pulse fades in and out over
     * 3 ms, like played audio; in Phase 0 the real tone's edges lifted the bass 15 to 40 dB less than the mids.
     */
    static short[] alarm(int ms, long seed) {
        short[] s = noise(ms, amp(-85), seed);
        double a = amp(-28);
        double ramp = 0.003;
        for (int i = 0; i < s.length; i++) {
            double t = i / (double) RATE;
            double inPulse = t % 0.240;
            if (inPulse >= 0.120) continue;
            double edge = Math.min(1, Math.min(inPulse, 0.120 - inPulse) / ramp);
            double gain = 0.5 - 0.5 * Math.cos(Math.PI * edge);
            s[i] = (short) (s[i] + gain * a * (Math.sin(2 * Math.PI * 800 * t) + 0.7 * Math.sin(2 * Math.PI * 1600 * t)));
        }
        return s;
    }

    static void bassOnsetsHearLightTapsThroughAlarm() {
        check(new TapSnoozePlugin.Config(settings()).bassOnsets, "bass onsets are on by default");
        check(!new TapSnoozePlugin.Config(settings("bassOnsets", false)).bassOnsets, "bass onsets can be turned off");
        check(taps(detect(alarm(6000, 50), true)).isEmpty(), "bass onsets: the alarm alone is still no tap");
        for (double level : new double[] {-30, -36}) {
            short[] s = alarm(4000, 51);
            tapAt(s, 2050, level, 52);
            List<TapDetector.Onset> full = taps(detect(s, false));
            List<TapDetector.Onset> bass = taps(detect(s, true));
            check(full.isEmpty(), "a light tap at " + level + " dBFS is lost in the alarm without bass onsets: " + full.size());
            check(bass.size() == 1 && bass.get(0).bassStarted, "bass onsets hear the light tap at " + level + " dBFS: " + bass.size());
            check(TapSnoozePlugin.tapLine(bass.get(0), "x").endsWith(" TAP (bass)"), "marked in the tap log");
        }
        short[] clap = noise(3000, amp(-85), 53);
        for (int i = RATE, k = 0; i < RATE + RATE / 20; i++, k++) {
            double t = k / (double) RATE;
            clap[i] += (short) (amp(-20) * Math.min(1, t / 0.003) * Math.exp(-t * 1000 / 10) * Math.sin(2 * Math.PI * 3000 * t));
        }
        check(taps(detect(clap, true)).isEmpty(), "bass onsets: a clap is still no tap");
        short[] rumble = noise(3000, amp(-85), 54);
        burst(rumble, 1000, 60, amp(-60), 40);
        check(taps(detect(rumble, true)).isEmpty(), "bass onsets: room rumble is still no tap");
    }

    static void detectorHearsTapsThroughAlarm() {
        List<TapDetector.Onset> quiet = detect(alarm(4000, 30));
        check(taps(quiet).isEmpty(), "the alarm's own edges are not taps, got " + taps(quiet).size());
        short[] s = alarm(4000, 31);
        tapAt(s, 2050, -10, 32);
        List<TapDetector.Onset> t = taps(detect(s));
        check(t.size() == 1, "one tap through the alarm, got " + t.size() + (t.size() > 1 ? " " + t.get(0).atMs + " " + TapSnoozePlugin.tapLine(t.get(0), "") + " / " + t.get(1).atMs + " " + TapSnoozePlugin.tapLine(t.get(1), "") : ""));
    }

    static void phase(TapSnoozePlugin p, Host host, String phase) {
        host.alarmPhase = phase;
        phase(p, phase);
    }

    static void tapSnoozesRingingAlarmOnce() throws Exception {
        Host host = new Host();
        TapSnoozePlugin p = plugin();
        p.start(host, settings("snoozeDelayMs", 100));
        phase(p, host, "ringing");
        waitFor(() -> Mic.open.get() == 1, "mic opens while ringing");
        Mic.taps.set(3);
        waitFor(() -> host.commands.contains("snoozeAlarm"), "a tap snoozes");
        waitFor(() -> Mic.taps.get() == 0, "all taps played");
        Thread.sleep(100);
        check(Collections.frequency(host.commands, "snoozeAlarm") == 1, "one ring is snoozed once: " + host.commands);
        check(host.texts.getOrDefault("last_detection", "").endsWith(", snoozed"), "last detection shown: " + host.texts);
        phase(p, host, "snoozed");
        check(Mic.open.get() == 0, "mic closes when snoozed");
        phase(p, host, "ringing");
        waitFor(() -> Mic.open.get() == 1, "mic opens on the next ring");
        Mic.taps.set(1);
        waitFor(() -> Collections.frequency(host.commands, "snoozeAlarm") == 2, "the next ring can be snoozed again");
        p.stop();
        Mic.taps.set(0);
    }

    static Host newKiosk() {
        Host host = new Host();
        host.listsSunrise = true;
        return host;
    }

    /** A tap during the sunrise ends it once, confirmed with the sound only; the ring that follows snoozes as usual. */
    static void tapEndsSunrise() throws Exception {
        Confirm.played.clear();
        Host host = newKiosk();
        TapSnoozePlugin p = plugin();
        p.start(host, settings("snoozeDelayMs", 50, "confirmMode", "both", "confirmAnySnooze", true));
        check(p.sunriseSupported(), "reads endAlarmSunrise from getHostApi");
        phase(p, host, "sunrise");
        waitFor(() -> Mic.open.get() == 1, "mic opens during the sunrise");
        Mic.taps.set(3);
        waitFor(() -> host.commands.contains("endAlarmSunrise"), "a tap ends the sunrise");
        waitFor(() -> Mic.taps.get() == 0, "all taps played");
        Thread.sleep(100);
        check(Collections.frequency(host.commands, "endAlarmSunrise") == 1, "one sunrise is ended once: " + host.commands);
        check(!host.commands.contains("snoozeAlarm"), "a sunrise is never snoozed");
        check(host.texts.getOrDefault("last_detection", "").endsWith("sunrise ended"), "shown: " + host.texts);
        waitFor(() -> !Confirm.played.isEmpty(), "the sound confirms");
        Thread.sleep(TapSnoozePlugin.SPEECH_AFTER_SOUND_MS + 200);
        check(Confirm.played.size() == 1 && host.said.isEmpty(), "sound only, no speech: " + Confirm.played + host.said);
        phase(p, host, "idle");
        check(Mic.open.get() == 0, "mic closes after the sunrise");
        phase(p, host, "ringing");
        waitFor(() -> Mic.open.get() == 1, "mic opens when the alarm rings");
        Mic.taps.set(1);
        waitFor(() -> host.commands.contains("snoozeAlarm"), "the ring snoozes as usual");
        p.stop();
        Mic.taps.set(0);
    }

    /** KS speaks only while an alarm is going, so the sunrise sentence starts before the sunrise ends. */
    static void sunriseSpeechStartsBeforeTheEnd() throws Exception {
        Confirm.played.clear();
        Host host = newKiosk();
        host.alarmAt = isoIn(10 * 60000 + 20000);
        TapSnoozePlugin p = plugin();
        p.start(host, settings("snoozeDelayMs", 50, "confirmMode", "off", "confirmSunriseMode", "both",
                "speechLanguage", "en", "confirmationSpeechVolume", 40));
        phase(p, host, "sunrise");
        waitFor(() -> Mic.open.get() == 1, "mic opens during the sunrise");
        Mic.taps.set(1);
        waitFor(() -> host.commands.contains("endAlarmSunrise"), "the sunrise ends after the speech");
        check(host.commands.indexOf("sayAlarm") >= 0
                && host.commands.indexOf("sayAlarm") < host.commands.indexOf("endAlarmSunrise"), "speech first: " + host.commands);
        String text = (String) host.said.get(0).get("text");
        check(text.startsWith("Sunrise ended. Alarm at ") && text.endsWith("."), "the sunrise sentence: " + text);
        check(text.matches(".* \\d{1,2}:\\d{2}\\."), "ring time filled in: " + text);
        check(Confirm.played.size() == 1, "and the sound: " + Confirm.played);
        check(TapSnoozePlugin.speech(Texts.of("de"), "Sonnenaufgang beendet. Wecker um {time}.", "2026-12-14T05:30:00Z",
                0, 0).startsWith("Sonnenaufgang beendet. Wecker um "), "German default form");
        p.stop();
        Mic.taps.set(0);
    }

    /** Tap to Snooze sunrise and Tap to Snooze alarms work on their own. */
    static void sunriseFollowsItsSwitch() throws Exception {
        Host host = newKiosk();
        TapSnoozePlugin p = plugin();
        p.start(host, settings("sunrise", false));
        phase(p, host, "sunrise");
        Thread.sleep(50);
        check(!p.listening(), "sunrise off keeps the mic closed during the sunrise");
        phase(p, host, "ringing");
        waitFor(() -> Mic.open.get() == 1, "alarms still on");
        phase(p, host, "idle");
        p.onEvent("switch.sunrise", Collections.<String, Object>singletonMap("on", true));
        check(host.updates.contains(Collections.singletonMap("sunrise", true)), "the switch saves the setting");
        p.onEvent("switch.enabled", Collections.<String, Object>singletonMap("on", false));
        phase(p, host, "sunrise");
        waitFor(() -> Mic.open.get() == 1, "sunrise alone opens the mic during the sunrise");
        phase(p, host, "ringing");
        Thread.sleep(50);
        check(!p.listening() && Mic.open.get() == 0, "alarms off keeps the mic closed while ringing");
        check(host.names.get("switch.enabled").equals("Tap to Snooze alarms")
                && host.names.get("switch.sunrise").equals("Tap to Snooze sunrise"), "switch names: " + host.names);
        p.stop();
    }

    /** Kiosk Satellite 2026.12.15 and older: nothing changes, and a refused call closes the mic for good. */
    static void sunriseLeftAloneOnOlderKiosk() throws Exception {
        Host old = new Host();
        TapSnoozePlugin p = plugin();
        p.start(old, settings());
        phase(p, old, "sunrise");
        Thread.sleep(50);
        check(!p.sunriseSupported() && !p.listening(), "old kiosk: mic closed during the sunrise");
        check(old.lastStatus().contains("opens only while an alarm rings"), "status as before: " + old.lastStatus());
        p.stop();

        Host refusing = newKiosk();
        refusing.sunriseWorks = false;
        TapSnoozePlugin q = plugin();
        q.start(refusing, settings("snoozeDelayMs", 50));
        phase(q, refusing, "sunrise");
        waitFor(() -> Mic.open.get() == 1, "mic opens during the sunrise");
        Mic.taps.set(1);
        waitFor(() -> refusing.commands.contains("endAlarmSunrise"), "tries to end the sunrise");
        waitFor(() -> Mic.open.get() == 0, "a refused call closes the mic");
        check(!q.sunriseSupported(), "and leaves later sunrises alone");
        check(!refusing.commands.contains("snoozeAlarm"), "nothing snoozed");
        q.stop();
        Mic.taps.set(0);
    }

    static void calibrationNeverSnoozes() throws Exception {
        Host host = new Host();
        TapSnoozePlugin p = plugin();
        p.start(host, settings("calibrate", true, "snoozeDelayMs", 100));
        phase(p, host, "ringing");
        waitFor(() -> Mic.open.get() == 1, "mic open in calibration");
        Mic.taps.set(2);
        waitFor(() -> host.texts.getOrDefault("last_detection", "").contains("would snooze"), "calibration shows the tap");
        check(!host.commands.contains("snoozeAlarm"), "calibration never snoozes");
        p.stop();
        Mic.taps.set(0);
    }

    /** Calibration mode turned on between the tap and the snooze still keeps its promise. */
    static void calibrationDuringDelayNeverSnoozes() throws Exception {
        Host host = new Host();
        TapSnoozePlugin p = plugin();
        p.start(host, settings("snoozeDelayMs", 400));
        phase(p, host, "ringing");
        waitFor(() -> Mic.open.get() == 1, "mic open while ringing");
        Mic.taps.set(1);
        waitFor(() -> Mic.taps.get() == 0, "tap played");
        p.onEvent("switch.calibrate", Collections.<String, Object>singletonMap("on", true));
        waitFor(() -> host.texts.getOrDefault("last_detection", "").contains("would snooze"), "shown as a dry run");
        Thread.sleep(500);
        check(!host.commands.contains("snoozeAlarm"), "no snooze after calibration was turned on");
        p.stop();
        Mic.taps.set(0);
    }

    /** A finger presses Stop: the tap it makes must not snooze the alarm KS has stopped by then. */
    static void stoppedDuringDelayIsLeftAlone() throws Exception {
        Host host = new Host();
        TapSnoozePlugin p = plugin();
        p.start(host, settings("snoozeDelayMs", 400));
        phase(p, host, "ringing");
        waitFor(() -> Mic.open.get() == 1, "mic open while ringing");
        Mic.taps.set(1);
        waitFor(() -> Mic.taps.get() == 0, "tap played");
        Thread.sleep(50);
        // KS reports the stop before the delay ends; its event may come late, the fresh state read does not.
        host.alarmPhase = "idle";
        waitFor(() -> host.texts.getOrDefault("last_detection", "").contains("no longer rings"), "the tap is left alone");
        check(!host.commands.contains("snoozeAlarm"), "a stopped alarm is not snoozed");
        p.stop();
        Mic.taps.set(0);
    }

    /** An announcement from Home Assistant plays as intercom "listening": its voice must not snooze. */
    static void announcementMasksTaps() throws Exception {
        Host host = new Host();
        TapSnoozePlugin p = plugin();
        p.start(host, settings("snoozeDelayMs", 50));
        check(host.subscriptions.contains("intercom.state"), "follows the intercom");
        p.onEvent("ks.intercom.state", Collections.<String, Object>singletonMap("state", "listening"));
        phase(p, host, "ringing");
        waitFor(() -> Mic.open.get() == 1, "mic open while ringing");
        Mic.taps.set(1);
        waitFor(() -> host.texts.getOrDefault("last_detection", "").contains("announcement"), "tap during announcement left alone");
        p.onEvent("ks.intercom.state", Collections.<String, Object>singletonMap("state", "idle"));
        check(p.intercomMasking(), "still masked just after the announcement");
        Thread.sleep(TapSnoozePlugin.INTERCOM_GRACE_MS + 100);
        check(!p.intercomMasking(), "unmasked after the grace time");
        Mic.taps.set(1);
        waitFor(() -> host.commands.contains("snoozeAlarm"), "a tap after the announcement snoozes");
        p.stop();
        Mic.taps.set(0);
    }

    static void snoozeIsConfirmed() throws Exception {
        Confirm.played.clear();
        Host host = new Host();
        TapSnoozePlugin p = plugin();
        p.start(host, settings("snoozeDelayMs", 50));
        phase(p, host, "ringing");
        waitFor(() -> Mic.open.get() == 1, "mic open while ringing");
        Mic.taps.set(1);
        waitFor(() -> host.commands.contains("snoozeAlarm"), "a tap snoozes");
        phase(p, host, "snoozed"); // KS reports the snooze
        waitFor(() -> !Confirm.played.isEmpty(), "the default confirms with a sound");
        check(Confirm.played.get(0).equals("[]@25"), "built-in sound at 25 %: " + Confirm.played);
        check(host.said.isEmpty(), "the default says nothing");
        p.stop();

        Confirm.played.clear();
        Host speak = new Host();
        speak.snoozedUntil = isoIn(9 * 60000 + 20000);
        TapSnoozePlugin q = plugin();
        q.start(speak, settings("snoozeDelayMs", 50, "confirmMode", "both",
                "confirmationSound", "State_Bluetooth connected_quiter.mp3", "confirmationText", "Schlummern, {minutes} Minuten.",
                "confirmationSoundVolume", 40, "confirmationSpeechVolume", 35));
        phase(q, speak, "ringing");
        waitFor(() -> Mic.open.get() == 1, "mic open while ringing");
        Mic.taps.set(1);
        waitFor(() -> speak.commands.contains("snoozeAlarm"), "a tap snoozes");
        phase(q, speak, "snoozed");
        waitFor(() -> !speak.said.isEmpty(), "the speech follows the sound");
        check(Confirm.played.equals(Collections.singletonList("[State_Bluetooth connected_quiter.mp3]@40")), "the chosen file: " + Confirm.played);
        check("Schlummern, 9 Minuten.".equals(speak.said.get(0).get("text")), "minutes filled in: " + speak.said.get(0));
        check("35".equals(speak.said.get(0).get("percent")), "speech percent sent as text: " + speak.said.get(0));
        q.stop();
        Mic.taps.set(0);
    }

    /** A snooze from the screen is confirmed only with Confirm every snooze, and even with taps turned off. */
    static void otherSnoozesConfirmedOnlyWhenAsked() throws Exception {
        Confirm.played.clear();
        Host host = new Host();
        TapSnoozePlugin p = plugin();
        p.start(host, settings());
        phase(p, host, "ringing");
        phase(p, host, "snoozed");
        Thread.sleep(100);
        check(Confirm.played.isEmpty(), "a snooze from elsewhere is not confirmed by default");
        p.stop();

        Host any = new Host();
        TapSnoozePlugin q = plugin();
        q.start(any, settings("confirmAnySnooze", true, "enabled", false));
        phase(q, any, "ringing");
        phase(q, any, "snoozed");
        waitFor(() -> Confirm.played.size() == 1, "every snooze is confirmed when asked");
        phase(q, any, "idle");
        Thread.sleep(50);
        check(Confirm.played.size() == 1, "ending a snooze is not confirmed");
        q.stop();
    }

    static String isoIn(long ms) {
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.ROOT);
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        return f.format(new Date(System.currentTimeMillis() + ms));
    }

    static void pickersAreListed() throws Exception {
        Host host = new Host();
        TapSnoozePlugin p = plugin();
        p.start(host, settings());
        check(Arrays.asList("builtin", "chime.ogg", "State_Bluetooth connected_quiter.mp3")
                .equals(Arrays.asList(host.choices.get("confirmationSound"))), "sounds: " + Arrays.toString(host.choices.get("confirmationSound")));
        check("Built-in sound".equals(host.choices.get("confirmationSound.labels")[0]), "built-in labelled");
        check("chime".equals(host.choices.get("confirmationSound.labels")[1]), "file shown without extension");
        check(Arrays.asList("sound", "speech", "both", "off").equals(Arrays.asList(host.choices.get("confirmMode"))), "modes");
        check(Arrays.asList("auto", "cronos", "crown", "generic").equals(Arrays.asList(host.choices.get("profile"))), "profiles");
        check(host.choices.get("profile.labels")[0].contains("Echo Show 5"), "automatic names the detected device: " + host.choices.get("profile.labels")[0]);
        p.onEvent("settings.choices", settings("key", "confirmationSound", "run", "r1"));
        check(host.results.contains("r1 success 2 sounds found."), "refresh reports: " + host.results);
        Confirm.played.clear();
        Host other = new Host();
        TapSnoozePlugin q = plugin();
        q.start(other, settings("confirmAnySnooze", true, "confirmationSound", "builtin"));
        phase(q, other, "ringing");
        phase(q, other, "snoozed");
        waitFor(() -> Confirm.played.size() == 1, "confirmed");
        check("[]@25".equals(Confirm.played.get(0)), "builtin plays the built-in sound: " + Confirm.played);
        p.stop();
        q.stop();
    }

    static void speechTextIsFilledIn() {
        TimeZone zone = TimeZone.getDefault();
        TimeZone.setDefault(TimeZone.getTimeZone("Europe/Vienna"));
        try {
            Texts en = Texts.of("en");
            Texts de = Texts.of("de");
            long now = TapSnoozePlugin.parseUtc("2026-12-08T05:30:00.000Z");
            check(now > 0, "parses KS times");
            String until = "2026-12-08T05:39:00.123456Z";
            check("Snoozing until 6:39.".equals(TapSnoozePlugin.speech(en, en.t("speech.default"), until, now, 1)), "English default");
            check("Schlummern bis 6 Uhr 39.".equals(TapSnoozePlugin.speech(de, de.t("speech.default"), until, now, 1)),
                    "German default: " + TapSnoozePlugin.speech(de, de.t("speech.default"), until, now, 1));
            check("Bis 7 Uhr.".equals(TapSnoozePlugin.speech(de, "Bis {time}.", "2026-12-08T06:00:00Z", now, 1)), "full hour");
            check("Zweites Schlummern, 9 Minuten.".equals(TapSnoozePlugin.speech(de, "{nth} Schlummern, {minutes} Minuten.", until, now, 2)),
                    "ordinal and minutes");
            check("Snooze 3.".equals(TapSnoozePlugin.speech(en, "Snooze {count}.", until, now, 3)), "count");
            check("Snoozed for minutes.".equals(TapSnoozePlugin.speech(en, "Snoozed for {minutes} minutes.", null, now, 1)), "unknown length leaves no gap");
            check("12.".equals(en.ordinal(12)), "ordinals past ten");
        } finally {
            TimeZone.setDefault(zone);
        }
        short[] chime = Chime.samples(24000);
        check(chime.length == 2 * Math.round(24000 * Chime.NOTE_MS / 1000), "two notes");
        int peak = 0;
        for (short v : chime) peak = Math.max(peak, Math.abs(v));
        check(peak < 32767 * 0.6 && Math.abs(chime[0]) < 100, "chime is soft and starts without a click: " + peak);
    }

    static void profilesPickThresholds() throws Exception {
        check(Profile.detect("cronos") == Profile.CRONOS && Profile.detect("CROWN") == Profile.CROWN, "known devices");
        check(Profile.detect("sargo") == Profile.GENERIC && Profile.detect(null) == Profile.GENERIC, "unknown devices are Generic");
        check(Profile.choose("crown", "cronos") == Profile.CROWN, "a fixed profile wins");
        check(Profile.choose("auto", "cronos") == Profile.CRONOS, "automatic follows the device");
        check(Profile.CROWN.bassRiseDb == 30 && Profile.CROWN.minLevelDb == -40 && Profile.CROWN.jumpDb == 18,
                "Show 8 uses the values measured on 2026-12-09");
        Host host = new Host();
        TapSnoozePlugin p = plugin();
        p.start(host, settings());
        check(p.thresholds().profile == Profile.CRONOS && p.thresholds().minLevelDb == -48, "device read at start");
        p.configure(settings("tapJumpDb", 20));
        check(p.thresholds().jumpDb == 20 && p.thresholds().bassRiseDb == 30, "one override, the rest from the profile");
        p.stop();
        Host generic = new Host();
        generic.device = "something";
        TapSnoozePlugin q = plugin();
        q.start(generic, settings());
        check(q.thresholds().profile == Profile.GENERIC, "Generic for other devices");
        check(generic.lastStatus().contains("Generic"), "status names the profile: " + generic.lastStatus());
        q.stop();
    }

    static void calibrationShowsVerdict() throws Exception {
        Texts en = Texts.of("en");
        TapSnoozePlugin.Thresholds th = new TapSnoozePlugin.Thresholds(new TapSnoozePlugin.Config(settings()), "cronos");
        check(TapSnoozePlugin.calibrationText(en, th, -80, -60, null, null).endsWith("No sound yet. Tap the device."), "nothing yet");
        List<TapDetector.Onset> o = detect(faintTap());
        String text = TapSnoozePlugin.calibrationText(en, th, -80, -60, o.get(0), "06:10:12");
        check(text.contains("Profile: Echo Show 5 (2nd gen)") && text.endsWith("Would snooze: no (too quiet)"), text);
        Host host = new Host();
        TapSnoozePlugin p = plugin();
        p.start(host, settings("calibrate", true));
        waitFor(() -> host.texts.getOrDefault("calibration", "").contains("Background"), "calibration reading while on: " + host.texts);
        Mic.taps.set(1);
        waitFor(() -> host.texts.getOrDefault("calibration", "").endsWith("Would snooze: yes"), "verdict shown: " + host.texts.get("calibration"));
        p.onEvent("switch.calibrate", Collections.<String, Object>singletonMap("on", false));
        check(host.texts.get("calibration").startsWith("Off."), "off once calibration ends");
        p.stop();
        Mic.taps.set(0);
    }

    static short[] faintTap() {
        short[] faint = noise(3000, amp(-85), 22);
        tapAt(faint, 1000, -62, 23);
        return faint;
    }

    static void ringSnoozesAreCounted() throws Exception {
        Host host = new Host();
        TapSnoozePlugin p = plugin();
        p.start(host, settings());
        Map<String, Object> ring = settings("phase", "ringing", "at", "2026-12-09T05:30:00Z");
        Map<String, Object> snoozed = settings("phase", "snoozed", "at", "2026-12-09T05:30:00Z");
        p.onEvent("ks.alarm.state", ring);
        p.onEvent("ks.alarm.state", snoozed);
        p.onEvent("ks.alarm.state", ring);
        p.onEvent("ks.alarm.state", snoozed);
        check(host.sensors.get("ring_snoozes") == 2, "two snoozes in this ring: " + host.sensors);
        p.onEvent("ks.alarm.state", settings("phase", "ringing", "at", "2026-12-10T05:30:00Z"));
        check(host.sensors.get("ring_snoozes") == 0, "a new ring starts at 0");
        p.onEvent("ks.alarm.state", settings("phase", "idle"));
        check(host.sensors.get("ring_snoozes") == 0, "idle shows 0");
        p.stop();
    }

    static void shownTextsAreEnglishSpeechFollowsLanguage() throws Exception {
        Locale saved = Locale.getDefault();
        try {
            Locale.setDefault(Locale.GERMANY);
            check("de".equals(Texts.of("auto").language), "German device, German speech");
            Locale.setDefault(Locale.FRANCE);
            check("en".equals(Texts.of("auto").language), "other languages fall back to English");
            check("de".equals(Texts.of("de").language), "a fixed language wins");
            Locale.setDefault(Locale.GERMANY);
            Confirm.played.clear();
            Host host = new Host();
            host.snoozedUntil = isoIn(9 * 60000);
            TapSnoozePlugin p = plugin();
            p.start(host, settings("confirmMode", "speech", "confirmAnySnooze", true));
            check("Last detection".equals(host.names.get("text_sensor.last_detection")), "English entity names on a German device: " + host.names);
            check("Sound".equals(host.choices.get("confirmMode.labels")[0]), "English choice labels");
            check(host.lastStatus().startsWith("Ready"), "English status: " + host.lastStatus());
            check(Arrays.asList("auto", "de", "en").equals(Arrays.asList(host.choices.get("speechLanguage"))), "speech languages");
            phase(p, host, "ringing");
            phase(p, host, "snoozed");
            waitFor(() -> !host.said.isEmpty(), "spoken");
            check(String.valueOf(host.said.get(0).get("text")).startsWith("Schlummern bis "), "German device speaks German: " + host.said);
            p.stop();
            Host en = new Host();
            en.snoozedUntil = isoIn(9 * 60000);
            TapSnoozePlugin q = plugin();
            q.start(en, settings("confirmMode", "speech", "confirmAnySnooze", true, "speechLanguage", "en"));
            phase(q, en, "ringing");
            phase(q, en, "snoozed");
            waitFor(() -> !en.said.isEmpty(), "spoken");
            check(String.valueOf(en.said.get(0).get("text")).startsWith("Snoozing until "), "speech language wins: " + en.said);
            q.stop();
        } finally {
            Locale.setDefault(saved);
        }
        for (String key : new String[] {"speech.default", "time.pattern", "time.fullHour", "ordinals"}) {
            check(Texts.spoken(key), "both languages have " + key);
        }
        check(!Texts.spoken("last.snoozed"), "shown texts are English only");
    }

    static void check(boolean condition, String what) {
        if (!condition) throw new AssertionError(what);
    }

    static void streamIsUsedWhenTurnedOn() throws Exception {
        Host host = new Host();
        StreamMic.stall = false;
        TapSnoozePlugin p = streamPlugin();
        p.start(host, settings("snoozeDelayMs", 100, "echoCancelled", true));
        phase(p, host, "ringing");
        waitFor(() -> StreamMic.open.get() == 1, "the stream opens while ringing");
        waitFor(() -> host.lastStatus().contains("echo-cancelled stream"), "status names the stream: " + host.lastStatus());
        check(Mic.open.get() == 0, "the Android microphone stays closed");
        Mic.taps.set(1);
        waitFor(() -> host.commands.contains("snoozeAlarm"), "a tap on the stream snoozes");
        Mic.taps.set(0);
        phase(p, host, "idle");
        check(StreamMic.open.get() == 0, "the stream closes when the alarm ends");
        p.stop();
    }

    static void streamIsOffByDefault() throws Exception {
        Host host = new Host();
        StreamMic.stall = false;
        TapSnoozePlugin p = streamPlugin();
        p.start(host, settings("ksStream", true));
        phase(p, "ringing");
        waitFor(() -> Mic.open.get() == 1, "the Android microphone opens");
        check(StreamMic.open.get() == 0, "the stream stays closed by default, whatever 0.10.0 saved");
        waitFor(() -> host.lastStatus().contains("Android microphone)"), "status names Android: " + host.lastStatus());
        phase(p, "idle");
        p.stop();
    }

    static void pausedStreamFallsBackToAndroid() throws Exception {
        Host host = new Host();
        StreamMic.stall = true;
        TapSnoozePlugin p = streamPlugin();
        p.start(host, settings("echoCancelled", true));
        phase(p, "ringing");
        waitFor(() -> StreamMic.open.get() == 1, "the stream opens");
        for (int i = 0; i < 500 && Mic.open.get() == 0; i++) Thread.sleep(10);
        check(Mic.open.get() == 1 && StreamMic.open.get() == 0, "a silent stream gives way to the Android microphone");
        check(host.lastStatus().contains("stream is unavailable"), "status says so: " + host.lastStatus());
        phase(p, "idle");
        check(Mic.open.get() == 0, "closed when the alarm ends");
        StreamMic.stall = false;
        p.stop();
    }

    static void missingStreamFallsBackToAndroid() throws Exception {
        Host host = new Host();
        TapSnoozePlugin p = plugin();
        p.start(host, settings("echoCancelled", true));
        phase(p, "ringing");
        waitFor(() -> Mic.open.get() == 1, "without openMicrophone the Android microphone opens");
        waitFor(() -> host.lastStatus().contains("stream is unavailable"), "status says so: " + host.lastStatus());
        TapSnoozePlugin.Thresholds android = new TapSnoozePlugin.Thresholds(new TapSnoozePlugin.Config(settings()), "cronos", false);
        TapSnoozePlugin.Thresholds stream = new TapSnoozePlugin.Thresholds(new TapSnoozePlugin.Config(settings()), "cronos", true);
        check(android.minLevelDb == -48 && stream.minLevelDb == Profile.STREAM_MIN_LEVEL_DB, "each source has its minimum loudness");
        TapSnoozePlugin.Thresholds manual = new TapSnoozePlugin.Thresholds(new TapSnoozePlugin.Config(settings("tapMinLevelDb", -30)), "cronos", true);
        check(manual.minLevelDb == -30, "a set minimum loudness wins on the stream too");
        phase(p, "idle");
        p.stop();
    }

    static void ksMicrophoneSettlesAndCountsGaps() throws Exception {
        final me.jxl.kiosk.plugins.PluginHost.MicrophoneListener[] got = new me.jxl.kiosk.plugins.PluginHost.MicrophoneListener[1];
        final AtomicInteger closes = new AtomicInteger();
        Host host = new Host() {
            @Override
            public void openMicrophone(Map<String, Object> options, MicrophoneListener listener) {
                check(Boolean.FALSE.equals(options.get("passive")), "holds the capture open itself");
                got[0] = listener;
            }
            @Override
            public void closeMicrophone() {
                closes.incrementAndGet();
            }
        };
        KsMicrophone mic = new KsMicrophone(host);
        check(mic.open("Microphone") == null, "opens");
        long frameNs = 80_000_000L;
        long t = 5_000_000_000L;
        int n = 0;
        // 1.2 s of frames: the first second is dropped.
        for (; n < 15; n++) feed(got[0], t + n * frameNs, (short) (n + 1));
        // One missing frame, then two more.
        feed(got[0], t + 16 * frameNs, (short) 100);
        feed(got[0], t + 17 * frameNs, (short) 101);
        short[] buf = new short[320];
        int first = -1;
        int total = 0;
        for (int i = 0; i < 100; i++) {
            int c = mic.read(buf);
            if (c <= 0) break;
            if (first < 0) first = buf[0];
            total += c;
        }
        check(first == 14, "the first second is dropped, got frame " + first);
        check(total == 4 * 1280, "the rest comes through whole: " + total);
        check(mic.gaps() == 1, "one missing frame counted: " + mic.gaps());
        got[0].onClosed("microphone_failed");
        check(mic.read(buf) < 0 && "microphone_failed".equals(mic.closedReason()), "a closed stream ends reading");
        mic.close();
        check(closes.get() == 1, "close releases the claim once");
        mic.close();
        check(closes.get() == 1, "a second close does nothing");
    }

    static void feed(me.jxl.kiosk.plugins.PluginHost.MicrophoneListener l, long ts, short value) {
        byte[] data = new byte[1280 * 2];
        for (int i = 0; i < 1280; i++) {
            data[2 * i] = (byte) value;
            data[2 * i + 1] = (byte) (value >> 8);
        }
        l.onFrame(new me.jxl.kiosk.plugins.MicrophoneFrame(16000, 1, ts, data));
    }
}
