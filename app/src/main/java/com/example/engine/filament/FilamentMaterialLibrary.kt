package com.example.engine.filament

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import com.example.engine.model.MaterialData
import com.example.engine.model.ShadingMode
import com.google.android.filament.Engine
import com.google.android.filament.Material
import com.google.android.filament.MaterialInstance
import com.google.android.filament.Texture
import com.google.android.filament.TextureSampler
import com.google.android.filament.filamat.MaterialBuilder
import com.google.android.filament.gltfio.MaterialProvider
import com.google.android.filament.gltfio.UbershaderProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.pow

enum class FilamentShaderKind(val id: String) {
    PBR_LIT_PRO("pbr_lit_pro"),
    SUBSURFACE_SKIN("subsurface_skin"),
    CLOTH_SHEEN("cloth_sheen"),
    GLASS_REFRACTIVE("glass_refractive"),
    TOON_CEL("toon_cel"),
    INFINITE_GRID("infinite_grid"),
    OVERLAY_UNLIT_XRAY("overlay_unlit_xray"),
    OVERLAY_UNLIT_DEPTH("overlay_unlit_depth"),
    SELECTION_OUTLINE("selection_outline")
}

/**
 * Offline disk-cached Filament 1.82.0 Material Library.
 *
 * Strategy:
 * 1. Instant frame-1 rendering via shared `UbershaderProvider` pool (`<= 12` variants max).
 * 2. Background `Dispatchers.Default` compilation of 5 custom `MaterialBuilder` shaders
 *    (`pbr_lit_pro`, `subsurface_skin`, `cloth_sheen`, `glass_refractive`, `toon_cel`) cached
 *    to `cacheDir/filament_mat_cache_v182/<shader>_<backend>.filamat` for zero-lag subsequent boots.
 * 3. Hot-swap onto the render thread via `flushCompiledMaterials(engine)`.
 * 4. Bounded LRU `Texture` cache (SRGB8_A8 for color/emissive, RGBA8 linear for PBR data maps).
 */
