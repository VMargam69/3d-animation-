package com.example.engine.animation

import com.example.engine.model.Vec3

/**
 * Unified data-driven Modular Preset Catalog for DraftRig 3D.
 * Contains Phase 4A Core 45 Presets + Phase 4B Desi / Storytelling 114 Expansion Presets (159 total).
 */
object ModularPresetCatalog {

    // Helper builders for concise, readable, anatomically accurate bone curves
    internal fun expr(
        id: String,
        name: String,
        tags: String,
        profile: FacialExpressionProfile,
        duration: Int = 90
    ) = ModularPreset(
        id = id,
        name = name,
        channel = ModularChannel.EXPRESSION,
        tags = tags,
        defaultDurationFrames = duration,
        facial = profile
    )

    internal fun hand(
        id: String,
        name: String,
        tags: String,
        spine: BoneMotionCurve = BoneMotionCurve(),
        lArm: BoneMotionCurve = BoneMotionCurve(Vec3(0f, 0f, -6f)),
        lFore: BoneMotionCurve = BoneMotionCurve(Vec3(-12f, 0f, 0f)),
        rArm: BoneMotionCurve = BoneMotionCurve(Vec3(0f, 0f, 6f)),
        rFore: BoneMotionCurve = BoneMotionCurve(Vec3(-12f, 0f, 0f)),
        duration: Int = 72
    ) = ModularPreset(
        id = id,
        name = name,
        channel = ModularChannel.HAND_PART,
        tags = tags,
        defaultDurationFrames = duration,
        boneCurves = mapOf(
            "spine" to spine,
            "l_upper_arm" to lArm,
            "l_forearm" to lFore,
            "r_upper_arm" to rArm,
            "r_forearm" to rFore
        )
    )

    internal fun leg(
        id: String,
        name: String,
        tags: String,
        hipOffsetY: Float = 0f,
        hipBobAmp: Float = 0.02f,
        hipBobFreq: Float = 2f,
        hipSwayX: Float = 0f,
        hipPitchX: Float = 0f,
        hipTiltZ: Float = 0f,
        hipYawY: Float = 0f,
        lThigh: BoneMotionCurve = BoneMotionCurve(),
        lShin: BoneMotionCurve = BoneMotionCurve(clampPositiveX = true),
        rThigh: BoneMotionCurve = BoneMotionCurve(),
        rShin: BoneMotionCurve = BoneMotionCurve(clampPositiveX = true),
        hipsExtra: BoneMotionCurve? = null,
        duration: Int = 60
    ) = ModularPreset(
        id = id,
        name = name,
        channel = ModularChannel.LEG_PART,
        tags = tags,
        defaultDurationFrames = duration,
        hipOffsetY = hipOffsetY,
        hipBobAmp = hipBobAmp,
        hipBobFreq = hipBobFreq,
        hipSwayX = hipSwayX,
        hipPitchX = hipPitchX,
        hipTiltZ = hipTiltZ,
        hipYawY = hipYawY,
        boneCurves = buildMap {
            hipsExtra?.let { put("hips", it) }
            put("l_thigh", lThigh)
            put("l_shin", lShin)
            put("r_thigh", rThigh)
            put("r_shin", rShin)
        }
    )

    // =========================================================================
    // PHASE 4A — CORE 45 PRESETS (15 Expressions + 15 Hand Parts + 15 Leg Parts)
    // =========================================================================

