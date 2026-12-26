/*
 * This is the source code of Telegram for Android v. 5.x.x.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright Nikolai Kudashov, 2013-2018.
 */

package org.telegram.ui.Cells;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;
import android.text.Spanned;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import org.telegram.messenger.Emoji;
import org.telegram.messenger.LocaleController;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.LinkSpanDrawable;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalRecyclerView;
import org.telegram.ui.Components.spoilers.SpoilersTextView;

public class TextDetailCell extends FrameLayout implements Theme.Colorable {

    public final SpoilersTextView textView;
    public final LinkSpanDrawable.LinksTextView valueTextView;
    public LinkSpanDrawable.LinksTextView rightValueTextView;
    private final TextView showMoreTextView = null;
    private ImageView imageView;
    private boolean needDivider;
    private boolean contentDescriptionValueFirst;
    private final boolean multiline;
    private final boolean textMultiline;
    private final int horizPadding;

    private Theme.ResourcesProvider resourcesProvider;

    public TextDetailCell(Context context) {
        this(context, null);
    }

    public TextDetailCell(Context context, Theme.ResourcesProvider resourcesProvider) {
        this(context, resourcesProvider, false, false);
    }

    public TextDetailCell(Context context, Theme.ResourcesProvider resourcesProvider, boolean textMultiline, boolean valueMultiline) {
        this(context, 23, resourcesProvider, textMultiline, valueMultiline);
    }

    public TextDetailCell(Context context, int horizPadding, Theme.ResourcesProvider resourcesProvider, boolean textMultiline, boolean valueMultiline) {
        this(context, horizPadding, resourcesProvider, textMultiline, valueMultiline, true);
    }

    protected TextDetailCell(Context context, int horizPadding, Theme.ResourcesProvider resourcesProvider, boolean textMultiline,
                             boolean valueMultiline, boolean createRightValue) {
        super(context);
        this.resourcesProvider = resourcesProvider;
        this.multiline = textMultiline || valueMultiline;
        this.textMultiline = textMultiline;
        this.horizPadding = horizPadding;

        textView = new SpoilersTextView(context, resourcesProvider);
        textView.setOnLinkLongPressListener(span -> {
            if (span != null) {
                try {
                    performHapticFeedback(HapticFeedbackConstants.LONG_PRESS, HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING);
                } catch (Exception ignore) {};
                span.onClick(textView);
            }
        });
        textView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
        textView.setGravity(LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT);
        if (!textMultiline) {
            textView.setLines(1);
            textView.setMaxLines(1);
            textView.setSingleLine(true);
        }
        textView.setEllipsize(TextUtils.TruncateAt.END);
        textView.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        textView.setPadding(dp(6), dp(2), dp(6), dp(5));
        addView(textView, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT, horizPadding - 6, 8 - 2, horizPadding - 6, textMultiline ? 27 : 0));

