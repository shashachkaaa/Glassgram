package org.telegram.ui;

import android.content.Intent;
import android.graphics.Color;
import android.os.Build;
import android.text.InputType;
import android.view.View;
import android.widget.EditText;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.telegram.messenger.GlassgramConfig;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.Components.GlassgramPreferencesFragment;
import org.telegram.ui.Components.GlassgramSettingsCells;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Locale;

/**
 * glassGram Universe: local-first tools for experimentation, themes, collections and sharing.
 * Each tool stores its data in glassGram preferences; no account or server access is required.
 */
public class GlassgramUniverseActivity extends GlassgramPreferencesFragment {
    private static final int ID_LAB = 8100;
    private static final int ID_LIVE = 8101;
    private static final int ID_DNA = 8102;
    private static final int ID_MOTION = 8103;
    private static final int ID_MUSEUM = 8104;
    private static final int ID_COLLECTIONS = 8105;
    private static final int ID_LAYOUT = 8106;
    private static final int ID_CONSOLE = 8107;
    private static final int ID_COMPANION = 8108;
    private static final int ID_SHARE = 8109;

    private static final int[] ACCENTS = {
            0xFF8E8E93, 0xFF6D9EEB, 0xFF9B7DE3, 0xFFE58BA8,
            0xFF55BFA5, 0xFFE0AE57, 0xFF4F9DB8, 0xFFDA765E
    };
    private static final String[] ACCENT_NAMES = {
            "Graphite", "Blue", "Violet", "Pink", "Mint", "Gold", "Ocean", "Coral"
    };
    private static final String[] MOTION_NAMES = {
            "System", "Fluid", "Spring", "Minimal"
    };

    @Override
    protected CharSequence getTitle() {
        return "glassGram Universe";
    }

