package org.telegram.ui;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.formatString;
import static org.telegram.messenger.LocaleController.getString;

import android.app.Activity;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Outline;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.text.TextUtils;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.RelativeSizeSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;
import org.telegram.messenger.GlassgramProfileGift;
import org.telegram.messenger.GlassgramUsernameBubbles;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.browser.Browser;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.ChatObject;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.GlassgramApi;
import org.telegram.messenger.GlassgramBadges;
import org.telegram.messenger.GlassgramConfig;
import org.telegram.messenger.GlassgramProxy;
import org.telegram.messenger.GlassgramStats;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.SendMessagesHelper;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.tl.TL_fragment;
import org.telegram.ui.ActionBar.BottomSheet;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.TextCheckCell;
import org.telegram.tgnet.tl.TL_stars;
import org.telegram.ui.Components.EllipsizeSpanAnimator;
import org.telegram.ui.Components.TableView;
import org.telegram.ui.Stars.StarGiftSheet;
import org.telegram.ui.Stories.recorder.ButtonWithCounterView;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.ColorPicker;
import org.telegram.ui.Components.EditTextBoldCursor;
import org.telegram.ui.Components.ItemOptions;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.utils.proxy.ProxySettings;

import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.WeakHashMap;

/**
 * glassGram: the dialogs of glassGram's own API (GlassgramApi): signing in, a badge from a profile,
 * support reports, crashes and admins. The developer's screen is GlassgramDeveloperActivity.
 */
public final class GlassgramApiUi {
    private static final int OWNER_LEVEL = 4;
    private static final WeakHashMap<BaseFragment, String> openingUsernameBubbles = new WeakHashMap<>();

    private GlassgramApiUi() {
    }

    // --- Common -----------------------------------------------------------------------------------

    static void showError(BaseFragment fragment, GlassgramApi.Response response) {
        if (fragment.getParentActivity() != null) {
            BulletinFactory.of(fragment).createErrorBulletin(response.message()).show();
        }
    }

    static void showDone(BaseFragment fragment, CharSequence text) {
        if (fragment.getParentActivity() != null) {
            BulletinFactory.of(fragment).createSuccessBulletin(text).show();
        }
    }

    static AlertDialog progress(BaseFragment fragment) {
        final AlertDialog dialog = new AlertDialog(fragment.getParentActivity(), AlertDialog.ALERT_TYPE_SPINNER);
        dialog.setCanCancel(false);
        dialog.show();
        return dialog;
    }

