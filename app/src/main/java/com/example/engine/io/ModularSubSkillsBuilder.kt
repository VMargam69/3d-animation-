package com.example.engine.io

import com.example.engine.scripting.DpyApiRegistry

/**
 * Generates the 8 Modular Specialist Sub-Skills bundled under `skills/` inside
 * every exported DraftRig 3D Agent Skill `.zip` package.
 *
 * Every signature is looked up dynamically from [DpyApiRegistry.allCommands] so the
 * sub-skills can never drift or invent hallucinated commands. 100% offline & trademark-free.
 */
object ModularSubSkillsBuilder {

    data class SubSkillEntry(
        val zipPath: String,
        val markdown: String
    )

    private fun sigList(ops: List<String>): String {
        val byOp = DpyApiRegistry.allCommands.associateBy { it.op }
        return buildString {
            for (op in ops) {
                val spec = byOp[op] ?: continue
                appendLine("- `${spec.signature}` — ${spec.description}")
            }
        }.trimEnd()
    }

    private fun buildSubSkill(
        slug: String,
        title: String,
        useWhen: String,
        quickStartPy: String,
        ops: List<String>,
        mistakesTable: List<Pair<String, String>>
    ): SubSkillEntry {
        val md = buildString {
            appendLine("---")
            appendLine("name: $slug")
            appendLine("description: \"Use when $useWhen\"")
            appendLine("---")
            appendLine()
            appendLine("# $title")
            appendLine()
            appendLine("## Quick Start")
            appendLine("```python")
            appendLine(quickStartPy.trimIndent())
            appendLine("```")
            appendLine()
            appendLine("## Key `dpy` Commands")
            appendLine(sigList(ops))
            appendLine()
            appendLine("## Common Mistakes -> Exact Fix")
            appendLine("| Common Mistake | Exact DraftRig 3D Fix |")
            appendLine("|---|---|")
            for ((mistake, fix) in mistakesTable) {
                appendLine("| $mistake | $fix |")
            }
        }
        return SubSkillEntry(zipPath = "skills/$slug/SKILL.md", markdown = md)
    }