    private val coreExpressions: List<ModularPreset> = listOf(
        expr(
            "expr_idle_happy", "Idle Happy", "smile pleasant cheerful relax default",
            FacialExpressionProfile(browRaise = 0.25f, mouthSmile = 0.72f, mouthWidth = 1.12f, headNodAmp = 3f, headTiltZ = 3f, headRollAmp = 2f, chestReactAmp = 2f)
        ),
        expr(
            "expr_idle_sad", "Idle Sad", "upset down gloomy crying melancholy",
            FacialExpressionProfile(browTilt = 0.75f, browRaise = -0.15f, eyeSquint = 0.2f, eyeLookY = -0.35f, mouthSmile = -0.78f, mouthWidth = 0.85f, headPitchX = 14f, headNodAmp = 2.5f, headTiltZ = -5f, chestReactPitch = 6f)
        ),
        expr(
            "expr_idle_angry", "Idle Angry", "mad annoyed stern frown serious",
            FacialExpressionProfile(browTilt = -0.78f, browRaise = -0.45f, eyeSquint = 0.35f, mouthSmile = -0.62f, mouthWidth = 0.92f, headPitchX = 6f, headNodAmp = 2f, headShakeAmp = 3f, chestReactPitch = 4f)
        ),
        expr(
            "expr_angry_face", "Angry Face", "furious rage shout scowl mad",
            FacialExpressionProfile(browTilt = -1.0f, browRaise = -0.65f, eyeSquint = 0.45f, mouthSmile = -0.92f, mouthOpenBase = 0.36f, mouthWidth = 1.15f, headPitchX = 9f, headNodAmp = 5f, headShakeAmp = 7f, chestReactPitch = 7f, cycleFreq = 1.6f, talkingPulse = 0.25f)
        ),
        expr(
            "expr_laugh_face", "Laugh Face", "haha funny joy comedy giggle",
            FacialExpressionProfile(browRaise = 0.55f, eyeSquint = 0.65f, mouthSmile = 1.0f, mouthOpenBase = 0.52f, mouthWidth = 1.32f, headPitchX = -10f, headNodAmp = 9f, headRollAmp = 4f, chestReactAmp = 6f, cycleFreq = 2.4f, talkingPulse = 0.42f)
        ),
        expr(
            "expr_fear", "Fear", "scared terrified horror shock gasp",
            FacialExpressionProfile(browTilt = 0.85f, browRaise = 0.95f, eyeWide = 1.0f, mouthSmile = -0.55f, mouthOpenBase = 0.58f, mouthWidth = 0.72f, headPitchX = -4f, headShakeAmp = 6f, headRollAmp = 3f, chestReactPitch = -5f, cycleFreq = 3.2f)
        ),
        expr(
            "expr_bored_face", "Bored Face", "tired sleepy yawn dull unimpressed",
            FacialExpressionProfile(browRaise = -0.35f, eyeSquint = 0.58f, eyeLookX = 0.25f, mouthSmile = -0.22f, mouthOpenBase = 0.08f, mouthWidth = 0.82f, headPitchX = 8f, headTiltZ = -9f, headNodAmp = 2f, headRollAmp = 2f, cycleFreq = 0.55f)
        ),
        expr(
            "expr_doubt_face", "Doubt Face", "suspicious confused think question hmm",
            FacialExpressionProfile(browTilt = -0.38f, browRaise = 0.32f, eyeSquint = 0.3f, eyeLookX = -0.55f, mouthSmile = -0.28f, mouthWidth = 0.78f, headYawY = -10f, headTiltZ = 11f, headNodAmp = 1.5f, headShakeAmp = 4f, cycleFreq = 0.8f)
        ),
        expr(
            "expr_idea_face", "Idea Face", "eureka smart aha excited lightbulb",
            FacialExpressionProfile(browRaise = 0.85f, eyeWide = 0.65f, eyeLookY = 0.35f, mouthSmile = 0.82f, mouthOpenBase = 0.26f, mouthWidth = 1.05f, headPitchX = -9f, headTiltZ = 6f, headNodAmp = 6f, chestReactPitch = -4f, cycleFreq = 1.4f)
        ),
        expr(
            "expr_listener_face", "Listener Face", "nodding attentive agree polite calm",
            FacialExpressionProfile(browRaise = 0.2f, mouthSmile = 0.38f, headPitchX = 3f, headNodAmp = 9f, headTiltZ = 4f, headRollAmp = 2f, cycleFreq = 1.25f)
        ),
        expr(
            "expr_look_left", "Look Left", "turn glance side left",
            FacialExpressionProfile(browRaise = 0.1f, eyeLookX = -0.95f, mouthSmile = 0.1f, headYawY = -36f, headShakeAmp = 5f, headNodAmp = 2f, cycleFreq = 0.7f)
        ),
        expr(
            "expr_look_right", "Look Right", "turn glance side right",
            FacialExpressionProfile(browRaise = 0.1f, eyeLookX = 0.95f, mouthSmile = 0.1f, headYawY = 36f, headShakeAmp = 5f, headNodAmp = 2f, cycleFreq = 0.7f)
        ),
        expr(
            "expr_look_up", "Look Up", "sky ceiling upward gaze wonder",
            FacialExpressionProfile(browRaise = 0.65f, eyeLookY = 0.9f, mouthSmile = 0.15f, mouthOpenBase = 0.12f, headPitchX = -26f, headNodAmp = 4f, chestReactPitch = -6f, cycleFreq = 0.75f)
        ),
        expr(
            "expr_look_down", "Look Down", "floor ground shy reading lookdown",
            FacialExpressionProfile(browTilt = 0.2f, eyeLookY = -0.9f, mouthSmile = -0.05f, headPitchX = 28f, headNodAmp = 3.5f, chestReactPitch = 5f, cycleFreq = 0.75f)
        ),
        expr(
            "expr_look_around", "Look Around", "search scan curious inspect left right",
            FacialExpressionProfile(browRaise = 0.3f, eyeLookX = 0.1f, mouthSmile = 0.05f, headPitchX = -2f, headShakeAmp = 34f, headNodAmp = 5f, headRollAmp = 4f, cycleFreq = 0.85f)
        )
    )

