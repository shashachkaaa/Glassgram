package org.telegram.ui;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.GlassgramConfig;
import org.telegram.messenger.GlassgramFonts;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.GlassgramPreferencesFragment;
import org.telegram.ui.Components.GlassgramSettingsCells;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.Locale;

/**
 * glassGram Universe — functional local-first customization workspace.
 * Theme DNA is portable JSON; snapshots and collections contain restorable DNA documents.
 */
public class GlassgramUniverseActivity extends GlassgramPreferencesFragment {
    private static final int ID_LAB = 8100;
    private static final int ID_LIVE = 8101;
    private static final int ID_DNA_EXPORT = 8102;
    private static final int ID_DNA_IMPORT = 8103;
    private static final int ID_MOTION = 8104;
    private static final int ID_MUSEUM = 8105;
    private static final int ID_COLLECTIONS = 8106;
    private static final int ID_LAYOUT = 8107;
    private static final int ID_CONSOLE = 8108;
    private static final int ID_COMPANION = 8109;
    private static final int ID_SHARE = 8110;

    private static final int REQUEST_IMPORT_DNA = 8111;
    private static final int REQUEST_EXPORT_DNA = 8112;

    private static final int[] ACCENTS = {
            0xFF8E8E93, 0xFF6D9EEB, 0xFF9B7DE3, 0xFFE58BA8,
            0xFF55BFA5, 0xFFE0AE57, 0xFF4F9DB8, 0xFFDA765E
    };
    private static final String[] ACCENT_NAMES = {
            "Графит", "Синий", "Фиолетовый", "Розовый",
            "Мятный", "Золотой", "Океан", "Коралл"
    };
    private static final String[] MOTION_NAMES = {
            "Системный", "Плавный", "Минимальный"
    };
    private static final int[] THEME_ACCENT_KEYS = {
            Theme.key_windowBackgroundWhiteBlueText,
            Theme.key_windowBackgroundWhiteBlueText2,
            Theme.key_windowBackgroundWhiteBlueText3,
            Theme.key_windowBackgroundWhiteBlueText4,
            Theme.key_windowBackgroundWhiteBlueText5,
            Theme.key_windowBackgroundWhiteBlueText6,
            Theme.key_windowBackgroundWhiteBlueText7,
            Theme.key_windowBackgroundWhiteBlueButton,
            Theme.key_windowBackgroundWhiteBlueIcon,
            Theme.key_windowBackgroundWhiteValueText,
            Theme.key_windowBackgroundWhiteLinkText,
            Theme.key_actionBarTabLine
    };

    @Override
    protected CharSequence getTitle() {
        return "glassGram Universe";
    }

    /**
     * Rebuilds the UniversalFragment list after local settings or collection changes.
     * UniversalAdapter.update() defers safely when RecyclerView is computing its layout.
     */
    private void refresh() {
        if (listView != null && listView.adapter != null) {
            listView.adapter.update(false);
        }
    }

    @Override
    protected void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        final boolean live = GlassgramConfig.getInt("universeLiveCustomization", 0) == 1;
        final boolean smart = GlassgramConfig.getInt("universeSmartLayout", 1) == 1;
        final int accent = GlassgramConfig.getInt("universeAccentColor", ACCENTS[0]);

        String activeThemeKey = Theme.getActiveTheme() == null ? "" : Theme.getActiveTheme().getKey();
        boolean themeChanged = !activeThemeKey.equals(GlassgramConfig.getString("universeAccentThemeKey", ""));
        if (live && (GlassgramConfig.getInt("universeAccentAppliedColor", 0) != accent || themeChanged)) {
            applyAccentColor(accent, true);
        } else if (live) {
            // Re-apply in memory when the current theme screen is reconstructed.
            for (int key : THEME_ACCENT_KEYS) Theme.setColor(key, accent, false);
        }

        items.add(UItem.asCustom(createHeroView(live, smart, accent)));
        items.add(GlassgramSettingsCells.Header.main("Персонализация"));
        items.add(UItem.asCheck(ID_LIVE, "Live Customization").setChecked(live));
        items.add(UItem.asShadow("Акцентный цвет применяется к системным цветам интерфейса glassGram и сохраняется в текущей теме."));
        items.add(UItem.asButton(ID_MOTION, "Glass Motion", MOTION_NAMES[clamp(GlassgramConfig.getInt("universeMotion", 0), 0, MOTION_NAMES.length - 1)]));
        items.add(UItem.asCheck(ID_LAYOUT, "Smart Layout").setChecked(smart));
        items.add(UItem.asShadow("Адаптирует карточку Universe и отступы под ширину экрана."));

        items.add(GlassgramSettingsCells.Header.main("Тема и резервные копии"));
        items.add(UItem.asButton(ID_DNA_EXPORT, "Экспорт Theme DNA", "Сохранить файл темы в формате JSON"));
        items.add(UItem.asButton(ID_DNA_IMPORT, "Импорт Theme DNA", "Восстановить оформление из JSON-файла"));
        items.add(UItem.asButton(ID_MUSEUM, "Profile Museum", "Снимки оформления · " + readArray("universeProfileMuseum").length() + "/30"));
        items.add(UItem.asButton(ID_COLLECTIONS, "Glass Collections", "Коллекции сохранённых тем и пресетов"));

