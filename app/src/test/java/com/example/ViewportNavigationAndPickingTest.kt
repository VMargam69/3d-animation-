package com.example

import com.example.engine.animation.AnimationEvaluator
import com.example.engine.gl.GizmoAxisHit
import com.example.engine.gl.GlSceneRenderer
import com.example.engine.gl.RenderConfig
import com.example.engine.gl.SceneViewportPicker
import com.example.engine.gl.ShaderLibrary
import com.example.engine.gl.ViewportCameraMath
import com.example.engine.model.Aabb3D
import com.example.engine.model.BackdropPreset
import com.example.engine.model.CameraPreset
import com.example.engine.model.CharacterBuildSpec
import com.example.engine.model.CharacterMeshBuilder
import com.example.engine.model.EditorMode
import com.example.engine.model.Math3D
import com.example.engine.model.NodeType
import com.example.engine.model.PrimitiveKind
import com.example.engine.model.PrimitiveMeshFactory
import com.example.engine.model.SceneDocument
import com.example.engine.model.SceneNode
import com.example.engine.model.Transform3D
import com.example.engine.model.TransformTool
import com.example.engine.model.Vec3
import com.example.engine.model.ViewportCameraState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Verifies the upgraded 3D viewport navigation, pinch-to-zoom bounds, distance-invariant gizmo scaling,
 * 360-degree rotate-ring picking, 8-corner rotated AABB tap picking, 1:1 axis drag projection,
 * and POSE-mode IK handle gating.
 */
class ViewportNavigationAndPickingTest {

    private fun setupPickerForScene(
        scene: SceneDocument,
        width: Int = 1080,
        height: Int = 1920
    ): SceneViewportPicker {
        val picker = SceneViewportPicker()
        val evaluated = AnimationEvaluator.evaluate(scene, scene.timeline.currentFrame)
        val view = FloatArray(16)
        val proj = FloatArray(16)
        val camPos = picker.computeCameraMatrices(
            scene = scene,
            evaluated = evaluated,
            aspect = width.toFloat() / height.toFloat(),
            forExport = false,
            viewOut = view,
            projOut = proj,
            commitSnapshot = false
        )
        picker.updateCameraSnapshot(view, proj, camPos, width, height)
        return picker
    }

    @Test
    fun gizmoScale_staysConstantRelativeToDistanceAndClampsCleanly() {
        assertTrue("MIN_CAMERA_DISTANCE should stay close without clipping inside 1m cube (<= 0.30m)", SceneViewportPicker.MIN_CAMERA_DISTANCE <= 0.30f)
        assertTrue("MAX_CAMERA_DISTANCE should support wide aerial zoom >= 200m", SceneViewportPicker.MAX_CAMERA_DISTANCE >= 200f)
        assertTrue("MIN_NODE_SCALE should support miniature scale <= 0.02x", SceneViewportPicker.MIN_NODE_SCALE <= 0.02f)
        assertTrue("MAX_NODE_SCALE should support giant scale >= 50x", SceneViewportPicker.MAX_NODE_SCALE >= 50f)

        val macroScale = SceneViewportPicker.computeGizmoScale(Vec3.ZERO, Vec3(0f, 0f, 0.25f))
        val nearScale = SceneViewportPicker.computeGizmoScale(Vec3.ZERO, Vec3(0f, 0f, 0.8f))
        val midScale = SceneViewportPicker.computeGizmoScale(Vec3.ZERO, Vec3(0f, 0f, 6.0f))
        val farScale = SceneViewportPicker.computeGizmoScale(Vec3.ZERO, Vec3(0f, 0f, 30.0f))
        val maxScale = SceneViewportPicker.computeGizmoScale(Vec3.ZERO, Vec3(0f, 0f, 200.0f))
        assertTrue("Macro scale should clamp >= 0.06f, got $macroScale", macroScale >= 0.06f)
        assertTrue("Near scale ($nearScale) should exceed macro scale ($macroScale)", nearScale > macroScale)
        assertTrue("Mid scale ($midScale) should exceed near scale ($nearScale)", midScale > nearScale)
        assertTrue("Far scale ($farScale) should exceed mid scale ($midScale)", farScale > midScale)
        assertTrue("Max distance scale ($maxScale) should stay cleanly scaled <= 45.0f", maxScale in 30.0f..45.0f)

        val orthoScale = SceneViewportPicker.computeGizmoScale(
            gizmoOrigin = Vec3.ZERO,
            cameraPos = Vec3(0f, 0f, 100f),
            orthographic = true,
            orthoDistance = 10f
        )
        assertEquals(1.9f, orthoScale, 0.05f)
    }

