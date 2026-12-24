package dev.still.launcher;

import android.Manifest;
import android.app.*;
import android.app.role.RoleManager;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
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
    private Ink ink; // Palette, type and controls; see Ink and DESIGN.md.
    private static final int ASK_LOCATION = 1, ASK_MIC = 2;
    static volatile String currentPage = "home";
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private SharedPreferences prefs; private LinearLayout root; private ScrollView scroller; private String page = "home";
    private boolean destroyed = false, reporting = false; private Shake shake; private WhatsNew.Card whatsNew; private ReportDialog report; private String debugReportWav;
    // Assistant state
    private List<Actions.App> apps = List.of(); private Assistant.Running running; private Experiment.Answers answering; private EditText input; private TextView status;
    private TextView downloadLine; private ImageButton talk; private Dictation.Recorder recorder; private boolean transcribing; private Runnable tidying; private String draft = "";
    /** Coming back this soon after the assistant opened something suggests it got it wrong, so the request is offered again. Later, Still starts clean. */
    static final long RETURN_WINDOW_MS = 30_000;
    private String actedPrompt, actedDescription, actedLabel; private long actedAt, stoppedAt; // The last action, until Still is back in view.
    private String retryPrompt, retryDescription; private View retryRow; // "Not what you wanted?" on the assistant page.
    private final List<String> dictated = new ArrayList<>(); private View offerRow; // Dictated spans exactly as they landed in the composer, for learned corrections (Corrections), and its offer.
    private RequestLog.Entry asking; private final StringBuilder spoken = new StringBuilder(); // The request in flight, and raw transcripts dictated into the composer (see RequestLog).
    // Motion (see Motion and DESIGN.md): the home water line, the listening rings, and the breaths while thinking or transcribing.
    private Ink.WaterLine water; private Motion.Listening rings; private android.animation.ValueAnimator thinking, transcribingBreath; private boolean shown;
    private Habits.Listener habitWatch; // Keeps the page on screen in step with today's habits (see Habits).
    private ShortcutSheet shortcuts; // Swipe up on home (see ShortcutSheet).
    private BlockScreen blockScreen; // The block screen up over Still, if any: Home and leaving put it away (it would otherwise open its app by itself later).
    // Talking on home (see listenOnHome): the greeting becomes the words, the water the voice, the pebble a T for typing.
    private TextView hello, homeHint; private ImageButton homeTalk; private Listen listen; private boolean listenSending, fading;
    /** The stop button (composer) or the T (home) was held: once the words land, the take opens as a voice sample ({@link SampleActivity}). */
    private boolean composerSample, homeSample;
    private String heardText = ""; private CharSequence helloText; private int helloColor; private boolean helloBreathing;
    private Runnable homeTidy, untraceHome = () -> {}; private android.animation.ValueAnimator helloBreath, hintBreath, inking; private android.media.AudioManager.OnModeChangedListener callWatch;
    private long listenStartedAt; // Since when home has been listening (whether speech was heard is Listen.heard: Silero, even before the model has loaded).
    private String lateSoFar; private View heardRow; // T before the last phrase was transcribed: the words carried over, and the quiet offer of the rest once you've typed.
    /** T this soon after starting, or before any speech, means "I want to type": the audio is dropped unheard. */
    static final long TYPE_GRACE_MS = 1000;
    static final String DEBUG_COMPOSER_WAV = "composer-dictation.wav"; // Debug builds: the composer's microphone, as home's below.
    static final String DEBUG_LISTEN_WAV = "home-listen.wav"; // Debug builds: played in as the microphone when present (see homeTalkPressed).

    @Override public void onCreate(Bundle state) {
        super.onCreate(state); ink = new Ink(this); prefs = getSharedPreferences("still", 0); Diagnostics.init(this);
        shake = new Shake(getSystemService(SensorManager.class), this::openReport);
        shortcuts = new ShortcutSheet(this, ink, new ShortcutSheet.Host() {
            public boolean ready() { return page.equals("home") && listen == null && !listenSending && running == null && !destroyed; }
            public List<Actions.App> apps() { if (apps.isEmpty()) apps = Actions.installed(MainActivity.this); return apps; }
            public void launch(Actions.App app) { MainActivity.this.launch(app); }
            public void edit() { shortcutsPage(); }
        }, worker);
        getOnBackInvokedDispatcher().registerOnBackInvokedCallback(0, () -> { if (page.equals("apps")) settings(); else if (page.equals("habit")) habits(); else if (page.equals("blocks")) habits(); else if (page.equals("block")) blocks(); else if (page.equals("shortcuts") || page.equals("vocabulary") || page.equals("experiments")) settings(); else if (page.startsWith("exp_") && experimentBack != null) experimentBack.run(); else if (!page.equals("home")) home(); else cancelListening(); });
        if (state != null && "settings".equals(state.getString("page"))) { // Recreated by a theme change (Appearance): stay in Settings, where you were.
            settings(); int y = state.getInt("scroll"); ScrollView s = scroller; s.post(() -> s.scrollTo(0, y));
        } else if (!handle(getIntent())) home();
    }
    /** The swipe up for shortcuts is watched before home's own views see the touch (see ShortcutSheet). */
    @Override public boolean dispatchTouchEvent(MotionEvent e) { return (shortcuts != null && shortcuts.dispatch(e)) || super.dispatchTouchEvent(e); }
    @Override protected void onSaveInstanceState(Bundle out) { super.onSaveInstanceState(out); out.putString("page", page); if (scroller != null) out.putInt("scroll", scroller.getScrollY()); }

    // ---- Building blocks ----

    private int dp(int n) { return ink.dp(n); }
    private TextView text(String value, int size, int color) { return ink.text(value, size, color, ink.sans); }
    private Button button(String title, Runnable action) { return ink.link(title, action); }
    private EditText field(String hint) { return ink.field(hint, true); }
    private View space() { View v = new View(this); v.setLayoutParams(new LinearLayout.LayoutParams(-1, 0, 1)); return v; }
    /** How deep a page sits, for the direction it arrives from: home, then the assistant or settings, then an answer or all apps. */
    private static int depth(String page) { if (page.startsWith("exp_")) return page.endsWith("_settings") ? 3 : 2; return switch (page) { case "home" -> 0; case "assistant", "settings", "habits" -> 1; default -> 2; }; }
    private void screen(String name) {
        if (input != null) draft = input.getText().toString();
        stopHomeListening(); // A new page (or home rebuilt): whatever was being heard on home is dropped.
        if (samplesPage != null) { samplesPage.leave(); samplesPage = null; } // A voice sample not sent is dropped with its page.
        String from = page; boolean animate = shown && !from.equals(name); shown = true;
        if (habitWatch != null) { Habits.get(this).removeListener(habitWatch); habitWatch = null; }
        if (rings != null) { rings.clear(); rings = null; } Motion.stop(thinking); Motion.stop(transcribingBreath); thinking = null; transcribingBreath = null; water = null;
        if (lateSoFar != null) { lateSoFar = null; transcribing = false; } heardRow = null;
        input = null; status = null; talk = null; downloadLine = null; scroller = null; retryRow = null; retryPrompt = null; retryDescription = null; page = name; currentPage = name; Diagnostics.screen(name);
        root = new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL); root.setBackgroundColor(ink.paper);
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            var bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.ime());
            // A page that scrolls runs its list to the screen's foot (under the gesture bar) instead of cutting it off above it.
            int foot = dp(20) + bars.bottom; if (scroller != null) { scroller.setPadding(0, 0, 0, foot); scroller.setClipToPadding(false); foot = 0; }
            view.setPadding(dp(28) + bars.left, dp(16) + bars.top, dp(28) + bars.right, foot); return insets;
        });
        getWindow().setStatusBarColor(ink.paper); getWindow().setNavigationBarColor(ink.paper);
        setContentView(root); root.requestApplyInsets();
        if (animate) Motion.enter(root, depth(name) >= depth(from), dp(14)); // Shared axis: deeper pages rise in, going back settles down.
    }
    private void heading(String title, Runnable back) {
        LinearLayout row = new LinearLayout(this); row.setGravity(Gravity.CENTER_VERTICAL); row.setPadding(0, dp(8), 0, dp(8));
        TextView t = ink.text(title, 32, ink.ink, ink.casual); t.setAccessibilityHeading(true);
        row.addView(t, new LinearLayout.LayoutParams(0, -2, 1)); row.addView(button("Back", back)); root.addView(row);
    }
    /** A settings group: its title in the casual voice, then a tonal panel holding the rows. */
    private LinearLayout section(LinearLayout parent, String title) {
        TextView t = ink.text(title, 20, ink.ink, ink.casual); t.setPadding(0, dp(26), 0, dp(8)); t.setAccessibilityHeading(true); parent.addView(t);
        LinearLayout panel = new LinearLayout(this); panel.setOrientation(LinearLayout.VERTICAL); panel.setPadding(dp(18), dp(12), dp(18), dp(12));
        panel.setBackground(ink.shape(ink.wash, 24, false)); parent.addView(panel); return panel;
    }
    /** A panel's main action: a filled pill on its own line, under the fields it saves. */
    private View primary(Button pill) {
        LinearLayout row = new LinearLayout(this); row.setPadding(0, dp(6), 0, dp(10)); row.setClipChildren(false); row.setClipToPadding(false);
        row.addView(pill, new LinearLayout.LayoutParams(-2, dp(52))); return row;
    }
    /** Space between a field and what follows it, inside a panel. */
    private void gap(LinearLayout parent, int height) { parent.addView(new View(this), new LinearLayout.LayoutParams(-1, dp(height))); }

    // ---- Home ----

    /** The ChatGPT first name is decrypted from the Keystore, so home uses a copy cached by {@link #refreshName()}. */
    private String name() { String n = prefs.getString("name", "").trim(); return n.isEmpty() ? prefs.getString("chatgptFirstName", "") : n; }
    private void refreshName() {
        worker.execute(() -> { String first = ChatGpt.firstName(this);
            if (!first.equals(prefs.getString("chatgptFirstName", ""))) { prefs.edit().putString("chatgptFirstName", first).apply(); ui(() -> { if (page.equals("home") && listen == null && !listenSending && running == null) home(); }); } });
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
        String from = page; boolean again = shown && from.equals("home");
        cancelAssistant(); screen("home"); refreshName();
        root.setOnLongClickListener(v -> { settings(); return true; });
        root.setClipChildren(false); root.setClipToPadding(false); // The pebble's shadow may fall past its row; home has nothing that scrolls.
        root.setContentDescription("Home. Swipe up for shortcuts, long-press for settings."); shortcuts.attach(root);
        TextClock clock = new TextClock(this); clock.setFormat12Hour("h:mm"); clock.setFormat24Hour("HH:mm"); clock.setTextSize(84); clock.setTextColor(ink.ink);
        clock.setTypeface(ink.mono); clock.setFontFeatureSettings("'tnum'"); clock.setLetterSpacing(-0.03f); clock.setIncludeFontPadding(false);
        homeTap(clock, "Open Clock", () -> openFromHome("clock", HomeTaps.clock(getPackageManager())));
        LinearLayout.LayoutParams clockSpot = new LinearLayout.LayoutParams(-2, -2); clockSpot.setMargins(-dp(12), dp(30), -dp(12), dp(4)); root.addView(clock, clockSpot); // Same place as before: 36dp above, 10dp below.
        TextView date = ink.text(new SimpleDateFormat("EEEE, d MMMM", Locale.getDefault()).format(new Date()), 16, ink.soft, ink.mono); root.addView(date);
        TextView weather = ink.text("", 16, ink.soft, ink.mono); weather.setCompoundDrawablePadding(dp(10));
        homeTap(weather, "Open Weather", () -> openFromHome("weather", HomeTaps.weather(getPackageManager(), prefs))); weather.setPadding(dp(12), dp(13), dp(12), dp(13));
        showWeather(weather, Weather.cached(this)); LinearLayout.LayoutParams weatherSpot = new LinearLayout.LayoutParams(-1, -2); weatherSpot.setMargins(-dp(12), -dp(7), -dp(12), -dp(7)); root.addView(weather, weatherSpot); // A 48dp target (7dp more above and below) over the line's old space, so nothing moves at any font size.
        weather.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> fitWeather(weather));
        TextView habitLine = HabitsPage.homeLine(this, ink, Habits.get(this), this::habits);
        if (habitLine != null) { root.addView(habitLine); watchHabits(() -> HabitsPage.renderHome(habitLine, ink, Habits.get(this))); }
        Experiment.HomeLine homeLine = Experiments.hook(this, Experiment.HomeLine.class); // Experiments hook: a line of its own under the habits.
        if (homeLine != null) { View line = homeLine.homeLine(this, ink, pagesHost((Experiment) homeLine)); if (line != null) root.addView(line); }
        if (Weather.permitted(this)) Weather.refresh(this, line -> ui(() -> showWeather(weather, line)));
        else if (!prefs.getBoolean("askedLocation", false)) { prefs.edit().putBoolean("askedLocation", true).apply(); requestPermissions(new String[]{Manifest.permission.ACCESS_COARSE_LOCATION}, ASK_LOCATION); }
        root.addView(space());
        water = new Ink.WaterLine(this, ink); root.addView(water, new LinearLayout.LayoutParams(-1, dp(40)));
        // The day's line is drawn by hand on the first look of the day; after that the water only stirs, and coming
        // back from the assistant drops a ripple from the pebble.
        String today = new SimpleDateFormat("yyyy-DDD", Locale.ROOT).format(new Date()); boolean firstToday = !today.equals(prefs.getString("waterDay", ""));
        if (firstToday) { prefs.edit().putString("waterDay", today).apply(); water.draw(); }
        else if (!again) { water.stir(); if (from.equals("assistant") || from.equals("answer")) water.ripple(0.93f, 1f); }
        LinearLayout bottom = new LinearLayout(this); bottom.setGravity(Gravity.CENTER_VERTICAL); bottom.setPadding(0, dp(14), 0, dp(4)); bottom.setClipChildren(false); bottom.setClipToPadding(false);
        LinearLayout words = new LinearLayout(this); words.setOrientation(LinearLayout.VERTICAL); words.setPadding(0, 0, dp(12), 0);
        hello = ink.text(greeting(), 28, ink.ink, ink.casual); hello.setLineSpacing(0, 1.0f); words.addView(hello);
        if (firstToday && Motion.on()) { hello.setAlpha(0); hello.setTranslationY(dp(6)); hello.animate().alpha(1).translationY(0).setStartDelay(900).setDuration(700).setInterpolator(Motion.SETTLE).start(); } // Good morning arrives as the pen lifts.
        homeHint = ink.text("", 14, ink.soft, ink.mono); homeHint.setPadding(0, 0, 0, dp(2)); homeHint.setVisibility(View.GONE); words.addView(homeHint);
        bottom.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
        homeTalk = ink.pebble(R.drawable.ic_wave, "Talk to the assistant", true, this::homeTalkPressed); homeTalk.setPadding(dp(17), dp(17), dp(17), dp(17));
        homeTalk.setOnLongClickListener(v -> { // Hold to type straight away; while listening, hold the T to stop and make what you said a voice sample.
            if (listen != null) { homeSample = true; typeInstead(); } else if (!listenSending) assistant(); return true; });
        homeTalk.setAccessibilityDelegate(new View.AccessibilityDelegate() { @Override public void onInitializeAccessibilityNodeInfo(View v, android.view.accessibility.AccessibilityNodeInfo info) {
            super.onInitializeAccessibilityNodeInfo(v, info); if (listen == null) info.addAction(new android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_LONG_CLICK, "Type instead")); } });
        LinearLayout.LayoutParams talkSpot = new LinearLayout.LayoutParams(dp(64), dp(64)); talkSpot.gravity = Gravity.BOTTOM; // Beside the greeting; at the foot of a long paragraph of words.
        bottom.addView(homeTalk, talkSpot);
        root.addView(bottom);
    }
    /**
     * Home's clock and weather open their apps: a paper ripple reaching 12dp past the gutter (as Catch-up's rows), a
     * comfortable target, and holding still opens Settings like the rest of home.
     */
    private void homeTap(TextView view, String label, Runnable open) {
        view.setPadding(dp(12), dp(6), dp(12), dp(6)); view.setBackground(ink.pressable(ink.shape(ink.paper, 16, false)));
        view.setOnClickListener(v -> open.run()); view.setOnLongClickListener(v -> { settings(); return true; });
        view.setAccessibilityDelegate(new View.AccessibilityDelegate() { @Override public void onInitializeAccessibilityNodeInfo(View v, android.view.accessibility.AccessibilityNodeInfo info) {
            super.onInitializeAccessibilityNodeInfo(v, info); if (v.isClickable()) info.addAction(new android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK, label)); } });
    }
    /** Opens what a home tap chose through the block gate, as the app list does; nothing to open is a quiet no-op. */
    private void openFromHome(String what, Intent intent) {
        if (intent == null) { Diagnostics.action("home_tap", what + ": nothing to open"); return; }
        ComponentName target = intent.resolveActivity(getPackageManager()); String pkg = target == null ? null : target.getPackageName();
        blocked(Blocks.gate(this, pkg, () -> {
            Diagnostics.action("launch_app", pkg + " (home " + what + ")"); if (pkg != null) AppMatch.opened(this, pkg);
            try { startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)); }
            catch (Exception e) { Diagnostics.error("launch_app", e); toast("That app is no longer available."); }
        }));
    }
    /** The weather line, its doodle and what a screen reader hears; {@link #fitWeather} keeps it to one line if it can. */
    private void showWeather(TextView weather, String line) {
        boolean shown = !line.isEmpty(); weather.setClickable(shown); weather.setLongClickable(shown); weather.setBackground(shown ? ink.pressable(ink.shape(ink.paper, 16, false)) : null); // Empty: home as before.
        weather.setTag(line); weather.setText(line); weather.setContentDescription(Weather.spoken(line)); weatherIcon(weather, line); fitWeather(weather);
    }

    /** Tightens the spacing, or as a last resort puts the day's range on its own line, when a large font size needs it. */
    private void fitWeather(TextView weather) {
        if (!(weather.getTag() instanceof String line) || weather.getWidth() == 0) return;
        float room = weather.getWidth() - weather.getTotalPaddingLeft() - weather.getTotalPaddingRight();
        String fitted = Weather.fit(line, room, text -> weather.getPaint().measureText(text));
        if (!fitted.contentEquals(weather.getText())) weather.post(() -> weather.setText(fitted));
    }

    /** A small ink doodle of the weather beside the weather line. */
    private void weatherIcon(TextView weather, String line) {
        int icon = Ink.weatherIcon(line);
        android.graphics.drawable.Drawable d = icon == 0 ? null : getDrawable(icon).mutate();
        if (d != null) { d.setTint(ink.accent); d.setBounds(0, 0, dp(22), dp(22)); }
        weather.setCompoundDrawablesRelative(d, null, null, null);
    }

    // ---- Talking on home ----
    // A tap on the pebble listens right on home: the water becomes the voice, the greeting becomes the words, and the
    // pebble becomes a T (type instead). Tap the words or the water to send; Back or a tap anywhere else lets it go.
    // Where listening can't work (no speech model yet, a call), the pebble opens the composer as before.

    private void homeTalkPressed() {
        if (listen != null) { typeInstead(); return; }
        if (listenSending || running != null || hello == null) return;
        File fake = BuildConfig.DEBUG && new File(getFilesDir(), DEBUG_LISTEN_WAV).exists() ? new File(getFilesDir(), DEBUG_LISTEN_WAV) : null;
        if (!Dictation.ready(this) || BlockWatch.inCall(this)) { assistant(); return; } // The composer offers the download; in a call, you type.
        if (DictateService.listening) { notice("Your dictation pebble is listening."); return; }
        if (fake == null && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) { requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, ASK_MIC); return; }
        Ink.WaterLine w = water; Motion.Listening r = new Motion.Listening(homeTalk, ink.accent, dp(26), dp(26), ink.dp(2f));
        Dictation.Recorder.Level level = v -> { r.level(v); if (w != null) w.voice(v); };
        Dictation.Recorder recorder;
        try { recorder = fake != null ? new Dictation.Recorder(Dictation.readWav(fake), level) : new Dictation.Recorder(level); }
        catch (Exception e) { Diagnostics.error("home_listen_start", e); notice("The microphone isn’t available."); return; }
        Diagnostics.action("home_listen", fake != null ? "debug audio" : ""); homeSample = false; LastTake.drop(this); rings = r; heardText = ""; listenStartedAt = SystemClock.elapsedRealtime();
        listen = new Listen(this, recorder, new Listen.Ui() {
            public void ready() { if (heardText.isEmpty()) showHello("Listening…", ink.soft, false); }
            public void words(String text) { heard(text); }
            public void full() { sendHeard(); } // Two minutes: as if you'd tapped the words.
        });
        r.start(); if (water != null) water.listen(true);
        TextView helloView = hello, hintView = homeHint; untraceHome.run(); // check-motion: the words' and the hint's alpha (x1000) while listening, sending and swapping.
        untraceHome = Motion.trace(root, new String[]{"hello_alpha", "hint_alpha"}, new java.util.function.IntSupplier[]{
            () -> Math.round(helloView.getAlpha() * 1000), () -> hintView == null ? 0 : Math.round(hintView.getAlpha() * 1000)});
        swapIcon(R.drawable.ic_type, false, "Type instead");
        hello.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE); // "Getting ready", "Listening"; the words themselves aren't read out (the microphone would hear them).
        showHello(Dictation.loaded() ? "Listening…" : "Getting ready…", ink.soft, !Dictation.loaded());
        targets(true); watchCalls();
    }

    /** While listening: the words and the water send, the rest of the page lets go. Long-press still opens Settings (and lets go). */
    private void targets(boolean on) {
        View.OnClickListener send = v -> { v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY); sendHeard(); };
        for (View v : new View[]{hello, homeHint, water}) if (v != null) { v.setOnClickListener(on ? send : null); v.setClickable(on); }
        if (hello != null) hello.setAccessibilityDelegate(on ? new View.AccessibilityDelegate() { @Override public void onInitializeAccessibilityNodeInfo(View v, android.view.accessibility.AccessibilityNodeInfo info) {
            super.onInitializeAccessibilityNodeInfo(v, info); info.addAction(new android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK, "Send")); } } : null);
        root.setOnClickListener(on || listenSending ? v -> cancelListening() : null); root.setClickable(on || listenSending);
    }

    /** The words heard so far, in place of the greeting: the newest ones ink in. Only the last few lines show. */
    private void heard(String text) {
        if (hello == null || listen == null || text.isEmpty()) return;
        String old = heardText; heardText = text;
        if (old.isEmpty()) { // First words: the placeholder fades out and the words fade in; the hint arrives under them.
            hello.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_NONE); showHello(tail(text), ink.ink, false); hint("Tap the words to send", false); return;
        }
        int same = 0; while (same < old.length() && same < text.length() && old.charAt(same) == text.charAt(same)) same++;
        String shown = tail(text); int from = Math.max(0, same - (text.length() - shown.length()));
        if (!fading) size(shown);
        if (fading || !Motion.on() || from >= shown.length()) { helloText = shown; if (!fading) hello.setText(shown); return; }
        if (inking != null) inking.cancel();
        android.animation.ValueAnimator a = android.animation.ValueAnimator.ofFloat(0.25f, 1f); a.setDuration(420); a.setInterpolator(Motion.SETTLE); inking = a;
        a.addUpdateListener(v -> { if (hello == null) return; SpannableString styled = new SpannableString(shown);
            styled.setSpan(new android.text.style.ForegroundColorSpan(Ink.alpha(ink.ink, (float) v.getAnimatedValue())), from, shown.length(), 0); hello.setText(styled); });
        helloText = shown; a.start();
    }
    /** The greeting's 28sp for a phrase; a paragraph steps down to 22sp so home keeps its paper. */
    private void size(CharSequence text) { if (hello != null) hello.setTextSize(text.length() > 64 ? 22 : 28); }
    /** At most ~140 characters, cut at a word: the latest words matter most. */
    private static String tail(String text) {
        if (text.length() <= 140) return text; int cut = text.indexOf(' ', text.length() - 140); return "…" + text.substring(cut < 0 ? text.length() - 140 : cut + 1);
    }

    /** The greeting slot changes softly: a quick fade out, the new words, a settle in. A later call while fading just changes what lands. */
    private void showHello(CharSequence text, int color, boolean breathing) {
        if (hello == null) return; helloText = text; helloColor = color; helloBreathing = breathing;
        if (inking != null) { inking.cancel(); inking = null; } Motion.stop(helloBreath); helloBreath = null;
        if (!Motion.on()) { landHello(); return; }
        if (fading) return; fading = true; TextView view = hello;
        view.animate().alpha(0).setStartDelay(0).setDuration(140).setInterpolator(new android.view.animation.AccelerateInterpolator(1.5f)).withEndAction(() -> {
            fading = false; if (hello != view) return; landHello(); view.setAlpha(0);
            view.animate().alpha(1).setDuration(280).setInterpolator(Motion.SETTLE).withEndAction(() -> { if (hello == view && helloBreathing && !fading) helloBreath = Motion.breathe(view, 0.45f, 1f); }).start();
        }).start();
    }
    private void landHello() { size(helloText); hello.setText(helloText); hello.setTextColor(helloColor); hello.setAlpha(1); hello.setTranslationY(0); if (!Motion.on() && helloBreathing) helloBreath = Motion.breathe(hello, 0.45f, 1f); }
    /** The small line under the words: how to send, then what's happening. Null hides it. */
    private void hint(String text, boolean breathing) {
        if (homeHint == null) return;
        if (text != null && breathing && hintBreath != null && homeHint.getVisibility() == View.VISIBLE) { homeHint.setText(text); return; } // "Transcribing…" becomes "Tidying up…" in the same breath: one wait.
        Motion.stop(hintBreath); hintBreath = null; Motion.stop(thinking); thinking = null; homeHint.setAlpha(1);
        if (text == null) { homeHint.setVisibility(View.GONE); homeHint.setText(""); return; }
        boolean arriving = homeHint.getVisibility() != View.VISIBLE; homeHint.setText(text); homeHint.setVisibility(View.VISIBLE);
        if (breathing) hintBreath = Motion.breathe(homeHint, 0.5f, 1f);
        else if (arriving && Motion.on()) { homeHint.setAlpha(0); homeHint.animate().alpha(1).setStartDelay(160).setDuration(320).setInterpolator(Motion.SETTLE).start(); }
    }
    /** A short note in the greeting slot (no microphone, nothing heard), then the greeting again. */
    private void notice(String text) {
        showHello(text, ink.soft, false); TextView view = hello;
        handler.postDelayed(() -> { if (hello == view && listen == null && !listenSending && running == null && text.contentEquals(helloText)) showHello(greeting(), ink.ink, false); }, 2600);
    }
    /** The pebble's mark changes in place: a quick dip, the new mark, back up. */
    private void swapIcon(int icon, boolean filled, String description) {
        ImageButton b = homeTalk; if (b == null) return; b.setContentDescription(description);
        Runnable swap = () -> { b.setImageResource(icon); ink.paintPebble(b, filled); };
        if (!Motion.on()) { swap.run(); return; }
        b.animate().scaleX(0.86f).scaleY(0.86f).setDuration(110).setInterpolator(Motion.GIVE).withEndAction(() -> { swap.run(); b.animate().scaleX(1).scaleY(1).setDuration(320).setInterpolator(Motion.SPRING).start(); }).start();
    }

    /** The words (or the water) tapped: stop, transcribe the last phrase, tidy up as the composer would, then ask. */
    private void sendHeard() {
        if (listen == null) return; Listen l = listen; listen = null; listenSending = true;
        endListening(); targets(false); hint("Transcribing…", true); Diagnostics.action("home_listen_send", "");
        // One wait ("Transcribing…", then "Tidying up…") and one swap: the preview stays until the final words are known
        // (the tier's transcript, tidied when clean-up is on), then changes once.
        l.finish(heard -> {
            if (!listenSending) return;
            String raw = Vocabulary.apply(this, heard); // The vocabulary pass, right after speech-to-text.
            if (raw == null || raw.isEmpty()) { listenSending = false; targets(false); hint(null, false); heardText = ""; notice(raw == null ? "Couldn’t transcribe that." : "Didn’t catch anything."); return; }
            if (!Cleanup.enabled(this)) { landHeard(raw); sendFromHome(raw, raw); return; }
            hint("Tidying up…", true);
            homeTidy = Dictation.cleanUp(this, raw, "", (text, cleaned) -> {
                homeTidy = null; if (!listenSending) return;
                landHeard(text); sendFromHome(text, raw);
            });
        });
    }
    /** The final words replace the preview in one change (nothing when they're the same). */
    private void landHeard(String text) { if (!text.equals(heardText)) { heardText = text; showHello(tail(text), ink.ink, false); } }
    /** As the composer sends: an exact app name opens it, anything else goes to the assistant, its answer on the answer page. */
    private void sendFromHome(String prompt, String raw) {
        listenSending = false;
        if (openByName(prompt, RequestLog.HOME_LISTEN, raw)) return;
        if (answers() == null && !ChatGpt.signedIn(this)) { draft = prompt; spoken.setLength(0); spoken.append(raw); assistant(false); ask(prompt, null, RequestLog.HOME_LISTEN, raw); return; } // The composer explains signing in, with the words kept. Experiments hook: another assistant needs no sign-in.
        status = homeHint; targets(false); ask(prompt, null, RequestLog.HOME_LISTEN, raw);
    }
    /**
     * T: stop listening and open the composer with the keyboard. Tapped before any speech was heard, or within
     * {@link #TYPE_GRACE_MS}, it means "I want to type": the audio is dropped unheard and the composer opens empty
     * (report b311c0c6: near-silence came back as invented words over what had been typed). Otherwise the words so far
     * come along, and once the last phrase is transcribed it fills the composer only if you haven't touched it; typed
     * text wins, and the rest is only offered (see {@link Listen#late}).
     */
    private void typeInstead() {
        Listen l = listen; listen = null; endListening();
        boolean words = l.heard() && SystemClock.elapsedRealtime() - listenStartedAt >= TYPE_GRACE_MS;
        boolean sample = homeSample; homeSample = false;
        if (!words) { l.cancel(); Diagnostics.action("home_listen_type", "empty"); heardText = ""; draft = ""; spoken.setLength(0); assistant(true); return; }
        Diagnostics.action("home_listen_type", "words");
        String soFar = heardText; draft = soFar; spoken.setLength(0); spoken.append(soFar); assistant(true);
        transcribing = true; lateSoFar = soFar; transcribingBreath = Motion.breathe(talk, 0.4f, 0.75f); EditText field = input; status.setText("Transcribing…");
        l.finish(raw -> {
            if (!page.equals("assistant") || input != field) return;
            if (sample) openSample(LastTake.HOME); // The words land in the composer as with T; then the sample page over it.
            Listen.Late late = Listen.late(soFar, field.getText().toString(), raw);
            String untouched = late.fill() != null ? late.fill() : raw != null && !raw.isBlank() && field.getText().toString().equals(soFar) ? raw.trim() : null;
            if (untouched != null) { fillLate(field, soFar, Vocabulary.apply(this, untouched)); return; } // Untouched: the transcript (tidied) replaces the words, once, even when it's what you saw.
            boolean waiting = lateSoFar != null; lateSoFar = null; transcribing = false; clearStatus("Transcribing…");
            if (waiting) { settleTalk(); if (raw == null && field.getText().toString().equals(soFar)) status.setText("Couldn’t transcribe the rest."); }
            if (late.offer() != null) offerHeard(late.offer());
        });
    }
    /**
     * The composer still holds exactly the words carried over from home: they change once, to the final text. With
     * clean-up on, the wait goes on as "Tidying up…" (typing still ends it at once) and the tidied text lands; typed
     * meanwhile, only the rest is offered.
     */
    private void fillLate(EditText field, String soFar, String fill) {
        java.util.function.BiConsumer<String, Boolean> land = (text, cleaned) -> {
            if (input != field) return;
            boolean waiting = lateSoFar != null; lateSoFar = null; transcribing = false; if (waiting) settleTalk();
            String now = field.getText().toString();
            if (now.equals(soFar)) {
                spoken.setLength(0); spoken.append(fill); // The raw words, for the request log.
                dictated.clear(); dictated.add(text); // The composer holds exactly these words now.
                if (!text.equals(now)) { field.setText(text); field.setSelection(field.length()); fadeIn(field); }
                if (status != null) status.setText(cleaned && !text.equals(fill) ? "Tidied up." : "");
                if (status != null && "Tidied up.".contentEquals(status.getText())) handler.postDelayed(() -> clearStatus("Tidied up."), 2500);
                return;
            }
            clearStatus("Transcribing…"); clearStatus("Tidying up…");
            Listen.Late late = Listen.late(soFar, now, fill); if (late.offer() != null) offerHeard(late.offer());
        };
        if (!Cleanup.enabled(this)) { land.accept(fill, false); return; }
        if (tidying != null) tidying.run();
        if (status != null && "Transcribing…".contentEquals(status.getText())) status.setText("Tidying up…");
        tidying = Dictation.cleanUp(this, fill, "", (text, cleaned) -> { tidying = null; land.accept(text, cleaned); });
    }
    private void clearStatus(String text) { if (status != null && text.contentEquals(status.getText())) status.setText(""); }
    /** The words in a field changed under you: they arrive softly instead of in a flash. */
    private static void fadeIn(View field) { if (!Motion.on()) return; field.setAlpha(0.55f); field.animate().alpha(1f).setDuration(260).start(); }
    /** You typed while the last of a home listen was transcribed: the composer is yours at once (send works), and the late words can only be offered. */
    private void typedOverLate() {
        if (lateSoFar == null || input == null || input.getText().toString().equals(lateSoFar)) return;
        lateSoFar = null; transcribing = false; settleTalk(); clearStatus("Transcribing…");
    }
    private void settleTalk() { Motion.stop(transcribingBreath); transcribingBreath = null; if (talk != null) Motion.settle(talk); updateTalk(); }
    /** The rest of what was heard, as a quiet link under the composer; tapping it adds the words after yours. */
    private void offerHeard(String words) {
        if (input == null || status == null) return; if (heardRow != null) root.removeView(heardRow);
        Diagnostics.action("home_listen_offer", words.length() + " chars");
        String shown = words.length() > 28 ? words.substring(0, words.lastIndexOf(' ', 28) > 10 ? words.lastIndexOf(' ', 28) : 28) + "…" : words;
        LinearLayout row = new LinearLayout(this); row.setGravity(Gravity.CENTER_VERTICAL); row.setPadding(0, dp(2), 0, 0);
        Button add = button("Also heard “" + shown + "”. Add", () -> { if (heardRow != null) { root.removeView(heardRow); heardRow = null; } Diagnostics.action("home_listen_offer_added", ""); insertDictation(words); });
        add.setSingleLine(true); add.setEllipsize(android.text.TextUtils.TruncateAt.END); add.setContentDescription("Add what you said: " + words);
        row.addView(add, new LinearLayout.LayoutParams(-2, -2));
        root.addView(row, root.indexOfChild(status) + 1); heardRow = row;
    }
    /** Back, a tap elsewhere, a call, or leaving: let go of everything heard, and home settles back to the greeting. */
    private void cancelListening() {
        boolean thinkingHere = running != null && page.equals("home");
        if (listen == null && !listenSending && !thinkingHere) return;
        if (listen != null) { listen.cancel(); listen = null; Diagnostics.action("home_listen_cancel", ""); }
        if (homeTidy != null) { homeTidy.run(); homeTidy = null; }
        if (thinkingHere) { running.cancel(); running = null; status = null; }
        listenSending = false; heardText = ""; endListening(); targets(false); hint(null, false); showHello(greeting(), ink.ink, false);
    }
    /** The rings and the water settle, the pebble is the wave again. */
    private void endListening() {
        unwatchCalls(); if (rings != null) { rings.stop(); rings = null; } if (water != null) water.listen(false);
        if (homeTalk != null) { homeTalk.animate().cancel(); homeTalk.setScaleX(1); homeTalk.setScaleY(1); swapIcon(R.drawable.ic_wave, true, "Talk to the assistant"); }
        if (hello != null) hello.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_NONE);
    }
    /** Silently, when the page changes. */
    private void stopHomeListening() {
        untraceHome.run(); untraceHome = () -> {};
        if (listen != null) { listen.cancel(); listen = null; } if (homeTidy != null) { homeTidy.run(); homeTidy = null; }
        unwatchCalls(); listenSending = false; fading = false; heardText = ""; Motion.stop(helloBreath); Motion.stop(hintBreath); if (inking != null) inking.cancel();
        helloBreath = null; hintBreath = null; inking = null; hello = null; homeHint = null; homeTalk = null;
    }
    /** A call (ringing or answered) takes the microphone: listening lets go. */
    private void watchCalls() {
        android.media.AudioManager audio = getSystemService(android.media.AudioManager.class); if (audio == null) return;
        callWatch = mode -> { if (BlockWatch.callMode(mode)) cancelListening(); };
        audio.addOnModeChangedListener(getMainExecutor(), callWatch);
    }
    private void unwatchCalls() {
        if (callWatch == null) return; android.media.AudioManager audio = getSystemService(android.media.AudioManager.class);
        if (audio != null) audio.removeOnModeChangedListener(callWatch); callWatch = null;
    }

    // ---- Habits ----

    private void habits() {
        cancelAssistant(); screen("habits"); heading("Habits", this::home); Habits habits = Habits.get(this);
        watchHabits(HabitsPage.today(this, ink, root, habits, this::habit, () -> habit(null), this::blocks)); habits.refresh();
    }
    /** Add ({@code existing} null) or change a habit. */
    private void habit(Habit existing) {
        screen("habit"); heading(existing == null ? "New habit" : "Edit habit", this::habits);
        watchHabits(HabitsPage.edit(this, ink, root, Habits.get(this), existing, this::habits));
    }
    // Blocks: apps that wait for today's habits (see Blocks, BlocksPage).
    private void blocks() { screen("blocks"); heading("Blocked apps", this::habits); watchHabits(BlocksPage.list(this, ink, root, Blocks.get(this), Habits.get(this), apps, this::block, () -> habit(null))); }
    private void block(Block existing) { screen("block"); heading(existing == null ? "Block apps" : "Edit block", this::blocks); watchHabits(BlocksPage.edit(this, ink, root, Blocks.get(this), Habits.get(this), apps, existing, this::blocks)); }
    private void watchHabits(Habits.Listener listener) { habitWatch = () -> { if (!destroyed) listener.habitsChanged(); }; Habits.get(this).addListener(habitWatch); }

    // ---- Assistant ----

    private void assistant() { assistant(true); }
    private void assistant(boolean keyboard) {
        screen("assistant"); if (apps.isEmpty()) refreshApps(); root.setClipChildren(false); root.setClipToPadding(false); // Listening rings spread past the talk button's row.
        root.addView(space());
        input = new EditText(this); input.setTextColor(ink.ink); input.setHintTextColor(ink.hint); input.setTextSize(28); input.setBackground(null); input.setPadding(0, dp(8), 0, dp(8));
        input.setTypeface(ink.casual); input.setLineSpacing(0, 1.08f); Experiment.Answers other = answers(); input.setHint(other == null ? "Ask, or open something" : "Ask " + other.who() + ", or open something"); // Experiments hook: who answers, quietly. ink.caret(input);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES | InputType.TYPE_TEXT_FLAG_AUTO_CORRECT);
        input.setHorizontallyScrolling(false); input.setMaxLines(6); input.setImeOptions(EditorInfo.IME_ACTION_GO);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(4000)}); input.setText(draft); input.setSelection(input.length());
        input.setOnEditorActionListener((v, action, event) -> { submit(); return true; });
        root.addView(input);
        List<String> recentApps = AppMatch.recent(this); // Read once per composer, not per keystroke.
        LinearLayout suggestions = new LinearLayout(this); suggestions.setOrientation(LinearLayout.VERTICAL); root.addView(suggestions);
        status = text("", 15, ink.soft); root.addView(status);
        offerCorrection(keyboard);
        input.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {} public void onTextChanged(CharSequence s, int a, int b, int c) {}
            public void afterTextChanged(Editable e) {
                if (e.toString().isBlank()) { spoken.setLength(0); dictated.clear(); }
                typedOverLate(); updateTalk(); if (retryRow != null && !e.toString().trim().equals(retryPrompt)) clearRetry();
                suggestions.removeAllViews();
                for (Actions.App app : AppMatch.match(apps, e.toString(), 3, recentApps)) { // Names only; tapping opens it through the block gate like the app list.
                    String typed = e.toString().trim(); Button row = ink.pill(app.label(), false, () -> { RequestLog.start(spoken.length() > 0 ? RequestLog.COMPOSER_DICTATED : RequestLog.COMPOSER_TYPED, typed, spoken.toString(), null).opened(app.packageName()); launch(app); }); // Logged like an exact-name open, so suggestion taps show up in `inspect requests`. row.setMinHeight(dp(48)); row.setMinimumHeight(dp(48)); row.setSingleLine(true); row.setEllipsize(android.text.TextUtils.TruncateAt.END);
                    row.setOnLongClickListener(v -> { appMenu(app, apps, "composer"); return true; }); // Hold: the same app menu as everywhere.
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, dp(48)); lp.topMargin = dp(8); suggestions.addView(row, lp);
                }
            }
        });
        root.addView(space());
        LinearLayout bar = new LinearLayout(this); bar.setGravity(Gravity.CENTER);
        talk = ink.pebble(R.drawable.ic_mic, "Dictate", false, this::talkPressed); talk.setPadding(dp(21), dp(21), dp(21), dp(21)); updateTalk();
        talk.setOnLongClickListener(v -> { if (recorder == null || transcribing) return false; composerSample = true; stopDictation(true); return true; }); // Hold stop: stop, and make what you said a voice sample.
        bar.addView(talk, new LinearLayout.LayoutParams(dp(76), dp(76))); bar.setClipChildren(false); bar.setPadding(0, dp(4), 0, dp(10));
        root.addView(bar);
        if (Dictation.downloading()) showDownload();
        // The speech model (~670 MB) loads only when you tap the microphone, while you speak: loading it here
        // competed with typing for CPU and memory in the first seconds.
        if (keyboard) showKeyboard();
    }
    /** A correction seen twice in what you sent, offered under the composer: Add puts it in the vocabulary. Answered, its room stays (nothing above it moves). */
    private void offerCorrection(boolean keyboard) {
        offerRow = null; Corrections.Pair pair = Corrections.offer(this); if (pair == null) return;
        TextView line = status;
        View row = Corrections.offerView(this, ink, pair, keyboard, added -> {
            if (offerRow != null) offerRow.setVisibility(View.INVISIBLE);
            if (added && status == line) { status.setText("Added to your vocabulary."); handler.postDelayed(() -> clearStatus("Added to your vocabulary."), 2500); }
        });
        root.addView(row, root.indexOfChild(status) + 1); offerRow = row;
    }
    /** The round button dictates when the composer is empty and sends once there's text; while recording it stops. */
    private void talkPressed() { if (recorder == null && !transcribing && input != null && !input.getText().toString().isBlank()) submit(); else toggleDictation(); }
    private void updateTalk() {
        if (talk == null || recorder != null) return; boolean send = input != null && !input.getText().toString().isBlank();
        talk.setImageResource(send ? R.drawable.ic_send : R.drawable.ic_mic); talk.setContentDescription(send ? "Send" : "Dictate"); ink.paintPebble(talk, send);
    }
    /** The app list takes a PackageManager query per launch; keep it off the tap path and refresh it in the background. */
    private void refreshApps() {
        worker.execute(() -> { List<Actions.App> found = Actions.installed(this); ui(() -> apps = found); });
    }
    private void showKeyboard() {
        if (input == null) return; input.requestFocus(); EditText field = input;
        input.post(() -> { if (input == field) Keyboard.show(field, "composer"); }); // Raised once the window has focus, and checked (Keyboard).
    }
    private void hideKeyboard() { Keyboard.hide(input != null ? input : getWindow().getDecorView()); }

    private void launch(Actions.App app) { launch(app, null); }
    /** {@code opened} runs only if the app really opens (not while its block screen shows instead). */
    private void launch(Actions.App app, Runnable opened) { blocked(Blocks.gate(this, app.packageName(), () -> { // A blocked app shows the block screen instead.
        Diagnostics.action("launch_app", app.packageName()); AppMatch.opened(this, app.packageName()); if (opened != null) opened.run(); forget();
        try { startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setComponent(ComponentName.unflattenFromString(app.component())).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)); home(); }
        catch (Exception e) { actedAt = 0; Diagnostics.error("launch_app", e); toast("That app is no longer available."); }
    })); }
    private void blocked(BlockScreen screen) { putAwayBlock(); blockScreen = screen; }
    /** Dismisses the block screen, so it can't open its app by itself once you've left it. */
    private void putAwayBlock() { if (blockScreen != null && blockScreen.isShowing()) blockScreen.dismiss(); blockScreen = null; }
    /** Done with this request: the composer starts empty next time (screen() would otherwise keep its text as the draft). */
    private void forget() { draft = ""; spoken.setLength(0); dictated.clear(); if (input != null) input.setText(""); }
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
        if (offerRow != null) { root.removeView(offerRow); offerRow = null; } // The retry takes its place.
        status.setText("Opened " + actedLabel + ". Not what you wanted?");
        LinearLayout row = new LinearLayout(this); row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(6), 0, 0); row.addView(ink.pill("Try something else", false, () -> { clearRetry(); ask(prompt, previous, RequestLog.RETRY, null); }), new LinearLayout.LayoutParams(-2, dp(52)));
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
        if (tidying != null) { tidying.run(); tidying = null; } // Sent as it stands.
        String mode = spoken.length() > 0 ? RequestLog.COMPOSER_DICTATED : RequestLog.COMPOSER_TYPED, transcript = spoken.toString();
        if (!dictated.isEmpty()) { Corrections.learn(this, new ArrayList<>(dictated), prompt); dictated.clear(); } // Once per send: a failed send kept as the draft isn't counted again.
        if (!openByName(prompt, mode, transcript)) ask(prompt, null, mode, transcript);
    }
    /** An app's exact name (or "open <name>") opens it instantly, offline, without the model. */
    private boolean openByName(String prompt, String mode, String transcript) {
        if (apps.isEmpty()) apps = Actions.installed(this); // Only if you send before the background load finished.
        String bare = prompt.replaceFirst("(?i)^open\\s+", "").replaceAll("[.!]+$", "");
        for (Actions.App app : apps) if (app.label().equalsIgnoreCase(bare)) { RequestLog.start(mode, prompt, transcript, null).opened(app.packageName()); Motion.confirm(root); launch(app, () -> acted(prompt, "open_app → " + app.packageName(), app.label())); return true; } // Remembered only once it opens: Back from its block screen isn't "Opened X".
        return false;
    }
    /** The experiment that answers instead of ChatGPT, or null (see {@link Experiment.Answers}). */
    private Experiment.Answers answers() { return Experiments.hook(this, Experiment.Answers.class); }
    /** Sends a prompt to the model. {@code previous} describes the action it took last time, when retrying. */
    private void ask(String prompt, String previous, String mode, String transcript) {
        if (status == null || running != null || recorder != null || transcribing) return; // From the composer, or from home after listening (status is home's hint line).
        RequestLog.Entry entry = RequestLog.start(mode, prompt, transcript, previous);
        Experiment.Answers other = previous == null ? answers() : null; answering = other; // Experiments hook: another assistant answers (text only). A retry follows an action, which only ChatGPT takes.
        if (other == null && !ChatGpt.signedIn(this)) { entry.signedOut(); status.setText("Sign in with ChatGPT in Settings (long-press the home screen) to ask anything. App names work without it."); return; }
        Diagnostics.action(previous == null ? "assistant_submit" : "assistant_retry", prompt.length() + " chars");
        if (input != null) input.setEnabled(false); status.setText(other == null ? "Thinking…" : "Asking " + other.who() + "…");
        if (status == homeHint && hintBreath != null) { thinking = hintBreath; hintBreath = null; } // From home: "Transcribing…", "Tidying up…" and "Thinking…" are one breath, never restarted at full ink.
        else thinking = Motion.on() ? Motion.breathe(status, 0.5f, 1f) : null; // Words stay at full ink when nothing may move. hideKeyboard();
        Assistant.Running[] self = new Assistant.Running[1]; long started = System.currentTimeMillis(); asking = entry;
        Assistant.Listener listener = new Assistant.Listener() {
            TextView answer;
            public void text(String soFar) { ui(() -> { if (running != self[0]) return; if (answer == null) answer = answerScreen(prompt); answer.setText(soFar); }); }
            public void working(String what) { ui(() -> { if (running == self[0] && answer == null && status != null) status.setText(what); }); }
            public void action(Intent intent, String description) {
                ui(() -> {
                    if (running != self[0]) return; running = null;
                    Diagnostics.action("assistant_action", description + " in " + (System.currentTimeMillis() - started) + " ms"); entry.action(description);
                    ComponentName target = intent.resolveActivity(getPackageManager()); // A blocked app's block screen comes first (over home), as from the app list.
                    if (target != null && Blocks.get(MainActivity.this).isLockedNow(target.getPackageName())) { entry.blocked(); forget(); home(); }
                    blocked(Blocks.gate(MainActivity.this, target == null ? null : target.getPackageName(), () -> {
                        try { Actions.start(MainActivity.this, intent); Motion.confirm(root); acted(prompt, description, label(intent)); forget(); home(); } catch (Exception e) { failed(e.getMessage()); }
                    }));
                });
            }
            public void answered(String text) {
                ui(() -> {
                    if (running != self[0]) return; running = null; forget();
                    Diagnostics.action("assistant_answer", text.length() + " chars in " + (System.currentTimeMillis() - started) + " ms"); entry.answered(text);
                    if (answer == null) answer = answerScreen(prompt); answer.setText(text);
                });
            }
            public void failed(String message) {
                ui(() -> {
                    if (running != self[0] && running != null) return; running = null;
                    Diagnostics.error("assistant_failed", message == null ? "" : message); entry.failed(message);
                    draft = prompt; if (!page.equals("assistant")) assistant();
                    Motion.stop(thinking); thinking = null; status.setAlpha(1); Motion.reject(root);
                    input.setEnabled(true); status.setText(message == null ? "Something went wrong. Try again." : message);
                });
            }
            public void streamEnded(String error) { entry.streamEnded(error); } // After an action; a cut tail is logged, never shown.
        };
        if (other != null) self[0] = other.ask(this, prompt, listener); // Text only: its listener's action() is never called.
        else { Assistant assistant = new Assistant(); self[0] = assistant::cancel; assistant.run(this, prompt, previous, apps, name(), prefs.getString("about", ""), listener); }
        running = self[0];
    }

    /** The single answer. There is no reply box: continue in ChatGPT, or go home. */
    private TextView answerScreen(String prompt) {
        screen("answer");
        Experiment.Answers other = answering; // Experiments hook: who answered, quietly, and a reply instead of ChatGPT.
        if (other != null) { TextView who = ink.text(other.who(), 13, ink.soft, ink.mono); who.setLetterSpacing(0.08f); who.setPadding(0, dp(28), 0, 0); who.setContentDescription(other.who() + " answered"); root.addView(who); }
        TextView asked = ink.text(prompt, 15, ink.soft, ink.mono); asked.setMaxLines(3); asked.setEllipsize(TextUtils.TruncateAt.END); asked.setPadding(0, other != null ? dp(4) : dp(28), 0, dp(14)); root.addView(asked);
        ScrollView scroll = new ScrollView(this); TextView answer = ink.text("", 24, ink.ink, ink.casual); answer.setTextIsSelectable(true);
        answer.setLineSpacing(0, 1.2f); answer.setHighlightColor(Ink.alpha(ink.accent, 0.25f));
        scroll.addView(answer); root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout actions = new LinearLayout(this); actions.setGravity(Gravity.CENTER_VERTICAL);
        actions.setPadding(0, dp(12), 0, dp(10)); actions.setClipChildren(false);
        if (other != null) actions.addView(ink.pill("Reply", false, () -> { Diagnostics.action("exp_" + ((Experiment) other).id() + "_reply", ""); forget(); assistant(true); })); // The conversation carries on.
        else actions.addView(ink.pill("Continue in ChatGPT", false, () -> {
            Diagnostics.action("continue_in_chatgpt", "");
            try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://chatgpt.com/?q=" + URLEncoder.encode(prompt, StandardCharsets.UTF_8)))); home(); }
            catch (Exception e) { toast("ChatGPT couldn’t be opened."); }
        }));
        actions.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1)); actions.addView(ink.pill("Done", true, () -> { if (other != null) other.end(this); home(); })); root.addView(actions);
        return answer;
    }
    private void cancelAssistant() {
        if (running != null) { running.cancel(); running = null; if (asking != null) asking.cancelled(); }
        asking = null;
        if (recorder != null) { Dictation.Recorder r = recorder; recorder = null; worker.execute(r::stop); }
        if (tidying != null) { tidying.run(); tidying = null; }
    }

    // ---- Dictation ----

    private void toggleDictation() {
        if (transcribing) return;
        if (recorder != null) { stopDictation(); return; }
        if (!Dictation.ready(this)) { offerDownload(); return; }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) { requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, ASK_MIC); return; }
        if (rings == null) rings = new Motion.Listening(talk, ink.accent, dp(26), dp(26), ink.dp(2f)); Motion.Listening listening = rings;
        File fake = BuildConfig.DEBUG ? new File(getFilesDir(), DEBUG_COMPOSER_WAV) : null; // Debug builds: played in as the microphone when present.
        try { recorder = fake != null && fake.exists() ? new Dictation.Recorder(Dictation.readWav(fake), listening::level) : new Dictation.Recorder(listening::level); }
        catch (Exception e) { Diagnostics.error("dictation_start", e); status.setText("The microphone isn’t available."); return; }
        composerSample = false; LastTake.drop(this); // A new dictation: the last one's recording goes.
        worker.execute(() -> Dictation.load(this)); // Load the model while you speak.
        hideKeyboard(); talk.setImageResource(R.drawable.ic_stop); talk.setContentDescription("Stop dictating"); ink.paintPebble(talk, true); status.setText("Listening…"); listening.start();
    }
    private void stopDictation() { stopDictation(false); }
    /** {@code held}: the finger is still on the button, and lifting it springs it back (no snap to full size here). */
    private void stopDictation(boolean held) {
        Dictation.Recorder r = recorder; recorder = null; transcribing = true;
        if (rings != null) rings.stop(); // The last rings spread out and fade.
        if (!held) { talk.setScaleX(1); talk.setScaleY(1); }
        talk.setImageResource(R.drawable.ic_mic); talk.setContentDescription("Dictate"); ink.paintPebble(talk, false); transcribingBreath = Motion.breathe(talk, 0.4f, 0.75f); status.setText(composerSample ? "Transcribing for a voice sample…" : "Transcribing…");
        worker.execute(() -> transcribeRecording(r.stop()));
    }
    /** A finished composer recording, off the main thread: the tier's text goes in (then the vocabulary pass and the clean-up swap). */
    private void transcribeRecording(float[] samples) {
        try { Transcribe.recording(this, samples, "dictation", r -> { if (destroyed) return; transcribing = false; insertDictation(r.textOrNull()); }); }
        catch (Exception | OutOfMemoryError e) { Diagnostics.error("dictation", e); ui(() -> { transcribing = false; insertDictation(null); }); }
    }
    private void insertDictation(String text) {
        text = Vocabulary.apply(this, text); // The vocabulary pass, right after speech-to-text (Cleanup runs it again after tidying).
        Motion.stop(transcribingBreath); transcribingBreath = null; if (talk != null) Motion.settle(talk); updateTalk(); // The button lands back at rest as the words arrive.
        if (input == null) return;
        if (text == null) { status.setText("Couldn’t transcribe that. Try again."); return; }
        status.setText(text.isEmpty() ? "Didn’t catch anything." : "");
        if (!text.isEmpty()) {
            spoken.append(spoken.length() > 0 ? " " : "").append(text); // The raw words, for the request log; the clean-up may change what's sent.
            dictated.add(text); // As it landed (after the vocabulary pass); the clean-up swap replaces it below.
            String before = input.getText().toString().trim(); input.setText(before.isEmpty() ? text : before + " " + text); input.setSelection(input.length());
            tidy(input.length() - text.length(), text, before);
        }
        if (composerSample) { composerSample = false; openSample(LastTake.COMPOSER); return; } // The words landed: now the sample page (the keyboard can wait).
        showKeyboard();
    }
    /** After a held stop: a beat to see the words land, then the voice-sample page for that dictation, over this page. */
    private void openSample(String surface) {
        View anchor = root; anchor.postDelayed(() -> { if (!destroyed && !isFinishing()) SampleActivity.open(this, surface); }, ReportDialog.SAMPLE_BEAT_MS);
    }
    /** The raw transcript is already in the composer; swap in the cleaned-up text if it arrives in time and is still untouched. */
    private void tidy(int start, String raw, String before) {
        if (!Cleanup.enabled(this)) return;
        if (tidying != null) tidying.run();
        status.setText("Tidying up…"); EditText field = input;
        tidying = Dictation.cleanUp(this, raw, before, (text, cleaned) -> {
            tidying = null; if (input != field) return;
            boolean swapped = cleaned && Cleanup.replace(field, start, raw, text);
            if (swapped) { int at = dictated.lastIndexOf(raw); if (at >= 0) dictated.set(at, text); }
            if (swapped) { field.setAlpha(0.55f); field.animate().alpha(1f).setDuration(260).start(); }
            if (status != null && "Tidying up…".contentEquals(status.getText())) {
                status.setText(swapped ? "Tidied up." : "");
                if (swapped) handler.postDelayed(() -> { if (status != null && "Tidied up.".contentEquals(status.getText())) status.setText(""); }, 2500);
            }
        });
    }
    private void offerDownload() {
        if (Dictation.downloading()) { showDownload(); return; }
        boolean metered = getSystemService(ConnectivityManager.class).isActiveNetworkMetered();
        Ink.show(new AlertDialog.Builder(this).setTitle("Download the speech model?")
            .setMessage("The speech model runs on this phone. It’s about 670 MB" + (metered ? ". You’re on a metered connection; Wi-Fi is recommended." : ", downloaded once."))
            .setNegativeButton("Not now", null).setPositiveButton("Download", (d, w) -> startDownload()), ink);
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
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1)); scroller = scroll; root.requestApplyInsets();

        LinearLayout assistantPanel = section(content, "Assistant");
        boolean signedIn = ChatGpt.signedIn(this);
        assistantPanel.addView(text(signedIn ? "Signed in to ChatGPT as " + ChatGpt.email(this) + ". Requests use your ChatGPT plan with " + ChatGpt.MODEL + " (" + ChatGpt.EFFORT + " reasoning)."
            : "Sign in with your ChatGPT account. Requests go straight from this phone to ChatGPT and use your plan.", 15, ink.soft));
        assistantPanel.addView(button(signedIn ? "Sign out of ChatGPT" : "Sign in with ChatGPT", () -> {
            if (ChatGpt.signedIn(this)) { ChatGpt.signOut(this); settings(); return; }
            try { startActivity(ChatGpt.beginSignIn(this)); }
            catch (Exception e) { Diagnostics.error("chatgpt_signin_start", e); toast("Couldn’t start sign-in. Try again."); }
        }));
        EditText nameField = field(ChatGpt.firstName(this).isEmpty() ? "Your name" : "Your name (" + ChatGpt.firstName(this) + ")"); nameField.setSingleLine(true); nameField.setText(prefs.getString("name", "")); gap(assistantPanel, 4); assistantPanel.addView(nameField); gap(assistantPanel, 10);
        EditText about = field("What should the assistant know about you? Apps you prefer, how you get around, what you like to read…");
        about.setMinLines(3); about.setGravity(Gravity.TOP); about.setText(prefs.getString("about", "")); about.setFilters(new InputFilter[]{new InputFilter.LengthFilter(2000)}); assistantPanel.addView(about); gap(assistantPanel, 4);
        assistantPanel.addView(primary(ink.pill("Save", true, () -> { prefs.edit().putString("name", nameField.getText().toString().trim()).putString("about", about.getText().toString().trim()).apply(); toast("Saved."); })));

        LinearLayout dictationPanel = section(content, "Dictation");
        dictationPanel.addView(downloadLine = text(Dictation.ready(this) ? "On-device speech model ready (Parakeet v3, ~670 MB)." + (Transcribe.switchedOn(this) ? "" : " Audio never leaves the phone.")
            : Dictation.downloading() ? "Downloading speech model… " + Dictation.downloaded() * 100 / Dictation.TOTAL_BYTES + "%"
            : "Dictation uses an on-device model (Parakeet v3, ~670 MB, 25 languages).", 15, ink.soft));
        if (Dictation.ready(this)) dictationPanel.addView(button("Delete speech model", () -> { worker.execute(() -> { Dictation.delete(this); ui(this::settings); }); }));
        else if (!Dictation.downloading()) dictationPanel.addView(button("Download speech model", this::offerDownload));
        android.widget.Switch cloud = new android.widget.Switch(this); cloud.setText("Better transcription"); cloud.setTextSize(16); cloud.setTypeface(ink.sans); cloud.setTextColor(ink.ink);
        cloud.setChecked(Transcribe.switchedOn(this)); cloud.setMinHeight(dp(48)); cloud.setPadding(0, dp(6), 0, dp(2));
        cloud.setOnCheckedChangeListener((v, on) -> {
            Transcribe.switchedOn(this, on); Diagnostics.action("dictation_cloud_setting", on ? "on" : "off");
            if (downloadLine != null && Dictation.ready(this)) downloadLine.setText("On-device speech model ready (Parakeet v3, ~670 MB)." + (on ? "" : " Audio never leaves the phone."));
        });
        gap(dictationPanel, 8); dictationPanel.addView(cloud);
        dictationPanel.addView(text("Sends your speech to OpenAI with your ChatGPT account, where it’s kept for 30 days. Off keeps everything on the phone."
            + (signedIn ? "" : " Needs ChatGPT sign-in."), 15, ink.soft));
        android.widget.Switch tidyUp = new android.widget.Switch(this); tidyUp.setText("Tidy up with ChatGPT"); tidyUp.setTextSize(16); tidyUp.setTypeface(ink.sans); tidyUp.setTextColor(ink.ink);
        tidyUp.setChecked(Cleanup.switchedOn(this)); tidyUp.setMinHeight(dp(48)); tidyUp.setPadding(0, dp(6), 0, dp(2));
        tidyUp.setOnCheckedChangeListener((v, on) -> { Cleanup.switchedOn(this, on); Diagnostics.action("dictation_cleanup_setting", on ? "on" : "off"); });
        gap(dictationPanel, 8); dictationPanel.addView(tidyUp);
        dictationPanel.addView(text("After transcribing, " + Cleanup.MODEL + " fixes misheard words and names, punctuation, filler words and corrections like “no wait, I mean”. It gets the text (never audio) and what’s already in the field. "
            + (signedIn ? "If it takes over three seconds, you keep the raw text." : "It needs ChatGPT sign-in; until then you get the raw text."), 15, ink.soft));
        gap(dictationPanel, 4); dictationPanel.addView(button("Vocabulary", this::vocabularyPage)); // Words to spell your way (VocabularyPage).
        dictationPanel.addView(button("Record voice samples", this::voiceSamplesPage)); // For the dictation benchmark on the Mac (VoiceSamplesPage).
        VoiceKeyboard.settingsRows(this, ink, dictationPanel); // The recommended way to dictate in other apps (no accessibility).
        DictateService.settingsRows(this, ink, dictationPanel);

        LinearLayout homePanel = section(content, "Home");
        if (!Weather.permitted(this)) homePanel.addView(button("Show weather (approximate location)", () -> requestPermissions(new String[]{Manifest.permission.ACCESS_COARSE_LOCATION}, ASK_LOCATION)));
        homePanel.addView(button("Make Still your home", () -> {
            RoleManager manager = getSystemService(RoleManager.class);
            if (manager.isRoleAvailable(RoleManager.ROLE_HOME)) startActivityForResult(manager.createRequestRoleIntent(RoleManager.ROLE_HOME), 1);
            else startActivity(new Intent(Settings.ACTION_HOME_SETTINGS));
        }));
        homePanel.addView(button("Shortcuts", this::shortcutsPage));
        homePanel.addView(button("Habits", this::habits));
        homePanel.addView(button("Blocked apps", this::blocks));
        homePanel.addView(button("All apps", this::allApps));
        homePanel.addView(button("Android settings", () -> startActivity(new Intent(Settings.ACTION_SETTINGS))));

        LinearLayout themePanel = section(content, "Theme");
        themePanel.addView(themeChoices()); themePanel.addView(text("System follows Android’s dark theme.", 15, ink.soft));

        LinearLayout macPanel = section(content, "Mac companion (updates and reports)");
        EditText url = field("https://your-mac.ts.net:8444"); url.setSingleLine(true); url.setInputType(17); url.setText(prefs.getString("url", "")); gap(macPanel, 6); macPanel.addView(url); gap(macPanel, 10);
        EditText token = field("Pairing token (leave blank to keep)"); token.setSingleLine(true); token.setInputType(129); token.setTypeface(ink.sans); macPanel.addView(token); gap(macPanel, 4); // The password input type switches to monospace; setTypeface restores the body face.
        macPanel.addView(primary(ink.pill("Save connection", true, () -> {
            try { String secret = token.getText().toString().trim(); if (secret.isEmpty()) secret = Secrets.read(this);
                Api checked = new Api(url.getText().toString(), secret); Secrets.save(this, secret); prefs.edit().putString("url", checked.base).apply(); token.setText(""); toast("Connection saved.");
            } catch (Exception e) { toast(e.getMessage()); }
        })));
        macPanel.addView(button("Test connection", () -> task(() -> { api().request("/v1/health", null); return "Connected to your Mac."; })));
        if (Updater.SUPPORTED) macPanel.addView(button("Check for update", this::checkUpdate)); // The Play build updates through Play only.
        macPanel.addView(button("Report a problem", this::openReport));
        int waiting = Diagnostics.pendingReports();
        macPanel.addView(text("Or shake the phone anywhere in Still. Crashes, errors, and connection failures go to your Mac; prompts and answers don’t." + (waiting > 0 ? "\n" + waiting + " report" + (waiting == 1 ? "" : "s") + " waiting to send." : ""), 15, ink.soft));
        LinearLayout experimentsPanel = section(content, "Experiments"); // Ideas behind switches (Experiments).
        long switchedOn = Experiments.all().stream().filter(e -> Experiments.on(this, e)).count();
        experimentsPanel.addView(text(switchedOn == 0 ? "Ideas being tried out. All off." : switchedOn + " on. Turning one off puts Still back the way it was.", 15, ink.soft));
        experimentsPanel.addView(button("Experiments", this::experimentsPage));
        LinearLayout aboutPanel = section(content, "About");
        aboutPanel.addView(button("What’s new", () -> showWhatsNew(false)));
        aboutPanel.addView(text("Still " + BuildConfig.VERSION_NAME + ". Long-press the home screen to open Settings.", 15, ink.soft));
        gap(content, 24);
    }

    private void shortcutsPage() {
        screen("shortcuts"); heading("Shortcuts", this::settings);
        ScrollView scroll = new ScrollView(this); LinearLayout content = new LinearLayout(this); content.setOrientation(LinearLayout.VERTICAL); content.setClipChildren(false); scroll.addView(content);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1)); scroller = scroll; root.requestApplyInsets();
        ShortcutsPage.build(this, ink, content, Actions.installed(this));
    }

    /** Settings › Experiments (see {@link Experiments}). */
    private void experimentsPage() {
        screen("experiments"); heading("Experiments", this::settings);
        ScrollView scroll = new ScrollView(this); LinearLayout content = new LinearLayout(this); content.setOrientation(LinearLayout.VERTICAL); scroll.addView(content);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1)); scroller = scroll; root.requestApplyInsets();
        Experiments.page(this, ink, content, this::pagesHost);
    }

    /** An experiment's own page (Experiment.Pages): its heading with Back to where it was opened, then what it draws. */
    private Runnable experimentBack, experimentMainBack;
    private void experimentPage(Experiment e, String which) {
        if (!(e instanceof Experiment.Pages pages) || !Experiments.on(this, e)) { home(); return; } // Switched off meanwhile: there's nothing to show.
        String from = page; Runnable back;
        if (which.isEmpty()) { // Its main page goes back where it came from (home, usually), also after a visit to its settings.
            if (from.equals("home")) experimentMainBack = this::home; else if (from.equals("experiments")) experimentMainBack = this::experimentsPage;
            back = experimentMainBack != null ? experimentMainBack : this::home;
        } else back = from.equals("exp_" + e.id()) ? () -> experimentPage(e, "") : this::experimentsPage;
        cancelAssistant(); screen("exp_" + e.id() + (which.isEmpty() ? "" : "_" + which)); experimentBack = back;
        heading(pages.title(which), () -> { if (experimentBack != null) experimentBack.run(); else home(); });
        ScrollView scroll = new ScrollView(this); LinearLayout content = new LinearLayout(this); content.setOrientation(LinearLayout.VERTICAL); content.setClipChildren(false); scroll.addView(content);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1)); scroller = scroll; root.requestApplyInsets();
        pages.page(this, ink, content, which, pagesHost(e)); // Experiments hook: its page.
    }
    private Experiment.Pages.Host pagesHost(Experiment e) {
        return new Experiment.Pages.Host() {
            public void open(String which) { experimentPage(e, which); }
            public void launch(String pkg, Runnable launch) { blocked(Blocks.gate(MainActivity.this, pkg, launch)); }
        };
    }

    /** Settings › Dictation › Vocabulary (see {@link VocabularyPage}). */
    private void vocabularyPage() {
        screen("vocabulary"); heading("Vocabulary", this::settings);
        ScrollView scroll = new ScrollView(this); LinearLayout content = new LinearLayout(this); content.setOrientation(LinearLayout.VERTICAL); content.setClipChildren(false); scroll.addView(content);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1)); scroller = scroll; root.requestApplyInsets();
        VocabularyPage.build(this, ink, scroll, content);
    }

    /** Settings › Dictation › Record voice samples (see {@link VoiceSamplesPage}). */
    private VoiceSamplesPage samplesPage;
    private void voiceSamplesPage() {
        screen("voice_samples"); heading("Voice samples", this::settings);
        ScrollView scroll = new ScrollView(this); LinearLayout content = new LinearLayout(this); content.setOrientation(LinearLayout.VERTICAL); content.setClipChildren(false); scroll.addView(content);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1)); scroller = scroll; root.requestApplyInsets();
        samplesPage = new VoiceSamplesPage(this, ink, content);
    }

    private void allApps() {
        screen("apps"); heading("Apps", this::settings); EditText search = ink.search("Find an app"); root.addView(search);
        root.addView(new View(this), new LinearLayout.LayoutParams(-1, dp(10)));
        ScrollView scroll = new ScrollView(this); LinearLayout list = new LinearLayout(this); list.setOrientation(LinearLayout.VERTICAL); scroll.addView(list); root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1)); scroller = scroll; root.requestApplyInsets();
        List<Actions.App> entries = Actions.installed(this); List<String> recentApps = AppMatch.recent(this); // Read once per page, not per keystroke.
        java.util.function.Consumer<String> render = filter -> {
            list.removeAllViews();
            AppMatch.Found found = filter.isBlank() ? new AppMatch.Found(entries, false) : AppMatch.find(entries, filter, Integer.MAX_VALUE, recentApps); // Every app, or the best matches first.
            if (found.close()) list.addView(ShortcutSheet.closeHint(ink));
            for (Actions.App app : found.apps()) {
                TextView row = ink.text(app.label(), 22, ink.ink, ink.casual); row.setMinHeight(dp(56)); row.setGravity(Gravity.CENTER_VERTICAL); row.setOnClickListener(v -> launch(app));
                row.setOnLongClickListener(v -> { appMenu(app, entries, "apps"); return true; });
                list.addView(row);
            }
            if (list.getChildCount() == 0) list.addView(text("No matching apps.", 17, ink.soft));
        };
        render.accept(""); search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {} public void onTextChanged(CharSequence s, int a, int b, int c) { render.accept(s.toString()); } public void afterTextChanged(Editable e) {}
        });
    }

    /** Holding an app in the list: add it to the shortcuts, or a shortcut's times or take it off, or its Android app info. */
    private void appMenu(Actions.App app, List<Actions.App> entries, String where) {
        boolean has = Shortcuts.contains(this, app, entries);
        String note = has && ShortcutTimes.get(this, app.packageName()) == null ? "On your shortcuts. Swipe up on home to open it." : AppMenu.shortcutNote(this, app, entries);
        AppMenu.show(this, ink, app, note, where, AppMenu.shortcut(this, ink, app, entries, () -> {
            boolean now = Shortcuts.contains(this, app, entries);
            if (now != has) toast(has ? "Removed from shortcuts." : "Added to shortcuts.");
        }));
    }

    // ---- Companion, updates, reports ----

    private Api api() throws Exception { return new Api(prefs.getString("url", ""), Secrets.read(this)); }
    private void checkUpdate() {
        task(() -> {
            Api client = api(); JSONObject release = client.request("/v1/update", null);
            if (release.getLong("versionCode") <= BuildConfig.VERSION_CODE) return "You’re up to date.";
            if (!getPackageName().equals(release.getString("applicationId"))) return "This update is for the release app. Install the release APK first.";
            ui(() -> Ink.show(new AlertDialog.Builder(this).setTitle("Update to " + release.optString("versionName"))
                .setMessage("Download from your Mac and install?").setNegativeButton("Later", null).setPositiveButton("Download", (d,w) -> {
                    if (Updater.askInstallPermission(this)) { toast("Allow updates from Still, then check again."); return; }
                    task(() -> { Updater.install(this, client, release); return "Installing update…"; });
                }), ink)); return "Update available.";
        });
    }
    private interface Work { String run() throws Exception; }
    private void task(Work task) { worker.execute(() -> { try { String message = task.run(); ui(() -> toast(message)); } catch (Exception e) { Diagnostics.error("task", e); ui(() -> toast(e.getMessage())); } }); }
    private void ui(Runnable action) { handler.post(() -> { if (!destroyed) action.run(); }); }
    private void toast(String value) { Toast.makeText(this, value == null ? "Something went wrong." : value, Toast.LENGTH_LONG).show(); }

    /** Capture the screen first, so the report shows what was there rather than the report form. */
    private void openReport() {
        if (reporting || destroyed || isFinishing()) return; reporting = true; Diagnostics.action("report_opened", page);
        if (listen != null || listenSending) cancelListening(); // The report has its own microphone.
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

    /** Light, Dark or System as the report's segmented control, on a paper track so it shows on the panel's wash. Choosing restyles Still at once (Appearance). */
    private View themeChoices() {
        LinearLayout track = new LinearLayout(this); track.setBackground(ink.shape(ink.paper, 24, false)); track.setPadding(dp(4), dp(4), dp(4), dp(4)); track.setClipChildren(false); track.setClipToPadding(false);
        Appearance.Choice chosen = Appearance.choice(this);
        for (Appearance.Choice choice : new Appearance.Choice[]{Appearance.Choice.LIGHT, Appearance.Choice.DARK, Appearance.Choice.SYSTEM}) {
            boolean on = choice == chosen;
            Button b = button(choice.label, () -> Appearance.choose(this, choice)); b.setTextSize(15); b.setGravity(Gravity.CENTER); b.setPadding(0, 0, 0, 0); b.setStateListAnimator(null); Motion.pressable(b, false);
            b.setBackground(on ? ink.shape(ink.accent, 20, false) : ink.pressable(ink.shape(ink.paper, 20, false))); b.setTextColor(on ? ink.onAccent : ink.accent); b.setSelected(on); if (on) ink.lift(b, 2);
            b.setContentDescription(choice.label + " theme"); track.addView(b, new LinearLayout.LayoutParams(0, dp(44), 1));
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2); lp.setMargins(0, dp(6), 0, dp(6)); track.setLayoutParams(lp); return track;
    }

    /** still:// links (after ChatGPT sign-in) and, in debug builds only, test hooks. Returns true if it showed a page. */
    private boolean handle(Intent intent) {
        if (intent == null) return false;
        if (intent.getData() != null && "still".equals(intent.getData().getScheme())) { settings(); return true; }
        if (HabitWidget.OPEN_HABITS.equals(intent.getAction())) { habits(); return true; } // The habit widget.
        if (BuildConfig.DEBUG) {
            String endpoint = intent.getStringExtra("debugResponses"); if (endpoint != null) ChatGpt.debugEndpoint = endpoint;
            String entries = intent.getStringExtra("debugWhatsNew"); if (entries != null) WhatsNew.debugFile = entries;
            if (intent.hasExtra("debugCloud")) Transcribe.switchedOn(this, intent.getBooleanExtra("debugCloud", false)); // Better transcription on or off, for smoke-transcribe.py.
            if (intent.hasExtra("debugImeDrop")) { Keyboard.debugDrop = intent.getIntExtra("debugImeDrop", 0); return true; } // smoke-keyboard.py: lose the next keyboard requests, to test the recovery.
            String swipe = intent.getStringExtra("debugSwipe"); if (swipe != null) { Motion.debugSwipe(this, swipe); return true; } // motion-check.py: a swipe with a real release speed.
            String prompt = intent.getStringExtra("debugPrompt");
            if (prompt != null) { cancelAssistant(); assistant(); input.setText(prompt); input.post(this::submit); return true; }
            String reportWav = intent.getStringExtra("debugReportTranscribe");
            if (reportWav != null && report != null) { report.debugTranscribe(reportWav); return true; } // Appends to the open report's note.
            if (reportWav != null) { debugReportWav = reportWav; home(); handler.postDelayed(this::openReport, 500); return true; }
            if (intent.getBooleanExtra("debugReport", false)) { home(); handler.postDelayed(this::openReport, 500); return true; } // motion-check.py: the report page without a shake.
            String dictated = intent.getStringExtra("debugDictation"); // As if transcribed: exercises the clean-up pass without the speech model.
            if (dictated != null) { cancelAssistant(); forget(); assistant(); insertDictation(dictated); return true; }
            String tierWav = intent.getStringExtra("debugTierTranscribe"); // Transcribe's tiers on a WAV in files/ (no UI): the result goes to files/tier-transcribe.json.
            if (tierWav != null) { debugTierTranscribe(tierWav, intent.getFloatExtra("debugVoiceSeconds", -1)); return false; }
            String wav = intent.getStringExtra("debugTranscribe");
            if (wav != null) {
                cancelAssistant(); forget(); assistant(); transcribing = true; status.setText("Transcribing…"); // A fresh composer, as debugDictation. transcribingBreath = Motion.breathe(talk, 0.4f, 0.75f);
                worker.execute(() -> { float[] samples; try { samples = Dictation.readWav(new File(getFilesDir(), wav)); } catch (Exception e) { Diagnostics.error("dictation", e); ui(() -> { transcribing = false; insertDictation(null); }); return; }
                    transcribeRecording(samples); }); // The same path as the microphone: the tiers, then the vocabulary and clean-up.
                return true;
            }
        }
        return false;
    }
    /**
     * Debug builds only: runs a 16 kHz WAV from the files directory through {@link Transcribe} and writes the text, tier and
     * fallback reason to {@code files/tier-transcribe.json} for scripts/smoke-transcribe.py. Speech seconds come from the
     * {@code debugVoiceSeconds} extra, or Silero ({@link Vad#trim}).
     */
    private void debugTierTranscribe(String wav, float voiceSeconds) {
        File result = new File(getFilesDir(), "tier-transcribe.json"); result.delete();
        worker.execute(() -> {
            float[] samples; try { samples = Dictation.readWav(new File(getFilesDir(), wav)); } catch (Exception e) { Diagnostics.error("tier_transcribe", e); return; }
            float voice = voiceSeconds;
            if (voice < 0) voice = Vad.trim(this, samples).speechSeconds; // Silero, as the real paths will.
            Transcribe.transcribe(this, samples, voice, r -> worker.execute(() -> {
                try { java.nio.file.Files.write(result.toPath(), new JSONObject().put("text", r.text).put("tier", r.tier.name()).put("fallback", r.fallback == null ? JSONObject.NULL : r.fallback).toString().getBytes(java.nio.charset.StandardCharsets.UTF_8)); }
                catch (Exception e) { Diagnostics.error("tier_transcribe", e); }
            }));
        });
    }
    @Override public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        boolean granted = results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED;
        if (code == ASK_LOCATION && granted && page.equals("home")) home();
        if (code == ASK_LOCATION && page.equals("settings")) settings();
        if (code == ReportDialog.ASK_MIC && report != null) report.micPermission(granted);
        if (code == VoiceSamplesPage.ASK_MIC && samplesPage != null) samplesPage.micPermission(granted);
        BlockWhenForm.permissionResult(this, code); // A place or device asked for on the block edit page.
        if (code == HabitSources.HEALTH_REQUEST) for (HabitSource source : HabitSources.all()) if (source.accessResult(this, code, RESULT_OK, null)) break; // Runtime permissions a habit source asked for (HabitSource.requestAccess).
        if (code == ASK_MIC && page.equals("home")) { if (granted) homeTalkPressed(); else { assistant(); status.setText("Talking needs the microphone. You can type instead."); } }
        else if (code == ASK_MIC) { if (granted && page.equals("assistant")) toggleDictation(); else if (!granted && status != null) status.setText("Dictation needs microphone access."); }
    }
    @Override protected void onResume() {
        super.onResume(); Keyboard.resumed(this, true); shake.start(); refreshApps(); if (blockScreen != null) blockScreen.returned(); Diagnostics.flushSoon(); cameBack(); if (shortcuts != null) shortcuts.resumed();
        Habits habits = Habits.get(this); if (!habits.checkDay()) habits.refresh(); // A new day refreshes by itself.
        if (habitWatch != null) habitWatch.habitsChanged(); // The habit line or page catches up with anything missed while away (access granted in settings, say).
        if (water != null && page.equals("home")) water.stir(); // Home comes into view: the water moves a little, then settles.
        ChatGpt.finishSignIn(this, error -> ui(() -> { toast(error == null ? "Signed in to ChatGPT." : error); if (page.equals("settings")) settings(); }));
        JSONObject ready = Updater.stagedRelease(this);
        if (ready != null && Updater.needsConfirmation(this)) {
            Updater.needsConfirmation(this, false);
            Ink.show(new AlertDialog.Builder(this).setTitle("Still " + ready.optString("versionName") + " is ready")
                .setMessage("Android needs you to approve this update. If Play Protect warns about it, choose \u201cInstall anyway\u201d.")
                .setNegativeButton("Later", null).setPositiveButton("Install", (d, w) -> Updater.applyStaged(this, false)), ink);
        } else {
            worker.execute(() -> { try { Updater.check(this, api()); } catch (Exception ignored) {} }); // Not paired: nothing to check.
            // After an update (often installed in the background), the next visit home shows what changed.
            handler.post(() -> { if (page.equals("home")) showWhatsNew(true); });
        }
    }
    @Override protected void onPause() { Keyboard.resumed(this, false); Keyboard.cancel(); shake.stop(); if (samplesPage != null) samplesPage.pause(); if (listen != null || listenSending) cancelListening(); if (water != null) water.rest(); super.onPause(); } // Leaving home mid-listen drops what was heard.
    @Override protected void onStop() {
        super.onStop(); stoppedAt = SystemClock.elapsedRealtime();
        if (blockScreen != null) { if (blockScreen.askingAccess()) blockScreen.hostStopped(); else putAwayBlock(); } // Left (another app, recents, screen off): no surprise self-open later. A habit's access screen comes back to it.
        if (recorder != null) { Dictation.Recorder r = recorder; recorder = null; worker.execute(r::stop); if (rings != null) rings.stop(); if (talk != null) { talk.setScaleX(1); talk.setScaleY(1); } updateTalk(); }
        worker.execute(Dictation::release); // ~700 MB; reloads in a second or two while you speak.
        Updater.applyStaged(this, true); // Installing restarts Still, so automatic updates wait until it's out of view.
    }
    @Override protected void onNewIntent(Intent intent) { super.onNewIntent(intent); setIntent(intent); putAwayBlock(); if (!handle(intent)) home(); } // Home (or any new intent) puts the block screen away.
    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        for (HabitSource source : HabitSources.all()) if (source.accessResult(this, request, result, data)) break; // A habit source's access request (HabitSource.requestAccess).
    }
    @Override protected void onDestroy() { destroyed = true; if (habitWatch != null) { Habits.get(this).removeListener(habitWatch); habitWatch = null; } if (whatsNew != null) whatsNew.dismissNow(); cancelAssistant(); handler.removeCallbacksAndMessages(null); worker.shutdownNow(); super.onDestroy(); }
}
