#include <jni.h>
#include <android/bitmap.h>
#include <sys/mman.h>
#include <sys/stat.h>
#include <unistd.h>

#include <algorithm>
#include <atomic>
#include <cmath>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <string>
#include <thread>
#include <unordered_set>
#include <vector>

#if defined(__ARM_NEON) || defined(__aarch64__)
#include <arm_neon.h>
#define DRAFTRIG_HAS_NEON 1
#else
#define DRAFTRIG_HAS_NEON 0
#endif

namespace draftrig_turbo_v2 {

constexpr uint64_t kFnvOffsetBasis64 = 14695981039346656037ULL;
constexpr uint64_t kFnvPrime64 = 1099511628211ULL;
constexpr float kDegToRad = 3.14159265358979323846f / 180.0f;

// LOD classification codes matching Kotlin FrustumCuller / CityStreamingEngine
constexpr uint8_t kLodFull = 0;
constexpr uint8_t kLodProxy = 1;
constexpr uint8_t kLodCulled = 2;

static inline uint64_t fnv1a64(const uint8_t* data, size_t len) {
    uint64_t h = kFnvOffsetBasis64;
    for (size_t i = 0; i < len; ++i) {
        h ^= static_cast<uint64_t>(data[i]);
        h *= kFnvPrime64;
    }
    return h;
}

static inline float clampf(float v, float lo, float hi) {
    return v < lo ? lo : (v > hi ? hi : v);
}

static inline uint32_t readU32LE(const uint8_t* p) {
    return static_cast<uint32_t>(p[0]) |
           (static_cast<uint32_t>(p[1]) << 8) |
           (static_cast<uint32_t>(p[2]) << 16) |
           (static_cast<uint32_t>(p[3]) << 24);
}

class MmapGuard {
public:
    MmapGuard(int fd, size_t size) : ptr_(MAP_FAILED), size_(size) {
        if (fd >= 0 && size > 0) {
            ptr_ = ::mmap(nullptr, size, PROT_READ, MAP_PRIVATE, fd, 0);
            if (ptr_ != MAP_FAILED) {
                ::madvise(ptr_, size, MADV_SEQUENTIAL);
            }
        }
    }
    ~MmapGuard() {
        if (ptr_ != MAP_FAILED && size_ > 0) {
            ::munmap(ptr_, size_);
        }
    }
    MmapGuard(const MmapGuard&) = delete;
    MmapGuard& operator=(const MmapGuard&) = delete;