    @Test
    fun rotatedObject_8CornerAabbAndTapPicking_hitsRotatedTip() {
        // Long bar along +X [0..4] rotated 90° around Y should span Z [-4..0] (or [0..4])
        val local = Aabb3D(Vec3(0f, 0f, -0.25f), Vec3(4f, 1f, 0.25f))
        val rotMat = Transform3D(position = Vec3.ZERO, rotation = Vec3(0f, 90f, 0f), scale = Vec3.ONE).toMatrix()
        val worldAabb = SceneViewportPicker.computeWorldAabbFrom8Corners(local, rotMat)

        assertTrue("Rotated bar X extent should collapse near 0.5f, got ${worldAabb.max.x - worldAabb.min.x}",
            (worldAabb.max.x - worldAabb.min.x) < 0.7f)
        assertTrue("Rotated bar Z extent should span ~4f, got ${worldAabb.max.z - worldAabb.min.z}",
            (worldAabb.max.z - worldAabb.min.z) > 3.8f)

        // End-to-end tap pick on a scaled+rotated cube positioned off-center
        val boxNode = SceneNode(
            id = "bar_node",
            name = "Rotated Bar",
            nodeType = NodeType.MESH,
            mesh = PrimitiveMeshFactory.createPrimitive(PrimitiveKind.CUBE),
            transform = Transform3D(
                position = Vec3(0f, 0.5f, 0f),
                rotation = Vec3(0f, 90f, 0f),
                scale = Vec3(4f, 0.6f, 0.4f)
            )
        )
        val scene = SceneDocument(
            nodes = listOf(boxNode),
            viewportCamera = ViewportCameraState(target = Vec3(0f, 0.5f, 0f), yawDeg = 35f, pitchDeg = 22f, distance = 8f)
        )
        val picker = setupPickerForScene(scene)
        // Project a point near the rotated Z tip (0, 0.5, 1.6)
        val tipScreen = picker.projectWorldToScreen(Vec3(0f, 0.5f, 1.6f))
        assertNotNull(tipScreen)
        val (pickedId, _) = picker.pickAtScreenPoint(RenderConfig(scene = scene), tipScreen!!.first, tipScreen.second)
        assertEquals("bar_node", pickedId)
    }

    @Test
    fun rotateGizmo_360RingPicking_hitsDiagonal45DegreePoint() {
        val cube = SceneNode(
            id = "cube_1",
            name = "Cube",
            nodeType = NodeType.MESH,
            mesh = PrimitiveMeshFactory.createPrimitive(PrimitiveKind.CUBE),
            transform = Transform3D(position = Vec3.ZERO)
        )
        val scene = SceneDocument(
            nodes = listOf(cube),
            viewportCamera = ViewportCameraState(target = Vec3.ZERO, yawDeg = 32f, pitchDeg = 20f, distance = 5.5f)
        )
        val picker = setupPickerForScene(scene)
        val aspect = picker.viewportW.toFloat() / picker.viewportH.toFloat()
        val gizmoScale = SceneViewportPicker.computeGizmoScale(
            gizmoOrigin = Vec3.ZERO,
            cameraPos = picker.lastCameraPos,
            viewportAspect = aspect
        )
        val ringRad = SceneViewportPicker.GIZMO_AXIS_LENGTH * gizmoScale * SceneViewportPicker.ROTATE_ARC_RADIUS_RATIO

        // 45° diagonal point on the camera-facing Y-rotation arc (XZ plane)
        val diag = (ringRad * 0.70710677f)
        val screenPt = picker.projectWorldToScreen(Vec3(diag, 0f, diag))
        assertNotNull(screenPt)
        val cfg = RenderConfig(
            scene = scene,
            selectedNodeId = "cube_1",
            transformTool = TransformTool.ROTATE,
            showGizmo = true
        )
        val hit = picker.pickGizmoAxisAtScreenPoint(cfg, screenPt!!.first, screenPt.second)
        assertEquals(GizmoAxisHit.Y, hit)
    }

