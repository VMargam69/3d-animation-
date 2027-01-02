package com.example

import com.example.engine.animation.EvaluatedNodeState
import com.example.engine.animation.FacialAnimationState
import com.example.engine.filament.FilamentFacialOverlayRenderer
import com.example.engine.filament.FilamentMaterialLibrary
import com.example.engine.filament.FilamentOverlayRenderer
import com.example.engine.filament.FilamentSceneSync
import com.example.engine.filament.FilamentShaderKind
import com.example.engine.filament.FilamentVideoFrameProvider
import com.example.engine.filament.OverlayVertexBatch
import com.example.engine.model.BoneNode
import com.example.engine.model.ChromaKeyMode
import com.example.engine.model.Keyframe
import com.example.engine.model.KeyframeProperty
import com.example.engine.model.MaterialData
import com.example.engine.model.Math3D
import com.example.engine.model.MediaPlaneData
import com.example.engine.model.MeshData
import com.example.engine.model.NodeType
import com.example.engine.model.SceneDocument
import com.example.engine.model.SceneNode
import com.example.engine.model.ShadingMode
import com.example.engine.model.SkeletonData
import com.example.engine.model.TimelineState
import com.example.engine.model.Transform3D
import com.example.engine.model.Vec3
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sqrt

class Phase15JFacialWireframeMotionPathMediaPlaneTest {

    private fun simpleBoxMesh(): MeshData {
        val verts = floatArrayOf(
            -0.3f, 0.0f, -0.2f,
             0.3f, 0.0f, -0.2f,
             0.3f, 1.8f,  0.2f,
            -0.3f, 1.8f,  0.2f
        )
        val norms = floatArrayOf(
            0f, 0f, 1f,
            0f, 0f, 1f,
            0f, 0f, 1f,
            0f, 0f, 1f
        )
        val uvs = floatArrayOf(0f, 0f, 1f, 0f, 1f, 1f, 0f, 1f)
        val indices = intArrayOf(0, 1, 2, 0, 2, 3)
        return MeshData(vertices = verts, normals = norms, uvs = uvs, indices = indices)
    }

    @Test
    fun facialQuads_inactiveAndNeutral_emitZeroQuads() {
        val pos = FloatArray(FilamentFacialOverlayRenderer.MAX_FACIAL_QUADS * 12)
        val col = ByteArray(FilamentFacialOverlayRenderer.MAX_FACIAL_QUADS * 16)
        val headMat = Math3D.identity()
        val extents = Vec3(0.2f, 0.24f, 0.18f)

        assertFalse(FilamentFacialOverlayRenderer.hasActiveFacialFeature(FacialAnimationState.NEUTRAL))
        val neutralCount = FilamentFacialOverlayRenderer.buildFacialFeatureQuads(
            FacialAnimationState.NEUTRAL, headMat, extents, pos, col
        )
        assertEquals(0, neutralCount)

        val activeButFlat = FacialAnimationState(active = true)
        assertFalse(FilamentFacialOverlayRenderer.hasActiveFacialFeature(activeButFlat))
        assertEquals(
            0,
            FilamentFacialOverlayRenderer.buildFacialFeatureQuads(activeButFlat, headMat, extents, pos, col)
        )
    }

    @Test
    fun facialQuads_smileAngryBlinkLipSync_emitFiniteQuads() {
        val pos = FloatArray(FilamentFacialOverlayRenderer.MAX_FACIAL_QUADS * 12)
        val col = ByteArray(FilamentFacialOverlayRenderer.MAX_FACIAL_QUADS * 16)
        val headMat = Math3D.identity()
        val extents = Vec3(0.22f, 0.26f, 0.2f)

        val states = listOf(
            FacialAnimationState(active = true, mouthSmile = 0.9f, browRaise = 0.35f),
            FacialAnimationState(active = true, browTilt = -0.95f, eyeSquint = 0.6f, mouthSmile = -0.5f),
            FacialAnimationState(active = true, blinkAmount = 1.0f),
            FacialAnimationState(active = true, mouthOpen = 0.85f, mouthWidth = 1.25f)
        )

        for (st in states) {
            assertTrue(FilamentFacialOverlayRenderer.hasActiveFacialFeature(st))
            val qCount = FilamentFacialOverlayRenderer.buildFacialFeatureQuads(st, headMat, extents, pos, col)
            assertTrue("Expected positive quads for $st", qCount > 0)
            for (i in 0 until qCount * 12) {
                assertTrue("Non-finite coordinate at $i for $st", pos[i].isFinite())
            }
        }
    }

