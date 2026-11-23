package dev.still.launcher;

import org.json.JSONArray;
import org.json.JSONObject;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.List;

/**
 * Voice samples for the dictation benchmark (Settings › Dictation › Record voice samples, {@link VoiceSamplesPage}):
 * a raw recording, exactly as {@link Dictation.Recorder} heard it, with what was actually said, sent to the paired Mac
 * ({@code POST /v1/voice-samples}, stored in {@code .local/voice-samples/}) and scored there by
 * {@code scripts/voice-bench.mjs}. Never processed audio: no gain, no voice detection, no trimming. Pure, for tests.
 */
final class VoiceSamples {
    private VoiceSamples() {}
    static final String[] VOICES = {"normal", "quiet", "whisper"}, PLACES = {"hand", "desk"};
    /** Half a second: shorter is a slip of the thumb, and the companion refuses it. */
    static final int MIN_SAMPLES = Dictation.RATE / 2;

    /**
     * The recorder's samples as a 16 kHz mono 16-bit PCM WAV. The recorder's floats are its 16-bit samples / 32768,
     * so this gives back the exact samples it read from the microphone.
     */
    static byte[] wav(float[] samples) {
        ByteBuffer b = ByteBuffer.allocate(44 + samples.length * 2).order(ByteOrder.LITTLE_ENDIAN);
        b.put(new byte[]{'R', 'I', 'F', 'F'}).putInt(36 + samples.length * 2).put(new byte[]{'W', 'A', 'V', 'E', 'f', 'm', 't', ' '})
            .putInt(16).putShort((short) 1).putShort((short) 1).putInt(Dictation.RATE).putInt(Dictation.RATE * 2).putShort((short) 2).putShort((short) 16)
            .put(new byte[]{'d', 'a', 't', 'a'}).putInt(samples.length * 2);
        for (float v : samples) b.putShort((short) Math.max(-32768, Math.min(32767, Math.round(v * 32768))));
        return b.array();
    }

    /**
     * What the phone sends (see backend/samples.mjs). {@code draft} is the on-device transcript, if one was made, or what
     * the dictation heard; {@code origin} says which dictation the audio came from ({@link LastTake.Take#origin}), null for
     * a sample recorded on the page.
     */
    static JSONObject payload(String id, long at, float[] samples, String reference, String voice, String place, String draft, boolean fromDraft,
                              List<Vocabulary.Entry> vocabulary, boolean cloud, boolean cleanup, String device, String build, String model, JSONObject origin) throws Exception {
        return new JSONObject().putOpt("origin", origin).put("id", id).put("at", at).put("reference", reference.trim()).put("voice", voice).put("place", place)
            .put("audio", java.util.Base64.getEncoder().encodeToString(wav(samples)))
            .put("draft", draft == null ? "" : draft).put("fromDraft", fromDraft)
            .put("vocabulary", new JSONArray(Vocabulary.toJson(vocabulary)))
            .put("settings", new JSONObject().put("cloud", cloud).put("cleanup", cleanup))
            .put("device", device).put("build", build).put("model", model);
    }

    /** "0:07", "1:30": a recording's length on the page. */
    static String clock(int samples) { int s = samples / Dictation.RATE; return s / 60 + ":" + (s % 60 < 10 ? "0" : "") + s % 60; }

    /** "12 samples on your Mac", "1 sample on your Mac", "None on your Mac yet". */
    static String count(int n) { return n <= 0 ? "None on your Mac yet" : n + (n == 1 ? " sample" : " samples") + " on your Mac"; }
}
