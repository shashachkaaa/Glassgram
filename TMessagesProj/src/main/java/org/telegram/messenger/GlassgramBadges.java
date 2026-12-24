package org.telegram.messenger;

import android.os.SystemClock;
import android.content.Context;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.drawable.Drawable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.util.AtomicFile;
import android.util.LongSparseArray;

import androidx.core.content.ContextCompat;

import org.json.JSONObject;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.GlassgramBadgeDrawable;
import org.telegram.ui.Components.GlassgramBadgeSpan;
import org.telegram.ui.Components.CombinedDrawable;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;

/** Public cosmetics shared by all accounts, with a persistent conditional GET cache. */
public final class GlassgramBadges {
    public static final String API_URL = GlassgramApi.BASE_URL + "/cosmetics";
    private static final long REFRESH_INTERVAL = 60_000L;
    private static final String CACHE_FILE = "glassgram_badges.json";

    public static final class Badge {
        public final String id;
        public final String icon;
        public final HashMap<String, String> texts;
        /** For supporters' badges: the bot that takes donations; tapping the badge explains how to get one. */
        public final String donateBot;

        Badge(String id, String icon, HashMap<String, String> texts, String donateBot) {
            this.id = id;
            this.icon = icon;
            this.texts = texts;
            this.donateBot = donateBot;
        }

        /** The same badge with the description given to one peer, when it has its own. */
        Badge withTexts(HashMap<String, String> peerTexts) {
            return peerTexts == null || peerTexts.isEmpty() ? this : new Badge(id, icon, peerTexts, donateBot);
        }

        /** The text shown when the badge is tapped, in the app language when the API has it. */
        public String getText() {
            String lang = LocaleController.getInstance().getCurrentLocaleInfo() != null
                    ? LocaleController.getInstance().getCurrentLocaleInfo().getLangCode() : Locale.getDefault().getLanguage();
            if (lang != null) {
                String text = texts.get(lang.toLowerCase(Locale.ROOT));
                if (text == null && lang.length() > 2) {
                    text = texts.get(lang.substring(0, 2).toLowerCase(Locale.ROOT));
                }
                if (text != null) {
                    return text;
                }
            }
            String text = texts.get("en");
            if (text == null && !texts.isEmpty()) {
                text = texts.values().iterator().next();
            }
            return text;
        }

        public int getIconResId() {
            switch (icon == null ? "" : icon) {
                case "check":
                    return R.drawable.glassgram_badge_check;
                case "star":
                    return R.drawable.glassgram_badge_star;
                case "heart":
                    return R.drawable.glassgram_badge_heart;
                case "bolt":
                    return R.drawable.glassgram_badge_bolt;
                case "crown":
                    return R.drawable.glassgram_badge_crown;
                case "code":
                    return R.drawable.glassgram_badge_code;
                case "shield":
                    return R.drawable.glassgram_badge_shield;
                case "tester":
                    return R.drawable.glassgram_badge_tester;
                case "supporter":
                    return R.drawable.glassgram_badge_supporter;
                // Pictures, drawn in their own colors in the rosette (see GlassgramBadgeDrawable)
                case "peter":
                    return R.drawable.glassgram_badge_peter;
                case "arrow":
                default:
                    return R.drawable.glassgram_badge_arrow;
            }
        }

        /** The badge drawn still at sizePx for bulletins, in the theme's verified colors. */
        public Drawable createDrawable(Context context, int sizePx) {
            if (GlassgramBadgeDrawable.isPicture(getIconResId())) {
                // A picture keeps its colors and is cut to the rosette
                final GlassgramBadgeDrawable drawable = new GlassgramBadgeDrawable(getIconResId(), sizePx);
                drawable.setColor(Theme.getColor(Theme.key_chats_verifiedBackground));
                drawable.setBounds(0, 0, sizePx, sizePx);
                return drawable;
            }
            Drawable shape = ContextCompat.getDrawable(context, R.drawable.glassgram_badge_shape).mutate();
            shape.setColorFilter(new PorterDuffColorFilter(Theme.getColor(Theme.key_chats_verifiedBackground), PorterDuff.Mode.SRC_IN));
            Drawable glyph = ContextCompat.getDrawable(context, getIconResId()).mutate();
            glyph.setColorFilter(new PorterDuffColorFilter(Theme.getColor(Theme.key_chats_verifiedCheck), PorterDuff.Mode.SRC_IN));
            CombinedDrawable drawable = new CombinedDrawable(shape, glyph);
            drawable.setCustomSize(sizePx, sizePx);
            drawable.setIconSize(sizePx, sizePx);
            drawable.setBounds(0, 0, sizePx, sizePx);
            return drawable;
        }
    }

