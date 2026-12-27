package com.example.engine.io

import com.example.engine.model.SceneDocument
import com.example.engine.scripting.DraftRigScriptEngine
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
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
class Phase10BIndustryFormatsTest {

    private fun projectRoot(): File {
        val cwd = File(System.getProperty("user.dir") ?: ".")
        return if (File(cwd, "app/src/main").exists()) cwd else cwd.parentFile ?: cwd
    }

    private fun buildAsciiFbxPyramid(): String = """
        ; FBX 7.4.0 project file
        Objects:  {
            Geometry: 1001, "Geometry::Pyramid", "Mesh" {
                Vertices: *15 {
                    a: -0.5,0.0,-0.5, 0.5,0.0,-0.5, 0.5,0.0,0.5, -0.5,0.0,0.5, 0.0,1.0,0.0
                }
                PolygonVertexIndex: *16 {
                    a: 0,1,2,-4, 0,4,-2, 1,4,-3, 2,4,-4, 3,4,-1
                }
            }
        }
    """.trimIndent()

    private fun buildTwoPartScene(): SceneDocument {
        val script = """
            import dpy
            dpy.box(1.0, 0.5, 1.0, pos=(0.0, 0.25, 0.0), name='BaseBlock') | dpy.mat('#38BDF8', roughness=0.35, metallic=0.6)
            dpy.box(0.4, 0.8, 0.4, pos=(0.0, 0.9, 0.0), name='TowerPart') | dpy.mat('#EF4444', roughness=0.65, metallic=0.1)
        """.trimIndent()
        val res = DraftRigScriptEngine.runScript(SceneDocument(), script)
        assertTrue("Scene build failed: ${res.error}", res.ok)
        return res.scene
    }

    @Test
    fun exportUsdzProducesValid64ByteAlignedUncompressedArchiveWithUsdaPbr() {
        val doc = buildTwoPartScene()
        val outFile = File.createTempFile("p10b_test_", ".usdz")
        try {
            val res = UsdzAnd3mfExporter.exportUsdz(doc.nodes, outFile)
            assertTrue("USDZ export failed: ${res.error}", res.ok)
            assertTrue("USDZ must be 64-byte aligned", res.aligned64)
            assertTrue("verifyUsdz64ByteAlignment must return true", UsdzAnd3mfExporter.verifyUsdz64ByteAlignment(outFile))
            assertEquals(2, res.meshCount)
            assertTrue(res.triangleCount > 0)
            assertTrue(outFile.length() > 200L)

            ZipFile(outFile).use { zf ->
                val entry = zf.getEntry("scene.usda")
                assertNotNull("scene.usda entry must exist", entry)
                assertEquals("scene.usda must be STORED (uncompressed)", ZipEntry.STORED, entry!!.method)
                val usda = zf.getInputStream(entry).bufferedReader(Charsets.UTF_8).readText()
                assertTrue("Missing #usda 1.0 header", usda.startsWith("#usda 1.0"))
                assertTrue("Missing upAxis = Y", usda.contains("upAxis = \"Y\""))
                assertTrue("Missing UsdPreviewSurface", usda.contains("UsdPreviewSurface"))
                assertTrue("Missing faceVertexIndices", usda.contains("faceVertexIndices"))
                assertTrue("Missing points array", usda.contains("point3f[] points"))
                assertTrue("Missing BaseBlock mesh", usda.contains("def Mesh \"BaseBlock\""))
                assertTrue("Missing TowerPart mesh", usda.contains("def Mesh \"TowerPart\""))
            }
        } finally {
            outFile.delete()
        }
    }

    @Test
    fun export3mfProducesValidOpcZipWithMultiObjectMillimeterScaling() {
        val doc = buildTwoPartScene()
        val outFile = File.createTempFile("p10b_test_", ".3mf")
        try {
            val res = UsdzAnd3mfExporter.export3mf(doc.nodes, outFile, unit = "millimeter")
            assertTrue("3MF export failed: ${res.error}", res.ok)
            assertEquals("millimeter", res.unit)
            assertEquals(2, res.meshCount)

            ZipFile(outFile).use { zf ->
                assertNotNull("[Content_Types].xml missing", zf.getEntry("[Content_Types].xml"))
                assertNotNull("_rels/.rels missing", zf.getEntry("_rels/.rels"))
                val modelEntry = zf.getEntry("3D/3dmodel.model")
                assertNotNull("3D/3dmodel.model missing", modelEntry)
                val xml = zf.getInputStream(modelEntry!!).bufferedReader(Charsets.UTF_8).readText()
                assertTrue("unit must be millimeter", xml.contains("unit=\"millimeter\""))
                assertTrue("basematerials missing", xml.contains("<basematerials id=\"1\">"))
                assertEquals("Expected 2 <object> entries", 2, Regex("<object\\s").findAll(xml).count())
                assertEquals("Expected 2 <item> entries", 2, Regex("<item\\s").findAll(xml).count())
                // BaseBlock is 1.0m wide (-0.5..0.5) => -500..500 in mm
                assertTrue("Expected x=\"500.0000\" mm coordinate in 3MF XML", xml.contains("x=\"500.0000\""))
                assertTrue("Expected x=\"-500.0000\" mm coordinate in 3MF XML", xml.contains("x=\"-500.0000\""))
            }
        } finally {
            outFile.delete()
        }
    }

