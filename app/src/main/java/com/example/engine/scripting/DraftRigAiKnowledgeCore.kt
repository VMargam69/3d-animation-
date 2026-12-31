package com.example.engine.scripting

import com.example.engine.animation.AutoRigTemplate
import com.example.engine.animation.DuelStyle
import com.example.engine.animation.FullBodyAnimationCatalog
import com.example.engine.animation.IkChainKind
import com.example.engine.animation.InbetweenStyle
import com.example.engine.animation.InteractionAction
import com.example.engine.animation.ModularRigPreset
import com.example.engine.model.AmbientParticlePreset
import com.example.engine.model.ModularLimbType
import com.example.engine.model.AspectRatioPreset
import com.example.engine.model.AutoFitCategory
import com.example.engine.model.CameraShakePreset
import com.example.engine.model.ColorGradingPreset
import com.example.engine.model.DeformMode
import com.example.engine.model.EasingCurve
import com.example.engine.model.EmotionIconKind
import com.example.engine.model.FacialExpressionPreset
import com.example.engine.model.HairPreset
import com.example.engine.model.JointPlacementMode
import com.example.engine.model.LandscapeNoiseType
import com.example.engine.model.LandscapePreset
import com.example.engine.model.LathePreset
import com.example.engine.model.LightType
import com.example.engine.model.LocomotionStyle
import com.example.engine.model.MaterialCondition
import com.example.engine.model.ModifierAxis
import com.example.engine.model.ParticlePreset
import com.example.engine.model.PoseOffsetBodyPart
import com.example.engine.model.ProceduralHdriPreset
import com.example.engine.model.ProceduralPbrType
import com.example.engine.model.SculptBrush
import com.example.engine.model.SkyEnvironmentPreset
import com.example.engine.model.StudioMaterialCategory
import com.example.engine.model.SurfaceScatterMode
import com.example.engine.model.ToneMapMode
import com.example.engine.model.TreeStyle
import com.example.engine.model.WeaponKind
import com.example.engine.model.WeatherPreset
import com.example.engine.model.WeightPaintBrush
import com.example.engine.physics.ClothMaterialPreset
import com.example.engine.physics.ClothPreset

/**
 * Single Dynamic Source of Truth for DraftRig 3D's AI Knowledge Core.
 *
 * Shared identically by:
 * - All 3 Quick Copy Prompts (`NEW_PROJECT`, `EXISTING_PROJECT`, `CHARACTER_BUILDER`, capped <= 48 KB)
 * - All 3 Downloadable Agent Skill `.zip` packages (`SKILL.md` + `PROMPT.txt`, zero size cap)
 * - `DpyApiRegistry.buildDynamicAiStoryPrompt()`
 *
 * Dynamically reflects live Kotlin enums, live Local Asset Vault summaries, and all registered
 * `dpy.*` commands so external AI coding assistants never rely on stale or hallucinated APIs.
 * Strictly trademark-free and 100% offline.
 */
object DraftRigAiKnowledgeCore {

    const val RUNTIME_VERSION_LABEL: String = "PocketPy v2.2.0 (MIT)"
    const val MAX_OPERATIONS_PER_RUN: Int = 500

    /**
     * Builds the complete unified knowledge core.
     *
     * @param compactForClipboard When true, uses compact API signatures so Quick Copy prompts
     *   retain every required section (`<HARD_RULES>`, `<FEW_SHOT_EXAMPLES>`, `<A_TO_Z_WORKFLOW_RECIPES>`,
     *   `<PRE_DELIVERY_CHECKLIST>`, `<LIVE_ENUMS>`, and all registered commands in `<COMPLETE_DPY_API>`)
     *   safely within Android's 48 KB clipboard limit. When false (`SKILL.md` inside `.zip`),
     *   emits the full unabridged descriptions with zero size cap.
     */
    fun buildKnowledgeCore(
        vaultAssets: List<VaultAssetSummary> = emptyList(),
        compactForClipboard: Boolean = false,
        includePromptFooter: Boolean = true
    ): String {
        val sb = StringBuilder(if (compactForClipboard) 24_000 else 48_000)
        sb.appendLine("You are an A-to-Z 3D Animation Director writing Python 3 scripts for DraftRig 3D (offline $RUNTIME_VERSION_LABEL sandbox).")
        sb.appendLine()
        sb.appendLine(buildHardRulesBlock())
        sb.appendLine()
        sb.appendLine(buildRecipeFirstCheatsheetBlock())
        sb.appendLine()
        sb.appendLine(buildGoldStandardBlueprintsBlock(compactForClipboard = compactForClipboard))
        sb.appendLine()
        sb.appendLine(buildCharacterAnatomyAndLayeringBlock())
        sb.appendLine()
        sb.appendLine(buildRealWorldDimensionsBlock())
        sb.appendLine()
        sb.appendLine(buildFluentPipeDslBlock())
        sb.appendLine()
        sb.appendLine(buildProcedural2DTo3DAndRegionsBlock())
        sb.appendLine()
        sb.appendLine(buildStudioLookdevAndVerificationDirectorBlock())
        sb.appendLine()
        sb.appendLine(buildOfflinePathTraceStudioRenderBlock())
        sb.appendLine()
        sb.appendLine(buildUniversalIndustryFormatsBlock())
        sb.appendLine()
        sb.appendLine(buildCreasedSubdivisionBlock())
        sb.appendLine()
        sb.appendLine(buildProceduralArraysScatterBlock())
        sb.appendLine()
        sb.appendLine(buildStudioAnimationBlock())
        sb.appendLine()
        sb.appendLine(buildFilmDirectorBlock())
        sb.appendLine()
        sb.appendLine(buildMultiPartJoinAutoRigBlock())
        sb.appendLine()
        sb.appendLine(buildTwoModeWorkflowAndContractsBlock())
        sb.appendLine()
        sb.appendLine(buildFewShotExamplesBlock())
        sb.appendLine()
        sb.appendLine(buildWorkflowRecipesBlock())
        sb.appendLine()
        sb.appendLine(buildCommonMistakesBlock())
        sb.appendLine()
        sb.appendLine(buildPreDeliveryChecklistBlock())
        sb.appendLine()
        sb.appendLine(buildLiveEnumsBlock())
        if (vaultAssets.isNotEmpty()) {
            sb.appendLine()
            sb.appendLine(buildVaultBlock(vaultAssets, limit = if (compactForClipboard) 25 else 100))
        }
        sb.appendLine()
        sb.appendLine(buildCompleteDpyApiBlock(compactForClipboard = compactForClipboard))
        if (includePromptFooter) {
            sb.appendLine()
            sb.append("Write ONLY clean runnable Python code using `import dpy` for the 3D story/scene I describe below:")
        }
        return sb.toString()
    }

    fun buildHardRulesBlock(): String = """
<HARD_RULES>
1. Import ONLY offline built-ins: `dpy`, `math` (incl. `dist`, N-D `hypot`, `prod`, `comb`), `colorsys`, `itertools`, `statistics`, `random`, `json`, `functools`. NEVER use `os`, `sys`, `open()`, `input()`, `time.sleep`, or external C-extensions (`numpy`, `scipy`, `PIL`).
2. Max $MAX_OPERATIONS_PER_RUN `dpy.*` commands per script. Every run applies atomically under 1-tap Undo.
3. Avoid mutable `[]`/`{}` defaults when possible (the built-in C++17 transpiler also auto-rewrites non-literal defaults, keyword calls to required `def` params, generator expressions, `try/else/finally`, walrus `:=`, star/nested unpacking, debug f-strings, and `with` blocks with exact line maps).
4. Output ONLY clean, runnable Python code using `import dpy` (no markdown prose outside code). Do NOT use multiple inheritance, `async`/`await`, or `__slots__`.
5. ALWAYS pass explicit keyword arguments for positions and sizes (e.g., dpy.add_house(name='Hut', x=-5.0, z=-4.0)) — NEVER rely on positional numbers for x/y/z because width/depth/height precede x/y/z on many generators.
6. Pythonic Object Handle: `obj = dpy.get('Hero')` or `obj = dpy.active()` supports `obj.location = (x,y,z)`, `obj.rotation = (rx,ry,rz)`, `obj.scale = 2.0` (scalar or 3-tuple), and `obj.keyframe(frame)`.
7. Prefer flat loop unpacking (`for idx, item in enumerate(items):`); multi-level nested tuple loops, comprehensions, and keyword calls to user `def` parameters are auto-transpiled safely for $RUNTIME_VERSION_LABEL.
8. Facial API Disambiguation:
   - Use `dpy.set_facial_expression(node_name='Hero', preset='SMILE', weight=1.0, auto_blink=True)` for persistent stylized expressions + natural eye blink preserving Lip-Sync.
   - Use `dpy.set_expression(name='Hero', mood='HAPPY', start_frame=0, duration=90)` for timed acting emotion clips on the timeline.
9. Numbers-First Spatial Verification & Craft:
   - 3D SPATIAL & NO-OVERLAP DIRECTOR RULES:
     * Y = 0 is ground; -Z (z = -7..-3) is background; z = -1..+1 is hero stage; +Z (z = +4..+9) is camera side; +X right, -X left; average character height is ~1.7m.
     * Keep at least 3.0m horizontal spacing between houses, temples, wells, vehicles, and characters so objects NEVER overlap or clip inside each other.
     * Clear camera sightlines: NEVER place props, trees, or animals between a camera and its `camera_look_at` target.
     * Walking/running locomotion: Always pair walking/running animations (`fb_walk`, `fb_run`, `fb_jogging`) with physical translation (`dpy.walk_to_target(...)`, `dpy.keyframe(...)`, or `dpy.animate_along_path(...)`) so characters never slide in place.
     * Always verify custom modular builds with `dpy.get_bounds(name='...')` and `dpy.verify_assembly(prefix='...')`.
     * Flush Y=0 contact: for a part of height `sy` sitting on ground, set `center_y = sy * 0.5`.
   - Lighting & Motion Polish (Universal 8-Light Physical Hygiene):
     * Up to 8 hardware lights (directional first, then nearest point/spot) at unified 1.0x scale; `bloom=0.0` default for 1:1 Viewport == MP4 Export parity.
     * For night scenes: `NIGHT_MOON` sky + warm practical `POINT`/`SPOT` lights (`add_light`, `add_lamp_post`, `add_campfire`) + optional subtle `vignette` / `color_grading`.
     * Use `dpy.set_keyframe_easing(name=..., frame=..., easing='EASE_IN_OUT')` and pair `add_spring_bone` / `add_cloth` for follow-through overlap.
10. UI-Only vs Scriptable Boundary (ZERO Hallucinated Commands):
   - ONLY call verified commands listed in `<COMPLETE_DPY_API>` (${DpyApiRegistry.allCommands.size} commands).
   - Interactive viewport-only tools (`Reference Image Pin` overlay, 2D silhouette bone picker, interactive gizmo drags, manual export screen) have NO `dpy.*` commands — NEVER invent `dpy.pin_reference*` or `dpy.export_mp4*`. (`dpy.sculpt_stroke` and `dpy.sculpt_path` ARE scriptable!)
11. Recipe-First Compact Authoring & Auto-Parent Root Grouping (30–45 lines, NOT 300+):
   - Prefer `spawn_preset_scene`, `setup_stage`, `add_part(..., ground=True, mirror_x=True)`, `add_batch_parts`, `add_styled_row`, `place_relative`, `add_radial_ring`, `add_scatter_zone`, `add_arch_or_frame`, `add_building_block(style=, roof=, grouped=True)`, `add_street_segment(grouped=True)`, `add_lighting_rig`, `frame_camera`, `add_storyboard_shots(tracking_mode='STATIC'|'FOLLOW')`, `add_camera_shake_rig`, `add_dialogue_cameras`, `add_room_shell`, `add_furniture_prop`, `add_vehicle`, `choreograph_character`, `apply_palette_theme`, `add_nature_cluster`, `add_loft_profile`, `connect_points_beam`, `add_grid_surface`, `apply_surface_recipe`, `add_secondary_overlap`, `add_product_studio`, `add_title_card_3d`, `add_vfx_setpiece`, `add_stairs_or_bridge`, `animate_exploded_view`, `add_data_chart_3d`, `animate_beat_sync`, `add_flock_formation`, `add_gear_mechanism`, `add_neon_sign`, `animate_prop_loop`, `setup_turntable`, `prepare_game_ready`, and `audit_scene(auto_fix_floating=True, fix_flat_roughness=True)`.
   - Multi-part builders automatically create one `GROUP` root node at `pos` with `rot_y` and attach all children in local coordinates (`parentId = root.id`) so moving/rotating/keyframing the root transforms the entire assembly together.
12. 5-Step Agent Pipeline (`1. Stage -> 2. Block -> 3. Detail -> 4. Animate -> 5. Audit`):
   - Always finish multi-object scenes with `dpy.audit_scene(ground_tol=0.05, max_lights=8, auto_fix_floating=True, fix_flat_roughness=True)` to verify grounded contact, zero overlaps/z-fighting, varied roughness, triangle budget, and light count.
</HARD_RULES>
    """.trimIndent()