    private static volatile HashMap<Long, Badge> byPeer = new HashMap<>();
    private static volatile HashMap<String, Badge> byUsername = new HashMap<>();
    // glassGram: the winter decorations bought in the bot or given by the team (GlassgramWinter): a
    // user's id to their decorations (PERK_*, as bits)
    public static final int PERK_GARLAND = 1, PERK_WINTER_PROFILE = 2, PERK_TESTER_DUCK = 4;
    // Queried on every avatar draw. Publish an immutable snapshot with primitive dialog IDs.
    private static volatile LongSparseArray<Integer> perks = new LongSparseArray<>();
    private static volatile HashMap<Long, List<GlassgramProfileGift>> profileGifts = new HashMap<>();
    private static volatile HashMap<Long, GlassgramUsernameBubbles> usernameBubbles = new HashMap<>();

    // Owned by globalQueue. Discard reads started before a gift or color change.
    private static long generation;
    private static String etag;
    private static long retryAfter;
    private static final Runnable revalidate = () -> refresh(true);

    private static void invalidateSnapshot() {
        generation++;
        appliedJson = etag = null;
        Utilities.globalQueue.cancelRunnable(revalidate);
        Utilities.globalQueue.postRunnable(revalidate, 500);
    }

    public static GlassgramUsernameBubbles getUsernameBubbles(long userId) {
        return usernameBubbles.getOrDefault(userId, GlassgramUsernameBubbles.DEFAULT);
    }

    public static void applyUsernameBubbleResponse(long userId, JSONObject response) {
        final JSONObject settings = response.optJSONObject("settings");
        if (userId <= 0 || settings == null) return;
        final GlassgramUsernameBubbles updated = GlassgramUsernameBubbles.parse(settings);
        Utilities.globalQueue.postRunnable(() -> {
            final GlassgramUsernameBubbles current = getUsernameBubbles(userId);
            if (updated.revision < current.revision || updated.equals(current)) return;
            final HashMap<Long, GlassgramUsernameBubbles> snapshot = new HashMap<>(usernameBubbles);
            snapshot.put(userId, updated);
            usernameBubbles = snapshot;
            invalidateSnapshot();
            notifyInterfaces();
        });
    }

    public enum GiftSetting { PIN, BACKGROUND }

    public static final class PendingGiftEdit {
        private final long userId;
        private final Utilities.Callback<ArrayList<GlassgramProfileGift>> change;

        private PendingGiftEdit(long userId, Utilities.Callback<ArrayList<GlassgramProfileGift>> change) {
            this.userId = userId;
            this.change = change;
        }
    }

    private static void applyGiftSetting(ArrayList<GlassgramProfileGift> gifts, String giftId, GiftSetting setting, boolean enabled) {
        for (int i = 0; i < gifts.size(); i++) {
            GlassgramProfileGift gift = gifts.get(i);
            if (!gift.id.equals(giftId)) continue;
            if (setting == GiftSetting.PIN) {
                if (gift.pinned == enabled) return;
                gifts.remove(i);
                gifts.add(GlassgramProfileGift.countPinned(gifts), gift.withPinned(enabled));
                GlassgramProfileGift.updateTailSlot(gifts, false);
            } else {
                gifts.set(i, gift.withBackground(enabled));
                if (enabled) {
                    for (int j = 0; j < gifts.size(); j++) {
                        GlassgramProfileGift other = gifts.get(j);
                        if (j != i && other.background) gifts.set(j, other.withBackground(false));
                    }
                }
            }
            return;
        }
    }

    // Edits are submitted to the gift HTTP queue in tap order. Keep newer taps visible
    // when an older request completes or fails.
    private static final HashMap<Long, List<PendingGiftEdit>> pendingGiftEdits = new HashMap<>();

    public static PendingGiftEdit beginProfileGiftEdit(long userId, String giftId, GiftSetting setting, boolean enabled) {
        return beginProfileGiftEdit(userId, gifts -> applyGiftSetting(gifts, giftId, setting, enabled));
    }

