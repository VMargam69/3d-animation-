package com.example

import com.example.data.SavedMaterialEntity
import com.example.data.SceneSerializer
import com.example.engine.animation.AnimationEvaluator
import com.example.engine.animation.AnimationPresets
import com.example.engine.animation.EyeblinkMode
import com.example.engine.animation.FullBodyAnimationCatalog
import com.example.engine.animation.FullBodyCategory
import com.example.engine.animation.FullBodySilhouetteProjector
import com.example.engine.animation.IkSolver
import com.example.engine.animation.ModularActionEngine
import com.example.engine.animation.ModularChannel
import com.example.engine.animation.ModularControlSelection
import com.example.engine.animation.ModularPresetCatalog
import com.example.engine.animation.ModularPresetCategory
import com.example.engine.animation.PreviewAngleTab
import com.example.engine.animation.SpeakingMode
import com.example.engine.animation.UniversalBoneMapper
import com.example.engine.audio.TimelineAudioManager
import com.example.engine.gl.GlSceneRenderer
import com.example.engine.gl.PbrMaterialProfile
import com.example.engine.gl.ShaderLibrary
import com.example.engine.gl.SkyEnvironmentManager
import com.example.engine.gl.SkinTextureGenerator
import com.example.engine.io.GlbExporter
import com.example.engine.io.MediaPlaneManager
import com.example.engine.io.ModelImporter
import com.example.engine.io.VideoExporter
import com.example.engine.model.AnimationClipTrack
import com.example.engine.model.AudioTrackData
import com.example.engine.model.BackdropPreset
import com.example.engine.model.BoneNode
import com.example.engine.model.CharacterArchetype
import com.example.engine.model.CharacterBuildSpec
import com.example.engine.model.CharacterMeshBuilder
import com.example.engine.model.ChromaKeyMode
import com.example.engine.model.CullMode
import com.example.engine.model.Environment3DFactory
import com.example.engine.model.ExportResolution
import com.example.engine.model.IkLimb
import com.example.engine.model.InterpolationType
import com.example.engine.model.Keyframe
import com.example.engine.model.KeyframeProperty
import com.example.engine.model.LightData
import com.example.engine.model.LightType
import com.example.engine.model.MaterialData
import com.example.engine.model.Math3D
import com.example.engine.model.MediaPlaneData
import com.example.engine.model.MeshEditingOps
import com.example.engine.model.NodeType
import com.example.engine.model.PhysicsBodyData
import com.example.engine.model.PhysicsBodyType
import com.example.engine.model.PrimitiveKind
import com.example.engine.model.PrimitiveMeshFactory
import com.example.engine.model.RenderAlgorithmMode
import com.example.engine.model.RenderQuality
import com.example.engine.model.SceneDocument
import com.example.engine.model.SceneNode
import com.example.engine.model.SkeletonData
import com.example.engine.model.SkyEnvironmentConfig
import com.example.engine.model.SkyEnvironmentPreset
import com.example.engine.model.VideoCodec
import com.example.engine.model.Text3DData
import com.example.engine.model.Text3DMeshFactory
import com.example.engine.model.TimelineState
import com.example.engine.model.Transform3D
import com.example.engine.model.Vec3
import com.example.engine.physics.RigidBodyPhysicsEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.abs
import kotlin.math.sqrt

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

    @Test
    fun universalBoneMapperHandlesMixamoBlenderUnityVrmArchetypesAndUnriggedFallback() {
        UniversalBoneMapper.clearCache()

        fun makeSkel(vararg specs: Triple<String, String?, Vec3>): SkeletonData = SkeletonData(
            bones = specs.map { (id, parent, pos) ->
                BoneNode(id = id, name = id, parentId = parent, localOffset = pos)
            }
        )

        // 1. Mixamo rig
        val mixamo = makeSkel(
            Triple("mixamorig:Hips", null, Vec3(0f, 0.9f, 0f)),
            Triple("mixamorig:Spine1", "mixamorig:Hips", Vec3(0f, 0.25f, 0f)),
            Triple("mixamorig:Head", "mixamorig:Spine1", Vec3(0f, 0.45f, 0f)),
            Triple("mixamorig:LeftArm", "mixamorig:Spine1", Vec3(-0.22f, 0.3f, 0f)),
            Triple("mixamorig:LeftForeArm", "mixamorig:LeftArm", Vec3(-0.25f, 0f, 0f)),
            Triple("mixamorig:RightArm", "mixamorig:Spine1", Vec3(0.22f, 0.3f, 0f)),
            Triple("mixamorig:RightForeArm", "mixamorig:RightArm", Vec3(0.25f, 0f, 0f)),
            Triple("mixamorig:LeftUpLeg", "mixamorig:Hips", Vec3(-0.12f, -0.1f, 0f)),
            Triple("mixamorig:LeftLeg", "mixamorig:LeftUpLeg", Vec3(0f, -0.4f, 0f)),
            Triple("mixamorig:RightUpLeg", "mixamorig:Hips", Vec3(0.12f, -0.1f, 0f)),
            Triple("mixamorig:RightLeg", "mixamorig:RightUpLeg", Vec3(0f, -0.4f, 0f))
        )
        val mixMap = UniversalBoneMapper.resolve(mixamo)
        assertEquals("mixamorig:Hips", mixMap.resolveTarget("hips"))
        assertEquals("mixamorig:Head", mixMap.resolveTarget("head"))
        assertEquals("mixamorig:LeftArm", mixMap.resolveTarget("l_upper_arm"))
        assertEquals("mixamorig:RightForeArm", mixMap.resolveTarget("r_forearm"))
        assertEquals("mixamorig:LeftUpLeg", mixMap.resolveTarget("l_thigh"))
        assertEquals("mixamorig:RightLeg", mixMap.resolveTarget("r_shin"))

        // 2. Blender .L/.R + DEF- prefix rig
        val blender = makeSkel(
            Triple("pelvis", null, Vec3(0f, 0.9f, 0f)),
            Triple("DEF-spine.002", "pelvis", Vec3(0f, 0.3f, 0f)),
            Triple("head", "DEF-spine.002", Vec3(0f, 0.4f, 0f)),
            Triple("DEF-upper_arm.L", "DEF-spine.002", Vec3(-0.2f, 0.25f, 0f)),
            Triple("DEF-forearm.L", "DEF-upper_arm.L", Vec3(-0.25f, 0f, 0f)),
            Triple("DEF-upper_arm.R", "DEF-spine.002", Vec3(0.2f, 0.25f, 0f)),
            Triple("DEF-forearm.R", "DEF-upper_arm.R", Vec3(0.25f, 0f, 0f)),
            Triple("thigh.L", "pelvis", Vec3(-0.1f, -0.1f, 0f)),
            Triple("shin.L", "thigh.L", Vec3(0f, -0.4f, 0f)),
            Triple("thigh.R", "pelvis", Vec3(0.1f, -0.1f, 0f)),
            Triple("shin.R", "thigh.R", Vec3(0f, -0.4f, 0f))
        )
        val blMap = UniversalBoneMapper.resolve(blender)
        assertEquals("pelvis", blMap.resolveTarget("hips"))
        assertEquals("DEF-upper_arm.L", blMap.resolveTarget("l_upper_arm"))
        assertEquals("DEF-forearm.R", blMap.resolveTarget("r_forearm"))
        assertEquals("thigh.L", blMap.resolveTarget("l_thigh"))
        assertEquals("shin.R", blMap.resolveTarget("r_shin"))

        // 3. Unity Humanoid & VRM rigs
        val vrm = makeSkel(
            Triple("J_Bip_C_Hips", null, Vec3(0f, 0.9f, 0f)),
            Triple("J_Bip_C_Chest", "J_Bip_C_Hips", Vec3(0f, 0.3f, 0f)),
            Triple("J_Bip_C_Head", "J_Bip_C_Chest", Vec3(0f, 0.4f, 0f)),
            Triple("J_Bip_L_UpperArm", "J_Bip_C_Chest", Vec3(-0.2f, 0.25f, 0f)),
            Triple("J_Bip_L_LowerArm", "J_Bip_L_UpperArm", Vec3(-0.25f, 0f, 0f)),
            Triple("J_Bip_R_UpperArm", "J_Bip_C_Chest", Vec3(0.2f, 0.25f, 0f)),
            Triple("J_Bip_R_LowerArm", "J_Bip_R_UpperArm", Vec3(0.25f, 0f, 0f)),
            Triple("J_Bip_L_UpperLeg", "J_Bip_C_Hips", Vec3(-0.1f, -0.1f, 0f)),
            Triple("J_Bip_L_LowerLeg", "J_Bip_L_UpperLeg", Vec3(0f, -0.4f, 0f)),
            Triple("J_Bip_R_UpperLeg", "J_Bip_C_Hips", Vec3(0.1f, -0.1f, 0f)),
            Triple("J_Bip_R_LowerLeg", "J_Bip_R_UpperLeg", Vec3(0f, -0.4f, 0f))
        )
        val vrmMap = UniversalBoneMapper.resolve(vrm)
        assertEquals("J_Bip_C_Hips", vrmMap.resolveTarget("hips"))
        assertEquals("J_Bip_C_Head", vrmMap.resolveTarget("head"))
        assertEquals("J_Bip_L_UpperArm", vrmMap.resolveTarget("l_upper_arm"))
        assertEquals("J_Bip_R_LowerLeg", vrmMap.resolveTarget("r_shin"))

        // 4. Unnamed generic spatial hierarchy fallback
        val unnamed = makeSkel(
            Triple("bone_0", null, Vec3(0f, 0.9f, 0f)),
            Triple("bone_1", "bone_0", Vec3(0f, 0.35f, 0f)),
            Triple("bone_2", "bone_1", Vec3(0f, 0.45f, 0f)),
            Triple("bone_3", "bone_1", Vec3(-0.3f, 0.2f, 0f)),
            Triple("bone_4", "bone_1", Vec3(0.3f, 0.2f, 0f)),
            Triple("bone_5", "bone_0", Vec3(-0.15f, -0.4f, 0f)),
            Triple("bone_6", "bone_0", Vec3(0.15f, -0.4f, 0f))
        )
        val unMap = UniversalBoneMapper.resolve(unnamed)
        assertNotNull("Generic hierarchy should resolve root/hips", unMap.resolveTarget("hips"))
        assertNotNull("Generic hierarchy should resolve highest bone as head", unMap.resolveTarget("head"))

        // 5. All built-in archetypes produce finite non-empty remapped bone rotations
        val canonicalSample = ModularActionEngine.evaluate(
            ModularControlSelection(
                expressionId = "expr_laugh_face",
                handPartId = "hand_namaskar",
                legPartId = "leg_walk"
            ),
            phase = 0.25f,
            timeSec = 1.0f
        ).boneRotations

        for (arch in CharacterArchetype.entries) {
            val node = CharacterMeshBuilder.buildRiggedCharacterNode(CharacterBuildSpec(name = arch.name, bodyType = arch))
            val sk = node.skeleton ?: continue
            val remapped = UniversalBoneMapper.remapBoneRotations(sk, canonicalSample)
            assertTrue("Expected non-empty remapped bones for $arch", remapped.isNotEmpty())
            assertTrue("All rotations for $arch must be finite", remapped.values.all { it.x.isFinite() && it.y.isFinite() && it.z.isFinite() })
        }

        // 6. Unrigged static mesh (OBJ/STL) fallback animates via root transform safely
        val staticCube = SceneNode(
            id = "static_obj",
            name = "Imported OBJ",
            nodeType = NodeType.MESH,
            mesh = PrimitiveMeshFactory.createCube(),
            skeleton = null
        )
        val clip = AnimationClipTrack(
            targetNodeId = staticCube.id,
            clipName = "Walk + Wave",
            presetId = ModularActionEngine.encodeSelection(
                ModularControlSelection(handPartId = "hand_bye_bye", legPartId = "leg_walk", expressionId = "expr_laugh_face")
            ),
            startFrame = 0,
            durationFrames = 60,
            loop = true
        )
        val doc = SceneDocument(nodes = listOf(staticCube), timeline = TimelineState(clips = listOf(clip)))
        val eval0 = AnimationEvaluator.evaluate(doc, 0f).nodeStates[staticCube.id]!!
        val eval15 = AnimationEvaluator.evaluate(doc, 15f).nodeStates[staticCube.id]!!
        val moved = abs(eval15.transform.position.y - eval0.transform.position.y) > 0.001f ||
            abs(eval15.transform.rotation.y - eval0.transform.rotation.y) > 0.1f ||
            abs(eval15.transform.rotation.z - eval0.transform.rotation.z) > 0.1f
        assertTrue("Unrigged static mesh must receive procedural fallback motion", moved)
    }

    @Test
    fun all159PresetsWrapSeamlesslyWithZeroLoopDiscontinuity() {
        for (preset in ModularPresetCatalog.allPresets) {
            val sel = when (preset.channel) {
                ModularChannel.EXPRESSION -> ModularControlSelection(expressionId = preset.id)
                ModularChannel.HAND_PART -> ModularControlSelection(handPartId = preset.id)
                ModularChannel.LEG_PART -> ModularControlSelection(legPartId = preset.id)
            }
            val atStart = ModularActionEngine.evaluate(sel, phase = 0.0f, timeSec = 0f)
            val atEnd = ModularActionEngine.evaluate(sel, phase = 1.0f, timeSec = 0f)

            assertEquals("Hip delta X loop snap in ${preset.id}", atStart.hipDelta.x, atEnd.hipDelta.x, 1e-3f)
            assertEquals("Hip delta Y loop snap in ${preset.id}", atStart.hipDelta.y, atEnd.hipDelta.y, 1e-3f)
            assertEquals("Hip delta Z loop snap in ${preset.id}", atStart.hipDelta.z, atEnd.hipDelta.z, 1e-3f)

            assertEquals("Bone set mismatch across loop boundary in ${preset.id}", atStart.boneRotations.keys, atEnd.boneRotations.keys)
            for ((boneId, r0) in atStart.boneRotations) {
                val r1 = requireNotNull(atEnd.boneRotations[boneId])
                assertEquals("${preset.id}:$boneId X loop snap", r0.x, r1.x, 1e-3f)
                assertEquals("${preset.id}:$boneId Y loop snap", r0.y, r1.y, 1e-3f)
                assertEquals("${preset.id}:$boneId Z loop snap", r0.z, r1.z, 1e-3f)
            }
        }

        // AUTO_LIP_SYNC phase wraparound must also be seamless
        val (o0, w0) = ModularActionEngine.evaluateSpeaking(SpeakingMode.AUTO_LIP_SYNC, 0f, 0.0f)
        val (o1, w1) = ModularActionEngine.evaluateSpeaking(SpeakingMode.AUTO_LIP_SYNC, 0f, 1.0f)
        assertEquals(o0, o1, 1e-3f)
        assertEquals(w0, w1, 1e-3f)
    }

    @Test
    fun continuousEyeblinkHasZeroJumpsOver60SecondsAndEyeWidePropagates() {
        var prev = ModularActionEngine.evaluateEyeblink(EyeblinkMode.ENABLE, 0f)
        var inBlink = prev > 0.7f
        var blinkCount = if (inBlink) 1 else 0
        var lastBlinkTime = if (inBlink) 0f else -10f

        val dt = 0.005f
        val steps = (60f / dt).toInt()
        for (i in 1..steps) {
            val t = i * dt
            val v = ModularActionEngine.evaluateEyeblink(EyeblinkMode.ENABLE, t)
            assertTrue("Blink value out of range at t=$t: $v", v.isFinite() && v in 0f..1f)
            val jump = abs(v - prev)
            assertTrue("Eyeblink discontinuity jump=$jump at t=$t", jump <= 0.16f)

            if (!inBlink && v > 0.7f) {
                val gap = t - lastBlinkTime
                assertTrue("Double-blink detected at t=$t (gap=$gap)", gap >= 2.0f)
                blinkCount++
                lastBlinkTime = t
                inBlink = true
            } else if (inBlink && v < 0.2f) {
                inBlink = false
            }
            prev = v
        }
        assertTrue("Expected 14..24 natural blinks in 60s, got $blinkCount", blinkCount in 14..24)

        // Verify eyeWide propagates for Fear and Idea expressions
        val fear = ModularActionEngine.evaluate(
            ModularControlSelection(expressionId = "expr_fear"),
            phase = 0.25f,
            timeSec = 1.0f
        )
        assertTrue("Fear expression must drive eyeWide > 0.8", fear.facialState.eyeWide > 0.8f)

        val idea = ModularActionEngine.evaluate(
            ModularControlSelection(expressionId = "expr_idea_face"),
            phase = 0.25f,
            timeSec = 1.0f
        )
        assertTrue("Idea expression must drive eyeWide > 0.5", idea.facialState.eyeWide > 0.5f)
    }

    @Test
    fun anatomicalJointClampingFineTunePersistenceAndCategoryFilteringWork() {
        val extremeMix = ModularControlSelection(
            speakingMode = SpeakingMode.AUTO_LIP_SYNC,
            eyeblinkMode = EyeblinkMode.ENABLE,
            expressionId = "expr_angry_face",
            handPartId = "hand_angry_fight",
            legPartId = "leg_kick",
            durationFrames = 75,
            speed = 1.75f,
            intensity = 1.5f,
            crossFadeSec = 0.42f
        )

        // Encode/decode round-trip with Fine-Tune settings
        val encoded = ModularActionEngine.encodeSelection(extremeMix)
        val decoded = requireNotNull(ModularActionEngine.decodeSelection(encoded, 75))
        assertEquals(extremeMix.speakingMode, decoded.speakingMode)
        assertEquals(extremeMix.eyeblinkMode, decoded.eyeblinkMode)
        assertEquals(extremeMix.expressionId, decoded.expressionId)
        assertEquals(extremeMix.handPartId, decoded.handPartId)
        assertEquals(extremeMix.legPartId, decoded.legPartId)
        assertEquals(1.75f, decoded.speed, 0.01f)
        assertEquals(1.5f, decoded.intensity, 0.01f)
        assertEquals(0.42f, decoded.crossFadeSec, 0.01f)

        // Legacy encoded string (without spd/int/xfd) decodes cleanly with defaults
        val legacyDecoded = requireNotNull(
            ModularActionEngine.decodeSelection(
                ModularActionEngine.MODULAR_CLIP_PREFIX + "spk=YES|blk=ENABLE|exp=expr_laugh_face|hand=hand_namaskar|leg=leg_walk",
                90
            )
        )
        assertEquals(1.0f, legacyDecoded.speed, 0.001f)
        assertEquals(1.0f, legacyDecoded.intensity, 0.001f)
        assertEquals(0.2f, legacyDecoded.crossFadeSec, 0.001f)

        // Anatomical joint-angle clamping at 150% intensity across full cycle
        for (i in 0 until 16) {
            val phase = i / 16f
            val res = ModularActionEngine.evaluate(extremeMix, phase = phase, timeSec = i * 0.1f)
            for (elbowId in listOf("l_forearm", "r_forearm")) {
                val rot = res.boneRotations[elbowId] ?: continue
                assertTrue("$elbowId X=${rot.x} inverted at 150% intensity", rot.x in -145f..8f)
            }
            for (kneeId in listOf("l_shin", "r_shin")) {
                val rot = res.boneRotations[kneeId] ?: continue
                assertTrue("$kneeId X=${rot.x} inverted at 150% intensity", rot.x in 0f..145f)
            }
            val head = res.boneRotations["head"]
            if (head != null) {
                assertTrue("Head X=${head.x} out of range", head.x in -42f..42f)
                assertTrue("Head Y=${head.y} out of range", head.y in -65f..65f)
            }
        }

        // Category filtering covers all 5 non-ALL categories with non-empty results
        for (cat in ModularPresetCategory.entries) {
            val hits = ModularPresetCatalog.search("", null, cat)
            assertTrue("Category $cat should have at least 1 preset", hits.isNotEmpty())
        }
        assertEquals(
            ModularPresetCatalog.allPresets.size,
            ModularPresetCategory.entries.filter { it != ModularPresetCategory.ALL }
                .sumOf { ModularPresetCatalog.search("", null, it).size }
        )
    }

    @Test
    fun glbExporterTransformsRotatedNormalsAndImporterSerializerSurviveCorruptData() {
        // 1. Rotate cube 90 deg around Y -> face normals originally along +X must rotate to -Z (or +/-Z) and stay unit length
        val rotatedCube = SceneNode(
            id = "rot_cube",
            name = "RotatedCube",
            nodeType = NodeType.MESH,
            mesh = PrimitiveMeshFactory.createCube(),
            transform = Transform3D(rotation = Vec3(0f, 90f, 0f))
        )
        val unrotatedCube = rotatedCube.copy(id = "flat_cube", transform = Transform3D())
        val flatObj = GlbExporter.serializeSceneToObjString(SceneDocument(nodes = listOf(unrotatedCube)))
        val rotObj = GlbExporter.serializeSceneToObjString(SceneDocument(nodes = listOf(rotatedCube)))

        val flatNormals = flatObj.lines().filter { it.startsWith("vn ") }
        val rotNormals = rotObj.lines().filter { it.startsWith("vn ") }
        assertTrue(rotNormals.isNotEmpty())
        assertFalse("Exported normals must transform with node world rotation", flatNormals == rotNormals)
        for (line in rotNormals) {
            val p = line.split(" ")
            val nx = p[1].toFloat(); val ny = p[2].toFloat(); val nz = p[3].toFloat()
            val len = sqrt(nx * nx + ny * ny + nz * nz)
            assertEquals("Exported normal must remain unit length", 1.0f, len, 0.02f)
        }

        // 2. ModelImporter resilience on garbage/empty/NaN OBJ inputs
        val emptyReport = ModelImporter.importFromBytes(null, "broken.glb", ByteArray(0))
        assertFalse(emptyReport.supported)

        val garbageReport = ModelImporter.importFromBytes(null, "corrupt.obj", "not a valid obj @@@###".toByteArray())
        assertFalse(garbageReport.supported)

        val nanObj = "v NaN 0 0\nv 1 0 0\nv 0 1 0\nf 1 2 3\n"
        val nanReport = ModelImporter.importFromBytes(null, "nan_mesh.obj", nanObj.toByteArray())
        assertTrue(nanReport.supported)
        assertTrue("Imported NaN mesh vertices must be sanitized to finite values", nanReport.importedNode!!.mesh!!.vertices.all { it.isFinite() })
    }

    @Test
    fun fullBodyCatalogHas166UniqueFloorSafeAnimationsWithSeamlessLoopsAndOneShotHold() {
        val all = FullBodyAnimationCatalog.allAnimations
        assertEquals("Expected 166 Full-Body animations (70 core + 47 desi + 49 expansion)", 166, all.size)
        assertEquals("All Full-Body animation IDs must be unique", all.size, all.map { it.id }.toSet().size)

        // Verify every category filter has items and sums to full catalog
        val nonAllCategories = FullBodyCategory.entries.filter { it != FullBodyCategory.ALL }
        assertEquals(6, nonAllCategories.size)
        var categorySum = 0
        for (cat in nonAllCategories) {
            val matches = FullBodyAnimationCatalog.search("", cat)
            assertTrue("Category ${cat.label} should have animations", matches.isNotEmpty())
            categorySum += matches.size
        }
        assertEquals(all.size, categorySum)

        // Verify live search finds core Desi + new Stage 2 storytelling & action animations
        assertTrue(FullBodyAnimationCatalog.search("Namaskar").any { it.id == "fb_namaskar" })
        assertTrue(FullBodyAnimationCatalog.search("Sleeping").any { it.id == "fb_sleeping_on_back" })
        assertTrue(FullBodyAnimationCatalog.search("Matka").size >= 2)
        assertTrue(FullBodyAnimationCatalog.search("Bail Gadi").any { it.id == "fb_bail_gadi" })
        assertTrue(FullBodyAnimationCatalog.search("Sprinting").any { it.id == "fb_sprinting" })
        assertTrue(FullBodyAnimationCatalog.search("Sword Slash").any { it.id == "fb_sword_slash" })
        assertTrue(FullBodyAnimationCatalog.search("Bow").any { it.id == "fb_bow_arrow_shoot" })
        assertTrue(FullBodyAnimationCatalog.search("Pranam").any { it.id == "fb_touching_elders_feet" })
        assertTrue(FullBodyAnimationCatalog.search("Jhadu").any { it.id == "fb_sweeping_jhadu" })
        assertTrue(FullBodyAnimationCatalog.search("Bicycle").any { it.id == "fb_riding_bicycle" })
        assertTrue(FullBodyAnimationCatalog.search("Fainting").any { it.id == "fb_fainting_collapse" })
        assertTrue(FullBodyAnimationCatalog.search("Umbrella").any { it.id == "fb_opening_umbrella" })
        assertTrue(FullBodyAnimationCatalog.search("Shrugging").any { it.id == "fb_shrug_confused" })

        val samplePhases = floatArrayOf(0f, 0.25f, 0.5f, 0.75f, 0.9999f)
        val motionSignatures = LinkedHashMap<String, String>()
        var loopingCount = 0
        var oneShotCount = 0

        for (spec in all) {
            // Every linked modular preset ID must exist in ModularPresetCatalog
            spec.expressionId?.let { assertNotNull("Invalid expressionId $it on ${spec.id}", ModularPresetCatalog.byId(it)) }
            spec.handPartId?.let { assertNotNull("Invalid handPartId $it on ${spec.id}", ModularPresetCatalog.byId(it)) }
            spec.legPartId?.let { assertNotNull("Invalid legPartId $it on ${spec.id}", ModularPresetCatalog.byId(it)) }

            val sigBuilder = StringBuilder()

            // Finite transforms, anatomical joint clamping, and floor-plane safety across all phases
            for (phase in samplePhases) {
                val res = FullBodyAnimationCatalog.evaluate(spec.id, phase, timeSec = 1.25f)
                assertTrue("${spec.id} rootPos finite", res.rootPositionDelta.x.isFinite() && res.rootPositionDelta.y.isFinite() && res.rootPositionDelta.z.isFinite())
                assertTrue("${spec.id} rootRot finite", res.rootRotationDelta.x.isFinite() && res.rootRotationDelta.y.isFinite() && res.rootRotationDelta.z.isFinite())

                if (spec.enforceFloorContact) {
                    val lowestY = FullBodyAnimationCatalog.computeLowestBodyPointY(
                        res.rootPositionDelta,
                        res.rootRotationDelta,
                        res.boneRotations
                    )
                    assertTrue(
                        "${spec.id} sunk below floor at phase=$phase (lowestY=$lowestY)",
                        lowestY >= -0.015f
                    )
                }

                for ((bId, rot) in res.boneRotations) {
                    assertTrue("${spec.id} bone $bId finite", rot.x.isFinite() && rot.y.isFinite() && rot.z.isFinite())
                    if (bId == "l_shin" || bId == "r_shin") {
                        assertTrue("${spec.id} knee $bId must not hyper-extend: ${rot.x}", rot.x in 0f..145f)
                    }
                    if (bId == "l_forearm" || bId == "r_forearm") {
                        assertTrue("${spec.id} elbow $bId clamped: ${rot.x}", rot.x in -145f..8f)
                    }
                }

                // Accumulate rounded motion + facial signature to catch any accidental duplicate animation curves
                if (phase < 0.9f) {
                    sigBuilder.append(
                        "p=%.2f|r=%.2f,%.2f,%.2f|rr=%.1f,%.1f,%.1f|f=%.2f,%.2f,%.2f|".format(
                            phase,
                            res.rootPositionDelta.x, res.rootPositionDelta.y, res.rootPositionDelta.z,
                            res.rootRotationDelta.x, res.rootRotationDelta.y, res.rootRotationDelta.z,
                            res.facialState.browTilt, res.facialState.mouthSmile, res.facialState.blinkAmount
                        )
                    )
                    res.boneRotations.entries.sortedBy { it.key }.forEach { (k, v) ->
                        sigBuilder.append("$k:${(v.x * 10f).toInt()},${(v.y * 10f).toInt()},${(v.z * 10f).toInt()};")
                    }
                }
            }

            val signature = sigBuilder.toString()
            val collidedWith = motionSignatures.putIfAbsent(signature, spec.id)
            assertTrue(
                "Duplicate/identical motion curve detected between ${spec.id} and $collidedWith",
                collidedWith == null
            )

            // Seamless loop continuity for looping clips; distinct start->end transition for one-shot hold clips
            val startRes = FullBodyAnimationCatalog.evaluate(spec.id, 0.0f, timeSec = 1.0f)
            val endRes = FullBodyAnimationCatalog.evaluate(spec.id, 1.0f, timeSec = 1.0f)
            if (spec.isLooping) {
                loopingCount++
                assertEquals("${spec.id} seamless rootPos.x", startRes.rootPositionDelta.x, endRes.rootPositionDelta.x, 1e-3f)
                assertEquals("${spec.id} seamless rootPos.y", startRes.rootPositionDelta.y, endRes.rootPositionDelta.y, 1e-3f)
                assertEquals("${spec.id} seamless rootRot.x", startRes.rootRotationDelta.x, endRes.rootRotationDelta.x, 1e-3f)
                assertEquals("${spec.id} seamless rootRot.y", startRes.rootRotationDelta.y, endRes.rootRotationDelta.y, 1e-3f)
                for ((bId, sRot) in startRes.boneRotations) {
                    val eRot = endRes.boneRotations[bId] ?: Vec3.ZERO
                    assertEquals("${spec.id} $bId.x loop", sRot.x, eRot.x, 1e-3f)
                    assertEquals("${spec.id} $bId.y loop", sRot.y, eRot.y, 1e-3f)
                    assertEquals("${spec.id} $bId.z loop", sRot.z, eRot.z, 1e-3f)
                }
            } else {
                oneShotCount++
                val rootDiff = abs(startRes.rootPositionDelta.y - endRes.rootPositionDelta.y) +
                    abs(startRes.rootRotationDelta.x - endRes.rootRotationDelta.x) +
                    abs(startRes.rootRotationDelta.y - endRes.rootRotationDelta.y)
                val boneDiff = (startRes.boneRotations.keys + endRes.boneRotations.keys).sumOf { bId ->
                    val a = startRes.boneRotations[bId] ?: Vec3.ZERO
                    val b = endRes.boneRotations[bId] ?: Vec3.ZERO
                    (abs(a.x - b.x) + abs(a.y - b.y) + abs(a.z - b.z)).toDouble()
                }
                assertTrue(
                    "One-shot ${spec.id} should transition to a distinct held end pose (rootDiff=$rootDiff, boneDiff=$boneDiff)",
                    rootDiff > 0.5f || boneDiff > 8.0
                )
            }
        }
        assertTrue("Expected looping animations >= 140, got $loopingCount", loopingCount >= 140)
        assertTrue("Expected one-shot hold animations >= 8, got $oneShotCount", oneShotCount >= 8)
    }

    @Test
    fun fullBodyRealismCounterRotationBreathingOneShotHoldLayeringAndRiggedExport() {
        // 1. Torso counter-rotation on Sprinting / Walk (spine Y twists opposite to hips Y)
        val sprintMid = FullBodyAnimationCatalog.evaluate("fb_sprinting", phase = 0.25f, timeSec = 0.5f)
        val hipsY = sprintMid.boneRotations["hips"]?.y ?: 0f
        val spineY = sprintMid.boneRotations["spine"]?.y ?: 0f
        assertTrue(
            "Expected counter-rotation in sprinting (hipsY=$hipsY, spineY=$spineY)",
            abs(hipsY) > 1.5f && abs(spineY) > 1.5f && (hipsY * spineY) < 0f
        )

        // 2. Living breathing micro-motion on Idle Breathing vs strictly frozen Idle No Movement
        val breath0 = FullBodyAnimationCatalog.evaluate("fb_idle_breathing", phase = 0.0f, timeSec = 0.0f)
        val breathMid = FullBodyAnimationCatalog.evaluate("fb_idle_breathing", phase = 0.25f, timeSec = 0.7f)
        val breathSpineDelta = abs((breathMid.boneRotations["spine"]?.x ?: 0f) - (breath0.boneRotations["spine"]?.x ?: 0f))
        assertTrue("Idle Breathing must have subtle living chest motion, got $breathSpineDelta", breathSpineDelta > 0.4f)

        val frozen0 = FullBodyAnimationCatalog.evaluate("fb_idle_no_movement", phase = 0.0f, timeSec = 0.0f)
        val frozenMid = FullBodyAnimationCatalog.evaluate("fb_idle_no_movement", phase = 0.5f, timeSec = 1.8f)
        assertEquals(frozen0.boneRotations["spine"]?.x ?: 0f, frozenMid.boneRotations["spine"]?.x ?: 0f, 1e-4f)

        // 3. One-shot hold in AnimationEvaluator (fb_fainting_collapse stays collapsed after clip duration)
        val hero = CharacterMeshBuilder.buildRiggedCharacterNode(CharacterBuildSpec(name = "Raju", styleId = "char_desi_hero"))
        val faintClip = AnimationClipTrack(
            targetNodeId = hero.id,
            clipName = "Fainting / Collapse",
            presetId = FullBodyAnimationCatalog.encodeClipId("fb_fainting_collapse"),
            startFrame = 0,
            durationFrames = 48,
            loop = false
        )
        val faintDoc = SceneDocument(nodes = listOf(hero), timeline = TimelineState(clips = listOf(faintClip)))
        val faintAtEnd = AnimationEvaluator.evaluate(faintDoc, 48f).nodeStates[hero.id]!!
        val faintHeldLater = AnimationEvaluator.evaluate(faintDoc, 96f).nodeStates[hero.id]!!
        assertTrue("Fainting must pitch character onto floor (< -65 deg, was ${faintAtEnd.transform.rotation.x})", faintAtEnd.transform.rotation.x < -65f)
        assertEquals("One-shot fainting must hold collapsed pose past clip end", faintAtEnd.transform.rotation.x, faintHeldLater.transform.rotation.x, 2.0f)

        // 4. Non-destructive ActionControlSheet layering on top of Full-Body clip (preserves lower body)
        val sitClip = AnimationClipTrack(
            targetNodeId = hero.id,
            clipName = "Sitting",
            presetId = FullBodyAnimationCatalog.encodeClipId("fb_sitting"),
            startFrame = 0,
            durationFrames = 120,
            loop = true
        )
        val waveOverrideClip = AnimationClipTrack(
            targetNodeId = hero.id,
            clipName = "Wave Override",
            presetId = ModularActionEngine.encodeSelection(
                ModularControlSelection(
                    speakingMode = SpeakingMode.YES,
                    eyeblinkMode = EyeblinkMode.ENABLE,
                    expressionId = "expr_happy",
                    handPartId = "hand_bye_bye",
                    legPartId = "leg_sitting" // Same leg part as fb_sitting -> must preserve full-body lower body!
                )
            ),
            startFrame = 10,
            durationFrames = 90,
            loop = true
        )
        val baseSitDoc = SceneDocument(nodes = listOf(hero), timeline = TimelineState(clips = listOf(sitClip)))
        val layeredDoc = SceneDocument(nodes = listOf(hero), timeline = TimelineState(clips = listOf(sitClip, waveOverrideClip)))

        val baseSitEval = AnimationEvaluator.evaluate(baseSitDoc, 40f).nodeStates[hero.id]!!
        val layeredEval = AnimationEvaluator.evaluate(layeredDoc, 40f).nodeStates[hero.id]!!
        assertEquals(
            "Non-destructive hand/speech override must preserve Full-Body seated thigh pose",
            baseSitEval.boneRotations["l_thigh"]!!.x,
            layeredEval.boneRotations["l_thigh"]!!.x,
            0.05f
        )
        assertTrue(
            "Layered hand_bye_bye override must raise right arm above base sitting pose",
            abs((layeredEval.boneRotations["r_upper_arm"]?.x ?: 0f) - (baseSitEval.boneRotations["r_upper_arm"]?.x ?: 0f)) > 20f
        )
        assertTrue("Layered Speaking YES must open mouth", layeredEval.facialState.mouthOpen > 0.05f)

        // 5. UniversalBoneMapper clamping at 150% intensity across all built-in archetypes
        val highIntensityPose = ModularActionEngine.evaluate(
            ModularControlSelection(
                expressionId = "expr_angry_face",
                handPartId = "hand_angry_fight",
                legPartId = "leg_kick",
                intensity = 1.5f
            ),
            phase = 0.35f,
            timeSec = 0.8f
        ).boneRotations
        for (arch in CharacterArchetype.entries) {
            val node = CharacterMeshBuilder.buildRiggedCharacterNode(CharacterBuildSpec(name = arch.name, bodyType = arch))
            val sk = node.skeleton ?: continue
            val remapped = UniversalBoneMapper.remapBoneRotations(sk, highIntensityPose)
            assertTrue("$arch remapped rotations must all be finite at 150%", remapped.values.all { it.x.isFinite() && it.y.isFinite() && it.z.isFinite() })
            if (arch == CharacterArchetype.HUMANOID) {
                remapped["l_shin"]?.let { assertTrue("Clamped HUMANOID l_shin.x in 0..145 (was ${it.x})", it.x in 0f..145f) }
                remapped["r_shin"]?.let { assertTrue("Clamped HUMANOID r_shin.x in 0..145 (was ${it.x})", it.x in 0f..145f) }
            } else if (arch == CharacterArchetype.QUADRUPED) {
                remapped["l_shin"]?.let { assertTrue("Clamped QUADRUPED back-leg swing in -68..68 (was ${it.x})", it.x in -68f..68f) }
            }
        }

        // 6. GlbExporter skinned world normals on a posed rigged character remain finite and unit length
        val heroSkel = requireNotNull(hero.skeleton)
        val posedHero = hero.copy(
            skeleton = heroSkel.copy(
                bones = heroSkel.bones.map { b ->
                    when (b.id) {
                        "r_upper_arm" -> b.copy(poseRotation = Vec3(-85f, 15f, 30f))
                        "l_thigh" -> b.copy(poseRotation = Vec3(-55f, 0f, 0f))
                        "l_shin" -> b.copy(poseRotation = Vec3(65f, 0f, 0f))
                        else -> b
                    }
                }
            )
        )
        val skinnedObj = GlbExporter.serializeSceneToObjString(SceneDocument(nodes = listOf(posedHero)))
        val skinnedNormals = skinnedObj.lines().filter { it.startsWith("vn ") }
        assertTrue("Expected skinned normals in exported posed character", skinnedNormals.size > 100)
        for (line in skinnedNormals) {
            val p = line.split(" ")
            val nx = p[1].toFloat(); val ny = p[2].toFloat(); val nz = p[3].toFloat()
            val len = sqrt(nx * nx + ny * ny + nz * nz)
            assertTrue("Skinned normal must be finite unit-length (was $len)", len.isFinite() && len in 0.96f..1.04f)
        }
    }

    @Test
    fun fullBodySilhouetteProjectorProducesFinite5AngleProjectionsAndUniversalRigCompatibility() {
        val bufFront = FullBodySilhouetteProjector.SilhouetteBuffer()
        val bufSide = FullBodySilhouetteProjector.SilhouetteBuffer()
        val bufBack = FullBodySilhouetteProjector.SilhouetteBuffer()

        // Test every animation across all 5 PreviewAngleTabs
        val scratch = FullBodySilhouetteProjector.SilhouetteBuffer()
        for (spec in FullBodyAnimationCatalog.allAnimations) {
            for (tab in PreviewAngleTab.entries) {
                FullBodySilhouetteProjector.project(spec.id, phase = 0.3f, timeSec = 1.1f, viewYawDeg = tab.yawDeg, out = scratch)
                for (j in 0 until FullBodySilhouetteProjector.JOINT_COUNT) {
                    assertTrue("${spec.id} ${tab.name} sx[$j] finite", scratch.sx[j].isFinite())
                    assertTrue("${spec.id} ${tab.name} sy[$j] finite", scratch.sy[j].isFinite())
                    assertTrue("${spec.id} ${tab.name} sz[$j] finite", scratch.sz[j].isFinite())
                }
            }
        }

        // Verify 3D perspective angle separation on Walk: FRONT faces camera (+Z), BACK faces away (-Z), SIDE rotates shoulder width
        FullBodySilhouetteProjector.project("fb_walk", phase = 0.25f, timeSec = 0.5f, viewYawDeg = PreviewAngleTab.FRONT.yawDeg, out = bufFront)
        FullBodySilhouetteProjector.project("fb_walk", phase = 0.25f, timeSec = 0.5f, viewYawDeg = PreviewAngleTab.SIDE.yawDeg, out = bufSide)
        FullBodySilhouetteProjector.project("fb_walk", phase = 0.25f, timeSec = 0.5f, viewYawDeg = PreviewAngleTab.BACK.yawDeg, out = bufBack)

        assertTrue("FRONT headFacingZ should face camera (> 0.5)", bufFront.headFacingZ > 0.5f)
        assertTrue("BACK headFacingZ should face away (< -0.5)", bufBack.headFacingZ < -0.5f)
        val frontShoulderSpan = abs(bufFront.sx[FullBodySilhouetteProjector.J_R_SHOULDER] - bufFront.sx[FullBodySilhouetteProjector.J_L_SHOULDER])
        val sideShoulderSpan = abs(bufSide.sx[FullBodySilhouetteProjector.J_R_SHOULDER] - bufSide.sx[FullBodySilhouetteProjector.J_L_SHOULDER])
        assertTrue("SIDE view should foreshorten shoulder X span vs FRONT ($sideShoulderSpan < $frontShoulderSpan)", sideShoulderSpan < frontShoulderSpan * 0.5f)

        // Verify AnimationEvaluator applies Full-Body clips via UniversalBoneMapper across built-in rigged AND unrigged static nodes
        val hero = CharacterMeshBuilder.buildRiggedCharacterNode(CharacterBuildSpec(name = "Raju", styleId = "char_desi_hero"))
        val staticProp = SceneNode(id = "static_prop", name = "Imported Static", nodeType = NodeType.MESH, mesh = PrimitiveMeshFactory.createCube(), skeleton = null)

        val sleepClip = AnimationClipTrack(
            targetNodeId = hero.id,
            clipName = "Sleeping On Back",
            presetId = FullBodyAnimationCatalog.encodeClipId("fb_sleeping_on_back"),
            startFrame = 0,
            durationFrames = 90,
            loop = true
        )
        val walkClipStatic = AnimationClipTrack(
            targetNodeId = staticProp.id,
            clipName = "Walk",
            presetId = FullBodyAnimationCatalog.encodeClipId("fb_walk"),
            startFrame = 0,
            durationFrames = 44,
            loop = true
        )
        val doc = SceneDocument(
            nodes = listOf(hero, staticProp),
            timeline = TimelineState(clips = listOf(sleepClip, walkClipStatic))
        )
        val eval = AnimationEvaluator.evaluate(doc, frame = 15f)
        val heroState = eval.nodeStates[hero.id]!!
        assertTrue("Sleeping On Back must pitch character root onto back (~-88 deg)", heroState.transform.rotation.x < -70f)
        assertEquals("Sleeping On Back must close eyes", 1f, heroState.facialState.blinkAmount, 0.01f)
        assertTrue("Rigged character must receive mapped bone rotations", heroState.boneRotations.isNotEmpty())

        val propState = eval.nodeStates[staticProp.id]!!
        assertTrue("Unrigged static mesh must receive finite root-transform fallback", propState.transform.position.y.isFinite())
    }

    @Test
    fun openGlPbrMaterialProfilesShadersAndKurtaDrapeWeightsPreventClipping() {
        // 1. OpenGL ES 3.0 PBR material profile mapping (transparency, cull mode, unlit, pixelBlend, reflection map)
        val glassMat = MaterialData(
            name = "Clear Glass",
            baseColor = 0xFF67E8F9,
            metallic = 0.05f,
            roughness = 0.02f, // Should clamp safely to >= 0.04 for GGX stability
            opacity = 0.42f,
            cullMode = CullMode.NONE,
            pixelBlend = false,
            reflectionMapPath = "/tmp/refl.png"
        )
        val glassProfile = PbrMaterialProfile.fromMaterialData(glassMat)
        assertTrue("Glass opacity < 0.99 must flag transparent", glassProfile.isTransparent)
        assertTrue("CullMode.NONE must set doubleSided", glassProfile.doubleSided)
        assertFalse("pixelBlend = false must map to nearest filtering", glassProfile.pixelBlendLinear)
        assertTrue("Roughness must clamp to GGX safe minimum 0.04", glassProfile.roughness >= 0.04f)
        assertTrue("Reflection map path must be detected", glassProfile.hasReflectionTexture)

        val unlitChroma = PbrMaterialProfile.fromMaterialData(
            MaterialData(unlit = true, cullMode = CullMode.BACK),
            hasChromaKey = true
        )
        assertTrue(unlitChroma.isUnlit)
        assertTrue(unlitChroma.isTransparent)
        assertTrue(unlitChroma.doubleSided)

        // Verify OpenGL ES 3.0 fragment shader includes all Pro Studio rendering capabilities
        val frag = ShaderLibrary.MESH_FRAGMENT_SHADER
        assertTrue("Shader must include sRGB->linear decoding", frag.contains("srgbToLinear"))
        assertTrue("Shader must include ACES tone mapping", frag.contains("acesToneMap"))
        assertTrue("Shader must include linear->sRGB gamma encoding", frag.contains("linearToSrgb"))
        assertTrue("Shader must include reflection map sampling", frag.contains("uReflectionMap"))
        assertTrue("Shader must include unlit mode", frag.contains("uUnlit"))
        assertTrue("Shader must include BLACK/GREEN chroma key", frag.contains("uChromaKeyMode"))
        assertTrue("Shader must include atmospheric horizon fog", frag.contains("applyAtmosphericFog"))
        assertTrue("Shader must include crisp orange selection highlight", frag.contains("SELECTION_ORANGE_SRGB"))

        // 2. Desi Hero Kurta/Tunic thigh-drape weighting prevents thighs clipping through lower kurta hem
        val aarav = CharacterMeshBuilder.buildRiggedCharacterNode(
            CharacterBuildSpec(name = "Aarav Kurta", styleId = "char_desi_hero")
        )
        val mesh = requireNotNull(aarav.mesh)
        val skel = requireNotNull(aarav.skeleton)
        val lThighIdx = skel.bones.indexOfFirst { it.id == "l_thigh" }
        val rThighIdx = skel.bones.indexOfFirst { it.id == "r_thigh" }
        val hipsIdx = skel.bones.indexOfFirst { it.id == "hips" }
        assertTrue(lThighIdx >= 0 && rThighIdx >= 0 && hipsIdx >= 0)

        var hipThighBlendedVerts = 0
        for (v in 0 until mesh.vertexCount) {
            val base = v * 4
            var wSum = 0f
            var hasHips = false
            var hasThigh = false
            for (k in 0..3) {
                val b = mesh.jointIndices[base + k]
                val w = mesh.jointWeights[base + k]
                assertTrue("All joint weights must be finite & >= 0", w.isFinite() && w >= 0f)
                wSum += w
                if (b == hipsIdx && w > 0.05f) hasHips = true
                if ((b == lThighIdx || b == rThighIdx) && w > 0.05f) hasThigh = true
            }
            assertEquals("Normalized joint weight sum on kurta character vertex $v", 1.0f, wSum, 0.01f)
            if (hasHips && hasThigh) hipThighBlendedVerts++
        }
        assertTrue(
            "Expected >= 20 hip-to-thigh drape-weighted kurta vertices, got $hipThighBlendedVerts",
            hipThighBlendedVerts >= 20
        )
    }

    @Test
    fun phaseCSkyPresetsText3DMediaVfxChromaKeyAndAudioLipSyncWorkOffline() {
        // 1. All 5 offline Sky / Sun / IBL presets produce valid 27-float SH irradiance & horizon hills mesh
        assertEquals(5, SkyEnvironmentPreset.entries.size)
        for (preset in SkyEnvironmentPreset.entries) {
            val cfg = SkyEnvironmentManager.presetConfig(preset)
            val eval = SkyEnvironmentManager.evaluateLighting(cfg)
            assertEquals("SH irradiance must have 27 floats (3 bands)", 27, eval.shIrradianceBands3.size)
            assertTrue("All SH values finite for $preset", eval.shIrradianceBands3.all { it.isFinite() })
            val sunLen = sqrt(
                eval.sunDirection.x * eval.sunDirection.x +
                    eval.sunDirection.y * eval.sunDirection.y +
                    eval.sunDirection.z * eval.sunDirection.z
            )
            assertEquals("Sun ray direction must be unit-length for $preset", 1.0f, sunLen, 0.01f)
        }
        val hills = SkyEnvironmentManager.buildHorizonHillsMesh()
        assertTrue("Horizon hills must have valid triangles", hills.triangleCount >= 64)
        assertTrue("Horizon hills vertices finite", hills.vertices.all { it.isFinite() })

        // 2. Extruded 3D Text generator builds clean solid meshes with unit normals
        val textMesh = Text3DMeshFactory.buildTextMesh(Text3DData(text = "DRAFTRIG 3D!", depth = 0.28f, fontSize = 0.7f, bold = true))
        assertTrue("3D Text should generate substantial extruded geometry", textMesh.triangleCount >= 120)
        assertEquals(textMesh.vertexCount * 3, textMesh.normals.size)
        assertEquals(textMesh.vertexCount * 2, textMesh.uvs.size)
        for (v in 0 until textMesh.vertexCount) {
            val nx = textMesh.normals[v * 3]
            val ny = textMesh.normals[v * 3 + 1]
            val nz = textMesh.normals[v * 3 + 2]
            val nLen = sqrt(nx * nx + ny * ny + nz * nz)
            assertTrue("3D text normal finite & unit-length", nLen.isFinite() && nLen in 0.95f..1.05f)
        }

        // 3. Media / 3D VFX Plane mesh & Black-Key / Green-Screen Chroma Key alpha
        val plane = MediaPlaneManager.createMediaPlaneMesh(aspectRatio = 16f / 9f)
        assertEquals(4, plane.vertexCount)
        assertEquals(2, plane.triangleCount)
        assertTrue("Pure black pixel must key out under BLACK mode", MediaPlaneManager.computeChromaKeyAlpha(0.01f, 0.01f, 0.01f, ChromaKeyMode.BLACK, 0.25f) < 0.05f)
        assertTrue("Bright fire pixel must stay opaque under BLACK mode", MediaPlaneManager.computeChromaKeyAlpha(1.0f, 0.55f, 0.1f, ChromaKeyMode.BLACK, 0.25f) > 0.95f)
        assertTrue("Pure green pixel must key out under GREEN mode", MediaPlaneManager.computeChromaKeyAlpha(0.05f, 0.95f, 0.08f, ChromaKeyMode.GREEN, 0.25f) < 0.05f)
        assertTrue("Skin tone must stay opaque under GREEN mode", MediaPlaneManager.computeChromaKeyAlpha(0.85f, 0.62f, 0.48f, ChromaKeyMode.GREEN, 0.25f) > 0.95f)

        // 4. Audio PCM16 waveform peak extraction & real audio-amplitude AUTO_LIP_SYNC driving
        val pcm = ShortArray(2000) { i ->
            if (i < 1000) 0 else (24000 * kotlin.math.sin(i * 0.15)).toInt().toShort()
        }
        val peaks = TimelineAudioManager.computePcm16WaveformPeaks(pcm, bucketCount = 16)
        assertEquals(16, peaks.size)
        assertTrue("Silent half should have low peak", peaks[2] < 0.05f)
        assertTrue("Loud half should have strong peak", peaks[12] > 0.7f)

        val hero = CharacterMeshBuilder.buildRiggedCharacterNode(CharacterBuildSpec(name = "Speaker", styleId = "char_desi_hero"))
        val lipSyncClip = AnimationClipTrack(
            targetNodeId = hero.id,
            clipName = "Auto Lip Sync",
            presetId = ModularActionEngine.encodeSelection(ModularControlSelection(speakingMode = SpeakingMode.AUTO_LIP_SYNC)),
            startFrame = 0,
            durationFrames = 60,
            loop = true
        )
        val audio = AudioTrackData(
            uri = "content://test/voice.wav",
            displayName = "voice.wav",
            durationMs = 2000L,
            volume = 1.0f,
            muted = false,
            driveAutoLipSync = true,
            waveformPeaks = peaks
        )
        val sceneWithAudio = SceneDocument(
            nodes = listOf(hero),
            timeline = TimelineState(fps = 30, totalFrames = 60, clips = listOf(lipSyncClip)),
            audioTrack = audio
        )
        val silentEval = AnimationEvaluator.evaluate(sceneWithAudio, frame = 6f).nodeStates[hero.id]!!
        val loudEval = AnimationEvaluator.evaluate(sceneWithAudio, frame = 45f).nodeStates[hero.id]!!
        assertTrue(
            "Audio-driven AUTO_LIP_SYNC should open mouth wider during loud speech (${loudEval.facialState.mouthOpen} > ${silentEval.facialState.mouthOpen})",
            loudEval.facialState.mouthOpen > silentEval.facialState.mouthOpen + 0.25f
        )
    }

    @Test
    fun phaseCRigidBodyPhysicsBoneAttachmentPivotAndSerializerRoundTripWork() {
        // 1. Rigid-Body Physics simulation drops dynamic cube under gravity and bounces off Y=0 floor
        val fallingCube = SceneNode(
            id = "dyn_cube",
            name = "Falling Cube",
            nodeType = NodeType.MESH,
            mesh = PrimitiveMeshFactory.createCube(),
            transform = Transform3D(position = Vec3(0f, 4.0f, 0f)),
            physics = PhysicsBodyData(enabled = true, bodyType = PhysicsBodyType.DYNAMIC, mass = 1.5f, bounciness = 0.6f)
        )
        val staticFloor = SceneNode(
            id = "static_obs",
            name = "Static Crate",
            nodeType = NodeType.MESH,
            mesh = PrimitiveMeshFactory.createCube(),
            transform = Transform3D(position = Vec3(3f, 0.5f, 0f)),
            physics = PhysicsBodyData(enabled = true, bodyType = PhysicsBodyType.STATIC)
        )
        val physDoc = SceneDocument(
            nodes = listOf(fallingCube, staticFloor),
            timeline = TimelineState(fps = 30, totalFrames = 60)
        )
        val bake = RigidBodyPhysicsEngine.simulateAndBake(physDoc, startFrame = 0, endFrame = 60, keyframeStep = 2)
        assertTrue(bake.simulatedNodeIds.contains("dyn_cube"))
        assertFalse(bake.simulatedNodeIds.contains("static_obs"))
        assertTrue("Expected baked keyframes", bake.bakedKeyframes.size >= 25)
        val posKeyframes = bake.bakedKeyframes.filter { it.property == KeyframeProperty.POSITION }
        assertTrue("Expected baked POSITION keyframes", posKeyframes.size >= 25)
        val firstY = posKeyframes.first().vec3Value.y
        val minY = posKeyframes.minOf { it.vec3Value.y }
        assertTrue("Dynamic cube must fall under gravity (start=$firstY, min=$minY)", minY < firstY - 2.0f)
        assertTrue("Dynamic cube must not sink below floor half-height (minY=$minY)", minY >= 0.45f)

        // 2. Bone Attachment (parentBoneId) follows character's animated right hand
        val hero = CharacterMeshBuilder.buildRiggedCharacterNode(CharacterBuildSpec(name = "Hero", styleId = "char_desi_hero"))
        val sword = SceneNode(
            id = "prop_sword",
            name = "Sword",
            nodeType = NodeType.MESH,
            parentId = hero.id,
            parentBoneId = "r_forearm",
            mesh = PrimitiveMeshFactory.createCube(),
            pivotOffset = Vec3(0f, -0.25f, 0f)
        )
        val waveClip = AnimationClipTrack(
            targetNodeId = hero.id,
            clipName = "Wave",
            presetId = FullBodyAnimationCatalog.encodeClipId("fb_wave_hello"),
            startFrame = 0,
            durationFrames = 60,
            loop = true
        )
        val attachDoc = SceneDocument(
            nodes = listOf(hero, sword),
            timeline = TimelineState(clips = listOf(waveClip))
        )
        val evalA = AnimationEvaluator.evaluate(attachDoc, 0f).nodeStates[sword.id]!!
        val evalB = AnimationEvaluator.evaluate(attachDoc, 20f).nodeStates[sword.id]!!
        assertTrue(evalA.worldMatrix.all { it.isFinite() })
        assertTrue(evalB.worldMatrix.all { it.isFinite() })
        val movedDist = sqrt(
            (evalB.worldMatrix[12] - evalA.worldMatrix[12]) * (evalB.worldMatrix[12] - evalA.worldMatrix[12]) +
                (evalB.worldMatrix[13] - evalA.worldMatrix[13]) * (evalB.worldMatrix[13] - evalA.worldMatrix[13]) +
                (evalB.worldMatrix[14] - evalA.worldMatrix[14]) * (evalB.worldMatrix[14] - evalA.worldMatrix[14])
        )
        assertTrue("Prop attached to animated r_forearm must move with arm (moved=$movedDist)", movedDist > 0.02f)
    }

    @Test
    fun openGlSkyLightingBrightExposureAndBackdropSyncRegressionTest() {
        // 1. Forest Meadow backdrop with default SkyEnvironmentConfig resolves to Bright Daylight
        val resolvedForest = SkyEnvironmentManager.resolveEffectiveSkyConfig(
            SkyEnvironmentConfig(),
            BackdropPreset.FOREST_MEADOW
        )
        assertEquals(SkyEnvironmentPreset.BRIGHT_DAYLIGHT, resolvedForest.preset)
        val forestLit = SkyEnvironmentManager.evaluateLighting(resolvedForest)
        assertTrue("Forest daylight SH band-0 ambient must be bright (>= 0.60)", forestLit.shIrradianceBands3[0] >= 0.60f)
        assertTrue("Forest daylight skybox must be bright blue (B >= 0.45)", forestLit.skyClearColorLinear[2] >= 0.45f)
        assertTrue("Forest daylight sun must illuminate front faces (sunRay.z < 0)", forestLit.sunDirection.z < 0f)

        // 2. Explicit user override of SkyEnvironmentConfig must be preserved regardless of backdrop
        val manualNight = SkyEnvironmentManager.presetConfig(SkyEnvironmentPreset.NIGHT_MOON)
        assertEquals(
            SkyEnvironmentPreset.NIGHT_MOON,
            SkyEnvironmentManager.resolveEffectiveSkyConfig(manualNight, BackdropPreset.FOREST_MEADOW).preset
        )

        // 3. Studio Dark Grid must have neutral bright sun (not indigo/purple), healthy IBL ambient, and NO black fog
        val studioCfg = SkyEnvironmentManager.presetConfig(SkyEnvironmentPreset.STUDIO_DARK_GRID)
        val studioLit = SkyEnvironmentManager.evaluateLighting(studioCfg)
        assertFalse("Studio Dark Grid must not cover scene in dark fog", studioLit.fogEnabled)
        assertTrue("Studio sun must be neutral white (R >= 0.90)", studioLit.sunColorLinear[0] >= 0.90f)
        assertTrue("Studio sun must be neutral white (G >= 0.90)", studioLit.sunColorLinear[1] >= 0.90f)
        assertTrue("Studio SH ambient must prevent black crushed shadows (>= 0.55)", studioLit.shIrradianceBands3[0] >= 0.55f)
        assertTrue("Studio skybox must be visible slate gray, not pitch black", studioLit.skyClearColorLinear[2] >= 0.07f)
    }

    @Test
    fun highClarityVideoExportPipelineScalesBitrateResolutionAndShadersCorrectly() {
        // 1. 2K QHD and 4K UHD presets preserve exact dimensions + proportional aspect clamping
        val (w2k, h2k) = VideoExporter.computeAspectPreservingDimensions(
            ExportResolution.QHD_1440.width,
            ExportResolution.QHD_1440.height,
            2,
            2
        )
        assertEquals(2560, w2k)
        assertEquals(1440, h2k)

        val (w4k, h4k) = VideoExporter.computeAspectPreservingDimensions(
            ExportResolution.UHD_4K.width,
            ExportResolution.UHD_4K.height,
            2,
            2
        )
        assertEquals(3840, w4k)
        assertEquals(2160, h4k)
        assertEquals(7, ExportResolution.entries.size)

        // Proportional clamping of 4K inside a 1080p hardware codec limit preserves exact 16:9
        val (clampedW, clampedH) = VideoExporter.computeClampedAspectDimensions(3840, 2160, 1920, 1080, 16, 16)
        assertEquals(1920, clampedW)
        assertEquals(1080, clampedH)

        // 2. Internal SSAA resolution upgrades 720p -> 2.5K (2560x1440) and 1080p -> 4K (3840x2160)
        val (ss720W, ss720H) = GlSceneRenderer.computeExportInternalResolution(1280, 720, 2.0f, 4096)
        assertEquals(2560, ss720W)
        assertEquals(1440, ss720H)
        val (ss1080W, ss1080H) = GlSceneRenderer.computeExportInternalResolution(1920, 1080, 2.0f, 4096)
        assertEquals(3840, ss1080W)
        assertEquals(2160, ss1080H)
        val (ss4kW, ss4kH) = GlSceneRenderer.computeExportInternalResolution(3840, 2160, 2.0f, 4096)
        assertEquals(3840, ss4kW)
        assertEquals(2160, ss4kH)

        // 3. RenderQuality & RenderAlgorithmMode presets monotonically increase fidelity
        val qualities = listOf(RenderQuality.LOW, RenderQuality.MEDIUM, RenderQuality.HIGH, RenderQuality.ULTRA)
        for (i in 1 until qualities.size) {
            assertTrue("Bitrate should increase for ${qualities[i]}", qualities[i].bitrateMbps > qualities[i - 1].bitrateMbps)
            assertTrue("Supersample scale should be >= previous for ${qualities[i]}", qualities[i].supersampleScale >= qualities[i - 1].supersampleScale)
            assertTrue("Sharpness should be >= previous for ${qualities[i]}", qualities[i].sharpness >= qualities[i - 1].sharpness)
        }
        assertTrue("HIGH quality should supersample at 2.0x for ultra-sharp 720p/1080p", RenderQuality.HIGH.supersampleScale >= 2.0f)
        assertTrue("ULTRA quality should target >= 60 Mbps", RenderQuality.ULTRA.bitrateMbps >= 60)

        assertEquals(3, RenderAlgorithmMode.entries.size)
        assertEquals(3, VideoCodec.entries.size)
        assertTrue(RenderAlgorithmMode.ULTRA_MASTER.shadowMapTarget >= 4096)
        assertTrue(RenderAlgorithmMode.ULTRA_MASTER.defaultSharpness > RenderAlgorithmMode.BALANCED.defaultSharpness)
        assertTrue(RenderAlgorithmMode.ULTRA_MASTER.defaultDetailClarity > RenderAlgorithmMode.BALANCED.defaultDetailClarity)
        assertTrue(
            "Pro Sharp 1080p HIGH should resolve to 2.0x internal SSAA",
            VideoExporter.resolveExportSupersampleScale(RenderQuality.HIGH, RenderAlgorithmMode.CINEMA_PRO) >= 1.99f
        )

        // 4. Target bitrate scales with resolution (720p < 1080p < 2K < 4K), FPS, codec efficiency, and respects hardware cap
        val br720p30 = VideoExporter.computeTargetExportBitrate(1280, 720, 30, RenderQuality.HIGH, 100_000_000, isHevc = false)
        val br1080p30 = VideoExporter.computeTargetExportBitrate(1920, 1080, 30, RenderQuality.HIGH, 100_000_000, isHevc = false)
        val br1080p60 = VideoExporter.computeTargetExportBitrate(1920, 1080, 60, RenderQuality.HIGH, 100_000_000, isHevc = false)
        val br2k30 = VideoExporter.computeTargetExportBitrate(2560, 1440, 30, RenderQuality.HIGH, 100_000_000, isHevc = false)
        val br4k30 = VideoExporter.computeTargetExportBitrate(3840, 2160, 30, RenderQuality.HIGH, 100_000_000, isHevc = false)
        val br4k30Hevc = VideoExporter.computeTargetExportBitrate(3840, 2160, 30, RenderQuality.HIGH, 100_000_000, isHevc = true)
        assertTrue("720p30 HIGH should deliver generous >= 18 Mbps ($br720p30)", br720p30 >= 18_000_000)
        assertTrue("1080p30 bitrate ($br1080p30) should exceed 720p30 ($br720p30)", br1080p30 > br720p30)
        assertTrue("1080p60 bitrate ($br1080p60) should exceed 1080p30 ($br1080p30)", br1080p60 > br1080p30)
        assertTrue("2K QHD bitrate ($br2k30) should exceed 1080p30 ($br1080p30)", br2k30 > br1080p30)
        assertTrue("4K UHD bitrate ($br4k30) should exceed 2K QHD ($br2k30)", br4k30 > br2k30)
        assertTrue("1080p30 HIGH should deliver >= 35 Mbps for crystal-clear output", br1080p30 >= 35_000_000)
        assertTrue("HEVC 4K bitrate ($br4k30Hevc) should be more efficient than H.264 4K ($br4k30)", br4k30Hevc < br4k30 && br4k30Hevc >= 45_000_000)

        // Codec cap clamping
        val capped = VideoExporter.computeTargetExportBitrate(3840, 2160, 60, RenderQuality.ULTRA, 20_000_000, isHevc = false)
        assertTrue("Bitrate must clamp to hardware codec ceiling", capped <= 20_000_000 && capped >= 18_000_000)

        // 5. Pro Render Algorithm shaders: 16-tap Poisson shadows, specular AA, negative LOD bias, Lanczos-2 + CAS + micro-detail + IGN dither
        assertTrue(ShaderLibrary.MESH_FRAGMENT_SHADER.contains("uShadowTexelSize"))
        assertTrue(ShaderLibrary.MESH_FRAGMENT_SHADER.contains("uHighQualityExport"))
        assertTrue(ShaderLibrary.MESH_FRAGMENT_SHADER.contains("uTextureLodBias"))
        assertTrue(ShaderLibrary.MESH_FRAGMENT_SHADER.contains("POISSON_DISK"))
        assertTrue(ShaderLibrary.MESH_FRAGMENT_SHADER.contains("dFdx"))
        assertTrue(ShaderLibrary.POST_CLARITY_VERTEX_SHADER.contains("vUv"))
        assertTrue(ShaderLibrary.POST_CLARITY_FRAGMENT_SHADER.contains("uSharpness"))
        assertTrue(ShaderLibrary.POST_CLARITY_FRAGMENT_SHADER.contains("uTexelSize"))
        assertTrue(ShaderLibrary.POST_CLARITY_FRAGMENT_SHADER.contains("uOutTexelSize"))
        assertTrue(ShaderLibrary.POST_CLARITY_FRAGMENT_SHADER.contains("uScaleRatio"))
        assertTrue(ShaderLibrary.POST_CLARITY_FRAGMENT_SHADER.contains("uDetailClarity"))
        assertTrue(ShaderLibrary.POST_CLARITY_FRAGMENT_SHADER.contains("uCinemaTone"))
        assertTrue(ShaderLibrary.POST_CLARITY_FRAGMENT_SHADER.contains("sampleReconstructed"))
        assertTrue(ShaderLibrary.POST_CLARITY_FRAGMENT_SHADER.contains("ign"))
    }

    @Test
    fun proStudioVideoParityFeaturesWorkOffline() {
        // 1. Pyramid primitive geometry
        val pyramid = PrimitiveMeshFactory.createPrimitive(PrimitiveKind.PYRAMID)
        assertTrue("Pyramid must have at least 6 triangles (4 sides + 2 base)", pyramid.triangleCount >= 6)
        assertTrue("Pyramid vertices/normals/uvs must be aligned", pyramid.normals.size == pyramid.vertices.size)
        val pBounds = pyramid.computeLocalBounds()
        assertTrue("Pyramid should have positive height", pBounds.max.y - pBounds.min.y > 0.5f)
        assertTrue("Pyramid should have positive base width", pBounds.max.x - pBounds.min.x > 0.5f)

        // 2. Live Smoothness Crease Angle (0° flat vs 100° smooth welded)
        val cube = PrimitiveMeshFactory.createCube(1.2f)
        val flatCube = MeshEditingOps.applySmoothnessAngle(cube, 0f)
        val smoothCube = MeshEditingOps.applySmoothnessAngle(cube, 100f)
        assertEquals(cube.normals.size, flatCube.normals.size)
        assertEquals(cube.normals.size, smoothCube.normals.size)
        // Flat normals on a cube are axis-aligned (one component ~1.0); 100° welded corner normals are diagonal (~0.577)
        val flatMaxAbs = maxOf(abs(flatCube.normals[0]), abs(flatCube.normals[1]), abs(flatCube.normals[2]))
        val smoothMaxAbs = maxOf(abs(smoothCube.normals[0]), abs(smoothCube.normals[1]), abs(smoothCube.normals[2]))
        assertTrue("0° smoothness should produce crisp axis-aligned normals ($flatMaxAbs)", flatMaxAbs > 0.95f)
        assertTrue("100° smoothness should weld cube corner normals diagonally ($smoothMaxAbs)", smoothMaxAbs < 0.72f)

        // 3. X-Mirror Modeling
        val mirrored = MeshEditingOps.mirrorMeshX(pyramid)
        assertEquals("Mirror X should double triangle count", pyramid.triangleCount * 2, mirrored.triangleCount)
        assertEquals("Mirror X should double vertex count", pyramid.vertexCount * 2, mirrored.vertexCount)

        // 4. 3D Catmull-Rom Curved Motion Path & samplePositionMotionPath
        val mover = SceneNode(
            id = "mover_cube",
            name = "Cube",
            nodeType = NodeType.MESH,
            mesh = cube
        )
        val kfs = listOf(
            Keyframe(targetNodeId = mover.id, frame = 0, property = KeyframeProperty.POSITION, vec3Value = Vec3(-2f, 0f, 0f), interpolation = InterpolationType.EASE_IN_OUT),
            Keyframe(targetNodeId = mover.id, frame = 30, property = KeyframeProperty.POSITION, vec3Value = Vec3(0f, 2f, -1.5f), interpolation = InterpolationType.EASE_IN_OUT),
            Keyframe(targetNodeId = mover.id, frame = 60, property = KeyframeProperty.POSITION, vec3Value = Vec3(2f, 0f, 0f), interpolation = InterpolationType.EASE_IN_OUT)
        )
        val doc = SceneDocument(nodes = listOf(mover), timeline = TimelineState(totalFrames = 60, keyframes = kfs))
        val (curvePts, waypoints) = AnimationEvaluator.samplePositionMotionPath(doc, mover.id, samplesPerSegment = 10)
        assertEquals("Should report 3 keyframe waypoints", 3, waypoints.size)
        assertTrue("Curve should have smooth intermediate samples", curvePts.size >= 20)
        val midEval = AnimationEvaluator.evaluate(doc, 15f).nodeStates[mover.id]!!.transform.position
        // At frame 15 (halfway between (-2,0,0) and (0,2,-1.5)), Catmull-Rom arcs higher than linear y=1.0
        assertTrue("Catmull-Rom spline should curve above linear midpoint y=1.0 (got ${midEval.y})", midEval.y > 1.05f)
        assertTrue("Catmull-Rom spline should pass through middle waypoint at frame 30", abs(AnimationEvaluator.evaluate(doc, 30f).nodeStates[mover.id]!!.transform.position.y - 2f) < 0.01f)

        // 5. Sky Time-of-Day continuous 24h progression
        val baseSky = SkyEnvironmentConfig()
        val nightSky = SkyEnvironmentManager.applyTimeOfDay(baseSky, 2.0f)
        val noonSky = SkyEnvironmentManager.applyTimeOfDay(baseSky, 12.0f)
        val sunsetSky = SkyEnvironmentManager.applyTimeOfDay(baseSky, 18.0f)
        assertTrue("Noon sun elevation (${noonSky.sunElevationDeg}) must exceed sunset (${sunsetSky.sunElevationDeg})", noonSky.sunElevationDeg > sunsetSky.sunElevationDeg)
        assertTrue("Noon sun intensity (${noonSky.sunIntensity}) must exceed night (${nightSky.sunIntensity})", noonSky.sunIntensity > nightSky.sunIntensity)
        assertEquals(SkyEnvironmentPreset.NIGHT_MOON, nightSky.preset)
        assertEquals(SkyEnvironmentPreset.BRIGHT_DAYLIGHT, noonSky.preset)
    }
}

