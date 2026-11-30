package dev.still.launcher;

import static org.junit.Assert.*;

import android.text.InputType;
import android.view.inputmethod.EditorInfo;
import org.junit.Test;

public class VoiceKeyboardTest {
    static final int TEXT = InputType.TYPE_CLASS_TEXT;

    @Test public void listensInOrdinaryTextBoxes() {
        assertNull(VoiceKeyboard.refusal(TEXT, 0, "Message", null));
        assertNull(VoiceKeyboard.refusal(TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES, EditorInfo.IME_ACTION_SEND, null, null));
        assertNull(VoiceKeyboard.refusal(TEXT | InputType.TYPE_TEXT_VARIATION_URI, EditorInfo.IME_ACTION_GO, "Search or type URL", null)); // Chrome's address bar.
        assertNull(VoiceKeyboard.refusal(TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, 0, "Email", null));
        assertNull(VoiceKeyboard.refusal(TEXT, 0, "Pinned notes", "Spinning class")); // "pin" only as a whole word.
    }

    @Test public void neverInPasswordFields() {
        for (int v : new int[]{InputType.TYPE_TEXT_VARIATION_PASSWORD, InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD, InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD})
            assertEquals("password", VoiceKeyboard.refusal(TEXT | v, 0, null, null));
        assertEquals("password", VoiceKeyboard.refusal(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD, 0, null, null));
    }

    @Test public void neverWhereTheAppAsksForPrivacy() {
        assertEquals("private", VoiceKeyboard.refusal(TEXT, EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING, null, null));
        assertEquals("private", VoiceKeyboard.refusal(TEXT | InputType.TYPE_TEXT_VARIATION_URI, EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING | EditorInfo.IME_ACTION_GO, null, null)); // An incognito tab.
    }

    @Test public void neverWhereTheHintNamesASecret() {
        assertEquals("sensitive", VoiceKeyboard.refusal(TEXT, 0, "Password", null));
        assertEquals("sensitive", VoiceKeyboard.refusal(TEXT, 0, "Enter your PIN", null));
        assertEquals("sensitive", VoiceKeyboard.refusal(TEXT, 0, null, "Senha"));
        assertEquals("sensitive", VoiceKeyboard.refusal(TEXT, 0, "Security code (CVV)", null));
        assertEquals("sensitive", VoiceKeyboard.refusal(TEXT, 0, "One-time code", null));
        assertEquals("sensitive", VoiceKeyboard.refusal(TEXT, 0, "Número do cartão", null));
        assertEquals("sensitive", VoiceKeyboard.refusal(TEXT, 0, "Código de verificação", null));
    }

    @Test public void onlyTextBoxes() {
        assertEquals("not_text", VoiceKeyboard.refusal(InputType.TYPE_CLASS_NUMBER, 0, "Amount", null));
        assertEquals("not_text", VoiceKeyboard.refusal(InputType.TYPE_CLASS_PHONE, 0, null, null));
        assertEquals("not_text", VoiceKeyboard.refusal(InputType.TYPE_CLASS_DATETIME, 0, null, null));
        assertEquals("not_text", VoiceKeyboard.refusal(InputType.TYPE_NULL, 0, null, null));
        for (String r : new String[]{"password", "private", "sensitive", "not_text"}) assertFalse(VoiceKeyboard.refusalText(r).isEmpty());
    }

    @Test public void enterIsTheFieldsOwnAction() {
        assertEquals("Go", VoiceKeyboard.actionLabel(TEXT | InputType.TYPE_TEXT_VARIATION_URI, EditorInfo.IME_ACTION_GO, null));
        assertEquals("Search", VoiceKeyboard.actionLabel(TEXT, EditorInfo.IME_ACTION_SEARCH, null));
        assertEquals("Send", VoiceKeyboard.actionLabel(TEXT, EditorInfo.IME_ACTION_SEND, null));
        assertEquals("Post", VoiceKeyboard.actionLabel(TEXT, EditorInfo.IME_ACTION_DONE, "Post"));
        assertEquals("New line", VoiceKeyboard.actionLabel(TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE, EditorInfo.IME_ACTION_SEND, null));
        assertNull(VoiceKeyboard.actionLabel(TEXT, EditorInfo.IME_ACTION_SEND | EditorInfo.IME_FLAG_NO_ENTER_ACTION, null));
        assertNull(VoiceKeyboard.actionLabel(TEXT, EditorInfo.IME_ACTION_UNSPECIFIED, null));
        assertNull(VoiceKeyboard.actionLabel(TEXT, EditorInfo.IME_ACTION_NONE, null));
    }

    @Test public void liveWordsKeepTheNewest() {
        assertEquals("short", VoiceKeyboard.tail("short"));
        String long_ = "one two three four five six seven eight nine ten eleven twelve thirteen fourteen fifteen sixteen seventeen";
        String t = VoiceKeyboard.tail(long_);
        assertTrue(t.startsWith("…")); assertTrue(t.endsWith("seventeen")); assertTrue(t.length() <= 91);
        assertFalse(t.substring(1).startsWith(" "));
    }

    @Test public void keyboardDictationsCanBecomeSamples() {
        assertEquals(LastTake.KEYBOARD, LastTake.surface("voice_keyboard"));
    }
}
