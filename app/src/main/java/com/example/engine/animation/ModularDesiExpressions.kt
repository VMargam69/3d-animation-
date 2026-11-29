package com.example.engine.animation

import com.example.engine.animation.ModularPresetCatalog.expr
import com.example.engine.animation.ModularPresetCatalog.leg
import com.example.engine.model.Vec3

/**
 * Phase 4B Desi / Village / Storytelling Expansion Pack:
 * - 30 distinct Expressions
 * - 16 distinct Leg Parts
 */
internal object ModularDesiExpressions {

    val desiExpressions: List<ModularPreset> = listOf(
        expr(
            "expr_angry_fight", "Angry Fight", "brawl grit teeth aggressive combat",
            FacialExpressionProfile(browTilt = -0.95f, browRaise = -0.55f, eyeSquint = 0.5f, mouthSmile = -0.85f, mouthOpenBase = 0.28f, mouthWidth = 1.2f, headPitchX = 10f, headYawY = -8f, headNodAmp = 6f, chestReactPitch = 8f, cycleFreq = 2.0f)
        ),
        expr(
            "expr_angry_lipsing", "Angry Lipsing", "scolding yelling argument shout desi",
            FacialExpressionProfile(browTilt = -0.9f, browRaise = -0.45f, eyeSquint = 0.35f, mouthSmile = -0.75f, mouthOpenBase = 0.25f, mouthWidth = 1.15f, headPitchX = 6f, headNodAmp = 8f, headShakeAmp = 9f, cycleFreq = 2.2f, talkingPulse = 0.58f)
        ),
        expr(
            "expr_boat_drive_stand", "Boat Drive Stand", "river boatman rowing focused breeze",
            FacialExpressionProfile(browRaise = 0.1f, eyeSquint = 0.25f, eyeLookX = 0.15f, mouthSmile = 0.25f, headPitchX = 3f, headNodAmp = 4f, headRollAmp = 3.5f, chestReactAmp = 3f, cycleFreq = 0.9f)
        ),
        expr(
            "expr_carefree_face", "Carefree Face", "happy whistling relaxed chill cheerful",
            FacialExpressionProfile(browRaise = 0.4f, eyeSquint = 0.25f, mouthSmile = 0.85f, mouthWidth = 1.05f, headPitchX = -5f, headTiltZ = 7f, headRollAmp = 6f, headNodAmp = 4f, cycleFreq = 1.2f)
        ),
        expr(
            "expr_carrying_heavy_bori", "Carrying Heavy Bori", "strain weight sack farmer effort",
            FacialExpressionProfile(browTilt = -0.55f, browRaise = -0.4f, eyeSquint = 0.72f, mouthSmile = -0.55f, mouthOpenBase = 0.22f, mouthWidth = 1.18f, headPitchX = 16f, headTiltZ = -8f, headNodAmp = 4f, chestReactPitch = 12f, cycleFreq = 1.3f)
        ),
        expr(
            "expr_clapping", "Clapping", "joyful praise celebrate happy smile",
            FacialExpressionProfile(browRaise = 0.45f, eyeSquint = 0.35f, mouthSmile = 0.92f, mouthOpenBase = 0.24f, mouthWidth = 1.22f, headNodAmp = 7f, headRollAmp = 3f, cycleFreq = 2.2f)
        ),
        expr(
            "expr_cleaning_field", "Cleaning Field", "farm work kheti sweat determined",
            FacialExpressionProfile(browTilt = -0.3f, browRaise = -0.25f, eyeSquint = 0.35f, eyeLookY = -0.55f, mouthSmile = -0.15f, headPitchX = 18f, headNodAmp = 7f, chestReactPitch = 9f, cycleFreq = 1.5f)
        ),
        expr(
            "expr_combing_head", "Combing Head", "mirror grooming hair styling neat",
            FacialExpressionProfile(browRaise = 0.3f, eyeLookY = 0.2f, mouthSmile = 0.45f, headPitchX = -4f, headYawY = 8f, headTiltZ = -11f, headRollAmp = 4f, cycleFreq = 1.3f)
        ),
        expr(
            "expr_coughing", "Coughing", "sick cold throat wheeze ill",
            FacialExpressionProfile(browTilt = 0.65f, browRaise = -0.35f, eyeSquint = 0.82f, mouthSmile = -0.5f, mouthOpenBase = 0.35f, mouthWidth = 0.85f, headPitchX = 15f, headNodAmp = 14f, chestReactPitch = 10f, chestReactAmp = 8f, cycleFreq = 2.8f, talkingPulse = 0.55f)
        ),
        expr(
            "expr_door_open_slowly", "Door Open Slowly", "cautious peek curious creak suspense",
            FacialExpressionProfile(browRaise = 0.55f, eyeWide = 0.55f, eyeLookX = 0.45f, mouthSmile = -0.1f, mouthOpenBase = 0.14f, headPitchX = 4f, headYawY = 16f, headShakeAmp = 5f, cycleFreq = 0.65f)
        ),
        expr(
            "expr_drink_water_glass", "Drink Water From Glass", "sipping water gulp refresh thirst",
            FacialExpressionProfile(browRaise = 0.15f, eyeSquint = 0.22f, mouthSmile = 0.1f, mouthOpenBase = 0.22f, mouthWidth = 0.62f, headPitchX = -16f, headNodAmp = 9f, cycleFreq = 0.9f)
        ),
        expr(
            "expr_eating_burger", "Eating Burger", "bite chew snack yum fast food",
            FacialExpressionProfile(browRaise = 0.35f, eyeSquint = 0.3f, mouthSmile = 0.55f, mouthOpenBase = 0.34f, mouthWidth = 0.95f, headPitchX = 5f, headNodAmp = 8f, cycleFreq = 2.1f, talkingPulse = 0.52f)
        ),
        expr(
            "expr_fed_up", "Fed Up", "annoyed eye roll exhausted done sigh",
            FacialExpressionProfile(browTilt = -0.45f, browRaise = -0.5f, eyeSquint = 0.68f, eyeLookY = 0.55f, mouthSmile = -0.68f, mouthWidth = 0.88f, headPitchX = -3f, headTiltZ = -8f, headShakeAmp = 10f, cycleFreq = 0.75f)
        ),
        expr(
            "expr_gods_ashirwaad", "Gods Ashirwaad", "blessing serene divine calm peaceful spiritual",
            FacialExpressionProfile(browRaise = 0.25f, eyeSquint = 0.2f, mouthSmile = 0.68f, mouthWidth = 1.02f, headPitchX = 4f, headNodAmp = 3.5f, headRollAmp = 1.5f, cycleFreq = 0.65f)
        ),
        expr(
            "expr_hammering", "Hammering", "carpenter blacksmith strike focus effort",
            FacialExpressionProfile(browTilt = -0.45f, browRaise = -0.3f, eyeSquint = 0.4f, eyeLookY = -0.45f, mouthSmile = -0.25f, headPitchX = 14f, headNodAmp = 11f, chestReactPitch = 6f, cycleFreq = 2.0f)
        ),
        expr(
            "expr_hammer_nail", "Hammer Nail", "precise tap nail aim squint craft",
            FacialExpressionProfile(browTilt = -0.35f, browRaise = -0.2f, eyeSquint = 0.55f, eyeLookY = -0.5f, mouthSmile = -0.1f, mouthWidth = 0.82f, headPitchX = 16f, headTiltZ = 5f, headNodAmp = 8f, cycleFreq = 2.3f)
        ),
        expr(
            "expr_hand_on_forehead", "Hand On Forehead", "facepalm headache stress oh no tension",
            FacialExpressionProfile(browTilt = 0.7f, browRaise = -0.35f, eyeSquint = 0.78f, mouthSmile = -0.7f, mouthOpenBase = 0.12f, headPitchX = 16f, headShakeAmp = 9f, headTiltZ = -6f, cycleFreq = 0.9f)
        ),
        expr(
            "expr_hiding", "Hiding", "nervous stealth peek scared secret",
            FacialExpressionProfile(browTilt = 0.55f, browRaise = 0.6f, eyeWide = 0.7f, eyeLookX = -0.6f, mouthSmile = -0.35f, mouthWidth = 0.78f, headPitchX = 10f, headShakeAmp = 14f, cycleFreq = 1.1f)
        ),
        expr(
            "expr_hold_lantern_search", "Hold Lantern Search", "night dark horror laltain search peer",
            FacialExpressionProfile(browTilt = 0.25f, browRaise = 0.55f, eyeWide = 0.65f, eyeLookX = 0.35f, mouthSmile = -0.2f, mouthOpenBase = 0.14f, headPitchX = -2f, headShakeAmp = 24f, headNodAmp = 4f, cycleFreq = 0.8f)
        ),
        expr(
            "expr_hold_plate_eating", "Hold Plate Eating", "thali dinner chew enjoy tasty meal",
            FacialExpressionProfile(browRaise = 0.22f, eyeLookY = -0.45f, mouthSmile = 0.5f, mouthOpenBase = 0.22f, headPitchX = 12f, headNodAmp = 7f, cycleFreq = 1.8f, talkingPulse = 0.42f)
        ),
        expr(
            "expr_jogging", "Jogging", "running breath panting exercise focus",
            FacialExpressionProfile(browTilt = -0.2f, eyeSquint = 0.15f, mouthSmile = 0.05f, mouthOpenBase = 0.28f, mouthWidth = 0.95f, headPitchX = -4f, headNodAmp = 6f, chestReactAmp = 5f, cycleFreq = 2.4f)
        ),
        expr(
            "expr_jump_down", "Jump Down", "landing brace impact focus",
            FacialExpressionProfile(browTilt = -0.35f, eyeSquint = 0.45f, mouthSmile = -0.2f, mouthOpenBase = 0.2f, headPitchX = 14f, headNodAmp = 8f, cycleFreq = 1.5f)
        ),
        expr(
            "expr_jump_up", "Jump Up", "leap excited energetic upward",
            FacialExpressionProfile(browRaise = 0.7f, eyeWide = 0.55f, eyeLookY = 0.5f, mouthSmile = 0.65f, mouthOpenBase = 0.35f, headPitchX = -14f, headNodAmp = 7f, cycleFreq = 1.5f)
        ),
        expr(
            "expr_kick", "Kick", "strike action shout effort martial",
            FacialExpressionProfile(browTilt = -0.7f, browRaise = -0.3f, eyeSquint = 0.4f, mouthSmile = -0.45f, mouthOpenBase = 0.45f, mouthWidth = 1.1f, headPitchX = 5f, headYawY = -10f, headNodAmp = 6f, cycleFreq = 1.8f)
        ),
        expr(
            "expr_lipsing_with_hand", "Lipsing With Hand", "storytelling explaining dialogue express",
            FacialExpressionProfile(browRaise = 0.35f, mouthSmile = 0.45f, mouthOpenBase = 0.2f, headPitchX = 2f, headNodAmp = 6f, headShakeAmp = 8f, headTiltZ = 4f, cycleFreq = 1.6f, talkingPulse = 0.58f)
        ),
        expr(
            "expr_look_behind", "Look Behind", "over shoulder glance backwards alert",
            FacialExpressionProfile(browRaise = 0.45f, eyeWide = 0.4f, eyeLookX = 0.95f, mouthSmile = -0.1f, headYawY = 58f, headTiltZ = 5f, headShakeAmp = 6f, cycleFreq = 0.75f)
        ),
        expr(
            "expr_sitting_drinking_tea", "Sitting And Drinking Tea", "chai cup relax morning sip cozy",
            FacialExpressionProfile(browRaise = 0.2f, eyeSquint = 0.32f, mouthSmile = 0.52f, mouthOpenBase = 0.16f, mouthWidth = 0.68f, headPitchX = -6f, headNodAmp = 6f, headTiltZ = 3f, cycleFreq = 0.8f)
        ),
        expr(
            "expr_take_water_glass_drink", "Take Water Glass Drink", "pick glass drink gulp refresh",
            FacialExpressionProfile(browRaise = 0.1f, eyeLookY = -0.25f, mouthSmile = 0.15f, mouthOpenBase = 0.26f, mouthWidth = 0.65f, headPitchX = -10f, headNodAmp = 12f, cycleFreq = 0.85f)
        ),
        expr(
            "expr_talking_on_phone", "Talking On Phone", "call chat smile listen speak mobile",
            FacialExpressionProfile(browRaise = 0.28f, mouthSmile = 0.48f, mouthOpenBase = 0.18f, headTiltZ = 10f, headNodAmp = 6f, headShakeAmp = 5f, cycleFreq = 1.4f, talkingPulse = 0.5f)
        ),
        expr(
            "expr_walking_slowly", "Walking Slowly", "calm stroll peaceful reflective",
            FacialExpressionProfile(browRaise = 0.05f, eyeLookY = -0.15f, mouthSmile = 0.18f, headPitchX = 6f, headNodAmp = 3.5f, headRollAmp = 2f, cycleFreq = 0.75f)
        )
    )

