package com.example.engine.scripting

import com.example.engine.io.ModularSubSkillsBuilder
import com.example.engine.mesh.ManifoldBoolMode
import com.example.engine.mesh.NativeMeshUvProBridge
import com.example.engine.model.MeshData
import com.example.engine.model.NodeType
import com.example.engine.model.PrimitiveKind
import com.example.engine.model.PrimitiveMeshFactory
import com.example.engine.model.SceneDocument
import com.example.engine.model.SceneNode
import com.example.engine.model.Transform3D
import com.example.engine.model.Vec3
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * Phase 6B Test Suite — Pro C++17 Mesh & UV Engine (`meshoptimizer` + `xatlas` + `manifold`):
 * - Strict 4-Way Python `dpy` Sync (276/276 ops, new py_bind <= 180 chars, all <= 244, 0 mutable defaults, 0 dup ops)
 * - End-to-end execution of `optimize_mesh_pro`, `unwrap_uv_xatlas`, `boolean_manifold` (UNION, DIFFERENCE, INTERSECTION, delete_cutter)
 * - Zero NaN / finite normals & UVs / valid triangle index bounds
 * - Bounds & empty-mesh validation guards
 * - AI Prompts (untruncated), 10 Modular Sub-Skills, 3 Tier-3 reference blueprints
 * - CMakeLists.txt & ProGuard keep invariants
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase6BMeshUvProTest {

    private fun resolveProjectFile(relative: String): File {
        val candidates = listOf(File(relative), File("..", relative), File("../..", relative))
        return candidates.firstOrNull { it.exists() }
            ?: error("Could not locate $relative from ${File(".").absolutePath}")
    }

    private fun assertValidMesh(mesh: MeshData, label: String) {
        assertTrue("$label must have >= 3 verts (was ${mesh.vertexCount})", mesh.vertexCount >= 3)
        assertTrue("$label must have >= 1 tri (was ${mesh.triangleCount})", mesh.triangleCount >= 1)
        assertEquals("$label indices must be multiple of 3", 0, mesh.indices.size % 3)
        for (i in mesh.vertices.indices) {
            assertTrue("$label non-finite vertex at $i", mesh.vertices[i].isFinite())
        }
        for (i in mesh.normals.indices) {
            assertTrue("$label non-finite normal at $i", mesh.normals[i].isFinite())
        }
        for (i in mesh.uvs.indices) {
            assertTrue("$label non-finite uv at $i", mesh.uvs[i].isFinite())
        }
        val vc = mesh.vertexCount
        for (i in mesh.indices.indices) {
            assertTrue("$label index out of range: ${mesh.indices[i]} vs $vc", mesh.indices[i] in 0 until vc)
        }
    }

    @Test
    fun verifyStrictFourWaySyncAt276() {
        assertEquals(276, DpyApiRegistry.allCommands.size)
        assertEquals(276, DpyApiRegistry.allOps.size)
        assertEquals(276, DraftRigScriptEngine.SUPPORTED_OPS.size)
        assertEquals(DpyApiRegistry.allOps, DraftRigScriptEngine.SUPPORTED_OPS)

        val cppText = resolveProjectFile("app/src/main/cpp/pocketpy_jni.cpp").readText()
        val regex = Regex("""py_bind\(\s*dpy\s*,\s*"([^"]+)"\s*,""")
        val matches = regex.findAll(cppText).toList()
        assertEquals("C++ pocketpy_jni.cpp must bind exactly 276 ops", 276, matches.size)

        val phase6BOps = setOf("optimize_mesh_pro", "unwrap_uv_xatlas", "boolean_manifold")
        val boundOps = mutableSetOf<String>()
        var maxAllLen = 0
        var maxNewLen = 0
        for (m in matches) {
            val sig = m.groupValues[1]
            val op = sig.substringBefore('(').trim()
            assertTrue("Duplicate C++ op '$op'", boundOps.add(op))
            assertFalse("Mutable list/dict default in '$sig'", Regex("""=\s*(\[|\{)""").containsMatchIn(sig))
            if (sig.length > maxAllLen) maxAllLen = sig.length
            if (op in phase6BOps && sig.length > maxNewLen) maxNewLen = sig.length
        }
        assertEquals(DpyApiRegistry.allOps, boundOps)
        assertTrue("Max new py_bind sig must be <= 180 chars (was $maxNewLen)", maxNewLen <= 180)
        assertTrue("Max all py_bind sig must be <= 244 chars (was $maxAllLen)", maxAllLen <= 244)

        val bridgeText = resolveProjectFile("app/src/main/java/com/example/engine/scripting/NativePythonBridge.kt").readText()
        for (op in phase6BOps) {
            assertTrue("NativePythonBridge missing branch for '$op'", bridgeText.contains("\"$op\" ->"))
            assertTrue("C++ kCommonOps missing '$op'", cppText.contains("\"$op\""))
        }
    }

    @Test
    fun verifyOptimizeMeshProAndUnwrapUvXatlas() {
        val sphere = PrimitiveMeshFactory.createPrimitive(PrimitiveKind.SPHERE)
        val baseScene = SceneDocument(
            projectName = "Phase6BOptUv",
            nodes = listOf(
                SceneNode(
                    name = "HeroSphere",
                    nodeType = NodeType.MESH,
                    transform = Transform3D(position = Vec3.ZERO, rotation = Vec3.ZERO, scale = Vec3.ONE),
                    mesh = sphere
                )
            )
        )

        val optRes = DraftRigScriptEngine.applyCommands(
            baseScene,
            listOf(
                ScriptCommand(
                    "optimize_mesh_pro",
                    JSONObject()
                        .put("name", "HeroSphere")
                        .put("target_tris", (sphere.triangleCount / 2).coerceAtLeast(16))
                        .put("target_error", 0.05)
                        .put("cache_optimize", true)
                        .put("overdraw_optimize", true)
                        .put("weld_eps", 0.0001)
                )
            )
        )
        assertTrue("optimize_mesh_pro failed: ${optRes.error}", optRes.ok)
        val optMesh = optRes.scene.nodes.first().mesh
        assertNotNull(optMesh)
        assertValidMesh(optMesh!!, "optimize_mesh_pro")
        assertTrue(optRes.logs.any { it.contains("OPTIMIZE_MESH_PRO[HeroSphere]") })

        val uvRes = DraftRigScriptEngine.applyCommands(
            optRes.scene,
            listOf(
                ScriptCommand(
                    "unwrap_uv_xatlas",
                    JSONObject()
                        .put("name", "HeroSphere")
                        .put("resolution", 512)
                        .put("padding", 4)
                        .put("max_chart_area", 0.0)
                        .put("normal_seam_weight", 4.0)
                )
            )
        )
        assertTrue("unwrap_uv_xatlas failed: ${uvRes.error}", uvRes.ok)
        val uvNode = uvRes.scene.nodes.first()
        assertNotNull(uvNode.mesh)
        assertValidMesh(uvNode.mesh!!, "unwrap_uv_xatlas")
        assertNotNull(uvNode.uvPackStats)
        assertTrue("chartCount must be >= 1", uvNode.uvPackStats!!.chartCount >= 1)
        assertTrue(uvRes.logs.any { it.contains("UNWRAP_UV_XATLAS[HeroSphere]") })
    }

    @Test
    fun verifyBooleanManifoldModesAndDeleteCutter() {
        val baseScene = SceneDocument(
            projectName = "Phase6BBoolean",
            nodes = listOf(
                SceneNode(
                    name = "Block",
                    nodeType = NodeType.MESH,
                    transform = Transform3D(position = Vec3.ZERO, rotation = Vec3.ZERO, scale = Vec3.ONE),
                    mesh = PrimitiveMeshFactory.createPrimitive(PrimitiveKind.CUBE)
                ),
                SceneNode(
                    name = "Cutter",
                    nodeType = NodeType.MESH,
                    transform = Transform3D(position = Vec3(0.35f, 0.25f, 0.0f), rotation = Vec3.ZERO, scale = Vec3(0.7f, 0.7f, 0.7f)),
                    mesh = PrimitiveMeshFactory.createPrimitive(PrimitiveKind.CUBE)
                )
            )
        )

        for (mode in listOf("UNION", "DIFFERENCE", "INTERSECTION")) {
            val res = DraftRigScriptEngine.applyCommands(
                baseScene,
                listOf(
                    ScriptCommand(
                        "boolean_manifold",
                        JSONObject()
                            .put("target_name", "Block")
                            .put("cutter_name", "Cutter")
                            .put("mode", mode)
                            .put("delete_cutter", false)
                    )
                )
            )
            assertTrue("boolean_manifold($mode) failed: ${res.error}", res.ok)
            assertEquals("Cutter must remain when delete_cutter=false", 2, res.scene.nodes.size)
            val resultMesh = res.scene.nodes.first { it.name == "Block" }.mesh
            assertNotNull(resultMesh)
            assertValidMesh(resultMesh!!, "boolean_manifold_$mode")
        }

        val delRes = DraftRigScriptEngine.applyCommands(
            baseScene,
            listOf(
                ScriptCommand(
                    "boolean_manifold",
                    JSONObject()
                        .put("target_name", "Block")
                        .put("cutter_name", "Cutter")
                        .put("mode", "DIFFERENCE")
                        .put("delete_cutter", true)
                )
            )
        )
        assertTrue(delRes.ok)
        assertEquals("Cutter must be deleted when delete_cutter=true", 1, delRes.scene.nodes.size)
        assertEquals("Block", delRes.scene.nodes.first().name)

        // Self-boolean guard
        val selfRes = DraftRigScriptEngine.applyCommands(
            baseScene,
            listOf(
                ScriptCommand(
                    "boolean_manifold",
                    JSONObject()
                        .put("target_name", "Block")
                        .put("cutter_name", "Block")
                        .put("mode", "DIFFERENCE")
                        .put("delete_cutter", true)
                )
            )
        )
        assertTrue(selfRes.ok)
        assertEquals(2, selfRes.scene.nodes.size)
        assertTrue(selfRes.logs.any { it.contains("cannot be the same node") })
    }

    @Test
    fun verifyEmptyMeshGuards() {
        val empty = MeshData(FloatArray(0), FloatArray(0), FloatArray(0), IntArray(0))
        assertFalse(NativeMeshUvProBridge.optimizeMeshPro(empty).ok)
        assertFalse(NativeMeshUvProBridge.unwrapUvXatlas(empty).ok)
        val n1 = SceneNode(name = "A", nodeType = NodeType.MESH, mesh = empty)
        val n2 = SceneNode(name = "B", nodeType = NodeType.MESH, mesh = empty)
        assertFalse(NativeMeshUvProBridge.booleanManifold(n1, n2, ManifoldBoolMode.UNION).ok)
    }

    @Test
    fun verifyPromptsSkillsCmakeAndProguard() {
        val prompt = DraftRigAiKnowledgeCore.buildKnowledgeCore(emptyList(), compactForClipboard = true, includePromptFooter = true)
        assertTrue(prompt.contains("count=\"276\""))
        assertTrue(prompt.contains("optimize_mesh_pro"))
        assertTrue(prompt.contains("unwrap_uv_xatlas"))
        assertTrue(prompt.contains("boolean_manifold"))
        assertTrue(prompt.contains("48 total, 276 APIs"))

        val skills = ModularSubSkillsBuilder.buildAll()
        assertEquals(10, skills.size)
        assertEquals(3, ModularSubSkillsBuilder.buildAllReferences().size)
        val modeling = skills.first { it.zipPath.contains("draftrig-modeling-recipes") }
        val matUv = skills.first { it.zipPath.contains("draftrig-materials-uv") }
        val optQa = skills.first { it.zipPath.contains("draftrig-optimization-qa") }
        assertTrue(modeling.markdown.contains("boolean_manifold"))
        assertTrue(matUv.markdown.contains("unwrap_uv_xatlas"))
        assertTrue(optQa.markdown.contains("optimize_mesh_pro"))
        assertTrue(optQa.markdown.contains("unwrap_uv_xatlas"))

        val cmake = resolveProjectFile("app/src/main/cpp/CMakeLists.txt").readText()
        assertTrue(cmake.contains("meshoptimizer"))
        assertTrue(cmake.contains("xatlas"))
        assertTrue(cmake.contains("manifold"))
        assertTrue(cmake.contains("mesh_uv_pro_engine.cpp"))
        assertTrue(cmake.contains("-O3"))
        assertTrue(cmake.contains("-Werror"))

        val proguard = resolveProjectFile("app/proguard-rules.pro").readText()
        assertTrue(proguard.contains("com.example.engine.mesh.NativeMeshUvProBridge"))
    }
}
