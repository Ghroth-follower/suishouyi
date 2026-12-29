package app.suishouyi;

import android.annotation.SuppressLint;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

/** The microphone as PuriPuly sends it: 16 kHz, mono, 16 bit. Stays in memory. */
final class Recording {
    /** Called on the recording's own thread. */
    interface Heard {
        /** From 0 to {@link Voice#LOUDEST}. */
        void level(int level);

        /** Either the user is done or the time is up. */
        void ended(byte[] sound, boolean audible);

        void failed();
    }

    static final int RATE = 16_000;
    static final int SECOND = RATE * 2;
    static final int LONGEST = 60 * SECOND;
    /** What was said right before the tap is still on its way. */
    private static final int TAIL = SECOND / 4;
    /** Loudness of a quiet room. A microphone that is switched off gives 0. */
    private static final double NOTHING = 12;

    private final Heard heard;
    private volatile boolean stopping;
    private volatile boolean dropped;

    Recording(Heard heard) {
        this.heard = heard;
    }

    void start() {
        new Thread(this::run, "record").start();
    }

    void stop() {
        stopping = true;
    }

    /** Stops without an answer. */
    void drop() {
        dropped = true;
    }

    // The screen asks before it gets here. Without permission this fails like a missing microphone
    @SuppressLint("MissingPermission")
    private void run() {
        AudioRecord microphone = null;
        try {
            int least = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
            microphone = new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, Math.max(least, SECOND));
            microphone.startRecording();
            record(microphone);
        } catch (RuntimeException unusable) {
            if (!dropped) heard.failed();
        } finally {
            if (microphone != null) microphone.release();
        }
    }

    private void record(AudioRecord microphone) {
        ByteArrayOutputStream sound = new ByteArrayOutputStream();
        byte[] part = new byte[SECOND / 10];
        double loudest = 0;
        int end = LONGEST;
        while (!dropped && sound.size() < end) {
            int read = microphone.read(part, 0, Math.min(part.length, end - sound.size()));
            if (read <= 0) {
                if (sound.size() > 0) break;
                heard.failed();
                return;
            }
            sound.write(part, 0, read);
            double loudness = loudness(part, read);
            loudest = Math.max(loudest, loudness);
            heard.level(level(loudness));
            if (stopping && end == LONGEST) end = Math.min(LONGEST, sound.size() + TAIL);
        }
        if (!dropped) heard.ended(sound.toByteArray(), loudest >= NOTHING);
    }

    private static double loudness(byte[] part, int length) {
        double sum = 0;
        for (int i = 0; i + 1 < length; i += 2) {
            int sample = part[i + 1] << 8 | part[i] & 0xff;
            sum += sample * sample;
        }
        return Math.sqrt(sum / (length / 2));
    }

    /** Whispering barely shows, shouting fills the bar. */
    static int level(double loudness) {
        double decibels = 20 * Math.log10(Math.max(1, loudness) / 32768);
        return (int) (Voice.LOUDEST * Math.max(0, Math.min(1, (decibels + 60) / 45)));
    }

    static byte[] wav(byte[] sound) {
        ByteBuffer wav = ByteBuffer.allocate(44 + sound.length).order(ByteOrder.LITTLE_ENDIAN);
        wav.put("RIFF".getBytes(StandardCharsets.US_ASCII)).putInt(36 + sound.length);
        wav.put("WAVEfmt ".getBytes(StandardCharsets.US_ASCII)).putInt(16);
        wav.putShort((short) 1).putShort((short) 1).putInt(RATE).putInt(SECOND).putShort((short) 2).putShort((short) 16);
        wav.put("data".getBytes(StandardCharsets.US_ASCII)).putInt(sound.length).put(sound);
        return wav.array();
    }
}