    @Test
    fun axisDragProjection_tracksScreenDrag1To1FromAngledCamera() {
        val scene = SceneDocument(
            nodes = emptyList(),
            viewportCamera = ViewportCameraState(target = Vec3.ZERO, yawDeg = 40f, pitchDeg = 24f, distance = 6f)
        )
        val picker = setupPickerForScene(scene)
        val p0 = picker.projectWorldToScreen(Vec3.ZERO)!!
        val p1 = picker.projectWorldToScreen(Vec3(1f, 0f, 0f))!!

        // Dragging along the exact projected +X screen vector by 1 world unit should return ~(+1, 0, 0)
        val delta = picker.projectAxisDragDelta(Vec3.ZERO, GizmoAxisHit.X, p1.first - p0.first, p1.second - p0.second)
        assertTrue("Expected X delta ~1.0, got ${delta.x}", abs(delta.x - 1f) < 0.08f)
        assertEquals(0f, delta.y, 1e-4f)
        assertEquals(0f, delta.z, 1e-4f)
    }

    @Test
    fun ikHandlePicking_isStrictlyGatedToPoseMode() {
        val charNode = CharacterMeshBuilder.buildRiggedCharacterNode(CharacterBuildSpec(name = "Hero"))
        val scene = SceneDocument(
            nodes = listOf(charNode),
            viewportCamera = ViewportCameraState(target = Vec3(0f, 1.0f, 0f), yawDeg = 0f, pitchDeg = 10f, distance = 4.2f)
        )
        val picker = setupPickerForScene(scene)
        val cfgPose = RenderConfig(
            scene = scene,
            selectedNodeId = charNode.id,
            editorMode = EditorMode.POSE,
            ikEnabled = true
        )
        val cfgObject = cfgPose.copy(editorMode = EditorMode.OBJECT)

        val rightHandWorld = picker.getIkHandleWorldPos(cfgPose, charNode.id, com.example.engine.model.IkLimb.RIGHT_HAND)
        assertNotNull(rightHandWorld)
        val screenPt = picker.projectWorldToScreen(rightHandWorld!!)!!

        // In Object Mode, invisible IK handles MUST NOT steal touches from Move/Rotate/Scale gizmos!
        assertNull(
            "IK handle should NOT be pickable in Object Mode",
            picker.pickIkHandleAtScreenPoint(cfgObject, screenPt.first, screenPt.second)
        )
        // In Pose Mode, the IK handle MUST be pickable!
        val poseHit = picker.pickIkHandleAtScreenPoint(cfgPose, screenPt.first, screenPt.second)
        assertNotNull("IK handle MUST be pickable in Pose Mode", poseHit)
        assertEquals(charNode.id, poseHit!!.first)
    }

    @Test
    fun resolveOrbitAngles_matchesEveryCameraPreset() {
        assertEquals(0f to 0f, SceneViewportPicker.resolveOrbitAngles(CameraPreset.FRONT, 45f, 30f))
        assertEquals(180f to 0f, SceneViewportPicker.resolveOrbitAngles(CameraPreset.BACK, 45f, 30f))
        assertEquals(-90f to 0f, SceneViewportPicker.resolveOrbitAngles(CameraPreset.LEFT, 45f, 30f))
        assertEquals(90f to 0f, SceneViewportPicker.resolveOrbitAngles(CameraPreset.RIGHT, 45f, 30f))
        assertEquals(45f to 86f, SceneViewportPicker.resolveOrbitAngles(CameraPreset.TOP, 45f, 30f))
        assertEquals(45f to -86f, SceneViewportPicker.resolveOrbitAngles(CameraPreset.BOTTOM, 45f, 30f))
        assertEquals(45f to 88f, SceneViewportPicker.resolveOrbitAngles(CameraPreset.FREE, 45f, 99f))
    }

    @Test
    fun smoothOutlineNormals_onSharpCube_areWatertightUnitDiagonals() {
        val cube = PrimitiveMeshFactory.createPrimitive(PrimitiveKind.CUBE)
        val vertCount = cube.vertices.size / 3
        assertEquals(24, vertCount)

        val smooth = GlSceneRenderer.computePositionAveragedSmoothNormals(
            vertices = cube.vertices,
            normals = cube.normals,
            vertexCount = vertCount
        )
        assertEquals(cube.normals.size, smooth.size)

        val invSqrt3 = 1f / sqrt(3f)
        for (i in 0 until vertCount) {
            val nx = smooth[i * 3]
            val ny = smooth[i * 3 + 1]
            val nz = smooth[i * 3 + 2]
            val len = sqrt(nx * nx + ny * ny + nz * nz)
            assertEquals("Smooth normal $i must be unit length", 1f, len, 1e-3f)
            assertEquals("Cube corner normal |nx| should be 1/sqrt(3)", invSqrt3, abs(nx), 0.02f)
            assertEquals("Cube corner normal |ny| should be 1/sqrt(3)", invSqrt3, abs(ny), 0.02f)
            assertEquals("Cube corner normal |nz| should be 1/sqrt(3)", invSqrt3, abs(nz), 0.02f)
        }
    }

