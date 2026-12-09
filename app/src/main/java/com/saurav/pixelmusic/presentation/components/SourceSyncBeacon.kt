package com.saurav.pixelmusic.presentation.components

import android.graphics.Paint
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.zIndex
import com.saurav.pixelmusic.presentation.components.lyrics.pixelmusic.agslRenderEffect
import com.saurav.pixelmusic.presentation.components.lyrics.pixelmusic.asAgslPaintShader
import com.saurav.pixelmusic.presentation.components.lyrics.pixelmusic.createAgslShader
import com.saurav.pixelmusic.presentation.components.lyrics.pixelmusic.setAgslColorUniform
import com.saurav.pixelmusic.presentation.components.lyrics.pixelmusic.setAgslUniform
import com.saurav.pixelmusic.utils.AndroidVersionCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicLong

enum class SyncSourceType {
    YOUTUBE,
    LASTFM,
    AI_MIX,
    SPOTIFY,
    SHAZAM
}

data class SourceSyncEvent(
    val id: Long,
    val source: SyncSourceType,
    val title: String,
    val subtitle: String? = null,
    val isUpload: Boolean = false
)

/**
 * Global AirDrop-inspired top-of-screen AGSL beacon for major online data syncs
 * (YouTube uploads/fetches, Last.fm mixes/searches, AI Mix generation, and imports).
 *
 * Scoped strictly to the top 1/3 of the screen with an off-screen virtual origin so the
 * liquid refractive wave glides in already formed, slow, and calm — without page squeeze,
 * harsh white blowout, or edge artifacts.
 */
object SourceSyncBeacon {
    @Volatile
    var isEnabled: Boolean = true

    private val idCounter = AtomicLong(1L)
    private val hostIdCounter = AtomicLong(1L)
    private val _currentEvent = MutableStateFlow<SourceSyncEvent?>(null)
    val currentEvent: StateFlow<SourceSyncEvent?> = _currentEvent.asStateFlow()

    internal val activeHostIds = mutableStateListOf<Long>()

    // Live frame-by-frame animation state read inside graphicsLayer (draw/layer phase only, zero recomposition).
    internal var liveEventId by mutableLongStateOf(0L)
    internal var liveActive by mutableStateOf(false)
    internal var liveProgress by mutableFloatStateOf(0f)
    internal var liveIsUpload by mutableStateOf(false)

    @Volatile
    private var lastEmitKey: String = ""

    @Volatile
    private var lastEmitMs: Long = 0L

    internal fun allocateHostId(): Long = hostIdCounter.getAndIncrement()

    internal fun registerHost(hostId: Long) {
        if (!activeHostIds.contains(hostId)) {
            activeHostIds.add(hostId)
        }
    }

    internal fun unregisterHost(hostId: Long) {
        activeHostIds.remove(hostId)
    }

    internal fun beginLiveState(event: SourceSyncEvent) {
        liveEventId = event.id
        liveIsUpload = event.isUpload
        liveProgress = 0f
        liveActive = true
    }

    internal fun resetLiveStateIfMatches(eventId: Long) {
        if (liveEventId == eventId) {
            liveActive = false
            liveProgress = 0f
        }
    }

    fun emit(
        source: SyncSourceType,
        title: String,
        subtitle: String? = null,
        isUpload: Boolean = false,
        force: Boolean = false
    ) {
        if (!AndroidVersionCompat.supportsSourceSyncAnimation || !isEnabled) return
        val cleanTitle = title.trim()
        if (cleanTitle.isEmpty()) return
        val cleanSubtitle = subtitle?.trim()?.takeIf { it.isNotEmpty() }

        val now = System.currentTimeMillis()
        val dedupeKey = "${source.name}|$cleanTitle|${cleanSubtitle.orEmpty()}|$isUpload"
        if (!force && dedupeKey == lastEmitKey && (now - lastEmitMs) < 1200L) return
        lastEmitKey = dedupeKey
        lastEmitMs = now

        _currentEvent.value = SourceSyncEvent(
            id = idCounter.getAndIncrement(),
            source = source,
            title = cleanTitle,
            subtitle = cleanSubtitle,
            isUpload = isUpload
        )
    }

    internal fun dismissIfMatches(id: Long) {
        resetLiveStateIfMatches(id)
        if (_currentEvent.value?.id == id) {
            _currentEvent.value = null
        }
    }
}

/**
 * Layer 1: Top-third AGSL RuntimeShader RenderEffect.
 * Uses a virtual origin above the top bezel (0.5, -0.24) so the curved wavefront enters
 * already formed and wide, refracting the underlying UI gently with subtle RGB chromatic
 * dispersion strictly within the top 1/3 of the viewport.
 */
