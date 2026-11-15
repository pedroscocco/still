package dev.still.launcher;

import android.Manifest;
import android.app.*;
import android.app.role.RoleManager;
import android.content.*;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.hardware.SensorManager;
import android.net.ConnectivityManager;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.text.*;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.widget.*;
import org.json.*;
import java.io.File;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.*;

/**
 * Home: time, date, weather, and a greeting. The only control is the assistant button; long-press anywhere
 * for Settings. The assistant is single-turn: a prompt becomes either one short answer or one opened app.
 */
public class MainActivity extends Activity {
    private static final int BACKGROUND = Color.rgb(16,19,16), FOREGROUND = Color.rgb(235,238,229), MUTED = Color.rgb(153,163,148), ACCENT = Color.rgb(212,232,178);
    private static final int ASK_LOCATION = 1, ASK_MIC = 2;
    static volatile String currentPage = "home";
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private SharedPreferences prefs; private LinearLayout root; private String page = "home";
    private boolean destroyed = false, reporting = false; private Shake shake; private WhatsNew.Card whatsNew; private ReportDialog report; private String debugReportWav;
    // Assistant state
    private List<Actions.App> apps = List.of(); private Assistant running; private EditText input; private TextView status;
    private TextView downloadLine; private ImageButton talk; private Dictation.Recorder recorder; private boolean transcribing; private String draft = "";
    /** Coming back this soon after the assistant opened something suggests it got it wrong, so the request is offered again. Later, Still starts clean. */
    static final long RETURN_WINDOW_MS = 30_000;
    private String actedPrompt, actedDescription, actedLabel; private long actedAt, stoppedAt; // The last action, until Still is back in view.
    private String retryPrompt, retryDescription; private View retryRow; // "Not what you wanted?" on the assistant page.

    @Override public void onCreate(Bundle state) {
        super.onCreate(state); prefs = getSharedPreferences("still", 0); Diagnostics.init(this);
        shake = new Shake(getSystemService(SensorManager.class), this::openReport);
        getOnBackInvokedDispatcher().registerOnBackInvokedCallback(0, () -> { if (page.equals("apps")) settings(); else if (!page.equals("home")) home(); });
        if (!handle(getIntent())) home();
    }

    // ---- Building blocks ----