    @Test
    fun facialQuads_fullBlinkHidesPupils_andRespectsMaxQuads() {
        val posOpen = FloatArray(64 * 12)
        val colOpen = ByteArray(64 * 16)
        val posClosed = FloatArray(64 * 12)
        val colClosed = ByteArray(64 * 16)
        val headMat = Math3D.identity()
        val extents = Vec3(0.2f, 0.24f, 0.18f)

        // Open wide eyes + talking mouth: 2 lids + 2 pupils + 2 brows + 3 mouth = 9 quads
        val openWide = FacialAnimationState(active = true, eyeWide = 0.8f, mouthOpen = 0.8f, mouthWidth = 1.3f, mouthSmile = 0.5f)
        val qOpen = FilamentFacialOverlayRenderer.buildFacialFeatureQuads(openWide, headMat, extents, posOpen, colOpen)

        // Full blink (blinkAmount = 1.0f): hides 2 pupils -> 2 lids + 2 brows + 3 mouth = 7 quads
        val fullBlink = FacialAnimationState(active = true, blinkAmount = 1.0f, mouthOpen = 0.8f, mouthWidth = 1.3f, mouthSmile = 0.5f)
        val qClosed = FilamentFacialOverlayRenderer.buildFacialFeatureQuads(fullBlink, headMat, extents, posClosed, colClosed)

        assertEquals(9, qOpen)
        assertEquals(7, qClosed)

        // Cap enforcement
        val capped = FilamentFacialOverlayRenderer.buildFacialFeatureQuads(
            openWide, headMat, extents, posOpen, colOpen, startQuad = 0, maxQuads = 4
        )
        assertEquals(4, capped)
    }

    @Test
    fun headAnchor_tracksRiggedHeadBone_andFallsBackToMeshBounds() {
        val skel = SkeletonData(
            bones = listOf(
                BoneNode(id = "root", name = "Root", parentId = null, localOffset = Vec3(0f, 0f, 0f), length = 0.6f),
                BoneNode(id = "head", name = "Head", parentId = "root", localOffset = Vec3(0f, 1.3f, 0f), length = 0.3f)
            )
        )
        val riggedNode = SceneNode(
            id = "char_rig",
            name = "Rigged Hero",
            nodeType = NodeType.CHARACTER,
            mesh = simpleBoxMesh(),
            skeleton = skel
        )
        val worldShift = Math3D.identity().also {
            it[12] = 2.0f
            it[13] = 0.0f
            it[14] = -1.0f
        }
        val evalRig = EvaluatedNodeState(
            nodeId = riggedNode.id,
            visible = true,
            transform = Transform3D(position = Vec3(2f, 0f, -1f)),
            worldMatrix = worldShift,
            boneRotations = emptyMap(),
            cameraFov = 45f
        )
        val (rigHeadMat, rigHalf) = FilamentFacialOverlayRenderer.resolveHeadAnchorWorldMatrix(riggedNode, evalRig)
        assertEquals(2.0f, rigHeadMat[12], 1e-4f)
        assertTrue("Expected head anchor above bone offset 1.3", rigHeadMat[13] > 1.3f)
        assertEquals(-1.0f, rigHeadMat[14], 1e-4f)
        assertTrue(rigHalf.x > 0.08f && rigHalf.y > 0.08f)

        val unriggedNode = SceneNode(
            id = "char_plain",
            name = "Plain Character",
            nodeType = NodeType.CHARACTER,
            mesh = simpleBoxMesh(),
            skeleton = null
        )
        val evalPlain = evalRig.copy(nodeId = unriggedNode.id)
        val (plainHeadMat, plainHalf) = FilamentFacialOverlayRenderer.resolveHeadAnchorWorldMatrix(unriggedNode, evalPlain)
        assertEquals(2.0f, plainHeadMat[12], 1e-4f)
        // max.y (1.8) - halfH (0.9) * 0.22 = 1.602
        assertEquals(1.602f, plainHeadMat[13], 1e-3f)
        assertEquals(-1.0f, plainHeadMat[14], 1e-4f)
        assertTrue(plainHalf.x >= 0.1f && plainHalf.y >= 0.1f)
    }

    @Test
    fun wireframeMode_activatesOnlyForWireframe_withDistinctColors() {
        assertTrue(FilamentOverlayRenderer.shouldRenderGlobalWireframe(ShadingMode.WIREFRAME))
        assertFalse(FilamentOverlayRenderer.shouldRenderGlobalWireframe(ShadingMode.SOLID))
        assertFalse(FilamentOverlayRenderer.shouldRenderGlobalWireframe(ShadingMode.MATERIAL))
        assertFalse(FilamentOverlayRenderer.shouldRenderGlobalWireframe(ShadingMode.TOON))

        val selColor = FilamentOverlayRenderer.resolveWireframeColor(isSelected = true, isCharacter = false)
        val unselProp = FilamentOverlayRenderer.resolveWireframeColor(isSelected = false, isCharacter = false)
        val unselChar = FilamentOverlayRenderer.resolveWireframeColor(isSelected = false, isCharacter = true)

        assertTrue("Selected wireframe must differ from unselected prop", !selColor.contentEquals(unselProp))
        assertTrue("Selected wireframe must differ from unselected char", !selColor.contentEquals(unselChar))
        assertTrue(selColor[2] > unselProp[2] * 0.9f)
    }