    val BLUEPRINT_CYBERPUNK_CHASE_PY: String = """
        import dpy
        # Gold-Standard Blueprint 1 — Cyberpunk Street Car Chase (32 lines)
        dpy.setup_stage(sky='NIGHT_MOON', seconds=6.0, fps=30, aspect='16:9', fog_density=0.015, fog_height=7.0, fog_color='#0A1024', bloom=0.0, vignette=0.22, clear=True)
        dpy.add_street_segment(prefix='CyberAve', pos=(0.0, 0.0, 0.0), length=36.0, road_width=6.6, sidewalk_width=2.0, lamp_count=4, wet_roughness=0.18, grouped=True)
        dpy.add_building_block(prefix='Tower_L1', pos=(-8.8, 0.0, -7.0), width=6.5, depth=6.0, floors=5, style='cyber', roof='spire', seed=7, grouped=True)
        dpy.add_building_block(prefix='Tower_R1', pos=(8.8, 0.0, -5.0), width=6.5, depth=6.0, floors=4, style='cyber', roof='flat', seed=11, grouped=True)
        dpy.add_building_block(prefix='Tower_L2', pos=(-8.8, 0.0, 7.0), width=6.0, depth=6.0, floors=3, style='industrial', roof='flat', seed=19, grouped=True)
        dpy.add_neon_sign(prefix='Neon_L', style='frame_bar', pos=(-4.6, 4.4, -3.5), rot_y=28.0, width=3.4, height=1.2, color='#F43F5E', accent_color='#38BDF8', flicker=True, start_frame=0, end_frame=180)
        dpy.add_neon_sign(prefix='Neon_R', style='arrow', pos=(4.6, 3.8, -2.5), rot_y=-25.0, width=3.0, height=1.1, color='#38BDF8', accent_color='#A855F7', flicker=True, start_frame=0, end_frame=180)
        dpy.add_vehicle(name='HeroCar', kind='sedan', pos=(-1.2, 0.0, 10.0), rot_y=180.0, color='#E11D48', wheel_spin_fps=4.0)
        dpy.add_vehicle(name='Chaser', kind='suv', pos=(1.3, 0.0, 14.5), rot_y=180.0, color='#0EA5E9', wheel_spin_fps=4.0)
        dpy.keyframe(name='HeroCar', frame=0, x=-1.2, y=0.0, z=10.0)
        dpy.keyframe(name='HeroCar', frame=180, x=-1.2, y=0.0, z=-10.0)
        dpy.keyframe(name='Chaser', frame=0, x=1.3, y=0.0, z=14.5)
        dpy.keyframe(name='Chaser', frame=180, x=1.1, y=0.0, z=-5.5)
        dpy.add_vfx_setpiece(prefix='Rain', kind='rain_curtain', pos=(0.0, 0.0, 0.0), scale=1.4, color='#7DD3FC', start_frame=0, end_frame=180)
        dpy.add_flock_formation(prefix='Drones', kind='drones', formation='v_wedge', count=5, points='-5,7,8;0,6,-2;4,7.5,-10', start_frame=0, end_frame=180, color='#38BDF8')
        dpy.add_lighting_rig(preset='NEON_CYBER', target='HeroCar', radius=7.0, height=4.5)
        dpy.add_storyboard_shots(target='HeroCar', shots='wide,hero_push,low_angle', seconds_per_shot=2.0, radius=7.2, height=2.0, tracking_mode='FOLLOW')
        dpy.add_camera_shake_rig(camera='Story_2_hero_push', preset='vehicle', intensity=0.45, speed=1.2, start_frame=60, end_frame=120, blend_in=6, blend_out=6)
        dpy.audit_scene(ground_tol=0.05, max_lights=8, auto_fix_floating=True, fix_flat_roughness=True)
    """.trimIndent()

    val BLUEPRINT_COZY_ROOM_PY: String = """
        import dpy
        # Gold-Standard Blueprint 2 — Cozy Interior Room Reveal (31 lines)
        dpy.setup_stage(sky='GOLDEN_HOUR', seconds=6.0, fps=30, aspect='16:9', bloom=0.0, vignette=0.16, clear=True)
        dpy.add_room_shell(prefix='LivingRoom', width=7.0, depth=6.0, height=3.2, pos=(0.0, 0.0, 0.0), door_wall='front', window_wall='right', wall_color='#EAE0D5', floor_color='#7F5539')
        dpy.add_furniture_prop(name='HeroSofa', kind='sofa', pos=(-1.2, 0.0, -1.0), rot_y=0.0, color='#4A5568', accent_color='#D97706')
        dpy.add_furniture_prop(name='CoffeeTable', kind='table', pos=(-1.2, 0.0, 0.85), scale=0.72, color='#9C6644', accent_color='#6C584C')
        dpy.add_furniture_prop(name='FloorLamp', kind='lamp', pos=(1.4, 0.0, -1.6), color='#B45309', accent_color='#FDE68A')
        dpy.add_furniture_prop(name='Bookshelf', kind='bookshelf', pos=(2.4, 0.0, -2.1), rot_y=-90.0, color='#6C584C')
        dpy.add_furniture_prop(name='SideChair', kind='chair', pos=(1.1, 0.0, 0.5), rot_y=-125.0, color='#7F5539')
        dpy.add_loft_profile(name='CeramicVase', profile='0.14,0;0.20,0.18;0.11,0.38;0.14,0.46', pos=(-1.2, 0.0, 0.85), segments=18, color='#F8FAFC', roughness=0.22)
        dpy.place_relative(child='CeramicVase', target='CoffeeTable', relation='on_top', gap=0.0)
        dpy.apply_surface_recipe(name='CeramicVase', recipe='marble_polished', wear=0.12)
        dpy.add_nature_cluster(prefix='WindowBushes', kind='bush_clump', count=3, center=(4.8, 0.0, -0.5), radius=1.8, seed=12)
        dpy.add_part(name='Host', kind='capsule', pos=(-1.2, 0.0, 1.8), size=(0.55, 1.68, 0.45), color='#D97706', ground=True)
        dpy.choreograph_character(name='Host', action='wave', points='-1.2,0,1.8;0.0,0,1.4', start_frame=0, end_frame=120, loop=False)
        dpy.add_lighting_rig(preset='SUNSET_WARM', target='HeroSofa', radius=5.0, height=2.6)
        dpy.apply_palette_theme(theme='ghibli_warm', prefix_filter='LivingRoom', strength=0.45)
        dpy.add_camera_move(name='Room_Reveal', start_pos=(2.8, 1.7, 4.8), end_pos=(-0.7, 1.45, 2.8), target='HeroSofa', start_frame=0, end_frame=180, fov=46.0, easing='EASE_IN_OUT', make_active=True)
        dpy.add_camera_shake_rig(camera='Room_Reveal', preset='idle_breathing', intensity=0.3, speed=0.8, start_frame=0, end_frame=180, blend_in=12, blend_out=12)
        dpy.audit_scene(ground_tol=0.05, max_lights=8, auto_fix_floating=True, fix_flat_roughness=True)
    """.trimIndent()

    val BLUEPRINT_PRODUCT_EXPLODED_AD_PY: String = """
        import dpy
        # Gold-Standard Blueprint 3 — Luxury Exploded Product Ad (32 lines)
        dpy.setup_stage(sky='STUDIO_DARK_GRID', seconds=6.0, fps=30, aspect='16:9', bloom=0.0, vignette=0.20, clear=True)
        dpy.add_loft_profile(name='Bottle_Base', profile='0.52,0;0.55,0.55;0.52,1.15;0.24,1.55;0.26,1.85', pos=(0.0, 0.35, 0.0), segments=24, color='#38BDF8', roughness=0.14)
        dpy.add_gear_mechanism(prefix='WatchGears', teeth_a=12, teeth_b=18, module=0.06, thickness=0.12, pos=(0.0, 1.25, 0.65), rpm=24.0, start_frame=0, end_frame=180, color='#D4AF37')
        dpy.add_product_studio(prefix='LuxuryStudio', target='Bottle_Base', backdrop_color='#0B1120', pedestal_color='#1E293B', width=12.0, height=6.0, preset='PRODUCT_SOFT', frame_hero=True)
        dpy.animate_exploded_view(root_name='WatchGears', mode='axial', distance=0.85, spin_deg=45.0, start_frame=20, hold_frame=80, end_frame=145, reverse=False)
        dpy.add_data_chart_3d(prefix='SpecsChart', kind='radial_equalizer', values='75,92,84,96,88,79', pos=(-3.6, 0.0, -1.6), width=2.8, max_height=1.5, color='#38BDF8', animate_grow=True, start_frame=15, end_frame=75)
        dpy.animate_beat_sync(prefix_filter='SpecsChart_EqBar', bpm=120.0, mode='pulse_scale', amplitude=0.16, start_frame=60, end_frame=180, stagger_frames=2)
        dpy.add_title_card_3d(prefix='AdTitle', text='CHRONO', pos=(0.0, 3.2, -2.0), width=4.6, height=1.25, plate_color='#0F172A', accent_color='#D4AF37', animate_in=True, start_frame=0, end_frame=45)
        dpy.apply_surface_recipe(name='Bottle_Base', recipe='frosted_glass', wear=0.08)
        dpy.setup_turntable(name='Ad_Orbit', target='Bottle_Base', radius=5.4, height=2.0, start_frame=0, end_frame=180, start_angle_deg=-35.0, sweep_deg=110.0, fov=40.0, make_active=True)
        dpy.add_camera_shake_rig(camera='Ad_Orbit', preset='idle_breathing', intensity=0.2, speed=0.7, start_frame=0, end_frame=180, blend_in=10, blend_out=10)
        dpy.audit_scene(ground_tol=0.05, max_lights=8, auto_fix_floating=True, fix_flat_roughness=True)
    """.trimIndent()

    val BLUEPRINT_AAA_VFX_CLASH_PY: String = """
        import dpy
        # Gold-Standard Blueprint 4 — Stylized AAA VFX Clash (20 lines, 0 extra lights)
        dpy.setup_stage(sky='NIGHT_MOON', seconds=5.0, fps=30, aspect='16:9', bloom=0.35, vignette=0.22, clear=True)
        dpy.add_character(name='HeroA', style='HERO', pos=(-4.0, 0.0, 0.0), rot_y=90.0)
        dpy.add_character(name='HeroB', style='HERO', pos=(4.0, 0.0, 0.0), rot_y=-90.0)
        dpy.fuse_aaa_vfx(
            prefix='ClashBeam',
            kind_a='energy_wave',
            kind_b='violet_void',
            mode='CLASH_COLLISION',
            pos=(-3.2, 1.35, 0.0),
            target=(3.2, 1.35, 0.0),
            scale=1.15,
            color_a='#38BDF8',
            color_b='#A855F7',
            start_frame=10,
            end_frame=130,
            impact_frames=True
        )
        dpy.add_aaa_vfx(prefix='AuraA', kind='golden_aura', pos=(-4.0, 0.0, 0.0), target=(-4.0, 2.0, 0.0), scale=0.85, color='#38BDF8', start_frame=0, end_frame=120, ground=True)
        dpy.add_impact_frames(frame=72, dim_frames=1, flash_frames=2, hit_x=0.5, hit_y=0.5, radial_lines=True, safe_mode=False, shake_amp=0.24)
        dpy.setup_turntable(name='ClashCam', target='ClashBeam', radius=11.0, height=2.6, start_frame=0, end_frame=150, start_angle_deg=-18.0, sweep_deg=42.0, fov=46.0, make_active=True)
        dpy.audit_scene(ground_tol=0.05, max_lights=8, auto_fix_floating=True)
    """.trimIndent()

    val BLUEPRINT_PRODUCTION_CHARACTER_PY: String = """
        import dpy
        import math
        # Gold-Standard Blueprint 5 — Stylized Character (Ellipsoidal Face + Lofted Limbs + PBR Contrast)
        def surf_z(dx, dy, head_z, rx, ry, rz):
            t = 1.0 - (dx / rx) ** 2 - (dy / ry) ** 2
            return head_z + rz * math.sqrt(max(0.0, t))

        dpy.setup_stage(sky='GOLDEN_HOUR', seconds=4.0, fps=30, aspect='16:9', bloom=0.0, vignette=0.16, clear=True)
        # Tapered torso, pelvis & neck (head-count ~5.0 stylized silhouette, zero box-diaper pelvis)
        dpy.add_loft_limb(name='Char_Pelvis', rings_csv='0.44,0.12,0.095;0.54,0.145,0.11;0.64,0.13,0.10', segments=16, smooth=True, color='#2B3648', pos=(0.0, 0.0, 0.0), roughness=0.72)
        dpy.add_loft_limb(name='Char_Torso', rings_csv='0.61,0.125,0.095;0.78,0.155,0.115;0.96,0.17,0.12;1.04,0.115,0.095', segments=16, smooth=True, color='#2F5D8A', pos=(0.0, 0.0, 0.0), roughness=0.84)
        dpy.add_loft_limb(name='Char_Neck', rings_csv='1.01,0.055,0.052;1.11,0.050,0.048', segments=12, smooth=True, color='#E8B898', pos=(0.0, 0.0, 0.0), roughness=0.45)
        # Ellipsoidal head + SSS skin + embedded eyes curved via surf_z(dx, dy)
        head_y, head_z, rx, ry, rz = 1.24, 0.0, 0.145, 0.160, 0.145
        dpy.add_part(name='Char_Head', kind='sphere', pos=(0.0, head_y, head_z), size=(rx * 2.0, ry * 2.0, rz * 2.0), color='#E8B898', roughness=0.45)
        dpy.set_advanced_skin_mat(name='Char_Head', sss_strength=0.32, sss_color='#FF6B4A', clearcoat=0.0, ao_strength=0.35)
        eye_dx, eye_dy, eye_sz = 0.056, 0.014, 0.022
        ez = surf_z(eye_dx, eye_dy, head_z, rx, ry, rz)
        dpy.add_part(name='Char_EyeWhite_R', kind='sphere', pos=(eye_dx, head_y + eye_dy, ez - eye_sz * 0.35), size=(0.048, 0.052, eye_sz), color='#F8FAFC', roughness=0.08, mirror_x=True)
        dpy.add_part(name='Char_Iris_R', kind='sphere', pos=(eye_dx, head_y + eye_dy, ez + 0.005), size=(0.026, 0.030, 0.006), color='#1E3A5F', roughness=0.06, mirror_x=True)
        brow_z = surf_z(0.054, 0.052, head_z, rx, ry, rz) + 0.005
        brow_pts = '0.028,' + str(head_y + 0.052) + ',' + str(brow_z) + ',0.005;0.056,' + str(head_y + 0.060) + ',' + str(brow_z - 0.002) + ',0.005;0.084,' + str(head_y + 0.050) + ',' + str(brow_z - 0.012) + ',0.004'
        dpy.add_curve_tube(name='Char_Brow_R', points_csv=brow_pts, segments=10, radial_sides=8, taper=True, profile='ROUND')
        dpy.mirror_part(source_name='Char_Brow_R', new_name='Char_Brow_L', axis='X')
        mz0 = surf_z(0.0, -0.058, head_z, rx, ry, rz) + 0.004
        mz1 = surf_z(0.034, -0.048, head_z, rx, ry, rz) + 0.003
        smile_pts = '-0.034,' + str(head_y - 0.048) + ',' + str(mz1) + ',0.004;0.0,' + str(head_y - 0.058) + ',' + str(mz0) + ',0.005;0.034,' + str(head_y - 0.048) + ',' + str(mz1) + ',0.004'
        dpy.add_curve_tube(name='Char_Smile', points_csv=smile_pts, segments=12, radial_sides=8, taper=True, profile='ROUND')
        dpy.create_hair_strand(target_head='Char_Head', style='BOB_CUT', count=10, length=0.30, taper=0.22, color='#2B1D14')
        # Seamless overlapped arms, cuffed hands, tapered legs & leather boots
        dpy.add_limb_between(name='Char_UpperArm_R', x1=0.14, y1=0.95, z1=0.0, x2=0.32, y2=0.78, z2=0.0, r1=0.064, r2=0.048, color='#2F5D8A')
        dpy.add_limb_between(name='Char_Forearm_R', x1=0.30, y1=0.80, z1=0.0, x2=0.45, y2=0.64, z2=0.03, r1=0.050, r2=0.038, color='#E8B898')
        dpy.mirror_part(source_name='Char_UpperArm_R', new_name='Char_UpperArm_L', axis='X')
        dpy.mirror_part(source_name='Char_Forearm_R', new_name='Char_Forearm_L', axis='X')
        dpy.add_part(name='Char_Palm_R', kind='cube', pos=(0.47, 0.62, 0.04), size=(0.062, 0.075, 0.030), color='#E8B898', roughness=0.45, mirror_x=True)
        dpy.add_loft_limb(name='Char_Leg_R', rings_csv='0.11,0.054,0.056;0.28,0.064,0.066;0.48,0.082,0.084', segments=14, smooth=True, color='#2B3648', pos=(0.088, 0.0, 0.0), roughness=0.72)
        dpy.mirror_part(source_name='Char_Leg_R', new_name='Char_Leg_L', axis='X')
        dpy.add_part(name='Char_Boot_R', kind='cube', pos=(0.088, 0.065, 0.035), size=(0.112, 0.130, 0.205), color='#4A3525', roughness=0.38, mirror_x=True, ground=True)
        # 3-point staging, hero portrait frame & automated QA verification
        # Optional multi-part post-pass: join parts with bake_crevice_ao=True and run visual lint
        dpy.add_lighting_rig(preset='STUDIO_3PT', target='Char_Torso', radius=4.2, height=2.2)
        dpy.frame_camera(name='Hero_Portrait', target='Char_Torso', angle_deg=26.0, elevation_deg=12.0, fill=0.68, fov=40.0, make_active=True)
        dpy.verify_assembly(prefix='Char_')
        dpy.audit_scene(ground_tol=0.05, max_lights=8, auto_fix_floating=True, fix_flat_roughness=True)
    """.trimIndent()

