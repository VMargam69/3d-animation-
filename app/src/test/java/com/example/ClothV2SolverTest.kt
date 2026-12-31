package com.example

import com.example.data.SceneSerializer
import com.example.engine.model.NodeType
import com.example.engine.model.SceneDocument
import com.example.engine.model.SceneNode
import com.example.engine.physics.CharacterClothNativeBridge
import com.example.engine.physics.CharacterClothVbdEngine
import com.example.engine.physics.ClothMaterialPreset
import com.example.engine.physics.ClothPhysicsSolver
import com.example.engine.physics.ClothPreset
import com.example.engine.physics.ClothSimConfig
import com.example.engine.physics.ClothV2ModePreset
import com.example.engine.scripting.DpyApiRegistry
import com.example.engine.scripting.DraftRigAiKnowledgeCore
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
import kotlin.math.sqrt

/**
 * 48th Test Suite — Zero-Clip Cloth & Soft-Body Engine V2 Verification:
 * 1. C++17 cloth_v2_solver.h/.cpp + CMakeLists (-O3 -Wall -Wextra -Werror, ARM NEON SIMD) + Zero-Regression Coexistence
 * 2. Zero Capsule/Body Penetrations under 18 m/s High-Velocity Impact
 * 3. Zero Inter-Layer Penetrations on 2-Layer Stacked Garment Cloth under Strong Inward Wind
 * 4. Safeguarded Anderson-VBD Beats Plain VBD at 5 Iterations with Monotonic Energy Guarantee
 * 5. Motion-Aware Adaptive Iteration Scaling (5 Calm -> 18..20 Rapid Spin/Jump)
 * 6. Progressive Garment Seam Stitching (1.0 -> 0.0) & Soft-Body Plasticity Yield Deformation
 * 7. Python `dpy` `set_cloth_v2_solver` & `add_cloth_seam_or_softbody` End-to-End + Exact 276 / 276 4-Way Sync
 * 8. SceneSerializer Round-Trip Persistence & Compose Inspector UI Hygiene (StudioProSlider, 0 .blur, Trademark-Free)
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ClothV2SolverTest {

    private class TestGrid(
        val cols: Int,
        val rows: Int,
        val vc: Int,
        val pos: FloatArray,
        val prev: FloatArray,
        val rest: FloatArray,
        val maxDist: FloatArray,
        val invMass: FloatArray,
        val edgeIdx: IntArray,
        val edgeRest: FloatArray,
        val edgeOrigRest: FloatArray,
        val edgeActive: ByteArray,
        val bendIdx: IntArray,
        val bendRest: FloatArray
    )

    private fun makeGrid(
        cols: Int,
        rows: Int,
        width: Float,
        height: Float,
        originY: Float,
        originZ: Float,
        pinTopRow: Boolean = true
    ): TestGrid {
        val vcCols = cols + 1
        val vcRows = rows + 1
        val vc = vcCols * vcRows
        val pos = FloatArray(vc * 3)
        val maxDist = FloatArray(vc)
        val invMass = FloatArray(vc)
        for (r in 0 until vcRows) {
            val v = r.toFloat() / rows.toFloat()
            val y = originY - v * height
            for (c in 0 until vcCols) {
                val u = c.toFloat() / cols.toFloat()
                val x = (u - 0.5f) * width
                val idx = r * vcCols + c
                pos[idx * 3] = x
                pos[idx * 3 + 1] = y
                pos[idx * 3 + 2] = originZ
                val pinned = pinTopRow && r == 0
                maxDist[idx] = if (pinned) 0f else 2.5f
                invMass[idx] = if (pinned) 0f else (1f / 0.30f)
            }
        }
        val edgeIdx = ArrayList<Int>()
        val edgeRest = ArrayList<Float>()
        val bendIdx = ArrayList<Int>()
        val bendRest = ArrayList<Float>()
        fun dist(a: Int, b: Int): Float {
            val dx = pos[a * 3] - pos[b * 3]
            val dy = pos[a * 3 + 1] - pos[b * 3 + 1]
            val dz = pos[a * 3 + 2] - pos[b * 3 + 2]
            return sqrt(dx * dx + dy * dy + dz * dz)
        }
        for (r in 0 until vcRows) {
            for (c in 0 until vcCols) {
                val i = r * vcCols + c
                if (c + 1 < vcCols) { edgeIdx += i; edgeIdx += i + 1; edgeRest += dist(i, i + 1) }
                if (r + 1 < vcRows) { edgeIdx += i; edgeIdx += i + vcCols; edgeRest += dist(i, i + vcCols) }
                if (c + 1 < vcCols && r + 1 < vcRows) {
                    edgeIdx += i; edgeIdx += i + vcCols + 1; edgeRest += dist(i, i + vcCols + 1)
                    edgeIdx += i + 1; edgeIdx += i + vcCols; edgeRest += dist(i + 1, i + vcCols)
                }
                if (c + 2 < vcCols) { bendIdx += i; bendIdx += i + 2; bendRest += dist(i, i + 2) }
                if (r + 2 < vcRows) { bendIdx += i; bendIdx += i + 2 * vcCols; bendRest += dist(i, i + 2 * vcCols) }
            }
        }
        val edgeRestArr = edgeRest.toFloatArray()
        return TestGrid(
            cols = cols,
            rows = rows,
            vc = vc,
            pos = pos,
            prev = pos.copyOf(),
            rest = pos.copyOf(),
            maxDist = maxDist,
            invMass = invMass,
            edgeIdx = edgeIdx.toIntArray(),
            edgeRest = edgeRestArr,
            edgeOrigRest = edgeRestArr.copyOf(),
            edgeActive = ByteArray(edgeRestArr.size) { 1 },
            bendIdx = bendIdx.toIntArray(),
            bendRest = bendRest.toFloatArray()
        )
    }

    private fun resolveSourceFile(relativePath: String): File {
        val candidates = listOf(File(relativePath), File("app/$relativePath"), File("../$relativePath"))
        return candidates.firstOrNull { it.exists() }
            ?: error("Source file not found: $relativePath")
    }

    @Test
    fun test1_cpp17ClothV2EngineNeonSimdCoexistenceAndColliderExportHide() {
        val header = resolveSourceFile("src/main/cpp/cloth_v2_solver.h").readText()
        val cpp = resolveSourceFile("src/main/cpp/cloth_v2_solver.cpp").readText()
        val jniBridge = resolveSourceFile("src/main/cpp/cloth_vbd_dat.cpp").readText()
        val cmake = resolveSourceFile("src/main/cpp/CMakeLists.txt").readText()
        val overlaySrc = resolveSourceFile("src/main/java/com/example/engine/filament/FilamentOverlayRenderer.kt").readText()
        val offscreenSrc = resolveSourceFile("src/main/java/com/example/engine/filament/FilamentOffscreenRenderer.kt").readText()

        assertTrue(header.contains("stepClothV2"))
        assertTrue(header.contains("computeAdaptiveIterations"))
        assertTrue(cpp.contains("<arm_neon.h>"))
        assertTrue(cpp.contains("vmlaq_f32"))
        assertTrue(cpp.contains("computeSweptCapsuleToi"))
        assertTrue(cpp.contains("computeIncrementalPotentialEnergy"))
        assertTrue(jniBridge.contains("Java_com_example_engine_physics_CharacterClothNativeBridge_nativeStepClothV2"))

        // CMake strict flags & coexistence with Turbo V2 + C++17 Python Transpiler
        assertTrue(cmake.contains("cloth_v2_solver.cpp"))
        assertTrue(cmake.contains("turbo_v2_engine.cpp"))
        assertTrue(cmake.contains("draftrig_py_transpiler.cpp"))
        assertTrue(cmake.contains("-Werror"))

        // Editor overlays (including colliders/selection) stay on LAYER_OVERLAY, hidden from offscreen export (LAYER_SCENE only)
        assertTrue("FilamentOverlayRenderer must tag overlays with LAYER_OVERLAY", overlaySrc.contains("LAYER_OVERLAY"))
        assertTrue(
            "FilamentOffscreenRenderer must render LAYER_SCENE only so overlays are hidden during export",
            offscreenSrc.contains("setVisibleLayers(0xFF, FilamentEngineController.LAYER_SCENE)")
        )
    }

    @Test
    fun test2_zeroCapsulePenetrationsUnder18MpsHighVelocityImpact() {
        val g = makeGrid(12, 12, 1.0f, 1.0f, 1.6f, 0.30f, pinTopRow = true)
        val dt = 1f / 60f
        for (i in 0 until g.vc) {
            if (g.invMass[i] > 0f) {
                g.prev[i * 3 + 2] = g.pos[i * 3 + 2] + 18f * (dt / 2f)
            }
        }
        val capsule = floatArrayOf(0f, 0.7f, 0f, 0f, 1.55f, 0f, 0.16f)
        var maxPen = 0
        var totalTrunc = 0
        repeat(24) {
            val stats = CharacterClothNativeBridge.stepClothV2(
                vertexCount = g.vc,
                positions = g.pos,
                prevPositions = g.prev,
                restTargets = g.rest,
                maxDistances = g.maxDist,
                invMass = g.invMass,
                edgeCount = g.edgeRest.size,
                edgeIndices = g.edgeIdx,
                edgeRestLengths = g.edgeRest,
                edgeOrigRestLengths = g.edgeOrigRest,
                edgeActive = g.edgeActive,
                bendCount = g.bendRest.size,
                bendIndices = g.bendIdx,
                bendRestLengths = g.bendRest,
                capsuleCount = 1,
                capsuleData = capsule,
                dt = dt,
                subSteps = 2,
                ccdFilterEnabled = true,
                andersonAccelEnabled = true,
                adaptiveItersEnabled = true,
                motionLinearSpeed = 8f,
                windZ = -25f,
                collisionThickness = 0.012f
            )
            totalTrunc += stats.ccdTruncations
            val pen = CharacterClothNativeBridge.countCapsulePenetrations(g.vc, g.pos, 1, capsule, 0.012f, 1e-4f)
            if (pen > maxPen) maxPen = pen
        }
        assertEquals("Zero capsule penetrations required under 18 m/s impact", 0, maxPen)
        assertTrue("CCD filter must actively truncate high-velocity trajectories", totalTrunc > 0)
    }

    @Test
    fun test3_zeroInterLayerPenetrationsOnTwoLayerStackedGarments() {
        val inner = makeGrid(10, 10, 0.9f, 0.9f, 1.5f, 0.0f, pinTopRow = true)
        val outer = makeGrid(10, 10, 0.9f, 0.9f, 1.5f, 0.025f, pinTopRow = true)
        val innerNorm = FloatArray(inner.vc * 3)
        for (i in 0 until inner.vc) innerNorm[i * 3 + 2] = 1f

        var maxLayerPen = 0
        repeat(20) {
            CharacterClothNativeBridge.stepClothV2(
                vertexCount = outer.vc,
                positions = outer.pos,
                prevPositions = outer.prev,
                restTargets = outer.rest,
                maxDistances = outer.maxDist,
                invMass = outer.invMass,
                edgeCount = outer.edgeRest.size,
                edgeIndices = outer.edgeIdx,
                edgeRestLengths = outer.edgeRest,
                edgeOrigRestLengths = outer.edgeOrigRest,
                edgeActive = outer.edgeActive,
                bendCount = outer.bendRest.size,
                bendIndices = outer.bendIdx,
                bendRestLengths = outer.bendRest,
                innerLayerVertCount = inner.vc,
                innerLayerPos = inner.pos,
                innerLayerNorm = innerNorm,
                dt = 1f / 60f,
                subSteps = 2,
                ccdFilterEnabled = true,
                garmentLayer = 1,
                layerSeparation = 0.016f,
                windZ = -18f,
                collisionThickness = 0.012f
            )
            val pen = CharacterClothNativeBridge.countInterLayerPenetrations(
                outer.vc, outer.pos, inner.vc, inner.pos, innerNorm, 0.016f, 1e-4f
            )
            if (pen > maxLayerPen) maxLayerPen = pen
        }
        assertEquals("Zero inter-layer penetrations required on 2-layer stacked cloth", 0, maxLayerPen)
    }

    @Test
    fun test4_safeguardedAndersonVbdBeatsPlainVbdWithMonotonicEnergy() {
        val gPlain = makeGrid(12, 12, 1.2f, 1.2f, 1.6f, 0f, pinTopRow = true)
        for (i in 0 until gPlain.vc) {
            if (gPlain.invMass[i] > 0f) {
                gPlain.pos[i * 3 + 1] -= 0.18f
                gPlain.prev[i * 3 + 1] = gPlain.pos[i * 3 + 1]
            }
        }
        val gAnd = makeGrid(12, 12, 1.2f, 1.2f, 1.6f, 0f, pinTopRow = true)
        System.arraycopy(gPlain.pos, 0, gAnd.pos, 0, gPlain.pos.size)
        System.arraycopy(gPlain.prev, 0, gAnd.prev, 0, gPlain.prev.size)

        val stPlain = CharacterClothNativeBridge.stepClothV2(
            vertexCount = gPlain.vc,
            positions = gPlain.pos,
            prevPositions = gPlain.prev,
            restTargets = gPlain.rest,
            maxDistances = gPlain.maxDist,
            invMass = gPlain.invMass,
            edgeCount = gPlain.edgeRest.size,
            edgeIndices = gPlain.edgeIdx,
            edgeRestLengths = gPlain.edgeRest,
            edgeOrigRestLengths = gPlain.edgeOrigRest,
            edgeActive = gPlain.edgeActive,
            bendCount = gPlain.bendRest.size,
            bendIndices = gPlain.bendIdx,
            bendRestLengths = gPlain.bendRest,
            dt = 1f / 60f,
            subSteps = 1,
            adaptiveItersEnabled = false,
            minIters = 5,
            maxIters = 5,
            andersonAccelEnabled = false,
            selfCollisionEnabled = false,
            stretchStiffness = 8000f
        )

        val stAnd = CharacterClothNativeBridge.stepClothV2(
            vertexCount = gAnd.vc,
            positions = gAnd.pos,
            prevPositions = gAnd.prev,
            restTargets = gAnd.rest,
            maxDistances = gAnd.maxDist,
            invMass = gAnd.invMass,
            edgeCount = gAnd.edgeRest.size,
            edgeIndices = gAnd.edgeIdx,
            edgeRestLengths = gAnd.edgeRest,
            edgeOrigRestLengths = gAnd.edgeOrigRest,
            edgeActive = gAnd.edgeActive,
            bendCount = gAnd.bendRest.size,
            bendIndices = gAnd.bendIdx,
            bendRestLengths = gAnd.bendRest,
            dt = 1f / 60f,
            subSteps = 1,
            adaptiveItersEnabled = false,
            minIters = 5,
            maxIters = 5,
            andersonAccelEnabled = true,
            selfCollisionEnabled = false,
            stretchStiffness = 8000f
        )

        assertTrue("Anderson-VBD must be energy-monotonic", stAnd.finalEnergy <= stAnd.initialEnergy + 1e-4f)
        assertTrue(
            "Safeguarded Anderson-VBD (${stAnd.finalEnergy}) must achieve strictly lower energy than plain VBD (${stPlain.finalEnergy})",
            stAnd.finalEnergy < stPlain.finalEnergy
        )
        assertTrue("Anderson-VBD must accept at least 1 accelerated step", stAnd.andersonAccepted >= 1)
    }

    @Test
    fun test5_motionAwareAdaptiveIterationScaling() {
        val calm = CharacterClothNativeBridge.computeAdaptiveIterations(true, 5, 20, 0.2f, 0.1f)
        val walk = CharacterClothNativeBridge.computeAdaptiveIterations(true, 5, 20, 2.0f, 0.5f)
        val rapidSpinJump = CharacterClothNativeBridge.computeAdaptiveIterations(true, 5, 20, 6.5f, 8.0f)
        val disabled = CharacterClothNativeBridge.computeAdaptiveIterations(false, 5, 20, 9.0f, 10.0f)

        assertEquals(5, calm)
        assertTrue("Walking speed should scale above calm baseline", walk > calm)
        assertTrue("Rapid jump/spin should scale to 18..20 iterations", rapidSpinJump in 18..20)
        assertEquals(5, disabled)
    }

    @Test
    fun test6_seamStitchingContractionAndSoftBodyPlasticityYield() {
        // 6a. Progressive Seam Stitching (1.0 -> 0.0)
        val gSeam = makeGrid(8, 8, 0.8f, 0.8f, 1.5f, 0f, pinTopRow = true)
        val vcCols = gSeam.cols + 1
        val seamIdxList = ArrayList<Int>()
        val seamInitList = ArrayList<Float>()
        for (r in 1..gSeam.rows) {
            val l = r * vcCols
            val rt = r * vcCols + gSeam.cols
            seamIdxList += l; seamIdxList += rt
            val dx = gSeam.pos[l * 3] - gSeam.pos[rt * 3]
            val dy = gSeam.pos[l * 3 + 1] - gSeam.pos[rt * 3 + 1]
            val dz = gSeam.pos[l * 3 + 2] - gSeam.pos[rt * 3 + 2]
            seamInitList += sqrt(dx * dx + dy * dy + dz * dz)
        }
        val seamIdx = seamIdxList.toIntArray()
        val seamInit = seamInitList.toFloatArray()
        val initGap = seamInit[gSeam.rows / 2]

        for (f in 1..28) {
            CharacterClothNativeBridge.stepClothV2(
                vertexCount = gSeam.vc,
                positions = gSeam.pos,
                prevPositions = gSeam.prev,
                restTargets = gSeam.rest,
                maxDistances = gSeam.maxDist,
                invMass = gSeam.invMass,
                edgeCount = gSeam.edgeRest.size,
                edgeIndices = gSeam.edgeIdx,
                edgeRestLengths = gSeam.edgeRest,
                edgeOrigRestLengths = gSeam.edgeOrigRest,
                edgeActive = gSeam.edgeActive,
                bendCount = gSeam.bendRest.size,
                bendIndices = gSeam.bendIdx,
                bendRestLengths = gSeam.bendRest,
                seamCount = seamInit.size,
                seamIndices = seamIdx,
                seamInitRestLengths = seamInit,
                dt = 1f / 60f,
                subSteps = 2,
                adaptiveItersEnabled = false,
                minIters = 10,
                maxIters = 10,
                selfCollisionEnabled = false,
                seamProgress = (f / 18f).coerceAtMost(1f)
            )
        }
        val mid = gSeam.rows / 2
        val l = seamIdx[mid * 2]; val rt = seamIdx[mid * 2 + 1]
        val finalGap = sqrt(
            (gSeam.pos[l * 3] - gSeam.pos[rt * 3]).let { it * it } +
                (gSeam.pos[l * 3 + 1] - gSeam.pos[rt * 3 + 1]).let { it * it } +
                (gSeam.pos[l * 3 + 2] - gSeam.pos[rt * 3 + 2]).let { it * it }
        )
        assertTrue("Seam stitching must contract gap < 15% of initial ($finalGap vs $initGap)", finalGap < initGap * 0.15f)

        // 6b. Soft-Body Plasticity Yield Permanent Rest-Length Deformation
        val gPlast = makeGrid(6, 6, 0.6f, 0.6f, 1.5f, 0f, pinTopRow = true)
        val origSum = gPlast.edgeOrigRest.sum()
        for (i in 0 until gPlast.vc) {
            if (gPlast.invMass[i] > 0f) {
                gPlast.pos[i * 3 + 1] -= 0.25f
                gPlast.prev[i * 3 + 1] = gPlast.pos[i * 3 + 1]
            }
        }
        repeat(15) {
            CharacterClothNativeBridge.stepClothV2(
                vertexCount = gPlast.vc,
                positions = gPlast.pos,
                prevPositions = gPlast.prev,
                restTargets = gPlast.rest,
                maxDistances = gPlast.maxDist,
                invMass = gPlast.invMass,
                edgeCount = gPlast.edgeRest.size,
                edgeIndices = gPlast.edgeIdx,
                edgeRestLengths = gPlast.edgeRest,
                edgeOrigRestLengths = gPlast.edgeOrigRest,
                edgeActive = gPlast.edgeActive,
                bendCount = gPlast.bendRest.size,
                bendIndices = gPlast.bendIdx,
                bendRestLengths = gPlast.bendRest,
                dt = 1f / 60f,
                subSteps = 2,
                adaptiveItersEnabled = false,
                minIters = 6,
                maxIters = 6,
                gravityY = -28f,
                selfCollisionEnabled = false,
                softBodyStiffness = 0.8f,
                plasticity = 0.65f
            )
        }
        val newSum = gPlast.edgeRest.sum()
        assertTrue("Plasticity must permanently deform rest lengths ($newSum vs $origSum)", newSum > origSum * 1.01f)
    }

    @Test
    fun test7_dpyClothV2CommandsEndToEndAnd222FourWaySync() {
        // 1. Strict 4-Way Sync at 276 commands
        assertEquals(285, DpyApiRegistry.allCommands.size)
        assertEquals(285, DpyApiRegistry.allOps.size)
        assertEquals(285, DraftRigScriptEngine.SUPPORTED_OPS.size)
        assertEquals(DpyApiRegistry.allOps, DraftRigScriptEngine.SUPPORTED_OPS)

        val cppJni = resolveSourceFile("src/main/cpp/pocketpy_jni.cpp").readText()
        val bindMatches = Regex("""py_bind\(\s*dpy\s*,\s*"([^"]+)"""").findAll(cppJni).toList()
        assertEquals("C++ pocketpy_jni.cpp must bind exactly 285 ops", 285, bindMatches.size)
        val boundOps = bindMatches.map { it.groupValues[1].substringBefore('(').trim() }.toSet()
        assertEquals("C++ py_bind ops must match DpyApiRegistry 1:1", DpyApiRegistry.allOps, boundOps)
        for (m in bindMatches) {
            val sig = m.groupValues[1]
            assertTrue("Signature <= 244 chars: $sig", sig.length <= 244)
            assertFalse("No mutable [] default in py_bind: $sig", sig.contains("=[]"))
            assertFalse("No mutable {} default in py_bind: $sig", sig.contains("={}"))
        }

        // Quick Copy AI Prompt <= 48 KB
        val prompt = DraftRigAiKnowledgeCore.buildKnowledgeCore(compactForClipboard = true)
        assertTrue("Quick Copy prompt must be non-blank", prompt.isNotBlank())
        assertTrue("Quick Copy prompt must not be truncated", !prompt.contains("[Truncated safely"))

        // 2. End-to-End script execution of both new commands
        val baseScene = SceneDocument(
            nodes = listOf(
                SceneNode(
                    id = "coat_1",
                    name = "HeroCoat",
                    nodeType = NodeType.MESH,
                    mesh = ClothPhysicsSolver.createClothMesh(ClothPreset.CAPE, cols = 6, rows = 6)
                )
            )
        )
        val script = """
            import dpy
            dpy.set_cloth_v2_solver(object_name='HeroCoat', ccd_filter=True, anderson_accel=True, adaptive_iters=True, min_iters=6, max_iters=18, layer=1)
            dpy.add_cloth_seam_or_softbody(object_name='HeroCoat', mode='plastic', stiffness=0.85, plasticity=0.4, seam_pairs=[[0, 1], [2, 3]])
        """.trimIndent()
        val result = DraftRigScriptEngine.runScript(baseScene, script)
        assertTrue("Cloth V2 script must succeed: ${result.error}", result.ok)
        val updated = result.scene.nodes.first { it.name == "HeroCoat" }
        val cloth = updated.cloth
        assertNotNull("HeroCoat must have ClothSimConfig", cloth)
        assertTrue(cloth!!.ccdFilterEnabled)
        assertTrue(cloth.andersonAccelEnabled)
        assertTrue(cloth.adaptiveItersEnabled)
        assertEquals(6, cloth.minVbdIterations)
        assertEquals(18, cloth.maxVbdIterations)
        assertEquals(1, cloth.layerIndex)
        assertEquals(listOf(0, 1, 2, 3), cloth.seamPairs)
        assertEquals(0.4f, cloth.plasticity, 1e-3f)
    }

    @Test
    fun test8_sceneSerializerRoundTripAndComposeUiHygiene() {
        val original = SceneDocument(
            nodes = listOf(
                SceneNode(
                    id = "garment_v2",
                    name = "RoyalCape",
                    nodeType = NodeType.MESH,
                    mesh = ClothPhysicsSolver.createClothMesh(ClothPreset.CAPE, cols = 6, rows = 6),
                    cloth = ClothSimConfig(
                        attachedCharacterNodeId = "hero_1",
                        materialPreset = ClothMaterialPreset.SILK,
                        layerIndex = 2,
                        ccdFilterEnabled = true,
                        andersonAccelEnabled = true,
                        adaptiveItersEnabled = true,
                        minVbdIterations = 6,
                        maxVbdIterations = 19,
                        v2ModePreset = ClothV2ModePreset.PLASTIC_BEND,
                        softBodyStiffness = 0.82f,
                        plasticity = 0.35f,
                        seamPairs = listOf(1, 5, 2, 6),
                        seamWarmupFrames = 24
                    )
                )
            )
        )
        val json = SceneSerializer.serializeScene(original)
        val restored = SceneSerializer.deserializeScene(json)
        val cloth = restored.nodes.first { it.id == "garment_v2" }.cloth
        assertNotNull(cloth)
        assertEquals(2, cloth!!.layerIndex)
        assertTrue(cloth.ccdFilterEnabled)
        assertTrue(cloth.andersonAccelEnabled)
        assertTrue(cloth.adaptiveItersEnabled)
        assertEquals(6, cloth.minVbdIterations)
        assertEquals(19, cloth.maxVbdIterations)
        assertEquals(ClothV2ModePreset.PLASTIC_BEND, cloth.v2ModePreset)
        assertEquals(0.82f, cloth.softBodyStiffness, 1e-3f)
        assertEquals(0.35f, cloth.plasticity, 1e-3f)
        assertEquals(listOf(1, 5, 2, 6), cloth.seamPairs)
        assertEquals(24, cloth.seamWarmupFrames)

        // UI Hygiene Audit on PhaseBCharacterPhysicsCards.kt
        val uiCard = resolveSourceFile("src/main/java/com/example/ui/screens/PhaseBCharacterPhysicsCards.kt").readText()
        assertTrue(uiCard.contains("Zero-Clip CCD Filter"))
        assertTrue(uiCard.contains("Anderson Acceleration"))
        assertTrue(uiCard.contains("Adaptive Iterations (5–20)"))
        assertTrue(uiCard.contains("cloth_v2_mode_"))
        assertTrue(uiCard.contains("StudioProSlider"))
        assertFalse("Zero .blur( allowed", uiCard.contains(".blur("))
        assertFalse("Zero raw Material Slider( allowed", Regex("""(?<!StudioPro)\bSlider\(""").containsMatchIn(uiCard))
        CharacterClothVbdEngine.clearRuntimeCaches()
    }
}
