package org.telegram.liquidglass

import android.os.Build
import io.github.neoruaa.glasmio.glass.render.shadow.Shadow

// On this Android 16 device ART has crashed while resolving a class from ShadowNode.draw.
// A null provider omits the node entirely; a transparent shadow still installs it.
private val omitOuterShadow = Build.VERSION.SDK_INT == 36 &&
    Build.MODEL.equals("V2352A", ignoreCase = true)

private val defaultOuterShadow = { Shadow.Default }

internal fun glassOuterShadow(provider: () -> Shadow = defaultOuterShadow): (() -> Shadow)? =
    if (omitOuterShadow) null else provider
