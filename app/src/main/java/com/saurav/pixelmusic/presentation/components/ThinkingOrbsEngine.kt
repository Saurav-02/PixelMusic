package com.saurav.pixelmusic.presentation.components

import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.saurav.pixelmusic.BuildConfig
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Thinking Orbs is supported only on the online YTM edition and Android 15+ (API 35+).
 */
fun isThinkingOrbsSupported(): Boolean =
    !BuildConfig.IS_OFFLINE_EDITION &&
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM

/**
 * Kotlin / Jetpack Compose port of thinking-orbs (MIT © Jakub Antalik).
 * Zero-allocation per-frame 3D-projected dotted orb engine with 7 distinct animated states.
 */
enum class ThinkingOrbState(val label: String) {
    SEARCHING("Searching…"),
    SOLVING("Solving…"),
    LISTENING("Listening…"),
    CONNECTING("Connecting…"),
    WEAVING("Weaving…"),
    COMPOSING("Composing…"),
    BREATHING("Thinking…")
}

enum class ThinkingOrbPresetSize(val px: Int) {
    PX_64(64),
    PX_20(20)
}

private enum class OrbModeKey {
    GLOBE,
    RUBIK,
    WAVE,
    WEB,
    BRAID,
    RIBBON,
    RING
}

private data class OrbPreset(
    val speed: Double,
    val count: Double,
    val size: Double,
    val extra: Map<String, Double> = emptyMap()
)

private data class ResolvedOrbPreset(
    val mode: OrbModeKey,
    val speed: Double,
    val opts: Map<String, Double>
)

private val STATE_TO_MODE: Map<ThinkingOrbState, OrbModeKey> = mapOf(
    ThinkingOrbState.SEARCHING to OrbModeKey.GLOBE,
    ThinkingOrbState.SOLVING to OrbModeKey.RUBIK,
    ThinkingOrbState.LISTENING to OrbModeKey.WAVE,
    ThinkingOrbState.CONNECTING to OrbModeKey.WEB,
    ThinkingOrbState.WEAVING to OrbModeKey.BRAID,
    ThinkingOrbState.COMPOSING to OrbModeKey.RIBBON,
    ThinkingOrbState.BREATHING to OrbModeKey.RING
)

private val COUNT_PAIRS = listOf(
    "latRings" to "lonDensity",
    "rings" to "lonDensity",
    "lanes" to "segs"
)

private val COUNT_KEYS = listOf("ghostN", "nodeN", "strandN", "signals")
private val RADIUS_KEYS = listOf(
    "rBase",
    "rDepth",
    "rActive",
    "nodeR",
    "nodeRDepth"
)

private val BASE_PROFILES: Map<OrbModeKey, Map<String, Double>> = mapOf(
    OrbModeKey.GLOBE to mapOf(
        "latRings" to 17.0,
        "lonDensity" to 44.0,
        "rBase" to 0.6,
        "rDepth" to 1.7,
        "rBoost" to 1.0,
        "inkFar" to 0.62,
        "inkSpan" to 0.54,
        "rsPow" to 0.6,
        "rMin" to 0.3
    ),
    OrbModeKey.RUBIK to mapOf(
        "latRings" to 15.0,
        "lonDensity" to 40.0,
        "moveCount" to 14.0,
        "rBase" to 0.6,
        "rDepth" to 1.7,
        "rActive" to 0.3,
        "inkFar" to 0.62,
        "inkSpan" to 0.54,
        "rsPow" to 0.6,
        "rMin" to 0.3
    ),
    OrbModeKey.WAVE to mapOf(
        "rings" to 15.0,
        "lonDensity" to 40.0,
        "rBase" to 0.6,
        "rDepth" to 1.7,
        "rsPow" to 0.6,
        "rMin" to 0.3
    ),
    OrbModeKey.WEB to mapOf(
        "nodeN" to 30.0,
        "thr" to 0.72,
        "signals" to 5.0,
        "nodeR" to 1.4,
        "nodeRDepth" to 1.8,
        "lineW" to 0.8,
        "rsPow" to 0.6,
        "rMin" to 0.3
    ),
    OrbModeKey.BRAID to mapOf(
        "strandN" to 52.0,
        "turns" to 3.0,
        "ghostN" to 120.0,
        "rBase" to 1.2,
        "rDepth" to 1.8,
        "rsPow" to 0.6,
        "rMin" to 0.3
    ),
    OrbModeKey.RIBBON to mapOf(
        "lanes" to 5.0,
        "segs" to 72.0,
        "ghostN" to 110.0,
        "rBase" to 1.2,
        "rDepth" to 1.8,
        "rsPow" to 0.6,
        "rMin" to 0.3
    ),
    OrbModeKey.RING to mapOf(
        "lanes" to 5.0,
        "segs" to 72.0,
        "ghostN" to 0.0,
        "faceOn" to 1.0,
        "rBase" to 1.25,
        "rDepth" to 1.85,
        "rsPow" to 0.6,
        "rMin" to 0.3
    )
)

private val PRESETS: Map<OrbModeKey, Map<ThinkingOrbPresetSize, OrbPreset>> = mapOf(
    OrbModeKey.GLOBE to mapOf(
        ThinkingOrbPresetSize.PX_64 to OrbPreset(2.015, 0.42, 1.15, mapOf("scanMul" to 4.08, "dimBase" to 0.45)),
        ThinkingOrbPresetSize.PX_20 to OrbPreset(2.665, 0.105, 1.75, mapOf("scanMul" to 4.335, "dimBase" to 0.45))
    ),
    OrbModeKey.RUBIK to mapOf(
        ThinkingOrbPresetSize.PX_64 to OrbPreset(1.82, 0.35, 1.05),
        ThinkingOrbPresetSize.PX_20 to OrbPreset(1.95, 0.088, 1.9)
    ),
    OrbModeKey.WAVE to mapOf(
        ThinkingOrbPresetSize.PX_64 to OrbPreset(4.388, 0.341, 1.0),
        ThinkingOrbPresetSize.PX_20 to OrbPreset(3.998, 0.105, 1.6)
    ),
    OrbModeKey.WEB to mapOf(
        ThinkingOrbPresetSize.PX_64 to OrbPreset(3.315, 1.35, 0.95),
        ThinkingOrbPresetSize.PX_20 to OrbPreset(6.63, 0.25, 1.52)
    ),
    OrbModeKey.BRAID to mapOf(
        ThinkingOrbPresetSize.PX_64 to OrbPreset(1.625, 0.5, 1.0),
        ThinkingOrbPresetSize.PX_20 to OrbPreset(2.75, 0.1125, 1.36)
    ),
    OrbModeKey.RIBBON to mapOf(
        ThinkingOrbPresetSize.PX_64 to OrbPreset(2.34, 0.25, 0.92, mapOf("spin" to 0.0, "bandMul" to 2.8, "wobMul" to 1.0)),
        ThinkingOrbPresetSize.PX_20 to OrbPreset(3.12, 0.051, 1.073, mapOf("spin" to 0.0, "bandMul" to 3.6, "wobMul" to 1.0))
    ),
    OrbModeKey.RING to mapOf(
        ThinkingOrbPresetSize.PX_64 to OrbPreset(3.24, 0.25, 1.05, mapOf("spin" to 0.0, "bandMul" to 2.6, "wobMul" to 0.368)),
        ThinkingOrbPresetSize.PX_20 to OrbPreset(3.78, 0.028, 1.622, mapOf("spin" to 0.0, "bandMul" to 3.2, "wobMul" to 0.565))
    )
)

