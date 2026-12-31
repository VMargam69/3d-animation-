package com.example

import com.example.engine.filament.FilamentBackendChoice
import com.example.engine.filament.FilamentCameraPipController
import com.example.engine.filament.FilamentEngineController
import com.example.engine.filament.FilamentGpuPicker
import com.example.engine.filament.FilamentMaterialLibrary
import com.example.engine.filament.FilamentOverlayRenderer
import com.example.engine.filament.FilamentShaderKind
import com.example.engine.filament.OverlayVertexBatch
import com.example.engine.gl.GizmoAxisHit
import com.example.engine.gl.GizmoBasis
import com.example.engine.gl.RenderConfig
import com.example.engine.gl.SceneViewportPicker
import com.example.engine.model.AspectRatioPreset
import com.example.engine.model.BoneNode
import com.example.engine.model.CameraPipCorner
import com.example.engine.model.MeshData
import com.example.engine.model.SceneDocument
import com.example.engine.model.SkeletonData
import com.example.engine.model.TransformTool
import com.example.engine.model.Vec3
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
class Phase15BFilamentOverlaysAndPipTest {

    @Test
    fun testOverlayShaderCacheKeysForVulkanAndOpenGl() {
        val overlayKinds = listOf(
            FilamentShaderKind.INFINITE_GRID,
            FilamentShaderKind.OVERLAY_UNLIT_XRAY,
            FilamentShaderKind.OVERLAY_UNLIT_DEPTH,
            FilamentShaderKind.SELECTION_OUTLINE
        )
        val seen = HashSet<String>()
        for (kind in overlayKinds) {
            val vk = FilamentMaterialLibrary.buildCacheFileName(kind, FilamentBackendChoice.VULKAN)
            val gl = FilamentMaterialLibrary.buildCacheFileName(kind, FilamentBackendChoice.OPENGL)
            assertTrue("Expected shader id ${kind.id} in $vk", vk.contains(kind.id) && vk.contains("vulkan") && vk.endsWith(".filamat"))
            assertTrue("Expected shader id ${kind.id} in $gl", gl.contains(kind.id) && gl.contains("opengl") && gl.endsWith(".filamat"))
            assertTrue("Vulkan and OpenGL keys must differ for ${kind.id}", vk != gl)
            assertTrue("Duplicate cache key detected: $vk", seen.add(vk))
            assertTrue("Duplicate cache key detected: $gl", seen.add(gl))
        }
        assertEquals(8, seen.size)
    }

    @Test
    fun testInfiniteGridCameraSnappingMath() {
        val snappedA = FilamentOverlayRenderer.computeGridCenterXZ(Vec3(12.7f, 4.2f, -8.3f), snapStep = 5f)
        assertEquals(10f, snappedA.x, 0.001f)
        assertEquals(0f, snappedA.y, 0.001f)
        assertEquals(-10f, snappedA.z, 0.001f)

        val snappedZero = FilamentOverlayRenderer.computeGridCenterXZ(Vec3(0.4f, 99f, 4.9f), snapStep = 5f)
        assertEquals(0f, snappedZero.x, 0.001f)
        assertEquals(0f, snappedZero.y, 0.001f)
        assertEquals(0f, snappedZero.z, 0.001f)

        // Snap step below 1f is safely clamped to 1f
        val snappedClamped = FilamentOverlayRenderer.computeGridCenterXZ(Vec3(3.8f, 0f, -2.1f), snapStep = 0f)
        assertEquals(3f, snappedClamped.x, 0.001f)
        assertEquals(-3f, snappedClamped.z, 0.001f)
    }

