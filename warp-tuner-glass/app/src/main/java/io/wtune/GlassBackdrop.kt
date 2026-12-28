package io.wtune

import android.graphics.RenderEffect as AndroidRenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.GlobalPositionAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

@Stable
class BackdropCapture internal constructor(
    internal val captureLayer: GraphicsLayer?
) {
    internal var activeSource: Modifier.Node? = null
    internal var sourceOrigin: Offset? by mutableStateOf(null)
    internal var isCapturing: Boolean = false

    // Consumers observe this value to redraw when the captured display list changes.
    internal var sourceRevision by mutableIntStateOf(0)
}

@Composable
fun rememberBackdropCapture(): BackdropCapture {
    val layer = if (Build.VERSION.SDK_INT >= 31) {
        rememberGraphicsLayer()
    } else {
        null
    }

    return remember(layer) {
        BackdropCapture(layer)
    }
}

fun Modifier.backdropSource(
    capture: BackdropCapture
): Modifier {
    return if (capture.captureLayer == null) {
        this
    } else {
        then(BackdropSourceElement(capture))
    }
}

private data class BackdropSourceElement(
    val capture: BackdropCapture
) : ModifierNodeElement<BackdropSourceNode>() {

    override fun create() = BackdropSourceNode(capture)

    override fun update(node: BackdropSourceNode) {
        node.updateCapture(capture)
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "backdropSource"
        properties["capture"] = capture
    }
}

private class BackdropSourceNode(
    private var capture: BackdropCapture
) : Modifier.Node(),
    DrawModifierNode,
    GlobalPositionAwareModifierNode {

    private var position: Offset? = null
    private var recorded = false

    fun updateCapture(next: BackdropCapture) {
        if (capture === next) return

        release()
        capture = next
        invalidateDraw()
    }

    private fun release() {
        if (capture.activeSource === this) {
            capture.activeSource = null
            capture.sourceOrigin = null
            capture.sourceRevision++
        }

        recorded = false
    }

    private fun reset() {
        release()
        position = null
    }

    override fun onReset() {
        reset()
    }

    override fun onDetach() {
        reset()
    }

    override fun onGloballyPositioned(
        coordinates: LayoutCoordinates
    ) {
        val nextPosition = coordinates.positionInWindow()

        if (position != nextPosition) {
            position = nextPosition

            if (recorded && capture.activeSource === this) {
                capture.sourceOrigin = nextPosition
            }
        }
    }

    override fun ContentDrawScope.draw() {
        // A re-entrant draw must not change the outer capture's ownership.
        if (capture.isCapturing) {
            drawContent()
            return
        }

        val destination = capture.captureLayer

        val hardwareAvailable =
            Build.VERSION.SDK_INT >= 31 &&
                destination != null &&
                !size.isEmpty() &&
                drawContext.canvas.nativeCanvas.isHardwareAccelerated

        if (!hardwareAvailable || destination == null) {
            release()
            drawContent()
            return
        }

        val owner = capture.activeSource

        // A capture has one source owner.
        if (owner != null && owner !== this) {
            drawContent()
            return
        }

        capture.activeSource = this

        capture.isCapturing = true

        var contentWasDrawn = false

        try {
            try {
                destination.record {
                    contentWasDrawn = true
                    this@draw.drawContent()
                }
            } catch (failure: RuntimeException) {
                release()

                // Never invoke drawContent twice after a partial recording attempt.
                if (!contentWasDrawn) {
                    drawContent()
                    return
                }

                throw failure
            }
        } finally {
            capture.isCapturing = false
        }

        // Recording succeeded. Replay the recorded source to the visible canvas.
        drawLayer(destination)

        recorded = true
        capture.sourceOrigin = position

        // GraphicsLayer has no public dirty flag. The read is unobserved, otherwise
        // this write would invalidate the source that is currently drawing.
        Snapshot.withoutReadObservation { capture.sourceRevision++ }
    }
}

/**
 * Reduced-resolution sampling geometry with extra room around the visible panel.
 *
 * The padding prevents the blur from being clipped at the panel boundary.
 */
