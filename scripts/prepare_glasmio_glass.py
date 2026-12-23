#!/usr/bin/env python3
"""Materialize the pinned Apache-2.0 Glasmio glass renderer and soften its refraction.

glassGram builds Glasmio's glass renderer (the same pinned commit as its Maven release 0.1.6)
from source with bounded luminance sampling and softer refraction: the refraction of every glass surface, Glasmio's controls and
Telegram's glass alike, bends its edges less than iOS's measured specimens.
"""
import pathlib
import shutil
import sys
import tempfile
import urllib.request
import zipfile

commit, output = sys.argv[1:]
if commit != "611819ef9d62a65ebe7cff01275d234a450bf958":
    raise SystemExit("Review the Glasmio refraction patch before changing the pinned source.")
output = pathlib.Path(output)
output.parent.mkdir(parents=True, exist_ok=True)

# How far the glass's edge shifts what is under it, and how wide that band is, against the
# library's calibration. Every refraction shader goes through nativeGlassDisplacement.
AMOUNT_SCALE = "0.5"
HEIGHT_SCALE = "0.8"
# A pressed glass control: how much of the library's swell it takes, how far it slides after the
# finger (the library's 0.05) and how much the drag stretches it, dp (the library's 4).
PRESS_LIFT_SCALE = "0.35"
DRAG_FOLLOW = "0.03"
DRAG_STRETCH_DP = "2.5"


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
            if parts[1:4] == ("glasmio-glass", "src", "main"):
                dest = stage.joinpath(*parts[4:])
            elif parts[1:] == ("glasmio-glass", "consumer-rules.pro"):
                dest = stage / "consumer-rules.pro"
            elif parts[1:] in (("LICENSE",), ("THIRD_PARTY_NOTICES.md",), ("licenses", "Apache-2.0.txt")):
                dest = stage / "resources" / "META-INF" / "glasmio" / "glasmio-glass" / pathlib.Path(*parts[1:])
            else:
                continue
            dest.parent.mkdir(parents=True, exist_ok=True)
            with source.open(info) as inp, dest.open("wb") as out:
                shutil.copyfileobj(inp, out)

    path = stage / "java/io/github/neoruaa/glasmio/glass/render/optics/NativeGlassRefraction.kt"
    text = path.read_text(encoding="utf-8")
    text = replace_once(text, """float nativeGlassDisplacement(float signedDistance, float inverseHeight, float signedAmount) {
    float u = clamp(-signedDistance * inverseHeight, 0.0, 1.0);
    return signedAmount * (1.0 - clamp(sqrt(u * (2.0 - u)), 0.0, 1.0));
}""", f"""float nativeGlassDisplacement(float signedDistance, float inverseHeight, float signedAmount) {{
    // glassGram: a narrower, weaker edge band than the library's calibration
    float u = clamp(-signedDistance * inverseHeight * (1.0 / {HEIGHT_SCALE}), 0.0, 1.0);
    return signedAmount * {AMOUNT_SCALE} * (1.0 - clamp(sqrt(u * (2.0 - u)), 0.0, 1.0));
}}""")
    path.write_text(text, encoding="utf-8")

    # The press: a small button swelled by up to 16 pt of its size (a third of a 46 dp circle) and
    # stretched and slid after the finger. It now swells by a third of that and follows the drag less.
    path = stage / "java/io/github/neoruaa/glasmio/glass/GlassSurface.kt"
    text = path.read_text(encoding="utf-8")
    text = replace_once(text, """    val lift = if (nativeButtonLift) nativeFlexLiftPoints(size, density) * density / size.maxDimension.coerceAtLeast(1f)
        else 4.dp.toPx() / controlHeight""", f"""    val lift = (if (nativeButtonLift) nativeFlexLiftPoints(size, density) * density / size.maxDimension.coerceAtLeast(1f)
        else 4.dp.toPx() / controlHeight) * {PRESS_LIFT_SCALE}f""")
    text = replace_once(text, """    translationX = maxOffset * tanh(0.05f * offset.x / maxOffset)
    translationY = maxOffset * tanh(0.05f * offset.y / maxOffset)
    val maxDragScale = 4.dp.toPx() / controlHeight""", f"""    translationX = maxOffset * tanh({DRAG_FOLLOW}f * offset.x / maxOffset)
    translationY = maxOffset * tanh({DRAG_FOLLOW}f * offset.y / maxOffset)
    val maxDragScale = {DRAG_STRETCH_DP}.dp.toPx() / controlHeight""")
    path.write_text(text, encoding="utf-8")

    # Keep GraphicsLayer access on its owner thread. Serialize tiny GPU readbacks
    # across sheets and controls, independently of the frame/animation rate.
    path = stage / "java/io/github/neoruaa/glasmio/glass/render/DrawBackdropModifier.kt"
    text = path.read_text(encoding="utf-8")
    text = replace_once(text, "import kotlinx.coroutines.delay", """import kotlinx.coroutines.delay
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.layout.boundsInWindow""")
    text = replace_once(text, "private class DrawBackdropNode(", """private val sampleGate = kotlinx.coroutines.sync.Mutex()
private var nextSampleNanos = 0L

private class DrawBackdropNode(""")
    # A pending sample already refreshes dirty content after acquiring the gate.
    # Avoid recording another probe on every intervening scroll frame.
    guard = "        if (luminanceCapturing) return"
    if text.count(guard) != 2:
        raise RuntimeError("Review luminance scheduling in the pinned renderer")
    text = text.replace(guard, "        if (luminanceCapturing || luminanceJob != null) return")
    text = replace_once(text, "Bound readback to 30 Hz", "Bound readback to 10 Hz per control")
    text = replace_once(text, "33_333_333L - elapsed", "100_000_000L - elapsed")
    text = replace_once(text, "            var capturedRevision = luminanceProbeRevision", """            var capturedRevision = luminanceProbeRevision
            var acquired = false""")
    text = replace_once(text, "                if (luminanceSourceDirty) {", """                sampleGate.lock()
                acquired = true
                val remaining = nextSampleNanos - System.nanoTime()
                if (remaining > 0L) delay((remaining + 999_999L) / 1_000_000L)
                if (!isAttached || generation != luminanceGeneration || luminanceState !== state) return@launch
                val coords = layoutCoordinates
                if (coords == null || !coords.isAttached || coords.boundsInWindow().isEmpty) {
                    // Retry on a subsequent draw, never spin while clipped.
                    capturedRevision = luminanceRevision
                    luminanceSourceDirty = true
                    return@launch
                }
                if (luminanceSourceDirty) {""")
    text = replace_once(text, """                val image = probe.toImageBitmap()
                if (!isAttached || generation != luminanceGeneration || luminanceState !== state) return@launch
                val pixels = luminancePixels ?: IntArray(16 * 16).also { luminancePixels = it }
                // A hardware bitmap read waits for RenderThread/GPU completion. Keep that
                // wait off the UI dispatcher; recording the GraphicsLayer stays on UI.
                withContext(Dispatchers.Default) { image.readPixels(pixels) }""", """                val pixels = luminancePixels ?: IntArray(16 * 16).also { luminancePixels = it }
                nextSampleNanos = lastLuminanceStartNanos + 33_333_334L
                try {
                    val image = probe.toImageBitmap()
                    try {
                        if (!isAttached || generation != luminanceGeneration || luminanceState !== state) return@launch
                        withContext(Dispatchers.Default) { image.readPixels(pixels) }
                    } finally {
                        image.asAndroidBitmap().recycle()
                    }
                } finally {
                    // Back off across all nodes even if the driver rejected the bitmap.
                    val now = System.nanoTime()
                    val cost = now - lastLuminanceStartNanos
                    if (cost > 16_666_667L) {
                        nextSampleNanos = now + (cost.coerceAtMost(400_000_000L) * 5)
                    }
                }""")
    text = replace_once(text, """            } finally {
                if (generation == luminanceGeneration) {""", """            } finally {
                if (acquired) sampleGate.unlock()
                if (generation == luminanceGeneration) {""")
    path.write_text(text, encoding="utf-8")

    if output.exists():
        shutil.rmtree(output)
    shutil.move(str(stage), str(output))
