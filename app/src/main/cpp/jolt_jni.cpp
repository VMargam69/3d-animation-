#include <Jolt/Jolt.h>

#include <Jolt/Core/Factory.h>
#include <Jolt/Core/JobSystemSingleThreaded.h>
#include <Jolt/Core/TempAllocator.h>
#include <Jolt/Physics/Body/BodyCreationSettings.h>
#include <Jolt/Physics/Body/BodyInterface.h>
#include <Jolt/Physics/Collision/GroupFilterTable.h>
#include <Jolt/Physics/Collision/Shape/BoxShape.h>
#include <Jolt/Physics/Collision/Shape/CapsuleShape.h>
#include <Jolt/Physics/Collision/Shape/SphereShape.h>
#include <Jolt/Physics/Constraints/SwingTwistConstraint.h>
#include <Jolt/Physics/PhysicsSettings.h>
#include <Jolt/Physics/PhysicsSystem.h>
#include <Jolt/RegisterTypes.h>

#include <jni.h>
#include <algorithm>
#include <cmath>
#include <cstdint>
#include <mutex>
#include <vector>

namespace {

constexpr float kPi = 3.14159265358979323846f;
constexpr float kDegToRad = kPi / 180.0f;
constexpr float kRadToDeg = 180.0f / kPi;

constexpr int kBodyInputStride = 18;
constexpr int kRigidOutputStride = 6;
constexpr int kRagdollBoneCount = 11;
constexpr int kRagdollOutputStride = 3 + kRagdollBoneCount * 3; // 36 floats per sampled frame

namespace Layers {
static constexpr JPH::ObjectLayer NON_MOVING = 0;
static constexpr JPH::ObjectLayer MOVING = 1;
static constexpr JPH::ObjectLayer NUM_LAYERS = 2;
} // namespace Layers

namespace BroadPhaseLayers {
static constexpr JPH::BroadPhaseLayer NON_MOVING(0);
static constexpr JPH::BroadPhaseLayer MOVING(1);
static constexpr JPH::uint NUM_LAYERS = 2;
} // namespace BroadPhaseLayers

class BPLayerInterfaceImpl final : public JPH::BroadPhaseLayerInterface {
public:
    BPLayerInterfaceImpl() {
        mObjectToBroadPhase[Layers::NON_MOVING] = BroadPhaseLayers::NON_MOVING;
        mObjectToBroadPhase[Layers::MOVING] = BroadPhaseLayers::MOVING;
    }

    JPH::uint GetNumBroadPhaseLayers() const override {
        return BroadPhaseLayers::NUM_LAYERS;
    }

