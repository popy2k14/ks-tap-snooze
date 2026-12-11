// SPDX-License-Identifier: Apache-2.0
package ks.tapsnooze;

import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.media.MediaPlayer;
import android.os.Environment;
import java.io.File;

/**
 * Plays the snooze confirmation on the alarm stream, so it is heard whenever the alarm was. A file comes from the
 * Kiosk Satellite sounds folder, the same folder its alarm tone and notification sound pickers offer. The plugin runs
 * inside the Kiosk Satellite app, so that folder is its own app folder and needs no permission. Files are only read.
 */
final class AndroidConfirmationPlayer implements ConfirmationPlayer {
    /** Where Kiosk Satellite keeps its sounds folder (NotificationSounds.displayPath in the KS source). */
    static final String SOUNDS = "Android/data/me.jxl.kiosk_satellite/files/sounds";
    private static final int RATE = 24000;

    private static AudioAttributes attributes() {
        return new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build();
    }

    @Override
    public String play(String sound, double volume) {
        float v = (float) Math.max(0, Math.min(1, volume));
        return sound == null || sound.trim().isEmpty() ? chime(v) : file(sound.trim(), v);
    }

    @Override
    public java.util.List<String> sounds() {
        java.util.List<String> names = new java.util.ArrayList<String>();
        File[] files = new File(Environment.getExternalStorageDirectory(), SOUNDS).listFiles();
        if (files == null) return names;
        for (File f : files) if (f.isFile() && !f.getName().startsWith(".")) names.add(f.getName());
        java.util.Collections.sort(names, String.CASE_INSENSITIVE_ORDER);
        return names;
    }

    /** A sound folder file by name. Only a plain name is accepted, never a path. */
    private static String file(String name, float volume) {
        if (name.contains("/") || name.contains("\\") || name.startsWith(".")) return "not a file name: " + name;
        File f = new File(new File(Environment.getExternalStorageDirectory(), SOUNDS), name);
        if (!f.isFile()) return "no " + name + " in the sounds folder";
        final MediaPlayer player = new MediaPlayer();
        try {
            player.setAudioAttributes(attributes());
            player.setDataSource(f.getAbsolutePath());
            player.setVolume(volume, volume);
            player.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
                @Override
                public void onCompletion(MediaPlayer mp) {
                    mp.release();
                }
            });
            player.setOnErrorListener(new MediaPlayer.OnErrorListener() {
                @Override
                public boolean onError(MediaPlayer mp, int what, int extra) {
                    mp.release();
                    return true;
                }
            });
            player.prepare();
            player.start();
            return null;
        } catch (Exception e) {
            player.release();
            return "could not play " + name + ": " + e.getMessage();
        }
    }

    /** The built-in sound: two soft falling notes, about half a second. */
    private static String chime(float volume) {
        short[] pcm = Chime.samples(RATE);
        try {
            final AudioTrack track = new AudioTrack.Builder()
                    .setAudioAttributes(attributes())
                    .setAudioFormat(new AudioFormat.Builder()
                            .setSampleRate(RATE)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build())
                    .setBufferSizeInBytes(pcm.length * 2)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build();
            track.write(pcm, 0, pcm.length);
            track.setVolume(volume);
            track.setNotificationMarkerPosition(pcm.length);
            track.setPlaybackPositionUpdateListener(new AudioTrack.OnPlaybackPositionUpdateListener() {
                @Override
                public void onMarkerReached(AudioTrack t) {
                    t.release();
                }

                @Override
                public void onPeriodicNotification(AudioTrack t) {}
            });
            track.play();
            return null;
        } catch (RuntimeException e) {
            return "could not play the built-in sound: " + e.getMessage();
        }
    }
}
