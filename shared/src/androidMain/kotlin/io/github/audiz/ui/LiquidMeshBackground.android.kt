package io.github.audiz.ui

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import android.graphics.RenderEffect as AndroidRenderEffect
import android.graphics.RenderNode
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalDensity
import kotlin.math.abs
import kotlin.math.roundToInt

private const val LIQUID_MESH_AGSL = """
uniform float2 uSize;
uniform float uTime;
uniform half4 uColor0;
uniform half4 uColor1;
uniform half4 uColor2;
uniform half4 uColor3;
uniform half4 uColor4;
uniform half4 uColor5;
uniform half4 uColor6;
uniform half4 uColor7;
uniform half4 uColor8;
uniform half4 uBaseColor;
uniform float uVibrancy;
uniform float uEnergy;
uniform float uFlowBlend;
uniform float uIntensity;
uniform float uIsDark;

float2 rotateStretch(float2 p, float angle, float sx, float sy) {
    float c = cos(angle);
    float s = sin(angle);
    float2 r = float2(p.x * c - p.y * s, p.x * s + p.y * c);
    return float2(r.x * sx, r.y * sy);
}

half4 main(float2 fragCoord) {
    float2 res = max(uSize, float2(1.0, 1.0));
    float2 uv = fragCoord / res;
    float aspect = res.x / res.y;

    float flowT = uTime;
    float fb = clamp(uFlowBlend, 0.0, 1.0);
    float liveMix = clamp((uVibrancy - 0.86) / 0.14, 0.0, 1.0);
    float swirlStrength = (0.105 + 0.045 * uEnergy) * fb;

    float2 wuv = uv;
    wuv += float2(
        sin(uv.y * 2.8 + flowT * 0.92) * 0.65 + cos((uv.x + uv.y) * 2.1 - flowT * 0.68) * 0.42,
        cos(uv.x * 2.6 - flowT * 0.84) * 0.65 + sin((uv.x - uv.y) * 2.4 + flowT * 0.72) * 0.42
    ) * swirlStrength;
    wuv += float2(
        cos(wuv.y * 4.4 - flowT * 1.08) * 0.30,
        sin(wuv.x * 4.1 + flowT * 1.02) * 0.30
    ) * (swirlStrength * 0.50);

    // 9 стартовых позиций: сетка 3×3 обложки (TL, TC, TR, ML, C, MR, BL, BC, BR), продолженная на экран
    float2 c0 = mix(
        float2(0.14, 0.13),
        float2(0.14 + 0.34 * (1.0 - cos(flowT * 0.72)) + 0.08 * sin(flowT * 1.13), 0.13 + 0.24 * (1.0 - cos(flowT * 0.58)) + 0.12 * sin(flowT * 0.44)),
        fb
    );
    float2 c1 = mix(
        float2(0.50, 0.12),
        float2(0.50 + 0.32 * sin(flowT * 0.65), 0.12 + 0.26 * (1.0 - cos(flowT * 0.53))),
        fb
    );
    float2 c2 = mix(
        float2(0.86, 0.13),
        float2(0.86 - 0.34 * (1.0 - cos(flowT * 0.69)) - 0.08 * sin(flowT * 1.07), 0.13 + 0.24 * (1.0 - cos(flowT * 0.55)) + 0.10 * sin(flowT * 0.41)),
        fb
    );
    float2 c3 = mix(
        float2(0.11, 0.37),
        float2(0.11 + 0.36 * (1.0 - cos(flowT * 0.61)), 0.37 + 0.24 * sin(flowT * 0.52)),
        fb
    );
    float2 c4 = mix(
        float2(0.50, 0.37),
        float2(0.50 + 0.32 * sin(flowT * 0.76), 0.37 - 0.22 * sin(flowT * 0.63) + 0.14 * (1.0 - cos(flowT * 0.49))),
        fb
    );
    float2 c5 = mix(
        float2(0.89, 0.37),
        float2(0.89 - 0.36 * (1.0 - cos(flowT * 0.66)), 0.37 + 0.26 * sin(flowT * 0.48)),
        fb
    );
    float2 c6 = mix(
        float2(0.14, 0.67),
        float2(0.14 + 0.34 * (1.0 - cos(flowT * 0.63)) + 0.08 * sin(flowT * 0.95), 0.67 - 0.24 * (1.0 - cos(flowT * 0.57)) + 0.10 * sin(flowT * 0.43)),
        fb
    );
    float2 c7 = mix(
        float2(0.50, 0.69),
        float2(0.50 + 0.30 * sin(flowT * 0.68), 0.69 - 0.25 * (1.0 - cos(flowT * 0.54))),
        fb
    );
    float2 c8 = mix(
        float2(0.86, 0.67),
        float2(0.86 - 0.34 * (1.0 - cos(flowT * 0.67)) - 0.08 * sin(flowT * 0.91), 0.67 - 0.24 * (1.0 - cos(flowT * 0.51)) - 0.10 * sin(flowT * 0.46)),
        fb
    );

    float2 scale = float2(mix(0.82, max(aspect, 0.62), fb), 1.0);
    float sxA = mix(1.0, 0.80, fb);
    float syA = mix(1.0, 1.24, fb);
    float sxB = mix(1.0, 1.22, fb);
    float syB = mix(1.0, 0.82, fb);

    float2 p0 = rotateStretch((wuv - c0) * scale, flowT * 0.36 * fb, sxA, syA);
    float2 p1 = rotateStretch((wuv - c1) * scale, (-flowT * 0.30 + 0.5) * fb, sxB, syB);
    float2 p2 = rotateStretch((wuv - c2) * scale, (flowT * 0.31 + 1.1) * fb, sxA, syA);
    float2 p3 = rotateStretch((wuv - c3) * scale, (-flowT * 0.28 + 1.6) * fb, sxB, syB);
    float2 p4 = rotateStretch((wuv - c4) * scale, (flowT * 0.38 + 2.2) * fb, sxA, syA);
    float2 p5 = rotateStretch((wuv - c5) * scale, (-flowT * 0.33 + 2.7) * fb, sxB, syB);
    float2 p6 = rotateStretch((wuv - c6) * scale, (flowT * 0.29 + 3.2) * fb, sxA, syA);
    float2 p7 = rotateStretch((wuv - c7) * scale, (-flowT * 0.35 + 3.8) * fb, sxB, syB);
    float2 p8 = rotateStretch((wuv - c8) * scale, (flowT * 0.32 + 4.3) * fb, sxA, syA);

    float k = mix(8.6, 6.0, fb);
    float w0 = exp(-dot(p0, p0) * k);
    float w1 = exp(-dot(p1, p1) * k);
    float w2 = exp(-dot(p2, p2) * k);
    float w3 = exp(-dot(p3, p3) * k);
    float w4 = exp(-dot(p4, p4) * (k * 0.86));
    float w5 = exp(-dot(p5, p5) * k);
    float w6 = exp(-dot(p6, p6) * k);
    float w7 = exp(-dot(p7, p7) * k);
    float w8 = exp(-dot(p8, p8) * k);

    float baseW = 0.08;
    float totalW = w0 + w1 + w2 + w3 + w4 + w5 + w6 + w7 + w8 + baseW;
    half3 mesh = (
        uColor0.rgb * half(w0) +
        uColor1.rgb * half(w1) +
        uColor2.rgb * half(w2) +
        uColor3.rgb * half(w3) +
        uColor4.rgb * half(w4) +
        uColor5.rgb * half(w5) +
        uColor6.rgb * half(w6) +
        uColor7.rgb * half(w7) +
        uColor8.rgb * half(w8) +
        uBaseColor.rgb * half(baseW)
    ) / half(totalW);

    half luma = dot(mesh, half3(0.299, 0.587, 0.114));
    float satBoost = mix(1.04, 1.22, liveMix) + 0.14 * uEnergy * fb;
    mesh = mix(half3(luma), mesh, half(satBoost));

    if (uIsDark > 0.5) {
        float topBoost = 1.0 - smoothstep(0.0, 0.94, uv.y) * 0.15;
        float glowPresence = clamp((0.86 + 0.08 * liveMix + 0.05 * uEnergy * fb) * topBoost * uIntensity, 0.44, 0.98);
        mesh = mix(uBaseColor.rgb, mesh, half(glowPresence));
        float bottomScrim = smoothstep(0.56, 0.99, uv.y) * 0.36;
        mesh = mix(mesh, half3(0.045, 0.045, 0.065), half(bottomScrim));
    } else {
        float topBoost = 1.0 - smoothstep(0.0, 0.94, uv.y) * 0.14;
        float glowPresence = clamp((0.72 + 0.10 * liveMix + 0.06 * uEnergy * fb) * topBoost * uIntensity, 0.36, 0.90);
        mesh = mix(uBaseColor.rgb, mesh, half(glowPresence));
        float bottomScrim = smoothstep(0.58, 0.99, uv.y) * 0.30;
        mesh = mix(mesh, half3(0.955, 0.96, 0.98), half(bottomScrim));
    }

    return half4(clamp(mesh, 0.0, 1.0), 1.0);
}
"""

