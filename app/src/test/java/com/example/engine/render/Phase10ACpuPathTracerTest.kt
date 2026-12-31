package com.example.engine.render

import com.example.engine.io.ModularSubSkillsBuilder
import com.example.engine.model.LightData
import com.example.engine.model.LightType
import com.example.engine.model.MaterialData
import com.example.engine.model.NodeType
import com.example.engine.model.PrimitiveKind
import com.example.engine.model.SceneDocument
import com.example.engine.model.SceneNode
import com.example.engine.model.Transform3D
import com.example.engine.model.Vec3
import com.example.engine.scripting.DraftRigScriptEngine
import com.example.engine.scripting.NativePythonBridge
import java.io.File
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase10ACpuPathTracerTest {

    private fun projectRoot(): File {
        val cwd = File(System.getProperty("user.dir") ?: ".")
        return if (File(cwd, "app/src/main").exists()) cwd else cwd.parentFile ?: cwd
    }

    private fun buildLitMultiMaterialScene(lightIntensity: Float = 2.6f): List<SceneNode> {
        val script = """
            import dpy
            dpy.box(3.0, 0.2, 3.0, pos=(0, -0.1, 0), name='Floor') | dpy.mat('#94A3B8', roughness=0.75, metallic=0.05)
            dpy.box(0.8, 0.8, 0.8, pos=(-1.0, 0.4, 0.0), name='MetalBox') | dpy.mat('#CBD5E1', roughness=0.22, metallic=0.92)
            dpy.box(0.8, 0.8, 0.8, pos=(0.0, 0.4, 0.0), name='DiffuseBox') | dpy.mat('#EF4444', roughness=0.80, metallic=0.0)
            dpy.box(0.7, 0.9, 0.7, pos=(1.0, 0.45, 0.0), name='GlassBox') | dpy.mat('#BAE6FD', surface='glass')
        """.trimIndent()
        val res = DraftRigScriptEngine.runScript(SceneDocument(), script)
        assertTrue("Scene build failed: ${res.error}", res.ok)
        val nodes = res.scene.nodes.toMutableList()
        nodes.add(
            SceneNode(
                name = "Key_Light",
                nodeType = NodeType.LIGHT,
                primitiveKind = PrimitiveKind.CUSTOM,
                transform = Transform3D(position = Vec3(2.4f, 3.6f, 3.0f)),
                light = LightData(lightType = LightType.POINT, color = 0xFFFFF4E6, intensity = lightIntensity, range = 20f)
            )
        )
        return nodes
    }

    private fun pixelVariance(pixels: IntArray): Double {
        if (pixels.isEmpty()) return 0.0
        var sum = 0.0
        val lumas = DoubleArray(pixels.size)
        for (i in pixels.indices) {
            val p = pixels[i]
            val r = ((p shr 16) and 0xFF) / 255.0
            val g = ((p shr 8) and 0xFF) / 255.0
            val b = (p and 0xFF) / 255.0
            val l = 0.2126 * r + 0.7152 * g + 0.0722 * b
            lumas[i] = l
            sum += l
        }
        val mean = sum / pixels.size
        var acc = 0.0
        for (l in lumas) {
            val d = l - mean
            acc += d * d
        }
        return acc / pixels.size
    }

    @Test
    fun pathTracerRendersLitPbrSceneWithNonUniformPixelsAndValidAlpha() {
        val nodes = buildLitMultiMaterialScene(lightIntensity = 2.8f)
        val outFile = File.createTempFile("p10a_test_", ".png")
        try {
            val res = NativePathTracerBridge.renderScene(
                nodes = nodes,
                width = 96,
                height = 64,
                samples = 4,
                bounces = 3,
                denoise = true,
                exposure = 1.1f,
                outputFile = outFile
            )
            assertTrue("Render must succeed", res.ok)
            assertEquals(96 * 64, res.pixelsArgb.size)
            assertTrue("Scene must contain triangles", res.triangleCount > 0)
            assertTrue("Mean luminance must be > 0.05 (got ${res.meanLuminance})", res.meanLuminance > 0.05f)
            for (px in res.pixelsArgb) {
                assertEquals("Alpha must be opaque 0xFF", 0xFF, (px ushr 24) and 0xFF)
            }
            val variance = pixelVariance(res.pixelsArgb)
            assertTrue("Rendered image must not be uniform (variance=$variance)", variance > 0.001)
        } finally {
            outFile.delete()
        }
    }

    @Test
    fun pathTracerRespectsAndroidSafetyClampsForResolutionSamplesAndBounces() {
        val pyClamp = NativePythonBridge.evaluateKotlinFallback(
            """
                import dpy
                dpy.render_pathtrace(width=9999, height=9999, samples=500, bounces=50, exposure=99.0)
                dpy.render_pathtrace(width=10, height=12, samples=1, bounces=0, exposure=0.0)
            """.trimIndent()
        )
        assertTrue("Fallback eval failed: ${pyClamp.error}", pyClamp.ok)
        val payloads = pyClamp.commands
            .filter { it.optString("op") == "audit_scene" && it.optString("directive").startsWith("p10a:") }
            .map { JSONObject(it.optString("directive").removePrefix("p10a:")) }
        assertEquals(2, payloads.size)
        assertEquals(1280, payloads[0].optInt("width"))
        assertEquals(1280, payloads[0].optInt("height"))
        assertEquals(64, payloads[0].optInt("samples"))
        assertEquals(6, payloads[0].optInt("bounces"))
        assertEquals(8.0, payloads[0].optDouble("exposure"), 1e-4)

        assertEquals(64, payloads[1].optInt("width"))
        assertEquals(64, payloads[1].optInt("height"))
        assertEquals(4, payloads[1].optInt("samples"))
        assertEquals(1, payloads[1].optInt("bounces"))
        assertEquals(0.1, payloads[1].optDouble("exposure"), 1e-4)

        val lowRes = NativePathTracerBridge.renderScene(
            nodes = emptyList(),
            width = 12,
            height = 12,
            samples = 0,
            bounces = 0,
            denoise = false,
            exposure = 0.01f
        )
        assertEquals(64, lowRes.width)
        assertEquals(64, lowRes.height)
        assertEquals(1, lowRes.samples)
        assertEquals(1, lowRes.bounces)
    }

    @Test
    fun pathTracerHandlesEmptySceneGracefullyWithStudioGradient() {
        val res = NativePathTracerBridge.renderScene(
            nodes = emptyList(),
            width = 64,
            height = 64,
            samples = 2,
            bounces = 2,
            denoise = true,
            exposure = 1.0f
        )
        assertTrue(res.ok)
        assertEquals(0, res.triangleCount)
        assertEquals(64 * 64, res.pixelsArgb.size)
        assertTrue("Gradient luma must be finite & > 0 (got ${res.meanLuminance})", res.meanLuminance.isFinite() && res.meanLuminance > 0.05f)
        val topPx = res.pixelsArgb[32]
        val botPx = res.pixelsArgb[63 * 64 + 32]
        assertTrue("Studio sky gradient should vary top-to-bottom", topPx != botPx)
    }

    @Test
    fun pathTracerDenoisePassProducesCleanFiniteOutput() {
        val nodes = buildLitMultiMaterialScene(lightIntensity = 2.6f)
        val noisy = NativePathTracerBridge.renderScene(
            nodes = nodes,
            width = 64,
            height = 64,
            samples = 2,
            bounces = 2,
            denoise = false,
            exposure = 1.0f
        )
        val denoised = NativePathTracerBridge.renderScene(
            nodes = nodes,
            width = 64,
            height = 64,
            samples = 2,
            bounces = 2,
            denoise = true,
            exposure = 1.0f
        )
        assertTrue(noisy.ok && denoised.ok)
        assertTrue("Noisy luma must be finite > 0", noisy.meanLuminance.isFinite() && noisy.meanLuminance > 0.05f)
        assertTrue("Denoised luma must be finite > 0", denoised.meanLuminance.isFinite() && denoised.meanLuminance > 0.05f)
        assertTrue(
            "Denoise must not black out or blow out mean luminance (noisy=${noisy.meanLuminance}, denoised=${denoised.meanLuminance})",
            kotlin.math.abs(denoised.meanLuminance - noisy.meanLuminance) < 0.25f
        )
    }

    @Test
    fun pathTracerShadowsAndLightingIntensityAffectRenderedLuminance() {
        val dim = NativePathTracerBridge.renderScene(
            nodes = buildLitMultiMaterialScene(lightIntensity = 0.25f),
            width = 64,
            height = 64,
            samples = 2,
            bounces = 2,
            denoise = false,
            exposure = 1.0f
        )
        val bright = NativePathTracerBridge.renderScene(
            nodes = buildLitMultiMaterialScene(lightIntensity = 6.0f),
            width = 64,
            height = 64,
            samples = 2,
            bounces = 2,
            denoise = false,
            exposure = 1.0f
        )
        assertTrue(dim.ok && bright.ok)
        assertTrue(
            "Brighter scene (${bright.meanLuminance}) must exceed dim scene (${dim.meanLuminance})",
            bright.meanLuminance > dim.meanLuminance + 0.02f
        )
    }

    @Test
    fun scriptEngineRenderPathTraceEndToEndWithGearLookdevAndAutoFrame() {
        val script = """
            import dpy
            g = (
                dpy.gear(teeth=16, module=0.05, height=0.14, bore=0.12, name='PtGear')
                | dpy.mat('#94A3B8', surface='brushed_metal')
                | dpy.align('y', dpy.MIN, 0.0)
                | dpy.repair()
            )
            dpy.studio_lighting('product_softbox', intensity=1.1)
            dpy.auto_frame(g, angle='three_quarter', lens_mm=50)
            dpy.render_pathtrace(width=96, height=64, samples=4, bounces=2, denoise=True)
        """.trimIndent()
        val res = DraftRigScriptEngine.runScript(SceneDocument(), script)
        assertTrue("End-to-end render_pathtrace script failed: ${res.error}", res.ok)
        val log = res.logs.firstOrNull { it.startsWith("PATHTRACE_RENDER[OK]:") }
        assertTrue("Expected PATHTRACE_RENDER[OK] log, got: ${res.logs}", log != null)
        assertTrue("Expected 96x64 spp=4 bounces=2 in log: $log", log!!.contains("96x64") && log.contains("spp=4") && log.contains("bounces=2"))
    }

    @Test
    fun nativePathTracerBridgeAutoInfersGlassTransmissionFromGlassPreset() {
        val glassTrans = NativePathTracerBridge.inferTransmission(
            roughness = 0.06f,
            clearcoat = 0.90f,
            metallic = 0.0f,
            opacity = 1.0f
        )
        assertEquals(0.85f, glassTrans, 1e-4f)

        val opacityTrans = NativePathTracerBridge.inferTransmission(
            roughness = 0.4f,
            clearcoat = 0.0f,
            metallic = 0.0f,
            opacity = 0.4f
        )
        assertEquals(0.6f, opacityTrans, 1e-4f)

        val metalTrans = NativePathTracerBridge.inferTransmission(
            roughness = 0.05f,
            clearcoat = 0.95f,
            metallic = 0.95f,
            opacity = 1.0f
        )
        assertEquals(0f, metalTrans, 1e-4f)

        val glassDoc = DraftRigScriptEngine.runScript(
            SceneDocument(),
            """
                import dpy
                dpy.box(1.0, 1.4, 1.0, pos=(0, 0.7, 0), name='GlassBlock') | dpy.mat('#BAE6FD', surface='glass')
                dpy.box(1.0, 1.0, 1.0, pos=(0, 0.5, -2.0), name='BackRed') | dpy.mat('#EF4444', roughness=0.7)
            """.trimIndent()
        )
        assertTrue("Glass scene failed: ${glassDoc.error}", glassDoc.ok)
        val res = NativePathTracerBridge.renderScene(
            nodes = glassDoc.scene.nodes,
            width = 64,
            height = 64,
            samples = 2,
            bounces = 3,
            denoise = false
        )
        assertTrue(res.ok && res.meanLuminance.isFinite() && res.meanLuminance > 0.05f)
    }

    @Test
    fun phase10AGuardrailsPreserveApiSyncSkillsAndNoBrandNames() {
        val root = projectRoot()
        val cppJni = File(root, "app/src/main/cpp/pocketpy_jni.cpp").readText()
        val ptCpp = File(root, "app/src/main/cpp/pathtracer_engine.cpp").readText()
        val cmake = File(root, "app/src/main/cpp/CMakeLists.txt").readText()
        val coreFile = File(root, "app/src/main/java/com/example/engine/scripting/DraftRigAiKnowledgeCore.kt")
        val skillsFile = File(root, "app/src/main/java/com/example/engine/io/ModularSubSkillsBuilder.kt")

        val pyBindCount = Regex("""\bpy_bind\(""").findAll(cppJni).count()
        assertEquals("Must preserve exactly 281 py_bind calls", 281, pyBindCount)
        assertTrue("pocketpy_jni.cpp missing def render_pathtrace(", cppJni.contains("def render_pathtrace("))
        assertTrue("CMakeLists.txt missing pathtracer_engine.cpp", cmake.contains("pathtracer_engine.cpp"))
        assertTrue("pathtracer_engine.cpp missing JNI export", ptCpp.contains("Java_com_example_engine_render_NativePathTracerBridge_nativeRenderPathTrace"))
        assertEquals("Must keep exactly 11 modular sub-skills", 11, ModularSubSkillsBuilder.buildAll().size)

        val coreText = coreFile.readText()
        assertTrue(
            "Knowledge core must include <OFFLINE_PATHTRACE_STUDIO_RENDER>",
            coreText.contains("<OFFLINE_PATHTRACE_STUDIO_RENDER>")
        )
        assertTrue("Knowledge core must include dpy.render_pathtrace", coreText.contains("dpy.render_pathtrace"))

        val banned = listOf("blender", "pixar", "disney", "dreamworks", "ghibli", "maya", "houdini", "zbrush")
        val scan = (coreText + "\n" + skillsFile.readText() + "\n" + ptCpp).lowercase()
        val hits = banned.filter { Regex("""\b$it\b""").containsMatchIn(scan) }
        assertTrue("Unexpected brand hits found: $hits", hits.isEmpty())
        assertTrue("pathtracer_engine.cpp must not mention cycles", !Regex("""\bcycles\b""", RegexOption.IGNORE_CASE).containsMatchIn(ptCpp))
    }
}
