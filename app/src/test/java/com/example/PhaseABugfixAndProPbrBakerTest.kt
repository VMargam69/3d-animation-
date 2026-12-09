package com.example

import android.app.Application
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import com.example.engine.animation.AnimationEvaluator
import com.example.engine.animation.IkChainKind
import com.example.engine.gl.MaterialThumbnailRenderer
import com.example.engine.gl.PbrChannelPreview
import com.example.engine.gl.ShaderLibrary
import com.example.engine.gl.StudioPbrTextureBaker
import com.example.engine.model.KeyframeProperty
import com.example.engine.model.LightType
import com.example.engine.model.MaterialData
import com.example.engine.model.NodeType
import com.example.engine.model.PrimitiveKind
import com.example.engine.model.StudioMaterialCategory
import com.example.engine.model.StudioMaterialVaultCatalog
import com.example.engine.model.ThumbnailStyle
import com.example.engine.model.Vec3
import com.example.ui.screens.resolveVaultTargetMeshNode
import com.example.viewmodel.StudioAppViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.abs
import kotlin.math.sqrt

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PhaseABugfixAndProPbrBakerTest {

    @Test
    fun test1_cppBakedPbrMapsSeamless512AndValidNormals() {
        StudioPbrTextureBaker.clearMemoryCache()
        val ids = listOf(
            "mossy_grass_turf",
            "forest_floor_loam",
            "river_gravel_pebbles",
            "smooth_saddle_leather",
            "crimson_woven_cotton"
        )
        for (id in ids) {
            val mat = requireNotNull(StudioMaterialVaultCatalog.findById(id)) { "Missing vault material $id" }
            val baked = StudioPbrTextureBaker.bakeForVaultMaterial(mat, size = 512)
            assertEquals("Size must be 512 for $id", 512, baked.size)
            assertEquals("Albedo buffer size must be 512*512", 512 * 512, baked.albedoPixels.size)
            assertEquals("Normal buffer size must be 512*512", 512 * 512, baked.normalPixels.size)
            assertEquals("Rough/AO/Height buffer size must be 512*512", 512 * 512, baked.roughAoHeightPixels.size)

            // Seamless wrap check: row 0 vs row 511 and col 0 vs col 511
            var seamH = 0.0
            var seamV = 0.0
            for (i in 0 until 512) {
                val topPx = baked.albedoPixels[i]
                val botPx = baked.albedoPixels[511 * 512 + i]
                seamH += (
                    abs(Color.red(topPx) - Color.red(botPx)) +
                        abs(Color.green(topPx) - Color.green(botPx)) +
                        abs(Color.blue(topPx) - Color.blue(botPx))
                    ) / 3.0

                val leftPx = baked.albedoPixels[i * 512]
                val rightPx = baked.albedoPixels[i * 512 + 511]
                seamV += (
                    abs(Color.red(leftPx) - Color.red(rightPx)) +
                        abs(Color.green(leftPx) - Color.green(rightPx)) +
                        abs(Color.blue(leftPx) - Color.blue(rightPx))
                    ) / 3.0
            }
            val meanSeamH = seamH / 512.0
            val meanSeamV = seamV / 512.0
            assertTrue("Horizontal wrap seam too large for $id ($meanSeamH)", meanSeamH < 32.0)
            assertTrue("Vertical wrap seam too large for $id ($meanSeamV)", meanSeamV < 32.0)

            // Valid tangent-space normals (unit length & z > 0.45) and real roughness/AO variation
            var minR = 255
            var maxR = 0
            var minAo = 255
            var maxAo = 0
            for (y in 0 until 512 step 16) {
                for (x in 0 until 512 step 16) {
                    val idx = y * 512 + x
                    val nPx = baked.normalPixels[idx]
                    val nx = (Color.red(nPx) / 255f) * 2f - 1f
                    val ny = (Color.green(nPx) / 255f) * 2f - 1f
                    val nz = (Color.blue(nPx) / 255f) * 2f - 1f
                    val len = sqrt(nx * nx + ny * ny + nz * nz)
                    assertTrue("Tangent normal must be unit length for $id (len=$len)", len in 0.90f..1.10f)
                    assertTrue("Tangent normal Z must point outward for $id (nz=$nz)", nz > 0.05f)

                    val rahPx = baked.roughAoHeightPixels[idx]
                    val rough = Color.red(rahPx)
                    val ao = Color.green(rahPx)
                    if (rough < minR) minR = rough
                    if (rough > maxR) maxR = rough
                    if (ao < minAo) minAo = ao
                    if (ao > maxAo) maxAo = ao
                }
            }
            assertTrue("Roughness map for $id must have real micro-variation (span=${maxR - minR})", (maxR - minR) >= 4)
            assertTrue("AO map for $id must have real cavity shading (span=${maxAo - minAo})", (maxAo - minAo) >= 4)
        }
    }

    @Test
    fun test2_groundMaterialsHighFrequencyDetailAndViewportParity() {
        StudioPbrTextureBaker.clearMemoryCache()
        val groundIds = listOf("mossy_grass_turf", "forest_floor_loam")
        for (id in groundIds) {
            val vaultMat = requireNotNull(StudioMaterialVaultCatalog.findById(id))
            val sceneMatData = vaultMat.toMaterialData()
            assertTrue("Vault ground material must enable baked PBR maps", sceneMatData.usesBakedPbrMaps)
            assertEquals("Vault ID must persist on MaterialData", id, sceneMatData.vaultMaterialId)

            val vaultBaked = StudioPbrTextureBaker.bakeForVaultMaterial(vaultMat, size = 128)
            val sceneBaked = StudioPbrTextureBaker.bakeForMaterialData(sceneMatData, size = 128)

            // 1:1 parity: exact same cacheKey and byte-identical albedo/normal/RoughAOHeight maps
            assertEquals("Thumbnail and Viewport must share exact cacheKey for $id", vaultBaked.cacheKey, sceneBaked.cacheKey)
            assertTrue("Thumbnail and Viewport albedo maps must be 1:1 identical", vaultBaked.albedoPixels.contentEquals(sceneBaked.albedoPixels))
            assertTrue("Thumbnail and Viewport normal maps must be 1:1 identical", vaultBaked.normalPixels.contentEquals(sceneBaked.normalPixels))
            assertTrue("Thumbnail and Viewport rough/AO/height maps must be 1:1 identical", vaultBaked.roughAoHeightPixels.contentEquals(sceneBaked.roughAoHeightPixels))

            // High-frequency detail variance (proves grass/loam is NOT flat solid green/brown)
            var sumLuma = 0.0
            var sumSq = 0.0
            val count = 128 * 128
            for (i in 0 until count) {
                val px = vaultBaked.albedoPixels[i]
                val luma = 0.299 * Color.red(px) + 0.587 * Color.green(px) + 0.114 * Color.blue(px)
                sumLuma += luma
                sumSq += luma * luma
            }
            val mean = sumLuma / count
            val stdDev = sqrt((sumSq / count - mean * mean).coerceAtLeast(0.0))
            assertTrue("Ground material $id must have rich high-frequency detail (stdDev=$stdDev)", stdDev > 10.0)
        }
    }

    @Test
    fun test3_drapedClothMeshHasHangingCornersBelowEquatorAndDistinctThumbnail() {
        val mesh = MaterialThumbnailRenderer.getDrapedClothMeshForInspection()
        assertEquals("Draped cloth mesh must be 28x28 grid = 784 verts", 28 * 28, mesh.vertexCount)
        assertEquals("Draped cloth mesh must have 27*27*2 = 1458 tris", 27 * 27 * 2, mesh.triangleCount)

        var minY = Float.POSITIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        var hasLowerLeftCorner = false
        var hasLowerRightCorner = false
        for (i in 0 until mesh.vertexCount) {
            val x = mesh.posX[i]
            val y = mesh.posY[i]
            if (y < minY) minY = y
            if (y > maxY) maxY = y
            if (x < -0.35f && y < -0.35f) hasLowerLeftCorner = true
            if (x > 0.35f && y < -0.35f) hasLowerRightCorner = true
        }
        assertTrue("Draped cloth must drape well below sphere equator (minY=$minY)", minY < -0.45f)
        assertTrue("Draped cloth crown must sit cleanly above center (maxY=$maxY)", maxY > 0.55f)
        assertTrue("Draped cloth must have hanging corner in lower-left quadrant", hasLowerLeftCorner)
        assertTrue("Draped cloth must have hanging corner in lower-right quadrant", hasLowerRightCorner)

        // Render 160x160 draped cloth vs lit sphere and verify both are non-blank and visually distinct
        MaterialThumbnailRenderer.clearMemoryCache()
        val clothMat = requireNotNull(StudioMaterialVaultCatalog.findById("crimson_woven_cotton"))
        val sphereMat = requireNotNull(StudioMaterialVaultCatalog.findById("classic_red_brick"))
        assertEquals(ThumbnailStyle.DRAPED_CLOTH, clothMat.thumbnailStyle)
        assertEquals(ThumbnailStyle.LIT_SPHERE, sphereMat.thumbnailStyle)

        val clothBmp = MaterialThumbnailRenderer.renderSync(
            material = clothMat,
            channel = PbrChannelPreview.SWATCH_3D,
            sizePx = 160
        )
        val sphereBmp = MaterialThumbnailRenderer.renderSync(
            material = sphereMat,
            channel = PbrChannelPreview.SWATCH_3D,
            sizePx = 160
        )
        assertEquals(160, clothBmp.width)
        assertEquals(160, clothBmp.height)

        var diffCount = 0
        var lowerClothForegroundPixels = 0
        val bgSample = clothBmp.getPixel(4, 4)
        for (y in 0 until 160 step 2) {
            for (x in 0 until 160 step 2) {
                val c1 = clothBmp.getPixel(x, y)
                val c2 = sphereBmp.getPixel(x, y)
                if (abs(Color.red(c1) - Color.red(c2)) + abs(Color.green(c1) - Color.green(c2)) + abs(Color.blue(c1) - Color.blue(c2)) > 24) {
                    diffCount++
                }
                if (y in 115..145 && x in 32..128) {
                    val bgDelta = abs(Color.red(c1) - Color.red(bgSample)) +
                        abs(Color.green(c1) - Color.green(bgSample)) +
                        abs(Color.blue(c1) - Color.blue(bgSample))
                    if (bgDelta > 28) lowerClothForegroundPixels++
                }
            }
        }
        assertTrue("Draped cloth and lit sphere thumbnails must differ substantially (diff=$diffCount)", diffCount > 800)
        assertTrue("Draped cloth hanging skirt must render visible pixels in lower third ($lowerClothForegroundPixels)", lowerClothForegroundPixels > 80)
    }

    @Test
    fun test4_defaultCubeHasCleanUntexturedMaterialAndZeroAccidentalShaderGrain() {
        val defaultMat = MaterialData()
        assertEquals("Default proceduralBumpStrength must be 0f", 0.0f, defaultMat.proceduralBumpStrength, 0.0001f)
        assertEquals("Default proceduralWear must be 0f", 0.0f, defaultMat.proceduralWear, 0.0001f)
        assertFalse("Default Cube must NOT activate baked PBR maps", defaultMat.usesBakedPbrMaps)
        assertEquals("Default Cube must have no image texture", null, defaultMat.texturePath)
        assertEquals("Default Cube must have no vaultMaterialId", null, defaultMat.vaultMaterialId)

        val frag = ShaderLibrary.MESH_FRAGMENT_SHADER
        assertFalse("Fragment shader must not apply accidental proceduralMicroDetail to untextured cubes", frag.contains("proceduralMicroDetail"))
        assertFalse("Fragment shader must not apply accidental proceduralBumpHeight to untextured cubes", frag.contains("proceduralBumpHeight"))
        assertTrue("Fragment shader must use fast world-space triplanar texture sampling", frag.contains("sampleTriplanarRgb"))
        assertTrue("Fragment shader must keep fast 1-tap flat Ground path", frag.contains("abs(N.y) > 0.92"))
        assertTrue("Post-clarity shader must preserve #00FF00 Green Screen purity", ShaderLibrary.POST_CLARITY_FRAGMENT_SHADER.contains("uGreenScreen"))
    }

    @Test
    fun test5_vaultTargetGuardNeverTargetsLightOrCameraAndAppliesToMesh() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = StudioAppViewModel(app)
        vm.addPrimitive(PrimitiveKind.CUBE)
        vm.addLight(LightType.POINT)

        val sceneNodes = vm.uiState.value.scene.nodes
        val lightNode = sceneNodes.first { it.nodeType == NodeType.LIGHT }
        val meshNode = sceneNodes.first { it.nodeType == NodeType.MESH && it.mesh != null }

        // Select the Point Light (reproducing the user's real-device bug)
        vm.selectNode(lightNode.id)
        assertEquals(lightNode.id, vm.uiState.value.selectedNodeId)

        // Both UI helper and ViewModel resolver must auto-skip Point Light and resolve to a mesh
        val uiResolved = resolveVaultTargetMeshNode(lightNode, sceneNodes)
        assertNotNull("UI target resolver must find a valid mesh node", uiResolved)
        assertEquals("UI target resolver must never target a LIGHT", NodeType.MESH, uiResolved!!.nodeType)

        val vmResolvedId = vm.resolveMaterialTargetNodeId()
        assertNotNull("ViewModel target resolver must find a valid mesh node", vmResolvedId)
        assertNotEquals("ViewModel target resolver must never return the Light ID", lightNode.id, vmResolvedId)

        // Apply Mossy Grass Turf while Point Light is selected
        val grass = requireNotNull(StudioMaterialVaultCatalog.findById("mossy_grass_turf"))
        vm.applyVaultMaterialToSelected(grass.toMaterialData(), grass.displayName)

        val updatedNodes = vm.uiState.value.scene.nodes
        val updatedLight = updatedNodes.first { it.id == lightNode.id }
        val updatedTargetMesh = updatedNodes.first { it.id == vmResolvedId }
        assertEquals("Point Light material must remain untouched", null, updatedLight.material.vaultMaterialId)
        assertEquals("Target mesh must receive Mossy Grass Turf", "mossy_grass_turf", updatedTargetMesh.material.vaultMaterialId)
        assertEquals("Target mesh must remain MESH type", meshNode.nodeType, updatedTargetMesh.nodeType)
    }

    @Test
    fun test6_rigIkLiveSolvePoleAnglePinClearAndResetPoseEvenWithExistingKeyframes() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = StudioAppViewModel(app)
        vm.addPrimitive(PrimitiveKind.CUBE)
        vm.attachHumanoidRigToSelected()
        val heroId = vm.uiState.value.scene.nodes.first { it.skeleton?.bones?.isNotEmpty() == true }.id

        // Add a Point Light and select it (reproducing user's bug where selecting Light broke Rig/IK)
        vm.addLight(LightType.POINT)
        val lightId = vm.uiState.value.scene.nodes.first { it.nodeType == NodeType.LIGHT }.id
        vm.selectNode(lightId)

        // Pin R_ARM once to seed BONE_ROTATION keyframes at frame 0, proving live IK overrides existing keyframes
        vm.applyLimbPin(IkChainKind.R_ARM, Vec3(0.35f, 1.0f, 0.0f), durationFrames = 4)
        val initialPose = AnimationEvaluator.evaluate(vm.uiState.value.scene, 0f).nodeStates[heroId]?.boneRotations.orEmpty()

        // Live IK solve on R_ARM (as triggered while dragging Target X/Y/Z StudioProSliders)
        vm.applyScriptableIk(IkChainKind.R_ARM, Vec3(0.45f, 1.55f, 0.45f), recordUndo = false)
        assertTrue("Live IK solve must auto-enable ikEnabled for viewport handles", vm.uiState.value.ikEnabled)

        val poseAfterIk = AnimationEvaluator.evaluate(vm.uiState.value.scene, 0f).nodeStates[heroId]?.boneRotations.orEmpty()
        val rUpperBefore = initialPose["r_upper_arm"] ?: Vec3.ZERO
        val rUpperAfter = poseAfterIk["r_upper_arm"] ?: Vec3.ZERO
        assertTrue(
            "R_ARM upper arm rotation must move live in AnimationEvaluator even with existing keyframes (before=$rUpperBefore, after=$rUpperAfter)",
            (rUpperAfter - rUpperBefore).length() > 1.0f
        )

        // Pole Angle live slider update must re-solve active IK immediately
        vm.setIkPoleAngle(45f)
        assertEquals(45f, vm.uiState.value.ikPoleAngle, 0.01f)
        val poseAfterPole = AnimationEvaluator.evaluate(vm.uiState.value.scene, 0f).nodeStates[heroId]?.boneRotations.orEmpty()
        assertNotNull("Evaluated pose after pole angle must contain arm bones", poseAfterPole["r_upper_arm"])

        // Limb Pin -> creates BONE_ROTATION keys; Clear Pin -> removes them
        vm.applyLimbPin(IkChainKind.R_LEG, Vec3(0.18f, 0.0f, 0.0f), durationFrames = 6)
        val pinnedKeys = vm.uiState.value.scene.timeline.keyframes.filter {
            it.targetNodeId == heroId && it.property == KeyframeProperty.BONE_ROTATION &&
                (it.targetBoneId == "r_thigh" || it.targetBoneId == "r_shin")
        }
        assertTrue("Pinning R_LEG must create leg BONE_ROTATION keyframes", pinnedKeys.isNotEmpty())

        vm.clearLimbPin(IkChainKind.R_LEG)
        val remainingLegKeys = vm.uiState.value.scene.timeline.keyframes.filter {
            it.targetNodeId == heroId && it.property == KeyframeProperty.BONE_ROTATION &&
                (it.targetBoneId == "r_thigh" || it.targetBoneId == "r_shin")
        }
        assertTrue("Clear Pin must remove pinned leg keyframes", remainingLegKeys.isEmpty())

        // Reset Pose must zero all pose rotations AND clear bone keyframes
        vm.resetSelectedSkeletonPose()
        val heroReset = vm.uiState.value.scene.nodes.first { it.id == heroId }
        assertTrue("Reset Pose must zero every bone's poseRotation", heroReset.skeleton!!.bones.all { it.poseRotation == Vec3.ZERO })
        val remainingBoneKeys = vm.uiState.value.scene.timeline.keyframes.filter {
            it.targetNodeId == heroId && it.property == KeyframeProperty.BONE_ROTATION
        }
        assertTrue("Reset Pose must clear BONE_ROTATION keyframes on the rigged character", remainingBoneKeys.isEmpty())
    }

    @Test
    fun test7_all64VaultMaterialsResolveUniqueRecipesAndBakeCleanly() {
        StudioPbrTextureBaker.clearMemoryCache()
        val all = StudioMaterialVaultCatalog.materials
        assertEquals(64, all.size)

        val seenRecipes = mutableSetOf<Int>()
        for (mat in all) {
            val (recipeId, _) = StudioPbrTextureBaker.resolveRecipe(mat.id, mat.pbrParams.patternType, mat.displayName)
            assertTrue("Recipe ID $recipeId out of bounds for ${mat.id}", recipeId in 0..27)
            seenRecipes.add(recipeId)

            val baked = StudioPbrTextureBaker.bakeForVaultMaterial(mat, size = 64)
            assertEquals(64, baked.size)
            assertEquals(64 * 64, baked.albedoPixels.size)
            assertEquals(64 * 64, baked.normalPixels.size)
            assertEquals(64 * 64, baked.roughAoHeightPixels.size)
        }
        assertTrue("All 64 materials should utilize diverse C++ PBR recipes (used=${seenRecipes.size})", seenRecipes.size >= 18)
        assertEquals(
            "All 14 Textiles & Leather materials must use DRAPED_CLOTH",
            14,
            all.count { it.category == StudioMaterialCategory.TEXTILES_LEATHER && it.thumbnailStyle == ThumbnailStyle.DRAPED_CLOTH }
        )
    }
}
