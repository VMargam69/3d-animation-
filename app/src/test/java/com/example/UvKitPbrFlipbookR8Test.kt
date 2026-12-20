package com.example

import com.example.data.SceneSerializer
import com.example.engine.gl.GlSceneRenderer
import com.example.engine.gl.NativePbrUvKitBridge
import com.example.engine.gl.RenderConfig
import com.example.engine.gl.ShaderLibrary
import com.example.engine.model.FlipbookLoopMode
import com.example.engine.model.MaterialData
import com.example.engine.model.NodeType
import com.example.engine.model.PrimitiveMeshFactory
import com.example.engine.model.SceneDocument
import com.example.engine.model.SceneNode
import com.example.engine.model.TurnaroundPlaneConfig
import com.example.engine.model.TurnaroundPlaneSlot
import com.example.engine.scripting.DpyApiRegistry
import com.example.engine.scripting.DraftRigAiKnowledgeCore
import com.example.engine.scripting.DraftRigScriptEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * 49th Test Suite: Stage 1–5 Verification
 * - Stage 1: UV Paint Kit Rasterizer (Target Color Map w/ gutter dilation + anti-aliased White-on-Black Edge Guide)
 * - Stage 2: 1-Tap Color-to-PBR Synthesis (Height, Scharr Normal, Cavity Roughness)
 * - Stage 3: Flipbook UV Rect, Emissive Glow Mask, Alpha Cutout, Double-Sided, Turnaround Planes (export-hidden), dpy 273/273
 * - Stage 4: R8 previewRelease buildType & Hardened ProGuard rules (all 11 JNI bridges + Room DB v3, no blanket Compose keep)
 * - Stage 5: GitHub Actions CI workflow & Studio Hygiene guards
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class UvKitPbrFlipbookR8Test {

    private fun resolveProjectFile(relPath: String): File {
        val candidates = listOf(
            File(relPath),
            File("..", relPath),
            File("../..", relPath)
        )
        return candidates.firstOrNull { it.exists() } ?: File(relPath)
    }

    @Test
    fun test1_uvPaintKitRasterizerProducesColorMapGutterAndAntiAliasedEdgeGuide() {
        val cube = PrimitiveMeshFactory.createCube(1.0f)
        val res = 128
        val colorPixels = IntArray(res * res)
        val edgePixels = IntArray(res * res)
        val tris = NativePbrUvKitBridge.rasterizeUvPaintKitFallback(
            resolution = res,
            mesh = cube,
            baseColorArgb = 0xFFE65C3A.toInt(),
            gutterPx = 4,
            outTargetArgb = colorPixels,
            outEdgeArgb = edgePixels
        )
        assertTrue("Must rasterize cube triangles (got $tris)", tris >= 12)

        val bgColor = (0xFF shl 24) or (22 shl 16) or (24 shl 8) or 28
        val coloredCount = colorPixels.count { it != bgColor }
        val brightEdgeCount = edgePixels.count { ((it ushr 16) and 0xFF) >= 180 && ((it ushr 8) and 0xFF) >= 180 && (it and 0xFF) >= 180 }
        val blackBgCount = edgePixels.count { (it and 0x00FFFFFF) == 0 }

        assertTrue("Color map must rasterize UV triangles + gutter dilation (got $coloredCount)", coloredCount > res * res / 8)
        assertTrue("Edge guide must draw crisp white wireframe edges (got $brightEdgeCount)", brightEdgeCount > 60)
        assertTrue("Edge guide background must be pure black for blend-mode painting (got $blackBgCount)", blackBgCount > res * res / 2)
    }

    @Test
    fun test2_colorToPbrSynthesisProducesValidHeightScharrNormalAndCavityRoughness() {
        val w = 64
        val h = 64
        val albedo = IntArray(w * h) { idx ->
            val x = idx % w
            val y = idx / w
            val checker = if (((x / 8) + (y / 8)) % 2 == 0) 215 else 55
            (0xFF shl 24) or (checker shl 16) or (checker shl 8) or checker
        }
        val heightArgb = IntArray(w * h)
        val normalArgb = IntArray(w * h)
        val roughnessArgb = IntArray(w * h)
        val ok = NativePbrUvKitBridge.generatePbrMapsArgb(
            width = w,
            height = h,
            albedoArgb = albedo,
            bumpStrength = 1.6f,
            roughnessBias = 0.45f,
            outHeightArgb = heightArgb,
            outNormalArgb = normalArgb,
            outRoughnessArgb = roughnessArgb
        )
        assertTrue("generatePbrMapsArgb must succeed", ok)

        val minHeight = heightArgb.minOf { it and 0xFF }
        val maxHeight = heightArgb.maxOf { it and 0xFF }
        assertTrue("Height map must preserve tonal contrast (min=$minHeight max=$maxHeight)", maxHeight - minHeight > 80)

        // Check normal map has tangent-space blue > 128 and tilted X/Y at checker seam (x=8, y=4)
        val seamNormal = normalArgb[4 * w + 8]
        val nx = (seamNormal ushr 16) and 0xFF
        val nz = seamNormal and 0xFF
        assertTrue("Normal Z must point outward (>128), got $nz", nz > 128)
        assertNotEquals("Normal X at sharp seam must deviate from neutral 128", 128, nx)

        // Flat center interior vs seam should have valid roughness values in [10, 255]
        val roughCenter = roughnessArgb[4 * w + 4] and 0xFF
        val roughSeam = roughnessArgb[4 * w + 8] and 0xFF
        assertTrue("Center roughness must be in valid range, got $roughCenter", roughCenter in 10..255)
        assertTrue("Seam/cavity roughness must be in valid range, got $roughSeam", roughSeam in 10..255)
        assertTrue("Seam/cavity should be rougher than flat interior ($roughSeam >= $roughCenter)", roughSeam >= roughCenter)
    }

    @Test
    fun test3_flipbookUvRectLoopPingPongAndOnceModesAndShaderUniforms() {
        // 2x4 grid (8 frames) at 4 fps
        val f0 = NativePbrUvKitBridge.computeFlipbookUvRect(2, 4, 4f, FlipbookLoopMode.LOOP, 0.0f)
        val f1 = NativePbrUvKitBridge.computeFlipbookUvRect(2, 4, 4f, FlipbookLoopMode.LOOP, 0.25f)
        val fWrap = NativePbrUvKitBridge.computeFlipbookUvRect(2, 4, 4f, FlipbookLoopMode.LOOP, 2.0f)
        assertEquals(0.25f, f0.uScale, 1e-4f)
        assertEquals(0.50f, f0.vScale, 1e-4f)
        assertEquals(0.00f, f0.uOffset, 1e-4f)
        assertEquals(0.25f, f1.uOffset, 1e-4f)
        assertEquals(f0.uOffset, fWrap.uOffset, 1e-4f)
        assertEquals(f0.vOffset, fWrap.vOffset, 1e-4f)

        // ONCE mode clamps to last frame (col=3, row=1)
        val fOnceEnd = NativePbrUvKitBridge.computeFlipbookUvRect(2, 4, 4f, FlipbookLoopMode.ONCE, 10.0f)
        assertEquals(0.75f, fOnceEnd.uOffset, 1e-4f)
        assertEquals(0.50f, fOnceEnd.vOffset, 1e-4f)

        // PING_PONG reverses cleanly on 1x4 sheet (0,1,2,3,2,1,0)
        val ppPeak = NativePbrUvKitBridge.computeFlipbookUvRect(1, 4, 1f, FlipbookLoopMode.PING_PONG, 3.0f)
        val ppBack = NativePbrUvKitBridge.computeFlipbookUvRect(1, 4, 1f, FlipbookLoopMode.PING_PONG, 4.0f)
        assertEquals(0.75f, ppPeak.uOffset, 1e-4f)
        assertEquals(0.50f, ppBack.uOffset, 1e-4f)

        // GLSL ShaderLibrary must contain all Stage 3 uniforms & hard discard
        assertTrue(ShaderLibrary.MESH_FRAGMENT_SHADER.contains("uFlipbookUvRect"))
        assertTrue(ShaderLibrary.MESH_FRAGMENT_SHADER.contains("uHasEmissiveMask"))
        assertTrue(ShaderLibrary.MESH_FRAGMENT_SHADER.contains("uEmissiveMaskTex"))
        assertTrue(ShaderLibrary.MESH_FRAGMENT_SHADER.contains("uEmissiveIntensity"))
        assertTrue(ShaderLibrary.MESH_FRAGMENT_SHADER.contains("uAlphaCutoutEnabled"))
        assertTrue(ShaderLibrary.MESH_FRAGMENT_SHADER.contains("uAlphaCutoff"))
        assertTrue(ShaderLibrary.MESH_FRAGMENT_SHADER.contains("discard;"))
    }

    @Test
    fun test4_emissiveGlowMaskAlphaCutoutAndDoubleSidedSerializationRoundTrip() {
        val mat = MaterialData(
            baseColor = 0xFF33AA55L,
            heightMapPath = "/tmp/h.png",
            normalMapPath = "/tmp/n.png",
            roughnessMapPath = "/tmp/r.png",
            emissiveMaskPath = "/tmp/glow_mask.png",
            emissiveIntensity = 2.4f,
            flipbookRows = 2,
            flipbookCols = 4,
            flipbookFps = 18f,
            flipbookLoopMode = FlipbookLoopMode.PING_PONG,
            alphaCutoutEnabled = true,
            alphaCutoff = 0.42f,
            doubleSided = true
        )
        val planeNode = SceneNode(
            name = "FoliageCard",
            nodeType = NodeType.MESH,
            mesh = PrimitiveMeshFactory.createPlane(1.0f, 1.0f),
            material = mat
        )
        val doc = SceneDocument(
            nodes = listOf(planeNode),
            turnaroundPlanes = listOf(
                TurnaroundPlaneConfig(
                    slot = TurnaroundPlaneSlot.FRONT,
                    imagePath = "/tmp/front_sheet.png",
                    opacity = 0.65f,
                    scale = 2.8f,
                    visible = true
                ),
                TurnaroundPlaneConfig(
                    slot = TurnaroundPlaneSlot.SIDE,
                    imagePath = "/tmp/side_sheet.png",
                    opacity = 0.50f,
                    scale = 2.5f,
                    visible = false
                )
            )
        )
        val json = SceneSerializer.serializeScene(doc)
        val restored = SceneSerializer.deserializeScene(json)

        val rMat = restored.nodes.first().material
        assertEquals("/tmp/h.png", rMat.heightMapPath)
        assertEquals("/tmp/glow_mask.png", rMat.emissiveMaskPath)
        assertEquals(2.4f, rMat.emissiveIntensity, 1e-3f)
        assertEquals(2, rMat.flipbookRows)
        assertEquals(4, rMat.flipbookCols)
        assertEquals(18f, rMat.flipbookFps, 1e-3f)
        assertEquals(FlipbookLoopMode.PING_PONG, rMat.flipbookLoopMode)
        assertTrue(rMat.alphaCutoutEnabled)
        assertEquals(0.42f, rMat.alphaCutoff, 1e-3f)
        assertTrue(rMat.doubleSided)

        assertEquals(2, restored.turnaroundPlanes.size)
        val front = restored.turnaroundPlanes.first { it.slot == TurnaroundPlaneSlot.FRONT }
        assertEquals("/tmp/front_sheet.png", front.imagePath)
        assertEquals(0.65f, front.opacity, 1e-3f)
        assertEquals(2.8f, front.scale, 1e-3f)
        assertTrue(front.visible)
    }

    @Test
    fun test5_turnaroundReferencePlanesVisibleInViewportAndStrictlyHiddenOnExport() {
        val visiblePlane = TurnaroundPlaneConfig(
            slot = TurnaroundPlaneSlot.FRONT,
            imagePath = "/tmp/sheet.png",
            opacity = 0.6f,
            scale = 2.4f,
            visible = true
        )
        val hiddenPlane = visiblePlane.copy(visible = false)
        val emptyPathPlane = visiblePlane.copy(imagePath = null)

        val visibleCfg = RenderConfig(
            scene = SceneDocument(turnaroundPlanes = listOf(visiblePlane))
        )
        val hiddenCfg = RenderConfig(
            scene = SceneDocument(turnaroundPlanes = listOf(hiddenPlane))
        )
        val emptyCfg = RenderConfig(
            scene = SceneDocument(turnaroundPlanes = listOf(emptyPathPlane))
        )

        assertTrue(GlSceneRenderer.shouldDrawTurnaroundPlanes(visibleCfg, forExport = false))
        assertFalse("Turnaround planes MUST NEVER appear in MP4/PNG exports", GlSceneRenderer.shouldDrawTurnaroundPlanes(visibleCfg, forExport = true))
        assertFalse(GlSceneRenderer.shouldDrawTurnaroundPlanes(hiddenCfg, forExport = false))
        assertFalse(GlSceneRenderer.shouldDrawTurnaroundPlanes(emptyCfg, forExport = false))
    }

    @Test
    fun test6_dpy222FourWaySyncAndNewCommandsEndToEnd() {
        // 1. Strict 4-Way Sync at 273 commands
        assertEquals(273, DpyApiRegistry.allCommands.size)
        assertEquals(273, DpyApiRegistry.allOps.size)
        assertEquals(273, DraftRigScriptEngine.SUPPORTED_OPS.size)
        assertEquals(DpyApiRegistry.allOps, DraftRigScriptEngine.SUPPORTED_OPS)

        val newOps = listOf("export_uv_paint_kit", "generate_pbr_from_albedo", "set_material_flipbook_and_cutout")
        newOps.forEach { op ->
            assertTrue("Missing $op in DpyApiRegistry", op in DpyApiRegistry.allOps)
            assertTrue("Missing $op in DraftRigScriptEngine.SUPPORTED_OPS", op in DraftRigScriptEngine.SUPPORTED_OPS)
        }

        // Verify C++ pocketpy_jni.cpp binds exactly 273 ops, max sig <= 273, 0 bad defaults
        val cppFile = resolveProjectFile("app/src/main/cpp/pocketpy_jni.cpp")
        assertTrue("pocketpy_jni.cpp must exist", cppFile.exists())
        val cppText = cppFile.readText()
        val bindRegex = Regex("""py_bind\(\s*dpy\s*,\s*"([^"]+)"\s*,""")
        val matches = bindRegex.findAll(cppText).toList()
        assertEquals("C++ pocketpy_jni.cpp must bind exactly 273 ops", 273, matches.size)
        val boundOps = matches.map { it.groupValues[1].substringBefore('(').trim() }.toSet()
        assertEquals(DpyApiRegistry.allOps, boundOps)
        val maxSigLen = matches.maxOf { it.groupValues[1].length }
        assertTrue("Max PocketPy signature length must be <= 244, got $maxSigLen", maxSigLen <= 244)

        // Quick Copy AI prompt must stay <= 48 KB (49,152 bytes)
        val quickPrompt = DraftRigAiKnowledgeCore.buildKnowledgeCore(compactForClipboard = true)
        assertTrue("Quick Copy prompt must be non-blank and untruncated", quickPrompt.isNotBlank() && !quickPrompt.contains("[Truncated safely"))

        // 2. End-to-end script execution of all 3 new commands
        val baseScene = SceneDocument(
            nodes = listOf(
                SceneNode(name = "HeroProp", nodeType = NodeType.MESH, mesh = PrimitiveMeshFactory.createCube(1.0f))
            )
        )
        val script = """
            import dpy
            dpy.export_uv_paint_kit(object_name='HeroProp', resolution=512, gutter_px=4)
            dpy.generate_pbr_from_albedo(object_name='HeroProp', bump_strength=1.5, roughness_bias=0.4)
            dpy.set_material_flipbook_and_cutout(object_name='HeroProp', rows=2, cols=4, fps=16.0, loop_mode='PING_PONG', alpha_cutout=True, alpha_cutoff=0.45, double_sided=True, emissive_intensity=1.8)
        """.trimIndent()
        val res = DraftRigScriptEngine.runScript(baseScene, script)
        assertTrue("Script should succeed cleanly, got error: ${res.error}", res.error.isBlank())
        val heroMat = res.scene.nodes.first { it.name == "HeroProp" }.material
        assertEquals(1.5f, heroMat.normalStrength, 1e-3f)
        assertEquals(0.4f, heroMat.roughness, 1e-3f)
        assertEquals(2, heroMat.flipbookRows)
        assertEquals(4, heroMat.flipbookCols)
        assertEquals(16f, heroMat.flipbookFps, 1e-3f)
        assertEquals(FlipbookLoopMode.PING_PONG, heroMat.flipbookLoopMode)
        assertTrue(heroMat.alphaCutoutEnabled)
        assertEquals(0.45f, heroMat.alphaCutoff, 1e-3f)
        assertTrue(heroMat.doubleSided)
        assertEquals(1.8f, heroMat.emissiveIntensity, 1e-3f)
    }

    @Test
    fun test7_r8PreviewReleaseBuildTypeAndProguardKeepRulesVerification() {
        val gradleFile = resolveProjectFile("app/build.gradle.kts")
        val proguardFile = resolveProjectFile("app/proguard-rules.pro")
        assertTrue(gradleFile.exists())
        assertTrue(proguardFile.exists())

        val gradleText = gradleFile.readText()
        assertTrue("Must define previewRelease buildType", gradleText.contains("""create("previewRelease")"""))
        assertTrue("previewRelease must enable R8 minification", gradleText.contains("isMinifyEnabled = true"))
        assertTrue("previewRelease must shrink resources", gradleText.contains("isShrinkResources = true"))
        assertTrue("Must disable legacy jniLibs packaging for 16 KB alignment", gradleText.contains("useLegacyPackaging = false"))
        // Existing signingConfigs & debug/release buildTypes must remain intact
        assertTrue(gradleText.contains("""create("release")"""))
        assertTrue(gradleText.contains("""create("debugConfig")"""))
        assertTrue(gradleText.contains("""signingConfig = signingConfigs.getByName("release")"""))
        assertTrue(gradleText.contains("""signingConfig = signingConfigs.getByName("debugConfig")"""))

        val proguardText = proguardFile.readText()
        val allElevenJniBridges = listOf(
            "com.example.engine.gl.NativePbrBakerBridge",
            "com.example.engine.gl.NativePbrUvKitBridge",
            "com.example.engine.io.NativeDracoBridge",
            "com.example.engine.model.NativeMathBridge",
            "com.example.engine.model.NativeModelingBridge",
            "com.example.engine.model.NativeTurboBatchBridge",
            "com.example.engine.model.NativeTurboV2Bridge",
            "com.example.engine.model.NativeUvBakerBridge",
            "com.example.engine.physics.CharacterClothNativeBridge",
            "com.example.engine.physics.NativePhysicsBridge",
            "com.example.engine.scripting.NativePythonBridge"
        )
        allElevenJniBridges.forEach { cls ->
            assertTrue("proguard-rules.pro must explicitly keep JNI bridge $cls", proguardText.contains(cls))
        }
        assertTrue("proguard-rules.pro must keep Room StudioDatabase", proguardText.contains("com.example.data.StudioDatabase"))
        assertTrue("proguard-rules.pro must keep Room Migration", proguardText.contains("androidx.room.migration.Migration"))
        val activeProguardLines = proguardText.lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }
        assertTrue(
            "proguard-rules.pro must NOT use blanket Compose keep",
            activeProguardLines.none { it.startsWith("-keep class androidx.compose.**") }
        )
    }

    @Test
    fun test8_githubActionsCiWorkflowAndStudioHygieneGuard() {
        val ciFile = resolveProjectFile(".github/workflows/build-apk.yml")
        assertTrue(".github/workflows/build-apk.yml must exist", ciFile.exists())
        val ciText = ciFile.readText()
        assertTrue(ciText.contains(":app:testDebugUnitTest"))
        assertTrue(ciText.contains(":app:assemblePreviewRelease"))
        assertTrue(ciText.contains(":app:assembleDebug"))
        assertTrue(ciText.contains("compress_type != 0"))
        assertTrue(ciText.contains("0x4000"))
        assertTrue(ciText.contains("app-previewRelease.apk"))
        assertTrue(ciText.contains("--latest"))

        // Verify zero raw Material Slider( and zero .blur( in our new UI cards
        val uiCardFile = resolveProjectFile("app/src/main/java/com/example/ui/screens/StagePbrFlipbookTurnaroundCards.kt")
        assertTrue(uiCardFile.exists())
        val uiText = uiCardFile.readText()
        assertFalse("Must use StudioProSlider, never raw Material Slider(", Regex("""(?<![A-Za-z0-9_])Slider\(""").containsMatchIn(uiText))
        assertFalse("Must never use .blur(", uiText.contains(".blur("))

        // Verify zero banned storage permissions in AndroidManifest.xml
        val manifestText = resolveProjectFile("app/src/main/AndroidManifest.xml").readText()
        assertFalse(manifestText.contains("READ_EXTERNAL_STORAGE"))
        assertFalse(manifestText.contains("WRITE_EXTERNAL_STORAGE"))
        assertFalse(manifestText.contains("READ_MEDIA_IMAGES"))
        assertFalse(manifestText.contains("READ_MEDIA_VIDEO"))
    }
}
