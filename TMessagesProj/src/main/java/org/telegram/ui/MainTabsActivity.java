package org.telegram.ui;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.AndroidUtilities.lerp;
import static org.telegram.messenger.LocaleController.getString;
import static org.telegram.ui.Components.Premium.LimitReachedBottomSheet.TYPE_ACCOUNTS;

import org.telegram.messenger.FileLog;
import android.animation.Animator;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.ShapeDrawable;
import android.os.Build;
import android.os.Bundle;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.TextPaint;
import android.text.style.ReplacementSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityEvent;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;
import androidx.core.graphics.ColorUtils;
import androidx.core.graphics.Insets;
import androidx.core.math.MathUtils;
import androidx.core.view.WindowInsetsCompat;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.GlassgramConfig;
import org.telegram.messenger.GlassgramUpdates;
import org.telegram.ui.Components.GlassgramUpdateButton;
import org.telegram.messenger.ContactsController;
import org.telegram.messenger.BuildConfig;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.Emoji;
import org.telegram.messenger.FileLoader;
import org.telegram.liquidglass.LiquidTabBarView;
import org.telegram.messenger.LiteMode;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.MessagesStorage;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.SharedConfig;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.ActionBarMenuSubItem;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.INavigationLayout;
import org.telegram.ui.ActionBar.EdgeToEdgeSupportMode;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeDescription;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.Components.AnimatedEmojiDrawable;
import org.telegram.ui.Components.AvatarDrawable;
import org.telegram.ui.Components.BackupImageView;
import org.telegram.ui.Components.Bulletin;
import org.telegram.ui.Components.CubicBezierInterpolator;
import org.telegram.ui.Components.FolderDrawable;
import org.telegram.ui.Components.HintsController;
import org.telegram.ui.Components.ItemOptions;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.Premium.LimitReachedBottomSheet;
import org.telegram.ui.Components.blur3.BlurredBackgroundDrawableViewFactory;
import org.telegram.ui.Components.blur3.RenderNodeWithHash;
import org.telegram.ui.Components.blur3.capture.IBlur3Hash;
import org.telegram.ui.Components.blur3.drawable.BlurredBackgroundDrawable;
import org.telegram.ui.Components.blur3.drawable.color.impl.BlurredBackgroundProviderImpl;
import org.telegram.utils.glass.BaseFragmentSimpleGlass;
import org.telegram.utils.glass.GlassEngine;
import org.telegram.utils.glass.fade.GlassFadeBlurredDrawable;
import org.telegram.utils.glass.fade.GlassFadeDirection;
import org.telegram.utils.glass.GlassSettings;
import org.telegram.utils.glass.source.GlassSourceColor;
import org.telegram.utils.glass.source.GlassSourceRenderNode;
import org.telegram.ui.Components.chat.ViewPositionWatcher;
import org.telegram.ui.Components.glass.GlassTabView;
import org.telegram.ui.Stories.recorder.HintView2;
import org.telegram.ui.Wallet.WalletActivity;

import java.util.function.Function;
import java.util.ArrayList;
import java.util.List;
import java.util.HashSet;
import java.util.Collections;

import me.vkryl.android.animator.BoolAnimator;
import me.vkryl.android.animator.FactorAnimator;
import org.telegram.ui.Components.GlassgramPreDraw;

public class MainTabsActivity extends ViewPagerActivity implements NotificationCenter.NotificationCenterDelegate, FactorAnimator.Target {

    private static final int INDEX_CHATS = 0;
    private static final int INDEX_NEWS = 1;
    private static final int INDEX_CONTACTS = 2;
    private static final int INDEX_SETTINGS = 3;
    private static final int INDEX_CALLS = 4;
    private static final int INDEX_PROFILE = 5;

    private final int[] capsuleTabs = configuredTabs();
    // Keep a single account switcher when Profile and Settings are both visible.
    private final int accountTabIndex = positionOf(INDEX_PROFILE) >= 0 ? INDEX_PROFILE : INDEX_SETTINGS;

    private static int[] configuredTabs() {
        final int[] tabs = GlassgramConfig.mainTabs();
        final int[] indices = {INDEX_CHATS, INDEX_CONTACTS, INDEX_SETTINGS, INDEX_CALLS, INDEX_PROFILE, INDEX_NEWS};
        for (int i = 0; i < tabs.length; i++) {
            tabs[i] = indices[tabs[i]];
        }
        return tabs;
    }
    // glassGram: the tab (INDEX_*) to open on instead of chats, for a capsule made anew under the settings
    private int openTab = -1;

    /**
     * glassGram: puts a new capsule with the tabs now chosen in place of the one under the pages
     * above it, open on the tab that was open, so the change shows on going back. False when there
     * is none to replace: on tablets it is on screen, and the change waits for a restart.
     */
    public static boolean rebuildUnder(INavigationLayout layout) {
        if (layout == null || AndroidUtilities.isTablet()) {
            return false;
        }
        final List<BaseFragment> stack = layout.getFragmentStack();
        for (int i = 0; i < stack.size() - 1; i++) {
            if (!(stack.get(i) instanceof MainTabsActivity)) {
                continue;
            }
            final MainTabsActivity old = (MainTabsActivity) stack.get(i);
            final MainTabsActivity fresh = new MainTabsActivity();
            fresh.openTab = old.viewPager != null ? old.tabAt(old.viewPager.getCurrentPosition()) : old.openTab;
            if (!layout.addFragmentToStack(fresh, i)) {
                return false;
            }
            layout.removeFragmentFromStack(old, true);
            return true;
        }
        return false;
    }

    /** The tab (INDEX_*) at a page of the pager, -1 for none. */
    private int tabAt(int position) {
        return position >= 0 && position < capsuleTabs.length ? capsuleTabs[position] : -1;
    }

    /** The page of a tab (INDEX_*) in the pager, -1 when the tab is not in the capsule. */
    private int positionOf(int index) {
        for (int i = 0; i < capsuleTabs.length; i++) {
            if (capsuleTabs[i] == index) {
                return i;
            }
        }
        return -1;
    }

    private static final int ANIMATOR_ID_TABS_VISIBLE = 0;
    private final BoolAnimator animatorTabsVisible = new BoolAnimator(ANIMATOR_ID_TABS_VISIBLE,
        this, CubicBezierInterpolator.EASE_OUT_QUINT, 380, true);


    private IUpdateLayout updateLayout;

    private UpdateLayoutWrapper updateLayoutWrapper;
    private GlassgramUpdateButton glassgramUpdateButton;
    private FrameLayout tabsViewWrapper;
    private MainTabsLayout tabsView;
    private BlurredBackgroundDrawable tabsViewBackground;
    private View fadeView;
    private GlassFadeBlurredDrawable tabsFadeDrawable;

    public MainTabsActivity() {
        super();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            iBlur3SourceTabGlass = createTabSource(fragment -> ((TabFragmentDelegate) fragment).getGlassSource(), true);
            iBlur3SourceTabFrosted = createTabSource(fragment -> ((TabFragmentDelegate) fragment).getFrostedGlassSource(), true);
            tabsScrollBlurSource = createTabSource(BaseFragment::getScrollBlurSource, false);
        } else {
            iBlur3SourceTabGlass = null;
            iBlur3SourceTabFrosted = null;
            tabsScrollBlurSource = null;
        }

        iBlur3SourceColor = new GlassSourceColor();

        Bulletin.Delegate delegate = new Bulletin.Delegate() {
            @Override
            public int getBottomOffset(int tag) {
                return navigationBarHeight + dp(DialogsActivity.MAIN_TABS_HEIGHT + DialogsActivity.MAIN_TABS_MARGIN) + GlassgramUpdates.getBarInset();
            }
        };

