package com.example.engine.gl

import android.opengl.GLES30
import android.util.Log

object ShaderLibrary {
    private const val TAG = "DraftRigShaders"

    /**
     * Fullscreen procedural 3D Sky Dome gradient shader using a dedicated 3-vertex fullscreen triangle VAO.
     * Renders horizon atmospheric glow, zenith sky tint, dynamic sun disc position, and lower hemisphere.
     */
    const val SKY_VERTEX_SHADER = """#version 300 es
precision highp float;

layout(location = 0) in vec2 aPosition;
out vec2 vUv;

void main() {
    vUv = aPosition * 0.5 + 0.5;
    gl_Position = vec4(aPosition, 0.9999, 1.0);
}
"""

    const val SKY_FRAGMENT_SHADER = """#version 300 es
precision highp float;

in vec2 vUv;

uniform vec3 uZenithColor;
uniform vec3 uHorizonColor;
uniform vec3 uGroundColor;
uniform vec3 uSunColor;
uniform float uHorizonShift;
uniform float uSunAzimuthShift;
uniform float uSunElevShift;
uniform float uSunStrength;
uniform float uAspect;
uniform int uSkyMode; // 0 = Studio Dark, 1 = Village Sunset, 2 = Bright Daylight, 3 = Night Moon, 4 = Ocean Horizon
uniform int uHasPanorama;
uniform sampler2D uPanoramaTex;
uniform float uPanoramaRotRad;
uniform float uPanoramaExposure;
uniform float uCloudDensity;
uniform vec3 uCamRight;
uniform vec3 uCamUp;
uniform vec3 uCamForward;
uniform float uTanHalfFov;
uniform vec4 uHdriParams;       // x=enabled(0/1), y=presetId(0..5), z=turbidity(1..10), w=ozone(0..3)
uniform vec4 uHdriSunAndTone;   // xyz=toSunDir, w=exposure
uniform int uHdriToneMap;       // 0=AGX, 1=ACES, 2=NEUTRAL

out vec4 fragColor;

float skyHash21(vec2 p) {
    p = fract(p * vec2(234.34, 435.345));
    p += dot(p, p + 34.23);
    return fract(p.x * p.y);
}

float skyValueNoise(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    vec2 u = f * f * (3.0 - 2.0 * f);
    float a = skyHash21(i);
    float b = skyHash21(i + vec2(1.0, 0.0));
    float c = skyHash21(i + vec2(0.0, 1.0));
    float d = skyHash21(i + vec2(1.0, 1.0));
    return mix(mix(a, b, u.x), mix(c, d, u.x), u.y);
}

// Fast 4-octave rotated domain-warped fBm for organic billowing sky clouds (zero grid artifacts)
float skyCloudFbm(vec2 p) {
    const mat2 rot = mat2(0.80, -0.60, 0.60, 0.80);
    float v = 0.0;
    float amp = 0.52;
    vec2 q = p;
    v += skyValueNoise(q) * amp;
    q = rot * (q * 2.04) + vec2(7.3, 13.7);
    amp *= 0.50;
    v += skyValueNoise(q) * amp;
    q = rot * (q * 2.07) + vec2(3.1, 19.4);
    amp *= 0.50;
    v += skyValueNoise(q) * amp;
    q = rot * (q * 2.11) + vec2(11.9, 5.2);
    amp *= 0.48;
    v += skyValueNoise(q) * amp;
    return clamp(v, 0.0, 1.0);
}

// Reusable 3D sky-dome sunlit cumulus + high-altitude cirrus layer with 1-tap directional sun self-shadow
vec4 sampleSunlitClouds(vec3 dir, vec3 sunDir, float density, vec3 horizonCol, vec3 zenithCol, vec3 sunTint) {
    float y = clamp(dir.y, 0.0, 1.0);
    float cloudDens = clamp(density, 0.0, 1.0);
    if (y <= 0.015 || cloudDens <= 0.005) return vec4(0.0);

    vec2 cUv = dir.xz / (max(dir.y, 0.0) + 0.22);
    vec2 baseUv = cUv * 0.85 + vec2(1.4, 2.8);
    float d0 = skyCloudFbm(baseUv);
    float dSun = skyCloudFbm(baseUv + sunDir.xz * 0.16);
    float sunLit = clamp((d0 - dSun) * 2.6 + 0.58, 0.18, 1.0);
    float silverLining = pow(max(dot(dir, sunDir), 0.0), 6.0) * 0.45;

    float coverageBias = mix(0.60, 0.30, cloudDens);
    float cumulusMask = smoothstep(coverageBias, coverageBias + 0.26, d0);
    float horizonFade = smoothstep(0.015, 0.16, y);
    float zenithFade = 1.0 - smoothstep(0.75, 1.0, y) * 0.20;
    float cumulusAlpha = cumulusMask * horizonFade * zenithFade;

    vec3 shadeCol = mix(zenithCol * 0.55, horizonCol * 0.78, 0.65);
    vec3 litCol = vec3(0.98, 0.96, 0.94) + sunTint * (0.28 + silverLining);
    vec3 cumulusCol = mix(shadeCol, litCol, sunLit);

    // Subtle high-altitude cirrus wisp veil smoothly faded near the horizon
    float cirrusRaw = skyCloudFbm(cUv * vec2(1.9, 3.1) + vec2(-4.2, 6.7));
    float cirrusMask = smoothstep(0.56, 0.84, cirrusRaw) * smoothstep(0.03, 0.22, dir.y) * 0.32;
    vec3 cirrusCol = mix(horizonCol, vec3(0.96, 0.96, 0.98) + sunTint * (0.18 + silverLining * 0.5), 0.72);

    float totalAlpha = clamp(cumulusAlpha * clamp(cloudDens * 0.92, 0.0, 0.88) + cirrusMask * cloudDens, 0.0, 0.92);
    vec3 cloudCol = mix(cirrusCol, cumulusCol, clamp(cumulusAlpha * 1.35, 0.0, 1.0));
    return vec4(max(cloudCol, vec3(0.0)), totalAlpha);
}

vec3 skyAces(vec3 x) {
    return clamp((x * (2.51 * x + 0.03)) / (x * (2.43 * x + 0.59) + 0.14), 0.0, 1.0);
}

// Clean-room LUT-free coupled AgX Filmic Tone Mapping (inset -> log2 -> 6th-order sigmoid -> outset)
vec3 skyAgxToneMap(vec3 col) {
    const mat3 agxInset = mat3(
        0.84247906, 0.04232824, 0.04237565,
        0.07843360, 0.87846864, 0.07843360,
        0.07922375, 0.07916613, 0.87914297
    );
    const mat3 agxOutset = mat3(
         1.19687901, -0.05289685, -0.05297163,
        -0.09802088,  1.15190313, -0.09804345,
        -0.09902975, -0.09896118,  1.15107368
    );
    vec3 c = agxInset * max(col, vec3(0.0));
    c = clamp(log2(max(c, vec3(1e-4))), -12.47393, 4.026069);
    c = (c + 12.47393) / 16.5;
    vec3 x2 = c * c;
    vec3 x4 = x2 * x2;
    c = 15.5 * x4 * x2 - 40.14 * x4 * c + 31.96 * x4 - 6.868 * x2 * c + 0.4298 * x2 + 0.1191 * c - 0.00232;
    return pow(clamp(agxOutset * c, 0.0, 1.0), vec3(2.2));
}

vec3 skyApplyToneMap(vec3 linCol, int mode) {
    if (mode == 1) return skyAces(linCol);
    if (mode == 2) return clamp(linCol / (vec3(1.0) + linCol * 0.18), 0.0, 1.0);
    return skyAgxToneMap(linCol);
}

// Clean-room Preetham-style Rayleigh + Mie + Ozone Physical HDRI Sky Dome (6 presets)
vec3 evaluatePhysicalHdriSky(vec3 dir, int presetId, vec3 sunDir, float turbidity, float ozone) {
    float y = clamp(dir.y, -1.0, 1.0);
    float mu = clamp(dot(dir, sunDir), -1.0, 1.0);

    if (presetId == 0) {
        // STUDIO_SOFTBOX: Neutral dark studio cyclorama + dual warm/cool overhead softboxes
        float hemi = smoothstep(-0.35, 0.85, y);
        vec3 base = mix(vec3(0.055, 0.058, 0.064), vec3(0.16, 0.17, 0.19), hemi);
        vec3 keyBoxDir = normalize(vec3(0.55, 0.72, 0.42));
        vec3 fillBoxDir = normalize(vec3(-0.62, 0.56, 0.54));
        float keyPanel = smoothstep(0.84, 0.94, dot(dir, keyBoxDir));
        float fillPanel = smoothstep(0.80, 0.92, dot(dir, fillBoxDir));
        float rimBand = exp(-pow(abs(y - 0.05) * 9.0, 2.0)) * 0.10;
        base += vec3(1.95, 1.88, 1.76) * keyPanel;
        base += vec3(0.95, 1.10, 1.32) * fillPanel;
        base += vec3(0.18, 0.20, 0.24) * rimBand;
        return base;
    }

    if (presetId == 5) {
        // CYBER_NEON_NIGHT: Deep indigo night dome + cyan/magenta horizon rim glow + crisp stars
        float up = max(y, 0.0);
        vec3 nightCol = mix(vec3(0.11, 0.05, 0.22), vec3(0.015, 0.018, 0.075 + 0.02 * ozone), pow(up, 0.62));
        if (y < 0.0) {
            nightCol = mix(vec3(0.08, 0.04, 0.16), vec3(0.02, 0.025, 0.05), clamp(-y * 2.4, 0.0, 1.0));
        }
        float horBand = exp(-pow(y * 7.5, 2.0));
        float azimWave = sin(atan(dir.z, dir.x) * 2.0 + 0.6) * 0.5 + 0.5;
        vec3 neonRim = mix(vec3(0.06, 0.72, 0.98), vec3(0.95, 0.16, 0.64), azimWave);
        nightCol += neonRim * horBand * 0.52;
        if (y > 0.08) {
            vec2 starUv = dir.xz / (y + 0.35) * 34.0;
            float sRnd = skyHash21(floor(starUv));
            if (sRnd > 0.972) {
                float dS = length(fract(starUv) - vec2(0.5));
                nightCol += vec3(0.85, 0.92, 1.0) * smoothstep(0.18, 0.02, dS) * smoothstep(0.08, 0.30, y);
            }
        }
        return nightCol;
    }

    // Physical Rayleigh + Henyey-Greenstein Mie + Ozone outdoor atmosphere (Presets 1..4)
    float haze = clamp((turbidity - 1.0) / 9.0, 0.0, 1.0);
    float upY = max(y, 0.0);
    float horizonPow = pow(1.0 - upY, 3.2 - haze * 1.1);

    // Rayleigh zenith-to-horizon scatter tinted by ozone & sun height
    float sunElev = clamp(sunDir.y, 0.02, 1.0);
    vec3 rayleighZenith = mix(
        vec3(0.04, 0.11 + 0.04 * ozone, 0.36 + 0.12 * ozone),
        vec3(0.11, 0.34, 0.84),
        smoothstep(0.05, 0.55, sunElev)
    );
    vec3 rayleighHorizon = mix(
        vec3(0.98, 0.42, 0.15),
        vec3(0.58, 0.76, 0.96),
        smoothstep(0.06, 0.50, sunElev)
    );
    if (presetId == 2) {
        // BLUE_HOUR: enhanced Chappuis ozone blue-indigo twilight band
        rayleighZenith = vec3(0.025, 0.065 + 0.025 * ozone, 0.24 + 0.08 * ozone);
        rayleighHorizon = vec3(0.16, 0.24 + 0.03 * ozone, 0.48) + vec3(0.24, 0.10, 0.06) * max(mu, 0.0);
    } else if (presetId == 4) {
        // OVERCAST_DIFFUSE: dense high-turbidity cloud veil
        rayleighZenith = vec3(0.46, 0.49, 0.54);
        rayleighHorizon = vec3(0.58, 0.60, 0.64);
    }

    vec3 skyCol = mix(rayleighZenith, rayleighHorizon, horizonPow);
    // Haze desaturation with turbidity
    float lumSky = dot(skyCol, vec3(0.2126, 0.7152, 0.0722));
    skyCol = mix(skyCol, vec3(lumSky) * vec3(1.02, 1.0, 0.96), haze * 0.45);

    // Henyey-Greenstein Mie forward-scattering halo + crisp solar disc
    float g = (presetId == 4) ? 0.45 : 0.80;
    float g2 = g * g;
    float miePhase = (1.0 - g2) / max(4.0 * 3.14159265 * pow(max(1.0 + g2 - 2.0 * g * mu, 0.02), 1.5), 0.01);
    vec3 sunTint = mix(vec3(1.35, 0.52, 0.18), vec3(1.15, 1.08, 0.96), smoothstep(0.05, 0.48, sunElev));
    float mieStrength = (presetId == 4) ? 0.08 : ((presetId == 2) ? 0.18 : (0.14 + haze * 0.24));
    skyCol += sunTint * miePhase * mieStrength * smoothstep(-0.08, 0.08, y);

    if (presetId != 4) {
        float sunDisc = smoothstep(0.9991, 0.99965, mu) * smoothstep(-0.02, 0.03, y);
        skyCol += sunTint * sunDisc * 4.8;
    }

    // Sunlit 4-octave cumulus + cirrus clouds modulated by uCloudDensity
    float cloudDens = (presetId == 4) ? max(uCloudDensity, 0.72) : clamp(uCloudDensity, 0.0, 1.0);
    if (y > 0.015 && cloudDens > 0.01) {
        vec4 clouds = sampleSunlitClouds(dir, sunDir, cloudDens, rayleighHorizon, rayleighZenith, sunTint);
        skyCol = mix(skyCol, clouds.rgb, clouds.a);
    }

    // Lower hemisphere ground bounce
    if (y < 0.0) {
        vec3 gCol = (presetId == 2) ? vec3(0.03, 0.04, 0.08) : vec3(0.12, 0.10, 0.08);
        skyCol = mix(rayleighHorizon * 0.62, gCol, smoothstep(0.0, 0.45, -y));
    }
    return max(skyCol, vec3(0.0));
}

void main() {
    vec2 ndc = vUv * 2.0 - 1.0;
    vec3 rayDir = normalize(
        uCamForward +
        uCamRight * (ndc.x * max(uAspect, 0.35) * max(uTanHalfFov, 0.12)) +
        uCamUp * (ndc.y * max(uTanHalfFov, 0.12))
    );

    if (uHasPanorama == 1) {
        float phi = atan(rayDir.z, rayDir.x) + uPanoramaRotRad;
        float theta = acos(clamp(rayDir.y, -1.0, 1.0));
        vec2 eqUv = vec2(fract(phi / 6.2831853 + 0.5), clamp(theta / 3.14159265, 0.001, 0.999));
        vec3 panoSrgb = texture(uPanoramaTex, eqUv).rgb;
        vec3 panoLin = pow(max(panoSrgb, vec3(0.0)), vec3(2.2)) * clamp(uPanoramaExposure, 0.1, 4.0);
        vec3 panoOut = pow(skyApplyToneMap(panoLin, uHdriToneMap), vec3(1.0 / 2.2));
        float ignPano = fract(52.9829189 * fract(dot(gl_FragCoord.xy, vec2(0.06711056, 0.00583715))));
        fragColor = vec4(clamp(panoOut + vec3((ignPano - 0.5) * (0.75 / 255.0)), 0.0, 1.0), 1.0);
        return;
    }

    if (uHdriParams.x > 0.5) {
        int presetId = int(uHdriParams.y + 0.5);
        vec3 sunDir = normalize(uHdriSunAndTone.xyz);
        float hdriExp = clamp(uHdriSunAndTone.w, 0.25, 3.0);
        vec3 linSky = evaluatePhysicalHdriSky(rayDir, presetId, sunDir, uHdriParams.z, uHdriParams.w) * hdriExp;
        vec3 mappedSky = skyApplyToneMap(linSky, uHdriToneMap);
        vec3 outSrgb = pow(max(mappedSky, vec3(0.0)), vec3(1.0 / 2.2));
        float ignHdri = fract(52.9829189 * fract(dot(gl_FragCoord.xy, vec2(0.06711056, 0.00583715))));
        fragColor = vec4(clamp(outSrgb + vec3((ignHdri - 0.5) * (0.85 / 255.0)), 0.0, 1.0), 1.0);
        return;
    }

    float sunAmt = clamp(uSunStrength, 0.0, 1.0);
    vec3 col;
    if (uSkyMode == 0) {
        // Clean dark neutral studio cyclorama (zero clouds, zero sun disc, no horizon crease)
        float h = clamp(vUv.y + uHorizonShift, 0.0, 1.0);
        col = mix(uGroundColor, mix(uHorizonColor, uZenithColor, smoothstep(0.32, 0.92, h)), smoothstep(0.02, 0.56, h));
        vec2 centered = (vUv - vec2(0.5, 0.48)) * vec2(max(uAspect, 0.55), 1.0);
        float r2 = dot(centered, centered);
        float studioLift = exp(-r2 * 3.2) * 0.028 - smoothstep(0.18, 0.85, r2) * 0.022;
        col += vec3(studioLift);
    } else {
        // True 3D rayDir.y atmospheric sky dome (eliminates 2D V-crease horizon stripe)
        float y = clamp(rayDir.y, -1.0, 1.0);
        if (y >= 0.0) {
            col = mix(uHorizonColor, uZenithColor, pow(clamp(y, 0.0, 1.0), 0.58));
        } else {
            col = mix(uHorizonColor * 0.82, uGroundColor, smoothstep(0.0, 0.32, -y));
        }

        // Soft atmospheric horizon scatter belt (smooth bell across y = 0, zero hard line)
        float scatterBelt = exp(-abs(y) * 5.2);
        float bandWeight = (uSkyMode == 1) ? 0.22 : ((uSkyMode == 3) ? 0.08 : 0.14);
        col += uSunColor * scatterBelt * bandWeight * sunAmt;

        // 3D sun/moon direction synced from uHdriSunAndTone.xyz with safe fallback
        vec3 rawSunDir = uHdriSunAndTone.xyz;
        vec3 sunDir = (length(rawSunDir) >= 0.1)
            ? normalize(rawSunDir)
            : normalize(vec3(sin(uSunAzimuthShift), max(uSunElevShift, 0.12), -cos(uSunAzimuthShift)));
        float mu = clamp(dot(rayDir, sunDir), -1.0, 1.0);

        if (sunAmt > 0.005) {
            // Crisp 3D stars in upper night sky dome before moon/clouds
            if (uSkyMode == 3 && y > 0.06) {
                vec2 starUv = rayDir.xz / (y + 0.35) * 34.0;
                vec2 sCell = floor(starUv);
                vec2 sFrac = fract(starUv) - vec2(0.5);
                float rnd = skyHash21(sCell);
                if (rnd > 0.968) {
                    vec2 jitter = vec2(skyHash21(sCell + vec2(11.3, 4.1)), skyHash21(sCell + vec2(2.7, 19.8))) - vec2(0.5);
                    float dStar = length(sFrac - jitter * 0.55);
                    float starVis = smoothstep(0.16, 0.02, dStar) * smoothstep(0.06, 0.28, y);
                    float moonClear = smoothstep(0.985, 0.955, mu);
                    col += vec3(0.84, 0.90, 1.0) * starVis * moonClear * (0.45 + 0.55 * fract(rnd * 37.0));
                }
            }

            // Smooth Henyey-Greenstein Mie forward-scattering halo + crisp solar/lunar disc in 3D
            float g = (uSkyMode == 3) ? 0.72 : 0.78;
            float g2 = g * g;
            float miePhase = (1.0 - g2) / max(4.0 * 3.14159265 * pow(max(1.0 + g2 - 2.0 * g * mu, 0.03), 1.5), 0.01);
            float aboveHor = smoothstep(-0.06, 0.08, y);
            if (uSkyMode == 3) {
                float moonHalo = miePhase * 0.14 * aboveHor;
                float moonDisc = smoothstep(0.9986, 0.9993, mu) * smoothstep(-0.02, 0.03, y);
                float crater = 0.88 + 0.12 * skyValueNoise(rayDir.xy * 85.0 + vec2(2.1, 4.7));
                vec3 moonCol = vec3(0.92, 0.95, 1.0) * crater;
                col += uSunColor * moonHalo * sunAmt;
                col = mix(col, moonCol, moonDisc * sunAmt);
            } else {
                float mieStrength = (uSkyMode == 1) ? 0.24 : 0.16;
                float sunDisc = smoothstep(0.9988, 0.9995, mu) * smoothstep(-0.02, 0.03, y);
                vec3 coreCol = (uSkyMode == 1) ? vec3(1.0, 0.93, 0.76) : vec3(1.0, 0.98, 0.93);
                col += uSunColor * miePhase * mieStrength * aboveHor * sunAmt;
                col = mix(col, coreCol, sunDisc * sunAmt);
            }

            // 4-octave sunlit cumulus + cirrus cloud deck in true 3D sky space
            float cloudDens = max(uCloudDensity, 0.28);
            vec4 clouds = sampleSunlitClouds(rayDir, sunDir, cloudDens, uHorizonColor, uZenithColor, uSunColor * 0.85);
            float cloudScale = (uSkyMode == 3) ? 0.35 : 0.88;
            col = mix(col, clamp(clouds.rgb, 0.0, 1.0), clamp(clouds.a * cloudScale * sunAmt, 0.0, 0.92));
        }
    }
    // Sub-LSB Interleaved Gradient Noise dither eliminates 8-bit gradient banding on dark studio backdrops
    float ignNoise = fract(52.9829189 * fract(dot(gl_FragCoord.xy, vec2(0.06711056, 0.00583715))));
    col += vec3((ignNoise - 0.5) * (0.85 / 255.0));
    fragColor = vec4(clamp(col, 0.0, 1.0), 1.0);
}
"""

