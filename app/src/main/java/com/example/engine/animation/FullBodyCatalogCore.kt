package com.example.engine.animation

import com.example.engine.model.Vec3

/**
 * Core Locomotion, Sitting & Lying, and Emotions & Talking Full-Body 3D Animations (70 animations).
 * All curves use integer-harmonic frequencies for exact seamless loop wraparound (phase 0.0 == 1.0).
 */
internal object FullBodyCatalogCore {

    val coreAnimations: List<FullBodyAnimationSpec> = listOf(
        // =====================================================================
        // 1. IDLE, LOCOMOTION, SITTING & LYING (28 animations)
        // =====================================================================
        FullBodyAnimationSpec(
            id = "fb_idle",
            name = "Idle",
            category = FullBodyCategory.IDLE_WALK,
            tags = "stand breathing calm default neutral rest",
            defaultDurationFrames = 72,
            rootBobAmp = 0.012f,
            rootBobFreq = 1f,
            boneOverrides = mapOf(
                "spine" to BoneMotionCurve(Vec3(0f, 0f, 0f), Vec3(2.2f, 1.5f, 0.8f), 1f),
                "head" to BoneMotionCurve(Vec3(0f, 0f, 0f), Vec3(2f, 3f, 1.5f), 1f, 30f),
                "l_upper_arm" to BoneMotionCurve(Vec3(2f, 0f, -8f), Vec3(3f, 0f, -2f), 1f),
                "l_forearm" to BoneMotionCurve(Vec3(-14f, 0f, 0f), Vec3(-3f, 0f, 0f), 1f),
                "r_upper_arm" to BoneMotionCurve(Vec3(2f, 0f, 8f), Vec3(-3f, 0f, 2f), 1f),
                "r_forearm" to BoneMotionCurve(Vec3(-14f, 0f, 0f), Vec3(-3f, 0f, 0f), 1f),
                "l_thigh" to BoneMotionCurve(Vec3(-2f, 0f, -3f)),
                "l_shin" to BoneMotionCurve(Vec3(4f, 0f, 0f), clampPositiveX = true),
                "r_thigh" to BoneMotionCurve(Vec3(-2f, 0f, 3f)),
                "r_shin" to BoneMotionCurve(Vec3(4f, 0f, 0f), clampPositiveX = true)
            )
        ),
        FullBodyAnimationSpec(
            id = "fb_idle_happy",
            name = "Idle Happy",
            category = FullBodyCategory.IDLE_WALK,
            tags = "happy smile cheerful bounce pleasant standing",
            defaultDurationFrames = 64,
            expressionId = "expr_idle_happy",
            legPartId = "leg_carefree",
            rootBobAmp = 0.025f,
            rootBobFreq = 2f,
            boneOverrides = mapOf(
                "spine" to BoneMotionCurve(Vec3(-2f, 0f, 0f), Vec3(3f, 4f, 3f), 1f),
                "l_upper_arm" to BoneMotionCurve(Vec3(-6f, 0f, -14f), Vec3(8f, 0f, -5f), 1f),
                "l_forearm" to BoneMotionCurve(Vec3(-24f, 0f, 4f), Vec3(-6f, 0f, 0f), 1f),
                "r_upper_arm" to BoneMotionCurve(Vec3(-6f, 0f, 14f), Vec3(-8f, 0f, 5f), 1f),
                "r_forearm" to BoneMotionCurve(Vec3(-24f, 0f, -4f), Vec3(-6f, 0f, 0f), 1f)
            )
        ),
        FullBodyAnimationSpec(
            id = "fb_idle_angry",
            name = "Idle Angry",
            category = FullBodyCategory.IDLE_WALK,
            tags = "mad furious stern tense fists standing",
            defaultDurationFrames = 60,
            expressionId = "expr_idle_angry",
            handPartId = "hand_angry",
            legPartId = "leg_angry"
        ),
        FullBodyAnimationSpec(
            id = "fb_idle_sad",
            name = "Idle Sad",
            category = FullBodyCategory.IDLE_WALK,
            tags = "upset gloomy slumped melancholy down standing",
            defaultDurationFrames = 72,
            expressionId = "expr_idle_sad",
            rootOffsetY = -0.04f,
            rootBobAmp = 0.01f,
            rootBobFreq = 1f,
            boneOverrides = mapOf(
                "spine" to BoneMotionCurve(Vec3(14f, 0f, 0f), Vec3(3f, 0f, 2f), 1f),
                "l_upper_arm" to BoneMotionCurve(Vec3(12f, 0f, -4f), Vec3(2f, 0f, 0f), 1f),
                "l_forearm" to BoneMotionCurve(Vec3(-16f, 0f, 6f)),
                "r_upper_arm" to BoneMotionCurve(Vec3(12f, 0f, 4f), Vec3(2f, 0f, 0f), 1f),
                "r_forearm" to BoneMotionCurve(Vec3(-16f, 0f, -6f)),
                "l_thigh" to BoneMotionCurve(Vec3(-6f, 0f, -3f)),
                "l_shin" to BoneMotionCurve(Vec3(10f, 0f, 0f), clampPositiveX = true),
                "r_thigh" to BoneMotionCurve(Vec3(-6f, 0f, 3f)),
                "r_shin" to BoneMotionCurve(Vec3(10f, 0f, 0f), clampPositiveX = true)
            )
        ),
        FullBodyAnimationSpec(
            id = "fb_idle_no_movement",
            name = "Idle No Movement",
            category = FullBodyCategory.IDLE_WALK,
            tags = "still statue frozen pause neutral stand",
            defaultDurationFrames = 60,
            enableLivingBreath = false,
            eyeblinkMode = EyeblinkMode.DISABLE,
            boneOverrides = mapOf(
                "spine" to BoneMotionCurve(Vec3.ZERO),
                "head" to BoneMotionCurve(Vec3.ZERO),
                "hips" to BoneMotionCurve(Vec3.ZERO),
                "l_upper_arm" to BoneMotionCurve(Vec3(0f, 0f, -6f)),
                "l_forearm" to BoneMotionCurve(Vec3(-6f, 0f, 0f)),
                "r_upper_arm" to BoneMotionCurve(Vec3(0f, 0f, 6f)),
                "r_forearm" to BoneMotionCurve(Vec3(-6f, 0f, 0f)),
                "l_thigh" to BoneMotionCurve(Vec3(0f, 0f, -2f)),
                "l_shin" to BoneMotionCurve(Vec3(2f, 0f, 0f), clampPositiveX = true),
                "r_thigh" to BoneMotionCurve(Vec3(0f, 0f, 2f)),
                "r_shin" to BoneMotionCurve(Vec3(2f, 0f, 0f), clampPositiveX = true)
            )
        ),
        FullBodyAnimationSpec(
            id = "fb_walk",
            name = "Walk",
            category = FullBodyCategory.IDLE_WALK,
            tags = "walking stride cycle locomotion step",
            defaultDurationFrames = 44,
            enableCounterRotation = true,
            expressionId = "expr_idle_happy",
            handPartId = "hand_walk",
            legPartId = "leg_walk"
        ),
        FullBodyAnimationSpec(
            id = "fb_walking_slowly",
            name = "Walking Slowly",
            category = FullBodyCategory.IDLE_WALK,
            tags = "slow walk stroll tired calm evening",
            defaultDurationFrames = 64,
            enableCounterRotation = true,
            expressionId = "expr_walking_slowly",
            handPartId = "hand_walking_slowly",
            legPartId = "leg_walking_slowly"
        ),
        FullBodyAnimationSpec(
            id = "fb_run",
            name = "Run",
            category = FullBodyCategory.IDLE_WALK,
            tags = "sprint fast chase running athletic dash",
            defaultDurationFrames = 26,
            motionShape = FullBodyMotionShape.PUNCHY_ACTION,
            enableCounterRotation = true,
            expressionId = "expr_jogging",
            rootBobAmp = 0.14f,
            rootBobFreq = 2f,
            rootPitchX = 14f,
            boneOverrides = mapOf(
                "hips" to BoneMotionCurve(Vec3(8f, 0f, 0f), Vec3(0f, 14f, 6f), 1f),
                "spine" to BoneMotionCurve(Vec3(16f, 0f, 0f), Vec3(4f, -18f, 0f), 1f),
                "l_upper_arm" to BoneMotionCurve(Vec3(-10f, 0f, -12f), Vec3(-62f, 0f, 0f), 1f),
                "l_forearm" to BoneMotionCurve(Vec3(-92f, 0f, 10f), Vec3(-18f, 0f, 0f), 1f, 45f),
                "r_upper_arm" to BoneMotionCurve(Vec3(-10f, 0f, 12f), Vec3(62f, 0f, 0f), 1f),
                "r_forearm" to BoneMotionCurve(Vec3(-92f, 0f, -10f), Vec3(18f, 0f, 0f), 1f, 45f),
                "l_thigh" to BoneMotionCurve(Vec3(-18f, 0f, -2f), Vec3(64f, 0f, 0f), 1f),
                "l_shin" to BoneMotionCurve(Vec3(48f, 0f, 0f), Vec3(58f, 0f, 0f), 1f, -90f, clampPositiveX = true),
                "r_thigh" to BoneMotionCurve(Vec3(-18f, 0f, 2f), Vec3(-64f, 0f, 0f), 1f),
                "r_shin" to BoneMotionCurve(Vec3(48f, 0f, 0f), Vec3(58f, 0f, 0f), 1f, 90f, clampPositiveX = true)
            )
        ),
        FullBodyAnimationSpec(
            id = "fb_jogging",
            name = "Jogging",
            category = FullBodyCategory.IDLE_WALK,
            tags = "jog exercise workout morning run",
            defaultDurationFrames = 32,
            enableCounterRotation = true,
            expressionId = "expr_jogging",
            handPartId = "hand_jogging",
            legPartId = "leg_jogging"
        ),
        FullBodyAnimationSpec(
            id = "fb_sneak_walk",
            name = "Sneak Walk",
            category = FullBodyCategory.IDLE_WALK,
            tags = "stealth tiptoe thief creep quiet crouch",
            defaultDurationFrames = 56,
            enableCounterRotation = true,
            expressionId = "expr_hiding",
            handPartId = "hand_sneak_walk",
            legPartId = "leg_sneak_walk"
        ),
        FullBodyAnimationSpec(
            id = "fb_jump",
            name = "Jump",
            category = FullBodyCategory.IDLE_WALK,
            tags = "hop leap bounce airborne excited",
            defaultDurationFrames = 40,
            motionShape = FullBodyMotionShape.PUNCHY_ACTION,
            expressionId = "expr_jump_up",
            handPartId = "hand_jump",
            legPartId = "leg_jump"
        ),
        FullBodyAnimationSpec(
            id = "fb_jump_up",
            name = "Jump Up",
            category = FullBodyCategory.IDLE_WALK,
            tags = "launch takeoff leap vertical skyward",
            defaultDurationFrames = 36,
            motionShape = FullBodyMotionShape.PUNCHY_ACTION,
            expressionId = "expr_jump_up",
            handPartId = "hand_jump_up",
            legPartId = "leg_jump_up"
        ),
        FullBodyAnimationSpec(
            id = "fb_jump_down",
            name = "Jump Down",
            category = FullBodyCategory.IDLE_WALK,
            tags = "land drop impact crouch brace",
            defaultDurationFrames = 36,
            motionShape = FullBodyMotionShape.PUNCHY_ACTION,
            expressionId = "expr_jump_down",
            handPartId = "hand_jump_down",
            legPartId = "leg_jump_down"
        ),
        FullBodyAnimationSpec(
            id = "fb_falling",
            name = "Falling",
            category = FullBodyCategory.IDLE_WALK,
            tags = "drop tumble sky air panic fall cliff",
            defaultDurationFrames = 36,
            enforceFloorContact = false,
            expressionId = "expr_fear",
            rootOffsetY = 0.25f,
            rootBobAmp = 0.08f,
            rootBobFreq = 2f,
            rootPitchX = -22f,
            rootRollAmp = 10f,
            rootMotionFreq = 2f,
            boneOverrides = mapOf(
                "spine" to BoneMotionCurve(Vec3(-10f, 0f, 0f), Vec3(8f, 10f, 8f), 2f),
                "l_upper_arm" to BoneMotionCurve(Vec3(-135f, 10f, -48f), Vec3(24f, 0f, -18f), 2f),
                "l_forearm" to BoneMotionCurve(Vec3(-32f, 0f, 0f), Vec3(-18f, 0f, 0f), 2f, 90f),
                "r_upper_arm" to BoneMotionCurve(Vec3(-135f, -10f, 48f), Vec3(-24f, 0f, 18f), 2f),
                "r_forearm" to BoneMotionCurve(Vec3(-32f, 0f, 0f), Vec3(18f, 0f, 0f), 2f, 90f),
                "l_thigh" to BoneMotionCurve(Vec3(-34f, 0f, -12f), Vec3(26f, 0f, 0f), 2f),
                "l_shin" to BoneMotionCurve(Vec3(52f, 0f, 0f), Vec3(22f, 0f, 0f), 2f, 90f, clampPositiveX = true),
                "r_thigh" to BoneMotionCurve(Vec3(-34f, 0f, 12f), Vec3(-26f, 0f, 0f), 2f),
                "r_shin" to BoneMotionCurve(Vec3(52f, 0f, 0f), Vec3(-22f, 0f, 0f), 2f, 90f, clampPositiveX = true)
            )
        ),
        FullBodyAnimationSpec(
            id = "fb_sleeping_on_back",
            name = "Sleeping On Back",
            category = FullBodyCategory.SITTING_LYING,
            tags = "sleep bed lie down nap rest night snore",
            defaultDurationFrames = 90,
            eyeblinkMode = EyeblinkMode.EYE_CLOSED,
            rootOffsetY = -0.82f,
            rootPitchX = -88f,
            boneOverrides = mapOf(
                "spine" to BoneMotionCurve(Vec3(0f, 0f, 0f), Vec3(2.5f, 0f, 0f), 1f),
                "head" to BoneMotionCurve(Vec3(6f, 14f, 8f), Vec3(2f, 0f, 0f), 1f),
                "l_upper_arm" to BoneMotionCurve(Vec3(-8f, 0f, -18f), Vec3(2f, 0f, -2f), 1f),
                "l_forearm" to BoneMotionCurve(Vec3(-26f, 0f, 18f)),
                "r_upper_arm" to BoneMotionCurve(Vec3(-16f, 0f, 22f), Vec3(2f, 0f, 2f), 1f),
                "r_forearm" to BoneMotionCurve(Vec3(-58f, 0f, -24f)),
                "l_thigh" to BoneMotionCurve(Vec3(4f, 0f, -8f)),
                "l_shin" to BoneMotionCurve(Vec3(6f, 0f, 0f), clampPositiveX = true),
                "r_thigh" to BoneMotionCurve(Vec3(-6f, 0f, 10f)),
                "r_shin" to BoneMotionCurve(Vec3(18f, 0f, 0f), clampPositiveX = true)
            ),
            facialOverride = FacialExpressionProfile(mouthOpenBase = 0.14f, mouthSmile = 0.08f, headPitchX = 6f, headYawY = 12f)
        ),
        FullBodyAnimationSpec(
            id = "fb_crawling",
            name = "Crawling",
            category = FullBodyCategory.SITTING_LYING,
            tags = "crawl creep hands knees floor stealth baby",
            defaultDurationFrames = 48,
            rootOffsetY = -0.58f,
            rootBobAmp = 0.03f,
            rootBobFreq = 2f,
            rootPitchX = 72f,
            boneOverrides = mapOf(
                "hips" to BoneMotionCurve(Vec3(8f, 0f, 0f), Vec3(0f, 10f, 8f), 1f),
                "spine" to BoneMotionCurve(Vec3(10f, 0f, 0f), Vec3(4f, -10f, 0f), 1f),
                "head" to BoneMotionCurve(Vec3(-44f, 0f, 0f), Vec3(6f, 8f, 0f), 1f),
                "l_upper_arm" to BoneMotionCurve(Vec3(-84f, 0f, -6f), Vec3(-28f, 0f, 0f), 1f),
                "l_forearm" to BoneMotionCurve(Vec3(-16f, 0f, 0f), Vec3(-14f, 0f, 0f), 1f, 90f),
                "r_upper_arm" to BoneMotionCurve(Vec3(-84f, 0f, 6f), Vec3(28f, 0f, 0f), 1f),
                "r_forearm" to BoneMotionCurve(Vec3(-16f, 0f, 0f), Vec3(14f, 0f, 0f), 1f, 90f),
                "l_thigh" to BoneMotionCurve(Vec3(-76f, 0f, -6f), Vec3(26f, 0f, 0f), 1f),
                "l_shin" to BoneMotionCurve(Vec3(94f, 0f, 0f), Vec3(-18f, 0f, 0f), 1f, clampPositiveX = true),
                "r_thigh" to BoneMotionCurve(Vec3(-76f, 0f, 6f), Vec3(-26f, 0f, 0f), 1f),
                "r_shin" to BoneMotionCurve(Vec3(94f, 0f, 0f), Vec3(18f, 0f, 0f), 1f, clampPositiveX = true)
            )
        ),
        FullBodyAnimationSpec(
            id = "fb_sitting",
            name = "Sitting",
            category = FullBodyCategory.SITTING_LYING,
            tags = "chair bench stool seated rest relax",
            defaultDurationFrames = 72,
            expressionId = "expr_idle_happy",
            legPartId = "leg_sitting",
            boneOverrides = mapOf(
                "spine" to BoneMotionCurve(Vec3(4f, 0f, 0f), Vec3(2f, 2f, 0f), 1f),
                "l_upper_arm" to BoneMotionCurve(Vec3(-26f, 6f, -10f), Vec3(2f, 0f, 0f), 1f),
                "l_forearm" to BoneMotionCurve(Vec3(-58f, 0f, 14f)),
                "r_upper_arm" to BoneMotionCurve(Vec3(-26f, -6f, 10f), Vec3(2f, 0f, 0f), 1f),
                "r_forearm" to BoneMotionCurve(Vec3(-58f, 0f, -14f))
            )
        ),
        FullBodyAnimationSpec(
            id = "fb_sitting_floor_idle",
            name = "Sitting Floor Idle",
            category = FullBodyCategory.SITTING_LYING,
            tags = "ground cross legged meditation village sit floor",
            defaultDurationFrames = 72,
            expressionId = "expr_idle_happy",
            legPartId = "leg_sitting_floor_idle",
            boneOverrides = mapOf(
                "spine" to BoneMotionCurve(Vec3(3f, 0f, 0f), Vec3(2f, 0f, 1.5f), 1f),
                "l_upper_arm" to BoneMotionCurve(Vec3(-18f, 8f, -18f), Vec3(2f, 0f, 0f), 1f),
                "l_forearm" to BoneMotionCurve(Vec3(-48f, 0f, 22f)),
                "r_upper_arm" to BoneMotionCurve(Vec3(-18f, -8f, 18f), Vec3(2f, 0f, 0f), 1f),
                "r_forearm" to BoneMotionCurve(Vec3(-48f, 0f, -22f))
            )
        ),
        FullBodyAnimationSpec(
            id = "fb_sitting_drinking_tea",
            name = "Sitting And Drinking Tea",
            category = FullBodyCategory.SITTING_LYING,
            tags = "chai cup tea morning relax village sip sit",
            defaultDurationFrames = 72,
            expressionId = "expr_sitting_drinking_tea",
            handPartId = "hand_sitting_drinking_tea",
            legPartId = "leg_sitting"
        ),
        FullBodyAnimationSpec(
            id = "fb_namaskar_sitting",
            name = "Namaskar Sitting",
            category = FullBodyCategory.SITTING_LYING,
            tags = "prayer puja namaste floor sit bow respect indian",
            defaultDurationFrames = 72,
            expressionId = "expr_gods_ashirwaad",
            handPartId = "hand_namaskar",
            legPartId = "leg_namaskar_sitting"
        ),
        FullBodyAnimationSpec(
            id = "fb_leaning_wall_phone",
            name = "Leaning On Wall Using Phone",
            category = FullBodyCategory.SITTING_LYING,
            tags = "mobile texting street cool chill lean wall",
            defaultDurationFrames = 72,
            expressionId = "expr_look_down",
            handPartId = "hand_leaning_wall_phone",
            legPartId = "leg_leaning_wall_phone"
        ),
        FullBodyAnimationSpec(
            id = "fb_sitting_talking",
            name = "Sitting Talking",
            category = FullBodyCategory.SITTING_LYING,
            tags = "chair conversation dialogue interview podcast sit talk",
            defaultDurationFrames = 64,
            expressionId = "expr_lipsing_with_hand",
            handPartId = "hand_talking",
            legPartId = "leg_sitting",
            speakingMode = SpeakingMode.AUTO_LIP_SYNC
        ),
        FullBodyAnimationSpec(
            id = "fb_kneeling_pray",
            name = "Kneeling",
            category = FullBodyCategory.SITTING_LYING,
            tags = "kneel beg plead temple pray humble floor",
            defaultDurationFrames = 72,
            expressionId = "expr_idle_sad",
            handPartId = "hand_namaskar",
            rootOffsetY = -0.46f,
            boneOverrides = mapOf(
                "l_thigh" to BoneMotionCurve(Vec3(-6f, 0f, -6f)),
                "l_shin" to BoneMotionCurve(Vec3(122f, 0f, 0f), clampPositiveX = true),
                "r_thigh" to BoneMotionCurve(Vec3(-6f, 0f, 6f)),
                "r_shin" to BoneMotionCurve(Vec3(122f, 0f, 0f), clampPositiveX = true)
            )
        ),
        FullBodyAnimationSpec(
            id = "fb_crouch_idle",
            name = "Crouch Idle",
            category = FullBodyCategory.SITTING_LYING,
            tags = "squat low hide ready stealth duck",
            defaultDurationFrames = 60,
            expressionId = "expr_hiding",
            legPartId = "leg_hiding",
            handPartId = "hand_hiding"
        ),
        FullBodyAnimationSpec(
            id = "fb_sitting_sad",
            name = "Sitting Sad",
            category = FullBodyCategory.SITTING_LYING,
            tags = "depressed bench head down lonely sit cry",
            defaultDurationFrames = 72,
            expressionId = "expr_idle_sad",
            handPartId = "hand_hand_on_forehead",
            legPartId = "leg_sitting"
        ),
        FullBodyAnimationSpec(
            id = "fb_sitting_laugh",
            name = "Sitting Laugh",
            category = FullBodyCategory.SITTING_LYING,
            tags = "chair funny comedy joke sit laugh happy",
            defaultDurationFrames = 56,
            expressionId = "expr_laugh_face",
            handPartId = "hand_laugh",
            legPartId = "leg_sitting"
        ),
        FullBodyAnimationSpec(
            id = "fb_sitting_phone_call",
            name = "Sitting Talking On Phone",
            category = FullBodyCategory.SITTING_LYING,
            tags = "chair call mobile ear conversation sit",
            defaultDurationFrames = 64,
            expressionId = "expr_talking_on_phone",
            handPartId = "hand_talking_on_phone",
            legPartId = "leg_sitting",
            speakingMode = SpeakingMode.AUTO_LIP_SYNC
        ),
        FullBodyAnimationSpec(
            id = "fb_lying_side_rest",
            name = "Lying On Side",
            category = FullBodyCategory.SITTING_LYING,
            tags = "rest nap side bed lounge relax sleep",
            defaultDurationFrames = 84,
            eyeblinkMode = EyeblinkMode.EYE_CLOSED,
            rootOffsetY = -0.80f,
            rootPitchX = -86f,
            rootRollZ = 78f,
            boneOverrides = mapOf(
                "spine" to BoneMotionCurve(Vec3(8f, 0f, 0f), Vec3(2f, 0f, 0f), 1f),
                "head" to BoneMotionCurve(Vec3(8f, 0f, -12f)),
                "l_upper_arm" to BoneMotionCurve(Vec3(-58f, 0f, -16f)),
                "l_forearm" to BoneMotionCurve(Vec3(-96f, 0f, 20f)),
                "r_upper_arm" to BoneMotionCurve(Vec3(-32f, 0f, 12f)),
                "r_forearm" to BoneMotionCurve(Vec3(-64f, 0f, -14f)),
                "l_thigh" to BoneMotionCurve(Vec3(-48f, 0f, -4f)),
                "l_shin" to BoneMotionCurve(Vec3(72f, 0f, 0f), clampPositiveX = true),
                "r_thigh" to BoneMotionCurve(Vec3(-32f, 0f, 6f)),
                "r_shin" to BoneMotionCurve(Vec3(52f, 0f, 0f), clampPositiveX = true)
            )
        ),

        // =====================================================================
        // 2. TALKING, EMOTIONS & REACTIONS (42 animations)
        // =====================================================================
        FullBodyAnimationSpec(
            id = "fb_talking",
            name = "Talking",
            category = FullBodyCategory.EMOTIONS_TALKING,
            tags = "speak conversation explain dialogue chat",
            defaultDurationFrames = 64,
            expressionId = "expr_lipsing_with_hand",
            handPartId = "hand_talking",
            legPartId = "leg_listener",
            speakingMode = SpeakingMode.AUTO_LIP_SYNC
        ),
        FullBodyAnimationSpec(
            id = "fb_talking_angry",
            name = "Talking Angry",
            category = FullBodyCategory.EMOTIONS_TALKING,
            tags = "yell argue shout scold mad angry speech",
            defaultDurationFrames = 52,
            expressionId = "expr_angry_lipsing",
            handPartId = "hand_angry_r",
            legPartId = "leg_angry",
            speakingMode = SpeakingMode.YES
        ),
        FullBodyAnimationSpec(
            id = "fb_talking_hands_on_side",
            name = "Talking With Hands On Side",
            category = FullBodyCategory.EMOTIONS_TALKING,
            tags = "bossy scold waist hips lecture talk",
            defaultDurationFrames = 60,
            expressionId = "expr_idle_angry",
            handPartId = "hand_hands_on_hips",
            legPartId = "leg_listener",
            speakingMode = SpeakingMode.AUTO_LIP_SYNC
        ),
        FullBodyAnimationSpec(
            id = "fb_angry_fight",
            name = "Angry Fight",
            category = FullBodyCategory.ACTION_COMBAT,
            tags = "punch boxing brawl combat mad fight",
            defaultDurationFrames = 42,
            motionShape = FullBodyMotionShape.PUNCHY_ACTION,
            enableCounterRotation = true,
            expressionId = "expr_angry_fight",
            handPartId = "hand_angry_fight",
            legPartId = "leg_angry_fight"
        ),
        FullBodyAnimationSpec(
            id = "fb_angry_lipsync",
            name = "Angry Lip-Sync",
            category = FullBodyCategory.EMOTIONS_TALKING,
            tags = "angry mouth shout rant lip sync yell",
            defaultDurationFrames = 56,
            expressionId = "expr_angry_lipsing",
            handPartId = "hand_angry",
            legPartId = "leg_angry",
            speakingMode = SpeakingMode.YES
        ),
        FullBodyAnimationSpec(
            id = "fb_lipsync_with_hand",
            name = "Lip-Sync With Hand",
            category = FullBodyCategory.EMOTIONS_TALKING,
            tags = "storytelling dialogue talk hand gesture",
            defaultDurationFrames = 64,
            expressionId = "expr_lipsing_with_hand",
            handPartId = "hand_lipsing_with_hand",
            legPartId = "leg_listener",
            speakingMode = SpeakingMode.AUTO_LIP_SYNC
        ),
        FullBodyAnimationSpec(
            id = "fb_lipsync_with_hand_2",
            name = "Lip-Sync With Hand 2",
            category = FullBodyCategory.EMOTIONS_TALKING,
            tags = "animated two hands explain debate talk",
            defaultDurationFrames = 64,
            expressionId = "expr_lipsing_with_hand",
            handPartId = "hand_lipsing_with_hand_2",
            legPartId = "leg_listener",
            speakingMode = SpeakingMode.AUTO_LIP_SYNC
        ),
        FullBodyAnimationSpec(
            id = "fb_listener",
            name = "Listener",
            category = FullBodyCategory.EMOTIONS_TALKING,
            tags = "nodding polite attentive calm listening",
            defaultDurationFrames = 64,
            expressionId = "expr_listener_face",
            handPartId = "hand_listener",
            legPartId = "leg_listener"
        ),
        FullBodyAnimationSpec(
            id = "fb_look_around",
            name = "Look Around",
            category = FullBodyCategory.EMOTIONS_TALKING,
            tags = "search scan curious inspect left right",
            defaultDurationFrames = 72,
            expressionId = "expr_look_around",
            legPartId = "leg_listener",
            boneOverrides = mapOf(
                "spine" to BoneMotionCurve(Vec3(2f, 0f, 0f), Vec3(0f, 18f, 0f), 1f),
                "l_upper_arm" to BoneMotionCurve(Vec3(-10f, 0f, -12f), Vec3(6f, 0f, 0f), 1f),
                "l_forearm" to BoneMotionCurve(Vec3(-24f, 0f, 0f)),
                "r_upper_arm" to BoneMotionCurve(Vec3(-10f, 0f, 12f), Vec3(-6f, 0f, 0f), 1f),
                "r_forearm" to BoneMotionCurve(Vec3(-24f, 0f, 0f))
            )
        ),
        FullBodyAnimationSpec(
            id = "fb_look_behind",
            name = "Look Behind",
            category = FullBodyCategory.EMOTIONS_TALKING,
            tags = "over shoulder glance backwards suspense alert",
            defaultDurationFrames = 64,
            expressionId = "expr_look_behind",
            rootYawY = 26f,
            boneOverrides = mapOf(
                "spine" to BoneMotionCurve(Vec3(2f, 34f, 0f), Vec3(0f, 10f, 0f), 1f),
                "head" to BoneMotionCurve(Vec3(-4f, 52f, 0f), Vec3(0f, 8f, 0f), 1f),
                "l_upper_arm" to BoneMotionCurve(Vec3(-8f, 0f, -10f)),
                "l_forearm" to BoneMotionCurve(Vec3(-20f, 0f, 0f)),
                "r_upper_arm" to BoneMotionCurve(Vec3(-18f, -12f, 14f)),
                "r_forearm" to BoneMotionCurve(Vec3(-32f, 0f, 0f))
            )
        ),
        FullBodyAnimationSpec(
            id = "fb_look_behind_talk",
            name = "Look Behind Talk",
            category = FullBodyCategory.EMOTIONS_TALKING,
            tags = "turn back call out point talk behind",
            defaultDurationFrames = 64,
            expressionId = "expr_look_behind",
            handPartId = "hand_look_behind_talk",
            legPartId = "leg_listener",
            speakingMode = SpeakingMode.AUTO_LIP_SYNC
        ),
        FullBodyAnimationSpec(
            id = "fb_look_left",
            name = "Look Left",
            category = FullBodyCategory.EMOTIONS_TALKING,
            tags = "glance turn head side left",
            defaultDurationFrames = 64,
            expressionId = "expr_look_left",
            legPartId = "leg_listener",
            boneOverrides = mapOf(
                "spine" to BoneMotionCurve(Vec3(0f, -14f, 0f), Vec3(0f, -4f, 0f), 1f),
                "l_upper_arm" to BoneMotionCurve(Vec3(0f, 0f, -8f)),
                "l_forearm" to BoneMotionCurve(Vec3(-14f, 0f, 0f)),
                "r_upper_arm" to BoneMotionCurve(Vec3(0f, 0f, 8f)),
                "r_forearm" to BoneMotionCurve(Vec3(-14f, 0f, 0f))
            )
        ),
        FullBodyAnimationSpec(
            id = "fb_look_right",
            name = "Look Right",
            category = FullBodyCategory.EMOTIONS_TALKING,
            tags = "glance turn head side right",
            defaultDurationFrames = 64,
            expressionId = "expr_look_right",
            legPartId = "leg_listener",
            boneOverrides = mapOf(
                "spine" to BoneMotionCurve(Vec3(0f, 14f, 0f), Vec3(0f, 4f, 0f), 1f),
                "l_upper_arm" to BoneMotionCurve(Vec3(0f, 0f, -8f)),
                "l_forearm" to BoneMotionCurve(Vec3(-14f, 0f, 0f)),
                "r_upper_arm" to BoneMotionCurve(Vec3(0f, 0f, 8f)),
                "r_forearm" to BoneMotionCurve(Vec3(-14f, 0f, 0f))
            )
        ),
        FullBodyAnimationSpec(
            id = "fb_look_up",
            name = "Look Up",
            category = FullBodyCategory.EMOTIONS_TALKING,
            tags = "sky ceiling gaze wonder upward",
            defaultDurationFrames = 64,
            expressionId = "expr_look_up",
            legPartId = "leg_listener",
            boneOverrides = mapOf(
                "spine" to BoneMotionCurve(Vec3(-10f, 0f, 0f), Vec3(-3f, 0f, 0f), 1f),
                "l_upper_arm" to BoneMotionCurve(Vec3(6f, 0f, -10f)),
                "l_forearm" to BoneMotionCurve(Vec3(-14f, 0f, 0f)),
                "r_upper_arm" to BoneMotionCurve(Vec3(6f, 0f, 10f)),
                "r_forearm" to BoneMotionCurve(Vec3(-14f, 0f, 0f))
            )
        ),
        FullBodyAnimationSpec(
            id = "fb_look_down",
            name = "Look Down",
            category = FullBodyCategory.EMOTIONS_TALKING,
            tags = "ground floor shy lookdown inspect",
            defaultDurationFrames = 64,
            expressionId = "expr_look_down",
            legPartId = "leg_listener",
            boneOverrides = mapOf(
                "spine" to BoneMotionCurve(Vec3(12f, 0f, 0f), Vec3(3f, 0f, 0f), 1f),
                "l_upper_arm" to BoneMotionCurve(Vec3(8f, 0f, -8f)),
                "l_forearm" to BoneMotionCurve(Vec3(-18f, 0f, 0f)),
                "r_upper_arm" to BoneMotionCurve(Vec3(8f, 0f, 8f)),
                "r_forearm" to BoneMotionCurve(Vec3(-18f, 0f, 0f))
            )
        ),
        FullBodyAnimationSpec(
            id = "fb_laugh",
            name = "Laugh",
            category = FullBodyCategory.EMOTIONS_TALKING,
            tags = "funny haha comedy belly laugh joy giggle",
            defaultDurationFrames = 48,
            expressionId = "expr_laugh_face",
            handPartId = "hand_laugh",
            legPartId = "leg_carefree"
        ),
        FullBodyAnimationSpec(
            id = "fb_crying",
            name = "Crying",
            category = FullBodyCategory.EMOTIONS_TALKING,
            tags = "sob tears sad weep heartbreak wipe eyes",
            defaultDurationFrames = 64,
            expressionId = "expr_idle_sad",
            handPartId = "hand_hands_covering_face",
            rootBobAmp = 0.025f,
            rootBobFreq = 2f,
            boneOverrides = mapOf(
                "spine" to BoneMotionCurve(Vec3(18f, 0f, 0f), Vec3(6f, 0f, 4f), 2f),
                "head" to BoneMotionCurve(Vec3(22f, 0f, 0f), Vec3(5f, 6f, 4f), 2f),
                "l_thigh" to BoneMotionCurve(Vec3(-8f, 0f, -4f)),
                "l_shin" to BoneMotionCurve(Vec3(14f, 0f, 0f), clampPositiveX = true),
                "r_thigh" to BoneMotionCurve(Vec3(-8f, 0f, 4f)),
                "r_shin" to BoneMotionCurve(Vec3(14f, 0f, 0f), clampPositiveX = true)
            )
        ),
        FullBodyAnimationSpec(
            id = "fb_crying_2",
            name = "Crying 2",
            category = FullBodyCategory.EMOTIONS_TALKING,
            tags = "deep sob grief kneel cry drama breakdown",
            defaultDurationFrames = 72,
            expressionId = "expr_idle_sad",
            handPartId = "hand_hands_covering_face",
            rootOffsetY = -0.18f,
            rootBobAmp = 0.03f,
            rootBobFreq = 2f,
            boneOverrides = mapOf(
                "spine" to BoneMotionCurve(Vec3(28f, 0f, 0f), Vec3(8f, 0f, 5f), 2f),
                "head" to BoneMotionCurve(Vec3(26f, 0f, -6f), Vec3(6f, 8f, 4f), 2f),
                "l_thigh" to BoneMotionCurve(Vec3(-32f, 0f, -6f)),
                "l_shin" to BoneMotionCurve(Vec3(52f, 0f, 0f), clampPositiveX = true),
                "r_thigh" to BoneMotionCurve(Vec3(-32f, 0f, 6f)),
                "r_shin" to BoneMotionCurve(Vec3(52f, 0f, 0f), clampPositiveX = true)
            )
        ),
        FullBodyAnimationSpec(
            id = "fb_being_depressed",
            name = "Being Depressed",
            category = FullBodyCategory.EMOTIONS_TALKING,
            tags = "hopeless sad exhausted slumped heartbroken sigh",
            defaultDurationFrames = 84,
            expressionId = "expr_idle_sad",
            rootOffsetY = -0.06f,
            rootBobAmp = 0.014f,
            rootBobFreq = 1f,
            boneOverrides = mapOf(
                "spine" to BoneMotionCurve(Vec3(24f, 0f, 0f), Vec3(4f, 0f, 2f), 1f),
                "head" to BoneMotionCurve(Vec3(32f, 0f, -6f), Vec3(4f, 0f, 3f), 1f),
                "l_upper_arm" to BoneMotionCurve(Vec3(18f, 0f, -3f), Vec3(3f, 0f, 0f), 1f),
                "l_forearm" to BoneMotionCurve(Vec3(-14f, 0f, 8f)),
                "r_upper_arm" to BoneMotionCurve(Vec3(18f, 0f, 3f), Vec3(3f, 0f, 0f), 1f),
                "r_forearm" to BoneMotionCurve(Vec3(-14f, 0f, -8f)),
                "l_thigh" to BoneMotionCurve(Vec3(-12f, 0f, -3f)),
                "l_shin" to BoneMotionCurve(Vec3(20f, 0f, 0f), clampPositiveX = true),
                "r_thigh" to BoneMotionCurve(Vec3(-12f, 0f, 3f)),
                "r_shin" to BoneMotionCurve(Vec3(20f, 0f, 0f), clampPositiveX = true)
            )
        ),
        FullBodyAnimationSpec(
            id = "fb_fear",
            name = "Fear",
            category = FullBodyCategory.EMOTIONS_TALKING,
            tags = "scared horror ghost terrified shock shiver",
            defaultDurationFrames = 44,
            expressionId = "expr_fear",
            handPartId = "hand_fear",
            legPartId = "leg_hiding"
        ),
        FullBodyAnimationSpec(
            id = "fb_in_fear",
            name = "In Fear",
            category = FullBodyCategory.EMOTIONS_TALKING,
            tags = "tremble backing away panic horror scared",
            defaultDurationFrames = 44,
            expressionId = "expr_fear",
            handPartId = "hand_fear",
            rootOffsetY = -0.10f,
            rootSwayX = 0.03f,
            boneOverrides = mapOf(
                "spine" to BoneMotionCurve(Vec3(-12f, 0f, 0f), Vec3(4f, 6f, 5f), 3f),
                "l_thigh" to BoneMotionCurve(Vec3(-26f, 0f, -8f), Vec3(6f, 0f, 0f), 3f),
                "l_shin" to BoneMotionCurve(Vec3(42f, 0f, 0f), Vec3(-4f, 0f, 0f), 3f, clampPositiveX = true),
                "r_thigh" to BoneMotionCurve(Vec3(-26f, 0f, 8f), Vec3(-6f, 0f, 0f), 3f),
                "r_shin" to BoneMotionCurve(Vec3(42f, 0f, 0f), Vec3(4f, 0f, 0f), 3f, clampPositiveX = true)
            )
        ),
        FullBodyAnimationSpec(
            id = "fb_fed_up",
            name = "Fed Up",
            category = FullBodyCategory.EMOTIONS_TALKING,
            tags = "annoyed exasperated shrug done eye roll",
            defaultDurationFrames = 60,
            expressionId = "expr_fed_up",
            handPartId = "hand_fed_up",
            legPartId = "leg_bored"
        ),
        FullBodyAnimationSpec(
            id = "fb_bored",
            name = "Bored",
            category = FullBodyCategory.EMOTIONS_TALKING,
            tags = "tired yawn waiting dull slouch",
            defaultDurationFrames = 72,
            expressionId = "expr_bored_face",
            handPartId = "hand_bored",
            legPartId = "leg_bored"
        ),
        FullBodyAnimationSpec(
            id = "fb_carefree",
            name = "Carefree",
            category = FullBodyCategory.EMOTIONS_TALKING,
            tags = "chill happy relaxed whistling joyful sway",
            defaultDurationFrames = 60,
            expressionId = "expr_carefree_face",
            handPartId = "hand_carefree",
            legPartId = "leg_carefree"
        ),
        FullBodyAnimationSpec(
            id = "fb_doubt",
            name = "Doubt",
            category = FullBodyCategory.EMOTIONS_TALKING,
            tags = "confused suspicious thinking chin scratch hmm",
            defaultDurationFrames = 64,
            expressionId = "expr_doubt_face",
            handPartId = "hand_doubt_r",
            legPartId = "leg_listener"
        ),
        FullBodyAnimationSpec(
            id = "fb_idea",
            name = "Idea",
            category = FullBodyCategory.EMOTIONS_TALKING,
            tags = "eureka lightbulb smart aha finger up excited",
            defaultDurationFrames = 56,
            expressionId = "expr_idea_face",
            handPartId = "hand_idea_r",
            legPartId = "leg_carefree"
        ),
        FullBodyAnimationSpec(
            id = "fb_clapping",
            name = "Clapping",
            category = FullBodyCategory.EMOTIONS_TALKING,
            tags = "applause cheer bravo happy celebrate",
            defaultDurationFrames = 48,
            expressionId = "expr_clapping",
            handPartId = "hand_clapping",
            legPartId = "leg_carefree"
        ),
        FullBodyAnimationSpec(
            id = "fb_coughing",
            name = "Coughing",
            category = FullBodyCategory.EMOTIONS_TALKING,
            tags = "sick cold ill sneeze throat cover mouth",
            defaultDurationFrames = 52,
            expressionId = "expr_coughing",
            handPartId = "hand_coughing_r",
            legPartId = "leg_bored"
        ),
        FullBodyAnimationSpec(
            id = "fb_hand_on_forehead",
            name = "Hand On Forehead",
            category = FullBodyCategory.EMOTIONS_TALKING,
            tags = "facepalm stress headache worried oh no tension",
            defaultDurationFrames = 64,
            expressionId = "expr_hand_on_forehead",
            handPartId = "hand_hand_on_forehead",
            legPartId = "leg_bored"
        ),
        FullBodyAnimationSpec(
            id = "fb_hands_covering_face",
            name = "Hands Covering Face",
            category = FullBodyCategory.EMOTIONS_TALKING,
            tags = "shy horror crying hide eyes embarrassed",
            defaultDurationFrames = 64,
            expressionId = "expr_fear",
            handPartId = "hand_hands_covering_face",
            legPartId = "leg_hiding"
        ),
        FullBodyAnimationSpec(
            id = "fb_hands_on_hips",
            name = "Hands On Hips",
            category = FullBodyCategory.EMOTIONS_TALKING,
            tags = "confident proud boss attitude akimbo waist",
            defaultDurationFrames = 64,
            expressionId = "expr_idle_happy",
            handPartId = "hand_hands_on_hips",
            legPartId = "leg_listener"
        ),
        FullBodyAnimationSpec(
            id = "fb_crossed_arms",
            name = "Crossed Arms",
            category = FullBodyCategory.EMOTIONS_TALKING,
            tags = "folded arms serious stubborn waiting stern",
            defaultDurationFrames = 64,
            expressionId = "expr_idle_angry",
            handPartId = "hand_crossed_arms",
            legPartId = "leg_listener"
        ),
        FullBodyAnimationSpec(
            id = "fb_hiding",
            name = "Hiding",
            category = FullBodyCategory.EMOTIONS_TALKING,
            tags = "duck cover stealth secret behind wall peek",
            defaultDurationFrames = 60,
            expressionId = "expr_hiding",
            handPartId = "hand_hiding",
            legPartId = "leg_hiding",
            rootOffsetY = -0.04f,
            rootSwayX = 0.06f,
            boneOverrides = mapOf(
                "spine" to BoneMotionCurve(Vec3(18f, -12f, -8f), Vec3(4f, 22f, 12f), freq = 1f),
                "head" to BoneMotionCurve(Vec3(-8f, 18f, 6f), Vec3(4f, 26f, 8f), freq = 1f),
                "l_upper_arm" to BoneMotionCurve(Vec3(-62f, 22f, 14f), Vec3(6f, 6f, 4f), freq = 1f),
                "r_upper_arm" to BoneMotionCurve(Vec3(-74f, -26f, -18f), Vec3(8f, 8f, 5f), freq = 1f)
            )
        ),
        FullBodyAnimationSpec(
            id = "fb_hugging",
            name = "Hugging",
            category = FullBodyCategory.EMOTIONS_TALKING,
            tags = "embrace love friend warm welcome hug",
            defaultDurationFrames = 64,
            expressionId = "expr_idle_happy",
            handPartId = "hand_hugging",
            legPartId = "leg_bye_bye"
        ),
        FullBodyAnimationSpec(
            id = "fb_bye_bye",
            name = "Bye Bye",
            category = FullBodyCategory.EMOTIONS_TALKING,
            tags = "wave goodbye hello greeting farewell",
            defaultDurationFrames = 56,
            expressionId = "expr_idle_happy",
            handPartId = "hand_bye_bye",
            legPartId = "leg_bye_bye"
        ),
        FullBodyAnimationSpec(
            id = "fb_eyeblink",
            name = "Eyeblink",
            category = FullBodyCategory.EMOTIONS_TALKING,
            tags = "blink eyes portrait calm natural gaze",
            defaultDurationFrames = 60,
            expressionId = "expr_idle_happy",
            eyeblinkMode = EyeblinkMode.ENABLE,
            rootBobAmp = 0.008f,
            rootBobFreq = 1f,
            boneOverrides = mapOf(
                "head" to BoneMotionCurve(Vec3(0f, 0f, 0f), Vec3(2f, 2f, 1.5f), 1f),
                "l_upper_arm" to BoneMotionCurve(Vec3(0f, 0f, -7f)),
                "l_forearm" to BoneMotionCurve(Vec3(-12f, 0f, 0f)),
                "r_upper_arm" to BoneMotionCurve(Vec3(0f, 0f, 7f)),
                "r_forearm" to BoneMotionCurve(Vec3(-12f, 0f, 0f))
            )
        ),
        FullBodyAnimationSpec(
            id = "fb_dance",
            name = "Dance",
            category = FullBodyCategory.EMOTIONS_TALKING,
            tags = "party bollywood bhangra groove celebration music",
            defaultDurationFrames = 48,
            expressionId = "expr_laugh_face",
            rootBobAmp = 0.09f,
            rootBobFreq = 2f,
            rootSwayX = 0.07f,
            boneOverrides = mapOf(
                "hips" to BoneMotionCurve(Vec3(0f, 0f, 0f), Vec3(4f, 18f, 12f), 1f),
                "spine" to BoneMotionCurve(Vec3(-4f, 0f, 0f), Vec3(6f, -16f, -10f), 1f),
                "head" to BoneMotionCurve(Vec3(-4f, 0f, 0f), Vec3(8f, 12f, 10f), 2f),
                "l_upper_arm" to BoneMotionCurve(Vec3(-98f, 16f, -44f), Vec3(-28f, 0f, -20f), 2f),
                "l_forearm" to BoneMotionCurve(Vec3(-64f, 0f, 20f), Vec3(-26f, 0f, 18f), 2f, 45f),
                "r_upper_arm" to BoneMotionCurve(Vec3(-98f, -16f, 44f), Vec3(28f, 0f, 20f), 2f),
                "r_forearm" to BoneMotionCurve(Vec3(-64f, 0f, -20f), Vec3(26f, 0f, -18f), 2f, 45f),
                "l_thigh" to BoneMotionCurve(Vec3(-24f, -8f, -10f), Vec3(24f, 0f, 0f), 2f),
                "l_shin" to BoneMotionCurve(Vec3(38f, 0f, 0f), Vec3(-22f, 0f, 0f), 2f, clampPositiveX = true),
                "r_thigh" to BoneMotionCurve(Vec3(-24f, 8f, 10f), Vec3(-24f, 0f, 0f), 2f),
                "r_shin" to BoneMotionCurve(Vec3(38f, 0f, 0f), Vec3(22f, 0f, 0f), 2f, clampPositiveX = true)
            )
        ),
        FullBodyAnimationSpec(
            id = "fb_victory_cheer",
            name = "Victory Celebration / Cheering",
            category = FullBodyCategory.EMOTIONS_TALKING,
            tags = "win celebrate hooray cheering arms up success happy",
            defaultDurationFrames = 48,
            motionShape = FullBodyMotionShape.PUNCHY_ACTION,
            expressionId = "expr_laugh_face",
            rootBobAmp = 0.09f,
            rootBobFreq = 2f,
            boneOverrides = mapOf(
                "spine" to BoneMotionCurve(Vec3(-8f, 0f, 0f), Vec3(4f, 0f, 4f), 2f),
                "l_upper_arm" to BoneMotionCurve(Vec3(-148f, 0f, -26f), Vec3(-12f, 0f, -10f), 2f),
                "l_forearm" to BoneMotionCurve(Vec3(-22f, 0f, 10f), Vec3(-14f, 0f, 0f), 2f),
                "r_upper_arm" to BoneMotionCurve(Vec3(-148f, 0f, 26f), Vec3(-12f, 0f, 10f), 2f),
                "r_forearm" to BoneMotionCurve(Vec3(-22f, 0f, -10f), Vec3(-14f, 0f, 0f), 2f),
                "l_thigh" to BoneMotionCurve(Vec3(-12f, 0f, -8f), Vec3(8f, 0f, 0f), 2f),
                "l_shin" to BoneMotionCurve(Vec3(20f, 0f, 0f), Vec3(-12f, 0f, 0f), 2f, clampPositiveX = true),
                "r_thigh" to BoneMotionCurve(Vec3(-12f, 0f, 8f), Vec3(8f, 0f, 0f), 2f),
                "r_shin" to BoneMotionCurve(Vec3(20f, 0f, 0f), Vec3(-12f, 0f, 0f), 2f, clampPositiveX = true)
            )
        ),
        FullBodyAnimationSpec(
            id = "fb_pointing_forward",
            name = "Pointing Forward",
            category = FullBodyCategory.EVERYDAY,
            tags = "point accuse direct order finger right forward",
            defaultDurationFrames = 56,
            motionShape = FullBodyMotionShape.PUNCHY_ACTION,
            expressionId = "expr_idle_angry",
            legPartId = "leg_angry",
            speakingMode = SpeakingMode.AUTO_LIP_SYNC,
            boneOverrides = mapOf(
                "spine" to BoneMotionCurve(Vec3(8f, -12f, 0f), Vec3(3f, 4f, 0f), 2f),
                "l_upper_arm" to BoneMotionCurve(Vec3(-12f, 0f, -24f)),
                "l_forearm" to BoneMotionCurve(Vec3(-32f, 0f, 28f)),
                "r_upper_arm" to BoneMotionCurve(Vec3(-88f, -6f, 6f), Vec3(-8f, 0f, 0f), 2f),
                "r_forearm" to BoneMotionCurve(Vec3(-10f, 0f, 0f), Vec3(-8f, 0f, 0f), 2f)
            )
        ),
        FullBodyAnimationSpec(
            id = "fb_shrug_confused",
            name = "Shrugging (Dont Know)",
            category = FullBodyCategory.EMOTIONS_TALKING,
            tags = "idk shrug confused dont know helpless palms up",
            defaultDurationFrames = 56,
            expressionId = "expr_doubt_face",
            legPartId = "leg_listener",
            boneOverrides = mapOf(
                "spine" to BoneMotionCurve(Vec3(-4f, 0f, 0f), Vec3(4f, 0f, 6f), 1f),
                "head" to BoneMotionCurve(Vec3(4f, 0f, 14f), Vec3(2f, 8f, -8f), 1f),
                "l_upper_arm" to BoneMotionCurve(Vec3(-26f, -18f, -44f), Vec3(-8f, 0f, -12f), 1f),
                "l_forearm" to BoneMotionCurve(Vec3(-78f, 0f, -18f), Vec3(-10f, 0f, -8f), 1f),
                "r_upper_arm" to BoneMotionCurve(Vec3(-26f, 18f, 44f), Vec3(-8f, 0f, 12f), 1f),
                "r_forearm" to BoneMotionCurve(Vec3(-78f, 0f, 18f), Vec3(-10f, 0f, 8f), 1f)
            )
        ),
        FullBodyAnimationSpec(
            id = "fb_surprised_gasp",
            name = "Surprised Gasp",
            category = FullBodyCategory.EMOTIONS_TALKING,
            tags = "shock wow omg amazed hands mouth",
            defaultDurationFrames = 52,
            expressionId = "expr_fear",
            rootBobAmp = 0.03f,
            rootBobFreq = 1f,
            boneOverrides = mapOf(
                "spine" to BoneMotionCurve(Vec3(-8f, 0f, 0f), Vec3(5f, 0f, 0f), 1f),
                "l_upper_arm" to BoneMotionCurve(Vec3(-76f, 24f, -10f), Vec3(-6f, 0f, 0f), 1f),
                "l_forearm" to BoneMotionCurve(Vec3(-118f, 0f, 22f)),
                "r_upper_arm" to BoneMotionCurve(Vec3(-76f, -24f, 10f), Vec3(-6f, 0f, 0f), 1f),
                "r_forearm" to BoneMotionCurve(Vec3(-118f, 0f, -22f))
            )
        ),
        FullBodyAnimationSpec(
            id = "fb_thinking_walk",
            name = "Thinking Pace",
            category = FullBodyCategory.EMOTIONS_TALKING,
            tags = "ponder pace walking chin think idea",
            defaultDurationFrames = 64,
            expressionId = "expr_doubt_face",
            handPartId = "hand_doubt_l",
            legPartId = "leg_walking_slowly"
        )
    )
}