    JPH::BroadPhaseLayer GetBroadPhaseLayer(JPH::ObjectLayer inLayer) const override {
        return mObjectToBroadPhase[inLayer];
    }

#if defined(JPH_EXTERNAL_PROFILE) || defined(JPH_PROFILE_ENABLED)
    const char* GetBroadPhaseLayerName(JPH::BroadPhaseLayer inLayer) const override {
        switch (static_cast<JPH::BroadPhaseLayer::Type>(inLayer)) {
            case static_cast<JPH::BroadPhaseLayer::Type>(BroadPhaseLayers::NON_MOVING):
                return "NON_MOVING";
            case static_cast<JPH::BroadPhaseLayer::Type>(BroadPhaseLayers::MOVING):
                return "MOVING";
            default:
                return "UNKNOWN";
        }
    }
#endif

private:
    JPH::BroadPhaseLayer mObjectToBroadPhase[Layers::NUM_LAYERS];
};

class ObjectVsBroadPhaseLayerFilterImpl final : public JPH::ObjectVsBroadPhaseLayerFilter {
public:
    bool ShouldCollide(JPH::ObjectLayer inLayer1, JPH::BroadPhaseLayer inLayer2) const override {
        switch (inLayer1) {
            case Layers::NON_MOVING:
                return inLayer2 == BroadPhaseLayers::MOVING;
            case Layers::MOVING:
                return true;
            default:
                return false;
        }
    }
};

class ObjectLayerPairFilterImpl final : public JPH::ObjectLayerPairFilter {
public:
    bool ShouldCollide(JPH::ObjectLayer inObject1, JPH::ObjectLayer inObject2) const override {
        switch (inObject1) {
            case Layers::NON_MOVING:
                return inObject2 == Layers::MOVING;
            case Layers::MOVING:
                return true;
            default:
                return false;
        }
    }
};

static std::once_flag gJoltInitFlag;
static std::mutex gJoltSimMutex;

static void joltTraceStub(const char* /*inFMT*/, ...) {}

#ifdef JPH_ENABLE_ASSERTS
static bool joltAssertStub(
    const char* /*inExpression*/,
    const char* /*inMessage*/,
    const char* /*inFile*/,
    JPH::uint /*inLine*/
) {
    return false;
}
#endif

static void ensureJoltInitialized() {
    std::call_once(gJoltInitFlag, []() {
        JPH::RegisterDefaultAllocator();
        JPH::Trace = joltTraceStub;
#ifdef JPH_ENABLE_ASSERTS
        JPH::AssertFailed = joltAssertStub;
#endif
        JPH::Factory::sInstance = new JPH::Factory();
        JPH::RegisterTypes();
    });
}

static float sanitizeFloat(float v, float fallback = 0.0f) {
    return std::isfinite(v) ? v : fallback;
}

// Matches DraftRig Math3D.createTrsMatrix rotation order: Ry * Rx * Rz
static JPH::Quat eulerDegToQuat(float rxDeg, float ryDeg, float rzDeg) {
    const JPH::Quat qx = JPH::Quat::sRotation(JPH::Vec3::sAxisX(), sanitizeFloat(rxDeg) * kDegToRad);
    const JPH::Quat qy = JPH::Quat::sRotation(JPH::Vec3::sAxisY(), sanitizeFloat(ryDeg) * kDegToRad);
    const JPH::Quat qz = JPH::Quat::sRotation(JPH::Vec3::sAxisZ(), sanitizeFloat(rzDeg) * kDegToRad);
    return (qy * qx * qz).Normalized();
}

// Decomposes Jolt quaternion back into DraftRig Euler XYZ degrees (Ry * Rx * Rz)
static void quatToEulerDeg(const JPH::Quat& qIn, float& outRxDeg, float& outRyDeg, float& outRzDeg) {
    const JPH::Quat q = qIn.Normalized();
    const JPH::Mat44 m = JPH::Mat44::sRotation(q);
    // Column-major elements m(row, col) matching Math3D.createTrsMatrix
    const float sx = std::clamp(-m(1, 2), -1.0f, 1.0f);
    const float rx = std::asin(sx);
    float ry = 0.0f;
    float rz = 0.0f;
    if (std::abs(std::cos(rx)) > 1e-4f) {
        ry = std::atan2(m(0, 2), m(2, 2));
        rz = std::atan2(m(1, 0), m(1, 1));
    } else {
        ry = std::atan2(-m(2, 0), m(0, 0));
        rz = 0.0f;
    }
    outRxDeg = sanitizeFloat(rx * kRadToDeg);
    outRyDeg = sanitizeFloat(ry * kRadToDeg);
    outRzDeg = sanitizeFloat(rz * kRadToDeg);
}

static int computeSampleCount(int startFrame, int endFrame, int keyframeStep) {
    int count = 1; // startFrame
    for (int f = startFrame + 1; f <= endFrame; ++f) {
        if ((f - startFrame) % keyframeStep == 0 || f == endFrame) {
            ++count;
        }
    }
    return count;
}

static JPH::BodyID addStaticFloor(JPH::BodyInterface& bodyInterface) {
    JPH::BoxShapeSettings floorShapeSettings(JPH::Vec3(500.0f, 1.0f, 500.0f));
    auto shapeResult = floorShapeSettings.Create();
    if (shapeResult.HasError()) {
        return JPH::BodyID();
    }
    JPH::BodyCreationSettings floorSettings(
        shapeResult.Get(),
        JPH::RVec3(0.0f, -1.0f, 0.0f),
        JPH::Quat::sIdentity(),
        JPH::EMotionType::Static,
        Layers::NON_MOVING
    );
    floorSettings.mRestitution = 0.25f;
    floorSettings.mFriction = 0.65f;
    JPH::Body* floorBody = bodyInterface.CreateBody(floorSettings);
    if (floorBody == nullptr) {
        return JPH::BodyID();
    }
    const JPH::BodyID floorId = floorBody->GetID();
    bodyInterface.AddBody(floorId, JPH::EActivation::DontActivate);
    return floorId;
}

} // namespace