private val presetCache = HashMap<Pair<ThinkingOrbState, ThinkingOrbPresetSize>, ResolvedOrbPreset>()

private fun scaleCounts(opts: Map<String, Double>, scale: Double): Map<String, Double> {
    val out = opts.toMutableMap()
    val done = HashSet<String>()
    val rt = sqrt(scale)
    for ((a, b) in COUNT_PAIRS) {
        val va = out[a]
        val vb = out[b]
        if (va != null && vb != null && !done.contains(a) && !done.contains(b)) {
            out[a] = max(2, (va * rt).roundToInt()).toDouble()
            out[b] = max(2, (vb * rt).roundToInt()).toDouble()
            done.add(a)
            done.add(b)
        }
    }
    for (k in COUNT_KEYS) {
        val v = out[k]
        if (v != null && v != 0.0 && !done.contains(k)) {
            out[k] = max(1, (v * scale).roundToInt()).toDouble()
        }
    }
    return out
}

private fun scaleRadii(opts: Map<String, Double>, scale: Double): Map<String, Double> {
    val out = opts.toMutableMap()
    for (k in RADIUS_KEYS) {
        val v = out[k]
        if (v != null) out[k] = v * scale
    }
    out["rSizeMul"] = (out["rSizeMul"] ?: 1.0) * scale
    return out
}

private fun resolvePreset(state: ThinkingOrbState, size: ThinkingOrbPresetSize): ResolvedOrbPreset {
    val key = state to size
    presetCache[key]?.let { return it }

    val mode = STATE_TO_MODE.getValue(state)
    val preset = PRESETS.getValue(mode).getValue(size)
    var opts = BASE_PROFILES.getValue(mode)
    if (preset.count != 1.0) opts = scaleCounts(opts, preset.count)
    if (preset.size != 1.0) opts = scaleRadii(opts, preset.size)
    if (preset.extra.isNotEmpty()) {
        opts = opts.toMutableMap().apply { putAll(preset.extra) }
    }
    val resolved = ResolvedOrbPreset(mode = mode, speed = preset.speed, opts = opts)
    presetCache[key] = resolved
    return resolved
}

// --- Zero-allocation scratch buffer & precomputed tables ---------------------------------------

private class OrbScratchBuffer(maxDots: Int = 1024, maxLines: Int = 512) {
    var dotCount = 0
    val dotX = FloatArray(maxDots)
    val dotY = FloatArray(maxDots)
    val dotZ = FloatArray(maxDots)
    val dotR = FloatArray(maxDots)
    val dotW = FloatArray(maxDots)
    val dotA = FloatArray(maxDots)
    val order = IntArray(maxDots)

    var lineCount = 0
    val lineX1 = FloatArray(maxLines)
    val lineY1 = FloatArray(maxLines)
    val lineX2 = FloatArray(maxLines)
    val lineY2 = FloatArray(maxLines)
    val lineW = FloatArray(maxLines)
    val lineA = FloatArray(maxLines)
    val lineStroke = FloatArray(maxLines)

    val nodeX = FloatArray(64)
    val nodeY = FloatArray(64)
    val nodeZ = FloatArray(64)
    val projX = FloatArray(64)
    val projY = FloatArray(64)
    val projZ = FloatArray(64)

    val rubikAmount = FloatArray(32)

    fun reset() {
        dotCount = 0
        lineCount = 0
    }

    fun addDot(x: Float, y: Float, z: Float, r: Float, white: Float, a: Float, rMin: Float) {
        if (a < 0.02f || dotCount >= dotX.size) return
        val idx = dotCount++
        dotX[idx] = x
        dotY[idx] = y
        dotZ[idx] = z
        dotR[idx] = max(rMin, r)
        dotW[idx] = white
        dotA[idx] = a
        order[idx] = idx
    }

    fun addLine(x1: Float, y1: Float, x2: Float, y2: Float, white: Float, a: Float, stroke: Float) {
        if (a < 0.02f || lineCount >= lineX1.size) return
        val idx = lineCount++
        lineX1[idx] = x1
        lineY1[idx] = y1
        lineX2[idx] = x2
        lineY2[idx] = y2
        lineW[idx] = white
        lineA[idx] = a
        lineStroke[idx] = stroke
    }

    fun sortDotsByZ() {
        if (dotCount <= 1) return
        var gap = dotCount ushr 1
        while (gap > 0) {
            for (i in gap until dotCount) {
                val temp = order[i]
                val tz = dotZ[temp]
                var j = i
                while (j >= gap && dotZ[order[j - gap]] > tz) {
                    order[j] = order[j - gap]
                    j -= gap
                }
                order[j] = temp
            }
            gap = gap ushr 1
        }
    }
}

private class StaticModeCache(resolved: ResolvedOrbPreset) {
    val fibCount = max(
        (resolved.opts["ghostN"] ?: 120.0).toInt(),
        (resolved.opts["nodeN"] ?: 30.0).toInt()
    ).coerceAtLeast(1)
    val fibX = FloatArray(fibCount)
    val fibY = FloatArray(fibCount)
    val fibZ = FloatArray(fibCount)

    val segs = (resolved.opts["segs"] ?: 72.0).toInt().coerceAtLeast(1)
    val segCos = FloatArray(segs)
    val segSin = FloatArray(segs)

    val moveCount = (resolved.opts["moveCount"] ?: 14.0).toInt().coerceAtLeast(1)
    val rubikAxis = IntArray(moveCount)
    val rubikLo = FloatArray(moveCount)
    val rubikHi = FloatArray(moveCount)
    val rubikAng = FloatArray(moveCount)