    @Test
    fun wireframeMaterial_routesToOpaquePbrLitPro() {
        assertTrue(FilamentMaterialLibrary.isWireframeFillMode(ShadingMode.WIREFRAME))
        assertFalse(FilamentMaterialLibrary.isWireframeFillMode(ShadingMode.SOLID))
        assertFalse(FilamentMaterialLibrary.isWireframeFillMode(ShadingMode.TOON))

        val glassMat = MaterialData(shaderStyle = "GLASS", opacity = 0.3f, ior = 1.5f)
        val toonMat = MaterialData(shaderStyle = "TOON")
        val skinMat = MaterialData(shaderStyle = "SKIN", subsurface = 0.5f)

        assertEquals(
            FilamentShaderKind.PBR_LIT_PRO,
            FilamentMaterialLibrary.resolveShaderKind(glassMat, ShadingMode.WIREFRAME)
        )
        assertEquals(
            FilamentShaderKind.PBR_LIT_PRO,
            FilamentMaterialLibrary.resolveShaderKind(toonMat, ShadingMode.WIREFRAME)
        )
        assertEquals(
            FilamentShaderKind.PBR_LIT_PRO,
            FilamentMaterialLibrary.resolveShaderKind(skinMat, ShadingMode.WIREFRAME)
        )
    }

    @Test
    fun motionPath_splitsPastFuture_andAppendsSplineDiamondsMarker() {
        assertTrue(FilamentOverlayRenderer.classifyMotionPathSegment(0.0f, 0.5f))
        assertTrue(FilamentOverlayRenderer.classifyMotionPathSegment(0.5f, 0.5f))
        assertFalse(FilamentOverlayRenderer.classifyMotionPathSegment(0.51f, 0.5f))
        assertFalse(FilamentOverlayRenderer.classifyMotionPathSegment(1.0f, 0.0f))

        val node = SceneNode(id = "mover", name = "Mover", nodeType = NodeType.MESH, mesh = simpleBoxMesh())
        val twoKfScene = SceneDocument(
            nodes = listOf(node),
            timeline = TimelineState(
                currentFrame = 15f,
                totalFrames = 60,
                keyframes = listOf(
                    Keyframe(targetNodeId = "mover", frame = 0, property = KeyframeProperty.POSITION, vec3Value = Vec3(0f, 0f, 0f)),
                    Keyframe(targetNodeId = "mover", frame = 30, property = KeyframeProperty.POSITION, vec3Value = Vec3(4f, 2f, 0f))
                )
            )
        )

        val batch = OverlayVertexBatch(256)
        FilamentOverlayRenderer.appendMotionTrajectory(batch, twoKfScene, selectedNodeId = "mover", currentFrame = 15f)
        assertTrue("Expected spline segments + diamonds + marker", batch.vertexCount > 30)

        // Safe no-op with < 2 keyframes
        val oneKfScene = twoKfScene.copy(
            timeline = twoKfScene.timeline.copy(keyframes = twoKfScene.timeline.keyframes.take(1))
        )
        val emptyBatch = OverlayVertexBatch(64)
        FilamentOverlayRenderer.appendMotionTrajectory(emptyBatch, oneKfScene, selectedNodeId = "mover", currentFrame = 0f)
        assertEquals(0, emptyBatch.vertexCount)
    }

