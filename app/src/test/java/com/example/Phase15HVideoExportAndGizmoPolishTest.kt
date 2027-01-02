package com.example

import com.example.engine.filament.FilamentBackendChoice
import com.example.engine.filament.FilamentOffscreenRenderer
import com.example.engine.gl.SceneViewportPicker
import com.example.engine.io.VideoExporter
import com.example.engine.model.RenderQuality
import com.example.engine.model.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Phase15HVideoExportAndGizmoPolishTest {

    private fun resolveProjectFile(relativePath: String): File {
        val candidates = listOf(
            File(relativePath),
            File("../$relativePath")
        )
        return candidates.firstOrNull { it.exists() }
            ?: error("Could not locate project file: $relativePath (cwd=${File(".").absolutePath})")
    }

    @Test
    fun phase15h_deterministicPtsUsIsExactAndStrictlyMonotonic() {
        assertEquals(0L, VideoExporter.computeDeterministicPtsUs(0L, 30))
        assertEquals(33_333L, VideoExporter.computeDeterministicPtsUs(1L, 30))
        assertEquals(4_966_666L, VideoExporter.computeDeterministicPtsUs(149L, 30))
        assertEquals(16_666L, VideoExporter.computeDeterministicPtsUs(1L, 60))

        var prev = -1L
        for (i in 0L until 150L) {
            val pts = VideoExporter.computeDeterministicPtsUs(i, 30)
            assertTrue("PTS must strictly increase at frame $i ($pts <= $prev)", pts > prev)
            prev = pts
        }
        assertEquals(0L, VideoExporter.computeDeterministicPtsUs(-5L, 30))
        assertEquals(1_000_000L, VideoExporter.computeDeterministicPtsUs(1L, 0))
    }

    @Test
    fun phase15h_openGlAndVulkanReadPixelsStayUpright() {
        assertFalse(FilamentOffscreenRenderer.shouldFlipReadPixelsVertically(FilamentBackendChoice.OPENGL))
        assertFalse(FilamentOffscreenRenderer.shouldFlipReadPixelsVertically(FilamentBackendChoice.VULKAN))
    }

    @Test
    fun phase15h_compactGizmoScaleAndClarityBitrateFloors() {
        val villagePortrait = SceneViewportPicker.computeGizmoScale(
            gizmoOrigin = Vec3.ZERO,
            cameraPos = Vec3(0f, 4f, 17.549929f),
            orthographic = false,
            orthoDistance = 18f,
            viewportAspect = 0.45f
        )
        assertTrue(
            "Village overview portrait gizmo scale ($villagePortrait) must stay <= 1.4f",
            villagePortrait <= 1.4f && villagePortrait > 1.0f
        )

        val dNear = SceneViewportPicker.computeGizmoScale(Vec3.ZERO, Vec3(0f, 0f, 1.5f))
        val dMid = SceneViewportPicker.computeGizmoScale(Vec3.ZERO, Vec3(0f, 0f, 6.0f))
        val dFar = SceneViewportPicker.computeGizmoScale(Vec3.ZERO, Vec3(0f, 0f, 24.0f))
        assertTrue("Gizmo scale must remain strictly monotonic: $dNear < $dMid < $dFar", dNear < dMid && dMid < dFar)

        val br720Low = VideoExporter.computeTargetExportBitrate(1280, 720, 30, RenderQuality.LOW, 100_000_000, isHevc = false)
        val br1080Low = VideoExporter.computeTargetExportBitrate(1920, 1080, 30, RenderQuality.LOW, 100_000_000, isHevc = false)
        assertTrue("720p30 export bitrate floor must be >= 8 Mbps, got $br720Low", br720Low >= 8_000_000)
        assertTrue("1080p30 export bitrate floor must be >= 14 Mbps, got $br1080Low", br1080Low >= 14_000_000)
    }

    @Test
    fun phase15h_sourceGuardsVerifyPtsRewriteMsaaAndDragSpikeClamps() {
        val exporterSrc = resolveProjectFile("app/src/main/java/com/example/engine/io/VideoExporter.kt").readText()
        val ptsIdx = exporterSrc.indexOf("bufferInfo.presentationTimeUs = computeDeterministicPtsUs(")
        val writeIdx = exporterSrc.indexOf("activeMuxer.writeSampleData(trackIndex, encodedData, bufferInfo)")
        assertTrue("VideoExporter must overwrite presentationTimeUs before writeSampleData", ptsIdx in 1 until writeIdx)

        val offscreenSrc = resolveProjectFile("app/src/main/java/com/example/engine/filament/FilamentOffscreenRenderer.kt").readText()
        assertTrue(
            "FilamentOffscreenRenderer must configure 4x MSAA options",
            offscreenSrc.contains("multiSampleAntiAliasingOptions") && offscreenSrc.contains("sampleCount = 4")
        )

        val touchSrc = resolveProjectFile("app/src/main/java/com/example/engine/filament/FilamentTouchController.kt").readText()
        assertTrue(
            "FilamentTouchController must clamp Rotate angle spikes to +-22 deg",
            touchSrc.contains("coerceIn(-22f, 22f)")
        )
        assertTrue(
            "FilamentTouchController must clamp grazing-angle Move step magnitude",
            touchSrc.contains("maxStep = (refDist * 0.35f).coerceIn(0.5f, 12.0f)")
        )
    }
}