    @Test
    fun studioCanvasShadersAndDarkPalette_preserveSeamlessGridOutlineAndNeutralBackdrop() {
        assertTrue(ShaderLibrary.INFINITE_GRID_FRAGMENT_SHADER.contains("fwidth"))
        assertTrue(ShaderLibrary.INFINITE_GRID_FRAGMENT_SHADER.contains("uShadowMap"))
        assertTrue(ShaderLibrary.OUTLINE_VERTEX_SHADER.contains("aSmoothNormal"))
        assertTrue(ShaderLibrary.OUTLINE_VERTEX_SHADER.contains("uOutlinePx"))
        assertTrue(ShaderLibrary.SKY_FRAGMENT_SHADER.contains("uSunStrength"))
        assertTrue(ShaderLibrary.SKY_FRAGMENT_SHADER.contains("uAspect"))
        assertFalse(
            "Sky shader must not have the 0.72 horizon seam discontinuity",
            ShaderLibrary.SKY_FRAGMENT_SHADER.contains("uHorizonColor * 0.72")
        )

        val studioDark = BackdropPreset.STUDIO_DARK
        val topHex = studioDark.zenithHex.toInt()
        val topR = (topHex shr 16) and 0xFF
        val topG = (topHex shr 8) and 0xFF
        val topB = topHex and 0xFF
        assertTrue(
            "Studio Dark sky top should be neutral dark charcoal, got ($topR,$topG,$topB)",
            abs(topR - topG) <= 8 && abs(topG - topB) <= 8 && topR in 24..64
        )
    }

    @Test
    fun portraitAspectAwareGizmoScaleAndCameraOctantRotateArcs_stayCompactAndPickable() {
        val portraitScale = SceneViewportPicker.computeGizmoScale(
            gizmoOrigin = Vec3.ZERO,
            cameraPos = Vec3(0f, 0f, 6.0f),
            viewportAspect = 0.45f
        )
        val landscapeScale = SceneViewportPicker.computeGizmoScale(
            gizmoOrigin = Vec3.ZERO,
            cameraPos = Vec3(0f, 0f, 6.0f),
            viewportAspect = 1.77f
        )
        assertTrue(
            "Portrait gizmo scale ($portraitScale) must be significantly more compact than landscape ($landscapeScale)",
            portraitScale < landscapeScale * 0.75f
        )

        val (sx, sy, sz) = SceneViewportPicker.computeCameraOctantSigns(Vec3.ZERO, Vec3(-3f, 2f, 4f))
        assertEquals(-1f, sx, 1e-4f)
        assertEquals(1f, sy, 1e-4f)
        assertEquals(1f, sz, 1e-4f)
    }

