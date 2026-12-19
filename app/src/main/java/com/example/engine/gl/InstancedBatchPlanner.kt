package com.example.engine.gl

import com.example.engine.model.CullMode
import com.example.engine.model.MaterialData
import com.example.engine.model.MeshData

/**
 * Pure-Kotlin value signature capturing every field of [MaterialData] that affects
 * OpenGL ES 3.0 PBR / Toon / Solid fragment uniforms and texture bindings.
 * Two nodes with identical [MaterialRenderSignature] and identical mesh geometry can
 * safely share a single hardware-instanced draw call.
 */
data class MaterialRenderSignature(
    val baseColor: Long,
    val roughnessBits: Int,
    val metallicBits: Int,
    val opacityBits: Int,
    val emissionColor: Long,
    val emissionStrengthBits: Int,
    val texturePath: String?,
    val metallicMapPath: String?,
    val roughnessMapPath: String?,
    val normalMapPath: String?,
    val reflectionMapPath: String?,
    val normalStrengthBits: Int,
    val uvScaleBits: Int,
    val subsurfaceBits: Int,
    val skinPreset: String?,
    val shaderStyle: String,
    val pixelBlend: Boolean,
    val cullMode: CullMode,
    val unlit: Boolean,
    val wetnessBits: Int = 0,
    val proceduralPbrId: Int = 0,
    val proceduralPbrScaleBits: Int = 0,
    val proceduralBumpBits: Int = 0,
    val proceduralWearBits: Int = 0,
    val proceduralTintColor: Long = 0xFFFFFFFFL,
    val sssColor: Long = 0xFFFF6B4AL,
    val clearcoatBits: Int = 0,
    val clearcoatRoughnessBits: Int = 0,
    val aoStrengthBits: Int = 0,
    val vaultMaterialId: String? = null,
    val proceduralSecondaryColor: Long = 0xFF888888L,
    val proceduralWeaveFreqBits: Int = 0,
    val proceduralAnisotropyBits: Int = 0,
    val emissiveMaskPath: String? = null,
    val emissiveIntensityBits: Int = 0,
    val flipbookRows: Int = 1,
    val flipbookCols: Int = 1,
    val flipbookFpsBits: Int = 0,
    val flipbookLoopModeName: String = "LOOP",
    val alphaCutoutEnabled: Boolean = false,
    val alphaCutoffBits: Int = 0,
    val doubleSided: Boolean = false
) {
    companion object {
        fun from(material: MaterialData): MaterialRenderSignature = MaterialRenderSignature(
            baseColor = material.baseColor,
            roughnessBits = material.roughness.toRawBits(),
            metallicBits = material.metallic.toRawBits(),
            opacityBits = material.opacity.toRawBits(),
            emissionColor = material.emissionColor,
            emissionStrengthBits = material.emissionStrength.toRawBits(),
            texturePath = material.texturePath,
            metallicMapPath = material.metallicMapPath,
            roughnessMapPath = material.roughnessMapPath,
            normalMapPath = material.normalMapPath,
            reflectionMapPath = material.reflectionMapPath,
            normalStrengthBits = material.normalStrength.toRawBits(),
            uvScaleBits = material.uvScale.toRawBits(),
            subsurfaceBits = material.subsurface.toRawBits(),
            skinPreset = material.skinPreset,
            shaderStyle = material.shaderStyle.uppercase(),
            pixelBlend = material.pixelBlend,
            cullMode = material.cullMode,
            unlit = material.unlit,
            wetnessBits = material.wetness.toRawBits(),
            proceduralPbrId = material.effectiveProceduralPatternId(),
            proceduralPbrScaleBits = material.proceduralPbrScale.toRawBits(),
            proceduralBumpBits = material.proceduralBumpStrength.toRawBits(),
            proceduralWearBits = material.proceduralWear.toRawBits(),
            proceduralTintColor = material.proceduralTintColor,
            sssColor = material.sssColor,
            clearcoatBits = material.clearcoat.toRawBits(),
            clearcoatRoughnessBits = material.clearcoatRoughness.toRawBits(),
            aoStrengthBits = material.aoStrength.toRawBits(),
            vaultMaterialId = material.vaultMaterialId,
            proceduralSecondaryColor = material.proceduralSecondaryColor,
            proceduralWeaveFreqBits = material.proceduralWeaveFreq.toRawBits(),
            proceduralAnisotropyBits = material.proceduralAnisotropy.toRawBits(),
            emissiveMaskPath = material.emissiveMaskPath,
            emissiveIntensityBits = material.emissiveIntensity.toRawBits(),
            flipbookRows = material.flipbookRows,
            flipbookCols = material.flipbookCols,
            flipbookFpsBits = material.flipbookFps.toRawBits(),
            flipbookLoopModeName = material.flipbookLoopMode.name,
            alphaCutoutEnabled = material.alphaCutoutEnabled,
            alphaCutoffBits = material.alphaCutoff.toRawBits(),
            doubleSided = material.doubleSided
        )
    }
}

