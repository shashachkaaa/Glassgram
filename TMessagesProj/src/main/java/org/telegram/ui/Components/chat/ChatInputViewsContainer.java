package org.telegram.ui.Components.chat;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Build;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.RoundedCorner;
import android.view.View;
import android.view.WindowInsets;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;

import org.telegram.messenger.Utilities;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.LiquidPressEffect;
import org.telegram.ui.Components.blur3.BlurredBackgroundWithFadeDrawable;
import org.telegram.ui.Components.blur3.drawable.BlurredBackgroundDrawable;
import org.telegram.ui.Components.chat.layouts.ChatActivityChannelButtonsLayout;
import org.telegram.ui.Components.inset.InAppKeyboardInsetView;
import org.telegram.ui.Components.inset.WindowInsetsProvider;

public class ChatInputViewsContainer extends FrameLayout implements Theme.Colorable {
    public static final int INPUT_BUBBLE_RADIUS = 22;
    public static final int INPUT_KEYBOARD_RADIUS = 29;

    public static final int INPUT_BUBBLE_BOTTOM = 9;

    private WindowInsetsProvider windowInsetsProvider;

    private final View fadeView;
    private final FrameLayout inputIslandBubbleContainer;
    private final FrameLayout inAppKeyboardBubbleContainer;

    public ChatInputViewsContainer(@NonNull Context context) {
        super(context);

        inputIslandBubbleContainer = new FrameLayout(context);
        addView(inputIslandBubbleContainer,
            LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.BOTTOM));