    @Override
    protected void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        items.add(GlassgramSettingsCells.Header.main("glassGram Universe"));
        items.add(UItem.asButton(ID_LAB, "Glass Lab", "Экспериментальные инструменты и новые возможности"));
        items.add(UItem.asCheck(ID_LIVE, "Live Customization").setChecked(GlassgramConfig.getInt("universeLiveCustomization", 0) == 1));
        items.add(UItem.asShadow("Предпросмотр и настройка фирменного акцентного цвета."));
        items.add(UItem.asButton(ID_DNA, "Theme DNA", "Экспорт настроек оформления в переносимый JSON"));
        items.add(UItem.asButton(ID_MOTION, "Glass Motion", GlassgramConfig.getInt("universeMotion", 0) < MOTION_NAMES.length
                ? MOTION_NAMES[GlassgramConfig.getInt("universeMotion", 0)] : MOTION_NAMES[0]));
        items.add(UItem.asButton(ID_MUSEUM, "Profile Museum", "Сохранённые снимки оформления профиля"));
        items.add(UItem.asButton(ID_COLLECTIONS, "Glass Collections", "Личные коллекции тем и визуальных пресетов"));
        items.add(UItem.asCheck(ID_LAYOUT, "Smart Layout").setChecked(GlassgramConfig.getInt("universeSmartLayout", 1) == 1));
        items.add(UItem.asShadow("Сохраняет предпочтение адаптивной компоновки для будущих экранов Universe."));
        items.add(GlassgramSettingsCells.Header.main("Инструменты"));
        items.add(UItem.asButton(ID_CONSOLE, "Developer Console", "Диагностика устройства и текущей сборки"));
        items.add(UItem.asButton(ID_COMPANION, "Glass Companion", "Краткий путеводитель по возможностям glassGram"));
        items.add(UItem.asButton(ID_SHARE, "Glass Share", "Поделиться настройками и своим набором оформления"));
        items.add(UItem.asShadow("Данные Universe хранятся локально на устройстве. Синхронизация между устройствами и публичный каталог будут отдельными этапами."));
    }

    @Override
    protected void onClick(UItem item, View view, int position, float x, float y) {
        switch (item.id) {
            case ID_LAB:
                showLab();
                break;
            case ID_LIVE:
                GlassgramConfig.putInt("universeLiveCustomization",
                        GlassgramConfig.getInt("universeLiveCustomization", 0) == 1 ? 0 : 1);
                showAccentPicker();
                refresh();
                break;
            case ID_DNA:
                shareThemeDna();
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

    private void refresh() {
        if (listView != null && listView.adapter != null) {
            listView.adapter.update(true);
        }
    }

    private void showLab() {
        String message = "Glass Lab — экспериментальная зона glassGram.\\n\\n"
                + "• Live Customization — настройка акцентного цвета и предпросмотр.\\n"
                + "• Theme DNA — переносимый файл настроек.\\n"
                + "• Glass Motion — выбор профиля анимаций.\\n"
                + "• Profile Museum — локальные снимки оформления.\\n"
                + "• Glass Collections — личные коллекции.\\n"
                + "• Smart Layout — сохранение предпочтения адаптивной компоновки.\\n\\n"
                + "Экспериментальные параметры можно менять и сбрасывать независимо.";
        new AlertDialog.Builder(getParentActivity())
                .setTitle("Glass Lab")
                .setMessage(message)
                .setPositiveButton("Понятно", null)
                .show();
    }

    private void showAccentPicker() {
        int selectedColor = GlassgramConfig.getInt("universeAccentColor", ACCENTS[0]);
        int selected = 0;
        for (int i = 0; i < ACCENTS.length; i++) {
            if (ACCENTS[i] == selectedColor) selected = i;
        }
        new AlertDialog.Builder(getParentActivity())
                .setTitle("Live Customization · Accent")
                .setSingleChoiceItems(ACCENT_NAMES, selected, (dialog, which) -> {
                    GlassgramConfig.putInt("universeAccentColor", ACCENTS[which]);
                    dialog.dismiss();
                    new AlertDialog.Builder(getParentActivity())
                            .setTitle("Предпросмотр сохранён")
                            .setMessage("Выбран цвет " + ACCENT_NAMES[which] + ". Он сохранён в настройках Universe и будет доступен Theme DNA.")
                            .setPositiveButton("OK", null)
                            .show();
                })
                .setNegativeButton("Закрыть", null)
                .show();
    }

    private void showMotionPicker() {
        int selected = Math.max(0, Math.min(MOTION_NAMES.length - 1, GlassgramConfig.getInt("universeMotion", 0)));
        new AlertDialog.Builder(getParentActivity())
                .setTitle("Glass Motion")
                .setSingleChoiceItems(MOTION_NAMES, selected, (dialog, which) -> {
                    GlassgramConfig.putInt("universeMotion", which);
                    dialog.dismiss();
                    refresh();
                })
                .setNegativeButton("Отмена", null)
                .show();
    }

    private JSONObject createThemeDna() {
        JSONObject json = new JSONObject();
        try {
            json.put("format", "glassgram-theme-dna");
            json.put("version", 1);
            json.put("createdAt", System.currentTimeMillis());
            json.put("accentColor", GlassgramConfig.getInt("universeAccentColor", ACCENTS[0]));
            json.put("motion", GlassgramConfig.getInt("universeMotion", 0));
            json.put("liveCustomization", GlassgramConfig.getInt("universeLiveCustomization", 0) == 1);
            json.put("smartLayout", GlassgramConfig.getInt("universeSmartLayout", 1) == 1);
            json.put("glassHeader", GlassgramConfig.glassHeader);
            json.put("glassPanels", GlassgramConfig.glassPanels);
            json.put("splitInput", GlassgramConfig.splitInput);
            json.put("iosTransitions", GlassgramConfig.iosTransitions);
            json.put("nftBubbles", GlassgramConfig.showCollectibleUsernameBubbles);
        } catch (JSONException ignored) {
        }
        return json;
    }

    private void shareThemeDna() {
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType("application/json");
        send.putExtra(Intent.EXTRA_SUBJECT, "My glassGram Theme DNA");
        send.putExtra(Intent.EXTRA_TEXT, createThemeDna().toString(2));
        try {
            startActivity(Intent.createChooser(send, "Glass Share"));
        } catch (Exception e) {
            Toast.makeText(getParentActivity(), "Не удалось открыть меню отправки", Toast.LENGTH_SHORT).show();
        }
    }

    private void showMuseum() {
        JSONArray snapshots = readArray("universeProfileMuseum");
        new AlertDialog.Builder(getParentActivity())
                .setTitle("Profile Museum")
                .setMessage(snapshots.length() == 0
                        ? "Пока нет сохранённых снимков. Сохрани текущее оформление, чтобы вернуться к нему позже."
                        : "Сохранено снимков: " + snapshots.length() + ". Последний снимок: " + snapshots.optJSONObject(snapshots.length() - 1).optString("name", "Без названия"))
                .setPositiveButton(snapshots.length() == 0 ? "Сохранить снимок" : "Сохранить ещё", (d, w) -> saveMuseumSnapshot())
                .setNeutralButton("Экспортировать", (d, w) -> shareText("glassGram Profile Museum", snapshots.toString(2)))
                .setNegativeButton("Закрыть", null)
                .show();
    }

    private void saveMuseumSnapshot() {
        JSONArray snapshots = readArray("universeProfileMuseum");
        JSONObject snapshot = createThemeDna();
        try {
            snapshot.put("name", "Snapshot " + new SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault()).format(new Date()));
            snapshots.put(snapshot);
            while (snapshots.length() > 30) {
                JSONArray trimmed = new JSONArray();
                for (int i = snapshots.length() - 30; i < snapshots.length(); i++) trimmed.put(snapshots.opt(i));
                snapshots = trimmed;
            }
            GlassgramConfig.putString("universeProfileMuseum", snapshots.toString());
            Toast.makeText(getParentActivity(), "Снимок оформления сохранён", Toast.LENGTH_SHORT).show();
        } catch (JSONException ignored) {
        }
    }

    private void showCollections() {
        String stored = GlassgramConfig.getString("universeCollections", "");
        String[] names = stored.isEmpty() ? new String[0] : stored.split("\\n");
        String message = names.length == 0 ? "Коллекций пока нет." : "Ваши коллекции:\\n• " + android.text.TextUtils.join("\\n• ", names);
        new AlertDialog.Builder(getParentActivity())
                .setTitle("Glass Collections")
                .setMessage(message)
                .setPositiveButton("Добавить коллекцию", (d, w) -> addCollection())
                .setNeutralButton("Экспорт", (d, w) -> shareText("glassGram Collections", stored))
                .setNegativeButton("Закрыть", null)
                .show();
    }

    private void addCollection() {
        EditText input = new EditText(getParentActivity());
        input.setSingleLine(true);
        input.setHint("Название коллекции");
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        new AlertDialog.Builder(getParentActivity())
                .setTitle("Новая коллекция")
                .setView(input)
                .setPositiveButton("Сохранить", (d, w) -> {
                    String name = input.getText().toString().trim();
                    if (name.isEmpty()) return;
                    String current = GlassgramConfig.getString("universeCollections", "");
                    ArrayList<String> values = new ArrayList<>();
                    if (!current.isEmpty()) {
                        for (String value : current.split("\\n")) values.add(value);
                    }
                    if (!values.contains(name)) values.add(name);
                    GlassgramConfig.putString("universeCollections", android.text.TextUtils.join("\\n", values));
                    Toast.makeText(getParentActivity(), "Коллекция добавлена", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("Отмена", null)
                .show();
    }

    private void showDeveloperConsole() {
        String report = "glassGram Developer Console\\n\\n"
                + "Android: " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")\\n"
                + "Устройство: " + Build.MANUFACTURER + " " + Build.MODEL + "\\n"
                + "Архитектура: " + android.os.Build.SUPPORTED_ABIS[0] + "\\n"
                + "Live Customization: " + (GlassgramConfig.getInt("universeLiveCustomization", 0) == 1 ? "ON" : "OFF") + "\\n"
                + "Smart Layout: " + (GlassgramConfig.getInt("universeSmartLayout", 1) == 1 ? "ON" : "OFF") + "\\n"
                + "Motion: " + MOTION_NAMES[Math.max(0, Math.min(MOTION_NAMES.length - 1, GlassgramConfig.getInt("universeMotion", 0)))];
        new AlertDialog.Builder(getParentActivity())
                .setTitle("Developer Console")
                .setMessage(report)
                .setPositiveButton("Копировать", (d, w) -> {
                    android.content.ClipboardManager clipboard = (android.content.ClipboardManager) getParentActivity().getSystemService(android.content.Context.CLIPBOARD_SERVICE);
                    clipboard.setPrimaryClip(android.content.ClipData.newPlainText("glassGram diagnostics", report));
                    Toast.makeText(getParentActivity(), "Диагностика скопирована", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("Закрыть", null)
                .show();
    }

    private void showCompanion() {
        new AlertDialog.Builder(getParentActivity())
                .setTitle("Glass Companion")
                .setMessage("Добро пожаловать в glassGram Universe!\\n\\n"
                        + "Theme DNA — переносит выбранные параметры оформления.\\n"
                        + "Glass Motion — хранит выбранный профиль движения.\\n"
                        + "Profile Museum — сохраняет снимки настроек.\\n"
                        + "Glass Collections — помогает группировать собственные наборы.\\n"
                        + "Glass Share — отправляет Theme DNA через любое приложение.\\n\\n"
                        + "Все данные этого этапа остаются на устройстве.")
                .setPositiveButton("Понятно", null)
                .show();
    }

    private JSONArray readArray(String key) {
        try {
            return new JSONArray(GlassgramConfig.getString(key, "[]"));
        } catch (JSONException e) {
            return new JSONArray();
        }
    }

    private void shareText(String subject, String text) {
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType("text/plain");
        send.putExtra(Intent.EXTRA_SUBJECT, subject);
        send.putExtra(Intent.EXTRA_TEXT, text == null ? "" : text);
        try {
            startActivity(Intent.createChooser(send, subject));
        } catch (Exception ignored) {
        }
    }
}
