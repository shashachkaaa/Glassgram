package org.telegram.ui.Components.blur3;

import static org.telegram.messenger.AndroidUtilities.dpf2;

import android.graphics.Canvas;
import android.graphics.RecordingCanvas;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.RenderEffect;
import android.graphics.RenderNode;
import android.graphics.Shader;
import android.os.Build;

import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;

import org.telegram.utils.glass.source.GlassSource;
import org.telegram.utils.glass.source.GlassSourceRenderNode;

import org.telegram.messenger.LiteMode;
import org.telegram.messenger.MediaDataController;
import org.telegram.messenger.utils.RenderNodeEffects;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.blur3.capture.IBlur3Capture;
import org.telegram.utils.glass.positions.GlassPositionsArray;

import java.util.ArrayList;
import java.util.List;

@RequiresApi(api = Build.VERSION_CODES.S)
public class DownscaleScrollableNoiseSuppressor {
    public final boolean isLiquidGlassEnabled;
    public final boolean allowNoiseSuppress;
    private final boolean simpleMode;
    private final boolean chatBackdrop;
    private final int k;
    private boolean scrollBlurRequested;

    /** A neutral blur of the captured rows, at the same strength as the profile header. */
    public GlassSourceRenderNode createScrollBlurSource(GlassSource background) {
        scrollBlurRequested = true;
        final GlassSourceRenderNode source = new GlassSourceRenderNode(null);
        source.setUnderSource(background);
        source.setScrollableNoiseSuppressor(this, DRAW_SCROLL_BLUR);
        return source;
    }

    public DownscaleScrollableNoiseSuppressor() {
        this(true, false);
    }

    public DownscaleScrollableNoiseSuppressor(boolean simple, boolean allowNoiseSuppress) {
        this(simple, allowNoiseSuppress, false);
    }

    /** Chat backgrounds already receive their material treatment when the glass is drawn. */
    public static DownscaleScrollableNoiseSuppressor forChat() {
        return new DownscaleScrollableNoiseSuppressor(true, false, true);
    }

    private DownscaleScrollableNoiseSuppressor(boolean simple, boolean allowNoiseSuppress, boolean chatBackdrop) {
        this.chatBackdrop = chatBackdrop;
        isLiquidGlassEnabled = LiteMode.isEnabled(LiteMode.FLAG_LIQUID_GLASS);
        simpleMode = simple;
        k = isLiquidGlassEnabled || allowNoiseSuppress ? 1 : 8; // 1

        this.allowNoiseSuppress = allowNoiseSuppress;
        resultRenderNodes = new RenderNode[isLiquidGlassEnabled || !simpleMode ? 2 : 1];
        for (int a = 0; a < resultRenderNodes.length; a++) {
            resultRenderNodes[a] = new RenderNode(null);
        }
    }

    public static final int DRAW_GLASS = -2;
    public static final int DRAW_FROSTED_GLASS = -3;
    public static final int DRAW_FROSTED_GLASS_NO_SATURATION = -4;
    private static final int DRAW_SCROLL_BLUR = -5;

    public void draw(Canvas canvas, int index) {
        if (!canvas.isHardwareAccelerated()) {
            throw new IllegalStateException();
        }

        if (!isLiquidGlassEnabled && simpleMode) {
            canvas.drawRenderNode(resultRenderNodes[0]);
            return;
        }

        if (index == DRAW_GLASS) {
            canvas.drawRenderNode(resultRenderNodes[isLiquidGlassEnabled ? 0 : 1]);
        } else if (index == DRAW_FROSTED_GLASS_NO_SATURATION) {
            canvas.drawRenderNode(resultRenderNodes[0]);
        } else if (index == DRAW_FROSTED_GLASS) {
            canvas.drawRenderNode(resultRenderNodes[1]);
        }
    }

