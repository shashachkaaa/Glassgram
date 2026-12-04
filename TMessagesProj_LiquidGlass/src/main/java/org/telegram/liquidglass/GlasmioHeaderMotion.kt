package org.telegram.liquidglass

/** Public host entry point; all spring integration is the original Glasmio implementation. */
class GlasmioHeaderMotion {
    private val native = io.github.neoruaa.glasmio.scaffold.AndroidHeaderMotion()
    fun reset(tracking: Boolean, reduced: Boolean) = native.reset(tracking, reduced)
    fun retrigger() = native.retrigger()

    fun frame(now: Long, progress: Float, tracking: Boolean) = native.frame(now, progress, tracking)
    fun morph(): Float = native.morph
    fun incoming(): Float = native.inAppear
    fun outgoing(): Float = native.outAppear
    fun scale(size: Float, limit: Float, horizontal: Boolean): Float = native.scale(size, limit, horizontal)
    fun settled(): Boolean = native.settled
}