class FilamentMaterialLibrary(
    private val context: Context?
) {

    companion object {
        private const val TAG = "FilamentMatLib"
        const val CACHE_VERSION = "v182c"
        const val CACHE_DIR_NAME = "filament_mat_cache_$CACHE_VERSION"
        const val MAX_UBERSHADER_VARIANTS = 12
        const val MAX_TEXTURE_CACHE_ENTRIES = 32

        /**
         * Pure, unit-testable disk cache filename generator versioned by Filament release and backend.
         */
        fun buildCacheFileName(
            shaderKind: FilamentShaderKind,
            backendChoice: FilamentBackendChoice
        ): String {
            val apiTag = when (backendChoice) {
                FilamentBackendChoice.VULKAN -> "vulkan"
                FilamentBackendChoice.OPENGL -> "opengl"
            }
            return "${shaderKind.id}_${apiTag}_$CACHE_VERSION.filamat"
        }

        /**
         * Pure, unit-testable material-to-shader classifier.
         */
        fun resolveShaderKind(
            material: MaterialData,
            shadingMode: ShadingMode,
            useVertexColors: Boolean = false
        ): FilamentShaderKind {
            if (shadingMode == ShadingMode.WIREFRAME) {
                return FilamentShaderKind.PBR_LIT_PRO
            }
            if (shadingMode == ShadingMode.TOON || material.shaderStyle.equals("TOON", ignoreCase = true)) {
                return FilamentShaderKind.TOON_CEL
            }
            val style = material.shaderStyle.uppercase()
            if (style.contains("GLASS") || style.contains("WATER") ||
                (material.opacity < 0.88f && material.ior >= 1.25f)
            ) {
                return FilamentShaderKind.GLASS_REFRACTIVE
            }
            if (style.contains("CLOTH") || style.contains("FABRIC") || style.contains("VELVET") ||
                material.proceduralWeaveFreq > 1.5f
            ) {
                return FilamentShaderKind.CLOTH_SHEEN
            }
            if (style.contains("SKIN") ||
                (!useVertexColors && (material.subsurface > 0.12f || !material.skinPreset.isNullOrBlank()))
            ) {
                return FilamentShaderKind.SUBSURFACE_SKIN
            }
            return FilamentShaderKind.PBR_LIT_PRO
        }

        /**
         * Pure, unit-testable background compilation order: lightweight editor overlays compile
         * first so Infinite Grid and 3D Transform Gizmos appear immediately before heavy PBR shaders.
         */
        fun buildWarmUpShaderOrder(): List<FilamentShaderKind> = listOf(
            FilamentShaderKind.OVERLAY_UNLIT_XRAY,
            FilamentShaderKind.OVERLAY_UNLIT_DEPTH,
            FilamentShaderKind.INFINITE_GRID,
            FilamentShaderKind.SELECTION_OUTLINE,
            FilamentShaderKind.PBR_LIT_PRO,
            FilamentShaderKind.SUBSURFACE_SKIN,
            FilamentShaderKind.CLOTH_SHEEN,
            FilamentShaderKind.GLASS_REFRACTIVE,
            FilamentShaderKind.TOON_CEL
        )

        fun srgbChannelToLinear(c: Float): Float {
            val v = c.coerceIn(0f, 1f)
            return if (v <= 0.04045f) v / 12.92f else ((v + 0.055f) / 1.055f).pow(2.4f)
        }

        fun isWireframeFillMode(shadingMode: ShadingMode): Boolean =
            shadingMode == ShadingMode.WIREFRAME

        /**
         * Pure-Kotlin chroma-key alpha processor shared by static `MEDIA_PLANE` PNGs,
         * timeline-synced video frames, and JVM unit tests.
         * Leaves pixels completely untouched when [mode] is [com.example.engine.model.ChromaKeyMode.NONE].
         */
        fun applyChromaKeyToArgbPixels(
            argb: IntArray,
            mode: com.example.engine.model.ChromaKeyMode,
            threshold: Float
        ): IntArray {
            if (mode == com.example.engine.model.ChromaKeyMode.NONE) return argb
            for (i in argb.indices) {
                val p = argb[i]
                val aOrig = ((p ushr 24) and 0xFF) / 255f
                val r = ((p ushr 16) and 0xFF) / 255f
                val g = ((p ushr 8) and 0xFF) / 255f
                val b = (p and 0xFF) / 255f
                val keyAlpha = com.example.engine.io.MediaPlaneManager.computeChromaKeyAlpha(r, g, b, mode, threshold)
                val outA = ((aOrig * keyAlpha).coerceIn(0f, 1f) * 255f).toInt()
                argb[i] = (outA shl 24) or (p and 0x00FFFFFF)
            }
            return argb
        }

        fun argbToLinearRgb(argb: Long): FloatArray {
            val r = srgbChannelToLinear(((argb shr 16) and 0xFF) / 255f)
            val g = srgbChannelToLinear(((argb shr 8) and 0xFF) / 255f)
            val b = srgbChannelToLinear((argb and 0xFF) / 255f)
            return floatArrayOf(r, g, b)
        }
    }

    private data class PendingMaterialPayload(
        val kind: FilamentShaderKind,
        val bytes: ByteArray
    )

    private var ubershaderProvider: UbershaderProvider? = null
    private val ubershaderInstances = HashMap<MaterialInstance, Boolean>()
    private val customMaterials = HashMap<FilamentShaderKind, Material>()
    private val customMaterialInstances = HashMap<FilamentShaderKind, MutableList<MaterialInstance>>()
    private val customInstanceKinds = HashMap<MaterialInstance, FilamentShaderKind>()
    private val pendingPayloads = ConcurrentLinkedQueue<PendingMaterialPayload>()
    private val textureCache = LinkedHashMap<String, Texture>(MAX_TEXTURE_CACHE_ENTRIES, 0.75f, true)
    private val failedTexturePaths = HashSet<String>()
    private var defaultWhiteTexture: Texture? = null
    private var defaultNormalTexture: Texture? = null
    private var defaultSampler: TextureSampler? = null
    private var compileScope: CoroutineScope? = null
    private var generationVersion: Int = 0
    private val compileStarted = AtomicBoolean(false)

    val customShaderGeneration: Int
        get() = generationVersion

    fun isCustomShaderReady(kind: FilamentShaderKind): Boolean = customMaterials.containsKey(kind)

    fun getCustomMaterial(kind: FilamentShaderKind): Material? = customMaterials[kind]

    fun isUbershaderInstance(inst: MaterialInstance?): Boolean = inst != null && ubershaderInstances.containsKey(inst)

    /**
     * Releases a single [MaterialInstance] (custom or dedicated Ubershader) cleanly from tracking
     * and destroys its native Filament GPU handle. Safe to call multiple times or with null.
     */
    fun releaseMaterialInstance(engine: Engine, inst: MaterialInstance?) {
        if (inst == null) return
        val removedFromUber = ubershaderInstances.remove(inst) != null
        val kind = customInstanceKinds.remove(inst)
        if (kind != null) {
            customMaterialInstances[kind]?.remove(inst)
        }
        if (removedFromUber || kind != null) {
            try { engine.destroyMaterialInstance(inst) } catch (_: Throwable) {}
        }
    }

    /**
     * Creates a dedicated overlay [MaterialInstance] (custom shader when compiled, or an
     * unlit vertex-colored blended `UbershaderProvider` fallback so Grid/Gizmos are never invisible).
     */
    fun createOverlayMaterialInstance(
        kind: FilamentShaderKind,
        tintR: Float = 1f,
        tintG: Float = 1f,
        tintB: Float = 1f,
        tintA: Float = 1f
    ): MaterialInstance? {
        val mat = customMaterials[kind]
        if (mat != null) {
            return try {
                val inst = mat.createInstance()
                customMaterialInstances.getOrPut(kind) { mutableListOf() }.add(inst)
                customInstanceKinds[inst] = kind
                when (kind) {
                    FilamentShaderKind.OVERLAY_UNLIT_XRAY,
                    FilamentShaderKind.OVERLAY_UNLIT_DEPTH -> {
                        inst.setParameter("tint", tintR, tintG, tintB, tintA)
                    }
                    FilamentShaderKind.SELECTION_OUTLINE -> {
                        inst.setParameter("outlineColor", tintR, tintG, tintB, tintA)
                        inst.setParameter("outlineWidth", 0.018f)
                    }
                    FilamentShaderKind.INFINITE_GRID -> {
                        inst.setParameter("gridCenter", 0f, 0f, 0f)
                        inst.setParameter("fadeDistance", 32f)
                    }
                    else -> Unit
                }
                inst
            } catch (t: Throwable) {
                Log.w(TAG, "Overlay material instance creation failed (${kind.id}): ${t.message}")
                null
            }
        }

        // Instant Ubershader fallback for overlays (Frame 1 / Safe Mode)
        val provider = ubershaderProvider ?: return null
        return try {
            val key = MaterialProvider.MaterialKey().apply {
                doubleSided = true
                unlit = true
                hasVertexColors = kind != FilamentShaderKind.INFINITE_GRID
                alphaMode = 2 // BLEND
            }
            val uvmap = IntArray(8)
            val inst = provider.createMaterialInstance(key, uvmap, "draftrig_overlay_fb_${kind.id}", null)
            inst?.let {
                try {
                    it.setParameter("baseColorFactor", tintR, tintG, tintB, tintA)
                } catch (_: Throwable) {}
                ubershaderInstances[it] = true
            }
            inst
        } catch (t: Throwable) {
            Log.w(TAG, "Overlay Ubershader fallback failed (${kind.id}): ${t.message}")
            null
        }
    }

    /**
     * Synchronously loads already-cached `.filamat` scene shaders from disk (typically < 5 ms)
     * without launching a background `MaterialBuilder` compile job. Missing shaders seamlessly
     * fall back to the shared `UbershaderProvider` pool.
     */
    fun warmUpCachedOnlySync(engine: Engine, backendChoice: FilamentBackendChoice) {
        if (ubershaderProvider == null) {
            try {
                ubershaderProvider = UbershaderProvider(engine)
            } catch (t: Throwable) {
                Log.w(TAG, "UbershaderProvider init warning: ${t.message}")
            }
        }
        ensureFallbackTextures(engine)
        val cacheDir = context?.let { File(it.cacheDir, CACHE_DIR_NAME) } ?: return
        if (!cacheDir.isDirectory) return
        val sceneKinds = arrayOf(
            FilamentShaderKind.PBR_LIT_PRO,
            FilamentShaderKind.SUBSURFACE_SKIN,
            FilamentShaderKind.CLOTH_SHEEN,
            FilamentShaderKind.GLASS_REFRACTIVE,
            FilamentShaderKind.TOON_CEL
        )
        var loadedAny = false
        for (kind in sceneKinds) {
            if (customMaterials.containsKey(kind)) continue
            val file = File(cacheDir, buildCacheFileName(kind, backendChoice))
            if (!file.exists() || file.length() <= 64L) continue
            try {
                val bytes = file.readBytes()
                if (bytes.isEmpty()) continue
                val direct = ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.nativeOrder())
                direct.put(bytes).flip()
                val mat = Material.Builder()
                    .payload(direct, bytes.size)
                    .build(engine)
                customMaterials[kind] = mat
                loadedAny = true
            } catch (t: Throwable) {
                Log.w(TAG, "Cached shader load skipped for ${kind.id}: ${t.message}")
            }
        }
        if (loadedAny) {
            generationVersion++
        }
    }

    fun warmUpAsync(engine: Engine, backendChoice: FilamentBackendChoice) {
        if (ubershaderProvider == null) {
            try {
                ubershaderProvider = UbershaderProvider(engine)
            } catch (t: Throwable) {
                Log.w(TAG, "UbershaderProvider init warning: ${t.message}")
            }
        }
        ensureFallbackTextures(engine)
        if (FilamentCrashDiagnostics.shouldUseSafeUbershaderOnly(context)) {
            Log.i(TAG, "Safe Ubershader circuit breaker active; skipping background MaterialBuilder compile")
            return
        }
        if (compileStarted.getAndSet(true)) return

        val cacheDir = context?.let { File(it.cacheDir, CACHE_DIR_NAME) }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        compileScope = scope

        scope.launch {
            try {
                cacheDir?.mkdirs()
                for (kind in buildWarmUpShaderOrder()) {
                    val file = cacheDir?.let { File(it, buildCacheFileName(kind, backendChoice)) }
                    val cachedBytes = if (file != null && file.exists() && file.length() > 64L) {
                        try {
                            file.readBytes()
                        } catch (_: Throwable) {
                            null
                        }
                    } else null

                    val payloadBytes = cachedBytes ?: run {
                        FilamentCrashDiagnostics.markStep(context, "SHADER_COMPILE_START(${kind.id})")
                        compileShaderOffline(kind, backendChoice)?.also { fresh ->
                            FilamentCrashDiagnostics.markStep(context, "SHADER_COMPILE_OK(${kind.id})")
                            if (file != null) {
                                try {
                                    val tmp = File(file.parentFile, "${file.name}.tmp")
                                    tmp.writeBytes(fresh)
                                    tmp.renameTo(file)
                                } catch (t: Throwable) {
                                    Log.w(TAG, "Shader cache write skipped for ${kind.id}: ${t.message}")
                                }
                            }
                        } ?: run {
                            FilamentCrashDiagnostics.markStep(context, "SHADER_COMPILE_OK(${kind.id})")
                            null
                        }
                    }

                    if (payloadBytes != null && payloadBytes.isNotEmpty()) {
                        pendingPayloads.add(PendingMaterialPayload(kind, payloadBytes))
                    }
                }
            } catch (t: Throwable) {
                Log.w(TAG, "Background shader warm-up interrupted: ${t.message}")
            }
        }
    }

    /**
     * Called on the render thread each frame before rendering.
     * Returns true if at least one newly compiled shader was promoted (triggers scene material hot-swap).
     */
    fun flushCompiledMaterials(engine: Engine): Boolean {
        var promotedAny = false
        while (true) {
            val next = pendingPayloads.poll() ?: break
            try {
                val direct = ByteBuffer.allocateDirect(next.bytes.size).order(ByteOrder.nativeOrder())
                direct.put(next.bytes).flip()
                val mat = Material.Builder()
                    .payload(direct, next.bytes.size)
                    .build(engine)
                val old = customMaterials.put(next.kind, mat)
                if (old != null) {
                    try { engine.destroyMaterial(old) } catch (_: Throwable) {}
                }
                promotedAny = true
                Log.i(TAG, "Hot-swapped Filament shader: ${next.kind.id} (${next.bytes.size} bytes)")
            } catch (t: Throwable) {
                Log.w(TAG, "Material payload build failed for ${next.kind.id}: ${t.message}")
            }
        }
        if (promotedAny) {
            generationVersion++
        }
        return promotedAny
    }

    private fun compileShaderOffline(
        kind: FilamentShaderKind,
        backendChoice: FilamentBackendChoice
    ): ByteArray? {
        return try {
            if (!FilamentEngineController.ensureMaterialBuilderInitialized()) {
                return null
            }
            val targetApi = when (backendChoice) {
                FilamentBackendChoice.VULKAN -> MaterialBuilder.TargetApi.VULKAN
                FilamentBackendChoice.OPENGL -> MaterialBuilder.TargetApi.OPENGL
            }
            val builder = MaterialBuilder()
                .name("draftrig_${kind.id}")
                .platform(MaterialBuilder.Platform.MOBILE)
                .targetApi(targetApi)
                .optimization(MaterialBuilder.Optimization.NONE)

            when (kind) {
                FilamentShaderKind.PBR_LIT_PRO -> {
                    builder
                        .require(MaterialBuilder.VertexAttribute.UV0)
                        .require(MaterialBuilder.VertexAttribute.COLOR)
                        .doubleSided(true)
                    builder
                        .shading(MaterialBuilder.Shading.LIT)
                        .blending(MaterialBuilder.BlendingMode.OPAQUE)
                        .parameter("baseColor", MaterialBuilder.UniformType.FLOAT4)
                        .parameter("metallic", MaterialBuilder.UniformType.FLOAT)
                        .parameter("roughness", MaterialBuilder.UniformType.FLOAT)
                        .parameter("emissive", MaterialBuilder.UniformType.FLOAT4)
                        .parameter("clearcoat", MaterialBuilder.UniformType.FLOAT)
                        .parameter("clearcoatRoughness", MaterialBuilder.UniformType.FLOAT)
                        .parameter("uvScale", MaterialBuilder.UniformType.FLOAT)
                        .parameter("normalStrength", MaterialBuilder.UniformType.FLOAT)
                        .parameter("hasBaseColorMap", MaterialBuilder.UniformType.BOOL)
                        .parameter("hasNormalMap", MaterialBuilder.UniformType.BOOL)
                        .parameter("hasRoughnessMap", MaterialBuilder.UniformType.BOOL)
                        .parameter("hasMetallicMap", MaterialBuilder.UniformType.BOOL)
                        .parameter("useVertexColors", MaterialBuilder.UniformType.BOOL)
                        .parameter("baseColorMap", MaterialBuilder.SamplerType.SAMPLER_2D, MaterialBuilder.SamplerFormat.FLOAT)
                        .parameter("normalMap", MaterialBuilder.SamplerType.SAMPLER_2D, MaterialBuilder.SamplerFormat.FLOAT)
                        .parameter("roughnessMap", MaterialBuilder.SamplerType.SAMPLER_2D, MaterialBuilder.SamplerFormat.FLOAT)
                        .parameter("metallicMap", MaterialBuilder.SamplerType.SAMPLER_2D, MaterialBuilder.SamplerFormat.FLOAT)
                        .material(PBR_LIT_GLSL)
                }
                FilamentShaderKind.SUBSURFACE_SKIN -> {
                    builder
                        .require(MaterialBuilder.VertexAttribute.UV0)
                        .require(MaterialBuilder.VertexAttribute.COLOR)
                        .doubleSided(true)
                        .shading(MaterialBuilder.Shading.SUBSURFACE)
                        .blending(MaterialBuilder.BlendingMode.OPAQUE)
                        .parameter("baseColor", MaterialBuilder.UniformType.FLOAT4)
                        .parameter("roughness", MaterialBuilder.UniformType.FLOAT)
                        .parameter("subsurfacePower", MaterialBuilder.UniformType.FLOAT)
                        .parameter("subsurfaceColor", MaterialBuilder.UniformType.FLOAT3)
                        .parameter("thickness", MaterialBuilder.UniformType.FLOAT)
                        .parameter("uvScale", MaterialBuilder.UniformType.FLOAT)
                        .parameter("hasBaseColorMap", MaterialBuilder.UniformType.BOOL)
                        .parameter("useVertexColors", MaterialBuilder.UniformType.BOOL)
                        .parameter("baseColorMap", MaterialBuilder.SamplerType.SAMPLER_2D, MaterialBuilder.SamplerFormat.FLOAT)
                        .material(SKIN_SSS_GLSL)
                }
                FilamentShaderKind.CLOTH_SHEEN -> {
                    builder
                        .require(MaterialBuilder.VertexAttribute.UV0)
                        .require(MaterialBuilder.VertexAttribute.COLOR)
                        .doubleSided(true)
                        .shading(MaterialBuilder.Shading.CLOTH)
                        .blending(MaterialBuilder.BlendingMode.OPAQUE)
                        .parameter("baseColor", MaterialBuilder.UniformType.FLOAT4)
                        .parameter("roughness", MaterialBuilder.UniformType.FLOAT)
                        .parameter("sheenColor", MaterialBuilder.UniformType.FLOAT3)
                        .parameter("subsurfaceColor", MaterialBuilder.UniformType.FLOAT3)
                        .parameter("uvScale", MaterialBuilder.UniformType.FLOAT)
                        .parameter("hasBaseColorMap", MaterialBuilder.UniformType.BOOL)
                        .parameter("useVertexColors", MaterialBuilder.UniformType.BOOL)
                        .parameter("baseColorMap", MaterialBuilder.SamplerType.SAMPLER_2D, MaterialBuilder.SamplerFormat.FLOAT)
                        .material(CLOTH_GLSL)
                }
                FilamentShaderKind.GLASS_REFRACTIVE -> {
                    builder
                        .require(MaterialBuilder.VertexAttribute.UV0)
                        .require(MaterialBuilder.VertexAttribute.COLOR)
                        .doubleSided(true)
                        .shading(MaterialBuilder.Shading.LIT)
                        .blending(MaterialBuilder.BlendingMode.OPAQUE)
                        .refractionMode(MaterialBuilder.RefractionMode.SCREEN_SPACE)
                        .refractionType(MaterialBuilder.RefractionType.SOLID)
                        .parameter("baseColor", MaterialBuilder.UniformType.FLOAT4)
                        .parameter("roughness", MaterialBuilder.UniformType.FLOAT)
                        .parameter("transmission", MaterialBuilder.UniformType.FLOAT)
                        .parameter("ior", MaterialBuilder.UniformType.FLOAT)
                        .material(GLASS_GLSL)
                }
                FilamentShaderKind.TOON_CEL -> {
                    builder
                        .require(MaterialBuilder.VertexAttribute.UV0)
                        .require(MaterialBuilder.VertexAttribute.COLOR)
                        .doubleSided(true)
                        .shading(MaterialBuilder.Shading.UNLIT)
                        .blending(MaterialBuilder.BlendingMode.OPAQUE)
                        .parameter("baseColor", MaterialBuilder.UniformType.FLOAT4)
                        .parameter("uvScale", MaterialBuilder.UniformType.FLOAT)
                        .parameter("hasBaseColorMap", MaterialBuilder.UniformType.BOOL)
                        .parameter("useVertexColors", MaterialBuilder.UniformType.BOOL)
                        .parameter("baseColorMap", MaterialBuilder.SamplerType.SAMPLER_2D, MaterialBuilder.SamplerFormat.FLOAT)
                        .material(TOON_UNLIT_GLSL)
                }
                FilamentShaderKind.INFINITE_GRID -> {
                    builder
                        .shading(MaterialBuilder.Shading.UNLIT)
                        .blending(MaterialBuilder.BlendingMode.TRANSPARENT)
                        .depthWrite(false)
                        .depthCulling(true)
                        .doubleSided(true)
                        .parameter("gridCenter", MaterialBuilder.UniformType.FLOAT3)
                        .parameter("fadeDistance", MaterialBuilder.UniformType.FLOAT)
                        .material(INFINITE_GRID_GLSL)
                }
                FilamentShaderKind.OVERLAY_UNLIT_XRAY -> {
                    builder
                        .shading(MaterialBuilder.Shading.UNLIT)
                        .blending(MaterialBuilder.BlendingMode.TRANSPARENT)
                        .depthCulling(false)
                        .depthWrite(false)
                        .doubleSided(true)
                        .require(MaterialBuilder.VertexAttribute.COLOR)
                        .parameter("tint", MaterialBuilder.UniformType.FLOAT4)
                        .material(OVERLAY_UNLIT_VERTEX_COLOR_GLSL)
                }
                FilamentShaderKind.OVERLAY_UNLIT_DEPTH -> {
                    builder
                        .shading(MaterialBuilder.Shading.UNLIT)
                        .blending(MaterialBuilder.BlendingMode.TRANSPARENT)
                        .depthCulling(true)
                        .depthWrite(false)
                        .doubleSided(true)
                        .require(MaterialBuilder.VertexAttribute.COLOR)
                        .parameter("tint", MaterialBuilder.UniformType.FLOAT4)
                        .material(OVERLAY_UNLIT_VERTEX_COLOR_GLSL)
                }
                FilamentShaderKind.SELECTION_OUTLINE -> {
                    builder
                        .shading(MaterialBuilder.Shading.LIT)
                        .blending(MaterialBuilder.BlendingMode.OPAQUE)
                        .culling(MaterialBuilder.CullingMode.FRONT)
                        .depthWrite(true)
                        .depthCulling(true)
                        .require(MaterialBuilder.VertexAttribute.TANGENTS)
                        .parameter("outlineColor", MaterialBuilder.UniformType.FLOAT4)
                        .parameter("outlineWidth", MaterialBuilder.UniformType.FLOAT)
                        .materialVertex(SELECTION_OUTLINE_VERTEX_GLSL)
                        .material(SELECTION_OUTLINE_FRAGMENT_GLSL)
                }
            }

            val pkg = builder.build()
            if (!pkg.isValid) {
                Log.w(TAG, "filamat compile invalid for ${kind.id}")
                return null
            }
            val buf = pkg.buffer
            val out = ByteArray(buf.remaining())
            buf.get(out)
            out
        } catch (t: Throwable) {
            Log.w(TAG, "filamat compile failed for ${kind.id}: ${t.message}")
            null
        }
    }

    /**
     * Creates a dedicated Filament [MaterialInstance] for a scene node using the custom disk-cached
     * shader when ready, or a dedicated per-node `UbershaderProvider` instance (never shared across
     * differently colored objects).
     */
    fun acquireMaterialInstance(
        engine: Engine,
        material: MaterialData,
        shadingMode: ShadingMode,
        useVertexColors: Boolean,
        albedoPathOverride: String? = null,
        normalPathOverride: String? = null
    ): MaterialInstance? {
        ensureFallbackTextures(engine)
        val kind = resolveShaderKind(material, shadingMode, useVertexColors)
        val customMat = customMaterials[kind]

        if (customMat != null) {
            val inst = try {
                customMat.createInstance()
            } catch (t: Throwable) {
                Log.w(TAG, "Custom material createInstance failed (${kind.id}): ${t.message}")
                null
            } ?: return null
            customMaterialInstances.getOrPut(kind) { mutableListOf() }.add(inst)
            customInstanceKinds[inst] = kind
            updateMaterialInstanceParams(
                engine = engine,
                inst = inst,
                kind = kind,
                material = material,
                shadingMode = shadingMode,
                useVertexColors = useVertexColors,
                albedoPathOverride = albedoPathOverride,
                normalPathOverride = normalPathOverride
            )
            return inst
        }

        // Instant fallback: dedicated per-node UbershaderProvider instance (distinct color/PBR per object)
        val provider = ubershaderProvider ?: return null
        return try {
            val key = MaterialProvider.MaterialKey().apply {
                doubleSided = true
                unlit = shadingMode == ShadingMode.TOON || material.unlit
                hasVertexColors = useVertexColors
                alphaMode = if (material.opacity < 0.99f) 2 else 0
            }
            val uvmap = IntArray(8)
            val inst = provider.createMaterialInstance(key, uvmap, "draftrig_uber_${kind.id}", null)
            inst?.let {
                ubershaderInstances[it] = key.unlit
                updateMaterialInstanceParams(
                    engine = engine,
                    inst = it,
                    kind = kind,
                    material = material,
                    shadingMode = shadingMode,
                    useVertexColors = useVertexColors,
                    albedoPathOverride = albedoPathOverride,
                    normalPathOverride = normalPathOverride
                )
                if (!key.unlit) {
                    try {
                        it.setParameter("metallicFactor", if (shadingMode == ShadingMode.SOLID) 0.05f else material.metallic.coerceIn(0f, 1f))
                        it.setParameter("roughnessFactor", if (shadingMode == ShadingMode.SOLID) 0.65f else material.roughness.coerceIn(0.04f, 1f))
                    } catch (_: Throwable) {}
                }
            }
            inst
        } catch (t: Throwable) {
            Log.w(TAG, "Ubershader instance warning: ${t.message}")
            null
        }
    }

    /**
     * Updates parameters in-place on an existing custom or dedicated Ubershader [MaterialInstance]
     * with ZERO new GPU handle allocation (eliminates slider-drag memory leaks).
     */
    fun updateMaterialInstanceParams(
        engine: Engine,
        inst: MaterialInstance,
        kind: FilamentShaderKind,
        material: MaterialData,
        shadingMode: ShadingMode,
        useVertexColors: Boolean,
        albedoPathOverride: String? = null,
        normalPathOverride: String? = null
    ) {
        ensureFallbackTextures(engine)
        val isWireframeFill = isWireframeFillMode(shadingMode)
        val baseLin = argbToLinearRgb(material.baseColor)
        val solidTint = when {
            isWireframeFill -> floatArrayOf(0.10f, 0.12f, 0.16f, 1.0f)
            shadingMode == ShadingMode.SOLID -> floatArrayOf(0.55f, 0.58f, 0.64f, 1.0f)
            else -> floatArrayOf(baseLin[0], baseLin[1], baseLin[2], material.opacity.coerceIn(0f, 1f))
        }

        if (ubershaderInstances.containsKey(inst)) {
            val isUnlit = ubershaderInstances[inst] ?: (shadingMode == ShadingMode.TOON || material.unlit)
            val uberBase = if (!isWireframeFill && useVertexColors && shadingMode != ShadingMode.SOLID) {
                floatArrayOf(1.0f, 1.0f, 1.0f, material.opacity.coerceIn(0f, 1f))
            } else {
                solidTint
            }
            try {
                inst.setParameter("baseColorFactor", uberBase[0], uberBase[1], uberBase[2], uberBase[3])
                if (!isUnlit) {
                    inst.setParameter("metallicFactor", if (isWireframeFill) 0.0f else if (shadingMode == ShadingMode.SOLID) 0.05f else material.metallic.coerceIn(0f, 1f))
                    inst.setParameter("roughnessFactor", if (isWireframeFill) 0.95f else if (shadingMode == ShadingMode.SOLID) 0.65f else material.roughness.coerceIn(0.04f, 1f))
                }
            } catch (_: Throwable) {}
            return
        }

        val sampler = defaultSampler ?: return
        val white = defaultWhiteTexture ?: return
        val flatNorm = defaultNormalTexture ?: return
        val effAlbedoPath = (albedoPathOverride ?: material.texturePath)?.takeIf { it.isNotBlank() }
        val effNormalPath = (normalPathOverride ?: material.normalMapPath)?.takeIf { it.isNotBlank() }
        val effRoughPath = material.roughnessMapPath?.takeIf { it.isNotBlank() }
        val effMetalPath = material.metallicMapPath?.takeIf { it.isNotBlank() }

        try {
            inst.setParameter("baseColor", solidTint[0], solidTint[1], solidTint[2], solidTint[3])
            when (kind) {
                FilamentShaderKind.PBR_LIT_PRO -> {
                    val emLin = argbToLinearRgb(material.emissionColor)
                    val emStr = if (isWireframeFill) 0f else material.emissionStrength.coerceAtLeast(0f)
                    val texAlbedo = if (!isWireframeFill && shadingMode != ShadingMode.SOLID) getOrLoadTexture(engine, effAlbedoPath, isSrgb = true) else null
                    val texNormal = if (!isWireframeFill && shadingMode != ShadingMode.SOLID) getOrLoadTexture(engine, effNormalPath, isSrgb = false) else null
                    val texRough = if (!isWireframeFill && shadingMode != ShadingMode.SOLID) getOrLoadTexture(engine, effRoughPath, isSrgb = false) else null
                    val texMetal = if (!isWireframeFill && shadingMode != ShadingMode.SOLID) getOrLoadTexture(engine, effMetalPath, isSrgb = false) else null

                    inst.setParameter("metallic", if (isWireframeFill) 0.0f else if (shadingMode == ShadingMode.SOLID) 0.05f else material.metallic.coerceIn(0f, 1f))
                    inst.setParameter("roughness", if (isWireframeFill) 0.95f else if (shadingMode == ShadingMode.SOLID) 0.65f else material.roughness.coerceIn(0.04f, 1f))
                    inst.setParameter("emissive", emLin[0], emLin[1], emLin[2], emStr)
                    inst.setParameter("clearcoat", if (isWireframeFill) 0f else material.clearcoat.coerceIn(0f, 1f))
                    inst.setParameter("clearcoatRoughness", material.clearcoatRoughness.coerceIn(0.04f, 1f))
                    inst.setParameter("uvScale", material.uvScale.coerceIn(0.01f, 64f))
                    inst.setParameter("normalStrength", material.normalStrength.coerceIn(0f, 3f))
                    inst.setParameter("useVertexColors", !isWireframeFill && useVertexColors && texAlbedo == null && shadingMode != ShadingMode.SOLID)
                    inst.setParameter("hasBaseColorMap", texAlbedo != null)
                    inst.setParameter("hasNormalMap", texNormal != null)
                    inst.setParameter("hasRoughnessMap", texRough != null)
                    inst.setParameter("hasMetallicMap", texMetal != null)
                    inst.setParameter("baseColorMap", texAlbedo ?: white, sampler)
                    inst.setParameter("normalMap", texNormal ?: flatNorm, sampler)
                    inst.setParameter("roughnessMap", texRough ?: white, sampler)
                    inst.setParameter("metallicMap", texMetal ?: white, sampler)
                }
                FilamentShaderKind.SUBSURFACE_SKIN -> {
                    val sssLin = argbToLinearRgb(material.sssColor)
                    val texAlbedo = getOrLoadTexture(engine, effAlbedoPath, isSrgb = true)
                    inst.setParameter("roughness", material.roughness.coerceIn(0.18f, 0.9f))
                    inst.setParameter("subsurfacePower", 6.5f)
                    inst.setParameter("subsurfaceColor", sssLin[0], sssLin[1], sssLin[2])
                    inst.setParameter("thickness", material.subsurface.coerceIn(0.15f, 0.95f))
                    inst.setParameter("uvScale", material.uvScale.coerceIn(0.01f, 64f))
                    inst.setParameter("useVertexColors", useVertexColors && texAlbedo == null)
                    inst.setParameter("hasBaseColorMap", texAlbedo != null)
                    inst.setParameter("baseColorMap", texAlbedo ?: white, sampler)
                }
                FilamentShaderKind.CLOTH_SHEEN -> {
                    val sssLin = argbToLinearRgb(material.sssColor)
                    val texAlbedo = getOrLoadTexture(engine, effAlbedoPath, isSrgb = true)
                    inst.setParameter("roughness", material.roughness.coerceIn(0.35f, 1.0f))
                    inst.setParameter("sheenColor", 0.92f, 0.92f, 0.96f)
                    inst.setParameter("subsurfaceColor", sssLin[0] * 0.35f, sssLin[1] * 0.35f, sssLin[2] * 0.35f)
                    inst.setParameter("uvScale", material.uvScale.coerceIn(0.01f, 64f))
                    inst.setParameter("useVertexColors", useVertexColors && texAlbedo == null)
                    inst.setParameter("hasBaseColorMap", texAlbedo != null)
                    inst.setParameter("baseColorMap", texAlbedo ?: white, sampler)
                }
                FilamentShaderKind.GLASS_REFRACTIVE -> {
                    val tintLin = argbToLinearRgb(material.refractionTintColor)
                    inst.setParameter("baseColor", tintLin[0], tintLin[1], tintLin[2], 1.0f)
                    inst.setParameter("roughness", material.roughness.coerceIn(0.04f, 0.55f))
                    inst.setParameter("transmission", (1.0f - material.opacity).coerceIn(0.25f, 0.96f))
                    inst.setParameter("ior", material.ior.coerceIn(1.05f, 2.2f))
                }
                FilamentShaderKind.TOON_CEL -> {
                    val texAlbedo = getOrLoadTexture(engine, effAlbedoPath, isSrgb = true)
                    inst.setParameter("uvScale", material.uvScale.coerceIn(0.01f, 64f))
                    inst.setParameter("useVertexColors", useVertexColors && texAlbedo == null)
                    inst.setParameter("hasBaseColorMap", texAlbedo != null)
                    inst.setParameter("baseColorMap", texAlbedo ?: white, sampler)
                }
                FilamentShaderKind.INFINITE_GRID,
                FilamentShaderKind.OVERLAY_UNLIT_XRAY,
                FilamentShaderKind.OVERLAY_UNLIT_DEPTH,
                FilamentShaderKind.SELECTION_OUTLINE -> Unit
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Custom material param warning (${kind.id}): ${t.message}")
        }
    }

    private fun getOrLoadTexture(engine: Engine, path: String?, isSrgb: Boolean): Texture? {
        if (path.isNullOrBlank()) return null
        val cacheKey = "${if (isSrgb) "s" else "l"}:$path"
        textureCache[cacheKey]?.let { return it }
        if (failedTexturePaths.contains(cacheKey)) return null

        val file = File(path)
        if (!file.exists() || !file.isFile) {
            failedTexturePaths.add(cacheKey)
            return null
        }
        return try {
            val bmp = BitmapFactory.decodeFile(file.absolutePath)
            if (bmp == null) {
                failedTexturePaths.add(cacheKey)
                return null
            }
            val rgbaBmp = if (bmp.config == Bitmap.Config.ARGB_8888) bmp else bmp.copy(Bitmap.Config.ARGB_8888, false)
            if (rgbaBmp !== bmp) bmp.recycle()
            val w = rgbaBmp.width
            val h = rgbaBmp.height
            val byteLen = w * h * 4
            if (byteLen <= 0) {
                rgbaBmp.recycle()
                failedTexturePaths.add(cacheKey)
                return null
            }
            val pixels = ByteBuffer.allocateDirect(byteLen).order(ByteOrder.nativeOrder())
            rgbaBmp.copyPixelsToBuffer(pixels)
            pixels.position(0)
            pixels.limit(byteLen)
            rgbaBmp.recycle()

            val tex = Texture.Builder()
                .width(w)
                .height(h)
                .levels(0xff)
                .sampler(Texture.Sampler.SAMPLER_2D)
                .format(if (isSrgb) Texture.InternalFormat.SRGB8_A8 else Texture.InternalFormat.RGBA8)
                .build(engine)
            uploadRgba8PixelBuffer(tex, engine, pixels)
            tex.generateMipmaps(engine)

            if (textureCache.size >= MAX_TEXTURE_CACHE_ENTRIES) {
                val eldestKey = textureCache.keys.firstOrNull()
                if (eldestKey != null) {
                    textureCache.remove(eldestKey)?.let { oldTex ->
                        try { engine.destroyTexture(oldTex) } catch (_: Throwable) {}
                    }
                }
            }
            textureCache[cacheKey] = tex
            tex
        } catch (t: Throwable) {
            failedTexturePaths.add(cacheKey)
            Log.w(TAG, "Texture load failed ($path): ${t.message}")
            null
        }
    }

    /**
     * Loads and caches a chroma-keyed sRGB texture for a `MEDIA_PLANE` node keyed by
     * `"ck:${mode.name}:${(threshold * 100f).toInt()}:$path"`.
     */
    fun getOrLoadChromaKeyTexture(
        engine: Engine,
        path: String?,
        mode: com.example.engine.model.ChromaKeyMode,
        threshold: Float
    ): Texture? {
        if (path.isNullOrBlank()) return null
        if (mode == com.example.engine.model.ChromaKeyMode.NONE) {
            return getOrLoadTexture(engine, path, isSrgb = true)
        }
        val threshInt = (threshold * 100f).toInt()
        val cacheKey = "ck:${mode.name}:$threshInt:$path"
        textureCache[cacheKey]?.let { return it }
        if (failedTexturePaths.contains(cacheKey)) return null

        val file = File(path)
        if (!file.exists() || !file.isFile) {
            failedTexturePaths.add(cacheKey)
            return null
        }
        return try {
            val bmp = BitmapFactory.decodeFile(file.absolutePath) ?: run {
                failedTexturePaths.add(cacheKey)
                return null
            }
            val rgbaBmp = if (bmp.config == Bitmap.Config.ARGB_8888) bmp else bmp.copy(Bitmap.Config.ARGB_8888, false)
            if (rgbaBmp !== bmp) bmp.recycle()
            val w = rgbaBmp.width
            val h = rgbaBmp.height
            val pxCount = w * h
            if (pxCount <= 0) {
                rgbaBmp.recycle()
                failedTexturePaths.add(cacheKey)
                return null
            }
            val argb = IntArray(pxCount)
            rgbaBmp.getPixels(argb, 0, w, 0, 0, w, h)
            rgbaBmp.recycle()

            applyChromaKeyToArgbPixels(argb, mode, threshold)
            val pixels = ByteBuffer.allocateDirect(pxCount * 4).order(ByteOrder.nativeOrder())
            for (i in 0 until pxCount) {
                val p = argb[i]
                pixels.put(((p ushr 16) and 0xFF).toByte())
                pixels.put(((p ushr 8) and 0xFF).toByte())
                pixels.put((p and 0xFF).toByte())
                pixels.put(((p ushr 24) and 0xFF).toByte())
            }
            pixels.position(0)
            pixels.limit(pxCount * 4)

            val tex = Texture.Builder()
                .width(w)
                .height(h)
                .levels(1)
                .sampler(Texture.Sampler.SAMPLER_2D)
                .format(Texture.InternalFormat.SRGB8_A8)
                .build(engine)
            uploadRgba8PixelBuffer(tex, engine, pixels)

            if (textureCache.size >= MAX_TEXTURE_CACHE_ENTRIES) {
                val eldestKey = textureCache.keys.firstOrNull()
                if (eldestKey != null) {
                    textureCache.remove(eldestKey)?.let { oldTex ->
                        try { engine.destroyTexture(oldTex) } catch (_: Throwable) {}
                    }
                }
            }
            textureCache[cacheKey] = tex
            tex
        } catch (t: Throwable) {
            failedTexturePaths.add(cacheKey)
            Log.w(TAG, "Chroma-key texture load failed ($path): ${t.message}")
            null
        }
    }

    /**
     * Acquires a dedicated unlit transparent `UbershaderProvider` instance for `MEDIA_PLANE`
     * VFX quads so Black-Key / Green-Screen alpha blending and `emissiveBoost` render crisply.
     */
    fun acquireMediaPlaneMaterialInstance(
        engine: Engine,
        mediaPlane: com.example.engine.model.MediaPlaneData,
        opacity: Float,
        textureOverride: Texture? = null,
        staticPathFallback: String? = null
    ): MaterialInstance? {
        ensureFallbackTextures(engine)
        val provider = ubershaderProvider ?: return null
        val sampler = defaultSampler ?: return null
        val tex = textureOverride ?: getOrLoadChromaKeyTexture(
            engine = engine,
            path = staticPathFallback ?: mediaPlane.localCachePath,
            mode = mediaPlane.chromaKeyMode,
            threshold = mediaPlane.chromaThreshold
        ) ?: defaultWhiteTexture ?: return null

        return try {
            val isTransparent = mediaPlane.chromaKeyMode != com.example.engine.model.ChromaKeyMode.NONE || opacity < 0.99f
            val key = MaterialProvider.MaterialKey().apply {
                doubleSided = true
                unlit = true
                hasVertexColors = false
                hasBaseColorTexture = true
                baseColorUV = 0
                alphaMode = if (isTransparent) 2 else 0
            }
            val uvmap = IntArray(8)
            val inst = provider.createMaterialInstance(key, uvmap, "draftrig_media_plane", null)
            inst?.let {
                ubershaderInstances[it] = true
                val boost = mediaPlane.emissiveBoost.coerceIn(0.25f, 3.0f)
                it.setParameter("baseColorFactor", boost, boost, boost, opacity.coerceIn(0f, 1f))
                it.setParameter("baseColorMap", tex, sampler)
            }
            inst
        } catch (t: Throwable) {
            Log.w(TAG, "MediaPlane Ubershader instance warning: ${t.message}")
            null
        }
    }

    /**
     * Rebinds an updated video or chroma-key [Texture] onto an existing `MEDIA_PLANE` instance
     * in-place with zero native `MaterialInstance` reallocation.
     */
    fun bindMediaPlaneTexture(
        inst: MaterialInstance,
        texture: Texture,
        emissiveBoost: Float = 1.0f,
        opacity: Float = 1.0f
    ) {
        val sampler = defaultSampler ?: return
        try {
            val boost = emissiveBoost.coerceIn(0.25f, 3.0f)
            inst.setParameter("baseColorFactor", boost, boost, boost, opacity.coerceIn(0f, 1f))
            inst.setParameter("baseColorMap", texture, sampler)
        } catch (_: Throwable) {}
    }

    // Filament 1.82 Texture.setImage requires Texture.PixelBufferDescriptor even though the
    // nested class carries a @Deprecated marker during Filament's package migration.
    @Suppress("DEPRECATION")
    private fun uploadRgba8PixelBuffer(texture: Texture, engine: Engine, buffer: ByteBuffer) {
        texture.setImage(
            engine,
            0,
            Texture.PixelBufferDescriptor(buffer, Texture.Format.RGBA, Texture.Type.UBYTE)
        )
    }

    private fun ensureFallbackTextures(engine: Engine) {
        if (defaultSampler == null) {
            defaultSampler = TextureSampler(
                TextureSampler.MinFilter.LINEAR_MIPMAP_LINEAR,
                TextureSampler.MagFilter.LINEAR,
                TextureSampler.WrapMode.REPEAT
            )
        }
        if (defaultWhiteTexture == null) {
            val whiteBuf = ByteBuffer.allocateDirect(4).order(ByteOrder.nativeOrder())
            whiteBuf.put(0xFF.toByte()).put(0xFF.toByte()).put(0xFF.toByte()).put(0xFF.toByte()).flip()
            defaultWhiteTexture = Texture.Builder()
                .width(1).height(1).levels(1)
                .format(Texture.InternalFormat.RGBA8)
                .sampler(Texture.Sampler.SAMPLER_2D)
                .build(engine)
                .also { uploadRgba8PixelBuffer(it, engine, whiteBuf) }
        }
        if (defaultNormalTexture == null) {
            val normBuf = ByteBuffer.allocateDirect(4).order(ByteOrder.nativeOrder())
            normBuf.put(0x80.toByte()).put(0x80.toByte()).put(0xFF.toByte()).put(0xFF.toByte()).flip()
            defaultNormalTexture = Texture.Builder()
                .width(1).height(1).levels(1)
                .format(Texture.InternalFormat.RGBA8)
                .sampler(Texture.Sampler.SAMPLER_2D)
                .build(engine)
                .also { uploadRgba8PixelBuffer(it, engine, normBuf) }
        }
    }

    fun releaseCustomInstances(engine: Engine) {
        for (list in customMaterialInstances.values) {
            for (inst in list) {
                try { engine.destroyMaterialInstance(inst) } catch (_: Throwable) {}
            }
            list.clear()
        }
        customMaterialInstances.clear()
        customInstanceKinds.clear()
    }

    fun destroy(engine: Engine) {
        compileScope?.cancel()
        compileScope = null
        pendingPayloads.clear()
        releaseCustomInstances(engine)
        ubershaderInstances.keys.forEach {
            try { engine.destroyMaterialInstance(it) } catch (_: Throwable) {}
        }
        ubershaderInstances.clear()
        customMaterials.values.forEach {
            try { engine.destroyMaterial(it) } catch (_: Throwable) {}
        }
        customMaterials.clear()
        try { ubershaderProvider?.destroyMaterials() } catch (_: Throwable) {}
        try { ubershaderProvider?.destroy() } catch (_: Throwable) {}
        ubershaderProvider = null
        textureCache.values.forEach {
            try { engine.destroyTexture(it) } catch (_: Throwable) {}
        }
        textureCache.clear()
        failedTexturePaths.clear()
        defaultWhiteTexture?.let {
            try { engine.destroyTexture(it) } catch (_: Throwable) {}
            defaultWhiteTexture = null
        }
        defaultNormalTexture?.let {
            try { engine.destroyTexture(it) } catch (_: Throwable) {}
            defaultNormalTexture = null
        }
        compileStarted.set(false)
    }
}

