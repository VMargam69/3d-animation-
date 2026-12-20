package com.example.engine.gl

import android.opengl.GLES30
import android.opengl.Matrix
import com.example.engine.model.RealismPassConfig
import kotlin.math.abs

/**
 * Self-contained half-resolution GLES 3.0 Screen-Space Ambient Occlusion (SSAO) pass
 * with separable edge-preserving bilateral blur and multiplicative contact-shadow composite.
 *
 * Automatically bypassed when:
 * - `ssaoEnabled == false`
 * - `greenScreenEnabled == true` (preserves 100% pure `#00FF00` chroma-key backgrounds)
 * - `ssaoStrength <= 0.01f`
 *
 * Zero third-party native dependencies; clean `resize(...)`, `resetOnContextLost()`, and `release()`.
 */
internal class GlSsaoPass {

    companion object {
        fun shouldRunSsao(
            ssaoEnabled: Boolean,
            greenScreenEnabled: Boolean,
            ssaoStrength: Float
        ): Boolean = ssaoEnabled && !greenScreenEnabled && ssaoStrength > 0.01f

        fun shouldRunSsao(config: RealismPassConfig, greenScreenEnabled: Boolean): Boolean =
            shouldRunSsao(config.ssaoEnabled, greenScreenEnabled, config.ssaoStrength)

        fun halfResolutionDimensions(fullWidth: Int, fullHeight: Int): Pair<Int, Int> {
            val w = (fullWidth.coerceAtLeast(2) / 2).coerceAtLeast(1)
            val h = (fullHeight.coerceAtLeast(2) / 2).coerceAtLeast(1)
            return w to h
        }
    }

    private var halfW: Int = 0
    private var halfH: Int = 0

    // Half-res depth capture FBO (uses existing depth-only shadow shader with camera viewProj)
    var depthFbo: Int = 0
        private set
    var depthTex: Int = 0
        private set

    // Half-res raw SSAO FBO + bilateral blur ping-pong FBO
    private var ssaoFbo: Int = 0
    private var ssaoTex: Int = 0
    private var blurFboH: Int = 0
    private var blurTexH: Int = 0
    private var blurFboV: Int = 0
    private var blurTexV: Int = 0
    private var ready: Boolean = false

    // Compiled shader programs
    private var ssaoProgram: Int = 0
    private var blurProgram: Int = 0
    private var compositeProgram: Int = 0

    // Cached uniform locations
    private var uSsaoDepthTex: Int = -1
    private var uSsaoTexelSize: Int = -1
    private var uSsaoStrength: Int = -1
    private var uSsaoRadius: Int = -1
    private var uSsaoNear: Int = -1
    private var uSsaoFar: Int = -1
    private var uSsaoGreenScreen: Int = -1

    private var uBlurTex: Int = -1
    private var uBlurDepthTex: Int = -1
    private var uBlurDirection: Int = -1
    private var uBlurTexelSize: Int = -1

    private var uCompAoTex: Int = -1
    private var uCompGreenScreen: Int = -1

    private val cameraViewProj = FloatArray(16)

    fun initPrograms() {
        ssaoProgram = ShaderLibrary.compileProgram(
            ShaderLibrary.SSAO_VERTEX_SHADER,
            ShaderLibrary.SSAO_FRAGMENT_SHADER
        )
        blurProgram = ShaderLibrary.compileProgram(
            ShaderLibrary.SSAO_VERTEX_SHADER,
            ShaderLibrary.SSAO_BLUR_FRAGMENT_SHADER
        )
        compositeProgram = ShaderLibrary.compileProgram(
            ShaderLibrary.SSAO_VERTEX_SHADER,
            ShaderLibrary.SSAO_COMPOSITE_FRAGMENT_SHADER
        )
        if (ssaoProgram != 0) {
            uSsaoDepthTex = GLES30.glGetUniformLocation(ssaoProgram, "uDepthTex")
            uSsaoTexelSize = GLES30.glGetUniformLocation(ssaoProgram, "uTexelSize")
            uSsaoStrength = GLES30.glGetUniformLocation(ssaoProgram, "uSsaoStrength")
            uSsaoRadius = GLES30.glGetUniformLocation(ssaoProgram, "uSsaoRadius")
            uSsaoNear = GLES30.glGetUniformLocation(ssaoProgram, "uNear")
            uSsaoFar = GLES30.glGetUniformLocation(ssaoProgram, "uFar")
            uSsaoGreenScreen = GLES30.glGetUniformLocation(ssaoProgram, "uGreenScreen")
        }
        if (blurProgram != 0) {
            uBlurTex = GLES30.glGetUniformLocation(blurProgram, "uAoTex")
            uBlurDepthTex = GLES30.glGetUniformLocation(blurProgram, "uDepthTex")
            uBlurDirection = GLES30.glGetUniformLocation(blurProgram, "uDirection")
            uBlurTexelSize = GLES30.glGetUniformLocation(blurProgram, "uTexelSize")
        }
        if (compositeProgram != 0) {
            uCompAoTex = GLES30.glGetUniformLocation(compositeProgram, "uAoTex")
            uCompGreenScreen = GLES30.glGetUniformLocation(compositeProgram, "uGreenScreen")
        }
    }

