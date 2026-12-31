package com.example.engine.scripting

import com.example.engine.io.ModularSubSkillsBuilder
import com.example.engine.model.NodeType
import com.example.engine.model.PrimitiveKind
import com.example.engine.model.PrimitiveMeshFactory
import com.example.engine.model.SceneDocument
import com.example.engine.model.SceneNode
import com.example.engine.model.Transform3D
import com.example.engine.model.Vec3
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase9CLintContactAndContractsTest {

    private fun projectRoot(): File {
        val cwd = File(System.getProperty("user.dir") ?: ".")
        return if (File(cwd, "app/src/main").exists()) cwd else cwd.parentFile ?: cwd
    }

    private fun cubeNode(
        name: String,
        pos: Vec3,
        scale: Vec3 = Vec3(1f, 1f, 1f),
        parentId: String? = null
    ): SceneNode = SceneNode(
        name = name,
        nodeType = NodeType.MESH,
        primitiveKind = PrimitiveKind.CUBE,
        parentId = parentId,
        transform = Transform3D(position = pos, scale = scale),
        mesh = PrimitiveMeshFactory.createPrimitive(PrimitiveKind.CUBE)
    )

    @Test
    fun cleanGroundedSceneProducesZeroFindingsAndEmptyCritique() {
        val scene = SceneDocument(
            nodes = listOf(
                cubeNode("CrateA", Vec3(0f, 0.5f, 0f)),
                cubeNode("CrateB", Vec3(1.0f, 0.5f, 0f))
            )
        )
        val report = SceneCraftsmanshipLinter.lint(scene, LintProfile.STRICT)
        assertTrue("Clean grounded scene must have zero findings: ${report.findings}", report.findings.isEmpty())
        assertFalse(report.hasErrors)
        assertEquals("", report.critiqueText())
        assertEquals(1, report.connectedComponents)
    }

    @Test
    fun pairwiseContactGraphClassifiesAllFourKindsAndComponents() {
        val scene = SceneDocument(
            nodes = listOf(
                cubeNode("Anchor", Vec3(0f, 0.5f, 0f)),       // x: [-0.5, 0.5]
                cubeNode("Overlapper", Vec3(0.9f, 0.5f, 0f)),  // x: [0.4, 1.4] -> gap = -0.10 (INTERSECTING)
                cubeNode("Toucher", Vec3(0f, 0.5f, 1.0f)),     // z: [0.5, 1.5] -> gap = 0.00 (CONTACT)
                cubeNode("NearOne", Vec3(-1.03f, 0.5f, 0f)),   // x: [-1.53, -0.53] -> gap = 0.03 (NEAR_GAP)
                cubeNode("FarOne", Vec3(6.0f, 0.5f, 0f))       // disjoint -> gap = 4.60 (DISJOINT)
            )
        )

        val report = SceneCraftsmanshipLinter.lint(scene, LintProfile.VISUAL)
        val byPair = report.contacts.associateBy { setOf(it.partA, it.partB) }

        assertEquals(ContactKind.INTERSECTING, byPair[setOf("Anchor", "Overlapper")]?.kind)
        assertEquals(ContactKind.CONTACT, byPair[setOf("Anchor", "Toucher")]?.kind)
        assertEquals(ContactKind.NEAR_GAP, byPair[setOf("Anchor", "NearOne")]?.kind)
        assertNull("DISJOINT pairs should not clutter active contacts list", byPair[setOf("Anchor", "FarOne")])
        // Components: {Anchor, Overlapper, Toucher}, {NearOne}, {FarOne}
        assertEquals(3, report.connectedComponents)

        val farGap = SceneCraftsmanshipLinter.computeSignedAabbGap(
            Vec3(-0.5f, 0f, -0.5f), Vec3(0.5f, 1f, 0.5f),
            Vec3(2.5f, 0f, -0.5f), Vec3(3.5f, 1f, 0.5f)
        )
        assertEquals(2.0f, farGap, 0.001f)
        assertEquals(ContactKind.DISJOINT, SceneCraftsmanshipLinter.classifyContact(farGap))
    }

    @Test
    fun visualVsStrictProfileDifferentiationAndGroundedAssemblyProtection() {
        val scene = SceneDocument(
            nodes = listOf(
                // Grounded 3-part assembly sharing prefix "Rig_" — upper part must NOT trigger FLOATING_PART
                cubeNode("Rig_Base", Vec3(0f, 0.5f, 0f)),
                cubeNode("Rig_Mid", Vec3(0f, 1.5f, 0f)),
                cubeNode("Rig_Top", Vec3(0f, 3.0f, 0f)),
                // Truly floating isolated part
                cubeNode("LooseFloat", Vec3(4f, 1.8f, 0f)),
                // Moderate cross-assembly overlap (penetration = 0.03m: WARN in STRICT only, skipped in VISUAL)
                cubeNode("Alpha_Block", Vec3(-4f, 0.5f, 0f)),
                cubeNode("Beta_Block", Vec3(-3.03f, 0.5f, 0f))
            )
        )

        val visual = SceneCraftsmanshipLinter.lint(scene, LintProfile.VISUAL)
        val strict = SceneCraftsmanshipLinter.lint(scene, LintProfile.STRICT)

        assertTrue("Rig_Top must be protected by grounded assembly rule", visual.findings.none { it.target == "Rig_Top" })
        assertTrue("Rig_Top must be protected in STRICT mode too", strict.findings.none { it.target == "Rig_Top" })

        val vFloat = visual.findings.firstOrNull { it.code == "FLOATING_PART" && it.target == "LooseFloat" }
        val sFloat = strict.findings.firstOrNull { it.code == "FLOATING_PART" && it.target == "LooseFloat" }
        assertNotNull(vFloat)
        assertNotNull(sFloat)
        assertEquals("WARN", vFloat!!.severity)
        assertEquals("ERROR", sFloat!!.severity)
        assertFalse("VISUAL mode floating is WARN only", visual.hasErrors)
        assertTrue("STRICT mode floating is ERROR", strict.hasErrors)

        assertTrue(
            "0.03m overlap must stay below VISUAL 0.04m threshold",
            visual.findings.none { it.code == "UNINTENDED_INTERSECTION" }
        )
        val sOverlap = strict.findings.firstOrNull { it.code == "UNINTENDED_INTERSECTION" }
        assertNotNull("0.03m overlap must trigger STRICT 0.02m threshold", sOverlap)
        assertEquals("ERROR", sOverlap!!.severity)
    }

    @Test
    fun checkpointAndRollbackRestoreExactPriorSceneState() {
        val script = """
            import dpy
            dpy.box(1.0, 1.0, 1.0, name='Base', pos=(0.0, 0.5, 0.0))
            dpy.checkpoint('base')
            dpy.box(2.0, 2.0, 2.0, name='TempJunk', pos=(3.0, 2.0, 0.0))
            dpy.move(name='Base', x=9.0, y=5.0, z=0.0)
            dpy.rollback('base')
        """.trimIndent()

        val res = DraftRigScriptEngine.runScript(SceneDocument(), script)
        assertTrue("checkpoint/rollback script failed: ${res.error}", res.ok)
        val base = res.scene.nodes.firstOrNull { it.name == "Base" }
        assertNotNull("Base must remain after rollback", base)
        assertEquals(0.0f, base!!.transform.position.x, 0.01f)
        assertEquals(0.5f, base.transform.position.y, 0.01f)
        assertNull("TempJunk created after checkpoint must be removed by rollback", res.scene.nodes.firstOrNull { it.name == "TempJunk" })
        assertTrue(res.logs.any { it.contains("CHECKPOINT saved: base") })
        assertTrue(res.logs.any { it.contains("ROLLBACK restored: base") })
    }

    @Test
    fun assertGroundedPassesWhenFlushAndRollsBackWithDeltaWhenFloating() {
        val passScript = """
            import dpy
            p = dpy.box(1.0, 1.0, 1.0, name='GroundedBox', pos=(0.0, 0.5, 0.0))
            dpy.assert_grounded(p, tol=0.05)
        """.trimIndent()
        val passRes = DraftRigScriptEngine.runScript(SceneDocument(), passScript)
        assertTrue("Grounded box should pass assert_grounded: ${passRes.error}", passRes.ok)

        val failScript = """
            import dpy
            dpy.box(1.0, 1.0, 1.0, name='SafeBox', pos=(0.0, 0.5, 0.0))
            dpy.checkpoint('safe')
            bad = dpy.box(1.0, 1.0, 1.0, name='Floater', pos=(2.0, 2.0, 0.0))
            dpy.assert_grounded(bad, tol=0.05, rollback_tag='safe')
        """.trimIndent()
        val failRes = DraftRigScriptEngine.runScript(SceneDocument(), failScript)
        assertFalse("Floating box (min.y=1.5) must fail assert_grounded", failRes.ok)
        assertTrue("Error must report ASSERT_GROUNDED and delta: ${failRes.error}", failRes.error.contains("ASSERT_GROUNDED FAILED"))
        assertTrue("Error must report delta=1.50m: ${failRes.error}", failRes.error.contains("delta=1.50m"))
        assertNotNull("SafeBox must be preserved on rollback", failRes.scene.nodes.firstOrNull { it.name == "SafeBox" })
        assertNull("Floater must be discarded on rollback", failRes.scene.nodes.firstOrNull { it.name == "Floater" })
    }

    @Test
    fun assertClearancePassesAtMinGapAndRollsBackOnOverlap() {
        val passScript = """
            import dpy
            a = dpy.box(1.0, 1.0, 1.0, name='PartA', pos=(0.0, 0.5, 0.0))
            b = dpy.box(1.0, 1.0, 1.0, name='PartB', pos=(1.08, 0.5, 0.0))
            dpy.assert_clearance(a, b, min_gap=0.05)
        """.trimIndent()
        val passRes = DraftRigScriptEngine.runScript(SceneDocument(), passScript)
        assertTrue("0.08m gap must satisfy min_gap=0.05: ${passRes.error}", passRes.ok)

        val failScript = """
            import dpy
            a = dpy.box(1.0, 1.0, 1.0, name='PartA', pos=(0.0, 0.5, 0.0))
            dpy.checkpoint('clear_safe')
            b = dpy.box(1.0, 1.0, 1.0, name='PartB', pos=(0.8, 0.5, 0.0))
            dpy.assert_clearance(a, b, min_gap=0.05, rollback_tag='clear_safe')
        """.trimIndent()
        val failRes = DraftRigScriptEngine.runScript(SceneDocument(), failScript)
        assertFalse("Overlapping parts must fail assert_clearance", failRes.ok)
        assertTrue("Error must report ASSERT_CLEARANCE: ${failRes.error}", failRes.error.contains("ASSERT_CLEARANCE FAILED"))
        assertTrue("Error must include delta: ${failRes.error}", failRes.error.contains("delta="))
        assertNotNull(failRes.scene.nodes.firstOrNull { it.name == "PartA" })
        assertNull("Overlapping PartB must be rolled back", failRes.scene.nodes.firstOrNull { it.name == "PartB" })
    }

    @Test
    fun assertConnectedPassesForTouchingPartsAndRollsBackWhenDisconnected() {
        val passScript = """
            import dpy
            dpy.box(1.0, 1.0, 1.0, name='Body', pos=(0.0, 0.5, 0.0))
            dpy.box(1.0, 1.0, 1.0, name='Wing', pos=(1.0, 0.5, 0.0))
            dpy.assert_connected()
        """.trimIndent()
        val passRes = DraftRigScriptEngine.runScript(SceneDocument(), passScript)
        assertTrue("Touching parts must pass assert_connected: ${passRes.error}", passRes.ok)

        val failScript = """
            import dpy
            dpy.box(1.0, 1.0, 1.0, name='Body', pos=(0.0, 0.5, 0.0))
            dpy.checkpoint('conn_safe')
            dpy.box(1.0, 1.0, 1.0, name='Stray', pos=(5.0, 2.0, 0.0))
            dpy.assert_connected(rollback_tag='conn_safe')
        """.trimIndent()
        val failRes = DraftRigScriptEngine.runScript(SceneDocument(), failScript)
        assertFalse("Disconnected stray part must fail assert_connected", failRes.ok)
        assertTrue("Error must mention ASSERT_CONNECTED and component count: ${failRes.error}", failRes.error.contains("ASSERT_CONNECTED FAILED") && failRes.error.contains("2 disconnected components"))
        assertNotNull(failRes.scene.nodes.firstOrNull { it.name == "Body" })
        assertNull("Stray part must be removed on rollback", failRes.scene.nodes.firstOrNull { it.name == "Stray" })
    }

    @Test
    fun guardrailsDpy280SyncHelpersKnowledgeCoreSubSkillsAndTelemetryZeroTokenClean() {
        // 1. 282/282 dpy registry unchanged with DUP=0
        assertEquals(282, DpyApiRegistry.allCommands.size)
        assertEquals(282, DpyApiRegistry.allOps.size)

        // 2. PocketPy py_bind stays 282 and helpers have zero mutable defaults
        val cppText = File(projectRoot(), "app/src/main/cpp/pocketpy_jni.cpp").readText()
        val pyBindCount = Regex("""py_bind\(""").findAll(cppText).count()
        assertEquals("py_bind count must stay 282", 282, pyBindCount)
        assertTrue(cppText.contains("directive=''"))

        val start = cppText.indexOf("static const char* kDpyPythonHelpers = R\"PY(")
        val end = cppText.indexOf(")PY\";", start)
        assertTrue(start >= 0 && end > start)
        val helpers = cppText.substring(start, end)
        for (fn in listOf("def checkpoint(", "def rollback(", "def lint_scene(", "def assert_grounded(", "def assert_clearance(", "def assert_connected(")) {
            assertTrue("kDpyPythonHelpers missing '$fn'", helpers.contains(fn))
        }
        assertFalse(
            "kDpyPythonHelpers must have zero mutable list/dict defaults",
            Regex("""def\s+\w+\([^)]*=\s*(\[\]|\{\})""").containsMatchIn(helpers)
        )

        // 3. Knowledge Core & 11 Sub-Skills & zero trademarks
        val kcFile = File(projectRoot(), "app/src/main/java/com/example/engine/scripting/DraftRigAiKnowledgeCore.kt")
        assertTrue("KnowledgeCore file bytes (${kcFile.length()}) must be >= 61000", kcFile.length() >= 61_000L)
        val core = DraftRigAiKnowledgeCore.buildKnowledgeCore(compactForClipboard = false)
        assertTrue(core.contains("<TWO_MODE_WORKFLOW_AND_CONTRACTS>"))
        assertTrue(core.contains("dpy.checkpoint"))
        assertTrue(core.contains("dpy.lint_scene"))

        val subSkills = ModularSubSkillsBuilder.buildAll()
        assertEquals(11, subSkills.size)
        val qa = subSkills.first { it.zipPath.contains("draftrig-optimization-qa") }
        val mod = subSkills.first { it.zipPath.contains("draftrig-modeling-recipes") }
        assertTrue(qa.markdown.contains("dpy.assert_grounded"))
        assertTrue(mod.markdown.contains("dpy.checkpoint"))

        val forbiddenBrands = listOf(
            "CapCut", "KineMaster", "Blender", "Prisma3D", "Pixar",
            "Maya", "Mixamo", "Unreal", "Unity", "Gaea", "Meshy",
            "Gemini", "ChatGPT", "Claude"
        )
        for (brand in forbiddenBrands) {
            val rx = Regex("""\b${Regex.escape(brand)}\b""", RegexOption.IGNORE_CASE)
            assertFalse("helpers must not contain '$brand'", rx.containsMatchIn(helpers))
            assertFalse("knowledge core must not contain '$brand'", rx.containsMatchIn(core))
        }

        // 4. Compact spatial audit appends critique ONLY when defects exist
        val cleanScene = SceneDocument(nodes = listOf(cubeNode("CleanBox", Vec3(0f, 0.5f, 0f))))
        val cleanAudit = ProjectTelemetryBuilder.buildCompactSpatialAudit(cleanScene)
        assertFalse("Clean scene audit must contain 0 extra lint tokens", cleanAudit.contains("CRAFTSMANSHIP LINT"))

        val dirtyScene = SceneDocument(nodes = listOf(cubeNode("FloatingBox", Vec3(0f, 2.0f, 0f))))
        val dirtyAudit = ProjectTelemetryBuilder.buildCompactSpatialAudit(dirtyScene)
        assertTrue("Dirty scene audit must append craftsmanship critique", dirtyAudit.contains("CRAFTSMANSHIP LINT"))
        assertTrue("Dirty scene critique must list FLOATING_PART", dirtyAudit.contains("[FLOATING_PART]"))
    }
}