    public static PendingGiftEdit beginProfileGiftReorder(long userId, List<String> order, String moveToEnd) {
        return beginProfileGiftEdit(userId, gifts -> GlassgramProfileGift.applyOrder(gifts, order, moveToEnd));
    }

    private static PendingGiftEdit beginProfileGiftEdit(long userId, Utilities.Callback<ArrayList<GlassgramProfileGift>> change) {
        PendingGiftEdit edit = new PendingGiftEdit(userId, change);
        synchronized (pendingGiftEdits) {
            pendingGiftEdits.computeIfAbsent(userId, ignored -> new ArrayList<>()).add(edit);
        }
        notifyInterfaces();
        return edit;
    }

    public static void finishProfileGiftEdit(PendingGiftEdit edit, JSONObject response) {
        Utilities.globalQueue.postRunnable(() -> {
            org.json.JSONArray gifts = response == null ? null : response.optJSONArray("gifts");
            boolean changed;
            synchronized (pendingGiftEdits) {
                List<GlassgramProfileGift> before = getProfileGifts(edit.userId);
                if (gifts != null) storeProfileGiftSnapshot(edit.userId, GlassgramProfileGift.parse(gifts));
                List<PendingGiftEdit> pending = pendingGiftEdits.get(edit.userId);
                pending.remove(edit);
                if (pending.isEmpty()) pendingGiftEdits.remove(edit.userId);
                changed = !before.equals(getProfileGifts(edit.userId));
            }
            if (changed) notifyInterfaces();
            invalidateSnapshot();
        });
    }

    public static void applyProfileGiftResponse(long userId, JSONObject response) {
        org.json.JSONArray gifts = response.optJSONArray("gifts");
        if (userId <= 0) return;
        if (gifts == null) {
            Utilities.globalQueue.postRunnable(GlassgramBadges::invalidateSnapshot);
            return;
        }
        final List<GlassgramProfileGift> snapshot = GlassgramProfileGift.parse(gifts);
        Utilities.globalQueue.postRunnable(() -> {
            if (storeProfileGiftSnapshot(userId, snapshot)) notifyInterfaces();
            invalidateSnapshot();
        });
    }

    private static boolean storeProfileGiftSnapshot(long userId, List<GlassgramProfileGift> snapshot) {
        if (snapshot.equals(getConfirmedProfileGifts(userId))) return false;
        HashMap<Long, List<GlassgramProfileGift>> updated = new HashMap<>(profileGifts);
        putProfileGifts(updated, userId, snapshot);
        profileGifts = updated;
        return true;
    }

    private static void putProfileGifts(HashMap<Long, List<GlassgramProfileGift>> map, long userId,
                                        List<GlassgramProfileGift> gifts) {
        if (gifts.isEmpty()) {
            map.remove(userId);
        } else {
            map.put(userId, gifts);
        }
    }


    private static List<GlassgramProfileGift> getConfirmedProfileGifts(long userId) {
        List<GlassgramProfileGift> gifts = profileGifts.get(userId);
        return gifts == null ? Collections.emptyList() : gifts;
    }

    public static List<GlassgramProfileGift> getProfileGifts(long userId) {
        synchronized (pendingGiftEdits) {
            List<GlassgramProfileGift> gifts = getConfirmedProfileGifts(userId);
            List<PendingGiftEdit> pending = pendingGiftEdits.get(userId);
            if (pending == null) return gifts;
            ArrayList<GlassgramProfileGift> visible = new ArrayList<>(gifts);
            for (PendingGiftEdit edit : pending) edit.change.run(visible);
            return Collections.unmodifiableList(visible);
        }
    }

    public static boolean hasProfileGifts(long userId) {
        return profileGifts.containsKey(userId);
    }

    public static GlassgramProfileGift getProfileBackground(long userId) {
        for (GlassgramProfileGift gift : getProfileGifts(userId)) {
            if (gift.background) return gift;
        }
        return null;
    }

    // The bot that sells them and takes donations (a supporter badge's donate_bot)
    private static volatile String shopBot;
    public static final String DEFAULT_SHOP_BOT = "glassGramBot";
    private static boolean loadedCache;
    private static long lastFetch = -REFRESH_INTERVAL;
    private static boolean fetching;
    private static boolean refreshPending;
    private static String appliedJson;

    private GlassgramBadges() {
    }

    public static void init() {
        Utilities.globalQueue.postRunnable(() -> {
            if (!loadedCache) {
                loadedCache = true;
                readCache();
            }
            refresh(false);
        });
    }

