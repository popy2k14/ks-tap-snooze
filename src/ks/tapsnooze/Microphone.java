// SPDX-License-Identifier: Apache-2.0
// Adapted from ks-noise-wake (https://github.com/DanieldJonge/ks-noise-wake), Copyright Daniël de Jonge, Apache-2.0.
package ks.tapsnooze;

/** 16-bit mono PCM capture at 16 kHz. The Android implementation is swapped for a fake in tests. */
interface Microphone {
    int RATE = 16000;
    /** The Audio source setting's options. */
    String[] SOURCES = {"Microphone", "Camcorder", "Unprocessed", "Voice recognition"};

    /** Open and start recording. Returns null on success or a message saying what went wrong. */
    String open(String source);

    /** Blocking read of up to buffer.length samples. Returns the count, or a negative Android error code. */
    int read(short[] buffer);

    /** Stop recording and release the microphone. Safe to call more than once. */
    void close();

    interface Factory {
        Microphone create();
    }

    /** Kiosk Satellite's own microphone stream, which needs the plugin's host. */
    interface StreamFactory {
        Microphone create(me.jxl.kiosk.plugins.PluginHost host);
    }
}