    static EditTextBoldCursor field(Context context, CharSequence hint, boolean digits, boolean multiline) {
        final EditTextBoldCursor field = new EditTextBoldCursor(context);
        field.setHint(hint);
        field.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 18);
        field.setTextColor(Theme.getColor(Theme.key_dialogTextBlack));
        field.setHintTextColor(Theme.getColor(Theme.key_dialogTextHint));
        field.setCursorColor(Theme.getColor(Theme.key_dialogTextBlack));
        field.setLineColors(Theme.getColor(Theme.key_windowBackgroundWhiteInputField),
                Theme.getColor(Theme.key_windowBackgroundWhiteInputFieldActivated), Theme.getColor(Theme.key_text_RedRegular));
        if (digits) {
            field.setInputType(InputType.TYPE_CLASS_NUMBER);
            field.setSingleLine(true);
        } else if (multiline) {
            field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
            field.setSingleLine(false);
            field.setMaxLines(6);
        } else {
            field.setSingleLine(true);
        }
        field.setPadding(0, dp(6), 0, dp(6));
        return field;
    }

    static FrameLayout wrap(Context context, View field) {
        final FrameLayout container = new FrameLayout(context);
        container.addView(field, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.TOP, 24, 6, 24, 0));
        return container;
    }

    /** A long text in a scrollable dialog, with a button that copies it. */
    static void showText(BaseFragment fragment, CharSequence title, String text) {
        showText(fragment, title, text, null, null);
    }

    /** The same, with one more button. */
    static void showText(BaseFragment fragment, CharSequence title, String text, CharSequence extra, Runnable extraAction) {
        final Activity context = fragment.getParentActivity();
        if (context == null) {
            return;
        }
        if (org.telegram.messenger.GlassgramConfig.glassPanels && context.getWindow().getDecorView().getWidth() > 0) {
            org.telegram.liquidglass.GlasmioNativeWindows.textDialog(context, title.toString(), text,
                    getString(R.string.Close), getString(R.string.Copy), () -> AndroidUtilities.addToClipboard(text),
                    extra == null ? null : extra.toString(), extraAction,
                    Theme.isCurrentThemeDark(), Theme.getColor(Theme.key_dialogButton));
            return;
        }
        final TextView view = new TextView(context);
        view.setText(text);
        view.setTextIsSelectable(true);
        view.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12);
        view.setTypeface(Typeface.MONOSPACE);
        view.setTextColor(Theme.getColor(Theme.key_dialogTextBlack));
        view.setPadding(dp(24), dp(4), dp(24), dp(4));
        final ScrollView scroll = new ScrollView(context);
        scroll.addView(view);
        final FrameLayout container = new FrameLayout(context);
        container.addView(scroll, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, (int) (AndroidUtilities.displaySize.y * 0.55f)));
        final AlertDialog.Builder builder = new AlertDialog.Builder(context)
                .setTitle(title)
                .setView(container)
                .setPositiveButton(getString(R.string.Copy), (d, w) -> AndroidUtilities.addToClipboard(text))
                .setNegativeButton(getString(R.string.Close), null);
        if (extra != null && extraAction != null) {
            builder.setNeutralButton(extra, (d, w) -> extraAction.run());
        }
        builder.show();
    }

    static String date(long seconds) {
        return DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(new Date(seconds * 1000L));
    }

    /** JSON laid out for reading, without the braces' noise. */
    static String pretty(Object value, String indent) {
        final StringBuilder sb = new StringBuilder();
        if (value instanceof JSONObject) {
            final JSONObject json = (JSONObject) value;
            final Iterator<String> keys = json.keys();
            while (keys.hasNext()) {
                final String key = keys.next();
                final Object item = json.opt(key);
                if (item instanceof JSONObject || item instanceof JSONArray && ((JSONArray) item).optJSONObject(0) != null) {
                    sb.append(indent).append(key).append(":\n").append(pretty(item, indent + "  "));
                } else {
                    sb.append(indent).append(key).append(": ").append(item instanceof JSONArray ? join((JSONArray) item) : String.valueOf(item)).append('\n');
                }
            }
        } else if (value instanceof JSONArray) {
            final JSONArray array = (JSONArray) value;
            for (int i = 0; i < array.length(); i++) {
                sb.append(pretty(array.opt(i), indent)).append(i + 1 < array.length() ? indent + "—\n" : "");
            }
        } else if (value != null) {
            sb.append(indent).append(value).append('\n');
        }
        return sb.toString();
    }

    private static String join(JSONArray array) {
        final StringBuilder sb = new StringBuilder();
        for (int i = 0; i < array.length(); i++) {
            if (i > 0) {
                sb.append(", ");
            }
            sb.append(array.opt(i));
        }
        return sb.toString();
    }

    // --- Signing in -------------------------------------------------------------------------------

    /** Runs the action signed in, signing in first if need be. */
    public static void withSession(BaseFragment fragment, Runnable action) {
        if (GlassgramApi.getSession(fragment.getCurrentAccount()) != null) {
            action.run();
        } else {
            signIn(fragment, action);
        }
    }

    /** Signs in by Telegram's signature; where that can't be, by a code from the bot. */
    public static void signIn(BaseFragment fragment, Runnable onSignedIn) {
        if (fragment.getParentActivity() == null) {
            return;
        }
        final int account = fragment.getCurrentAccount();
        final AlertDialog progress = progress(fragment);
        GlassgramApi.signInWithTelegram(account, response -> {
            progress.dismiss();
            if (response.ok()) {
                signedIn(fragment, onSignedIn);
            } else if (response.status == 0 || response.status >= 500 || response.status == 409 || response.status == 429) {
                showError(fragment, response);
            } else {
                // the bot has no Mini App: the code it gives for /login instead
                GlassgramApi.resolveBot(account, botId -> askCode(fragment, botId, onSignedIn));
            }
        });
    }

    private static void signedIn(BaseFragment fragment, Runnable onSignedIn) {
        final GlassgramApi.Session session = GlassgramApi.getSession(fragment.getCurrentAccount());
        if (session != null && session.isStaff()) {
            showDone(fragment, formatString(R.string.GlassgramApiSignedInAs, session.levelName));
        }
        if (onSignedIn != null) {
            onSignedIn.run();
        }
    }

    private static void askCode(BaseFragment fragment, long botId, Runnable onSignedIn) {
        final Activity context = fragment.getParentActivity();
        if (context == null) {
            return;
        }
        final int account = fragment.getCurrentAccount();
        final EditTextBoldCursor field = field(context, "12345678", true, false);
        final AlertDialog dialog = new AlertDialog.Builder(context)
                .setTitle(getString(R.string.GlassgramApiSignIn))
                .setMessage(AndroidUtilities.replaceTags(formatString(R.string.GlassgramApiCodeInfo, "@" + GlassgramApi.BOT_USERNAME)))
                .setView(wrap(context, field))
                .setPositiveButton(getString(R.string.GlassgramApiSignInButton), null)
                .setNeutralButton(getString(R.string.GlassgramApiGetCode), null)
                .setNegativeButton(getString(R.string.Cancel), null)
                .create();
        final boolean[] busy = {false};
        final Runnable submit = () -> {
            final String code = field.getText().toString().replaceAll("\\D", "");
            if (busy[0]) {
                return;
            }
            if (code.length() != 8) {
                AndroidUtilities.shakeViewSpring(field);
                return;
            }
            busy[0] = true;
            GlassgramApi.signInWithCode(account, code, response -> {
                busy[0] = false;
                if (response.ok()) {
                    dialog.dismiss();
                    signedIn(fragment, onSignedIn);
                } else {
                    field.setText("");
                    Toast.makeText(context, response.message(), Toast.LENGTH_LONG).show();
                }
            });
        };
        // the bot's answer to /login fills the code in by itself
        final NotificationCenter.NotificationCenterDelegate observer = (id, acc, args) -> {
            if (id != NotificationCenter.didReceiveNewMessages || botId == 0 || !(args[0] instanceof Long) || (Long) args[0] != botId) {
                return;
            }
            @SuppressWarnings("unchecked") final ArrayList<MessageObject> messages = (ArrayList<MessageObject>) args[1];
            for (MessageObject message : messages) {
                final String code = GlassgramApi.codeIn(message, botId);
                if (code != null) {
                    field.setText(code);
                    submit.run();
                    return;
                }
            }
        };
        NotificationCenter.getInstance(account).addObserver(observer, NotificationCenter.didReceiveNewMessages);
        dialog.setOnDismissListener(d -> NotificationCenter.getInstance(account).removeObserver(observer, NotificationCenter.didReceiveNewMessages));
        dialog.show();
        final View signInButton = dialog.getButton(DialogInterface.BUTTON_POSITIVE);
        if (signInButton != null) {
            signInButton.setOnClickListener(v -> submit.run());
        }
        final View getCodeButton = dialog.getButton(DialogInterface.BUTTON_NEUTRAL);
        if (getCodeButton != null) {
            getCodeButton.setOnClickListener(v -> {
                if (botId == 0) {
                    Toast.makeText(context, getString(R.string.GlassgramApiNoConnection), Toast.LENGTH_SHORT).show();
                    return;
                }
                GlassgramApi.requestCode(account, botId);
                Toast.makeText(context, getString(R.string.GlassgramApiCodeRequested), Toast.LENGTH_SHORT).show();
            });
        }
    }

    // --- Support reports --------------------------------------------------------------------------

    /** Anyone: sends the developer this phone's details, with the camera report and a comment. */
    public static void sendReport(BaseFragment fragment) {
        final Activity context = fragment.getParentActivity();
        if (context == null) {
            return;
        }
        org.telegram.liquidglass.GlasmioNativeWindows.input(context,
                getString(R.string.GlassgramApiReportTitle), getString(R.string.GlassgramApiReportInfo),
                getString(R.string.GlassgramApiReportHint), getString(R.string.GlassgramApiReportSend),
                getString(R.string.Cancel), Theme.isCurrentThemeDark(), Theme.getColor(Theme.key_dialogButton),
                comment -> withSession(fragment, () -> doSendReport(fragment, comment)));
    }

    private static void doSendReport(BaseFragment fragment, String comment) {
        if (fragment.getParentActivity() == null) {
            return;
        }
        final int account = fragment.getCurrentAccount();
        final AlertDialog progress = progress(fragment);
        Utilities.globalQueue.postRunnable(() -> {
            final Context context = ApplicationLoader.applicationContext;
            final int size = GlassgramConfig.roundVideoSize();
            final JSONObject body = GlassgramApi.json(
                    "comment", comment,
                    "app", GlassgramStats.app(),
                    "device", GlassgramStats.device(),
                    "camera", org.telegram.messenger.camera.CameraReport.summary(context, size),
                    "camera_report", org.telegram.messenger.camera.CameraReport.build(context, size),
                    "logs", GlassgramStats.lastRound());
            AndroidUtilities.runOnUIThread(() -> GlassgramApi.call(account, "POST", "/support/report", body, response -> {
                progress.dismiss();
                if (response.ok()) {
                    showDone(fragment, getString(R.string.GlassgramApiReportSent));
                } else {
                    showError(fragment, response);
                }
            }));
        });
    }

    /** The support reports of one person (userId), or the latest of everyone (0). */
    public static void showReports(BaseFragment fragment, long userId) {
        if (fragment.getParentActivity() == null) {
            return;
        }
        final AlertDialog progress = progress(fragment);
        GlassgramApi.call(fragment.getCurrentAccount(), "GET", "/support/reports?limit=30" + (userId != 0 ? "&user_id=" + userId : ""), null, response -> {
            progress.dismiss();
            if (!response.ok()) {
                showError(fragment, response);
                return;
            }
            final JSONArray reports = response.json.optJSONArray("reports");
            if (reports == null || reports.length() == 0) {
                showDone(fragment, getString(R.string.GlassgramApiNoReports));
                return;
            }
            final CharSequence[] items = new CharSequence[reports.length()];
            for (int i = 0; i < reports.length(); i++) {
                final JSONObject report = reports.optJSONObject(i);
                final String comment = report.optString("comment");
                items[i] = "#" + report.optLong("id") + " · " + date(report.optLong("created_at")) + " · " + report.optString("model")
                        + (TextUtils.isEmpty(comment) ? "" : "\n" + comment.split("\n")[0]);
            }
            new AlertDialog.Builder(fragment.getParentActivity())
                    .setTitle(getString(R.string.GlassgramApiReports))
                    .setItems(items, (d, which) -> {
                        final JSONObject report = reports.optJSONObject(which);
                        final JSONObject details = report.optJSONObject("report");
                        final StringBuilder text = new StringBuilder();
                        text.append("User ").append(report.optLong("user_id")).append(", ").append(date(report.optLong("created_at"))).append("\n\n");
                        if (!TextUtils.isEmpty(report.optString("comment"))) {
                            text.append(report.optString("comment")).append("\n\n");
                        }
                        if (details != null) {
                            text.append("App:\n").append(pretty(details.optJSONObject("app"), "  "));
                            text.append("\nDevice:\n").append(pretty(details.optJSONObject("device"), "  "));
                            if (!TextUtils.isEmpty(details.optString("camera_report"))) {
                                text.append("\n").append(details.optString("camera_report"));
                            }
                            if (!TextUtils.isEmpty(details.optString("logs"))) {
                                text.append("\n\nLogs:\n").append(details.optString("logs"));
                            }
                        }
                        showText(fragment, "#" + report.optLong("id"), text.toString());
                    })
                    .setNegativeButton(getString(R.string.Close), null)
                    .showGlasmio();
        });
    }

    // --- Who uses glassGram ------------------------------------------------------------------------

    /** The profile's glassGram row: the version, phone and last day, from GlassgramApi.userInfo. */
    public static CharSequence userInfoLine(GlassgramApi.Response response) {
        if (response == null) {
            return getString(R.string.GlassgramApiUserChecking);
        }
        if (!response.ok()) {
            return getString(R.string.GlassgramApiUserUnknown);
        }
        final JSONArray installs = response.json.optJSONArray("installs");
        final JSONObject install = installs != null ? installs.optJSONObject(0) : null;
        if (!response.json.optBoolean("uses") || install == null) {
            return getString(R.string.GlassgramApiUserNo);
        }
        return install.optString("version") + " · " + deviceName(install) + " · "
                + LocaleController.formatDate(install.optLong("last_seen"), true)
                + (installs.length() > 1 ? " +" + (installs.length() - 1) : "");
    }

    private static String deviceName(JSONObject install) {
        final String maker = install.optString("manufacturer");
        final String model = install.optString("model");
        if (maker.isEmpty() || model.toLowerCase().startsWith(maker.toLowerCase())) {
            return model;
        }
        return Character.toUpperCase(maker.charAt(0)) + maker.substring(1) + " " + model;
    }

    /** What the profile's glassGram row knows, in full: each phone, its version and last report. */
    public static void showUserInfo(BaseFragment fragment, long userId, GlassgramApi.Response response) {
        if (response == null) {
            return;
        }
        if (!response.ok()) {
            showError(fragment, response);
            return;
        }
        final JSONArray installs = response.json.optJSONArray("installs");
        final int reports = response.json.optInt("support_reports");
        final StringBuilder text = new StringBuilder();
        if (!response.json.optBoolean("uses") || installs == null || installs.length() == 0) {
            text.append(formatString(R.string.GlassgramApiUserNoInfo, reports));
        } else {
            text.append(formatString(R.string.GlassgramApiUserYesInfo,
                    LocaleController.formatDate(response.json.optLong("last_seen"), true), reports));
            for (int i = 0; i < installs.length(); i++) {
                final JSONObject install = installs.optJSONObject(i);
                if (install == null) {
                    continue;
                }
                text.append("\n\n— ").append(formatString(R.string.GlassgramApiUserInstall,
                        deviceName(install), GlassgramDeveloperActivity.androidName(install.optInt("sdk")),
                        install.optString("version"), install.optString("telegram"), install.optString("edition"),
                        LocaleController.formatDate(install.optLong("first_seen"), true),
                        LocaleController.formatDate(install.optLong("last_seen"), true)));
                final JSONObject report = install.optJSONObject("report");
                if (report != null) {
                    report.remove("app");
                    report.remove("install");
                    text.append('\n').append(pretty(report, "  "));
                }
            }
        }
        showText(fragment, "glassGram · " + userId, text.toString().trim());
    }

    // --- Badges -----------------------------------------------------------------------------------

    /** The way badges.json names a profile: users and bots by id, channels as -100…, groups as -id. */
    public static String holderOf(long userId, TLRPC.Chat chat) {
        if (userId != 0) {
            return String.valueOf(userId);
        }
        if (chat == null) {
            return null;
        }
        return ChatObject.isChannel(chat) ? "-100" + chat.id : "-" + chat.id;
    }

    /** Asks who, by id or @username, and edits their badge. */
    public static void askHolderAndEditBadge(BaseFragment fragment) {
        final Activity context = fragment.getParentActivity();
        if (context == null) {
            return;
        }
        final EditTextBoldCursor field = field(context, getString(R.string.GlassgramApiHolderHint), false, false);
        new AlertDialog.Builder(context)
                .setTitle(getString(R.string.GlassgramApiGiveBadge))
                .setView(wrap(context, field))
                .setPositiveButton(getString(R.string.OK), (d, w) -> {
                    final String holder = field.getText().toString().trim().replace("https://t.me/", "").replace("t.me/", "");
                    if (!holder.isEmpty()) {
                        editBadge(fragment, holder, holder);
                    }
                })
                .setNegativeButton(getString(R.string.Cancel), null)
                .show();
    }

    /** Gives, changes or takes the badge of a holder, as far as the signed-in admin may. */
    public static void editBadge(BaseFragment fragment, String holder, CharSequence name) {
        if (fragment.getParentActivity() == null || holder == null) {
            return;
        }
        final int account = fragment.getCurrentAccount();
        final AlertDialog progress = progress(fragment);
        GlassgramApi.call(account, "GET", "/badges", null, kinds -> {
            if (!kinds.ok()) {
                progress.dismiss();
                showError(fragment, kinds);
                return;
            }
            GlassgramApi.call(account, "GET", "/badges/" + Uri.encode(holder), null, current -> {
                progress.dismiss();
                if (!current.ok()) {
                    showError(fragment, current);
                    return;
                }
                showBadgeChoice(fragment, holder, name, kinds.json, current.json);
            });
        });
    }

    private static void showBadgeChoice(BaseFragment fragment, String holder, CharSequence name, JSONObject kinds, JSONObject current) {
        final Activity context = fragment.getParentActivity();
        if (context == null) {
            return;
        }
        final String badge = current.isNull("badge") ? null : current.optString("badge");
        if (!current.optBoolean("can_change", true)) {
            new AlertDialog.Builder(context)
                    .setTitle(name)
                    .setMessage(formatString(R.string.GlassgramApiBadgeLocked, badge))
                    .setPositiveButton(getString(R.string.OK), null)
                    .showGlasmio();
            return;
        }
        final JSONArray allowed = kinds.optJSONArray("allowed");
        final ArrayList<String> ids = new ArrayList<>();
        final ArrayList<CharSequence> items = new ArrayList<>();
        for (int i = 0; allowed != null && i < allowed.length(); i++) {
            final String id = allowed.optString(i);
            ids.add(id);
            items.add((id.equals(badge) ? "✓ " : "") + id);
        }
        if (badge != null) {
            ids.add(null);
            items.add(formatString(R.string.GlassgramApiTakeBadge, badge));
        }
        final String title = badge != null ? formatString(R.string.GlassgramApiBadgeNow, name, badge) : formatString(R.string.GlassgramApiBadgeNone, name);
        new AlertDialog.Builder(context)
                .setTitle(title)
                .setItems(items.toArray(new CharSequence[0]), (d, which) -> {
                    final String chosen = ids.get(which);
                    if (chosen == null) {
                        takeBadge(fragment, holder, badge);
                    } else {
                        askBadgeText(fragment, holder, chosen);
                    }
                })
                .setNegativeButton(getString(R.string.Cancel), null)
                .showGlasmio();
    }

    private static void askBadgeText(BaseFragment fragment, String holder, String badge) {
        final Activity context = fragment.getParentActivity();
        if (context == null) {
            return;
        }
        final EditTextBoldCursor field = field(context, getString(R.string.GlassgramApiBadgeTextHint), false, true);
        new AlertDialog.Builder(context)
                .setTitle(formatString(R.string.GlassgramApiGiveBadgeNamed, badge))
                .setMessage(getString(R.string.GlassgramApiBadgeTextInfo))
                .setView(wrap(context, field))
                .setPositiveButton(getString(R.string.GlassgramApiGive), (d, w) -> {
                    final String text = field.getText().toString().trim();
                    Object description = null;
                    final String[] parts = text.split("(?m)^\\s*---\\s*$");
                    if (parts.length == 2 && !parts[0].trim().isEmpty() && !parts[1].trim().isEmpty()) {
                        description = GlassgramApi.json("ru", parts[0].trim(), "en", parts[1].trim());
                    } else if (!text.isEmpty()) {
                        description = text;
                    }
                    final AlertDialog progress = progress(fragment);
                    GlassgramApi.call(fragment.getCurrentAccount(), "PUT", "/badges/" + Uri.encode(holder),
                            GlassgramApi.json("badge", badge, "text", description), response -> {
                                progress.dismiss();
                                if (response.ok()) {
                                    showDone(fragment, formatString(R.string.GlassgramApiBadgeGiven, badge));
                                    GlassgramBadges.refresh(true);
                                } else {
                                    showError(fragment, response);
                                }
                            });
                })
                .setNegativeButton(getString(R.string.Cancel), null)
                .show();
    }

    private static void takeBadge(BaseFragment fragment, String holder, String badge) {
        final AlertDialog progress = progress(fragment);
        GlassgramApi.call(fragment.getCurrentAccount(), "DELETE", "/badges/" + Uri.encode(holder), null, response -> {
            progress.dismiss();
            if (response.ok()) {
                showDone(fragment, formatString(R.string.GlassgramApiBadgeTaken, badge));
                GlassgramBadges.refresh(true);
            } else {
                showError(fragment, response);
            }
        });
    }

    // --- Winter decorations (the bot's shop) ------------------------------------------------------

    /** Asks whose, by user id, and edits their winter decorations. */
    public static void askUserAndEditPerks(BaseFragment fragment) {
        final Activity context = fragment.getParentActivity();
        if (context == null) {
            return;
        }
        final EditTextBoldCursor field = field(context, getString(R.string.GlassgramApiUserIdHint), true, false);
        new AlertDialog.Builder(context)
                .setTitle(getString(R.string.GlassgramApiGivePerks))
                .setView(wrap(context, field))
                .setPositiveButton(getString(R.string.OK), (d, w) -> {
                    final String id = field.getText().toString().trim();
                    if (id.matches("\\d{1,15}")) {
                        editPerks(fragment, Long.parseLong(id), id);
                    }
                })
                .setNegativeButton(getString(R.string.Cancel), null)
                .show();
    }

    /** Gives or takes a user's winter decorations (the garland, the winter profile), each by a tap. */
    public static void editPerks(BaseFragment fragment, long userId, CharSequence name) {
        if (fragment.getParentActivity() == null || userId <= 0) {
            return;
        }
        final AlertDialog progress = progress(fragment);
        GlassgramApi.call(fragment.getCurrentAccount(), "GET", "/perks/" + userId, null, response -> {
            progress.dismiss();
            if (response.ok()) {
                showPerks(fragment, userId, name, response.json.optJSONArray("available"), response.json.optJSONArray("perks"));
            } else {
                showError(fragment, response);
            }
        });
    }

    private static void showPerks(BaseFragment fragment, long userId, CharSequence name, JSONArray available, JSONArray have) {
        final Activity context = fragment.getParentActivity();
        if (context == null || available == null) {
            return;
        }
        final ArrayList<String> owned = new ArrayList<>();
        for (int i = 0; have != null && i < have.length(); i++) {
            owned.add(have.optString(i));
        }
        final CharSequence[] items = new CharSequence[available.length()];
        for (int i = 0; i < available.length(); i++) {
            final JSONObject perk = available.optJSONObject(i);
            final String id = perk != null ? perk.optString("id") : "";
            items[i] = (owned.contains(id) ? "✅ " : "➕ ") + (perk != null ? perk.optString("name", id) : id);
        }
        new AlertDialog.Builder(context)
                .setTitle(formatString(R.string.GlassgramApiPerksTitle, name))
                .setItems(items, (d, which) -> {
                    final JSONObject perk = available.optJSONObject(which);
                    if (perk == null) {
                        return;
                    }
                    final String id = perk.optString("id");
                    final JSONArray wanted = new JSONArray();
                    for (String own : owned) {
                        if (!own.equals(id)) {
                            wanted.put(own);
                        }
                    }
                    if (!owned.contains(id)) {
                        wanted.put(id);
                    }
                    final AlertDialog progress = progress(fragment);
                    GlassgramApi.call(fragment.getCurrentAccount(), "PUT", "/perks/" + userId, GlassgramApi.json("perks", wanted), response -> {
                        progress.dismiss();
                        if (response.ok()) {
                            showDone(fragment, getString(R.string.GlassgramApiPerksSaved));
                            GlassgramBadges.refresh(true);
                            showPerks(fragment, userId, name, available, response.json.optJSONArray("perks"));
                        } else {
                            showError(fragment, response);
                        }
                    });
                })
                .setNegativeButton(getString(R.string.Close), null)
                .showGlasmio();
    }

    public static boolean canManageUsernameBubbles(int account) {
        final GlassgramApi.Session session = GlassgramApi.getSession(account);
        return session != null && session.level == OWNER_LEVEL && session.can(GlassgramApi.RIGHT_BADGES);
    }

    public static void showUsernameBubbleSettings(BaseFragment fragment, long userId) {
        final int account = fragment.getCurrentAccount();
        if (fragment.getParentActivity() == null || userId <= 0 || !canManageUsernameBubbles(account)) return;
        final String path = "/username-bubbles/" + userId;
        final AlertDialog loading = progress(fragment);
        GlassgramApi.call(account, "GET", path, null, response -> {
            loading.dismiss();
            if (!response.ok()) {
                showError(fragment, response);
                return;
            }
            final Activity context = fragment.getParentActivity();
            final JSONObject settings = response.json.optJSONObject("settings");
            if (context == null || settings == null) return;
            GlassgramBadges.applyUsernameBubbleResponse(userId, response.json);
            final boolean enabled = settings.optBoolean("enabled");
            final Theme.ResourcesProvider colors = fragment.getResourceProvider();
            final TextCheckCell toggle = new TextCheckCell(context, 24, true, colors);
            toggle.setTextAndCheck(getString(R.string.GlassgramUsernameBubblesShow), enabled, false);
            toggle.setBackground(Theme.getSelectorDrawable(false));
            toggle.setOnClickListener(view -> toggle.setChecked(!toggle.isChecked()));
            new AlertDialog.Builder(context, colors)
                    .setTitle(getString(R.string.GlassgramUsernameBubblesTitle))
                    .setMessage(getString(R.string.GlassgramUsernameBubblesInfo))
                    .setView(toggle)
                    .setNegativeButton(getString(R.string.Cancel), null)
                    .setPositiveButton(getString(R.string.Save), (dialog, which) -> {
                        if (toggle.isChecked() != enabled) {
                            saveUsernameBubbleSettings(fragment, account, userId, path,
                                    GlassgramApi.json("enabled", toggle.isChecked()));
                        }
                    }).show();
        });
    }

    public static void showUsernameBubble(BaseFragment fragment, long userId, String username) {
        final int account = fragment.getCurrentAccount();
        final MessagesController messages = MessagesController.getInstance(account);
        if (fragment.getParentActivity() == null || !GlassgramBadges.getUsernameBubbles(userId).enabled
                || !GlassgramUsernameBubbles.activeNames(messages.getUser(userId)).contains(username)) return;
        if (username.equals(openingUsernameBubbles.put(fragment, username))) return;

        final TL_fragment.TL_getCollectibleInfo request = new TL_fragment.TL_getCollectibleInfo();
        final TL_fragment.TL_inputCollectibleUsername input = new TL_fragment.TL_inputCollectibleUsername();
        input.username = username;
        request.collectible = input;
        final ConnectionsManager connections = ConnectionsManager.getInstance(account);
        final int requestId = connections.sendRequest(request, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
            if (!username.equals(openingUsernameBubbles.get(fragment))) return;
            openingUsernameBubbles.remove(fragment);
            final Activity context = fragment.getParentActivity();
            final TLRPC.User owner = messages.getUser(userId);
            if (context == null || !GlassgramBadges.getUsernameBubbles(userId).enabled
                    || !GlassgramUsernameBubbles.activeNames(owner).contains(username)) return;
            if (response instanceof TL_fragment.TL_collectibleInfo) {
                final boolean mine = userId == UserConfig.getInstance(account).getClientUserId();
                FragmentUsernameBottomSheet.open(context, FragmentUsernameBottomSheet.TYPE_USERNAME, username, owner,
                        (TL_fragment.TL_collectibleInfo) response, fragment.getResourceProvider(),
                        mine ? () -> showUsernameBubbleColor(fragment, userId, username) : null);
            } else {
                BulletinFactory.showError(error);
            }
        }));
        connections.bindRequestToGuid(requestId, fragment.getClassGuid());
    }

    private static void showUsernameBubbleColor(BaseFragment fragment, long userId, String username) {
        final Activity context = fragment.getParentActivity();
        final GlassgramUsernameBubbles settings = GlassgramBadges.getUsernameBubbles(userId);
        if (context == null || !settings.enabled) return;
        final Theme.ResourcesProvider colors = fragment.getResourceProvider();
        final ColorPicker picker = new ColorPicker(context, false, (color, index, apply) -> {});
        picker.setResourcesProvider(colors);
        picker.setType(0, false, 1, 1, false, 0, false);
        picker.setColor(settings.colorFor(username), 0);
        new AlertDialog.Builder(context, colors)
                .setTitle(getString(R.string.GlassgramUsernameBubbleColor))
                .setView(picker, 276)
                .setNegativeButton(getString(R.string.Cancel), null)
                .setNeutralButton(getString(R.string.GlassgramUsernameBubbleReset), (dialog, which) ->
                        saveUsernameBubbleColor(fragment, userId, username, null))
                .setPositiveButton(getString(R.string.Save), (dialog, which) ->
                        saveUsernameBubbleColor(fragment, userId, username, String.format(Locale.ROOT, "#%06X", picker.getColor() & 0xFFFFFF)))
                .show();
    }

    private static void saveUsernameBubbleColor(BaseFragment fragment, long userId, String username, String color) {
        final int account = fragment.getCurrentAccount();
        withSession(fragment, () -> {
            if (userId != UserConfig.getInstance(account).getClientUserId()) return;
            saveUsernameBubbleSettings(fragment, account, userId, "/username-bubbles/color",
                    GlassgramApi.json("key", GlassgramUsernameBubbles.colorKey(username), "color", color));
        });
    }

    private static void saveUsernameBubbleSettings(BaseFragment fragment, int account, long userId, String path, JSONObject body) {
        final AlertDialog saving = progress(fragment);
        GlassgramApi.call(account, "PUT", path, body, response -> {
            saving.dismiss();
            if (response.ok()) {
                GlassgramBadges.applyUsernameBubbleResponse(userId, response.json);
                showDone(fragment, getString(R.string.GlassgramApiSaved));
            } else {
                showError(fragment, response);
            }
        });
    }

    public static void grantProfileGift(BaseFragment fragment, long userId, CharSequence name) {
        Activity context = fragment.getParentActivity();
        int account = fragment.getCurrentAccount();
        if (context == null || userId <= 0 || !GlassgramApi.can(account, GlassgramApi.RIGHT_BADGES)) return;
        EditTextBoldCursor source = field(context, getString(R.string.GlassgramProfileGiftGrantHint), false, true);
        source.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        AlertDialog dialog = new AlertDialog.Builder(context)
                .setTitle(formatString(R.string.GlassgramProfileGiftGrantTitle, name))
                .setView(wrap(context, source))
                .setPositiveButton(getString(R.string.GlassgramProfileGiftGrant), null)
                .setNeutralButton(getString(R.string.GlassgramTesterDuck), null)
                .setNegativeButton(getString(R.string.Cancel), null)
                .show();
        View grant = dialog.getButton(DialogInterface.BUTTON_POSITIVE);
        View duck = dialog.getButton(DialogInterface.BUTTON_NEUTRAL);
        grant.setOnClickListener(view -> {
            String value = source.getText().toString().trim();
            if (value.isEmpty() || GlassgramProfileGift.DUCK.equals(value)) {
                source.setError(getString(R.string.GlassgramProfileGiftGrantLinkRequired));
                return;
            }
            submitProfileGift(fragment, userId, value, dialog, grant, duck);
        });
        duck.setOnClickListener(view -> submitProfileGift(fragment, userId, GlassgramProfileGift.DUCK, dialog, grant, duck));
    }

    private static void submitProfileGift(BaseFragment fragment, long userId, String source, AlertDialog dialog,
                                          View grant, View duck) {
        grant.setEnabled(false);
        duck.setEnabled(false);
        GlassgramApi.call(fragment.getCurrentAccount(), "POST", "/profile-gifts/" + userId,
                GlassgramApi.json("source", source), response -> {
                    if (response.ok()) {
                        dialog.dismiss();
                        GlassgramBadges.applyProfileGiftResponse(userId, response.json);
                        showDone(fragment, getString(response.json.optBoolean("changed")
                                ? R.string.GlassgramProfileGiftGranted : R.string.GlassgramProfileGiftAlreadyGranted));
                    } else {
                        grant.setEnabled(true);
                        duck.setEnabled(true);
                        // Keep the submitted text so the administrator can correct it or retry.
                        if (dialog.isShowing() && fragment.getParentActivity() != null) {
                            new AlertDialog.Builder(fragment.getParentActivity())
                                    .setTitle(getString(R.string.GlassgramProfileGiftMenu))
                                    .setMessage(response.message())
                                    .setPositiveButton(getString(R.string.OK), null)
                                    .showGlasmio();
                        }
                    }
                });
    }

    public static void showProfileGift(BaseFragment fragment, long ownerId, GlassgramProfileGift gift) {
        showProfileGift(fragment, ownerId, gift, false);
    }

    public static void showTransferredProfileGift(BaseFragment fragment, GlassgramProfileGift gift) {
        showProfileGift(fragment, 0, gift, true);
    }

    private static void showProfileGift(BaseFragment fragment, long ownerId, GlassgramProfileGift gift, boolean transferPreview) {
        Activity context = fragment == null ? null : fragment.getParentActivity();
        if (context == null) return;
        int account = fragment.getCurrentAccount();
        Theme.ResourcesProvider colors = fragment.getResourceProvider();
        boolean owner = !transferPreview && ownerId == UserConfig.getInstance(account).getClientUserId();
        boolean canRevoke = !transferPreview && GlassgramApi.can(account, GlassgramApi.RIGHT_BADGES);
        String link = gift.slug.isEmpty() ? null : "https://t.me/nft/" + gift.slug;
        String backgroundLabel = getString(gift.background ? R.string.GlassgramProfileGiftClearBackground : R.string.GlassgramProfileGiftApplyBackground);

        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                int radius = dp(12);
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight() + radius, radius);
            }
        });
        root.setClipToOutline(true);
        BottomSheet sheet = new BottomSheet.Builder(context, false, colors)
                .setApplyTopPadding(false).setApplyBottomPadding(false).setCustomView(root).create();
        sheet.useBackgroundTopPadding = false;
        ScrollView scroll = new ScrollView(context);
        scroll.setVerticalScrollBarEnabled(false);
        root.addView(scroll, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 1f));
        LinearLayout contents = new LinearLayout(context);
        contents.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(contents);

        Runnable transfer = () -> {
            sheet.dismiss();
            pickProfileGiftRecipient(fragment, gift, gift.getTitle(gift.getOriginal(account)));
        };
        Runnable changeBackground = () -> {
            sheet.dismiss();
            setProfileGiftBackground(fragment, gift);
        };
        Runnable share = () -> {
            Intent intent = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, link);
            context.startActivity(Intent.createChooser(intent, null));
        };
        View.OnClickListener menu = anchor -> {
            int[] location = new int[2];
            sheet.getContainer().getLocationInWindow(location);
            ItemOptions options = ItemOptions.makeOptions(sheet.getContainer(), colors, anchor)
                    .addIf(owner, gift.pinned ? R.drawable.msg_unpin : R.drawable.msg_pin,
                            getString(gift.pinned ? R.string.GlassgramProfileGiftUnpin : R.string.GlassgramProfileGiftPin), () -> {
                                sheet.dismiss();
                                pinProfileGift(fragment, gift);
                            })
                    .addIf(link != null, R.drawable.msg_link, getString(R.string.CopyLink), () -> AndroidUtilities.addToClipboard(link))
                    .addIf(link != null, R.drawable.msg_view_file, getString(R.string.GlassgramProfileGiftOriginal), () -> Browser.openUrl(context, link))
                    .addIf(canRevoke, R.drawable.msg_delete, getString(R.string.GlassgramProfileGiftRevoke), true, () -> {
                        sheet.dismiss();
                        confirmProfileGiftRevocation(fragment, ownerId, gift, gift.getTitle(gift.getOriginal(account)));
                    })
                    .setDrawScrim(false).setOnTopOfScrim().setDimAlpha(0)
                    .translate(location[0] + sheet.getBackgroundPaddingLeft(), -dp(2));
            sheet.showSimpleMenu(anchor, options);
        };
        StarGiftSheet.TopView header = new StarGiftSheet.TopView(context, colors, sheet::dismiss, menu, null,
                v -> transfer.run(), v -> changeBackground.run(), v -> share.run(), null, null) {
            @Override
            protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                super.onMeasure(widthMeasureSpec, heightMeasureSpec);
                // TopView also measures Telegram's hidden crafting and upgrade pages.
                setMeasuredDimension(getMeasuredWidth(), getFinalHeight());
            }
        };
        header.optionsView.setContentDescription(getString(R.string.GlassgramProfileGiftActions));
        contents.addView(header, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        if (gift.isDuck()) {
            ImageView duck = new ImageView(context);
            duck.setImageResource(R.drawable.glassgram_tester_duck);
            duck.setScaleType(ImageView.ScaleType.FIT_CENTER);
            header.imageLayout.addView(duck, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
        }

        TableView details = new TableView(context, colors);
        contents.addView(details, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 14, 16, 14, 16));
        if (!transferPreview) details.addRowUserWithEmojiStatus(getString(R.string.Gift2Owner), account, ownerId, sheet::dismiss);
        Runnable bindAppearance = () -> {
            TL_stars.TL_starGiftUnique original = gift.getOriginal(account);
            header.setGift(gift.appearance(original), owner, false, false, link != null, false);
            SpannableStringBuilder title = new SpannableStringBuilder(gift.getTitle(original));
            if (original != null && original.num > 0) {
                int start = title.length();
                title.append(" #").append(LocaleController.formatNumber(original.num, ','));
                title.setSpan(new RelativeSizeSpan(.85f), start, title.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                title.setSpan(new EllipsizeSpanAnimator.TextAlphaSpan(0xBE), start, title.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            header.setText(StarGiftSheet.PAGE_INFO, title, null, "glassGram", null);
            header.optionsView.setVisibility(owner || canRevoke || link != null ? View.VISIBLE : View.GONE);
            header.buttons[1].set(R.drawable.filled_card_color, backgroundLabel, false);
            header.buttons[2].set(R.drawable.filled_share, getString(R.string.Gift2ActionShare), false);
            header.buttons[2].setVisibility(link == null ? View.GONE : View.VISIBLE);
            header.buttons[2].setOnClickListener(v -> share.run());
            ((LinearLayout.LayoutParams) header.buttons[1].getLayoutParams()).rightMargin = link == null ? 0 : dp(11);
            final int fixedRows = transferPreview ? 0 : 1;
            if (details.getChildCount() > fixedRows) details.removeViews(fixedRows, details.getChildCount() - fixedRows);
            if (transferPreview) {
                header.buttons[0].setVisibility(View.GONE);
                header.buttons[1].setVisibility(View.GONE);
                header.buttons[2].setVisibility(View.GONE);
                header.optionsView.setVisibility(View.GONE);
            }
            if (original != null) {
                for (TL_stars.StarGiftAttribute attribute : original.attributes) {
                    StarGiftSheet.addAttributeRow(details, attribute);
                }
            }
        };
        NotificationCenter.getInstance(account).listen(header, NotificationCenter.glassgramProfileGiftLoaded, args -> {
            if (gift.id.equals(args[0])) bindAppearance.run();
        });
        bindAppearance.run();

        ButtonWithCounterView close = new ButtonWithCounterView(context, colors).setRound();
        close.setText(getString(R.string.OK), false);
        root.addView(close, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48, 14, 12, 14, 12));
        close.setOnClickListener(v -> sheet.dismiss());
        fragment.showDialog(sheet);
    }

    private static void confirmProfileGiftRevocation(BaseFragment fragment, long ownerId, GlassgramProfileGift gift, String title) {
        Activity context = fragment.getParentActivity();
        if (context == null) return;
        fragment.showDialog(new AlertDialog.Builder(context)
                .setTitle(getString(R.string.GlassgramProfileGiftRevoke))
                .setMessage(formatString(R.string.GlassgramProfileGiftRevokeConfirm, title))
                .setNegativeButton(getString(R.string.Cancel), null)
                .setPositiveButton(getString(R.string.GlassgramProfileGiftRevoke), (dialog, which) ->
                        GlassgramApi.call(fragment.getCurrentAccount(), "DELETE", "/profile-gifts/" + ownerId + "/" + gift.id, null, response -> {
                            if (response.ok()) {
                                GlassgramBadges.applyProfileGiftResponse(ownerId, response.json);
                                showDone(fragment, getString(R.string.GlassgramProfileGiftRevoked));
                            } else {
                                showError(fragment, response);
                            }
                        }))
                .create());
    }

    private static void pickProfileGiftRecipient(BaseFragment fragment, GlassgramProfileGift gift, String title) {
        int account = fragment.getCurrentAccount();
        if (fragment.getParentActivity() == null) return;
        if (GlassgramApi.getSession(account) == null) {
            signIn(fragment, () -> pickProfileGiftRecipient(fragment, gift, title));
            return;
        }
        long ownerId = UserConfig.getInstance(account).getClientUserId();
        Bundle args = new Bundle();
        args.putBoolean("onlySelect", true);
        args.putInt("dialogsType", DialogsActivity.DIALOGS_TYPE_USERS_ONLY);
        DialogsActivity picker = new DialogsActivity(args);
        picker.setCurrentAccount(account);
        picker.setDelegate((selected, dids, message, param, notify, scheduleDate, scheduleRepeatPeriod, topicsFragment) -> {
            if (dids.size() != 1 || selected.getParentActivity() == null) return false;
            long recipient = dids.get(0).dialogId;
            if (recipient <= 0 || recipient == ownerId) {
                BulletinFactory.of(selected).createErrorBulletin(getString(R.string.GlassgramProfileGiftChooseRecipient)).show();
                return false;
            }
            selected.showDialog(new AlertDialog.Builder(selected.getParentActivity())
                    .setTitle(getString(R.string.GlassgramProfileGiftTransfer))
                    .setMessage(formatString(R.string.GlassgramProfileGiftTransferConfirm, title, DialogObject.getName(account, recipient))
                            + "\n\n" + getString(R.string.GlassgramGiftTransferMessageConfirm))
                    .setNegativeButton(getString(R.string.Cancel), null)
                    .setPositiveButton(getString(R.string.GlassgramProfileGiftTransfer), (dialog, which) -> {
                        AlertDialog loading = progress(selected);
                        GlassgramApi.call(account, "POST", "/profile-gifts/transfer",
                                GlassgramApi.json("id", gift.id, "recipient_id", recipient), response -> {
                                    loading.dismiss();
                                    if (response.ok()) {
                                        GlassgramBadges.applyProfileGiftResponse(ownerId, response.json);
                                        GlassgramBadges.applyProfileGiftResponse(recipient, GlassgramApi.json("gifts", response.json.optJSONArray("recipient_gifts")));
                                        final boolean notificationQueued = sendProfileGiftTransferMessage(account, recipient, gift);
                                        selected.finishFragment();
                                        showDone(fragment, getString(notificationQueued
                                                ? R.string.GlassgramProfileGiftTransferred
                                                : R.string.GlassgramGiftTransferMessageSkipped));
                                    } else {
                                        showError(selected, response);
                                    }
                                });
                    }).create());
            return false;
        });
        fragment.presentFragment(picker);
    }

    /**
     * A glassGram transfer is not a Telegram Star Gift transfer. Use a real, explicitly
     * branded chat message with native formatting instead of fabricating a Telegram service action.
     * Called only after our server has confirmed the transfer.
     */
    private static boolean sendProfileGiftTransferMessage(int account, long recipient, GlassgramProfileGift gift) {
        final MessagesController messages = MessagesController.getInstance(account);
        // A gift transfer must never charge Stars for the extra chat notification.
        if (messages.getSendPaidMessagesStars(recipient) > 0
                || DialogObject.getMessagesStarsPrice(messages.isUserContactBlocked(recipient)) > 0) {
            return false;
        }

        final TL_stars.TL_starGiftUnique original = gift.getOriginal(account);
        String title = gift.getTitle(original).replace('\n', ' ').replace('\r', ' ').trim();
        if (title.isEmpty()) title = gift.slug;
        if (original != null && original.num > 0) {
            title += " #" + LocaleController.formatNumber(original.num, ',');
        }
        final String header = getString(R.string.GlassgramGiftTransferMessageHeader);
        final String footer = getString(R.string.GlassgramGiftTransferMessageFooter);
        final String message = header + "\n" + title + "\n" + footer;
        final ArrayList<TLRPC.MessageEntity> entities = new ArrayList<>();
        final TLRPC.TL_messageEntityBold headerBold = new TLRPC.TL_messageEntityBold();
        headerBold.offset = 0;
        headerBold.length = header.length();
        entities.add(headerBold);
        final TLRPC.TL_messageEntityTextUrl transferMarker = new TLRPC.TL_messageEntityTextUrl();
        transferMarker.offset = 0;
        transferMarker.length = header.length();
        transferMarker.url = gift.transferMessageUrl(original);
        entities.add(transferMarker);

        final TLRPC.TL_messageEntityBlockquote card = new TLRPC.TL_messageEntityBlockquote();
        card.offset = header.length() + 1;
        card.length = message.length() - card.offset;
        entities.add(card);
        if (!title.isEmpty()) {
            final TLRPC.TL_messageEntityBold giftBold = new TLRPC.TL_messageEntityBold();
            giftBold.offset = card.offset;
            giftBold.length = title.length();
            entities.add(giftBold);
        }
        SendMessagesHelper.getInstance(account).sendMessage(SendMessagesHelper.SendMessageParams.of(
                message, recipient, null, null, null, false, entities, null, null, true, 0, 0, null, false));
        return true;
    }

    private static void setProfileGiftBackground(BaseFragment fragment, GlassgramProfileGift gift) {
        int account = fragment.getCurrentAccount();
        if (GlassgramApi.getSession(account) == null) {
            signIn(fragment, () -> setProfileGiftBackground(fragment, gift));
            return;
        }
        long userId = UserConfig.getInstance(account).getClientUserId();
        boolean enabled = !gift.background;
        GlassgramBadges.PendingGiftEdit edit = GlassgramBadges.beginProfileGiftEdit(userId, gift.id,
                GlassgramBadges.GiftSetting.BACKGROUND, enabled);
        GlassgramApi.call(account, "PUT", "/profile-gifts/background", GlassgramApi.json("id", gift.id, "enabled", enabled), response -> {
            GlassgramBadges.finishProfileGiftEdit(edit, response.ok() ? response.json : null);
            if (!response.ok()) showError(fragment, response);
        });
    }

    public static void reorderProfileGifts(BaseFragment fragment, long ownerId, List<String> order, String moveToEnd) {
        final int account = fragment.getCurrentAccount();
        if (ownerId != UserConfig.getInstance(account).getClientUserId()) return;
        withSession(fragment, () -> {
            if (ownerId != UserConfig.getInstance(account).getClientUserId()) return;
            GlassgramBadges.PendingGiftEdit edit = GlassgramBadges.beginProfileGiftReorder(ownerId, order, moveToEnd);
            GlassgramApi.call(account, "PUT", "/profile-gifts/reorder",
                    GlassgramApi.json("order", new JSONArray(order), "allow_mixed", true, "move_to_end", moveToEnd), response -> {
                        GlassgramBadges.finishProfileGiftEdit(edit, response.ok() ? response.json : null);
                        if (!response.ok()) showError(fragment, response);
                    });
        });
    }

    private static void pinProfileGift(BaseFragment fragment, GlassgramProfileGift gift) {
        int account = fragment.getCurrentAccount();
        if (GlassgramApi.getSession(account) == null) {
            signIn(fragment, () -> pinProfileGift(fragment, gift));
            return;
        }
        long userId = UserConfig.getInstance(account).getClientUserId();
        boolean pinned = !gift.pinned;
        GlassgramBadges.PendingGiftEdit edit = GlassgramBadges.beginProfileGiftEdit(userId, gift.id,
                GlassgramBadges.GiftSetting.PIN, pinned);
        GlassgramApi.call(account, "PUT", "/profile-gifts/pin", GlassgramApi.json("id", gift.id, "pinned", pinned), response -> {
            GlassgramBadges.finishProfileGiftEdit(edit, response.ok() ? response.json : null);
            if (!response.ok()) showError(fragment, response);
        });
    }

    // --- The winter look's days ---------------------------------------------------------------

    /** The days of the winter look on every phone: the team's, or the app's own (December 10 to January 14). */
    public static void showWinterDays(BaseFragment fragment) {
        if (fragment.getParentActivity() == null) {
            return;
        }
        final AlertDialog progress = progress(fragment);
        GlassgramApi.call(fragment.getCurrentAccount(), "GET", "/config/winter", null, response -> {
            progress.dismiss();
            if (response.ok()) {
                showWinterDays(fragment, response.json.optJSONObject("winter"));
            } else {
                showError(fragment, response);
            }
        });
    }

    /** "2026-12-10" as a Calendar, or null. */
    private static java.util.Calendar dayOf(String text) {
        if (text == null || !text.matches("\\d{4}-\\d{2}-\\d{2}")) {
            return null;
        }
        final java.util.Calendar c = java.util.Calendar.getInstance();
        c.clear();
        c.set(Integer.parseInt(text.substring(0, 4)), Integer.parseInt(text.substring(5, 7)) - 1, Integer.parseInt(text.substring(8, 10)));
        return c;
    }

    private static String dayText(java.util.Calendar day) {
        return DateFormat.getDateInstance(DateFormat.MEDIUM).format(day.getTime());
    }

    private static String dayValue(java.util.Calendar day) {
        return String.format(java.util.Locale.US, "%04d-%02d-%02d", day.get(java.util.Calendar.YEAR), day.get(java.util.Calendar.MONTH) + 1, day.get(java.util.Calendar.DAY_OF_MONTH));
    }

    private static void showWinterDays(BaseFragment fragment, JSONObject winter) {
        final Activity context = fragment.getParentActivity();
        if (context == null) {
            return;
        }
        final java.util.Calendar start = winter != null ? dayOf(winter.optString("start")) : null;
        final java.util.Calendar end = winter != null ? dayOf(winter.optString("end")) : null;
        final boolean set = start != null && end != null;
        final String now = set ? formatString(R.string.GlassgramApiWinterNow, dayText(start), dayText(end)) : getString(R.string.GlassgramApiWinterDefault);
        final Runnable change = () -> {
                    // the days to start from: the team's, or the coming winter's own
                    final java.util.Calendar today = java.util.Calendar.getInstance();
                    java.util.Calendar first = start;
                    if (first == null) {
                        first = java.util.Calendar.getInstance();
                        first.clear();
                        first.set(today.get(java.util.Calendar.YEAR), java.util.Calendar.DECEMBER, 10);
                    }
                    final java.util.Calendar firstShown = first;
                    pickDay(context, getString(R.string.GlassgramApiWinterFirst), firstShown, picked -> {
                        java.util.Calendar last = end;
                        if (last == null || !last.after(picked)) {
                            last = (java.util.Calendar) picked.clone();
                            last.add(java.util.Calendar.DAY_OF_MONTH, 35);
                        }
                        pickDay(context, getString(R.string.GlassgramApiWinterLast), last, pickedLast -> {
                            if (pickedLast.before(picked)) {
                                BulletinFactory.of(fragment).createErrorBulletin(getString(R.string.GlassgramApiWinterBadEnd)).show();
                                return;
                            }
                            saveWinterDays(fragment, picked, pickedLast);
                        });
                    });
        };
        final Runnable reset = () -> {
                final AlertDialog progress = progress(fragment);
                GlassgramApi.call(fragment.getCurrentAccount(), "DELETE", "/config/winter", null, response -> {
                    progress.dismiss();
                    if (response.ok()) {
                        showDone(fragment, getString(R.string.GlassgramApiWinterResetDone));
                        org.telegram.messenger.GlassgramRemoteConfig.refresh(0, null);
                    } else {
                        showError(fragment, response);
                    }
                });
        };
        final String title = getString(R.string.GlassgramApiWinterDays);
        final String message = now + "\n\n" + getString(R.string.GlassgramApiWinterInfo);
        if (org.telegram.messenger.GlassgramConfig.glassPanels && context.getWindow().getDecorView().getWidth() > 0) {
            org.telegram.liquidglass.GlasmioNativeWindows.alert(context, title, message,
                    getString(R.string.Close), getString(R.string.GlassgramApiWinterChange), change,
                    set ? getString(R.string.GlassgramApiWinterReset) : null, set ? reset : null,
                    Theme.isCurrentThemeDark(), Theme.getColor(Theme.key_dialogButton));
        } else {
            final AlertDialog.Builder builder = new AlertDialog.Builder(context)
                    .setTitle(title).setMessage(message)
                    .setPositiveButton(getString(R.string.GlassgramApiWinterChange), (d, w) -> change.run())
                    .setNegativeButton(getString(R.string.Close), null);
            if (set) builder.setNeutralButton(getString(R.string.GlassgramApiWinterReset), (d, w) -> reset.run());
            builder.show();
        }
    }

    private static void pickDay(Activity context, CharSequence title, java.util.Calendar initial, Utilities.Callback<java.util.Calendar> onPicked) {
        final android.app.DatePickerDialog dialog = new android.app.DatePickerDialog(context, (view, year, month, day) -> {
            final java.util.Calendar picked = java.util.Calendar.getInstance();
            picked.clear();
            picked.set(year, month, day);
            onPicked.run(picked);
        }, initial.get(java.util.Calendar.YEAR), initial.get(java.util.Calendar.MONTH), initial.get(java.util.Calendar.DAY_OF_MONTH));
        dialog.setTitle(title);
        dialog.show();
    }

    private static void saveWinterDays(BaseFragment fragment, java.util.Calendar first, java.util.Calendar last) {
        final AlertDialog progress = progress(fragment);
        GlassgramApi.call(fragment.getCurrentAccount(), "PUT", "/config/winter",
                GlassgramApi.json("start", dayValue(first), "end", dayValue(last)), response -> {
                    progress.dismiss();
                    if (response.ok()) {
                        showDone(fragment, formatString(R.string.GlassgramApiWinterSaved, dayText(first), dayText(last)));
                        // this phone at once; the others within their next look at the rules
                        org.telegram.messenger.GlassgramRemoteConfig.refresh(0, null);
                    } else {
                        showError(fragment, response);
                    }
                });
    }

    // --- Crashes ----------------------------------------------------------------------------------

    public static void showCrashes(BaseFragment fragment) {
        if (fragment.getParentActivity() == null) {
            return;
        }
        final int account = fragment.getCurrentAccount();
        final AlertDialog progress = progress(fragment);
        GlassgramApi.call(account, "GET", "/crashes?days=30", null, response -> {
            progress.dismiss();
            if (!response.ok()) {
                showError(fragment, response);
                return;
            }
            final JSONArray crashes = response.json.optJSONArray("crashes");
            if (crashes == null || crashes.length() == 0) {
                showDone(fragment, getString(R.string.GlassgramApiNoCrashes));
                return;
            }
            showCrashList(fragment, crashes);
        });
    }

    /* The crashes of 30 days as cards, the most frequent first: what kind of crash it is (an
       exception in the code, memory running out, a crash in native code with its signal, the app
       not responding, a plugin's Python), its name and message on two lines, how many times on how
       many installs and in which versions, and a bar of how often against the most frequent one.
       A card opens the crash: its devices, its last cases and the trace, to read and to copy. */

    private static final int KIND_JAVA = 0, KIND_MEMORY = 1, KIND_NATIVE = 2, KIND_ANR = 3, KIND_PYTHON = 4, KIND_OTHER = 5;
    private static final int[] KIND_COLORS = {0xFFE5534B, 0xFFF09A37, 0xFF9B6DFF, 0xFFE0B02E, 0xFF3D8BFF, 0xFF8E8E93};
    private static final int[] KIND_LABELS = {
            R.string.GlassgramApiCrashKindJava, R.string.GlassgramApiCrashKindMemory, R.string.GlassgramApiCrashKindNative,
            R.string.GlassgramApiCrashKindAnr, R.string.GlassgramApiCrashKindPython, R.string.GlassgramApiCrashKindOther};

    /** A crash's title read: its kind, a short name and the rest of it. */
    private static final class CrashTitle {
        int kind;
        String name;
        String detail;
    }

    private static CrashTitle readCrashTitle(String title) {
        final CrashTitle read = new CrashTitle();
        title = title == null ? "" : title.trim();
        final String lower = title.toLowerCase(java.util.Locale.ROOT);
        if (lower.startsWith("native crash")) {
            read.kind = KIND_NATIVE;
            final java.util.regex.Matcher status = java.util.regex.Pattern.compile("status (\\d+)").matcher(title);
            read.name = status.find() ? signalName(Integer.parseInt(status.group(1))) : getString(R.string.GlassgramApiCrashKindNative);
            read.detail = title.substring("native crash".length()).replaceFirst("^[,:\\s]+", "");
            return read;
        }
        if (lower.startsWith("anr")) {
            read.kind = KIND_ANR;
            read.name = "ANR";
            read.detail = title.replaceFirst("^(?i)anr[^,:]*[,:\\s]*", "");
            return read;
        }
        // an exception: its class without its package, then its message
        final int colon = title.indexOf(':');
        final String type = (colon > 0 ? title.substring(0, colon) : title).trim();
        read.detail = colon > 0 ? title.substring(colon + 1).trim() : "";
        final int dot = type.lastIndexOf('.');
        read.name = dot >= 0 && dot < type.length() - 1 ? type.substring(dot + 1) : type;
        if (type.contains("OutOfMemory")) {
            read.kind = KIND_MEMORY;
        } else if (type.startsWith("com.chaquo.python")) {
            read.kind = KIND_PYTHON;
        } else if (type.indexOf(' ') < 0 && dot > 0) {
            read.kind = KIND_JAVA;
        } else {
            read.kind = KIND_OTHER;
            read.name = title;
            read.detail = "";
        }
        if (TextUtils.isEmpty(read.name)) {
            read.name = getString(R.string.GlassgramApiCrashKindOther);
        }
        return read;
    }

    /** A native crash's exit status, as its signal. */
    private static String signalName(int status) {
        switch (status) {
            case 4: return "SIGILL";
            case 5: return "SIGTRAP";
            case 6: return "SIGABRT";
            case 7: return "SIGBUS";
            case 8: return "SIGFPE";
            case 9: return "SIGKILL";
            case 11: return "SIGSEGV";
            default: return "status " + status;
        }
    }

    /** Android's version for an SDK level, the way people know it. */
    private static String androidVersion(int sdk) {
        switch (sdk) {
            case 36: return "16";
            case 35: return "15";
            case 34: return "14";
            case 33: return "13";
            case 32: return "12L";
            case 31: return "12";
            case 30: return "11";
            case 29: return "10";
            case 28: return "9";
            case 27: return "8.1";
            case 26: return "8";
            default: return sdk > 0 ? "SDK " + sdk : "?";
        }
    }

    private static String crashCounts(JSONObject crash) {
        final StringBuilder meta = new StringBuilder();
        meta.append(LocaleController.formatPluralString("GlassgramApiCrashTimes", crash.optInt("count")))
                .append(" · ").append(LocaleController.formatPluralString("GlassgramApiCrashInstalls", crash.optInt("installs")));
        final JSONArray versions = crash.optJSONArray("versions");
        if (versions != null && versions.length() > 0) {
            meta.append(" · ").append(join(versions));
        }
        return meta.toString();
    }

    private static void showCrashList(BaseFragment fragment, JSONArray crashes) {
        final Activity context = fragment.getParentActivity();
        if (context == null) {
            return;
        }
        int total = 0, most = 1;
        for (int i = 0; i < crashes.length(); i++) {
            final JSONObject crash = crashes.optJSONObject(i);
            if (crash == null) continue;
            total += crash.optInt("count");
            most = Math.max(most, crash.optInt("count"));
        }
        final android.widget.LinearLayout list = new android.widget.LinearLayout(context);
        list.setOrientation(android.widget.LinearLayout.VERTICAL);
        list.setPadding(0, dp(4), 0, dp(8));
        for (int i = 0; i < crashes.length(); i++) {
            final JSONObject crash = crashes.optJSONObject(i);
            if (crash == null) continue;
            list.addView(crashCard(context, crash, most, () -> showCrash(fragment, crash)),
                    LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        }
        final ScrollView scroll = new ScrollView(context);
        scroll.addView(list);
        new AlertDialog.Builder(context)
                .setTitle(getString(R.string.GlassgramApiCrashesTitle))
                .setSubtitle(formatString(R.string.GlassgramApiCrashesTotal, total, crashes.length()))
                .setView(scroll)
                .setNegativeButton(getString(R.string.Close), null)
                .show();
    }

    private static View crashCard(Context context, JSONObject crash, int most, Runnable onClick) {
        final CrashTitle title = readCrashTitle(crash.optString("title"));
        final int color = KIND_COLORS[title.kind];
        final android.widget.LinearLayout card = new android.widget.LinearLayout(context);
        card.setOrientation(android.widget.LinearLayout.VERTICAL);
        card.setPadding(dp(24), dp(10), dp(24), dp(10));
        card.setBackground(Theme.getSelectorDrawable(false));
        card.setOnClickListener(v -> onClick.run());

        // the kind, as a chip of its color, then the name
        final android.widget.LinearLayout head = new android.widget.LinearLayout(context);
        head.setOrientation(android.widget.LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        final TextView chip = new TextView(context);
        chip.setText(getString(KIND_LABELS[title.kind]));
        chip.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 11);
        chip.setTypeface(AndroidUtilities.bold());
        chip.setTextColor(color);
        chip.setSingleLine(true);
        chip.setPadding(dp(7), dp(2), dp(7), dp(2));
        chip.setBackground(Theme.createRoundRectDrawable(dp(6), Theme.multAlpha(color, .16f)));
        head.addView(chip, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, 0, 0, 8, 0));
        final TextView name = new TextView(context);
        name.setText(title.name);
        name.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
        name.setTypeface(AndroidUtilities.bold());
        name.setTextColor(Theme.getColor(Theme.key_dialogTextBlack));
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        head.addView(name, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f));
        card.addView(head, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        // what it says, on two lines at most
        if (!TextUtils.isEmpty(title.detail)) {
            final TextView detail = new TextView(context);
            detail.setText(title.detail);
            detail.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
            detail.setTextColor(Theme.getColor(Theme.key_dialogTextGray3));
            detail.setMaxLines(2);
            detail.setEllipsize(TextUtils.TruncateAt.END);
            card.addView(detail, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 3, 0, 0));
        }

        // how many times, on how many installs, in which versions
        final TextView meta = new TextView(context);
        meta.setText(crashCounts(crash));
        meta.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12);
        meta.setTextColor(Theme.getColor(Theme.key_dialogTextGray2));
        meta.setSingleLine(true);
        meta.setEllipsize(TextUtils.TruncateAt.END);
        card.addView(meta, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 4, 0, 0));

        // how often, against the most frequent one
        final android.widget.LinearLayout bar = new android.widget.LinearLayout(context);
        bar.setOrientation(android.widget.LinearLayout.HORIZONTAL);
        bar.setBackground(Theme.createRoundRectDrawable(dp(2), Theme.multAlpha(Theme.getColor(Theme.key_dialogTextGray3), .15f)));
        final View fill = new View(context);
        fill.setBackground(Theme.createRoundRectDrawable(dp(2), color));
        final int count = Math.max(1, crash.optInt("count"));
        bar.addView(fill, LayoutHelper.createLinear(0, LayoutHelper.MATCH_PARENT, (float) count));
        if (most > count) {
            bar.addView(new View(context), LayoutHelper.createLinear(0, LayoutHelper.MATCH_PARENT, (float) (most - count)));
        }
        card.addView(bar, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 4, 0, 7, 0, 0));
        return card;
    }

    /** A crash opened: what it is, how often and where, its last cases and the last trace. */
    private static void showCrash(BaseFragment fragment, JSONObject crash) {
        final AlertDialog loading = progress(fragment);
        GlassgramApi.call(fragment.getCurrentAccount(), "GET", "/crashes/" + crash.optString("signature"), null, samples -> {
            loading.dismiss();
            if (!samples.ok()) {
                showError(fragment, samples);
                return;
            }
            final CrashTitle title = readCrashTitle(crash.optString("title"));
            final JSONArray list = samples.json.optJSONArray("samples");
            final StringBuilder text = new StringBuilder();
            text.append(getString(KIND_LABELS[title.kind])).append(" · ").append(title.name);
            text.append("\n").append(crash.optString("title"));
            text.append("\n\n").append(crashCounts(crash));
            if (list != null && list.length() > 0) {
                text.append("\n\n").append(getString(R.string.GlassgramApiCrashCases));
                for (int i = 0; i < list.length(); i++) {
                    final JSONObject sample = list.optJSONObject(i);
                    if (sample == null) continue;
                    text.append("\n• ").append(date(sample.optLong("created_at")))
                            .append(" · ").append(sample.optString("version"))
                            .append(" · ").append(sample.optString("model"))
                            .append(" · Android ").append(androidVersion(sample.optInt("sdk")));
                }
                final JSONObject last = list.optJSONObject(0);
                final String trace = last != null ? last.optString("trace") : "";
                if (!TextUtils.isEmpty(trace)) {
                    text.append("\n\n").append(getString(R.string.GlassgramApiCrashTrace)).append("\n").append(trace);
                }
            }
            showText(fragment, title.name, text.toString());
        });
    }

    // --- Rules for devices ------------------------------------------------------------------------

    /** What an option a rule may turn off is called in the settings. */
    static String featureLabel(String feature) {
        switch (feature) {
            case "roundFps60": return formatString(R.string.GlassgramApiRuleRound, getString(R.string.GlassgramRound60Fps));
            case "roundStabilization": return formatString(R.string.GlassgramApiRuleRound, getString(R.string.GlassgramRoundStabilization));
            case "roundHorizon": return formatString(R.string.GlassgramApiRuleRound, getString(R.string.GlassgramRoundHorizon));
            case "roundWideCamera": return formatString(R.string.GlassgramApiRuleRound, getString(R.string.GlassgramRoundWide));
            case "roundKeepZoom": return formatString(R.string.GlassgramApiRuleRound, getString(R.string.GlassgramRoundKeepZoom));
            case "roundHighQuality": return formatString(R.string.GlassgramApiRuleRound, getString(R.string.GlassgramRoundHighQuality));
            case "glassHeader": return getString(R.string.GlassgramGlassHeader);
            case "glassPanels": return getString(R.string.GlassgramGlassPanels);
            case "splitInput": return getString(R.string.GlassgramSplitInput);
            case "iosTransitions": return getString(R.string.GlassgramIosTransitions);
            case "uploadBoost": return getString(R.string.GlassgramUploadBoost);
            case "downloadBoost": return getString(R.string.GlassgramDownloadBoost);
            case "pluginsEngine": return getString(R.string.GlassgramPluginsEnable);
            default: return feature;
        }
    }

    /** The keys a rule matches by, in the editor's order, with their hints. */
    private static final String[] MATCH_KEYS = {"model", "manufacturer", "brand", "device", "soc", "sdk_min", "sdk_max", "version_min", "version_max"};
    private static final int[] MATCH_HINTS = {
            R.string.GlassgramApiRuleModel, R.string.GlassgramApiRuleManufacturer, R.string.GlassgramApiRuleBrand,
            R.string.GlassgramApiRuleDevice, R.string.GlassgramApiRuleSoc, R.string.GlassgramApiRuleSdkMin,
            R.string.GlassgramApiRuleSdkMax, R.string.GlassgramApiRuleVersionMin, R.string.GlassgramApiRuleVersionMax};

    static String matchText(JSONObject match) {
        if (match == null || match.length() == 0) {
            return getString(R.string.GlassgramApiRuleAllPhones);
        }
        final StringBuilder sb = new StringBuilder();
        for (String key : MATCH_KEYS) {
            if (!match.has(key)) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append(", ");
            }
            switch (key) {
                case "sdk_min": sb.append("SDK ≥ ").append(match.opt(key)); break;
                case "sdk_max": sb.append("SDK ≤ ").append(match.opt(key)); break;
                case "version_min": sb.append("glassGram ≥ ").append(match.opt(key)); break;
                case "version_max": sb.append("glassGram ≤ ").append(match.opt(key)); break;
                default: sb.append(key).append(' ').append(match.opt(key));
            }
        }
        if (match.has("edition")) {
            sb.append(sb.length() > 0 ? ", " : "").append(match.opt("edition"));
        }
        return sb.toString();
    }

    private static String offText(JSONArray off) {
        final StringBuilder sb = new StringBuilder();
        for (int i = 0; off != null && i < off.length(); i++) {
            if (i > 0) {
                sb.append(", ");
            }
            sb.append(featureLabel(off.optString(i)));
        }
        return sb.toString();
    }

    /** The team's rules for devices: each with how many installs it matches, and a new one. */
    public static void showRules(BaseFragment fragment) {
        if (fragment.getParentActivity() == null) {
            return;
        }
        final AlertDialog progress = progress(fragment);
        GlassgramApi.call(fragment.getCurrentAccount(), "GET", "/config/rules", null, response -> {
            progress.dismiss();
            if (!response.ok()) {
                showError(fragment, response);
                return;
            }
            final JSONArray rules = response.json.optJSONArray("rules");
            final int count = rules != null ? rules.length() : 0;
            final CharSequence[] items = new CharSequence[count + 1];
            for (int i = 0; i < count; i++) {
                final JSONObject rule = rules.optJSONObject(i);
                items[i] = (rule.optBoolean("enabled", true) ? "" : "⏸ ") + "#" + rule.optLong("id") + " · " + matchText(rule.optJSONObject("match"))
                        + "\n" + offText(rule.optJSONArray("off")) + " · " + formatString(R.string.GlassgramApiInstallsCount, rule.optInt("installs"));
            }
            items[count] = "＋ " + getString(R.string.GlassgramApiRuleNew);
            if (fragment.getParentActivity() == null) {
                return;
            }
            new AlertDialog.Builder(fragment.getParentActivity())
                    .setTitle(getString(R.string.GlassgramApiRules))
                    .setItems(items, (d, which) -> {
                        if (which == count) {
                            editRule(fragment, null, null);
                        } else {
                            ruleActions(fragment, rules.optJSONObject(which));
                        }
                    })
                    .setNegativeButton(getString(R.string.Close), null)
                    .showGlasmio();
        });
    }

    private static void ruleActions(BaseFragment fragment, JSONObject rule) {
        if (fragment.getParentActivity() == null || rule == null) {
            return;
        }
        final boolean enabled = rule.optBoolean("enabled", true);
        final long id = rule.optLong("id");
        final String note = rule.optString("note");
        new AlertDialog.Builder(fragment.getParentActivity())
                .setTitle("#" + id + " · " + matchText(rule.optJSONObject("match")))
                .setMessage(offText(rule.optJSONArray("off")) + (TextUtils.isEmpty(note) ? "" : "\n\n" + note))
                .setItems(new CharSequence[]{
                        getString(R.string.GlassgramApiRuleEdit),
                        getString(enabled ? R.string.GlassgramApiRulePause : R.string.GlassgramApiRuleResume),
                        getString(R.string.GlassgramApiRuleDelete)}, (d, which) -> {
                    final int account = fragment.getCurrentAccount();
                    final GlassgramApi.Callback done = response -> {
                        if (response.ok()) {
                            showDone(fragment, getString(R.string.GlassgramApiSaved));
                            // this phone follows the change at once
                            org.telegram.messenger.GlassgramRemoteConfig.refresh(0, null);
                            showRules(fragment);
                        } else {
                            showError(fragment, response);
                        }
                    };
                    if (which == 0) {
                        editRule(fragment, rule, null);
                    } else if (which == 1) {
                        GlassgramApi.call(account, "PUT", "/config/rules/" + id, GlassgramApi.json("match", rule.optJSONObject("match"),
                                "off", rule.optJSONArray("off"), "note", note, "enabled", !enabled), done);
                    } else {
                        GlassgramApi.call(account, "DELETE", "/config/rules/" + id, null, done);
                    }
                })
                .setNegativeButton(getString(R.string.Cancel), null)
                .showGlasmio();
    }

    /** Adds a rule, or changes one; for a model, from its phones, the model is filled in. */
    public static void editRule(BaseFragment fragment, JSONObject rule, String model) {
        final Activity context = fragment.getParentActivity();
        if (context == null) {
            return;
        }
        final JSONObject match = rule != null ? rule.optJSONObject("match") : null;
        final JSONArray off = rule != null ? rule.optJSONArray("off") : null;
        final android.widget.LinearLayout layout = new android.widget.LinearLayout(context);
        layout.setOrientation(android.widget.LinearLayout.VERTICAL);
        final EditTextBoldCursor[] fields = new EditTextBoldCursor[MATCH_KEYS.length];
        for (int i = 0; i < MATCH_KEYS.length; i++) {
            final boolean number = MATCH_KEYS[i].startsWith("sdk_");
            fields[i] = field(context, getString(MATCH_HINTS[i]), number, false);
            if (MATCH_KEYS[i].startsWith("version_")) {
                fields[i].setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
                fields[i].setKeyListener(android.text.method.DigitsKeyListener.getInstance("0123456789."));
            }
            if (match != null && match.has(MATCH_KEYS[i])) {
                fields[i].setText(String.valueOf(match.opt(MATCH_KEYS[i])));
            } else if ("model".equals(MATCH_KEYS[i]) && model != null) {
                fields[i].setText(model);
            }
            layout.addView(fields[i], LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 24, 4, 24, 0));
        }
        final TextView offHeader = new TextView(context);
        offHeader.setText(getString(R.string.GlassgramApiRuleOff));
        offHeader.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
        offHeader.setTypeface(AndroidUtilities.bold());
        offHeader.setTextColor(Theme.getColor(Theme.key_dialogTextBlack));
        layout.addView(offHeader, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 24, 16, 24, 4));
        final String[] features = org.telegram.messenger.GlassgramRemoteConfig.FEATURES;
        final org.telegram.ui.Cells.CheckBoxCell[] checks = new org.telegram.ui.Cells.CheckBoxCell[features.length];
        for (int i = 0; i < features.length; i++) {
            boolean checked = false;
            for (int j = 0; off != null && j < off.length(); j++) {
                checked |= features[i].equals(off.optString(j));
            }
            final org.telegram.ui.Cells.CheckBoxCell check = new org.telegram.ui.Cells.CheckBoxCell(context, 1);
            check.setBackground(Theme.getSelectorDrawable(false));
            check.setText(featureLabel(features[i]), "", checked, false);
            check.setOnClickListener(v -> check.setChecked(!check.isChecked(), true));
            checks[i] = check;
            layout.addView(check, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48));
        }
        final EditTextBoldCursor note = field(context, getString(R.string.GlassgramApiRuleNote), false, true);
        if (rule != null) {
            note.setText(rule.optString("note"));
        }
        layout.addView(note, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 24, 8, 24, 8));
        final TextView info = new TextView(context);
        info.setText(getString(R.string.GlassgramApiRuleInfo));
        info.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        info.setTextColor(Theme.getColor(Theme.key_dialogTextGray3));
        layout.addView(info, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 24, 0, 24, 8));
        final ScrollView scroll = new ScrollView(context);
        scroll.addView(layout);

        final AlertDialog dialog = new AlertDialog.Builder(context)
                .setTitle(getString(rule != null ? R.string.GlassgramApiRuleEdit : R.string.GlassgramApiRuleNew))
                .setView(scroll)
                .setPositiveButton(getString(R.string.Save), null)
                .setNeutralButton(getString(R.string.GlassgramApiRuleCheck), null)
                .setNegativeButton(getString(R.string.Cancel), null)
                .create();
        final int account = fragment.getCurrentAccount();
        final Utilities.Callback<JSONObject> collect = target -> {
            for (int i = 0; i < MATCH_KEYS.length; i++) {
                final String value = fields[i].getText().toString().trim();
                if (value.isEmpty()) {
                    continue;
                }
                try {
                    if (MATCH_KEYS[i].startsWith("sdk_")) {
                        target.put(MATCH_KEYS[i], Utilities.parseInt(value));
                    } else {
                        target.put(MATCH_KEYS[i], value);
                    }
                } catch (Exception ignore) {
                }
            }
        };
        dialog.show();
        final View check = dialog.getButton(DialogInterface.BUTTON_NEUTRAL);
        if (check != null) {
            check.setOnClickListener(v -> {
                final JSONObject newMatch = new JSONObject();
                collect.run(newMatch);
                GlassgramApi.call(account, "POST", "/config/preview", GlassgramApi.json("match", newMatch), response -> {
                    if (!response.ok()) {
                        Toast.makeText(context, response.message(), Toast.LENGTH_LONG).show();
                        return;
                    }
                    final JSONArray models = response.json.optJSONArray("models");
                    final StringBuilder text = new StringBuilder(formatString(R.string.GlassgramApiRulePreview, response.json.optInt("installs")));
                    for (int i = 0; models != null && i < Math.min(5, models.length()); i++) {
                        final JSONArray row = models.optJSONArray(i);
                        text.append(i == 0 ? ": " : ", ").append(row.optString(0)).append(" (").append(row.optInt(1)).append(')');
                    }
                    Toast.makeText(context, text, Toast.LENGTH_LONG).show();
                });
            });
        }
        final View save = dialog.getButton(DialogInterface.BUTTON_POSITIVE);
        if (save != null) {
            save.setOnClickListener(v -> {
                final JSONObject newMatch = new JSONObject();
                collect.run(newMatch);
                final JSONArray newOff = new JSONArray();
                for (int i = 0; i < features.length; i++) {
                    if (checks[i].isChecked()) {
                        newOff.put(features[i]);
                    }
                }
                if (newOff.length() == 0) {
                    AndroidUtilities.shakeViewSpring(offHeader);
                    Toast.makeText(context, getString(R.string.GlassgramApiRuleNothingOff), Toast.LENGTH_SHORT).show();
                    return;
                }
                final JSONObject body = GlassgramApi.json("match", newMatch, "off", newOff, "note", note.getText().toString().trim(),
                        "enabled", rule == null || rule.optBoolean("enabled", true));
                final Runnable send = () -> GlassgramApi.call(account, rule == null ? "POST" : "PUT",
                        rule == null ? "/config/rules" : "/config/rules/" + rule.optLong("id"), body, response -> {
                            if (response.ok()) {
                                dialog.dismiss();
                                showDone(fragment, getString(R.string.GlassgramApiSaved));
                                // this phone follows the change at once
                                org.telegram.messenger.GlassgramRemoteConfig.refresh(0, null);
                            } else {
                                Toast.makeText(context, response.message(), Toast.LENGTH_LONG).show();
                            }
                        });
                if (newMatch.length() == 0) {
                    // every phone: worth a second look
                    new AlertDialog.Builder(context)
                            .setTitle(getString(R.string.GlassgramApiRuleAllPhones))
                            .setMessage(getString(R.string.GlassgramApiRuleAllPhonesConfirm))
                            .setPositiveButton(getString(R.string.Save), (d2, w2) -> send.run())
                            .setNegativeButton(getString(R.string.Cancel), null)
                            .showGlasmio();
                } else {
                    send.run();
                }
            });
        }
    }

    // --- Bans -------------------------------------------------------------------------------------

    /** Bans a Telegram account from glassGram, asking why; or lifts its ban. */
    public static void toggleBan(BaseFragment fragment, long userId, CharSequence name) {
        final Activity context = fragment.getParentActivity();
        if (context == null || userId <= 0) {
            return;
        }
        final int account = fragment.getCurrentAccount();
        final GlassgramApi.Callback done = response -> {
            if (response.ok()) {
                showDone(fragment, getString(R.string.GlassgramApiSaved));
                GlassgramApi.loadBans(0, null);
            } else {
                showError(fragment, response);
            }
        };
        if (GlassgramApi.banReason(userId) != null) {
            new AlertDialog.Builder(context)
                    .setTitle(name)
                    .setMessage(getString(R.string.GlassgramApiUnbanConfirm))
                    .setPositiveButton(getString(R.string.GlassgramApiUnban), (d, w) -> GlassgramApi.call(account, "DELETE", "/bans/" + userId, null, done))
                    .setNegativeButton(getString(R.string.Cancel), null)
                    .showGlasmio();
            return;
        }
        final EditTextBoldCursor field = field(context, getString(R.string.GlassgramApiBanReasonHint), false, true);
        new AlertDialog.Builder(context)
                .setTitle(formatString(R.string.GlassgramApiBanTitle, name))
                .setMessage(getString(R.string.GlassgramApiBanInfo))
                .setView(wrap(context, field))
                .setPositiveButton(getString(R.string.GlassgramApiBan), (d, w) -> GlassgramApi.call(account, "PUT", "/bans/" + userId,
                        GlassgramApi.json("reason", field.getText().toString().trim()), done))
                .setNegativeButton(getString(R.string.Cancel), null)
                .show();
    }

    /** The banned accounts: tap one to lift its ban, or ban another by id or @username. */
    public static void showBans(BaseFragment fragment) {
        if (fragment.getParentActivity() == null) {
            return;
        }
        final AlertDialog progress = progress(fragment);
        GlassgramApi.call(fragment.getCurrentAccount(), "GET", "/bans", null, response -> {
            progress.dismiss();
            if (!response.ok()) {
                showError(fragment, response);
                return;
            }
            final JSONArray bans = response.json.optJSONArray("bans");
            final int count = bans != null ? bans.length() : 0;
            final CharSequence[] items = new CharSequence[count + 1];
            for (int i = 0; i < count; i++) {
                final JSONObject ban = bans.optJSONObject(i);
                final String reason = ban.optString("reason");
                items[i] = ban.optLong("user_id") + " · " + date(ban.optLong("created_at")) + (TextUtils.isEmpty(reason) ? "" : "\n" + reason);
            }
            items[count] = "＋ " + getString(R.string.GlassgramApiBanByHolder);
            if (fragment.getParentActivity() == null) {
                return;
            }
            org.telegram.liquidglass.GlasmioStatisticsDialog.show(fragment.getParentActivity(),
                    getString(R.string.GlassgramApiBans), items, getString(R.string.Close),
                    Theme.isCurrentThemeDark(), Theme.getColor(Theme.key_dialogButton), which -> {
                        if (which == count) {
                            askBanTarget(fragment);
                        } else {
                            final long id = bans.optJSONObject(which).optLong("user_id");
                            GlassgramApi.loadBans(0, () -> toggleBan(fragment, id, String.valueOf(id)));
                        }
                    });
        });
    }

    /** Asks who to ban: a Telegram id, or a @username found through Telegram. */
    private static void askBanTarget(BaseFragment fragment) {
        final Activity context = fragment.getParentActivity();
        if (context == null) {
            return;
        }
        final EditTextBoldCursor field = field(context, getString(R.string.GlassgramApiHolderHint), false, false);
        new AlertDialog.Builder(context)
                .setTitle(getString(R.string.GlassgramApiBanByHolder))
                .setView(wrap(context, field))
                .setPositiveButton(getString(R.string.OK), (d, w) -> {
                    final String text = field.getText().toString().trim().replace("https://t.me/", "").replace("t.me/", "");
                    if (text.matches("\\d{1,15}")) {
                        final long id = Long.parseLong(text);
                        toggleBan(fragment, id, text);
                        return;
                    }
                    final String username = text.startsWith("@") ? text.substring(1) : text;
                    if (username.isEmpty()) {
                        return;
                    }
                    MessagesController.getInstance(fragment.getCurrentAccount()).getUserNameResolver().resolve(username, id -> AndroidUtilities.runOnUIThread(() -> {
                        if (id == null || id <= 0) {
                            if (fragment.getParentActivity() != null) {
                                BulletinFactory.of(fragment).createErrorBulletin(getString(R.string.GlassgramApiNoSuchUser)).show();
                            }
                        } else {
                            toggleBan(fragment, id, "@" + username);
                        }
                    }));
                })
                .setNegativeButton(getString(R.string.Cancel), null)
                .show();
    }

    // --- Proxies ----------------------------------------------------------------------------------

    /** The team's proxies, which every app goes through without a VPN: each with its state, and a new one by its link. */
    public static void showProxies(BaseFragment fragment) {
        if (fragment.getParentActivity() == null) {
            return;
        }
        final AlertDialog progress = progress(fragment);
        GlassgramApi.call(fragment.getCurrentAccount(), "GET", "/proxies/list", null, response -> {
            progress.dismiss();
            if (!response.ok()) {
                showError(fragment, response);
                return;
            }
            final JSONArray proxies = response.json.optJSONArray("proxies");
            final int count = proxies != null ? proxies.length() : 0;
            final CharSequence[] items = new CharSequence[count + 1];
            for (int i = 0; i < count; i++) {
                final JSONObject proxy = proxies.optJSONObject(i);
                final String note = proxy.optString("note");
                items[i] = (proxy.optBoolean("enabled") ? "🟢 " : "⏸ ") + proxyAddress(proxy) + (TextUtils.isEmpty(note) ? "" : "\n" + note);
            }
            items[count] = "＋ " + getString(R.string.GlassgramApiProxyAdd);
            if (fragment.getParentActivity() == null) {
                return;
            }
            new AlertDialog.Builder(fragment.getParentActivity())
                    .setTitle(getString(R.string.GlassgramApiProxies))
                    .setItems(items, (d, which) -> {
                        if (which == count) {
                            askProxy(fragment);
                        } else {
                            showProxy(fragment, proxies.optJSONObject(which));
                        }
                    })
                    .setNegativeButton(getString(R.string.Close), null)
                    .showGlasmio();
        });
    }

    private static String proxyAddress(JSONObject proxy) {
        return proxy.optString("host") + ":" + proxy.optInt("port") + ("socks5".equals(proxy.optString("type")) ? " · SOCKS5" : "");
    }

    private static ProxySettings proxySettings(JSONObject proxy) {
        return ProxySettings.builder()
                .setType("socks5".equals(proxy.optString("type")) ? ProxySettings.Type.SOCKS5 : ProxySettings.Type.MTPROTO)
                .setAddress(proxy.optString("host"))
                .setPort(proxy.optInt("port"))
                .setSecret(proxy.optString("secret"))
                .setUser(proxy.optString("user"))
                .setPassword(proxy.optString("password"))
                .build();
    }

    /** One proxy: its ping from this phone, pausing it, its note, its link, deleting it. */
    private static void showProxy(BaseFragment fragment, JSONObject proxy) {
        final Activity context = fragment.getParentActivity();
        if (context == null) {
            return;
        }
        final long id = proxy.optLong("id");
        final boolean enabled = proxy.optBoolean("enabled");
        final ProxySettings settings = proxySettings(proxy);
        final CharSequence[] items = {
                getString(R.string.GlassgramApiProxyPing),
                getString(enabled ? R.string.GlassgramApiProxyPause : R.string.GlassgramApiProxyResume),
                getString(R.string.GlassgramApiProxyNote),
                getString(R.string.GlassgramApiProxyCopy),
                getString(R.string.Delete)};
        new AlertDialog.Builder(context)
                .setTitle(proxyAddress(proxy))
                .setItems(items, (d, which) -> {
                    if (which == 0) {
                        pingProxy(fragment, settings);
                    } else if (which == 1) {
                        saveProxy(fragment, "PUT", "/proxies/" + id, GlassgramApi.json("enabled", !enabled));
                    } else if (which == 2) {
                        askProxyNote(fragment, id, proxy.optString("note"));
                    } else if (which == 3) {
                        AndroidUtilities.addToClipboard(settings.getLink());
                        showDone(fragment, getString(R.string.LinkCopied));
                    } else {
                        new AlertDialog.Builder(context)
                                .setTitle(getString(R.string.Delete))
                                .setMessage(formatString(R.string.GlassgramApiProxyDelete, proxyAddress(proxy)))
                                .setPositiveButton(getString(R.string.Delete), (d2, w) -> saveProxy(fragment, "DELETE", "/proxies/" + id, null))
                                .setNegativeButton(getString(R.string.Cancel), null)
                                .showGlasmio();
                    }
                })
                .setNegativeButton(getString(R.string.Close), null)
                .showGlasmio();
    }

    /** How long the proxy takes to answer from this phone, the way Telegram's proxy list checks it. */
    private static void pingProxy(BaseFragment fragment, ProxySettings settings) {
        ConnectionsManager.getInstance(fragment.getCurrentAccount()).checkProxy(settings, time -> AndroidUtilities.runOnUIThread(() -> {
            if (fragment.getParentActivity() == null) {
                return;
            }
            if (time < 0) {
                BulletinFactory.of(fragment).createErrorBulletin(getString(R.string.GlassgramApiProxyNoAnswer)).show();
            } else {
                showDone(fragment, formatString(R.string.GlassgramApiProxyPingResult, time));
            }
        }));
    }

    /** A new proxy by its link, as Telegram shares them, with a note for the team. */
    private static void askProxy(BaseFragment fragment) {
        final Activity context = fragment.getParentActivity();
        if (context == null) {
            return;
        }
        final EditTextBoldCursor link = field(context, getString(R.string.GlassgramApiProxyLinkHint), false, false);
        final EditTextBoldCursor note = field(context, getString(R.string.GlassgramApiProxyNoteHint), false, false);
        final android.widget.LinearLayout layout = new android.widget.LinearLayout(context);
        layout.setOrientation(android.widget.LinearLayout.VERTICAL);
        layout.addView(wrap(context, link));
        layout.addView(wrap(context, note));
        new AlertDialog.Builder(context)
                .setTitle(getString(R.string.GlassgramApiProxyAdd))
                .setView(layout)
                .setPositiveButton(getString(R.string.OK), (d, w) -> saveProxy(fragment, "POST", "/proxies",
                        GlassgramApi.json("link", link.getText().toString().trim(), "note", note.getText().toString().trim())))
                .setNegativeButton(getString(R.string.Cancel), null)
                .show();
    }

    private static void askProxyNote(BaseFragment fragment, long id, String current) {
        final Activity context = fragment.getParentActivity();
        if (context == null) {
            return;
        }
        final EditTextBoldCursor note = field(context, getString(R.string.GlassgramApiProxyNoteHint), false, false);
        note.setText(current);
        new AlertDialog.Builder(context)
                .setTitle(getString(R.string.GlassgramApiProxyNote))
                .setView(wrap(context, note))
                .setPositiveButton(getString(R.string.OK), (d, w) -> saveProxy(fragment, "PUT", "/proxies/" + id,
                        GlassgramApi.json("note", note.getText().toString().trim())))
                .setNegativeButton(getString(R.string.Cancel), null)
                .show();
    }

    /** Sends a change of the list, then shows it again; this app takes the new list at once. */
    private static void saveProxy(BaseFragment fragment, String method, String path, JSONObject body) {
        if (fragment.getParentActivity() == null) {
            return;
        }
        final AlertDialog progress = progress(fragment);
        GlassgramApi.call(fragment.getCurrentAccount(), method, path, body, response -> {
            progress.dismiss();
            if (!response.ok()) {
                showError(fragment, response);
                return;
            }
            showDone(fragment, getString(R.string.GlassgramApiProxySaved));
            GlassgramProxy.refreshNow();
            showProxies(fragment);
        });
    }

    // --- The tunnel's personal keys ---------------------------------------------------------------

    /** The tunnel: its limits, the panel's internal squads (Remnawave) and which give glassGram's keys, and an account's key. */
    public static void showTunnel(BaseFragment fragment) {
        if (fragment.getParentActivity() == null) {
            return;
        }
        final AlertDialog progress = progress(fragment);
        GlassgramApi.call(fragment.getCurrentAccount(), "GET", "/tunnel", null, response -> {
            progress.dismiss();
            final Activity context = fragment.getParentActivity();
            if (!response.ok() || context == null) {
                showError(fragment, response);
                return;
            }
            if (!response.json.optBoolean("configured")) {
                new AlertDialog.Builder(context)
                        .setTitle(getString(R.string.GlassgramApiTunnel))
                        .setMessage(getString(R.string.GlassgramApiTunnelNotSet))
                        .setPositiveButton(getString(R.string.OK), null)
                        .showGlasmio();
                return;
            }
            final JSONObject settings = response.json.optJSONObject("settings");
            final JSONArray inbounds = response.json.optJSONArray("inbounds");
            final String defaultHost = response.json.optString("default_host");
            final int count = inbounds != null ? inbounds.length() : 0;
            final CharSequence[] items = new CharSequence[count + 2];
            final int gb = settings != null ? settings.optInt("gb") : 0;
            items[0] = formatString(R.string.GlassgramApiTunnelLimits, settings != null ? settings.optInt("devices") : 0,
                    gb == 0 ? getString(R.string.GlassgramApiTunnelNoLimit) : String.valueOf(gb), settings != null ? settings.optInt("days") : 0);
            for (int i = 0; i < count; i++) {
                final JSONObject inbound = inbounds.optJSONObject(i);
                final String reason = inbound.optString("unsupported");
                final StringBuilder text = new StringBuilder()
                        .append(inbound.optBoolean("enabled") ? "🟢 " : TextUtils.isEmpty(reason) ? "⚪ " : "⛔ ")
                        .append(inbound.optString("remark")).append(" · ").append(inbound.optString("protocol"))
                        .append(' ').append(inbound.optString("network")).append('/').append(inbound.optString("security"))
                        .append(" :").append(inbound.optInt("port"));
                if (inbound.optBoolean("enabled")) {
                    text.append("\n→ ").append(TextUtils.isEmpty(inbound.optString("host")) ? defaultHost : inbound.optString("host"));
                    text.append(" · ").append(formatString(R.string.GlassgramApiTunnelInboundKeys, inbound.optInt("keys")));
                } else if (!TextUtils.isEmpty(reason)) {
                    text.append("\n").append(reason);
                }
                items[i + 1] = text;
            }
            items[count + 1] = formatString(R.string.GlassgramApiTunnelKeys, response.json.optInt("keys"));
            new AlertDialog.Builder(context)
                    .setTitle(getString(R.string.GlassgramApiTunnel))
                    .setItems(items, (d, which) -> {
                        if (which == 0) {
                            askTunnelLimits(fragment, settings);
                        } else if (which == count + 1) {
                            askTunnelAccount(fragment);
                        } else {
                            showTunnelInbound(fragment, inbounds.optJSONObject(which - 1), defaultHost);
                        }
                    })
                    .setNegativeButton(getString(R.string.Close), null)
                    .showGlasmio();
            final String error = response.json.optString("error");
            if (!TextUtils.isEmpty(error)) {
                BulletinFactory.of(fragment).createErrorBulletin(error).show();
            }
        });
    }

    private static void askTunnelLimits(BaseFragment fragment, JSONObject settings) {
        final Activity context = fragment.getParentActivity();
        if (context == null || settings == null) {
            return;
        }
        final EditTextBoldCursor devices = field(context, getString(R.string.GlassgramApiTunnelDevices), true, false);
        final EditTextBoldCursor gb = field(context, getString(R.string.GlassgramApiTunnelGb), true, false);
        final EditTextBoldCursor days = field(context, getString(R.string.GlassgramApiTunnelDays), true, false);
        devices.setText(String.valueOf(settings.optInt("devices")));
        gb.setText(String.valueOf(settings.optInt("gb")));
        days.setText(String.valueOf(settings.optInt("days")));
        final android.widget.LinearLayout layout = new android.widget.LinearLayout(context);
        layout.setOrientation(android.widget.LinearLayout.VERTICAL);
        for (EditTextBoldCursor field : new EditTextBoldCursor[]{devices, gb, days}) {
            final TextView label = new TextView(context);
            label.setText(field.getHint());
            label.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
            label.setTextColor(Theme.getColor(Theme.key_dialogTextGray2));
            label.setPadding(dp(24), dp(8), dp(24), 0);
            layout.addView(label);
            layout.addView(wrap(context, field));
        }
        new AlertDialog.Builder(context)
                .setTitle(getString(R.string.GlassgramApiTunnel))
                .setView(layout)
                .setPositiveButton(getString(R.string.OK), (d, w) -> saveTunnel(fragment, "PUT", "/tunnel/settings",
                        GlassgramApi.json("devices", Utilities.parseInt(devices.getText()), "gb", Utilities.parseInt(gb.getText()),
                                "days", Utilities.parseInt(days.getText()))))
                .setNegativeButton(getString(R.string.Cancel), null)
                .show();
    }

    /** An inbound: whether it gives keys, the address the apps reach it at, its note. */
    private static void showTunnelInbound(BaseFragment fragment, JSONObject inbound, String defaultHost) {
        final Activity context = fragment.getParentActivity();
        if (context == null || inbound == null) {
            return;
        }
        final int id = inbound.optInt("id");
        final boolean enabled = inbound.optBoolean("enabled");
        final String host = inbound.optString("host");
        final CharSequence[] items = {
                getString(enabled ? R.string.GlassgramApiTunnelStop : R.string.GlassgramApiTunnelGive),
                getString(R.string.GlassgramApiTunnelHost) + ": " + (TextUtils.isEmpty(host) ? defaultHost : host),
                getString(R.string.GlassgramApiProxyNote) + (TextUtils.isEmpty(inbound.optString("note")) ? "" : ": " + inbound.optString("note"))};
        new AlertDialog.Builder(context)
                .setTitle(inbound.optString("remark") + " :" + inbound.optInt("port"))
                .setItems(items, (d, which) -> {
                    if (which == 0) {
                        saveTunnel(fragment, "PUT", "/tunnel/sources/" + id, GlassgramApi.json("enabled", !enabled));
                        return;
                    }
                    final boolean isHost = which == 1;
                    final EditTextBoldCursor field = field(context, isHost ? formatString(R.string.GlassgramApiTunnelHostHint, defaultHost)
                            : getString(R.string.GlassgramApiProxyNoteHint), false, false);
                    field.setText(isHost ? host : inbound.optString("note"));
                    new AlertDialog.Builder(context)
                            .setTitle(getString(isHost ? R.string.GlassgramApiTunnelHost : R.string.GlassgramApiProxyNote))
                            .setView(wrap(context, field))
                            .setPositiveButton(getString(R.string.OK), (d2, w) -> saveTunnel(fragment, "PUT", "/tunnel/sources/" + id,
                                    GlassgramApi.json(isHost ? "host" : "note", field.getText().toString().trim())))
                            .setNegativeButton(getString(R.string.Cancel), null)
                            .show();
                })
                .setNegativeButton(getString(R.string.Close), null)
                .showGlasmio();
    }

    /** Asks whose key to look at: a Telegram id, or a @username found through Telegram. */
    private static void askTunnelAccount(BaseFragment fragment) {
        final Activity context = fragment.getParentActivity();
        if (context == null) {
            return;
        }
        final EditTextBoldCursor field = field(context, getString(R.string.GlassgramApiHolderHint), false, false);
        new AlertDialog.Builder(context)
                .setTitle(getString(R.string.GlassgramApiTunnel))
                .setView(wrap(context, field))
                .setPositiveButton(getString(R.string.OK), (d, w) -> {
                    final String text = field.getText().toString().trim().replace("https://t.me/", "").replace("t.me/", "");
                    if (text.matches("\\d{1,15}")) {
                        showTunnelKey(fragment, Long.parseLong(text));
                        return;
                    }
                    final String username = text.startsWith("@") ? text.substring(1) : text;
                    if (username.isEmpty()) {
                        return;
                    }
                    MessagesController.getInstance(fragment.getCurrentAccount()).getUserNameResolver().resolve(username, id -> AndroidUtilities.runOnUIThread(() -> {
                        if (id == null || id <= 0) {
                            if (fragment.getParentActivity() != null) {
                                BulletinFactory.of(fragment).createErrorBulletin(getString(R.string.GlassgramApiNoSuchUser)).show();
                            }
                        } else {
                            showTunnelKey(fragment, id);
                        }
                    }));
                })
                .setNegativeButton(getString(R.string.Cancel), null)
                .show();
    }

    /** An account's key, without the key: when made and renewed, until when, its traffic; and revoking it. */
    private static void showTunnelKey(BaseFragment fragment, long userId) {
        final AlertDialog progress = progress(fragment);
        GlassgramApi.call(fragment.getCurrentAccount(), "GET", "/tunnel/keys?user_id=" + userId, null, response -> {
            progress.dismiss();
            final Activity context = fragment.getParentActivity();
            if (!response.ok() || context == null) {
                showError(fragment, response);
                return;
            }
            final JSONArray keys = response.json.optJSONArray("keys");
            final JSONObject key = keys != null ? keys.optJSONObject(0) : null;
            if (key == null) {
                BulletinFactory.of(fragment).createErrorBulletin(getString(R.string.GlassgramApiTunnelNoKey)).show();
                return;
            }
            final StringBuilder text = new StringBuilder(formatString(R.string.GlassgramApiTunnelKeyInfo,
                    date(key.optLong("created_at")), date(key.optLong("renewed_at")),
                    key.optLong("expires_at") > 0 ? date(key.optLong("expires_at")) : "—", key.optInt("generation")));
            final JSONArray traffic = key.optJSONArray("traffic");
            for (int i = 0; traffic != null && i < traffic.length(); i++) {
                final JSONObject item = traffic.optJSONObject(i);
                text.append("\n").append(formatString(R.string.GlassgramApiTunnelTraffic, item.optInt("inbound_id"),
                        AndroidUtilities.formatFileSize(item.optLong("up")), AndroidUtilities.formatFileSize(item.optLong("down"))));
            }
            new AlertDialog.Builder(context)
                    .setTitle(String.valueOf(userId))
                    .setMessage(text)
                    .setPositiveButton(getString(R.string.GlassgramApiTunnelRevoke), (d, w) -> {
                        final AlertDialog revoking = progress(fragment);
                        GlassgramApi.call(fragment.getCurrentAccount(), "DELETE", "/tunnel/keys/" + userId, null, revoked -> {
                            revoking.dismiss();
                            if (revoked.ok()) {
                                showDone(fragment, getString(R.string.GlassgramApiTunnelRevoked));
                            } else {
                                showError(fragment, revoked);
                            }
                        });
                    })
                    .setNegativeButton(getString(R.string.Close), null)
                    .showGlasmio();
        });
    }

    /** Sends a change of the tunnel, then shows it again. */
    private static void saveTunnel(BaseFragment fragment, String method, String path, JSONObject body) {
        if (fragment.getParentActivity() == null) {
            return;
        }
        final AlertDialog progress = progress(fragment);
        GlassgramApi.call(fragment.getCurrentAccount(), method, path, body, response -> {
            progress.dismiss();
            if (!response.ok()) {
                showError(fragment, response);
                return;
            }
            showDone(fragment, getString(R.string.GlassgramApiTunnelSaved));
            // this phone's own key follows the change at once, not at its next renewal
            org.telegram.messenger.GlassgramProxy.tunnelChanged();
            showTunnel(fragment);
        });
    }

    // --- Admins -----------------------------------------------------------------------------------

    public static void showAdmins(BaseFragment fragment) {
        if (fragment.getParentActivity() == null) {
            return;
        }
        final int account = fragment.getCurrentAccount();
        final AlertDialog progress = progress(fragment);
        GlassgramApi.call(account, "GET", "/admins", null, response -> {
            progress.dismiss();
            if (!response.ok()) {
                showError(fragment, response);
                return;
            }
            final JSONArray owners = response.json.optJSONArray("owners");
            final JSONArray admins = response.json.optJSONArray("admins");
            final JSONArray levels = response.json.optJSONArray("levels");
            // the rights this admin may give and take: their own
            final JSONArray rights = response.json.optJSONArray("rights");
            final ArrayList<CharSequence> items = new ArrayList<>();
            final ArrayList<JSONObject> rows = new ArrayList<>();
            for (int i = 0; owners != null && i < owners.length(); i++) {
                items.add("👑 " + owners.optLong(i));
                rows.add(null);
            }
            for (int i = 0; admins != null && i < admins.length(); i++) {
                final JSONObject admin = admins.optJSONObject(i);
                final String adminName = admin.optString("name");
                String item = admin.optLong("id") + (TextUtils.isEmpty(adminName) ? "" : " " + adminName) + " — " + admin.optString("level_name");
                if (admin.optBoolean("custom_rights")) {
                    item += "\n🔐 " + rightsText(admin.optJSONArray("rights"));
                }
                items.add(item);
                rows.add(admin);
            }
            items.add(getString(R.string.GlassgramApiAppoint));
            rows.add(new JSONObject());
            new AlertDialog.Builder(fragment.getParentActivity())
                    .setTitle(getString(R.string.GlassgramApiAdmins))
                    .setItems(items.toArray(new CharSequence[0]), (d, which) -> {
                        final JSONObject row = rows.get(which);
                        if (row == null) {
                            return;
                        }
                        if (row.length() == 0) {
                            askAdminId(fragment, levels, rights);
                        } else if (row.optBoolean("can_change")) {
                            showAdmin(fragment, row.optLong("id"), levels, rights, row);
                        }
                    })
                    .setNegativeButton(getString(R.string.Close), null)
                    .showGlasmio();
        });
    }

    private static void askAdminId(BaseFragment fragment, JSONArray levels, JSONArray rights) {
        final Activity context = fragment.getParentActivity();
        if (context == null) {
            return;
        }
        final EditTextBoldCursor field = field(context, getString(R.string.GlassgramApiUserIdHint), true, false);
        new AlertDialog.Builder(context)
                .setTitle(getString(R.string.GlassgramApiAppoint))
                .setView(wrap(context, field))
                .setPositiveButton(getString(R.string.OK), (d, w) -> {
                    final long id = Utilities.parseLong(field.getText().toString());
                    if (id > 0) {
                        showAdmin(fragment, id, levels, rights, null);
                    }
                })
                .setNegativeButton(getString(R.string.Cancel), null)
                .show();
    }

    /** An admin's level, rights and removal; a new one (admin null) is appointed with a level, or as a moderator with chosen rights. */
    private static void showAdmin(BaseFragment fragment, long userId, JSONArray levels, JSONArray rights, JSONObject admin) {
        final Activity context = fragment.getParentActivity();
        if (context == null || levels == null) {
            return;
        }
        final boolean existing = admin != null;
        final int currentLevel = existing ? admin.optInt("level") : 0;
        final ArrayList<CharSequence> items = new ArrayList<>();
        for (int i = 0; i < levels.length(); i++) {
            final JSONObject level = levels.optJSONObject(i);
            items.add((level.optInt("level") == currentLevel ? "✓ " : "") + level.optString("name"));
        }
        final int rightsItem = rights != null && rights.length() > 0 && (existing || levels.length() > 0) ? items.size() : -1;
        if (rightsItem >= 0) {
            items.add("🔐 " + getString(existing ? R.string.GlassgramApiRights : R.string.GlassgramApiModeratorWithRights));
        }
        final int removeItem = existing ? items.size() : -1;
        if (existing) {
            items.add(getString(R.string.GlassgramApiRemoveAdmin));
        }
        final int account = fragment.getCurrentAccount();
        new AlertDialog.Builder(context)
                .setTitle(adminTitle(userId, admin))
                .setItems(items.toArray(new CharSequence[0]), (d, which) -> {
                    if (which == rightsItem) {
                        showRights(fragment, userId, levels, rights, admin);
                        return;
                    }
                    final GlassgramApi.Callback done = adminSaved(fragment, progress(fragment));
                    if (which < levels.length()) {
                        GlassgramApi.call(account, "PUT", "/admins/" + userId,
                                GlassgramApi.json("level", levels.optJSONObject(which).optInt("level")), done);
                    } else if (which == removeItem) {
                        GlassgramApi.call(account, "DELETE", "/admins/" + userId, null, done);
                    }
                })
                .setNegativeButton(getString(R.string.Cancel), null)
                .show();
    }

    /** Ticks for the rights this admin may give: their own. An admin not set one by one follows their level. */
    private static void showRights(BaseFragment fragment, long userId, JSONArray levels, JSONArray rights, JSONObject admin) {
        final Activity context = fragment.getParentActivity();
        if (context == null || rights == null) {
            return;
        }
        final boolean existing = admin != null;
        final JSONArray current = existing ? admin.optJSONArray("rights") : null;
        final java.util.HashSet<String> theirs = new java.util.HashSet<>();
        for (int i = 0; current != null && i < current.length(); i++) {
            theirs.add(current.optString(i));
        }
        final android.widget.LinearLayout layout = new android.widget.LinearLayout(context);
        layout.setOrientation(android.widget.LinearLayout.VERTICAL);
        final TextView info = new TextView(context);
        String infoText = getString(R.string.GlassgramApiRightsInfo);
        if (existing) {
            infoText = getString(admin.optBoolean("custom_rights") ? R.string.GlassgramApiRightsOwn : R.string.GlassgramApiRightsByLevel) + "\n\n" + infoText;
        }
        info.setText(infoText);
        info.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        info.setTextColor(Theme.getColor(Theme.key_dialogTextGray3));
        layout.addView(info, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 24, 4, 24, 8));
        final String[] ids = new String[rights.length()];
        final org.telegram.ui.Cells.CheckBoxCell[] checks = new org.telegram.ui.Cells.CheckBoxCell[rights.length()];
        for (int i = 0; i < rights.length(); i++) {
            final JSONObject right = rights.optJSONObject(i);
            ids[i] = right.optString("id");
            final org.telegram.ui.Cells.CheckBoxCell check = new org.telegram.ui.Cells.CheckBoxCell(context, 1);
            check.setBackground(Theme.getSelectorDrawable(false));
            check.setText(rightLabel(ids[i], right.optString("name")), "", theirs.contains(ids[i]), false);
            check.setOnClickListener(v -> check.setChecked(!check.isChecked(), true));
            checks[i] = check;
            layout.addView(check, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48));
        }
        final ScrollView scroll = new ScrollView(context);
        scroll.addView(layout);
        final int account = fragment.getCurrentAccount();
        final AlertDialog.Builder builder = new AlertDialog.Builder(context)
                .setTitle(existing ? formatString(R.string.GlassgramApiRightsTitle, adminTitle(userId, admin)) : getString(R.string.GlassgramApiModeratorWithRights))
                .setView(scroll)
                .setPositiveButton(getString(R.string.Save), (d, w) -> {
                    final JSONArray chosen = new JSONArray();
                    for (int i = 0; i < checks.length; i++) {
                        if (checks[i].isChecked()) {
                            chosen.put(ids[i]);
                        }
                    }
                    // a new one is appointed at the lowest level, with just these rights
                    final JSONObject body = existing ? GlassgramApi.json("rights", chosen)
                            : GlassgramApi.json("level", levels.optJSONObject(0).optInt("level"), "rights", chosen);
                    GlassgramApi.call(account, "PUT", "/admins/" + userId, body, adminSaved(fragment, progress(fragment)));
                })
                .setNegativeButton(getString(R.string.Cancel), null);
        if (existing && admin.optBoolean("custom_rights")) {
            builder.setNeutralButton(getString(R.string.GlassgramApiRightsLevel), (d, w) ->
                    GlassgramApi.call(account, "PUT", "/admins/" + userId, GlassgramApi.json("rights", JSONObject.NULL),
                            adminSaved(fragment, progress(fragment))));
        }
        builder.show();
    }

    private static String adminTitle(long userId, JSONObject admin) {
        final String name = admin != null ? admin.optString("name") : "";
        return TextUtils.isEmpty(name) ? String.valueOf(userId) : name + " (" + userId + ")";
    }

    /** After a change of an admin: done, or why not; rights one lacks are named. */
    private static GlassgramApi.Callback adminSaved(BaseFragment fragment, AlertDialog progress) {
        return response -> {
            progress.dismiss();
            if (response.ok()) {
                showDone(fragment, getString(R.string.GlassgramApiSaved));
                return;
            }
            final JSONArray lacking = response.json.optJSONArray("rights");
            if (response.status == 403 && lacking != null && lacking.length() > 0 && fragment.getParentActivity() != null) {
                BulletinFactory.of(fragment).createErrorBulletin(formatString(R.string.GlassgramApiRightsLacking, rightsText(lacking))).show();
            } else {
                showError(fragment, response);
            }
        };
    }

    private static String rightsText(JSONArray rights) {
        final StringBuilder text = new StringBuilder();
        for (int i = 0; rights != null && i < rights.length(); i++) {
            if (text.length() > 0) {
                text.append(", ");
            }
            text.append(rightLabel(rights.optString(i), rights.optString(i)));
        }
        return text.length() > 0 ? text.toString() : getString(R.string.GlassgramApiRightsNone);
    }

    /** A right's name in the app's language; the server's name for one this version doesn't know. */
    private static String rightLabel(String right, String fallback) {
        switch (right) {
            case GlassgramApi.RIGHT_BADGES: return getString(R.string.GlassgramApiRightBadges);
            case GlassgramApi.RIGHT_BANS: return getString(R.string.GlassgramApiRightBans);
            case GlassgramApi.RIGHT_SUPPORT: return getString(R.string.GlassgramApiRightSupport);
            case GlassgramApi.RIGHT_STATS: return getString(R.string.GlassgramApiRightStats);
            case GlassgramApi.RIGHT_USERS: return getString(R.string.GlassgramApiRightUsers);
            case GlassgramApi.RIGHT_CONFIG: return getString(R.string.GlassgramApiRightConfig);
            case GlassgramApi.RIGHT_PLUGINS: return getString(R.string.GlassgramApiRightPlugins);
            case GlassgramApi.RIGHT_PROXIES: return getString(R.string.GlassgramApiRightProxies);
            case GlassgramApi.RIGHT_TUNNEL: return getString(R.string.GlassgramApiRightTunnel);
            case GlassgramApi.RIGHT_ADMINS: return getString(R.string.GlassgramApiRightAdmins);
            default: return fallback;
        }
    }
}