    /**
     * Blender-standard infinite procedural logarithmic multi-scale (10x decade LOD) 3D Studio Floor Grid shader.
     * Dynamically cross-fades 0.01m / 0.1m / 1m / 10m / 100m grids with 10x10 low-opacity sub-grids inside
     * every major square, derivative anti-aliasing (fwidth), per-pixel Nyquist moire suppression, full-length
     * X/Z world origin axes, translucent under-grid 3D depth veil, and soft directional floor shadows.
     */
    const val INFINITE_GRID_VERTEX_SHADER = """#version 300 es
precision highp float;

layout(location = 0) in vec2 aPlaneXZ;

uniform vec2 uSnapOriginXZ;
uniform float uPlaneExtent;
uniform mat4 uViewProj;
uniform mat4 uLightSpaceMatrix;

out vec3 vWorldPos;
out vec4 vLightSpacePos;

void main() {
    float ext = max(uPlaneExtent, 48.0);
    vec3 worldPos = vec3(aPlaneXZ.x * ext + uSnapOriginXZ.x, 0.0, aPlaneXZ.y * ext + uSnapOriginXZ.y);
    vWorldPos = worldPos;
    vLightSpacePos = uLightSpaceMatrix * vec4(worldPos, 1.0);
    gl_Position = uViewProj * vec4(worldPos, 1.0);
}
"""

    const val INFINITE_GRID_FRAGMENT_SHADER = """#version 300 es
precision highp float;

in vec3 vWorldPos;
in vec4 vLightSpacePos;

uniform vec3 uCameraPos;
uniform float uGridScaleDist;
uniform float uPlaneExtent;
uniform vec4 uGridLodCells;    // (invCellSub, invCellMid, invCellMajor, lodFrac)
uniform vec4 uGridLodWeights;  // (wSub, wMid, wMajor, unused)
uniform vec3 uBgColor;
uniform int uHasShadowMap;
uniform sampler2D uShadowMap;
uniform float uShadowTexelSize;
uniform int uSoftShadows;
uniform float uShadowSoftness;
uniform int uGroundMode;       // 0 = Studio Grid, 1 = Village Sunset Earth, 2 = Daylight Meadow, 3 = Night Turf, 4 = Ocean Sand/Ground
uniform int uShowGridLines;    // 1 = Show studio grid lines, 0 = Ground/Shadow-catcher only
uniform int uFogEnabled;
uniform vec3 uFogColor;        // Linear RGB horizon fog color
uniform vec3 uSunColor;        // Linear RGB sun/moon light color
uniform vec3 uShadowLightDir;  // Direction toward primary light
uniform float uHeightFogDensity;
uniform float uHeightFogHeight;
uniform vec3 uHeightFogColor;  // Linear RGB ground height fog color

out vec4 fragColor;

float hash21(vec2 p) {
    p = fract(p * vec2(123.34, 456.21));
    p += dot(p, p + 45.32);
    return fract(p.x * p.y);
}

float valueNoise2D(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    vec2 u = f * f * (3.0 - 2.0 * f);
    float a = hash21(i);
    float b = hash21(i + vec2(1.0, 0.0));
    float c = hash21(i + vec2(0.0, 1.0));
    float d = hash21(i + vec2(1.0, 1.0));
    return mix(mix(a, b, u.x), mix(c, d, u.x), u.y);
}

vec3 acesGroundToneMap(vec3 x) {
    return clamp((x * (2.51 * x + 0.03)) / (x * (2.43 * x + 0.59) + 0.14), 0.0, 1.0);
}

// Per-axis anisotropic derivative anti-aliased grid mask with independent X/Z Nyquist moire suppression
float computeLodGridMask(vec2 xz, float invCellSize, float invLineWidthPx, out float nyquistFade) {
    vec2 coord = xz * invCellSize;
    vec2 deriv = max(fwidth(coord), vec2(0.00015));
    vec2 grid = abs(fract(coord - 0.5) - 0.5) / deriv;
    vec2 lines = 1.0 - clamp(grid * invLineWidthPx, 0.0, 1.0);
    vec2 nyq = 1.0 - smoothstep(0.20, 0.55, deriv);
    nyquistFade = max(nyq.x, nyq.y);
    return max(lines.x * nyq.x, lines.y * nyq.y);
}

const vec2 FLOOR_POISSON_DISK[16] = vec2[16](
    vec2(-0.94201624, -0.39906216), vec2( 0.94558609, -0.76890725),
    vec2(-0.09418410, -0.92938870), vec2( 0.34495938,  0.29387760),
    vec2(-0.91588581,  0.45771432), vec2(-0.81544232, -0.87912464),
    vec2(-0.38277543,  0.27676845), vec2( 0.97484398,  0.75648379),
    vec2( 0.44323325, -0.97511554), vec2( 0.53742981, -0.47373420),
    vec2(-0.26496911, -0.41893023), vec2( 0.79197514,  0.19090188),
    vec2(-0.24188840,  0.99706507), vec2(-0.81409955,  0.91437590),
    vec2( 0.19984126,  0.78641367), vec2( 0.14383161, -0.14100790)
);

// 16-tap Rotated Poisson Soft PCF (with crisp 3x3 fallback when uSoftShadows == 0)
float sampleFloorShadow(vec4 lightSpacePos, float sunNdotL) {
    vec3 proj = lightSpacePos.xyz / max(lightSpacePos.w, 0.0001);
    proj = proj * 0.5 + 0.5;
    if (proj.z > 1.0 || proj.x < 0.0 || proj.x > 1.0 || proj.y < 0.0 || proj.y > 1.0) return 0.0;
    float texel = (uShadowTexelSize > 0.00001) ? uShadowTexelSize : (1.0 / 1024.0);
    float bias = clamp(0.0012 + (1.0 - clamp(sunNdotL, 0.0, 1.0)) * 0.0020, 0.0012, 0.0035);
    float cmp = proj.z - bias;
    float shadow = 0.0;
    if (uSoftShadows == 1) {
        float softness = clamp(uShadowSoftness > 0.001 ? uShadowSoftness : 1.2, 0.2, 3.0);
        float angle = fract(52.9829189 * fract(dot(gl_FragCoord.xy, vec2(0.06711056, 0.00583715)))) * 6.2831853;
        float ca = cos(angle);
        float sa = sin(angle);
        mat2 rot = mat2(ca, -sa, sa, ca);
        float radius = texel * (1.45 * softness);
        for (int i = 0; i < 16; i++) {
            vec2 offset = (rot * FLOOR_POISSON_DISK[i]) * radius;
            float pcfDepth = texture(uShadowMap, proj.xy + offset).r;
            shadow += (cmp > pcfDepth) ? 1.0 : 0.0;
        }
        shadow /= 16.0;
    } else {
        vec2 stepUv = vec2(texel * 1.15);
        for (int x = -1; x <= 1; x++) {
            for (int y = -1; y <= 1; y++) {
                float pcfDepth = texture(uShadowMap, proj.xy + vec2(float(x), float(y)) * stepUv).r;
                shadow += (cmp > pcfDepth) ? 1.0 : 0.0;
            }
        }
        shadow /= 9.0;
    }
    vec2 edge = smoothstep(vec2(0.0), vec2(0.05), proj.xy) * smoothstep(vec2(0.0), vec2(0.05), 1.0 - proj.xy);
    return shadow * edge.x * edge.y;
}

void main() {
    vec2 xz = vWorldPos.xz;
    vec3 toCam = uCameraPos - vWorldPos;
    float dist = length(toCam);
    vec3 viewDir = toCam / max(dist, 0.001);
    float horizDist = length(xz - uCameraPos.xz);
    float topSideMask = smoothstep(-0.04, 0.04, viewDir.y);

    // Outdoor Natural Procedural Earth / Grass / Sand Ground with Unmistakable 3x3 PCF Soft Shadows & Horizon Fog
    if (uGroundMode != 0) {
        if (topSideMask <= 0.002) {
            fragColor = vec4(0.0);
            return;
        }
        float maxGroundDist = min(max(uPlaneExtent * 0.90, 42.0), 68.0);
        float edgeAlpha = 1.0 - smoothstep(maxGroundDist * 0.72, maxGroundDist, horizDist);
        if (edgeAlpha <= 0.002) {
            fragColor = vec4(0.0);
            return;
        }

        // Cheap 3-octave world-space procedural earth & grass micro-variation (zero texture fetches)
        float nMacro = valueNoise2D(xz * 0.16);
        float nMid   = valueNoise2D(xz * 0.62 + vec2(17.3, 9.1));
        float nMicro = valueNoise2D(xz * 2.85 + vec2(4.7, 31.4));
        float patchMix = clamp(nMacro * 0.58 + nMid * 0.30 + nMicro * 0.12, 0.0, 1.0);
        float grain = (nMicro - 0.5) * 0.10;

        // Preset-calibrated natural linear earth/meadow palettes + cinematic shadow tint
        vec3 baseEarth;
        vec3 lushGrass;
        vec3 ambFill;
        vec3 shadowHue;
        if (uGroundMode == 1) {
            // VILLAGE_SUNSET: warm earthy Indian village soil + sunlit dry olive grass + warm umber-violet cast shadows
            baseEarth = vec3(0.18, 0.125, 0.072);
            lushGrass = vec3(0.12, 0.155, 0.058);
            ambFill   = vec3(0.22, 0.16, 0.14);
            shadowHue = vec3(0.62, 0.52, 0.76);
        } else if (uGroundMode == 2) {
            // BRIGHT_DAYLIGHT: vibrant natural green meadow + warm path soil + cool sky-indigo cast shadows
            baseEarth = vec3(0.18, 0.14, 0.085);
            lushGrass = vec3(0.09, 0.195, 0.055);
            ambFill   = vec3(0.22, 0.26, 0.31);
            shadowHue = vec3(0.58, 0.68, 0.92);
        } else if (uGroundMode == 3) {
            // NIGHT_MOON: cool moonlit village turf & dark slate earth + deep midnight cast shadows
            baseEarth = vec3(0.036, 0.046, 0.068);
            lushGrass = vec3(0.028, 0.058, 0.050);
            ambFill   = vec3(0.06, 0.09, 0.15);
            shadowHue = vec3(0.48, 0.56, 0.84);
        } else {
            // OCEAN_HORIZON: coastal warm sand & dry dune grass + cool coastal cast shadows
            baseEarth = vec3(0.25, 0.20, 0.135);
            lushGrass = vec3(0.155, 0.18, 0.108);
            ambFill   = vec3(0.21, 0.25, 0.31);
            shadowHue = vec3(0.60, 0.68, 0.90);
        }

        vec3 groundAlbedo = mix(baseEarth, lushGrass, smoothstep(0.28, 0.74, patchMix));
        groundAlbedo *= (1.0 + grain);

        vec3 sunDir = normalize(uShadowLightDir);
        float sunNdotL = clamp(sunDir.y, 0.18, 1.0);
        float floorShadow = (uHasShadowMap != 0) ? sampleFloorShadow(vLightSpacePos, sunNdotL) : 0.0;

        // Crisp, unmistakable ~55% ground shadow darkening with warm-umber / cool-violet cinematic tint
        float sunDarken = 1.0 - floorShadow * 0.86;
        float sunElevationBoost = clamp(sunNdotL * 1.25 + 0.32, 0.42, 1.08);
        vec3 sunLight = max(uSunColor, vec3(0.38)) * (1.38 * sunElevationBoost * sunDarken);
        vec3 shadowTint = mix(vec3(1.0), shadowHue, floorShadow * 0.72);
        float ambDarken = 1.0 - floorShadow * 0.44;
        vec3 linearGround = groundAlbedo * (ambFill * shadowTint * ambDarken + sunLight);
        // Apply overall grounded cast-shadow contrast floor (~0.55 shadow darkening) so silhouettes pop cleanly after ACES
        linearGround *= mix(vec3(1.0), shadowHue * 0.56, floorShadow * 0.55);

        // Smooth atmospheric horizon fog + ground-hugging height mist
        if (uFogEnabled != 0) {
            float fogT = smoothstep(18.0, maxGroundDist * 0.88, horizDist);
            float fogFactor = clamp(fogT * fogT * 0.92, 0.0, 0.96);
            linearGround = mix(linearGround, uFogColor, fogFactor);
        }
        if (uHeightFogDensity > 0.005) {
            float hfDist = 1.0 - exp(-max(horizDist - 1.5, 0.0) * 0.055);
            float hfFactor = clamp(hfDist * uHeightFogDensity * 0.85, 0.0, 0.88);
            linearGround = mix(linearGround, uHeightFogColor, hfFactor);
        }

        vec3 mapped = acesGroundToneMap(linearGround);
        vec3 srgbGround = pow(max(mapped, vec3(0.0)), vec3(1.0 / 2.2));
        fragColor = vec4(srgbGround, edgeAlpha * topSideMask);
        return;
    }

    // Studio Mode: Scale-aware Blender horizon dissolve + crisp 3x3 PCF shadow receiver
    float refDist = max(uGridScaleDist, 2.2);
    float maxFadeDist = max(uPlaneExtent * 0.88, 36.0);
    float fadeEnd = min(refDist * 5.6, maxFadeDist);
    float fadeStart = min(refDist * 1.75, fadeEnd * 0.42);
    float radialFade = 1.0 - smoothstep(fadeStart, fadeEnd, horizDist);
    if (radialFade <= 0.002) {
        fragColor = vec4(0.0);
        return;
    }

    float grazingFade = smoothstep(0.014, 0.13, abs(viewDir.y));
    float masterFade = radialFade * grazingFade;

    vec3 lineCol = vec3(0.44, 0.44, 0.46);
    float lineAlpha = 0.0;

    if (uShowGridLines != 0) {
        float invCellSub = uGridLodCells.x;
        float invCellMid = uGridLodCells.y;
        float invCellMajor = uGridLodCells.z;
        float lodFrac = uGridLodCells.w;
        float wSub = uGridLodWeights.x;
        float wMid = uGridLodWeights.y;
        float wMajor = uGridLodWeights.z;
        if (invCellMid <= 0.0) {
            float logScale = log(max(uGridScaleDist * 0.175, 0.0005)) / log(10.0);
            float lodFloor = floor(logScale);
            lodFrac = fract(logScale);
            invCellSub = 1.0 / pow(10.0, lodFloor - 1.0);
            invCellMid = 1.0 / pow(10.0, lodFloor);
            invCellMajor = 1.0 / pow(10.0, lodFloor + 1.0);
            wSub = 0.13 * (1.0 - smoothstep(0.0, 0.90, lodFrac));
            wMid = mix(0.36, 0.13, smoothstep(0.05, 0.95, lodFrac));
            wMajor = 0.36;
        }

        float nyqSub = 0.0, nyqMid = 0.0, nyqMajor = 0.0;
        float minorLine = (wSub > 0.005) ? computeLodGridMask(xz, invCellSub, 1.1363636, nyqSub) : 0.0;
        float midLine   = computeLodGridMask(xz, invCellMid,   0.9615385, nyqMid);
        float majorLine = computeLodGridMask(xz, invCellMajor, 0.8474576, nyqMajor);

        float aSub   = minorLine * wSub   * masterFade;
        float aMid   = midLine   * wMid   * masterFade;
        float aMajor = majorLine * wMajor * masterFade;

        float gridAlpha = max(max(aSub, aMid), aMajor);
        vec3 subCol   = vec3(0.40, 0.40, 0.42);
        vec3 majorCol = vec3(0.48, 0.48, 0.50);
        float majorMix = clamp(max(aMajor, aMid * (1.0 - lodFrac)) / max(gridAlpha, 0.001), 0.0, 1.0);
        lineCol = mix(subCol, majorCol, majorMix);
        lineAlpha = gridAlpha;

        vec2 fw = max(fwidth(xz), vec2(0.0002));
        float axisGrazing = smoothstep(0.025, 0.14, abs(viewDir.y));
        float xAxisMask = (1.0 - clamp(abs(xz.y) / (fw.y * 1.35), 0.0, 1.0)) * axisGrazing;
        float zAxisMask = (1.0 - clamp(abs(xz.x) / (fw.x * 1.35), 0.0, 1.0)) * axisGrazing;
        float axisMask = max(xAxisMask, zAxisMask);
        if (axisMask > 0.01) {
            vec3 xAxisCol = vec3(0.82, 0.28, 0.30);
            vec3 zAxisCol = vec3(0.28, 0.48, 0.86);
            vec3 blendedAxisCol = (xAxisCol * xAxisMask + zAxisCol * zAxisMask) / max(xAxisMask + zAxisMask, 0.001);
            float aAxis = axisMask * 0.56 * radialFade;
            lineCol = mix(lineCol, blendedAxisCol, clamp(aAxis / max(max(lineAlpha, aAxis), 0.001), 0.0, 1.0));
            lineAlpha = max(lineAlpha, aAxis);
        }
    }

    float floorVeilAlpha = ((uShowGridLines != 0) ? 0.24 : 0.10) * masterFade;

    float floorShadow = 0.0;
    if (uHasShadowMap != 0 && topSideMask > 0.01 && radialFade > 0.01) {
        float studioSunNdotL = clamp(normalize(uShadowLightDir).y, 0.18, 1.0);
        floorShadow = sampleFloorShadow(vLightSpacePos, studioSunNdotL) * 0.56 * radialFade * topSideMask;
    }

    float baseAlpha = max(floorVeilAlpha, floorShadow);
    float outAlpha = clamp(max(lineAlpha, baseAlpha), 0.0, 1.0);
    if (outAlpha < 0.004) {
        fragColor = vec4(0.0);
        return;
    }
    vec3 shadowCol = uBgColor * 0.18;
    vec3 baseCol = mix(uBgColor, shadowCol, clamp(floorShadow / max(baseAlpha, 0.001), 0.0, 1.0));
    vec3 finalCol = mix(baseCol, lineCol, clamp(lineAlpha / max(outAlpha, 0.001), 0.0, 1.0));
    fragColor = vec4(finalCol, outAlpha);
}
"""

