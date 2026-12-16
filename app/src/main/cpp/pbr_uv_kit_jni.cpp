#include <jni.h>
#include <android/bitmap.h>
#include <cstdint>
#include <vector>

#include "pbr_uv_kit.h"

namespace {

bool validateArgb8888Bitmap(JNIEnv* env, jobject bitmap, AndroidBitmapInfo* outInfo) {
    if (!bitmap || !outInfo) return false;
    if (AndroidBitmap_getInfo(env, bitmap, outInfo) != ANDROID_BITMAP_RESULT_SUCCESS) {
        return false;
    }
    return outInfo->format == ANDROID_BITMAP_FORMAT_RGBA_8888 &&
           outInfo->width >= 2 && outInfo->height >= 2;
}

}  // namespace

extern "C" JNIEXPORT jboolean JNICALL
Java_com_example_engine_gl_NativePbrUvKitBridge_nativeGeneratePbrMapsBitmaps(
    JNIEnv* env,
    jobject /*thiz*/,
    jobject albedoBitmap,
    jfloat bumpStrength,
    jfloat roughnessBias,
    jobject outHeightBitmap,
    jobject outNormalBitmap,
    jobject outRoughnessBitmap
) {
    AndroidBitmapInfo aInfo{}, hInfo{}, nInfo{}, rInfo{};
    if (!validateArgb8888Bitmap(env, albedoBitmap, &aInfo) ||
        !validateArgb8888Bitmap(env, outHeightBitmap, &hInfo) ||
        !validateArgb8888Bitmap(env, outNormalBitmap, &nInfo) ||
        !validateArgb8888Bitmap(env, outRoughnessBitmap, &rInfo)) {
        return JNI_FALSE;
    }
    if (aInfo.width != hInfo.width || aInfo.height != hInfo.height ||
        aInfo.width != nInfo.width || aInfo.height != nInfo.height ||
        aInfo.width != rInfo.width || aInfo.height != rInfo.height) {
        return JNI_FALSE;
    }

    void* aPtr = nullptr;
    void* hPtr = nullptr;
    void* nPtr = nullptr;
    void* rPtr = nullptr;
    if (AndroidBitmap_lockPixels(env, albedoBitmap, &aPtr) != ANDROID_BITMAP_RESULT_SUCCESS) return JNI_FALSE;
    if (AndroidBitmap_lockPixels(env, outHeightBitmap, &hPtr) != ANDROID_BITMAP_RESULT_SUCCESS) {
        AndroidBitmap_unlockPixels(env, albedoBitmap);
        return JNI_FALSE;
    }
    if (AndroidBitmap_lockPixels(env, outNormalBitmap, &nPtr) != ANDROID_BITMAP_RESULT_SUCCESS) {
        AndroidBitmap_unlockPixels(env, outHeightBitmap);
        AndroidBitmap_unlockPixels(env, albedoBitmap);
        return JNI_FALSE;
    }
    if (AndroidBitmap_lockPixels(env, outRoughnessBitmap, &rPtr) != ANDROID_BITMAP_RESULT_SUCCESS) {
        AndroidBitmap_unlockPixels(env, outNormalBitmap);
        AndroidBitmap_unlockPixels(env, outHeightBitmap);
        AndroidBitmap_unlockPixels(env, albedoBitmap);
        return JNI_FALSE;
    }

    const bool ok = draftrig::generatePbrMapsFromAlbedo(
        static_cast<int>(aInfo.width),
        static_cast<int>(aInfo.height),
        reinterpret_cast<const uint32_t*>(aPtr),
        static_cast<float>(bumpStrength),
        static_cast<float>(roughnessBias),
        /*isRgbaBytes=*/true,
        reinterpret_cast<uint32_t*>(hPtr),
        reinterpret_cast<uint32_t*>(nPtr),
        reinterpret_cast<uint32_t*>(rPtr)
    );

    AndroidBitmap_unlockPixels(env, outRoughnessBitmap);
    AndroidBitmap_unlockPixels(env, outNormalBitmap);
    AndroidBitmap_unlockPixels(env, outHeightBitmap);
    AndroidBitmap_unlockPixels(env, albedoBitmap);
    return ok ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_example_engine_gl_NativePbrUvKitBridge_nativeGeneratePbrMapsArgb(
    JNIEnv* env,
    jobject /*thiz*/,
    jint width,
    jint height,
    jintArray albedoArgb,
    jfloat bumpStrength,
    jfloat roughnessBias,
    jintArray outHeightArgb,
    jintArray outNormalArgb,
    jintArray outRoughnessArgb
) {
    if (width < 2 || height < 2 || !albedoArgb || !outHeightArgb || !outNormalArgb || !outRoughnessArgb) {
        return JNI_FALSE;
    }
    const jsize count = static_cast<jsize>(static_cast<int64_t>(width) * static_cast<int64_t>(height));
    if (env->GetArrayLength(albedoArgb) < count ||
        env->GetArrayLength(outHeightArgb) < count ||
        env->GetArrayLength(outNormalArgb) < count ||
        env->GetArrayLength(outRoughnessArgb) < count) {
        return JNI_FALSE;
    }

    jint* aPtr = env->GetIntArrayElements(albedoArgb, nullptr);
    jint* hPtr = env->GetIntArrayElements(outHeightArgb, nullptr);
    jint* nPtr = env->GetIntArrayElements(outNormalArgb, nullptr);
    jint* rPtr = env->GetIntArrayElements(outRoughnessArgb, nullptr);
    if (!aPtr || !hPtr || !nPtr || !rPtr) {
        if (aPtr) env->ReleaseIntArrayElements(albedoArgb, aPtr, JNI_ABORT);
        if (hPtr) env->ReleaseIntArrayElements(outHeightArgb, hPtr, JNI_ABORT);
        if (nPtr) env->ReleaseIntArrayElements(outNormalArgb, nPtr, JNI_ABORT);
        if (rPtr) env->ReleaseIntArrayElements(outRoughnessArgb, rPtr, JNI_ABORT);
        return JNI_FALSE;
    }

    const bool ok = draftrig::generatePbrMapsFromAlbedo(
        static_cast<int>(width),
        static_cast<int>(height),
        reinterpret_cast<const uint32_t*>(aPtr),
        static_cast<float>(bumpStrength),
        static_cast<float>(roughnessBias),
        /*isRgbaBytes=*/false,
        reinterpret_cast<uint32_t*>(hPtr),
        reinterpret_cast<uint32_t*>(nPtr),
        reinterpret_cast<uint32_t*>(rPtr)
    );

    env->ReleaseIntArrayElements(albedoArgb, aPtr, JNI_ABORT);
    env->ReleaseIntArrayElements(outHeightArgb, hPtr, ok ? 0 : JNI_ABORT);
    env->ReleaseIntArrayElements(outNormalArgb, nPtr, ok ? 0 : JNI_ABORT);
    env->ReleaseIntArrayElements(outRoughnessArgb, rPtr, ok ? 0 : JNI_ABORT);
    return ok ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_example_engine_gl_NativePbrUvKitBridge_nativeRasterizeUvPaintKitBitmaps(
    JNIEnv* env,
    jobject /*thiz*/,
    jint resolution,
    jfloatArray positions,
    jfloatArray normals,
    jfloatArray uvs,
    jfloatArray vertexColors,
    jboolean useVertexColors,
    jintArray indices,
    jint baseColorArgb,
    jint gutterPx,
    jboolean flipV,
    jobject outTargetColorBitmap,
    jobject outEdgeGuideBitmap
) {
    if (resolution < 64 || !uvs || !indices || !outTargetColorBitmap || !outEdgeGuideBitmap) {
        return -1;
    }
    AndroidBitmapInfo tInfo{}, eInfo{};
    if (!validateArgb8888Bitmap(env, outTargetColorBitmap, &tInfo) ||
        !validateArgb8888Bitmap(env, outEdgeGuideBitmap, &eInfo) ||
        static_cast<int>(tInfo.width) != resolution || static_cast<int>(tInfo.height) != resolution ||
        static_cast<int>(eInfo.width) != resolution || static_cast<int>(eInfo.height) != resolution) {
        return -1;
    }

    const jsize uvLen = env->GetArrayLength(uvs);
    const jsize idxLen = env->GetArrayLength(indices);
    const int vertexCount = static_cast<int>(uvLen / 2);
    if (vertexCount < 3 || idxLen < 3) return -1;

    jfloat* posPtr = positions ? env->GetFloatArrayElements(positions, nullptr) : nullptr;
    jfloat* nrmPtr = normals ? env->GetFloatArrayElements(normals, nullptr) : nullptr;
    jfloat* uvPtr = env->GetFloatArrayElements(uvs, nullptr);
    jfloat* colPtr = (useVertexColors && vertexColors) ? env->GetFloatArrayElements(vertexColors, nullptr) : nullptr;
    jint* idxPtr = env->GetIntArrayElements(indices, nullptr);

    void* tPixels = nullptr;
    void* ePixels = nullptr;
    int tris = -1;
    if (uvPtr && idxPtr &&
        AndroidBitmap_lockPixels(env, outTargetColorBitmap, &tPixels) == ANDROID_BITMAP_RESULT_SUCCESS) {
        if (AndroidBitmap_lockPixels(env, outEdgeGuideBitmap, &ePixels) == ANDROID_BITMAP_RESULT_SUCCESS) {
            tris = draftrig::rasterizeUvPaintKit(
                static_cast<int>(resolution),
                posPtr,
                nrmPtr,
                uvPtr,
                colPtr,
                useVertexColors == JNI_TRUE && colPtr != nullptr,
                vertexCount,
                idxPtr,
                static_cast<int>(idxLen),
                static_cast<uint32_t>(baseColorArgb),
                static_cast<int>(gutterPx),
                flipV == JNI_TRUE,
                /*isRgbaBytes=*/true,
                reinterpret_cast<uint32_t*>(tPixels),
                reinterpret_cast<uint32_t*>(ePixels)
            );
            AndroidBitmap_unlockPixels(env, outEdgeGuideBitmap);
        }
        AndroidBitmap_unlockPixels(env, outTargetColorBitmap);
    }

    if (posPtr) env->ReleaseFloatArrayElements(positions, posPtr, JNI_ABORT);
    if (nrmPtr) env->ReleaseFloatArrayElements(normals, nrmPtr, JNI_ABORT);
    if (uvPtr) env->ReleaseFloatArrayElements(uvs, uvPtr, JNI_ABORT);
    if (colPtr) env->ReleaseFloatArrayElements(vertexColors, colPtr, JNI_ABORT);
    if (idxPtr) env->ReleaseIntArrayElements(indices, idxPtr, JNI_ABORT);
    return static_cast<jint>(tris);
}