extern "C" JNIEXPORT jboolean JNICALL
Java_com_example_engine_physics_NativePhysicsBridge_nativeSimulateRigidBodies(
    JNIEnv* env,
    jclass /*clazz*/,
    jint bodyCount,
    jfloatArray bodyParamsArr,
    jint startFrame,
    jint endFrame,
    jint keyframeStep,
    jint fps,
    jint subSteps,
    jfloatArray outSamplesArr
) {
    if (bodyCount <= 0 || bodyParamsArr == nullptr || outSamplesArr == nullptr) {
        return JNI_FALSE;
    }

    const int safeStart = std::max(0, static_cast<int>(startFrame));
    const int safeEnd = std::max(safeStart + 1, static_cast<int>(endFrame));
    const int safeStep = std::clamp(static_cast<int>(keyframeStep), 1, 10);
    const int safeFps = std::clamp(static_cast<int>(fps), 15, 60);
    const int safeSubSteps = std::clamp(static_cast<int>(subSteps), 1, 8);

    const jsize expectedInLen = static_cast<jsize>(bodyCount) * kBodyInputStride;
    if (env->GetArrayLength(bodyParamsArr) < expectedInLen) {
        return JNI_FALSE;
    }

    std::vector<float> bodyParams(static_cast<size_t>(expectedInLen));
    env->GetFloatArrayRegion(bodyParamsArr, 0, expectedInLen, bodyParams.data());
    if (env->ExceptionCheck()) {
        env->ExceptionClear();
        return JNI_FALSE;
    }

    int dynamicCount = 0;
    for (int i = 0; i < bodyCount; ++i) {
        if (bodyParams[static_cast<size_t>(i) * kBodyInputStride + 1] > 0.5f) {
            ++dynamicCount;
        }
    }
    if (dynamicCount <= 0) {
        return JNI_FALSE;
    }

    const int sampleCount = computeSampleCount(safeStart, safeEnd, safeStep);
    const jsize requiredOutLen =
        static_cast<jsize>(sampleCount) * static_cast<jsize>(dynamicCount) * kRigidOutputStride;
    if (env->GetArrayLength(outSamplesArr) < requiredOutLen) {
        return JNI_FALSE;
    }

    std::lock_guard<std::mutex> lock(gJoltSimMutex);
    ensureJoltInitialized();

    JPH::TempAllocatorImpl tempAllocator(4 * 1024 * 1024);
    JPH::JobSystemSingleThreaded jobSystem(JPH::cMaxPhysicsJobs);
    BPLayerInterfaceImpl broadPhaseLayerInterface;
    ObjectVsBroadPhaseLayerFilterImpl objectVsBroadPhaseLayerFilter;
    ObjectLayerPairFilterImpl objectVsObjectLayerFilter;

    JPH::PhysicsSystem physicsSystem;
    physicsSystem.Init(
        1024,
        0,
        1024,
        1024,
        broadPhaseLayerInterface,
        objectVsBroadPhaseLayerFilter,
        objectVsObjectLayerFilter
    );
    physicsSystem.SetGravity(JPH::Vec3(0.0f, -9.81f, 0.0f));

    JPH::BodyInterface& bodyInterface = physicsSystem.GetBodyInterface();
    std::vector<JPH::BodyID> allBodies;
    allBodies.reserve(static_cast<size_t>(bodyCount) + 1);
    std::vector<JPH::BodyID> dynamicBodies;
    dynamicBodies.reserve(static_cast<size_t>(dynamicCount));

    const JPH::BodyID floorId = addStaticFloor(bodyInterface);
    if (!floorId.IsInvalid()) {
        allBodies.push_back(floorId);
    }

    for (int i = 0; i < bodyCount; ++i) {
        const size_t base = static_cast<size_t>(i) * kBodyInputStride;
        const int shapeType = static_cast<int>(std::lround(bodyParams[base + 0]));
        const bool isDynamic = bodyParams[base + 1] > 0.5f;
        const float mass = std::clamp(sanitizeFloat(bodyParams[base + 2], 1.0f), 0.1f, 500.0f);
        const float restitution = std::clamp(sanitizeFloat(bodyParams[base + 3], 0.45f), 0.0f, 0.96f);
        const float friction = std::clamp(sanitizeFloat(bodyParams[base + 4], 0.35f), 0.0f, 0.98f);
        const float gravityScale = std::clamp(sanitizeFloat(bodyParams[base + 5], 1.0f), -2.0f, 4.0f);
        const float halfX = std::clamp(sanitizeFloat(bodyParams[base + 6], 0.5f), 0.05f, 100.0f);
        const float halfY = std::clamp(sanitizeFloat(bodyParams[base + 7], 0.5f), 0.05f, 100.0f);
        const float halfZ = std::clamp(sanitizeFloat(bodyParams[base + 8], 0.5f), 0.05f, 100.0f);
        const float posX = sanitizeFloat(bodyParams[base + 9], 0.0f);
        const float posY = sanitizeFloat(bodyParams[base + 10], halfY);
        const float posZ = sanitizeFloat(bodyParams[base + 11], 0.0f);
        const float rotX = sanitizeFloat(bodyParams[base + 12], 0.0f);
        const float rotY = sanitizeFloat(bodyParams[base + 13], 0.0f);
        const float rotZ = sanitizeFloat(bodyParams[base + 14], 0.0f);
        const float velX = sanitizeFloat(bodyParams[base + 15], 0.0f);
        const float velY = sanitizeFloat(bodyParams[base + 16], 0.0f);
        const float velZ = sanitizeFloat(bodyParams[base + 17], 0.0f);

        JPH::ShapeRefC shape;
        if (shapeType == 1) {
            const float radius = std::max(0.05f, std::max({halfX, halfY, halfZ}));
            JPH::SphereShapeSettings ss(radius);
            auto res = ss.Create();
            if (!res.HasError()) shape = res.Get();
        } else if (shapeType == 2) {
            const float radius = std::max(0.05f, std::max(halfX, halfZ));
            const float halfCyl = std::max(0.02f, halfY - radius);
            JPH::CapsuleShapeSettings cs(halfCyl, radius);
            auto res = cs.Create();
            if (!res.HasError()) shape = res.Get();
        } else {
            const float minHalf = std::min({halfX, halfY, halfZ});
            const float convexRadius = std::min(0.04f, minHalf * 0.25f);
            JPH::BoxShapeSettings bs(JPH::Vec3(halfX, halfY, halfZ), convexRadius);
            auto res = bs.Create();
            if (!res.HasError()) shape = res.Get();
        }

        if (shape == nullptr) {
            continue;
        }

        JPH::BodyCreationSettings bcs(
            shape,
            JPH::RVec3(posX, posY, posZ),
            eulerDegToQuat(rotX, rotY, rotZ),
            isDynamic ? JPH::EMotionType::Dynamic : JPH::EMotionType::Static,
            isDynamic ? Layers::MOVING : Layers::NON_MOVING
        );
        bcs.mRestitution = restitution;
        bcs.mFriction = friction;
        bcs.mGravityFactor = gravityScale;
        bcs.mLinearDamping = 0.04f;
        bcs.mAngularDamping = 0.08f;
        if (isDynamic) {
            bcs.mOverrideMassProperties = JPH::EOverrideMassProperties::CalculateInertia;
            bcs.mMassPropertiesOverride.mMass = mass;
            bcs.mLinearVelocity = JPH::Vec3(velX, velY, velZ);
        }

        JPH::Body* body = bodyInterface.CreateBody(bcs);
        if (body == nullptr) {
            continue;
        }
        const JPH::BodyID id = body->GetID();
        bodyInterface.AddBody(id, isDynamic ? JPH::EActivation::Activate : JPH::EActivation::DontActivate);
        allBodies.push_back(id);
        if (isDynamic) {
            dynamicBodies.push_back(id);
        }
    }

    if (static_cast<int>(dynamicBodies.size()) != dynamicCount) {
        for (const JPH::BodyID& id : allBodies) {
            bodyInterface.RemoveBody(id);
            bodyInterface.DestroyBody(id);
        }
        return JNI_FALSE;
    }

    physicsSystem.OptimizeBroadPhase();

    std::vector<float> outSamples(static_cast<size_t>(requiredOutLen), 0.0f);
    int sampleIdx = 0;

    auto recordSample = [&]() {
        if (sampleIdx >= sampleCount) return;
        for (int d = 0; d < dynamicCount; ++d) {
            const JPH::BodyID id = dynamicBodies[static_cast<size_t>(d)];
            const JPH::RVec3 pos = bodyInterface.GetCenterOfMassPosition(id);
            const JPH::Quat rot = bodyInterface.GetRotation(id);
            float rx = 0.0f, ry = 0.0f, rz = 0.0f;
            quatToEulerDeg(rot, rx, ry, rz);

            const size_t outBase =
                (static_cast<size_t>(sampleIdx) * static_cast<size_t>(dynamicCount) + static_cast<size_t>(d)) *
                kRigidOutputStride;
            outSamples[outBase + 0] = sanitizeFloat(static_cast<float>(pos.GetX()));
            outSamples[outBase + 1] = sanitizeFloat(static_cast<float>(pos.GetY()));
            outSamples[outBase + 2] = sanitizeFloat(static_cast<float>(pos.GetZ()));
            outSamples[outBase + 3] = rx;
            outSamples[outBase + 4] = ry;
            outSamples[outBase + 5] = rz;
        }
        ++sampleIdx;
    };

    recordSample();

    const float dtSub = 1.0f / static_cast<float>(safeFps * safeSubSteps);
    for (int frame = safeStart + 1; frame <= safeEnd; ++frame) {
        for (int s = 0; s < safeSubSteps; ++s) {
            physicsSystem.Update(dtSub, 1, &tempAllocator, &jobSystem);
        }
        if ((frame - safeStart) % safeStep == 0 || frame == safeEnd) {
            recordSample();
        }
    }

    for (const JPH::BodyID& id : allBodies) {
        bodyInterface.RemoveBody(id);
        bodyInterface.DestroyBody(id);
    }

    env->SetFloatArrayRegion(outSamplesArr, 0, requiredOutLen, outSamples.data());
    if (env->ExceptionCheck()) {
        env->ExceptionClear();
        return JNI_FALSE;
    }
    return JNI_TRUE;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_example_engine_physics_NativePhysicsBridge_nativeSimulateRagdoll(
    JNIEnv* env,
    jclass /*clazz*/,
    jfloatArray rootParamsArr,
    jint startFrame,
    jint endFrame,
    jint keyframeStep,
    jint fps,
    jint subSteps,
    jfloatArray outSamplesArr
) {
    if (rootParamsArr == nullptr || outSamplesArr == nullptr) {
        return JNI_FALSE;
    }
    if (env->GetArrayLength(rootParamsArr) < 10) {
        return JNI_FALSE;
    }

    float rootParams[10] = {};
    env->GetFloatArrayRegion(rootParamsArr, 0, 10, rootParams);
    if (env->ExceptionCheck()) {
        env->ExceptionClear();
        return JNI_FALSE;
    }

    const int safeStart = std::max(0, static_cast<int>(startFrame));
    const int safeEnd = std::max(safeStart + 1, static_cast<int>(endFrame));
    const int safeStep = std::clamp(static_cast<int>(keyframeStep), 1, 10);
    const int safeFps = std::clamp(static_cast<int>(fps), 15, 60);
    const int safeSubSteps = std::clamp(static_cast<int>(subSteps), 1, 8);

    const int sampleCount = computeSampleCount(safeStart, safeEnd, safeStep);
    const jsize requiredOutLen = static_cast<jsize>(sampleCount) * kRagdollOutputStride;
    if (env->GetArrayLength(outSamplesArr) < requiredOutLen) {
        return JNI_FALSE;
    }

    const JPH::Vec3 rootPos(
        sanitizeFloat(rootParams[0], 0.0f),
        sanitizeFloat(rootParams[1], 0.0f),
        sanitizeFloat(rootParams[2], 0.0f)
    );
    const JPH::Quat rootRot = eulerDegToQuat(rootParams[3], rootParams[4], rootParams[5]);
    const JPH::Vec3 impulse(
        sanitizeFloat(rootParams[6], 0.0f),
        sanitizeFloat(rootParams[7], 1.5f),
        sanitizeFloat(rootParams[8], -3.5f)
    );
    const float h = std::clamp(sanitizeFloat(rootParams[9], 1.0f), 0.35f, 3.0f);

    std::lock_guard<std::mutex> lock(gJoltSimMutex);
    ensureJoltInitialized();

    JPH::TempAllocatorImpl tempAllocator(4 * 1024 * 1024);
    JPH::JobSystemSingleThreaded jobSystem(JPH::cMaxPhysicsJobs);
    BPLayerInterfaceImpl broadPhaseLayerInterface;
    ObjectVsBroadPhaseLayerFilterImpl objectVsBroadPhaseLayerFilter;
    ObjectLayerPairFilterImpl objectVsObjectLayerFilter;

    JPH::PhysicsSystem physicsSystem;
    physicsSystem.Init(
        512,
        0,
        512,
        512,
        broadPhaseLayerInterface,
        objectVsBroadPhaseLayerFilter,
        objectVsObjectLayerFilter
    );
    physicsSystem.SetGravity(JPH::Vec3(0.0f, -9.81f, 0.0f));

    JPH::BodyInterface& bodyInterface = physicsSystem.GetBodyInterface();
    std::vector<JPH::BodyID> allBodies;
    allBodies.reserve(16);

    const JPH::BodyID floorId = addStaticFloor(bodyInterface);
    if (!floorId.IsInvalid()) {
        allBodies.push_back(floorId);
    }

    // 11-bone humanoid definition matching CharacterMeshBuilder.createDefaultHumanoidSkeleton:
    // 0:hips, 1:spine, 2:head, 3:l_upper_arm, 4:l_forearm, 5:r_upper_arm, 6:r_forearm,
    // 7:l_thigh, 8:l_shin, 9:r_thigh, 10:r_shin
    struct BoneDef {
        int parent;
        JPH::Vec3 localCenter;
        JPH::Vec3 localJointPivot;
        float halfHeight;
        float radius;
        float mass;
        float normalConeDeg;
        float planeConeDeg;
        float twistDeg;
    };

    const BoneDef defs[kRagdollBoneCount] = {
        { -1, JPH::Vec3(0.0f,   1.02f * h, 0.0f), JPH::Vec3(0.0f,   0.92f * h, 0.0f), 0.07f * h, 0.14f * h, 14.0f,  0.0f,  0.0f,  0.0f }, // 0 hips
        {  0, JPH::Vec3(0.0f,   1.34f * h, 0.0f), JPH::Vec3(0.0f,   1.14f * h, 0.0f), 0.14f * h, 0.15f * h, 18.0f, 35.0f, 30.0f, 35.0f }, // 1 spine
        {  1, JPH::Vec3(0.0f,   1.76f * h, 0.0f), JPH::Vec3(0.0f,   1.60f * h, 0.0f), 0.06f * h, 0.12f * h,  5.0f, 40.0f, 35.0f, 45.0f }, // 2 head
        {  1, JPH::Vec3(-0.34f * h, 1.33f * h, 0.0f), JPH::Vec3(-0.34f * h, 1.50f * h, 0.0f), 0.10f * h, 0.06f * h, 3.0f, 75.0f, 65.0f, 55.0f }, // 3 l_upper_arm
        {  3, JPH::Vec3(-0.34f * h, 1.01f * h, 0.0f), JPH::Vec3(-0.34f * h, 1.16f * h, 0.0f), 0.09f * h, 0.05f * h, 2.2f, 65.0f, 18.0f, 25.0f }, // 4 l_forearm
        {  1, JPH::Vec3( 0.34f * h, 1.33f * h, 0.0f), JPH::Vec3( 0.34f * h, 1.50f * h, 0.0f), 0.10f * h, 0.06f * h, 3.0f, 75.0f, 65.0f, 55.0f }, // 5 r_upper_arm
        {  5, JPH::Vec3( 0.34f * h, 1.01f * h, 0.0f), JPH::Vec3( 0.34f * h, 1.16f * h, 0.0f), 0.09f * h, 0.05f * h, 2.2f, 65.0f, 18.0f, 25.0f }, // 6 r_forearm
        {  0, JPH::Vec3(-0.15f * h, 0.65f * h, 0.0f), JPH::Vec3(-0.15f * h, 0.87f * h, 0.0f), 0.13f * h, 0.08f * h, 7.5f, 65.0f, 45.0f, 35.0f }, // 7 l_thigh
        {  7, JPH::Vec3(-0.15f * h, 0.22f * h, 0.0f), JPH::Vec3(-0.15f * h, 0.43f * h, 0.0f), 0.13f * h, 0.065f * h, 4.5f, 65.0f, 12.0f, 15.0f }, // 8 l_shin
        {  0, JPH::Vec3( 0.15f * h, 0.65f * h, 0.0f), JPH::Vec3( 0.15f * h, 0.87f * h, 0.0f), 0.13f * h, 0.08f * h, 7.5f, 65.0f, 45.0f, 35.0f }, // 9 r_thigh
        {  9, JPH::Vec3( 0.15f * h, 0.22f * h, 0.0f), JPH::Vec3( 0.15f * h, 0.43f * h, 0.0f), 0.13f * h, 0.065f * h, 4.5f, 65.0f, 12.0f, 15.0f }, // 10 r_shin
    };

    JPH::Ref<JPH::GroupFilterTable> groupFilter = new JPH::GroupFilterTable(kRagdollBoneCount);
    // Disable adjacent parent-child and torso/limb self-collisions to avoid constraint fighting
    for (int i = 1; i < kRagdollBoneCount; ++i) {
        groupFilter->DisableCollision(static_cast<JPH::CollisionGroup::SubGroupID>(defs[i].parent),
                                      static_cast<JPH::CollisionGroup::SubGroupID>(i));
    }
    groupFilter->DisableCollision(0, 3);
    groupFilter->DisableCollision(0, 5);
    groupFilter->DisableCollision(7, 9);
    groupFilter->DisableCollision(8, 10);

    JPH::Body* boneBodies[kRagdollBoneCount] = {};
    JPH::BodyID boneIds[kRagdollBoneCount];

    for (int i = 0; i < kRagdollBoneCount; ++i) {
        const BoneDef& d = defs[i];
        const float r = std::max(0.04f, d.radius);
        const float hh = std::max(0.02f, d.halfHeight);
        JPH::CapsuleShapeSettings cs(hh, r);
        auto shapeRes = cs.Create();
        if (shapeRes.HasError()) {
            for (const JPH::BodyID& id : allBodies) {
                bodyInterface.RemoveBody(id);
                bodyInterface.DestroyBody(id);
            }
            return JNI_FALSE;
        }

        const JPH::Vec3 worldCenter = rootPos + rootRot * d.localCenter;
        JPH::BodyCreationSettings bcs(
            shapeRes.Get(),
            JPH::RVec3(worldCenter.GetX(), worldCenter.GetY(), worldCenter.GetZ()),
            rootRot,
            JPH::EMotionType::Dynamic,
            Layers::MOVING
        );
        bcs.mCollisionGroup = JPH::CollisionGroup(groupFilter, 1, static_cast<JPH::CollisionGroup::SubGroupID>(i));
        bcs.mOverrideMassProperties = JPH::EOverrideMassProperties::CalculateInertia;
        bcs.mMassPropertiesOverride.mMass = d.mass;
        bcs.mRestitution = 0.15f;
        bcs.mFriction = 0.65f;
        bcs.mLinearDamping = 0.18f;
        bcs.mAngularDamping = 0.45f;

        JPH::Body* body = bodyInterface.CreateBody(bcs);
        if (body == nullptr) {
            for (const JPH::BodyID& id : allBodies) {
                bodyInterface.RemoveBody(id);
                bodyInterface.DestroyBody(id);
            }
            return JNI_FALSE;
        }
        boneBodies[i] = body;
        boneIds[i] = body->GetID();
        bodyInterface.AddBody(boneIds[i], JPH::EActivation::Activate);
        allBodies.push_back(boneIds[i]);
    }

    std::vector<JPH::Ref<JPH::Constraint>> constraints;
    constraints.reserve(kRagdollBoneCount);

    for (int i = 1; i < kRagdollBoneCount; ++i) {
        const BoneDef& d = defs[i];
        JPH::Body* parentBody = boneBodies[d.parent];
        JPH::Body* childBody = boneBodies[i];

        const JPH::Vec3 worldPivot = rootPos + rootRot * d.localJointPivot;
        const JPH::Vec3 worldTwistAxis = (rootRot * (i >= 3 ? -JPH::Vec3::sAxisY() : JPH::Vec3::sAxisY())).Normalized();
        const JPH::Vec3 worldPlaneAxis = (rootRot * JPH::Vec3::sAxisZ()).Normalized();

        JPH::SwingTwistConstraintSettings st;
        st.mSpace = JPH::EConstraintSpace::WorldSpace;
        st.mPosition1 = JPH::RVec3(worldPivot.GetX(), worldPivot.GetY(), worldPivot.GetZ());
        st.mPosition2 = st.mPosition1;
        st.mTwistAxis1 = worldTwistAxis;
        st.mTwistAxis2 = worldTwistAxis;
        st.mPlaneAxis1 = worldPlaneAxis;
        st.mPlaneAxis2 = worldPlaneAxis;
        st.mNormalHalfConeAngle = d.normalConeDeg * kDegToRad;
        st.mPlaneHalfConeAngle = d.planeConeDeg * kDegToRad;
        st.mTwistMinAngle = -d.twistDeg * kDegToRad;
        st.mTwistMaxAngle = d.twistDeg * kDegToRad;
        st.mMaxFrictionTorque = 1.5f;

        JPH::Constraint* c = st.Create(*parentBody, *childBody);
        if (c != nullptr) {
            physicsSystem.AddConstraint(c);
            constraints.push_back(c);
        }
    }

    physicsSystem.OptimizeBroadPhase();

    // Apply directional knockback impulse to torso and pelvis
    bodyInterface.AddImpulse(boneIds[1], impulse * 12.0f);
    bodyInterface.AddImpulse(boneIds[0], impulse * 7.0f);

    const JPH::Quat invRootRot = rootRot.Conjugated();
    const JPH::Vec3 hipsInitialWorldOffset = rootRot * defs[0].localCenter;

    std::vector<float> outSamples(static_cast<size_t>(requiredOutLen), 0.0f);
    int sampleIdx = 0;

    auto recordSample = [&]() {
        if (sampleIdx >= sampleCount) return;
        JPH::Quat worldQuats[kRagdollBoneCount];
        for (int i = 0; i < kRagdollBoneCount; ++i) {
            worldQuats[i] = bodyInterface.GetRotation(boneIds[i]).Normalized();
        }
        const JPH::RVec3 hipsWorldCenter = bodyInterface.GetCenterOfMassPosition(boneIds[0]);
        // Keep character root aligned with physical pelvis displacement
        const float outRootX = sanitizeFloat(static_cast<float>(hipsWorldCenter.GetX()) - hipsInitialWorldOffset.GetX());
        const float outRootY = sanitizeFloat(static_cast<float>(hipsWorldCenter.GetY()) - hipsInitialWorldOffset.GetY());
        const float outRootZ = sanitizeFloat(static_cast<float>(hipsWorldCenter.GetZ()) - hipsInitialWorldOffset.GetZ());

        const size_t base = static_cast<size_t>(sampleIdx) * kRagdollOutputStride;
        outSamples[base + 0] = outRootX;
        outSamples[base + 1] = outRootY;
        outSamples[base + 2] = outRootZ;

        for (int i = 0; i < kRagdollBoneCount; ++i) {
            const JPH::Quat parentQ = (defs[i].parent < 0) ? rootRot : worldQuats[defs[i].parent];
            const JPH::Quat localQ = (parentQ.Conjugated() * worldQuats[i]).Normalized();
            float rx = 0.0f, ry = 0.0f, rz = 0.0f;
            quatToEulerDeg(localQ, rx, ry, rz);
            // Suppress unused variable warning on invRootRot if not used directly
            (void)invRootRot;
            outSamples[base + 3 + static_cast<size_t>(i) * 3 + 0] = std::clamp(rx, -180.0f, 180.0f);
            outSamples[base + 3 + static_cast<size_t>(i) * 3 + 1] = std::clamp(ry, -180.0f, 180.0f);
            outSamples[base + 3 + static_cast<size_t>(i) * 3 + 2] = std::clamp(rz, -180.0f, 180.0f);
        }
        ++sampleIdx;
    };

    recordSample();

    const float dtSub = 1.0f / static_cast<float>(safeFps * safeSubSteps);
    for (int frame = safeStart + 1; frame <= safeEnd; ++frame) {
        for (int s = 0; s < safeSubSteps; ++s) {
            physicsSystem.Update(dtSub, 1, &tempAllocator, &jobSystem);
        }
        if ((frame - safeStart) % safeStep == 0 || frame == safeEnd) {
            recordSample();
        }
    }

    for (auto& c : constraints) {
        physicsSystem.RemoveConstraint(c);
    }
    constraints.clear();

    for (const JPH::BodyID& id : allBodies) {
        bodyInterface.RemoveBody(id);
        bodyInterface.DestroyBody(id);
    }

    env->SetFloatArrayRegion(outSamplesArr, 0, requiredOutLen, outSamples.data());
    if (env->ExceptionCheck()) {
        env->ExceptionClear();
        return JNI_FALSE;
    }
    return JNI_TRUE;
}