    /**
     * Crisp, uniform screen-pixel silhouette selection outline shader (supports 4-bone skinning).
     * Uses position-averaged smooth normals (attribute 6) extruded in clip space so sharp-edged
     * cubes, cylinders, 3D text, and animated rigged characters get a seamless, watertight glowing
     * orange contour with zero corner splits at any zoom level.
     */
    const val OUTLINE_VERTEX_SHADER = """#version 300 es
precision highp float;

layout(location = 0) in vec3 aPosition;
layout(location = 3) in vec4 aJointIndices;
layout(location = 4) in vec4 aJointWeights;
layout(location = 6) in vec3 aSmoothNormal;

uniform mat4 uModel;
uniform mat3 uNormalMatrix;
uniform mat4 uView;
uniform mat4 uProjection;
uniform int uUseSkinning;
layout(std140) uniform BonePalette {
    mat4 uBoneMatrices[128];
};
uniform vec2 uViewportSize;
uniform float uOutlinePx;

void main() {
    vec4 localPos = vec4(aPosition, 1.0);
    vec3 localNorm = aSmoothNormal;
    if (uUseSkinning == 1) {
        ivec4 jIdx = ivec4(aJointIndices);
        float wSum = aJointWeights.x + aJointWeights.y + aJointWeights.z + aJointWeights.w;
        mat4 skinMat;
        if (wSum > 0.0001) {
            vec4 w = aJointWeights / wSum;
            skinMat =
                w.x * uBoneMatrices[clamp(jIdx.x, 0, 127)] +
                w.y * uBoneMatrices[clamp(jIdx.y, 0, 127)] +
                w.z * uBoneMatrices[clamp(jIdx.z, 0, 127)] +
                w.w * uBoneMatrices[clamp(jIdx.w, 0, 127)];
        } else {
            skinMat = uBoneMatrices[clamp(jIdx.x, 0, 127)];
        }
        localPos = skinMat * localPos;
        vec3 sn = mat3(skinMat) * localNorm;
        float sl = length(sn);
        localNorm = (sl > 0.0001) ? (sn / sl) : localNorm;
    } else if (uUseSkinning == 2) {
        ivec4 jIdx = clamp(ivec4(aJointIndices), ivec4(0), ivec4(127));
        vec4 w = aJointWeights;
        float wSum = w.x + w.y + w.z + w.w;
        w = (wSum > 0.0001) ? (w / wSum) : vec4(1.0, 0.0, 0.0, 0.0);
        vec4 r0 = uBoneMatrices[jIdx.x][0]; vec4 d0 = uBoneMatrices[jIdx.x][1];
        vec4 r1 = uBoneMatrices[jIdx.y][0]; vec4 d1 = uBoneMatrices[jIdx.y][1];
        vec4 r2 = uBoneMatrices[jIdx.z][0]; vec4 d2 = uBoneMatrices[jIdx.z][1];
        vec4 r3 = uBoneMatrices[jIdx.w][0]; vec4 d3 = uBoneMatrices[jIdx.w][1];
        if (dot(r0, r1) < 0.0) { r1 = -r1; d1 = -d1; }
        if (dot(r0, r2) < 0.0) { r2 = -r2; d2 = -d2; }
        if (dot(r0, r3) < 0.0) { r3 = -r3; d3 = -d3; }
        vec4 br = r0 * w.x + r1 * w.y + r2 * w.z + r3 * w.w;
        vec4 bd = d0 * w.x + d1 * w.y + d2 * w.z + d3 * w.w;
        float rLen = max(length(br), 0.0001);
        vec4 qr = br / rLen;
        vec4 qd = bd / rLen;
        vec3 p = localPos.xyz;
        vec3 pRot = p + 2.0 * cross(qr.xyz, cross(qr.xyz, p) + qr.w * p);
        vec3 pTr = 2.0 * (qr.w * qd.xyz - qd.w * qr.xyz + cross(qr.xyz, qd.xyz));
        localPos = vec4(pRot + pTr, 1.0);
        vec3 nRot = localNorm + 2.0 * cross(qr.xyz, cross(qr.xyz, localNorm) + qr.w * localNorm);
        float nl = length(nRot);
        localNorm = (nl > 0.0001) ? (nRot / nl) : localNorm;
    }
    vec4 worldPos = uModel * localPos;
    vec3 worldNorm = normalize(uNormalMatrix * localNorm);
    vec4 clipPos = uProjection * uView * worldPos;
    vec3 viewNorm = mat3(uView) * worldNorm;
    vec2 clipNorm = (uProjection * vec4(viewNorm, 0.0)).xy;
    float cnLen = length(clipNorm);
    vec2 dir = (cnLen > 0.0001) ? (clipNorm / cnLen) : vec2(0.0, 1.0);
    vec2 pxToNdc = 2.0 / max(uViewportSize, vec2(1.0));
    clipPos.xy += dir * uOutlinePx * pxToNdc * max(clipPos.w, 0.001);
    clipPos.z += 0.00035 * max(clipPos.w, 0.001);
    gl_Position = clipPos;
}
"""

    const val OUTLINE_FRAGMENT_SHADER = """#version 300 es
precision highp float;

uniform vec4 uOutlineColor;
out vec4 fragColor;

void main() {
    fragColor = uOutlineColor;
}
"""

    /**
     * Lightweight directional shadow-map depth pass supporting 4-bone skeletal skinning so
     * animated characters and props cast grounded real-time shadows onto the floor.
     */
    const val SHADOW_VERTEX_SHADER = """#version 300 es
precision highp float;

layout(location = 0) in vec3 aPosition;
layout(location = 3) in vec4 aJointIndices;
layout(location = 4) in vec4 aJointWeights;

uniform mat4 uModel;
uniform mat4 uLightSpaceMatrix;
uniform int uUseSkinning;
layout(std140) uniform BonePalette {
    mat4 uBoneMatrices[128];
};

void main() {
    vec4 localPos = vec4(aPosition, 1.0);
    if (uUseSkinning == 1) {
        ivec4 jIdx = ivec4(aJointIndices);
        float wSum = aJointWeights.x + aJointWeights.y + aJointWeights.z + aJointWeights.w;
        mat4 skinMat;
        if (wSum > 0.0001) {
            vec4 w = aJointWeights / wSum;
            skinMat =
                w.x * uBoneMatrices[clamp(jIdx.x, 0, 127)] +
                w.y * uBoneMatrices[clamp(jIdx.y, 0, 127)] +
                w.z * uBoneMatrices[clamp(jIdx.z, 0, 127)] +
                w.w * uBoneMatrices[clamp(jIdx.w, 0, 127)];
        } else {
            skinMat = uBoneMatrices[clamp(jIdx.x, 0, 127)];
        }
        localPos = skinMat * localPos;
    } else if (uUseSkinning == 2) {
        ivec4 jIdx = clamp(ivec4(aJointIndices), ivec4(0), ivec4(127));
        vec4 w = aJointWeights;
        float wSum = w.x + w.y + w.z + w.w;
        w = (wSum > 0.0001) ? (w / wSum) : vec4(1.0, 0.0, 0.0, 0.0);
        vec4 r0 = uBoneMatrices[jIdx.x][0]; vec4 d0 = uBoneMatrices[jIdx.x][1];
        vec4 r1 = uBoneMatrices[jIdx.y][0]; vec4 d1 = uBoneMatrices[jIdx.y][1];
        vec4 r2 = uBoneMatrices[jIdx.z][0]; vec4 d2 = uBoneMatrices[jIdx.z][1];
        vec4 r3 = uBoneMatrices[jIdx.w][0]; vec4 d3 = uBoneMatrices[jIdx.w][1];
        if (dot(r0, r1) < 0.0) { r1 = -r1; d1 = -d1; }
        if (dot(r0, r2) < 0.0) { r2 = -r2; d2 = -d2; }
        if (dot(r0, r3) < 0.0) { r3 = -r3; d3 = -d3; }
        vec4 br = r0 * w.x + r1 * w.y + r2 * w.z + r3 * w.w;
        vec4 bd = d0 * w.x + d1 * w.y + d2 * w.z + d3 * w.w;
        float rLen = max(length(br), 0.0001);
        vec4 qr = br / rLen;
        vec4 qd = bd / rLen;
        vec3 p = localPos.xyz;
        vec3 pRot = p + 2.0 * cross(qr.xyz, cross(qr.xyz, p) + qr.w * p);
        vec3 pTr = 2.0 * (qr.w * qd.xyz - qd.w * qr.xyz + cross(qr.xyz, qd.xyz));
        localPos = vec4(pRot + pTr, 1.0);
    }
    gl_Position = uLightSpaceMatrix * uModel * localPos;
}
"""

    const val SHADOW_FRAGMENT_SHADER = """#version 300 es
precision highp float;

void main() {
    // Depth written automatically to shadow FBO depth attachment
}
"""

    /**
     * Hardware-instanced directional shadow map depth pass for static non-skinned props.
     * Per-instance 4x4 column-major model matrix is bound on attribute locations 7..10 with divisor 1.
     */
    const val INSTANCED_SHADOW_VERTEX_SHADER = """#version 300 es
precision highp float;

layout(location = 0) in vec3 aPosition;
layout(location = 7) in vec4 aInstCol0;
layout(location = 8) in vec4 aInstCol1;
layout(location = 9) in vec4 aInstCol2;
layout(location = 10) in vec4 aInstCol3;

uniform mat4 uLightSpaceMatrix;

void main() {
    mat4 instModel = mat4(aInstCol0, aInstCol1, aInstCol2, aInstCol3);
    gl_Position = uLightSpaceMatrix * instModel * vec4(aPosition, 1.0);
}
"""

    const val MESH_VERTEX_SHADER = """#version 300 es
precision highp float;

layout(location = 0) in vec3 aPosition;
layout(location = 1) in vec3 aNormal;
layout(location = 2) in vec2 aTexCoord;
layout(location = 3) in vec4 aJointIndices;
layout(location = 4) in vec4 aJointWeights;
layout(location = 5) in vec3 aColor;

uniform mat4 uModel;
uniform mat3 uNormalMatrix;
uniform mat4 uView;
uniform mat4 uProjection;
uniform mat4 uLightSpaceMatrix;
uniform int uUseSkinning;
uniform int uWeightHeatmapBone;
uniform vec4 uFoliageWind; // x=timeSec, y=windStrength, z=windFreq, w=foliageMode(0=off,1=grass,2=canopy)
layout(std140) uniform BonePalette {
    mat4 uBoneMatrices[128];
};

out vec3 vWorldPos;
out vec3 vWorldNormal;
out vec2 vTexCoord;
out vec3 vVertexColor;
out float vLocalHeight;
out vec4 vLightSpacePos;
out float vWeightHeatmap;

void main() {
    vec4 localPos = vec4(aPosition, 1.0);
    vec3 localNorm = aNormal;

    if (uUseSkinning == 1) {
        ivec4 jIdx = ivec4(aJointIndices);
        float wSum = aJointWeights.x + aJointWeights.y + aJointWeights.z + aJointWeights.w;
        mat4 skinMat;
        if (wSum > 0.0001) {
            vec4 w = aJointWeights / wSum;
            skinMat =
                w.x * uBoneMatrices[clamp(jIdx.x, 0, 127)] +
                w.y * uBoneMatrices[clamp(jIdx.y, 0, 127)] +
                w.z * uBoneMatrices[clamp(jIdx.z, 0, 127)] +
                w.w * uBoneMatrices[clamp(jIdx.w, 0, 127)];
        } else {
            skinMat = uBoneMatrices[clamp(jIdx.x, 0, 127)];
        }
        localPos = skinMat * localPos;
        vec3 skinnedN = mat3(skinMat) * localNorm;
        float sLen = length(skinnedN);
        localNorm = (sLen > 0.0001) ? (skinnedN / sLen) : localNorm;
    } else if (uUseSkinning == 2) {
        ivec4 jIdx = clamp(ivec4(aJointIndices), ivec4(0), ivec4(127));
        vec4 w = aJointWeights;
        float wSum = w.x + w.y + w.z + w.w;
        w = (wSum > 0.0001) ? (w / wSum) : vec4(1.0, 0.0, 0.0, 0.0);
        vec4 r0 = uBoneMatrices[jIdx.x][0]; vec4 d0 = uBoneMatrices[jIdx.x][1];
        vec4 r1 = uBoneMatrices[jIdx.y][0]; vec4 d1 = uBoneMatrices[jIdx.y][1];
        vec4 r2 = uBoneMatrices[jIdx.z][0]; vec4 d2 = uBoneMatrices[jIdx.z][1];
        vec4 r3 = uBoneMatrices[jIdx.w][0]; vec4 d3 = uBoneMatrices[jIdx.w][1];
        if (dot(r0, r1) < 0.0) { r1 = -r1; d1 = -d1; }
        if (dot(r0, r2) < 0.0) { r2 = -r2; d2 = -d2; }
        if (dot(r0, r3) < 0.0) { r3 = -r3; d3 = -d3; }
        vec4 br = r0 * w.x + r1 * w.y + r2 * w.z + r3 * w.w;
        vec4 bd = d0 * w.x + d1 * w.y + d2 * w.z + d3 * w.w;
        float rLen = max(length(br), 0.0001);
        vec4 qr = br / rLen;
        vec4 qd = bd / rLen;
        vec3 p = localPos.xyz;
        vec3 pRot = p + 2.0 * cross(qr.xyz, cross(qr.xyz, p) + qr.w * p);
        vec3 pTr = 2.0 * (qr.w * qd.xyz - qd.w * qr.xyz + cross(qr.xyz, qd.xyz));
        localPos = vec4(pRot + pTr, 1.0);
        vec3 nRot = localNorm + 2.0 * cross(qr.xyz, cross(qr.xyz, localNorm) + qr.w * localNorm);
        float sLen = length(nRot);
        localNorm = (sLen > 0.0001) ? (nRot / sLen) : localNorm;
    }

    if (uWeightHeatmapBone >= 0) {
        ivec4 jIdxHeat = ivec4(aJointIndices + vec4(0.5));
        float hw = 0.0;
        if (jIdxHeat.x == uWeightHeatmapBone) hw += aJointWeights.x;
        if (jIdxHeat.y == uWeightHeatmapBone) hw += aJointWeights.y;
        if (jIdxHeat.z == uWeightHeatmapBone) hw += aJointWeights.z;
        if (jIdxHeat.w == uWeightHeatmapBone) hw += aJointWeights.w;
        vWeightHeatmap = clamp(hw, 0.0, 1.0);
    } else {
        vWeightHeatmap = -1.0;
    }

    vec4 worldPos = uModel * localPos;
    if (uFoliageWind.y > 0.001) {
        float localY = max(localPos.y, 0.0);
        float hWeight = (uFoliageWind.w < 1.5)
            ? clamp(localY * localY, 0.0, 2.2)
            : smoothstep(0.15, 1.45, localY + 0.35);
        float gustPhase = uFoliageWind.x * uFoliageWind.z + worldPos.x * 0.72 + worldPos.z * 0.58;
        float gust = sin(gustPhase) + 0.42 * sin(gustPhase * 1.93 + 1.15);
        float sway = gust * uFoliageWind.y * hWeight;
        worldPos.x += sway;
        worldPos.z += sway * 0.45;
    }
    vWorldPos = worldPos.xyz;
    vec3 nWorld = uNormalMatrix * localNorm;
    float nLen = length(nWorld);
    vWorldNormal = (nLen > 0.0001) ? (nWorld / nLen) : vec3(0.0, 1.0, 0.0);
    vTexCoord = aTexCoord;
    vVertexColor = aColor;
    vLocalHeight = localPos.y;
    vLightSpacePos = uLightSpaceMatrix * worldPos;
    gl_Position = uProjection * uView * worldPos;
}
"""

    /**
     * Hardware-instanced PBR/Toon/Solid vertex shader for static non-skinned opaque meshes.
     * Reuses MESH_FRAGMENT_SHADER with identical varyings and per-instance inverse-transpose normals.
     */
    const val INSTANCED_MESH_VERTEX_SHADER = """#version 300 es
precision highp float;

layout(location = 0) in vec3 aPosition;
layout(location = 1) in vec3 aNormal;
layout(location = 2) in vec2 aTexCoord;
layout(location = 5) in vec3 aColor;
layout(location = 7) in vec4 aInstCol0;
layout(location = 8) in vec4 aInstCol1;
layout(location = 9) in vec4 aInstCol2;
layout(location = 10) in vec4 aInstCol3;

uniform mat4 uView;
uniform mat4 uProjection;
uniform mat4 uLightSpaceMatrix;
uniform vec4 uFoliageWind; // x=timeSec, y=windStrength, z=windFreq, w=foliageMode(0=off,1=grass,2=canopy)

out vec3 vWorldPos;
out vec3 vWorldNormal;
out vec2 vTexCoord;
out vec3 vVertexColor;
out float vLocalHeight;
out vec4 vLightSpacePos;
out float vWeightHeatmap;

void main() {
    mat4 instModel = mat4(aInstCol0, aInstCol1, aInstCol2, aInstCol3);
    vec4 localPos = vec4(aPosition, 1.0);
    vec4 worldPos = instModel * localPos;
    if (uFoliageWind.y > 0.001) {
        float localY = max(localPos.y, 0.0);
        float hWeight = (uFoliageWind.w < 1.5)
            ? clamp(localY * localY, 0.0, 2.2)
            : smoothstep(0.15, 1.45, localY + 0.35);
        float gustPhase = uFoliageWind.x * uFoliageWind.z + worldPos.x * 0.72 + worldPos.z * 0.58;
        float gust = sin(gustPhase) + 0.42 * sin(gustPhase * 1.93 + 1.15);
        float sway = gust * uFoliageWind.y * hWeight;
        worldPos.x += sway;
        worldPos.z += sway * 0.45;
    }
    vWorldPos = worldPos.xyz;

    mat3 m3 = mat3(instModel);
    float det = determinant(m3);
    mat3 normalMat = (abs(det) > 1e-6) ? transpose(inverse(m3)) : m3;
    vec3 nWorld = normalMat * aNormal;
    float nLen = length(nWorld);
    vWorldNormal = (nLen > 0.0001) ? (nWorld / nLen) : vec3(0.0, 1.0, 0.0);

    vTexCoord = aTexCoord;
    vVertexColor = aColor;
    vLocalHeight = localPos.y;
    vLightSpacePos = uLightSpaceMatrix * worldPos;
    vWeightHeatmap = -1.0;
    gl_Position = uProjection * uView * worldPos;
}
"""