private const val PBR_LIT_GLSL = """
void material(inout MaterialInputs material) {
    prepareMaterial(material);
    vec2 uv = getUV0() * materialParams.uvScale;
    vec4 col = materialParams.baseColor;
    if (materialParams.hasBaseColorMap) {
        col *= texture(materialParams_baseColorMap, uv);
    } else if (materialParams.useVertexColors) {
        col.rgb = getColor().rgb;
    }
    material.baseColor = col;
    float r = materialParams.roughness;
    if (materialParams.hasRoughnessMap) {
        r = texture(materialParams_roughnessMap, uv).g;
    }
    float m = materialParams.metallic;
    if (materialParams.hasMetallicMap) {
        m = texture(materialParams_metallicMap, uv).b;
    }
    material.roughness = clamp(r, 0.04, 1.0);
    material.metallic = clamp(m, 0.0, 1.0);
    if (materialParams.hasNormalMap) {
        vec3 n = texture(materialParams_normalMap, uv).xyz * 2.0 - 1.0;
        n.xy *= materialParams.normalStrength;
        material.normal = normalize(n);
    }
    material.clearCoat = materialParams.clearcoat;
    material.clearCoatRoughness = clamp(materialParams.clearcoatRoughness, 0.04, 1.0);
    material.emissive = vec4(materialParams.emissive.rgb * materialParams.emissive.a, 0.0);
}
"""

