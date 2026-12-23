package io.github.audiz.ui

import android.graphics.BlurMaskFilter
import android.graphics.Paint as AndroidPaint
import android.graphics.RenderEffect as AndroidRenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.GlobalPositionAwareModifierNode
import androidx.compose.ui.node.LayoutAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalGraphicsContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import kotlin.math.ceil
import kotlin.math.min

private const val LIQUID_GLASS_AGSL = """
uniform shader content;
uniform float2 uOrigin;
uniform float2 uSize;
uniform float uCornerRadius;
uniform float uBevelWidth;
uniform float uRefraction;
uniform float uInnerRefraction;
uniform float uAberration;
uniform float4 uTintColor;
uniform float3 uAbsorption;
uniform float uSpecularStrength;
uniform float uLightLift;
uniform float uLayerScale;

float sdRoundedBox(float2 p, float2 b, float r) {
    float2 q = abs(p) - b + r;
    return min(max(q.x, q.y), 0.0) + length(max(q, 0.0)) - r;
}

// Плавная нормаль скруглённого прямоугольника: устраняет скачок 90° на диагоналях углов (45°)
// и резкий переворот знака на центральных осях при вытягивании стеклянного острова
float2 smoothRoundedBoxNormal(float2 p, float2 b, float r, float scale) {
    float2 q = abs(p) - b + r;
    float2 rawDir;
    if (q.x >= 0.0 && q.y >= 0.0) {
        float qLen = length(q);
        rawDir = qLen > 0.0001 ? q / qLen : float2(0.7071, 0.7071);
    } else if (q.x >= 0.0) {
        rawDir = float2(1.0, 0.0);
    } else if (q.y >= 0.0) {
        rawDir = float2(0.0, 1.0);
    } else {
        float k = max(min(-q.x, -q.y), 0.0) * 1.85 + 2.0 * scale;
        float u = clamp(0.5 + 0.5 * (q.x - q.y) / k, 0.0, 1.0);
        float s = u * u * (3.0 - 2.0 * u);
        rawDir = normalize(float2(s, 1.0 - s));
    }
    float2 smoothSign = p / sqrt(p * p + float2(36.0 * scale * scale));
    float2 n = rawDir * smoothSign;
    float nLen = length(n);
    return nLen > 0.0001 ? n / nLen : float2(0.0, 0.0);
}

half4 main(float2 fragCoord) {
    float layerScale = max(uLayerScale, 0.25);
    float2 halfSize = uSize * 0.5;
    float2 center = uOrigin + halfSize;
    float2 p = fragCoord - center;

    float dist = sdRoundedBox(p, halfSize, uCornerRadius);
    if (dist > 1.0 * layerScale) {
        return content.eval(fragCoord);
    }

    float2 normal = smoothRoundedBoxNormal(p, halfSize, uCornerRadius, layerScale);

    float bevel = max(uBevelWidth, 1.0);
    float t = clamp((dist + bevel) / bevel, 0.0, 1.0);

    float minHalf = max(min(halfSize.x, halfSize.y), 1.0);
    float globalT = clamp((dist + minHalf) / minHalf, 0.0, 1.0);

    // Кривизна мениска стеклянной линзы: резкое сгущение преломления к фаске и скруглениям
    float rimCurve = t * t * (0.35 + 0.65 * t);

    // Внутри линзы используется гладкий радиальный вектор от центра, чтобы полностью исключить диагональные швы
    float2 normP = p / max(halfSize, float2(1.0));
    float radialDist = length(normP);
    float2 radialDir = radialDist > 0.0001 ? normP / radialDist : float2(0.0, 0.0);
    float radialCurve = smoothstep(0.0, 0.45, radialDist) * globalT;

    float2 baseRefr = -normal * (rimCurve * uRefraction) - radialDir * (radialCurve * uInnerRefraction);

    // Хроматическая дисперсия (RGB split на гранях преломления)
    float disp = uAberration * rimCurve;
    half4 colR = content.eval(fragCoord + baseRefr * (1.0 + disp));
    half4 colG = content.eval(fragCoord + baseRefr);
    half4 colB = content.eval(fragCoord + baseRefr * (1.0 - disp));

    half3 rgb = half3(colR.r, colG.g, colB.b);

    // Оптическое поглощение стекла (сохраняет насыщенность подложки, углубляя тон в Dark Liquid Glass)
    rgb *= half3(uAbsorption);

    // В светлой теме адаптивно осветляем только тёмные участки подложки (без лишних выборок текстуры),
    // чтобы тёмный текст оставался контрастным на чёрных обложках, а светлый фон не мутнел
    if (uLightLift > 0.001) {
        half luma = dot(rgb, half3(0.299, 0.587, 0.114));
        half invT = clamp(luma * half(1.111), half(0.0), half(1.0));
        half darkFactor = half(1.0) - invT * invT;
        half adaptiveTint = mix(half(uTintColor.a), half(uLightLift), darkFactor);
        rgb = mix(rgb, half3(uTintColor.rgb), adaptiveTint);
    } else {
        rgb = mix(rgb, half3(uTintColor.rgb), half(uTintColor.a));
    }

    // Каустическая концентрация света вдоль изогнутого края
    float caustic = (t * t * t) * 0.11 * uSpecularStrength;
    rgb += half3(caustic);

    // Тонкий направленный Fresnel-блик (основной сверху-слева + отражённый снизу-справа)
    float rimMask = smoothstep(-3.4 * layerScale, 0.0, dist);
    float2 lightDir = float2(-0.34, -0.94);
    float topSpec = clamp(dot(normal, lightDir), 0.0, 1.0);
    float botSpec = clamp(dot(normal, -lightDir), 0.0, 1.0);

    float topCurve = topSpec * sqrt(max(topSpec, 0.0001));
    float botCurve = botSpec * botSpec;

    float specFactor = rimMask * (0.72 * topCurve + 0.26 * botCurve + 0.06) * uSpecularStrength;
    float microRim = smoothstep(-1.6 * layerScale, -0.1 * layerScale, dist) * (0.32 * topSpec + 0.12 * botSpec + 0.04) * uSpecularStrength;

    rgb += half3(specFactor * 0.56 + microRim * 0.36);

    return half4(clamp(rgb, 0.0, 1.0), 1.0);
}
"""