    const val MESH_FRAGMENT_SHADER = """#version 300 es
precision highp float;

in vec3 vWorldPos;
in vec3 vWorldNormal;
in vec2 vTexCoord;
in vec3 vVertexColor;
in float vLocalHeight;
in vec4 vLightSpacePos;
in float vWeightHeatmap;

uniform vec3 uCameraPos;
uniform vec3 uBaseColor;
uniform float uRoughness;
uniform float uMetallic;
uniform float uOpacity;
uniform float uSubsurface;
uniform vec3 uEmissionColor;
uniform float uEmissionStrength;
uniform float uUvScale;
uniform float uNormalStrength;

uniform int uHasTexture;
uniform sampler2D uTexture;
uniform int uHasMetallicMap;
uniform sampler2D uMetallicMap;
uniform int uHasRoughnessMap;
uniform sampler2D uRoughnessMap;
uniform int uHasNormalMap;
uniform sampler2D uNormalMap;
uniform int uHasReflectionMap;
uniform sampler2D uReflectionMap;

// Stage 3: Flipbook Animated Textures, Emissive Glow Mask & Hard Alpha-Cutout Foliage/Clouds
uniform vec4 uFlipbookUvRect;       // (uOffset, vOffset, uScale, vScale)
uniform int uHasEmissiveMask;
uniform sampler2D uEmissiveMaskTex;
uniform float uEmissiveIntensity;
uniform int uAlphaCutoutEnabled;
uniform float uAlphaCutoff;

uniform int uHasShadowMap;
uniform sampler2D uShadowMap;
uniform vec3 uShadowLightDir; // Direction from surface toward primary shadow-casting light
uniform float uShadowTexelSize; // 1.0 / shadowMapResolution (1024 live, 2048/4096 export)
uniform int uSoftShadows;       // 1 = 16-tap rotated Poisson Soft PCF (Viewport == Export parity)
uniform float uShadowSoftness;  // 0.2..3.0 Poisson radius multiplier
uniform int uHighQualityExport; // 0 = live viewport, 1 = pro export (16-tap Poisson shadows, specular AA, sharp LOD)
uniform float uTextureLodBias;  // 0.0 live, -0.40 export for razor-sharp texture detail

uniform int uShadingMode; // 0 = Solid Clay, 1 = PBR Material, 2 = Wireframe, 3 = Toon
uniform int uUnlit;       // 1 = Unlit material / VFX plane / Horizon hills
uniform int uIsSelected;  // 0 = none, 1 = object selected rim, 2 = modeling edit-mode orange glow
uniform int uUseVertexColors;
uniform vec3 uGhostColor;
uniform float uGhostAlpha;

// Media / 3D VFX Plane chroma-key & emissive boost
uniform int uChromaKeyMode;    // 0 = NONE, 1 = BLACK, 2 = GREEN
uniform float uChromaThreshold;
uniform float uEmissiveBoost;

// Sky Environment: Atmospheric Horizon Fog, Procedural IBL & Warm Sunset Rim
uniform int uFogEnabled;
uniform float uFogDistance;
uniform float uFogOpacity;
uniform vec3 uFogColor;          // Linear RGB
uniform float uExposure;
uniform vec3 uSkyZenithLinear;
uniform vec3 uSkyGroundLinear;
uniform vec3 uRimWarmColor;      // Linear RGB
uniform float uRimWarmStrength;
uniform float uWetness;          // 0..1 surface wetness / rain puddles
uniform int uObjectLightMask;    // Bitmask: 1=Scene, 2=Sky/Backdrop, 3=All
uniform float uHeightFogDensity; // 0..1 vertical height mist density
uniform float uHeightFogHeight;  // Vertical mist falloff height in meters
uniform vec3 uHeightFogColor;    // Linear RGB height mist tint
uniform float uBloomIntensity;   // 0..1 soft highlight & emissive bloom boost (0 = zero overhead)
uniform int uToonSteps;          // 2, 3, or 4 quantized cel-shading bands
uniform float uToonOutlineWidth; // 0..0.06 Fresnel ink silhouette thickness
uniform float uToonRimStrength;  // 0..1 bright anime rim light boost
uniform int uToonSmoothFace;     // 1 = subtle procedural blush/eye-shine warmth (0 MB texture RAM)
uniform int uGradeEnabled;       // 1 = apply Pro Color Grading in live viewport (0 in export post pass & Green Screen)
uniform float uGradeExposure;    // -2..2 EV stops
uniform float uGradeContrast;    // 0.5..1.8
uniform float uGradeSaturation;  // 0..2.0
uniform float uGradeTemperature; // -1..1 warm/cool shift

// Packed Phase 6+ Lookdev Uniforms: Procedural Triplanar PBR (64 Vault mats via 21 families), Skin/Coat/AO & HDRI IBL
uniform vec4 uProcPbrParams;     // x=patternId(0..21), y=scale(0.1..20), z=bumpStrength(0..1.5), w=wear(0..1)
uniform vec4 uProcPbrTint;       // rgb=primary sRGB tint, a=vaultTwoToneMode(0/1)
uniform vec4 uProcPbrSecondary;  // rgb=secondary sRGB color, a=weaveFrequency(0.25..8)
uniform vec4 uSkinCoatParams;    // x=clearcoat(0..1), y=clearcoatRough(0.02..0.8), z=aoStrength(0..1), w=tonemapMode(-1=GS bypass,0=AGX,1=ACES,2=NEUTRAL)
uniform vec4 uSssColorAndFlag;   // rgb=sRGB SSS tint, a=customSssFlag(0/1)
uniform vec4 uHdriIblParams;     // x=hdriEnabled(0/1), y=hdriPresetId(0..5), z=turbidity, w=ozone
uniform vec3 uSkyHorizonLinear;  // Linear RGB horizon radiance for 3-band procedural IBL
// Phase 6A: Glass & Water Fresnel + Specular Refraction Tint uniforms
uniform vec4 uGlassParams;       // x=ior(1.0..2.5), y=reflectionStrength(0..1), z=ripple(0..1), w=enabled(0/1)
uniform vec3 uRefractionTint;    // sRGB tint for transmitted/refracted glass & water glow
// Phase 8B: Living foliage softened canopy normals & backlit leaf translucency
uniform float uFoliageTranslucency;

uniform int uLightCount;
uniform vec3 uLightPos[8];
uniform vec3 uLightDir[8];       // Light forward emission direction in world space
uniform vec3 uLightColor[8];     // sRGB [0..1], converted to linear in shader
uniform float uLightIntensity[8];
uniform float uLightRange[8];
uniform vec2 uLightSpotCos[8];   // x = cos(innerAngle), y = cos(outerAngle)
uniform int uLightType[8];       // 0 = Point, 1 = Directional, 2 = Spot
uniform int uLightMask[8];       // Bitmask matching uObjectLightMask

out vec4 fragColor;

const float PI = 3.14159265359;
const vec3 SELECTION_ORANGE_SRGB = vec3(0.98, 0.52, 0.10);

vec3 srgbToLinear(vec3 c) {
    return pow(max(c, vec3(0.0)), vec3(2.2));
}

vec3 linearToSrgb(vec3 c) {
    return pow(max(c, vec3(0.0)), vec3(1.0 / 2.2));
}

vec3 acesToneMap(vec3 x) {
    const float a = 2.51;
    const float b = 0.03;
    const float c = 2.43;
    const float d = 0.59;
    const float e = 0.14;
    return clamp((x * (a * x + b)) / (x * (c * x + d) + e), 0.0, 1.0);
}

// Clean-room LUT-free coupled AgX Filmic Tone Mapping (inset -> log2 -> 6th-order sigmoid -> outset)
vec3 agxToneMap(vec3 col) {
    const mat3 agxInset = mat3(
        0.84247906, 0.04232824, 0.04237565,
        0.07843360, 0.87846864, 0.07843360,
        0.07922375, 0.07916613, 0.87914297
    );
    const mat3 agxOutset = mat3(
         1.19687901, -0.05289685, -0.05297163,
        -0.09802088,  1.15190313, -0.09804345,
        -0.09902975, -0.09896118,  1.15107368
    );
    vec3 c = agxInset * max(col, vec3(0.0));
    c = clamp(log2(max(c, vec3(1e-4))), -12.47393, 4.026069);
    c = (c + 12.47393) / 16.5;
    vec3 x2 = c * c;
    vec3 x4 = x2 * x2;
    c = 15.5 * x4 * x2 - 40.14 * x4 * c + 31.96 * x4 - 6.868 * x2 * c + 0.4298 * x2 + 0.1191 * c - 0.00232;
    return pow(clamp(agxOutset * c, 0.0, 1.0), vec3(2.2));
}

vec3 applyFilmicToneMap(vec3 linCol) {
    if (uSkinCoatParams.w < -0.5) {
        return clamp(linCol, 0.0, 1.0);
    }
    int tm = int(uSkinCoatParams.w + 0.5);
    if (tm == 1) return acesToneMap(linCol);
    if (tm == 2) return clamp(linCol / (vec3(1.0) + linCol * 0.18), 0.0, 1.0);
    return agxToneMap(linCol);
}

vec3 applyAtmosphericFog(vec3 linearColor) {
    vec3 col = linearColor;
    float dist = length(uCameraPos - vWorldPos);
    if (uFogEnabled != 0 && uFogOpacity > 0.005) {
        float fogStart = uFogDistance * 0.38;
        float d = max(dist - fogStart, 0.0) / max(uFogDistance, 4.0);
        float fogFactor = clamp((1.0 - exp(-d * d * 1.65)) * clamp(uFogOpacity, 0.0, 0.68), 0.0, 0.68);
        col = mix(col, uFogColor, fogFactor);
    }
    if (uHeightFogDensity > 0.005) {
        float altFactor = exp(-max(vWorldPos.y, 0.0) / max(uHeightFogHeight, 0.35));
        float distFactor = 1.0 - exp(-max(dist - 10.0, 0.0) * 0.025);
        float hf = clamp(altFactor * distFactor * uHeightFogDensity * 0.65, 0.0, 0.38);
        col = mix(col, uHeightFogColor, hf);
    }
    return col;
}

vec3 applySoftBloomLift(vec3 linearColor, vec3 emissionLin) {
    if (uBloomIntensity <= 0.005) return linearColor;
    float lum = dot(linearColor, vec3(0.2126, 0.7152, 0.0722));
    float knee = smoothstep(0.72, 2.20, lum);
    return linearColor + linearColor * (knee * uBloomIntensity * 0.55) + emissionLin * (uBloomIntensity * 0.45);
}

vec3 applyViewportColorGrade(vec3 srgbColor) {
    if (uGradeEnabled == 0) return srgbColor;
    vec3 c = srgbColor * exp2(clamp(uGradeExposure, -2.0, 2.0));
    c = (c - vec3(0.5)) * clamp(uGradeContrast, 0.5, 1.8) + vec3(0.5);
    float lum = dot(c, vec3(0.2126, 0.7152, 0.0722));
    c = mix(vec3(lum), c, clamp(uGradeSaturation, 0.0, 2.0));
    float temp = clamp(uGradeTemperature, -1.0, 1.0);
    c.r *= (1.0 + temp * 0.16);
    c.g *= (1.0 + temp * 0.03);
    c.b *= (1.0 - temp * 0.16);
    return clamp(c, 0.0, 1.0);
}

float quantizeToonBand(float ndl, int steps) {
    float t = clamp(ndl * 0.5 + 0.5, 0.0, 1.0);
    if (steps <= 2) {
        return mix(0.32, 1.04, smoothstep(0.46, 0.52, t));
    } else if (steps == 3) {
        float b1 = smoothstep(0.34, 0.40, t);
        float b2 = smoothstep(0.68, 0.74, t);
        return 0.28 + b1 * 0.38 + b2 * 0.40;
    } else {
        float b1 = smoothstep(0.26, 0.31, t);
        float b2 = smoothstep(0.52, 0.57, t);
        float b3 = smoothstep(0.76, 0.81, t);
        return 0.24 + b1 * 0.26 + b2 * 0.28 + b3 * 0.28;
    }
}

// Fast pure-ALU world-space 3D micro-grain noise (breaks glossy plastic look on procedural meshes)
float hash31(vec3 p) {
    p = fract(p * 0.1031);
    p += dot(p, p.yzx + 33.33);
    return fract((p.x + p.y) * p.z);
}

float valueNoise3D(vec3 p) {
    vec3 i = floor(p);
    vec3 f = fract(p);
    vec3 u = f * f * (3.0 - 2.0 * f);
    float n000 = hash31(i);
    float n100 = hash31(i + vec3(1.0, 0.0, 0.0));
    float n010 = hash31(i + vec3(0.0, 1.0, 0.0));
    float n110 = hash31(i + vec3(1.0, 1.0, 0.0));
    float n001 = hash31(i + vec3(0.0, 0.0, 1.0));
    float n101 = hash31(i + vec3(1.0, 0.0, 1.0));
    float n011 = hash31(i + vec3(0.0, 1.0, 1.0));
    float n111 = hash31(i + vec3(1.0, 1.0, 1.0));
    float nx00 = mix(n000, n100, u.x);
    float nx10 = mix(n010, n110, u.x);
    float nx01 = mix(n001, n101, u.x);
    float nx11 = mix(n011, n111, u.x);
    return mix(mix(nx00, nx10, u.y), mix(nx01, nx11, u.y), u.z);
}

// Fast World-Space Triplanar GL_TEXTURE_2D samplers for C++-baked 512x512 seamless PBR maps.
// Uses a 1-tap fast path for horizontal Ground/Floor planes (abs(N.y) > 0.92) and smooth 3-plane blend on curved meshes.
vec3 sampleTriplanarRgb(sampler2D tex, vec3 worldPos, vec3 worldN, float scale, float lodBias) {
    vec3 p = worldPos * max(scale, 0.05);
    vec3 nAbs = abs(worldN);
    if (nAbs.y > 0.92) {
        return texture(tex, p.xz, lodBias).rgb;
    }
    vec3 w = pow(nAbs, vec3(4.0));
    w /= max(w.x + w.y + w.z, 1e-4);
    vec3 cx = texture(tex, p.zy, lodBias).rgb;
    vec3 cy = texture(tex, p.xz, lodBias).rgb;
    vec3 cz = texture(tex, p.xy, lodBias).rgb;
    return cx * w.x + cy * w.y + cz * w.z;
}

vec3 sampleTriplanarNormal(sampler2D normalTex, vec3 worldPos, vec3 worldN, float scale, float strength, float lodBias) {
    vec3 p = worldPos * max(scale, 0.05);
    vec3 nAbs = abs(worldN);
    float effStrength = clamp(strength, 0.0, 1.5);
    if (nAbs.y > 0.92) {
        vec3 tn = texture(normalTex, p.xz, lodBias).rgb * 2.0 - 1.0;
        tn.xy *= effStrength;
        float sy = (worldN.y >= 0.0) ? 1.0 : -1.0;
        return normalize(vec3(tn.x + worldN.x, sy * max(tn.z, 0.05), tn.y + worldN.z));
    }
    vec3 w = pow(nAbs, vec3(4.0));
    w /= max(w.x + w.y + w.z, 1e-4);
    vec3 tx = texture(normalTex, p.zy, lodBias).rgb * 2.0 - 1.0;
    vec3 ty = texture(normalTex, p.xz, lodBias).rgb * 2.0 - 1.0;
    vec3 tz = texture(normalTex, p.xy, lodBias).rgb * 2.0 - 1.0;
    tx.xy *= effStrength;
    ty.xy *= effStrength;
    tz.xy *= effStrength;
    vec3 nx = vec3(worldN.x, tx.y + worldN.y, tx.x + worldN.z);
    vec3 ny = vec3(ty.x + worldN.x, worldN.y, ty.y + worldN.z);
    vec3 nz = vec3(tz.x + worldN.x, tz.y + worldN.y, worldN.z);
    return normalize(nx * w.x + ny * w.y + nz * w.z);
}

// Real-Time Procedural HDRI IBL Reflection Sampler for Metallic & Clearcoat Surfaces
vec3 sampleProceduralHdriIbl(vec3 R, float rough, vec3 zenithLin, vec3 horizonLin, vec3 groundLin, vec3 sunDir) {
    float ry = clamp(R.y, -1.0, 1.0);
    vec3 envCol;
    if (ry >= 0.0) {
        envCol = mix(horizonLin, zenithLin, pow(ry, 0.55 + rough * 0.45));
    } else {
        envCol = mix(horizonLin * 0.75, groundLin, smoothstep(0.0, 0.65, -ry));
    }
    if (uHdriIblParams.x > 0.5) {
        int presetId = int(uHdriIblParams.y + 0.5);
        if (presetId == 0) {
            // Crisp dual studio softbox reflections on metallic/clearcoat lobes
            float sharp = mix(0.88, 0.55, rough);
            float keyBox = smoothstep(sharp, sharp + 0.08, dot(R, normalize(vec3(0.55, 0.72, 0.42))));
            float fillBox = smoothstep(sharp - 0.04, sharp + 0.08, dot(R, normalize(vec3(-0.62, 0.56, 0.54))));
            envCol += vec3(1.65, 1.58, 1.48) * keyBox * (1.0 - rough * 0.65);
            envCol += vec3(0.85, 0.98, 1.18) * fillBox * (1.0 - rough * 0.65);
        } else if (presetId == 5) {
            float horBand = exp(-pow(ry * 6.5, 2.0));
            float az = sin(atan(R.z, R.x) * 2.0 + 0.6) * 0.5 + 0.5;
            envCol += mix(vec3(0.06, 0.72, 0.98), vec3(0.95, 0.16, 0.64), az) * horBand * (0.65 - rough * 0.35);
        } else {
            float sunDot = max(dot(R, sunDir), 0.0);
            float specPow = mix(96.0, 6.0, rough);
            envCol += max(uRimWarmColor, vec3(0.85, 0.78, 0.65)) * pow(sunDot, specPow) * (1.4 - rough * 0.95);
        }
    } else {
        float softbox = smoothstep(0.65, 0.96, max(dot(R, sunDir), 0.0));
        envCol += horizonLin * 0.45 * softbox * (1.0 - rough * 0.85);
    }
    return envCol;
}

// Cook-Torrance GGX PBR functions
float distributionGGX(vec3 N, vec3 H, float roughness) {
    float a = roughness * roughness;
    float a2 = a * a;
    float NdotH = max(dot(N, H), 0.0);
    float NdotH2 = NdotH * NdotH;
    float denom = (NdotH2 * (a2 - 1.0) + 1.0);
    return a2 / max(PI * denom * denom, 0.0001);
}

float geometrySchlickGGX(float NdotV, float roughness) {
    float r = roughness + 1.0;
    float k = (r * r) / 8.0;
    return NdotV / max(NdotV * (1.0 - k) + k, 0.0001);
}

float geometrySmith(float NdotV, float NdotL, float roughness) {
    return geometrySchlickGGX(NdotV, roughness) * geometrySchlickGGX(NdotL, roughness);
}

vec3 fresnelSchlick(float cosTheta, vec3 F0) {
    return F0 + (1.0 - F0) * pow(clamp(1.0 - cosTheta, 0.0, 1.0), 5.0);
}

vec3 fresnelSchlickRoughness(float cosTheta, vec3 F0, float roughness) {
    return F0 + (max(vec3(1.0 - roughness), F0) - F0) * pow(clamp(1.0 - cosTheta, 0.0, 1.0), 5.0);
}

// Tangent-free screen-space normal perturbation using dFdx/dFdy (supports any mesh without extra tangent VBO)
vec3 perturbNormal(vec3 N, vec3 worldPos, vec2 uv, vec3 mapSample, float strength) {
    vec3 mapN = mapSample * 2.0 - 1.0;
    mapN.xy *= strength;
    vec3 dp1 = dFdx(worldPos);
    vec3 dp2 = dFdy(worldPos);
    vec2 duv1 = dFdx(uv);
    vec2 duv2 = dFdy(uv);
    vec3 dp2perp = cross(dp2, N);
    vec3 dp1perp = cross(N, dp1);
    vec3 T = dp2perp * duv1.x + dp1perp * duv2.x;
    vec3 B = dp2perp * duv1.y + dp1perp * duv2.y;
    float invmax = inversesqrt(max(dot(T, T), dot(B, B)) + 1e-6);
    mat3 tbn = mat3(T * invmax, B * invmax, N);
    return normalize(tbn * mapN);
}

// Interleaved Gradient Noise (Jimenez 2014) for artifact-free rotated shadow disk & dithering
float interleavedGradientNoise(vec2 fragPos) {
    vec3 magic = vec3(0.06711056, 0.00583715, 52.9829189);
    return fract(magic.z * fract(dot(fragPos, magic.xy)));
}

const vec2 POISSON_DISK[16] = vec2[16](
    vec2(-0.94201624, -0.39906216),
    vec2( 0.94558609, -0.76890725),
    vec2(-0.09418410, -0.92938870),
    vec2( 0.34495938,  0.29387760),
    vec2(-0.91588581,  0.45771432),
    vec2(-0.81544232, -0.87912464),
    vec2(-0.38277543,  0.27676845),
    vec2( 0.97484398,  0.75648379),
    vec2( 0.44323325, -0.97511554),
    vec2( 0.53742981, -0.47373420),
    vec2(-0.26496911, -0.41893023),
    vec2( 0.79197514,  0.19090188),
    vec2(-0.24188840,  0.99706507),
    vec2(-0.81409955,  0.91437590),
    vec2( 0.19984126,  0.78641367),
    vec2( 0.14383161, -0.14100790)
);

// Pro Directional Shadow Map sampling: 16-tap Rotated Poisson Disk in Export, 3x3 PCF in Live Viewport
float computeShadowFactor(vec4 lightSpacePos, vec3 N, vec3 lightDir) {
    if (uHasShadowMap == 0) return 1.0;
    vec3 projCoords = lightSpacePos.xyz / max(lightSpacePos.w, 0.0001);
    projCoords = projCoords * 0.5 + 0.5;
    if (projCoords.z > 1.0 || projCoords.x < 0.0 || projCoords.x > 1.0 || projCoords.y < 0.0 || projCoords.y > 1.0) {
        return 1.0;
    }
    float ndl = max(dot(N, lightDir), 0.0);
    float texel = (uShadowTexelSize > 0.00001) ? uShadowTexelSize : (1.0 / 1024.0);
    float shadow = 0.0;

    if (uSoftShadows == 1 || uHighQualityExport == 1) {
        float softness = clamp(uShadowSoftness > 0.001 ? uShadowSoftness : 1.2, 0.2, 3.0);
        float bias = clamp(0.0012 + (1.0 - ndl) * 0.0020, 0.0012, 0.0035);
        float angle = interleavedGradientNoise(gl_FragCoord.xy) * 6.2831853;
        float ca = cos(angle);
        float sa = sin(angle);
        mat2 rot = mat2(ca, -sa, sa, ca);
        float radius = texel * (1.45 * softness);
        for (int i = 0; i < 16; i++) {
            vec2 offset = (rot * POISSON_DISK[i]) * radius;
            float pcfDepth = texture(uShadowMap, projCoords.xy + offset).r;
            shadow += (projCoords.z - bias > pcfDepth) ? 1.0 : 0.0;
        }
        shadow /= 16.0;
    } else {
        float bias = clamp(0.0012 + (1.0 - ndl) * 0.0022, 0.0012, 0.0035);
        vec2 texelSize = vec2(texel * 1.15);
        for (int x = -1; x <= 1; x++) {
            for (int y = -1; y <= 1; y++) {
                float pcfDepth = texture(uShadowMap, projCoords.xy + vec2(float(x), float(y)) * texelSize).r;
                shadow += (projCoords.z - bias > pcfDepth) ? 1.0 : 0.0;
            }
        }
        shadow /= 9.0;
    }

    vec2 edge = smoothstep(vec2(0.0), vec2(0.05), projCoords.xy) * smoothstep(vec2(0.0), vec2(0.05), 1.0 - projCoords.xy);
    float fade = edge.x * edge.y;
    return 1.0 - shadow * fade * 0.94;
}

void main() {
    float alpha = clamp(uOpacity, 0.0, 1.0);
    if (uGhostAlpha <= 0.001 && alpha < 0.004) {
        discard;
    }

    vec3 N = normalize(vWorldNormal);
    if (!gl_FrontFacing) N = -N;
    vec3 V = normalize(uCameraPos - vWorldPos);
    float NdotV = max(dot(N, V), 0.001);
    float fresnelRim = pow(1.0 - NdotV, 2.8);

    // Onion-skinning translucent ghost silhouette pass
    if (uGhostAlpha > 0.001) {
        float rim = pow(1.0 - max(dot(N, V), 0.0), 1.6);
        vec3 ghostCol = mix(uGhostColor * 0.65, uGhostColor * 1.25, rim);
        fragColor = vec4(ghostCol, uGhostAlpha * (0.45 + 0.55 * rim));
        return;
    }

    // Phase D1: Live 3D Weight Paint Heatmap (Blue 0.0 -> Cyan 0.25 -> Green 0.50 -> Yellow 0.75 -> Red 1.0)
    // Strictly disabled (vWeightHeatmap == -1.0) during MP4/Video/Green-Screen export.
    if (vWeightHeatmap >= -0.01) {
        float hw = clamp(vWeightHeatmap, 0.0, 1.0);
        vec3 cBlue   = vec3(0.00, 0.15, 1.00);
        vec3 cCyan   = vec3(0.00, 0.90, 1.00);
        vec3 cGreen  = vec3(0.10, 0.92, 0.25);
        vec3 cYellow = vec3(1.00, 0.92, 0.08);
        vec3 cRed    = vec3(1.00, 0.12, 0.06);
        vec3 heatRgb;
        if (hw <= 0.25) {
            heatRgb = mix(cBlue, cCyan, hw / 0.25);
        } else if (hw <= 0.50) {
            heatRgb = mix(cCyan, cGreen, (hw - 0.25) / 0.25);
        } else if (hw <= 0.75) {
            heatRgb = mix(cGreen, cYellow, (hw - 0.50) / 0.25);
        } else {
            heatRgb = mix(cYellow, cRed, (hw - 0.75) / 0.25);
        }
        float shade = 0.56 + 0.44 * max(dot(N, normalize(uShadowLightDir)), 0.0);
        vec3 litHeat = heatRgb * shade + vec3(0.08) * fresnelRim;
        fragColor = vec4(clamp(litHeat, 0.0, 1.0), alpha);
        return;
    }

    vec2 rawTiledUv = vTexCoord * uUvScale;
    bool isFlipbookActive = (uFlipbookUvRect.z < 0.999 || uFlipbookUvRect.w < 0.999);
    vec2 tiledUv = isFlipbookActive
        ? (uFlipbookUvRect.xy + fract(rawTiledUv) * uFlipbookUvRect.zw)
        : rawTiledUv;

    // Decode sRGB inputs into linear space before lighting
    vec3 baseLinear = srgbToLinear((uUseVertexColors == 1) ? vVertexColor : uBaseColor);
    vec3 emissionLinear = srgbToLinear(uEmissionColor) * uEmissionStrength;

    // Sample albedo / media plane texture & evaluate BLACK / GREEN chroma-key or Alpha-Cutout transparency
    float lodBias = (uHighQualityExport == 1) ? uTextureLodBias : 0.0;
    bool isBakedTriplanar = (uShadingMode != 0 && uProcPbrParams.x > 0.5 && uHasTexture == 1);
    vec3 albedo = baseLinear;
    if (uHasTexture == 1 && !isBakedTriplanar) {
        vec4 texSample = texture(uTexture, tiledUv, lodBias);
        if (uAlphaCutoutEnabled == 1 && texSample.a < uAlphaCutoff) {
            discard;
        }
        alpha *= texSample.a;
        if (uChromaKeyMode == 1) {
            // BLACK-KEY (for fire, smoke, sparks, magic VFX planes)
            float luma = dot(texSample.rgb, vec3(0.299, 0.587, 0.114));
            float t = max(uChromaThreshold, 0.04);
            alpha *= smoothstep(t * 0.45, t * 1.45, luma);
        } else if (uChromaKeyMode == 2) {
            // GREEN-SCREEN chroma key
            float greenDom = texSample.g - max(texSample.r, texSample.b);
            float t = max(uChromaThreshold, 0.04);
            alpha *= (1.0 - smoothstep(t * 0.35, t * 1.35, greenDom));
        }
        if (alpha < 0.015) {
            discard;
        }
        albedo = srgbToLinear(texSample.rgb) * albedo;
    }

    // Masked Emissive Glow-Skins (lava veins, glowing eyes, neon trim, plasma cracks)
    if (uEmissiveIntensity > 0.001) {
        vec3 glowMaskLinear = (uHasEmissiveMask == 1)
            ? srgbToLinear(texture(uEmissiveMaskTex, tiledUv, lodBias).rgb)
            : albedo;
        emissionLinear += glowMaskLinear * uEmissiveIntensity;
    }

    float exposure = clamp(uExposure, 0.35, 2.8);

    // 1. UNLIT Mode (Material unlit toggle, Media/VFX planes, Distant Horizon Hills)
    if (uUnlit == 1) {
        vec3 unlitLinear = albedo * max(uEmissiveBoost, 1.0) + emissionLinear;
        unlitLinear = applyAtmosphericFog(applySoftBloomLift(unlitLinear, emissionLinear));
        fragColor = vec4(linearToSrgb(applyFilmicToneMap(unlitLinear * exposure)), alpha);
        return;
    }

    // C++-Baked 512x512 Seamless World-Space Triplanar PBR Maps (1:1 Ground/Viewport/Thumbnail Parity)
    float bakedRoughness = clamp(uRoughness, 0.04, 1.0);
    float bakedAo = 1.0;
    if (isBakedTriplanar) {
        float triScale = clamp(uProcPbrParams.y, 0.05, 16.0);
        vec3 bakedAlbedoSrgb = sampleTriplanarRgb(uTexture, vWorldPos, N, triScale, lodBias);
        albedo = srgbToLinear(bakedAlbedoSrgb);
        if (uHasRoughnessMap == 1) {
            vec3 rah = sampleTriplanarRgb(uRoughnessMap, vWorldPos, N, triScale, lodBias);
            bakedRoughness = clamp(rah.r, 0.04, 0.98);
            bakedAo = clamp(rah.g, 0.15, 1.0);
        }
        if (uHasNormalMap == 1 && uProcPbrParams.z > 0.005) {
            N = sampleTriplanarNormal(uNormalMap, vWorldPos, N, triScale, uProcPbrParams.z, lodBias);
            NdotV = max(dot(N, V), 0.001);
            fresnelRim = pow(1.0 - NdotV, 2.8);
        }
    } else if (uShadingMode != 0 && uHasNormalMap == 1 && uNormalStrength > 0.001) {
        // Standard UV Normal Map perturbation (custom imported textures / skin presets)
        vec3 normalSample = texture(uNormalMap, tiledUv, lodBias).rgb;
        N = perturbNormal(N, vWorldPos, tiledUv, normalSample, uNormalStrength);
        NdotV = max(dot(N, V), 0.001);
        fresnelRim = pow(1.0 - NdotV, 2.8);
    }

    // Ground Contact AO + Baked Cavity AO (deep natural grounding near y=0, neutral if aoStrength <= 0.005)
    float aoStrength = clamp(uSkinCoatParams.z, 0.0, 1.0);
    float effContactStrength = max(aoStrength, 0.36);
    float worldContact = smoothstep(0.0, 0.45, max(vWorldPos.y, 0.0));
    float localContact = smoothstep(0.0, 0.36, max(vLocalHeight, 0.0));
    float contactHeight = min(worldContact, mix(localContact, 1.0, 0.35));
    float downWeight = 0.55 + 0.45 * clamp(-N.y * 0.5 + 0.5, 0.0, 1.0);
    float groundContactAo = (aoStrength > 0.005)
        ? mix(1.0 - (0.45 * effContactStrength) * downWeight, 1.0, contactHeight)
        : 1.0;
    groundContactAo *= mix(1.0, bakedAo, 0.85);
    if (aoStrength > 0.02 && (isBakedTriplanar || uHighQualityExport == 1)) {
        vec3 dNx = dFdx(N);
        vec3 dNy = dFdy(N);
        float curv = clamp(length(dNx) + length(dNy), 0.0, 1.0);
        float cavityAmt = clamp(aoStrength * 0.24 + (uHighQualityExport == 1 ? 0.08 : 0.0), 0.0, 0.40);
        groundContactAo *= mix(1.0, 1.0 - cavityAmt, curv);
    }

    float shadowVis = computeShadowFactor(vLightSpacePos, N, normalize(uShadowLightDir));

    // 2. SOLID Clay Mode (uShadingMode == 0): neutral sculpted clay matcap
    if (uShadingMode == 0) {
        vec3 clayLinear = srgbToLinear(vec3(0.68, 0.71, 0.76));
        vec3 keyL = normalize(vec3(0.45, 0.80, 0.55));
        vec3 fillL = normalize(vec3(-0.65, 0.25, 0.45));
        float ndl1 = max(dot(N, keyL), 0.0);
        float ndl2 = max(dot(N, fillL), 0.0);
        float hemi = N.y * 0.5 + 0.5;
        vec3 amb = mix(vec3(0.10, 0.11, 0.14), vec3(0.30, 0.32, 0.36), hemi);
        vec3 H = normalize(keyL + V);
        float claySpec = pow(max(dot(N, H), 0.0), 28.0) * 0.06;
        vec3 clayLit = clayLinear * (amb + ndl1 * 0.88 * shadowVis + ndl2 * 0.26) * groundContactAo + vec3(claySpec);
        clayLit = applyAtmosphericFog(clayLit);
        fragColor = vec4(linearToSrgb(applyFilmicToneMap(clayLit * exposure)), alpha);
        return;
    }

    // Sample PBR Roughness & Metallic channel maps (stored linearly)
    float rough = clamp(uRoughness, 0.04, 1.0);
    if (isBakedTriplanar) {
        rough = bakedRoughness;
    } else if (uHasRoughnessMap == 1) {
        float rSample = texture(uRoughnessMap, tiledUv, lodBias).g;
        rough = clamp(rSample * rough, 0.04, 1.0);
    }
    // Geometric Specular Anti-Aliasing (Kaplanyan/Tokuyoshi): prevents shimmering specular pixels in 720p/1080p/4K video
    if (uHighQualityExport == 1) {
        vec3 dNdx = dFdx(N);
        vec3 dNdy = dFdy(N);
        float normalVariance = 0.22 * (dot(dNdx, dNdx) + dot(dNdy, dNdy));
        rough = sqrt(clamp(rough * rough + min(normalVariance, 0.16), 0.0016, 1.0));
    }
    float metal = clamp(uMetallic, 0.0, 1.0);
    if (uHasMetallicMap == 1) {
        float mSample = texture(uMetallicMap, tiledUv, lodBias).b;
        metal = clamp(mSample * max(metal, 0.25), 0.0, 1.0);
    }
    float sss = clamp(uSubsurface, 0.0, 1.0);
    // Surface Wetness PBR (darkens wet porous albedo and lowers roughness to mirror-slick puddles)
    if (uWetness > 0.005) {
        float puddleNoise = valueNoise3D(vec3(vWorldPos.x * 1.45, vWorldPos.y * 0.35, vWorldPos.z * 1.45));
        float puddleBand = smoothstep(0.30, 0.72, puddleNoise + (uWetness - 0.5) * 0.65);
        float upFacing = smoothstep(-0.15, 0.55, N.y);
        float wetMask = clamp(uWetness * mix(0.48, 1.0, puddleBand * upFacing), 0.0, 1.0);
        albedo *= mix(1.0, 0.72, wetMask);
        rough = mix(rough, 0.08, wetMask);
    }

    // 3. Pro Anime / Toon Cel Shading Mode (uShadingMode == 3)
    if (uShadingMode == 3) {
        int steps = clamp(uToonSteps, 2, 4);
        float outlineW = clamp(uToonOutlineWidth, 0.0, 0.08);
        float rimAmt = clamp(uToonRimStrength, 0.0, 1.5);
        // Cool-violet stylized shadow tint prevents muddy grey shadows on anime skin & clothing
        vec3 shadowTint = mix(vec3(0.74, 0.76, 0.90), vec3(0.84, 0.76, 0.86), clamp(uSubsurface, 0.0, 1.0));
        vec3 celAccum = albedo * shadowTint * 0.24 * groundContactAo;
        int count = clamp(uLightCount, 0, 8);
        if (count == 0) {
            vec3 L = normalize(uShadowLightDir);
            float ndl = dot(N, L) * shadowVis;
            float band = quantizeToonBand(ndl, steps);
            vec3 bandTint = mix(shadowTint, vec3(1.0), smoothstep(0.32, 0.68, band));
            vec3 H = normalize(L + V);
            float toonSpec = smoothstep(0.90, 0.94, max(dot(N, H), 0.0)) * (1.0 - rough * 0.72) * 0.42;
            celAccum += (albedo * bandTint * band + vec3(toonSpec)) * 1.15;
        } else {
            for (int i = 0; i < count; i++) {
                if ((uLightMask[i] & uObjectLightMask) == 0) continue;
                vec3 L;
                float atten = 1.0;
                if (uLightType[i] == 1) {
                    L = normalize(-uLightDir[i]);
                } else {
                    vec3 toL = uLightPos[i] - vWorldPos;
                    float dist = length(toL);
                    L = toL / max(dist, 0.001);
                    float rangeFactor = clamp(1.0 - pow(dist / max(uLightRange[i], 1.0), 4.0), 0.0, 1.0);
                    atten = (rangeFactor * rangeFactor) / (1.0 + 0.08 * dist * dist);
                    if (uLightType[i] == 2) {
                        vec3 spotDir = normalize(uLightDir[i]);
                        float cosAng = dot(-L, spotDir);
                        atten *= smoothstep(uLightSpotCos[i].y, uLightSpotCos[i].x, cosAng);
                    }
                }
                float sVis = (i == 0) ? shadowVis : 1.0;
                float ndl = dot(N, L) * sVis;
                float band = quantizeToonBand(ndl, steps);
                vec3 bandTint = mix(shadowTint, vec3(1.0), smoothstep(0.32, 0.68, band));
                vec3 H = normalize(L + V);
                float toonSpec = smoothstep(0.90, 0.945, max(dot(N, H), 0.0)) * (1.0 - rough * 0.72) * 0.42;
                vec3 lCol = srgbToLinear(uLightColor[i]) * uLightIntensity[i] * atten;
                vec3 specCol = mix(vec3(0.05), albedo, metal) + vec3(0.28) * (1.0 - metal);
                celAccum += (albedo * (1.0 - metal * 0.45) * bandTint * band + specCol * toonSpec) * lCol * groundContactAo;
            }
        }
        // Procedural anime blush & eye-shine warmth (0 MB texture RAM)
        if (uToonSmoothFace == 1) {
            float cheekFacing = smoothstep(0.25, 0.85, NdotV) * smoothstep(-0.35, 0.55, N.y);
            float microBlush = clamp(1.0 - abs(fract(tiledUv.y) - 0.52) * 3.8, 0.0, 1.0);
            celAccum += vec3(0.24, 0.055, 0.065) * cheekFacing * microBlush * 0.22;
            float eyeSparkle = smoothstep(0.955, 0.985, max(dot(N, normalize(normalize(uShadowLightDir) + V)), 0.0));
            celAccum += vec3(0.85, 0.90, 1.0) * eyeSparkle * 0.35;
        }
        // Crisp Fresnel ink outline scaled by uToonOutlineWidth (0 = outline disabled)
        float inkFactor = 1.0;
        if (outlineW > 0.0005) {
            float edgeLow = clamp(0.06 + outlineW * 8.5, 0.04, 0.58);
            float edgeHigh = clamp(edgeLow + 0.075, edgeLow + 0.02, 0.70);
            inkFactor = mix(0.08, 1.0, smoothstep(edgeLow, edgeHigh, NdotV));
        }
        vec3 celCol = (celAccum + emissionLinear) * inkFactor;
        // Bright stepped anime rim light
        if (rimAmt > 0.005) {
            float steppedRim = smoothstep(0.45, 0.68, fresnelRim);
            float sunRimMask = 0.45 + 0.55 * max(dot(N, normalize(uShadowLightDir)), 0.0);
            vec3 rimColor = mix(vec3(0.86, 0.92, 1.0), max(uRimWarmColor, vec3(0.75, 0.80, 0.92)), 0.45);
            celCol += rimColor * steppedRim * rimAmt * sunRimMask * 0.62;
        }
        celCol = applyAtmosphericFog(applySoftBloomLift(celCol, emissionLinear));
        vec3 celSrgb = applyViewportColorGrade(linearToSrgb(applyFilmicToneMap(celCol * exposure)));
        fragColor = vec4(celSrgb, alpha);
        return;
    }

    // 4. Physically Accurate PBR Metallic-Roughness + Dual-Lobe Clearcoat + Wrap/Backlit SSS (uShadingMode == 1)
    // Zero-hardcoding world-space procedural micro-detail for untextured matte PBR surfaces (0 MB RAM)
    if (uHasTexture == 0 && !isBakedTriplanar && uRoughness >= 0.45 && uMetallic < 0.25 && uSubsurface < 0.05 && uGlassParams.w < 0.5) {
        float camDist = length(uCameraPos - vWorldPos);
        float detailFade = 1.0 - smoothstep(14.0, 58.0, camDist);
        if (detailFade > 0.005) {
            float macroN = valueNoise3D(vWorldPos * 0.32) - 0.5;
            float microN = valueNoise3D(vWorldPos * 2.65) - 0.5;
            float upMask = smoothstep(0.55, 0.92, N.y);
            albedo *= clamp(1.0 + (macroN * 0.13 + microN * 0.07) * mix(0.45, 1.0, upMask) * detailFade, 0.82, 1.18);
            rough = clamp(rough + (macroN * 0.10 + microN * 0.08) * detailFade, 0.35, 0.98);
            vec3 microPerturb = vec3(
                microN * 0.045,
                0.0,
                (valueNoise3D(vWorldPos * 2.65 + vec3(17.3, 4.1, 9.2)) - 0.5) * 0.045
            ) * mix(0.35, 1.0, upMask) * detailFade;
            N = normalize(N + microPerturb);
            NdotV = max(dot(N, V), 0.001);
            fresnelRim = pow(1.0 - NdotV, 2.8);
        }
    }
    // Phase 8B: Ghibli-style softened outward canopy normals & root-to-tip sunlit gradient
    if (uFoliageTranslucency > 0.01 && uMetallic < 0.25) {
        vec3 canopyNormal = normalize(vec3(N.x, max(N.y, 0.35), N.z));
        N = normalize(mix(N, canopyNormal, 0.30));
        NdotV = max(dot(N, V), 0.001);
        fresnelRim = pow(1.0 - NdotV, 2.8);
        float foliageTip = smoothstep(0.05, 0.95, clamp(vLocalHeight, 0.0, 1.0));
        albedo *= mix(0.78, 1.14, foliageTip);
    }
    vec3 F0 = mix(vec3(0.04), albedo, metal);
    vec3 sssTint = (uSssColorAndFlag.w > 0.5) ? srgbToLinear(max(uSssColorAndFlag.rgb, vec3(0.05))) : vec3(1.0, 0.42, 0.28);
    float clearcoat = clamp(uSkinCoatParams.x, 0.0, 1.0);
    float coatRough = clamp(uSkinCoatParams.y, 0.02, 0.80);

    // Real-Time Procedural HDRI IBL hemisphere diffuse + reflection + optional Reflection Map
    vec3 zenithIbl = max(uSkyZenithLinear, vec3(0.015, 0.018, 0.024));
    vec3 horizonIbl = max(uSkyHorizonLinear, vec3(0.012, 0.014, 0.020));
    vec3 groundIbl = max(uSkyGroundLinear, vec3(0.008, 0.009, 0.012));
    vec3 sunDirNorm = normalize(uShadowLightDir);

    float hemi = N.y * 0.5 + 0.5;
    vec3 envDiffuse = (N.y >= 0.0)
        ? mix(horizonIbl * 0.78, zenithIbl, pow(N.y, 0.65))
        : mix(horizonIbl * 0.68, groundIbl, smoothstep(0.0, 0.8, -N.y));
    vec3 R = reflect(-V, N);
    vec3 envSpecColor = sampleProceduralHdriIbl(R, rough, zenithIbl * 1.4, horizonIbl * 1.25, groundIbl * 0.85, sunDirNorm);

    if (uHasReflectionMap == 1) {
        vec2 reflUv = vec2(atan(R.z, R.x) / (2.0 * PI) + 0.5, acos(clamp(R.y, -1.0, 1.0)) / PI);
        vec3 reflSample = srgbToLinear(texture(uReflectionMap, reflUv).rgb);
        envSpecColor = mix(envSpecColor, reflSample * 1.6, 0.78);
    }

    vec3 F_env = fresnelSchlickRoughness(NdotV, F0, rough);
    vec3 kD_env = (vec3(1.0) - F_env) * (1.0 - metal);
    vec3 ambient = (kD_env * albedo * envDiffuse + F_env * envSpecColor * (1.0 - rough * 0.58)) * groundContactAo
        + albedo * groundIbl * (1.0 - metal) * clamp(-N.y * 0.5 + 0.35, 0.0, 0.85) * 0.16 * groundContactAo;

    // Clearcoat IBL secondary glossy reflection lobe (car paint, wet leather, glazed ceramic, glossy eyes)
    if (clearcoat > 0.005) {
        vec3 coatEnv = sampleProceduralHdriIbl(R, coatRough, zenithIbl * 1.55, horizonIbl * 1.35, groundIbl * 0.75, sunDirNorm);
        float fCoatEnv = 0.04 + 0.96 * pow(clamp(1.0 - NdotV, 0.0, 1.0), 5.0);
        ambient += coatEnv * (fCoatEnv * clearcoat * (1.0 - coatRough * 0.5)) * groundContactAo;
    }

    // Energy-conserving multi-scatter specular boost so rough metals & fabrics stay rich and lifelike
    vec3 multiScatterComp = (uHighQualityExport == 1) ? (vec3(1.0) + F0 * (rough * 0.28)) : vec3(1.0);

    vec3 Lo = vec3(0.0);
    int count = clamp(uLightCount, 0, 8);

    if (count == 0) {
        vec3 L = sunDirNorm;
        vec3 H = normalize(V + L);
        float rawDot = dot(N, L);
        float NdotL = max(rawDot, 0.0);
        float HdotV = max(dot(H, V), 0.0);
        float D = distributionGGX(N, H, rough);
        float G = geometrySmith(NdotV, max(NdotL, 0.001), rough);
        vec3 F = fresnelSchlick(HdotV, F0);
        vec3 spec = ((D * G * F) / max(4.0 * NdotV * max(NdotL, 0.001), 0.001)) * multiScatterComp;
        vec3 kD = (vec3(1.0) - F) * (1.0 - metal);
        vec3 radiance = vec3(2.25) * shadowVis;
        vec3 coatSpec = vec3(0.0);
        if (clearcoat > 0.005 && NdotL > 0.0) {
            float Dc = distributionGGX(N, H, coatRough);
            float Gc = geometrySmith(NdotV, max(NdotL, 0.001), coatRough);
            float Fc = 0.04 + 0.96 * pow(clamp(1.0 - HdotV, 0.0, 1.0), 5.0);
            coatSpec = vec3((Dc * Gc * Fc) / max(4.0 * NdotV * max(NdotL, 0.001), 0.001)) * clearcoat;
        }
        Lo += (kD * albedo / PI + spec + coatSpec) * radiance * NdotL;
        if (uSubsurface > 0.05) {
            float wrapNdotL = clamp((rawDot + 0.45) / 1.45, 0.0, 1.0);
            float scatterBand = smoothstep(0.0, 0.58, wrapNdotL) * (1.0 - smoothstep(0.30, 0.86, max(rawDot, 0.0)));
            float backTrans = pow(clamp(dot(V, -normalize(L + N * 0.35)), 0.0, 1.0), 3.0) * 0.55;
            Lo += albedo * sssTint * (scatterBand + backTrans) * (uSubsurface * 0.45) * (1.0 - metal) * radiance;
        }
    } else {
        for (int i = 0; i < count; i++) {
            if ((uLightMask[i] & uObjectLightMask) == 0) continue;
            vec3 L;
            float atten = 1.0;
            if (uLightType[i] == 1) {
                L = normalize(-uLightDir[i]);
            } else {
                vec3 toL = uLightPos[i] - vWorldPos;
                float dist = length(toL);
                L = toL / max(dist, 0.001);
                float range = max(uLightRange[i], 1.0);
                float rangeFalloff = clamp(1.0 - pow(dist / range, 4.0), 0.0, 1.0);
                atten = (rangeFalloff * rangeFalloff) / (1.0 + 0.06 * dist + 0.032 * dist * dist);
                if (uLightType[i] == 2) {
                    vec3 spotDir = normalize(uLightDir[i]);
                    float cosAng = dot(-L, spotDir);
                    atten *= smoothstep(uLightSpotCos[i].y, uLightSpotCos[i].x, cosAng);
                }
            }

            vec3 H = normalize(V + L);
            float rawDot = dot(N, L);
            float NdotL = max(rawDot, 0.0);
            float HdotV = max(dot(H, V), 0.0);

            float D = distributionGGX(N, H, rough);
            float G = geometrySmith(NdotV, max(NdotL, 0.001), rough);
            vec3 F = fresnelSchlick(HdotV, F0);

            vec3 specular = ((D * G * F) / max(4.0 * NdotV * max(NdotL, 0.001), 0.001)) * multiScatterComp;
            vec3 kD = (vec3(1.0) - F) * (1.0 - metal);
            vec3 coatSpec = vec3(0.0);
            if (clearcoat > 0.005 && NdotL > 0.0) {
                float Dc = distributionGGX(N, H, coatRough);
                float Gc = geometrySmith(NdotV, max(NdotL, 0.001), coatRough);
                float Fc = 0.04 + 0.96 * pow(clamp(1.0 - HdotV, 0.0, 1.0), 5.0);
                coatSpec = vec3((Dc * Gc * Fc) / max(4.0 * NdotV * max(NdotL, 0.001), 0.001)) * clearcoat;
            }

            float sVis = (i == 0) ? shadowVis : 1.0;
            vec3 radiance = srgbToLinear(uLightColor[i]) * uLightIntensity[i] * atten * sVis;

            const float pbrDirectGain = 2.35;
            Lo += (kD * albedo * (pbrDirectGain / PI) + specular + coatSpec) * radiance * NdotL * groundContactAo;

            if (uSubsurface > 0.05) {
                float wrapNdotL = clamp((rawDot + 0.45) / 1.45, 0.0, 1.0);
                float scatterBand = smoothstep(0.0, 0.58, wrapNdotL) * (1.0 - smoothstep(0.30, 0.86, max(rawDot, 0.0)));
                float backTrans = pow(clamp(dot(V, -normalize(L + N * 0.35)), 0.0, 1.0), 3.0) * 0.55;
                Lo += albedo * sssTint * (scatterBand + backTrans) * (uSubsurface * 0.45) * (1.0 - metal) * radiance;
            }
        }
    }

    vec3 lit = ambient + Lo + emissionLinear;

    // Phase 8B: Warm sun-backlit leaf translucency (Ghibli canopy glow)
    if (uFoliageTranslucency > 0.01 && uMetallic < 0.25) {
        float backLit = pow(clamp(dot(V, -normalize(sunDirNorm + N * 0.25)), 0.0, 1.0), 2.4);
        lit += albedo * vec3(1.15, 1.22, 0.55) * backLit * uFoliageTranslucency * 0.34 * (0.45 + 0.55 * shadowVis);
    }

    // View-dependent Fresnel sunset/moonlight rim highlight (pow(1 - NdotV, 3.0))
    if (uRimWarmStrength > 0.005) {
        float cinemaFresnel = pow(clamp(1.0 - max(dot(N, V), 0.0), 0.0, 1.0), 3.0);
        float sunWrap = 0.42 + 0.58 * max(dot(N, sunDirNorm), 0.0);
        lit += uRimWarmColor * cinemaFresnel * uRimWarmStrength * sunWrap * (0.65 + 0.35 * shadowVis);
    }

    if (sss > 0.02) {
        lit += sssTint * albedo * fresnelRim * sss * 0.18;
    }

    // Phase 6A: Glass & Water Fresnel + Specular Refraction Tint (active when uGlassParams.w > 0.5 && reflection > 0.005)
    if (uGlassParams.w > 0.5 && uGlassParams.y > 0.005) {
        float iorVal = clamp(uGlassParams.x, 1.0, 2.5);
        float reflStr = clamp(uGlassParams.y, 0.0, 1.0);
        float rippleAmt = clamp(uGlassParams.z, 0.0, 1.0);
        vec3 gN = N;
        if (rippleAmt > 0.005) {
            float rx = cos(vWorldPos.x * 5.2 + vWorldPos.z * 3.1) * 0.14 * rippleAmt;
            float rz = sin(vWorldPos.z * 4.7 - vWorldPos.x * 2.8) * 0.14 * rippleAmt;
            gN = normalize(vec3(N.x + rx, N.y, N.z + rz));
        }
        float gNdotV = max(dot(gN, V), 0.001);
        float f0Scalar = (iorVal - 1.0) / (iorVal + 1.0);
        f0Scalar = f0Scalar * f0Scalar;
        float glassFresnel = f0Scalar + (1.0 - f0Scalar) * pow(clamp(1.0 - gNdotV, 0.0, 1.0), 5.0);
        vec3 gReflDir = reflect(-V, gN);
        vec3 gEnv = sampleProceduralHdriIbl(gReflDir, clamp(rough * 0.45, 0.02, 0.45), zenithIbl * 1.5, horizonIbl * 1.35, groundIbl * 0.85, sunDirNorm);
        vec3 refrDir = refract(-V, gN, 1.0 / max(iorVal, 1.01));
        vec3 refrTintLin = srgbToLinear(uRefractionTint);
        float refrLuma = clamp(0.45 + 0.55 * abs(refrDir.y), 0.0, 1.0);
        vec3 transmitted = mix(albedo, refrTintLin * refrLuma, 0.62);
        vec3 gHalf = normalize(V + sunDirNorm);
        float gSpec = pow(max(dot(gN, gHalf), 0.0), mix(180.0, 32.0, rough)) * (0.85 + 0.65 * reflStr);
        lit = mix(lit, transmitted, clamp((1.0 - alpha) * 0.45 + 0.22 * reflStr, 0.0, 0.72));
        lit = mix(lit, gEnv + uRimWarmColor * gSpec, clamp(glassFresnel * reflStr * 1.25, 0.0, 0.92));
        alpha = clamp(max(alpha, mix(alpha, 0.96, glassFresnel * reflStr)), 0.05, 1.0);
    }

    // Soft Bloom lift -> Atmospheric distance & height fog -> Exposure -> AgX/ACES/Neutral Filmic -> sRGB -> Live Grade + IGN dither
    lit = applyAtmosphericFog(applySoftBloomLift(lit, emissionLinear));
    vec3 mapped = applyFilmicToneMap(lit * exposure);
    vec3 srgbOut = applyViewportColorGrade(linearToSrgb(mapped));
    if (uHighQualityExport == 0) {
        float d = (interleavedGradientNoise(gl_FragCoord.xy) - 0.5) * (0.75 / 255.0);
        srgbOut = clamp(srgbOut + vec3(d), 0.0, 1.0);
    }
    fragColor = vec4(srgbOut, alpha);
}
"""