    @Test
    fun gizmoBasis_rotatesWithCharacterInRotateModeAndTracksMoveOriginCleanly() {
        val cubeNode = SceneNode(
            id = "rot_cube",
            name = "Rotated Cube",
            nodeType = NodeType.MESH,
            mesh = PrimitiveMeshFactory.createPrimitive(PrimitiveKind.CUBE),
            transform = Transform3D(
                position = Vec3(1.5f, 0.5f, -2.0f),
                rotation = Vec3(0f, 90f, 0f),
                scale = Vec3(3.0f, 0.5f, 2.0f) // Non-uniform scale must NOT skew Rotate gizmo!
            )
        )
        val scene = SceneDocument(nodes = listOf(cubeNode))
        val evaluated = AnimationEvaluator.evaluate(scene, 0f)
        val nodeState = evaluated.nodeStates["rot_cube"]!!

        // Rotate mode: basis rotates with the node and stays orthonormal despite non-uniform scale
        val rotBasis = SceneViewportPicker.computeGizmoBasis(cubeNode, nodeState, TransformTool.ROTATE)
        assertEquals(1.5f, rotBasis.origin.x, 1e-3f)
        assertEquals(0.5f, rotBasis.origin.y, 1e-3f)
        assertEquals(-2.0f, rotBasis.origin.z, 1e-3f)
        assertEquals(1f, rotBasis.xAxis.length(), 1e-3f)
        assertEquals(1f, rotBasis.yAxis.length(), 1e-3f)
        assertEquals(1f, rotBasis.zAxis.length(), 1e-3f)
        assertEquals(0f, rotBasis.xAxis.dot(rotBasis.yAxis), 1e-3f)
        assertEquals(0f, rotBasis.yAxis.dot(rotBasis.zAxis), 1e-3f)
        assertEquals(0f, rotBasis.xAxis.dot(rotBasis.zAxis), 1e-3f)
        // Rotated 90° around Y -> local +X points along -Z, local +Z points along +X
        assertTrue("Rotated X axis should align with +/-Z, got ${rotBasis.xAxis}", abs(rotBasis.xAxis.z) > 0.98f)
        assertTrue("Rotated Z axis should align with +/-X, got ${rotBasis.zAxis}", abs(rotBasis.zAxis.x) > 0.98f)

        // Move & Scale modes stay clean world-orthogonal axes
        val moveBasis = SceneViewportPicker.computeGizmoBasis(cubeNode, nodeState, TransformTool.MOVE)
        assertEquals(1f, moveBasis.xAxis.x, 1e-4f)
        assertEquals(1f, moveBasis.yAxis.y, 1e-4f)
        assertEquals(1f, moveBasis.zAxis.z, 1e-4f)
        val scaleBasis = SceneViewportPicker.computeGizmoBasis(cubeNode, nodeState, TransformTool.SCALE)
        assertEquals(1f, scaleBasis.xAxis.x, 1e-4f)
        assertEquals(1f, scaleBasis.yAxis.y, 1e-4f)
        assertEquals(1f, scaleBasis.zAxis.z, 1e-4f)

        // Rigged character: Move gizmo tracks the character's live translated world hips position
        val hero = CharacterMeshBuilder.buildRiggedCharacterNode(CharacterBuildSpec(name = "Hero"))
            .let { it.copy(transform = it.transform.copy(position = Vec3(2.4f, 0.0f, -1.1f), rotation = Vec3(0f, 45f, 0f))) }
        val charScene = SceneDocument(nodes = listOf(hero))
        val charEval = AnimationEvaluator.evaluate(charScene, 0f)
        val charState = charEval.nodeStates[hero.id]!!
        val charMoveBasis = SceneViewportPicker.computeGizmoBasis(hero, charState, TransformTool.MOVE)
        assertEquals(2.4f, charMoveBasis.origin.x, 0.15f)
        assertTrue("Character gizmo Y should sit near torso/hips height (>0.5m), got ${charMoveBasis.origin.y}", charMoveBasis.origin.y > 0.5f)
        assertEquals(-1.1f, charMoveBasis.origin.z, 0.15f)
    }