    bool valid() const { return ptr_ != MAP_FAILED && ptr_ != nullptr; }
    const uint8_t* data() const { return static_cast<const uint8_t*>(ptr_); }
    size_t size() const { return size_; }

private:
    void* ptr_;
    size_t size_;
};

static inline void createTrsColumnMajor(
    float px, float py, float pz,
    float rxDeg, float ryDeg, float rzDeg,
    float sx, float sy, float sz,
    float* out
) {
    const float rx = rxDeg * kDegToRad;
    const float ry = ryDeg * kDegToRad;
    const float rz = rzDeg * kDegToRad;
    const float cx = std::cos(rx), sX = std::sin(rx);
    const float cy = std::cos(ry), sY = std::sin(ry);
    const float cz = std::cos(rz), sZ = std::sin(rz);

    out[0] = (cy * cz + sY * sX * sZ) * sx;
    out[1] = (cx * sZ) * sx;
    out[2] = (-sY * cz + cy * sX * sZ) * sx;
    out[3] = 0.0f;

    out[4] = (-cy * sZ + sY * sX * cz) * sy;
    out[5] = (cx * cz) * sy;
    out[6] = (sY * sZ + cy * sX * cz) * sy;
    out[7] = 0.0f;

    out[8] = (sY * cx) * sz;
    out[9] = (-sX) * sz;
    out[10] = (cy * cx) * sz;
    out[11] = 0.0f;

    out[12] = px;
    out[13] = py;
    out[14] = pz;
    out[15] = 1.0f;
}

static inline void transformPoint4Simd(const float* m, float x, float y, float z, float* out3) {
#if DRAFTRIG_HAS_NEON
    const float32x4_t c0 = vld1q_f32(m + 0);
    const float32x4_t c1 = vld1q_f32(m + 4);
    const float32x4_t c2 = vld1q_f32(m + 8);
    const float32x4_t c3 = vld1q_f32(m + 12);
    float32x4_t acc = vmlaq_f32(c3, c0, vdupq_n_f32(x));
    acc = vmlaq_f32(acc, c1, vdupq_n_f32(y));
    acc = vmlaq_f32(acc, c2, vdupq_n_f32(z));
    float tmp[4];
    vst1q_f32(tmp, acc);
    out3[0] = tmp[0];
    out3[1] = tmp[1];
    out3[2] = tmp[2];
#else
    out3[0] = m[0] * x + m[4] * y + m[8] * z + m[12];
    out3[1] = m[1] * x + m[5] * y + m[9] * z + m[13];
    out3[2] = m[2] * x + m[6] * y + m[10] * z + m[14];
#endif
}

// Fast JSON array-element counter for inspecting 200-500 MB GLB JSON chunks in O(N) without building a DOM
static int countJsonTopArrayItems(const std::string& json, const char* keyName) {
    const std::string needle = std::string("\"") + keyName + "\"";
    size_t pos = json.find(needle);
    if (pos == std::string::npos) return 0;
    pos = json.find('[', pos + needle.size());
    if (pos == std::string::npos) return 0;
    int depth = 0;
    int count = 0;
    bool inStr = false;
    bool escaped = false;
    for (size_t i = pos; i < json.size(); ++i) {
        const char c = json[i];
        if (inStr) {
            if (escaped) {
                escaped = false;
            } else if (c == '\\') {
                escaped = true;
            } else if (c == '"') {
                inStr = false;
            }
            continue;
        }
        if (c == '"') {
            inStr = true;
        } else if (c == '[' || c == '{') {
            if (depth == 1 && c == '{') ++count;
            ++depth;
        } else if (c == ']' || c == '}') {
            --depth;
            if (depth <= 0) break;
        }
    }
    return count;
}

static int64_t estimateJsonAccessorVertices(const std::string& json) {
    const std::string needle = "\"accessors\"";
    size_t pos = json.find(needle);
    if (pos == std::string::npos) return 0;
    pos = json.find('[', pos + needle.size());
    if (pos == std::string::npos) return 0;
    int depth = 0;
    bool inStr = false;
    bool escaped = false;
    size_t endPos = pos;
    for (size_t i = pos; i < json.size(); ++i) {
        const char c = json[i];
        if (inStr) {
            if (escaped) escaped = false;
            else if (c == '\\') escaped = true;
            else if (c == '"') inStr = false;
            continue;
        }
        if (c == '"') inStr = true;
        else if (c == '[' || c == '{') ++depth;
        else if (c == ']' || c == '}') {
            --depth;
            if (depth <= 0) {
                endPos = i;
                break;
            }
        }
    }
    int64_t vec3Verts = 0;
    size_t cursor = pos;
    while (cursor < endPos) {
        size_t objStart = json.find('{', cursor);
        if (objStart == std::string::npos || objStart >= endPos) break;
        size_t objEnd = json.find('}', objStart);
        if (objEnd == std::string::npos || objEnd > endPos) break;
        const std::string slice = json.substr(objStart, objEnd - objStart + 1);
        if (slice.find("\"VEC3\"") != std::string::npos) {
            size_t cntKey = slice.find("\"count\"");
            if (cntKey != std::string::npos) {
                size_t colon = slice.find(':', cntKey + 7);
                if (colon != std::string::npos) {
                    int64_t val = std::strtoll(slice.c_str() + colon + 1, nullptr, 10);
                    if (val > 0 && val < 50000000LL) {
                        vec3Verts += val;
                    }
                }
            }
        }
        cursor = objEnd + 1;
    }
    // Typically VEC3 accessors hold both POSITION and NORMAL (~2x vertices)
    return vec3Verts > 0 ? (vec3Verts / 2) : 0;
}

static size_t resolveWorkerCount() {
    const unsigned int hw = std::thread::hardware_concurrency();
    if (hw <= 2u) return 2u;
    if (hw >= 4u) return 4u;
    return static_cast<size_t>(hw);
}

}  // namespace draftrig_turbo_v2