    const val LINE_VERTEX_SHADER = """#version 300 es
precision highp float;

layout(location = 0) in vec3 aPosition;
layout(location = 1) in vec4 aColor;

uniform mat4 uViewProj;
uniform float uPointSize;

out vec4 vColor;

void main() {
    vColor = aColor;
    gl_Position = uViewProj * vec4(aPosition, 1.0);
    gl_PointSize = uPointSize;
}
"""

    const val LINE_FRAGMENT_SHADER = """#version 300 es
precision highp float;

uniform int uIsPoint;
in vec4 vColor;
out vec4 fragColor;

void main() {
    if (uIsPoint == 1) {
        vec2 c = gl_PointCoord - vec2(0.5);
        float d = length(c);
        if (d > 0.5) discard;
        // Crisp circular joint dot with subtle dark outer rim for visibility against bright & dark meshes
        float border = smoothstep(0.36, 0.44, d);
        float alpha = (1.0 - smoothstep(0.45, 0.50, d)) * vColor.a;
        vec3 col = mix(vColor.rgb, vColor.rgb * 0.25, border * 0.85);
        fragColor = vec4(col, alpha);
    } else {
        fragColor = vColor;
    }
}
"""

    /**
     * Pro Cinema 4K-Grade Reconstruction & Clarity Post-Process Engine for 720p / 1080p / 2K / 4K Export:
     * 1. High-Order 9-Tap Lanczos-2 / Mitchell-Netravali Supersample Downsampling (with anti-ringing clamp)
     *    so 720p (from 2.5K) and 1080p (from 4K) retain optical razor-sharpness instead of bilinear blur.
     * 2. FXAA-Lite Luminance Edge-Directed Sub-Pixel Anti-Aliasing for silky smooth diagonal silhouettes.
     * 3. Dual-Frequency Output-Grid Contrast-Adaptive Sharpening (CAS) + Mid-Frequency Detail Clarity.
     * 4. Optional Pro Cinema Polish (subtle highlight bloom glow, filmic S-curve micro-contrast & vibrance).
     * 5. Interleaved Gradient Noise (IGN) Triangular Sub-LSB Dithering to eliminate 8-bit H.264/H.265 banding.
     */
    const val POST_CLARITY_VERTEX_SHADER = """#version 300 es
precision highp float;

layout(location = 0) in vec2 aPosition;
out vec2 vUv;

void main() {
    vUv = aPosition * 0.5 + 0.5;
    gl_Position = vec4(aPosition, 0.0, 1.0);
}
"""

