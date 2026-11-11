package dev.still.launcher;

import android.app.*;
import android.app.role.RoleManager;
import android.content.*;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.text.*;
import android.view.*;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import org.json.*;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.*;

public class MainActivity extends Activity {
    private final int background = Color.rgb(16,19,16), foreground = Color.rgb(235,238,229), muted = Color.rgb(153,163,148), accent = Color.rgb(212,232,178);
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private SharedPreferences prefs;
    private LinearLayout root, chatMessages; private ScrollView chatScroll; private EditText input;
    private TextView status; private Button send;
    private String page = "home", pendingId = ""; private JSONArray history = new JSONArray();
    private boolean busy = false, polling = false, destroyed = false;
    private String draft = "";
    private record AppEntry(String label, String component) {}

    @Override public void onCreate(Bundle state) {
        super.onCreate(state); prefs = getSharedPreferences("still", 0);
        try { history = new JSONArray(prefs.getString("chat", "[]")); } catch (Exception ignored) {}
        pendingId = prefs.getString("pending", ""); busy = !pendingId.isEmpty();
        getOnBackInvokedDispatcher().registerOnBackInvokedCallback(0, () -> { if (!page.equals("home")) home(); });
        home();
    }
    private int dp(int n) { return Math.round(n * getResources().getDisplayMetrics().density); }
    private TextView text(String value, int size, int color) {
        TextView view = new TextView(this); view.setText(value); view.setTextColor(color); view.setTextSize(size); view.setPadding(0, dp(8), 0, dp(8)); return view;
    }
    private Button button(String title, Runnable action) {
        Button view = new Button(this); view.setText(title); view.setAllCaps(false); view.setTextColor(accent); view.setMinHeight(dp(48));
        view.setOnClickListener(v -> action.run()); return view;
    }
    private EditText field(String hint) {
        EditText view = new EditText(this); view.setTextColor(foreground); view.setHintTextColor(muted); view.setHint(hint); view.setTextSize(18); return view;
    }
    private void screen(String name) {
        if (input != null) draft = input.getText().toString(); input = null; page = name;
        root = new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL); root.setBackgroundColor(background);
        root.setPadding(dp(26), dp(12), dp(26), dp(12));
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            {
                var bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.ime());
                view.setPadding(dp(26)+bars.left, dp(12)+bars.top, dp(26)+bars.right, dp(12)+bars.bottom);
            }
            return insets;
        });
        getWindow().setStatusBarColor(background); getWindow().setNavigationBarColor(background);
        setContentView(root); root.requestApplyInsets();
    }
    private void heading(String title, Runnable back) {
        LinearLayout row = new LinearLayout(this); row.setGravity(Gravity.CENTER_VERTICAL);
        TextView name = text(title, 28, foreground); row.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
        row.addView(button("Back", back)); root.addView(row);
    }
    private List<AppEntry> apps() {
        Intent query = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        List<AppEntry> entries = new ArrayList<>(); Set<String> seen = new HashSet<>();
        for (ResolveInfo info : getPackageManager().queryIntentActivities(query, 0)) {
            if (info.activityInfo.packageName.equals(getPackageName())) continue;
            String key = new ComponentName(info.activityInfo.packageName, info.activityInfo.name).flattenToString();
            if (seen.add(key)) entries.add(new AppEntry(info.loadLabel(getPackageManager()).toString(), key));
        }
        entries.sort(Comparator.comparing(AppEntry::label, String.CASE_INSENSITIVE_ORDER)); return entries;
    }
    private Set<String> favorites() { return new HashSet<>(prefs.getStringSet("favorites", Set.of())); }
    private void launch(AppEntry app) {
        try { startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setComponent(ComponentName.unflattenFromString(app.component)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)); }
        catch (Exception e) { toast("This app is no longer available."); }
    }
    private void toggle(AppEntry app) {
        Set<String> pinned = favorites(); if (!pinned.remove(app.component)) pinned.add(app.component);
        prefs.edit().putStringSet("favorites", pinned).apply(); if (page.equals("home")) home(); else allApps();
    }
    private TextView appRow(AppEntry app, boolean pinned) {
        TextView view = text(app.label + (pinned ? "  ·" : ""), 27, foreground); view.setMinHeight(dp(58));
        view.setOnClickListener(v -> launch(app)); view.setOnLongClickListener(v -> {
            new AlertDialog.Builder(this).setTitle(app.label).setItems(new String[]{pinned ? "Remove from home" : "Add to home", "App info"}, (dialog, which) -> {
                if (which == 0) toggle(app); else startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + ComponentName.unflattenFromString(app.component).getPackageName())));
            }).show(); return true;
        }); return view;
    }
    private void home() {
        screen("home");
        TextClock clock = new TextClock(this); clock.setFormat12Hour("h:mm"); clock.setFormat24Hour("HH:mm"); clock.setTextSize(54); clock.setTextColor(foreground); clock.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL)); root.addView(clock);
        root.addView(text(new SimpleDateFormat("EEEE, d MMMM", Locale.getDefault()).format(new Date()), 16, muted));
        ScrollView scroll = new ScrollView(this); LinearLayout list = new LinearLayout(this); list.setOrientation(LinearLayout.VERTICAL); list.setPadding(0, dp(32), 0, 0); scroll.addView(list);
        Set<String> pinned = favorites(); for (AppEntry app : apps()) if (pinned.contains(app.component)) list.addView(appRow(app, true));
        if (list.getChildCount() == 0) { list.addView(text("A little room to think.", 26, foreground)); list.addView(text("Find an app below. Hold its name to keep it here.", 16, muted)); }
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout actions = new LinearLayout(this); actions.setGravity(Gravity.CENTER_VERTICAL);
        actions.addView(button("Apps", this::allApps)); actions.addView(button("Settings", this::settings));
        View space = new View(this); actions.addView(space, new LinearLayout.LayoutParams(0, 1, 1));
        Button assistant = button("✦", this::chat); assistant.setTextSize(28); assistant.setContentDescription("Open assistant");
        GradientDrawable circle = new GradientDrawable(); circle.setColor(accent); circle.setCornerRadius(dp(32)); assistant.setBackground(circle); assistant.setTextColor(background);
        actions.addView(assistant, new LinearLayout.LayoutParams(dp(60), dp(60))); root.addView(actions);
    }
    private void allApps() {
        screen("apps"); heading("Apps", this::home); EditText search = field("Find an app"); search.setSingleLine(true); root.addView(search);
        ScrollView scroll = new ScrollView(this); LinearLayout list = new LinearLayout(this); list.setOrientation(LinearLayout.VERTICAL); scroll.addView(list); root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        List<AppEntry> entries = apps(); Set<String> pinned = favorites();
        java.util.function.Consumer<String> render = filter -> {
            list.removeAllViews(); for (AppEntry app : entries) if (app.label.toLowerCase(Locale.ROOT).contains(filter.toLowerCase(Locale.ROOT))) list.addView(appRow(app, pinned.contains(app.component)));
            if (list.getChildCount() == 0) list.addView(text("No matching apps.", 18, muted));
        }; render.accept(""); search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s,int start,int count,int after) {} public void onTextChanged(CharSequence s,int start,int before,int count) { render.accept(s.toString()); } public void afterTextChanged(Editable e) {}
        });
    }
    private Api api() throws Exception { return new Api(prefs.getString("url", ""), Secrets.read(this)); }
    private void settings() {
        screen("settings"); heading("Settings", this::home);
        ScrollView scroll = new ScrollView(this); LinearLayout content = new LinearLayout(this); content.setOrientation(LinearLayout.VERTICAL); scroll.addView(content); root.addView(scroll);
        content.addView(button("Make Still your home", () -> {
            RoleManager manager = getSystemService(RoleManager.class);
            if (manager.isRoleAvailable(RoleManager.ROLE_HOME)) startActivityForResult(manager.createRequestRoleIntent(RoleManager.ROLE_HOME), 1);
            else startActivity(new Intent(Settings.ACTION_HOME_SETTINGS));
        }));
        content.addView(text("Companion on your Mac", 22, foreground));
        EditText url = field("https://your-mac.ts.net:8444"); url.setSingleLine(true); url.setInputType(17); url.setText(prefs.getString("url", "")); content.addView(url);
        EditText token = field("Pairing token (leave blank to keep)"); token.setSingleLine(true); token.setInputType(129); content.addView(token);
        content.addView(button("Save connection", () -> {
            if (busy) { toast("Wait for the current answer before changing connection."); return; }
            try { String secret = token.getText().toString().trim(); if (secret.isEmpty()) secret = Secrets.read(this);
                Api checked = new Api(url.getText().toString(), secret); Secrets.save(this, secret); prefs.edit().putString("url", checked.base).apply(); token.setText(""); toast("Connection saved.");
            } catch (Exception e) { toast(e.getMessage()); }
        }));
        content.addView(button("Test connection", () -> task(() -> { api().request("/v1/health", null); return "Connected to your Mac."; })));
        content.addView(text("Keep Tailscale connected on both devices. Queries run through Codex on your Mac. Your Codex provider processes the conversation.", 15, muted));
        content.addView(button("Check for update", this::checkUpdate));
        content.addView(button("Android settings", () -> startActivity(new Intent(Settings.ACTION_SETTINGS))));
        content.addView(text("Still " + BuildConfig.VERSION_NAME + "\nHold an app name to pin or unpin it. Assistant is the bottom-right action.", 15, muted));
    }
    private void chat() {
        screen("chat"); heading("Assistant", this::home);
        root.addView(button("New conversation", () -> {
            new AlertDialog.Builder(this).setTitle("Clear this conversation?").setMessage("Messages on this phone will be cleared. Any running Mac query will finish in the background.")
                .setNegativeButton("Keep", null).setPositiveButton("Clear", (d,w) -> { busy = false; polling = false; pendingId = ""; history = new JSONArray(); draft = ""; input = null; persist(); chat(); }).show();
        }));
        chatScroll = new ScrollView(this); chatMessages = new LinearLayout(this); chatMessages.setOrientation(LinearLayout.VERTICAL); chatScroll.addView(chatMessages); root.addView(chatScroll, new LinearLayout.LayoutParams(-1, 0, 1));
        status = text(busy ? "Thinking on your Mac…" : "", 14, muted); root.addView(status);
        LinearLayout compose = new LinearLayout(this); compose.setGravity(Gravity.BOTTOM);
        input = field("Ask anything"); input.setMaxLines(5); input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(16000)}); input.setText(draft);
        compose.addView(input, new LinearLayout.LayoutParams(0, -2, 1)); send = button("Send", this::submit); send.setEnabled(!busy); compose.addView(send); root.addView(compose);
        redrawChat(); if (busy) poll();
    }
    private void redrawChat() {
        if (!page.equals("chat")) return; chatMessages.removeAllViews();
        if (history.length() == 0) { chatMessages.addView(text("What’s on your mind?", 26, foreground)); chatMessages.addView(text("A direct line to your assistant. No phone actions yet.", 16, muted)); }
        for (int i = 0; i < history.length(); i++) {
            JSONObject m = history.optJSONObject(i); chatMessages.addView(text(m.optString("role").equals("user") ? "YOU" : "STILL", 12, accent));
            TextView message = text(m.optString("content"), 19, foreground); message.setTextIsSelectable(true); chatMessages.addView(message);
        }
        chatScroll.post(() -> chatScroll.fullScroll(View.FOCUS_DOWN));
    }
    private void persist() { prefs.edit().putString("chat", history.toString()).putString("pending", pendingId).apply(); }
    private void submit() {
        if (busy) return;
        String prompt = input.getText().toString().trim(); if (prompt.isEmpty()) return;
        try { api(); } catch (Exception e) { toast("Set up your Mac connection in Settings first."); return; }
        try {
            history.put(new JSONObject().put("role", "user").put("content", prompt));
            // Retain complete user/assistant pairs and leave room for this answer.
            while (history.length() > 19 || history.toString().length() > 45000) {
                if (history.length() <= 1) break; history.remove(0); history.remove(0);
            }
            pendingId = UUID.randomUUID().toString(); busy = true; persist(); input.setText(""); draft = "";
            send.setEnabled(false); status.setText("Thinking on your Mac…"); redrawChat(); startRequest();
        } catch (Exception e) { fail(e.getMessage()); }
    }
    private void startRequest() {
        String id = pendingId; String messages = history.toString();
        worker.execute(() -> {
            try { api().request("/v1/jobs", new JSONObject().put("id", id).put("messages", new JSONArray(messages))); ui(this::poll); }
            catch (Exception e) { ui(() -> { if (id.equals(pendingId)) connectionFailure(e.getMessage()); }); }
        });
    }
    private void connectionFailure(String error) {
        // Keep the ID for an idempotent retry if the server accepted the request before disconnection.
        if (!page.equals("chat")) { toast(error); return; }
        status.setText(error); send.setEnabled(true); send.setText("Retry"); send.setOnClickListener(v -> { send.setEnabled(false); status.setText("Reconnecting…"); startRequest(); });
    }
    private void poll() {
        if (!busy || polling || destroyed) return; polling = true; String id = pendingId;
        worker.execute(() -> {
            try {
                JSONObject result = api().request("/v1/jobs/" + id, null);
                ui(() -> {
                    polling = false; if (!id.equals(pendingId)) return;
                    if (result.optString("status").equals("done")) {
                        try { history.put(new JSONObject().put("role", "assistant").put("content", result.getString("answer"))); } catch (Exception ignored) {}
                        busy = false; pendingId = ""; persist(); if (page.equals("chat")) chat();
                    } else if (result.optString("status").equals("failed")) fail(result.optString("error"));
                    else handler.postDelayed(this::poll, 1200);
                });
            } catch (Exception e) { ui(() -> { polling = false; if (id.equals(pendingId)) connectionFailure(e.getMessage()); }); }
        });
    }
    private void fail(String error) {
        if (history.length() > 0 && history.optJSONObject(history.length()-1).optString("role").equals("user")) {
            draft = history.optJSONObject(history.length()-1).optString("content"); history.remove(history.length()-1);
        }
        busy = false; pendingId = ""; persist(); if (page.equals("chat")) { input = null; chat(); status.setText(error); } else toast(error);
    }
    private void checkUpdate() {
        task(() -> {
            Api client = api(); JSONObject release = client.request("/v1/update", null);
            if (release.getLong("versionCode") <= BuildConfig.VERSION_CODE) return "You’re up to date.";
            if (!getPackageName().equals(release.getString("applicationId"))) return "This update is for the release app. Install the release APK first.";
            ui(() -> new AlertDialog.Builder(this).setTitle("Update to " + release.optString("versionName"))
                .setMessage("Download from your Mac and open Android’s installer?").setNegativeButton("Later", null).setPositiveButton("Download", (d,w) -> {
                    if (!getPackageManager().canRequestPackageInstalls()) {
                        toast("Allow updates from Still, then check again."); startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:"+getPackageName()))); return;
                    }
                    task(() -> { Updater.install(this, client, release); return "Update ready. Follow Android’s installation prompt."; });
                }).show()); return "Update available.";
        });
    }
    private interface Work { String run() throws Exception; }
    private void task(Work task) { worker.execute(() -> { try { String message = task.run(); ui(() -> toast(message)); } catch (Exception e) { ui(() -> toast(e.getMessage())); } }); }
    private void ui(Runnable action) { handler.post(() -> { if (!destroyed) action.run(); }); }
    private void toast(String value) { Toast.makeText(this, value == null ? "Connection failed. Check Tailscale and the Mac service." : value, Toast.LENGTH_LONG).show(); }
    @Override protected void onNewIntent(Intent intent) { super.onNewIntent(intent); home(); }
    @Override protected void onDestroy() { destroyed = true; handler.removeCallbacksAndMessages(null); worker.shutdownNow(); super.onDestroy(); }
}
