package com.example.engine.io

import com.example.engine.scripting.DpyApiRegistry

import com.example.engine.scripting.DraftRigAiKnowledgeCore

/**
 * Generates the 10 Modular Specialist Sub-Skills and 3 Tier-3 Reference Blueprints
 * bundled under `skills/` inside every exported DraftRig 3D Agent Skill `.zip` package.
 *
 * Implements True 3-Tier Progressive Disclosure:
 * - Tier 1: Root `SKILL.md` & `PROMPT.txt`
 * - Tier 2: 10 specialist `skills/draftrig-[slug]/SKILL.md`
 * - Tier 3: 1-level-deep `skills/[slug]/references/[blueprint].py` 30-35 line runnable templates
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
        mistakesTable: List<Pair<String, String>>,
        referenceLinks: List<Pair<String, String>> = emptyList(),
        extraSection: String = ""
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
            if (referenceLinks.isNotEmpty()) {
                appendLine()
                appendLine("## Tier-3 Reference Blueprints")
                for ((label, relPath) in referenceLinks) {
                    appendLine("- [$label]($relPath)")
                }
            }
            if (extraSection.isNotBlank()) {
                appendLine()
                appendLine(extraSection.trimIndent())
            }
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

    fun buildAllReferences(): List<SubSkillEntry> = listOf(
        SubSkillEntry(
            zipPath = "skills/draftrig-modeling-recipes/references/cozy_room_35lines.py",
            markdown = DraftRigAiKnowledgeCore.BLUEPRINT_COZY_ROOM_PY + "\n"
        ),
        SubSkillEntry(
            zipPath = "skills/draftrig-animation-camera/references/cyberpunk_chase_35lines.py",
            markdown = DraftRigAiKnowledgeCore.BLUEPRINT_CYBERPUNK_CHASE_PY + "\n"
        ),
        SubSkillEntry(
            zipPath = "skills/draftrig-motion-graphics-vfx/references/product_exploded_ad_35lines.py",
            markdown = DraftRigAiKnowledgeCore.BLUEPRINT_PRODUCT_EXPLODED_AD_PY + "\n"
        )
    )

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
                "spawn_preset_scene", "setup_stage", "add_lighting_rig", "add_product_studio", "apply_palette_theme",
                "set_sky", "add_light", "set_light_mask",
                "animate_flicker", "apply_studio_lookdev", "set_procedural_hdri",
                "set_bloom", "set_color_grading", "set_aspect_ratio", "set_green_screen",
                "set_realism_pass", "set_director_reel_mode",
                "erode_terrain", "add_wind_grass"
            ),
            mistakesTable = listOf(
                "Calling `dpy.add_point_light(...)`" to "Use `dpy.add_light(kind='POINT'|'DIRECTIONAL'|'SPOT', ...)`",
                "Adding more than 8 lights" to "Keep total `LIGHT` nodes `<= 8` (verify with `dpy.audit_scene(max_lights=8)`)",
                "Setting high `bloom` on night scenes" to "Default to `bloom=0.0` for 1:1 Viewport == MP4 Export parity",
                "Using `clear_scene()` inside Existing Project edits" to "Only pass `clear=True` when starting a fresh scene"
            ),
            extraSection = """
                ## 1-Line Auto-Scaled Studio Lookdev & Framing
                - `dpy.studio_lighting(preset='product_softbox', intensity=1.0, replace_all=False)` — scales `'three_point'`, `'product_softbox'`, `'dramatic_rim'`, `'outdoor_sun'`, `'architectural'`, or `'clay_inspect'` dynamically to world bounding radius (max 8 lights).
                - `dpy.auto_frame(target=None, angle='three_quarter', lens_mm=50.0, fill=0.72)` — frames subject or full scene using 35mm lens FOV (`'three_quarter'`, `'front'`, `'side'`, `'back'`, `'top_iso'`, `'low_hero'`) and activates `Studio_Hero_Cam`.
                - `dpy.render_pathtrace(width=640, height=360, samples=24, bounces=4, denoise=True, exposure=1.0, out='')` — offline multi-threaded CPU PBR path tracer with soft shadows, reflections, glass refraction, and 3-pass denoiser.
                ## 3-Point Character Lookdev & Silhouette Separation
                - Pair a warm **Key Light** (3/4 front-top for form modeling) with a softer cool/sky **Fill Light** (gentle shadow lift, never flat 1:1) and a subtle **Rim Light** (back-edge silhouette separation from background). Keep total lights `<= 8` and `bloom=0.0` for 1:1 Viewport == MP4 Export parity.
                - Follow lighting setup with `dpy.auto_frame(angle='three_quarter', lens_mm=50.0)` and `dpy.lookdev_audit()` to confirm unobstructed sightlines and balanced light coverage.
                ## World & Nature Pro (Phase 14C)
                - `dpy.erode_terrain(name='Eroded_Terrain', size=24.0, height=5.5, grid=64, droplets=25000, thermal_steps=8, talus_deg=42.0, seed=42, pos=(0,0,0), bake_biome_pbr=False)` — hydraulic droplet + thermal talus-slip eroded terrain with biome/gully vertex colors and optional 512px `TERRAIN_BIOME` Smart PBR atlas.
                - `dpy.add_wind_grass(name='Wind_Grass', terrain_name='Eroded_Terrain', width=14.0, depth=14.0, blades=2000, height=0.35, wind_lean=0.35, seed=42, pos=(0,0,0), animate_wind=True)` — curved 3-segment grass ribbons with terrain heightfield conforming, root-to-tip AO, and optional wind-sway keyframes.
            """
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
                "sculpt_stroke", "sculpt_path", "boolean_manifold",
                "add_loft_limb", "add_limb_between", "mirror_part", "verify_assembly"
            ),
            mistakesTable = listOf(
                "Calling `dpy.add_cube`, `add_sphere`, or `add_ground_plane`" to "Use `dpy.add_primitive(kind='cube'|'sphere'|'plane', ...)` or `dpy.add_part(...)`",
                "Passing positional numbers for `x/y/z`" to "Always pass explicit keyword args (`pos=(x, y, z)` or `x=`, `y=`, `z=`)",
                "Setting `y=0.0` on a box of height `sy`" to "Place center at `y = sy * 0.5` so `minY` sits flush at `Y = 0`",
                "Manually building rooms, cars, stairs, or cables with dozens of boxes" to "Use Auto-Parented 1-line recipes (`add_room_shell`, `add_vehicle`, `add_stairs_or_bridge`, `connect_points_beam`, `add_loft_profile`)",
                "Building hero characters/props from `8+` raw low-poly cubes/spheres (`PRIMITIVE_ONLY_ASSEMBLY`)" to "Follow *silhouette before form, form before detail* using `add_loft_limb`, `add_loft_profile`, `add_curve_tube`, `subdivide_smooth`, and Fluent Pipe `|` `smooth_k` joins",
                "Implicit adjacent string concatenation in multi-line CSVs (`('0,0' '1,1')`)" to "Always concatenate multi-line strings with explicit `+` in PocketPy 2.2.0"
            ),
            referenceLinks = listOf("Cozy Interior Room Reveal (31 lines)" to "references/cozy_room_35lines.py"),
            extraSection = """
                ## Multi-Part Assembly & Layering Checklist
                - **Shared Prefix Naming**: Name all sub-parts of one hero, garment, or vehicle with the same prefix (`Hero_*`, `Car_*`) and rest the base/shoes/wheels at `min.y = 0.0` so `audit_scene` preserves the whole assembly.
                - **Concentric Clearance**: Keep inner shells (pelvis, torso, chassis) `0.02m–0.04m` smaller in X/Z than outer layers (coat, tunic, armor, glass) to prevent poke-through clipping.
                - **Exact Surface-Offset Placement**: Compute surface coordinates explicitly (e.g., `face_z = head_z + head_size_z * 0.5`) before placing details like eyes, buttons, badges, or headlights.
                - **Real-World Dimensions Quick-Reference**: Adult Human `1.75m` tall | Stylized Character `1.30m` tall | Door `2.10m` H × `0.90m` W | Table/Desk `0.75m` H | Chair Seat `0.45m` H | Sedan Car `4.30m` L × `1.80m` W × `1.45m` H | Street Lamp `4.50m` H.
                - **Fluent Pipe `|` Modeling (Universal)**: Chain `dpy.box(w, h, d)`, `dpy.sphere(r, segments)`, `dpy.cyl(r, h, segments)`, `dpy.cone(r, h, segments)`, `dpy.torus(r, tube, segments)`, `dpy.pipe(points_csv, radius, segments)` (auto-named, `segments` clamped `[6, 48]`) with `| dpy.cut(tool, at=..., smooth_k=..., resolution=...)`, `| dpy.join(tool, at=..., smooth_k=..., resolution=...)`, `| dpy.intersect(tool, smooth_k=..., resolution=...)` (`smooth_k` clamped `[0.0, 0.35]`, `resolution` clamped `[16, 80]`), `| dpy.repair(smooth_angle=60.0)` (C++17 weld/dedup/hole-cap/winding fix via `deform_and_clean`), `| dpy.on(base, gap=0.0)`, `| dpy.align('y', dpy.MIN, 0.0)`, `| dpy.mat(color, surface='', roughness=..., metallic=..., sss=..., clearcoat=..., bump=...)`, `| dpy.mirror('x', weld=True)`, `| dpy.smooth(levels=1)` (clamped `[1, 3]`), `| dpy.shift(...)`, `| dpy.turn(...)`, `| dpy.resize(...)`.
                - **Functional Fallback & Bare Constants**: Every pipe op works functionally (`dpy.cut(base, tool)`, `dpy.repair(base)`, `dpy.mat(base, '#3B82F6', surface='brushed_metal')`, `dpy.align(base, 'y', dpy.MIN, 0.0)`) and accepts bare constants (`dpy.TOP`, `dpy.BOTTOM`, `dpy.SIDES`, `dpy.VERTICAL`, `dpy.RIM`, `dpy.MIN`, `dpy.CENTER`, `dpy.MAX`).
                - **Universal Batch Example**: `dpy.box(2.0, 0.4, 1.2) | dpy.cut(dpy.cyl(0.2, 0.8), at=[(-0.5, 0.0, 0.0), (0.5, 0.0, 0.0)], smooth_k=0.03) | dpy.repair() | dpy.mat('#3B82F6', surface='brushed_metal') | dpy.align('y', dpy.MIN, 0.0)`
                - **2D->3D Builders & Regions**: Sketch with `rect2d`/`circle2d`/`slot2d`/`poly2d`, then build watertight solids via `dpy.extrude2d(..., holes=[...], bevel=0.02)`, `dpy.revolve(profile_rz, segments=24)`, `dpy.sweep(profile_2d, path_3d, closed=False)`, `dpy.gear(teeth=16, module=0.05, height=0.12, bore=0.1)`, `dpy.thread(r_minor=0.08, r_major=0.10, pitch=0.04, turns=6)`, and refine with `| dpy.bevel_region(dpy.TOP, 0.03)` or `| dpy.inset_region(dpy.TOP, 0.08, depth=-0.04)`.
                - **Creased Subdivision Surfaces**: Run `| dpy.subdiv_crease(levels=2, crease=0.75, angle_deg=35.0, limit_surface=True)` (or `region=dpy.RIM`) after `| dpy.repair()` for Chaikin semi-sharp creases, `0.470` smooth triangle weighting, and exact limit-surface smoothness.
                - **Arrays, Surface Scatter & Deform**: Chain `| dpy.array_linear(count, offset, rot_step)`, `| dpy.array_radial(count, radius, axis='y')`, `| dpy.array_grid(nx, ny, nz, spacing)`, `dpy.scatter_surface(host, instance, count=24, min_dist=0.25, max_slope_deg=45.0, seed=42)`, or `| dpy.bend(45)` / `| dpy.taper(0.3)` / `| dpy.twist(90)`.
                - **Mode A Parametric Guard**: Wrap speculative edits with `dpy.checkpoint('safe')` and finish with `dpy.assert_grounded(part, tol=0.05, rollback_tag='safe')` / `dpy.assert_clearance(a, b, min_gap=0.02, rollback_tag='safe')` / `dpy.lint_scene('strict', fail_on_error=True)`.
                ## Geometry Tiers & PocketPy Hygiene
                - **Silhouette Before Form, Form Before Detail**: Establish organic primary silhouettes (`add_loft_limb`, `add_loft_profile`, `add_curve_tube`, `subdivide_smooth`) before adding secondary trim, buttons, or bolts so `8+` raw primitive assemblies never trigger `PRIMITIVE_ONLY_ASSEMBLY`.
                - **Explicit `+` String Joining**: In PocketPy 2.2.0, always join multi-line string/CSV literals using explicit `+` (never adjacent string literals inside parentheses).
                - **Exact Unit-Box Bounds & Curved Garments**: `dpy.add_part` and `dpy.add_batch_parts` normalize volumetric primitives (`sphere`, `uv_sphere`, `cylinder`, `cone`, `pyramid`, `torus`, `capsule`) to exact requested `size=(sx, sy, sz)` world AABB (`cube`, `plane`, `circle` preserve legacy bounds). Build curved garments with `dpy.add_loft_limb` / `dpy.add_curve_tube` instead of flat `kind='cube'` slabs, sculpt contoured wedge/lofted feet instead of detached bead toes, and finish with `dpy.join_parts(prefix='...', name='...', bake_crevice_ao=True)` + `dpy.lint_scene('visual')`.
                - **SculptField Pro SDF Sculpting (`dpy.sdf_sculpt`)**: Build watertight organic & crisp hard-surface meshes in one call (`dpy.sdf_sculpt(name='Sculpt', ops_csv='kind,op,k,mirrorX,px,py,pz,a[,b,c,d,e];...', resolution=48, smooth_k=0.05, noise_amp=0.0, noise_freq=4.0, roi_csv='', bake_crevice_ao=True)`). Primitives: `sphere`, `ellipsoid`, `capsule`, `round_cone`, `round_box`, `torus`, `cone`. Ops: `union`/`smin`, `sub`, `inter`, `hard`. Use `mirrorX=1` for bilateral symmetry, `roi_csv` for ~2× crack-free detail inside focus regions, and `noise_amp`/`noise_freq` for rocks, bark, and roots.
                - **2K Smart PBR Atlas Baker (`dpy.bake_pbr_atlas`)**: Bake 5 UV-space PNG maps (`albedo`, OpenGL `+Y` `normal`, `roughness`, `metallic`, `height`) up to `2048×2048` with curvature/cavity AO/thickness smart masks, optional `high_poly_name` BVH normal transfer, and 8px gutter dilation (`preset='skin_pro'|'denim_stitch'|'hair_strands'|'leather_wear'|'wood_bark'|'brick_mortar'|'rock_moss'|'terrain_biome'|'brushed_metal'`).
                - **World & Nature Pro Trees (`dpy.grow_tree_pro`, Phase 14C)**: Space Colonization + Leonardo Pipe-Model (`r^2.5`) branching trees (`species='oak'|'pine'|'banyan'|'willow'|'palm'`) with root flare, banyan aerial roots, willow hanging drape, curved palm fronds, and double-sided foliage clusters.
            """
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
                "Passing world coords to `dpy.sculpt_stroke`/`dpy.sculpt_path`" to "Pass local mesh-space coordinates relative to the object center (subdivide first for smooth details)",
                "Flat-Z off-center facial placement causing side-view frog-eye/mouth bulge" to "Compute off-center Z with ellipsoidal `surf_z(dx, dy) = head_z + rz * math.sqrt(max(0.0, 1.0 - (dx / rx)**2 - (dy / ry)**2))` and embed sclera `- eye_size_z * 0.35`",
                "Detached wrist cuffs/gloves/boots (`DETACHED_ASSEMBLY_PART`) or blocky primitive limbs (`PRIMITIVE_ONLY_ASSEMBLY`)" to "Overlap joints `0.02m–0.04m`, loft limbs via `add_loft_limb`, and verify with `dpy.lint_scene('visual')`"
            ),
            extraSection = """
                ## Character Anatomy, Surface-Offset & Layering Rules
                - **Organic Silhouette First**: Prefer `skin_from_bones(...)` (unified organic mesh) or `add_loft_limb(..., segments=16, smooth=True)` + `add_limb_between(...)` + `create_hair_strand(...)` + `subdivide_smooth(..., levels=1)` over detached blocky primitives.
                - **Face Surface-Offset Math & Stylized Embedded Eyes**: Set `face_z = head_z + head_size_z * 0.5`; half-embed `EyeWhite` at `face_z - eye_size_z * 0.35` (`size_z ≈ 0.020m–0.024m`) and use thin flattened `Iris`/`Pupil` discs (`size_z <= 0.008m`) to avoid frog-eye side bulge. Place brows at `face_z + 0.004`, nose base at `face_z` projecting `+0.025m` forward, and ears at `±(head_size_x * 0.5 + 0.004)`. Never place facial features at `z < head_z + head_size_z * 0.48`.
                - **Delicate Curve-Tube Features & No Vertical Capsule Ridges**: Use `add_curve_tube` with 4-value `x,y,z,r` points (`r=0.005` smile, `r=0.006` arched brows, `r=0.012` helmet ridge hugging the dome); never use vertical `kind='capsule'` for horizontal brows or helmet ribs.
                - **Garment Clearance (`0.02m–0.04m`)**: Inner body parts (pelvis, torso, upper thighs) MUST be `0.02m–0.04m` smaller in X and Z than outer garments (tunic, coat, jacket, pants).
                - **Seamless Joint Overlap (`0.02m–0.03m`)**: Overlap `add_limb_between` endpoints inside shoulder, elbow, hip, and knee sockets; match upper-arm `r1` to sleeve width and hide seams with cuffs or collars.
                - **Stylized Polish (Eyelid, Shoulder, Fingers & Collar)**: Add a dark upper eyelid arc (`add_curve_tube`, `r=0.0035`) hugging the top rim of `EyeWhite`; use smooth shoulder blend via `add_loft_limb` flare or `dpy.boolean_remesh(..., mode='UNION', smooth_k=0.025)`; build 4 separated fingers + thumb via `add_limb_between` (`r1=0.011`, `r2=0.008`); keep undershirt/collar flush inside chest `z`.
                - **Universal Fluent Pipe `|` Sculpting & Mirror**: Build symmetric character parts cleanly with `dpy.sphere(0.28, segments=24, pos=(0.18, 0.9, 0.0)) | dpy.join(dpy.cyl(0.14, 0.35, pos=(0.35, 0.9, 0.0)), smooth_k=0.025) | dpy.mirror('x', weld=True) | dpy.smooth(levels=1)` (or functional `dpy.align(part, 'y', dpy.MIN, 0.0)` to ground parts cleanly).
                - **Multi-Part Join & Auto-Rig Assembly**: Merge detached multi-part models with `dpy.join_parts(prefix='Hero_', name='Hero_Mesh', exclude=['Prop'], weld_tol=0.002)` or rig the entire assembly in one call via `dpy.auto_rig_assembly(prefix='Hero_', name='Hero_Rig', template='HUMAN', voxel_res=40)`.
                ## Senior Character Production Standards
                - **3D Ellipsoidal Surface Math**: Keep `face_z = head_z + head_size_z * 0.5` at center apex (`dx=0, dy=0`); project all off-center eyes, brows, cheeks, and mouth corners onto `surf_z(dx, dy) = head_z + rz * math.sqrt(max(0.0, 1.0 - (dx / rx)**2 - (dy / ry)**2))`.
                - **Head-Count Proportion Dial & Silhouette First**: Set head-count scale before blocking (`4.0–4.5` compact stylized, `5.5–6.5` heroic stylized, `7.0–7.5` realistic adult); separate ribcage and tapered pelvis (no wide diaper-box pelvis); follow *silhouette before form, form before detail, topology before texture, bind before animation*.
                - **Articulated Hands, Layered Hair Locks & Auto Crevice AO**: Build trapezoidal palm + thumb + 4 tapered 2-segment slightly curled fingers (`add_limb_between`), `6–12` directional tapered hair locks (`create_hair_strand` / `add_curve_tube`) over a skull cap, and unify multi-part rigs with `dpy.join_parts(...)` / `dpy.auto_rig_assembly(...)` which automatically bakes multi-bounce colored crevice & inter-part contact AO (`bake_crevice_ao=True`, protecting eyes/teeth/emissive parts).
                - **Exact Unit-Box Normalized Heads & Contoured Forms**: `dpy.add_part` and `dpy.add_batch_parts` normalize volumetric primitives so requested `size=(sx, sy, sz)` matches exact world AABB and `surf_z(dx, dy)` facial details stay flush outside the head. Use `add_loft_limb` / `add_curve_tube` for curved garments (not flat `kind='cube'` slabs), contoured lofted/wedge feet (not detached bead toes), and finish with `dpy.join_parts(..., bake_crevice_ao=True)` + `dpy.lint_scene('visual')`.
                - **Seamless SDF Characters, Heads & Hands (`dpy.sdf_sculpt`)**: Blend `ellipsoid`, `capsule`, `round_cone`, `sphere`, `round_box`, `torus`, and `cone` with `smin`/`sub`/`mirrorX=1` in `dpy.sdf_sculpt(name='Hero_Body', ops_csv='...', resolution=56, smooth_k=0.04, roi_csv='...', bake_crevice_ao=True)` for zero-seam organic torsos/heads/hands with optional ~2× Adaptive ROI density on facial features and auto multi-bounce crevice AO.
                - **Character Smart PBR Atlas (`dpy.bake_pbr_atlas`)**: Bake hero skin, denim, hair, leather, or armor maps directly onto character meshes (`resolution=1024` iterate / `2048` final) with `preset='skin_pro'|'denim_stitch'|'hair_strands'|'leather_wear'|'brushed_metal'` and optional `high_poly_name` normal transfer.
            """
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
                "add_camera_shake_rig", "add_dialogue_cameras", "setup_turntable", "add_title_card_3d",
                "add_camera_move", "add_camera_shot", "animate_orbit", "keyframe",
                "set_keyframe_easing", "set_keyframe_curve", "set_onion_skinning", "set_timeline",
                "set_director_reel_mode"
            ),
            mistakesTable = listOf(
                "Writing 40-line raw loops for spin/bob/sway/pulse" to "Use 1-line `dpy.animate_prop_loop(name=..., mode='spin'|'bob'|'sway'|'pulse')`",
                "Deleting existing cameras to make an orbit" to "Use non-destructive `dpy.setup_turntable(...)` which preserves existing cameras",
                "Blocking camera sightlines with props or trees" to "Keep the corridor between camera and target completely clear",
                "Forgetting `EASE_IN_OUT` on dramatic shots" to "Pass `easing='EASE_IN_OUT'` to `add_camera_move` or use `set_keyframe_curve`"
            ),
            extraSection = "- **1-Line Studio Animation**: `part | dpy.turntable(seconds=4.0)`, `dpy.camera_orbit(target=part, seconds=5.0, dolly_zoom=-0.2)`, `dpy.spring_follow(leader, follower, stiffness=18.0, damping=4.5)`.\n- **Multi-Shot & 12-Principles**: `dpy.shot_list([...], fps=24)`, `obj | dpy.squash_stretch()`, `obj | dpy.animate_arc(delta=(2,0,0), arc_height=1.2)`, `obj | dpy.living_idle(seed=1)`.",
            referenceLinks = listOf("Cyberpunk Street Car Chase (32 lines)" to "references/cyberpunk_chase_35lines.py")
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
                "auto_uv_pack", "unwrap_uv_xatlas", "paint_texture_3d", "generate_pbr_from_albedo",
                "bake_high_to_low", "bake_pbr_atlas", "set_material_flipbook_and_cutout",
                "set_glass_water_material"
            ),
            mistakesTable = listOf(
                "Calling `dpy.set_color(...)`" to "Use `dpy.set_material(name=..., color='#RRGGBB', metallic=..., roughness=...)` or `| dpy.mat('#RRGGBB', surface=...)`",
                "Leaving every object as flat untextured solid colors" to "Upgrade hero surfaces with `| dpy.mat(..., surface='skin'|'fabric'|'leather'|'wood'|'metal'|'brushed_metal'|'ceramic'|'glass'|'rubber'|'stone'|'matte'|'glossy')`, `apply_vault_material`, or `set_procedural_pbr`",
                "Baking maps onto a mesh with no UVs" to "Run `dpy.auto_uv_pack(...)` or `dpy.prepare_game_ready(...)` before baking",
                "Using `opacity` hacks for foliage sprites" to "Use `set_material_flipbook_and_cutout(..., alpha_cutout=True, double_sided=True)`",
                "Uniform plastic roughness across skin, cloth, leather & eyes (`UNIFORM_PLASTIC_ROUGHNESS`)" to "Assign distinct PBR roughness bands (`skin 0.42–0.55 + SSS`, `fabric 0.78–0.92`, `leather 0.35–0.48`, `hair 0.38–0.52`, `glossy/eyes 0.06–0.15 + clearcoat`)"
            ),
            extraSection = """
                ## Universal Fluent Pipe PBR `dpy.mat(...)` Surface Presets
                - **12 OpenPBR Presets**: `matte`, `glossy`, `skin`, `fabric`, `leather`, `wood`, `metal`, `brushed_metal`, `ceramic`, `glass`, `rubber`, `stone` — sets `roughness`, `metallic`, `bump`, `clearcoat`, and `sss` automatically via `customize_vault_material`.
                - **Explicit Overrides**: Override any preset channel with keyword arguments (`roughness=`, `metallic=`, `bump=`, `clearcoat=`, `sss=`, all clamped `[0.0, 1.0]`). Example: `vase | dpy.mat('#E2E8F0', surface='ceramic', roughness=0.30, clearcoat=0.95) | dpy.repair()`.
                - **Mesh Repair**: Chain `| dpy.repair(smooth_angle=60.0)` before final lookdev on imported or boolean-edited geometry (routes to C++17 `weldAndClean` via `deform_and_clean`).
                ## No-Flat-Color PBR Contrast & Multi-Bounce Crevice AO
                - **Target Material Bands**: `skin` roughness `0.42–0.55` (`sss=0.25–0.35`), `fabric` roughness `0.78–0.92`, `leather` roughness `0.35–0.48`, `hair` satin `0.38–0.52`, `glossy/cornea` roughness `0.06–0.15` (`clearcoat=0.85–1.0`), `metal` high metallic with varied micro-roughness.
                - **Automatic Multi-Bounce Crevice, Cavity & Inter-Part Contact AO**: Joining multi-part assemblies with `bake_crevice_ao=True` (default) bakes warm saturated multi-bounce crevice shadows (never muddy gray-black), subtle ridge lift, and automatic AO protection for eyes, teeth, and emissive parts.
                - **Value-Readability Check**: Run a quick turntable (`dpy.setup_turntable(...)`) and `dpy.lookdev_audit()` to confirm clear light/dark separation before final render.
            """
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
            ),
            extraSection = """
                ## Cloth V2 Aerodynamic Wind & Gusts (Phase 14C)
                - Cloth V2 computes triangle-normal aerodynamic **Drag + Lift** with spatially-varying sinusoidal gusts (`1 + 0.35 * sin(dot(C, windDir) * 2.5 + phase)`) when wind speed > 0, reconstructed safely from stretch adjacency with zero extra JNI buffers and graceful fallback for loose strands.
            """
        ),
        buildSubSkill(
            slug = "draftrig-optimization-qa",
            title = "DraftRig Mobile Optimization, LOD & Scene Audit QA",
            useWhen = "optimizing heavy meshes for mobile 60 FPS, auto-packing UVs, scaling props to exact real-world heights, or running automated scene quality audits.",
            quickStartPy = """
                import dpy
                dpy.prepare_game_ready(name='Hero_Statue', target_tris=12000, uv_res=1024, target_height=2.2)
                dpy.audit_scene(ground_tol=0.05, max_lights=8, auto_fix_floating=True, fix_flat_roughness=True)
                dpy.get_scene_summary()
            """,
            ops = listOf(
                "prepare_game_ready", "optimize_mesh_pro", "optimize_mesh_lod",
                "unwrap_uv_xatlas", "auto_uv_pack",
                "audit_scene", "verify_assembly", "verify_rig",
                "get_bounds", "get_scene_summary"
            ),
            mistakesTable = listOf(
                "Delivering a multi-object script without QA" to "Always end with `dpy.audit_scene(ground_tol=0.05, max_lights=8, auto_fix_floating=True, fix_flat_roughness=True)`",
                "Misreading intentional aerial objects as bugs" to "Aerial/ceiling names (`Bird`, `Cloud`, `Lantern`, `Moon`, `Sign`) are listed under `elevated`, not `floating`",
                "Shipping unoptimized 200K+ tri props on mobile" to "Call `dpy.prepare_game_ready(name=..., target_tris=40000, uv_res=1024)`",
                "Leaving identical flat roughness=0.5 on plastic parts" to "Pass `fix_flat_roughness=True` to `audit_scene` to add subtle deterministic variation",
                "Ignoring structural craftsmanship defects (`DETACHED_ASSEMBLY_PART`, `PRIMITIVE_ONLY_ASSEMBLY`, `BAD_NORMALS`, `SYMMETRY_DRIFT`)" to "Run `dpy.lint_scene('visual')` and resolve reported gaps, raw-primitive blocks, flipped normals, or `_L`/`_R` symmetry drift before delivery",
                "Using implicit adjacent string concatenation inside parentheses (`('a' 'b')`)" to "PocketPy 2.2.0 requires explicit `+` to join multi-line string literals"
            ),
            extraSection = """
                ## Assembly-Safe & Support-Safe `audit_scene`
                - Run `dpy.verify_assembly(prefix='Hero_')` before `dpy.audit_scene(...)` to confirm part clearances and contact alignment.
                - `audit_scene(auto_fix_floating=True)` is **assembly-aware and support-aware**: it protects grounded `Prefix_*` multi-part assemblies (`>= 3` parts with base at `Y = 0`), anatomy/outfit sub-parts (`Head`, `Hand`, `Coat`, `Eye`, etc.), and stacked props resting on tables/bases, while still snapping genuinely isolated floating props (`Crate_Loose`, `Box_Float`) cleanly to `Y = 0`.
                ## Two-Mode Workflow, Layer-A Lint & Transactional Contracts
                - **Mode A (Exact-Spec Parametric)**: Wrap edits in `dpy.checkpoint('safe')` and enforce `dpy.assert_grounded(part, tol=0.05, rollback_tag='safe')`, `dpy.assert_clearance(a, b, min_gap=0.02, rollback_tag='safe')`, `dpy.assert_connected(rollback_tag='safe')`, or `dpy.lint_scene('strict', fail_on_error=True)`. Failed contracts automatically call `dpy.rollback(tag)` with exact delta telemetry.
                - **Mode B (Creative / Multi-Part / Scene)**: Inspect `00_quad_contact_sheet.jpg` alongside `dpy.lint_scene('visual')` (produces zero extra text when clean) and resolve the top 2–3 silhouette, grounding, or overlap defects in a focused pass.
                - **Lookdev QA Gate**: Call `dpy.lookdev_audit()` after `dpy.studio_lighting(...)` and `dpy.auto_frame(...)` to verify `1..8` lights, active camera presence, and valid near/far clip planes.
                - **Industry Formats**: Use `dpy.import_fbx(path, scale=1.0, name_prefix='')`, `dpy.export_usdz(path)` (64-byte aligned AR), and `dpy.export_3mf(path, unit='millimeter')` (3D print).
                ## Senior-Artist Craftsmanship Linter Codes & Defect-Ledger Gate
                - **`BAD_NORMALS`**: Zero, NaN, or degenerate normals -> fix with `dpy.repair(part, smooth_angle=60.0)`.
                - **`DETACHED_ASSEMBLY_PART`**: `15mm–250mm` air-gap in a `4+` part assembly (cuffs, gloves, boots) -> overlap sockets `0.02m–0.04m`.
                - **`UNIFORM_PLASTIC_ROUGHNESS`**: Flat uniform roughness across multi-colored parts -> vary PBR roughness across `skin`/`fabric`/`leather`/`glossy` or pass `fix_flat_roughness=True`.
                - **`PRIMITIVE_ONLY_ASSEMBLY`**: `8+` raw primitives averaging `< 120` verts -> upgrade hero forms with `add_loft_limb`, `add_curve_tube`, `subdivide_smooth`, or Fluent Pipe `smooth_k`.
                - **`SYMMETRY_DRIFT`**: Unrigged static `_L`/`_R` pairs drifting off mirror symmetry -> rebuild symmetrically via `mirror_part(..., axis='X')` or `| dpy.mirror('x', weld=True)`.
                - **Defect-Ledger Refinement Rule**: Inspect `00_quad_contact_sheet.jpg` + `dpy.lint_scene('visual')`, fix the top 2–3 silhouette, gap, or material defects, and re-run `dpy.lint_scene('visual')` until clean (`""` 0-token output). If a major defect survives two local patches, rebuild the underlying base form with lofts/curves rather than stacking more primitives.
            """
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
        ),
        buildSubSkill(
            slug = "draftrig-touch-sculpt-pro",
            title = "DraftRig Pro C++17 Touch Sculpting & Symmetry",
            useWhen = "sculpting organic characters, faces, terrain ridges, or stylized details using native C++17 brushes and 8-octant symmetry in DraftRig 3D.",
            quickStartPy = """
                import dpy
                dpy.add_part(name='SculptHead', kind='sphere', pos=(0.0, 1.4, 0.0), size=(0.8, 1.0, 0.85), color='#E2B49A')
                dpy.subdivide_smooth(name='SculptHead', levels=2)
                dpy.sculpt_stroke(name='SculptHead', brush='CLAY', pos=(0.18, 0.12, 0.36), radius=0.22, strength=0.35, mirror_x=True)
                dpy.sculpt_path(name='SculptHead', brush='CREASE', points='-0.22,0.16,0.36;0.0,0.20,0.40;0.22,0.16,0.36', radius=0.14, strength=0.35, steps=12)
                dpy.audit_scene(ground_tol=0.05, max_lights=8, fix_flat_roughness=True)
            """,
            ops = listOf(
                "sculpt_stroke", "sculpt_path", "subdivide_smooth",
                "optimize_mesh_lod", "prepare_game_ready", "get_bounds"
            ),
            mistakesTable = listOf(
                "Sculpting on low-poly 12-tri primitives" to "Call `dpy.subdivide_smooth(name=..., levels=2)` first for smooth organic contours",
                "Passing world coords to `dpy.sculpt_stroke`" to "Always pass local mesh-space coordinates relative to the object's center",
                "Claiming sculpting is UI-only" to "`dpy.sculpt_stroke` and `dpy.sculpt_path` are real C++17 scriptable APIs (8 brushes + XYZ mirror)",
                "Forgetting mobile triangle budgets" to "Run `dpy.optimize_mesh_lod` or `dpy.prepare_game_ready` after heavy sculpting"
            )
        ),
        buildSubSkill(
            slug = "draftrig-motion-graphics-vfx",
            title = "DraftRig Motion Graphics, Charts, Gears & Procedural VFX",
            useWhen = "building 3D title cards, animated data charts, exploded product ads, BPM beat-sync reels, neon signs, meshed gears, flock formations, or zero-light VFX in DraftRig 3D.",
            quickStartPy = """
                import dpy
                dpy.setup_stage(sky='STUDIO_DARK_GRID', seconds=5.0, fps=30, bloom=0.0, clear=True)
                dpy.add_gear_mechanism(prefix='ClockGears', teeth_a=12, teeth_b=18, module=0.10, pos=(0.0, 1.4, 0.0), rpm=24.0, end_frame=150)
                dpy.add_data_chart_3d(prefix='Sales', kind='bar', values='18,42,31,58,49', pos=(0.0, 0.0, -3.5), animate_grow=True)
                dpy.animate_beat_sync(prefix_filter='Sales_Bar', bpm=120.0, mode='pulse_scale', amplitude=0.18, start_frame=45, end_frame=150)
                dpy.add_neon_sign(prefix='LogoSign', style='cyber_arch', pos=(0.0, 3.6, -3.5), flicker=True, end_frame=150)
                dpy.audit_scene(ground_tol=0.05, max_lights=8, auto_fix_floating=True, fix_flat_roughness=True)
            """,
            ops = listOf(
                "add_title_card_3d", "add_data_chart_3d", "animate_exploded_view",
                "animate_beat_sync", "add_vfx_setpiece", "add_neon_sign",
                "add_camera_shake_rig", "add_flock_formation", "add_gear_mechanism",
                "set_realism_pass", "set_glass_water_material"
            ),
            mistakesTable = listOf(
                "Adding hardware point lights to every neon tube" to "`add_neon_sign` and `add_vfx_setpiece` are emissive-only (0 extra point lights)",
                "Hardcoding gear rotation speeds by hand" to "Use `dpy.add_gear_mechanism` for exact pitch spacing and `-teeth_a / teeth_b` RPM ratio",
                "Manually keyframing every child for exploded ads" to "Use `dpy.animate_exploded_view(root_name=..., mode='spherical'|'y_axis'|'axial')`",
                "Hand-coding BPM frame math for reels" to "Use `dpy.animate_beat_sync(bpm=120, mode='pulse_scale'|'bounce'|'emissive_flash')`"
            ),
            referenceLinks = listOf("Luxury Exploded Product Ad (32 lines)" to "references/product_exploded_ad_35lines.py")
        ),
        buildSubSkill(
            slug = "draftrig-aaa-vfx-director",
            title = "DraftRig Compositional AAA Stylized VFX & Fusion Director",
            useWhen = "building stylized anime/AAA beams, sky orbs, explosions, meteors, frost bursts, auras, lightning, sword slashes, vortexes, 2-effect fusions, dual-mask erosion shaders, or impact frames in DraftRig 3D.",
            quickStartPy = """
                import dpy
                dpy.setup_stage(sky='NIGHT_MOON', seconds=5.0, fps=30, bloom=0.35, clear=True)
                dpy.fuse_aaa_vfx(prefix='HeroClash', kind_a='energy_wave', kind_b='violet_void', mode='CLASH_COLLISION', pos=(-3.2, 1.3, 0.0), target=(3.2, 1.3, 0.0), scale=1.1, color_a='#38BDF8', color_b='#A855F7', start_frame=8, end_frame=130, impact_frames=True)
                dpy.add_impact_frames(frame=70, dim_frames=1, flash_frames=2, hit_x=0.5, hit_y=0.5, radial_lines=True, safe_mode=False, shake_amp=0.22)
                dpy.set_vfx_erosion(name='HeroClash', enabled=True, bands=3, erosion=0.45, scroll_speed=2.4, edge_hardness=0.88, core_color='#FFFFFF', mid_color='#38BDF8', deep_color='#0C4A6E', dissolve_start=0.65, start_frame=8, end_frame=130)
                dpy.audit_scene(ground_tol=0.05, max_lights=8, auto_fix_floating=True)
            """,
            ops = listOf(
                "add_aaa_vfx", "fuse_aaa_vfx", "set_vfx_erosion", "add_impact_frames",
                "add_vfx_particle_emitter", "add_vfx_setpiece", "add_camera_shake_rig"
            ),
            mistakesTable = listOf(
                "Spawning point lights for every energy beam or spark" to "`add_aaa_vfx` and `fuse_aaa_vfx` use 0 extra hardware lights (emissive 3-tone shader + C++17 particles)",
                "Applying full-screen flash in Green Screen mode" to "Impact frames are automatically bypassed when `green_screen` is enabled to keep `#00FF00` pure",
                "Hand-animating single raw spheres for explosions" to "Use `dpy.add_aaa_vfx(kind='grand_blast'|'nuke'|'energy_wave'|...)` for 5-stage multi-layer geometry",
                "Forgetting `set_vfx_erosion` for crisp anime dissolve" to "Use `bands=2..4` and `dissolve_start=0.65` for clean Body -> Heat -> Embers breakup"
            )
        )
    )
}