    const val POST_CLARITY_FRAGMENT_SHADER = """#version 300 es
precision highp float;

in vec2 vUv;

uniform sampler2D uSceneTex;
uniform vec2 uTexelSize;     // 1.0 / internalResolveTexSize (source texel)
uniform vec2 uOutTexelSize;  // 1.0 / finalOutputVideoSize (output pixel)
uniform float uScaleRatio;   // internalRenderW / outputW (1.0..2.0)
uniform float uSharpness;    // 0.0..1.0 CAS sharpening strength
uniform float uDetailClarity;// 0.0..1.0 local micro-contrast detail punch
uniform int uCinemaTone;     // 1 = ACES Filmic tone grade + subtle highlight glow + cinema edge vignette
uniform int uGreenScreen;    // 1 = Pure #00FF00 chroma-key mode (bypass fog/vignette/ACES tint on green bg)
uniform float uBloomIntensity; // 0..1 controllable multi-tap soft bloom glow (0 = zero overhead)
uniform float uVignetteStrength; // 0..1 cinematic radial edge darkening (strictly bypassed in Green Screen)
uniform float uGradeExposure;    // -2..2 EV stops (strictly bypassed in Green Screen)
uniform float uGradeContrast;    // 0.5..1.8 (strictly bypassed in Green Screen)
uniform float uGradeSaturation;  // 0..2.0 (strictly bypassed in Green Screen)
uniform float uGradeTemperature; // -1..1 warm/cool shift (strictly bypassed in Green Screen)
uniform int uToneMapMode;        // 0=AGX, 1=ACES, 2=NEUTRAL (strictly bypassed in Green Screen)
uniform int uImpactMode;         // 0=off, 1=pre-hit dim, 2=anime impact flash (strictly bypassed in Green Screen)
uniform vec2 uImpactHitUv;       // 0..1 focal point for radial impact lines
uniform int uImpactRadialLines;  // 1=draw crisp radial ink/speed lines
uniform int uImpactSafeMode;     // 1=gentle non-strobe impact tint

out vec4 fragColor;

vec3 acesFilmicPost(vec3 x) {
    return clamp((x * (2.51 * x + 0.03)) / (x * (2.43 * x + 0.59) + 0.14), 0.0, 1.0);
}

vec3 agxFilmicPost(vec3 col) {
    const mat3 agxInset = mat3(
        0.84247906, 0.04232824, 0.04237565,
        0.07843360, 0.87846864, 0.07843360,
        0.07922375, 0.07916613, 0.87914297
    );
    const mat3 agxOutset = mat3(
         1.19687901, -0.05289685, -0.05297163,
        -0.09802088,  1.15190313, -0.09804345,
        -0.09902975, -0.09896118,  1.15107368
    );
    vec3 c = agxInset * max(col, vec3(0.0));
    c = clamp(log2(max(c, vec3(1e-4))), -12.47393, 4.026069);
    c = (c + 12.47393) / 16.5;
    vec3 x2 = c * c;
    vec3 x4 = x2 * x2;
    c = 15.5 * x4 * x2 - 40.14 * x4 * c + 31.96 * x4 - 6.868 * x2 * c + 0.4298 * x2 + 0.1191 * c - 0.00232;
    return clamp(agxOutset * c, 0.0, 1.0);
}

float luma(vec3 c) {
    return dot(c, vec3(0.2126, 0.7152, 0.0722));
}

float ign(vec2 p) {
    vec3 m = vec3(0.06711056, 0.00583715, 52.9829189);
    return fract(m.z * fract(dot(p, m.xy)));
}

// High-order Lanczos-like crisp downsampling tap centered around uv when supersampled
vec3 sampleReconstructed(vec2 uv) {
    if (uScaleRatio <= 1.05) {
        return texture(uSceneTex, uv).rgb;
    }
    vec2 sub = uOutTexelSize * 0.36;
    vec2 outer = uOutTexelSize * 0.88;
    vec3 c0 = texture(uSceneTex, uv).rgb;
    vec3 q1 = texture(uSceneTex, uv + vec2( sub.x,  sub.y)).rgb;
    vec3 q2 = texture(uSceneTex, uv + vec2(-sub.x,  sub.y)).rgb;
    vec3 q3 = texture(uSceneTex, uv + vec2( sub.x, -sub.y)).rgb;
    vec3 q4 = texture(uSceneTex, uv + vec2(-sub.x, -sub.y)).rgb;
    vec3 innerAvg = c0 * 0.36 + (q1 + q2 + q3 + q4) * 0.16;

    // Gentle negative Lanczos-2 outer lobe restores optical crispness during 2x/1.5x downsampling
    vec3 o1 = texture(uSceneTex, uv + vec2( outer.x, 0.0)).rgb;
    vec3 o2 = texture(uSceneTex, uv + vec2(-outer.x, 0.0)).rgb;
    vec3 o3 = texture(uSceneTex, uv + vec2(0.0,  outer.y)).rgb;
    vec3 o4 = texture(uSceneTex, uv + vec2(0.0, -outer.y)).rgb;
    vec3 outerAvg = (o1 + o2 + o3 + o4) * 0.25;

    float lobe = clamp((uScaleRatio - 1.0) * 0.16, 0.0, 0.15);
    vec3 lanczos = innerAvg * (1.0 + lobe) - outerAvg * lobe;

    // Strict anti-ringing clamp against inner neighborhood envelope
    vec3 mn = min(c0, min(min(q1, q2), min(q3, q4)));
    vec3 mx = max(c0, max(max(q1, q2), max(q3, q4)));
    return clamp(lanczos, mn * 0.97, mx * 1.03);
}

void main() {
    vec2 outStep = max(uOutTexelSize, uTexelSize);
    vec2 dx = vec2(outStep.x, 0.0);
    vec2 dy = vec2(0.0, outStep.y);

    float outAlpha = texture(uSceneTex, vUv).a;
    vec3 c  = sampleReconstructed(vUv);
    vec3 n  = sampleReconstructed(vUv + dy);
    vec3 s  = sampleReconstructed(vUv - dy);
    vec3 e  = sampleReconstructed(vUv + dx);
    vec3 w  = sampleReconstructed(vUv - dx);

    vec3 ne = texture(uSceneTex, vUv + dx + dy).rgb;
    vec3 nw = texture(uSceneTex, vUv - dx + dy).rgb;
    vec3 se = texture(uSceneTex, vUv + dx - dy).rgb;
    vec3 sw = texture(uSceneTex, vUv - dx - dy).rgb;

    // Stage 2: FXAA-Lite Edge-Directed Anti-Aliasing on high-contrast diagonal silhouettes
    float lC  = luma(c);
    float lNW = luma(nw);
    float lNE = luma(ne);
    float lSW = luma(sw);
    float lSE = luma(se);
    float lMin = min(lC, min(min(lNW, lNE), min(lSW, lSE)));
    float lMax = max(lC, max(max(lNW, lNE), max(lSW, lSE)));
    float edgeRange = lMax - lMin;
    vec3 baseCol = c;
    if (edgeRange > max(0.045, lMax * 0.12)) {
        vec2 dir;
        dir.x = -((lNW + lNE) - (lSW + lSE));
        dir.y =  ((lNW + lSW) - (lNE + lSE));
        float dirReduce = max((lNW + lNE + lSW + lSE) * 0.03125, 0.0078125);
        float rcpDirMin = 1.0 / (min(abs(dir.x), abs(dir.y)) + dirReduce);
        dir = clamp(dir * rcpDirMin, vec2(-2.0), vec2(2.0)) * outStep;
        vec3 aaA = 0.5 * (
            texture(uSceneTex, vUv + dir * (1.0 / 3.0 - 0.5)).rgb +
            texture(uSceneTex, vUv + dir * (2.0 / 3.0 - 0.5)).rgb
        );
        float lA = luma(aaA);
        if (lA >= lMin && lA <= lMax) {
            // Subtle edge blend (stronger when not supersampled, light polish when 2x SSAA)
            float aaAmt = mix(0.42, 0.16, clamp(uScaleRatio - 1.0, 0.0, 1.0));
            baseCol = mix(c, aaA, aaAmt);
        }
    }

    // Stage 3: Dual-Frequency Output-Grid Contrast-Adaptive Sharpening (CAS)
    vec3 mnRgb = min(min(min(n, s), min(e, w)), baseCol);
    vec3 mxRgb = max(max(max(n, s), max(e, w)), baseCol);
    vec3 mnRgb2 = min(mnRgb, min(min(ne, nw), min(se, sw)));
    vec3 mxRgb2 = max(mxRgb, max(max(ne, nw), max(se, sw)));
    mnRgb = (mnRgb + mnRgb2) * 0.5;
    mxRgb = (mxRgb + mxRgb2) * 0.5;

    float sharpAmt = clamp(uSharpness, 0.0, 1.0);
    vec3 rcpMx = 1.0 / max(mxRgb, vec3(0.0001));
    vec3 amp = sqrt(clamp(min(mnRgb, 1.0 - mxRgb) * rcpMx, 0.0, 1.0));

    float peak = -1.0 / mix(8.0, 4.4, sharpAmt);
    vec3 weight = amp * peak * clamp(sharpAmt * 1.12, 0.0, 0.92);
    vec3 rcpWeight = 1.0 / (1.0 + 4.0 * weight);

    vec3 sharp = (baseCol + (n + s + e + w) * weight) * rcpWeight;
    sharp = clamp(sharp, mnRgb * 0.96, mxRgb * 1.04);

    // Mid-Frequency Local Micro-Contrast Clarity (restores fine 3D depth that survives MP4 4:2:0)
    vec3 localAvg = (n + s + e + w) * 0.175 + (ne + nw + se + sw) * 0.075;
    vec3 highPass = sharp - localAvg;
    float hpMask = smoothstep(0.005, 0.12, abs(luma(highPass)));
    float detailStrength = clamp(uDetailClarity, 0.0, 1.0) * 0.34;
    vec3 outCol = sharp + highPass * (detailStrength * hpMask);

    // Green Screen Chroma-Key Guardrail: keep pure #00FF00 background pixels 100% untouched (zero vignette/dither/grade)
    if (uGreenScreen == 1) {
        float greenDom = c.g - max(c.r, c.b);
        if (greenDom > 0.72 && c.r < 0.06 && c.b < 0.06) {
            fragColor = vec4(0.0, 1.0, 0.0, outAlpha);
            return;
        }
        fragColor = vec4(clamp(outCol, 0.0, 1.0), outAlpha);
        return;
    }

    // Stage 4a: Controllable Multi-Tap Soft Bloom (zero cost at uBloomIntensity == 0, bypassed in Green Screen)
    float userBloom = clamp(uBloomIntensity, 0.0, 1.0);
    if (userBloom > 0.005) {
        vec2 bStep = outStep * 2.5;
        vec3 s0 = max(c - vec3(0.72), vec3(0.0));
        vec3 s1 = max(texture(uSceneTex, vUv + vec2( bStep.x, 0.0)).rgb - vec3(0.72), vec3(0.0));
        vec3 s2 = max(texture(uSceneTex, vUv - vec2( bStep.x, 0.0)).rgb - vec3(0.72), vec3(0.0));
        vec3 s3 = max(texture(uSceneTex, vUv + vec2(0.0,  bStep.y)).rgb - vec3(0.72), vec3(0.0));
        vec3 s4 = max(texture(uSceneTex, vUv - vec2(0.0,  bStep.y)).rgb - vec3(0.72), vec3(0.0));
        vec3 s5 = max(texture(uSceneTex, vUv + bStep * 1.5).rgb - vec3(0.72), vec3(0.0));
        vec3 s6 = max(texture(uSceneTex, vUv - bStep * 1.5).rgb - vec3(0.72), vec3(0.0));
        vec3 s7 = max(texture(uSceneTex, vUv + vec2( bStep.x, -bStep.y) * 1.5).rgb - vec3(0.72), vec3(0.0));
        vec3 s8 = max(texture(uSceneTex, vUv + vec2(-bStep.x,  bStep.y) * 1.5).rgb - vec3(0.72), vec3(0.0));
        vec3 softHalo = (s0 * 2.0 + s1 + s2 + s3 + s4 + (s5 + s6 + s7 + s8) * 0.75) * (0.14 * userBloom);
        outCol = clamp(outCol + softHalo, 0.0, 1.0);
    }

    // Stage 4b: Optional Pro Cinema Polish (ACES Filmic grade + highlight glow + subtle 12% cinema vignette)
    if (uCinemaTone == 1) {
        // Soft highlight sheen from bright specular taps without washing out shadows
        vec3 b0 = max(c  - vec3(0.86), vec3(0.0));
        vec3 b1 = max(n  - vec3(0.86), vec3(0.0));
        vec3 b2 = max(s  - vec3(0.86), vec3(0.0));
        vec3 b3 = max(e  - vec3(0.86), vec3(0.0));
        vec3 b4 = max(w  - vec3(0.86), vec3(0.0));
        vec3 b5 = max(ne - vec3(0.86), vec3(0.0));
        vec3 b6 = max(nw - vec3(0.86), vec3(0.0));
        vec3 b7 = max(se - vec3(0.86), vec3(0.0));
        vec3 b8 = max(sw - vec3(0.86), vec3(0.0));
        vec3 bloomGlow = (b0 * 2.0 + b1 + b2 + b3 + b4 + (b5 + b6 + b7 + b8) * 0.6) * (0.022);
        outCol = clamp(outCol + bloomGlow, 0.0, 1.0);

        // Single-pass filmic tone mapping is already applied in MESH_FRAGMENT_SHADER;
        // avoid redundant second AgX/ACES boost so midtones and night scenes stay true-color.

        // Subtle vibrance boost (compensates for MP4 YUV 4:2:0 chroma subsampling)
        float lum = luma(outCol);
        float maxC = max(outCol.r, max(outCol.g, outCol.b));
        float minC = min(outCol.r, min(outCol.g, outCol.b));
        float sat = maxC - minC;
        float vibBoost = (1.0 - sat) * 0.08;
        outCol = clamp(mix(vec3(lum), outCol, 1.0 + vibBoost), 0.0, 1.0);

        // Subtle cinema edge vignette (~12% corner darkening, bypassed in Green Screen mode)
        vec2 vCentered = (vUv - vec2(0.5)) * vec2(1.15, 1.0);
        float vig = 1.0 - smoothstep(0.42, 1.18, length(vCentered)) * 0.12;
        outCol *= vig;
    }

    // Stage 4c: Pro Color Grading (Exposure, Contrast, Saturation, Temperature; strictly bypassed in Green Screen via early return)
    outCol *= exp2(clamp(uGradeExposure, -2.0, 2.0));
    outCol = (outCol - vec3(0.5)) * clamp(uGradeContrast, 0.5, 1.8) + vec3(0.5);
    float gradeLum = luma(outCol);
    outCol = mix(vec3(gradeLum), outCol, clamp(uGradeSaturation, 0.0, 2.0));
    float gradeTemp = clamp(uGradeTemperature, -1.0, 1.0);
    outCol.r *= (1.0 + gradeTemp * 0.16);
    outCol.g *= (1.0 + gradeTemp * 0.03);
    outCol.b *= (1.0 - gradeTemp * 0.16);
    outCol = clamp(outCol, 0.0, 1.0);

    // Stage 4d: User Cinematic Vignette (0..1 radial edge darkening; strictly bypassed in Green Screen via early return)
    float userVig = clamp(uVignetteStrength, 0.0, 1.0);
    if (userVig > 0.004) {
        vec2 vC = (vUv - vec2(0.5)) * vec2(1.12, 1.0);
        float radial = smoothstep(0.32, 1.15, length(vC));
        outCol *= clamp(1.0 - radial * userVig * 0.85, 0.08, 1.0);
    }

    // Stage 4e: Anime Impact Frames (strictly bypassed in Green Screen via early return above)
    if (uImpactMode == 1 || uImpactMode == 2) {
        vec2 dp = vUv - uImpactHitUv;
        float dist = length(dp);
        float ang = atan(dp.y, dp.x);
        float rayA = sin(ang * 28.0 + 0.7) * 0.5 + 0.5;
        float rayB = sin(ang * 52.0 - 1.3) * 0.5 + 0.5;
        float spike = smoothstep(0.68, 0.94, rayA * 0.65 + rayB * 0.35) * smoothstep(0.06, 0.42, dist);
        if (uImpactSafeMode == 1) {
            if (uImpactMode == 1) {
                outCol *= 0.62;
            } else {
                outCol = mix(outCol, vec3(0.96, 0.94, 0.88), 0.38);
            }
            if (uImpactRadialLines == 1) {
                outCol = mix(outCol, vec3(0.98, 0.96, 0.92), spike * 0.28);
            }
        } else if (uImpactMode == 1) {
            outCol *= 0.16;
            if (uImpactRadialLines == 1) {
                outCol = mix(outCol, vec3(1.0), spike * 0.35);
            }
        } else {
            float bw = smoothstep(0.38, 0.46, luma(outCol));
            vec3 ink = vec3(bw);
            if (uImpactRadialLines == 1) {
                float inkLine = smoothstep(0.70, 0.92, rayA * 0.6 + rayB * 0.4) * smoothstep(0.08, 0.40, dist);
                ink = mix(ink, vec3(1.0 - bw), inkLine * 0.82);
            }
            outCol = ink;
        }
        outCol = clamp(outCol, 0.0, 1.0);
    }

    // Stage 5: Interleaved Gradient Noise Triangular Sub-LSB Dithering (zero 8-bit banding)
    float r1 = ign(gl_FragCoord.xy);
    float r2 = ign(gl_FragCoord.xy + vec2(5.588238, 7.123456));
    float dither = (r1 + r2 - 1.0) * (0.65 / 255.0);

    fragColor = vec4(clamp(outCol + vec3(dither), 0.0, 1.0), outAlpha);
}
"""