private const val SKIN_SSS_GLSL = """
void material(inout MaterialInputs material) {
    prepareMaterial(material);
    vec2 uv = getUV0() * materialParams.uvScale;
    vec4 col = materialParams.baseColor;
    if (materialParams.hasBaseColorMap) {
        col *= texture(materialParams_baseColorMap, uv);
    } else if (materialParams.useVertexColors) {
        col.rgb = getColor().rgb;
    }
    material.baseColor = col;
    material.roughness = clamp(materialParams.roughness, 0.15, 0.95);
    material.subsurfacePower = materialParams.subsurfacePower;
    material.subsurfaceColor = materialParams.subsurfaceColor;
    material.thickness = clamp(materialParams.thickness, 0.05, 1.0);
}
"""

private const val CLOTH_GLSL = """
void material(inout MaterialInputs material) {
    prepareMaterial(material);
    vec2 uv = getUV0() * materialParams.uvScale;
    vec4 col = materialParams.baseColor;
    if (materialParams.hasBaseColorMap) {
        col *= texture(materialParams_baseColorMap, uv);
    } else if (materialParams.useVertexColors) {
        col.rgb = getColor().rgb;
    }
    material.baseColor = col;
    material.roughness = clamp(materialParams.roughness, 0.30, 1.0);
    material.sheenColor = materialParams.sheenColor;
    material.subsurfaceColor = materialParams.subsurfaceColor;
}
"""