    fun resize(fullWidth: Int, fullHeight: Int): Boolean {
        if (ssaoProgram == 0 || blurProgram == 0 || compositeProgram == 0) return false
        val (targetW, targetH) = halfResolutionDimensions(fullWidth, fullHeight)
        if (ready && halfW == targetW && halfH == targetH) return true

        releaseFbos()
        halfW = targetW
        halfH = targetH

        val fbos = IntArray(4)
        val texs = IntArray(4)
        GLES30.glGenFramebuffers(4, fbos, 0)
        GLES30.glGenTextures(4, texs, 0)
        depthFbo = fbos[0]; depthTex = texs[0]
        ssaoFbo = fbos[1]; ssaoTex = texs[1]
        blurFboH = fbos[2]; blurTexH = texs[2]
        blurFboV = fbos[3]; blurTexV = texs[3]

        // 1. Depth-only FBO
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, depthTex)
        GLES30.glTexImage2D(
            GLES30.GL_TEXTURE_2D, 0, GLES30.GL_DEPTH_COMPONENT24,
            halfW, halfH, 0, GLES30.GL_DEPTH_COMPONENT, GLES30.GL_UNSIGNED_INT, null
        )
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_NEAREST)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_NEAREST)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, depthFbo)
        GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_DEPTH_ATTACHMENT, GLES30.GL_TEXTURE_2D, depthTex, 0)
        GLES30.glDrawBuffers(1, intArrayOf(GLES30.GL_NONE), 0)
        GLES30.glReadBuffer(GLES30.GL_NONE)
        var ok = GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER) == GLES30.GL_FRAMEBUFFER_COMPLETE
        if (!ok) {
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, depthTex)
            GLES30.glTexImage2D(
                GLES30.GL_TEXTURE_2D, 0, GLES30.GL_DEPTH_COMPONENT16,
                halfW, halfH, 0, GLES30.GL_DEPTH_COMPONENT, GLES30.GL_UNSIGNED_SHORT, null
            )
            ok = GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER) == GLES30.GL_FRAMEBUFFER_COMPLETE
        }

        // 2. Color FBOs for SSAO + H/V bilateral blur
        fun setupColorFbo(fbo: Int, tex: Int): Boolean {
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex)
            GLES30.glTexImage2D(
                GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8,
                halfW, halfH, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null
            )
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbo)
            GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, tex, 0)
            return GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER) == GLES30.GL_FRAMEBUFFER_COMPLETE
        }

        ready = ok &&
            setupColorFbo(ssaoFbo, ssaoTex) &&
            setupColorFbo(blurFboH, blurTexH) &&
            setupColorFbo(blurFboV, blurTexV)

        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        if (!ready) {
            releaseFbos()
        }
        return ready
    }

    /**
     * Renders the half-res depth pre-pass, computes raw SSAO, runs separable H+V bilateral blur,
     * and multiplicatively composites subtle contact shadows onto the currently bound target FBO.
     */
    fun executeAndComposite(
        fullWidth: Int,
        fullHeight: Int,
        targetFbo: Int,
        viewMat: FloatArray,
        projMat: FloatArray,
        nearPlane: Float,
        farPlane: Float,
        config: RealismPassConfig,
        greenScreenEnabled: Boolean,
        opaqueDraws: List<MeshDrawEntry>,
        fullscreenVao: Int,
        depthProgram: Int,
        uDepthModel: Int,
        uDepthViewProj: Int,
        uDepthUseSkinning: Int,
        callbacks: ShadowDrawCallbacks
    ) {
        if (!shouldRunSsao(config, greenScreenEnabled)) return
        if (opaqueDraws.isEmpty() || depthProgram == 0 || fullscreenVao == 0) return
        if (!resize(fullWidth, fullHeight)) return

        val clamped = config.clamped()
        Matrix.multiplyMM(cameraViewProj, 0, projMat, 0, viewMat, 0)

        // Pass A: Half-res depth capture of opaque geometry using existing depth-only shader
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, depthFbo)
        GLES30.glViewport(0, 0, halfW, halfH)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glDepthMask(true)
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glDisable(GLES30.GL_CULL_FACE)
        GLES30.glClear(GLES30.GL_DEPTH_BUFFER_BIT)
        GLES30.glUseProgram(depthProgram)
        GLES30.glUniformMatrix4fv(uDepthViewProj, 1, false, cameraViewProj, 0)
        for (i in 0 until opaqueDraws.size) {
            val entry = opaqueDraws[i]
            if (entry.node.material.opacity < 0.85f) continue
            GLES30.glUniformMatrix4fv(uDepthModel, 1, false, entry.state.worldMatrix, 0)
            val skel = entry.node.skeleton
            val useSkinning = skel != null && skel.bones.isNotEmpty()
            val useDqs = useSkinning && entry.node.useDualQuaternionSkinning
            GLES30.glUniform1i(uDepthUseSkinning, if (!useSkinning) 0 else if (useDqs) 2 else 1)
            if (useSkinning) {
                val palette = callbacks.getOrComputeSkinningPalette(entry.node.id, skel, entry.state.boneRotations, useDqs)
                callbacks.uploadBonePalette(palette)
            }
            val gpuMesh = callbacks.getOrUploadGpuMesh(entry.node.sharedMeshId ?: entry.node.id, entry.mesh)
            GLES30.glBindVertexArray(gpuMesh.vaoId)
            GLES30.glDrawElements(GLES30.GL_TRIANGLES, gpuMesh.indexCount, GLES30.GL_UNSIGNED_INT, 0)
        }
        GLES30.glBindVertexArray(0)

        // Pass B: Raw half-res SSAO contact shadow factor
        GLES30.glDisable(GLES30.GL_DEPTH_TEST)
        GLES30.glDepthMask(false)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, ssaoFbo)
        GLES30.glViewport(0, 0, halfW, halfH)
        GLES30.glUseProgram(ssaoProgram)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, depthTex)
        GLES30.glUniform1i(uSsaoDepthTex, 0)
        GLES30.glUniform2f(uSsaoTexelSize, 1f / halfW.toFloat(), 1f / halfH.toFloat())
        GLES30.glUniform1f(uSsaoStrength, clamped.ssaoStrength)
        GLES30.glUniform1f(uSsaoRadius, clamped.ssaoRadius)
        GLES30.glUniform1f(uSsaoNear, nearPlane.coerceAtLeast(0.01f))
        GLES30.glUniform1f(uSsaoFar, farPlane.coerceAtLeast(nearPlane + 1f))
        GLES30.glUniform1i(uSsaoGreenScreen, if (greenScreenEnabled) 1 else 0)
        GLES30.glBindVertexArray(fullscreenVao)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)

        // Pass C1: Separable Horizontal bilateral blur
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, blurFboH)
        GLES30.glUseProgram(blurProgram)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, ssaoTex)
        GLES30.glUniform1i(uBlurTex, 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, depthTex)
        GLES30.glUniform1i(uBlurDepthTex, 1)
        GLES30.glUniform2f(uBlurDirection, 1f, 0f)
        GLES30.glUniform2f(uBlurTexelSize, 1f / halfW.toFloat(), 1f / halfH.toFloat())
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)

        // Pass C2: Separable Vertical bilateral blur
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, blurFboV)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, blurTexH)
        GLES30.glUniform2f(uBlurDirection, 0f, 1f)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)

        // Pass D: Multiplicative composite onto target framebuffer (preserves existing alpha & bright colors)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, targetFbo)
        GLES30.glViewport(0, 0, fullWidth, fullHeight)
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_DST_COLOR, GLES30.GL_ZERO)
        GLES30.glUseProgram(compositeProgram)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, blurTexV)
        GLES30.glUniform1i(uCompAoTex, 0)
        GLES30.glUniform1i(uCompGreenScreen, if (greenScreenEnabled) 1 else 0)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)

        // Restore GL state cleanly
        GLES30.glBindVertexArray(0)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glDepthMask(true)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
    }

    private fun releaseFbos() {
        val fbos = intArrayOf(depthFbo, ssaoFbo, blurFboH, blurFboV).filter { it != 0 }.toIntArray()
        if (fbos.isNotEmpty()) GLES30.glDeleteFramebuffers(fbos.size, fbos, 0)
        val texs = intArrayOf(depthTex, ssaoTex, blurTexH, blurTexV).filter { it != 0 }.toIntArray()
        if (texs.isNotEmpty()) GLES30.glDeleteTextures(texs.size, texs, 0)
        depthFbo = 0; depthTex = 0
        ssaoFbo = 0; ssaoTex = 0
        blurFboH = 0; blurTexH = 0
        blurFboV = 0; blurTexV = 0
        halfW = 0; halfH = 0
        ready = false
    }

    fun resetOnContextLost() {
        depthFbo = 0; depthTex = 0
        ssaoFbo = 0; ssaoTex = 0
        blurFboH = 0; blurTexH = 0
        blurFboV = 0; blurTexV = 0
        halfW = 0; halfH = 0
        ready = false
        ssaoProgram = 0
        blurProgram = 0
        compositeProgram = 0
    }

    fun release() {
        releaseFbos()
        if (ssaoProgram != 0) GLES30.glDeleteProgram(ssaoProgram)
        if (blurProgram != 0) GLES30.glDeleteProgram(blurProgram)
        if (compositeProgram != 0) GLES30.glDeleteProgram(compositeProgram)
        ssaoProgram = 0
        blurProgram = 0
        compositeProgram = 0
    }
}
