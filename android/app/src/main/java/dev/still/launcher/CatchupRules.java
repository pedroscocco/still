package dev.still.launcher;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Catch-up's rules (experiment "catchup", docs/notes/2026-11-23-notification-filter.md §1 and §3): which
 * notifications it ignores, which may never reach the model, and the label each gets without a model. Pure, so
 * every rule is unit-tested; {@link CatchupListener} turns a StatusBarNotification into a {@link Note}.
 */
final class CatchupRules {
    private CatchupRules() {}

    enum Label {
        NEEDS("Needs you"), LATER("For later"), NOISE("Noise");
        final String title;
        Label(String title) { this.title = title; }
        String id() { return name().toLowerCase(Locale.ROOT); }
        static Label of(String id) { for (Label l : values()) if (l.id().equalsIgnoreCase(id)) return l; return null; }
    }

    /** One chat message from a MessagingStyle notification. {@code sender} is null for Pedro's own messages. */
    record Message(String sender, String text, long at) {}

    /**
     * What Still reads from one notification. {@code category} is Notification.category (null when the app gave none);
     * {@code group} a group conversation; {@code messages} the MessagingStyle messages (empty otherwise), oldest first.
     */
    record Note(String key, String pkg, String app, long at, String category, boolean ongoing, boolean summary, boolean fullScreen,
                boolean callStyle, boolean ownProfile, String title, String text, String conversation, boolean group,
                List<Message> messages, List<String> actions) {
        /** What the chat or sender is called: the conversation's title, else the notification's title, else the app. */
        String who() { return nonEmpty(conversation) ? conversation : nonEmpty(title) ? title : app; }
        /** Every word it shows, for the code check and the content hash. */
        String words() {
            StringBuilder b = new StringBuilder();
            for (String s : new String[]{title, text, conversation}) if (nonEmpty(s)) b.append(s).append('\n');
            for (Message m : messages) { if (nonEmpty(m.sender)) b.append(m.sender).append(": "); if (nonEmpty(m.text)) b.append(m.text); b.append('\n'); }
            return b.toString();
        }
        /** The latest words: the last message ("Ana: Sunday?") or the text. */
        String latest() {
            if (!messages.isEmpty()) { Message m = messages.get(messages.size() - 1); return (isGroup() && nonEmpty(m.sender) ? m.sender + ": " : "") + (m.text == null ? "" : m.text); }
            return nonEmpty(text) ? text : nonEmpty(title) && nonEmpty(conversation) ? title : "";
        }
        /** A group chat: flagged so by the app, or more than one other person writing in it. */
        boolean isGroup() {
            if (group) return true;
            java.util.Set<String> senders = new java.util.HashSet<>(); for (Message m : messages) if (nonEmpty(m.sender)) senders.add(m.sender);
            return senders.size() > 1;
        }
        /** How many things it holds: its messages, or one. */
        int count() { return Math.max(1, messages.size()); }
    }

    // ---- Ignored: never shown, never counted, never sent ----

    /** Categories Catch-up leaves alone entirely (calls, alarms, timers, media, navigation, progress, system). */
    static final Set<String> IGNORED = Set.of("call", "alarm", "stopwatch", "transport", "navigation", "progress", "sys", "location_sharing", "workout");

    /** Why a notification is left out of Catch-up entirely, or null when it's read. {@code self} is Still's own package. */
    static String ignored(Note n, String self) {
        if (!n.ownProfile) return "other profile";
        if (n.pkg.equals(self) || n.pkg.startsWith(self + ".")) return "own";
        if (n.summary) return "summary"; // Chat apps post one per chat plus a summary; counting it too says "14" for three chats.
        if (n.ongoing) return "ongoing";
        if (n.fullScreen || n.callStyle) return "call";
        if (n.category != null && IGNORED.contains(n.category)) return n.category;
        if (n.pkg.equals("android") || n.pkg.equals("com.android.systemui")) return "system";
        return null;
    }