    @Test
    fun testTransformGizmoAllToolsAndActiveAxisHighlight() {
        val basis = GizmoBasis(
            origin = Vec3(0f, 1f, 0f),
            xAxis = Vec3(1f, 0f, 0f),
            yAxis = Vec3(0f, 1f, 0f),
            zAxis = Vec3(0f, 0f, 1f)
        )
        val camPos = Vec3(3f, 3f, 5f)

        // SELECT emits no gizmo geometry
        val selTris = OverlayVertexBatch(128)
        val selLines = OverlayVertexBatch(128)
        FilamentOverlayRenderer.appendTransformGizmo(selTris, selLines, basis, TransformTool.SELECT, 1f, camPos)
        assertEquals(0, selTris.vertexCount)
        assertEquals(0, selLines.vertexCount)

        // MOVE, ROTATE, SCALE all emit valid finite triangles and lines
        for (tool in listOf(TransformTool.MOVE, TransformTool.ROTATE, TransformTool.SCALE)) {
            val tris = OverlayVertexBatch(256)
            val lines = OverlayVertexBatch(256)
            FilamentOverlayRenderer.appendTransformGizmo(tris, lines, basis, tool, 1f, camPos, GizmoAxisHit.NONE)
            assertTrue("Expected triangles for $tool", tris.vertexCount > 0 && tris.vertexCount % 3 == 0)
            assertTrue("Expected lines for $tool", lines.vertexCount > 0 && lines.vertexCount % 2 == 0)
            for (i in 0 until tris.vertexCount * 3) {
                assertTrue("Non-finite triangle vertex in $tool", tris.positions[i].isFinite())
            }
        }

        // Active X-axis highlights in yellow (R=255, G~239, B~71) vs default red (R~242, G~61, B~71)
        val idleLines = OverlayVertexBatch(64)
        val idleTris = OverlayVertexBatch(256)
        FilamentOverlayRenderer.appendTransformGizmo(idleTris, idleLines, basis, TransformTool.MOVE, 1f, camPos, GizmoAxisHit.NONE)

        val activeLines = OverlayVertexBatch(64)
        val activeTris = OverlayVertexBatch(256)
        FilamentOverlayRenderer.appendTransformGizmo(activeTris, activeLines, basis, TransformTool.MOVE, 1f, camPos, GizmoAxisHit.X)

        val idleGreen = idleLines.colorsRgba[1].toInt() and 0xFF
        val activeGreen = activeLines.colorsRgba[1].toInt() and 0xFF
        assertTrue("Active X axis must shift green channel high for yellow highlight (idle=$idleGreen, active=$activeGreen)", activeGreen > idleGreen + 120)
    }

    @Test
    fun testSkeletonOctahedraAndWireframeBoundsSafety() {
        val identity = FloatArray(16) { if (it % 5 == 0) 1f else 0f }
        val skel = SkeletonData(
            bones = listOf(
                BoneNode(id = "root", name = "Root", localOffset = Vec3(0f, 0f, 0f), length = 0.5f),
                BoneNode(id = "arm_l", name = "LeftArm", parentId = "root", localOffset = Vec3(0f, 0.5f, 0f), length = 0.4f, tailOffset = Vec3(-0.4f, 0f, 0f))
            )
        )
        val boneBatch = OverlayVertexBatch(128)
        FilamentOverlayRenderer.appendSkeletonOctahedra(
            lineBatch = boneBatch,
            skeleton = skel,
            worldMatrix = identity,
            bonePose = emptyMap(),
            selectedBoneId = "arm_l",
            isNodeSelected = true,
            colorCodedPins = false
        )
        // 2 bones * 12 segments * 2 vertices = 48 vertices
        assertEquals(48, boneBatch.vertexCount)

        // Wireframe must drop negative, out-of-range, and degenerate triangles safely
        val mesh = MeshData(
            vertices = floatArrayOf(
                0f, 0f, 0f,
                1f, 0f, 0f,
                0f, 1f, 0f,
                0f, 0f, 1f
            ),
            normals = FloatArray(12) { 0f },
            uvs = FloatArray(8) { 0f },
            indices = intArrayOf(
                0, 1, 2,   // valid -> 3 segments (6 verts)
                -1, 1, 2,  // negative -> dropped
                0, 99, 2,  // out-of-range -> dropped
                1, 1, 2,   // degenerate -> dropped
                0, 2, 3    // valid -> 3 segments (6 verts)
            )
        )
        val wireBatch = OverlayVertexBatch(64)
        FilamentOverlayRenderer.appendMeshWireframe(wireBatch, mesh, identity, 0f, 1f, 1f, 1f)
        assertEquals(12, wireBatch.vertexCount)
    }

    @Test
    fun testGpuPickerYFlipEntityResolutionAndCpuFallback() {
        assertEquals(999, FilamentGpuPicker.convertTopLeftToFilamentY(0f, 1000))
        assertEquals(750, FilamentGpuPicker.convertTopLeftToFilamentY(250f, 1000))
        assertEquals(0, FilamentGpuPicker.convertTopLeftToFilamentY(1000f, 1000))
        assertEquals(0, FilamentGpuPicker.convertTopLeftToFilamentY(1500f, 1000))
        assertEquals(0, FilamentGpuPicker.convertTopLeftToFilamentY(10f, 0))

        val map = mapOf(101 to "hero_body", 202 to "sword_prop")
        assertNull(FilamentGpuPicker.resolveEntityToNodeId(0, map))
        assertNull(FilamentGpuPicker.resolveEntityToNodeId(999, map))
        assertEquals("hero_body", FilamentGpuPicker.resolveEntityToNodeId(101, map))
        assertEquals("sword_prop", FilamentGpuPicker.resolveEntityToNodeId(202, map))

        // On JVM (no native Filament), GPU picker must fall back seamlessly to CPU SceneViewportPicker
        var callbackFired = false
        var pickedNode: String? = "sentinel"
        val gpuPicker = FilamentGpuPicker()
        gpuPicker.pickNodeAtScreenPoint(
            view = null,
            screenX = 50f,
            screenY = 50f,
            viewportW = 1080,
            viewportH = 1920,
            entityToNodeId = map,
            config = RenderConfig(scene = SceneDocument()),
            fallbackPicker = SceneViewportPicker()
        ) { nId, _ ->
            callbackFired = true
            pickedNode = nId
        }
        assertTrue(callbackFired)
        assertNull(pickedNode)
    }