    fun buildRecipeFirstCheatsheetBlock(): String = """
<RECIPE_FIRST_CHEATSHEET>
RULE: Always prefer 1-line high-level recipes and Auto-Parent Root Groups over writing 100+ raw `add_primitive`/`add_cube` calls — target 30–45 clean lines for complete animated scenes.
Top-25 1-Line Recipes:
1. `dpy.spawn_preset_scene(preset, seed, seconds, fps)` — complete 1-line world (`cyberpunk_street`, `cozy_room`, `product_ad`, `sunset_island`, `sci_fi_hangar`)
2. `dpy.setup_stage(sky, seconds, fps, aspect, fog_density, bloom=0.0, clear=True)` — stage + sky + timeline + grading
3. `dpy.add_lighting_rig(preset, target, radius, height)` — curated 3-pt rig (`<= 8` lights)
4. `dpy.apply_palette_theme(theme, prefix_filter, strength)` — 7 color harmony themes
5. `dpy.add_room_shell(prefix, width, depth, height, door_wall, window_wall)` — auto-parented room + openings
6. `dpy.add_furniture_prop(name, kind, pos, rot_y, scale)` — 7 props (`lamp` has 0 extra lights)
7. `dpy.add_building_block(prefix, pos, floors, style, roof, grouped=True)` — styled architecture
8. `dpy.add_street_segment(prefix, pos, length, lamp_count, grouped=True)` — wet asphalt + lamps (0 lights)
9. `dpy.add_vehicle(name, kind, pos, rot_y, wheel_spin_fps)` — 5 vehicles + spinning wheels
10. `dpy.add_nature_cluster(prefix, kind, count, center, radius, seed)` — pine/oak/palm/boulder/bush
11. `dpy.add_stairs_or_bridge(prefix, kind, length, width, height, steps)` — 4 architectural structures
12. `dpy.add_loft_profile(name, profile, segments, twist_deg, taper_x, taper_z)` — universal lathe/loft mesh
13. `dpy.connect_points_beam(name, p1, p2, thickness, shape, sag, segments)` — struts & sagging cables
14. `dpy.add_grid_surface(name, kind, width, depth, amplitude, nx, nz)` — 7 parametric surfaces
15. `dpy.apply_surface_recipe(name, recipe, tint, wear)` — 10 PBR material recipes
16. `dpy.add_product_studio(prefix, target, preset, frame_hero=True)` — curved cyclorama + pedestal + rig
17. `dpy.add_title_card_3d(prefix, text, pos, animate_in=True)` — 3D motion-graphics title card
18. `dpy.add_neon_sign(prefix, style, pos, color, accent_color, flicker=True)` — emissive sign (0 lights)
19. `dpy.add_data_chart_3d(prefix, kind, values, pos, animate_grow=True)` — 4 animated 3D charts
20. `dpy.add_gear_mechanism(prefix, teeth_a, teeth_b, module, rpm)` — meshed counter-rotating gear pair
21. `dpy.add_flock_formation(prefix, kind, formation, count, points)` — animated birds/drones/fish/fireflies
22. `dpy.add_vfx_setpiece(prefix, kind, pos, scale)` — 6 procedural VFX setpieces (0 extra lights)
23. `dpy.animate_exploded_view(root_name, mode, distance, reverse)` — non-destructive assembly explode
24. `dpy.animate_beat_sync(prefix_filter, bpm, mode, amplitude, stagger_frames)` — BPM-locked pulse/bounce
25. `dpy.add_storyboard_shots` / `add_dialogue_cameras` / `add_camera_shake_rig` / `audit_scene(auto_fix_floating=True, fix_flat_roughness=True)`
- Phase 6A Pro Realism & Director Reel UX: `dpy.set_realism_pass(ssao=True, ssao_strength=0.45, ssao_radius=0.6, soft_shadows=True, shadow_softness=1.2, glass_refraction=True)` (Green Screen safe 1:1 WYSIWYG), `dpy.set_glass_water_material(name, kind='glass'|'clear_water'|'frosted_glass'|'ocean'|'crystal', ior=1.45, opacity=0.32, tint='#BAE6FD', reflection=0.75, ripple=0.0)`, `dpy.set_director_reel_mode(preset='9:16_REELS'|'16:9'|'1:1'|'4:5'|'21:9', camera_pip=True, pip_corner='TOP_RIGHT', show_safe_frame=True, show_cut_track=True)`.
- Phase 6B Pro C++17 Mesh & UV Engine: `dpy.optimize_mesh_pro(name='', target_tris=0, target_error=0.01, cache_optimize=True, overdraw_optimize=True, weld_eps=0.0001)` (meshoptimizer simplification + GPU cache/overdraw/fetch), `dpy.unwrap_uv_xatlas(name='', resolution=1024, padding=4, max_chart_area=0.0, normal_seam_weight=4.0)` (xatlas distortion-free UV charts), `dpy.boolean_manifold(target_name='', cutter_name='', mode='DIFFERENCE'|'UNION'|'INTERSECTION', delete_cutter=False)` (watertight 2-manifold CSG).
- Phase 7A Compositional AAA Stylized VFX & Fusion Engine (0 extra lights, Green Screen safe): `dpy.add_aaa_vfx(prefix, kind, pos, target, scale, color, deep_color, start_frame, end_frame, erosion, ground, impact_frames)` (12 archetypes: `energy_wave`, `big_sky_orb`, `grand_blast`, `nuke`, `violet_void`, `space_rock_rain`, `frost_burst`, `golden_aura`, `sky_zapper`, `moon_slash`, `water_serpent`, `tornado_vortex`), `dpy.fuse_aaa_vfx(prefix, kind_a, kind_b, mode='HYBRID_CORE_SHELL'|'CHAIN_SEQUENCE'|'CLASH_COLLISION'|'ELEMENT_SWAP', ...)`, `dpy.set_vfx_erosion(name, enabled, bands=2..4, erosion, scroll_speed, edge_hardness, core_color, mid_color, deep_color, dissolve_start, start_frame, end_frame)`, `dpy.add_impact_frames(frame, dim_frames=1, flash_frames=2, hit_x=0.5, hit_y=0.5, radial_lines=True, safe_mode=False, shake_amp=0.18)`.
</RECIPE_FIRST_CHEATSHEET>
    """.trimIndent()

    fun buildGoldStandardBlueprintsBlock(compactForClipboard: Boolean = false): String = buildString {
        appendLine("<GOLD_STANDARD_BLUEPRINTS>")
        appendLine("```python")
        appendLine(BLUEPRINT_CYBERPUNK_CHASE_PY)
        appendLine("```")
        appendLine()
        appendLine("```python")
        appendLine(BLUEPRINT_COZY_ROOM_PY)
        appendLine("```")
        appendLine()
        appendLine("```python")
        appendLine(BLUEPRINT_PRODUCT_EXPLODED_AD_PY)
        appendLine("```")
        appendLine()
        appendLine("```python")
        appendLine(BLUEPRINT_AAA_VFX_CLASH_PY)
        appendLine("```")
        appendLine()
        if (compactForClipboard) {
            appendLine("# Blueprint 5 — Stylized Character Summary (export Skill .zip for full runnable script):")
            appendLine("# 1) surf_z(dx, dy) ellipsoidal face projection for embedded eyes, brows, and smile tube.")
            appendLine("# 2) Tapered loft torso/pelvis/legs (`add_loft_limb`) + overlapped limbs (`add_limb_between`) + `mirror_part`.")
            appendLine("# 3) Layered hair locks (`create_hair_strand`), SSS skin, contrasting PBR (`0.45`/`0.84`/`0.38`/`0.08`).")
            appendLine("# 4) 3-pt rig (`studio_lighting`/`add_lighting_rig`), `verify_assembly('Char_')`, `audit_scene(...)`.")
        } else {
            appendLine("```python")
            appendLine(BLUEPRINT_PRODUCTION_CHARACTER_PY)
            appendLine("```")
        }
        append("</GOLD_STANDARD_BLUEPRINTS>")
    }

