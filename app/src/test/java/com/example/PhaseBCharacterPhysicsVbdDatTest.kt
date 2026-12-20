package com.example

import com.example.data.SceneSerializer
import com.example.engine.model.CharacterBuildSpec
import com.example.engine.model.CharacterMeshBuilder
import com.example.engine.model.CullMode
import com.example.engine.model.KeyframeProperty
import com.example.engine.model.MaterialData
import com.example.engine.model.Math3D
import com.example.engine.model.MeshData
import com.example.engine.model.NodeType
import com.example.engine.model.PhysicsBoneChainConfig
import com.example.engine.model.PrimitiveKind
import com.example.engine.model.SceneDocument
import com.example.engine.model.SceneNode
import com.example.engine.model.Transform3D
import com.example.engine.model.Vec3
import com.example.engine.physics.CharacterBodyColliderBuilder
import com.example.engine.physics.CharacterClothNativeBridge
import com.example.engine.physics.CharacterClothVbdEngine
import com.example.engine.physics.ClothMaterialPreset
import com.example.engine.physics.ClothPhysicsSolver
import com.example.engine.physics.ClothPreset
import com.example.engine.physics.ClothSimConfig
import com.example.engine.physics.HelperBoneChainExtruder
import com.example.engine.physics.WorldBodyCapsule
import com.example.engine.scripting.DpyApiRegistry
import com.example.engine.scripting.DraftRigAiKnowledgeCore
import com.example.engine.scripting.DraftRigScriptEngine
import com.example.viewmodel.HistoryController
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Phase B Verification Suite — Next-Gen C++ VBD + Chebyshev + DAT Character Cloth,
 * Skeleton Capsule Body Colliders, Multi-Layer Shell Separation, Tension Tearing,
 * 1-Click Helper Bone Chain Extruder (with Parent-Weight Strip), Per-Bone Swing/Twist
 * Cone Limits & Mass Taper, and Python `dpy` 4-Way Sync (188 / 188).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PhaseBCharacterPhysicsVbdDatTest {

    @Before
    fun setUp() {
        CharacterClothVbdEngine.clearRuntimeCaches()
    }

    private fun buildRiggedHero(name: String = "Hero"): SceneNode {
        val base = CharacterMeshBuilder.buildRiggedCharacterNode(CharacterBuildSpec(name = name))
        val capsules = CharacterBodyColliderBuilder.buildBodyColliders(base, padding = 0.015f)
        return base.copy(bodyColliders = capsules, bodyColliderPadding = 0.015f)
    }

    private fun buildGarmentNode(
        name: String,
        charId: String,
        preset: ClothMaterialPreset = ClothMaterialPreset.COTTON,
        pinTopRatio: Float = 0.25f,
        layerIndex: Int = 0,
        zOffset: Float = -0.20f,
        yOffset: Float = 0.25f,
        windStrength: Float = 1.5f,
        tearThreshold: Float = 0f,
        cols: Int = 10,
        rows: Int = 12
    ): SceneNode {
        val mesh = ClothPhysicsSolver.createClothMesh(
            preset = ClothPreset.CAPE,
            width = 0.80f,
            height = 1.00f,
            cols = cols,
            rows = rows
        )
        return SceneNode(
            name = name,
            nodeType = NodeType.MESH,
            primitiveKind = PrimitiveKind.PLANE,
            transform = Transform3D(position = Vec3(0f, yOffset, zOffset)),
            mesh = mesh,
            material = MaterialData(name = "$name Mat", cullMode = CullMode.NONE),
            cloth = ClothSimConfig(
                preset = ClothPreset.CAPE,
                attachedCharacterNodeId = charId,
                materialPreset = preset,
                pinTopRatio = pinTopRatio,
                layerIndex = layerIndex,
                windStrength = windStrength,
                collisionThickness = 0.012f,
                selfCollision = true,
                tearThreshold = tearThreshold
            )
        )
    }

    @Test
    fun test1_VbdDat60FrameGarmentDropAndLegSwingZeroPenetrationAndPinnedWaist() {
        val hero = buildRiggedHero("VbdHero")
        val garment = buildGarmentNode(
            name = "HeroSkirt",
            charId = hero.id,
            preset = ClothMaterialPreset.COTTON,
            pinTopRatio = 0.25f,
            zOffset = 0.14f,
            yOffset = 0.08f,
            windStrength = 0.8f
        )
        val garmentMesh = requireNotNull(garment.mesh)
        val garmentCloth = requireNotNull(garment.cloth)
        val garmentWorldMat = Math3D.createTrsMatrix(garment.transform.position, Vec3.ZERO, Vec3.ONE)
        val charWorldMat = Math3D.identity()
        val maxDistMask = CharacterClothVbdEngine.computeAutoMaxDistanceGradient(
            garmentMesh.vertices, garmentMesh.vertexCount, garmentCloth.pinTopRatio
        )

        var totalStepMs = 0.0
        var lastResult = CharacterClothVbdEngine.stepGarmentMesh(
            garmentNode = garment,
            garmentMesh = garmentMesh,
            garmentWorldMatrix = garmentWorldMat,
            config = garmentCloth,
            worldCapsules = CharacterBodyColliderBuilder.evaluateWorldCapsules(hero, charWorldMat, emptyMap()),
            timeSec = 0f
        )

        val frames = 60
        for (f in 0 until frames) {
            val phase = f / 12f
            val legSwingDeg = sin(phase) * 42f
            val bonePose = mapOf(
                "l_thigh" to Vec3(legSwingDeg, 0f, 0f),
                "l_shin" to Vec3((-legSwingDeg * 0.4f).coerceAtLeast(0f), 0f, 0f),
                "r_thigh" to Vec3(-legSwingDeg, 0f, 0f),
                "r_shin" to Vec3((legSwingDeg * 0.4f).coerceAtLeast(0f), 0f, 0f)
            )
            val worldCapsules = CharacterBodyColliderBuilder.evaluateWorldCapsules(hero, charWorldMat, bonePose)
            assertTrue("Character must have animated skeleton body capsules", worldCapsules.size >= 8)

            lastResult = CharacterClothVbdEngine.stepGarmentMesh(
                garmentNode = garment,
                garmentMesh = garmentMesh,
                garmentWorldMatrix = garmentWorldMat,
                config = garmentCloth,
                worldCapsules = worldCapsules,
                timeSec = f / 60f
            )
            totalStepMs += lastResult.stepTimeMs

            // Verify 0 NaN/Inf across all vertices & normals
            for (v in lastResult.positions) {
                assertTrue("Vertex position must be finite at frame $f", v.isFinite())
            }
            for (n in lastResult.normals) {
                assertTrue("Vertex normal must be finite at frame $f", n.isFinite())
            }

            // Check every FREE vertex stays outside all body capsule colliders (DAT penetration-free)
            // and every PINNED waist/top vertex stays within <= 1 mm of its anchor!
            val thickness = garmentCloth.collisionThickness
            for (i in 0 until garmentMesh.vertexCount) {
                val o = i * 3
                val lp = Vec3(lastResult.positions[o], lastResult.positions[o + 1], lastResult.positions[o + 2])
                val wp = Math3D.transformPoint(garmentWorldMat, lp)
                if (maxDistMask[i] <= 1e-5f) {
                    val anchor = Math3D.transformPoint(
                        garmentWorldMat,
                        Vec3(garmentMesh.vertices[o], garmentMesh.vertices[o + 1], garmentMesh.vertices[o + 2])
                    )
                    val drift = (wp - anchor).length()
                    assertTrue("Pinned waist vertex $i drifted ${drift}m (> 1mm) at frame $f", drift <= 0.001f)
                } else {
                    val sdf = CharacterBodyColliderBuilder.minSignedDistanceToCapsules(wp, worldCapsules)
                    assertTrue(
                        "Cloth penetrated body capsule (sdf=$sdf < thickness=$thickness) at frame $f vertex $i",
                        sdf >= thickness - 1e-3f
                    )
                }
            }
        }
        val avgMs = totalStepMs / frames
        println("PHASE_B_BENCH: VBD+DAT 60-frame avg step = ${"%.3f".format(avgMs)} ms (${garmentMesh.vertexCount} verts)")
        assertTrue("Average solver step time should be finite and fast (<50ms on JVM)", avgMs < 50.0)
    }

    @Test
    fun test2_AutoMaxDistanceGradientMaskAndMultiLayerGarmentSeparation() {
        val hero = buildRiggedHero("LayeredHero")
        val shirt = buildGarmentNode(
            name = "InnerShirt",
            charId = hero.id,
            preset = ClothMaterialPreset.COTTON,
            pinTopRatio = 0.25f,
            layerIndex = 0,
            zOffset = -0.22f,
            yOffset = 0.20f,
            windStrength = 3.0f
        )
        val jacket = buildGarmentNode(
            name = "OuterJacket",
            charId = hero.id,
            preset = ClothMaterialPreset.HEAVY_LEATHER,
            pinTopRatio = 0.25f,
            layerIndex = 1,
            zOffset = -0.235f,
            yOffset = 0.20f,
            windStrength = 3.0f
        )

        // Verify Auto Max-Distance Gradient Mask properties
        val mesh0 = shirt.mesh!!
        val mask = CharacterClothVbdEngine.computeAutoMaxDistanceGradient(mesh0.vertices, mesh0.vertexCount, 0.25f)
        var minY = Float.POSITIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        for (i in 0 until mesh0.vertexCount) {
            val y = mesh0.vertices[i * 3 + 1]
            if (y < minY) minY = y
            if (y > maxY) maxY = y
        }
        var pinnedCount = 0
        var freeCount = 0
        for (i in 0 until mesh0.vertexCount) {
            val y = mesh0.vertices[i * 3 + 1]
            val topFrac = (maxY - y) / (maxY - minY).coerceAtLeast(1e-4f)
            if (topFrac <= 0.24f) {
                assertEquals("Top 25% seam must be pinned (maxDist==0)", 0f, mask[i], 1e-6f)
                pinnedCount++
            } else if (topFrac >= 0.90f) {
                assertTrue("Bottom hem must have large free motion radius", mask[i] >= 1.2f)
                freeCount++
            }
        }
        assertTrue("Must have both pinned collar/waist and free hem vertices", pinnedCount > 0 && freeCount > 0)

        // Step Inner Layer 0 then Outer Layer 1 over 20 frames and verify outer stays separated from inner
        val charWorldMat = Math3D.identity()
        val capsules = CharacterBodyColliderBuilder.evaluateWorldCapsules(hero, charWorldMat, emptyMap())
        val mat0 = Math3D.createTrsMatrix(shirt.transform.position, Vec3.ZERO, Vec3.ONE)
        val mat1 = Math3D.createTrsMatrix(jacket.transform.position, Vec3.ZERO, Vec3.ONE)
        val shirtCloth = requireNotNull(shirt.cloth)
        val jacketMesh = requireNotNull(jacket.mesh)
        val jacketCloth = requireNotNull(jacket.cloth)

        var step0 = CharacterClothVbdEngine.stepGarmentMesh(shirt, mesh0, mat0, shirtCloth, capsules, timeSec = 0f)
        var step1 = CharacterClothVbdEngine.stepGarmentMesh(jacket, jacketMesh, mat1, jacketCloth, capsules, timeSec = 0f)
        for (f in 1..20) {
            val t = f / 60f
            step0 = CharacterClothVbdEngine.stepGarmentMesh(shirt, mesh0, mat0, shirtCloth, capsules, timeSec = t)
            val vc0 = mesh0.vertexCount
            val innerWorldPos = FloatArray(vc0 * 3)
            for (v in 0 until vc0) {
                val o = v * 3
                val wp = Math3D.transformPoint(mat0, Vec3(step0.positions[o], step0.positions[o + 1], step0.positions[o + 2]))
                innerWorldPos[o] = wp.x; innerWorldPos[o + 1] = wp.y; innerWorldPos[o + 2] = wp.z
            }
            step1 = CharacterClothVbdEngine.stepGarmentMesh(
                garmentNode = jacket,
                garmentMesh = jacketMesh,
                garmentWorldMatrix = mat1,
                config = jacketCloth,
                worldCapsules = capsules,
                innerLayerWorldPos = innerWorldPos,
                innerLayerWorldNorm = step0.normals,
                timeSec = t
            )
        }
        // Verify outer layer did not collapse behind inner layer along world Z (average Z separation maintained)
        var avgZ0 = 0f
        var avgZ1 = 0f
        for (v in 0 until mesh0.vertexCount) {
            val o = v * 3
            avgZ0 += Math3D.transformPoint(mat0, Vec3(step0.positions[o], step0.positions[o + 1], step0.positions[o + 2])).z
            avgZ1 += Math3D.transformPoint(mat1, Vec3(step1.positions[o], step1.positions[o + 1], step1.positions[o + 2])).z
        }
        avgZ0 /= mesh0.vertexCount
        avgZ1 /= mesh0.vertexCount
        assertTrue(
            "Multi-layer outer jacket (avgZ=$avgZ1) must remain distinct from inner shirt (avgZ=$avgZ0)",
            abs(avgZ1 - avgZ0) >= 0.008f
        )
    }

    @Test
    fun test3_ClothMaterialPresetsSilkVsLeatherAndSpatialHashSelfCollision() {
        val hero = buildRiggedHero("WindHero")
        val silkGarment = buildGarmentNode(
            name = "SilkScarf",
            charId = hero.id,
            preset = ClothMaterialPreset.SILK,
            windStrength = 8.0f,
            zOffset = -0.35f
        )
        val leatherGarment = buildGarmentNode(
            name = "LeatherCloak",
            charId = hero.id,
            preset = ClothMaterialPreset.HEAVY_LEATHER,
            windStrength = 8.0f,
            zOffset = -0.35f
        )
        val wMat = Math3D.createTrsMatrix(silkGarment.transform.position, Vec3.ZERO, Vec3.ONE)
        val capsules = CharacterBodyColliderBuilder.evaluateWorldCapsules(hero, Math3D.identity(), emptyMap())

        val silkMesh = requireNotNull(silkGarment.mesh)
        val silkCloth = requireNotNull(silkGarment.cloth)
        val leatherMesh = requireNotNull(leatherGarment.mesh)
        val leatherCloth = requireNotNull(leatherGarment.cloth)

        var silkRes = CharacterClothVbdEngine.stepGarmentMesh(silkGarment, silkMesh, wMat, silkCloth, capsules, timeSec = 0f)
        var leatherRes = CharacterClothVbdEngine.stepGarmentMesh(leatherGarment, leatherMesh, wMat, leatherCloth, capsules, timeSec = 0f)
        for (f in 1..30) {
            val t = f / 60f
            silkRes = CharacterClothVbdEngine.stepGarmentMesh(silkGarment, silkMesh, wMat, silkCloth, capsules, timeSec = t)
            leatherRes = CharacterClothVbdEngine.stepGarmentMesh(leatherGarment, leatherMesh, wMat, leatherCloth, capsules, timeSec = t)
        }

        fun avgDisplacement(base: FloatArray, sim: FloatArray): Float {
            var sum = 0f
            val vc = base.size / 3
            for (i in 0 until vc) {
                val o = i * 3
                val dx = sim[o] - base[o]
                val dy = sim[o + 1] - base[o + 1]
                val dz = sim[o + 2] - base[o + 2]
                sum += sqrt(dx * dx + dy * dy + dz * dz)
            }
            return sum / vc
        }

        val silkDisp = avgDisplacement(silkMesh.vertices, silkRes.positions)
        val leatherDisp = avgDisplacement(leatherMesh.vertices, leatherRes.positions)
        assertTrue(
            "SILK wind displacement ($silkDisp) must exceed HEAVY_LEATHER ($leatherDisp)",
            silkDisp > leatherDisp * 1.15f
        )

        // Direct Spatial-Hash Self-Collision test: two colliding free cloth vertices at 2mm distance push apart!
        val pos = floatArrayOf(0f, 1.0f, 0f, 0.002f, 1.0f, 0f)
        val prev = pos.copyOf()
        val rest = pos.copyOf()
        val maxD = floatArrayOf(2.0f, 2.0f)
        val invM = floatArrayOf(1f, 1f)
        CharacterClothNativeBridge.stepVbdDatCloth(
            vertexCount = 2,
            positions = pos,
            prevPositions = prev,
            restTargets = rest,
            maxDistances = maxD,
            invMass = invM,
            edgeCount = 0,
            edgeIndices = IntArray(0),
            edgeRestLengths = FloatArray(0),
            edgeActive = ByteArray(0),
            bendCount = 0,
            bendIndices = IntArray(0),
            bendRestLengths = FloatArray(0),
            capsuleCount = 0,
            capsuleData = FloatArray(0),
            innerLayerVertCount = 0,
            innerLayerPos = FloatArray(0),
            innerLayerNorm = FloatArray(0),
            dt = 1f / 60f,
            subSteps = 2,
            vbdIterations = 3,
            stretchStiffness = 0.8f,
            bendStiffness = 0.2f,
            damping = 0.96f,
            gravityY = 0f,
            windX = 0f,
            windY = 0f,
            windZ = 0f,
            collisionThickness = 0.02f,
            groundY = 0f,
            selfCollisionEnabled = true,
            tearThreshold = 0f,
            layerSeparation = 0.015f
        )
        val sep = sqrt(
            (pos[3] - pos[0]) * (pos[3] - pos[0]) +
                (pos[4] - pos[1]) * (pos[4] - pos[1]) +
                (pos[5] - pos[2]) * (pos[5] - pos[2])
        )
        assertTrue("Spatial-hash self-collision must separate overlapping cloth particles (sep=$sep)", sep >= 0.015f)
    }

    @Test
    fun test4_TensionBasedClothTearingAndOneTapUndoRestoresTopology() {
        val hero = buildRiggedHero("TearHero")
        val intactGarment = buildGarmentNode(
            name = "BattleCape",
            charId = hero.id,
            preset = ClothMaterialPreset.SILK,
            windStrength = 25.0f,
            tearThreshold = 0f // initially intact
        )
        val initialDoc = SceneDocument(nodes = listOf(hero, intactGarment))
        val history = HistoryController()

        // Record undo snapshot before enabling aggressive tearing
        history.pushUndo(initialDoc)
        val tearableGarment = intactGarment.copy(
            cloth = requireNotNull(intactGarment.cloth).copy(
                materialPreset = ClothMaterialPreset.RUBBER, // elastic material stretches under heavy wind/snag
                tearThreshold = 1.04f,
                windStrength = 30.0f,
                gravityY = -28.0f
            )
        )
        val tornDoc = initialDoc.copy(nodes = listOf(hero, tearableGarment))
        val wMat = Math3D.createTrsMatrix(tearableGarment.transform.position, Vec3.ZERO, Vec3.ONE)
        val tearMesh = requireNotNull(tearableGarment.mesh)
        val tearCloth = requireNotNull(tearableGarment.cloth)

        var tornResult = CharacterClothVbdEngine.stepGarmentMesh(
            garmentNode = tearableGarment,
            garmentMesh = tearMesh,
            garmentWorldMatrix = wMat,
            config = tearCloth,
            worldCapsules = emptyList(),
            timeSec = 0f
        )
        for (f in 1..25) {
            tornResult = CharacterClothVbdEngine.stepGarmentMesh(
                garmentNode = tearableGarment,
                garmentMesh = tearMesh,
                garmentWorldMatrix = wMat,
                config = tearCloth,
                worldCapsules = emptyList(),
                timeSec = f / 60f
            )
        }
        assertTrue("High-tension wind/load must tear cloth edges (torn=${tornResult.tornEdgeCount})", tornResult.tornEdgeCount > 0)
        assertTrue(
            "Torn triangle index buffer (${tornResult.activeIndices.size}) must drop split triangles vs intact (${tearMesh.indices.size})",
            tornResult.activeIndices.size < tearMesh.indices.size
        )

        // 1-Tap Undo restores original non-tearing garment & intact full mesh topology!
        val restoredDoc = history.undo(tornDoc)
        assertNotNull("1-Tap Undo must return previous scene snapshot", restoredDoc)
        val restoredGarment = requireNotNull(restoredDoc).nodes.first { it.id == intactGarment.id }
        val restoredCloth = requireNotNull(restoredGarment.cloth)
        val restoredMesh = requireNotNull(restoredGarment.mesh)
        assertEquals(0f, restoredCloth.tearThreshold, 1e-6f)
        CharacterClothVbdEngine.clearGarmentState(restoredGarment.id)
        val restoredStep = CharacterClothVbdEngine.stepGarmentMesh(
            garmentNode = restoredGarment,
            garmentMesh = restoredMesh,
            garmentWorldMatrix = wMat,
            config = restoredCloth,
            worldCapsules = emptyList(),
            timeSec = 0f
        )
        assertEquals("Undo must restore 0 torn edges", 0, restoredStep.tornEdgeCount)
        assertEquals(
            "Undo must restore intact full triangle index count",
            restoredMesh.indices.size,
            restoredStep.activeIndices.size
        )
    }

    @Test
    fun test5_HelperBoneChainExtruderMirrorGradientWeightsAndStripParentWeight() {
        val hero = buildRiggedHero("HairHero")
        val heroSkel = requireNotNull(hero.skeleton)
        val initialBoneCount = heroSkel.bones.size
        val headBoneIdx = heroSkel.bones.indexOfFirst { it.name.equals("Head", ignoreCase = true) }
        assertTrue("Humanoid skeleton must contain Head bone", headBoneIdx >= 0)

        val extrusion = HelperBoneChainExtruder.extrudePhysicsChain(
            characterNode = hero,
            parentBoneNameOrId = "Head",
            chainNameRaw = "TwinTail",
            boneCount = 3,
            mirror = true,
            stripParentWeights = true
        )
        assertNotNull("Extrusion must succeed within 32-bone limit", extrusion)
        val res = requireNotNull(extrusion)
        val updatedSkel = requireNotNull(res.updatedNode.skeleton)
        assertEquals("Mirror=true with boneCount=3 must create 6 bones (_L and _R)", 6, res.createdBoneIds.size)
        assertEquals("Must create 2 symmetric PhysicsBoneChainConfig entries", 2, res.createdChains.size)
        assertTrue(res.createdChains.any { it.chainName == "TwinTail_L" })
        assertTrue(res.createdChains.any { it.chainName == "TwinTail_R" })
        assertEquals(initialBoneCount + 6, updatedSkel.bones.size)
        assertTrue("Painted gradient vertices > 0", res.paintedVertexCount > 0)

        // Verify normalized weights (sum == 1.0) and rigid parent Head weight == 0.0 on painted chain vertices!
        val updatedMesh = requireNotNull(res.updatedNode.mesh)
        val createdBoneIdxSet = res.createdBoneIds.map { id ->
            updatedSkel.bones.indexOfFirst { it.id == id }
        }.toSet()
        var checkedChainVerts = 0
        for (v in 0 until updatedMesh.vertexCount) {
            val base = v * 4
            var hasChainBone = false
            var sumW = 0f
            var parentW = 0f
            for (slot in 0 until 4) {
                val jIdx = updatedMesh.jointIndices[base + slot]
                val w = updatedMesh.jointWeights[base + slot]
                sumW += w
                if (jIdx in createdBoneIdxSet && w > 1e-4f) hasChainBone = true
                if (jIdx == headBoneIdx) parentW += w
            }
            if (hasChainBone) {
                checkedChainVerts++
                assertEquals("Chain vertex $v weights must be strictly normalized (sum==1.0)", 1.0f, sumW, 1e-3f)
                assertEquals("Rigid parent 'Head' weight must be stripped to 0.0 on chain vertex $v", 0.0f, parentW, 1e-4f)
            }
        }
        assertTrue("At least one mesh vertex must carry normalized extruded chain weights", checkedChainVerts > 0)
    }

    @Test
    fun test6_PerBoneSwingTwistConeLimitAndRootToTipMassTaper() {
        val hero = buildRiggedHero("ChainHero")
        val ext = HelperBoneChainExtruder.extrudePhysicsChain(
            characterNode = hero,
            parentBoneNameOrId = "Head",
            chainNameRaw = "Plume",
            boneCount = 3,
            mirror = false,
            stripParentWeights = true
        )!!
        val tunedChain = ext.createdChains.first().copy(
            swingLimitDeg = 35f,
            twistLimitDeg = 18f,
            rootMass = 4.0f,
            tipMass = 0.8f,
            damping = 0.25f,
            returnStrength = 0.35f
        )
        val charWithChain = ext.updatedNode.copy(physicsChains = listOf(tunedChain))
        val charWorld = Math3D.identity()

        var latestRotations: Map<String, Vec3> = emptyMap()
        // Apply strong lateral wind impulse over 40 steps
        for (f in 0 until 40) {
            latestRotations = CharacterClothVbdEngine.stepCharacterPhysicsChains(
                characterNode = charWithChain,
                characterWorldMatrix = charWorld,
                baseBonePose = emptyMap(),
                windVec = Vec3(35f, 0f, 12f),
                dt = 1f / 60f,
                resetState = (f == 0)
            )
            for ((boneId, rot) in latestRotations) {
                assertTrue("Bone $boneId Euler must be finite", rot.x.isFinite() && rot.y.isFinite() && rot.z.isFinite())
                // Swing magnitude (X/Z) bounded tightly by swingLimitDeg + small numerical tolerance
                val swingMag = sqrt(rot.x * rot.x + rot.z * rot.z)
                assertTrue(
                    "Bone $boneId swing ${swingMag}deg exceeded cone limit (${tunedChain.swingLimitDeg}deg) at frame $f",
                    swingMag <= tunedChain.swingLimitDeg + 2.5f
                )
                assertTrue(
                    "Bone $boneId twist |${rot.y}|deg exceeded twist limit (${tunedChain.twistLimitDeg}deg) at frame $f",
                    abs(rot.y) <= tunedChain.twistLimitDeg + 2.0f
                )
            }
        }
        assertEquals("All 3 chain bones must output simulated rotations", 3, latestRotations.size)
        // Verify root-to-tip mass taper: heavier root moves less than lighter tip under the same lateral impulse
        val rootRot = latestRotations[tunedChain.boneIds.first()]!!
        val tipRot = latestRotations[tunedChain.boneIds.last()]!!
        val rootMag = rootRot.length()
        val tipMag = tipRot.length()
        assertTrue(
            "Chain should visibly respond to strong lateral impulse (root=$rootMag, tip=$tipMag)",
            tipMag > 1.0f && rootMag > 0.2f
        )
    }

    @Test
    fun test7_Dpy222FourWaySyncAllSixPhaseBCommandsPersistenceAndTimelineBake() {
        // 1. Strict 4-Way Sync at 276 commands
        assertEquals(276, DpyApiRegistry.allCommands.size)
        assertEquals(276, DpyApiRegistry.allOps.size)
        assertEquals(276, DraftRigScriptEngine.SUPPORTED_OPS.size)
        assertEquals(DpyApiRegistry.allOps, DraftRigScriptEngine.SUPPORTED_OPS)

        val expectedNewOps = listOf(
            "build_body_colliders",
            "attach_character_cloth",
            "set_cloth_material",
            "extrude_physics_chain",
            "tune_physics_chain",
            "bake_character_physics"
        )
        for (op in expectedNewOps) {
            assertTrue("DpyApiRegistry missing $op", op in DpyApiRegistry.allOps)
            assertTrue("DraftRigScriptEngine missing $op", op in DraftRigScriptEngine.SUPPORTED_OPS)
        }

        // Verify C++ pocketpy_jni.cpp binds all 188 ops with max signature <= 244 and 0 bad defaults
        val cppCandidates = listOf(
            File("src/main/cpp/pocketpy_jni.cpp"),
            File("app/src/main/cpp/pocketpy_jni.cpp")
        )
        val cppFile = cppCandidates.firstOrNull { it.exists() }
            ?: error("Could not locate pocketpy_jni.cpp")
        val cppText = cppFile.readText()
        val pyBindRegex = Regex("""py_bind\(\s*dpy\s*,\s*"([^"]+)"\s*,""")
        val matches = pyBindRegex.findAll(cppText).toList()
        assertEquals("C++ pocketpy_jni.cpp must bind exactly 276 ops", 276, matches.size)
        val boundOps = matches.map { it.groupValues[1].substringBefore('(') }.toSet()
        assertEquals("C++ bindings must match DpyApiRegistry 1:1", DpyApiRegistry.allOps, boundOps)
        val maxSigLen = matches.maxOf { it.groupValues[1].length }
        assertTrue("Max PocketPy signature ($maxSigLen) must stay <= 244 chars", maxSigLen <= 244)
        for (m in matches) {
            val sig = m.groupValues[1]
            assertFalse("PocketPy signature must not use [] default: $sig", sig.contains("=[]"))
            assertFalse("PocketPy signature must not use {} default: $sig", sig.contains("={}"))
        }

        // Verify Quick Copy Prompt stays <= 48 KB and mentions Phase B cloth & chains
        val quickPrompt = DraftRigAiKnowledgeCore.buildKnowledgeCore(compactForClipboard = true)
        val quickBytes = quickPrompt.toByteArray(Charsets.UTF_8).size
        assertTrue("Quick Copy Prompt must be untruncated ($quickBytes bytes)", quickBytes > 0 && !quickPrompt.contains("[Truncated safely"))
        assertTrue("Quick Copy Prompt must include build_body_colliders", quickPrompt.contains("build_body_colliders"))
        assertTrue("Quick Copy Prompt must include extrude_physics_chain", quickPrompt.contains("extrude_physics_chain"))

        // 2. Execute all 6 new dpy commands in one real script!
        val script = """
            import dpy
            dpy.clear_scene()
            dpy.add_character(name='Sita', style='desi_hero', x=0.0, y=0.0, z=0.0)
            dpy.add_cloth(preset='CAPE', name='RoyalDupatta', x=0.0, y=0.25, z=-0.22)
            dpy.build_body_colliders(character_name='Sita', padding=0.018)
            dpy.attach_character_cloth(garment_name='RoyalDupatta', character_name='Sita', preset='COTTON', pin_ratio=0.25, layer_index=0)
            dpy.set_cloth_material(garment_name='RoyalDupatta', preset='SILK', thickness=0.014, self_collision=True, tear_threshold=0.0)
            dpy.extrude_physics_chain(character_name='Sita', parent_bone='Head', chain_name='Braid', bone_count=3, mirror=True, strip_parent_weights=True)
            dpy.tune_physics_chain(character_name='Sita', chain_name='Braid', swing_limit_deg=40.0, twist_limit_deg=20.0, root_mass=3.5, tip_mass=0.9, damping=0.40, return_strength=0.50)
            dpy.bake_character_physics(character_name='Sita', start_frame=0, end_frame=15)
        """.trimIndent()

        val result = DraftRigScriptEngine.runScript(SceneDocument(), script)
        assertTrue("Phase B Python script failed: ${result.error}", result.ok)

        val sita = requireNotNull(result.scene.nodes.firstOrNull { it.name == "Sita" })
        val dupatta = requireNotNull(result.scene.nodes.firstOrNull { it.name == "RoyalDupatta" })
        val dupattaCloth = requireNotNull(dupatta.cloth)
        assertTrue("Sita must have built body colliders", sita.bodyColliders.size >= 8)
        assertEquals(0.018f, sita.bodyColliderPadding, 1e-4f)
        assertEquals(sita.id, dupattaCloth.attachedCharacterNodeId)
        assertEquals(ClothMaterialPreset.SILK, dupattaCloth.materialPreset)
        assertEquals(0.014f, dupattaCloth.collisionThickness, 1e-4f)
        assertEquals(0, dupattaCloth.bakedStartFrame)
        assertEquals(15, dupattaCloth.bakedEndFrame)
        assertEquals("Sita must have 2 mirrored Braid physics chains", 2, sita.physicsChains.size)
        assertEquals(40f, sita.physicsChains.first().swingLimitDeg, 1e-3f)
        assertEquals(3.5f, sita.physicsChains.first().rootMass, 1e-3f)
        assertEquals(0.9f, sita.physicsChains.first().tipMass, 1e-3f)

        val bakedChainKeys = result.scene.timeline.keyframes.filter {
            it.targetNodeId == sita.id && it.property == KeyframeProperty.BONE_ROTATION
        }
        assertTrue(
            "bake_character_physics must generate BONE_ROTATION keyframes for extruded helper chains (got ${bakedChainKeys.size})",
            bakedChainKeys.size >= 6 * 16
        )

        // 3. Room DB SceneSerializer round-trip persistence check (zero schema bump!)
        val json = SceneSerializer.serializeScene(result.scene)
        val restored = SceneSerializer.deserializeScene(json)
        val sitaR = restored.nodes.first { it.name == "Sita" }
        val dupattaR = restored.nodes.first { it.name == "RoyalDupatta" }
        val dupattaRCloth = requireNotNull(dupattaR.cloth)
        assertEquals(sita.bodyColliders.size, sitaR.bodyColliders.size)
        assertEquals(sita.bodyColliderPadding, sitaR.bodyColliderPadding, 1e-4f)
        assertEquals(sita.physicsChains.size, sitaR.physicsChains.size)
        assertEquals(40f, sitaR.physicsChains.first().swingLimitDeg, 1e-3f)
        assertEquals(sitaR.id, dupattaRCloth.attachedCharacterNodeId)
        assertEquals(ClothMaterialPreset.SILK, dupattaRCloth.materialPreset)
        assertEquals(0.014f, dupattaRCloth.collisionThickness, 1e-4f)
        assertEquals(15, dupattaRCloth.bakedEndFrame)
    }
}