private class SamplingGeometry(
    width: Float,
    height: Float,
    requestedBlurRadius: Float
) {
    val reduction: Float = when {
        requestedBlurRadius >= 36f -> 4f
        requestedBlurRadius >= 18f -> 2.5f
        requestedBlurRadius >= 7f -> 1.5f
        else -> 1f
    }

    val baseSize = IntSize(
        width = max(1, ceil(width / reduction).toInt()),
        height = max(1, ceil(height / reduction).toInt())
    )

    val blurRadius = requestedBlurRadius / reduction

    // Approximately three standard deviations plus a small safety margin.
    val padding = ceil(blurRadius * 3f + 2f).toInt()

    val sampleSize = IntSize(
        width = baseSize.width + padding * 2,
        height = baseSize.height + padding * 2
    )

    fun mapPosition(position: Offset): Offset {
        return Offset(
            x = position.x / reduction + padding,
            y = position.y / reduction + padding
        )
    }
}

/**
 * Cached API 33+ optical effect.
 *
 * The RuntimeShader is compiled once per GlassOptics instance.
 * RenderEffects are rebuilt only when their geometry or blur parameters change.
 */
@RequiresApi(33)
private class GlassOptics {

    private data class OpticsKey(
        val width: Float,
        val height: Float,
        val panelX: Float,
        val panelY: Float,
        val panelWidth: Float,
        val panelHeight: Float,
        val cornerRadius: Float,
        val blurRadius: Float
    )

    private val shader: RuntimeShader? = try {
        RuntimeShader(OPTICAL_SHADER)
    } catch (_: Exception) {
        null
    }

    // Access-ordered, so the least recently used effect is dropped first.
    private val cache =
        object : LinkedHashMap<OpticsKey, androidx.compose.ui.graphics.RenderEffect?>(8, 0.75f, true) {
            override fun removeEldestEntry(
                eldest: MutableMap.MutableEntry<OpticsKey, androidx.compose.ui.graphics.RenderEffect?>
            ): Boolean = size > 8
        }

    fun effectFor(
        width: Float,
        height: Float,
        panelX: Float,
        panelY: Float,
        panelWidth: Float,
        panelHeight: Float,
        cornerRadius: Float,
        blurRadius: Float
    ): androidx.compose.ui.graphics.RenderEffect? {

        val key = OpticsKey(
            width, height, panelX, panelY,
            panelWidth, panelHeight, cornerRadius, blurRadius
        )

        // A failed build is cached too, so it is not retried on every rebuild.
        if (!cache.containsKey(key)) cache[key] = buildEffect(key)
        return cache[key]
    }

    private fun buildEffect(
        key: OpticsKey
    ): androidx.compose.ui.graphics.RenderEffect? {

        val blurEffect = if (key.blurRadius > 0f) {
            try {
                AndroidRenderEffect.createBlurEffect(
                    key.blurRadius,
                    key.blurRadius,
                    Shader.TileMode.CLAMP
                )
            } catch (_: Exception) {
                null
            }
        } else {
            null
        }

        val opticalEffect = shader?.let { runtimeShader ->
            try {
                runtimeShader.setFloatUniform(
                    "dimensions",
                    key.width,
                    key.height
                )
                runtimeShader.setFloatUniform(
                    "panelOrigin",
                    key.panelX,
                    key.panelY
                )
                runtimeShader.setFloatUniform(
                    "panelSize",
                    key.panelWidth,
                    key.panelHeight
                )
                runtimeShader.setFloatUniform(
                    "cornerRadius",
                    key.cornerRadius
                )
                runtimeShader.setFloatUniform(
                    "displacement",
                    max(1f, key.cornerRadius * 0.16f)
                )

                AndroidRenderEffect.createRuntimeShaderEffect(
                    runtimeShader,
                    "backdrop"
                )
            } catch (_: Exception) {
                null
            }
        }

        // createChainEffect(outer, inner) evaluates inner first:
        // blur first, then optical refraction.
        val combined = when {
            opticalEffect != null && blurEffect != null -> {
                try {
                    AndroidRenderEffect.createChainEffect(
                        opticalEffect,
                        blurEffect
                    )
                } catch (_: Exception) {
                    blurEffect
                }
            }

            opticalEffect != null -> opticalEffect
            else -> blurEffect
        }

        return try {
            combined?.asComposeRenderEffect()
        } catch (_: Exception) {
            null
        }
    }
}

