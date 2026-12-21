package com.example

import com.example.data.SceneSerializer
import com.example.engine.animation.AnimationEvaluator
import com.example.engine.gl.InstancedBatchPlanner
import com.example.engine.gl.InstancedDrawCandidate
import com.example.engine.gl.MaterialRenderSignature
import com.example.engine.gl.SkyEnvironmentManager
import com.example.engine.io.VideoExportRequest
import com.example.engine.io.VideoExporter
import com.example.engine.model.AspectRatioPreset
import com.example.engine.model.ExportResolution
import com.example.engine.model.LightMasks
import com.example.engine.model.MaterialData
import com.example.engine.model.Math3D
import com.example.engine.model.MeshEditingOps
import com.example.engine.model.NodeType
import com.example.engine.model.PrimitiveKind
import com.example.engine.model.PrimitiveMeshFactory
import com.example.engine.model.SceneDocument
import com.example.engine.model.SceneNode
import com.example.engine.model.SkyEnvironmentConfig
import com.example.engine.model.SkyEnvironmentPreset
import com.example.engine.model.Transform3D
import com.example.engine.model.Vec3
import com.example.engine.scripting.DpyApiRegistry
import com.example.engine.scripting.DraftRigScriptEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase1UniversalStudioTest {

    private fun resolveProjectFile(relativePath: String): File {
        val candidates = listOf(
            File(relativePath),
            File("..", relativePath)
        )
        return candidates.firstOrNull { it.exists() }
            ?: error("Could not locate project file: $relativePath (cwd=${File(".").absolutePath})")
    }

    @Test
    fun sceneLayersHideNodesInEvaluatorAndSupportBeginVisibleClearDpyCommands() {
        val script = """
            import dpy
            dpy.begin_layer("Props")
            dpy.add_primitive("cube", name="CrateA", x=-1, y=0.5, z=0)
            dpy.add_primitive("cube", name="CrateB", x=1, y=0.5, z=0)
            dpy.begin_layer("Lighting")
            dpy.add_light(kind="POINT", name="WarmLamp", x=0, y=3, z=0)
            dpy.set_layer_visible("Props", False)
        """.trimIndent()

        val result = DraftRigScriptEngine.runScript(SceneDocument(projectName = "LayerTest"), script)
        assertTrue("Expected script success, got: ${result.error}", result.ok)
        val scene = result.scene

        val crateA = scene.nodes.first { it.name == "CrateA" }
        val crateB = scene.nodes.first { it.name == "CrateB" }
        val lamp = scene.nodes.first { it.name == "WarmLamp" }
        assertEquals("Props", crateA.layerName)
        assertEquals("Props", crateB.layerName)
        assertEquals("Lighting", lamp.layerName)
        assertTrue("Props" in scene.hiddenLayers)

        val evaluated = AnimationEvaluator.evaluate(scene, 0f)
        assertFalse("Hidden layer node CrateA must evaluate invisible", evaluated.nodeStates[crateA.id]!!.visible)
        assertFalse("Hidden layer node CrateB must evaluate invisible", evaluated.nodeStates[crateB.id]!!.visible)
        assertTrue("Visible layer node WarmLamp must evaluate visible", evaluated.nodeStates[lamp.id]!!.visible)

        // Now clear the Props layer via dpy.clear_layer
        val cleared = DraftRigScriptEngine.runScript(scene, "import dpy\ndpy.clear_layer(\"Props\")")
        assertTrue("Expected clear_layer success, got: ${cleared.error}", cleared.ok)
        assertTrue(cleared.scene.nodes.none { it.layerName == "Props" })
        assertTrue(cleared.scene.nodes.any { it.name == "WarmLamp" })
    }

    @Test
    fun linkedInstancingSharesMeshDataAcrossRuntimeAndSerializerReload() {
        val script = """
            import dpy
            dpy.add_primitive("cube", name="HeroCrate", x=0, y=0.5, z=0)
            dpy.duplicate_linked("HeroCrate", new_name="LinkedCrate1", x=2.5, y=0.5, z=0)
            dpy.duplicate_linked("HeroCrate", new_name="LinkedCrate2", x=-2.5, y=0.5, z=1)
        """.trimIndent()

        val res = DraftRigScriptEngine.runScript(SceneDocument(projectName = "LinkTest"), script)
        assertTrue("Expected script success, got: ${res.error}", res.ok)
        val scene = res.scene

        val hero = scene.nodes.first { it.name == "HeroCrate" }
        val linked1 = scene.nodes.first { it.name == "LinkedCrate1" }
        val linked2 = scene.nodes.first { it.name == "LinkedCrate2" }

        assertNotNull(hero.sharedMeshId)
        assertEquals(hero.sharedMeshId, linked1.sharedMeshId)
        assertEquals(hero.sharedMeshId, linked2.sharedMeshId)
        assertSame("Linked duplicate 1 must share exact MeshData instance", hero.mesh, linked1.mesh)
        assertSame("Linked duplicate 2 must share exact MeshData instance", hero.mesh, linked2.mesh)
        assertEquals(2.5f, linked1.transform.position.x, 1e-4f)
        assertEquals(-2.5f, linked2.transform.position.x, 1e-4f)

        // Serializer deduplication: JSON preserves sharedMeshId and restores identical MeshData references
        val json = SceneSerializer.serializeScene(scene)
        assertTrue("Serialized JSON should contain sharedMeshId", json.contains("\"sharedMeshId\""))
        val restored = SceneSerializer.deserializeScene(json)
        val rHero = restored.nodes.first { it.name == "HeroCrate" }
        val rLinked1 = restored.nodes.first { it.name == "LinkedCrate1" }
        val rLinked2 = restored.nodes.first { it.name == "LinkedCrate2" }
        assertEquals(hero.sharedMeshId, rHero.sharedMeshId)
        assertSame("Deserialized linked nodes must share exact MeshData reference", rHero.mesh, rLinked1.mesh)
        assertSame("Deserialized linked nodes must share exact MeshData reference", rHero.mesh, rLinked2.mesh)

        // InstancedBatchPlanner splits by lightMask & wetness while grouping sharedMeshId
        val sigA = MaterialRenderSignature.from(MaterialData(wetness = 0.0f))
        val sigWet = MaterialRenderSignature.from(MaterialData(wetness = 0.75f))
        assertNotEquals("Different wetness values must produce distinct instancing signatures", sigA, sigWet)

        val candidates = listOf(rHero, rLinked1, rLinked2).map { node ->
            InstancedDrawCandidate(
                payload = node.id,
                meshCacheKey = "shared:${node.sharedMeshId}",
                materialSignature = sigA,
                worldMatrix = node.transform.toMatrix(),
                isStaticNonSkinned = true,
                isSelected = false,
                isOpaque = true,
                isMediaPlane = false,
                hasActiveFacialOverlay = false,
                lightMask = node.lightMask
            )
        }
        val plan = InstancedBatchPlanner.planSolid(candidates, isEditOrWireframeMode = false)
        assertEquals(1, plan.batches.size)
        assertEquals(3, plan.batches.first().instanceCount)
        assertTrue(plan.singles.isEmpty())
    }

    @Test
    fun pivotRecenterPreservesWorldSpaceVertexPositionsAndDetachesSharedMesh() {
        val cubeMesh = PrimitiveMeshFactory.createCube(size = 1.0f)
        val origNode = SceneNode(
            name = "Box",
            nodeType = NodeType.MESH,
            primitiveKind = PrimitiveKind.CUBE,
            transform = Transform3D(position = Vec3(1f, 2f, -1f)),
            mesh = cubeMesh,
            sharedMeshId = "shared_box_1"
        )
        val scene = SceneDocument(projectName = "PivotTest", nodes = listOf(origNode))

        // Capture original world-space vertex positions
        fun worldVerts(node: SceneNode): List<Vec3> {
            val m = node.mesh!!
            val mat = node.transform.toMatrix()
            return (0 until m.vertexCount).map { i ->
                Math3D.transformPoint(
                    mat,
                    Vec3(m.vertices[i * 3], m.vertices[i * 3 + 1], m.vertices[i * 3 + 2])
                )
            }
        }
        val beforeWorld = worldVerts(origNode)

        // Apply dpy.set_pivot("Box", mode="BOTTOM")
        val res = DraftRigScriptEngine.runScript(scene, "import dpy\ndpy.set_pivot(\"Box\", mode=\"BOTTOM\")")
        assertTrue("Expected set_pivot success, got: ${res.error}", res.ok)
        val updated = res.scene.nodes.first { it.name == "Box" }

        assertNull("Shifting pivot must detach sharedMeshId so other linked instances aren't corrupted", updated.sharedMeshId)
        val boundsAfter = updated.mesh!!.computeLocalBounds()
        assertEquals("BOTTOM pivot must place local minY at 0", 0f, boundsAfter.min.y, 1e-4f)

        val afterWorld = worldVerts(updated)
        assertEquals(beforeWorld.size, afterWorld.size)
        for (i in beforeWorld.indices) {
            assertEquals("World X[$i] must remain invariant", beforeWorld[i].x, afterWorld[i].x, 1e-3f)
            assertEquals("World Y[$i] must remain invariant", beforeWorld[i].y, afterWorld[i].y, 1e-3f)
            assertEquals("World Z[$i] must remain invariant", beforeWorld[i].z, afterWorld[i].z, 1e-3f)
        }

        // Direct MeshEditingOps.shiftMeshOrigin check
        val shifted = MeshEditingOps.shiftMeshOrigin(cubeMesh, Vec3(0f, -0.5f, 0f))
        assertEquals(0f, shifted.computeLocalBounds().min.y, 1e-4f)
    }

    @Test
    fun serializerHandlesLegacyJsonAndRoundTripsAllPhase1Fields() {
        val legacyJson = """
            {
              "version": 1,
              "projectId": "legacy-001",
              "projectName": "Old Project",
              "nodes": [
                {
                  "id": "n1",
                  "name": "LegacyCube",
                  "nodeType": "MESH",
                  "primitiveKind": "CUBE",
                  "transform": {"pos":[0,0.5,0],"rot":[0,0,0],"scale":[1,1,1]},
                  "material": {"name":"Mat","baseColor":4284704497,"roughness":0.45,"metallic":0.15}
                }
              ],
              "timeline": {"fps":30,"totalFrames":120}
            }
        """.trimIndent()

        val legacyDoc = SceneSerializer.deserializeScene(legacyJson)
        assertEquals("Old Project", legacyDoc.projectName)
        assertEquals(AspectRatioPreset.RATIO_16_9, legacyDoc.aspectRatioPreset)
        assertTrue(legacyDoc.hiddenLayers.isEmpty())
        val n1 = legacyDoc.nodes.first()
        assertEquals("Default", n1.layerName)
        assertTrue(n1.castShadow)
        assertEquals(LightMasks.ALL, n1.lightMask)
        assertEquals(0f, n1.material.wetness, 1e-5f)

        // Now build a rich Phase 1 scene and verify full round-trip
        val richScene = SceneDocument(
            projectName = "Phase1Rich",
            hiddenLayers = setOf("Guides", "HiddenProps"),
            aspectRatioPreset = AspectRatioPreset.RATIO_9_16,
            skyConfig = SkyEnvironmentConfig(
                preset = SkyEnvironmentPreset.VILLAGE_SUNSET,
                sunElevationDeg = 33f,
                sunAzimuthDeg = -72f,
                skyPanoramaPath = "/data/user/0/test/files/sky_360.jpg",
                skyPanoramaRotationDeg = 145f,
                skyPanoramaExposure = 1.35f,
                heightFogDensity = 0.42f,
                heightFogHeight = 6.5f,
                heightFogColor = 0xFFCCDDEE,
                cloudDensity = 0.68f,
                bloomIntensity = 0.55f
            ),
            nodes = listOf(
                SceneNode(
                    name = "WetBackdrop",
                    nodeType = NodeType.MESH,
                    primitiveKind = PrimitiveKind.PLANE,
                    mesh = PrimitiveMeshFactory.createPlane(8f, 4.5f),
                    layerName = "Backdrop",
                    castShadow = false,
                    lightMask = LightMasks.SKY_BACKDROP,
                    material = MaterialData(
                        emissionStrength = 2.4f,
                        wetness = 0.85f
                    )
                )
            )
        )

        val roundTripped = SceneSerializer.deserializeScene(SceneSerializer.serializeScene(richScene))
        assertEquals(AspectRatioPreset.RATIO_9_16, roundTripped.aspectRatioPreset)
        assertEquals(setOf("Guides", "HiddenProps"), roundTripped.hiddenLayers)
        assertEquals("/data/user/0/test/files/sky_360.jpg", roundTripped.skyConfig.skyPanoramaPath)
        assertEquals(145f, roundTripped.skyConfig.skyPanoramaRotationDeg, 1e-4f)
        assertEquals(1.35f, roundTripped.skyConfig.skyPanoramaExposure, 1e-4f)
        assertEquals(0.42f, roundTripped.skyConfig.heightFogDensity, 1e-4f)
        assertEquals(6.5f, roundTripped.skyConfig.heightFogHeight, 1e-4f)
        assertEquals(0xFFCCDDEEL, roundTripped.skyConfig.heightFogColor)
        assertEquals(0.68f, roundTripped.skyConfig.cloudDensity, 1e-4f)
        assertEquals(0.55f, roundTripped.skyConfig.bloomIntensity, 1e-4f)
        val restoredNode = roundTripped.nodes.first()
        assertEquals("Backdrop", restoredNode.layerName)
        assertFalse(restoredNode.castShadow)
        assertEquals(LightMasks.SKY_BACKDROP, restoredNode.lightMask)
        assertEquals(2.4f, restoredNode.material.emissionStrength, 1e-4f)
        assertEquals(0.85f, restoredNode.material.wetness, 1e-4f)
    }

    @Test
    fun dpy123CommandsAreInSyncAndPocketPySignaturesFollowCrashGuardrails() {
        assertEquals(280, DpyApiRegistry.allCommands.size)
        assertEquals(DpyApiRegistry.allCommands.map { it.op }.toSet(), DraftRigScriptEngine.SUPPORTED_OPS)

        // Verify all 15 new Phase 1 commands execute cleanly through JVM script engine
        val fullPhase1Script = """
            import dpy
            dpy.begin_layer("Set")
            dpy.add_primitive("cube", name="Pillar", x=0, y=0.5, z=0)
            dpy.duplicate_linked("Pillar", new_name="Pillar2", x=2, y=0.5, z=0)
            dpy.set_cast_shadow("Pillar2", False)
            dpy.set_emission("Pillar", 2.5, "#FFAA00")
            dpy.set_wetness("Pillar", 0.8)
            dpy.set_pivot("Pillar", "BOTTOM")
            dpy.set_sun_angles(45, 38)
            dpy.set_sky_panorama("/tmp/test_sky.jpg", 90, 1.2)
            dpy.add_backdrop_plane(name="SkyCard", width=10, height=6)
            dpy.set_height_fog(0.35, 5.0, "#AACCFF")
            dpy.set_bloom(0.6)
            dpy.set_light_mask("SkyCard", "SKY_BACKDROP")
            dpy.set_aspect_ratio("9:16")
            dpy.set_layer_visible("Set", True)
        """.trimIndent()
        val exec = DraftRigScriptEngine.runScript(SceneDocument(projectName = "Phase1Script"), fullPhase1Script)
        assertTrue("Expected all 15 Phase 1 dpy commands to succeed, got: ${exec.error}", exec.ok)
        val sc = exec.scene
        assertEquals(AspectRatioPreset.RATIO_9_16, sc.aspectRatioPreset)
        assertEquals(45f, sc.skyConfig.sunAzimuthDeg, 1e-3f)
        assertEquals(38f, sc.skyConfig.sunElevationDeg, 1e-3f)
        assertEquals("/tmp/test_sky.jpg", sc.skyConfig.skyPanoramaPath)
        assertEquals(90f, sc.skyConfig.skyPanoramaRotationDeg, 1e-3f)
        assertEquals(1.2f, sc.skyConfig.skyPanoramaExposure, 1e-3f)
        assertEquals(0.35f, sc.skyConfig.heightFogDensity, 1e-3f)
        assertEquals(5.0f, sc.skyConfig.heightFogHeight, 1e-3f)
        assertEquals(0.6f, sc.skyConfig.bloomIntensity, 1e-3f)
        val pillar = sc.nodes.first { it.name == "Pillar" }
        val pillar2 = sc.nodes.first { it.name == "Pillar2" }
        val skyCard = sc.nodes.first { it.name == "SkyCard" }
        assertEquals(2.5f, pillar.material.emissionStrength, 1e-3f)
        assertEquals(0.8f, pillar.material.wetness, 1e-3f)
        assertFalse(pillar2.castShadow)
        assertEquals(LightMasks.SKY_BACKDROP, skyCard.lightMask)
        assertFalse("Backdrop plane must not cast shadow by default", skyCard.castShadow)

        // Static guardrail scan of pocketpy_jni.cpp: all py_bind signatures < 244 chars & zero [] / {} defaults
        val cppFile = resolveProjectFile("app/src/main/cpp/pocketpy_jni.cpp")
        val cppText = cppFile.readText()
        val bindRegex = Regex("""py_bind(?:func)?\s*\(\s*dpy\s*,\s*"([^"]+)"""")
        val boundNames = mutableSetOf<String>()
        bindRegex.findAll(cppText).forEach { match ->
            val sig = match.groupValues[1]
            val fnName = sig.substringBefore('(').trim()
            boundNames.add(fnName)
            assertTrue(
                "PocketPy signature '$sig' exceeds 244-char safety limit (${sig.length})",
                sig.length < 244
            )
            assertFalse(
                "PocketPy signature '$sig' uses forbidden [] default parameter",
                sig.contains("=[]") || sig.contains("= []")
            )
            assertFalse(
                "PocketPy signature '$sig' uses forbidden {} default parameter",
                sig.contains("={}") || sig.contains("= {}")
            )
        }
        assertEquals(
            "pocketpy_jni.cpp py_bind commands must match DpyApiRegistry 100%",
            DpyApiRegistry.allCommands.map { it.op }.toSet(),
            boundNames
        )
    }

    @Test
    fun aspectRatioPresetsProduce16AlignedDimensionsAcrossAllExportFallbackTiers() {
        for (preset in AspectRatioPreset.entries) {
            for (res in listOf(ExportResolution.HD_720, ExportResolution.FHD_1080)) {
                val req = VideoExportRequest(resolution = res, fps = 30, aspectRatioPreset = preset)
                val (targetW, targetH) = VideoExporter.resolveTargetDimensions(req)
                assertEquals("$preset $res width must be 16-aligned", 0, targetW % 16)
                assertEquals("$preset $res height must be 16-aligned", 0, targetH % 16)

                when (preset) {
                    AspectRatioPreset.RATIO_16_9 -> assertTrue("16:9 must be landscape", targetW > targetH)
                    AspectRatioPreset.RATIO_9_16 -> assertTrue("9:16 must be portrait", targetH > targetW)
                    AspectRatioPreset.RATIO_1_1 -> assertEquals("1:1 must be square", targetW, targetH)
                    AspectRatioPreset.RATIO_4_5 -> assertTrue("4:5 must be portrait", targetH > targetW)
                    AspectRatioPreset.RATIO_21_9 -> assertTrue("21:9 must be ultrawide landscape", targetW > targetH)
                }

                val plan = VideoExporter.buildEncoderFallbackPlan(req, 30)
                assertEquals(5, plan.size)
                plan.forEach { tier ->
                    assertEquals("Tier ${tier.tier} width must be 16-aligned", 0, tier.targetWidth % 16)
                    assertEquals("Tier ${tier.tier} height must be 16-aligned", 0, tier.targetHeight % 16)
                    when (preset) {
                        AspectRatioPreset.RATIO_16_9 -> assertTrue(tier.targetWidth > tier.targetHeight)
                        AspectRatioPreset.RATIO_9_16 -> assertTrue(tier.targetHeight > tier.targetWidth)
                        AspectRatioPreset.RATIO_1_1 -> assertEquals(tier.targetWidth, tier.targetHeight)
                        AspectRatioPreset.RATIO_4_5 -> assertTrue(tier.targetHeight > tier.targetWidth)
                        AspectRatioPreset.RATIO_21_9 -> assertTrue(tier.targetWidth > tier.targetHeight)
                    }
                }
            }
        }
    }

    @Test
    fun greenScreenEnforcesStrictChromaPurityOverAtmosphereAndPanorama() {
        val cfg = SkyEnvironmentConfig(
            preset = SkyEnvironmentPreset.VILLAGE_SUNSET,
            greenScreenEnabled = true,
            fogEnabled = true,
            skyPanoramaPath = "/tmp/sky.jpg",
            heightFogDensity = 0.8f,
            bloomIntensity = 0.9f,
            cloudDensity = 0.95f
        )
        val evaluated = SkyEnvironmentManager.evaluateLighting(cfg)
        assertNull("Green screen must disable sky panorama", evaluated.skyPanoramaPath)
        assertFalse("Green screen must disable distance fog", evaluated.fogEnabled)
        assertEquals(0f, evaluated.heightFogDensity, 1e-6f)
        assertEquals(0f, evaluated.bloomIntensity, 1e-6f)
        assertEquals(0f, evaluated.cloudDensity, 1e-6f)
        assertEquals(0f, evaluated.skyClearColorLinear[0], 1e-5f)
        assertEquals(1f, evaluated.skyClearColorLinear[1], 1e-5f)
        assertEquals(0f, evaluated.skyClearColorLinear[2], 1e-5f)
    }

    @Test
    fun composeUiHasZeroBlurModifierCalls() {
        val uiDir = resolveProjectFile("app/src/main/java/com/example/ui")
        val offending = mutableListOf<String>()
        uiDir.walkTopDown().filter { it.isFile && it.extension == "kt" }.forEach { file ->
            file.readLines().forEachIndexed { idx, line ->
                if (line.contains(".blur(")) {
                    offending.add("${file.name}:${idx + 1}: ${line.trim()}")
                }
            }
        }
        assertTrue("Zero .blur() calls allowed for 60 FPS UI, found: $offending", offending.isEmpty())
    }
}
