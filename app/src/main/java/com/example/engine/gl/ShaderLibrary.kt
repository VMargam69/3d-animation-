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

out vec4 fragColor;

void main() {
    float h = clamp(vUv.y + uHorizonShift, 0.0, 1.0);
    float horizonLine = 0.44;
    vec3 col;
    if (h >= horizonLine) {
        float t = clamp((h - horizonLine) / (1.0 - horizonLine), 0.0, 1.0);
        col = mix(uHorizonColor, uZenithColor, pow(t, 0.68));
    } else {
        float t = clamp((horizonLine - h) / horizonLine, 0.0, 1.0);
        col = mix(uHorizonColor * 0.72, uGroundColor, pow(t, 0.62));
    }
    float band = exp(-pow((h - horizonLine) * 6.5, 2.0));
    col += uSunColor * band * 0.22;
    vec2 sunUv = vec2(
        clamp(0.50 + uSunAzimuthShift, 0.08, 0.92),
        clamp(horizonLine + uSunElevShift - uHorizonShift, 0.12, 0.92)
    );
    float dSun = length((vUv - sunUv) * vec2(1.4, 1.0));
    float sunGlow = exp(-dSun * 6.0) * 0.38 + smoothstep(0.065, 0.024, dSun) * 0.42;
    col += uSunColor * sunGlow;
    fragColor = vec4(clamp(col, 0.0, 1.0), 1.0);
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
uniform mat4 uBoneMatrices[32];

void main() {
    vec4 localPos = vec4(aPosition, 1.0);
    if (uUseSkinning == 1) {
        ivec4 jIdx = ivec4(aJointIndices);
        float wSum = aJointWeights.x + aJointWeights.y + aJointWeights.z + aJointWeights.w;
        mat4 skinMat;
        if (wSum > 0.0001) {
            vec4 w = aJointWeights / wSum;
            skinMat =
                w.x * uBoneMatrices[clamp(jIdx.x, 0, 31)] +
                w.y * uBoneMatrices[clamp(jIdx.y, 0, 31)] +
                w.z * uBoneMatrices[clamp(jIdx.z, 0, 31)] +
                w.w * uBoneMatrices[clamp(jIdx.w, 0, 31)];
        } else {
            skinMat = uBoneMatrices[clamp(jIdx.x, 0, 31)];
        }
        localPos = skinMat * localPos;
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
uniform mat4 uBoneMatrices[32];

out vec3 vWorldPos;
out vec3 vWorldNormal;
out vec2 vTexCoord;
out vec3 vVertexColor;
out float vLocalHeight;
out vec4 vLightSpacePos;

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
                w.x * uBoneMatrices[clamp(jIdx.x, 0, 31)] +
                w.y * uBoneMatrices[clamp(jIdx.y, 0, 31)] +
                w.z * uBoneMatrices[clamp(jIdx.z, 0, 31)] +
                w.w * uBoneMatrices[clamp(jIdx.w, 0, 31)];
        } else {
            skinMat = uBoneMatrices[clamp(jIdx.x, 0, 31)];
        }
        localPos = skinMat * localPos;
        vec3 skinnedN = mat3(skinMat) * localNorm;
        float sLen = length(skinnedN);
        localNorm = (sLen > 0.0001) ? (skinnedN / sLen) : localNorm;
    }

    vec4 worldPos = uModel * localPos;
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

    const val MESH_FRAGMENT_SHADER = """#version 300 es
precision highp float;

in vec3 vWorldPos;
in vec3 vWorldNormal;
in vec2 vTexCoord;
in vec3 vVertexColor;
in float vLocalHeight;
in vec4 vLightSpacePos;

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

uniform int uHasShadowMap;
uniform sampler2D uShadowMap;
uniform vec3 uShadowLightDir; // Direction from surface toward primary shadow-casting light
uniform float uShadowTexelSize; // 1.0 / shadowMapResolution (1024 live, 2048 export)

uniform int uShadingMode; // 0 = Solid Clay, 1 = PBR Material, 2 = Wireframe, 3 = Toon
uniform int uUnlit;       // 1 = Unlit material / VFX plane / Horizon hills
uniform int uIsSelected;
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

uniform int uLightCount;
uniform vec3 uLightPos[4];
uniform vec3 uLightDir[4];       // Light forward emission direction in world space
uniform vec3 uLightColor[4];     // sRGB [0..1], converted to linear in shader
uniform float uLightIntensity[4];
uniform float uLightRange[4];
uniform vec2 uLightSpotCos[4];   // x = cos(innerAngle), y = cos(outerAngle)
uniform int uLightType[4];       // 0 = Point, 1 = Directional, 2 = Spot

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

vec3 applyAtmosphericFog(vec3 linearColor) {
    if (uFogEnabled == 0 || uFogOpacity <= 0.005) return linearColor;
    float dist = length(uCameraPos - vWorldPos);
    float fogStart = uFogDistance * 0.22;
    float fogFactor = clamp((dist - fogStart) / max(uFogDistance, 4.0), 0.0, 1.0);
    fogFactor = fogFactor * fogFactor * clamp(uFogOpacity, 0.0, 0.72);
    return mix(linearColor, uFogColor, fogFactor);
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

// Soft 3x3 PCF Directional Shadow Map sampling with slope-scaled bias
float computeShadowFactor(vec4 lightSpacePos, vec3 N, vec3 lightDir) {
    if (uHasShadowMap == 0) return 1.0;
    vec3 projCoords = lightSpacePos.xyz / max(lightSpacePos.w, 0.0001);
    projCoords = projCoords * 0.5 + 0.5;
    if (projCoords.z > 1.0 || projCoords.x < 0.0 || projCoords.x > 1.0 || projCoords.y < 0.0 || projCoords.y > 1.0) {
        return 1.0;
    }
    float ndl = max(dot(N, lightDir), 0.0);
    float bias = max(0.0028 * (1.0 - ndl), 0.0009);
    float texel = (uShadowTexelSize > 0.00001) ? uShadowTexelSize : (1.0 / 1024.0);
    vec2 texelSize = vec2(texel);
    float shadow = 0.0;
    for (int x = -1; x <= 1; x++) {
        for (int y = -1; y <= 1; y++) {
            float pcfDepth = texture(uShadowMap, projCoords.xy + vec2(float(x), float(y)) * texelSize).r;
            shadow += (projCoords.z - bias > pcfDepth) ? 1.0 : 0.0;
        }
    }
    shadow /= 9.0;
    vec2 edge = smoothstep(vec2(0.0), vec2(0.06), projCoords.xy) * smoothstep(vec2(0.0), vec2(0.06), 1.0 - projCoords.xy);
    float fade = edge.x * edge.y;
    return 1.0 - shadow * fade * 0.58;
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
    vec3 selectionOrange = srgbToLinear(SELECTION_ORANGE_SRGB);

    // Onion-skinning translucent ghost silhouette pass
    if (uGhostAlpha > 0.001) {
        float rim = pow(1.0 - max(dot(N, V), 0.0), 1.6);
        vec3 ghostCol = mix(uGhostColor * 0.65, uGhostColor * 1.25, rim);
        fragColor = vec4(ghostCol, uGhostAlpha * (0.45 + 0.55 * rim));
        return;
    }

    vec2 tiledUv = vTexCoord * uUvScale;

    // Decode sRGB inputs into linear space before lighting
    vec3 baseLinear = srgbToLinear((uUseVertexColors == 1) ? vVertexColor : uBaseColor);
    vec3 emissionLinear = srgbToLinear(uEmissionColor) * uEmissionStrength;

    // Sample albedo / media plane texture & evaluate BLACK / GREEN chroma-key transparency
    vec3 albedo = baseLinear;
    if (uHasTexture == 1) {
        vec4 texSample = texture(uTexture, tiledUv);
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

    float exposure = clamp(uExposure, 0.35, 2.8);

    // 1. UNLIT Mode (Material unlit toggle, Media/VFX planes, Distant Horizon Hills)
    if (uUnlit == 1) {
        vec3 unlitLinear = albedo * max(uEmissiveBoost, 1.0) + emissionLinear;
        if (uIsSelected == 1) {
            unlitLinear += selectionOrange * (0.18 + fresnelRim * 0.72);
        }
        unlitLinear = applyAtmosphericFog(unlitLinear);
        fragColor = vec4(linearToSrgb(acesToneMap(unlitLinear * exposure)), alpha);
        return;
    }

    // Normal map perturbation (active in Material and Toon modes)
    if (uShadingMode != 0 && uHasNormalMap == 1 && uNormalStrength > 0.001) {
        vec3 normalSample = texture(uNormalMap, tiledUv).rgb;
        N = perturbNormal(N, vWorldPos, tiledUv, normalSample, uNormalStrength);
        NdotV = max(dot(N, V), 0.001);
        fresnelRim = pow(1.0 - NdotV, 2.8);
    }

    // Subtle ground contact ambient occlusion so characters & props sit grounded on the stage
    float groundContactAo = mix(0.78, 1.0, smoothstep(0.0, 0.36, max(vLocalHeight, 0.0)));
    float shadowVis = computeShadowFactor(vLightSpacePos, N, normalize(uShadowLightDir));

    // 2. SOLID Clay Mode (uShadingMode == 0): neutral Blender-style sculpted clay matcap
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
        if (uIsSelected == 1) {
            clayLit += selectionOrange * (0.08 + fresnelRim * 0.75);
        }
        clayLit = applyAtmosphericFog(clayLit);
        fragColor = vec4(linearToSrgb(acesToneMap(clayLit * exposure)), alpha);
        return;
    }

    // Sample PBR Roughness & Metallic channel maps (stored linearly)
    float rough = clamp(uRoughness, 0.04, 1.0);
    if (uHasRoughnessMap == 1) {
        float rSample = texture(uRoughnessMap, tiledUv).g;
        rough = clamp(rSample * rough, 0.04, 1.0);
    }
    float metal = clamp(uMetallic, 0.0, 1.0);
    if (uHasMetallicMap == 1) {
        float mSample = texture(uMetallicMap, tiledUv).b;
        metal = clamp(mSample * max(metal, 0.25), 0.0, 1.0);
    }
    float sss = clamp(uSubsurface, 0.0, 1.0);

    // 3. Pro Toon / Cel Shading Mode (uShadingMode == 3)
    if (uShadingMode == 3) {
        vec3 celAccum = albedo * vec3(0.20, 0.22, 0.26) * groundContactAo;
        int count = clamp(uLightCount, 0, 4);
        if (count == 0) {
            vec3 L = normalize(uShadowLightDir);
            float ndl = dot(N, L) * shadowVis;
            float band = (ndl > 0.50) ? 1.05 : ((ndl > 0.08) ? 0.65 : 0.28);
            vec3 H = normalize(L + V);
            float toonSpec = smoothstep(0.91, 0.95, max(dot(N, H), 0.0)) * (1.0 - rough * 0.7) * 0.35;
            celAccum += (albedo * band + vec3(toonSpec)) * 1.15;
        } else {
            for (int i = 0; i < count; i++) {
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
                float band = (ndl > 0.48) ? 1.05 : ((ndl > 0.08) ? 0.62 : 0.22);
                vec3 H = normalize(L + V);
                float toonSpec = smoothstep(0.90, 0.95, max(dot(N, H), 0.0)) * (1.0 - rough * 0.72) * 0.38;
                vec3 lCol = srgbToLinear(uLightColor[i]) * uLightIntensity[i] * atten;
                vec3 specCol = mix(vec3(0.04), albedo, metal) + vec3(0.25) * (1.0 - metal);
                celAccum += (albedo * (1.0 - metal * 0.5) * band + specCol * toonSpec) * lCol * groundContactAo;
            }
        }
        float ink = smoothstep(0.16, 0.28, NdotV);
        vec3 celCol = (celAccum + emissionLinear) * mix(0.12, 1.0, ink);
        celCol += uRimWarmColor * fresnelRim * uRimWarmStrength * 0.45;
        if (uIsSelected == 1) {
            celCol += selectionOrange * (0.10 + fresnelRim * 0.85);
        }
        celCol = applyAtmosphericFog(celCol);
        fragColor = vec4(linearToSrgb(acesToneMap(celCol * exposure)), alpha);
        return;
    }

    // 4. Physically Accurate PBR Metallic-Roughness Shading (uShadingMode == 1)
    vec3 F0 = mix(vec3(0.04), albedo, metal);
    vec3 sssTint = vec3(0.95, 0.28, 0.16);

    // Sky-adaptive procedural IBL hemisphere diffuse + specular reflection + optional Reflection Map
    float hemi = N.y * 0.5 + 0.5;
    vec3 envDiffuse = mix(max(uSkyGroundLinear, vec3(0.08, 0.09, 0.12)), max(uSkyZenithLinear, vec3(0.26, 0.30, 0.38)), hemi);
    vec3 R = reflect(-V, N);
    float rHemi = R.y * 0.5 + 0.5;
    vec3 envSpecColor = mix(max(uSkyGroundLinear * 0.85, vec3(0.06, 0.07, 0.10)), max(uSkyZenithLinear * 1.45, vec3(0.45, 0.50, 0.64)), smoothstep(0.15, 0.85, rHemi));

    if (uHasReflectionMap == 1) {
        vec2 reflUv = vec2(atan(R.z, R.x) / (2.0 * PI) + 0.5, acos(clamp(R.y, -1.0, 1.0)) / PI);
        vec3 reflSample = srgbToLinear(texture(uReflectionMap, reflUv).rgb);
        envSpecColor = mix(envSpecColor, reflSample * 1.6, 0.78);
    }

    float softbox = smoothstep(0.65, 0.96, max(dot(R, normalize(uShadowLightDir)), 0.0));
    envSpecColor += vec3(0.55, 0.58, 0.65) * softbox * (1.0 - rough * 0.85);

    vec3 F_env = fresnelSchlickRoughness(NdotV, F0, rough);
    vec3 kD_env = (vec3(1.0) - F_env) * (1.0 - metal);
    vec3 ambient = (kD_env * albedo * envDiffuse + F_env * envSpecColor * (1.0 - rough * 0.62)) * groundContactAo;

    vec3 Lo = vec3(0.0);
    int count = clamp(uLightCount, 0, 4);

    if (count == 0) {
        vec3 L = normalize(uShadowLightDir);
        vec3 H = normalize(V + L);
        float NdotL = max(dot(N, L), 0.0);
        float HdotV = max(dot(H, V), 0.0);
        float D = distributionGGX(N, H, rough);
        float G = geometrySmith(NdotV, max(NdotL, 0.001), rough);
        vec3 F = fresnelSchlick(HdotV, F0);
        vec3 spec = (D * G * F) / max(4.0 * NdotV * max(NdotL, 0.001), 0.001);
        vec3 kD = (vec3(1.0) - F) * (1.0 - metal);
        vec3 radiance = vec3(2.25) * shadowVis;
        Lo += (kD * albedo / PI + spec) * radiance * NdotL;
        if (sss > 0.01) {
            float rawDot = dot(N, L);
            float wrap = max((rawDot + 0.35 * sss) / (1.0 + 0.35 * sss), 0.0);
            float scatterBand = pow(max(0.0, 1.0 - abs(rawDot)), 2.2);
            Lo += albedo * sssTint * (scatterBand * 0.22 + max(wrap - NdotL, 0.0) * 0.45) * sss * (1.0 - metal) * radiance * 0.45;
        }
    } else {
        for (int i = 0; i < count; i++) {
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

            vec3 specular = (D * G * F) / max(4.0 * NdotV * max(NdotL, 0.001), 0.001);
            vec3 kD = (vec3(1.0) - F) * (1.0 - metal);

            float sVis = (i == 0) ? shadowVis : 1.0;
            vec3 radiance = srgbToLinear(uLightColor[i]) * (uLightIntensity[i] * 1.48) * atten * sVis;

            Lo += (kD * albedo / PI + specular) * radiance * NdotL * groundContactAo;

            if (sss > 0.01) {
                float wrap = max((rawDot + 0.40 * sss) / (1.0 + 0.40 * sss), 0.0);
                float scatterBand = pow(max(0.0, 1.0 - abs(rawDot)), 2.2);
                Lo += albedo * sssTint * (scatterBand * 0.24 + max(wrap - NdotL, 0.0) * 0.42) * sss * (1.0 - metal) * radiance * 0.35;
            }
        }
    }

    vec3 lit = ambient + Lo + emissionLinear;

    // Warm sunset / sky atmospheric rim lighting
    if (uRimWarmStrength > 0.005) {
        lit += uRimWarmColor * fresnelRim * uRimWarmStrength * (0.45 + 0.55 * max(dot(N, normalize(uShadowLightDir)), 0.0));
    }

    if (sss > 0.05) {
        lit += sssTint * albedo * fresnelRim * sss * 0.14;
    }

    // Crisp orange selection rim highlight in editor
    if (uIsSelected == 1) {
        lit += selectionOrange * (0.07 + fresnelRim * 0.78);
    }

    // Atmospheric distance horizon fog -> Exposure -> ACES Filmic tone mapping -> sRGB gamma encoding
    lit = applyAtmosphericFog(lit);
    vec3 mapped = acesToneMap(lit * exposure);
    vec3 srgbOut = linearToSrgb(mapped);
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

in vec4 vColor;
out vec4 fragColor;

void main() {
    fragColor = vColor;
}
"""

    /**
     * Studio Ultra-Clarity Post-Process Pass for HD / Full HD / 2K Video & Image Sequence Export.
     * Downsamples the 4x MSAA + Supersampled scene resolve texture with:
     * 1. High-precision bicubic-like 5-tap filter
     * 2. Contrast-Adaptive Sharpening (CAS) that crisps facial features, cloth textures, and edges without ringing halos
     * 3. Subtle studio micro-contrast clarity punch
     * 4. Sub-LSB triangular dithering to eliminate 8-bit H.264 sky gradient banding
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
uniform vec2 uTexelSize;     // 1.0 / resolveTexSize
uniform float uSharpness;    // 0.0..0.75 CAS sharpening strength

out vec4 fragColor;

float luma(vec3 c) {
    return dot(c, vec3(0.299, 0.587, 0.114));
}

void main() {
    vec2 dx = vec2(uTexelSize.x, 0.0);
    vec2 dy = vec2(0.0, uTexelSize.y);

    vec4 centerSample = texture(uSceneTex, vUv);
    vec3 c  = centerSample.rgb;
    vec3 n  = texture(uSceneTex, vUv + dy).rgb;
    vec3 s  = texture(uSceneTex, vUv - dy).rgb;
    vec3 e  = texture(uSceneTex, vUv + dx).rgb;
    vec3 w  = texture(uSceneTex, vUv - dx).rgb;

    // 4-corner diagonal neighborhood for smooth anti-ringing clamp bounds
    vec3 ne = texture(uSceneTex, vUv + dx + dy).rgb;
    vec3 nw = texture(uSceneTex, vUv - dx + dy).rgb;
    vec3 se = texture(uSceneTex, vUv + dx - dy).rgb;
    vec3 sw = texture(uSceneTex, vUv - dx - dy).rgb;

    // Contrast-Adaptive Sharpening (CAS) weight scaled inversely by local contrast to prevent halos
    vec3 mnRgb = min(min(min(n, s), min(e, w)), c);
    vec3 mxRgb = max(max(max(n, s), max(e, w)), c);
    vec3 mnRgb2 = min(mnRgb, min(min(ne, nw), min(se, sw)));
    vec3 mxRgb2 = max(mxRgb, max(max(ne, nw), max(se, sw)));
    mnRgb = (mnRgb + mnRgb2) * 0.5;
    mxRgb = (mxRgb + mxRgb2) * 0.5;

    vec3 rcpMx = 1.0 / max(mxRgb, vec3(0.0001));
    vec3 amp = clamp(min(mnRgb, 1.0 - mxRgb) * rcpMx, 0.0, 1.0);
    amp = sqrt(amp);

    float peak = -1.0 / mix(8.0, 5.0, clamp(uSharpness, 0.0, 1.0));
    vec3 weight = amp * peak * clamp(uSharpness * 1.15, 0.0, 0.85);
    vec3 rcpWeight = 1.0 / (1.0 + 4.0 * weight);

    vec3 sharp = (c + (n + s + e + w) * weight) * rcpWeight;
    sharp = clamp(sharp, mnRgb * 0.96, mxRgb * 1.04);

    // Subtle local micro-contrast clarity boost so fine 3D details pop after H.264 4:2:0 encoding
    vec3 localAvg = (n + s + e + w + ne + nw + se + sw) * 0.125;
    vec3 highPass = sharp - localAvg;
    float hpMask = smoothstep(0.008, 0.14, abs(luma(highPass)));
    vec3 clarity = sharp + highPass * (0.14 * clamp(uSharpness, 0.0, 0.75) * hpMask);

    // Gentle saturation preservation + sub-LSB triangular dither against 8-bit H.264 banding
    float n1 = fract(sin(dot(gl_FragCoord.xy, vec2(12.9898, 78.233))) * 43758.5453);
    float n2 = fract(sin(dot(gl_FragCoord.xy + vec2(1.7, 3.1), vec2(39.3468, 11.135))) * 43758.5453);
    float dither = (n1 + n2 - 1.0) * (0.55 / 255.0);

    fragColor = vec4(clamp(clarity + vec3(dither), 0.0, 1.0), centerSample.a);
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