    private int dp(int n) { return Math.round(n * getResources().getDisplayMetrics().density); }
    private TextView text(String value, int size, int color) {
        TextView view = new TextView(this); view.setText(value); view.setTextColor(color); view.setTextSize(size); view.setPadding(0, dp(6), 0, dp(6)); return view;
    }
    private Button button(String title, Runnable action) {
        Button view = new Button(this); view.setText(title); view.setAllCaps(false); view.setTextColor(ACCENT); view.setTextSize(17); view.setMinHeight(dp(48)); view.setMinWidth(0);
        android.util.TypedValue ripple = new android.util.TypedValue(); getTheme().resolveAttribute(android.R.attr.selectableItemBackground, ripple, true);
        view.setBackgroundResource(ripple.resourceId); view.setGravity(Gravity.START | Gravity.CENTER_VERTICAL); view.setPadding(0, 0, dp(12), 0);
        view.setOnClickListener(v -> action.run()); return view;
    }
    private EditText field(String hint) {
        EditText view = new EditText(this); view.setTextColor(FOREGROUND); view.setHintTextColor(MUTED); view.setHint(hint); view.setTextSize(18); return view;
    }
    private ImageButton round(int icon, int size, boolean filled, String description, Runnable action) {
        ImageButton b = new ImageButton(this); b.setImageResource(icon); b.setContentDescription(description); b.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        b.setPadding(dp(size / 4), dp(size / 4), dp(size / 4), dp(size / 4)); style(b, filled); b.setOnClickListener(v -> action.run()); return b;
    }
    private void style(ImageButton b, boolean filled) {
        GradientDrawable circle = new GradientDrawable(); circle.setShape(GradientDrawable.OVAL);
        if (filled) circle.setColor(ACCENT); else circle.setStroke(dp(2), ACCENT);
        b.setBackground(circle); b.setImageTintList(ColorStateList.valueOf(filled ? BACKGROUND : ACCENT));
    }
    private View space() { View v = new View(this); v.setLayoutParams(new LinearLayout.LayoutParams(-1, 0, 1)); return v; }
    private void screen(String name) {
        if (input != null) draft = input.getText().toString();
        input = null; status = null; talk = null; downloadLine = null; retryRow = null; retryPrompt = null; retryDescription = null; page = name; currentPage = name; Diagnostics.screen(name);
        root = new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL); root.setBackgroundColor(BACKGROUND);
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            var bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.ime());
            view.setPadding(dp(28) + bars.left, dp(16) + bars.top, dp(28) + bars.right, dp(16) + bars.bottom); return insets;
        });
        getWindow().setStatusBarColor(BACKGROUND); getWindow().setNavigationBarColor(BACKGROUND);
        setContentView(root); root.requestApplyInsets();
    }
    private void heading(String title, Runnable back) {
        LinearLayout row = new LinearLayout(this); row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(text(title, 28, FOREGROUND), new LinearLayout.LayoutParams(0, -2, 1)); row.addView(button("Back", back)); root.addView(row);
    }
    private void section(LinearLayout parent, String title) { TextView t = text(title, 13, ACCENT); t.setPadding(0, dp(26), 0, dp(2)); t.setAllCaps(true); t.setLetterSpacing(0.08f); parent.addView(t); }

    // ---- Home ----

    /** The ChatGPT first name is decrypted from the Keystore, so home uses a copy cached by {@link #refreshName()}. */
    private String name() { String n = prefs.getString("name", "").trim(); return n.isEmpty() ? prefs.getString("chatgptFirstName", "") : n; }
    private void refreshName() {
        worker.execute(() -> { String first = ChatGpt.firstName(this);
            if (!first.equals(prefs.getString("chatgptFirstName", ""))) { prefs.edit().putString("chatgptFirstName", first).apply(); ui(() -> { if (page.equals("home")) home(); }); } });
    }

    /** A few greetings per part of the day; the choice changes every couple of hours, not on every redraw. */
    private String greeting() {
        Calendar now = Calendar.getInstance(); int hour = now.get(Calendar.HOUR_OF_DAY); String n = name(), to = n.isEmpty() ? "" : ", " + n;
        String[] options = hour >= 5 && hour < 12 ? new String[]{"Good morning" + to + ".", "Morning" + to + ".", n.isEmpty() ? "Hello." : "Hi " + n + "."}
            : hour >= 12 && hour < 17 ? new String[]{"Good afternoon" + to + ".", n.isEmpty() ? "Hello." : "Hi " + n + ".", "Take it slow" + to + "."}
            : hour >= 17 && hour < 22 ? new String[]{"Good evening" + to + ".", "Evening" + to + ".", "Time to wind down" + to + "."}
            : new String[]{"Still up" + to + "?", "Rest well" + to + ".", "Quiet hours" + to + "."};
        return options[(now.get(Calendar.DAY_OF_YEAR) + hour / 2) % options.length];
    }

    private void home() {
        cancelAssistant(); screen("home"); refreshName();
        root.setOnLongClickListener(v -> { settings(); return true; });
        root.setContentDescription("Home. Long-press for settings.");
        TextClock clock = new TextClock(this); clock.setFormat12Hour("h:mm"); clock.setFormat24Hour("HH:mm"); clock.setTextSize(72); clock.setTextColor(FOREGROUND);
        clock.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL)); clock.setPadding(0, dp(28), 0, 0); root.addView(clock);
        root.addView(text(new SimpleDateFormat("EEEE, d MMMM", Locale.getDefault()).format(new Date()), 18, MUTED));
        TextView weather = text(Weather.cached(this), 18, MUTED); root.addView(weather);
        if (Weather.permitted(this)) Weather.refresh(this, line -> ui(() -> weather.setText(line)));
        else if (!prefs.getBoolean("askedLocation", false)) { prefs.edit().putBoolean("askedLocation", true).apply(); requestPermissions(new String[]{Manifest.permission.ACCESS_COARSE_LOCATION}, ASK_LOCATION); }
        root.addView(space());
        LinearLayout bottom = new LinearLayout(this); bottom.setGravity(Gravity.CENTER_VERTICAL);
        TextView hello = text(greeting(), 28, FOREGROUND); hello.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        bottom.addView(hello, new LinearLayout.LayoutParams(0, -2, 1));
        bottom.addView(round(R.drawable.ic_wave, 64, true, "Open assistant", this::assistant), new LinearLayout.LayoutParams(dp(64), dp(64)));
        root.addView(bottom);
    }

    // ---- Assistant ----

    private void assistant() { assistant(true); }
    private void assistant(boolean keyboard) {
        screen("assistant"); if (apps.isEmpty()) refreshApps();
        root.addView(space());
        input = new EditText(this); input.setTextColor(FOREGROUND); input.setHintTextColor(MUTED); input.setTextSize(26); input.setBackground(null);
        input.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL)); input.setHint("Ask, or open something");
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES | InputType.TYPE_TEXT_FLAG_AUTO_CORRECT);
        input.setHorizontallyScrolling(false); input.setMaxLines(6); input.setImeOptions(EditorInfo.IME_ACTION_GO);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(4000)}); input.setText(draft); input.setSelection(input.length());
        input.setOnEditorActionListener((v, action, event) -> { submit(); return true; });
        root.addView(input);
        LinearLayout suggestions = new LinearLayout(this); suggestions.setOrientation(LinearLayout.VERTICAL); root.addView(suggestions);
        status = text("", 15, MUTED); root.addView(status);
        input.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {} public void onTextChanged(CharSequence s, int a, int b, int c) {}
            public void afterTextChanged(Editable e) {
                updateTalk(); if (retryRow != null && !e.toString().trim().equals(retryPrompt)) clearRetry();
                suggestions.removeAllViews();
                for (Actions.App app : Actions.match(apps, e.toString(), 3)) {
                    TextView row = text("Open " + app.label(), 18, ACCENT); row.setMinHeight(dp(44)); row.setGravity(Gravity.CENTER_VERTICAL);
                    row.setOnClickListener(v -> launch(app)); suggestions.addView(row);
                }
            }
        });
        root.addView(space());
        LinearLayout bar = new LinearLayout(this); bar.setGravity(Gravity.CENTER);
        talk = round(R.drawable.ic_mic, 72, false, "Dictate", this::talkPressed); updateTalk(); bar.addView(talk, new LinearLayout.LayoutParams(dp(72), dp(72)));
        root.addView(bar);
        if (Dictation.downloading()) showDownload();
        // The speech model (~670 MB) loads only when you tap the microphone, while you speak: loading it here
        // competed with typing for CPU and memory in the first seconds.
        if (keyboard) showKeyboard();
    }
    /** The round button dictates when the composer is empty and sends once there's text; while recording it stops. */
    private void talkPressed() { if (recorder == null && !transcribing && input != null && !input.getText().toString().isBlank()) submit(); else toggleDictation(); }
    private void updateTalk() {
        if (talk == null || recorder != null) return; boolean send = input != null && !input.getText().toString().isBlank();
        talk.setImageResource(send ? R.drawable.ic_send : R.drawable.ic_mic); talk.setContentDescription(send ? "Send" : "Dictate"); style(talk, send);
    }
    /** The app list takes a PackageManager query per launch; keep it off the tap path and refresh it in the background. */
    private void refreshApps() {
        worker.execute(() -> { List<Actions.App> found = Actions.installed(this); ui(() -> apps = found); });
    }
    private void showKeyboard() {
        if (input == null) return; input.requestFocus();
        input.post(() -> { if (input != null) getWindow().getInsetsController().show(WindowInsets.Type.ime()); });
    }
    private void hideKeyboard() { getWindow().getInsetsController().hide(WindowInsets.Type.ime()); }

    private void launch(Actions.App app) {
        Diagnostics.action("launch_app", app.packageName()); forget();
        try { startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setComponent(ComponentName.unflattenFromString(app.component())).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)); home(); }
        catch (Exception e) { actedAt = 0; Diagnostics.error("launch_app", e); toast("That app is no longer available."); }
    }
    /** Done with this request: the composer starts empty next time (screen() would otherwise keep its text as the draft). */
    private void forget() { draft = ""; if (input != null) input.setText(""); }
    /** Remembers a request that opened something, in case you come straight back (see cameBack). */
    private void acted(String prompt, String description, String label) {
        actedPrompt = prompt; actedDescription = description; actedLabel = label; actedAt = SystemClock.elapsedRealtime();
    }
    private String label(Intent intent) {
        ComponentName target = intent.resolveActivity(getPackageManager());
        if (target != null) for (Actions.App app : apps) if (app.packageName().equals(target.getPackageName())) return app.label();
        return "an app";
    }

    /** Back in view after an action: straight back means it may have been the wrong thing, so offer it again; later, start clean. */
    private void cameBack() {
        long now = SystemClock.elapsedRealtime(), acted = actedAt; actedAt = 0;
        if (acted > 0 && now - acted <= RETURN_WINDOW_MS && page.equals("home")) { Diagnostics.action("assistant_return", (now - acted) + " ms"); returned(); }
        else if (retryRow != null && stoppedAt > 0 && now - stoppedAt > RETURN_WINDOW_MS) home();
    }
    /** The request you just made, editable, with "Try something else" (asks again, avoiding what it did) and "Clear". */
    private void returned() {
        String prompt = actedPrompt, previous = actedDescription;
        draft = prompt; assistant(false); retryPrompt = prompt; retryDescription = previous;
        status.setText("Opened " + actedLabel + ". Not what you wanted?");
        LinearLayout row = new LinearLayout(this); row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(button("Try something else", () -> { clearRetry(); ask(prompt, previous); }));
        row.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
        row.addView(button("Clear", () -> { Diagnostics.action("assistant_return_clear", ""); input.setText(""); showKeyboard(); }));
        root.addView(row, root.indexOfChild(status) + 1); retryRow = row;
    }
    private void clearRetry() {
        if (retryRow != null) { root.removeView(retryRow); retryRow = null; if (status != null) status.setText(""); }
        retryPrompt = null; retryDescription = null;
    }

    private void submit() {
        if (input == null || running != null || recorder != null || transcribing) return;
        String prompt = input.getText().toString().trim(); if (prompt.isEmpty()) return;
        // An app's exact name (or "open <name>") opens it instantly, offline, without the model.
        if (apps.isEmpty()) apps = Actions.installed(this); // Only if you send before the background load finished.
        String bare = prompt.replaceFirst("(?i)^open\\s+", "").replaceAll("[.!]+$", "");
        for (Actions.App app : apps) if (app.label().equalsIgnoreCase(bare)) { acted(prompt, "open_app → " + app.packageName(), app.label()); launch(app); return; }
        ask(prompt, null);
    }
    /** Sends a prompt to the model. {@code previous} describes the action it took last time, when retrying. */
    private void ask(String prompt, String previous) {
        if (input == null || running != null || recorder != null || transcribing) return;
        if (!ChatGpt.signedIn(this)) { status.setText("Sign in with ChatGPT in Settings (long-press the home screen) to ask anything. App names work without it."); return; }
        Diagnostics.action(previous == null ? "assistant_submit" : "assistant_retry", prompt.length() + " chars");
        input.setEnabled(false); status.setText("Thinking…"); hideKeyboard();
        Assistant assistant = new Assistant(); running = assistant; long started = System.currentTimeMillis();
        assistant.run(this, prompt, previous, apps, name(), prefs.getString("about", ""), new Assistant.Listener() {
            TextView answer;
            public void text(String soFar) { ui(() -> { if (running != assistant) return; if (answer == null) answer = answerScreen(prompt); answer.setText(soFar); }); }
            public void action(Intent intent, String description) {
                ui(() -> {
                    if (running != assistant) return; running = null;
                    Diagnostics.action("assistant_action", description + " in " + (System.currentTimeMillis() - started) + " ms");
                    try { Actions.start(MainActivity.this, intent); acted(prompt, description, label(intent)); forget(); home(); } catch (Exception e) { failed(e.getMessage()); }
                });
            }
            public void answered(String text) {
                ui(() -> {
                    if (running != assistant) return; running = null; forget();
                    Diagnostics.action("assistant_answer", text.length() + " chars in " + (System.currentTimeMillis() - started) + " ms");
                    if (answer == null) answer = answerScreen(prompt); answer.setText(text);
                });
            }
            public void failed(String message) {
                ui(() -> {
                    if (running != assistant && running != null) return; running = null;
                    Diagnostics.error("assistant_failed", message == null ? "" : message);
                    draft = prompt; if (!page.equals("assistant")) assistant();
                    input.setEnabled(true); status.setText(message == null ? "Something went wrong. Try again." : message);
                });
            }
        });
    }

    /** The single answer. There is no reply box: continue in ChatGPT, or go home. */
    private TextView answerScreen(String prompt) {
        screen("answer");
        TextView asked = text(prompt, 16, MUTED); asked.setMaxLines(3); asked.setEllipsize(TextUtils.TruncateAt.END); asked.setPadding(0, dp(24), 0, dp(12)); root.addView(asked);
        ScrollView scroll = new ScrollView(this); TextView answer = text("", 24, FOREGROUND); answer.setTextIsSelectable(true);
        answer.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL)); answer.setLineSpacing(0, 1.15f);
        scroll.addView(answer); root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout actions = new LinearLayout(this); actions.setGravity(Gravity.CENTER_VERTICAL);
        actions.addView(button("Continue in ChatGPT", () -> {
            Diagnostics.action("continue_in_chatgpt", "");
            try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://chatgpt.com/?q=" + URLEncoder.encode(prompt, StandardCharsets.UTF_8)))); home(); }
            catch (Exception e) { toast("ChatGPT couldn’t be opened."); }
        }));
        actions.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1)); actions.addView(button("Done", this::home)); root.addView(actions);
        return answer;
    }
    private void cancelAssistant() {
        if (running != null) { running.cancel(); running = null; }
        if (recorder != null) { Dictation.Recorder r = recorder; recorder = null; worker.execute(r::stop); }
    }

    // ---- Dictation ----

    private void toggleDictation() {
        if (transcribing) return;
        if (recorder != null) { stopDictation(); return; }
        if (!Dictation.ready(this)) { offerDownload(); return; }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) { requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, ASK_MIC); return; }
        try { recorder = new Dictation.Recorder(level -> ui(() -> { if (talk != null && recorder != null) { float s = 1 + level * 0.25f; talk.setScaleX(s); talk.setScaleY(s); } })); }
        catch (Exception e) { Diagnostics.error("dictation_start", e); status.setText("The microphone isn’t available."); return; }
        worker.execute(() -> Dictation.load(this)); // Load the model while you speak.
        hideKeyboard(); talk.setImageResource(R.drawable.ic_stop); talk.setContentDescription("Stop dictating"); style(talk, true); status.setText("Listening…");
    }
    private void stopDictation() {
        Dictation.Recorder r = recorder; recorder = null; transcribing = true;
        talk.setScaleX(1); talk.setScaleY(1); talk.setImageResource(R.drawable.ic_mic); talk.setContentDescription("Dictate"); style(talk, false); talk.setAlpha(0.4f); status.setText("Transcribing…");
        worker.execute(() -> {
            String text; try { text = Dictation.transcribe(this, r.stop()); } catch (Exception e) { Diagnostics.error("dictation", e); text = null; }
            String result = text; ui(() -> { transcribing = false; insertDictation(result); });
        });
    }
    private void insertDictation(String text) {
        if (talk != null) talk.setAlpha(1f); updateTalk();
        if (input == null) return;
        if (text == null) { status.setText("Couldn’t transcribe that. Try again."); return; }
        status.setText(text.isEmpty() ? "Didn’t catch anything." : "");
        if (!text.isEmpty()) { String before = input.getText().toString().trim(); input.setText(before.isEmpty() ? text : before + " " + text); input.setSelection(input.length()); }
        showKeyboard();
    }
    private void offerDownload() {
        if (Dictation.downloading()) { showDownload(); return; }
        boolean metered = getSystemService(ConnectivityManager.class).isActiveNetworkMetered();
        new AlertDialog.Builder(this).setTitle("Download the speech model?")
            .setMessage("Dictation runs entirely on this phone. The model is about 670 MB" + (metered ? ". You’re on a metered connection; Wi-Fi is recommended." : ", downloaded once."))
            .setNegativeButton("Not now", null).setPositiveButton("Download", (d, w) -> startDownload()).show();
    }
    private void startDownload() {
        Dictation.download(this, new Dictation.Progress() {
            public void update(long done, long total) { ui(MainActivity.this::showDownload); }
            public void finished(String error) { ui(() -> {
                if (status != null) status.setText(error == null ? "Speech model ready. Tap the microphone to talk." : error);
                if (report != null) report.status(error == null ? "Speech model ready. Tap the microphone to talk." : error);
                if (page.equals("settings")) settings();
            }); }
        });
        showDownload();
    }
    private void showDownload() {
        if (!Dictation.downloading()) return; String line = "Downloading speech model… " + Dictation.downloaded() * 100 / Dictation.TOTAL_BYTES + "%";
        if (status != null) status.setText(line); if (downloadLine != null) downloadLine.setText(line); if (report != null) report.status(line);
    }

    // ---- Settings ----

    private void settings() {
        cancelAssistant(); screen("settings"); heading("Settings", this::home);
        ScrollView scroll = new ScrollView(this); LinearLayout content = new LinearLayout(this); content.setOrientation(LinearLayout.VERTICAL); scroll.addView(content);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

        section(content, "Assistant");
        boolean signedIn = ChatGpt.signedIn(this);
        content.addView(text(signedIn ? "Signed in to ChatGPT as " + ChatGpt.email(this) + ". Requests use your ChatGPT plan with " + ChatGpt.MODEL + " (" + ChatGpt.EFFORT + " reasoning)."
            : "Sign in with your ChatGPT account. Requests go straight from this phone to ChatGPT and use your plan.", 15, MUTED));
        content.addView(button(signedIn ? "Sign out of ChatGPT" : "Sign in with ChatGPT", () -> {
            if (ChatGpt.signedIn(this)) { ChatGpt.signOut(this); settings(); return; }
            try { startActivity(ChatGpt.beginSignIn(this)); }
            catch (Exception e) { Diagnostics.error("chatgpt_signin_start", e); toast("Couldn’t start sign-in. Try again."); }
        }));
        EditText nameField = field(ChatGpt.firstName(this).isEmpty() ? "Your name" : "Your name (" + ChatGpt.firstName(this) + ")"); nameField.setSingleLine(true); nameField.setText(prefs.getString("name", "")); content.addView(nameField);
        EditText about = field("What should the assistant know about you? Apps you prefer, how you get around, what you like to read…");
        about.setMinLines(3); about.setGravity(Gravity.TOP); about.setText(prefs.getString("about", "")); about.setFilters(new InputFilter[]{new InputFilter.LengthFilter(2000)}); content.addView(about);
        content.addView(button("Save", () -> { prefs.edit().putString("name", nameField.getText().toString().trim()).putString("about", about.getText().toString().trim()).apply(); toast("Saved."); }));

        section(content, "Dictation");
        content.addView(downloadLine = text(Dictation.ready(this) ? "On-device speech model ready (Parakeet v3, ~670 MB). Audio never leaves the phone."
            : Dictation.downloading() ? "Downloading speech model… " + Dictation.downloaded() * 100 / Dictation.TOTAL_BYTES + "%"
            : "Dictation uses an on-device model (Parakeet v3, ~670 MB, 25 languages).", 15, MUTED));
        if (Dictation.ready(this)) content.addView(button("Delete speech model", () -> { worker.execute(() -> { Dictation.delete(this); ui(this::settings); }); }));
        else if (!Dictation.downloading()) content.addView(button("Download speech model", this::offerDownload));

        section(content, "Home");
        if (!Weather.permitted(this)) content.addView(button("Show weather (approximate location)", () -> requestPermissions(new String[]{Manifest.permission.ACCESS_COARSE_LOCATION}, ASK_LOCATION)));
        content.addView(button("Make Still your home", () -> {
            RoleManager manager = getSystemService(RoleManager.class);
            if (manager.isRoleAvailable(RoleManager.ROLE_HOME)) startActivityForResult(manager.createRequestRoleIntent(RoleManager.ROLE_HOME), 1);
            else startActivity(new Intent(Settings.ACTION_HOME_SETTINGS));
        }));
        content.addView(button("All apps", this::allApps));
        content.addView(button("Android settings", () -> startActivity(new Intent(Settings.ACTION_SETTINGS))));

        section(content, "Mac companion (updates and reports)");
        EditText url = field("https://your-mac.ts.net:8444"); url.setSingleLine(true); url.setInputType(17); url.setText(prefs.getString("url", "")); content.addView(url);
        EditText token = field("Pairing token (leave blank to keep)"); token.setSingleLine(true); token.setInputType(129); content.addView(token);
        content.addView(button("Save connection", () -> {
            try { String secret = token.getText().toString().trim(); if (secret.isEmpty()) secret = Secrets.read(this);
                Api checked = new Api(url.getText().toString(), secret); Secrets.save(this, secret); prefs.edit().putString("url", checked.base).apply(); token.setText(""); toast("Connection saved.");
            } catch (Exception e) { toast(e.getMessage()); }
        }));
        content.addView(button("Test connection", () -> task(() -> { api().request("/v1/health", null); return "Connected to your Mac."; })));
        content.addView(button("Check for update", this::checkUpdate));
        content.addView(button("Report a problem", this::openReport));
        int waiting = Diagnostics.pendingReports();
        content.addView(text("Or shake the phone anywhere in Still. Crashes, errors, and connection failures go to your Mac; prompts and answers don’t." + (waiting > 0 ? "\n" + waiting + " report" + (waiting == 1 ? "" : "s") + " waiting to send." : ""), 15, MUTED));
        section(content, "About");
        content.addView(button("What’s new", () -> showWhatsNew(false)));
        content.addView(text("Still " + BuildConfig.VERSION_NAME + ". Long-press the home screen to open Settings.", 15, MUTED));
    }

    private void allApps() {
        screen("apps"); heading("Apps", this::settings); EditText search = field("Find an app"); search.setSingleLine(true); root.addView(search);
        ScrollView scroll = new ScrollView(this); LinearLayout list = new LinearLayout(this); list.setOrientation(LinearLayout.VERTICAL); scroll.addView(list); root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        List<Actions.App> entries = Actions.installed(this);
        java.util.function.Consumer<String> render = filter -> {
            list.removeAllViews();
            for (Actions.App app : entries) if (app.label().toLowerCase(Locale.ROOT).contains(filter.toLowerCase(Locale.ROOT))) {
                TextView row = text(app.label(), 24, FOREGROUND); row.setMinHeight(dp(54)); row.setOnClickListener(v -> launch(app));
                row.setOnLongClickListener(v -> { startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + app.packageName()))); return true; });
                list.addView(row);
            }
            if (list.getChildCount() == 0) list.addView(text("No matching apps.", 18, MUTED));
        };
        render.accept(""); search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {} public void onTextChanged(CharSequence s, int a, int b, int c) { render.accept(s.toString()); } public void afterTextChanged(Editable e) {}
        });
    }

    // ---- Companion, updates, reports ----

    private Api api() throws Exception { return new Api(prefs.getString("url", ""), Secrets.read(this)); }
    private void checkUpdate() {
        task(() -> {
            Api client = api(); JSONObject release = client.request("/v1/update", null);
            if (release.getLong("versionCode") <= BuildConfig.VERSION_CODE) return "You’re up to date.";
            if (!getPackageName().equals(release.getString("applicationId"))) return "This update is for the release app. Install the release APK first.";
            ui(() -> new AlertDialog.Builder(this).setTitle("Update to " + release.optString("versionName"))
                .setMessage("Download from your Mac and install?").setNegativeButton("Later", null).setPositiveButton("Download", (d,w) -> {
                    if (!getPackageManager().canRequestPackageInstalls()) {
                        toast("Allow updates from Still, then check again."); startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:"+getPackageName()))); return;
                    }
                    task(() -> { Updater.install(this, client, release); return "Installing update…"; });
                }).show()); return "Update available.";
        });
    }
    private interface Work { String run() throws Exception; }
    private void task(Work task) { worker.execute(() -> { try { String message = task.run(); ui(() -> toast(message)); } catch (Exception e) { Diagnostics.error("task", e); ui(() -> toast(e.getMessage())); } }); }
    private void ui(Runnable action) { handler.post(() -> { if (!destroyed) action.run(); }); }
    private void toast(String value) { Toast.makeText(this, value == null ? "Something went wrong." : value, Toast.LENGTH_LONG).show(); }

    /** Capture the screen first, so the report shows what was there rather than the report form. */
    private void openReport() {
        if (reporting || destroyed || isFinishing()) return; reporting = true; Diagnostics.action("report_opened", page);
        View view = getWindow().getDecorView(); Bitmap shot = null;
        try { if (view.getWidth() > 0 && view.getHeight() > 0) shot = Bitmap.createBitmap(view.getWidth(), view.getHeight(), Bitmap.Config.ARGB_8888); }
        catch (OutOfMemoryError e) { Diagnostics.error("report_screenshot", e); }
        if (shot == null) { showReport(null); return; }
        Bitmap target = shot;
        try { PixelCopy.request(getWindow(), target, result -> showReport(result == PixelCopy.SUCCESS ? target : null), handler); }
        catch (Exception e) { Diagnostics.error("report_screenshot", e); showReport(null); }
    }
    private void showReport(Bitmap shot) {
        if (destroyed || isFinishing()) { reporting = false; return; }
        ReportDialog dialog = new ReportDialog(this, shot, page, this::toast, this::offerDownload); report = dialog;
        dialog.setOnDismissListener(d -> { reporting = false; if (report == dialog) report = null; }); dialog.show();
        if (debugReportWav != null) { dialog.debugTranscribe(debugReportWav); debugReportWav = null; }
    }

    // ---- What's new ----

    /** Opens the card: by itself once per new entry (on the home screen, after an update), or from Settings with every entry. */
    private void showWhatsNew(boolean onlyIfNew) {
        if (whatsNew != null && whatsNew.isShowing() || reporting || destroyed) return;
        List<WhatsNew.Entry> entries = WhatsNew.load(this); Set<String> fresh = WhatsNew.unseen(this, prefs, entries);
        if (entries.isEmpty() || onlyIfNew && fresh.isEmpty()) { if (!onlyIfNew) toast("Nothing new yet."); return; }
        whatsNew = new WhatsNew.Card(this, entries, fresh);
        whatsNew.setOnDismissListener(d -> { WhatsNew.markSeen(prefs, entries); Diagnostics.action("whats_new_closed", ""); });
        whatsNew.show();
        WhatsNew.Card card = whatsNew;
        worker.execute(() -> {
            Api client; try { client = api(); } catch (Exception e) { return; } // Not paired: only reports this phone remembers sending are quoted.
            WhatsNew.fetchReports(this, client, entries); ui(() -> { if (card.isShowing()) card.refresh(); });
        });
    }

    // ---- Lifecycle ----

    /** still:// links (after ChatGPT sign-in) and, in debug builds only, test hooks. Returns true if it showed a page. */
    private boolean handle(Intent intent) {
        if (intent == null) return false;
        if (intent.getData() != null && "still".equals(intent.getData().getScheme())) { settings(); return true; }
        if (BuildConfig.DEBUG) {
            String endpoint = intent.getStringExtra("debugResponses"); if (endpoint != null) ChatGpt.debugEndpoint = endpoint;
            String entries = intent.getStringExtra("debugWhatsNew"); if (entries != null) WhatsNew.debugFile = entries;
            String prompt = intent.getStringExtra("debugPrompt");
            if (prompt != null) { cancelAssistant(); assistant(); input.setText(prompt); input.post(this::submit); return true; }
            String reportWav = intent.getStringExtra("debugReportTranscribe");
            if (reportWav != null && report != null) { report.debugTranscribe(reportWav); return true; } // Appends to the open report's note.
            if (reportWav != null) { debugReportWav = reportWav; home(); handler.postDelayed(this::openReport, 500); return true; }
            String wav = intent.getStringExtra("debugTranscribe");
            if (wav != null) {
                assistant(); transcribing = true; status.setText("Transcribing…");
                worker.execute(() -> { String text; try { text = Dictation.transcribe(this, Dictation.readWav(new File(getFilesDir(), wav))); } catch (Exception e) { Diagnostics.error("dictation", e); text = null; }
                    String result = text; ui(() -> { transcribing = false; insertDictation(result); }); });
                return true;
            }
        }
        return false;
    }
    @Override public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        boolean granted = results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED;
        if (code == ASK_LOCATION && granted && page.equals("home")) home();
        if (code == ASK_LOCATION && page.equals("settings")) settings();
        if (code == ReportDialog.ASK_MIC && report != null) report.micPermission(granted);
        if (code == ASK_MIC) { if (granted && page.equals("assistant")) toggleDictation(); else if (!granted && status != null) status.setText("Dictation needs microphone access."); }
    }
    @Override protected void onResume() {
        super.onResume(); shake.start(); refreshApps(); Diagnostics.flushSoon(); cameBack();
        ChatGpt.finishSignIn(this, error -> ui(() -> { toast(error == null ? "Signed in to ChatGPT." : error); if (page.equals("settings")) settings(); }));
        JSONObject ready = Updater.stagedRelease(this);
        if (ready != null && Updater.needsConfirmation(this)) {
            Updater.needsConfirmation(this, false);
            new AlertDialog.Builder(this).setTitle("Still " + ready.optString("versionName") + " is ready")
                .setMessage("Android needs you to approve this update. If Play Protect warns about it, choose \u201cInstall anyway\u201d.")
                .setNegativeButton("Later", null).setPositiveButton("Install", (d, w) -> Updater.applyStaged(this, false)).show();
        } else {
            worker.execute(() -> { try { Updater.check(this, api()); } catch (Exception ignored) {} }); // Not paired: nothing to check.
            // After an update (often installed in the background), the next visit home shows what changed.
            handler.post(() -> { if (page.equals("home")) showWhatsNew(true); });
        }
    }
    @Override protected void onPause() { shake.stop(); super.onPause(); }
    @Override protected void onStop() {
        super.onStop(); stoppedAt = SystemClock.elapsedRealtime();
        if (recorder != null) { Dictation.Recorder r = recorder; recorder = null; worker.execute(r::stop); updateTalk(); }
        worker.execute(Dictation::release); // ~700 MB; reloads in a second or two while you speak.
        Updater.applyStaged(this, true); // Installing restarts Still, so automatic updates wait until it's out of view.
    }
    @Override protected void onNewIntent(Intent intent) { super.onNewIntent(intent); setIntent(intent); if (!handle(intent)) home(); }
    @Override protected void onDestroy() { destroyed = true; if (whatsNew != null) whatsNew.dismiss(); cancelAssistant(); handler.removeCallbacksAndMessages(null); worker.shutdownNow(); super.onDestroy(); }
}