@Composable
fun Modifier.frostedGlass(
    capture: BackdropCapture?,
    shape: Shape,
    tint: Color,
    fallback: Color,
    blur: Dp = 18.dp
): Modifier {

    val source = capture?.captureLayer

    val currentTint = rememberUpdatedState(tint)
    val currentFallback = rememberUpdatedState(fallback)

    val panelPosition = if (source != null) {
        remember {
            mutableStateOf<Offset?>(null)
        }
    } else {
        null
    }

    val optics = if (
        source != null &&
        Build.VERSION.SDK_INT >= 33
    ) {
        remember {
            GlassOptics()
        }
    } else {
        null
    }

    val positioned = if (panelPosition != null) {
        onGloballyPositioned { coordinates ->
            val next = coordinates.positionInWindow()

            if (panelPosition.value != next) {
                panelPosition.value = next
            }
        }
    } else {
        this
    }

    return positioned
        .graphicsLayer()
        .clip(shape)
        .drawWithCache {

            val outline = shape.createOutline(
                size = size,
                layoutDirection = layoutDirection,
                density = this
            )

            val edgeStroke = Stroke(
                width = 0.85.dp.toPx()
            )

            val edgeHighlight = Brush.linearGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.22f),
                    Color.White.copy(alpha = 0.045f),
                    Color.Black.copy(alpha = 0.035f),
                    Color.White.copy(alpha = 0.14f)
                ),
                start = Offset.Zero,
                end = Offset(size.width, size.height)
            )

            val radiusPx = blur.toPx().coerceIn(
                0f,
                72.dp.toPx()
            )

            val geometry = SamplingGeometry(
                width = size.width,
                height = size.height,
                requestedBlurRadius = radiusPx
            )

            val intermediate = if (
                source != null &&
                panelPosition != null &&
                !size.isEmpty()
            ) {
                obtainGraphicsLayer()
            } else {
                null
            }

            // Only these outlines match the shader's geometric model.
            val supportsOpticalShape = when (outline) {
                is Outline.Rectangle -> true
                is Outline.Rounded -> outline.roundRect.let { r ->
                    val x = r.topLeftCornerRadius.x
                    listOf(
                        r.topLeftCornerRadius, r.topRightCornerRadius,
                        r.bottomRightCornerRadius, r.bottomLeftCornerRadius
                    ).all { it.x == x && it.y == x }
                }
                else -> false
            }

            val rawCornerRadius = when (outline) {
                is Outline.Rounded ->
                    outline.roundRect.topLeftCornerRadius.x

                else -> 0f
            }

            val maxCorner = min(
                geometry.baseSize.width,
                geometry.baseSize.height
            ) * 0.5f

            val cornerRadius = (
                rawCornerRadius / geometry.reduction
                ).coerceIn(0f, maxCorner)

            val renderEffect = when {
                optics != null &&
                    supportsOpticalShape &&
                    Build.VERSION.SDK_INT >= 33 -> {

                    optics.effectFor(
                        width = geometry.sampleSize.width.toFloat(),
                        height = geometry.sampleSize.height.toFloat(),
                        panelX = geometry.padding.toFloat(),
                        panelY = geometry.padding.toFloat(),
                        panelWidth = geometry.baseSize.width.toFloat(),
                        panelHeight = geometry.baseSize.height.toFloat(),
                        cornerRadius = cornerRadius,
                        blurRadius = geometry.blurRadius
                    )
                }

                Build.VERSION.SDK_INT >= 31 &&
                    geometry.blurRadius > 0f -> {

                    try {
                        AndroidRenderEffect.createBlurEffect(
                            geometry.blurRadius,
                            geometry.blurRadius,
                            Shader.TileMode.CLAMP
                        ).asComposeRenderEffect()
                    } catch (_: Exception) {
                        null
                    }
                }

                else -> null
            }

            intermediate?.apply {
                clip = false
                this.renderEffect = renderEffect
            }

            var sampledRevision = -1
            var sampledOffset = Offset.Unspecified
            var sampledSize = IntSize.Zero
            var sampledBackground = Color.Unspecified

            onDrawWithContent {

                // Reading this state makes this draw node observe capture updates.
                val revision = capture?.sourceRevision

                val opaqueFallback = currentFallback.value.copy(alpha = 1f)

                val origin = capture?.sourceOrigin
                val destination = panelPosition?.value
                val sampled = intermediate

                val hardwareAvailable =
                    drawContext.canvas.nativeCanvas.isHardwareAccelerated

                // Null checks stay in the condition so Kotlin can smart-cast below.
                if (
                    capture != null &&
                    source != null &&
                    sampled != null &&
                    revision != null &&
                    origin != null &&
                    destination != null &&
                    !capture.isCapturing &&
                    hardwareAvailable &&
                    Build.VERSION.SDK_INT >= 31
                ) {

                    val sourceOffset = geometry.mapPosition(
                        origin - destination
                    )

                    try {
                        if (
                            revision != sampledRevision ||
                            sourceOffset != sampledOffset ||
                            geometry.sampleSize != sampledSize ||
                            opaqueFallback != sampledBackground
                        ) {
                            sampled.record(
                                this,
                                layoutDirection,
                                geometry.sampleSize
                            ) {
                                drawRect(opaqueFallback)

                                translate(
                                    left = sourceOffset.x,
                                    top = sourceOffset.y
                                ) {
                                    scale(
                                        scale = 1f / geometry.reduction,
                                        pivot = Offset.Zero
                                    ) {
                                        drawLayer(source)
                                    }
                                }
                            }

                            // Only remembered once recording has succeeded.
                            sampledRevision = revision
                            sampledOffset = sourceOffset
                            sampledSize = geometry.sampleSize
                            sampledBackground = opaqueFallback
                        }

                        // Remove the sampling padding when drawing the panel-sized result.
                        scale(
                            scale = geometry.reduction,
                            pivot = Offset.Zero
                        ) {
                            translate(
                                left = -geometry.padding.toFloat(),
                                top = -geometry.padding.toFloat()
                            ) {
                                drawLayer(sampled)
                            }
                        }

                        drawRect(
                            color = currentTint.value
                        )

                    } catch (_: RuntimeException) {
                        // This is a sampling failure, not a source draw.
                        sampledRevision = -1
                        drawRect(opaqueFallback)
                    }

                } else {
                    drawRect(opaqueFallback)
                }

                drawOutline(
                    outline = outline,
                    brush = edgeHighlight,
                    style = edgeStroke
                )

                drawContent()
            }
        }
}