    // =========================================================================
    // PHASE 4B — 16 DESI / STORYTELLING LEG PARTS
    // =========================================================================

    val desiLegParts: List<ModularPreset> = listOf(
        leg(
            "leg_angry", "Angry", "firm stomp tense wide stand mad",
            hipOffsetY = -0.04f, hipBobAmp = 0.025f, hipBobFreq = 2f, hipPitchX = 4f,
            lThigh = BoneMotionCurve(Vec3(-12f, -6f, -9f), Vec3(4f, 0f, 0f), 1.5f),
            lShin = BoneMotionCurve(Vec3(18f, 0f, 0f), Vec3(-4f, 0f, 0f), 1.5f, clampPositiveX = true),
            rThigh = BoneMotionCurve(Vec3(6f, 8f, 10f), Vec3(-4f, 0f, 0f), 1.5f),
            rShin = BoneMotionCurve(Vec3(10f, 0f, 0f), clampPositiveX = true),
            duration = 56
        ),
        leg(
            "leg_bail_gadi", "Bail Gadi", "bullock cart sitting village driver bounce",
            hipOffsetY = -0.34f, hipBobAmp = 0.045f, hipBobFreq = 2.5f, hipPitchX = 8f,
            lThigh = BoneMotionCurve(Vec3(-82f, -8f, -12f), Vec3(4f, 0f, 0f), 2.5f),
            lShin = BoneMotionCurve(Vec3(78f, 0f, 0f), Vec3(-4f, 0f, 0f), 2.5f, clampPositiveX = true),
            rThigh = BoneMotionCurve(Vec3(-82f, 8f, 12f), Vec3(4f, 0f, 0f), 2.5f),
            rShin = BoneMotionCurve(Vec3(78f, 0f, 0f), Vec3(-4f, 0f, 0f), 2.5f, clampPositiveX = true),
            duration = 48
        ),
        leg(
            "leg_boat_drive_stand", "Boat Drive Stand", "boatman balance river deck sway",
            hipOffsetY = -0.07f, hipBobAmp = 0.03f, hipBobFreq = 1f, hipSwayX = 0.07f, hipTiltZ = 5f,
            lThigh = BoneMotionCurve(Vec3(-16f, -6f, -12f), Vec3(6f, 0f, 0f), 1f),
            lShin = BoneMotionCurve(Vec3(26f, 0f, 0f), Vec3(-6f, 0f, 0f), 1f, clampPositiveX = true),
            rThigh = BoneMotionCurve(Vec3(8f, 8f, 12f), Vec3(-6f, 0f, 0f), 1f),
            rShin = BoneMotionCurve(Vec3(18f, 0f, 0f), Vec3(6f, 0f, 0f), 1f, clampPositiveX = true),
            duration = 64
        ),
        leg(
            "leg_bye_bye", "Bye Bye", "friendly sway goodbye wave stand",
            hipBobAmp = 0.02f, hipBobFreq = 1f, hipSwayX = 0.04f, hipTiltZ = 4f,
            lThigh = BoneMotionCurve(Vec3(-4f, -4f, -5f), Vec3(4f, 0f, 0f), 1f),
            lShin = BoneMotionCurve(Vec3(8f, 0f, 0f), clampPositiveX = true),
            rThigh = BoneMotionCurve(Vec3(-10f, 5f, 6f), Vec3(-5f, 0f, 0f), 1f),
            rShin = BoneMotionCurve(Vec3(18f, 0f, 0f), Vec3(6f, 0f, 0f), 1f, clampPositiveX = true),
            duration = 56
        ),
        leg(
            "leg_carefree", "Carefree", "bouncy happy step relaxed stroll",
            hipBobAmp = 0.06f, hipBobFreq = 2f, hipSwayX = 0.05f, hipTiltZ = 5f,
            lThigh = BoneMotionCurve(Vec3(-8f, -4f, -5f), Vec3(22f, 0f, 0f), 1f),
            lShin = BoneMotionCurve(Vec3(20f, 0f, 0f), Vec3(24f, 0f, 0f), 1f, -80f, clampPositiveX = true),
            rThigh = BoneMotionCurve(Vec3(-8f, 4f, 5f), Vec3(-22f, 0f, 0f), 1f),
            rShin = BoneMotionCurve(Vec3(20f, 0f, 0f), Vec3(24f, 0f, 0f), 1f, 80f, clampPositiveX = true),
            duration = 52
        ),
        leg(
            "leg_carrying_heavy_bori", "Carrying Heavy Bori", "heavy load slow trudge farmer sack",
            hipOffsetY = -0.11f, hipBobAmp = 0.035f, hipBobFreq = 2f, hipPitchX = 12f, hipSwayX = 0.05f,
            lThigh = BoneMotionCurve(Vec3(-24f, 0f, -7f), Vec3(22f, 0f, 0f), 0.7f),
            lShin = BoneMotionCurve(Vec3(38f, 0f, 0f), Vec3(22f, 0f, 0f), 0.7f, -90f, clampPositiveX = true),
            rThigh = BoneMotionCurve(Vec3(-24f, 0f, 7f), Vec3(-22f, 0f, 0f), 0.7f),
            rShin = BoneMotionCurve(Vec3(38f, 0f, 0f), Vec3(22f, 0f, 0f), 0.7f, 90f, clampPositiveX = true),
            duration = 64
        ),
        leg(
            "leg_car_drive", "Car Drive", "driving seat pedals steering vehicle",
            hipOffsetY = -0.38f, hipBobAmp = 0.012f, hipBobFreq = 2f, hipPitchX = -8f,
            lThigh = BoneMotionCurve(Vec3(-72f, 0f, -8f)),
            lShin = BoneMotionCurve(Vec3(52f, 0f, 0f), clampPositiveX = true),
            rThigh = BoneMotionCurve(Vec3(-68f, 0f, 8f), Vec3(5f, 0f, 0f), 1.5f),
            rShin = BoneMotionCurve(Vec3(46f, 0f, 0f), Vec3(8f, 0f, 0f), 1.5f, clampPositiveX = true),
            duration = 64
        ),
        leg(
            "leg_cleaning_field", "Cleaning Field", "farmer squat bend harvest kheti",
            hipOffsetY = -0.18f, hipBobAmp = 0.05f, hipBobFreq = 1.5f, hipPitchX = 14f,
            lThigh = BoneMotionCurve(Vec3(-38f, -8f, -11f), Vec3(10f, 0f, 0f), 1.5f),
            lShin = BoneMotionCurve(Vec3(54f, 0f, 0f), Vec3(-10f, 0f, 0f), 1.5f, clampPositiveX = true),
            rThigh = BoneMotionCurve(Vec3(-26f, 8f, 11f), Vec3(-8f, 0f, 0f), 1.5f),
            rShin = BoneMotionCurve(Vec3(42f, 0f, 0f), Vec3(8f, 0f, 0f), 1.5f, clampPositiveX = true),
            duration = 56
        ),
        leg(
            "leg_cutting_tree", "Cutting Tree", "woodcutter axe planted wide stance",
            hipOffsetY = -0.10f, hipBobAmp = 0.03f, hipBobFreq = 1.5f, hipYawY = 14f,
            lThigh = BoneMotionCurve(Vec3(-24f, -12f, -15f), Vec3(6f, 0f, 0f), 1.5f),
            lShin = BoneMotionCurve(Vec3(34f, 0f, 0f), Vec3(-6f, 0f, 0f), 1.5f, clampPositiveX = true),
            rThigh = BoneMotionCurve(Vec3(12f, 10f, 14f), Vec3(-6f, 0f, 0f), 1.5f),
            rShin = BoneMotionCurve(Vec3(22f, 0f, 0f), Vec3(6f, 0f, 0f), 1.5f, clampPositiveX = true),
            duration = 48
        ),
        leg(
            "leg_door_open_slowly", "Door Open Slowly", "cautious step creep forward suspense",
            hipOffsetY = -0.05f, hipBobAmp = 0.015f, hipBobFreq = 1f, hipPitchX = 5f,
            lThigh = BoneMotionCurve(Vec3(-16f, 0f, -4f), Vec3(10f, 0f, 0f), 0.7f),
            lShin = BoneMotionCurve(Vec3(22f, 0f, 0f), Vec3(8f, 0f, 0f), 0.7f, clampPositiveX = true),
            rThigh = BoneMotionCurve(Vec3(10f, 0f, 4f), Vec3(-8f, 0f, 0f), 0.7f),
            rShin = BoneMotionCurve(Vec3(16f, 0f, 0f), clampPositiveX = true),
            duration = 68
        ),
        leg(
            "leg_gods_ashirwaad", "Gods Ashirwaad", "poised divine standing serene still",
            hipBobAmp = 0.01f, hipBobFreq = 0.6f,
            lThigh = BoneMotionCurve(Vec3(-2f, -4f, -4f)),
            lShin = BoneMotionCurve(Vec3(4f, 0f, 0f), clampPositiveX = true),
            rThigh = BoneMotionCurve(Vec3(-2f, 4f, 4f)),
            rShin = BoneMotionCurve(Vec3(4f, 0f, 0f), clampPositiveX = true),
            duration = 72
        ),
        leg(
            "leg_hiding", "Hiding", "crouched cover duck stealth hide",
            hipOffsetY = -0.28f, hipBobAmp = 0.02f, hipBobFreq = 1f, hipPitchX = 14f,
            lThigh = BoneMotionCurve(Vec3(-56f, -6f, -9f), Vec3(4f, 0f, 0f), 1f),
            lShin = BoneMotionCurve(Vec3(78f, 0f, 0f), Vec3(-4f, 0f, 0f), 1f, clampPositiveX = true),
            rThigh = BoneMotionCurve(Vec3(-52f, 6f, 9f), Vec3(-4f, 0f, 0f), 1f),
            rShin = BoneMotionCurve(Vec3(74f, 0f, 0f), Vec3(4f, 0f, 0f), 1f, clampPositiveX = true),
            duration = 64
        ),
        leg(
            "leg_hold_lantern_search", "Hold Lantern Search", "night search slow careful step",
            hipOffsetY = -0.06f, hipBobAmp = 0.03f, hipBobFreq = 2f, hipPitchX = 6f,
            lThigh = BoneMotionCurve(Vec3(-14f, 0f, -5f), Vec3(18f, 0f, 0f), 0.75f),
            lShin = BoneMotionCurve(Vec3(22f, 0f, 0f), Vec3(18f, 0f, 0f), 0.75f, -90f, clampPositiveX = true),
            rThigh = BoneMotionCurve(Vec3(-14f, 0f, 5f), Vec3(-18f, 0f, 0f), 0.75f),
            rShin = BoneMotionCurve(Vec3(22f, 0f, 0f), Vec3(18f, 0f, 0f), 0.75f, 90f, clampPositiveX = true),
            duration = 64
        ),
        leg(
            "leg_leaning_wall_phone", "Leaning On Wall Using Phone", "cool street chill crossed leg mobile",
            hipOffsetY = -0.07f, hipBobAmp = 0.008f, hipBobFreq = 0.6f, hipPitchX = -7f, hipTiltZ = 5f,
            lThigh = BoneMotionCurve(Vec3(-14f, -4f, -4f)),
            lShin = BoneMotionCurve(Vec3(16f, 0f, 0f), clampPositiveX = true),
            rThigh = BoneMotionCurve(Vec3(-62f, 18f, 14f), Vec3(2f, 0f, 0f), 0.6f),
            rShin = BoneMotionCurve(Vec3(96f, 0f, -12f), clampPositiveX = true),
            duration = 72
        ),
        leg(
            "leg_listener", "Listener", "attentive stand polite weight shift",
            hipBobAmp = 0.012f, hipBobFreq = 0.8f, hipSwayX = 0.025f,
            lThigh = BoneMotionCurve(Vec3(-5f, -3f, -4f), Vec3(2f, 0f, 0f), 0.8f),
            lShin = BoneMotionCurve(Vec3(8f, 0f, 0f), clampPositiveX = true),
            rThigh = BoneMotionCurve(Vec3(-3f, 3f, 4f), Vec3(-2f, 0f, 0f), 0.8f),
            rShin = BoneMotionCurve(Vec3(6f, 0f, 0f), clampPositiveX = true),
            duration = 72
        ),
        leg(
            "leg_salute_2", "Salute 2", "attention parade rigid military stand",
            hipBobAmp = 0.004f, hipBobFreq = 0.5f,
            lThigh = BoneMotionCurve(Vec3(0f, 0f, -2f)),
            lShin = BoneMotionCurve(Vec3(2f, 0f, 0f), clampPositiveX = true),
            rThigh = BoneMotionCurve(Vec3(0f, 0f, 2f)),
            rShin = BoneMotionCurve(Vec3(2f, 0f, 0f), clampPositiveX = true),
            duration = 72
        )
    )
}