/**
 * Render-agnostic candidate describing a single opaque mesh draw entry for
 * hardware GPU instancing batch planning.
 */
class InstancedDrawCandidate<T>(
    var payload: T,
    var meshCacheKey: String,
    var materialSignature: MaterialRenderSignature,
    var worldMatrix: FloatArray,
    var isStaticNonSkinned: Boolean,
    var isSelected: Boolean,
    var isOpaque: Boolean,
    var isMediaPlane: Boolean,
    var hasActiveFacialOverlay: Boolean,
    var lightMask: Int = 0x3
) {
    fun reset(
        payload: T,
        meshCacheKey: String,
        materialSignature: MaterialRenderSignature,
        worldMatrix: FloatArray,
        isStaticNonSkinned: Boolean,
        isSelected: Boolean,
        isOpaque: Boolean,
        isMediaPlane: Boolean,
        hasActiveFacialOverlay: Boolean,
        lightMask: Int
    ) {
        this.payload = payload
        this.meshCacheKey = meshCacheKey
        this.materialSignature = materialSignature
        this.worldMatrix = worldMatrix
        this.isStaticNonSkinned = isStaticNonSkinned
        this.isSelected = isSelected
        this.isOpaque = isOpaque
        this.isMediaPlane = isMediaPlane
        this.hasActiveFacialOverlay = hasActiveFacialOverlay
        this.lightMask = lightMask
    }
}

/**
 * A group of 2 or more identical static meshes to be rendered in a single
 * `GLES30.glDrawElementsInstanced` draw call.
 */
class InstancedBatch<T>(
    val meshCacheKey: String,
    val materialSignature: MaterialRenderSignature,
    val items: List<T>,
    val worldMatrices: List<FloatArray>
) {
    val instanceCount: Int get() = items.size
}

/**
 * Output of [InstancedBatchPlanner]: batches drawn via hardware instancing
 * (`instanceCount >= 2`) plus remaining entries drawn via the standard single-draw path.
 */
class InstancedRenderPlan<T>(
    val batches: List<InstancedBatch<T>>,
    val singles: List<T>
)

private data class SolidBatchKey(
    val meshCacheKey: String,
    val materialSignature: MaterialRenderSignature,
    val lightMask: Int
)

/**
 * Pure-Kotlin batch planner for OpenGL ES 3.0 Hardware GPU Instancing.
 *
 * Eligibility rules (solid pass):
 * - Static non-skinned (`skeleton == null`)
 * - NOT currently selected
 * - NOT in edit or wireframe mode
 * - Opaque (`opacity >= 0.995f`), NOT a media/billboard plane, NO active facial overlay
 * - Identical mesh geometry signature (`meshCacheKey`) and [MaterialRenderSignature]
 * - Batch size `>= 2` (singleton groups remain on the standard single-draw path)
 *
 * Eligibility rules (shadow pass):
 * - Static non-skinned (`skeleton == null`), NOT a media/billboard plane
 * - Identical mesh geometry signature (`meshCacheKey`)
 * - Batch size `>= 2` (material differences do not affect depth-only shadow rendering)
 */
object InstancedBatchPlanner {

