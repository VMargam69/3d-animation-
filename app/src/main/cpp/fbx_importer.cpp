#include <jni.h>

#include <algorithm>
#include <cmath>
#include <cstdint>
#include <cstring>
#include <string>
#include <vector>

#include "ufbx.h"

namespace draftrig_fbx {

static constexpr uint32_t kMagicDfbx = 0x44464258u;  // 'DFBX'
static constexpr size_t kMaxTotalTris = 250000u;

static inline void appendU32(std::vector<uint8_t>& out, uint32_t v) {
    out.push_back(static_cast<uint8_t>(v & 0xFFu));
    out.push_back(static_cast<uint8_t>((v >> 8u) & 0xFFu));
    out.push_back(static_cast<uint8_t>((v >> 16u) & 0xFFu));
    out.push_back(static_cast<uint8_t>((v >> 24u) & 0xFFu));
}

static inline void appendI32(std::vector<uint8_t>& out, int32_t v) {
    appendU32(out, static_cast<uint32_t>(v));
}

static inline void appendF32(std::vector<uint8_t>& out, float v) {
    const float safe = std::isfinite(v) ? v : 0.0f;
    uint32_t bits = 0u;
    std::memcpy(&bits, &safe, sizeof(bits));
    appendU32(out, bits);
}

static inline float clamp01(double v) {
    if (!std::isfinite(v)) return 0.0f;
    if (v < 0.0) return 0.0f;
    if (v > 1.0) return 1.0f;
    return static_cast<float>(v);
}

static inline ufbx_vec3 safeNormalize(ufbx_vec3 v) {
    ufbx_vec3 out = {};
    const double lenSq = v.x * v.x + v.y * v.y + v.z * v.z;
    if (!std::isfinite(lenSq) || lenSq <= 1e-12) {
        out.x = 0.0;
        out.y = 1.0;
        out.z = 0.0;
        return out;
    }
    const double inv = 1.0 / std::sqrt(lenSq);
    out.x = v.x * inv;
    out.y = v.y * inv;
    out.z = v.z * inv;
    return out;
}

struct MeshRecord {
    std::string name;
    float r = 0.8f;
    float g = 0.8f;
    float b = 0.8f;
    float roughness = 0.45f;
    float metallic = 0.0f;
    std::vector<float> positions;
    std::vector<float> normals;
    std::vector<float> uvs;
    std::vector<int32_t> indices;
};

}  // namespace draftrig_fbx

extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_example_engine_io_NativeFbxImportBridge_nativeLoadFbxBytes(
    JNIEnv* env,
    jobject /*thiz*/,
    jbyteArray jFbxBytes,
    jfloat scaleRaw
) {
    using namespace draftrig_fbx;

    if (!jFbxBytes) return nullptr;
    const jsize len = env->GetArrayLength(jFbxBytes);
    if (len <= 0) return nullptr;

    const float scale = (std::isfinite(static_cast<float>(scaleRaw)) && static_cast<float>(scaleRaw) > 0.0f)
        ? std::min(1000.0f, std::max(1e-4f, static_cast<float>(scaleRaw)))
        : 1.0f;

    std::vector<uint8_t> buf(static_cast<size_t>(len));
    env->GetByteArrayRegion(jFbxBytes, 0, len, reinterpret_cast<jbyte*>(buf.data()));

    ufbx_load_opts opts = {};
    opts.target_axes = ufbx_axes_right_handed_y_up;
    opts.target_unit_meters = 1.0;
    opts.generate_missing_normals = true;
    opts.space_conversion = UFBX_SPACE_CONVERSION_MODIFY_GEOMETRY;

    ufbx_error error = {};
    ufbx_scene* scene = ufbx_load_memory(buf.data(), buf.size(), &opts, &error);
    if (!scene) return nullptr;

    std::vector<MeshRecord> records;
    std::vector<uint32_t> triIndices;
    size_t totalTris = 0u;

    for (size_t ni = 0; ni < scene->nodes.count && totalTris < kMaxTotalTris; ++ni) {
        const ufbx_node* node = scene->nodes.data[ni];
        if (!node || !node->mesh) continue;
        const ufbx_mesh* mesh = node->mesh;
        if (mesh->num_faces == 0u || mesh->num_indices == 0u) continue;

        MeshRecord rec;
        if (node->name.data && node->name.length > 0u) {
            rec.name.assign(node->name.data, node->name.length);
        } else {
            rec.name = "FbxMesh_" + std::to_string(records.size());
        }

        // Primary PBR material properties
        if (node->materials.count > 0u && node->materials.data[0] != nullptr) {
            const ufbx_material* mat = node->materials.data[0];
            if (mat->pbr.base_color.has_value) {
                rec.r = clamp01(mat->pbr.base_color.value_vec4.x);
                rec.g = clamp01(mat->pbr.base_color.value_vec4.y);
                rec.b = clamp01(mat->pbr.base_color.value_vec4.z);
            }
            if (mat->pbr.roughness.has_value) {
                rec.roughness = std::max(0.04f, clamp01(mat->pbr.roughness.value_real));
            }
            if (mat->pbr.metalness.has_value) {
                rec.metallic = clamp01(mat->pbr.metalness.value_real);
            }
        }

        const size_t maxFaceTris = std::max<size_t>(1u, static_cast<size_t>(mesh->max_face_triangles));
        triIndices.resize(maxFaceTris * 3u);

        const ufbx_matrix geomMat = node->geometry_to_world;
        const ufbx_matrix normMat = ufbx_matrix_for_normals(&geomMat);
        const bool hasNormals = mesh->vertex_normal.exists;
        const bool hasUvs = mesh->vertex_uv.exists;

        for (size_t fi = 0; fi < mesh->faces.count && totalTris < kMaxTotalTris; ++fi) {
            const ufbx_face face = mesh->faces.data[fi];
            if (face.num_indices < 3u) continue;
            const uint32_t numTris = ufbx_triangulate_face(triIndices.data(), triIndices.size(), mesh, face);
            if (numTris == 0u) continue;

            for (uint32_t ti = 0; ti < numTris && totalTris < kMaxTotalTris; ++ti) {
                const uint32_t c0 = triIndices[static_cast<size_t>(ti) * 3u];
                const uint32_t c1 = triIndices[static_cast<size_t>(ti) * 3u + 1u];
                const uint32_t c2 = triIndices[static_cast<size_t>(ti) * 3u + 2u];
                const uint32_t corners[3] = { c0, c1, c2 };

                const int32_t baseVert = static_cast<int32_t>(rec.positions.size() / 3u);
                for (int k = 0; k < 3; ++k) {
                    const uint32_t corner = corners[k];
                    const ufbx_vec3 localPos = ufbx_get_vertex_vec3(&mesh->vertex_position, corner);
                    const ufbx_vec3 worldPos = ufbx_transform_position(&geomMat, localPos);
                    rec.positions.push_back(static_cast<float>(worldPos.x) * scale);
                    rec.positions.push_back(static_cast<float>(worldPos.y) * scale);
                    rec.positions.push_back(static_cast<float>(worldPos.z) * scale);

                    if (hasNormals) {
                        const ufbx_vec3 localNrm = ufbx_get_vertex_vec3(&mesh->vertex_normal, corner);
                        const ufbx_vec3 worldNrm = safeNormalize(ufbx_transform_direction(&normMat, localNrm));
                        rec.normals.push_back(static_cast<float>(worldNrm.x));
                        rec.normals.push_back(static_cast<float>(worldNrm.y));
                        rec.normals.push_back(static_cast<float>(worldNrm.z));
                    } else {
                        rec.normals.push_back(0.0f);
                        rec.normals.push_back(1.0f);
                        rec.normals.push_back(0.0f);
                    }

                    if (hasUvs) {
                        const ufbx_vec2 uv = ufbx_get_vertex_vec2(&mesh->vertex_uv, corner);
                        rec.uvs.push_back(static_cast<float>(uv.x));
                        rec.uvs.push_back(static_cast<float>(uv.y));
                    } else {
                        rec.uvs.push_back(0.0f);
                        rec.uvs.push_back(0.0f);
                    }
                }
                rec.indices.push_back(baseVert);
                rec.indices.push_back(baseVert + 1);
                rec.indices.push_back(baseVert + 2);
                totalTris++;
            }
        }

        if (!rec.indices.empty()) {
            records.push_back(std::move(rec));
        }
    }

    ufbx_free_scene(scene);

    // Serialize into compact little-endian DFBX buffer
    std::vector<uint8_t> out;
    out.reserve(1024u + totalTris * 96u);
    appendU32(out, kMagicDfbx);
    appendU32(out, static_cast<uint32_t>(records.size()));

    for (const MeshRecord& rec : records) {
        const uint32_t nameLen = static_cast<uint32_t>(rec.name.size());
        appendU32(out, nameLen);
        if (nameLen > 0u) {
            out.insert(out.end(), rec.name.begin(), rec.name.end());
        }
        appendF32(out, rec.r);
        appendF32(out, rec.g);
        appendF32(out, rec.b);
        appendF32(out, rec.roughness);
        appendF32(out, rec.metallic);

        const uint32_t vertCount = static_cast<uint32_t>(rec.positions.size() / 3u);
        appendU32(out, vertCount);
        for (float p : rec.positions) appendF32(out, p);
        for (float n : rec.normals) appendF32(out, n);
        for (float uv : rec.uvs) appendF32(out, uv);

        const uint32_t triCount = static_cast<uint32_t>(rec.indices.size() / 3u);
        appendU32(out, triCount);
        for (int32_t idx : rec.indices) appendI32(out, idx);
    }

    jbyteArray jOut = env->NewByteArray(static_cast<jsize>(out.size()));
    if (!jOut) return nullptr;
    env->SetByteArrayRegion(jOut, 0, static_cast<jsize>(out.size()), reinterpret_cast<const jbyte*>(out.data()));
    return jOut;
}
