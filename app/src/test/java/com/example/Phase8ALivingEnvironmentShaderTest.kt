package com.example

import com.example.engine.gl.ShaderLibrary
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Phase 8A Test Suite — Verifies living 3D atmospheric sky (no 2D V-crease horizon line),
 * 4-octave rotated domain-warped clouds with directional sun self-shadowing, gated
 * world-space procedural matte PBR micro-detail, deep ground contact grounding with
 * groundIbl hemisphere bounce, and sun-direction uniform parity for standard skies.
 */
class Phase8ALivingEnvironmentShaderTest {

    private fun resolveProjectFile(relative: String): File {
        val candidates = listOf(File(relative), File("..", relative), File("../..", relative))
        return candidates.firstOrNull { it.exists() }
            ?: error("Could not locate $relative from ${File(".").absolutePath}")
    }

    @Test
    fun testSkyShaderHasFourOctaveRotatedCloudsAndSunSelfShadow() {
        val sky = ShaderLibrary.SKY_FRAGMENT_SHADER
        assertTrue("skyCloudFbm must use 4 rotated octaves", sky.contains("const mat2 rot = mat2(0.80, -0.60, 0.60, 0.80);"))
        assertTrue("Must define reusable sampleSunlitClouds", sky.contains("vec4 sampleSunlitClouds("))
        assertTrue("Clouds must include 1-tap directional sun self-shadowing", sky.contains("float dSun = skyCloudFbm(baseUv + sunDir.xz * 0.16);"))
        assertTrue("Clouds must compute sunlit top vs shaded underside", sky.contains("float sunLit = clamp((d0 - dSun) * 2.6 + 0.58, 0.18, 1.0);"))
        assertTrue("Clouds must include Mie silver-lining rim", sky.contains("float silverLining = pow(max(dot(dir, sunDir), 0.0), 6.0) * 0.45;"))
    }

    @Test
    fun testSkyShaderUses3DRayDirBlendingWithNoHardHorizonCrease() {
        val sky = ShaderLibrary.SKY_FRAGMENT_SHADER
        assertFalse("Old 2D horizonLine = 0.44 V-crease must be removed", sky.contains("float horizonLine = 0.44;"))
        assertTrue("Outdoor sky must blend using 3D rayDir.y", sky.contains("float y = clamp(rayDir.y, -1.0, 1.0);"))
        assertTrue("Outdoor sky must include soft atmospheric horizon scatter belt", sky.contains("float scatterBelt = exp(-abs(y) * 5.2);"))
        assertTrue("Lower hemisphere must blend smoothly into uGroundColor", sky.contains("smoothstep(0.0, 0.32, -y)"))
        assertTrue("Standard sky must keep uSunStrength/uAspect/dither contracts", sky.contains("uSunStrength") && sky.contains("uAspect") && sky.contains("dither"))
    }

    @Test
    fun testMeshShaderHasStrictlyGatedMatteWorldSpaceMicroDetail() {
        val mesh = ShaderLibrary.MESH_FRAGMENT_SHADER
        assertTrue(
            "Matte micro-detail must be strictly gated to untextured non-baked non-skin non-glass matte PBR",
            mesh.contains("if (uHasTexture == 0 && !isBakedTriplanar && uRoughness >= 0.45 && uMetallic < 0.25 && uSubsurface < 0.05 && uGlassParams.w < 0.5)")
        )
        assertTrue("Micro-detail must fade with camera distance", mesh.contains("float detailFade = 1.0 - smoothstep(14.0, 58.0, camDist);"))
        assertTrue("Micro-detail must evaluate macroN and microN from valueNoise3D", mesh.contains("float macroN = valueNoise3D(vWorldPos * 0.32) - 0.5;") && mesh.contains("float microN = valueNoise3D(vWorldPos * 2.65) - 0.5;"))
        assertTrue("Micro-detail must include subtle micro-normal relief", mesh.contains("vec3 microPerturb = vec3("))
    }

    @Test
    fun testMeshShaderHasDeepContactGroundingAndGroundBounceAndSunUniformParity() {
        val mesh = ShaderLibrary.MESH_FRAGMENT_SHADER
        assertTrue("Ground contact AO must apply effContactStrength >= 0.36 floor", mesh.contains("float effContactStrength = max(aoStrength, 0.36);"))
        assertTrue("Ground contact AO must preserve aoStrength > 0.005 guard", mesh.contains("aoStrength > 0.005"))
        assertTrue("World contact fade must span 0..0.45m", mesh.contains("smoothstep(0.0, 0.45, max(vWorldPos.y, 0.0))"))
        assertTrue("PBR ambient must include subtle groundIbl hemisphere bounce", mesh.contains("albedo * groundIbl * (1.0 - metal) * clamp(-N.y * 0.5 + 0.35, 0.0, 0.85) * 0.16 * groundContactAo"))

        val renderer = resolveProjectFile("app/src/main/java/com/example/engine/gl/GlSceneRenderer.kt").readText()
        assertTrue("GlSceneRenderer must pass -litSky.sunDirection when !evalHdri.enabled", renderer.contains("if (evalHdri.enabled) evalHdri.toSunDir.x else -litSky.sunDirection.x"))
    }
}