    init {
        val fibN = when (resolved.mode) {
            OrbModeKey.WEB -> (resolved.opts["nodeN"] ?: 30.0).toInt().coerceAtLeast(1)
            else -> (resolved.opts["ghostN"] ?: 120.0).toInt().coerceAtLeast(1)
        }
        for (i in 0 until fibN) {
            val (dx, dy, dz) = fibDir(i, fibN)
            fibX[i] = dx.toFloat()
            fibY[i] = dy.toFloat()
            fibZ[i] = dz.toFloat()
        }
        for (k in 0 until segs) {
            val a = (k.toDouble() / segs) * 2.0 * PI
            segCos[k] = cos(a).toFloat()
            segSin[k] = sin(a).toFloat()
        }
        for (i in 0 until moveCount) {
            val axis = min(2, floor(hashD(i.toDouble(), 2.3) * 3.0).toInt())
            val lo = -1.0 + 0.5 * min(3, floor(hashD(i.toDouble(), 5.9) * 4.0).toInt())
            val dir = if (hashD(i.toDouble(), 7.7) < 0.5) 1.0 else -1.0
            rubikAxis[i] = axis
            rubikLo[i] = lo.toFloat()
            rubikHi[i] = (lo + 0.5).toFloat()
            rubikAng[i] = (dir * PI / 2.0).toFloat()
        }
    }
}

// --- Core math helpers -------------------------------------------------------------------------

private fun frac(x: Double): Double = x - floor(x)

private fun hashD(a: Double, b: Double): Double {
    val h = sin(a * 12.9898 + b * 78.233) * 43758.5453
    return h - floor(h)
}

private fun vnoise(x: Double, y: Double): Double {
    val xi = floor(x)
    val yi = floor(y)
    var fx = x - xi
    var fy = y - yi
    fx = fx * fx * (3.0 - 2.0 * fx)
    fy = fy * fy * (3.0 - 2.0 * fy)
    val a = hashD(xi, yi)
    val b = hashD(xi + 1.0, yi)
    val c = hashD(xi, yi + 1.0)
    val d = hashD(xi + 1.0, yi + 1.0)
    return a + (b - a) * fx + (c - a) * fy + (a - b - c + d) * fx * fy
}

private fun fibDir(i: Int, n: Int): Triple<Double, Double, Double> {
    val golden = PI * (3.0 - sqrt(5.0))
    val y = 1.0 - (2.0 * (i + 0.5)) / n
    val rad = sqrt(max(0.0, 1.0 - y * y))
    val a = i * golden
    return Triple(rad * cos(a), y, rad * sin(a))
}

private fun angleDelta(a: Float, b: Float): Float = atan2(sin(a - b), cos(a - b))

private fun radiusScale(size: Double, pow: Double): Float = (size / 300.0).pow(pow).toFloat()

// --- Zero-allocation mode builders -------------------------------------------------------------

private fun buildGlobe(
    buf: OrbScratchBuffer,
    size: Float,
    t: Double,
    o: Map<String, Double>
) {
    val spin = 0.5f
    val cx = size * 0.5f
    val cy = size * 0.5f
    val radius = cx * 0.82f
    val yaw = t.toFloat() * spin
    val tilt = (0.4 + 0.06 * sin(t * 0.35)).toFloat()
    val st = sin(tilt)
    val ct = cos(tilt)
    val sy = sin(yaw)
    val cyw = cos(yaw)

    val scan = (t * (spin + (1.7 - spin) * (o["scanMul"] ?: 1.0))).toFloat()
    val rs = radiusScale(size.toDouble(), o["rsPow"] ?: 0.6)
    val dimBase = (o["dimBase"] ?: 1.0).toFloat()
    val rBase = (o["rBase"] ?: 0.6).toFloat()
    val rDepth = (o["rDepth"] ?: 1.7).toFloat()
    val rBoost = (o["rBoost"] ?: 1.0).toFloat()
    val inkFar = (o["inkFar"] ?: 0.62).toFloat()
    val inkSpan = (o["inkSpan"] ?: 0.54).toFloat()
    val rMin = (o["rMin"] ?: 0.3).toFloat()

    val latRings = (o["latRings"] ?: 17.0).toInt()
    val lonDensity = (o["lonDensity"] ?: 44.0).toFloat()
    val twoPi = (2.0 * PI).toFloat()
    val piF = PI.toFloat()

    for (li in 0..latRings) {
        val lat = -piF * 0.5f + (li.toFloat() / latRings) * piF
        val cosLat = cos(lat)
        val sinLat = sin(lat)
        val lonCount = max(1, (abs(cosLat) * lonDensity).roundToInt())
        for (lj in 0 until lonCount) {
            val lon = (lj.toFloat() / lonCount) * twoPi
            val x = cosLat * cos(lon)
            val z = cosLat * sin(lon)
            val x1 = x * cyw + z * sy
            val z1 = -x * sy + z * cyw
            val y1 = sinLat * ct - z1 * st
            val z2 = sinLat * st + z1 * ct
            val depth = (z2 + 1f) * 0.5f
            val d = angleDelta(lon + yaw, scan)
            val boost = exp(-(d * d) / 0.18f) * max(0f, z2)
            buf.addDot(
                x = cx + x1 * radius,
                y = cy - y1 * radius,
                z = z2,
                r = (rBase + rDepth * depth + rBoost * boost) * rs,
                white = inkFar - inkSpan * depth,
                a = dimBase + (1f - dimBase) * min(1f, boost),
                rMin = rMin
            )
        }
    }
    buf.sortDotsByZ()
}

