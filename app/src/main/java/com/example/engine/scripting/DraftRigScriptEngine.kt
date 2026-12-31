package com.example.engine.scripting

import com.example.engine.animation.ActionChoreographyEngine
import com.example.engine.animation.ActionLocomotionEngine
import com.example.engine.animation.AutoRigEngine
import com.example.engine.animation.AutoRigTemplate
import com.example.engine.animation.CreatureMotionEngine
import com.example.engine.animation.DuelStyle
import com.example.engine.animation.FacialExpressionEngine
import com.example.engine.animation.FullBodyAnimationCatalog
import com.example.engine.animation.GuidedRigAndWeightPaintEngine
import com.example.engine.animation.IkSolverEngine
import com.example.engine.animation.InbetweenStyle
import com.example.engine.animation.InteractionAction
import com.example.engine.animation.LimbPinEngine
import com.example.engine.animation.ModularActionEngine
import com.example.engine.animation.ModularAutoRigEngine
import com.example.engine.animation.ModularChannel
import com.example.engine.animation.ModularControlSelection
import com.example.engine.animation.ModularPresetCatalog
import com.example.engine.animation.MotionInbetweenEngine
import com.example.engine.animation.OutfitWeightTransferEngine
import com.example.engine.animation.SpeakingMode
import com.example.engine.model.JointPlacementMode
import com.example.engine.model.ModularLimbType
import com.example.engine.model.PoseOffsetBodyPart
import com.example.engine.model.WeightPaintBrush
import com.example.engine.gl.SkyEnvironmentManager
import com.example.engine.model.AnimationClipTrack
import com.example.engine.model.AspectRatioPreset
import com.example.engine.model.AudioTrackData
import com.example.engine.model.CameraCutMarker
import com.example.engine.model.CameraData
import com.example.engine.model.CameraPipCorner
import com.example.engine.model.CameraShakePreset
import com.example.engine.model.RealismPassConfig
import com.example.engine.model.CharacterBuildSpec
import com.example.engine.model.CharacterCategory
import com.example.engine.model.CharacterMeshBuilder
import com.example.engine.model.ColorGradingConfig
import com.example.engine.model.ColorGradingPreset
import com.example.engine.model.CostumePreset
import com.example.engine.model.CullMode
import com.example.engine.model.DeformMode
import com.example.engine.model.EmotionIconKind
import com.example.engine.model.FacialExpressionConfig
import com.example.engine.model.FacialExpressionPreset
import com.example.engine.model.HairBuilderEngine
import com.example.engine.model.HairPreset
import com.example.engine.model.IndianStoryGenerators
import com.example.engine.model.InterpolationType
import com.example.engine.model.Keyframe
import com.example.engine.model.KeyframeProperty
import com.example.engine.model.LathePreset
import com.example.engine.model.LightData
import com.example.engine.model.LightMasks
import com.example.engine.model.LightType
import com.example.engine.model.LocomotionConfig
import com.example.engine.model.LocomotionStyle
import com.example.engine.model.MaterialCondition
import com.example.engine.model.MaterialData
import com.example.engine.model.StudioMaterialCategory
import com.example.engine.model.StudioMaterialVaultCatalog
import com.example.engine.model.Math3D
import com.example.engine.io.MediaPlaneManager
import com.example.engine.model.MeshData
import com.example.engine.model.MeshEditingOps
import com.example.engine.model.MeshModifiersAdvanced
import com.example.engine.model.MeshModifiersEngine
import com.example.engine.model.ModifierAxis
import com.example.engine.model.NodeType
import com.example.engine.model.OrganicKind
import com.example.engine.model.ParticlePreset
import com.example.engine.model.PhysicsBodyData
import com.example.engine.model.SpringBoneConfig
import com.example.engine.model.SurfaceFoliageEngine
import com.example.engine.model.SurfaceScatterMode
import com.example.engine.model.PhysicsBodyType
import com.example.engine.model.PivotMode
import com.example.engine.model.PrimitiveKind
import com.example.engine.model.PrimitiveMeshFactory
import com.example.engine.model.AmbientParticleData
import com.example.engine.model.AmbientParticlePreset
import com.example.engine.model.AmbientParticleSystem
import com.example.engine.model.CloudClusterConfig
import com.example.engine.model.EasingCurve
import com.example.engine.model.LandscapeConfig
import com.example.engine.model.LandscapeNoiseType
import com.example.engine.model.LandscapePreset
import com.example.engine.model.LightBeamData
import com.example.engine.model.TerrainScatterEngine
import com.example.engine.model.WeatherController
import com.example.engine.model.WeatherPreset
import com.example.engine.model.ProceduralGeometryNodes
import com.example.engine.model.ProceduralLandscapeEngine
import com.example.engine.model.ProceduralMotionConfig
import com.example.engine.model.SceneDocument
import com.example.engine.model.SceneNode
import com.example.engine.model.SkeletonData
import com.example.engine.model.SkyEnvironmentConfig
import com.example.engine.model.SkyEnvironmentPreset
import com.example.engine.model.Text3DData
import com.example.engine.model.Text3DMeshFactory
import com.example.engine.model.Transform3D
import com.example.engine.model.TreeStyle
import com.example.engine.model.UvProjectionMode
import com.example.engine.model.Vec3
import com.example.engine.model.WeaponKind
import com.example.data.SceneSerializer
import com.example.engine.gl.ProceduralHdriEngine
import com.example.engine.model.AutoFitCategory
import com.example.engine.model.AutoFitEngine
import com.example.engine.model.ModularAssemblyEngine
import com.example.engine.model.ProceduralHdriConfig
import com.example.engine.model.ProceduralHdriPreset
import com.example.engine.model.ProceduralPbrType
import com.example.engine.model.ToneMapMode
import com.example.engine.physics.CharacterBodyColliderBuilder
import com.example.engine.physics.CharacterClothVbdEngine
import com.example.engine.physics.ClothMaterialPreset
import com.example.engine.physics.ClothPhysicsSolver
import com.example.engine.physics.ClothPreset
import com.example.engine.physics.ClothSimConfig
import com.example.engine.physics.HelperBoneChainExtruder
import com.example.engine.physics.RigidBodyPhysicsEngine
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale
import java.util.UUID
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

data class ScriptCommand(
    val op: String,
    val json: JSONObject
)

data class ScriptApplyResult(
    val ok: Boolean,
    val scene: SceneDocument,
    val appliedOps: Int = 0,
    val createdNodes: Int = 0,
    val logs: List<String> = emptyList(),
    val error: String = "",
    val elapsedMs: Long = 0L,
    val usedNativePocketPy: Boolean = false,
    val directorCameraPip: Boolean? = null,
    val directorPipCorner: CameraPipCorner? = null,
    val directorShowSafeFrame: Boolean? = null,
    val directorShowCutTrack: Boolean? = null
)

data class ScriptTemplate(
    val id: String,
    val title: String,
    val badge: String,
    val description: String,
    val code: String
)

object DraftRigScriptTemplates {

    val ALL: List<ScriptTemplate> = listOf(
        ScriptTemplate(
            id = "mountain_terrain",
            title = "Mountain Terrain",
            badge = "Noise",
            description = "Procedural fBm mountain landscape + summit flag + pines",
            code = """
import dpy

dpy.add_terrain("Alpine_Ridge", size=18.0, height=3.8, seed=42, resolution=26, color="#4D7C52")
dpy.scatter("cone", "Pine", count=18, radius=7.5, seed=11, minScale=0.55, maxScale=1.15, color="#1B5E20")
dpy.add_cloth("flag", "Summit_Flag", x=0.0, y=3.6, z=0.0, wind=5.5)
print("Generated procedural mountain + 18 pines + summit flag")
            """.trimIndent()
        ),
        ScriptTemplate(
            id = "temple_pillar_ring",
            title = "Temple Pillar Ring",
            badge = "Arch",
            description = "Radial temple colonnade with golden roof ring and banner",
            code = """
import dpy

dpy.add_primitive("cylinder", "Temple_Plinth", x=0.0, y=0.25, z=0.0, sx=6.2, sy=0.35, sz=6.2, color="#B08D57")
dpy.array_radial("cylinder", "Pillar", count=12, radius=4.6, centerX=0.0, centerY=1.75, centerZ=0.0, sx=0.42, sy=2.1, sz=0.42, color="#D4B483")
dpy.add_primitive("torus", "Crown_Ring", x=0.0, y=3.3, z=0.0, rx=90.0, sx=7.1, sy=7.1, sz=1.2, color="#D4AF37")
dpy.add_primitive("pyramid", "Sanctum_Spire", x=0.0, y=1.35, z=0.0, sx=1.5, sy=2.0, sz=1.5, color="#F59E0B")
dpy.set_material("Sanctum_Spire", color="#F59E0B", metallic=0.82, roughness=0.22)
dpy.add_cloth("flag", "Temple_Banner", x=0.0, y=2.9, z=0.0, wind=4.2)
print("Built 12-pillar temple colonnade")
            """.trimIndent()
        ),
        ScriptTemplate(
            id = "domino_chain",
            title = "Domino Physics Chain",
            badge = "Jolt",
            description = "Linear domino lineup with Jolt rigid-body physics + striker ball",
            code = """
import dpy

dpy.add_primitive("plane", "Domino_Floor", x=0.0, y=0.0, z=0.0, sx=6.0, sy=1.0, sz=4.0, color="#334155")
dpy.set_physics("Domino_Floor", dynamic=False, mass=0.0, bounciness=0.2)

for i in range(10):
    name = f"Domino_{i + 1}"
    dpy.add_primitive("cube", name, x=-4.5 + i * 1.0, y=0.9, z=0.0, sx=0.22, sy=1.8, sz=0.85, color="#F97316")
    dpy.set_physics(name, dynamic=True, mass=1.2, bounciness=0.25)

dpy.add_primitive("sphere", "Striker_Ball", x=-6.0, y=1.5, z=0.0, sx=0.75, sy=0.75, sz=0.75, color="#38BDF8")
dpy.set_physics("Striker_Ball", dynamic=True, mass=3.5, bounciness=0.6)
print("Ready! Tap Physics -> Bake Jolt to simulate dominoes")
            """.trimIndent()
        ),
        ScriptTemplate(
            id = "spiral_staircase",
            title = "Spiral Staircase",
            badge = "Math",
            description = "Helical procedural steps using sin/cos + custom crystal mesh",
            code = """
import dpy
import math

dpy.add_primitive("cylinder", "Central_Axis", x=0.0, y=2.8, z=0.0, sx=0.5, sy=4.2, sz=0.5, color="#64748B")
for i in range(20):
    angle = i * 0.35
    x = math.cos(angle) * 2.1
    z = math.sin(angle) * 2.1
    y = 0.25 + i * 0.26
    deg = -angle * 57.2958
    dpy.add_primitive("cube", f"Step_{i + 1}", x=x, y=y, z=z, ry=deg, sx=1.6, sy=0.16, sz=0.65, color="#CBD5E1")

verts = [[0.0, 6.9, 0.0], [0.6, 5.9, 0.0], [0.0, 5.9, 0.6], [-0.6, 5.9, 0.0], [0.0, 5.9, -0.6], [0.0, 5.2, 0.0]]
faces = [[0, 1, 2], [0, 2, 3], [0, 3, 4], [0, 4, 1], [5, 2, 1], [5, 3, 2], [5, 4, 3], [5, 1, 4]]
dpy.create_mesh("Apex_Crystal", verts, faces, color="#38BDF8")
print("Built 20-step spiral staircase + custom diamond crystal")
            """.trimIndent()
        ),
        ScriptTemplate(
            id = "orbit_cinema_shot",
            title = "Orbit Cinema Shot",
            badge = "Director",
            description = "Hero monolith + orbiting director camera with Look-At & shake",
            code = """
import dpy

dpy.add_primitive("torus", "Hero_Artifact", x=0.0, y=1.6, z=0.0, rx=30.0, sx=1.5, sy=1.5, sz=1.5, color="#F59E0B")
dpy.set_material("Hero_Artifact", color="#F59E0B", metallic=0.88, roughness=0.18)
dpy.array_radial("cube", "Accent", count=8, radius=3.8, centerX=0.0, centerY=0.5, centerZ=0.0, sx=0.45, sy=1.0, sz=0.45, color="#6366F1")

dpy.add_camera("Orbit_Cam", x=6.5, y=2.6, z=0.0, fov=40.0)
dpy.animate_orbit("Orbit_Cam", centerX=0.0, centerY=2.4, centerZ=0.0, radius=6.5, startFrame=0, endFrame=120, loops=1.0)
dpy.camera_look_at("Orbit_Cam", "Hero_Artifact", follow=False)
dpy.camera_shake("Orbit_Cam", preset="handheld", intensity=0.22)
dpy.camera_cut(frame=0, camName="Orbit_Cam", blendFrames=0)
print("Orbit cinema camera rigged for 120 frames")
            """.trimIndent()
        ),
        ScriptTemplate(
            id = "forest_prop_scatter",
            title = "Forest Prop Scatter",
            badge = "Instanced",
            description = "GPU-instancing friendly seeded forest canopy + boulders",
            code = """
import dpy

dpy.add_terrain("Forest_Floor", size=22.0, height=1.2, seed=9, resolution=20, color="#3F6212")
dpy.scatter("cone", "Canopy", count=32, radius=9.5, seed=7, minScale=0.75, maxScale=1.75, color="#15803D")
dpy.scatter("sphere", "Boulder", count=14, radius=9.0, seed=19, minScale=0.35, maxScale=0.85, color="#64748B")
print("Scattered 32 instanced trees + 14 boulders")
            """.trimIndent()
        ),
        ScriptTemplate(
            id = "temple_kalash_trees",
            title = "Temple Kalash & Trees",
            badge = "GeoNodes",
            description = "Sacred Lathe Kalash & Temple Dome + Mango/Palm trees + Clouds & Rocks",
            code = """
import dpy

dpy.create_lathe("Temple_Dome", points="temple_dome", segments=28, color="#D4AF37")
dpy.move("Temple_Dome", x=0.0, y=1.2, z=0.0)
dpy.create_lathe("Sacred_Kalash", points="kalash", segments=24, color="#F59E0B")
dpy.move("Sacred_Kalash", x=0.0, y=3.9, z=0.0)
dpy.scale("Sacred_Kalash", sx=0.55, sy=0.55, sz=0.55)
dpy.add_tree("Mango_Left", style="mango", x=-4.2, y=0.0, z=-1.5, seed=7, height=3.6)
dpy.add_tree("Palm_Right", style="palm", x=4.4, y=0.0, z=-1.2, seed=19, height=4.2)
dpy.add_rock("Temple_Boulder", x=-2.2, y=0.0, z=2.1, radius=0.85, seed=5)
dpy.add_cloud("Sky_Cloud", x=1.5, y=6.5, z=-4.5, radius=1.5, seed=11)
print("Built Temple Dome, Kalash, Trees, Boulder & Cloud")
            """.trimIndent()
        ),
        ScriptTemplate(
            id = "flower_petals_flythrough",
            title = "Flower Petals & Path Flythrough",
            badge = "Cinema",
            description = "Curved spline arch + GPU-instanced flower petals + Follow-Path camera",
            code = """
import dpy

arch_pts = [[-4.0, 0.2, 0.0], [-2.0, 3.2, 0.0], [0.0, 4.2, 0.0], [2.0, 3.2, 0.0], [4.0, 0.2, 0.0]]
dpy.create_tube("Garland_Arch", points=arch_pts, radius=0.22, color="#F97316")
dpy.create_lathe("Center_Diya", points="diya", segments=24, color="#D97706")
dpy.emit_particles(preset="flower_petals", count=28, radius=4.2, start_frame=0, end_frame=90, seed=13)
dpy.add_camera("Fly_Cam", x=-6.0, y=2.5, z=6.0, fov=42.0)
cam_path = [[-6.0, 2.2, 6.0], [-2.5, 3.0, 4.5], [0.0, 2.6, 5.2], [3.5, 2.8, 4.0], [6.0, 2.0, 1.5]]
dpy.animate_along_path("Fly_Cam", points=cam_path, start_frame=0, end_frame=90, auto_orient=True)
dpy.camera_look_at("Fly_Cam", "Center_Diya", follow=False)
dpy.camera_cut(frame=0, camName="Fly_Cam", blendFrames=0)
print("Baked 28 GPU-instanced flower petals + 90f camera flythrough")
            """.trimIndent()
        ),
        ScriptTemplate(
            id = "desi_village_story",
            title = "A-to-Z Desi Village Story",
            badge = "A-to-Z",
            description = "Full 180f sunset story: Mango tree, Kalash, Aarav & Maya acting, petals, 3D title & 2 cameras",
            code = """
import dpy

dpy.clear_scene()
dpy.set_timeline(total_frames=180, fps=30)
dpy.set_sky("VILLAGE_SUNSET")

dpy.add_primitive("plane", "Village_Ground", x=0.0, y=0.0, z=0.0, sx=9.0, sy=1.0, sz=9.0, color="#5C4033")
dpy.add_tree("Village_Mango", style="mango", x=-3.6, y=0.0, z=-2.4, seed=7, height=3.8)
dpy.create_lathe("Temple_Kalash", points="kalash", segments=24, color="#F59E0B")
dpy.move("Temple_Kalash", x=2.6, y=0.0, z=-2.2)

dpy.add_character("Aarav", style="desi_hero", x=-1.4, y=0.0, z=0.6, rot_y=35.0)
dpy.apply_preset("Aarav", preset_id="fb_walk", start_frame=0, duration=90, loop=True)
dpy.set_expression("Aarav", mood="HAPPY", start_frame=0, duration=180)

dpy.add_character("Maya", style="streetwear_maya", x=1.3, y=0.0, z=0.5, rot_y=-35.0)
dpy.apply_preset("Maya", preset_id="fb_namaskar", start_frame=15, duration=120, loop=True)
dpy.set_expression("Maya", mood="SPEAKING", start_frame=15, duration=150)

dpy.emit_particles(preset="flower_petals", count=24, radius=4.0, start_frame=0, end_frame=180, seed=13)
dpy.add_text3d("DESI VILLAGE", name="Story_Title", x=0.0, y=3.3, z=-1.8, color="#F59E0B", scale=0.85)

dpy.add_camera("Wide_Cam", x=0.0, y=2.6, z=7.2, fov=45.0, make_active=True)
dpy.camera_look_at("Wide_Cam", "Aarav", follow=False, height_offset=1.2)
dpy.add_camera("Close_Cam", x=2.8, y=1.8, z=3.4, fov=36.0, make_active=False)
dpy.camera_look_at("Close_Cam", "Maya", follow=True, height_offset=1.35)
dpy.camera_cut(frame=0, camName="Wide_Cam", blendFrames=0)
dpy.camera_cut(frame=85, camName="Close_Cam", blendFrames=20)
print("Directed A-to-Z Desi Village Story (180f @ 30fps)")
            """.trimIndent()
        )
    )

    val AI_PROMPT_HELPER: String
        get() = DpyApiRegistry.buildDynamicAiStoryPrompt()
}

/**
 * Atomic procedural 3D command executor for DraftRig 3D's offline Python (`dpy`) sandbox.
 * Applies validated JSON commands emitted by PocketPy (or JVM fallback) to a [SceneDocument]
 * in a single atomic pass so 1-tap Undo reverts the entire script cleanly.
 */
object DraftRigScriptEngine {

    private const val MAX_ARRAY_COUNT = 128
    private const val MAX_SCATTER_COUNT = 2_000
    private const val MAX_TERRAIN_RES = 48
    private const val MIN_TERRAIN_RES = 4
    private const val MAX_ORBIT_SAMPLES = 96

    /**
     * Exact set of all `dpy` ops executed by [applyCommands]. Verified against [DpyApiRegistry.allOps]
     * in unit tests so newly added ops can never be omitted from the dynamic AI Prompt Helper.
     */
    val SUPPORTED_OPS: Set<String> = setOf(
        // Stage & Timeline (6)
        "clear_scene", "set_timeline", "set_sky", "set_green_screen", "add_light", "add_text3d",
        // Characters & Acting (5)
        "add_character", "apply_preset", "pose_bone", "set_expression", "set_speaker",
        // Camera Director (6)
        "add_camera", "set_camera_fov", "camera_roll", "camera_look_at", "camera_shake", "camera_cut",
        // Primitives & Modifiers (34)
        "add_primitive", "create_mesh", "add_terrain", "array_linear", "array_radial", "scatter",
        "set_material", "mirror", "subdivide", "deform", "solidify", "decimate", "merge", "bevel",
        "displace", "auto_uv",
        "wireframe", "voxel_remesh", "low_poly_facet", "cast_sphere", "inflate", "ground_snap",
        "explode_pieces", "squash_stretch", "snap_to_terrain", "auto_smooth", "clean_mesh",
        "screw_helix", "shear", "flip_normals", "bulge", "paint_gradient", "uv_transform",
        "normalize_scale",
        // Geometry Nodes & Particles (6)
        "create_lathe", "create_tube", "add_tree", "add_cloud", "add_rock", "emit_particles",
        // Physics & Cloth (4)
        "set_physics", "add_cloth", "bake_physics", "bake_ragdoll",
        // Transforms & Animation (10)
        "move", "rotate", "scale", "delete", "parent", "set_visibility",
        "keyframe", "keyframe_transform", "animate_orbit", "animate_along_path",
        // Indian Story & Architecture Generators (37)
        "add_stairs", "add_arch", "add_house", "add_water", "add_fence", "add_road", "add_gear",
        "add_temple_tower", "add_well", "add_campfire", "add_boat", "add_grass_patch",
        "add_lamp_post", "add_charpai", "add_signboard", "add_handpump", "add_haystack",
        "add_tea_stall", "add_temple_bell", "add_chulha", "add_school_desk",
        "add_bullock_cart", "add_auto_rickshaw", "add_tractor", "add_bicycle", "add_jeep",
        "add_cow", "add_dog", "add_bird", "add_elephant",
        "add_weapon", "add_throne", "add_emotion_icon", "add_magic_aura",
        "add_lightning", "add_dust_puff", "add_waterfall",
        // Universal Studio, Layers, World Atmosphere & Export Pro (15)
        "begin_layer", "set_layer_visible", "clear_layer", "duplicate_linked",
        "set_cast_shadow", "set_emission", "set_wetness", "set_pivot",
        "set_sun_angles", "set_sky_panorama", "add_backdrop_plane",
        "set_height_fog", "set_bloom", "set_light_mask", "set_aspect_ratio",
        // Phase 2: Parametric Landscapes, 3D Clouds, God Rays, Ambient Particles & Pro Motion (9)
        "add_landscape", "paint_terrain_biomes", "add_cloud_cluster", "add_light_beam",
        "add_particles", "set_keyframe_easing", "animate_sway", "animate_spin", "animate_flicker",
        // Phase 3: Heightmap Terrain, Valley Carve, PCG Biome Scatter, Dynamic Weather, Cull Distance & Terrain-Follow (6 new; snap_to_terrain upgraded)
        "import_heightmap_terrain", "carve_terrain_path", "scatter_on_terrain",
        "set_weather_preset", "set_cull_distance", "animate_terrain_follow",
        // Phase 4A: Offline Auto-Rig (6 Species), AI Bone Control, Socket Attachment & Creature Motion (7 new; pose_bone upgraded)
        "auto_rig_mesh", "list_bones", "reset_pose", "attach_to_bone",
        "animate_bone_wave", "animate_wing_flap", "animate_quadruped_walk",
        // Phase 4B: Animated Water Lake, Surface Foliage/Moss, Hanging Vines, Match Real Height & Cinematic Vignette (5 new)
        "add_water_lake", "scatter_on_mesh", "add_hanging_vines",
        "set_real_height", "set_cinematic_vignette",
        // Phase 4C: 10-Style Locomotion Director, Walk-to-Target, Smart Interactions, Action Duel & Crowd Surround (5 new)
        "set_locomotion_style", "walk_to_target", "interact_with_object",
        "choreograph_duel", "choreograph_crowd_surround",
        // Phase 4D: Anime/Toon Cel Shader, Curve Hair Builder, Outfit Fit & Transfer, Spring Bones, Facial Expressions & Pro Color Grading (6 new)
        "set_toon_shader", "create_hair_strand", "fit_and_transfer_weights",
        "add_spring_bone", "set_facial_expression", "set_color_grading",
        // Phase 5: Unified AI Telemetry, Vault Spawning & Modular 3D Modeling (9 new; 161 -> 170)
        "get_scene_summary", "spawn_vault_asset", "add_camera_shot",
        "add_loft_limb", "mirror_part", "add_limb_between",
        "get_bounds", "verify_assembly", "animate_assembly",
        // Phase 5B: Scriptable IK, Limb Pinning, Smart In-Betweening & Auto-Rig Audit (4 new; 170 -> 174)
        "solve_ik", "pin_limb", "inbetween_pose", "verify_rig",
        // Phase 6: Procedural Physical HDRI, AgX/ACES Tonemap, 13 Triplanar PBR Textures, Skin/Clearcoat & 1-Click Auto-Fit (5 new; 174 -> 179)
        "set_procedural_hdri", "set_procedural_pbr", "set_advanced_skin_mat",
        "auto_fit_asset", "apply_studio_lookdev",
        // Phase 7: Offline Studio Material Vault (64 Seamless Procedural PBR; 3 new; 179 -> 182)
        "list_vault_materials", "apply_vault_material", "customize_vault_material",
        // Phase B: VBD+DAT Character Cloth, Body Colliders & Helper Bone Chains (6 new; 182 -> 188)
        "build_body_colliders", "attach_character_cloth", "set_cloth_material",
        "extrude_physics_chain", "tune_physics_chain", "bake_character_physics",
        // Phase C: Modular Pro Auto-Rig, 6-Pin Smart Landmarks, 3-Bone Animal IK & Split-Part Smart Bind (6 new; 188 -> 194)
        "place_rig_landmarks", "add_rig_limb", "match_rebuild_rig",
        "solve_3bone_ik", "smart_bind_rig", "toggle_facial_rig",
        // Phase D1: Guided Body + 5-Finger Hand Rig, Calibrate Pose Offset & 3D Weight Paint (5 new; 194 -> 199)
        "rig_hand_fingers", "snap_rig_joint", "calibrate_pose_offset",
        "paint_bone_weight", "set_weight_heatmap_mode",
        // Phase D2: Auto-UV Packer, 3D Texture Paint, Mesh Edit Ops, High-to-Low Baker, Proportional Edit & Collection Outliner (6 new; 199 -> 205)
        "auto_uv_pack", "paint_texture_3d", "mesh_edit_op",
        "bake_high_to_low", "set_proportional_edit", "organize_collection",
        // Phase E: Pro Character Modeling & Modifier Engine (8 new; 205 -> 213)
        "subdivide_smooth", "add_solidify", "apply_mirror_weld", "skin_from_bones",
        "shrinkwrap_to", "add_curve_tube", "boolean_remesh", "deform_and_clean",
        // High-Capacity Studio Limits Upgrade (2 new; 213 -> 215)
        "set_timeline_duration", "optimize_mesh_lod",
        // C++ Turbo V2 & 500 MB 3D City Streaming Upgrade (2 new; 215 -> 217)
        "import_large_scene", "set_scene_lod",
        // Zero-Clip Cloth & Soft-Body Engine V2 (2 new; 217 -> 219)
        "set_cloth_v2_solver", "add_cloth_seam_or_softbody",
        // UV Paint Kit, C++17+NEON Auto-PBR, Flipbook & Alpha-Cutout (3 new; 219 -> 222)
        "export_uv_paint_kit", "generate_pbr_from_albedo", "set_material_flipbook_and_cutout",
        // Phase F: Audio Lip-Sync, Graph Editor Curves, Onion Skinning & GPU VFX Particles (4 new; 222 -> 226)
        "import_audio_and_lipsync", "set_keyframe_curve", "set_onion_skinning", "add_vfx_particle_emitter",
        // Compact High-Level Recipe Helpers (5 new; 226 -> 231)
        "setup_stage", "add_part", "add_batch_parts", "add_styled_row", "add_camera_move",
        // Phase 2 AI Skills & High-Level Automation Helpers (4 new; 231 -> 235)
        "audit_scene", "animate_prop_loop", "setup_turntable", "prepare_game_ready",
        // Phase 3 Ultimate 1-Line Recipes (9 new; 235 -> 244)
        "place_relative", "frame_camera", "add_radial_ring", "add_lighting_rig",
        "add_arch_or_frame", "add_scatter_zone", "add_building_block",
        "add_street_segment", "add_storyboard_shots",
        // Pro C++17 Real-Time Sculpting APIs (2 new; 244 -> 246)
        "sculpt_stroke", "sculpt_path",
        // Phase 4A+4B Ultimate 1-Line Recipes & Universal Builders (15 new; 246 -> 261)
        "add_room_shell", "add_furniture_prop", "add_vehicle",
        "choreograph_character", "apply_palette_theme", "add_nature_cluster",
        "add_loft_profile", "connect_points_beam", "add_grid_surface",
        "apply_surface_recipe", "add_secondary_overlap", "add_product_studio",
        "add_title_card_3d", "add_vfx_setpiece", "add_stairs_or_bridge",
        // Phase 5 Token-Efficiency, Motion Graphics & Pro Cinema Recipes (9 new; 261 -> 270)
        "spawn_preset_scene", "add_camera_shake_rig", "animate_exploded_view",
        "add_data_chart_3d", "animate_beat_sync", "add_flock_formation",
        "add_gear_mechanism", "add_neon_sign", "add_dialogue_cameras",
        // Phase 6A Pro Realism Pass, Glass/Water & Social Reel Director UX (3 new; 270 -> 273)
        "set_realism_pass", "set_glass_water_material", "set_director_reel_mode",
        // Phase 6B Pro C++17 Mesh & UV Engine (meshoptimizer + xatlas + manifold; 3 new; 273 -> 276)
        "optimize_mesh_pro", "unwrap_uv_xatlas", "boolean_manifold",
        // Phase 7A Compositional AAA Stylized VFX & 2-Effect Fusion Engine (4 new; 276 -> 280)
        "add_aaa_vfx", "fuse_aaa_vfx", "set_vfx_erosion", "add_impact_frames",
        // Phase 14A SculptField Pro Hybrid Surface Nets + Selective QEF SDF Engine (1 new; 280 -> 281)
        "sdf_sculpt",
        // Phase 14B 2K Smart PBR Atlas Baker Pro (1 new; 281 -> 282)
        "bake_pbr_atlas",
        // Phase 14C World & Nature Pro (3 new; 282 -> 285)
        "erode_terrain", "grow_tree_pro", "add_wind_grass"
    )

    private val DPY_ALIAS_MAP: Map<String, String> = mapOf(
        "add_box" to "add_primitive",
        "add_cube" to "add_primitive",
        "add_ball" to "add_primitive",
        "add_sphere" to "add_primitive",
        "add_plane" to "add_primitive",
        "add_ground" to "add_primitive",
        "add_ground_plane" to "add_primitive",
        "add_cylinder" to "add_primitive",
        "add_cone" to "add_primitive",
        "add_point_light" to "add_light",
        "add_spot_light" to "add_light",
        "add_directional_light" to "add_light",
        "add_sun" to "add_light",
        "set_color" to "set_material",
        "set_albedo" to "set_material",
        "delete_all" to "clear_scene",
        "reset_scene" to "clear_scene",
        "remove" to "delete",
        "remove_object" to "delete",
        "delete_object" to "delete",
        "set_position" to "move",
        "orbit_camera" to "setup_turntable",
        "turntable" to "setup_turntable",
        "add_turntable" to "setup_turntable",
        "animate_loop" to "animate_prop_loop",
        "check_scene" to "audit_scene",
        "validate_scene" to "audit_scene",
        "optimize" to "prepare_game_ready",
        "game_ready" to "prepare_game_ready"
    )

    private val AERIAL_CEILING_TAGS: List<String> = listOf(
        "bird", "cloud", "drone", "plane", "moon", "sun", "star",
        "lamp", "lantern", "chandelier", "sign", "hanging", "balloon", "ufo", "sky"
    )

    private val ANATOMY_SUBPART_TAGS: Set<String> = setOf(
        "head", "neck", "face", "eye", "brow", "nose", "ear", "mouth", "hair",
        "shoulder", "upperarm", "forearm", "elbow", "wrist", "hand", "finger",
        "torso", "chest", "waist", "pelvis", "hip", "thigh", "knee", "shin", "calf",
        "coat", "jacket", "shirt", "tunic", "lapel", "collar", "pocket", "btn",
        "button", "watch", "belt", "cape", "hat", "helmet", "glasses"
    )

    private fun isAnatomySubpartName(name: String): Boolean {
        val rawTokens = name.split('_', '-', ' ', '.')
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() }
        val camelTokens = name
            .replace(Regex("([a-z0-9])([A-Z])"), "$1_$2")
            .split('_', '-', ' ', '.')
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() }
        val allTokens = (rawTokens + camelTokens).toSet()
        return allTokens.any { tok ->
            tok in ANATOMY_SUBPART_TAGS || ANATOMY_SUBPART_TAGS.any { tag ->
                tag.length >= 4 && tok.endsWith(tag)
            }
        }
    }

    /**
     * Suggests the closest registered `dpy.*` command for an unknown or mistyped name.
     * Checks verified aliases first, then Levenshtein edit distance (<= 3), then substring match.
     * Every returned command is guaranteed to exist in [DpyApiRegistry.allCommands].
     */
    fun suggestClosestDpyCommand(unknownName: String): String? {
        val clean = unknownName.trim().removePrefix("dpy.").substringBefore("(").lowercase()
        if (clean.isEmpty()) return null
        val alias = DPY_ALIAS_MAP[clean]
        if (alias != null && alias in SUPPORTED_OPS) return alias

        var bestOp: String? = null
        var bestDist = Int.MAX_VALUE
        var bestSub: String? = null
        for (spec in DpyApiRegistry.allCommands) {
            val op = spec.op
            val opLower = op.lowercase()
            if (opLower == clean) return op
            val d = dpyLevenshtein(clean, opLower)
            if (d < bestDist) {
                bestDist = d
                bestOp = op
            }
            if (bestSub == null && clean.length >= 4 && (opLower.contains(clean) || clean.contains(opLower))) {
                bestSub = op
            }
        }
        return when {
            bestDist <= 3 -> bestOp
            bestSub != null -> bestSub
            else -> null
        }
    }

    private fun dpyLevenshtein(a: String, b: String): Int {
        val m = a.length
        val n = b.length
        val dp = IntArray(n + 1) { it }
        for (i in 1..m) {
            var prev = dp[0]
            dp[0] = i
            for (j in 1..n) {
                val cur = dp[j]
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                dp[j] = minOf(dp[j] + 1, dp[j - 1] + 1, prev + cost)
                prev = cur
            }
        }
        return dp[n]
    }

    private fun formatUnsupportedDpyError(unknownOp: String): String {
        val suggestion = suggestClosestDpyCommand(unknownOp)
        return if (suggestion != null) {
            "Unsupported dpy command: '$unknownOp' — Did you mean dpy.$suggestion()?"
        } else {
            "Unsupported dpy command: '$unknownOp'"
        }
    }

    fun runScript(
        scene: SceneDocument,
        sourceCode: String,
        maxCommands: Int = NativePythonBridge.MAX_SCRIPT_COMMANDS,
        timeoutMs: Long = NativePythonBridge.DEFAULT_TIMEOUT_MS,
        selectedNodeId: String? = null,
        vaultAssets: List<VaultAssetSummary> = emptyList()
    ): ScriptApplyResult {
        val activeNodeName = selectedNodeId
            ?.let { id -> scene.nodes.firstOrNull { it.id == id }?.name }
            ?: scene.nodes.firstOrNull {
                it.nodeType != NodeType.CAMERA && it.nodeType != NodeType.LIGHT
            }?.name
            ?: ""

        val exec = NativePythonBridge.execute(
            sourceCode = sourceCode,
            maxCommands = maxCommands,
            timeoutMs = timeoutMs,
            activeNodeName = activeNodeName
        )
        if (!exec.ok) {
            return ScriptApplyResult(
                ok = false,
                scene = scene,
                appliedOps = 0,
                createdNodes = 0,
                logs = exec.logs,
                error = exec.error.ifBlank { "Python script execution failed." },
                elapsedMs = exec.elapsedMs,
                usedNativePocketPy = exec.usedNativePocketPy
            )
        }

        val parsed = exec.commands.map { json ->
            ScriptCommand(op = json.optString("op", ""), json = json)
        }
        val applied = applyCommands(
            scene = scene,
            commands = parsed,
            selectedNodeId = selectedNodeId,
            vaultAssets = vaultAssets
        )
        return applied.copy(
            logs = exec.logs + applied.logs,
            elapsedMs = exec.elapsedMs,
            usedNativePocketPy = exec.usedNativePocketPy
        )
    }

    /**
     * Non-destructive Dry-Run / Pre-flight validator.
     * Routes code through [PythonSyntaxCompatRewriter] and [NativePythonBridge.execute]
     * without mutating [scene], so nested-tuple `for` loops never trigger false syntax errors.
     */
    fun dryRunScript(
        scene: SceneDocument,
        sourceCode: String,
        maxCommands: Int = NativePythonBridge.MAX_SCRIPT_COMMANDS,
        timeoutMs: Long = NativePythonBridge.DEFAULT_TIMEOUT_MS,
        selectedNodeId: String? = null
    ): ScriptApplyResult {
        val activeNodeName = selectedNodeId
            ?.let { id -> scene.nodes.firstOrNull { it.id == id }?.name }
            ?: scene.nodes.firstOrNull {
                it.nodeType != NodeType.CAMERA && it.nodeType != NodeType.LIGHT
            }?.name
            ?: ""

        val exec = NativePythonBridge.execute(
            sourceCode = sourceCode,
            maxCommands = maxCommands,
            timeoutMs = timeoutMs,
            activeNodeName = activeNodeName
        )
        if (!exec.ok) {
            return ScriptApplyResult(
                ok = false,
                scene = scene,
                appliedOps = 0,
                createdNodes = 0,
                logs = exec.logs,
                error = exec.error.ifBlank { "Python pre-flight validation failed." },
                elapsedMs = exec.elapsedMs,
                usedNativePocketPy = exec.usedNativePocketPy
            )
        }
        val unknownOp = exec.commands
            .map { it.optString("op", "") }
            .firstOrNull { it.isNotBlank() && it !in SUPPORTED_OPS }
        if (unknownOp != null) {
            return ScriptApplyResult(
                ok = false,
                scene = scene,
                appliedOps = 0,
                createdNodes = 0,
                logs = exec.logs,
                error = formatUnsupportedDpyError(unknownOp),
                elapsedMs = exec.elapsedMs,
                usedNativePocketPy = exec.usedNativePocketPy
            )
        }
        return ScriptApplyResult(
            ok = true,
            scene = scene,
            appliedOps = exec.commands.size,
            createdNodes = 0,
            logs = exec.logs,
            elapsedMs = exec.elapsedMs,
            usedNativePocketPy = exec.usedNativePocketPy
        )
    }

    fun applyCommands(
        scene: SceneDocument,
        commands: List<ScriptCommand>,
        selectedNodeId: String? = null,
        vaultAssets: List<VaultAssetSummary> = emptyList()
    ): ScriptApplyResult {
        if (commands.size > NativePythonBridge.MAX_SCRIPT_COMMANDS) {
            return ScriptApplyResult(
                ok = false,
                scene = scene,
                error = "Command limit exceeded (max ${NativePythonBridge.MAX_SCRIPT_COMMANDS} ops)."
            )
        }

        val nodes = scene.nodes.toMutableList()
        val keyframes = scene.timeline.keyframes.toMutableList()
        val clips = scene.timeline.clips.toMutableList()
        val cameraCuts = scene.timeline.cameraCuts.toMutableList()
        val commandLogs = mutableListOf<String>()
        var totalFrames = scene.timeline.totalFrames
        var fps = scene.timeline.fps
        var backdropPreset = scene.backdropPreset
        var skyConfig = scene.skyConfig
        var audioTrack = scene.audioTrack
        val hiddenLayers = scene.hiddenLayers.toMutableSet()
        val renderDisabledLayers = scene.renderDisabledLayers.toMutableSet()
        var proportionalEdit = scene.proportionalEdit
        var aspectRatioPreset = scene.aspectRatioPreset
        var realismPass = scene.realismPass
        var directorCameraPip: Boolean? = null
        var directorPipCorner: CameraPipCorner? = null
        var directorShowSafeFrame: Boolean? = null
        var directorShowCutTrack: Boolean? = null
        var sceneLodDistance = scene.sceneLodDistance
        var sceneFarCullDistance = scene.sceneFarCullDistance
        var autoDefaultKeyLightId: String? = null
        val starterStudioLightIds = nodes
            .filter { n ->
                val light = n.light
                n.nodeType == NodeType.LIGHT && light != null && light.lightType == LightType.POINT && (
                    (n.name == "Key Light" && kotlin.math.abs(light.intensity - 1.52f) < 0.02f) ||
                    (n.name == "Fill Light" && kotlin.math.abs(light.intensity - 0.36f) < 0.02f)
                )
            }
            .map { it.id }
            .toMutableSet()
        var onionSkin = scene.onionSkin
        val vfxEmitters = scene.vfxEmitters.toMutableList()
        val impactFramesList = scene.impactFrames.toMutableList()
        var activeLayer = "Default"
        var createdNodes = 0

        fun findNodeIndex(nameOrId: String): Int {
            val trimmed = nameOrId.trim()
            if (trimmed.isEmpty()) return -1
            val exact = nodes.indexOfLast { it.name == trimmed || it.id == trimmed }
            if (exact >= 0) return exact
            return nodes.indexOfLast { it.name.equals(trimmed, ignoreCase = true) }
        }

        fun findCameraIndex(camName: String): Int {
            val trimmed = camName.trim()
            if (trimmed.isNotEmpty()) {
                val exact = nodes.indexOfLast {
                    it.nodeType == NodeType.CAMERA && (it.name == trimmed || it.id == trimmed)
                }
                if (exact >= 0) return exact
                val ci = nodes.indexOfLast {
                    it.nodeType == NodeType.CAMERA && it.name.equals(trimmed, ignoreCase = true)
                }
                if (ci >= 0) return ci
            }
            return nodes.indexOfFirst { it.nodeType == NodeType.CAMERA && it.camera?.isActive == true }
                .takeIf { it >= 0 }
                ?: nodes.indexOfFirst { it.nodeType == NodeType.CAMERA }
        }

        fun uniqueName(base: String): String {
            val clean = base.trim().ifBlank { "ScriptObject" }
            if (nodes.none { it.name == clean }) return clean
            var suffix = 2
            while (nodes.any { it.name == "${clean}_$suffix" }) suffix++
            return "${clean}_$suffix"
        }

        fun upsertVec3Keyframe(
            nodeId: String,
            frame: Int,
            property: KeyframeProperty,
            value: Vec3,
            interp: InterpolationType,
            boneId: String? = null
        ) {
            val safeFrame = frame.coerceIn(0, 18_000)
            if (safeFrame > totalFrames) totalFrames = safeFrame
            keyframes.removeAll {
                it.targetNodeId == nodeId &&
                    it.targetBoneId == boneId &&
                    it.frame == safeFrame &&
                    it.property == property
            }
            keyframes.add(
                Keyframe(
                    targetNodeId = nodeId,
                    targetBoneId = boneId,
                    frame = safeFrame,
                    property = property,
                    vec3Value = value,
                    interpolation = interp
                )
            )
        }

        fun upsertPositionKeyframe(nodeId: String, frame: Int, pos: Vec3, interp: InterpolationType) {
            upsertVec3Keyframe(nodeId, frame, KeyframeProperty.POSITION, pos, interp)
        }

        fun wouldCreateCycle(childId: String, proposedParentId: String): Boolean {
            var cur: String? = proposedParentId
            var guard = 0
            while (cur != null && guard < 128) {
                if (cur == childId) return true
                cur = nodes.firstOrNull { it.id == cur }?.parentId
                guard++
            }
            return false
        }

        val checkpoints = LinkedHashMap<String, SceneDocument>()
        checkpoints["__initial__"] = scene

        return try {
            for (cmd in commands) {
                val j = cmd.json
                val prevNodeCount = nodes.size
                when (cmd.op) {
                    "audit_scene" -> {
                        val directive = j.optString("directive", "").trim()
                        if (directive.isNotEmpty()) {
                            val failResult = handleAuditSceneDirective(
                                directive = directive,
                                groundTol = j.optDouble("ground_tol", 0.05).toFloat().coerceAtLeast(0f),
                                baseScene = scene,
                                checkpoints = checkpoints,
                                nodes = nodes,
                                keyframes = keyframes,
                                clips = clips,
                                cameraCuts = cameraCuts,
                                hiddenLayers = hiddenLayers,
                                renderDisabledLayers = renderDisabledLayers,
                                vfxEmitters = vfxEmitters,
                                impactFramesList = impactFramesList,
                                getScalarState = {
                                    DirectiveScalarState(
                                        fps, totalFrames, backdropPreset, skyConfig, audioTrack,
                                        proportionalEdit, aspectRatioPreset, realismPass,
                                        sceneLodDistance, sceneFarCullDistance, onionSkin
                                    )
                                },
                                setScalarState = { st ->
                                    fps = st.fps
                                    totalFrames = st.totalFrames
                                    backdropPreset = st.backdropPreset
                                    skyConfig = st.skyConfig
                                    audioTrack = st.audioTrack
                                    proportionalEdit = st.proportionalEdit
                                    aspectRatioPreset = st.aspectRatioPreset
                                    realismPass = st.realismPass
                                    sceneLodDistance = st.sceneLodDistance
                                    sceneFarCullDistance = st.sceneFarCullDistance
                                    onionSkin = st.onionSkin
                                },
                                findNodeIndex = ::findNodeIndex,
                                commandLogs = commandLogs
                            )
                            if (failResult != null) return failResult
                        } else {
                            handlePhase2AutomationCommand(
                                op = cmd.op,
                                j = j,
                                nodes = nodes,
                                keyframes = keyframes,
                                cameraCuts = cameraCuts,
                                onUpdateTotalFrames = { nextTotal -> totalFrames = max(totalFrames, nextTotal) },
                                onNodeCreated = { createdNodes++ },
                                findNodeIndex = ::findNodeIndex,
                                uniqueName = ::uniqueName,
                                upsertVec3Keyframe = ::upsertVec3Keyframe,
                                commandLogs = commandLogs
                            )
                        }
                    }
                    "add_primitive" -> {
                        val kind = parsePrimitiveKind(j.optString("kind", "cube"))
                        val rawName = j.optString("name", "")
                        val nodeName = if (rawName.isBlank()) uniqueName(kind.label) else rawName.trim()
                        val color = parseColorHex(j.optString("color", "#38BDF8"))
                        val mesh = PrimitiveMeshFactory.createPrimitive(kind)
                        val node = SceneNode(
                            name = nodeName,
                            nodeType = NodeType.MESH,
                            primitiveKind = kind,
                            transform = Transform3D(
                                position = Vec3(j.optFloat("x", 0f), j.optFloat("y", 0f), j.optFloat("z", 0f)),
                                rotation = Vec3(j.optFloat("rx", 0f), j.optFloat("ry", 0f), j.optFloat("rz", 0f)),
                                scale = Vec3(
                                    j.optFloat("sx", 1f).coerceIn(0.01f, 200f),
                                    j.optFloat("sy", 1f).coerceIn(0.01f, 200f),
                                    j.optFloat("sz", 1f).coerceIn(0.01f, 200f)
                                )
                            ),
                            mesh = mesh,
                            material = MaterialData(name = "$nodeName Mat", baseColor = color)
                        )
                        nodes.add(node)
                        createdNodes++
                    }

                    "add_camera" -> {
                        val rawName = j.optString("name", "Script Cam")
                        val camName = rawName.trim().ifBlank { uniqueName("Camera") }
                        val fov = j.optFloat("fov", 45f).coerceIn(15f, 120f)
                        val makeActive = j.optBoolean("make_active", true)
                        if (makeActive) {
                            for (k in nodes.indices) {
                                val existingCam = nodes[k].camera
                                if (nodes[k].nodeType == NodeType.CAMERA && existingCam != null && existingCam.isActive) {
                                    nodes[k] = nodes[k].copy(camera = existingCam.copy(isActive = false))
                                }
                            }
                        }
                        val camNode = SceneNode(
                            name = camName,
                            nodeType = NodeType.CAMERA,
                            primitiveKind = PrimitiveKind.CUSTOM,
                            transform = Transform3D(
                                position = Vec3(j.optFloat("x", 0f), j.optFloat("y", 2f), j.optFloat("z", 6f))
                            ),
                            camera = CameraData(fov = fov, isActive = makeActive)
                        )
                        nodes.add(camNode)
                        createdNodes++
                    }

                    "create_mesh" -> {
                        val name = j.optString("name", "CustomMesh").trim().ifBlank { uniqueName("CustomMesh") }
                        val color = parseColorHex(j.optString("color", "#38BDF8"))
                        val vertsJson = j.optJSONArray("vertices")
                            ?: throw IllegalArgumentException("create_mesh requires a 'vertices' array.")
                        val facesJson = j.optJSONArray("faces")
                            ?: throw IllegalArgumentException("create_mesh requires a 'faces' array.")

                        val verts = ArrayList<Vec3>(vertsJson.length())
                        for (i in 0 until vertsJson.length()) {
                            val v = vertsJson.optJSONArray(i)
                                ?: throw IllegalArgumentException("Vertex $i must be [x, y, z].")
                            if (v.length() < 3) throw IllegalArgumentException("Vertex $i needs 3 coordinates.")
                            verts.add(
                                Vec3(
                                    safeFinite(v.optDouble(0, 0.0)),
                                    safeFinite(v.optDouble(1, 0.0)),
                                    safeFinite(v.optDouble(2, 0.0))
                                )
                            )
                        }

                        val faces = ArrayList<IntArray>(facesJson.length())
                        for (i in 0 until facesJson.length()) {
                            val f = facesJson.optJSONArray(i)
                                ?: throw IllegalArgumentException("Face $i must be an index array.")
                            if (f.length() < 3) throw IllegalArgumentException("Face $i needs at least 3 indices.")
                            val poly = IntArray(f.length()) { k -> f.optInt(k, -1) }
                            faces.add(poly)
                        }

                        val mesh = buildCustomMesh(verts, faces)
                        nodes.add(
                            SceneNode(
                                name = name,
                                nodeType = NodeType.MESH,
                                primitiveKind = PrimitiveKind.CUSTOM,
                                mesh = mesh,
                                material = MaterialData(
                                    name = "$name Mat",
                                    baseColor = color,
                                    cullMode = CullMode.NONE
                                )
                            )
                        )
                        createdNodes++
                    }

                    "add_terrain" -> {
                        val name = j.optString("name", "Terrain").trim().ifBlank { uniqueName("Terrain") }
                        val size = j.optFloat("size", 16f).coerceIn(2f, 120f)
                        val height = j.optFloat("height", 3.5f).coerceIn(0.05f, 40f)
                        val seed = j.optInt("seed", 42)
                        val resolution = j.optInt("resolution", 24).coerceIn(MIN_TERRAIN_RES, MAX_TERRAIN_RES)
                        val color = parseColorHex(j.optString("color", "#4D7C52"))

                        val terrainMesh = generateProceduralTerrainMesh(
                            size = size,
                            height = height,
                            seed = seed,
                            resolution = resolution,
                            baseColorHex = color
                        )
                        nodes.add(
                            SceneNode(
                                name = name,
                                nodeType = NodeType.MESH,
                                primitiveKind = PrimitiveKind.CUSTOM,
                                mesh = terrainMesh,
                                material = MaterialData(
                                    name = "$name Terrain",
                                    baseColor = color,
                                    roughness = 0.82f,
                                    metallic = 0.02f,
                                    cullMode = CullMode.NONE
                                )
                            )
                        )
                        createdNodes++
                    }

                    "array_linear" -> {
                        val kind = parsePrimitiveKind(j.optString("kind", "cube"))
                        val prefix = j.optString("prefix", "Item").trim().ifBlank { "Item" }
                        val count = j.optInt("count", 5).coerceIn(1, MAX_ARRAY_COUNT)
                        val startX = j.optFloat("startX", 0f)
                        val startY = j.optFloat("startY", 0.5f)
                        val startZ = j.optFloat("startZ", 0f)
                        val stepX = j.optFloat("stepX", 1.5f)
                        val stepY = j.optFloat("stepY", 0f)
                        val stepZ = j.optFloat("stepZ", 0f)
                        val rotStepY = j.optFloat("rotStepY", 0f)
                        val sx = j.optFloat("sx", 1f).coerceIn(0.01f, 100f)
                        val sy = j.optFloat("sy", 1f).coerceIn(0.01f, 100f)
                        val sz = j.optFloat("sz", 1f).coerceIn(0.01f, 100f)
                        val color = parseColorHex(j.optString("color", "#38BDF8"))

                        // Share one MeshData across all array nodes for GPU instancing batching
                        val sharedMesh = PrimitiveMeshFactory.createPrimitive(kind)
                        val sharedMat = MaterialData(name = "$prefix Mat", baseColor = color)
                        for (i in 0 until count) {
                            nodes.add(
                                SceneNode(
                                    name = "${prefix}_${i + 1}",
                                    nodeType = NodeType.MESH,
                                    primitiveKind = kind,
                                    transform = Transform3D(
                                        position = Vec3(startX + i * stepX, startY + i * stepY, startZ + i * stepZ),
                                        rotation = Vec3(0f, i * rotStepY, 0f),
                                        scale = Vec3(sx, sy, sz)
                                    ),
                                    mesh = sharedMesh,
                                    material = sharedMat
                                )
                            )
                            createdNodes++
                        }
                    }

                    "array_radial" -> {
                        val kind = parsePrimitiveKind(j.optString("kind", "cylinder"))
                        val prefix = j.optString("prefix", "Pillar").trim().ifBlank { "Pillar" }
                        val count = j.optInt("count", 8).coerceIn(1, MAX_ARRAY_COUNT)
                        val radius = j.optFloat("radius", 5f).coerceIn(0.1f, 100f)
                        val centerX = j.optFloat("centerX", 0f)
                        val centerY = j.optFloat("centerY", 0f)
                        val centerZ = j.optFloat("centerZ", 0f)
                        val sx = j.optFloat("sx", 0.5f).coerceIn(0.01f, 100f)
                        val sy = j.optFloat("sy", 2.5f).coerceIn(0.01f, 100f)
                        val sz = j.optFloat("sz", 0.5f).coerceIn(0.01f, 100f)
                        val color = parseColorHex(j.optString("color", "#D4AF37"))

                        val sharedMesh = PrimitiveMeshFactory.createPrimitive(kind)
                        val sharedMat = MaterialData(name = "$prefix Mat", baseColor = color)
                        for (i in 0 until count) {
                            val angle = (2.0 * PI * i) / count.toDouble()
                            val px = centerX + (cos(angle) * radius).toFloat()
                            val pz = centerZ + (sin(angle) * radius).toFloat()
                            val rotY = (-angle * 180.0 / PI).toFloat()
                            nodes.add(
                                SceneNode(
                                    name = "${prefix}_${i + 1}",
                                    nodeType = NodeType.MESH,
                                    primitiveKind = kind,
                                    transform = Transform3D(
                                        position = Vec3(px, centerY, pz),
                                        rotation = Vec3(0f, rotY, 0f),
                                        scale = Vec3(sx, sy, sz)
                                    ),
                                    mesh = sharedMesh,
                                    material = sharedMat
                                )
                            )
                            createdNodes++
                        }
                    }

                    "scatter" -> {
                        val kind = parsePrimitiveKind(j.optString("kind", "cone"))
                        val prefix = j.optString("prefix", "Prop").trim().ifBlank { "Prop" }
                        val count = j.optInt("count", 20).coerceIn(1, MAX_SCATTER_COUNT)
                        val radius = j.optFloat("radius", 10f).coerceIn(0.2f, 120f)
                        val seed = j.optInt("seed", 7)
                        val minScale = j.optFloat("minScale", 0.7f).coerceIn(0.05f, 50f)
                        val maxScale = j.optFloat("maxScale", 1.6f).coerceIn(minScale, 50f)
                        val color = parseColorHex(j.optString("color", "#2E7D32"))

                        val sharedMesh = PrimitiveMeshFactory.createPrimitive(kind)
                        val sharedMat = MaterialData(name = "$prefix Mat", baseColor = color)
                        val rng = DeterministicRng(seed.toLong())

                        for (i in 0 until count) {
                            val dist = sqrt(rng.nextFloat()) * radius
                            val theta = rng.nextFloat() * (2f * PI.toFloat())
                            val px = cos(theta) * dist
                            val pz = sin(theta) * dist
                            val sc = minScale + rng.nextFloat() * (maxScale - minScale)
                            val yaw = rng.nextFloat() * 360f
                            val yOffset = sc * 0.55f
                            nodes.add(
                                SceneNode(
                                    name = "${prefix}_${i + 1}",
                                    nodeType = NodeType.MESH,
                                    primitiveKind = kind,
                                    transform = Transform3D(
                                        position = Vec3(px, yOffset, pz),
                                        rotation = Vec3(0f, yaw, 0f),
                                        scale = Vec3(sc, sc, sc)
                                    ),
                                    mesh = sharedMesh,
                                    material = sharedMat
                                )
                            )
                            createdNodes++
                        }
                    }

                    "move" -> {
                        val idx = findNodeIndex(j.optString("name", ""))
                        if (idx >= 0) {
                            val n = nodes[idx]
                            nodes[idx] = n.copy(
                                transform = n.transform.copy(
                                    position = Vec3(j.optFloat("x", 0f), j.optFloat("y", 0f), j.optFloat("z", 0f))
                                )
                            )
                        }
                    }

                    "rotate" -> {
                        val idx = findNodeIndex(j.optString("name", ""))
                        if (idx >= 0) {
                            val n = nodes[idx]
                            nodes[idx] = n.copy(
                                transform = n.transform.copy(
                                    rotation = Vec3(j.optFloat("rx", 0f), j.optFloat("ry", 0f), j.optFloat("rz", 0f))
                                )
                            )
                        }
                    }

                    "scale" -> {
                        val idx = findNodeIndex(j.optString("name", ""))
                        if (idx >= 0) {
                            val n = nodes[idx]
                            nodes[idx] = n.copy(
                                transform = n.transform.copy(
                                    scale = Vec3(
                                        j.optFloat("sx", 1f).coerceIn(0.01f, 200f),
                                        j.optFloat("sy", 1f).coerceIn(0.01f, 200f),
                                        j.optFloat("sz", 1f).coerceIn(0.01f, 200f)
                                    )
                                )
                            )
                        }
                    }

                    "delete" -> {
                        val idx = findNodeIndex(j.optString("name", ""))
                        if (idx >= 0) {
                            val removedId = nodes.removeAt(idx).id
                            keyframes.removeAll { it.targetNodeId == removedId }
                            clips.removeAll { it.targetNodeId == removedId }
                            cameraCuts.removeAll { it.cameraNodeId == removedId }
                            for (k in nodes.indices) {
                                if (nodes[k].parentId == removedId) {
                                    nodes[k] = nodes[k].copy(parentId = null, parentBoneId = null)
                                }
                            }
                        }
                    }

                    "set_material" -> {
                        val idx = findNodeIndex(j.optString("name", ""))
                        if (idx >= 0) {
                            val n = nodes[idx]
                            val color = parseColorHex(j.optString("color", "#38BDF8"))
                            val metallicRaw = if (j.has("metallic")) j.optFloat("metallic", n.material.metallic) else j.optFloat("metalness", n.material.metallic)
                            val metallic = metallicRaw.coerceIn(0f, 1f)
                            val roughness = j.optFloat("roughness", n.material.roughness).coerceIn(0.04f, 1f)
                            val emAlias = maxOf(
                                j.optFloat("emission", n.material.emissionStrength),
                                j.optFloat("emissive", 0f)
                            ).coerceIn(0f, 3f)
                            nodes[idx] = n.copy(
                                material = n.material.copy(
                                    baseColor = color,
                                    metallic = metallic,
                                    roughness = roughness,
                                    emissionStrength = emAlias
                                )
                            )
                        }
                    }

                    "set_physics" -> {
                        val idx = findNodeIndex(j.optString("name", ""))
                        if (idx >= 0) {
                            val n = nodes[idx]
                            val dynamic = j.optBoolean("dynamic", true)
                            val mass = j.optFloat("mass", 1f).coerceIn(0.05f, 500f)
                            val bounciness = j.optFloat("bounciness", 0.45f).coerceIn(0f, 1f)
                            nodes[idx] = n.copy(
                                physics = (n.physics ?: PhysicsBodyData()).copy(
                                    enabled = true,
                                    bodyType = if (dynamic) PhysicsBodyType.DYNAMIC else PhysicsBodyType.STATIC,
                                    mass = mass,
                                    bounciness = bounciness
                                )
                            )
                        }
                    }

                    "add_cloth" -> {
                        val preset = parseClothPreset(j.optString("preset", "flag"))
                        val name = j.optString("name", preset.label).trim().ifBlank { uniqueName(preset.label) }
                        val x = j.optFloat("x", 0f)
                        val y = j.optFloat("y", 2.5f)
                        val z = j.optFloat("z", 0f)
                        val wind = j.optFloat("wind", preset.defaultWind).coerceIn(0f, 25f)

                        val clothMesh = ClothPhysicsSolver.createClothMesh(
                            preset = preset,
                            width = preset.defaultWidth,
                            height = preset.defaultHeight
                        )
                        nodes.add(
                            SceneNode(
                                name = name,
                                nodeType = NodeType.MESH,
                                primitiveKind = PrimitiveKind.PLANE,
                                transform = Transform3D(position = Vec3(x, y, z)),
                                mesh = clothMesh,
                                material = MaterialData(
                                    name = "$name Cloth",
                                    baseColor = preset.defaultColorHex,
                                    roughness = 0.72f,
                                    metallic = 0.04f,
                                    cullMode = CullMode.NONE
                                ),
                                cloth = ClothSimConfig(
                                    preset = preset,
                                    windStrength = wind
                                )
                            )
                        )
                        createdNodes++
                    }

                    "keyframe" -> {
                        val idx = findNodeIndex(j.optString("name", ""))
                        if (idx >= 0) {
                            val nodeId = nodes[idx].id
                            val frame = j.optInt("frame", 0)
                            val pos = Vec3(j.optFloat("x", 0f), j.optFloat("y", 0f), j.optFloat("z", 0f))
                            upsertPositionKeyframe(nodeId, frame, pos, InterpolationType.EASE_IN_OUT)
                        }
                    }

                    "animate_orbit" -> {
                        val idx = findNodeIndex(j.optString("name", ""))
                        if (idx >= 0) {
                            val nodeId = nodes[idx].id
                            val cx = j.optFloat("centerX", 0f)
                            val cy = j.optFloat("centerY", 1.5f)
                            val cz = j.optFloat("centerZ", 0f)
                            val radius = j.optFloat("radius", 6f).coerceIn(0.1f, 200f)
                            val startFrame = j.optInt("startFrame", 0).coerceIn(0, 5990)
                            val endFrame = j.optInt("endFrame", 120).coerceIn(startFrame + 2, 18_000)
                            val loops = j.optFloat("loops", 1f).coerceIn(-10f, 10f)

                            val span = endFrame - startFrame
                            val desiredSegments = max(8, min(MAX_ORBIT_SAMPLES, (kotlin.math.abs(loops) * 24f).toInt().coerceAtLeast(12)))
                            val segments = min(span, desiredSegments).coerceAtLeast(4)

                            for (s in 0..segments) {
                                val t = s.toFloat() / segments.toFloat()
                                val frame = startFrame + kotlin.math.round(t * span).toInt()
                                val angle = (2.0 * PI * loops.toDouble() * t.toDouble())
                                val ox = cx + (cos(angle) * radius).toFloat()
                                val oz = cz + (sin(angle) * radius).toFloat()
                                upsertPositionKeyframe(nodeId, frame, Vec3(ox, cy, oz), InterpolationType.LINEAR)
                            }
                            // Sync rest position to start of orbit
                            nodes[idx] = nodes[idx].copy(
                                transform = nodes[idx].transform.copy(
                                    position = Vec3(cx + radius, cy, cz)
                                )
                            )
                        }
                    }

                    "camera_look_at" -> {
                        val camIdx = findCameraIndex(j.optString("camName", ""))
                        val targetIdx = findNodeIndex(j.optString("targetName", ""))
                        if (camIdx >= 0 && targetIdx >= 0) {
                            val camNode = nodes[camIdx]
                            val camData = camNode.camera ?: CameraData()
                            val follow = j.optBoolean("follow", false)
                            val heightOffset = j.optFloat("height_offset", camData.lookAtHeightOffset).coerceIn(0f, 2.5f)
                            nodes[camIdx] = camNode.copy(
                                camera = camData.copy(
                                    lookAtTargetNodeId = nodes[targetIdx].id,
                                    followTargetOffset = follow,
                                    lookAtHeightOffset = heightOffset
                                )
                            )
                        }
                    }

                    "camera_shake" -> {
                        val camIdx = findCameraIndex(j.optString("camName", ""))
                        if (camIdx >= 0) {
                            val camNode = nodes[camIdx]
                            val camData = camNode.camera ?: CameraData()
                            val preset = parseCameraShakePreset(j.optString("preset", "handheld"))
                            val intensity = j.optFloat("intensity", 0.5f).coerceIn(0f, 2f)
                            nodes[camIdx] = camNode.copy(
                                camera = camData.copy(
                                    shakePreset = preset,
                                    shakeIntensity = intensity
                                )
                            )
                        }
                    }

                    "camera_cut" -> {
                        val camIdx = findCameraIndex(j.optString("camName", ""))
                        if (camIdx >= 0) {
                            val camNode = nodes[camIdx]
                            val frame = j.optInt("frame", 0).coerceIn(0, 18_000)
                            val blend = j.optInt("blendFrames", 0).coerceIn(0, 120)
                            if (frame > totalFrames) totalFrames = frame
                            cameraCuts.removeAll { it.frame == frame }
                            cameraCuts.add(
                                CameraCutMarker(
                                    id = UUID.randomUUID().toString(),
                                    frame = frame,
                                    cameraNodeId = camNode.id,
                                    blendFrames = blend,
                                    label = camNode.name
                                )
                            )
                            cameraCuts.sortBy { it.frame }
                        }
                    }

                    // ---------- Blender-Style Modifiers (9) ----------

                    "mirror" -> {
                        val idx = findNodeIndex(j.optString("name", ""))
                        if (idx >= 0) {
                            val n = nodes[idx]
                            val mesh = n.mesh
                            if (mesh != null) {
                                val axis = parseModifierAxis(j.optString("axis", "X"))
                                nodes[idx] = n.copy(
                                    primitiveKind = PrimitiveKind.CUSTOM,
                                    mesh = MeshModifiersEngine.applyMirror(mesh, axis)
                                )
                            }
                        }
                    }

                    "subdivide" -> {
                        val idx = findNodeIndex(j.optString("name", ""))
                        if (idx >= 0) {
                            val n = nodes[idx]
                            val mesh = n.mesh
                            if (mesh != null) {
                                val iters = j.optInt("iterations", 1).coerceIn(1, 3)
                                val smooth = j.optFloat("smooth", 0.45f)
                                nodes[idx] = n.copy(
                                    primitiveKind = PrimitiveKind.CUSTOM,
                                    mesh = MeshModifiersEngine.applySubdivideSmooth(mesh, iters, smooth)
                                )
                            }
                        }
                    }

                    "deform" -> {
                        val idx = findNodeIndex(j.optString("name", ""))
                        if (idx >= 0) {
                            val n = nodes[idx]
                            val mesh = n.mesh
                            if (mesh != null) {
                                val mode = parseDeformMode(j.optString("mode", "twist"))
                                val factor = j.optFloat("factor", 1f)
                                val axis = parseModifierAxis(j.optString("axis", "Y"))
                                nodes[idx] = n.copy(
                                    primitiveKind = PrimitiveKind.CUSTOM,
                                    mesh = MeshModifiersEngine.applySimpleDeform(mesh, mode, factor, axis)
                                )
                            }
                        }
                    }

                    "solidify" -> {
                        val idx = findNodeIndex(j.optString("name", ""))
                        if (idx >= 0) {
                            val n = nodes[idx]
                            val mesh = n.mesh
                            if (mesh != null) {
                                val thick = j.optFloat("thickness", 0.12f)
                                nodes[idx] = n.copy(
                                    primitiveKind = PrimitiveKind.CUSTOM,
                                    mesh = MeshModifiersEngine.applySolidify(mesh, thick)
                                )
                            }
                        }
                    }

                    "decimate" -> {
                        val idx = findNodeIndex(j.optString("name", ""))
                        if (idx >= 0) {
                            val n = nodes[idx]
                            val mesh = n.mesh
                            if (mesh != null) {
                                val ratio = j.optFloat("ratio", 0.5f)
                                nodes[idx] = n.copy(
                                    primitiveKind = PrimitiveKind.CUSTOM,
                                    mesh = MeshModifiersEngine.applyDecimate(mesh, ratio)
                                )
                            }
                        }
                    }

                    "merge" -> {
                        val namesArr = j.optJSONArray("names")
                        val outName = j.optString("out_name", "MergedMesh").trim().ifBlank { uniqueName("MergedMesh") }
                        if (namesArr != null && namesArr.length() >= 2) {
                            val matchedIndices = LinkedHashSet<Int>()
                            for (k in 0 until namesArr.length()) {
                                val idx = findNodeIndex(namesArr.optString(k, ""))
                                if (idx >= 0) matchedIndices.add(idx)
                            }
                            if (matchedIndices.size >= 2) {
                                val targets = matchedIndices.map { nodes[it] }
                                val mergedMesh = MeshModifiersEngine.mergeMeshes(targets)
                                if (mergedMesh != null) {
                                    val firstMat = targets.first().material
                                    val removedIds = targets.map { it.id }.toSet()
                                    nodes.removeAll { it.id in removedIds }
                                    keyframes.removeAll { it.targetNodeId in removedIds }
                                    nodes.add(
                                        SceneNode(
                                            name = outName,
                                            nodeType = NodeType.MESH,
                                            primitiveKind = PrimitiveKind.CUSTOM,
                                            mesh = mergedMesh,
                                            material = firstMat.copy(name = "$outName Mat")
                                        )
                                    )
                                    createdNodes++
                                }
                            }
                        }
                    }

                    "bevel" -> {
                        val idx = findNodeIndex(j.optString("name", ""))
                        if (idx >= 0) {
                            val n = nodes[idx]
                            val mesh = n.mesh
                            if (mesh != null) {
                                val amount = j.optFloat("amount", 0.08f)
                                nodes[idx] = n.copy(
                                    primitiveKind = PrimitiveKind.CUSTOM,
                                    mesh = MeshModifiersEngine.applyBevel(mesh, amount)
                                )
                            }
                        }
                    }

                    "displace" -> {
                        val idx = findNodeIndex(j.optString("name", ""))
                        if (idx >= 0) {
                            val n = nodes[idx]
                            val mesh = n.mesh
                            if (mesh != null) {
                                val strength = j.optFloat("strength", 0.15f)
                                val freq = j.optFloat("freq", 2.5f)
                                val seed = j.optInt("seed", 42)
                                nodes[idx] = n.copy(
                                    primitiveKind = PrimitiveKind.CUSTOM,
                                    mesh = MeshModifiersEngine.applyNoiseDisplace(mesh, strength, freq, seed)
                                )
                            }
                        }
                    }

                    "auto_uv" -> {
                        val idx = findNodeIndex(j.optString("name", ""))
                        if (idx >= 0) {
                            val n = nodes[idx]
                            val mesh = n.mesh
                            if (mesh != null) {
                                val mode = parseUvProjectionMode(j.optString("mode", "box"))
                                nodes[idx] = n.copy(mesh = MeshModifiersEngine.applyAutoUv(mesh, mode))
                            }
                        }
                    }

                    // ---------- Geometry Nodes & Follow-Path Animation (7) ----------

                    "create_lathe" -> {
                        val name = j.optString("name", "Lathe").trim().ifBlank { uniqueName("Lathe") }
                        val segments = j.optInt("segments", 24)
                        val color = parseColorHex(j.optString("color", "#D97706"))
                        val ptsArr = j.optJSONArray("points")
                        val profile: List<Pair<Float, Float>> = if (ptsArr != null && ptsArr.length() >= 2) {
                            buildList(ptsArr.length()) {
                                for (k in 0 until ptsArr.length()) {
                                    val pair = ptsArr.optJSONArray(k) ?: continue
                                    if (pair.length() >= 2) {
                                        add(safeFinite(pair.optDouble(0, 0.0)) to safeFinite(pair.optDouble(1, 0.0)))
                                    }
                                }
                            }
                        } else {
                            parseLathePreset(j.optString("preset", "kalash")).profile
                        }
                        nodes.add(
                            ProceduralGeometryNodes.createLathe(
                                name = name,
                                profilePoints = profile,
                                segments = segments,
                                colorHex = color
                            )
                        )
                        createdNodes++
                    }

                    "create_tube" -> {
                        val name = j.optString("name", "Tube").trim().ifBlank { uniqueName("Tube") }
                        val radius = j.optFloat("radius", 0.12f)
                        val color = parseColorHex(j.optString("color", "#38BDF8"))
                        val radialSegs = j.optInt("radial_segments", 12)
                        val steps = j.optInt("steps", 24)
                        val pts = parseVec3Array(j.optJSONArray("points"))
                        if (pts.size < 2) throw IllegalArgumentException("create_tube requires at least 2 points.")
                        nodes.add(
                            ProceduralGeometryNodes.createTubeAlongCurve(
                                name = name,
                                controlPoints = pts,
                                radius = radius,
                                radialSegments = radialSegs,
                                pathSteps = steps,
                                colorHex = color
                            )
                        )
                        createdNodes++
                    }

                    "add_tree" -> {
                        val name = j.optString("name", "Tree").trim().ifBlank { uniqueName("Tree") }
                        val style = parseTreeStyle(j.optString("style", "mango"))
                        val pos = Vec3(j.optFloat("x", 0f), j.optFloat("y", 0f), j.optFloat("z", 0f))
                        val seed = j.optInt("seed", 7)
                        val height = j.optFloat("height", 3.2f)
                        nodes.add(
                            ProceduralGeometryNodes.createProceduralTree(
                                name = name,
                                style = style,
                                seed = seed,
                                height = height,
                                position = pos
                            )
                        )
                        createdNodes++
                    }

                    "add_cloud" -> {
                        val name = j.optString("name", "Cloud").trim().ifBlank { uniqueName("Cloud") }
                        val pos = Vec3(j.optFloat("x", 0f), j.optFloat("y", 3.5f), j.optFloat("z", 0f))
                        val radius = j.optFloat("radius", 1.2f)
                        val seed = j.optInt("seed", 11)
                        nodes.add(
                            ProceduralGeometryNodes.createOrganicBlob(
                                name = name,
                                kind = OrganicKind.CLOUD,
                                seed = seed,
                                radius = radius,
                                position = pos
                            )
                        )
                        createdNodes++
                    }

                    "add_rock" -> {
                        val name = j.optString("name", "Rock").trim().ifBlank { uniqueName("Rock") }
                        val pos = Vec3(j.optFloat("x", 0f), j.optFloat("y", 0f), j.optFloat("z", 0f))
                        val radius = j.optFloat("radius", 1.0f)
                        val seed = j.optInt("seed", 11)
                        nodes.add(
                            ProceduralGeometryNodes.createOrganicBlob(
                                name = name,
                                kind = OrganicKind.ROCK,
                                seed = seed,
                                radius = radius,
                                position = pos
                            )
                        )
                        createdNodes++
                    }

                    "emit_particles" -> {
                        val preset = parseParticlePreset(j.optString("preset", "flower_petals"))
                        val count = j.optInt("count", 24)
                        val radius = j.optFloat("radius", 4.0f)
                        val startFrame = j.optInt("start_frame", 0)
                        val endFrame = j.optInt("end_frame", 90)
                        val seed = j.optInt("seed", 13)
                        if (endFrame > totalFrames) totalFrames = endFrame.coerceAtMost(18_000)
                        val baked = ProceduralGeometryNodes.createParticleEffectNodes(
                            preset = preset,
                            count = count,
                            areaRadius = radius,
                            startFrame = startFrame,
                            endFrame = endFrame,
                            seed = seed
                        )
                        nodes.addAll(baked.nodes)
                        keyframes.addAll(baked.keyframes)
                        createdNodes += baked.nodes.size
                    }

                    "animate_along_path" -> {
                        val idx = findNodeIndex(j.optString("name", ""))
                        val pts = parseVec3Array(j.optJSONArray("points"))
                        if (idx >= 0 && pts.size >= 2) {
                            val nodeId = nodes[idx].id
                            val startFrame = j.optInt("start_frame", 0).coerceIn(0, 5990)
                            val endFrame = j.optInt("end_frame", 90).coerceIn(startFrame + 2, 18_000)
                            val autoOrient = j.optBoolean("auto_orient", true)
                            if (endFrame > totalFrames) totalFrames = endFrame
                            val generated = ProceduralGeometryNodes.generateFollowPathKeyframes(
                                nodeId = nodeId,
                                pathPoints = pts,
                                startFrame = startFrame,
                                endFrame = endFrame,
                                autoOrient = autoOrient
                            )
                            keyframes.removeAll { kf ->
                                kf.targetNodeId == nodeId &&
                                    kf.targetBoneId == null &&
                                    kf.frame in startFrame..endFrame &&
                                    (kf.property == KeyframeProperty.POSITION || (autoOrient && kf.property == KeyframeProperty.ROTATION))
                            }
                            keyframes.addAll(generated)
                            nodes[idx] = nodes[idx].copy(
                                transform = nodes[idx].transform.copy(position = pts.first())
                            )
                        }
                    }

                    // ---------- A-to-Z Full Director API (18 new ops) ----------

                    "clear_scene" -> {
                        nodes.clear()
                        starterStudioLightIds.clear()
                        keyframes.clear()
                        clips.clear()
                        cameraCuts.clear()
                        impactFramesList.clear()
                        skyConfig = SkyEnvironmentConfig()
                        backdropPreset = skyConfig.preset.backdrop
                        nodes.add(
                            SceneNode(
                                name = "Main Camera",
                                nodeType = NodeType.CAMERA,
                                transform = Transform3D(position = Vec3(0f, 2.2f, 6.8f)),
                                camera = CameraData(fov = 45f, isActive = true)
                            )
                        )
                        val defaultKeyLight = SceneNode(
                            name = "Key Light",
                            nodeType = NodeType.LIGHT,
                            transform = Transform3D(position = Vec3(5f, 8f, 5f)),
                            light = LightData(
                                lightType = LightType.DIRECTIONAL,
                                color = 0xFFFFF8E7,
                                intensity = 1.6f
                            )
                        )
                        autoDefaultKeyLightId = defaultKeyLight.id
                        nodes.add(defaultKeyLight)
                    }

                    "set_timeline" -> {
                        totalFrames = j.optInt("total_frames", 180).coerceIn(30, 18_000)
                        fps = j.optInt("fps", 30).coerceIn(15, 60)
                    }

                    "set_timeline_duration" -> {
                        val seconds = j.optDouble("seconds", 30.0).toFloat().coerceIn(1f, 300f)
                        fps = j.optInt("fps", fps).coerceIn(15, 60)
                        totalFrames = kotlin.math.round(seconds * fps).toInt().coerceIn(30, 18_000)
                        commandLogs.add("TIMELINE_DURATION: ${seconds}s @ ${fps}fps ($totalFrames frames)")
                    }

                    "set_sky" -> {
                        val preset = parseSkyPreset(j.optString("preset", "VILLAGE_SUNSET"))
                        skyConfig = SkyEnvironmentManager.presetConfig(preset).copy(greenScreenEnabled = false)
                        backdropPreset = preset.backdrop
                    }

                    "set_green_screen" -> {
                        val enabled = j.optBoolean("enabled", true)
                        skyConfig = skyConfig.copy(greenScreenEnabled = enabled)
                    }

                    "add_light" -> {
                        autoDefaultKeyLightId?.let { autoId ->
                            nodes.removeAll { it.id == autoId }
                            autoDefaultKeyLightId = null
                        }
                        val kind = parseLightType(j.optString("kind", "POINT"))
                        if (kind == LightType.DIRECTIONAL && starterStudioLightIds.isNotEmpty()) {
                            nodes.removeAll { it.id in starterStudioLightIds }
                            starterStudioLightIds.clear()
                        }
                        val name = j.optString("name", "Key_Light").trim().ifBlank { uniqueName("Light") }
                        val color = parseColorHex(j.optString("color", "#FFF8E7"))
                        val intensity = j.optFloat("intensity", 1.6f).coerceIn(0.05f, 12f)
                        nodes.add(
                            SceneNode(
                                name = name,
                                nodeType = NodeType.LIGHT,
                                transform = Transform3D(
                                    position = Vec3(j.optFloat("x", 4f), j.optFloat("y", 6f), j.optFloat("z", 4f))
                                ),
                                light = LightData(
                                    lightType = kind,
                                    color = color,
                                    intensity = intensity
                                )
                            )
                        )
                        createdNodes++
                    }

                    "add_text3d" -> {
                        val text = j.optString("text", "TITLE").trim().ifBlank { "TITLE" }
                        val name = j.optString("name", "Title_3D").trim().ifBlank { uniqueName("Title_3D") }
                        val color = parseColorHex(j.optString("color", "#F59E0B"))
                        val scale = j.optFloat("scale", 1f).coerceIn(0.05f, 50f)
                        val textData = Text3DData(text = text)
                        val mesh = Text3DMeshFactory.buildTextMesh(textData)
                        nodes.add(
                            SceneNode(
                                name = name,
                                nodeType = NodeType.TEXT_3D,
                                primitiveKind = PrimitiveKind.CUSTOM,
                                transform = Transform3D(
                                    position = Vec3(j.optFloat("x", 0f), j.optFloat("y", 3.2f), j.optFloat("z", 0f)),
                                    scale = Vec3(scale, scale, scale)
                                ),
                                mesh = mesh,
                                material = MaterialData(
                                    name = "$name Mat",
                                    baseColor = color,
                                    roughness = 0.35f,
                                    metallic = 0.25f
                                ),
                                textData = textData
                            )
                        )
                        createdNodes++
                    }

                    "add_character" -> {
                        val name = j.optString("name", "Aarav").trim().ifBlank { uniqueName("Character") }
                        val style = j.optString("style", "desi_hero")
                        val spec = buildCharacterSpec(name, style)
                        val built = CharacterMeshBuilder.buildRiggedCharacterNode(spec)
                        val pos = Vec3(j.optFloat("x", 0f), j.optFloat("y", 0f), j.optFloat("z", 0f))
                        val rotY = j.optFloat("rot_y", 0f)
                        nodes.add(
                            built.copy(
                                name = name,
                                transform = built.transform.copy(
                                    position = pos,
                                    rotation = Vec3(0f, rotY, 0f)
                                )
                            )
                        )
                        createdNodes++
                    }

                    "apply_preset" -> {
                        val idx = findNodeIndex(j.optString("name", ""))
                        if (idx >= 0) {
                            val nodeId = nodes[idx].id
                            val rawPreset = j.optString("preset_id", "fb_walk").trim()
                            val resolved = resolveAnimationPreset(rawPreset)
                            val startFrame = j.optInt("start_frame", 0).coerceIn(0, 18_000)
                            val duration = j.optInt("duration", resolved.defaultDuration).coerceIn(6, 3000)
                            val loop = j.optBoolean("loop", true)
                            if (startFrame + duration > totalFrames) {
                                totalFrames = (startFrame + duration).coerceAtMost(18_000)
                            }
                            clips.add(
                                AnimationClipTrack(
                                    targetNodeId = nodeId,
                                    clipName = resolved.label,
                                    presetId = resolved.encodedPresetId,
                                    startFrame = startFrame,
                                    durationFrames = duration,
                                    loop = loop
                                )
                            )
                        }
                    }

                    "pose_bone" -> {
                        val nodeKey = j.optString("name", "").ifBlank { j.optString("node_name", "") }
                        val idx = findNodeIndex(nodeKey)
                        if (idx >= 0) {
                            val node = nodes[idx]
                            val skel = node.skeleton
                            if (skel != null && skel.bones.isNotEmpty()) {
                                val rawBone = j.optString("bone", "").ifBlank { j.optString("bone_name", "head") }
                                val boneId = skel.findBone(rawBone)?.id ?: normalizeBoneId(rawBone, skel)
                                val frame = j.optInt("frame", 0).coerceIn(0, 18_000)
                                val rot = Vec3(j.optFloat("rx", 0f), j.optFloat("ry", 0f), j.optFloat("rz", 0f))
                                upsertVec3Keyframe(
                                    nodeId = node.id,
                                    frame = frame,
                                    property = KeyframeProperty.BONE_ROTATION,
                                    value = rot,
                                    interp = InterpolationType.EASE_IN_OUT,
                                    boneId = boneId
                                )
                                if (frame == 0) {
                                    nodes[idx] = node.copy(
                                        skeleton = skel.copy(
                                            bones = skel.bones.map { b ->
                                                if (b.id == boneId) b.copy(poseRotation = rot) else b
                                            }
                                        )
                                    )
                                }
                            }
                        }
                    }

                    "set_expression" -> {
                        val idx = findNodeIndex(j.optString("name", ""))
                        if (idx >= 0) {
                            val nodeId = nodes[idx].id
                            val mood = j.optString("mood", "HAPPY").trim()
                            val startFrame = j.optInt("start_frame", 0).coerceIn(0, 18_000)
                            val duration = j.optInt("duration", 90).coerceIn(6, 3000)
                            if (startFrame + duration > totalFrames) {
                                totalFrames = (startFrame + duration).coerceAtMost(18_000)
                            }
                            val sel = resolveExpressionSelection(mood)
                            clips.add(
                                AnimationClipTrack(
                                    targetNodeId = nodeId,
                                    clipName = "Mood: ${mood.uppercase().ifBlank { "HAPPY" }}",
                                    presetId = ModularActionEngine.encodeSelection(sel),
                                    startFrame = startFrame,
                                    durationFrames = duration,
                                    loop = true,
                                    colorHex = 0xFFEC4899
                                )
                            )
                            val mappedPreset = FacialExpressionPreset.fromString(mood)
                            nodes[idx] = nodes[idx].copy(
                                facialExpression = FacialExpressionConfig(
                                    preset = mappedPreset,
                                    weight = 1.0f,
                                    autoBlink = true
                                )
                            )
                        }
                    }

                    "set_speaker" -> {
                        val raw = j.optString("name", "").trim()
                        val targetId = if (
                            raw.isEmpty() ||
                            raw.equals("ALL", ignoreCase = true) ||
                            raw.equals("None", ignoreCase = true)
                        ) {
                            null
                        } else {
                            val idx = findNodeIndex(raw)
                            if (idx >= 0) nodes[idx].id else null
                        }
                        val baseAudio = audioTrack ?: AudioTrackData(
                            displayName = "Voiceover Track",
                            driveAutoLipSync = true
                        )
                        audioTrack = baseAudio.copy(
                            driveAutoLipSync = true,
                            lipSyncTargetNodeId = targetId
                        )
                    }

                    "set_camera_fov" -> {
                        val camIdx = findCameraIndex(j.optString("name", ""))
                        if (camIdx >= 0) {
                            val camNode = nodes[camIdx]
                            val camData = camNode.camera ?: CameraData()
                            val fov = j.optFloat("fov", 45f).coerceIn(15f, 120f)
                            val frame = j.optInt("frame", -1)
                            if (frame <= 0) {
                                nodes[camIdx] = camNode.copy(camera = camData.copy(fov = fov))
                            }
                            if (frame >= 0) {
                                val safeFrame = frame.coerceIn(0, 18_000)
                                if (safeFrame > totalFrames) totalFrames = safeFrame
                                keyframes.removeAll {
                                    it.targetNodeId == camNode.id &&
                                        it.targetBoneId == null &&
                                        it.frame == safeFrame &&
                                        it.property == KeyframeProperty.CAMERA_FOV
                                }
                                keyframes.add(
                                    Keyframe(
                                        targetNodeId = camNode.id,
                                        frame = safeFrame,
                                        property = KeyframeProperty.CAMERA_FOV,
                                        floatValue = fov,
                                        interpolation = InterpolationType.EASE_IN_OUT
                                    )
                                )
                            }
                        }
                    }

                    "camera_roll" -> {
                        val camIdx = findCameraIndex(j.optString("name", ""))
                        if (camIdx >= 0) {
                            val camNode = nodes[camIdx]
                            val camData = camNode.camera ?: CameraData()
                            val deg = j.optFloat("deg", 0f).coerceIn(-35f, 35f)
                            nodes[camIdx] = camNode.copy(camera = camData.copy(dutchRollDeg = deg))
                        }
                    }

                    "parent" -> {
                        val childIdx = findNodeIndex(j.optString("child_name", ""))
                        if (childIdx >= 0) {
                            val child = nodes[childIdx]
                            val parentName = j.optString("parent_name", "").trim()
                            val rawBone = j.optString("bone_name", "").trim()
                            if (parentName.isEmpty() || parentName.equals("None", ignoreCase = true)) {
                                nodes[childIdx] = child.copy(parentId = null, parentBoneId = null)
                            } else {
                                val parentIdx = findNodeIndex(parentName)
                                if (parentIdx >= 0 && parentIdx != childIdx) {
                                    val parentNode = nodes[parentIdx]
                                    if (!wouldCreateCycle(child.id, parentNode.id)) {
                                        val resolvedBone = if (
                                            rawBone.isNotEmpty() &&
                                            !rawBone.equals("None", ignoreCase = true)
                                        ) {
                                            val skel = parentNode.skeleton
                                            if (skel != null) normalizeBoneId(rawBone, skel) else rawBone
                                        } else {
                                            null
                                        }
                                        nodes[childIdx] = child.copy(
                                            parentId = parentNode.id,
                                            parentBoneId = resolvedBone
                                        )
                                    }
                                }
                            }
                        }
                    }

                    "set_visibility" -> {
                        val idx = findNodeIndex(j.optString("name", ""))
                        if (idx >= 0) {
                            val node = nodes[idx]
                            val visible = j.optBoolean("visible", true)
                            val frame = j.optInt("frame", 0).coerceIn(0, 18_000)
                            if (frame > totalFrames) totalFrames = frame
                            if (frame == 0) {
                                nodes[idx] = node.copy(visible = visible)
                            }
                            keyframes.removeAll {
                                it.targetNodeId == node.id &&
                                    it.targetBoneId == null &&
                                    it.frame == frame &&
                                    it.property == KeyframeProperty.VISIBILITY
                            }
                            keyframes.add(
                                Keyframe(
                                    targetNodeId = node.id,
                                    frame = frame,
                                    property = KeyframeProperty.VISIBILITY,
                                    boolValue = visible,
                                    interpolation = InterpolationType.STEP
                                )
                            )
                        }
                    }

                    "keyframe_transform" -> {
                        val idx = findNodeIndex(j.optString("name", ""))
                        if (idx >= 0) {
                            val nodeId = nodes[idx].id
                            val frame = j.optInt("frame", 0).coerceIn(0, 18_000)
                            val pos = Vec3(j.optFloat("x", 0f), j.optFloat("y", 0f), j.optFloat("z", 0f))
                            val rot = Vec3(j.optFloat("rx", 0f), j.optFloat("ry", 0f), j.optFloat("rz", 0f))
                            val scl = Vec3(
                                j.optFloat("sx", 1f).coerceIn(0.01f, 200f),
                                j.optFloat("sy", 1f).coerceIn(0.01f, 200f),
                                j.optFloat("sz", 1f).coerceIn(0.01f, 200f)
                            )
                            upsertVec3Keyframe(nodeId, frame, KeyframeProperty.POSITION, pos, InterpolationType.EASE_IN_OUT)
                            upsertVec3Keyframe(nodeId, frame, KeyframeProperty.ROTATION, rot, InterpolationType.EASE_IN_OUT)
                            upsertVec3Keyframe(nodeId, frame, KeyframeProperty.SCALE, scl, InterpolationType.EASE_IN_OUT)
                        }
                    }

                    "bake_physics" -> {
                        val startFrame = j.optInt("start_frame", 0).coerceIn(0, 5990)
                        val endFrame = j.optInt("end_frame", 120).coerceIn(startFrame + 2, 18_000)
                        if (endFrame > totalFrames) totalFrames = endFrame
                        val snapshot = scene.copy(
                            nodes = nodes.toList(),
                            timeline = scene.timeline.copy(fps = fps, totalFrames = totalFrames)
                        )
                        val bake = RigidBodyPhysicsEngine.simulateAndBake(
                            scene = snapshot,
                            startFrame = startFrame,
                            endFrame = endFrame
                        )
                        if (bake.bakedKeyframes.isNotEmpty()) {
                            keyframes.removeAll { kf ->
                                kf.targetNodeId in bake.simulatedNodeIds &&
                                    kf.targetBoneId == null &&
                                    kf.frame in startFrame..endFrame &&
                                    (kf.property == KeyframeProperty.POSITION || kf.property == KeyframeProperty.ROTATION)
                            }
                            keyframes.addAll(bake.bakedKeyframes)
                        }
                    }

                    "bake_ragdoll" -> {
                        val idx = findNodeIndex(j.optString("name", ""))
                        if (idx >= 0 && nodes[idx].skeleton != null) {
                            val targetId = nodes[idx].id
                            val impulseMag = j.optFloat("impulse", 3.5f).coerceIn(0f, 40f)
                            val startFrame = j.optInt("start_frame", 0).coerceIn(0, 5990)
                            val endFrame = j.optInt("end_frame", 120).coerceIn(startFrame + 2, 18_000)
                            if (endFrame > totalFrames) totalFrames = endFrame
                            val snapshot = scene.copy(
                                nodes = nodes.toList(),
                                timeline = scene.timeline.copy(fps = fps, totalFrames = totalFrames)
                            )
                            val bake = RigidBodyPhysicsEngine.simulateAndBakeRagdoll(
                                scene = snapshot,
                                targetNodeId = targetId,
                                impulse = Vec3(0f, impulseMag * 0.45f, -impulseMag),
                                startFrame = startFrame,
                                endFrame = endFrame
                            )
                            if (bake.bakedKeyframes.isNotEmpty()) {
                                keyframes.removeAll { kf ->
                                    kf.targetNodeId == targetId &&
                                        kf.frame in startFrame..endFrame &&
                                        (kf.property == KeyframeProperty.POSITION || kf.property == KeyframeProperty.BONE_ROTATION)
                                }
                                keyframes.addAll(bake.bakedKeyframes)
                            }
                        }
                    }

                    // ---------- 18 Pro Mesh Modifiers ----------
                    "wireframe" -> {
                        val idx = findNodeIndex(j.optString("name", ""))
                        if (idx >= 0) {
                            val n = nodes[idx]
                            n.mesh?.let { m ->
                                val out = MeshModifiersAdvanced.applyWireframe(m, j.optFloat("thickness", 0.04f))
                                nodes[idx] = n.copy(primitiveKind = PrimitiveKind.CUSTOM, mesh = out)
                            }
                        }
                    }

                    "voxel_remesh" -> {
                        val idx = findNodeIndex(j.optString("name", ""))
                        if (idx >= 0) {
                            val n = nodes[idx]
                            n.mesh?.let { m ->
                                val out = MeshModifiersAdvanced.applyVoxelRemesh(m, j.optFloat("voxel_size", 0.22f))
                                nodes[idx] = n.copy(primitiveKind = PrimitiveKind.CUSTOM, mesh = out)
                            }
                        }
                    }

                    "low_poly_facet" -> {
                        val idx = findNodeIndex(j.optString("name", ""))
                        if (idx >= 0) {
                            val n = nodes[idx]
                            n.mesh?.let { m ->
                                val out = MeshModifiersAdvanced.applyLowPolyFacet(m, j.optFloat("jitter", 0f))
                                nodes[idx] = n.copy(primitiveKind = PrimitiveKind.CUSTOM, mesh = out)
                            }
                        }
                    }

                    "cast_sphere" -> {
                        val idx = findNodeIndex(j.optString("name", ""))
                        if (idx >= 0) {
                            val n = nodes[idx]
                            n.mesh?.let { m ->
                                val out = MeshModifiersAdvanced.applyCastSphere(m, j.optFloat("factor", 0.8f))
                                nodes[idx] = n.copy(primitiveKind = PrimitiveKind.CUSTOM, mesh = out)
                            }
                        }
                    }

                    "inflate" -> {
                        val idx = findNodeIndex(j.optString("name", ""))
                        if (idx >= 0) {
                            val n = nodes[idx]
                            n.mesh?.let { m ->
                                val out = MeshModifiersAdvanced.applyInflate(m, j.optFloat("amount", 0.12f))
                                nodes[idx] = n.copy(primitiveKind = PrimitiveKind.CUSTOM, mesh = out)
                            }
                        }
                    }

                    "ground_snap" -> {
                        val idx = findNodeIndex(j.optString("name", ""))
                        if (idx >= 0) {
                            val n = nodes[idx]
                            n.mesh?.let { m ->
                                val out = MeshModifiersAdvanced.applyGroundSnap(m)
                                nodes[idx] = n.copy(primitiveKind = PrimitiveKind.CUSTOM, mesh = out)
                            }
                        }
                    }

                    "explode_pieces" -> {
                        val idx = findNodeIndex(j.optString("name", ""))
                        if (idx >= 0) {
                            val n = nodes[idx]
                            val m = n.mesh
                            if (m != null) {
                                val pieces = j.optInt("pieces", 8).coerceIn(2, 32)
                                val spread = j.optFloat("spread", 1.2f)
                                val shards = MeshModifiersAdvanced.applyExplodePieces(m, pieces, spread)
                                if (shards.isNotEmpty()) {
                                    nodes.removeAt(idx)
                                    val basePos = n.transform.position
                                    val baseScale = n.transform.scale
                                    for (sIdx in shards.indices) {
                                        val sh = shards[sIdx]
                                        nodes.add(
                                            SceneNode(
                                                name = "${n.name}_Shard_${sIdx + 1}",
                                                nodeType = NodeType.MESH,
                                                primitiveKind = PrimitiveKind.CUSTOM,
                                                transform = Transform3D(
                                                    position = Vec3(
                                                        basePos.x + sh.offset.x * baseScale.x,
                                                        basePos.y + sh.offset.y * baseScale.y,
                                                        basePos.z + sh.offset.z * baseScale.z
                                                    ),
                                                    rotation = n.transform.rotation,
                                                    scale = baseScale
                                                ),
                                                mesh = sh.mesh,
                                                material = n.material.copy(cullMode = CullMode.NONE)
                                            )
                                        )
                                        createdNodes++
                                    }
                                }
                            }
                        }
                    }

                    "squash_stretch" -> {
                        val idx = findNodeIndex(j.optString("name", ""))
                        if (idx >= 0) {
                            val n = nodes[idx]
                            val axis = parseModifierAxis(j.optString("axis", "Y"))
                            n.mesh?.let { m ->
                                val out = MeshModifiersAdvanced.applySquashStretch(m, j.optFloat("amount", 0.35f), axis)
                                nodes[idx] = n.copy(primitiveKind = PrimitiveKind.CUSTOM, mesh = out)
                            }
                        }
                    }

                    "snap_to_terrain" -> {
                        val objName = j.optString("name", "").ifBlank { j.optString("object_name", "") }
                        val idx = findNodeIndex(objName)
                        if (idx >= 0) {
                            val tName = j.optString("terrain_name", "").trim()
                            val alignSlope = j.optBoolean("align_slope", false)
                            val tIdx = if (tName.isNotEmpty()) {
                                findNodeIndex(tName)
                            } else {
                                nodes.indexOfFirst { cand ->
                                    cand.id != nodes[idx].id && cand.mesh != null &&
                                        (cand.landscapeConfig != null ||
                                            cand.name.contains("terrain", ignoreCase = true) ||
                                            cand.name.contains("landscape", ignoreCase = true) ||
                                            cand.name.contains("ground", ignoreCase = true) ||
                                            cand.name.contains("floor", ignoreCase = true))
                                }.takeIf { it >= 0 } ?: nodes.indexOfFirst { cand ->
                                    cand.id != nodes[idx].id && cand.mesh != null && cand.skeleton == null
                                }
                            }
                            if (tIdx >= 0 && tIdx != idx) {
                                nodes[idx] = TerrainScatterEngine.snapNodeToTerrain(
                                    node = nodes[idx],
                                    terrainNode = nodes[tIdx],
                                    alignSlope = alignSlope
                                )
                            }
                        }
                    }

                    "auto_smooth" -> {
                        val idx = findNodeIndex(j.optString("name", ""))
                        if (idx >= 0) {
                            val n = nodes[idx]
                            n.mesh?.let { m ->
                                val out = MeshModifiersAdvanced.applyAutoSmooth(m, j.optFloat("angle_deg", 35f))
                                nodes[idx] = n.copy(primitiveKind = PrimitiveKind.CUSTOM, mesh = out)
                            }
                        }
                    }

                    "clean_mesh" -> {
                        val idx = findNodeIndex(j.optString("name", ""))
                        if (idx >= 0) {
                            val n = nodes[idx]
                            n.mesh?.let { m ->
                                val out = MeshModifiersAdvanced.applyCleanMesh(m, j.optFloat("merge_dist", 0.001f))
                                nodes[idx] = n.copy(primitiveKind = PrimitiveKind.CUSTOM, mesh = out)
                            }
                        }
                    }

                    "screw_helix" -> {
                        val idx = findNodeIndex(j.optString("name", ""))
                        if (idx >= 0) {
                            val n = nodes[idx]
                            n.mesh?.let { m ->
                                val out = MeshModifiersAdvanced.applyScrewHelix(
                                    m,
                                    turns = j.optFloat("turns", 2.0f),
                                    height = j.optFloat("height", 2.5f),
                                    steps = j.optInt("steps", 24)
                                )
                                nodes[idx] = n.copy(primitiveKind = PrimitiveKind.CUSTOM, mesh = out)
                            }
                        }
                    }

                    "shear" -> {
                        val idx = findNodeIndex(j.optString("name", ""))
                        if (idx >= 0) {
                            val n = nodes[idx]
                            val axis = parseModifierAxis(j.optString("axis", "X"))
                            val along = parseModifierAxis(j.optString("along", "Y"))
                            n.mesh?.let { m ->
                                val out = MeshModifiersAdvanced.applyShear(m, j.optFloat("amount", 0.4f), axis, along)
                                nodes[idx] = n.copy(primitiveKind = PrimitiveKind.CUSTOM, mesh = out)
                            }
                        }
                    }

                    "flip_normals" -> {
                        val idx = findNodeIndex(j.optString("name", ""))
                        if (idx >= 0) {
                            val n = nodes[idx]
                            n.mesh?.let { m ->
                                val out = MeshModifiersAdvanced.applyFlipNormals(m)
                                nodes[idx] = n.copy(primitiveKind = PrimitiveKind.CUSTOM, mesh = out)
                            }
                        }
                    }

                    "bulge" -> {
                        val idx = findNodeIndex(j.optString("name", ""))
                        if (idx >= 0) {
                            val n = nodes[idx]
                            val axis = parseModifierAxis(j.optString("axis", "Y"))
                            n.mesh?.let { m ->
                                val out = MeshModifiersAdvanced.applyBulge(m, j.optFloat("strength", 0.35f), axis)
                                nodes[idx] = n.copy(primitiveKind = PrimitiveKind.CUSTOM, mesh = out)
                            }
                        }
                    }

                    "paint_gradient" -> {
                        val idx = findNodeIndex(j.optString("name", ""))
                        if (idx >= 0) {
                            val n = nodes[idx]
                            val bottomHex = parseColorHex(j.optString("bottom_color", "#1E3A8A"))
                            val topHex = parseColorHex(j.optString("top_color", "#F59E0B"))
                            val axis = parseModifierAxis(j.optString("axis", "Y"))
                            n.mesh?.let { m ->
                                val out = MeshModifiersAdvanced.applyPaintGradient(m, bottomHex, topHex, axis)
                                nodes[idx] = n.copy(primitiveKind = PrimitiveKind.CUSTOM, mesh = out)
                            }
                        }
                    }

                    "uv_transform" -> {
                        val idx = findNodeIndex(j.optString("name", ""))
                        if (idx >= 0) {
                            val n = nodes[idx]
                            n.mesh?.let { m ->
                                val out = MeshModifiersAdvanced.applyUvTransform(
                                    m,
                                    scaleU = j.optFloat("scale_u", 2.0f),
                                    scaleV = j.optFloat("scale_v", 2.0f),
                                    offsetU = j.optFloat("offset_u", 0.0f),
                                    offsetV = j.optFloat("offset_v", 0.0f),
                                    rotateDeg = j.optFloat("rotate_deg", 0.0f)
                                )
                                nodes[idx] = n.copy(mesh = out)
                            }
                        }
                    }

                    "normalize_scale" -> {
                        val idx = findNodeIndex(j.optString("name", ""))
                        if (idx >= 0) {
                            val n = nodes[idx]
                            n.mesh?.let { m ->
                                val out = MeshModifiersAdvanced.applyNormalizeScale(m, j.optFloat("target_size", 2.0f))
                                nodes[idx] = n.copy(primitiveKind = PrimitiveKind.CUSTOM, mesh = out)
                            }
                        }
                    }

                    // ---------- 37 Indian Story & Architecture Generators ----------
                    "add_stairs" -> {
                        val name = j.optString("name", "Stairs").trim().ifBlank { uniqueName("Stairs") }
                        nodes.add(IndianStoryGenerators.createStairs(
                            name = name,
                            steps = j.optInt("steps", 8),
                            width = j.optFloat("width", 2.0f),
                            height = j.optFloat("height", 2.2f),
                            depth = j.optFloat("depth", 3.0f),
                            position = Vec3(j.optFloat("x", 0f), j.optFloat("y", 0f), j.optFloat("z", 0f)),
                            colorHex = parseColorHex(j.optString("color", "#CBD5E1"))
                        ))
                        createdNodes++
                    }

                    "add_arch" -> {
                        val name = j.optString("name", "Arch").trim().ifBlank { uniqueName("Arch") }
                        nodes.add(IndianStoryGenerators.createArch(
                            name = name,
                            width = j.optFloat("width", 3.0f),
                            height = j.optFloat("height", 3.4f),
                            thickness = j.optFloat("thickness", 0.45f),
                            position = Vec3(j.optFloat("x", 0f), j.optFloat("y", 0f), j.optFloat("z", 0f)),
                            colorHex = parseColorHex(j.optString("color", "#D4B483"))
                        ))
                        createdNodes++
                    }

                    "add_house" -> {
                        val name = j.optString("name", "Village_House").trim().ifBlank { uniqueName("Village_House") }
                        nodes.add(IndianStoryGenerators.createHouse(
                            name = name,
                            width = j.optFloat("width", 3.6f),
                            depth = j.optFloat("depth", 3.2f),
                            height = j.optFloat("height", 2.4f),
                            position = Vec3(j.optFloat("x", 0f), j.optFloat("y", 0f), j.optFloat("z", 0f)),
                            wallColorHex = parseColorHex(j.optString("wall_color", "#F5E6CA")),
                            roofColorHex = parseColorHex(j.optString("roof_color", "#B45309"))
                        ))
                        createdNodes++
                    }

                    "add_water" -> {
                        val name = j.optString("name", "Pond").trim().ifBlank { uniqueName("Pond") }
                        nodes.add(IndianStoryGenerators.createWater(
                            name = name,
                            width = j.optFloat("width", 8.0f),
                            depth = j.optFloat("depth", 8.0f),
                            position = Vec3(j.optFloat("x", 0f), j.optFloat("y", 0.05f), j.optFloat("z", 0f)),
                            colorHex = parseColorHex(j.optString("color", "#0EA5E9"))
                        ))
                        createdNodes++
                    }

                    "add_fence" -> {
                        val name = j.optString("name", "Fence").trim().ifBlank { uniqueName("Fence") }
                        nodes.add(IndianStoryGenerators.createFence(
                            name = name,
                            length = j.optFloat("length", 6.0f),
                            height = j.optFloat("height", 1.1f),
                            posts = j.optInt("posts", 6),
                            position = Vec3(j.optFloat("x", 0f), j.optFloat("y", 0f), j.optFloat("z", 0f)),
                            colorHex = parseColorHex(j.optString("color", "#8B5A2B"))
                        ))
                        createdNodes++
                    }

                    "add_road" -> {
                        val name = j.optString("name", "Village_Road").trim().ifBlank { uniqueName("Village_Road") }
                        nodes.add(IndianStoryGenerators.createRoad(
                            name = name,
                            length = j.optFloat("length", 12.0f),
                            width = j.optFloat("width", 3.2f),
                            position = Vec3(j.optFloat("x", 0f), j.optFloat("y", 0.02f), j.optFloat("z", 0f)),
                            colorHex = parseColorHex(j.optString("color", "#57534E"))
                        ))
                        createdNodes++
                    }

                    "add_gear" -> {
                        val name = j.optString("name", "Gear").trim().ifBlank { uniqueName("Gear") }
                        nodes.add(IndianStoryGenerators.createGear(
                            name = name,
                            teeth = j.optInt("teeth", 12),
                            radius = j.optFloat("radius", 1.0f),
                            thickness = j.optFloat("thickness", 0.25f),
                            position = Vec3(j.optFloat("x", 0f), j.optFloat("y", 1.0f), j.optFloat("z", 0f)),
                            colorHex = parseColorHex(j.optString("color", "#94A3B8"))
                        ))
                        createdNodes++
                    }

                    "add_temple_tower" -> {
                        val name = j.optString("name", "Mandir_Shikhara").trim().ifBlank { uniqueName("Mandir_Shikhara") }
                        nodes.add(IndianStoryGenerators.createTempleTower(
                            name = name,
                            height = j.optFloat("height", 6.5f),
                            width = j.optFloat("width", 3.2f),
                            position = Vec3(j.optFloat("x", 0f), j.optFloat("y", 0f), j.optFloat("z", 0f)),
                            colorHex = parseColorHex(j.optString("color", "#E6A15C"))
                        ))
                        createdNodes++
                    }

                    "add_well" -> {
                        val name = j.optString("name", "Village_Well").trim().ifBlank { uniqueName("Village_Well") }
                        nodes.add(IndianStoryGenerators.createWell(
                            name = name,
                            radius = j.optFloat("radius", 1.2f),
                            height = j.optFloat("height", 1.1f),
                            position = Vec3(j.optFloat("x", 0f), j.optFloat("y", 0f), j.optFloat("z", 0f)),
                            colorHex = parseColorHex(j.optString("color", "#9CA3AF"))
                        ))
                        createdNodes++
                    }

                    "add_campfire" -> {
                        val name = j.optString("name", "Campfire").trim().ifBlank { uniqueName("Campfire") }
                        nodes.add(IndianStoryGenerators.createCampfire(
                            name = name,
                            radius = j.optFloat("radius", 0.8f),
                            position = Vec3(j.optFloat("x", 0f), j.optFloat("y", 0f), j.optFloat("z", 0f))
                        ))
                        createdNodes++
                    }

                    "add_boat" -> {
                        val name = j.optString("name", "Desi_Boat").trim().ifBlank { uniqueName("Desi_Boat") }
                        nodes.add(IndianStoryGenerators.createBoat(
                            name = name,
                            length = j.optFloat("length", 3.8f),
                            width = j.optFloat("width", 1.2f),
                            position = Vec3(j.optFloat("x", 0f), j.optFloat("y", 0f), j.optFloat("z", 0f)),
                            colorHex = parseColorHex(j.optString("color", "#92400E"))
                        ))
                        createdNodes++
                    }

                    "add_grass_patch" -> {
                        val name = j.optString("name", "Grass_Patch").trim().ifBlank { uniqueName("Grass_Patch") }
                        nodes.add(IndianStoryGenerators.createGrassPatch(
                            name = name,
                            radius = j.optFloat("radius", 2.5f),
                            blades = j.optInt("blades", 24),
                            position = Vec3(j.optFloat("x", 0f), j.optFloat("y", 0f), j.optFloat("z", 0f)),
                            colorHex = parseColorHex(j.optString("color", "#22C55E"))
                        ))
                        createdNodes++
                    }

                    "add_lamp_post" -> {
                        val name = j.optString("name", "Lamp_Post").trim().ifBlank { uniqueName("Lamp_Post") }
                        val res = IndianStoryGenerators.createLampPost(
                            name = name,
                            height = j.optFloat("height", 4.2f),
                            position = Vec3(j.optFloat("x", 0f), j.optFloat("y", 0f), j.optFloat("z", 0f)),
                            addLight = j.optBoolean("add_light", true),
                            colorHex = parseColorHex(j.optString("color", "#334155"))
                        )
                        nodes.add(res.primaryNode)
                        nodes.addAll(res.extraNodes)
                        createdNodes += 1 + res.extraNodes.size
                    }

                    "add_charpai" -> {
                        val name = j.optString("name", "Charpai").trim().ifBlank { uniqueName("Charpai") }
                        nodes.add(IndianStoryGenerators.createCharpai(
                            name = name,
                            length = j.optFloat("length", 1.9f),
                            width = j.optFloat("width", 0.95f),
                            position = Vec3(j.optFloat("x", 0f), j.optFloat("y", 0f), j.optFloat("z", 0f)),
                            colorHex = parseColorHex(j.optString("color", "#A16207"))
                        ))
                        createdNodes++
                    }

                    "add_signboard" -> {
                        val name = j.optString("name", "Signboard").trim().ifBlank { uniqueName("Signboard") }
                        nodes.add(IndianStoryGenerators.createSignboard(
                            name = name,
                            width = j.optFloat("width", 1.6f),
                            height = j.optFloat("height", 1.8f),
                            position = Vec3(j.optFloat("x", 0f), j.optFloat("y", 0f), j.optFloat("z", 0f)),
                            colorHex = parseColorHex(j.optString("color", "#B45309"))
                        ))
                        createdNodes++
                    }

                    "add_handpump" -> {
                        val name = j.optString("name", "Handpump").trim().ifBlank { uniqueName("Handpump") }
                        nodes.add(IndianStoryGenerators.createHandpump(
                            name = name,
                            height = j.optFloat("height", 1.35f),
                            position = Vec3(j.optFloat("x", 0f), j.optFloat("y", 0f), j.optFloat("z", 0f)),
                            colorHex = parseColorHex(j.optString("color", "#1D4ED8"))
                        ))
                        createdNodes++
                    }

                    "add_haystack" -> {
                        val name = j.optString("name", "Haystack").trim().ifBlank { uniqueName("Haystack") }
                        nodes.add(IndianStoryGenerators.createHaystack(
                            name = name,
                            radius = j.optFloat("radius", 1.4f),
                            height = j.optFloat("height", 1.8f),
                            position = Vec3(j.optFloat("x", 0f), j.optFloat("y", 0f), j.optFloat("z", 0f)),
                            colorHex = parseColorHex(j.optString("color", "#EAB308"))
                        ))
                        createdNodes++
                    }

                    "add_tea_stall" -> {
                        val name = j.optString("name", "Chai_Stall").trim().ifBlank { uniqueName("Chai_Stall") }
                        nodes.add(IndianStoryGenerators.createTeaStall(
                            name = name,
                            width = j.optFloat("width", 2.8f),
                            depth = j.optFloat("depth", 1.8f),
                            height = j.optFloat("height", 2.5f),
                            position = Vec3(j.optFloat("x", 0f), j.optFloat("y", 0f), j.optFloat("z", 0f)),
                            colorHex = parseColorHex(j.optString("color", "#D97706"))
                        ))
                        createdNodes++
                    }

                    "add_temple_bell" -> {
                        val name = j.optString("name", "Temple_Bell").trim().ifBlank { uniqueName("Temple_Bell") }
                        nodes.add(IndianStoryGenerators.createTempleBell(
                            name = name,
                            scale = j.optFloat("scale", 1.0f),
                            position = Vec3(j.optFloat("x", 0f), j.optFloat("y", 2.6f), j.optFloat("z", 0f)),
                            colorHex = parseColorHex(j.optString("color", "#F59E0B"))
                        ))
                        createdNodes++
                    }

                    "add_chulha" -> {
                        val name = j.optString("name", "Mitti_Chulha").trim().ifBlank { uniqueName("Mitti_Chulha") }
                        nodes.add(IndianStoryGenerators.createChulha(
                            name = name,
                            scale = j.optFloat("scale", 1.0f),
                            position = Vec3(j.optFloat("x", 0f), j.optFloat("y", 0f), j.optFloat("z", 0f)),
                            colorHex = parseColorHex(j.optString("color", "#A8A29E"))
                        ))
                        createdNodes++
                    }

                    "add_school_desk" -> {
                        val name = j.optString("name", "School_Desk").trim().ifBlank { uniqueName("School_Desk") }
                        nodes.add(IndianStoryGenerators.createSchoolDesk(
                            name = name,
                            width = j.optFloat("width", 1.4f),
                            position = Vec3(j.optFloat("x", 0f), j.optFloat("y", 0f), j.optFloat("z", 0f)),
                            colorHex = parseColorHex(j.optString("color", "#92400E"))
                        ))
                        createdNodes++
                    }

                    "add_bullock_cart" -> {
                        val name = j.optString("name", "Bullock_Cart").trim().ifBlank { uniqueName("Bullock_Cart") }
                        val col = j.optString("color", "").ifBlank { "#92400E" }
                        nodes.add(IndianStoryGenerators.createBullockCart(
                            name = name,
                            position = Vec3(j.optFloat("x", 0f), j.optFloat("y", 0f), j.optFloat("z", 0f)),
                            scale = j.optFloat("scale", 1.0f),
                            colorHex = parseColorHex(col)
                        ))
                        createdNodes++
                    }

                    "add_auto_rickshaw" -> {
                        val name = j.optString("name", "Auto_Rickshaw").trim().ifBlank { uniqueName("Auto_Rickshaw") }
                        val col = j.optString("color", "").ifBlank { "#16A34A" }
                        nodes.add(IndianStoryGenerators.createAutoRickshaw(
                            name = name,
                            position = Vec3(j.optFloat("x", 0f), j.optFloat("y", 0f), j.optFloat("z", 0f)),
                            scale = j.optFloat("scale", 1.0f),
                            colorHex = parseColorHex(col)
                        ))
                        createdNodes++
                    }

                    "add_tractor" -> {
                        val name = j.optString("name", "Village_Tractor").trim().ifBlank { uniqueName("Village_Tractor") }
                        val col = j.optString("color", "").ifBlank { "#DC2626" }
                        nodes.add(IndianStoryGenerators.createTractor(
                            name = name,
                            position = Vec3(j.optFloat("x", 0f), j.optFloat("y", 0f), j.optFloat("z", 0f)),
                            scale = j.optFloat("scale", 1.0f),
                            colorHex = parseColorHex(col)
                        ))
                        createdNodes++
                    }

                    "add_bicycle" -> {
                        val name = j.optString("name", "Desi_Bicycle").trim().ifBlank { uniqueName("Desi_Bicycle") }
                        val col = j.optString("color", "").ifBlank { "#1E293B" }
                        nodes.add(IndianStoryGenerators.createBicycle(
                            name = name,
                            position = Vec3(j.optFloat("x", 0f), j.optFloat("y", 0f), j.optFloat("z", 0f)),
                            scale = j.optFloat("scale", 1.0f),
                            colorHex = parseColorHex(col)
                        ))
                        createdNodes++
                    }

                    "add_jeep" -> {
                        val name = j.optString("name", "Village_Jeep").trim().ifBlank { uniqueName("Village_Jeep") }
                        val col = j.optString("color", "").ifBlank { "#3F6212" }
                        nodes.add(IndianStoryGenerators.createJeep(
                            name = name,
                            position = Vec3(j.optFloat("x", 0f), j.optFloat("y", 0f), j.optFloat("z", 0f)),
                            scale = j.optFloat("scale", 1.0f),
                            colorHex = parseColorHex(col)
                        ))
                        createdNodes++
                    }

                    "add_cow" -> {
                        val name = j.optString("name", "Desi_Cow").trim().ifBlank { uniqueName("Desi_Cow") }
                        val col = j.optString("color", "").ifBlank { "#F8FAFC" }
                        nodes.add(IndianStoryGenerators.createCow(
                            name = name,
                            position = Vec3(j.optFloat("x", 0f), j.optFloat("y", 0f), j.optFloat("z", 0f)),
                            scale = j.optFloat("scale", 1.0f),
                            colorHex = parseColorHex(col)
                        ))
                        createdNodes++
                    }

                    "add_dog" -> {
                        val name = j.optString("name", "Village_Dog").trim().ifBlank { uniqueName("Village_Dog") }
                        val col = j.optString("color", "").ifBlank { "#B45309" }
                        nodes.add(IndianStoryGenerators.createDog(
                            name = name,
                            position = Vec3(j.optFloat("x", 0f), j.optFloat("y", 0f), j.optFloat("z", 0f)),
                            scale = j.optFloat("scale", 1.0f),
                            colorHex = parseColorHex(col)
                        ))
                        createdNodes++
                    }

                    "add_bird" -> {
                        val name = j.optString("name", "Story_Bird").trim().ifBlank { uniqueName("Story_Bird") }
                        val col = j.optString("color", "").ifBlank { "#0EA5E9" }
                        nodes.add(IndianStoryGenerators.createBird(
                            name = name,
                            position = Vec3(j.optFloat("x", 0f), j.optFloat("y", 2.5f), j.optFloat("z", 0f)),
                            scale = j.optFloat("scale", 1.0f),
                            colorHex = parseColorHex(col)
                        ))
                        createdNodes++
                    }

                    "add_elephant" -> {
                        val name = j.optString("name", "Temple_Elephant").trim().ifBlank { uniqueName("Temple_Elephant") }
                        val col = j.optString("color", "").ifBlank { "#64748B" }
                        nodes.add(IndianStoryGenerators.createElephant(
                            name = name,
                            position = Vec3(j.optFloat("x", 0f), j.optFloat("y", 0f), j.optFloat("z", 0f)),
                            scale = j.optFloat("scale", 1.0f),
                            colorHex = parseColorHex(col)
                        ))
                        createdNodes++
                    }

                    "add_weapon" -> {
                        val name = j.optString("name", "Divine_Weapon").trim().ifBlank { uniqueName("Divine_Weapon") }
                        val kind = when (j.optString("kind", "SWORD").trim().uppercase()) {
                            "BOW", "DHANUSH" -> WeaponKind.BOW
                            "GADA", "MACE" -> WeaponKind.GADA
                            "STAFF", "TRISHUL" -> WeaponKind.STAFF
                            else -> WeaponKind.SWORD
                        }
                        nodes.add(IndianStoryGenerators.createWeapon(
                            name = name,
                            kind = kind,
                            position = Vec3(j.optFloat("x", 0f), j.optFloat("y", 1.0f), j.optFloat("z", 0f)),
                            scale = j.optFloat("scale", 1.0f),
                            colorHex = parseColorHex(j.optString("color", "#F59E0B"))
                        ))
                        createdNodes++
                    }

                    "add_throne" -> {
                        val name = j.optString("name", "Royal_Throne").trim().ifBlank { uniqueName("Royal_Throne") }
                        val col = j.optString("color", "").ifBlank { "#D4AF37" }
                        nodes.add(IndianStoryGenerators.createThrone(
                            name = name,
                            position = Vec3(j.optFloat("x", 0f), j.optFloat("y", 0f), j.optFloat("z", 0f)),
                            scale = j.optFloat("scale", 1.0f),
                            colorHex = parseColorHex(col)
                        ))
                        createdNodes++
                    }

                    "add_emotion_icon" -> {
                        val name = j.optString("name", "Emotion_Icon").trim().ifBlank { uniqueName("Emotion_Icon") }
                        val kind = when (j.optString("kind", "HEART").trim().uppercase()) {
                            "IDEA", "BULB", "LIGHTBULB" -> EmotionIconKind.IDEA
                            "EXCLAMATION", "ALERT", "!" -> EmotionIconKind.EXCLAMATION
                            "QUESTION", "QUERY", "?" -> EmotionIconKind.QUESTION
                            else -> EmotionIconKind.HEART
                        }
                        nodes.add(IndianStoryGenerators.createEmotionIcon(
                            name = name,
                            kind = kind,
                            position = Vec3(j.optFloat("x", 0f), j.optFloat("y", 2.4f), j.optFloat("z", 0f)),
                            scale = j.optFloat("scale", 0.6f),
                            colorHex = parseColorHex(j.optString("color", "#EF4444"))
                        ))
                        createdNodes++
                    }

                    "add_magic_aura" -> {
                        val name = j.optString("name", "Divine_Halo").trim().ifBlank { uniqueName("Divine_Halo") }
                        val res = IndianStoryGenerators.createMagicAura(
                            name = name,
                            radius = j.optFloat("radius", 1.2f),
                            position = Vec3(j.optFloat("x", 0f), j.optFloat("y", 1.5f), j.optFloat("z", 0f)),
                            colorHex = parseColorHex(j.optString("color", "#FACC15")),
                            rotate = j.optBoolean("rotate", true)
                        )
                        nodes.add(res.primaryNode)
                        keyframes.addAll(res.keyframes)
                        if (res.keyframes.isNotEmpty() && totalFrames < 120) totalFrames = 120
                        createdNodes++
                    }

                    "add_lightning" -> {
                        val name = j.optString("name", "Lightning_Bolt").trim().ifBlank { uniqueName("Lightning_Bolt") }
                        nodes.add(IndianStoryGenerators.createLightning(
                            name = name,
                            height = j.optFloat("height", 5.0f),
                            position = Vec3(j.optFloat("x", 0f), j.optFloat("y", 0f), j.optFloat("z", 0f)),
                            seed = j.optInt("seed", 7),
                            colorHex = parseColorHex(j.optString("color", "#38BDF8"))
                        ))
                        createdNodes++
                    }

                    "add_dust_puff" -> {
                        val name = j.optString("name", "Dust_Puff").trim().ifBlank { uniqueName("Dust_Puff") }
                        nodes.add(IndianStoryGenerators.createDustPuff(
                            name = name,
                            radius = j.optFloat("radius", 1.0f),
                            position = Vec3(j.optFloat("x", 0f), j.optFloat("y", 0.4f), j.optFloat("z", 0f)),
                            seed = j.optInt("seed", 5),
                            colorHex = parseColorHex(j.optString("color", "#D6D3D1"))
                        ))
                        createdNodes++
                    }

                    "add_waterfall" -> {
                        val name = j.optString("name", "Waterfall").trim().ifBlank { uniqueName("Waterfall") }
                        nodes.add(IndianStoryGenerators.createWaterfall(
                            name = name,
                            width = j.optFloat("width", 2.2f),
                            height = j.optFloat("height", 4.5f),
                            position = Vec3(j.optFloat("x", 0f), j.optFloat("y", 0f), j.optFloat("z", 0f)),
                            colorHex = parseColorHex(j.optString("color", "#38BDF8"))
                        ))
                        createdNodes++
                    }

                    // --- Phase 1: Universal Studio, Layers, PBR, World Atmosphere & Export Pro ---

                    "begin_layer" -> {
                        activeLayer = j.optString("name", "Default").trim().ifBlank { "Default" }
                    }

                    "set_layer_visible" -> {
                        val layer = j.optString("name", "Default").trim().ifBlank { "Default" }
                        val visible = j.optBoolean("visible", true)
                        if (visible) hiddenLayers.remove(layer) else hiddenLayers.add(layer)
                    }

                    "clear_layer" -> {
                        val layer = j.optString("name", "Default").trim().ifBlank { "Default" }
                        val removedIds = nodes.filter { it.layerName == layer }.map { it.id }.toSet()
                        if (removedIds.isNotEmpty()) {
                            nodes.removeAll { it.id in removedIds }
                            keyframes.removeAll { it.targetNodeId in removedIds }
                            clips.removeAll { it.targetNodeId in removedIds }
                            cameraCuts.removeAll { it.cameraNodeId in removedIds }
                            for (k in nodes.indices) {
                                if (nodes[k].parentId in removedIds) {
                                    nodes[k] = nodes[k].copy(parentId = null, parentBoneId = null)
                                }
                            }
                        }
                        hiddenLayers.remove(layer)
                    }

                    "duplicate_linked" -> {
                        val srcIdx = findNodeIndex(j.optString("source_name", ""))
                        if (srcIdx >= 0) {
                            val src = nodes[srcIdx]
                            val sharedKey = src.sharedMeshId ?: "shared_${src.id}"
                            if (src.sharedMeshId == null) {
                                nodes[srcIdx] = src.copy(sharedMeshId = sharedKey)
                            }
                            val rawNew = j.optString("new_name", "").trim()
                            val newName = if (rawNew.isNotEmpty()) rawNew else uniqueName("${src.name}_Inst")
                            val clone = src.copy(
                                id = UUID.randomUUID().toString(),
                                name = newName,
                                sharedMeshId = sharedKey,
                                mesh = src.mesh, // Shared MeshData reference (0 extra vertex RAM)
                                layerName = if (activeLayer != "Default") activeLayer else src.layerName,
                                transform = src.transform.copy(
                                    position = Vec3(
                                        j.optFloat("x", src.transform.position.x),
                                        j.optFloat("y", src.transform.position.y),
                                        j.optFloat("z", src.transform.position.z)
                                    )
                                )
                            )
                            nodes.add(clone)
                            createdNodes++
                        }
                    }

                    "set_cast_shadow" -> {
                        val idx = findNodeIndex(j.optString("name", ""))
                        if (idx >= 0) {
                            nodes[idx] = nodes[idx].copy(castShadow = j.optBoolean("enabled", true))
                        }
                    }

                    "set_emission" -> {
                        val idx = findNodeIndex(j.optString("name", ""))
                        if (idx >= 0) {
                            val n = nodes[idx]
                            val strength = j.optFloat("strength", 1f).coerceIn(0f, 3f)
                            val colorHex = parseColorHex(j.optString("color_hex", "#FFFFFF"))
                            nodes[idx] = n.copy(
                                material = n.material.copy(
                                    emissionStrength = strength,
                                    emissionColor = colorHex
                                )
                            )
                        }
                    }

                    "set_wetness" -> {
                        val idx = findNodeIndex(j.optString("name", ""))
                        if (idx >= 0) {
                            val n = nodes[idx]
                            val wetness = j.optFloat("wetness", 0.5f).coerceIn(0f, 1f)
                            nodes[idx] = n.copy(material = n.material.copy(wetness = wetness))
                        }
                    }

                    "set_pivot" -> {
                        val idx = findNodeIndex(j.optString("name", ""))
                        if (idx >= 0) {
                            val target = nodes[idx]
                            val modeRaw = j.optString("mode", "BOTTOM_CENTER").trim().uppercase()
                            val mode = when (modeRaw) {
                                "CENTER" -> PivotMode.CENTER
                                "CUSTOM" -> PivotMode.CUSTOM
                                else -> PivotMode.BOTTOM // BOTTOM_CENTER or BOTTOM
                            }
                            val customOffset = Vec3(j.optFloat("x", 0f), j.optFloat("y", 0f), j.optFloat("z", 0f))
                            val mesh = target.mesh
                            if (mesh == null) {
                                nodes[idx] = target.copy(
                                    pivotOffset = if (mode == PivotMode.CUSTOM) customOffset else Vec3.ZERO
                                )
                            } else {
                                val bounds = mesh.computeLocalBounds()
                                val delta = when (mode) {
                                    PivotMode.CENTER -> Vec3(
                                        (bounds.min.x + bounds.max.x) * 0.5f,
                                        (bounds.min.y + bounds.max.y) * 0.5f,
                                        (bounds.min.z + bounds.max.z) * 0.5f
                                    )
                                    PivotMode.BOTTOM -> Vec3(
                                        (bounds.min.x + bounds.max.x) * 0.5f,
                                        bounds.min.y,
                                        (bounds.min.z + bounds.max.z) * 0.5f
                                    )
                                    PivotMode.CUSTOM -> customOffset
                                }
                                val shiftedMesh = MeshEditingOps.shiftMeshOrigin(mesh, delta)
                                val rotScale = Math3D.createTrsMatrix(Vec3.ZERO, target.transform.rotation, target.transform.scale)
                                val worldDelta = Math3D.transformPoint(rotScale, delta)
                                nodes[idx] = target.copy(
                                    mesh = shiftedMesh,
                                    sharedMeshId = null,
                                    pivotOffset = Vec3.ZERO,
                                    transform = target.transform.copy(position = target.transform.position + worldDelta)
                                )
                            }
                        }
                    }

                    "set_sun_angles" -> {
                        val az = j.optFloat("azimuth_deg", skyConfig.sunAzimuthDeg).coerceIn(-180f, 180f)
                        val el = j.optFloat("elevation_deg", skyConfig.sunElevationDeg).coerceIn(4f, 88f)
                        skyConfig = skyConfig.copy(sunAzimuthDeg = az, sunElevationDeg = el)
                    }

                    "set_sky_panorama" -> {
                        val rawPath = j.optString("image_path", "").trim()
                        val rot = j.optFloat("rotation_deg", skyConfig.skyPanoramaRotationDeg).coerceIn(0f, 360f)
                        val exp = j.optFloat("exposure", skyConfig.skyPanoramaExposure).coerceIn(0.2f, 2.5f)
                        skyConfig = skyConfig.copy(
                            skyPanoramaPath = rawPath.ifEmpty { null },
                            skyPanoramaRotationDeg = rot,
                            skyPanoramaExposure = exp
                        )
                    }

                    "add_backdrop_plane" -> {
                        val name = j.optString("name", "Backdrop").trim().ifBlank { uniqueName("Backdrop") }
                        val rawPath = j.optString("image_path", "").trim().ifEmpty { null }
                        val width = j.optFloat("width", 16f).coerceIn(0.5f, 80f)
                        val height = j.optFloat("height", 9f).coerceIn(0.5f, 80f)
                        val emission = j.optFloat("emission", 1.0f).coerceIn(0f, 3f)
                        val aspect = (width / height).coerceIn(0.25f, 4.0f)
                        val mesh = MediaPlaneManager.createMediaPlaneMesh(aspectRatio = aspect, height = height)
                        val targetLayer = if (activeLayer != "Default") activeLayer else "Backdrop"
                        nodes.add(
                            SceneNode(
                                name = name,
                                nodeType = NodeType.MESH,
                                primitiveKind = PrimitiveKind.PLANE,
                                transform = Transform3D(position = Vec3(0f, height * 0.5f, -6.5f)),
                                mesh = mesh,
                                material = MaterialData(
                                    name = "$name Mat",
                                    baseColor = if (rawPath != null) 0xFFFFFFFF else 0xFF334155,
                                    roughness = 0.85f,
                                    metallic = 0.0f,
                                    emissionColor = if (rawPath != null) 0xFFFFFFFF else 0xFF475569,
                                    emissionStrength = emission,
                                    texturePath = rawPath,
                                    cullMode = CullMode.NONE,
                                    unlit = emission >= 0.85f
                                ),
                                layerName = targetLayer,
                                castShadow = false,
                                lightMask = LightMasks.SKY_BACKDROP
                            )
                        )
                        createdNodes++
                    }

                    "set_height_fog" -> {
                        val density = j.optFloat("density", 0.25f).coerceIn(0f, 1f)
                        val height = j.optFloat("height", 4.0f).coerceIn(0.5f, 25f)
                        val colorHex = parseColorHex(j.optString("color_hex", "#B8C9DC"))
                        skyConfig = skyConfig.copy(
                            heightFogDensity = density,
                            heightFogHeight = height,
                            heightFogColor = colorHex
                        )
                    }

                    "set_bloom" -> {
                        val intensity = j.optFloat("intensity", 0.35f).coerceIn(0f, 1f)
                        skyConfig = skyConfig.copy(bloomIntensity = intensity)
                    }

                    "set_light_mask" -> {
                        val idx = findNodeIndex(j.optString("light_name", ""))
                        if (idx >= 0) {
                            val mask = LightMasks.fromModeString(j.optString("mask_mode", "ALL"))
                            val n = nodes[idx]
                            nodes[idx] = if (n.nodeType == NodeType.LIGHT && n.light != null) {
                                n.copy(lightMask = mask, light = n.light.copy(lightMask = mask))
                            } else {
                                n.copy(lightMask = mask)
                            }
                        }
                    }

                    "set_aspect_ratio" -> {
                        aspectRatioPreset = AspectRatioPreset.fromString(j.optString("preset", "16:9"))
                    }

                    // --- Phase 2: Parametric Landscapes, 3D Clouds, God Rays, Ambient Particles & Pro Motion (9) ---

                    "add_landscape" -> {
                        val name = j.optString("name", "Mountain").trim().ifBlank { uniqueName("Mountain") }
                        val preset = LandscapePreset.fromString(j.optString("preset", "ALPINE"))
                        val noise = LandscapeNoiseType.fromString(j.optString("noise", "RIDGED"))
                        val cfg = LandscapeConfig(
                            preset = preset,
                            noiseType = noise,
                            gridSize = 40,
                            size = j.optFloat("size", 24f).coerceIn(6f, 80f),
                            heightScale = j.optFloat("height", 6f).coerceIn(0.5f, 30f),
                            seed = j.optInt("seed", 42),
                            seaLevel = j.optFloat("sea_level", 0f),
                            erosion = j.optFloat("erosion", 0.35f).coerceIn(0f, 1f)
                        )
                        val mesh = ProceduralLandscapeEngine.generateLandscapeMesh(cfg)
                        nodes.add(
                            SceneNode(
                                name = name,
                                nodeType = NodeType.MESH,
                                primitiveKind = PrimitiveKind.CUSTOM,
                                transform = Transform3D(position = Vec3(0f, 0f, -4f)),
                                mesh = mesh,
                                material = MaterialData(
                                    name = "$name Terrain",
                                    baseColor = 0xFFFFFFFF,
                                    roughness = 0.86f,
                                    metallic = 0.02f
                                ),
                                landscapeConfig = cfg
                            )
                        )
                        createdNodes++
                    }

                    "paint_terrain_biomes" -> {
                        val idx = findNodeIndex(j.optString("name", ""))
                        if (idx >= 0) {
                            val n = nodes[idx]
                            val m = n.mesh
                            if (m != null) {
                                val snowLine = j.optFloat("snow_line", 0.72f).coerceIn(0.20f, 0.98f)
                                val cliffSlope = j.optFloat("cliff_slope", 0.68f).coerceIn(0.25f, 0.96f)
                                val seaLevel = j.optFloat("sea_level", 0.05f)
                                val cfg = (n.landscapeConfig ?: LandscapeConfig()).copy(
                                    snowLine = snowLine,
                                    cliffSlope = cliffSlope,
                                    seaLevel = seaLevel
                                )
                                val painted = ProceduralLandscapeEngine.paintTerrainBiomes(
                                    mesh = m,
                                    snowLine = snowLine,
                                    cliffSlope = cliffSlope,
                                    seaLevel = seaLevel,
                                    preset = cfg.preset
                                )
                                nodes[idx] = n.copy(mesh = painted, landscapeConfig = cfg, sharedMeshId = null)
                            }
                        }
                    }

                    "add_cloud_cluster" -> {
                        val name = j.optString("name", "Cloud_Cluster").trim().ifBlank { uniqueName("Cloud_Cluster") }
                        val cfg = CloudClusterConfig(
                            puffs = j.optInt("puffs", 10).coerceIn(5, 18),
                            scale = j.optFloat("scale", 4f).coerceIn(1f, 20f),
                            roughness = j.optFloat("roughness", 0.45f).coerceIn(0f, 1f),
                            storminess = j.optFloat("storminess", 0.4f).coerceIn(0f, 1f),
                            seed = j.optInt("seed", 7)
                        )
                        val mesh = ProceduralLandscapeEngine.generateCloudClusterMesh(cfg)
                        nodes.add(
                            SceneNode(
                                name = name,
                                nodeType = NodeType.MESH,
                                primitiveKind = PrimitiveKind.CUSTOM,
                                transform = Transform3D(position = Vec3(0f, 5.5f, -4f)),
                                mesh = mesh,
                                material = MaterialData(
                                    name = "$name Cloud",
                                    baseColor = 0xFFFFFFFF,
                                    roughness = 0.92f,
                                    metallic = 0.0f
                                ),
                                castShadow = false,
                                cloudConfig = cfg
                            )
                        )
                        createdNodes++
                    }

                    "add_light_beam" -> {
                        val name = j.optString("name", "Light_Beam").trim().ifBlank { uniqueName("Light_Beam") }
                        val colorHex = parseColorHex(j.optString("color_hex", "#FFE8B0"))
                        val beam = LightBeamData(
                            length = j.optFloat("length", 12f).coerceIn(1f, 60f),
                            radius = j.optFloat("radius", 2.5f).coerceIn(0.3f, 20f),
                            color = colorHex,
                            intensity = j.optFloat("intensity", 0.55f).coerceIn(0f, 2f),
                            softness = j.optFloat("softness", 1.6f).coerceIn(0.4f, 4f)
                        )
                        val mesh = ProceduralLandscapeEngine.generateLightBeamMesh(beam)
                        nodes.add(
                            SceneNode(
                                name = name,
                                nodeType = NodeType.MESH,
                                primitiveKind = PrimitiveKind.CUSTOM,
                                transform = Transform3D(
                                    position = Vec3(0f, 8.5f, 0f),
                                    rotation = Vec3(0f, 0f, -18f)
                                ),
                                mesh = mesh,
                                material = MaterialData(
                                    name = "$name GodRay",
                                    baseColor = colorHex,
                                    roughness = 1.0f,
                                    metallic = 0.0f,
                                    unlit = true,
                                    cullMode = CullMode.NONE
                                ),
                                castShadow = false,
                                lightBeam = beam
                            )
                        )
                        createdNodes++
                    }

                    "add_particles" -> {
                        val name = j.optString("name", "Particles").trim().ifBlank { uniqueName("Particles") }
                        val preset = AmbientParticlePreset.fromString(j.optString("preset", "DUST"))
                        val data = AmbientParticleData(
                            preset = preset,
                            count = j.optInt("count", 80).coerceIn(1, AmbientParticleSystem.MAX_AMBIENT_PARTICLES),
                            area = j.optFloat("area", 12f).coerceIn(2f, 50f),
                            speed = j.optFloat("speed", 1.0f).coerceIn(0.1f, 5f),
                            seed = j.optInt("seed", 11),
                            color = preset.defaultColorHex
                        )
                        nodes.add(
                            SceneNode(
                                name = name,
                                nodeType = NodeType.MESH,
                                primitiveKind = PrimitiveKind.CUSTOM,
                                transform = Transform3D(position = Vec3(0f, 0f, 0f)),
                                material = MaterialData(
                                    name = "$name Particles",
                                    baseColor = data.color,
                                    roughness = 0.65f,
                                    metallic = 0f,
                                    emissionColor = data.color,
                                    emissionStrength = if (preset == AmbientParticlePreset.FIREFLIES) 1.6f else 0.15f
                                ),
                                castShadow = false,
                                ambientParticles = data
                            )
                        )
                        createdNodes++
                    }

                    "set_keyframe_easing" -> {
                        val idx = findNodeIndex(j.optString("name", ""))
                        if (idx >= 0) {
                            val nodeId = nodes[idx].id
                            val frame = j.optInt("frame", 0).coerceIn(0, 18_000)
                            val curve = EasingCurve.fromString(j.optString("easing", "EASE_IN_OUT"))
                            val legacyInterp = when (curve) {
                                EasingCurve.LINEAR -> InterpolationType.LINEAR
                                EasingCurve.BOUNCE -> InterpolationType.BOUNCE
                                EasingCurve.ELASTIC -> InterpolationType.ELASTIC
                                else -> InterpolationType.EASE_IN_OUT
                            }
                            for (k in keyframes.indices) {
                                val kf = keyframes[k]
                                if (kf.targetNodeId == nodeId && kf.frame == frame) {
                                    keyframes[k] = kf.copy(easing = curve, interpolation = legacyInterp)
                                }
                            }
                        }
                    }

                    "animate_sway" -> {
                        val idx = findNodeIndex(j.optString("name", ""))
                        if (idx >= 0) {
                            val n = nodes[idx]
                            val axis = j.optString("axis", "Z").trim().uppercase().let {
                                if (it == "X" || it == "Y" || it == "Z") it else "Z"
                            }
                            val amp = j.optFloat("amplitude_deg", 6f).coerceIn(0f, 60f)
                            val spd = j.optFloat("speed", 1.5f).coerceIn(0.1f, 12f)
                            val ph = j.optFloat("phase", 0f)
                            nodes[idx] = n.copy(
                                proceduralMotion = n.proceduralMotion.copy(
                                    swayEnabled = amp > 0f,
                                    swayAxis = axis,
                                    swayAmplitudeDeg = amp,
                                    swaySpeed = spd,
                                    swayPhase = ph
                                )
                            )
                        }
                    }

                    "animate_spin" -> {
                        val idx = findNodeIndex(j.optString("name", ""))
                        if (idx >= 0) {
                            val n = nodes[idx]
                            val axis = j.optString("axis", "Y").trim().uppercase().let {
                                if (it == "X" || it == "Y" || it == "Z") it else "Y"
                            }
                            val dps = j.optFloat("deg_per_sec", 45f).coerceIn(-720f, 720f)
                            nodes[idx] = n.copy(
                                proceduralMotion = n.proceduralMotion.copy(
                                    spinEnabled = dps != 0f,
                                    spinAxis = axis,
                                    spinDegPerSec = dps
                                )
                            )
                        }
                    }

                    "animate_flicker" -> {
                        val idx = findNodeIndex(j.optString("light_name", ""))
                        if (idx >= 0) {
                            val n = nodes[idx]
                            val minI = j.optFloat("min_intensity", 0.6f).coerceIn(0.05f, 3f)
                            val maxI = j.optFloat("max_intensity", 1.2f).coerceIn(0.05f, 3f)
                            val spd = j.optFloat("speed", 6f).coerceIn(0.5f, 24f)
                            val seed = j.optInt("seed", 3)
                            nodes[idx] = n.copy(
                                proceduralMotion = n.proceduralMotion.copy(
                                    flickerEnabled = true,
                                    flickerMinIntensity = minI,
                                    flickerMaxIntensity = maxI,
                                    flickerSpeed = spd,
                                    flickerSeed = seed
                                )
                            )
                        }
                    }

                    // --- Phase 3: Open-World PCG Biome Scatter, Dynamic Weather, Heightmap + Carve, Cull Distance & Terrain-Follow ---
                    "import_heightmap_terrain" -> {
                        val name = j.optString("name", "Heightmap_Terrain").trim().ifBlank { uniqueName("Heightmap_Terrain") }
                        val imagePath = j.optString("image_path", "").trim()
                        val size = j.optFloat("size", 30f).coerceIn(6f, 80f)
                        val height = j.optFloat("height", 8f).coerceIn(0.5f, 30f)
                        val loadedMesh = if (imagePath.isNotEmpty()) {
                            ProceduralLandscapeEngine.generateFromHeightmapFile(
                                imagePath = imagePath,
                                size = size,
                                heightScale = height,
                                gridSize = 48
                            )
                        } else null
                        val cfg = LandscapeConfig(
                            preset = LandscapePreset.ALPINE,
                            gridSize = 48,
                            size = size,
                            heightScale = height,
                            heightmapPath = imagePath.ifEmpty { null }
                        )
                        val mesh = loadedMesh ?: ProceduralLandscapeEngine.generateLandscapeMesh(cfg)
                        nodes.add(
                            SceneNode(
                                name = name,
                                nodeType = NodeType.MESH,
                                primitiveKind = PrimitiveKind.CUSTOM,
                                mesh = mesh,
                                material = MaterialData(
                                    name = "$name Terrain",
                                    baseColor = 0xFFFFFFFF,
                                    roughness = 0.88f,
                                    metallic = 0.02f
                                ),
                                landscapeConfig = cfg
                            )
                        )
                        createdNodes++
                    }

                    "carve_terrain_path" -> {
                        val tIdx = findNodeIndex(j.optString("terrain_name", ""))
                        if (tIdx >= 0) {
                            val n = nodes[tIdx]
                            n.mesh?.let { m ->
                                val width = j.optFloat("width", 3.0f).coerceIn(0.4f, 20f)
                                val depth = j.optFloat("depth", 1.2f).coerceIn(0f, 12f)
                                val valleySmooth = j.optFloat("valley_smooth", 0.45f).coerceIn(0f, 1f)
                                val seed = j.optInt("seed", 7)
                                val cfg = (n.landscapeConfig ?: LandscapeConfig()).copy(
                                    pathWidth = width,
                                    pathDepth = depth,
                                    valleySmooth = valleySmooth,
                                    pathSeed = seed
                                )
                                val carved = ProceduralLandscapeEngine.carveTerrainPath(
                                    mesh = m,
                                    width = width,
                                    depth = depth,
                                    valleySmooth = valleySmooth,
                                    seed = seed,
                                    snowLine = cfg.snowLine,
                                    cliffSlope = cfg.cliffSlope,
                                    seaLevel = cfg.seaLevel,
                                    preset = cfg.preset
                                )
                                nodes[tIdx] = n.copy(mesh = carved, landscapeConfig = cfg, sharedMeshId = null)
                            }
                        }
                    }

                    "scatter_on_terrain" -> {
                        val tIdx = findNodeIndex(j.optString("terrain_name", ""))
                        val sIdx = findNodeIndex(j.optString("source_name", ""))
                        if (tIdx >= 0 && sIdx >= 0 && tIdx != sIdx) {
                            val terrainNode = nodes[tIdx]
                            val sourceNode = nodes[sIdx]
                            val layerName = j.optString("layer_name", "Scatter").trim().ifEmpty {
                                if (activeLayer != "Default") activeLayer else "Scatter"
                            }
                            val result = TerrainScatterEngine.scatterOnTerrain(
                                terrainNode = terrainNode,
                                sourceNode = sourceNode,
                                config = TerrainScatterEngine.ScatterConfig(
                                    count = j.optInt("count", 60).coerceIn(1, TerrainScatterEngine.MAX_SCATTER_COUNT),
                                    minHeight = j.optFloat("min_height", 0.05f),
                                    maxHeight = j.optFloat("max_height", 0.65f),
                                    maxSlopeDeg = j.optFloat("max_slope_deg", 28f),
                                    minScale = j.optFloat("min_scale", 0.8f),
                                    maxScale = j.optFloat("max_scale", 1.35f),
                                    alignToNormal = j.optBoolean("align_to_normal", false),
                                    seed = j.optInt("seed", 42),
                                    layerName = layerName
                                )
                            )
                            nodes[sIdx] = result.updatedSourceNode
                            nodes.addAll(result.scatteredNodes)
                            createdNodes += result.scatteredNodes.size
                        }
                    }

                    "set_weather_preset" -> {
                        val preset = WeatherPreset.fromString(j.optString("preset", "SNOWY_ALPS"))
                        val intensity = j.optFloat("intensity", 0.8f).coerceIn(0f, 1f)
                        val tempDoc = scene.copy(
                            nodes = nodes.toList(),
                            backdropPreset = backdropPreset,
                            skyConfig = skyConfig,
                            hiddenLayers = hiddenLayers.toSet()
                        )
                        val applied = WeatherController.applyWeatherPreset(tempDoc, preset, intensity)
                        nodes.clear()
                        nodes.addAll(applied.nodes)
                        backdropPreset = applied.backdropPreset
                        skyConfig = applied.skyConfig
                        hiddenLayers.clear()
                        hiddenLayers.addAll(applied.hiddenLayers)
                    }

                    "set_cull_distance" -> {
                        val layer = j.optString("layer_name", "").trim()
                        val maxDist = j.optFloat("max_distance", 45f).coerceIn(0f, 200f)
                        if (layer.isNotEmpty()) {
                            for (k in nodes.indices) {
                                if (nodes[k].layerName.equals(layer, ignoreCase = true) ||
                                    nodes[k].name.equals(layer, ignoreCase = true)
                                ) {
                                    nodes[k] = nodes[k].copy(cullDistance = maxDist)
                                }
                            }
                        }
                    }

                    "animate_terrain_follow" -> {
                        val objIdx = findNodeIndex(j.optString("object_name", ""))
                        val tIdx = findNodeIndex(j.optString("terrain_name", ""))
                        if (objIdx >= 0 && tIdx >= 0 && objIdx != tIdx) {
                            val node = nodes[objIdx]
                            val terrain = nodes[tIdx]
                            val sf = j.optInt("start_frame", 0).coerceIn(0, 18_000)
                            val ef = j.optInt("end_frame", 90).coerceIn(sf + 1, 18_000)
                            if (ef > totalFrames) totalFrames = ef
                            val generated = TerrainScatterEngine.buildTerrainFollowKeyframes(
                                node = node,
                                terrainNode = terrain,
                                startX = j.optFloat("start_x", -8f),
                                startZ = j.optFloat("start_z", -8f),
                                endX = j.optFloat("end_x", 8f),
                                endZ = j.optFloat("end_z", 8f),
                                startFrame = sf,
                                endFrame = ef,
                                alignSlope = j.optBoolean("align_slope", true)
                            )
                            val framesReplaced = generated.map { it.frame }.toSet()
                            keyframes.removeAll { kf ->
                                kf.targetNodeId == node.id &&
                                    kf.targetBoneId == null &&
                                    kf.frame in framesReplaced &&
                                    (kf.property == KeyframeProperty.POSITION || kf.property == KeyframeProperty.ROTATION)
                            }
                            keyframes.addAll(generated)
                            // Also place node at start sample so frame 0 preview matches immediately
                            generated.firstOrNull { it.property == KeyframeProperty.POSITION }?.let { pKf ->
                                val rKf = generated.firstOrNull { it.property == KeyframeProperty.ROTATION && it.frame == pKf.frame }
                                nodes[objIdx] = node.copy(
                                    transform = node.transform.copy(
                                        position = pKf.vec3Value,
                                        rotation = rKf?.vec3Value ?: node.transform.rotation
                                    )
                                )
                            }
                        }
                    }

                    "auto_rig_mesh" -> {
                        val meshKey = j.optString("mesh_name", "").ifBlank { j.optString("name", "") }
                        val idx = findNodeIndex(meshKey)
                        if (idx >= 0) {
                            val node = nodes[idx]
                            if (node.mesh != null) {
                                val tmpl = AutoRigTemplate.fromString(j.optString("template", "HUMAN"))
                                nodes[idx] = AutoRigEngine.autoRigNode(node, tmpl, voxelRes = 40)
                                commandLogs += "Auto-rigged '${node.name}' as ${tmpl.label} (${nodes[idx].skeleton?.bones?.size ?: 0} bones, GVB + DQS)"
                            }
                        }
                    }

                    "list_bones" -> {
                        val nodeKey = j.optString("node_name", "").ifBlank { j.optString("name", "") }
                        val idx = findNodeIndex(nodeKey)
                        if (idx >= 0) {
                            val node = nodes[idx]
                            val skel = node.skeleton
                            if (skel != null && skel.bones.isNotEmpty()) {
                                val summary = skel.bones.joinToString(", ") { it.name }
                                commandLogs += "Bones of '${node.name}' (${skel.bones.size}): $summary"
                            } else {
                                commandLogs += "Node '${node.name}' has no skeleton."
                            }
                        }
                    }

                    "reset_pose" -> {
                        val nodeKey = j.optString("node_name", "").ifBlank { j.optString("name", "") }
                        val idx = findNodeIndex(nodeKey)
                        if (idx >= 0) {
                            val node = nodes[idx]
                            val skel = node.skeleton
                            if (skel != null && skel.bones.isNotEmpty()) {
                                val frame = j.optInt("frame", 0).coerceIn(0, 18_000)
                                for (bone in skel.bones) {
                                    upsertVec3Keyframe(
                                        nodeId = node.id,
                                        frame = frame,
                                        property = KeyframeProperty.BONE_ROTATION,
                                        value = Vec3.ZERO,
                                        interp = InterpolationType.EASE_IN_OUT,
                                        boneId = bone.id
                                    )
                                }
                                if (frame == 0) {
                                    nodes[idx] = node.copy(
                                        skeleton = skel.copy(
                                            bones = skel.bones.map { it.copy(poseRotation = Vec3.ZERO) }
                                        )
                                    )
                                }
                            }
                        }
                    }

                    "attach_to_bone" -> {
                        val propIdx = findNodeIndex(j.optString("prop_name", ""))
                        val charIdx = findNodeIndex(j.optString("char_name", ""))
                        if (propIdx >= 0 && charIdx >= 0 && propIdx != charIdx) {
                            val charNode = nodes[charIdx]
                            val rawBone = j.optString("bone_name", "RightHand")
                            val resolvedBone = charNode.skeleton?.findBone(rawBone)?.name ?: rawBone
                            val offset = Vec3(
                                j.optFloat("ox", 0f),
                                j.optFloat("oy", 0f),
                                j.optFloat("oz", 0f)
                            )
                            nodes[propIdx] = nodes[propIdx].copy(
                                attachedToNodeId = charNode.id,
                                attachedBoneName = resolvedBone,
                                socketOffsetPos = offset
                            )
                        }
                    }

                    "animate_bone_wave" -> {
                        val nodeKey = j.optString("node_name", "").ifBlank { j.optString("name", "") }
                        val idx = findNodeIndex(nodeKey)
                        if (idx >= 0) {
                            val node = nodes[idx]
                            val sf = j.optInt("start_frame", 0).coerceIn(0, 18_000)
                            val ef = j.optInt("end_frame", 90).coerceIn(sf + 2, 18_000)
                            if (ef > totalFrames) totalFrames = ef
                            val generated = CreatureMotionEngine.animateBoneWave(
                                node = node,
                                bonePrefix = j.optString("bone_prefix", "Spine"),
                                axis = j.optString("axis", "Y"),
                                amplitudeDeg = j.optFloat("amplitude_deg", 18f),
                                speed = j.optFloat("speed", 1.5f),
                                phaseLag = j.optFloat("phase_lag", 0.6f),
                                startFrame = sf,
                                endFrame = ef,
                                fps = fps
                            )
                            val merged = CreatureMotionEngine.mergeBoneKeyframes(keyframes, generated)
                            keyframes.clear()
                            keyframes.addAll(merged)
                        }
                    }

                    "animate_wing_flap" -> {
                        val nodeKey = j.optString("node_name", "").ifBlank { j.optString("name", "") }
                        val idx = findNodeIndex(nodeKey)
                        if (idx >= 0) {
                            val node = nodes[idx]
                            val sf = j.optInt("start_frame", 0).coerceIn(0, 18_000)
                            val ef = j.optInt("end_frame", 90).coerceIn(sf + 2, 18_000)
                            if (ef > totalFrames) totalFrames = ef
                            val generated = CreatureMotionEngine.animateWingFlap(
                                node = node,
                                leftPrefix = j.optString("left_prefix", "L_Wing"),
                                rightPrefix = j.optString("right_prefix", "R_Wing"),
                                amplitudeDeg = j.optFloat("amplitude_deg", 35f),
                                speed = j.optFloat("speed", 2.0f),
                                startFrame = sf,
                                endFrame = ef,
                                fps = fps
                            )
                            val merged = CreatureMotionEngine.mergeBoneKeyframes(keyframes, generated)
                            keyframes.clear()
                            keyframes.addAll(merged)
                        }
                    }

                    "animate_quadruped_walk" -> {
                        val nodeKey = j.optString("node_name", "").ifBlank { j.optString("name", "") }
                        val idx = findNodeIndex(nodeKey)
                        if (idx >= 0) {
                            val node = nodes[idx]
                            val sf = j.optInt("start_frame", 0).coerceIn(0, 18_000)
                            val ef = j.optInt("end_frame", 90).coerceIn(sf + 2, 18_000)
                            if (ef > totalFrames) totalFrames = ef
                            val generated = CreatureMotionEngine.animateQuadrupedWalk(
                                node = node,
                                speed = j.optFloat("speed", 1.0f),
                                strideDeg = j.optFloat("stride_deg", 24f),
                                bodyWeight = j.optFloat("body_weight", 0.5f),
                                startFrame = sf,
                                endFrame = ef,
                                fps = fps
                            )
                            val merged = CreatureMotionEngine.mergeBoneKeyframes(keyframes, generated)
                            keyframes.clear()
                            keyframes.addAll(merged)
                        }
                    }

                    "add_water_lake" -> {
                        val name = j.optString("name", "Water_Lake").ifBlank { "Water_Lake" }
                        val width = j.optFloat("width", 20f)
                        val length = j.optFloat("length", 20f)
                        val y = j.optFloat("y", 0f)
                        val waveSpeed = j.optFloat("wave_speed", 1.0f)
                        val deepColorHex = j.optString("deep_color_hex", "#0E4D64")
                        val lakeNode = SurfaceFoliageEngine.createWaterLakeNode(
                            name = name,
                            width = width,
                            length = length,
                            y = y,
                            waveSpeed = waveSpeed,
                            deepColorHex = deepColorHex
                        )
                        nodes.add(lakeNode)
                        createdNodes++
                    }

                    "scatter_on_mesh" -> {
                        val targetName = j.optString("target_mesh", "")
                        val sourceName = j.optString("source_prop", "")
                        val count = j.optInt("count", 40)
                        val mode = SurfaceScatterMode.fromString(j.optString("mode", "TOP_MOSS"))
                        val minScale = j.optFloat("min_scale", 0.6f)
                        val maxScale = j.optFloat("max_scale", 1.2f)
                        val seed = j.optInt("seed", 42)
                        val targetIdx = findNodeIndex(targetName)
                        val sourceIdx = findNodeIndex(sourceName)
                        if (targetIdx >= 0 && sourceIdx >= 0) {
                            val spawned = SurfaceFoliageEngine.scatterOnMesh(
                                targetNode = nodes[targetIdx],
                                sourcePropNode = nodes[sourceIdx],
                                count = count,
                                mode = mode,
                                minScale = minScale,
                                maxScale = maxScale,
                                seed = seed
                            )
                            nodes.addAll(spawned)
                            createdNodes += spawned.size
                        }
                    }

                    "add_hanging_vines" -> {
                        val targetName = j.optString("target_mesh", "")
                        val count = j.optInt("count", 24)
                        val minLength = j.optFloat("min_length", 0.8f)
                        val maxLength = j.optFloat("max_length", 2.4f)
                        val seed = j.optInt("seed", 17)
                        val targetIdx = findNodeIndex(targetName)
                        if (targetIdx >= 0) {
                            val vineNode = SurfaceFoliageEngine.addHangingVines(
                                targetNode = nodes[targetIdx],
                                count = count,
                                minLength = minLength,
                                maxLength = maxLength,
                                seed = seed
                            )
                            nodes.add(vineNode)
                            createdNodes++
                        }
                    }

                    "set_real_height" -> {
                        val name = j.optString("name", "")
                        val targetHeight = j.optFloat("target_height_meters", 1.75f)
                        val idx = findNodeIndex(name)
                        if (idx >= 0) {
                            nodes[idx] = SurfaceFoliageEngine.setRealHeight(nodes[idx], targetHeight)
                        }
                    }

                    "set_cinematic_vignette" -> {
                        val strength = j.optFloat("strength", 0.35f).coerceIn(0f, 1f)
                        skyConfig = skyConfig.copy(vignetteStrength = strength)
                    }

                    // ---------- Phase 4C: 10-Style Locomotion Director, Walk-to-Target, Smart Interactions, Duel & Crowd Surround ----------

                    "set_locomotion_style" -> {
                        val name = j.optString("name", "")
                        val style = LocomotionStyle.fromString(j.optString("style", "NORMAL"))
                        val speed = j.optFloat("speed", 1.0f).coerceIn(ActionLocomotionEngine.MIN_SPEED, ActionLocomotionEngine.MAX_SPEED)
                        val blendFrames = j.optInt("blend_frames", 10).coerceIn(ActionLocomotionEngine.MIN_BLEND_FRAMES, ActionLocomotionEngine.MAX_BLEND_FRAMES)
                        val idx = findNodeIndex(name)
                        if (idx >= 0) {
                            val existingCfg = nodes[idx].locomotionConfig
                            nodes[idx] = nodes[idx].copy(
                                locomotionConfig = LocomotionConfig(
                                    style = style,
                                    speed = speed,
                                    blendFrames = blendFrames,
                                    startFrame = scene.timeline.currentFrame.toInt().coerceAtLeast(0),
                                    previousStyle = existingCfg?.takeIf { it.enabled && it.style != style }?.style,
                                    enabled = true
                                )
                            )
                        }
                    }

                    "walk_to_target" -> {
                        val name = j.optString("name", "")
                        val targetX = j.optFloat("target_x", 0f)
                        val targetZ = j.optFloat("target_z", 0f)
                        val style = LocomotionStyle.fromString(j.optString("style", "NORMAL"))
                        val startFrame = j.optInt("start_frame", 0).coerceIn(0, 5990)
                        val endFrame = j.optInt("end_frame", 90).coerceIn(startFrame + 2, 18_000)
                        val idx = findNodeIndex(name)
                        if (idx >= 0) {
                            if (endFrame > totalFrames) totalFrames = endFrame
                            val liveScene = scene.copy(nodes = nodes)
                            val walkRes = ActionLocomotionEngine.generateWalkToTarget(
                                node = nodes[idx],
                                targetX = targetX,
                                targetZ = targetZ,
                                style = style,
                                startFrame = startFrame,
                                endFrame = endFrame,
                                scene = liveScene,
                                fps = fps
                            )
                            val merged = ActionLocomotionEngine.mergeKeyframes(keyframes, walkRes.keyframes)
                            keyframes.clear()
                            keyframes.addAll(merged)
                        }
                    }

                    "interact_with_object" -> {
                        val charName = j.optString("character", "")
                        val propName = j.optString("prop", "")
                        val action = InteractionAction.fromString(j.optString("action", "WALK_SIT"))
                        val startFrame = j.optInt("start_frame", 0).coerceIn(0, 5950)
                        val charIdx = findNodeIndex(charName)
                        if (charIdx >= 0) {
                            val propIdx = if (propName.isNotBlank()) findNodeIndex(propName) else -1
                            val propNode = if (propIdx >= 0) nodes[propIdx] else null
                            val liveScene = scene.copy(nodes = nodes)
                            val res = ActionChoreographyEngine.choreographInteraction(
                                character = nodes[charIdx],
                                prop = propNode,
                                action = action,
                                startFrame = startFrame,
                                scene = liveScene,
                                fps = fps
                            )
                            if (res.endFrame > totalFrames) totalFrames = res.endFrame.coerceAtMost(18_000)
                            res.updatedNodes.forEach { (id, updated) ->
                                val uIdx = nodes.indexOfFirst { it.id == id }
                                if (uIdx >= 0) nodes[uIdx] = updated
                            }
                            val merged = ActionLocomotionEngine.mergeKeyframes(keyframes, res.keyframes)
                            keyframes.clear()
                            keyframes.addAll(merged)
                        }
                    }

                    "choreograph_duel" -> {
                        val aName = j.optString("fighter_a", "")
                        val bName = j.optString("fighter_b", "")
                        val style = DuelStyle.fromString(j.optString("style", "SINGLE_SWORD"))
                        val startFrame = j.optInt("start_frame", 0).coerceIn(0, 5900)
                        val slowmoImpact = j.optBoolean("slowmo_impact", true)
                        val aIdx = findNodeIndex(aName)
                        val bIdx = findNodeIndex(bName)
                        if (aIdx >= 0 && bIdx >= 0 && aIdx != bIdx) {
                            val liveScene = scene.copy(nodes = nodes)
                            val res = ActionChoreographyEngine.choreographDuel(
                                fighterA = nodes[aIdx],
                                fighterB = nodes[bIdx],
                                style = style,
                                startFrame = startFrame,
                                slowmoImpact = slowmoImpact,
                                scene = liveScene,
                                fps = fps
                            )
                            if (res.endFrame > totalFrames) totalFrames = res.endFrame.coerceAtMost(18_000)
                            val merged = ActionLocomotionEngine.mergeKeyframes(keyframes, res.keyframes)
                            keyframes.clear()
                            keyframes.addAll(merged)
                        }
                    }

                    "choreograph_crowd_surround" -> {
                        val heroName = j.optString("hero", "")
                        val attackersCsv = j.optString("attackers_csv", "")
                        val radius = j.optFloat("radius", 3.0f).coerceIn(1.5f, 20f)
                        val startFrame = j.optInt("start_frame", 0).coerceIn(0, 5800)
                        val heroIdx = findNodeIndex(heroName)
                        if (heroIdx >= 0) {
                            val attackerNodes = attackersCsv
                                .split(",")
                                .map { it.trim() }
                                .filter { it.isNotEmpty() }
                                .mapNotNull { aName ->
                                    val ai = findNodeIndex(aName)
                                    if (ai >= 0 && ai != heroIdx) nodes[ai] else null
                                }
                            val liveScene = scene.copy(nodes = nodes)
                            val res = ActionChoreographyEngine.choreographCrowdSurround(
                                hero = nodes[heroIdx],
                                attackers = attackerNodes,
                                radius = radius,
                                startFrame = startFrame,
                                scene = liveScene,
                                fps = fps
                            )
                            if (res.endFrame > totalFrames) totalFrames = res.endFrame.coerceAtMost(18_000)
                            val merged = ActionLocomotionEngine.mergeKeyframes(keyframes, res.keyframes)
                            keyframes.clear()
                            keyframes.addAll(merged)
                        }
                    }

                    "set_toon_shader" -> {
                        val idx = findNodeIndex(j.optString("name", ""))
                        if (idx >= 0) {
                            val enabled = j.optBoolean("enabled", true)
                            val steps = j.optInt("steps", 3).coerceIn(2, 4)
                            val outlineW = j.optFloat("outline_width", 0.015f).coerceIn(0f, 0.08f)
                            val rimStr = j.optFloat("rim_strength", 0.4f).coerceIn(0f, 1.5f)
                            val smoothFace = j.optBoolean("smooth_face_normals", true)
                            val cur = nodes[idx]
                            val updatedMesh = if (enabled && smoothFace && cur.mesh != null) {
                                FacialExpressionEngine.applySmoothFaceNormals(cur.mesh)
                            } else {
                                cur.mesh
                            }
                            nodes[idx] = cur.copy(
                                mesh = updatedMesh,
                                material = cur.material.copy(
                                    shaderStyle = if (enabled) "TOON" else "PBR",
                                    toonSteps = steps,
                                    toonOutlineWidth = outlineW,
                                    toonRimStrength = rimStr,
                                    smoothFaceNormals = enabled && smoothFace
                                )
                            )
                        }
                    }

                    "create_hair_strand" -> {
                        val targetName = j.optString("target_head", "").trim()
                        val targetIdx = if (targetName.isNotEmpty()) findNodeIndex(targetName) else -1
                        val targetNode = if (targetIdx >= 0) nodes[targetIdx] else null
                        val style = HairPreset.fromString(j.optString("style", "PONYTAIL"))
                        val count = j.optInt("count", 8).coerceIn(3, 24)
                        val length = j.optFloat("length", 0.45f).coerceIn(0.12f, 1.40f)
                        val taper = j.optFloat("taper", 0.15f).coerceIn(0.02f, 0.85f)
                        val colorHex = parseColorHex(j.optString("color", "#2B1D14"))
                        val hairNode = HairBuilderEngine.createHairStrandNode(
                            targetHead = targetNode,
                            style = style,
                            count = count,
                            length = length,
                            taper = taper,
                            colorHex = colorHex
                        )
                        nodes.add(hairNode)
                        createdNodes++
                    }

                    "fit_and_transfer_weights" -> {
                        val outfitIdx = findNodeIndex(j.optString("outfit_name", ""))
                        val bodyIdx = findNodeIndex(j.optString("body_name", ""))
                        if (outfitIdx >= 0 && bodyIdx >= 0 && outfitIdx != bodyIdx) {
                            val offset = j.optFloat("offset", 0.012f).coerceIn(0f, 0.15f)
                            val thickness = j.optFloat("thickness", 0.008f).coerceIn(0f, 0.08f)
                            nodes[outfitIdx] = OutfitWeightTransferEngine.fitAndTransferWeights(
                                outfit = nodes[outfitIdx],
                                body = nodes[bodyIdx],
                                offset = offset,
                                thickness = thickness
                            )
                        }
                    }

                    "add_spring_bone" -> {
                        val idx = findNodeIndex(j.optString("node_name", ""))
                        if (idx >= 0) {
                            val boneName = j.optString("bone_name", "").trim().ifEmpty { "Hair_Root" }
                            val stiff = j.optFloat("stiffness", 0.45f).coerceIn(0.05f, 1.0f)
                            val damp = j.optFloat("damping", 0.25f).coerceIn(0.05f, 1.0f)
                            val grav = j.optFloat("gravity", 0.3f).coerceIn(0f, 1.5f)
                            val cur = nodes[idx]
                            val filtered = cur.springBones.filterNot { it.boneName.equals(boneName, ignoreCase = true) }
                            nodes[idx] = cur.copy(
                                springBones = filtered + SpringBoneConfig(
                                    boneName = boneName,
                                    stiffness = stiff,
                                    damping = damp,
                                    gravity = grav
                                )
                            )
                        }
                    }

                    "set_facial_expression" -> {
                        val idx = findNodeIndex(j.optString("node_name", ""))
                        if (idx >= 0) {
                            val preset = FacialExpressionPreset.fromString(j.optString("preset", "SMILE"))
                            val weight = j.optFloat("weight", 1.0f).coerceIn(0f, 1.0f)
                            val autoBlink = j.optBoolean("auto_blink", true)
                            nodes[idx] = nodes[idx].copy(
                                facialExpression = FacialExpressionConfig(
                                    preset = preset,
                                    weight = weight,
                                    autoBlink = autoBlink
                                )
                            )
                        }
                    }

                    "set_color_grading" -> {
                        val preset = ColorGradingPreset.fromString(j.optString("preset", "NEUTRAL"))
                        val rawExp = j.optFloat("exposure", 0.0f)
                        val rawCon = j.optFloat("contrast", 1.0f)
                        val rawSat = j.optFloat("saturation", 1.0f)
                        val rawTemp = j.optFloat("temperature", 0.0f)
                        val slidersAtDefault = kotlin.math.abs(rawExp) < 0.001f &&
                            kotlin.math.abs(rawCon - 1.0f) < 0.001f &&
                            kotlin.math.abs(rawSat - 1.0f) < 0.001f &&
                            kotlin.math.abs(rawTemp) < 0.001f
                        val newGrade = if (preset != ColorGradingPreset.NEUTRAL && slidersAtDefault) {
                            ColorGradingConfig.fromPreset(preset)
                        } else {
                            ColorGradingConfig(
                                preset = preset,
                                exposure = rawExp,
                                contrast = rawCon,
                                saturation = rawSat,
                                temperature = rawTemp
                            ).clamped()
                        }
                        skyConfig = skyConfig.copy(colorGrading = newGrade)
                    }

                    // ---------- Phase 5: Unified AI Telemetry, Vault Spawning & Modular 3D Modeling (9 new) ----------

                    "get_scene_summary" -> {
                        val childrenByParent = nodes.filter { it.parentId != null }.groupBy { it.parentId!! }
                        val roots = nodes.filter { it.parentId == null }
                        val sb = StringBuilder()
                        sb.appendLine("SCENE_ROOT_TREE nodes=${nodes.size} roots=${roots.size} fps=$fps frames=$totalFrames lights=${nodes.count { it.nodeType == NodeType.LIGHT }} cams=${nodes.count { it.nodeType == NodeType.CAMERA }}")
                        for (r in roots.take(40)) {
                            val kindTag = when (r.nodeType) {
                                NodeType.GROUP -> "group"
                                NodeType.CAMERA -> "cam"
                                NodeType.LIGHT -> "light"
                                else -> "mesh"
                            }
                            val p = r.transform.position
                            val cCount = childrenByParent[r.id]?.size ?: 0
                            val childSuffix = if (cCount > 0) " children=$cCount" else ""
                            sb.appendLine("${r.name} [$kindTag] pos=(${"%.2f".format(p.x)},${"%.2f".format(p.y)},${"%.2f".format(p.z)})$childSuffix")
                        }
                        if (roots.size > 40) sb.appendLine("... +${roots.size - 40} more roots")
                        commandLogs.add(sb.toString().trimEnd())
                    }

                    "spawn_vault_asset" -> {
                        val assetName = j.optString("asset_name", "").trim()
                        val customName = j.optString("node_name", "").trim()
                        val x = j.optFloat("x", 0f)
                        val y = j.optFloat("y", 0f)
                        val z = j.optFloat("z", 0f)
                        val sc = j.optFloat("scale", 1f).coerceIn(0.05f, 50f)

                        val matched = vaultAssets.firstOrNull { it.name.equals(assetName, ignoreCase = true) }
                            ?: vaultAssets.firstOrNull { it.name.contains(assetName, ignoreCase = true) }

                        val loadedNode: SceneNode? = matched?.serializedNodePath?.let { path ->
                            val f = File(path)
                            if (f.exists()) {
                                runCatching {
                                    SceneSerializer.deserializeNode(JSONObject(f.readText()))
                                }.getOrNull()
                            } else {
                                null
                            }
                        }

                        val finalName = customName.ifBlank { matched?.name ?: assetName.ifBlank { "Vault_Asset" } }
                        val spawned: SceneNode = if (loadedNode != null) {
                            loadedNode.copy(
                                id = UUID.randomUUID().toString(),
                                name = finalName,
                                transform = loadedNode.transform.copy(
                                    position = Vec3(x, y, z),
                                    scale = Vec3(
                                        loadedNode.transform.scale.x * sc,
                                        loadedNode.transform.scale.y * sc,
                                        loadedNode.transform.scale.z * sc
                                    )
                                ),
                                sourceFormat = loadedNode.sourceFormat ?: matched.sourceFormat.ifBlank { "VAULT" }
                            )
                        } else {
                            val isChar = matched?.assetCategory?.contains("CHARACTER", ignoreCase = true) == true
                            if (isChar) {
                                val builtChar = CharacterMeshBuilder.buildRiggedCharacterNode(
                                    buildCharacterSpec(finalName, "desi_hero")
                                )
                                builtChar.copy(
                                    transform = Transform3D(
                                        position = Vec3(x, y, z),
                                        scale = Vec3(sc, sc, sc)
                                    ),
                                    sourceFormat = matched.sourceFormat.ifBlank { "VAULT" }
                                )
                            } else {
                                SceneNode(
                                    name = finalName,
                                    nodeType = NodeType.MESH,
                                    mesh = PrimitiveMeshFactory.createCube(1f),
                                    material = MaterialData(name = "$finalName Mat", baseColor = 0xFF38BDF8),
                                    transform = Transform3D(
                                        position = Vec3(x, y, z),
                                        scale = Vec3(sc, sc, sc)
                                    ),
                                    sourceFormat = matched?.sourceFormat?.ifBlank { "VAULT" } ?: "VAULT"
                                )
                            }
                        }
                        nodes.add(spawned)
                        createdNodes++
                        commandLogs.add("Spawned vault asset '$finalName' at (${String.format(Locale.US, "%.2f", x)}, ${String.format(Locale.US, "%.2f", y)}, ${String.format(Locale.US, "%.2f", z)})")
                    }

                    "add_camera_shot" -> {
                        val startFrame = j.optInt("start_frame", 0).coerceIn(0, 18_000)
                        val endFrame = j.optInt("end_frame", startFrame + 60).coerceIn(startFrame, 18_000)
                        val cx = j.optFloat("cam_x", 0f)
                        val cy = j.optFloat("cam_y", 2f)
                        val cz = j.optFloat("cam_z", 6f)
                        val tx = j.optFloat("target_x", 0f)
                        val ty = j.optFloat("target_y", 1f)
                        val tz = j.optFloat("target_z", 0f)
                        val fov = j.optFloat("fov", 45f).coerceIn(15f, 110f)

                        val dx = tx - cx
                        val dy = ty - cy
                        val dz = tz - cz
                        val horizDist = hypot(dx.toDouble(), dz.toDouble()).toFloat().coerceAtLeast(1e-4f)
                        val yawDeg = (atan2(dx.toDouble(), -dz.toDouble()) * 180.0 / PI).toFloat()
                        val pitchDeg = (atan2(dy.toDouble(), horizDist.toDouble()) * 180.0 / PI).toFloat()

                        val camName = "ShotCam_$startFrame"
                        val camNode = SceneNode(
                            name = camName,
                            nodeType = NodeType.CAMERA,
                            transform = Transform3D(
                                position = Vec3(cx, cy, cz),
                                rotation = Vec3(pitchDeg, yawDeg, 0f)
                            ),
                            camera = CameraData(fov = fov, isActive = startFrame == 0)
                        )
                        if (startFrame == 0) {
                            for (i in nodes.indices) {
                                val c = nodes[i].camera
                                if (c != null && c.isActive) {
                                    nodes[i] = nodes[i].copy(camera = c.copy(isActive = false))
                                }
                            }
                        }
                        nodes.add(camNode)
                        createdNodes++
                        if (endFrame > totalFrames) totalFrames = endFrame
                        cameraCuts.removeAll { it.frame == startFrame }
                        cameraCuts.add(
                            CameraCutMarker(
                                id = UUID.randomUUID().toString(),
                                frame = startFrame,
                                cameraNodeId = camNode.id,
                                blendFrames = 0,
                                label = camName
                            )
                        )
                        cameraCuts.sortBy { it.frame }
                        commandLogs.add("Added camera shot '$camName' (frames $startFrame..$endFrame, fov=${String.format(Locale.US, "%.0f", fov)})")
                    }

                    "add_loft_limb" -> {
                        val name = j.optString("name", "Loft_Limb").ifBlank { "Loft_Limb" }
                        val ringsCsv = j.optString("rings_csv", "0.0,0.12,0.10;0.5,0.08,0.07")
                        val segments = j.optInt("segments", 12).coerceIn(6, 48)
                        val mirrorX = j.optBoolean("mirror_x", false)
                        val smooth = j.optBoolean("smooth", true)
                        val color = parseColorHex(j.optString("color", "#E0AC69"))
                        val px = j.optDouble("px", 0.0).toFloat()
                        val py = j.optDouble("py", 0.0).toFloat()
                        val pz = j.optDouble("pz", 0.0).toFloat()
                        val rx = j.optDouble("rx", 0.0).toFloat()
                        val ry = j.optDouble("ry", 0.0).toFloat()
                        val rz = j.optDouble("rz", 0.0).toFloat()
                        val roughness = j.optDouble("roughness", 0.5).toFloat().coerceIn(0.02f, 1f)
                        val metallicRaw = if (j.has("metallic")) j.optDouble("metallic", 0.0) else j.optDouble("metalness", 0.0)
                        val metallic = metallicRaw.toFloat().coerceIn(0f, 1f)
                        val parentName = j.optString("parent", "").trim()
                        val parentId = if (parentName.isNotEmpty()) findNodeIndex(parentName).takeIf { it >= 0 }?.let { nodes[it].id } else null
                        val mesh = ModularAssemblyEngine.buildLoftLimbMesh(
                            ringsCsv = ringsCsv,
                            segments = segments,
                            mirrorX = mirrorX,
                            smooth = smooth
                        )
                        val pos = if (mirrorX) Vec3(-px, py, pz) else Vec3(px, py, pz)
                        val rot = if (mirrorX) Vec3(rx, -ry, -rz) else Vec3(rx, ry, rz)
                        nodes.add(
                            SceneNode(
                                name = name,
                                nodeType = NodeType.MESH,
                                parentId = parentId,
                                transform = Transform3D(position = pos, rotation = rot),
                                mesh = mesh,
                                material = MaterialData(
                                    name = "$name Mat",
                                    baseColor = color,
                                    metallic = metallic,
                                    roughness = roughness
                                )
                            )
                        )
                        createdNodes++
                    }

                    "mirror_part" -> {
                        val srcName = j.optString("source_name", "")
                        val newName = j.optString("new_name", "")
                        val axis = j.optString("axis", "X")
                        val srcIdx = findNodeIndex(srcName)
                        if (srcIdx >= 0) {
                            val mirrored = ModularAssemblyEngine.mirrorPartNode(
                                source = nodes[srcIdx],
                                newName = newName,
                                axisRaw = axis
                            )
                            nodes.add(mirrored)
                            createdNodes++
                        } else {
                            commandLogs.add("mirror_part: source node '$srcName' not found.")
                        }
                    }

                    "add_limb_between" -> {
                        val name = j.optString("name", "Limb").ifBlank { "Limb" }
                        val p1 = Vec3(j.optFloat("x1", 0f), j.optFloat("y1", 0f), j.optFloat("z1", 0f))
                        val p2 = Vec3(j.optFloat("x2", 0f), j.optFloat("y2", 0.5f), j.optFloat("z2", 0f))
                        val r1 = j.optFloat("r1", 0.08f)
                        val r2 = j.optFloat("r2", 0.06f)
                        val color = parseColorHex(j.optString("color", "#E0AC69"))
                        val limbNode = ModularAssemblyEngine.buildLimbBetweenNode(
                            name = name,
                            p1 = p1,
                            p2 = p2,
                            r1 = r1,
                            r2 = r2,
                            colorHex = color
                        )
                        nodes.add(limbNode)
                        createdNodes++
                    }

                    "get_bounds" -> {
                        val targetName = j.optString("name", "")
                        val idx = findNodeIndex(targetName)
                        if (idx >= 0) {
                            val n = nodes[idx]
                            val bounds = ProjectTelemetryBuilder.computeNodeWorldBounds(n)
                            val bMin = bounds.min
                            val bMax = bounds.max
                            val size = Vec3(bMax.x - bMin.x, bMax.y - bMin.y, bMax.z - bMin.z)
                            val ctr = Vec3((bMin.x + bMax.x) * 0.5f, (bMin.y + bMax.y) * 0.5f, (bMin.z + bMax.z) * 0.5f)
                            commandLogs.add(
                                String.format(
                                    Locale.US,
                                    "BOUNDS[%s]: min=(%.2f,%.2f,%.2f) max=(%.2f,%.2f,%.2f) size=(%.2f,%.2f,%.2f) center=(%.2f,%.2f,%.2f)",
                                    n.name,
                                    bMin.x, bMin.y, bMin.z,
                                    bMax.x, bMax.y, bMax.z,
                                    size.x, size.y, size.z,
                                    ctr.x, ctr.y, ctr.z
                                )
                            )
                        } else {
                            commandLogs.add("BOUNDS[$targetName]: node not found.")
                        }
                    }

                    "verify_assembly" -> {
                        val prefix = j.optString("prefix", "")
                        val report = ModularAssemblyEngine.verifyAssembly(nodes, prefix)
                        commandLogs.add(report.formatLog())
                    }

                    "animate_assembly" -> {
                        val prefix = j.optString("prefix", "")
                        val startFrame = j.optInt("start_frame", 0).coerceIn(0, 18_000)
                        val endFrame = j.optInt("end_frame", startFrame + 90).coerceIn(startFrame + 2, 18_000)
                        val explodeDist = j.optFloat("explode_dist", 2.5f)
                        val builtKeys = ModularAssemblyEngine.buildAssemblyExplosionKeyframes(
                            nodes = nodes,
                            prefix = prefix,
                            startFrame = startFrame,
                            endFrame = endFrame,
                            explodeDist = explodeDist
                        )
                        keyframes.addAll(builtKeys)
                        if (endFrame > totalFrames) totalFrames = endFrame
                        commandLogs.add("Animated modular assembly '$prefix' (${builtKeys.size} keyframes, frames $startFrame..$endFrame)")
                    }

                    "solve_ik" -> {
                        val targetName = j.optString("node_name", "").ifBlank { j.optString("name", "") }
                        val chainRaw = j.optString("chain", "R_ARM")
                        val tx = j.optFloat("target_x", 0f)
                        val ty = j.optFloat("target_y", 1.2f)
                        val tz = j.optFloat("target_z", 0.5f)
                        val px = j.optFloat("pole_x", 0f)
                        val py = j.optFloat("pole_y", 0f)
                        val pz = j.optFloat("pole_z", 0f)
                        val frame = j.optInt("frame", 0).coerceIn(0, 18_000)
                        val targetIdx = findNodeIndex(targetName)
                        val targetNode = if (targetIdx >= 0) nodes[targetIdx] else null
                        if (targetNode == null || targetNode.skeleton == null) {
                            commandLogs.add("SOLVE_IK[$targetName]: rigged node not found.")
                        } else {
                            val snapDoc = scene.copy(
                                nodes = nodes.toList(),
                                timeline = scene.timeline.copy(
                                    fps = fps,
                                    totalFrames = maxOf(totalFrames, frame),
                                    keyframes = keyframes.toList(),
                                    clips = clips.toList(),
                                    cameraCuts = cameraCuts.toList()
                                )
                            )
                            val (updatedDoc, res) = IkSolverEngine.applySolveIkToScene(
                                scene = snapDoc,
                                nodeId = targetNode.id,
                                chainRaw = chainRaw,
                                targetWorld = Vec3(tx, ty, tz),
                                poleWorldDir = Vec3(px, py, pz),
                                frame = frame
                            )
                            if (res != null) {
                                nodes.clear(); nodes.addAll(updatedDoc.nodes)
                                keyframes.clear(); keyframes.addAll(updatedDoc.timeline.keyframes)
                                if (updatedDoc.timeline.totalFrames > totalFrames) {
                                    totalFrames = updatedDoc.timeline.totalFrames
                                }
                                commandLogs.add(
                                    String.format(
                                        Locale.US,
                                        "SOLVE_IK[%s.%s @F%d]: %s | bones=%d | err=%.3fm%s",
                                        targetNode.name, chainRaw, frame, res.solverType,
                                        res.boneRotations.size, res.errorMeters,
                                        if (res.reachClamped) " (reach-clamped)" else ""
                                    )
                                )
                            } else {
                                commandLogs.add("SOLVE_IK[${targetNode.name}.$chainRaw]: chain not found on skeleton.")
                            }
                        }
                    }

                    "pin_limb" -> {
                        val targetName = j.optString("node_name", "").ifBlank { j.optString("name", "") }
                        val chainRaw = j.optString("chain", "L_LEG")
                        val pinX = j.optFloat("pin_x", 0f)
                        val pinY = j.optFloat("pin_y", 0f)
                        val pinZ = j.optFloat("pin_z", 0f)
                        val startFrame = j.optInt("start_frame", 0).coerceIn(0, 18_000)
                        val endFrame = j.optInt("end_frame", 60).coerceIn(startFrame, 18_000)
                        val targetIdx = findNodeIndex(targetName)
                        val targetNode = if (targetIdx >= 0) nodes[targetIdx] else null
                        if (targetNode == null || targetNode.skeleton == null) {
                            commandLogs.add("PIN_LIMB[$targetName]: rigged node not found.")
                        } else {
                            val snapDoc = scene.copy(
                                nodes = nodes.toList(),
                                timeline = scene.timeline.copy(
                                    fps = fps,
                                    totalFrames = maxOf(totalFrames, endFrame),
                                    keyframes = keyframes.toList(),
                                    clips = clips.toList(),
                                    cameraCuts = cameraCuts.toList()
                                )
                            )
                            val (updatedDoc, res) = LimbPinEngine.pinLimbAcrossRange(
                                scene = snapDoc,
                                nodeId = targetNode.id,
                                chainRaw = chainRaw,
                                pinWorld = Vec3(pinX, pinY, pinZ),
                                startFrame = startFrame,
                                endFrame = endFrame
                            )
                            if (res != null) {
                                nodes.clear(); nodes.addAll(updatedDoc.nodes)
                                keyframes.clear(); keyframes.addAll(updatedDoc.timeline.keyframes)
                                if (updatedDoc.timeline.totalFrames > totalFrames) {
                                    totalFrames = updatedDoc.timeline.totalFrames
                                }
                                commandLogs.add(
                                    String.format(
                                        Locale.US,
                                        "PIN_LIMB[%s.%s F%d..F%d]: samples=%d | keys=%d | maxDrift=%.3fm",
                                        targetNode.name, chainRaw, res.startFrame, res.endFrame,
                                        res.sampledFrameCount, res.keyframesWritten, res.maxDriftMeters
                                    )
                                )
                            } else {
                                commandLogs.add("PIN_LIMB[${targetNode.name}.$chainRaw]: chain not found on skeleton.")
                            }
                        }
                    }

                    "inbetween_pose" -> {
                        val targetName = j.optString("node_name", "").ifBlank { j.optString("name", "") }
                        val startFrame = j.optInt("start_frame", 0).coerceIn(0, 18_000)
                        val endFrame = j.optInt("end_frame", startFrame + 30).coerceIn(startFrame + 2, 18_000)
                        val style = InbetweenStyle.fromString(j.optString("style", "SMOOTH"))
                        val arcHeight = j.optFloat("arc_height", 0.15f)
                        val targetIdx = findNodeIndex(targetName)
                        val targetNode = if (targetIdx >= 0) nodes[targetIdx] else null
                        if (targetNode == null) {
                            commandLogs.add("INBETWEEN[$targetName]: node not found.")
                        } else {
                            val snapDoc = scene.copy(
                                nodes = nodes.toList(),
                                timeline = scene.timeline.copy(
                                    fps = fps,
                                    totalFrames = maxOf(totalFrames, endFrame),
                                    keyframes = keyframes.toList(),
                                    clips = clips.toList(),
                                    cameraCuts = cameraCuts.toList()
                                )
                            )
                            val (updatedDoc, res) = MotionInbetweenEngine.generateInbetween(
                                scene = snapDoc,
                                nodeId = targetNode.id,
                                startFrame = startFrame,
                                endFrame = endFrame,
                                style = style,
                                arcHeight = arcHeight
                            )
                            if (res != null) {
                                keyframes.clear(); keyframes.addAll(updatedDoc.timeline.keyframes)
                                if (updatedDoc.timeline.totalFrames > totalFrames) {
                                    totalFrames = updatedDoc.timeline.totalFrames
                                }
                                commandLogs.add(
                                    "INBETWEEN[${targetNode.name} F${res.startFrame}..F${res.endFrame} ${res.style.name}]: " +
                                        "frames=${res.generatedFrames.joinToString(",")} | keys=${res.keyframesWritten}"
                                )
                            }
                        }
                    }

                    "verify_rig" -> {
                        val targetName = j.optString("node_name", "").ifBlank { j.optString("name", "") }
                        val targetIdx = findNodeIndex(targetName)
                        val targetNode = if (targetIdx >= 0) nodes[targetIdx] else null
                        if (targetNode == null) {
                            commandLogs.add("VERIFY_RIG[$targetName]: node not found.")
                        } else {
                            val report = AutoRigEngine.verifyRig(targetNode)
                            commandLogs.add(report.summary)
                        }
                    }

                    "set_procedural_hdri" -> {
                        val preset = ProceduralHdriPreset.fromName(j.optString("preset", "GOLDEN_HOUR"))
                        val elev = j.optDouble("sun_elevation", preset.defaultElevationDeg.toDouble()).toFloat()
                        val turb = j.optDouble("turbidity", preset.defaultTurbidity.toDouble()).toFloat()
                        val oz = j.optDouble("ozone", preset.defaultOzone.toDouble()).toFloat()
                        val exp = j.optDouble("exposure", preset.defaultExposure.toDouble()).toFloat()
                        val tm = ToneMapMode.fromName(j.optString("tonemap", "AGX"))
                        val cfg = ProceduralHdriConfig(
                            enabled = true,
                            preset = preset,
                            sunElevationDeg = elev,
                            turbidity = turb,
                            ozone = oz,
                            exposure = exp,
                            tonemap = tm
                        ).clamped()
                        skyConfig = skyConfig.copy(
                            sunElevationDeg = cfg.sunElevationDeg,
                            exposure = cfg.exposure,
                            proceduralHdri = cfg
                        )
                        commandLogs.add("HDRI[${preset.name}]: elev=${cfg.sunElevationDeg}deg turb=${cfg.turbidity} ozone=${cfg.ozone} exp=${cfg.exposure} tonemap=${cfg.tonemap.name}")
                    }

                    "set_procedural_pbr" -> {
                        val targetName = j.optString("name", "").ifBlank { j.optString("node_name", "") }
                        val targetIdx = findNodeIndex(targetName)
                        if (targetIdx >= 0) {
                            val pbrType = ProceduralPbrType.fromName(j.optString("material_type", "WOOD_PLANK"))
                            val scale = j.optDouble("scale", pbrType.defaultScale.toDouble()).toFloat().coerceIn(0.1f, 20f)
                            val bump = j.optDouble("bump_strength", pbrType.defaultBump.toDouble()).toFloat().coerceIn(0f, 1.5f)
                            val wear = j.optDouble("wear", 0.2).toFloat().coerceIn(0f, 1f)
                            val tint = parseColorHex(j.optString("color_tint", "#FFFFFF"))
                            val cur = nodes[targetIdx]
                            val updatedMat = cur.material.copy(
                                proceduralPbrType = pbrType,
                                proceduralPbrScale = scale,
                                proceduralBumpStrength = bump,
                                proceduralWear = wear,
                                proceduralTintColor = tint
                            )
                            nodes[targetIdx] = cur.copy(material = updatedMat)
                            commandLogs.add("PBR[${cur.name}]: type=${pbrType.name} scale=$scale bump=$bump wear=$wear")
                        } else {
                            commandLogs.add("PBR[$targetName]: node not found.")
                        }
                    }

                    "set_advanced_skin_mat" -> {
                        val targetName = j.optString("name", "").ifBlank { j.optString("node_name", "") }
                        val targetIdx = findNodeIndex(targetName)
                        if (targetIdx >= 0) {
                            val sssStr = j.optDouble("sss_strength", 0.35).toFloat().coerceIn(0f, 1f)
                            val sssCol = parseColorHex(j.optString("sss_color", "#FF6B4A"))
                            val coat = j.optDouble("clearcoat", 0.0).toFloat().coerceIn(0f, 1f)
                            val coatRough = j.optDouble("clearcoat_roughness", 0.10).toFloat().coerceIn(0.03f, 0.85f)
                            val ao = j.optDouble("ao_strength", 0.35).toFloat().coerceIn(0f, 1f)
                            val cur = nodes[targetIdx]
                            nodes[targetIdx] = cur.copy(
                                material = cur.material.copy(
                                    subsurface = sssStr,
                                    sssColor = sssCol,
                                    clearcoat = coat,
                                    clearcoatRoughness = coatRough,
                                    aoStrength = ao
                                )
                            )
                            commandLogs.add("SKIN_MAT[${cur.name}]: sss=$sssStr coat=$coat coatRough=$coatRough ao=$ao")
                        } else {
                            commandLogs.add("SKIN_MAT[$targetName]: node not found.")
                        }
                    }

                    "auto_fit_asset" -> {
                        val targetName = j.optString("name", "").ifBlank { j.optString("node_name", "") }
                        val targetIdx = findNodeIndex(targetName)
                        if (targetIdx >= 0) {
                            val targetNode = nodes[targetIdx]
                            val cat = AutoFitCategory.fromName(j.optString("category", "PROP"))
                            val surface = j.optString("target_surface", "AUTO")
                            val avoidOverlap = j.optBoolean("avoid_overlap", true)
                            val tempDoc = scene.copy(nodes = nodes.toList())
                            val res = AutoFitEngine.autoFitNode(
                                scene = tempDoc,
                                nodeId = targetNode.id,
                                category = cat,
                                targetSurface = surface,
                                avoidOverlap = avoidOverlap
                            )
                            nodes.clear()
                            nodes.addAll(res.scene.nodes)
                            commandLogs.add("AUTO_FIT[${targetNode.name}]: ${res.summary}")
                        } else {
                            commandLogs.add("AUTO_FIT[$targetName]: node not found.")
                        }
                    }

                    "apply_studio_lookdev" -> {
                        val preset = ProceduralHdriPreset.fromName(j.optString("preset", "GOLDEN_HOUR"))
                        val lookdevDoc = ProceduralHdriEngine.applyStudioLookdev(
                            scene = scene.copy(backdropPreset = backdropPreset, skyConfig = skyConfig),
                            preset = preset
                        )
                        backdropPreset = lookdevDoc.backdropPreset
                        skyConfig = lookdevDoc.skyConfig
                        commandLogs.add("LOOKDEV[${preset.name}]: HDRI + Sun + IBL + Bloom + ${skyConfig.proceduralHdri.tonemap.name} synced")
                    }

                    "list_vault_materials" -> {
                        val catRaw = j.optString("category", "")
                        val condRaw = j.optString("condition", "")
                        val searchRaw = j.optString("search", "")
                        val cat = StudioMaterialCategory.fromStringOrNull(catRaw)
                        val cond = MaterialCondition.fromStringOrNull(condRaw)
                        val matches = StudioMaterialVaultCatalog.filter(
                            category = cat,
                            condition = cond,
                            search = searchRaw
                        )
                        val previewIds = matches.take(8).joinToString(", ") { it.id }
                        commandLogs.add("VAULT_MATERIALS[${matches.size}]: $previewIds${if (matches.size > 8) ", ..." else ""}")
                    }

                    "apply_vault_material" -> {
                        val targetName = j.optString("object_name", "").ifBlank { j.optString("name", "") }
                        val matId = j.optString("material_id", "crimson_woven_cotton")
                        val scaleMult = j.optDouble("scale", 1.0).toFloat().coerceIn(0.15f, 8.0f)
                        val wearArg = j.optDouble("wear", 0.0).toFloat()
                        val tintHexRaw = j.optString("tint_hex", "").trim()
                        val targetIdx = findNodeIndex(targetName)
                        val vaultMat = StudioMaterialVaultCatalog.findById(matId)
                        if (targetIdx >= 0 && vaultMat != null) {
                            val cur = nodes[targetIdx]
                            val tintOverride = if (tintHexRaw.isNotEmpty()) parseColorHex(tintHexRaw) else null
                            val wearOverride = if (wearArg > 0.001f) wearArg.coerceIn(0f, 1f) else null
                            val updatedMat = vaultMat.toMaterialData(
                                existing = cur.material,
                                scaleMultiplier = scaleMult,
                                wearOverride = wearOverride,
                                tintColorOverride = tintOverride
                            )
                            nodes[targetIdx] = cur.copy(material = updatedMat)
                            commandLogs.add("VAULT_APPLY[${cur.name}]: ${vaultMat.id} (${vaultMat.category.shortName}, scale=${"%.2f".format(updatedMat.proceduralPbrScale)}, wear=${"%.2f".format(updatedMat.proceduralWear)})")
                        } else if (vaultMat == null) {
                            commandLogs.add("VAULT_APPLY[$targetName]: unknown material_id '$matId'.")
                        } else {
                            commandLogs.add("VAULT_APPLY[$targetName]: node not found.")
                        }
                    }

                    "customize_vault_material" -> {
                        val targetName = j.optString("object_name", "").ifBlank { j.optString("name", "") }
                        val targetIdx = findNodeIndex(targetName)
                        if (targetIdx >= 0) {
                            val cur = nodes[targetIdx]
                            val m = cur.material
                            val rough = j.optDouble("roughness", -1.0).toFloat()
                            val metal = j.optDouble("metallic", -1.0).toFloat()
                            val bump = j.optDouble("bump", -1.0).toFloat()
                            val coat = j.optDouble("clearcoat", -1.0).toFloat()
                            val sss = j.optDouble("sss", -1.0).toFloat()
                            val updatedMat = m.copy(
                                roughness = if (rough >= 0f) rough.coerceIn(0.04f, 1.0f) else m.roughness,
                                metallic = if (metal >= 0f) metal.coerceIn(0.0f, 1.0f) else m.metallic,
                                proceduralBumpStrength = if (bump >= 0f) bump.coerceIn(0.0f, 1.5f) else m.proceduralBumpStrength,
                                clearcoat = if (coat >= 0f) coat.coerceIn(0.0f, 1.0f) else m.clearcoat,
                                subsurface = if (sss >= 0f) sss.coerceIn(0.0f, 1.0f) else m.subsurface
                            )
                            nodes[targetIdx] = cur.copy(material = updatedMat)
                            commandLogs.add("VAULT_TUNE[${cur.name}]: R=${"%.2f".format(updatedMat.roughness)} M=${"%.2f".format(updatedMat.metallic)} B=${"%.2f".format(updatedMat.proceduralBumpStrength)} C=${"%.2f".format(updatedMat.clearcoat)} SSS=${"%.2f".format(updatedMat.subsurface)}")
                        } else {
                            commandLogs.add("VAULT_TUNE[$targetName]: node not found.")
                        }
                    }

                    "import_audio_and_lipsync" -> {
                        val charName = j.optString("character_name", "").trim()
                        val audioUri = j.optString("audio_uri", "").trim()
                        val startFrame = j.optInt("start_frame", 0).coerceIn(0, 18_000)
                        val sensitivity = j.optDouble("sensitivity", 1.0).toFloat().coerceIn(0.4f, 1.8f)
                        val charIdx = if (charName.isNotEmpty()) findNodeIndex(charName) else nodes.indexOfFirst { it.skeleton != null }
                        val targetId = if (charIdx >= 0) nodes[charIdx].id else null
                        val existing = audioTrack ?: com.example.engine.model.AudioTrackData(
                            uri = audioUri,
                            displayName = audioUri.substringAfterLast('/').ifBlank { "Dialogue Audio" },
                            durationMs = 0L
                        )
                        audioTrack = existing.copy(
                            uri = audioUri.ifBlank { existing.uri },
                            driveAutoLipSync = true,
                            lipSyncSensitivity = sensitivity,
                            lipSyncTargetNodeId = targetId
                        )
                        commandLogs.add("IMPORT_AUDIO_AND_LIPSYNC[char=${if (charIdx >= 0) nodes[charIdx].name else "none"}]: startFrame=$startFrame sens=${"%.2f".format(sensitivity)} uri=${audioUri.take(48)}")
                    }
                    "set_keyframe_curve", "set_onion_skinning", "add_vfx_particle_emitter" -> {
                        onionSkin = handlePhaseFQuickOps(
                            op = cmd.op,
                            j = j,
                            nodes = nodes,
                            keyframes = keyframes,
                            vfxEmitters = vfxEmitters,
                            currentOnionSkin = onionSkin,
                            findNodeIndex = ::findNodeIndex,
                            commandLogs = commandLogs
                        )
                    }

                    // ---------- Compact High-Level Recipe Helpers (5 new; 226 -> 231) ----------

                    "setup_stage" -> {
                        val clear = j.optBoolean("clear", true)
                        if (clear) {
                            nodes.clear()
                            starterStudioLightIds.clear()
                            autoDefaultKeyLightId = null
                            keyframes.clear()
                            clips.clear()
                            cameraCuts.clear()
                            vfxEmitters.clear()
                        }
                        val preset = parseSkyPreset(j.optString("sky", "NIGHT_MOON"))
                        val seconds = j.optDouble("seconds", 5.0).toFloat().coerceIn(1f, 300f)
                        fps = j.optInt("fps", 30).coerceIn(15, 60)
                        totalFrames = kotlin.math.round(seconds * fps).toInt().coerceIn(30, 18_000)
                        aspectRatioPreset = AspectRatioPreset.fromString(j.optString("aspect", "16:9"))
                        val fogDensity = j.optDouble("fog_density", 0.0).toFloat().coerceIn(0f, 1f)
                        val fogHeight = j.optDouble("fog_height", 6.0).toFloat().coerceIn(0.5f, 25f)
                        val fogColor = parseColorHex(j.optString("fog_color", "#1E3A4C"))
                        val bloom = j.optDouble("bloom", 0.0).toFloat().coerceIn(0f, 1f)
                        val vignette = j.optDouble("vignette", 0.0).toFloat().coerceIn(0f, 1f)
                        val grade = ColorGradingConfig(
                            preset = ColorGradingPreset.NEUTRAL,
                            exposure = j.optDouble("exposure", 0.0).toFloat(),
                            contrast = j.optDouble("contrast", 1.0).toFloat(),
                            saturation = j.optDouble("saturation", 1.0).toFloat(),
                            temperature = j.optDouble("temperature", 0.0).toFloat()
                        ).clamped()
                        skyConfig = SkyEnvironmentManager.presetConfig(preset).copy(
                            greenScreenEnabled = false,
                            heightFogDensity = fogDensity,
                            heightFogHeight = fogHeight,
                            heightFogColor = fogColor,
                            bloomIntensity = bloom,
                            vignetteStrength = vignette,
                            colorGrading = grade
                        )
                        backdropPreset = preset.backdrop

                        val keyLightColorRaw = j.optString("key_light_color", "").trim()
                        if (keyLightColorRaw.isNotEmpty()) {
                            val keyIntensity = j.optDouble("key_light_intensity", 1.0).toFloat().coerceIn(0.05f, 12f)
                            nodes.add(
                                SceneNode(
                                    name = "Stage_Key_Light",
                                    nodeType = NodeType.LIGHT,
                                    transform = Transform3D(position = Vec3(-6f, 12f, 6f)),
                                    light = LightData(
                                        lightType = LightType.DIRECTIONAL,
                                        color = parseColorHex(keyLightColorRaw),
                                        intensity = keyIntensity,
                                        castShadows = true
                                    )
                                )
                            )
                            createdNodes++
                        } else if (clear) {
                            val fallbackKey = SceneNode(
                                name = "Key Light",
                                nodeType = NodeType.LIGHT,
                                transform = Transform3D(position = Vec3(5f, 8f, 5f)),
                                light = LightData(
                                    lightType = LightType.DIRECTIONAL,
                                    color = 0xFFFFF8E7,
                                    intensity = 1.6f
                                )
                            )
                            autoDefaultKeyLightId = fallbackKey.id
                            nodes.add(fallbackKey)
                        }
                        if (clear && nodes.none { it.nodeType == NodeType.CAMERA }) {
                            nodes.add(
                                SceneNode(
                                    name = "Main Camera",
                                    nodeType = NodeType.CAMERA,
                                    transform = Transform3D(position = Vec3(0f, 2.2f, 6.8f)),
                                    camera = CameraData(fov = 45f, isActive = true)
                                )
                            )
                        }
                        commandLogs.add("SETUP_STAGE: sky=${preset.name} ${seconds}s@${fps}fps aspect=${aspectRatioPreset.name} clear=$clear")
                    }

                    else -> {
                        val handled = handlePhaseBcdCommand(
                            op = cmd.op,
                            j = j,
                            scene = scene,
                            nodes = nodes,
                            keyframes = keyframes,
                            clips = clips,
                            cameraCuts = cameraCuts,
                            fps = fps,
                            totalFrames = totalFrames,
                            onUpdateTotalFrames = { nextTotal -> totalFrames = max(totalFrames, nextTotal) },
                            findNodeIndex = ::findNodeIndex,
                            commandLogs = commandLogs
                        ) || handlePhaseD2Command(
                            op = cmd.op,
                            j = j,
                            nodes = nodes,
                            hiddenLayers = hiddenLayers,
                            renderDisabledLayers = renderDisabledLayers,
                            getProportionalEdit = { proportionalEdit },
                            setProportionalEdit = { proportionalEdit = it },
                            findNodeIndex = ::findNodeIndex,
                            commandLogs = commandLogs
                        ) || handlePhaseECommand(
                            op = cmd.op,
                            j = j,
                            nodes = nodes,
                            findNodeIndex = ::findNodeIndex,
                            commandLogs = commandLogs
                        ) || handlePhase2AutomationCommand(
                            op = cmd.op,
                            j = j,
                            nodes = nodes,
                            keyframes = keyframes,
                            cameraCuts = cameraCuts,
                            onUpdateTotalFrames = { nextTotal -> totalFrames = max(totalFrames, nextTotal) },
                            onNodeCreated = { createdNodes++ },
                            findNodeIndex = ::findNodeIndex,
                            uniqueName = ::uniqueName,
                            upsertVec3Keyframe = ::upsertVec3Keyframe,
                            commandLogs = commandLogs
                        ) || handlePhase3SpatialRecipeCommand(
                            op = cmd.op,
                            j = j,
                            nodes = nodes,
                            onNodeCreated = { createdNodes++ },
                            findNodeIndex = ::findNodeIndex,
                            uniqueName = ::uniqueName,
                            commandLogs = commandLogs
                        ) || handlePhase3WorldAndCinemaRecipeCommand(
                            op = cmd.op,
                            j = j,
                            nodes = nodes,
                            keyframes = keyframes,
                            cameraCuts = cameraCuts,
                            fps = fps,
                            onUpdateTotalFrames = { nextTotal -> totalFrames = max(totalFrames, nextTotal) },
                            onNodeCreated = { createdNodes++ },
                            findNodeIndex = ::findNodeIndex,
                            uniqueName = ::uniqueName,
                            upsertVec3Keyframe = ::upsertVec3Keyframe,
                            commandLogs = commandLogs
                        ) || handleSculptRecipeCommand(
                            op = cmd.op,
                            j = j,
                            nodes = nodes,
                            findNodeIndex = ::findNodeIndex,
                            commandLogs = commandLogs,
                            onNodeCreated = { createdNodes++ },
                            uniqueName = ::uniqueName,
                            upsertVec3Keyframe = ::upsertVec3Keyframe
                        ) || Phase4WorldAndCharacterRecipes.handle(
                            op = cmd.op,
                            j = j,
                            nodes = nodes,
                            fps = fps,
                            onUpdateTotalFrames = { nextTotal -> totalFrames = max(totalFrames, nextTotal) },
                            onNodeCreated = { createdNodes++ },
                            findNodeIndex = ::findNodeIndex,
                            uniqueName = ::uniqueName,
                            upsertVec3Keyframe = ::upsertVec3Keyframe,
                            commandLogs = commandLogs
                        ) || Phase4GeometryAndCinemaRecipes.handle(
                            op = cmd.op,
                            j = j,
                            nodes = nodes,
                            keyframes = keyframes,
                            onUpdateTotalFrames = { nextTotal -> totalFrames = max(totalFrames, nextTotal) },
                            onNodeCreated = { createdNodes++ },
                            findNodeIndex = ::findNodeIndex,
                            uniqueName = ::uniqueName,
                            upsertVec3Keyframe = ::upsertVec3Keyframe,
                            applyLightingRig = { preset, target ->
                                val rigJson = JSONObject().put("preset", preset).put("target", target)
                                handlePhase3WorldAndCinemaRecipeCommand(
                                    op = "add_lighting_rig", j = rigJson, nodes = nodes, keyframes = keyframes,
                                    cameraCuts = cameraCuts, fps = fps,
                                    onUpdateTotalFrames = { nextTotal -> totalFrames = max(totalFrames, nextTotal) },
                                    onNodeCreated = { createdNodes++ }, findNodeIndex = ::findNodeIndex,
                                    uniqueName = ::uniqueName,
                                    upsertVec3Keyframe = ::upsertVec3Keyframe, commandLogs = commandLogs
                                )
                            },
                            frameCamera = { camName, target, angleDeg, elevDeg, fill, fov ->
                                val camJson = JSONObject().put("name", camName).put("target", target)
                                    .put("angle_deg", angleDeg).put("elevation_deg", elevDeg)
                                    .put("fill", fill.toDouble()).put("fov", fov.toDouble()).put("make_active", true)
                                handlePhase3WorldAndCinemaRecipeCommand(
                                    op = "frame_camera", j = camJson, nodes = nodes, keyframes = keyframes,
                                    cameraCuts = cameraCuts, fps = fps,
                                    onUpdateTotalFrames = { nextTotal -> totalFrames = max(totalFrames, nextTotal) },
                                    onNodeCreated = { createdNodes++ }, findNodeIndex = ::findNodeIndex,
                                    uniqueName = ::uniqueName,
                                    upsertVec3Keyframe = ::upsertVec3Keyframe, commandLogs = commandLogs
                                )
                            },
                            commandLogs = commandLogs
                        ) || Phase5TokenEfficiencyAndProRecipes.handle(
                            op = cmd.op, j = j, nodes = nodes, keyframes = keyframes, cameraCuts = cameraCuts,
                            fps = fps, onUpdateTotalFrames = { nt -> totalFrames = max(totalFrames, nt) },
                            onNodeCreated = { createdNodes++ }, findNodeIndex = ::findNodeIndex,
                            uniqueName = ::uniqueName, upsertVec3Keyframe = ::upsertVec3Keyframe,
                            delegateOp = { subOp, subJ ->
                                when (subOp) {
                                    "setup_stage" -> {
                                        if (subJ.optBoolean("clear", true)) {
                                            nodes.clear(); starterStudioLightIds.clear(); autoDefaultKeyLightId = null
                                            keyframes.clear(); clips.clear(); cameraCuts.clear(); vfxEmitters.clear()
                                        }
                                        val p = parseSkyPreset(subJ.optString("sky", "NIGHT_MOON"))
                                        val sec = subJ.optDouble("seconds", 6.0).toFloat().coerceIn(1f, 300f)
                                        fps = subJ.optInt("fps", fps).coerceIn(15, 60)
                                        totalFrames = kotlin.math.round(sec * fps).toInt().coerceIn(30, 18_000)
                                        skyConfig = SkyEnvironmentManager.presetConfig(p).copy(
                                            greenScreenEnabled = false,
                                            heightFogDensity = subJ.optDouble("fog_density", 0.0).toFloat().coerceIn(0f, 1f),
                                            heightFogHeight = subJ.optDouble("fog_height", 6.0).toFloat().coerceIn(0.5f, 25f),
                                            heightFogColor = parseColorHex(subJ.optString("fog_color", "#1E3A4C")),
                                            bloomIntensity = subJ.optDouble("bloom", 0.0).toFloat().coerceIn(0f, 1f),
                                            vignetteStrength = subJ.optDouble("vignette", 0.0).toFloat().coerceIn(0f, 1f)
                                        )
                                        backdropPreset = p.backdrop
                                        autoDefaultKeyLightId = null
                                    }
                                    else -> {
                                        handlePhase2AutomationCommand(subOp, subJ, nodes, keyframes, cameraCuts, { nt -> totalFrames = max(totalFrames, nt) }, { createdNodes++ }, ::findNodeIndex, ::uniqueName, ::upsertVec3Keyframe, commandLogs) ||
                                            handlePhase3SpatialRecipeCommand(subOp, subJ, nodes, { createdNodes++ }, ::findNodeIndex, ::uniqueName, commandLogs) ||
                                            handlePhase3WorldAndCinemaRecipeCommand(subOp, subJ, nodes, keyframes, cameraCuts, fps, { nt -> totalFrames = max(totalFrames, nt) }, { createdNodes++ }, ::findNodeIndex, ::uniqueName, ::upsertVec3Keyframe, commandLogs) ||
                                            Phase4WorldAndCharacterRecipes.handle(subOp, subJ, nodes, fps, { nt -> totalFrames = max(totalFrames, nt) }, { createdNodes++ }, ::findNodeIndex, ::uniqueName, ::upsertVec3Keyframe, commandLogs) ||
                                            Phase4GeometryAndCinemaRecipes.handle(
                                                subOp, subJ, nodes, keyframes, { nt -> totalFrames = max(totalFrames, nt) }, { createdNodes++ }, ::findNodeIndex, ::uniqueName, ::upsertVec3Keyframe,
                                                { preset, target -> handlePhase3WorldAndCinemaRecipeCommand("add_lighting_rig", JSONObject().put("preset", preset).put("target", target), nodes, keyframes, cameraCuts, fps, { nt -> totalFrames = max(totalFrames, nt) }, { createdNodes++ }, ::findNodeIndex, ::uniqueName, ::upsertVec3Keyframe, commandLogs) },
                                                { cn, tgt, ad, ed, fill, fv -> handlePhase3WorldAndCinemaRecipeCommand("frame_camera", JSONObject().put("name", cn).put("target", tgt).put("angle_deg", ad).put("elevation_deg", ed).put("fill", fill.toDouble()).put("fov", fv.toDouble()).put("make_active", true), nodes, keyframes, cameraCuts, fps, { nt -> totalFrames = max(totalFrames, nt) }, { createdNodes++ }, ::findNodeIndex, ::uniqueName, ::upsertVec3Keyframe, commandLogs) },
                                                commandLogs
                                            )
                                    }
                                }
                            },
                            commandLogs = commandLogs
                        ) || when (cmd.op) {
                            "set_realism_pass" -> {
                                Phase5TokenEfficiencyAndProRecipes.handlePhase6ASetRealismPass(
                                    j = j,
                                    current = realismPass,
                                    onUpdate = { next -> realismPass = next },
                                    commandLogs = commandLogs
                                )
                                true
                            }
                            "set_glass_water_material" -> {
                                Phase5TokenEfficiencyAndProRecipes.handlePhase6ASetGlassWaterMaterial(
                                    j = j,
                                    nodes = nodes,
                                    findNodeIndex = ::findNodeIndex,
                                    commandLogs = commandLogs
                                )
                                true
                            }
                            "set_director_reel_mode" -> {
                                Phase5TokenEfficiencyAndProRecipes.handlePhase6ADirectorReelMode(
                                    j = j,
                                    onUpdateAspect = { p -> aspectRatioPreset = p },
                                    onUpdateDirector = { pip, corner, safeFrame, cutTrack ->
                                        directorCameraPip = pip
                                        directorPipCorner = corner
                                        directorShowSafeFrame = safeFrame
                                        directorShowCutTrack = cutTrack
                                    },
                                    commandLogs = commandLogs
                                )
                                true
                            }
                            "optimize_mesh_pro" -> {
                                Phase5TokenEfficiencyAndProRecipes.handlePhase6BOptimizeMeshPro(
                                    j = j,
                                    nodes = nodes,
                                    findNodeIndex = ::findNodeIndex,
                                    commandLogs = commandLogs
                                )
                                true
                            }
                            "unwrap_uv_xatlas" -> {
                                Phase5TokenEfficiencyAndProRecipes.handlePhase6BUnwrapUvXatlas(
                                    j = j,
                                    nodes = nodes,
                                    findNodeIndex = ::findNodeIndex,
                                    commandLogs = commandLogs
                                )
                                true
                            }
                            "boolean_manifold" -> {
                                Phase5TokenEfficiencyAndProRecipes.handlePhase6BBooleanManifold(
                                    j = j,
                                    nodes = nodes,
                                    findNodeIndex = ::findNodeIndex,
                                    commandLogs = commandLogs
                                )
                                true
                            }
                            "add_aaa_vfx" -> {
                                Phase7AaaVfxAndFusionRecipes.handleAddAaaVfx(
                                    cmd = j,
                                    nodes = nodes,
                                    keyframes = keyframes,
                                    vfxEmitters = vfxEmitters,
                                    impactFrameList = impactFramesList,
                                    uniqueName = ::uniqueName,
                                    addKf = { nodeId, frame, prop, vec, flt, interp ->
                                        keyframes.removeAll { it.targetNodeId == nodeId && it.frame == frame && it.property == prop && it.targetBoneId == null }
                                        keyframes.add(
                                            Keyframe(
                                                targetNodeId = nodeId,
                                                frame = frame,
                                                property = prop,
                                                vec3Value = vec,
                                                floatValue = flt,
                                                interpolation = interp
                                            )
                                        )
                                    },
                                    onNodeCreated = { createdNodes++ },
                                    log = { msg -> commandLogs.add(msg) }
                                )
                                true
                            }
                            "fuse_aaa_vfx" -> {
                                Phase7AaaVfxAndFusionRecipes.handleFuseAaaVfx(
                                    cmd = j,
                                    nodes = nodes,
                                    keyframes = keyframes,
                                    vfxEmitters = vfxEmitters,
                                    impactFrameList = impactFramesList,
                                    uniqueName = ::uniqueName,
                                    addKf = { nodeId, frame, prop, vec, flt, interp ->
                                        keyframes.removeAll { it.targetNodeId == nodeId && it.frame == frame && it.property == prop && it.targetBoneId == null }
                                        keyframes.add(
                                            Keyframe(
                                                targetNodeId = nodeId,
                                                frame = frame,
                                                property = prop,
                                                vec3Value = vec,
                                                floatValue = flt,
                                                interpolation = interp
                                            )
                                        )
                                    },
                                    onNodeCreated = { createdNodes++ },
                                    log = { msg -> commandLogs.add(msg) }
                                )
                                true
                            }
                            "set_vfx_erosion" -> {
                                Phase7AaaVfxAndFusionRecipes.handleSetVfxErosion(
                                    cmd = j,
                                    nodes = nodes,
                                    log = { msg -> commandLogs.add(msg) }
                                )
                                true
                            }
                            "add_impact_frames" -> {
                                Phase7AaaVfxAndFusionRecipes.handleAddImpactFrames(
                                    cmd = j,
                                    nodes = nodes,
                                    keyframes = keyframes,
                                    impactFrameList = impactFramesList,
                                    addKf = { nodeId, frame, prop, vec, flt, interp ->
                                        keyframes.removeAll { it.targetNodeId == nodeId && it.frame == frame && it.property == prop && it.targetBoneId == null }
                                        keyframes.add(
                                            Keyframe(
                                                targetNodeId = nodeId,
                                                frame = frame,
                                                property = prop,
                                                vec3Value = vec,
                                                floatValue = flt,
                                                interpolation = interp
                                            )
                                        )
                                    },
                                    log = { msg -> commandLogs.add(msg) }
                                )
                                true
                            }
                            else -> false
                        }
                        if (!handled) {
                            throw IllegalArgumentException(formatUnsupportedDpyError(cmd.op))
                        }
                        if (cmd.op == "set_scene_lod") {
                            val enabled = j.optBoolean("enabled", true)
                            sceneLodDistance = if (enabled) j.optDouble("lod_distance", 80.0).toFloat().coerceIn(10f, 300f) else 0f
                            sceneFarCullDistance = if (enabled) j.optDouble("far_cull", 400.0).toFloat().coerceIn(if (sceneLodDistance > 0f) sceneLodDistance + 20f else 0f, 1000f) else 0f
                        }
                    }
                }
                // Stamp activeLayer onto newly spawned nodes when `dpy.begin_layer(...)` is active
                if (activeLayer != "Default" && cmd.op != "clear_scene" && nodes.size > prevNodeCount) {
                    for (k in prevNodeCount until nodes.size) {
                        if (nodes[k].layerName == "Default") {
                            nodes[k] = nodes[k].copy(layerName = activeLayer)
                        }
                    }
                }
            }

            val updatedScene = scene.copy(
                nodes = nodes,
                timeline = scene.timeline.copy(
                    fps = fps,
                    totalFrames = totalFrames,
                    keyframes = keyframes,
                    clips = clips,
                    cameraCuts = cameraCuts
                ),
                backdropPreset = backdropPreset,
                skyConfig = skyConfig,
                audioTrack = audioTrack,
                hiddenLayers = hiddenLayers.toSet(),
                renderDisabledLayers = renderDisabledLayers.toSet(),
                proportionalEdit = proportionalEdit,
                aspectRatioPreset = aspectRatioPreset,
                realismPass = realismPass,
                sceneLodDistance = sceneLodDistance,
                sceneFarCullDistance = sceneFarCullDistance,
                onionSkin = onionSkin,
                vfxEmitters = vfxEmitters.toList(),
                impactFrames = impactFramesList.toList(),
                updatedAt = System.currentTimeMillis()
            )
            ScriptApplyResult(
                ok = true,
                scene = updatedScene,
                appliedOps = commands.size,
                createdNodes = createdNodes,
                logs = commandLogs,
                directorCameraPip = directorCameraPip,
                directorPipCorner = directorPipCorner,
                directorShowSafeFrame = directorShowSafeFrame,
                directorShowCutTrack = directorShowCutTrack
            )
        } catch (t: Throwable) {
            ScriptApplyResult(
                ok = false,
                scene = scene,
                appliedOps = 0,
                createdNodes = 0,
                error = t.message ?: "Failed to apply script commands."
            )
        }
    }

    private fun handlePhaseBcdCommand(
        op: String,
        j: JSONObject,
        scene: SceneDocument,
        nodes: MutableList<SceneNode>,
        keyframes: MutableList<Keyframe>,
        clips: MutableList<AnimationClipTrack>,
        cameraCuts: MutableList<CameraCutMarker>,
        fps: Int,
        totalFrames: Int,
        onUpdateTotalFrames: (Int) -> Unit,
        findNodeIndex: (String) -> Int,
        commandLogs: MutableList<String>
    ): Boolean {
        when (op) {
            "build_body_colliders" -> {
                val charName = j.optString("character_name", "").ifBlank { j.optString("name", "") }
                val pad = j.optDouble("padding", 0.015).toFloat()
                    .coerceIn(CharacterBodyColliderBuilder.MIN_PADDING, CharacterBodyColliderBuilder.MAX_PADDING)
                val charIdx = if (charName.isNotBlank()) findNodeIndex(charName) else nodes.indexOfFirst { it.skeleton?.bones?.isNotEmpty() == true }
                if (charIdx >= 0 && nodes[charIdx].skeleton != null) {
                    val cur = nodes[charIdx]
                    val caps = CharacterBodyColliderBuilder.buildBodyColliders(cur, pad)
                    nodes[charIdx] = cur.copy(bodyColliders = caps, bodyColliderPadding = pad)
                    commandLogs.add("BODY_COLLIDERS[${cur.name}]: ${caps.size} capsules (pad=${"%.3f".format(pad)}m)")
                } else {
                    commandLogs.add("BODY_COLLIDERS[$charName]: rigged character not found.")
                }
            }

            "attach_character_cloth" -> {
                val garmentName = j.optString("garment_name", "").ifBlank { j.optString("name", "") }
                val charName = j.optString("character_name", "")
                val preset = ClothMaterialPreset.fromString(j.optString("preset", "COTTON"))
                val pinRatio = j.optDouble("pin_ratio", 0.25).toFloat().coerceIn(0.05f, 0.85f)
                val layerIdx = j.optInt("layer_index", 0).coerceIn(0, 2)
                val gIdx = findNodeIndex(garmentName)
                val cIdx = if (charName.isNotBlank()) findNodeIndex(charName) else nodes.indexOfFirst { it.skeleton?.bones?.isNotEmpty() == true }
                if (gIdx >= 0 && cIdx >= 0) {
                    val charNode = nodes[cIdx]
                    if (charNode.bodyColliders.isEmpty() && charNode.skeleton != null) {
                        nodes[cIdx] = charNode.copy(
                            bodyColliders = CharacterBodyColliderBuilder.buildBodyColliders(charNode, charNode.bodyColliderPadding)
                        )
                    }
                    val gNode = nodes[gIdx]
                    val newCloth = (gNode.cloth ?: ClothSimConfig()).copy(
                        attachedCharacterNodeId = charNode.id,
                        materialPreset = preset,
                        pinTopRatio = pinRatio,
                        layerIndex = layerIdx,
                        selfCollision = true,
                        bakedStartFrame = -1,
                        bakedEndFrame = -1
                    )
                    CharacterClothVbdEngine.clearGarmentState(gNode.id)
                    nodes[gIdx] = gNode.copy(
                        cloth = newCloth,
                        material = gNode.material.copy(cullMode = CullMode.NONE)
                    )
                    commandLogs.add("ATTACH_CLOTH[${gNode.name} -> ${charNode.name}]: preset=${preset.name} pin=${"%.2f".format(pinRatio)} layer=$layerIdx")
                } else {
                    commandLogs.add("ATTACH_CLOTH[$garmentName -> $charName]: garment or character not found.")
                }
            }

            "set_cloth_material" -> {
                val garmentName = j.optString("garment_name", "").ifBlank { j.optString("name", "") }
                val preset = ClothMaterialPreset.fromString(j.optString("preset", "SILK"))
                val thickness = j.optDouble("thickness", 0.012).toFloat().coerceIn(0.004f, 0.06f)
                val selfCol = j.optBoolean("self_collision", true)
                val tearThresh = j.optDouble("tear_threshold", 0.0).toFloat().coerceIn(0f, 10f)
                val gIdx = findNodeIndex(garmentName)
                if (gIdx >= 0) {
                    val cur = nodes[gIdx]
                    val updatedCloth = (cur.cloth ?: ClothSimConfig()).copy(
                        materialPreset = preset,
                        collisionThickness = thickness,
                        selfCollision = selfCol,
                        tearThreshold = tearThresh,
                        bakedStartFrame = -1,
                        bakedEndFrame = -1
                    )
                    CharacterClothVbdEngine.clearGarmentState(cur.id)
                    nodes[gIdx] = cur.copy(cloth = updatedCloth)
                    commandLogs.add("CLOTH_MAT[${cur.name}]: ${preset.name} thick=${"%.3f".format(thickness)} selfCol=$selfCol tear=${"%.2f".format(tearThresh)}")
                } else {
                    commandLogs.add("CLOTH_MAT[$garmentName]: garment node not found.")
                }
            }

            "extrude_physics_chain" -> {
                val charName = j.optString("character_name", "").ifBlank { j.optString("name", "") }
                val parentBone = j.optString("parent_bone", "Head")
                val chainName = j.optString("chain_name", "HairRibbon")
                val boneCount = j.optInt("bone_count", 3).coerceIn(2, 6)
                val mirror = j.optBoolean("mirror", true)
                val stripParent = j.optBoolean("strip_parent_weights", true)
                val cIdx = if (charName.isNotBlank()) findNodeIndex(charName) else nodes.indexOfFirst { it.skeleton?.bones?.isNotEmpty() == true }
                if (cIdx >= 0 && nodes[cIdx].skeleton != null) {
                    val res = HelperBoneChainExtruder.extrudePhysicsChain(
                        characterNode = nodes[cIdx],
                        parentBoneNameOrId = parentBone,
                        chainNameRaw = chainName,
                        boneCount = boneCount,
                        mirror = mirror,
                        stripParentWeights = stripParent
                    )
                    if (res != null) {
                        nodes[cIdx] = res.updatedNode
                        commandLogs.add("EXTRUDE_CHAIN[${nodes[cIdx].name}]: ${res.summary}")
                    } else {
                        commandLogs.add("EXTRUDE_CHAIN[$charName]: skeleton reached 64-bone limit.")
                    }
                } else {
                    commandLogs.add("EXTRUDE_CHAIN[$charName]: rigged character not found.")
                }
            }

            "tune_physics_chain" -> {
                val charName = j.optString("character_name", "").ifBlank { j.optString("name", "") }
                val chainName = j.optString("chain_name", "").trim().lowercase()
                val swingDeg = j.optDouble("swing_limit_deg", 45.0).toFloat().coerceIn(5f, 150f)
                val twistDeg = j.optDouble("twist_limit_deg", 25.0).toFloat().coerceIn(0f, 120f)
                val rootMass = j.optDouble("root_mass", 3.0).toFloat().coerceIn(0.2f, 20f)
                val tipMass = j.optDouble("tip_mass", 1.0).toFloat().coerceIn(0.1f, 20f)
                val damping = j.optDouble("damping", 0.35).toFloat().coerceIn(0.01f, 0.98f)
                val returnStr = j.optDouble("return_strength", 0.45).toFloat().coerceIn(0f, 1f)
                val cIdx = if (charName.isNotBlank()) findNodeIndex(charName) else nodes.indexOfFirst { it.skeleton?.bones?.isNotEmpty() == true }
                if (cIdx >= 0) {
                    val cur = nodes[cIdx]
                    var matched = 0
                    val updatedChains = cur.physicsChains.map { ch ->
                        val cn = ch.chainName.lowercase()
                        if (chainName.isEmpty() || cn == chainName || cn == "${chainName}_l" || cn == "${chainName}_r") {
                            matched++
                            ch.copy(
                                swingLimitDeg = swingDeg,
                                twistLimitDeg = twistDeg,
                                rootMass = rootMass,
                                tipMass = tipMass,
                                damping = damping,
                                returnStrength = returnStr
                            )
                        } else ch
                    }
                    nodes[cIdx] = cur.copy(physicsChains = updatedChains)
                    commandLogs.add("TUNE_CHAIN[${cur.name}]: tuned $matched chain(s) swing=${swingDeg.toInt()}deg twist=${twistDeg.toInt()}deg mass=${"%.1f".format(rootMass)}->${"%.1f".format(tipMass)}")
                } else {
                    commandLogs.add("TUNE_CHAIN[$charName]: character not found.")
                }
            }

            "bake_character_physics" -> {
                val charName = j.optString("character_name", "").ifBlank { j.optString("name", "") }
                val sF = j.optInt("start_frame", 0).coerceAtLeast(0)
                val eF = j.optInt("end_frame", 60).coerceAtLeast(sF + 1)
                val cIdx = if (charName.isNotBlank()) findNodeIndex(charName) else nodes.indexOfFirst { it.skeleton?.bones?.isNotEmpty() == true }
                if (cIdx >= 0) {
                    val tmpScene = scene.copy(
                        nodes = nodes.toList(),
                        timeline = scene.timeline.copy(
                            fps = fps,
                            totalFrames = max(totalFrames, eF),
                            keyframes = keyframes.toList(),
                            clips = clips.toList(),
                            cameraCuts = cameraCuts.toList()
                        )
                    )
                    val bakeRes = CharacterClothVbdEngine.bakeCharacterPhysics(
                        scene = tmpScene,
                        characterNodeId = nodes[cIdx].id,
                        startFrame = sF,
                        endFrame = eF
                    )
                    nodes.clear()
                    nodes.addAll(bakeRes.updatedScene.nodes)
                    keyframes.clear()
                    keyframes.addAll(bakeRes.updatedScene.timeline.keyframes)
                    onUpdateTotalFrames(bakeRes.updatedScene.timeline.totalFrames)
                    commandLogs.add("BAKE_CHAR_PHYSICS[${nodes[cIdx].name}]: ${bakeRes.summary}")
                } else {
                    commandLogs.add("BAKE_CHAR_PHYSICS[$charName]: character not found.")
                }
            }

            "place_rig_landmarks" -> {
                val charName = j.optString("character_name", "").ifBlank { j.optString("name", "") }
                val chinY = j.optDouble("chin_y", 0.0).toFloat()
                val neckY = j.optDouble("neck_y", 0.0).toFloat()
                val shoulderXyz = j.optString("shoulder_xyz", "")
                val wristXyz = j.optString("wrist_xyz", "")
                val hipY = j.optDouble("hip_y", 0.0).toFloat()
                val ankleY = j.optDouble("ankle_y", 0.0).toFloat()
                val mirror = j.optBoolean("mirror", true)
                val cIdx = if (charName.isNotBlank()) findNodeIndex(charName)
                else nodes.indexOfFirst { it.mesh != null && it.nodeType != NodeType.CAMERA && it.nodeType != NodeType.LIGHT }
                if (cIdx >= 0 && nodes[cIdx].mesh != null) {
                    val cur = nodes[cIdx]
                    val (skel, landmarks) = ModularAutoRigEngine.fitSkeletonFromLandmarks(
                        mesh = cur.mesh!!,
                        chinY = chinY,
                        neckY = neckY,
                        shoulderXyz = shoulderXyz,
                        wristXyz = wristXyz,
                        hipY = hipY,
                        ankleY = ankleY,
                        mirror = mirror,
                        existingLandmarks = cur.rigLandmarks
                    )
                    nodes[cIdx] = cur.copy(
                        skeleton = skel,
                        rigLandmarks = landmarks,
                        useDualQuaternionSkinning = true
                    )
                    commandLogs.add("PLACE_RIG_LANDMARKS[${cur.name}]: fitted ${skel.bones.size} bones (mirror=$mirror)")
                } else {
                    commandLogs.add("PLACE_RIG_LANDMARKS[$charName]: mesh character not found.")
                }
            }

            "add_rig_limb" -> {
                val charName = j.optString("character_name", "").ifBlank { j.optString("name", "") }
                val limbTypeRaw = j.optString("limb_type", "ARM")
                val parentBone = j.optString("parent_bone", "Spine")
                val boneCount = j.optInt("bone_count", 3).coerceIn(1, 8)
                val mirror = j.optBoolean("mirror", true)
                val limbType = ModularLimbType.fromString(limbTypeRaw)
                val cIdx = if (charName.isNotBlank()) findNodeIndex(charName)
                else nodes.indexOfFirst { it.skeleton?.bones?.isNotEmpty() == true }
                if (cIdx >= 0) {
                    val cur = nodes[cIdx]
                    val baseSkel = cur.skeleton ?: SkeletonData(emptyList())
                    val (updatedSkel, addedIds) = ModularAutoRigEngine.addRigLimb(
                        skeleton = baseSkel,
                        mesh = cur.mesh,
                        limbType = limbType,
                        parentBoneName = parentBone,
                        boneCount = boneCount,
                        mirror = mirror
                    )
                    nodes[cIdx] = cur.copy(skeleton = updatedSkel, useDualQuaternionSkinning = true)
                    commandLogs.add("ADD_RIG_LIMB[${cur.name}]: +${addedIds.size} ${limbType.name} bones under $parentBone (total=${updatedSkel.bones.size})")
                } else {
                    commandLogs.add("ADD_RIG_LIMB[$charName]: character not found.")
                }
            }

            "match_rebuild_rig" -> {
                val charName = j.optString("character_name", "").ifBlank { j.optString("name", "") }
                val keepAnim = j.optBoolean("keep_animation", true)
                val cIdx = if (charName.isNotBlank()) findNodeIndex(charName)
                else nodes.indexOfFirst { it.skeleton?.bones?.isNotEmpty() == true }
                if (cIdx >= 0 && nodes[cIdx].skeleton?.bones?.isNotEmpty() == true) {
                    val cur = nodes[cIdx]
                    val curTimeline = scene.timeline.copy(
                        fps = fps,
                        totalFrames = totalFrames,
                        keyframes = keyframes.toList(),
                        clips = clips.toList(),
                        cameraCuts = cameraCuts.toList()
                    )
                    val (rebuiltNode, rebuiltTimeline) = ModularAutoRigEngine.matchAndRebuildRig(
                        node = cur,
                        timeline = curTimeline,
                        keepAnimation = keepAnim,
                        rebindSmart = true
                    )
                    nodes[cIdx] = rebuiltNode
                    keyframes.clear()
                    keyframes.addAll(rebuiltTimeline.keyframes)
                    commandLogs.add("MATCH_REBUILD_RIG[${cur.name}]: rebuilt ${rebuiltNode.skeleton?.bones?.size ?: 0} bones (keep_animation=$keepAnim)")
                } else {
                    commandLogs.add("MATCH_REBUILD_RIG[$charName]: rigged character not found.")
                }
            }

            "solve_3bone_ik" -> {
                val charName = j.optString("character_name", "").ifBlank { j.optString("name", "") }
                val limbName = j.optString("limb_name", "L_HIND_LEG")
                val tx = j.optDouble("x", 0.0).toFloat()
                val ty = j.optDouble("y", 0.0).toFloat()
                val tz = j.optDouble("z", 0.0).toFloat()
                val influence = j.optDouble("influence", 0.75).toFloat().coerceIn(0f, 1f)
                val frame = j.optInt("frame", -1)
                val cIdx = if (charName.isNotBlank()) findNodeIndex(charName)
                else nodes.indexOfFirst { it.skeleton?.bones?.isNotEmpty() == true }
                if (cIdx >= 0) {
                    val cur = nodes[cIdx]
                    val tmpScene = scene.copy(
                        nodes = nodes.toList(),
                        timeline = scene.timeline.copy(
                            fps = fps,
                            totalFrames = max(totalFrames, max(0, frame)),
                            keyframes = keyframes.toList(),
                            clips = clips.toList(),
                            cameraCuts = cameraCuts.toList()
                        )
                    )
                    val (nextDoc, res) = IkSolverEngine.applySolve3BoneIkToScene(
                        scene = tmpScene,
                        nodeId = cur.id,
                        limbName = limbName,
                        targetWorld = Vec3(tx, ty, tz),
                        influence = influence,
                        frame = frame
                    )
                    nodes.clear()
                    nodes.addAll(nextDoc.nodes)
                    keyframes.clear()
                    keyframes.addAll(nextDoc.timeline.keyframes)
                    onUpdateTotalFrames(nextDoc.timeline.totalFrames)
                    if (res != null) {
                        commandLogs.add("SOLVE_3BONE_IK[${cur.name}]: $limbName err=${"%.2f".format(res.errorMeters * 100f)}cm infl=${"%.2f".format(influence)} frame=$frame")
                    } else {
                        commandLogs.add("SOLVE_3BONE_IK[${cur.name}]: 3-bone chain '$limbName' not found.")
                    }
                } else {
                    commandLogs.add("SOLVE_3BONE_IK[$charName]: rigged character not found.")
                }
            }

            "smart_bind_rig" -> {
                val charName = j.optString("character_name", "").ifBlank { j.optString("name", "") }
                val splitParts = j.optBoolean("split_parts", true)
                val lockEyeballs = j.optBoolean("lock_eyeballs", true)
                val smoothPasses = j.optInt("smooth_passes", 2).coerceIn(0, 4)
                val cIdx = if (charName.isNotBlank()) findNodeIndex(charName)
                else nodes.indexOfFirst { it.skeleton?.bones?.isNotEmpty() == true && it.mesh != null }
                if (cIdx >= 0 && nodes[cIdx].mesh != null && nodes[cIdx].skeleton != null) {
                    val cur = nodes[cIdx]
                    val boundMesh = ModularAutoRigEngine.smartBindSkin(
                        mesh = cur.mesh!!,
                        skeleton = cur.skeleton!!,
                        splitParts = splitParts,
                        lockEyeballs = lockEyeballs,
                        smoothPasses = smoothPasses
                    )
                    nodes[cIdx] = cur.copy(mesh = boundMesh, useDualQuaternionSkinning = true)
                    commandLogs.add("SMART_BIND_RIG[${cur.name}]: bound ${boundMesh.vertices.size}v (split=$splitParts, eyeballs=$lockEyeballs, smooth=$smoothPasses)")
                } else {
                    commandLogs.add("SMART_BIND_RIG[$charName]: mesh+skeleton character not found.")
                }
            }

            "toggle_facial_rig" -> {
                val charName = j.optString("character_name", "").ifBlank { j.optString("name", "") }
                val enabled = j.optBoolean("enabled", true)
                val blinkValue = j.optDouble("blink_value", 0.0).toFloat().coerceIn(0f, 1f)
                val cIdx = if (charName.isNotBlank()) findNodeIndex(charName)
                else nodes.indexOfFirst { it.skeleton?.bones?.isNotEmpty() == true }
                if (cIdx >= 0 && nodes[cIdx].skeleton != null) {
                    val cur = nodes[cIdx]
                    val updated = ModularAutoRigEngine.toggleFacialRig(cur, enabled = enabled, blinkValue = blinkValue)
                    nodes[cIdx] = updated
                    commandLogs.add("TOGGLE_FACIAL_RIG[${cur.name}]: enabled=$enabled blink=${"%.2f".format(blinkValue)} bones=${updated.skeleton?.bones?.size ?: 0}")
                } else {
                    commandLogs.add("TOGGLE_FACIAL_RIG[$charName]: rigged character not found.")
                }
            }

            "rig_hand_fingers" -> {
                val charName = j.optString("character_name", "").ifBlank { j.optString("name", "") }
                val fingerCount = j.optInt("finger_count", 5).coerceIn(2, 5)
                val mirror = j.optBoolean("mirror", true)
                val thumbAngleDeg = j.optDouble("thumb_angle_deg", 35.0).toFloat().coerceIn(-75f, 75f)
                val cIdx = if (charName.isNotBlank()) findNodeIndex(charName)
                else nodes.indexOfFirst { it.skeleton?.bones?.isNotEmpty() == true || it.mesh != null }
                if (cIdx >= 0) {
                    val cur = nodes[cIdx]
                    val result = GuidedRigAndWeightPaintEngine.rigHandFingers(
                        node = cur,
                        fingerCount = fingerCount,
                        mirror = mirror,
                        thumbAngleDeg = thumbAngleDeg
                    )
                    nodes[cIdx] = result.node
                    commandLogs.add("RIG_HAND_FINGERS[${cur.name}]: fingers=${result.fingerCountPerHand} added=${result.addedFingerBones} totalBones=${result.totalBones} mirror=$mirror thumb=${"%.1f".format(thumbAngleDeg)}deg")
                } else {
                    commandLogs.add("RIG_HAND_FINGERS[$charName]: character not found.")
                }
            }

            "snap_rig_joint" -> {
                val charName = j.optString("character_name", "").ifBlank { j.optString("name", "") }
                val jointName = j.optString("joint_name", "Pelvis").ifBlank { "Pelvis" }
                val placementRaw = j.optString("placement", "MIDPOINT").trim().uppercase()
                val placement = when (placementRaw) {
                    "FRONT_PART", "FRONT", "SURFACE" -> JointPlacementMode.FRONT_PART
                    else -> JointPlacementMode.MIDPOINT
                }
                val snapToCenter = j.optBoolean("snap_to_center", false)
                val mirror = j.optBoolean("mirror", true)
                val cIdx = if (charName.isNotBlank()) findNodeIndex(charName)
                else nodes.indexOfFirst { it.skeleton?.bones?.isNotEmpty() == true }
                if (cIdx >= 0 && nodes[cIdx].skeleton != null) {
                    val cur = nodes[cIdx]
                    val updated = GuidedRigAndWeightPaintEngine.snapRigJoint(
                        node = cur,
                        jointName = jointName,
                        placement = placement,
                        snapToCenter = snapToCenter,
                        mirror = mirror
                    )
                    nodes[cIdx] = updated
                    commandLogs.add("SNAP_RIG_JOINT[${cur.name}]: joint=$jointName mode=${placement.name} center=$snapToCenter mirror=$mirror")
                } else {
                    commandLogs.add("SNAP_RIG_JOINT[$charName]: rigged character not found.")
                }
            }

            "calibrate_pose_offset" -> {
                val charName = j.optString("character_name", "").ifBlank { j.optString("name", "") }
                val bodyPartRaw = j.optString("body_part", "UpperArms")
                val bodyPart = PoseOffsetBodyPart.fromString(bodyPartRaw)
                val ox = j.optDouble("offset_x", 0.0).toFloat()
                val oy = j.optDouble("offset_y", 0.0).toFloat()
                val oz = j.optDouble("offset_z", 0.0).toFloat()
                val mirror = j.optBoolean("mirror", true)
                val cIdx = if (charName.isNotBlank()) findNodeIndex(charName)
                else nodes.indexOfFirst { it.skeleton?.bones?.isNotEmpty() == true }
                if (cIdx >= 0 && nodes[cIdx].skeleton != null) {
                    val cur = nodes[cIdx]
                    val updated = GuidedRigAndWeightPaintEngine.calibratePoseOffset(
                        node = cur,
                        bodyPart = bodyPart,
                        offsetX = ox,
                        offsetY = oy,
                        offsetZ = oz,
                        mirror = mirror
                    )
                    nodes[cIdx] = updated
                    commandLogs.add("CALIBRATE_POSE_OFFSET[${cur.name}]: part=${bodyPart.label} offset=(${"%.1f".format(ox)},${"%.1f".format(oy)},${"%.1f".format(oz)}) mirror=$mirror")
                } else {
                    commandLogs.add("CALIBRATE_POSE_OFFSET[$charName]: rigged character not found.")
                }
            }

            "paint_bone_weight" -> {
                val charName = j.optString("character_name", "").ifBlank { j.optString("name", "") }
                val boneName = j.optString("bone_name", "UpperArm_R").ifBlank { "UpperArm_R" }
                val brushRaw = j.optString("brush", "BLUR").trim().uppercase()
                val brush = WeightPaintBrush.entries.firstOrNull { it.name == brushRaw } ?: WeightPaintBrush.BLUR
                val cx = j.optDouble("center_x", 0.0).toFloat()
                val cy = j.optDouble("center_y", 0.0).toFloat()
                val cz = j.optDouble("center_z", 0.0).toFloat()
                val radius = j.optDouble("radius", 0.15).toFloat().coerceIn(0.02f, 2.0f)
                val strength = j.optDouble("strength", 0.5).toFloat().coerceIn(0.01f, 1.0f)
                val weight = j.optDouble("weight", 1.0).toFloat().coerceIn(0f, 1f)
                val autoNormalize = j.optBoolean("auto_normalize", true)
                val mirror = j.optBoolean("mirror", true)
                val cIdx = if (charName.isNotBlank()) findNodeIndex(charName)
                else nodes.indexOfFirst { it.mesh != null && it.skeleton?.bones?.isNotEmpty() == true }
                if (cIdx >= 0 && nodes[cIdx].mesh != null && nodes[cIdx].skeleton != null) {
                    val cur = nodes[cIdx]
                    val painted = GuidedRigAndWeightPaintEngine.paintBoneWeight(
                        mesh = cur.mesh!!,
                        skeleton = cur.skeleton!!,
                        boneName = boneName,
                        brush = brush,
                        centerLocal = Vec3(cx, cy, cz),
                        radius = radius,
                        strength = strength,
                        targetWeight = weight,
                        autoNormalize = autoNormalize,
                        mirror = mirror
                    )
                    nodes[cIdx] = cur.copy(mesh = painted.mesh, useDualQuaternionSkinning = true)
                    commandLogs.add("PAINT_BONE_WEIGHT[${cur.name}]: bone=$boneName brush=${brush.name} affected=${painted.affectedVertices} mirrored=${painted.mirroredVertices}")
                } else {
                    commandLogs.add("PAINT_BONE_WEIGHT[$charName]: mesh+skeleton character not found.")
                }
            }

            "set_weight_heatmap_mode" -> {
                val charName = j.optString("character_name", "").ifBlank { j.optString("name", "") }
                val boneName = j.optString("bone_name", "")
                val enabled = j.optBoolean("enabled", true)
                val cIdx = if (charName.isNotBlank()) findNodeIndex(charName)
                else nodes.indexOfFirst { it.skeleton?.bones?.isNotEmpty() == true }
                if (cIdx >= 0 && nodes[cIdx].skeleton != null) {
                    val cur = nodes[cIdx]
                    val skel = cur.skeleton!!
                    val resolvedBoneId = if (boneName.isNotBlank()) {
                        skel.findBone(boneName)?.id ?: skel.bones.firstOrNull()?.id
                    } else {
                        cur.weightHeatmapBoneId ?: skel.bones.firstOrNull()?.id
                    }
                    nodes[cIdx] = cur.copy(
                        weightHeatmapEnabled = enabled,
                        weightHeatmapBoneId = if (enabled) resolvedBoneId else cur.weightHeatmapBoneId
                    )
                    commandLogs.add("SET_WEIGHT_HEATMAP_MODE[${cur.name}]: enabled=$enabled bone=${resolvedBoneId ?: "none"}")
                } else {
                    commandLogs.add("SET_WEIGHT_HEATMAP_MODE[$charName]: rigged character not found.")
                }
            }

            else -> return false
        }
        return true
    }

    private fun handlePhase2AutomationCommand(
        op: String,
        j: JSONObject,
        nodes: MutableList<SceneNode>,
        keyframes: MutableList<Keyframe>,
        cameraCuts: MutableList<CameraCutMarker>,
        onUpdateTotalFrames: (Int) -> Unit,
        onNodeCreated: () -> Unit,
        findNodeIndex: (String) -> Int,
        uniqueName: (String) -> String,
        upsertVec3Keyframe: (String, Int, KeyframeProperty, Vec3, InterpolationType) -> Unit,
        commandLogs: MutableList<String>
    ): Boolean {
        when (op) {
            "add_part" -> {
                val kind = parsePrimitiveKind(j.optString("kind", "cube"))
                val rawName = j.optString("name", "").trim()
                val nodeName = if (rawName.isBlank()) uniqueName(kind.label) else rawName
                val pos = Vec3(j.optDouble("px", 0.0).toFloat(), j.optDouble("py", 0.5).toFloat(), j.optDouble("pz", 0.0).toFloat())
                val size = Vec3(
                    j.optDouble("sx", 1.0).toFloat().coerceIn(0.01f, 200f),
                    j.optDouble("sy", 1.0).toFloat().coerceIn(0.01f, 200f),
                    j.optDouble("sz", 1.0).toFloat().coerceIn(0.01f, 200f)
                )
                val rot = Vec3(j.optDouble("rx", 0.0).toFloat(), j.optDouble("ry", 0.0).toFloat(), j.optDouble("rz", 0.0).toFloat())
                val colorHex = parseColorHex(j.optString("color", "#94A3B8"))
                val metallicRaw = if (j.has("metallic")) j.optDouble("metallic", 0.0) else j.optDouble("metalness", 0.0)
                val metallic = metallicRaw.toFloat().coerceIn(0f, 1f)
                val roughness = j.optDouble("roughness", 0.5).toFloat().coerceIn(0.04f, 1f)
                val emissionStrength = maxOf(
                    j.optDouble("emission", 0.0),
                    j.optDouble("emissive", 0.0)
                ).toFloat().coerceIn(0f, 3f)
                val emissionColorRaw = j.optString("emission_color", "").trim()
                val emissionColor = if (emissionColorRaw.isNotEmpty()) parseColorHex(emissionColorRaw) else colorHex
                val facet = j.optDouble("facet", 0.0).toFloat().coerceIn(0f, 1f)
                val mirrorX = j.optBoolean("mirror_x", false)
                val parentName = j.optString("parent", "").trim()
                val ground = j.optBoolean("ground", false)
                val parentId = if (parentName.isNotEmpty()) findNodeIndex(parentName).takeIf { it >= 0 }?.let { nodes[it].id } else null

                val baseMesh = PrimitiveMeshFactory.createPrimitive(kind)
                val finalMesh = if (facet > 0f) MeshModifiersAdvanced.applyLowPolyFacet(baseMesh, facet) else baseMesh
                val finalKind = if (facet > 0f) PrimitiveKind.CUSTOM else kind
                val normalizedScale = normalizeVolumetricPrimitiveScale(kind, baseMesh, size)
                var partNode = SceneNode(
                    name = nodeName,
                    nodeType = NodeType.MESH,
                    primitiveKind = finalKind,
                    parentId = parentId,
                    transform = Transform3D(position = pos, rotation = rot, scale = normalizedScale),
                    mesh = finalMesh,
                    material = MaterialData(
                        name = "$nodeName Mat",
                        baseColor = colorHex,
                        metallic = metallic,
                        roughness = roughness,
                        emissionStrength = emissionStrength,
                        emissionColor = emissionColor
                    )
                )
                if (ground) {
                    val wb = ProjectTelemetryBuilder.computeNodeWorldBounds(partNode)
                    partNode = partNode.copy(
                        transform = partNode.transform.copy(
                            position = partNode.transform.position.copy(y = partNode.transform.position.y + (pos.y - wb.min.y))
                        )
                    )
                }
                nodes.add(partNode)
                onNodeCreated()

                if (mirrorX) {
                    val mirrorName = when {
                        nodeName.endsWith("_R") -> nodeName.dropLast(2) + "_L"
                        nodeName.endsWith("_r") -> nodeName.dropLast(2) + "_l"
                        else -> "${nodeName}_Mirror"
                    }
                    val mirrored = ModularAssemblyEngine.mirrorPartNode(
                        source = partNode,
                        newName = mirrorName,
                        axisRaw = "X"
                    ).copy(parentId = parentId)
                    nodes.add(mirrored)
                    onNodeCreated()
                }
            }

            "add_batch_parts" -> {
                val prefix = j.optString("prefix", "Part").trim().ifBlank { "Part" }
                val specs = j.optString("specs", "").trim()
                val kind = parsePrimitiveKind(j.optString("kind", "cube"))
                val facet = j.optDouble("facet", 0.0).toFloat().coerceIn(0f, 1f)
                val metallic = j.optDouble("metallic", 0.0).toFloat().coerceIn(0f, 1f)
                val roughness = j.optDouble("roughness", 0.6).toFloat().coerceIn(0.04f, 1f)
                val baseMesh = PrimitiveMeshFactory.createPrimitive(kind)
                val finalMesh = if (facet > 0f) MeshModifiersAdvanced.applyLowPolyFacet(baseMesh, facet) else baseMesh
                val finalKind = if (facet > 0f) PrimitiveKind.CUSTOM else kind

                val rows = specs.split(';').map { it.trim() }.filter { it.isNotEmpty() }.take(64)
                rows.forEachIndexed { idx, row ->
                    val cols = row.split(',').map { it.trim() }
                    val rawRowName = cols.getOrNull(0).orEmpty()
                    val partName = when {
                        rawRowName.isBlank() -> "${prefix}_$idx"
                        rawRowName.startsWith("${prefix}_") -> rawRowName
                        else -> "${prefix}_$rawRowName"
                    }
                    val px = cols.getOrNull(1)?.toFloatOrNull() ?: 0f
                    val py = cols.getOrNull(2)?.toFloatOrNull() ?: 0.5f
                    val pz = cols.getOrNull(3)?.toFloatOrNull() ?: 0f
                    val sx = (cols.getOrNull(4)?.toFloatOrNull() ?: 1f).coerceIn(0.01f, 200f)
                    val sy = (cols.getOrNull(5)?.toFloatOrNull() ?: 1f).coerceIn(0.01f, 200f)
                    val sz = (cols.getOrNull(6)?.toFloatOrNull() ?: 1f).coerceIn(0.01f, 200f)
                    val colorHex = parseColorHex(cols.getOrNull(7)?.takeIf { it.isNotEmpty() } ?: "#94A3B8")
                    val normalizedScale = normalizeVolumetricPrimitiveScale(kind, baseMesh, Vec3(sx, sy, sz))
                    nodes.add(
                        SceneNode(
                            name = partName,
                            nodeType = NodeType.MESH,
                            primitiveKind = finalKind,
                            transform = Transform3D(position = Vec3(px, py, pz), scale = normalizedScale),
                            mesh = finalMesh,
                            material = MaterialData(name = "$partName Mat", baseColor = colorHex, metallic = metallic, roughness = roughness)
                        )
                    )
                    onNodeCreated()
                }
                commandLogs.add("ADD_BATCH_PARTS[$prefix]: spawned=${rows.size}")
            }

            "add_styled_row" -> {
                val prefix = j.optString("prefix", "Row").trim().ifBlank { "Row" }
                val count = j.optInt("count", 5).coerceIn(1, 64)
                val startX = j.optDouble("start_x", 0.0).toFloat()
                val startY = j.optDouble("start_y", 0.5).toFloat()
                val startZ = j.optDouble("start_z", 0.0).toFloat()
                val stepX = j.optDouble("step_x", 1.0).toFloat()
                val stepY = j.optDouble("step_y", 0.0).toFloat()
                val stepZ = j.optDouble("step_z", 0.0).toFloat()
                val kind = parsePrimitiveKind(j.optString("kind", "cube"))
                val size = Vec3(
                    j.optDouble("sx", 1.0).toFloat().coerceIn(0.01f, 200f),
                    j.optDouble("sy", 1.0).toFloat().coerceIn(0.01f, 200f),
                    j.optDouble("sz", 1.0).toFloat().coerceIn(0.01f, 200f)
                )
                val rot = Vec3(j.optDouble("rx", 0.0).toFloat(), j.optDouble("ry", 0.0).toFloat(), j.optDouble("rz", 0.0).toFloat())
                val colorHex = parseColorHex(j.optString("color", "#94A3B8"))
                val metallic = j.optDouble("metallic", 0.0).toFloat().coerceIn(0f, 1f)
                val roughness = j.optDouble("roughness", 0.5).toFloat().coerceIn(0.04f, 1f)
                val jitter = j.optDouble("jitter", 0.0).toFloat().coerceAtLeast(0f)
                val scaleVar = j.optDouble("scale_var", 0.0).toFloat().coerceIn(0f, 0.9f)
                val rotVar = j.optDouble("rot_var", 0.0).toFloat().coerceAtLeast(0f)
                val seed = j.optInt("seed", 42)
                val hasVariation = jitter > 0f || scaleVar > 0f || rotVar > 0f
                val rng = kotlin.random.Random(seed)
                val mesh = PrimitiveMeshFactory.createPrimitive(kind)
                for (i in 0 until count) {
                    val name = "${prefix}_$i"
                    val dx = if (hasVariation && jitter > 0f) (rng.nextFloat() * 2f - 1f) * jitter else 0f
                    val dz = if (hasVariation && jitter > 0f) (rng.nextFloat() * 2f - 1f) * jitter else 0f
                    val sMul = if (hasVariation && scaleVar > 0f) (1f + (rng.nextFloat() * 2f - 1f) * scaleVar).coerceAtLeast(0.1f) else 1f
                    val ryOff = if (hasVariation && rotVar > 0f) (rng.nextFloat() * 2f - 1f) * rotVar else 0f
                    val yBaseOffset = if (hasVariation && scaleVar > 0f) (sMul - 1f) * (size.y * 0.5f) else 0f
                    nodes.add(
                        SceneNode(
                            name = name,
                            nodeType = NodeType.MESH,
                            primitiveKind = kind,
                            transform = Transform3D(
                                position = Vec3(startX + stepX * i + dx, startY + stepY * i + yBaseOffset, startZ + stepZ * i + dz),
                                rotation = Vec3(rot.x, rot.y + ryOff, rot.z),
                                scale = Vec3(size.x * sMul, size.y * sMul, size.z * sMul)
                            ),
                            mesh = mesh,
                            material = MaterialData(name = "$name Mat", baseColor = colorHex, metallic = metallic, roughness = roughness)
                        )
                    )
                    onNodeCreated()
                }
                commandLogs.add("ADD_STYLED_ROW[$prefix]: count=$count jitter=$jitter scaleVar=$scaleVar rotVar=$rotVar")
            }

            "add_camera_move" -> {
                val camName = j.optString("name", "Shot_Cam").trim().ifBlank { uniqueName("Shot_Cam") }
                val startPos = Vec3(j.optDouble("sx", 0.0).toFloat(), j.optDouble("sy", 2.2).toFloat(), j.optDouble("sz", 7.0).toFloat())
                val endPos = Vec3(j.optDouble("ex", 0.0).toFloat(), j.optDouble("ey", 2.2).toFloat(), j.optDouble("ez", 5.5).toFloat())
                val targetName = j.optString("target", "").trim()
                val startFrame = j.optInt("start_frame", 0).coerceIn(0, 18_000)
                val endFrame = j.optInt("end_frame", 90).coerceIn(startFrame, 18_000)
                val fov = j.optDouble("fov", 44.0).toFloat().coerceIn(15f, 120f)
                val easingCurve = EasingCurve.fromString(j.optString("easing", "EASE_IN_OUT"))
                val legacyInterp = when (easingCurve) {
                    EasingCurve.LINEAR -> InterpolationType.LINEAR
                    EasingCurve.BOUNCE -> InterpolationType.BOUNCE
                    EasingCurve.ELASTIC -> InterpolationType.ELASTIC
                    else -> InterpolationType.EASE_IN_OUT
                }
                val blendFrames = j.optInt("blend_frames", 0).coerceIn(0, 120)
                val makeActive = j.optBoolean("make_active", true)
                if (makeActive) {
                    for (k in nodes.indices) {
                        val existingCam = nodes[k].camera
                        if (nodes[k].nodeType == NodeType.CAMERA && existingCam != null && existingCam.isActive) {
                            nodes[k] = nodes[k].copy(camera = existingCam.copy(isActive = false))
                        }
                    }
                }
                val targetIdx = if (targetName.isNotEmpty()) findNodeIndex(targetName) else -1
                val lookAtId = if (targetIdx >= 0) nodes[targetIdx].id else null
                val initRot = if (lookAtId == null) {
                    val dir = Vec3(0f - startPos.x, 1f - startPos.y, 0f - startPos.z).normalized()
                    val horiz = kotlin.math.sqrt(dir.x * dir.x + dir.z * dir.z).coerceAtLeast(0.0001f)
                    val yawDeg = (atan2(dir.x.toDouble(), -dir.z.toDouble()) * 180.0 / PI).toFloat()
                    val pitchDeg = (atan2(dir.y.toDouble(), horiz.toDouble()) * 180.0 / PI).toFloat()
                    Vec3(pitchDeg, yawDeg, 0f)
                } else Vec3.ZERO

                val camNode = SceneNode(
                    name = camName,
                    nodeType = NodeType.CAMERA,
                    primitiveKind = PrimitiveKind.CUSTOM,
                    transform = Transform3D(position = startPos, rotation = initRot),
                    camera = CameraData(fov = fov, isActive = makeActive, lookAtTargetNodeId = lookAtId)
                )
                nodes.add(camNode)
                onNodeCreated()

                upsertVec3Keyframe(camNode.id, startFrame, KeyframeProperty.POSITION, startPos, legacyInterp)
                upsertVec3Keyframe(camNode.id, endFrame, KeyframeProperty.POSITION, endPos, legacyInterp)
                for (k in keyframes.indices) {
                    val kf = keyframes[k]
                    if (kf.targetNodeId == camNode.id && (kf.frame == startFrame || kf.frame == endFrame)) {
                        keyframes[k] = kf.copy(easing = easingCurve, interpolation = legacyInterp)
                    }
                }
                onUpdateTotalFrames(endFrame)
                cameraCuts.removeAll { it.frame == startFrame }
                cameraCuts.add(CameraCutMarker(id = UUID.randomUUID().toString(), frame = startFrame, cameraNodeId = camNode.id, blendFrames = blendFrames, label = camName))
                cameraCuts.sortBy { it.frame }
                commandLogs.add("ADD_CAMERA_MOVE[$camName]: f$startFrame->$endFrame target=${targetName.ifBlank { "origin" }}")
            }

            "audit_scene" -> {
                val groundTol = j.optDouble("ground_tol", 0.05).toFloat().coerceAtLeast(0f)
                val maxLights = j.optInt("max_lights", 8).coerceAtLeast(1)
                val autoFixFloating = j.optBoolean("auto_fix_floating", false)
                val fixFlatRoughness = j.optBoolean("fix_flat_roughness", false)
                val lightCount = nodes.count { it.nodeType == NodeType.LIGHT }
                val lightOverflow = lightCount > maxLights

                val visibleMeshes = nodes.filter { it.visible && it.nodeType != NodeType.LIGHT && it.nodeType != NodeType.CAMERA && it.mesh != null }
                val meshCount = visibleMeshes.size
                val totalTris = visibleMeshes.sumOf { it.mesh?.triangleCount ?: 0 }

                // Pre-pass bounds snapshot across all visible non-ground meshes before any Y snap
                val initialBounds = mutableListOf<Pair<SceneNode, com.example.engine.model.Aabb3D>>()
                for (n in visibleMeshes) {
                    val b0 = ProjectTelemetryBuilder.computeNodeWorldBounds(n)
                    val sizeX = kotlin.math.abs(b0.max.x - b0.min.x)
                    val sizeY = kotlin.math.abs(b0.max.y - b0.min.y)
                    val sizeZ = kotlin.math.abs(b0.max.z - b0.min.z)
                    val isGroundPlane = sizeY < 0.05f && (sizeX >= 10f || sizeZ >= 10f)
                    if (!isGroundPlane) {
                        initialBounds.add(n to b0)
                    }
                }

                // Grounded prefix assembly protection (e.g. unparented Hero_*, Car_* assemblies >= 3 parts with base at Y=0)
                val prefixGroups = mutableMapOf<String, MutableList<com.example.engine.model.Aabb3D>>()
                for ((n, b0) in initialBounds) {
                    if (n.parentId != null) continue
                    val uIdx = n.name.indexOf('_')
                    if (uIdx >= 2) {
                        val prefix = n.name.substring(0, uIdx).lowercase()
                        prefixGroups.getOrPut(prefix) { mutableListOf() }.add(b0)
                    }
                }
                val groundedPrefixes = prefixGroups.filterValues { group ->
                    group.size >= 3 && group.minOf { it.min.y } <= groundTol + 0.02f
                }.keys

                fun isSupportedBelow(node: SceneNode, b: com.example.engine.model.Aabb3D): Boolean {
                    for ((other, ob) in initialBounds) {
                        if (other.id == node.id) continue
                        val overlapX = (b.min.x < ob.max.x + 0.02f) && (ob.min.x < b.max.x + 0.02f)
                        val overlapZ = (b.min.z < ob.max.z + 0.02f) && (ob.min.z < b.max.z + 0.02f)
                        if (!overlapX || !overlapZ) continue
                        val directlyUnder = ob.max.y >= b.min.y - 0.12f && ob.max.y <= b.min.y + 0.15f && ob.min.y < b.min.y
                        val enclosesFromBelow = ob.min.y < b.min.y - 0.02f && ob.max.y > b.min.y
                        if (directlyUnder || enclosesFromBelow) return true
                    }
                    return false
                }

                val nonGroundMeshes = mutableListOf<Pair<SceneNode, com.example.engine.model.Aabb3D>>()
                val floating = mutableListOf<String>()
                val elevated = mutableListOf<String>()
                var autoFixedCount = 0
                for ((initialNode, initialBox) in initialBounds) {
                    var nodeRef = initialNode
                    var b = initialBox
                    if (b.min.y > groundTol) {
                        val lowerName = nodeRef.name.lowercase()
                        val uIdx = nodeRef.name.indexOf('_')
                        val prefix = if (uIdx >= 2) nodeRef.name.substring(0, uIdx).lowercase() else null
                        val isGroundedAssemblyPart = nodeRef.parentId == null && prefix != null && prefix in groundedPrefixes
                        val isAerialOrCeiling = AERIAL_CEILING_TAGS.any { tag -> lowerName.contains(tag) }
                        val isSupported = isSupportedBelow(nodeRef, b)
                        val isAnatomySubpart = isAnatomySubpartName(nodeRef.name)
                        if (isAerialOrCeiling || isGroundedAssemblyPart || isSupported || isAnatomySubpart) {
                            if (elevated.size < 16) elevated.add(nodeRef.name)
                        } else {
                            if (floating.size < 16) floating.add(nodeRef.name)
                            if (autoFixFloating && nodeRef.parentId == null) {
                                val nodeIdx = nodes.indexOfFirst { it.id == nodeRef.id }
                                if (nodeIdx >= 0) {
                                    nodeRef = nodeRef.copy(
                                        transform = nodeRef.transform.copy(
                                            position = nodeRef.transform.position.copy(y = nodeRef.transform.position.y - b.min.y)
                                        )
                                    )
                                    nodes[nodeIdx] = nodeRef
                                    b = ProjectTelemetryBuilder.computeNodeWorldBounds(nodeRef)
                                    autoFixedCount++
                                }
                            }
                        }
                    }
                    nonGroundMeshes.add(nodeRef to b)
                }

                val overlaps = mutableListOf<String>()
                val zFighting = mutableListOf<String>()
                val margin = 0.02f
                outer@ for (i in 0 until nonGroundMeshes.size) {
                    val (na, ba) = nonGroundMeshes[i]
                    for (k in i + 1 until nonGroundMeshes.size) {
                        val (nb, bb) = nonGroundMeshes[k]
                        if (na.parentId == nb.id || nb.parentId == na.id) continue
                        if (na.parentId == nb.parentId && zFighting.size < 16) {
                            val dp = kotlin.math.abs(na.transform.position.x - nb.transform.position.x) +
                                kotlin.math.abs(na.transform.position.y - nb.transform.position.y) +
                                kotlin.math.abs(na.transform.position.z - nb.transform.position.z)
                            val ds = kotlin.math.abs(na.transform.scale.x - nb.transform.scale.x) +
                                kotlin.math.abs(na.transform.scale.y - nb.transform.scale.y) +
                                kotlin.math.abs(na.transform.scale.z - nb.transform.scale.z)
                            if (dp < 0.015f && ds < 0.02f) {
                                zFighting.add("${na.name} == ${nb.name}")
                            }
                        }
                        val ix = (ba.min.x + margin) < bb.max.x && (bb.min.x + margin) < ba.max.x
                        val iy = (ba.min.y + margin) < bb.max.y && (bb.min.y + margin) < ba.max.y
                        val iz = (ba.min.z + margin) < bb.max.z && (bb.min.z + margin) < ba.max.z
                        if (ix && iy && iz && overlaps.size < 16) {
                            overlaps.add("${na.name} <-> ${nb.name}")
                        }
                    }
                }

                // Detect & optionally break up flat plastic roughness (== 0.5f shared by >= 3 visible meshes)
                val flatRoughNodes = visibleMeshes.filter { kotlin.math.abs(it.material.roughness - 0.5f) < 0.002f }
                var roughnessFixedCount = 0
                if (fixFlatRoughness && flatRoughNodes.size >= 3) {
                    val offsets = floatArrayOf(-0.08f, -0.04f, 0.03f, 0.07f, -0.06f, 0.08f, 0.02f, -0.02f)
                    flatRoughNodes.forEachIndexed { idx, rn ->
                        val nIdx = nodes.indexOfFirst { it.id == rn.id }
                        if (nIdx >= 0) {
                            val delta = offsets[idx % offsets.size]
                            val nextR = (rn.material.roughness + delta).coerceIn(0.08f, 0.95f)
                            nodes[nIdx] = nodes[nIdx].copy(material = nodes[nIdx].material.copy(roughness = nextR))
                            roughnessFixedCount++
                        }
                    }
                }

                val auditJson = JSONObject()
                    .put("meshes", meshCount)
                    .put("tris", totalTris)
                    .put("lights", lightCount)
                    .put("light_overflow", lightOverflow)
                    .put("floating", org.json.JSONArray(floating))
                    .put("elevated", org.json.JSONArray(elevated))
                    .put("overlaps", org.json.JSONArray(overlaps))
                    .put("z_fighting", org.json.JSONArray(zFighting))
                    .put("flat_roughness", flatRoughNodes.size)
                    .put("auto_fixed", autoFixedCount)
                    .put("roughness_fixed", roughnessFixedCount)
                    .toString()

                commandLogs.add(
                    "AUDIT_SCENE: meshes=$meshCount tris=$totalTris lights=$lightCount overflow=$lightOverflow floating=${floating.size} elevated=${elevated.size} overlaps=${overlaps.size} z_fighting=${zFighting.size} flat_roughness=${flatRoughNodes.size} auto_fixed=$autoFixedCount roughness_fixed=$roughnessFixedCount"
                )
                commandLogs.add(auditJson)
            }

            "animate_prop_loop" -> {
                val targetName = j.optString("name", "").trim()
                val idx = findNodeIndex(targetName)
                if (idx < 0) {
                    commandLogs.add("ANIMATE_PROP_LOOP[$targetName]: warning - node not found.")
                } else {
                    val node = nodes[idx]
                    val mode = j.optString("mode", "spin").trim().lowercase()
                    val axis = j.optString("axis", "y").trim().lowercase()
                    val amplitude = j.optDouble("amplitude", 0.35).toFloat()
                    val speed = j.optDouble("speed", 1.0).toFloat()
                    val startFrame = j.optInt("start_frame", 0).coerceIn(0, 18_000)
                    val endFrame = j.optInt("end_frame", 120).coerceIn(startFrame + 1, 18_000)
                    val cycles = j.optDouble("cycles", 2.0).toFloat().coerceAtLeast(0.01f)
                    val basePos = node.transform.position
                    val baseRot = node.transform.rotation
                    val baseScale = node.transform.scale

                    val frameSpan = (endFrame - startFrame).coerceAtLeast(1)
                    fun axisVec(delta: Float): Vec3 = when (axis) {
                        "x" -> Vec3(delta, 0f, 0f)
                        "z" -> Vec3(0f, 0f, delta)
                        else -> Vec3(0f, delta, 0f)
                    }
                    fun stampKf(prop: KeyframeProperty, frame: Int, value: Vec3, curve: EasingCurve, interp: InterpolationType) {
                        upsertVec3Keyframe(node.id, frame, prop, value, interp)
                        val lastIdx = keyframes.indexOfLast {
                            it.targetNodeId == node.id && it.targetBoneId == null && it.frame == frame && it.property == prop
                        }
                        if (lastIdx >= 0) {
                            keyframes[lastIdx] = keyframes[lastIdx].copy(easing = curve, interpolation = interp)
                        }
                    }

                    when (mode) {
                        "spin", "wheel_roll" -> {
                            val steps = 9
                            val totalDeg = 360f * cycles * speed
                            for (s in 0 until steps) {
                                val t = s.toFloat() / (steps - 1).toFloat()
                                val f = startFrame + kotlin.math.round(frameSpan * t).toInt()
                                stampKf(KeyframeProperty.ROTATION, f, baseRot + axisVec(totalDeg * t), EasingCurve.LINEAR, InterpolationType.LINEAR)
                            }
                            commandLogs.add("ANIMATE_PROP_LOOP[${node.name}]: mode=$mode axis=$axis deg=${"%.1f".format(totalDeg)} f$startFrame->$endFrame")
                        }
                        "bob" -> {
                            val steps = 17
                            for (s in 0 until steps) {
                                val t = s.toFloat() / (steps - 1).toFloat()
                                val f = startFrame + kotlin.math.round(frameSpan * t).toInt()
                                val dy = amplitude * kotlin.math.sin((2.0 * PI * cycles * t)).toFloat()
                                stampKf(KeyframeProperty.POSITION, f, Vec3(basePos.x, basePos.y + dy, basePos.z), EasingCurve.EASE_IN_OUT, InterpolationType.EASE_IN_OUT)
                            }
                            commandLogs.add("ANIMATE_PROP_LOOP[${node.name}]: mode=bob amp=$amplitude cycles=$cycles f$startFrame->$endFrame")
                        }
                        "sway" -> {
                            val steps = 17
                            val ampDeg = if (amplitude > 2.0f) amplitude else amplitude * 25.0f
                            for (s in 0 until steps) {
                                val t = s.toFloat() / (steps - 1).toFloat()
                                val f = startFrame + kotlin.math.round(frameSpan * t).toInt()
                                val delta = ampDeg * kotlin.math.sin((2.0 * PI * cycles * t)).toFloat()
                                stampKf(KeyframeProperty.ROTATION, f, baseRot + axisVec(delta), EasingCurve.EASE_IN_OUT, InterpolationType.EASE_IN_OUT)
                            }
                            commandLogs.add("ANIMATE_PROP_LOOP[${node.name}]: mode=sway axis=$axis ampDeg=${"%.1f".format(ampDeg)} f$startFrame->$endFrame")
                        }
                        "pulse" -> {
                            val steps = 17
                            for (s in 0 until steps) {
                                val t = s.toFloat() / (steps - 1).toFloat()
                                val f = startFrame + kotlin.math.round(frameSpan * t).toInt()
                                val factor = (1.0f + amplitude * kotlin.math.sin((2.0 * PI * cycles * t)).toFloat()).coerceAtLeast(0.05f)
                                stampKf(KeyframeProperty.SCALE, f, baseScale * factor, EasingCurve.EASE_IN_OUT, InterpolationType.EASE_IN_OUT)
                            }
                            commandLogs.add("ANIMATE_PROP_LOOP[${node.name}]: mode=pulse amp=$amplitude cycles=$cycles f$startFrame->$endFrame")
                        }
                        else -> {
                            commandLogs.add("ANIMATE_PROP_LOOP[${node.name}]: unknown mode '$mode' (use spin/wheel_roll/bob/sway/pulse).")
                        }
                    }
                    onUpdateTotalFrames(endFrame)
                }
            }

            "setup_turntable" -> {
                val camName = j.optString("name", "Turntable_Cam").trim().ifBlank { "Turntable_Cam" }
                val targetName = j.optString("target", "").trim()
                val radius = j.optDouble("radius", 6.0).toFloat().coerceIn(0.5f, 200f)
                val height = j.optDouble("height", 2.2).toFloat()
                val startFrame = j.optInt("start_frame", 0).coerceIn(0, 18_000)
                val endFrame = j.optInt("end_frame", 120).coerceIn(startFrame + 1, 18_000)
                val startAngleDeg = j.optDouble("start_angle_deg", 0.0)
                val sweepDeg = j.optDouble("sweep_deg", 360.0)
                val fov = j.optDouble("fov", 44.0).toFloat().coerceIn(15f, 120f)
                val makeActive = j.optBoolean("make_active", true)

                val targetIdx = if (targetName.isNotEmpty()) findNodeIndex(targetName) else -1
                val center = if (targetIdx >= 0) {
                    val b = ProjectTelemetryBuilder.computeNodeWorldBounds(nodes[targetIdx])
                    Vec3((b.min.x + b.max.x) * 0.5f, (b.min.y + b.max.y) * 0.5f, (b.min.z + b.max.z) * 0.5f)
                } else {
                    Vec3(0f, 1f, 0f)
                }

                if (makeActive) {
                    for (k in nodes.indices) {
                        val existingCam = nodes[k].camera
                        if (nodes[k].nodeType == NodeType.CAMERA && existingCam != null && existingCam.isActive) {
                            nodes[k] = nodes[k].copy(camera = existingCam.copy(isActive = false))
                        }
                    }
                }

                fun orbitPoseAt(t: Double): Pair<Vec3, Vec3> {
                    val rad = (startAngleDeg + sweepDeg * t) * PI / 180.0
                    val pos = Vec3(
                        center.x + radius * kotlin.math.sin(rad).toFloat(),
                        center.y + height,
                        center.z + radius * kotlin.math.cos(rad).toFloat()
                    )
                    val dir = Vec3(center.x - pos.x, center.y - pos.y, center.z - pos.z).normalized()
                    val horiz = kotlin.math.sqrt(dir.x * dir.x + dir.z * dir.z).coerceAtLeast(0.0001f)
                    val yawDeg = (atan2(dir.x.toDouble(), -dir.z.toDouble()) * 180.0 / PI).toFloat()
                    val pitchDeg = (atan2(dir.y.toDouble(), horiz.toDouble()) * 180.0 / PI).toFloat()
                    return pos to Vec3(pitchDeg, yawDeg, 0f)
                }

                val (initPos, initRot) = orbitPoseAt(0.0)
                val existingIdx = findNodeIndex(camName)
                val camNode = if (existingIdx >= 0 && nodes[existingIdx].nodeType == NodeType.CAMERA) {
                    val updated = nodes[existingIdx].copy(
                        transform = Transform3D(position = initPos, rotation = initRot),
                        camera = (nodes[existingIdx].camera ?: CameraData()).copy(
                            fov = fov,
                            isActive = makeActive,
                            lookAtTargetNodeId = if (targetIdx >= 0) nodes[targetIdx].id else null
                        )
                    )
                    nodes[existingIdx] = updated
                    updated
                } else {
                    val created = SceneNode(
                        name = camName,
                        nodeType = NodeType.CAMERA,
                        primitiveKind = PrimitiveKind.CUSTOM,
                        transform = Transform3D(position = initPos, rotation = initRot),
                        camera = CameraData(
                            fov = fov,
                            isActive = makeActive,
                            lookAtTargetNodeId = if (targetIdx >= 0) nodes[targetIdx].id else null
                        )
                    )
                    nodes.add(created)
                    onNodeCreated()
                    created
                }

                keyframes.removeAll {
                    it.targetNodeId == camNode.id && it.targetBoneId == null &&
                        (it.property == KeyframeProperty.POSITION || it.property == KeyframeProperty.ROTATION) &&
                        it.frame in startFrame..endFrame
                }

                val samples = 13
                val span = (endFrame - startFrame).coerceAtLeast(1)
                for (s in 0 until samples) {
                    val t = s.toDouble() / (samples - 1).toDouble()
                    val f = startFrame + kotlin.math.round(span * t).toInt()
                    val (pos, rot) = orbitPoseAt(t)
                    upsertVec3Keyframe(camNode.id, f, KeyframeProperty.POSITION, pos, InterpolationType.LINEAR)
                    upsertVec3Keyframe(camNode.id, f, KeyframeProperty.ROTATION, rot, InterpolationType.LINEAR)
                    for (k in keyframes.indices) {
                        val kf = keyframes[k]
                        if (kf.targetNodeId == camNode.id && kf.frame == f &&
                            (kf.property == KeyframeProperty.POSITION || kf.property == KeyframeProperty.ROTATION)
                        ) {
                            keyframes[k] = kf.copy(easing = EasingCurve.LINEAR, interpolation = InterpolationType.LINEAR)
                        }
                    }
                }
                onUpdateTotalFrames(endFrame)
                commandLogs.add("SETUP_TURNTABLE[$camName]: target=${targetName.ifBlank { "origin" }} r=$radius h=$height samples=$samples f$startFrame->$endFrame")
            }

            "prepare_game_ready" -> {
                val targetName = j.optString("name", "").trim()
                val targetTris = j.optInt("target_tris", 40_000).coerceIn(200, 120_000)
                val uvRes = j.optInt("uv_res", 1024).coerceIn(256, 4096)
                val targetHeight = j.optDouble("target_height", 0.0).toFloat()
                val idx = if (targetName.isNotEmpty()) findNodeIndex(targetName) else nodes.indexOfFirst { it.mesh != null }
                if (idx >= 0 && nodes[idx].mesh != null) {
                    var node = nodes[idx]
                    var curMesh = node.mesh ?: return true
                    val beforeTris = curMesh.triangleCount
                    if (curMesh.triangleCount > targetTris) {
                        curMesh = if (com.example.engine.mesh.NativeMeshUvProBridge.hasNativeAccel) {
                            val opt = com.example.engine.mesh.NativeMeshUvProBridge.optimizeMeshPro(curMesh, targetTris)
                            if (opt.ok) opt.mesh else com.example.engine.model.NativeModelingBridge.optimizeMeshLod(curMesh, targetTris)
                        } else {
                            com.example.engine.model.NativeModelingBridge.optimizeMeshLod(curMesh, targetTris)
                        }
                    }
                    val uvNativeOut = if (com.example.engine.mesh.NativeMeshUvProBridge.hasNativeAccel) {
                        com.example.engine.mesh.NativeMeshUvProBridge.unwrapUvXatlas(curMesh, resolution = uvRes, padding = 4)
                    } else null
                    val (packedMesh, stats) = if (uvNativeOut != null && uvNativeOut.ok) {
                        uvNativeOut.mesh to com.example.engine.model.UvPackStats(
                            resolution = uvNativeOut.atlasWidth.coerceAtLeast(uvRes),
                            paddingPx = 4,
                            preRotateDeg = 0,
                            coveragePercent = uvNativeOut.utilizationPercent,
                            chartCount = uvNativeOut.chartCount,
                            elapsedMs = uvNativeOut.elapsedMs
                        )
                    } else {
                        val uvResOut = com.example.engine.model.NativeUvBakerBridge.autoUvUnwrapAndPack(
                            mesh = curMesh,
                            resolution = uvRes,
                            paddingPx = 8,
                            preRotateDeg = 90
                        )
                        uvResOut.mesh to com.example.engine.model.UvPackStats(
                            resolution = uvRes,
                            paddingPx = 8,
                            preRotateDeg = 90,
                            coveragePercent = uvResOut.coveragePercent,
                            chartCount = uvResOut.chartCount,
                            elapsedMs = uvResOut.elapsedMs
                        )
                    }
                    node = node.copy(mesh = packedMesh, uvPackStats = stats)
                    if (targetHeight > 0f) {
                        node = com.example.engine.model.SurfaceFoliageEngine.setRealHeight(node, targetHeight)
                        val wb = ProjectTelemetryBuilder.computeNodeWorldBounds(node)
                        node = node.copy(
                            transform = node.transform.copy(
                                position = node.transform.position.copy(y = node.transform.position.y - wb.min.y)
                            )
                        )
                    }
                    nodes[idx] = node
                    val afterTris = node.mesh?.triangleCount ?: 0
                    commandLogs.add("PREPARE_GAME_READY[${node.name}]: tris $beforeTris -> $afterTris uv=${uvRes}px height=${if (targetHeight > 0f) "${"%.2f".format(targetHeight)}m" else "unchanged"}")
                } else {
                    commandLogs.add("PREPARE_GAME_READY[$targetName]: warning - mesh node not found.")
                }
            }

            else -> return false
        }
        return true
    }

    private fun handlePhase3SpatialRecipeCommand(
        op: String,
        j: JSONObject,
        nodes: MutableList<SceneNode>,
        onNodeCreated: () -> Unit,
        findNodeIndex: (String) -> Int,
        uniqueName: (String) -> String,
        commandLogs: MutableList<String>
    ): Boolean {
        when (op) {
            "place_relative" -> {
                val childName = j.optString("child", "").trim()
                val targetName = j.optString("target", "").trim()
                val relation = j.optString("relation", "on_top").trim().lowercase()
                val gap = j.optDouble("gap", 0.0).toFloat()
                val offsetX = j.optDouble("offset_x", 0.0).toFloat()
                val offsetZ = j.optDouble("offset_z", 0.0).toFloat()
                val faceTarget = j.optBoolean("face_target", false)
                val cIdx = findNodeIndex(childName)
                val tIdx = findNodeIndex(targetName)
                if (cIdx < 0 || tIdx < 0) {
                    commandLogs.add("PLACE_RELATIVE[$childName -> $targetName]: warning - node not found.")
                } else {
                    val tb = ProjectTelemetryBuilder.computeNodeWorldBounds(nodes[tIdx])
                    val cb = ProjectTelemetryBuilder.computeNodeWorldBounds(nodes[cIdx])
                    val tCenter = Vec3((tb.min.x + tb.max.x) * 0.5f, (tb.min.y + tb.max.y) * 0.5f, (tb.min.z + tb.max.z) * 0.5f)
                    val cCenter = Vec3((cb.min.x + cb.max.x) * 0.5f, (cb.min.y + cb.max.y) * 0.5f, (cb.min.z + cb.max.z) * 0.5f)
                    val curPos = nodes[cIdx].transform.position
                    val delta = when (relation) {
                        "on_top", "top", "above" -> Vec3(
                            (tCenter.x + offsetX) - cCenter.x,
                            (tb.max.y + gap) - cb.min.y,
                            (tCenter.z + offsetZ) - cCenter.z
                        )
                        "left" -> Vec3(
                            (tb.min.x - gap) - cb.max.x + offsetX,
                            tb.min.y - cb.min.y,
                            (tCenter.z + offsetZ) - cCenter.z
                        )
                        "right" -> Vec3(
                            (tb.max.x + gap) - cb.min.x + offsetX,
                            tb.min.y - cb.min.y,
                            (tCenter.z + offsetZ) - cCenter.z
                        )
                        "front" -> Vec3(
                            (tCenter.x + offsetX) - cCenter.x,
                            tb.min.y - cb.min.y,
                            (tb.max.z + gap) - cb.min.z + offsetZ
                        )
                        "back", "behind" -> Vec3(
                            (tCenter.x + offsetX) - cCenter.x,
                            tb.min.y - cb.min.y,
                            (tb.min.z - gap) - cb.max.z + offsetZ
                        )
                        "center" -> Vec3(
                            (tCenter.x + offsetX) - cCenter.x,
                            (tCenter.y + gap) - cCenter.y,
                            (tCenter.z + offsetZ) - cCenter.z
                        )
                        else -> Vec3(
                            (tCenter.x + offsetX) - cCenter.x,
                            (tb.max.y + gap) - cb.min.y,
                            (tCenter.z + offsetZ) - cCenter.z
                        )
                    }
                    val newPos = curPos + delta
                    var newRot = nodes[cIdx].transform.rotation
                    if (faceTarget) {
                        val yaw = (atan2((tCenter.x - newPos.x).toDouble(), (tCenter.z - newPos.z).toDouble()) * 180.0 / PI).toFloat()
                        newRot = newRot.copy(y = yaw)
                    }
                    nodes[cIdx] = nodes[cIdx].copy(transform = nodes[cIdx].transform.copy(position = newPos, rotation = newRot))
                    commandLogs.add("PLACE_RELATIVE[$childName]: $relation '$targetName' gap=$gap face=$faceTarget")
                }
            }

            "add_radial_ring" -> {
                val prefix = j.optString("prefix", "Ring").trim().ifBlank { "Ring" }
                val count = j.optInt("count", 8).coerceIn(1, 64)
                val cx = j.optDouble("cx", 0.0).toFloat()
                val cy = j.optDouble("cy", 0.5).toFloat()
                val cz = j.optDouble("cz", 0.0).toFloat()
                val radius = j.optDouble("radius", 3.0).toFloat().coerceIn(0.1f, 200f)
                val kind = parsePrimitiveKind(j.optString("kind", "cube"))
                val size = Vec3(
                    j.optDouble("sx", 0.5).toFloat().coerceIn(0.01f, 100f),
                    j.optDouble("sy", 1.0).toFloat().coerceIn(0.01f, 100f),
                    j.optDouble("sz", 0.5).toFloat().coerceIn(0.01f, 100f)
                )
                val colorHex = parseColorHex(j.optString("color", "#94A3B8"))
                val metallic = j.optDouble("metallic", 0.0).toFloat().coerceIn(0f, 1f)
                val roughness = j.optDouble("roughness", 0.5).toFloat().coerceIn(0.04f, 1f)
                val faceCenter = j.optBoolean("face_center", true)
                val startAngleDeg = j.optDouble("start_angle_deg", 0.0)
                val sweepDeg = j.optDouble("sweep_deg", 360.0)
                val denom = if (kotlin.math.abs(sweepDeg) >= 359.9) count.toDouble() else (count - 1).coerceAtLeast(1).toDouble()
                val mesh = PrimitiveMeshFactory.createPrimitive(kind)
                for (i in 0 until count) {
                    val deg = startAngleDeg + sweepDeg * (i.toDouble() / denom)
                    val rad = deg * PI / 180.0
                    val px = cx + radius * kotlin.math.sin(rad).toFloat()
                    val pz = cz + radius * kotlin.math.cos(rad).toFloat()
                    val ry = if (faceCenter) {
                        (atan2((cx - px).toDouble(), (cz - pz).toDouble()) * 180.0 / PI).toFloat()
                    } else 0f
                    val name = uniqueName("${prefix}_$i")
                    nodes.add(
                        SceneNode(
                            name = name,
                            nodeType = NodeType.MESH,
                            primitiveKind = kind,
                            transform = Transform3D(position = Vec3(px, cy, pz), rotation = Vec3(0f, ry, 0f), scale = size),
                            mesh = mesh,
                            material = MaterialData(name = "$name Mat", baseColor = colorHex, metallic = metallic, roughness = roughness)
                        )
                    )
                    onNodeCreated()
                }
                commandLogs.add("ADD_RADIAL_RING[$prefix]: count=$count radius=$radius sweep=$sweepDeg")
            }

            "add_scatter_zone" -> {
                val prefix = j.optString("prefix", "Prop").trim().ifBlank { "Prop" }
                val count = j.optInt("count", 16).coerceIn(1, 64)
                val cx = j.optDouble("cx", 0.0).toFloat()
                val cy = j.optDouble("cy", 0.0).toFloat()
                val cz = j.optDouble("cz", 0.0).toFloat()
                val radiusX = j.optDouble("radius_x", 8.0).toFloat().coerceIn(0.5f, 200f)
                val radiusZ = j.optDouble("radius_z", 8.0).toFloat().coerceIn(0.5f, 200f)
                val kindRaw = j.optString("kind", "rock").trim().lowercase()
                val isRock = kindRaw == "rock" || kindRaw == "boulder" || kindRaw == "stone" || kindRaw == "icosphere"
                val primKind = if (isRock) PrimitiveKind.CUSTOM else parsePrimitiveKind(kindRaw)
                val baseMesh = if (isRock) {
                    MeshModifiersAdvanced.applyLowPolyFacet(PrimitiveMeshFactory.createPrimitive(PrimitiveKind.SPHERE), 0.18f)
                } else {
                    PrimitiveMeshFactory.createPrimitive(primKind)
                }
                val minScale = j.optDouble("min_scale", 0.4).toFloat().coerceIn(0.05f, 20f)
                val maxScale = j.optDouble("max_scale", 1.2).toFloat().coerceIn(minScale, 25f)
                val colorHex = parseColorHex(j.optString("color", "#64748B"))
                val roughness = j.optDouble("roughness", 0.75).toFloat().coerceIn(0.04f, 1f)
                val seed = j.optInt("seed", 42)
                val clearRadius = j.optDouble("clear_radius", 1.5).toFloat().coerceAtLeast(0f)
                val rng = kotlin.random.Random(seed)
                var placed = 0
                var attempts = 0
                val maxAttempts = count * 12
                while (placed < count && attempts < maxAttempts) {
                    attempts++
                    val ang = rng.nextDouble() * 2.0 * PI
                    val rr = kotlin.math.sqrt(rng.nextDouble())
                    val ox = (kotlin.math.cos(ang) * rr * radiusX).toFloat()
                    val oz = (kotlin.math.sin(ang) * rr * radiusZ).toFloat()
                    if (kotlin.math.sqrt(ox * ox + oz * oz) < clearRadius) continue
                    val s = minScale + rng.nextFloat() * (maxScale - minScale)
                    val ry = rng.nextFloat() * 360f
                    val name = uniqueName("${prefix}_$placed")
                    var node = SceneNode(
                        name = name,
                        nodeType = NodeType.MESH,
                        primitiveKind = primKind,
                        transform = Transform3D(position = Vec3(cx + ox, cy, cz + oz), rotation = Vec3(0f, ry, 0f), scale = Vec3(s, s, s)),
                        mesh = baseMesh,
                        material = MaterialData(name = "$name Mat", baseColor = colorHex, metallic = 0f, roughness = roughness)
                    )
                    val wb = ProjectTelemetryBuilder.computeNodeWorldBounds(node)
                    node = node.copy(transform = node.transform.copy(position = node.transform.position.copy(y = node.transform.position.y + (cy - wb.min.y))))
                    nodes.add(node)
                    onNodeCreated()
                    placed++
                }
                commandLogs.add("ADD_SCATTER_ZONE[$prefix]: placed=$placed clearRadius=$clearRadius seed=$seed")
            }

            else -> return false
        }
        return true
    }

    private fun handlePhase3WorldAndCinemaRecipeCommand(
        op: String,
        j: JSONObject,
        nodes: MutableList<SceneNode>,
        keyframes: MutableList<Keyframe>,
        cameraCuts: MutableList<CameraCutMarker>,
        fps: Int,
        onUpdateTotalFrames: (Int) -> Unit,
        onNodeCreated: () -> Unit,
        findNodeIndex: (String) -> Int,
        uniqueName: (String) -> String,
        upsertVec3Keyframe: (String, Int, KeyframeProperty, Vec3, InterpolationType) -> Unit,
        commandLogs: MutableList<String>
    ): Boolean {
        fun computeTargetCenterAndRadius(targetName: String): Pair<Vec3, Float> {
            val tIdx = if (targetName.isNotEmpty()) findNodeIndex(targetName) else -1
            if (tIdx >= 0) {
                val b = ProjectTelemetryBuilder.computeNodeWorldBounds(nodes[tIdx])
                val cx = (b.min.x + b.max.x) * 0.5f
                val cy = (b.min.y + b.max.y) * 0.5f
                val cz = (b.min.z + b.max.z) * 0.5f
                val w = b.max.x - b.min.x
                val h = b.max.y - b.min.y
                val d = b.max.z - b.min.z
                return Vec3(cx, cy, cz) to (0.5f * kotlin.math.sqrt(w * w + h * h + d * d)).coerceAtLeast(0.5f)
            }
            val visibleMeshes = nodes.filter { it.visible && it.nodeType == NodeType.MESH && it.mesh != null }
            val nonGround = visibleMeshes.filter {
                val b = ProjectTelemetryBuilder.computeNodeWorldBounds(it)
                !((b.max.y - b.min.y) < 0.05f && ((b.max.x - b.min.x) >= 10f || (b.max.z - b.min.z) >= 10f))
            }
            if (nonGround.isEmpty()) return Vec3(0f, 1f, 0f) to 2.0f
            var minX = Float.MAX_VALUE; var minY = Float.MAX_VALUE; var minZ = Float.MAX_VALUE
            var maxX = -Float.MAX_VALUE; var maxY = -Float.MAX_VALUE; var maxZ = -Float.MAX_VALUE
            for (n in nonGround) {
                val b = ProjectTelemetryBuilder.computeNodeWorldBounds(n)
                if (b.min.x < minX) minX = b.min.x; if (b.min.y < minY) minY = b.min.y; if (b.min.z < minZ) minZ = b.min.z
                if (b.max.x > maxX) maxX = b.max.x; if (b.max.y > maxY) maxY = b.max.y; if (b.max.z > maxZ) maxZ = b.max.z
            }
            val w = maxX - minX; val h = maxY - minY; val d = maxZ - minZ
            return Vec3((minX + maxX) * 0.5f, (minY + maxY) * 0.5f, (minZ + maxZ) * 0.5f) to (0.5f * kotlin.math.sqrt(w * w + h * h + d * d)).coerceAtLeast(0.5f)
        }

        fun lookAtRotation(pos: Vec3, target: Vec3): Vec3 {
            val dir = Vec3(target.x - pos.x, target.y - pos.y, target.z - pos.z).normalized()
            val horiz = kotlin.math.sqrt(dir.x * dir.x + dir.z * dir.z).coerceAtLeast(0.0001f)
            val yawDeg = (atan2(dir.x.toDouble(), -dir.z.toDouble()) * 180.0 / PI).toFloat()
            val pitchDeg = (atan2(dir.y.toDouble(), horiz.toDouble()) * 180.0 / PI).toFloat()
            return Vec3(pitchDeg, yawDeg, 0f)
        }

        fun deactivateAllCameras() {
            for (k in nodes.indices) {
                val cam = nodes[k].camera
                if (nodes[k].nodeType == NodeType.CAMERA && cam != null && cam.isActive) {
                    nodes[k] = nodes[k].copy(camera = cam.copy(isActive = false))
                }
            }
        }

        when (op) {
            "frame_camera" -> {
                val camName = j.optString("name", "Frame_Cam").trim().ifBlank { "Frame_Cam" }
                val targetName = j.optString("target", "").trim()
                val angleDeg = j.optDouble("angle_deg", 30.0)
                val elevDeg = j.optDouble("elevation_deg", 18.0).coerceIn(-60.0, 80.0)
                val fill = j.optDouble("fill", 0.65).toFloat().coerceIn(0.2f, 0.95f)
                val fov = j.optDouble("fov", 44.0).toFloat().coerceIn(15f, 120f)
                val makeActive = j.optBoolean("make_active", true)
                val (center, sphereR) = computeTargetCenterAndRadius(targetName)
                val fovRad = fov * PI / 180.0
                val dist = (sphereR / (kotlin.math.sin(fovRad * 0.5).toFloat().coerceAtLeast(0.1f) * fill)).coerceIn(1.2f, 180f)
                val azim = angleDeg * PI / 180.0
                val elev = elevDeg * PI / 180.0
                val camPos = Vec3(
                    center.x + (dist * kotlin.math.cos(elev) * kotlin.math.sin(azim)).toFloat(),
                    center.y + (dist * kotlin.math.sin(elev)).toFloat(),
                    center.z + (dist * kotlin.math.cos(elev) * kotlin.math.cos(azim)).toFloat()
                )
                val camRot = lookAtRotation(camPos, center)
                if (makeActive) deactivateAllCameras()
                val tIdx = if (targetName.isNotEmpty()) findNodeIndex(targetName) else -1
                val lookAtId = if (tIdx >= 0) nodes[tIdx].id else null
                val existingIdx = findNodeIndex(camName)
                if (existingIdx >= 0 && nodes[existingIdx].nodeType == NodeType.CAMERA) {
                    nodes[existingIdx] = nodes[existingIdx].copy(
                        transform = Transform3D(position = camPos, rotation = camRot),
                        camera = (nodes[existingIdx].camera ?: CameraData()).copy(fov = fov, isActive = makeActive, lookAtTargetNodeId = lookAtId)
                    )
                } else {
                    nodes.add(
                        SceneNode(
                            name = camName,
                            nodeType = NodeType.CAMERA,
                            primitiveKind = PrimitiveKind.CUSTOM,
                            transform = Transform3D(position = camPos, rotation = camRot),
                            camera = CameraData(fov = fov, isActive = makeActive, lookAtTargetNodeId = lookAtId)
                        )
                    )
                    onNodeCreated()
                }
                commandLogs.add("FRAME_CAMERA[$camName]: target=${targetName.ifBlank { "scene" }} dist=${"%.2f".format(dist)} fill=$fill fov=$fov")
            }

            "add_lighting_rig" -> {
                val preset = j.optString("preset", "STUDIO_3PT").trim().uppercase()
                val targetName = j.optString("target", "").trim()
                val radius = j.optDouble("radius", 6.0).toFloat().coerceIn(1.5f, 120f)
                val height = j.optDouble("height", 4.0).toFloat().coerceIn(0.5f, 120f)
                val inKeyI = j.optDouble("key_intensity", 1.2).toFloat()
                val inFillI = j.optDouble("fill_intensity", 0.45).toFloat()
                val inRimI = j.optDouble("rim_intensity", 0.6).toFloat()
                val inKeyC = j.optString("key_color", "#FFF5E4").trim()
                val inFillC = j.optString("fill_color", "#B9D8FF").trim()
                val inRimC = j.optString("rim_color", "#FFE4B5").trim()
                data class RigSpec(val keyC: String, val fillC: String, val rimC: String, val keyI: Float, val fillI: Float, val rimI: Float)
                val spec = when (preset) {
                    "DRAMATIC_NOIR" -> RigSpec("#E2E8F0", "#475569", "#94A3B8", 1.35f, 0.2f, 0.85f)
                    "SUNSET_WARM" -> RigSpec("#FFB067", "#7DD3FC", "#FDE047", 1.35f, 0.4f, 0.75f)
                    "NEON_CYBER" -> RigSpec("#22D3EE", "#E879F9", "#38BDF8", 1.25f, 0.9f, 0.95f)
                    "MOONLIT_NIGHT" -> RigSpec("#93C5FD", "#334155", "#60A5FA", 0.85f, 0.25f, 0.55f)
                    "PRODUCT_SOFT" -> RigSpec("#FFFFFF", "#E2E8F0", "#F8FAFC", 1.15f, 0.75f, 0.65f)
                    else -> RigSpec("#FFF5E4", "#B9D8FF", "#FFE4B5", 1.2f, 0.45f, 0.6f)
                }
                val keyColorHex = if (inKeyC != "#FFF5E4" || preset == "STUDIO_3PT") parseColorHex(inKeyC) else parseColorHex(spec.keyC)
                val fillColorHex = if (inFillC != "#B9D8FF" || preset == "STUDIO_3PT") parseColorHex(inFillC) else parseColorHex(spec.fillC)
                val rimColorHex = if (inRimC != "#FFE4B5" || preset == "STUDIO_3PT") parseColorHex(inRimC) else parseColorHex(spec.rimC)
                val keyInt = (if (kotlin.math.abs(inKeyI - 1.2f) > 0.001f || preset == "STUDIO_3PT") inKeyI else spec.keyI).coerceIn(0f, 8f)
                val fillInt = (if (kotlin.math.abs(inFillI - 0.45f) > 0.001f || preset == "STUDIO_3PT") inFillI else spec.fillI).coerceIn(0f, 8f)
                val rimInt = (if (kotlin.math.abs(inRimI - 0.6f) > 0.001f || preset == "STUDIO_3PT") inRimI else spec.rimI).coerceIn(0f, 8f)

                // Clean starter studio lights so lights never stack past hardware budget
                nodes.removeAll { it.nodeType == NodeType.LIGHT && (it.name == "Key Light" || it.name == "Fill Light" || it.name.startsWith("Rig_")) }
                val (center, _) = computeTargetCenterAndRadius(targetName)
                val keyPos = Vec3(center.x + radius * 0.75f, center.y + height, center.z + radius * 0.65f)
                val fillPos = Vec3(center.x - radius * 0.85f, center.y + height * 0.55f, center.z + radius * 0.5f)
                val rimPos = Vec3(center.x - radius * 0.25f, center.y + height * 0.8f, center.z - radius * 0.9f)
                nodes.add(
                    SceneNode(
                        name = "Rig_Key",
                        nodeType = NodeType.LIGHT,
                        primitiveKind = PrimitiveKind.CUSTOM,
                        transform = Transform3D(position = keyPos, rotation = lookAtRotation(keyPos, center)),
                        light = LightData(lightType = LightType.DIRECTIONAL, color = keyColorHex, intensity = keyInt, range = radius * 6f, castShadows = true)
                    )
                )
                nodes.add(
                    SceneNode(
                        name = "Rig_Fill",
                        nodeType = NodeType.LIGHT,
                        primitiveKind = PrimitiveKind.CUSTOM,
                        transform = Transform3D(position = fillPos, rotation = lookAtRotation(fillPos, center)),
                        light = LightData(lightType = LightType.POINT, color = fillColorHex, intensity = fillInt, range = radius * 3.5f, castShadows = false)
                    )
                )
                nodes.add(
                    SceneNode(
                        name = "Rig_Rim",
                        nodeType = NodeType.LIGHT,
                        primitiveKind = PrimitiveKind.CUSTOM,
                        transform = Transform3D(position = rimPos, rotation = lookAtRotation(rimPos, center)),
                        light = LightData(lightType = LightType.POINT, color = rimColorHex, intensity = rimInt, range = radius * 3.5f, castShadows = false)
                    )
                )
                onNodeCreated(); onNodeCreated(); onNodeCreated()
                commandLogs.add("ADD_LIGHTING_RIG[$preset]: spawned Rig_Key/Rig_Fill/Rig_Rim around ${targetName.ifBlank { "origin" }}")
            }

            "add_arch_or_frame" -> {
                val prefix = j.optString("prefix", "Arch").trim().ifBlank { "Arch" }
                val width = j.optDouble("width", 3.0).toFloat().coerceIn(0.6f, 40f)
                val height = j.optDouble("height", 3.2).toFloat().coerceIn(0.8f, 40f)
                val depth = j.optDouble("depth", 0.4).toFloat().coerceIn(0.1f, 10f)
                val thickness = j.optDouble("thickness", 0.35).toFloat().coerceIn(0.08f, width * 0.45f)
                val px = j.optDouble("px", 0.0).toFloat()
                val py = j.optDouble("py", 0.0).toFloat()
                val pz = j.optDouble("pz", 0.0).toFloat()
                val rotY = j.optDouble("rot_y", 0.0).toFloat()
                val colorHex = parseColorHex(j.optString("color", "#CBD5E1"))
                val roughness = j.optDouble("roughness", 0.6).toFloat().coerceIn(0.04f, 1f)
                val archSegsRaw = j.optInt("arch_segments", 0)
                val archSegs = if (archSegsRaw > 0) archSegsRaw.coerceIn(3, 16) else 0
                val mesh = PrimitiveMeshFactory.createPrimitive(PrimitiveKind.CUBE)
                val radY = rotY * PI / 180.0
                val cosY = kotlin.math.cos(radY).toFloat()
                val sinY = kotlin.math.sin(radY).toFloat()
                fun worldPos(lx: Float, ly: Float, lz: Float): Vec3 = Vec3(px + lx * cosY + lz * sinY, py + ly, pz - lx * sinY + lz * cosY)
                val pillarSpanHalf = (width - thickness) * 0.5f
                val pillarH = if (archSegs > 0) (height - width * 0.5f).coerceAtLeast(0.4f) else (height - thickness).coerceAtLeast(0.4f)
                for ((side, sx) in listOf("L" to -pillarSpanHalf, "R" to pillarSpanHalf)) {
                    nodes.add(
                        SceneNode(
                            name = "${prefix}_Pillar_$side",
                            nodeType = NodeType.MESH,
                            primitiveKind = PrimitiveKind.CUBE,
                            transform = Transform3D(position = worldPos(sx, pillarH * 0.5f, 0f), rotation = Vec3(0f, rotY, 0f), scale = Vec3(thickness, pillarH, depth)),
                            mesh = mesh,
                            material = MaterialData(name = "${prefix}_Pillar_$side Mat", baseColor = colorHex, metallic = 0f, roughness = roughness)
                        )
                    )
                    onNodeCreated()
                }
                if (archSegs == 0) {
                    nodes.add(
                        SceneNode(
                            name = "${prefix}_Lintel",
                            nodeType = NodeType.MESH,
                            primitiveKind = PrimitiveKind.CUBE,
                            transform = Transform3D(position = worldPos(0f, pillarH + thickness * 0.5f, 0f), rotation = Vec3(0f, rotY, 0f), scale = Vec3(width, thickness, depth)),
                            mesh = mesh,
                            material = MaterialData(name = "${prefix}_Lintel Mat", baseColor = colorHex, metallic = 0f, roughness = roughness)
                        )
                    )
                    onNodeCreated()
                } else {
                    val archR = pillarSpanHalf
                    val segLen = (PI * archR / archSegs).toFloat() * 1.12f
                    for (s in 0 until archSegs) {
                        val theta = PI * (s + 0.5) / archSegs.toDouble()
                        val lx = (-archR * kotlin.math.cos(theta)).toFloat()
                        val ly = pillarH + (archR * kotlin.math.sin(theta)).toFloat()
                        val rollDeg = ((theta - PI * 0.5) * 180.0 / PI).toFloat()
                        nodes.add(
                            SceneNode(
                                name = "${prefix}_Seg_$s",
                                nodeType = NodeType.MESH,
                                primitiveKind = PrimitiveKind.CUBE,
                                transform = Transform3D(position = worldPos(lx, ly, 0f), rotation = Vec3(0f, rotY, rollDeg), scale = Vec3(segLen, thickness, depth)),
                                mesh = mesh,
                                material = MaterialData(name = "${prefix}_Seg_$s Mat", baseColor = colorHex, metallic = 0f, roughness = roughness)
                            )
                        )
                        onNodeCreated()
                    }
                }
                commandLogs.add("ADD_ARCH_OR_FRAME[$prefix]: w=$width h=$height segs=$archSegs")
            }

            "add_building_block" -> {
                val prefix = j.optString("prefix", "Bldg").trim().ifBlank { "Bldg" }
                val px = j.optDouble("px", 0.0).toFloat()
                val py = j.optDouble("py", 0.0).toFloat()
                val pz = j.optDouble("pz", 0.0).toFloat()
                val width = j.optDouble("width", 6.0).toFloat().coerceIn(2f, 60f)
                val depth = j.optDouble("depth", 6.0).toFloat().coerceIn(2f, 60f)
                val floors = j.optInt("floors", 4).coerceIn(1, 30)
                val floorHeight = j.optDouble("floor_height", 3.0).toFloat().coerceIn(2f, 8f)
                val style = j.optString("style", "modern").trim().lowercase()
                val roof = j.optString("roof", "flat").trim().lowercase()
                val grouped = j.optBoolean("grouped", true)
                val wallHex = parseColorHex(j.optString("wall_color", "#64748B"))
                val winHex = parseColorHex(j.optString("window_color", "#FDE68A"))
                val darkGlassHex = parseColorHex("#1E293B")
                val litRatio = j.optDouble("lit_ratio", 0.5).toFloat().coerceIn(0f, 1f)
                val rng = kotlin.random.Random(j.optInt("seed", 42))
                val cubeMesh = PrimitiveMeshFactory.createPrimitive(PrimitiveKind.CUBE)
                val coneMesh = PrimitiveMeshFactory.createPrimitive(PrimitiveKind.CONE)
                val totalH = floors * floorHeight
                val rootNode = if (grouped) {
                    Phase4WorldAndCharacterRecipes.createGroupRootNode(prefix, Vec3(px, py, pz), 0f, nodes, uniqueName, onNodeCreated)
                } else null
                val parentId = rootNode?.id
                val ox = if (grouped) 0f else px
                val oy = if (grouped) 0f else py
                val oz = if (grouped) 0f else pz

                val wallMetallic = when (style) {
                    "cyber" -> 0.45f
                    "industrial" -> 0.55f
                    "classic" -> 0.02f
                    else -> 0.08f
                }
                val wallRoughness = when (style) {
                    "cyber" -> 0.28f
                    "industrial" -> 0.62f
                    "classic" -> 0.85f
                    else -> 0.72f
                }
                // Main body grounded at oy
                nodes.add(
                    SceneNode(
                        parentId = parentId,
                        name = "${prefix}_Body",
                        nodeType = NodeType.MESH,
                        primitiveKind = PrimitiveKind.CUBE,
                        transform = Transform3D(position = Vec3(ox, oy + totalH * 0.5f, oz), scale = Vec3(width, totalH, depth)),
                        mesh = cubeMesh,
                        material = MaterialData(name = "${prefix}_Body Mat", baseColor = wallHex, metallic = wallMetallic, roughness = wallRoughness)
                    )
                )
                onNodeCreated()
                // Architectural style trims
                when (style) {
                    "classic" -> {
                        nodes.add(SceneNode(parentId = parentId, name = "${prefix}_Cornice", nodeType = NodeType.MESH, primitiveKind = PrimitiveKind.CUBE,
                            transform = Transform3D(position = Vec3(ox, oy + totalH + 0.1f, oz), scale = Vec3(width + 0.55f, 0.35f, depth + 0.55f)),
                            mesh = cubeMesh, material = MaterialData(name = "${prefix}_Cornice Mat", baseColor = parseColorHex("#E2E8F0"), metallic = 0f, roughness = 0.75f)))
                        onNodeCreated()
                    }
                    "cyber" -> {
                        val neonColor = parseColorHex("#22D3EE")
                        nodes.add(SceneNode(parentId = parentId, name = "${prefix}_NeonTrim", nodeType = NodeType.MESH, primitiveKind = PrimitiveKind.CUBE,
                            transform = Transform3D(position = Vec3(ox, oy + totalH + 0.15f, oz), scale = Vec3(width + 0.3f, 0.18f, depth + 0.3f)),
                            mesh = cubeMesh, material = MaterialData(name = "${prefix}_Neon Mat", baseColor = neonColor, metallic = 0f, roughness = 0.2f, emissionStrength = 2.0f, emissionColor = neonColor)))
                        onNodeCreated()
                    }
                    "industrial" -> {
                        nodes.add(SceneNode(parentId = parentId, name = "${prefix}_Chimney", nodeType = NodeType.MESH, primitiveKind = PrimitiveKind.CYLINDER,
                            transform = Transform3D(position = Vec3(ox - width * 0.28f, oy + totalH + 1.4f, oz - depth * 0.2f), scale = Vec3(0.7f, 2.8f, 0.7f)),
                            mesh = PrimitiveMeshFactory.createPrimitive(PrimitiveKind.CYLINDER), material = MaterialData(name = "${prefix}_Chimney Mat", baseColor = parseColorHex("#475569"), metallic = 0.6f, roughness = 0.55f)))
                        onNodeCreated()
                    }
                }
                // Roof parapet + roof geometry (flat | gable | spire)
                nodes.add(
                    SceneNode(
                        parentId = parentId,
                        name = "${prefix}_Roof_Parapet",
                        nodeType = NodeType.MESH,
                        primitiveKind = PrimitiveKind.CUBE,
                        transform = Transform3D(position = Vec3(ox, oy + totalH + 0.2f, oz), scale = Vec3(width + 0.25f, 0.4f, depth + 0.25f)),
                        mesh = cubeMesh,
                        material = MaterialData(name = "${prefix}_Parapet Mat", baseColor = wallHex, metallic = wallMetallic, roughness = wallRoughness)
                    )
                )
                when (roof) {
                    "gable" -> {
                        val roofH = (minOf(width, depth) * 0.38f).coerceIn(1.2f, 6.0f)
                        nodes.add(SceneNode(parentId = parentId, name = "${prefix}_Roof_Gable", nodeType = NodeType.MESH, primitiveKind = PrimitiveKind.PYRAMID,
                            transform = Transform3D(position = Vec3(ox, oy + totalH + 0.4f + roofH * 0.5f, oz), scale = Vec3(width + 0.4f, roofH, depth + 0.4f)),
                            mesh = PrimitiveMeshFactory.createPrimitive(PrimitiveKind.PYRAMID), material = MaterialData(name = "${prefix}_Gable Mat", baseColor = parseColorHex("#7C2D12"), metallic = 0.05f, roughness = 0.75f)))
                    }
                    "spire" -> {
                        val spireH = (totalH * 0.35f).coerceIn(2.5f, 10.0f)
                        nodes.add(SceneNode(parentId = parentId, name = "${prefix}_Roof_Spire", nodeType = NodeType.MESH, primitiveKind = PrimitiveKind.CONE,
                            transform = Transform3D(position = Vec3(ox, oy + totalH + 0.4f + spireH * 0.5f, oz), scale = Vec3(minOf(width, depth) * 0.28f, spireH, minOf(width, depth) * 0.28f)),
                            mesh = coneMesh, material = MaterialData(name = "${prefix}_Spire Mat", baseColor = parseColorHex("#94A3B8"), metallic = 0.75f, roughness = 0.25f)))
                    }
                    else -> {
                        nodes.add(
                            SceneNode(
                                parentId = parentId,
                                name = "${prefix}_Roof_HVAC",
                                nodeType = NodeType.MESH,
                                primitiveKind = PrimitiveKind.CUBE,
                                transform = Transform3D(position = Vec3(ox + width * 0.18f, oy + totalH + 0.85f, oz - depth * 0.15f), scale = Vec3(width * 0.22f, 0.9f, depth * 0.22f)),
                                mesh = cubeMesh,
                                material = MaterialData(name = "${prefix}_HVAC Mat", baseColor = parseColorHex("#475569"), metallic = 0.45f, roughness = 0.45f)
                            )
                        )
                    }
                }
                onNodeCreated(); onNodeCreated()
                // Front-facade window strips capped at max 32 nodes
                val cols = (width / 1.8f).toInt().coerceIn(2, 6)
                val maxFloors = (32 / cols).coerceAtLeast(1)
                val shownFloors = floors.coerceAtMost(maxFloors)
                val winW = (width / cols) * 0.56f
                val winH = floorHeight * 0.48f
                var winCount = 0
                outerWin@ for (f in 0 until shownFloors) {
                    val wy = oy + (f + 0.55f) * floorHeight
                    for (c in 0 until cols) {
                        if (winCount >= 32) break@outerWin
                        val wx = ox - width * 0.5f + (c + 0.5f) * (width / cols)
                        val isLit = rng.nextFloat() < litRatio
                        nodes.add(
                            SceneNode(
                                parentId = parentId,
                                name = "${prefix}_Win_${f}_$c",
                                nodeType = NodeType.MESH,
                                primitiveKind = PrimitiveKind.CUBE,
                                transform = Transform3D(position = Vec3(wx, wy, oz + depth * 0.5f + 0.03f), scale = Vec3(winW, winH, 0.06f)),
                                mesh = cubeMesh,
                                material = MaterialData(
                                    name = "${prefix}_Win Mat",
                                    baseColor = if (isLit) winHex else darkGlassHex,
                                    metallic = if (isLit) 0.0f else 0.2f,
                                    roughness = if (isLit) 0.25f else 0.12f,
                                    emissionStrength = if (isLit) 1.4f else 0.0f,
                                    emissionColor = if (isLit) winHex else darkGlassHex
                                )
                            )
                        )
                        onNodeCreated()
                        winCount++
                    }
                }
                commandLogs.add("ADD_BUILDING_BLOCK[$prefix]: style=$style roof=$roof grouped=$grouped floors=$floors totalH=${"%.1f".format(totalH)} windows=$winCount")
            }

            "add_street_segment" -> {
                val prefix = j.optString("prefix", "Street").trim().ifBlank { "Street" }
                val px = j.optDouble("px", 0.0).toFloat()
                val py = j.optDouble("py", 0.0).toFloat()
                val pz = j.optDouble("pz", 0.0).toFloat()
                val length = j.optDouble("length", 24.0).toFloat().coerceIn(4f, 160f)
                val roadW = j.optDouble("road_width", 6.0).toFloat().coerceIn(2f, 24f)
                val sidewalkW = j.optDouble("sidewalk_width", 2.0).toFloat().coerceIn(0.5f, 10f)
                val lampCount = j.optInt("lamp_count", 4).coerceIn(0, 12)
                val rotY = j.optDouble("rot_y", 0.0).toFloat()
                val wetRoughness = j.optDouble("wet_roughness", 0.25).toFloat().coerceIn(0.06f, 1f)
                val grouped = j.optBoolean("grouped", true)
                val cubeMesh = PrimitiveMeshFactory.createPrimitive(PrimitiveKind.CUBE)
                val cylMesh = PrimitiveMeshFactory.createPrimitive(PrimitiveKind.CYLINDER)
                val rootNode = if (grouped) {
                    Phase4WorldAndCharacterRecipes.createGroupRootNode(prefix, Vec3(px, py, pz), rotY, nodes, uniqueName, onNodeCreated)
                } else null
                val parentId = rootNode?.id
                val radY = rotY * PI / 180.0
                val cosY = kotlin.math.cos(radY).toFloat()
                val sinY = kotlin.math.sin(radY).toFloat()
                fun wPos(lx: Float, ly: Float, lz: Float): Vec3 =
                    if (grouped) Vec3(lx, ly, lz)
                    else Vec3(px + lx * cosY + lz * sinY, py + ly, pz - lx * sinY + lz * cosY)
                val childRotY = if (grouped) 0f else rotY
                // Grounded road slab (minY == py / localY == 0)
                nodes.add(
                    SceneNode(
                        parentId = parentId,
                        name = "${prefix}_Road",
                        nodeType = NodeType.MESH,
                        primitiveKind = PrimitiveKind.CUBE,
                        transform = Transform3D(position = wPos(0f, 0.04f, 0f), rotation = Vec3(0f, childRotY, 0f), scale = Vec3(roadW, 0.08f, length)),
                        mesh = cubeMesh,
                        material = MaterialData(name = "${prefix}_Road Mat", baseColor = parseColorHex("#1E293B"), metallic = 0.05f, roughness = wetRoughness)
                    )
                )
                onNodeCreated()
                // Left & right raised sidewalks (height = 0.16m, minY == 0)
                val curbOff = roadW * 0.5f + sidewalkW * 0.5f
                for ((side, lx) in listOf("L" to -curbOff, "R" to curbOff)) {
                    nodes.add(
                        SceneNode(
                            parentId = parentId,
                            name = "${prefix}_Sidewalk_$side",
                            nodeType = NodeType.MESH,
                            primitiveKind = PrimitiveKind.CUBE,
                            transform = Transform3D(position = wPos(lx, 0.08f, 0f), rotation = Vec3(0f, childRotY, 0f), scale = Vec3(sidewalkW, 0.16f, length)),
                            mesh = cubeMesh,
                            material = MaterialData(name = "${prefix}_Sidewalk Mat", baseColor = parseColorHex("#64748B"), metallic = 0f, roughness = 0.85f)
                        )
                    )
                    onNodeCreated()
                }
                // Dashed lane markings (up to 12)
                val dashCount = (length / 3.0f).toInt().coerceIn(1, 12)
                for (d in 0 until dashCount) {
                    val lz = -length * 0.5f + (d + 0.5f) * (length / dashCount)
                    nodes.add(
                        SceneNode(
                            parentId = parentId,
                            name = "${prefix}_Dash_$d",
                            nodeType = NodeType.MESH,
                            primitiveKind = PrimitiveKind.CUBE,
                            transform = Transform3D(position = wPos(0f, 0.09f, lz), rotation = Vec3(0f, childRotY, 0f), scale = Vec3(0.14f, 0.02f, 1.3f)),
                            mesh = cubeMesh,
                            material = MaterialData(name = "${prefix}_Dash Mat", baseColor = parseColorHex("#E2E8F0"), metallic = 0f, roughness = 0.6f)
                        )
                    )
                    onNodeCreated()
                }
                // Alternating streetlamp poles with emissive heads (0 hardware point lights!)
                for (l in 0 until lampCount) {
                    val sideSign = if (l % 2 == 0) -1f else 1f
                    val lx = sideSign * (roadW * 0.5f + 0.35f)
                    val lz = if (lampCount == 1) 0f else (-length * 0.42f + l * (length * 0.84f / (lampCount - 1)))
                    nodes.add(
                        SceneNode(
                            parentId = parentId,
                            name = "${prefix}_LampPole_$l",
                            nodeType = NodeType.MESH,
                            primitiveKind = PrimitiveKind.CYLINDER,
                            transform = Transform3D(position = wPos(lx, 2.26f, lz), rotation = Vec3(0f, childRotY, 0f), scale = Vec3(0.12f, 4.2f, 0.12f)),
                            mesh = cylMesh,
                            material = MaterialData(name = "${prefix}_Pole Mat", baseColor = parseColorHex("#334155"), metallic = 0.7f, roughness = 0.35f)
                        )
                    )
                    nodes.add(
                        SceneNode(
                            parentId = parentId,
                            name = "${prefix}_LampHead_$l",
                            nodeType = NodeType.MESH,
                            primitiveKind = PrimitiveKind.CUBE,
                            transform = Transform3D(position = wPos(lx - sideSign * 0.35f, 4.35f, lz), rotation = Vec3(0f, childRotY, 0f), scale = Vec3(0.55f, 0.14f, 0.25f)),
                            mesh = cubeMesh,
                            material = MaterialData(
                                name = "${prefix}_LampHead Mat",
                                baseColor = parseColorHex("#FDE68A"),
                                metallic = 0f,
                                roughness = 0.2f,
                                emissionStrength = 2.0f,
                                emissionColor = parseColorHex("#FBBF24")
                            )
                        )
                    )
                    onNodeCreated(); onNodeCreated()
                }
                commandLogs.add("ADD_STREET_SEGMENT[$prefix]: len=$length roadW=$roadW lamps=$lampCount grouped=$grouped (0 extra point lights)")
            }

            "add_storyboard_shots" -> {
                val targetName = j.optString("target", "").trim()
                val rawShots = j.optString("shots", "wide,closeup,orbit")
                val shotList = rawShots.split(',').map { it.trim().lowercase() }.filter { it.isNotEmpty() }.take(6)
                val secPerShot = j.optDouble("seconds_per_shot", 2.5).toFloat().coerceIn(0.5f, 30f)
                val radius = j.optDouble("radius", 6.0).toFloat().coerceIn(1.0f, 150f)
                val height = j.optDouble("height", 2.2).toFloat()
                val fov = j.optDouble("fov", 44.0).toFloat().coerceIn(15f, 120f)
                val trackingMode = j.optString("tracking_mode", "STATIC").trim().uppercase()
                val (staticCenter, sphereR) = computeTargetCenterAndRadius(targetName)
                val tIdx = if (targetName.isNotEmpty()) findNodeIndex(targetName) else -1
                val lookAtId = if (tIdx >= 0) nodes[tIdx].id else null
                val targetPosKfs = if (lookAtId != null) {
                    keyframes.filter { it.targetNodeId == lookAtId && it.property == KeyframeProperty.POSITION }.sortedBy { it.frame }
                } else emptyList()
                fun sampleTargetCenter(frame: Int): Vec3 {
                    if (trackingMode != "FOLLOW" || targetPosKfs.isEmpty()) return staticCenter
                    if (frame <= targetPosKfs.first().frame) return targetPosKfs.first().vec3Value
                    if (frame >= targetPosKfs.last().frame) return targetPosKfs.last().vec3Value
                    for (k in 0 until targetPosKfs.size - 1) {
                        val a = targetPosKfs[k]
                        val b = targetPosKfs[k + 1]
                        if (frame in a.frame..b.frame) {
                            val span = (b.frame - a.frame).coerceAtLeast(1).toFloat()
                            val t = (frame - a.frame).toFloat() / span
                            return Vec3(
                                a.vec3Value.x + (b.vec3Value.x - a.vec3Value.x) * t,
                                a.vec3Value.y + (b.vec3Value.y - a.vec3Value.y) * t,
                                a.vec3Value.z + (b.vec3Value.z - a.vec3Value.z) * t
                            )
                        }
                    }
                    return staticCenter
                }
                val framesPerShot = (secPerShot * fps).toInt().coerceAtLeast(15)
                if (shotList.isNotEmpty()) {
                    deactivateAllCameras()
                    shotList.forEachIndexed { idx, shotKind ->
                        val startF = idx * framesPerShot
                        val midF = (startF + (idx + 1) * framesPerShot) / 2
                        val endF = (idx + 1) * framesPerShot
                        val camName = "Story_${idx + 1}_$shotKind"
                        fun offsetPair(): Pair<Vec3, Vec3> = when (shotKind) {
                            "wide" -> Vec3(radius * 1.4f, height * 1.3f, radius * 1.4f) to Vec3(radius * 1.15f, height * 1.15f, radius * 1.2f)
                            "hero_push" -> Vec3(0f, height * 0.85f, radius * 1.1f) to Vec3(0f, height * 0.65f, radius * 0.62f)
                            "closeup" -> Vec3(sphereR * 0.85f, sphereR * 0.35f, (sphereR * 2.1f).coerceAtLeast(1.8f)) to Vec3(sphereR * 0.65f, sphereR * 0.3f, (sphereR * 1.85f).coerceAtLeast(1.6f))
                            "low_angle" -> Vec3(-radius * 0.55f, -sphereR * 0.35f, radius * 0.8f) to Vec3(-radius * 0.35f, -sphereR * 0.25f, radius * 0.65f)
                            else -> Vec3(radius * kotlin.math.sin(-0.55).toFloat(), height, radius * kotlin.math.cos(-0.55).toFloat()) to Vec3(radius * kotlin.math.sin(0.75).toFloat(), height, radius * kotlin.math.cos(0.75).toFloat())
                        }
                        val (offStart, offEnd) = offsetPair()
                        val offMid = Vec3((offStart.x + offEnd.x) * 0.5f, (offStart.y + offEnd.y) * 0.5f, (offStart.z + offEnd.z) * 0.5f)
                        val cStart = sampleTargetCenter(startF)
                        val cMid = sampleTargetCenter(midF)
                        val cEnd = sampleTargetCenter(endF)
                        val pStart = Vec3(cStart.x + offStart.x, (cStart.y + offStart.y).coerceAtLeast(if (shotKind == "low_angle") 0.45f else -100f), cStart.z + offStart.z)
                        val pMid = Vec3(cMid.x + offMid.x, (cMid.y + offMid.y).coerceAtLeast(if (shotKind == "low_angle") 0.45f else -100f), cMid.z + offMid.z)
                        val pEnd = Vec3(cEnd.x + offEnd.x, (cEnd.y + offEnd.y).coerceAtLeast(if (shotKind == "low_angle") 0.45f else -100f), cEnd.z + offEnd.z)
                        val camNode = SceneNode(
                            name = camName,
                            nodeType = NodeType.CAMERA,
                            primitiveKind = PrimitiveKind.CUSTOM,
                            transform = Transform3D(position = pStart, rotation = lookAtRotation(pStart, cStart)),
                            camera = CameraData(fov = fov, isActive = idx == 0, lookAtTargetNodeId = lookAtId)
                        )
                        nodes.add(camNode)
                        onNodeCreated()
                        upsertVec3Keyframe(camNode.id, startF, KeyframeProperty.POSITION, pStart, InterpolationType.EASE_IN_OUT)
                        upsertVec3Keyframe(camNode.id, endF, KeyframeProperty.POSITION, pEnd, InterpolationType.EASE_IN_OUT)
                        upsertVec3Keyframe(camNode.id, startF, KeyframeProperty.ROTATION, lookAtRotation(pStart, cStart), InterpolationType.EASE_IN_OUT)
                        upsertVec3Keyframe(camNode.id, endF, KeyframeProperty.ROTATION, lookAtRotation(pEnd, cEnd), InterpolationType.EASE_IN_OUT)
                        if (trackingMode == "FOLLOW" && targetPosKfs.isNotEmpty()) {
                            upsertVec3Keyframe(camNode.id, midF, KeyframeProperty.POSITION, pMid, InterpolationType.EASE_IN_OUT)
                            upsertVec3Keyframe(camNode.id, midF, KeyframeProperty.ROTATION, lookAtRotation(pMid, cMid), InterpolationType.EASE_IN_OUT)
                        }
                        cameraCuts.removeAll { it.frame == startF }
                        cameraCuts.add(CameraCutMarker(id = UUID.randomUUID().toString(), frame = startF, cameraNodeId = camNode.id, blendFrames = 0, label = camName))
                    }
                    cameraCuts.sortBy { it.frame }
                    onUpdateTotalFrames(shotList.size * framesPerShot)
                }
                commandLogs.add("ADD_STORYBOARD_SHOTS: shots=${shotList.size} framesPerShot=$framesPerShot tracking=$trackingMode")
            }

            else -> return false
        }
        return true
    }

    private fun handleSculptRecipeCommand(
        op: String,
        j: JSONObject,
        nodes: MutableList<SceneNode>,
        findNodeIndex: (String) -> Int,
        commandLogs: MutableList<String>,
        onNodeCreated: () -> Unit = {},
        uniqueName: (String) -> String = { it },
        upsertVec3Keyframe: (String, Int, KeyframeProperty, Vec3, InterpolationType, String?) -> Unit = { _, _, _, _, _, _ -> }
    ): Boolean {
        when (op) {
            "sculpt_stroke" -> {
                val targetName = j.optString("name", "").trim()
                val idx = if (targetName.isNotBlank()) findNodeIndex(targetName) else nodes.indexOfFirst { it.mesh != null }
                if (idx < 0 || nodes[idx].mesh == null) {
                    throw IllegalArgumentException("sculpt_stroke: mesh node '$targetName' not found.")
                }
                val brush = com.example.engine.model.SculptBrush.fromString(j.optString("brush", "CLAY"))
                val pos = Vec3(
                    j.optDouble("px", 0.0).toFloat(),
                    j.optDouble("py", 0.0).toFloat(),
                    j.optDouble("pz", 0.0).toFloat()
                )
                val delta = Vec3(
                    j.optDouble("dx", 0.0).toFloat(),
                    j.optDouble("dy", 0.0).toFloat(),
                    j.optDouble("dz", 0.0).toFloat()
                )
                val radius = j.optDouble("radius", 0.4).toFloat().coerceIn(0.02f, 8.0f)
                val strength = j.optDouble("strength", 0.35).toFloat().coerceIn(0.01f, 1.0f)
                val subtract = j.optBoolean("subtract", false)
                val mirrorX = j.optBoolean("mirror_x", true)
                val mirrorY = j.optBoolean("mirror_y", false)
                val mirrorZ = j.optBoolean("mirror_z", false)

                val node = nodes[idx]
                val res = com.example.engine.model.NativeSculptBridge.applyStroke(
                    mesh = node.mesh!!,
                    brush = brush,
                    centerLocal = pos,
                    deltaLocal = delta,
                    radius = radius,
                    strength = strength,
                    subtract = subtract,
                    mirrorX = mirrorX,
                    mirrorY = mirrorY,
                    mirrorZ = mirrorZ
                )
                if (!res.ok) throw IllegalArgumentException("sculpt_stroke failed: ${res.message}")
                if (res.affectedVertices > 0) {
                    nodes[idx] = node.copy(mesh = res.mesh)
                }
                commandLogs.add("SCULPT_STROKE[${node.name}]: brush=${brush.name} affected=${res.affectedVertices} sub=$subtract")
            }

            "sculpt_path" -> {
                val targetName = j.optString("name", "").trim()
                val idx = if (targetName.isNotBlank()) findNodeIndex(targetName) else nodes.indexOfFirst { it.mesh != null }
                if (idx < 0 || nodes[idx].mesh == null) {
                    throw IllegalArgumentException("sculpt_path: mesh node '$targetName' not found.")
                }
                val brush = com.example.engine.model.SculptBrush.fromString(j.optString("brush", "CREASE"))
                val pointsCsv = j.optString("points", "")
                val waypoints = com.example.engine.model.NativeSculptBridge.parsePathPointsCsv(pointsCsv)
                if (waypoints.isEmpty()) {
                    throw IllegalArgumentException("sculpt_path: 'points' must contain 'x1,y1,z1;x2,y2,z2;...' local coordinates.")
                }
                val radius = j.optDouble("radius", 0.3).toFloat().coerceIn(0.02f, 8.0f)
                val strength = j.optDouble("strength", 0.4).toFloat().coerceIn(0.01f, 1.0f)
                val subtract = j.optBoolean("subtract", false)
                val mirrorX = j.optBoolean("mirror_x", true)
                val steps = j.optInt("steps", 12).coerceIn(2, 128)

                val node = nodes[idx]
                val res = com.example.engine.model.NativeSculptBridge.applyPath(
                    mesh = node.mesh!!,
                    brush = brush,
                    points = waypoints,
                    radius = radius,
                    strength = strength,
                    subtract = subtract,
                    mirrorX = mirrorX,
                    steps = steps
                )
                if (!res.ok) throw IllegalArgumentException("sculpt_path failed: ${res.message}")
                if (res.affectedVertices > 0) {
                    nodes[idx] = node.copy(mesh = res.mesh)
                }
                commandLogs.add("SCULPT_PATH[${node.name}]: brush=${brush.name} waypoints=${waypoints.size} steps=$steps affected=${res.affectedVertices}")
            }

            "sdf_sculpt" -> {
                val rawName = j.optString("name", "Sculpt").trim().ifBlank { "Sculpt" }
                val nodeName = if (findNodeIndex(rawName) >= 0) uniqueName(rawName) else rawName
                val opsCsv = j.optString("ops_csv", "")
                val smoothK = j.optDouble("smooth_k", 0.05).toFloat().coerceIn(0f, 1f)
                val ops = com.example.engine.model.NativeSculptFieldBridge.parseOpsCsv(opsCsv, smoothK)
                if (ops.isEmpty()) {
                    throw IllegalArgumentException("sdf_sculpt: 'ops_csv' must contain valid semicolon rows 'kind,op,k,mirrorX,px,py,pz,a[,b,c,d,e]'.")
                }
                val resolution = j.optInt("resolution", 48).coerceIn(
                    com.example.engine.model.NativeSculptFieldBridge.MIN_RESOLUTION,
                    com.example.engine.model.NativeSculptFieldBridge.MAX_RESOLUTION
                )
                val noiseAmp = j.optDouble("noise_amp", 0.0).toFloat().coerceIn(-0.5f, 0.5f)
                val noiseFreq = j.optDouble("noise_freq", 4.0).toFloat().coerceIn(0.1f, 64f)
                val roi = com.example.engine.model.NativeSculptFieldBridge.parseRoiCsv(j.optString("roi_csv", ""))
                val colorHex = parseColorHex(j.optString("color", "#EAB89B"))
                val roughness = j.optDouble("roughness", 0.45).toFloat().coerceIn(0.04f, 1f)
                val metallic = j.optDouble("metallic", 0.0).toFloat().coerceIn(0f, 1f)
                val pos = Vec3(
                    j.optDouble("px", 0.0).toFloat(),
                    j.optDouble("py", 0.0).toFloat(),
                    j.optDouble("pz", 0.0).toFloat()
                )
                val bakeCreviceAo = j.optBoolean("bake_crevice_ao", true)

                val extracted = com.example.engine.model.NativeSculptFieldBridge.extractSdfMesh(
                    ops = ops,
                    resolution = resolution,
                    defaultSmoothK = smoothK,
                    noiseAmp = noiseAmp,
                    noiseFreq = noiseFreq,
                    roi = roi
                )
                if (extracted.vertexCount == 0 || extracted.triangleCount == 0) {
                    throw IllegalArgumentException("sdf_sculpt: SDF produced an empty mesh for '$nodeName'.")
                }

                val vc = extracted.vertexCount
                val useAo = bakeCreviceAo && vc > 0
                val rawMesh = if (useAo) {
                    val cr = ((colorHex shr 16) and 0xFFL).toFloat() / 255f
                    val cg = ((colorHex shr 8) and 0xFFL).toFloat() / 255f
                    val cb = (colorHex and 0xFFL).toFloat() / 255f
                    val vColors = FloatArray(vc * 3)
                    for (i in 0 until vc) {
                        vColors[i * 3] = cr
                        vColors[i * 3 + 1] = cg
                        vColors[i * 3 + 2] = cb
                    }
                    val base = MeshData(
                        vertices = extracted.vertices,
                        normals = extracted.normals,
                        uvs = extracted.uvs,
                        indices = extracted.indices,
                        colors = vColors,
                        useVertexColors = true
                    )
                    com.example.engine.model.VertexAoBaker.bakeMultiPartCreviceAndCavityAo(
                        mesh = base,
                        partIds = IntArray(vc) { 0 },
                        strength = 0.28f,
                        cavityStrength = 0.26f,
                        contactStrength = 0.30f
                    )
                } else {
                    MeshData(
                        vertices = extracted.vertices,
                        normals = extracted.normals,
                        uvs = extracted.uvs,
                        indices = extracted.indices
                    )
                }

                nodes.add(
                    SceneNode(
                        name = nodeName,
                        nodeType = NodeType.MESH,
                        primitiveKind = PrimitiveKind.CUSTOM,
                        transform = Transform3D(position = pos),
                        mesh = rawMesh,
                        material = MaterialData(
                            name = "$nodeName Mat",
                            baseColor = if (useAo) 0xFFFFFFFFL else colorHex,
                            metallic = metallic,
                            roughness = roughness
                        )
                    )
                )
                onNodeCreated()
                commandLogs.add(
                    "SDF_SCULPT[$nodeName]: ops=${ops.size} res=$resolution verts=$vc tris=${extracted.triangleCount} ao=$useAo roi=${roi != null}"
                )
            }

            "bake_pbr_atlas" -> {
                val targetName = j.optString("name", "").trim()
                val idx = findNodeIndex(targetName)
                if (idx < 0) throw IllegalArgumentException("bake_pbr_atlas: node '$targetName' not found.")
                val node = nodes[idx]
                val mesh = node.mesh ?: throw IllegalArgumentException("bake_pbr_atlas: node '${node.name}' has no mesh.")
                val vc = mesh.vertices.size / 3
                if (vc <= 0 || mesh.indices.size < 3) {
                    throw IllegalArgumentException("bake_pbr_atlas: node '${node.name}' has empty geometry.")
                }

                // Synthesize safe box/planar UVs in [0.04, 0.96] when missing or degenerate
                val hasValidUvs = mesh.uvs.size >= vc * 2 && run {
                    var minU = Float.POSITIVE_INFINITY; var maxU = Float.NEGATIVE_INFINITY
                    var minV = Float.POSITIVE_INFINITY; var maxV = Float.NEGATIVE_INFINITY
                    for (i in 0 until vc) {
                        val u = mesh.uvs[i * 2]; val v = mesh.uvs[i * 2 + 1]
                        if (u < minU) minU = u; if (u > maxU) maxU = u
                        if (v < minV) minV = v; if (v > maxV) maxV = v
                    }
                    (maxU - minU) > 1e-4f || (maxV - minV) > 1e-4f
                }
                val activeUvs = if (hasValidUvs) {
                    mesh.uvs
                } else {
                    var bminX = Float.POSITIVE_INFINITY; var bminY = Float.POSITIVE_INFINITY; var bminZ = Float.POSITIVE_INFINITY
                    var bmaxX = Float.NEGATIVE_INFINITY; var bmaxY = Float.NEGATIVE_INFINITY; var bmaxZ = Float.NEGATIVE_INFINITY
                    for (i in 0 until vc) {
                        val vx = mesh.vertices[i * 3]; val vy = mesh.vertices[i * 3 + 1]; val vz = mesh.vertices[i * 3 + 2]
                        if (vx < bminX) bminX = vx; if (vy < bminY) bminY = vy; if (vz < bminZ) bminZ = vz
                        if (vx > bmaxX) bmaxX = vx; if (vy > bmaxY) bmaxY = vy; if (vz > bmaxZ) bmaxZ = vz
                    }
                    val sx = (bmaxX - bminX).coerceAtLeast(1e-4f)
                    val sy = (bmaxY - bminY).coerceAtLeast(1e-4f)
                    val sz = (bmaxZ - bminZ).coerceAtLeast(1e-4f)
                    FloatArray(vc * 2).also { out ->
                        for (i in 0 until vc) {
                            val nx = kotlin.math.abs(mesh.normals.getOrElse(i * 3) { 0f })
                            val ny = kotlin.math.abs(mesh.normals.getOrElse(i * 3 + 1) { 1f })
                            val nz = kotlin.math.abs(mesh.normals.getOrElse(i * 3 + 2) { 0f })
                            val px = (mesh.vertices[i * 3] - bminX) / sx
                            val py = (mesh.vertices[i * 3 + 1] - bminY) / sy
                            val pz = (mesh.vertices[i * 3 + 2] - bminZ) / sz
                            val (ru, rv) = when {
                                nx >= ny && nx >= nz -> pz to py
                                ny >= nx && ny >= nz -> px to pz
                                else -> px to py
                            }
                            out[i * 2] = 0.04f + ru.coerceIn(0f, 1f) * 0.92f
                            out[i * 2 + 1] = 0.04f + rv.coerceIn(0f, 1f) * 0.92f
                        }
                    }
                }

                val preset = com.example.engine.gl.NativeSmartPbrAtlasBridge.SmartPbrPreset.fromString(
                    j.optString("preset", "skin_pro")
                )
                val resolution = j.optInt("resolution", 1024).coerceIn(
                    com.example.engine.gl.NativeSmartPbrAtlasBridge.MIN_RESOLUTION,
                    com.example.engine.gl.NativeSmartPbrAtlasBridge.MAX_RESOLUTION
                )
                val colorStr = j.optString("color", "").trim()
                val secColorStr = j.optString("secondary_color", "").trim()
                val baseRgb = if (colorStr.isNotEmpty()) (parseColorHex(colorStr) and 0xFFFFFFL).toInt() else preset.defaultBaseColorRgb
                val secRgb = if (secColorStr.isNotEmpty()) (parseColorHex(secColorStr) and 0xFFFFFFL).toInt() else preset.defaultSecondaryColorRgb
                val wear = j.optDouble("wear", 0.35).toFloat().coerceIn(0f, 1f)
                val aoStrength = j.optDouble("ao_strength", 0.5).toFloat().coerceIn(0f, 1f)
                val detailScale = j.optDouble("detail_scale", 4.0).toFloat().coerceIn(0.2f, 20f)
                val stitch = j.optDouble("stitch", 0.4).toFloat().coerceIn(0f, 1f)

                val hpName = j.optString("high_poly_name", "").trim()
                val hpMesh = if (hpName.isNotEmpty()) {
                    val hpIdx = findNodeIndex(hpName)
                    if (hpIdx >= 0) nodes[hpIdx].mesh else null
                } else null

                val bake = com.example.engine.gl.NativeSmartPbrAtlasBridge.bakeSmartPbrAtlas(
                    vertices = mesh.vertices,
                    normals = mesh.normals,
                    uvs = activeUvs,
                    indices = mesh.indices,
                    resolution = resolution,
                    preset = preset,
                    baseColorRgb = baseRgb,
                    secondaryColorRgb = secRgb,
                    wearStrength = wear,
                    aoStrength = aoStrength,
                    detailScale = detailScale,
                    stitchStrength = stitch,
                    gutterPx = 8,
                    hpVertices = hpMesh?.vertices,
                    hpNormals = hpMesh?.normals,
                    hpIndices = hpMesh?.indices
                )

                val safeSlug = node.name.replace(Regex("[^A-Za-z0-9_-]"), "_").ifBlank { "asset" }
                val outDir = java.io.File(System.getProperty("java.io.tmpdir") ?: ".", "draftrig_pbr_atlas")
                outDir.mkdirs()
                val albedoFile = java.io.File(outDir, "${safeSlug}_${preset.slug}_albedo.png")
                val normalFile = java.io.File(outDir, "${safeSlug}_${preset.slug}_normal.png")
                val roughFile = java.io.File(outDir, "${safeSlug}_${preset.slug}_roughness.png")
                val metalFile = java.io.File(outDir, "${safeSlug}_${preset.slug}_metallic.png")
                val heightFile = java.io.File(outDir, "${safeSlug}_${preset.slug}_height.png")

                com.example.engine.gl.NativeSmartPbrAtlasBridge.writeArgbPng(albedoFile, resolution, resolution, bake.albedoArgb)
                com.example.engine.gl.NativeSmartPbrAtlasBridge.writeArgbPng(normalFile, resolution, resolution, bake.normalArgb)
                com.example.engine.gl.NativeSmartPbrAtlasBridge.writeArgbPng(roughFile, resolution, resolution, bake.roughnessArgb)
                com.example.engine.gl.NativeSmartPbrAtlasBridge.writeArgbPng(metalFile, resolution, resolution, bake.metallicArgb)
                com.example.engine.gl.NativeSmartPbrAtlasBridge.writeArgbPng(heightFile, resolution, resolution, bake.heightArgb)

                val updatedMesh = if (hasValidUvs) mesh else mesh.copy(uvs = activeUvs)
                val updatedMat = node.material.copy(
                    texturePath = albedoFile.absolutePath,
                    normalMapPath = normalFile.absolutePath,
                    roughnessMapPath = roughFile.absolutePath,
                    metallicMapPath = metalFile.absolutePath,
                    heightMapPath = heightFile.absolutePath,
                    normalStrength = 1.0f,
                    aoStrength = aoStrength
                )
                nodes[idx] = node.copy(mesh = updatedMesh, material = updatedMat)
                commandLogs.add(
                    "BAKE_PBR_ATLAS[${node.name}]: preset=${preset.slug} res=$resolution filled=${bake.filledTexels} dilated=${bake.dilatedTexels} hp=${hpMesh != null} native=${bake.usedNative}"
                )
            }

            "erode_terrain" -> {
                val rawName = j.optString("name", "Eroded_Terrain").trim().ifBlank { "Eroded_Terrain" }
                val nodeName = if (findNodeIndex(rawName) >= 0) uniqueName(rawName) else rawName
                val size = j.optDouble("size", 24.0).toFloat().coerceIn(2f, 200f)
                val height = j.optDouble("height", 5.5).toFloat().coerceIn(0.2f, 50f)
                val grid = j.optInt("grid", 64).coerceIn(
                    com.example.engine.model.NativeWorldNatureBridge.MIN_GRID,
                    com.example.engine.model.NativeWorldNatureBridge.MAX_GRID
                )
                val droplets = j.optInt("droplets", 25_000).coerceIn(0, com.example.engine.model.NativeWorldNatureBridge.MAX_DROPLETS)
                val thermalSteps = j.optInt("thermal_steps", 8).coerceIn(0, com.example.engine.model.NativeWorldNatureBridge.MAX_THERMAL_STEPS)
                val talusDeg = j.optDouble("talus_deg", 42.0).toFloat().coerceIn(20f, 70f)
                val seed = j.optInt("seed", 42)
                val pos = Vec3(
                    j.optDouble("px", 0.0).toFloat(),
                    j.optDouble("py", 0.0).toFloat(),
                    j.optDouble("pz", 0.0).toFloat()
                )
                val bakeBiomePbr = j.optBoolean("bake_biome_pbr", false)

                val res = com.example.engine.model.NativeWorldNatureBridge.erodeTerrain(
                    gridSize = grid,
                    worldSize = size,
                    heightScale = height,
                    droplets = droplets,
                    thermalSteps = thermalSteps,
                    talusAngleDeg = talusDeg,
                    seed = seed
                )

                var mat = MaterialData(
                    name = "$nodeName Mat",
                    baseColor = 0xFFFFFFFFL,
                    metallic = 0.0f,
                    roughness = 0.88f
                )
                if (bakeBiomePbr && res.mesh.uvs.isNotEmpty() && res.mesh.indices.isNotEmpty()) {
                    val pbrRes = 512
                    val bake = com.example.engine.gl.NativeSmartPbrAtlasBridge.bakeSmartPbrAtlas(
                        vertices = res.mesh.vertices,
                        normals = res.mesh.normals,
                        uvs = res.mesh.uvs,
                        indices = res.mesh.indices,
                        resolution = pbrRes,
                        preset = com.example.engine.gl.NativeSmartPbrAtlasBridge.SmartPbrPreset.TERRAIN_BIOME,
                        gutterPx = 8
                    )
                    val safeSlug = nodeName.replace(Regex("[^A-Za-z0-9_-]"), "_").ifBlank { "terrain" }
                    val outDir = java.io.File(System.getProperty("java.io.tmpdir") ?: ".", "draftrig_pbr_atlas")
                    outDir.mkdirs()
                    val albedoFile = java.io.File(outDir, "${safeSlug}_terrain_biome_albedo.png")
                    val normalFile = java.io.File(outDir, "${safeSlug}_terrain_biome_normal.png")
                    val roughFile = java.io.File(outDir, "${safeSlug}_terrain_biome_roughness.png")
                    val metalFile = java.io.File(outDir, "${safeSlug}_terrain_biome_metallic.png")
                    val heightFile = java.io.File(outDir, "${safeSlug}_terrain_biome_height.png")
                    com.example.engine.gl.NativeSmartPbrAtlasBridge.writeArgbPng(albedoFile, pbrRes, pbrRes, bake.albedoArgb)
                    com.example.engine.gl.NativeSmartPbrAtlasBridge.writeArgbPng(normalFile, pbrRes, pbrRes, bake.normalArgb)
                    com.example.engine.gl.NativeSmartPbrAtlasBridge.writeArgbPng(roughFile, pbrRes, pbrRes, bake.roughnessArgb)
                    com.example.engine.gl.NativeSmartPbrAtlasBridge.writeArgbPng(metalFile, pbrRes, pbrRes, bake.metallicArgb)
                    com.example.engine.gl.NativeSmartPbrAtlasBridge.writeArgbPng(heightFile, pbrRes, pbrRes, bake.heightArgb)
                    mat = mat.copy(
                        texturePath = albedoFile.absolutePath,
                        normalMapPath = normalFile.absolutePath,
                        roughnessMapPath = roughFile.absolutePath,
                        metallicMapPath = metalFile.absolutePath,
                        heightMapPath = heightFile.absolutePath,
                        normalStrength = 1.0f
                    )
                }

                nodes.add(
                    SceneNode(
                        name = nodeName,
                        nodeType = NodeType.MESH,
                        primitiveKind = PrimitiveKind.CUSTOM,
                        transform = Transform3D(position = pos),
                        mesh = res.mesh,
                        material = mat
                    )
                )
                onNodeCreated()
                commandLogs.add(
                    "ERODE_TERRAIN[$nodeName]: grid=$grid size=$size droplets=$droplets thermal=$thermalSteps pbr=$bakeBiomePbr verts=${res.mesh.vertexCount} tris=${res.mesh.triangleCount} native=${res.usedNative}"
                )
            }

            "grow_tree_pro" -> {
                val rawName = j.optString("name", "Hero_Tree").trim().ifBlank { "Hero_Tree" }
                val nodeName = if (findNodeIndex(rawName) >= 0) uniqueName(rawName) else rawName
                val species = com.example.engine.model.NativeWorldNatureBridge.TreeSpecies.fromString(
                    j.optString("species", "oak")
                )
                val height = j.optDouble("height", 5.5).toFloat().coerceIn(1.5f, 25f)
                val crownRadius = j.optDouble("crown_radius", 2.4).toFloat().coerceIn(0.8f, 12f)
                val trunkRadius = j.optDouble("trunk_radius", 0.28).toFloat().coerceIn(0.08f, 2f)
                val attractors = j.optInt("attractors", 220).coerceIn(
                    com.example.engine.model.NativeWorldNatureBridge.MIN_ATTRACTORS,
                    com.example.engine.model.NativeWorldNatureBridge.MAX_ATTRACTORS
                )
                val leafDensity = j.optDouble("leaf_density", 0.85).toFloat().coerceIn(0f, 1f)
                val seed = j.optInt("seed", 42)
                val pos = Vec3(
                    j.optDouble("px", 0.0).toFloat(),
                    j.optDouble("py", 0.0).toFloat(),
                    j.optDouble("pz", 0.0).toFloat()
                )

                val res = com.example.engine.model.NativeWorldNatureBridge.growTreePro(
                    species = species,
                    height = height,
                    crownRadius = crownRadius,
                    trunkRadius = trunkRadius,
                    attractors = attractors,
                    leafDensity = leafDensity,
                    seed = seed
                )

                nodes.add(
                    SceneNode(
                        name = nodeName,
                        nodeType = NodeType.MESH,
                        primitiveKind = PrimitiveKind.CUSTOM,
                        transform = Transform3D(position = pos),
                        mesh = res.mesh,
                        material = MaterialData(
                            name = "$nodeName Mat",
                            baseColor = 0xFFFFFFFFL,
                            metallic = 0.0f,
                            roughness = 0.78f,
                            cullMode = CullMode.NONE
                        )
                    )
                )
                onNodeCreated()
                commandLogs.add(
                    "GROW_TREE_PRO[$nodeName]: species=${species.slug} h=$height verts=${res.mesh.vertexCount} tris=${res.mesh.triangleCount} native=${res.usedNative}"
                )
            }

            "add_wind_grass" -> {
                val rawName = j.optString("name", "Wind_Grass").trim().ifBlank { "Wind_Grass" }
                val nodeName = if (findNodeIndex(rawName) >= 0) uniqueName(rawName) else rawName
                val terrainName = j.optString("terrain_name", "").trim()
                val width = j.optDouble("width", 14.0).toFloat().coerceIn(0.5f, 200f)
                val depth = j.optDouble("depth", 14.0).toFloat().coerceIn(0.5f, 200f)
                val blades = j.optInt("blades", 2000).coerceIn(
                    com.example.engine.model.NativeWorldNatureBridge.MIN_GRASS_BLADES,
                    com.example.engine.model.NativeWorldNatureBridge.MAX_GRASS_BLADES
                )
                val bladeHeight = j.optDouble("height", 0.35).toFloat().coerceIn(0.08f, 1.5f)
                val windLean = j.optDouble("wind_lean", 0.35).toFloat().coerceIn(0f, 1f)
                val seed = j.optInt("seed", 42)
                val pos = Vec3(
                    j.optDouble("px", 0.0).toFloat(),
                    j.optDouble("py", 0.0).toFloat(),
                    j.optDouble("pz", 0.0).toFloat()
                )
                val animateWind = j.optBoolean("animate_wind", true)

                var terrainHeights: FloatArray? = null
                var terrainGrid = 0
                var terrainWorldSize = maxOf(width, depth)
                var terrainOx = 0f
                var terrainOy = 0f
                var terrainOz = 0f
                if (terrainName.isNotEmpty()) {
                    val tIdx = findNodeIndex(terrainName)
                    val tNode = if (tIdx >= 0) nodes[tIdx] else null
                    val tMesh = tNode?.mesh
                    if (tNode != null && tMesh != null && tMesh.vertexCount >= com.example.engine.model.NativeWorldNatureBridge.MIN_GRID * com.example.engine.model.NativeWorldNatureBridge.MIN_GRID) {
                        val vc = tMesh.vertexCount
                        val gCand = kotlin.math.round(kotlin.math.sqrt(vc.toDouble())).toInt()
                        if (gCand >= com.example.engine.model.NativeWorldNatureBridge.MIN_GRID && gCand * gCand == vc) {
                            val hArr = FloatArray(vc)
                            var minX = Float.POSITIVE_INFINITY
                            var maxX = Float.NEGATIVE_INFINITY
                            for (vi in 0 until vc) {
                                val vx = tMesh.vertices[vi * 3]
                                hArr[vi] = tMesh.vertices[vi * 3 + 1]
                                if (vx < minX) minX = vx
                                if (vx > maxX) maxX = vx
                            }
                            terrainHeights = hArr
                            terrainGrid = gCand
                            terrainWorldSize = (maxX - minX).coerceAtLeast(1f)
                            terrainOx = tNode.transform.position.x - pos.x
                            terrainOy = tNode.transform.position.y - pos.y
                            terrainOz = tNode.transform.position.z - pos.z
                        }
                    }
                }

                val res = com.example.engine.model.NativeWorldNatureBridge.buildWindGrass(
                    width = width,
                    depth = depth,
                    bladeCount = blades,
                    bladeHeight = bladeHeight,
                    bladeWidth = 0.045f,
                    windLean = windLean,
                    seed = seed,
                    terrainHeights = terrainHeights,
                    terrainGridSize = terrainGrid,
                    terrainWorldSize = terrainWorldSize,
                    terrainOriginX = terrainOx,
                    terrainOriginY = terrainOy,
                    terrainOriginZ = terrainOz
                )

                val node = SceneNode(
                    name = nodeName,
                    nodeType = NodeType.MESH,
                    primitiveKind = PrimitiveKind.CUSTOM,
                    transform = Transform3D(position = pos),
                    mesh = res.mesh,
                    material = MaterialData(
                        name = "$nodeName Mat",
                        baseColor = 0xFFFFFFFFL,
                        metallic = 0.0f,
                        roughness = 0.65f,
                        cullMode = CullMode.NONE
                    )
                )
                nodes.add(node)
                if (animateWind) {
                    val swayDeg = 1.6f + windLean * 2.2f
                    upsertVec3Keyframe(node.id, 0, KeyframeProperty.ROTATION, Vec3(0f, 0f, -swayDeg), InterpolationType.EASE_IN_OUT, null)
                    upsertVec3Keyframe(node.id, 30, KeyframeProperty.ROTATION, Vec3(0f, 0f, swayDeg), InterpolationType.EASE_IN_OUT, null)
                    upsertVec3Keyframe(node.id, 60, KeyframeProperty.ROTATION, Vec3(0f, 0f, -swayDeg), InterpolationType.EASE_IN_OUT, null)
                }
                onNodeCreated()
                commandLogs.add(
                    "ADD_WIND_GRASS[$nodeName]: blades=$blades conformed=${terrainHeights != null} animate=$animateWind verts=${res.mesh.vertexCount} tris=${res.mesh.triangleCount} native=${res.usedNative}"
                )
            }

            else -> return false
        }
        return true
    }

    private fun handlePhaseD2Command(
        op: String,
        j: JSONObject,
        nodes: MutableList<SceneNode>,
        hiddenLayers: MutableSet<String>,
        renderDisabledLayers: MutableSet<String>,
        getProportionalEdit: () -> com.example.engine.model.ProportionalEditConfig,
        setProportionalEdit: (com.example.engine.model.ProportionalEditConfig) -> Unit,
        findNodeIndex: (String) -> Int,
        commandLogs: MutableList<String>
    ): Boolean {
        when (op) {
            "auto_uv_pack" -> {
                val objName = j.optString("object_name", "").ifBlank { j.optString("name", "") }
                val resolution = j.optInt("resolution", 1024).coerceIn(256, 2048)
                val padding = j.optInt("padding", 8).coerceIn(2, 16)
                val preRotateDeg = j.optInt("pre_rotate_deg", 90)
                val idx = if (objName.isNotBlank()) findNodeIndex(objName) else nodes.indexOfFirst { it.mesh != null }
                if (idx >= 0 && nodes[idx].mesh != null) {
                    val cur = nodes[idx]
                    val xatlasOut = if (com.example.engine.mesh.NativeMeshUvProBridge.hasNativeAccel) {
                        com.example.engine.mesh.NativeMeshUvProBridge.unwrapUvXatlas(
                            mesh = cur.mesh!!,
                            resolution = resolution,
                            padding = padding
                        )
                    } else null
                    if (xatlasOut != null && xatlasOut.ok) {
                        val stats = com.example.engine.model.UvPackStats(
                            resolution = xatlasOut.atlasWidth.coerceAtLeast(resolution),
                            paddingPx = padding,
                            preRotateDeg = 0,
                            coveragePercent = xatlasOut.utilizationPercent,
                            chartCount = xatlasOut.chartCount,
                            elapsedMs = xatlasOut.elapsedMs
                        )
                        nodes[idx] = cur.copy(mesh = xatlasOut.mesh, uvPackStats = stats)
                        commandLogs.add("AUTO_UV_PACK[${cur.name}]: xatlas charts=${xatlasOut.chartCount} coverage=${"%.1f".format(xatlasOut.utilizationPercent)}% (${"%.1f".format(xatlasOut.elapsedMs)}ms)")
                    } else {
                        val res = com.example.engine.model.NativeUvBakerBridge.autoUvUnwrapAndPack(
                            mesh = cur.mesh!!,
                            resolution = resolution,
                            paddingPx = padding,
                            preRotateDeg = preRotateDeg
                        )
                        val stats = com.example.engine.model.UvPackStats(
                            resolution = resolution,
                            paddingPx = padding,
                            preRotateDeg = preRotateDeg,
                            coveragePercent = res.coveragePercent,
                            chartCount = res.chartCount,
                            elapsedMs = res.elapsedMs
                        )
                        nodes[idx] = cur.copy(mesh = res.mesh, uvPackStats = stats)
                        commandLogs.add("AUTO_UV_PACK[${cur.name}]: charts=${res.chartCount} coverage=${"%.1f".format(res.coveragePercent)}% (${res.elapsedMs}ms)")
                    }
                } else {
                    commandLogs.add("AUTO_UV_PACK[$objName]: mesh object not found.")
                }
            }

            "paint_texture_3d" -> {
                val objName = j.optString("object_name", "").ifBlank { j.optString("name", "") }
                val brushStr = j.optString("brush", "BRUSH").trim().uppercase()
                val brush = com.example.engine.model.TexturePaintBrush.entries.firstOrNull { it.name == brushStr }
                    ?: com.example.engine.model.TexturePaintBrush.BRUSH
                val colorHex = j.optString("color_hex", "#FFFFFF")
                val x = j.optDouble("x", 0.0).toFloat()
                val y = j.optDouble("y", 0.0).toFloat()
                val z = j.optDouble("z", 0.0).toFloat()
                val radius = j.optDouble("radius", 0.15).toFloat().coerceIn(0.02f, 2.0f)
                val strength = j.optDouble("strength", 0.8).toFloat().coerceIn(0.05f, 1.0f)
                val mirror = j.optBoolean("mirror", true)
                val idx = if (objName.isNotBlank()) findNodeIndex(objName) else nodes.indexOfFirst { it.mesh != null }
                if (idx >= 0 && nodes[idx].mesh != null) {
                    val cur = nodes[idx]
                    val colorArgb = parseColorHex(colorHex)
                    val cfg = com.example.engine.model.TexturePaintConfig(
                        enabled = true,
                        brush = brush,
                        colorHex = colorArgb,
                        radius = radius,
                        strength = strength,
                        mirrorX = mirror
                    )
                    val outcome = com.example.engine.model.TexturePaintEngine.paintAtLocalPosition(
                        node = cur,
                        localPos = Vec3(x, y, z),
                        config = cfg,
                        pushUndo = true
                    )
                    if (outcome != null) {
                        val nextMesh = outcome.updatedMesh ?: cur.mesh
                        nodes[idx] = cur.copy(mesh = nextMesh)
                        commandLogs.add("PAINT_TEXTURE_3D[${cur.name}]: brush=${brush.name} pixels=${outcome.paintedPixels} mirror=$mirror")
                    }
                } else {
                    commandLogs.add("PAINT_TEXTURE_3D[$objName]: mesh object not found.")
                }
            }

            "mesh_edit_op" -> {
                val objName = j.optString("object_name", "").ifBlank { j.optString("name", "") }
                val opStr = j.optString("edit_op", j.optString("op", "EXTRUDE")).trim().uppercase()
                val editOp = com.example.engine.model.MeshEditOpKind.entries.firstOrNull { it.name == opStr }
                    ?: com.example.engine.model.MeshEditOpKind.EXTRUDE
                val amount = j.optDouble("amount", 0.1).toFloat()
                val propRad = j.optDouble("proportional_radius", 0.0).toFloat()
                val falloffStr = j.optString("falloff", "SMOOTH").trim().uppercase()
                val falloff = com.example.engine.model.ProportionalFalloff.entries.firstOrNull { it.name == falloffStr }
                    ?: com.example.engine.model.ProportionalFalloff.SMOOTH
                val mirror = j.optBoolean("mirror", false)
                val idx = if (objName.isNotBlank()) findNodeIndex(objName) else nodes.indexOfFirst { it.mesh != null }
                if (idx >= 0 && nodes[idx].mesh != null) {
                    val cur = nodes[idx]
                    val propCfg = getProportionalEdit()
                    val effRadius = if (propRad > 0f) propRad else if (propCfg.enabled) propCfg.radius else 0f
                    val updatedMesh = com.example.engine.model.ProportionalAndMeshEditEngine.applyMeshEditOp(
                        mesh = cur.mesh!!,
                        op = editOp,
                        amount = amount,
                        selectedFaceIndex = 0,
                        proportionalRadius = effRadius,
                        falloff = falloff,
                        connectedOnly = propCfg.connectedOnly,
                        mirrorX = mirror || propCfg.mirrorX
                    )
                    nodes[idx] = cur.copy(mesh = updatedMesh)
                    commandLogs.add("MESH_EDIT_OP[${cur.name}]: op=${editOp.name} verts=${updatedMesh.vertexCount} tris=${updatedMesh.triangleCount}")
                } else {
                    commandLogs.add("MESH_EDIT_OP[$objName]: mesh object not found.")
                }
            }

            "bake_high_to_low" -> {
                val highName = j.optString("high_mesh_name", "")
                val lowName = j.optString("low_mesh_name", "")
                val resolution = j.optInt("resolution", 512).coerceIn(256, 1024)
                val bakeNormal = j.optBoolean("bake_normal", true)
                val bakeAo = j.optBoolean("bake_ao", true)
                val bakeAlbedo = j.optBoolean("bake_albedo", true)
                val hiIdx = if (highName.isNotBlank()) findNodeIndex(highName) else nodes.indexOfFirst { it.mesh != null }
                val loIdx = if (lowName.isNotBlank()) findNodeIndex(lowName) else nodes.indexOfLast { it.mesh != null }
                if (hiIdx >= 0 && loIdx >= 0 && nodes[hiIdx].mesh != null && nodes[loIdx].mesh != null) {
                    val hi = nodes[hiIdx]
                    val lo = nodes[loIdx]
                    val loMesh = if (com.example.engine.model.NativeUvBakerBridge.hasValidUvs(lo.mesh!!)) {
                        lo.mesh
                    } else {
                        com.example.engine.model.NativeUvBakerBridge.autoUvUnwrapAndPack(lo.mesh, resolution = resolution).mesh
                    }
                    val baked = com.example.engine.model.NativeUvBakerBridge.bakeHighToLow(
                        highMesh = hi.mesh!!,
                        lowMesh = loMesh,
                        highBaseColorArgb = hi.material.baseColor.toInt() or (0xFF shl 24),
                        resolution = resolution,
                        bakeNormal = bakeNormal,
                        bakeAo = bakeAo,
                        bakeAlbedo = bakeAlbedo
                    )
                    nodes[loIdx] = lo.copy(
                        mesh = loMesh,
                        bakedNormalMapPath = if (bakeNormal) "baked://${lo.id}_normal_${baked.resolution}.png" else lo.bakedNormalMapPath,
                        bakedAoMapPath = if (bakeAo) "baked://${lo.id}_ao_${baked.resolution}.png" else lo.bakedAoMapPath,
                        bakedAlbedoMapPath = if (bakeAlbedo) "baked://${lo.id}_albedo_${baked.resolution}.png" else lo.bakedAlbedoMapPath
                    )
                    commandLogs.add("BAKE_HIGH_TO_LOW[${hi.name}->${lo.name}]: res=${baked.resolution} (${baked.elapsedMs.toInt()}ms)")
                } else {
                    commandLogs.add("BAKE_HIGH_TO_LOW[$highName->$lowName]: mesh pair not found.")
                }
            }

            "set_proportional_edit" -> {
                val enabled = j.optBoolean("enabled", true)
                val radius = j.optDouble("radius", 0.15).toFloat().coerceIn(0.02f, 5.0f)
                val falloffStr = j.optString("falloff", "SMOOTH").trim().uppercase()
                val falloff = com.example.engine.model.ProportionalFalloff.entries.firstOrNull { it.name == falloffStr }
                    ?: com.example.engine.model.ProportionalFalloff.SMOOTH
                val connectedOnly = j.optBoolean("connected_only", false)
                val mirror = j.optBoolean("mirror", false)
                setProportionalEdit(
                    com.example.engine.model.ProportionalEditConfig(
                        enabled = enabled,
                        radius = radius,
                        falloff = falloff,
                        connectedOnly = connectedOnly,
                        mirrorX = mirror
                    )
                )
                commandLogs.add("SET_PROPORTIONAL_EDIT: enabled=$enabled radius=${"%.2f".format(radius)} falloff=${falloff.name} connected=$connectedOnly mirror=$mirror")
            }

            "organize_collection" -> {
                val colName = j.optString("collection_name", "Props").trim().ifBlank { "Props" }
                val objName = j.optString("object_name", "").trim()
                val visible = j.optBoolean("visible", true)
                val renderEnabled = j.optBoolean("render_enabled", true)
                if (objName.isNotBlank()) {
                    val idx = findNodeIndex(objName)
                    if (idx >= 0) {
                        nodes[idx] = nodes[idx].copy(
                            layerName = colName,
                            visible = visible,
                            renderEnabled = renderEnabled
                        )
                    }
                } else {
                    if (visible) hiddenLayers.remove(colName) else hiddenLayers.add(colName)
                    if (renderEnabled) renderDisabledLayers.remove(colName) else renderDisabledLayers.add(colName)
                }
                commandLogs.add("ORGANIZE_COLLECTION[$colName]: object=${objName.ifBlank { "<group>" }} visible=$visible render=$renderEnabled")
            }

            else -> return false
        }
        return true
    }

    private fun handlePhaseECommand(
        op: String,
        j: JSONObject,
        nodes: MutableList<SceneNode>,
        findNodeIndex: (String) -> Int,
        commandLogs: MutableList<String>
    ): Boolean {
        when (op) {
            "subdivide_smooth" -> {
                val objName = j.optString("object_name", "").trim()
                val levels = j.optInt("levels", 2).coerceIn(1, 3)
                val idx = if (objName.isNotEmpty()) findNodeIndex(objName) else nodes.indexOfLast { it.mesh != null }
                if (idx >= 0) {
                    val mesh = nodes[idx].mesh ?: return true
                    val nextMesh = com.example.engine.model.NativeModelingBridge.subdivideSmooth(mesh, levels)
                    nodes[idx] = nodes[idx].copy(mesh = nextMesh)
                    commandLogs.add("SUBDIVIDE_SMOOTH[${nodes[idx].name}]: levels=$levels tris=${nextMesh.triangleCount}")
                }
            }

            "add_solidify" -> {
                val objName = j.optString("object_name", "").trim()
                val thickness = j.optFloat("thickness", 0.02f)
                val offset = j.optFloat("offset", 0.0f)
                val idx = if (objName.isNotEmpty()) findNodeIndex(objName) else nodes.indexOfLast { it.mesh != null }
                if (idx >= 0) {
                    val mesh = nodes[idx].mesh ?: return true
                    val nextMesh = com.example.engine.model.NativeModelingBridge.solidify(mesh, thickness, offset)
                    nodes[idx] = nodes[idx].copy(mesh = nextMesh)
                    commandLogs.add("ADD_SOLIDIFY[${nodes[idx].name}]: thickness=$thickness offset=$offset tris=${nextMesh.triangleCount}")
                }
            }

            "apply_mirror_weld" -> {
                val objName = j.optString("object_name", "").trim()
                val axis = j.optString("axis", "X").trim().ifBlank { "X" }
                val mergeThreshold = j.optFloat("merge_threshold", 0.002f)
                val idx = if (objName.isNotEmpty()) findNodeIndex(objName) else nodes.indexOfLast { it.mesh != null }
                if (idx >= 0) {
                    val mesh = nodes[idx].mesh ?: return true
                    val nextMesh = com.example.engine.model.NativeModelingBridge.mirrorWeld(mesh, axis, mergeThreshold)
                    nodes[idx] = nodes[idx].copy(mesh = nextMesh)
                    commandLogs.add("APPLY_MIRROR_WELD[${nodes[idx].name}]: axis=$axis tris=${nextMesh.triangleCount}")
                }
            }

            "skin_from_bones" -> {
                val name = j.optString("name", "OrganicCharacter").trim().ifBlank { "OrganicCharacter" }
                val pointsCsv = j.optString("points_csv", "").trim()
                val smoothness = j.optFloat("smoothness", 0.12f)
                val resolution = j.optInt("resolution", 36).coerceIn(24, 48)
                val pts = if (pointsCsv.isNotBlank()) {
                    com.example.engine.model.NativeModelingBridge.parsePointsCsv(pointsCsv)
                } else {
                    val rigged = nodes.lastOrNull { it.skeleton != null }
                    if (rigged?.skeleton != null) {
                        com.example.engine.model.NativeModelingBridge.extractSkeletonBonePoints(rigged.skeleton)
                    } else {
                        com.example.engine.model.NativeModelingBridge.parsePointsCsv(
                            "0,0.95,0,0.18;0,1.3,0,0.22;0,1.62,0,0.15;-0.24,1.35,0,0.09;0.24,1.35,0,0.09"
                        )
                    }
                }
                val mesh = com.example.engine.model.NativeModelingBridge.skinFromBones(pts, smoothness, resolution)
                val node = SceneNode(
                    id = "skin_${java.util.UUID.randomUUID().toString().take(8)}",
                    name = name,
                    nodeType = NodeType.MESH,
                    mesh = mesh,
                    material = MaterialData(baseColor = 0xFFE6C2A8L, roughness = 0.55f),
                    layerName = "Character"
                )
                val existingIdx = findNodeIndex(name)
                if (existingIdx >= 0) nodes[existingIdx] = node.copy(id = nodes[existingIdx].id) else nodes.add(node)
                commandLogs.add("SKIN_FROM_BONES[$name]: smoothness=$smoothness res=$resolution tris=${mesh.triangleCount}")
            }

            "shrinkwrap_to" -> {
                val objName = j.optString("object_name", "").trim()
                val tgtName = j.optString("target_name", "").trim()
                val offset = j.optFloat("offset", 0.008f)
                val srcIdx = if (objName.isNotEmpty()) findNodeIndex(objName) else -1
                val tgtIdx = if (tgtName.isNotEmpty()) findNodeIndex(tgtName) else -1
                if (srcIdx >= 0 && tgtIdx >= 0 && srcIdx != tgtIdx) {
                    val snapped = com.example.engine.model.NativeModelingBridge.shrinkwrapNodeToTarget(
                        nodes[srcIdx],
                        nodes[tgtIdx],
                        offset
                    )
                    nodes[srcIdx] = nodes[srcIdx].copy(mesh = snapped)
                    commandLogs.add("SHRINKWRAP_TO[${nodes[srcIdx].name} -> ${nodes[tgtIdx].name}]: offset=$offset")
                }
            }

            "add_curve_tube" -> {
                val name = j.optString("name", "CurveTube").trim().ifBlank { "CurveTube" }
                val pointsCsv = j.optString("points_csv", "").trim()
                val segments = j.optInt("segments", 16).coerceIn(4, 96)
                val radialSides = j.optInt("radial_sides", 10).coerceIn(4, 24)
                val taper = j.optBoolean("taper", true)
                val profile = com.example.engine.model.CurveTubeProfile.fromString(j.optString("profile", "ROUND"))

                val previewPts = com.example.engine.model.NativeModelingBridge.parsePointsCsv(pointsCsv, defaultRadius = 0.06f)
                var arcLength = 0f
                val pointCount = previewPts.size / 4
                for (pIdx in 1 until pointCount) {
                    val dx = previewPts[pIdx * 4] - previewPts[(pIdx - 1) * 4]
                    val dy = previewPts[pIdx * 4 + 1] - previewPts[(pIdx - 1) * 4 + 1]
                    val dz = previewPts[pIdx * 4 + 2] - previewPts[(pIdx - 1) * 4 + 2]
                    arcLength += kotlin.math.sqrt(dx * dx + dy * dy + dz * dz)
                }

                val explicitRadius = if (j.has("radius") && !j.isNull("radius")) {
                    j.optDouble("radius", Double.NaN).toFloat()
                } else {
                    Float.NaN
                }
                val resolvedDefaultRadius = when {
                    explicitRadius.isFinite() && explicitRadius > 0.002f -> explicitRadius
                    arcLength > 0.001f && arcLength < 0.80f -> (arcLength * 0.075f).coerceIn(0.004f, 0.06f)
                    else -> 0.06f
                }

                val pts = com.example.engine.model.NativeModelingBridge.parsePointsCsv(
                    pointsCsv,
                    defaultRadius = resolvedDefaultRadius
                )
                val mesh = com.example.engine.model.NativeModelingBridge.buildCurveTube(pts, segments, radialSides, taper, profile)
                val rawColor = if (j.has("color") && !j.isNull("color")) j.optString("color", "").trim() else ""
                val baseColor = if (rawColor.isNotEmpty()) parseColorHex(rawColor) else 0xFF3B2F2FL
                val roughness = if (j.has("roughness") && !j.isNull("roughness")) {
                    j.optDouble("roughness", 0.48).toFloat().let { if (it.isFinite()) it.coerceIn(0.04f, 1.0f) else 0.48f }
                } else {
                    0.48f
                }
                val node = SceneNode(
                    id = "curve_${java.util.UUID.randomUUID().toString().take(8)}",
                    name = name,
                    nodeType = NodeType.MESH,
                    mesh = mesh,
                    material = MaterialData(baseColor = baseColor, roughness = roughness),
                    layerName = "Character"
                )
                val existingIdx = findNodeIndex(name)
                if (existingIdx >= 0) nodes[existingIdx] = node.copy(id = nodes[existingIdx].id) else nodes.add(node)
                commandLogs.add("ADD_CURVE_TUBE[$name]: segs=$segments sides=$radialSides taper=$taper profile=${profile.name} tris=${mesh.triangleCount} r=${"%.4f".format(java.util.Locale.US, resolvedDefaultRadius)}")
            }

            "boolean_remesh" -> {
                val tgtName = j.optString("target_name", "").trim()
                val cutName = j.optString("cutter_name", "").trim()
                val mode = com.example.engine.model.BooleanRemeshMode.fromString(j.optString("mode", "UNION"))
                val smoothK = j.optFloat("smooth_k", 0.05f)
                val resolution = j.optInt("resolution", 40).coerceIn(24, 48)
                val tgtIdx = if (tgtName.isNotEmpty()) findNodeIndex(tgtName) else nodes.indexOfLast { it.mesh != null }
                val cutIdx = if (cutName.isNotEmpty()) findNodeIndex(cutName) else -1
                if (tgtIdx >= 0 && nodes[tgtIdx].mesh != null) {
                    val cutter = if (cutIdx >= 0 && cutIdx != tgtIdx) nodes[cutIdx] else null
                    val nextMesh = com.example.engine.model.NativeModelingBridge.booleanRemeshNodes(
                        targetNode = nodes[tgtIdx],
                        cutterNode = cutter,
                        mode = mode,
                        smoothK = smoothK,
                        resolution = resolution
                    )
                    nodes[tgtIdx] = nodes[tgtIdx].copy(mesh = nextMesh)
                    commandLogs.add("BOOLEAN_REMESH[${nodes[tgtIdx].name}]: mode=${mode.name} tris=${nextMesh.triangleCount}")
                }
            }

            "deform_and_clean" -> {
                val objName = j.optString("object_name", "").trim()
                val deformType = com.example.engine.model.ModelingDeformType.fromString(j.optString("deform_type", "NONE"))
                val amount = j.optFloat("amount", 0.0f)
                val axis = j.optString("axis", "Y").trim().ifBlank { "Y" }
                val smoothingAngleDeg = j.optFloat("smoothing_angle_deg", 60.0f).coerceIn(0f, 180f)
                val subOp = com.example.engine.model.ModelingSubOp.fromString(
                    j.optString("sub_op", j.optString("op_mode", "NONE"))
                )
                val idx = if (objName.isNotEmpty()) findNodeIndex(objName) else nodes.indexOfLast { it.mesh != null }
                if (idx >= 0) {
                    val mesh = nodes[idx].mesh ?: return true
                    val nextMesh = com.example.engine.model.NativeModelingBridge.deformAndClean(
                        mesh = mesh,
                        deformType = deformType,
                        amount = amount,
                        axis = axis,
                        smoothingAngleDeg = smoothingAngleDeg,
                        op = subOp
                    )
                    nodes[idx] = nodes[idx].copy(
                        mesh = nextMesh,
                        material = nodes[idx].material.copy(smoothnessAngle = smoothingAngleDeg)
                    )
                    commandLogs.add("DEFORM_AND_CLEAN[${nodes[idx].name}]: deform=${deformType.name} subOp=${subOp.name} angle=$smoothingAngleDeg tris=${nextMesh.triangleCount}")
                }
            }

            "optimize_mesh_lod" -> {
                val objName = j.optString("object_name", "").trim()
                val targetTris = j.optInt("target_tris", 60_000).coerceIn(500, 120_000)
                val idx = if (objName.isNotEmpty()) findNodeIndex(objName) else nodes.indexOfLast { it.mesh != null }
                if (idx >= 0) {
                    val mesh = nodes[idx].mesh ?: return true
                    val beforeTris = mesh.triangleCount
                    val optimized = if (com.example.engine.mesh.NativeMeshUvProBridge.hasNativeAccel) {
                        val opt = com.example.engine.mesh.NativeMeshUvProBridge.optimizeMeshPro(mesh, targetTris)
                        if (opt.ok) opt.mesh else com.example.engine.model.NativeModelingBridge.optimizeMeshLod(mesh, targetTris)
                    } else {
                        com.example.engine.model.NativeModelingBridge.optimizeMeshLod(mesh, targetTris)
                    }
                    nodes[idx] = nodes[idx].copy(mesh = optimized)
                    commandLogs.add("OPTIMIZE_MESH_LOD[${nodes[idx].name}]: $beforeTris -> ${optimized.triangleCount} tris (target=$targetTris)")
                }
            }

            "import_large_scene" -> {
                val filePath = j.optString("file_path", "").trim()
                val presetName = j.optString("preset", "SMART_CITY_60FPS").trim()
                val preset = com.example.engine.io.SmartCityImportPreset.fromName(presetName)
                val lodDist = j.optDouble("lod_distance", preset.defaultLodDistanceM.toDouble()).toFloat().coerceIn(10f, 300f)
                val farCull = j.optDouble("far_cull", preset.defaultFarCullDistanceM.toDouble()).toFloat().coerceIn(lodDist + 20f, 1000f)
                val dedupTex = j.optBoolean("dedup_textures", true)

                val f = if (filePath.isNotEmpty()) File(filePath) else null
                val cleanName = f?.nameWithoutExtension?.ifBlank { "CityScene" } ?: "CityScene"
                val inspectedMeta = if (f != null && f.exists() && f.extension.equals("glb", ignoreCase = true)) {
                    com.example.engine.model.NativeTurboV2Bridge.inspectLargeGlbFileFallback(f)
                } else {
                    null
                }
                val chunkMesh = PrimitiveMeshFactory.createCube(4f)
                val proxyMesh = com.example.engine.io.CityStreamingEngine.buildLightweightProxyMesh(chunkMesh)
                val node = SceneNode(
                    name = cleanName,
                    nodeType = NodeType.MESH,
                    primitiveKind = PrimitiveKind.CUSTOM,
                    transform = Transform3D(position = Vec3.ZERO),
                    mesh = chunkMesh,
                    proxyMesh = proxyMesh,
                    material = MaterialData(baseColor = 0xFF94A3B8, roughness = 0.72f),
                    sourceFormat = if (inspectedMeta?.optBoolean("ok", false) == true) "GLB_MMAP" else "CITY_STREAM",
                    layerName = "Environment",
                    lodDistance = lodDist,
                    cullDistance = farCull
                )
                nodes.add(node)
                val estTris = inspectedMeta?.optLong("estTris", 0L) ?: 0L
                commandLogs.add(
                    "IMPORT_LARGE_SCENE[$cleanName]: preset=${preset.name} lod=${lodDist.toInt()}m farCull=${farCull.toInt()}m " +
                        "dedup=${if (dedupTex) "FNV1a64" else "OFF"} estTris=$estTris"
                )
            }

            "set_scene_lod" -> {
                val layerName = j.optString("layer_name", "").trim()
                val enabled = j.optBoolean("enabled", true)
                val lodDist = if (enabled) j.optDouble("lod_distance", 80.0).toFloat().coerceIn(10f, 300f) else 0f
                val farCull = if (enabled) j.optDouble("far_cull", 400.0).toFloat().coerceIn(if (lodDist > 0f) lodDist + 20f else 0f, 1000f) else 0f
                var updated = 0
                for (k in nodes.indices) {
                    val n = nodes[k]
                    if (n.mesh == null) continue
                    if (layerName.isNotEmpty() && !n.layerName.equals(layerName, ignoreCase = true)) continue
                    val nextProxy = if (enabled && n.proxyMesh == null) {
                        com.example.engine.io.CityStreamingEngine.buildLightweightProxyMesh(n.mesh)
                    } else {
                        n.proxyMesh
                    }
                    nodes[k] = n.copy(
                        lodDistance = lodDist,
                        cullDistance = farCull,
                        proxyMesh = nextProxy
                    )
                    updated++
                }
                commandLogs.add("SET_SCENE_LOD[layer=${layerName.ifEmpty { "ALL" }}]: enabled=$enabled lod=${lodDist.toInt()}m farCull=${farCull.toInt()}m nodes=$updated")
            }

            "set_cloth_v2_solver" -> {
                val objName = j.optString("object_name", "").trim()
                val ccdFilter = j.optBoolean("ccd_filter", true)
                val andersonAccel = j.optBoolean("anderson_accel", true)
                val adaptiveIters = j.optBoolean("adaptive_iters", true)
                val minIters = j.optInt("min_iters", 5).coerceIn(2, 20)
                val maxIters = j.optInt("max_iters", 20).coerceIn(minIters, 24)
                val layer = j.optInt("layer", 0).coerceIn(0, 2)

                val idx = if (objName.isNotEmpty()) {
                    nodes.indexOfFirst { it.name.equals(objName, ignoreCase = true) }
                } else {
                    nodes.indexOfFirst { it.cloth != null }.takeIf { it >= 0 }
                        ?: nodes.indexOfFirst { it.mesh != null }
                }
                if (idx >= 0) {
                    val target = nodes[idx]
                    val existing = target.cloth ?: com.example.engine.physics.ClothSimConfig()
                    val nextMode = if (layer >= 1 && existing.v2ModePreset == com.example.engine.physics.ClothV2ModePreset.CLOTH) {
                        com.example.engine.physics.ClothV2ModePreset.TWO_LAYER_COAT
                    } else {
                        existing.v2ModePreset
                    }
                    nodes[idx] = target.copy(
                        cloth = existing.copy(
                            ccdFilterEnabled = ccdFilter,
                            andersonAccelEnabled = andersonAccel,
                            adaptiveItersEnabled = adaptiveIters,
                            minVbdIterations = minIters,
                            maxVbdIterations = maxIters,
                            layerIndex = layer,
                            v2ModePreset = nextMode
                        )
                    )
                    com.example.engine.physics.CharacterClothVbdEngine.clearGarmentState(target.id)
                    commandLogs.add(
                        "SET_CLOTH_V2_SOLVER[${target.name}]: ccd=$ccdFilter anderson=$andersonAccel " +
                            "adaptive=$adaptiveIters ($minIters..$maxIters) layer=$layer"
                    )
                } else {
                    commandLogs.add("SET_CLOTH_V2_SOLVER[SKIP]: target '${objName.ifEmpty { "active" }}' not found")
                }
            }

            "add_cloth_seam_or_softbody" -> {
                val objName = j.optString("object_name", "").trim()
                val modeRaw = j.optString("mode", "softbody").trim().lowercase()
                val stiffness = j.optDouble("stiffness", 0.8).toFloat().coerceIn(0f, 1f)
                val plasticity = j.optDouble("plasticity", 0.0).toFloat().coerceIn(0f, 1f)
                val parsedSeams = ArrayList<Int>()
                val seamArr = j.optJSONArray("seam_pairs")
                if (seamArr != null) {
                    for (si in 0 until seamArr.length()) {
                        val item = seamArr.opt(si)
                        if (item is org.json.JSONArray && item.length() >= 2) {
                            parsedSeams.add(item.optInt(0, 0))
                            parsedSeams.add(item.optInt(1, 0))
                        } else {
                            parsedSeams.add(seamArr.optInt(si, 0))
                        }
                    }
                }

                val idx = if (objName.isNotEmpty()) {
                    nodes.indexOfFirst { it.name.equals(objName, ignoreCase = true) }
                } else {
                    nodes.indexOfFirst { it.cloth != null }.takeIf { it >= 0 }
                        ?: nodes.indexOfFirst { it.mesh != null }
                }
                if (idx >= 0) {
                    val target = nodes[idx]
                    val existing = target.cloth ?: com.example.engine.physics.ClothSimConfig()
                    val v2Preset = when {
                        modeRaw.contains("seam") || modeRaw.contains("stitch") || parsedSeams.size >= 2 ->
                            com.example.engine.physics.ClothV2ModePreset.SEAM_STITCH
                        modeRaw.contains("plastic") || plasticity > 0.01f ->
                            com.example.engine.physics.ClothV2ModePreset.PLASTIC_BEND
                        else -> com.example.engine.physics.ClothV2ModePreset.SOFT_BODY
                    }
                    val nextSoftStiff = if (v2Preset == com.example.engine.physics.ClothV2ModePreset.SEAM_STITCH) {
                        existing.softBodyStiffness
                    } else {
                        stiffness
                    }
                    val nextPlasticity = if (v2Preset == com.example.engine.physics.ClothV2ModePreset.PLASTIC_BEND && plasticity <= 0.001f) {
                        0.45f
                    } else {
                        plasticity
                    }
                    nodes[idx] = target.copy(
                        cloth = existing.copy(
                            v2ModePreset = v2Preset,
                            softBodyStiffness = nextSoftStiff,
                            plasticity = nextPlasticity,
                            seamPairs = if (parsedSeams.size >= 2) parsedSeams else existing.seamPairs
                        )
                    )
                    com.example.engine.physics.CharacterClothVbdEngine.clearGarmentState(target.id)
                    commandLogs.add(
                        "ADD_CLOTH_SEAM_OR_SOFTBODY[${target.name}]: mode=${v2Preset.name} " +
                            "stiffness=${"%.2f".format(nextSoftStiff)} plasticity=${"%.2f".format(nextPlasticity)} " +
                            "seamPairs=${parsedSeams.size / 2}"
                    )
                } else {
                    commandLogs.add("ADD_CLOTH_SEAM_OR_SOFTBODY[SKIP]: target '${objName.ifEmpty { "active" }}' not found")
                }
            }

            "export_uv_paint_kit" -> {
                val objName = j.optString("object_name", "").trim()
                val resolution = j.optInt("resolution", 1024).coerceIn(128, 2048)
                val gutterPx = j.optInt("gutter_px", 4).coerceIn(0, 16)
                val idx = if (objName.isNotEmpty()) {
                    nodes.indexOfFirst { it.name.equals(objName, ignoreCase = true) }
                } else {
                    nodes.indexOfFirst { it.mesh != null }
                }
                if (idx >= 0 && nodes[idx].mesh != null) {
                    val target = nodes[idx]
                    val mesh = target.mesh!!
                    val previewRes = resolution.coerceAtMost(256).coerceAtLeast(64)
                    val colorPixels = IntArray(previewRes * previewRes)
                    val edgePixels = IntArray(previewRes * previewRes)
                    val tris = com.example.engine.gl.NativePbrUvKitBridge.rasterizeUvPaintKitFallback(
                        resolution = previewRes,
                        mesh = mesh,
                        baseColorArgb = (0xFF000000L or (target.material.baseColor and 0x00FFFFFFL)).toInt(),
                        gutterPx = gutterPx,
                        outTargetArgb = colorPixels,
                        outEdgeArgb = edgePixels
                    )
                    val nonEmptyEdges = edgePixels.count { (it and 0x00FFFFFF) > 0 }
                    commandLogs.add(
                        "EXPORT_UV_PAINT_KIT[${target.name}]: res=${resolution}px gutter=${gutterPx}px " +
                            "tris=$tris colorPx=${colorPixels.size} edgePx=$nonEmptyEdges"
                    )
                } else {
                    commandLogs.add("EXPORT_UV_PAINT_KIT[SKIP]: mesh target '${objName.ifEmpty { "active" }}' not found")
                }
            }

            "generate_pbr_from_albedo" -> {
                val objName = j.optString("object_name", "").trim()
                val bumpStrength = j.optDouble("bump_strength", 1.2).toFloat().coerceIn(0.1f, 3.0f)
                val roughnessBias = j.optDouble("roughness_bias", 0.5).toFloat().coerceIn(0.0f, 1.0f)
                val idx = if (objName.isNotEmpty()) {
                    nodes.indexOfFirst { it.name.equals(objName, ignoreCase = true) }
                } else {
                    nodes.indexOfFirst { it.mesh != null }
                }
                if (idx >= 0) {
                    val target = nodes[idx]
                    val baseArgb = target.material.baseColor.toInt()
                    val sampleW = 64
                    val sampleH = 64
                    val sampleAlbedo = IntArray(sampleW * sampleH) { p ->
                        val sx = p % sampleW
                        val sy = p / sampleW
                        val delta = (((sx * 7 + sy * 13) and 15) - 7)
                        val r = (((baseArgb ushr 16) and 0xFF) + delta).coerceIn(0, 255)
                        val g = (((baseArgb ushr 8) and 0xFF) + delta).coerceIn(0, 255)
                        val b = ((baseArgb and 0xFF) + delta).coerceIn(0, 255)
                        (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                    }
                    val outH = IntArray(sampleW * sampleH)
                    val outN = IntArray(sampleW * sampleH)
                    val outR = IntArray(sampleW * sampleH)
                    val ok = com.example.engine.gl.NativePbrUvKitBridge.generatePbrMapsArgb(
                        width = sampleW,
                        height = sampleH,
                        albedoArgb = sampleAlbedo,
                        bumpStrength = bumpStrength,
                        roughnessBias = roughnessBias,
                        outHeightArgb = outH,
                        outNormalArgb = outN,
                        outRoughnessArgb = outR
                    )
                    nodes[idx] = target.copy(
                        material = target.material.copy(
                            normalStrength = bumpStrength,
                            roughness = roughnessBias.coerceIn(0.05f, 1.0f)
                        )
                    )
                    commandLogs.add(
                        "GENERATE_PBR_FROM_ALBEDO[${target.name}]: ok=$ok bump=${"%.2f".format(bumpStrength)} " +
                            "roughBias=${"%.2f".format(roughnessBias)} maps=${outN.size}px"
                    )
                } else {
                    commandLogs.add("GENERATE_PBR_FROM_ALBEDO[SKIP]: target '${objName.ifEmpty { "active" }}' not found")
                }
            }

            "set_material_flipbook_and_cutout" -> {
                val objName = j.optString("object_name", "").trim()
                val rows = j.optInt("rows", 1).coerceIn(1, 16)
                val cols = j.optInt("cols", 1).coerceIn(1, 16)
                val fps = j.optDouble("fps", 12.0).toFloat().coerceIn(1.0f, 60.0f)
                val loopModeRaw = j.optString("loop_mode", "LOOP").trim().uppercase()
                val loopMode = com.example.engine.model.FlipbookLoopMode.entries.firstOrNull {
                    it.name.equals(loopModeRaw, ignoreCase = true)
                } ?: com.example.engine.model.FlipbookLoopMode.LOOP
                val alphaCutout = j.optBoolean("alpha_cutout", false)
                val alphaCutoff = j.optDouble("alpha_cutoff", 0.5).toFloat().coerceIn(0.05f, 0.95f)
                val doubleSided = j.optBoolean("double_sided", false) || alphaCutout
                val emissiveIntensity = j.optDouble("emissive_intensity", 0.0).toFloat().coerceIn(0.0f, 5.0f)

                val idx = if (objName.isNotEmpty()) {
                    nodes.indexOfFirst { it.name.equals(objName, ignoreCase = true) }
                } else {
                    nodes.indexOfFirst { it.mesh != null }
                }
                if (idx >= 0) {
                    val target = nodes[idx]
                    nodes[idx] = target.copy(
                        material = target.material.copy(
                            flipbookRows = rows,
                            flipbookCols = cols,
                            flipbookFps = fps,
                            flipbookLoopMode = loopMode,
                            alphaCutoutEnabled = alphaCutout,
                            alphaCutoff = alphaCutoff,
                            doubleSided = doubleSided,
                            emissiveIntensity = emissiveIntensity
                        )
                    )
                    commandLogs.add(
                        "SET_MATERIAL_FLIPBOOK_AND_CUTOUT[${target.name}]: grid=${rows}x${cols}@${fps.toInt()}fps " +
                            "mode=${loopMode.name} cutout=$alphaCutout cutoff=${"%.2f".format(alphaCutoff)} " +
                            "doubleSided=$doubleSided glow=${"%.2f".format(emissiveIntensity)}"
                    )
                } else {
                    commandLogs.add("SET_MATERIAL_FLIPBOOK_AND_CUTOUT[SKIP]: target '${objName.ifEmpty { "active" }}' not found")
                }
            }

            else -> return false
        }
        return true
    }

    /**
     * Builds a custom indexed triangle mesh from arbitrary polygon faces (triangles, quads, or n-gons)
     * with polygon fan triangulation and smooth area-weighted vertex normals.
     */
    fun buildCustomMesh(vertices: List<Vec3>, faces: List<IntArray>): MeshData {
        require(vertices.isNotEmpty()) { "Custom mesh must contain at least 1 vertex." }
        require(faces.isNotEmpty()) { "Custom mesh must contain at least 1 face." }

        val vCount = vertices.size
        val triList = ArrayList<Int>(faces.size * 3)
        for (face in faces) {
            require(face.size >= 3) { "Each face must have at least 3 vertex indices." }
            for (idx in face) {
                require(idx in 0 until vCount) { "Face vertex index $idx out of bounds (0..${vCount - 1})." }
            }
            val i0 = face[0]
            for (k in 1 until face.size - 1) {
                triList.add(i0)
                triList.add(face[k])
                triList.add(face[k + 1])
            }
        }
        require(triList.size >= 3) { "Custom mesh produced zero triangles." }

        val vertArr = FloatArray(vCount * 3)
        val normArr = FloatArray(vCount * 3)
        val uvArr = FloatArray(vCount * 2)

        var minX = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var minZ = Float.POSITIVE_INFINITY
        var maxZ = Float.NEGATIVE_INFINITY
        for (i in 0 until vCount) {
            val v = vertices[i]
            vertArr[i * 3] = v.x
            vertArr[i * 3 + 1] = v.y
            vertArr[i * 3 + 2] = v.z
            if (v.x < minX) minX = v.x
            if (v.x > maxX) maxX = v.x
            if (v.z < minZ) minZ = v.z
            if (v.z > maxZ) maxZ = v.z
        }

        val spanX = (maxX - minX).takeIf { it > 1e-4f } ?: 1f
        val spanZ = (maxZ - minZ).takeIf { it > 1e-4f } ?: 1f
        for (i in 0 until vCount) {
            uvArr[i * 2] = (vertices[i].x - minX) / spanX
            uvArr[i * 2 + 1] = (vertices[i].z - minZ) / spanZ
        }

        val indices = IntArray(triList.size) { triList[it] }
        accumulateSmoothNormals(vertArr, indices, normArr)

        return MeshData(
            vertices = vertArr,
            normals = normArr,
            uvs = uvArr,
            indices = indices
        )
    }

    /**
     * Generates a deterministic 2D multi-octave fBm value-noise procedural terrain [MeshData]
     * with smooth area-weighted normals and subtle elevation-tinted vertex colors.
     */
    fun generateProceduralTerrainMesh(
        size: Float,
        height: Float,
        seed: Int,
        resolution: Int,
        baseColorHex: Long = 0xFF4D7C52
    ): MeshData {
        val safeRes = resolution.coerceIn(MIN_TERRAIN_RES, MAX_TERRAIN_RES)
        val gridCols = safeRes + 1
        val vCount = gridCols * gridCols
        val vertices = FloatArray(vCount * 3)
        val normals = FloatArray(vCount * 3)
        val uvs = FloatArray(vCount * 2)
        val colors = FloatArray(vCount * 3)

        val baseR = ((baseColorHex shr 16) and 0xFF) / 255f
        val baseG = ((baseColorHex shr 8) and 0xFF) / 255f
        val baseB = (baseColorHex and 0xFF) / 255f

        val halfSize = size * 0.5f
        val invRes = 1f / safeRes.toFloat()

        for (rz in 0..safeRes) {
            val v = rz * invRes
            val wz = -halfSize + v * size
            for (rx in 0..safeRes) {
                val u = rx * invRes
                val wx = -halfSize + u * size

                val nx = u * 3.4f + (seed % 97) * 0.13f
                val nz = v * 3.4f + (seed % 53) * 0.19f
                val fbm = sampleFbm2D(nx, nz, seed)

                // Soft central ridge shaping so edges blend cleanly toward studio ground
                val dx = (u - 0.5f) * 2f
                val dz = (v - 0.5f) * 2f
                val radial = (1f - (dx * dx + dz * dz) * 0.35f).coerceIn(0.25f, 1f)
                val wy = (fbm * radial * height).coerceAtLeast(0f)

                val idx = rz * gridCols + rx
                vertices[idx * 3] = wx
                vertices[idx * 3 + 1] = wy
                vertices[idx * 3 + 2] = wz
                uvs[idx * 2] = u
                uvs[idx * 2 + 1] = v

                val elevNorm = (wy / height.coerceAtLeast(0.01f)).coerceIn(0f, 1f)
                val shade = 0.72f + elevNorm * 0.45f
                val snow = ((elevNorm - 0.72f) / 0.28f).coerceIn(0f, 1f)
                colors[idx * 3] = (baseR * shade * (1f - snow) + 0.94f * snow).coerceIn(0f, 1f)
                colors[idx * 3 + 1] = (baseG * shade * (1f - snow) + 0.96f * snow).coerceIn(0f, 1f)
                colors[idx * 3 + 2] = (baseB * shade * (1f - snow) + 0.98f * snow).coerceIn(0f, 1f)
            }
        }

        val triCount = safeRes * safeRes * 2
        val indices = IntArray(triCount * 3)
        var ptr = 0
        for (rz in 0 until safeRes) {
            for (rx in 0 until safeRes) {
                val i00 = rz * gridCols + rx
                val i10 = i00 + 1
                val i01 = i00 + gridCols
                val i11 = i01 + 1

                indices[ptr++] = i00
                indices[ptr++] = i01
                indices[ptr++] = i10

                indices[ptr++] = i10
                indices[ptr++] = i01
                indices[ptr++] = i11
            }
        }

        accumulateSmoothNormals(vertices, indices, normals)

        return MeshData(
            vertices = vertices,
            normals = normals,
            uvs = uvs,
            indices = indices,
            colors = colors,
            useVertexColors = true
        )
    }

    private fun accumulateSmoothNormals(
        vertices: FloatArray,
        indices: IntArray,
        outNormals: FloatArray
    ) {
        outNormals.fill(0f)
        var i = 0
        while (i + 2 < indices.size) {
            val a = indices[i] * 3
            val b = indices[i + 1] * 3
            val c = indices[i + 2] * 3
            val abx = vertices[b] - vertices[a]
            val aby = vertices[b + 1] - vertices[a + 1]
            val abz = vertices[b + 2] - vertices[a + 2]
            val acx = vertices[c] - vertices[a]
            val acy = vertices[c + 1] - vertices[a + 1]
            val acz = vertices[c + 2] - vertices[a + 2]

            val nx = aby * acz - abz * acy
            val ny = abz * acx - abx * acz
            val nz = abx * acy - aby * acx

            outNormals[a] += nx; outNormals[a + 1] += ny; outNormals[a + 2] += nz
            outNormals[b] += nx; outNormals[b + 1] += ny; outNormals[b + 2] += nz
            outNormals[c] += nx; outNormals[c + 1] += ny; outNormals[c + 2] += nz
            i += 3
        }

        val vCount = vertices.size / 3
        for (v in 0 until vCount) {
            val base = v * 3
            val nx = outNormals[base]
            val ny = outNormals[base + 1]
            val nz = outNormals[base + 2]
            val len = sqrt(nx * nx + ny * ny + nz * nz)
            if (len > 1e-6f && len.isFinite()) {
                val inv = 1f / len
                outNormals[base] = nx * inv
                outNormals[base + 1] = ny * inv
                outNormals[base + 2] = nz * inv
            } else {
                outNormals[base] = 0f
                outNormals[base + 1] = 1f
                outNormals[base + 2] = 0f
            }
        }
    }

    private fun sampleFbm2D(x: Float, z: Float, seed: Int): Float {
        var freq = 1f
        var amp = 0.55f
        var sum = 0f
        var norm = 0f
        for (oct in 0 until 4) {
            sum += valueNoise2D(x * freq, z * freq, seed + oct * 1013) * amp
            norm += amp
            freq *= 2.05f
            amp *= 0.48f
        }
        return if (norm > 0f) sum / norm else 0f
    }

    private fun valueNoise2D(x: Float, z: Float, seed: Int): Float {
        val ix = floor(x).toInt()
        val iz = floor(z).toInt()
        val fx = x - ix
        val fz = z - iz
        val sx = fx * fx * (3f - 2f * fx)
        val sz = fz * fz * (3f - 2f * fz)

        val v00 = hash2D(ix, iz, seed)
        val v10 = hash2D(ix + 1, iz, seed)
        val v01 = hash2D(ix, iz + 1, seed)
        val v11 = hash2D(ix + 1, iz + 1, seed)

        val nx0 = v00 + (v10 - v00) * sx
        val nx1 = v01 + (v11 - v01) * sx
        return nx0 + (nx1 - nx0) * sz
    }

    private fun hash2D(ix: Int, iz: Int, seed: Int): Float {
        var h = ix * 374761393 + iz * 668265263 + seed * 1442695041
        h = (h xor (h ushr 13)) * 1274126177
        h = h xor (h ushr 16)
        return (h and 0x7FFFFFFF).toFloat() / Int.MAX_VALUE.toFloat()
    }

    private class DeterministicRng(seed: Long) {
        private var state: Long = (seed xor 0x5DEECE66DL) and ((1L shl 48) - 1L)
        fun nextFloat(): Float {
            state = (state * 0x5DEECE66DL + 0xBL) and ((1L shl 48) - 1L)
            return ((state ushr 24).toInt()).toFloat() / (1 shl 24).toFloat()
        }
    }

    private fun parsePrimitiveKind(raw: String): PrimitiveKind = when (raw.trim().lowercase()) {
        "cube", "box" -> PrimitiveKind.CUBE
        "sphere" -> PrimitiveKind.SPHERE
        "uv_sphere", "uvsphere" -> PrimitiveKind.UV_SPHERE
        "cylinder", "pillar" -> PrimitiveKind.CYLINDER
        "cone" -> PrimitiveKind.CONE
        "pyramid" -> PrimitiveKind.PYRAMID
        "plane", "floor", "quad" -> PrimitiveKind.PLANE
        "torus", "ring" -> PrimitiveKind.TORUS
        "capsule" -> PrimitiveKind.CAPSULE
        "circle", "disc" -> PrimitiveKind.CIRCLE
        else -> PrimitiveKind.CUBE
    }

    private fun parseClothPreset(raw: String): ClothPreset = when (raw.trim().lowercase()) {
        "flag" -> ClothPreset.FLAG
        "curtain" -> ClothPreset.CURTAIN
        "cape" -> ClothPreset.CAPE
        "dupatta", "scarf" -> ClothPreset.DUPATTA
        else -> ClothPreset.FLAG
    }

    private fun parseCameraShakePreset(raw: String): CameraShakePreset = when (raw.trim().lowercase()) {
        "none", "off" -> CameraShakePreset.NONE
        "handheld" -> CameraShakePreset.HANDHELD
        "impact" -> CameraShakePreset.IMPACT
        "earthquake", "quake" -> CameraShakePreset.EARTHQUAKE
        else -> CameraShakePreset.HANDHELD
    }

    private fun parseModifierAxis(raw: String): ModifierAxis = when (raw.trim().uppercase()) {
        "X" -> ModifierAxis.X
        "Z" -> ModifierAxis.Z
        else -> ModifierAxis.Y
    }

    private fun parseDeformMode(raw: String): DeformMode = when (raw.trim().lowercase()) {
        "bend" -> DeformMode.BEND
        "taper" -> DeformMode.TAPER
        "wave" -> DeformMode.WAVE
        else -> DeformMode.TWIST
    }

    private fun parseUvProjectionMode(raw: String): UvProjectionMode = when (raw.trim().lowercase()) {
        "cylindrical", "cylinder", "cyl" -> UvProjectionMode.CYLINDRICAL
        else -> UvProjectionMode.BOX
    }

    private fun parseLathePreset(raw: String): LathePreset = when (raw.trim().lowercase()) {
        "clay_pot", "pot", "matka" -> LathePreset.CLAY_POT
        "diya", "lamp" -> LathePreset.DIYA
        "temple_dome", "dome", "shikhara" -> LathePreset.TEMPLE_DOME
        "vase" -> LathePreset.VASE
        else -> LathePreset.KALASH
    }

    private fun parseTreeStyle(raw: String): TreeStyle = when (raw.trim().lowercase()) {
        "pine", "conifer" -> TreeStyle.PINE
        "palm", "coconut" -> TreeStyle.PALM
        "banyan", "bar" -> TreeStyle.BANYAN
        else -> TreeStyle.MANGO
    }

    private fun parseParticlePreset(raw: String): ParticlePreset = when (raw.trim().lowercase()) {
        "rain" -> ParticlePreset.RAIN
        "fireflies", "firefly" -> ParticlePreset.FIREFLIES
        "snow" -> ParticlePreset.SNOW
        else -> ParticlePreset.FLOWER_PETALS
    }

    private fun parseVec3Array(arr: JSONArray?): List<Vec3> {
        if (arr == null) return emptyList()
        val out = ArrayList<Vec3>(arr.length())
        for (k in 0 until arr.length()) {
            val pt = arr.optJSONArray(k) ?: continue
            if (pt.length() >= 3) {
                out.add(Vec3(safeFinite(pt.optDouble(0, 0.0)), safeFinite(pt.optDouble(1, 0.0)), safeFinite(pt.optDouble(2, 0.0))))
            }
        }
        return out
    }

    private fun parseColorHex(raw: String): Long {
        val trimmed = raw.trim()
        when (trimmed.lowercase()) {
            "red" -> return 0xFFEF4444
            "green" -> return 0xFF22C55E
            "blue" -> return 0xFF3B82F6
            "cyan" -> return 0xFF38BDF8
            "gold" -> return 0xFFD4AF37
            "orange" -> return 0xFFF97316
            "purple" -> return 0xFF8B5CF6
            "white" -> return 0xFFF8FAFC
            "gray", "grey" -> return 0xFF64748B
            "brown" -> return 0xFF92400E
        }
        val hex = trimmed.removePrefix("#").removePrefix("0x").removePrefix("0X")
        val parsed = hex.toLongOrNull(16) ?: return 0xFF38BDF8
        return if (hex.length <= 6) (0xFF000000L or parsed) else parsed
    }

    private data class ResolvedAnimationPreset(
        val encodedPresetId: String,
        val label: String,
        val defaultDuration: Int
    )

    private fun parseSkyPreset(raw: String): SkyEnvironmentPreset = when (raw.trim().uppercase()) {
        "VILLAGE_SUNSET", "SUNSET", "VILLAGE", "GOLDEN_HOUR" -> SkyEnvironmentPreset.VILLAGE_SUNSET
        "BRIGHT_DAYLIGHT", "DAY", "DAYLIGHT", "FOREST", "SUNNY" -> SkyEnvironmentPreset.BRIGHT_DAYLIGHT
        "NIGHT_MOON", "NIGHT", "MOON", "SPACE", "DARK_NIGHT" -> SkyEnvironmentPreset.NIGHT_MOON
        "OCEAN_HORIZON", "OCEAN", "TWILIGHT", "BEACH" -> SkyEnvironmentPreset.OCEAN_HORIZON
        "STUDIO_DARK_GRID", "STUDIO", "STUDIO_DARK", "GRID" -> SkyEnvironmentPreset.STUDIO_DARK_GRID
        else -> SkyEnvironmentPreset.entries.firstOrNull {
            it.name.equals(raw.trim(), ignoreCase = true)
        } ?: SkyEnvironmentPreset.VILLAGE_SUNSET
    }

    private fun parseLightType(raw: String): LightType = when (raw.trim().uppercase()) {
        "DIRECTIONAL", "SUN", "DIR" -> LightType.DIRECTIONAL
        "SPOT", "SPOTLIGHT" -> LightType.SPOT
        else -> LightType.POINT
    }

    private fun buildCharacterSpec(name: String, styleRaw: String): CharacterBuildSpec {
        val key = styleRaw.trim().lowercase().removePrefix("char_")
        return when (key) {
            "streetwear_maya", "maya", "female", "woman", "girl" -> CharacterBuildSpec(
                name = name,
                category = CharacterCategory.WESTERN,
                costume = CostumePreset.FORMAL,
                styleId = "char_streetwear_maya"
            )
            "village_farmer", "farmer", "villager", "kisan" -> CharacterBuildSpec(
                name = name,
                category = CharacterCategory.VILLAGE,
                costume = CostumePreset.VILLAGE,
                styleId = "char_village_farmer"
            )
            "desi_police", "police", "inspector", "cop" -> CharacterBuildSpec(
                name = name,
                category = CharacterCategory.DESI,
                costume = CostumePreset.POLICE,
                styleId = "char_desi_police"
            )
            "doctor", "nurse", "medic" -> CharacterBuildSpec(
                name = name,
                category = CharacterCategory.DESI,
                costume = CostumePreset.DOCTOR,
                styleId = "char_doctor"
            )
            "school_student", "student", "kid", "school" -> CharacterBuildSpec(
                name = name,
                category = CharacterCategory.DESI,
                costume = CostumePreset.SCHOOL_UNIFORM,
                styleId = "char_school_student"
            )
            "royal_knight", "knight", "warrior", "king" -> CharacterBuildSpec(
                name = name,
                category = CharacterCategory.WESTERN,
                costume = CostumePreset.HISTORICAL,
                styleId = "char_royal_knight"
            )
            "cyber_bot", "robot", "bot", "mech" -> CharacterBuildSpec(
                name = name,
                category = CharacterCategory.CUSTOM,
                costume = CostumePreset.ORIGINAL_HERO,
                styleId = "char_cyber_bot"
            )
            "indo_dancer", "dancer", "mythological", "deva" -> CharacterBuildSpec(
                name = name,
                category = CharacterCategory.INDONESIAN,
                costume = CostumePreset.MYTHOLOGICAL,
                styleId = "char_indo_dancer"
            )
            "western_ranger", "ranger", "cowboy" -> CharacterBuildSpec(
                name = name,
                category = CharacterCategory.WESTERN,
                costume = CostumePreset.FORMAL,
                styleId = "char_western_ranger"
            )
            else -> CharacterBuildSpec(
                name = name,
                category = CharacterCategory.DESI,
                costume = CostumePreset.INDIAN_TRADITIONAL,
                styleId = "char_desi_hero"
            )
        }
    }

    private fun resolveAnimationPreset(raw: String): ResolvedAnimationPreset {
        val cleaned = raw.trim()
        if (cleaned.startsWith(FullBodyAnimationCatalog.FULL_BODY_CLIP_PREFIX)) {
            val id = cleaned.removePrefix(FullBodyAnimationCatalog.FULL_BODY_CLIP_PREFIX)
            val spec = FullBodyAnimationCatalog.byId(id)
            return ResolvedAnimationPreset(
                encodedPresetId = cleaned,
                label = spec?.name ?: id,
                defaultDuration = spec?.defaultDurationFrames ?: 60
            )
        }
        if (cleaned.startsWith(ModularActionEngine.MODULAR_CLIP_PREFIX)) {
            return ResolvedAnimationPreset(encodedPresetId = cleaned, label = "Modular Action", defaultDuration = 60)
        }
        val fbDirect = FullBodyAnimationCatalog.byId(cleaned)
            ?: FullBodyAnimationCatalog.byId("fb_${cleaned.lowercase()}")
            ?: FullBodyAnimationCatalog.allAnimations.firstOrNull {
                it.id.equals(cleaned, ignoreCase = true) || it.name.equals(cleaned, ignoreCase = true)
            }
        if (fbDirect != null) {
            return ResolvedAnimationPreset(
                encodedPresetId = FullBodyAnimationCatalog.encodeClipId(fbDirect.id),
                label = fbDirect.name,
                defaultDuration = fbDirect.defaultDurationFrames
            )
        }
        val modDirect = ModularPresetCatalog.byId(cleaned)
            ?: ModularPresetCatalog.allPresets.firstOrNull {
                it.id.equals(cleaned, ignoreCase = true) || it.name.equals(cleaned, ignoreCase = true)
            }
        if (modDirect != null) {
            val sel = when (modDirect.channel) {
                ModularChannel.EXPRESSION -> ModularControlSelection(expressionId = modDirect.id)
                ModularChannel.HAND_PART -> ModularControlSelection(handPartId = modDirect.id)
                ModularChannel.LEG_PART -> ModularControlSelection(legPartId = modDirect.id)
            }
            return ResolvedAnimationPreset(
                encodedPresetId = ModularActionEngine.encodeSelection(sel),
                label = modDirect.name,
                defaultDuration = modDirect.defaultDurationFrames
            )
        }
        val fallback = FullBodyAnimationCatalog.byId("fb_walk")
        return ResolvedAnimationPreset(
            encodedPresetId = FullBodyAnimationCatalog.encodeClipId(fallback?.id ?: "fb_walk"),
            label = fallback?.name ?: "Walk",
            defaultDuration = fallback?.defaultDurationFrames ?: 60
        )
    }

    private fun resolveExpressionSelection(moodRaw: String): ModularControlSelection {
        val key = moodRaw.trim().uppercase()
        return when (key) {
            "HAPPY", "SMILE", "JOY", "CHEERFUL" -> ModularControlSelection(expressionId = "expr_idle_happy")
            "ANGRY", "MAD", "FURIOUS", "RAGE" -> ModularControlSelection(expressionId = "expr_idle_angry")
            "SAD", "CRY", "SORROW", "UPSET" -> ModularControlSelection(expressionId = "expr_idle_sad")
            "SURPRISED", "SHOCKED", "FEAR", "SCARED" -> ModularControlSelection(expressionId = "expr_fear")
            "SPEAKING", "TALK", "TALKING", "DIALOGUE" -> ModularControlSelection(
                speakingMode = SpeakingMode.YES,
                expressionId = "expr_idle_happy"
            )
            "NEUTRAL", "CALM", "IDLE", "LISTENING" -> ModularControlSelection(
                speakingMode = SpeakingMode.NO,
                expressionId = "expr_listener_face"
            )
            else -> {
                val matched = ModularPresetCatalog.byId(moodRaw.trim())
                ModularControlSelection(expressionId = matched?.id ?: "expr_idle_happy")
            }
        }
    }

    private fun normalizeBoneId(raw: String, skeleton: SkeletonData): String {
        val trimmed = raw.trim()
        val exact = skeleton.bones.firstOrNull {
            it.id.equals(trimmed, ignoreCase = true) || it.name.equals(trimmed, ignoreCase = true)
        }
        if (exact != null) return exact.id
        val alias = when (trimmed.lowercase().replace('-', '_').replace(' ', '_')) {
            "hip", "pelvis", "root" -> "hips"
            "chest", "torso", "back" -> "spine"
            "neck", "face" -> "head"
            "left_upper_arm", "left_arm", "l_arm", "left_shoulder" -> "l_upper_arm"
            "left_forearm", "left_hand", "l_hand" -> "l_forearm"
            "right_upper_arm", "right_arm", "r_arm", "right_shoulder" -> "r_upper_arm"
            "right_forearm", "right_hand", "r_hand" -> "r_forearm"
            "left_thigh", "left_leg", "l_leg" -> "l_thigh"
            "left_shin", "left_foot", "l_foot" -> "l_shin"
            "right_thigh", "right_leg", "r_leg" -> "r_thigh"
            "right_shin", "right_foot", "r_foot" -> "r_shin"
            else -> trimmed.lowercase()
        }
        return skeleton.bones.firstOrNull { it.id == alias }?.id ?: skeleton.bones.first().id
    }

    private fun safeFinite(d: Double): Float =
        if (d.isFinite()) d.toFloat() else 0f

    private fun JSONObject.optFloat(key: String, default: Float): Float {
        val d = optDouble(key, default.toDouble())
        return if (d.isFinite()) d.toFloat() else default
    }

    private data class DirectiveScalarState(
        val fps: Int,
        val totalFrames: Int,
        val backdropPreset: com.example.engine.model.BackdropPreset,
        val skyConfig: SkyEnvironmentConfig,
        val audioTrack: AudioTrackData?,
        val proportionalEdit: com.example.engine.model.ProportionalEditConfig,
        val aspectRatioPreset: AspectRatioPreset,
        val realismPass: RealismPassConfig,
        val sceneLodDistance: Float,
        val sceneFarCullDistance: Float,
        val onionSkin: com.example.engine.model.OnionSkinConfig
    )

    private fun handleAuditSceneDirective(
        directive: String,
        groundTol: Float,
        baseScene: SceneDocument,
        checkpoints: LinkedHashMap<String, SceneDocument>,
        nodes: MutableList<SceneNode>,
        keyframes: MutableList<Keyframe>,
        clips: MutableList<com.example.engine.model.AnimationClipTrack>,
        cameraCuts: MutableList<CameraCutMarker>,
        hiddenLayers: MutableSet<String>,
        renderDisabledLayers: MutableSet<String>,
        vfxEmitters: MutableList<com.example.engine.model.VfxEmitterConfig>,
        impactFramesList: MutableList<com.example.engine.model.ImpactFrameEvent>,
        getScalarState: () -> DirectiveScalarState,
        setScalarState: (DirectiveScalarState) -> Unit,
        findNodeIndex: (String) -> Int,
        commandLogs: MutableList<String>
    ): ScriptApplyResult? {
        fun snapshot(): SceneDocument {
            val st = getScalarState()
            return baseScene.copy(
                nodes = nodes.toList(),
                timeline = baseScene.timeline.copy(
                    fps = st.fps,
                    totalFrames = st.totalFrames,
                    keyframes = keyframes.toList(),
                    clips = clips.toList(),
                    cameraCuts = cameraCuts.toList()
                ),
                backdropPreset = st.backdropPreset,
                skyConfig = st.skyConfig,
                audioTrack = st.audioTrack,
                hiddenLayers = hiddenLayers.toSet(),
                renderDisabledLayers = renderDisabledLayers.toSet(),
                proportionalEdit = st.proportionalEdit,
                aspectRatioPreset = st.aspectRatioPreset,
                realismPass = st.realismPass,
                sceneLodDistance = st.sceneLodDistance,
                sceneFarCullDistance = st.sceneFarCullDistance,
                onionSkin = st.onionSkin,
                vfxEmitters = vfxEmitters.toList(),
                impactFrames = impactFramesList.toList(),
                updatedAt = System.currentTimeMillis()
            )
        }

        fun restore(snap: SceneDocument) {
            nodes.clear(); nodes.addAll(snap.nodes)
            keyframes.clear(); keyframes.addAll(snap.timeline.keyframes)
            clips.clear(); clips.addAll(snap.timeline.clips)
            cameraCuts.clear(); cameraCuts.addAll(snap.timeline.cameraCuts)
            hiddenLayers.clear(); hiddenLayers.addAll(snap.hiddenLayers)
            renderDisabledLayers.clear(); renderDisabledLayers.addAll(snap.renderDisabledLayers)
            vfxEmitters.clear(); vfxEmitters.addAll(snap.vfxEmitters)
            impactFramesList.clear(); impactFramesList.addAll(snap.impactFrames)
            setScalarState(
                DirectiveScalarState(
                    fps = snap.timeline.fps,
                    totalFrames = snap.timeline.totalFrames,
                    backdropPreset = snap.backdropPreset,
                    skyConfig = snap.skyConfig,
                    audioTrack = snap.audioTrack,
                    proportionalEdit = snap.proportionalEdit,
                    aspectRatioPreset = snap.aspectRatioPreset,
                    realismPass = snap.realismPass,
                    sceneLodDistance = snap.sceneLodDistance,
                    sceneFarCullDistance = snap.sceneFarCullDistance,
                    onionSkin = snap.onionSkin
                )
            )
        }

        fun failWithRollback(rollbackTag: String, errorMsg: String): ScriptApplyResult {
            val tag = rollbackTag.ifBlank { "default" }
            val snap = checkpoints[tag] ?: checkpoints["__initial__"]!!
            restore(snap)
            commandLogs.add(errorMsg)
            return ScriptApplyResult(
                ok = false,
                scene = snap,
                appliedOps = 0,
                createdNodes = 0,
                logs = commandLogs,
                error = errorMsg
            )
        }

        when {
            directive.startsWith("checkpoint:") -> {
                val tag = directive.removePrefix("checkpoint:").trim().ifBlank { "default" }
                checkpoints[tag] = snapshot()
                commandLogs.add("CHECKPOINT saved: $tag")
            }
            directive.startsWith("rollback:") -> {
                val tag = directive.removePrefix("rollback:").trim().ifBlank { "default" }
                val snap = checkpoints[tag] ?: checkpoints["__initial__"]!!
                restore(snap)
                commandLogs.add("ROLLBACK restored: $tag")
            }
            directive.startsWith("lint:") -> {
                val parts = directive.removePrefix("lint:").split(":")
                val profile = if (parts.getOrNull(0).equals("strict", ignoreCase = true)) {
                    LintProfile.STRICT
                } else {
                    LintProfile.VISUAL
                }
                val failOnError = parts.getOrNull(1) == "1"
                val report = SceneCraftsmanshipLinter.lint(snapshot(), profile, groundTol)
                val critique = report.critiqueText()
                if (critique.isNotEmpty()) {
                    commandLogs.add(critique)
                }
                if (failOnError && report.hasErrors) {
                    val firstErr = report.findings.firstOrNull { it.severity == "ERROR" }
                    val deltaMsg = if (firstErr != null) {
                        "LINT_SCENE FAILED (${profile.name}): [${firstErr.code}] ${firstErr.target}: ${firstErr.message}. Rolled back to 'default'."
                    } else {
                        "LINT_SCENE FAILED (${profile.name}). Rolled back to 'default'."
                    }
                    return failWithRollback("default", deltaMsg)
                }
            }
            directive.startsWith("assert_grounded:") -> {
                val rest = directive.removePrefix("assert_grounded:")
                val sepIdx = rest.lastIndexOf(':')
                val targetName = (if (sepIdx >= 0) rest.substring(0, sepIdx) else rest).trim()
                val rbTag = (if (sepIdx >= 0) rest.substring(sepIdx + 1) else "default").trim().ifBlank { "default" }
                val idx = findNodeIndex(targetName)
                if (idx < 0) {
                    return failWithRollback(
                        rbTag,
                        "ASSERT_GROUNDED FAILED: node '$targetName' not found. Rolled back to '$rbTag'."
                    )
                }
                val minY = ProjectTelemetryBuilder.computeNodeWorldBounds(nodes[idx]).min.y
                if (minY > groundTol || minY < -groundTol) {
                    val msg = "ASSERT_GROUNDED FAILED: '$targetName' min.y=${ProjectTelemetryBuilder.fmt(minY)}m (tol=${ProjectTelemetryBuilder.fmt(groundTol)}m, delta=${ProjectTelemetryBuilder.fmt(minY)}m). Rolled back to '$rbTag'."
                    return failWithRollback(rbTag, msg)
                }
                commandLogs.add("ASSERT_GROUNDED PASS: '$targetName' min.y=${ProjectTelemetryBuilder.fmt(minY)}m")
            }
            directive.startsWith("assert_clearance:") -> {
                val parts = directive.removePrefix("assert_clearance:").split("|")
                val aName = parts.getOrNull(0)?.trim().orEmpty()
                val bName = parts.getOrNull(1)?.trim().orEmpty()
                val rbTag = parts.getOrNull(2)?.trim()?.ifBlank { "default" } ?: "default"
                val aIdx = findNodeIndex(aName)
                val bIdx = findNodeIndex(bName)
                if (aIdx < 0 || bIdx < 0) {
                    return failWithRollback(
                        rbTag,
                        "ASSERT_CLEARANCE FAILED: missing node(s) '$aName' / '$bName'. Rolled back to '$rbTag'."
                    )
                }
                val ba = ProjectTelemetryBuilder.computeNodeWorldBounds(nodes[aIdx])
                val bb = ProjectTelemetryBuilder.computeNodeWorldBounds(nodes[bIdx])
                val signedGap = SceneCraftsmanshipLinter.computeSignedAabbGap(ba.min, ba.max, bb.min, bb.max)
                if (signedGap < groundTol - 1e-4f) {
                    val delta = groundTol - signedGap
                    val msg = "ASSERT_CLEARANCE FAILED: '$aName' vs '$bName' gap=${ProjectTelemetryBuilder.fmt(signedGap)}m < required ${ProjectTelemetryBuilder.fmt(groundTol)}m (delta=${ProjectTelemetryBuilder.fmt(delta)}m). Rolled back to '$rbTag'."
                    return failWithRollback(rbTag, msg)
                }
                commandLogs.add("ASSERT_CLEARANCE PASS: '$aName' vs '$bName' gap=${ProjectTelemetryBuilder.fmt(signedGap)}m")
            }
            directive.startsWith("assert_connected:") -> {
                val rbTag = directive.removePrefix("assert_connected:").trim().ifBlank { "default" }
                val report = SceneCraftsmanshipLinter.lint(snapshot(), LintProfile.STRICT, groundTol)
                if (report.connectedComponents > 1) {
                    val msg = "ASSERT_CONNECTED FAILED: scene has ${report.connectedComponents} disconnected components. Rolled back to '$rbTag'."
                    return failWithRollback(rbTag, msg)
                }
                commandLogs.add("ASSERT_CONNECTED PASS: components=${report.connectedComponents}")
            }
            directive.startsWith("p9e:") -> {
                handlePhase9EGeometryDirective(
                    payload = directive.removePrefix("p9e:"),
                    nodes = nodes,
                    findNodeIndex = findNodeIndex,
                    commandLogs = commandLogs
                )
            }
            directive.startsWith("p9f:") -> {
                handlePhase9FLookdevDirective(
                    payload = directive.removePrefix("p9f:"),
                    nodes = nodes,
                    commandLogs = commandLogs
                )
            }
            directive.startsWith("p10a:") -> {
                handlePhase10APathTraceDirective(
                    payload = directive.removePrefix("p10a:"),
                    nodes = nodes,
                    commandLogs = commandLogs
                )
            }
            directive.startsWith("p10b:") -> {
                handlePhase10BFormatsDirective(
                    payload = directive.removePrefix("p10b:"),
                    nodes = nodes,
                    commandLogs = commandLogs
                )
            }
            directive.startsWith("p10c:") -> {
                handlePhase10CSubdivDirective(
                    payload = directive.removePrefix("p10c:"),
                    nodes = nodes,
                    commandLogs = commandLogs
                )
            }
            directive.startsWith("p11a:") -> {
                handlePhase11AModifiersDirective(
                    payload = directive.removePrefix("p11a:"),
                    nodes = nodes,
                    commandLogs = commandLogs
                )
            }
            directive.startsWith("p11b:") -> {
                handlePhase11BAnimationDirective(
                    payload = directive.removePrefix("p11b:"),
                    nodes = nodes,
                    keyframes = keyframes,
                    getScalarState = getScalarState,
                    setScalarState = setScalarState,
                    commandLogs = commandLogs
                )
            }
            directive.startsWith("p12a:") -> {
                handlePhase12APixarDirectorDirective(
                    payload = directive.removePrefix("p12a:"),
                    nodes = nodes,
                    keyframes = keyframes,
                    cameraCuts = cameraCuts,
                    getScalarState = getScalarState,
                    setScalarState = setScalarState,
                    commandLogs = commandLogs
                )
            }
            else -> {
                commandLogs.add("AUDIT_SCENE: warning - unknown directive '$directive'.")
            }
        }
        return null
    }

    private fun handlePhase12APixarDirectorDirective(
        payload: String,
        nodes: MutableList<SceneNode>,
        keyframes: MutableList<Keyframe>,
        cameraCuts: MutableList<CameraCutMarker>,
        getScalarState: () -> DirectiveScalarState,
        setScalarState: (DirectiveScalarState) -> Unit,
        commandLogs: MutableList<String>
    ) {
        val j = try {
            JSONObject(payload)
        } catch (t: Throwable) {
            commandLogs.add("P12A: invalid JSON payload (${t.message})")
            return
        }
        val st = getScalarState()
        fun parseOptVec3(obj: JSONObject, key: String): Vec3? {
            val arr = obj.optJSONArray(key) ?: return null
            if (arr.length() < 3) return null
            return Vec3(
                arr.optDouble(0, 0.0).toFloat(),
                arr.optDouble(1, 0.0).toFloat(),
                arr.optDouble(2, 0.0).toFloat()
            )
        }
        when (val kind = j.optString("k", "").trim().lowercase()) {
            "shot_list" -> {
                val arr = j.optJSONArray("shots")
                val specs = ArrayList<com.example.engine.animation.PixarFilmDirector.ShotSpec>()
                val fps = j.optInt("fps", st.fps).coerceIn(12, 60)
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        val sObj = arr.optJSONObject(i) ?: continue
                        val frames = if (sObj.has("frames")) {
                            sObj.optInt("frames", 48)
                        } else if (sObj.has("seconds")) {
                            kotlin.math.round(sObj.optDouble("seconds", 2.0) * fps).toInt()
                        } else {
                            48
                        }
                        val tgt = sObj.optString("target", "").trim().ifEmpty { null }
                        specs.add(
                            com.example.engine.animation.PixarFilmDirector.ShotSpec(
                                name = sObj.optString("name", "Shot_${i + 1}"),
                                frames = frames,
                                lensMm = sObj.optDouble("lens_mm", 50.0).toFloat(),
                                rollDeg = sObj.optDouble("roll_deg", 0.0).toFloat(),
                                camStart = parseOptVec3(sObj, "cam_start"),
                                camEnd = parseOptVec3(sObj, "cam_end"),
                                lookStart = parseOptVec3(sObj, "look_start"),
                                lookEnd = parseOptVec3(sObj, "look_end"),
                                targetName = tgt,
                                angleDeg = sObj.optDouble("angle_deg", 32.0).toFloat(),
                                elevationDeg = sObj.optDouble("elevation_deg", 16.0).toFloat(),
                                dolly = sObj.optDouble("dolly", 1.0).toFloat(),
                                blendFrames = sObj.optInt("blend_frames", 0),
                                ease = sObj.optString("ease", "ease_in_out")
                            )
                        )
                    }
                }
                val res = com.example.engine.animation.PixarFilmDirector.bakeShotList(
                    shots = specs,
                    nodes = nodes,
                    keyframes = keyframes,
                    cameraCuts = cameraCuts,
                    fps = fps,
                    startFrame = j.optInt("start_frame", 0),
                    clearExisting = j.optBoolean("clear_existing", true)
                )
                if (res.ok && res.endFrame + 1 > st.totalFrames) {
                    setScalarState(st.copy(totalFrames = res.endFrame + 1, fps = fps))
                }
                commandLogs.add(res.summary)
            }
            "squash_stretch" -> {
                val objName = j.optString("name", "").trim()
                val node = if (objName.isNotEmpty()) {
                    nodes.lastOrNull { it.name == objName }
                } else {
                    nodes.lastOrNull { it.nodeType == NodeType.MESH }
                }
                if (node == null) {
                    commandLogs.add("SQUASH_STRETCH[FAIL]: node '$objName' not found")
                    return
                }
                val res = com.example.engine.animation.PixarFilmDirector.bakeSquashStretch(
                    node = node,
                    keyframes = keyframes,
                    seconds = j.optDouble("seconds", 1.0).toFloat(),
                    squash = j.optDouble("squash", 0.75).toFloat(),
                    stretch = j.optDouble("stretch", 1.28).toFloat(),
                    anticipation = j.optDouble("anticipation", 0.18).toFloat(),
                    cycles = j.optInt("cycles", 1),
                    fps = j.optInt("fps", 24),
                    startFrame = j.optInt("start_frame", 0),
                    groundLock = j.optBoolean("ground_lock", true)
                )
                if (res.ok && res.endFrame + 1 > st.totalFrames) {
                    setScalarState(st.copy(totalFrames = res.endFrame + 1))
                }
                commandLogs.add(res.summary)
            }
            "animate_arc" -> {
                val objName = j.optString("name", "").trim()
                val node = if (objName.isNotEmpty()) {
                    nodes.lastOrNull { it.name == objName }
                } else {
                    nodes.lastOrNull { it.nodeType == NodeType.MESH }
                }
                if (node == null) {
                    commandLogs.add("ANIMATE_ARC[FAIL]: node '$objName' not found")
                    return
                }
                val res = com.example.engine.animation.PixarFilmDirector.bakeAnimateArc(
                    node = node,
                    keyframes = keyframes,
                    to = parseOptVec3(j, "to"),
                    delta = parseOptVec3(j, "delta"),
                    seconds = j.optDouble("seconds", 1.5).toFloat(),
                    arcHeight = j.optDouble("arc_height", 1.2).toFloat(),
                    anticipation = j.optDouble("anticipation", 0.15).toFloat(),
                    overshoot = j.optDouble("overshoot", 0.12).toFloat(),
                    bankDeg = j.optDouble("bank_deg", 10.0).toFloat(),
                    autoSquash = j.optBoolean("auto_squash", true),
                    fps = j.optInt("fps", 24),
                    startFrame = j.optInt("start_frame", 0)
                )
                if (res.ok && res.endFrame + 1 > st.totalFrames) {
                    setScalarState(st.copy(totalFrames = res.endFrame + 1))
                }
                commandLogs.add(res.summary)
            }
            "living_idle" -> {
                val objName = j.optString("name", "").trim()
                val node = if (objName.isNotEmpty()) {
                    nodes.lastOrNull { it.name == objName }
                } else {
                    nodes.lastOrNull { it.nodeType == NodeType.MESH }
                }
                if (node == null) {
                    commandLogs.add("LIVING_IDLE[FAIL]: node '$objName' not found")
                    return
                }
                val res = com.example.engine.animation.PixarFilmDirector.bakeLivingIdle(
                    node = node,
                    keyframes = keyframes,
                    seconds = j.optDouble("seconds", 4.0).toFloat(),
                    breathAmp = j.optDouble("breath_amp", 0.025).toFloat(),
                    swayDeg = j.optDouble("sway_deg", 2.5).toFloat(),
                    cycleSec = j.optDouble("cycle_sec", 2.6).toFloat(),
                    seed = j.optInt("seed", 1),
                    fps = j.optInt("fps", 24),
                    startFrame = j.optInt("start_frame", 0)
                )
                if (res.ok && res.endFrame + 1 > st.totalFrames) {
                    setScalarState(st.copy(totalFrames = res.endFrame + 1))
                }
                commandLogs.add(res.summary)
            }
            "join_parts", "auto_rig_assembly" -> {
                handlePhase12AMeshJoinAndRigDirective(
                    kind = kind,
                    j = j,
                    nodes = nodes,
                    keyframes = keyframes,
                    commandLogs = commandLogs
                )
            }
            else -> commandLogs.add("P12A: unknown kind '$kind'")
        }
    }

    private fun handlePhase12AMeshJoinAndRigDirective(
        kind: String,
        j: JSONObject,
        nodes: MutableList<SceneNode>,
        keyframes: MutableList<Keyframe>,
        commandLogs: MutableList<String>
    ) {
        fun parseStringList(obj: JSONObject, key: String): List<String> {
            val arr = obj.optJSONArray(key) ?: return emptyList()
            val out = ArrayList<String>(arr.length())
            for (i in 0 until arr.length()) {
                val item = arr.optString(i, "").trim()
                if (item.isNotEmpty()) out.add(item)
            }
            return out
        }

        val parts = parseStringList(j, "parts")
        val prefix = j.optString("prefix", "").trim().ifEmpty { null }
        val exclude = parseStringList(j, "exclude")
        val defaultName = if (kind == "auto_rig_assembly") "Rigged_Model" else "Joined_Mesh"
        val requestedName = j.optString("name", defaultName).trim().ifEmpty { defaultName }
        val keepOriginals = j.optBoolean("keep_originals", false)
        val weldTol = j.optDouble("weld_tol", 0.0).toFloat().coerceIn(0f, 0.25f)
        val centerPivotGround = j.optBoolean("center_pivot_ground", true)
        val bakeCreviceAo = j.optBoolean("bake_crevice_ao", true)

        val matched = com.example.engine.model.UniversalMeshJoinEngine.resolveAssemblyNodes(
            allNodes = nodes,
            parts = parts,
            prefix = prefix,
            exclude = exclude
        )
        val res = com.example.engine.model.UniversalMeshJoinEngine.joinNodes(
            sourceNodes = matched,
            allNodes = nodes,
            targetName = requestedName,
            weldTol = weldTol,
            centerPivotGround = centerPivotGround,
            bakeCreviceAo = bakeCreviceAo
        )
        val joined = res.joinedNode
        if (!res.ok || joined == null) {
            val tag = if (kind == "auto_rig_assembly") "AUTO_RIG_ASSEMBLY" else "JOIN_PARTS"
            commandLogs.add("$tag[FAIL][$requestedName]: ${res.summary}")
            return
        }

        val srcIds = res.sourceNodeIds.toSet()
        if (!keepOriginals) {
            nodes.removeAll { it.id in srcIds }
            keyframes.removeAll { it.targetNodeId in srcIds }
        }

        var finalName = requestedName
        if (nodes.any { it.name.equals(finalName, ignoreCase = true) }) {
            var suffix = 2
            while (nodes.any { it.name.equals("${requestedName}_$suffix", ignoreCase = true) }) {
                suffix++
            }
            finalName = "${requestedName}_$suffix"
        }
        val namedJoined = if (finalName != joined.name) joined.copy(name = finalName) else joined

        if (kind == "auto_rig_assembly") {
            val templateRaw = j.optString("template", "HUMAN").trim().ifEmpty { "HUMAN" }
            val voxelRes = j.optInt("voxel_res", 40).coerceIn(16, 64)
            val template = com.example.engine.animation.AutoRigTemplate.fromString(templateRaw)
            val rigged = com.example.engine.animation.AutoRigEngine.autoRigNode(
                node = namedJoined,
                template = template,
                voxelRes = voxelRes
            )
            nodes.add(rigged)
            val boneCount = rigged.skeleton?.bones?.size ?: 0
            val vertCount = rigged.mesh?.vertexCount ?: 0
            commandLogs.add(
                "AUTO_RIG_ASSEMBLY[OK][${rigged.name}]: parts=${res.partCount} verts=$vertCount " +
                    "bones=$boneCount template=${template.name} dqs=${rigged.useDualQuaternionSkinning}"
            )
        } else {
            nodes.add(namedJoined)
            commandLogs.add(res.summary)
        }
    }

    private fun handlePhase11BAnimationDirective(
        payload: String,
        nodes: MutableList<SceneNode>,
        keyframes: MutableList<Keyframe>,
        getScalarState: () -> DirectiveScalarState,
        setScalarState: (DirectiveScalarState) -> Unit,
        commandLogs: MutableList<String>
    ) {
        val j = try {
            JSONObject(payload)
        } catch (t: Throwable) {
            commandLogs.add("P11B: invalid JSON payload (${t.message})")
            return
        }
        val st = getScalarState()
        when (val kind = j.optString("k", "").trim().lowercase()) {
            "turntable" -> {
                val objName = j.optString("name", "").trim()
                val node = if (objName.isNotEmpty()) {
                    nodes.lastOrNull { it.name == objName }
                } else {
                    nodes.lastOrNull { it.nodeType == NodeType.MESH }
                }
                if (node == null) {
                    commandLogs.add("TURNTABLE[FAIL]: node '$objName' not found")
                    return
                }
                val res = com.example.engine.animation.StudioAnimationDirector.bakeTurntable(
                    node = node,
                    keyframes = keyframes,
                    seconds = j.optDouble("seconds", 4.0).toFloat(),
                    turns = j.optDouble("turns", 1.0).toFloat(),
                    axis = j.optString("axis", "y"),
                    ease = j.optString("ease", "linear"),
                    fps = j.optInt("fps", st.fps),
                    startFrame = j.optInt("start_frame", 0)
                )
                if (res.endFrame > st.totalFrames) {
                    setScalarState(st.copy(totalFrames = res.endFrame))
                }
                commandLogs.add(res.summary)
            }
            "camera_orbit" -> {
                val targetRaw = j.optString("target", "").trim()
                val res = com.example.engine.animation.StudioAnimationDirector.bakeCameraOrbit(
                    nodes = nodes,
                    keyframes = keyframes,
                    targetName = targetRaw.ifEmpty { null },
                    seconds = j.optDouble("seconds", 5.0).toFloat(),
                    sweepDeg = j.optDouble("sweep_deg", 360.0).toFloat(),
                    elevationDeg = j.optDouble("elevation_deg", 22.0).toFloat(),
                    lensMm = j.optDouble("lens_mm", 50.0).toFloat(),
                    fillRatio = j.optDouble("fill", 0.72).toFloat(),
                    dollyZoom = j.optDouble("dolly_zoom", 0.0).toFloat(),
                    fps = j.optInt("fps", st.fps),
                    startFrame = j.optInt("start_frame", 0)
                )
                if (res.endFrame > st.totalFrames) {
                    setScalarState(st.copy(totalFrames = res.endFrame))
                }
                commandLogs.add(res.summary)
            }
            "spring_follow" -> {
                val leaderName = j.optString("leader", "").trim()
                val followerName = j.optString("follower", "").trim()
                val leader = nodes.lastOrNull { it.name == leaderName }
                val follower = nodes.lastOrNull { it.name == followerName }
                if (leader == null || follower == null) {
                    commandLogs.add("SPRING_FOLLOW[FAIL]: leader='$leaderName' or follower='$followerName' not found")
                    return
                }
                val res = com.example.engine.animation.StudioAnimationDirector.bakeSpringFollow(
                    leader = leader,
                    follower = follower,
                    keyframes = keyframes,
                    stiffness = j.optDouble("stiffness", 18.0).toFloat(),
                    damping = j.optDouble("damping", 4.5).toFloat(),
                    seconds = j.optDouble("seconds", 4.0).toFloat(),
                    fps = j.optInt("fps", 24),
                    startFrame = j.optInt("start_frame", 0)
                )
                if (res.endFrame > st.totalFrames) {
                    setScalarState(st.copy(totalFrames = res.endFrame))
                }
                commandLogs.add(res.summary)
            }
            else -> commandLogs.add("P11B: unknown kind '$kind'")
        }
    }

    private fun handlePhase11AModifiersDirective(
        payload: String,
        nodes: MutableList<SceneNode>,
        commandLogs: MutableList<String>
    ) {
        val j = try {
            JSONObject(payload)
        } catch (t: Throwable) {
            commandLogs.add("P11A: invalid JSON payload (${t.message})")
            return
        }
        fun parseVec3Field(key: String, defX: Float, defY: Float, defZ: Float): Vec3 {
            val arr = j.optJSONArray(key) ?: return Vec3(defX, defY, defZ)
            return Vec3(
                arr.optDouble(0, defX.toDouble()).toFloat(),
                arr.optDouble(1, defY.toDouble()).toFloat(),
                arr.optDouble(2, defZ.toDouble()).toFloat()
            )
        }
        when (val kind = j.optString("k", "").trim().lowercase()) {
            "array_linear" -> {
                val objName = j.optString("name", "").trim()
                val idx = if (objName.isNotEmpty()) nodes.indexOfLast { it.name == objName && it.mesh != null } else nodes.indexOfLast { it.mesh != null }
                if (idx < 0) { commandLogs.add("ARRAY_LINEAR[FAIL]: mesh node '$objName' not found"); return }
                val cur = nodes[idx]
                val mesh = cur.mesh ?: return
                val count = j.optInt("count", 4)
                val offset = parseVec3Field("offset", 1f, 0f, 0f)
                val rotStep = parseVec3Field("rot_step", 0f, 0f, 0f)
                val scaleStep = parseVec3Field("scale_step", 1f, 1f, 1f)
                val merge = j.optBoolean("merge", true)
                val res = com.example.engine.model.UniversalProceduralModifiers.buildLinearArray(mesh, count, offset, rotStep, scaleStep, merge)
                if (merge && res.mergedMesh != null) {
                    nodes[idx] = cur.copy(mesh = res.mergedMesh)
                } else {
                    for (ci in 1 until res.instances.size) {
                        val tr = res.instances[ci]
                        nodes.add(
                            cur.copy(
                                id = java.util.UUID.randomUUID().toString(),
                                name = "${cur.name}_$ci",
                                transform = Transform3D(
                                    position = cur.transform.position + tr.position,
                                    rotation = cur.transform.rotation + tr.rotation,
                                    scale = Vec3(cur.transform.scale.x * tr.scale.x, cur.transform.scale.y * tr.scale.y, cur.transform.scale.z * tr.scale.z)
                                )
                            )
                        )
                    }
                }
                commandLogs.add("ARRAY_LINEAR[OK][${cur.name}]: count=${res.instanceCount} merge=$merge tris=${res.triangleCount}")
            }
            "array_radial" -> {
                val objName = j.optString("name", "").trim()
                val idx = if (objName.isNotEmpty()) nodes.indexOfLast { it.name == objName && it.mesh != null } else nodes.indexOfLast { it.mesh != null }
                if (idx < 0) { commandLogs.add("ARRAY_RADIAL[FAIL]: mesh node '$objName' not found"); return }
                val cur = nodes[idx]
                val mesh = cur.mesh ?: return
                val count = j.optInt("count", 6)
                val radius = j.optDouble("radius", 0.5).toFloat()
                val axis = j.optString("axis", "y").trim().lowercase()
                val sweepDeg = j.optDouble("sweep_deg", 360.0).toFloat()
                val alignRadial = j.optBoolean("align_radial", true)
                val merge = j.optBoolean("merge", true)
                val res = com.example.engine.model.UniversalProceduralModifiers.buildRadialArray(mesh, count, radius, axis, sweepDeg, alignRadial, merge)
                if (merge && res.mergedMesh != null) {
                    nodes[idx] = cur.copy(mesh = res.mergedMesh)
                } else {
                    if (res.instances.isNotEmpty()) {
                        val t0 = res.instances[0]
                        nodes[idx] = cur.copy(transform = Transform3D(cur.transform.position + t0.position, cur.transform.rotation + t0.rotation, cur.transform.scale))
                    }
                    for (ci in 1 until res.instances.size) {
                        val tr = res.instances[ci]
                        nodes.add(
                            cur.copy(
                                id = java.util.UUID.randomUUID().toString(),
                                name = "${cur.name}_$ci",
                                transform = Transform3D(cur.transform.position + tr.position, cur.transform.rotation + tr.rotation, cur.transform.scale)
                            )
                        )
                    }
                }
                commandLogs.add("ARRAY_RADIAL[OK][${cur.name}]: count=${res.instanceCount} r=$radius axis=$axis merge=$merge tris=${res.triangleCount}")
            }
            "array_grid" -> {
                val objName = j.optString("name", "").trim()
                val idx = if (objName.isNotEmpty()) nodes.indexOfLast { it.name == objName && it.mesh != null } else nodes.indexOfLast { it.mesh != null }
                if (idx < 0) { commandLogs.add("ARRAY_GRID[FAIL]: mesh node '$objName' not found"); return }
                val cur = nodes[idx]
                val mesh = cur.mesh ?: return
                val nx = j.optInt("nx", 2)
                val ny = j.optInt("ny", 1)
                val nz = j.optInt("nz", 2)
                val spacing = parseVec3Field("spacing", 1f, 1f, 1f)
                val centered = j.optBoolean("centered", true)
                val merge = j.optBoolean("merge", true)
                val res = com.example.engine.model.UniversalProceduralModifiers.buildGridArray(mesh, nx, ny, nz, spacing, centered, merge)
                if (merge && res.mergedMesh != null) {
                    nodes[idx] = cur.copy(mesh = res.mergedMesh)
                } else {
                    if (res.instances.isNotEmpty()) {
                        nodes[idx] = cur.copy(transform = cur.transform.copy(position = cur.transform.position + res.instances[0].position))
                    }
                    for (ci in 1 until res.instances.size) {
                        nodes.add(
                            cur.copy(
                                id = java.util.UUID.randomUUID().toString(),
                                name = "${cur.name}_$ci",
                                transform = cur.transform.copy(position = cur.transform.position + res.instances[ci].position)
                            )
                        )
                    }
                }
                commandLogs.add("ARRAY_GRID[OK][${cur.name}]: grid=${nx}x${ny}x${nz} count=${res.instanceCount} merge=$merge tris=${res.triangleCount}")
            }
            "scatter_surface" -> {
                val hostName = j.optString("host", "").trim()
                val instName = j.optString("instance", "").trim()
                val hostNode = nodes.lastOrNull { it.name == hostName && it.mesh != null }
                val instNode = nodes.lastOrNull { it.name == instName && it.mesh != null }
                if (hostNode?.mesh == null || instNode?.mesh == null) {
                    commandLogs.add("SCATTER_SURFACE[FAIL]: host='$hostName' or instance='$instName' not found")
                    return
                }
                val count = j.optInt("count", 24)
                val minDist = j.optDouble("min_dist", 0.0).toFloat()
                val maxSlopeDeg = j.optDouble("max_slope_deg", 90.0).toFloat()
                val alignNormal = j.optBoolean("align_normal", true)
                val sr = j.optJSONArray("scale_range")
                val sMin = sr?.optDouble(0, 1.0)?.toFloat() ?: 1f
                val sMax = sr?.optDouble(1, sMin.toDouble())?.toFloat() ?: sMin
                val seed = j.optInt("seed", 42)
                val merge = j.optBoolean("merge", true)
                val outName = j.optString("name", "").trim().ifEmpty { "${instNode.name}_Scatter" }

                val res = com.example.engine.model.UniversalProceduralModifiers.buildSurfaceScatter(
                    hostMesh = hostNode.mesh,
                    hostTransform = hostNode.transform,
                    instanceMesh = instNode.mesh,
                    count = count,
                    minDist = minDist,
                    maxSlopeDeg = maxSlopeDeg,
                    alignNormal = alignNormal,
                    scaleMin = sMin,
                    scaleMax = sMax,
                    seed = seed,
                    merge = merge
                )
                if (merge && res.mergedMesh != null) {
                    nodes.add(
                        SceneNode(
                            name = outName,
                            nodeType = NodeType.MESH,
                            transform = Transform3D(),
                            mesh = res.mergedMesh,
                            material = instNode.material
                        )
                    )
                } else {
                    for (ci in res.instances.indices) {
                        nodes.add(
                            instNode.copy(
                                id = java.util.UUID.randomUUID().toString(),
                                name = "${outName}_${ci + 1}",
                                transform = res.instances[ci]
                            )
                        )
                    }
                }
                commandLogs.add("SCATTER_SURFACE[OK][$outName]: count=${res.instanceCount} minDist=$minDist slope<=$maxSlopeDeg seed=$seed merge=$merge tris=${res.triangleCount}")
            }
            "deform" -> {
                val objName = j.optString("name", "").trim()
                val mode = j.optString("mode", "bend").trim().lowercase()
                val amount = j.optDouble("amount", 0.0).toFloat()
                val axis = j.optString("axis", "y").trim().lowercase()
                val idx = if (objName.isNotEmpty()) nodes.indexOfLast { it.name == objName && it.mesh != null } else nodes.indexOfLast { it.mesh != null }
                if (idx < 0) { commandLogs.add("PIPE_DEFORM[FAIL]: mesh node '$objName' not found"); return }
                val cur = nodes[idx]
                val mesh = cur.mesh ?: return
                val outMesh = com.example.engine.model.UniversalProceduralModifiers.applyPipeDeform(mesh, mode, amount, axis)
                nodes[idx] = cur.copy(mesh = outMesh)
                commandLogs.add("PIPE_DEFORM[OK][${cur.name}]: mode=$mode amount=$amount axis=$axis tris=${outMesh.triangleCount}")
            }
            else -> commandLogs.add("P11A: unknown kind '$kind'")
        }
    }

    private fun handlePhase10CSubdivDirective(
        payload: String,
        nodes: MutableList<SceneNode>,
        commandLogs: MutableList<String>
    ) {
        val j = try {
            JSONObject(payload)
        } catch (t: Throwable) {
            commandLogs.add("P10C: invalid JSON payload (${t.message})")
            return
        }
        when (val kind = j.optString("k", "").trim().lowercase()) {
            "subdiv_crease" -> {
                val objName = j.optString("name", "").trim()
                val levels = j.optInt("levels", 2).coerceIn(1, 3)
                val crease = j.optDouble("crease", 0.75).toFloat().coerceIn(0f, 1f)
                val angleDeg = j.optDouble("angle_deg", 35.0).toFloat().coerceIn(5f, 175f)
                val region = j.optString("region", "").trim().lowercase()
                val limitSurface = j.optBoolean("limit_surface", true)

                val idx = if (objName.isNotEmpty()) {
                    nodes.indexOfLast { it.name == objName && it.mesh != null }
                } else {
                    nodes.indexOfLast { it.mesh != null }
                }
                if (idx < 0) {
                    commandLogs.add("SUBDIV_CREASE[FAIL]: mesh node '$objName' not found")
                    return
                }
                val cur = nodes[idx]
                val mesh = cur.mesh ?: return
                val res = com.example.engine.model.NativeSubdivCreaseBridge.subdivideWithCrease(
                    mesh = mesh,
                    levels = levels,
                    crease = crease,
                    angleDeg = angleDeg,
                    region = region,
                    limitSurface = limitSurface
                )
                nodes[idx] = cur.copy(mesh = res.mesh)
                commandLogs.add(
                    "SUBDIV_CREASE[OK][${cur.name}]: levels=$levels crease=$crease region=$region limit=$limitSurface tris=${res.inputTris}->${res.outputTris} native=${res.usedNative}"
                )
            }
            else -> commandLogs.add("P10C: unknown kind '$kind'")
        }
    }

    private fun handlePhase10BFormatsDirective(
        payload: String,
        nodes: MutableList<SceneNode>,
        commandLogs: MutableList<String>
    ) {
        val j = try {
            JSONObject(payload)
        } catch (t: Throwable) {
            commandLogs.add("P10B: invalid JSON payload (${t.message})")
            return
        }
        when (val kind = j.optString("k", "").trim().lowercase()) {
            "import_fbx" -> {
                val path = j.optString("path", "").trim()
                val scale = j.optDouble("scale", 1.0).toFloat()
                val prefix = j.optString("name_prefix", "").trim()
                val res = com.example.engine.io.NativeFbxImportBridge.importFbxFile(
                    file = java.io.File(path),
                    scale = scale,
                    namePrefix = prefix
                )
                if (res.ok) {
                    nodes.addAll(res.nodes)
                    commandLogs.add("IMPORT_FBX[OK]: meshes=${res.meshCount} tris=${res.triangleCount} native=${res.usedNative}")
                } else {
                    commandLogs.add("IMPORT_FBX[FAIL]: ${res.error ?: "unknown error"}")
                }
            }
            "export_usdz" -> {
                val path = j.optString("path", "").trim()
                val res = com.example.engine.io.UsdzAnd3mfExporter.exportUsdz(nodes, java.io.File(path))
                if (res.ok) {
                    commandLogs.add("EXPORT_USDZ[OK]: meshes=${res.meshCount} tris=${res.triangleCount} aligned64=${res.aligned64} bytes=${res.byteSize}")
                } else {
                    commandLogs.add("EXPORT_USDZ[FAIL]: ${res.error ?: "unknown error"}")
                }
            }
            "export_3mf" -> {
                val path = j.optString("path", "").trim()
                val unit = j.optString("unit", "millimeter").trim().ifEmpty { "millimeter" }
                val res = com.example.engine.io.UsdzAnd3mfExporter.export3mf(nodes, java.io.File(path), unit)
                if (res.ok) {
                    commandLogs.add("EXPORT_3MF[OK]: meshes=${res.meshCount} tris=${res.triangleCount} unit=${res.unit} bytes=${res.byteSize}")
                } else {
                    commandLogs.add("EXPORT_3MF[FAIL]: ${res.error ?: "unknown error"}")
                }
            }
            else -> commandLogs.add("P10B: unknown kind '$kind'")
        }
    }

    private fun handlePhase10APathTraceDirective(
        payload: String,
        nodes: List<SceneNode>,
        commandLogs: MutableList<String>
    ) {
        val j = try {
            JSONObject(payload)
        } catch (t: Throwable) {
            commandLogs.add("P10A: invalid JSON payload (${t.message})")
            return
        }
        when (val kind = j.optString("k", "").trim().lowercase()) {
            "render_pathtrace" -> {
                val width = j.optInt("width", 640).coerceIn(64, 1280)
                val height = j.optInt("height", 360).coerceIn(64, 1280)
                val samples = j.optInt("samples", 24).coerceIn(1, 64)
                val bounces = j.optInt("bounces", 4).coerceIn(1, 6)
                val denoise = j.optBoolean("denoise", true)
                val exposure = j.optDouble("exposure", 1.0).toFloat().coerceIn(0.1f, 8.0f)
                val outPath = j.optString("out", "").trim().takeIf { it.isNotEmpty() }
                val res = com.example.engine.render.NativePathTracerBridge.renderScene(
                    nodes = nodes,
                    width = width,
                    height = height,
                    samples = samples,
                    bounces = bounces,
                    denoise = denoise,
                    exposure = exposure,
                    outputFile = outPath?.let { java.io.File(it) }
                )
                commandLogs.add(
                    "PATHTRACE_RENDER[OK]: ${res.width}x${res.height} spp=${res.samples} bounces=${res.bounces} tris=${res.triangleCount} native=${res.usedNative} luma=${"%.3f".format(res.meanLuminance)} ms=${res.elapsedMs}"
                )
            }
            else -> commandLogs.add("P10A: unknown kind '$kind'")
        }
    }

    private fun handlePhase9FLookdevDirective(
        payload: String,
        nodes: MutableList<SceneNode>,
        commandLogs: MutableList<String>
    ) {
        val j = try {
            JSONObject(payload)
        } catch (t: Throwable) {
            commandLogs.add("P9F: invalid JSON payload (${t.message})")
            return
        }
        when (val kind = j.optString("k", "").trim().lowercase()) {
            "studio_lighting" -> {
                val preset = j.optString("preset", "three_point")
                val intensity = j.optDouble("intensity", 1.0).toFloat()
                val replaceAll = j.optBoolean("replace_all", false)
                val res = StudioLookdevDirector.applyStudioLighting(
                    preset = preset,
                    nodes = nodes,
                    intensityScale = intensity,
                    replaceAllLights = replaceAll
                )
                commandLogs.add(res.summary)
            }
            "auto_frame" -> {
                val target = j.optString("target", "").takeIf { it.isNotBlank() }
                val angle = j.optString("angle", "three_quarter")
                val lensMm = j.optDouble("lens_mm", 50.0).toFloat()
                val fill = j.optDouble("fill", 0.72).toFloat()
                val res = StudioLookdevDirector.applyAutoFrame(
                    targetName = target,
                    angle = angle,
                    lensMm = lensMm,
                    fillRatio = fill,
                    nodes = nodes
                )
                commandLogs.add(res.summary)
            }
            "lookdev_audit" -> {
                val report = StudioLookdevDirector.buildLookdevAuditSummary(nodes)
                commandLogs.add(report.summary)
            }
            else -> commandLogs.add("P9F: unknown kind '$kind'")
        }
    }

    private fun handlePhase9EGeometryDirective(
        payload: String,
        nodes: MutableList<SceneNode>,
        findNodeIndex: (String) -> Int,
        commandLogs: MutableList<String>
    ) {
        val j = try {
            JSONObject(payload)
        } catch (t: Throwable) {
            commandLogs.add("P9E: invalid JSON payload (${t.message})")
            return
        }
        val kind = j.optString("k", "").trim().lowercase()
        when (kind) {
            "bevel_region", "inset_region" -> {
                val objName = j.optString("name", "").trim()
                val idx = if (objName.isNotEmpty()) findNodeIndex(objName) else nodes.indexOfLast { it.mesh != null }
                if (idx < 0) {
                    commandLogs.add("P9E[$kind]: node '$objName' not found.")
                    return
                }
                val cur = nodes[idx]
                val mesh = cur.mesh ?: return
                val region = j.optString("region", "top")
                val amount = j.optDouble("amount", 0.03).toFloat()
                val depth = j.optDouble("depth", 0.0).toFloat()
                val opMode = if (kind == "inset_region") "inset" else "bevel"
                val nextMesh = com.example.engine.model.UniversalProceduralGeometry.applySemanticRegionOp(
                    mesh = mesh,
                    region = region,
                    op = opMode,
                    amount = amount,
                    depth = depth
                )
                nodes[idx] = cur.copy(mesh = nextMesh)
                commandLogs.add("P9E[$opMode][$objName]: region=$region tris=${nextMesh.triangleCount}")
            }
            "extrude2d", "revolve", "sweep", "gear", "thread" -> {
                val rawName = j.optString("name", "").trim().ifBlank { "Proc_${nodes.size + 1}" }
                val posArr = j.optJSONArray("pos")
                val px = posArr?.optDouble(0, 0.0)?.toFloat() ?: 0f
                val py = posArr?.optDouble(1, 0.0)?.toFloat() ?: 0f
                val pz = posArr?.optDouble(2, 0.0)?.toFloat() ?: 0f
                val colorHex = parseColorHex(j.optString("color", "#94A3B8").ifBlank { "#94A3B8" })
                val surface = j.optString("surface", "").trim().lowercase()
                var rough = j.optDouble("roughness", 0.45).toFloat().coerceIn(0.04f, 1.0f)
                var metal = j.optDouble("metallic", 0.0).toFloat().coerceIn(0.0f, 1.0f)
                var bump = 0f
                var coat = 0f
                var sss = 0f
                when (surface) {
                    "matte" -> { rough = 0.82f; metal = 0.00f; bump = 0.05f }
                    "glossy" -> { rough = 0.14f; metal = 0.00f; coat = 0.65f }
                    "skin" -> { rough = 0.48f; metal = 0.00f; bump = 0.08f; coat = 0.08f; sss = 0.45f }
                    "fabric" -> { rough = 0.86f; metal = 0.00f; bump = 0.22f; sss = 0.08f }
                    "leather" -> { rough = 0.46f; metal = 0.00f; bump = 0.25f; coat = 0.18f }
                    "wood" -> { rough = 0.58f; metal = 0.00f; bump = 0.28f; coat = 0.12f }
                    "metal" -> { rough = 0.22f; metal = 0.95f; bump = 0.05f }
                    "brushed_metal" -> { rough = 0.34f; metal = 0.92f; bump = 0.18f }
                    "ceramic" -> { rough = 0.16f; metal = 0.00f; bump = 0.02f; coat = 0.75f; sss = 0.05f }
                    "glass" -> { rough = 0.06f; metal = 0.00f; coat = 0.90f; sss = 0.10f }
                    "rubber" -> { rough = 0.76f; metal = 0.00f; bump = 0.15f }
                    "stone" -> { rough = 0.84f; metal = 0.00f; bump = 0.35f }
                }

                fun parsePairs(arr: org.json.JSONArray?): List<Pair<Float, Float>> {
                    if (arr == null) return emptyList()
                    val out = ArrayList<Pair<Float, Float>>(arr.length())
                    for (i in 0 until arr.length()) {
                        val pt = arr.optJSONArray(i) ?: continue
                        if (pt.length() >= 2) {
                            out.add(pt.optDouble(0, 0.0).toFloat() to pt.optDouble(1, 0.0).toFloat())
                        }
                    }
                    return out
                }

                fun parseVec3s(arr: org.json.JSONArray?): List<Vec3> {
                    if (arr == null) return emptyList()
                    val out = ArrayList<Vec3>(arr.length())
                    for (i in 0 until arr.length()) {
                        val pt = arr.optJSONArray(i) ?: continue
                        if (pt.length() >= 3) {
                            out.add(
                                Vec3(
                                    pt.optDouble(0, 0.0).toFloat(),
                                    pt.optDouble(1, 0.0).toFloat(),
                                    pt.optDouble(2, 0.0).toFloat()
                                )
                            )
                        }
                    }
                    return out
                }

                val rawMesh = when (kind) {
                    "extrude2d" -> {
                        val outer = parsePairs(j.optJSONArray("pts"))
                        val holesJson = j.optJSONArray("holes")
                        val holes = ArrayList<List<Pair<Float, Float>>>()
                        if (holesJson != null) {
                            for (hi in 0 until holesJson.length()) {
                                val h = parsePairs(holesJson.optJSONArray(hi))
                                if (h.size >= 3) holes.add(h)
                            }
                        }
                        val depth = j.optDouble("depth", 0.2).toFloat()
                        val bevel = j.optDouble("bevel", 0.0).toFloat()
                        com.example.engine.model.UniversalProceduralGeometry.extrudePolygon2D(outer, depth, holes, bevel)
                    }
                    "revolve" -> {
                        val profile = parsePairs(j.optJSONArray("profile"))
                        val segs = j.optInt("segments", 24)
                        com.example.engine.model.UniversalProceduralGeometry.buildRevolve(profile, segs)
                    }
                    "sweep" -> {
                        val profile = parsePairs(j.optJSONArray("profile"))
                        val path = parseVec3s(j.optJSONArray("path"))
                        val closed = j.optBoolean("closed", false)
                        com.example.engine.model.UniversalProceduralGeometry.buildSweep(profile, path, closed)
                    }
                    "gear" -> {
                        val teeth = j.optInt("teeth", 16)
                        val module = j.optDouble("module", 0.05).toFloat()
                        val height = j.optDouble("height", 0.12).toFloat()
                        val bore = j.optDouble("bore", 0.0).toFloat()
                        com.example.engine.model.UniversalProceduralGeometry.buildSpurGear(teeth, module, height, bore)
                    }
                    else -> {
                        val rMinor = j.optDouble("r_minor", 0.08).toFloat()
                        val rMajor = j.optDouble("r_major", 0.10).toFloat()
                        val pitch = j.optDouble("pitch", 0.04).toFloat()
                        val turns = j.optInt("turns", 6)
                        val segs = j.optInt("segments", 24)
                        com.example.engine.model.UniversalProceduralGeometry.buildHelicalThread(rMinor, rMajor, pitch, turns, segs)
                    }
                }
                val finalMesh = if (kind == "sweep") rawMesh else com.example.engine.model.UniversalProceduralGeometry.centerVertically(rawMesh)
                val mat = MaterialData(
                    name = "$rawName Mat",
                    baseColor = colorHex,
                    metallic = metal,
                    roughness = rough,
                    proceduralBumpStrength = bump,
                    clearcoat = coat,
                    subsurface = sss
                )
                val existingIdx = findNodeIndex(rawName)
                val node = SceneNode(
                    name = rawName,
                    nodeType = NodeType.MESH,
                    primitiveKind = PrimitiveKind.CUSTOM,
                    transform = Transform3D(position = Vec3(px, py, pz)),
                    mesh = finalMesh,
                    material = mat
                )
                if (existingIdx >= 0) {
                    nodes[existingIdx] = node.copy(id = nodes[existingIdx].id)
                } else {
                    nodes.add(node)
                }
                commandLogs.add("P9E[$kind][$rawName]: verts=${finalMesh.vertexCount} tris=${finalMesh.triangleCount}")
            }
            else -> commandLogs.add("P9E: unknown kind '$kind'")
        }
    }

    private fun handlePhaseFQuickOps(
        op: String,
        j: JSONObject,
        nodes: MutableList<SceneNode>,
        keyframes: MutableList<Keyframe>,
        vfxEmitters: MutableList<com.example.engine.model.VfxEmitterConfig>,
        currentOnionSkin: com.example.engine.model.OnionSkinConfig,
        findNodeIndex: (String) -> Int,
        commandLogs: MutableList<String>
    ): com.example.engine.model.OnionSkinConfig {
        when (op) {
            "set_keyframe_curve" -> {
                val objName = j.optString("object_name", "").trim()
                val frame = j.optInt("frame", 0)
                val preset = com.example.engine.model.KeyframeEasingPreset.fromString(
                    j.optString("easing", "ease_in_out")
                )
                val outX = j.optDouble("out_x", preset.outX.toDouble()).toFloat().coerceIn(0f, 1f)
                val outY = j.optDouble("out_y", preset.outY.toDouble()).toFloat().coerceIn(-0.6f, 1.6f)
                val inX = j.optDouble("in_x", preset.inX.toDouble()).toFloat().coerceIn(0f, 1f)
                val inY = j.optDouble("in_y", preset.inY.toDouble()).toFloat().coerceIn(-0.6f, 1.6f)
                val objIdx = if (objName.isNotEmpty()) findNodeIndex(objName) else -1
                val targetId = if (objIdx >= 0) nodes[objIdx].id else null
                var updated = 0
                for (i in keyframes.indices) {
                    val kf = keyframes[i]
                    val matchObj = targetId == null || kf.targetNodeId == targetId
                    if (matchObj && kf.frame == frame) {
                        keyframes[i] = kf.copy(
                            easingPreset = preset,
                            outX = outX,
                            outY = outY,
                            inX = inX,
                            inY = inY
                        )
                        updated++
                    }
                }
                commandLogs.add("SET_KEYFRAME_CURVE[${objName.ifBlank { "all" }}@${frame}f]: preset=${preset.name} updated=$updated")
            }
            "set_onion_skinning" -> {
                val enabled = j.optBoolean("enabled", true)
                val prevFrames = j.optInt("prev_frames", 2).coerceIn(0, 5)
                val nextFrames = j.optInt("next_frames", 2).coerceIn(0, 5)
                val opacity = j.optDouble("opacity", 0.3).toFloat().coerceIn(0.05f, 0.85f)
                val updated = com.example.engine.model.OnionSkinConfig(
                    enabled = enabled,
                    prevFrames = prevFrames,
                    nextFrames = nextFrames,
                    opacity = opacity
                ).clamped()
                commandLogs.add("SET_ONION_SKINNING: enabled=$enabled prev=$prevFrames next=$nextFrames opacity=${"%.2f".format(opacity)}")
                return updated
            }
            "add_vfx_particle_emitter" -> {
                val emName = j.optString("name", "").trim().ifBlank { "VFX Emitter" }
                val preset = com.example.engine.model.VfxParticlePreset.fromString(
                    j.optString("preset", "fire")
                )
                val px = j.optDouble("x", 0.0).toFloat()
                val py = j.optDouble("y", 0.0).toFloat()
                val pz = j.optDouble("z", 0.0).toFloat()
                val count = j.optInt("count", 400).coerceIn(1, com.example.engine.model.VfxEmitterConfig.MAX_PARTICLES)
                val scale = j.optDouble("scale", 1.0).toFloat().coerceIn(0.1f, 8.0f)
                val emitter = com.example.engine.model.VfxEmitterConfig(
                    id = "vfx_${emName.lowercase().replace(' ', '_')}_${vfxEmitters.size}",
                    name = emName,
                    preset = preset,
                    position = Vec3(px, py, pz),
                    count = count,
                    scale = scale
                ).clamped()
                val existingIdx = vfxEmitters.indexOfFirst { it.name.equals(emName, ignoreCase = true) }
                if (existingIdx >= 0) vfxEmitters[existingIdx] = emitter else vfxEmitters.add(emitter)
                commandLogs.add("ADD_VFX_PARTICLE_EMITTER[$emName]: preset=${preset.name} count=$count scale=${"%.2f".format(scale)}")
            }
        }
        return currentOnionSkin
    }

    private fun normalizeVolumetricPrimitiveScale(
        kind: PrimitiveKind,
        baseMesh: MeshData,
        requestedSize: Vec3
    ): Vec3 {
        val shouldNormalize = when (kind) {
            PrimitiveKind.SPHERE,
            PrimitiveKind.UV_SPHERE,
            PrimitiveKind.CYLINDER,
            PrimitiveKind.CONE,
            PrimitiveKind.PYRAMID,
            PrimitiveKind.TORUS,
            PrimitiveKind.CAPSULE -> true
            PrimitiveKind.CUBE,
            PrimitiveKind.PLANE,
            PrimitiveKind.CIRCLE,
            PrimitiveKind.CUSTOM -> false
        }
        if (!shouldNormalize) return requestedSize
        val verts = baseMesh.vertices
        if (verts.size < 3) return requestedSize
        var minX = Float.POSITIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var minZ = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        var maxZ = Float.NEGATIVE_INFINITY
        var hasFinite = false
        var i = 0
        while (i + 2 < verts.size) {
            val vx = verts[i]
            val vy = verts[i + 1]
            val vz = verts[i + 2]
            if (vx.isFinite() && vy.isFinite() && vz.isFinite()) {
                hasFinite = true
                if (vx < minX) minX = vx
                if (vy < minY) minY = vy
                if (vz < minZ) minZ = vz
                if (vx > maxX) maxX = vx
                if (vy > maxY) maxY = vy
                if (vz > maxZ) maxZ = vz
            }
            i += 3
        }
        if (!hasFinite) return requestedSize
        val ex = maxX - minX
        val ey = maxY - minY
        val ez = maxZ - minZ
        val sx = if (ex.isFinite() && ex > 1e-4f) requestedSize.x / ex else requestedSize.x
        val sy = if (ey.isFinite() && ey > 1e-4f) requestedSize.y / ey else requestedSize.y
        val sz = if (ez.isFinite() && ez > 1e-4f) requestedSize.z / ez else requestedSize.z
        return Vec3(
            x = if (sx.isFinite()) sx else requestedSize.x,
            y = if (sy.isFinite()) sy else requestedSize.y,
            z = if (sz.isFinite()) sz else requestedSize.z
        )
    }
}