    public boolean hasLostDisplayLists;
    public void drawInline(Canvas canvas, int index) {
        final int a;
        if (index == DRAW_SCROLL_BLUR) {
            a = DRAW_SCROLL_BLUR;
        } else if (!isLiquidGlassEnabled && simpleMode) {
            a = 0;
        } else if (index == DRAW_GLASS) {
            a = isLiquidGlassEnabled ? 0 : 1;
        } else if (index == DRAW_FROSTED_GLASS_NO_SATURATION) {
            a = 3;
        } else if (index == DRAW_FROSTED_GLASS) {
            a = 1;
        } else {
            return;
        }

        for (int b = 0; b < rectRenderNodesCount; b++) {
            final SourcePart sourcePart = rectRenderNodes.get(b);
            if (canvas.quickReject(sourcePart.position.left, sourcePart.position.top, sourcePart.position.right, sourcePart.position.bottom)) {
                continue;
            }

            final RenderNode rn;
            if (a == DRAW_SCROLL_BLUR) {
                if (sourcePart.renderNodesForScrollBlur == null) {
                    continue;
                }
                rn = sourcePart.renderNodesForScrollBlur.renderNodeRestored[0];
            } else {
                rn = getRenderNode(a, b);
            }

            canvas.save();
            canvas.translate(sourcePart.position.left, sourcePart.position.top);
            if (!rn.hasDisplayList()) {
                hasLostDisplayLists = true;
            }

            canvas.drawRenderNode(rn);
            canvas.restore();
        }
    }

    /** How many pixels of the screen are in a pixel of what {@link #drawInline} draws; on the grid of the screen, positions are on a 16 px one. */
    public int getDownsample(int index) {
        if (index == DRAW_SCROLL_BLUR) {
            return Math.max(4, k);
        }
        if (!isLiquidGlassEnabled || rectRenderNodesCount == 0) {
            return 1;
        }
        final SourcePart sourcePart = rectRenderNodes.get(0);
        final boolean glass = (index == DRAW_GLASS || index == DRAW_FROSTED_GLASS_NO_SATURATION) && sourcePart.renderNodesForGlass != null;
        return glass ? sourcePart.renderNodesForGlass.scaleX : sourcePart.renderNodesForBlur.scaleX;
    }

    public class DownscaledRenderNode {
        private final RenderNode renderNodeOriginalWithOffset = new RenderNode(null);
        private final RenderNode[] renderNodeDownsampled;
        private final RenderNode[] renderNodeRestored;
        private final boolean simpleMode;

        private int scaleX, scaleY;
        private float scrollX, scrollY;

        public DownscaledRenderNode(String name, int subeffects) {
            this(name, subeffects, false);
        }

        public DownscaledRenderNode(String name, int subeffects, boolean simpleModeNotAllowed) {
            renderNodeDownsampled = new RenderNode[1 + subeffects];
            for (int a = 0; a < (subeffects + 1); a++) {
                renderNodeDownsampled[a] = new RenderNode(name + "_down_" + subeffects);
            }
            if (subeffects > 0 || simpleModeNotAllowed) {
                renderNodeRestored = new RenderNode[1 + subeffects];
                for (int a = 0; a < (subeffects + 1); a++) {
                    renderNodeRestored[a] = new RenderNode(null);
                }
            } else {
                renderNodeRestored = renderNodeDownsampled;
            }
            simpleMode = renderNodeRestored == renderNodeDownsampled;
            scaleX = scaleY = 1;
        }

        public void setPrimaryEffect(RenderEffect renderEffect) {
            renderNodeDownsampled[0].setRenderEffect(renderEffect);
        }

        public void setPrimaryEffectBlur(float radius) {
            final float downsampledRadiusX = downscaleRadius(radius, scaleX);
            final float downsampledRadiusY = downscaleRadius(radius, scaleY);
            setPrimaryEffect(RenderEffect.createBlurEffect(
                downsampledRadiusX,
                downsampledRadiusY,
                Shader.TileMode.CLAMP
            ));
        }

        public void setPrimaryEffectBlur(float radius, RenderEffect secondEffect) {
            final float downsampledRadiusX = downscaleRadius(radius, scaleX);
            final float downsampledRadiusY = downscaleRadius(radius, scaleY);

            setPrimaryEffect(RenderEffect.createChainEffect(RenderEffect.createBlurEffect(
                downsampledRadiusX,
                downsampledRadiusY,
                Shader.TileMode.CLAMP
            ), secondEffect));
        }

