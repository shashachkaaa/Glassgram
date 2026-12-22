package org.telegram.liquidglass

import android.graphics.Canvas
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.unit.Density
import io.github.neoruaa.glasmio.glass.render.Backdrop

/**
 * What is behind a Compose view of the library (a slider's or a toggle's), drawn by its owner
 * as a [Backdrop], so the glass on it bends what is really under it at its edges, as the
 * buttons' and the tabs' glass does, instead of bending nothing.
 */
class SourceBackdrop : Backdrop {

    /** Draws what is behind the Compose view, with (0, 0) at the view's top-left corner. */
    fun interface Source {
        fun draw(canvas: Canvas)
    }

    var source: Source? = null
        set(value) {
            if (field === value) return
            field = value
            notifySourceChanged()
        }

    private val sourceChanges = BackdropSourceChanges()

    override fun observeSourceChanges(observer: () -> Unit): () -> Unit =
        sourceChanges.observe(observer)

    fun notifySourceChanged() = sourceChanges.notifyChanged()

    // Optional opaque base for controls in transparent Android containers. A missing
    // or temporarily unavailable capture must not sample a transparent first frame.
    var fallbackColor: Color = Color.Transparent
    private val sourceToLocal = Matrix()

    override val isCoordinatesDependent: Boolean = true

    override fun DrawScope.drawBackdrop(
        density: Density,
        coordinates: LayoutCoordinates?,
        layerBlock: (GraphicsLayerScope.() -> Unit)?
    ) {
        if (fallbackColor.alpha > 0f) drawRect(fallbackColor)
        val source = source ?: return
        if (coordinates == null || !coordinates.isAttached) return

        // Keep the background aligned to the view while the thumb moves and scales.
        coordinates.transformFrom(coordinates.findRootCoordinates(), sourceToLocal)
        drawIntoCanvas { canvas ->
            canvas.save()
            try {
                canvas.concat(sourceToLocal)
                source.draw(canvas.nativeCanvas)
            } finally {
                canvas.restore()
            }
        }
    }
}


/** External Android captures do not use LayerBackdrop's recording observer.
 * Publish the same Glasmio source-change contract when their pixels change.
 * Never notify from drawBackdrop itself: a consumer replay is not a new source. */
internal class BackdropSourceChanges {
    private val observers = LinkedHashSet<() -> Unit>()
    private var snapshot = emptyList<() -> Unit>()

    fun observe(observer: () -> Unit): () -> Unit {
        if (observers.add(observer)) snapshot = observers.toList()
        return { if (observers.remove(observer)) snapshot = observers.toList() }
    }

    fun notifyChanged() {
        snapshot.forEach { it() }
    }
}
