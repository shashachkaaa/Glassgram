package org.telegram.ui.Components.chat.layouts;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.AndroidUtilities.lerp;
import static org.telegram.messenger.LocaleController.getString;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;

import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.R;
import org.telegram.messenger.utils.ViewOutlineProviderImpl;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.CubicBezierInterpolator;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.LiquidPressEffect;
import org.telegram.ui.Components.ScaleStateListAnimator;
import org.telegram.ui.Components.blur3.BlurredBackgroundDrawableViewFactory;
import org.telegram.ui.Components.blur3.drawable.BlurredBackgroundDrawable;
import org.telegram.ui.Components.blur3.drawable.color.BlurredBackgroundColorProvider;
import org.telegram.ui.Components.chat.buttons.ChatActivityBlurredRoundButton;

import java.util.HashSet;

import me.vkryl.android.animator.BoolAnimator;
import me.vkryl.android.animator.FactorAnimator;

@SuppressLint("ViewConstructor")
public class ChatActivityChannelButtonsLayout extends FrameLayout implements FactorAnimator.Target, Theme.Colorable {
    public static final int BUTTON_SEARCH = 0;
    public static final int BUTTON_GIFT = 1;
    public static final int BUTTON_DIRECT = 2;
    public static final int BUTTON_GIGA_GROUP_INFO = 3;
    public static final int BUTTON_RECENT_ACTIONS_INFO = 4;
    private static final int BUTTONS_COUNT = 5;

    private final ButtonHolder[] buttonHolders = new ButtonHolder[BUTTONS_COUNT];
    private final OnClickListener[] onClickListeners = new OnClickListener[BUTTONS_COUNT];
    private final OnButtonFullyVisibleListener[] onButtonFullyVisible = new OnButtonFullyVisibleListener[BUTTONS_COUNT];
    private OnButtonsTotalWidthChanged onButtonsTotalWidthChanged;
    private final FrameLayout container;
    private BlurredBackgroundDrawable containerDrawable;

    private final HashSet<View> wrapContentButtons = new HashSet<>();

    private static final @DrawableRes int[] buttonIcons = new int[] {
        R.drawable.msg_search,
        R.drawable.input_gift_s,
        R.drawable.input_message,
        R.drawable.msg_help,
        R.drawable.msg_help
    };
    private static final int[] buttonsOrderLeft = new int[] {
        BUTTON_SEARCH
    };
    private static final int[] buttonsOrderRight = new int[] {
        BUTTON_GIFT,
        BUTTON_DIRECT,
        BUTTON_GIGA_GROUP_INFO,
        BUTTON_RECENT_ACTIONS_INFO
    };

    private final Theme.ResourcesProvider resourcesProvider;
    private final BlurredBackgroundDrawableViewFactory blurredBackgroundDrawableViewFactory;
    private final BlurredBackgroundColorProvider colorProvider;