        public void setSecondaryEffect(int index, RenderEffect renderEffect) {
            renderNodeDownsampled[1 + index].setRenderEffect(renderEffect);
        }

        long lastHash;

        public void invalidateRenderNodes(RenderNode renderNode) {
            final int originalWidth = renderNode.getWidth();
            final int originalHeight = renderNode.getHeight();
            final int downsampledWidth = Math.round((float) originalWidth * k / scaleX);
            final int downsampledHeight = Math.round((float) originalHeight * k / scaleY);

            final float scaleX = (float) downsampledWidth / originalWidth;
            final float scaleY = (float) downsampledHeight / originalHeight;

            final float scaleRevX = (float) originalWidth * k / downsampledWidth;
            final float scaleRevY = (float) originalHeight * k / downsampledHeight;

            Canvas canvas;

            long hash = 0;
            hash = MediaDataController.calcHash(hash, renderNode.getUniqueId());
            hash = MediaDataController.calcHash(hash, downsampledWidth);
            hash = MediaDataController.calcHash(hash, downsampledHeight);
            hash = MediaDataController.calcHash(hash, originalWidth);
            hash = MediaDataController.calcHash(hash, originalHeight);

            boolean ignoreHashCheck = !renderNodeOriginalWithOffset.hasDisplayList()
                || !renderNodeDownsampled[0].hasDisplayList();

            for (int a = 0; a < renderNodeDownsampled.length; a++) {
                ignoreHashCheck |= !renderNodeDownsampled[a].hasDisplayList();
                if (!simpleMode) {
                    ignoreHashCheck |= !renderNodeRestored[a].hasDisplayList();
                }
            }

            if (lastHash == hash && !ignoreHashCheck) {
                return;
            }
            lastHash = hash;

            renderNodeOriginalWithOffset.setPosition(0, 0, originalWidth, originalHeight);
            canvas = renderNodeOriginalWithOffset.beginRecording(originalWidth, originalHeight);
            canvas.drawRenderNode(renderNode);
            renderNodeOriginalWithOffset.endRecording();

            for (int a = 0; a < renderNodeDownsampled.length; a++) {
                renderNodeDownsampled[a].setPosition(0, 0, downsampledWidth, downsampledHeight);
                canvas = renderNodeDownsampled[a].beginRecording(downsampledWidth, downsampledHeight);
                if (a > 0) {
                    canvas.drawRenderNode(renderNodeDownsampled[0]);
                } else {
                    canvas.scale(scaleX, scaleY);
                    canvas.drawRenderNode(renderNodeOriginalWithOffset);
                }
                renderNodeDownsampled[a].endRecording();

                if (simpleMode) {
                    renderNodeDownsampled[a].setScaleX(scaleRevX);
                    renderNodeDownsampled[a].setScaleY(scaleRevY);
                    renderNodeDownsampled[a].setPivotX(0);
                    renderNodeDownsampled[a].setPivotY(0);
                } else {
                    renderNodeRestored[a].setPosition(0, 0, originalWidth, originalHeight);
                    canvas = renderNodeRestored[a].beginRecording(originalWidth, originalHeight);
                    canvas.scale(scaleRevX, scaleRevY);
                    canvas.drawRenderNode(renderNodeDownsampled[a]);
                    renderNodeRestored[a].endRecording();
                }
            }
        }

        public void setScale(int scaleX, int scaleY) {
            this.scaleX = scaleX;
            this.scaleY = scaleY;
        }

        public void onScrolled(float dx, float dy) {
            scrollX = scaleX >= 2 ? ((scrollX + dx) % scaleX) : 0;
            scrollY = scaleY >= 2 ? ((scrollY + dy) % scaleY) : 0;

            if (allowNoiseSuppress) {
                renderNodeOriginalWithOffset.setTranslationX(scrollX);
                renderNodeOriginalWithOffset.setTranslationY(scrollY);

                for (RenderNode renderNode : renderNodeRestored) {
                    renderNode.setTranslationX(-scrollX);
                    renderNode.setTranslationY(-scrollY);
                }
            }
        }
    }


