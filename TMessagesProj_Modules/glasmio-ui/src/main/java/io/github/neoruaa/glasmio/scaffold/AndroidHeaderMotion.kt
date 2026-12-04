package io.github.neoruaa.glasmio.scaffold

/**
 * Android host for the very same HeaderTrack and HeaderPulse used by
 * GlasmioNavigationScaffold. The page clock only supplies gesture targets.
 */
class AndroidHeaderMotion {
    private val geometry = HeaderTrack(0f)
    private val incoming = HeaderTrack(0f)
    private val outgoing = HeaderTrack(1f)
    private val pulse = HeaderPulse()
    private var lastFrame = 0L
    private var tracking = false
    private var reduced = false

    fun reset(tracking: Boolean, reduced: Boolean) {
        this.tracking = tracking
        this.reduced = reduced
        lastFrame = 0L
        geometry.snap(0f)
        incoming.snap(0f)
        outgoing.snap(1f)
        pulse.snap()
        pulse.trigger()
        if (reduced) pulse.snap()
    }

    fun retrigger() = pulse.trigger()

    fun frame(now: Long, progress: Float, interactive: Boolean) {
        val target = if (interactive) progress.coerceIn(0f, 1f) else 1f
        val dt = if (lastFrame == 0L) 0f else ((now - lastFrame) / 1e9f).coerceIn(0f, 0.1f)
        lastFrame = now
        tracking = interactive
        geometry.target = target
        incoming.target = target
        outgoing.target = 1f - target
        for (track in listOf(geometry, incoming, outgoing)) {
            track.spring = if (tracking) HeaderSprings.interactive else HeaderSprings.geometry
            if (reduced) track.snap(track.target) else track.advance(dt)
        }
        if (!reduced) pulse.advance(dt, false)
    }

    val morph: Float get() = geometry.value
    val inAppear: Float get() = incoming.value
    val outAppear: Float get() = outgoing.value
    fun scale(size: Float, limit: Float, horizontal: Boolean): Float =
        if (reduced) 1f else pulse.scale(size, limit, horizontal)
    val settled: Boolean get() = geometry.settled && incoming.settled && outgoing.settled && pulse.settled
}
