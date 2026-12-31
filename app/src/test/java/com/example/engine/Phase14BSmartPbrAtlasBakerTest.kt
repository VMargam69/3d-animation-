package com.example.engine

import com.example.engine.gl.NativeSmartPbrAtlasBridge
import com.example.engine.gl.NativeSmartPbrAtlasBridge.SmartPbrPreset
import com.example.engine.model.MeshData
import com.example.engine.model.NodeType
import com.example.engine.model.PrimitiveKind
import com.example.engine.model.PrimitiveMeshFactory
import com.example.engine.model.SceneDocument
import com.example.engine.model.SceneNode
import com.example.engine.model.Transform3D
import com.example.engine.scripting.DpyApiRegistry
import com.example.engine.scripting.DraftRigAiKnowledgeCore
import com.example.engine.scripting.DraftRigScriptEngine
import com.example.engine.scripting.NativePythonBridge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.nio.ByteBuffer

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase14BSmartPbrAtlasBakerTest {

    private fun projectRoot(): File {
        val cwd = File(System.getProperty("user.dir") ?: ".")
        return if (File(cwd, "app/src/main").exists()) cwd else cwd.parentFile ?: cwd
    }

    private fun buildUvSphere(radius: Float = 0.6f): MeshData {
        return PrimitiveMeshFactory.createPrimitive(PrimitiveKind.UV_SPHERE).let { base ->
            val scaled = FloatArray(base.vertices.size) { base.vertices[it] * radius }
            base.copy(vertices = scaled)
        }
    }

    private fun avgChannel(argb: IntArray, shift: Int, maskAlpha: Boolean = true): Float {
        var sum = 0.0
        var cnt = 0
        for (px in argb) {
            if (maskAlpha && ((px ushr 24) and 0xFF) == 0) continue
            sum += ((px ushr shift) and 0xFF) / 255.0
            cnt++
        }
        return if (cnt > 0) (sum / cnt).toFloat() else 0f
    }

    @Test
    fun allNinePresetsBakeNonEmptyAndAliasParsingWorks() {
        assertEquals(SmartPbrPreset.SKIN_PRO, SmartPbrPreset.fromString("skin"))
        assertEquals(SmartPbrPreset.DENIM_STITCH, SmartPbrPreset.fromString("fabric"))
        assertEquals(SmartPbrPreset.HAIR_STRANDS, SmartPbrPreset.fromString("hair"))
        assertEquals(SmartPbrPreset.LEATHER_WEAR, SmartPbrPreset.fromString("leather"))
        assertEquals(SmartPbrPreset.WOOD_BARK, SmartPbrPreset.fromString("wood"))
        assertEquals(SmartPbrPreset.BRICK_MORTAR, SmartPbrPreset.fromString("masonry"))
        assertEquals(SmartPbrPreset.ROCK_MOSS, SmartPbrPreset.fromString("stone"))
        assertEquals(SmartPbrPreset.TERRAIN_BIOME, SmartPbrPreset.fromString("landscape"))
        assertEquals(SmartPbrPreset.BRUSHED_METAL, SmartPbrPreset.fromString("armor"))

        val mesh = buildUvSphere()
        for (preset in SmartPbrPreset.entries) {
            val res = NativeSmartPbrAtlasBridge.bakeSmartPbrAtlas(
                vertices = mesh.vertices,
                normals = mesh.normals,
                uvs = mesh.uvs,
                indices = mesh.indices,
                resolution = 64,
                preset = preset,
                gutterPx = 4
            )
            assertEquals(64, res.resolution)
            assertEquals(64 * 64, res.albedoArgb.size)
            assertEquals(64 * 64, res.normalArgb.size)
            assertEquals(64 * 64, res.roughnessArgb.size)
            assertEquals(64 * 64, res.metallicArgb.size)
            assertEquals(64 * 64, res.heightArgb.size)
            assertTrue("Preset ${preset.slug} filledTexels should be > 0", res.filledTexels > 500)
        }
    }

    @Test
    fun metallicAndRoughnessBandsMatchPhysicalPresets() {
        val mesh = buildUvSphere()
        val skin = NativeSmartPbrAtlasBridge.bakeSmartPbrAtlas(
            vertices = mesh.vertices, normals = mesh.normals, uvs = mesh.uvs, indices = mesh.indices,
            resolution = 64, preset = SmartPbrPreset.SKIN_PRO, gutterPx = 2
        )
        val denim = NativeSmartPbrAtlasBridge.bakeSmartPbrAtlas(
            vertices = mesh.vertices, normals = mesh.normals, uvs = mesh.uvs, indices = mesh.indices,
            resolution = 64, preset = SmartPbrPreset.DENIM_STITCH, gutterPx = 2
        )
        val metal = NativeSmartPbrAtlasBridge.bakeSmartPbrAtlas(
            vertices = mesh.vertices, normals = mesh.normals, uvs = mesh.uvs, indices = mesh.indices,
            resolution = 64, preset = SmartPbrPreset.BRUSHED_METAL, gutterPx = 2
        )

        val skinMet = avgChannel(skin.metallicArgb, 16)
        val denimMet = avgChannel(denim.metallicArgb, 16)
        val metalMet = avgChannel(metal.metallicArgb, 16)
        assertTrue("skin metallic should be near 0, got $skinMet", skinMet < 0.05f)
        assertTrue("denim metallic should be near 0, got $denimMet", denimMet < 0.05f)
        assertTrue("brushed_metal metallic should be > 0.70, got $metalMet", metalMet > 0.70f)

        val skinRgh = avgChannel(skin.roughnessArgb, 16)
        val denimRgh = avgChannel(denim.roughnessArgb, 16)
        val metalRgh = avgChannel(metal.roughnessArgb, 16)
        assertTrue("Expected metalRgh ($metalRgh) < skinRgh ($skinRgh) < denimRgh ($denimRgh)", metalRgh < skinRgh && skinRgh < denimRgh)
    }

    @Test
    fun skinProShowsSubsurfaceAndMicroVariation() {
        val mesh = buildUvSphere()
        val res = NativeSmartPbrAtlasBridge.bakeSmartPbrAtlas(
            vertices = mesh.vertices, normals = mesh.normals, uvs = mesh.uvs, indices = mesh.indices,
            resolution = 64, preset = SmartPbrPreset.SKIN_PRO, wearStrength = 0.4f, aoStrength = 0.6f, gutterPx = 0
        )
        val uniqueColors = res.albedoArgb.filter { ((it ushr 24) and 0xFF) > 0 }.toSet()
        assertTrue("Expected rich non-flat skin shading, unique colors=${uniqueColors.size}", uniqueColors.size > 40)
    }

    @Test
    fun denimStitchStaysInMatteFabricRoughnessBand() {
        val mesh = buildUvSphere()
        val res = NativeSmartPbrAtlasBridge.bakeSmartPbrAtlas(
            vertices = mesh.vertices, normals = mesh.normals, uvs = mesh.uvs, indices = mesh.indices,
            resolution = 64, preset = SmartPbrPreset.DENIM_STITCH, stitchStrength = 0.8f, gutterPx = 0
        )
        val rghVals = res.roughnessArgb.filter { ((it ushr 24) and 0xFF) > 0 }.map { ((it ushr 16) and 0xFF) / 255f }
        assertTrue("Expected denim roughness values", rghVals.isNotEmpty())
        val minR = rghVals.minOrNull()!!
        val maxR = rghVals.maxOrNull()!!
        assertTrue("denim min roughness should be >= 0.70, got $minR", minR >= 0.70f)
        assertTrue("denim max roughness should be <= 0.96, got $maxR", maxR <= 0.96f)
    }

    @Test
    fun highToLowPolyBvhNormalTransferModulatesNormalMap() {
        val lp = MeshData(
            vertices = floatArrayOf(
                -0.5f, -0.5f, 0f,
                0.5f, -0.5f, 0f,
                0.5f, 0.5f, 0f,
                -0.5f, 0.5f, 0f
            ),
            normals = floatArrayOf(
                0f, 0f, 1f,
                0f, 0f, 1f,
                0f, 0f, 1f,
                0f, 0f, 1f
            ),
            uvs = floatArrayOf(
                0.15f, 0.15f,
                0.85f, 0.15f,
                0.85f, 0.85f,
                0.15f, 0.85f
            ),
            indices = intArrayOf(0, 1, 2, 0, 2, 3)
        )
        val hp = lp.copy(
            vertices = floatArrayOf(
                -0.6f, -0.6f, 0.02f,
                0.6f, -0.6f, 0.02f,
                0.6f, 0.6f, 0.02f,
                -0.6f, 0.6f, 0.02f
            ),
            normals = floatArrayOf(
                0.55f, 0.25f, 0.80f,
                0.55f, 0.25f, 0.80f,
                0.55f, 0.25f, 0.80f,
                0.55f, 0.25f, 0.80f
            )
        )
        val noHp = NativeSmartPbrAtlasBridge.bakeSmartPbrAtlas(
            vertices = lp.vertices, normals = lp.normals, uvs = lp.uvs, indices = lp.indices,
            resolution = 64, preset = SmartPbrPreset.ROCK_MOSS, gutterPx = 0
        )
        val withHp = NativeSmartPbrAtlasBridge.bakeSmartPbrAtlas(
            vertices = lp.vertices, normals = lp.normals, uvs = lp.uvs, indices = lp.indices,
            resolution = 64, preset = SmartPbrPreset.ROCK_MOSS, gutterPx = 0,
            hpVertices = hp.vertices, hpNormals = hp.normals, hpIndices = hp.indices
        )
        var diffPixels = 0
        for (i in noHp.normalArgb.indices) {
            if (noHp.normalArgb[i] != withHp.normalArgb[i]) diffPixels++
        }
        assertTrue("High-poly BVH normal transfer should alter normal map pixels, got $diffPixels", diffPixels > 100)
        val center = withHp.normalArgb[32 * 64 + 32]
        val nz = (center and 0xFF) / 255f * 2f - 1f
        assertTrue("Tangent-space normal Z should stay positive, got $nz", nz > 0.2f)
    }

    @Test
    fun eightPixelGutterDilationFillsBorderOutsideIsland() {
        val quad = MeshData(
            vertices = floatArrayOf(-0.5f, -0.5f, 0f, 0.5f, -0.5f, 0f, 0.5f, 0.5f, 0f, -0.5f, 0.5f, 0f),
            normals = floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f, 0f, 0f, 1f, 0f, 0f, 1f),
            uvs = floatArrayOf(0.25f, 0.25f, 0.75f, 0.25f, 0.75f, 0.75f, 0.25f, 0.75f),
            indices = intArrayOf(0, 1, 2, 0, 2, 3)
        )
        val res = NativeSmartPbrAtlasBridge.bakeSmartPbrAtlas(
            vertices = quad.vertices, normals = quad.normals, uvs = quad.uvs, indices = quad.indices,
            resolution = 64, preset = SmartPbrPreset.BRICK_MORTAR, gutterPx = 8
        )
        assertTrue("Expected dilatedTexels > 0, got ${res.dilatedTexels}", res.dilatedTexels > 400)
        val dilatedPx = res.albedoArgb[32 * 64 + 14]
        assertTrue("Gutter texel should be opaque after 8px dilation", ((dilatedPx ushr 24) and 0xFF) == 0xFF)
    }

    @Test
    fun scriptEngineWritesFiveValidPngsAndHandlesMissingUvs() {
        val script = """
            import dpy
            dpy.clear_scene()
            dpy.add_primitive(kind='sphere', name='Hero_Head', pos=(0.0, 1.0, 0.0), scale=(0.4, 0.4, 0.4))
            dpy.bake_pbr_atlas(name='Hero_Head', preset='skin_pro', resolution=64, color='#EAB89B', wear=0.35, ao_strength=0.55)
        """.trimIndent()
        val result = DraftRigScriptEngine.runScript(SceneDocument(), script)
        assertTrue("Expected script success, got error=${result.error}\nlogs=${result.logs}", result.ok)
        val headNode = result.scene.nodes.firstOrNull { it.name == "Hero_Head" }
        assertNotNull("Expected Hero_Head node", headNode)
        val mat = headNode!!.material
        assertEquals(1.0f, mat.normalStrength, 1e-4f)
        assertEquals(0.55f, mat.aoStrength, 1e-4f)

        val pngPaths = listOf(mat.texturePath, mat.normalMapPath, mat.roughnessMapPath, mat.metallicMapPath, mat.heightMapPath)
        val pngMagic = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        for (p in pngPaths) {
            assertNotNull("Expected non-null PNG path on material", p)
            val f = File(p!!)
            assertTrue("Expected PNG file to exist: $p", f.exists() && f.length() > 64)
            val bytes = f.readBytes()
            for (i in pngMagic.indices) {
                assertEquals("PNG header mismatch at byte $i for $p", pngMagic[i], bytes[i])
            }
            val w = ByteBuffer.wrap(bytes, 16, 4).int
            val h = ByteBuffer.wrap(bytes, 20, 4).int
            assertEquals("PNG width mismatch", 64, w)
            assertEquals("PNG height mismatch", 64, h)
            val txt = String(bytes, Charsets.ISO_8859_1)
            assertTrue("PNG missing IHDR", txt.contains("IHDR"))
            assertTrue("PNG missing IDAT", txt.contains("IDAT"))
            assertTrue("PNG missing IEND", txt.contains("IEND"))
        }

        val bareMesh = MeshData(
            vertices = floatArrayOf(-0.5f, 0f, -0.5f, 0.5f, 0f, -0.5f, 0f, 0f, 0.5f),
            normals = floatArrayOf(0f, 1f, 0f, 0f, 1f, 0f, 0f, 1f, 0f),
            uvs = FloatArray(0),
            indices = intArrayOf(0, 1, 2)
        )
        val bareNode = SceneNode(
            name = "NoUv_Tri",
            nodeType = NodeType.MESH,
            primitiveKind = PrimitiveKind.CUSTOM,
            transform = Transform3D(),
            mesh = bareMesh
        )
        val bareResult = DraftRigScriptEngine.runScript(
            SceneDocument(nodes = listOf(bareNode)),
            "import dpy\ndpy.bake_pbr_atlas(name='NoUv_Tri', preset='rock_moss', resolution=64)"
        )
        assertTrue("Expected missing-UV bake success, got ${bareResult.error}", bareResult.ok)
        val updatedBare = bareResult.scene.nodes.first { it.name == "NoUv_Tri" }
        assertNotNull(updatedBare.material.texturePath)
        assertTrue("Auto-generated UVs should be stored", updatedBare.mesh!!.uvs.size == 6)
    }

    @Test
    fun fourWayDpyParityAndDocsIncludeBakePbrAtlas() {
        assertEquals(285, DpyApiRegistry.allCommands.size)
        assertEquals(285, DpyApiRegistry.allOps.size)
        assertEquals(285, DraftRigScriptEngine.SUPPORTED_OPS.size)
        assertTrue("Registry missing bake_pbr_atlas", DpyApiRegistry.allOps.contains("bake_pbr_atlas"))
        assertTrue("SUPPORTED_OPS missing bake_pbr_atlas", DraftRigScriptEngine.SUPPORTED_OPS.contains("bake_pbr_atlas"))

        val spec = DpyApiRegistry.allCommands.first { it.op == "bake_pbr_atlas" }
        assertTrue("bake_pbr_atlas signature too long: ${spec.signature.length}", spec.signature.length <= 244)

        val coreText = DraftRigAiKnowledgeCore.buildKnowledgeCore(emptyList(), compactForClipboard = false, includePromptFooter = false)
        assertTrue("KnowledgeCore should document bake_pbr_atlas", coreText.contains("bake_pbr_atlas"))
        assertTrue("KnowledgeCore should report 285 APIs", coreText.contains("285 APIs"))

        val root = projectRoot()
        val subSkillsText = File(root, "app/src/main/java/com/example/engine/io/ModularSubSkillsBuilder.kt").readText()
        assertTrue("ModularSubSkillsBuilder missing bake_pbr_atlas", subSkillsText.contains("bake_pbr_atlas"))

        val pyBridgeText = File(root, "app/src/main/java/com/example/engine/scripting/NativePythonBridge.kt").readText()
        assertTrue("NativePythonBridge missing bake_pbr_atlas", pyBridgeText.contains("\"bake_pbr_atlas\""))

        val jniText = File(root, "app/src/main/cpp/pocketpy_jni.cpp").readText()
        val bindMatches = Regex("""py_bind\(\s*dpy\s*,\s*"([^"]+)"""").findAll(jniText).toList()
        assertEquals(285, bindMatches.size)
        val maxBindLen = bindMatches.maxOf { it.groupValues[1].length }
        assertTrue("Max py_bind signature len=$maxBindLen exceeds 244", maxBindLen <= 244)
        assertFalse(
            "Duplicate py_bind op names found",
            bindMatches.map { it.groupValues[1].substringBefore('(') }.let { it.size != it.toSet().size }
        )

        val cmd = NativePythonBridge.execute("import dpy\ndpy.bake_pbr_atlas(name='X', preset='brushed_metal', resolution=128)")
        assertTrue("NativePythonBridge fallback should parse bake_pbr_atlas: ${cmd.error}", cmd.ok && cmd.commands.any { it.optString("op") == "bake_pbr_atlas" })
    }
}