    // https://cs.android.com/android/platform/superproject/main/+/main:frameworks/base/libs/hwui/jni/RenderEffect.cpp;drc=61197364367c9e404c7da6900658f1b16c42d0da;l=39
    // https://cs.android.com/android/platform/superproject/main/+/main:frameworks/base/libs/hwui/utils/Blur.cpp;drc=61197364367c9e404c7da6900658f1b16c42d0da;l=29

    // This constant approximates the scaling done in the software path's
    // "high quality" mode, in SkBlurMask::Blur() (1 / sqrt(3)).
    public static final float BLUR_SIGMA_SCALE = 0.57735f;

    public static float convertRadiusToSigma(float radius) {
        return radius > 0 ? BLUR_SIGMA_SCALE * radius + 0.5f : 0.0f;
    }

    public static float convertSigmaToRadius(float sigma) {
        return sigma > .5f ? (sigma - 0.5f) / BLUR_SIGMA_SCALE : 0.0f;
    }

    public static float downscaleRadius(float radius, float scale) {
        return Math.max(1, convertSigmaToRadius(convertRadiusToSigma(radius) / scale));
    }


    public static final float MAX_RADIUS_FOR_FAST_BLUR = 2.595f; // convertSigmaToRadius(2) - 0.031f;


    public void onScrolled(float dx, float dy) {
        for (int a = 0; a < rectRenderNodesCount; a++) {
            final SourcePart sourcePart = rectRenderNodes.get(a);
            sourcePart.renderNodesForBlur.onScrolled(dx, dy);
            if (sourcePart.renderNodesForScrollBlur != null) {
                sourcePart.renderNodesForScrollBlur.onScrolled(dx, dy);
            }
            if (sourcePart.renderNodesForGlass != null) {
                sourcePart.renderNodesForGlass.onScrolled(dx, dy);
            }
        }
    }



    // The chat backdrop skips the saturation boost in both modes.
    private final RenderNode[] resultRenderNodes;

    long lastHash;

    private boolean invalidateResultRenderNodes(int width, int height) {
        boolean ignoreHashCheck = false;
        long hash = 0;

        hash = MediaDataController.calcHash(hash, width);
        hash = MediaDataController.calcHash(hash, height);

        for (int a = 0; a < resultRenderNodes.length; a++) {
            RenderNode renderNode = resultRenderNodes[a];
            hash = MediaDataController.calcHash(hash, renderNode.getUniqueId());
            for (int b = 0; b < rectRenderNodesCount; b++) {
                final SourcePart sourcePart = rectRenderNodes.get(b);
                final RenderNode rn = getRenderNode(a, b);

                hash = MediaDataController.calcHash(hash, sourcePart.position.left);
                hash = MediaDataController.calcHash(hash, sourcePart.position.top);
                hash = MediaDataController.calcHash(hash, sourcePart.position.right);
                hash = MediaDataController.calcHash(hash, sourcePart.position.bottom);
                hash = MediaDataController.calcHash(hash, rn.getUniqueId());
            }
            if (!renderNode.hasDisplayList()) {
                ignoreHashCheck = true;
            }
        }

        if (hash == lastHash && !ignoreHashCheck) {
            return false;
        }

        lastHash = hash;

        for (int a = 0; a < resultRenderNodes.length; a++) {
            RenderNode renderNode = resultRenderNodes[a];
            renderNode.setPosition(0, 0, width, height);
            Canvas canvas = renderNode.beginRecording(width, height);

            for (int b = 0; b < rectRenderNodesCount; b++) {
                final SourcePart sourcePart = rectRenderNodes.get(b);
                canvas.save();
                canvas.translate(sourcePart.position.left, sourcePart.position.top);

                final RenderNode rn = getRenderNode(a, b);
                canvas.drawRenderNode(rn);
                canvas.restore();
            }

            renderNode.endRecording();
        }

        return true;
    }

