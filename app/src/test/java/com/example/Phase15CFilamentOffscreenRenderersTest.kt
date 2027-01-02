package com.example

import android.graphics.Bitmap
import com.example.engine.filament.FilamentBackendChoice
import com.example.engine.filament.FilamentEngineController
import com.example.engine.filament.FilamentOffscreenRenderer
import com.example.engine.filament.FilamentOffscreenSession
import com.example.engine.filament.FilamentQualityPreset
import com.example.engine.gl.CalloutAnchorInput
import com.example.engine.gl.CharacterThumbnailRenderer
import com.example.engine.gl.MaterialThumbnailRenderer
import com.example.engine.gl.MultiAngleSnapshotRenderer
import com.example.engine.gl.PbrChannelPreview
import com.example.engine.gl.RenderConfig
import com.example.engine.io.VideoExportRequest
import com.example.engine.io.VideoExporter
import com.example.engine.model.AspectRatioPreset
import com.example.engine.model.ExportResolution
import com.example.engine.model.MaterialData
import com.example.engine.model.MeshData
import com.example.engine.model.ProceduralPatternFamily
import com.example.engine.model.RenderQuality
import com.example.engine.model.SceneDocument
import com.example.engine.model.ThumbnailStyle
import com.example.engine.model.VaultPbrParams
import com.example.engine.model.VideoCodec
import com.example.engine.scripting.AiPromptMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase15CFilamentOffscreenRenderersTest {

    @Test
    fun testShouldFlipReadPixelsVerticallyByBackend() {
        // Real-device Filament 1.82.0 headless CONFIG_READABLE swapchains already return upright rows
        // on both OpenGL ES and Vulkan backends; flipping vertically produced upside-down MP4 videos.
        assertFalse(
            "OpenGL readPixels output on Filament 1.82.0 is already right-side-up",
            FilamentOffscreenRenderer.shouldFlipReadPixelsVertically(FilamentBackendChoice.OPENGL)
        )
        assertFalse(
            "Vulkan top-left readPixels origin must stay unflipped",
            FilamentOffscreenRenderer.shouldFlipReadPixelsVertically(FilamentBackendChoice.VULKAN)
        )
    }

    @Test
    fun testCopyRgbaBufferToArgbBitmapPixels_NoFlipAndFlipY() {
        // 2x2 image:
        // row 0: Red (255,0,0,255), Green (0,255,0,128)
        // row 1: Blue (0,0,255,255), Yellow (255,255,0,200)
        val rgba = byteArrayOf(
            0xFF.toByte(), 0x00, 0x00, 0xFF.toByte(),
            0x00, 0xFF.toByte(), 0x00, 0x80.toByte(),
            0x00, 0x00, 0xFF.toByte(), 0xFF.toByte(),
            0xFF.toByte(), 0xFF.toByte(), 0x00, 0xC8.toByte()
        )
        val expectedTopLeft = 0xFFFF0000.toInt()
        val expectedTopRight = 0x8000FF00.toInt()
        val expectedBotLeft = 0xFF0000FF.toInt()
        val expectedBotRight = 0xC8FFFF00.toInt()

        val noFlip = IntArray(4)
        FilamentOffscreenRenderer.copyRgbaBufferToArgbBitmapPixels(rgba, 2, 2, flipY = false, outArgb = noFlip)
        assertEquals(expectedTopLeft, noFlip[0])
        assertEquals(expectedTopRight, noFlip[1])
        assertEquals(expectedBotLeft, noFlip[2])
        assertEquals(expectedBotRight, noFlip[3])

        val flipped = IntArray(4)
        FilamentOffscreenRenderer.copyRgbaBufferToArgbBitmapPixels(rgba, 2, 2, flipY = true, outArgb = flipped)
        assertEquals(expectedBotLeft, flipped[0])
        assertEquals(expectedBotRight, flipped[1])
        assertEquals(expectedTopLeft, flipped[2])
        assertEquals(expectedTopRight, flipped[3])

        // Too-small arrays safely no-op
        val tiny = IntArray(1)
        FilamentOffscreenRenderer.copyRgbaBufferToArgbBitmapPixels(rgba, 2, 2, flipY = false, outArgb = tiny)
    }

    @Test
    fun testResolveOffscreenDimensions_EvenAlignmentAndClamping() {
        val (tinyW, tinyH) = FilamentOffscreenRenderer.resolveOffscreenDimensions(1, 5)
        assertEquals(16, tinyW)
        assertEquals(16, tinyH)

        val (oddW, oddH) = FilamentOffscreenRenderer.resolveOffscreenDimensions(1279, 719)
        assertEquals(0, oddW % 2)
        assertEquals(0, oddH % 2)
        assertEquals(1280, oddW)
        assertEquals(720, oddH)

        val (clampedW, clampedH) = FilamentOffscreenRenderer.resolveOffscreenDimensions(3840, 2160, maxDim = 2048)
        assertEquals(2048, clampedW)
        assertEquals(1152, clampedH)
        assertEquals(0, clampedW % 2)
        assertEquals(0, clampedH % 2)
        val srcAspect = 3840.0 / 2160.0
        val dstAspect = clampedW.toDouble() / clampedH.toDouble()
        assertTrue("Aspect drift too high: $dstAspect vs $srcAspect", abs(dstAspect - srcAspect) < 0.01)

        // Odd maxDim still produces strictly even output
        val (oddMaxW, oddMaxH) = FilamentOffscreenRenderer.resolveOffscreenDimensions(2000, 1000, maxDim = 1025)
        assertEquals(0, oddMaxW % 2)
        assertEquals(0, oddMaxH % 2)
        assertTrue(oddMaxW <= 1024 && oddMaxH <= 1024)
    }

    @Test
    fun testFilamentOffscreenSession_SafeJvmLifecycleAndIdempotentClose() {
        assertFalse(FilamentEngineController.hasFilamentNative)
        val session = FilamentOffscreenSession(
            context = null,
            requestedWidth = 321,
            requestedHeight = 181,
            qualityPreset = FilamentQualityPreset.BALANCED
        )
        assertEquals(322, session.width)
        assertEquals(182, session.height)
        assertFalse(session.initialize())
        assertFalse(session.isInitialized)
        assertNull(session.renderFrameToBitmap(RenderConfig(scene = SceneDocument()), 0f))
        // Idempotent close must never throw
        session.close()
        session.close()
    }

    @Test
    fun testExportQualityPresetMappingAndPreviewSphereGeometry() {
        assertEquals(FilamentQualityPreset.PERFORMANCE, FilamentOffscreenRenderer.mapExportQualityPreset(RenderQuality.LOW))
        assertEquals(FilamentQualityPreset.BALANCED, FilamentOffscreenRenderer.mapExportQualityPreset(RenderQuality.MEDIUM))
        assertEquals(FilamentQualityPreset.BALANCED, FilamentOffscreenRenderer.mapExportQualityPreset(RenderQuality.HIGH))
        assertEquals(FilamentQualityPreset.CINEMA, FilamentOffscreenRenderer.mapExportQualityPreset(RenderQuality.ULTRA))

        val skinParams = VaultPbrParams(
            baseColor = 0xFFE8B498L,
            secondaryColor = 0xFFC98A6BL,
            roughness = 0.52f,
            metallic = 0.0f,
            bumpScale = 0.25f,
            triplanarScale = 2.0f,
            wearAmount = 0.1f,
            aoStrength = 0.4f,
            sssStrength = 0.45f,
            patternType = ProceduralPatternFamily.WOOD_PLANK
        )
        val skinMat = FilamentOffscreenRenderer.vaultParamsToMaterialData(skinParams, isCloth = false)
        assertEquals("SKIN", skinMat.shaderStyle)
        assertEquals(0.45f, skinMat.subsurface, 0.001f)

        val clothMat = FilamentOffscreenRenderer.vaultParamsToMaterialData(skinParams, isCloth = true)
        assertEquals("CLOTH", clothMat.shaderStyle)

        val sphere = FilamentOffscreenRenderer.buildPreviewSphereMesh(radius = 0.85f, stacks = 12, slices = 18)
        assertTrue(sphere.vertexCount > 100)
        assertEquals(0, sphere.indices.size % 3)
        assertTrue(sphere.indices.all { it in 0 until sphere.vertexCount })
        assertTrue(sphere.vertices.all { it.isFinite() })
    }

    @Test
    fun testVideoExporter_TargetDimensionsAndFallbackPlanParity() {
        val req = VideoExportRequest(
            resolution = ExportResolution.FHD_1080,
            fps = 30,
            startFrame = 0,
            endFrame = 60,
            quality = RenderQuality.HIGH,
            videoCodec = VideoCodec.AUTO,
            aspectRatioPreset = AspectRatioPreset.RATIO_16_9
        )
        val (w, h) = VideoExporter.resolveTargetDimensions(req)
        assertTrue("Expected valid HD dimensions, got ${w}x$h", w in 1280..1920 && h in 720..1088)
        assertEquals(0, w % 2)
        assertEquals(0, h % 2)

        val plan = VideoExporter.buildEncoderFallbackPlan(req, fps = 30)
        assertEquals(5, plan.size)
        assertEquals(1, plan.first().tier)
        assertEquals(4, plan.last().tier)
        assertEquals(VideoExporter.SOFTWARE_AVC_CODEC_OMX, plan.last().explicitCodecName)

        val bitrate = VideoExporter.computeTargetExportBitrate(1920, 1080, 30, RenderQuality.HIGH)
        assertTrue("Bitrate should be generous >= 6 Mbps, got $bitrate", bitrate >= 6_000_000)
    }

    @Test
    fun testMultiAngleSnapshotRenderer_ShotPlanningAndContactSheetParity() {
        val shots = MultiAngleSnapshotRenderer.planShotList(
            scene = SceneDocument(),
            mode = AiPromptMode.CHARACTER_BUILDER,
            selectedNodeId = null
        )
        assertTrue("Expected turnaround shots, got ${shots.size}", shots.size in 4..MultiAngleSnapshotRenderer.MAX_TOTAL_SHOTS)

        val tileA = Bitmap.createBitmap(64, 36, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFFAA2222.toInt()) }
        val tileB = Bitmap.createBitmap(64, 36, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF22AA22.toInt()) }
        val sheet = MultiAngleSnapshotRenderer.composeQuadContactSheet(
            tiles = listOf("FRONT" to tileA, "SIDE" to tileB),
            width = 320,
            height = 180
        )
        assertEquals(320, sheet.width)
        assertEquals(180, sheet.height)
        sheet.recycle()
        tileA.recycle()
        tileB.recycle()

        val layout = MultiAngleSnapshotRenderer.computeCalloutLayout(
            anchors = listOf(
                CalloutAnchorInput("n1", "Hero", 200f, 300f, 80f, isSelected = true),
                CalloutAnchorInput("n2", "Prop", 1000f, 305f, 70f, isSelected = false)
            ),
            width = 1280f,
            height = 720f
        )
        assertEquals(2, layout.size)
        for (p in layout) {
            assertTrue(p.boxLeft >= MultiAngleSnapshotRenderer.EDGE_PADDING_PX - 0.5f)
            assertTrue(p.boxRight <= 1280f - MultiAngleSnapshotRenderer.EDGE_PADDING_PX + 0.5f)
        }
    }

    @Test
    fun testMaterialThumbnailRenderer_CacheKeyAndDrapedClothDeterminism() {
        val k1 = MaterialThumbnailRenderer.buildCacheKey("silk_red", ThumbnailStyle.DRAPED_CLOTH, PbrChannelPreview.SWATCH_3D, 160, 12345)
        val k2 = MaterialThumbnailRenderer.buildCacheKey("silk_red", ThumbnailStyle.DRAPED_CLOTH, PbrChannelPreview.SWATCH_3D, 160, 12345)
        val k3 = MaterialThumbnailRenderer.buildCacheKey("silk_red", ThumbnailStyle.DRAPED_CLOTH, PbrChannelPreview.NORMAL, 160, 12345)
        assertEquals(k1, k2)
        assertTrue(k1 != k3)

        val cloth = MaterialThumbnailRenderer.getDrapedClothMeshForInspection()
        assertEquals(784, cloth.vertexCount)
        assertEquals(1458, cloth.triangleCount)
        assertTrue(cloth.posX.all { it.isFinite() })
        assertTrue(cloth.indices.all { it in 0 until cloth.vertexCount })

        MaterialThumbnailRenderer.clearMemoryCache()
        assertEquals(0, MaterialThumbnailRenderer.cacheHits)
        assertEquals(0, MaterialThumbnailRenderer.cacheMisses)
    }

    @Test
    fun testCharacterThumbnailRenderer_SafeJvmFallbackAndInvalidation() {
        val triMesh = MeshData(
            vertices = floatArrayOf(
                0f, 0.8f, 0f,
                -0.6f, -0.4f, 0f,
                0.6f, -0.4f, 0f
            ),
            normals = floatArrayOf(
                0f, 0f, 1f,
                0f, 0f, 1f,
                0f, 0f, 1f
            ),
            uvs = floatArrayOf(0.5f, 0f, 0f, 1f, 1f, 1f),
            indices = intArrayOf(0, 1, 2)
        )
        val bmp = CharacterThumbnailRenderer.renderMeshToBitmap(
            mesh = triMesh,
            material = MaterialData(baseColor = 0xFF38BDF8L),
            width = 128,
            height = 110,
            context = null
        )
        assertNotNull(bmp)
        assertEquals(128, bmp.width)
        assertEquals(110, bmp.height)
        assertEquals(Bitmap.Config.ARGB_8888, bmp.config)
        bmp.recycle()

        CharacterThumbnailRenderer.invalidate("non_existent_asset")
        CharacterThumbnailRenderer.invalidate(null)
    }
}