private const val AirDropShockwaveRenderAgsl = """
uniform shader composable;
uniform float2 iResolution;
uniform float iTime;
uniform float iReverse;
layout(color) uniform half4 iTint;

half4 main(float2 fragCoord) {
    float2 res = max(iResolution, float2(1.0));
    float2 uv = fragCoord / res;

    // Fast-path outside the top ~1/3 of the screen: untouched pixels
    if (uv.y > 0.38) {
        return composable.eval(fragCoord);
    }

    float aspect = res.x / res.y;

    // Virtual origin well above the top bezel so the arc arrives already formed and smooth
    float2 center = float2(0.5, -0.24);
    float2 diff = uv - center;
    float2 scaledDiff = float2(diff.x * aspect * 0.72, diff.y);
    float dist = length(scaledDiff);
    float angle = atan(scaledDiff.y, scaledDiff.x);

    // Very gentle organic wave contour (calm liquid glass, no chaotic wobble)
    float liquidWarp = (
        sin(angle * 3.0 + iTime * 2.4) * 0.007 +
        cos(angle * 2.0 - iTime * 1.8) * 0.004
    );
    float organicDist = dist + liquidWarp;

    // Download (iReverse == 0): glides smoothly down from virtual space into top 1/3
    // Upload   (iReverse == 1): glides smoothly up from top 1/3 back into virtual space
    float flow = mix(iTime, 1.0 - iTime, step(0.5, iReverse));

    // Wave starts just above y=0 (dist ~0.24) and dissolves cleanly before y=0.36 (dist ~0.60)
    float radius = mix(0.16, 0.62, flow);
    float bandDelta = (organicDist - radius) / 0.085;
    float band = exp(-bandDelta * bandDelta);

    // Smooth vertical feathering strictly to the top 1/3 of the screen
    float topThirdMask = 1.0 - smoothstep(0.17, 0.36, uv.y);
    // Silky fade-in and fade-out envelope
    float env = smoothstep(0.0, 0.14, iTime) * (1.0 - smoothstep(0.68, 1.0, iTime));
    float strength = band * topThirdMask * env;

    // Feather displacement smoothly to 0 at screen edges so sampling never hits
    // out-of-bounds transparent-black pixels (which caused the sharp dark bar at y=0)
    float edgeGuard = smoothstep(0.0, 0.04, uv.y)
                    * smoothstep(0.0, 0.025, uv.x)
                    * smoothstep(0.0, 0.025, 1.0 - uv.x);

    // Calm radial refraction vector in UV space
    float2 dir = normalize(scaledDiff + float2(0.0, 0.0001));
    float2 uvDir = float2(dir.x / max(aspect * 0.72, 0.001), dir.y);
    float disp = strength * 0.015 * edgeGuard;

    // Sample strictly inside interior pixel centers so Skia never reads transparent border texels
    float2 minPx = float2(1.5, 1.5);
    float2 maxPx = max(res - float2(1.5, 1.5), minPx);
    float2 coordR = clamp((uv - uvDir * (disp * 1.24)) * res, minPx, maxPx);
    float2 coordG = clamp((uv - uvDir * (disp * 1.00)) * res, minPx, maxPx);
    float2 coordB = clamp((uv - uvDir * (disp * 0.76)) * res, minPx, maxPx);

    half r = composable.eval(coordR).r;
    half g = composable.eval(coordG).g;
    half b = composable.eval(coordB).b;
    half a = composable.eval(fragCoord).a;

    // Subtle glassy prism sheen without white blowout
    float leadDelta = (organicDist - (radius + 0.025)) / 0.045;
    float trailDelta = (organicDist - (radius - 0.035)) / 0.055;
    float leadFringe = exp(-leadDelta * leadDelta) * topThirdMask * env;
    float trailFringe = exp(-trailDelta * trailDelta) * topThirdMask * env;

    half3 cyanTint = half3(0.45, 0.82, 0.98) * half(leadFringe * 0.14);
    half3 accentTint = mix(half3(0.72, 0.56, 0.96), iTint.rgb, half(0.55)) * half(trailFringe * 0.13);
    half3 sheen = mix(iTint.rgb, half3(0.86, 0.93, 1.0), half(0.35)) * half(strength * 0.14);

    half3 rgb = clamp(half3(r, g, b) + cyanTint + accentTint + sheen, half3(0.0), half3(1.0));
    return half4(rgb, a);
}
"""

