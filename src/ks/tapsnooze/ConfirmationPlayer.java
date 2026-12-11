// SPDX-License-Identifier: Apache-2.0
package ks.tapsnooze;

/** Plays the sound that confirms a snooze. The Android implementation is swapped for a fake in tests. */
interface ConfirmationPlayer {
    /** The built-in sound, chosen by an empty sound name. */
    String BUILT_IN = "";

    /**
     * Starts playing once and returns at once. sound is a file name in the Kiosk Satellite sounds folder, or
     * {@link #BUILT_IN}. volume is 0 to 1. Returns null on success or a message saying what went wrong.
     */
    String play(String sound, double volume);

    /** The file names in the sounds folder, sorted, for the sound picker. Empty when there are none. */
    java.util.List<String> sounds();

    interface Factory {
        ConfirmationPlayer create();
    }
}
