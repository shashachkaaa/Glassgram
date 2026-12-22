package org.telegram.ui.Components;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.AndroidUtilities.dpf2;
import static org.telegram.messenger.AndroidUtilities.lerp;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.RenderEffect;
import android.graphics.RenderNode;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.text.TextPaint;
import android.text.TextUtils;
import android.util.SparseArray;
import android.view.View;

import androidx.core.graphics.ColorUtils;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.GlassgramConfig;
import org.telegram.messenger.GlassgramFonts;
import org.telegram.messenger.GlassgramWinter;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.Theme;

import java.util.List;

/**
 * Theme-aware previews of the appearance options: small mockups of the screen they change, with the
 * glass blurring what is under it, that move to the new look as an option is toggled. Never reads
 * chats, accounts or wallpapers.
 */
public final class GlassgramAppearancePreview extends View implements Theme.Colorable {
    public static final int HEADER = 1, TABS = 2, COMPOSER = 3, FONT = 4, MESSAGE = 5;
    private static final int BITS = 6;
    /** The compact tab bar's demonstration: the bar shrinks to a circle and comes back. */
    private static final long COMPACT_CYCLE = 5200;
    private static final String[] LETTERS = {"A", "M", "K", "S", "D", "L", "N"};

    private final Theme.ResourcesProvider resourcesProvider;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF(), screen = new RectF(), piece = new RectF();
    private final Path path = new Path(), screenPath = new Path();
    private final SparseArray<Drawable> icons = new SparseArray<>();
    private final AnimatedFloat[] bits = new AnimatedFloat[BITS];
    private final float[] value = new float[BITS];
    private final RenderNode scene = new RenderNode("GlassgramPreviewScene");
    private final RenderNode blurred = new RenderNode("GlassgramPreviewBlur");
    private boolean blur;
    private int kind, flags;
    private CharSequence title = "", subtitle = "";
    private Object data;
    private Typeface font;
    private boolean dark;
    private int surface, background, foreground, accent, divider, secondary;

    public GlassgramAppearancePreview(Context context, Theme.ResourcesProvider resourcesProvider) {
        super(context);
        this.resourcesProvider = resourcesProvider;
        setLayoutParams(new RecyclerView.LayoutParams(RecyclerView.LayoutParams.MATCH_PARENT, RecyclerView.LayoutParams.WRAP_CONTENT));
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
        for (int i = 0; i < BITS; i++) {
            bits[i] = new AnimatedFloat(this, 0, 420, CubicBezierInterpolator.EASE_OUT_QUINT);
        }
        stroke.setStyle(Paint.Style.STROKE);
        blurred.setRenderEffect(RenderEffect.createBlurEffect(dp(10), dp(10), Shader.TileMode.CLAMP));
        updateColors();
    }

    public static final class Factory extends UItem.UItemFactory<GlassgramAppearancePreview> {
        static { setup(new Factory()); }

        @Override
        public GlassgramAppearancePreview createView(Context context, RecyclerListView listView, int currentAccount, int classGuid, Theme.ResourcesProvider resourcesProvider) {
            return new GlassgramAppearancePreview(context, resourcesProvider);
        }

        @Override
        public void bindView(View view, UItem item, boolean divider, UniversalAdapter adapter, UniversalRecyclerView listView) {
            ((GlassgramAppearancePreview) view).bind(item);
        }

        @Override public boolean isClickable() { return false; }

        // Calling this static method initializes Factory and registers it before lookup.
        private static UItem createItem(int kind, int flags, CharSequence title, CharSequence subtitle, Object data) {
            UItem item = UItem.ofFactory(Factory.class);
            item.id = 7000 + kind;
            item.intValue = kind;
            item.longValue = flags;
            item.text = title;
            item.subtext = subtitle;
            item.object = data;
            return item;
        }

        @Override
        public boolean equals(UItem a, UItem b) {
            return a.id == b.id;
        }

        @Override
        public boolean contentsEquals(UItem a, UItem b) {
            return a.intValue == b.intValue && a.longValue == b.longValue
                    && TextUtils.equals(a.text, b.text)
                    && TextUtils.equals(a.subtext, b.subtext)
                    && java.util.Objects.equals(a.object, b.object);
        }
    }

    public static UItem of(int kind, int flags, CharSequence title, CharSequence subtitle, Object data) {
        return Factory.createItem(kind, flags, title, subtitle, data);
    }

    private void bind(UItem item) {
        // The same preview toggled moves to the new look; another one (a recycled view) starts in it
        final boolean animate = kind == item.intValue && isAttachedToWindow();
        boolean sizeChanged = kind != item.intValue;
        kind = item.intValue;
        flags = (int) item.longValue;
        title = item.text == null ? "" : item.text;
        subtitle = item.subtext == null ? "" : item.subtext;
        data = item.object;
        font = kind == FONT && data instanceof String ? GlassgramFonts.preview((String) data) : null;
        for (int i = 0; i < BITS; i++) {
            bits[i].set(flag(1 << i), !animate);
        }
        setContentDescription(subtitle + ": " + title);
        updateColors();
        if (sizeChanged) requestLayout();
    }