    private val coreHandParts: List<ModularPreset> = listOf(
        hand(
            "hand_walk", "Walk", "swing stride natural locomotion",
            spine = BoneMotionCurve(Vec3(3f, 0f, 0f), Vec3(0f, -8f, 0f), 1f),
            lArm = BoneMotionCurve(Vec3(0f, 0f, -6f), Vec3(-28f, 0f, 0f), 1f),
            lFore = BoneMotionCurve(Vec3(-20f, 0f, 0f), Vec3(-12f, 0f, 0f), 1f, 90f),
            rArm = BoneMotionCurve(Vec3(0f, 0f, 6f), Vec3(28f, 0f, 0f), 1f),
            rFore = BoneMotionCurve(Vec3(-20f, 0f, 0f), Vec3(12f, 0f, 0f), 1f, 90f),
            duration = 48
        ),
        hand(
            "hand_jogging", "Jogging", "run pump athletic sprint cardio",
            spine = BoneMotionCurve(Vec3(10f, 0f, 0f), Vec3(2f, -14f, 0f), 1f),
            lArm = BoneMotionCurve(Vec3(-8f, 0f, -10f), Vec3(-46f, 0f, 0f), 1f),
            lFore = BoneMotionCurve(Vec3(-78f, 0f, 10f), Vec3(-14f, 0f, 0f), 1f, 45f),
            rArm = BoneMotionCurve(Vec3(-8f, 0f, 10f), Vec3(46f, 0f, 0f), 1f),
            rFore = BoneMotionCurve(Vec3(-78f, 0f, -10f), Vec3(14f, 0f, 0f), 1f, 45f),
            duration = 32
        ),
        hand(
            "hand_clapping", "Clapping", "applause bravo cheer happy clap",
            spine = BoneMotionCurve(Vec3(3f, 0f, 0f), Vec3(3f, 0f, 0f), 2f),
            lArm = BoneMotionCurve(Vec3(-52f, 18f, 14f), Vec3(-6f, 12f, 14f), 2.5f),
            lFore = BoneMotionCurve(Vec3(-72f, 0f, 24f), Vec3(-8f, 0f, 16f), 2.5f),
            rArm = BoneMotionCurve(Vec3(-52f, -18f, -14f), Vec3(-6f, -12f, -14f), 2.5f),
            rFore = BoneMotionCurve(Vec3(-72f, 0f, -24f), Vec3(-8f, 0f, -16f), 2.5f),
            duration = 48
        ),
        hand(
            "hand_namaskar", "Namaskar", "namaste greet pranam respect indian prayer",
            spine = BoneMotionCurve(Vec3(10f, 0f, 0f), Vec3(6f, 0f, 0f), 0.75f),
            lArm = BoneMotionCurve(Vec3(-42f, 22f, 18f), Vec3(-4f, 0f, 2f), 0.75f),
            lFore = BoneMotionCurve(Vec3(-98f, 0f, 32f), Vec3(-5f, 0f, 0f), 0.75f),
            rArm = BoneMotionCurve(Vec3(-42f, -22f, -18f), Vec3(-4f, 0f, -2f), 0.75f),
            rFore = BoneMotionCurve(Vec3(-98f, 0f, -32f), Vec3(-5f, 0f, 0f), 0.75f),
            duration = 72
        ),
        hand(
            "hand_bye_bye", "Bye Bye", "wave goodbye hello greeting hand",
            spine = BoneMotionCurve(Vec3(0f, 4f, -3f), Vec3(0f, 3f, 2f), 1f),
            lArm = BoneMotionCurve(Vec3(-6f, 0f, -10f), Vec3(4f, 0f, -2f), 1f),
            lFore = BoneMotionCurve(Vec3(-16f, 0f, 0f)),
            rArm = BoneMotionCurve(Vec3(-128f, -10f, 34f), Vec3(0f, 0f, 14f), 2.5f),
            rFore = BoneMotionCurve(Vec3(-28f, 0f, -8f), Vec3(0f, 0f, 26f), 2.5f, 40f),
            duration = 56
        ),
        hand(
            "hand_angry_fight", "Angry Fight", "punch boxing combat guard brawl",
            spine = BoneMotionCurve(Vec3(12f, -12f, 0f), Vec3(4f, 18f, 0f), 2f),
            lArm = BoneMotionCurve(Vec3(-76f, 14f, -8f), Vec3(-34f, 0f, 0f), 2f),
            lFore = BoneMotionCurve(Vec3(-92f, 0f, 18f), Vec3(42f, 0f, 0f), 2f),
            rArm = BoneMotionCurve(Vec3(-82f, -16f, 10f), Vec3(36f, 0f, 0f), 2f),
            rFore = BoneMotionCurve(Vec3(-96f, 0f, -18f), Vec3(-40f, 0f, 0f), 2f),
            duration = 42
        ),
        hand(
            "hand_hands_on_hips", "Hands On Hips", "confident boss attitude waist akimbo",
            spine = BoneMotionCurve(Vec3(-4f, 0f, 0f), Vec3(2f, 3f, 2f), 0.8f),
            lArm = BoneMotionCurve(Vec3(-12f, 0f, -42f), Vec3(2f, 0f, -3f), 0.8f),
            lFore = BoneMotionCurve(Vec3(-24f, 0f, 64f), Vec3(0f, 0f, 3f), 0.8f),
            rArm = BoneMotionCurve(Vec3(-12f, 0f, 42f), Vec3(2f, 0f, 3f), 0.8f),
            rFore = BoneMotionCurve(Vec3(-24f, 0f, -64f), Vec3(0f, 0f, -3f), 0.8f),
            duration = 72
        ),
        hand(
            "hand_crossed_arms", "Crossed Arms", "folded stubborn waiting serious chest",
            spine = BoneMotionCurve(Vec3(-2f, 0f, 0f), Vec3(2f, 2f, 0f), 0.7f),
            lArm = BoneMotionCurve(Vec3(-46f, 28f, 12f), Vec3(2f, 0f, 0f), 0.7f),
            lFore = BoneMotionCurve(Vec3(-92f, 0f, 48f), Vec3(2f, 0f, 0f), 0.7f),
            rArm = BoneMotionCurve(Vec3(-52f, -28f, -12f), Vec3(2f, 0f, 0f), 0.7f),
            rFore = BoneMotionCurve(Vec3(-96f, 0f, -48f), Vec3(2f, 0f, 0f), 0.7f),
            duration = 72
        ),
        hand(
            "hand_talking", "Talking", "explain speak gesture dialogue conversation",
            spine = BoneMotionCurve(Vec3(3f, 0f, 0f), Vec3(3f, 6f, 2f), 1.2f),
            lArm = BoneMotionCurve(Vec3(-42f, 10f, -14f), Vec3(-18f, 8f, -8f), 1.5f, 30f),
            lFore = BoneMotionCurve(Vec3(-68f, 0f, 12f), Vec3(-22f, 0f, 10f), 1.5f, 70f),
            rArm = BoneMotionCurve(Vec3(-48f, -12f, 16f), Vec3(-22f, -10f, 10f), 1.8f, 150f),
            rFore = BoneMotionCurve(Vec3(-72f, 0f, -12f), Vec3(-24f, 0f, -10f), 1.8f, 200f),
            duration = 64
        ),
        hand(
            "hand_talking_on_phone", "Talking On Phone", "call mobile ear cellphone ring",
            spine = BoneMotionCurve(Vec3(2f, 4f, 3f), Vec3(2f, 4f, 2f), 0.9f),
            lArm = BoneMotionCurve(Vec3(-16f, 0f, -12f), Vec3(-10f, 0f, -4f), 1.2f),
            lFore = BoneMotionCurve(Vec3(-36f, 0f, 8f), Vec3(-14f, 0f, 0f), 1.2f),
            rArm = BoneMotionCurve(Vec3(-104f, -16f, 24f), Vec3(-4f, 0f, 3f), 0.9f),
            rFore = BoneMotionCurve(Vec3(-124f, 0f, -22f), Vec3(-4f, 0f, 0f), 0.9f),
            duration = 72
        ),
        hand(
            "hand_giving_things", "Giving Things", "offer hand over gift pass present",
            spine = BoneMotionCurve(Vec3(8f, 0f, 0f), Vec3(5f, 0f, 0f), 0.9f),
            lArm = BoneMotionCurve(Vec3(-58f, 10f, -6f), Vec3(-18f, 0f, 0f), 0.9f),
            lFore = BoneMotionCurve(Vec3(-32f, 0f, 10f), Vec3(14f, 0f, 0f), 0.9f),
            rArm = BoneMotionCurve(Vec3(-62f, -10f, 6f), Vec3(-18f, 0f, 0f), 0.9f),
            rFore = BoneMotionCurve(Vec3(-30f, 0f, -10f), Vec3(14f, 0f, 0f), 0.9f),
            duration = 64
        ),
        hand(
            "hand_holding_things", "Holding Things", "carry box tray package prop",
            spine = BoneMotionCurve(Vec3(4f, 0f, 0f), Vec3(2f, 0f, 2f), 1f),
            lArm = BoneMotionCurve(Vec3(-34f, 10f, -10f), Vec3(-4f, 0f, 0f), 1f),
            lFore = BoneMotionCurve(Vec3(-78f, 0f, 16f), Vec3(-4f, 0f, 0f), 1f),
            rArm = BoneMotionCurve(Vec3(-34f, -10f, 10f), Vec3(-4f, 0f, 0f), 1f),
            rFore = BoneMotionCurve(Vec3(-78f, 0f, -16f), Vec3(-4f, 0f, 0f), 1f),
            duration = 72
        ),
        hand(
            "hand_drinking_water_glass", "Drinking Water From Glass", "sip cup thirst beverage water",
            spine = BoneMotionCurve(Vec3(-3f, 0f, 0f), Vec3(-4f, 0f, 0f), 0.9f),
            lArm = BoneMotionCurve(Vec3(-8f, 0f, -8f)),
            lFore = BoneMotionCurve(Vec3(-16f, 0f, 0f)),
            rArm = BoneMotionCurve(Vec3(-74f, -18f, 14f), Vec3(-22f, 0f, 4f), 0.9f),
            rFore = BoneMotionCurve(Vec3(-98f, 0f, -16f), Vec3(-18f, 0f, 0f), 0.9f),
            duration = 72
        ),
        hand(
            "hand_eating", "Eating", "food meal bite lunch dinner feed",
            spine = BoneMotionCurve(Vec3(6f, 0f, 0f), Vec3(4f, 0f, 0f), 1.4f),
            lArm = BoneMotionCurve(Vec3(-44f, 16f, -6f), Vec3(-4f, 0f, 0f), 1.4f),
            lFore = BoneMotionCurve(Vec3(-74f, 0f, 22f)),
            rArm = BoneMotionCurve(Vec3(-62f, -18f, 10f), Vec3(-26f, 0f, 0f), 1.4f),
            rFore = BoneMotionCurve(Vec3(-86f, 0f, -20f), Vec3(-28f, 0f, 0f), 1.4f),
            duration = 64
        ),
        hand(
            "hand_salute", "Salute", "army police officer respect military jai hind",
            spine = BoneMotionCurve(Vec3(-4f, 0f, 0f), Vec3(1f, 0f, 0f), 0.7f),
            lArm = BoneMotionCurve(Vec3(0f, 0f, -6f)),
            lFore = BoneMotionCurve(Vec3(-8f, 0f, 0f)),
            rArm = BoneMotionCurve(Vec3(-110f, -14f, 42f), Vec3(-4f, 0f, 2f), 0.7f),
            rFore = BoneMotionCurve(Vec3(-118f, 0f, -26f), Vec3(-2f, 0f, 0f), 0.7f),
            duration = 72
        )
    )

