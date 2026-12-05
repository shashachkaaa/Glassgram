package org.telegram.liquidglass.catalog

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.spring
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastCoerceIn
import androidx.compose.ui.util.fastRoundToInt
import androidx.compose.ui.util.lerp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import org.telegram.liquidglass.glassOuterShadow
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.InnerShadow
import com.kyant.backdrop.shadow.Shadow
import com.kyant.shapes.Capsule
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.sign

@Composable
fun LiquidBottomTabs(
    selectedTabIndex: () -> Int,
    onTabSelected: (index: Int) -> Unit,
    backdrop: Backdrop,
    tabsCount: Int,
    modifier: Modifier = Modifier,
    accentColor: Color = Color.Unspecified,
    stiffness: Float = 1000f,
    blurs: Boolean = true,
    refracts: Boolean = true,
    containerColor: Color = Color.Unspecified,
    isLightTheme: Boolean = !isSystemInDarkTheme(),
    barHeight: Dp = 64f.dp,
    // How much wider the bar gets under the finger
    barGrowth: Dp = 16f.dp,
    // How much the pressed drop grows on each axis; unspecified is the catalog's 78/56 scale,
    // made for icons: a drop as wide as a word would grow by tens of dp sideways
    dropGrowth: Dp = Dp.Unspecified,
    dropLensHeight: Dp = 10f.dp,
    dropLensAmount: Dp = 14f.dp,
    dropChromaticAberration: Boolean = true,
    // Drawn above the drop, in the same slots as the tabs and inside the bar's capsule: what must
    // keep its own colors under the drop and not be clipped by a slot (the tabs' unread badges)
    overlay: (@Composable RowScope.() -> Unit)? = null,
    content: @Composable RowScope.() -> Unit
) {
    val indicatorHeight = barHeight - 8f.dp
    @Suppress("NAME_SHADOWING")
    val accentColor =
        if (accentColor.isSpecified) accentColor
        else if (isLightTheme) Color(0xFF0088FF)
        else Color(0xFF0091FF)
    // Своя заливка нужна, когда размытия нет: сквозь родные 0.4 просвечивал бы
    // список, и капсула перестала бы читаться как отдельная поверхность
    @Suppress("NAME_SHADOWING")
    val containerColor =
        if (containerColor.isSpecified) containerColor
        else if (isLightTheme) Color(0xFFFAFAFA).copy(0.4f)
        else Color(0xFF121212).copy(0.4f)

    val tabsBackdrop = rememberLayerBackdrop()

    BoxWithConstraints(
        modifier,
        contentAlignment = Alignment.CenterStart
    ) {
        val density = LocalDensity.current
        val tabWidth = with(density) {
            (constraints.maxWidth.toFloat() - 8f.dp.toPx()) / tabsCount
        }

        val offsetAnimation = remember { Animatable(0f) }
        val panelOffset by remember(density) {
            derivedStateOf {
                val fraction = (offsetAnimation.value / constraints.maxWidth).fastCoerceIn(-1f, 1f)
                with(density) {
                    4f.dp.toPx() * fraction.sign * EaseOut.transform(abs(fraction))
                }
            }
        }

        val isLtr = LocalLayoutDirection.current == LayoutDirection.Ltr
        val animationScope = rememberCoroutineScope()
        var currentIndex by remember(selectedTabIndex) {
            mutableIntStateOf(selectedTabIndex())
        }
        // Отпускание пальца приходит сюда и после обычного тапа, без единого
        // движения. Оригинал в этом случае всё равно возвращал индекс туда, где
        // капля была, и это гонялось с обработчиком нажатия: капля ехала к новому
        // пункту, дёргалась назад и ехала снова. В LiquidToggle такая защита у
        // библиотеки есть, во вкладках её забыли
        var didDrag by remember { mutableStateOf(false) }
        val dampedDragAnimation = remember(animationScope) {
            DampedDragAnimation(
                animationScope = animationScope,
                initialValue = selectedTabIndex().toFloat(),
                valueRange = 0f..(tabsCount - 1).toFloat(),
                visibilityThreshold = 0.001f,
                initialScale = 1f,
                pressedScale = DROP_PRESSED_SCALE,
                stiffness = stiffness,
                onDragStarted = {},
                onDragStopped = {
                    if (didDrag) {
                        val targetIndex =
                            targetValue.fastRoundToInt().fastCoerceIn(0, tabsCount - 1)
                        currentIndex = targetIndex
                        animateToValue(targetIndex.toFloat())
                        didDrag = false
                    }
                    animationScope.launch {
                        offsetAnimation.animateTo(
                            0f,
                            spring(1f, 300f, 0.5f)
                        )
                    }
                },
                onDrag = { _, dragAmount ->
                    if (dragAmount.x != 0f) didDrag = true
                    updateValue(
                        (targetValue + dragAmount.x / tabWidth * if (isLtr) 1f else -1f)
                            .fastCoerceIn(0f, (tabsCount - 1).toFloat())
                    )
                    animationScope.launch {
                        offsetAnimation.snapTo(offsetAnimation.value + dragAmount.x)
                    }
                }
            )
        }
        LaunchedEffect(selectedTabIndex) {
            snapshotFlow { selectedTabIndex() }
                .collectLatest { index ->
                    currentIndex = index
                }
        }
        LaunchedEffect(dampedDragAnimation) {
            snapshotFlow { currentIndex }
                .drop(1)
                .collectLatest { index ->
                    dampedDragAnimation.animateToValue(index.toFloat())
                    onTabSelected(index)
                }
        }

        val interactiveHighlight = remember(animationScope) {
            InteractiveHighlight(
                animationScope = animationScope,
                position = { size, offset ->
                    Offset(
                        if (isLtr) (dampedDragAnimation.value + 0.5f) * tabWidth + panelOffset
                        else size.width - (dampedDragAnimation.value + 0.5f) * tabWidth + panelOffset,
                        size.height / 2f
                    )
                }
            )
        }

        Row(
            Modifier
                .graphicsLayer {
                    translationX = panelOffset
                }
                .drawBackdrop(
                    backdrop = backdrop,
                    shadow = glassOuterShadow(),
                    shape = { Capsule() },
                    effects = {
                        if (blurs) {
                            vibrancy()
                            blur(8f.dp.toPx())
                        }
                        if (refracts) {
                            // depthEffect подмешивает в преломление сдвиг от середины,
                            // а не только по нормали к краю. Стекло от этого читается
                            // толстым: то, что под ним, чуть выпучивается, как под
                            // каплей, а не только заворачивается у кромки
                            lens(24f.dp.toPx(), 24f.dp.toPx(), depthEffect = true)
                        }
                    },
                    layerBlock = {
                        val progress = dampedDragAnimation.pressProgress
                        val scale = lerp(1f, 1f + barGrowth.toPx() / size.width, progress)
                        scaleX = scale
                        scaleY = scale
                    },
                    onDrawSurface = { drawRect(containerColor) }
                )
                .then(interactiveHighlight.modifier)
                .height(barHeight)
                .fillMaxWidth()
                .padding(4f.dp),
            verticalAlignment = Alignment.CenterVertically,
            content = content
        )

        CompositionLocalProvider(
            LocalLiquidBottomTabScale provides {
                lerp(1f, 1.2f, dampedDragAnimation.pressProgress)
            }
        ) {
            Row(
                Modifier
                    .clearAndSetSemantics {}
                    .alpha(0f)
                    .layerBackdrop(tabsBackdrop)
                    .graphicsLayer {
                        translationX = panelOffset
                    }
                    .drawBackdrop(
                        backdrop = backdrop,
                        shadow = glassOuterShadow(),
                        shape = { Capsule() },
                        effects = {
                            val progress = dampedDragAnimation.pressProgress
                            if (blurs) {
                                vibrancy()
                                blur(8f.dp.toPx())
                            }
                            if (refracts) {
                                lens(
                                    24f.dp.toPx() * progress,
                                    24f.dp.toPx() * progress,
                                    depthEffect = true
                                )
                            }
                        },
                        highlight = {
                            val progress = dampedDragAnimation.pressProgress
                            Highlight.Default.copy(alpha = progress)
                        },
                        onDrawSurface = { drawRect(containerColor) }
                    )
                    .then(interactiveHighlight.modifier)
                    .height(indicatorHeight)
                    .fillMaxWidth()
                    .padding(horizontal = 4f.dp)
                    .graphicsLayer(colorFilter = ColorFilter.tint(accentColor)),
                verticalAlignment = Alignment.CenterVertically,
                content = content
            )
        }

        Box(
            Modifier
                .padding(horizontal = 4f.dp)
                .graphicsLayer {
                    translationX =
                        if (isLtr) dampedDragAnimation.value * tabWidth + panelOffset
                        else size.width - (dampedDragAnimation.value + 1f) * tabWidth + panelOffset
                }
                .then(interactiveHighlight.gestureModifier)
                .then(dampedDragAnimation.modifier)
                .drawBackdrop(
                    backdrop = rememberCombinedBackdrop(backdrop, tabsBackdrop),
                    shape = { Capsule() },
                    effects = {
                        // Слой у капли остаётся при любом уровне: в нём лежит ряд
                        // иконок, подкрашенных акцентом, и только благодаря ему
                        // иконка под каплей меняет цвет. Считается тут лишь
                        // преломление, его и снимаем
                        if (refracts) {
                            val progress = dampedDragAnimation.pressProgress
                            lens(
                                dropLensHeight.toPx() * progress,
                                dropLensAmount.toPx() * progress,
                                chromaticAberration = dropChromaticAberration
                            )
                        }
                    },
                    highlight = {
                        val progress = dampedDragAnimation.pressProgress
                        Highlight.Default.copy(alpha = progress)
                    },
                    shadow = glassOuterShadow {
                        val progress = dampedDragAnimation.pressProgress
                        Shadow(alpha = progress)
                    },
                    innerShadow = {
                        val progress = dampedDragAnimation.pressProgress
                        InnerShadow(
                            radius = 8f.dp * progress,
                            alpha = progress
                        )
                    },
                    layerBlock = {
                        if (!dropGrowth.value.isNaN()) {
                            // The same springs, turned into a growth in dp on each side
                            val growth = dropGrowth.toPx()
                            scaleX = 1f + growth / size.width * (dampedDragAnimation.scaleX - 1f) / (DROP_PRESSED_SCALE - 1f)
                            scaleY = 1f + growth / size.height * (dampedDragAnimation.scaleY - 1f) / (DROP_PRESSED_SCALE - 1f)
                        } else {
                            scaleX = dampedDragAnimation.scaleX
                            scaleY = dampedDragAnimation.scaleY
                        }
                        val velocity = dampedDragAnimation.velocity / 10f
                        scaleX /= 1f - (velocity * 0.75f).fastCoerceIn(-0.2f, 0.2f)
                        scaleY *= 1f - (velocity * 0.25f).fastCoerceIn(-0.2f, 0.2f)
                    },
                    onDrawSurface = {
                        val progress = dampedDragAnimation.pressProgress
                        drawRect(
                            if (isLightTheme) Color.Black.copy(0.1f)
                            else Color.White.copy(0.1f),
                            alpha = 1f - progress
                        )
                        drawRect(Color.Black.copy(alpha = 0.03f * progress))
                    }
                )
                .height(indicatorHeight)
                .fillMaxWidth(1f / tabsCount)
        )

        if (overlay != null) {
            CompositionLocalProvider(
                // A tab under the drop is drawn swollen in it: what is over that tab swells too
                LocalLiquidBottomTabOverlayScale provides { index ->
                    val cover = (1f - abs(dampedDragAnimation.value - index)).fastCoerceIn(0f, 1f)
                    lerp(1f, lerp(1f, 1.2f, dampedDragAnimation.pressProgress), cover)
                }
            ) {
                Row(
                    Modifier
                        .clearAndSetSemantics {}
                        .graphicsLayer {
                            translationX = panelOffset
                        }
                        .graphicsLayer {
                            // As the bar grows under the finger
                            val progress = dampedDragAnimation.pressProgress
                            val scale = lerp(1f, 1f + barGrowth.toPx() / size.width, progress)
                            scaleX = scale
                            scaleY = scale
                        }
                        .clip(Capsule())
                        .height(barHeight)
                        .fillMaxWidth()
                        .padding(4f.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    content = overlay
                )
            }
        }
    }
}

/** The scale of what [LiquidBottomTabs] draws over the tab at an index, as the tab is drawn. */
internal val LocalLiquidBottomTabOverlayScale =
    staticCompositionLocalOf<(Int) -> Float> { { 1f } }

private const val DROP_PRESSED_SCALE = 78f / 56f