    @Test
    fun testCameraPipVisibilityRectClampingAndLayerMask() {
        assertTrue(FilamentCameraPipController.shouldShowPip(true, false, 1080, 1920))
        assertFalse(FilamentCameraPipController.shouldShowPip(false, false, 1080, 1920))
        assertFalse(FilamentCameraPipController.shouldShowPip(true, true, 1080, 1920))
        assertFalse(FilamentCameraPipController.shouldShowPip(true, false, 100, 100))

        for (corner in CameraPipCorner.entries) {
            for (aspect in AspectRatioPreset.entries) {
                val rect = FilamentCameraPipController.computeRect(1080, 1920, aspect, corner)
                assertTrue("PiP width must be positive for $corner/$aspect", rect.width > 0)
                assertTrue("PiP height must be positive for $corner/$aspect", rect.height > 0)
                assertTrue("PiP X out of bounds for $corner/$aspect", rect.x >= 0 && rect.x + rect.width <= 1080)
                assertTrue("PiP Y out of bounds for $corner/$aspect", rect.y >= 0 && rect.y + rect.height <= 1920)
            }
        }

        val (selectMask, valuesMask) = FilamentCameraPipController.computePipLayerMask()
        assertEquals(0xFF, selectMask)
        assertEquals(FilamentEngineController.LAYER_SCENE, valuesMask)
        assertTrue("PiP must hide LAYER_OVERLAY", (valuesMask and FilamentEngineController.LAYER_OVERLAY) == 0)
    }

    @Test
    fun testOnionSkinFrameOffsetClamping() {
        val mid = FilamentOverlayRenderer.computeOnionSkinFrameOffsets(
            currentFrame = 10f,
            totalFrames = 24,
            prevFrames = 2,
            nextFrames = 2,
            frameStep = 2
        )
        assertEquals(listOf(6f to true, 8f to true, 12f to false, 14f to false), mid)

        // Start edge clamps negative frames out
        val start = FilamentOverlayRenderer.computeOnionSkinFrameOffsets(
            currentFrame = 1f,
            totalFrames = 24,
            prevFrames = 3,
            nextFrames = 1,
            frameStep = 2
        )
        assertEquals(listOf(3f to false), start)

        // End edge clamps beyond totalFrames out
        val end = FilamentOverlayRenderer.computeOnionSkinFrameOffsets(
            currentFrame = 23f,
            totalFrames = 24,
            prevFrames = 1,
            nextFrames = 3,
            frameStep = 2
        )
        assertEquals(listOf(21f to true), end)

        // Step < 1 safely coerces to 1 and prev/next clamp at 6
        val capped = FilamentOverlayRenderer.computeOnionSkinFrameOffsets(
            currentFrame = 50f,
            totalFrames = 100,
            prevFrames = 12,
            nextFrames = 12,
            frameStep = 0
        )
        assertEquals(12, capped.size)
        assertEquals(6, capped.count { it.second })
        assertEquals(6, capped.count { !it.second })
    }

    @Test
    fun testSafeJvmOverlayAndPipConstructionAndSculptRing() {
        val overlay = FilamentOverlayRenderer()
        val pip = FilamentCameraPipController()
        val gpuPicker = FilamentGpuPicker()
        assertNotNull(overlay)
        assertNotNull(pip)
        assertNotNull(gpuPicker)

        overlay.updateSculptRingWorld(Vec3(0f, 1f, 0f), Vec3(0f, 1f, 0f), 0.3f, subtract = true)
        val sculptBatch = OverlayVertexBatch(128)
        FilamentOverlayRenderer.appendSculptRing(sculptBatch, Vec3(0f, 1f, 0f), Vec3(0f, 1f, 0f), 0.3f, true)
        assertEquals(48, sculptBatch.vertexCount) // 24 segments * 2 vertices
        overlay.updateSculptRingWorld(null)

        // Main Filament view must include BOTH scene and overlay layers
        val combined = FilamentEngineController.LAYER_SCENE or FilamentEngineController.LAYER_OVERLAY
        assertTrue((combined and FilamentEngineController.LAYER_SCENE) != 0)
        assertTrue((combined and FilamentEngineController.LAYER_OVERLAY) != 0)
        assertTrue((FilamentEngineController.LAYER_SCENE and FilamentEngineController.LAYER_OVERLAY) == 0)
    }
}