/**
 * Layer 2: Soft top-third atmospheric aurora wash.
 * Anchored to the same off-screen virtual origin so there are zero sharp edges,
 * zero white hotspots, and zero banding on OLED displays.
 */
private const val AirDropTopAuroraAgsl = """
uniform float2 uResolution;
uniform float uProgress;
uniform float uReverse;
layout(color) uniform half4 uColor;

float hash12(float2 p) {
    float3 p3 = fract(float3(p.xyx) * 0.1031);
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.x + p3.y) * p3.z);
}

half4 main(float2 fragCoord) {
    float2 res = max(uResolution, float2(1.0));
    float2 uv = fragCoord / res;
    float aspect = res.x / res.y;

    // Virtual origin well above the top bezel (in top-third local coordinates)
    float2 origin = float2(0.5, -0.68);
    float2 delta = float2((uv.x - origin.x) * aspect * 0.28, uv.y - origin.y);
    float dist = length(delta);

    float isUpload = step(0.5, uReverse);
    float flow = mix(uProgress, 1.0 - uProgress, isUpload);

    // Wide, already-formed soft wave crest gliding across the top-third canvas
    float waveR = mix(0.48, 1.65, flow);
    float crestDelta = (dist - waveR) / 0.26;
    float crest = exp(-crestDelta * crestDelta);

    // Gentle ambient top-edge atmospheric wash (no harsh white core)
    float topWash = exp(-uv.y * 3.4) * mix(
        smoothstep(0.0, 0.20, uProgress) * (1.0 - smoothstep(0.45, 0.95, uProgress)),
        smoothstep(0.15, 0.72, uProgress) * (1.0 - smoothstep(0.80, 1.0, uProgress)),
        isUpload
    ) * 0.42;

    // Smooth spatial fade reaching exact 0 well before the bottom of the top-third canvas
    float bottomFade = pow(1.0 - smoothstep(0.25, 0.90, uv.y), 1.5);
    float env = smoothstep(0.0, 0.14, uProgress) * (1.0 - smoothstep(0.70, 1.0, uProgress));

    half3 primaryHue = uColor.rgb;
    half3 iceHue = half3(0.50, 0.84, 0.98);
    half3 softGlow = mix(primaryHue, iceHue, half(0.35 + crest * 0.25));

    float alpha = clamp((crest * 0.30 + topWash * 0.45) * bottomFade * env, 0.0, 0.30);

    // Valid premultiplied alpha + 8-bit dither only where visible (prevents light-mode edge seams)
    float dither = ((hash12(fragCoord) - 0.5) / 255.0) * step(0.004, alpha);
    half3 finalRgb = clamp(softGlow * half(alpha) + half3(dither), half3(0.0), half3(alpha));
    return half4(finalRgb, half(alpha));
}
"""

private val CalmAirDropEasing = CubicBezierEasing(0.22f, 0.0f, 0.18f, 1.0f)

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun createComposeAgslRenderEffect(
    shader: Any,
    inputName: String
): RenderEffect = agslRenderEffect(shader, inputName).asComposeRenderEffect()

/**
 * Applies the calm top-third AGSL refractive shockwave RenderEffect to the root UI container.
 * Updates uniforms strictly inside graphicsLayer so Compose skips recomposition and keeps
 * page geometry completely steady (no squeeze or jump).
 */
fun Modifier.sourceSyncAirDropEffect(): Modifier = composed {
    if (!AndroidVersionCompat.supportsSourceSyncAnimation) return@composed this

    val primaryColor = MaterialTheme.colorScheme.primary
    val shockwaveShader = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && AndroidVersionCompat.supportsAgsl) {
            runCatching { createAgslShader(AirDropShockwaveRenderAgsl) }.getOrNull()
        } else {
            null
        }
    }

    // Only attach the RenderEffect graphicsLayer while a Source Sync wave is actually active
    if (!SourceSyncBeacon.liveActive || shockwaveShader == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
        return@composed this
    }

    this.graphicsLayer {
        val progress = SourceSyncBeacon.liveProgress.coerceIn(0f, 1f)
        val isUpload = SourceSyncBeacon.liveIsUpload

        if (
            size.width > 1f &&
            size.height > 1f &&
            progress > 0.001f &&
            progress < 0.999f
        ) {
            shockwaveShader.setAgslUniform("iResolution", size.width, size.height)
            shockwaveShader.setAgslUniform("iTime", progress)
            shockwaveShader.setAgslUniform("iReverse", if (isUpload) 1f else 0f)
            shockwaveShader.setAgslColorUniform("iTint", primaryColor.toArgb())
            renderEffect = createComposeAgslRenderEffect(shockwaveShader, "composable")
        } else {
            renderEffect = null
        }
    }
}