    public static void refresh(boolean force) {
        Utilities.globalQueue.postRunnable(() -> {
            long now = SystemClock.elapsedRealtime();
            if (now < retryAfter) return;
            if (fetching) {
                refreshPending |= force;
                return;
            }
            if (!force && now - lastFetch < REFRESH_INTERVAL) {
                return;
            }
            fetching = true;
            lastFetch = now;
            final long requestGeneration = generation;
            final String validator = etag;
            Utilities.externalNetworkQueue.postRunnable(() -> {
                Snapshot result = download(validator, force);
                Utilities.globalQueue.postRunnable(() -> {
                    fetching = false;
                    if (result == Snapshot.BACK_OFF) {
                        retryAfter = SystemClock.elapsedRealtime() + REFRESH_INTERVAL;
                    } else if (result != null && requestGeneration == generation
                            && (!result.json.equals(appliedJson) || !TextUtils.equals(result.tag, etag))
                            && apply(result.json, false)) {
                        etag = result.tag;
                        writeCache(result);
                    }
                    if (refreshPending) {
                        refreshPending = false;
                        refresh(true);
                    }
                });
            });
        });
    }

    private static File cacheFile() {
        return new File(ApplicationLoader.applicationContext.getFilesDir(), CACHE_FILE);
    }

    private static boolean apply(String json, boolean legacy) {
        if (json.equals(appliedJson)) {
            return true;
        }
        try {
            JSONObject root = new JSONObject(json);
            if (root.optJSONObject("badges") == null) return false;
            if (!legacy && (root.optInt("version", -1) != 1
                    || root.optJSONObject("peers") == null || root.optJSONObject("usernames") == null
                    || root.optJSONObject("perks") == null || root.optJSONObject("profile_gifts") == null
                    || root.optJSONObject("username_bubbles") == null)) return false;
            HashMap<String, Badge> badges = new HashMap<>();
            JSONObject badgesJson = root.optJSONObject("badges");
            if (badgesJson != null) {
                for (Iterator<String> it = badgesJson.keys(); it.hasNext(); ) {
                    String id = it.next();
                    JSONObject b = badgesJson.optJSONObject(id);
                    if (b == null) {
                        continue;
                    }
                    HashMap<String, String> texts = parseTexts(b.opt("text"));
                    String donateBot = b.isNull("donate_bot") ? "" : b.optString("donate_bot").trim();
                    if (donateBot.startsWith("@")) {
                        donateBot = donateBot.substring(1);
                    }
                    badges.put(id, new Badge(id, b.optString("icon", "arrow"), texts, donateBot.isEmpty() ? null : donateBot));
                }
            }
            HashMap<Long, Badge> peers = new HashMap<>();
            JSONObject peersJson = root.optJSONObject("peers");
            if (peersJson != null) {
                for (Iterator<String> it = peersJson.keys(); it.hasNext(); ) {
                    String key = it.next();
                    Badge badge = resolve(badges, peersJson.opt(key));
                    Long dialogId = parseDialogId(key);
                    if (badge != null && dialogId != null) {
                        peers.put(dialogId, badge);
                    }
                }
            }
            HashMap<String, Badge> usernames = new HashMap<>();
            JSONObject usernamesJson = root.optJSONObject("usernames");
            if (usernamesJson != null) {
                for (Iterator<String> it = usernamesJson.keys(); it.hasNext(); ) {
                    String key = it.next();
                    Badge badge = resolve(badges, usernamesJson.opt(key));
                    if (badge != null) {
                        usernames.put(normalizeUsername(key), badge);
                    }
                }
            }
            // "perks": {"<user id>": ["garland", "winter_profile"]}, the winter decorations
            LongSparseArray<Integer> perksByUser = new LongSparseArray<>();
            JSONObject perksJson = root.optJSONObject("perks");
            if (perksJson != null) {
                for (Iterator<String> it = perksJson.keys(); it.hasNext(); ) {
                    String key = it.next();
                    Long userId = parseDialogId(key);
                    Object value = perksJson.opt(key);
                    int bits = 0;
                    if (value instanceof org.json.JSONArray) {
                        for (int i = 0; i < ((org.json.JSONArray) value).length(); i++) {
                            bits |= perkBit(((org.json.JSONArray) value).optString(i));
                        }
                    } else if (value instanceof String) {
                        bits = perkBit((String) value);
                    }
                    if (userId != null && userId > 0 && bits != 0) {
                        perksByUser.put(userId, bits);
                    }
                }
            }
            HashMap<Long, List<GlassgramProfileGift>> giftsByUser = new HashMap<>();
            JSONObject giftJson = root.optJSONObject("profile_gifts");
            if (giftJson != null) {
                for (Iterator<String> it = giftJson.keys(); it.hasNext();) {
                    String key = it.next();
                    Long userId = parseDialogId(key);
                    List<GlassgramProfileGift> gifts = GlassgramProfileGift.parse(giftJson.optJSONArray(key));
                    if (userId != null && userId > 0 && !gifts.isEmpty()) giftsByUser.put(userId, gifts);
                }
            }
            // The API already includes migrated duck gifts in display order.
            for (int i = 0; legacy && i < perksByUser.size(); i++) {
                if ((perksByUser.valueAt(i) & PERK_TESTER_DUCK) == 0) continue;
                long userId = perksByUser.keyAt(i);
                List<GlassgramProfileGift> gifts = giftsByUser.get(userId);
                if (gifts == null) {
                    giftsByUser.put(userId, Collections.singletonList(GlassgramProfileGift.LEGACY_DUCK));
                } else if (gifts.stream().noneMatch(GlassgramProfileGift::isDuck)) {
                    ArrayList<GlassgramProfileGift> merged = new ArrayList<>(gifts);
                    merged.add(GlassgramProfileGift.countPinned(merged), GlassgramProfileGift.LEGACY_DUCK);
                    giftsByUser.put(userId, Collections.unmodifiableList(merged));
                }
            }
            String bot = null;
            for (Badge badge : badges.values()) {
                if (badge.donateBot != null) {
                    bot = badge.donateBot;
                    break;
                }
            }
            final HashMap<Long, GlassgramUsernameBubbles> bubblesByUser = new HashMap<>();
            final JSONObject bubblesJson = root.optJSONObject("username_bubbles");
            if (bubblesJson != null) {
                for (Iterator<String> keys = bubblesJson.keys(); keys.hasNext();) {
                    final String key = keys.next();
                    final Long userId = parseDialogId(key);
                    final JSONObject settings = bubblesJson.optJSONObject(key);
                    if (userId != null && userId > 0 && settings != null) {
                        bubblesByUser.put(userId, GlassgramUsernameBubbles.parse(settings));
                    }
                }
            }
            byPeer = peers;
            byUsername = usernames;
            perks = perksByUser;
            profileGifts = giftsByUser;
            usernameBubbles = bubblesByUser;
            shopBot = bot;
            appliedJson = json;
            notifyInterfaces();
            return true;
        } catch (Exception e) {
            FileLog.e(e);
            return false;
        }
    }

