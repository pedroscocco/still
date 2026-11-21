package dev.still.launcher;

import android.content.Context;
import android.test.InstrumentationTestCase;
import java.io.File;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;

/**
 * The real Silero model on recorded fixtures (assets/vad, 16 kHz mono, made with macOS `say` and synthetic noise):
 * a whisper around -50 dBFS peak is speech, and pink noise at -50 dBFS RMS, digital silence and a tap on the glass are
 * not (report b311c0c6: near-silence must give nothing, or Parakeet invents words). Run on your own emulator only
 * (see docs/implementation.md, Dictation), with adb shell am instrument, never connectedDebugAndroidTest.
 */
@SuppressWarnings("deprecation") // The platform's own test runner, so the build needs no test libraries.
public class VadFixtureTest extends InstrumentationTestCase {
    private Context app() { return getInstrumentation().getTargetContext(); }

    private float[] fixture(String name) throws Exception {
        File file = new File(app().getCacheDir(), "vad-" + name);
        try (InputStream in = getInstrumentation().getContext().getAssets().open("vad/" + name)) { Files.copy(in, file.toPath(), StandardCopyOption.REPLACE_EXISTING); }
        try { return Dictation.readWav(file); } finally { file.delete(); }
    }

    public void testTheModelLoads() { try (Vad vad = Vad.open(app())) { assertEquals("silero", vad.kind()); } }

    public void testAWhisperIsHeard() throws Exception {
        float[] whisper = fixture("whisper.wav");
        assertFalse("the old level gate missed it", Speech.in(Vad.LEVEL, whisper));
        Vad.Clip clip = Vad.trim(app(), whisper);
        assertTrue("speech " + clip.speechSeconds + " s", clip.speechSeconds >= 2f); // The sentence is about 3.5 s.
        assertTrue("kept " + clip.seconds() + " s of " + whisper.length / 16000f, clip.seconds() <= whisper.length / 16000f);
        assertEquals("boosted to the most", 8f, clip.gain(), 0.01f);
    }

    public void testNoiseSilenceAndATapAreNot() throws Exception {
        for (String name : new String[]{"noise.wav", "silence.wav", "tap.wav"}) {
            Vad.Clip clip = Vad.trim(app(), fixture(name));
            assertTrue(name + ": kept " + clip.seconds() + " s", clip.empty());
        }
    }
}
