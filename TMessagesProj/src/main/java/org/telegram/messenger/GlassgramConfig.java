package org.telegram.messenger;

import android.content.Context;
import android.content.SharedPreferences;

import org.telegram.utils.settings.SharedSettings;

/**
 * Glassgram's own preferences (Settings → Glassgram), read straight from static fields by the
 * code they change.
 */
public class GlassgramConfig {

    private static final String PREFS = "glassgram_config";

    // General
    public static boolean disableNumberRounding;
    public static boolean formatTimeWithSeconds;
    public static boolean relativeLastSeen;
    public static boolean hidePhoneNumber;
    public static int showId;
    public static boolean useYandexMaps;
    public static int downloadBoost;
    public static boolean uploadBoost;

    // Names and messages without "Zalgo" stacks of combining marks
    public static boolean filterZalgo;
    // Saved files go to Pictures/<saveFolder>, Download/<saveFolder>...; empty: glassGram
    public static String saveFolder = "";
    // The data center next to the id in profiles
    public static boolean showDc;

    public static final int SHOW_ID_OFF = 0, SHOW_ID_TELEGRAM_API = 1, SHOW_ID_BOT_API = 2;
    public static final int BOOST_OFF = 0, BOOST_FAST = 1, BOOST_ULTRA = 2;

    // Ghost mode: the master switch and what it covers
    public static volatile boolean ghostMode;
    public static volatile boolean ghostNoReadMessages = true;
    public static volatile boolean ghostNoReadStories = true;
    public static volatile boolean ghostNoOnline = true;
    public static volatile boolean ghostNoTyping = true;
    public static volatile boolean ghostAutoOffline = true;
    public static volatile boolean ghostReadOnInteract = true;
    /** Outgoing messages go as scheduled ones ~12 s ahead: the server sends them, so one is not seen online. */
    public static volatile boolean ghostScheduleMessages;
    /** Outgoing messages without sound: never, in ghost mode, always. */
    public static volatile int ghostSilentSend;
    public static final int SILENT_NEVER = 0, SILENT_IN_GHOST = 1, SILENT_ALWAYS = 2;
    /** Before someone's unread stories open, seen by them, ghost mode is offered. */
    public static volatile boolean ghostStoryAlert = true;

    public static boolean ghostSilent() {
        return ghostSilentSend == SILENT_ALWAYS || ghostSilentSend == SILENT_IN_GHOST && ghostMode;
    }

