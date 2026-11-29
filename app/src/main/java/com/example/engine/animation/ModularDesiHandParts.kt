package com.example.engine.animation

import com.example.engine.animation.ModularPresetCatalog.hand
import com.example.engine.model.Vec3

/**
 * Phase 4B Desi / Village / Storytelling Expansion Pack:
 * 68 distinct everyday Indian storytelling Hand Part presets.
 */
internal object ModularDesiHandParts {

    val desiHandParts: List<ModularPreset> = listOf(
        hand(
            "hand_angry", "Angry", "fists clenched tense mad rage",
            spine = BoneMotionCurve(Vec3(6f, 0f, 0f), Vec3(3f, 5f, 0f), 2f),
            lArm = BoneMotionCurve(Vec3(-28f, 0f, -22f), Vec3(-12f, 0f, -5f), 2f),
            lFore = BoneMotionCurve(Vec3(-48f, 0f, 10f), Vec3(-10f, 0f, 0f), 2f),
            rArm = BoneMotionCurve(Vec3(-28f, 0f, 22f), Vec3(-12f, 0f, 5f), 2f),
            rFore = BoneMotionCurve(Vec3(-48f, 0f, -10f), Vec3(-10f, 0f, 0f), 2f)
        ),
        hand(
            "hand_angry_r", "Angry R", "point scold finger wag right hand mad",
            spine = BoneMotionCurve(Vec3(7f, -8f, 0f), Vec3(3f, 6f, 0f), 2.2f),
            lArm = BoneMotionCurve(Vec3(-14f, 0f, -26f)),
            lFore = BoneMotionCurve(Vec3(-28f, 0f, 38f)),
            rArm = BoneMotionCurve(Vec3(-84f, -8f, 12f), Vec3(-16f, 0f, 6f), 2.2f),
            rFore = BoneMotionCurve(Vec3(-24f, 0f, -6f), Vec3(-22f, 0f, 0f), 2.2f)
        ),
        hand(
            "hand_bail_gadi", "Bail Gadi", "bullock cart reins village driver",
            spine = BoneMotionCurve(Vec3(12f, 0f, 0f), Vec3(4f, 0f, 0f), 2f),
            lArm = BoneMotionCurve(Vec3(-58f, 8f, -10f), Vec3(-10f, 0f, 0f), 2f),
            lFore = BoneMotionCurve(Vec3(-42f, 0f, 12f), Vec3(-12f, 0f, 0f), 2f),
            rArm = BoneMotionCurve(Vec3(-64f, -8f, 12f), Vec3(-18f, 0f, 0f), 2f, 30f),
            rFore = BoneMotionCurve(Vec3(-46f, 0f, -12f), Vec3(-18f, 0f, 0f), 2f, 30f)
        ),
        hand(
            "hand_boat_drive_stand", "Boat Drive Stand", "oar paddle river boatman rowing",
            spine = BoneMotionCurve(Vec3(10f, 12f, 0f), Vec3(8f, 16f, 0f), 1f),
            lArm = BoneMotionCurve(Vec3(-64f, 14f, -8f), Vec3(-24f, 12f, 0f), 1f),
            lFore = BoneMotionCurve(Vec3(-46f, 0f, 16f), Vec3(-16f, 0f, 0f), 1f),
            rArm = BoneMotionCurve(Vec3(-46f, -12f, 14f), Vec3(-28f, 12f, 0f), 1f, 30f),
            rFore = BoneMotionCurve(Vec3(-58f, 0f, -14f), Vec3(-18f, 0f, 0f), 1f, 30f)
        ),
        hand(
            "hand_bored", "Bored", "slumped heavy arms idle tired",
            spine = BoneMotionCurve(Vec3(6f, 0f, -3f), Vec3(2f, 0f, 2f), 0.6f),
            lArm = BoneMotionCurve(Vec3(-6f, 0f, -18f), Vec3(2f, 0f, -2f), 0.6f),
            lFore = BoneMotionCurve(Vec3(-26f, 0f, 36f)),
            rArm = BoneMotionCurve(Vec3(-6f, 0f, 18f), Vec3(2f, 0f, 2f), 0.6f),
            rFore = BoneMotionCurve(Vec3(-26f, 0f, -36f))
        ),
        hand(
            "hand_carefree", "Carefree", "relaxed joyful swinging casual",
            spine = BoneMotionCurve(Vec3(-3f, 0f, 0f), Vec3(2f, 8f, 3f), 1.2f),
            lArm = BoneMotionCurve(Vec3(-16f, 0f, -34f), Vec3(-12f, 0f, -8f), 1.2f),
            lFore = BoneMotionCurve(Vec3(-42f, 0f, 44f), Vec3(-8f, 0f, 8f), 1.2f),
            rArm = BoneMotionCurve(Vec3(-16f, 0f, 34f), Vec3(12f, 0f, 8f), 1.2f),
            rFore = BoneMotionCurve(Vec3(-42f, 0f, -44f), Vec3(8f, 0f, -8f), 1.2f)
        ),
        hand(
            "hand_carrying_baby", "Carrying Baby", "cradle child infant rock gentle mother",
            spine = BoneMotionCurve(Vec3(-4f, 0f, 0f), Vec3(0f, 6f, 5f), 1f),
            lArm = BoneMotionCurve(Vec3(-42f, 18f, -10f), Vec3(-4f, 4f, 0f), 1f),
            lFore = BoneMotionCurve(Vec3(-88f, 0f, 34f), Vec3(0f, 0f, 6f), 1f),
            rArm = BoneMotionCurve(Vec3(-36f, -20f, 8f), Vec3(-4f, -4f, 0f), 1f),
            rFore = BoneMotionCurve(Vec3(-92f, 0f, -38f), Vec3(0f, 0f, -6f), 1f)
        ),
        hand(
            "hand_carrying_bori", "Carrying Bori", "sack shoulder farmer grain bag",
            spine = BoneMotionCurve(Vec3(8f, 6f, -6f), Vec3(3f, 0f, 2f), 1f),
            lArm = BoneMotionCurve(Vec3(-14f, 0f, -10f), Vec3(-10f, 0f, 0f), 1f),
            lFore = BoneMotionCurve(Vec3(-26f, 0f, 0f)),
            rArm = BoneMotionCurve(Vec3(-118f, -14f, 24f), Vec3(-4f, 0f, 2f), 1f),
            rFore = BoneMotionCurve(Vec3(-112f, 0f, -20f))
        ),
        hand(
            "hand_carrying_heavy_bori", "Carrying Heavy Bori", "heavy sack both hands back strain",
            spine = BoneMotionCurve(Vec3(18f, 0f, 0f), Vec3(4f, 4f, 3f), 1.2f),
            lArm = BoneMotionCurve(Vec3(-126f, 16f, -22f), Vec3(-5f, 0f, 0f), 1.2f),
            lFore = BoneMotionCurve(Vec3(-118f, 0f, 24f)),
            rArm = BoneMotionCurve(Vec3(-126f, -16f, 22f), Vec3(-5f, 0f, 0f), 1.2f),
            rFore = BoneMotionCurve(Vec3(-118f, 0f, -24f))
        ),
        hand(
            "hand_carrying_water_matka", "Carrying Water Matka", "pot head village water ghada",
            spine = BoneMotionCurve(Vec3(-2f, 0f, 0f), Vec3(1f, 3f, 2f), 1f),
            lArm = BoneMotionCurve(Vec3(-16f, 0f, -22f), Vec3(6f, 0f, 0f), 1f),
            lFore = BoneMotionCurve(Vec3(-48f, 0f, 38f)),
            rArm = BoneMotionCurve(Vec3(-136f, -12f, 34f), Vec3(-3f, 0f, 2f), 1f),
            rFore = BoneMotionCurve(Vec3(-98f, 0f, -34f))
        ),
        hand(
            "hand_carrying_water_matka_2", "Carrying Water Matka 2", "waist pot village water ghada two",
            spine = BoneMotionCurve(Vec3(0f, 0f, -7f), Vec3(1f, 3f, 2f), 1f),
            lArm = BoneMotionCurve(Vec3(-26f, 12f, -38f), Vec3(-3f, 0f, 0f), 1f),
            lFore = BoneMotionCurve(Vec3(-76f, 0f, 48f)),
            rArm = BoneMotionCurve(Vec3(-138f, -10f, 36f), Vec3(-3f, 0f, 2f), 1f),
            rFore = BoneMotionCurve(Vec3(-102f, 0f, -32f))
        ),
        hand(
            "hand_car_drive", "Car Drive", "steering wheel driving auto vehicle",
            spine = BoneMotionCurve(Vec3(4f, 0f, 0f), Vec3(1f, 4f, 2f), 1.2f),
            lArm = BoneMotionCurve(Vec3(-68f, 10f, -12f), Vec3(6f, 0f, -6f), 1.2f),
            lFore = BoneMotionCurve(Vec3(-44f, 0f, 14f), Vec3(-6f, 0f, 0f), 1.2f),
            rArm = BoneMotionCurve(Vec3(-68f, -10f, 12f), Vec3(-6f, 0f, -6f), 1.2f),
            rFore = BoneMotionCurve(Vec3(-44f, 0f, -14f), Vec3(6f, 0f, 0f), 1.2f)
        ),
        hand(
            "hand_cleaning_field", "Cleaning Field", "hoe sweep farm kheti broom work",
            spine = BoneMotionCurve(Vec3(18f, 0f, 0f), Vec3(8f, 14f, 0f), 1.5f),
            lArm = BoneMotionCurve(Vec3(-56f, 14f, -10f), Vec3(-24f, 12f, 0f), 1.5f),
            lFore = BoneMotionCurve(Vec3(-42f, 0f, 16f), Vec3(-14f, 0f, 0f), 1.5f),
            rArm = BoneMotionCurve(Vec3(-66f, -16f, 10f), Vec3(-28f, 12f, 0f), 1.5f),
            rFore = BoneMotionCurve(Vec3(-48f, 0f, -16f), Vec3(-16f, 0f, 0f), 1.5f)
        ),
        hand(
            "hand_combing_head", "Combing Head", "brush hair groom style mirror",
            spine = BoneMotionCurve(Vec3(-2f, 4f, -3f)),
            lArm = BoneMotionCurve(Vec3(-44f, 12f, -16f)),
            lFore = BoneMotionCurve(Vec3(-76f, 0f, 20f)),
            rArm = BoneMotionCurve(Vec3(-124f, -12f, 34f), Vec3(14f, 0f, 12f), 2f),
            rFore = BoneMotionCurve(Vec3(-112f, 0f, -24f), Vec3(18f, 0f, -10f), 2f)
        ),
        hand(
            "hand_cooking", "Cooking", "stir kadhai pan kitchen chef desi",
            spine = BoneMotionCurve(Vec3(10f, 0f, 0f), Vec3(3f, 5f, 0f), 1.6f),
            lArm = BoneMotionCurve(Vec3(-48f, 12f, -12f), Vec3(-4f, 0f, 0f), 1.6f),
            lFore = BoneMotionCurve(Vec3(-64f, 0f, 16f)),
            rArm = BoneMotionCurve(Vec3(-56f, -14f, 14f), Vec3(-12f, -10f, 10f), 1.6f),
            rFore = BoneMotionCurve(Vec3(-68f, 0f, -16f), Vec3(-14f, 0f, -12f), 1.6f, 90f)
        ),
        hand(
            "hand_coughing_l", "Coughing L", "sick cover mouth left hand cough",
            spine = BoneMotionCurve(Vec3(10f, 0f, 0f), Vec3(8f, 0f, 0f), 2.5f),
            lArm = BoneMotionCurve(Vec3(-86f, 24f, -10f), Vec3(-8f, 0f, 0f), 2.5f),
            lFore = BoneMotionCurve(Vec3(-116f, 0f, 24f), Vec3(-6f, 0f, 0f), 2.5f),
            rArm = BoneMotionCurve(Vec3(-14f, 0f, 12f), Vec3(6f, 0f, 0f), 2.5f),
            rFore = BoneMotionCurve(Vec3(-28f, 0f, 0f))
        ),
        hand(
            "hand_coughing_r", "Coughing R", "sick cover mouth right hand cough",
            spine = BoneMotionCurve(Vec3(10f, 0f, 0f), Vec3(8f, 0f, 0f), 2.5f),
            lArm = BoneMotionCurve(Vec3(-14f, 0f, -12f), Vec3(6f, 0f, 0f), 2.5f),
            lFore = BoneMotionCurve(Vec3(-28f, 0f, 0f)),
            rArm = BoneMotionCurve(Vec3(-86f, -24f, 10f), Vec3(-8f, 0f, 0f), 2.5f),
            rFore = BoneMotionCurve(Vec3(-116f, 0f, -24f), Vec3(-6f, 0f, 0f), 2.5f)
        ),
        hand(
            "hand_cutting_tree", "Cutting Tree", "axe woodcutter chop swing forest",
            spine = BoneMotionCurve(Vec3(12f, 16f, 0f), Vec3(14f, -34f, 0f), 1.4f),
            lArm = BoneMotionCurve(Vec3(-76f, 20f, -12f), Vec3(-42f, 16f, 0f), 1.4f),
            lFore = BoneMotionCurve(Vec3(-52f, 0f, 22f), Vec3(24f, 0f, 0f), 1.4f),
            rArm = BoneMotionCurve(Vec3(-84f, -18f, 14f), Vec3(-46f, 16f, 0f), 1.4f),
            rFore = BoneMotionCurve(Vec3(-58f, 0f, -22f), Vec3(24f, 0f, 0f), 1.4f)
        ),
        hand(
            "hand_door_open_slowly", "Door Open Slowly", "push pull handle creak enter room",
            spine = BoneMotionCurve(Vec3(6f, 8f, 0f), Vec3(3f, -8f, 0f), 0.7f),
            lArm = BoneMotionCurve(Vec3(-12f, 0f, -10f)),
            lFore = BoneMotionCurve(Vec3(-24f, 0f, 0f)),
            rArm = BoneMotionCurve(Vec3(-68f, -10f, 8f), Vec3(-16f, -18f, 6f), 0.7f),
            rFore = BoneMotionCurve(Vec3(-32f, 0f, -8f), Vec3(-22f, 0f, 0f), 0.7f)
        ),
        hand(
            "hand_doubt_l", "Doubt L", "chin scratch left think confused hmm",
            spine = BoneMotionCurve(Vec3(2f, -4f, 3f), Vec3(1.5f, 0f, 1.5f), 0.9f),
            lArm = BoneMotionCurve(Vec3(-78f, 22f, -14f), Vec3(-4f, 0f, 2f), 0.9f),
            lFore = BoneMotionCurve(Vec3(-122f, 0f, 26f), Vec3(-4f, 0f, 0f), 0.9f),
            rArm = BoneMotionCurve(Vec3(-14f, 0f, 14f)),
            rFore = BoneMotionCurve(Vec3(-34f, 0f, -16f))
        ),
        hand(
            "hand_doubt_r", "Doubt R", "chin scratch right think confused hmm",
            spine = BoneMotionCurve(Vec3(2f, 4f, -3f), Vec3(1.5f, 0f, -1.5f), 0.9f),
            lArm = BoneMotionCurve(Vec3(-14f, 0f, -14f)),
            lFore = BoneMotionCurve(Vec3(-34f, 0f, 16f)),
            rArm = BoneMotionCurve(Vec3(-78f, -22f, 14f), Vec3(-4f, 0f, -2f), 0.9f),
            rFore = BoneMotionCurve(Vec3(-122f, 0f, -26f), Vec3(-4f, 0f, 0f), 0.9f)
        ),
        hand(
            "hand_driving_bus", "Driving Bus", "big steering wheel truck bus driver",
            spine = BoneMotionCurve(Vec3(6f, 0f, 0f), Vec3(2f, 6f, 2f), 1.3f),
            lArm = BoneMotionCurve(Vec3(-64f, 6f, -22f), Vec3(16f, 0f, -8f), 1.3f),
            lFore = BoneMotionCurve(Vec3(-54f, 0f, 18f), Vec3(-12f, 0f, 0f), 1.3f),
            rArm = BoneMotionCurve(Vec3(-64f, -6f, 22f), Vec3(-16f, 0f, -8f), 1.3f),
            rFore = BoneMotionCurve(Vec3(-54f, 0f, -18f), Vec3(12f, 0f, 0f), 1.3f)
        ),
        hand(
            "hand_eating_burger", "Eating Burger", "two hands snack sandwich bite food",
            spine = BoneMotionCurve(Vec3(5f, 0f, 0f), Vec3(3f, 0f, 0f), 1.4f),
            lArm = BoneMotionCurve(Vec3(-68f, 22f, -8f), Vec3(-14f, 0f, 0f), 1.4f),
            lFore = BoneMotionCurve(Vec3(-98f, 0f, 26f), Vec3(-14f, 0f, 0f), 1.4f),
            rArm = BoneMotionCurve(Vec3(-68f, -22f, 8f), Vec3(-14f, 0f, 0f), 1.4f),
            rFore = BoneMotionCurve(Vec3(-98f, 0f, -26f), Vec3(-14f, 0f, 0f), 1.4f)
        ),
        hand(
            "hand_fear", "Fear", "scared defensive hands raised tremble horror",
            spine = BoneMotionCurve(Vec3(-6f, 0f, 0f), Vec3(2f, 4f, 2f), 3.2f),
            lArm = BoneMotionCurve(Vec3(-76f, 12f, -18f), Vec3(-6f, 0f, -4f), 3.2f),
            lFore = BoneMotionCurve(Vec3(-84f, 0f, 14f), Vec3(-8f, 0f, 0f), 3.2f),
            rArm = BoneMotionCurve(Vec3(-76f, -12f, 18f), Vec3(-6f, 0f, 4f), 3.2f),
            rFore = BoneMotionCurve(Vec3(-84f, 0f, -14f), Vec3(-8f, 0f, 0f), 3.2f)
        ),
        hand(
            "hand_fed_up", "Fed Up", "exasperated shrug palms up annoyed done",
            spine = BoneMotionCurve(Vec3(-4f, 0f, 0f), Vec3(3f, 5f, 0f), 1f),
            lArm = BoneMotionCurve(Vec3(-38f, -12f, -34f), Vec3(-14f, 0f, -10f), 1f),
            lFore = BoneMotionCurve(Vec3(-58f, 0f, -12f), Vec3(-10f, 0f, 0f), 1f),
            rArm = BoneMotionCurve(Vec3(-38f, 12f, 34f), Vec3(-14f, 0f, 10f), 1f),
            rFore = BoneMotionCurve(Vec3(-58f, 0f, 12f), Vec3(-10f, 0f, 0f), 1f)
        ),
        hand(
            "hand_gaay_bhens_charana", "Gaay Bhens Charana", "herding cattle stick village shepherd",
            spine = BoneMotionCurve(Vec3(4f, 4f, 0f), Vec3(2f, 6f, 0f), 1.1f),
            lArm = BoneMotionCurve(Vec3(-16f, 0f, -24f), Vec3(4f, 0f, 0f), 1.1f),
            lFore = BoneMotionCurve(Vec3(-42f, 0f, 42f)),
            rArm = BoneMotionCurve(Vec3(-56f, -8f, 16f), Vec3(-22f, 0f, 8f), 1.1f),
            rFore = BoneMotionCurve(Vec3(-44f, 0f, -10f), Vec3(-18f, 0f, 0f), 1.1f)
        ),
        hand(
            "hand_gods_ashirwaad", "Gods Ashirwaad", "blessing two hands divine deity bhagwan",
            spine = BoneMotionCurve(Vec3(-3f, 0f, 0f), Vec3(1.5f, 0f, 0f), 0.7f),
            lArm = BoneMotionCurve(Vec3(-58f, 8f, -18f), Vec3(-6f, 0f, -2f), 0.7f),
            lFore = BoneMotionCurve(Vec3(-76f, 0f, 10f), Vec3(-4f, 0f, 0f), 0.7f),
            rArm = BoneMotionCurve(Vec3(-78f, -10f, 20f), Vec3(-8f, 0f, 2f), 0.7f),
            rFore = BoneMotionCurve(Vec3(-82f, 0f, -10f), Vec3(-6f, 0f, 0f), 0.7f)
        ),
        hand(
            "hand_gods_ashirwaad_r", "Gods Ashirwaad R", "right hand blessing abhaya mudra divine",
            spine = BoneMotionCurve(Vec3(-3f, 0f, 0f), Vec3(1.5f, 0f, 0f), 0.7f),
            lArm = BoneMotionCurve(Vec3(-14f, 0f, -10f)),
            lFore = BoneMotionCurve(Vec3(-28f, 0f, 10f)),
            rArm = BoneMotionCurve(Vec3(-84f, -10f, 22f), Vec3(-8f, 0f, 2f), 0.7f),
            rFore = BoneMotionCurve(Vec3(-84f, 0f, -8f), Vec3(-6f, 0f, 0f), 0.7f)
        ),
        hand(
            "hand_gun_fire", "Gun Fire", "aim shoot pistol police action recoil",
            spine = BoneMotionCurve(Vec3(4f, -14f, 0f), Vec3(-4f, 0f, 0f), 2.5f),
            lArm = BoneMotionCurve(Vec3(-88f, 22f, -6f), Vec3(-12f, 0f, 0f), 2.5f),
            lFore = BoneMotionCurve(Vec3(-28f, 0f, 24f), Vec3(-6f, 0f, 0f), 2.5f),
            rArm = BoneMotionCurve(Vec3(-90f, -14f, 8f), Vec3(-14f, 0f, 0f), 2.5f),
            rFore = BoneMotionCurve(Vec3(-14f, 0f, -12f), Vec3(-8f, 0f, 0f), 2.5f)
        ),
        hand(
            "hand_hal_chalana_bail", "Hal Chalana With Bail", "plowing farm plough kisan ox village",
            spine = BoneMotionCurve(Vec3(16f, 0f, 0f), Vec3(5f, 6f, 0f), 1.4f),
            lArm = BoneMotionCurve(Vec3(-52f, 8f, -14f), Vec3(-12f, 0f, 0f), 1.4f),
            lFore = BoneMotionCurve(Vec3(-38f, 0f, 10f), Vec3(-8f, 0f, 0f), 1.4f),
            rArm = BoneMotionCurve(Vec3(-62f, -8f, 14f), Vec3(-18f, 0f, 0f), 1.4f, 60f),
            rFore = BoneMotionCurve(Vec3(-44f, 0f, -10f), Vec3(-14f, 0f, 0f), 1.4f, 60f)
        ),
        hand(
            "hand_hammering", "Hammering", "swing hammer heavy blacksmith carpenter",
            spine = BoneMotionCurve(Vec3(10f, 6f, 0f), Vec3(10f, -10f, 0f), 2f),
            lArm = BoneMotionCurve(Vec3(-44f, 12f, -10f)),
            lFore = BoneMotionCurve(Vec3(-58f, 0f, 16f)),
            rArm = BoneMotionCurve(Vec3(-92f, -10f, 18f), Vec3(-42f, 0f, 0f), 2f),
            rFore = BoneMotionCurve(Vec3(-62f, 0f, -12f), Vec3(-34f, 0f, 0f), 2f, 35f)
        ),
        hand(
            "hand_hammer_nail", "Hammer Nail", "tap nail wall carpenter craft",
            spine = BoneMotionCurve(Vec3(8f, 4f, 0f), Vec3(4f, 0f, 0f), 2.4f),
            lArm = BoneMotionCurve(Vec3(-64f, 18f, -8f)),
            lFore = BoneMotionCurve(Vec3(-58f, 0f, 22f)),
            rArm = BoneMotionCurve(Vec3(-76f, -14f, 16f), Vec3(-22f, 0f, 0f), 2.4f),
            rFore = BoneMotionCurve(Vec3(-74f, 0f, -16f), Vec3(-28f, 0f, 0f), 2.4f, 25f)
        ),
        hand(
            "hand_hands_covering_face", "Hands Covering Face", "crying shy horror hide eyes sob",
            spine = BoneMotionCurve(Vec3(10f, 0f, 0f), Vec3(4f, 0f, 3f), 1.4f),
            lArm = BoneMotionCurve(Vec3(-104f, 24f, -14f), Vec3(-4f, 0f, 0f), 1.4f),
            lFore = BoneMotionCurve(Vec3(-124f, 0f, 26f)),
            rArm = BoneMotionCurve(Vec3(-104f, -24f, 14f), Vec3(-4f, 0f, 0f), 1.4f),
            rFore = BoneMotionCurve(Vec3(-124f, 0f, -26f))
        ),
        hand(
            "hand_hand_on_forehead", "Hand On Forehead", "facepalm stress headache worried tension",
            spine = BoneMotionCurve(Vec3(8f, 0f, -3f), Vec3(3f, 0f, 2f), 0.9f),
            lArm = BoneMotionCurve(Vec3(-10f, 0f, -10f)),
            lFore = BoneMotionCurve(Vec3(-22f, 0f, 0f)),
            rArm = BoneMotionCurve(Vec3(-114f, -20f, 18f), Vec3(-4f, 0f, 0f), 0.9f),
            rFore = BoneMotionCurve(Vec3(-126f, 0f, -22f))
        ),
        hand(
            "hand_hiding", "Hiding", "cover duck compact guard stealth",
            spine = BoneMotionCurve(Vec3(16f, 0f, 0f), Vec3(3f, 4f, 0f), 1.1f),
            lArm = BoneMotionCurve(Vec3(-62f, 18f, -8f), Vec3(-4f, 0f, 0f), 1.1f),
            lFore = BoneMotionCurve(Vec3(-98f, 0f, 28f)),
            rArm = BoneMotionCurve(Vec3(-62f, -18f, 8f), Vec3(-4f, 0f, 0f), 1.1f),
            rFore = BoneMotionCurve(Vec3(-98f, 0f, -28f))
        ),
        hand(
            "hand_hit_on_head", "Hit On Head", "bonk slap comedy whack cartoon",
            spine = BoneMotionCurve(Vec3(6f, -8f, 0f), Vec3(8f, 12f, 0f), 1.8f),
            lArm = BoneMotionCurve(Vec3(-16f, 0f, -14f)),
            lFore = BoneMotionCurve(Vec3(-32f, 0f, 10f)),
            rArm = BoneMotionCurve(Vec3(-118f, -14f, 24f), Vec3(44f, 0f, 0f), 1.8f),
            rFore = BoneMotionCurve(Vec3(-74f, 0f, -18f), Vec3(38f, 0f, 0f), 1.8f, 40f)
        ),
        hand(
            "hand_holding_object_on_head", "Holding Object On Head", "basket tokri bundle village balance",
            spine = BoneMotionCurve(Vec3(-2f, 0f, 0f), Vec3(1.5f, 3f, 2f), 1f),
            lArm = BoneMotionCurve(Vec3(-142f, 14f, -36f), Vec3(-3f, 0f, -2f), 1f),
            lFore = BoneMotionCurve(Vec3(-88f, 0f, 34f)),
            rArm = BoneMotionCurve(Vec3(-142f, -14f, 36f), Vec3(-3f, 0f, 2f), 1f),
            rFore = BoneMotionCurve(Vec3(-88f, 0f, -34f))
        ),
        hand(
            "hand_hold_lantern_search", "Hold Lantern Search", "laltain lamp night dark ghost search",
            spine = BoneMotionCurve(Vec3(6f, 0f, 0f), Vec3(2f, 14f, 0f), 0.8f),
            lArm = BoneMotionCurve(Vec3(-14f, 0f, -12f), Vec3(4f, 0f, 0f), 0.8f),
            lFore = BoneMotionCurve(Vec3(-28f, 0f, 0f)),
            rArm = BoneMotionCurve(Vec3(-96f, -12f, 18f), Vec3(-6f, 18f, 4f), 0.8f),
            rFore = BoneMotionCurve(Vec3(-38f, 0f, -8f), Vec3(-6f, 0f, 0f), 0.8f)
        ),
        hand(
            "hand_hold_plate_eating", "Hold Plate Eating", "thali dish village meal eat",
            spine = BoneMotionCurve(Vec3(8f, 0f, 0f), Vec3(3f, 0f, 0f), 1.5f),
            lArm = BoneMotionCurve(Vec3(-48f, 16f, -8f)),
            lFore = BoneMotionCurve(Vec3(-82f, 0f, 22f)),
            rArm = BoneMotionCurve(Vec3(-62f, -20f, 10f), Vec3(-24f, 0f, 0f), 1.5f),
            rFore = BoneMotionCurve(Vec3(-88f, 0f, -22f), Vec3(-26f, 0f, 0f), 1.5f)
        ),
        hand(
            "hand_hugging", "Hugging", "embrace love friend welcome warm hug",
            spine = BoneMotionCurve(Vec3(6f, 0f, 0f), Vec3(4f, 0f, 2f), 0.9f),
            lArm = BoneMotionCurve(Vec3(-76f, 28f, -18f), Vec3(-6f, 14f, 12f), 0.9f),
            lFore = BoneMotionCurve(Vec3(-72f, 0f, 34f), Vec3(-8f, 0f, 10f), 0.9f),
            rArm = BoneMotionCurve(Vec3(-76f, -28f, 18f), Vec3(-6f, -14f, -12f), 0.9f),
            rFore = BoneMotionCurve(Vec3(-72f, 0f, -34f), Vec3(-8f, 0f, -10f), 0.9f)
        ),
        hand(
            "hand_idea_l", "Idea L", "index finger up left eureka smart aha",
            spine = BoneMotionCurve(Vec3(-3f, -5f, 2f), Vec3(2f, 0f, 0f), 1.2f),
            lArm = BoneMotionCurve(Vec3(-108f, 10f, -22f), Vec3(-10f, 0f, -4f), 1.2f),
            lFore = BoneMotionCurve(Vec3(-78f, 0f, 12f), Vec3(-12f, 0f, 0f), 1.2f),
            rArm = BoneMotionCurve(Vec3(-10f, 0f, 12f)),
            rFore = BoneMotionCurve(Vec3(-22f, 0f, 0f))
        ),
        hand(
            "hand_idea_r", "Idea R", "index finger up right eureka smart aha",
            spine = BoneMotionCurve(Vec3(-3f, 5f, -2f), Vec3(2f, 0f, 0f), 1.2f),
            lArm = BoneMotionCurve(Vec3(-10f, 0f, -12f)),
            lFore = BoneMotionCurve(Vec3(-22f, 0f, 0f)),
            rArm = BoneMotionCurve(Vec3(-108f, -10f, 22f), Vec3(-10f, 0f, 4f), 1.2f),
            rFore = BoneMotionCurve(Vec3(-78f, 0f, -12f), Vec3(-12f, 0f, 0f), 1.2f)
        ),
        hand(
            "hand_jump", "Jump", "arms thrust up airborne hop",
            spine = BoneMotionCurve(Vec3(-4f, 0f, 0f), Vec3(10f, 0f, 0f), 1f),
            lArm = BoneMotionCurve(Vec3(-74f, 0f, -24f), Vec3(-48f, 0f, -12f), 1f),
            lFore = BoneMotionCurve(Vec3(-38f, 0f, 8f), Vec3(20f, 0f, 0f), 1f),
            rArm = BoneMotionCurve(Vec3(-74f, 0f, 24f), Vec3(-48f, 0f, 12f), 1f),
            rFore = BoneMotionCurve(Vec3(-38f, 0f, -8f), Vec3(20f, 0f, 0f), 1f),
            duration = 40
        ),
        hand(
            "hand_jump_up", "Jump Up", "vertical leap arms skyward cheer",
            spine = BoneMotionCurve(Vec3(-8f, 0f, 0f), Vec3(6f, 0f, 0f), 1f),
            lArm = BoneMotionCurve(Vec3(-126f, 0f, -26f), Vec3(-22f, 0f, -8f), 1f),
            lFore = BoneMotionCurve(Vec3(-24f, 0f, 6f)),
            rArm = BoneMotionCurve(Vec3(-126f, 0f, 26f), Vec3(-22f, 0f, 8f), 1f),
            rFore = BoneMotionCurve(Vec3(-24f, 0f, -6f)),
            duration = 36
        ),
        hand(
            "hand_jump_down", "Jump Down", "landing balance arms spread brace",
            spine = BoneMotionCurve(Vec3(12f, 0f, 0f), Vec3(-8f, 0f, 0f), 1f),
            lArm = BoneMotionCurve(Vec3(-24f, 0f, -46f), Vec3(18f, 0f, 14f), 1f),
            lFore = BoneMotionCurve(Vec3(-32f, 0f, 0f)),
            rArm = BoneMotionCurve(Vec3(-24f, 0f, 46f), Vec3(18f, 0f, -14f), 1f),
            rFore = BoneMotionCurve(Vec3(-32f, 0f, 0f)),
            duration = 36
        ),
        hand(
            "hand_kick", "Kick", "martial guard balance kick combat",
            spine = BoneMotionCurve(Vec3(-6f, -14f, -6f), Vec3(6f, 12f, 0f), 1f),
            lArm = BoneMotionCurve(Vec3(-62f, 16f, -18f), Vec3(-12f, 0f, 0f), 1f),
            lFore = BoneMotionCurve(Vec3(-88f, 0f, 16f)),
            rArm = BoneMotionCurve(Vec3(-42f, -18f, 26f), Vec3(18f, 0f, 8f), 1f),
            rFore = BoneMotionCurve(Vec3(-76f, 0f, -16f)),
            duration = 40
        ),
        hand(
            "hand_laugh", "Laugh", "belly laugh comedy shake joyful",
            spine = BoneMotionCurve(Vec3(-6f, 0f, 0f), Vec3(9f, 0f, 3f), 2.4f),
            lArm = BoneMotionCurve(Vec3(-34f, 18f, -16f), Vec3(-8f, 0f, -4f), 2.4f),
            lFore = BoneMotionCurve(Vec3(-82f, 0f, 36f), Vec3(-8f, 0f, 0f), 2.4f),
            rArm = BoneMotionCurve(Vec3(-34f, -18f, 16f), Vec3(-8f, 0f, 4f), 2.4f),
            rFore = BoneMotionCurve(Vec3(-82f, 0f, -36f), Vec3(-8f, 0f, 0f), 2.4f)
        ),
        hand(
            "hand_leaning_wall_phone", "Leaning On Wall Using Phone", "texting mobile casual street chill",
            spine = BoneMotionCurve(Vec3(-4f, 4f, 3f), Vec3(1.5f, 0f, 0f), 0.8f),
            lArm = BoneMotionCurve(Vec3(-42f, 16f, -8f)),
            lFore = BoneMotionCurve(Vec3(-84f, 0f, 24f)),
            rArm = BoneMotionCurve(Vec3(-46f, -18f, 8f), Vec3(-4f, 0f, 0f), 1.8f),
            rFore = BoneMotionCurve(Vec3(-88f, 0f, -24f), Vec3(-5f, 0f, 0f), 1.8f)
        ),
        hand(
            "hand_lipsing_with_hand", "Lipsing With Hand", "expressive talk one hand story",
            spine = BoneMotionCurve(Vec3(2f, 0f, 0f), Vec3(2.5f, 6f, 0f), 1.5f),
            lArm = BoneMotionCurve(Vec3(-14f, 0f, -10f), Vec3(-4f, 0f, 0f), 1.5f),
            lFore = BoneMotionCurve(Vec3(-28f, 0f, 8f)),
            rArm = BoneMotionCurve(Vec3(-58f, -12f, 16f), Vec3(-20f, -10f, 8f), 1.8f),
            rFore = BoneMotionCurve(Vec3(-78f, 0f, -14f), Vec3(-22f, 0f, -8f), 1.8f, 60f)
        ),
        hand(
            "hand_lipsing_with_hand_2", "Lipsing With Hand 2", "animated two hand storytelling debate",
            spine = BoneMotionCurve(Vec3(4f, 0f, 0f), Vec3(3f, 8f, 2f), 1.6f),
            lArm = BoneMotionCurve(Vec3(-56f, 12f, -18f), Vec3(-22f, 8f, -8f), 1.6f),
            lFore = BoneMotionCurve(Vec3(-74f, 0f, 14f), Vec3(-20f, 0f, 10f), 1.6f, 45f),
            rArm = BoneMotionCurve(Vec3(-56f, -12f, 18f), Vec3(22f, -8f, 8f), 1.6f),
            rFore = BoneMotionCurve(Vec3(-74f, 0f, -14f), Vec3(20f, 0f, -10f), 1.6f, 45f)
        ),
        hand(
            "hand_listener", "Listener", "polite hands clasped listening calm",
            spine = BoneMotionCurve(Vec3(2f, 0f, 0f), Vec3(2f, 0f, 0f), 0.9f),
            lArm = BoneMotionCurve(Vec3(-24f, 16f, -6f)),
            lFore = BoneMotionCurve(Vec3(-58f, 0f, 34f)),
            rArm = BoneMotionCurve(Vec3(-24f, -16f, 6f)),
            rFore = BoneMotionCurve(Vec3(-58f, 0f, -34f))
        ),
        hand(
            "hand_look_behind_talk", "Look Behind Talk", "turn back point talk call out",
            spine = BoneMotionCurve(Vec3(2f, 32f, 0f), Vec3(2f, 6f, 0f), 1.2f),
            lArm = BoneMotionCurve(Vec3(-16f, 0f, -10f)),
            lFore = BoneMotionCurve(Vec3(-28f, 0f, 0f)),
            rArm = BoneMotionCurve(Vec3(-62f, -26f, 22f), Vec3(-14f, -8f, 6f), 1.4f),
            rFore = BoneMotionCurve(Vec3(-52f, 0f, -12f), Vec3(-14f, 0f, 0f), 1.4f)
        ),
        hand(
            "hand_making_roti", "Making Roti", "chapati belan rolling kitchen village mom",
            spine = BoneMotionCurve(Vec3(14f, 0f, 0f), Vec3(5f, 0f, 0f), 2.2f),
            lArm = BoneMotionCurve(Vec3(-54f, 12f, -12f), Vec3(-18f, 0f, 0f), 2.2f),
            lFore = BoneMotionCurve(Vec3(-52f, 0f, 14f), Vec3(18f, 0f, 0f), 2.2f),
            rArm = BoneMotionCurve(Vec3(-54f, -12f, 12f), Vec3(-18f, 0f, 0f), 2.2f),
            rFore = BoneMotionCurve(Vec3(-52f, 0f, -14f), Vec3(18f, 0f, 0f), 2.2f)
        ),
        hand(
            "hand_salute_2", "Salute 2", "formal crisp police military salute",
            spine = BoneMotionCurve(Vec3(-5f, 0f, 0f)),
            lArm = BoneMotionCurve(Vec3(2f, 0f, -4f)),
            lFore = BoneMotionCurve(Vec3(-6f, 0f, 0f)),
            rArm = BoneMotionCurve(Vec3(-118f, -10f, 48f), Vec3(-2f, 0f, 0f), 0.7f),
            rFore = BoneMotionCurve(Vec3(-126f, 0f, -22f))
        ),
        hand(
            "hand_sitting_drinking_tea", "Sitting And Drinking Tea", "chai cup saucer sip morning village",
            spine = BoneMotionCurve(Vec3(4f, 0f, 0f), Vec3(-3f, 0f, 0f), 0.85f),
            lArm = BoneMotionCurve(Vec3(-36f, 12f, -10f)),
            lFore = BoneMotionCurve(Vec3(-64f, 0f, 18f)),
            rArm = BoneMotionCurve(Vec3(-68f, -18f, 12f), Vec3(-22f, 0f, 0f), 0.85f),
            rFore = BoneMotionCurve(Vec3(-92f, 0f, -18f), Vec3(-18f, 0f, 0f), 0.85f)
        ),
        hand(
            "hand_sneak_walk", "Sneak Walk", "stealth balance creep tiptoe thief",
            spine = BoneMotionCurve(Vec3(18f, 0f, 0f), Vec3(3f, -8f, 4f), 0.85f),
            lArm = BoneMotionCurve(Vec3(-32f, 0f, -28f), Vec3(-18f, 0f, -6f), 0.85f),
            lFore = BoneMotionCurve(Vec3(-68f, 0f, 12f), Vec3(-12f, 0f, 0f), 0.85f),
            rArm = BoneMotionCurve(Vec3(-32f, 0f, 28f), Vec3(18f, 0f, 6f), 0.85f),
            rFore = BoneMotionCurve(Vec3(-68f, 0f, -12f), Vec3(12f, 0f, 0f), 0.85f)
        ),
        hand(
            "hand_take_water_glass_drink", "Take Water Glass Drink", "reach pick glass drink water",
            spine = BoneMotionCurve(Vec3(4f, 0f, 0f), Vec3(-7f, 0f, 0f), 0.85f),
            lArm = BoneMotionCurve(Vec3(-10f, 0f, -8f)),
            lFore = BoneMotionCurve(Vec3(-18f, 0f, 0f)),
            rArm = BoneMotionCurve(Vec3(-64f, -14f, 12f), Vec3(-32f, -6f, 4f), 0.85f),
            rFore = BoneMotionCurve(Vec3(-76f, 0f, -14f), Vec3(-34f, 0f, 0f), 0.85f)
        ),
        hand(
            "hand_talking_on_mobile", "Talking On Mobile", "smartphone ear left hand call chat",
            spine = BoneMotionCurve(Vec3(2f, -4f, -3f), Vec3(2f, 4f, 2f), 1f),
            lArm = BoneMotionCurve(Vec3(-106f, 16f, -22f), Vec3(-4f, 0f, -2f), 1f),
            lFore = BoneMotionCurve(Vec3(-126f, 0f, 20f)),
            rArm = BoneMotionCurve(Vec3(-28f, -10f, 14f), Vec3(-16f, 0f, 6f), 1.4f),
            rFore = BoneMotionCurve(Vec3(-52f, 0f, -12f), Vec3(-14f, 0f, 0f), 1.4f)
        ),
        hand(
            "hand_walking_slowly", "Walking Slowly", "gentle slow arm swing calm stroll",
            spine = BoneMotionCurve(Vec3(2f, 0f, 0f), Vec3(0f, -4f, 0f), 0.65f),
            lArm = BoneMotionCurve(Vec3(0f, 0f, -6f), Vec3(-16f, 0f, 0f), 0.65f),
            lFore = BoneMotionCurve(Vec3(-14f, 0f, 0f), Vec3(-6f, 0f, 0f), 0.65f, 90f),
            rArm = BoneMotionCurve(Vec3(0f, 0f, 6f), Vec3(16f, 0f, 0f), 0.65f),
            rFore = BoneMotionCurve(Vec3(-14f, 0f, 0f), Vec3(6f, 0f, 0f), 0.65f, 90f)
        ),
        hand(
            "hand_walking_with_bori", "Walking With Bori", "walk sack shoulder load village farmer",
            spine = BoneMotionCurve(Vec3(10f, 4f, -5f), Vec3(3f, -5f, 2f), 0.85f),
            lArm = BoneMotionCurve(Vec3(-4f, 0f, -8f), Vec3(-22f, 0f, 0f), 0.85f),
            lFore = BoneMotionCurve(Vec3(-18f, 0f, 0f)),
            rArm = BoneMotionCurve(Vec3(-120f, -14f, 22f), Vec3(-4f, 0f, 0f), 0.85f),
            rFore = BoneMotionCurve(Vec3(-114f, 0f, -20f))
        ),
        hand(
            "hand_walk_with_axe", "Walk With Axe", "kulhadi shoulder woodcutter walk forest",
            spine = BoneMotionCurve(Vec3(4f, 0f, 0f), Vec3(0f, -6f, 0f), 1f),
            lArm = BoneMotionCurve(Vec3(0f, 0f, -8f), Vec3(-24f, 0f, 0f), 1f),
            lFore = BoneMotionCurve(Vec3(-18f, 0f, 0f)),
            rArm = BoneMotionCurve(Vec3(-98f, -10f, 18f), Vec3(-6f, 0f, 0f), 1f),
            rFore = BoneMotionCurve(Vec3(-104f, 0f, -12f))
        ),
        hand(
            "hand_walk_with_carrying_things", "Walk With Carrying Things", "walk box crate bundle carry",
            spine = BoneMotionCurve(Vec3(6f, 0f, 0f), Vec3(2f, -4f, 2f), 1f),
            lArm = BoneMotionCurve(Vec3(-38f, 12f, -10f), Vec3(-4f, 0f, 0f), 2f),
            lFore = BoneMotionCurve(Vec3(-82f, 0f, 18f)),
            rArm = BoneMotionCurve(Vec3(-38f, -12f, 10f), Vec3(-4f, 0f, 0f), 2f),
            rFore = BoneMotionCurve(Vec3(-82f, 0f, -18f))
        ),
        hand(
            "hand_walk_with_hal", "Walk With Hal", "farmer plough shoulder village morning",
            spine = BoneMotionCurve(Vec3(8f, 4f, -4f), Vec3(2f, -5f, 0f), 0.9f),
            lArm = BoneMotionCurve(Vec3(-26f, 8f, -12f), Vec3(-12f, 0f, 0f), 0.9f),
            lFore = BoneMotionCurve(Vec3(-48f, 0f, 14f)),
            rArm = BoneMotionCurve(Vec3(-114f, -12f, 24f), Vec3(-5f, 0f, 0f), 0.9f),
            rFore = BoneMotionCurve(Vec3(-106f, 0f, -16f))
        ),
        hand(
            "hand_walk_with_mashaal", "Walk With Mashaal", "fire torch flame night walk village",
            spine = BoneMotionCurve(Vec3(4f, 0f, 0f), Vec3(0f, -6f, 0f), 1f),
            lArm = BoneMotionCurve(Vec3(0f, 0f, -8f), Vec3(-22f, 0f, 0f), 1f),
            lFore = BoneMotionCurve(Vec3(-16f, 0f, 0f)),
            rArm = BoneMotionCurve(Vec3(-112f, -8f, 16f), Vec3(-8f, 0f, 3f), 1f),
            rFore = BoneMotionCurve(Vec3(-46f, 0f, -6f))
        ),
        hand(
            "hand_walk_with_stick", "Walk With Stick", "lathi cane elder walk support village",
            spine = BoneMotionCurve(Vec3(12f, 0f, 0f), Vec3(3f, -4f, 2f), 0.8f),
            lArm = BoneMotionCurve(Vec3(4f, 0f, -10f), Vec3(-14f, 0f, 0f), 0.8f),
            lFore = BoneMotionCurve(Vec3(-18f, 0f, 0f)),
            rArm = BoneMotionCurve(Vec3(-44f, -6f, 12f), Vec3(-16f, 0f, 0f), 0.8f),
            rFore = BoneMotionCurve(Vec3(-48f, 0f, -8f), Vec3(12f, 0f, 0f), 0.8f)
        ),
        hand(
            "hand_walk_with_sword", "Walk With Sword", "talwar warrior king hero weapon walk",
            spine = BoneMotionCurve(Vec3(2f, -4f, 0f), Vec3(0f, -8f, 0f), 1f),
            lArm = BoneMotionCurve(Vec3(-12f, 0f, -14f), Vec3(-20f, 0f, 0f), 1f),
            lFore = BoneMotionCurve(Vec3(-32f, 0f, 10f)),
            rArm = BoneMotionCurve(Vec3(-26f, -8f, 22f), Vec3(14f, 0f, 4f), 1f),
            rFore = BoneMotionCurve(Vec3(-38f, 0f, -8f))
        ),
        hand(
            "hand_walk_with_thela", "Walk With Thela", "push handcart vendor sabzi street cart",
            spine = BoneMotionCurve(Vec3(18f, 0f, 0f), Vec3(3f, -4f, 0f), 0.9f),
            lArm = BoneMotionCurve(Vec3(-64f, 6f, -10f), Vec3(-4f, 0f, 0f), 1.8f),
            lFore = BoneMotionCurve(Vec3(-22f, 0f, 6f)),
            rArm = BoneMotionCurve(Vec3(-64f, -6f, 10f), Vec3(-4f, 0f, 0f), 1.8f),
            rFore = BoneMotionCurve(Vec3(-22f, 0f, -6f))
        ),
        hand(
            "hand_walk_with_torch", "Walk With Torch", "flashlight night guard search walk",
            spine = BoneMotionCurve(Vec3(4f, 0f, 0f), Vec3(0f, -6f, 0f), 1f),
            lArm = BoneMotionCurve(Vec3(0f, 0f, -8f), Vec3(-22f, 0f, 0f), 1f),
            lFore = BoneMotionCurve(Vec3(-18f, 0f, 0f)),
            rArm = BoneMotionCurve(Vec3(-66f, -6f, 12f), Vec3(-8f, 12f, 0f), 1f),
            rFore = BoneMotionCurve(Vec3(-36f, 0f, -6f))
        )
    )
}