    const val MIN_INSTANCED_BATCH_SIZE = 2

    /**
     * Computes a deterministic structural geometry signature for [mesh] so duplicated props
     * and independently spawned identical primitives (e.g. multiple cubes/trees) share the
     * same instancing key, while edited meshes with modified vertices produce distinct keys.
     */
    fun computeMeshSignature(mesh: MeshData): String {
        val vHash = mesh.vertices.contentHashCode()
        val nHash = mesh.normals.contentHashCode()
        val uvHash = mesh.uvs.contentHashCode()
        val iHash = mesh.indices.contentHashCode()
        val cHash = if (mesh.useVertexColors) mesh.colors.contentHashCode() else 0
        val firstV = if (mesh.vertices.size >= 3) {
            "${mesh.vertices[0].toRawBits()}_${mesh.vertices[1].toRawBits()}_${mesh.vertices[2].toRawBits()}"
        } else {
            "0"
        }
        return "${mesh.vertexCount}_${mesh.indices.size}_${if (mesh.useVertexColors) 1 else 0}_${vHash}_${nHash}_${uvHash}_${iHash}_${cHash}_$firstV"
    }

    fun <T> planSolid(
        candidates: List<InstancedDrawCandidate<T>>,
        isEditOrWireframeMode: Boolean
    ): InstancedRenderPlan<T> {
        if (candidates.isEmpty()) {
            return InstancedRenderPlan(emptyList(), emptyList())
        }
        if (isEditOrWireframeMode) {
            val allSingles = ArrayList<T>(candidates.size)
            for (c in candidates) allSingles.add(c.payload)
            return InstancedRenderPlan(emptyList(), allSingles)
        }

        val groups = LinkedHashMap<SolidBatchKey, ArrayList<InstancedDrawCandidate<T>>>()
        val singles = ArrayList<T>()

        for (c in candidates) {
            val eligible = c.isStaticNonSkinned &&
                !c.isSelected &&
                c.isOpaque &&
                !c.isMediaPlane &&
                !c.hasActiveFacialOverlay
            if (!eligible) {
                singles.add(c.payload)
                continue
            }
            val key = SolidBatchKey(c.meshCacheKey, c.materialSignature, c.lightMask)
            var list = groups[key]
            if (list == null) {
                list = ArrayList(4)
                groups[key] = list
            }
            list.add(c)
        }

        val batches = ArrayList<InstancedBatch<T>>()
        for ((key, list) in groups) {
            if (list.size >= MIN_INSTANCED_BATCH_SIZE) {
                val items = ArrayList<T>(list.size)
                val matrices = ArrayList<FloatArray>(list.size)
                for (c in list) {
                    items.add(c.payload)
                    matrices.add(c.worldMatrix)
                }
                batches.add(InstancedBatch(key.meshCacheKey, key.materialSignature, items, matrices))
            } else {
                for (c in list) singles.add(c.payload)
            }
        }
        return InstancedRenderPlan(batches, singles)
    }

    fun <T> planShadow(
        candidates: List<InstancedDrawCandidate<T>>
    ): InstancedRenderPlan<T> {
        if (candidates.isEmpty()) {
            return InstancedRenderPlan(emptyList(), emptyList())
        }

        val groups = LinkedHashMap<String, ArrayList<InstancedDrawCandidate<T>>>()
        val singles = ArrayList<T>()

        for (c in candidates) {
            val eligible = c.isStaticNonSkinned && !c.isMediaPlane
            if (!eligible) {
                singles.add(c.payload)
                continue
            }
            var list = groups[c.meshCacheKey]
            if (list == null) {
                list = ArrayList(4)
                groups[c.meshCacheKey] = list
            }
            list.add(c)
        }

        val batches = ArrayList<InstancedBatch<T>>()
        for ((meshKey, list) in groups) {
            if (list.size >= MIN_INSTANCED_BATCH_SIZE) {
                val items = ArrayList<T>(list.size)
                val matrices = ArrayList<FloatArray>(list.size)
                for (c in list) {
                    items.add(c.payload)
                    matrices.add(c.worldMatrix)
                }
                batches.add(
                    InstancedBatch(
                        meshCacheKey = meshKey,
                        materialSignature = list[0].materialSignature,
                        items = items,
                        worldMatrices = matrices
                    )
                )
            } else {
                for (c in list) singles.add(c.payload)
            }
        }
        return InstancedRenderPlan(batches, singles)
    }

