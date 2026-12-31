package com.example

import androidx.test.core.app.ApplicationProvider
import com.example.engine.gl.MultiAngleSnapshotRenderer
import com.example.engine.io.SkillPackageExporter
import com.example.engine.model.CameraData
import com.example.engine.model.CharacterBuildSpec
import com.example.engine.model.CharacterMeshBuilder
import com.example.engine.model.ColorGradingConfig
import com.example.engine.model.ColorGradingPreset
import com.example.engine.model.FacialExpressionConfig
import com.example.engine.model.FacialExpressionPreset
import com.example.engine.model.Keyframe
import com.example.engine.model.KeyframeProperty
import com.example.engine.model.LightData
import com.example.engine.model.LightType
import com.example.engine.model.LocomotionConfig
import com.example.engine.model.LocomotionStyle
import com.example.engine.model.MaterialData
import com.example.engine.model.ModularAssemblyEngine
import com.example.engine.model.NodeType
import com.example.engine.model.PrimitiveMeshFactory
import com.example.engine.model.SceneDocument
import com.example.engine.model.SceneNode
import com.example.engine.model.SkyEnvironmentConfig
import com.example.engine.model.SkyEnvironmentPreset
import com.example.engine.model.SpringBoneConfig
import com.example.engine.model.TimelineState
import com.example.engine.model.Transform3D
import com.example.engine.model.TransformTool
import com.example.engine.model.Vec3
import com.example.engine.scripting.AiPromptMode
import com.example.engine.scripting.DpyApiRegistry
import com.example.engine.scripting.DraftRigScriptEngine
import com.example.engine.scripting.NativePythonBridge
import com.example.engine.scripting.ProjectTelemetryBuilder
import com.example.engine.scripting.VaultAssetSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileInputStream
import java.util.zip.ZipInputStream
import kotlin.math.sqrt

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AiSkillAndAssemblyTest {

    private fun projectRoot(): File {
        val cwd = File(System.getProperty("user.dir") ?: ".")
        return if (File(cwd, "app/src/main").exists()) cwd else cwd.parentFile ?: cwd
    }

    private fun buildRichTestScene(): Triple<SceneDocument, SceneNode, List<VaultAssetSummary>> {
        val hero = CharacterMeshBuilder.buildRiggedCharacterNode(
            spec = CharacterBuildSpec(name = "Rohan_Hero")
        ).copy(
            transform = Transform3D(position = Vec3(0f, 0f, 0f)),
            material = MaterialData(name = "HeroMat", baseColor = 0xFFE11D48, shaderStyle = "TOON", toonSteps = 3),
            locomotionConfig = LocomotionConfig(enabled = true, style = LocomotionStyle.SPRINT, speed = 1.25f),
            facialExpression = FacialExpressionConfig(preset = FacialExpressionPreset.SMILE, weight = 0.9f, autoBlink = true),
            springBones = listOf(SpringBoneConfig(boneName = "Head", stiffness = 0.5f))
        )

        val importedCar = SceneNode(
            name = "Cyber_Car_01",
            nodeType = NodeType.MESH,
            layerName = "Vehicles",
            sourceFormat = "GLB",
            mesh = PrimitiveMeshFactory.createCube(2.4f),
            transform = Transform3D(position = Vec3(6f, 0.8f, -4f), scale = Vec3(2.0f, 0.8f, 4.2f)),
            material = MaterialData(name = "CarMat", baseColor = 0xFF2563EB, metallic = 0.85f, roughness = 0.2f)
        )

        // 5 identical-prefix trees to exercise Smart Instance Folding (>= 4)
        val trees = (1..5).map { idx ->
            SceneNode(
                name = "PineTree_0$idx",
                nodeType = NodeType.MESH,
                layerName = "Foliage",
                mesh = PrimitiveMeshFactory.createCone(0.8f, 3.5f),
                transform = Transform3D(position = Vec3(-12f + idx * 4f, 0f, -10f)),
                material = MaterialData(name = "PineMat", baseColor = 0xFF2E7D32)
            )
        }

        val cam = SceneNode(
            name = "Main_Camera",
            nodeType = NodeType.CAMERA,
            transform = Transform3D(position = Vec3(0f, 2.2f, 7.5f)),
            camera = CameraData(fov = 45f, isActive = true)
        )

        val sun = SceneNode(
            name = "Sun_Key",
            nodeType = NodeType.LIGHT,
            transform = Transform3D(position = Vec3(5f, 10f, 6f)),
            light = LightData(lightType = LightType.DIRECTIONAL, color = 0xFFFFF3D6, intensity = 1.4f)
        )

        val kf = Keyframe(
            targetNodeId = hero.id,
            frame = 24,
            property = KeyframeProperty.POSITION,
            vec3Value = Vec3(3.5f, 0f, 0f)
        )

        val scene = SceneDocument(
            projectName = "Epic Village Chase",
            nodes = listOf(hero, importedCar, cam, sun) + trees,
            timeline = TimelineState(fps = 30, totalFrames = 180, currentFrame = 24f, keyframes = listOf(kf)),
            skyConfig = SkyEnvironmentConfig(
                preset = SkyEnvironmentPreset.VILLAGE_SUNSET,
                activeWeatherPreset = "GOLDEN_MIST",
                colorGrading = ColorGradingConfig.fromPreset(ColorGradingPreset.WARM_CINEMA)
            )
        )

        val vault = listOf(
            VaultAssetSummary(
                id = "vault_hero_01",
                name = "Desi Warrior",
                sourceFormat = "DRAG",
                assetCategory = "CHARACTERS",
                vertexCount = 1200,
                boneCount = 18
            ),
            VaultAssetSummary(
                id = "vault_tree_01",
                name = "Banyan Tree",
                sourceFormat = "GLB",
                assetCategory = "PROPS",
                vertexCount = 640,
                boneCount = 0
            )
        )
        return Triple(scene, hero, vault)
    }

    @Test
    fun test1_telemetryCapturesAtoZProjectStateAndSmartInstanceFolding() {
        val (scene, hero, vault) = buildRichTestScene()
        val root = ProjectTelemetryBuilder.buildSceneManifestJson(
            scene = scene,
            selectedNodeId = hero.id,
            activeTool = TransformTool.MOVE,
            vaultAssets = vault
        )

        // Transform Control & Selection
        val tc = root.getJSONObject("transformControl")
        assertEquals("★ SELECTED: Rohan_Hero", tc.getString("selectedMarker"))
        assertEquals(TransformTool.MOVE.label, tc.getString("activeGizmo"))

        // Timeline & Keyframes
        val tl = root.getJSONObject("timeline")
        assertEquals(30, tl.getInt("fps"))
        assertEquals(180, tl.getInt("totalFrames"))
        assertEquals(1, tl.getInt("keyframeCount"))

        // 3D Map Scale
        val map = root.getJSONObject("mapScale")
        assertTrue("Map width must be > 10m", map.getDouble("widthMeters") > 10.0)
        assertTrue("Map depth must be > 5m", map.getDouble("depthMeters") > 5.0)

        // Individual objects include built-in rigged character + imported GLB + camera + light
        val objects = root.getJSONArray("objects")
        var foundHero = false
        var foundImported = false
        for (i in 0 until objects.length()) {
            val obj = objects.getJSONObject(i)
            when (obj.getString("name")) {
                "Rohan_Hero" -> {
                    foundHero = true
                    assertTrue(obj.getBoolean("selected"))
                    assertEquals("TOON", obj.getJSONObject("material").getString("shaderStyle"))
                    assertTrue("Hero must list skeleton bones", obj.getJSONObject("rig").getInt("boneCount") > 0)
                    assertEquals("SPRINT", obj.getJSONObject("locomotion").getString("style"))
                    assertEquals("SMILE", obj.getJSONObject("facialExpression").getString("preset"))
                }
                "Cyber_Car_01" -> {
                    foundImported = true
                    assertTrue("Imported GLB must carry IMPORTED source tag", obj.getString("source").contains("IMPORTED"))
                }
            }
        }
        assertTrue("Hero must be in individual objects", foundHero)
        assertTrue("Imported GLB must be in individual objects", foundImported)

        // Smart Instance Folding: 5 PineTree_* folded into 1 group instead of 5 verbose entries
        val folded = root.getJSONArray("foldedInstances")
        assertTrue("PineTree_* must be folded into a compact instance group", folded.length() >= 1)
        val treeGroup = folded.getJSONObject(0)
        assertEquals("PineTree", treeGroup.getString("prefix"))
        assertEquals(5, treeGroup.getInt("count"))

        // World / Weather / Color Grading
        val env = root.getJSONObject("environment")
        assertEquals("VILLAGE_SUNSET", env.getString("skyPreset"))
        assertEquals("GOLDEN_MIST", env.getString("weather"))
        assertEquals("WARM_CINEMA", env.getJSONObject("colorGrading").getString("preset"))

        // Local Asset Vault Index
        val vaultArr = root.getJSONArray("localAssetVault")
        assertEquals(2, vaultArr.length())
    }

    @Test
    fun test2_threeModePromptsEnforceClearSceneRulesAndClipboardCap() {
        val (scene, hero, vault) = buildRichTestScene()

        val newPrompt = ProjectTelemetryBuilder.buildNewProjectPrompt(vault)
        assertTrue("New Project prompt must allow dpy.clear_scene()", newPrompt.contains("dpy.clear_scene()"))
        assertTrue("New Project prompt must be non-blank", newPrompt.isNotBlank())
        assertTrue("New Project prompt must not be truncated", !newPrompt.contains("[Truncated safely"))

        val editPrompt = ProjectTelemetryBuilder.buildExistingProjectEditPrompt(
            scene = scene,
            selectedNodeId = hero.id,
            activeTool = TransformTool.ROTATE,
            vaultAssets = vault
        )
        assertTrue(
            "Existing Project prompt must strictly forbid clear_scene()",
            editPrompt.contains("CRITICAL: This is an EXISTING 3D project. DO NOT call dpy.clear_scene().")
        )
        assertTrue("Existing Project prompt must include selected hero name", editPrompt.contains("Rohan_Hero"))
        assertTrue("Existing Project prompt must be non-blank", editPrompt.isNotBlank())
        assertTrue("Existing Project prompt must not be truncated", !editPrompt.contains("[Truncated safely"))

        val charPrompt = ProjectTelemetryBuilder.buildCharacterBuilderPrompt(
            scene = scene,
            selectedNodeId = hero.id,
            vaultAssets = vault
        )
        assertTrue("Character prompt must mention add_loft_limb", charPrompt.contains("add_loft_limb"))
        assertTrue("Character prompt must mention add_limb_between", charPrompt.contains("add_limb_between"))
        assertTrue("Character prompt must be non-blank", charPrompt.isNotBlank())
        assertTrue("Character prompt must not be truncated", !charPrompt.contains("[Truncated safely"))

        // Verify explicit clipboard truncation utility remains functional when invoked directly
        val huge = "X".repeat(90 * 1024)
        val capped = ProjectTelemetryBuilder.enforceClipboardLimit(huge, 48 * 1024)
        assertTrue("Enforced clipboard text must be <= 48 KB", capped.toByteArray(Charsets.UTF_8).size <= 48 * 1024)
    }

    @Test
    fun test3_skillPackageExporterCreatesValidAgentSkillsZipForAllModes() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val (scene, hero, vault) = buildRichTestScene()

        // Test EXISTING_PROJECT ZIP
        val editRes = SkillPackageExporter.exportSkillZip(
            context = context,
            scene = scene,
            mode = AiPromptMode.EXISTING_PROJECT,
            selectedNodeId = hero.id,
            activeTool = TransformTool.MOVE,
            vaultAssets = vault
        )
        assertTrue("Edit Skill ZIP export must succeed: ${editRes.error}", editRes.ok)
        assertNotNull("ZIP file must exist", editRes.zipFile)
        assertTrue("ZIP must capture 6..10 views", editRes.capturedViews.size in 6..10)

        val editEntries = readZipEntries(editRes.zipFile!!)
        assertTrue("Must contain SKILL.md", editEntries.containsKey("SKILL.md"))
        val skillMd = String(editEntries["SKILL.md"]!!, Charsets.UTF_8)
        assertTrue("SKILL.md must begin with YAML frontmatter", skillMd.startsWith("---"))
        assertTrue("SKILL.md must contain YAML name:", skillMd.contains("name:"))
        assertTrue("SKILL.md must contain YAML description:", skillMd.contains("description:"))
        assertTrue("Edit SKILL.md must forbid clear_scene()", skillMd.contains("DO NOT call dpy.clear_scene()"))

        assertTrue("Must contain references/dpy_api_full.md", editEntries.containsKey("references/dpy_api_full.md"))
        assertTrue("Must contain references/scene_manifest.json", editEntries.containsKey("references/scene_manifest.json"))
        assertTrue("Must contain references/selected_bone_map.txt", editEntries.containsKey("references/selected_bone_map.txt"))
        assertTrue("Must contain scripts/pro_examples.py", editEntries.containsKey("scripts/pro_examples.py"))

        val editImages = editEntries.keys.filter { it.startsWith("assets/views/") && it.endsWith(".jpg") }
        assertEquals("ZIP view count must match captured shots", editRes.capturedViews.size, editImages.size)
        editImages.forEach { img ->
            val bytes = editEntries[img]!!
            assertTrue("JPEG $img must be non-empty", bytes.size > 1000)
            assertEquals(0xFF.toByte(), bytes[0])
            assertEquals(0xD8.toByte(), bytes[1])
        }

        // Test CHARACTER_BUILDER ZIP includes anatomy & assembly references + 6 turnaround shots
        val charRes = SkillPackageExporter.exportSkillZip(
            context = context,
            scene = scene,
            mode = AiPromptMode.CHARACTER_BUILDER,
            selectedNodeId = hero.id,
            activeTool = TransformTool.MOVE,
            vaultAssets = vault
        )
        assertTrue("Character Skill ZIP export must succeed: ${charRes.error}", charRes.ok)
        assertEquals("Character turnaround must capture 6 shots + 1 quad contact sheet", 7, charRes.capturedViews.size)
        val charEntries = readZipEntries(charRes.zipFile!!)
        assertTrue("Must contain references/anatomy_proportions.md", charEntries.containsKey("references/anatomy_proportions.md"))
        assertTrue("Must contain references/assembly_rules.md", charEntries.containsKey("references/assembly_rules.md"))
        assertTrue("Must contain 2x2 quad contact sheet", charEntries.containsKey("assets/views/00_quad_contact_sheet.jpg"))
        assertTrue("Must contain turnaround face closeup", charEntries.containsKey("assets/views/05_face_closeup.jpg"))
    }

    @Test
    fun test4_multiAngleSnapshotPlannerCapsAt10AndAddsSmartExtraCloseups() {
        val hugeGround = SceneNode(
            name = "World_Mountain",
            nodeType = NodeType.MESH,
            mesh = PrimitiveMeshFactory.createCube(1f),
            transform = Transform3D(position = Vec3(0f, 0f, 0f), scale = Vec3(120f, 2f, 120f))
        )
        val heroes = (1..6).map { idx ->
            CharacterMeshBuilder.buildRiggedCharacterNode(
                spec = CharacterBuildSpec(name = "TinyHero_$idx")
            ).copy(
                transform = Transform3D(position = Vec3(-35f + idx * 10f, 1f, -45f))
            )
        }
        val bigScene = SceneDocument(projectName = "Vast World", nodes = listOf(hugeGround) + heroes)

        val shots = MultiAngleSnapshotRenderer.planShotList(
            scene = bigScene,
            mode = AiPromptMode.EXISTING_PROJECT,
            selectedNodeId = heroes.first().id
        )

        assertTrue("Wide + smart close-ups must include > 6 shots when tiny heroes exist", shots.size > 6)
        assertTrue("Total shots must NEVER exceed 10", shots.size <= MultiAngleSnapshotRenderer.MAX_TOTAL_SHOTS)
        assertEquals("6 wide + max 4 extra = 10 shots", 10, shots.size)
        assertTrue("Extra shots must be named *_focus_*.jpg", shots.drop(6).all { it.fileName.contains("_focus_") })
    }

    @Test
    fun test5_modularAssemblyCommandsHandleAndDidYouMeanWorkCleanly() {
        val (_, _, vault) = buildRichTestScene()
        val script = """
            import dpy
            dpy.clear_scene()
            dpy.add_loft_limb(name='Bot_Torso', rings_csv='0.7,0.22,0.16;1.1,0.28,0.20;1.35,0.24,0.18', segments=12, mirror_x=False, smooth=True, color='#38BDF8')
            dpy.add_limb_between(name='Bot_Arm_L', x1=0.25, y1=1.25, z1=0.0, x2=0.58, y2=0.85, z2=0.02, r1=0.07, r2=0.05, color='#E0AC69')
            dpy.mirror_part(source_name='Bot_Arm_L', new_name='Bot_Arm_R', axis='X')
            dpy.add_camera_shot(start_frame=0, end_frame=90, cam_x=0.0, cam_y=1.4, cam_z=4.2, target_x=0.0, target_y=1.0, target_z=0.0, fov=40.0)
            dpy.spawn_vault_asset(asset_name='Desi Warrior', node_name='Vault_Hero', x=2.5, y=0.0, z=0.0, scale=1.0)
            dpy.get_bounds(name='Bot_Torso')
            dpy.verify_assembly(prefix='Bot_')
            dpy.animate_assembly(prefix='Bot_', start_frame=0, end_frame=90, explode_dist=1.8)
            dpy.get_scene_summary()
            obj = dpy.get('Bot_Torso')
            obj.location = (0.0, 0.1, 0.0)
            obj.rotation = (0.0, 15.0, 0.0)
            obj.scale = 1.5
            obj.keyframe(frame=30)
        """.trimIndent()

        val result = DraftRigScriptEngine.runScript(
            scene = SceneDocument(),
            sourceCode = script,
            vaultAssets = vault
        )
        assertTrue("Modular modeling & handle script must pass: ${result.error}", result.ok)

        val torso = result.scene.nodes.firstOrNull { it.name == "Bot_Torso" }
        val armL = result.scene.nodes.firstOrNull { it.name == "Bot_Arm_L" }
        val armR = result.scene.nodes.firstOrNull { it.name == "Bot_Arm_R" }
        val vaultHero = result.scene.nodes.firstOrNull { it.name == "Vault_Hero" }
        assertNotNull(torso)
        assertNotNull(armL)
        assertNotNull(armR)
        assertNotNull(vaultHero)

        // Verify scalar scale auto-coercion on handle (`obj.scale = 1.5` -> 1.5, 1.5, 1.5)
        assertEquals(1.5f, torso!!.transform.scale.x, 1e-4f)
        assertEquals(1.5f, torso.transform.scale.y, 1e-4f)
        assertEquals(1.5f, torso.transform.scale.z, 1e-4f)

        // Verify NaN-free unit normals on all generated modular meshes
        listOf(torso, armL!!, armR!!).forEach { node ->
            val mesh = node.mesh!!
            assertTrue("${node.name} must have vertices", mesh.vertices.isNotEmpty())
            assertTrue("${node.name} must have indices", mesh.indices.isNotEmpty())
            for (v in mesh.vertices) {
                assertFalse("NaN vertex in ${node.name}", v.isNaN() || v.isInfinite())
            }
            var idx = 0
            while (idx + 2 < mesh.normals.size) {
                val nx = mesh.normals[idx]
                val ny = mesh.normals[idx + 1]
                val nz = mesh.normals[idx + 2]
                assertFalse("NaN normal in ${node.name}", nx.isNaN() || ny.isNaN() || nz.isNaN())
                val len = sqrt(nx * nx + ny * ny + nz * nz)
                assertTrue("Normal must be unit length in ${node.name} (got $len)", len in 0.9f..1.1f)
                idx += 3
            }
        }

        // Verify floating-gap detector flags a deliberately detached part (> 8cm gap)
        val detachedPart = SceneNode(
            name = "Bot_FloatingCrown",
            nodeType = NodeType.MESH,
            mesh = PrimitiveMeshFactory.createCube(0.2f),
            transform = Transform3D(position = Vec3(0f, 3.5f, 0f))
        )
        val audit = ModularAssemblyEngine.verifyAssembly(result.scene.nodes + detachedPart, "Bot_")
        assertFalse("verifyAssembly must flag > 8cm floating gap", audit.isClean)
        assertTrue("Audit gaps must mention Bot_FloatingCrown", audit.floatingGaps.any { it.partName == "Bot_FloatingCrown" })

        // Verify logs contain BOUNDS, verify_assembly report, and compact scene summary
        assertTrue("Logs must include BOUNDS[Bot_Torso]", result.logs.any { it.contains("BOUNDS[Bot_Torso]") })
        assertTrue("Logs must include verify_assembly report", result.logs.any { it.contains("verify_assembly('Bot_')") })
        assertTrue("Logs must include compact SCENE_ROOT_TREE summary", result.logs.any { it.contains("SCENE_ROOT_TREE") })
        assertTrue("Camera cut marker must be created at frame 0", result.scene.timeline.cameraCuts.any { it.frame == 0 })

        // Verify "Did you mean dpy.<closest>()?" hint on typo
        val badExec = NativePythonBridge.execute("import dpy\ndpy.add_limb_betwen(name='X')")
        assertFalse("Typo call must fail cleanly", badExec.ok)
        assertTrue(
            "Error must include Levenshtein hint 'Did you mean dpy.add_limb_between()?' (got: ${badExec.error})",
            badExec.error.contains("Did you mean dpy.add_limb_between()?")
        )
    }

    @Test
    fun test6_dpy174Commands4WaySyncAndUiHygieneAudit() {
        assertEquals(282, DpyApiRegistry.allCommands.size)
        assertEquals(282, DpyApiRegistry.allOps.size)
        assertEquals(DpyApiRegistry.allOps, DraftRigScriptEngine.SUPPORTED_OPS)

        val phase5Ops = setOf(
            "get_scene_summary",
            "spawn_vault_asset",
            "add_camera_shot",
            "add_loft_limb",
            "mirror_part",
            "add_limb_between",
            "get_bounds",
            "verify_assembly",
            "animate_assembly"
        )
        assertTrue(DpyApiRegistry.allOps.containsAll(phase5Ops))

        val root = projectRoot()
        val cppFile = File(root, "app/src/main/cpp/pocketpy_jni.cpp")
        assertTrue("pocketpy_jni.cpp must exist", cppFile.exists())
        val cppText = cppFile.readText()
        val bindRegex = Regex("""py_bind\(\s*dpy\s*,\s*"([^"]+)"\s*,\s*dpy_[a-zA-Z0-9_]+\s*\);""")
        val boundOps = mutableSetOf<String>()
        var bindCount = 0
        var maxSigLen = 0
        bindRegex.findAll(cppText).forEach { m ->
            bindCount++
            val sig = m.groupValues[1]
            if (sig.length > maxSigLen) maxSigLen = sig.length
            assertTrue("Signature >= 244 chars (${sig.length}): $sig", sig.length < 244)
            assertFalse("Forbidden [] default: $sig", sig.contains("=[]") || sig.contains("= []"))
            assertFalse("Forbidden {} default: $sig", sig.contains("={}") || sig.contains("= {}"))
            boundOps.add(sig.substringBefore("(").trim())
        }
        assertEquals("Zero duplicate C++ py_bind ops allowed", 282, bindCount)
        assertEquals("C++ pocketpy_jni.cpp must match DpyApiRegistry 1:1 (282 ops)", DpyApiRegistry.allOps, boundOps)
        assertTrue("Max signature length ($maxSigLen) must be < 244", maxSigLen < 244)

        // UI Hygiene Audit across all UI files
        val uiDir = File(root, "app/src/main/java/com/example/ui")
        val forbiddenBrands = listOf(
            "Gemini", "ChatGPT", "Claude", "Blender", "Prisma3D", "Pixar",
            "Maya", "Mixamo", "Unreal", "Unity", "Gaea", "Meshy",
            "MotionBricks", "GTA", "Lucia", "ZBrush"
        )
        val uiFiles = uiDir.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
        assertTrue("UI directory must contain Kotlin files", uiFiles.isNotEmpty())
        for (f in uiFiles) {
            val content = f.readText()
            assertFalse("Forbidden .blur( in ${f.name}", content.contains(".blur("))
            val rawSliderRegex = Regex("""(?<![A-Za-z0-9_])Slider\s*\(""")
            assertFalse("Forbidden raw Material Slider( in ${f.name}", rawSliderRegex.containsMatchIn(content))
            for (brand in forbiddenBrands) {
                val brandRegex = Regex("""\b${Regex.escape(brand)}\b""", RegexOption.IGNORE_CASE)
                assertFalse("Forbidden third-party brand '$brand' found in ${f.name}", brandRegex.containsMatchIn(content))
            }
        }
    }

    private fun readZipEntries(zipFile: File): Map<String, ByteArray> {
        val map = LinkedHashMap<String, ByteArray>()
        ZipInputStream(FileInputStream(zipFile)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (!entry.isDirectory) {
                    map[entry.name] = zis.readBytes()
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        return map
    }
}
