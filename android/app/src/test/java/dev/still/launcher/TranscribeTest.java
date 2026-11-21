package dev.still.launcher;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import org.junit.Test;

/** The cloud transcription request (ChatGpt.multipart), the WAV fallback, and Transcribe's tier rules and made-up-text guard. */
public class TranscribeTest {
    @Test public void multipartBodyMatchesCodex() {
        byte[] audio = {0, 1, 2, (byte) 255, '\r', '\n'};
        byte[] body = ChatGpt.multipart("b0und", "audio/mp4", audio);
        String head = "--b0und\r\nContent-Disposition: form-data; name=\"file\"; filename=\"audio.m4a\"\r\nContent-Type: audio/mp4\r\n\r\n", tail = "\r\n--b0und--\r\n";
        assertEquals(head.length() + audio.length + tail.length(), body.length);
        assertEquals(head, new String(body, 0, head.length(), StandardCharsets.UTF_8));
        assertArrayEquals("audio bytes go in unchanged", audio, Arrays.copyOfRange(body, head.length(), head.length() + audio.length));
        assertEquals(tail, new String(body, head.length() + audio.length, tail.length(), StandardCharsets.UTF_8));
    }

    @Test public void multipartNamesEachFormatLikeCodex() {
        assertEquals("wav", ChatGpt.audioExtension("audio/wav"));
        assertEquals("m4a", ChatGpt.audioExtension("audio/mp4"));
        assertEquals("ogg", ChatGpt.audioExtension("audio/ogg"));
        assertNull(ChatGpt.audioExtension("audio/x-unknown"));
        assertThrows(IllegalArgumentException.class, () -> ChatGpt.multipart("b", "audio/flac", new byte[1]));
        assertEquals(true, new String(ChatGpt.multipart("b", "audio/wav", new byte[0]), StandardCharsets.UTF_8).contains("filename=\"audio.wav\"\r\nContent-Type: audio/wav\r\n"));
    }

    @Test public void wavIs16BitMono16k() {
        Transcribe.Encoded wav = Transcribe.Wav.wav(new float[]{0f, 0.5f, -1f, 2f});
        assertEquals("audio/wav", wav.mime);
        ByteBuffer b = ByteBuffer.wrap(wav.bytes).order(ByteOrder.LITTLE_ENDIAN);
        assertEquals(44 + 8, wav.bytes.length);
        assertEquals("RIFF", new String(wav.bytes, 0, 4, StandardCharsets.US_ASCII)); assertEquals(36 + 8, b.getInt(4));
        assertEquals("WAVE", new String(wav.bytes, 8, 4, StandardCharsets.US_ASCII));
        assertEquals(1, b.getShort(20)); assertEquals(1, b.getShort(22)); assertEquals(16000, b.getInt(24)); assertEquals(32000, b.getInt(28)); assertEquals(16, b.getShort(34));
        assertEquals("data", new String(wav.bytes, 36, 4, StandardCharsets.US_ASCII)); assertEquals(8, b.getInt(40));
        assertEquals(0, b.getShort(44)); assertEquals(16384, b.getShort(46)); assertEquals(-32768, b.getShort(48)); assertEquals("clipped, not wrapped", 32767, b.getShort(50));
    }

    @Test public void cloudOnlyWhenOnSignedInOnlineAndSpeechHeard() {
        assertNull(Transcribe.skip(true, true, true, 4f));
        assertEquals("off by default means never uploaded", "off", Transcribe.skip(false, true, true, 4f));
        assertEquals("no_speech", Transcribe.skip(true, true, true, 0f));
        assertEquals("a breath or a tap is not speech", "no_speech", Transcribe.skip(true, true, true, 0.2f));
        assertEquals("no_speech", Transcribe.skip(true, true, true, Float.NaN));
        assertEquals("signed_out", Transcribe.skip(true, false, true, 4f));
        assertEquals("offline", Transcribe.skip(true, true, false, 4f));
    }

    @Test public void budgetIsTwoSecondsPlus30msPerSecond() {
        assertEquals(2000, Transcribe.budget(0));
        assertEquals(2300, Transcribe.budget(10));
        assertEquals(5600, Transcribe.budget(120));
    }

    @Test public void guardDropsMadeUpText() {
        String name = "Ana Maria Souza";
        assertNull(Transcribe.guard("Move my dentist appointment to Thursday.", 3.5f, name));
        assertEquals("empty", Transcribe.guard("  ", 3f, name));
        assertEquals("empty", Transcribe.guard("...", 3f, name));
        assertEquals("the account holder's name, made up from near-silence", "account_name", Transcribe.guard("Ana Maria Souza.", 1.0f, name));
        assertEquals("account_name", Transcribe.guard("ana maria souza", 8f, name));
        assertEquals("account_name", Transcribe.guard("Ana.", 2f, name));
        assertNull("a sentence with the name in it is fine", Transcribe.guard("Ana Maria Souza is my name.", 2f, name));
        assertNull(Transcribe.guard("Ana Maria Souza.", 1f, ""));
        assertEquals("sign_off", Transcribe.guard("Thank you.", 1.2f, name));
        assertEquals("sign_off", Transcribe.guard("Thanks for watching!", 0.8f, name));
        assertNull("a sign-off said at length is real", Transcribe.guard("Thank you.", 5f, name));
        assertEquals("too_long", Transcribe.guard("x".repeat(80), 2f, name));
        assertNull(Transcribe.guard("x".repeat(70), 2f, name));
    }
}
