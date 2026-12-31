package com.example.engine.scripting

data class DpyCommandSpec(
    val op: String,
    val signature: String,
    val category: String,
    val description: String
)

/**
 * Single Source of Truth for every `dpy.*` Python Director command in DraftRig 3D.
 * Auto-generates the live AI Story Prompt Helper from registered commands, live enums,
 * and the 166+ Full-Body / Desi animation catalog so external AI assistants never go stale.
 */
object DpyApiRegistry {

    const val CAT_STAGE = "Stage & Timeline"
    const val CAT_CHARACTERS = "Characters & Acting"
    const val CAT_CAMERA = "Camera Director"
    const val CAT_PRIMITIVES = "Primitives & Modifiers"
    const val CAT_GEONODES = "Geometry Nodes & Particles"
    const val CAT_PHYSICS = "Physics & Cloth"
    const val CAT_TRANSFORMS = "Transforms & Animation"
    const val CAT_STORY_PACKS = "Indian Story & Architecture Generators"
    const val CAT_STUDIO_PRO = "Layers, Atmosphere & Export Pro"

    val allCommands: List<DpyCommandSpec> = listOf(
        // Stage & Timeline
        DpyCommandSpec(
            op = "clear_scene",
            signature = "dpy.clear_scene()",
            category = CAT_STAGE,
            description = "Clears stage for a fresh AI scene while keeping a default camera and key light"
        ),
        DpyCommandSpec(
            op = "set_timeline",
            signature = "dpy.set_timeline(total_frames=180, fps=30)",
            category = CAT_STAGE,
            description = "Sets total frames (30..1800) and FPS (15..60)"
        ),
        DpyCommandSpec(
            op = "set_sky",
            signature = "dpy.set_sky(preset='VILLAGE_SUNSET')",
            category = CAT_STAGE,
            description = "Applies sky & lighting preset (e.g. VILLAGE_SUNSET, BRIGHT_DAYLIGHT, NIGHT_MOON, OCEAN_HORIZON, STUDIO_DARK_GRID)"
        ),
        DpyCommandSpec(
            op = "set_green_screen",
            signature = "dpy.set_green_screen(enabled=True)",
            category = CAT_STAGE,
            description = "Toggles pure chroma-key green (#00FF00) background with grid & sky hidden for external video editors"
        ),
        DpyCommandSpec(
            op = "add_light",
            signature = "dpy.add_light(kind='POINT', name='Key_Light', x=4.0, y=6.0, z=4.0, color='#FFF8E7', intensity=1.6)",
            category = CAT_STAGE,
            description = "Adds a POINT, DIRECTIONAL, or SPOT light"
        ),
        DpyCommandSpec(
            op = "add_text3d",
            signature = "dpy.add_text3d(text='TITLE', name='Title_3D', x=0.0, y=3.2, z=0.0, color='#F59E0B', scale=1.0)",
            category = CAT_STAGE,
            description = "Spawns an extruded 3D title mesh"
        ),

        // Characters & Acting
        DpyCommandSpec(
            op = "add_character",
            signature = "dpy.add_character(name='Aarav', style='desi_hero', x=0.0, y=0.0, z=0.0, rot_y=0.0)",
            category = CAT_CHARACTERS,
            description = "Spawns a rigged 3D character (styles: desi_hero, streetwear_maya, village_farmer, desi_police, doctor, school_student, royal_knight, cyber_bot, indo_dancer, western_ranger)"
        ),
        DpyCommandSpec(
            op = "apply_preset",
            signature = "dpy.apply_preset(name='', preset_id='fb_walk', start_frame=0, duration=60, loop=True)",
            category = CAT_CHARACTERS,
            description = "Applies any of the 166+ Full-Body Desi/Core or Modular animation presets as a timeline clip"
        ),
        DpyCommandSpec(
            op = "pose_bone",
            signature = "dpy.pose_bone(name='', bone='head', rx=0.0, ry=0.0, rz=0.0, frame=0)",
            category = CAT_CHARACTERS,
            description = "Keyframes any skeleton bone rotation in degrees (supports exact name/id matching across Human, Quadruped, Bird, Snake, Dragon & Octopus rigs)"
        ),
        DpyCommandSpec(
            op = "set_expression",
            signature = "dpy.set_expression(name='', mood='HAPPY', start_frame=0, duration=90)",
            category = CAT_CHARACTERS,
            description = "Applies facial acting mood (HAPPY, ANGRY, SAD, SURPRISED, SPEAKING, NEUTRAL)"
        ),
        DpyCommandSpec(
            op = "set_speaker",
            signature = "dpy.set_speaker(name='')",
            category = CAT_CHARACTERS,
            description = "Routes auto lip-sync speech audio to the named character (or 'ALL')"
        ),

        // Camera Director
        DpyCommandSpec(
            op = "add_camera",
            signature = "dpy.add_camera(name='Cam_1', x=0.0, y=2.0, z=6.0, fov=45.0, make_active=True)",
            category = CAT_CAMERA,
            description = "Spawns a director camera and optionally sets it active"
        ),
        DpyCommandSpec(
            op = "set_camera_fov",
            signature = "dpy.set_camera_fov(name='', fov=45.0, frame=-1)",
            category = CAT_CAMERA,
            description = "Sets camera FOV (15..120) and keyframes zoom when frame >= 0"
        ),
        DpyCommandSpec(
            op = "camera_roll",
            signature = "dpy.camera_roll(name='', deg=0.0)",
            category = CAT_CAMERA,
            description = "Sets cinematic Dutch roll angle (-35..35 deg)"
        ),
        DpyCommandSpec(
            op = "camera_look_at",
            signature = "dpy.camera_look_at(camName='', targetName='', follow=False, height_offset=1.15)",
            category = CAT_CAMERA,
            description = "Aims camera at target node with optional follow tracking and vertical aim height (0..2.5)"
        ),
        DpyCommandSpec(
            op = "camera_shake",
            signature = "dpy.camera_shake(camName='', preset='handheld', intensity=0.5)",
            category = CAT_CAMERA,
            description = "Applies deterministic camera shake (NONE, HANDHELD, IMPACT, EARTHQUAKE)"
        ),
        DpyCommandSpec(
            op = "camera_cut",
            signature = "dpy.camera_cut(frame=0, camName='Camera 1', blendFrames=0)",
            category = CAT_CAMERA,
            description = "Schedules a hard cut (blendFrames=0) or smooth camera blend cut on the timeline"
        ),

        // Primitives & Modifiers
        DpyCommandSpec(
            op = "add_primitive",
            signature = "dpy.add_primitive(kind='cube', name='', x=0.0, y=0.0, z=0.0, rx=0.0, ry=0.0, rz=0.0, sx=1.0, sy=1.0, sz=1.0, color='#38BDF8')",
            category = CAT_PRIMITIVES,
            description = "Spawns a primitive (cube, sphere, uv_sphere, cylinder, cone, pyramid, plane, torus, capsule, circle)"
        ),
        DpyCommandSpec(
            op = "create_mesh",
            signature = "dpy.create_mesh(name='CustomMesh', vertices=None, faces=None, color='#38BDF8')",
            category = CAT_PRIMITIVES,
            description = "Builds custom indexed mesh from [[x,y,z],...] vertices and [[i0,i1,i2],...] faces"
        ),
        DpyCommandSpec(
            op = "add_terrain",
            signature = "dpy.add_terrain(name='Terrain', size=16.0, height=3.5, seed=42, resolution=24, color='#4D7C52')",
            category = CAT_PRIMITIVES,
            description = "Generates deterministic fBm mountain terrain"
        ),
        DpyCommandSpec(
            op = "array_linear",
            signature = "dpy.array_linear(kind='cube', prefix='Item', count=5, startX=0.0, startY=0.5, startZ=0.0, stepX=1.5, stepY=0.0, stepZ=0.0, rotStepY=0.0, sx=1.0, sy=1.0, sz=1.0, color='#38BDF8')",
            category = CAT_PRIMITIVES,
            description = "Creates a GPU-instanced linear array of primitives"
        ),
        DpyCommandSpec(
            op = "array_radial",
            signature = "dpy.array_radial(kind='cylinder', prefix='Pillar', count=8, radius=5.0, centerX=0.0, centerY=0.0, centerZ=0.0, sx=0.5, sy=2.5, sz=0.5, color='#D4AF37')",
            category = CAT_PRIMITIVES,
            description = "Creates a radial ring array of primitives"
        ),
        DpyCommandSpec(
            op = "scatter",
            signature = "dpy.scatter(kind='cone', prefix='Prop', count=20, radius=10.0, seed=7, minScale=0.7, maxScale=1.6, color='#2E7D32')",
            category = CAT_PRIMITIVES,
            description = "Scatters seeded GPU-instanced props across a radius"
        ),
        DpyCommandSpec(
            op = "set_material",
            signature = "dpy.set_material(name='', color='#38BDF8', metallic=0.1, roughness=0.45)",
            category = CAT_PRIMITIVES,
            description = "Updates PBR base color, metallic, and roughness"
        ),
        DpyCommandSpec(
            op = "mirror",
            signature = "dpy.mirror(name='', axis='X')",
            category = CAT_PRIMITIVES,
            description = "Mirrors mesh symmetrically across X, Y, or Z (60K tri cap)"
        ),
        DpyCommandSpec(
            op = "subdivide",
            signature = "dpy.subdivide(name='', iterations=1, smooth=0.45)",
            category = CAT_PRIMITIVES,
            description = "Applies 1->4 smooth subdivision (60K tri cap)"
        ),
        DpyCommandSpec(
            op = "deform",
            signature = "dpy.deform(name='', mode='twist', factor=1.0, axis='Y')",
            category = CAT_PRIMITIVES,
            description = "Applies Simple Deform (TWIST, BEND, TAPER, WAVE)"
        ),
        DpyCommandSpec(
            op = "solidify",
            signature = "dpy.solidify(name='', thickness=0.12)",
            category = CAT_PRIMITIVES,
            description = "Extrudes shell thickness with watertight rim"
        ),
        DpyCommandSpec(
            op = "decimate",
            signature = "dpy.decimate(name='', ratio=0.5)",
            category = CAT_PRIMITIVES,
            description = "Reduces triangle count via vertex clustering"
        ),
        DpyCommandSpec(
            op = "merge",
            signature = "dpy.merge(names=None, out_name='MergedMesh')",
            category = CAT_PRIMITIVES,
            description = "Joins multiple static meshes into one combined mesh"
        ),
        DpyCommandSpec(
            op = "bevel",
            signature = "dpy.bevel(name='', amount=0.08)",
            category = CAT_PRIMITIVES,
            description = "Adds smooth edge chamfers to a mesh"
        ),
        DpyCommandSpec(
            op = "displace",
            signature = "dpy.displace(name='', strength=0.15, freq=2.5, seed=42)",
            category = CAT_PRIMITIVES,
            description = "Applies 3D fBm noise surface displacement"
        ),
        DpyCommandSpec(
            op = "auto_uv",
            signature = "dpy.auto_uv(name='', mode='box')",
            category = CAT_PRIMITIVES,
            description = "Recalculates clean Box or Cylindrical UVs"
        ),
        DpyCommandSpec(
            op = "wireframe",
            signature = "dpy.wireframe(name='', thickness=0.04)",
            category = CAT_PRIMITIVES,
            description = "Converts mesh edges into 3D tubular wireframe struts"
        ),
        DpyCommandSpec(
            op = "voxel_remesh",
            signature = "dpy.voxel_remesh(name='', voxel_size=0.22)",
            category = CAT_PRIMITIVES,
            description = "Remeshes geometry into a crisp voxelized block surface"
        ),
        DpyCommandSpec(
            op = "low_poly_facet",
            signature = "dpy.low_poly_facet(name='', jitter=0.0)",
            category = CAT_PRIMITIVES,
            description = "Applies flat-shaded low-poly facets with optional organic jitter"
        ),
        DpyCommandSpec(
            op = "cast_sphere",
            signature = "dpy.cast_sphere(name='', factor=0.8)",
            category = CAT_PRIMITIVES,
            description = "Spherifies mesh vertices toward a sphere around centroid"
        ),
        DpyCommandSpec(
            op = "inflate",
            signature = "dpy.inflate(name='', amount=0.12)",
            category = CAT_PRIMITIVES,
            description = "Pushes vertices outward/inward along welded smooth normals"
        ),
        DpyCommandSpec(
            op = "ground_snap",
            signature = "dpy.ground_snap(name='')",
            category = CAT_PRIMITIVES,
            description = "Shifts mesh vertices so bottom sits cleanly at Y=0"
        ),
        DpyCommandSpec(
            op = "explode_pieces",
            signature = "dpy.explode_pieces(name='', pieces=8, spread=1.2)",
            category = CAT_PRIMITIVES,
            description = "Splits mesh into radial shard nodes for shatter/physics effects"
        ),
        DpyCommandSpec(
            op = "squash_stretch",
            signature = "dpy.squash_stretch(name='', amount=0.35, axis='Y')",
            category = CAT_PRIMITIVES,
            description = "Applies volume-preserving cartoon squash & stretch along X/Y/Z"
        ),
        DpyCommandSpec(
            op = "snap_to_terrain",
            signature = "dpy.snap_to_terrain(name='', terrain_name='', align_slope=False)",
            category = CAT_PRIMITIVES,
            description = "Snaps a node's Y position flush onto a terrain mesh surface with optional slope alignment"
        ),
        DpyCommandSpec(
            op = "auto_smooth",
            signature = "dpy.auto_smooth(name='', angle_deg=35.0)",
            category = CAT_PRIMITIVES,
            description = "Splits hard crease edges above angle_deg while smoothing curves"
        ),
        DpyCommandSpec(
            op = "clean_mesh",
            signature = "dpy.clean_mesh(name='', merge_dist=0.001)",
            category = CAT_PRIMITIVES,
            description = "Welds duplicate vertices and strips degenerate triangles"
        ),
        DpyCommandSpec(
            op = "screw_helix",
            signature = "dpy.screw_helix(name='', turns=2.0, height=2.5, steps=24)",
            category = CAT_PRIMITIVES,
            description = "Sweeps a helical spiral/spring geometry around the Y axis"
        ),
        DpyCommandSpec(
            op = "shear",
            signature = "dpy.shear(name='', amount=0.4, axis='X', along='Y')",
            category = CAT_PRIMITIVES,
            description = "Slants mesh vertices along axis proportional to along-axis height"
        ),
        DpyCommandSpec(
            op = "flip_normals",
            signature = "dpy.flip_normals(name='')",
            category = CAT_PRIMITIVES,
            description = "Reverses triangle winding and flips all surface normals"
        ),
        DpyCommandSpec(
            op = "bulge",
            signature = "dpy.bulge(name='', strength=0.35, axis='Y')",
            category = CAT_PRIMITIVES,
            description = "Smoothly bulges or pinches the midsection along an axis"
        ),
        DpyCommandSpec(
            op = "paint_gradient",
            signature = "dpy.paint_gradient(name='', bottom_color='#1E3A8A', top_color='#F59E0B', axis='Y')",
            category = CAT_PRIMITIVES,
            description = "Applies a two-color vertex gradient along X, Y, or Z"
        ),
        DpyCommandSpec(
            op = "uv_transform",
            signature = "dpy.uv_transform(name='', scale_u=2.0, scale_v=2.0, offset_u=0.0, offset_v=0.0, rotate_deg=0.0)",
            category = CAT_PRIMITIVES,
            description = "Tiles, offsets, and rotates mesh UV coordinates"
        ),
        DpyCommandSpec(
            op = "normalize_scale",
            signature = "dpy.normalize_scale(name='', target_size=2.0)",
            category = CAT_PRIMITIVES,
            description = "Centers X/Z, snaps bottom to Y=0, and scales max dimension to target_size"
        ),

        // Geometry Nodes & Particles
        DpyCommandSpec(
            op = "create_lathe",
            signature = "dpy.create_lathe(name='Lathe', points=None, segments=24, color='#D97706')",
            category = CAT_GEONODES,
            description = "Revolves 2D profile or preset (kalash, clay_pot, diya, temple_dome, vase) 360 deg"
        ),
        DpyCommandSpec(
            op = "create_tube",
            signature = "dpy.create_tube(name='Tube', points=None, radius=0.12, color='#38BDF8', radial_segments=12, steps=24)",
            category = CAT_GEONODES,
            description = "Sweeps a smooth 3D tube along [[x,y,z],...] control points"
        ),
        DpyCommandSpec(
            op = "add_tree",
            signature = "dpy.add_tree(name='Tree', style='mango', x=0.0, y=0.0, z=0.0, seed=7, height=3.2)",
            category = CAT_GEONODES,
            description = "Spawns a vertex-colored procedural tree (MANGO, PINE, PALM, BANYAN)"
        ),
        DpyCommandSpec(
            op = "add_cloud",
            signature = "dpy.add_cloud(name='Cloud', x=0.0, y=3.5, z=0.0, radius=1.2, seed=11)",
            category = CAT_GEONODES,
            description = "Spawns a fluffy multi-lobe procedural cloud"
        ),
        DpyCommandSpec(
            op = "add_rock",
            signature = "dpy.add_rock(name='Rock', x=0.0, y=0.0, z=0.0, radius=1.0, seed=11)",
            category = CAT_GEONODES,
            description = "Spawns an organic noise-sculpted boulder"
        ),
        DpyCommandSpec(
            op = "emit_particles",
            signature = "dpy.emit_particles(preset='flower_petals', count=24, radius=4.0, start_frame=0, end_frame=90, seed=13)",
            category = CAT_GEONODES,
            description = "Bakes GPU-instanced animated particles (RAIN, FLOWER_PETALS, FIREFLIES, SNOW)"
        ),

        // Physics & Cloth
        DpyCommandSpec(
            op = "set_physics",
            signature = "dpy.set_physics(name='', dynamic=True, mass=1.0, bounciness=0.45)",
            category = CAT_PHYSICS,
            description = "Enables Jolt 3D rigid-body physics (dynamic or static floor)"
        ),
        DpyCommandSpec(
            op = "add_cloth",
            signature = "dpy.add_cloth(preset='flag', name='Cloth', x=0.0, y=2.5, z=0.0, wind=4.0)",
            category = CAT_PHYSICS,
            description = "Adds live Verlet wind-simulated cloth (FLAG, CURTAIN, CAPE, DUPATTA)"
        ),
        DpyCommandSpec(
            op = "bake_physics",
            signature = "dpy.bake_physics(start_frame=0, end_frame=120)",
            category = CAT_PHYSICS,
            description = "Runs Jolt rigid-body simulation and bakes keyframes onto the timeline"
        ),
        DpyCommandSpec(
            op = "bake_ragdoll",
            signature = "dpy.bake_ragdoll(name='', impulse=3.5, start_frame=0, end_frame=120)",
            category = CAT_PHYSICS,
            description = "Runs multi-limb ragdoll physics bake on a rigged character"
        ),

        // Transforms & Animation
        DpyCommandSpec(
            op = "move",
            signature = "dpy.move(name='', x=0.0, y=0.0, z=0.0)",
            category = CAT_TRANSFORMS,
            description = "Sets node position"
        ),
        DpyCommandSpec(
            op = "rotate",
            signature = "dpy.rotate(name='', rx=0.0, ry=0.0, rz=0.0)",
            category = CAT_TRANSFORMS,
            description = "Sets node Euler XYZ rotation in degrees"
        ),
        DpyCommandSpec(
            op = "scale",
            signature = "dpy.scale(name='', sx=1.0, sy=None, sz=None)",
            category = CAT_TRANSFORMS,
            description = "Sets node scale (passing scalar sx auto-coerces uniform sx, sx, sx)"
        ),
        DpyCommandSpec(
            op = "delete",
            signature = "dpy.delete(name='')",
            category = CAT_TRANSFORMS,
            description = "Removes a node and its keyframes/cuts"
        ),
        DpyCommandSpec(
            op = "parent",
            signature = "dpy.parent(child_name='', parent_name='', bone_name='')",
            category = CAT_TRANSFORMS,
            description = "Parents a child node to a parent node (and optional skeleton bone like r_forearm)"
        ),
        DpyCommandSpec(
            op = "set_visibility",
            signature = "dpy.set_visibility(name='', visible=True, frame=0)",
            category = CAT_TRANSFORMS,
            description = "Keyframes node visibility on/off at frame"
        ),
        DpyCommandSpec(
            op = "keyframe",
            signature = "dpy.keyframe(name='', frame=0, x=0.0, y=0.0, z=0.0)",
            category = CAT_TRANSFORMS,
            description = "Records a smooth POSITION keyframe"
        ),
        DpyCommandSpec(
            op = "keyframe_transform",
            signature = "dpy.keyframe_transform(name='', frame=0, x=0.0, y=0.0, z=0.0, rx=0.0, ry=0.0, rz=0.0, sx=1.0, sy=1.0, sz=1.0)",
            category = CAT_TRANSFORMS,
            description = "Records POSITION, ROTATION, and SCALE keyframes together at frame"
        ),
        DpyCommandSpec(
            op = "animate_orbit",
            signature = "dpy.animate_orbit(name='', centerX=0.0, centerY=1.5, centerZ=0.0, radius=6.0, startFrame=0, endFrame=120, loops=1.0)",
            category = CAT_TRANSFORMS,
            description = "Keyframes a circular orbit path around a center point"
        ),
        DpyCommandSpec(
            op = "animate_along_path",
            signature = "dpy.animate_along_path(name='', points=None, start_frame=0, end_frame=90, auto_orient=True)",
            category = CAT_TRANSFORMS,
            description = "Keyframes Catmull-Rom spline motion + optional auto-orient rotation along waypoints"
        ),

        // Indian Story & Architecture Generators (37)
        DpyCommandSpec("add_stairs", "dpy.add_stairs(name='Stairs', steps=8, width=2.0, height=2.2, depth=3.0, x=0.0, y=0.0, z=0.0, color='#CBD5E1')", CAT_STORY_PACKS, "Spawns a stepped stone/concrete staircase"),
        DpyCommandSpec("add_arch", "dpy.add_arch(name='Arch', width=3.0, height=3.4, thickness=0.45, x=0.0, y=0.0, z=0.0, color='#D4B483')", CAT_STORY_PACKS, "Spawns a decorative doorway/temple arch"),
        DpyCommandSpec("add_house", "dpy.add_house(name='Village_House', width=3.6, depth=3.2, height=2.4, x=0.0, y=0.0, z=0.0, wall_color='#F5E6CA', roof_color='#B45309')", CAT_STORY_PACKS, "Spawns a vertex-colored village house with pitched terracotta roof"),
        DpyCommandSpec("add_water", "dpy.add_water(name='Pond', width=8.0, depth=8.0, x=0.0, y=0.05, z=0.0, color='#0EA5E9')", CAT_STORY_PACKS, "Spawns a rippled low-poly pond or river water sheet"),
        DpyCommandSpec("add_fence", "dpy.add_fence(name='Fence', length=6.0, height=1.1, posts=6, x=0.0, y=0.0, z=0.0, color='#8B5A2B')", CAT_STORY_PACKS, "Spawns a rustic wooden/bamboo village fence"),
        DpyCommandSpec("add_road", "dpy.add_road(name='Village_Road', length=12.0, width=3.2, x=0.0, y=0.02, z=0.0, color='#57534E')", CAT_STORY_PACKS, "Spawns a village road segment with curbs and markings"),
        DpyCommandSpec("add_gear", "dpy.add_gear(name='Gear', teeth=12, radius=1.0, thickness=0.25, x=0.0, y=1.0, z=0.0, color='#94A3B8')", CAT_STORY_PACKS, "Spawns a mechanical spur gear"),
        DpyCommandSpec("add_temple_tower", "dpy.add_temple_tower(name='Mandir_Shikhara', height=6.5, width=3.2, x=0.0, y=0.0, z=0.0, color='#E6A15C')", CAT_STORY_PACKS, "Spawns a tiered Indian Mandir Shikhara with Amalaka and Kalash"),
        DpyCommandSpec("add_well", "dpy.add_well(name='Village_Well', radius=1.2, height=1.1, x=0.0, y=0.0, z=0.0, color='#9CA3AF')", CAT_STORY_PACKS, "Spawns a circular stone village well with pulley and bucket"),
        DpyCommandSpec("add_campfire", "dpy.add_campfire(name='Campfire', radius=0.8, x=0.0, y=0.0, z=0.0)", CAT_STORY_PACKS, "Spawns a stone-ringed village campfire with logs and stylized flames"),
        DpyCommandSpec("add_boat", "dpy.add_boat(name='Desi_Boat', length=3.8, width=1.2, x=0.0, y=0.0, z=0.0, color='#92400E')", CAT_STORY_PACKS, "Spawns a traditional wooden river boat (Nauka) with oar"),
        DpyCommandSpec("add_grass_patch", "dpy.add_grass_patch(name='Grass_Patch', radius=2.5, blades=24, x=0.0, y=0.0, z=0.0, color='#22C55E')", CAT_STORY_PACKS, "Spawns a multi-blade stylized grass patch"),
        DpyCommandSpec("add_lamp_post", "dpy.add_lamp_post(name='Lamp_Post', height=4.2, x=0.0, y=0.0, z=0.0, add_light=True, color='#334155')", CAT_STORY_PACKS, "Spawns a village/street lamp post with optional warm point light"),
        DpyCommandSpec("add_charpai", "dpy.add_charpai(name='Charpai', length=1.9, width=0.95, x=0.0, y=0.0, z=0.0, color='#A16207')", CAT_STORY_PACKS, "Spawns a traditional woven Indian Charpai / Khatiya cot"),
        DpyCommandSpec("add_signboard", "dpy.add_signboard(name='Signboard', width=1.6, height=1.8, x=0.0, y=0.0, z=0.0, color='#B45309')", CAT_STORY_PACKS, "Spawns a twin-post village signboard"),
        DpyCommandSpec("add_handpump", "dpy.add_handpump(name='Handpump', height=1.35, x=0.0, y=0.0, z=0.0, color='#1D4ED8')", CAT_STORY_PACKS, "Spawns an Indian village cast-iron handpump on concrete pad"),
        DpyCommandSpec("add_haystack", "dpy.add_haystack(name='Haystack', radius=1.4, height=1.8, x=0.0, y=0.0, z=0.0, color='#EAB308')", CAT_STORY_PACKS, "Spawns a golden village straw haystack"),
        DpyCommandSpec("add_tea_stall", "dpy.add_tea_stall(name='Chai_Stall', width=2.8, depth=1.8, height=2.5, x=0.0, y=0.0, z=0.0, color='#D97706')", CAT_STORY_PACKS, "Spawns a Desi Chai Tapri stall with canopy, counter, kettle & cups"),
        DpyCommandSpec("add_temple_bell", "dpy.add_temple_bell(name='Temple_Bell', scale=1.0, x=0.0, y=2.6, z=0.0, color='#F59E0B')", CAT_STORY_PACKS, "Spawns a hanging brass temple bell (Ghanta)"),
        DpyCommandSpec("add_chulha", "dpy.add_chulha(name='Mitti_Chulha', scale=1.0, x=0.0, y=0.0, z=0.0, color='#A8A29E')", CAT_STORY_PACKS, "Spawns a traditional clay Mitti Chulha stove with Handi pot"),
        DpyCommandSpec("add_school_desk", "dpy.add_school_desk(name='School_Desk', width=1.4, x=0.0, y=0.0, z=0.0, color='#92400E')", CAT_STORY_PACKS, "Spawns a classroom wooden school desk with attached bench"),
        DpyCommandSpec("add_bullock_cart", "dpy.add_bullock_cart(name='Bullock_Cart', x=0.0, y=0.0, z=0.0, scale=1.0, color='#92400E')", CAT_STORY_PACKS, "Spawns a village bullock cart (Bailgadi) with spoked wheels & canopy"),
        DpyCommandSpec("add_auto_rickshaw", "dpy.add_auto_rickshaw(name='Auto_Rickshaw', x=0.0, y=0.0, z=0.0, scale=1.0, color='#16A34A')", CAT_STORY_PACKS, "Spawns an Indian green-and-yellow 3-wheeler Auto-Rickshaw"),
        DpyCommandSpec("add_tractor", "dpy.add_tractor(name='Village_Tractor', x=0.0, y=0.0, z=0.0, scale=1.0, color='#DC2626')", CAT_STORY_PACKS, "Spawns a village farm tractor with big rear wheels and exhaust"),
        DpyCommandSpec("add_bicycle", "dpy.add_bicycle(name='Desi_Bicycle', x=0.0, y=0.0, z=0.0, scale=1.0, color='#1E293B')", CAT_STORY_PACKS, "Spawns a classic Indian bicycle with spoked wheels & carrier"),
        DpyCommandSpec("add_jeep", "dpy.add_jeep(name='Village_Jeep', x=0.0, y=0.0, z=0.0, scale=1.0, color='#3F6212')", CAT_STORY_PACKS, "Spawns an open-top village Jeep with 4 wheels and roll bar"),
        DpyCommandSpec("add_cow", "dpy.add_cow(name='Desi_Cow', x=0.0, y=0.0, z=0.0, scale=1.0, color='#F8FAFC')", CAT_STORY_PACKS, "Spawns a stylized Indian Zebu cow (Gai) with hump and horns"),
        DpyCommandSpec("add_dog", "dpy.add_dog(name='Village_Dog', x=0.0, y=0.0, z=0.0, scale=1.0, color='#B45309')", CAT_STORY_PACKS, "Spawns a friendly low-poly village dog"),
        DpyCommandSpec("add_bird", "dpy.add_bird(name='Story_Bird', x=0.0, y=2.5, z=0.0, scale=1.0, color='#0EA5E9')", CAT_STORY_PACKS, "Spawns a gliding low-poly story bird"),
        DpyCommandSpec("add_elephant", "dpy.add_elephant(name='Temple_Elephant', x=0.0, y=0.0, z=0.0, scale=1.0, color='#64748B')", CAT_STORY_PACKS, "Spawns an Indian temple elephant with tusks, trunk & festive saddle cloth"),
        DpyCommandSpec("add_weapon", "dpy.add_weapon(name='Divine_Weapon', kind='SWORD', x=0.0, y=1.0, z=0.0, scale=1.0, color='#F59E0B')", CAT_STORY_PACKS, "Spawns a mythic weapon (SWORD, BOW, GADA, STAFF)"),
        DpyCommandSpec("add_throne", "dpy.add_throne(name='Royal_Throne', x=0.0, y=0.0, z=0.0, scale=1.0, color='#D4AF37')", CAT_STORY_PACKS, "Spawns a golden Singhasan royal throne with velvet cushion"),
        DpyCommandSpec("add_emotion_icon", "dpy.add_emotion_icon(name='Emotion_Icon', kind='HEART', x=0.0, y=2.4, z=0.0, scale=0.6, color='#EF4444')", CAT_STORY_PACKS, "Spawns a 3D comic emotion icon (HEART, IDEA, EXCLAMATION, QUESTION)"),
        DpyCommandSpec("add_magic_aura", "dpy.add_magic_aura(name='Divine_Halo', radius=1.2, x=0.0, y=1.5, z=0.0, color='#FACC15', rotate=True)", CAT_STORY_PACKS, "Spawns a radiant Divine Halo / Chakra ring with optional 360-deg spin keyframes"),
        DpyCommandSpec("add_lightning", "dpy.add_lightning(name='Lightning_Bolt', height=5.0, x=0.0, y=0.0, z=0.0, seed=7, color='#38BDF8')", CAT_STORY_PACKS, "Spawns a jagged branched 3D lightning bolt"),
        DpyCommandSpec("add_dust_puff", "dpy.add_dust_puff(name='Dust_Puff', radius=1.0, x=0.0, y=0.4, z=0.0, seed=5, color='#D6D3D1')", CAT_STORY_PACKS, "Spawns a cartoon multi-lobe dust puff cloud"),
        DpyCommandSpec("add_waterfall", "dpy.add_waterfall(name='Waterfall', width=2.2, height=4.5, x=0.0, y=0.0, z=0.0, color='#38BDF8')", CAT_STORY_PACKS, "Spawns a cascading 3D waterfall with frothy splash foam"),

        // Layers, Atmosphere & Export Pro (15)
        DpyCommandSpec("begin_layer", "dpy.begin_layer(name='Default')", CAT_STUDIO_PRO, "Sets active scene layer/collection so subsequent spawned objects inherit this layer"),
        DpyCommandSpec("set_layer_visible", "dpy.set_layer_visible(name='Default', visible=True)", CAT_STUDIO_PRO, "Shows or hides every object assigned to a scene layer"),
        DpyCommandSpec("clear_layer", "dpy.clear_layer(name='Default')", CAT_STUDIO_PRO, "Deletes all objects in the named scene layer while preserving other layers"),
        DpyCommandSpec("duplicate_linked", "dpy.duplicate_linked(source_name='', new_name='', x=0.0, y=0.0, z=0.0)", CAT_STUDIO_PRO, "Creates a zero-extra-RAM linked mesh instance sharing GPU geometry with source_name"),
        DpyCommandSpec("set_cast_shadow", "dpy.set_cast_shadow(name='', enabled=True)", CAT_STUDIO_PRO, "Enables or disables shadow map casting for a specific object"),
        DpyCommandSpec("set_emission", "dpy.set_emission(name='', strength=1.0, color_hex='#FFFFFF')", CAT_STUDIO_PRO, "Sets self-illuminated PBR emission glow strength (0..3) and color"),
        DpyCommandSpec("set_wetness", "dpy.set_wetness(name='', wetness=0.5)", CAT_STUDIO_PRO, "Sets PBR rain/surface wetness (0..1) darkening albedo and tightening specular highlights"),
        DpyCommandSpec("set_pivot", "dpy.set_pivot(name='', mode='BOTTOM_CENTER', x=0.0, y=0.0, z=0.0)", CAT_STUDIO_PRO, "Repositions object origin (CENTER, BOTTOM_CENTER, CUSTOM) while preserving world vertex positions"),
        DpyCommandSpec("set_sun_angles", "dpy.set_sun_angles(azimuth_deg=35.0, elevation_deg=42.0)", CAT_STUDIO_PRO, "Sets real-time 3D directional sun azimuth (-180..180) and elevation (4..88) angles"),
        DpyCommandSpec("set_sky_panorama", "dpy.set_sky_panorama(image_path='', rotation_deg=0.0, exposure=1.0)", CAT_STUDIO_PRO, "Applies or clears a 360-deg equirectangular sky panorama image with rotation and exposure"),
        DpyCommandSpec("add_backdrop_plane", "dpy.add_backdrop_plane(name='Backdrop', image_path='', width=16.0, height=9.0, emission=1.0)", CAT_STUDIO_PRO, "Spawns a shadowless self-lit backdrop image plane on the Backdrop layer"),
        DpyCommandSpec("set_height_fog", "dpy.set_height_fog(density=0.25, height=4.0, color_hex='#B8C9DC')", CAT_STUDIO_PRO, "Configures vertical ground mist height fog density (0..1), height (0.5..25m), and color"),
        DpyCommandSpec("set_bloom", "dpy.set_bloom(intensity=0.35)", CAT_STUDIO_PRO, "Sets subtle post-process soft bloom halo intensity (0..1, 0 = zero overhead)"),
        DpyCommandSpec("set_light_mask", "dpy.set_light_mask(light_name='', mask_mode='ALL')", CAT_STUDIO_PRO, "Sets light-linking mask (ALL, SCENE, SKY_BACKDROP) on a light or object"),
        DpyCommandSpec("set_aspect_ratio", "dpy.set_aspect_ratio(preset='16:9')", CAT_STUDIO_PRO, "Sets viewport safe-frame and MP4 export aspect ratio (16:9, 9:16, 1:1)"),

        // Phase 2: Parametric Landscapes, 3D Clouds, God Rays, Ambient Particles & Pro Motion (9)
        DpyCommandSpec("add_landscape", "dpy.add_landscape(name='Mountain', preset='ALPINE', noise='RIDGED', size=24.0, height=6.0, seed=42, sea_level=0.0, erosion=0.35)", CAT_STUDIO_PRO, "Spawns a parametric mountain/terrain landscape with auto-painted biome vertex colors"),
        DpyCommandSpec("paint_terrain_biomes", "dpy.paint_terrain_biomes(name='', snow_line=0.72, cliff_slope=0.68, sea_level=0.05)", CAT_STUDIO_PRO, "Auto-paints Snow, Cliff Rock, Valley Grass & Coastal Sand vertex colors onto a terrain mesh"),
        DpyCommandSpec("add_cloud_cluster", "dpy.add_cloud_cluster(name='Cloud_Cluster', puffs=10, scale=4.0, roughness=0.45, storminess=0.4, seed=7)", CAT_STUDIO_PRO, "Spawns a sculpted 3D cloud cluster (5..18 puffs) with sunlit crest & storm underside shading"),
        DpyCommandSpec("add_light_beam", "dpy.add_light_beam(name='Light_Beam', length=12.0, radius=2.5, color_hex='#FFE8B0', intensity=0.55, softness=1.6)", CAT_STUDIO_PRO, "Spawns a Fresnel-faded additive volumetric god-ray light beam cone"),
        DpyCommandSpec("add_particles", "dpy.add_particles(name='Particles', preset='DUST', count=80, area=12.0, speed=1.0, seed=11)", CAT_STUDIO_PRO, "Spawns a deterministic GPU-instanced ambient particle emitter (DUST, RAIN, SNOW, FIREFLIES, BIRDS; max 250)"),
        DpyCommandSpec("set_keyframe_easing", "dpy.set_keyframe_easing(name='', frame=0, easing='EASE_IN_OUT')", CAT_STUDIO_PRO, "Sets keyframe easing curve (LINEAR, EASE_IN_OUT, BOUNCE, ELASTIC, OVERSHOOT) on an object's keyframe"),
        DpyCommandSpec("animate_sway", "dpy.animate_sway(name='', axis='Z', amplitude_deg=6.0, speed=1.5, phase=0.0)", CAT_STUDIO_PRO, "Attaches a deterministic looping wind/sway oscillation modifier along X, Y, or Z"),
        DpyCommandSpec("animate_spin", "dpy.animate_spin(name='', axis='Y', deg_per_sec=45.0)", CAT_STUDIO_PRO, "Attaches a deterministic continuous spin rotation modifier in degrees per second"),
        DpyCommandSpec("animate_flicker", "dpy.animate_flicker(light_name='', min_intensity=0.6, max_intensity=1.2, speed=6.0, seed=3)", CAT_STUDIO_PRO, "Attaches deterministic fire/lantern intensity flicker to a light or volumetric light beam"),

        // Phase 3: Open-World PCG Biome Scatter, Dynamic Weather, Heightmap + Carve, Cull Distance & Terrain-Follow (6 new)
        DpyCommandSpec("import_heightmap_terrain", "dpy.import_heightmap_terrain(name='Heightmap_Terrain', image_path='', size=30.0, height=8.0)", CAT_STUDIO_PRO, "Creates a 3D terrain mesh from a local grayscale heightmap image (grid <= 64x64) with auto-biomes"),
        DpyCommandSpec("carve_terrain_path", "dpy.carve_terrain_path(terrain_name='', width=3.0, depth=1.2, valley_smooth=0.45, seed=7)", CAT_STUDIO_PRO, "Flattens low valleys and carves a meandering river/road channel across a terrain mesh"),
        DpyCommandSpec("scatter_on_terrain", "dpy.scatter_on_terrain(terrain_name='', source_name='', count=60, min_height=0.05, max_height=0.65, max_slope_deg=28.0, min_scale=0.8, max_scale=1.35, seed=42)", CAT_STUDIO_PRO, "Deterministically scatters up to 300 GPU-instanced copies filtered by terrain elevation & slope"),
        DpyCommandSpec("set_weather_preset", "dpy.set_weather_preset(preset='SNOWY_ALPS', intensity=0.8)", CAT_STUDIO_PRO, "Applies 1-click dynamic weather (CLEAR_SUNNY, SNOWY_ALPS, MONSOON_STORM, MISTY_DAWN, GOLDEN_SUNSET, NIGHT_MOON)"),
        DpyCommandSpec("set_cull_distance", "dpy.set_cull_distance(layer_name='Scatter', max_distance=45.0)", CAT_STUDIO_PRO, "Sets smart camera draw-distance culling in meters for a layer (0 = always visible)"),
        DpyCommandSpec("animate_terrain_follow", "dpy.animate_terrain_follow(object_name='', terrain_name='', start_x=-8.0, start_z=-8.0, end_x=8.0, end_z=8.0, start_frame=0, end_frame=90, align_slope=True)", CAT_STUDIO_PRO, "Generates terrain-hugging path keyframes with exact surface Y and optional slope pitch/roll alignment"),

        // Phase 4A: Offline Auto-Rig (6 Species), AI Bone Control, Socket Attachment & Creature Motion (7 new; pose_bone upgraded)
        DpyCommandSpec("auto_rig_mesh", "dpy.auto_rig_mesh(mesh_name='', template='HUMAN')", CAT_CHARACTERS, "Auto-fits a 6-species skeleton (HUMAN, QUADRUPED, BIRD, SNAKE, DRAGON, OCTOPUS) and binds Geodesic Voxel skinning with Dual Quaternion Skinning"),
        DpyCommandSpec("list_bones", "dpy.list_bones(node_name='')", CAT_CHARACTERS, "Logs the complete bone hierarchy and rest offsets of any rigged node to the console"),
        DpyCommandSpec("reset_pose", "dpy.reset_pose(node_name='', frame=0)", CAT_CHARACTERS, "Resets all bone rotations on a rigged node back to bind pose (0,0,0) at the given frame"),
        DpyCommandSpec("attach_to_bone", "dpy.attach_to_bone(prop_name='', char_name='', bone_name='RightHand', ox=0.0, oy=0.0, oz=0.0)", CAT_CHARACTERS, "Attaches any prop/weapon/hat/saddle to a character's moving bone socket with local offset"),
        DpyCommandSpec("animate_bone_wave", "dpy.animate_bone_wave(node_name='', bone_prefix='Spine', axis='Y', amplitude_deg=18.0, speed=1.5, phase_lag=0.6, start_frame=0, end_frame=90)", CAT_CHARACTERS, "Generates traveling sine-wave bone keyframes along a bone chain (snakes, tails, dragon necks, tentacles)"),
        DpyCommandSpec("animate_wing_flap", "dpy.animate_wing_flap(node_name='', left_prefix='L_Wing', right_prefix='R_Wing', amplitude_deg=35.0, speed=2.0, start_frame=0, end_frame=90)", CAT_CHARACTERS, "Generates mirrored bird/dragon wing flapping keyframes with progressive outer-wing phase lag"),
        DpyCommandSpec("animate_quadruped_walk", "dpy.animate_quadruped_walk(node_name='', speed=1.0, stride_deg=24.0, body_weight=0.5, start_frame=0, end_frame=90)", CAT_CHARACTERS, "Generates a 4-legged diagonal phase-offset walk cycle with body sway and head/tail counter-balance"),

        // Phase 4B: Animated Water Lake, Surface Foliage/Moss, Hanging Vines, Match Real Height & Cinematic Vignette (5 new)
        DpyCommandSpec("add_water_lake", "dpy.add_water_lake(name='Water_Lake', width=20.0, length=20.0, y=0.0, wave_speed=1.0, deep_color_hex='#0E4D64')", CAT_STUDIO_PRO, "Spawns a 60 FPS GPU-animated procedural water lake with Gerstner ripples, Fresnel reflection and sun sparkle"),
        DpyCommandSpec("scatter_on_mesh", "dpy.scatter_on_mesh(target_mesh='', source_prop='', count=40, mode='TOP_MOSS', min_scale=0.6, max_scale=1.2, seed=42)", CAT_STUDIO_PRO, "Scatters up to 250 linked instanced props across any 3D mesh surface (TOP_MOSS, SIDE_VINES, or ALL)"),
        DpyCommandSpec("add_hanging_vines", "dpy.add_hanging_vines(target_mesh='', count=24, min_length=0.8, max_length=2.4, seed=17)", CAT_STUDIO_PRO, "Generates one batched draping hanging-vine mesh with green gradient and wind sway on side/overhang faces (<= 250)"),
        DpyCommandSpec("set_real_height", "dpy.set_real_height(name='', target_height_meters=1.75)", CAT_STUDIO_PRO, "Uniformly scales any 3D node so its exact world-space AABB height matches target meters (0.05m..200m)"),
        DpyCommandSpec("set_cinematic_vignette", "dpy.set_cinematic_vignette(strength=0.35)", CAT_STUDIO_PRO, "Sets radial cinematic vignette strength (0.0..1.0) for viewport and MP4 export (auto-bypassed in Green Screen mode)"),

        // Phase 4C: 10-Style Locomotion Director, Walk-to-Target, Smart Interactions, Action Duel & Crowd Surround (5 new)
        DpyCommandSpec("set_locomotion_style", "dpy.set_locomotion_style(name='', style='NORMAL', speed=1.0, blend_frames=10)", CAT_CHARACTERS, "Sets a 10-style procedural locomotion gait (NORMAL, SLOW, STEALTH, INJURED_LIMP, ZOMBIE, BOXING, HAPPY_DANCE, ELBOW_CRAWL, HAND_CRAWL, SPRINT) with smooth cubic crossfade"),
        DpyCommandSpec("walk_to_target", "dpy.walk_to_target(name='', target_x=0.0, target_z=0.0, style='NORMAL', start_frame=0, end_frame=90)", CAT_CHARACTERS, "Auto-turns and walks any character across flat or hilly terrain to (target_x, target_z) using any of the 10 locomotion styles"),
        DpyCommandSpec("interact_with_object", "dpy.interact_with_object(character='', prop='', action='WALK_SIT', start_frame=0)", CAT_CHARACTERS, "Choreographs smart object interactions (WALK_SIT, PICK_UP attaching prop to RightHand socket, JUMP_OVER obstacle, CROUCH)"),
        DpyCommandSpec("choreograph_duel", "dpy.choreograph_duel(fighter_a='', fighter_b='', style='SINGLE_SWORD', start_frame=0, slowmo_impact=True)", CAT_CHARACTERS, "Auto-faces two fighters and choreographs a synchronized sword/parry duel (SINGLE_SWORD, DUAL_SWORD, PARRY) with optional slow-mo impact clash"),
        DpyCommandSpec("choreograph_crowd_surround", "dpy.choreograph_crowd_surround(hero='', attackers_csv='', radius=3.0, start_frame=0)", CAT_CHARACTERS, "Positions comma-separated attackers evenly on a non-overlapping ring around hero with staggered turn-based strikes and hero counters"),

        // Phase 4D: Anime/Toon Cel Shader, Curve Hair Builder, Outfit Fit & Transfer, Spring Bones, Facial Expressions & Pro Color Grading (6 new)
        DpyCommandSpec("set_toon_shader", "dpy.set_toon_shader(name='', enabled=True, steps=3, outline_width=0.015, rim_strength=0.4, smooth_face_normals=True)", CAT_STUDIO_PRO, "Enables Anime/Toon Cel Shading (2-4 bands, ink outline, rim glow, Auto Smooth Face Normals) on any character or mesh"),
        DpyCommandSpec("create_hair_strand", "dpy.create_hair_strand(target_head='', style='PONYTAIL', count=8, length=0.45, taper=0.15, color='#2B1D14')", CAT_CHARACTERS, "Builds tapered low-poly hair strands (PONYTAIL, ANIME_BANGS, BOB_CUT, SPIKY, LONG_FLOW; <= 1500 tris) auto-snapped to target head"),
        DpyCommandSpec("fit_and_transfer_weights", "dpy.fit_and_transfer_weights(outfit_name='', body_name='', offset=0.012, thickness=0.008)", CAT_CHARACTERS, "Applies anti-poke-through offset + optional cloth thickness and transfers normalized Top-4 Dual Quaternion skin weights from rigged body to outfit"),
        DpyCommandSpec("add_spring_bone", "dpy.add_spring_bone(node_name='', bone_name='', stiffness=0.45, damping=0.25, gravity=0.3)", CAT_CHARACTERS, "Attaches deterministic 60 FPS spring/jiggle secondary physics to a bone or hair/cape attachment"),
        DpyCommandSpec("set_facial_expression", "dpy.set_facial_expression(node_name='', preset='SMILE', weight=1.0, auto_blink=True)", CAT_CHARACTERS, "Applies facial expression preset (NEUTRAL, SMILE, ANGRY, SURPRISED, BLINK, WINK) with automatic natural eye blink preserving Lip-Sync"),
        DpyCommandSpec("set_color_grading", "dpy.set_color_grading(preset='NEUTRAL', exposure=0.0, contrast=1.0, saturation=1.0, temperature=0.0)", CAT_STUDIO_PRO, "Sets built-in Pro Color Grading (NEUTRAL, ANIME_VIBRANT, SUNSET_NEON, WARM_CINEMA, NOIR) for viewport & MP4 export (auto-bypassed in Green Screen)"),

        // Phase 5: Unified AI Telemetry, Vault Spawning & Modular 3D Modeling (9 new; 161 -> 170)
        DpyCommandSpec("get_scene_summary", "dpy.get_scene_summary()", CAT_STAGE, "Logs a compact live A-to-Z summary of current scene nodes, timeline, map bounds, and vault assets"),
        DpyCommandSpec("spawn_vault_asset", "dpy.spawn_vault_asset(asset_name='', node_name='', x=0.0, y=0.0, z=0.0, scale=1.0)", CAT_STAGE, "Spawns an asset from the local Asset Vault by name at (x, y, z) with uniform scale"),
        DpyCommandSpec("add_camera_shot", "dpy.add_camera_shot(start_frame=0, end_frame=60, cam_x=0.0, cam_y=2.0, cam_z=6.0, target_x=0.0, target_y=1.0, target_z=0.0, fov=45.0)", CAT_CAMERA, "Creates an aimed shot camera looking at target and schedules its timeline cut marker at start_frame"),
        DpyCommandSpec("add_loft_limb", "dpy.add_loft_limb(name='Loft_Limb', rings_csv='0.0,0.12,0.10;0.5,0.08,0.07', segments=12, mirror_x=False, smooth=True, color='#E0AC69', pos=(0.0, 0.0, 0.0), rot=(0.0, 0.0, 0.0), roughness=0.5, metallic=0.0, parent='')", CAT_PRIMITIVES, "Lofts an organic cross-section mesh from semicolon-separated 'y,rx,rz' rings with optional X-mirroring, smooth normals, transform, PBR roughness/metallic, and parent"),
        DpyCommandSpec("mirror_part", "dpy.mirror_part(source_name='', new_name='', axis='X')", CAT_PRIMITIVES, "Clones a modular 3D part mirrored across X/Y/Z with reversed triangle winding for outward unit normals"),
        DpyCommandSpec("add_limb_between", "dpy.add_limb_between(name='Limb', x1=0.0, y1=0.0, z1=0.0, x2=0.0, y2=0.5, z2=0.0, r1=0.08, r2=0.06, color='#E0AC69')", CAT_PRIMITIVES, "Builds a tapered capsule/limb mesh connecting exact 3D points (x1,y1,z1) -> (x2,y2,z2) with zero floating gaps"),
        DpyCommandSpec("get_bounds", "dpy.get_bounds(name='')", CAT_TRANSFORMS, "Logs world-space AABB min/max/size/center of any named node in meters"),
        DpyCommandSpec("verify_assembly", "dpy.verify_assembly(prefix='')", CAT_PRIMITIVES, "Audits all modular parts matching prefix for >8cm floating gaps or degenerate zero-size geometry"),
        DpyCommandSpec("animate_assembly", "dpy.animate_assembly(prefix='', start_frame=0, end_frame=90, explode_dist=2.5)", CAT_TRANSFORMS, "Generates smooth exploded-view -> reassembly keyframes for all modular parts matching prefix"),

        // Phase 5B: Scriptable 2-Bone & FABRIK IK, Limb Pinning, Smart In-Betweening & Auto-Rig Audit (4 new; 170 -> 174)
        DpyCommandSpec("solve_ik", "dpy.solve_ik(node_name='', chain='R_ARM', target_x=0.0, target_y=1.2, target_z=0.5, pole_x=0.0, pole_y=0.0, pole_z=0.0, frame=0)", CAT_CHARACTERS, "Solves 2-bone analytical IK (L_ARM, R_ARM, L_LEG, R_LEG) or multi-bone FABRIK chain IK (TAIL, SPINE, NECK, TENTACLE, L_WING, R_WING) with pole vector and reach clamping, keyframing at frame"),
        DpyCommandSpec("pin_limb", "dpy.pin_limb(node_name='', chain='L_LEG', pin_x=0.0, pin_y=0.0, pin_z=0.0, start_frame=0, end_frame=60)", CAT_CHARACTERS, "Pins any limb effector to exact world coordinates across start_frame..end_frame using per-frame IK to eliminate foot sliding or hand drift"),
        DpyCommandSpec("inbetween_pose", "dpy.inbetween_pose(node_name='', start_frame=0, end_frame=30, style='SMOOTH', arc_height=0.15)", CAT_CHARACTERS, "Generates intermediate quaternion-SLERP breakdown keyframes between blocking frames (SMOOTH, ANTICIPATION, SQUAT_RISE, REACH_STRIKE, MOVING_HOLD)"),
        DpyCommandSpec("verify_rig", "dpy.verify_rig(node_name='')", CAT_CHARACTERS, "Audits a rigged node for bone count, mesh-bounds containment, left/right symmetry delta (mm), and ground-foot contact delta (mm)"),

        // Phase 6: Procedural Physical HDRI, AgX/ACES Tonemap, 13 Triplanar PBR Textures, Skin/Clearcoat & 1-Click Auto-Fit (5 new; 174 -> 179)
        DpyCommandSpec("set_procedural_hdri", "dpy.set_procedural_hdri(preset='GOLDEN_HOUR', sun_elevation=18.0, turbidity=2.5, ozone=1.0, exposure=1.0, tonemap='AGX')", CAT_STUDIO_PRO, "Configures procedural physical HDRI sky dome + real-time IBL reflections (STUDIO_SOFTBOX, GOLDEN_HOUR, BLUE_HOUR, MIDDAY_CLEAR, OVERCAST_DIFFUSE, CYBER_NEON_NIGHT) and filmic tone mapping (AGX, ACES, NEUTRAL)"),
        DpyCommandSpec("set_procedural_pbr", "dpy.set_procedural_pbr(name='', material_type='WOOD_PLANK', scale=1.0, bump_strength=0.45, wear=0.2, color_tint='#FFFFFF')", CAT_STUDIO_PRO, "Applies seamless world-space triplanar procedural PBR texture (13 presets: WOOD_PLANK, BRICK_WALL, STONE_COBBLE, CONCRETE_WORN, BRUSHED_METAL, RUSTED_IRON, MARBLE_VEIN, FABRIC_WEAVE, TERRACOTTA_ROOF, ASPHALT_ROAD, BARK_TREE, SAND_RIPPLE, SKIN_MICRO_PORES) with bump and edge wear"),
        DpyCommandSpec("set_advanced_skin_mat", "dpy.set_advanced_skin_mat(name='', sss_strength=0.35, sss_color='#FF6B4A', clearcoat=0.0, clearcoat_roughness=0.1, ao_strength=0.35)", CAT_STUDIO_PRO, "Sets physically plausible subsurface scattering (wrap diffuse + translucency), dual-lobe GGX clearcoat, and cavity/contact AO on a node's material"),
        DpyCommandSpec("auto_fit_asset", "dpy.auto_fit_asset(name='', category='PROP', target_surface='AUTO', avoid_overlap=True)", CAT_TRANSFORMS, "4-step smart auto-fit: calibrates real-world height (HUMAN=1.75m, VEHICLE=1.8m, HOUSE=3.5m, TREE=4.5m, PROP=0.65m), snaps flush to ground/terrain, prevents AABB overlap (>=0.5m clearance), and calibrates procedural PBR texel scale"),
        DpyCommandSpec("apply_studio_lookdev", "dpy.apply_studio_lookdev(preset='GOLDEN_HOUR')", CAT_STUDIO_PRO, "1-click cinema lookdev harmonizing procedural HDRI, sun elevation/azimuth, IBL intensity, soft bloom, color grading, and AgX filmic tone mapping"),

        // Phase 7: Offline Studio Material Vault (64 Seamless Procedural PBR; 3 new; 179 -> 182)
        DpyCommandSpec("list_vault_materials", "dpy.list_vault_materials(category='', condition='', search='')", CAT_STUDIO_PRO, "Returns matching entries (id, name, category, thumbnail_style) from the 64-material Offline Studio Material Vault across 13 categories"),
        DpyCommandSpec("apply_vault_material", "dpy.apply_vault_material(object_name='', material_id='crimson_woven_cotton', scale=1.0, wear=0.0, tint_hex='')", CAT_STUDIO_PRO, "Applies any of the 64 Studio Material Vault seamless procedural PBR presets (Textiles, Stone, Wood, Metal, Ground, Brick, Concrete, Ceramic, Organic, etc.) with optional scale, wear, and color tint"),
        DpyCommandSpec("customize_vault_material", "dpy.customize_vault_material(object_name='', roughness=-1.0, metallic=-1.0, bump=-1.0, clearcoat=-1.0, sss=-1.0)", CAT_STUDIO_PRO, "Fine-tunes roughness, metallic, bump, clearcoat, or SSS on a node's active vault material without resetting other properties (-1.0 keeps current)"),

        // Phase B: VBD+DAT Character Cloth, Skeleton Capsule Body Colliders & Helper Bone Chains (6 new; 182 -> 188)
        DpyCommandSpec("build_body_colliders", "dpy.build_body_colliders(character_name='', padding=0.015)", CAT_STUDIO_PRO, "Auto-fits analytical Skeleton Capsule Body Colliders to a rigged character's bones & mesh cross-section for penetration-free cloth and bone-chain simulation"),
        DpyCommandSpec("attach_character_cloth", "dpy.attach_character_cloth(garment_name='', character_name='', preset='COTTON', pin_ratio=0.25, layer_index=0)", CAT_STUDIO_PRO, "Attaches a garment mesh to an animated character using C++ VBD+DAT cloth physics with auto max-distance gradient mask, body colliders, and multi-layer shell ordering (0=inner, 1=mid, 2=outer)"),
        DpyCommandSpec("set_cloth_material", "dpy.set_cloth_material(garment_name='', preset='SILK', thickness=0.012, self_collision=True, tear_threshold=0.0)", CAT_STUDIO_PRO, "Configures character cloth material preset (SILK, COTTON, HEAVY_LEATHER, RUBBER), collision thickness, spatial-hash self-collision, and optional tension tearing threshold (0.0=off)"),
        DpyCommandSpec("extrude_physics_chain", "dpy.extrude_physics_chain(character_name='', parent_bone='Head', chain_name='HairRibbon', bone_count=3, mirror=True, strip_parent_weights=True)", CAT_CHARACTERS, "Extrudes 2..6 dynamic helper bones from any parent bone (optional X-mirror _L/_R), paints normalized gradient skin weights, and strips conflicting rigid parent weights"),
        DpyCommandSpec("tune_physics_chain", "dpy.tune_physics_chain(character_name='', chain_name='', swing_limit_deg=45.0, twist_limit_deg=25.0, root_mass=3.0, tip_mass=1.0, damping=0.35, return_strength=0.45)", CAT_CHARACTERS, "Tunes Swing/Twist cone limits, root-to-tip mass taper, damping, and angular return strength on an extruded dynamic helper bone chain"),
        DpyCommandSpec("bake_character_physics", "dpy.bake_character_physics(character_name='', start_frame=0, end_frame=60)", CAT_STUDIO_PRO, "Deterministically bakes all attached VBD+DAT character garments (layer 0->1->2) and dynamic helper bone chains (BONE_ROTATION keyframes) across start_frame..end_frame"),

        // Phase C: Modular Pro Auto-Rig, 6-Pin Smart Landmarks, 3-Bone Animal IK & Split-Part Smart Bind (6 new; 188 -> 194)
        DpyCommandSpec("place_rig_landmarks", "dpy.place_rig_landmarks(character_name='', chin_y=0.0, neck_y=0.0, shoulder_xyz='', wrist_xyz='', hip_y=0.0, ankle_y=0.0, mirror=True)", CAT_CHARACTERS, "Places 6-Pin Smart Rig Landmarks (Chin, Neck, Shoulder, Wrist, Hip, Ankle) snapped to internal mesh volume centroid with X-mirror symmetry and fits a full humanoid skeleton"),
        DpyCommandSpec("add_rig_limb", "dpy.add_rig_limb(character_name='', limb_type='ARM', parent_bone='Spine', bone_count=3, mirror=True)", CAT_CHARACTERS, "Appends a modular limb (ARM, LEG_2BONE, LEG_3BONE, WING, NECK, TAIL, EAR_CHAIN, HEAD) under parent_bone with optional X-mirror _L/_R duplication within the 128-bone GPU budget"),
        DpyCommandSpec("match_rebuild_rig", "dpy.match_rebuild_rig(character_name='', keep_animation=True)", CAT_CHARACTERS, "Non-destructively matches edited reference bones, recomputes rest and inverse-bind matrices, rebinds weights, and preserves existing timeline keyframes when keep_animation=True"),
        DpyCommandSpec("solve_3bone_ik", "dpy.solve_3bone_ik(character_name='', limb_name='L_HIND_LEG', x=0.0, y=0.0, z=0.0, influence=0.75, frame=-1)", CAT_CHARACTERS, "Solves analytical 3-bone quadruped/animal hind-leg IK (Thigh->Shin->Metatarsal->Foot) with 0..150deg hinge limits, 99.5% reach clamp, and influence slider (0..1)"),
        DpyCommandSpec("smart_bind_rig", "dpy.smart_bind_rig(character_name='', split_parts=True, lock_eyeballs=True, smooth_passes=2)", CAT_CHARACTERS, "Runs C++ Split-Part Smart Skin Binding (isolated connected mesh islands, 1.0 rigid Auto Eyeball Lock, and configurable Laplacian weight smoothing passes)"),
        DpyCommandSpec("toggle_facial_rig", "dpy.toggle_facial_rig(character_name='', enabled=True, blink_value=0.0)", CAT_CHARACTERS, "Enables or removes the lightweight toggleable Facial Sub-Rig (Jaw, Eyes, Eyelids, Brows, Cheeks) and sets Smart Blink closure (0.0=open..1.0=closed)"),

        // Phase D1: Guided Body + 5-Finger Hand Rig, Calibrate Pose Offset & Live 3D Weight Paint (5 new; 194 -> 199)
        DpyCommandSpec("rig_hand_fingers", "dpy.rig_hand_fingers(character_name='', finger_count=5, mirror=True, thumb_angle_deg=35.0)", CAT_CHARACTERS, "Generates 2..5 articulated fingers per hand (3 phalanx bones/finger + oriented thumb, up to 30 mirrored finger bones within 128-bone GPU budget) and binds normalized hand weights"),
        DpyCommandSpec("snap_rig_joint", "dpy.snap_rig_joint(character_name='', joint_name='Pelvis', placement='MIDPOINT', snap_to_center=False, mirror=True)", CAT_CHARACTERS, "Snaps a rig joint using MIDPOINT (mesh volume centroid) or FRONT_PART (+Z surface), optional X=0 centerline lock, and L<->R symmetry mirror"),
        DpyCommandSpec("calibrate_pose_offset", "dpy.calibrate_pose_offset(character_name='', body_part='UpperArms', offset_x=0.0, offset_y=0.0, offset_z=0.0, mirror=True)", CAT_CHARACTERS, "Applies additive calibration pose rotation offsets (deg) to Shoulders, UpperArms, Forearms, Hands, Hips, Legs, or Feet with automatic L<->R mirroring"),
        DpyCommandSpec("paint_bone_weight", "dpy.paint_bone_weight(character_name='', bone_name='UpperArm_R', brush='BLUR', center_x=0.0, center_y=0.0, center_z=0.0, radius=0.15, strength=0.5, weight=1.0, auto_normalize=True, mirror=True)", CAT_CHARACTERS, "Paints normalized Top-4 bone skin weights in local 3D mesh space using DRAW, SUBTRACT, BLUR, SMEAR, or GRADIENT brush with optional X-mirror symmetry"),
        DpyCommandSpec("set_weight_heatmap_mode", "dpy.set_weight_heatmap_mode(character_name='', bone_name='', enabled=True)", CAT_CHARACTERS, "Toggles real-time 5-stop OpenGL 3D skin weight heatmap overlay (Blue->Cyan->Green->Yellow->Red) for a bone (strictly bypassed during MP4/Green Screen export)"),

        // Phase D2: Auto-UV Packer, 3D Texture Paint, Mesh Edit Ops, High-to-Low Baker, Proportional Edit & Collection Outliner (6 new; 199 -> 205)
        DpyCommandSpec("auto_uv_pack", "dpy.auto_uv_pack(object_name='', resolution=1024, padding=8, pre_rotate_deg=90)", CAT_PRIMITIVES, "Runs 1-Click C++ Smart Auto-UV Unwrap & Skyline Bin Packing with configurable resolution (512/1024/2048), island padding (2..16 px), and pre-rotation (0/90/45 deg)"),
        DpyCommandSpec("paint_texture_3d", "dpy.paint_texture_3d(object_name='', brush='BRUSH', color_hex='#FFFFFF', x=0.0, y=0.0, z=0.0, radius=0.15, strength=0.8, mirror=True)", CAT_STUDIO_PRO, "Paints directly onto a 3D mesh texture in local 3D space using BRUSH, BLUR, SMEAR, CLONE, FILL, or MASK with optional X-Symmetry and automatic UV fallback"),
        DpyCommandSpec("mesh_edit_op", "dpy.mesh_edit_op(object_name='', op='EXTRUDE', amount=0.1, proportional_radius=0.0, falloff='SMOOTH', mirror=False)", CAT_PRIMITIVES, "Applies a modeling edit op (EXTRUDE, INSET, BEVEL, LOOP_CUT, SMOOTH) with optional Proportional Falloff (SMOOTH, SPHERE, SHARP, LINEAR) and X-Mirror"),
        DpyCommandSpec("bake_high_to_low", "dpy.bake_high_to_low(high_mesh_name='', low_mesh_name='', resolution=512, bake_normal=True, bake_ao=True, bake_albedo=True)", CAT_STUDIO_PRO, "Bakes tangent-space Normal, hemisphere Ambient Occlusion (AO), and Albedo maps from a High-Poly mesh onto a Low-Poly UV-mapped mesh via C++ spatial-grid raycasting"),
        DpyCommandSpec("set_proportional_edit", "dpy.set_proportional_edit(enabled=True, radius=0.15, falloff='SMOOTH', connected_only=False, mirror=False)", CAT_PRIMITIVES, "Configures Proportional Editing falloff radius, curve (SMOOTH, SPHERE, SHARP, LINEAR), Connected Only topology BFS, and X-Mirror symmetry"),
        DpyCommandSpec("organize_collection", "dpy.organize_collection(collection_name='Props', object_name='', visible=True, render_enabled=True)", CAT_STUDIO_PRO, "Assigns an object to a named Outliner Collection group or toggles collection/object Viewport Visibility Eye and Export Render Camera independently"),
        // Phase E: Pro Character Modeling & Modifier Engine (8 new; 205 -> 213)
        DpyCommandSpec("subdivide_smooth", "dpy.subdivide_smooth(object_name='', levels=2)", CAT_PRIMITIVES, "Runs smooth Loop subdivision surface (1..3 levels, <=60K tris cap) with preserved UVs and outward normals"),
        DpyCommandSpec("add_solidify", "dpy.add_solidify(object_name='', thickness=0.02, offset=0.0)", CAT_PRIMITIVES, "Extrudes an inner/outer shell along vertex normals and stitches closed boundary rims for capes, collars, skirts, and armor plates"),
        DpyCommandSpec("apply_mirror_weld", "dpy.apply_mirror_weld(object_name='', axis='X', merge_threshold=0.002)", CAT_PRIMITIVES, "Clips across symmetry plane (X/Y/Z), mirrors with corrected outward winding, and welds centerline vertices"),
        DpyCommandSpec("skin_from_bones", "dpy.skin_from_bones(name='OrganicCharacter', points_csv='', smoothness=0.12, resolution=36)", CAT_CHARACTERS, "Builds a single watertight organic character base mesh via smooth-min Capsule SDF + Marching Tetrahedra (<=60K tris) from 'x,y,z,r;...' points"),
        DpyCommandSpec("shrinkwrap_to", "dpy.shrinkwrap_to(object_name='', target_name='', offset=0.008)", CAT_PRIMITIVES, "Snaps every vertex of a clothing, mask, or armor mesh onto a target body surface plus normal offset with zero clipping"),
        DpyCommandSpec("add_curve_tube", "dpy.add_curve_tube(name='CurveTube', points_csv='', segments=16, radial_sides=10, taper=True, profile='ROUND')", CAT_CHARACTERS, "Sweeps a twist-free Catmull-Rom spline tube (ROUND, FLAT_RIBBON, STAR) with optional sharp tip taper for hair locks, horns, tails, and ropes"),
        DpyCommandSpec("boolean_remesh", "dpy.boolean_remesh(target_name='', cutter_name='', mode='UNION', smooth_k=0.05, resolution=40)", CAT_PRIMITIVES, "Runs native SDF voxel UNION, DIFFERENCE, INTERSECT, or REMESH with organic smooth_k blending (<=60K tris cap)"),
        DpyCommandSpec("deform_and_clean", "dpy.deform_and_clean(object_name='', deform_type='NONE', amount=0.0, axis='Y', smoothing_angle_deg=60.0, op='NONE')", CAT_PRIMITIVES, "Applies TAPER/BEND/TWIST/SQUASH deform, DISSOLVE edge, LINE_CUT knife slice, or dihedral smoothing_angle_deg (0..180) + mesh clean-up"),

        // High-Capacity Studio Limits Upgrade: 5-Minute Timeline & UV-Preserving QEM LOD (2 new; 213 -> 215)
        DpyCommandSpec("set_timeline_duration", "dpy.set_timeline_duration(seconds=30.0, fps=30)", CAT_STAGE, "Sets scene timeline & streaming MP4 duration directly in seconds (1..300s = up to 5 minutes / 9,000f @ 30fps or 18,000f @ 60fps)"),
        DpyCommandSpec("optimize_mesh_lod", "dpy.optimize_mesh_lod(object_name='', target_tris=60000)", CAT_PRIMITIVES, "Runs C++ UV-preserving Quadric Error Metric (QEM) decimation on a high-poly 32-bit mesh (up to 500K tris) down to target_tris while preserving UVs, normals, and skinning weights"),

        // C++ Turbo V2 & 500 MB 3D City Streaming Upgrade (2 new; 215 -> 217)
        DpyCommandSpec("import_large_scene", "dpy.import_large_scene(file_path='', preset='SMART_CITY_60FPS', lod_distance=80.0, far_cull=400.0, dedup_textures=True)", CAT_STUDIO_PRO, "Streams a large 50..500 MB 3D city/environment (.glb/.obj) with POSIX mmap(), FNV-1a64 texture deduplication, 80m Distance-LOD proxy generation, and 400m far-culling"),
        DpyCommandSpec("set_scene_lod", "dpy.set_scene_lod(layer_name='', lod_distance=80.0, far_cull=400.0, enabled=True)", CAT_STUDIO_PRO, "Configures Distance-LOD proxy switching (default 80m) and far-cull (default 400m) across the scene or a named layer for smooth 60 FPS large-city playback"),

        // Zero-Clip Cloth & Soft-Body Engine V2 (2 new; 217 -> 219)
        DpyCommandSpec("set_cloth_v2_solver", "dpy.set_cloth_v2_solver(object_name='', ccd_filter=True, anderson_accel=True, adaptive_iters=True, min_iters=5, max_iters=20, layer=0)", CAT_STUDIO_PRO, "Configures Cloth V2 per-iteration swept CCD filter, safeguarded Anderson-VBD acceleration, motion-aware adaptive iterations (5..20), and garment layer (0=Inner, 1=Outer, 2=Top)"),
        DpyCommandSpec("add_cloth_seam_or_softbody", "dpy.add_cloth_seam_or_softbody(object_name='', mode='softbody', stiffness=0.8, plasticity=0.0, seam_pairs=None)", CAT_STUDIO_PRO, "Enables progressive garment seam stitching (mode='seam', seam_pairs=[[u,v],...]) or volume-preserving soft-body & plasticity yield deformation (mode='softbody'|'plastic')"),

        // UV Paint Kit, C++17+NEON Auto-PBR, Flipbook & Alpha-Cutout (3 new; 219 -> 222)
        DpyCommandSpec("export_uv_paint_kit", "dpy.export_uv_paint_kit(object_name='', resolution=1024, gutter_px=4)", CAT_STUDIO_PRO, "Rasterizes UV Target Color Map (with gutter dilation) and anti-aliased White-on-Black UV Edge Guide Map for external 2D painting apps"),
        DpyCommandSpec("generate_pbr_from_albedo", "dpy.generate_pbr_from_albedo(object_name='', bump_strength=1.2, roughness_bias=0.5)", CAT_STUDIO_PRO, "Runs C++17+NEON 1-Tap Color-to-PBR synthesis to derive Height, Scharr Normal, and Cavity Roughness maps from the object's albedo"),
        DpyCommandSpec("set_material_flipbook_and_cutout", "dpy.set_material_flipbook_and_cutout(object_name='', rows=1, cols=1, fps=12.0, loop_mode='LOOP', alpha_cutout=False, alpha_cutoff=0.5, double_sided=False, emissive_intensity=0.0)", CAT_STUDIO_PRO, "Configures GPU Flipbook sprite-sheet UV animation, Emissive glow intensity, hard Alpha-Cutout foliage/cloud discard, and double-sided rendering"),

        // Phase F: Audio Lip-Sync, Graph Editor Curves, Onion Skinning & GPU VFX Particles (4 new; 222 -> 226)
        DpyCommandSpec("import_audio_and_lipsync", "dpy.import_audio_and_lipsync(character_name='', audio_uri='', start_frame=0, sensitivity=1.0)", CAT_TRANSFORMS, "Queues offline audio import and C++17 6-viseme Auto Lip-Sync jaw keyframes onto a rigged character's Facial Sub-Rig"),
        DpyCommandSpec("set_keyframe_curve", "dpy.set_keyframe_curve(object_name='', frame=0, easing='ease_in_out', out_x=0.42, out_y=0.0, in_x=0.58, in_y=1.0)", CAT_TRANSFORMS, "Applies a cubic Bezier F-Curve preset or custom P1/P2 handles to keyframes at the specified frame"),
        DpyCommandSpec("set_onion_skinning", "dpy.set_onion_skinning(enabled=True, prev_frames=2, next_frames=2, opacity=0.3)", CAT_TRANSFORMS, "Configures 3D Onion Skinning ghost frames (Cool Cyan prev / Warm Orange next), auto-hidden during MP4 export and Green Screen"),
        DpyCommandSpec("add_vfx_particle_emitter", "dpy.add_vfx_particle_emitter(name='', preset='fire', x=0.0, y=0.0, z=0.0, count=400, scale=1.0)", CAT_STUDIO_PRO, "Adds a deterministic C++17 instanced GPU VFX particle emitter (fire/smoke/sparks/rain/snow/magic, hard-capped 2,000 particles)"),

        // Compact High-Level Recipe Helpers (5 new; 226 -> 231; upgraded in Phase 3)
        DpyCommandSpec("setup_stage", "dpy.setup_stage(sky='NIGHT_MOON', seconds=5.0, fps=30, aspect='16:9', fog_density=0.0, fog_height=6.0, fog_color='#1E3A4C', bloom=0.0, vignette=0.0, exposure=0.0, contrast=1.0, saturation=1.0, temperature=0.0, key_light_color='', key_light_intensity=1.0, clear=True)", CAT_STUDIO_PRO, "1-line stage setup: clear, timeline, aspect ratio, sky, height fog, bloom, vignette, color grading, and optional directional key light"),
        DpyCommandSpec("add_part", "dpy.add_part(name='', kind='cube', pos=(0.0, 0.5, 0.0), size=(1.0, 1.0, 1.0), rot=(0.0, 0.0, 0.0), color='#94A3B8', metallic=0.0, roughness=0.5, emission=0.0, emission_color='', facet=0.0, mirror_x=False, parent='', ground=False)", CAT_STUDIO_PRO, "1-line styled, emissive, faceted, parentable, optionally X-mirrored, and ground-snappable (ground=True) 3D part"),
        DpyCommandSpec("add_batch_parts", "dpy.add_batch_parts(prefix='Part', specs='', kind='cube', facet=0.0, metallic=0.0, roughness=0.6)", CAT_STUDIO_PRO, "1-line batch primitive spawner from compact semicolon CSV 'name,x,y,z,sx,sy,sz,#RRGGBB;...' or list of tuples (max 64)"),
        DpyCommandSpec("add_styled_row", "dpy.add_styled_row(prefix='Row', count=5, start=(0.0, 0.5, 0.0), step=(1.0, 0.0, 0.0), kind='cube', size=(1.0, 1.0, 1.0), rot=(0.0, 0.0, 0.0), color='#94A3B8', metallic=0.0, roughness=0.5, jitter=0.0, scale_var=0.0, rot_var=0.0, seed=42)", CAT_STUDIO_PRO, "1-line linear array of up to 64 styled 3D parts along start + i * step with optional deterministic jitter/scale/rotation variation"),
        DpyCommandSpec("add_camera_move", "dpy.add_camera_move(name='Shot_Cam', start_pos=(0.0, 2.2, 7.0), end_pos=(0.0, 2.2, 5.5), target='', start_frame=0, end_frame=90, fov=44.0, easing='EASE_IN_OUT', blend_frames=0, make_active=True)", CAT_TRANSFORMS, "1-line animated look-at camera shot with start/end keyframes, easing, and camera cut"),

        // Phase 2 AI Skills & High-Level Automation Helpers (4 new; 231 -> 235; audit_scene upgraded in Phase 3)
        DpyCommandSpec("audit_scene", "dpy.audit_scene(ground_tol=0.05, max_lights=8, auto_fix_floating=False, fix_flat_roughness=False)", CAT_STUDIO_PRO, "Audits visible meshes for floating parts (separating aerial/ceiling elevated props), AABB overlaps, z-fighting siblings, flat plastic roughness, triangle budget, and light overflow; optionally auto-snaps floating props to Y=0 and adds subtle roughness variation"),
        DpyCommandSpec("animate_prop_loop", "dpy.animate_prop_loop(name='', mode='spin', axis='y', amplitude=0.35, speed=1.0, start_frame=0, end_frame=120, cycles=2.0)", CAT_TRANSFORMS, "1-line procedural prop loop animation (spin, wheel_roll, bob, sway, pulse) preserving unaffected axes"),
        DpyCommandSpec("setup_turntable", "dpy.setup_turntable(name='Turntable_Cam', target='', radius=6.0, height=2.2, start_frame=0, end_frame=120, start_angle_deg=0.0, sweep_deg=360.0, fov=44.0, make_active=True)", CAT_TRANSFORMS, "1-line smooth 360-degree orbit camera around target world bounds center with 13 LINEAR keyframes"),
        DpyCommandSpec("prepare_game_ready", "dpy.prepare_game_ready(name='', target_tris=40000, uv_res=1024, target_height=0.0)", CAT_STUDIO_PRO, "1-line mobile optimization pipeline: QEM LOD decimation, auto UV pack, optional real-world height scale & Y=0 ground snap"),

        // Phase 3 Ultimate 1-Line Recipes (9 new; 235 -> 244)
        DpyCommandSpec("place_relative", "dpy.place_relative(child='', target='', relation='on_top', gap=0.0, offset_x=0.0, offset_z=0.0, face_target=False)", CAT_TRANSFORMS, "1-line spatial placement aligning child flush on_top/left/right/front/back/center relative to target world bounds with optional face_target yaw"),
        DpyCommandSpec("frame_camera", "dpy.frame_camera(name='Frame_Cam', target='', angle_deg=30.0, elevation_deg=18.0, fill=0.65, fov=44.0, make_active=True)", CAT_TRANSFORMS, "1-line trigonometric hero camera framing computing exact bounding-sphere distance and looking at target center"),
        DpyCommandSpec("add_radial_ring", "dpy.add_radial_ring(prefix='Ring', count=8, center=(0,0.5,0), radius=3.0, kind='cube', size=(0.5,1,0.5), color='#94A3B8', metallic=0.0, roughness=0.5, face_center=True, start_angle_deg=0.0, sweep_deg=360.0)", CAT_STUDIO_PRO, "1-line circular/arc array of up to 64 styled 3D parts around center with optional inward-facing rotation"),
        DpyCommandSpec("add_lighting_rig", "dpy.add_lighting_rig(preset='STUDIO_3PT', target='', radius=6.0, height=4.0, key_intensity=1.2, fill_intensity=0.45, rim_intensity=0.6, key_color='#FFF5E4', fill_color='#B9D8FF', rim_color='#FFE4B5')", CAT_STAGE, "1-line 3-point lighting rig (STUDIO_3PT, DRAMATIC_NOIR, SUNSET_WARM, NEON_CYBER, MOONLIT_NIGHT, PRODUCT_SOFT) removing starter lights cleanly"),
        DpyCommandSpec("add_arch_or_frame", "dpy.add_arch_or_frame(prefix='Arch', width=3.0, height=3.2, depth=0.4, thickness=0.35, pos=(0,0,0), rot_y=0.0, color='#CBD5E1', roughness=0.6, arch_segments=0)", CAT_STUDIO_PRO, "1-line grounded doorway frame (lintel) or semicircular curved stone arch (arch_segments 3..16)"),
        DpyCommandSpec("add_scatter_zone", "dpy.add_scatter_zone(prefix='Prop', count=16, center=(0,0,0), radius_x=8.0, radius_z=8.0, kind='rock', min_scale=0.4, max_scale=1.2, color='#64748B', roughness=0.75, seed=42, clear_radius=1.5)", CAT_STUDIO_PRO, "1-line deterministic elliptical scatter of grounded props/rocks respecting a hero clear_radius"),
        DpyCommandSpec("add_building_block", "dpy.add_building_block(prefix='Bldg', pos=(0,0,0), width=6.0, depth=6.0, floors=4, floor_height=3.0, wall_color='#64748B', window_color='#FDE68A', lit_ratio=0.5, seed=42, style='modern', roof='flat', grouped=True)", CAT_STUDIO_PRO, "1-line grounded multi-story building with styles (modern, classic, cyber, industrial), roofs (flat, gable, spire), HVAC/trim, optional root grouping, and up to 32 lit/unlit emissive facade windows"),
        DpyCommandSpec("add_street_segment", "dpy.add_street_segment(prefix='Street', pos=(0,0,0), length=24.0, road_width=6.0, sidewalk_width=2.0, lamp_count=4, rot_y=0.0, wet_roughness=0.25, grouped=True)", CAT_STUDIO_PRO, "1-line grounded asphalt street with dashed lane markings, raised sidewalks, alternating emissive streetlamps (0 extra point lights), and optional root grouping"),
        DpyCommandSpec("add_storyboard_shots", "dpy.add_storyboard_shots(target='', shots='wide,closeup,orbit', seconds_per_shot=2.5, radius=6.0, height=2.2, fov=44.0, tracking_mode='STATIC')", CAT_TRANSFORMS, "1-line multi-camera storyboard sequence (wide, hero_push, closeup, low_angle, orbit) with STATIC or animated target FOLLOW tracking"),

        // Pro C++17 Real-Time Sculpting APIs (2 new; 244 -> 246)
        DpyCommandSpec("sculpt_stroke", "dpy.sculpt_stroke(name='', brush='CLAY', pos=(0,0,0), delta=(0,0,0), radius=0.4, strength=0.35, subtract=False, mirror_x=True, mirror_y=False, mirror_z=False)", CAT_STUDIO_PRO, "Applies 1 sculpted dab in local mesh coordinates using any of 8 brushes (DRAW, CLAY, GRAB, INFLATE, SMOOTH, PINCH, CREASE, FLATTEN) with Add/Sub and XYZ symmetry"),
        DpyCommandSpec("sculpt_path", "dpy.sculpt_path(name='', brush='CREASE', points='', radius=0.3, strength=0.4, subtract=False, mirror_x=True, steps=12)", CAT_STUDIO_PRO, "Interpolates a sculpted brush stroke along semicolon-separated local waypoints 'x1,y1,z1;x2,y2,z2;...' (max 64 points, steps 2..128) in one native call"),

        // Phase 4A+4B Ultimate 1-Line Recipes & Universal Builders (15 new; 246 -> 261)
        DpyCommandSpec("add_room_shell", "dpy.add_room_shell(prefix='Room', width=6.0, depth=5.0, height=3.0, wall_thick=0.2, pos=(0,0,0), rot_y=0.0, door_wall='front', window_wall='right', wall_color='#E2E8F0', floor_color='#8B5A2B')", CAT_STUDIO_PRO, "Auto-parented grounded room shell with floor, ceiling, 4 walls, walk-through doorway cutout, and window opening with translucent glass pane"),
        DpyCommandSpec("add_furniture_prop", "dpy.add_furniture_prop(name='Prop', kind='sofa', pos=(0,0,0), rot_y=0.0, scale=1.0, color='#475569', accent_color='#94A3B8', roughness=0.65)", CAT_STUDIO_PRO, "Auto-parented grounded furniture prop (sofa, table, chair, bed, desk, bookshelf, lamp with 0 extra lights)"),
        DpyCommandSpec("add_vehicle", "dpy.add_vehicle(name='Car', kind='sedan', pos=(0,0,0), rot_y=0.0, scale=1.0, color='#DC2626', glass_color='#1E293B', wheel_spin_fps=0.0)", CAT_STUDIO_PRO, "Auto-parented grounded vehicle (sedan, suv, truck, van, sci_fi_rover) with emissive lights and optional spinning wheel keyframes"),
        DpyCommandSpec("choreograph_character", "dpy.choreograph_character(name='', action='walk', points='', start_frame=0, end_frame=60, speed=1.0, loop=False)", CAT_CHARACTERS, "Moves and orients a character/node along semicolon waypoints 'x,y,z;...' with procedural walk/run/idle/wave/sit/jump cycle keyframes"),
        DpyCommandSpec("apply_palette_theme", "dpy.apply_palette_theme(theme='cyberpunk', prefix_filter='', strength=1.0)", CAT_STAGE, "Harmonizes scene material colors/roughness/emissive accents across 7 palettes (cyberpunk, ghibli_warm, noir, desert_dusk, arctic, pastel_studio, forest_moss)"),
        DpyCommandSpec("add_nature_cluster", "dpy.add_nature_cluster(prefix='Nature', kind='pine', count=5, center=(0,0,0), radius=4.0, min_scale=0.7, max_scale=1.3, seed=42, color='#2F6F4E')", CAT_GEONODES, "Auto-parented deterministic cluster (1..24) of grounded multi-part organic props (pine, oak, palm, boulder_pile, bush_clump)"),
        DpyCommandSpec("add_loft_profile", "dpy.add_loft_profile(name='Loft', profile='0.5,0;0.7,0.6;0.3,1.4;0.45,1.8', pos=(0,0,0), segments=20, twist_deg=0.0, taper_x=1.0, taper_z=1.0, cap_bottom=True, cap_top=True, color='#CBD5E1', roughness=0.4)", CAT_PRIMITIVES, "Universal 1-line lathe/loft builder from semicolon 'r,y' pairs with elliptical scaling, helical twist, optional fan caps, smooth normals, and cylindrical UVs"),
        DpyCommandSpec("connect_points_beam", "dpy.connect_points_beam(name='Beam', p1=(0,0,0), p2=(0,2,0), thickness=0.12, shape='cylinder', sag=0.0, segments=1, color='#94A3B8', roughness=0.45, metallic=0.3, emissive=0.0, parent='')", CAT_PRIMITIVES, "Universal 1-line connector beam (cylinder/box/hex) or catenary sagging cable tube between 3D points p1 and p2 with optional parentId"),
        DpyCommandSpec("add_grid_surface", "dpy.add_grid_surface(name='Surface', kind='wave', width=8.0, depth=8.0, amplitude=0.6, freq=1.5, nx=20, nz=20, pos=(0,0,0), color='#38BDF8', roughness=0.5, seed=42)", CAT_PRIMITIVES, "Universal parametric grid surface mesh (wave, dome, valley, saddle, cloth_canopy, terrace, ripple) with smooth normals and planar UVs"),
        DpyCommandSpec("apply_surface_recipe", "dpy.apply_surface_recipe(name='', recipe='brick_weathered', tint='', roughness_bias=0.0, wear=0.35)", CAT_PRIMITIVES, "Applies 10 curated PBR surface recipes (brick_weathered, wood_planks, wet_asphalt, brushed_metal, frosted_glass, mossy_stone, car_paint, rusted_iron, marble_polished, fabric_matte)"),
        DpyCommandSpec("add_secondary_overlap", "dpy.add_secondary_overlap(name='', parent_name='', lag_frames=3, damping=0.65, amplitude=12.0, axis='x', start_frame=0, end_frame=90)", CAT_TRANSFORMS, "Adds damped sinusoidal secondary follow-through/overlap oscillation lagging behind parent motion peaks or idle sway"),
        DpyCommandSpec("add_product_studio", "dpy.add_product_studio(prefix='Studio', target='', backdrop_color='#0F172A', pedestal_color='#1E293B', width=10.0, height=5.0, preset='PRODUCT_SOFT', frame_hero=True)", CAT_STAGE, "Auto-parented curved cyclorama infinity backdrop, display pedestal, 3-point lighting rig (<=8 lights), and optional hero framing camera"),
        DpyCommandSpec("add_title_card_3d", "dpy.add_title_card_3d(prefix='Title', text='DRAFTRIG', pos=(0,2,0), width=4.5, height=1.4, plate_color='#0F172A', accent_color='#38BDF8', animate_in=True, start_frame=0, end_frame=36)", CAT_STUDIO_PRO, "Auto-parented 3D motion-graphics title card with dark backing plate, emissive trim bars, 3D text mesh, and kinetic reveal keyframes"),
        DpyCommandSpec("add_vfx_setpiece", "dpy.add_vfx_setpiece(prefix='Vfx', kind='portal_ring', pos=(0,0,0), scale=1.0, color='#38BDF8', secondary_color='#A855F7', start_frame=0, end_frame=90)", CAT_GEONODES, "Auto-parented animated procedural VFX setpiece (portal_ring, tornado, lightning_bolt, campfire, rain_curtain, energy_beam) with 0 extra hardware lights"),
        DpyCommandSpec("add_stairs_or_bridge", "dpy.add_stairs_or_bridge(prefix='Struct', kind='straight_stairs', pos=(0,0,0), rot_y=0.0, length=5.0, width=1.8, height=2.6, steps=12, handrails=True, color='#94A3B8')", CAT_STUDIO_PRO, "Auto-parented grounded stairs/bridge builder (straight_stairs, spiral_stairs, arch_bridge, truss_bridge) with optional handrails"),

        // Phase 5 Token-Efficiency, Motion Graphics & Pro Cinema Recipes (9 new; 261 -> 270)
        DpyCommandSpec("spawn_preset_scene", "dpy.spawn_preset_scene(preset='cyberpunk_street', seed=42, seconds=6, fps=30)", CAT_STAGE, "1-line complete animated starter world (cyberpunk_street, cozy_room, product_ad, sunset_island, sci_fi_hangar) with lighting rig, auto-parented props, and hero camera move"),
        DpyCommandSpec("add_camera_shake_rig", "dpy.add_camera_shake_rig(camera='', preset='handheld', intensity=0.5, speed=1.0, start_frame=0, end_frame=90, blend_in=8, blend_out=8)", CAT_TRANSFORMS, "Dual-frequency layered organic camera shake (handheld, vehicle, impact, earthquake, idle_breathing) with smooth blend_in/blend_out ramps"),
        DpyCommandSpec("animate_exploded_view", "dpy.animate_exploded_view(root_name='', mode='spherical', distance=1.5, spin_deg=35.0, start_frame=0, hold_frame=30, end_frame=60, reverse=False)", CAT_TRANSFORMS, "Non-destructive exploded-view & re-assembly animation for any Auto-Parent Root Group (spherical, y_axis, axial) with optional spin and reverse"),
        DpyCommandSpec("add_data_chart_3d", "dpy.add_data_chart_3d(prefix='Chart', kind='bar', values='12,28,19,42,35', pos=(0,0,0), width=6.0, max_height=3.5, color='#38BDF8', animate_grow=True, start_frame=0, end_frame=45)", CAT_STUDIO_PRO, "Auto-parented grounded 3D data chart (bar, line_ribbon, pie_ring, radial_equalizer) from comma-separated values with staggered rise animation"),
        DpyCommandSpec("animate_beat_sync", "dpy.animate_beat_sync(prefix_filter='', bpm=120.0, mode='pulse_scale', amplitude=0.25, start_frame=0, end_frame=120, stagger_frames=2)", CAT_TRANSFORMS, "Offline BPM-locked rhythm animation (60..200 BPM; pulse_scale, bounce, emissive_flash) with per-node stagger delay"),
        DpyCommandSpec("add_flock_formation", "dpy.add_flock_formation(prefix='Flock', kind='birds', formation='v_wedge', count=9, points='0,4,0;8,6,-4;16,5,2', start_frame=0, end_frame=120, color='#F8FAFC')", CAT_GEONODES, "Auto-parented animated formation (2..24 agents; birds, drones, fish, fireflies in v_wedge, cloud, column) traveling along waypoints with yaw/bank"),
        DpyCommandSpec("add_gear_mechanism", "dpy.add_gear_mechanism(prefix='Gears', teeth_a=12, teeth_b=18, module=0.12, thickness=0.25, pos=(0,1,0), rpm=20.0, start_frame=0, end_frame=120, color='#94A3B8')", CAT_STUDIO_PRO, "Auto-parented meshed 2-gear clockwork pair (6..36 teeth) with exact pitch center distance, half-tooth phase offset, and counter-rotating RPM ratio"),
        DpyCommandSpec("add_neon_sign", "dpy.add_neon_sign(prefix='Neon', style='frame_bar', pos=(0,3,0), rot_y=0.0, width=3.2, height=1.2, color='#F43F5E', accent_color='#38BDF8', flicker=True, start_frame=0, end_frame=120)", CAT_STUDIO_PRO, "Auto-parented emissive neon sign (frame_bar, arrow, open_box, cyber_arch) with optional flicker keyframes and 0 extra hardware point lights"),
        DpyCommandSpec("add_dialogue_cameras", "dpy.add_dialogue_cameras(speaker_a='', speaker_b='', start_frame=0, seconds_per_cut=2.5, cuts=4, fov=42.0)", CAT_TRANSFORMS, "Classic 180-degree-rule Shot / Reverse-Shot over-the-shoulder dialogue cameras alternating speaker_a and speaker_b with automatic timeline cuts"),

        // Phase 6A Pro Realism Pass, Glass/Water & Social Reel Director UX (3 new; 270 -> 273)
        DpyCommandSpec("set_realism_pass", "dpy.set_realism_pass(ssao=True, ssao_strength=0.45, ssao_radius=0.6, soft_shadows=True, shadow_softness=1.2, glass_refraction=True)", CAT_STAGE, "Toggles 1:1 WYSIWYG Pro Realism features: half-res depth SSAO contact shadows (Green Screen safe), 16-tap rotated Poisson soft PCF shadows, and glass/water Fresnel refraction tint"),
        DpyCommandSpec("set_glass_water_material", "dpy.set_glass_water_material(name='', kind='glass', ior=1.45, opacity=0.32, tint='#BAE6FD', reflection=0.75, ripple=0.0)", CAT_PRIMITIVES, "Configures Fresnel glass, crystal, frosted glass, clear water, or ocean material preset with IOR, opacity, refraction tint, reflection strength, and ripple micro-normal intensity"),
        DpyCommandSpec("set_director_reel_mode", "dpy.set_director_reel_mode(preset='9:16_REELS', camera_pip=True, pip_corner='TOP_RIGHT', show_safe_frame=True, show_cut_track=True)", CAT_TRANSFORMS, "Sets social reel aspect ratio preset (16:9, 9:16_REELS, 1:1, 4:5, 21:9), live camera PiP corner preview, safe-frame overlay, and visual timeline cut track"),

        // Phase 6B Pro C++17 Mesh & UV Engine (meshoptimizer + xatlas + manifold; 3 new; 273 -> 276)
        DpyCommandSpec("optimize_mesh_pro", "dpy.optimize_mesh_pro(name='', target_tris=0, target_error=0.01, cache_optimize=True, overdraw_optimize=True, weld_eps=0.0001)", CAT_STUDIO_PRO, "Runs meshoptimizer (MIT) attribute-aware simplification plus GPU vertex-cache, overdraw, and vertex-fetch optimization (with deterministic JVM fallback)"),
        DpyCommandSpec("unwrap_uv_xatlas", "dpy.unwrap_uv_xatlas(name='', resolution=1024, padding=4, max_chart_area=0.0, normal_seam_weight=4.0)", CAT_STUDIO_PRO, "Runs xatlas (MIT) distortion-free UV chart parameterization and atlas packing with exact seam splitting and texel padding"),
        DpyCommandSpec("boolean_manifold", "dpy.boolean_manifold(target_name='', cutter_name='', mode='DIFFERENCE', delete_cutter=False)", CAT_PRIMITIVES, "Runs manifold (Apache-2.0) exact watertight 2-manifold CSG boolean (UNION, DIFFERENCE, INTERSECTION) with optional cutter deletion"),

        // Phase 7A Compositional AAA Stylized VFX & 2-Effect Fusion Engine (4 new; 276 -> 280)
        DpyCommandSpec("add_aaa_vfx", "dpy.add_aaa_vfx(prefix='Vfx', kind='energy_wave', pos=(0,1,0), target=(0,1,-8), scale=1.0, color='#38BDF8', deep_color='#0C4A6E', start_frame=0, end_frame=60, erosion=0.45, ground=True, impact_frames=False)", CAT_STAGE, "Spawns one of 12 multi-layer 3D stylized VFX archetypes (energy_wave, big_sky_orb, grand_blast, nuke, violet_void, space_rock_rain, frost_burst, golden_aura, sky_zapper, moon_slash, water_serpent, tornado_vortex) with dual-mask erosion, 5-stage keyframes, and C++17 particles (0 extra lights)"),
        DpyCommandSpec("fuse_aaa_vfx", "dpy.fuse_aaa_vfx(prefix='Fusion', kind_a='energy_wave', kind_b='violet_void', mode='HYBRID_CORE_SHELL', pos=(0,1,0), target=(0,1,-8), scale=1.0, color_a='#38BDF8', color_b='#A855F7', start_frame=0, end_frame=90, impact_frames=True)", CAT_STAGE, "Fuses any 2 of the 12 AAA VFX archetypes via HYBRID_CORE_SHELL, CHAIN_SEQUENCE, CLASH_COLLISION, or ELEMENT_SWAP with optional impact frames and camera shake"),
        DpyCommandSpec("set_vfx_erosion", "dpy.set_vfx_erosion(name='', enabled=True, bands=3, erosion=0.45, scroll_speed=1.8, edge_hardness=0.85, core_color='#FFFFFF', mid_color='#38BDF8', deep_color='#0C4A6E', dissolve_start=0.65, start_frame=0, end_frame=60)", CAT_STAGE, "Configures 3-tone hard-edge cel shading, dual-mask scrolling erosion, and Body->Heat->Embers dissolve on a mesh or VFX group"),
        DpyCommandSpec("add_impact_frames", "dpy.add_impact_frames(frame=24, dim_frames=1, flash_frames=2, hit_x=0.5, hit_y=0.5, radial_lines=True, safe_mode=False, shake_amp=0.18)", CAT_TRANSFORMS, "Schedules Green-Screen-safe anime impact frames (pre-hit dim + B/W flash + radial speed lines) with optional camera shake at a timeline frame"),

        // Phase 14A SculptField Pro Hybrid Surface Nets + Selective QEF SDF Engine (1 new; 280 -> 281)
        DpyCommandSpec("sdf_sculpt", "dpy.sdf_sculpt(name='Sculpt', ops_csv='', resolution=48, smooth_k=0.05, noise_amp=0.0, noise_freq=4.0, roi_csv='', color='#EAB89B', roughness=0.45, metallic=0.0, pos=(0,0,0), bake_crevice_ao=True)", CAT_PRIMITIVES, "Extracts a watertight organic/hard-surface mesh via C++17 Hybrid Surface Nets + Selective QEF Dual Contouring + 2-tier Adaptive ROI SDF with optional multi-bounce crevice AO"),

        // Phase 14B 2K Smart PBR Atlas Baker Pro (1 new; 281 -> 282)
        DpyCommandSpec("bake_pbr_atlas", "dpy.bake_pbr_atlas(name='', preset='skin_pro', resolution=1024, color='', secondary_color='', wear=0.35, ao_strength=0.5, detail_scale=4.0, stitch=0.4, high_poly_name='')", CAT_STUDIO_PRO, "Bakes 5 UV-space Smart PBR PNG maps (albedo, OpenGL +Y normal, roughness, metallic, height) up to 2K with curvature/cavity AO/thickness masks, 9 triplanar presets, optional high-to-low BVH normal transfer, and 8px UV gutter dilation"),

        // Phase 14C World & Nature Pro (3 new; 282 -> 285)
        DpyCommandSpec("erode_terrain", "dpy.erode_terrain(name='Eroded_Terrain', size=24.0, height=5.5, grid=64, droplets=25000, thermal_steps=8, talus_deg=42.0, seed=42, pos=(0,0,0), bake_biome_pbr=False)", CAT_STAGE, "Generates a hydraulic-droplet + thermal talus-slip eroded terrain heightfield mesh with slope/altitude/gully vertex colors and optional 512px TERRAIN_BIOME Smart PBR atlas baking"),
        DpyCommandSpec("grow_tree_pro", "dpy.grow_tree_pro(name='Hero_Tree', species='oak', height=5.5, crown_radius=2.4, trunk_radius=0.28, attractors=220, leaf_density=0.85, seed=42, pos=(0,0,0))", CAT_PRIMITIVES, "Grows a Space Colonization + Leonardo da Vinci Pipe-Model (r^2.5) branching tree (oak, pine, banyan with aerial roots, willow weeping drape, or curved palm fronds) with root flare and double-sided foliage clusters"),
        DpyCommandSpec("add_wind_grass", "dpy.add_wind_grass(name='Wind_Grass', terrain_name='', width=14.0, depth=14.0, blades=2000, height=0.35, wind_lean=0.35, seed=42, pos=(0,0,0), animate_wind=True)", CAT_STAGE, "Spawns a terrain-conforming field of curved 3-segment grass blades with root-to-tip AO gradient and optional looping wind-sway keyframes")
    )

    val allOps: Set<String> by lazy { allCommands.map { it.op }.toSet() }

    /**
     * Dynamically constructs an always-up-to-date AI Director system prompt for external AI assistants
     * from [allCommands], live app enums, and the live [FullBodyAnimationCatalog].
     */
    fun buildDynamicAiStoryPrompt(): String =
        DraftRigAiKnowledgeCore.buildKnowledgeCore(
            vaultAssets = emptyList(),
            compactForClipboard = true,
            includePromptFooter = true
        )
}
