#include <jni.h>
#include <algorithm>
#include <cstdint>
#include <vector>

#include "draco/attributes/geometry_attribute.h"
#include "draco/attributes/point_attribute.h"
#include "draco/compression/decode.h"
#include "draco/core/decoder_buffer.h"
#include "draco/mesh/mesh.h"

namespace {

constexpr jsize kMaxDracoPayloadBytes = 64 * 1024 * 1024;
constexpr uint32_t kMaxDracoPoints = 1000000;
constexpr uint32_t kMaxDracoFaces = 2000000;

const draco::PointAttribute* findDracoAttribute(
    const draco::Mesh* mesh,
    jint uniqueId,
    draco::GeometryAttribute::Type fallbackType
) {
    if (uniqueId >= 0) {
        const draco::PointAttribute* byId =
            mesh->GetAttributeByUniqueId(static_cast<uint32_t>(uniqueId));
        if (byId != nullptr) {
            return byId;
        }
    }
    if (fallbackType != draco::GeometryAttribute::INVALID) {
        return mesh->GetNamedAttribute(fallbackType);
    }
    return nullptr;
}

float weightNormalizationScale(draco::DataType dt) {
    switch (dt) {
        case draco::DT_UINT8:  return 1.0f / 255.0f;
        case draco::DT_UINT16: return 1.0f / 65535.0f;
        case draco::DT_INT8:   return 1.0f / 127.0f;
        case draco::DT_INT16:  return 1.0f / 32767.0f;
        default:               return 1.0f;
    }
}

} // namespace