        Bulletin.addDelegate(this, delegate);
        Bulletin.addDelegate(contentView, delegate);
    }

    /** The pages under the tabs: an intermediate node over one or two of them, their glass or their frosted glass. */
    @RequiresApi(api = Build.VERSION_CODES.S)
    private GlassSourceRenderNode createTabSource(Function<BaseFragment, GlassSourceRenderNode> pageSourceProvider,
                                                boolean fillBackground) {
        final GlassSourceRenderNode source = new GlassSourceRenderNode(null);
        source.setupRenderer(new RenderNodeWithHash.Renderer() {
            @Override
            public void renderNodeCalculateHash(IBlur3Hash hash) {
                hash.add(getThemedColor(Theme.key_windowBackgroundWhite));
                hash.add(SharedConfig.chatBlurEnabled());

                for (int a = 0, N = fragmentsArr.size(); a < N; a++) {
                    final FragmentState state = fragmentsArr.valueAt(a);
                    final BaseFragment fragment = state.fragment;
                    if (fragment.fragmentView == null) {
                        continue;
                    }
                    if (!ViewPositionWatcher.computeRectInParent(fragment.fragmentView, contentView, fragmentPosition)) {
                        continue;
                    }
                    if (fragmentPosition.right <= 0 || fragmentPosition.left >= fragmentView.getMeasuredWidth()) {
                        continue;
                    }

                    if (fragment instanceof TabFragmentDelegate) {
                        final GlassSourceRenderNode pageSource = pageSourceProvider.apply(fragment);
                        if (pageSource != null) {
                            hash.addF(fragmentPosition.left);
                            hash.addF(fragmentPosition.top);
                            hash.addF(fragmentPosition.right);
                            hash.addF(fragmentPosition.bottom);
                            hash.add(fragment.getClassGuid());
                        }
                    }
                }
            }

            @Override
            public void renderNodeUpdateDisplayList(Canvas canvas) {
                if (fillBackground) {
                    canvas.drawColor(getThemedColor(Theme.key_windowBackgroundWhite));
                }

                for (int a = 0, N = fragmentsArr.size(); a < N; a++) {
                    final FragmentState state = fragmentsArr.valueAt(a);
                    final BaseFragment fragment = state.fragment;
                    if (fragment.fragmentView == null) {
                        continue;
                    }
                    if (!ViewPositionWatcher.computeRectInParent(fragment.fragmentView, contentView, fragmentPosition)) {
                        continue;
                    }
                    if (fragmentPosition.right <= 0 || fragmentPosition.left >= fragmentView.getMeasuredWidth()) {
                        continue;
                    }

                    if (fragment instanceof TabFragmentDelegate) {
                        final GlassSourceRenderNode pageSource = pageSourceProvider.apply(fragment);
                        if (pageSource != null) {
                            canvas.save();
                            canvas.clipRect(fragmentPosition);
                            canvas.translate(fragmentPosition.left, fragmentPosition.top);
                            pageSource.draw(canvas, 0, 0, fragment.fragmentView.getWidth(), fragment.fragmentView.getHeight());
                            canvas.restore();
                        }
                    }
                }
            }
        });
        return source;
    }

    @Override
    protected FrameLayout createContentView(Context context) {
        return new FrameLayout(context) {
            @Override
            public boolean dispatchTouchEvent(MotionEvent ev) {
                // the glass touched (pressed, dragged) shakes its snow off (GlassgramWinter)
                if (winterSnow != null) {
                    winterSnow.touchAt(ev.getX() - winterSnow.getX(), ev.getY() - winterSnow.getY(), ev.getActionMasked());
                }
                return super.dispatchTouchEvent(ev);
            }

            @Override
            protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
                super.onLayout(changed, left, top, right, bottom);
                checkUi_tabsPosition();
                checkUi_fadeView();
                blur3_updateFragmentsGlass();
            }

            @Override
            protected void dispatchDraw(@NonNull Canvas canvas) {
                final int color = getEstBackgroundColor();
                if (insetLeft != 0) {
                    canvas.drawRect(0, 0, insetLeft, getHeight(), Theme.fillingPaint(color));
                }
                if (insetRight != 0) {
                    canvas.drawRect(getWidth() - insetRight, 0, getWidth(), getHeight(), Theme.fillingPaint(color));
                }

                super.dispatchDraw(canvas);
                blur3_invalidateBlur();
                blur3_updateFadeColors();
            }
        };
    }

    private int getEstBackgroundColor() {
        return ColorUtils.blendARGB(
                getThemedColor(Theme.key_windowBackgroundGray),
                getThemedColor(Theme.key_windowBackgroundWhite),
                viewPager != null ? viewPager.getPositionVisibility(positionOf(INDEX_CHATS)) : 1);
    }

    /** The fade over the content behind the tabs; a menu's item lifted out of the content passes under it too. */
    private static class FadeView extends View implements ItemOptions.ScrimOverlay {
        FadeView(Context context) {
            super(context);
        }
    }

    private boolean tabletLayout;
    public void updateLayout() {
//        if (tabletLayout == AndroidUtilities.isTablet()) return;
//        tabletLayout = AndroidUtilities.isTablet();
//
//        final boolean isUpdateLayoutVisible = updateLayoutWrapper.isUpdateLayoutVisible();
//        final int updateLayoutHeight = isUpdateLayoutVisible ? dp(UpdateLayoutWrapper.HEIGHT) : 0;
//        int bottomMargin = isUpdateLayoutVisible ? (navigationBarHeight + updateLayoutHeight) : 0;
//        if (tabletLayout) {
//            bottomMargin = Math.max(bottomMargin, navigationBarHeight + dp(DialogsActivity.MAIN_TABS_HEIGHT_WITH_MARGINS));
//        }
//        final FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT, Gravity.FILL);
//        if (tabletLayout) {
//            lp.leftMargin = dp(6);
//            lp.rightMargin = dp(6);
//            lp.topMargin = dp(6);
//        }
//        lp.bottomMargin = bottomMargin;
//
//        viewPager.setLayoutParams(lp);
//        viewPager.setTabletLayout(tabletLayout);
//        checkUi_fadeView();
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        updateLayout();
    }

    @Override
    public void onResume() {
        super.onResume();
        checkUi_liquidTabsOptions();
        glassgramWatchTabLists();
        refreshGlassgramUpdateBar();
        blur3_updateColors();
        blur3_onFragmentGlassCaptured();
        checkContactsTabBadge();
        checkUnreadCount(true);

        showAccountChangeHint();
        checkWinterSnow();
        if (winterSnow != null) {
            winterSnow.setRunning(true);
        }
        AndroidUtilities.cancelRunOnUIThread(winterGreeting);
        AndroidUtilities.runOnUIThread(winterGreeting, 900);
    }

    /* glassGram: the winter look (GlassgramWinter): snow over the tabs, settling on the glass */

    private org.telegram.ui.Components.GlassgramSnowView winterSnow;
    private final int[] winterSnowLocation = new int[2], winterViewLocation = new int[2];
    private final android.graphics.RectF[] winterHeaderPieces = {new android.graphics.RectF(), new android.graphics.RectF(),
            new android.graphics.RectF(), new android.graphics.RectF(), new android.graphics.RectF(), new android.graphics.RectF()};
    private final int[] winterHeaderTints = new int[6];

    private void checkWinterSnow() {
        final boolean want = contentView != null && org.telegram.messenger.GlassgramWinter.showSnow();
        if (winterSnow != null && winterSnow.getParent() != contentView) {
            // the views were made again (the app's start, a theme): the snow goes into the new ones
            winterSnow.setRunning(false);
            AndroidUtilities.removeFromParent(winterSnow);
            winterSnow = null;
        }
        if (want && winterSnow == null) {
            winterSnow = new org.telegram.ui.Components.GlassgramSnowView(contentView.getContext());
            winterSnow.setSurfaces(this::collectWinterSurfaces);
            // over the pages and the tab bar, under the bar of an update
            final int index = updateLayoutWrapper != null ? contentView.indexOfChild(updateLayoutWrapper) : -1;
            contentView.addView(winterSnow, index >= 0 ? index : contentView.getChildCount(), LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
            winterSnow.setRunning(!isPaused());
        } else if (!want && winterSnow != null) {
            winterSnow.setRunning(false);
            AndroidUtilities.removeFromParent(winterSnow);
            winterSnow = null;
        }
    }

    /** The glass the snow settles on: the tab bar's capsule, the buttons of the header of the tab shown and a profile's own. */
    private int collectWinterSurfaces(android.graphics.RectF[] out, float[] radii) {
        // A preview blurs the tabs underneath, but their buttons still report isShown().
        if (parentLayout != null && (parentLayout.isInPreviewMode() || parentLayout.isPreviewOpenAnimationInProgress())) {
            return 0;
        }
        int count = 0;
        winterSnow.getLocationInWindow(winterSnowLocation);
        final View bar = liquidTabs != null ? liquidTabs : tabsView;
        if (bar != null && bar.isShown() && bar.getAlpha() > .5f && tabsViewWrapper != null && tabsViewWrapper.getAlpha() > .5f) {
            if (liquidTabs != null) {
                count = liquidTabs.collectSnowSurfaces(out, radii, count, winterSnowLocation[0], winterSnowLocation[1]);
            } else {
                // Non-liquid fallback still draws a single capsule.
                bar.getLocationInWindow(winterViewLocation);
                final float inset = dp(DialogsActivity.MAIN_TABS_MARGIN);
                final float left = winterViewLocation[0] - winterSnowLocation[0] + inset, top = winterViewLocation[1] - winterSnowLocation[1] + inset;
                out[count].set(left, top, left + bar.getWidth() - inset * 2, top + bar.getHeight() - inset * 2);
                radii[count] = out[count].height() / 2f;
                count++;
            }
        }
        final BaseFragment page = getCurrentVisibleFragment();
        final ActionBar header = page != null ? page.getActionBar() : null;
        if (header != null && header.isShown() && header.getAlpha() > .5f) {
            final int pieces = header.getGlassgramSnowPieces(winterHeaderPieces, winterHeaderTints);
            header.getLocationInWindow(winterViewLocation);
            for (int i = 0; i < pieces && count < out.length; i++) {
                out[count].set(winterHeaderPieces[i]);
                out[count].offset(winterViewLocation[0] - winterSnowLocation[0], winterViewLocation[1] - winterSnowLocation[1]);
                radii[count] = Math.min(out[count].width(), out[count].height()) / 2f;
                count++;
            }
        }
        // a profile's and the settings' own header (QR, the menu), and a profile's round buttons and pills
        final org.telegram.ui.ActionBar.SimpleActionBar simple = page != null ? page.getSimpleActionBar() : null;
        if (simple != null && simple.isShown() && simple.getAlpha() > .5f && count < out.length) {
            simple.getLocationInWindow(winterViewLocation);
            count = simple.getGlassgramSnowPieces(out, radii, count,
                    winterViewLocation[0] - winterSnowLocation[0], winterViewLocation[1] - winterSnowLocation[1]);
        }
        if (page instanceof ProfileActivity && count < out.length) {
            count = ((ProfileActivity) page).getGlassgramSnowPieces(out, radii, count, winterSnowLocation);
        }
        return count;
    }

    /** On the first open of the new year, confetti and a greeting; else, once each, the winter icon and the winter decorations offered. */
    private final Runnable winterGreeting = () -> {
        if (isPaused() || getParentActivity() == null || !isLastFragment() || getVisibleDialog() != null) {
            return;
        }
        if (org.telegram.messenger.GlassgramWinter.isGreetingDue()) {
            GlassgramWinterUi.showNewYear(this, contentView);
        } else if (org.telegram.messenger.GlassgramWinter.isActive() && !org.telegram.messenger.GlassgramWinter.wasIconOffered()) {
            GlassgramWinterUi.offerIcon(this);
        } else if (org.telegram.messenger.GlassgramWinter.isActive() && !org.telegram.messenger.GlassgramWinter.wasDecorOffered()) {
            // on another open, not over the icon's offer
            GlassgramWinterUi.offerDecor(this);
        }
    };

    private void checkContactsTabBadge() {
        if (tabsView == null || positionOf(INDEX_CONTACTS) < 0) {
            return;
        }
        final boolean hasPermission = ContactsController.hasContactsPermission();
        if (hasPermission) {
            MessagesController.getGlobalNotificationsSettings().edit().putBoolean("askAboutContacts2", true).apply();
        }
        if (UserConfig.getInstance(currentAccount).syncContacts && !hasPermission && MessagesController.getGlobalNotificationsSettings().getBoolean("askAboutContacts2", true)) {
            tabs[INDEX_CONTACTS].setCounter("!", true, true);
        } else {
            tabs[INDEX_CONTACTS].setCounter(null, true, true);
        }
    }

    @Override
    public void onPause() {
        super.onPause();
        if (accountSwitchHint != null) {
            accountSwitchHint.hide();
        }
        if (winterSnow != null) {
            winterSnow.setRunning(false);
        }
        AndroidUtilities.cancelRunOnUIThread(winterGreeting);
    }

    @Override
    public View createView(Context context) {
        super.createView(context);
        // only the first view opens on it: going back still leads to chats
        openTab = -1;
        tabletLayout = false;

        tabsView = new MainTabsLayout(context, resourceProvider);
        tabsView.setClipChildren(false);
        tabsView.setPadding(dp(DialogsActivity.MAIN_TABS_MARGIN + 4), dp(DialogsActivity.MAIN_TABS_MARGIN + 4), dp(DialogsActivity.MAIN_TABS_MARGIN + 4), dp(DialogsActivity.MAIN_TABS_MARGIN + 4));
        tabsView.setMaxWidth(dp(328 + DialogsActivity.MAIN_TABS_MARGIN * 2));

        tabs = new GlassTabView[INDEX_PROFILE + 1];
        tabs[INDEX_CHATS] = GlassTabView.createMainTab(context, resourceProvider, GlassTabView.TabAnimation.CHATS, R.string.MainTabsChats);
        tabs[INDEX_NEWS] = GlassTabView.createMainTab(context, resourceProvider, GlassTabView.TabAnimation.NEWS, R.string.NewsTitle);
        tabs[INDEX_CONTACTS] = GlassTabView.createMainTab(context, resourceProvider, GlassTabView.TabAnimation.CONTACTS, R.string.MainTabsContacts);
        tabs[INDEX_SETTINGS] = accountTabIndex == INDEX_SETTINGS
                ? GlassTabView.createAvatar(context, resourceProvider, currentAccount, R.string.Settings)
                : GlassTabView.createMainTab(context, resourceProvider, GlassTabView.TabAnimation.SETTINGS, R.string.Settings);
        tabs[INDEX_CALLS] = GlassTabView.createMainTab(context, resourceProvider, GlassTabView.TabAnimation.CALLS, R.string.MainTabsCalls);
        tabs[INDEX_PROFILE] = GlassTabView.createAvatar(context, resourceProvider, currentAccount, R.string.MainTabsProfile);
        tabs[INDEX_CHATS].setOnLongClickListener(this::openFoldersSelector);
        tabs[INDEX_NEWS].setOnLongClickListener(this::openNewsSettings);
        tabs[INDEX_CONTACTS].setOnLongClickListener(this::openContactsSelector);
        tabs[INDEX_CALLS].setOnLongClickListener(this::openCallsSelector);
        tabs[accountTabIndex].setOnLongClickListener(this::openAccountSelector);

        tabsView.addTabToIgnoreClick(tabs[INDEX_CHATS]);
        tabsView.addTabToIgnoreClick(tabs[INDEX_NEWS]);
        tabsView.addTabToIgnoreClick(tabs[INDEX_CONTACTS]);
        tabsView.addTabToIgnoreClick(tabs[INDEX_CALLS]);
        tabsView.addTabToIgnoreClick(tabs[accountTabIndex]);

        for (int i = 0; i < capsuleTabs.length; i++) {
            final int position = i;
            final GlassTabView tab = tabs[capsuleTabs[position]];

            tab.setOnClickListener(v -> {
                if (viewPager.isManualScrolling() || viewPager.isTouch()) {
                    return;
                }

                if (viewPager.getCurrentPosition() == position) {
                    final BaseFragment fragment = getCurrentVisibleFragment();
                    if (fragment instanceof MainTabsActivity.TabFragmentDelegate) {
                        ((MainTabsActivity.TabFragmentDelegate) fragment).onParentScrollToTop();
                    }
                    return;
                }

                if (org.telegram.messenger.GlassgramConfig.iosTransitions) {
                    tabsView.slideSelectorTo(v);
                }
                selectTab(position, true);
                viewPager.scrollToPosition(position);
            });

            tabsView.addView(tab);
            tabsView.setViewVisible(tab, true, false);
        }

        selectTab(viewPager.getCurrentPosition(), false);

        iBlur3SourceColor.setColor(getThemedColor(Theme.key_windowBackgroundWhite));

        final ViewPositionWatcher viewPositionWatcher = new ViewPositionWatcher(contentView);

        if (!useLiquidTabs()) {
            BlurredBackgroundDrawableViewFactory iBlur3FactoryGlass = new BlurredBackgroundDrawableViewFactory(
                iBlur3SourceTabGlass != null ? iBlur3SourceTabGlass : iBlur3SourceColor,
                iBlur3SourceTabFrosted != null ? iBlur3SourceTabFrosted : iBlur3SourceColor,
                iBlur3SourceColor);
            iBlur3FactoryGlass.setSourceRootView(viewPositionWatcher, contentView);
            iBlur3FactoryGlass.setLiquidGlassEffectAllowed(true);

            tabsViewBackground = iBlur3FactoryGlass.create(tabsView, BlurredBackgroundProviderImpl.mainTabs(resourceProvider));
            tabsViewBackground.setRadius(dp(DialogsActivity.MAIN_TABS_HEIGHT / 2f));
            tabsViewBackground.setPadding(dp(DialogsActivity.MAIN_TABS_MARGIN - 0.334f));
            tabsView.setBackground(tabsViewBackground);
        }

        fadeView = new FadeView(context);
        tabsFadeDrawable = BaseFragmentSimpleGlass.createScrollBlurDrawable(
                tabsScrollBlurSource, GlassFadeDirection.BOTTOM, dp(78), iBlur3SourceColor, dp(60));
        tabsFadeDrawable.setMaskAlpha(192);
        tabsFadeDrawable.setInefficientRenderPathsAllowed(true);
        fadeView.setBackground(tabsFadeDrawable);
        glassEngine.registerDrawable(fadeView, tabsFadeDrawable);

        contentView.addView(fadeView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 0, Gravity.BOTTOM));

        tabsViewWrapper = new FrameLayout(context);
        tabsViewWrapper.setOnClickListener(v -> {});
        tabsViewWrapper.addView(tabsView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, DialogsActivity.MAIN_TABS_HEIGHT_WITH_MARGINS, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL));
        tabsViewWrapper.setClipToPadding(false);
        tabsViewWrapper.setClipChildren(false);
        contentView.addView(tabsViewWrapper, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.BOTTOM));

        if (useLiquidTabs()) {
            createLiquidTabs(context);
            tabsViewWrapper.addView(liquidTabs, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, DialogsActivity.MAIN_TABS_HEIGHT_WITH_MARGINS, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL));
        }

        // glassGram's stable release updater: a separate Kyant capsule above the tabs.
        glassgramUpdateButton = null;
        if (!GlassgramConfig.STORE_BUILD) {
            final BlurredBackgroundDrawableViewFactory updateGlassFactory = new BlurredBackgroundDrawableViewFactory(
                    iBlur3SourceTabGlass != null ? iBlur3SourceTabGlass : iBlur3SourceColor,
                    iBlur3SourceTabFrosted != null ? iBlur3SourceTabFrosted : iBlur3SourceColor,
                    iBlur3SourceColor);
            updateGlassFactory.setSourceRootView(viewPositionWatcher, contentView);
            updateGlassFactory.setLiquidGlassEffectAllowed(true);
            glassgramUpdateButton = new GlassgramUpdateButton(context, updateGlassFactory,
                    BlurredBackgroundProviderImpl.mainTabs(resourceProvider));
            updateGlassgramButtonColors();
            glassgramUpdateButton.setOnClickListener(v -> GlassgramUpdates.onBarClick(getParentActivity()));
            tabsViewWrapper.addView(glassgramUpdateButton, LayoutHelper.createFrame(
                    LayoutHelper.MATCH_PARENT, GlassgramUpdates.BAR_HEIGHT_DP,
                    Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL,
                    DialogsActivity.MAIN_TABS_MARGIN, 0, DialogsActivity.MAIN_TABS_MARGIN,
                    DialogsActivity.MAIN_TABS_HEIGHT_WITH_MARGINS));
        }

        updateLayoutWrapper = new UpdateLayoutWrapper(context);
        contentView.addView(updateLayoutWrapper, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.BOTTOM));

        updateLayout = ApplicationLoader.applicationLoaderInstance.takeUpdateLayout(getParentActivity(), updateLayoutWrapper);
        if (updateLayout != null) {
            updateLayout.updateAppUpdateViews(currentAccount, false);
        }

        refreshGlassgramUpdateBar();
        updateLayout();
        checkUnreadCount(false);
        checkWinterSnow();
        return contentView;
    }

    private void checkUnreadCount(boolean animated) {
        if (tabsView == null) {
            return;
        }

        final int unreadCount = MessagesStorage.getInstance(currentAccount).getMainUnreadCount();
        if (unreadCount > 0) {
            final String unreadCountFmt = LocaleController.formatNumber(unreadCount, ',');
            tabs[INDEX_CHATS].setCounter(unreadCountFmt, false, animated);
        } else {
            tabs[INDEX_CHATS].setCounter(null, false, animated);
        }
    }

    public boolean openContactsSelector(View anchor) {
        if (getContext() == null || getParentActivity() == null) return false;
        final ItemOptions o = ItemOptions.makeOptions(this, anchor);
        o.add(R.drawable.msg_contact_add, getString(R.string.NewContact), () -> {
            new NewContactBottomSheet(this, getContext()).show();
        });
        o.add(R.drawable.msg_calls, getString(R.string.VoipChatRecentCalls), () -> {
            Bundle args = new Bundle();
            args.putBoolean("needFinishFragment", false);
            presentFragment(new CallLogActivity(args));
        });
        o.setBlurAsync();
        o.translate(0, -dp(4));
        o.setGravity(Gravity.LEFT);
        final ShapeDrawable bg = Theme.createRoundRectDrawable(dp(28), getThemedColor(Theme.key_windowBackgroundWhite));
        bg.getPaint().setShadowLayer(dp(6), 0, dp(1), Theme.multAlpha(0xFF000000, 0.15f));
        o.setScrimViewBackground(bg);
        o.show();
        return true;
    }

    /** [NEWS-SETTINGS] A long press on News opens its settings, through the feed when it is open (it follows a change). */
    private boolean openNewsSettings(View anchor) {
        if (getContext() == null || getParentActivity() == null || positionOf(INDEX_NEWS) < 0) return false;
        anchor.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS, android.view.HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING);
        for (int a = 0, N = fragmentsArr.size(); a < N; a++) {
            final BaseFragment fragment = fragmentsArr.valueAt(a).fragment;
            if (fragment instanceof NewsActivity) {
                ((NewsActivity) fragment).openNewsSettings();
                return true;
            }
        }
        presentFragment(new NewsSettingsActivity(null));
        return true;
    }

    public boolean openCallsSelector(View anchor) {
        if (getContext() == null || getParentActivity() == null) return false;
        final ItemOptions o = ItemOptions.makeOptions(this, anchor);
        o.add(R.drawable.menu_call_create, getString(R.string.GroupCallCreate2), () -> CallLogActivity.openCreateCall(this));
        o.add(R.drawable.menu_add_tab_24, getString(R.string.GlassgramTabs),
            () -> presentFragment(new GlassgramSettingsActivity(GlassgramSettingsActivity.PAGE_TABS)));
        o.setBlurAsync();
        o.translate(0, -dp(4));
        final ShapeDrawable bg = Theme.createRoundRectDrawable(dp(28), getThemedColor(Theme.key_windowBackgroundWhite));
        bg.getPaint().setShadowLayer(dp(6), 0, dp(1), Theme.multAlpha(0xFF000000, 0.15f));
        o.setScrimViewBackground(bg);
        o.show();
        return true;
    }

    private Integer pendingFolderId;

    private boolean openFoldersSelector(View anchor) {
        if (getContext() == null || getParentActivity() == null) return false;
        final ArrayList<MessagesController.DialogFilter> filters = getMessagesController().getDialogFilters();
        if (filters == null || filters.size() <= 1) return false;

        final ItemOptions o = ItemOptions.makeOptions(this, anchor);
        for (int i = 0; i < filters.size(); i++) {
            final MessagesController.DialogFilter folder = filters.get(i);
            final ActionBarMenuSubItem folderItem = new ActionBarMenuSubItem(getParentActivity(), 2, false, false, getResourceProvider());
            folderItem.setPadding(dp(18), 0, dp(18), 0);
            CharSequence title = folder.isDefault() ? getString(R.string.FilterAllChats) : folder.name;
            title = Emoji.replaceEmoji(title, folderItem.getTextView().getPaint().getFontMetricsInt(), false);
            if (!folder.isDefault()) {
                title = MessageObject.replaceAnimatedEmoji(title, folder.entities, folderItem.getTextView().getPaint().getFontMetricsInt());
            }
            final int unreadCount = folder.isDefault()
                    ? MessagesStorage.getInstance(currentAccount).getMainUnreadCount()
                    : folder.unreadCount;
            if (unreadCount > 0) {
                final SpannableStringBuilder titleWithCounter = new SpannableStringBuilder(title);
                final int counterStart = titleWithCounter.length();
                titleWithCounter.append(String.valueOf(unreadCount));
                titleWithCounter.setSpan(
                        new FolderCounterSpan(unreadCount, hasUnmutedUnreadDialogs(folder)),
                        counterStart,
                        titleWithCounter.length(),
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                );
                title = titleWithCounter;
                folderItem.setContentDescription(
                        TextUtils.concat(
                                folder.isDefault() ? getString(R.string.FilterAllChats) : folder.name,
                                "\n",
                                LocaleController.formatPluralString("AccDescrUnreadCount", unreadCount)
                        )
                );
            }
            folderItem.setEmojiCacheType(folder.title_noanimate ? AnimatedEmojiDrawable.CACHE_TYPE_NOANIMATE_FOLDER : AnimatedEmojiDrawable.CACHE_TYPE_MESSAGES);
            final int color = getMessagesController().folderTags ? folder.color : -1;
            folderItem.setTextAndIcon(title, 0, new FolderDrawable(getContext(), R.drawable.msg_folders, color));
            folderItem.getTextView().setEmojiColor(getThemedColor(Theme.key_featuredStickers_addButton));
            folderItem.setMinimumWidth(160);
            folderItem.setOnClickListener(e -> {
                o.dismiss();
                openFolder(folder.id);
            });
            o.addView(folderItem, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        }
        o.translate(-dp(8), -dp(4));
        o.setMaxHeight(dp(400));
        final ShapeDrawable bg = Theme.createRoundRectDrawable(dp(28), getThemedColor(Theme.key_windowBackgroundWhite));
        bg.getPaint().setShadowLayer(dp(6), 0, dp(1), Theme.multAlpha(0xFF000000, 0.15f));
        o.setScrimViewBackground(bg);
        o.setGravity(Gravity.LEFT);
        o.show();

        return true;
    }

    private boolean hasUnmutedUnreadDialogs(MessagesController.DialogFilter folder) {
        final MessagesController messagesController = getMessagesController();
        final ArrayList<TLRPC.Dialog> dialogs = folder.isDefault()
                ? messagesController.getDialogs(0)
                : messagesController.getAllDialogs();
        for (int i = 0; i < dialogs.size(); i++) {
            final TLRPC.Dialog dialog = dialogs.get(i);
            if (!(messagesController.getDialogUnreadCount(dialog) > 0 || dialog.unread_mark)
                    || messagesController.isDialogMuted(dialog.id, 0)) {
                continue;
            }
            if (!folder.isDefault()) {
                long dialogId = dialog.id;
                if (DialogObject.isEncryptedDialog(dialogId)) {
                    final TLRPC.EncryptedChat encryptedChat = messagesController.getEncryptedChat(DialogObject.getEncryptedChatId(dialogId));
                    if (encryptedChat != null) {
                        dialogId = encryptedChat.user_id;
                    }
                }
                if (!folder.includesDialog(getAccountInstance(), dialogId, dialog)) {
                    continue;
                }
            }
            return true;
        }
        return false;
    }

    private class FolderCounterSpan extends ReplacementSpan {

        private static final float HEIGHT_DP = 17.333f;
        private final String count;
        private final boolean hasUnmutedUnreadDialogs;
        private final TextPaint textPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final Paint backgroundPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float counterWidth;

        FolderCounterSpan(int count, boolean hasUnmutedUnreadDialogs) {
            this.count = String.valueOf(count);
            this.hasUnmutedUnreadDialogs = hasUnmutedUnreadDialogs;
            textPaint.setTextSize(AndroidUtilities.dpf2(11));
            textPaint.setTypeface(AndroidUtilities.bold());
            counterWidth = Math.max(dp(HEIGHT_DP - 10), textPaint.measureText(this.count)) + dp(10);
        }

        @Override
        public int getSize(@NonNull Paint paint, CharSequence text, int start, int end, @Nullable Paint.FontMetricsInt fm) {
            return (int) Math.ceil(dp(5) + counterWidth);
        }

        @Override
        public void draw(@NonNull Canvas canvas, CharSequence text, int start, int end, float x, int top, int y, int bottom, @NonNull Paint paint) {
            final float left = x + dp(5);
            final float centerY = (top + bottom) / 2f + dp(1);
            final float halfHeight = dp(HEIGHT_DP) / 2f;
            backgroundPaint.setColor(getThemedColor(
                hasUnmutedUnreadDialogs ?
                    Theme.key_featuredStickers_addButton :
                    Theme.key_chats_tabUnreadUnactiveBackground
            ));
            textPaint.setColor(getThemedColor(Theme.key_actionBarDefault));
            AndroidUtilities.rectTmp.set(left, centerY - halfHeight, left + counterWidth, centerY + halfHeight);
            canvas.drawRoundRect(AndroidUtilities.rectTmp, halfHeight, halfHeight, backgroundPaint);
            final Paint.FontMetrics fontMetrics = textPaint.getFontMetrics();
            final float baseline = centerY - (fontMetrics.ascent + fontMetrics.descent) / 2f;
            canvas.drawText(count, left + (counterWidth - textPaint.measureText(count)) / 2f, baseline, textPaint);
        }
    }

    private void openFolder(int folderId) {
        final int chats = positionOf(INDEX_CHATS);
        if (viewPager.getCurrentPosition() == chats && dialogsActivity != null) {
            dialogsActivity.scrollToFolder(folderId);
        } else {
            if (dialogsActivity == null) {
                prepareDialogsActivity(null);
            }
            pendingFolderId = folderId;
            selectTab(chats, true);
            viewPager.scrollToPosition(chats);
        }
    }

    private org.telegram.liquidglass.GlasmioChoiceMenu.Session accountSelectorSession;

    private android.graphics.drawable.Drawable accountMenuIcon(int resId) {
        final android.graphics.drawable.Drawable icon = getContext().getResources().getDrawable(resId).mutate();
        icon.setColorFilter(new android.graphics.PorterDuffColorFilter(
                getThemedColor(Theme.key_actionBarDefaultSubmenuItem), android.graphics.PorterDuff.Mode.SRC_IN));
        return icon;
    }

    private android.graphics.drawable.Drawable accountMenuAvatar(int account, TLRPC.User user) {
        final AvatarDrawable placeholder = new AvatarDrawable(user);
        android.graphics.Bitmap bitmap = null;
        final org.telegram.messenger.ImageLocation location = org.telegram.messenger.ImageLocation.getForUserOrChat(
                account, user, org.telegram.messenger.ImageLocation.TYPE_SMALL);
        if (location != null) {
            final android.graphics.drawable.BitmapDrawable cached = org.telegram.messenger.ImageLoader.getInstance()
                    .getImageFromMemory(location.location, null, "50_50");
            if (cached != null) bitmap = cached.getBitmap();
        }
        if (bitmap == null && user.photo != null && user.photo.strippedBitmap != null) {
            bitmap = user.photo.strippedBitmap.getBitmap();
        }
        if (bitmap == null || bitmap.isRecycled()) return placeholder;
        final androidx.core.graphics.drawable.RoundedBitmapDrawable avatar =
                androidx.core.graphics.drawable.RoundedBitmapDrawableFactory.create(getContext().getResources(), bitmap);
        avatar.setCircular(true);
        return avatar;
    }

    public boolean openAccountSelector(View button) {
        final ArrayList<Integer> accountNumbers = new ArrayList<>();

        accountNumbers.clear();
        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
            if (UserConfig.getInstance(a).isClientActivated()) {
                accountNumbers.add(a);
            }
        }
        Collections.sort(accountNumbers, (o1, o2) -> {
            long l1 = UserConfig.getInstance(o1).loginTime;
            long l2 = UserConfig.getInstance(o2).loginTime;
            if (l1 > l2) {
                return 1;
            } else if (l1 < l2) {
                return -1;
            }
            return 0;
        });

        if (accountSelectorSession != null) {
            accountSelectorSession.close();
            return true;
        }

        final Runnable addAccount = () -> {
            int freeAccounts = 0;
            Integer availableAccount = null;
            for (int a = UserConfig.MAX_ACCOUNT_COUNT - 1; a >= 0; a--) {
                if (!UserConfig.getInstance(a).isClientActivated()) {
                    freeAccounts++;
                    if (availableAccount == null) {
                        availableAccount = a;
                    }
                }
            }
            if (!UserConfig.hasPremiumOnAccounts()) {
                freeAccounts -= (UserConfig.MAX_ACCOUNT_COUNT - UserConfig.MAX_ACCOUNT_DEFAULT_COUNT);
            }
            if (freeAccounts > 0 && availableAccount != null) {
                presentFragment(new LoginActivity(availableAccount));
            } else if (!UserConfig.hasPremiumOnAccounts()) {
                showDialog(new LimitReachedBottomSheet(this, getContext(), TYPE_ACCOUNTS, currentAccount, null));
            }
        };

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && GlassgramConfig.glassPanels
                && GlassgramConfig.iosTransitions && getParentActivity() != null) {
            final ArrayList<org.telegram.liquidglass.GlasmioChoiceMenu.Entry> entries = new ArrayList<>();
            final boolean canAdd = UserConfig.getActivatedAccountsCount() < UserConfig.MAX_ACCOUNT_COUNT;
            if (canAdd) {
                entries.add(new org.telegram.liquidglass.GlasmioChoiceMenu.Entry(getString(R.string.AddAccount),
                        accountMenuIcon(R.drawable.msg_addbot), true, false, null, null, false, null, addAccount));
            }
            if (BuildConfig.DEBUG_PRIVATE_VERSION) {
                entries.add(new org.telegram.liquidglass.GlasmioChoiceMenu.Entry("Dump Canvas",
                        accountMenuIcon(R.drawable.menu_download_round), true, false, null, null, false, null,
                        () -> AndroidUtilities.runOnUIThread(this::dumpCanvas, 1000)));
                entries.add(new org.telegram.liquidglass.GlasmioChoiceMenu.Entry("Test",
                        accountMenuIcon(R.drawable.menu_feature_paid), true, false, null, null, false, null,
                        () -> presentFragment(new NestedRecyclerCoordinatorTestActivity())));
            }
            boolean separator = !entries.isEmpty();
            for (int account : accountNumbers) {
                final TLRPC.User user = UserConfig.getInstance(account).getCurrentUser();
                if (user == null) continue;
                entries.add(new org.telegram.liquidglass.GlasmioChoiceMenu.Entry(UserObject.getUserName(user),
                        accountMenuAvatar(account, user), true, false, currentAccount == account, null,
                        separator, null, () -> {
                            if (currentAccount != account && LaunchActivity.instance != null) {
                                LaunchActivity.instance.switchToAccount(account, true);
                            }
                        }));
                separator = false;
            }
            final org.telegram.liquidglass.GlasmioChoiceMenu.Entry[] menuEntries =
                    entries.toArray(new org.telegram.liquidglass.GlasmioChoiceMenu.Entry[0]);
            final Runnable closed = () -> accountSelectorSession = null;
            if (liquidTabs != null && useLiquidTabs()) {
                accountSelectorSession = liquidTabs.openNativeTabMenu(getParentActivity(), button, menuEntries,
                        Theme.isCurrentThemeDark(), getThemedColor(Theme.key_dialogButton), closed,
                        getString(R.string.GlasmioMenuOptions), getString(R.string.GlasmioMenuExpanded),
                        getString(R.string.GlasmioMenuCollapsed));
            }
            if (accountSelectorSession == null) {
                accountSelectorSession = org.telegram.liquidglass.GlasmioChoiceMenu.openTree(
                        getParentActivity(), button, menuEntries, Theme.isCurrentThemeDark(),
                        getThemedColor(Theme.key_dialogButton), closed, getString(R.string.GlasmioMenuOptions),
                        getString(R.string.GlasmioMenuExpanded), getString(R.string.GlasmioMenuCollapsed));
            }
            if (accountSelectorSession != null) {
                HintsController.Hint.AccountSwitchHint.doNotShowAgain();
                return true;
            }
        }

        ItemOptions o = ItemOptions.makeOptions(this, button);
        if (UserConfig.getActivatedAccountsCount() < UserConfig.MAX_ACCOUNT_COUNT) {
            o.add(R.drawable.msg_addbot, getString(R.string.AddAccount), addAccount);
        }

        if (BuildConfig.DEBUG_PRIVATE_VERSION) {
            o.add(R.drawable.menu_download_round, "Dump Canvas", () -> AndroidUtilities.runOnUIThread(this::dumpCanvas, 1000));
            o.add(R.drawable.menu_feature_paid, "Test", () -> presentFragment(new NestedRecyclerCoordinatorTestActivity()));
        }

        if (accountNumbers.size() > 0) {
            if (o.getItemsCount() > 0) o.addGap();
            for (int acc : accountNumbers) {
                final int account = acc;
                final View btn = accountView(acc, currentAccount == acc);
                btn.setOnClickListener(v -> {
                    if (currentAccount == account) return;
                    o.dismiss();
                    if (LaunchActivity.instance != null) {
                        LaunchActivity.instance.switchToAccount(account, true);
                    }
                });
                o.addView(btn, LayoutHelper.createLinear(230, 48));
            }
        }

        o.setBlurAsync();
        o.translate(0, -dp(4));
        final ShapeDrawable bg = Theme.createRoundRectDrawable(dp(28), getThemedColor(Theme.key_windowBackgroundWhite));
        bg.getPaint().setShadowLayer(dp(6), 0, dp(1), Theme.multAlpha(0xFF000000, 0.15f));
        o.setScrimViewBackground(bg);
        o.show();

        HintsController.Hint.AccountSwitchHint.doNotShowAgain();

        return true;
    }

    public LinearLayout accountView(int account, boolean selected) {
        final LinearLayout btn = new LinearLayout(getContext());
        btn.setOrientation(LinearLayout.HORIZONTAL);
        ThemeBind.selectorBackground(btn, Theme.createRadSelectorDrawable(getThemedColor(Theme.key_listSelector), 0, 0), null, ThemeBind.of(Theme.key_listSelector), getResourceProvider());

        final TLRPC.User user = UserConfig.getInstance(account).getCurrentUser();

        final AvatarDrawable avatarDrawable = new AvatarDrawable();
        avatarDrawable.setInfo(user);

        final FrameLayout avatarContainer = new FrameLayout(getContext()) {
            private final Paint selectedPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            @Override
            protected void dispatchDraw(@NonNull Canvas canvas) {
                if (selected) {
                    selectedPaint.setStyle(Paint.Style.STROKE);
                    selectedPaint.setStrokeWidth(dp(1.33f));
                    selectedPaint.setColor(getThemedColor(Theme.key_featuredStickers_addButton));
                    canvas.drawCircle(getWidth() / 2.0f, getHeight() / 2.0f, dp(16), selectedPaint);
                }
                super.dispatchDraw(canvas);
            }
        };
        btn.addView(avatarContainer, LayoutHelper.createLinear(34, 34, Gravity.CENTER_VERTICAL, 12, 0, 0, 0));

        final BackupImageView avatarView = new BackupImageView(getContext());
        if (selected) {
            avatarView.setScaleX(0.833f);
            avatarView.setScaleY(0.833f);
        }
        avatarView.setRoundRadius(dp(16));
        avatarView.getImageReceiver().setCurrentAccount(account);
        avatarView.setForUserOrChat(user, avatarDrawable);
        avatarContainer.addView(avatarView, LayoutHelper.createLinear(32, 32, Gravity.CENTER, 1, 1, 1, 1));

        final TextView textView = new TextView(getContext());
        textView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
        ThemeBind.textColor(textView, Theme.key_dialogTextBlack, getResourceProvider());
        textView.setText(UserObject.getUserName(user));
        textView.setMaxLines(2);
        textView.setEllipsize(TextUtils.TruncateAt.END);
        btn.addView(textView, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f, Gravity.CENTER_VERTICAL, 13, 0, 14, 0));

        return btn;
    }

    @Override
    protected void onViewPagerScrollEnd() {
        if (tabsView != null) {
            selectTab(viewPager.getCurrentPosition(), true);
            setGestureSelectedOverride(0, false);
        }
        blur3_invalidateBlur();

        if (viewPager != null) {
            final int currentPosition = viewPager.getCurrentPosition();
            final int profile = positionOf(INDEX_PROFILE);
            if (profile >= 0 && currentPosition != profile) {
                dropFragmentAtPosition(profile);
            }
            if (pendingFolderId != null && currentPosition == positionOf(INDEX_CHATS) && dialogsActivity != null) {
                dialogsActivity.scrollToFolder(pendingFolderId);
                pendingFolderId = null;
            }
        }
    }

    @Override
    protected void onViewPagerTabAnimationUpdate(boolean manual) {
        final boolean isDragByGesture = !manual;

        if (tabsView != null) {
            final float position = viewPager.getPositionAnimated();
            if (isDragByGesture) {
                setGestureSelectedOverride(position, true);
                final int index = Math.round(position);
                if (tabAt(index) != glassgramSelectedTab) selectTab(index, true);
            }
        }

        checkUi_fadeView();
        // dispatchDraw refreshes the tab backdrop after the pages have drawn.
        contentView.invalidate();
    }


    @Override
    protected int getFragmentsCount() {
        return capsuleTabs.length;
    }

    @Override
    protected int getStartPosition() {
        final int open = openTab >= 0 ? positionOf(openTab) : -1;
        return open >= 0 ? open : positionOf(INDEX_CHATS);
    }

    private DialogsActivity dialogsActivity;

    @Override
    public boolean onBackPressed(boolean invoked) {
        final boolean result = super.onBackPressed(invoked);
        if (result) {
            final int startPosition = getStartPosition();
            if (viewPager.getCurrentPosition() != startPosition) {
                if (invoked) {
                    viewPager.scrollToPosition(startPosition);
                }
                return false;
            }
        }
        return result;
    }

    public DialogsActivity prepareDialogsActivity(Bundle bundle) {
        if (bundle == null) {
            bundle = new Bundle();
        }

        bundle.putBoolean("hasMainTabs", true);
        dialogsActivity = new DialogsActivity(bundle);
        dialogsActivity.setMainTabsActivityController(new MainTabsActivityControllerImpl());
        putFragmentAtPosition(positionOf(INDEX_CHATS), dialogsActivity);
        return dialogsActivity;
    }

    @Override
    protected BaseFragment createBaseFragmentAt(int position) {
        final int tab = tabAt(position);
        if (tab == INDEX_NEWS) {
            return new NewsActivity();
        }
        if (tab == INDEX_CONTACTS) {
            Bundle args = new Bundle();
            args.putBoolean("needPhonebook", true);
            args.putBoolean("needFinishFragment", false);
            args.putBoolean("hasMainTabs", true);
            return new ContactsActivity(args);
        } else if (tab == INDEX_CALLS || tab == INDEX_SETTINGS) {
            if (tab == INDEX_CALLS) {
                Bundle args = new Bundle();
                args.putBoolean("needFinishFragment", false);
                args.putBoolean("hasMainTabs", true);
                return new CallLogActivity(args);
            }
            Bundle args = new Bundle();
            args.putBoolean("hasMainTabs", true);
            return new SettingsActivity(args);
        } else if (tab == INDEX_CHATS) {
            Bundle args = new Bundle();
            args.putBoolean("hasMainTabs", true);
            dialogsActivity = new DialogsActivity(args);
            dialogsActivity.setMainTabsActivityController(new MainTabsActivityControllerImpl());
            return dialogsActivity;
        } else if (tab == INDEX_PROFILE) {
            Bundle args = new Bundle();
            args.putLong("user_id", UserConfig.getInstance(currentAccount).getClientUserId());
            args.putBoolean("my_profile", true);
            // args.putBoolean("expandPhoto", true);
            args.putBoolean("hasMainTabs", true);
            return new ProfileActivity(args);
        }
        return null;
    }

    /** [NEWS-PREVIEW] A tab (News) hides the tab bar while its preview stands over the blurred screen. */
    public void setTabsVisibleByTab(boolean visible) {
        animatorTabsVisible.setValue(visible, true);
    }

    public DialogsActivity getDialogsActivity() {
        return dialogsActivity;
    }

    /* */

    public GlassTabView[] tabs;

    public void selectTab(int position, boolean animated) {
        final int selected = tabAt(position);
        if (selected != glassgramSelectedTab) {
            // another tab: its list starts with the tabs shown, and its lists are watched
            glassgramSelectedTab = selected;
            if (liquidTabs != null) {
                liquidTabs.expand();
            }
            glassgramWatchTabLists();
        }
        for (int a = 0; a < tabs.length; a++) {
            GlassTabView tab = tabs[a];
            tab.setSelected(a == selected, animated);
        }
        checkUi_liquidTabs();
    }

    public void setGestureSelectedOverride(float animatedPosition, boolean allow) {
        for (int index = 0; index < tabs.length; index++) {
            final int position = positionOf(index);
            final float visibility = position < 0 ? 0 : Math.max(0, 1f - Math.abs(position - animatedPosition));
            tabs[index].setGestureSelectedOverride(visibility, allow);
        }
        tabsView.invalidate();
    }


    /* * */

    public interface TabFragmentDelegate {
        default boolean canParentTabsSlide(MotionEvent ev, boolean forward) {
            return false;
        }

        default void onParentScrollToTop() {

        }

        default void onParentTabAppear() {

        }

        default GlassSourceRenderNode getGlassSource() {
            return null;
        }

        default GlassSourceRenderNode getFrostedGlassSource() {
            return null;
        }

        /**
         * Whether the tab's list is at its start, for the compact bar to come back: null when
         * that is where it cannot scroll further up. A header that a pull expands further (the
         * profile's photo) has its start before that.
         */
        default Boolean isListAtStart(androidx.recyclerview.widget.RecyclerView list) {
            return null;
        }
    }

    @Override
    protected boolean canScrollForward(MotionEvent ev) {
        return canScrollInternal(ev, true);
    }

    @Override
    protected boolean canScrollBackward(MotionEvent ev) {
        return canScrollInternal(ev, false);
    }

    private boolean canScrollInternal(MotionEvent ev, boolean forward) {
        final BaseFragment fragment = getCurrentVisibleFragment();
        if (fragment instanceof TabFragmentDelegate) {
            final TabFragmentDelegate delegate = (TabFragmentDelegate) fragment;
            return delegate.canParentTabsSlide(ev, forward);

        }

        return false;
    }


    /* * */

    private int navigationBarHeight;
    private int insetLeft;
    private int insetRight;

    @NonNull
    @Override
    protected WindowInsetsCompat onApplyWindowInsets(@NonNull View v, @NonNull WindowInsetsCompat insets) {
        final Insets systemInsets = AndroidUtilities.getDefaultWindowInsets(insets, false);

        insetLeft = systemInsets.left;
        insetRight = systemInsets.right;

        navigationBarHeight = systemInsets.bottom;
        glassgramSetImeHeight(insets.getInsets(WindowInsetsCompat.Type.ime()).bottom);
        final boolean isUpdateLayoutVisible = updateLayoutWrapper.isUpdateLayoutVisible();
        final int updateLayoutHeight = isUpdateLayoutVisible ? dp(UpdateLayoutWrapper.HEIGHT) : 0;
        updateLayoutWrapper.setPadding(0, 0, 0, navigationBarHeight);

        ViewGroup.MarginLayoutParams lp;
        {
            final int height = navigationBarHeight + updateLayoutHeight + dp(DialogsActivity.MAIN_TABS_HEIGHT_WITH_MARGINS) + GlassgramUpdates.getBarInset();
            lp = (ViewGroup.MarginLayoutParams) fadeView.getLayoutParams();
            if (lp.height != height) {
                lp.height = height;
                fadeView.setLayoutParams(lp);
            }
        }
        {
            int bottomMargin = isUpdateLayoutVisible ? (navigationBarHeight + updateLayoutHeight) : 0;
            if (tabletLayout) {
                bottomMargin = Math.max(bottomMargin, navigationBarHeight + dp(DialogsActivity.MAIN_TABS_HEIGHT_WITH_MARGINS));
            }
            lp = (ViewGroup.MarginLayoutParams) viewPager.getLayoutParams();
            if (lp.bottomMargin != bottomMargin || lp.leftMargin != systemInsets.left || lp.rightMargin != systemInsets.right) {
                lp.leftMargin = systemInsets.left;
                lp.rightMargin = systemInsets.right;
                lp.bottomMargin = bottomMargin;
                viewPager.setLayoutParams(lp);
            }
        }

        tabsViewWrapper.setPadding(systemInsets.left, 0, systemInsets.right, navigationBarHeight);

        final WindowInsetsCompat consumed = isUpdateLayoutVisible ?
            insets.inset(0, 0, 0, navigationBarHeight) : insets;

        checkUi_tabsPosition();
        checkUi_fadeView();

        return super.onApplyWindowInsets(v, consumed);
    }

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        if (id == NotificationCenter.glassgramUpdateChanged) {
            refreshGlassgramUpdateBar();
            return;
        }
        if (id == NotificationCenter.glassgramHolidayChanged) {
            checkWinterSnow();
            return;
        }
        if (id == NotificationCenter.notificationsCountUpdated || id == NotificationCenter.updateInterfaces) {
            checkUnreadCount(fragmentView != null && fragmentView.isAttachedToWindow());
        } else if (id == NotificationCenter.appUpdateLoading) {
            if (updateLayout != null) {
                updateLayout.updateFileProgress(null);
                updateLayout.updateAppUpdateViews(currentAccount, true);
            }
        } else if (id == NotificationCenter.fileLoaded) {
            String path = (String) args[0];
            if (SharedConfig.isAppUpdateAvailable()) {
                String name = FileLoader.getAttachFileName(SharedConfig.pendingAppUpdate.document);
                if (name.equals(path) && updateLayout != null) {
                    updateLayout.updateAppUpdateViews(currentAccount, true);
                }
            }
        } else if (id == NotificationCenter.fileLoadFailed) {
            String path = (String) args[0];
            if (SharedConfig.isAppUpdateAvailable()) {
                String name = FileLoader.getAttachFileName(SharedConfig.pendingAppUpdate.document);
                if (name.equals(path) && updateLayout != null) {
                    updateLayout.updateAppUpdateViews(currentAccount, true);
                }
            }
        } else if (id == NotificationCenter.fileLoadProgressChanged) {
            if (updateLayout != null) {
                updateLayout.updateFileProgress(args);
            }
        } else if (id == NotificationCenter.appUpdateAvailable) {
            if (updateLayout != null && LaunchActivity.instance != null) {
                updateLayout.updateAppUpdateViews(currentAccount, LaunchActivity.instance.getMainFragmentsStackSize() == 1);
            }
        } else if (id == NotificationCenter.needSetDayNightTheme) {
            clearAllHiddenFragments();
        } else if (id == NotificationCenter.mainUserInfoChanged) {
            if (tabs != null && tabs[accountTabIndex] != null) {
                tabs[accountTabIndex].updateUserAvatar(currentAccount);
            }
        } else if (id == NotificationCenter.contactsPermissionBadgeCheck) {
            checkContactsTabBadge();
        }
    }

    private NotificationCenter.ObserversGroup observersGroup;

    @Override
    public boolean onFragmentCreate() {
        observersGroup = NotificationCenter.getInstance(currentAccount)
            .createObserversGroup(this)
            .add(NotificationCenter.fileLoaded)
            .add(NotificationCenter.fileLoadProgressChanged)
            .add(NotificationCenter.fileLoadFailed)
            .add(NotificationCenter.notificationsCountUpdated)
            .add(NotificationCenter.updateInterfaces)
            .add(NotificationCenter.mainUserInfoChanged)
            .add(NotificationCenter.contactsPermissionBadgeCheck)
            .addGlobal(NotificationCenter.appUpdateAvailable)
            .addGlobal(NotificationCenter.appUpdateLoading)
            .addGlobal(NotificationCenter.glassgramUpdateChanged)
            .addGlobal(NotificationCenter.needSetDayNightTheme)
            .addGlobal(NotificationCenter.glassgramHolidayChanged);

        return super.onFragmentCreate();
    }


    @Override
    public void onFragmentDestroy() {
        if (LaunchActivity.instance != null) {
            LaunchActivity.instance.getRootAnimatedInsetsListener().unsubscribeFromWindowInsetsAnimation(glassgramImeListener);
        }
        if (accountSelectorSession != null) {
            accountSelectorSession.dispose();
            accountSelectorSession = null;
        }
        AndroidUtilities.cancelRunOnUIThread(winterGreeting);
        Bulletin.removeDelegate(this);
        Bulletin.removeDelegate(contentView);

        if (observersGroup != null) {
            observersGroup.removeAllObservers();
            observersGroup = null;
        }

        super.onFragmentDestroy();
    }

    @Override
    public void onFactorChanged(int id, float factor, float fraction, FactorAnimator callee) {
        if (id == ANIMATOR_ID_TABS_VISIBLE) {
            checkUi_tabsPosition();
            checkUi_fadeView();
        }
    }

    private void checkUi_fadeView() {
        if (viewPager == null || fadeView == null) {
            return;
        }

        final float animatedPosition = viewPager.getPositionAnimated();
        final int profile = positionOf(INDEX_PROFILE);
        final float isProfile = profile < 0 ? 0 : 1f - MathUtils.clamp(Math.abs(profile - animatedPosition), 0, 1);
        final float hide = 1f - AndroidUtilities.getNavigationBarThirdButtonsFactor(0, 1f, navigationBarHeight);
        float alpha = (1f - isProfile * hide) * animatorTabsVisible.getFloatValue();
        if (tabletLayout) {
            alpha = 0.0f;
        }

        fadeView.setAlpha(alpha);
        fadeView.setTranslationY(isProfile * dp(48));
        fadeView.setVisibility(alpha > 0 ? View.VISIBLE : View.GONE);
    }

    private void refreshGlassgramUpdateBar() {
        if (glassgramUpdateButton == null) {
            return;
        }
        if (glassgramUpdateButton.refresh()) {
            androidx.core.view.ViewCompat.requestApplyInsets(contentView);
            contentView.requestLayout();
        }
        if (updateLayoutWrapper != null) {
            checkUi_tabsPosition();
        }
    }

    private void updateGlassgramButtonColors() {
        if (glassgramUpdateButton != null) {
            glassgramUpdateButton.setColors(getThemedColor(Theme.key_featuredStickers_addButton),
                    getThemedColor(Theme.key_featuredStickers_buttonText));
        }
    }

    private void checkUi_tabsPosition() {
        final boolean isUpdateLayoutVisible = updateLayoutWrapper.isUpdateLayoutVisible();
        final int updateLayoutHeight = isUpdateLayoutVisible ? dp(UpdateLayoutWrapper.HEIGHT) : 0;
        final int normalY = -(updateLayoutHeight);
        final int hiddenY = normalY + dp(40);

        final float factor = animatorTabsVisible.getFloatValue();
        final float scale = lerp(0.85f, 1f, factor);
        final boolean searchField = liquidTabs != null && liquidTabs.isSearchActive();

        tabsViewWrapper.setTranslationY(searchField ? normalY - glassgramKeyboardLift() : lerp(hiddenY, normalY, factor));
        tabsView.setClickable(factor > 1);
        tabsView.setEnabled(factor > 1);
        tabsView.setAlpha(factor);
        tabsView.setVisibility(factor > 0 ? View.VISIBLE : View.GONE);
        if (glassgramUpdateButton != null) {
            glassgramUpdateButton.setAlpha(factor);
            glassgramUpdateButton.setEnabled(factor > 0.95f);
            glassgramUpdateButton.setImportantForAccessibility(factor > 0.95f
                    ? View.IMPORTANT_FOR_ACCESSIBILITY_YES : View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        }
    }

    @Override
    public ArrayList<ThemeDescription> getThemeDescriptions() {
        ArrayList<ThemeDescription> themeDescriptions = super.getThemeDescriptions();

        ThemeDescription.ThemeDescriptionDelegate cellDelegate = this::blur3_updateColors;

        return themeDescriptions;
    }

    /* Liquid tab bar: Glasmio's navigation bar (LiquidTabBarView) */

    private LiquidTabBarView liquidTabs;
    private final ArrayList<View> liquidVisibleTabs = new ArrayList<>();

    private boolean useLiquidTabs() {
        return LiquidTabBarView.isSupported()
            && iBlur3SourceTabGlass != null
            && LiteMode.isEnabled(LiteMode.FLAG_LIQUID_GLASS);
    }

    private void createLiquidTabs(Context context) {
        liquidTabs = new LiquidTabBarView(context);
        liquidTabs.setSource(new LiquidTabBarView.Source() {
            @Override
            public View getSourceView() {
                return contentView;
            }

            @Override
            public void draw(Canvas canvas) {
                iBlur3SourceTabGlass.draw(canvas, 0, 0, contentView.getWidth(), contentView.getHeight());
            }
        });
        liquidTabs.setListener(new LiquidTabBarView.Listener() {
            @Override
            public void onTabSelected(int index) {
                if (index >= 0 && index < liquidVisibleTabs.size()) {
                    liquidVisibleTabs.get(index).performClick();
                }
            }

            @Override
            public void onTabLongPress(int index) {
                if (index >= 0 && index < liquidVisibleTabs.size()) {
                    liquidVisibleTabs.get(index).performLongClick();
                }
            }
        });
        liquidTabs.setInset(dp(DialogsActivity.MAIN_TABS_MARGIN - 0.334f));
        liquidTabs.setSearchListener(new LiquidTabBarView.SearchListener() {
            @Override
            public void onSearchRequested() {
                glassgramOpenChatsSearch();
            }

            @Override
            public void onSearchQueryChanged(@NonNull String query) {
                if (dialogsActivity != null) {
                    dialogsActivity.glassgramSetSearchQuery(query);
                }
            }

            @Override
            public void onSearchSubmitted(@NonNull String query) {
            }

            @Override
            public void onSearchCancelled() {
                if (dialogsActivity != null) {
                    dialogsActivity.glassgramCloseSearch();
                }
                if (liquidTabs != null) {
                    liquidTabs.closeSearch();
                    checkUi_tabsPosition();
                }
            }
        });
        if (LaunchActivity.instance != null) {
            // the bar with its search field rides up on the keyboard as it moves
            LaunchActivity.instance.getRootAnimatedInsetsListener().subscribeToWindowInsetsAnimation(glassgramImeListener);
        }
        checkUi_liquidTabsOptions();
        tabsView.setExternalRenderer(() -> {
            if (liquidTabs != null) liquidTabs.invalidateTabs();
        }, tab -> {
            if (liquidTabs != null) liquidTabs.invalidateNativeTab(tab);
        });
        GlassgramPreDraw.whileAttached(tabsView, () -> {
            checkUi_liquidTabsBounds();
            return true;
        });
        blur3_updateLiquidTabsColors();
        checkUi_liquidTabs();
    }

    private void checkUi_liquidTabs() {
        if (liquidTabs == null || tabs == null) {
            return;
        }
        liquidVisibleTabs.clear();
        int selected = 0;
        for (int a = 0, N = tabsView.getChildCount(); a < N; a++) {
            final View child = tabsView.getChildAt(a);
            if (!tabsView.isViewVisible(child)) {
                continue;
            }
            if (child instanceof GlassTabView && ((GlassTabView) child).isTabSelected()) {
                selected = liquidVisibleTabs.size();
            }
            liquidVisibleTabs.add(child);
        }
        liquidTabs.setTabs(liquidVisibleTabs);
        liquidTabs.setSelectedIndex(selected);
        liquidTabs.invalidateTabs();
    }

    private void blur3_updateLiquidTabsColors() {
        if (liquidTabs == null) {
            return;
        }
        liquidTabs.setAccentColor(getThemedColor(Theme.key_glass_tabSelected));
        liquidTabs.setLight(!Theme.isCurrentThemeDark());
        liquidTabs.invalidateTabs();
    }

    /** Keeps the bar on top of the (invisible) tabs layout: same bounds and transforms. */
    private void checkUi_liquidTabsBounds() {
        if (liquidTabs == null || tabsView == null) {
            return;
        }
        final int l = tabsView.getLeft(), t = tabsView.getTop(), r = tabsView.getRight(), b = tabsView.getBottom();
        if (liquidTabs.getLeft() != l || liquidTabs.getTop() != t || liquidTabs.getRight() != r || liquidTabs.getBottom() != b) {
            liquidTabs.measure(
                View.MeasureSpec.makeMeasureSpec(r - l, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(b - t, View.MeasureSpec.EXACTLY));
            liquidTabs.layout(l, t, r, b);
        }
        liquidTabs.setTranslationX(tabsView.getTranslationX());
        final boolean searchField = liquidTabs.isSearchActive();
        liquidTabs.setTranslationY(tabsView.getTranslationY());
        if (searchField) {
            // the whole wrapper rises: a child moved past its bounds would be cut off
            checkUi_tabsPosition();
        }
        liquidTabs.setAlpha(searchField ? 1f : tabsView.getAlpha());
        liquidTabs.setVisibility(searchField ? View.VISIBLE : tabsView.getVisibility());

        // A move changes the sample coordinates. New content is delivered by
        // blur3_onFragmentGlassCaptured, even when the bar has not moved.
        liquidTabs.getLocationInWindow(liquidTabsLocation);
        if (liquidTabsLocation[0] != liquidTabsLastX || liquidTabsLocation[1] != liquidTabsLastY) {
            liquidTabsLastX = liquidTabsLocation[0];
            liquidTabsLastY = liquidTabsLocation[1];
            liquidTabs.invalidateBackdrop();
        }
    }

    private final int[] liquidTabsLocation = new int[2];
    private int liquidTabsLastX = Integer.MIN_VALUE, liquidTabsLastY = Integer.MIN_VALUE;

    /* * */

    private class MainTabsActivityControllerImpl implements MainTabsActivityController {
        @Override
        public void setTabsVisible(boolean visible) {
            animatorTabsVisible.setValue(visible, true);
        }

        @Override
        public boolean hasTabBarSearch() {
            return GlassgramConfig.tabBarSearch && useLiquidTabs();
        }

        @Override
        public void onChatsSearchClosed() {
            if (liquidTabs != null) {
                liquidTabs.closeSearch();
                checkUi_tabsPosition();
                checkUi_liquidTabsBounds();
            }
        }

        @Override
        public void onChatsListScrollState(int state) {
            if (liquidTabs != null) {
                liquidTabs.onListScrollStateChanged(state);
            }
        }

        @Override
        public void onChatsListScrolled(int dy, boolean atStart, boolean atEnd, int range) {
            if (liquidTabs != null) {
                liquidTabs.onListScrolled(dy, atStart, atEnd, range);
            }
        }
    }

    private int glassgramSelectedTab = -1;
    private final java.util.Set<androidx.recyclerview.widget.RecyclerView> glassgramWatchedLists =
        Collections.newSetFromMap(new java.util.WeakHashMap<>());

    /**
     * The compact bar follows the vertical lists of every tab, not only the chats list (which
     * reports itself, as its archive row hides above its start).
     */
    private final androidx.recyclerview.widget.RecyclerView.OnScrollListener glassgramTabListScroll = new androidx.recyclerview.widget.RecyclerView.OnScrollListener() {
        @Override
        public void onScrollStateChanged(@androidx.annotation.NonNull androidx.recyclerview.widget.RecyclerView recyclerView, int newState) {
            if (glassgramReportsScroll(recyclerView)) {
                liquidTabs.onListScrollStateChanged(newState);
            }
        }

        @Override
        public void onScrolled(@androidx.annotation.NonNull androidx.recyclerview.widget.RecyclerView recyclerView, int dx, int dy) {
            if (dy != 0 && glassgramReportsScroll(recyclerView)) {
                final int range = recyclerView.computeVerticalScrollRange() - recyclerView.computeVerticalScrollExtent();
                final BaseFragment shown = getCurrentVisibleFragment();
                final Boolean start = shown instanceof TabFragmentDelegate ? ((TabFragmentDelegate) shown).isListAtStart(recyclerView) : null;
                final boolean atStart = start != null ? start : !recyclerView.canScrollVertically(-1);
                liquidTabs.onListScrolled(dy, atStart, !recyclerView.canScrollVertically(1), Math.max(0, range));
            }
        }
    };

    private boolean glassgramReportsScroll(androidx.recyclerview.widget.RecyclerView list) {
        if (liquidTabs == null || !list.isShown() || list.getLayoutManager() == null || !list.getLayoutManager().canScrollVertically()) {
            return false;
        }
        final BaseFragment shown = getCurrentVisibleFragment();
        if (shown == null || shown instanceof DialogsActivity || shown.getFragmentView() == null) {
            return false;
        }
        for (android.view.ViewParent parent = list.getParent(); parent != null; parent = parent.getParent()) {
            if (parent == shown.getFragmentView()) {
                return true;
            }
        }
        return false;
    }

    /** Watches the lists of the tab shown; again a moment later, for a page made on showing. */
    private void glassgramWatchTabLists() {
        if (liquidTabs == null || contentView == null) {
            return;
        }
        contentView.removeCallbacks(watchVisibleLists);
        contentView.postOnAnimation(watchVisibleLists);
        contentView.removeCallbacks(recheckVisibleLists);
        contentView.postDelayed(recheckVisibleLists, 400);
    }

    private final Runnable watchVisibleLists = this::glassgramWatchListsNow;
    private final Runnable recheckVisibleLists = this::glassgramWatchListsNow;

    private void glassgramWatchListsNow() {
        final BaseFragment shown = getCurrentVisibleFragment();
        if (shown == null || shown instanceof DialogsActivity || shown.getFragmentView() == null) {
            return;
        }
        glassgramWatchLists(shown.getFragmentView());
    }

    private void glassgramWatchLists(View view) {
        if (view instanceof androidx.recyclerview.widget.RecyclerView) {
            final androidx.recyclerview.widget.RecyclerView list = (androidx.recyclerview.widget.RecyclerView) view;
            if (glassgramWatchedLists.add(list)) {
                list.addOnScrollListener(glassgramTabListScroll);
            }
        }
        if (view instanceof ViewGroup) {
            final ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                glassgramWatchLists(group.getChildAt(i));
            }
        }
    }

    /** The bottom bar's search circle: the chats list's search, from whichever tab is shown. */
    private void glassgramOpenChatsSearch() {
        if (dialogsActivity == null || tabs == null || tabs[INDEX_CHATS] == null) {
            return;
        }
        final BaseFragment shown = getCurrentVisibleFragment();
        if (shown == dialogsActivity) {
            glassgramStartChatsSearch();
            return;
        }
        tabs[INDEX_CHATS].performClick();
        // after the pages settle on the chats list
        AndroidUtilities.runOnUIThread(() -> {
            if (dialogsActivity != null && getCurrentVisibleFragment() == dialogsActivity) {
                glassgramStartChatsSearch();
            }
        }, 320);
    }

    private void glassgramStartChatsSearch() {
        if (dialogsActivity.glassgramOpenSearch() && liquidTabs != null) {
            liquidTabs.openSearch();
        }
    }

    /** The keyboard's height over the window's bottom, as it moves. */
    private int glassgramImeHeight;

    private final org.telegram.ui.Components.inset.WindowAnimatedInsetsProvider.Listener glassgramImeListener =
        new org.telegram.ui.Components.inset.WindowAnimatedInsetsProvider.Listener() {
            @Override
            public View getAnimatedInsetsTargetView() {
                return contentView;
            }

            @Override
            public void onAnimatedInsetsChanged(View view, WindowInsetsCompat insets) {
                glassgramSetImeHeight(insets.getInsets(WindowInsetsCompat.Type.ime()).bottom);
            }
        };

    private final android.graphics.Rect glassgramVisibleFrame = new android.graphics.Rect();
    private final int[] glassgramContentLocation = new int[2];

    /**
     * How far the bar's search field rises to stand on the keyboard: the keyboard over the
     * window's bottom, less the navigation bar the bar already stands on. While the keyboard
     * moves its animated insets give it; at rest the window's visible frame does, which holds
     * however the window takes the keyboard (resized or not: then nothing is covered).
     */
    private int glassgramKeyboardLift() {
        int covered = 0;
        if (contentView != null && contentView.isAttachedToWindow()) {
            contentView.getWindowVisibleDisplayFrame(glassgramVisibleFrame);
            contentView.getLocationOnScreen(glassgramContentLocation);
            final int bottom = glassgramContentLocation[1] + contentView.getHeight();
            covered = bottom - glassgramVisibleFrame.bottom;
            if (covered < dp(80)) {
                covered = 0; // a navigation bar, not a keyboard
            }
        }
        final boolean animating = LaunchActivity.instance != null && LaunchActivity.instance.getRootAnimatedInsetsListener().hasActiveAnimations();
        final int keyboard = animating && glassgramImeHeight > 0 ? glassgramImeHeight : covered;
        return Math.max(0, keyboard - navigationBarHeight);
    }

    private void glassgramSetImeHeight(int height) {
        if (glassgramImeHeight != height) {
            glassgramImeHeight = height;
            checkUi_liquidTabsBounds();
        }
    }

    private void checkUi_liquidTabsOptions() {
        if (liquidTabs == null) {
            return;
        }
        liquidTabs.setCompactEnabled(GlassgramConfig.compactTabBar);
        liquidTabs.setSearchEnabled(GlassgramConfig.tabBarSearch, getString(R.string.Search),
            getString(R.string.SearchChats), getString(R.string.Cancel));
    }


    /* Slide */

    @Override
    public boolean canBeginSlide() {
        final BaseFragment fragment = getCurrentVisibleFragment();
        return fragment != null && fragment.canBeginSlide();
    }

    @Override
    public void onBeginSlide() {
        super.onBeginSlide();
        final BaseFragment fragment = getCurrentVisibleFragment();
        if (fragment != null) {
            fragment.onBeginSlide();
        }
    }

    @Override
    public void onSlideProgress(boolean isOpen, float progress) {
        final BaseFragment fragment = getCurrentVisibleFragment();
        if (fragment != null) {
            fragment.onSlideProgress(isOpen, progress);
        }
    }

    @Override
    public Animator getCustomSlideTransition(boolean topFragment, boolean backAnimation, float distanceToMove) {
        final BaseFragment fragment = getCurrentVisibleFragment();
        return fragment != null ? fragment.getCustomSlideTransition(topFragment, backAnimation, distanceToMove) : null;
    }

    @Override
    public void prepareFragmentToSlide(boolean topFragment, boolean beginSlide) {
        final BaseFragment fragment = getCurrentVisibleFragment();
        if (fragment != null) {
            fragment.prepareFragmentToSlide(topFragment, beginSlide);
        }
    }


    private HintView2 accountSwitchHint;
    private boolean accountSwitchHintShown;

    private void showAccountChangeHint() {
        if (accountSwitchHintShown) return;

        if (accountSwitchHint == null && HintsController.Hint.AccountSwitchHint.show()) {
            AndroidUtilities.runOnUIThread(() -> {
                if (getContext() == null || tabs == null) return;

                final View v = tabs[accountTabIndex];
                if (v.getParent() == null) {
                    return;
                }
                final float translate = (contentView.getWidth() - ((tabsView.getX() + v.getX()) + v.getWidth()) + v.getWidth() / 2f) / AndroidUtilities.density;

                accountSwitchHint = new HintView2(getContext(), HintView2.DIRECTION_BOTTOM);
                accountSwitchHint.setTranslationY(-navigationBarHeight + dp(4));
                accountSwitchHint.setPadding(dp(7.33f), 0, dp(7.33f), 0);
                accountSwitchHint.setMultilineText(false);
                accountSwitchHint.setCloseButton(true);
                accountSwitchHint.setText(getString(R.string.SwitchAccountHint));
                accountSwitchHint.setJoint(1, -translate + 7.33f);
                contentView.addView(accountSwitchHint, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 100, Gravity.BOTTOM | Gravity.FILL_HORIZONTAL, 0, 0, 0, DialogsActivity.MAIN_TABS_HEIGHT_WITH_MARGINS));
                accountSwitchHint.setOnHiddenListener(() -> AndroidUtilities.removeFromParent(accountSwitchHint));
                accountSwitchHint.setDuration(8000);
                accountSwitchHint.show();

                HintsController.Hint.AccountSwitchHint.increment();
            }, 1500);
        }

        accountSwitchHintShown = true;
    }


    /* * */

    private final @NonNull GlassSourceColor iBlur3SourceColor;
    private final @Nullable GlassSourceRenderNode iBlur3SourceTabGlass;
    private final @Nullable GlassSourceRenderNode iBlur3SourceTabFrosted;
    private final @Nullable GlassSourceRenderNode tabsScrollBlurSource;

    /** The one the tabs draw now; null with the blur off, they are on the color then. */
    @Nullable
    private GlassSourceRenderNode getActiveTabSource() {
        final GlassSettings settings = GlassEngine.getCurrentGlassSettings();
        if (!settings.isBlurEnabled) {
            return null;
        }
        return settings.isLiquidGlassEnabled && Build.VERSION.SDK_INT >= 33 ? iBlur3SourceTabGlass : iBlur3SourceTabFrosted;
    }

    private final RectF fragmentPosition = new RectF();
    private final RectF tabsCapturePosition = new RectF();
    private final Runnable onFragmentGlassCaptured = this::blur3_onFragmentGlassCaptured;
    private boolean fragmentGlassRefreshPosted;
    private final Runnable refreshFragmentGlass = this::refreshFragmentGlassNow;

    private void refreshFragmentGlassNow() {
        fragmentGlassRefreshPosted = false;
        if (contentView == null || !contentView.isAttachedToWindow()
                || Build.VERSION.SDK_INT < Build.VERSION_CODES.S || iBlur3SourceTabGlass == null) return;
        iBlur3SourceTabGlass.invalidateRenderer();
        iBlur3SourceTabFrosted.invalidateRenderer();
        tabsScrollBlurSource.invalidateRenderer();
        blur3_invalidateBlur();
        if (liquidTabs != null) {
            liquidTabs.invalidateBackdrop();
        }
    }

    private void blur3_onFragmentGlassCaptured() {
        // Several pages can capture during one traversal. Refresh their parent
        // once, outside that traversal, then notify the native optical layers.
        if (!fragmentGlassRefreshPosted && contentView != null && contentView.isAttachedToWindow()) {
            fragmentGlassRefreshPosted = true;
            contentView.postOnAnimation(refreshFragmentGlass);
        }
    }

    /** The tabs go to the capture of the page under them: the full width, the place of the shown tabs whatever they do. */
    private void blur3_updateFragmentsGlass() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || iBlur3SourceTabGlass == null || contentView == null) {
            return;
        }

        final int updateLayoutHeight = updateLayoutWrapper != null && updateLayoutWrapper.isUpdateLayoutVisible() ? dp(UpdateLayoutWrapper.HEIGHT) : 0;
        final int bottom = contentView.getHeight() - navigationBarHeight - updateLayoutHeight - dp(DialogsActivity.MAIN_TABS_MARGIN);
        final int top = bottom - dp(DialogsActivity.MAIN_TABS_HEIGHT) - GlassgramUpdates.getBarInset();
        final boolean fadeVisible = fadeView != null && fadeView.isShown() && fadeView.getHeight() > 0;
        final float blurTop = fadeVisible ? Math.min(top - dp(1), fadeView.getY()) : top - dp(1);
        final float blurBottom = fadeVisible
                ? Math.min(contentView.getHeight(), Math.max(bottom + dp(1), fadeView.getY() + fadeView.getHeight()))
                : bottom + dp(1);

        for (int a = 0, N = fragmentsArr.size(); a < N; a++) {
            final BaseFragment fragment = fragmentsArr.valueAt(a).fragment;
            final View view = fragment.fragmentView;
            if (view == null || view.getWidth() <= 0 || !(fragment instanceof TabFragmentDelegate)) {
                continue;
            }
            if (!ViewPositionWatcher.computeRectInParent(view, contentView, fragmentPosition)
                    || blurTop >= fragmentPosition.bottom || blurBottom <= fragmentPosition.top) {
                fragment.setParentGlass(null, null);
            } else {
                tabsCapturePosition.set(0, Math.max(0, blurTop - fragmentPosition.top), view.getWidth(),
                        Math.min(view.getHeight(), blurBottom - fragmentPosition.top));
                fragment.setParentGlass(tabsCapturePosition, onFragmentGlassCaptured);
            }
        }
    }

    private void blur3_invalidateBlur() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || iBlur3SourceTabGlass == null || fragmentView == null) {
            return;
        }

        final int width = fragmentView.getMeasuredWidth();
        final int height = fragmentView.getMeasuredHeight();

        blur3_updateFragmentsGlass();
        final GlassSourceRenderNode source = getActiveTabSource();
        if (source != null) {
            source.setSize(width, height);
            source.updateDisplayListIfNeeded();
            if (fadeView != null && fadeView.getVisibility() == View.VISIBLE) {
                tabsScrollBlurSource.setSize(width, height);
                tabsScrollBlurSource.updateDisplayListIfNeeded();
            }
        }
    }

    private void blur3_updateFadeColors() {
        final int color = getEstBackgroundColor();
        if (iBlur3SourceColor.getColor() != color) {
            iBlur3SourceColor.setColor(color);
            if (tabsFadeDrawable != null) {
                tabsFadeDrawable.updateColors();
                fadeView.invalidate();
            }
        }
    }

    private void blur3_updateColors() {
        updateGlassgramButtonColors();
        blur3_updateFadeColors();
        blur3_updateLiquidTabsColors();
        if (tabsViewBackground != null) {
            tabsViewBackground.updateColors();
        }
        blur3_invalidateBlur();
        if (fadeView != null) {
            fadeView.invalidate();
        }
        if (tabsView != null) {
            tabsView.invalidate();
        }
        if (tabs != null) {
            for (GlassTabView tabView : tabs) {
                tabView.updateColorsLottie();
            }
        }
    }

    @Override
    public EdgeToEdgeSupportMode getEdgeToEdgeSupportMode() {
        return EdgeToEdgeSupportMode.FULL;
    }

    @Override
    public void onThemeColorsChanged() {
        try {
            super.onThemeColorsChanged();
            blur3_updateColors();
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    /** theme editor: colors this page shows (former ThemeDescription keys) */
    @Override
    public void addThemeColorKeys(HashSet<Integer> keys) {
        super.addThemeColorKeys(keys);
        keys.add(Theme.key_dialogBackground);
        keys.add(Theme.key_windowBackgroundWhite);
        keys.add(Theme.key_featuredStickers_addButton);
        keys.add(Theme.key_featuredStickers_buttonText);
    }
}