    private val coreLegParts: List<ModularPreset> = listOf(
        leg(
            "leg_walk", "Walk", "stride locomotion step walking",
            hipBobAmp = 0.055f, hipBobFreq = 2f, hipYawY = 6f, hipTiltZ = 3f,
            lThigh = BoneMotionCurve(Vec3(-4f, 0f, 0f), Vec3(34f, 0f, 0f), 1f),
            lShin = BoneMotionCurve(Vec3(16f, 0f, 0f), Vec3(28f, 0f, 0f), 1f, -90f, clampPositiveX = true),
            rThigh = BoneMotionCurve(Vec3(-4f, 0f, 0f), Vec3(-34f, 0f, 0f), 1f),
            rShin = BoneMotionCurve(Vec3(16f, 0f, 0f), Vec3(28f, 0f, 0f), 1f, 90f, clampPositiveX = true),
            duration = 44
        ),
        leg(
            "leg_walking_slowly", "Walking Slowly", "stroll calm slow walk tired",
            hipBobAmp = 0.03f, hipBobFreq = 2f, hipYawY = 4f, hipTiltZ = 2.5f,
            lThigh = BoneMotionCurve(Vec3(-2f, 0f, 0f), Vec3(20f, 0f, 0f), 0.65f),
            lShin = BoneMotionCurve(Vec3(10f, 0f, 0f), Vec3(18f, 0f, 0f), 0.65f, -90f, clampPositiveX = true),
            rThigh = BoneMotionCurve(Vec3(-2f, 0f, 0f), Vec3(-20f, 0f, 0f), 0.65f),
            rShin = BoneMotionCurve(Vec3(10f, 0f, 0f), Vec3(18f, 0f, 0f), 0.65f, 90f, clampPositiveX = true),
            duration = 64
        ),
        leg(
            "leg_jogging", "Jogging", "run sprint fast exercise",
            hipBobAmp = 0.11f, hipBobFreq = 2f, hipPitchX = 6f, hipYawY = 9f, hipTiltZ = 4f,
            lThigh = BoneMotionCurve(Vec3(-12f, 0f, 0f), Vec3(48f, 0f, 0f), 1f),
            lShin = BoneMotionCurve(Vec3(34f, 0f, 0f), Vec3(46f, 0f, 0f), 1f, -90f, clampPositiveX = true),
            rThigh = BoneMotionCurve(Vec3(-12f, 0f, 0f), Vec3(-48f, 0f, 0f), 1f),
            rShin = BoneMotionCurve(Vec3(34f, 0f, 0f), Vec3(46f, 0f, 0f), 1f, 90f, clampPositiveX = true),
            duration = 30
        ),
        leg(
            "leg_sitting", "Sitting", "chair bench stool seated rest",
            hipOffsetY = -0.36f, hipBobAmp = 0.008f, hipBobFreq = 1f,
            lThigh = BoneMotionCurve(Vec3(-86f, 0f, -5f), Vec3(2f, 0f, 0f), 0.8f),
            lShin = BoneMotionCurve(Vec3(86f, 0f, 0f), Vec3(-2f, 0f, 0f), 0.8f, clampPositiveX = true),
            rThigh = BoneMotionCurve(Vec3(-86f, 0f, 5f), Vec3(2f, 0f, 0f), 0.8f),
            rShin = BoneMotionCurve(Vec3(86f, 0f, 0f), Vec3(-2f, 0f, 0f), 0.8f, clampPositiveX = true),
            duration = 72
        ),
        leg(
            "leg_sitting_floor_idle", "Sitting Floor Idle", "ground cross legged meditation village sit",
            hipOffsetY = -0.64f, hipBobAmp = 0.008f, hipBobFreq = 1f,
            lThigh = BoneMotionCurve(Vec3(-82f, -34f, -36f), Vec3(1.5f, 0f, 0f), 0.8f),
            lShin = BoneMotionCurve(Vec3(122f, 18f, 22f), clampPositiveX = true),
            rThigh = BoneMotionCurve(Vec3(-82f, 34f, 36f), Vec3(1.5f, 0f, 0f), 0.8f),
            rShin = BoneMotionCurve(Vec3(122f, -18f, -22f), clampPositiveX = true),
            duration = 72
        ),
        leg(
            "leg_namaskar_sitting", "Namaskar Sitting", "prayer puja floor sit bow respect",
            hipOffsetY = -0.62f, hipBobAmp = 0.01f, hipBobFreq = 1f, hipPitchX = 6f,
            lThigh = BoneMotionCurve(Vec3(-86f, -30f, -32f)),
            lShin = BoneMotionCurve(Vec3(126f, 14f, 20f), clampPositiveX = true),
            rThigh = BoneMotionCurve(Vec3(-86f, 30f, 32f)),
            rShin = BoneMotionCurve(Vec3(126f, -14f, -20f), clampPositiveX = true),
            duration = 72
        ),
        leg(
            "leg_jump", "Jump", "hop leap bounce airborne",
            hipOffsetY = -0.05f, hipBobAmp = 0.44f, hipBobFreq = 1f,
            lThigh = BoneMotionCurve(Vec3(-24f, 0f, -4f), Vec3(-28f, 0f, 0f), 1f, 45f),
            lShin = BoneMotionCurve(Vec3(38f, 0f, 0f), Vec3(32f, 0f, 0f), 1f, 45f, clampPositiveX = true),
            rThigh = BoneMotionCurve(Vec3(-24f, 0f, 4f), Vec3(-28f, 0f, 0f), 1f, 45f),
            rShin = BoneMotionCurve(Vec3(38f, 0f, 0f), Vec3(32f, 0f, 0f), 1f, 45f, clampPositiveX = true),
            duration = 40
        ),
        leg(
            "leg_jump_up", "Jump Up", "launch takeoff leap vertical",
            hipOffsetY = 0.08f, hipBobAmp = 0.48f, hipBobFreq = 1f,
            lThigh = BoneMotionCurve(Vec3(-32f, 0f, -5f), Vec3(-22f, 0f, 0f), 1f),
            lShin = BoneMotionCurve(Vec3(46f, 0f, 0f), Vec3(26f, 0f, 0f), 1f, clampPositiveX = true),
            rThigh = BoneMotionCurve(Vec3(-14f, 0f, 5f), Vec3(-16f, 0f, 0f), 1f),
            rShin = BoneMotionCurve(Vec3(22f, 0f, 0f), Vec3(20f, 0f, 0f), 1f, clampPositiveX = true),
            duration = 36
        ),
        leg(
            "leg_jump_down", "Jump Down", "land drop crouch impact",
            hipOffsetY = -0.18f, hipBobAmp = 0.20f, hipBobFreq = 1f, hipPitchX = 8f,
            lThigh = BoneMotionCurve(Vec3(-44f, 0f, -6f), Vec3(26f, 0f, 0f), 1f),
            lShin = BoneMotionCurve(Vec3(68f, 0f, 0f), Vec3(-34f, 0f, 0f), 1f, clampPositiveX = true),
            rThigh = BoneMotionCurve(Vec3(-44f, 0f, 6f), Vec3(26f, 0f, 0f), 1f),
            rShin = BoneMotionCurve(Vec3(68f, 0f, 0f), Vec3(-34f, 0f, 0f), 1f, clampPositiveX = true),
            duration = 36
        ),
        leg(
            "leg_kick", "Kick", "martial fight strike foot",
            hipBobAmp = 0.03f, hipBobFreq = 1f, hipYawY = -14f, hipTiltZ = -8f,
            lThigh = BoneMotionCurve(Vec3(-6f, 0f, -6f)),
            lShin = BoneMotionCurve(Vec3(12f, 0f, 0f), clampPositiveX = true),
            rThigh = BoneMotionCurve(Vec3(-42f, 0f, 6f), Vec3(-58f, 0f, 0f), 1f),
            rShin = BoneMotionCurve(Vec3(26f, 0f, 0f), Vec3(-26f, 0f, 0f), 1f, 20f, clampPositiveX = true),
            duration = 40
        ),
        leg(
            "leg_kicking_ball", "Kicking Ball", "football soccer punt shoot",
            hipBobAmp = 0.04f, hipBobFreq = 1f, hipYawY = -10f,
            lThigh = BoneMotionCurve(Vec3(-8f, 0f, -4f), Vec3(6f, 0f, 0f), 1f),
            lShin = BoneMotionCurve(Vec3(14f, 0f, 0f), clampPositiveX = true),
            rThigh = BoneMotionCurve(Vec3(-14f, 0f, 4f), Vec3(-56f, 0f, 0f), 1f),
            rShin = BoneMotionCurve(Vec3(38f, 0f, 0f), Vec3(-38f, 0f, 0f), 1f, 35f, clampPositiveX = true),
            duration = 44
        ),
        leg(
            "leg_sneak_walk", "Sneak Walk", "stealth tiptoe crouch thief quiet",
            hipOffsetY = -0.22f, hipBobAmp = 0.045f, hipBobFreq = 2f, hipPitchX = 12f,
            lThigh = BoneMotionCurve(Vec3(-38f, 0f, -4f), Vec3(32f, 0f, 0f), 0.85f),
            lShin = BoneMotionCurve(Vec3(64f, 0f, 0f), Vec3(28f, 0f, 0f), 0.85f, -90f, clampPositiveX = true),
            rThigh = BoneMotionCurve(Vec3(-38f, 0f, 4f), Vec3(-32f, 0f, 0f), 0.85f),
            rShin = BoneMotionCurve(Vec3(64f, 0f, 0f), Vec3(28f, 0f, 0f), 0.85f, 90f, clampPositiveX = true),
            duration = 56
        ),
        leg(
            "leg_angry_fight", "Angry Fight", "combat stance wide martial ready",
            hipOffsetY = -0.10f, hipBobAmp = 0.04f, hipBobFreq = 2f, hipYawY = 12f,
            lThigh = BoneMotionCurve(Vec3(-28f, -10f, -12f), Vec3(6f, 0f, 0f), 2f),
            lShin = BoneMotionCurve(Vec3(38f, 0f, 0f), Vec3(-6f, 0f, 0f), 2f, clampPositiveX = true),
            rThigh = BoneMotionCurve(Vec3(18f, 12f, 12f), Vec3(-6f, 0f, 0f), 2f),
            rShin = BoneMotionCurve(Vec3(26f, 0f, 0f), Vec3(6f, 0f, 0f), 2f, clampPositiveX = true),
            duration = 44
        ),
        leg(
            "leg_leaning_on_wall", "Leaning On Wall", "casual cool chill crossed foot rest",
            hipOffsetY = -0.06f, hipBobAmp = 0.01f, hipBobFreq = 0.7f, hipPitchX = -6f, hipTiltZ = 4f,
            lThigh = BoneMotionCurve(Vec3(-10f, 0f, -4f)),
            lShin = BoneMotionCurve(Vec3(12f, 0f, 0f), clampPositiveX = true),
            rThigh = BoneMotionCurve(Vec3(-52f, 14f, 10f), Vec3(3f, 0f, 0f), 0.7f),
            rShin = BoneMotionCurve(Vec3(84f, 0f, -8f), clampPositiveX = true),
            duration = 72
        ),
        leg(
            "leg_bored", "Bored", "slouch weight shift waiting restless",
            hipOffsetY = -0.03f, hipBobAmp = 0.015f, hipBobFreq = 0.6f, hipSwayX = 0.06f, hipTiltZ = 6f,
            lThigh = BoneMotionCurve(Vec3(-8f, -6f, -6f), Vec3(5f, 0f, 0f), 0.6f),
            lShin = BoneMotionCurve(Vec3(14f, 0f, 0f), Vec3(8f, 0f, 0f), 0.6f, clampPositiveX = true),
            rThigh = BoneMotionCurve(Vec3(4f, 6f, 8f), Vec3(-4f, 0f, 0f), 0.6f),
            rShin = BoneMotionCurve(Vec3(8f, 0f, 0f), clampPositiveX = true),
            duration = 72
        )
    )