private fun buildRubik(
    buf: OrbScratchBuffer,
    cache: StaticModeCache,
    size: Float,
    t: Double,
    o: Map<String, Double>
) {
    val cx = size * 0.5f
    val cy = size * 0.5f
    val radius = cx * 0.82f
    val yaw = (t * 0.55).toFloat()
    val tilt = (0.35 + 0.1 * sin(t * 0.9)).toFloat()
    val st = sin(tilt)
    val ct = cos(tilt)
    val sy = sin(yaw)
    val cyw = cos(yaw)

    val rs = radiusScale(size.toDouble(), o["rsPow"] ?: 0.6)
    val moveCount = cache.moveCount
    val slotDur = 0.42
    val rest = 1.2
    val cyc = 2.0 * moveCount * slotDur + rest
    val tc = t % cyc
    val amount = buf.rubikAmount
    for (i in 0 until moveCount) amount[i] = 0f
    var active = -1
    if (tc < 2.0 * moveCount * slotDur) {
        val slot = floor(tc / slotDur).toInt()
        val p = (tc - slot * slotDur) / slotDur
        val cl = min(1.0, p / 0.7)
        val ep = (1.0 - (1.0 - cl).pow(3.0)).toFloat()
        if (slot < moveCount) {
            for (i in 0 until slot) amount[i] = 1f
            amount[slot] = ep
            active = slot
        } else {
            val u = 2 * moveCount - 1 - slot
            for (i in 0 until u) amount[i] = 1f
            amount[u] = 1f - ep
            active = u
        }
    }

    val rBase = (o["rBase"] ?: 0.6).toFloat()
    val rDepth = (o["rDepth"] ?: 1.7).toFloat()
    val rActive = (o["rActive"] ?: 0.3).toFloat()
    val inkFar = (o["inkFar"] ?: 0.62).toFloat()
    val inkSpan = (o["inkSpan"] ?: 0.54).toFloat()
    val rMin = (o["rMin"] ?: 0.3).toFloat()
    val latRings = (o["latRings"] ?: 15.0).toInt()
    val lonDensity = (o["lonDensity"] ?: 40.0).toFloat()
    val piF = PI.toFloat()
    val twoPi = piF * 2f

    for (li in 0..latRings) {
        val lat = -piF * 0.5f + (li.toFloat() / latRings) * piF
        val cosLat = cos(lat)
        val sinLat = sin(lat)
        val lonCount = max(1, (abs(cosLat) * lonDensity).roundToInt())
        for (lj in 0 until lonCount) {
            val lon = (lj.toFloat() / lonCount) * twoPi
            var x = cosLat * cos(lon)
            var y = sinLat
            var z = cosLat * sin(lon)
            var inActive = false
            for (i in 0 until moveCount) {
                val amt = amount[i]
                if (amt <= 0f) continue
                val axis = cache.rubikAxis[i]
                val coord = when (axis) {
                    0 -> x
                    1 -> y
                    else -> z
                }
                if (coord < cache.rubikLo[i] || coord >= cache.rubikHi[i]) continue
                if (i == active) inActive = true
                val a = cache.rubikAng[i] * amt
                val ca = cos(a)
                val sa = sin(a)
                when (axis) {
                    0 -> {
                        val y2 = y * ca - z * sa
                        z = y * sa + z * ca
                        y = y2
                    }
                    1 -> {
                        val x2 = x * ca + z * sa
                        z = -x * sa + z * ca
                        x = x2
                    }
                    else -> {
                        val x2 = x * ca - y * sa
                        y = x * sa + y * ca
                        x = x2
                    }
                }
            }
            val x1 = x * cyw + z * sy
            val z1 = -x * sy + z * cyw
            val y1 = y * ct - z1 * st
            val z2 = y * st + z1 * ct
            val depth = (z2 + 1f) * 0.5f
            buf.addDot(
                x = cx + x1 * radius,
                y = cy - y1 * radius,
                z = z2,
                r = (rBase + rDepth * depth + if (inActive) rActive else 0f) * rs,
                white = inkFar - inkSpan * depth - if (inActive) 0.14f else 0f,
                a = 1f,
                rMin = rMin
            )
        }
    }
    buf.sortDotsByZ()
}

private fun buildWave(
    buf: OrbScratchBuffer,
    size: Float,
    t: Double,
    o: Map<String, Double>
) {
    val cx = size * 0.5f
    val cy = size * 0.5f
    val rSphere = cx * 0.874f
    val yaw = (t * 0.18).toFloat()
    val tilt = 0.38f
    val st = sin(tilt)
    val ct = cos(tilt)
    val sy = sin(yaw)
    val cyw = cos(yaw)

    val rs = radiusScale(size.toDouble(), o["rsPow"] ?: 0.6)
    val rBase = (o["rBase"] ?: 0.6).toFloat()
    val rDepth = (o["rDepth"] ?: 1.7).toFloat()
    val rMin = (o["rMin"] ?: 0.3).toFloat()
    val rings = (o["rings"] ?: 15.0).toInt()
    val lonDensity = (o["lonDensity"] ?: 40.0).toFloat()
    val piF = PI.toFloat()
    val twoPi = piF * 2f

    for (ri in 0..rings) {
        val lat = -piF * 0.5f + (ri.toFloat() / rings) * piF
        val cosLat = cos(lat)
        val sinLat = sin(lat)
        val w = (0.62 * sin(t * 2.1 - ri * 0.52) + 0.38 * sin(t * 1.27 + ri * 0.83)).toFloat()
        val rr = rSphere * (0.88f + 0.105f * w)
        val crest = max(0f, w)
        val lonCount = max(1, (abs(cosLat) * lonDensity).roundToInt())
        for (lj in 0 until lonCount) {
            val lon = (lj.toFloat() / lonCount) * twoPi
            val x = cosLat * cos(lon) * rr
            val y = sinLat * rr
            val z = cosLat * sin(lon) * rr
            val x1 = x * cyw + z * sy
            val z1 = -x * sy + z * cyw
            val y1 = y * ct - z1 * st
            val z2 = y * st + z1 * ct
            val depth = (z2 / rSphere + 1f) * 0.5f
            buf.addDot(
                x = cx + x1,
                y = cy - y1,
                z = z2,
                r = (rBase + rDepth * depth) * (1f + 0.4f * crest) * rs,
                white = 0.66f - 0.56f * depth - 0.1f * crest,
                a = 1f,
                rMin = rMin
            )
        }
    }
    buf.sortDotsByZ()
}

private fun buildBraid(
    buf: OrbScratchBuffer,
    cache: StaticModeCache,
    size: Float,
    t: Double,
    o: Map<String, Double>
) {
    val cx = size * 0.5f
    val cy = size * 0.5f
    val rSphere = cx * 0.76f
    val yaw = (t * 0.4).toFloat()
    val tilt = 0.3f
    val st = sin(tilt)
    val ct = cos(tilt)
    val sy = sin(yaw)
    val cyw = cos(yaw)

    val rs = radiusScale(size.toDouble(), o["rsPow"] ?: 0.6)
    val rMin = (o["rMin"] ?: 0.3).toFloat()
    val ghostN = (o["ghostN"] ?: 120.0).toInt().coerceAtMost(cache.fibCount)
    val strandN = (o["strandN"] ?: 52.0).toInt()
    val turns = (o["turns"] ?: 3.0).toFloat()
    val rBase = (o["rBase"] ?: 1.2).toFloat()
    val rDepth = (o["rDepth"] ?: 1.8).toFloat()
    val ghostR = 0.8f * rs

    for (i in 0 until ghostN) {
        val x = cache.fibX[i] * rSphere
        val y = cache.fibY[i] * rSphere
        val z = cache.fibZ[i] * rSphere
        val x1 = x * cyw + z * sy
        val z1 = -x * sy + z * cyw
        val y1 = y * ct - z1 * st
        val z2 = y * st + z1 * ct
        val depth = (z2 / rSphere + 1f) * 0.5f
        buf.addDot(
            x = cx + x1,
            y = cy - y1,
            z = z2,
            r = ghostR,
            white = 0.78f,
            a = 0.1f + 0.22f * depth,
            rMin = rMin
        )
    }

    val piF = PI.toFloat()
    for (s in 0 until 3) {
        val phase = (s / 3f) * 2f * piF
        for (i in 0 until strandN) {
            val u = (frac(i.toDouble() / strandN + t * 0.045) * 2.0 - 1.0).toFloat() * 0.96f
            val surf = sqrt(max(0f, 1f - u * u))
            val endFade = min(1f, (1f - abs(u)) / 0.1f)
            val a = u * piF * turns + phase
            val weave = 1f + 0.075f * sin(u * piF * turns * 2f + phase * 2f + (t * 0.8).toFloat())
            val rr = surf * rSphere * weave
            val x = cos(a) * rr
            val y = u * rSphere * weave
            val z = sin(a) * rr
            val x1 = x * cyw + z * sy
            val z1 = -x * sy + z * cyw
            val y1 = y * ct - z1 * st
            val z2 = y * st + z1 * ct
            val depth = (z2 / rSphere + 1f) * 0.5f
            buf.addDot(
                x = cx + x1,
                y = cy - y1,
                z = z2,
                r = (rBase + rDepth * depth) * rs,
                white = 0.55f - 0.45f * depth,
                a = endFade * (0.45f + 0.55f * depth),
                rMin = rMin
            )
        }
    }
    buf.sortDotsByZ()
}