private const val FLUID_PAINT_AGSL = """
uniform float2 uSize;
uniform float uTime;
uniform half4 uColor0;
uniform half4 uColor1;
uniform half4 uColor2;
uniform half4 uColor3;
uniform half4 uColor4;
uniform half4 uColor5;
uniform half4 uColor6;
uniform half4 uColor7;
uniform half4 uColor8;
uniform half4 uBaseColor;
uniform half4 uShimmerAccent;
uniform float uVibrancy;
uniform float uEnergy;
uniform float uFlowBlend;
uniform float uIntensity;
uniform float uIsDark;
uniform float4 uSeed;
uniform float uSwirlPresence;
uniform float uBass;

float3 hash23(float2 n) {
    float3 p3 = fract(float3(n.xyx) * float3(0.1031, 0.1030, 0.0973));
    p3 += dot(p3, p3.yxz + 33.33);
    return fract((p3.xxy + p3.yxx) * p3.zyx);
}

float3 mod289_3(float3 x) { return x - floor(x * (1.0 / 289.0)) * 289.0; }
float2 mod289_2(float2 x) { return x - floor(x * (1.0 / 289.0)) * 289.0; }
float3 permute3(float3 x) { return mod289_3(((x * 34.0) + 1.0) * x); }

// 2D Simplex Noise: треугольная радиальная решётка и C2-гладкость без квадратных граней
float snoise(float2 v) {
    float4 C = float4(
        0.211324865405187,
        0.366025403784439,
       -0.577350269189626,
        0.024390243902439
    );
    float2 i  = floor(v + dot(v, C.yy));
    float2 x0 = v - i + dot(i, C.xx);
    float2 i1 = (x0.x > x0.y) ? float2(1.0, 0.0) : float2(0.0, 1.0);
    float4 x12 = x0.xyxy + C.xxzz;
    x12.xy -= i1;
    i = mod289_2(i);
    float3 p = permute3(permute3(i.y + float3(0.0, i1.y, 1.0)) + i.x + float3(0.0, i1.x, 1.0));
    float3 m = max(0.5 - float3(dot(x0, x0), dot(x12.xy, x12.xy), dot(x12.zw, x12.zw)), 0.0);
    m = m * m;
    m = m * m;
    float3 x = 2.0 * fract(p * C.www) - 1.0;
    float3 h = abs(x) - 0.5;
    float3 ox = floor(x + 0.5);
    float3 a0 = x - ox;
    m *= 1.79284291400159 - 0.85373472095314 * (a0 * a0 + h * h);
    float3 g;
    g.x = a0.x * x0.x + h.x * x0.y;
    g.y = a0.y * x12.x + h.y * x12.y;
    g.z = a0.z * x12.z + h.z * x12.w;
    return 130.0 * dot(m, g);
}

float2 rotStep(float2 x) {
    return float2(0.80 * x.x - 0.60 * x.y, 0.60 * x.x + 0.80 * x.y) * 1.55;
}

float fbm2(float2 x) {
    float v = 0.0;
    v += 0.78 * snoise(x);
    x = rotStep(x) + float2(7.3, 13.1);
    v += 0.22 * snoise(x);
    return v;
}

half3 samplePaintGrid(float2 sampleUv, float2 aspectScale, float k, float baseW, float flowT, float fb) {
    float2 c0 = mix(float2(0.14, 0.13), float2(0.16 + 0.15 * sin(flowT * 0.42), 0.14 + 0.12 * (1.0 - cos(flowT * 0.35))), fb);
    float2 c1 = mix(float2(0.50, 0.12), float2(0.50 + 0.15 * sin(flowT * 0.38), 0.14 + 0.12 * (1.0 - cos(flowT * 0.31))), fb);
    float2 c2 = mix(float2(0.86, 0.13), float2(0.84 - 0.15 * sin(flowT * 0.40), 0.14 + 0.12 * (1.0 - cos(flowT * 0.33))), fb);
    float2 c3 = mix(float2(0.11, 0.37), float2(0.14 + 0.16 * (1.0 - cos(flowT * 0.36)), 0.38 + 0.12 * sin(flowT * 0.30)), fb);
    float2 c4 = mix(float2(0.50, 0.37), float2(0.50 + 0.16 * sin(flowT * 0.44), 0.38 + 0.12 * cos(flowT * 0.34)), fb);
    float2 c5 = mix(float2(0.89, 0.37), float2(0.86 - 0.16 * (1.0 - cos(flowT * 0.39)), 0.38 - 0.12 * sin(flowT * 0.32)), fb);
    float2 c6 = mix(float2(0.14, 0.67), float2(0.16 + 0.16 * (1.0 - cos(flowT * 0.37)), 0.65 - 0.12 * (1.0 - cos(flowT * 0.29))), fb);
    float2 c7 = mix(float2(0.50, 0.69), float2(0.50 - 0.15 * sin(flowT * 0.41), 0.66 - 0.12 * (1.0 - cos(flowT * 0.34))), fb);
    float2 c8 = mix(float2(0.86, 0.67), float2(0.84 - 0.16 * (1.0 - cos(flowT * 0.35)), 0.65 - 0.12 * (1.0 - cos(flowT * 0.31))), fb);

    float2 p0 = (sampleUv - c0) * aspectScale;
    float2 p1 = (sampleUv - c1) * aspectScale;
    float2 p2 = (sampleUv - c2) * aspectScale;
    float2 p3 = (sampleUv - c3) * aspectScale;
    float2 p4 = (sampleUv - c4) * aspectScale;
    float2 p5 = (sampleUv - c5) * aspectScale;
    float2 p6 = (sampleUv - c6) * aspectScale;
    float2 p7 = (sampleUv - c7) * aspectScale;
    float2 p8 = (sampleUv - c8) * aspectScale;

    float w0 = exp(-dot(p0, p0) * k);
    float w1 = exp(-dot(p1, p1) * k);
    float w2 = exp(-dot(p2, p2) * k);
    float w3 = exp(-dot(p3, p3) * k);
    float w4 = exp(-dot(p4, p4) * (k * 0.85));
    float w5 = exp(-dot(p5, p5) * k);
    float w6 = exp(-dot(p6, p6) * k);
    float w7 = exp(-dot(p7, p7) * k);
    float w8 = exp(-dot(p8, p8) * k);

    float totalW = w0 + w1 + w2 + w3 + w4 + w5 + w6 + w7 + w8 + baseW;
    return (
        uColor0.rgb * half(w0) +
        uColor1.rgb * half(w1) +
        uColor2.rgb * half(w2) +
        uColor3.rgb * half(w3) +
        uColor4.rgb * half(w4) +
        uColor5.rgb * half(w5) +
        uColor6.rgb * half(w6) +
        uColor7.rgb * half(w7) +
        uColor8.rgb * half(w8) +
        uBaseColor.rgb * half(baseW)
    ) / half(totalW);
}

half4 main(float2 fragCoord) {
    float2 res = max(uSize, float2(1.0, 1.0));
    float2 uv = fragCoord / res;
    float aspect = res.x / res.y;

    float flowT = uTime;
    float fb = clamp(uFlowBlend, 0.0, 1.0);
    float liveMix = clamp((uVibrancy - 0.86) / 0.14, 0.0, 1.0);
    float swirlPresence = clamp(uSwirlPresence, 0.0, 1.0);
    float swirlFb = clamp(mix(0.58, 1.0, fb) * swirlPresence, 0.0, 1.0);
    float gridFb = clamp(mix(0.42, 1.0, fb) * swirlPresence, 0.0, 1.0);
    float bass = clamp(uBass, 0.0, 1.0) * fb;
    // Вязкое монотонное течение с чётким и явным откликом на удары баса
    float drift = flowT * 0.24;

    float2 p = (uv - 0.5) * float2(aspect, 1.0);
    float ca = cos(uSeed.x);
    float sa = sin(uSeed.x);
    float2 pRot = float2(p.x * ca - p.y * sa, p.x * sa + p.y * ca);
    float2 pFlow = pRot * 0.46 + float2(pRot.y * 0.18, -pRot.x * 0.14) + uSeed.yz * 0.18;

    float2 q = float2(
        snoise(pFlow * 0.92 + float2(drift * 0.50 + uSeed.y * 0.43, -drift * 0.34 + uSeed.z * 0.37)),
        snoise(pFlow * 0.92 + float2(-drift * 0.38 + 4.2 + uSeed.z * 0.31, drift * 0.42 + 1.8 + uSeed.y * 0.47))
    );
    float2 r = float2(
        snoise(pFlow * 0.95 + 0.95 * q + float2(1.9 + drift * 0.54 + uSeed.z * 0.29, 6.4 - drift * 0.38 + uSeed.y * 0.41)),
        snoise(pFlow * 0.95 + 0.95 * q + float2(5.1 - drift * 0.44 + uSeed.y * 0.35, 2.7 + drift * 0.46 + uSeed.z * 0.33))
    );

    float warpAmp = (0.16 + 0.11 * bass + 0.03 * uEnergy * fb) * swirlFb;
    float2 wuv = clamp(uv + r * warpAmp + q * (warpAmp * 0.38), float2(0.01), float2(0.99));

    float field = fbm2(pFlow * 0.72 + 0.78 * r + float2(drift * 0.22 + uSeed.y * 0.21, -drift * 0.16 + uSeed.z * 0.27));

    float2 aspectScale = float2(mix(0.82, max(aspect, 0.62), gridFb), 1.0);
    float k = mix(8.6, 6.2 - 0.55 * bass, gridFb);

    float gridTime = flowT + uSeed.w;
    half3 paintA = samplePaintGrid(wuv, aspectScale, k, 0.03, gridTime, gridFb);
    float2 layerShift = (r * (0.10 + 0.05 * bass) + float2(field * 0.06, -field * 0.05)) * swirlFb;
    half3 paintB = samplePaintGrid(clamp(wuv + layerShift, float2(0.02), float2(0.98)), aspectScale, k * 0.92, 0.03, gridTime + 1.4, gridFb);

    float layerMix = smoothstep(-0.35, 0.42, field) * swirlFb;
    half3 mesh = mix(paintA, paintB, half(layerMix * (0.26 + 0.08 * bass)));

    // Плавная глубина, контраст и переливы без грязного усреднения противоположных оттенков
    float depthShade = smoothstep(-0.52, 0.18, -field) * (0.36 + 0.08 * bass) * swirlFb;
    mesh = mix(mesh, mesh * half3(0.58, 0.60, 0.68), half(depthShade));

    float crestHighlight = (smoothstep(0.10, 0.74, field) * 0.28 + bass * 0.16) * swirlFb;
    mesh = mix(mesh, clamp(mesh * half(1.26 + 0.14 * bass) + half3(0.04 + 0.03 * bass), half3(0.0), half3(1.0)), half(crestHighlight));

    float ribbonCoord = field + r.x * 0.22 - q.y * 0.12;
    float shimmerBand = exp(-pow((ribbonCoord - 0.12) / (0.30 + 0.06 * bass), 2.0)) * swirlFb;
    float shimmerHalo = exp(-pow((ribbonCoord - 0.12) / (0.58 + 0.08 * bass), 2.0)) * swirlFb;
    float shimmerMask = clamp(shimmerBand * 0.82 + shimmerHalo * 0.36, 0.0, 1.0);

    half3 localCrestTint = clamp(mesh * half(1.22 + 0.14 * bass) + uShimmerAccent.rgb * half(0.14 + 0.10 * bass), half3(0.0), half3(1.0));
    mesh = mix(mesh, localCrestTint, half(shimmerBand * (0.20 + 0.14 * bass) * mix(0.88, 1.0, liveMix)));

    half luma = dot(mesh, half3(0.299, 0.587, 0.114));
    float satBoost = mix(1.08, 1.24, liveMix) + 0.14 * bass + 0.06 * uEnergy * fb;
    mesh = clamp(mix(half3(luma), mesh, half(satBoost)), half3(0.0), half3(1.0));
    mesh = clamp((mesh - half3(0.46)) * half(1.10 + 0.07 * bass) + half3(0.46), half3(0.0), half3(1.0));

    if (uIsDark > 0.5) {
        float topBoost = 1.0 - smoothstep(0.0, 0.94, uv.y) * 0.12;
        float glowPresence = clamp((0.91 + 0.07 * liveMix + 0.02 * uEnergy * fb) * topBoost * uIntensity, 0.50, 0.99);
        mesh = mix(uBaseColor.rgb, mesh, half(glowPresence));
        float bottomScrim = smoothstep(0.58, 0.99, uv.y) * 0.36;
        mesh = mix(mesh, half3(0.045, 0.045, 0.065), half(bottomScrim));
    } else {
        float topBoost = 1.0 - smoothstep(0.0, 0.94, uv.y) * 0.12;
        float glowPresence = clamp((0.82 + 0.09 * liveMix + 0.04 * uEnergy * fb) * topBoost * uIntensity, 0.44, 0.94);
        mesh = mix(uBaseColor.rgb, mesh, half(glowPresence));
        float bottomScrim = smoothstep(0.60, 0.99, uv.y) * 0.28;
        mesh = mix(mesh, half3(0.955, 0.96, 0.98), half(bottomScrim));
    }

    // Мелкие, деликатные блёстки слюды, плывущие вместе с вязким потоком
    float2 sparkP = p + (r * 0.14 + q * 0.08) * swirlFb;

    float2 g1 = sparkP * 230.0;
    float2 id1 = floor(g1);
    float2 lc1 = fract(g1);
    float3 h1 = hash23(id1);
    float d1 = length(lc1 - (0.20 + 0.60 * h1.xy));
    float dot1 = smoothstep(0.155, 0.016, d1);
    float thr1 = mix(0.90, 0.40, shimmerMask);
    float mask1 = smoothstep(thr1, min(thr1 + 0.14, 0.999), h1.z);
    float tw1 = 0.50 + 0.50 * sin(h1.z * 42.0 + flowT * 1.15 + r.x * 3.5);
    float spark1 = dot1 * mask1 * tw1;

    float2 sparkP2 = float2(0.84 * sparkP.x - 0.54 * sparkP.y, 0.54 * sparkP.x + 0.84 * sparkP.y);
    float2 g2 = sparkP2 * 145.0 + float2(13.7, 7.1);
    float2 id2 = floor(g2);
    float2 lc2 = fract(g2);
    float3 h2 = hash23(id2);
    float d2 = length(lc2 - (0.22 + 0.56 * h2.xy));
    float dot2 = smoothstep(0.13, 0.012, d2);
    float thr2 = mix(0.952, 0.62, shimmerMask);
    float mask2 = smoothstep(thr2, min(thr2 + 0.10, 0.999), h2.z);
    float tw2 = 0.45 + 0.55 * sin(h2.z * 37.0 - flowT * 0.95 + q.y * 3.2);
    float spark2 = dot2 * mask2 * tw2;

    float glitterFadeBottom = 1.0 - smoothstep(0.62, 0.98, uv.y) * 0.55;
    float glitterPresence = mix(0.45, 1.0, fb) * swirlPresence;
    float glitterIntensity = (spark1 * 0.72 + spark2 * 0.98) * glitterPresence * glitterFadeBottom * uIntensity * mix(0.86, 1.0, liveMix) * (1.0 + 0.65 * bass);
    half3 glitterColor = mix(
        mix(mesh, half3(1.0), half(0.80)),
        mix(localCrestTint, half3(1.0), half(0.55)),
        half(shimmerBand)
    );
    float glitterGain = (uIsDark > 0.5) ? 0.86 : 0.65;
    mesh += glitterColor * half(glitterIntensity * glitterGain);

    return half4(clamp(mesh, 0.0, 1.0), 1.0);
}
"""