    /**
     * 60 FPS Fresnel-faded Volumetric God-Ray Light Beam shader.
     * Rendered in a dedicated additive pass (GL_SRC_ALPHA, GL_ONE, depth-write off) and bypassed
     * automatically when Green Screen mode is enabled to preserve #00FF00 purity.
     */
    const val LIGHT_BEAM_VERTEX_SHADER = """#version 300 es
precision highp float;

layout(location = 0) in vec3 aPosition;
layout(location = 1) in vec3 aNormal;
layout(location = 2) in vec2 aTexCoord;

uniform mat4 uModel;
uniform mat3 uNormalMatrix;
uniform mat4 uView;
uniform mat4 uProjection;

out vec3 vWorldPos;
out vec3 vWorldNormal;
out vec2 vUv;

void main() {
    vec4 worldPos = uModel * vec4(aPosition, 1.0);
    vWorldPos = worldPos.xyz;
    vec3 n = uNormalMatrix * aNormal;
    float nLen = length(n);
    vWorldNormal = (nLen > 0.0001) ? (n / nLen) : vec3(0.0, 1.0, 0.0);
    vUv = aTexCoord;
    gl_Position = uProjection * uView * worldPos;
}
"""

    const val LIGHT_BEAM_FRAGMENT_SHADER = """#version 300 es
precision highp float;

in vec3 vWorldPos;
in vec3 vWorldNormal;
in vec2 vUv;

uniform vec3 uCameraPos;
uniform vec3 uBeamColor;
uniform float uBeamIntensity;
uniform float uBeamSoftness;
uniform float uTime;

out vec4 fragColor;

void main() {
    vec3 N = normalize(vWorldNormal);
    vec3 V = normalize(uCameraPos - vWorldPos);
    float ndotv = abs(dot(N, V));
    float softness = clamp(uBeamSoftness, 0.35, 5.0);
    // Edge Fresnel falloff: brightest through the core of the cone, fading softly to 0 at silhouettes
    float edgeFade = pow(clamp(ndotv, 0.0, 1.0), softness);

    // Smooth vertical tip-to-base fade along UV.y (0 = radiant source, 1 = wide far end)
    float tipFade = smoothstep(0.0, 0.14, vUv.y);
    float baseFade = 1.0 - smoothstep(0.32, 1.0, vUv.y);
    float verticalFade = tipFade * baseFade * baseFade;

    // Subtle deterministic atmospheric dust-shaft shimmer
    float rays = 0.86 + 0.14 * sin(vUv.x * 18.8495559 + uTime * 0.45) * cos(vUv.y * 6.2831853 - uTime * 0.32);

    float alpha = clamp(edgeFade * verticalFade * clamp(uBeamIntensity, 0.0, 2.5) * rays * 0.72, 0.0, 0.92);
    if (alpha <= 0.002) {
        discard;
    }
    vec3 col = max(uBeamColor, vec3(0.0)) * (0.85 + 0.35 * (1.0 - vUv.y));
    fragColor = vec4(col, alpha);
}
"""

    /**
     * Phase 4B: Lightweight 60 FPS Live Viewport Cinematic Vignette Overlay shader.
     * Pairs with [POST_CLARITY_VERTEX_SHADER]. Strictly skipped when Green Screen is active or strength <= 0.004.
     */
    const val VIGNETTE_OVERLAY_FRAGMENT_SHADER = """#version 300 es
precision mediump float;

in vec2 vUv;
uniform float uVignetteStrength;
uniform int uImpactMode;
uniform vec2 uImpactHitUv;
uniform int uImpactRadialLines;
uniform int uImpactSafeMode;

out vec4 fragColor;

void main() {
    float s = clamp(uVignetteStrength, 0.0, 1.0);
    vec2 vC = (vUv - vec2(0.5)) * vec2(1.12, 1.0);
    float radial = smoothstep(0.32, 1.15, length(vC));
    float vigAlpha = clamp(radial * s * 0.85, 0.0, 0.92);
    vec3 col = vec3(0.0);
    float alpha = vigAlpha;

    if (uImpactMode == 1 || uImpactMode == 2) {
        vec2 dp = vUv - uImpactHitUv;
        float dist = length(dp);
        float ang = atan(dp.y, dp.x);
        float rayA = sin(ang * 28.0 + 0.7) * 0.5 + 0.5;
        float rayB = sin(ang * 52.0 - 1.3) * 0.5 + 0.5;
        float spike = (uImpactRadialLines == 1)
            ? smoothstep(0.68, 0.94, rayA * 0.65 + rayB * 0.35) * smoothstep(0.06, 0.42, dist)
            : 0.0;
        if (uImpactSafeMode == 1) {
            vec3 tint = (uImpactMode == 1) ? vec3(0.05, 0.05, 0.08) : vec3(0.96, 0.94, 0.88);
            float tA = (uImpactMode == 1) ? 0.38 : 0.36;
            col = mix(tint, vec3(0.98, 0.96, 0.92), spike * 0.5);
            alpha = max(alpha, clamp(tA + spike * 0.18, 0.0, 0.72));
        } else if (uImpactMode == 1) {
            col = mix(vec3(0.0), vec3(1.0), spike * 0.65);
            alpha = max(alpha, clamp(0.82, 0.0, 0.94));
        } else {
            float flashMask = smoothstep(0.0, 0.55, dist);
            col = mix(vec3(1.0), vec3(0.06), spike * 0.85);
            alpha = max(alpha, clamp(0.76 * (1.0 - flashMask * 0.18) + spike * 0.2, 0.0, 0.92));
        }
    }

    if (alpha <= 0.002) {
        discard;
    }
    fragColor = vec4(col, alpha);
}
"""

    /**
     * Phase 4B: 60 FPS Procedural Animated Water Lake shader (0 MB extra textures, deterministic uTimeSeconds).
     * Combines subtle dual-octave Gerstner-style wave displacement, scrolling dual-octave ripple normals,
     * Fresnel sky/horizon reflection, deep-to-shallow water tint, and crisp directional sun specular sparkle.
     */
    const val WATER_LAKE_VERTEX_SHADER = """#version 300 es
precision highp float;

layout(location = 0) in vec3 aPosition;
layout(location = 1) in vec3 aNormal;
layout(location = 2) in vec2 aTexCoord;

uniform mat4 uModel;
uniform mat4 uView;
uniform mat4 uProjection;
uniform float uTimeSeconds;
uniform float uWaveSpeed;
uniform float uWaveHeight;

out vec3 vWorldPos;
out vec2 vUv;

void main() {
    vec4 wp = uModel * vec4(aPosition, 1.0);
    float t = uTimeSeconds * max(uWaveSpeed, 0.0);
    float h = clamp(uWaveHeight, 0.0, 0.5);
    // Subtle deterministic dual-octave wave height undulation (100% Preview-to-MP4 parity)
    float w1 = sin(wp.x * 1.15 + wp.z * 0.55 + t * 1.85);
    float w2 = cos(wp.z * 1.65 - wp.x * 0.72 - t * 1.42);
    wp.y += h * (w1 * 0.58 + w2 * 0.42);
    vWorldPos = wp.xyz;
    vUv = aTexCoord;
    gl_Position = uProjection * uView * wp;
}
"""