    fun buildCharacterAnatomyAndLayeringBlock(): String = """
<CHARACTER_ANATOMY_AND_LAYERING_RULES>
1. **Organic Silhouette First**: For characters and creatures, prefer `dpy.skin_from_bones(...)` (unified organic mesh) or `dpy.add_loft_limb(..., segments=16, smooth=True)` + `dpy.add_limb_between(...)` + `dpy.create_hair_strand(...)` + `dpy.subdivide_smooth(..., levels=1)` instead of detached blocky spheres or cylinders.
2. **Embedded Stylized Eye & Face Surface-Offset Math (Zero Frog-Eye Bulge)**: Always compute the head's front surface Z as `face_z = head_z + head_size_z * 0.5`. Embed `EyeWhite` halfway inside the head (`eye_white_z = face_z - eye_size_z * 0.35` with flattened `size_z ≈ 0.020m–0.024m`) so only a smooth `0.005m–0.007m` curved sclera dome protrudes; make `EyeIris` and `EyePupil` thin flattened discs (`size_z = 0.006m–0.008m`) hugging `eye_white_front` (`+0.002m` max) — NEVER stack 4 thick spheres forward in side view. Place brows at `face_z + 0.004`, nose base at `face_z` projecting `+0.025m` forward, and ears at `±(head_size_x * 0.5 + 0.004)`. Never place facial features at `z < head_z + head_size_z * 0.48`.
3. **Garment Clearance & Layering (Zero Poke-Through)**: Inner body parts (pelvis, torso, upper thighs) MUST be `0.02m–0.04m` smaller in X and Z than outer garments (tunic, coat, jacket, pants). Never let a pelvis sphere exceed the waist depth of an outer tunic or coat.
4. **Seamless Joint Overlap (Zero Action-Figure Gaps)**: Overlap `add_limb_between` endpoints (`x1,y1,z1` -> `x2,y2,z2`) by `0.02m–0.03m` inside shoulder, elbow, hip, and knee sockets; match upper-arm `r1` smoothly to sleeve/shoulder width; add cuffs/collars to hide seams.
5. **Grounded Prefix Assembly & Safe QA**: Name all parts of a character or vehicle with one shared prefix (`Hero_*`, `Car_*`), keep shoes/wheels resting at `min.y = 0.0`, call `dpy.verify_assembly(prefix='Hero_')`, and finish with `dpy.audit_scene(ground_tol=0.05, max_lights=8, auto_fix_floating=True, fix_flat_roughness=True)` (assembly-safe and stacked-prop-safe).
6. **Thin Curve-Tube Smiles, Brows & Helmet Ridges (Zero Vertical Capsule Bumps)**: `dpy.add_curve_tube(...)` accepts 4-value `x,y,z,r` per point (and auto-scales small curves proportionally when `r` is omitted). Use `add_curve_tube` with `r = 0.004–0.006` for smiles and arched brows, and `r = 0.010–0.014` hugging the dome contour for helmet ridges/ribs. WARNING: `kind='capsule'` is **vertical along Y** — NEVER use vertical `capsule` primitives for horizontal eyebrows or front-to-back helmet ridges (it creates protruding alien bumps).
7. **Stylized Face, Eyelid & Hand Polish**: Add a thin dark upper eyelid arc (`add_curve_tube` with `r=0.0035`) hugging the top rim of `EyeWhite` for lifelike expression; avoid pinched ball-joint shoulder spheres (use a smooth `add_loft_limb` shoulder flare or `dpy.boolean_remesh(..., mode='UNION', smooth_k=0.025)`); build 4 separated tapered fingers + thumb via `add_limb_between` (`r1=0.011`, `r2=0.008`) instead of a single mitten paddle; keep undershirt/V-neck flush inside chest `z` so it never protrudes in side view.
8. **Visual Self-Audit Loop**: When editing an existing scene, inspect `assets/views/00_quad_contact_sheet.jpg` (Front / Side / Back / 3/4 Hero) alongside the Compact Spatial Audit to fix side-view protrusions, seam gaps, and scale errors in one pass.
9. **3D Ellipsoidal Face Surface Math (Zero Side-Profile Protrusion)**: Keep `face_z = head_z + head_size_z * 0.5` as the center-apex anchor (`dx=0, dy=0`, nose bridge/tip). For ANY off-center facial feature (eyes, sockets, brows, cheeks, mouth corners, smile curve points), compute the true curved head surface Z using `surf_z(dx, dy) = head_z + rz * math.sqrt(max(0.0, 1.0 - (dx / rx)**2 - (dy / ry)**2))` where `rx = head_size_x * 0.5`, `ry = head_size_y * 0.5`, `rz = head_size_z * 0.5`. Embed sclera (`surf_z(dx, dy) - eye_size_z * 0.35`) inside a subtle recessed socket and curve lip/mouth corners back along `surf_z(dx, dy)` so side-view silhouettes remain clean and organic.
10. **Head-Count Proportion Dial & 6-Mass Silhouette Hierarchy**: Explicitly choose a head-count proportion scale before placing parts (`4.0–4.5` heads compact/youthful stylized, `5.5–6.5` heads heroic stylized, `7.0–7.5` heads realistic adult). Separate **ribcage/chest mass** and **tapered pelvis/hip mass** (never a wide rectangular diaper-box pelvis) with a natural waist taper and subtle S-curve spine offset; taper thighs and calves organically via `dpy.add_loft_limb(...)` rather than straight vertical pipes.
11. **Articulated Hands, Continuous Cuffs & Layered Hair Locks**: Build a flattened, slightly trapezoidal palm + thumb base + 4 tapered 2-segment slightly curled fingers (`add_limb_between`), never a sphere palm with stiff sausage cylinders. Extend wrists/forearms `0.02m–0.04m` *inside* sleeve cuffs/gloves and ankles inside boots so zero 15mm–250mm air-gaps exist (`DETACHED_ASSEMBLY_PART` = 0). Build hair from a fitted skull base cap + `6–12` directional tapered curved hair locks (`dpy.create_hair_strand(...)` / `dpy.add_curve_tube(...)`) with varied length/sweep — never a single smooth hemisphere bowl.
12. **No-Flat-Color PBR Material Contrast & Multi-Bounce Crevice AO**: Vary roughness across every character/asset (`UNIFORM_PLASTIC_ROUGHNESS` = 0): skin `surface='skin'` (`roughness=0.42–0.55`, `sss=0.25–0.35`, warm shadow tones), matte cloth/fabric `surface='fabric'` (`roughness=0.78–0.92`), leather/boots/belts `surface='leather'` (`roughness=0.35–0.48`), hair satin sheen (`roughness=0.38–0.52`, subtle value shift between base cap and locks), glossy eyes/cornea & polished trim (`roughness=0.06–0.15`, `clearcoat=0.85–1.0`). Join multi-part characters with `dpy.join_parts(..., bake_crevice_ao=True)` (default `True`) so the engine automatically bakes multi-bounce colored crevice, cavity, and inter-part contact AO while protecting eyes/teeth/emissive parts.
13. **Exact Unit-Box Primitive Bounds, Curved Garments & Contoured Feet (Phase 13C)**: `dpy.add_part` and `dpy.add_batch_parts` normalize volumetric primitives (`sphere`, `uv_sphere`, `cylinder`, `cone`, `pyramid`, `torus`, `capsule`) to exact `1×1×1` local bounds so requested `size=(sx, sy, sz)` matches the final world AABB 1:1 (preventing oversized heads from swallowing `surf_z(dx, dy)` facial details); `cube`, `plane`, and `circle` keep legacy bounds. Build curved garments, sleeves, collars, and skirts with `dpy.add_loft_limb(...)` or `dpy.add_curve_tube(...)` instead of flat `kind='cube'` slabs; build contoured wedge/lofted feet and shoes instead of detached bead toes; finish multi-part assemblies with `dpy.join_parts(prefix='...', name='...', bake_crevice_ao=True)` followed by `dpy.lint_scene('visual')`.
14. **SculptField Pro Watertight SDF Sculptor (`dpy.sdf_sculpt`, Phase 14A)**: Generate seamless organic & hard-surface meshes (characters, heads, hands, creatures, rocks, caves, roots) in one watertight call via `dpy.sdf_sculpt(name='Sculpt', ops_csv='kind,op,k,mirrorX,px,py,pz,a[,b,c,d,e];...', resolution=48, smooth_k=0.05, noise_amp=0.0, noise_freq=4.0, roi_csv='', color='#EAB89B', roughness=0.45, metallic=0.0, pos=(0,0,0), bake_crevice_ao=True)`. Supported primitives: `sphere`, `ellipsoid`, `capsule`, `round_cone`, `round_box`, `torus`, `cone`. Combine modes: `union`/`smin`, `sub`, `inter`, `hard`. Set `mirrorX=1` for seamless bilateral limbs/ears/horns, `roi_csv='minX,minY,minZ,maxX,maxY,maxZ'` to concentrate ~2× crack-free detail on faces/hands, and `noise_amp`/`noise_freq` for organic rocks, bark, and roots.
15. **2K Smart PBR Atlas Baker Pro (`dpy.bake_pbr_atlas`, Phase 14B)**: Bake 5 real UV-space PNG textures (`albedo`, OpenGL `+Y` `normal`, `roughness`, `metallic`, `height`) up to `2048×2048` directly onto any mesh via `dpy.bake_pbr_atlas(name='', preset='skin_pro', resolution=1024, color='', secondary_color='', wear=0.35, ao_strength=0.5, detail_scale=4.0, stitch=0.4, high_poly_name='')`. Supports 9 triplanar smart-mask presets (`skin_pro`, `denim_stitch`, `hair_strands`, `leather_wear`, `wood_bark`, `brick_mortar`, `rock_moss`, `terrain_biome`, `brushed_metal`) using geometric curvature, BVH thickness, cavity/crevice AO, optional high-to-low poly BVH normal transfer (`high_poly_name`), auto-fallback UVs if missing, and 8-pixel UV gutter dilation. Use `1024` for fast iteration and `2048` for hero finals; run `dpy.unwrap_uv_xatlas(...)` beforehand for best UV packing.
16. **World & Nature Pro + Cloth V2 Aero + SubD Limit Surface (Phase 14C)**: Generate eroded landscapes with `dpy.erode_terrain(name='Eroded_Terrain', size=24.0, height=5.5, grid=64, droplets=25000, thermal_steps=8, talus_deg=42.0, seed=42, pos=(0,0,0), bake_biome_pbr=False)` (hydraulic droplet + thermal talus-slip erosion, slope/altitude/gully vertex colors, optional 512px `TERRAIN_BIOME` PBR atlas); grow realistic Space-Colonization + Leonardo Pipe-Model (`r^2.5`) trees with `dpy.grow_tree_pro(name='Hero_Tree', species='oak'|'pine'|'banyan'|'willow'|'palm', height=5.5, crown_radius=2.4, trunk_radius=0.28, attractors=220, leaf_density=0.85, seed=42, pos=(0,0,0))` (root flare + banyan aerial roots + willow drape + palm fronds + double-sided foliage); scatter terrain-conforming wind-sway grass via `dpy.add_wind_grass(name='Wind_Grass', terrain_name='', width=14.0, depth=14.0, blades=2000, height=0.35, wind_lean=0.35, seed=42, pos=(0,0,0), animate_wind=True)`. Cloth V2 now applies triangle-normal aerodynamic drag/lift with spatially-varying gusts, and Catmull-Clark SubD limit-surface projection restricts smoothing strictly to interior quad-manifold vertices (`kRem == 0`).
</CHARACTER_ANATOMY_AND_LAYERING_RULES>
    """.trimIndent()

    fun buildRealWorldDimensionsBlock(): String = """
<REAL_WORLD_DIMENSIONS_REF>
Adult Human: 1.75m tall | Stylized Feature-Film Character: 1.25–1.35m tall | Door: 2.10m H × 0.90m W | Table/Desk: 0.75m H | Chair Seat: 0.45m H | Sedan Car: 4.30m L × 1.80m W × 1.45m H | Street Lamp: 4.50m H
</REAL_WORLD_DIMENSIONS_REF>
    """.trimIndent()

    fun buildFluentPipeDslBlock(): String = """
<FLUENT_PIPE_DSL>
Universal, clean-room Fluent Pipe `|` Modeling DSL (exact 1:1 parity on device and JVM; zero hardcoding):
- **Chainable Primitives** (auto-named `_pipe_1`, `_pipe_2`, ... when `name=None`; `segments` auto-clamped to `[6, 48]`): `dpy.box(w, h, d, name=None, pos=(0,0,0), color=None, roughness=None, metallic=None)`, `dpy.sphere(r, segments=24, ...)`, `dpy.cyl(r, h, segments=24, ...)`, `dpy.cone(r, h, segments=24, ...)`, `dpy.torus(r, tube=0.15, segments=24, ...)`, `dpy.pipe(points_csv, radius=None, segments=16, name=None, color=None, roughness=None)` (also `dpy.get(name)` / `dpy.active()`). Legacy name-first form `dpy.box('Name', size=(...), pos=(...))` remains supported.
- **Universal Pipe Operators** (`| op(...)`): `cut(tool, at=None, keep_tool=False, smooth_k=0.0, resolution=40)`, `join(tool, at=None, keep_tool=False, smooth_k=0.0, resolution=40)`, `intersect(tool, keep_tool=False, smooth_k=0.0, resolution=40)` (`smooth_k` auto-clamped `[0.0, 0.35]`, `resolution` auto-clamped `[16, 80]` for Android safety), `on(base=None, gap=0.0)`, `align(axis, anchor='center', value=0.0)`, `mat(color='#38BDF8', roughness=None, metallic=None, emission=0.0, surface='', sss=None, clearcoat=None, bump=None)`, `repair(smooth_angle=60.0)` (C++17 weld, duplicate/non-finite pruning, small hole capping, closed-shell winding fix via `deform_and_clean`), `mirror(axis='x', weld=True, new_name='')` (`weld=True` uses `apply_mirror_weld`; `new_name=` uses `mirror_part`), `smooth(levels=1)` (clamped `[1, 3]` for Android OOM safety), `shift(x, y, z)`, `turn(rx, ry, rz)`, `resize(sx, sy=None, sz=None)`.
- **12 Universal PBR `surface=` Presets** (override any channel with explicit `roughness=`, `metallic=`, `bump=`, `clearcoat=`, `sss=` in `[0.0, 1.0]`): `matte`, `glossy`, `skin`, `fabric`, `leather`, `wood`, `metal`, `brushed_metal`, `ceramic`, `glass`, `rubber`, `stone`.
- **Dual-Mode Functional Fallback**: Every operator also works functionally — e.g. `dpy.cut(base, hole)`, `dpy.join(a, b)`, `dpy.on(part, base)`, `dpy.align(part, 'y', dpy.MIN, 0.0)`, `dpy.mat(base, '#EF4444', surface='ceramic', clearcoat=0.95)`, `dpy.repair(base, smooth_angle=60.0)` — so scripts remain reliable across varied prompting styles.
- **Bare Semantic Constants**: `dpy.TOP`, `dpy.BOTTOM`, `dpy.SIDES`, `dpy.VERTICAL`, `dpy.RIM`, `dpy.MIN`, `dpy.CENTER`, `dpy.MAX` resolve identically to lowercase strings (`'top'`, `'min'`, etc.).
- **Standard Python Safety**: Integer bitwise OR (`3 | 4 == 7`), set OR, and dict OR remain unchanged; pipe `|` triggers only on `_DpyHandle | _DpyPipeOp`.
- **Universal Example**: `part = dpy.box(2.0, 0.4, 1.2) | dpy.cut(dpy.cyl(0.2, 0.8), at=[(-0.5, 0.0, 0.0), (0.5, 0.0, 0.0)], smooth_k=0.03) | dpy.repair() | dpy.mat('#3B82F6', surface='brushed_metal') | dpy.align('y', dpy.MIN, 0.0)`
</FLUENT_PIPE_DSL>
    """.trimIndent()

    fun buildTwoModeWorkflowAndContractsBlock(): String = """
<TWO_MODE_WORKFLOW_AND_CONTRACTS>
Universal Two-Mode AI Workflow + Transactional Safety Contracts (works for ANY 3D subject):
- **Mode A (Exact-Spec Parametric Part/Assembly)**: Build parametrically with Fluent Pipe `|`, wrap risky edits in `dpy.checkpoint('safe')`, and verify with `dpy.assert_grounded(part, tol=0.05, rollback_tag='safe')`, `dpy.assert_clearance(a, b, min_gap=0.02, rollback_tag='safe')`, `dpy.assert_connected(rollback_tag='safe')`, and `dpy.lint_scene('strict', fail_on_error=True)`. Any failed contract auto-rolls back to the named checkpoint with exact metric delta.
- **Mode B (Creative / Multi-Part / Character / Scene)**: Build in clean layered passes, inspect `00_quad_contact_sheet.jpg` plus `dpy.lint_scene('visual')` (silent 0-token output when clean), then fix the top 2–3 silhouette, grounding, or clearance defects in one focused refinement pass.
- **Manual Recovery**: Call `dpy.rollback('safe')` at any point to discard speculative geometry and restore the exact prior snapshot.
- **6-Pass Senior-Artist Production Pipeline**:
  1. **Pass 1 — Plan & Proportions**: Pick target scale/head-count, silhouette mass hierarchy, and palette contrast before spawning primitives.
  2. **Pass 2 — Organic Primary Forms**: Build tapered torso, limbs, and hero silhouettes via `add_loft_limb`, `add_loft_profile`, `skin_from_bones`, `add_curve_tube`, or Fluent Pipe `|` (`smooth_k` unions/cuts) — avoid `>= 8` raw low-poly primitives (`PRIMITIVE_ONLY_ASSEMBLY`).
  3. **Pass 3 — Secondary Anatomy & Seamless Joins**: Overlap every joint (`0.02m–0.04m`), anchor off-center facial features via `surf_z(dx, dy)`, add layered hair strands, collars, cuffs, and curled hands.
  4. **Pass 4 — Contrasting PBR Lookdev & Multi-Bounce AO**: Assign distinct roughness/SSS/metallic/clearcoat per material group (`skin`, `fabric`, `leather`, `metal`, `glossy`), then run `dpy.join_parts(..., bake_crevice_ao=True)` when unifying characters.
  5. **Pass 5 — 3-Point Rim/Fill Staging**: Key light + cool/sky fill + subtle rim light separating silhouette from background (`total lights <= 8`, `bloom=0.0`).
  6. **Pass 6 — Automated QA & Self-Audit Gate**: Run `dpy.lint_scene('visual')` (or `'strict'` for Mode A) and `dpy.audit_scene(...)` to confirm zero `BAD_NORMALS`, `DETACHED_ASSEMBLY_PART`, `UNIFORM_PLASTIC_ROUGHNESS`, `PRIMITIVE_ONLY_ASSEMBLY`, or `SYMMETRY_DRIFT` before delivery.
</TWO_MODE_WORKFLOW_AND_CONTRACTS>
    """.trimIndent()