    private val corePresetIds: Set<String> by lazy {
        (coreExpressions + coreHandParts + coreLegParts).map { it.id }.toSet()
    }

    private val villageDesiKeywords = listOf(
        "village", "desi", "indian", "kisan", "farmer", "bail", "thela", "bori",
        "roti", "chapati", "chai", "thali", "kulhadi", "lathi", "mashaal", "laltain",
        "bhagwan", "divine", "ashirwaad", "namaskar", "pranam", "puja", "tokri",
        "shepherd", "cattle", "plough", "belan", "talwar", "gadi", "boat"
    )

    private val actionWorkKeywords = listOf(
        "hammer", "axe", "sword", "gun", "fire", "fight", "punch", "kick",
        "jump", "jog", "run", "drive", "driving", "carry", "dig", "chop",
        "carpenter", "blacksmith", "craft", "salute", "police", "army", "warrior",
        "guard", "climb", "push", "pull", "throw", "catch", "bonk", "whack",
        "torch", "flashlight", "lantern", "kick", "martial", "boxing"
    )

    private val storyDramaKeywords = listOf(
        "fear", "horror", "ghost", "scared", "cry", "sob", "angry", "rage",
        "sad", "fed up", "doubt", "idea", "eureka", "shock", "gasp", "hide",
        "hiding", "sneak", "stealth", "thief", "hug", "love", "laugh", "comedy",
        "facepalm", "forehead", "stress", "cough", "sick", "sneeze", "yawn",
        "bored", "surpris", "beg", "pray", "bless", "look behind", "search"
    )

