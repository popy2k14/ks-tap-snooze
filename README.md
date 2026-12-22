# Tap to Snooze

A [Kiosk Satellite](https://github.com/jxlarrea/kiosk-satellite) plugin (SDK 1) that snoozes a ringing alarm when you tap or slap the top of the device, like Tap to Snooze on Echo devices. A tap during an alarm's sunrise ends the sunrise, and the alarm still rings at its time.

**It never stops an alarm. It only snoozes a ring or ends a sunrise.** The plugin cannot end or skip an alarm: those commands appear nowhere in its code, and a test checks that they never do.

## Installation

Needs Kiosk Satellite 2026.12.28 or newer.

### Community Plugins (Recommended)

Tap to Snooze is listed in [Community Plugins](https://kiosksatellite.com/plugins/). Use the button below to open it in your Kiosk Satellite and install it.

[![Install in Kiosk Satellite](https://kiosksatellite.com/img/badges/plugin-add.svg)](https://kiosksatellite.com/redirect/plugin/?repository=popy2k14/ks-tap-snooze)

Or search for `Tap to Snooze` in **Settings > Plugin Manager > Browse plugins** in Kiosk Satellite.

### Manual

1. Open **Settings > Plugin Manager** in Kiosk Satellite and turn on **Enable Plugins**.
2. Choose **Add plugin**, paste `https://github.com/popy2k14/ks-tap-snooze` and choose **Preview**.
3. Review the plugin and choose **Trust and install**.

## How it works

While an alarm rings or its sunrise is going, the plugin listens to the device's microphone. A tap on the housing travels through the case to the microphone as a short, sudden thump with a lot of bass. Voices, music, claps and the alarm's own tone sound different: they build up more slowly, bring little bass or lift the treble far more than the bass. The plugin listens through Kiosk Satellite's own microphone stream, after its echo cancellation has taken out what the device plays, so the ringing alarm is much quieter there than the tap. Every 2.5 ms the plugin measures the loudness in four frequency bands and compares it with the moment before. A sound that is loud enough, jumps fast enough and lifts the bass enough is a tap.

After a tap the plugin waits half a second and checks that the alarm still rings. A finger pressing **Stop** on the screen sounds like a tap too, and Kiosk Satellite should get to stop the alarm first. Each ring is snoozed once per ring cycle: after the snooze the microphone closes, and it opens again when the alarm rings again.

During an alarm's sunrise, a tap ends the sunrise the same way a touch on a Clock or Weather Mood screensaver does: the screen goes back to its brightness and the alarm still rings at its time, so "not yet" means "not yet". Then the ring snoozes as usual. **Confirm an ended sunrise with** picks how you hear it, the sound by default. Kiosk Satellite speaks only while an alarm is going, and an ended sunrise is not one, so a sunrise sentence starts first and the sunrise ends as soon as it plays: with a sentence the screen dims a moment later. The plugin waits the same half second and checks that the sunrise is still going, so a finger dismissing the screensaver is left to Kiosk Satellite.

Taps are ignored while the intercom plays and for a moment after, so an announcement from Home Assistant cannot snooze the alarm.

The microphone is open only during an alarm's sunrise and while the alarm rings: not while snoozed, never otherwise. With **Tap to Snooze sunrise** off, it stays closed during the sunrise too. With **Tap to Snooze alarms** off, it stays closed while the alarm rings. The one exception is **Calibration mode**, which you turn on yourself and which turns itself off.

## Devices

| Device | Profile |
| --- | --- |
| Echo Show 5 (2nd gen, `cronos`) | Measured and tuned |
| Echo Show 8 (1st gen, `crown`) | Measured on one device |
| Anything else | Generic: asks for a louder, bassier tap |

The profile is picked automatically from the device. Use **Calibration mode** to check how your device hears taps, and the advanced settings to adjust it.

## Settings

The plugin is in English. Kiosk Satellite shows a plugin's settings page exactly as the plugin declares it and has no way to translate it, so the readings, status and Home Assistant names are English too rather than a mix. Only the spoken confirmation speaks German as well, see **Speech language**.

All settings are in **Settings > Plugin Manager > Tap to Snooze** on the kiosk and in Remote Admin. Changes apply right away.

| Setting | Default | What it does |
| --- | --- | --- |
| **Tap to Snooze alarms** | On | A tap snoozes a ringing alarm. Also a switch in Home Assistant |
| **Tap to Snooze sunrise** | On | A tap ends an alarm's sunrise; the alarm still rings at its time. Also a switch in Home Assistant |
| **Confirm a snoozed alarm with** | Sound | Sound, Speech, Sound and speech, or Nothing |
| **Alarm sentence** | empty | Said in the Alarms voice after a snooze. Empty says "Snoozing until {time}." in the speech language |
| **Confirm an ended sunrise with** | Sound | Sound, Speech, Sound and speech, or Nothing |
| **Sunrise sentence** | empty | Said in the Alarms voice when a tap ended the sunrise. Empty says "Sunrise ended. Alarm at {time}." in the speech language. `{time}` is the time the alarm rings, `{minutes}` the minutes until then |
| **Sound** | Built-in sound | The built-in two-note chime or a file from the Kiosk Satellite sounds folder, for both. Press Refresh after adding files |
| **Sound volume** | 25 % | Never louder than the alarm volume |
| **Speech language** | Automatic | Language of the default sentences, `{time}` and `{nth}`: German or English. Automatic follows the device and uses English for other languages |
| **Speech volume** | 30 % | Never louder than the alarm volume |
| **Confirm every snooze** | Off | Also confirm a snooze from the screen, a voice command or Home Assistant |
| **Calibration mode** | Off | See below. Also a switch in Home Assistant |
| **Show advanced settings** | Off | Shows the settings below |

The alarm sentence takes these placeholders:

| Placeholder | Becomes |
| --- | --- |
| `{time}` | The snooze end, such as "6:39" or in German "6 Uhr 39" |
| `{minutes}` | The minutes until then |
| `{count}` | How often this alarm has been snoozed, such as "2" |
| `{nth}` | The same as a word, such as "Second" or "Zweites" |

For example: `{nth} snooze. I'll wake you at {time}.`

### Advanced

| Setting | Default | What it does |
| --- | --- | --- |
| **Device profile** | Automatic | Pick a profile by hand |
| **Minimum loudness** | 0 (profile) | How loud a tap must be, in dBFS. Lower hears softer taps and more false ones |
| **Minimum jump** | 0 (profile) | How much louder than the moment before a tap must be |
| **Minimum bass rise** | 0 (profile) | How much the bass must jump |
| **Maximum treble lead** | 0 (profile) | How far the treble may rise above the bass, so voices and music do not count |
| **Bass onsets** | On | Also judges sounds whose bass alone jumps, so lighter taps count over a ringing alarm. Every check above still applies |
| **Snooze delay** | 500 ms | How long to wait after a tap before checking the alarm still rings |
| **Calibration ends after** | 5 min | When Calibration mode turns itself off |
| **Echo-cancelled microphone** | On | Listens through Kiosk Satellite's microphone stream, with its echo cancellation taking the alarm out. While that stream is paused (microphone muted, Battery Saver), the plugin uses the Android microphone instead |
| **Android audio source** | Microphone | The Android audio source used when the echo-cancelled microphone is off or paused. Microphone works on Echo Show devices |
| **Tap log** | Off | Shows the last sounds with their measurements, for tuning |

A threshold of 0 uses the device profile's value. The profile has its own minimum loudness for the echo-cancelled microphone.

## Calibration mode

Turn on **Calibration mode**, then tap the device the way you would to snooze. Below the setting you see:

- the profile and its thresholds,
- the background level and the loudest moment of the last second,
- the last sound loud enough to matter, its level and how much its bass rose,
- **Would snooze: yes** or **no** with the reason: too quiet, too little bass or too much treble.

Calibration mode never snoozes anything and never ends a sunrise, even while an alarm rings. During a sunrise, **Last detection** says whether a tap would end it. It turns itself off after five minutes, or the time set under **Calibration ends after**.

## Home Assistant

With ESPHome and native entities turned on in Kiosk Satellite, the plugin adds:

| Entity | What it shows |
| --- | --- |
| **Tap to Snooze alarms** (switch) | Turn snoozing by tap on or off, for example only on workdays. It stays available while off |
| **Tap to Snooze sunrise** (switch) | Turn ending the sunrise by tap on or off |
| **Calibration mode** (switch) | Turn Calibration mode on or off |
| **Last detection** (text) | Such as "Tap at 06:10:12, snoozed", "Tap at 05:58:03, sunrise ended" or "Sound at 06:10:15 rejected: too little bass" |
| **Snoozes of the current alarm** (sensor) | How often the alarm that is ringing or snoozed right now was snoozed, by tap or otherwise. 0 when no alarm is active |

## Privacy

Tap to Snooze sends no data anywhere. Audio is read from the microphone into memory, turned into a few loudness numbers per 2.5 ms and discarded. Nothing is recorded, stored or sent over the network. Only numbers derived from it, such as levels and whether a sound was a tap, are shown as plugin readings. The plugin uses Kiosk Satellite's own microphone permission and its code makes no network requests.

## Limitations

- On Echo Show devices, the plugin hears one microphone. The second microphone is mixed away before audio reaches apps.
- With the Android microphone (echo-cancelled microphone off or paused), a loud alarm can hide a soft tap. Tap firmly then.
- Knocking on the table the device stands on may snooze too.

## Build from source

Install Python 3, JDK 17 or newer and an Android SDK with platform 35 and build-tools. Set `JAVA_HOME` and `ANDROID_HOME`, then run:

```sh
python3 tools/test.py
python3 tools/build.py --android-platform 35
```

`java tools/MakeIcon.java` draws `assets/icon.png` again.

## Credits

- Microphone capture and the listener thread follow [Noise Wake](https://github.com/DanieldJonge/ks-noise-wake) by Daniël de Jonge (Apache-2.0).
- The audio source choices follow [ks-reolink-doorbell-intercom](https://github.com/patrick11994/ks-reolink-doorbell-intercom) (Apache-2.0).
- The SDK interfaces in `sdk/` and the build tools in `tools/` come from the [Kiosk Satellite plugin template](https://github.com/jxlarrea/kiosk-satellite-plugins) (Apache-2.0).

See [NOTICE](NOTICE).

## License

[Apache-2.0](LICENSE).

This plugin is not affiliated with or endorsed by Amazon. Echo and Echo Show are trademarks of Amazon.com, Inc. or its affiliates.