    @Test
    fun billboardMatrix_facesCameraPreservesPosScale_andGuardsOverhead() {
        val base = floatArrayOf(
            2f, 0f, 0f, 0f,
            0f, 3f, 0f, 0f,
            0f, 0f, 4f, 0f,
            5f, 1f, -2f, 1f
        )
        val cam = Vec3(5f, 1f, 8f)
        val out = FilamentSceneSync.computeBillboardWorldMatrix(base, cam)

        // Position preserved exactly
        assertEquals(5f, out[12], 1e-4f)
        assertEquals(1f, out[13], 1e-4f)
        assertEquals(-2f, out[14], 1e-4f)

        // Column scales preserved exactly
        val sx = sqrt(out[0] * out[0] + out[1] * out[1] + out[2] * out[2])
        val sy = sqrt(out[4] * out[4] + out[5] * out[5] + out[6] * out[6])
        val sz = sqrt(out[8] * out[8] + out[9] * out[9] + out[10] * out[10])
        assertEquals(2f, sx, 1e-4f)
        assertEquals(3f, sy, 1e-4f)
        assertEquals(4f, sz, 1e-4f)

        // +Z faces camera (0, 0, +1)
        assertEquals(0f, out[8] / sz, 1e-4f)
        assertEquals(0f, out[9] / sz, 1e-4f)
        assertEquals(1f, out[10] / sz, 1e-4f)

        // Overhead collinearity guard: directly above plane, zero NaN
        val overhead = FilamentSceneSync.computeBillboardWorldMatrix(base, Vec3(5f, 20f, -2f))
        for (i in overhead.indices) {
            assertTrue("NaN/Inf in overhead billboard at $i", overhead[i].isFinite())
        }
        val ozLen = sqrt(overhead[8] * overhead[8] + overhead[9] * overhead[9] + overhead[10] * overhead[10])
        assertTrue(abs(overhead[9] / ozLen - 1f) < 1e-3f)
    }

    @Test
    fun chromaKey_zeroesBlackAndGreen_preservesForeground_andSkipsNone() {
        val pureBlack = 0xFF000000.toInt()
        val pureGreen = 0xFF00FF00.toInt()
        val brightRed = 0xFFFF2020.toInt()

        val nonePixels = intArrayOf(pureBlack, pureGreen, brightRed)
        val noneOut = FilamentMaterialLibrary.applyChromaKeyToArgbPixels(nonePixels.copyOf(), ChromaKeyMode.NONE, 0.25f)
        assertArrayEquals(nonePixels, noneOut)

        val blackKeyed = FilamentMaterialLibrary.applyChromaKeyToArgbPixels(
            intArrayOf(pureBlack, brightRed), ChromaKeyMode.BLACK, 0.22f
        )
        assertEquals(0, (blackKeyed[0] ushr 24) and 0xFF)
        assertTrue(((blackKeyed[1] ushr 24) and 0xFF) > 220)

        val greenKeyed = FilamentMaterialLibrary.applyChromaKeyToArgbPixels(
            intArrayOf(pureGreen, brightRed), ChromaKeyMode.GREEN, 0.25f
        )
        assertEquals(0, (greenKeyed[0] ushr 24) and 0xFF)
        assertTrue(((greenKeyed[1] ushr 24) and 0xFF) > 220)
    }

    @Test
    fun videoSampleTime_deterministicLoopingAndQuantized() {
        // 30 FPS, 2000ms loop: frame 0 -> 0, frame 60 -> wraps to 0
        assertEquals(0L, FilamentVideoFrameProvider.computeVideoSampleTimeUs(0f, 30, 2000L))
        assertEquals(0L, FilamentVideoFrameProvider.computeVideoSampleTimeUs(60f, 30, 2000L))

        val f15 = FilamentVideoFrameProvider.computeVideoSampleTimeUs(15f, 30, 2000L)
        val f75 = FilamentVideoFrameProvider.computeVideoSampleTimeUs(75f, 30, 2000L)
        assertEquals("Should loop cleanly modulo durationMs", f15, f75)
        assertTrue(f15 in 460_000L..505_000L)

        // Sub-frame quantization produces identical timestamp
        val qA = FilamentVideoFrameProvider.computeVideoSampleTimeUs(10.05f, 30, 5000L)
        val qB = FilamentVideoFrameProvider.computeVideoSampleTimeUs(10.25f, 30, 5000L)
        assertEquals(qA, qB)

        // Negative / NaN frames clamp safely to 0
        assertEquals(0L, FilamentVideoFrameProvider.computeVideoSampleTimeUs(-5f, 30, 2000L))
        assertEquals(0L, FilamentVideoFrameProvider.computeVideoSampleTimeUs(Float.NaN, 30, 2000L))
    }

    @Test
    fun videoFrameProvider_nullContextOrMissingUri_returnsNullSafely() {
        val provider = FilamentVideoFrameProvider(context = null)
        val videoPlane = MediaPlaneData(
            mediaUri = "content://example/clip.mp4",
            isVideo = true,
            chromaKeyMode = ChromaKeyMode.BLACK
        )
        assertNull(provider.getVideoTexture(null, "node_1", videoPlane, frame = 10f, fps = 30))

        val missingUri = MediaPlaneData(mediaUri = "", isVideo = true)
        assertNull(provider.getVideoTexture(null, "node_2", missingUri, frame = 0f, fps = 30))

        val staticImage = MediaPlaneData(mediaUri = "content://example/still.png", isVideo = false)
        assertNull(provider.getVideoTexture(null, "node_3", staticImage, frame = 0f, fps = 30))
    }
}
