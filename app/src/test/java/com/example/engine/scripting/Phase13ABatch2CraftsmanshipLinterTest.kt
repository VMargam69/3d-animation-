package com.example.engine.scripting

import com.example.engine.model.Keyframe
import com.example.engine.model.KeyframeProperty
import com.example.engine.model.MaterialData
import com.example.engine.model.MeshData
import com.example.engine.model.NodeType
import com.example.engine.model.PrimitiveKind
import com.example.engine.model.PrimitiveMeshFactory
import com.example.engine.model.SceneDocument
import com.example.engine.model.SceneNode
import com.example.engine.model.TimelineState
import com.example.engine.model.Transform3D
import com.example.engine.model.Vec3
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase13ABatch2CraftsmanshipLinterTest {

    private fun projectRoot(): File {
        val cwd = File(System.getProperty("user.dir") ?: ".")
        return if (File(cwd, "app/src/main").exists()) cwd else cwd.parentFile ?: cwd
    }

    private fun partNode(
        name: String,
        pos: Vec3,
        scale: Vec3 = Vec3.ONE,
        kind: PrimitiveKind = PrimitiveKind.CUBE,
        color: Long = 0xFFCCCCCCL,
        roughness: Float = 0.50f,
        metallic: Float = 0.0f,
        subsurface: Float = 0.0f,
        parentId: String? = null,
        customMesh: MeshData? = null
    ): SceneNode {
        val mesh = customMesh ?: PrimitiveMeshFactory.createPrimitive(
            if (kind == PrimitiveKind.CUSTOM) PrimitiveKind.CUBE else kind
        )
        return SceneNode(
            name = name,
            nodeType = NodeType.MESH,
            primitiveKind = kind,
            parentId = parentId,
            transform = Transform3D(position = pos, scale = scale),
            mesh = mesh,
            material = MaterialData(
                baseColor = color,
                roughness = roughness,
                metallic = metallic,
                subsurface = subsurface
            )
        )
    }

    @Test
    fun testDetachedAssemblyPartCatchesSubtleCuffAirGapAndReportsNearestSibling() {
        val scene = SceneDocument(
            nodes = listOf(
                partNode("Worker_Torso", Vec3(0f, 0.5f, 0f), Vec3(0.50f, 1.0f, 0.30f), color = 0xFF3366AAL, roughness = 0.85f),
                partNode("Worker_UpperArm_L", Vec3(0.40f, 0.70f, 0f), Vec3(0.34f, 0.20f, 0.20f), color = 0xFF3366AAL, roughness = 0.85f),
                partNode("Worker_Forearm_L", Vec3(0.70f, 0.70f, 0f), Vec3(0.30f, 0.16f, 0.16f), color = 0xFFE0B090L, roughness = 0.42f, subsurface = 0.12f),
                // Left edge at 0.99 - 0.10 = 0.89; Forearm_L right edge at 0.70 + 0.15 = 0.85 => 40mm gap
                partNode("Worker_Glove_L", Vec3(0.99f, 0.70f, 0f), Vec3(0.20f, 0.16f, 0.16f), color = 0xFF443322L, roughness = 0.28f)
            )
        )

        val visual = SceneCraftsmanshipLinter.lint(scene, LintProfile.VISUAL)
        val vDetached = visual.findings.filter { it.code == "DETACHED_ASSEMBLY_PART" }
        assertEquals("Expected exactly 1 detached finding, got $vDetached", 1, vDetached.size)
        assertEquals("Worker_Glove_L", vDetached[0].target)
        assertEquals("WARN", vDetached[0].severity)
        assertTrue("Message should name nearest sibling Worker_Forearm_L: ${vDetached[0].message}", vDetached[0].message.contains("Worker_Forearm_L"))

        val strict = SceneCraftsmanshipLinter.lint(scene, LintProfile.STRICT)
        val sDetached = strict.findings.firstOrNull { it.code == "DETACHED_ASSEMBLY_PART" && it.target == "Worker_Glove_L" }
        assertNotNull(sDetached)
        assertEquals("ERROR", sDetached!!.severity)
        assertTrue(strict.hasErrors)

        // Move glove to overlap forearm by 0.02m -> zero detached findings
        val fixedNodes = scene.nodes.map {
            if (it.name == "Worker_Glove_L") it.copy(transform = it.transform.copy(position = Vec3(0.93f, 0.70f, 0f))) else it
        }
        val fixed = SceneCraftsmanshipLinter.lint(scene.copy(nodes = fixedNodes), LintProfile.STRICT)
        assertTrue(
            "Overlapping glove must clear DETACHED_ASSEMBLY_PART: ${fixed.findings}",
            fixed.findings.none { it.code == "DETACHED_ASSEMBLY_PART" }
        )
    }

    @Test
    fun testUniformPlasticRoughnessFlagsFlatMultiColorAssemblyAndClearsWithContrast() {
        val flatScene = SceneDocument(
            nodes = listOf(
                partNode("Hero_Torso", Vec3(0f, 0.5f, 0f), Vec3(0.6f, 1.0f, 0.4f), color = 0xFF335599L, roughness = 0.50f),
                partNode("Hero_Head", Vec3(0f, 1.15f, 0f), Vec3(0.4f, 0.4f, 0.4f), color = 0xFFE5B89BL, roughness = 0.50f),
                partNode("Hero_Helmet", Vec3(0f, 1.40f, 0f), Vec3(0.45f, 0.25f, 0.45f), color = 0xFFDDAA22L, roughness = 0.50f),
                partNode("Hero_Belt", Vec3(0f, 0.55f, 0f), Vec3(0.62f, 0.14f, 0.42f), color = 0xFF4A3525L, roughness = 0.50f)
            )
        )
        val flatReport = SceneCraftsmanshipLinter.lint(flatScene, LintProfile.VISUAL)
        val uniform = flatReport.findings.filter { it.code == "UNIFORM_PLASTIC_ROUGHNESS" }
        assertEquals("Expected 1 UNIFORM_PLASTIC_ROUGHNESS finding, got $uniform", 1, uniform.size)
        assertEquals("WARN", uniform[0].severity)
        assertEquals("hero_*", uniform[0].target)

        val contrastedNodes = flatScene.nodes.map { n ->
            when (n.name) {
                "Hero_Torso" -> n.copy(material = n.material.copy(roughness = 0.85f))
                "Hero_Head" -> n.copy(material = n.material.copy(roughness = 0.42f))
                "Hero_Helmet" -> n.copy(material = n.material.copy(roughness = 0.18f))
                else -> n.copy(material = n.material.copy(roughness = 0.62f))
            }
        }
        val contrastedReport = SceneCraftsmanshipLinter.lint(flatScene.copy(nodes = contrastedNodes), LintProfile.VISUAL)
        assertTrue(
            "Varied roughness must clear UNIFORM_PLASTIC_ROUGHNESS: ${contrastedReport.findings}",
            contrastedReport.findings.none { it.code == "UNIFORM_PLASTIC_ROUGHNESS" }
        )
    }

    @Test
    fun testPrimitiveOnlyAssemblyWarnsOnEightRawPrimitivesAndClearsWithOrganicLoft() {
        val parts = listOf(
            partNode("Bot_Body", Vec3(0f, 0.5f, 0f), Vec3(0.6f, 0.8f, 0.4f), PrimitiveKind.CUBE, 0xFF445566L, 0.80f),
            partNode("Bot_Head", Vec3(0f, 1.05f, 0f), Vec3(0.35f, 0.35f, 0.35f), PrimitiveKind.CUBE, 0xFFE0B090L, 0.42f),
            partNode("Bot_Arm_L", Vec3(-0.42f, 0.65f, 0f), Vec3(0.28f, 0.18f, 0.18f), PrimitiveKind.CUBE, 0xFF445566L, 0.80f),
            partNode("Bot_Arm_R", Vec3(0.42f, 0.65f, 0f), Vec3(0.28f, 0.18f, 0.18f), PrimitiveKind.CUBE, 0xFF445566L, 0.80f),
            partNode("Bot_Leg_L", Vec3(-0.18f, 0.15f, 0f), Vec3(0.18f, 0.30f, 0.20f), PrimitiveKind.CUBE, 0xFF222233L, 0.35f),
            partNode("Bot_Leg_R", Vec3(0.18f, 0.15f, 0f), Vec3(0.18f, 0.30f, 0.20f), PrimitiveKind.CUBE, 0xFF222233L, 0.35f),
            partNode("Bot_Ear_L", Vec3(-0.20f, 1.05f, 0f), Vec3(0.08f, 0.12f, 0.08f), PrimitiveKind.CUBE, 0xFFAA4433L, 0.25f),
            partNode("Bot_Ear_R", Vec3(0.20f, 1.05f, 0f), Vec3(0.08f, 0.12f, 0.08f), PrimitiveKind.CUBE, 0xFFAA4433L, 0.25f)
        )
        val rawReport = SceneCraftsmanshipLinter.lint(SceneDocument(nodes = parts), LintProfile.VISUAL)
        val primFindings = rawReport.findings.filter { it.code == "PRIMITIVE_ONLY_ASSEMBLY" }
        assertEquals("Expected 1 PRIMITIVE_ONLY_ASSEMBLY warning, got $primFindings", 1, primFindings.size)
        assertEquals("WARN", primFindings[0].severity)

        val upgradedParts = parts.map {
            if (it.name == "Bot_Body") it.copy(primitiveKind = PrimitiveKind.CUSTOM) else it
        }
        val upgradedReport = SceneCraftsmanshipLinter.lint(SceneDocument(nodes = upgradedParts), LintProfile.VISUAL)
        assertTrue(
            "Adding a CUSTOM organic mesh must clear PRIMITIVE_ONLY_ASSEMBLY: ${upgradedReport.findings}",
            upgradedReport.findings.none { it.code == "PRIMITIVE_ONLY_ASSEMBLY" }
        )
    }

    @Test
    fun testBadNormalsDetectsZeroLengthAndNaNNormals() {
        val baseMesh = PrimitiveMeshFactory.createCube(1.0f)
        val badNormals = baseMesh.normals.copyOf()
        // Corrupt >10% of vertex normals with zero-length and NaN values
        for (v in 0 until 6) {
            badNormals[v * 3] = 0f
            badNormals[v * 3 + 1] = 0f
            badNormals[v * 3 + 2] = 0f
        }
        badNormals[6 * 3] = Float.NaN

        val node = partNode(
            name = "BrokenNormalsBox",
            pos = Vec3(0f, 0.5f, 0f),
            customMesh = baseMesh.copy(normals = badNormals)
        )
        val visual = SceneCraftsmanshipLinter.lint(SceneDocument(nodes = listOf(node)), LintProfile.VISUAL)
        val vFinding = visual.findings.firstOrNull { it.code == "BAD_NORMALS" }
        assertNotNull("Expected BAD_NORMALS finding in VISUAL mode", vFinding)
        assertEquals("WARN", vFinding!!.severity)
        assertTrue("Expected dpy.repair hint: ${vFinding.fixHint}", vFinding.fixHint.contains("dpy.repair"))

        val strict = SceneCraftsmanshipLinter.lint(SceneDocument(nodes = listOf(node)), LintProfile.STRICT)
        val sFinding = strict.findings.firstOrNull { it.code == "BAD_NORMALS" }
        assertNotNull(sFinding)
        assertEquals("ERROR", sFinding!!.severity)
    }

    @Test
    fun testSymmetryDriftDetectsMisalignedLRPairOnStaticAssemblyAndSkipsAnimatedScenes() {
        val baseNodes = listOf(
            partNode("Hero_Torso", Vec3(0f, 0.65f, 0f), Vec3(0.55f, 0.80f, 0.35f), PrimitiveKind.CUSTOM, 0xFF335588L, 0.85f),
            partNode("Hero_Pelvis", Vec3(0f, 0.25f, 0f), Vec3(0.50f, 0.25f, 0.32f), PrimitiveKind.CUBE, 0xFF223344L, 0.65f),
            partNode("Hero_Boot_L", Vec3(-0.20f, 0.15f, 0f), Vec3(0.20f, 0.30f, 0.28f), PrimitiveKind.CUBE, 0xFF443322L, 0.28f),
            // Misaligned vertically by 0.15m
            partNode("Hero_Boot_R", Vec3(0.20f, 0.30f, 0f), Vec3(0.20f, 0.30f, 0.28f), PrimitiveKind.CUBE, 0xFF443322L, 0.28f)
        )
        val staticReport = SceneCraftsmanshipLinter.lint(SceneDocument(nodes = baseNodes), LintProfile.VISUAL)
        val drift = staticReport.findings.filter { it.code == "SYMMETRY_DRIFT" }
        assertEquals("Expected 1 SYMMETRY_DRIFT finding, got $drift", 1, drift.size)
        assertEquals("WARN", drift[0].severity)
        assertTrue(drift[0].target.contains("Hero_Boot_L") && drift[0].target.contains("Hero_Boot_R"))

        // Symmetric fix clears SYMMETRY_DRIFT
        val symNodes = baseNodes.map {
            if (it.name == "Hero_Boot_R") it.copy(transform = it.transform.copy(position = Vec3(0.20f, 0.15f, 0f))) else it
        }
        val symReport = SceneCraftsmanshipLinter.lint(SceneDocument(nodes = symNodes), LintProfile.VISUAL)
        assertTrue("Symmetric pair must clear SYMMETRY_DRIFT: ${symReport.findings}", symReport.findings.none { it.code == "SYMMETRY_DRIFT" })

        // Animated scene (non-empty timeline.keyframes) skips SYMMETRY_DRIFT
        val animatedScene = SceneDocument(
            nodes = baseNodes,
            timeline = TimelineState(
                keyframes = listOf(
                    Keyframe(
                        targetNodeId = baseNodes.last().id,
                        frame = 10,
                        property = KeyframeProperty.POSITION,
                        vec3Value = Vec3(0.20f, 0.30f, 0f)
                    )
                )
            )
        )
        val animReport = SceneCraftsmanshipLinter.lint(animatedScene, LintProfile.VISUAL)
        assertTrue("Animated scene must skip SYMMETRY_DRIFT: ${animReport.findings}", animReport.findings.none { it.code == "SYMMETRY_DRIFT" })
    }

    @Test
    fun testCleanProductionAssemblyProducesZeroFindingsAndZeroTokenCritique() {
        val cleanNodes = listOf(
            partNode("Hero_Torso", Vec3(0f, 0.72f, 0f), Vec3(0.56f, 0.72f, 0.36f), PrimitiveKind.CUSTOM, 0xFF335599L, 0.85f),
            partNode("Hero_Head", Vec3(0f, 1.24f, 0f), Vec3(0.36f, 0.38f, 0.36f), PrimitiveKind.CUBE, 0xFFE5B89BL, 0.42f, subsurface = 0.12f),
            partNode("Hero_Helmet", Vec3(0f, 1.44f, 0f), Vec3(0.42f, 0.22f, 0.42f), PrimitiveKind.CUBE, 0xFFDDAA22L, 0.18f),
            partNode("Hero_Pelvis", Vec3(0f, 0.34f, 0f), Vec3(0.48f, 0.22f, 0.32f), PrimitiveKind.CUBE, 0xFF2B3A4AL, 0.65f),
            partNode("Hero_Arm_L", Vec3(-0.40f, 0.82f, 0f), Vec3(0.28f, 0.18f, 0.18f), PrimitiveKind.CUBE, 0xFF335599L, 0.85f),
            partNode("Hero_Arm_R", Vec3(0.40f, 0.82f, 0f), Vec3(0.28f, 0.18f, 0.18f), PrimitiveKind.CUBE, 0xFF335599L, 0.85f),
            partNode("Hero_Boot_L", Vec3(-0.16f, 0.15f, 0f), Vec3(0.18f, 0.30f, 0.26f), PrimitiveKind.CUBE, 0xFF4A3525L, 0.32f),
            partNode("Hero_Boot_R", Vec3(0.16f, 0.15f, 0f), Vec3(0.18f, 0.30f, 0.26f), PrimitiveKind.CUBE, 0xFF4A3525L, 0.32f)
        )
        val report = SceneCraftsmanshipLinter.lint(SceneDocument(nodes = cleanNodes), LintProfile.STRICT)
        assertTrue("Expected zero findings on clean assembly, got: ${report.findings}", report.findings.isEmpty())
        assertFalse(report.hasErrors)
        assertEquals("", report.critiqueText())
    }

    @Test
    fun testExistingGroundedThreePartRigAssemblyRemainsProtected() {
        val scene = SceneDocument(
            nodes = listOf(
                partNode("Rig_Base", Vec3(0f, 0.5f, 0f)),
                partNode("Rig_Mid", Vec3(0f, 1.5f, 0f)),
                partNode("Rig_Top", Vec3(0f, 3.0f, 0f))
            )
        )
        val report = SceneCraftsmanshipLinter.lint(scene, LintProfile.STRICT)
        assertTrue(
            "3-part Rig_* assembly must stay free of DETACHED_ASSEMBLY_PART: ${report.findings}",
            report.findings.none { it.code == "DETACHED_ASSEMBLY_PART" }
        )
        assertTrue(
            "3-part Rig_* assembly must stay free of FLOATING_PART: ${report.findings}",
            report.findings.none { it.code == "FLOATING_PART" }
        )
    }

    @Test
    fun testStaticGuardrailsBatch13A2() {
        assertEquals(281, DpyApiRegistry.allCommands.size)
        val root = projectRoot()
        val cppText = File(root, "app/src/main/cpp/pocketpy_jni.cpp").readText()
        val pyBindCount = Regex("""py_bind\(""").findAll(cppText).count()
        assertEquals("py_bind count must stay 281", 281, pyBindCount)

        val manifest = File(root, "app/src/main/AndroidManifest.xml").readText()
        for (perm in listOf("READ_EXTERNAL_STORAGE", "WRITE_EXTERNAL_STORAGE", "READ_MEDIA_IMAGES", "READ_MEDIA_VIDEO")) {
            assertFalse("Forbidden storage permission found: $perm", manifest.contains(perm))
        }

        val linterSrc = File(root, "app/src/main/java/com/example/engine/scripting/SceneCraftsmanshipLinter.kt").readText()
        val brandRegex = Regex("""\b(blender|cycles|prisma3d|cinema4d|maya|mixamo|unreal|unity|pixar|capcut|kinemaster)\b""", RegexOption.IGNORE_CASE)
        val hit = brandRegex.find(linterSrc)
        assertTrue("Unexpected brand token '${hit?.value}' in SceneCraftsmanshipLinter.kt", hit == null)
    }
}