    // ---- Withheld: shown in Catch-up with its own words, never sent to the model ----

    /** Android 15+ replaces a one-time code's content with this for ordinary listeners. */
    static final String REDACTED = "sensitive notification content hidden";
    private static final Pattern DIGITS = Pattern.compile("(?<![\\d])\\d(?:[ -]?\\d){3,7}(?![\\d])");
    private static final Pattern CODE_WORDS = Pattern.compile(
        "\\b(code|codes|otp|one[- ]time|passcode|password|pin|verification|verify|2fa|two[- ]factor|security|authenticat\\w*|login|log in|sign[- ]in|"
        + "codigo|senha|verificacao|confirmacao|autenticacao|token|chave|acesso)\\b");
    private static final Pattern SIGN_IN = Pattern.compile(
        "\\b(is this you|was this you|are you trying to sign in|trying to sign in|new sign[- ]in|login attempt|sign[- ]in attempt|approve (the )?sign[- ]in|"
        + "e voce|foi voce|tentativa de (login|acesso)|novo acesso|aprovar (o )?acesso)\\b");

    /**
     * Why this may never reach the model, or null: the system redacted it, it looks like a code or a sign-in prompt
     * (English and Portuguese), or it comes from an app that's never read. When in doubt, it's withheld.
     */
    static String withheld(Note n) {
        if (neverRead(n.pkg, n.app)) return "never read";
        String words = fold(n.words());
        if (words.contains(REDACTED) || words.contains("content hidden")) return "redacted";
        for (String a : n.actions) { String f = fold(a); if (f.contains("copy") && (f.contains("code") || f.contains("codigo"))) return "code"; if (f.contains("copiar")) return "code"; }
        if (SIGN_IN.matcher(words).find()) return "sign-in";
        if (DIGITS.matcher(words).find()) {
            if (CODE_WORDS.matcher(words).find()) return "code";
            List<String> bodies = new ArrayList<>(); bodies.add(n.text); for (Message m : n.messages) bodies.add(m.text);
            for (String body : bodies) for (String line : fold(body).split("\n")) // A bare number in the words ("G-482913") is a code until shown otherwise.
                if (DIGITS.matcher(line).find() && DIGITS.matcher(line).replaceAll("").replaceAll("[^\\p{L}]", "").length() <= 3) return "code";
        }
        return null;
    }

    /** Authenticators, password managers, banks and wallets: chosen for nothing, read by nothing. */
    static final Set<String> NEVER_PACKAGES = Set.of(
        "com.google.android.apps.authenticator2", "com.azure.authenticator", "com.authy.authy", "org.fedorahosted.freeotp", "org.liberty.android.freeotpplus",
        "com.beemdevelopment.aegis", "com.okta.android.auth", "com.duosecurity.duomobile", "com.lastpass.authenticator", "com.yubico.yubioath",
        "com.agilebits.onepassword", "com.x8bit.bitwarden", "com.lastpass.lpandroid", "com.dashlane", "proton.android.pass", "com.kunzisoft.keepass.free", "keepass2android.keepass2android",
        "com.google.android.apps.walletnfcrel", "com.paypal.android.p2pmobile", "com.revolut.revolut", "com.transferwise.android", "de.number26.android", "com.monzo.android",
        "com.nu.production", "com.itau", "br.com.itau", "br.com.bb.android", "com.bradesco", "br.com.intermedium", "com.santander.app", "br.com.santander.way", "com.c6bank.app",
        "com.picpay", "com.mercadopago.wallet", "pt.cgd.caixadirecta", "pt.sibs.android.mbway", "wit.android.bcpBankingApp.millennium", "pt.bancobpi.mobile", "pt.novobanco.nbapp",
        "com.chase.sig.android", "com.wf.wellsfargomobile", "com.infonow.bofa", "com.usaa.mobile.android.usaa", "com.barclays.android.barclaysmobilebanking", "uk.co.hsbc.hsbcukmobilebanking");
    private static final Pattern NEVER_WORDS = Pattern.compile("(bank|banco|banking|authenticator|authy|otp|password|passwords|keepass|bitwarden|1password|wallet|carteira|nubank|itau|bradesco|santander|millennium|caixa|revolut)");