    @Test
    fun rotateAxisAngleDelta_andGizmoScreenLabels_areAccurateAndFinite() {
        val cube = SceneNode(
            id = "cube_rot",
            name = "Cube",
            nodeType = NodeType.MESH,
            mesh = PrimitiveMeshFactory.createPrimitive(PrimitiveKind.CUBE),
            transform = Transform3D(position = Vec3.ZERO)
        )
        val scene = SceneDocument(
            nodes = listOf(cube),
            viewportCamera = ViewportCameraState(target = Vec3.ZERO, yawDeg = 0f, pitchDeg = 18f, distance = 5.5f)
        )
        val picker = setupPickerForScene(scene, width = 1080, height = 1920)
        val basis = com.example.engine.gl.GizmoBasis(origin = Vec3.ZERO)
        val center = picker.projectWorldToScreen(Vec3.ZERO)!!

        // Sweep 30° clockwise vs counter-clockwise around the Z axis on screen
        val r = 140f
        val x0 = center.first + r
        val y0 = center.second
        val rad30 = Math.toRadians(30.0)
        val xCw = center.first + (r * kotlin.math.cos(rad30)).toFloat()
        val yCw = center.second + (r * kotlin.math.sin(rad30)).toFloat()
        val xCcw = center.first + (r * kotlin.math.cos(-rad30)).toFloat()
        val yCcw = center.second + (r * kotlin.math.sin(-rad30)).toFloat()

        val degCw = picker.computeRotateAxisAngleDeltaDeg(basis, GizmoAxisHit.Z, x0, y0, xCw, yCw)
        val degCcw = picker.computeRotateAxisAngleDeltaDeg(basis, GizmoAxisHit.Z, x0, y0, xCcw, yCcw)
        assertTrue("CW sweep delta should be finite and ~30 deg, got $degCw", degCw.isFinite() && abs(abs(degCw) - 30f) < 2.0f)
        assertTrue("CCW sweep delta should have opposite sign to CW ($degCw vs $degCcw)", degCw * degCcw < 0f)

        // Screen labels project cleanly inside viewport bounds AND tapping directly on X/Y/Z badges picks the axis
        val gizmoScale = SceneViewportPicker.computeGizmoScale(Vec3.ZERO, picker.lastCameraPos, viewportAspect = 1080f / 1920f)
        for (tool in listOf(TransformTool.MOVE, TransformTool.ROTATE, TransformTool.SCALE)) {
            val labels = picker.computeGizmoScreenLabels(basis, tool, gizmoScale)
            assertNotNull("X badge missing for $tool", labels.xPos)
            assertNotNull("Y badge missing for $tool", labels.yPos)
            assertNotNull("Z badge missing for $tool", labels.zPos)
            val xPt = labels.xPos!!
            val yPt = labels.yPos!!
            val zPt = labels.zPos!!
            assertTrue("X badge should be inside viewport", xPt.first in 0f..1080f && xPt.second in 0f..1920f)
            assertTrue("Y badge should be inside viewport", yPt.first in 0f..1080f && yPt.second in 0f..1920f)
            assertTrue("Z badge should be inside viewport", zPt.first in 0f..1080f && zPt.second in 0f..1920f)

            val cfg = RenderConfig(scene = scene, selectedNodeId = "cube_rot", transformTool = tool, showGizmo = true)
            assertEquals("Tapping X badge must pick X for $tool", GizmoAxisHit.X, picker.pickGizmoAxisAtScreenPoint(cfg, xPt.first, xPt.second))
            assertEquals("Tapping Y badge must pick Y for $tool", GizmoAxisHit.Y, picker.pickGizmoAxisAtScreenPoint(cfg, yPt.first, yPt.second))
            assertEquals("Tapping Z badge must pick Z for $tool", GizmoAxisHit.Z, picker.pickGizmoAxisAtScreenPoint(cfg, zPt.first, zPt.second))
        }
        val selectLabels = picker.computeGizmoScreenLabels(basis, TransformTool.SELECT, gizmoScale)
        assertNull(selectLabels.xPos)

        // Verify silky studio cyclorama anti-banding dithering, 3D floor veil, and Blender base-10 LOD grid
        assertTrue(ShaderLibrary.SKY_FRAGMENT_SHADER.contains("dither"))
        assertTrue(ShaderLibrary.MESH_FRAGMENT_SHADER.contains("dither"))
        assertTrue(ShaderLibrary.INFINITE_GRID_FRAGMENT_SHADER.contains("floorVeilAlpha"))
        assertTrue(ShaderLibrary.INFINITE_GRID_FRAGMENT_SHADER.contains("minorLine"))
        assertTrue(ShaderLibrary.INFINITE_GRID_FRAGMENT_SHADER.contains("uGridScaleDist"))
        assertTrue(ShaderLibrary.INFINITE_GRID_FRAGMENT_SHADER.contains("uPlaneExtent"))
        assertTrue(ShaderLibrary.INFINITE_GRID_FRAGMENT_SHADER.contains("horizDist"))
        assertTrue(ShaderLibrary.INFINITE_GRID_FRAGMENT_SHADER.contains("log(10.0)"))
        assertTrue(ShaderLibrary.INFINITE_GRID_FRAGMENT_SHADER.contains("nyquistFade"))
    }

    @Test
    fun localAxisEulerRotation_matchesExactPostMultipliedMatrixAndPasses90DegSmoothly() {
        // Object tilted 90° around Z, then rotated +30° around its local Y ring
        val startRot = Vec3(15f, 35f, 90f)
        val nextRot = Math3D.rotateEulerAroundLocalAxis(startRot, axisIndex = 1, deltaDeg = 30f)

        val expectedMat = Math3D.multiply(
            Math3D.createTrsMatrix(Vec3.ZERO, startRot, Vec3.ONE),
            Math3D.createTrsMatrix(Vec3.ZERO, Vec3(0f, 30f, 0f), Vec3.ONE)
        )
        val actualMat = Math3D.createTrsMatrix(Vec3.ZERO, nextRot, Vec3.ONE)
        for (i in 0 until 16) {
            assertEquals("Matrix entry $i must match exact local-axis rotation", expectedMat[i], actualMat[i], 1e-3f)
        }

        // Smooth continuous pass over rx = 90° without a 180° Euler jump
        var rot = Vec3(85f, 10f, 0f)
        rot = Math3D.rotateEulerAroundLocalAxis(rot, axisIndex = 0, deltaDeg = 10f)
        assertTrue("Continuous X rotation past 90° should reach ~95°, got $rot", abs(rot.x - 95f) < 1.5f)
        assertTrue("Y should stay near 10° without 180° flip, got $rot", abs(rot.y - 10f) < 1.5f)
    }