    /**
     * Reusable zero-GC workspace for solid instanced batch planning on the GL render thread.
     * Reuses internal group maps, bucket lists, batch containers, and singles lists across frames,
     * and exposes [clear] so [GlSceneRenderer.releaseGl] drops all references with zero leaks.
     */
    class ReusableSolidPlanWorkspace<T> {
        private val groups = LinkedHashMap<SolidBatchKey, ArrayList<InstancedDrawCandidate<T>>>(32)
        private val bucketPool = ArrayList<ArrayList<InstancedDrawCandidate<T>>>(32)
        private val itemListPool = ArrayList<ArrayList<T>>(16)
        private val matrixListPool = ArrayList<ArrayList<FloatArray>>(16)
        val batches = ArrayList<InstancedBatch<T>>(16)
        val singles = ArrayList<T>(64)

        fun planInto(
            candidates: List<InstancedDrawCandidate<T>>,
            isEditOrWireframeMode: Boolean
        ): InstancedRenderPlan<T> {
            batches.clear()
            singles.clear()
            if (candidates.isEmpty()) {
                return InstancedRenderPlan(batches, singles)
            }
            if (isEditOrWireframeMode) {
                for (i in 0 until candidates.size) {
                    singles.add(candidates[i].payload)
                }
                return InstancedRenderPlan(batches, singles)
            }

            groups.clear()
            var bucketCursor = 0
            for (i in 0 until candidates.size) {
                val c = candidates[i]
                val eligible = c.isStaticNonSkinned &&
                    !c.isSelected &&
                    c.isOpaque &&
                    !c.isMediaPlane &&
                    !c.hasActiveFacialOverlay
                if (!eligible) {
                    singles.add(c.payload)
                    continue
                }
                val key = SolidBatchKey(c.meshCacheKey, c.materialSignature, c.lightMask)
                var list = groups[key]
                if (list == null) {
                    list = if (bucketCursor < bucketPool.size) {
                        bucketPool[bucketCursor].apply { clear() }
                    } else {
                        ArrayList<InstancedDrawCandidate<T>>(4).also { bucketPool.add(it) }
                    }
                    bucketCursor++
                    groups[key] = list
                }
                list.add(c)
            }

            var batchCursor = 0
            for ((key, list) in groups) {
                if (list.size >= MIN_INSTANCED_BATCH_SIZE) {
                    val items = if (batchCursor < itemListPool.size) {
                        itemListPool[batchCursor].apply { clear() }
                    } else {
                        ArrayList<T>(list.size).also { itemListPool.add(it) }
                    }
                    val matrices = if (batchCursor < matrixListPool.size) {
                        matrixListPool[batchCursor].apply { clear() }
                    } else {
                        ArrayList<FloatArray>(list.size).also { matrixListPool.add(it) }
                    }
                    batchCursor++
                    for (j in 0 until list.size) {
                        val c = list[j]
                        items.add(c.payload)
                        matrices.add(c.worldMatrix)
                    }
                    batches.add(InstancedBatch(key.meshCacheKey, key.materialSignature, items, matrices))
                } else {
                    for (j in 0 until list.size) singles.add(list[j].payload)
                }
            }
            // Clear temporary references from unused buckets
            for (k in 0 until bucketCursor) {
                bucketPool[k].clear()
            }
            groups.clear()
            return InstancedRenderPlan(batches, singles)
        }

        fun clear() {
            groups.clear()
            for (i in 0 until bucketPool.size) bucketPool[i].clear()
            bucketPool.clear()
            for (i in 0 until itemListPool.size) itemListPool[i].clear()
            itemListPool.clear()
            for (i in 0 until matrixListPool.size) matrixListPool[i].clear()
            matrixListPool.clear()
            batches.clear()
            singles.clear()
        }
    }
}
