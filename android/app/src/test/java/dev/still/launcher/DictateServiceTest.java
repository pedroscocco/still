package dev.still.launcher;

import static org.junit.Assert.*;

import android.content.SharedPreferences;
import java.util.*;
import org.junit.Test;

public class DictateServiceTest {
    static final String PKG = "dev.still.launcher", CLS = "dev.still.launcher.DictateService";

    @Test public void readsAndroidsSwitchList() {
        assertTrue(DictateService.listed(PKG + "/" + CLS, PKG, CLS));
        assertTrue(DictateService.listed("com.other/.Svc:" + PKG + "/.DictateService", PKG, CLS));
        assertFalse(DictateService.listed("com.other/.Svc", PKG, CLS));
        assertFalse(DictateService.listed(PKG + ".debug/.DictateService", PKG, CLS));
        assertFalse(DictateService.listed("", PKG, CLS));
        assertFalse(DictateService.listed(null, PKG, CLS));
    }

    @Test public void existingUserKeepsThePebble() {
        Prefs p = new Prefs();
        DictateService.choosePebbleOnConnect(p); // Service on from before blocks: no choice stored.
        assertEquals(Boolean.TRUE, p.map.get("dictatePebble"));
    }

    @Test public void blocksOnlyChoiceIsKept() {
        Prefs p = new Prefs(); p.map.put("dictatePebble", false); // Catch them everywhere wrote it before the switch went on.
        DictateService.choosePebbleOnConnect(p);
        assertEquals(Boolean.FALSE, p.map.get("dictatePebble"));
    }

    /** Just enough SharedPreferences for the pebble choice. */
    static final class Prefs implements SharedPreferences {
        final Map<String, Object> map = new HashMap<>();
        public Map<String, ?> getAll() { return map; }
        public String getString(String k, String d) { return map.containsKey(k) ? (String) map.get(k) : d; }
        public Set<String> getStringSet(String k, Set<String> d) { return d; }
        public int getInt(String k, int d) { return d; }
        public long getLong(String k, long d) { return d; }
        public float getFloat(String k, float d) { return d; }
        public boolean getBoolean(String k, boolean d) { return map.containsKey(k) ? (Boolean) map.get(k) : d; }
        public boolean contains(String k) { return map.containsKey(k); }
        public void registerOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) {}
        public void unregisterOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) {}
        public Editor edit() {
            Map<String, Object> pending = new HashMap<>();
            return new Editor() {
                public Editor putString(String k, String v) { pending.put(k, v); return this; }
                public Editor putStringSet(String k, Set<String> v) { pending.put(k, v); return this; }
                public Editor putInt(String k, int v) { pending.put(k, v); return this; }
                public Editor putLong(String k, long v) { pending.put(k, v); return this; }
                public Editor putFloat(String k, float v) { pending.put(k, v); return this; }
                public Editor putBoolean(String k, boolean v) { pending.put(k, v); return this; }
                public Editor remove(String k) { pending.put(k, null); return this; }
                public Editor clear() { map.clear(); return this; }
                public boolean commit() { apply(); return true; }
                public void apply() { pending.forEach((k, v) -> { if (v == null) map.remove(k); else map.put(k, v); }); }
            };
        }
    }
}
