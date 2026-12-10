package com.example

import com.example.data.SceneSerializer
import com.example.engine.gl.ProceduralHdriEngine
import com.example.engine.gl.SkyEnvironmentManager
import com.example.engine.model.AutoFitCategory
import com.example.engine.model.AutoFitEngine
import com.example.engine.model.MaterialData
import com.example.engine.model.NodeType
import com.example.engine.model.PrimitiveKind
import com.example.engine.model.PrimitiveMeshFactory
import com.example.engine.model.ProceduralHdriConfig
import com.example.engine.model.ProceduralHdriPreset
import com.example.engine.model.ProceduralPbrType
import com.example.engine.model.SceneDocument
import com.example.engine.model.SceneNode
import com.example.engine.model.SkyEnvironmentConfig
import com.example.engine.model.ToneMapMode
import com.example.engine.model.Transform3D
import com.example.engine.model.Vec3
import com.example.engine.scripting.DpyApiRegistry
import com.example.engine.scripting.DraftRigAiKnowledgeCore
import com.example.engine.scripting.DraftRigScriptEngine
import com.example.engine.scripting.ProjectTelemetryBuilder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class HdriPbrSkinAutoFitTest {

    @Test
    fun testProceduralHdriPresetsAndGreenScreenBypass() {
        for (preset in ProceduralHdriPreset.entries) {
            val sky = SkyEnvironmentConfig(
                proceduralHdri = ProceduralHdriConfig.fromPreset(preset, ToneMapMode.AGX)
            )
            val eval = ProceduralHdriEngine.evaluate(sky)
            assertTrue("HDRI should be enabled for $preset", eval.enabled)
            assertEquals(preset, eval.preset)
            assertEquals(ToneMapMode.AGX, eval.toneMapMode)
            assertTrue("Zenith linear RGB must be finite", eval.zenithLinear.all { it.isFinite() && it >= 0f })
            assertTrue("Horizon linear RGB must be finite", eval.horizonLinear.all { it.isFinite() && it >= 0f })
            assertTrue("Sun color linear RGB must be finite", eval.sunColorLinear.all { it.isFinite() && it >= 0f })
        }

        // Strict #00FF00 Green Screen bypass verification
        val gsSky = SkyEnvironmentConfig(
            greenScreenEnabled = true,
            proceduralHdri = ProceduralHdriConfig.fromPreset(ProceduralHdriPreset.GOLDEN_HOUR, ToneMapMode.AGX)
        )
        val gsEval = ProceduralHdriEngine.evaluate(gsSky)
        assertFalse("Procedural HDRI MUST be bypassed in Green Screen mode", gsEval.enabled)
        assertEquals("ToneMap MUST force NEUTRAL in Green Screen mode", ToneMapMode.NEUTRAL, gsEval.toneMapMode)
        assertEquals(1.0f, gsEval.exposure, 0.0001f)

        // ResolveEffectiveSkyConfig must preserve custom procedural HDRI without overwriting
        val customSky = SkyEnvironmentConfig(
            proceduralHdri = ProceduralHdriConfig.fromPreset(ProceduralHdriPreset.BLUE_HOUR, ToneMapMode.ACES)
        )
        val resolved = SkyEnvironmentManager.resolveEffectiveSkyConfig(customSky, com.example.engine.model.BackdropPreset.FOREST_MEADOW)
        assertTrue(resolved.proceduralHdri.enabled)
        assertEquals(ProceduralHdriPreset.BLUE_HOUR, resolved.proceduralHdri.preset)
    }

    @Test
    fun testAll13TriplanarProceduralPbrAndSkinCoatRoundTripSerialization() {
        val activePbrTypes = ProceduralPbrType.entries.filter { it != ProceduralPbrType.NONE }
        assertEquals("Exactly 13 seamless procedural PBR materials expected", 13, activePbrTypes.size)

        val cubeNode = SceneNode(
            name = "Hero_Coat_Mesh",
            nodeType = NodeType.MESH,
            mesh = PrimitiveMeshFactory.createPrimitive(PrimitiveKind.CUBE),
            material = MaterialData(
                baseColor = 0xFFD97706L,
                proceduralPbrType = ProceduralPbrType.BRICK_WALL,
                proceduralPbrScale = 2.4f,
                proceduralBumpStrength = 0.72f,
                proceduralWear = 0.35f,
                proceduralTintColor = 0xFFFDE68AL,
                subsurface = 0.45f,
                sssColor = 0xFFFF5A3CL,
                clearcoat = 0.85f,
                clearcoatRoughness = 0.07f,
                aoStrength = 0.55f
            )
        )
        val scene = ProceduralHdriEngine.applyStudioLookdev(
            SceneDocument(projectName = "Phase6_RoundTrip", nodes = listOf(cubeNode)),
            ProceduralHdriPreset.GOLDEN_HOUR
        )

        val json = SceneSerializer.serializeScene(scene)
        val restored = SceneSerializer.deserializeScene(json)

        assertTrue(restored.skyConfig.proceduralHdri.enabled)
        assertEquals(ProceduralHdriPreset.GOLDEN_HOUR, restored.skyConfig.proceduralHdri.preset)
        assertEquals(ToneMapMode.AGX, restored.skyConfig.proceduralHdri.tonemap)

        val rMat = restored.nodes.first().material
        assertEquals(ProceduralPbrType.BRICK_WALL, rMat.proceduralPbrType)
        assertEquals(2.4f, rMat.proceduralPbrScale, 0.01f)
        assertEquals(0.72f, rMat.proceduralBumpStrength, 0.01f)
        assertEquals(0.35f, rMat.proceduralWear, 0.01f)
        assertEquals(0xFFFDE68AL, rMat.proceduralTintColor)
        assertEquals(0.45f, rMat.subsurface, 0.01f)
        assertEquals(0xFFFF5A3CL, rMat.sssColor)
        assertEquals(0.85f, rMat.clearcoat, 0.01f)
        assertEquals(0.07f, rMat.clearcoatRoughness, 0.01f)
        assertEquals(0.55f, rMat.aoStrength, 0.01f)
    }

    @Test
    fun testAutoFit4StepScaleGroundNonOverlapAndTexelDensity() {
        // Obstacle cube already sitting at origin (0, 0.5, 0)
        val obstacle = SceneNode(
            id = "obs_1",
            name = "Existing_House",
            nodeType = NodeType.MESH,
            mesh = PrimitiveMeshFactory.createPrimitive(PrimitiveKind.CUBE),
            transform = Transform3D(position = Vec3(0f, 0.5f, 0f), scale = Vec3(1f, 1f, 1f))
        )
        // Oversized floating target prop overlapping obstacle at origin, with procedural PBR enabled
        val prop = SceneNode(
            id = "prop_1",
            name = "Wooden_Crate",
            nodeType = NodeType.MESH,
            mesh = PrimitiveMeshFactory.createPrimitive(PrimitiveKind.CUBE),
            transform = Transform3D(position = Vec3(0f, 5.0f, 0f), scale = Vec3(4f, 4f, 4f)),
            material = MaterialData(proceduralPbrType = ProceduralPbrType.WOOD_PLANK, proceduralPbrScale = 1.0f)
        )
        val doc = SceneDocument(projectName = "AutoFitTest", nodes = listOf(obstacle, prop))

        val res = AutoFitEngine.autoFitNode(
            scene = doc,
            nodeId = prop.id,
            category = AutoFitCategory.PROP,
            targetSurface = "GROUND",
            avoidOverlap = true
        )

        val fitted = res.scene.nodes.first { it.id == prop.id }
        val bounds = ProjectTelemetryBuilder.computeNodeWorldBounds(fitted)
        val fittedHeight = bounds.max.y - bounds.min.y

        // Step 1: Real-World Height = PROP (0.65m)
        assertEquals(0.65f, fittedHeight, 0.03f)
        // Step 2: Flush on Y=0 ground plane
        assertEquals(0.0f, bounds.min.y, 0.02f)
        // Step 3: Shifted away from obstacle with >= 0.50m clearance
        assertTrue("Expected AutoFit to shift overlapping node away from obstacle", res.shiftedForOverlap)
        val obsBounds = ProjectTelemetryBuilder.computeNodeWorldBounds(obstacle)
        val gapX = maxOf(bounds.min.x - obsBounds.max.x, obsBounds.min.x - bounds.max.x)
        val gapZ = maxOf(bounds.min.z - obsBounds.max.z, obsBounds.min.z - bounds.max.z)
        assertTrue("Expected >= 0.5m horizontal clearance (gapX=$gapX, gapZ=$gapZ)", maxOf(gapX, gapZ) >= 0.49f)
        // Step 4: Triplanar PBR texel density calibrated
        assertNotNull(res.texelScaleApplied)
        assertTrue(fitted.material.proceduralPbrScale > 0.35f)
    }

    @Test
    fun testFiveNewDpyCommandsEndToEndScriptExecution() {
        val script = """
import dpy
dpy.clear_scene()
dpy.apply_studio_lookdev(preset='GOLDEN_HOUR')
dpy.set_procedural_hdri(preset='BLUE_HOUR', sun_elevation=12.0, turbidity=3.2, ozone=1.8, exposure=1.15, tonemap='AGX')
dpy.add_primitive(kind='cube', name='Hero_Pillar', x=0.0, y=4.0, z=0.0, sx=2.0, sy=2.0, sz=2.0, color='#CBD5E1')
dpy.set_procedural_pbr(name='Hero_Pillar', material_type='MARBLE_VEIN', scale=1.8, bump_strength=0.55, wear=0.15, color_tint='#F8FAFC')
dpy.set_advanced_skin_mat(name='Hero_Pillar', sss_strength=0.42, sss_color='#FF6B4A', clearcoat=0.75, clearcoat_roughness=0.08, ao_strength=0.40)
dpy.auto_fit_asset(name='Hero_Pillar', category='HUMAN', target_surface='GROUND', avoid_overlap=True)
        """.trimIndent()

        val result = DraftRigScriptEngine.runScript(SceneDocument(projectName = "Phase6Dpy"), script)
        assertTrue("Script failed: ${result.error}", result.ok)
        assertEquals(7, result.appliedOps)

        val hdri = result.scene.skyConfig.proceduralHdri
        assertTrue(hdri.enabled)
        assertEquals(ProceduralHdriPreset.BLUE_HOUR, hdri.preset)
        assertEquals(12.0f, hdri.sunElevationDeg, 0.05f)
        assertEquals(3.2f, hdri.turbidity, 0.05f)
        assertEquals(1.8f, hdri.ozone, 0.05f)
        assertEquals(1.15f, hdri.exposure, 0.05f)
        assertEquals(ToneMapMode.AGX, hdri.tonemap)

        val pillar = result.scene.nodes.firstOrNull { it.name == "Hero_Pillar" }
        assertNotNull(pillar)
        assertEquals(ProceduralPbrType.MARBLE_VEIN, pillar!!.material.proceduralPbrType)
        assertEquals(0.42f, pillar.material.subsurface, 0.01f)
        assertEquals(0.75f, pillar.material.clearcoat, 0.01f)
        assertEquals(0.08f, pillar.material.clearcoatRoughness, 0.01f)
        assertEquals(0.40f, pillar.material.aoStrength, 0.01f)

        val bounds = ProjectTelemetryBuilder.computeNodeWorldBounds(pillar)
        assertEquals(1.75f, bounds.max.y - bounds.min.y, 0.03f)
        assertTrue("Node should be snapped flush to ground Y=0", abs(bounds.min.y) < 0.02f)
    }

    @Test
    fun testDpy215RegistryAndAiKnowledgeCoreClipboardCapAndHygiene() {
        assertEquals(215, DpyApiRegistry.allCommands.size)
        assertEquals(215, DraftRigScriptEngine.SUPPORTED_OPS.size)
        assertEquals(DpyApiRegistry.allOps, DraftRigScriptEngine.SUPPORTED_OPS)

        val newPrompt = ProjectTelemetryBuilder.buildNewProjectPrompt()
        val editPrompt = ProjectTelemetryBuilder.buildExistingProjectEditPrompt(SceneDocument(projectName = "HygieneCheck"))
        val charPrompt = ProjectTelemetryBuilder.buildCharacterBuilderPrompt(SceneDocument(projectName = "HygieneCheck"))

        assertTrue("New prompt must stay <= 48 KB (${newPrompt.toByteArray().size} B)", newPrompt.toByteArray().size <= ProjectTelemetryBuilder.MAX_CLIPBOARD_BYTES)
        assertTrue("Edit prompt must stay <= 48 KB (${editPrompt.toByteArray().size} B)", editPrompt.toByteArray().size <= ProjectTelemetryBuilder.MAX_CLIPBOARD_BYTES)
        assertTrue("Char prompt must stay <= 48 KB (${charPrompt.toByteArray().size} B)", charPrompt.toByteArray().size <= ProjectTelemetryBuilder.MAX_CLIPBOARD_BYTES)

        val core = DraftRigAiKnowledgeCore.buildKnowledgeCore(compactForClipboard = false)
        assertTrue(core.contains("set_procedural_hdri"))
        assertTrue(core.contains("set_procedural_pbr"))
        assertTrue(core.contains("set_advanced_skin_mat"))
        assertTrue(core.contains("auto_fit_asset"))
        assertTrue(core.contains("apply_studio_lookdev"))
        assertTrue(core.contains("WOOD_PLANK"))
        assertTrue(core.contains("SKIN_MICRO_PORES"))
        assertTrue(core.contains("GOLDEN_HOUR"))
    }

    @Test
    fun testProjectTelemetryIncludesHdriTonemapPbrAndSkinCoat() {
        val node = SceneNode(
            name = "Lookdev_Sphere",
            nodeType = NodeType.MESH,
            mesh = PrimitiveMeshFactory.createPrimitive(PrimitiveKind.SPHERE),
            material = MaterialData(
                proceduralPbrType = ProceduralPbrType.BRUSHED_METAL,
                proceduralPbrScale = 2.0f,
                proceduralBumpStrength = 0.4f,
                proceduralWear = 0.25f,
                subsurface = 0.30f,
                clearcoat = 0.65f,
                clearcoatRoughness = 0.12f,
                aoStrength = 0.50f
            )
        )
        val scene = ProceduralHdriEngine.applyStudioLookdev(
            SceneDocument(projectName = "TelemetryCheck", nodes = listOf(node)),
            ProceduralHdriPreset.CYBER_NEON_NIGHT
        )

        val manifest = ProjectTelemetryBuilder.buildSceneManifestJson(scene)
        val env = manifest.getJSONObject("environment")
        assertEquals("ACES", env.getString("tonemap"))
        val hdriObj = env.getJSONObject("proceduralHdri")
        assertTrue(hdriObj.getBoolean("enabled"))
        assertEquals("CYBER_NEON_NIGHT", hdriObj.getString("preset"))

        val matObj = manifest.getJSONArray("objects").getJSONObject(0).getJSONObject("material")
        assertEquals("BRUSHED_METAL", matObj.getString("proceduralPbr"))
        assertEquals(0.65, matObj.getDouble("clearcoat"), 0.02)
        assertEquals(0.30, matObj.getDouble("sssStrength"), 0.02)
        assertEquals(0.50, matObj.getDouble("aoStrength"), 0.02)
    }
}
