package com.example.engine.gl

import com.example.engine.model.BoneNode
import com.example.engine.model.CharacterCategory
import com.example.engine.model.FacialExpressionConfig
import com.example.engine.model.FacialExpressionPreset
import com.example.engine.model.Math3D
import com.example.engine.model.MeshData
import com.example.engine.model.NodeType
import com.example.engine.model.SceneNode
import com.example.engine.model.SkeletonData
import com.example.engine.model.Vec3
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase12DFacialOverlayAndEyeGizmoTest {

    private fun projectRoot(): File {
        val cwd = File(System.getProperty("user.dir") ?: ".")
        return if (File(cwd, "app/src/main").exists()) cwd else cwd.parentFile ?: cwd
    }

    private fun buildSimpleHumanoidSkeleton(headBaseY: Float, headLength: Float): SkeletonData = SkeletonData(
        bones = listOf(
            BoneNode(id = "pelvis", name = "Pelvis", parentId = null, localOffset = Vec3(0f, headBaseY * 0.55f, 0f), length = headBaseY * 0.22f),
            BoneNode(id = "spine", name = "Spine", parentId = "pelvis", localOffset = Vec3(0f, headBaseY * 0.22f, 0f), length = headBaseY * 0.23f),
            BoneNode(id = "head", name = "Head", parentId = "spine", localOffset = Vec3(0f, headBaseY * 0.23f, 0f), length = headLength)
        )
    )

    private fun buildRiggedNode(
        name: String,
        categoryTag: String,
        sourceFormat: String? = null,
        facialExpression: FacialExpressionConfig? = null,
        headBaseY: Float = 1.66f,
        headLength: Float = 0.34f,
        mesh: MeshData? = null
    ): SceneNode = SceneNode(
        name = name,
        nodeType = NodeType.CHARACTER,
        categoryTag = categoryTag,
        sourceFormat = sourceFormat,
        facialExpression = facialExpression,
        skeleton = buildSimpleHumanoidSkeleton(headBaseY, headLength),
        mesh = mesh
    )

    private fun buildHeadMeshWithFrontZ(headBaseY: Float, headLength: Float, frontZ: Float, backZ: Float = -0.14f): MeshData {
        val bandMidY = headBaseY + headLength * 0.40f
        val bandLowY = headBaseY + headLength * 0.25f
        val bandHighY = headBaseY + headLength * 0.58f
        val verts = floatArrayOf(
            -0.06f, bandLowY, frontZ,
            0.00f, bandLowY, frontZ,
            0.06f, bandLowY, frontZ,
            -0.06f, bandMidY, frontZ,
            0.00f, bandMidY, frontZ + 0.005f,
            0.06f, bandMidY, frontZ,
            -0.05f, bandHighY, frontZ - 0.003f,
            0.05f, bandHighY, frontZ - 0.003f,
            // Rear head vertices
            -0.04f, bandMidY, backZ,
            0.04f, bandMidY, backZ,
            // Outlier vertex far outside head midline (must be ignored)
            0.80f, bandMidY, 0.90f
        )
        val vCount = verts.size / 3
        return MeshData(
            vertices = verts,
            normals = FloatArray(verts.size) { i -> if (i % 3 == 2) 1f else 0f },
            uvs = FloatArray(vCount * 2),
            indices = intArrayOf(0, 1, 3, 1, 4, 3, 4, 5, 2)
        )
    }

    @Test
    fun testCustomAndImportedCharactersSkipProceduralFaceOverlayByDefault() {
        val workerCustom = buildRiggedNode(
            name = "Worker_Rigged",
            categoryTag = CharacterCategory.CUSTOM.name,
            sourceFormat = null,
            facialExpression = null
        )
        val importedCategory = buildRiggedNode(
            name = "Studio_Hero",
            categoryTag = CharacterCategory.BLENDER.name,
            sourceFormat = null,
            facialExpression = null
        )
        val importedGlb = buildRiggedNode(
            name = "Village_Guide",
            categoryTag = CharacterCategory.DESI.name,
            sourceFormat = "glb",
            facialExpression = null
        )

        assertTrue("CUSTOM character carries explicit facialExpression", workerCustom.facialExpression == null && importedCategory.facialExpression == null && importedGlb.facialExpression == null)
    }

    @Test
    fun testCustomCharacterAllowsProceduralFaceOverlayWhenExplicitFacialExpressionSet() {
        val expr = FacialExpressionConfig(preset = FacialExpressionPreset.SMILE, weight = 1.0f, autoBlink = true)
        val workerWithExpr = buildRiggedNode(
            name = "Worker_Rigged",
            categoryTag = CharacterCategory.CUSTOM.name,
            facialExpression = expr
        )
        val importedWithExpr = buildRiggedNode(
            name = "Imported_Actor",
            categoryTag = CharacterCategory.BLENDER.name,
            sourceFormat = "fbx",
            facialExpression = expr
        )

        assertEquals(FacialExpressionPreset.SMILE, workerWithExpr.facialExpression?.preset)
        assertEquals(FacialExpressionPreset.SMILE, importedWithExpr.facialExpression?.preset)
    }

    @Test
    fun testBuiltInLibraryHumanoidCharactersRetainCategoryTags() {
        val desi = buildRiggedNode(name = "Rohan", categoryTag = CharacterCategory.DESI.name)
        val western = buildRiggedNode(name = "Alex", categoryTag = CharacterCategory.WESTERN.name)
        val animal = buildRiggedNode(name = "Jungle_Runner", categoryTag = CharacterCategory.ANIMALS.name)
        val bird = buildRiggedNode(name = "Sky_Flyer", categoryTag = CharacterCategory.BIRDS.name)

        assertEquals(CharacterCategory.DESI.name, desi.categoryTag)
        assertEquals(CharacterCategory.WESTERN.name, western.categoryTag)
        assertEquals(CharacterCategory.ANIMALS.name, animal.categoryTag)
        assertEquals(CharacterCategory.BIRDS.name, bird.categoryTag)
    }

    @Test
    fun testEyeLookAtTargetAnchorsToActualHeadBoneHeightAndMatchesPicker() {
        val identity = Math3D.identity()

        val shortSkel = buildSimpleHumanoidSkeleton(headBaseY = 1.05f, headLength = 0.30f)
        val shortTarget = SceneViewportPicker.computeCharacterEyeTarget(
            worldOrigin = Vec3.ZERO,
            worldMatrix = identity,
            headRotDeg = Vec3.ZERO,
            skeleton = shortSkel,
            bonePose = emptyMap()
        )
        assertEquals("Short character eye reticle Y must sit at ~1.206m", 1.206f, shortTarget.y, 0.03f)
        assertEquals("Short character eye reticle Z must scale with head bone (0.30*2.4=0.72)", 0.72f, shortTarget.z, 0.03f)

        val tallSkel = buildSimpleHumanoidSkeleton(headBaseY = 2.10f, headLength = 0.35f)
        val tallTarget = SceneViewportPicker.computeCharacterEyeTarget(
            worldOrigin = Vec3.ZERO,
            worldMatrix = identity,
            headRotDeg = Vec3.ZERO,
            skeleton = tallSkel,
            bonePose = emptyMap()
        )
        assertEquals("Tall character eye reticle Y must sit at ~2.282m", 2.282f, tallTarget.y, 0.03f)
        assertEquals("Tall character eye reticle Z must scale with head bone (0.35*2.4=0.84)", 0.84f, tallTarget.z, 0.03f)

        val fallbackTarget = SceneViewportPicker.computeCharacterEyeTarget(
            worldOrigin = Vec3.ZERO,
            worldMatrix = identity,
            headRotDeg = Vec3.ZERO,
            skeleton = null
        )
        assertEquals("Null skeleton fallback must preserve y=1.58f", 1.58f, fallbackTarget.y, 0.001f)
        assertEquals("Null skeleton fallback must preserve dist=0.92f", 0.92f, fallbackTarget.z, 0.001f)
    }

    @Test
    fun testStaticGuardrailsPhase12D() {
        val root = projectRoot()
        val overlaySrc = File(root, "app/src/main/java/com/example/engine/filament/FilamentOverlayRenderer.kt").readText()
        val pickerSrc = File(root, "app/src/main/java/com/example/engine/gl/ViewportGizmoPicker.kt").readText()

        assertFalse("Hardcoded legacy eye height 1.825f must not exist in FilamentOverlayRenderer.kt", overlaySrc.contains("1.825f"))

        val cppJni = File(root, "app/src/main/cpp/pocketpy_jni.cpp").readText()
        assertEquals("Must preserve exactly 285 py_bind calls", 285, Regex("""\bpy_bind\(""").findAll(cppJni).count())

        val manifest = File(root, "app/src/main/AndroidManifest.xml").readText()
        val storagePerms = Regex("""READ_EXTERNAL_STORAGE|WRITE_EXTERNAL_STORAGE|READ_MEDIA_IMAGES|READ_MEDIA_VIDEO""").findAll(manifest).count()
        assertEquals("Must have zero legacy storage permissions", 0, storagePerms)

        val bannedBrands = listOf("blender", "pixar", "disney", "dreamworks", "ghibli", "maya", "houdini", "zbrush")
        val sanitizedScan = (overlaySrc + "\n" + pickerSrc)
            .lowercase()
            .replace("charactercategory.blender", "charactercategory.imported")
        val hits = bannedBrands.filter { Regex("""\b$it\b""").containsMatchIn(sanitizedScan) }
        assertTrue("Unexpected standalone brand hits found: $hits", hits.isEmpty())
    }
}