    /** Turns ghost mode on or off, offline at once when it hides being online. */
    public static void setGhostMode(boolean value) {
        ghostMode = value;
        putBoolean("ghostMode", value);
        if (value && ghostNoOnline) {
            for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
                if (UserConfig.getInstance(a).isClientActivated()) {
                    MessagesController.getInstance(a).glassgramGoOffline();
                }
            }
        }
    }

    public static boolean ghostNoReadMessages() { return ghostMode && ghostNoReadMessages; }
    public static boolean ghostNoReadStories() { return ghostMode && ghostNoReadStories; }
    public static boolean ghostNoOnline() { return ghostMode && ghostNoOnline; }
    public static boolean ghostNoTyping() { return ghostMode && ghostNoTyping; }
    public static boolean ghostAutoOffline() { return ghostMode && ghostAutoOffline; }
    public static boolean ghostScheduleMessages() { return ghostMode && ghostScheduleMessages; }

    // Appearance
    public static String titleText = "";
    public static boolean hideStories;
    public static boolean headerBadge = true;
    public static boolean hideHeaderCountdown;
    public static boolean glassHeader = true;
    /**
     * The glass chats list header laid out as on iOS: Edit on the left, the title in the middle,
     * proxy and stories in a capsule on the right with the new message button in the theme's color.
     */
    public static boolean iosChatsHeader = true;
    /** Menus, dialogs and sheets drawn as Liquid Glass (LiquidPanelDrawable), where the phone can. */
    public static boolean glassPanels = true;
    /** The message input split into glass pieces: attach circle, field, send circle (and the bots' menu). */
    public static boolean splitInput = true;
    /** Pages slide in over each other the whole width, like on iOS, instead of Android's short fade. */
    public static boolean iosTransitions = true;
    /** After every page slide, a bulletin with its frames: how many, and where their time went. */
    public static boolean frameStats;
    /**
     * The winter and New Year look (GlassgramWinter), on by itself in its days (the team's, or
     * December 10 to January 14): allowed at all, never set here, only a rule of the team
     * (GlassgramRemoteConfig) turns it off.
     */
    public static boolean holidayDecor = true;
    /** Local preference for falling and settled snow, independent of the other decorations. */
    public static boolean snowEnabled = true;
    /** glassGram's music player (ui/music) in place of Telegram's; its colors from the cover, its lyrics online. */
    public static boolean musicPlayer = true;
    public static boolean musicCoverColorsFull = true;
    public static boolean musicCoverColorsMini = true;
    public static boolean musicOnlineLyrics = true;
    // glassGram music player: the speed keeps the pitch (Signalsmith Stretch), or the pitch goes
    // with it as on a record ("speed up / slowed"); and the reverb
    public static boolean musicKeepPitch = true;
    public static boolean musicReverb = false;
    /** The app's font (GlassgramFonts), taken at start. */
    public static String font = GlassgramFonts.SYSTEM;
    public static boolean hideFloatingButton;
    /** The bottom capsule turns into a circle as the chats list scrolls down, as in Glasmio. */
    public static boolean compactTabBar;
    /** Search is a circle at the end of the bottom bar instead of a row under the chats' header. */
    public static boolean tabBarSearch;
    // Keep the existing IDs stable: the capsule stores its tabs as digits in display order.
    public static final int TAB_CHATS = 0, TAB_CONTACTS = 1, TAB_SETTINGS = 2, TAB_CALLS = 3, TAB_PROFILE = 4, TAB_NEWS = 5;
    public static final int TAB_KINDS = 6;
    public static final int VISIBLE_TAB_KINDS = TAB_KINDS - 1; // TAB_SETTINGS is a legacy ID only.
    private static final String MAIN_TABS_PREF = "mainTabsWithNews";
    private static final int[] DEFAULT_MAIN_TABS = {TAB_CONTACTS, TAB_CALLS, TAB_CHATS, TAB_PROFILE};
    private static String mainTabs = "";

    /** The tabs of the bottom capsule in their display order. */
    public static int[] mainTabs() {
        final int[] tabs = parseMainTabs(mainTabs);
        return tabs != null ? tabs : DEFAULT_MAIN_TABS.clone();
    }

    public static boolean hasCustomMainTabs() {
        return parseMainTabs(mainTabs) != null;
    }

    public static boolean hasMainTab(int tab) {
        // Older callers refer to the combined account page by its former Settings ID.
        if (tab == TAB_SETTINGS) tab = TAB_PROFILE;
        for (int visibleTab : mainTabs()) {
            if (visibleTab == tab) {
                return true;
            }
        }
        return false;
    }

    public static void setMainTabs(String value) {
        mainTabs = value;
        putStringNow(MAIN_TABS_PREF, value);
    }

    private static String loadMainTabs(SharedPreferences preferences) {
        final String saved = preferences.getString(MAIN_TABS_PREF, null);
        if (saved != null) {
            return saved;
        }
        final String legacy = preferences.getString("mainTabs", "");
        if (parseMainTabs(legacy) == null) {
            return "";
        }
        return Character.forDigit(TAB_NEWS, 10) + legacy;
    }

    public static int[] parseMainTabs(String value) {
        if (value == null || value.isEmpty()) {
            return null;
        }
        // Preserve the Profile position if both buttons were saved. Otherwise upgrade
        // Settings in place. The other serialized IDs must stay stable across updates.
        final boolean hasProfile = value.indexOf(Character.forDigit(TAB_PROFILE, 10)) >= 0;
        final int[] tabs = new int[VISIBLE_TAB_KINDS];
        int count = 0;
        boolean chats = false, profile = false;
        for (int i = 0; i < value.length(); i++) {
            int tab = value.charAt(i) - '0';
            if (tab == TAB_SETTINGS) {
                if (hasProfile) continue;
                tab = TAB_PROFILE;
            }
            boolean seen = false;
            for (int j = 0; j < count; j++) {
                seen |= tabs[j] == tab;
            }
            if (tab < 0 || tab >= TAB_KINDS || seen) {
                continue;
            }
            chats |= tab == TAB_CHATS;
            profile |= tab == TAB_PROFILE;
            tabs[count++] = tab;
        }
        if (!chats) return null;
        if (!profile) {
            tabs[count++] = TAB_PROFILE;
        }
        return java.util.Arrays.copyOf(tabs, count);
    }

    // Chats
    public static boolean hideTimeOnStickers;
    public static boolean disableGreetingSticker;
    public static boolean hideKeyboardOnScroll;
    public static boolean hideSendAsButton;
    public static boolean unlimitedRecentStickers;
    public static boolean hideAttachCamera;
    // Stickers: the size (12 is Telegram's own, 4..20) and the shape
    public static final int STICKER_SIZE_DEFAULT = 12, STICKER_SIZE_MIN = 4, STICKER_SIZE_MAX = 20;
    public static final int STICKER_SHAPE_DEFAULT = 0, STICKER_SHAPE_ROUNDED = 1, STICKER_SHAPE_MESSAGE = 2;
    public static int stickerSize = STICKER_SIZE_DEFAULT;
    public static int stickerShape;

    // Reactions hidden from the interface, by chat kind
    public static boolean hideReactions;
    public static boolean hideReactionsChannels = true;
    public static boolean hideReactionsGroups = true;
    public static boolean hideReactionsPrivate = true;

    // Messages
    public static boolean removeMessageTail;
    public static boolean editedIcon;
    public static boolean showOnlineIndicator;
    public static boolean showForwardCount;
    public static boolean hideShareButton;
    public static boolean showPollResults;
    public static boolean commaAfterMention;
    // Inline Results: after "=" the message field shows the result in gray (GlassgramInlineResults)
    public static boolean inlineResults = true;
    public static boolean inlineCalculator = true;
    public static boolean inlineCurrencies = true;
    public static boolean inlineUnits = true;
    public static boolean inlineTimeZones;
    public static boolean inlineGroupDigits = true;
    public static boolean inlineRadians;
    // "auto" (by the phone number) or a currency code
    public static String inlineCurrency = "auto";
    public static final int INLINE_MEASURE_AUTO = 0, INLINE_MEASURE_METRIC = 1, INLINE_MEASURE_IMPERIAL = 2;
    public static int inlineMeasure = INLINE_MEASURE_AUTO;
    // a small avatar of the sender before the name in group messages
    public static boolean senderMiniAvatars;
    // a long press on a bot's inline button shows its text and callback_data (GlassgramButtonInfo)
    public static boolean inlineButtonData = true;
    // voice and video messages transcribed on the phone (GlassgramVoice), in this language
    public static boolean offlineTranscription;
    public static String offlineTranscriptionLang = GlassgramVoice.LANG_RU;

    // Videos
    public static int doubleTapSeekSeconds = 10;

    /** What a double tap on a message does: Telegram's reaction, or one of the message's actions. */
    public static final int DOUBLE_TAP_REACTION = 0;
    public static final int DOUBLE_TAP_REPLY = 1;
    public static final int DOUBLE_TAP_COPY = 2;
    public static final int DOUBLE_TAP_TRANSLATE = 3;
    public static final int DOUBLE_TAP_EDIT = 4;
    public static final int DOUBLE_TAP_SAVE = 5;
    public static final int DOUBLE_TAP_NOTHING = 6;
    public static final int DOUBLE_TAP_ACTIONS = 7;
    public static int doubleTapAction = DOUBLE_TAP_REACTION;

    /** The message menu's items left out, and the order of the rest ("" for Telegram's), by key (GlassgramMessageMenu). */
    public static String messageMenuHidden = "";
    public static String messageMenuOrder = "";
    public static boolean preferOriginalQuality;
    public static boolean volumeUnmute;
    public static boolean autoPause;
    public static boolean autoPauseVideo = true;
    public static boolean autoPauseVoice;
    public static boolean autoPauseRound;
    // Video messages, recorded through Camera2 when any of these is on
    public static boolean roundFps60;
    public static boolean roundStabilization;
    // with the stabilization: the picture turned against the phone's tilt, so the horizon stays level
    public static boolean roundHorizon;
    public static boolean roundWideCamera;
    public static boolean roundKeepZoom;
    public static boolean roundHighQuality;
    // the camera video messages start on: ROUND_CAMERA_*
    public static int roundCamera = 1; // ROUND_CAMERA_FRONT, as in Telegram
    // the camera picked when asked, for the video message being started; -1 when none was
    public static int roundCameraNext = -1;
    // Statistics of devices, versions and the accounts on them, and crash reports, for glassGram's server (GlassgramStats)
    /** The team's proxy (GlassgramProxy): GlassgramProxy.MODE_AUTO, MODE_ALWAYS or MODE_OFF. */
    public static int proxyMode = GlassgramProxy.MODE_AUTO;
    public static boolean sendStats = true;

    /** The size video messages are recorded at with high quality. */
    public static final int ROUND_HIGH_QUALITY_SIZE = 640;

    /** The cameras video messages can start on, in the order they're offered; ASK picks one of the others each time. */
    public static final int ROUND_CAMERA_MAIN = 0, ROUND_CAMERA_FRONT = 1, ROUND_CAMERA_WIDE = 2, ROUND_CAMERA_ASK = 3;

    /** Whether video messages use the camera options above, which only Camera2 has. */
    public static boolean roundCameraTweaks() {
        // the ultra-wide lens is a zoom of Camera2's below 1x, and asking may pick it
        return roundFps60 || roundStabilization || roundWideCamera || roundHighQuality
                || roundCamera == ROUND_CAMERA_WIDE || roundCamera == ROUND_CAMERA_ASK;
    }

    /** The camera the video message being started is on: the one picked when asked, else the setting; never ASK. */
    public static int takeRoundCamera() {
        int camera = roundCameraNext >= 0 ? roundCameraNext : roundCamera;
        roundCameraNext = -1;
        if (camera < ROUND_CAMERA_MAIN || camera > ROUND_CAMERA_WIDE) {
            // asked nowhere, as when the recording started some other way: Telegram's own front camera
            camera = ROUND_CAMERA_FRONT;
        } else if (camera == ROUND_CAMERA_WIDE && !roundWideAllowed()) {
            camera = ROUND_CAMERA_MAIN;
        }
        return camera;
    }

    /** Whether video messages may go onto the ultra-wide lens here: the team turns it off on phones it breaks. */
    public static boolean roundWideAllowed() {
        return !GlassgramRemoteConfig.isForced("roundWideCamera");
    }

    /** Resolution used by the video message recorder. */
    public static int roundVideoSize() {
        final int defaultSize = SharedSettings.roundVideoOutputResolution.get().getSize();
        return roundHighQuality ? Math.max(defaultSize, ROUND_HIGH_QUALITY_SIZE) : defaultSize;
    }

    /** Recording bitrate in bits per second, scaled with the high-quality resolution. */
    public static int roundVideoBitrate() {
        final int defaultSize = SharedSettings.roundVideoOutputResolution.get().getSize();
        final int defaultBitrate = SharedSettings.roundVideoVideoBitrate.get();
        return (int) (defaultBitrate * Math.pow(roundVideoSize() / (double) defaultSize, 1.5));
    }

    /** Whether reactions are hidden in this chat: channels, groups, or private chats and bots. */
    public static boolean hidesReactions(boolean channel, boolean group) {
        return hideReactions && (channel ? hideReactionsChannels : group ? hideReactionsGroups : hideReactionsPrivate);
    }

    /** The sticker size multiplier: 1 for Telegram's own size. */
    public static float stickerScale() {
        return stickerSize / (float) STICKER_SIZE_DEFAULT;
    }

    /** Recent stickers kept when the limit is lifted; Telegram's own is 20-30. */
    public static final int UNLIMITED_RECENT_STICKERS = 200;



    // Spy
    public static volatile boolean spySaveDeletedMessages;
    public static volatile boolean spySaveEditsHistory;
    public static volatile boolean spySaveInBotDialogs;
    public static volatile boolean spySaveReadDate;
    public static volatile boolean spySaveLastSeenDate;
    public static volatile boolean spySaveAttachments;
    public static volatile int spyMaxFolderSize = 1; // 1 GB
    public static boolean spyEnableFilters;
    public static boolean spyEnableSharedFilters;
    public static boolean spyHideBlockedUsers;
    public static boolean spyShadowBan;
    public static boolean spyTranslucentDeleted;
    public static boolean spyDeletedTrashMark;
    public static int spyDeletedMarkColor; // 0 = the time color
    public static boolean spyDisableAds;
    public static boolean spyDisplayGhostStatus;
    public static boolean spyDisableSelfDestruct;
    public static boolean ignoreContentProtection;
    public static boolean pluginsEngine;
    public static boolean pluginsEnableAfterInstall = true;

    public static final int SPY_LIMIT_300_MB = 0;
    public static final int SPY_LIMIT_1_GB = 1;
    public static final int SPY_LIMIT_2_GB = 2;
    public static final int SPY_LIMIT_5_GB = 3;
    public static final int SPY_LIMIT_16_GB = 4;
    public static final int SPY_LIMIT_UNLIMITED = 5;

    /**
     * The RuStore edition: the features that change how Telegram itself works (ghost mode, the
     * spy, keeping self-destructing and protected content, hiding ads) are off and not offered.
     */
    public static final boolean STORE_BUILD = BuildVars.GLASSGRAM_STORE;

    /**
     * Telegram Premium's features that are the app's own work, not the server's (translating
     * whole chats, saving others' stories and watching them in HD, the avatar maker's gradients):
     * everyone's here, Premium's only in the store's edition, as in Telegram.
     */
    public static boolean hasPremiumFeatures(int account) {
        return !STORE_BUILD || UserConfig.getInstance(account).isPremium();
    }

    private static boolean loaded;

    public static synchronized void load() {
        if (loaded) {
            return;
        }
        final SharedPreferences p = prefs();
        disableNumberRounding = p.getBoolean("disableNumberRounding", false);
        formatTimeWithSeconds = p.getBoolean("formatTimeWithSeconds", false);
        relativeLastSeen = p.getBoolean("relativeLastSeen", false);
        hidePhoneNumber = p.getBoolean("hidePhoneNumber", false);
        showId = p.getInt("showId", SHOW_ID_OFF);
        useYandexMaps = p.getBoolean("useYandexMaps", false);
        downloadBoost = p.getInt("downloadBoost", BOOST_OFF);
        uploadBoost = p.getBoolean("uploadBoost", false);
        titleText = p.getString("titleText", "");
        ghostMode = p.getBoolean("ghostMode", false);
        ghostNoReadMessages = p.getBoolean("ghostNoReadMessages", true);
        ghostNoReadStories = p.getBoolean("ghostNoReadStories", true);
        ghostNoOnline = p.getBoolean("ghostNoOnline", true);
        ghostNoTyping = p.getBoolean("ghostNoTyping", true);
        ghostAutoOffline = p.getBoolean("ghostAutoOffline", true);
        ghostReadOnInteract = p.getBoolean("ghostReadOnInteract", true);
        ghostScheduleMessages = p.getBoolean("ghostScheduleMessages", false);
        ghostSilentSend = p.getInt("ghostSilentSend", SILENT_NEVER);
        if (ghostSilentSend < SILENT_NEVER || ghostSilentSend > SILENT_ALWAYS) {
            ghostSilentSend = SILENT_NEVER;
        }
        ghostStoryAlert = p.getBoolean("ghostStoryAlert", true);
        hideStories = p.getBoolean("hideStories", false);
        headerBadge = p.getBoolean("headerBadge", true);
        hideHeaderCountdown = p.getBoolean("hideHeaderCountdown", false);
        glassHeader = p.getBoolean("glassHeader", true);
        iosChatsHeader = p.getBoolean("iosChatsHeader", true);
        glassPanels = p.getBoolean("glassPanels", true);
        splitInput = p.getBoolean("splitInput", true);
        iosTransitions = p.getBoolean("iosTransitions", true);
        frameStats = p.getBoolean("frameStats", false);
        holidayDecor = p.getBoolean("holidayDecor", true);
        snowEnabled = p.getBoolean("snowEnabled", true);
        musicPlayer = p.getBoolean("musicPlayer", true);
        musicCoverColorsFull = p.getBoolean("musicCoverColorsFull", true);
        musicCoverColorsMini = p.getBoolean("musicCoverColorsMini", true);
        musicOnlineLyrics = p.getBoolean("musicOnlineLyrics", true);
        musicKeepPitch = p.getBoolean("musicKeepPitch", true);
        musicReverb = p.getBoolean("musicReverb", false);
        font = p.getString("font", GlassgramFonts.SYSTEM);
        mainTabs = loadMainTabs(p);
        hideFloatingButton = p.getBoolean("hideFloatingButton", false);
        compactTabBar = p.getBoolean("compactTabBar", false);
        tabBarSearch = p.getBoolean("tabBarSearch", true);
        hideTimeOnStickers = p.getBoolean("hideTimeOnStickers", false);
        disableGreetingSticker = p.getBoolean("disableGreetingSticker", false);
        hideKeyboardOnScroll = p.getBoolean("hideKeyboardOnScroll", false);
        hideSendAsButton = p.getBoolean("hideSendAsButton", false);
        hideAttachCamera = p.getBoolean("hideAttachCamera", false);
        unlimitedRecentStickers = p.getBoolean("unlimitedRecentStickers", false);
        spySaveDeletedMessages = p.getBoolean("spySaveDeletedMessages", false);
        spySaveEditsHistory = p.getBoolean("spySaveEditsHistory", false);
        spySaveInBotDialogs = p.getBoolean("spySaveInBotDialogs", false);
        spySaveReadDate = p.getBoolean("spySaveReadDate", false);
        spySaveLastSeenDate = p.getBoolean("spySaveLastSeenDate", false);
        spySaveAttachments = p.getBoolean("spySaveAttachments", false);
        spyMaxFolderSize = p.getInt("spyMaxFolderSize", SPY_LIMIT_1_GB);
        spyEnableFilters = p.getBoolean("spyEnableFilters", false);
        spyEnableSharedFilters = p.getBoolean("spyEnableSharedFilters", false);
        spyHideBlockedUsers = p.getBoolean("spyHideBlockedUsers", false);
        spyShadowBan = p.getBoolean("spyShadowBan", false);
        spyTranslucentDeleted = p.getBoolean("spyTranslucentDeleted", true);
        spyDeletedTrashMark = p.getBoolean("spyDeletedTrashMark", true);
        spyDeletedMarkColor = p.getInt("spyDeletedMarkColor", 0);
        spyDisableAds = p.getBoolean("spyDisableAds", false);
        spyDisplayGhostStatus = p.getBoolean("spyDisplayGhostStatus", false);
        spyDisableSelfDestruct = p.getBoolean("spyDisableSelfDestruct", false);
        ignoreContentProtection = p.getBoolean("ignoreContentProtection", false);
        pluginsEngine = p.getBoolean("pluginsEngine", false);
        pluginsEnableAfterInstall = p.getBoolean("pluginsEnableAfterInstall", true);
        filterZalgo = p.getBoolean("filterZalgo", false);
        saveFolder = p.getString("saveFolder", "");
        showDc = p.getBoolean("showDc", false);
        stickerSize = Math.max(STICKER_SIZE_MIN, Math.min(STICKER_SIZE_MAX, p.getInt("stickerSize", STICKER_SIZE_DEFAULT)));
        stickerShape = p.getInt("stickerShape", STICKER_SHAPE_DEFAULT);
        hideReactions = p.getBoolean("hideReactions", false);
        hideReactionsChannels = p.getBoolean("hideReactionsChannels", true);
        hideReactionsGroups = p.getBoolean("hideReactionsGroups", true);
        hideReactionsPrivate = p.getBoolean("hideReactionsPrivate", true);
        removeMessageTail = p.getBoolean("removeMessageTail", false);
        editedIcon = p.getBoolean("editedIcon", false);
        showOnlineIndicator = p.getBoolean("showOnlineIndicator", false);
        showForwardCount = p.getBoolean("showForwardCount", false);
        hideShareButton = p.getBoolean("hideShareButton", false);
        showPollResults = p.getBoolean("showPollResults", false);
        commaAfterMention = p.getBoolean("commaAfterMention", false);
        // the calculator in the field had its own switch before Inline Results
        inlineResults = p.getBoolean("inlineResults", p.getBoolean("inputCalculator", true));
        inlineCalculator = p.getBoolean("inlineCalculator", true);
        inlineCurrencies = p.getBoolean("inlineCurrencies", true);
        inlineUnits = p.getBoolean("inlineUnits", true);
        inlineTimeZones = p.getBoolean("inlineTimeZones", false);
        inlineGroupDigits = p.getBoolean("inlineGroupDigits", true);
        inlineRadians = p.getBoolean("inlineRadians", false);
        inlineCurrency = p.getString("inlineCurrency", "auto");
        inlineMeasure = p.getInt("inlineMeasure", INLINE_MEASURE_AUTO);
        senderMiniAvatars = p.getBoolean("senderMiniAvatars", false);
        inlineButtonData = p.getBoolean("inlineButtonData", true);
        offlineTranscription = p.getBoolean("offlineTranscription", false);
        offlineTranscriptionLang = p.getString("offlineTranscriptionLang", GlassgramVoice.LANG_RU);
        doubleTapSeekSeconds = p.getInt("doubleTapSeekSeconds", 10);
        doubleTapAction = p.getInt("doubleTapAction", DOUBLE_TAP_REACTION);
        if (doubleTapAction < 0 || doubleTapAction >= DOUBLE_TAP_ACTIONS) {
            doubleTapAction = DOUBLE_TAP_REACTION;
        }
        messageMenuHidden = p.getString("messageMenuHidden", "");
        messageMenuOrder = p.getString("messageMenuOrder", "");
        preferOriginalQuality = p.getBoolean("preferOriginalQuality", false);
        volumeUnmute = p.getBoolean("volumeUnmute", false);
        autoPause = p.getBoolean("autoPause", false);
        autoPauseVideo = p.getBoolean("autoPauseVideo", true);
        autoPauseVoice = p.getBoolean("autoPauseVoice", false);
        autoPauseRound = p.getBoolean("autoPauseRound", false);
        roundFps60 = p.getBoolean("roundFps60", false);
        roundStabilization = p.getBoolean("roundStabilization", false);
        roundHorizon = p.getBoolean("roundHorizon", false);
        roundHighQuality = p.getBoolean("roundHighQuality", false);
        roundWideCamera = p.getBoolean("roundWideCamera", false);
        roundKeepZoom = p.getBoolean("roundKeepZoom", false);
        roundCamera = p.getInt("roundCamera", ROUND_CAMERA_FRONT);
        sendStats = p.getBoolean("sendStats", true);
        proxyMode = p.getInt("proxyMode", GlassgramProxy.MODE_AUTO);
        if (STORE_BUILD) {
            ghostMode = false;
            ghostScheduleMessages = false;
            ghostSilentSend = SILENT_NEVER;
            ghostStoryAlert = false;
            spySaveDeletedMessages = false;
            spySaveEditsHistory = false;
            spySaveInBotDialogs = false;
            spySaveReadDate = false;
            spySaveLastSeenDate = false;
            spySaveAttachments = false;
            spyTranslucentDeleted = false;
            spyDeletedTrashMark = false;
            spyDisableAds = false;
            spyDisplayGhostStatus = false;
            spyDisableSelfDestruct = false;
            ignoreContentProtection = false;
            // a poll's results stay hidden until one votes, as in Telegram
            showPollResults = false;
            // no way around blocks in the store's edition
            proxyMode = GlassgramProxy.MODE_OFF;
        }
        loaded = true;
        // options the team turned off for this phone (GlassgramRemoteConfig)
        GlassgramRemoteConfig.applyKept();
        if (GlassgramCrashReporter.isRecovering()) {
            glassHeader = glassPanels = iosChatsHeader = iosTransitions = snowEnabled = false;
            pluginsEngine = false;
        }
    }

    /** Reads the stored choices again, as after restoring them from a file. */
    public static synchronized void reload() {
        loaded = false;
        load();
    }

    /** All of glassGram's stored choices, for a backup (GlassgramBackup). */
    static SharedPreferences preferences() {
        return prefs();
    }

    private static SharedPreferences prefs() {
        return ApplicationLoader.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static void putBoolean(String key, boolean value) {
        prefs().edit().putBoolean(key, value).apply();
    }

    public static void putInt(String key, int value) {
        prefs().edit().putInt(key, value).apply();
    }

    public static void putString(String key, String value) {
        prefs().edit().putString(key, value).apply();
    }

    /** Written before returning, for a value a restart is about to need. */
    public static void putStringNow(String key, String value) {
        prefs().edit().putString(key, value).commit();
    }

    public static void setTitleText(String text) {
        titleText = text == null ? "" : text.trim();
        prefs().edit().putString("titleText", titleText).apply();
    }

    /** The chats list title: the custom one, or the app's name. */
    public static String getTitle() {
        load();
        return titleText != null && !titleText.isEmpty() ? titleText : LocaleController.getString(R.string.AppName);
    }

    static {
        if (ApplicationLoader.applicationContext != null) {
            load();
        }
    }
}