    @Test
    fun hiddenNodeGizmoNotPickable_andFarZoomAxisDragAndRootRingScaleAccurately() {
        val hiddenCube = SceneNode(
            id = "hidden_cube",
            name = "Hidden Cube",
            nodeType = NodeType.MESH,
            mesh = PrimitiveMeshFactory.createPrimitive(PrimitiveKind.CUBE),
            transform = Transform3D(position = Vec3.ZERO),
            visible = false
        )
        val hiddenScene = SceneDocument(
            nodes = listOf(hiddenCube),
            viewportCamera = ViewportCameraState(target = Vec3.ZERO, yawDeg = 30f, pitchDeg = 20f, distance = 5.5f)
        )
        val hiddenPicker = setupPickerForScene(hiddenScene)
        val xTip = hiddenPicker.projectWorldToScreen(Vec3(0.8f, 0f, 0f))!!
        val hiddenCfg = RenderConfig(
            scene = hiddenScene,
            selectedNodeId = "hidden_cube",
            transformTool = TransformTool.MOVE,
            showGizmo = true
        )
        assertEquals(
            "Hidden node gizmo must NOT be pickable",
            GizmoAxisHit.NONE,
            hiddenPicker.pickGizmoAxisAtScreenPoint(hiddenCfg, xTip.first, xTip.second)
        )

        // Far-zoom 200m 1:1 axis drag projection (must move ~20m accurately without falling back to +/-4f clamp)
        val farScene = SceneDocument(
            nodes = emptyList(),
            viewportCamera = ViewportCameraState(target = Vec3.ZERO, yawDeg = 35f, pitchDeg = 22f, distance = 200f)
        )
        val farPicker = setupPickerForScene(farScene)
        val p0 = farPicker.projectWorldToScreen(Vec3.ZERO)!!
        val p20 = farPicker.projectWorldToScreen(Vec3(20f, 0f, 0f))!!
        val farDelta = farPicker.projectAxisDragDelta(Vec3.ZERO, GizmoAxisHit.X, p20.first - p0.first, p20.second - p0.second)
        assertTrue("Expected ~20m X drag at 200m zoom, got ${farDelta.x}", abs(farDelta.x - 20f) < 1.5f)

        // Ground Root Ring scales cleanly with character horizontal scale
        val r1 = SceneViewportPicker.computeCharacterRootRingRadius(Math3D.createTrsMatrix(Vec3.ZERO, Vec3.ZERO, Vec3(1f, 1f, 1f)))
        val r5 = SceneViewportPicker.computeCharacterRootRingRadius(Math3D.createTrsMatrix(Vec3.ZERO, Vec3.ZERO, Vec3(5f, 5f, 5f)))
        assertEquals(0.44f, r1, 1e-3f)
        assertEquals(2.20f, r5, 1e-2f)
    }

