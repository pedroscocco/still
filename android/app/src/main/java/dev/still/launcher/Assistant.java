package dev.still.launcher;

import android.content.Context;
import android.content.Intent;
import org.json.JSONArray;
import org.json.JSONObject;
import java.net.HttpURLConnection;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/** One request, one outcome: a short answer, or one validated action. There is no conversation. */
final class Assistant {
    /** A request in progress: ChatGPT's, or an experiment's (Experiment.Answers). */
    interface Running { void cancel(); }
    interface Listener {
        void text(String soFar); void action(Intent intent, String description); void answered(String text); void failed(String message);
        /** After an action, the stream's end: {@code error} is null if it completed, or why it was cut. Not shown: the action already happened. */
        default void streamEnded(String error) {}
        /** What it's doing before any words come (an experiment's tool use); shown in the status line. */
        default void working(String status) {}
    }

    private final AtomicReference<HttpURLConnection> connection = new AtomicReference<>();
    private final AtomicBoolean cancelled = new AtomicBoolean();

    static String instructions(Context c, List<Actions.App> apps, String name, String about) {
        String who = name.isEmpty() ? "the user" : name;
        return "You are Still, the interface of " + who + "'s minimalist Android phone. Its purpose is to help them use the phone less: do the one thing asked, then get out of the way.\n\n"
            + "Every request is a single turn. You cannot ask follow-up questions and there is no conversation afterwards. Decide:\n"
            + "1. If they want to do something on the phone (open an app, directions, play or find something, message, email or call someone, set a timer or alarm, add an event, save a note), call exactly one tool with everything pre-filled. They finish it in the app (for example, pressing send), so never claim it was done.\n"
            + "2. Otherwise answer in plain text: short (usually one to three sentences), no markdown headings or lists unless essential, no follow-up questions or offers of more help.\n"
            + "If a request is ambiguous, make the most reasonable choice. Prefer their installed apps. URL-encode link parameters.\n\n"
            + Actions.catalog(apps)
            + (about.isBlank() ? "" : "\nAbout " + who + " (their own words):\n" + about.trim() + "\n");
    }

    /**
     * {@code previous} is set when the user came straight back after this same request took an action (see
     * MainActivity.RETURN_WINDOW_MS): the description of that action, so the model picks something else. The
     * result still only goes through the validated tools in Actions.
     */
    void run(Context c, String prompt, String previous, List<Actions.App> apps, String name, String about, Listener listener) {
        new Thread(() -> {
            StringBuilder answer = new StringBuilder(); AtomicReference<Exception> invalid = new AtomicReference<>(); AtomicBoolean acted = new AtomicBoolean();
            try {
                String now = ZonedDateTime.now().format(DateTimeFormatter.ofPattern("EEEE d MMMM yyyy, HH:mm", Locale.ENGLISH)) + " (" + ZoneId.systemDefault().getId() + ")";
                JSONObject body = new JSONObject().put("model", ChatGpt.MODEL).put("instructions", instructions(c, apps, name, about))
                    .put("input", new JSONArray().put(new JSONObject().put("type", "message").put("role", "user")
                        .put("content", new JSONArray().put(new JSONObject().put("type", "input_text").put("text", "Local time: " + now + "\n\n" + prompt + retryNote(previous))))))
                    .put("tools", Actions.tools()).put("tool_choice", "auto").put("parallel_tool_calls", false)
                    .put("reasoning", new JSONObject().put("effort", ChatGpt.EFFORT)).put("store", false).put("stream", true)
                    .put("prompt_cache_key", "still-" + Diagnostics.device());
                ChatGpt.respond(c, body, new ChatGpt.Stream() {
                    public void text(String delta) { if (cancelled.get()) return; answer.append(delta); listener.text(answer.toString()); }
                    public void tool(String tool, JSONObject args) {
                        if (cancelled.get() || acted.get()) return;
                        try { Intent intent = Actions.intent(c, tool, args); acted.set(true); listener.action(intent, Actions.describe(c, tool, intent)); }
                        catch (Exception e) { invalid.set(e); Diagnostics.error("assistant_action_invalid", tool + ": " + e.getMessage()); }
                    }
                }, connection);
                if (acted.get()) { listener.streamEnded(null); return; }
                if (cancelled.get()) return;
                if (answer.length() > 0) listener.answered(answer.toString().trim());
                else listener.failed(invalid.get() != null ? invalid.get().getMessage() : "No answer came back. Try again.");
            } catch (Exception e) {
                // Once the app has opened, Still goes to the background and Android may cut the rest of the stream
                // ("Software caused connection abort"). The request already did what it was for, so that isn't an error.
                if (acted.get()) { String why = cause(e); Diagnostics.action("assistant_tail_cut", why); listener.streamEnded(why); }
                else if (!cancelled.get()) listener.failed(e.getMessage());
            }
        }, "still-assistant").start();
    }

    private static String cause(Exception e) { Throwable t = e.getCause() != null ? e.getCause() : e; return t.getClass().getSimpleName() + ": " + t.getMessage(); }

    static String retryNote(String previous) {
        return previous == null ? "" : "\n\n(Still already tried this request with " + previous + ", and they came straight back, so that was probably not what they meant."
            + " Do something different: another app, link or tool, or answer in text if no action fits.)";
    }

    void cancel() { cancelled.set(true); HttpURLConnection conn = connection.get(); if (conn != null) conn.disconnect(); }
}
