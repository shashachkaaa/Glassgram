// [DICTATION] Our own microphone capture for tinyasr: 16 kHz mono PCM16, kept from the start of the dictation so it can
// be heard again from any earlier point — a language switch re-transcribes the audio heard in the wrong language.
package org.telegram.ui.Dictation;

import android.annotation.SuppressLint;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.AudioRecordingConfiguration;
import android.media.MediaRecorder;
import android.os.Build;
import android.os.SystemClock;
import android.util.Log;

import java.util.Arrays;

public class DictationAudio {

    private static final String TAG = "Dictation";
    public static final int SAMPLE_RATE = 16000;
    private static final int CHUNK = 3200; // 100 ms
    private static final int MAX_BYTES = SAMPLE_RATE * 2 * 60 * 10; // 10 min

    public interface LevelListener {
        /** 0..1, on the capture thread. */
        void onLevel(float level);
    }

    private final Object lock = new Object();
    private byte[] data = new byte[SAMPLE_RATE * 2 * 10];
    private int size;
    private volatile boolean stopped;
    private AudioRecord record;
    private Thread reader;

    boolean start(LevelListener levelListener, Runnable onError) {
        // Use the same input source as the voice recorder first.
        AudioRecord input = open(MediaRecorder.AudioSource.DEFAULT);
        if (input == null) input = open(MediaRecorder.AudioSource.VOICE_RECOGNITION);
        if (input == null) return false;
        final AudioRecord capture = record = input;
        reader = new Thread(() -> read(capture, levelListener, onError), "DictationAudio");
        reader.start();
        return true;
    }

    @SuppressLint("MissingPermission")
    private static AudioRecord open(int source) {
        AudioRecord input = null;
        try {
            final int min = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
            input = new AudioRecord(source, SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT, Math.max(min, CHUNK * 4));
            if (input.getState() == AudioRecord.STATE_INITIALIZED) {
                input.startRecording();
                if (input.getRecordingState() == AudioRecord.RECORDSTATE_RECORDING) return input;
            }
        } catch (RuntimeException e) {
            Log.e(TAG, "cannot start microphone capture from source " + source, e);
        }
        if (input != null) input.release();
        return null;
    }

    private void read(AudioRecord capture, LevelListener levelListener, Runnable onError) {
        final byte[] buf = new byte[CHUNK];
        long silentSince = -1;
        long nextConfigCheck = 0;
        try {
            while (!stopped) {
                final int n = capture.read(buf, 0, buf.length);
                if (stopped) return;
                if (n < 0) {
                    Log.d(TAG, "audio read " + n);
                    break;
                }
                if (Build.VERSION.SDK_INT >= 29) {
                    final long now = SystemClock.elapsedRealtime();
                    if (now >= nextConfigCheck) {
                        nextConfigCheck = now + 250;
                        final AudioRecordingConfiguration config = capture.getActiveRecordingConfiguration();
                        if (config == null || !config.isClientSilenced()) {
                            silentSince = -1;
                        } else if (silentSince < 0) {
                            silentSince = now;
                        }
                    }
                    if (silentSince >= 0) {
                        if (now - silentSince >= 1000) break;
                        continue;
                    }
                }
                if (n > 0) {
                    append(buf, n);
                    levelListener.onLevel(level(buf, n));
                }
            }
        } catch (RuntimeException e) {
            if (!stopped) Log.e(TAG, "audio capture failed", e);
        }
        if (!stopped) onError.run();
    }

    private void append(byte[] buf, int n) {
        synchronized (lock) {
            if (stopped || size + n > MAX_BYTES) return;
            if (size + n > data.length) {
                data = Arrays.copyOf(data, Math.min(MAX_BYTES, Math.max(data.length * 2, size + n)));
            }
            System.arraycopy(buf, 0, data, size, n);
            size += n;
            lock.notifyAll();
        }
    }

    // ---------------------------------------------------------------- [VOICE-LIVE] external source
    // The live transcript of a voice recording can't open a second microphone: the recorder's own PCM is pushed in
    // (already 16 kHz mono PCM16) instead of being read from an AudioRecord. Copies and stop() work as above.

    private volatile LevelListener externalLevel;
    private double externalSum;
    private int externalSamples;

    /** [VOICE-LIVE] A capture without a microphone of its own: audio arrives through {@link #push}. */
    public static DictationAudio external() {
        return new DictationAudio();
    }

    /** [VOICE-LIVE] 0..1 levels of the pushed audio, ~10 per second, on the pushing thread. */
    public void setLevelListener(LevelListener l) {
        externalLevel = l;
    }

    /** [VOICE-LIVE] Appends {@code n} bytes of 16 kHz mono PCM16 LE (any thread). Ignored once stopped. */
    public void push(byte[] buf, int n) {
        if (n <= 0) return;
        synchronized (lock) {
            if (stopped) return;
        }
        append(buf, n);
        final int samples = n / 2;
        for (int i = 0; i < samples; i++) {
            final short s = (short) ((buf[i * 2] & 0xFF) | (buf[i * 2 + 1] << 8));
            externalSum += (double) s * s;
        }
        externalSamples += samples;
        if (externalSamples >= CHUNK / 2) {
            final double rms = Math.sqrt(externalSum / Math.max(1, externalSamples));
            externalSum = 0;
            externalSamples = 0;
            final LevelListener l = externalLevel;
            if (l != null) {
                final double db = 20 * Math.log10(Math.max(1, rms));
                l.onLevel((float) Math.max(0, Math.min(1, (db - 42) / 30)));
            }
        }
    }

    private static float level(byte[] buf, int n) {
        double sum = 0;
        final int samples = n / 2;
        for (int i = 0; i < samples; i++) {
            final short s = (short) ((buf[i * 2] & 0xFF) | (buf[i * 2 + 1] << 8));
            sum += (double) s * s;
        }
        final double rms = Math.sqrt(sum / Math.max(1, samples));
        final double db = 20 * Math.log10(Math.max(1, rms));
        // silence ≈ 30–40 dB, speech ≈ 60–75 dB
        return (float) Math.max(0, Math.min(1, (db - 42) / 30));
    }

    public int size() {
        synchronized (lock) {
            return size;
        }
    }

    /** The capture is over: {@link #size} won't grow. */
    public boolean isStopped() {
        synchronized (lock) {
            return stopped;
        }
    }

    /** A copy of the captured audio [from, to). */
    public byte[] copy(int from, int to) {
        synchronized (lock) {
            from = Math.max(0, Math.min(from, size));
            to = Math.max(from, Math.min(to, size));
            return Arrays.copyOfRange(data, from, to);
        }
    }

    public void stop() {
        synchronized (lock) {
            stopped = true;
            lock.notifyAll();
        }
        if (record != null) {
            try {
                record.stop();
            } catch (Exception ignore) {}
            try {
                if (reader != null) reader.join(300);
            } catch (InterruptedException ignore) {}
            record.release();
            record = null;
        }
    }
}
