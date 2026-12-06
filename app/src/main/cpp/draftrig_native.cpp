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

namespace {

inline void mat4ToDualQuat(
    const float* __restrict__ m,
    float& rx, float& ry, float& rz, float& rw,
    float& dx, float& dy, float& dz, float& dw
) {
    // Extract and orthonormalize upper-left 3x3 columns so slight scale never corrupts quaternion
    float c0x = m[0], c0y = m[1], c0z = m[2];
    float c1x = m[4], c1y = m[5], c1z = m[6];
    float c2x = m[8], c2y = m[9], c2z = m[10];

    const float l0 = std::sqrt(c0x * c0x + c0y * c0y + c0z * c0z);
    const float l1 = std::sqrt(c1x * c1x + c1y * c1y + c1z * c1z);
    const float l2 = std::sqrt(c2x * c2x + c2y * c2y + c2z * c2z);
    if (l0 > 1e-6f) { const float inv = 1.0f / l0; c0x *= inv; c0y *= inv; c0z *= inv; }
    if (l1 > 1e-6f) { const float inv = 1.0f / l1; c1x *= inv; c1y *= inv; c1z *= inv; }
    if (l2 > 1e-6f) { const float inv = 1.0f / l2; c2x *= inv; c2y *= inv; c2z *= inv; }

    // Column-major elements: m00=c0x, m10=c0y, m20=c0z, m01=c1x, m11=c1y, m21=c1z, m02=c2x, m12=c2y, m22=c2z
    const float trace = c0x + c1y + c2z;
    if (trace > 0.0f) {
        const float s = std::sqrt(trace + 1.0f) * 2.0f;
        rw = 0.25f * s;
        rx = (c1z - c2y) / s;
        ry = (c2x - c0z) / s;
        rz = (c0y - c1x) / s;
    } else if (c0x > c1y && c0x > c2z) {
        const float s = std::sqrt(1.0f + c0x - c1y - c2z) * 2.0f;
        rw = (c1z - c2y) / s;
        rx = 0.25f * s;
        ry = (c1x + c0y) / s;
        rz = (c2x + c0z) / s;
    } else if (c1y > c2z) {
        const float s = std::sqrt(1.0f + c1y - c0x - c2z) * 2.0f;
        rw = (c2x - c0z) / s;
        rx = (c1x + c0y) / s;
        ry = 0.25f * s;
        rz = (c2y + c1z) / s;
    } else {
        const float s = std::sqrt(1.0f + c2z - c0x - c1y) * 2.0f;
        rw = (c0y - c1x) / s;
        rx = (c2x + c0z) / s;
        ry = (c2y + c1z) / s;
        rz = 0.25f * s;
    }

    const float qLen = std::sqrt(rx * rx + ry * ry + rz * rz + rw * rw);
    if (qLen > 1e-6f) {
        const float inv = 1.0f / qLen;
        rx *= inv; ry *= inv; rz *= inv; rw *= inv;
    } else {
        rx = 0.0f; ry = 0.0f; rz = 0.0f; rw = 1.0f;
    }

    const float tx = m[12];
    const float ty = m[13];
    const float tz = m[14];
    dx = 0.5f * ( tx * rw + ty * rz - tz * ry);
    dy = 0.5f * (-tx * rz + ty * rw + tz * rx);
    dz = 0.5f * ( tx * ry - ty * rx + tz * rw);
    dw = 0.5f * (-tx * rx - ty * ry - tz * rz);
}

} // namespace

/**
 * Volume-preserving Dual Quaternion Skinning (DQS) with strict shortest-path hemisphere
 * sign alignment (`dot(q0, qi) < 0 -> negate qi`) so twisted shoulders, wrists, trunks,
 * and tails never suffer candy-wrapper volume collapse.
 */