private fun buildRibbon(
    buf: OrbScratchBuffer,
    cache: StaticModeCache,
    size: Float,
    t: Double,
    o: Map<String, Double>
) {
    val cx = size * 0.5f
    val cy = size * 0.5f
    val rSphere = cx * 0.78f
    val spin = (o["spin"] ?: 1.0).toFloat()
    val camTilt = 0.3f
    val yaw = (t * 0.1).toFloat() * spin
    val st = sin(camTilt)
    val ct = cos(camTilt)
    val sy = sin(yaw)
    val cyw = cos(yaw)

    val rs = radiusScale(size.toDouble(), o["rsPow"] ?: 0.6)
    val rMin = (o["rMin"] ?: 0.3).toFloat()
    val faceOn = (o["faceOn"] ?: 0.0) != 0.0

    val ghostN = (o["ghostN"] ?: 110.0).toInt().coerceAtMost(cache.fibCount)
    val ghostR = 0.8f * rs
    for (i in 0 until ghostN) {
        val x = cache.fibX[i] * rSphere
        val y = cache.fibY[i] * rSphere
        val z = cache.fibZ[i] * rSphere
        val x1 = x * cyw + z * sy
        val z1 = -x * sy + z * cyw
        val y1 = y * ct - z1 * st
        val z2 = y * st + z1 * ct
        val depth = (z2 / rSphere + 1f) * 0.5f
        buf.addDot(
            x = cx + x1,
            y = cy - y1,
            z = z2,
            r = ghostR,
            white = 0.78f,
            a = 0.1f + 0.22f * depth,
            rMin = rMin
        )
    }

    val ya = (t * 0.24).toFloat() * spin
    val ta = if (faceOn) -camTilt else (0.55 + 0.3 * sin(t * 0.18) * spin).toFloat()
    val ux = cos(ya)
    val uz = sin(ya)
    val sinTa = sin(ta)
    val vx = -uz * sinTa
    val vy = cos(ta)
    val vz = ux * sinTa
    val nx = -uz * vy
    val ny = uz * vx - ux * vz
    val nz = ux * vy

    val wobMul = (o["wobMul"] ?: 1.0).toFloat()
    val wobAmp = 0.23f * wobMul
    val baseR = if (faceOn) rSphere / (1f + 0.85f * wobAmp) else rSphere
    val baseLanes = o["lanes"] ?: 5.0
    val segs = cache.segs
    val lanes = max(1, (baseLanes * (o["bandMul"] ?: 1.0)).roundToInt())
    val rBase = (o["rBase"] ?: 1.2).toFloat()
    val rDepth = (o["rDepth"] ?: 1.8).toFloat()
    val t17 = (t * 1.7).toFloat()
    val t11 = (t * 1.1).toFloat()
    val twoPi = (2.0 * PI).toFloat()

    for (w in 0 until lanes) {
        val laneOff = (w - (lanes - 1) * 0.5f) * 0.075f
        val edge = abs(w - (lanes - 1) * 0.5f) / max(1f, (lanes - 1) * 0.5f)
        val edgeScale = (1f - 0.25f * edge) * rs
        val wPhase = w * 0.22f - t17
        for (k in 0 until segs) {
            val a = (k.toFloat() / segs) * twoPi
            val wob = (0.16f * sin(a * 3f + wPhase) + 0.07f * sin(a * 5f + t11)) * wobMul
            val radial = if (faceOn) 1f + wob else 1f
            val off = if (faceOn) laneOff else laneOff + wob
            val ca = cache.segCos[k]
            val sa = cache.segSin[k]
            val x = ux * ca + vx * sa + nx * off
            val y = vy * sa + ny * off
            val z = uz * ca + vz * sa + nz * off
            val invL = 1f / sqrt(x * x + y * y + z * z)
            val rr = baseR * radial * invL
            val sx = x * rr
            val syPos = y * rr
            val sz = z * rr
            val x1 = sx * cyw + sz * sy
            val z1 = -sx * sy + sz * cyw
            val y1 = syPos * ct - z1 * st
            val z2 = syPos * st + z1 * ct
            val depth = (z2 / rSphere + 1f) * 0.5f
            buf.addDot(
                x = cx + x1,
                y = cy - y1,
                z = z2,
                r = (rBase + rDepth * depth) * edgeScale,
                white = 0.52f - 0.44f * depth + 0.18f * edge,
                a = 0.4f + 0.6f * depth,
                rMin = rMin
            )
        }
    }
    buf.sortDotsByZ()
}