    const val WATER_LAKE_FRAGMENT_SHADER = """#version 300 es
precision highp float;

in vec3 vWorldPos;
in vec2 vUv;

uniform vec3 uCameraPos;
uniform float uTimeSeconds;
uniform float uWaveSpeed;
uniform float uWaveHeight;
uniform vec3 uDeepColor;
uniform vec3 uShallowColor;
uniform vec3 uSkyZenithColor;
uniform vec3 uSkyHorizonColor;
uniform vec3 uSunColor;
uniform vec3 uSunDir;
uniform int uFogEnabled;
uniform vec3 uFogColor;
uniform float uFogDistance;
uniform float uFogOpacity;
uniform int uSelected;

out vec4 fragColor;

void main() {
    float t = uTimeSeconds * max(uWaveSpeed, 0.0);
    float amp = clamp(uWaveHeight, 0.0, 0.5) * 1.85 + 0.045;
    vec2 p = vWorldPos.xz;

    // Dual-octave scrolling analytical sine/Gerstner ripple derivatives (zero texture fetches)
    float ph1 = p.x * 1.45 + p.y * 0.65 + t * 1.95;
    float ph2 = p.y * 2.15 - p.x * 0.95 - t * 1.55;
    float ph3 = (p.x + p.y) * 3.85 + t * 2.75;
    float ph4 = (p.x * 2.9 - p.y * 3.4) - t * 2.35;

    float dHx = (cos(ph1) * 1.45 * 0.42 + sin(ph2) * 0.95 * 0.33 + cos(ph3) * 3.85 * 0.14 - sin(ph4) * 2.9 * 0.11) * amp;
    float dHz = (cos(ph1) * 0.65 * 0.42 - sin(ph2) * 2.15 * 0.33 + cos(ph3) * 3.85 * 0.14 + sin(ph4) * 3.4 * 0.11) * amp;
    vec3 N = normalize(vec3(-dHx, 1.0, -dHz));

    vec3 V = normalize(uCameraPos - vWorldPos);
    float ndotv = max(dot(N, V), 0.0);
    // Fresnel sky/horizon reflection factor
    float fresnel = clamp(0.06 + 0.94 * pow(1.0 - ndotv, 3.0), 0.0, 1.0);

    // Shallow edge tint near lake perimeter + subtle sunlit crest variation
    vec2 edgeD = min(vUv, vec2(1.0) - vUv);
    float shoreFactor = 1.0 - smoothstep(0.02, 0.22, min(edgeD.x, edgeD.y));
    float rippleCrest = clamp(0.5 + 0.5 * (sin(ph1) * 0.6 + cos(ph2) * 0.4), 0.0, 1.0);
    vec3 waterBody = mix(uDeepColor, uShallowColor, clamp(shoreFactor * 0.68 + (1.0 - ndotv) * 0.22 + rippleCrest * 0.14, 0.0, 1.0));

    // Sky reflection gradient sampled from reflected ray elevation
    vec3 R = reflect(-V, N);
    float reflElev = clamp(R.y * 1.35, 0.0, 1.0);
    vec3 skyRefl = mix(uSkyHorizonColor, uSkyZenithColor, pow(reflElev, 0.72));

    vec3 col = mix(waterBody, skyRefl, fresnel * 0.78);

    // Crisp directional sun specular sparkle (tight sun glint + soft glisten halo)
    vec3 L = normalize(uSunDir);
    vec3 H = normalize(L + V);
    float ndoth = max(dot(N, H), 0.0);
    float sparkleCore = pow(ndoth, 180.0) * 1.65;
    float sparkleSheen = pow(ndoth, 28.0) * 0.24;
    float sunVis = smoothstep(-0.08, 0.18, L.y);
    col += uSunColor * (sparkleCore + sparkleSheen) * sunVis;

    // Gentle shoreline foam shimmer right along outer rim
    float foam = shoreFactor * smoothstep(0.55, 0.95, rippleCrest) * 0.16;
    col = mix(col, vec3(0.92, 0.97, 1.0), foam);

    // Match scene atmospheric distance fog
    if (uFogEnabled == 1) {
        float dist = length(uCameraPos - vWorldPos);
        float fogRange = max(uFogDistance, 4.0);
        float fogFactor = clamp((dist / fogRange) * clamp(uFogOpacity, 0.0, 1.0), 0.0, 0.88);
        col = mix(col, uFogColor, fogFactor);
    }

    if (uSelected == 1) {
        col = mix(col, vec3(0.98, 0.62, 0.18), 0.16);
    }

    float alpha = clamp(mix(0.84, 0.97, fresnel) + shoreFactor * 0.06, 0.78, 0.98);
    fragColor = vec4(clamp(col, 0.0, 1.0), alpha);
}
"""

    // Phase F: Instanced Camera-Facing Billboard GPU VFX Particle Shader (<= 2,000 particles)
    val VFX_PARTICLE_VERTEX_SHADER = """#version 300 es
precision highp float;

layout(location = 0) in vec2 aCorner;
layout(location = 1) in vec4 aInstPosSize;
layout(location = 2) in vec4 aInstColor;

uniform mat4 uViewProj;
uniform vec3 uCameraRight;
uniform vec3 uCameraUp;

out vec2 vUv;
out vec4 vColor;

void main() {
    float sz = max(aInstPosSize.w, 0.005);
    vec3 worldPos = aInstPosSize.xyz
        + uCameraRight * (aCorner.x * sz)
        + uCameraUp * (aCorner.y * sz);
    vUv = aCorner * 0.5 + 0.5;
    vColor = aInstColor;
    gl_Position = uViewProj * vec4(worldPos, 1.0);
}
"""

    val VFX_PARTICLE_FRAGMENT_SHADER = """#version 300 es
precision mediump float;

in vec2 vUv;
in vec4 vColor;

out vec4 fragColor;

void main() {
    vec2 d = vUv - vec2(0.5);
    float dist2 = dot(d, d) * 4.0;
    if (dist2 >= 1.0) discard;
    float soft = (1.0 - dist2);
    float radial = soft * soft;
    float alpha = vColor.a * radial;
    if (alpha < 0.008) discard;
    fragColor = vec4(vColor.rgb, alpha);
}
"""

    fun compileProgram(vertexSrc: String, fragmentSrc: String): Int {
        val vs = compileShader(GLES30.GL_VERTEX_SHADER, vertexSrc)
        val fs = compileShader(GLES30.GL_FRAGMENT_SHADER, fragmentSrc)
        if (vs == 0 || fs == 0) {
            if (vs != 0) GLES30.glDeleteShader(vs)
            if (fs != 0) GLES30.glDeleteShader(fs)
            return 0
        }
        val prog = GLES30.glCreateProgram()
        GLES30.glAttachShader(prog, vs)
        GLES30.glAttachShader(prog, fs)
        GLES30.glLinkProgram(prog)
        val status = IntArray(1)
        GLES30.glGetProgramiv(prog, GLES30.GL_LINK_STATUS, status, 0)
        GLES30.glDeleteShader(vs)
        GLES30.glDeleteShader(fs)
        if (status[0] == 0) {
            Log.e(TAG, "Program link error: ${GLES30.glGetProgramInfoLog(prog)}")
            GLES30.glDeleteProgram(prog)
            return 0
        }
        return prog
    }

    // Phase 6A: Fullscreen Triangle Vertex Shader (shared by SSAO, Bilateral Blur, Composite & PiP Border)
    const val SSAO_VERTEX_SHADER = """#version 300 es
precision highp float;

out vec2 vUv;

void main() {
    vec2 verts[3] = vec2[3](
        vec2(-1.0, -1.0),
        vec2( 3.0, -1.0),
        vec2(-1.0,  3.0)
    );
    vec2 pos = verts[gl_VertexID];
    vUv = pos * 0.5 + 0.5;
    gl_Position = vec4(pos, 0.0, 1.0);
}
"""

    // Phase 6A: Half-resolution depth-based Screen-Space Ambient Occlusion (SSAO)
    const val SSAO_FRAGMENT_SHADER = """#version 300 es
precision highp float;

in vec2 vUv;

uniform sampler2D uDepthTex;
uniform vec2 uTexelSize;
uniform float uSsaoStrength;
uniform float uSsaoRadius;
uniform float uNear;
uniform float uFar;
uniform int uGreenScreen;

out vec4 fragColor;

float linearizeDepth(float depth) {
    float z = depth * 2.0 - 1.0;
    float nearP = max(uNear, 0.01);
    float farP = max(uFar, nearP + 1.0);
    return (2.0 * nearP * farP) / max(farP + nearP - z * (farP - nearP), 0.0001);
}

const vec2 SSAO_RING[12] = vec2[12](
    vec2( 1.00,  0.00), vec2( 0.50,  0.86), vec2(-0.50,  0.86),
    vec2(-1.00,  0.00), vec2(-0.50, -0.86), vec2( 0.50, -0.86),
    vec2( 0.35,  0.35), vec2(-0.35,  0.35), vec2(-0.35, -0.35),
    vec2( 0.35, -0.35), vec2( 0.00,  0.62), vec2( 0.00, -0.62)
);

void main() {
    if (uGreenScreen == 1 || uSsaoStrength <= 0.005) {
        fragColor = vec4(1.0);
        return;
    }
    float centerDepth = texture(uDepthTex, vUv).r;
    if (centerDepth >= 0.9999) {
        fragColor = vec4(1.0);
        return;
    }
    float centerLin = linearizeDepth(centerDepth);
    float strength = clamp(uSsaoStrength, 0.0, 1.0);
    float radiusPx = clamp(uSsaoRadius, 0.1, 2.0) * 14.0 / max(sqrt(centerLin * 0.35 + 1.0), 0.65);
    float angle = fract(52.9829189 * fract(dot(gl_FragCoord.xy, vec2(0.06711056, 0.00583715)))) * 6.2831853;
    float ca = cos(angle);
    float sa = sin(angle);
    mat2 rot = mat2(ca, -sa, sa, ca);

    float occ = 0.0;
    float rangeScale = clamp(uSsaoRadius, 0.1, 2.0) * 1.35;
    float bias = 0.03 + centerLin * 0.004;
    for (int i = 0; i < 12; i++) {
        vec2 offUv = (rot * SSAO_RING[i]) * (radiusPx * uTexelSize);
        float sampleDepth = texture(uDepthTex, clamp(vUv + offUv, vec2(0.001), vec2(0.999))).r;
        float sampleLin = linearizeDepth(sampleDepth);
        float diff = centerLin - sampleLin;
        float inRange = smoothstep(0.0, 1.0, rangeScale / max(abs(diff), 0.001));
        occ += (diff > bias ? 1.0 : 0.0) * inRange;
    }
    occ /= 12.0;
    float ao = clamp(1.0 - occ * strength * 0.92, 0.25, 1.0);
    fragColor = vec4(ao, ao, ao, 1.0);
}
"""

    // Phase 6A: Separable edge-preserving bilateral blur for SSAO
    const val SSAO_BLUR_FRAGMENT_SHADER = """#version 300 es
precision highp float;

in vec2 vUv;

uniform sampler2D uAoTex;
uniform sampler2D uDepthTex;
uniform vec2 uDirection;
uniform vec2 uTexelSize;

out vec4 fragColor;

void main() {
    float centerAo = texture(uAoTex, vUv).r;
    float centerD = texture(uDepthTex, vUv).r;
    float sum = centerAo * 0.26;
    float wSum = 0.26;
    vec2 stepUv = uDirection * uTexelSize * 1.5;

    for (int i = -2; i <= 2; i++) {
        if (i == 0) continue;
        vec2 suv = clamp(vUv + stepUv * float(i), vec2(0.001), vec2(0.999));
        float sAo = texture(uAoTex, suv).r;
        float sD = texture(uDepthTex, suv).r;
        float depthWeight = exp(-abs(sD - centerD) * 420.0);
        float spatial = (abs(i) == 1) ? 0.22 : 0.15;
        float w = spatial * depthWeight;
        sum += sAo * w;
        wSum += w;
    }
    float blurred = clamp(sum / max(wSum, 0.0001), 0.25, 1.0);
    fragColor = vec4(blurred, blurred, blurred, 1.0);
}
"""

    // Phase 6A: Multiplicative SSAO composite pass (100% pure white bypass in Green Screen)
    const val SSAO_COMPOSITE_FRAGMENT_SHADER = """#version 300 es
precision highp float;

in vec2 vUv;

uniform sampler2D uAoTex;
uniform int uGreenScreen;

out vec4 fragColor;

void main() {
    if (uGreenScreen == 1) {
        fragColor = vec4(1.0);
        return;
    }
    float ao = clamp(texture(uAoTex, vUv).r, 0.25, 1.0);
    fragColor = vec4(ao, ao, ao, 1.0);
}
"""

    // Phase 6A: Crisp 2px Live Cinema Camera PiP inset border overlay
    const val PIP_BORDER_FRAGMENT_SHADER = """#version 300 es
precision highp float;

uniform vec4 uPipRectPx;     // (minX, minY, maxX, maxY) in GL pixel coords
uniform vec4 uBorderColor;
uniform float uThicknessPx;

out vec4 fragColor;

void main() {
    vec2 p = gl_FragCoord.xy;
    float t = max(uThicknessPx, 1.0);
    bool inOuter = p.x >= (uPipRectPx.x - t) && p.x <= (uPipRectPx.z + t) &&
                   p.y >= (uPipRectPx.y - t) && p.y <= (uPipRectPx.w + t);
    bool inInner = p.x >= uPipRectPx.x && p.x <= uPipRectPx.z &&
                   p.y >= uPipRectPx.y && p.y <= uPipRectPx.w;
    if (!inOuter || inInner) {
        discard;
    }
    fragColor = uBorderColor;
}
"""

    /**
     * Phase 7A: 3-Tone Hard-Edge Stylized VFX Vertex Shader (100% procedural, zero extra textures).
     * Drives dual-mask scrolling erosion, Fresnel rim readability, and Body->Heat->Embers dissolve.
     */
    const val STYLIZED_VFX_VERTEX_SHADER = """#version 300 es
precision highp float;

layout(location = 0) in vec3 aPosition;
layout(location = 1) in vec3 aNormal;
layout(location = 2) in vec2 aTexCoord;

uniform mat4 uModel;
uniform mat3 uNormalMatrix;
uniform mat4 uView;
uniform mat4 uProjection;
uniform float uTimeSeconds;
uniform float uScrollSpeed;
uniform float uErosion;

out vec3 vWorldPos;
out vec3 vWorldNormal;
out vec3 vLocalPos;
out vec2 vUv;

void main() {
    float t = uTimeSeconds * max(uScrollSpeed, 0.35);
    float waveA = sin(aPosition.y * 5.2 - t * 3.8 + aPosition.x * 3.1);
    float waveB = cos(aPosition.z * 4.7 + t * 2.9 - aPosition.y * 2.6);
    float rippleAmp = clamp(uErosion, 0.05, 0.85) * 0.085;
    vec3 displacedPos = aPosition + normalize(aNormal + vec3(0.0, 0.0001, 0.0)) * ((waveA * 0.6 + waveB * 0.4) * rippleAmp);
    vec4 worldPos = uModel * vec4(displacedPos, 1.0);
    vWorldPos = worldPos.xyz;
    vLocalPos = displacedPos;
    vec3 n = uNormalMatrix * aNormal;
    float nLen = length(n);
    vWorldNormal = (nLen > 0.0001) ? (n / nLen) : vec3(0.0, 1.0, 0.0);
    vUv = aTexCoord;
    gl_Position = uProjection * uView * worldPos;
}
"""

    /**
     * Phase 7A: 3-Tone Hard-Edge Stylized VFX Fragment Shader.
     * Supports 2..4 quantized cel bands, dual-mask scrolling procedural noise erosion,
     * 3-channel dissolve (Body -> Heat -> Embers), and #00FF00 Green Screen safe hard-edge alpha.
     */
    const val STYLIZED_VFX_FRAGMENT_SHADER = """#version 300 es
precision highp float;

in vec3 vWorldPos;
in vec3 vWorldNormal;
in vec3 vLocalPos;
in vec2 vUv;

uniform vec3 uCameraPos;
uniform vec3 uCoreColor;
uniform vec3 uMidColor;
uniform vec3 uDeepColor;
uniform float uOpacity;
uniform float uTimeSeconds;
uniform float uErosion;
uniform float uScrollSpeed;
uniform float uEdgeHardness;
uniform float uDissolveProgress;
uniform float uDissolveStart;
uniform int uBands;
uniform int uSelected;
uniform int uGreenScreen;

out vec4 fragColor;

float vfxHash21(vec2 p) {
    vec2 q = fract(p * vec2(123.34, 456.21));
    q += dot(q, q + 45.32);
    return fract(q.x * q.y);
}

float vfxNoise(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    vec2 u = f * f * (3.0 - 2.0 * f);
    float a = vfxHash21(i);
    float b = vfxHash21(i + vec2(1.0, 0.0));
    float c = vfxHash21(i + vec2(0.0, 1.0));
    float d = vfxHash21(i + vec2(1.0, 1.0));
    return mix(mix(a, b, u.x), mix(c, d, u.x), u.y);
}

float vfxFbm(vec2 p) {
    float v = 0.0;
    float amp = 0.55;
    v += vfxNoise(p) * amp;
    p = p * 2.07 + vec2(1.7, 9.2);
    amp *= 0.5;
    v += vfxNoise(p) * amp;
    p = p * 2.13 + vec2(8.3, 2.8);
    amp *= 0.5;
    v += vfxNoise(p) * amp;
    return clamp(v, 0.0, 1.0);
}

void main() {
    vec3 N = normalize(vWorldNormal);
    vec3 V = normalize(uCameraPos - vWorldPos);
    float ndv = abs(dot(N, V));
    float fresnel = pow(clamp(1.0 - ndv, 0.0, 1.0), 2.2);

    float scroll = uTimeSeconds * uScrollSpeed;
    // Dual-mask procedural erosion: broad sweeping bands + fine counter-scrolling flame/energy detail
    vec2 uvA = vUv * vec2(3.5, 2.5) + vec2(scroll * 0.35, -scroll * 0.92);
    vec2 uvB = vUv * vec2(7.0, 5.0) + vec2(-scroll * 0.65, -scroll * 1.45) + vLocalPos.xz * 0.8;
    float maskA = vfxFbm(uvA);
    float maskB = vfxNoise(uvB);
    float dualMask = maskA * 0.68 + maskB * 0.32;

    float dStart = clamp(uDissolveStart, 0.1, 0.95);
    float dProg = clamp((uDissolveProgress - dStart) / max(1.0 - dStart, 0.05), 0.0, 1.0);
    float erosionThresh = clamp(uErosion * 0.55 + dProg * 0.95, 0.0, 1.05);
    float softW = mix(0.22, 0.025, clamp(uEdgeHardness, 0.1, 1.0));

    float alphaMask = smoothstep(erosionThresh - softW, erosionThresh + softW, dualMask + fresnel * 0.22);
    // Hard alpha discard keeps #00FF00 Green Screen edge keying pure
    if (alphaMask < 0.08 && uErosion > 0.02) {
        discard;
    }

    // Smooth anti-aliased 2..4 band anime plasma tone ramp (bright core -> saturated mid -> deep shade)
    float bands = float(clamp(uBands, 2, 4));
    float energy = clamp(ndv * 0.72 + (1.0 - fresnel) * 0.18 + dualMask * 0.42 - dProg * 0.35, 0.0, 1.0);
    float scaledEnergy = energy * bands;
    float bandIdx = floor(scaledEnergy);
    float smoothStepFrac = smoothstep(0.18, 0.82, fract(scaledEnergy));
    float stepped = clamp((bandIdx + smoothStepFrac) / max(bands - 1.0, 1.0), 0.0, 1.0);

    vec3 col;
    if (stepped >= 0.72) {
        col = mix(uMidColor, uCoreColor, smoothstep(0.72, 0.94, stepped));
    } else if (stepped >= 0.34) {
        col = mix(uDeepColor, uMidColor, smoothstep(0.34, 0.62, stepped));
    } else {
        col = uDeepColor;
    }

    // 3-channel dissolve transition: Body -> Hot rim heat -> Glowing ember specks
    float edgeBand = smoothstep(erosionThresh + softW * 2.8, erosionThresh, dualMask + fresnel * 0.22);
    vec3 heatColor = mix(uMidColor, uCoreColor, 0.76);
    vec3 emberColor = mix(uCoreColor, vec3(1.0, 0.62, 0.18), 0.35);
    float emberSpark = step(0.76, maskB) * dProg;
    col = mix(col, heatColor, clamp(edgeBand * (0.50 + dProg * 0.50), 0.0, 1.0));
    col = mix(col, emberColor, clamp(emberSpark * 0.85, 0.0, 1.0));

    // Incandescent core glow + soft Fresnel plasma corona for radiant additive stacking
    float corona = pow(clamp(1.0 - ndv, 0.0, 1.0), 2.0);
    float coreHot = smoothstep(0.55, 0.95, energy);
    col += uCoreColor * (coreHot * 0.38);
    col += mix(uMidColor, uCoreColor, 0.60) * (corona * 0.78);

    float finalAlpha = clamp(uOpacity * (uErosion > 0.02 ? alphaMask : 1.0), 0.0, 1.0);
    if (uGreenScreen == 1 && finalAlpha < 0.25) {
        discard;
    }
    fragColor = vec4(clamp(col, 0.0, 1.0), finalAlpha);
}
"""

    private fun compileShader(type: Int, src: String): Int {
        val shader = GLES30.glCreateShader(type)
        if (shader == 0) return 0
        GLES30.glShaderSource(shader, src)
        GLES30.glCompileShader(shader)
        val status = IntArray(1)
        GLES30.glGetShaderiv(shader, GLES30.GL_COMPILE_STATUS, status, 0)
        if (status[0] == 0) {
            Log.e(TAG, "Shader compile error: ${GLES30.glGetShaderInfoLog(shader)}")
            GLES30.glDeleteShader(shader)
            return 0
        }
        return shader
    }
}
