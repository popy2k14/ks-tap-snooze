// SPDX-License-Identifier: Apache-2.0
// Adapted from ks-noise-wake (https://github.com/DanieldJonge/ks-noise-wake), Copyright Daniël de Jonge, Apache-2.0.
// Source choices informed by ks-reolink-doorbell-intercom MicCapture.java (https://github.com/patrick11994), Apache-2.0.
package ks.tapsnooze;

import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;

/**
 * Records through AudioRecord with Kiosk Satellite's own microphone permission. No Android audio effects are attached.
 * The voice call source is not offered: on Echo devices it goes through Amazon's DSP and can silence playback.
 */
final class AndroidMicrophone implements Microphone {
    private AudioRecord record;

    static int sourceFor(String name) {
        if ("Camcorder".equals(name)) return MediaRecorder.AudioSource.CAMCORDER;
        if ("Unprocessed".equals(name)) return MediaRecorder.AudioSource.UNPROCESSED;
        if ("Voice recognition".equals(name)) return MediaRecorder.AudioSource.VOICE_RECOGNITION;
        return MediaRecorder.AudioSource.MIC;
    }

    @Override
    public String open(String source) {
        int rate = RATE;
        int min = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        if (min <= 0) return "cannot record " + rate + " Hz mono";
        try {
            record = new AudioRecord(sourceFor(source), rate, AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT, Math.max(min, rate / 5 * 2));
        } catch (RuntimeException e) {
            record = null;
            return "open failed: " + e.getMessage();
        }
        if (record.getState() != AudioRecord.STATE_INITIALIZED) {
            close();
            return "not initialized";
        }
        try {
            record.startRecording();
        } catch (RuntimeException e) {
            close();
            return "start failed: " + e.getMessage();
        }
        if (record.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) {
            close();
            return "busy";
        }
        return null;
    }

    @Override
    public int read(short[] buffer) {
        AudioRecord r = record;
        return r == null ? AudioRecord.ERROR_INVALID_OPERATION : r.read(buffer, 0, buffer.length);
    }

    @Override
    public void close() {
        AudioRecord r = record;
        record = null;
        if (r == null) return;
        try {
            r.stop();
        } catch (RuntimeException ignored) {
            // Not recording.
        }
        r.release();
    }
}