    @Test
    fun anchoredPinchZoom_reversesInstantlyAfterMaxPinchAndNeverDriftsTargetIntoSky() {
        val startCam = ViewportCameraState(target = Vec3(0f, 0.5f, 0f), yawDeg = 32f, pitchDeg = 22f, distance = 12f)
        val minSpan = 12f

        // 1. Pinch all the way OUT to MAX_CAMERA_DISTANCE (200m) — target MUST NOT drift into empty sky/underground!
        val outRes = ViewportCameraMath.computeAnchoredPinchDistance(
            anchorDistance = startCam.distance,
            anchorSpanPx = 400f,
            currentSpanPx = 12f,
            minSpanPx = minSpan
        )
        assertEquals(SceneViewportPicker.MAX_CAMERA_DISTANCE, outRes.distance, 1e-3f)
        assertTrue("Hitting MAX_CAMERA_DISTANCE must flag hitClamp for instant re-anchoring", outRes.hitClamp)

        val maxedOutCam = ViewportCameraMath.applyDistanceAndPan(
            cam = startCam,
            targetDistance = outRes.distance,
            normPanX = 0f,
            normPanY = 0f
        )
        assertEquals(SceneViewportPicker.MAX_CAMERA_DISTANCE, maxedOutCam.distance, 1e-3f)
        assertEquals("Target X must stay centered after max zoom-out", startCam.target.x, maxedOutCam.target.x, 1e-5f)
        assertEquals("Target Y must NOT drift into sky after max zoom-out", startCam.target.y, maxedOutCam.target.y, 1e-5f)
        assertEquals("Target Z must stay centered after max zoom-out", startCam.target.z, maxedOutCam.target.z, 1e-5f)

        // 2. After re-anchoring at MAX clamp, spreading fingers even 10% immediately zooms back IN (zero dead zone!)
        val reverseFromMax = ViewportCameraMath.computeAnchoredPinchDistance(
            anchorDistance = outRes.distance,
            anchorSpanPx = minSpan,
            currentSpanPx = minSpan * 1.10f,
            minSpanPx = minSpan
        )
        assertFalse(reverseFromMax.hitClamp)
        assertTrue(
            "Reversing from MAX pinch must immediately reduce distance (< 200m), got ${reverseFromMax.distance}",
            reverseFromMax.distance < SceneViewportPicker.MAX_CAMERA_DISTANCE - 10f
        )

        // 3. Pinch all the way IN to MIN_CAMERA_DISTANCE (0.25m), then pinch inward 10% -> immediately zooms OUT!
        val inRes = ViewportCameraMath.computeAnchoredPinchDistance(
            anchorDistance = startCam.distance,
            anchorSpanPx = 20f,
            currentSpanPx = 1200f,
            minSpanPx = minSpan
        )
        assertEquals(SceneViewportPicker.MIN_CAMERA_DISTANCE, inRes.distance, 1e-4f)
        assertTrue("Hitting MIN_CAMERA_DISTANCE must flag hitClamp for instant re-anchoring", inRes.hitClamp)

        val reverseFromMin = ViewportCameraMath.computeAnchoredPinchDistance(
            anchorDistance = inRes.distance,
            anchorSpanPx = 1200f,
            currentSpanPx = 1080f,
            minSpanPx = minSpan
        )
        assertFalse(reverseFromMin.hitClamp)
        assertTrue(
            "Reversing from MIN pinch must immediately increase distance (> 0.25m), got ${reverseFromMin.distance}",
            reverseFromMin.distance > SceneViewportPicker.MIN_CAMERA_DISTANCE + 0.02f
        )

        // 4. Pinching fingers completely closed (span = 1px < minSpanPx) stays finite & recovers on spread
        val closedRes = ViewportCameraMath.computeAnchoredPinchDistance(
            anchorDistance = 12f,
            anchorSpanPx = 200f,
            currentSpanPx = 1f,
            minSpanPx = minSpan
        )
        assertTrue(closedRes.distance.isFinite())
        val spreadAfterClosed = ViewportCameraMath.computeAnchoredPinchDistance(
            anchorDistance = closedRes.distance,
            anchorSpanPx = minSpan,
            currentSpanPx = minSpan * 2.0f,
            minSpanPx = minSpan
        )
        assertTrue(
            "Spreading fingers after fully-closed pinch must immediately zoom back in",
            spreadAfterClosed.distance < closedRes.distance * 0.6f
        )

        // 5. Verify extreme macro (0.25m) and aerial (200m) zoom clamping & non-finite safety
        var c = startCam
        repeat(20) { c = ViewportCameraMath.applyZoom(c, 2.5f) }
        assertEquals(SceneViewportPicker.MIN_CAMERA_DISTANCE, c.distance, 1e-4f)
        repeat(30) { c = ViewportCameraMath.applyZoom(c, 0.4f) }
        assertEquals(SceneViewportPicker.MAX_CAMERA_DISTANCE, c.distance, 1e-3f)
        assertEquals(c, ViewportCameraMath.applyZoom(c, Float.NaN))

        // 6. Verify optimized 3D floor grid shader uses CPU-hoisted LOD uniforms and preserves Early-Z (no discard)
        assertTrue(ShaderLibrary.INFINITE_GRID_FRAGMENT_SHADER.contains("uGridLodCells"))
        assertTrue(ShaderLibrary.INFINITE_GRID_FRAGMENT_SHADER.contains("uGridLodWeights"))
        assertFalse(
            "Infinite grid fragment shader must avoid 'discard' so mobile GPUs preserve hardware Early-Z culling",
            ShaderLibrary.INFINITE_GRID_FRAGMENT_SHADER.contains("discard;")
        )
    }
}