private fun buildWeb(
    buf: OrbScratchBuffer,
    cache: StaticModeCache,
    size: Float,
    t: Double,
    o: Map<String, Double>
) {
    val cx = size * 0.5f
    val cy = size * 0.5f
    val rSphere = cx * 0.8f * (o["spread"] ?: 1.0).toFloat()
    val yaw = (t * 0.12).toFloat()
    val tilt = 0.32f
    val st = sin(tilt)
    val ct = cos(tilt)
    val sy = sin(yaw)
    val cyw = cos(yaw)

    val rs = radiusScale(size.toDouble(), o["rsPow"] ?: 0.6)
    val rMin = (o["rMin"] ?: 0.3).toFloat()
    val nodeN = (o["nodeN"] ?: 30.0).toInt().coerceAtMost(64).coerceAtMost(cache.fibCount)
    val thr = (o["thr"] ?: 0.72).toFloat()
    val thrSq = thr * thr
    val nodeR = (o["nodeR"] ?: 1.4).toFloat()
    val nodeRDepth = (o["nodeRDepth"] ?: 1.8).toFloat()
    val lineStroke = max(0.6f, (o["lineW"] ?: 0.8).toFloat() * rs)

    for (i in 0 until nodeN) {
        val x = cache.fibX[i] + 0.3f * (vnoise(i * 0.31 + 9.0, t * 0.24).toFloat() - 0.5f) * 2f
        val y = cache.fibY[i] + 0.3f * (vnoise(i * 0.53 + 27.0, t * 0.21).toFloat() - 0.5f) * 2f
        val z = cache.fibZ[i] + 0.3f * (vnoise(i * 0.77 + 55.0, t * 0.27).toFloat() - 0.5f) * 2f
        val invL = 1f / sqrt(x * x + y * y + z * z)
        val nx = x * invL
        val ny = y * invL
        val nz = z * invL
        buf.nodeX[i] = nx
        buf.nodeY[i] = ny
        buf.nodeZ[i] = nz

        val x1 = nx * cyw + nz * sy
        val z1 = -nx * sy + nz * cyw
        val y1 = ny * ct - z1 * st
        val z2 = ny * st + z1 * ct
        buf.projX[i] = cx + x1 * rSphere
        buf.projY[i] = cy - y1 * rSphere
        buf.projZ[i] = z2
    }

    for (i in 0 until nodeN) {
        val nix = buf.nodeX[i]
        val niy = buf.nodeY[i]
        val niz = buf.nodeZ[i]
        for (j in i + 1 until nodeN) {
            val dx = nix - buf.nodeX[j]
            val dy = niy - buf.nodeY[j]
            val dz = niz - buf.nodeZ[j]
            val distSq = dx * dx + dy * dy + dz * dz
            if (distSq >= thrSq) continue
            val dist = sqrt(distSq)
            val depth = ((buf.projZ[i] + buf.projZ[j]) * 0.5f + 1f) * 0.5f
            buf.addLine(
                x1 = buf.projX[i],
                y1 = buf.projY[i],
                x2 = buf.projX[j],
                y2 = buf.projY[j],
                white = 0.42f,
                a = (1f - dist / thr) * (0.3f + 0.55f * depth),
                stroke = lineStroke
            )
        }
    }

    val t14 = (t * 1.4).toFloat()
    for (i in 0 until nodeN) {
        val z = buf.projZ[i]
        val depth = (z + 1f) * 0.5f
        val pulse = 1f + 0.25f * sin(t14 + i * 2.7f)
        buf.addDot(
            x = buf.projX[i],
            y = buf.projY[i],
            z = z,
            r = (nodeR + nodeRDepth * depth) * pulse * rs,
            white = 0.55f - 0.45f * depth,
            a = 1f,
            rMin = rMin
        )
    }

    val signals = (o["signals"] ?: 5.0).toInt()
    for (s in 0 until signals) {
        val seg = floor(t * 0.55 + s * 7.31)
        val a = floor(hashD(seg, s * 3.1 + 1.7) * nodeN).toInt().coerceIn(0, nodeN - 1)
        val b = floor(hashD(seg, s * 5.7 + 4.2) * nodeN).toInt().coerceIn(0, nodeN - 1)
        if (a == b) continue
        val f = frac(t * 0.55 + s * 7.31).toFloat()
        val x = buf.nodeX[a] + (buf.nodeX[b] - buf.nodeX[a]) * f
        val y = buf.nodeY[a] + (buf.nodeY[b] - buf.nodeY[a]) * f
        val z = buf.nodeZ[a] + (buf.nodeZ[b] - buf.nodeZ[a]) * f
        val invL = 1f / max(1e-6f, sqrt(x * x + y * y + z * z))
        val nx = x * invL
        val ny = y * invL
        val nz = z * invL
        val x1 = nx * cyw + nz * sy
        val z1 = -nx * sy + nz * cyw
        val y1 = ny * ct - z1 * st
        val z2 = ny * st + z1 * ct
        val depth = (z2 + 1f) * 0.5f
        buf.addDot(
            x = cx + x1 * rSphere,
            y = cy - y1 * rSphere,
            z = z2,
            r = (nodeR * 1.5f + nodeRDepth * depth) * rs,
            white = 0.05f,
            a = 0.5f + 0.5f * depth,
            rMin = rMin
        )
    }

    buf.sortDotsByZ()
}

private fun fillOrbBuffer(
    buf: OrbScratchBuffer,
    cache: StaticModeCache,
    mode: OrbModeKey,
    size: Float,
    t: Double,
    opts: Map<String, Double>
) {
    buf.reset()
    when (mode) {
        OrbModeKey.GLOBE -> buildGlobe(buf, size, t, opts)
        OrbModeKey.RUBIK -> buildRubik(buf, cache, size, t, opts)
        OrbModeKey.WAVE -> buildWave(buf, size, t, opts)
        OrbModeKey.WEB -> buildWeb(buf, cache, size, t, opts)
        OrbModeKey.BRAID -> buildBraid(buf, cache, size, t, opts)
        OrbModeKey.RIBBON -> buildRibbon(buf, cache, size, t, opts)
        OrbModeKey.RING -> buildRibbon(buf, cache, size, t, opts)
    }
}

// --- Compose UI components ---------------------------------------------------------------------

