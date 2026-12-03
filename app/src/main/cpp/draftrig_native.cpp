#include <jni.h>
#include <cmath>
#include <algorithm>

namespace {

inline void transformPointColMajor(
    const float* __restrict__ m,
    float px, float py, float pz,
    float& ox, float& oy, float& oz
) {
    const float rx = m[0] * px + m[4] * py + m[8]  * pz + m[12];
    const float ry = m[1] * px + m[5] * py + m[9]  * pz + m[13];
    const float rz = m[2] * px + m[6] * py + m[10] * pz + m[14];
    const float rw = m[3] * px + m[7] * py + m[11] * pz + m[15];
    if (std::fabs(rw) > 1e-6f && rw != 1.0f) {
        const float invW = 1.0f / rw;
        ox = rx * invW;
        oy = ry * invW;
        oz = rz * invW;
    } else {
        ox = rx;
        oy = ry;
        oz = rz;
    }
}

inline void multiplyMat4ColMajor(
    const float* __restrict__ a,
    const float* __restrict__ b,
    float* __restrict__ out
) {
    for (int col = 0; col < 4; ++col) {
        const int c4 = col * 4;
        const float b0 = b[c4];
        const float b1 = b[c4 + 1];
        const float b2 = b[c4 + 2];
        const float b3 = b[c4 + 3];
        out[c4]     = a[0] * b0 + a[4] * b1 + a[8]  * b2 + a[12] * b3;
        out[c4 + 1] = a[1] * b0 + a[5] * b1 + a[9]  * b2 + a[13] * b3;
        out[c4 + 2] = a[2] * b0 + a[6] * b1 + a[10] * b2 + a[14] * b3;
        out[c4 + 3] = a[3] * b0 + a[7] * b1 + a[11] * b2 + a[15] * b3;
    }
}

} // namespace

extern "C" JNIEXPORT void JNICALL
Java_com_example_engine_model_NativeMathBridge_nativeSkinAndTransformVertices(
    JNIEnv* env,
    jclass /*clazz*/,
    jfloatArray verticesArr,
    jintArray jointIndicesArr,
    jfloatArray jointWeightsArr,
    jfloatArray skinPaletteArr,
    jfloatArray modelMatrixArr,
    jint vertexCount,
    jint maxBones,
    jfloatArray outWorldVertsArr
) {
    if (verticesArr == nullptr || modelMatrixArr == nullptr || outWorldVertsArr == nullptr) {
        return;
    }
    if (vertexCount <= 0) {
        return;
    }

    // Query all array lengths BEFORE entering JNI critical regions.
    const jsize vertsLen = env->GetArrayLength(verticesArr);
    const jsize modelLen = env->GetArrayLength(modelMatrixArr);
    const jsize outLen   = env->GetArrayLength(outWorldVertsArr);
    if (modelLen < 16) {
        return;
    }

    const int safeCount = std::min<int>(
        vertexCount,
        std::min<int>(vertsLen / 3, outLen / 3)
    );
    if (safeCount <= 0) {
        return;
    }

    const jsize paletteLen = (skinPaletteArr != nullptr) ? env->GetArrayLength(skinPaletteArr) : 0;
    const jsize jIdxLen    = (jointIndicesArr != nullptr) ? env->GetArrayLength(jointIndicesArr) : 0;
    const jsize jWgtLen    = (jointWeightsArr != nullptr) ? env->GetArrayLength(jointWeightsArr) : 0;

    const int paletteBones = static_cast<int>(paletteLen / 16);
    const int boneLimit = std::min<int>(maxBones, paletteBones);
    const bool useSkinning =
        skinPaletteArr != nullptr &&
        jointIndicesArr != nullptr &&
        jointWeightsArr != nullptr &&
        boneLimit > 0 &&
        jIdxLen >= safeCount * 4 &&
        jWgtLen >= safeCount * 4;

    auto* verts = static_cast<const float*>(env->GetPrimitiveArrayCritical(verticesArr, nullptr));
    auto* model = static_cast<const float*>(env->GetPrimitiveArrayCritical(modelMatrixArr, nullptr));
    auto* out   = static_cast<float*>(env->GetPrimitiveArrayCritical(outWorldVertsArr, nullptr));

    const jint* jIdx = nullptr;
    const float* jWgt = nullptr;
    const float* palette = nullptr;
    if (useSkinning) {
        jIdx    = static_cast<const jint*>(env->GetPrimitiveArrayCritical(jointIndicesArr, nullptr));
        jWgt    = static_cast<const float*>(env->GetPrimitiveArrayCritical(jointWeightsArr, nullptr));
        palette = static_cast<const float*>(env->GetPrimitiveArrayCritical(skinPaletteArr, nullptr));
    }

    if (verts != nullptr && model != nullptr && out != nullptr) {
        const bool skinReady = useSkinning && jIdx != nullptr && jWgt != nullptr && palette != nullptr;
        const int maxBoneIdx = boneLimit - 1;

        if (skinReady) {
            for (int i = 0; i < safeCount; ++i) {
                const int v3 = i * 3;
                const float rx = verts[v3];
                const float ry = verts[v3 + 1];
                const float rz = verts[v3 + 2];

                const int jBase = i * 4;
                float sx = 0.0f;
                float sy = 0.0f;
                float sz = 0.0f;
                float wSum = 0.0f;

                for (int k = 0; k < 4; ++k) {
                    const float w = jWgt[jBase + k];
                    if (w > 0.0001f) {
                        int bIdx = static_cast<int>(jIdx[jBase + k]);
                        if (bIdx < 0) bIdx = 0;
                        else if (bIdx > maxBoneIdx) bIdx = maxBoneIdx;

                        const float* boneMat = palette + (bIdx * 16);
                        float tx, ty, tz;
                        transformPointColMajor(boneMat, rx, ry, rz, tx, ty, tz);
                        sx += tx * w;
                        sy += ty * w;
                        sz += tz * w;
                        wSum += w;
                    }
                }

                float lx = rx;
                float ly = ry;
                float lz = rz;
                if (wSum > 0.0001f) {
                    const float invW = 1.0f / wSum;
                    lx = sx * invW;
                    ly = sy * invW;
                    lz = sz * invW;
                }

                float wx, wy, wz;
                transformPointColMajor(model, lx, ly, lz, wx, wy, wz);
                out[v3]     = wx;
                out[v3 + 1] = wy;
                out[v3 + 2] = wz;
            }
        } else {
            for (int i = 0; i < safeCount; ++i) {
                const int v3 = i * 3;
                float wx, wy, wz;
                transformPointColMajor(model, verts[v3], verts[v3 + 1], verts[v3 + 2], wx, wy, wz);
                out[v3]     = wx;
                out[v3 + 1] = wy;
                out[v3 + 2] = wz;
            }
        }
    }

    if (palette != nullptr) env->ReleasePrimitiveArrayCritical(skinPaletteArr, const_cast<float*>(palette), JNI_ABORT);
    if (jWgt != nullptr)    env->ReleasePrimitiveArrayCritical(jointWeightsArr, const_cast<float*>(jWgt), JNI_ABORT);
    if (jIdx != nullptr)    env->ReleasePrimitiveArrayCritical(jointIndicesArr, const_cast<jint*>(jIdx), JNI_ABORT);
    if (out != nullptr)     env->ReleasePrimitiveArrayCritical(outWorldVertsArr, out, 0);
    if (model != nullptr)   env->ReleasePrimitiveArrayCritical(modelMatrixArr, const_cast<float*>(model), JNI_ABORT);
    if (verts != nullptr)   env->ReleasePrimitiveArrayCritical(verticesArr, const_cast<float*>(verts), JNI_ABORT);
}