    private RenderNode getRenderNode(int a, int b) {
        final SourcePart sourcePart = rectRenderNodes.get(b);
        if (isLiquidGlassEnabled && sourcePart.renderNodesForGlass != null) {
            if (a == 3) {
                return (sourcePart.renderNodesForGlass.renderNodeRestored[0]);
            } else if (a == 0) {
                return (sourcePart.renderNodesForGlass.renderNodeRestored[sourcePart.renderNodesForGlass.renderNodeRestored.length - 1]);
            } else {
                return (sourcePart.renderNodesForBlur.renderNodeRestored[0]);
            }
        } else {
            return (sourcePart.renderNodesForBlur.renderNodeRestored[Math.min(a, sourcePart.renderNodesForBlur.renderNodeRestored.length - 1)]);
        }
    }

    private final RectF tmpRectF = new RectF();
    private final Blur3HashImpl builder = new Blur3HashImpl();

    public boolean invalidateResultRenderNodes(IBlur3Capture capture, int width, int height) {
        int updatedCount = 0;
        for (int a = 0; a < rectRenderNodesCount; a++) {
            final SourcePart sourcePart = rectRenderNodes.get(a);
            final Rect position = sourcePart.position;
            tmpRectF.set(position);

            builder.start();
            capture.captureCalculateHash(builder, tmpRectF);
            final long hash = builder.get();

            if (!builder.isUnsupported() && sourcePart.lastHash == hash && sourcePart.renderNode.hasDisplayList()) {
                continue;
            }

            sourcePart.lastHash = hash;

            Canvas c = beginRecordingRect(a);
            c.save();
            c.translate(-position.left, -position.top);

            capture.capture(c, tmpRectF);
            c.restore();
            endRecordingRect();

            updatedCount++;
        }

        if (updatedCount > 0) {
            return invalidateResultRenderNodes(width, height);
        }
        return false;
    }

    private class SourcePart {
        final RenderNode renderNode = new RenderNode(null);
        final DownscaledRenderNode renderNodesForBlur;
        final @Nullable DownscaledRenderNode renderNodesForGlass;
        private @Nullable DownscaledRenderNode renderNodesForScrollBlur;
        final Rect position = new Rect();
        long lastHash;

        private SourcePart() {
            final int extraEffects = !chatBackdrop && !simpleMode ? 1 : 0;
            if (isLiquidGlassEnabled) {
                renderNodesForGlass = new DownscaledRenderNode("glass", extraEffects, true);
                // Use a smaller intermediate image for the wider chat blur.
                // Keep the text, controls and optical layer at their original resolution.
                final int scale = chatBackdrop ? 8 : 4;
                renderNodesForGlass.setScale(scale, scale);
                applyBackdropBlur(renderNodesForGlass, dpf2(chatBackdrop ? 18f : 6f));

                renderNodesForBlur = new DownscaledRenderNode("blur", 0);
                renderNodesForBlur.setScale(8, 8);
                renderNodesForBlur.setPrimaryEffectBlur(dpf2(40 - 1.66f));
            } else {
                renderNodesForBlur = new DownscaledRenderNode("blur", extraEffects);
                renderNodesForBlur.setScale(allowNoiseSuppress ? 16 : 8, allowNoiseSuppress ? 16 : 8);
                applyBackdropBlur(renderNodesForBlur, dpf2(40));
                renderNodesForGlass = null;
            }
        }

        private void applyBackdropBlur(DownscaledRenderNode node, float radius) {
            if (chatBackdrop) {
                node.setPrimaryEffectBlur(radius);
            } else if (simpleMode) {
                node.setPrimaryEffectBlur(radius, RenderNodeEffects.getSaturationX3RenderEffect());
            } else {
                node.setPrimaryEffectBlur(radius);
                node.setSecondaryEffect(0, RenderNodeEffects.getSaturationX3RenderEffect());
            }
        }

        /** Whether it moved. */
        private boolean setPosition(RectF position) {
            final int left = roundDown(position.left, 16);
            final int top = roundDown(position.top, 16);
            final int right = roundUp(position.right, 16);
            final int bottom = roundUp(position.bottom, 16);
            if (this.position.left == left && this.position.top == top && this.position.right == right && this.position.bottom == bottom) {
                return false;
            }
            this.position.set(left, top, right, bottom);
            return true;
        }