extern "C" JNIEXPORT void JNICALL
Java_com_example_engine_model_NativeMathBridge_nativeSkinAndTransformVerticesDqs(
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
    if (verticesArr == nullptr || modelMatrixArr == nullptr || outWorldVertsArr == nullptr || vertexCount <= 0) {
        return;
    }

    const jsize vertsLen = env->GetArrayLength(verticesArr);
    const jsize modelLen = env->GetArrayLength(modelMatrixArr);
    const jsize outLen   = env->GetArrayLength(outWorldVertsArr);
    if (modelLen < 16) return;

    const int safeCount = std::min<int>(vertexCount, std::min<int>(vertsLen / 3, outLen / 3));
    if (safeCount <= 0) return;

    const jsize paletteLen = (skinPaletteArr != nullptr) ? env->GetArrayLength(skinPaletteArr) : 0;
    const jsize jIdxLen    = (jointIndicesArr != nullptr) ? env->GetArrayLength(jointIndicesArr) : 0;
    const jsize jWgtLen    = (jointWeightsArr != nullptr) ? env->GetArrayLength(jointWeightsArr) : 0;
    const int boneLimit    = std::min<int>(std::min<int>(maxBones, 32), static_cast<int>(paletteLen / 16));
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
        if (skinReady) {
            float dqR[32 * 4];
            float dqD[32 * 4];
            for (int b = 0; b < boneLimit; ++b) {
                const int q4 = b * 4;
                mat4ToDualQuat(
                    palette + b * 16,
                    dqR[q4], dqR[q4 + 1], dqR[q4 + 2], dqR[q4 + 3],
                    dqD[q4], dqD[q4 + 1], dqD[q4 + 2], dqD[q4 + 3]
                );
            }

            const int maxBoneIdx = boneLimit - 1;
            for (int i = 0; i < safeCount; ++i) {
                const int v3 = i * 3;
                const float vx = verts[v3];
                const float vy = verts[v3 + 1];
                const float vz = verts[v3 + 2];

                const int jBase = i * 4;
                float brx = 0.0f, bry = 0.0f, brz = 0.0f, brw = 0.0f;
                float bdx = 0.0f, bdy = 0.0f, bdz = 0.0f, bdw = 0.0f;
                float refX = 0.0f, refY = 0.0f, refZ = 0.0f, refW = 1.0f;
                bool hasRef = false;

                for (int k = 0; k < 4; ++k) {
                    const float w = jWgt[jBase + k];
                    if (w > 0.0001f) {
                        int bIdx = static_cast<int>(jIdx[jBase + k]);
                        if (bIdx < 0) bIdx = 0;
                        else if (bIdx > maxBoneIdx) bIdx = maxBoneIdx;
                        const int q4 = bIdx * 4;
                        float qrx = dqR[q4], qry = dqR[q4 + 1], qrz = dqR[q4 + 2], qrw = dqR[q4 + 3];
                        float qdx = dqD[q4], qdy = dqD[q4 + 1], qdz = dqD[q4 + 2], qdw = dqD[q4 + 3];

                        if (!hasRef) {
                            refX = qrx; refY = qry; refZ = qrz; refW = qrw;
                            hasRef = true;
                        } else {
                            const float dot = refX * qrx + refY * qry + refZ * qrz + refW * qrw;
                            if (dot < 0.0f) {
                                qrx = -qrx; qry = -qry; qrz = -qrz; qrw = -qrw;
                                qdx = -qdx; qdy = -qdy; qdz = -qdz; qdw = -qdw;
                            }
                        }
                        brx += qrx * w; bry += qry * w; brz += qrz * w; brw += qrw * w;
                        bdx += qdx * w; bdy += qdy * w; bdz += qdz * w; bdw += qdw * w;
                    }
                }

                float lx = vx, ly = vy, lz = vz;
                const float rLen = std::sqrt(brx * brx + bry * bry + brz * brz + brw * brw);
                if (hasRef && rLen > 1e-6f) {
                    const float invLen = 1.0f / rLen;
                    const float rx = brx * invLen, ry = bry * invLen, rz = brz * invLen, rw = brw * invLen;
                    const float dx = bdx * invLen, dy = bdy * invLen, dz = bdz * invLen, dw = bdw * invLen;

                    // Rotate vertex by unit quaternion r: v' = v + 2 * cross(r.xyz, cross(r.xyz, v) + r.w * v)
                    const float tx = ry * vz - rz * vy + rw * vx;
                    const float ty = rz * vx - rx * vz + rw * vy;
                    const float tz = rx * vy - ry * vx + rw * vz;
                    const float rotX = vx + 2.0f * (ry * tz - rz * ty);
                    const float rotY = vy + 2.0f * (rz * tx - rx * tz);
                    const float rotZ = vz + 2.0f * (rx * ty - ry * tx);

                    // Extract translation: t = 2 * (r.w * d.xyz - d.w * r.xyz + cross(r.xyz, d.xyz))
                    const float trX = 2.0f * (rw * dx - dw * rx + (ry * dz - rz * dy));
                    const float trY = 2.0f * (rw * dy - dw * ry + (rz * dx - rx * dz));
                    const float trZ = 2.0f * (rw * dz - dw * rz + (rx * dy - ry * dx));

                    lx = rotX + trX;
                    ly = rotY + trY;
                    lz = rotZ + trZ;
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