        inAppKeyboardBubbleContainer = new FrameLayout(context) {
            @Override
            public void addView(View child, int width, int height) {
                super.addView(child, width, height);
                checkViewsPositions();
            }
        };
        addView(inAppKeyboardBubbleContainer,
            LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.BOTTOM));

        fadeView = new View(context) {
            @Override
            protected void dispatchDraw(@NonNull Canvas canvas) {
                if (backgroundWithFadeDrawable != null) {
                    backgroundWithFadeDrawable.draw(canvas);
                }
                super.dispatchDraw(canvas);
            }
        };
    }

    public View getFadeView() {
        return fadeView;
    }

    public void setWindowInsetsProvider(WindowInsetsProvider windowInsetsProvider) {
        this.windowInsetsProvider = windowInsetsProvider;
    }



    public boolean drawInputBackground = true;

    /** [DICTATION] draws the listening / enhancing glow right above the input island's glass. */
    public interface IslandDrawer {
        void draw(Canvas canvas, Rect island);
    }

    public IslandDrawer dictationDrawer; // [DICTATION]
    public IslandDrawer voiceRimDrawer; // [VOICE-RIM-WAVES] Night: the recording's light pulses along the island's rim
    public IslandDrawer aiGlowDrawer; // [AI-ALWAYS] subtle Night glint around the island while the AI rewrite runs
    public BlurredBackgroundDrawable blurredBackgroundDrawable;
    private BlurredBackgroundDrawable underKeyboardBackgroundDrawable;
    public void setInputIslandBubbleDrawable(BlurredBackgroundDrawable drawable) {
        blurredBackgroundDrawable = drawable;
        blurredBackgroundDrawable.setPadding(dp(7));
        blurredBackgroundDrawable.setRadius(dp(INPUT_BUBBLE_RADIUS));
    }

    public void setUnderKeyboardBackgroundDrawable(BlurredBackgroundDrawable drawable) {
        underKeyboardBackgroundDrawable = drawable;
        underKeyboardBackgroundDrawable.enableInAppKeyboardOptimization();
        underKeyboardBackgroundDrawable.setRadius(dp(INPUT_KEYBOARD_RADIUS), dp(INPUT_KEYBOARD_RADIUS), 0, 0);
        underKeyboardBackgroundDrawable.setThickness(dp(32));
        underKeyboardBackgroundDrawable.setIntensity(0.4f);
    }

    /** also called on every theme update (Theme.Colorable) */
    @Override
    public void updateColors() {
        if (blurredBackgroundDrawable != null) {
            blurredBackgroundDrawable.updateColors();
        }
        if (underKeyboardBackgroundDrawable != null) {
            underKeyboardBackgroundDrawable.updateColors();
        }
        for (BlurredBackgroundDrawable drawable : glassgramSegmentDrawables) {
            if (drawable != null) {
                drawable.updateColors();
            }
        }
        invalidate();
    }

    /* Glassgram: the input as separate glass pieces */

    /**
     * Where the pieces are: fills out with [left, right] pairs of the visible shapes, in this view's
     * x, for the bots' menu, the attach circle, the field and the send circle (a left below 0 skips
     * that piece). Returns false to draw the single island instead.
     */
    public interface GlassgramSegmentsProvider {
        boolean getSegments(float[] out);

        /** The Liquid Glass press of a piece (it swells and stretches under the finger), or null. */
        default LiquidPressEffect getPress(int segment) {
            return null;
        }
    }

    public static final int SEGMENT_MENU = 0, SEGMENT_ATTACH = 1, SEGMENT_FIELD = 2, SEGMENT_SEND = 3;
    public static final int SEGMENT_COUNT = 4;
    /** After the pairs: how tall the attach piece is when it also carries the AI button (0: one line). */
    public static final int SEGMENT_ATTACH_HEIGHT = SEGMENT_COUNT * 2;
    public static final int SEGMENT_VALUES = SEGMENT_COUNT * 2 + 1;

    private GlassgramSegmentsProvider glassgramSegmentsProvider;
    private Utilities.Callback0Return<BlurredBackgroundDrawable> glassgramSegmentFactory;
    private final BlurredBackgroundDrawable[] glassgramSegmentDrawables = new BlurredBackgroundDrawable[SEGMENT_COUNT];
    private final float[] glassgramSegments = new float[SEGMENT_VALUES];
    private final RectF glassgramMovedRect = new RectF();
    private int glassgramSegmentsAlpha = 255;

    public void setGlassgramSegments(Utilities.Callback0Return<BlurredBackgroundDrawable> factory, GlassgramSegmentsProvider provider) {
        glassgramSegmentFactory = factory;
        glassgramSegmentsProvider = provider;
        invalidate();
    }

    private BlurredBackgroundDrawable glassgramSegmentDrawable(int index) {
        BlurredBackgroundDrawable drawable = glassgramSegmentDrawables[index];
        if (drawable == null && glassgramSegmentFactory != null) {
            drawable = glassgramSegmentDrawables[index] = glassgramSegmentFactory.run();
            if (drawable != null) {
                drawable.setPadding(dp(7));
                drawable.setRadius(dp(INPUT_BUBBLE_RADIUS));
            }
        }
        return drawable;
    }

    /**
     * While the rich editor opens from the field or closes into it, it morphs the field's glass
     * itself and the input's background is off: the other pieces are still drawn here, faded by this.
     */
    public boolean glassgramMorphing;
    public float glassgramMorphAlpha = 1f;
    private final Rect glassgramIsland = new Rect();

    /** Where the field's glass is (its bounds with the padding, in this view) while the input is split; false otherwise. */
    public boolean getGlassgramFieldBounds(Rect out) {
        if (pullHintVisible || glassgramSegmentsProvider == null || inputBubbleOffsetLeft != 0 || inputBubbleOffsetRight != 0
                || !glassgramSegmentsProvider.getSegments(glassgramSegments)) {
            return false;
        }
        final float left = glassgramSegments[SEGMENT_FIELD * 2], right = glassgramSegments[SEGMENT_FIELD * 2 + 1];
        if (left < 0 || right - left < dp(8)) {
            return false;
        }
        computeIslandRect(glassgramIsland);
        final int pad = dp(7);
        out.set(Math.round(left) - pad, glassgramIsland.top, Math.round(right) + pad, glassgramIsland.bottom);
        return true;
    }

    /**
     * The glass of the input as it shows, in this view's coordinates: the split pieces (the attach
     * circle, the field, the send circle), or the one island. The winter's snow settles on it
     * (GlassgramWinter). Returns the count put in out after start.
     */
    public int getGlassgramGlassPieces(android.graphics.RectF[] out, float[] radii, int start) {
        int count = start;
        if (getVisibility() != VISIBLE || getAlpha() < .5f || inputBubbleHeightRound <= 0) {
            return count;
        }
        computeIslandRect(glassgramIsland);
        final int pad = dp(7);
        final float islandTop = glassgramIsland.top + pad, islandBottom = glassgramIsland.bottom - pad;
        if (glassgramSegmentsProvider != null && inputBubbleOffsetLeft == 0 && inputBubbleOffsetRight == 0
                && glassgramSegmentsProvider.getSegments(glassgramSegments)) {
            final float buttonTop = Math.max(islandTop, islandBottom - dp(INPUT_BUBBLE_RADIUS * 2));
            for (int i = 0; i < SEGMENT_COUNT && count < out.length; i++) {
                final float left = glassgramSegments[i * 2], right = glassgramSegments[i * 2 + 1];
                if (left < 0 || right - left < dp(8)) {
                    continue;
                }
                float top = i == SEGMENT_FIELD ? islandTop : buttonTop;
                float bottom = islandBottom;
                if (i == SEGMENT_ATTACH && glassgramSegments[SEGMENT_ATTACH_HEIGHT] > dp(INPUT_BUBBLE_RADIUS * 2)) {
                    top = Math.max(islandTop, islandBottom - glassgramSegments[SEGMENT_ATTACH_HEIGHT]);
                } else if (i == SEGMENT_ATTACH || i == SEGMENT_SEND) {
                    final float inset = Math.max(0f, (islandBottom - top - (right - left)) / 2f);
                    top += inset;
                    bottom -= inset;
                }
                out[count].set(left, top, right, bottom);
                radii[count] = Math.min((bottom - top) / 2f, dp(INPUT_BUBBLE_RADIUS));
                count++;
            }
            return count;
        }
        if (count < out.length && islandBottom - islandTop > dp(8)) {
            out[count].set(glassgramIsland.left + pad, islandTop, glassgramIsland.right - pad, islandBottom);
            radii[count] = Math.min((islandBottom - islandTop) / 2f, dp(INPUT_BUBBLE_RADIUS));
            count++;
        }
        return count;
    }

    /** Draws the pieces around the island rect (bounds with the drawables' padding); false when there are none. */
    private boolean drawGlassgramSegments(Canvas canvas, Rect island) {
        return drawGlassgramSegments(canvas, island, false);
    }

    private boolean drawGlassgramSegments(Canvas canvas, Rect island, boolean buttonsOnly) {
        if (glassgramSegmentsProvider == null || inputBubbleOffsetLeft != 0 || inputBubbleOffsetRight != 0
                || !glassgramSegmentsProvider.getSegments(glassgramSegments)) {
            return false;
        }
        final int pad = dp(7);
        // Buttons keep the one-line height at the bottom while the field grows
        final int buttonTop = Math.max(island.top, island.bottom - dp(INPUT_BUBBLE_RADIUS * 2) - pad * 2);
        for (int i = 0; i < SEGMENT_COUNT; i++) {
            final float left = glassgramSegments[i * 2], right = glassgramSegments[i * 2 + 1];
            if (left < 0 || right - left < dp(8) || buttonsOnly && i == SEGMENT_FIELD) {
                continue;
            }
            final BlurredBackgroundDrawable drawable = glassgramSegmentDrawable(i);
            if (drawable == null) {
                return false;
            }
            int top = i == SEGMENT_FIELD ? island.top : buttonTop;
            int bottom = island.bottom;
            if (i == SEGMENT_ATTACH && glassgramSegments[SEGMENT_ATTACH_HEIGHT] > dp(INPUT_BUBBLE_RADIUS * 2)) {
                // a tall pill for the AI button above the attach button, as on iOS
                top = Math.max(island.top, island.bottom - Math.round(glassgramSegments[SEGMENT_ATTACH_HEIGHT]) - pad * 2);
            } else if (i == SEGMENT_ATTACH || i == SEGMENT_SEND) {
                final int inset = Math.max(0, Math.round((bottom - top - pad * 2 - (right - left)) / 2f));
                top += inset;
                bottom -= inset;
            }
            drawable.setAlpha(buttonsOnly ? Math.round(glassgramSegmentsAlpha * inputBubbleExtraAlpha * Math.max(0f, Math.min(1f, glassgramMorphAlpha))) : Math.round(glassgramSegmentsAlpha * inputBubbleExtraAlpha));
            final LiquidPressEffect press = glassgramSegmentsProvider.getPress(i);
            // glassGram: the piece is the library's LiquidButton, its glass and its highlight
            if (press != null) {
                final float visibleTop = top + pad, visibleBottom = bottom - pad;
                drawable.setRadiusScale(1f);
                drawable.setBounds(Math.round(left) - pad, top, Math.round(right) + pad, bottom);
                // A tall field is a rounded rectangle, not a capsule
                final float radius = Math.min((visibleBottom - visibleTop) / 2f, dp(INPUT_BUBBLE_RADIUS));
                if (press.drawGlass(canvas, left, visibleTop, right, visibleBottom, radius, drawable, drawable.getAlpha())) {
                    continue;
                }
            }
            if (press == null || !press.isActive()) {
                drawable.setRadiusScale(1f);
                drawable.setBounds(Math.round(left) - pad, top, Math.round(right) + pad, bottom);
                drawable.draw(canvas);
                continue;
            }
            // Pressed, the glass goes where the press moved it and refracts what is under it there,
            // its corners growing with it so the circles stay round
            final float visibleTop = top + pad, visibleBottom = bottom - pad;
            press.mapRect(left, visibleTop, right, visibleBottom, glassgramMovedRect);
            drawable.setRadiusScale(LiquidPressEffect.radiusScale(right - left, visibleBottom - visibleTop, glassgramMovedRect));
            drawable.setBounds(
                Math.round(glassgramMovedRect.left) - pad, Math.round(glassgramMovedRect.top) - pad,
                Math.round(glassgramMovedRect.right) + pad, Math.round(glassgramMovedRect.bottom) + pad);
            drawable.draw(canvas);
            canvas.save();
            canvas.translate(glassgramMovedRect.left, glassgramMovedRect.top);
            // The light follows the glass's own corners: a tall field is a rounded rectangle, not a capsule
            press.drawGlow(canvas, glassgramMovedRect.width(), glassgramMovedRect.height(),
                Math.min(Math.min(glassgramMovedRect.width(), glassgramMovedRect.height()) / 2f,
                    dp(INPUT_BUBBLE_RADIUS) * LiquidPressEffect.radiusScale(right - left, visibleBottom - visibleTop, glassgramMovedRect)));
            canvas.restore();
        }
        return true;
    }


    @NonNull
    public FrameLayout getInputIslandBubbleContainer() {
        return inputIslandBubbleContainer;
    }

    @NonNull
    public FrameLayout getInAppKeyboardBubbleContainer() {
        return inAppKeyboardBubbleContainer;
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        checkViewsPositions();
        checkInAppKeyboardChild();
    }



    private void checkInAppKeyboardViewHeight() {
        LayoutParams lp = (LayoutParams) inAppKeyboardBubbleContainer.getLayoutParams();

        final int oldHeight = lp.height;
        final int newHeight = windowInsetsProvider.getInAppKeyboardRecommendedViewHeight();

        if (oldHeight != newHeight) {
            lp.height = newHeight;
            requestLayout();
        }
    }

    private final Path underKeyboardPath = new Path();

    private int currentBlurredHeight;
    private void checkBlurredHeight(boolean force) {
        checkViewsPositions();

        final int blurredHeight = inputBubbleHeightRound + dp(INPUT_BUBBLE_BOTTOM) + Math.round(maxBottomInset);
        if (currentBlurredHeight != blurredHeight || force) {
            currentBlurredHeight = blurredHeight;

            final int r = dp(INPUT_KEYBOARD_RADIUS);
            tmpRectF.set(0, getMeasuredHeight() - imeBottomInset, getMeasuredWidth(), getMeasuredHeight());
            underKeyboardPath.rewind();
            underKeyboardPath.addRoundRect(tmpRectF, new float[] {r, r, r, r, 0, 0, 0, 0}, Path.Direction.CW);
            underKeyboardPath.close();
            invalidate();
        }
    }

    private float maxBottomInset;
    private float imeBottomInset;
    private boolean needDrawInAppKeyboard;

    public void checkInsets() {
        maxBottomInset = windowInsetsProvider.getAnimatedMaxBottomInset();
        imeBottomInset = windowInsetsProvider.getAnimatedImeBottomInset();

        needDrawInAppKeyboard = windowInsetsProvider.inAppViewIsVisible();

        if ((inAppKeyboardBubbleContainer.getVisibility() == VISIBLE) != needDrawInAppKeyboard) {
            inAppKeyboardBubbleContainer.setVisibility(needDrawInAppKeyboard ? VISIBLE : GONE);
        }

        checkInAppKeyboardViewHeight();
        checkBlurredHeight(false);
        checkInAppKeyboardChild();

        if (underKeyboardBackgroundDrawable != null) {
            int leftBottomRadius = 0;
            int rightBottomRadius = 0;
            if (Build.VERSION.SDK_INT >= 31) {
                final WindowInsets insets = getRootWindowInsets();
                if (insets != null) {
                    final RoundedCorner bottomLeft = insets.getRoundedCorner(RoundedCorner.POSITION_BOTTOM_LEFT);
                    final RoundedCorner bottomRight = insets.getRoundedCorner(RoundedCorner.POSITION_BOTTOM_RIGHT);
                    leftBottomRadius = bottomLeft == null ? 0 : bottomLeft.getRadius();
                    rightBottomRadius = bottomRight == null ? 0 : bottomRight.getRadius();
                }
            }
            underKeyboardBackgroundDrawable.setRadius(dp(INPUT_KEYBOARD_RADIUS), dp(INPUT_KEYBOARD_RADIUS), rightBottomRadius, leftBottomRadius, true);
        }
    }

    private void checkViewsPositions() {
        inputIslandBubbleContainer.setTranslationY(-maxBottomInset - dp(INPUT_BUBBLE_BOTTOM));
        inAppKeyboardBubbleContainer.setTranslationY(inAppKeyboardBubbleContainer.getMeasuredHeight() - imeBottomInset);
    }


    private void checkInAppKeyboardChild() {
        final int navbarHeight = windowInsetsProvider.getCurrentNavigationBarInset();
        final float keyboardHeight = windowInsetsProvider.getAnimatedImeBottomInset();

        for (int a = 0, N = inAppKeyboardBubbleContainer.getChildCount(); a < N; a++) {
            final View child = inAppKeyboardBubbleContainer.getChildAt(a);
            if (child instanceof InAppKeyboardInsetView) {
                InAppKeyboardInsetView insetView = (InAppKeyboardInsetView) child;
                insetView.applyNavigationBarHeight(navbarHeight);
                insetView.applyInAppKeyboardAnimatedHeight(keyboardHeight);
            }
        }
    }



    /* */

    private float inputBubbleOffsetLeft;
    private float inputBubbleOffsetRight;
    private boolean pullHintVisible;

    public void setPullHintVisible(boolean visible) {
        if (pullHintVisible != visible) {
            pullHintVisible = visible;
            invalidate();
        }
    }

    private float inputBubbleHeight;
    private int inputBubbleHeightRound;
    public void setInputBubbleHeight(float height) {
        inputBubbleHeight = height;
        inputBubbleHeightRound = Math.round(inputBubbleHeight);
        checkBlurredHeight(false);
    }

    public void setInputBubbleOffsets(float left, float right) {
        inputBubbleOffsetLeft = left;
        inputBubbleOffsetRight = right;
        invalidate();
    }

    public float getInputBubbleHeight() {
        return inputBubbleHeight;
    }

    public float getInputBubbleTop() {
        return getInputBubbleBottom() - getInputBubbleHeight();
    }

    public float getInputBubbleBottom() {
        return getMeasuredHeight() - maxBottomInset - dp(INPUT_BUBBLE_BOTTOM);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
        checkBlurredHeight(true);
        checkDrawableBounds();
        checkViewsPositions();
        checkInAppKeyboardChild();
    }

    /* Render */

    private final Rect tmpRect = new Rect();
    private final RectF tmpRectF = new RectF();

    /** The input island's bounds, with the background's padding. */
    private void computeIslandRect(Rect out) {
        final int blurTop = getMeasuredHeight() - currentBlurredHeight;
        out.set(
            pullHintVisible ? 0 : Math.round(inputBubbleOffsetLeft),
            0,
            getMeasuredWidth() - (pullHintVisible ? 0 : Math.round(inputBubbleOffsetRight)),
            inputBubbleHeightRound
        );
        out.inset(0, -dp(7));
        out.offset(0, blurTop + (int) bubbleInputTranlationY);
    }

    /** Channel controls draw their own center pill, including the Liquid Glass press deformation. */
    private float getChannelControlsAlpha() {
        for (int i = 0; i < inputIslandBubbleContainer.getChildCount(); i++) {
            final View child = inputIslandBubbleContainer.getChildAt(i);
            if (child instanceof ChatActivityChannelButtonsLayout && child.getVisibility() == VISIBLE) {
                return Math.max(0f, Math.min(1f, child.getAlpha()));
            }
        }
        return 0f;
    }

    @Override
    protected void dispatchDraw(@NonNull Canvas canvas) {
        underKeyboardBackgroundDrawable.setBounds(
            0,
            getMeasuredHeight() - (int) imeBottomInset,
            getMeasuredWidth(),
            Math.max(getMeasuredHeight(), getMeasuredHeight() - (int) imeBottomInset + dp(INPUT_KEYBOARD_RADIUS * 2))
        );

        computeIslandRect(tmpRect);

        blurredBackgroundDrawable.setBounds(tmpRect);
        boolean splitBackground = false;
        if (pullHintVisible) {
            blurredBackgroundDrawable.draw(canvas);
        } else if (drawInputBackground) {
            // The channel layout already draws this pill. Leaving the generic island behind it
            // makes a second, stationary glass surface visible when the pill is stretched.
            final float channelAlpha = getChannelControlsAlpha();
            splitBackground = channelAlpha < 1f && drawGlassgramSegments(canvas, tmpRect);
            if (channelAlpha < 1f && !splitBackground) {
                if (channelAlpha <= 0f) {
                    blurredBackgroundDrawable.draw(canvas);
                } else {
                    // Preserve the background crossfade when switching between composer and channel controls.
                    final int alpha = blurredBackgroundDrawable.getAlpha();
                    blurredBackgroundDrawable.setAlpha(Math.round(alpha * (1f - channelAlpha)));
                    blurredBackgroundDrawable.draw(canvas);
                    blurredBackgroundDrawable.setAlpha(alpha);
                }
            }
        } else if (glassgramMorphing && getChannelControlsAlpha() < 1f) {
            drawGlassgramSegments(canvas, tmpRect, true);
        }
        if (dictationDrawer != null && drawInputBackground) { // [DICTATION] glow above the island's glass, under its content
            dictationDrawer.draw(canvas, blurredBackgroundDrawable.getPaddedBounds());
        }
        if (voiceRimDrawer != null && drawInputBackground && !pullHintVisible) {
            // The generic island spans the whole composer. In split mode only the field
            // is the recording island; never light the empty space or the other pieces.
            if (splitBackground) {
                final float left = glassgramSegments[SEGMENT_FIELD * 2];
                final float right = glassgramSegments[SEGMENT_FIELD * 2 + 1];
                if (left >= 0 && right - left >= dp(8)) {
                    final BlurredBackgroundDrawable field = glassgramSegmentDrawables[SEGMENT_FIELD];
                    if (field != null) voiceRimDrawer.draw(canvas, field.getPaddedBounds());
                }
            } else if (getChannelControlsAlpha() <= 0f) {
                voiceRimDrawer.draw(canvas, blurredBackgroundDrawable.getPaddedBounds());
            }
        }
        if (aiGlowDrawer != null && drawInputBackground) { // [AI-ALWAYS]
            aiGlowDrawer.draw(canvas, blurredBackgroundDrawable.getPaddedBounds());
        }

        if (needDrawInAppKeyboard) {
            underKeyboardBackgroundDrawable.draw(canvas);
        }

        super.dispatchDraw(canvas);
    }

    @Override
    protected boolean drawChild(@NonNull Canvas canvas, View child, long drawingTime) {
        final boolean needClip = child == inAppKeyboardBubbleContainer;
        if (needClip) {
            canvas.save();
            canvas.clipPath(underKeyboardBackgroundDrawable.getPath());
        }

        final boolean result = super.drawChild(canvas, child, drawingTime);
        if (needClip) {
            canvas.restore();
        }

        return result;
    }





    private BlurredBackgroundWithFadeDrawable backgroundWithFadeDrawable;

    public void setBackgroundWithFadeDrawable(BlurredBackgroundWithFadeDrawable backgroundWithFadeDrawable) {
        this.backgroundWithFadeDrawable = backgroundWithFadeDrawable;
    }

    private float blurredBottomHeight;
    public void setBlurredBottomHeight(float height) {
        if (blurredBottomHeight != height) {
            blurredBottomHeight = height;
            checkDrawableBounds();
        }
    }

    private float bubbleInputTranlationY;
    public void setInputBubbleTranslationY(float translationY) {
        if (bubbleInputTranlationY != translationY) {
            bubbleInputTranlationY = translationY;
            invalidate();
        }
    }

    private int inputBubbleBaseAlpha = 255;
    private float inputBubbleExtraAlpha = 1f;

    /** Extra multiplier for the input island (New Voice preview splits it into separate islands). */
    public void setInputBubbleExtraAlpha(float extraAlpha) {
        if (inputBubbleExtraAlpha != extraAlpha) {
            inputBubbleExtraAlpha = extraAlpha;
            if (blurredBackgroundDrawable != null) {
                blurredBackgroundDrawable.setAlpha((int) (inputBubbleBaseAlpha * inputBubbleExtraAlpha));
            }
            invalidate();
        }
    }

    public void setInputBubbleAlpha(int alpha) {
        if (inputBubbleBaseAlpha == alpha) {
            return;
        }
        inputBubbleBaseAlpha = alpha;
        glassgramSegmentsAlpha = alpha;
        if (blurredBackgroundDrawable != null) {
            blurredBackgroundDrawable.setAlpha((int) (alpha * inputBubbleExtraAlpha));
        }

    }

    private void checkDrawableBounds() {
        if (backgroundWithFadeDrawable == null) {
            return;
        }

        final int oldBound = backgroundWithFadeDrawable.getBounds().top;
        final int newBound = getMeasuredHeight() - Math.round(blurredBottomHeight);

        if (oldBound != newBound) {
            backgroundWithFadeDrawable.setBounds(0, newBound, getMeasuredWidth(), getMeasuredHeight());
            fadeView.invalidate(0, Math.max(0, Math.min(oldBound, newBound)), getMeasuredWidth(), getMeasuredHeight());
            invalidate(0, Math.max(0, Math.min(oldBound, newBound)), getMeasuredWidth(), getMeasuredHeight());
        }
    }


    private boolean captured;

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        final int action = event.getAction();

        if (action == MotionEvent.ACTION_DOWN) {
            final int x = (int) event.getX();
            final int y = (int) event.getY();

            captured = blurredBackgroundDrawable != null && blurredBackgroundDrawable.getAlpha() == 255 && blurredBackgroundDrawable.getBounds().contains(x, y)
                || underKeyboardBackgroundDrawable != null && underKeyboardBackgroundDrawable.getBounds().contains(x, y);

        }
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            captured = false;
        }

        return captured;
    }
}