/**
 * Edge refraction for rectangular and rounded-rectangle panels.
 *
 * The shader uses a signed-distance approximation to keep displacement
 * concentrated around the panel perimeter.
 */
private const val OPTICAL_SHADER = """
    uniform shader backdrop;

    uniform float2 dimensions;
    uniform float2 panelOrigin;
    uniform float2 panelSize;
    uniform float cornerRadius;
    uniform float displacement;

    half4 main(float2 position) {

        float2 localPosition = position - panelOrigin;
        float2 halfSize = panelSize * 0.5;

        float2 q = abs(localPosition - halfSize) -
            (halfSize - float2(cornerRadius));

        float signedDistance =
            length(max(q, float2(0.0))) +
            min(max(q.x, q.y), 0.0) -
            cornerRadius;

        float edgeWidth = max(
            cornerRadius * 0.35,
            2.0
        );

        float edgeInfluence = 1.0 - smoothstep(
            0.0,
            edgeWidth,
            abs(signedDistance)
        );

        float2 radialDirection =
            localPosition - halfSize;

        radialDirection /= max(
            length(radialDirection),
            0.001
        );

        float2 offset =
            radialDirection *
            displacement *
            edgeInfluence;

        float2 samplePosition = clamp(
            position - offset,
            float2(0.0),
            dimensions
        );

        return backdrop.eval(samplePosition);
    }
"""
