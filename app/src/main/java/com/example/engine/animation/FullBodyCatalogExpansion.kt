package com.example.engine.animation

import com.example.engine.model.Vec3

/**
 * Stage 2 Expansion: 49 genuinely distinct, anatomically believable 3D Storytelling,
 * Locomotion, Everyday, Emotion, Combat, and Vehicle Full-Body Animations.
 * Zero duplicates or placeholders — every animation has bespoke 3D motion curves or multi-stage keyframes.
 */
internal object FullBodyCatalogExpansion {

    val expansionAnimations: List<FullBodyAnimationSpec> = listOf(
        // =====================================================================
        // 1. ESSENTIAL LOCOMOTION & TRANSITIONS (11 animations)
        // =====================================================================
        FullBodyAnimationSpec(
            id = "fb_sprinting",
            name = "Sprinting",
            category = FullBodyCategory.IDLE_WALK,
            tags = "sprint fast dash race chase full speed run",
            defaultDurationFrames = 22,
            motionShape = FullBodyMotionShape.PUNCHY_ACTION,
            enableCounterRotation = true,
            expressionId = "expr_jogging",
            rootBobAmp = 0.16f,
            rootBobFreq = 2f,
            rootPitchX = 22f,
            boneOverrides = mapOf(
                "hips" to BoneMotionCurve(Vec3(12f, 0f, 0f), Vec3(0f, 20f, 8f), 1f),
                "spine" to BoneMotionCurve(Vec3(22f, 0f, 0f), Vec3(5f, -24f, -4f), 1f),
                "head" to BoneMotionCurve(Vec3(-16f, 0f, 0f), Vec3(4f, 6f, 0f), 1f),
                "l_upper_arm" to BoneMotionCurve(Vec3(-16f, 0f, -14f), Vec3(-76f, 0f, 0f), 1f),
                "l_forearm" to BoneMotionCurve(Vec3(-104f, 0f, 12f), Vec3(-18f, 0f, 0f), 1f, 40f),
                "r_upper_arm" to BoneMotionCurve(Vec3(-16f, 0f, 14f), Vec3(76f, 0f, 0f), 1f),
                "r_forearm" to BoneMotionCurve(Vec3(-104f, 0f, -12f), Vec3(18f, 0f, 0f), 1f, 40f),
                "l_thigh" to BoneMotionCurve(Vec3(-26f, 0f, -2f), Vec3(74f, 0f, 0f), 1f),
                "l_shin" to BoneMotionCurve(Vec3(58f, 0f, 0f), Vec3(66f, 0f, 0f), 1f, -90f, clampPositiveX = true),
                "r_thigh" to BoneMotionCurve(Vec3(-26f, 0f, 2f), Vec3(-74f, 0f, 0f), 1f),
                "r_shin" to BoneMotionCurve(Vec3(58f, 0f, 0f), Vec3(66f, 0f, 0f), 1f, 90f, clampPositiveX = true)
            )
        ),
        FullBodyAnimationSpec(
            id = "fb_limping_walk",
            name = "Limping Walk",
            category = FullBodyCategory.IDLE_WALK,
            tags = "injured hurt leg limp hobble wounded walk",
            defaultDurationFrames = 56,
            enableCounterRotation = true,
            expressionId = "expr_idle_sad",
            rootOffsetY = -0.05f,
            rootBobAmp = 0.06f,
            rootBobFreq = 1f,
            rootSwayX = 0.08f,
            rootRollZ = 6f,
            rootRollAmp = 9f,
            boneOverrides = mapOf(
                "hips" to BoneMotionCurve(Vec3(6f, -6f, 6f), Vec3(4f, 8f, 8f), 1f),
                "spine" to BoneMotionCurve(Vec3(12f, 4f, -8f), Vec3(5f, -6f, -6f), 1f),
                "l_upper_arm" to BoneMotionCurve(Vec3(-14f, 0f, -20f), Vec3(-18f, 0f, -8f), 1f),
                "l_forearm" to BoneMotionCurve(Vec3(-42f, 0f, 10f)),
                "r_upper_arm" to BoneMotionCurve(Vec3(-22f, -10f, 8f), Vec3(10f, 0f, 0f), 1f),
                "r_forearm" to BoneMotionCurve(Vec3(-68f, 0f, -18f)),
                "l_thigh" to BoneMotionCurve(Vec3(-10f, 0f, -4f), Vec3(30f, 0f, 0f), 1f),
                "l_shin" to BoneMotionCurve(Vec3(22f, 0f, 0f), Vec3(26f, 0f, 0f), 1f, -90f, clampPositiveX = true),
                "r_thigh" to BoneMotionCurve(Vec3(-4f, 0f, 6f), Vec3(-12f, 0f, 0f), 1f),
                "r_shin" to BoneMotionCurve(Vec3(8f, 0f, 0f), Vec3(8f, 0f, 0f), 1f, 90f, clampPositiveX = true)
            )
        ),
        FullBodyAnimationSpec(
            id = "fb_tiptoe_sneak",
            name = "Tiptoe Sneak",
            category = FullBodyCategory.IDLE_WALK,
            tags = "tiptoe cartoon thief quiet stealth creep careful",
            defaultDurationFrames = 52,
            enableCounterRotation = true,
            expressionId = "expr_hiding",
            rootOffsetY = -0.10f,
            rootBobAmp = 0.07f,
            rootBobFreq = 2f,
            rootSwayX = 0.05f,
            boneOverrides = mapOf(
                "hips" to BoneMotionCurve(Vec3(10f, 0f, 0f), Vec3(0f, 12f, 6f), 1f),
                "spine" to BoneMotionCurve(Vec3(18f, 0f, 0f), Vec3(4f, -14f, -4f), 1f),
                "l_upper_arm" to BoneMotionCurve(Vec3(-44f, 12f, -34f), Vec3(-16f, 0f, -10f), 1f),
                "l_forearm" to BoneMotionCurve(Vec3(-92f, 0f, 18f), Vec3(-10f, 0f, 0f), 1f),
                "r_upper_arm" to BoneMotionCurve(Vec3(-44f, -12f, 34f), Vec3(16f, 0f, 10f), 1f),
                "r_forearm" to BoneMotionCurve(Vec3(-92f, 0f, -18f), Vec3(10f, 0f, 0f), 1f),
                "l_thigh" to BoneMotionCurve(Vec3(-42f, 0f, -5f), Vec3(36f, 0f, 0f), 1f),
                "l_shin" to BoneMotionCurve(Vec3(68f, 0f, 0f), Vec3(36f, 0f, 0f), 1f, -90f, clampPositiveX = true),
                "r_thigh" to BoneMotionCurve(Vec3(-42f, 0f, 5f), Vec3(-36f, 0f, 0f), 1f),
                "r_shin" to BoneMotionCurve(Vec3(68f, 0f, 0f), Vec3(36f, 0f, 0f), 1f, 90f, clampPositiveX = true)
            )
        ),
        FullBodyAnimationSpec(
            id = "fb_backstep_retreat",
            name = "Backstep / Retreat",
            category = FullBodyCategory.IDLE_WALK,
            tags = "walk backward retreat nervous scared defensive step back",
            defaultDurationFrames = 48,
            enableCounterRotation = true,
            expressionId = "expr_fear",
            rootOffsetY = -0.06f,
            rootBobAmp = 0.04f,
            rootBobFreq = 2f,
            boneOverrides = mapOf(
                "spine" to BoneMotionCurve(Vec3(-10f, 0f, 0f), Vec3(4f, 10f, 0f), 1f),
                "l_upper_arm" to BoneMotionCurve(Vec3(-64f, 14f, -16f), Vec3(12f, 0f, 0f), 1f),
                "l_forearm" to BoneMotionCurve(Vec3(-68f, 0f, 14f), Vec3(-12f, 0f, 0f), 1f),
                "r_upper_arm" to BoneMotionCurve(Vec3(-68f, -14f, 16f), Vec3(-12f, 0f, 0f), 1f),
                "r_forearm" to BoneMotionCurve(Vec3(-68f, 0f, -14f), Vec3(12f, 0f, 0f), 1f),
                "l_thigh" to BoneMotionCurve(Vec3(-14f, 0f, -6f), Vec3(-28f, 0f, 0f), 1f),
                "l_shin" to BoneMotionCurve(Vec3(28f, 0f, 0f), Vec3(24f, 0f, 0f), 1f, 90f, clampPositiveX = true),
                "r_thigh" to BoneMotionCurve(Vec3(-14f, 0f, 6f), Vec3(28f, 0f, 0f), 1f),
                "r_shin" to BoneMotionCurve(Vec3(28f, 0f, 0f), Vec3(24f, 0f, 0f), 1f, -90f, clampPositiveX = true)
            )
        ),
        FullBodyAnimationSpec(
            id = "fb_climbing_ladder",
            name = "Climbing Ladder / Tree",
            category = FullBodyCategory.IDLE_WALK,
            tags = "climb ladder tree rope scale up adventure",
            defaultDurationFrames = 48,
            enableCounterRotation = true,
            expressionId = "expr_look_up",
            rootBobAmp = 0.06f,
            rootBobFreq = 2f,
            rootSwayX = 0.04f,
            boneOverrides = mapOf(
                "spine" to BoneMotionCurve(Vec3(12f, 0f, 0f), Vec3(3f, 12f, 5f), 1f),
                "head" to BoneMotionCurve(Vec3(-26f, 0f, 0f), Vec3(5f, 6f, 0f), 1f),
                "l_upper_arm" to BoneMotionCurve(Vec3(-118f, 10f, -14f), Vec3(-34f, 0f, 0f), 1f),
                "l_forearm" to BoneMotionCurve(Vec3(-52f, 0f, 8f), Vec3(34f, 0f, 0f), 1f),
                "r_upper_arm" to BoneMotionCurve(Vec3(-118f, -10f, 14f), Vec3(34f, 0f, 0f), 1f),
                "r_forearm" to BoneMotionCurve(Vec3(-52f, 0f, -8f), Vec3(-34f, 0f, 0f), 1f),
                "l_thigh" to BoneMotionCurve(Vec3(-52f, 0f, -8f), Vec3(-36f, 0f, 0f), 1f),
                "l_shin" to BoneMotionCurve(Vec3(68f, 0f, 0f), Vec3(42f, 0f, 0f), 1f, clampPositiveX = true),
                "r_thigh" to BoneMotionCurve(Vec3(-52f, 0f, 8f), Vec3(36f, 0f, 0f), 1f),
                "r_shin" to BoneMotionCurve(Vec3(68f, 0f, 0f), Vec3(-42f, 0f, 0f), 1f, clampPositiveX = true)
            )
        ),
        FullBodyAnimationSpec(
            id = "fb_swimming",
            name = "Swimming",
            category = FullBodyCategory.IDLE_WALK,
            tags = "swim freestyle pool river water stroke",
            defaultDurationFrames = 44,
            enableCounterRotation = true,
            enforceFloorContact = false,
            expressionId = "expr_jogging",
            rootPitchX = 78f,
            rootRollAmp = 14f,
            rootBobAmp = 0.04f,
            rootBobFreq = 2f,
            boneOverrides = mapOf(
                "spine" to BoneMotionCurve(Vec3(-8f, 0f, 0f), Vec3(4f, 16f, 10f), 1f),
                "head" to BoneMotionCurve(Vec3(-38f, 0f, 0f), Vec3(4f, 18f, 0f), 1f),
                "l_upper_arm" to BoneMotionCurve(Vec3(-112f, 0f, -24f), Vec3(-50f, 0f, -20f), 1f),
                "l_forearm" to BoneMotionCurve(Vec3(-38f, 0f, 10f), Vec3(-28f, 0f, 0f), 1f, 60f),
                "r_upper_arm" to BoneMotionCurve(Vec3(-112f, 0f, 24f), Vec3(50f, 0f, 20f), 1f),
                "r_forearm" to BoneMotionCurve(Vec3(-38f, 0f, -10f), Vec3(28f, 0f, 0f), 1f, 60f),
                "l_thigh" to BoneMotionCurve(Vec3(8f, 0f, -4f), Vec3(22f, 0f, 0f), 2f),
                "l_shin" to BoneMotionCurve(Vec3(22f, 0f, 0f), Vec3(20f, 0f, 0f), 2f, 90f, clampPositiveX = true),
                "r_thigh" to BoneMotionCurve(Vec3(8f, 0f, 4f), Vec3(-22f, 0f, 0f), 2f),
                "r_shin" to BoneMotionCurve(Vec3(22f, 0f, 0f), Vec3(-20f, 0f, 0f), 2f, 90f, clampPositiveX = true)
            )
        ),
        FullBodyAnimationSpec(
            id = "fb_tripping_recover",
            name = "Tripping & Recovering",
            category = FullBodyCategory.IDLE_WALK,
            tags = "stumble trip slip comedy balance recover almost fall",
            defaultDurationFrames = 54,
            isLooping = false,
            motionShape = FullBodyMotionShape.ONE_SHOT_HOLD,
            expressionId = "expr_fear",
            oneShotKeyframes = listOf(
                OneShotPoseKeyframe(
                    0.0f, Vec3.ZERO, Vec3.ZERO,
                    mapOf("spine" to Vec3(4f, 0f, 0f), "l_thigh" to Vec3(-24f, 0f, -4f), "l_shin" to Vec3(28f, 0f, 0f), "r_thigh" to Vec3(16f, 0f, 4f), "r_shin" to Vec3(16f, 0f, 0f))
                ),
                OneShotPoseKeyframe(
                    0.32f, Vec3(0f, -0.14f, 0.12f), Vec3(34f, 6f, -10f),
                    mapOf("spine" to Vec3(28f, -10f, 8f), "head" to Vec3(-20f, 0f, 0f), "l_upper_arm" to Vec3(-108f, 0f, -42f), "l_forearm" to Vec3(-24f, 0f, 0f), "r_upper_arm" to Vec3(-96f, 0f, 48f), "r_forearm" to Vec3(-32f, 0f, 0f), "l_thigh" to Vec3(-48f, 0f, -8f), "l_shin" to Vec3(76f, 0f, 0f), "r_thigh" to Vec3(32f, 0f, 8f), "r_shin" to Vec3(42f, 0f, 0f))
                ),
                OneShotPoseKeyframe(
                    0.68f, Vec3(0f, -0.08f, 0.18f), Vec3(10f, -4f, 6f),
                    mapOf("spine" to Vec3(12f, 6f, -4f), "l_upper_arm" to Vec3(-52f, 0f, -36f), "l_forearm" to Vec3(-38f, 0f, 0f), "r_upper_arm" to Vec3(-62f, 0f, 38f), "r_forearm" to Vec3(-42f, 0f, 0f), "l_thigh" to Vec3(-32f, 0f, -6f), "l_shin" to Vec3(46f, 0f, 0f), "r_thigh" to Vec3(-12f, 0f, 6f), "r_shin" to Vec3(22f, 0f, 0f))
                ),
                OneShotPoseKeyframe(
                    1.0f, Vec3(0f, 0f, 0.18f), Vec3.ZERO,
                    mapOf("spine" to Vec3(2f, 0f, 0f), "l_upper_arm" to Vec3(0f, 0f, -10f), "l_forearm" to Vec3(-16f, 0f, 0f), "r_upper_arm" to Vec3(0f, 0f, 10f), "r_forearm" to Vec3(-16f, 0f, 0f), "l_thigh" to Vec3(-4f, 0f, -4f), "l_shin" to Vec3(8f, 0f, 0f), "r_thigh" to Vec3(-4f, 0f, 4f), "r_shin" to Vec3(8f, 0f, 0f))
                )
            )
        ),
        FullBodyAnimationSpec(
            id = "fb_slipping_falling",
            name = "Slipping & Falling",
            category = FullBodyCategory.SITTING_LYING,
            tags = "slip banana fall backward crash comedy drop",
            defaultDurationFrames = 52,
            isLooping = false,
            motionShape = FullBodyMotionShape.ONE_SHOT_HOLD,
            expressionId = "expr_fear",
            oneShotKeyframes = listOf(
                OneShotPoseKeyframe(
                    0.0f, Vec3.ZERO, Vec3.ZERO,
                    mapOf("l_thigh" to Vec3(-22f, 0f, -4f), "l_shin" to Vec3(14f, 0f, 0f), "r_thigh" to Vec3(12f, 0f, 4f), "r_shin" to Vec3(18f, 0f, 0f))
                ),
                OneShotPoseKeyframe(
                    0.28f, Vec3(0f, 0.08f, -0.05f), Vec3(-32f, 0f, 6f),
                    mapOf("spine" to Vec3(-16f, 0f, 0f), "l_upper_arm" to Vec3(-130f, 0f, -38f), "l_forearm" to Vec3(-18f, 0f, 0f), "r_upper_arm" to Vec3(-136f, 0f, 42f), "r_forearm" to Vec3(-20f, 0f, 0f), "l_thigh" to Vec3(-74f, 0f, -10f), "l_shin" to Vec3(12f, 0f, 0f), "r_thigh" to Vec3(-42f, 0f, 8f), "r_shin" to Vec3(46f, 0f, 0f))
                ),
                OneShotPoseKeyframe(
                    0.72f, Vec3(0f, -0.78f, -0.18f), Vec3(-86f, 0f, 4f),
                    mapOf("spine" to Vec3(8f, 0f, 0f), "head" to Vec3(18f, 0f, 0f), "l_upper_arm" to Vec3(-24f, 0f, -46f), "l_forearm" to Vec3(-24f, 0f, 0f), "r_upper_arm" to Vec3(-20f, 0f, 48f), "r_forearm" to Vec3(-28f, 0f, 0f), "l_thigh" to Vec3(-28f, 0f, -12f), "l_shin" to Vec3(44f, 0f, 0f), "r_thigh" to Vec3(-18f, 0f, 12f), "r_shin" to Vec3(32f, 0f, 0f))
                ),
                OneShotPoseKeyframe(
                    1.0f, Vec3(0f, -0.82f, -0.20f), Vec3(-88f, 0f, 2f),
                    mapOf("spine" to Vec3(2f, 0f, 0f), "head" to Vec3(10f, 12f, 0f), "l_upper_arm" to Vec3(-10f, 0f, -36f), "l_forearm" to Vec3(-22f, 0f, 0f), "r_upper_arm" to Vec3(-12f, 0f, 38f), "r_forearm" to Vec3(-26f, 0f, 0f), "l_thigh" to Vec3(-6f, 0f, -10f), "l_shin" to Vec3(14f, 0f, 0f), "r_thigh" to Vec3(-8f, 0f, 10f), "r_shin" to Vec3(18f, 0f, 0f))
                )
            )
        ),
        FullBodyAnimationSpec(
            id = "fb_getting_up_floor",
            name = "Getting Up From Floor",
            category = FullBodyCategory.SITTING_LYING,
            tags = "stand up rise wake up recover from ground floor",
            defaultDurationFrames = 68,
            isLooping = false,
            motionShape = FullBodyMotionShape.ONE_SHOT_HOLD,
            expressionId = "expr_idle_happy",
            oneShotKeyframes = listOf(
                OneShotPoseKeyframe(
                    0.0f, Vec3(0f, -0.82f, 0f), Vec3(-86f, 0f, 0f),
                    mapOf("spine" to Vec3(6f, 0f, 0f), "l_upper_arm" to Vec3(-14f, 0f, -28f), "l_forearm" to Vec3(-28f, 0f, 0f), "r_upper_arm" to Vec3(-14f, 0f, 28f), "r_forearm" to Vec3(-28f, 0f, 0f), "l_thigh" to Vec3(-10f, 0f, -8f), "l_shin" to Vec3(20f, 0f, 0f), "r_thigh" to Vec3(-10f, 0f, 8f), "r_shin" to Vec3(20f, 0f, 0f))
                ),
                OneShotPoseKeyframe(
                    0.35f, Vec3(0f, -0.58f, 0f), Vec3(-20f, 0f, 0f),
                    mapOf("spine" to Vec3(32f, 0f, 0f), "l_upper_arm" to Vec3(26f, 0f, -18f), "l_forearm" to Vec3(-32f, 0f, 0f), "r_upper_arm" to Vec3(26f, 0f, 18f), "r_forearm" to Vec3(-32f, 0f, 0f), "l_thigh" to Vec3(-82f, 0f, -10f), "l_shin" to Vec3(112f, 0f, 0f), "r_thigh" to Vec3(-68f, 0f, 10f), "r_shin" to Vec3(104f, 0f, 0f))
                ),
                OneShotPoseKeyframe(
                    0.70f, Vec3(0f, -0.26f, 0f), Vec3(12f, 0f, 0f),
                    mapOf("spine" to Vec3(28f, 0f, 0f), "l_upper_arm" to Vec3(-36f, 0f, -14f), "l_forearm" to Vec3(-42f, 0f, 0f), "r_upper_arm" to Vec3(-42f, 0f, 14f), "r_forearm" to Vec3(-38f, 0f, 0f), "l_thigh" to Vec3(-56f, 0f, -6f), "l_shin" to Vec3(84f, 0f, 0f), "r_thigh" to Vec3(-44f, 0f, 6f), "r_shin" to Vec3(68f, 0f, 0f))
                ),
                OneShotPoseKeyframe(
                    1.0f, Vec3.ZERO, Vec3.ZERO,
                    mapOf("spine" to Vec3(0f, 0f, 0f), "l_upper_arm" to Vec3(0f, 0f, -8f), "l_forearm" to Vec3(-12f, 0f, 0f), "r_upper_arm" to Vec3(0f, 0f, 8f), "r_forearm" to Vec3(-12f, 0f, 0f), "l_thigh" to Vec3(-2f, 0f, -3f), "l_shin" to Vec3(4f, 0f, 0f), "r_thigh" to Vec3(-2f, 0f, 3f), "r_shin" to Vec3(4f, 0f, 0f))
                )
            )
        ),
        FullBodyAnimationSpec(
            id = "fb_getting_up_chair",
            name = "Getting Up From Chair",
            category = FullBodyCategory.SITTING_LYING,
            tags = "stand up chair bench rise seated transition",
            defaultDurationFrames = 48,
            isLooping = false,
            motionShape = FullBodyMotionShape.ONE_SHOT_HOLD,
            expressionId = "expr_idle_happy",
            oneShotKeyframes = listOf(
                OneShotPoseKeyframe(
                    0.0f, Vec3(0f, -0.36f, 0f), Vec3.ZERO,
                    mapOf("spine" to Vec3(4f, 0f, 0f), "l_upper_arm" to Vec3(-26f, 0f, -10f), "l_forearm" to Vec3(-56f, 0f, 0f), "r_upper_arm" to Vec3(-26f, 0f, 10f), "r_forearm" to Vec3(-56f, 0f, 0f), "l_thigh" to Vec3(-86f, 0f, -5f), "l_shin" to Vec3(86f, 0f, 0f), "r_thigh" to Vec3(-86f, 0f, 5f), "r_shin" to Vec3(86f, 0f, 0f))
                ),
                OneShotPoseKeyframe(
                    0.40f, Vec3(0f, -0.28f, 0.08f), Vec3(8f, 0f, 0f),
                    mapOf("spine" to Vec3(26f, 0f, 0f), "l_upper_arm" to Vec3(-28f, 0f, -14f), "l_forearm" to Vec3(-42f, 0f, 0f), "r_upper_arm" to Vec3(-28f, 0f, 14f), "r_forearm" to Vec3(-42f, 0f, 0f), "l_thigh" to Vec3(-68f, 0f, -5f), "l_shin" to Vec3(84f, 0f, 0f), "r_thigh" to Vec3(-68f, 0f, 5f), "r_shin" to Vec3(84f, 0f, 0f))
                ),
                OneShotPoseKeyframe(
                    0.76f, Vec3(0f, -0.06f, 0.12f), Vec3(2f, 0f, 0f),
                    mapOf("spine" to Vec3(10f, 0f, 0f), "l_upper_arm" to Vec3(-8f, 0f, -10f), "l_forearm" to Vec3(-20f, 0f, 0f), "r_upper_arm" to Vec3(-8f, 0f, 10f), "r_forearm" to Vec3(-20f, 0f, 0f), "l_thigh" to Vec3(-18f, 0f, -4f), "l_shin" to Vec3(24f, 0f, 0f), "r_thigh" to Vec3(-18f, 0f, 4f), "r_shin" to Vec3(24f, 0f, 0f))
                ),
                OneShotPoseKeyframe(
                    1.0f, Vec3(0f, 0f, 0.12f), Vec3.ZERO,
                    mapOf("spine" to Vec3(0f, 0f, 0f), "l_upper_arm" to Vec3(0f, 0f, -8f), "l_forearm" to Vec3(-12f, 0f, 0f), "r_upper_arm" to Vec3(0f, 0f, 8f), "r_forearm" to Vec3(-12f, 0f, 0f), "l_thigh" to Vec3(-2f, 0f, -3f), "l_shin" to Vec3(4f, 0f, 0f), "r_thigh" to Vec3(-2f, 0f, 3f), "r_shin" to Vec3(4f, 0f, 0f))
                )
            )
        ),
        FullBodyAnimationSpec(
            id = "fb_turning_around_180",
            name = "Turning Around 180",
            category = FullBodyCategory.IDLE_WALK,
            tags = "turn around spin pivot 180 rotate face back",
            defaultDurationFrames = 44,
            isLooping = false,
            motionShape = FullBodyMotionShape.ONE_SHOT_HOLD,
            expressionId = "expr_look_behind",
            oneShotKeyframes = listOf(
                OneShotPoseKeyframe(
                    0.0f, Vec3.ZERO, Vec3(0f, 0f, 0f),
                    mapOf("head" to Vec3(0f, 18f, 0f), "spine" to Vec3(0f, 10f, 0f), "l_thigh" to Vec3(-4f, 0f, -4f), "r_thigh" to Vec3(-4f, 0f, 4f))
                ),
                OneShotPoseKeyframe(
                    0.45f, Vec3(0f, 0.03f, 0f), Vec3(0f, 86f, 0f),
                    mapOf("head" to Vec3(0f, 36f, 0f), "spine" to Vec3(4f, 22f, 0f), "l_upper_arm" to Vec3(-16f, 0f, -14f), "l_forearm" to Vec3(-32f, 0f, 0f), "r_upper_arm" to Vec3(-12f, 0f, 14f), "r_forearm" to Vec3(-28f, 0f, 0f), "l_thigh" to Vec3(-28f, 0f, -6f), "l_shin" to Vec3(42f, 0f, 0f), "r_thigh" to Vec3(8f, 0f, 6f), "r_shin" to Vec3(14f, 0f, 0f))
                ),
                OneShotPoseKeyframe(
                    0.82f, Vec3(0f, 0.01f, 0f), Vec3(0f, 168f, 0f),
                    mapOf("head" to Vec3(0f, 10f, 0f), "spine" to Vec3(2f, 8f, 0f), "l_thigh" to Vec3(-12f, 0f, -4f), "l_shin" to Vec3(16f, 0f, 0f), "r_thigh" to Vec3(-16f, 0f, 4f), "r_shin" to Vec3(22f, 0f, 0f))
                ),
                OneShotPoseKeyframe(
                    1.0f, Vec3.ZERO, Vec3(0f, 180f, 0f),
                    mapOf("head" to Vec3.ZERO, "spine" to Vec3.ZERO, "l_upper_arm" to Vec3(0f, 0f, -8f), "l_forearm" to Vec3(-12f, 0f, 0f), "r_upper_arm" to Vec3(0f, 0f, 8f), "r_forearm" to Vec3(-12f, 0f, 0f), "l_thigh" to Vec3(-2f, 0f, -3f), "l_shin" to Vec3(4f, 0f, 0f), "r_thigh" to Vec3(-2f, 0f, 3f), "r_shin" to Vec3(4f, 0f, 0f))
                )
            )
        ),

        // =====================================================================
        // 2. EVERYDAY, DESI & STORYTELLING ACTIONS (18 new animations)
        // =====================================================================
        FullBodyAnimationSpec(
            id = "fb_reading_book",
            name = "Reading Book",
            category = FullBodyCategory.EVERYDAY,
            tags = "book study library read page novel student",
            defaultDurationFrames = 72,
            expressionId = "expr_look_down",
            legPartId = "leg_listener",
            boneOverrides = mapOf(
                "spine" to BoneMotionCurve(Vec3(8f, 0f, 0f), Vec3(2f, 0f, 0f), 1f),
                "head" to BoneMotionCurve(Vec3(26f, 0f, 0f), Vec3(3f, 8f, 0f), 1f),
                "l_upper_arm" to BoneMotionCurve(Vec3(-48f, 18f, -10f), Vec3(-3f, 0f, 0f), 1f),
                "l_forearm" to BoneMotionCurve(Vec3(-78f, 0f, 18f)),
                "r_upper_arm" to BoneMotionCurve(Vec3(-48f, -18f, 10f), Vec3(-8f, 4f, 0f), 1f),
                "r_forearm" to BoneMotionCurve(Vec3(-78f, 0f, -18f), Vec3(-14f, 0f, 8f), 1f)
            )
        ),
        FullBodyAnimationSpec(
            id = "fb_writing_studying",
            name = "Writing / Studying",
            category = FullBodyCategory.EVERYDAY,
            tags = "write pen notebook desk exam homework student",
            defaultDurationFrames = 60,
            expressionId = "expr_look_down",
            legPartId = "leg_sitting",
            boneOverrides = mapOf(
                "spine" to BoneMotionCurve(Vec3(20f, 0f, 0f), Vec3(2f, 2f, 0f), 1f),
                "head" to BoneMotionCurve(Vec3(30f, 4f, -4f), Vec3(2f, 6f, 0f), 2f),
                "l_upper_arm" to BoneMotionCurve(Vec3(-48f, 16f, -12f)),
                "l_forearm" to BoneMotionCurve(Vec3(-76f, 0f, 22f)),
                "r_upper_arm" to BoneMotionCurve(Vec3(-52f, -14f, 12f), Vec3(-4f, -6f, 4f), 3f),
                "r_forearm" to BoneMotionCurve(Vec3(-82f, 0f, -16f), Vec3(-6f, 0f, -10f), 3f)
            )
        ),
        FullBodyAnimationSpec(
            id = "fb_using_laptop",
            name = "Using Laptop / Typing",
            category = FullBodyCategory.EVERYDAY,
            tags = "computer keyboard coding office work typing laptop",
            defaultDurationFrames = 56,
            expressionId = "expr_listener_face",
            legPartId = "leg_sitting",
            boneOverrides = mapOf(
                "spine" to BoneMotionCurve(Vec3(12f, 0f, 0f), Vec3(2f, 0f, 0f), 1f),
                "head" to BoneMotionCurve(Vec3(16f, 0f, 0f), Vec3(3f, 4f, 0f), 1f),
                "l_upper_arm" to BoneMotionCurve(Vec3(-44f, 10f, -12f), Vec3(-5f, 0f, 0f), 3f),
                "l_forearm" to BoneMotionCurve(Vec3(-84f, 0f, 16f), Vec3(-10f, 0f, 0f), 4f),
                "r_upper_arm" to BoneMotionCurve(Vec3(-44f, -10f, 12f), Vec3(5f, 0f, 0f), 3f),
                "r_forearm" to BoneMotionCurve(Vec3(-84f, 0f, -16f), Vec3(10f, 0f, 0f), 4f)
            )
        ),
        FullBodyAnimationSpec(
            id = "fb_sweeping_jhadu",
            name = "Sweeping Floor (Jhadu)",
            category = FullBodyCategory.VILLAGE_DESI,
            tags = "broom jhadu clean house village floor sweep home",
            defaultDurationFrames = 48,
            enableCounterRotation = true,
            expressionId = "expr_cleaning_field",
            rootOffsetY = -0.14f,
            rootSwayX = 0.06f,
            boneOverrides = mapOf(
                "hips" to BoneMotionCurve(Vec3(18f, 0f, 0f), Vec3(4f, 12f, 6f), 1f),
                "spine" to BoneMotionCurve(Vec3(34f, 0f, 0f), Vec3(6f, -20f, 8f), 1f),
                "head" to BoneMotionCurve(Vec3(18f, 0f, 0f), Vec3(4f, -10f, 0f), 1f),
                "l_upper_arm" to BoneMotionCurve(Vec3(-32f, 8f, -18f), Vec3(-10f, 0f, 0f), 1f),
                "l_forearm" to BoneMotionCurve(Vec3(-48f, 0f, 22f)),
                "r_upper_arm" to BoneMotionCurve(Vec3(-62f, -14f, 14f), Vec3(-16f, 26f, 14f), 2f),
                "r_forearm" to BoneMotionCurve(Vec3(-42f, 0f, -12f), Vec3(-14f, 0f, -18f), 2f),
                "l_thigh" to BoneMotionCurve(Vec3(-32f, 0f, -10f)),
                "l_shin" to BoneMotionCurve(Vec3(46f, 0f, 0f), clampPositiveX = true),
                "r_thigh" to BoneMotionCurve(Vec3(-26f, 0f, 10f)),
                "r_shin" to BoneMotionCurve(Vec3(40f, 0f, 0f), clampPositiveX = true)
            )
        ),
        FullBodyAnimationSpec(
            id = "fb_washing_clothes",
            name = "Washing Clothes",
            category = FullBodyCategory.VILLAGE_DESI,
            tags = "laundry kapde dhona scrub village river bucket wash",
            defaultDurationFrames = 48,
            expressionId = "expr_cleaning_field",
            rootOffsetY = -0.44f,
            rootBobAmp = 0.03f,
            rootBobFreq = 2f,
            boneOverrides = mapOf(
                "spine" to BoneMotionCurve(Vec3(30f, 0f, 0f), Vec3(10f, 0f, 0f), 2f),
                "head" to BoneMotionCurve(Vec3(16f, 0f, 0f), Vec3(6f, 0f, 0f), 2f),
                "l_upper_arm" to BoneMotionCurve(Vec3(-58f, 14f, -12f), Vec3(-22f, 0f, 0f), 2f),
                "l_forearm" to BoneMotionCurve(Vec3(-64f, 0f, 18f), Vec3(20f, 0f, 0f), 2f),
                "r_upper_arm" to BoneMotionCurve(Vec3(-58f, -14f, 12f), Vec3(-22f, 0f, 0f), 2f, 40f),
                "r_forearm" to BoneMotionCurve(Vec3(-64f, 0f, -18f), Vec3(20f, 0f, 0f), 2f, 40f),
                "l_thigh" to BoneMotionCurve(Vec3(-98f, -14f, -18f)),
                "l_shin" to BoneMotionCurve(Vec3(128f, 0f, 0f), clampPositiveX = true),
                "r_thigh" to BoneMotionCurve(Vec3(-98f, 14f, 18f)),
                "r_shin" to BoneMotionCurve(Vec3(128f, 0f, 0f), clampPositiveX = true)
            )
        ),
        FullBodyAnimationSpec(
            id = "fb_watering_plants",
            name = "Watering Plants",
            category = FullBodyCategory.EVERYDAY,
            tags = "garden flowers pour watering can plant nature",
            defaultDurationFrames = 64,
            expressionId = "expr_idle_happy",
            legPartId = "leg_listener",
            boneOverrides = mapOf(
                "spine" to BoneMotionCurve(Vec3(12f, 6f, 0f), Vec3(4f, 12f, 0f), 1f),
                "l_upper_arm" to BoneMotionCurve(Vec3(-28f, 10f, -14f), Vec3(-8f, 0f, 0f), 1f),
                "l_forearm" to BoneMotionCurve(Vec3(-52f, 0f, 16f)),
                "r_upper_arm" to BoneMotionCurve(Vec3(-64f, -10f, 12f), Vec3(-12f, -14f, 6f), 1f),
                "r_forearm" to BoneMotionCurve(Vec3(-56f, 0f, -10f), Vec3(-10f, 0f, -14f), 1f)
            )
        ),
        FullBodyAnimationSpec(
            id = "fb_praying_aarti",
            name = "Praying / Puja Aarti",
            category = FullBodyCategory.VILLAGE_DESI,
            tags = "puja aarti diya temple worship mandir bhakti spiritual",
            defaultDurationFrames = 64,
            expressionId = "expr_gods_ashirwaad",
            legPartId = "leg_gods_ashirwaad",
            boneOverrides = mapOf(
                "spine" to BoneMotionCurve(Vec3(4f, 0f, 0f), Vec3(3f, 6f, 4f), 1f),
                "l_upper_arm" to BoneMotionCurve(Vec3(-32f, 12f, -10f), Vec3(-4f, 0f, 0f), 1f),
                "l_forearm" to BoneMotionCurve(Vec3(-74f, 0f, 18f)),
                "r_upper_arm" to BoneMotionCurve(Vec3(-76f, -10f, 14f), Vec3(-18f, 18f, 16f), 1f),
                "r_forearm" to BoneMotionCurve(Vec3(-68f, 0f, -10f), Vec3(-14f, 0f, -16f), 1f, 90f)
            )
        ),
        FullBodyAnimationSpec(
            id = "fb_touching_elders_feet",
            name = "Touching Elders Feet (Pranam)",
            category = FullBodyCategory.VILLAGE_DESI,
            tags = "pranam charan sparsh respect bless indian bow feet",
            defaultDurationFrames = 64,
            isLooping = false,
            motionShape = FullBodyMotionShape.ONE_SHOT_HOLD,
            expressionId = "expr_gods_ashirwaad",
            oneShotKeyframes = listOf(
                OneShotPoseKeyframe(
                    0.0f, Vec3.ZERO, Vec3.ZERO,
                    mapOf("spine" to Vec3(6f, 0f, 0f), "l_upper_arm" to Vec3(-28f, 14f, -8f), "l_forearm" to Vec3(-62f, 0f, 16f), "r_upper_arm" to Vec3(-28f, -14f, 8f), "r_forearm" to Vec3(-62f, 0f, -16f))
                ),
                OneShotPoseKeyframe(
                    0.48f, Vec3(0f, -0.24f, 0.06f), Vec3(24f, 0f, 0f),
                    mapOf("spine" to Vec3(52f, 0f, 0f), "head" to Vec3(20f, 0f, 0f), "l_upper_arm" to Vec3(-94f, 12f, -6f), "l_forearm" to Vec3(-14f, 0f, 10f), "r_upper_arm" to Vec3(-94f, -12f, 6f), "r_forearm" to Vec3(-14f, 0f, -10f), "l_thigh" to Vec3(-42f, 0f, -6f), "l_shin" to Vec3(64f, 0f, 0f), "r_thigh" to Vec3(-42f, 0f, 6f), "r_shin" to Vec3(64f, 0f, 0f))
                ),
                OneShotPoseKeyframe(
                    0.78f, Vec3(0f, -0.10f, 0.02f), Vec3(8f, 0f, 0f),
                    mapOf("spine" to Vec3(22f, 0f, 0f), "l_upper_arm" to Vec3(-48f, 18f, 12f), "l_forearm" to Vec3(-94f, 0f, 26f), "r_upper_arm" to Vec3(-48f, -18f, -12f), "r_forearm" to Vec3(-94f, 0f, -26f), "l_thigh" to Vec3(-16f, 0f, -4f), "l_shin" to Vec3(24f, 0f, 0f), "r_thigh" to Vec3(-16f, 0f, 4f), "r_shin" to Vec3(24f, 0f, 0f))
                ),
                OneShotPoseKeyframe(
                    1.0f, Vec3.ZERO, Vec3.ZERO,
                    mapOf("spine" to Vec3(8f, 0f, 0f), "l_upper_arm" to Vec3(-42f, 22f, 16f), "l_forearm" to Vec3(-98f, 0f, 30f), "r_upper_arm" to Vec3(-42f, -22f, -16f), "r_forearm" to Vec3(-98f, 0f, -30f))
                )
            )
        ),
        FullBodyAnimationSpec(
            id = "fb_serving_food",
            name = "Serving Food",
            category = FullBodyCategory.VILLAGE_DESI,
            tags = "serve meal thali ladle guest host hospitality food",
            defaultDurationFrames = 60,
            expressionId = "expr_idle_happy",
            legPartId = "leg_listener",
            boneOverrides = mapOf(
                "spine" to BoneMotionCurve(Vec3(16f, 0f, 0f), Vec3(8f, 8f, 0f), 1f),
                "l_upper_arm" to BoneMotionCurve(Vec3(-48f, 16f, -10f), Vec3(-6f, 0f, 0f), 1f),
                "l_forearm" to BoneMotionCurve(Vec3(-84f, 0f, 20f)),
                "r_upper_arm" to BoneMotionCurve(Vec3(-64f, -10f, 10f), Vec3(-22f, -8f, 6f), 1f),
                "r_forearm" to BoneMotionCurve(Vec3(-66f, 0f, -14f), Vec3(24f, 0f, -8f), 1f)
            )
        ),
        FullBodyAnimationSpec(
            id = "fb_opening_umbrella",
            name = "Opening Umbrella",
            category = FullBodyCategory.EVERYDAY,
            tags = "rain monsoon umbrella chhatri open weather",
            defaultDurationFrames = 52,
            isLooping = false,
            motionShape = FullBodyMotionShape.ONE_SHOT_HOLD,
            expressionId = "expr_look_up",
            oneShotKeyframes = listOf(
                OneShotPoseKeyframe(
                    0.0f, Vec3.ZERO, Vec3.ZERO,
                    mapOf("l_upper_arm" to Vec3(-34f, 12f, -10f), "l_forearm" to Vec3(-68f, 0f, 16f), "r_upper_arm" to Vec3(-38f, -12f, 10f), "r_forearm" to Vec3(-72f, 0f, -16f))
                ),
                OneShotPoseKeyframe(
                    0.45f, Vec3(0f, 0.02f, 0f), Vec3.ZERO,
                    mapOf("spine" to Vec3(-4f, 0f, 0f), "l_upper_arm" to Vec3(-72f, 16f, -8f), "l_forearm" to Vec3(-92f, 0f, 20f), "r_upper_arm" to Vec3(-88f, -14f, 10f), "r_forearm" to Vec3(-88f, 0f, -18f))
                ),
                OneShotPoseKeyframe(
                    1.0f, Vec3.ZERO, Vec3.ZERO,
                    mapOf("spine" to Vec3(0f, 0f, 0f), "l_upper_arm" to Vec3(-6f, 0f, -10f), "l_forearm" to Vec3(-16f, 0f, 0f), "r_upper_arm" to Vec3(-122f, -10f, 18f), "r_forearm" to Vec3(-74f, 0f, -12f))
                )
            )
        ),
        FullBodyAnimationSpec(
            id = "fb_knocking_door",
            name = "Knocking On Door",
            category = FullBodyCategory.EVERYDAY,
            tags = "knock door visit neighbor arrive tap",
            defaultDurationFrames = 48,
            motionShape = FullBodyMotionShape.PUNCHY_ACTION,
            expressionId = "expr_listener_face",
            legPartId = "leg_listener",
            boneOverrides = mapOf(
                "spine" to BoneMotionCurve(Vec3(6f, -6f, 0f), Vec3(3f, 4f, 0f), 2f),
                "l_upper_arm" to BoneMotionCurve(Vec3(-6f, 0f, -10f)),
                "l_forearm" to BoneMotionCurve(Vec3(-18f, 0f, 0f)),
                "r_upper_arm" to BoneMotionCurve(Vec3(-84f, -10f, 14f), Vec3(-14f, 0f, 0f), 3f),
                "r_forearm" to BoneMotionCurve(Vec3(-88f, 0f, -10f), Vec3(24f, 0f, 0f), 3f)
            )
        ),
        FullBodyAnimationSpec(
            id = "fb_pushing_heavy",
            name = "Pushing Heavy Object",
            category = FullBodyCategory.EVERYDAY,
            tags = "push box car heavy strain effort move",
            defaultDurationFrames = 56,
            enableCounterRotation = true,
            expressionId = "expr_carrying_heavy_bori",
            rootOffsetY = -0.14f,
            rootPitchX = 18f,
            boneOverrides = mapOf(
                "spine" to BoneMotionCurve(Vec3(26f, 0f, 0f), Vec3(6f, 6f, 0f), 2f),
                "l_upper_arm" to BoneMotionCurve(Vec3(-92f, 8f, -10f), Vec3(-6f, 0f, 0f), 2f),
                "l_forearm" to BoneMotionCurve(Vec3(-18f, 0f, 6f), Vec3(-10f, 0f, 0f), 2f),
                "r_upper_arm" to BoneMotionCurve(Vec3(-92f, -8f, 10f), Vec3(-6f, 0f, 0f), 2f),
                "r_forearm" to BoneMotionCurve(Vec3(-18f, 0f, -6f), Vec3(-10f, 0f, 0f), 2f),
                "l_thigh" to BoneMotionCurve(Vec3(-44f, 0f, -6f), Vec3(14f, 0f, 0f), 1f),
                "l_shin" to BoneMotionCurve(Vec3(58f, 0f, 0f), Vec3(-12f, 0f, 0f), 1f, clampPositiveX = true),
                "r_thigh" to BoneMotionCurve(Vec3(18f, 0f, 6f), Vec3(-14f, 0f, 0f), 1f),
                "r_shin" to BoneMotionCurve(Vec3(28f, 0f, 0f), Vec3(12f, 0f, 0f), 1f, clampPositiveX = true)
            )
        ),
        FullBodyAnimationSpec(
            id = "fb_pulling_rope",
            name = "Pulling Rope",
            category = FullBodyCategory.ACTION_COMBAT,
            tags = "tug of war pull rope well water haul heavy",
            defaultDurationFrames = 52,
            motionShape = FullBodyMotionShape.PUNCHY_ACTION,
            enableCounterRotation = true,
            expressionId = "expr_carrying_heavy_bori",
            rootOffsetY = -0.14f,
            rootPitchX = -14f,
            boneOverrides = mapOf(
                "spine" to BoneMotionCurve(Vec3(-14f, 0f, 0f), Vec3(-12f, 14f, 0f), 1f),
                "l_upper_arm" to BoneMotionCurve(Vec3(-76f, 14f, -10f), Vec3(-32f, 0f, 0f), 1f),
                "l_forearm" to BoneMotionCurve(Vec3(-58f, 0f, 12f), Vec3(-38f, 0f, 0f), 1f, 90f),
                "r_upper_arm" to BoneMotionCurve(Vec3(-76f, -14f, 10f), Vec3(32f, 0f, 0f), 1f),
                "r_forearm" to BoneMotionCurve(Vec3(-58f, 0f, -12f), Vec3(38f, 0f, 0f), 1f, 90f),
                "l_thigh" to BoneMotionCurve(Vec3(-38f, 0f, -8f), Vec3(10f, 0f, 0f), 1f),
                "l_shin" to BoneMotionCurve(Vec3(48f, 0f, 0f), clampPositiveX = true),
                "r_thigh" to BoneMotionCurve(Vec3(12f, 0f, 8f), Vec3(-10f, 0f, 0f), 1f),
                "r_shin" to BoneMotionCurve(Vec3(34f, 0f, 0f), clampPositiveX = true)
            )
        ),
        FullBodyAnimationSpec(
            id = "fb_picking_up_ground",
            name = "Picking Up From Ground",
            category = FullBodyCategory.EVERYDAY,
            tags = "grab lift bend pick up floor item object",
            defaultDurationFrames = 56,
            isLooping = false,
            motionShape = FullBodyMotionShape.ONE_SHOT_HOLD,
            expressionId = "expr_look_down",
            oneShotKeyframes = listOf(
                OneShotPoseKeyframe(
                    0.0f, Vec3.ZERO, Vec3.ZERO,
                    mapOf("spine" to Vec3(4f, 0f, 0f), "l_thigh" to Vec3(-4f, 0f, -4f), "r_thigh" to Vec3(-4f, 0f, 4f))
                ),
                OneShotPoseKeyframe(
                    0.46f, Vec3(0f, -0.34f, 0.04f), Vec3(14f, 0f, 0f),
                    mapOf("spine" to Vec3(46f, -8f, 0f), "head" to Vec3(18f, 0f, 0f), "l_upper_arm" to Vec3(-32f, 0f, -14f), "l_forearm" to Vec3(-38f, 0f, 0f), "r_upper_arm" to Vec3(-98f, -8f, 6f), "r_forearm" to Vec3(-14f, 0f, 0f), "l_thigh" to Vec3(-62f, 0f, -8f), "l_shin" to Vec3(92f, 0f, 0f), "r_thigh" to Vec3(-52f, 0f, 8f), "r_shin" to Vec3(84f, 0f, 0f))
                ),
                OneShotPoseKeyframe(
                    1.0f, Vec3.ZERO, Vec3.ZERO,
                    mapOf("spine" to Vec3(2f, 0f, 0f), "l_upper_arm" to Vec3(-6f, 0f, -8f), "l_forearm" to Vec3(-18f, 0f, 0f), "r_upper_arm" to Vec3(-46f, -10f, 10f), "r_forearm" to Vec3(-74f, 0f, -10f), "l_thigh" to Vec3(-2f, 0f, -3f), "l_shin" to Vec3(4f, 0f, 0f), "r_thigh" to Vec3(-2f, 0f, 3f), "r_shin" to Vec3(4f, 0f, 0f))
                )
            )
        ),
        FullBodyAnimationSpec(
            id = "fb_throwing_object",
            name = "Throwing Object",
            category = FullBodyCategory.ACTION_COMBAT,
            tags = "throw ball stone toss pitch cricket fling",
            defaultDurationFrames = 42,
            motionShape = FullBodyMotionShape.PUNCHY_ACTION,
            enableCounterRotation = true,
            expressionId = "expr_kick",
            rootBobAmp = 0.04f,
            rootBobFreq = 1f,
            boneOverrides = mapOf(
                "hips" to BoneMotionCurve(Vec3(4f, -10f, 0f), Vec3(4f, 26f, 0f), 1f),
                "spine" to BoneMotionCurve(Vec3(10f, -14f, 0f), Vec3(14f, 38f, 6f), 1f),
                "l_upper_arm" to BoneMotionCurve(Vec3(-58f, 18f, -24f), Vec3(24f, 0f, -12f), 1f),
                "l_forearm" to BoneMotionCurve(Vec3(-42f, 0f, 12f)),
                "r_upper_arm" to BoneMotionCurve(Vec3(-92f, -22f, 38f), Vec3(-62f, 24f, -18f), 1f),
                "r_forearm" to BoneMotionCurve(Vec3(-58f, 0f, -12f), Vec3(42f, 0f, 0f), 1f, 35f),
                "l_thigh" to BoneMotionCurve(Vec3(-26f, 0f, -8f), Vec3(-12f, 0f, 0f), 1f),
                "l_shin" to BoneMotionCurve(Vec3(34f, 0f, 0f), clampPositiveX = true),
                "r_thigh" to BoneMotionCurve(Vec3(16f, 0f, 8f), Vec3(-14f, 0f, 0f), 1f),
                "r_shin" to BoneMotionCurve(Vec3(26f, 0f, 0f), clampPositiveX = true)
            )
        ),
        FullBodyAnimationSpec(
            id = "fb_catching_object",
            name = "Catching Object",
            category = FullBodyCategory.ACTION_COMBAT,
            tags = "catch ball grab cricket receive hands",
            defaultDurationFrames = 44,
            isLooping = false,
            motionShape = FullBodyMotionShape.ONE_SHOT_HOLD,
            expressionId = "expr_idea_face",
            oneShotKeyframes = listOf(
                OneShotPoseKeyframe(
                    0.0f, Vec3(0f, -0.06f, 0f), Vec3.ZERO,
                    mapOf("spine" to Vec3(10f, 0f, 0f), "l_upper_arm" to Vec3(-74f, 16f, -12f), "l_forearm" to Vec3(-42f, 0f, 14f), "r_upper_arm" to Vec3(-74f, -16f, 12f), "r_forearm" to Vec3(-42f, 0f, -14f), "l_thigh" to Vec3(-22f, 0f, -8f), "l_shin" to Vec3(32f, 0f, 0f), "r_thigh" to Vec3(-22f, 0f, 8f), "r_shin" to Vec3(32f, 0f, 0f))
                ),
                OneShotPoseKeyframe(
                    0.45f, Vec3(0f, -0.14f, -0.04f), Vec3(-6f, 0f, 0f),
                    mapOf("spine" to Vec3(-4f, 0f, 0f), "l_upper_arm" to Vec3(-52f, 22f, -6f), "l_forearm" to Vec3(-98f, 0f, 22f), "r_upper_arm" to Vec3(-52f, -22f, 6f), "r_forearm" to Vec3(-98f, 0f, -22f), "l_thigh" to Vec3(-34f, 0f, -8f), "l_shin" to Vec3(52f, 0f, 0f), "r_thigh" to Vec3(-34f, 0f, 8f), "r_shin" to Vec3(52f, 0f, 0f))
                ),
                OneShotPoseKeyframe(
                    1.0f, Vec3.ZERO, Vec3.ZERO,
                    mapOf("spine" to Vec3(4f, 0f, 0f), "l_upper_arm" to Vec3(-42f, 18f, -8f), "l_forearm" to Vec3(-86f, 0f, 18f), "r_upper_arm" to Vec3(-42f, -18f, 8f), "r_forearm" to Vec3(-86f, 0f, -18f), "l_thigh" to Vec3(-8f, 0f, -5f), "l_shin" to Vec3(12f, 0f, 0f), "r_thigh" to Vec3(-8f, 0f, 5f), "r_shin" to Vec3(12f, 0f, 0f))
                )
            )
        ),
        FullBodyAnimationSpec(
            id = "fb_waving_both_hands",
            name = "Waving Both Hands",
            category = FullBodyCategory.EVERYDAY,
            tags = "hello welcome taxi help wave two hands greet",
            defaultDurationFrames = 48,
            expressionId = "expr_idle_happy",
            legPartId = "leg_carefree",
            boneOverrides = mapOf(
                "spine" to BoneMotionCurve(Vec3(-4f, 0f, 0f), Vec3(3f, 0f, 6f), 1f),
                "l_upper_arm" to BoneMotionCurve(Vec3(-136f, 10f, -34f), Vec3(0f, 0f, -18f), 2f),
                "l_forearm" to BoneMotionCurve(Vec3(-26f, 0f, 10f), Vec3(0f, 0f, -26f), 2f, 30f),
                "r_upper_arm" to BoneMotionCurve(Vec3(-136f, -10f, 34f), Vec3(0f, 0f, 18f), 2f),
                "r_forearm" to BoneMotionCurve(Vec3(-26f, 0f, -10f), Vec3(0f, 0f, 26f), 2f, 30f)
            )
        ),
        FullBodyAnimationSpec(
            id = "fb_shaking_hands",
            name = "Shaking Hands",
            category = FullBodyCategory.EVERYDAY,
            tags = "handshake deal greet friend meet business",
            defaultDurationFrames = 52,
            expressionId = "expr_idle_happy",
            legPartId = "leg_listener",
            boneOverrides = mapOf(
                "spine" to BoneMotionCurve(Vec3(8f, -8f, 0f), Vec3(4f, 0f, 0f), 2f),
                "head" to BoneMotionCurve(Vec3(2f, 4f, 0f), Vec3(5f, 0f, 0f), 2f),
                "l_upper_arm" to BoneMotionCurve(Vec3(-4f, 0f, -8f)),
                "l_forearm" to BoneMotionCurve(Vec3(-18f, 0f, 0f)),
                "r_upper_arm" to BoneMotionCurve(Vec3(-58f, -8f, 8f), Vec3(-12f, 0f, 0f), 2f),
                "r_forearm" to BoneMotionCurve(Vec3(-46f, 0f, -6f), Vec3(-18f, 0f, 0f), 2f)
            )
        ),

        // =====================================================================
        // 3. EXPRESSIVE EMOTIONS, COMEDY & DRAMA (12 new animations)
        // =====================================================================
        FullBodyAnimationSpec(
            id = "fb_shocked_step_back",
            name = "Shocked / Step Back",
            category = FullBodyCategory.EMOTIONS_TALKING,
            tags = "shock gasp jump back surprise horror startled",
            defaultDurationFrames = 46,
            isLooping = false,
            motionShape = FullBodyMotionShape.ONE_SHOT_HOLD,
            expressionId = "expr_fear",
            oneShotKeyframes = listOf(
                OneShotPoseKeyframe(
                    0.0f, Vec3.ZERO, Vec3.ZERO,
                    mapOf("l_upper_arm" to Vec3(-10f, 0f, -10f), "r_upper_arm" to Vec3(-10f, 0f, 10f))
                ),
                OneShotPoseKeyframe(
                    0.34f, Vec3(0f, 0.06f, -0.14f), Vec3(-14f, 0f, 0f),
                    mapOf("spine" to Vec3(-14f, 0f, 0f), "head" to Vec3(-12f, 0f, 0f), "l_upper_arm" to Vec3(-92f, 20f, -24f), "l_forearm" to Vec3(-82f, 0f, 20f), "r_upper_arm" to Vec3(-92f, -20f, 24f), "r_forearm" to Vec3(-82f, 0f, -20f), "l_thigh" to Vec3(-26f, 0f, -8f), "l_shin" to Vec3(40f, 0f, 0f), "r_thigh" to Vec3(14f, 0f, 8f), "r_shin" to Vec3(24f, 0f, 0f))
                ),
                OneShotPoseKeyframe(
                    1.0f, Vec3(0f, -0.06f, -0.22f), Vec3(-6f, 0f, 0f),
                    mapOf("spine" to Vec3(-8f, 0f, 0f), "l_upper_arm" to Vec3(-68f, 16f, -18f), "l_forearm" to Vec3(-74f, 0f, 14f), "r_upper_arm" to Vec3(-68f, -16f, 18f), "r_forearm" to Vec3(-74f, 0f, -14f), "l_thigh" to Vec3(-22f, 0f, -8f), "l_shin" to Vec3(32f, 0f, 0f), "r_thigh" to Vec3(-14f, 0f, 8f), "r_shin" to Vec3(22f, 0f, 0f))
                )
            )
        ),
        FullBodyAnimationSpec(
            id = "fb_facepalm",
            name = "Facepalm",
            category = FullBodyCategory.EMOTIONS_TALKING,
            tags = "smack forehead cringe fail comedy disappointed oh no",
            defaultDurationFrames = 56,
            motionShape = FullBodyMotionShape.PUNCHY_ACTION,
            expressionId = "expr_fed_up",
            legPartId = "leg_bored",
            boneOverrides = mapOf(
                "spine" to BoneMotionCurve(Vec3(12f, 0f, 0f), Vec3(6f, 0f, 4f), 1f),
                "head" to BoneMotionCurve(Vec3(20f, 0f, -6f), Vec3(6f, 10f, 0f), 1f),
                "l_upper_arm" to BoneMotionCurve(Vec3(-12f, 0f, -34f)),
                "l_forearm" to BoneMotionCurve(Vec3(-26f, 0f, 48f)),
                "r_upper_arm" to BoneMotionCurve(Vec3(-114f, -22f, 14f), Vec3(-14f, 0f, 0f), 1f),
                "r_forearm" to BoneMotionCurve(Vec3(-128f, 0f, -28f), Vec3(-10f, 0f, 0f), 1f)
            )
        ),
        FullBodyAnimationSpec(
            id = "fb_begging_pleading",
            name = "Begging / Pleading",
            category = FullBodyCategory.EMOTIONS_TALKING,
            tags = "please sorry mercy beg plead hands folded drama",
            defaultDurationFrames = 56,
            expressionId = "expr_idle_sad",
            rootOffsetY = -0.18f,
            rootBobAmp = 0.03f,
            rootBobFreq = 2f,
            boneOverrides = mapOf(
                "spine" to BoneMotionCurve(Vec3(22f, 0f, 0f), Vec3(8f, 0f, 4f), 2f),
                "head" to BoneMotionCurve(Vec3(-12f, 0f, 8f), Vec3(6f, 8f, 6f), 2f),
                "l_upper_arm" to BoneMotionCurve(Vec3(-62f, 24f, 12f), Vec3(-12f, 0f, 0f), 2f),
                "l_forearm" to BoneMotionCurve(Vec3(-104f, 0f, 34f), Vec3(-10f, 0f, 0f), 2f),
                "r_upper_arm" to BoneMotionCurve(Vec3(-62f, -24f, -12f), Vec3(-12f, 0f, 0f), 2f),
                "r_forearm" to BoneMotionCurve(Vec3(-104f, 0f, -34f), Vec3(-10f, 0f, 0f), 2f),
                "l_thigh" to BoneMotionCurve(Vec3(-36f, 0f, -6f)),
                "l_shin" to BoneMotionCurve(Vec3(58f, 0f, 0f), clampPositiveX = true),
                "r_thigh" to BoneMotionCurve(Vec3(-36f, 0f, 6f)),
                "r_shin" to BoneMotionCurve(Vec3(58f, 0f, 0f), clampPositiveX = true)
            )
        ),
        FullBodyAnimationSpec(
            id = "fb_fainting_collapse",
            name = "Fainting / Collapse",
            category = FullBodyCategory.SITTING_LYING,
            tags = "faint pass out collapse knocked out unconscious drama",
            defaultDurationFrames = 62,
            isLooping = false,
            motionShape = FullBodyMotionShape.ONE_SHOT_HOLD,
            eyeblinkMode = EyeblinkMode.EYE_CLOSED,
            expressionId = "expr_idle_sad",
            oneShotKeyframes = listOf(
                OneShotPoseKeyframe(
                    0.0f, Vec3.ZERO, Vec3(0f, 0f, 0f),
                    mapOf("spine" to Vec3(6f, 0f, 4f), "head" to Vec3(14f, 0f, 12f), "r_upper_arm" to Vec3(-98f, -14f, 18f), "r_forearm" to Vec3(-110f, 0f, -18f))
                ),
                OneShotPoseKeyframe(
                    0.35f, Vec3(0.05f, -0.26f, 0f), Vec3(-12f, 8f, 16f),
                    mapOf("spine" to Vec3(14f, 6f, 14f), "head" to Vec3(22f, 10f, 20f), "l_upper_arm" to Vec3(12f, 0f, -24f), "l_forearm" to Vec3(-18f, 0f, 0f), "r_upper_arm" to Vec3(10f, 0f, 28f), "r_forearm" to Vec3(-22f, 0f, 0f), "l_thigh" to Vec3(-48f, 0f, -8f), "l_shin" to Vec3(78f, 0f, 0f), "r_thigh" to Vec3(-42f, 0f, 8f), "r_shin" to Vec3(72f, 0f, 0f))
                ),
                OneShotPoseKeyframe(
                    0.75f, Vec3(0.10f, -0.78f, -0.06f), Vec3(-82f, 14f, 22f),
                    mapOf("spine" to Vec3(4f, 0f, 8f), "head" to Vec3(10f, 22f, 18f), "l_upper_arm" to Vec3(-16f, 0f, -52f), "l_forearm" to Vec3(-22f, 0f, 0f), "r_upper_arm" to Vec3(-24f, 0f, 42f), "r_forearm" to Vec3(-32f, 0f, 0f), "l_thigh" to Vec3(-18f, 0f, -14f), "l_shin" to Vec3(30f, 0f, 0f), "r_thigh" to Vec3(-6f, 0f, 12f), "r_shin" to Vec3(18f, 0f, 0f))
                ),
                OneShotPoseKeyframe(
                    1.0f, Vec3(0.10f, -0.82f, -0.08f), Vec3(-88f, 16f, 24f),
                    mapOf("spine" to Vec3(2f, 0f, 6f), "head" to Vec3(8f, 24f, 20f), "l_upper_arm" to Vec3(-12f, 0f, -48f), "l_forearm" to Vec3(-20f, 0f, 0f), "r_upper_arm" to Vec3(-18f, 0f, 40f), "r_forearm" to Vec3(-28f, 0f, 0f), "l_thigh" to Vec3(-10f, 0f, -12f), "l_shin" to Vec3(18f, 0f, 0f), "r_thigh" to Vec3(-4f, 0f, 10f), "r_shin" to Vec3(12f, 0f, 0f))
                )
            )
        ),
        FullBodyAnimationSpec(
            id = "fb_dizzy_staggering",
            name = "Dizzy / Staggering",
            category = FullBodyCategory.EMOTIONS_TALKING,
            tags = "dizzy drunk dazed wobble stagger comedy wobble",
            defaultDurationFrames = 64,
            expressionId = "expr_bored_face",
            rootOffsetY = -0.06f,
            rootSwayX = 0.14f,
            rootRollAmp = 14f,
            rootMotionFreq = 1f,
            boneOverrides = mapOf(
                "hips" to BoneMotionCurve(Vec3(4f, 0f, 0f), Vec3(6f, 14f, 14f), 1f),
                "spine" to BoneMotionCurve(Vec3(8f, 0f, 0f), Vec3(10f, -16f, -16f), 1f),
                "head" to BoneMotionCurve(Vec3(6f, 0f, 0f), Vec3(14f, 18f, 20f), 1f, 45f),
                "l_upper_arm" to BoneMotionCurve(Vec3(-28f, 0f, -42f), Vec3(22f, 0f, -20f), 1f),
                "l_forearm" to BoneMotionCurve(Vec3(-38f, 0f, 0f), Vec3(-18f, 0f, 0f), 1f),
                "r_upper_arm" to BoneMotionCurve(Vec3(-28f, 0f, 42f), Vec3(-22f, 0f, 20f), 1f),
                "r_forearm" to BoneMotionCurve(Vec3(-38f, 0f, 0f), Vec3(18f, 0f, 0f), 1f),
                "l_thigh" to BoneMotionCurve(Vec3(-16f, 0f, -10f), Vec3(14f, 0f, 0f), 1f),
                "l_shin" to BoneMotionCurve(Vec3(28f, 0f, 0f), Vec3(14f, 0f, 0f), 1f, clampPositiveX = true),
                "r_thigh" to BoneMotionCurve(Vec3(-16f, 0f, 10f), Vec3(-14f, 0f, 0f), 1f),
                "r_shin" to BoneMotionCurve(Vec3(28f, 0f, 0f), Vec3(-14f, 0f, 0f), 1f, clampPositiveX = true)
            )
        ),
        FullBodyAnimationSpec(
            id = "fb_shivering_cold",
            name = "Shivering (Cold)",
            category = FullBodyCategory.EMOTIONS_TALKING,
            tags = "freezing winter cold shake tremble brrr chill",
            defaultDurationFrames = 40,
            expressionId = "expr_fear",
            rootOffsetY = -0.05f,
            rootSwayX = 0.018f,
            boneOverrides = mapOf(
                "spine" to BoneMotionCurve(Vec3(16f, 0f, 0f), Vec3(4f, 4f, 6f), 4f),
                "head" to BoneMotionCurve(Vec3(12f, 0f, 0f), Vec3(4f, 8f, 5f), 4f),
                "l_upper_arm" to BoneMotionCurve(Vec3(-48f, 26f, 12f), Vec3(4f, 0f, 4f), 4f),
                "l_forearm" to BoneMotionCurve(Vec3(-106f, 0f, 42f)),
                "r_upper_arm" to BoneMotionCurve(Vec3(-52f, -26f, -12f), Vec3(-4f, 0f, -4f), 4f),
                "r_forearm" to BoneMotionCurve(Vec3(-108f, 0f, -42f)),
                "l_thigh" to BoneMotionCurve(Vec3(-14f, 0f, -2f), Vec3(4f, 0f, 0f), 4f),
                "l_shin" to BoneMotionCurve(Vec3(24f, 0f, 0f), clampPositiveX = true),
                "r_thigh" to BoneMotionCurve(Vec3(-14f, 0f, 2f), Vec3(-4f, 0f, 0f), 4f),
                "r_shin" to BoneMotionCurve(Vec3(24f, 0f, 0f), clampPositiveX = true)
            )
        ),
        FullBodyAnimationSpec(
            id = "fb_stretching_yawning",
            name = "Stretching / Yawning",
            category = FullBodyCategory.EVERYDAY,
            tags = "wake up morning stretch yawn sleepy tired relax",
            defaultDurationFrames = 72,
            expressionId = "expr_bored_face",
            rootBobAmp = 0.03f,
            rootBobFreq = 1f,
            boneOverrides = mapOf(
                "spine" to BoneMotionCurve(Vec3(-12f, 0f, 0f), Vec3(-12f, 0f, 4f), 1f),
                "head" to BoneMotionCurve(Vec3(-14f, 0f, 0f), Vec3(-12f, 0f, 6f), 1f),
                "l_upper_arm" to BoneMotionCurve(Vec3(-118f, 0f, -34f), Vec3(-42f, 0f, -18f), 1f),
                "l_forearm" to BoneMotionCurve(Vec3(-32f, 0f, 10f), Vec3(18f, 0f, 0f), 1f),
                "r_upper_arm" to BoneMotionCurve(Vec3(-118f, 0f, 34f), Vec3(-42f, 0f, 18f), 1f),
                "r_forearm" to BoneMotionCurve(Vec3(-32f, 0f, -10f), Vec3(18f, 0f, 0f), 1f)
            ),
            facialOverride = FacialExpressionProfile(eyeSquint = 0.7f, mouthOpenBase = 0.65f, mouthWidth = 0.72f, headPitchX = -14f, talkingPulse = 0.25f)
        ),
        FullBodyAnimationSpec(
            id = "fb_thinking_chin_rub",
            name = "Thinking / Chin Rub",
            category = FullBodyCategory.EMOTIONS_TALKING,
            tags = "ponder chin scratch smart analyze solve mystery think",
            defaultDurationFrames = 68,
            expressionId = "expr_doubt_face",
            legPartId = "leg_listener",
            boneOverrides = mapOf(
                "spine" to BoneMotionCurve(Vec3(4f, 6f, 0f), Vec3(2f, 4f, 2f), 1f),
                "head" to BoneMotionCurve(Vec3(8f, -8f, 10f), Vec3(4f, 6f, 4f), 1f),
                "l_upper_arm" to BoneMotionCurve(Vec3(-44f, 24f, 10f)),
                "l_forearm" to BoneMotionCurve(Vec3(-88f, 0f, 44f)),
                "r_upper_arm" to BoneMotionCurve(Vec3(-92f, -20f, 12f), Vec3(-6f, 0f, 4f), 2f),
                "r_forearm" to BoneMotionCurve(Vec3(-118f, 0f, -24f), Vec3(-8f, 0f, -6f), 2f)
            )
        ),
        FullBodyAnimationSpec(
            id = "fb_nodding_yes",
            name = "Nodding Yes",
            category = FullBodyCategory.EMOTIONS_TALKING,
            tags = "agree ok yes nod approve confirm polite",
            defaultDurationFrames = 48,
            expressionId = "expr_idle_happy",
            legPartId = "leg_listener",
            boneOverrides = mapOf(
                "spine" to BoneMotionCurve(Vec3(3f, 0f, 0f), Vec3(4f, 0f, 0f), 2f),
                "head" to BoneMotionCurve(Vec3(4f, 0f, 0f), Vec3(20f, 0f, 0f), 2f),
                "l_upper_arm" to BoneMotionCurve(Vec3(-12f, 6f, -10f)),
                "l_forearm" to BoneMotionCurve(Vec3(-28f, 0f, 8f)),
                "r_upper_arm" to BoneMotionCurve(Vec3(-12f, -6f, 10f)),
                "r_forearm" to BoneMotionCurve(Vec3(-28f, 0f, -8f))
            )
        ),
        FullBodyAnimationSpec(
            id = "fb_shaking_head_no",
            name = "Shaking Head No",
            category = FullBodyCategory.EMOTIONS_TALKING,
            tags = "refuse disagree no shake head deny reject",
            defaultDurationFrames = 48,
            expressionId = "expr_idle_angry",
            legPartId = "leg_listener",
            boneOverrides = mapOf(
                "spine" to BoneMotionCurve(Vec3(0f, 0f, 0f), Vec3(0f, 6f, 0f), 2f),
                "head" to BoneMotionCurve(Vec3(2f, 0f, 0f), Vec3(0f, 34f, 4f), 2f),
                "l_upper_arm" to BoneMotionCurve(Vec3(-24f, 10f, -16f)),
                "l_forearm" to BoneMotionCurve(Vec3(-48f, 0f, 12f)),
                "r_upper_arm" to BoneMotionCurve(Vec3(-46f, -10f, 16f), Vec3(0f, 0f, 10f), 2f),
                "r_forearm" to BoneMotionCurve(Vec3(-76f, 0f, -12f), Vec3(0f, 0f, 18f), 2f)
            )
        ),
        FullBodyAnimationSpec(
            id = "fb_whispering_secret",
            name = "Whispering Secret",
            category = FullBodyCategory.EMOTIONS_TALKING,
            tags = "gossip whisper secret lean in hush quiet talk",
            defaultDurationFrames = 60,
            expressionId = "expr_look_left",
            legPartId = "leg_listener",
            speakingMode = SpeakingMode.AUTO_LIP_SYNC,
            boneOverrides = mapOf(
                "spine" to BoneMotionCurve(Vec3(12f, -14f, -8f), Vec3(3f, -4f, -3f), 1f),
                "head" to BoneMotionCurve(Vec3(6f, -24f, -6f), Vec3(3f, 6f, 0f), 2f),
                "l_upper_arm" to BoneMotionCurve(Vec3(-14f, 0f, -12f)),
                "l_forearm" to BoneMotionCurve(Vec3(-28f, 0f, 8f)),
                "r_upper_arm" to BoneMotionCurve(Vec3(-98f, -26f, 10f), Vec3(-4f, 0f, 0f), 2f),
                "r_forearm" to BoneMotionCurve(Vec3(-118f, 0f, -26f))
            )
        ),
        FullBodyAnimationSpec(
            id = "fb_scolding_finger_wag",
            name = "Scolding / Finger Wag",
            category = FullBodyCategory.EMOTIONS_TALKING,
            tags = "scold warn finger wag lecture parent teacher angry",
            defaultDurationFrames = 48,
            motionShape = FullBodyMotionShape.PUNCHY_ACTION,
            expressionId = "expr_angry_lipsing",
            legPartId = "leg_angry",
            speakingMode = SpeakingMode.YES,
            boneOverrides = mapOf(
                "spine" to BoneMotionCurve(Vec3(10f, -8f, 0f), Vec3(4f, 6f, 0f), 2f),
                "l_upper_arm" to BoneMotionCurve(Vec3(-12f, 0f, -40f)),
                "l_forearm" to BoneMotionCurve(Vec3(-24f, 0f, 62f)),
                "r_upper_arm" to BoneMotionCurve(Vec3(-84f, -12f, 18f), Vec3(-8f, 0f, 12f), 3f),
                "r_forearm" to BoneMotionCurve(Vec3(-56f, 0f, -12f), Vec3(0f, 0f, 26f), 3f)
            )
        ),

        // =====================================================================
        // 4. ACTION, COMBAT & VEHICLES (8 animations)
        // =====================================================================
        FullBodyAnimationSpec(
            id = "fb_sword_slash",
            name = "Sword Slash",
            category = FullBodyCategory.ACTION_COMBAT,
            tags = "sword talwar slash warrior battle swing attack hero",
            defaultDurationFrames = 38,
            motionShape = FullBodyMotionShape.PUNCHY_ACTION,
            enableCounterRotation = true,
            expressionId = "expr_angry_fight",
            rootOffsetY = -0.10f,
            rootBobAmp = 0.04f,
            rootBobFreq = 1f,
            boneOverrides = mapOf(
                "hips" to BoneMotionCurve(Vec3(8f, -14f, 0f), Vec3(4f, 30f, 0f), 1f),
                "spine" to BoneMotionCurve(Vec3(14f, -18f, 0f), Vec3(10f, 44f, 8f), 1f),
                "l_upper_arm" to BoneMotionCurve(Vec3(-48f, 18f, -28f), Vec3(18f, 0f, -12f), 1f),
                "l_forearm" to BoneMotionCurve(Vec3(-64f, 0f, 16f)),
                "r_upper_arm" to BoneMotionCurve(Vec3(-98f, -26f, 46f), Vec3(-56f, 48f, -38f), 1f),
                "r_forearm" to BoneMotionCurve(Vec3(-32f, 0f, -14f), Vec3(22f, 0f, -24f), 1f, 30f),
                "l_thigh" to BoneMotionCurve(Vec3(-34f, -8f, -12f), Vec3(8f, 0f, 0f), 1f),
                "l_shin" to BoneMotionCurve(Vec3(48f, 0f, 0f), clampPositiveX = true),
                "r_thigh" to BoneMotionCurve(Vec3(18f, 10f, 12f), Vec3(-8f, 0f, 0f), 1f),
                "r_shin" to BoneMotionCurve(Vec3(32f, 0f, 0f), clampPositiveX = true)
            )
        ),
        FullBodyAnimationSpec(
            id = "fb_shield_block",
            name = "Shield Block",
            category = FullBodyCategory.ACTION_COMBAT,
            tags = "guard defend shield knight warrior brace impact",
            defaultDurationFrames = 52,
            motionShape = FullBodyMotionShape.PUNCHY_ACTION,
            expressionId = "expr_angry_fight",
            rootOffsetY = -0.14f,
            boneOverrides = mapOf(
                "hips" to BoneMotionCurve(Vec3(6f, 22f, 0f), Vec3(2f, 4f, 0f), 1f),
                "spine" to BoneMotionCurve(Vec3(14f, 18f, 0f), Vec3(6f, -4f, 0f), 1f),
                "head" to BoneMotionCurve(Vec3(4f, -34f, 0f)),
                "l_upper_arm" to BoneMotionCurve(Vec3(-84f, 34f, 12f), Vec3(-6f, 0f, 0f), 1f),
                "l_forearm" to BoneMotionCurve(Vec3(-98f, 0f, 36f)),
                "r_upper_arm" to BoneMotionCurve(Vec3(-28f, -14f, 26f), Vec3(8f, 0f, 0f), 1f),
                "r_forearm" to BoneMotionCurve(Vec3(-62f, 0f, -12f)),
                "l_thigh" to BoneMotionCurve(Vec3(-36f, -10f, -12f)),
                "l_shin" to BoneMotionCurve(Vec3(52f, 0f, 0f), clampPositiveX = true),
                "r_thigh" to BoneMotionCurve(Vec3(14f, 12f, 12f)),
                "r_shin" to BoneMotionCurve(Vec3(36f, 0f, 0f), clampPositiveX = true)
            )
        ),
        FullBodyAnimationSpec(
            id = "fb_bow_arrow_shoot",
            name = "Bow & Arrow Shoot",
            category = FullBodyCategory.ACTION_COMBAT,
            tags = "archer dhanush baan bow arrow aim shoot ramayana",
            defaultDurationFrames = 56,
            motionShape = FullBodyMotionShape.PUNCHY_ACTION,
            expressionId = "expr_hammer_nail",
            rootOffsetY = -0.06f,
            boneOverrides = mapOf(
                "hips" to BoneMotionCurve(Vec3(2f, 44f, 0f)),
                "spine" to BoneMotionCurve(Vec3(0f, 26f, 0f), Vec3(0f, 6f, 0f), 1f),
                "head" to BoneMotionCurve(Vec3(0f, -64f, 0f)),
                "l_upper_arm" to BoneMotionCurve(Vec3(-86f, -44f, -10f), Vec3(-4f, 0f, 0f), 1f),
                "l_forearm" to BoneMotionCurve(Vec3(-8f, 0f, 0f)),
                "r_upper_arm" to BoneMotionCurve(Vec3(-82f, 18f, 52f), Vec3(14f, -18f, 12f), 1f),
                "r_forearm" to BoneMotionCurve(Vec3(-112f, 0f, -24f), Vec3(22f, 0f, 0f), 1f),
                "l_thigh" to BoneMotionCurve(Vec3(-18f, -10f, -14f)),
                "l_shin" to BoneMotionCurve(Vec3(24f, 0f, 0f), clampPositiveX = true),
                "r_thigh" to BoneMotionCurve(Vec3(-12f, 12f, 14f)),
                "r_shin" to BoneMotionCurve(Vec3(22f, 0f, 0f), clampPositiveX = true)
            )
        ),
        FullBodyAnimationSpec(
            id = "fb_punch_combo",
            name = "Punch Combo",
            category = FullBodyCategory.ACTION_COMBAT,
            tags = "jab cross hook boxing martial arts combo strike",
            defaultDurationFrames = 36,
            motionShape = FullBodyMotionShape.PUNCHY_ACTION,
            enableCounterRotation = true,
            expressionId = "expr_angry_fight",
            legPartId = "leg_angry_fight",
            boneOverrides = mapOf(
                "spine" to BoneMotionCurve(Vec3(12f, 0f, 0f), Vec3(6f, 28f, 0f), 2f),
                "l_upper_arm" to BoneMotionCurve(Vec3(-84f, 14f, -10f), Vec3(-48f, 10f, 0f), 2f),
                "l_forearm" to BoneMotionCurve(Vec3(-72f, 0f, 18f), Vec3(64f, 0f, 0f), 2f),
                "r_upper_arm" to BoneMotionCurve(Vec3(-84f, -14f, 10f), Vec3(48f, -10f, 0f), 2f),
                "r_forearm" to BoneMotionCurve(Vec3(-72f, 0f, -18f), Vec3(-64f, 0f, 0f), 2f)
            )
        ),
        FullBodyAnimationSpec(
            id = "fb_dodge_duck",
            name = "Dodge / Duck",
            category = FullBodyCategory.ACTION_COMBAT,
            tags = "evade weave duck crouch boxing avoid combat",
            defaultDurationFrames = 40,
            motionShape = FullBodyMotionShape.PUNCHY_ACTION,
            expressionId = "expr_angry_fight",
            rootOffsetY = -0.26f,
            rootBobAmp = 0.14f,
            rootBobFreq = 1f,
            rootSwayX = 0.14f,
            boneOverrides = mapOf(
                "spine" to BoneMotionCurve(Vec3(28f, 0f, 0f), Vec3(14f, 16f, 14f), 1f),
                "l_upper_arm" to BoneMotionCurve(Vec3(-82f, 22f, -12f)),
                "l_forearm" to BoneMotionCurve(Vec3(-116f, 0f, 24f)),
                "r_upper_arm" to BoneMotionCurve(Vec3(-82f, -22f, 12f)),
                "r_forearm" to BoneMotionCurve(Vec3(-116f, 0f, -24f)),
                "l_thigh" to BoneMotionCurve(Vec3(-58f, 0f, -12f), Vec3(22f, 0f, 0f), 1f),
                "l_shin" to BoneMotionCurve(Vec3(88f, 0f, 0f), Vec3(-28f, 0f, 0f), 1f, clampPositiveX = true),
                "r_thigh" to BoneMotionCurve(Vec3(-58f, 0f, 12f), Vec3(22f, 0f, 0f), 1f),
                "r_shin" to BoneMotionCurve(Vec3(88f, 0f, 0f), Vec3(-28f, 0f, 0f), 1f, clampPositiveX = true)
            )
        ),
        FullBodyAnimationSpec(
            id = "fb_riding_bicycle",
            name = "Riding Bicycle",
            category = FullBodyCategory.ACTION_COMBAT,
            tags = "cycle bike pedal village road riding bicycle",
            defaultDurationFrames = 36,
            expressionId = "expr_idle_happy",
            rootOffsetY = -0.22f,
            rootBobAmp = 0.02f,
            rootBobFreq = 2f,
            rootRollAmp = 4f,
            boneOverrides = mapOf(
                "spine" to BoneMotionCurve(Vec3(24f, 0f, 0f), Vec3(2f, 4f, 3f), 1f),
                "head" to BoneMotionCurve(Vec3(-16f, 0f, 0f)),
                "l_upper_arm" to BoneMotionCurve(Vec3(-68f, 0f, -14f)),
                "l_forearm" to BoneMotionCurve(Vec3(-26f, 0f, 8f)),
                "r_upper_arm" to BoneMotionCurve(Vec3(-68f, 0f, 14f)),
                "r_forearm" to BoneMotionCurve(Vec3(-26f, 0f, -8f)),
                "l_thigh" to BoneMotionCurve(Vec3(-54f, 0f, -6f), Vec3(36f, 0f, 0f), 1f),
                "l_shin" to BoneMotionCurve(Vec3(68f, 0f, 0f), Vec3(44f, 0f, 0f), 1f, -90f, clampPositiveX = true),
                "r_thigh" to BoneMotionCurve(Vec3(-54f, 0f, 6f), Vec3(-36f, 0f, 0f), 1f),
                "r_shin" to BoneMotionCurve(Vec3(68f, 0f, 0f), Vec3(44f, 0f, 0f), 1f, 90f, clampPositiveX = true)
            )
        ),
        FullBodyAnimationSpec(
            id = "fb_riding_motorcycle",
            name = "Riding Motorcycle / Scooter",
            category = FullBodyCategory.ACTION_COMBAT,
            tags = "bike scooty activa motorcycle bullet throttle ride",
            defaultDurationFrames = 48,
            expressionId = "expr_carefree_face",
            rootOffsetY = -0.26f,
            rootBobAmp = 0.02f,
            rootBobFreq = 3f,
            rootRollAmp = 5f,
            boneOverrides = mapOf(
                "spine" to BoneMotionCurve(Vec3(16f, 0f, 0f), Vec3(2f, 4f, 4f), 1f),
                "head" to BoneMotionCurve(Vec3(-10f, 0f, 0f), Vec3(2f, 6f, 0f), 1f),
                "l_upper_arm" to BoneMotionCurve(Vec3(-62f, 6f, -18f), Vec3(2f, 0f, 0f), 2f),
                "l_forearm" to BoneMotionCurve(Vec3(-44f, 0f, 10f)),
                "r_upper_arm" to BoneMotionCurve(Vec3(-62f, -6f, 18f), Vec3(-4f, 0f, 0f), 2f),
                "r_forearm" to BoneMotionCurve(Vec3(-44f, 0f, -10f), Vec3(-6f, 0f, 0f), 2f),
                "l_thigh" to BoneMotionCurve(Vec3(-66f, -12f, -18f)),
                "l_shin" to BoneMotionCurve(Vec3(88f, 0f, 0f), clampPositiveX = true),
                "r_thigh" to BoneMotionCurve(Vec3(-66f, 12f, 18f)),
                "r_shin" to BoneMotionCurve(Vec3(88f, 0f, 0f), clampPositiveX = true)
            )
        ),
        FullBodyAnimationSpec(
            id = "fb_horse_riding",
            name = "Horse Riding",
            category = FullBodyCategory.ACTION_COMBAT,
            tags = "horse gallop cowboy rajput king cavalry ride reins",
            defaultDurationFrames = 32,
            motionShape = FullBodyMotionShape.PUNCHY_ACTION,
            expressionId = "expr_idle_happy",
            rootOffsetY = -0.18f,
            rootBobAmp = 0.12f,
            rootBobFreq = 2f,
            rootPitchAmp = 6f,
            boneOverrides = mapOf(
                "hips" to BoneMotionCurve(Vec3(4f, 0f, 0f), Vec3(8f, 0f, 0f), 2f),
                "spine" to BoneMotionCurve(Vec3(10f, 0f, 0f), Vec3(-6f, 0f, 0f), 2f, 45f),
                "l_upper_arm" to BoneMotionCurve(Vec3(-42f, 14f, -14f), Vec3(-10f, 0f, 0f), 2f),
                "l_forearm" to BoneMotionCurve(Vec3(-76f, 0f, 18f), Vec3(10f, 0f, 0f), 2f),
                "r_upper_arm" to BoneMotionCurve(Vec3(-42f, -14f, 14f), Vec3(-10f, 0f, 0f), 2f),
                "r_forearm" to BoneMotionCurve(Vec3(-76f, 0f, -18f), Vec3(10f, 0f, 0f), 2f),
                "l_thigh" to BoneMotionCurve(Vec3(-52f, -18f, -26f), Vec3(8f, 0f, 0f), 2f),
                "l_shin" to BoneMotionCurve(Vec3(74f, 0f, 0f), Vec3(-8f, 0f, 0f), 2f, clampPositiveX = true),
                "r_thigh" to BoneMotionCurve(Vec3(-52f, 18f, 26f), Vec3(8f, 0f, 0f), 2f),
                "r_shin" to BoneMotionCurve(Vec3(74f, 0f, 0f), Vec3(-8f, 0f, 0f), 2f, clampPositiveX = true)
            )
        )
    )
}
