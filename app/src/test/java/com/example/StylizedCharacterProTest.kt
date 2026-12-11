package com.example

import com.example.data.SceneSerializer
import com.example.engine.animation.AnimationEvaluator
import com.example.engine.animation.FacialExpressionEngine
import com.example.engine.animation.OutfitWeightTransferEngine
import com.example.engine.animation.SpringBoneEngine
import com.example.engine.gl.ShaderLibrary
import com.example.engine.model.AudioTrackData
import com.example.engine.model.CharacterBuildSpec
import com.example.engine.model.CharacterMeshBuilder
import com.example.engine.model.ColorGradingConfig
import com.example.engine.model.ColorGradingPreset
import com.example.engine.model.FacialExpressionConfig
import com.example.engine.model.FacialExpressionPreset
import com.example.engine.model.HairBuilderEngine
import com.example.engine.model.HairPreset
import com.example.engine.audio.LipSyncFrame
import com.example.engine.model.MaterialData
import com.example.engine.model.MeshData
import com.example.engine.model.NodeType
import com.example.engine.model.PrimitiveMeshFactory
import com.example.engine.model.SceneDocument
import com.example.engine.model.SceneNode
import com.example.engine.model.SculptBrush
import com.example.engine.model.SkyEnvironmentConfig
import com.example.engine.model.SpringBoneConfig
import com.example.engine.model.SymmetrySculptEngine
import com.example.engine.model.TimelineState
import com.example.engine.model.Transform3D
import com.example.engine.model.Vec3
import com.example.engine.scripting.DpyApiRegistry
import com.example.engine.scripting.DraftRigScriptEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import kotlin.math.abs
import kotlin.math.sqrt

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class StylizedCharacterProTest {

    private fun projectRoot(): File {
        val cwd = File(".").canonicalFile
        return if (File(cwd, "app/src/main").exists()) cwd else cwd.parentFile
    }

    private fun buildRiggedHero(name: String): SceneNode =
        CharacterMeshBuilder.buildRiggedCharacterNode(CharacterBuildSpec(name = name))

    private fun assertUnitFiniteNormals(label: String, normals: FloatArray) {
        assertTrue("$label normals must be non-empty", normals.isNotEmpty())
        assertEquals("$label normals must be 3-component", 0, normals.size % 3)
        for (i in normals.indices step 3) {
            val nx = normals[i]
            val ny = normals[i + 1]
            val nz = normals[i + 2]
            assertTrue("$label normal[$i] must be finite", nx.isFinite() && ny.isFinite() && nz.isFinite())
            val len = sqrt(nx * nx + ny * ny + nz * nz)
            assertEquals("$label normal[$i] must be unit length", 1.0f, len, 1e-3f)
        }
    }

    @Test
    fun test1_toonShaderAndSmoothFaceNormalsProduceCleanUnitNormalsAndGlslUniforms() {
        val mat = MaterialData(
            baseColor = 0xFFFFD8C4L,
            shaderStyle = "TOON",
            toonSteps = 4,
            toonOutlineWidth = 0.022f,
            toonRimStrength = 0.55f,
            smoothFaceNormals = true
        )
        assertEquals("TOON", mat.shaderStyle)
        assertEquals(4, mat.toonSteps)
        assertEquals(0.022f, mat.toonOutlineWidth, 1e-5f)
        assertEquals(0.55f, mat.toonRimStrength, 1e-5f)
        assertTrue(mat.smoothFaceNormals)

        // Verify Mesh Fragment Shader contains Phase 4D cel shading + viewport color grading uniforms
        val meshFrag = ShaderLibrary.MESH_FRAGMENT_SHADER
        assertTrue(meshFrag.contains("uniform int uToonSteps;"))
        assertTrue(meshFrag.contains("uniform float uToonOutlineWidth;"))
        assertTrue(meshFrag.contains("uniform float uToonRimStrength;"))
        assertTrue(meshFrag.contains("uniform int uToonSmoothFace;"))
        assertTrue(meshFrag.contains("uniform int uGradeEnabled;"))
        assertTrue(meshFrag.contains("uniform float uGradeExposure;"))
        assertTrue(meshFrag.contains("uniform float uGradeContrast;"))
        assertTrue(meshFrag.contains("uniform float uGradeSaturation;"))
        assertTrue(meshFrag.contains("uniform float uGradeTemperature;"))

        // Verify Post-Clarity Fragment Shader guards Green Screen strictly BEFORE Color Grading / Bloom / Vignette
        val postMain = ShaderLibrary.POST_CLARITY_FRAGMENT_SHADER.substringAfter("void main()")
        val greenIdx = postMain.indexOf("if (uGreenScreen == 1)")
        val gradeIdx = postMain.indexOf("uGradeExposure")
        assertTrue("Post shader main() must contain Green Screen bypass guard", greenIdx > 0)
        assertTrue("Color grading must occur strictly AFTER Green Screen return in main()", gradeIdx > greenIdx)

        // Verify Auto Smooth Face Normals outputs finite unit normals and modifies upper-head face normals cleanly
        val headSphere = PrimitiveMeshFactory.createSphere(radius = 0.6f, slices = 16, stacks = 12)
        val smoothed = FacialExpressionEngine.applySmoothFaceNormals(headSphere)
        assertEquals(headSphere.vertexCount, smoothed.vertexCount)
        assertUnitFiniteNormals("smoothFaceNormals", smoothed.normals)

        var deltaSum = 0f
        for (i in headSphere.normals.indices) {
            deltaSum += abs(headSphere.normals[i] - smoothed.normals[i])
        }
        assertTrue("Smooth face normals should blend head region normals", deltaSum > 0.01f)
    }

    @Test
    fun test2_curveHairBuilderAll5PresetsStayUnder1500TrianglesAndSnapToHead() {
        val riggedChar = buildRiggedHero("AnimeHero")
        val unriggedHead = SceneNode(
            name = "BustHead",
            nodeType = NodeType.MESH,
            mesh = PrimitiveMeshFactory.createSphere(radius = 0.35f)
        )

        for (preset in HairPreset.entries) {
            // Stress-test max count (24 strands) to prove hard <= 1,500 triangle cap holds for every preset
            val hairRigged = HairBuilderEngine.createHairStrandNode(
                targetHead = riggedChar,
                style = preset,
                count = 24,
                length = 0.85f,
                taper = 0.12f,
                colorHex = 0xFF1F162AL
            )
            val mesh = hairRigged.mesh
            assertNotNull("${preset.name} must generate mesh", mesh)
            val triCount = mesh!!.indices.size / 3
            assertTrue("${preset.name} must have > 0 triangles", triCount > 0)
            assertTrue(
                "${preset.name} triangle count ($triCount) MUST be <= ${HairBuilderEngine.MAX_HAIR_TRIANGLES}",
                triCount <= HairBuilderEngine.MAX_HAIR_TRIANGLES
            )
            assertUnitFiniteNormals("Hair_${preset.name}", mesh.normals)

            // Verify BoneSocketAttachment snapping to rigged character's Head bone
            assertEquals("Hair must attach to rigged character ID", riggedChar.id, hairRigged.attachedToNodeId)
            assertNotNull("Hair must attach to a head bone", hairRigged.attachedBoneName)
            assertEquals("Hair toon shader should be enabled by default", "TOON", hairRigged.material.shaderStyle)

            // Flowing presets automatically receive a default SpringBoneConfig
            if (preset == HairPreset.PONYTAIL || preset == HairPreset.LONG_FLOW) {
                assertTrue("${preset.name} should include default spring bone", hairRigged.springBones.isNotEmpty())
            }

            // Unrigged head snapping attaches cleanly via parentId
            val hairUnrigged = HairBuilderEngine.createHairStrandNode(
                targetHead = unriggedHead,
                style = preset,
                count = 8,
                length = 0.45f
            )
            assertEquals("Unrigged hair must parent to target head", unriggedHead.id, hairUnrigged.parentId)
            assertTrue(hairUnrigged.mesh!!.indices.size / 3 <= HairBuilderEngine.MAX_HAIR_TRIANGLES)
        }
    }

    @Test
    fun test3_outfitFitAndWeightTransferAppliesOffsetThicknessAndNormalizedTop4Weights() {
        val body = buildRiggedHero("HeroBody")
        val outfitRaw = SceneNode(
            name = "HeroTunic",
            nodeType = NodeType.MESH,
            mesh = PrimitiveMeshFactory.createCylinder(topRadius = 0.24f, bottomRadius = 0.24f, height = 0.65f, segments = 16),
            transform = Transform3D(position = Vec3(0f, 1.05f, 0f))
        )

        val origMesh = outfitRaw.mesh!!
        val origMaxRad = (0 until origMesh.vertexCount).maxOf { vi ->
            val x = origMesh.vertices[vi * 3]
            val z = origMesh.vertices[vi * 3 + 2]
            sqrt(x * x + z * z)
        }

        val fitted = OutfitWeightTransferEngine.fitAndTransferWeights(
            outfit = outfitRaw,
            body = body,
            offset = 0.015f,
            thickness = 0.008f
        )

        val fittedMesh = fitted.mesh!!
        assertEquals(origMesh.vertexCount * 2, fittedMesh.vertexCount)
        val fittedSkel = fitted.skeleton
        assertTrue("Fitted outfit must inherit body skeleton", fittedSkel != null && fittedSkel.bones.isNotEmpty())
        assertTrue("Fitted outfit must enable Dual Quaternion Skinning", fitted.useDualQuaternionSkinning)

        val outerMaxRad = (0 until origMesh.vertexCount).maxOf { vi ->
            val x = fittedMesh.vertices[vi * 3]
            val z = fittedMesh.vertices[vi * 3 + 2]
            sqrt(x * x + z * z)
        }
        assertTrue("Outward offset must expand radius ($outerMaxRad > $origMaxRad)", outerMaxRad > origMaxRad + 0.008f)

        val boneCount = fitted.skeleton!!.bones.size
        val joints = fittedMesh.jointIndices
        val weights = fittedMesh.jointWeights
        assertEquals(fittedMesh.vertexCount * 4, joints.size)
        assertEquals(fittedMesh.vertexCount * 4, weights.size)

        for (vi in 0 until fittedMesh.vertexCount) {
            var sum = 0f
            for (k in 0 until 4) {
                val bIdx = joints[vi * 4 + k]
                val w = weights[vi * 4 + k]
                assertTrue("Bone index $bIdx out of bounds [0, $boneCount)", bIdx in 0 until boneCount)
                assertTrue("Weight $w must be finite and >= 0", w.isFinite() && w >= 0f)
                sum += w
            }
            assertEquals("Top-4 weight sum for vertex $vi must be strictly 1.0", 1.0f, sum, 1e-4f)
        }
    }

    @Test
    fun test4_springBonePhysicsConvergesWithoutNaNAndIsDeterministicOnScrub() {
        val cfg = SpringBoneConfig(boneName = "Head", stiffness = 0.45f, damping = 0.25f, gravity = 0.35f)
        val solver = SpringBoneEngine.SpringBoneChainSolver(capacity = 4)

        solver.step(0, 0f, 1.5f, 0f, cfg, 1f / 60f)
        for (f in 1..20) {
            solver.step(0, 0.4f, 1.5f, 0.2f, cfg, 1f / 60f)
        }
        for (f in 21..180) {
            solver.step(0, 0.4f, 1.5f, 0.2f, cfg, 1f / 60f)
        }
        assertTrue(solver.posX[0].isFinite() && solver.posY[0].isFinite() && solver.posZ[0].isFinite())
        assertTrue(solver.velX[0].isFinite() && solver.velY[0].isFinite() && solver.velZ[0].isFinite())
        val speedAtRest = sqrt(
            solver.velX[0] * solver.velX[0] +
                solver.velY[0] * solver.velY[0] +
                solver.velZ[0] * solver.velZ[0]
        )
        assertTrue("Spring solver must damp down and converge (speed=$speedAtRest)", speedAtRest < 0.08f)

        val a = SpringBoneEngine.evaluateSpringRotationDeg(cfg, timeSec = 1.25f, parentMotionAmp = 1.0f, phaseSeed = 0.7f)
        val b = SpringBoneEngine.evaluateSpringRotationDeg(cfg, timeSec = 1.25f, parentMotionAmp = 1.0f, phaseSeed = 0.7f)
        assertEquals(a, b)
        assertTrue(a.x.isFinite() && a.y.isFinite() && a.z.isFinite())
        assertTrue("Spring rotation must stay bounded", abs(a.x) <= 38f && abs(a.y) <= 38f && abs(a.z) <= 38f)

        val hero = buildRiggedHero("SpringHero")
            .copy(springBones = listOf(SpringBoneConfig(boneName = "Head", stiffness = 0.5f, damping = 0.2f, gravity = 0.4f)))
        val scene = SceneDocument(nodes = listOf(hero), timeline = TimelineState(fps = 24))
        val eval = AnimationEvaluator.evaluate(scene, 18f)
        val headBoneId = hero.skeleton!!.bones.first { it.name.equals("Head", ignoreCase = true) }.id
        val headRot = eval.nodeStates[hero.id]?.boneRotations?.get(headBoneId)
        assertNotNull("Head spring bone must evaluate rotation", headRot)
        assertTrue(headRot!!.x.isFinite() && headRot.y.isFinite() && headRot.z.isFinite())
    }

    @Test
    fun test5_facialExpressionsAndAutoBlinkPreserveActiveLipSyncMouthAnimation() {
        for (preset in FacialExpressionPreset.entries) {
            val st = FacialExpressionEngine.evaluatePreset(preset, weight = 0.85f)
            assertTrue(st.active)
            assertTrue(st.mouthOpen.isFinite() && st.blinkAmount.isFinite() && st.mouthSmile.isFinite())
        }

        var maxBlink = 0f
        var blinkHits = 0
        for (step in 0..500) {
            val t = step * 0.02f
            val blink = FacialExpressionEngine.computeAutoBlinkAmount(t, nodeSeed = 7)
            assertTrue(blink in 0f..1f)
            if (blink > maxBlink) maxBlink = blink
            if (blink > 0.5f) blinkHits++
        }
        assertTrue("Auto blink must reach near-full closure during 10s window (max=$maxBlink)", maxBlink > 0.85f)
        assertTrue("Auto blink should fire multiple natural blinks in 10s", blinkHits >= 4)

        // CRITICAL GUARDRAIL: Active 4-band Lip-Sync mouth jaw animation MUST NOT be overwritten by SURPRISED + AutoBlink
        val hero = buildRiggedHero("TalkingHero").copy(
            facialExpression = FacialExpressionConfig(
                preset = FacialExpressionPreset.SURPRISED,
                weight = 1.0f,
                autoBlink = true
            )
        )
        val lipFrames = List(60) {
            LipSyncFrame(
                energy = 0.85f,
                mouthOpen = 0.72f,
                mouthWidth = 0.64f,
                mouthSmile = 0.1f,
                emphasis = 0.5f
            )
        }
        val audio = AudioTrackData(
            localCachePath = "/tmp/voice.wav",
            displayName = "Voice",
            durationMs = 2000L,
            volume = 1.0f,
            muted = false,
            driveAutoLipSync = true,
            lipSyncTargetNodeId = hero.id,
            lipSyncFrames = lipFrames,
            lipSyncSampleRateHz = 30,
            lipSyncNoiseGate = 0.05f,
            lipSyncSensitivity = 1.0f
        )

        val sceneWithLipSyncOnly = SceneDocument(
            nodes = listOf(hero.copy(facialExpression = null)),
            audioTrack = audio,
            timeline = TimelineState(fps = 30)
        )
        val sceneWithLipSyncAndExpr = SceneDocument(
            nodes = listOf(hero),
            audioTrack = audio,
            timeline = TimelineState(fps = 30)
        )

        val evalLipOnly = AnimationEvaluator.evaluate(sceneWithLipSyncOnly, 15f).nodeStates[hero.id]!!.facialState
        val evalCombined = AnimationEvaluator.evaluate(sceneWithLipSyncAndExpr, 15f).nodeStates[hero.id]!!.facialState

        assertTrue("Lip-sync must drive mouthOpen > 0.5", evalLipOnly.mouthOpen > 0.5f)
        assertEquals(
            "Facial expression + Auto Blink MUST preserve Lip-Sync mouthOpen exactly",
            evalLipOnly.mouthOpen,
            evalCombined.mouthOpen,
            1e-4f
        )
        assertEquals(
            "Facial expression + Auto Blink MUST preserve Lip-Sync mouthWidth exactly",
            evalLipOnly.mouthWidth,
            evalCombined.mouthWidth,
            1e-4f
        )
        assertTrue("Expression browRaise must still blend on top of Lip-Sync", evalCombined.browRaise > 0.5f)
        assertTrue("Expression eyeWide must still blend on top of Lip-Sync", evalCombined.eyeWide > 0.5f)
    }

    @Test
    fun test6_xMirrorSymmetrySculptDeformsSymmetricallyAndRejectsOver25kVertices() {
        val sphere = PrimitiveMeshFactory.createSphere(radius = 0.5f, slices = 20, stacks = 14)

        for (brush in SculptBrush.entries) {
            val res = SymmetrySculptEngine.applyBrush(
                mesh = sphere,
                brush = brush,
                centerLocal = Vec3(0.32f, 0.1f, 0.25f),
                deltaLocal = Vec3(0.05f, 0.04f, 0.03f),
                radius = 0.35f,
                strength = 0.6f,
                mirrorX = true
            )
            assertTrue("${brush.name} sculpt must succeed on low-poly mesh", res.ok)
            assertTrue("${brush.name} must affect vertices", res.affectedVertices > 0)
            assertUnitFiniteNormals("Sculpt_${brush.name}", res.mesh.normals)

            var movedPosX = 0
            var movedNegX = 0
            for (vi in 0 until sphere.vertexCount) {
                val i3 = vi * 3
                val ox = sphere.vertices[i3]
                val oy = sphere.vertices[i3 + 1]
                val oz = sphere.vertices[i3 + 2]
                val nx = res.mesh.vertices[i3]
                val ny = res.mesh.vertices[i3 + 1]
                val nz = res.mesh.vertices[i3 + 2]
                val dist = abs(nx - ox) + abs(ny - oy) + abs(nz - oz)
                if (dist > 1e-4f) {
                    if (ox > 0.05f) movedPosX++
                    if (ox < -0.05f) movedNegX++
                }
            }
            assertTrue("${brush.name} with mirrorX must deform +X side ($movedPosX)", movedPosX > 0)
            assertTrue("${brush.name} with mirrorX must deform -X side ($movedNegX)", movedNegX > 0)
        }

        // Hard 25,000-vertex safety cap rejection
        val overCapVerts = FloatArray((SymmetrySculptEngine.MAX_SCULPT_VERTICES + 10) * 3)
        val overCapNorms = FloatArray(overCapVerts.size) { idx -> if (idx % 3 == 1) 1f else 0f }
        val overCapUvs = FloatArray((SymmetrySculptEngine.MAX_SCULPT_VERTICES + 10) * 2)
        val overCapMesh = MeshData(
            vertices = overCapVerts,
            normals = overCapNorms,
            uvs = overCapUvs,
            indices = intArrayOf(0, 1, 2)
        )
        val rejected = SymmetrySculptEngine.applyBrush(
            mesh = overCapMesh,
            brush = SculptBrush.GRAB,
            centerLocal = Vec3(0.2f, 0f, 0f)
        )
        assertFalse("Meshes > 25,000 vertices MUST be rejected gracefully", rejected.ok)
        assertEquals(0, rejected.affectedVertices)
    }

    @Test
    fun test7_colorGradingGreenScreenBypassAndSceneSerializationRoundTrip() {
        for (preset in ColorGradingPreset.entries) {
            val cfg = ColorGradingConfig.fromPreset(preset).clamped()
            assertEquals(preset, cfg.preset)
            assertTrue(cfg.exposure in -2f..2f)
            assertTrue(cfg.contrast in 0.5f..1.8f)
            assertTrue(cfg.saturation in 0f..2f)
            assertTrue(cfg.temperature in -1f..1f)
        }

        // CRITICAL GUARDRAIL: Green Screen mode MUST strictly bypass Color Grading, Bloom & Vignette
        val gradedSky = SkyEnvironmentConfig(
            bloomIntensity = 0.65f,
            vignetteStrength = 0.45f,
            greenScreenEnabled = true,
            colorGrading = ColorGradingConfig.fromPreset(ColorGradingPreset.ANIME_VIBRANT)
        )
        assertTrue("Green Screen MUST force neutral color grading", gradedSky.effectiveColorGrading().isNeutral())
        assertEquals("Green Screen MUST bypass bloom", 0f, gradedSky.effectiveBloomIntensity(), 1e-6f)
        assertEquals("Green Screen MUST bypass vignette", 0f, gradedSky.effectiveVignetteStrength(), 1e-6f)

        val normalSky = gradedSky.copy(greenScreenEnabled = false)
        assertFalse(normalSky.effectiveColorGrading().isNeutral())
        assertEquals(0.65f, normalSky.effectiveBloomIntensity(), 1e-5f)
        assertEquals(0.45f, normalSky.effectiveVignetteStrength(), 1e-5f)

        // Full SceneSerializer JSON round-trip for all Phase 4D fields
        val hero = buildRiggedHero("GradedHero").copy(
            material = MaterialData(
                baseColor = 0xFFFFCCB8L,
                shaderStyle = "TOON",
                toonSteps = 4,
                toonOutlineWidth = 0.025f,
                toonRimStrength = 0.62f,
                smoothFaceNormals = true
            ),
            springBones = listOf(
                SpringBoneConfig(boneName = "Head", stiffness = 0.55f, damping = 0.30f, gravity = 0.45f)
            ),
            facialExpression = FacialExpressionConfig(
                preset = FacialExpressionPreset.WINK,
                weight = 0.9f,
                autoBlink = true
            )
        )
        val doc = SceneDocument(
            projectId = "p4d_rt",
            projectName = "AnimeStudio",
            nodes = listOf(hero),
            skyConfig = normalSky
        )
        val json = SceneSerializer.serializeScene(doc)
        val restored = SceneSerializer.deserializeScene(json)

        assertEquals(ColorGradingPreset.ANIME_VIBRANT, restored.skyConfig.colorGrading.preset)
        assertEquals(normalSky.colorGrading.saturation, restored.skyConfig.colorGrading.saturation, 1e-4f)
        val rNode = restored.nodes.first()
        assertEquals("TOON", rNode.material.shaderStyle)
        assertEquals(4, rNode.material.toonSteps)
        assertEquals(0.025f, rNode.material.toonOutlineWidth, 1e-4f)
        assertEquals(0.62f, rNode.material.toonRimStrength, 1e-4f)
        assertTrue(rNode.material.smoothFaceNormals)
        assertEquals(1, rNode.springBones.size)
        assertEquals("Head", rNode.springBones.first().boneName)
        assertEquals(0.55f, rNode.springBones.first().stiffness, 1e-4f)
        assertEquals(FacialExpressionPreset.WINK, rNode.facialExpression?.preset)
        assertEquals(0.9f, rNode.facialExpression?.weight ?: 0f, 1e-4f)
        assertTrue(rNode.facialExpression?.autoBlink == true)

        val legacyJson = """{"projectId":"legacy","projectName":"Old","nodes":[{"id":"n1","name":"Box","nodeType":"MESH"}]}"""
        val legacy = SceneSerializer.deserializeScene(legacyJson)
        assertTrue(legacy.skyConfig.colorGrading.isNeutral())
        assertTrue(legacy.nodes.first().springBones.isEmpty())
        assertEquals(null, legacy.nodes.first().facialExpression)
    }

    @Test
    fun test8_dpy161Commands4WaySyncedExecutePhase4DEndToEndAndPassUiHygieneAudit() {
        assertEquals(217, DpyApiRegistry.allCommands.size)
        assertEquals(217, DpyApiRegistry.allOps.size)
        assertEquals(DpyApiRegistry.allOps, DraftRigScriptEngine.SUPPORTED_OPS)

        val phase4DOps = setOf(
            "set_toon_shader",
            "create_hair_strand",
            "fit_and_transfer_weights",
            "add_spring_bone",
            "set_facial_expression",
            "set_color_grading"
        )
        assertTrue(DpyApiRegistry.allOps.containsAll(phase4DOps))

        val root = projectRoot()
        val cppFile = File(root, "app/src/main/cpp/pocketpy_jni.cpp")
        assertTrue("pocketpy_jni.cpp must exist", cppFile.exists())
        val cppText = cppFile.readText()
        val bindRegex = Regex("""py_bind\(\s*dpy\s*,\s*"([^"]+)"\s*,\s*dpy_[a-zA-Z0-9_]+\s*\);""")
        val boundOps = mutableSetOf<String>()
        var bindCount = 0
        bindRegex.findAll(cppText).forEach { m ->
            bindCount++
            val sig = m.groupValues[1]
            assertTrue("Signature >= 244 chars (${sig.length}): $sig", sig.length < 244)
            assertFalse("Forbidden [] default: $sig", sig.contains("=[]") || sig.contains("= []"))
            assertFalse("Forbidden {} default: $sig", sig.contains("={}") || sig.contains("= {}"))
            boundOps.add(sig.substringBefore("(").trim())
        }
        assertEquals("Zero duplicate C++ py_bind ops allowed", 217, bindCount)
        assertEquals("C++ pocketpy_jni.cpp must match DpyApiRegistry 1:1 (217 ops)", DpyApiRegistry.allOps, boundOps)

        val prompt = DpyApiRegistry.buildDynamicAiStoryPrompt()
        phase4DOps.forEach { assertTrue("AI prompt missing dpy.$it", prompt.contains("dpy.$it(")) }
        HairPreset.entries.forEach { assertTrue("AI prompt missing HairPreset ${it.name}", prompt.contains(it.name)) }
        FacialExpressionPreset.entries.forEach { assertTrue("AI prompt missing FacialExpressionPreset ${it.name}", prompt.contains(it.name)) }
        ColorGradingPreset.entries.forEach { assertTrue("AI prompt missing ColorGradingPreset ${it.name}", prompt.contains(it.name)) }

        val script = """
            import dpy
            dpy.clear_scene()
            dpy.add_character(name='Sakura', style='desi_hero', x=0.0, y=0.0, z=0.0)
            dpy.add_primitive(kind='cylinder', name='Jacket', x=0.0, y=1.05, z=0.0, sx=0.5, sy=0.6, sz=0.5)
            dpy.set_toon_shader(name='Sakura', enabled=True, steps=4, outline_width=0.02, rim_strength=0.55, smooth_face_normals=True)
            dpy.create_hair_strand(target_head='Sakura', style='PONYTAIL', count=10, length=0.55, taper=0.14, color='#1E1428')
            dpy.fit_and_transfer_weights(outfit_name='Jacket', body_name='Sakura', offset=0.015, thickness=0.008)
            dpy.add_spring_bone(node_name='Sakura', bone_name='Head', stiffness=0.5, damping=0.25, gravity=0.35)
            dpy.set_facial_expression(node_name='Sakura', preset='SMILE', weight=0.9, auto_blink=True)
            dpy.set_color_grading(preset='ANIME_VIBRANT', exposure=0.12, contrast=1.15, saturation=1.28, temperature=0.08)
        """.trimIndent()

        val result = DraftRigScriptEngine.runScript(SceneDocument(), script)
        assertTrue("Phase 4D Python script failed: ${result.error}", result.ok)

        val sakura = result.scene.nodes.firstOrNull { it.name == "Sakura" }
        assertNotNull(sakura)
        assertEquals("TOON", sakura!!.material.shaderStyle)
        assertEquals(4, sakura.material.toonSteps)
        assertTrue(sakura.material.smoothFaceNormals)
        assertTrue(sakura.springBones.any { it.boneName.equals("Head", ignoreCase = true) })
        assertEquals(FacialExpressionPreset.SMILE, sakura.facialExpression?.preset)

        val jacket = result.scene.nodes.firstOrNull { it.name == "Jacket" }
        assertNotNull(jacket)
        assertTrue("Fitted jacket must inherit skeleton", jacket!!.skeleton != null)
        assertTrue("Fitted jacket must have DQS ON", jacket.useDualQuaternionSkinning)

        val hair = result.scene.nodes.firstOrNull { it.name.contains("Ponytail") }
        assertNotNull("Hair strand node must be created", hair)
        assertEquals(sakura.id, hair!!.attachedToNodeId)
        assertTrue(hair.mesh!!.indices.size / 3 <= HairBuilderEngine.MAX_HAIR_TRIANGLES)

        assertEquals(ColorGradingPreset.ANIME_VIBRANT, result.scene.skyConfig.colorGrading.preset)
        assertEquals(1.28f, result.scene.skyConfig.colorGrading.saturation, 1e-4f)

        // Strict UI Hygiene Audit across app/src/main/java/com/example/ui/**/*.kt
        val uiDir = File(root, "app/src/main/java/com/example/ui")
        val uiFiles = uiDir.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
        assertTrue("UI Kotlin files must exist", uiFiles.isNotEmpty())

        val forbiddenBrands = listOf(
            "Blender", "Prisma3D", "Pixar", "Maya", "Mixamo",
            "Unreal", "Unity", "Gaea", "Meshy", "MotionBricks",
            "Gemini", "ChatGPT", "GTA", "Lucia", "ZBrush"
        )
        val rawSliderRegex = Regex("""(?<![A-Za-z0-9_])Slider\s*\(""")
        for (file in uiFiles) {
            val content = file.readText()
            assertFalse("Forbidden .blur( found in ${file.name}", content.contains(".blur("))
            assertFalse("Forbidden raw Material Slider( found in ${file.name}", rawSliderRegex.containsMatchIn(content))
            for (brand in forbiddenBrands) {
                val brandRegex = Regex("""\b${Regex.escape(brand)}\b""", RegexOption.IGNORE_CASE)
                assertFalse(
                    "Forbidden third-party brand '$brand' found in ${file.name}",
                    brandRegex.containsMatchIn(content)
                )
            }
        }
    }
}