    fun categoryFor(preset: ModularPreset): ModularPresetCategory {
        if (preset.id in corePresetIds) return ModularPresetCategory.CORE
        val hay = "${preset.name} ${preset.tags}".lowercase()
        return when {
            villageDesiKeywords.any { hay.contains(it) } -> ModularPresetCategory.VILLAGE_DESI
            actionWorkKeywords.any { hay.contains(it) } -> ModularPresetCategory.ACTION_WORK
            storyDramaKeywords.any { hay.contains(it) } -> ModularPresetCategory.STORY_DRAMA
            else -> ModularPresetCategory.EVERYDAY
        }
    }

    // Combined Phase 4A + Phase 4B Full Catalog (159 distinct presets)
    val expressions: List<ModularPreset> by lazy {
        (coreExpressions + ModularDesiExpressions.desiExpressions).sortedBy { it.name.lowercase() }
    }

    val handParts: List<ModularPreset> by lazy {
        (coreHandParts + ModularDesiHandParts.desiHandParts).sortedBy { it.name.lowercase() }
    }

    val legParts: List<ModularPreset> by lazy {
        (coreLegParts + ModularDesiExpressions.desiLegParts).sortedBy { it.name.lowercase() }
    }

    val allPresets: List<ModularPreset> by lazy {
        expressions + handParts + legParts
    }

    private val byIdMap: Map<String, ModularPreset> by lazy {
        allPresets.associateBy { it.id }
    }

    fun byId(id: String): ModularPreset? = byIdMap[id]

    fun search(
        query: String,
        channel: ModularChannel? = null,
        category: ModularPresetCategory = ModularPresetCategory.ALL
    ): List<ModularPreset> {
        val channelBase = when (channel) {
            ModularChannel.EXPRESSION -> expressions
            ModularChannel.HAND_PART -> handParts
            ModularChannel.LEG_PART -> legParts
            null -> allPresets
        }
        val base = if (category == ModularPresetCategory.ALL) {
            channelBase
        } else {
            channelBase.filter { categoryFor(it) == category }
        }
        val q = query.trim().lowercase()
        if (q.isEmpty()) return base
        val terms = q.split(Regex("\\s+")).filter { it.isNotEmpty() }
        return base.filter { preset ->
            val hay = "${preset.name} ${preset.tags} ${preset.channel.label}".lowercase()
            terms.all { term -> hay.contains(term) }
        }
    }
}
