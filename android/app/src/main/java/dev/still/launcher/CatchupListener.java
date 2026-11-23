package dev.still.launcher;

import android.app.Notification;
import android.app.Person;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.Parcelable;
import android.os.Process;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import java.util.ArrayList;
import java.util.List;

/**
 * Catch-up's eyes (experiment "catchup"): reads notifications as they're posted and removed, and hands them to
 * {@link CatchupStore}, which keeps them in memory only. It never cancels, snoozes, answers or posts anything.
 *
 * The component ships disabled and is enabled only while the experiment is on ({@link #enable}); Android binds it
 * only once the owner allows notification access. The manifest's default filter leaves ongoing notifications out.
 */
public final class CatchupListener extends NotificationListenerService {
    private static CatchupListener connected; // The bound instance, while connected (main thread).

    static ComponentName component(Context c) { return new ComponentName(c, CatchupListener.class); }

    /** On: the component exists for Android to bind (once access is allowed). Off: Android unbinds it and it stays dead. */
    static void enable(Context c, boolean on) {
        c.getPackageManager().setComponentEnabledSetting(component(c),
            on ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED : PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP);
        if (on && accessAllowed(c)) try { requestRebind(component(c)); } catch (Exception e) { Diagnostics.error("exp_catchup_rebind", e); }
    }
    static boolean accessAllowed(Context c) {
        return c.getSystemService(android.app.NotificationManager.class).isNotificationListenerAccessGranted(component(c));
    }
    /** Access allowed but not bound (after an update, say): ask Android to bind it again. */
    static void rebind(Context c) {
        if (connected == null && accessAllowed(c)) try { requestRebind(component(c)); Diagnostics.action("exp_catchup_listener", "rebind asked"); } catch (Exception e) { Diagnostics.error("exp_catchup_rebind", e); }
    }
    /** Reads the shade again (an app was chosen or dropped). */
    static void reload() { if (connected != null) connected.readAll(); }

    @Override public void onListenerConnected() {
        if (!getSharedPreferences("still", 0).getBoolean("experiment_catchup", false)) { // Off (data cleared, say) but still enabled: put itself away.
            Diagnostics.action("exp_catchup_listener", "off, unbinding"); enable(this, false); try { requestUnbind(); } catch (Exception ignored) {} return;
        }
        connected = this; CatchupStore.get(this).connected(true);
        readAll();
        Diagnostics.action("exp_catchup_listener", "connected");
    }
    @Override public void onListenerDisconnected() {
        if (connected == this) connected = null;
        CatchupStore.get(this).connected(false);
        Diagnostics.action("exp_catchup_listener", "disconnected");
    }
    @Override public void onDestroy() { if (connected == this) { connected = null; CatchupStore.get(this).connected(false); } super.onDestroy(); }

    @Override public void onNotificationPosted(StatusBarNotification sbn) { CatchupStore.get(this).posted(note(sbn), sbn.getNotification().contentIntent); }
    @Override public void onNotificationRemoved(StatusBarNotification sbn) { CatchupStore.get(this).removed(sbn.getKey()); }

    private void readAll() {
        List<CatchupStore.Posted> all = new ArrayList<>();
        StatusBarNotification[] active;
        try { active = getActiveNotifications(); } catch (Exception e) { Diagnostics.error("exp_catchup_read", e); return; }
        if (active != null) for (StatusBarNotification sbn : active) all.add(new CatchupStore.Posted(note(sbn), sbn.getNotification().contentIntent));
        CatchupStore.get(this).replaceAll(all);
    }

    /** What Still reads from one notification: who, what, and what kind; never pictures or contact details. */
    private CatchupRules.Note note(StatusBarNotification sbn) {
        Notification n = sbn.getNotification(); Bundle x = n.extras;
        String pkg = sbn.getPackageName(), app = CatchupStore.label(this, pkg);
        String tag = sbn.getTag();
        if (BuildConfig.DEBUG && "com.android.shell".equals(pkg) && tag != null && tag.contains("|")) app = tag.substring(0, tag.indexOf('|')); // Emulator tests: `cmd notification post` can only post as the shell, so the tag names a made-up app.
        List<CatchupRules.Message> messages = new ArrayList<>();
        Parcelable[] raw = x.getParcelableArray(Notification.EXTRA_MESSAGES, Parcelable.class);
        if (raw != null) for (Notification.MessagingStyle.Message m : Notification.MessagingStyle.Message.getMessagesFromBundleArray(raw)) {
            Person p = m.getSenderPerson(); CharSequence sender = p != null ? p.getName() : m.getSender();
            messages.add(new CatchupRules.Message(sender == null ? null : sender.toString(), m.getText() == null ? "" : m.getText().toString(), m.getTimestamp()));
        }
        String text = str(x.getCharSequence(Notification.EXTRA_BIG_TEXT));
        if (text == null) text = str(x.getCharSequence(Notification.EXTRA_TEXT));
        CharSequence[] lines = x.getCharSequenceArray(Notification.EXTRA_TEXT_LINES);
        if (text == null && lines != null && lines.length > 0) { StringBuilder b = new StringBuilder(); for (CharSequence l : lines) b.append(l).append('\n'); text = b.toString().trim(); }
        List<String> actions = new ArrayList<>();
        if (n.actions != null) for (Notification.Action a : n.actions) if (a.title != null) actions.add(a.title.toString());
        String template = x.getString(Notification.EXTRA_TEMPLATE, "");
        return new CatchupRules.Note(sbn.getKey(), pkg, app, sbn.getPostTime(), n.category,
            (n.flags & (Notification.FLAG_ONGOING_EVENT | Notification.FLAG_FOREGROUND_SERVICE)) != 0,
            (n.flags & Notification.FLAG_GROUP_SUMMARY) != 0, n.fullScreenIntent != null, template.endsWith("$CallStyle"),
            sbn.getUser().equals(Process.myUserHandle()),
            str(x.getCharSequence(Notification.EXTRA_TITLE)), text, str(x.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)),
            x.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION), messages, actions);
    }
    private static String str(CharSequence s) { return s == null || s.toString().isBlank() ? null : s.toString(); }
}
