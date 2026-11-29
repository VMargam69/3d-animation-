package com.example.engine.animation

/**
 * Desi, Village, Action & Combat, and Everyday Story Full-Body 3D Animations (47 animations).
 * Combined with FullBodyCatalogCore (70) + FullBodyCatalogExpansion (49) = 166 offline 3D animations.
 */
internal object FullBodyCatalogDesi {

    val desiAndActionAnimations: List<FullBodyAnimationSpec> = listOf(
        // =====================================================================
        // 3. VILLAGE, DESI & SPIRITUAL STORY ACTIONS (22 animations)
        // =====================================================================
        FullBodyAnimationSpec(
            id = "fb_namaskar",
            name = "Namaskar",
            category = FullBodyCategory.VILLAGE_DESI,
            tags = "namaste greet pranam indian respect welcome prayer",
            defaultDurationFrames = 72,
            expressionId = "expr_idle_happy",
            handPartId = "hand_namaskar",
            legPartId = "leg_gods_ashirwaad"
        ),
        FullBodyAnimationSpec(
            id = "fb_gods_ashirwaad",
            name = "Gods Ashirwaad",
            category = FullBodyCategory.VILLAGE_DESI,
            tags = "blessing divine bhagwan deity spiritual calm",
            defaultDurationFrames = 72,
            expressionId = "expr_gods_ashirwaad",
            handPartId = "hand_gods_ashirwaad_r",
            legPartId = "leg_gods_ashirwaad"
        ),
        FullBodyAnimationSpec(
            id = "fb_bail_gadi",
            name = "Bail Gadi",
            category = FullBodyCategory.VILLAGE_DESI,
            tags = "bullock cart village farmer reins rural drive",
            defaultDurationFrames = 60,
            expressionId = "expr_idle_happy",
            handPartId = "hand_bail_gadi",
            legPartId = "leg_bail_gadi"
        ),
        FullBodyAnimationSpec(
            id = "fb_boat_drive_stand",
            name = "Boat Drive Stand",
            category = FullBodyCategory.VILLAGE_DESI,
            tags = "river boatman oar paddle rowing village stand",
            defaultDurationFrames = 60,
            enableCounterRotation = true,
            expressionId = "expr_boat_drive_stand",
            handPartId = "hand_boat_drive_stand",
            legPartId = "leg_boat_drive_stand"
        ),
        FullBodyAnimationSpec(
            id = "fb_carrying_baby",
            name = "Carrying Baby",
            category = FullBodyCategory.VILLAGE_DESI,
            tags = "mother cradle infant child rock gentle family",
            defaultDurationFrames = 64,
            expressionId = "expr_idle_happy",
            handPartId = "hand_carrying_baby",
            legPartId = "leg_bye_bye"
        ),
        FullBodyAnimationSpec(
            id = "fb_carrying_bori",
            name = "Carrying Bori",
            category = FullBodyCategory.VILLAGE_DESI,
            tags = "sack grain bag shoulder farmer village load",
            defaultDurationFrames = 60,
            enableCounterRotation = true,
            expressionId = "expr_carrying_heavy_bori",
            handPartId = "hand_carrying_bori",
            legPartId = "leg_carrying_heavy_bori"
        ),
        FullBodyAnimationSpec(
            id = "fb_carrying_heavy_bori",
            name = "Carrying Heavy Bori",
            category = FullBodyCategory.VILLAGE_DESI,
            tags = "heavy sack farmer back strain village labor",
            defaultDurationFrames = 64,
            enableCounterRotation = true,
            expressionId = "expr_carrying_heavy_bori",
            handPartId = "hand_carrying_heavy_bori",
            legPartId = "leg_carrying_heavy_bori"
        ),
        FullBodyAnimationSpec(
            id = "fb_carrying_food_on_head",
            name = "Carrying Food On Head",
            category = FullBodyCategory.VILLAGE_DESI,
            tags = "basket tokri thali village balance head walk",
            defaultDurationFrames = 56,
            enableCounterRotation = true,
            expressionId = "expr_idle_happy",
            handPartId = "hand_holding_object_on_head",
            legPartId = "leg_walking_slowly"
        ),
        FullBodyAnimationSpec(
            id = "fb_carrying_water_matka",
            name = "Carrying Water Matka",
            category = FullBodyCategory.VILLAGE_DESI,
            tags = "pot ghada head village well water walk",
            defaultDurationFrames = 56,
            enableCounterRotation = true,
            expressionId = "expr_idle_happy",
            handPartId = "hand_carrying_water_matka",
            legPartId = "leg_walking_slowly"
        ),
        FullBodyAnimationSpec(
            id = "fb_carrying_water_matka_2",
            name = "Carrying Water Matka 2",
            category = FullBodyCategory.VILLAGE_DESI,
            tags = "waist pot ghada village well water walk two",
            defaultDurationFrames = 56,
            enableCounterRotation = true,
            expressionId = "expr_idle_happy",
            handPartId = "hand_carrying_water_matka_2",
            legPartId = "leg_walking_slowly"
        ),
        FullBodyAnimationSpec(
            id = "fb_cleaning_field",
            name = "Cleaning Field",
            category = FullBodyCategory.VILLAGE_DESI,
            tags = "farm kheti hoe broom sweep farmer harvest",
            defaultDurationFrames = 56,
            enableCounterRotation = true,
            expressionId = "expr_cleaning_field",
            handPartId = "hand_cleaning_field",
            legPartId = "leg_cleaning_field"
        ),
        FullBodyAnimationSpec(
            id = "fb_cooking",
            name = "Cooking",
            category = FullBodyCategory.VILLAGE_DESI,
            tags = "kitchen kadhai stir pan chef mom village food",
            defaultDurationFrames = 60,
            expressionId = "expr_idle_happy",
            handPartId = "hand_cooking",
            legPartId = "leg_listener"
        ),
        FullBodyAnimationSpec(
            id = "fb_making_roti",
            name = "Making Roti",
            category = FullBodyCategory.VILLAGE_DESI,
            tags = "chapati belan rolling kitchen village mom",
            defaultDurationFrames = 52,
            expressionId = "expr_idle_happy",
            handPartId = "hand_making_roti",
            legPartId = "leg_sitting_floor_idle"
        ),
        FullBodyAnimationSpec(
            id = "fb_gaay_bhens_charana",
            name = "Gaay Bhens Charana",
            category = FullBodyCategory.VILLAGE_DESI,
            tags = "herding cattle buffalo cow stick shepherd village",
            defaultDurationFrames = 56,
            enableCounterRotation = true,
            expressionId = "expr_walking_slowly",
            handPartId = "hand_gaay_bhens_charana",
            legPartId = "leg_walk"
        ),
        FullBodyAnimationSpec(
            id = "fb_hal_chalana_bail",
            name = "Hal Chalana With Bail",
            category = FullBodyCategory.VILLAGE_DESI,
            tags = "ploughing farm kisan ox bull village field",
            defaultDurationFrames = 56,
            enableCounterRotation = true,
            expressionId = "expr_cleaning_field",
            handPartId = "hand_hal_chalana_bail",
            legPartId = "leg_carrying_heavy_bori"
        ),
        FullBodyAnimationSpec(
            id = "fb_hold_plate_eating",
            name = "Hold Plate Eating",
            category = FullBodyCategory.VILLAGE_DESI,
            tags = "thali meal dinner lunch eat village food",
            defaultDurationFrames = 64,
            expressionId = "expr_hold_plate_eating",
            handPartId = "hand_hold_plate_eating",
            legPartId = "leg_listener"
        ),
        FullBodyAnimationSpec(
            id = "fb_holding_object_on_head",
            name = "Holding Object On Head",
            category = FullBodyCategory.VILLAGE_DESI,
            tags = "bundle basket tokri village load balance head",
            defaultDurationFrames = 60,
            expressionId = "expr_carrying_heavy_bori",
            handPartId = "hand_holding_object_on_head",
            legPartId = "leg_listener"
        ),
        FullBodyAnimationSpec(
            id = "fb_walking_with_bori",
            name = "Walking With Bori",
            category = FullBodyCategory.VILLAGE_DESI,
            tags = "walk sack grain shoulder farmer market village",
            defaultDurationFrames = 52,
            enableCounterRotation = true,
            expressionId = "expr_carrying_heavy_bori",
            handPartId = "hand_walking_with_bori",
            legPartId = "leg_carrying_heavy_bori"
        ),
        FullBodyAnimationSpec(
            id = "fb_walk_with_hal",
            name = "Walk With Hal",
            category = FullBodyCategory.VILLAGE_DESI,
            tags = "farmer plough shoulder morning field walk",
            defaultDurationFrames = 52,
            enableCounterRotation = true,
            expressionId = "expr_walking_slowly",
            handPartId = "hand_walk_with_hal",
            legPartId = "leg_walk"
        ),
        FullBodyAnimationSpec(
            id = "fb_walk_with_mashaal",
            name = "Walk With Mashaal",
            category = FullBodyCategory.VILLAGE_DESI,
            tags = "fire torch flame night village ghost walk",
            defaultDurationFrames = 52,
            enableCounterRotation = true,
            expressionId = "expr_hold_lantern_search",
            handPartId = "hand_walk_with_mashaal",
            legPartId = "leg_hold_lantern_search"
        ),
        FullBodyAnimationSpec(
            id = "fb_walk_with_stick",
            name = "Walk With Stick",
            category = FullBodyCategory.VILLAGE_DESI,
            tags = "lathi cane elder old man support walk village",
            defaultDurationFrames = 60,
            enableCounterRotation = true,
            expressionId = "expr_walking_slowly",
            handPartId = "hand_walk_with_stick",
            legPartId = "leg_walking_slowly"
        ),
        FullBodyAnimationSpec(
            id = "fb_walk_with_thela",
            name = "Walk With Thela",
            category = FullBodyCategory.VILLAGE_DESI,
            tags = "push handcart vendor sabzi fruit street cart",
            defaultDurationFrames = 56,
            enableCounterRotation = true,
            expressionId = "expr_carrying_heavy_bori",
            handPartId = "hand_walk_with_thela",
            legPartId = "leg_carrying_heavy_bori"
        ),

        // =====================================================================
        // 4. ACTION, COMBAT, DRIVING & EVERYDAY STORY (25 animations)
        // =====================================================================
        FullBodyAnimationSpec(
            id = "fb_salute",
            name = "Salute",
            category = FullBodyCategory.ACTION_COMBAT,
            tags = "army police officer respect jai hind military",
            defaultDurationFrames = 64,
            expressionId = "expr_idle_happy",
            handPartId = "hand_salute",
            legPartId = "leg_salute_2"
        ),
        FullBodyAnimationSpec(
            id = "fb_salute_2",
            name = "Salute 2",
            category = FullBodyCategory.ACTION_COMBAT,
            tags = "formal parade crisp soldier police salute",
            defaultDurationFrames = 64,
            expressionId = "expr_gods_ashirwaad",
            handPartId = "hand_salute_2",
            legPartId = "leg_salute_2"
        ),
        FullBodyAnimationSpec(
            id = "fb_car_drive",
            name = "Car Drive",
            category = FullBodyCategory.ACTION_COMBAT,
            tags = "steering wheel driving taxi auto road vehicle",
            defaultDurationFrames = 60,
            expressionId = "expr_idle_happy",
            handPartId = "hand_car_drive",
            legPartId = "leg_car_drive"
        ),
        FullBodyAnimationSpec(
            id = "fb_driving_bus",
            name = "Driving Bus",
            category = FullBodyCategory.ACTION_COMBAT,
            tags = "big steering wheel truck bus driver highway",
            defaultDurationFrames = 60,
            expressionId = "expr_idle_happy",
            handPartId = "hand_driving_bus",
            legPartId = "leg_car_drive"
        ),
        FullBodyAnimationSpec(
            id = "fb_carrying_with_both_hands",
            name = "Carrying With Both Hands",
            category = FullBodyCategory.EVERYDAY,
            tags = "box crate tray package carry delivery",
            defaultDurationFrames = 56,
            enableCounterRotation = true,
            expressionId = "expr_idle_happy",
            handPartId = "hand_holding_things",
            legPartId = "leg_walk"
        ),
        FullBodyAnimationSpec(
            id = "fb_combing_head",
            name = "Combing Head",
            category = FullBodyCategory.EVERYDAY,
            tags = "hair brush grooming mirror morning ready",
            defaultDurationFrames = 56,
            expressionId = "expr_combing_head",
            handPartId = "hand_combing_head",
            legPartId = "leg_listener"
        ),
        FullBodyAnimationSpec(
            id = "fb_cutting_tree",
            name = "Cutting Tree",
            category = FullBodyCategory.ACTION_COMBAT,
            tags = "axe woodcutter chop lumber forest swing",
            defaultDurationFrames = 48,
            motionShape = FullBodyMotionShape.PUNCHY_ACTION,
            enableCounterRotation = true,
            expressionId = "expr_hammering",
            handPartId = "hand_cutting_tree",
            legPartId = "leg_cutting_tree"
        ),
        FullBodyAnimationSpec(
            id = "fb_door_open_slowly",
            name = "Door Open Slowly",
            category = FullBodyCategory.EVERYDAY,
            tags = "push handle creak room peek suspense enter",
            defaultDurationFrames = 64,
            expressionId = "expr_door_open_slowly",
            handPartId = "hand_door_open_slowly",
            legPartId = "leg_door_open_slowly"
        ),
        FullBodyAnimationSpec(
            id = "fb_drink_water_glass",
            name = "Drink Water From Glass",
            category = FullBodyCategory.EVERYDAY,
            tags = "sip glass thirst beverage refresh water",
            defaultDurationFrames = 64,
            expressionId = "expr_drink_water_glass",
            handPartId = "hand_drinking_water_glass",
            legPartId = "leg_listener"
        ),
        FullBodyAnimationSpec(
            id = "fb_take_water_glass_drink",
            name = "Take Water Glass Drink",
            category = FullBodyCategory.EVERYDAY,
            tags = "pick reach glass sip drink water",
            defaultDurationFrames = 64,
            expressionId = "expr_take_water_glass_drink",
            handPartId = "hand_take_water_glass_drink",
            legPartId = "leg_listener"
        ),
        FullBodyAnimationSpec(
            id = "fb_eating_burger",
            name = "Eating Burger",
            category = FullBodyCategory.EVERYDAY,
            tags = "fast food snack bite sandwich chew lunch",
            defaultDurationFrames = 56,
            expressionId = "expr_eating_burger",
            handPartId = "hand_eating_burger",
            legPartId = "leg_listener"
        ),
        FullBodyAnimationSpec(
            id = "fb_giving_things",
            name = "Giving Things",
            category = FullBodyCategory.EVERYDAY,
            tags = "offer gift hand over pass present box",
            defaultDurationFrames = 60,
            expressionId = "expr_idle_happy",
            handPartId = "hand_giving_things",
            legPartId = "leg_listener"
        ),
        FullBodyAnimationSpec(
            id = "fb_gun_fire",
            name = "Gun Fire",
            category = FullBodyCategory.ACTION_COMBAT,
            tags = "shoot pistol police action recoil aim combat",
            defaultDurationFrames = 40,
            motionShape = FullBodyMotionShape.PUNCHY_ACTION,
            expressionId = "expr_angry_fight",
            handPartId = "hand_gun_fire",
            legPartId = "leg_angry_fight"
        ),
        FullBodyAnimationSpec(
            id = "fb_hammering",
            name = "Hammering",
            category = FullBodyCategory.ACTION_COMBAT,
            tags = "blacksmith carpenter heavy hammer swing strike",
            defaultDurationFrames = 44,
            motionShape = FullBodyMotionShape.PUNCHY_ACTION,
            expressionId = "expr_hammering",
            handPartId = "hand_hammering",
            legPartId = "leg_cutting_tree"
        ),
        FullBodyAnimationSpec(
            id = "fb_hammer_nail",
            name = "Hammer Nail",
            category = FullBodyCategory.ACTION_COMBAT,
            tags = "tap nail wall carpenter craft repair",
            defaultDurationFrames = 48,
            motionShape = FullBodyMotionShape.PUNCHY_ACTION,
            expressionId = "expr_hammer_nail",
            handPartId = "hand_hammer_nail",
            legPartId = "leg_listener"
        ),
        FullBodyAnimationSpec(
            id = "fb_hit_on_head",
            name = "Hit On Head",
            category = FullBodyCategory.ACTION_COMBAT,
            tags = "bonk slap comedy cartoon whack funny",
            defaultDurationFrames = 44,
            motionShape = FullBodyMotionShape.PUNCHY_ACTION,
            expressionId = "expr_angry_face",
            handPartId = "hand_hit_on_head",
            legPartId = "leg_angry"
        ),
        FullBodyAnimationSpec(
            id = "fb_hold_lantern_search",
            name = "Hold Lantern Search",
            category = FullBodyCategory.ACTION_COMBAT,
            tags = "laltain night lamp horror dark search explore",
            defaultDurationFrames = 60,
            enableCounterRotation = true,
            expressionId = "expr_hold_lantern_search",
            handPartId = "hand_hold_lantern_search",
            legPartId = "leg_hold_lantern_search"
        ),
        FullBodyAnimationSpec(
            id = "fb_kick",
            name = "Kick",
            category = FullBodyCategory.ACTION_COMBAT,
            tags = "martial arts fight strike foot attack",
            defaultDurationFrames = 40,
            motionShape = FullBodyMotionShape.PUNCHY_ACTION,
            enableCounterRotation = true,
            expressionId = "expr_kick",
            handPartId = "hand_kick",
            legPartId = "leg_kick"
        ),
        FullBodyAnimationSpec(
            id = "fb_kicking_ball",
            name = "Kicking Ball",
            category = FullBodyCategory.ACTION_COMBAT,
            tags = "football soccer goal shoot sports kick",
            defaultDurationFrames = 44,
            motionShape = FullBodyMotionShape.PUNCHY_ACTION,
            enableCounterRotation = true,
            expressionId = "expr_kick",
            handPartId = "hand_kick",
            legPartId = "leg_kicking_ball"
        ),
        FullBodyAnimationSpec(
            id = "fb_talking_on_mobile",
            name = "Talking On Mobile",
            category = FullBodyCategory.EVERYDAY,
            tags = "smartphone call ear chat left hand phone",
            defaultDurationFrames = 64,
            expressionId = "expr_talking_on_phone",
            handPartId = "hand_talking_on_mobile",
            legPartId = "leg_listener",
            speakingMode = SpeakingMode.AUTO_LIP_SYNC
        ),
        FullBodyAnimationSpec(
            id = "fb_talking_on_phone",
            name = "Talking On Phone",
            category = FullBodyCategory.EVERYDAY,
            tags = "cellphone call ring ear conversation talk",
            defaultDurationFrames = 64,
            expressionId = "expr_talking_on_phone",
            handPartId = "hand_talking_on_phone",
            legPartId = "leg_listener",
            speakingMode = SpeakingMode.AUTO_LIP_SYNC
        ),
        FullBodyAnimationSpec(
            id = "fb_walk_with_axe",
            name = "Walk With Axe",
            category = FullBodyCategory.ACTION_COMBAT,
            tags = "kulhadi woodcutter forest shoulder walk",
            defaultDurationFrames = 50,
            enableCounterRotation = true,
            expressionId = "expr_walking_slowly",
            handPartId = "hand_walk_with_axe",
            legPartId = "leg_walk"
        ),
        FullBodyAnimationSpec(
            id = "fb_walk_with_carrying_things",
            name = "Walk With Carrying Things",
            category = FullBodyCategory.EVERYDAY,
            tags = "carry box crate bundle delivery walk",
            defaultDurationFrames = 52,
            enableCounterRotation = true,
            expressionId = "expr_carrying_heavy_bori",
            handPartId = "hand_walk_with_carrying_things",
            legPartId = "leg_walk"
        ),
        FullBodyAnimationSpec(
            id = "fb_walk_with_sword",
            name = "Walk With Sword",
            category = FullBodyCategory.ACTION_COMBAT,
            tags = "talwar warrior king hero weapon battle walk",
            defaultDurationFrames = 48,
            enableCounterRotation = true,
            expressionId = "expr_idle_angry",
            handPartId = "hand_walk_with_sword",
            legPartId = "leg_walk"
        ),
        FullBodyAnimationSpec(
            id = "fb_walk_with_torch",
            name = "Walk With Torch",
            category = FullBodyCategory.ACTION_COMBAT,
            tags = "flashlight night guard search patrol walk",
            defaultDurationFrames = 52,
            enableCounterRotation = true,
            expressionId = "expr_hold_lantern_search",
            handPartId = "hand_walk_with_torch",
            legPartId = "leg_hold_lantern_search"
        )
    )
}
