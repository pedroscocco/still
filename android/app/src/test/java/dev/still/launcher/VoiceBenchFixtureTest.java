package dev.still.launcher;

import static org.junit.Assert.assertEquals;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

/**
 * The Mac benchmark ports Speech, Vad.Tracker/Clip and Conditioning to Python (scripts/voice-bench.py) and
 * Vocabulary to JavaScript (scripts/bench/vocabulary.mjs). All sides
 * check themselves against scripts/fixtures/voice-bench-cases.json, so a change here that the port doesn't follow
 * fails (regenerate the fixture's expectations only together with the port).
 */
public class VoiceBenchFixtureTest {
    private static JSONObject fixture() throws Exception {
        Path p = Path.of("../../scripts/fixtures/voice-bench-cases.json"); if (!Files.exists(p)) p = Path.of("scripts/fixtures/voice-bench-cases.json");
        return new JSONObject(new String(Files.readAllBytes(p), StandardCharsets.UTF_8));
    }
    private static float[] scores(JSONArray a) throws Exception { float[] out = new float[a.length()]; for (int i = 0; i < out.length; i++) out[i] = (float) a.getDouble(i); return out; }

    @Test public void speechSegmentsMatchThePort() throws Exception {
        JSONArray cases = fixture().getJSONArray("speech");
        for (int c = 0; c < cases.length(); c++) {
            JSONObject k = cases.getJSONObject(c); Speech s = new Speech(); List<Integer> events = new ArrayList<>();
            for (float v : scores(k.getJSONArray("scores"))) events.add(s.window(v));
            events.add(s.finish());
            List<Integer> want = new ArrayList<>(); JSONArray w = k.getJSONArray("events"); for (int i = 0; i < w.length(); i++) want.add(w.getInt(i));
            assertEquals(k.getString("name"), want, events);
            assertEquals(k.getString("name"), k.getDouble("seconds"), s.seconds(), 1e-4);
            assertEquals(k.getString("name"), k.getBoolean("heard"), s.heard());
        }
    }

    @Test public void keptSpeechMatchesThePort() throws Exception {
        JSONArray cases = fixture().getJSONArray("tracker");
        for (int c = 0; c < cases.length(); c++) {
            JSONObject k = cases.getJSONObject(c); float[] sc = scores(k.getJSONArray("scores")); int[] at = {0};
            Vad.Tracker t = Vad.track(new float[sc.length * Speech.WINDOW + k.getInt("tail")], w -> sc[at[0]++], "fixture");
            String name = k.getString("name");
            assertEquals(name, k.getInt("length"), t.clip.length());
            assertEquals(name, k.getJSONArray("pauses").toString(), pairs(t.clip.pauses));
            assertEquals(name, k.getDouble("speechSeconds"), t.clip.speechSeconds, 1e-4);
            assertEquals(name, k.getJSONArray("chunks").toString(), pairs(t.clip.chunks(k.getInt("longest"))));
        }
    }

    @Test public void gainMatchesThePort() throws Exception {
        JSONArray cases = fixture().getJSONArray("conditioning");
        for (int c = 0; c < cases.length(); c++) {
            JSONObject k = cases.getJSONObject(c); float[] x = new float[k.getInt("samples")];
            for (int i = 0; i < x.length; i++) x[i] = (float) (k.getDouble("amplitude") * Math.sin(2 * Math.PI * k.getDouble("hz") * i / Dictation.RATE) + k.getDouble("dc"));
            float level = Conditioning.level(x), gain = Conditioning.gain(level); float peak = 0; for (float v : Conditioning.apply(x, gain)) peak = Math.max(peak, Math.abs(v));
            String name = k.getString("name");
            assertEquals(name, k.getDouble("level"), level, 1e-4 * Math.max(1, k.getDouble("level")));
            assertEquals(name, k.getDouble("gain"), gain, 1e-4 * Math.max(1, k.getDouble("gain")));
            assertEquals(name, k.getDouble("peak"), peak, 1e-4);
        }
    }

    @Test public void vocabularyMatchesThePort() throws Exception {
        JSONArray groups = fixture().getJSONArray("vocabulary");
        for (int g = 0; g < groups.length(); g++) {
            JSONObject group = groups.getJSONObject(g); List<Vocabulary.Entry> entries = Vocabulary.fromJson(group.getJSONArray("entries").toString());
            JSONArray cases = group.getJSONArray("cases");
            for (int c = 0; c < cases.length(); c++) assertEquals(group.getString("name"), cases.getJSONArray(c).getString(1), Vocabulary.apply(entries, cases.getJSONArray(c).getString(0)));
        }
    }

    private static String pairs(List<int[]> list) throws Exception { JSONArray a = new JSONArray(); for (int[] p : list) a.put(new JSONArray().put(p[0]).put(p[1])); return a.toString(); }
}
