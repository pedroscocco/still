package dev.still.launcher;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import org.junit.Test;

/** The voice sample's WAV and labels (see VoiceSamples). */
public class VoiceSamplesTest {
    @Test public void wavKeepsTheRecordersExactSamples() throws Exception {
        short[] pcm = {0, 1, -1, 1234, -32768, 32767, 7};
        float[] samples = new float[pcm.length]; for (int i = 0; i < pcm.length; i++) samples[i] = pcm[i] / 32768f; // As Dictation.Buffer gives them.
        byte[] wav = VoiceSamples.wav(samples);
        ByteBuffer b = ByteBuffer.wrap(wav).order(ByteOrder.LITTLE_ENDIAN);
        assertEquals("RIFF", new String(wav, 0, 4, "US-ASCII")); assertEquals(36 + pcm.length * 2, b.getInt(4));
        assertEquals("WAVEfmt ", new String(wav, 8, 8, "US-ASCII")); assertEquals(1, b.getShort(20)); assertEquals(1, b.getShort(22));
        assertEquals(16000, b.getInt(24)); assertEquals(16, b.getShort(34)); assertEquals("data", new String(wav, 36, 4, "US-ASCII"));
        short[] back = new short[pcm.length]; for (int i = 0; i < pcm.length; i++) back[i] = b.getShort(44 + 2 * i);
        assertArrayEquals(pcm, back);
        // And Dictation.readWav (the debug hooks, the bench's reader) reads it back.
        java.io.File f = java.io.File.createTempFile("sample", ".wav"); f.deleteOnExit(); java.nio.file.Files.write(f.toPath(), wav);
        assertArrayEquals(samples, Dictation.readWav(f), 0f);
    }

    @Test public void labels() {
        assertEquals("0:00", VoiceSamples.clock(0)); assertEquals("0:07", VoiceSamples.clock(16000 * 7 + 100)); assertEquals("2:00", VoiceSamples.clock(16000 * 120));
        assertEquals("None on your Mac yet", VoiceSamples.count(0)); assertEquals("1 sample on your Mac", VoiceSamples.count(1)); assertEquals("12 samples on your Mac", VoiceSamples.count(12));
    }
}