        public void invalidate() {
            if (scrollBlurRequested) {
                if (renderNodesForScrollBlur == null) {
                    final int scale = getDownsample(DRAW_SCROLL_BLUR);
                    renderNodesForScrollBlur = new DownscaledRenderNode("scroll-blur", 0);
                    renderNodesForScrollBlur.setScale(scale, scale);
                    renderNodesForScrollBlur.setPrimaryEffectBlur(dpf2(7));
                }
                renderNodesForScrollBlur.invalidateRenderNodes(renderNode);
            }
            if (renderNodesForGlass != null) {
                renderNodesForGlass.invalidateRenderNodes(renderNode);
                renderNodesForBlur.invalidateRenderNodes(renderNodesForGlass.renderNodeRestored[0]);
            } else {
                renderNodesForBlur.invalidateRenderNodes(renderNode);
            }
        }
    }

    private static int roundDown(float value, int N) {
        return Math.round(value - value % N);
    }

    public static int roundUp(float value, int N) {
        return Math.round(value + (N - value % N));
    }


    private final ArrayList<SourcePart> rectRenderNodes = new ArrayList<>();
    private int rectRenderNodesCount;

    public int getRenderNodesCount() {
        return rectRenderNodesCount;
    }

    private int positionsGeneration;

    /**
     * glassGram: changes whenever the captured areas move or come and go. What is drawn of them is
     * placed at their positions: a picture holding it (the Liquid Glass library's buttons record
     * their glass into their own) has to be drawn again, or it shows the new captures at the old
     * places, what is under the glass shifted.
     */
    public int getPositionsGeneration() {
        return positionsGeneration;
    }

    public void setupRenderNodes(GlassPositionsArray positions) {
        boolean changed = rectRenderNodesCount != positions.size();
        rectRenderNodesCount = positions.size();

        while (rectRenderNodesCount > rectRenderNodes.size()) {
            rectRenderNodes.add(new SourcePart());
        }

        for (int a = 0; a < rectRenderNodesCount; a++) {
            changed |= rectRenderNodes.get(a).setPosition(positions.get(a));
        }
        if (changed) {
            positionsGeneration++;
        }
    }

    public void setupRenderNodes(List<RectF> positions, int count) {
        boolean changed = rectRenderNodesCount != count;
        rectRenderNodesCount = count;

        while (rectRenderNodesCount > rectRenderNodes.size()) {
            rectRenderNodes.add(new SourcePart());
        }

        for (int a = 0; a < rectRenderNodesCount; a++) {
            changed |= rectRenderNodes.get(a).setPosition(positions.get(a));
        }
        if (changed) {
            positionsGeneration++;
        }
    }

    private int recordingIndex;
    private Rect recordingPos;

    private RecordingCanvas beginRecordingRect(int index) {
        if (recordingPos != null) {
            throw new IllegalStateException();
        }


        final SourcePart sourcePart = rectRenderNodes.get(index);
        Rect rectF = sourcePart.position;

        recordingPos = rectF;
        recordingIndex = index;

        final int width = rectF.width() / k;
        final int height = rectF.height() / k;

        sourcePart.renderNode.setPosition(0, 0, width, height);
        RecordingCanvas c = sourcePart.renderNode.beginRecording(width, height);
        c.scale(1f / k, 1f / k);
        return c;
    }

    private void endRecordingRect() {
        if (recordingPos == null) {
            throw new IllegalStateException();
        }

        final SourcePart sourcePart = rectRenderNodes.get(recordingIndex);
        sourcePart.renderNode.endRecording();
        sourcePart.invalidate();

        recordingPos = null;
    }

    public void drawDebugPositions(Canvas canvas) {
        for (int b = 0; b < rectRenderNodesCount; b++) {
            final SourcePart sourcePart = rectRenderNodes.get(b);
            canvas.drawRect(sourcePart.position, Theme.DEBUG_GREEN_STROKE);
        }
    }
}