@Composable
fun ThinkingOrb(
    state: ThinkingOrbState = ThinkingOrbState.BREATHING,
    size: Dp = 280.dp,
    preset: ThinkingOrbPresetSize = ThinkingOrbPresetSize.PX_64,
    speed: Double = 1.0,
    paused: Boolean = false,
    appearProgress: Float = 1f,
    inkColor: Color = MaterialTheme.colorScheme.primary,
    paperColor: Color = MaterialTheme.colorScheme.surface,
    modifier: Modifier = Modifier
) {
    var prevState by remember { mutableStateOf(state) }
    var targetState by remember { mutableStateOf(state) }
    val morphProgress = remember { Animatable(1f) }

    LaunchedEffect(state) {
        if (state != targetState) {
            prevState = targetState
            targetState = state
            morphProgress.snapTo(0f)
            morphProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 820, easing = FastOutSlowInEasing)
            )
        }
    }

    val currResolved = remember(targetState, preset) { resolvePreset(targetState, preset) }
    val currCache = remember(currResolved) { StaticModeCache(currResolved) }
    val prevResolved = remember(prevState, preset) { resolvePreset(prevState, preset) }
    val prevCache = remember(prevResolved) { StaticModeCache(prevResolved) }

    val currScratch = remember { OrbScratchBuffer() }
    val prevScratch = remember { OrbScratchBuffer() }
    val colorLut = remember(inkColor, paperColor) {
        Array(65) { i -> lerp(inkColor, paperColor, i / 64f) }
    }

    val effSpeed = currResolved.speed * speed
    var tSec by remember { mutableDoubleStateOf(0.6) }

    LaunchedEffect(paused, effSpeed) {
        if (paused) return@LaunchedEffect
        var startNanos = -1L
        val baseT = tSec
        while (isActive) {
            withFrameNanos { frameNanos ->
                if (startNanos < 0L) startNanos = frameNanos
                val elapsed = (frameNanos - startNanos) / 1_000_000_000.0
                tSec = baseT + elapsed * effSpeed
            }
        }
    }

    val density = LocalDensity.current.density
    val logicalSize = size.value.coerceAtLeast(16f)
    val dotScale = 1.35f * density
    val strokeScale = 1.3f * density

    Canvas(
        modifier = modifier
            .size(size)
            .semantics {
                role = Role.Image
                contentDescription = targetState.label
            }
    ) {
        val m = morphProgress.value
        fillOrbBuffer(currScratch, currCache, currResolved.mode, logicalSize, tSec, currResolved.opts)

        if (m >= 0.999f || prevState == targetState) {
            val form = appearProgress.coerceIn(0f, 1f)
            val isForming = form < 0.999f
            val centerPx = (logicalSize * 0.5f) * density
            val spread = if (isForming) 1f + (1f - form) * 0.28f else 1f
            val lineAlphaMul = if (isForming) form * form else 1f
            val dotRadiusMul = if (isForming) 0.30f + 0.70f * form else 1f

            if (lineAlphaMul > 0.01f) {
                for (i in 0 until currScratch.lineCount) {
                    val lutIdx = (currScratch.lineW[i] * 0.35f * 64f).toInt().coerceIn(0, 64)
                    val alpha = ((0.50f + 0.50f * currScratch.lineA[i]) * lineAlphaMul).coerceIn(0f, 1f)
                    val color = colorLut[lutIdx].copy(alpha = alpha)
                    val x1 = centerPx + (currScratch.lineX1[i] * density - centerPx) * spread
                    val y1 = centerPx + (currScratch.lineY1[i] * density - centerPx) * spread
                    val x2 = centerPx + (currScratch.lineX2[i] * density - centerPx) * spread
                    val y2 = centerPx + (currScratch.lineY2[i] * density - centerPx) * spread
                    drawLine(
                        color = color,
                        start = Offset(x1, y1),
                        end = Offset(x2, y2),
                        strokeWidth = currScratch.lineStroke[i] * strokeScale * dotRadiusMul,
                        cap = StrokeCap.Round
                    )
                }
            }
            if (form > 0.01f) {
                for (k in 0 until currScratch.dotCount) {
                    val idx = currScratch.order[k]
                    val lutIdx = (currScratch.dotW[idx] * 0.35f * 64f).toInt().coerceIn(0, 64)
                    val alpha = ((0.50f + 0.50f * currScratch.dotA[idx]) * form).coerceIn(0f, 1f)
                    val color = colorLut[lutIdx].copy(alpha = alpha)
                    val px = centerPx + (currScratch.dotX[idx] * density - centerPx) * spread
                    val py = centerPx + (currScratch.dotY[idx] * density - centerPx) * spread
                    drawCircle(
                        color = color,
                        radius = currScratch.dotR[idx] * dotScale * dotRadiusMul,
                        center = Offset(px, py)
                    )
                }
            }
        } else {
            // Smooth particle-by-particle morph from prevState -> targetState
            fillOrbBuffer(prevScratch, prevCache, prevResolved.mode, logicalSize, tSec, prevResolved.opts)

            val prevAlphaMul = 1f - m
            if (prevAlphaMul > 0.02f) {
                for (i in 0 until prevScratch.lineCount) {
                    val lutIdx = (prevScratch.lineW[i] * 0.35f * 64f).toInt().coerceIn(0, 64)
                    val alpha = ((0.50f + 0.50f * prevScratch.lineA[i]) * prevAlphaMul).coerceIn(0f, 1f)
                    val color = colorLut[lutIdx].copy(alpha = alpha)
                    drawLine(
                        color = color,
                        start = Offset(prevScratch.lineX1[i] * density, prevScratch.lineY1[i] * density),
                        end = Offset(prevScratch.lineX2[i] * density, prevScratch.lineY2[i] * density),
                        strokeWidth = prevScratch.lineStroke[i] * strokeScale,
                        cap = StrokeCap.Round
                    )
                }
            }
            if (m > 0.02f) {
                for (i in 0 until currScratch.lineCount) {
                    val lutIdx = (currScratch.lineW[i] * 0.35f * 64f).toInt().coerceIn(0, 64)
                    val alpha = ((0.50f + 0.50f * currScratch.lineA[i]) * m).coerceIn(0f, 1f)
                    val color = colorLut[lutIdx].copy(alpha = alpha)
                    drawLine(
                        color = color,
                        start = Offset(currScratch.lineX1[i] * density, currScratch.lineY1[i] * density),
                        end = Offset(currScratch.lineX2[i] * density, currScratch.lineY2[i] * density),
                        strokeWidth = currScratch.lineStroke[i] * strokeScale,
                        cap = StrokeCap.Round
                    )
                }
            }

            val pCount = prevScratch.dotCount
            val cCount = currScratch.dotCount
            val total = max(pCount, cCount)
            if (total > 0 && pCount > 0 && cCount > 0) {
                for (k in 0 until total) {
                    val pIdx = prevScratch.order[(k * pCount) / total]
                    val cIdx = currScratch.order[(k * cCount) / total]
                    val x = prevScratch.dotX[pIdx] + (currScratch.dotX[cIdx] - prevScratch.dotX[pIdx]) * m
                    val y = prevScratch.dotY[pIdx] + (currScratch.dotY[cIdx] - prevScratch.dotY[pIdx]) * m
                    val r = prevScratch.dotR[pIdx] + (currScratch.dotR[cIdx] - prevScratch.dotR[pIdx]) * m
                    val w = (prevScratch.dotW[pIdx] + (currScratch.dotW[cIdx] - prevScratch.dotW[pIdx]) * m) * 0.35f
                    val rawA = prevScratch.dotA[pIdx] + (currScratch.dotA[cIdx] - prevScratch.dotA[pIdx]) * m
                    val alpha = (0.50f + 0.50f * rawA).coerceIn(0f, 1f)
                    val lutIdx = (w * 64f).toInt().coerceIn(0, 64)
                    drawCircle(
                        color = colorLut[lutIdx].copy(alpha = alpha),
                        radius = r * dotScale,
                        center = Offset(x * density, y * density)
                    )
                }
            }
        }
    }
}