private fun computeShimmerAccent(colors: List<Color>, baseColor: Color): Color {
    var best = colors.firstOrNull() ?: baseColor
    var bestScore = -1f
    for (i in 0 until 9) {
        val c = colors.getOrElse(i) { baseColor }
        val maxC = maxOf(c.red, c.green, c.blue)
        val minC = minOf(c.red, c.green, c.blue)
        val score = (maxC - minC) * 1.4f + (c.red + c.green + c.blue) * 0.25f
        if (score > bestScore) {
            bestScore = score
            best = c
        }
    }
    val lifted = Color(
        red = (best.red * 1.18f + 0.10f).coerceIn(0f, 1f),
        green = (best.green * 1.18f + 0.10f).coerceIn(0f, 1f),
        blue = (best.blue * 1.18f + 0.10f).coerceIn(0f, 1f),
        alpha = 1f
    )
    return lerp(lifted, Color.White, 0.25f)
}

private fun createFilmGrainPaint(): Paint {
    val size = 128
    val pixels = IntArray(size * size)
    var rng = 0x517CC1B7
    for (i in pixels.indices) {
        rng = rng xor (rng shl 13)
        rng = rng xor (rng ushr 17)
        rng = rng xor (rng shl 5)
        val u1 = (rng and 0xFF) / 255f
        val u2 = ((rng ushr 8) and 0xFF) / 255f
        val tri = (u1 + u2) - 1f
        val alpha = (abs(tri) * 20f).roundToInt().coerceIn(0, 255)
        pixels[i] = if (tri >= 0f) {
            AndroidColor.argb(alpha, 255, 255, 255)
        } else {
            AndroidColor.argb(alpha, 0, 0, 0)
        }
    }
    val bitmap = Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
    return Paint().apply {
        shader = BitmapShader(bitmap, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
        isFilterBitmap = false
    }
}

@Composable
internal actual fun LiquidMeshSurface(
    colors: List<Color>,
    baseColor: Color,
    phaseProvider: () -> Float,
    vibrancyProvider: () -> Float,
    energyProvider: () -> Float,
    flowBlendProvider: () -> Float,
    intensityProvider: () -> Float,
    lyricsProgressProvider: () -> Float,
    seedParams: FloatArray,
    swirlPresenceProvider: () -> Float,
    bassProvider: () -> Float,
    isDark: Boolean,
    backgroundStyle: PlayerBackgroundStyle,
    modifier: Modifier,
) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        val density = LocalDensity.current
        val silkShader = remember { RuntimeShader(LIQUID_MESH_AGSL) }
        val fluidShader = remember { RuntimeShader(FLUID_PAINT_AGSL) }
        val paint = remember { Paint() }
        val grainPaint = remember { createFilmGrainPaint() }
        val renderNode = remember { RenderNode("LiquidMeshBg") }
        val blurState = remember { floatArrayOf(-1f) }
        val shimmerAccent = remember(colors, baseColor) { computeShimmerAccent(colors, baseColor) }

        Canvas(modifier = modifier.fillMaxSize()) {
            val w = size.width.coerceAtLeast(1f)
            val h = size.height.coerceAtLeast(1f)
            val currentPhase = phaseProvider()
            val currentVibrancy = vibrancyProvider()
            val currentEnergy = energyProvider()
            val currentFlowBlend = flowBlendProvider()
            val currentIntensity = intensityProvider()
            val currentLyricsT = lyricsProgressProvider().coerceIn(0f, 1f)
            val currentSwirlPresence = swirlPresenceProvider().coerceIn(0f, 1f)
            val activeShader = when (backgroundStyle) {
                PlayerBackgroundStyle.SILK -> silkShader
                PlayerBackgroundStyle.FLUID_GLITTER -> fluidShader
            }

            val nativeCanvas = drawContext.canvas.nativeCanvas
            val hwAccelerated = nativeCanvas.isHardwareAccelerated
            val downscale = if (hwAccelerated) {
                (440f / minOf(w, h)).coerceIn(0.25f, 1f)
            } else {
                1f
            }
            val targetW = if (hwAccelerated) (w * downscale).roundToInt().coerceAtLeast(1) else w.roundToInt().coerceAtLeast(1)
            val targetH = if (hwAccelerated) (h * downscale).roundToInt().coerceAtLeast(1) else h.roundToInt().coerceAtLeast(1)

            activeShader.setFloatUniform("uSize", targetW.toFloat(), targetH.toFloat())
            activeShader.setFloatUniform("uTime", currentPhase)
            for (i in 0 until 9) {
                val c = colors.getOrElse(i) { baseColor }
                activeShader.setFloatUniform("uColor$i", c.red, c.green, c.blue, 1f)
            }
            activeShader.setFloatUniform("uBaseColor", baseColor.red, baseColor.green, baseColor.blue, 1f)
            if (backgroundStyle == PlayerBackgroundStyle.FLUID_GLITTER) {
                activeShader.setFloatUniform(
                    "uShimmerAccent",
                    shimmerAccent.red,
                    shimmerAccent.green,
                    shimmerAccent.blue,
                    1f
                )
                activeShader.setFloatUniform(
                    "uSeed",
                    seedParams.getOrElse(0) { 0f },
                    seedParams.getOrElse(1) { 0f },
                    seedParams.getOrElse(2) { 0f },
                    seedParams.getOrElse(3) { 0f }
                )
                activeShader.setFloatUniform("uSwirlPresence", currentSwirlPresence)
                activeShader.setFloatUniform("uBass", bassProvider().coerceIn(0f, 1f))
            }
            activeShader.setFloatUniform("uVibrancy", currentVibrancy)
            activeShader.setFloatUniform("uEnergy", currentEnergy)
            activeShader.setFloatUniform("uFlowBlend", currentFlowBlend)
            activeShader.setFloatUniform("uIntensity", currentIntensity)
            activeShader.setFloatUniform("uIsDark", if (isDark) 1f else 0f)

            // Сброс и повторное назначение гарантирует обновление native SkShader uniform-ов на Android HWUI
            paint.shader = null
            paint.shader = activeShader
            grainPaint.alpha = if (isDark) 235 else 185

            val isFluidStyle = backgroundStyle == PlayerBackgroundStyle.FLUID_GLITTER
            drawIntoCanvas { canvas ->
                val nc = canvas.nativeCanvas
                if (nc.isHardwareAccelerated) {
                    if (isFluidStyle) {
                        val targetBlurScreenDp = 1.5f + (4.0f - 1.5f) * currentLyricsT
                        val targetBlurScreenPx = targetBlurScreenDp * density.density
                        val nodeBlurPx = (targetBlurScreenPx * (targetW.toFloat() / w)).coerceIn(0.8f, 12f)
                        if (abs(blurState[0] - nodeBlurPx) > 0.06f) {
                            blurState[0] = nodeBlurPx
                            renderNode.setRenderEffect(
                                AndroidRenderEffect.createBlurEffect(
                                    nodeBlurPx,
                                    nodeBlurPx,
                                    Shader.TileMode.CLAMP
                                )
                            )
                        }
                    } else if (blurState[0] != 0f) {
                        blurState[0] = 0f
                        renderNode.setRenderEffect(null)
                    }
                    renderNode.setPosition(0, 0, targetW, targetH)
                    val recCanvas = renderNode.beginRecording(targetW, targetH)
                    recCanvas.drawRect(0f, 0f, targetW.toFloat(), targetH.toFloat(), paint)
                    renderNode.endRecording()

                    nc.save()
                    nc.scale(w / targetW.toFloat(), h / targetH.toFloat())
                    nc.drawRenderNode(renderNode)
                    nc.restore()

                    if (isFluidStyle) {
                        nc.drawRect(0f, 0f, w, h, grainPaint)
                    }
                } else {
                    nc.drawRect(0f, 0f, w, h, paint)
                    if (isFluidStyle) {
                        nc.drawRect(0f, 0f, w, h, grainPaint)
                    }
                }
            }
        }
    } else {
        LiquidMeshFallbackCanvas(
            colors = colors,
            baseColor = baseColor,
            phaseProvider = phaseProvider,
            vibrancyProvider = vibrancyProvider,
            energyProvider = energyProvider,
            flowBlendProvider = flowBlendProvider,
            intensityProvider = intensityProvider,
            lyricsProgressProvider = lyricsProgressProvider,
            seedParams = seedParams,
            swirlPresenceProvider = swirlPresenceProvider,
            bassProvider = bassProvider,
            isDark = isDark,
            backgroundStyle = backgroundStyle,
            modifier = modifier
        )
    }
}