    @Test
    fun export3mfSupportsCentimeterMeterAndInchUnits() {
        val doc = buildTwoPartScene()
        val cases = listOf(
            "centimeter" to "x=\"50.0000\"",
            "meter" to "x=\"0.5000\"",
            "inch" to "x=\"19.6850\""
        )
        for ((unit, expectedToken) in cases) {
            val outFile = File.createTempFile("p10b_${unit}_", ".3mf")
            try {
                val res = UsdzAnd3mfExporter.export3mf(doc.nodes, outFile, unit = unit)
                assertTrue("3MF export failed for $unit: ${res.error}", res.ok)
                assertEquals(unit, res.unit)
                ZipFile(outFile).use { zf ->
                    val xml = zf.getInputStream(zf.getEntry("3D/3dmodel.model")!!).bufferedReader(Charsets.UTF_8).readText()
                    assertTrue("Missing unit=\"$unit\"", xml.contains("unit=\"$unit\""))
                    assertTrue("Missing expected scaled coord $expectedToken for $unit", xml.contains(expectedToken))
                }
            } finally {
                outFile.delete()
            }
        }
    }

    @Test
    fun importFbxAsciiFallbackParsesTriangulatedMeshAndScaleCleanly() {
        val fbxBytes = buildAsciiFbxPyramid().toByteArray(Charsets.UTF_8)
        val res = NativeFbxImportBridge.importFbxBytes(fbxBytes, scale = 2.0f, namePrefix = "Ext")
        assertTrue("ASCII FBX import failed: ${res.error}", res.ok)
        assertEquals(1, res.meshCount)
        // Base quad (2 tris) + 4 side tris = 6 tris
        assertEquals(6, res.triangleCount)
        val node = res.nodes.first()
        assertEquals("Ext_Pyramid", node.name)
        val mesh = node.mesh!!
        assertEquals(5, mesh.vertexCount)
        val bounds = mesh.computeLocalBounds()
        assertEquals(2.0f, bounds.max.x - bounds.min.x, 0.02f)
        assertEquals(2.0f, bounds.max.y - bounds.min.y, 0.02f)
        assertEquals(2.0f, bounds.max.z - bounds.min.z, 0.02f)
        for (n in mesh.normals) {
            assertTrue("Normal must be finite", n.isFinite())
        }
    }

    @Test
    fun scriptEngineEndToEndGearToUsdzAnd3mfExportsSuccessfully() {
        val tempUsdz = File.createTempFile("p10b_gear_", ".usdz")
        val temp3mf = File.createTempFile("p10b_gear_", ".3mf")
        try {
            val usdzPath = tempUsdz.absolutePath.replace("\\", "/")
            val mfPath = temp3mf.absolutePath.replace("\\", "/")
            val script = """
                import dpy
                g = (
                    dpy.gear(teeth=16, module=0.05, height=0.14, bore=0.12, name='ExportGear')
                    | dpy.mat('#94A3B8', surface='brushed_metal')
                    | dpy.align('y', dpy.MIN, 0.0)
                )
                dpy.export_usdz('$usdzPath')
                dpy.export_3mf('$mfPath', unit='millimeter')
            """.trimIndent()
            val res = DraftRigScriptEngine.runScript(SceneDocument(), script)
            assertTrue("End-to-end export script failed: ${res.error}", res.ok)
            assertTrue("Expected EXPORT_USDZ[OK] log: ${res.logs}", res.logs.any { it.startsWith("EXPORT_USDZ[OK]:") })
            assertTrue("Expected EXPORT_3MF[OK] log: ${res.logs}", res.logs.any { it.startsWith("EXPORT_3MF[OK]:") })
            assertTrue("USDZ file must be non-empty", tempUsdz.exists() && tempUsdz.length() > 100L)
            assertTrue("USDZ must be 64-byte aligned", UsdzAnd3mfExporter.verifyUsdz64ByteAlignment(tempUsdz))
            assertTrue("3MF file must be non-empty", temp3mf.exists() && temp3mf.length() > 100L)
        } finally {
            tempUsdz.delete()
            temp3mf.delete()
        }
    }

