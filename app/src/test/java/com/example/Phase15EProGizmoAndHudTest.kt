package com.example

import com.example.engine.filament.FilamentMaterialLibrary
import com.example.engine.filament.FilamentOverlayRenderer
import com.example.engine.filament.OverlayVertexBatch
import com.example.engine.gl.GizmoAxisHit
import com.example.engine.gl.GizmoBasis
import com.example.engine.gl.SceneViewportPicker
import com.example.engine.model.TransformTool
import com.example.engine.model.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Phase15EProGizmoAndHudTest {

    private fun resolveProjectFile(relativePath: String): File {
        val candidates = listOf(
            File(relativePath),
            File("../$relativePath")
        )
        return candidates.firstOrNull { it.exists() }
            ?: error("Could not locate project file: $relativePath (cwd=${File(".").absolutePath})")
    }

    @Test
    fun phase15e_moveRotateScaleEmitSolidBlenderGradeGeometry() {
        val basis = GizmoBasis(
            origin = Vec3(0f, 1.2f, 0f),
            xAxis = Vec3(1f, 0f, 0f),
            yAxis = Vec3(0f, 1f, 0f),
            zAxis = Vec3(0f, 0f, 1f)
        )
        val camPos = Vec3(3.5f, 3.0f, 5.0f)

        val moveTris = OverlayVertexBatch(512)
        val moveLines = OverlayVertexBatch(64)
        FilamentOverlayRenderer.appendTransformGizmo(moveTris, moveLines, basis, TransformTool.MOVE, 1f, camPos, GizmoAxisHit.NONE)
        assertTrue("MOVE must emit solid triangles", moveTris.vertexCount >= 300 && moveTris.vertexCount % 3 == 0)
        assertEquals(6, moveLines.vertexCount)

        val rotTris = OverlayVertexBatch(512)
        val rotLines = OverlayVertexBatch(128)
        FilamentOverlayRenderer.appendTransformGizmo(rotTris, rotLines, basis, TransformTool.ROTATE, 1f, camPos, GizmoAxisHit.NONE)
        assertTrue("ROTATE must emit solid 3D tube arc triangles (>= 120 verts, got ${rotTris.vertexCount})", rotTris.vertexCount >= 120 && rotTris.vertexCount % 3 == 0)
        assertTrue("ROTATE must emit finite line segments", rotLines.vertexCount > 0 && rotLines.vertexCount % 2 == 0)

        val scaleTris = OverlayVertexBatch(512)
        val scaleLines = OverlayVertexBatch(64)
        FilamentOverlayRenderer.appendTransformGizmo(scaleTris, scaleLines, basis, TransformTool.SCALE, 1f, camPos, GizmoAxisHit.NONE)
        assertTrue("SCALE must emit solid triangles", scaleTris.vertexCount >= 240 && scaleTris.vertexCount % 3 == 0)
        assertEquals(6, scaleLines.vertexCount)

        for (batch in listOf(moveTris, rotTris, scaleTris)) {
            for (i in 0 until batch.vertexCount * 3) {
                assertTrue("Non-finite gizmo vertex coordinate at $i", batch.positions[i].isFinite())
            }
        }
    }

    @Test
    fun phase15e_activeAxisHighlightGoldAndDimsInactiveAxes() {
        val basis = GizmoBasis(
            origin = Vec3(0f, 0f, 0f),
            xAxis = Vec3(1f, 0f, 0f),
            yAxis = Vec3(0f, 1f, 0f),
            zAxis = Vec3(0f, 0f, 1f)
        )
        val camPos = Vec3(2f, 2f, 4f)

        val tris = OverlayVertexBatch(512)
        val lines = OverlayVertexBatch(64)
        FilamentOverlayRenderer.appendTransformGizmo(tris, lines, basis, TransformTool.MOVE, 1f, camPos, GizmoAxisHit.X)

        // Vertex 0 = X axis (active gold, alpha 255)
        val xr = lines.colorsRgba[0].toInt() and 0xFF
        val xg = lines.colorsRgba[1].toInt() and 0xFF
        val xb = lines.colorsRgba[2].toInt() and 0xFF
        val xa = lines.colorsRgba[3].toInt() and 0xFF
        assertEquals(255, xr)
        assertTrue("Expected gold green channel ~219, got $xg", xg in 215..223)
        assertTrue("Expected gold blue channel ~46, got $xb", xb in 42..50)
        assertEquals(255, xa)

        // Vertex 2 = Y axis (inactive dimmed alpha ~0.42f -> ~107)
        val ya = lines.colorsRgba[2 * 4 + 3].toInt() and 0xFF
        val za = lines.colorsRgba[4 * 4 + 3].toInt() and 0xFF
        assertTrue("Expected dimmed Y alpha ~107, got $ya", ya in 103..111)
        assertTrue("Expected dimmed Z alpha ~107, got $za", za in 103..111)
    }

    @Test
    fun phase15e_shaderCacheVersionAndLinearColorConversion() {
        assertEquals("v182b", FilamentMaterialLibrary.CACHE_VERSION)
        val matSrc = resolveProjectFile("app/src/main/java/com/example/engine/filament/FilamentMaterialLibrary.kt").readText()
        assertTrue(
            "OVERLAY_UNLIT_VERTEX_COLOR_GLSL must linearize sRGB vertex colors for AgX",
            matSrc.contains("pow(max(vc.rgb, vec3(0.0)), vec3(2.2))")
        )
    }

    @Test
    fun phase15e_gizmoScalePortraitAspectMatchesOverlayAndPicker() {
        val origin = Vec3(0f, 1f, 0f)
        val camPos = Vec3(0f, 2f, 6f)
        val portraitScale = SceneViewportPicker.computeGizmoScale(
            gizmoOrigin = origin,
            cameraPos = camPos,
            orthographic = false,
            orthoDistance = 6f,
            viewportAspect = 0.45f
        )
        val landscapeScale = SceneViewportPicker.computeGizmoScale(
            gizmoOrigin = origin,
            cameraPos = camPos,
            orthographic = false,
            orthoDistance = 6f,
            viewportAspect = 1.77f
        )
        assertTrue("Portrait gizmo scale ($portraitScale) must be smaller than landscape ($landscapeScale)", portraitScale < landscapeScale)
        assertEquals(landscapeScale * 0.62f, portraitScale, 0.0005f)

        val overlaySrc = resolveProjectFile("app/src/main/java/com/example/engine/filament/FilamentOverlayRenderer.kt").readText()
        assertTrue("FilamentOverlayRenderer must forward viewportAspect into computeGizmoScale", overlaySrc.contains("viewportAspect = viewportAspect"))

        val surfaceSrc = resolveProjectFile("app/src/main/java/com/example/engine/filament/FilamentViewportSurface.kt").readText()
        assertTrue("FilamentViewportSurface must forward viewportAspect into overlayRenderer.syncAndRender", surfaceSrc.contains("viewportAspect = aspect"))
        assertTrue("FilamentViewportSurface must clear stale GizmoScreenLabels", surfaceSrc.contains("lastGizmoLabelsEmpty.compareAndSet(false, true)"))

        val editorSrc = resolveProjectFile("app/src/main/java/com/example/ui/screens/EditorScreen.kt").readText()
        assertTrue("EditorScreen right quick-action stack must clear chip bar", editorSrc.contains("top = if (compactRightStack) 84.dp else 94.dp"))
        assertTrue("EditorScreen portrait Undo/Redo must elevate above coord pill", editorSrc.contains("bottom = if (!isWideBottomHud && showCoordPill) 52.dp else 8.dp"))
        assertTrue("EditorScreen portrait coord pill must use compact = !isWideBottomHud", editorSrc.contains("compact = !isWideBottomHud"))
    }
}