        valueTextView = createValueView(valueMultiline, LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT);
        addView(valueTextView, valueLayoutParams());
        if (multiline) setMinimumHeight(dp(60));
        if (createRightValue) ensureRightValueView();
        setWillNotDraw(true);
        updateColors();
    }

    private LinkSpanDrawable.LinksTextView createValueView(boolean multilineValue, int gravity) {
        final LinkSpanDrawable.LinksTextView view = new LinkSpanDrawable.LinksTextView(getContext(), resourcesProvider) {
            @Override
            protected int processColor(int color) {
                return TextDetailCell.this.processColor(color);
            }
            @Override
            public int overrideColor() {
                return processColor(super.overrideColor());
            }
        };
        view.setOnLinkLongPressListener(span -> {
            if (span != null) {
                try {
                    performHapticFeedback(HapticFeedbackConstants.LONG_PRESS, HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING);
                } catch (Exception ignore) {};
                span.onClick(valueTextView);
            }
        });
        if (!multilineValue) {
            view.setLines(1);
            view.setSingleLine(true);
        }
        view.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        view.setGravity(gravity);
        view.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        view.setEllipsize(TextUtils.TruncateAt.END);
        view.setPadding(0, dp(1), 0, dp(6));
        return view;
    }

    private FrameLayout.LayoutParams valueLayoutParams() {
        final int gravity = (LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT) | (textMultiline ? Gravity.BOTTOM : Gravity.TOP);
        return LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, gravity, horizPadding, 32, horizPadding, 4);
    }

    private void ensureRightValueView() {
        if (rightValueTextView != null) return;
        rightValueTextView = createValueView(multiline, LocaleController.isRTL ? Gravity.LEFT : Gravity.RIGHT);
        rightValueTextView.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText2, resourcesProvider));
        addView(rightValueTextView, valueLayoutParams());
    }

    protected int processColor(int color) {
        return color;
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        boolean hit = valueTextView.hit((int) ev.getX() - valueTextView.getLeft(), (int) ev.getY() - valueTextView.getTop()) != null;
        if (!hit) {
            hit = textView.hit((int) ev.getX() - textView.getLeft(), (int) ev.getY() - textView.getTop()) != null;
        }
        if (hit) {
            return true;
        }
        return super.onTouchEvent(ev);
    }

    private boolean labelAbove;

    public void setLabelAbove() {
        labelAbove = true;
        valueTextView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        valueTextView.setPadding(0, 0, 0, 0);
        ((LayoutParams) valueTextView.getLayoutParams()).topMargin = dp(8);
        updateColors();
        requestLayout();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        if (labelAbove) {
            measureChildWithMargins(valueTextView, widthMeasureSpec, 0, heightMeasureSpec, 0);
            ((LayoutParams) textView.getLayoutParams()).topMargin = dp(9) + valueTextView.getMeasuredHeight();
        }
        super.onMeasure(
            MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(widthMeasureSpec), MeasureSpec.EXACTLY),
            multiline ? heightMeasureSpec : MeasureSpec.makeMeasureSpec(singleLineHeight(needDivider), MeasureSpec.EXACTLY)
        );
    }

    public static int singleLineHeight(boolean divider) {
        return dp(60) + (divider ? 1 : 0);
    }

    public void setTextAndValue(CharSequence text, CharSequence value, boolean divider) {
        setTextIfChanged(textView, text);
        setTextIfChanged(valueTextView, value);
        if (rightValueTextView != null) rightValueTextView.setVisibility(View.GONE);
        setDivider(divider);
    }

    public void setTextAndValue(CharSequence text, CharSequence value, CharSequence value2, boolean divider) {
        setTextIfChanged(textView, text);
        setTextIfChanged(valueTextView, value);
        ensureRightValueView();
        rightValueTextView.setVisibility(View.VISIBLE);
        setTextIfChanged(rightValueTextView, value2);
        setDivider(divider);
    }

    private static void setTextIfChanged(TextView view, CharSequence text) {
        final CharSequence old = view.getText();
        if (text instanceof Spanned || old instanceof Spanned || !TextUtils.equals(old, text)) {
            view.setText(text);
        }
    }

    private void setDivider(boolean divider) {
        if (needDivider == divider) return;
        needDivider = divider;
        setWillNotDraw(!needDivider);
        requestLayout();
    }

    public void setImage(Drawable drawable) {
        setImage(drawable, null);
    }

    public void setImage(Drawable drawable, CharSequence imageContentDescription) {
        final boolean hasDrawable = drawable != null;
        if (hasDrawable || imageView != null) {
            final ImageView view = getImageView();
            final boolean hadDrawable = view.getDrawable() != null;
            view.setImageDrawable(drawable);
            view.setContentDescription(imageContentDescription);
            if (hasDrawable != hadDrawable) {
                view.setFocusable(hasDrawable);
                view.setImportantForAccessibility(hasDrawable ? IMPORTANT_FOR_ACCESSIBILITY_YES : IMPORTANT_FOR_ACCESSIBILITY_NO);
                if (hasDrawable) {
                    ThemeBind.selectorBackground(view, Theme.createSimpleSelectorCircleDrawable(dp(48), Color.TRANSPARENT, Theme.getColor(Theme.key_listSelector, resourcesProvider)), null, ThemeBind.of(Theme.key_listSelector), resourcesProvider);
                } else {
                    view.setBackground(null);
                }
            }
        }
        final MarginLayoutParams valueParams = (MarginLayoutParams) valueTextView.getLayoutParams();
        final int valueMargin = !LocaleController.isRTL && hasDrawable ? dp(58) : dp(23);
        if (valueParams.rightMargin != valueMargin) {
            valueParams.rightMargin = valueMargin;
            valueTextView.requestLayout();
        }
        final MarginLayoutParams textParams = (MarginLayoutParams) textView.getLayoutParams();
        final int textMargin = dp(23) + (hasDrawable ? dp(48) : 0);
        if ((LocaleController.isRTL ? textParams.leftMargin : textParams.rightMargin) != textMargin) {
            if (LocaleController.isRTL) textParams.leftMargin = textMargin;
            else textParams.rightMargin = textMargin;
            textView.requestLayout();
        }
    }

    public boolean hasImage() {
        return imageView != null && imageView.getDrawable() != null;
    }

    public ImageView getImageView() {
        if (imageView == null) {
            imageView = new ImageView(getContext());
            imageView.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            imageView.setScaleType(ImageView.ScaleType.CENTER);
            addView(imageView, LayoutHelper.createFrameRelatively(48, 48, Gravity.END | Gravity.CENTER_VERTICAL, 0, 0, 12, 0));
        }
        return imageView;
    }

    public void setImageClickListener(View.OnClickListener clickListener) {
        if (imageView == null && clickListener == null) return;
        final ImageView view = getImageView();
        view.setOnClickListener(clickListener);
        if (clickListener == null) {
            view.setClickable(false);
        }
    }

    public void setTextWithEmojiAndValue(CharSequence text, CharSequence value, boolean divider) {
        textView.setText(Emoji.replaceEmoji(text, textView.getPaint().getFontMetricsInt(), false));
        valueTextView.setText(value);
        setDivider(divider);
    }

    public void setContentDescriptionValueFirst(boolean contentDescriptionValueFirst) {
        this.contentDescriptionValueFirst = contentDescriptionValueFirst;
    }

    @Override
    public void invalidate() {
        super.invalidate();
        textView.invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (needDivider) {
            Paint paint = resourcesProvider != null ? resourcesProvider.getPaint(Theme.key_paint_divider) : Theme.dividerPaint;
            if (paint == null) paint = Theme.dividerPaint;
            canvas.drawLine(
                LocaleController.isRTL ? 0 : dp(20),
                getMeasuredHeight() - 1,
                getMeasuredWidth() - (LocaleController.isRTL ? dp(20) : 0),
                getMeasuredHeight() - 1,
                paint
            );
        }
    }

    @Override
    public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        final CharSequence text = textView.getText();
        final CharSequence valueText = valueTextView.getText();
        if (!TextUtils.isEmpty(text) && !TextUtils.isEmpty(valueText)) {
            info.setText((contentDescriptionValueFirst ? valueText : text) + ": " + (contentDescriptionValueFirst ? text : valueText));
        }
    }

    @Override
    public void updateColors() {
        textView.setLinkTextColor(processColor(Theme.getColor(Theme.key_chat_messageLinkIn, resourcesProvider)));
        textView.setTextColor(Theme.getColor(labelAbove ? Theme.key_windowBackgroundWhiteBlueText : Theme.key_windowBackgroundWhiteBlackText, resourcesProvider));
        textView.invalidate();
        valueTextView.setLinkTextColor(processColor(Theme.getColor(Theme.key_chat_messageLinkIn, resourcesProvider)));
        valueTextView.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText2, resourcesProvider));
        if (rightValueTextView != null) rightValueTextView.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText2, resourcesProvider));
        valueTextView.invalidate();
    }

    public static final class Factory extends UItem.UItemFactory<TextDetailCell> {
        static { setup(new Factory()); }

        @Override
        public TextDetailCell createView(Context context, RecyclerListView listView, int currentAccount, int classGuid, Theme.ResourcesProvider resourcesProvider) {
            return new TextDetailCell(context, 18, resourcesProvider, false, false);
        }

        @Override
        public void bindView(View view, UItem item, boolean divider, UniversalAdapter adapter, UniversalRecyclerView listView) {
            view.setId(item.id);
            ((TextDetailCell) view).setTextAndValue(item.text, item.subtext, divider);
        }

        public static UItem of(int id, CharSequence title, CharSequence value) {
            final UItem item = UItem.ofFactory(Factory.class);
            item.id = id;
            item.text = title;
            item.subtext = value;
            return item;
        }
    }
}
