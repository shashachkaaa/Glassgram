#!/usr/bin/env python3
"""Materialize the pinned Apache-2.0 Glasmio UI sources and apply the small artwork hook."""
import pathlib
import shutil
import sys
import tempfile
import urllib.request
import zipfile

commit, output = sys.argv[1:]
if commit != "611819ef9d62a65ebe7cff01275d234a450bf958":
    raise SystemExit("Review the Glasmio artwork patch before changing the pinned source.")
output = pathlib.Path(output)
output.parent.mkdir(parents=True, exist_ok=True)

def replace_once(text, old, new):
    if text.count(old) != 1:
        raise RuntimeError("Glasmio source changed at: " + old[:100])
    return text.replace(old, new, 1)

with tempfile.TemporaryDirectory(dir=output.parent) as temp:
    temp = pathlib.Path(temp)
    archive = temp / "glasmio.zip"
    url = f"https://codeload.github.com/NEORUAA/Glasmio/zip/{commit}"
    with urllib.request.urlopen(url, timeout=180) as response, archive.open("wb") as target:
        shutil.copyfileobj(response, target)
    stage = temp / "main"
    stage.mkdir()
    with zipfile.ZipFile(archive) as source:
        for info in source.infolist():
            parts = pathlib.PurePosixPath(info.filename).parts
            if info.is_dir() or not parts or ".." in parts:
                continue
            if parts[1:4] == ("glasmio-ui", "src", "main"):
                dest = stage.joinpath(*parts[4:])
            elif parts[1:] == ("glasmio-scaffold", "src", "main", "java", "io", "github", "neoruaa", "glasmio", "scaffold", "HeaderMotion.kt"):
                # The exact upstream navigation-header oscillator and pulse, shared by
                # the Compose demo and the Android-hosted glassGram header.
                dest = stage.joinpath(*parts[4:])
            elif parts[1:] == ("glasmio-scaffold", "src", "main", "java", "io", "github", "neoruaa", "glasmio", "scaffold", "GlasmioPullToRefreshBox.kt"):
                # The refresh ring and the activity indicator, for Telegram's pull-to-refresh
                # and spinners (see GlasmioRefreshRing appended below).
                dest = stage.joinpath(*parts[4:])
            elif parts[1:] in (("LICENSE",), ("THIRD_PARTY_NOTICES.md",), ("licenses", "Apache-2.0.txt")):
                dest = stage / "resources" / "META-INF" / "glasmio" / "glasmio-ui" / pathlib.Path(*parts[1:])
            else:
                continue
            dest.parent.mkdir(parents=True, exist_ok=True)
            with source.open(info) as inp, dest.open("wb") as out:
                shutil.copyfileobj(inp, out)

    path = stage / "java/io/github/neoruaa/glasmio/ui/GlassBottomBar.kt"
    text = path.read_text(encoding="utf-8")
    # Keep upstream layout, selection, spring, hidden content recording and indicator optics.
    # Only replace the icon primitive when the host supplies its own content.
    marker = "internal val LocalLiquidTabScale = staticCompositionLocalOf { { 1f } }"
    text = replace_once(text, marker, marker + """

/** Optional host artwork, composed inside both the visible and refracted tab content. */
val LocalGlasmioNavigationArtwork = staticCompositionLocalOf<
    (@Composable (Any?, Modifier, Dp) -> Unit)?
> { null }
/** The host transfers only this item’s foreground to its native menu. */
val LocalGlasmioHiddenNavigationItem = staticCompositionLocalOf<Any?> { null }
""")
    start = text.index("private fun <T> NavigationTabContent(")
    icon_start = text.index("    SfIcon(", start)
    icon_end = text.index("\n    Text(", icon_start)
    original = text[icon_start:icon_end]
    modifier_start = original.index("        modifier = Modifier")
    modifier_end = original.rindex(",\n    )")
    modifier = original[modifier_start:modifier_end].replace("        modifier = Modifier", "    val iconModifier = Modifier", 1)
    # Real artwork already carries its own selected tint and avatar colors.
    # Preserve the library's sizing and animation but don't tint it to a monochrome glyph.
    modifier = modifier.replace("colorFilter = selectedColorFilter?.value", "colorFilter = if (customArtwork == null) selectedColorFilter?.value else null")
    # The Telegram unread badge extends outside its icon slot; an offscreen raster
    # of that slot would cut it off. The enclosing native source layer records it instead.
    modifier = modifier.replace("if (rasterizeBeforeScale) compositingStrategy", "if (rasterizeBeforeScale && customArtwork == null) compositingStrategy")
    fallback = original[:modifier_start] + "        modifier = iconModifier,\n    )"
    replacement = (
        "    val customArtwork = LocalGlasmioNavigationArtwork.current\n"
        + modifier + "\n"
        + "    if (customArtwork != null) {\n"
        + "        customArtwork(item.key, iconModifier, ExpandedNavigationIconSize)\n"
        + "    } else {\n"
        + "\n".join("    " + line for line in fallback.splitlines()) + "\n"
        + "    }"
    )
    text = text[:icon_start] + replacement + text[icon_end:]
    # Hide the transferred tab in both the visible and refracted content planes.
    start = text.index("private fun <T> NavigationTabContent(")
    end = text.index("private fun Modifier.navigationTabIconPadding", start)
    section = text[start:end]
    section = replace_once(section, "    val customArtwork = LocalGlasmioNavigationArtwork.current", "    val customArtwork = LocalGlasmioNavigationArtwork.current\n    val hostHidden = LocalGlasmioHiddenNavigationItem.current == item.key")
    section = replace_once(section, "customArtwork(item.key, iconModifier, ExpandedNavigationIconSize)", "customArtwork(item.key, iconModifier.graphicsLayer { if (hostHidden) alpha = 0f }, ExpandedNavigationIconSize)")
    section = replace_once(section, "            .widthIn(max = labelMaxWidth)", "            .widthIn(max = labelMaxWidth)\n            .graphicsLayer { if (hostHidden) alpha = 0f }")
    text = text[:start] + section + text[end:]
    text = replace_once(text, ".then(lensSourceAccentModifier),", ".then(if (LocalGlasmioNavigationArtwork.current == null) lensSourceAccentModifier else Modifier),")

    # The expanded selection lifts into Glasmio's drop as upstream does: pressed and dragged it
    # becomes the lens whose rim refracts and splits the colors.
    # Pressed, the platter swelled by up to 16 pt (a quarter of the compact circle): half of that now.
    text = replace_once(text, "    return navigationPressScale(length, lerp(expandedLift, compactLift, liftProgress), pressProgress)",
        "    return navigationPressScale(length, lerp(expandedLift, compactLift, liftProgress) * .5f, pressProgress)")
    # Report the actual navigation surface, not the invisible full-width host.
    text = replace_once(text, "Box(Modifier.matchParentSize()\n                        .then(commonTransform)", "Box(Modifier.matchParentSize()\n                        .then(commonTransform)\n                        .glassgramSnowSurface(0)")
    text += "\n// Optional host-only collision geometry. Coordinates remain live through layout and transforms.\nval LocalGlasmioSnowSurface = staticCompositionLocalOf<((Int, LayoutCoordinates) -> Unit)?> { null }\n\n@Composable\nfun Modifier.glassgramSnowSurface(index: Int): Modifier {\n    val receiver = LocalGlasmioSnowSurface.current ?: return this\n    return onGloballyPositioned { receiver(index, it) }\n}\n"
    path.write_text(text, encoding="utf-8")
    # Dragged between tabs, the lens widened up to 15% and flattened to 75% of its height:
    # it now stretches by about a third of that.
    tab_motion = stage / "java/io/github/neoruaa/glasmio/ui/NavigationTabMotion.kt"
    tab_motion.write_text(replace_once(tab_motion.read_text(encoding="utf-8"),
        """                minScale = lerp(.90f, .75f, sizeFraction),
                maxScale = lerp(1.10f, 1.15f, sizeFraction),""",
        """                minScale = lerp(.96f, .91f, sizeFraction),
                maxScale = lerp(1.03f, 1.05f, sizeFraction),"""), encoding="utf-8")
    # Expose external dismissal for Java-hosted cascading menus while retaining
    # upstream's own close(), child animation and anchor restoration.
    # The adaptive slider's thumb travels between the centers of the first and last thirds,
    # but a touch was read across the whole track: a tap at the end stopped at ~5/6 and a drag
    # led the thumb at 2/3 of the finger. Read the touch along the thumb's own travel.
    slider = stage / "java/io/github/neoruaa/glasmio/ui/GlasmioAdaptiveSlider.kt"
    slider.write_text(replace_once(slider.read_text(encoding="utf-8"),
        "draft = adaptiveInteractionValue((logical(x) - cell.left) / cell.width.coerceAtLeast(1f), currentDiscrete)",
        "draft = adaptiveInteractionValue(((logical(x) - cell.left - g.unit * .5f) /\n"
        "                                (cell.width - g.unit).coerceAtLeast(1f)).coerceIn(0f, 1f), currentDiscrete)"),
        encoding="utf-8")
    # Segments as wide as their titles: Telegram's tabs ("Posts", "Archived Posts", "Gifts") keep
    # their words whole in the same control as the folders. segmentWeights sizes the cells; the
    # thumb and the lens it becomes move between cells of their own widths, a drag goes by the
    # cell under it. Without it the cells stay equal, as upstream.
    controls = stage / "java/io/github/neoruaa/glasmio/ui/GlassControls.kt"
    text = controls.read_text(encoding="utf-8")
    start = text.index("fun <T> GlasmioSegmentedControl(")
    end = text.index("private fun <T> androidx.compose.foundation.layout.RowScope.SegmentedTabContent(", start)
    section = text[start:end]
    section = replace_once(section,
        "    itemContent: (@Composable BoxScope.(value: T, selected: Boolean) -> Unit)? = null,\n) {",
        "    itemContent: (@Composable BoxScope.(value: T, selected: Boolean) -> Unit)? = null,\n"
        "    segmentWeights: List<Float>? = null,\n) {")
    section = replace_once(section,
        "        val tabWidthPx = contentWidthPx / items.size\n",
        "        val tabWidthPx = contentWidthPx / items.size\n"
        "        val cellWeights = segmentWeights?.takeIf { w -> w.size == items.size && w.all { it > 0f } }\n"
        "        val weightSum = cellWeights?.sum() ?: items.size.toFloat()\n"
        "        val cellWidths = FloatArray(items.size) { (cellWeights?.get(it) ?: 1f) / weightSum * contentWidthPx }\n"
        "        val cellStarts = FloatArray(items.size).also { starts ->\n"
        "            var x = 0f\n"
        "            for (i in starts.indices) { starts[i] = x; x += cellWidths[i] }\n"
        "        }\n"
        "        val currentCellWidths by rememberUpdatedState(cellWidths)\n"
        "        // The cell at a position between two of them, as the thumb passes from one to the other\n"
        "        fun cellWidthAt(widths: FloatArray, value: Float): Float {\n"
        "            val i = value.toInt().coerceIn(0, widths.lastIndex)\n"
        "            val next = (i + 1).coerceAtMost(widths.lastIndex)\n"
        "            return widths[i] + (widths[next] - widths[i]) * (value - i).coerceIn(0f, 1f)\n"
        "        }\n"
        "        fun cellStartAt(value: Float): Float {\n"
        "            val i = value.toInt().coerceIn(0, cellStarts.lastIndex)\n"
        "            val next = (i + 1).coerceAtMost(cellStarts.lastIndex)\n"
        "            val ltr = cellStarts[i] + (cellStarts[next] - cellStarts[i]) * (value - i).coerceIn(0f, 1f)\n"
        "            return if (isLtr) ltr else contentWidthPx - ltr - cellWidthAt(cellWidths, value)\n"
        "        }\n")
    section = replace_once(section,
        "(targetValue + dragAmount.x / currentTabWidthPx * if (isLtr) 1f else -1f)",
        "(targetValue + dragAmount.x / cellWidthAt(currentCellWidths, targetValue).coerceAtLeast(1f) * if (isLtr) 1f else -1f)")
    section = replace_once(section,
        "                        translationX = trackPaddingPx + visualIndex * tabWidthPx\n",
        "                        translationX = trackPaddingPx + cellStartAt(animation.value)\n")
    section = replace_once(section,
        "                    translationX = 2.dp.toPx() + visualIndex * tabWidthPx\n",
        "                    translationX = 2.dp.toPx() + cellStartAt(animation.value)\n")
    old_width = "val width = indicatorWidthPx.fastRoundToInt()"
    if section.count(old_width) != 2:
        raise SystemExit("GlasmioSegmentedControl: indicator width")
    section = section.replace(old_width,
        "val width = (cellWidthAt(cellWidths, animation.value) - 4.dp.toPx()).coerceAtLeast(1f).fastRoundToInt()")
    old_call = "            SegmentedTabContent(\n                items = items,\n"
    if section.count(old_call) != 2:
        raise SystemExit("GlasmioSegmentedControl: content calls")
    section = section.replace(old_call, "            SegmentedTabContent(\n                weights = cellWidths,\n                items = items,\n")
    # Telegram's folder/profile/search tabs are a single navigation-glass capsule,
    # not the opaque settings segmented control. Keep the thumb flat while dragging.
    section = replace_once(section,
        "    segmentWeights: List<Float>? = null,\n",
        "    segmentWeights: List<Float>? = null,\n    glassTrack: Boolean = false,\n")
    section = replace_once(section,
        "        val isLifted by remember(animation) { derivedStateOf { animation.pressProgress > 0.0001f } }\n",
        "        val isLifted by remember(animation, glassTrack) { derivedStateOf { !glassTrack && animation.pressProgress > 0.0001f } }\n")
    section = replace_once(section,
        "        // 1. Record the actual track independently from both label planes while lifted.\n",
        "        val trackShadows = rememberNavigationInnerShadows(true)\n"
        "        val trackSurface = if (glassTrack) Modifier.navigationGlassBackground(\n"
        "            backdrop = backdrop,\n"
        "            shape = { Capsule() },\n"
        "            containerColor = if (isLight) Color.White else Color(0xFF202020),\n"
        "            navigationMaterial = appearance.usesBackdrop,\n"
        "            innerShadows = trackShadows,\n"
        "            isDark = !isLight,\n"
        "            appearance = appearance,\n"
        "        ) else Modifier.clip(Capsule()).background(trackColor)\n"
        "        // 1. Record the actual track independently from both label planes while lifted.\n")
    section = replace_once(section,
        "                .clip(Capsule())\n                .background(trackColor),",
        "                .then(trackSurface),")
    section = replace_once(section,
        "                        val velocity = animation.velocity / 10f\n",
        "                        val velocity = if (glassTrack) 0f else animation.velocity / 10f\n")
    section = replace_once(section,
        "                            if (appearance.usesRefraction) animation.pressProgress else 0f\n",
        "                            if (appearance.usesRefraction && !glassTrack) animation.pressProgress else 0f\n")
    text = text[:start] + section + text[end:]
    start = text.index("private fun <T> androidx.compose.foundation.layout.RowScope.SegmentedTabContent(")
    end = text.index("\n}\n", start)
    section = text[start:end]
    section = replace_once(section,
        "SegmentedTabContent(\n    items: List<Pair<T, String>>,",
        "SegmentedTabContent(\n    weights: FloatArray? = null,\n    items: List<Pair<T, String>>,")
    section = replace_once(section, "                .weight(1f)\n", "                .weight(weights?.getOrNull(index)?.coerceAtLeast(.001f) ?: 1f)\n")
    text = text[:start] + section + text[end:]
    controls.write_text(text, encoding="utf-8")
    cascade = stage / "java/io/github/neoruaa/glasmio/ui/IosCascadingMenu.kt"
    text = cascade.read_text(encoding="utf-8")
    text = replace_once(text,
        "    separatorHeight: Dp = 12.dp,\n) {\n    var open",
        "    separatorHeight: Dp = 12.dp,\n    hostVisible: Boolean = true,\n    onNearEnd: (() -> Unit)? = null,\n    onHostAnchorHidden: ((Boolean) -> Unit)? = null,\n) {\n    var open")
    text = replace_once(text,
        "    GlasmioMenu(\n        expanded = open,",
        "    LaunchedEffect(hostVisible) { if (!hostVisible) close() }\n\n    GlasmioMenu(\n        expanded = open,")
    text = replace_once(text,
        "        menuAnchorState = menuAnchorState,\n",
        "        menuAnchorState = menuAnchorState,\n        onHostAnchorHidden = onHostAnchorHidden,\n")
    # Let the Android profile music provider fetch more tracks as the native list scrolls.
    text = replace_once(text,
        "    val menuScroll = rememberScrollState()\n",
        """    val menuScroll = rememberScrollState()
    val nearEndCallback = androidx.compose.runtime.rememberUpdatedState(onNearEnd)
    LaunchedEffect(menuScroll, items.size) {
        snapshotFlow {
            menuScroll.maxValue != Int.MAX_VALUE && menuScroll.maxValue - menuScroll.value <= 96.dp.roundToPx()
        }.collect { nearEnd -> if (nearEnd) nearEndCallback.value?.invoke() }
    }
""".replace("96.dp.roundToPx()", "with(density) { 96.dp.roundToPx() }"))
    # Native custom Android icons are 24dp. Keep the standard 20dp SF glyphs,
    # but give both the same gutter so non-square drawables preserve their aspect.
    menus = stage / "java/io/github/neoruaa/glasmio/ui/IosMenus.kt"
    menu_text = menus.read_text(encoding="utf-8")
    menu_text = replace_once(menu_text,
        "Box(Modifier.width(20.dp).clearAndSetSemantics {}, contentAlignment = Alignment.Center) {",
        "Box(Modifier.width(24.dp).clearAndSetSemantics {}, contentAlignment = Alignment.Center) {")
    # Android owns the real source View, not the Compose portal. Put its
    # visibility in the same window handoff transaction as Glasmio's source lease.
    menu_text = replace_once(menu_text,
        "    anchorEnabled: Boolean = true,\n",
        "    anchorEnabled: Boolean = true,\n    onHostAnchorHidden: ((Boolean) -> Unit)? = null,\n")
    menu_text = replace_once(menu_text,
        "showMenuAnchorPreview(hostView, view, sourceAnchor)",
        "showMenuAnchorPreview(hostView, view, sourceAnchor, onHostAnchorHidden)")
    menu_text = replace_once(menu_text,
        "restoreMenuAnchor(hostView, closingView, sourceAnchor)",
        "restoreMenuAnchor(hostView, closingView, sourceAnchor, onHostAnchorHidden)")
    menu_text = replace_once(menu_text,
        "private suspend fun showMenuAnchorPreview(sourceView: View, popupView: View, anchor: GlasmioMenuAnchorState) {",
        "private suspend fun showMenuAnchorPreview(sourceView: View, popupView: View, anchor: GlasmioMenuAnchorState, onHostAnchorHidden: ((Boolean) -> Unit)?) {")
    menu_text = replace_once(menu_text,
        "                Snapshot.withMutableSnapshot { anchor.hideLiveSource() }\n                popupView.alpha = 1f",
        "                Snapshot.withMutableSnapshot { anchor.hideLiveSource() }\n                onHostAnchorHidden?.invoke(true)\n                popupView.alpha = 1f")
    menu_text = replace_once(menu_text,
        "    Snapshot.withMutableSnapshot { anchor.hideLiveSource() }\n}",
        "    Snapshot.withMutableSnapshot { anchor.hideLiveSource() }\n    onHostAnchorHidden?.invoke(true)\n}")
    menu_text = replace_once(menu_text,
        "private suspend fun restoreMenuAnchor(sourceView: View, popupView: View, anchor: GlasmioMenuAnchorState) {",
        "private suspend fun restoreMenuAnchor(sourceView: View, popupView: View, anchor: GlasmioMenuAnchorState, onHostAnchorHidden: ((Boolean) -> Unit)?) {")
    menu_text = replace_once(menu_text,
        "                Snapshot.withMutableSnapshot { anchor.restoreLiveSource() }\n                popupView.alpha = 0f",
        "                Snapshot.withMutableSnapshot { anchor.restoreLiveSource() }\n                onHostAnchorHidden?.invoke(false)\n                popupView.alpha = 0f")
    menu_text = replace_once(menu_text,
        "        awaitMenuWindowFrame(sourceView) { Snapshot.withMutableSnapshot { anchor.restoreLiveSource() } }",
        "        awaitMenuWindowFrame(sourceView) {\n            Snapshot.withMutableSnapshot { anchor.restoreLiveSource() }\n            onHostAnchorHidden?.invoke(false)\n        }")
    menu_text = replace_once(menu_text,
        "    popupView.alpha = 0f\n}\n\nprivate suspend fun awaitMenuWindowFrame",
        "    onHostAnchorHidden?.invoke(false)\n    popupView.alpha = 0f\n}\n\nprivate suspend fun awaitMenuWindowFrame")
    menus.write_text(menu_text, encoding="utf-8")
    cascade.write_text(text, encoding="utf-8")
    # Reuse the demo's actual navigation HeaderGroup and HeaderSide, not an
    # approximation of the spring, rim, or foreground rendering in Java.
    with zipfile.ZipFile(archive) as source:
        header_suffix = "/glasmio-scaffold/src/main/java/io/github/neoruaa/glasmio/scaffold/GlasmioNavigationScaffold.kt"
        header_paths = [name for name in source.namelist() if name.endswith(header_suffix)]
        if len(header_paths) != 1:
            raise RuntimeError("Pinned Glasmio navigation scaffold source not found")
        header = source.read(header_paths[0]).decode("utf-8")
    imports = header[:header.index("/** Navigation adapters")]
    specs = header[header.index("data class GlasmioHeaderGroup("):header.index("private class HeaderOverflowState")]
    specs = replace_once(specs, "    val search: GlasmioHeaderSearchState? = null,\n", "")
    specs = replace_once(specs, "    val overflowSystemName: String? = null,\n", "    val overflowSystemName: String? = null,\n    val hostedSurfaceColor: Color? = null,\n    val hostedWidthPx: Int? = null,\n    val hostedLeftPx: Int? = null,\n    val hostedFrostRadius: Dp? = null,\n    val hostedFaceFill: Color? = null,\n")
    tracks = header[header.index("private data class LayerKey("):header.index("@Composable\nprivate fun GlasmioNavigationHeader(")]
    groups = header[header.index("@Composable\nprivate fun HeaderSide("):]
    start = groups.index("    val search = owner?.search")
    end = groups.index("    val presentationBoundsProvider", start)
    # This host has no search field; leave the exact normal group implementation.
    groups = groups[:start] + "    val searchOwnsSurface = false\n" + groups[end:]
    groups = replace_once(groups, "            .onGloballyPositioned { coordinates -> search?.sourceBounds = coordinates.boundsInWindow() }\n", "")
    groups = replace_once(groups, "    progress: Float, tracking: Boolean, onEndpoints: (Int, Int) -> Unit, onGone: () -> Unit,\n", "    progress: Float, tracking: Boolean, onEndpoints: (Int, Int) -> Unit, onGone: () -> Unit,\n    onSettled: () -> Unit = {},\n    staticArtwork: Boolean = false,\n    hostedHeightPx: Float? = null,\n")
    groups = replace_once(groups, "        state.lastTick = 0L\n    }", "        state.lastTick = 0L\n        onSettled()\n    }")
    # Android endpoint artwork is an immutable bitmap for the lifetime of a host frame.
    # Retain the native opacity, blur and transform, but don't re-record the same pixels
    # every spring tick. Regular Glasmio groups keep their live content recording policy.
    groups = replace_once(groups,
        "if (!recorded[0] || layer.visibility.target > 0f || foreground.size != targetSize) {",
        "if (!recorded[0] || (!staticArtwork && layer.visibility.target > 0f) || foreground.size != targetSize) {")
    # Keep actual Android endpoint dimensions, instead of the demo's fixed metrics.
    groups = replace_once(groups,
        "    val height = with(density) { 44.dp.toPx() }",
        "    val height = hostedHeightPx?.coerceAtLeast(1f) ?: with(density) { 44.dp.toPx() }")
    groups = replace_once(groups,
        ".defaultMinSize(minWidth = 44.dp).height(44.dp)",
        ".defaultMinSize(minWidth = with(density) { (layer.action.hostedWidthPx ?: 44.dp.roundToPx()).toDp() }).height(with(density) { height.toDp() })")
    groups = replace_once(groups,
        "measurables[index].measure(if (layer.visibility.target == 0f && layer.width > 0) {",
        "measurables[index].measure(if (layer.action.hostedWidthPx != null) {\n                Constraints.fixed(layer.action.hostedWidthPx!!.coerceIn(1, constraints.maxWidth.coerceAtLeast(1)), height.roundToInt())\n            } else if (layer.visibility.target == 0f && layer.width > 0) {")
    groups = replace_once(groups,
        "                positions[identity.action] = x\n                x += state.measuredWidths[identity] ?: 0\n                if (index < keys.lastIndex) x += 8.dp.toPx()",
        """                val hosted = (from?.actions.orEmpty() + targetActions).firstOrNull {
                    LayerKey(it.key, it.visualKey) == identity
                }?.hostedLeftPx
                if (hosted != null) x = hosted.toFloat()
                positions[identity.action] = x
                x += state.measuredWidths[identity] ?: 0
                if (hosted == null && index < keys.lastIndex) x += 8.dp.toPx()""")
    # The hosted pieces stand in for the live header's own capsules for a page's slide: their
    # glass is the one those are drawn with (LiquidButton: the uncoated optical path, the
    # backdrop's own colors), not Navigation's coated material, which is whiter and frostier
    # and jumped at both ends of the slide. A source action's tint (Telegram's compose button) stays.
    groups = replace_once(groups,
        "                        style = GlassSurfaceStyle.Navigation,\n                        enabled = ownsInteraction",
        "                        style = GlassSurfaceStyle.Navigation,\n"
        "                        navigationSurfaceColor = action.hostedSurfaceColor\n"
        "                            ?: if (LocalGlassAppearance.current.reduceTransparency) null else Color.Transparent,\n"
        "                        navigationSurfaceAlphaMultiplier = 1f,\n"
        "                        material = if (action.hostedSurfaceColor == null && LocalGlassAppearance.current.reduceTransparency)\n"
        "                            NavigationGlassMaterial.RegularSmall else null,\n"
        "                        frostRadius = action.hostedFrostRadius,\n"
        "                        preserveBackdropColors = true,\n"
        "                        enabled = ownsInteraction")
    # The live capsules' coat towards Tinted (the "Glass material" settings), as LiquidButton draws it.
    groups = replace_once(groups,
        "                        if (ownsInteraction) Box(Modifier.matchParentSize().semantics { contentDescription = action.contentDescription })\n",
        "                        action.hostedFaceFill?.let {\n"
        "                            Box(Modifier.matchParentSize().background(it, androidx.compose.foundation.shape.RoundedCornerShape(percent = 50)))\n"
        "                        }\n"
        "                        if (ownsInteraction) Box(Modifier.matchParentSize().semantics { contentDescription = action.contentDescription })\n")
    hosted = stage / "java/io/github/neoruaa/glasmio/scaffold/HostedHeaderGroups.kt"
    hosted.parent.mkdir(parents=True, exist_ok=True)
    hosted.write_text(imports + specs + tracks + groups + """

/** Android View hosts only supply the original icon/title content and endpoint placement. */
@Composable
fun GlasmioHostedHeaderGroup(
    from: GlasmioHeaderGroup?, to: GlasmioHeaderGroup?,
    progress: Float, tracking: Boolean, heightPx: Float, onSettled: () -> Unit,
) {
    val fallback = to ?: from ?: return
    HeaderGroup(from, to, if (progress < .5f) from else to, fallback, progress, tracking,
        onEndpoints = { _, _ -> }, onGone = {}, onSettled = onSettled, staticArtwork = true, hostedHeightPx = heightPx)
}
""", encoding="utf-8")
    # The demo's own bottom bar with the detached trailing (search) circle and its compact
    # morph. Only the navigation part is taken: the floating search field stays the host's.
    with zipfile.ZipFile(archive) as source:
        search_suffix = "/glasmio-scaffold/src/main/java/io/github/neoruaa/glasmio/scaffold/GlasmioFloatingSearch.kt"
        search_paths = [name for name in source.namelist() if name.endswith(search_suffix)]
        if len(search_paths) != 1:
            raise RuntimeError("Pinned Glasmio floating search source not found")
        floating = source.read(search_paths[0]).decode("utf-8")
    nav_start = floating.index("/**\n * A navigation item can share the main capsule")
    nav_end = floating.index("private fun Context.findActivity")
    navigation = stage / "java/io/github/neoruaa/glasmio/scaffold/NavigationBarWithTrailingItem.kt"
    nav_text = floating[:floating.index("/**")] + floating[nav_start:nav_end]
    nav_text = replace_once(nav_text, "import io.github.neoruaa.glasmio.ui.NavigationBarSurfaceHeight", "import io.github.neoruaa.glasmio.ui.NavigationBarSurfaceHeight\nimport io.github.neoruaa.glasmio.ui.glassgramSnowSurface")
    nav_text = replace_once(nav_text, "                .onGloballyPositioned { coordinates ->\n                    if (itemActive) onBoundsChanged?.invoke(coordinates.boundsInWindow())", "                .then(if (itemActive) Modifier.glassgramSnowSurface(1) else Modifier)\n                .onGloballyPositioned { coordinates ->\n                    if (itemActive) onBoundsChanged?.invoke(coordinates.boundsInWindow())")
    navigation.write_text(nav_text, encoding="utf-8")
    # Search morph replaces the navigation capsule with a field and separate cancel control.
    search_toolbar = stage / "java/io/github/neoruaa/glasmio/ui/IosToolbars.kt"
    search_text = search_toolbar.read_text(encoding="utf-8")
    search_text = replace_once(search_text, "Modifier.weight(1f).height(48.dp).testTag(\"GlasmioSearchFieldSurface\")", "Modifier.weight(1f).height(48.dp).testTag(\"GlasmioSearchFieldSurface\").glassgramSnowSurface(2)")
    search_text = replace_once(search_text, "Modifier.size(48.dp).testTag(\"GlasmioSearchCancelSurface\")", "Modifier.size(48.dp).testTag(\"GlasmioSearchCancelSurface\").glassgramSnowSurface(3)")
    search_toolbar.write_text(search_text, encoding="utf-8")
    # The Tapback picker's balloon (its RegularMedium material and its silhouette: the pill and
    # the tail's lobes joined by the balloon's bridges) for a host that lays out and animates its
    # own picker, as Telegram's reactions do. Appended to its file, which keeps it private.
    reaction = stage / "java/io/github/neoruaa/glasmio/ui/GlasmioMessageReactionBar.kt"
    text = reaction.read_text(encoding="utf-8")
    replace_once(text, "private fun reactionMaterialShape(", "")
    replace_once(text, "private class ReactionBridgeBuilder {", "")
    reaction.write_text(text + """

/**
 * The Tapback balloon alone, for a host that lays out and animates its picker itself: a [pill]
 * and up to three round [lobes] (centers and radii), joined by the balloon's bridges at
 * [smoothness], all in dp in this surface's space; [referenceHeight] is the picker's full height.
 */
@Composable
fun GlasmioReactionBalloon(
    pill: Rect,
    lobes: List<Pair<Offset, Float>>,
    smoothness: Float,
    referenceHeight: Float,
    backdrop: Backdrop,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val bridges = remember { ReactionBridgeBuilder() }
    fun lobe(index: Int) = lobes.getOrNull(index) ?: (Offset.Zero to 0f)
    val geometry = ReactionGeometry(
        pill,
        lobe(0).first, lobe(0).second,
        lobe(1).first, lobe(1).second,
        lobe(2).first, lobe(2).second,
        smoothness,
    )
    CompositionLocalProvider(
        LocalIosToolbarActionGroup provides null,
        LocalToolbarActionSeparation provides null,
        LocalBottomControlContact provides null,
    ) {
        GlassSurface(
            modifier,
            backdrop = backdrop,
            shape = reactionMaterialShape(geometry, bridges, density, referenceHeight.coerceAtLeast(1f)),
            style = GlassSurfaceStyle.Navigation,
            material = NavigationGlassMaterial.RegularMedium,
            navigationSurfaceAlphaMultiplier = 1f,
            contentAlignment = Alignment.TopStart,
        ) {}
    }
}
""", encoding="utf-8")
    # The popover's surface (its body and pointer in one contour under its navigation glass)
    # for a host that lays out its own content, as Telegram's hints do.
    popover = stage / "java/io/github/neoruaa/glasmio/ui/IosAnchoredPresentations.kt"
    text = popover.read_text(encoding="utf-8")
    replace_once(text, "private val PopoverPointerDepth = 9.dp", "")
    replace_once((stage / "java/io/github/neoruaa/glasmio/ui/IosPopoverShape.kt").read_text(encoding="utf-8"),
        "internal data class PopoverShape(", "")
    popover.write_text(text + """

/** How far the popover's pointer reaches out of its body, on every side of [GlasmioPopoverSurface]. */
val GlasmioPopoverPointerDepth: Dp get() = PopoverPointerDepth

/**
 * The popover's surface alone, for a host that lays out its own content: its body and pointer in
 * one contour under its Regular navigation glass, over [fill] (the popover's own when null). It
 * fills its size, the body inset by [GlasmioPopoverPointerDepth] on every side. [pointerSide] is
 * where the pointer is: 0 none, 1 top, 2 bottom, 3 left, 4 right; [pointerOffset] is its tip
 * along that side of the body, in dp. A body no taller than [capsuleHeight] is a capsule.
 */
@Composable
fun GlasmioPopoverSurface(
    pointerSide: Int,
    pointerOffset: Float,
    radius: Dp,
    capsuleHeight: Dp,
    backdrop: Backdrop,
    modifier: Modifier = Modifier,
    fill: Color? = null,
) {
    val material = io.github.neoruaa.glasmio.glass.render.rememberGlassMaterialContext(inheritLuminance = false)
    val appearance = LocalGlassAppearance.current
    val side = when (pointerSide) {
        1 -> AnchoredSide.Below
        2 -> AnchoredSide.Above
        3 -> AnchoredSide.Right
        4 -> AnchoredSide.Left
        else -> null
    }
    androidx.compose.foundation.layout.BoxWithConstraints(modifier) {
        val density = LocalDensity.current
        val depth = with(density) { PopoverPointerDepth.roundToPx() }
        val width = (constraints.maxWidth - depth * 2).coerceAtLeast(0)
        val height = (constraints.maxHeight - depth * 2).coerceAtLeast(0)
        val offset = with(density) { pointerOffset.dp.roundToPx() }
        val capsule = with(density) { capsuleHeight.roundToPx() }
        val horizontal = side == AnchoredSide.Above || side == AnchoredSide.Below
        val placement = side?.let {
            AnchoredPlacement(IntRect(0, 0, width, height), it, if (horizontal) IntOffset(offset, 0) else IntOffset(0, offset))
        }
        val shape = remember(placement, radius, capsule) { PopoverShape(placement, radius, PopoverPointerDepth, capsule) }
        val optical = remember(shape) { NavigationGlassOutlineShape(shape, bodyInset = PopoverPointerDepth) }
        Box(
            Modifier.matchParentSize().navigationGlassBackground(
                backdrop = backdrop,
                shape = { optical },
                containerColor = fill ?: if (material.isDark) Color(0xFF202126) else Color(0xFFF6F7FA),
                navigationMaterial = true,
                innerShadows = rememberNavigationInnerShadows(enabled = true),
                appearance = appearance,
                materialContext = material,
            )
        )
    }
}
""", encoding="utf-8")
    path = stage / "java/io/github/neoruaa/glasmio/scaffold/GlasmioPullToRefreshBox.kt"
    text = path.read_text(encoding="utf-8")
    # Compose lazily writes the system animator scale on first access. Initialize
    # it in the effect coroutine before snapshotFlow enters a read-only snapshot.
    scale_flow = "    snapshotFlow { durationScale?.scaleFactor ?: 1f }.collectLatest { scale ->"
    text = replace_once(text, scale_flow, "    durationScale?.scaleFactor\n" + scale_flow)
    # Sanity: the ring's private pieces the wrapper below reuses.
    for piece in ("private class RefreshMotion {", "private fun ProgressRingGlyph(",
                  "private suspend fun spinRefreshRing(", "private val RefreshReveal = 56.dp"):
        replace_once(text, piece, piece)
    path.write_text(text + """

/** How far a pull reaches to refresh: [GlasmioRefreshRing]'s `distanceFraction` is 1 there. */
val GlasmioRefreshReveal: Dp get() = RefreshReveal

/**
 * [GlasmioPullToRefreshBox]'s ring for a host that runs its own pull (a View list): it reveals,
 * spins and leaves exactly as the box's. [distanceFraction] is how far the content is pulled
 * down, in [GlasmioRefreshReveal]s; place the ring at the top of the revealed gap, which it
 * centers itself in. [releaseStiffness] is the release's spring (UIKit's 48.33 per point per
 * millisecond of the fling, 5 to 150) for the ring's pop when [isRefreshing] turns true.
 */
@Composable
fun GlasmioRefreshRing(
    distanceFraction: () -> Float,
    isRefreshing: Boolean,
    releaseStiffness: Float,
    modifier: Modifier = Modifier,
    color: Color = LocalGlassColors.current.content,
) {
    val motion = remember { RefreshMotion() }
    val fraction = rememberUpdatedState(distanceFraction)
    val stiffness = rememberUpdatedState(releaseStiffness)
    LaunchedEffect(isRefreshing, motion) {
        if (isRefreshing) {
            motion.exit.snapTo(0f)
            motion.active.value = true
            spinRefreshRing(motion.spin, stiffness.value, coroutineContext[MotionDurationScale])
        } else if (motion.active.value) {
            coroutineScope {
                val exitAnimation = launch(start = CoroutineStart.UNDISPATCHED) {
                    motion.exit.animateTo(1f, tween(durationMillis = 300, easing = EaseInOut))
                }
                snapshotFlow { fraction.value() <= 0f }.first { it }
                exitAnimation.cancel()
            }
            motion.active.value = false
        }
    }
    val progressSemantics = if (isRefreshing) Modifier.semantics {
        progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate
    } else Modifier
    Box(
        modifier
            .size(RefreshRingSize)
            .graphicsLayer {
                val reveal = fraction.value().coerceAtLeast(0f) * RefreshReveal.roundToPx()
                translationY = (reveal - size.height) / 2f
                alpha = if (motion.active.value) {
                    (1f - motion.exit.value) * (reveal / size.height).coerceIn(0f, 1f)
                } else {
                    EaseInOut.transform((reveal / RefreshReveal.roundToPx()).coerceIn(0f, 1f))
                }
                val exitScale = if (motion.active.value) 1f - 0.999f * motion.exit.value else 1f
                scaleX = exitScale
                scaleY = exitScale
            }
            .then(progressSemantics),
    ) {
        ProgressRingGlyph(
            spin = motion.spin,
            size = RefreshRingSize,
            color = color,
            pullFraction = { if (motion.active.value) null else fraction.value() },
            exitFraction = { motion.exit.value },
        )
    }
}
""", encoding="utf-8")

    path = stage / "java/io/github/neoruaa/glasmio/ui/IosMenus.kt"
    text = path.read_text(encoding="utf-8")
    # A host whose own window must keep its focus (Telegram's text selection: the field ends its
    # selection when its window loses focus) opens the menus' popup without taking it.
    text = replace_once(text, "internal val LocalIosPopupMenuInteractive = staticCompositionLocalOf { true }",
        """internal val LocalIosPopupMenuInteractive = staticCompositionLocalOf { true }

/** False to open menus in a popup that does not take the window's focus (Back stays with the host). */
val LocalGlasmioMenuPopupFocusable = staticCompositionLocalOf { true }""")
    text = replace_once(text, """            val popupProperties = remember(expanded) {
                PopupProperties(
                    focusable = expanded,""", """            val popupFocusable = LocalGlasmioMenuPopupFocusable.current
            val popupProperties = remember(expanded, popupFocusable) {
                PopupProperties(
                    focusable = expanded && popupFocusable,""")
    path.write_text(text, encoding="utf-8")

    # Keep the source manifest from upstream for audit; AGP uses the equivalent checked-in one.
    if output.exists():
        shutil.rmtree(output)
    shutil.move(str(stage), str(output))