private const val GLASS_GLSL = """
void material(inout MaterialInputs material) {
    prepareMaterial(material);
    material.baseColor = materialParams.baseColor;
    material.roughness = clamp(materialParams.roughness, 0.04, 0.65);
    material.metallic = 0.0;
    material.transmission = clamp(materialParams.transmission, 0.15, 0.98);
    material.ior = clamp(materialParams.ior, 1.05, 2.2);
}
"""

private const val TOON_UNLIT_GLSL = """
void material(inout MaterialInputs material) {
    prepareMaterial(material);
    vec2 uv = getUV0() * materialParams.uvScale;
    vec4 col = materialParams.baseColor;
    if (materialParams.hasBaseColorMap) {
        col *= texture(materialParams_baseColorMap, uv);
    } else if (materialParams.useVertexColors) {
        col.rgb = getColor().rgb;
    }
    material.baseColor = col;
}
"""

private const val INFINITE_GRID_GLSL = """
void material(inout MaterialInputs material) {
    prepareMaterial(material);
    vec3 wp = getUserWorldPosition();
    vec2 coord = wp.xz;
    vec2 fw = max(fwidth(coord), vec2(0.0005));

    // Minor 1m grid lines (screen-space derivative anti-aliased — zero moire shimmer)
    vec2 minorG = abs(fract(coord - 0.5) - 0.5) / fw;
    float minorLine = 1.0 - min(min(minorG.x, minorG.y), 1.0);

    // Major 5m grid lines
    vec2 majorCoord = coord * 0.2;
    vec2 majorFw = max(fwidth(majorCoord), vec2(0.0005));
    vec2 majorG = abs(fract(majorCoord - 0.5) - 0.5) / majorFw;
    float majorLine = 1.0 - min(min(majorG.x, majorG.y), 1.0);

    // Highlighted X (red) and Z (blue) world axes
    float axisX = 1.0 - clamp(abs(coord.y) / (fw.y * 1.65), 0.0, 1.0);
    float axisZ = 1.0 - clamp(abs(coord.x) / (fw.x * 1.65), 0.0, 1.0);

    float dist = length(coord - materialParams.gridCenter.xz);
    float fade = 1.0 - smoothstep(materialParams.fadeDistance * 0.35, materialParams.fadeDistance, dist);

    vec3 col = vec3(0.26, 0.30, 0.38);
    float alpha = minorLine * 0.28;
    if (majorLine > 0.001) {
        col = mix(col, vec3(0.42, 0.48, 0.58), majorLine);
        alpha = max(alpha, majorLine * 0.52);
    }
    if (axisX > 0.001) {
        col = mix(col, vec3(0.95, 0.26, 0.28), axisX);
        alpha = max(alpha, axisX * 0.85);
    }
    if (axisZ > 0.001) {
        col = mix(col, vec3(0.24, 0.54, 0.98), axisZ);
        alpha = max(alpha, axisZ * 0.85);
    }
    alpha *= fade;
    material.baseColor = vec4(col * alpha, alpha);
}
"""

private const val OVERLAY_UNLIT_VERTEX_COLOR_GLSL = """
void material(inout MaterialInputs material) {
    prepareMaterial(material);
    vec4 vc = getColor();
    vec3 lin = pow(max(vc.rgb, vec3(0.0)), vec3(2.2));
    vec4 outCol = vec4(lin, vc.a) * materialParams.tint;
    material.baseColor = vec4(outCol.rgb * outCol.a, outCol.a);
}
"""

private const val SELECTION_OUTLINE_VERTEX_GLSL = """
void materialVertex(inout MaterialVertexInputs material) {
    material.worldPosition.xyz += normalize(material.worldNormal) * materialParams.outlineWidth;
}
"""

private const val SELECTION_OUTLINE_FRAGMENT_GLSL = """
void material(inout MaterialInputs material) {
    prepareMaterial(material);
    material.baseColor = vec4(0.0, 0.0, 0.0, 1.0);
    material.roughness = 1.0;
    material.metallic = 0.0;
    material.reflectance = 0.0;
    material.emissive = vec4(materialParams.outlineColor.rgb, 0.0);
}
"""