    fun buildProcedural2DTo3DAndRegionsBlock(): String = """
<PROCEDURAL_2D_TO_3D_AND_REGIONS>
Universal 2D Sketch -> Watertight 3D Builders & Semantic Region Modifiers (zero hardcoding; exact 1:1 device & JVM parity):
- **2D Sketch Helpers** (pure `(x, z)` contour lists, clamped for mobile safety): `dpy.rect2d(w, d, cx=0.0, cz=0.0)`, `dpy.circle2d(r, segments=24, cx=0.0, cz=0.0)` (`segments` `[8, 48]`), `dpy.slot2d(length, width, segments=16)`, `dpy.poly2d(sides=6, r=0.5, cx=0.0, cz=0.0)` (`sides` `[3, 48]`).
- **Chainable 3D Builders** (return `_DpyHandle`, accept `name=None, pos=(0,0,0), color='#94A3B8', roughness=..., metallic=..., surface=''`):
  - `dpy.extrude2d(points_2d, depth=0.2, holes=None, bevel=0.0, ...)` — watertight extrusion with hole bridging, ear-clipping (`<= 256` verts), and optional chamfer bevel.
  - `dpy.revolve(profile_rz, segments=24, ...)` — watertight surface of revolution with auto end-caps (`segments` `[8, 48]`).
  - `dpy.sweep(profile_2d, path_3d, closed=False, ...)` — twist-free rotation-minimizing parallel-transport 3D sweep.
  - `dpy.gear(teeth=16, module=0.05, height=0.12, bore=0.0, ...)` — spur gear with optional bore (`teeth` `[6, 96]`).
  - `dpy.thread(r_minor=0.08, r_major=0.10, pitch=0.04, turns=6, segments=24, ...)` — watertight helical V-thread ridge (`turns` `[1, 24]`, `segments` `[8, 48]`).
- **Semantic Region Modifiers** (pipe `|` AND functional): `| dpy.bevel_region(dpy.TOP, 0.03)` (`dpy.TOP`/`dpy.BOTTOM`/`dpy.SIDES`/`dpy.RIM`), `| dpy.inset_region(dpy.TOP, 0.08, depth=-0.04)`.
- **Example**: `dpy.gear(16, 0.05, 0.12, bore=0.1) | dpy.mat('#94A3B8', surface='brushed_metal') | dpy.align('y', dpy.MIN, 0.0) | dpy.repair()`
</PROCEDURAL_2D_TO_3D_AND_REGIONS>
    """.trimIndent()

    fun buildStudioLookdevAndVerificationDirectorBlock(): String = """
<STUDIO_LOOKDEV_AND_VERIFICATION_DIRECTOR>
Universal 4-Step Studio Pipeline for High Pass@1 Quality (zero hardcoding; scales from miniature props to architecture):
1. **Proportion Blueprint**: Establish overall world bounds and ground contact plane (`y = 0`) before spawning parts.
2. **Build + Material + Repair**: Chain Fluent Pipe `|` DSL, 2D->3D builders (`extrude2d`, `revolve`, `sweep`, `gear`, `thread`), OpenPBR `surface=` presets, semantic modifiers (`bevel_region`, `inset_region`), and `dpy.repair()`.
3. **1-Line Studio Lookdev & Auto Framing**:
   - `dpy.studio_lighting(preset='product_softbox', intensity=1.0, replace_all=False)` — 6 auto-scaled rigs: `'three_point'`, `'product_softbox'`, `'dramatic_rim'`, `'outdoor_sun'`, `'architectural'`, `'clay_inspect'`. Scales distance and range dynamically to the scene's world bounding radius (max 8 lights).
   - `dpy.auto_frame(target=None, angle='three_quarter', lens_mm=50.0, fill=0.72)` — frames target (or full scene) with 35mm full-frame focal-length FOV conversion (`18..135mm`) across 6 angles: `'three_quarter'`, `'front'`, `'side'`, `'back'`, `'top_iso'`, `'low_hero'`. Activates `Studio_Hero_Cam`.
4. **Verification Gate**: Wrap edits with `dpy.checkpoint('safe')`, then run `dpy.lint_scene('strict')` and `dpy.lookdev_audit()` (verifies `1..8` lights, active camera, and clip planes) before finishing.
</STUDIO_LOOKDEV_AND_VERIFICATION_DIRECTOR>
    """.trimIndent()

    fun buildOfflinePathTraceStudioRenderBlock(): String = """
<OFFLINE_PATHTRACE_STUDIO_RENDER>
Offline multi-threaded CPU PBR path tracer for physically based studio stills (global illumination, soft area-light shadows, metallic/clearcoat GGX reflections, glass refraction, 3-pass edge-preserving denoiser, AgX tone mapping):
- **API**: `dpy.render_pathtrace(width=640, height=360, samples=24, bounces=4, denoise=True, exposure=1.0, out='')`
- **Safe Clamps**: `width`/`height` in `[64, 1280]`, `samples` in `[4, 64]`, `bounces` in `[1, 6]`, `exposure` in `[0.1, 8.0]`.
- **Glass Tip**: Any mesh using `surface='glass'` (`roughness <= 0.08`, `clearcoat >= 0.85`, `metallic <= 0.05`) or `opacity < 0.95` automatically enables dielectric transmission and refraction.
- **Studio Finishing Recipe**:
  `dpy.studio_lighting('product_softbox')`
  `dpy.auto_frame(angle='three_quarter', lens_mm=50)`
  `dpy.render_pathtrace(width=640, height=360, samples=24, bounces=4, denoise=True)`
</OFFLINE_PATHTRACE_STUDIO_RENDER>
    """.trimIndent()

    fun buildUniversalIndustryFormatsBlock(): String = """
<UNIVERSAL_INDUSTRY_FORMATS>
Offline 3D interoperability for importing external assets and exporting AR / 3D-printing packages:
- `dpy.import_fbx(path, scale=1.0, name_prefix='')` — imports Binary & ASCII `.fbx` meshes converted to right-handed Y-up meters with triangulated faces, smooth normals, UVs, and PBR surface factors (`baseColor`, `roughness`, `metallic`).
- `dpy.export_usdz(path)` — exports uncompressed (`STORED`), 64-byte aligned `.usdz` AR archive containing `scene.usda` (`upAxis = "Y"`, `metersPerUnit = 1.0`) and `UsdPreviewSurface` PBR materials.
- `dpy.export_3mf(path, unit='millimeter')` — exports multi-object ISO/IEC 25422 `.3mf` 3D-printing package (`'millimeter'`, `'centimeter'`, `'meter'`, `'inch'`) with sRGB `<basematerials>` ready for any slicer.
</UNIVERSAL_INDUSTRY_FORMATS>
    """.trimIndent()

    fun buildCreasedSubdivisionBlock(): String = """
<CREASED_SUBDIVISION_SURFACES>
Offline C++17 creased Catmull-Clark subdivision engine (OpenSubdiv 3.8 Chaikin semi-sharp creasing + OpenUSD smooth triangle rule `0.470` + exact limit-surface stencil projection):
- **Pipe Mode**: `part | dpy.subdiv_crease(levels=2, crease=0.75, angle_deg=35.0, limit_surface=True)` — auto-quadifies coplanar triangles, preserves crisp or chamfered hard edges, and projects vertices onto the exact mathematical limit surface for ultra-smooth silhouettes at low mobile triangle budgets.
- **Region Mode**: `part | dpy.subdiv_crease(levels=2, crease=0.95, region=dpy.RIM)` — creases only a semantic region (`dpy.TOP`, `dpy.BOTTOM`, `dpy.SIDES`, `dpy.VERTICAL`, or `dpy.RIM`) while smoothly rounding all remaining edges.
- **Functional Mode**: `dpy.subdiv_crease(part, levels=2, crease=0.8)` or `dpy.subdiv_crease('PartName', levels=1, crease=0.9, region=dpy.TOP, limit_surface=True)`.
- **Topology Tip**: Always chain `| dpy.repair()` before `| dpy.subdiv_crease(...)` on complex boolean meshes so edges are welded and outward-wound.
- **Safe Clamps**: `levels` in `[1, 3]`, `crease` in `[0.0, 1.0]`, `angle_deg` in `[5.0, 175.0]`, max `120,000` output triangles.
</CREASED_SUBDIVISION_SURFACES>
    """.trimIndent()

    fun buildProceduralArraysScatterBlock(): String = """
<PROCEDURAL_ARRAYS_SCATTER_AND_DEFORM>
Offline universal procedural instancing, Poisson-disk surface scattering, and 1-line deform pipe operators:
- **Linear / Spiral Array**: `part | dpy.array_linear(count=6, offset=(1.2, 0.3, 0.0), rot_step=(0.0, 20.0, 0.0), scale_step=(1.0, 1.0, 1.0), merge=True)` — repeats any mesh (cap `200` instances, `150,000` merged tris). Pass `merge=False` for separate sibling nodes.
- **Radial / Polar Array**: `part | dpy.array_radial(count=8, radius=1.0, axis='y', sweep_deg=360.0, align_radial=True, merge=True)` — distributes evenly around `x`, `y`, or `z` for spokes, bolts, columns, or arches.
- **3D Grid Array**: `part | dpy.array_grid(nx=3, ny=2, nz=3, spacing=(1.0, 1.0, 1.0), centered=True, merge=True)` — populates a centered or origin-anchored lattice (capped at `200` instances).
- **Poisson-Disk Surface Scatter**: `dpy.scatter_surface(host, instance, count=24, min_dist=0.25, max_slope_deg=45.0, align_normal=True, scale_range=(0.8, 1.2), seed=42, merge=True)` — area-weighted triangle sampling with minimum-distance rejection, slope filter from `+Y`, normal alignment, random yaw, and deterministic seeding; returns a handle for further piping (`| dpy.mat(...)`).
- **Simple Deform Pipe Ops**: `part | dpy.bend(45.0, axis='y')`, `part | dpy.taper(0.3, axis='y')`, `part | dpy.twist(90.0, axis='y')` (also work functionally as `dpy.bend(part, 45.0, axis='y')`).
</PROCEDURAL_ARRAYS_SCATTER_AND_DEFORM>
    """.trimIndent()

    fun buildStudioAnimationBlock(): String = """
<STUDIO_ANIMATION_AND_SECONDARY_MOTION>
Universal 1-line animation rigs for looping showcases, orbital cameras, and physically damped secondary follow-through:
- **360° Studio Turntable**: `part | dpy.turntable(seconds=4.0, turns=1.0, axis='y', ease='linear', fps=30, start_frame=0)` (also functional: `dpy.turntable(part, seconds=4.0, turns=1.0)`) — bakes 5 clean evenly spaced rotation keyframes around `x`, `y`, or `z` (`ease='linear'` or `'ease_in_out'`).
- **Cinematic Camera Orbit**: `dpy.camera_orbit(target=None, seconds=5.0, sweep_deg=360.0, elevation_deg=22.0, lens_mm=50.0, fill=0.72, dolly_zoom=0.0, fps=30, start_frame=0)` — computes exact world bounding sphere of `target` (or full visible scene), activates `Studio_Hero_Cam`, clamps above floor, unwraps look-at yaw continuously (zero snap flips), and supports push-in (`dolly_zoom=-0.25`) or pull-out (`+0.25`).
- **Secondary Spring Follow-Through**: `dpy.spring_follow(leader, follower, stiffness=18.0, damping=4.5, seconds=4.0, fps=24, start_frame=0)` — runs a 4x sub-stepped semi-implicit 2nd-order spring-damper solver preserving the follower's rest offset while baking natural lag and overshoot.
- **Safe Clamps**: `seconds` in `[0.5, 30.0]`, `fps` in `[12, 60]`, `turns` in `[-10.0, 10.0]`, `stiffness` in `[1.0, 200.0]`, `damping` in `[0.2, 50.0]`, max `360` baked frames per call.
</STUDIO_ANIMATION_AND_SECONDARY_MOTION>
    """.trimIndent()

    fun buildFilmDirectorBlock(): String = """
<PIXAR_FILM_DIRECTOR_AND_12_PRINCIPLES>
Universal multi-shot film sequencer and 12-principles character animation pipeline (pipe or functional):
- **Multi-Shot Film Sequencer**: `dpy.shot_list(shots, fps=24, start_frame=0, clear_existing=True)` — up to `24` cuts. Each dict accepts `name`, `frames` (or `seconds`), `lens_mm` (36mm gate -> vertical FOV), `roll_deg`, `cam_start`/`cam_end`, `look_start`/`look_end`, `target`, `angle_deg`, `elevation_deg`, `dolly`, `blend_frames`, `ease`.
- **Volume-Preserving Squash & Stretch**: `obj | dpy.squash_stretch(seconds=1.0, squash=0.75, stretch=1.28, anticipation=0.18, cycles=1, ground_lock=True)` — maintains exact unit volume (`sx = sz = 1/sqrt(sy)`) with floor contact compensation.
- **Anticipation -> Arc -> Overshoot -> Settle**: `obj | dpy.animate_arc(to=(x, y, z), seconds=1.5, arc_height=1.2, anticipation=0.15, overshoot=0.12, bank_deg=10.0, auto_squash=True)` (or `delta=(dx, dy, dz)`).
- **Seeded Living Idle**: `obj | dpy.living_idle(seconds=4.0, breath_amp=0.025, sway_deg=2.5, cycle_sec=2.6, seed=1)` — continuous breathing scale, vertical bob, and deterministic harmonic sway.
- **6-Line Short Film Recipe**:
  `hero = dpy.sphere(0.4, 24, name='Hero') | dpy.subdiv_crease(levels=1, crease=0.6) | dpy.align('y', dpy.MIN, 0.0)`
  `hero | dpy.living_idle(seconds=2.0, seed=7) | dpy.animate_arc(delta=(2.2, 0.0, 0.0), seconds=1.6, arc_height=1.4)`
  `dpy.studio_lighting('three_point')`
  `dpy.shot_list([{'name':'Wide','target':hero,'lens_mm':24,'frames':36},{'name':'Med','target':hero,'lens_mm':50,'frames':36},{'name':'CU','target':hero,'lens_mm':85,'roll_deg':6,'frames':24}], fps=24)`
</PIXAR_FILM_DIRECTOR_AND_12_PRINCIPLES>
    """.trimIndent()

