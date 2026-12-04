package com.example

import com.example.data.SceneSerializer
import com.example.engine.model.CharacterBuildSpec
import com.example.engine.model.CharacterMeshBuilder
import com.example.engine.model.CullMode
import com.example.engine.model.KeyframeProperty
import com.example.engine.model.MaterialData
import com.example.engine.model.NodeType
import com.example.engine.model.PhysicsBodyData
import com.example.engine.model.PhysicsBodyType
import com.example.engine.model.PrimitiveKind
import com.example.engine.model.PrimitiveMeshFactory
import com.example.engine.model.SceneDocument
import com.example.engine.model.SceneNode
import com.example.engine.model.TimelineState
import com.example.engine.model.Transform3D
import com.example.engine.model.Vec3
import com.example.engine.physics.ClothPhysicsSolver
import com.example.engine.physics.ClothPreset
import com.example.engine.physics.ClothSimConfig
import com.example.engine.physics.NativePhysicsBridge
import com.example.engine.physics.RigidBodyPhysicsEngine
import kotlin.math.abs
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Unit tests verifying:
 * 1. Rigid-body 3D physics baking (Position + Rotation keyframes & floor clamping).
 * 2. Articulated 11-bone humanoid Ragdoll baking (root Position + Bone Rotations, finite bounds).
 * 3. Verlet Cloth & Wind Solver mesh generation, pinned-edge locking, wind+gravity displacement,
 *    floor collision clamping (`y >= 0.02f`), and smooth unit-length normal recomputation.
 * 4. Backward-compatible cloth JSON serialization round-trip.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class JoltAndClothPhysicsTest {

    @Test
    fun rigidBodySimulateAndBakeProducesPositionAndRotationAndRespectsFloor() {
        val tumblingCube = SceneNode(
            id = "tumbling_cube",
            name = "Tumbling Cube",
            nodeType = NodeType.MESH,
            primitiveKind = PrimitiveKind.CUBE,
            mesh = PrimitiveMeshFactory.createCube(),
            transform = Transform3D(
                position = Vec3(0f, 3.6f, 0f),
                rotation = Vec3(18f, 0f, 12f)
            ),
            physics = PhysicsBodyData(
                enabled = true,
                bodyType = PhysicsBodyType.DYNAMIC,
                mass = 2.0f,
                bounciness = 0.55f,
                friction = 0.45f,
                gravityScale = 1.0f,
                initialVelocity = Vec3(2.2f, 0f, 1.4f)
            )
        )
        val staticObstacle = SceneNode(
            id = "static_pillar",
            name = "Static Pillar",
            nodeType = NodeType.MESH,
            primitiveKind = PrimitiveKind.CUBE,
            mesh = PrimitiveMeshFactory.createCube(),
            transform = Transform3D(position = Vec3(1.4f, 0.5f, 0.9f)),
            physics = PhysicsBodyData(enabled = true, bodyType = PhysicsBodyType.STATIC)
        )

        val scene = SceneDocument(
            nodes = listOf(tumblingCube, staticObstacle),
            timeline = TimelineState(fps = 30, totalFrames = 60)
        )

        val bake = RigidBodyPhysicsEngine.simulateAndBake(scene, startFrame = 0, endFrame = 60, keyframeStep = 2)
        assertTrue(bake.simulatedNodeIds.contains("tumbling_cube"))
        assertFalse(bake.simulatedNodeIds.contains("static_pillar"))

        val posKfs = bake.bakedKeyframes.filter { it.property == KeyframeProperty.POSITION }
        val rotKfs = bake.bakedKeyframes.filter { it.property == KeyframeProperty.ROTATION }

        assertTrue("Expected >= 30 POSITION keyframes, got ${posKfs.size}", posKfs.size >= 30)
        assertEquals("POSITION and ROTATION keyframe counts must match", posKfs.size, rotKfs.size)

        for (kf in posKfs) {
            assertTrue("Position X finite", kf.vec3Value.x.isFinite())
            assertTrue("Position Y finite", kf.vec3Value.y.isFinite())
            assertTrue("Position Z finite", kf.vec3Value.z.isFinite())
            assertTrue("Floor clamping violated: y=${kf.vec3Value.y}", kf.vec3Value.y >= 0f)
        }

        val startY = posKfs.first().vec3Value.y
        val minY = posKfs.minOf { it.vec3Value.y }
        assertTrue("Cube must drop significantly under gravity (start=$startY, min=$minY)", minY < startY - 2.0f)

        val firstRot = rotKfs.first().vec3Value
        var maxRotDelta = 0f
        for (kf in rotKfs) {
            assertTrue("Rotation X finite", kf.vec3Value.x.isFinite())
            assertTrue("Rotation Y finite", kf.vec3Value.y.isFinite())
            assertTrue("Rotation Z finite", kf.vec3Value.z.isFinite())
            assertTrue("Rotation X in [-180, 180]", kf.vec3Value.x in -180f..180f)
            assertTrue("Rotation Y in [-180, 180]", kf.vec3Value.y in -180f..180f)
            assertTrue("Rotation Z in [-180, 180]", kf.vec3Value.z in -180f..180f)
            val delta = abs(kf.vec3Value.x - firstRot.x) +
                abs(kf.vec3Value.y - firstRot.y) +
                abs(kf.vec3Value.z - firstRot.z)
            if (delta > maxRotDelta) maxRotDelta = delta
        }
        assertTrue("Expected dynamic tumble rotation change > 5 deg, got $maxRotDelta", maxRotDelta > 5f)
    }

    @Test
    fun ragdollSimulateAndBakeProducesValidRootAndBoneKeyframes() {
        val hero = CharacterMeshBuilder.buildRiggedCharacterNode(
            CharacterBuildSpec(name = "Ragdoll Hero", styleId = "char_desi_hero")
        )
        val scene = SceneDocument(
            nodes = listOf(hero),
            timeline = TimelineState(fps = 30, totalFrames = 60)
        )

        val bake = RigidBodyPhysicsEngine.simulateAndBakeRagdoll(
            scene = scene,
            targetNodeId = hero.id,
            impulse = Vec3(0.4f, 1.5f, -4.0f),
            startFrame = 0,
            endFrame = 60,
            keyframeStep = 2
        )

        assertEquals(setOf(hero.id), bake.simulatedNodeIds)

        val rootPosKfs = bake.bakedKeyframes.filter { it.property == KeyframeProperty.POSITION }
        val boneRotKfs = bake.bakedKeyframes.filter { it.property == KeyframeProperty.BONE_ROTATION }

        assertTrue("Expected >= 30 root POSITION keyframes", rootPosKfs.size >= 30)
        assertTrue("Expected bone rotation keyframes for all 11 bones", boneRotKfs.size >= rootPosKfs.size * 11)

        val animatedBoneIds = boneRotKfs.mapNotNull { it.targetBoneId }.toSet()
        for (expectedBone in NativePhysicsBridge.RAGDOLL_BONE_IDS) {
            assertTrue("Missing ragdoll bone keyframes for $expectedBone", expectedBone in animatedBoneIds)
        }

        for (kf in rootPosKfs) {
            assertTrue("Root pos X finite", kf.vec3Value.x.isFinite())
            assertTrue("Root pos Y finite", kf.vec3Value.y.isFinite())
            assertTrue("Root pos Z finite", kf.vec3Value.z.isFinite())
            assertTrue("Root pos Y in sane range", kf.vec3Value.y in -5f..10f)
        }
        val firstRoot = rootPosKfs.first().vec3Value
        val lastRoot = rootPosKfs.last().vec3Value
        val rootMoveDist = (lastRoot - firstRoot).length()
        assertTrue("Ragdoll root must displace under knockback + gravity (dist=$rootMoveDist)", rootMoveDist > 0.3f)

        var maxBoneAngle = 0f
        for (kf in boneRotKfs) {
            assertTrue("Bone rot X finite", kf.vec3Value.x.isFinite())
            assertTrue("Bone rot Y finite", kf.vec3Value.y.isFinite())
            assertTrue("Bone rot Z finite", kf.vec3Value.z.isFinite())
            assertTrue("Bone rot X in [-180, 180]", kf.vec3Value.x in -180f..180f)
            assertTrue("Bone rot Y in [-180, 180]", kf.vec3Value.y in -180f..180f)
            assertTrue("Bone rot Z in [-180, 180]", kf.vec3Value.z in -180f..180f)
            maxBoneAngle = maxOf(maxBoneAngle, abs(kf.vec3Value.x), abs(kf.vec3Value.y), abs(kf.vec3Value.z))
        }
        assertTrue("Ragdoll bones must articulate during fall (maxAngle=$maxBoneAngle)", maxBoneAngle > 15f)
    }

    @Test
    fun clothCreateMeshGeneratesValidIndexedTrianglesAndUvsForAllPresets() {
        val cols = 12
        val rows = 10
        val expectedVerts = (cols + 1) * (rows + 1)
        val expectedTris = cols * rows * 2

        for (preset in ClothPreset.entries) {
            val mesh = ClothPhysicsSolver.createClothMesh(
                preset = preset,
                cols = cols,
                rows = rows,
                width = 1.6f,
                height = 1.1f
            )
            assertEquals("Vertex count for $preset", expectedVerts, mesh.vertexCount)
            assertEquals("Triangle count for $preset", expectedTris, mesh.triangleCount)
            assertEquals("Normals size for $preset", expectedVerts * 3, mesh.normals.size)
            assertEquals("UVs size for $preset", expectedVerts * 2, mesh.uvs.size)

            for (idx in mesh.indices) {
                assertTrue("Index $idx out of bounds for $preset", idx in 0 until expectedVerts)
            }
            for (u in mesh.uvs) {
                assertTrue("UV finite and in [0, 1] for $preset", u.isFinite() && u in 0f..1f)
            }
            val pinned = ClothPhysicsSolver.getPinnedVertexIndices(preset, cols, rows)
            assertTrue("Pinned vertices must be non-empty for $preset", pinned.isNotEmpty())
            assertTrue("Must have free vertices for $preset", pinned.size < expectedVerts)
        }
    }

    @Test
    fun clothSimulationLocksPinnedVerticesDisplacesFreeClampsFloorAndNormalizesNormals() {
        val cols = 12
        val rows = 10

        for (preset in ClothPreset.entries) {
            val mesh = ClothPhysicsSolver.createClothMesh(
                preset = preset,
                cols = cols,
                rows = rows,
                width = 1.6f,
                height = 1.1f
            )
            val cfg = ClothSimConfig(
                preset = preset,
                windDirection = Vec3(1f, 0.1f, 0.25f),
                windStrength = 4.5f,
                gustFrequency = 2.2f,
                gravityY = -9.81f,
                damping = 0.985f,
                iterations = 4,
                cols = cols,
                rows = rows
            )

            val outPos = FloatArray(mesh.vertexCount * 3)
            val outNorm = FloatArray(mesh.vertexCount * 3)

            ClothPhysicsSolver.simulateClothVertexPositions(
                baseMesh = mesh,
                config = cfg,
                timeSec = 1.2f,
                outPositions = outPos,
                outNormals = outNorm
            )

            val pinned = ClothPhysicsSolver.getPinnedVertexIndices(preset, cols, rows)
            var maxFreeDisp = 0f

            for (i in 0 until mesh.vertexCount) {
                val v3 = i * 3
                val ox = outPos[v3]
                val oy = outPos[v3 + 1]
                val oz = outPos[v3 + 2]
                assertTrue("Position finite for $preset v=$i", ox.isFinite() && oy.isFinite() && oz.isFinite())

                val bx = mesh.vertices[v3]
                val by = mesh.vertices[v3 + 1]
                val bz = mesh.vertices[v3 + 2]

                if (i in pinned) {
                    assertEquals("Pinned X fixed for $preset v=$i", bx, ox, 1e-6f)
                    assertEquals("Pinned Y fixed for $preset v=$i", by, oy, 1e-6f)
                    assertEquals("Pinned Z fixed for $preset v=$i", bz, oz, 1e-6f)
                } else {
                    assertTrue(
                        "Free vertex must stay above floor (>= 0.02f) for $preset v=$i, got y=$oy",
                        oy >= ClothPhysicsSolver.FLOOR_CLAMP_Y - 1e-6f
                    )
                    val dx = ox - bx
                    val dy = oy - by
                    val dz = oz - bz
                    val disp = sqrt(dx * dx + dy * dy + dz * dz)
                    if (disp > maxFreeDisp) maxFreeDisp = disp
                }

                val nx = outNorm[v3]
                val ny = outNorm[v3 + 1]
                val nz = outNorm[v3 + 2]
                assertTrue("Normal finite for $preset v=$i", nx.isFinite() && ny.isFinite() && nz.isFinite())
                val nLen = sqrt(nx * nx + ny * ny + nz * nz)
                assertEquals("Normal must be unit length for $preset v=$i", 1f, nLen, 1e-3f)
            }

            assertTrue("Free vertices must displace under wind+gravity for $preset (maxDisp=$maxFreeDisp)", maxFreeDisp > 0.05f)
        }

        // Floor collision stress test: low curtain under heavy gravity clamps cleanly at y >= 0.02f
        val lowCurtain = ClothPhysicsSolver.createClothMesh(
            preset = ClothPreset.CURTAIN,
            cols = 8,
            rows = 8,
            width = 1.4f,
            height = 1.6f
        )
        // Shift base mesh down close to floor so free bottom hem drops onto floor
        val loweredVerts = lowCurtain.vertices.copyOf()
        for (i in 0 until lowCurtain.vertexCount) {
            loweredVerts[i * 3 + 1] = loweredVerts[i * 3 + 1] - 0.85f
        }
        val lowMesh = lowCurtain.copy(vertices = loweredVerts)
        val outPos = FloatArray(lowMesh.vertexCount * 3)
        val outNorm = FloatArray(lowMesh.vertexCount * 3)
        ClothPhysicsSolver.simulateClothVertexPositions(
            baseMesh = lowMesh,
            config = ClothSimConfig(
                preset = ClothPreset.CURTAIN,
                windStrength = 0.5f,
                gravityY = -22f,
                cols = 8,
                rows = 8
            ),
            timeSec = 1.0f,
            outPositions = outPos,
            outNormals = outNorm
        )
        val lowPinned = ClothPhysicsSolver.getPinnedVertexIndices(ClothPreset.CURTAIN, 8, 8)
        for (i in 0 until lowMesh.vertexCount) {
            if (i !in lowPinned) {
                assertTrue(
                    "Floor stress clamp failed at v=$i: y=${outPos[i * 3 + 1]}",
                    outPos[i * 3 + 1] >= ClothPhysicsSolver.FLOOR_CLAMP_Y - 1e-6f
                )
            }
        }
    }

    @Test
    fun clothConfigSerializesAndDeserializesWithoutBreakingLegacyNodes() {
        val clothNode = SceneNode(
            id = "dupatta_1",
            name = "Dupatta Cloth",
            nodeType = NodeType.MESH,
            primitiveKind = PrimitiveKind.PLANE,
            mesh = ClothPhysicsSolver.createClothMesh(ClothPreset.DUPATTA),
            material = MaterialData(name = "Silk", baseColor = 0xFFEC4899, cullMode = CullMode.NONE),
            cloth = ClothSimConfig(
                preset = ClothPreset.DUPATTA,
                windDirection = Vec3(0.8f, 0.2f, 0.4f),
                windStrength = 7.2f,
                gustFrequency = 3.1f
            )
        )
        val legacyCube = SceneNode(
            id = "legacy_cube",
            name = "Legacy Cube",
            nodeType = NodeType.MESH,
            primitiveKind = PrimitiveKind.CUBE,
            mesh = PrimitiveMeshFactory.createCube()
        )
        val doc = SceneDocument(projectName = "Cloth Test", nodes = listOf(clothNode, legacyCube))

        val json = SceneSerializer.serializeScene(doc)
        val restored = SceneSerializer.deserializeScene(json)

        val restoredCloth = restored.nodes.first { it.id == "dupatta_1" }
        val restoredCfg = restoredCloth.cloth
        assertNotNull(restoredCfg)
        assertEquals(ClothPreset.DUPATTA, restoredCfg!!.preset)
        assertEquals(7.2f, restoredCfg.windStrength, 1e-4f)
        assertEquals(3.1f, restoredCfg.gustFrequency, 1e-4f)

        val restoredLegacy = restored.nodes.first { it.id == "legacy_cube" }
        assertNull(restoredLegacy.cloth)
    }
}