actual fun Modifier.liquidGlassOpticalSurface(
    cornerRadius: Dp,
    variant: LiquidGlassVariant,
    isDarkTheme: Boolean,
    hazeState: HazeState?,
    refractionScale: Float,
    cornerRadiusProvider: (() -> Dp)?,
    refractionScaleProvider: (() -> Float)?,
    captureScale: Float
): Modifier = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
    this then AndroidLiquidGlassElement(
        cornerRadius = cornerRadius,
        variant = variant,
        isDarkTheme = isDarkTheme,
        explicitHazeState = hazeState,
        refractionScale = refractionScale.coerceIn(0.5f, 2.5f),
        cornerRadiusProvider = cornerRadiusProvider,
        refractionScaleProvider = refractionScaleProvider,
        captureScale = captureScale.coerceIn(0.3f, 1f)
    )
} else {
    composed {
        val config = resolveLiquidGlassConfig(variant, isDarkTheme)
        val shape = RoundedCornerShape(cornerRadiusProvider?.invoke() ?: cornerRadius)
        val activeHaze = hazeState ?: LocalHazeState.current
        val baseModifier = this.clip(shape)
        val fallbackTintAlpha = if (config.lightAdaptiveTintMax > 0f) {
            maxOf(config.tintAlpha, config.lightAdaptiveTintMax * 0.64f)
        } else {
            config.tintAlpha
        }
        if (activeHaze != null) {
            baseModifier
                .hazeEffect(
                    state = activeHaze,
                    style = HazeStyle(
                        tint = HazeTint(config.tintColor.copy(alpha = fallbackTintAlpha)),
                        blurRadius = config.blurRadius,
                        noiseFactor = 0.01f
                    )
                )
                .border(
                    width = 1.dp,
                    brush = Brush.verticalGradient(
                        listOf(
                            Color.White.copy(alpha = 0.65f * config.specularStrength),
                            Color.White.copy(alpha = 0.12f)
                        )
                    ),
                    shape = shape
                )
        } else {
            baseModifier
                .background(config.tintColor.copy(alpha = (config.tintAlpha + 0.45f).coerceIn(0f, 0.85f)))
                .border(1.dp, Color.White.copy(alpha = 0.35f), shape)
        }
    }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private data class AndroidLiquidGlassElement(
    val cornerRadius: Dp,
    val variant: LiquidGlassVariant,
    val isDarkTheme: Boolean,
    val explicitHazeState: HazeState?,
    val refractionScale: Float,
    val cornerRadiusProvider: (() -> Dp)?,
    val refractionScaleProvider: (() -> Float)?,
    val captureScale: Float
) : ModifierNodeElement<AndroidLiquidGlassNode>() {

    override fun create(): AndroidLiquidGlassNode = AndroidLiquidGlassNode(
        cornerRadius = cornerRadius,
        variant = variant,
        isDarkTheme = isDarkTheme,
        explicitHazeState = explicitHazeState,
        refractionScale = refractionScale,
        cornerRadiusProvider = cornerRadiusProvider,
        refractionScaleProvider = refractionScaleProvider,
        captureScale = captureScale
    )

    override fun update(node: AndroidLiquidGlassNode) {
        node.updateParams(
            cornerRadius,
            variant,
            isDarkTheme,
            explicitHazeState,
            refractionScale,
            cornerRadiusProvider,
            refractionScaleProvider,
            captureScale
        )
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "liquidGlassOpticalSurface"
        properties["cornerRadius"] = cornerRadius
        properties["variant"] = variant
        properties["isDarkTheme"] = isDarkTheme
        properties["refractionScale"] = refractionScale
        properties["captureScale"] = captureScale
    }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private class AndroidLiquidGlassNode(
    private var cornerRadius: Dp,
    private var variant: LiquidGlassVariant,
    private var isDarkTheme: Boolean,
    private var explicitHazeState: HazeState?,
    private var refractionScale: Float,
    private var cornerRadiusProvider: (() -> Dp)?,
    private var refractionScaleProvider: (() -> Float)?,
    private var captureScale: Float
) : Modifier.Node(),
    DrawModifierNode,
    GlobalPositionAwareModifierNode,
    LayoutAwareModifierNode,
    CompositionLocalConsumerModifierNode {

    private var positionOnScreen: Offset = Offset.Unspecified
    private var size: Size = Size.Unspecified
    private var effectLayer: GraphicsLayer? = null
    private var backdropRecording: BackdropRecording? = null

    private data class BackdropRecording(
        val source: GraphicsLayer,
        val size: IntSize,
        val translation: Offset,
        val scale: Float,
        val fallback: Color
    )

    private val clipPath = Path()
    private val shadowPaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG)
    private var cachedShadowBlurPx: Float = -1f
    private var runtimeShader: RuntimeShader? = null
    private var cachedBlurEffect: AndroidRenderEffect? = null
    private var cachedBlurRadiusPx: Float = -1f
    private var cachedEffect: androidx.compose.ui.graphics.RenderEffect? = null
    private var cachedKey: RenderCacheKey? = null

    private data class RenderCacheKey(
        val width: Float,
        val height: Float,
        val cornerRadiusPx: Float,
        val marginPx: Float,
        val variant: LiquidGlassVariant,
        val isDarkTheme: Boolean,
        val refractionScale: Float,
        val captureScale: Float,
        val density: Float
    )

    fun updateParams(
        cornerRadius: Dp,
        variant: LiquidGlassVariant,
        isDarkTheme: Boolean,
        explicitHazeState: HazeState?,
        refractionScale: Float,
        cornerRadiusProvider: (() -> Dp)?,
        refractionScaleProvider: (() -> Float)?,
        captureScale: Float
    ) {
        if (this.cornerRadius != cornerRadius ||
            this.variant != variant ||
            this.isDarkTheme != isDarkTheme ||
            this.explicitHazeState != explicitHazeState ||
            this.refractionScale != refractionScale ||
            this.cornerRadiusProvider != cornerRadiusProvider ||
            this.refractionScaleProvider != refractionScaleProvider ||
            this.captureScale != captureScale
        ) {
            this.cornerRadius = cornerRadius
            this.variant = variant
            this.isDarkTheme = isDarkTheme
            this.explicitHazeState = explicitHazeState
            this.refractionScale = refractionScale
            this.cornerRadiusProvider = cornerRadiusProvider
            this.refractionScaleProvider = refractionScaleProvider
            this.captureScale = captureScale
            invalidateDraw()
        }
    }

    override fun onPlaced(coordinates: LayoutCoordinates) {
        if (positionOnScreen == Offset.Unspecified) {
            updateCoordinates(coordinates)
        }
    }

    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
        updateCoordinates(coordinates)
    }

    private fun updateCoordinates(coordinates: LayoutCoordinates) {
        if (!isAttached || !coordinates.isAttached) return
        val newPos = coordinates.positionOnScreen()
        val newSize = coordinates.size.toSize()
        if (newPos != positionOnScreen || newSize != size) {
            positionOnScreen = newPos
            size = newSize
            invalidateDraw()
        }
    }

    override fun onDetach() {
        effectLayer?.let { layer ->
            if (!layer.isReleased) {
                currentValueOf(LocalGraphicsContext).releaseGraphicsLayer(layer)
            }
        }
        effectLayer = null
        backdropRecording = null
        runtimeShader = null
        cachedBlurEffect = null
        cachedBlurRadiusPx = -1f
        cachedEffect = null
        cachedKey = null
    }

    override fun ContentDrawScope.draw() {
        if (!isAttached || size == Size.Unspecified || size.minDimension <= 0f) {
            drawContent()
            return
        }

        val density = currentValueOf(LocalDensity)
        val config = resolveLiquidGlassConfig(variant, isDarkTheme)
        val maxRadius = min(size.width, size.height) * 0.5f
        val effectiveCornerRadius = cornerRadiusProvider?.invoke() ?: cornerRadius
        val activeRefractionScale = (refractionScaleProvider?.invoke() ?: refractionScale).coerceIn(0.5f, 2.5f)
        val cornerRadiusPx = with(density) { effectiveCornerRadius.toPx() }.coerceIn(0f, maxRadius)

        clipPath.reset()
        clipPath.addRoundRect(
            RoundRect(
                left = 0f,
                top = 0f,
                right = size.width,
                bottom = size.height,
                cornerRadius = CornerRadius(cornerRadiusPx, cornerRadiusPx)
            )
        )

        // Внешняя тень рисуется строго СНАРУЖИ карточки (ClipOp.Difference), чтобы не затемнять прозрачное стекло изнутри
        if (config.outerShadowAlpha > 0f && config.outerShadowBlur > 0.dp) {
            val shadowBlurPx = with(density) { config.outerShadowBlur.toPx() }
            val shadowOffsetYPx = with(density) { 4.dp.toPx() }
            clipPath(clipPath, clipOp = ClipOp.Difference) {
                drawIntoCanvas { canvas ->
                    shadowPaint.color = Color.Black.copy(alpha = config.outerShadowAlpha).toArgb()
                    if (cachedShadowBlurPx != shadowBlurPx) {
                        shadowPaint.maskFilter = BlurMaskFilter(shadowBlurPx, BlurMaskFilter.Blur.NORMAL)
                        cachedShadowBlurPx = shadowBlurPx
                    }
                    canvas.nativeCanvas.drawRoundRect(
                        0f,
                        shadowOffsetYPx,
                        size.width,
                        size.height + shadowOffsetYPx,
                        cornerRadiusPx,
                        cornerRadiusPx,
                        shadowPaint
                    )
                }
            }
        }

        val hazeState = explicitHazeState ?: currentValueOf(LocalHazeState)
        val area = hazeState?.areas?.firstOrNull { candidate ->
            candidate.contentLayer?.let { !it.isReleased } == true &&
                candidate.positionOnScreen.isSpecified &&
                candidate.size.isSpecified
        }
        val areaLayer = area?.contentLayer

        if (area == null ||
            areaLayer == null ||
            areaLayer.isReleased ||
            positionOnScreen == Offset.Unspecified ||
            !drawContext.canvas.nativeCanvas.isHardwareAccelerated
        ) {
            clipPath(clipPath) {
                drawRect(config.tintColor.copy(alpha = (config.tintAlpha + 0.35f).coerceIn(0f, 0.85f)))
                this@draw.drawContent()
            }
            return
        }

        val blurRadiusPx = with(density) { config.blurRadius.toPx() }
        val refractionPx = with(density) { config.refractionDepth.toPx() } * activeRefractionScale
        val bevelMultiplier = 1f + (activeRefractionScale - 1f) * 0.25f
        val bevelWidthPx = (with(density) { config.bevelWidth.toPx() } * bevelMultiplier).coerceIn(2f, maxRadius.coerceAtLeast(2f))
        val marginPx = ceil(blurRadiusPx + refractionPx + 14f)
        val s = captureScale.coerceIn(0.3f, 1f)

        val layerW = ceil((size.width + marginPx * 2f) * s).toInt().coerceAtLeast(1)
        val layerH = ceil((size.height + marginPx * 2f) * s).toInt().coerceAtLeast(1)

        val layer = effectLayer?.takeUnless { it.isReleased }
            ?: currentValueOf(LocalGraphicsContext).createGraphicsLayer().also {
                effectLayer = it
                backdropRecording = null
            }

        val fallbackBg = if (isDarkTheme) Color(0xFF101014) else Color(0xFFF7F7FA)

        val recording = BackdropRecording(
            source = areaLayer,
            size = IntSize(layerW, layerH),
            translation = Offset(marginPx, marginPx) + area.positionOnScreen - positionOnScreen,
            scale = s,
            fallback = fallbackBg
        )
        if (backdropRecording != recording) {
            layer.clip = false
            // The display list references the live source layer, so its content can update
            // independently while this capture stays at the same coordinates.
            layer.record(size = recording.size) {
                drawRect(recording.fallback)
                scale(scaleX = s, scaleY = s, pivot = Offset.Zero) {
                    translate(recording.translation.x, recording.translation.y) {
                        drawLayer(recording.source)
                    }
                }
            }
            backdropRecording = recording
        }

        val key = RenderCacheKey(
            width = size.width,
            height = size.height,
            cornerRadiusPx = cornerRadiusPx,
            marginPx = marginPx,
            variant = variant,
            isDarkTheme = isDarkTheme,
            refractionScale = activeRefractionScale,
            captureScale = s,
            density = density.density
        )

        if (cachedEffect == null || cachedKey != key) {
            val shader = runtimeShader ?: RuntimeShader(LIQUID_GLASS_AGSL).also { runtimeShader = it }
            shader.setFloatUniform("uOrigin", marginPx * s, marginPx * s)
            shader.setFloatUniform("uSize", size.width * s, size.height * s)
            shader.setFloatUniform("uCornerRadius", cornerRadiusPx * s)
            shader.setFloatUniform("uBevelWidth", bevelWidthPx * s)
            shader.setFloatUniform("uRefraction", refractionPx * s)
            shader.setFloatUniform("uInnerRefraction", refractionPx * config.innerMagnification * s)
            shader.setFloatUniform("uAberration", config.chromaticAberration * (1f + (activeRefractionScale - 1f) * 0.35f))
            shader.setFloatUniform(
                "uTintColor",
                config.tintColor.red,
                config.tintColor.green,
                config.tintColor.blue,
                config.tintAlpha
            )
            shader.setFloatUniform(
                "uAbsorption",
                config.absorptionColor.red,
                config.absorptionColor.green,
                config.absorptionColor.blue
            )
            shader.setFloatUniform("uSpecularStrength", config.specularStrength)
            shader.setFloatUniform("uLightLift", config.lightAdaptiveTintMax)
            shader.setFloatUniform("uLayerScale", s)

            val shaderEffect = AndroidRenderEffect.createRuntimeShaderEffect(shader, "content")
            val scaledBlurPx = blurRadiusPx * s
            val chainedEffect = if (scaledBlurPx >= 0.5f) {
                val blurEffect = if (cachedBlurEffect != null && cachedBlurRadiusPx == scaledBlurPx) {
                    cachedBlurEffect!!
                } else {
                    AndroidRenderEffect.createBlurEffect(
                        scaledBlurPx,
                        scaledBlurPx,
                        Shader.TileMode.CLAMP
                    ).also {
                        cachedBlurEffect = it
                        cachedBlurRadiusPx = scaledBlurPx
                    }
                }
                AndroidRenderEffect.createChainEffect(shaderEffect, blurEffect)
            } else {
                shaderEffect
            }

            cachedEffect = chainedEffect.asComposeRenderEffect()
            cachedKey = key
        }

        layer.renderEffect = cachedEffect

        clipPath(clipPath) {
            if (s < 0.999f) {
                scale(scaleX = 1f / s, scaleY = 1f / s, pivot = Offset.Zero) {
                    translate(left = -marginPx * s, top = -marginPx * s) {
                        drawLayer(layer)
                    }
                }
            } else {
                translate(left = -marginPx, top = -marginPx) {
                    drawLayer(layer)
                }
            }
            this@draw.drawContent()
        }
    }
}