    fun buildAll(): List<SubSkillEntry> = listOf(
        buildSubSkill(
            slug = "draftrig-stage-lighting",
            title = "DraftRig Stage, Sky & Physical Lighting",
            useWhen = "setting up scene atmosphere, sky presets, fog, color grading, bloom, aspect ratio, or up to 8 physical lights in DraftRig 3D.",
            quickStartPy = """
                import dpy
                dpy.setup_stage(
                    sky='NIGHT_MOON', seconds=5.0, fps=30, aspect='16:9',
                    fog_density=0.015, fog_height=6.0, fog_color='#0F1E2E',
                    bloom=0.0, vignette=0.22,
                    key_light_color='#93C5FD', key_light_intensity=0.85, clear=True
                )
                dpy.add_light(kind='POINT', name='Lantern_Warm', x=0.0, y=2.0, z=-2.5, color='#FDBA74', intensity=1.0)
                dpy.audit_scene(ground_tol=0.05, max_lights=8)
            """,
            ops = listOf(
                "setup_stage", "add_lighting_rig", "add_product_studio", "apply_palette_theme",
                "set_sky", "add_light", "set_light_mask",
                "animate_flicker", "apply_studio_lookdev", "set_procedural_hdri",
                "set_bloom", "set_color_grading", "set_aspect_ratio", "set_green_screen"
            ),
            mistakesTable = listOf(
                "Calling `dpy.add_point_light(...)`" to "Use `dpy.add_light(kind='POINT'|'DIRECTIONAL'|'SPOT', ...)`",
                "Adding more than 8 lights" to "Keep total `LIGHT` nodes `<= 8` (verify with `dpy.audit_scene(max_lights=8)`)",
                "Setting high `bloom` on night scenes" to "Default to `bloom=0.0` for 1:1 Viewport == MP4 Export parity",
                "Using `clear_scene()` inside Existing Project edits" to "Only pass `clear=True` when starting a fresh scene"
            )
        ),
        buildSubSkill(
            slug = "draftrig-modeling-recipes",
            title = "DraftRig Compact Modeling & Prop Recipes",
            useWhen = "blocking 3D worlds, spawning grounded parts, mirrored assemblies, rows, lofted limbs, or stylized architecture in DraftRig 3D.",
            quickStartPy = """
                import dpy
                dpy.setup_stage(sky='GOLDEN_HOUR', seconds=4.0, fps=30, bloom=0.0, clear=True)
                dpy.add_part(name='Ground', kind='plane', pos=(0.0, 0.0, 0.0), size=(24.0, 1.0, 24.0), color='#334155', roughness=0.9)
                dpy.add_part(name='Pillar_R', kind='cylinder', pos=(2.0, 1.5, -3.0), size=(0.5, 3.0, 0.5), color='#94A3B8', mirror_x=True)
                dpy.add_styled_row(prefix='Step', count=4, start=(-1.5, 0.15, -1.0), step=(1.0, 0.0, 0.0), kind='cube', size=(0.9, 0.3, 0.9), color='#64748B')
                dpy.add_batch_parts(prefix='Crate', specs='A,-3.0,0.4,-2.0,0.8,0.8,0.8,#8B5A2B;B,3.0,0.3,-2.0,0.6,0.6,0.6,#6B4423')
            """,
            ops = listOf(
                "add_part", "add_batch_parts", "add_styled_row", "place_relative",
                "add_radial_ring", "add_scatter_zone", "add_arch_or_frame",
                "add_building_block", "add_street_segment", "add_room_shell",
                "add_furniture_prop", "add_vehicle", "add_nature_cluster",
                "add_stairs_or_bridge", "add_loft_profile", "connect_points_beam",
                "add_grid_surface", "add_title_card_3d", "add_primitive",
                "sculpt_stroke", "sculpt_path",
                "add_loft_limb", "add_limb_between", "mirror_part", "verify_assembly"
            ),
            mistakesTable = listOf(
                "Calling `dpy.add_cube`, `add_sphere`, or `add_ground_plane`" to "Use `dpy.add_primitive(kind='cube'|'sphere'|'plane', ...)` or `dpy.add_part(...)`",
                "Passing positional numbers for `x/y/z`" to "Always pass explicit keyword args (`pos=(x, y, z)` or `x=`, `y=`, `z=`)",
                "Setting `y=0.0` on a box of height `sy`" to "Place center at `y = sy * 0.5` so `minY` sits flush at `Y = 0`",
                "Manually building rooms, cars, stairs, or cables with dozens of boxes" to "Use Auto-Parented 1-line recipes (`add_room_shell`, `add_vehicle`, `add_stairs_or_bridge`, `connect_points_beam`, `add_loft_profile`)"
            )
        ),
        buildSubSkill(
            slug = "draftrig-character-rigging",
            title = "DraftRig Character Rigging, IK & Weight Painting",
            useWhen = "spawning characters, auto-rigging humanoids or creatures, adding modular limbs, fingers, facial expressions, IK, or painting bone weights.",
            quickStartPy = """
                import dpy
                dpy.add_character(name='Hero', style='desi_hero', x=0.0, y=0.0, z=0.0)
                dpy.walk_to_target(name='Hero', target_x=0.0, target_z=3.0, style='NORMAL', start_frame=0, end_frame=90)
                dpy.set_facial_expression(node_name='Hero', preset='SMILE', weight=0.9, auto_blink=True)
                dpy.add_spring_bone(node_name='Hero', bone_name='Head', stiffness=0.45, damping=0.25, gravity=0.25)
                dpy.verify_rig(node_name='Hero')
            """,
            ops = listOf(
                "add_character", "choreograph_character", "auto_rig_mesh", "place_rig_landmarks", "add_rig_limb",
                "match_rebuild_rig", "smart_bind_rig", "rig_hand_fingers", "paint_bone_weight",
                "sculpt_stroke", "sculpt_path",
                "solve_3bone_ik", "toggle_facial_rig", "set_facial_expression", "verify_rig"
            ),
            mistakesTable = listOf(
                "Running walk clips without world translation" to "Pair walks with `dpy.walk_to_target(...)` or position keyframes so feet never slide",
                "Exceeding the 128-bone GPU budget" to "Audit bone counts with `dpy.verify_rig(node_name=...)` after adding limbs or fingers",
                "Confusing persistent expressions with mood clips" to "Use `set_facial_expression` for ongoing look/blink; keep `set_expression` for timed acting clips",
                "Passing world coords to `dpy.sculpt_stroke`/`dpy.sculpt_path`" to "Pass local mesh-space coordinates relative to the object center (subdivide first for smooth details)"
            )
        ),
        buildSubSkill(
            slug = "draftrig-animation-camera",
            title = "DraftRig Procedural Loops, F-Curves & Camera Director",
            useWhen = "animating props, setting easing curves, configuring 3D onion skinning, building hero turntable orbits, or directing cinematic camera shots.",
            quickStartPy = """
                import dpy
                dpy.animate_prop_loop(name='Hero_Crystal', mode='spin', axis='y', start_frame=0, end_frame=120, cycles=2.0)
                dpy.animate_prop_loop(name='Hero_Crystal', mode='bob', amplitude=0.18, start_frame=0, end_frame=120, cycles=2.0)
                dpy.setup_turntable(name='Hero_Orbit', target='Hero_Crystal', radius=5.2, height=1.6, start_frame=0, end_frame=120, fov=42.0, make_active=True)
                dpy.set_onion_skinning(enabled=True, prev_frames=2, next_frames=2, opacity=0.3)
            """,
            ops = listOf(
                "animate_prop_loop", "add_secondary_overlap", "frame_camera", "add_storyboard_shots",
                "setup_turntable", "add_title_card_3d",
                "add_camera_move", "add_camera_shot", "animate_orbit", "keyframe",
                "set_keyframe_easing", "set_keyframe_curve", "set_onion_skinning", "set_timeline"
            ),
            mistakesTable = listOf(
                "Writing 40-line raw loops for spin/bob/sway/pulse" to "Use 1-line `dpy.animate_prop_loop(name=..., mode='spin'|'bob'|'sway'|'pulse')`",
                "Deleting existing cameras to make an orbit" to "Use non-destructive `dpy.setup_turntable(...)` which preserves existing cameras",
                "Blocking camera sightlines with props or trees" to "Keep the corridor between camera and target completely clear",
                "Forgetting `EASE_IN_OUT` on dramatic shots" to "Pass `easing='EASE_IN_OUT'` to `add_camera_move` or use `set_keyframe_curve`"
            )
        ),
        buildSubSkill(
            slug = "draftrig-materials-uv",
            title = "DraftRig PBR Materials, Material Vault, UV & Texture Bake",
            useWhen = "applying studio vault materials, triplanar procedural PBR, skin/clearcoat shaders, toon shading, flipbooks, auto-UV packing, or high-to-low map baking.",
            quickStartPy = """
                import dpy
                dpy.apply_vault_material(object_name='Wall', material_id='warm_oak_planks', scale=1.5, wear=0.15)
                dpy.set_procedural_pbr(name='Floor', material_type='STONE_COBBLE', scale=2.0, bump_strength=0.45, wear=0.2)
                dpy.set_advanced_skin_mat(name='Car_Body', clearcoat=0.85, clearcoat_roughness=0.08, ao_strength=0.35)
                dpy.auto_uv_pack(object_name='Prop', resolution=1024, padding=8, pre_rotate_deg=90)
            """,
            ops = listOf(
                "set_material", "apply_surface_recipe", "apply_palette_theme",
                "list_vault_materials", "apply_vault_material",
                "set_procedural_pbr", "set_advanced_skin_mat", "set_toon_shader",
                "auto_uv_pack", "paint_texture_3d", "generate_pbr_from_albedo",
                "bake_high_to_low", "set_material_flipbook_and_cutout"
            ),
            mistakesTable = listOf(
                "Calling `dpy.set_color(...)`" to "Use `dpy.set_material(name=..., color='#RRGGBB', metallic=..., roughness=...)`",
                "Leaving every object as flat untextured solid colors" to "Upgrade hero surfaces with `apply_vault_material` or `set_procedural_pbr`",
                "Baking maps onto a mesh with no UVs" to "Run `dpy.auto_uv_pack(...)` or `dpy.prepare_game_ready(...)` before baking",
                "Using `opacity` hacks for foliage sprites" to "Use `set_material_flipbook_and_cutout(..., alpha_cutout=True, double_sided=True)`"
            )
        ),
        buildSubSkill(
            slug = "draftrig-physics-vfx",
            title = "DraftRig Rigid Physics, Cloth V2, Weather & GPU VFX",
            useWhen = "simulating rigid-body physics, ragdolls, zero-clip garment cloth, water lakes, weather presets, or instanced GPU VFX particle emitters.",
            quickStartPy = """
                import dpy
                dpy.set_physics(name='Ground', dynamic=False)
                dpy.set_physics(name='Crate_A', dynamic=True)
                dpy.bake_physics()
                dpy.add_vfx_particle_emitter(name='Camp_Fire', preset='fire', x=0.0, y=0.2, z=-2.0, count=400, scale=1.0)
                dpy.add_water_lake(name='Lake', width=18.0, length=18.0, y=0.0, wave_speed=1.0)
            """,
            ops = listOf(
                "set_physics", "bake_physics", "bake_ragdoll", "add_cloth",
                "attach_character_cloth", "set_cloth_v2_solver", "add_cloth_seam_or_softbody",
                "add_spring_bone", "add_vfx_setpiece", "add_vfx_particle_emitter", "add_particles",
                "add_water_lake", "set_weather_preset"
            ),
            mistakesTable = listOf(
                "Leaving ground plane set to `dynamic=True`" to "Mark ground/floors static with `dpy.set_physics(name='Ground', dynamic=False)`",
                "Forgetting to bake after enabling physics" to "Call `dpy.bake_physics()` or `dpy.bake_ragdoll()` so motion records to timeline",
                "Spawning excessive particle counts" to "Keep `add_vfx_particle_emitter` `count <= 2000` for smooth 60 FPS mobile playback",
                "Importing external physics engines" to "Use DraftRig's built-in offline rigid-body, ragdoll, and Cloth V2 commands"
            )
        ),
        buildSubSkill(
            slug = "draftrig-optimization-qa",
            title = "DraftRig Mobile Optimization, LOD & Scene Audit QA",
            useWhen = "optimizing heavy meshes for mobile 60 FPS, auto-packing UVs, scaling props to exact real-world heights, or running automated scene quality audits.",
            quickStartPy = """
                import dpy
                dpy.prepare_game_ready(name='Hero_Statue', target_tris=12000, uv_res=1024, target_height=2.2)
                dpy.audit_scene(ground_tol=0.05, max_lights=8)
                dpy.get_scene_summary()
            """,
            ops = listOf(
                "prepare_game_ready", "optimize_mesh_lod", "auto_uv_pack",
                "audit_scene", "verify_assembly", "verify_rig",
                "get_bounds", "get_scene_summary"
            ),
            mistakesTable = listOf(
                "Delivering a multi-object script without QA" to "Always end with `dpy.audit_scene(ground_tol=0.05, max_lights=8)`",
                "Misreading intentional aerial objects as bugs" to "Aerial/ceiling names (`Bird`, `Cloud`, `Lantern`, `Moon`, `Sign`) are listed under `elevated`, not `floating`",
                "Shipping unoptimized 200K+ tri props on mobile" to "Call `dpy.prepare_game_ready(name=..., target_tris=40000, uv_res=1024)`",
                "Skipping `verify_assembly` on modular builds" to "Run `dpy.verify_assembly(prefix='...')` after lofted/mirrored assemblies"
            )
        ),
        buildSubSkill(
            slug = "draftrig-scene-edit",
            title = "DraftRig Safe Existing-Scene Editing",
            useWhen = "modifying, relighting, animating, renaming, deleting, or extending an existing DraftRig 3D project without wiping the user's work.",
            quickStartPy = """
                import dpy
                # Existing project edit: NEVER call dpy.clear_scene()!
                dpy.get_scene_summary()
                hero = dpy.active()
                if hero is not None:
                    hero.rotation = (0.0, 20.0, 0.0)
                    hero.keyframe(0)
                    hero.rotation = (0.0, -20.0, 0.0)
                    hero.keyframe(60)
                dpy.audit_scene(ground_tol=0.05, max_lights=8)
            """,
            ops = listOf(
                "get_scene_summary", "get_bounds", "move", "delete",
                "keyframe", "set_material", "audit_scene", "setup_turntable",
                "animate_prop_loop", "begin_layer", "set_layer_visible", "clear_layer"
            ),
            mistakesTable = listOf(
                "Calling `dpy.clear_scene()` on an existing project" to "Never clear existing scenes; modify nodes directly by exact telemetry name",
                "Calling `dpy.delete_all()` or `dpy.remove(...)`" to "Use `dpy.delete(name='ExactName')` only for targeted unwanted nodes",
                "Guessing object names instead of checking telemetry" to "Read `references/scene_manifest.json` or call `dpy.get_scene_summary()` first",
                "Overwriting the user's main camera destructively" to "Create a named shot via `dpy.add_camera_move` or `dpy.setup_turntable`"
            )
        )
    )
}
