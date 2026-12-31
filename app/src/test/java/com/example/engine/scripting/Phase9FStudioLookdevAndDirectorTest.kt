package com.example.engine.scripting

import com.example.engine.io.ModularSubSkillsBuilder
import com.example.engine.model.CameraData
import com.example.engine.model.LightData
import com.example.engine.model.LightType
import com.example.engine.model.MeshData
import com.example.engine.model.NodeType
import com.example.engine.model.PrimitiveKind
import com.example.engine.model.SceneDocument
import com.example.engine.model.SceneNode
import com.example.engine.model.Transform3D
import com.example.engine.model.Vec3
import java.io.File
import kotlin.math.PI
import kotlin.math.atan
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase9FStudioLookdevAndDirectorTest {

    private fun projectRoot(): File {
        val cwd = File(System.getProperty("user.dir") ?: ".")
        return if (File(cwd, "app/src/main").exists()) cwd else cwd.parentFile ?: cwd
    }

    private fun assertAllFinite(mesh: MeshData, label: String) {
        assertTrue("$label must have vertices", mesh.vertexCount >= 3)
        assertTrue("$label must have triangles", mesh.triangleCount >= 4)
        for (v in mesh.vertices) {
            assertTrue("$label has non-finite vertex $v", v.isFinite())
        }
        for (n in mesh.normals) {
            assertTrue("$label has non-finite normal $n", n.isFinite())
        }
    }

    private fun assertVec3Finite(v: Vec3, label: String) {
        assertTrue("$label must be finite: $v", v.x.isFinite() && v.y.isFinite() && v.z.isFinite())
    }

    private fun dist(a: Vec3, b: Vec3): Float {
        val dx = a.x - b.x
        val dy = a.y - b.y
        val dz = a.z - b.z
        return sqrt(dx * dx + dy * dy + dz * dz)
    }

    @Test
    fun studioLightingScalesDynamicallyForTinyAndHugeScenes() {
        val tinyScript = """
            import dpy
            dpy.box(0.1, 0.1, 0.1, pos=(0, 0.05, 0), name='TinyPart')
            dpy.studio_lighting('three_point')
            dpy.studio_lighting('product_softbox', intensity=1.2)
        """.trimIndent()
        val hugeScript = """
            import dpy
            dpy.box(20.0, 12.0, 16.0, pos=(0, 6.0, 0), name='HugeHall')
            dpy.studio_lighting('product_softbox', intensity=1.2)
        """.trimIndent()

        val tinyRes = DraftRigScriptEngine.runScript(SceneDocument(), tinyScript)
        val hugeRes = DraftRigScriptEngine.runScript(SceneDocument(), hugeScript)
        assertTrue("Tiny studio_lighting failed: ${tinyRes.error}", tinyRes.ok)
        assertTrue("Huge studio_lighting failed: ${hugeRes.error}", hugeRes.ok)

        val tinyLights = tinyRes.scene.nodes.filter { it.nodeType == NodeType.LIGHT }
        val hugeLights = hugeRes.scene.nodes.filter { it.nodeType == NodeType.LIGHT }

        assertEquals("Prior Studio_* lights must be replaced cleanly", 4, tinyLights.size)
        assertEquals(4, hugeLights.size)
        assertTrue("Expected Studio_Bounce from product_softbox", tinyLights.any { it.name == "Studio_Bounce" })

        val tinyBounds = StudioLookdevDirector.computeWorldBounds(tinyRes.scene.nodes)
        val hugeBounds = StudioLookdevDirector.computeWorldBounds(hugeRes.scene.nodes)
        val tinyKey = tinyLights.first { it.name == "Studio_Key" }
        val hugeKey = hugeLights.first { it.name == "Studio_Key" }

        val tinyDist = dist(tinyKey.transform.position, tinyBounds.center)
        val hugeDist = dist(hugeKey.transform.position, hugeBounds.center)
        assertTrue("Huge key distance ($hugeDist) must greatly exceed tiny ($tinyDist)", hugeDist > tinyDist * 10f)
        assertTrue(
            "Huge light range (${hugeKey.light!!.range}) must exceed tiny (${tinyKey.light!!.range})",
            hugeKey.light!!.range > tinyKey.light!!.range * 8f
        )
    }

    @Test
    fun allSixStudioLightingPresetsSpawnValidBalancedLightsWithinLimit() {
        val presets = listOf(
            "three_point",
            "product_softbox",
            "dramatic_rim",
            "outdoor_sun",
            "architectural",
            "clay_inspect"
        )
        for (preset in presets) {
            val script = """
                import dpy
                dpy.box(1.5, 1.5, 1.5, pos=(0, 0.75, 0), name='Subject')
                dpy.studio_lighting('$preset', intensity=1.1)
            """.trimIndent()
            val res = DraftRigScriptEngine.runScript(SceneDocument(), script)
            assertTrue("Preset '$preset' failed: ${res.error}", res.ok)
            val lights = res.scene.nodes.filter { it.nodeType == NodeType.LIGHT }
            assertTrue("Preset '$preset' must add 1..8 lights (got ${lights.size})", lights.size in 1..8)
            for (l in lights) {
                assertVec3Finite(l.transform.position, "$preset/${l.name}.pos")
                assertVec3Finite(l.transform.rotation, "$preset/${l.name}.rot")
                val data = l.light
                assertNotNull("Preset '$preset' light ${l.name} missing LightData", data)
                assertTrue("Intensity must be finite > 0", data!!.intensity.isFinite() && data.intensity > 0f)
                assertTrue("Range must be finite > 0", data.range.isFinite() && data.range > 0f)
            }
        }
    }

    @Test
    fun autoFrameComputesExactLensFovAndFramesTargetOrWholeScene() {
        val expectedFov50 = (2.0 * atan(12.0 / 50.0) * 180.0 / PI).toFloat()
        val expectedFov35 = (2.0 * atan(12.0 / 35.0) * 180.0 / PI).toFloat()

        val initialCam = SceneNode(
            name = "Old_Cam",
            nodeType = NodeType.CAMERA,
            primitiveKind = PrimitiveKind.CUSTOM,
            transform = Transform3D(position = Vec3(0f, 1f, 5f)),
            camera = CameraData(fov = 45f, isActive = true)
        )
        val baseDoc = SceneDocument(nodes = listOf(initialCam))

        val script50 = """
            import dpy
            dpy.box(1.2, 1.8, 0.8, pos=(2.0, 0.9, -1.0), name='HeroProp')
            dpy.box(0.5, 0.5, 0.5, pos=(-4.0, 0.25, 3.0), name='SideProp')
            dpy.auto_frame('HeroProp', angle='three_quarter', lens_mm=50, fill=0.72)
        """.trimIndent()
        val res50 = DraftRigScriptEngine.runScript(baseDoc, script50)
        assertTrue("auto_frame 50mm failed: ${res50.error}", res50.ok)

        val oldCamAfter = res50.scene.nodes.first { it.name == "Old_Cam" }
        assertFalse("Prior active camera must be deactivated", oldCamAfter.camera!!.isActive)

        val heroCam = res50.scene.nodes.firstOrNull { it.name == StudioLookdevDirector.HERO_CAMERA_NAME }
        assertNotNull("Studio_Hero_Cam must exist", heroCam)
        assertTrue("Studio_Hero_Cam must be active", heroCam!!.camera!!.isActive)
        assertEquals(expectedFov50, heroCam.camera!!.fov, 0.15f)
        assertVec3Finite(heroCam.transform.position, "heroCam.pos")
        assertVec3Finite(heroCam.transform.rotation, "heroCam.rot")

        val heroBounds = StudioLookdevDirector.computeWorldBounds(res50.scene.nodes, "HeroProp")
        val sceneBounds = StudioLookdevDirector.computeWorldBounds(res50.scene.nodes, null)
        val dTarget = dist(heroCam.transform.position, heroBounds.center)

        val res35All = DraftRigScriptEngine.runScript(
            baseDoc,
            """
                import dpy
                dpy.box(1.2, 1.8, 0.8, pos=(2.0, 0.9, -1.0), name='HeroProp')
                dpy.box(0.5, 0.5, 0.5, pos=(-4.0, 0.25, 3.0), name='SideProp')
                dpy.auto_frame(angle='three_quarter', lens_mm=35, fill=0.72)
            """.trimIndent()
        )
        assertTrue("auto_frame 35mm whole scene failed: ${res35All.error}", res35All.ok)
        val camAll = res35All.scene.nodes.first { it.name == StudioLookdevDirector.HERO_CAMERA_NAME }
        assertEquals(expectedFov35, camAll.camera!!.fov, 0.15f)
        val dWhole = dist(camAll.transform.position, sceneBounds.center)
        assertTrue("Whole-scene frame ($dWhole) must sit farther than single target ($dTarget)", dWhole > dTarget)

        val angles = listOf("three_quarter", "front", "side", "back", "top_iso", "low_hero")
        for (ang in angles) {
            val resAng = DraftRigScriptEngine.runScript(
                SceneDocument(),
                """
                    import dpy
                    dpy.box(1.0, 1.0, 1.0, pos=(0, 0.5, 0), name='Cube')
                    dpy.auto_frame('Cube', angle='$ang', lens_mm=50)
                """.trimIndent()
            )
            assertTrue("Angle '$ang' failed: ${resAng.error}", resAng.ok)
            val cam = resAng.scene.nodes.first { it.name == StudioLookdevDirector.HERO_CAMERA_NAME }
            val b = StudioLookdevDirector.computeWorldBounds(resAng.scene.nodes, "Cube")
            assertVec3Finite(cam.transform.position, "$ang.pos")
            assertTrue("Camera floor clamp failed for $ang: y=${cam.transform.position.y} minY=${b.minY}", cam.transform.position.y >= b.minY + 0.08f - 1e-4f)
        }
    }

    @Test
    fun lookdevAuditDetectsMissingLightsOrCameraAndPassesAfterSetup() {
        val emptyAuditRes = DraftRigScriptEngine.runScript(
            SceneDocument(),
            """
                import dpy
                dpy.box(1.0, 1.0, 1.0, pos=(0, 0.5, 0), name='BareBox')
                dpy.lookdev_audit()
            """.trimIndent()
        )
        assertTrue("Empty audit script failed: ${emptyAuditRes.error}", emptyAuditRes.ok)
        val warnLog = emptyAuditRes.logs.firstOrNull { it.startsWith("LOOKDEV_AUDIT[") }
        assertNotNull("Missing LOOKDEV_AUDIT log", warnLog)
        assertTrue("Expected WARN on unlit/no-camera scene, got: $warnLog", warnLog!!.contains("WARN"))
        assertTrue("Expected NO_LIGHTS issue, got: $warnLog", warnLog.contains("NO_LIGHTS"))
        assertTrue("Expected NO_ACTIVE_CAMERA issue, got: $warnLog", warnLog.contains("NO_ACTIVE_CAMERA"))

        val readyRes = DraftRigScriptEngine.runScript(
            SceneDocument(),
            """
                import dpy
                dpy.box(1.0, 1.0, 1.0, pos=(0, 0.5, 0), name='LitBox')
                dpy.studio_lighting('three_point')
                dpy.auto_frame('LitBox', angle='three_quarter', lens_mm=50)
                dpy.lookdev_audit()
            """.trimIndent()
        )
        assertTrue("Ready lookdev script failed: ${readyRes.error}", readyRes.ok)
        val passLog = readyRes.logs.firstOrNull { it.startsWith("LOOKDEV_AUDIT[") }
        assertNotNull("Missing LOOKDEV_AUDIT PASS log", passLog)
        assertTrue("Expected PASS after setup, got: $passLog", passLog!!.contains("PASS"))
    }

    @Test
    fun checkpointAndRollbackRestoreStudioLightsAndCamera() {
        val script = """
            import dpy
            dpy.box(1.0, 1.0, 1.0, pos=(0, 0.5, 0), name='Base')
            dpy.checkpoint('before_lookdev')
            dpy.studio_lighting('dramatic_rim')
            dpy.auto_frame('Base', angle='low_hero', lens_mm=35)
            dpy.rollback('before_lookdev')
        """.trimIndent()
        val res = DraftRigScriptEngine.runScript(SceneDocument(), script)
        assertTrue("Rollback lookdev failed: ${res.error}", res.ok)
        assertNotNull("Base must remain", res.scene.nodes.firstOrNull { it.name == "Base" })
        assertTrue("Studio lights must be rolled back", res.scene.nodes.none { it.nodeType == NodeType.LIGHT })
        assertNull("Studio_Hero_Cam must be rolled back", res.scene.nodes.firstOrNull { it.name == StudioLookdevDirector.HERO_CAMERA_NAME })
    }

    @Test
    fun phase9EPositionalFunctionalBevelAndInsetRegionWorkWithoutError() {
        val script = """
            import dpy
            dpy.box(1.0, 1.0, 1.0, name='plate_ref')
            dpy.box(1.0, 1.0, 1.0, name='plate')
            dpy.bevel_region('plate', dpy.RIM, 0.03)
            dpy.box(1.0, 1.0, 1.0, name='plate_ins')
            dpy.inset_region('plate_ins', dpy.TOP, 0.05, -0.02)
        """.trimIndent()
        val res = DraftRigScriptEngine.runScript(SceneDocument(), script)
        assertTrue("Positional functional bevel/inset failed: ${res.error}", res.ok)
        val refMesh = res.scene.nodes.first { it.name == "plate_ref" }.mesh!!
        val bevMesh = res.scene.nodes.first { it.name == "plate" }.mesh!!
        val insMesh = res.scene.nodes.first { it.name == "plate_ins" }.mesh!!

        assertAllFinite(bevMesh, "plate")
        assertAllFinite(insMesh, "plate_ins")
        assertTrue(
            "inset_region positional functional call must increase triangle count (base=${refMesh.triangleCount}, inset=${insMesh.triangleCount})",
            insMesh.triangleCount > refMesh.triangleCount
        )
    }

    @Test
    fun fullUniversalPipelineGearMatAlignLookdevFrameAndLintPasses() {
        val script = """
            import dpy
            g = (
                dpy.gear(teeth=18, module=0.05, height=0.14, bore=0.12, name='StudioGear')
                | dpy.mat('#94A3B8', surface='brushed_metal')
                | dpy.align('y', dpy.MIN, 0.0)
                | dpy.repair()
            )
            dpy.studio_lighting('product_softbox', intensity=1.1)
            dpy.auto_frame(g, angle='three_quarter', lens_mm=50, fill=0.72)
            dpy.lookdev_audit()
            dpy.lint_scene('strict')
        """.trimIndent()
        val res = DraftRigScriptEngine.runScript(SceneDocument(), script)
        assertTrue("Full universal pipeline failed: ${res.error}", res.ok)

        val gear = res.scene.nodes.firstOrNull { it.name == "StudioGear" }
        assertNotNull("StudioGear missing", gear?.mesh)
        assertAllFinite(gear!!.mesh!!, "StudioGear")
        assertEquals(0.92f, gear.material.metallic, 0.02f)

        val lights = res.scene.nodes.filter { it.nodeType == NodeType.LIGHT && it.light?.lightType != null }
        assertEquals(4, lights.size)
        val cam = res.scene.nodes.firstOrNull { it.name == StudioLookdevDirector.HERO_CAMERA_NAME }
        assertNotNull("Studio_Hero_Cam missing", cam)
        assertTrue(cam!!.camera!!.isActive)

        assertTrue(
            "Expected LOOKDEV_AUDIT[PASS] in logs: ${res.logs}",
            res.logs.any { it.startsWith("LOOKDEV_AUDIT[PASS]") }
        )
    }

    @Test
    fun phase9FGuardrailsPreserveApiSyncSkillsAndNoBrandNames() {
        val root = projectRoot()
        val cppJni = File(root, "app/src/main/cpp/pocketpy_jni.cpp").readText()
        val coreFile = File(root, "app/src/main/java/com/example/engine/scripting/DraftRigAiKnowledgeCore.kt")
        val skillsFile = File(root, "app/src/main/java/com/example/engine/io/ModularSubSkillsBuilder.kt")

        val pyBindCount = Regex("""\bpy_bind\(""").findAll(cppJni).count()
        assertEquals("Must preserve exactly 282 py_bind calls", 282, pyBindCount)
        for (fn in listOf("def studio_lighting(", "def auto_frame(", "def lookdev_audit(")) {
            assertTrue("pocketpy_jni.cpp missing $fn", cppJni.contains(fn))
        }
        assertEquals("Must keep exactly 11 modular sub-skills", 11, ModularSubSkillsBuilder.buildAll().size)

        val coreText = coreFile.readText()
        assertTrue(
            "Knowledge core must include <STUDIO_LOOKDEV_AND_VERIFICATION_DIRECTOR>",
            coreText.contains("<STUDIO_LOOKDEV_AND_VERIFICATION_DIRECTOR>")
        )
        assertTrue("Knowledge core must include dpy.studio_lighting", coreText.contains("dpy.studio_lighting"))
        assertTrue("Knowledge core must include dpy.auto_frame", coreText.contains("dpy.auto_frame"))
        assertTrue("Knowledge core must include dpy.lookdev_audit", coreText.contains("dpy.lookdev_audit"))

        val banned = listOf("blender", "pixar", "disney", "dreamworks", "ghibli", "maya", "houdini", "zbrush")
        val scan = (coreText + "\n" + skillsFile.readText()).lowercase()
        val hits = banned.filter { Regex("""\b$it\b""").containsMatchIn(scan) }
        assertTrue("Unexpected brand hits found: $hits", hits.isEmpty())
    }
}