extern "C" JNIEXPORT jobject JNICALL
Java_com_example_engine_io_NativeDracoBridge_nativeDecodeDracoMesh(
    JNIEnv* env,
    jclass /*clazz*/,
    jbyteArray dracoBytesArr,
    jint posUniqueId,
    jint normUniqueId,
    jint uvUniqueId,
    jint jointsUniqueId,
    jint weightsUniqueId
) {
    if (dracoBytesArr == nullptr) {
        return nullptr;
    }

    const jsize byteLen = env->GetArrayLength(dracoBytesArr);
    if (byteLen <= 0 || byteLen > kMaxDracoPayloadBytes) {
        return nullptr;
    }

    std::vector<char> payload(static_cast<size_t>(byteLen));
    env->GetByteArrayRegion(dracoBytesArr, 0, byteLen, reinterpret_cast<jbyte*>(payload.data()));
    if (env->ExceptionCheck()) {
        env->ExceptionClear();
        return nullptr;
    }

    draco::DecoderBuffer buffer;
    buffer.Init(payload.data(), payload.size());

    auto geomTypeStatus = draco::Decoder::GetEncodedGeometryType(&buffer);
    if (!geomTypeStatus.ok() || geomTypeStatus.value() != draco::TRIANGULAR_MESH) {
        return nullptr;
    }

    draco::Decoder decoder;
    auto meshStatus = decoder.DecodeMeshFromBuffer(&buffer);
    if (!meshStatus.ok() || meshStatus.value() == nullptr) {
        return nullptr;
    }

    const draco::Mesh* mesh = meshStatus.value().get();
    const uint32_t numPoints = mesh->num_points();
    const uint32_t numFaces = mesh->num_faces();
    if (numPoints == 0 || numPoints > kMaxDracoPoints || numFaces == 0 || numFaces > kMaxDracoFaces) {
        return nullptr;
    }

    const draco::PointAttribute* posAttr =
        findDracoAttribute(mesh, posUniqueId, draco::GeometryAttribute::POSITION);
    if (posAttr == nullptr) {
        return nullptr;
    }

    const draco::PointAttribute* normAttr =
        findDracoAttribute(mesh, normUniqueId, draco::GeometryAttribute::NORMAL);
    const draco::PointAttribute* uvAttr =
        findDracoAttribute(mesh, uvUniqueId, draco::GeometryAttribute::TEX_COORD);
    const draco::PointAttribute* jointsAttr =
        (jointsUniqueId >= 0)
            ? findDracoAttribute(mesh, jointsUniqueId, draco::GeometryAttribute::INVALID)
            : nullptr;
    const draco::PointAttribute* weightsAttr =
        (weightsUniqueId >= 0)
            ? findDracoAttribute(mesh, weightsUniqueId, draco::GeometryAttribute::INVALID)
            : nullptr;

    std::vector<float> positions(static_cast<size_t>(numPoints) * 3, 0.0f);
    for (uint32_t i = 0; i < numPoints; ++i) {
        float v[3] = {0.0f, 0.0f, 0.0f};
        const draco::AttributeValueIndex valIdx = posAttr->mapped_index(draco::PointIndex(i));
        if (posAttr->ConvertValue<float, 3>(valIdx, v)) {
            positions[i * 3]     = v[0];
            positions[i * 3 + 1] = v[1];
            positions[i * 3 + 2] = v[2];
        }
    }

    std::vector<float> normals;
    if (normAttr != nullptr) {
        normals.assign(static_cast<size_t>(numPoints) * 3, 0.0f);
        for (uint32_t i = 0; i < numPoints; ++i) {
            float n[3] = {0.0f, 0.0f, 0.0f};
            const draco::AttributeValueIndex valIdx = normAttr->mapped_index(draco::PointIndex(i));
            if (normAttr->ConvertValue<float, 3>(valIdx, n)) {
                normals[i * 3]     = n[0];
                normals[i * 3 + 1] = n[1];
                normals[i * 3 + 2] = n[2];
            }
        }
    }

    std::vector<float> uvs;
    if (uvAttr != nullptr) {
        uvs.assign(static_cast<size_t>(numPoints) * 2, 0.0f);
        for (uint32_t i = 0; i < numPoints; ++i) {
            float uv[2] = {0.0f, 0.0f};
            const draco::AttributeValueIndex valIdx = uvAttr->mapped_index(draco::PointIndex(i));
            if (uvAttr->ConvertValue<float, 2>(valIdx, uv)) {
                uvs[i * 2]     = uv[0];
                uvs[i * 2 + 1] = uv[1];
            }
        }
    }

    std::vector<jint> jointIndices;
    if (jointsAttr != nullptr) {
        jointIndices.assign(static_cast<size_t>(numPoints) * 4, 0);
        for (uint32_t i = 0; i < numPoints; ++i) {
            uint16_t jv[4] = {0, 0, 0, 0};
            const draco::AttributeValueIndex valIdx = jointsAttr->mapped_index(draco::PointIndex(i));
            if (jointsAttr->ConvertValue<uint16_t, 4>(valIdx, jv)) {
                jointIndices[i * 4]     = static_cast<jint>(jv[0]);
                jointIndices[i * 4 + 1] = static_cast<jint>(jv[1]);
                jointIndices[i * 4 + 2] = static_cast<jint>(jv[2]);
                jointIndices[i * 4 + 3] = static_cast<jint>(jv[3]);
            }
        }
    }

    std::vector<float> jointWeights;
    if (weightsAttr != nullptr) {
        jointWeights.assign(static_cast<size_t>(numPoints) * 4, 0.0f);
        const float wScale = weightNormalizationScale(weightsAttr->data_type());
        for (uint32_t i = 0; i < numPoints; ++i) {
            float wv[4] = {1.0f, 0.0f, 0.0f, 0.0f};
            const draco::AttributeValueIndex valIdx = weightsAttr->mapped_index(draco::PointIndex(i));
            if (weightsAttr->ConvertValue<float, 4>(valIdx, wv)) {
                jointWeights[i * 4]     = wv[0] * wScale;
                jointWeights[i * 4 + 1] = wv[1] * wScale;
                jointWeights[i * 4 + 2] = wv[2] * wScale;
                jointWeights[i * 4 + 3] = wv[3] * wScale;
            }
        }
    }

    std::vector<jint> indices;
    indices.reserve(static_cast<size_t>(numFaces) * 3);
    for (uint32_t f = 0; f < numFaces; ++f) {
        const draco::Mesh::Face& face = mesh->face(draco::FaceIndex(f));
        const uint32_t i0 = face[0].value();
        const uint32_t i1 = face[1].value();
        const uint32_t i2 = face[2].value();
        if (i0 < numPoints && i1 < numPoints && i2 < numPoints) {
            indices.push_back(static_cast<jint>(i0));
            indices.push_back(static_cast<jint>(i1));
            indices.push_back(static_cast<jint>(i2));
        }
    }
    if (indices.size() < 3) {
        return nullptr;
    }

    jclass resultClass = env->FindClass("com/example/engine/io/DecodedDracoMesh");
    if (resultClass == nullptr) {
        env->ExceptionClear();
        return nullptr;
    }
    jmethodID ctor = env->GetMethodID(resultClass, "<init>", "([F[F[F[I[F[I)V");
    if (ctor == nullptr) {
        env->ExceptionClear();
        env->DeleteLocalRef(resultClass);
        return nullptr;
    }

    jfloatArray posArr = env->NewFloatArray(static_cast<jsize>(positions.size()));
    jintArray idxArr = env->NewIntArray(static_cast<jsize>(indices.size()));
    if (posArr == nullptr || idxArr == nullptr) {
        env->ExceptionClear();
        if (posArr != nullptr) env->DeleteLocalRef(posArr);
        if (idxArr != nullptr) env->DeleteLocalRef(idxArr);
        env->DeleteLocalRef(resultClass);
        return nullptr;
    }
    env->SetFloatArrayRegion(posArr, 0, static_cast<jsize>(positions.size()), positions.data());
    env->SetIntArrayRegion(idxArr, 0, static_cast<jsize>(indices.size()), indices.data());

    jfloatArray normArr = nullptr;
    if (!normals.empty()) {
        normArr = env->NewFloatArray(static_cast<jsize>(normals.size()));
        if (normArr != nullptr) {
            env->SetFloatArrayRegion(normArr, 0, static_cast<jsize>(normals.size()), normals.data());
        } else {
            env->ExceptionClear();
        }
    }

    jfloatArray uvArr = nullptr;
    if (!uvs.empty()) {
        uvArr = env->NewFloatArray(static_cast<jsize>(uvs.size()));
        if (uvArr != nullptr) {
            env->SetFloatArrayRegion(uvArr, 0, static_cast<jsize>(uvs.size()), uvs.data());
        } else {
            env->ExceptionClear();
        }
    }

    jintArray jIdxArr = nullptr;
    if (!jointIndices.empty()) {
        jIdxArr = env->NewIntArray(static_cast<jsize>(jointIndices.size()));
        if (jIdxArr != nullptr) {
            env->SetIntArrayRegion(jIdxArr, 0, static_cast<jsize>(jointIndices.size()), jointIndices.data());
        } else {
            env->ExceptionClear();
        }
    }

    jfloatArray jWgtArr = nullptr;
    if (!jointWeights.empty()) {
        jWgtArr = env->NewFloatArray(static_cast<jsize>(jointWeights.size()));
        if (jWgtArr != nullptr) {
            env->SetFloatArrayRegion(jWgtArr, 0, static_cast<jsize>(jointWeights.size()), jointWeights.data());
        } else {
            env->ExceptionClear();
        }
    }

    jobject resultObj = env->NewObject(
        resultClass,
        ctor,
        posArr,
        normArr,
        uvArr,
        jIdxArr,
        jWgtArr,
        idxArr
    );
    if (env->ExceptionCheck()) {
        env->ExceptionClear();
        resultObj = nullptr;
    }

    env->DeleteLocalRef(posArr);
    env->DeleteLocalRef(idxArr);
    if (normArr != nullptr) env->DeleteLocalRef(normArr);
    if (uvArr != nullptr) env->DeleteLocalRef(uvArr);
    if (jIdxArr != nullptr) env->DeleteLocalRef(jIdxArr);
    if (jWgtArr != nullptr) env->DeleteLocalRef(jWgtArr);
    env->DeleteLocalRef(resultClass);

    return resultObj;
}