    /** Never read, whoever asks: by package, or by a word in its package or name. */
    static boolean neverRead(String pkg, String app) {
        if (pkg == null) return true;
        if (NEVER_PACKAGES.contains(pkg)) return true;
        return NEVER_WORDS.matcher(fold(pkg)).find() || (app != null && NEVER_WORDS.matcher(fold(app)).find());
    }

    // ---- The rule label ----

    static final Set<String> NOISE = Set.of("promo", "social", "recommendation", "service", "status");
    static final Set<String> NEEDS = Set.of("missed_call", "reminder", "event");

    /**
     * The label without a model: missed calls, reminders, events, direct messages and codes need you; group chats can
     * wait; promotions, social, recommendations, service and status are noise; anything else can wait.
     */
    static Label label(Note n) {
        if (n.category != null && NEEDS.contains(n.category)) return Label.NEEDS;
        if (n.category != null && NOISE.contains(n.category)) return Label.NOISE;
        boolean chat = "msg".equals(n.category) || !n.messages.isEmpty();
        if (chat) return n.isGroup() ? Label.LATER : Label.NEEDS;
        String w = withheld(n);
        if ("code".equals(w) || "sign-in".equals(w) || "redacted".equals(w)) return Label.NEEDS; // Codes have a clock on them.
        return Label.LATER;
    }

    /** Why, in a few words, for a rule label: shown only where there's nothing better (the notification's own words). */
    static String why(Note n, Label l) {
        if ("missed_call".equals(n.category)) return "Missed call";
        if ("reminder".equals(n.category)) return "Reminder";
        if ("event".equals(n.category)) return "Event";
        if (l == Label.NEEDS && !n.messages.isEmpty()) return "Message to you";
        return l.title;
    }

    // ---- For the model (section 3's limits) ----

    static final int TEXT_CHARS = 300, MESSAGES_PER_CHAT = 5, ITEMS_PER_BATCH = 20;

    /** The latest messages (at most {@link #MESSAGES_PER_CHAT}), each cut to {@link #TEXT_CHARS}. */
    static List<Message> forModel(Note n) {
        List<Message> out = new ArrayList<>();
        List<Message> src = n.messages.isEmpty() ? List.of(new Message(n.title, n.text, n.at)) : n.messages;
        for (Message m : src.subList(Math.max(0, src.size() - MESSAGES_PER_CHAT), src.size()))
            out.add(new Message(m.sender, clip(m.text == null ? "" : m.text, TEXT_CHARS), m.at));
        return out;
    }

    /** What's waiting, keyed by notification key: a re-post (a new message in a chat) replaces it and makes it the newest; a removal drops it. */
    static final class Shade<T> {
        private final java.util.LinkedHashMap<String, T> held = new java.util.LinkedHashMap<>();
        void post(String key, T value) { held.remove(key); held.put(key, value); }
        boolean remove(String key) { return held.remove(key) != null; }
        boolean removeIf(java.util.function.Predicate<T> which) { return held.values().removeIf(which); }
        void clear() { held.clear(); }
        int size() { return held.size(); }
        java.util.Collection<T> values() { return held.values(); }
        List<T> newestFirst() { List<T> out = new ArrayList<>(held.values()); java.util.Collections.reverse(out); return out; }
    }

    static String clip(String s, int max) { return s.length() <= max ? s : s.substring(0, max - 1) + "…"; }
    static boolean nonEmpty(String s) { return s != null && !s.isBlank(); }
    /** Lower case without accents, so "Código" and "codigo" match alike. */
    static String fold(String s) {
        if (s == null) return "";
        return Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}+", "").toLowerCase(Locale.ROOT);
    }
}