        items.add(GlassgramSettingsCells.Header.main("Инструменты"));
        items.add(UItem.asButton(ID_LAB, "Glass Lab", "Предпросмотр, эксперименты и сброс настроек Universe"));
        items.add(UItem.asButton(ID_CONSOLE, "Developer Console", "Диагностика устройства и текущей конфигурации"));
        items.add(UItem.asButton(ID_COMPANION, "Glass Companion", "Справка по функциям и способам их применения"));
        items.add(UItem.asButton(ID_SHARE, "Glass Share", "Поделиться текущей темой через другое приложение"));
        items.add(UItem.asShadow("Снимки и коллекции хранятся локально. Theme DNA можно переносить между устройствами вручную."));
    }

    @Override
    protected boolean onLongClick(UItem item, View view, int position, float x, float y) {
        if (item.id == ID_MUSEUM) {
            saveMuseumSnapshot();
            refresh();
            return true;
        }
        if (item.id == ID_COLLECTIONS) {
            addCollection();
            return true;
        }
        return false;
    }

    @Override
    protected void onClick(UItem item, View view, int position, float x, float y) {
        switch (item.id) {
            case ID_LAB:
                showLab();
                break;
            case ID_LIVE:
                toggleLiveCustomization();
                break;
            case ID_DNA_EXPORT:
                exportThemeDna();
                break;
            case ID_DNA_IMPORT:
                importThemeDna();
                break;
            case ID_MOTION:
                showMotionPicker();
                break;
            case ID_MUSEUM:
                showMuseum();
                break;
            case ID_COLLECTIONS:
                showCollections();
                break;
            case ID_LAYOUT:
                GlassgramConfig.putInt("universeSmartLayout",
                        GlassgramConfig.getInt("universeSmartLayout", 1) == 1 ? 0 : 1);
                refresh();
                break;
            case ID_CONSOLE:
                showDeveloperConsole();
                break;
            case ID_COMPANION:
                showCompanion();
                break;
            case ID_SHARE:
                shareThemeDna();
                break;
        }
    }

    private View createHeroView(boolean live, boolean smart, int accent) {
        Context context = getParentActivity();
        FrameLayout card = new FrameLayout(context);
        int widthDp = context.getResources().getConfiguration().screenWidthDp;
        boolean wide = widthDp >= 600;
        int height = smart ? (wide ? 174 : 154) : (wide ? 156 : 138);

        int top = ColorUtilsBlend(accent, 0xFF252A35, 0.30f);
        int bottom = ColorUtilsBlend(accent, 0xFF11151D, 0.82f);
        GradientDrawable background = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{top, ColorUtilsBlend(top, bottom, 0.55f), bottom});
        background.setCornerRadius(AndroidUtilities.dp(24));
        background.setStroke(AndroidUtilities.dp(1), Color.argb(48, 255, 255, 255));
        card.setBackground(background);
        card.setClipToOutline(true);

        LinearLayout content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setGravity(Gravity.CENTER_VERTICAL);
        content.setPadding(AndroidUtilities.dp(smart ? 22 : 18), AndroidUtilities.dp(16),
                AndroidUtilities.dp(smart ? 22 : 18), AndroidUtilities.dp(16));

        TextView eyebrow = new TextView(context);
        eyebrow.setText("THE GLASS EXPERIENCE");
        eyebrow.setTextColor(Color.argb(190, 255, 255, 255));
        eyebrow.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 10);
        eyebrow.setLetterSpacing(0.16f);
        eyebrow.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        content.addView(eyebrow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView title = new TextView(context);
        title.setText("glassGram Universe");
        title.setTextColor(Color.WHITE);
        title.setTextSize(TypedValue.COMPLEX_UNIT_DIP, wide ? 27 : 24);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        titleParams.topMargin = AndroidUtilities.dp(5);
        content.addView(title, titleParams);

        TextView subtitle = new TextView(context);
        subtitle.setText("Собери свой интерфейс. Сохрани стиль. Перенеси его куда угодно.");
        subtitle.setTextColor(Color.argb(220, 245, 247, 252));
        subtitle.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        subtitle.setMaxLines(2);
        subtitle.setLineSpacing(AndroidUtilities.dp(2), 1f);
        LinearLayout.LayoutParams subtitleParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subtitleParams.topMargin = AndroidUtilities.dp(5);
        content.addView(subtitle, subtitleParams);

        LinearLayout chips = new LinearLayout(context);
        chips.setOrientation(LinearLayout.HORIZONTAL);
        chips.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams chipsParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        chipsParams.topMargin = AndroidUtilities.dp(12);
        content.addView(chips, chipsParams);
        addHeroChip(chips, live ? "ACCENT ON" : "ACCENT OFF", live ? accent : 0xFF6E7480);
        addHeroChip(chips, smart ? "SMART LAYOUT" : "COMPACT", 0xFF667C9C);
        addHeroChip(chips, "LOCAL DNA", 0xFF647C75);

        card.addView(content, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        card.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, AndroidUtilities.dp(height)));
        return card;
    }

    private void addHeroChip(LinearLayout parent, String label, int color) {
        TextView chip = new TextView(getParentActivity());
        chip.setText(label);
        chip.setTextColor(Color.WHITE);
        chip.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 9);
        chip.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        chip.setGravity(Gravity.CENTER);
        chip.setPadding(AndroidUtilities.dp(9), AndroidUtilities.dp(5),
                AndroidUtilities.dp(9), AndroidUtilities.dp(5));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.argb(66, Color.red(color), Color.green(color), Color.blue(color)));
        bg.setCornerRadius(AndroidUtilities.dp(20));
        bg.setStroke(AndroidUtilities.dp(1), Color.argb(90, 255, 255, 255));
        chip.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = AndroidUtilities.dp(6);
        parent.addView(chip, lp);
    }

    private static int ColorUtilsBlend(int first, int second, float amount) {
        float t = Math.max(0f, Math.min(1f, amount));
        return Color.rgb(
                Math.round(Color.red(first) * (1f - t) + Color.red(second) * t),
                Math.round(Color.green(first) * (1f - t) + Color.green(second) * t),
                Math.round(Color.blue(first) * (1f - t) + Color.blue(second) * t));
    }

    private void toggleLiveCustomization() {
        boolean enabled = GlassgramConfig.getInt("universeLiveCustomization", 0) != 1;
        GlassgramConfig.putInt("universeLiveCustomization", enabled ? 1 : 0);
        if (enabled) {
            showAccentPicker();
        } else {
            restoreAccentColor(true);
            Toast.makeText(getParentActivity(), "Фирменный акцент отключён", Toast.LENGTH_SHORT).show();
        }
        refresh();
    }

    private void showAccentPicker() {
        final int selectedColor = GlassgramConfig.getInt("universeAccentColor", ACCENTS[0]);
        String[] labels = new String[ACCENTS.length];
        int selected = 0;
        for (int i = 0; i < ACCENTS.length; i++) {
            labels[i] = ACCENT_NAMES[i] + "  ·  " + String.format(Locale.US, "#%06X", ACCENTS[i] & 0xFFFFFF);
            if (ACCENTS[i] == selectedColor) selected = i;
        }
        new AlertDialog.Builder(getParentActivity())
                .setTitle("Фирменный акцент")
                .setItems(labels, (dialog, which) -> {
                    GlassgramConfig.putInt("universeAccentColor", ACCENTS[which]);
                    applyAccentColor(ACCENTS[which], true);
                    Toast.makeText(getParentActivity(), "Акцент применён к интерфейсу", Toast.LENGTH_SHORT).show();
                    refresh();
                })
                .setNeutralButton("Сбросить цвет", (dialog, which) -> {
                    GlassgramConfig.putInt("universeAccentColor", ACCENTS[0]);
                    applyAccentColor(ACCENTS[0], true);
                    refresh();
                })
                .setNegativeButton("Закрыть", null)
                .show();
    }

    private void applyAccentColor(int color, boolean saveTheme) {
        try {
            String activeThemeKey = Theme.getActiveTheme() == null ? "" : Theme.getActiveTheme().getKey();
            boolean sameTheme = activeThemeKey.equals(GlassgramConfig.getString("universeAccentThemeKey", ""));
            if (GlassgramConfig.getInt("universeAccentOriginalReady", 0) != 1 || !sameTheme) {
                for (int key : THEME_ACCENT_KEYS) {
                    GlassgramConfig.putInt("universeAccentOriginal_" + key, Theme.getColor(key));
                }
                GlassgramConfig.putInt("universeAccentOriginalReady", 1);
                GlassgramConfig.putString("universeAccentThemeKey", activeThemeKey);
            }
            for (int key : THEME_ACCENT_KEYS) {
                Theme.setColor(key, color, false);
            }
            GlassgramConfig.putInt("universeAccentAppliedColor", color);
            if (saveTheme && Theme.getActiveTheme() != null) {
                Theme.saveCurrentTheme(Theme.getActiveTheme(), true, false, false);
            }
            notifyThemeChanged();
        } catch (Exception e) {
            Toast.makeText(getParentActivity(), "Не удалось применить акцент к текущей теме", Toast.LENGTH_LONG).show();
        }
    }

    private void restoreAccentColor(boolean saveTheme) {
        if (GlassgramConfig.getInt("universeAccentOriginalReady", 0) != 1) {
            return;
        }
        try {
            String activeThemeKey = Theme.getActiveTheme() == null ? "" : Theme.getActiveTheme().getKey();
            boolean sameTheme = activeThemeKey.equals(GlassgramConfig.getString("universeAccentThemeKey", ""));
            if (sameTheme) {
                for (int key : THEME_ACCENT_KEYS) {
                    Theme.setColor(key, GlassgramConfig.getInt("universeAccentOriginal_" + key, Theme.getColor(key)), false);
                }
            }
            GlassgramConfig.putInt("universeAccentAppliedColor", 0);
            GlassgramConfig.putInt("universeAccentOriginalReady", 0);
            GlassgramConfig.putString("universeAccentThemeKey", "");
            if (saveTheme && Theme.getActiveTheme() != null) {
                Theme.saveCurrentTheme(Theme.getActiveTheme(), true, false, false);
            }
            notifyThemeChanged();
        } catch (Exception e) {
            Toast.makeText(getParentActivity(), "Не удалось восстановить исходные цвета темы", Toast.LENGTH_LONG).show();
        }
    }

    private void notifyThemeChanged() {
        getNotificationCenter().postNotificationName(NotificationCenter.updateInterfaces, MessagesController.UPDATE_MASK_NAME);
        NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.needCheckSystemBarColors);
        refresh();
    }

    private void showMotionPicker() {
        int selected = clamp(GlassgramConfig.getInt("universeMotion", 0), 0, MOTION_NAMES.length - 1);
        new AlertDialog.Builder(getParentActivity())
                .setTitle("Профиль анимации")
                .setItems(MOTION_NAMES, (dialog, which) -> {
                    GlassgramConfig.putInt("universeMotion", which);
                    if (which == 0) {
                        if (GlassgramConfig.getInt("universeMotionOriginalSaved", 0) == 1) {
                            GlassgramConfig.iosTransitions = GlassgramConfig.getInt("universeMotionOriginalTransitions", 1) == 1;
                            GlassgramConfig.putBoolean("iosTransitions", GlassgramConfig.iosTransitions);
                        }
                        GlassgramConfig.putInt("universeMotionOriginalSaved", 0);
                    } else {
                        if (GlassgramConfig.getInt("universeMotionOriginalSaved", 0) != 1) {
                            GlassgramConfig.putInt("universeMotionOriginalTransitions", GlassgramConfig.iosTransitions ? 1 : 0);
                            GlassgramConfig.putInt("universeMotionOriginalSaved", 1);
                        }
                        GlassgramConfig.iosTransitions = which == 1;
                        GlassgramConfig.putBoolean("iosTransitions", GlassgramConfig.iosTransitions);
                    }
                    notifyThemeChanged();
                    Toast.makeText(getParentActivity(), "Профиль движения сохранён", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("Отмена", null)
                .show();
    }

    private JSONObject createThemeDna() {
        JSONObject json = new JSONObject();
        try {
            json.put("format", "glassgram-theme-dna");
            json.put("version", 2);
            json.put("createdAt", System.currentTimeMillis());
            json.put("accentColor", GlassgramConfig.getInt("universeAccentColor", ACCENTS[0]));
            json.put("liveCustomization", GlassgramConfig.getInt("universeLiveCustomization", 0) == 1);
            json.put("motion", GlassgramConfig.getInt("universeMotion", 0));
            json.put("smartLayout", GlassgramConfig.getInt("universeSmartLayout", 1) == 1);
            json.put("glassHeader", GlassgramConfig.glassHeader);
            json.put("iosChatsHeader", GlassgramConfig.iosChatsHeader);
            json.put("glassPanels", GlassgramConfig.glassPanels);
            json.put("splitInput", GlassgramConfig.splitInput);
            json.put("iosTransitions", GlassgramConfig.iosTransitions);
            json.put("nftBubbles", GlassgramConfig.showCollectibleUsernameBubbles);
            json.put("headerBadge", GlassgramConfig.headerBadge);
            json.put("hideStories", GlassgramConfig.hideStories);
            json.put("hideFloatingButton", GlassgramConfig.hideFloatingButton);
            json.put("musicPlayer", GlassgramConfig.musicPlayer);
            json.put("font", GlassgramConfig.font);
            json.put("nftBubbleColors", exportNftBubbleColors());
        } catch (JSONException ignored) {
        }
        return json;
    }

    private void exportThemeDna() {
        try {
            Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("application/json");
            intent.putExtra(Intent.EXTRA_TITLE, "glassgram-theme-dna.json");
            startActivityForResult(intent, REQUEST_EXPORT_DNA);
        } catch (Exception e) {
            Toast.makeText(getParentActivity(), "Не удалось открыть сохранение файла", Toast.LENGTH_SHORT).show();
        }
    }

    private void importThemeDna() {
        try {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("application/json");
            startActivityForResult(intent, REQUEST_IMPORT_DNA);
        } catch (Exception e) {
            Toast.makeText(getParentActivity(), "Не удалось открыть выбор файла", Toast.LENGTH_SHORT).show();
        }
    }

    private void shareThemeDna() {
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType("application/json");
        send.putExtra(Intent.EXTRA_SUBJECT, "glassGram Theme DNA");
        send.putExtra(Intent.EXTRA_TEXT, createThemeDna().toString());
        try {
            getParentActivity().startActivity(Intent.createChooser(send, "Поделиться Theme DNA"));
        } catch (Exception e) {
            Toast.makeText(getParentActivity(), "Не удалось открыть меню отправки", Toast.LENGTH_SHORT).show();
        }
    }

    private void applyThemeDna(JSONObject json) throws JSONException {
        int version = json.optInt("version", 1);
        if (version < 1 || version > 2 || !"glassgram-theme-dna".equals(json.optString("format"))) {
            throw new JSONException("Unsupported Theme DNA");
        }

        int accent = json.optInt("accentColor", ACCENTS[0]);
        if (Color.alpha(accent) == 0) accent = 0xFF000000 | (accent & 0x00FFFFFF);
        GlassgramConfig.putInt("universeAccentColor", accent);
        GlassgramConfig.putInt("universeMotion", clamp(json.optInt("motion", 0), 0, MOTION_NAMES.length - 1));
        GlassgramConfig.putInt("universeLiveCustomization", json.optBoolean("liveCustomization", false) ? 1 : 0);
        GlassgramConfig.putInt("universeSmartLayout", json.optBoolean("smartLayout", true) ? 1 : 0);

        setConfigBoolean("glassHeader", json, "glassHeader", GlassgramConfig.glassHeader);
        setConfigBoolean("iosChatsHeader", json, "iosChatsHeader", GlassgramConfig.iosChatsHeader);
        setConfigBoolean("glassPanels", json, "glassPanels", GlassgramConfig.glassPanels);
        setConfigBoolean("splitInput", json, "splitInput", GlassgramConfig.splitInput);
        setConfigBoolean("iosTransitions", json, "iosTransitions", GlassgramConfig.iosTransitions);
        setConfigBoolean("showCollectibleUsernameBubbles", json, "nftBubbles", GlassgramConfig.showCollectibleUsernameBubbles);
        setConfigBoolean("headerBadge", json, "headerBadge", GlassgramConfig.headerBadge);
        setConfigBoolean("hideStories", json, "hideStories", GlassgramConfig.hideStories);
        setConfigBoolean("hideFloatingButton", json, "hideFloatingButton", GlassgramConfig.hideFloatingButton);
        setConfigBoolean("musicPlayer", json, "musicPlayer", GlassgramConfig.musicPlayer);

        if (json.has("font")) {
            String font = json.optString("font", GlassgramConfig.font);
            boolean installedFont = GlassgramFonts.SYSTEM.equals(font)
                    || GlassgramFonts.index(font) > 0
                    || GlassgramFonts.customIds().contains(font);
            if (font.length() <= 80 && installedFont) {
                GlassgramConfig.font = font;
                GlassgramConfig.putString("font", font);
            }
        }
        importNftBubbleColors(json.optJSONArray("nftBubbleColors"));

        if (GlassgramConfig.getInt("universeLiveCustomization", 0) == 1) {
            applyAccentColor(accent, true);
        } else {
            restoreAccentColor(true);
        }
        notifyThemeChanged();
    }

    private JSONArray exportNftBubbleColors() {
        JSONArray result = new JSONArray();
        TLRPC.User self = MessagesController.getInstance(currentAccount).getUser(getUserConfig().clientUserId);
        if (self == null || self.usernames == null) return result;
        for (TLRPC.TL_username username : self.usernames) {
            if (username == null || !username.active || username.editable || TextUtils.isEmpty(username.username)) continue;
            JSONObject item = new JSONObject();
            try {
                item.put("username", username.username);
                item.put("color", GlassgramConfig.getInt("nftBubbleColor_" + username.username, 0xFF8E8E93));
                result.put(item);
            } catch (JSONException ignored) {
            }
        }
        return result;
    }

    private void importNftBubbleColors(JSONArray colors) {
        if (colors == null) return;
        HashSet<String> allowed = new HashSet<>();
        TLRPC.User self = MessagesController.getInstance(currentAccount).getUser(getUserConfig().clientUserId);
        if (self != null && self.usernames != null) {
            for (TLRPC.TL_username username : self.usernames) {
                if (username != null && username.active && !username.editable && !TextUtils.isEmpty(username.username)) {
                    allowed.add(username.username);
                }
            }
        }
        for (int i = 0; i < colors.length(); i++) {
            JSONObject item = colors.optJSONObject(i);
            if (item == null) continue;
            String username = item.optString("username", "");
            if (!username.matches("[A-Za-z0-9_]{1,32}") || !allowed.contains(username)) continue;
            int color = item.optInt("color", 0xFF8E8E93);
            if (Color.alpha(color) == 0) color = 0xFF000000 | (color & 0x00FFFFFF);
            GlassgramConfig.putInt("nftBubbleColor_" + username, color);
        }
    }

    private void setConfigBoolean(String key, JSONObject json, String jsonKey, boolean fallback) {
        boolean value = json.optBoolean(jsonKey, fallback);
        switch (key) {
            case "glassHeader": GlassgramConfig.glassHeader = value; break;
            case "iosChatsHeader": GlassgramConfig.iosChatsHeader = value; break;
            case "glassPanels": GlassgramConfig.glassPanels = value; break;
            case "splitInput": GlassgramConfig.splitInput = value; break;
            case "iosTransitions": GlassgramConfig.iosTransitions = value; break;
            case "showCollectibleUsernameBubbles": GlassgramConfig.showCollectibleUsernameBubbles = value; break;
            case "headerBadge": GlassgramConfig.headerBadge = value; break;
            case "hideStories": GlassgramConfig.hideStories = value; break;
            case "hideFloatingButton": GlassgramConfig.hideFloatingButton = value; break;
            case "musicPlayer": GlassgramConfig.musicPlayer = value; break;
        }
        GlassgramConfig.putBoolean(key, value);
    }

    private void showMuseum() {
        JSONArray snapshots = readArray("universeProfileMuseum");
        if (snapshots.length() == 0) {
            new AlertDialog.Builder(getParentActivity())
                    .setTitle("Profile Museum")
                    .setMessage("Здесь хранятся снимки оформления. Создай первый снимок, чтобы позже восстановить все сохранённые параметры.")
                    .setPositiveButton("Сохранить снимок", (d, w) -> saveMuseumSnapshot())
                    .setNegativeButton("Закрыть", null)
                    .show();
            return;
        }
        String[] names = new String[snapshots.length()];
        for (int i = 0; i < snapshots.length(); i++) {
            JSONObject item = snapshots.optJSONObject(i);
            names[i] = item == null ? "Повреждённый снимок" : item.optString("name", "Снимок " + (i + 1));
        }
        new AlertDialog.Builder(getParentActivity())
                .setTitle("Profile Museum · " + snapshots.length())
                .setItems(names, (dialog, which) -> showSnapshotActions(which))
                .setPositiveButton("Новый снимок", (d, w) -> saveMuseumSnapshot())
                .setNeutralButton("Экспорт", (d, w) -> shareText("glassGram Profile Museum", snapshots.toString()))
                .setNegativeButton("Закрыть", null)
                .show();
    }

    private void saveMuseumSnapshot() {
        JSONArray snapshots = readArray("universeProfileMuseum");
        JSONObject snapshot = createThemeDna();
        try {
            snapshot.put("name", new SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault()).format(new Date()));
            snapshots.put(snapshot);
            while (snapshots.length() > 30) snapshots.remove(0);
            GlassgramConfig.putString("universeProfileMuseum", snapshots.toString());
            Toast.makeText(getParentActivity(), "Снимок оформления сохранён", Toast.LENGTH_SHORT).show();
            refresh();
        } catch (JSONException e) {
            Toast.makeText(getParentActivity(), "Не удалось сохранить снимок", Toast.LENGTH_SHORT).show();
        }
    }

    private void showSnapshotActions(int index) {
        JSONArray snapshots = readArray("universeProfileMuseum");
        JSONObject snapshot = snapshots.optJSONObject(index);
        if (snapshot == null) return;
        String name = snapshot.optString("name", "Снимок");
        new AlertDialog.Builder(getParentActivity())
                .setTitle(name)
                .setMessage("Восстановить все параметры, сохранённые в этом снимке? Текущие настройки будут заменены.")
                .setPositiveButton("Применить", (d, w) -> {
                    try {
                        applyThemeDna(snapshot);
                        Toast.makeText(getParentActivity(), "Снимок восстановлен", Toast.LENGTH_SHORT).show();
                    } catch (Exception e) {
                        Toast.makeText(getParentActivity(), "Не удалось восстановить снимок", Toast.LENGTH_LONG).show();
                    }
                })
                .setNeutralButton("Переименовать", (d, w) -> renameArrayEntry("universeProfileMuseum", index, "name", name))
                .setNegativeButton("Удалить", (d, w) -> {
                    JSONArray current = readArray("universeProfileMuseum");
                    if (index >= 0 && index < current.length()) current.remove(index);
                    GlassgramConfig.putString("universeProfileMuseum", current.toString());
                    refresh();
                })
                .show();
    }

    private void showCollections() {
        JSONArray collections = readArray("universeCollections");
        if (collections.length() == 0) {
            new AlertDialog.Builder(getParentActivity())
                    .setTitle("Glass Collections")
                    .setMessage("Создай коллекцию — в неё сохранится копия текущего Theme DNA. Коллекции можно применять, переименовывать, экспортировать и удалять.")
                    .setPositiveButton("Создать коллекцию", (d, w) -> addCollection())
                    .setNegativeButton("Закрыть", null)
                    .show();
            return;
        }
        String[] names = new String[collections.length()];
        for (int i = 0; i < collections.length(); i++) {
            JSONObject item = collections.optJSONObject(i);
            names[i] = item == null ? "Повреждённая коллекция" : item.optString("name", "Коллекция " + (i + 1));
        }
        new AlertDialog.Builder(getParentActivity())
                .setTitle("Glass Collections · " + collections.length())
                .setItems(names, (dialog, which) -> showCollectionActions(which))
                .setPositiveButton("Добавить", (d, w) -> addCollection())
                .setNeutralButton("Экспорт всех", (d, w) -> shareText("glassGram Collections", collections.toString()))
                .setNegativeButton("Закрыть", null)
                .show();
    }

    private void addCollection() {
        EditText input = new EditText(getParentActivity());
        input.setSingleLine(true);
        input.setHint("Например, Midnight Glass");
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        new AlertDialog.Builder(getParentActivity())
                .setTitle("Новая коллекция")
                .setView(input)
                .setPositiveButton("Сохранить", (d, w) -> {
                    String name = input.getText().toString().trim();
                    if (name.isEmpty()) return;
                    JSONArray collections = readArray("universeCollections");
                    for (int i = 0; i < collections.length(); i++) {
                        JSONObject existing = collections.optJSONObject(i);
                        if (existing != null && name.equalsIgnoreCase(existing.optString("name"))) {
                            Toast.makeText(getParentActivity(), "Коллекция с таким названием уже есть", Toast.LENGTH_SHORT).show();
                            return;
                        }
                    }
                    JSONObject collection = new JSONObject();
                    try {
                        collection.put("name", name);
                        collection.put("createdAt", System.currentTimeMillis());
                        collection.put("theme", createThemeDna());
                        collections.put(collection);
                        GlassgramConfig.putString("universeCollections", collections.toString());
                        Toast.makeText(getParentActivity(), "Коллекция сохранена", Toast.LENGTH_SHORT).show();
                        refresh();
                    } catch (JSONException e) {
                        Toast.makeText(getParentActivity(), "Не удалось создать коллекцию", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("Отмена", null)
                .show();
    }

    private void showCollectionActions(int index) {
        JSONArray collections = readArray("universeCollections");
        JSONObject collection = collections.optJSONObject(index);
        if (collection == null) return;
        String name = collection.optString("name", "Коллекция");
        JSONObject theme = collection.optJSONObject("theme");
        new AlertDialog.Builder(getParentActivity())
                .setTitle(name)
                .setMessage("Сохранённый набор оформления можно применить, переименовать или экспортировать.")
                .setPositiveButton("Применить", (d, w) -> {
                    try {
                        if (theme == null) throw new JSONException("Missing theme");
                        applyThemeDna(theme);
                        Toast.makeText(getParentActivity(), "Коллекция применена", Toast.LENGTH_SHORT).show();
                    } catch (Exception e) {
                        Toast.makeText(getParentActivity(), "Не удалось применить коллекцию", Toast.LENGTH_LONG).show();
                    }
                })
                .setNeutralButton("Переименовать", (d, w) -> renameArrayEntry("universeCollections", index, "name", name))
                .setNegativeButton("Удалить", (d, w) -> {
                    JSONArray current = readArray("universeCollections");
                    if (index >= 0 && index < current.length()) current.remove(index);
                    GlassgramConfig.putString("universeCollections", current.toString());
                    refresh();
                })
                .show();
    }

    private void renameArrayEntry(String key, int index, String field, String currentName) {
        EditText input = new EditText(getParentActivity());
        input.setSingleLine(true);
        input.setText(currentName);
        input.setSelection(input.length());
        new AlertDialog.Builder(getParentActivity())
                .setTitle("Переименовать")
                .setView(input)
                .setPositiveButton("Сохранить", (d, w) -> {
                    String name = input.getText().toString().trim();
                    JSONArray array = readArray(key);
                    JSONObject item = array.optJSONObject(index);
                    if (name.isEmpty() || item == null) return;
                    try {
                        item.put(field, name);
                        GlassgramConfig.putString(key, array.toString());
                        refresh();
                    } catch (JSONException ignored) {
                    }
                })
                .setNegativeButton("Отмена", null)
                .show();
    }

    private void showLab() {
        String message = "Glass Lab — рабочая зона персонализации.\n\n"
                + "• Live Customization меняет реальные акцентные цвета темы.\n"
                + "• Glass Motion управляет существующим переходом между экранами.\n"
                + "• Theme DNA переносит поддерживаемые параметры оформления.\n"
                + "• Profile Museum хранит до 30 восстанавливаемых снимков.\n"
                + "• Glass Collections сохраняет отдельные наборы Theme DNA.\n"
                + "• Smart Layout подстраивает интерфейс Universe под размер экрана.\n\n"
                + "Можно сбросить только параметры Universe, не затрагивая аккаунты и переписки.";
        new AlertDialog.Builder(getParentActivity())
                .setTitle("Glass Lab")
                .setMessage(message)
                .setPositiveButton("Сбросить Universe", (d, w) -> confirmResetUniverse())
                .setNegativeButton("Закрыть", null)
                .show();
    }

    private void confirmResetUniverse() {
        new AlertDialog.Builder(getParentActivity())
                .setTitle("Сбросить настройки Universe?")
                .setMessage("Будут удалены снимки и коллекции, а акцентные цвета вернутся к исходным. Остальные настройки клиента не изменятся.")
                .setPositiveButton("Сбросить", (d, w) -> resetUniverse())
                .setNegativeButton("Отмена", null)
                .show();
    }

    private void resetUniverse() {
        restoreAccentColor(true);
        GlassgramConfig.putInt("universeLiveCustomization", 0);
        GlassgramConfig.putInt("universeAccentColor", ACCENTS[0]);
        GlassgramConfig.putInt("universeMotion", 0);
        if (GlassgramConfig.getInt("universeMotionOriginalSaved", 0) == 1) {
            GlassgramConfig.iosTransitions = GlassgramConfig.getInt("universeMotionOriginalTransitions", 1) == 1;
            GlassgramConfig.putBoolean("iosTransitions", GlassgramConfig.iosTransitions);
        }
        GlassgramConfig.putInt("universeMotionOriginalSaved", 0);
        GlassgramConfig.putInt("universeSmartLayout", 1);
        GlassgramConfig.putString("universeProfileMuseum", "[]");
        GlassgramConfig.putString("universeCollections", "[]");
        Toast.makeText(getParentActivity(), "Настройки Universe сброшены", Toast.LENGTH_SHORT).show();
        refresh();
    }

    private void showDeveloperConsole() {
        String version = "unknown";
        try {
            version = getParentActivity().getPackageManager()
                    .getPackageInfo(getParentActivity().getPackageName(), 0).versionName;
        } catch (Exception ignored) {
        }
        Runtime runtime = Runtime.getRuntime();
        String[] abis = Build.SUPPORTED_ABIS;
        String report = "glassGram Developer Console\n"
                + "Версия: " + version + "\n"
                + "Android: " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")\n"
                + "Устройство: " + Build.MANUFACTURER + " " + Build.MODEL + "\n"
                + "ABI: " + (abis.length > 0 ? TextUtils.join(", ", abis) : "unknown") + "\n"
                + "Память приложения: " + android.text.format.Formatter.formatShortFileSize(getParentActivity(),
                        runtime.totalMemory() - runtime.freeMemory()) + "\n"
                + "Акцент: " + String.format(Locale.US, "#%06X", GlassgramConfig.getInt("universeAccentColor", ACCENTS[0]) & 0xFFFFFF) + "\n"
                + "Live Customization: " + (GlassgramConfig.getInt("universeLiveCustomization", 0) == 1 ? "ON" : "OFF") + "\n"
                + "Smart Layout: " + (GlassgramConfig.getInt("universeSmartLayout", 1) == 1 ? "ON" : "OFF") + "\n"
                + "Motion: " + MOTION_NAMES[clamp(GlassgramConfig.getInt("universeMotion", 0), 0, MOTION_NAMES.length - 1)] + "\n"
                + "Profile Museum: " + readArray("universeProfileMuseum").length() + "/30\n"
                + "Collections: " + readArray("universeCollections").length();
        new AlertDialog.Builder(getParentActivity())
                .setTitle("Developer Console")
                .setMessage(report)
                .setPositiveButton("Копировать", (d, w) -> {
                    ClipboardManager clipboard = (ClipboardManager) getParentActivity().getSystemService(Context.CLIPBOARD_SERVICE);
                    if (clipboard != null) {
                        clipboard.setPrimaryClip(ClipData.newPlainText("glassGram diagnostics", report));
                        Toast.makeText(getParentActivity(), "Диагностика скопирована", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNeutralButton("Поделиться", (d, w) -> shareText("glassGram diagnostics", report))
                .setNegativeButton("Закрыть", null)
                .show();
    }

    private void showCompanion() {
        new AlertDialog.Builder(getParentActivity())
                .setTitle("Glass Companion")
                .setMessage("Добро пожаловать в glassGram Universe.\n\n"
                        + "НАЧНИ С АКЦЕНТА\nВключи Live Customization и выбери цвет — он изменит акцентные элементы интерфейса.\n\n"
                        + "СОХРАНИ СТИЛЬ\nЭкспортируй Theme DNA или создай снимок в Profile Museum.\n\n"
                        + "СОБЕРИ КОЛЛЕКЦИЮ\nСохраняй разные варианты оформления и применяй их в один тап.\n\n"
                        + "ПЕРЕНЕСИ НАСТРОЙКИ\nОтправь JSON на другое устройство и импортируй его через Theme DNA.\n\n"
                        + "Некоторые параметры шрифтов применяются после перезапуска клиента.")
                .setPositiveButton("Понятно", null)
                .show();
    }

    private JSONArray readArray(String key) {
        try {
            return new JSONArray(GlassgramConfig.getString(key, "[]"));
        } catch (Exception e) {
            return new JSONArray();
        }
    }

    private void shareText(String subject, String text) {
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType("text/plain");
        send.putExtra(Intent.EXTRA_SUBJECT, subject);
        send.putExtra(Intent.EXTRA_TEXT, text == null ? "" : text);
        try {
            getParentActivity().startActivity(Intent.createChooser(send, subject));
        } catch (Exception e) {
            Toast.makeText(getParentActivity(), "Не удалось открыть меню отправки", Toast.LENGTH_SHORT).show();
        }
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    @Override
    public void onActivityResultFragment(int requestCode, int resultCode, Intent data) {
        super.onActivityResultFragment(requestCode, resultCode, data);
        if (resultCode != android.app.Activity.RESULT_OK || data == null || data.getData() == null) {
            return;
        }
        if (requestCode == REQUEST_IMPORT_DNA) {
            try (InputStream input = getParentActivity().getContentResolver().openInputStream(data.getData());
                 ByteArrayOutputStream output = new ByteArrayOutputStream()) {
                if (input == null) throw new java.io.IOException("Empty input");
                byte[] buffer = new byte[4096];
                int count;
                while ((count = input.read(buffer)) != -1) {
                    output.write(buffer, 0, count);
                    if (output.size() > 1024 * 1024) throw new java.io.IOException("Theme DNA too large");
                }
                JSONObject json = new JSONObject(new String(output.toByteArray(), "UTF-8"));
                applyThemeDna(json);
                Toast.makeText(getParentActivity(), "Theme DNA импортирован", Toast.LENGTH_SHORT).show();
                refresh();
            } catch (Exception e) {
                Toast.makeText(getParentActivity(), "Не удалось импортировать Theme DNA: проверь JSON-файл", Toast.LENGTH_LONG).show();
            }
        } else if (requestCode == REQUEST_EXPORT_DNA) {
            try (OutputStream output = getParentActivity().getContentResolver().openOutputStream(data.getData())) {
                if (output == null) throw new java.io.IOException("Empty output");
                output.write(createThemeDna().toString(2).getBytes("UTF-8"));
                output.flush();
                Toast.makeText(getParentActivity(), "Theme DNA сохранён", Toast.LENGTH_SHORT).show();
            } catch (Exception e) {
                Toast.makeText(getParentActivity(), "Не удалось сохранить Theme DNA", Toast.LENGTH_LONG).show();
            }
        }
    }
}