private val IDLE_ORB_CYCLE = listOf(
    ThinkingOrbState.BREATHING,
    ThinkingOrbState.SEARCHING,
    ThinkingOrbState.LISTENING,
    ThinkingOrbState.CONNECTING,
    ThinkingOrbState.WEAVING,
    ThinkingOrbState.COMPOSING,
    ThinkingOrbState.SOLVING
)

// 7-second choreographed generation sequence:
// 0.0-1.0s Planning (BREATHING) -> 1.0-2.2s Thinking (SOLVING) ->
// 2.2-3.4s Searching (SEARCHING) -> 3.4-4.5s Connecting (CONNECTING) ->
// 4.5-5.6s Weaving (WEAVING) -> 5.6s+ Composing (COMPOSING) -> Success: BREATHING zoom-out
private val GEN_CHOREO_STATES = listOf(
    ThinkingOrbState.BREATHING,
    ThinkingOrbState.SOLVING,
    ThinkingOrbState.SEARCHING,
    ThinkingOrbState.CONNECTING,
    ThinkingOrbState.WEAVING,
    ThinkingOrbState.COMPOSING
)

private val GEN_CHOREO_DURATIONS_MS = longArrayOf(1000L, 1200L, 1200L, 1100L, 1100L)

/**
 * Drop-in replacement stage for [AiLibraryIndicatorsAnimation] when the user
 * selects the "Thinking Orbs" style in Settings -> Appearance (YTM, Android 15+).
 */
@Composable
internal fun ThinkingOrbStage(
    isGenerating: Boolean,
    isSuccess: Boolean = false,
    @Suppress("UNUSED_PARAMETER") status: String? = null,
    externalSuccessProgress: (() -> Float)? = null,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    var choreoIdx by remember { mutableIntStateOf(0) }
    var idleCycleIdx by remember { mutableIntStateOf(0) }

    val density = LocalDensity.current
    val offscreenStartY = with(density) { 56.dp.toPx() }
    val enterOffsetY = remember { Animatable(offscreenStartY) }
    val enterScale = remember { Animatable(0.55f) }
    val enterAlpha = remember { Animatable(0f) }

    // Defer mounting the orb canvas in the bottom sheet until SmoothModalBottomSheet
    // finishes lifting up (~420ms), then spring-rise + scale in like MusicRecognitionOverlay.
    var sheetSettled by remember(isGenerating) { mutableStateOf(isGenerating) }
    LaunchedEffect(isGenerating) {
        if (!isGenerating) {
            sheetSettled = false
            enterOffsetY.snapTo(offscreenStartY)
            enterScale.snapTo(0.55f)
            enterAlpha.snapTo(0f)
            delay(420L)
            sheetSettled = true
        } else {
            sheetSettled = true
            enterOffsetY.snapTo(offscreenStartY)
            enterScale.snapTo(0.6f)
            enterAlpha.snapTo(0f)
        }
        launch {
            enterOffsetY.animateTo(
                targetValue = 0f,
                animationSpec = spring(dampingRatio = 0.78f, stiffness = 180f)
            )
        }
        launch {
            enterScale.animateTo(
                targetValue = 1f,
                animationSpec = spring(dampingRatio = 0.76f, stiffness = 180f)
            )
        }
        launch {
            enterAlpha.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 380)
            )
        }
    }

    // Idle sheet: round through all orb states one by one smoothly
    LaunchedEffect(isGenerating, isSuccess, sheetSettled) {
        if (!isGenerating && !isSuccess && sheetSettled) {
            while (true) {
                delay(3200L)
                idleCycleIdx = (idleCycleIdx + 1) % IDLE_ORB_CYCLE.size
            }
        }
    }

    // Active generation: deterministic 7s choreography (Planning -> Thinking -> Searching -> Connecting -> Weaving -> Composing)
    LaunchedEffect(isGenerating, isSuccess) {
        if (isGenerating && !isSuccess) {
            choreoIdx = 0
            for (stepDuration in GEN_CHOREO_DURATIONS_MS) {
                delay(stepDuration)
                choreoIdx = (choreoIdx + 1).coerceAtMost(GEN_CHOREO_STATES.lastIndex)
            }
        }
    }

    val internalSuccessProgress = remember { Animatable(0f) }
    LaunchedEffect(isSuccess, externalSuccessProgress == null) {
        if (externalSuccessProgress == null) {
            if (isSuccess) {
                internalSuccessProgress.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(1380, easing = LinearEasing)
                )
            } else {
                internalSuccessProgress.snapTo(0f)
            }
        }
    }

    val containerHeight by animateDpAsState(
        targetValue = if (isGenerating) 360.dp else 268.dp,
        animationSpec = tween(durationMillis = 520),
        label = "orb_stage_height"
    )
    val orbSize by animateDpAsState(
        targetValue = if (isGenerating) 320.dp else 256.dp,
        animationSpec = tween(durationMillis = 520),
        label = "orb_size"
    )

    val activeState = when {
        isSuccess -> ThinkingOrbState.BREATHING
        isGenerating -> GEN_CHOREO_STATES[choreoIdx]
        else -> IDLE_ORB_CYCLE[idleCycleIdx]
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(containerHeight)
            .let { base ->
                if (!isGenerating && !isSuccess && sheetSettled) {
                    base.clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) {
                        idleCycleIdx = (idleCycleIdx + 1) % IDLE_ORB_CYCLE.size
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                } else {
                    base
                }
            }
            .graphicsLayer {
                val p = externalSuccessProgress?.invoke() ?: internalSuccessProgress.value
                if (isSuccess && p > 0f) {
                    val expandT = ((p - 0.32f) / 0.38f).coerceIn(0f, 1f)
                    val expandEase = FastOutSlowInEasing.transform(expandT)
                    val revealT = ((p - 0.70f) / 0.30f).coerceIn(0f, 1f)
                    val portalAlpha = (1f - FastOutSlowInEasing.transform(revealT)).coerceIn(0f, 1f)
                    val zoom = 1f + 4.8f * expandEase
                    scaleX = zoom
                    scaleY = zoom
                    alpha = portalAlpha
                } else {
                    translationY = enterOffsetY.value
                    scaleX = enterScale.value
                    scaleY = enterScale.value
                    alpha = enterAlpha.value
                }
            },
        contentAlignment = Alignment.Center
    ) {
        if (sheetSettled || isGenerating) {
            ThinkingOrb(
                state = activeState,
                size = orbSize,
                preset = ThinkingOrbPresetSize.PX_64,
                inkColor = MaterialTheme.colorScheme.primary,
                paperColor = MaterialTheme.colorScheme.surface
            )
        }
    }
}