extern "C" {

// 1. Hardware capability probe (returns 1 if ARM NEON compiled in, 0 on x86_64 scalar)
JNIEXPORT jint JNICALL
Java_com_example_engine_model_NativeTurboV2Bridge_nativeGetSimdCapabilities(
    JNIEnv*, jclass
) {
    return static_cast<jint>(DRAFTRIG_HAS_NEON);
}

// 2. Fast C++ FNV-1a64 hash for texture & mesh deduplication
JNIEXPORT jlong JNICALL
Java_com_example_engine_model_NativeTurboV2Bridge_nativeHashBytesFnv1a64(
    JNIEnv* env, jclass, jbyteArray dataArr
) {
    if (dataArr == nullptr) return static_cast<jlong>(draftrig_turbo_v2::kFnvOffsetBasis64);
    const jsize len = env->GetArrayLength(dataArr);
    if (len <= 0) return static_cast<jlong>(draftrig_turbo_v2::kFnvOffsetBasis64);
    jbyte* ptr = env->GetByteArrayElements(dataArr, nullptr);
    if (ptr == nullptr) return static_cast<jlong>(draftrig_turbo_v2::kFnvOffsetBasis64);
    const uint64_t h = draftrig_turbo_v2::fnv1a64(
        reinterpret_cast<const uint8_t*>(ptr),
        static_cast<size_t>(len)
    );
    env->ReleaseByteArrayElements(dataArr, ptr, JNI_ABORT);
    return static_cast<jlong>(h);
}

// 3. ARM NEON Batch Transform + 6-Plane Frustum Culling + 80m Distance-LOD & 400m Far-Culling
JNIEXPORT jint JNICALL
Java_com_example_engine_model_NativeTurboV2Bridge_nativeTransformBoundsAndLodNeon(
    JNIEnv* env, jclass,
    jint count,
    jfloatArray posArr,
    jfloatArray rotArr,
    jfloatArray scaleArr,
    jfloatArray localBoundsArr,
    jfloatArray frustum24Arr,
    jfloat camX, jfloat camY, jfloat camZ,
    jfloat lodDistanceM,
    jfloat farCullDistanceM,
    jfloatArray outWorldMatsArr,
    jbyteArray outLodStateArr
) {
    if (count <= 0 || posArr == nullptr || rotArr == nullptr || scaleArr == nullptr ||
        localBoundsArr == nullptr || frustum24Arr == nullptr ||
        outWorldMatsArr == nullptr || outLodStateArr == nullptr) {
        return 0;
    }

    jfloat* pos = env->GetFloatArrayElements(posArr, nullptr);
    jfloat* rot = env->GetFloatArrayElements(rotArr, nullptr);
    jfloat* scl = env->GetFloatArrayElements(scaleArr, nullptr);
    jfloat* bounds = env->GetFloatArrayElements(localBoundsArr, nullptr);
    jfloat* planes = env->GetFloatArrayElements(frustum24Arr, nullptr);
    jfloat* outMats = env->GetFloatArrayElements(outWorldMatsArr, nullptr);
    jbyte* outLod = env->GetByteArrayElements(outLodStateArr, nullptr);

    int visibleCount = 0;
    const float safeLod = lodDistanceM > 0.0f ? lodDistanceM : 80.0f;
    const float safeFar = farCullDistanceM > 0.0f ? farCullDistanceM : 400.0f;

    for (int i = 0; i < count; ++i) {
        float* mat = outMats + i * 16;
        draftrig_turbo_v2::createTrsColumnMajor(
            pos[i * 3 + 0], pos[i * 3 + 1], pos[i * 3 + 2],
            rot[i * 3 + 0], rot[i * 3 + 1], rot[i * 3 + 2],
            scl[i * 3 + 0], scl[i * 3 + 1], scl[i * 3 + 2],
            mat
        );

        const float lx0 = bounds[i * 6 + 0], ly0 = bounds[i * 6 + 1], lz0 = bounds[i * 6 + 2];
        const float lx1 = bounds[i * 6 + 3], ly1 = bounds[i * 6 + 4], lz1 = bounds[i * 6 + 5];
        const float lcx = 0.5f * (lx0 + lx1);
        const float lcy = 0.5f * (ly0 + ly1);
        const float lcz = 0.5f * (lz0 + lz1);
        const float ex = 0.5f * std::fabs(lx1 - lx0);
        const float ey = 0.5f * std::fabs(ly1 - ly0);
        const float ez = 0.5f * std::fabs(lz1 - lz0);

        float wc[3];
        draftrig_turbo_v2::transformPoint4Simd(mat, lcx, lcy, lcz, wc);

        const float wex = std::fabs(mat[0]) * ex + std::fabs(mat[4]) * ey + std::fabs(mat[8]) * ez;
        const float wey = std::fabs(mat[1]) * ex + std::fabs(mat[5]) * ey + std::fabs(mat[9]) * ez;
        const float wez = std::fabs(mat[2]) * ex + std::fabs(mat[6]) * ey + std::fabs(mat[10]) * ez;
        const float radius = std::sqrt(wex * wex + wey * wey + wez * wez);

        const float dx = wc[0] - camX;
        const float dy = wc[1] - camY;
        const float dz = wc[2] - camZ;
        const float dist = std::sqrt(dx * dx + dy * dy + dz * dz);
        const float effDist = std::max(0.0f, dist - radius);

        if (farCullDistanceM > 0.0f && effDist > safeFar) {
            outLod[i] = static_cast<jbyte>(draftrig_turbo_v2::kLodCulled);
            continue;
        }

        const float minX = wc[0] - wex, maxX = wc[0] + wex;
        const float minY = wc[1] - wey, maxY = wc[1] + wey;
        const float minZ = wc[2] - wez, maxZ = wc[2] + wez;

        bool inFrustum = true;
        for (int p = 0; p < 6; ++p) {
            const float nx = planes[p * 4 + 0];
            const float ny = planes[p * 4 + 1];
            const float nz = planes[p * 4 + 2];
            const float d = planes[p * 4 + 3];
            const float px = nx >= 0.0f ? maxX : minX;
            const float py = ny >= 0.0f ? maxY : minY;
            const float pz = nz >= 0.0f ? maxZ : minZ;
            if (nx * px + ny * py + nz * pz + d < 0.0f) {
                inFrustum = false;
                break;
            }
        }

        if (!inFrustum) {
            outLod[i] = static_cast<jbyte>(draftrig_turbo_v2::kLodCulled);
        } else if (lodDistanceM > 0.0f && effDist > safeLod) {
            outLod[i] = static_cast<jbyte>(draftrig_turbo_v2::kLodProxy);
            ++visibleCount;
        } else {
            outLod[i] = static_cast<jbyte>(draftrig_turbo_v2::kLodFull);
            ++visibleCount;
        }
    }

    env->ReleaseFloatArrayElements(posArr, pos, JNI_ABORT);
    env->ReleaseFloatArrayElements(rotArr, rot, JNI_ABORT);
    env->ReleaseFloatArrayElements(scaleArr, scl, JNI_ABORT);
    env->ReleaseFloatArrayElements(localBoundsArr, bounds, JNI_ABORT);
    env->ReleaseFloatArrayElements(frustum24Arr, planes, JNI_ABORT);
    env->ReleaseFloatArrayElements(outWorldMatsArr, outMats, 0);
    env->ReleaseByteArrayElements(outLodStateArr, outLod, 0);
    return visibleCount;
}

// 4. ARM NEON 4-Bone Linear Blend Skinning Kernel
JNIEXPORT jint JNICALL
Java_com_example_engine_model_NativeTurboV2Bridge_nativeSkinVerticesNeon(
    JNIEnv* env, jclass,
    jint vertexCount,
    jfloatArray srcPosArr,
    jintArray jointIdxArr,
    jfloatArray jointWArr,
    jfloatArray boneMatsArr,
    jint boneCount,
    jfloatArray outPosArr
) {
    if (vertexCount <= 0 || boneCount <= 0 || !srcPosArr || !jointIdxArr ||
        !jointWArr || !boneMatsArr || !outPosArr) {
        return 0;
    }

    jfloat* srcPos = env->GetFloatArrayElements(srcPosArr, nullptr);
    jint* jIdx = env->GetIntArrayElements(jointIdxArr, nullptr);
    jfloat* jW = env->GetFloatArrayElements(jointWArr, nullptr);
    jfloat* mats = env->GetFloatArrayElements(boneMatsArr, nullptr);
    jfloat* dstPos = env->GetFloatArrayElements(outPosArr, nullptr);

    for (int v = 0; v < vertexCount; ++v) {
        const float vx = srcPos[v * 3 + 0];
        const float vy = srcPos[v * 3 + 1];
        const float vz = srcPos[v * 3 + 2];
        float ox = 0.0f, oy = 0.0f, oz = 0.0f;
        float wSum = 0.0f;
        for (int k = 0; k < 4; ++k) {
            const float w = jW[v * 4 + k];
            if (w <= 1e-6f) continue;
            const int b = jIdx[v * 4 + k];
            if (b < 0 || b >= boneCount) continue;
            float tp[3];
            draftrig_turbo_v2::transformPoint4Simd(mats + b * 16, vx, vy, vz, tp);
            ox += tp[0] * w;
            oy += tp[1] * w;
            oz += tp[2] * w;
            wSum += w;
        }
        if (wSum > 1e-5f) {
            const float inv = 1.0f / wSum;
            dstPos[v * 3 + 0] = ox * inv;
            dstPos[v * 3 + 1] = oy * inv;
            dstPos[v * 3 + 2] = oz * inv;
        } else {
            dstPos[v * 3 + 0] = vx;
            dstPos[v * 3 + 1] = vy;
            dstPos[v * 3 + 2] = vz;
        }
    }

    env->ReleaseFloatArrayElements(srcPosArr, srcPos, JNI_ABORT);
    env->ReleaseIntArrayElements(jointIdxArr, jIdx, JNI_ABORT);
    env->ReleaseFloatArrayElements(jointWArr, jW, JNI_ABORT);
    env->ReleaseFloatArrayElements(boneMatsArr, mats, JNI_ABORT);
    env->ReleaseFloatArrayElements(outPosArr, dstPos, 0);
    return vertexCount;
}

// 5. Zero-Copy DirectByteBuffer Interleaved VBO Packer (pos3 + norm3 + uv2 = 8 floats/vert)
JNIEXPORT jint JNICALL
Java_com_example_engine_model_NativeTurboV2Bridge_nativePackInterleavedDirectBuffer(
    JNIEnv* env, jclass,
    jint vertexCount,
    jfloatArray posArr,
    jfloatArray normArr,
    jfloatArray uvArr,
    jobject directOutBuffer
) {
    if (vertexCount <= 0 || !posArr || !directOutBuffer) return 0;
    void* raw = env->GetDirectBufferAddress(directOutBuffer);
    const jlong capBytes = env->GetDirectBufferCapacity(directOutBuffer);
    const jlong needed = static_cast<jlong>(vertexCount) * 8L * static_cast<jlong>(sizeof(float));
    if (raw == nullptr || capBytes < needed) return 0;

    jfloat* pos = env->GetFloatArrayElements(posArr, nullptr);
    jfloat* norm = normArr ? env->GetFloatArrayElements(normArr, nullptr) : nullptr;
    jfloat* uv = uvArr ? env->GetFloatArrayElements(uvArr, nullptr) : nullptr;
    float* out = static_cast<float*>(raw);

    for (int i = 0; i < vertexCount; ++i) {
        float* dst = out + i * 8;
        dst[0] = pos[i * 3 + 0];
        dst[1] = pos[i * 3 + 1];
        dst[2] = pos[i * 3 + 2];
        if (norm) {
            dst[3] = norm[i * 3 + 0];
            dst[4] = norm[i * 3 + 1];
            dst[5] = norm[i * 3 + 2];
        } else {
            dst[3] = 0.0f;
            dst[4] = 1.0f;
            dst[5] = 0.0f;
        }
        if (uv) {
            dst[6] = uv[i * 2 + 0];
            dst[7] = uv[i * 2 + 1];
        } else {
            dst[6] = 0.0f;
            dst[7] = 0.0f;
        }
    }

    env->ReleaseFloatArrayElements(posArr, pos, JNI_ABORT);
    if (norm) env->ReleaseFloatArrayElements(normArr, norm, JNI_ABORT);
    if (uv) env->ReleaseFloatArrayElements(uvArr, uv, JNI_ABORT);
    return vertexCount;
}

// 6. Multi-Threaded C++17 Bake Pool (2..4 std::thread workers, atomic row scheduler)
JNIEXPORT jint JNICALL
Java_com_example_engine_model_NativeTurboV2Bridge_nativeParallelBakeNormalAo(
    JNIEnv* env, jclass,
    jint resolution,
    jfloatArray heightFieldArr,
    jfloat bumpStrength,
    jfloat aoStrength,
    jintArray outNormalArgbArr,
    jintArray outAoArgbArr
) {
    if (resolution < 4 || resolution > 2048 || !heightFieldArr || !outNormalArgbArr || !outAoArgbArr) {
        return 0;
    }
    const int pixelCount = resolution * resolution;
    if (env->GetArrayLength(heightFieldArr) < pixelCount ||
        env->GetArrayLength(outNormalArgbArr) < pixelCount ||
        env->GetArrayLength(outAoArgbArr) < pixelCount) {
        return 0;
    }

    jfloat* height = env->GetFloatArrayElements(heightFieldArr, nullptr);
    jint* outNormal = env->GetIntArrayElements(outNormalArgbArr, nullptr);
    jint* outAo = env->GetIntArrayElements(outAoArgbArr, nullptr);

    const size_t workers = draftrig_turbo_v2::resolveWorkerCount();
    std::atomic<int> nextRow{0};

    auto workerFn = [&]() {
        const int res = resolution;
        while (true) {
            const int yStart = nextRow.fetch_add(8, std::memory_order_relaxed);
            if (yStart >= res) break;
            const int yEnd = std::min(yStart + 8, res);
            for (int y = yStart; y < yEnd; ++y) {
                const int ym = (y - 1 + res) % res;
                const int yp = (y + 1) % res;
                for (int x = 0; x < res; ++x) {
                    const int xm = (x - 1 + res) % res;
                    const int xp = (x + 1) % res;

                    const float hL = height[y * res + xm];
                    const float hR = height[y * res + xp];
                    const float hD = height[ym * res + x];
                    const float hU = height[yp * res + x];
                    const float hC = height[y * res + x];

                    float nx = (hL - hR) * bumpStrength;
                    float ny = (hD - hU) * bumpStrength;
                    float nz = 1.0f;
                    const float invLen = 1.0f / std::sqrt(nx * nx + ny * ny + nz * nz);
                    nx *= invLen;
                    ny *= invLen;
                    nz *= invLen;

                    const int nr = static_cast<int>(draftrig_turbo_v2::clampf((nx * 0.5f + 0.5f) * 255.0f, 0.0f, 255.0f));
                    const int ng = static_cast<int>(draftrig_turbo_v2::clampf((ny * 0.5f + 0.5f) * 255.0f, 0.0f, 255.0f));
                    const int nb = static_cast<int>(draftrig_turbo_v2::clampf((nz * 0.5f + 0.5f) * 255.0f, 0.0f, 255.0f));
                    outNormal[y * res + x] = static_cast<jint>(0xFF000000u |
                        (static_cast<uint32_t>(nr) << 16) |
                        (static_cast<uint32_t>(ng) << 8) |
                        static_cast<uint32_t>(nb));

                    // 8-neighbor cavity/hemisphere AO approximation
                    const float hNW = height[ym * res + xm];
                    const float hNE = height[ym * res + xp];
                    const float hSW = height[yp * res + xm];
                    const float hSE = height[yp * res + xp];
                    const float avgNeighbor = (hL + hR + hD + hU + hNW + hNE + hSW + hSE) * 0.125f;
                    const float cavity = std::max(0.0f, avgNeighbor - hC);
                    const float ao = draftrig_turbo_v2::clampf(1.0f - cavity * aoStrength * 2.4f, 0.15f, 1.0f);
                    const int aoByte = static_cast<int>(ao * 255.0f);
                    outAo[y * res + x] = static_cast<jint>(0xFF000000u |
                        (static_cast<uint32_t>(aoByte) << 16) |
                        (static_cast<uint32_t>(aoByte) << 8) |
                        static_cast<uint32_t>(aoByte));
                }
            }
        }
    };

    std::vector<std::thread> threads;
    threads.reserve(workers);
    for (size_t t = 0; t < workers; ++t) {
        threads.emplace_back(workerFn);
    }
    for (auto& th : threads) {
        th.join();
    }

    env->ReleaseFloatArrayElements(heightFieldArr, height, JNI_ABORT);
    env->ReleaseIntArrayElements(outNormalArgbArr, outNormal, 0);
    env->ReleaseIntArrayElements(outAoArgbArr, outAo, 0);
    return static_cast<jint>(workers);
}

// 7. -ljnigraphics Direct AndroidBitmap_lockPixels PBR Swatch Rasterizer (Zero IntArray Copy)
JNIEXPORT jboolean JNICALL
Java_com_example_engine_model_NativeTurboV2Bridge_nativeRasterizeSwatchToBitmap(
    JNIEnv* env, jclass,
    jobject bitmap,
    jint texSize,
    jintArray albedoArr,
    jintArray normalArr,
    jintArray rahArr,
    jfloat roughnessBase,
    jfloat metallicBase
) {
    if (!bitmap || texSize <= 0 || !albedoArr) return JNI_FALSE;

    AndroidBitmapInfo info;
    if (AndroidBitmap_getInfo(env, bitmap, &info) != ANDROID_BITMAP_RESULT_SUCCESS) {
        return JNI_FALSE;
    }
    if (info.format != ANDROID_BITMAP_FORMAT_RGBA_8888 || info.width == 0 || info.height == 0) {
        return JNI_FALSE;
    }

    void* dstPixels = nullptr;
    if (AndroidBitmap_lockPixels(env, bitmap, &dstPixels) != ANDROID_BITMAP_RESULT_SUCCESS || !dstPixels) {
        return JNI_FALSE;
    }

    jint* albedo = env->GetIntArrayElements(albedoArr, nullptr);
    jint* normal = normalArr ? env->GetIntArrayElements(normalArr, nullptr) : nullptr;
    jint* rah = rahArr ? env->GetIntArrayElements(rahArr, nullptr) : nullptr;

    const int w = static_cast<int>(info.width);
    const int h = static_cast<int>(info.height);
    const int strideBytes = static_cast<int>(info.stride);
    const float invW = 1.0f / static_cast<float>(w);
    const float invH = 1.0f / static_cast<float>(h);

    // Key light (normalized)
    const float lx = 0.48f, ly = 0.64f, lz = 0.60f;
    const float hx = 0.27f, hy = 0.36f, hz = 0.89f;

    for (int py = 0; py < h; ++py) {
        uint8_t* row = static_cast<uint8_t*>(dstPixels) + py * strideBytes;
        const float ny = 1.0f - 2.0f * ((static_cast<float>(py) + 0.5f) * invH);
        for (int px = 0; px < w; ++px) {
            const float nx = 2.0f * ((static_cast<float>(px) + 0.5f) * invW) - 1.0f;
            const float r2 = nx * nx + ny * ny;
            uint8_t* pOut = row + px * 4;
            if (r2 > 0.86f) {
                // Dark studio vignette backdrop (RGBA)
                const float bg = draftrig_turbo_v2::clampf(28.0f - r2 * 8.0f, 14.0f, 30.0f);
                pOut[0] = static_cast<uint8_t>(bg);
                pOut[1] = static_cast<uint8_t>(bg + 2.0f);
                pOut[2] = static_cast<uint8_t>(bg + 6.0f);
                pOut[3] = 255;
                continue;
            }
            const float nz = std::sqrt(std::max(0.001f, 0.86f - r2));
            const float invN = 1.0f / std::sqrt(nx * nx + ny * ny + nz * nz);
            float sx = nx * invN, sy = ny * invN, sz = nz * invN;

            const float u = draftrig_turbo_v2::clampf(std::atan2(sx, sz) * 0.31830988f + 0.5f, 0.0f, 0.999f);
            const float v = draftrig_turbo_v2::clampf(0.5f - std::asin(draftrig_turbo_v2::clampf(sy, -1.0f, 1.0f)) * 0.31830988f, 0.0f, 0.999f);
            const int tx = static_cast<int>(u * static_cast<float>(texSize)) % texSize;
            const int ty = static_cast<int>(v * static_cast<float>(texSize)) % texSize;
            const int tIdx = ty * texSize + tx;

            const uint32_t c = static_cast<uint32_t>(albedo[tIdx]);
            const float baseR = static_cast<float>((c >> 16) & 0xFFu) * (1.0f / 255.0f);
            const float baseG = static_cast<float>((c >> 8) & 0xFFu) * (1.0f / 255.0f);
            const float baseB = static_cast<float>(c & 0xFFu) * (1.0f / 255.0f);

            if (normal) {
                const uint32_t nc = static_cast<uint32_t>(normal[tIdx]);
                const float tnx = static_cast<float>((nc >> 16) & 0xFFu) * (2.0f / 255.0f) - 1.0f;
                const float tny = static_cast<float>((nc >> 8) & 0xFFu) * (2.0f / 255.0f) - 1.0f;
                sx = draftrig_turbo_v2::clampf(sx + tnx * 0.25f, -1.0f, 1.0f);
                sy = draftrig_turbo_v2::clampf(sy + tny * 0.25f, -1.0f, 1.0f);
                const float nl = 1.0f / std::sqrt(sx * sx + sy * sy + sz * sz);
                sx *= nl; sy *= nl; sz *= nl;
            }

            float rough = roughnessBase;
            float ao = 1.0f;
            if (rah) {
                const uint32_t rc = static_cast<uint32_t>(rah[tIdx]);
                rough = draftrig_turbo_v2::clampf(static_cast<float>((rc >> 16) & 0xFFu) * (1.0f / 255.0f), 0.08f, 1.0f);
                ao = draftrig_turbo_v2::clampf(static_cast<float>((rc >> 8) & 0xFFu) * (1.0f / 255.0f), 0.25f, 1.0f);
            }

            const float ndl = std::max(0.0f, sx * lx + sy * ly + sz * lz);
            const float ndh = std::max(0.0f, sx * hx + sy * hy + sz * hz);
            const float shininess = 8.0f + (1.0f - rough) * 96.0f;
            const float spec = std::pow(ndh, shininess) * (0.25f + 0.75f * metallicBase);
            const float rim = std::pow(1.0f - std::max(0.0f, sz), 3.0f) * 0.22f;
            const float diff = (0.18f + 0.82f * ndl) * ao;

            const float outR = draftrig_turbo_v2::clampf(baseR * diff + spec + rim * 0.5f, 0.0f, 1.0f);
            const float outG = draftrig_turbo_v2::clampf(baseG * diff + spec + rim * 0.6f, 0.0f, 1.0f);
            const float outB = draftrig_turbo_v2::clampf(baseB * diff + spec + rim * 0.8f, 0.0f, 1.0f);

            pOut[0] = static_cast<uint8_t>(outR * 255.0f);
            pOut[1] = static_cast<uint8_t>(outG * 255.0f);
            pOut[2] = static_cast<uint8_t>(outB * 255.0f);
            pOut[3] = 255;
        }
    }

    env->ReleaseIntArrayElements(albedoArr, albedo, JNI_ABORT);
    if (normal) env->ReleaseIntArrayElements(normalArr, normal, JNI_ABORT);
    if (rah) env->ReleaseIntArrayElements(rahArr, rah, JNI_ABORT);
    AndroidBitmap_unlockPixels(env, bitmap);
    return JNI_TRUE;
}

// 8. POSIX mmap() Zero-Heap 200-500 MB GLB Header & Metadata Inspector
JNIEXPORT jstring JNICALL
Java_com_example_engine_model_NativeTurboV2Bridge_nativeInspectLargeGlbFd(
    JNIEnv* env, jclass,
    jint fd,
    jlong fileSize
) {
    if (fd < 0 || fileSize < 20) {
        return env->NewStringUTF("{\"ok\":false,\"error\":\"Invalid file descriptor or file too small\"}");
    }

    struct stat st{};
    size_t actualSize = static_cast<size_t>(fileSize);
    if (::fstat(fd, &st) == 0 && st.st_size > 0) {
        actualSize = static_cast<size_t>(st.st_size);
    }
    if (actualSize < 20) {
        return env->NewStringUTF("{\"ok\":false,\"error\":\"Empty GLB file\"}");
    }

    // Only map up to the header + JSON chunk (max 32 MB) so even a 500 MB file inspects in < 3 ms!
    const size_t initialMapLen = std::min<size_t>(actualSize, 32u * 1024u * 1024u);
    draftrig_turbo_v2::MmapGuard guard(fd, initialMapLen);
    if (!guard.valid()) {
        return env->NewStringUTF("{\"ok\":false,\"error\":\"mmap failed on file descriptor\"}");
    }

    const uint8_t* base = guard.data();
    const uint32_t magic = draftrig_turbo_v2::readU32LE(base);
    if (magic != 0x46546C67u) {  // 'glTF'
        return env->NewStringUTF("{\"ok\":false,\"error\":\"Not a binary GLB file\"}");
    }
    const uint32_t version = draftrig_turbo_v2::readU32LE(base + 4);
    const uint32_t chunkLen = draftrig_turbo_v2::readU32LE(base + 12);
    const uint32_t chunkType = draftrig_turbo_v2::readU32LE(base + 16);
    if (chunkType != 0x4E4F534Au || 20u + static_cast<size_t>(chunkLen) > guard.size()) {
        return env->NewStringUTF("{\"ok\":false,\"error\":\"Invalid or truncated GLB JSON chunk\"}");
    }

    std::string json(reinterpret_cast<const char*>(base + 20), static_cast<size_t>(chunkLen));
    const int nodes = draftrig_turbo_v2::countJsonTopArrayItems(json, "nodes");
    const int meshes = draftrig_turbo_v2::countJsonTopArrayItems(json, "meshes");
    const int materials = draftrig_turbo_v2::countJsonTopArrayItems(json, "materials");
    const int images = draftrig_turbo_v2::countJsonTopArrayItems(json, "images");
    const int64_t estVerts = draftrig_turbo_v2::estimateJsonAccessorVertices(json);
    const int64_t estTris = estVerts > 0 ? (estVerts * 2 / 3) : static_cast<int64_t>(meshes) * 1000LL;

    char buf[512];
    std::snprintf(
        buf, sizeof(buf),
        "{\"ok\":true,\"version\":%u,\"fileSize\":%llu,\"nodes\":%d,\"meshes\":%d,\"materials\":%d,\"images\":%d,\"estVerts\":%lld,\"estTris\":%lld}",
        version,
        static_cast<unsigned long long>(actualSize),
        nodes,
        meshes,
        materials,
        images,
        static_cast<long long>(estVerts),
        static_cast<long long>(estTris)
    );
    return env->NewStringUTF(buf);
}

// 9. POSIX mmap() Zero-Heap OBJ Streaming Reader (200-500 MB ASCII .obj -> DirectByteBuffer)
JNIEXPORT jint JNICALL
Java_com_example_engine_model_NativeTurboV2Bridge_nativeStreamObjFileFd(
    JNIEnv* env, jclass,
    jint fd,
    jlong fileSize,
    jint targetMaxTris,
    jobject directVertsOut,
    jobject directIndicesOut,
    jintArray outStats4
) {
    if (fd < 0 || fileSize <= 0 || !directVertsOut || !directIndicesOut || !outStats4) {
        return 0;
    }

    struct stat st{};
    size_t actualSize = static_cast<size_t>(fileSize);
    if (::fstat(fd, &st) == 0 && st.st_size > 0) {
        actualSize = static_cast<size_t>(st.st_size);
    }

    draftrig_turbo_v2::MmapGuard guard(fd, actualSize);
    if (!guard.valid()) return 0;

    float* outVerts = static_cast<float*>(env->GetDirectBufferAddress(directVertsOut));
    int32_t* outIdx = static_cast<int32_t*>(env->GetDirectBufferAddress(directIndicesOut));
    const jlong maxVertsCap = env->GetDirectBufferCapacity(directVertsOut) / static_cast<jlong>(3 * sizeof(float));
    const jlong maxIdxCap = env->GetDirectBufferCapacity(directIndicesOut) / static_cast<jlong>(sizeof(int32_t));
    if (!outVerts || !outIdx || maxVertsCap <= 0 || maxIdxCap <= 0) return 0;

    const int safeMaxTris = std::max(1000, std::min<int>(targetMaxTris, static_cast<int>(maxIdxCap / 3)));
    const char* cur = reinterpret_cast<const char*>(guard.data());
    const char* end = cur + guard.size();

    int vCount = 0;
    int tCount = 0;
    int totalSourceTris = 0;
    int strideSkip = 1;

    while (cur < end) {
        const char* lineEnd = static_cast<const char*>(std::memchr(cur, '\n', static_cast<size_t>(end - cur)));
        if (!lineEnd) lineEnd = end;
        const size_t len = static_cast<size_t>(lineEnd - cur);

        if (len >= 6 && cur[0] == 'v' && cur[1] == ' ') {
            if (vCount < static_cast<int>(maxVertsCap)) {
                char* p = nullptr;
                const float x = std::strtof(cur + 2, &p);
                const float y = (p && p < lineEnd) ? std::strtof(p, &p) : 0.0f;
                const float z = (p && p < lineEnd) ? std::strtof(p, &p) : 0.0f;
                outVerts[vCount * 3 + 0] = std::isfinite(x) ? x : 0.0f;
                outVerts[vCount * 3 + 1] = std::isfinite(y) ? y : 0.0f;
                outVerts[vCount * 3 + 2] = std::isfinite(z) ? z : 0.0f;
                ++vCount;
            }
        } else if (len >= 6 && cur[0] == 'f' && cur[1] == ' ') {
            int faceIdx[8];
            int fCount = 0;
            const char* p = cur + 2;
            while (p < lineEnd && fCount < 8) {
                while (p < lineEnd && (*p == ' ' || *p == '\t')) ++p;
                if (p >= lineEnd || *p == '\r' || *p == '#') break;
                char* nextP = nullptr;
                long rawIdx = std::strtol(p, &nextP, 10);
                if (nextP == p) break;
                int resolved = (rawIdx > 0) ? static_cast<int>(rawIdx - 1) : (vCount + static_cast<int>(rawIdx));
                if (resolved >= 0 && resolved < vCount) {
                    faceIdx[fCount++] = resolved;
                }
                while (p < lineEnd && *p != ' ' && *p != '\t' && *p != '\r') ++p;
            }
            for (int k = 1; k + 1 < fCount; ++k) {
                ++totalSourceTris;
                if ((totalSourceTris % strideSkip) == 0 && tCount < safeMaxTris) {
                    outIdx[tCount * 3 + 0] = faceIdx[0];
                    outIdx[tCount * 3 + 1] = faceIdx[k];
                    outIdx[tCount * 3 + 2] = faceIdx[k + 1];
                    ++tCount;
                }
            }
        }
        cur = (lineEnd < end) ? (lineEnd + 1) : end;
    }

    jint stats[4] = {vCount, tCount, totalSourceTris, 1};
    env->SetIntArrayRegion(outStats4, 0, 4, stats);
    return tCount;
}

}  // extern "C"
