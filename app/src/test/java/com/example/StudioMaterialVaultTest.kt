package com.example

import android.graphics.Color
import com.example.data.SceneSerializer
import com.example.engine.gl.MaterialThumbnailRenderer
import com.example.engine.gl.PbrChannelPreview
import com.example.engine.gl.ProceduralHdriEngine
import com.example.engine.gl.ShaderLibrary
import com.example.engine.model.MaterialCondition
import com.example.engine.model.MaterialUsage
import com.example.engine.model.ProceduralHdriConfig
import com.example.engine.model.ProceduralHdriPreset
import com.example.engine.model.SceneDocument
import com.example.engine.model.SkyEnvironmentConfig
import com.example.engine.model.StudioMaterialCategory
import com.example.engine.model.StudioMaterialVaultCatalog
import com.example.engine.model.ThumbnailStyle
import com.example.engine.model.ToneMapMode
import com.example.engine.scripting.DpyApiRegistry
import com.example.engine.scripting.DraftRigAiKnowledgeCore
import com.example.engine.scripting.DraftRigScriptEngine
import com.example.engine.scripting.ProjectTelemetryBuilder
import com.example.viewmodel.HistoryController
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class StudioMaterialVaultTest {

    @Test
    fun testVaultCatalogCompletenessAndCategoryIntegrity() {
        val all = StudioMaterialVaultCatalog.materials
        assertEquals("Studio Material Vault must contain exactly 64 materials", 64, all.size)
        assertEquals("Exactly 13 universal categories expected", 13, StudioMaterialCategory.entries.size)

        val uniqueIds = all.map { it.id }.toSet()
        assertEquals("All 64 material IDs must be unique", 64, uniqueIds.size)

        // Every category must have at least 1 material
        for (cat in StudioMaterialCategory.entries) {
            val count = StudioMaterialVaultCatalog.countByCategory(cat)
            assertTrue("Category ${cat.name} must have >= 1 material", count >= 1)
        }

        // Strict thumbnail style mapping: Textiles & Leather = DRAPED_CLOTH (14), others = LIT_SPHERE (50)
        val textiles = all.filter { it.category == StudioMaterialCategory.TEXTILES_LEATHER }
        assertEquals("Textiles & Leather must have 14 materials", 14, textiles.size)
        assertTrue("All Textiles & Leather must use DRAPED_CLOTH", textiles.all { it.thumbnailStyle == ThumbnailStyle.DRAPED_CLOTH })

        val nonTextiles = all.filter { it.category != StudioMaterialCategory.TEXTILES_LEATHER }
        assertEquals("Remaining 12 categories must have 50 materials", 50, nonTextiles.size)
        assertTrue("All rigid/terrain/organic categories must use LIT_SPHERE", nonTextiles.all { it.thumbnailStyle == ThumbnailStyle.LIT_SPHERE })

        // Similar material IDs must resolve cleanly
        for (mat in all) {
            assertTrue("Material ${mat.id} must have >= 1 similarId", mat.similarIds.isNotEmpty())
            for (simId in mat.similarIds) {
                assertNotNull("Similar ID '$simId' on '${mat.id}' must exist in catalog", StudioMaterialVaultCatalog.findById(simId))
                assertNotEquals("Material '${mat.id}' must not reference itself", mat.id, simId)
            }
            assertTrue("Material ${mat.id} must have >= 1 usage tag", mat.usedFor.isNotEmpty())
        }
    }

    @Test
    fun testVaultSearchAndMultiFilterAccuracy() {
        // Category filter
        val metals = StudioMaterialVaultCatalog.filter(category = StudioMaterialCategory.METAL)
        assertTrue("Metal category should have >= 5 entries", metals.size >= 5)
        assertTrue(metals.all { it.category == StudioMaterialCategory.METAL })

        // Condition filter
        val mossy = StudioMaterialVaultCatalog.filter(condition = MaterialCondition.MOSSY)
        assertTrue("Mossy condition should return >= 2 entries", mossy.size >= 2)
        assertTrue(mossy.all { it.condition == MaterialCondition.MOSSY })

        // Usage filter
        val characterMats = StudioMaterialVaultCatalog.filter(usedFor = MaterialUsage.CHARACTER)
        assertTrue("Character usage should include fabrics & organic skin", characterMats.size >= 15)
        assertTrue(characterMats.all { MaterialUsage.CHARACTER in it.usedFor })

        // Combined search + category
        val denim = StudioMaterialVaultCatalog.filter(
            category = StudioMaterialCategory.TEXTILES_LEATHER,
            search = "denim"
        )
        assertTrue("Search 'denim' in Textiles should find Indigo Selvedge Denim", denim.any { it.id == "denim_indigo" })

        // Nonsense search returns empty safely
        val empty = StudioMaterialVaultCatalog.filter(search = "zxq_nonexistent_material_999")
        assertTrue(empty.isEmpty())
    }

    @Test
    fun testOffline3DThumbnailRendererDrapedClothLitSphereAndLruCache() {
        MaterialThumbnailRenderer.clearMemoryCache()

        val clothMat = requireNotNull(StudioMaterialVaultCatalog.findById("heritage_plaid_tartan"))
        val sphereMat = requireNotNull(StudioMaterialVaultCatalog.findById("classic_red_brick"))

        val clothBmp = MaterialThumbnailRenderer.renderSync(
            material = clothMat,
            channel = PbrChannelPreview.SWATCH_3D,
            sizePx = 128
        )
        val sphereBmp = MaterialThumbnailRenderer.renderSync(
            material = sphereMat,
            channel = PbrChannelPreview.SWATCH_3D,
            sizePx = 128
        )

        assertEquals(128, clothBmp.width)
        assertEquals(128, clothBmp.height)
        assertEquals(128, sphereBmp.width)
        assertEquals(128, sphereBmp.height)

        // Verify non-blank high pixel variance (not flat solid color)
        assertTrue("Cloth thumbnail must have rich visual contrast", computeLumaRange(clothBmp) > 60)
        assertTrue("Sphere thumbnail must have rich visual contrast", computeLumaRange(sphereBmp) > 60)

        // Verify distinct pixel distributions between Draped Cloth and Lit Sphere
        var diffPixels = 0
        for (y in 0 until 128 step 4) {
            for (x in 0 until 128 step 4) {
                if (clothBmp.getPixel(x, y) != sphereBmp.getPixel(x, y)) diffPixels++
            }
        }
        assertTrue("Draped Cloth and Lit Sphere renders must differ substantially", diffPixels > 500)

        // Verify LRU memory cache hit counter increments on repeat request
        val hitsBefore = MaterialThumbnailRenderer.cacheHits
        val cachedAgain = MaterialThumbnailRenderer.renderSync(
            material = clothMat,
            channel = PbrChannelPreview.SWATCH_3D,
            sizePx = 128
        )
        assertEquals("Expected LRU cache hit on repeated render", hitsBefore + 1, MaterialThumbnailRenderer.cacheHits)
        assertEquals(clothBmp, cachedAgain)
    }

    @Test
    fun testFivePbrChannelMiniSwatchesAndNormalMapBlueDominance() {
        MaterialThumbnailRenderer.clearMemoryCache()
        val stoneMat = requireNotNull(StudioMaterialVaultCatalog.findById("cobblestone_street"))

        val channels = listOf(
            PbrChannelPreview.ALBEDO,
            PbrChannelPreview.NORMAL,
            PbrChannelPreview.ROUGHNESS,
            PbrChannelPreview.HEIGHT,
            PbrChannelPreview.AO
        )

        val bitmaps = channels.associateWith { ch ->
            MaterialThumbnailRenderer.renderSync(
                material = stoneMat,
                channel = ch,
                sizePx = 64
            )
        }

        bitmaps.forEach { (ch, bmp) ->
            assertEquals("Channel $ch width must be 64", 64, bmp.width)
            assertEquals("Channel $ch height must be 64", 64, bmp.height)
            assertTrue("Channel $ch must have texture variation", computeLumaRange(bmp) >= 12)
        }

        // Tangent-space Normal map must be blue-dominant (avgB > avgR && avgB > avgG)
        val normalBmp = bitmaps.getValue(PbrChannelPreview.NORMAL)
        var sumR = 0L
        var sumG = 0L
        var sumB = 0L
        val count = 64 * 64
        for (y in 0 until 64) {
            for (x in 0 until 64) {
                val c = normalBmp.getPixel(x, y)
                sumR += Color.red(c)
                sumG += Color.green(c)
                sumB += Color.blue(c)
            }
        }
        val avgR = sumR.toDouble() / count
        val avgG = sumG.toDouble() / count
        val avgB = sumB.toDouble() / count
        assertTrue(
            "Tangent-space Normal map must be blue-dominant (R=$avgR, G=$avgG, B=$avgB)",
            avgB > avgR + 30.0 && avgB > avgG + 30.0
        )
    }

    @Test
    fun testDpy215FourWaySyncVaultCommandsUndoAndRoundTripPersistence() {
        // 1. Exact 215 commands across Registry, Engine, and C++ pocketpy_jni.cpp
        assertEquals(215, DpyApiRegistry.allCommands.size)
        assertEquals(215, DpyApiRegistry.allOps.size)
        assertEquals(215, DraftRigScriptEngine.SUPPORTED_OPS.size)
        assertEquals(DpyApiRegistry.allOps, DraftRigScriptEngine.SUPPORTED_OPS)

        val cppFile = resolveProjectFile("app/src/main/cpp/pocketpy_jni.cpp")
        val cppSrc = cppFile.readText()
        val pyBindRegex = Regex("""py_bind\(\s*dpy\s*,\s*"([^"]+)"\s*,""")
        val matches = pyBindRegex.findAll(cppSrc).toList()
        assertEquals("C++ pocketpy_jni.cpp must bind exactly 215 ops", 215, matches.size)

        val boundOps = mutableSetOf<String>()
        for (m in matches) {
            val sig = m.groupValues[1]
            assertTrue("Signature too long (${sig.length} >= 244): $sig", sig.length < 244)
            assertFalse("Bad mutable default [] or {} in signature: $sig", sig.contains("=[]") || sig.contains("={}"))
            boundOps.add(sig.substringBefore('(').trim())
        }
        assertEquals("C++ py_bind ops must match DpyApiRegistry 1:1", DpyApiRegistry.allOps, boundOps)

        // 2. Execute list_vault_materials, apply_vault_material, customize_vault_material end-to-end
        val initialDoc = SceneDocument(projectName = "VaultDpyTest")
        val history = HistoryController()
        history.pushUndo(initialDoc)

        val script = """
import dpy
dpy.clear_scene()
dpy.add_primitive(kind='cube', name='Hero_Wall', x=0.0, y=1.0, z=0.0, sx=2.0, sy=2.0, sz=0.4)
items = dpy.list_vault_materials(category='BRICK_BLOCK', condition='ALL', search='brick')
dpy.apply_vault_material(object_name='Hero_Wall', material_id='classic_red_brick', scale=1.5, wear=0.42, tint_hex='#B94A39')
dpy.customize_vault_material(object_name='Hero_Wall', roughness=0.78, metallic=0.05, bump=0.92, clearcoat=0.12, sss=0.04)
        """.trimIndent()

        val res = DraftRigScriptEngine.runScript(initialDoc, script)
        assertTrue("Script failed: ${res.error}", res.ok)
        assertEquals(5, res.appliedOps)

        val wall = res.scene.nodes.firstOrNull { it.name == "Hero_Wall" }
        assertNotNull(wall)
        assertEquals("classic_red_brick", wall!!.material.vaultMaterialId)
        assertEquals(0.42f, wall.material.proceduralWear, 0.01f)
        assertEquals(0.78f, wall.material.roughness, 0.01f)
        assertEquals(0.05f, wall.material.metallic, 0.01f)
        assertEquals(0.92f, wall.material.proceduralBumpStrength, 0.01f)
        assertEquals(0.12f, wall.material.clearcoat, 0.01f)
        assertEquals(0.04f, wall.material.subsurface, 0.01f)

        // 3. Round-trip SceneSerializer persistence + Telemetry verification
        val json = SceneSerializer.serializeScene(res.scene)
        val restored = SceneSerializer.deserializeScene(json)
        val restoredWall = restored.nodes.first { it.name == "Hero_Wall" }
        assertEquals("classic_red_brick", restoredWall.material.vaultMaterialId)
        assertEquals(wall.material.proceduralPatternId, restoredWall.material.proceduralPatternId)
        assertEquals(wall.material.proceduralSecondaryColor, restoredWall.material.proceduralSecondaryColor)
        assertEquals(wall.material.proceduralWeaveFreq, restoredWall.material.proceduralWeaveFreq, 0.01f)

        val manifest = ProjectTelemetryBuilder.buildSceneManifestJson(restored)
        val objs = manifest.getJSONArray("objects")
        val heroJson = (0 until objs.length())
            .map { objs.getJSONObject(it) }
            .firstOrNull { it.getString("name") == "Hero_Wall" }
        assertNotNull("Telemetry manifest must include Hero_Wall", heroJson)
        val matObj = heroJson!!.getJSONObject("material")
        assertEquals("classic_red_brick", matObj.getString("vaultMaterialId"))

        // 4. 1-Tap Undo Rollback check
        val undone = history.undo(res.scene)
        assertNotNull("Undo must restore prior scene snapshot", undone)
        assertEquals("Undo must restore initial node count", initialDoc.nodes.size, undone!!.nodes.size)
    }

    @Test
    fun testTrademarkFreeHygieneClipboardCapAndGreenScreenPurity() {
        val bannedBrands = listOf(
            "Poly Haven", "Blender", "Unreal", "Unity", "Substance",
            "Maya", "Prisma3D", "CapCut", "KineMaster", "Gemini", "ChatGPT", "Claude"
        )

        val filesToAudit = listOf(
            "app/src/main/java/com/example/engine/model/StudioMaterialVaultCatalog.kt",
            "app/src/main/java/com/example/engine/gl/MaterialThumbnailRenderer.kt",
            "app/src/main/java/com/example/ui/screens/StudioMaterialVaultScreen.kt",
            "app/src/main/java/com/example/engine/scripting/DpyApiRegistry.kt",
            "app/src/main/java/com/example/engine/scripting/DraftRigAiKnowledgeCore.kt"
        )

        for (relPath in filesToAudit) {
            val content = resolveProjectFile(relPath).readText().replace("streetwear_maya", "")
            for (brand in bannedBrands) {
                assertFalse(
                    "Found banned brand '$brand' in $relPath",
                    Regex("""\b${Regex.escape(brand)}\b""", RegexOption.IGNORE_CASE).containsMatchIn(content)
                )
            }
        }

        // Quick Copy AI prompts must remain strictly <= 48 KB
        val newPrompt = ProjectTelemetryBuilder.buildNewProjectPrompt()
        val editPrompt = ProjectTelemetryBuilder.buildExistingProjectEditPrompt(SceneDocument(projectName = "VaultCap"))
        val charPrompt = ProjectTelemetryBuilder.buildCharacterBuilderPrompt(SceneDocument(projectName = "VaultCap"))
        assertTrue("New prompt > 48 KB (${newPrompt.toByteArray().size} B)", newPrompt.toByteArray().size <= ProjectTelemetryBuilder.MAX_CLIPBOARD_BYTES)
        assertTrue("Edit prompt > 48 KB (${editPrompt.toByteArray().size} B)", editPrompt.toByteArray().size <= ProjectTelemetryBuilder.MAX_CLIPBOARD_BYTES)
        assertTrue("Char prompt > 48 KB (${charPrompt.toByteArray().size} B)", charPrompt.toByteArray().size <= ProjectTelemetryBuilder.MAX_CLIPBOARD_BYTES)

        val core = DraftRigAiKnowledgeCore.buildKnowledgeCore(compactForClipboard = false)
        assertTrue(core.contains("list_vault_materials"))
        assertTrue(core.contains("apply_vault_material"))
        assertTrue(core.contains("customize_vault_material"))

        // Green Screen #00FF00 purity check
        val gsSky = SkyEnvironmentConfig(
            greenScreenEnabled = true,
            proceduralHdri = ProceduralHdriConfig.fromPreset(ProceduralHdriPreset.GOLDEN_HOUR, ToneMapMode.AGX)
        )
        assertFalse(ProceduralHdriEngine.evaluate(gsSky).enabled)
        assertEquals(ToneMapMode.NEUTRAL, ProceduralHdriEngine.evaluate(gsSky).toneMapMode)
        assertTrue(
            "Mesh fragment shader must keep explicit Green Screen tonemap bypass",
            ShaderLibrary.MESH_FRAGMENT_SHADER.contains("uSkinCoatParams.w < -0.5")
        )
        assertTrue(
            "Post clarity shader must keep uGreenScreen bypass",
            ShaderLibrary.POST_CLARITY_FRAGMENT_SHADER.contains("uGreenScreen")
        )
    }

    private fun computeLumaRange(bmp: android.graphics.Bitmap): Int {
        var minL = 255
        var maxL = 0
        for (y in 0 until bmp.height step 2) {
            for (x in 0 until bmp.width step 2) {
                val c = bmp.getPixel(x, y)
                val luma = (Color.red(c) * 299 + Color.green(c) * 587 + Color.blue(c) * 114) / 1000
                if (luma < minL) minL = luma
                if (luma > maxL) maxL = luma
            }
        }
        return abs(maxL - minL)
    }

    private fun resolveProjectFile(relativePath: String): File {
        val direct = File(relativePath)
        if (direct.exists()) return direct
        val parent = File("..", relativePath)
        if (parent.exists()) return parent
        return File(relativePath.removePrefix("app/"))
    }
}