    @Override
    public void updateColors() {
        surface = Theme.getColor(Theme.key_windowBackgroundWhite, resourcesProvider);
        background = Theme.getColor(Theme.key_windowBackgroundGray, resourcesProvider);
        foreground = Theme.getColor(Theme.key_windowBackgroundWhiteBlackText, resourcesProvider);
        secondary = Theme.getColor(Theme.key_windowBackgroundWhiteGrayText, resourcesProvider);
        accent = Theme.getColor(Theme.key_windowBackgroundWhiteValueText, resourcesProvider);
        divider = Theme.getColor(Theme.key_divider, resourcesProvider);
        dark = ColorUtils.calculateLuminance(surface) < 0.5f;
        invalidate();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int height = kind == HEADER ? 228 : kind == TABS ? 156 : kind == COMPOSER ? 204 : kind == FONT ? 102 : kind == MESSAGE ? 108 : 96;
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), dp(height));
    }

    private boolean flag(int bit) { return (flags & bit) != 0; }

    // --- Drawing -----------------------------------------------------------------------------------

    @Override
    protected void onDraw(Canvas c) {
        super.onDraw(c);
        float l = dp(12), t = dp(12), r = getWidth() - dp(12), b = getHeight() - dp(12);
        if (r - l < dp(100)) return;
        if (kind == FONT || kind == MESSAGE) {
            round(c, l, t, r, b, dp(15), background);
            frame(c, l, t, r, b, dp(15), divider);
            c.save();
            c.clipRect(l + dp(2), t + dp(2), r - dp(2), b - dp(2));
            if (kind == MESSAGE) {
                drawMessage(c, l, t, r, b);
            } else {
                label(c, title, (l + r) / 2f, t + dp(24), r - l - dp(22), 21, foreground, font, true);
                label(c, subtitle, (l + r) / 2f, t + dp(52), r - l - dp(22), 13, secondary, null, true);
            }
            c.restore();
            return;
        }
        for (int i = 0; i < BITS; i++) {
            value[i] = bits[i].set(flag(1 << i));
        }
        screen.set(l, t, r, b);
        final float radius = dp(22);
        screenPath.rewind();
        screenPath.addRoundRect(screen, radius, radius, Path.Direction.CW);

        c.save();
        c.clipPath(screenPath);
        blur = c.isHardwareAccelerated();
        if (blur) {
            // What is under the glass, recorded once: drawn as it is and, blurred, inside each glass
            scene.setPosition(0, 0, getWidth(), getHeight());
            Canvas sc = scene.beginRecording();
            try { drawBackdrop(sc); } finally { scene.endRecording(); }
            blurred.setPosition(0, 0, getWidth(), getHeight());
            Canvas bc = blurred.beginRecording();
            try { bc.drawRenderNode(scene); } finally { blurred.endRecording(); }
            c.drawRenderNode(scene);
        } else {
            drawBackdrop(c);
        }
        drawFront(c);
        c.restore();

        stroke.setShader(null);
        stroke.setStrokeWidth(Math.max(1, dpf2(0.65f)));
        stroke.setColor(divider);
        rect.set(screen);
        rect.inset(stroke.getStrokeWidth() / 2f, stroke.getStrokeWidth() / 2f);
        c.drawRoundRect(rect, radius, radius, stroke);
    }

    private void drawBackdrop(Canvas c) {
        switch (kind) {
            case HEADER: headerBackdrop(c); break;
            case TABS: tabsBackdrop(c); break;
            case COMPOSER: chatBackdrop(c); break;
        }
    }

    private void drawFront(Canvas c) {
        switch (kind) {
            case HEADER: headerFront(c); break;
            case TABS: tabsFront(c); break;
            case COMPOSER: chatFront(c); break;
        }
    }

    // --- The chats list -----------------------------------------------------------------------------

    private static final int HEADER_GLASS = 0, HEADER_IOS = 1, HIDE_STORIES = 2, HEADER_BADGE = 3, HIDE_COUNTDOWN = 4, HIDE_FAB = 5;

    private float headerHeight() { return dp(54); }

    private float storiesShown() { return 1f - value[HIDE_STORIES]; }

    private void headerBackdrop(Canvas c) {
        wallpaper(c, 0.32f);
        final float sl = screen.left, sr = screen.right, sw = screen.width();
        float y = screen.top + headerHeight();
        final float stories = storiesShown();
        if (stories > 0.01f) {
            final float h = dp(62) * stories;
            final int layer = stories < 0.99f ? c.saveLayerAlpha(sl, y, sr, y + h, (int) (255 * stories)) : -1;
            final int count = 5;
            final float spacing = (sw - dp(16)) / count;
            final float cy = y + dp(24) - dp(10) * (1f - stories);
            for (int i = 0; i < count; i++) {
                final float x = sl + dp(8) + spacing * (i + 0.5f);
                stroke.setStrokeWidth(dpf2(2.2f));
                if (i == 0) {
                    stroke.setShader(null);
                    stroke.setColor(Theme.multAlpha(secondary, 0.45f));
                } else {
                    stroke.setShader(new LinearGradient(x - dp(18), cy + dp(18), x + dp(18), cy - dp(18),
                            accent, avatarColor(i + 2, false), Shader.TileMode.CLAMP));
                }
                c.drawCircle(x, cy, dp(19), stroke);
                stroke.setShader(null);
                avatar(c, x, cy, dp(15.5f), i, LETTERS[i]);
                if (i == 0) {
                    fill.setColor(surface);
                    c.drawCircle(x + dp(12), cy + dp(12), dp(7), fill);
                    fill.setColor(accent);
                    c.drawCircle(x + dp(12), cy + dp(12), dp(5.5f), fill);
                    fill.setColor(Color.WHITE);
                    c.drawRect(x + dp(12) - dp(3), cy + dp(12) - dpf2(0.75f), x + dp(12) + dp(3), cy + dp(12) + dpf2(0.75f), fill);
                    c.drawRect(x + dp(12) - dpf2(0.75f), cy + dp(12) - dp(3), x + dp(12) + dpf2(0.75f), cy + dp(12) + dp(3), fill);
                }
                bar(c, x - dp(12), cy + dp(26), dp(24), dp(4), Theme.multAlpha(secondary, 0.4f));
            }
            if (layer != -1) c.restoreToCount(layer);
            y += h;
        }
        y += dp(2);
        final int[] unread = {3, 0, 12, 0};
        for (int k = 0; k < 4; k++) {
            final float cy = y + dp(24) + k * dp(50);
            if (cy - dp(22) > screen.bottom) break;
            avatar(c, sl + dp(30), cy, dp(19), k + 3, LETTERS[(k + 3) % LETTERS.length]);
            final float x = sl + dp(60);
            bar(c, x, cy - dp(11), sw * (k % 2 == 0 ? 0.30f : 0.38f), dp(6), Theme.multAlpha(foreground, 0.82f));
            bar(c, x, cy + dp(4), sw * (k % 2 == 0 ? 0.50f : 0.42f), dp(5), Theme.multAlpha(secondary, 0.5f));
            label(c, k == 0 ? "12:30" : k == 1 ? "11:04" : k == 2 ? "9:47" : "8:15", sr - dp(12), cy - dp(8), dp(40), dp(10),
                    secondary, null, Paint.Align.RIGHT);
            if (unread[k] > 0) {
                final String count = String.valueOf(unread[k]);
                text.setTypeface(AndroidUtilities.bold());
                text.setTextSize(dp(10));
                final float w = Math.max(dp(18), text.measureText(count) + dp(10));
                final int color = Theme.getColor(k == 0 ? Theme.key_chats_unreadCounter : Theme.key_chats_unreadCounterMuted, resourcesProvider);
                round(c, sr - dp(12) - w, cy + dp(7) - dp(9), sr - dp(12), cy + dp(7) + dp(9), dp(9), color);
                label(c, count, sr - dp(12) - w / 2f, cy + dp(7), w, dp(10),
                        Theme.getColor(Theme.key_chats_unreadCounterText, resourcesProvider), AndroidUtilities.bold(), Paint.Align.CENTER);
            }
            if (k < 3) {
                fill.setColor(Theme.multAlpha(divider, 0.7f));
                c.drawRect(x, cy + dp(25) - dpf2(0.33f), sr, cy + dp(25) + dpf2(0.33f), fill);
            }
        }
    }

    private void headerFront(Canvas c) {
        final float g = value[HEADER_GLASS], ios = value[HEADER_IOS] * g;
        final float sl = screen.left, sr = screen.right, st = screen.top, sb = screen.bottom, sw = screen.width();
        final float hh = headerHeight(), cy = st + hh / 2f + dp(2);

        // Telegram's own header: a bar of its color. The glass one: the buttons float over the list
        if (g < 0.99f) {
            final int bar = Theme.getColor(Theme.key_actionBarDefault, resourcesProvider);
            fill.setColor(Theme.multAlpha(bar, 1f - g));
            c.drawRect(sl, st, sr, st + hh, fill);
            fill.setColor(Theme.multAlpha(divider, 1f - g));
            c.drawRect(sl, st + hh - dpf2(0.5f), sr, st + hh, fill);
        }
        final float button = dp(36);
        piece.set(sl + dp(10), cy - button / 2f, sl + dp(10) + button, cy + button / 2f);
        glass(c, piece, button / 2f, 1f, g);
        final int iconColor = ColorUtils.blendARGB(Theme.getColor(Theme.key_actionBarDefaultIcon, resourcesProvider), foreground, g);
        icon(c, R.drawable.msg_settings, piece.centerX(), piece.centerY(), dp(20), iconColor);
        piece.set(sr - dp(10) - button, cy - button / 2f, sr - dp(10), cy + button / 2f);
        glass(c, piece, button / 2f, 1f, g);
        icon(c, R.drawable.msg_search, piece.centerX(), piece.centerY(), dp(20), iconColor);

        // The title, with the badge and the winter countdown under it
        final float badge = value[HEADER_BADGE], countdown = 1f - value[HIDE_COUNTDOWN];
        final int titleColor = ColorUtils.blendARGB(Theme.getColor(Theme.key_actionBarDefaultTitle, resourcesProvider), foreground, g);
        text.setTypeface(AndroidUtilities.bold());
        text.setTextSize(dp(17));
        final float maxTitle = sw - dp(130);
        final CharSequence shownTitle = TextUtils.ellipsize(title, text, maxTitle, TextUtils.TruncateAt.END);
        final float titleWidth = text.measureText(shownTitle.toString());
        final float badgeSize = dp(16), badgeWidth = (badgeSize + dp(5)) * badge;
        final float leftX = sl + dp(56);
        final float titleX = lerp(leftX, screen.centerX() - (titleWidth + badgeWidth) / 2f, ios);
        final float titleY = cy - dp(7) * countdown;
        label(c, shownTitle, titleX, titleY, maxTitle + dp(4), dp(17), titleColor, AndroidUtilities.bold(), Paint.Align.LEFT);
        if (badge > 0.01f) {
            final float bx = titleX + titleWidth + dp(5) + badgeSize / 2f;
            final float size = badgeSize * (0.5f + 0.5f * badge);
            icon(c, R.drawable.glassgram_badge_shape, bx, titleY, size,
                    Theme.multAlpha(Theme.getColor(Theme.key_chats_verifiedBackground, resourcesProvider), badge));
            icon(c, R.drawable.glassgram_badge_star, bx, titleY, size,
                    Theme.multAlpha(Theme.getColor(Theme.key_chats_verifiedCheck, resourcesProvider), badge));
        }
        if (countdown > 0.01f) {
            String line = GlassgramWinter.countdownText();
            if (line == null) line = LocaleController.formatString(R.string.GlassgramWinterCountdownDays, 15, "07:12:44");
            text.setTypeface(null);
            text.setTextSize(dp(11));
            final float lineWidth = Math.min(maxTitle, text.measureText(line));
            final float x = lerp(leftX, screen.centerX() - lineWidth / 2f, ios);
            label(c, line, x, cy + dp(10), maxTitle, dp(11), Theme.multAlpha(ColorUtils.blendARGB(titleColor, secondary, 0.5f), countdown),
                    null, Paint.Align.LEFT);
        }

        // The floating button: Telegram's is filled with the accent, the glass one is glass
        final float fab = 1f - value[HIDE_FAB];
        if (fab > 0.01f) {
            final float size = dp(48) * (0.7f + 0.3f * fab);
            final float fx = sr - dp(14) - dp(24), fy = sb - dp(14) - dp(24);
            piece.set(fx - size / 2f, fy - size / 2f, fx + size / 2f, fy + size / 2f);
            if (g < 0.99f) {
                fill.setColor(Theme.multAlpha(Theme.getColor(Theme.key_chats_actionBackground, resourcesProvider), fab * (1f - g)));
                fill.setShadowLayer(dp(6), 0, dp(2), Theme.multAlpha(Color.BLACK, 0.25f * fab * (1f - g)));
                c.drawCircle(fx, fy, size / 2f, fill);
                fill.clearShadowLayer();
            }
            glass(c, piece, size / 2f, 1f, fab * g);
            final int pencil = ColorUtils.blendARGB(Theme.getColor(Theme.key_chats_actionIcon, resourcesProvider), accent, g);
            icon(c, R.drawable.msg_edit, fx, fy, dp(22) * (0.7f + 0.3f * fab), Theme.multAlpha(pencil, fab));
        }
    }

    // --- The tab bar --------------------------------------------------------------------------------

    private static final int TAB_COMPACT = 0, TAB_SEARCH = 1;

    private float compactProgress() {
        final float enabled = value[TAB_COMPACT];
        if (enabled <= 0.001f) return 0f;
        postInvalidateOnAnimation();
        final float x = (SystemClock.uptimeMillis() % COMPACT_CYCLE) / (float) COMPACT_CYCLE;
        final float p;
        if (x < 0.36f) p = 0f;
        else if (x < 0.50f) p = CubicBezierInterpolator.EASE_BOTH.getInterpolation((x - 0.36f) / 0.14f);
        else if (x < 0.86f) p = 1f;
        else p = 1f - CubicBezierInterpolator.EASE_BOTH.getInterpolation((x - 0.86f) / 0.14f);
        return p * enabled;
    }

    private float compact;

    private void tabsBackdrop(Canvas c) {
        compact = compactProgress();
        wallpaper(c, 0.4f);
        final float sl = screen.left, sw = screen.width();
        // The list scrolls on as the bar turns into a circle
        final float y = screen.top + dp(8) - dp(30) * compact;
        for (int k = 0; k < 4; k++) {
            final float cy = y + dp(22) + k * dp(46);
            if (cy - dp(20) > screen.bottom) break;
            avatar(c, sl + dp(30), cy, dp(18), k + 1, LETTERS[(k + 1) % LETTERS.length]);
            bar(c, sl + dp(58), cy - dp(10), sw * (k % 2 == 0 ? 0.34f : 0.27f), dp(6), Theme.multAlpha(foreground, 0.8f));
            bar(c, sl + dp(58), cy + dp(4), sw * (k % 2 == 0 ? 0.48f : 0.55f), dp(5), Theme.multAlpha(secondary, 0.5f));
        }
    }

    private void tabsFront(Canvas c) {
        if (!(data instanceof List)) return;
        final List<?> tabs = (List<?>) data;
        final int count = tabs.size();
        if (count == 0) return;
        final float search = value[TAB_SEARCH];
        final float sl = screen.left, sr = screen.right, sb = screen.bottom;
        final float m = dp(10), barH = dp(58), gap = dp(8);
        final float barB = sb - m, barT = barB - barH;
        final float left = sl + m;
        final float fullRight = sr - m - (barH + gap) * search;
        final float compactRight = left + barH;
        final float right = lerp(fullRight, compactRight, compact);

        if (search > 0.01f) {
            final float size = barH * (0.6f + 0.4f * search);
            final float cx = sr - m - barH / 2f, cy = barB - barH / 2f;
            piece.set(cx - size / 2f, cy - size / 2f, cx + size / 2f, cy + size / 2f);
            glass(c, piece, size / 2f, 1f, search);
            icon(c, R.drawable.msg_search, cx, cy, dp(24) * (0.6f + 0.4f * search), Theme.multAlpha(foreground, search));
        }

        piece.set(left, barT, right, barB);
        glass(c, piece, barH / 2f, 1f, 1f);
        c.save();
        path.rewind();
        path.addRoundRect(piece, barH / 2f, barH / 2f, Path.Direction.CW);
        c.clipPath(path);
        final float width = (fullRight - left - dp(8)) / count;
        int selected = 0;
        for (int i = 0; i < count; i++) {
            if (tabAt(tabs, i) == GlassgramConfig.TAB_CHATS) selected = i;
        }
        final float selectedX = left + dp(4) + width * (selected + 0.5f);
        // The selection's lens, gone to the circle in the compact bar
        rect.set(lerp(selectedX - width / 2f + dp(1), left + dp(5), compact), barT + dp(5),
                lerp(selectedX + width / 2f - dp(1), compactRight - dp(5), compact), barB - dp(5));
        fill.setColor(Theme.multAlpha(accent, dark ? 0.22f : 0.14f));
        c.drawRoundRect(rect, rect.height() / 2f, rect.height() / 2f, fill);
        for (int i = 0; i < count; i++) {
            final int tab = tabAt(tabs, i);
            if (tab < 0) continue;
            final boolean isSelected = i == selected;
            final float alpha = isSelected ? 1f : 1f - compact;
            if (alpha <= 0.01f) continue;
            final float x = isSelected ? lerp(selectedX, left + barH / 2f, compact) : left + dp(4) + width * (i + 0.5f);
            final float iconY = isSelected ? lerp(barT + dp(22), barT + barH / 2f, compact) : barT + dp(22);
            icon(c, tabIcon(tab), x, iconY, dp(24), Theme.multAlpha(isSelected ? accent : foreground, alpha));
            final float labelAlpha = isSelected ? 1f - compact : alpha;
            if (labelAlpha > 0.01f) {
                label(c, LocaleController.getString(tabName(tab)), x, barB - dp(14), width - dp(4), dp(10.5f),
                        Theme.multAlpha(isSelected ? accent : secondary, labelAlpha), isSelected ? AndroidUtilities.bold() : null, Paint.Align.CENTER);
            }
        }
        c.restore();
    }

    private static int tabAt(List<?> tabs, int i) {
        final int index = LocaleController.isRTL ? tabs.size() - 1 - i : i;
        final Object tab = tabs.get(index);
        return tab instanceof Integer ? (Integer) tab : -1;
    }

    private static int tabIcon(int tab) {
        switch (tab) {
            case GlassgramConfig.TAB_NEWS: return R.drawable.tabs_news_24;
            case GlassgramConfig.TAB_CHATS: return R.drawable.msg_discussion;
            case GlassgramConfig.TAB_CONTACTS: return R.drawable.msg_contacts;
            case GlassgramConfig.TAB_CALLS: return R.drawable.msg_calls;
            case GlassgramConfig.TAB_SETTINGS: return R.drawable.msg_settings;
            default: return R.drawable.settings_account;
        }
    }

    private static int tabName(int tab) {
        switch (tab) {
            case GlassgramConfig.TAB_NEWS: return R.string.NewsTitle;
            case GlassgramConfig.TAB_CHATS: return R.string.MainTabsChats;
            case GlassgramConfig.TAB_CONTACTS: return R.string.MainTabsContacts;
            case GlassgramConfig.TAB_CALLS: return R.string.MainTabsCalls;
            case GlassgramConfig.TAB_SETTINGS: return R.string.Settings;
            default: return R.string.MainTabsProfile;
        }
    }

    // --- A chat: the message field and a menu ----------------------------------------------------

    private static final int SPLIT_INPUT = 0, GLASS_PANELS = 1;

    private void chatBackdrop(Canvas c) {
        wallpaper(c, 1f);
        final float sl = screen.left, sr = screen.right, st = screen.top, sw = screen.width();
        final int in = Theme.getColor(Theme.key_chat_inBubble, resourcesProvider);
        final int out = Theme.getColor(Theme.key_chat_outBubble, resourcesProvider);
        final int inText = Theme.multAlpha(Theme.getColor(Theme.key_chat_messageTextIn, resourcesProvider), 0.6f);
        final int outText = Theme.multAlpha(Theme.getColor(Theme.key_chat_messageTextOut, resourcesProvider), 0.6f);
        final int inTime = Theme.getColor(Theme.key_chat_inTimeText, resourcesProvider);
        final int outTime = Theme.getColor(Theme.key_chat_outTimeText, resourcesProvider);

        float w = sw * 0.6f;
        bubble(c, sl + dp(10), st + dp(12), sl + dp(10) + w, st + dp(56), in);
        bar(c, sl + dp(22), st + dp(23), w * 0.75f, dp(5), inText);
        bar(c, sl + dp(22), st + dp(35), w * 0.5f, dp(5), inText);
        label(c, "12:28", sl + dp(4) + w, st + dp(47), dp(40), dp(9.5f), inTime, null, Paint.Align.RIGHT);

        w = sw * 0.54f;
        bubble(c, sr - dp(10) - w, st + dp(64), sr - dp(10), st + dp(100), out);
        bar(c, sr - w, st + dp(77), w * 0.55f, dp(5), outText);
        label(c, "12:30 ✓✓", sr - dp(18), st + dp(90), dp(70), dp(9.5f), outTime, null, Paint.Align.RIGHT);

        w = sw * 0.68f;
        bubble(c, sl + dp(10), st + dp(108), sl + dp(10) + w, st + dp(160), in);
        bar(c, sl + dp(22), st + dp(120), w * 0.8f, dp(5), inText);
        bar(c, sl + dp(22), st + dp(132), w * 0.62f, dp(5), inText);
    }

    private void chatFront(Canvas c) {
        final float split = value[SPLIT_INPUT], panels = value[GLASS_PANELS];
        final float sl = screen.left, sr = screen.right, st = screen.top, sb = screen.bottom;

        // A message's menu: glass, or Telegram's opaque one
        final float menuW = dp(152), row = dp(34);
        piece.set(sr - dp(10) - menuW, st + dp(10), sr - dp(10), st + dp(10) + row * 3 + dp(8));
        glass(c, piece, dp(16), panels, 1f);
        final int[] menuIcons = {R.drawable.menu_reply, R.drawable.msg_copy, R.drawable.msg_forward};
        final int[] menuNames = {R.string.Reply, R.string.Copy, R.string.Forward};
        for (int i = 0; i < 3; i++) {
            final float cy = piece.top + dp(4) + row * (i + 0.5f);
            icon(c, menuIcons[i], piece.left + dp(22), cy, dp(20), foreground);
            label(c, LocaleController.getString(menuNames[i]), piece.left + dp(42), cy, menuW - dp(50), dp(13.5f), foreground, null, Paint.Align.LEFT);
        }

        // The message field: one bar, or the field and its two buttons apart
        final float h = dp(42), bottom = sb - dp(10), top = bottom - h;
        final float left = sl + dp(10), right = sr - dp(10), gap = dp(7);
        if (split < 0.99f) {
            piece.set(left, top, right, bottom);
            glass(c, piece, h / 2f, 1f, 1f - split);
        }
        if (split > 0.01f) {
            piece.set(left, top, left + h, bottom);
            glass(c, piece, h / 2f, 1f, split);
            piece.set(left + h + gap, top, right - h - gap, bottom);
            glass(c, piece, h / 2f, 1f, split);
            piece.set(right - h, top, right, bottom);
            glass(c, piece, h / 2f, 1f, split);
        }
        final float cy = (top + bottom) / 2f;
        icon(c, R.drawable.input_attach, left + h / 2f, cy, dp(22), Theme.multAlpha(foreground, 0.85f));
        icon(c, R.drawable.msg_send, right - h / 2f, cy, dp(22), accent);
        final float textX = lerp(left + h + dp(2), left + h + gap + dp(14), split);
        label(c, LocaleController.getString(R.string.TypeMessage), textX, cy, right - h - gap - textX - dp(8), dp(14), secondary, null, Paint.Align.LEFT);
    }

    private void bubble(Canvas c, float l, float t, float r, float b, int color) {
        fill.setColor(color);
        fill.setShadowLayer(dp(2), 0, dpf2(0.7f), Theme.multAlpha(Color.BLACK, dark ? 0.3f : 0.12f));
        rect.set(l, t, r, b);
        c.drawRoundRect(rect, dp(16), dp(16), fill);
        fill.clearShadowLayer();
    }

    // --- The material -------------------------------------------------------------------------------

    /** A colored wallpaper for the glass to blur: the theme's accent and two avatar colors as soft light. */
    private void wallpaper(Canvas c, float strength) {
        final int base = dark ? ColorUtils.blendARGB(surface, Color.BLACK, 0.25f) : ColorUtils.blendARGB(surface, background, 0.55f);
        c.drawColor(base);
        final float w = screen.width(), h = screen.height();
        glow(c, screen.left + w * 0.12f, screen.top + h * 0.18f, w * 0.55f, Theme.multAlpha(accent, (dark ? 0.55f : 0.40f) * strength));
        glow(c, screen.right - w * 0.06f, screen.top + h * 0.62f, w * 0.5f, Theme.multAlpha(avatarColor(4, false), (dark ? 0.45f : 0.35f) * strength));
        glow(c, screen.centerX() - w * 0.1f, screen.bottom + h * 0.15f, w * 0.45f, Theme.multAlpha(avatarColor(2, false), (dark ? 0.45f : 0.3f) * strength));
    }

    private void glow(Canvas c, float x, float y, float radius, int color) {
        fill.setShader(new RadialGradient(x, y, radius, color, color & 0x00FFFFFF, Shader.TileMode.CLAMP));
        c.drawCircle(x, y, radius, fill);
        fill.setShader(null);
    }

    /**
     * A glass surface: what is under it blurred, a tint, a sheen at the top and a rim lit from above.
     * {@code glassness} 0 is Telegram's opaque surface instead; {@code alpha} fades the whole of it.
     */
    private void glass(Canvas c, RectF r, float radius, float glassness, float alpha) {
        if (alpha <= 0.01f || r.width() <= 0 || r.height() <= 0) return;
        final int layer = alpha < 0.99f
                ? c.saveLayerAlpha(r.left - dp(10), r.top - dp(10), r.right + dp(10), r.bottom + dp(12), (int) (255 * alpha)) : -1;
        path.rewind();
        path.addRoundRect(r, radius, radius, Path.Direction.CW);
        final int solid = dark ? ColorUtils.blendARGB(surface, Color.WHITE, 0.07f) : surface;
        fill.setColor(solid);
        fill.setShadowLayer(dp(8), 0, dp(3), Theme.multAlpha(Color.BLACK, dark ? 0.4f : 0.13f));
        c.drawPath(path, fill);
        fill.clearShadowLayer();
        if (blur && glassness > 0.01f) {
            c.save();
            c.clipPath(path);
            c.drawRenderNode(blurred);
            c.restore();
        }
        final int clear = !blur ? Theme.multAlpha(solid, 0.9f)
                : dark ? Theme.multAlpha(ColorUtils.blendARGB(surface, Color.WHITE, 0.18f), 0.45f) : Theme.multAlpha(Color.WHITE, 0.5f);
        fill.setColor(ColorUtils.blendARGB(solid, clear, glassness));
        c.drawPath(path, fill);
        if (glassness > 0.01f) {
            fill.setShader(new LinearGradient(0, r.top, 0, r.top + r.height() * 0.6f,
                    Theme.multAlpha(Color.WHITE, (dark ? 0.12f : 0.35f) * glassness), 0, Shader.TileMode.CLAMP));
            c.drawPath(path, fill);
            fill.setShader(null);
        }
        final float width = dpf2(1f);
        stroke.setStrokeWidth(width);
        rect.set(r);
        rect.inset(width / 2f, width / 2f);
        final float rimRadius = Math.max(0, radius - width / 2f);
        if (glassness > 0.01f) {
            stroke.setShader(new LinearGradient(0, r.top, 0, r.bottom,
                    Theme.multAlpha(Color.WHITE, (dark ? 0.36f : 0.95f) * glassness),
                    Theme.multAlpha(Color.WHITE, (dark ? 0.05f : 0.25f) * glassness), Shader.TileMode.CLAMP));
            c.drawRoundRect(rect, rimRadius, rimRadius, stroke);
            stroke.setShader(null);
        }
        if (glassness < 0.99f) {
            stroke.setColor(Theme.multAlpha(divider, 0.6f * (1f - glassness)));
            c.drawRoundRect(rect, rimRadius, rimRadius, stroke);
        }
        if (layer != -1) c.restoreToCount(layer);
    }

    private int avatarColor(int i, boolean second) {
        final int[] keys = second ? Theme.keys_avatar_background2 : Theme.keys_avatar_background;
        return Theme.getColor(keys[i % keys.length], resourcesProvider);
    }

    private void avatar(Canvas c, float x, float y, float radius, int index, String letter) {
        fill.setShader(new LinearGradient(x, y - radius, x, y + radius,
                avatarColor(index, true), avatarColor(index, false), Shader.TileMode.CLAMP));
        c.drawCircle(x, y, radius, fill);
        fill.setShader(null);
        label(c, letter, x, y, radius * 2, radius * 0.9f, Color.WHITE, AndroidUtilities.bold(), Paint.Align.CENTER);
    }

    private void bar(Canvas c, float x, float y, float width, float height, int color) {
        round(c, x, y, x + width, y + height, height / 2f, color);
    }

    // --- The plain cards: the font and a message --------------------------------------------------

    private void round(Canvas c, float l, float t, float r, float b, float radius, int color) {
        if (r <= l || b <= t) return;
        fill.setStyle(Paint.Style.FILL);
        fill.setColor(color);
        rect.set(l, t, r, b);
        c.drawRoundRect(rect, radius, radius, fill);
    }

    private void frame(Canvas c, float l, float t, float r, float b, float radius, int color) {
        if (r <= l || b <= t) return;
        stroke.setShader(null);
        stroke.setStrokeWidth(Math.max(1, dpf2(0.65f)));
        stroke.setColor(color);
        rect.set(l, t, r, b);
        c.drawRoundRect(rect, radius, radius, stroke);
    }

    private void label(Canvas c, CharSequence value, float x, float centerY, float maxWidth, int size, int color, Typeface typeface, boolean centered) {
        label(c, value, x, centerY, maxWidth, dp(size), color, typeface, centered ? Paint.Align.CENTER : Paint.Align.LEFT);
    }

    private void label(Canvas c, CharSequence value, float x, float centerY, float maxWidth, float sizePx, int color, Typeface typeface, Paint.Align align) {
        if (maxWidth <= 0 || value == null) return;
        text.setTypeface(typeface);
        text.setTextSize(sizePx);
        text.setColor(color);
        text.setTextAlign(align);
        CharSequence fitted = TextUtils.ellipsize(value, text, maxWidth, TextUtils.TruncateAt.END);
        c.drawText(fitted.toString(), x, centerY - (text.ascent() + text.descent()) / 2f, text);
    }

    private void icon(Canvas c, int res, float x, float y, float size, int color) {
        Drawable d = icons.get(res);
        if (d == null) {
            d = getContext().getDrawable(res);
            if (d == null) return;
            d = d.mutate();
            icons.put(res, d);
        }
        d.setTint(color);
        d.setBounds(Math.round(x - size / 2f), Math.round(y - size / 2f), Math.round(x + size / 2f), Math.round(y + size / 2f));
        d.draw(c);
    }

    private void drawMessage(Canvas c, float l, float t, float r, float b) {
        float left = l + dp(14), top = t + dp(14), right = r - dp(14), bottom = b - dp(14);
        int bubble = Theme.getColor(Theme.key_chat_inBubble, resourcesProvider);
        round(c, left, top, right, bottom, dp(14), bubble);
        if (!flag(1)) {
            path.rewind();
            path.moveTo(left + dp(7), bottom - dp(15));
            path.lineTo(left - dp(5), bottom);
            path.lineTo(left + dp(12), bottom);
            path.close();
            fill.setColor(bubble);
            c.drawPath(path, fill);
        }
        int messageText = Theme.getColor(Theme.key_chat_messageTextIn, resourcesProvider);
        int timeText = Theme.getColor(Theme.key_chat_inTimeText, resourcesProvider);
        label(c, title, left + dp(12), top + dp(18), right - left - dp(24), 14, messageText, null, false);
        if (flag(2)) {
            icon(c, R.drawable.msg_edit, right - dp(48), bottom - dp(12), dp(13), timeText);
        } else {
            label(c, subtitle, right - dp(105), bottom - dp(12), dp(60), 10, timeText, null, false);
        }
        label(c, "12:30", right - dp(24), bottom - dp(12), dp(40), 10, timeText, null, true);
    }
}