    fun buildMultiPartJoinAutoRigBlock(): String = """
<UNIVERSAL_MULTI_PART_JOIN_AND_AUTORIG>
Universal multi-part mesh joining and full-assembly auto-rigging (works for any humanoid, quadruped, bird, snake, dragon, octopus, robot, vehicle, or prop assembly):
- **Join Multi-Part Mesh**: `dpy.join_parts(parts=None, prefix=None, name='Joined_Mesh', exclude=None, keep_originals=False, weld_tol=0.0, center_pivot_ground=True)` — merges all matching mesh nodes into one world-flattened mesh while preserving per-vertex RGB colors, fixing negative-scale mirrored winding, optionally grounding the pivot at `Y=0` centered in X/Z, and welding duplicate seam vertices without merging across color or hard-normal seams.
- **Auto-Rig Full Multi-Part Assembly**: `dpy.auto_rig_assembly(parts=None, prefix=None, name='Rigged_Model', template='HUMAN', voxel_res=40, exclude=None, keep_originals=False, weld_tol=0.0)` — joins the matching parts into one grounded assembly, fits the chosen skeleton template (`HUMAN`, `QUADRUPED`, `BIRD`, `SNAKE`, `DRAGON`, `OCTOPUS`), binds geodesic voxel skin weights (`voxel_res` in `[16, 64]`), and enables Dual Quaternion Skinning.
- **2-Line Example**: `rigged = dpy.auto_rig_assembly(prefix='Hero_', name='Hero_Rig', template='HUMAN', exclude=['Prop', 'Tool'])` then `dpy.verify_rig(node_name='Hero_Rig')`.
</UNIVERSAL_MULTI_PART_JOIN_AND_AUTORIG>
    """.trimIndent()

    fun buildFewShotExamplesBlock(): String = """
<FEW_SHOT_EXAMPLES>
# Example 1 — Safe Defaults & Flat Loops
# ✅ DO:
def spawn_row(names=None, y=0.0):
    items = names if names is not None else ['Crate_A', 'Crate_B']
    for idx, label in enumerate(items):
        dpy.add_primitive(kind='cube', name=label, x=idx * 2.0, y=y, z=-3.0, color='#94A3B8')
# ❌ DON'T: def spawn_row(names=[]): ...  # Mutable [] default breaks PocketPy signature safety

# Example 2 — Explicit Keyword Coordinates & Sightline Discipline
# ✅ DO:
dpy.add_house(name='Village_Hut', width=4.0, depth=3.5, height=2.6, x=-5.0, y=0.0, z=-6.0)
dpy.add_camera_shot(start_frame=0, end_frame=90, cam_x=3.0, cam_y=2.0, cam_z=6.5, target_x=0.0, target_y=1.1, target_z=0.0, fov=42.0)
# ❌ DON'T: dpy.add_house('Village_Hut', -5.0, 0.0, -6.0)  # Positional args hit width/depth/height!

# Example 3 — Real World Translation + Easing + Secondary Overlap
# ✅ DO:
dpy.add_character(name='Hero', style='desi_hero', x=-3.0, y=0.0, z=0.0)
dpy.walk_to_target(name='Hero', target_x=2.5, target_z=0.5, style='NORMAL', start_frame=0, end_frame=90)
dpy.set_facial_expression(node_name='Hero', preset='SMILE', weight=0.85, auto_blink=True)
dpy.add_spring_bone(node_name='Hero', bone_name='Head', stiffness=0.45, damping=0.25, gravity=0.25)
dpy.set_keyframe_easing(name='Hero', frame=0, easing='EASE_IN_OUT')
# ❌ DON'T: dpy.apply_preset(name='Hero', preset_id='fb_walk', start_frame=0, duration=90)  # Walks in place without moving!

# Example 4 — Modular 3D Part Assembly & Audit
# ✅ DO:
dpy.add_loft_limb(name='Mech_Torso', rings_csv='0.8,0.22,0.16;1.2,0.28,0.20;1.4,0.14,0.12', segments=14, smooth=True, color='#38BDF8')
dpy.add_limb_between(name='Mech_Arm_R', x1=0.26, y1=1.28, z1=0.0, x2=0.56, y2=0.92, z2=0.0, r1=0.07, r2=0.05, color='#94A3B8')
dpy.mirror_part(source_name='Mech_Arm_R', new_name='Mech_Arm_L', axis='X')
dpy.verify_assembly(prefix='Mech_')
# ❌ DON'T: dpy.sculpt_brush(name='Mech_Torso', brush='INFLATE')  # Hallucinated! Use dpy.sculpt_stroke(...) or dpy.sculpt_path(...) instead.

# Example 5 — Compact Animated Night Scene (Recipe-First, 1.0x Lights, bloom=0.0, Y=0 Flush)
import dpy
dpy.setup_stage(sky='NIGHT_MOON', seconds=5.0, fps=30, aspect='16:9', fog_density=0.015, fog_height=6.0, fog_color='#0F1E2E', bloom=0.0, vignette=0.22, key_light_color='#93C5FD', key_light_intensity=0.85, clear=True)
dpy.add_part(name='Ground', kind='plane', pos=(0.0, 0.0, 0.0), size=(24.0, 1.0, 24.0), color='#1E293B', roughness=0.92)
dpy.add_part(name='Cabin_Wall', kind='cube', pos=(0.0, 1.2, -5.0), size=(4.0, 2.4, 3.0), color='#5C4033', roughness=0.88)
dpy.add_part(name='Cabin_Window_R', kind='cube', pos=(1.1, 1.3, -3.48), size=(0.7, 0.7, 0.06), color='#FDE68A', emission=2.2, emission_color='#FBBF24', mirror_x=True)
dpy.add_batch_parts(prefix='Crate', specs='A,-2.8,0.35,-2.5,0.7,0.7,0.7,#8B5A2B;B,2.8,0.25,-2.2,0.5,0.5,0.5,#6B4423')
dpy.add_styled_row(prefix='Fence', count=5, start=(-4.0, 0.45, -1.5), step=(2.0, 0.0, 0.0), kind='cube', size=(0.18, 0.9, 0.18), color='#4B3621', roughness=0.9)
dpy.add_light(kind='POINT', name='Lantern_Warm', x=0.0, y=2.0, z=-2.8, color='#FDBA74', intensity=1.0, radius=10.0)
dpy.add_camera_move(name='Night_Shot', start_pos=(4.5, 2.4, 7.5), end_pos=(2.0, 1.9, 5.2), target='Cabin_Wall', start_frame=0, end_frame=150, fov=42.0, easing='EASE_IN_OUT', make_active=True)

# Example 6 — Recipe-First Animated Hero Showcase (5-Step Agent Pipeline: Stage -> Block -> Detail -> Animate -> Audit)
import dpy
# 1. Stage
dpy.setup_stage(sky='GOLDEN_HOUR', seconds=4.0, fps=30, aspect='16:9', bloom=0.0, vignette=0.18, key_light_color='#FFE4B5', key_light_intensity=1.0, clear=True)
# 2. Block (Y=0 flush)
dpy.add_part(name='Ground', kind='plane', pos=(0.0, 0.0, 0.0), size=(20.0, 1.0, 20.0), color='#334155', roughness=0.9)
dpy.add_part(name='Pedestal', kind='cylinder', pos=(0.0, 0.25, 0.0), size=(2.2, 0.5, 2.2), color='#475569', metallic=0.2, roughness=0.55)
dpy.add_part(name='Hero_Crystal', kind='icosphere', pos=(0.0, 1.6, 0.0), size=(0.9, 1.4, 0.9), color='#38BDF8', metallic=0.15, roughness=0.15, emission=1.2, emission_color='#0EA5E9', facet=0.04)
# 3. Detail (mirrored accents + mobile prep)
dpy.add_part(name='Fin_R', kind='cube', pos=(0.75, 1.2, 0.0), size=(0.25, 0.7, 0.12), color='#94A3B8', metallic=0.75, roughness=0.3, mirror_x=True, parent='Hero_Crystal')
dpy.prepare_game_ready(name='Pedestal', target_tris=8000, uv_res=1024, target_height=0.5)
# 4. Animate (1-line loop + 360 turntable camera)
dpy.animate_prop_loop(name='Hero_Crystal', mode='spin', axis='y', start_frame=0, end_frame=120, cycles=2.0)
dpy.animate_prop_loop(name='Hero_Crystal', mode='bob', amplitude=0.18, start_frame=0, end_frame=120, cycles=2.0)
dpy.setup_turntable(name='Hero_Orbit', target='Hero_Crystal', radius=5.2, height=1.6, start_frame=0, end_frame=120, fov=42.0, make_active=True)
# 5. Audit
dpy.audit_scene(ground_tol=0.05, max_lights=8)

# Example 7 — 1-Line City & Hero Reel (Phase 3 Ultimate Recipes, 12 lines total)
import dpy
dpy.setup_stage(sky='NIGHT_MOON', seconds=7.5, fps=30, aspect='16:9', bloom=0.0, vignette=0.18, clear=True)
dpy.add_street_segment(prefix='MainSt', pos=(0.0, 0.0, 0.0), length=26.0, road_width=6.0, sidewalk_width=2.0, lamp_count=4, wet_roughness=0.22)
dpy.add_building_block(prefix='Tower_L', pos=(-8.0, 0.0, -4.0), width=6.5, depth=6.0, floors=5, floor_height=3.0, lit_ratio=0.55, seed=7)
dpy.add_building_block(prefix='Tower_R', pos=(8.0, 0.0, -5.0), width=6.0, depth=6.0, floors=4, floor_height=3.0, lit_ratio=0.45, seed=11)
dpy.add_arch_or_frame(prefix='Gate', width=4.2, height=3.6, pos=(0.0, 0.0, -7.0), arch_segments=8)
dpy.add_part(name='Hero_Pedestal', kind='cylinder', pos=(0.0, 0.0, 0.0), size=(1.8, 0.6, 1.8), color='#475569', ground=True)
dpy.add_part(name='Hero_Orb', kind='sphere', pos=(0.0, 2.0, 0.0), size=(0.9, 0.9, 0.9), color='#38BDF8', emission=1.4, emission_color='#0EA5E9')
dpy.place_relative(child='Hero_Orb', target='Hero_Pedestal', relation='on_top', gap=0.15)
dpy.add_lighting_rig(preset='NEON_CYBER', target='Hero_Orb', radius=6.0, height=4.0)
dpy.frame_camera(name='Hero_Frame', target='Hero_Orb', angle_deg=28.0, elevation_deg=16.0, fill=0.65, make_active=True)
dpy.add_storyboard_shots(target='Hero_Orb', shots='wide,closeup,orbit', seconds_per_shot=2.5)
dpy.audit_scene(ground_tol=0.05, max_lights=8, auto_fix_floating=True)
</FEW_SHOT_EXAMPLES>
    """.trimIndent()

