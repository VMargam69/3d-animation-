package com.example

import com.example.data.SavedMaterialEntity
import com.example.data.SceneSerializer
import com.example.engine.animation.AnimationEvaluator
import com.example.engine.animation.AnimationPresets
import com.example.engine.animation.EyeblinkMode
import com.example.engine.animation.IkSolver
import com.example.engine.animation.ModularActionEngine
import com.example.engine.animation.ModularChannel
import com.example.engine.animation.ModularControlSelection
import com.example.engine.animation.ModularPresetCatalog
import com.example.engine.animation.SpeakingMode
import com.example.engine.gl.SkinTextureGenerator
import com.example.engine.io.GlbExporter
import com.example.engine.io.ModelImporter
import com.example.engine.io.VideoExporter
import com.example.engine.model.AnimationClipTrack
import com.example.engine.model.BackdropPreset
import com.example.engine.model.CharacterArchetype
import com.example.engine.model.CharacterBuildSpec
import com.example.engine.model.CharacterMeshBuilder
import com.example.engine.model.Environment3DFactory
import com.example.engine.model.IkLimb
import com.example.engine.model.InterpolationType
import com.example.engine.model.Keyframe
import com.example.engine.model.KeyframeProperty
import com.example.engine.model.Math3D
import com.example.engine.model.MeshEditingOps
import com.example.engine.model.NodeType
import com.example.engine.model.PrimitiveKind
import com.example.engine.model.PrimitiveMeshFactory
import com.example.engine.model.SceneDocument
import com.example.engine.model.SceneNode
import com.example.engine.model.TimelineState
import com.example.engine.model.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ExampleUnitTest {

    @Test
    fun primitiveMeshFactoryGeneratesAllPrimitives() {
        val kinds = PrimitiveKind.entries.filter { it != PrimitiveKind.CUSTOM }
        for (kind in kinds) {
            val mesh = PrimitiveMeshFactory.createPrimitive(kind)
            assertTrue("Expected vertices for $kind", mesh.vertexCount >= 3)
            assertTrue("Expected triangles for $kind", mesh.triangleCount >= 1)
            assertEquals(mesh.vertexCount * 3, mesh.normals.size)
            assertEquals(mesh.vertexCount * 2, mesh.uvs.size)
        }
    }

    @Test
    fun editModeOperationsMutateReal3dTopology() {
        val cube = PrimitiveMeshFactory.createPrimitive(PrimitiveKind.CUBE)
        assertEquals(24, cube.vertexCount)
        assertEquals(12, cube.triangleCount)

        val extruded = MeshEditingOps.extrudeFace(cube, 0, 0.35f)
        assertEquals(27, extruded.vertexCount)
        assertEquals(18, extruded.triangleCount)

        val inset = MeshEditingOps.insetFace(cube, 0, 0.25f)
        assertEquals(27, inset.vertexCount)

        val subdivided = MeshEditingOps.subdivideMesh(cube)
        assertEquals(48, subdivided.triangleCount)

        val beveled = MeshEditingOps.bevelMesh(cube, 0.2f)
        assertEquals(48, beveled.triangleCount)
    }

    @Test
    fun riggedCharacterAndAnimationPresetsEvaluateCleanly() {
        val hero = CharacterMeshBuilder.buildRiggedCharacterNode(
            CharacterBuildSpec(name = "Test Rig", skinColorOverride = 0xFFD99B6EL)
        )
        assertTrue((hero.skeleton?.bones?.size ?: 0) >= 11)
        assertTrue((hero.mesh?.vertexCount ?: 0) > 100)

        assertEquals(16, AnimationPresets.allPresets.size)
        for (preset in AnimationPresets.allPresets) {
            val (hipDelta, bonePose) = AnimationPresets.evaluatePreset(preset.id, 0.25f)
            assertTrue("Preset ${preset.id} should drive bones or root motion", bonePose.isNotEmpty() || hipDelta != Vec3.ZERO)
            assertTrue("Preset ${preset.id} hipDelta must be finite", hipDelta.x.isFinite() && hipDelta.y.isFinite() && hipDelta.z.isFinite())
        }
    }

    @Test
    fun allCharacterArchetypesAndBuiltInStylesBuildMultiColorMeshes() {
        val styleIds = listOf(
            "char_streetwear_maya",
            "char_desi_hero", "char_cyber_bot", "char_royal_knight",
            "char_desi_police", "char_western_ranger", "char_indo_dancer",
            "char_village_farmer", "char_school_student", "char_doctor",
            "char_blender_mannequin"
        )
        for (sid in styleIds) {
            val node = CharacterMeshBuilder.buildRiggedCharacterNode(
                CharacterBuildSpec(name = sid, styleId = sid)
            )
            val mesh = requireNotNull(node.mesh)
            assertTrue("$sid should use vertex colors", mesh.useVertexColors)
            assertEquals("$sid colors array length mismatch", mesh.vertexCount * 3, mesh.colors.size)
            assertTrue("$sid should have rich sculpted geometry", mesh.triangleCount >= 400)
        }

        val redPanda = CharacterMeshBuilder.buildRiggedCharacterNode(
            CharacterBuildSpec(name = "Momo Red Panda", bodyType = CharacterArchetype.QUADRUPED, styleId = "char_red_panda")
        )
        val rpMesh = requireNotNull(redPanda.mesh)
        assertTrue(rpMesh.useVertexColors)
        assertTrue((redPanda.skeleton?.bones?.size ?: 0) == 6)
        assertTrue(rpMesh.triangleCount >= 300)

        for (arch in CharacterArchetype.entries) {
            val node = CharacterMeshBuilder.buildRiggedCharacterNode(
                CharacterBuildSpec(name = arch.name, bodyType = arch)
            )
            val mesh = requireNotNull(node.mesh)
            assertTrue("$arch should use vertex colors", mesh.useVertexColors)
            assertEquals("$arch colors array length mismatch", mesh.vertexCount * 3, mesh.colors.size)
            assertEquals("$arch normals array length mismatch", mesh.vertexCount * 3, mesh.normals.size)
            assertTrue("$arch should have triangles", mesh.triangleCount >= 100)
        }
    }

    @Test
    fun inverseKinematicsSolverHandlesAllFourLimbsAndPoseMirrorBlend() {
        val maya = CharacterMeshBuilder.buildRiggedCharacterNode(
            CharacterBuildSpec(name = "Maya", styleId = "char_streetwear_maya")
        )
        val skel = requireNotNull(maya.skeleton)
        val worldMat = Math3D.identity()
        val handles = IkSolver.computeIkHandleWorldPositions(skel, worldMat)
        assertEquals(4, handles.size)

        for (limb in IkLimb.entries) {
            val startTip = requireNotNull(handles[limb])
            val target = startTip + Vec3(0.18f, 0.25f, 0.22f)
            val res = IkSolver.solveLimbIk(skel, worldMat, emptyMap(), limb, target, poleAngleDeg = 10f)
            assertNotNull("IK solve failed for $limb", res)
            val r = res!!
            assertTrue(r.upperRotation.x.isFinite() && r.upperRotation.y.isFinite() && r.upperRotation.z.isFinite())
            assertTrue(r.lowerRotation.x.isFinite() && r.lowerRotation.y.isFinite() && r.lowerRotation.z.isFinite())
        }

        val pose = mapOf(
            "l_upper_arm" to Vec3(-40f, 10f, 25f),
            "r_upper_arm" to Vec3(5f, -5f, -10f)
        )
        val mirrored = IkSolver.mirrorPose(pose)
        assertEquals(-40f, mirrored["r_upper_arm"]!!.x, 0.01f)
        assertEquals(-25f, mirrored["r_upper_arm"]!!.z, 0.01f)

        val blended = IkSolver.blendPoses(emptyMap(), pose, 0.5f)
        assertEquals(-20f, blended["l_upper_arm"]!!.x, 0.01f)

        val roundtrip = SceneSerializer.deserializePoseMap(SceneSerializer.serializePoseMap(pose))
        assertEquals(-40f, roundtrip["l_upper_arm"]!!.x, 0.01f)
    }

    @Test
    fun multiFormatBlenderExportAndImportRoundTripAllFormats() {
        val hero = CharacterMeshBuilder.buildRiggedCharacterNode(
            CharacterBuildSpec(name = "Maya Streetwear", styleId = "char_streetwear_maya")
        )
        val scene = SceneDocument(projectName = "ExportTest", nodes = listOf(hero))

        // 1. OBJ round-trip
        val objStr = GlbExporter.serializeSceneToObjString(scene)
        assertTrue(objStr.contains("v "))
        val objReport = ModelImporter.importFromBytes(null, "test_maya.obj", objStr.toByteArray())
        assertTrue("OBJ import failed", objReport.supported && objReport.triangleCount > 100)

        // 2. FBX ASCII round-trip
        val fbxStr = GlbExporter.serializeSceneToFbxString(scene)
        assertTrue(fbxStr.contains("FBXHeaderExtension"))
        val fbxReport = ModelImporter.importFromBytes(null, "test_maya.fbx", fbxStr.toByteArray())
        assertTrue("FBX ASCII import failed", fbxReport.supported && fbxReport.triangleCount > 100)

        // 3. PLY round-trip
        val plyStr = GlbExporter.serializeSceneToPlyString(scene)
        assertTrue(plyStr.startsWith("ply"))
        val plyReport = ModelImporter.importFromBytes(null, "test_maya.ply", plyStr.toByteArray())
        assertTrue("PLY import failed", plyReport.supported && plyReport.triangleCount > 100)

        // 4. DAE (Collada) round-trip
        val daeStr = GlbExporter.serializeSceneToDaeString(scene)
        assertTrue(daeStr.contains("<COLLADA"))
        val daeReport = ModelImporter.importFromBytes(null, "test_maya.dae", daeStr.toByteArray())
        assertTrue("DAE import failed", daeReport.supported && daeReport.triangleCount > 100)

        // 5. STL Binary round-trip
        val stlBytes = GlbExporter.serializeSceneToStlBytes(scene)
        assertTrue(stlBytes.size > 84)
        val stlReport = ModelImporter.importFromBytes(null, "test_maya.stl", stlBytes)
        assertTrue("STL import failed", stlReport.supported && stlReport.triangleCount > 100)

        // 6. ZIP bundle (.fbm.zip) containing OBJ + MTL
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            zos.putNextEntry(ZipEntry("character.obj"))
            zos.write(objStr.toByteArray())
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("character.mtl"))
            zos.write("newmtl skin\nKd 0.90 0.72 0.58\n".toByteArray())
            zos.closeEntry()
        }
        val zipReport = ModelImporter.importFromBytes(null, "Woman_01.fbm.zip", baos.toByteArray())
        assertTrue("ZIP bundle import failed", zipReport.supported && zipReport.triangleCount > 100)
    }

    @Test
    fun all3DEnvironmentSetsAndProEasingCurvesEvaluateCleanly() {
        for (backdrop in BackdropPreset.entries) {
            val envNode = Environment3DFactory.buildEnvironmentSetNode(backdrop)
            assertNotNull("Expected 3D set for $backdrop", envNode)
            val mesh = requireNotNull(envNode?.mesh)
            assertTrue("Expected triangles for $backdrop", mesh.triangleCount >= 40)
            assertTrue(Environment3DFactory.buildLightsForBackdrop(backdrop).isNotEmpty())
        }

        val cube = SceneNode(id = "c1", name = "Cube", nodeType = NodeType.MESH, mesh = PrimitiveMeshFactory.createCube())
        for (curve in InterpolationType.entries) {
            val kfs = listOf(
                Keyframe(targetNodeId = "c1", frame = 0, property = KeyframeProperty.POSITION, vec3Value = Vec3(0f, 0f, 0f), interpolation = curve),
                Keyframe(targetNodeId = "c1", frame = 20, property = KeyframeProperty.POSITION, vec3Value = Vec3(4f, 2f, 0f), interpolation = curve)
            )
            val doc = SceneDocument(nodes = listOf(cube), timeline = TimelineState(keyframes = kfs))
            val mid = AnimationEvaluator.evaluate(doc, 10f).nodeStates["c1"]!!.transform.position
            assertTrue("Curve $curve produced non-finite value", mid.x.isFinite() && mid.y.isFinite())
        }
    }

    @Test
    fun animationEvaluatorHandlesCyclicParentHierarchySafely() {
        val a = SceneNode(id = "node_a", name = "A", nodeType = NodeType.MESH, parentId = "node_b")
        val b = SceneNode(id = "node_b", name = "B", nodeType = NodeType.MESH, parentId = "node_a")
        val doc = SceneDocument(nodes = listOf(a, b))
        val eval = AnimationEvaluator.evaluate(doc, 0f)
        assertEquals(2, eval.nodeStates.size)
        assertTrue(eval.nodeStates["node_a"]!!.worldMatrix.all { it.isFinite() })
        assertTrue(eval.nodeStates["node_b"]!!.worldMatrix.all { it.isFinite() })
    }

    @Test
    fun videoExporterPreservesExact1080pAspectRatioAndMaterialLibraryMapsPbrChannels() {
        val (w1080, h1080) = VideoExporter.computeAspectPreservingDimensions(1920, 1080, 2, 2)
        assertEquals(1920, w1080)
        assertEquals(1080, h1080)

        val (wReel, hReel) = VideoExporter.computeAspectPreservingDimensions(1080, 1920, 2, 2)
        assertEquals(1080, wReel)
        assertEquals(1920, hReel)

        val (w480, h480) = VideoExporter.computeAspectPreservingDimensions(854, 480, 2, 2)
        assertEquals(854, w480)
        assertEquals(480, h480)

        val entity = SavedMaterialEntity(
            id = "mat_test_pbr",
            name = "Custom Titanium",
            category = "Metals",
            shaderStyle = "PBR",
            baseColorHex = 0xFFC0C7D0,
            roughness = 0.22f,
            metallic = 0.92f,
            opacity = 0.85f,
            normalStrength = 1.4f,
            albedoMapPath = "/tmp/albedo.png",
            metallicMapPath = "/tmp/metal.png",
            roughnessMapPath = "/tmp/rough.png",
            normalMapPath = "/tmp/normal.png"
        )
        val mat = entity.toMaterialData()
        assertEquals("Custom Titanium", mat.name)
        assertEquals(0.92f, mat.metallic, 0.001f)
        assertEquals(0.22f, mat.roughness, 0.001f)
        assertEquals(0.85f, mat.opacity, 0.001f)
        assertEquals(1.4f, mat.normalStrength, 0.001f)
        assertEquals("/tmp/albedo.png", mat.texturePath)
        assertEquals("/tmp/metal.png", mat.metallicMapPath)
        assertEquals("/tmp/rough.png", mat.roughnessMapPath)
        assertEquals("/tmp/normal.png", mat.normalMapPath)
    }

    @Test
    fun smoothMultiBoneSkinningAndHighResTexturesWorkAcrossAllArchetypes() {
        assertEquals(512, SkinTextureGenerator.TEXTURE_SIZE)

        val maya = CharacterMeshBuilder.buildRiggedCharacterNode(
            CharacterBuildSpec(name = "Maya LBS", styleId = "char_streetwear_maya")
        )
        val mesh = requireNotNull(maya.mesh)
        val skel = requireNotNull(maya.skeleton)
        val boneCount = skel.bones.size
        assertEquals(mesh.vertexCount * 4, mesh.jointIndices.size)
        assertEquals(mesh.vertexCount * 4, mesh.jointWeights.size)

        var multiBoneVerts = 0
        for (v in 0 until mesh.vertexCount) {
            val base = v * 4
            var weightSum = 0f
            var nonZero = 0
            for (k in 0..3) {
                val bIdx = mesh.jointIndices[base + k]
                val w = mesh.jointWeights[base + k]
                assertTrue("Bone index $bIdx out of range [0, $boneCount)", bIdx in 0 until boneCount)
                assertTrue("Weight must be finite & non-negative", w.isFinite() && w >= 0f)
                if (w > 0.01f) nonZero++
                weightSum += w
            }
            assertEquals("Vertex $v bone weights must normalize to 1.0", 1.0f, weightSum, 0.005f)
            if (nonZero >= 2) multiBoneVerts++
        }
        assertTrue(
            "Expected smooth multi-bone joint blending (>= 80 blended vertices), got $multiBoneVerts",
            multiBoneVerts >= 80
        )

        for (arch in CharacterArchetype.entries) {
            val node = CharacterMeshBuilder.buildRiggedCharacterNode(
                CharacterBuildSpec(name = arch.name, bodyType = arch)
            )
            val m = requireNotNull(node.mesh)
            for (v in 0 until m.vertexCount) {
                val nx = m.normals[v * 3]
                val ny = m.normals[v * 3 + 1]
                val nz = m.normals[v * 3 + 2]
                val len = kotlin.math.sqrt(nx * nx + ny * ny + nz * nz)
                assertTrue("$arch vertex $v normal must be finite unit-length, was $len", len.isFinite() && len in 0.95f..1.05f)
            }
        }
    }

    @Test
    fun modularControlCatalogHasAll159UniquePresetsAndCleanSearch() {
        assertTrue("Expected >= 45 expressions, got ${ModularPresetCatalog.expressions.size}", ModularPresetCatalog.expressions.size >= 45)
        assertTrue("Expected >= 83 hand parts, got ${ModularPresetCatalog.handParts.size}", ModularPresetCatalog.handParts.size >= 83)
        assertTrue("Expected >= 31 leg parts, got ${ModularPresetCatalog.legParts.size}", ModularPresetCatalog.legParts.size >= 31)
        assertTrue("Expected >= 159 total presets, got ${ModularPresetCatalog.allPresets.size}", ModularPresetCatalog.allPresets.size >= 159)

        val uniqueIds = ModularPresetCatalog.allPresets.map { it.id }.toSet()
        assertEquals("All modular preset IDs must be unique", ModularPresetCatalog.allPresets.size, uniqueIds.size)

        for (expr in ModularPresetCatalog.expressions) {
            assertEquals(ModularChannel.EXPRESSION, expr.channel)
            assertNotNull("Expression ${expr.id} must define a facial profile", expr.facial)
        }
        for (hand in ModularPresetCatalog.handParts) {
            assertEquals(ModularChannel.HAND_PART, hand.channel)
            assertTrue("Hand Part ${hand.id} must define upper-body bone curves", hand.boneCurves.isNotEmpty())
        }
        for (leg in ModularPresetCatalog.legParts) {
            assertEquals(ModularChannel.LEG_PART, leg.channel)
            assertTrue(
                "Leg Part ${leg.id} must define lower-body curves or hip motion",
                leg.boneCurves.isNotEmpty() || leg.hipOffsetY != 0f || leg.hipBobAmp != 0f
            )
        }

        // Verify live search filtering across Desi/Village/Storytelling pack
        assertTrue(ModularPresetCatalog.search("bori", ModularChannel.HAND_PART).size >= 3)
        assertTrue(ModularPresetCatalog.search("namaskar", ModularChannel.HAND_PART).isNotEmpty())
        assertTrue(ModularPresetCatalog.search("lantern", ModularChannel.EXPRESSION).isNotEmpty())
        assertTrue(ModularPresetCatalog.search("sitting", ModularChannel.LEG_PART).size >= 3)
        assertTrue(ModularPresetCatalog.search("chai", ModularChannel.HAND_PART).isNotEmpty())
    }

    @Test
    fun modularActionEngineBlendsAllFiveChannelsWithoutOverwritingAndCrossFadesSmoothly() {
        val mixed = ModularControlSelection(
            speakingMode = SpeakingMode.YES,
            eyeblinkMode = EyeblinkMode.EYE_CLOSED,
            expressionId = "expr_laugh_face",
            handPartId = "hand_namaskar",
            legPartId = "leg_walk",
            durationFrames = 90
        )

        // Encode / Decode persistence round-trip
        val encoded = ModularActionEngine.encodeSelection(mixed)
        assertTrue(ModularActionEngine.isModularClipPresetId(encoded))
        val decoded = requireNotNull(ModularActionEngine.decodeSelection(encoded, 90))
        assertEquals(mixed, decoded)

        // Evaluate mixed channels and verify strict bone-mask isolation
        val handOnly = ModularActionEngine.evaluate(
            ModularControlSelection(handPartId = "hand_namaskar"),
            phase = 0.25f,
            timeSec = 0.75f
        )
        val legOnly = ModularActionEngine.evaluate(
            ModularControlSelection(legPartId = "leg_walk"),
            phase = 0.25f,
            timeSec = 0.75f
        )
        val combined = ModularActionEngine.evaluate(mixed, phase = 0.25f, timeSec = 0.75f)

        // Hand bones must match handOnly exactly; Leg bones must match legOnly exactly
        assertEquals(handOnly.boneRotations["l_upper_arm"]!!.x, combined.boneRotations["l_upper_arm"]!!.x, 0.001f)
        assertEquals(handOnly.boneRotations["r_forearm"]!!.x, combined.boneRotations["r_forearm"]!!.x, 0.001f)
        assertEquals(legOnly.boneRotations["l_thigh"]!!.x, combined.boneRotations["l_thigh"]!!.x, 0.001f)
        assertEquals(legOnly.boneRotations["r_shin"]!!.x, combined.boneRotations["r_shin"]!!.x, 0.001f)
        assertTrue("Expression channel must drive head bone", combined.boneRotations["head"] != null)

        // Speaking = YES and Eyeblink = EYE_CLOSED must both be reflected independently
        assertTrue("Speaking YES should open mouth", combined.facialState.mouthOpen > 0.1f)
        assertEquals("EYE_CLOSED should produce blinkAmount = 1f", 1f, combined.facialState.blinkAmount, 0.001f)
        assertEquals("DISABLE blink should produce 0f", 0f, ModularActionEngine.evaluateEyeblink(EyeblinkMode.DISABLE, 0.05f), 0.001f)
        assertTrue("ENABLE blink should blink cleanly near start of cycle", ModularActionEngine.evaluateEyeblink(EyeblinkMode.ENABLE, 0.06f) > 0.5f)
        assertEquals("Speaking NO should produce 0f open", 0f, ModularActionEngine.evaluateSpeaking(SpeakingMode.NO, 1.2f, 0.3f).first, 0.001f)

        // Verify AnimationEvaluator cross-fades cleanly between two consecutive modular clips
        val hero = CharacterMeshBuilder.buildRiggedCharacterNode(
            CharacterBuildSpec(name = "Aarav", styleId = "char_desi_hero")
        )
        val clip1 = AnimationClipTrack(
            targetNodeId = hero.id,
            clipName = "Wave + Walk",
            presetId = ModularActionEngine.encodeSelection(
                ModularControlSelection(handPartId = "hand_wave", legPartId = "leg_walk")
            ),
            startFrame = 0,
            durationFrames = 60,
            loop = true
        )
        val clip2 = AnimationClipTrack(
            targetNodeId = hero.id,
            clipName = "Namaskar + Sit",
            presetId = ModularActionEngine.encodeSelection(
                ModularControlSelection(
                    speakingMode = SpeakingMode.AUTO_LIP_SYNC,
                    eyeblinkMode = EyeblinkMode.ENABLE,
                    expressionId = "expr_happy",
                    handPartId = "hand_namaskar",
                    legPartId = "leg_sitting"
                )
            ),
            startFrame = 30,
            durationFrames = 60,
            loop = true
        )
        val doc = SceneDocument(
            nodes = listOf(hero),
            timeline = TimelineState(clips = listOf(clip1, clip2))
        )

        val beforeSwitch = AnimationEvaluator.evaluate(doc, 29f).nodeStates[hero.id]!!
        val midCrossfade = AnimationEvaluator.evaluate(doc, 33f).nodeStates[hero.id]!!
        val afterCrossfade = AnimationEvaluator.evaluate(doc, 40f).nodeStates[hero.id]!!

        assertTrue(beforeSwitch.facialState.active)
        assertTrue(midCrossfade.facialState.active)
        assertTrue(afterCrossfade.facialState.active)
        // Sitting hipOffsetY is negative, walk is near 0 => midCrossfade Y must sit smoothly between them
        assertTrue(
            "Expected smooth hip Y cross-fade: before=${beforeSwitch.transform.position.y}, mid=${midCrossfade.transform.position.y}, after=${afterCrossfade.transform.position.y}",
            midCrossfade.transform.position.y < beforeSwitch.transform.position.y &&
                midCrossfade.transform.position.y > afterCrossfade.transform.position.y
        )
    }
}