@Composable
fun SourceSyncBeaconHost(
    modifier: Modifier = Modifier,
    usePopup: Boolean = false
) {
    if (!AndroidVersionCompat.supportsSourceSyncAnimation) return

    val hostId = remember { SourceSyncBeacon.allocateHostId() }
    DisposableEffect(hostId) {
        SourceSyncBeacon.registerHost(hostId)
        onDispose {
            SourceSyncBeacon.unregisterHost(hostId)
        }
    }

    val isTopmostHost = SourceSyncBeacon.activeHostIds.lastOrNull() == hostId
    val activeEvent by SourceSyncBeacon.currentEvent.collectAsState()

    if (!isTopmostHost) return

    if (usePopup) {
        val current = activeEvent ?: return
        val positionProvider = remember {
            object : PopupPositionProvider {
                override fun calculatePosition(
                    anchorBounds: IntRect,
                    windowSize: IntSize,
                    layoutDirection: LayoutDirection,
                    popupContentSize: IntSize
                ): IntOffset = IntOffset(0, 0)
            }
        }
        Popup(
            popupPositionProvider = positionProvider,
            properties = PopupProperties(
                focusable = false,
                dismissOnBackPress = false,
                dismissOnClickOutside = false,
                clippingEnabled = false
            )
        ) {
            Box(
                modifier = modifier
                    .fillMaxWidth()
                    .zIndex(Float.MAX_VALUE - 1f),
                contentAlignment = Alignment.TopCenter
            ) {
                key(current.id) {
                    SourceSyncBeaconOverlay(
                        event = current,
                        onFinished = { SourceSyncBeacon.dismissIfMatches(current.id) }
                    )
                }
            }
        }
    } else {
        Box(
            modifier = modifier
                .fillMaxSize()
                .zIndex(Float.MAX_VALUE - 1f),
            contentAlignment = Alignment.TopCenter
        ) {
            val current = activeEvent
            if (current != null) {
                key(current.id) {
                    SourceSyncBeaconOverlay(
                        event = current,
                        onFinished = { SourceSyncBeacon.dismissIfMatches(current.id) }
                    )
                }
            }
        }
    }
}

@Composable
private fun SourceSyncBeaconOverlay(
    event: SourceSyncEvent,
    onFinished: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val primaryColor = MaterialTheme.colorScheme.primary
    val progress = remember { Animatable(0f) }

    val auroraShader = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && AndroidVersionCompat.supportsAgsl) {
            runCatching { createAgslShader(AirDropTopAuroraAgsl) }.getOrNull()
        } else {
            null
        }
    }
    val nativePaint = remember { Paint().apply { isAntiAlias = true } }

    DisposableEffect(event.id) {
        onDispose {
            SourceSyncBeacon.resetLiveStateIfMatches(event.id)
        }
    }

    LaunchedEffect(event.id) {
        SourceSyncBeacon.beginLiveState(event)
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        progress.animateTo(
            targetValue = 1f,
            animationSpec = tween(
                durationMillis = 1850,
                easing = CalmAirDropEasing
            )
        ) {
            SourceSyncBeacon.liveProgress = value
        }
        onFinished()
    }

    if (auroraShader != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.36f)
        ) {
            auroraShader.setAgslUniform("uResolution", size.width, size.height)
            auroraShader.setAgslUniform("uProgress", progress.value)
            auroraShader.setAgslUniform("uReverse", if (event.isUpload) 1f else 0f)
            auroraShader.setAgslColorUniform("uColor", primaryColor.toArgb())
            nativePaint.shader = auroraShader.asAgslPaintShader()
            drawIntoCanvas { canvas ->
                canvas.nativeCanvas.drawRect(0f, 0f, size.width, size.height, nativePaint)
            }
        }
    } else {
        // Soft top-third radial gradient fallback for devices without AGSL RuntimeShader support
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.36f)
        ) {
            val t = progress.value
            val flow = if (event.isUpload) 1f - t else t
            val alpha = ((1f - t) * (t * 4f).coerceAtMost(1f) * 0.28f).coerceIn(0f, 0.28f)
            val center = Offset(size.width * 0.5f, -size.height * 0.68f)
            val radius = (size.height * (0.65f + flow * 1.15f)).coerceAtLeast(1f)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        primaryColor.copy(alpha = alpha),
                        Color(0xFF7FD6FA).copy(alpha = alpha * 0.55f),
                        Color.Transparent
                    ),
                    center = center,
                    radius = radius
                ),
                radius = radius,
                center = center
            )
        }
    }
}