    @Test
    fun scriptEngineImportFbxAddsImportedMeshNodesToScene() {
        val tempFbx = File.createTempFile("p10b_imp_", ".fbx")
        try {
            tempFbx.writeText(buildAsciiFbxPyramid(), Charsets.UTF_8)
            val fbxPath = tempFbx.absolutePath.replace("\\", "/")
            val script = """
                import dpy
                dpy.import_fbx('$fbxPath', scale=1.5, name_prefix='Imp')
            """.trimIndent()
            val res = DraftRigScriptEngine.runScript(SceneDocument(), script)
            assertTrue("Script import_fbx failed: ${res.error}", res.ok)
            assertTrue("Expected IMPORT_FBX[OK] log: ${res.logs}", res.logs.any { it.startsWith("IMPORT_FBX[OK]:") })
            val added = res.scene.nodes.firstOrNull { it.name == "Imp_Pyramid" }
            assertNotNull("Imported node Imp_Pyramid must exist in scene", added?.mesh)
            assertEquals(6, added!!.mesh!!.triangleCount)
        } finally {
            tempFbx.delete()
        }
    }

    @Test
    fun exportUsdzAnd3mfHandleEmptySceneGracefullyWithoutCrash() {
        val tempUsdz = File.createTempFile("p10b_empty_", ".usdz")
        val temp3mf = File.createTempFile("p10b_empty_", ".3mf")
        try {
            val uRes = UsdzAnd3mfExporter.exportUsdz(emptyList(), tempUsdz)
            val mRes = UsdzAnd3mfExporter.export3mf(emptyList(), temp3mf, unit = "millimeter")
            assertFalse("Empty USDZ export should return ok=false", uRes.ok)
            assertFalse("Empty 3MF export should return ok=false", mRes.ok)
            assertNotNull(uRes.error)
            assertNotNull(mRes.error)
        } finally {
            tempUsdz.delete()
            temp3mf.delete()
        }
    }

    @Test
    fun phase10BGuardrailsPreserveApiSyncSkillsAndNoBrandNames() {
        val root = projectRoot()
        val cppJni = File(root, "app/src/main/cpp/pocketpy_jni.cpp").readText()
        val fbxCpp = File(root, "app/src/main/cpp/fbx_importer.cpp").readText()
        val cmake = File(root, "app/src/main/cpp/CMakeLists.txt").readText()
        val coreFile = File(root, "app/src/main/java/com/example/engine/scripting/DraftRigAiKnowledgeCore.kt")
        val skillsFile = File(root, "app/src/main/java/com/example/engine/io/ModularSubSkillsBuilder.kt")
        val exporterFile = File(root, "app/src/main/java/com/example/engine/io/UsdzAnd3mfExporter.kt")

        val pyBindCount = Regex("""\bpy_bind\(""").findAll(cppJni).count()
        assertEquals("Must preserve exactly 280 py_bind calls", 280, pyBindCount)
        for (fn in listOf("def import_fbx(", "def export_usdz(", "def export_3mf(")) {
            assertTrue("pocketpy_jni.cpp missing $fn", cppJni.contains(fn))
        }
        assertTrue("CMakeLists.txt missing ufbx v0.25.0", cmake.contains("v0.25.0"))
        assertTrue("CMakeLists.txt missing fbx_importer.cpp", cmake.contains("fbx_importer.cpp"))
        assertTrue("fbx_importer.cpp missing JNI export", fbxCpp.contains("Java_com_example_engine_io_NativeFbxImportBridge_nativeLoadFbxBytes"))
        assertEquals("Must keep exactly 11 modular sub-skills", 11, ModularSubSkillsBuilder.buildAll().size)

        val coreText = coreFile.readText()
        assertTrue(
            "Knowledge core must include <UNIVERSAL_INDUSTRY_FORMATS>",
            coreText.contains("<UNIVERSAL_INDUSTRY_FORMATS>")
        )
        assertTrue(coreText.contains("dpy.import_fbx"))
        assertTrue(coreText.contains("dpy.export_usdz"))
        assertTrue(coreText.contains("dpy.export_3mf"))

        val banned = listOf("blender", "pixar", "disney", "dreamworks", "ghibli", "maya", "houdini", "zbrush")
        val scan = (coreText + "\n" + skillsFile.readText() + "\n" + fbxCpp + "\n" + exporterFile.readText()).lowercase()
        val hits = banned.filter { Regex("""\b$it\b""").containsMatchIn(scan) }
        assertTrue("Unexpected brand hits found: $hits", hits.isEmpty())
    }
}