    fun buildWorkflowRecipesBlock(): String = """
<A_TO_Z_WORKFLOW_RECIPES>
- 5-STEP AGENT PIPELINE (`1. Stage -> 2. Block -> 3. Detail -> 4. Animate -> 5. Audit`):
  (1) `setup_stage` + `add_lighting_rig` (sky/timeline/fog/3-pt rig) -> (2) `add_part(..., ground=True)` / `add_batch_parts` / `add_styled_row` / `add_radial_ring` / `add_street_segment` / `add_building_block` / `add_arch_or_frame` / `add_scatter_zone` -> (3) `place_relative` + PBR/Vault materials + `mirror_x=True` + `prepare_game_ready` -> (4) `animate_prop_loop` + `frame_camera` / `add_camera_move` / `setup_turntable` / `add_storyboard_shots` -> (5) `audit_scene(ground_tol=0.05, max_lights=8, auto_fix_floating=True)`.
- Compact High-Level Recipes (52 total, 285 APIs): `spawn_preset_scene`, `setup_stage`, `add_part(..., ground=True)`, `add_batch_parts`, `add_styled_row`, `place_relative`, `add_radial_ring`, `add_scatter_zone`, `add_arch_or_frame`, `add_building_block(style=, roof=, grouped=True)`, `add_street_segment(grouped=True)`, `add_lighting_rig`, `frame_camera`, `add_camera_move`, `setup_turntable`, `add_storyboard_shots(tracking_mode='STATIC'|'FOLLOW')`, `add_camera_shake_rig`, `add_dialogue_cameras`, `animate_prop_loop`, `prepare_game_ready`, `audit_scene(auto_fix_floating=True, fix_flat_roughness=True)`, Phase 4A+4B: `add_room_shell`, `add_furniture_prop`, `add_vehicle`, `choreograph_character`, `apply_palette_theme`, `add_nature_cluster`, `add_loft_profile`, `connect_points_beam`, `add_grid_surface`, `apply_surface_recipe`, `add_secondary_overlap`, `add_product_studio`, `add_title_card_3d`, `add_vfx_setpiece`, `add_stairs_or_bridge`, Phase 5: `animate_exploded_view`, `add_data_chart_3d`, `animate_beat_sync`, `add_flock_formation`, `add_gear_mechanism`, `add_neon_sign`, Phase 6A: `set_realism_pass`, `set_glass_water_material`, `set_director_reel_mode`, Phase 6B: `optimize_mesh_pro`, `unwrap_uv_xatlas`, `boolean_manifold`, plus Phase 7A: `add_aaa_vfx`, `fuse_aaa_vfx`, `set_vfx_erosion`, `add_impact_frames`, Phase 14A: `sdf_sculpt`, Phase 14B: `bake_pbr_atlas`, and Phase 14C: `erode_terrain`, `grow_tree_pro`, `add_wind_grass`.
- Phase 4A+4B+5+6A+6B+7A World, Motion Graphics, Pro Realism, Director Reel, Mesh/UV & AAA VFX Workflows:
  * 1-Line Worlds & Interiors: `dpy.spawn_preset_scene(preset='cyberpunk_street'|'cozy_room'|'product_ad'|'sunset_island'|'sci_fi_hangar')` or `dpy.add_room_shell(...)` + `dpy.add_furniture_prop(...)` (0 extra point lights).
  * Vehicles, Choreography & Dialogue: `dpy.add_vehicle(..., wheel_spin_fps=2.0)` + `dpy.choreograph_character(...)` + `dpy.add_storyboard_shots(tracking_mode='FOLLOW')` + `dpy.add_dialogue_cameras(speaker_a, speaker_b)` (180-deg rule) + `dpy.add_camera_shake_rig(preset='handheld'|'vehicle'|'impact'|'earthquake'|'idle_breathing')`.
  * Motion Graphics, Clockwork, Charts & VFX: `dpy.add_data_chart_3d(kind='bar'|'line_ribbon'|'pie_ring'|'radial_equalizer')`, `dpy.animate_exploded_view(root_name, mode='spherical'|'y_axis'|'axial', reverse=False)`, `dpy.animate_beat_sync(bpm=120, mode='pulse_scale'|'bounce'|'emissive_flash')`, `dpy.add_flock_formation(kind='birds'|'drones'|'fish'|'fireflies', formation='v_wedge'|'cloud'|'column')`, `dpy.add_gear_mechanism(teeth_a=12, teeth_b=18, rpm=20.0)`, `dpy.add_neon_sign(style='frame_bar'|'arrow'|'open_box'|'cyber_arch', flicker=True)` (0 extra point lights), `dpy.add_vfx_setpiece(...)` (0 extra point lights).
  * Pro Realism & Social Reel Director UX (Phase 6A): `dpy.set_realism_pass(ssao=True, ssao_strength=0.45, ssao_radius=0.6, soft_shadows=True, shadow_softness=1.2, glass_refraction=True)` (1:1 WYSIWYG, bypassed in `#00FF00` Green Screen), `dpy.set_glass_water_material(name, kind='glass'|'clear_water'|'frosted_glass'|'ocean'|'crystal', ior=1.45, opacity=0.32, tint='#BAE6FD', reflection=0.75, ripple=0.0)`, `dpy.set_director_reel_mode(preset='9:16_REELS'|'16:9'|'1:1'|'4:5'|'21:9', camera_pip=True, pip_corner='TOP_RIGHT', show_safe_frame=True, show_cut_track=True)`.
  * Pro C++17 Mesh & UV Engine (Phase 6B): `dpy.optimize_mesh_pro(name='', target_tris=0, target_error=0.01, cache_optimize=True, overdraw_optimize=True, weld_eps=0.0001)` (meshoptimizer attribute-aware LOD + GPU cache/overdraw/fetch), `dpy.unwrap_uv_xatlas(name='', resolution=1024, padding=4, max_chart_area=0.0, normal_seam_weight=4.0)` (xatlas UV parameterization & packing), `dpy.boolean_manifold(target_name='', cutter_name='', mode='DIFFERENCE'|'UNION'|'INTERSECTION', delete_cutter=False)` (exact watertight 2-manifold CSG booleans).
  * Compositional AAA Stylized VFX & Fusion (Phase 7A): `dpy.add_aaa_vfx(prefix, kind, pos, target, ...)` (12 archetypes, 5-stage keyframes, 3-tone dual-mask erosion, C++17 particles `STREAKS`/`SHOCKWAVE_RING`/`DEBRIS_ROCKS`/`LOOSE_WISPS`, 0 extra lights), `dpy.fuse_aaa_vfx(prefix, kind_a, kind_b, mode='HYBRID_CORE_SHELL'|'CHAIN_SEQUENCE'|'CLASH_COLLISION'|'ELEMENT_SWAP', ...)`, `dpy.set_vfx_erosion(...)`, `dpy.add_impact_frames(frame, dim_frames, flash_frames, hit_x, hit_y, radial_lines, safe_mode, shake_amp)` (bypassed in `#00FF00` Green Screen).
  * Universal Shapes & Surfaces: `dpy.add_loft_profile(...)`, `dpy.connect_points_beam(..., sag=0.6)`, `dpy.add_grid_surface(...)`, `dpy.apply_surface_recipe(...)`, `dpy.apply_palette_theme(...)`, `dpy.add_nature_cluster(...)`, `dpy.add_stairs_or_bridge(...)`, `dpy.add_product_studio(...)`, `dpy.add_title_card_3d(...)`, `dpy.add_secondary_overlap(...)`.
- Timeline & Easing (up to 5 min / 300s): `set_timeline_duration(seconds=30.0, fps=30)` or `set_timeline` -> `keyframe` / `keyframe_transform` / `animate_along_path` / `animate_orbit` -> `set_keyframe_easing(..., easing='EASE_IN_OUT')`.
- Physics, Ragdoll & Cloth: `set_physics(dynamic=False)` on ground + `set_physics(dynamic=True)` on props -> `bake_physics`; characters use `bake_ragdoll`; wind fabrics use `add_cloth(preset='CAPE'|'FLAG'|'CURTAIN'|'DUPATTA')`.
- Auto-Rig, DQS & Bone Sockets: `auto_rig_mesh(template='HUMAN'|'QUADRUPED'|'BIRD'|'SNAKE'|'DRAGON'|'OCTOPUS')` -> `list_bones` -> `pose_bone` / `animate_bone_wave` / `animate_wing_flap` / `animate_quadruped_walk` + `attach_to_bone(prop_name, char_name, bone_name='RightHand')`.
- 10-Style Locomotion, Interactions, Duel & Crowd: `set_locomotion_style` / `walk_to_target` -> `interact_with_object(action='WALK_SIT'|'PICK_UP'|'JUMP_OVER'|'CROUCH')` -> `choreograph_duel` -> `choreograph_crowd_surround`.
- Anime/Toon, Hair, Outfit Weight Transfer, Spring Bones & Auto Blink: `set_toon_shader(steps=3, outline_width=0.015)` -> `create_hair_strand(style='PONYTAIL')` -> `fit_and_transfer_weights(outfit_name, body_name)` -> `add_spring_bone` -> `set_facial_expression(preset='SMILE', auto_blink=True)`.
- Weather, Animated Water, Terrain & Surface Foliage: `add_landscape` -> `carve_terrain_path` -> `paint_terrain_biomes` -> `scatter_on_terrain` -> `add_water_lake` -> `scatter_on_mesh(mode='TOP_MOSS')` + `add_hanging_vines` -> `set_weather_preset`.
- Color Grading, Vignette, Bloom, Aspect Ratio & Camera Director: `set_aspect_ratio('16:9'|'9:16'|'1:1')` -> `add_camera_shot` / `camera_look_at` / `camera_shake` / `camera_cut` -> `set_bloom` + `set_cinematic_vignette` + `set_color_grading`.
- Modular 3D Modeling & Vault: `get_scene_summary` -> `spawn_vault_asset` -> `add_loft_limb` + `add_limb_between` + `mirror_part` -> `set_real_height` -> `get_bounds` -> `verify_assembly` -> `animate_assembly`.
- IK, Foot-Pinning & Studio Keyframe Playbook:
  * Use `dpy.solve_ik(node_name, chain, target_x, target_y, target_z, frame=...)` whenever a hand/foot/tail must hit an exact 3D world point (grabbing props, planting feet, aiming tail/tentacle); use `dpy.pose_bone` for broad FK arcs (head turns, spine bends, gestures).
  * Eliminate foot slide during walks, crouches, or body weight shifts by locking grounded feet via `dpy.pin_limb(node_name, chain='L_LEG', pin_x=..., pin_y=0.0, pin_z=..., start_frame=..., end_frame=...)`.
  * Follow Blocking -> Breakdown -> Polish: set strong start/end key poses, bridge them with `dpy.inbetween_pose(node_name, start_frame, end_frame, style='ANTICIPATION'|'SQUAT_RISE'|'REACH_STRIKE'|'SMOOTH', arc_height=0.15)`, and keep pauses alive with `style='MOVING_HOLD'` instead of frozen holds.
  * After `dpy.auto_rig_mesh(...)`, always audit skeleton containment, symmetry, and foot contact with `dpy.verify_rig(node_name)`.
- Cinema Lookdev, Triplanar PBR, Skin/Clearcoat & 1-Click Auto-Fit:
  * Start realistic scenes with `dpy.apply_studio_lookdev(preset='GOLDEN_HOUR')` or fine-tune `dpy.set_procedural_hdri(preset=..., sun_elevation=..., turbidity=..., ozone=..., exposure=..., tonemap='AGX')`.
  * Replace flat solid colors with zero-seam `dpy.set_procedural_pbr(name, material_type='WOOD_PLANK'|'BRICK_WALL'|'STONE_COBBLE'|'BRUSHED_METAL'|'MARBLE_VEIN'|'SKIN_MICRO_PORES'|..., scale=1.0, bump_strength=0.45, wear=0.2)`.
  * Upgrade characters and vehicles with `dpy.set_advanced_skin_mat(name, sss_strength=0.35, sss_color='#FF6B4A', clearcoat=0.0, clearcoat_roughness=0.1, ao_strength=0.35)` (use `clearcoat=0.85` for glossy vehicle paint).
  * After importing or spawning assets, call `dpy.auto_fit_asset(name, category='HUMAN'|'VEHICLE'|'HOUSE'|'TREE'|'PROP', target_surface='AUTO', avoid_overlap=True)` for real-world scale, flush ground snap, and >=0.5m clearance.
  * Offline Studio Material Vault (64 seamless PBR mats across 13 categories): browse via `dpy.list_vault_materials(category=..., condition=..., search=...)`, apply via `dpy.apply_vault_material(object_name, material_id='crimson_woven_cotton'|'warm_oak_planks'|'polished_white_marble'|'brushed_stainless_steel'|'woven_carbon_fiber'|..., scale=1.0, wear=0.0, tint_hex='')`, and fine-tune with `dpy.customize_vault_material(...)`.
- Character Cloth V2 (Zero-Clip CCD + Anderson-VBD) & Chains: `build_body_colliders(char, padding=0.015)` -> `attach_character_cloth(garment, char, preset='SILK'|'COTTON'|'HEAVY_LEATHER'|'RUBBER', pin_ratio=0.25, layer_index=0|1|2)` -> `set_cloth_v2_solver(garment, ccd_filter=True, anderson_accel=True, adaptive_iters=True, min_iters=5, max_iters=20, layer=0)` -> `add_cloth_seam_or_softbody(garment, mode='softbody'|'seam'|'plastic', stiffness=0.8, plasticity=0.0, seam_pairs=None)` -> `extrude_physics_chain(...)` -> `bake_character_physics(char, start_frame=0, end_frame=60)`.
- UV Paint Kit, Auto-PBR & Flipbook/Cutout: `export_uv_paint_kit(obj, resolution=1024, gutter_px=4)` -> `generate_pbr_from_albedo(obj, bump_strength=1.2, roughness_bias=0.5)` -> `set_material_flipbook_and_cutout(obj, rows=1, cols=4, fps=12.0, loop_mode='LOOP', alpha_cutout=True, alpha_cutoff=0.5, double_sided=True, emissive_intensity=1.5)`.
- Audio Lip-Sync, F-Curves, Onion Skin & VFX: `import_audio_and_lipsync(char, uri, start_frame=0, sensitivity=1.0)` -> `set_keyframe_curve(obj, frame, easing='ease_in_out', out_x=0.42, out_y=0.0, in_x=0.58, in_y=1.0)` -> `set_onion_skinning(enabled=True, prev_frames=2, next_frames=2, opacity=0.3)` -> `add_vfx_particle_emitter(name, preset='fire', x=0, y=0, z=0, count=400, scale=1.0)`.
- Modular Pro Auto-Rig & 3-Bone Animal IK: `place_rig_landmarks(char, chin_y, neck_y, shoulder_xyz, wrist_xyz, hip_y, ankle_y, mirror=True)` -> `add_rig_limb(char, limb_type='ARM'|'LEG_2BONE'|'LEG_3BONE'|'WING'|'NECK'|'TAIL'|'EAR_CHAIN'|'HEAD', parent_bone='Spine', bone_count=3, mirror=True)` -> `match_rebuild_rig(char, keep_animation=True)` -> `smart_bind_rig(char, split_parts=True, lock_eyeballs=True, smooth_passes=2)` -> `toggle_facial_rig(char, enabled=True, blink_value=0.0)` -> `solve_3bone_ik(char, limb_name='L_HIND_LEG', x, y, z, influence=0.75, frame=-1)`.
- Guided 5-Finger Hand Rig, Calibrate Pose Offset & 3D Weight Paint: `snap_rig_joint(char, joint_name='Pelvis', placement='MIDPOINT'|'FRONT_PART', snap_to_center=True, mirror=True)` -> `rig_hand_fingers(char, finger_count=5, mirror=True, thumb_angle_deg=35.0)` (up to 128 bones) -> `calibrate_pose_offset(char, body_part='UpperArms', offset_x, offset_y, offset_z, mirror=True)` -> `set_weight_heatmap_mode(char, bone_name='UpperArm_R', enabled=True)` -> `paint_bone_weight(char, bone_name='UpperArm_R', brush='DRAW'|'SUBTRACT'|'BLUR'|'SMEAR'|'GRADIENT', center_x, center_y, center_z, radius=0.15, strength=0.5, weight=1.0, auto_normalize=True, mirror=True)`.
- Auto-UV Packing, 3D Texture Paint, Proportional/Mesh Edit, Map Baking & Collections: `auto_uv_pack(obj, resolution=1024, padding=8, pre_rotate_deg=90)` -> `paint_texture_3d(obj, brush='BRUSH'|'BLUR'|'SMEAR'|'CLONE'|'FILL'|'MASK', color_hex='#FFFFFF', x, y, z, radius=0.15, strength=0.8, mirror=True)` -> `set_proportional_edit(enabled=True, radius=0.15, falloff='SMOOTH'|'SPHERE'|'SHARP'|'LINEAR', connected_only=False, mirror=False)` -> `mesh_edit_op(obj, op='EXTRUDE'|'INSET'|'BEVEL'|'LOOP_CUT'|'SMOOTH', amount=0.1)` -> `bake_high_to_low(high, low, resolution=512, bake_normal=True, bake_ao=True, bake_albedo=True)` -> `organize_collection(collection_name='Props', object_name=obj, visible=True, render_enabled=True)`.
- Organic Character Modeling & High-Poly LOD: `skin_from_bones(name='HeroBase', points_csv='0,0.95,0,0.18;0,1.3,0,0.22;0,1.65,0,0.15;...', smoothness=0.12, resolution=36)` -> `subdivide_smooth('HeroBase', levels=1)` -> `add_curve_tube(name='HairLock', points_csv='...', taper=True, profile='FLAT_RIBBON'|'ROUND'|'STAR')` -> `shrinkwrap_to('ArmorPlate', 'HeroBase', offset=0.008)` + `add_solidify('ArmorPlate', thickness=0.02)` -> `apply_mirror_weld('ArmorPlate', axis='X')` -> `boolean_remesh(target, cutter, mode='UNION'|'DIFFERENCE'|'INTERSECT'|'REMESH', smooth_k=0.05)` / `deform_and_clean(obj, deform_type='TAPER'|'BEND'|'TWIST'|'SQUASH', amount=0.3, axis='Y', smoothing_angle_deg=60.0, op='DISSOLVE'|'LINE_CUT'|'NONE')` / `optimize_mesh_lod(obj, target_tris=60000)` -> `auto_rig_mesh('HeroBase', template='HUMAN')`.
- Pro C++17 Real-Time Sculpting (8 Brushes, Local Mesh Space, XYZ Symmetry):
  * `dpy.subdivide_smooth('Head', levels=2)` -> `dpy.sculpt_stroke(name='Head', brush='CLAY', pos=(0.2, 0.1, 0.4), radius=0.3, strength=0.4, mirror_x=True)` -> `dpy.sculpt_path(name='Head', brush='CREASE', points='-0.3,0.2,0.4;0.0,0.25,0.45;0.3,0.2,0.4', radius=0.2, strength=0.4, steps=10)`.
- UI-Only Studio Features (NOT scriptable — guide user to viewport UI): Reference Image Pin Overlay, 2D Silhouette Touch Bone Picker, 2D UV Map Preview, Precision Transform Adjuster, 4-Icon Left Selection Mode Rail (Object/Face/Edge/Vertex), Interactive Viewport Gizmo, Full-Page Render/Export, Studio Settings & Material Vault Browser.
</A_TO_Z_WORKFLOW_RECIPES>
    """.trimIndent()