extern "C" JNIEXPORT void JNICALL
Java_com_example_engine_model_NativeMathBridge_nativeBatchMultiplyMat4(
    JNIEnv* env,
    jclass /*clazz*/,
    jfloatArray lhsBatchArr,
    jfloatArray rhsBatchArr,
    jint count,
    jfloatArray outBatchArr
) {
    if (lhsBatchArr == nullptr || rhsBatchArr == nullptr || outBatchArr == nullptr || count <= 0) {
        return;
    }

    const jsize lhsLen = env->GetArrayLength(lhsBatchArr);
    const jsize rhsLen = env->GetArrayLength(rhsBatchArr);
    const jsize outLen = env->GetArrayLength(outBatchArr);
    const int safeCount = std::min<int>(
        count,
        std::min<int>(lhsLen / 16, std::min<int>(rhsLen / 16, outLen / 16))
    );
    if (safeCount <= 0) {
        return;
    }

    auto* lhs = static_cast<const float*>(env->GetPrimitiveArrayCritical(lhsBatchArr, nullptr));
    auto* rhs = static_cast<const float*>(env->GetPrimitiveArrayCritical(rhsBatchArr, nullptr));
    auto* out = static_cast<float*>(env->GetPrimitiveArrayCritical(outBatchArr, nullptr));

    if (lhs != nullptr && rhs != nullptr && out != nullptr) {
        float tmp[16];
        for (int i = 0; i < safeCount; ++i) {
            const int off = i * 16;
            multiplyMat4ColMajor(lhs + off, rhs + off, tmp);
            for (int k = 0; k < 16; ++k) {
                out[off + k] = tmp[k];
            }
        }
    }

    if (out != nullptr) env->ReleasePrimitiveArrayCritical(outBatchArr, out, 0);
    if (rhs != nullptr) env->ReleasePrimitiveArrayCritical(rhsBatchArr, const_cast<float*>(rhs), JNI_ABORT);
    if (lhs != nullptr) env->ReleasePrimitiveArrayCritical(lhsBatchArr, const_cast<float*>(lhs), JNI_ABORT);
}