    public ChatActivityChannelButtonsLayout(@NonNull Context context,
                                            Theme.ResourcesProvider resourcesProvider,
                                            BlurredBackgroundColorProvider colorProvider,
                                            BlurredBackgroundDrawableViewFactory blurredBackgroundDrawableViewFactory) {
        super(context);
        this.blurredBackgroundDrawableViewFactory = blurredBackgroundDrawableViewFactory;
        this.colorProvider = colorProvider;
        this.resourcesProvider = resourcesProvider;
        setupDrawableForContainer();

        container = new FrameLayout(context);
        container.setClipToOutline(true);
        container.setOutlineProvider(ViewOutlineProviderImpl.boundsWithPaddingRoundRect(0, dp(22)));
        addView(container, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 44, Gravity.CENTER_VERTICAL));
    }

    /** also called on every theme update (Theme.Colorable) */
    @Override
    public void updateColors() {
        containerDrawable.updateColors();
        setAccentColor(Theme.getColor(Theme.key_featuredStickers_addButton, resourcesProvider));
        for (ButtonHolder holder : buttonHolders) {
            if (holder != null && holder.button != null) {
                holder.button.updateColors();
            }
        }
    }

    public FrameLayout getContainer() {
        return container;
    }

    public void makeViewWrapContent(View view) {
        wrapContentButtons.add(view);
    }

    public void showButton(final int buttonId, boolean show, boolean animated) {
        if (buttonId < 0 || buttonId >= buttonHolders.length) {
            return;
        }

        if (buttonHolders[buttonId] == null && !show) {
            return;
        }

        if (buttonHolders[buttonId] == null) {
            final int animatorId = (buttonId << 16) | VISIBILITY_ANIMATOR_ID;
            final BoolAnimator visibilityAnimator = new BoolAnimator(animatorId, this,
                CubicBezierInterpolator.EASE_OUT_QUINT, 300);

            final ChatActivityBlurredRoundButton button = ChatActivityBlurredRoundButton.create(
                getContext(),
                blurredBackgroundDrawableViewFactory,
                colorProvider,
                resourcesProvider,
                buttonIcons[buttonId],
                48
            );

            if (buttonId == BUTTON_GIFT) {
                button.setContentDescription(getString(R.string.ProfileActionsGift));
            } else if (buttonId == BUTTON_DIRECT) {
                button.setContentDescription(getString(R.string.ChannelOpenDirect));
            } else if (buttonId == BUTTON_SEARCH) {
                button.setContentDescription(getString(R.string.Search));
            } else if (buttonId == BUTTON_GIGA_GROUP_INFO) {
                button.setContentDescription(getString(R.string.BroadcastGroupInfo));
            }

            // Pressing stretches the glass button itself (LiquidPressEffect), no extra scale
            button.setVisibility(GONE);
            button.setOnClickListener(v -> {
                if (onClickListeners[buttonId] != null) {
                    onClickListeners[buttonId].onClick(v);
                }
            });
            addView(button, LayoutHelper.createFrame(56, 56));

            buttonHolders[buttonId] = new ButtonHolder(button, visibilityAnimator);
            checkButtonsPositionsAndVisibility();
        }

        buttonHolders[buttonId].visibilityAnimator.setValue(show, animated);
    }

    private boolean centerMenuVisible;

    public void setCenterMenuVisible(boolean visible) {
        centerMenuVisible = visible;
        container.setAlpha(visible ? 0 : 1);
        invalidate();
    }

    public void setupDrawableForContainer() {
        if (containerDrawable == null) {
            containerDrawable = blurredBackgroundDrawableViewFactory.create(this, colorProvider)
                    .setRadius(dp(22))
                    .setPadding(dp(6));
        }
    }

    public boolean isButtonVisible(final int buttonId) {
        if (buttonId < 0 || buttonId >= buttonHolders.length || buttonHolders[buttonId] == null) {
            return false;
        }

        return buttonHolders[buttonId].visibilityAnimator.getValue();
    }

    public void setButtonOnClickListener(int buttonId, View.OnClickListener listener) {
        this.onClickListeners[buttonId] = listener;
    }

    public void setButtonOnFullyVisibleListener(int buttonId, OnButtonFullyVisibleListener listener) {
        this.onButtonFullyVisible[buttonId] = listener;
    }

    public void setOnButtonsTotalWidthChanged(OnButtonsTotalWidthChanged onButtonsTotalWidthChanged) {
        this.onButtonsTotalWidthChanged = onButtonsTotalWidthChanged;
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        checkContainerPaddings(false);

        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
        checkButtonsPositionsAndVisibility();
    }



    private static final int CENTER_ACCENT_BACKGROUND_ANIMATOR_ID = 99;
    private final BoolAnimator animatorCenterAccentBackground = new BoolAnimator(
        CENTER_ACCENT_BACKGROUND_ANIMATOR_ID, this, CubicBezierInterpolator.EASE_OUT_QUINT, 320L
    );
    private static final int WRAPPING_BUTTON_ANIMATOR_ID = 100;
    private final BoolAnimator animatorWrappingButton = new BoolAnimator(
        WRAPPING_BUTTON_ANIMATOR_ID, this, CubicBezierInterpolator.EASE_OUT_QUINT, 320L
    );

    public void setCenterAccentBackground(boolean accent, boolean animated) {
        animatorCenterAccentBackground.setValue(accent, animated);
    }

    private static final int VISIBILITY_ANIMATOR_ID = 1;

    private float totalVisibilityFactor;
    public void setTotalVisibilityFactor(float factor) {
        if (totalVisibilityFactor != factor) {
            totalVisibilityFactor = factor;
            checkButtonsPositionsAndVisibility();
            invalidate();
        }
    }

    @Override
    public void onFactorChanged(int id, float factor, float fraction, FactorAnimator callee) {
        if (id == CENTER_ACCENT_BACKGROUND_ANIMATOR_ID) {
            invalidate();
            return;
        }
        if (id == WRAPPING_BUTTON_ANIMATOR_ID) {
            checkButtonsPositionsAndVisibility();
            invalidate();
        }

        final int buttonId = id >> 16;
        final int animatorId = id & 0xFFFF;
        if (buttonId < 0 || buttonId >= buttonHolders.length || buttonHolders[buttonId] == null) {
            return;
        }

        if (animatorId == VISIBILITY_ANIMATOR_ID) {
            checkContainerPaddings(true);
            checkButtonsPositionsAndVisibility();
            invalidate();
        }
    }

    @Override
    public void onFactorChangeFinished(int id, float finalFactor, FactorAnimator callee) {
        if (id == CENTER_ACCENT_BACKGROUND_ANIMATOR_ID || id == WRAPPING_BUTTON_ANIMATOR_ID) {
            invalidate();
        }

        final int buttonId = id >> 16;
        final int animatorId = id & 0xFFFF;
        if (buttonId < 0 || buttonId >= buttonHolders.length || buttonHolders[buttonId] == null) {
            return;
        }

        final ButtonHolder holder = buttonHolders[buttonId];
        if (animatorId == VISIBILITY_ANIMATOR_ID) {
            if (holder.visibilityAnimator.getValue()) {
                if (onButtonFullyVisible[buttonId] != null) {
                    onButtonFullyVisible[buttonId].onButtonFullyVisible(holder.button, buttonId, !holder.wasShown);
                }
                holder.wasShown = true;
            }
        }
    }

    private float totalWidthLeft, totalWidthRight;

    private void checkContainerPaddings(boolean canRequestLayout) {
        int paddingLeft = dp(7), paddingRight = dp(7);
        for (final int buttonId : buttonsOrderLeft) {
            final ButtonHolder holder = buttonHolders[buttonId];
            if (holder == null) {
                continue;
            }
            paddingLeft += Math.round(holder.visibilityAnimator.getFloatValue() * dp(44 + 10)); // [CHANNEL-BAR]
        }

        for (final int buttonId : buttonsOrderRight) {
            final ButtonHolder holder = buttonHolders[buttonId];
            if (holder == null) {
                continue;
            }
            paddingRight += Math.round(holder.visibilityAnimator.getFloatValue() * dp(44 + 10));
        }

        final MarginLayoutParams lp = (MarginLayoutParams) container.getLayoutParams();

        if (lp.leftMargin != paddingLeft || lp.rightMargin != paddingRight) {
            lp.leftMargin = paddingLeft;
            lp.rightMargin = paddingRight;
            if (canRequestLayout) {
                container.requestLayout();
            }
        }
    }

    private void checkButtonsPositionsAndVisibility() {
        totalWidthLeft = 0;
        totalWidthRight = 0;

        for (final ButtonHolder holder: buttonHolders) {
            if (holder == null) {
                continue;
            }

            final float visibility = holder.visibilityAnimator.getFloatValue() * totalVisibilityFactor;
            holder.button.setVisibility(visibility > 0 ? VISIBLE : GONE);
            holder.button.setAlpha(visibility);
            holder.button.setScaleX(lerp(0.4f, 1f, visibility));
            holder.button.setScaleY(lerp(0.4f, 1f, visibility));
        }

        for (final int buttonId : buttonsOrderLeft) {
            final ButtonHolder holder = buttonHolders[buttonId];
            if (holder == null) {
                continue;
            }

            final float width = holder.visibilityAnimator.getFloatValue() * dp(44 + 10);    // width + margin
            holder.button.setTranslationX(dp(1) + totalWidthLeft);
            totalWidthLeft += width;
        }

        for (final int buttonId : buttonsOrderRight) {
            final ButtonHolder holder = buttonHolders[buttonId];
            if (holder == null) {
                continue;
            }

            final float width = holder.visibilityAnimator.getFloatValue() * dp(44 + 10);    // width + margin
            holder.button.setTranslationX(getMeasuredWidth() - holder.button.getMeasuredWidth() - dp(1) - totalWidthRight);
            totalWidthRight += width;
        }

        if (totalVisibilityFactor < 1) {
            for (final int buttonId : buttonsOrderLeft) {
                final ButtonHolder holder = buttonHolders[buttonId];
                if (holder == null) {
                    continue;
                }

                holder.button.setTranslationX(holder.button.getTranslationX() - totalWidthLeft * (1 - totalVisibilityFactor));
            }

            for (final int buttonId : buttonsOrderRight) {
                final ButtonHolder holder = buttonHolders[buttonId];
                if (holder == null) {
                    continue;
                }

                holder.button.setTranslationX(holder.button.getTranslationX() + totalWidthRight * (1 - totalVisibilityFactor));
            }

            totalWidthLeft *= totalVisibilityFactor;
            totalWidthRight *= totalVisibilityFactor;
        }

        final float wrapping = animatorWrappingButton.getFloatValue();
        if (wrapping > 0 && getMeasuredWidth() > 0) {
            float left = getMeasuredWidth(), right = 0;
            for (int i = 0; i < getContainer().getChildCount(); ++i) {
                final View child = getContainer().getChildAt(i);
                if (wrapContentButtons.contains(child)) {
                    left  = Math.min(left, child.getLeft());
                    right = Math.max(right, child.getRight());
                }
            }
            if (left > right) {
                left = right = (left + right) / 2f;
            }
            totalWidthLeft = lerp(totalWidthLeft, left - dp(3.33f), wrapping);
            totalWidthRight = lerp(totalWidthRight, getMeasuredWidth() - right - dp(17.66f), wrapping);
        }

        notifyButtonWidths();
    }

    private void notifyButtonWidths() {
        if (onButtonsTotalWidthChanged != null) {
            // Hidden channel buttons can still be animating. Their offsets would force
            // the comment composer back to a single background.
            final boolean visible = getVisibility() == VISIBLE && totalVisibilityFactor > 0f;
            onButtonsTotalWidthChanged.onButtonsTotalWidthChanged(visible ? totalWidthLeft : 0f, visible ? totalWidthRight : 0f);
        }
    }

    public void updateWrappingVisible(boolean animated) {
        boolean hasVisibleWrapping = false;
        if (getVisibility() == View.VISIBLE && getContainer().getVisibility() == View.VISIBLE) {
            for (int i = 0; i < getContainer().getChildCount(); ++i) {
                final View child = getContainer().getChildAt(i);
                if (wrapContentButtons.contains(child) && child.getVisibility() == View.VISIBLE) {
                    hasVisibleWrapping = true;
                }
            }
        }
        animatorWrappingButton.setValue(hasVisibleWrapping, animated);
    }

    @Override
    public void setVisibility(int visibility) {
        final boolean changed = visibility != getVisibility();
        super.setVisibility(visibility);
        updateWrappingVisible(false);
        if (changed) notifyButtonWidths();
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);

        checkButtonsPositionsAndVisibility();
    }

    public interface OnButtonsTotalWidthChanged {
        void onButtonsTotalWidthChanged(float left, float right);
    }

    private static final RectF tmpRect = new RectF();
    private final Paint backgroundAccentPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    public interface OnButtonFullyVisibleListener {
        void onButtonFullyVisible(View v, int buttonId, boolean firstTime);
    }

    // The middle pill (Unmute, Join...) is Liquid Glass too: it stretches with its content
    private final LiquidPressEffect containerPress = new LiquidPressEffect(this);
    {
        containerPress.setUnclipParents(2);
    }
    private final RectF containerGlassRect = new RectF();
    private final RectF containerMovedRect = new RectF();
    private boolean containerPressed;

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        final boolean handled = super.dispatchTouchEvent(ev);
        final int action = ev.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            containerPressed = handled && !containerGlassRect.isEmpty()
                && containerGlassRect.contains(ev.getX(), ev.getY());
        }
        if (containerPressed) {
            containerPress.onTouch(action, ev.getX() - containerGlassRect.left, ev.getY() - containerGlassRect.top);
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                containerPressed = false;
            }
        }
        return handled;
    }

    @Override
    protected boolean drawChild(@NonNull Canvas canvas, View child, long drawingTime) {
        if (child != container || centerMenuVisible) {
            return super.drawChild(canvas, child, drawingTime);
        }
        tmpRect.set(totalWidthLeft + dp(1), 0,
                getMeasuredWidth() - dp(1) - totalWidthRight, getMeasuredHeight());
        final int padding = dp(6);
        final RectF glass = containerGlassRect;
        glass.set(tmpRect.left + padding, tmpRect.top + padding, tmpRect.right - padding, tmpRect.bottom - padding);
        if (glass.isEmpty()) {
            return super.drawChild(canvas, child, drawingTime);
        }

        tmpRect.round(AndroidUtilities.rectTmp2);
        containerDrawable.setBounds(AndroidUtilities.rectTmp2);
        containerDrawable.setRadiusScale(1f);
        final float accent = totalVisibilityFactor * animatorCenterAccentBackground.getFloatValue();
        final float radius = Math.min(glass.width(), glass.height()) / 2f;
        final boolean liquid = containerPress.drawGlassWithSurfaceOverlay(canvas, glass.left, glass.top, glass.right, glass.bottom,
                radius, containerDrawable, containerDrawable.getAlpha(), 0, Theme.multAlpha(accentColor, .75f * accent));
        final boolean pressed = containerPress.isActive();
        if (!liquid) {
            if (pressed) {
                containerPress.mapRect(glass.left, glass.top, glass.right, glass.bottom, containerMovedRect);
                containerDrawable.setRadiusScale(LiquidPressEffect.radiusScale(glass.width(), glass.height(), containerMovedRect));
                containerDrawable.setBounds(Math.round(containerMovedRect.left) - padding, Math.round(containerMovedRect.top) - padding,
                        Math.round(containerMovedRect.right) + padding, Math.round(containerMovedRect.bottom) + padding);
            }
            containerDrawable.draw(canvas);
        }

        final int layer = canvas.save();
        if (pressed) {
            canvas.translate(glass.left, glass.top);
            containerPress.transform(canvas, glass.width(), glass.height());
            canvas.translate(-glass.left, -glass.top);
        }
        if (!liquid && accent > 0f) {
            int inset = dp(3);
            backgroundAccentPaint.setColor(Theme.multAlpha(accentColor, accent));
            canvas.drawRoundRect(glass.left + inset, glass.top + inset, glass.right - inset, glass.bottom - inset,
                    dp(19), dp(19), backgroundAccentPaint);
        }
        final boolean result = super.drawChild(canvas, child, drawingTime);
        canvas.restoreToCount(layer);
        if (!liquid && pressed) {
            final RectF moved = containerMovedRect;
            final int glowLayer = canvas.save();
            canvas.translate(moved.left, moved.top);
            containerPress.drawGlow(canvas, moved.width(), moved.height(), Math.min(moved.width(), moved.height()) / 2f);
            canvas.restoreToCount(glowLayer);
        }
        return result;
    }

    private int accentColor;

    public void setAccentColor(int accentColor) {
        if (this.accentColor != accentColor) {
            this.accentColor = accentColor;
            invalidate();
        }
    }

    private static class ButtonHolder {
        public final ChatActivityBlurredRoundButton button;
        public final BoolAnimator visibilityAnimator;
        public boolean wasShown;

        private ButtonHolder(ChatActivityBlurredRoundButton button, BoolAnimator visibilityAnimator) {
            this.button = button;
            this.visibilityAnimator = visibilityAnimator;
        }
    }
}