    private static void notifyInterfaces() {
        AndroidUtilities.runOnUIThread(() -> {
            for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
                if (UserConfig.getInstance(a).isClientActivated()) {
                    NotificationCenter.getInstance(a).postNotificationName(NotificationCenter.updateInterfaces,
                            MessagesController.UPDATE_MASK_NAME | MessagesController.UPDATE_MASK_CHAT_NAME);
                }
            }
        });
    }

    /** Texts per language from {"en": "...", "ru": "..."} or a plain string. */
    private static HashMap<String, String> parseTexts(Object text) {
        HashMap<String, String> texts = new HashMap<>();
        if (text instanceof JSONObject) {
            JSONObject textJson = (JSONObject) text;
            for (Iterator<String> langs = textJson.keys(); langs.hasNext(); ) {
                String lang = langs.next();
                Object value = textJson.opt(lang);
                if (value instanceof String && !((String) value).trim().isEmpty()) {
                    texts.put(lang.toLowerCase(Locale.ROOT), (String) value);
                }
            }
        } else if (text instanceof String && !((String) text).trim().isEmpty()) {
            texts.put("en", (String) text);
        }
        return texts;
    }

    /** A peer's badge: "badge id", or {"badge": "badge id", "text": its own description}. */
    private static Badge resolve(HashMap<String, Badge> badges, Object value) {
        if (value instanceof String) {
            return badges.get(value);
        } else if (value instanceof JSONObject) {
            JSONObject entry = (JSONObject) value;
            Badge badge = badges.get(entry.optString("badge"));
            return badge != null ? badge.withTexts(parseTexts(entry.opt("text"))) : null;
        }
        return null;
    }

    /** Telegram dialog id for an id written either the app way or the Bot API way (-100…). */
    private static Long parseDialogId(String key) {
        try {
            String trimmed = key.trim();
            if (trimmed.startsWith("-100") && trimmed.length() > 4) {
                return -Long.parseLong(trimmed.substring(4));
            }
            return Long.parseLong(trimmed);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String normalizeUsername(String username) {
        String result = username.trim();
        if (result.startsWith("@")) {
            result = result.substring(1);
        }
        return result.toLowerCase(Locale.ROOT);
    }

    public static Badge get(TLObject peer) {
        if (peer instanceof TLRPC.User) {
            TLRPC.User user = (TLRPC.User) peer;
            Badge badge = byPeer.get(user.id);
            return badge != null ? badge : byUsernames(UserObject.getPublicUsername(user));
        } else if (peer instanceof TLRPC.Chat) {
            TLRPC.Chat chat = (TLRPC.Chat) peer;
            Badge badge = byPeer.get(-chat.id);
            return badge != null ? badge : byUsernames(ChatObject.getPublicUsername(chat));
        }
        return null;
    }

    public static Badge get(int account, long dialogId) {
        if (byPeer.isEmpty() && byUsername.isEmpty()) {
            return null;
        }
        if (DialogObject.isUserDialog(dialogId)) {
            TLRPC.User user = MessagesController.getInstance(account).getUser(dialogId);
            return user != null ? get(user) : byPeer.get(dialogId);
        } else if (DialogObject.isChatDialog(dialogId)) {
            TLRPC.Chat chat = MessagesController.getInstance(account).getChat(-dialogId);
            return chat != null ? get(chat) : byPeer.get(dialogId);
        }
        return null;
    }

    private static Badge byUsernames(String username) {
        if (TextUtils.isEmpty(username)) {
            return null;
        }
        return byUsername.get(normalizeUsername(username));
    }

    private static final java.util.WeakHashMap<org.telegram.ui.ActionBar.SimpleTextView, Object[]> shownBadges = new java.util.WeakHashMap<>();

    /** Shows the badge (or none) after the status of the name in view, reusing the drawable while the badge stays. */
    public static void applyTo(org.telegram.ui.ActionBar.SimpleTextView view, Badge badge) {
        if (view == null) {
            return;
        }
        Object[] shown = shownBadges.get(view);
        if (badge == null) {
            shownBadges.remove(view);
            view.setGlassgramBadge(null);
            return;
        }
        if (shown != null && shown[0] == badge) {
            view.setGlassgramBadge((org.telegram.ui.Components.GlassgramBadgeDrawable) shown[1]);
            return;
        }
        org.telegram.ui.Components.GlassgramBadgeDrawable drawable = new org.telegram.ui.Components.GlassgramBadgeDrawable(badge.getIconResId(), AndroidUtilities.dp(20));
        shownBadges.put(view, new Object[]{badge, drawable});
        view.setGlassgramBadge(drawable);
    }

    /** Shows what the badge means: its whole description, however many lines it takes. */
    public static void showDescription(org.telegram.ui.ActionBar.BaseFragment fragment, Badge badge) {
        if (fragment != null && badge != null && badge.donateBot != null) {
            // A supporter's badge tells how to support the project and get one too
            org.telegram.ui.GlassgramDonateSheet.show(fragment, badge);
            return;
        }
        if (fragment == null || badge == null || TextUtils.isEmpty(badge.getText()) || fragment.getContext() == null) {
            return;
        }
        android.content.Context context = fragment.getContext();
        String text = badge.getText();
        org.telegram.ui.Components.Bulletin.LottieLayout layout = new org.telegram.ui.Components.Bulletin.LottieLayout(context, fragment.getResourceProvider());
        layout.imageView.setImageDrawable(badge.createDrawable(context, AndroidUtilities.dp(28)));
        layout.textView.setSingleLine(false);
        layout.textView.setMaxLines(Integer.MAX_VALUE);
        layout.textView.setEllipsize(null);
        layout.textView.setText(text);
        org.telegram.ui.Components.Bulletin.make(fragment, layout, text.length() > 80 ? org.telegram.ui.Components.Bulletin.DURATION_PROLONG : org.telegram.ui.Components.Bulletin.DURATION_LONG).show();
    }

    private static int perkBit(String perk) {
        if ("garland".equals(perk)) {
            return PERK_GARLAND;
        }
        if ("winter_profile".equals(perk)) {
            return PERK_WINTER_PROFILE;
        }
        if ("tester_duck".equals(perk)) {
            return PERK_TESTER_DUCK;
        }
        return 0;
    }

    /** Whether a user has this profile decoration (PERK_*). */
    public static boolean hasPerk(long userId, int perk) {
        if (userId <= 0) {
            return false;
        }
        final Integer bits = perks.get(userId);
        return bits != null && (bits & perk) != 0;
    }

    /** All of a user's winter decorations, as bits; 0 for none. */
    public static int getPerks(long userId) {
        final Integer bits = userId > 0 ? perks.get(userId) : null;
        return bits != null ? bits : 0;
    }

    /** The bot that sells the winter decorations and takes donations, without @. */
    public static String getShopBot() {
        final String bot = shopBot;
        return bot != null ? bot : DEFAULT_SHOP_BOT;
    }

    /** The current account's own badge for the chats list header, unless turned off. */
    public static Badge getHeaderBadge(TLRPC.User self) {
        return GlassgramConfig.headerBadge && self != null ? get(self) : null;
    }

    /** The name followed by the peer's badge, when it has one. */
    public static CharSequence withBadge(CharSequence name, TLObject peer, int sizeDp) {
        return withBadge(name, get(peer), sizeDp);
    }

    public static CharSequence withBadge(CharSequence name, Badge badge, int sizeDp) {
        if (badge == null || name == null) {
            return name;
        }
        SpannableStringBuilder builder = new SpannableStringBuilder(name);
        builder.append(" \u00A0");
        GlassgramBadgeSpan span = new GlassgramBadgeSpan(badge.getIconResId(), AndroidUtilities.dp(sizeDp));
        builder.setSpan(span, builder.length() - 1, builder.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return builder;
    }

    private static final class Snapshot {
        static final Snapshot BACK_OFF = new Snapshot(null, null);
        final String json, tag;

        Snapshot(String json, String tag) {
            this.json = json;
            this.tag = tag;
        }
    }

    private static Snapshot download(String validator, boolean force) {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(API_URL).openConnection();
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(15000);
            connection.setReadTimeout(15000);
            connection.setUseCaches(false);
            connection.setRequestProperty("User-Agent", "Glassgram/" + BuildVars.BUILD_VERSION_STRING);
            connection.setRequestProperty("Accept", "application/json");
            if (validator != null) connection.setRequestProperty("If-None-Match", validator);
            if (force) connection.setRequestProperty("Cache-Control", "no-cache");
            int status = connection.getResponseCode();
            if (status == 304) return null; // No parsing, disk write or UI invalidation.
            if (status == 429 || status == 503) return Snapshot.BACK_OFF;
            if (status != 200) return null;
            try (InputStream in = connection.getInputStream()) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buffer = new byte[8192];
                int read;
                while ((read = in.read(buffer)) > 0) {
                    out.write(buffer, 0, read);
                    if (out.size() > 4 * 1024 * 1024) {
                        return null;
                    }
                }
                return new Snapshot(out.toString("UTF-8"), connection.getHeaderField("ETag"));
            }
        } catch (Exception e) {
            FileLog.e(e);
            return null;
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    private static void readCache() {
        try {
            String data = new String(new AtomicFile(cacheFile()).readFully(), StandardCharsets.UTF_8);
            if (!data.startsWith("ETag:")) {
                apply(data, true); // Previous versions stored the raw JSON.
                return;
            }
            int split = data.indexOf('\n');
            if (split >= 5 && apply(data.substring(split + 1), false)) {
                etag = split == 5 ? null : data.substring(5, split);
            }
        } catch (java.io.FileNotFoundException ignored) {
            // First launch.
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    private static void writeCache(Snapshot snapshot) {
        // Keep the validator and its exact response together across process death.
        AtomicFile file = new AtomicFile(cacheFile());
        FileOutputStream out = null;
        try {
            out = file.startWrite();
            String header = "ETag:" + (snapshot.tag == null ? "" : snapshot.tag) + "\n";
            out.write(header.getBytes(StandardCharsets.UTF_8));
            out.write(snapshot.json.getBytes(StandardCharsets.UTF_8));
            file.finishWrite(out);
        } catch (Exception e) {
            if (out != null) file.failWrite(out);
            FileLog.e(e);
        }
    }
}
