package dev.still.launcher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import org.junit.Test;

/** Where listening on home and in the report cuts your speech into live phrases (see Listen.Cutter). */
public class ListenTest {
    private static final int S = Dictation.RATE;

    private static Listen.Cutter cut(float[] samples) {
        Listen.Cutter cutter = new Listen.Cutter(); cutter.scan((from, to) -> java.util.Arrays.copyOfRange(samples, from, to), samples.length, SpeechTest.SCRIPT); return cutter;
    }

    @Test public void quietBeforeSpeechIsLetGo() {
        Listen.Cutter cutter = cut(SpeechTest.script(3, 0.02)); // 3 s of room noise
        assertFalse(cutter.speech()); assertNull(cutter.ready.peek());
        int held = 3 * S - cutter.forgettable(); assertTrue("held " + held, held <= Speech.PAD + 2 * Speech.WINDOW);
    }

    @Test public void aPauseEndsThePhraseWithPaddingAroundTheSpeech() {
        float[] audio = SpeechTest.script(2.048, 0, 1.536, 0.7, 0.4, 0.05); // A pause too short to end it.
        Listen.Cutter cutter = cut(audio); assertTrue(cutter.speech()); assertNull(cutter.ready.peek());
        assertEquals(2048 * S / 1000 - Speech.PAD, cutter.start());
        cutter = cut(SpeechTest.script(2.048, 0, 1.536, 0.7, 0.8, 0.05));
        int[] phrase = cutter.ready.poll(); assertFalse(cutter.speech());
        assertEquals(2048 * S / 1000 - Speech.PAD, phrase[0]); assertEquals((2048 + 1536) * S / 1000 + Speech.PAD, phrase[1]);
    }

    @Test public void aTapMakesNoPhrase() {
        Listen.Cutter cutter = cut(SpeechTest.script(1, 0, 0.064, 0.95, 2, 0)); assertNull(cutter.ready.peek()); assertFalse(cutter.tracker.heard());
    }

    @Test public void aLongBreathlessPhraseIsCutAnyway() {
        Listen.Cutter cutter = cut(SpeechTest.script(1, 0, 14.5, 0.9));
        int[] phrase = cutter.ready.poll(); assertTrue(phrase != null); assertEquals(Listen.Cutter.LONGEST, phrase[1] - phrase[0], Speech.WINDOW);
        assertTrue("the rest goes on as a new phrase", cutter.speech()); assertEquals(phrase[1], cutter.start());
    }

    @Test public void joinsPhrases() {
        assertEquals("Hello there. Open maps", Listen.join("Hello there.", "Open maps"));
        assertEquals("Open maps", Listen.join("", "Open maps")); assertEquals("Hi.", Listen.join("Hi.", ""));
    }
}