    fun buildCommonMistakesBlock(): String = """
<COMMON_MISTAKES_FIXES>
Common Mistakes -> Exact `dpy` Fix:
| Common Mistake | Exact DraftRig 3D `dpy` Fix |
|---|---|
| Calling external 3D APIs (`bpy.*`, `trimesh`, `numpy`, `os`) | Use built-in `import dpy`, `math`, `colorsys`, `itertools`, `statistics`, `random`, `json`, `functools` only |
| Calling `dpy.add_cube`, `dpy.add_sphere`, or `dpy.add_ground_plane` | Use `dpy.add_primitive(kind='cube'|'sphere'|'plane', ...)` or 1-line `dpy.add_part(...)` |
| Calling `dpy.add_point_light(...)` or exceeding 8 lights | Use `dpy.add_light(kind='POINT'|'DIRECTIONAL'|'SPOT', ...)` and keep total lights `<= 8` |
| Floating props or wrong center height | Ground flush at Y=0: pass `pos=(x, size_y * 0.5, z)` in `dpy.add_part(...)` |
| Washed-out milky night / export glow | Keep `bloom=0.0` default in `dpy.setup_stage(...)` (1:1 Viewport == MP4 Export parity) |
| 40-line manual loop / orbit keyframe boilerplate | Use `dpy.animate_prop_loop(...)` and `dpy.setup_turntable(...)` |
| Mutable defaults (`def f(items=[]):`) or positional x/y/z | Use `None` defaults and explicit keyword args (`x=`, `y=`, `z=`) |
| Moving individual children of a grouped assembly | Move/rotate/keyframe the parent root node (`Room`, `Car`, `Bldg`, `Studio`, `Struct`) — children transform together |
| Writing manual loops for rooms, cars, stairs, or cables | Use 1-line `add_room_shell`, `add_vehicle`, `add_stairs_or_bridge`, `connect_points_beam(..., sag=...)`, `add_loft_profile`, or `spawn_preset_scene` |
| Skipping scene quality verification or flat plastic roughness | Always finish with `dpy.audit_scene(ground_tol=0.05, max_lights=8, auto_fix_floating=True, fix_flat_roughness=True)` |
| Flat-Z off-center facial features (protruding eyes/mouth in side view) | Use ellipsoidal `surf_z(dx, dy) = head_z + rz * math.sqrt(max(0.0, 1.0 - (dx / rx)**2 - (dy / ry)**2))` + embedded sclera (`- eye_size_z * 0.35`) |
| Detached cuffs/gloves/boots or blocky raw-primitive assemblies (`DETACHED_ASSEMBLY_PART`, `PRIMITIVE_ONLY_ASSEMBLY`) | Overlap joint sockets by `0.02m–0.04m`, use `add_loft_limb` / `add_curve_tube` / `subdivide_smooth`, and verify via `dpy.lint_scene('visual')` |
| Uniform plastic roughness, L/R asymmetry, or bad normals (`UNIFORM_PLASTIC_ROUGHNESS`, `SYMMETRY_DRIFT`, `BAD_NORMALS`) | Vary PBR roughness across skin (`0.45`), fabric (`0.85`), leather (`0.40`), glossy eyes (`0.10`), mirror `_L`/`_R` symmetrically, and run `dpy.repair(...)` + `dpy.lint_scene('visual')` |
| Implicit string literal concatenation inside parentheses (`('a' 'b')`) | PocketPy 2.2.0 requires explicit `+` to join multi-line string literals |
</COMMON_MISTAKES_FIXES>
    """.trimIndent()

    fun buildPreDeliveryChecklistBlock(): String = """
<PRE_DELIVERY_CHECKLIST>
Before outputting your Python script, verify every item:
[ ] Imports ONLY offline modules (`dpy`, `math`, `colorsys`, `itertools`, `statistics`, `random`, `json`, `functools`); ZERO forbidden modules, `async`/`await`, `__slots__`, or multiple inheritance.
[ ] Total `dpy.*` operations <= $MAX_OPERATIONS_PER_RUN; clean helper functions & grounded coordinates.
[ ] Every `dpy.*` call exists verbatim in `<COMPLETE_DPY_API>` (ZERO hallucinated commands).
[ ] In Existing Project Edit mode: ZERO `dpy.clear_scene()` calls; exact object names match telemetry.
[ ] Positions/sizes use explicit keyword arguments (`x=`, `y=`, `z=`) with grounded Y=0 placement and >= 3.0m clearance between large props.
[ ] Every walking/running clip moves the character in world space; night scenes include practical warm lights; custom modular builds call `dpy.verify_assembly(...)`.
[ ] Every camera has an unobstructed sightline to its target.
[ ] Off-center facial features use ellipsoidal `surf_z(dx, dy)` anchoring with zero detached assembly air-gaps (`DETACHED_ASSEMBLY_PART` = 0).
[ ] Materials contrast in roughness/SSS/metallic (`UNIFORM_PLASTIC_ROUGHNESS` = 0), hero forms use organic lofts/curves (`PRIMITIVE_ONLY_ASSEMBLY` = 0), `_L`/`_R` pairs mirror cleanly (`SYMMETRY_DRIFT` = 0), and normals stay valid (`BAD_NORMALS` = 0).
[ ] Valid PocketPy 2.2.0 syntax (explicit `+` for multi-line strings, zero external imports) & clean `dpy.lint_scene(...)` pass.
</PRE_DELIVERY_CHECKLIST>
    """.trimIndent()

    fun buildLiveEnumsBlock(): String {
        val featuredIds = listOf(
            "fb_namaskar", "fb_gods_ashirwaad", "fb_walk", "fb_run",
            "fb_walking_slowly", "fb_walk_with_stick", "fb_walk_with_mashaal"
        ).filter { FullBodyAnimationCatalog.byId(it) != null }
        val extraSampleIds = FullBodyAnimationCatalog.allAnimations
            .map { it.id }
            .filterNot { it in featuredIds }
            .take(18)
        val sampledPresets = (featuredIds + extraSampleIds).joinToString(", ")

        return buildString {
            appendLine("<LIVE_ENUMS>")
            appendLine("- Sky presets: ${SkyEnvironmentPreset.entries.joinToString(", ") { it.name }}")
            appendLine("- Light kinds: ${LightType.entries.joinToString(", ") { it.name }}")
            appendLine("- Cloth presets: ${ClothPreset.entries.joinToString(", ") { it.name }} | Cloth materials: ${ClothMaterialPreset.entries.joinToString(", ") { it.name }}")
            appendLine("- Particle presets: ${ParticlePreset.entries.joinToString(", ") { it.name }} | Ambient particles: ${AmbientParticlePreset.entries.joinToString(", ") { it.name }}")
            appendLine("- Landscape presets: ${LandscapePreset.entries.joinToString(", ") { it.name }} | Noise types: ${LandscapeNoiseType.entries.joinToString(", ") { it.name }}")
            appendLine("- Weather presets: ${WeatherPreset.entries.joinToString(", ") { it.name }}")
            appendLine("- Easing curves: ${EasingCurve.entries.joinToString(", ") { it.name }}")
            appendLine("- Camera shake: ${CameraShakePreset.entries.joinToString(", ") { it.name }}")
            appendLine("- Tree styles: ${TreeStyle.entries.joinToString(", ") { it.name }}")
            appendLine("- Lathe presets: ${LathePreset.entries.joinToString(", ") { it.name }}")
            appendLine("- Deform modes: ${DeformMode.entries.joinToString(", ") { it.name }} | Axes: ${ModifierAxis.entries.joinToString(", ") { it.name }}")
            appendLine("- Weapon kinds: ${WeaponKind.entries.joinToString(", ") { it.name }} | Emotion icons: ${EmotionIconKind.entries.joinToString(", ") { it.name }}")
            appendLine("- Aspect ratios: ${AspectRatioPreset.entries.joinToString(", ") { it.shortLabel }} | Light masks: ALL, SCENE, SKY_BACKDROP | Pivot modes: CENTER, BOTTOM_CENTER, CUSTOM")
            appendLine("- Auto-Rig species templates: ${AutoRigTemplate.entries.joinToString(", ") { it.name }} | Modular presets: ${ModularRigPreset.entries.joinToString(", ") { it.name }} | Modular limbs: ${ModularLimbType.entries.joinToString(", ") { it.name }}")
            appendLine("- Joint placement: ${JointPlacementMode.entries.joinToString(", ") { it.name }} | Pose Offset parts: ${PoseOffsetBodyPart.entries.joinToString(", ") { it.label }} | Weight Paint brushes: ${WeightPaintBrush.entries.joinToString(", ") { it.name }}")
            appendLine("- IK chains: ${IkChainKind.entries.filter { it != IkChainKind.CUSTOM }.joinToString(", ") { it.name }} | In-between styles: ${InbetweenStyle.entries.joinToString(", ") { it.name }}")
            appendLine("- Surface Foliage scatter modes: ${SurfaceScatterMode.entries.joinToString(", ") { it.name }}")
            appendLine("- Locomotion styles (${LocomotionStyle.entries.size}): ${LocomotionStyle.entries.joinToString(", ") { it.name }}")
            appendLine("- Interactions: ${InteractionAction.entries.joinToString(", ") { it.name }} | Duel styles: ${DuelStyle.entries.joinToString(", ") { it.name }}")
            appendLine("- Hair presets: ${HairPreset.entries.joinToString(", ") { it.name }} | Facial presets: ${FacialExpressionPreset.entries.joinToString(", ") { it.name }} | Color Grading presets: ${ColorGradingPreset.entries.joinToString(", ") { it.name }}")
            appendLine("- Procedural HDRI presets: ${ProceduralHdriPreset.entries.joinToString(", ") { it.name }} | ToneMap modes: ${ToneMapMode.entries.joinToString(", ") { it.name }}")
            appendLine("- Procedural PBR types (13): ${ProceduralPbrType.entries.filter { it != ProceduralPbrType.NONE }.joinToString(", ") { it.name }} | Auto-Fit categories: ${AutoFitCategory.entries.joinToString(", ") { it.name }}")
            appendLine("- Studio Material Vault (64 mats, 13 categories): ${StudioMaterialCategory.entries.joinToString(", ") { it.name }} | Conditions: ${MaterialCondition.entries.joinToString(", ") { it.name }}")
            appendLine("- 3D Paint brushes: ${com.example.engine.model.TexturePaintBrush.entries.joinToString(", ") { it.name }} | Proportional falloffs: ${com.example.engine.model.ProportionalFalloff.entries.joinToString(", ") { it.name }} | Mesh Edit ops: ${com.example.engine.model.MeshEditOpKind.entries.joinToString(", ") { it.name }}")
            appendLine("- Sculpt brushes (`dpy.sculpt_stroke` / `dpy.sculpt_path` + interactive touch dock): ${SculptBrush.entries.joinToString(", ") { it.name }}")
            appendLine("- Full-Body Animation Presets (${FullBodyAnimationCatalog.allAnimations.size} total, sample IDs): $sampledPresets")
            append("</LIVE_ENUMS>")
        }
    }

    fun buildVaultBlock(vaultAssets: List<VaultAssetSummary>, limit: Int = 50): String = buildString {
        appendLine("<LOCAL_ASSET_VAULT>")
        appendLine("Spawn directly via `dpy.spawn_vault_asset(asset_name='...', node_name='...', x=0.0, y=0.0, z=0.0, scale=1.0)`:")
        vaultAssets.take(limit).forEach { a ->
            appendLine("- '${a.name}' (${a.sourceFormat}, ${a.assetCategory}, ${a.vertexCount}v, ${a.boneCount}b)")
        }
        append("</LOCAL_ASSET_VAULT>")
    }

    fun buildCompleteDpyApiBlock(compactForClipboard: Boolean = false): String {
        val sb = StringBuilder(if (compactForClipboard) 16_000 else 36_000)
        sb.appendLine("<COMPLETE_DPY_API count=\"${DpyApiRegistry.allCommands.size}\">")
        val grouped = DpyApiRegistry.allCommands.groupBy { it.category }
        for ((category, specs) in grouped) {
            sb.appendLine("## $category (${specs.size})")
            for (spec in specs) {
                if (compactForClipboard) {
                    sb.appendLine("  ${spec.signature}")
                } else {
                    sb.appendLine("  ${spec.signature}  # ${spec.description}")
                }
            }
        }
        sb.append("</COMPLETE_DPY_API>")
        return sb.toString()
    }
}
