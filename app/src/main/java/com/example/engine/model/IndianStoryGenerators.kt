package com.example.engine.model

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

enum class StoryGeneratorCategory(val label: String) {
    VILLAGE("Village"),
    VEHICLES("Vehicles"),
    ANIMALS("Animals"),
    TEMPLE_FX("Temple/FX")
}

enum class WeaponKind(val label: String) {
    SWORD("Sword"),
    BOW("Bow"),
    GADA("Gada"),
    STAFF("Staff")
}

enum class EmotionIconKind(val label: String) {
    HEART("Heart"),
    IDEA("Idea"),
    EXCLAMATION("Alert !"),
    QUESTION("Query ?")
}

enum class StoryGeneratorPreset(
    val op: String,
    val label: String,
    val category: StoryGeneratorCategory,
    val accentHex: Long
) {
    // Village & Architecture (21)
    STAIRS("add_stairs", "Stairs", StoryGeneratorCategory.VILLAGE, 0xFFCBD5E1),
    ARCH("add_arch", "Arch", StoryGeneratorCategory.VILLAGE, 0xFFD4B483),
    HOUSE("add_house", "Village House", StoryGeneratorCategory.VILLAGE, 0xFFB45309),
    WATER("add_water", "Pond / Water", StoryGeneratorCategory.VILLAGE, 0xFF0EA5E9),
    FENCE("add_fence", "Fence", StoryGeneratorCategory.VILLAGE, 0xFF8B5A2B),
    ROAD("add_road", "Village Road", StoryGeneratorCategory.VILLAGE, 0xFF64748B),
    GEAR("add_gear", "Gear", StoryGeneratorCategory.VILLAGE, 0xFF94A3B8),
    WELL("add_well", "Village Well", StoryGeneratorCategory.VILLAGE, 0xFF60A5FA),
    CAMPFIRE("add_campfire", "Campfire", StoryGeneratorCategory.VILLAGE, 0xFFF97316),
    BOAT("add_boat", "River Boat", StoryGeneratorCategory.VILLAGE, 0xFF92400E),
    GRASS_PATCH("add_grass_patch", "Grass Patch", StoryGeneratorCategory.VILLAGE, 0xFF22C55E),
    LAMP_POST("add_lamp_post", "Lamp Post", StoryGeneratorCategory.VILLAGE, 0xFFFACC15),
    CHARPAI("add_charpai", "Charpai", StoryGeneratorCategory.VILLAGE, 0xFFA16207),
    SIGNBOARD("add_signboard", "Signboard", StoryGeneratorCategory.VILLAGE, 0xFFB45309),
    HANDPUMP("add_handpump", "Handpump", StoryGeneratorCategory.VILLAGE, 0xFF2563EB),
    HAYSTACK("add_haystack", "Haystack", StoryGeneratorCategory.VILLAGE, 0xFFEAB308),
    TEA_STALL("add_tea_stall", "Chai Stall", StoryGeneratorCategory.VILLAGE, 0xFFD97706),
    CHULHA("add_chulha", "Mitti Chulha", StoryGeneratorCategory.VILLAGE, 0xFFF97316),
    SCHOOL_DESK("add_school_desk", "School Desk", StoryGeneratorCategory.VILLAGE, 0xFF92400E),

    // Vehicles (5)
    BULLOCK_CART("add_bullock_cart", "Bullock Cart", StoryGeneratorCategory.VEHICLES, 0xFFA16207),
    AUTO_RICKSHAW("add_auto_rickshaw", "Auto Rickshaw", StoryGeneratorCategory.VEHICLES, 0xFF16A34A),
    TRACTOR("add_tractor", "Tractor", StoryGeneratorCategory.VEHICLES, 0xFFDC2626),
    BICYCLE("add_bicycle", "Bicycle", StoryGeneratorCategory.VEHICLES, 0xFF38BDF8),
    JEEP("add_jeep", "Village Jeep", StoryGeneratorCategory.VEHICLES, 0xFF65A30D),

    // Animals (4)
    COW("add_cow", "Desi Cow", StoryGeneratorCategory.ANIMALS, 0xFFF8FAFC),
    DOG("add_dog", "Village Dog", StoryGeneratorCategory.ANIMALS, 0xFFD97706),
    BIRD("add_bird", "Story Bird", StoryGeneratorCategory.ANIMALS, 0xFF0EA5E9),
    ELEPHANT("add_elephant", "Elephant", StoryGeneratorCategory.ANIMALS, 0xFF94A3B8),

    // Temple, Mythic & Story FX (9)
    TEMPLE_TOWER("add_temple_tower", "Mandir Tower", StoryGeneratorCategory.TEMPLE_FX, 0xFFE6A15C),
    TEMPLE_BELL("add_temple_bell", "Temple Bell", StoryGeneratorCategory.TEMPLE_FX, 0xFFF59E0B),
    WEAPON_SWORD("add_weapon", "Divine Sword", StoryGeneratorCategory.TEMPLE_FX, 0xFFF59E0B),
    THRONE("add_throne", "Royal Throne", StoryGeneratorCategory.TEMPLE_FX, 0xFFD4AF37),
    EMOTION_ICON("add_emotion_icon", "Emotion Icon", StoryGeneratorCategory.TEMPLE_FX, 0xFFEF4444),
    MAGIC_AURA("add_magic_aura", "Divine Halo", StoryGeneratorCategory.TEMPLE_FX, 0xFFFACC15),
    LIGHTNING("add_lightning", "Lightning", StoryGeneratorCategory.TEMPLE_FX, 0xFF38BDF8),
    DUST_PUFF("add_dust_puff", "Dust Puff", StoryGeneratorCategory.TEMPLE_FX, 0xFFD6D3D1),
    WATERFALL("add_waterfall", "Waterfall", StoryGeneratorCategory.TEMPLE_FX, 0xFF38BDF8)
}

data class GeneratedStoryResult(
    val primaryNode: SceneNode,
    val extraNodes: List<SceneNode> = emptyList(),
    val keyframes: List<Keyframe> = emptyList()
)

/**
 * 37 Procedural Indian Story, Village, Vehicle, Animal & Mythic FX 3D Generators.
 * All generators build clean, vertex-colored, low-poly, GPU-instancing-friendly [MeshData]
 * with finite unit-length normals, valid UVs, and triangle counts well below 60,000.
 */
object IndianStoryGenerators {

    // ---------- Lightweight Vertex-Colored Low-Poly Mesh Builder ----------

    private class PolyBuilder {
        private val verts = ArrayList<Float>(512)
        private val uvs = ArrayList<Float>(384)
        private val cols = ArrayList<Float>(512)
        private val idx = ArrayList<Int>(768)

        fun addBox(
            cx: Float, cy: Float, cz: Float,
            sx: Float, sy: Float, sz: Float,
            colorHex: Long,
            rotXDeg: Float = 0f,
            rotYDeg: Float = 0f,
            rotZDeg: Float = 0f
        ) {
            val hx = sx * 0.5f; val hy = sy * 0.5f; val hz = sz * 0.5f
            val r = red(colorHex); val g = green(colorHex); val b = blue(colorHex)
            val faces = arrayOf(
                floatArrayOf(-hx, -hy, hz, hx, -hy, hz, hx, hy, hz, -hx, hy, hz),       // +Z
                floatArrayOf(hx, -hy, -hz, -hx, -hy, -hz, -hx, hy, -hz, hx, hy, -hz),   // -Z
                floatArrayOf(hx, -hy, hz, hx, -hy, -hz, hx, hy, -hz, hx, hy, hz),       // +X
                floatArrayOf(-hx, -hy, -hz, -hx, -hy, hz, -hx, hy, hz, -hx, hy, -hz),   // -X
                floatArrayOf(-hx, hy, hz, hx, hy, hz, hx, hy, -hz, -hx, hy, -hz),       // +Y
                floatArrayOf(-hx, -hy, -hz, hx, -hy, -hz, hx, -hy, hz, -hx, -hy, hz)    // -Y
            )
            val fUvs = floatArrayOf(0f, 0f, 1f, 0f, 1f, 1f, 0f, 1f)
            val shade = floatArrayOf(1.0f, 0.94f, 0.96f, 0.90f, 1.05f, 0.82f)
            for (f in 0 until 6) {
                val base = verts.size / 3
                val arr = faces[f]
                val sh = shade[f]
                for (c in 0 until 4) {
                    val p = rotateEuler(arr[c * 3], arr[c * 3 + 1], arr[c * 3 + 2], rotXDeg, rotYDeg, rotZDeg)
                    verts.add(cx + p[0]); verts.add(cy + p[1]); verts.add(cz + p[2])
                    uvs.add(fUvs[c * 2]); uvs.add(fUvs[c * 2 + 1])
                    cols.add((r * sh).coerceIn(0f, 1f))
                    cols.add((g * sh).coerceIn(0f, 1f))
                    cols.add((b * sh).coerceIn(0f, 1f))
                }
                idx.add(base); idx.add(base + 1); idx.add(base + 2)
                idx.add(base); idx.add(base + 2); idx.add(base + 3)
            }
        }

        fun addCylinder(
            cx: Float, cy: Float, cz: Float,
            radiusBottom: Float, radiusTop: Float, height: Float,
            segments: Int = 12,
            colorHex: Long,
            rotXDeg: Float = 0f,
            rotYDeg: Float = 0f,
            rotZDeg: Float = 0f,
            capTop: Boolean = true,
            capBottom: Boolean = true
        ) {
            val segs = segments.coerceIn(5, 32)
            val hy = height * 0.5f
            val r = red(colorHex); val g = green(colorHex); val b = blue(colorHex)
            val base = verts.size / 3

            for (i in 0..segs) {
                val t = i.toFloat() / segs.toFloat()
                val a = t * 2f * PI.toFloat()
                val ca = cos(a); val sa = sin(a)

                val pb = rotateEuler(ca * radiusBottom, -hy, sa * radiusBottom, rotXDeg, rotYDeg, rotZDeg)
                verts.add(cx + pb[0]); verts.add(cy + pb[1]); verts.add(cz + pb[2])
                uvs.add(t); uvs.add(0f)
                cols.add((r * 0.92f).coerceIn(0f, 1f)); cols.add((g * 0.92f).coerceIn(0f, 1f)); cols.add((b * 0.92f).coerceIn(0f, 1f))

                val pt = rotateEuler(ca * radiusTop, hy, sa * radiusTop, rotXDeg, rotYDeg, rotZDeg)
                verts.add(cx + pt[0]); verts.add(cy + pt[1]); verts.add(cz + pt[2])
                uvs.add(t); uvs.add(1f)
                cols.add((r * 1.04f).coerceIn(0f, 1f)); cols.add((g * 1.04f).coerceIn(0f, 1f)); cols.add((b * 1.04f).coerceIn(0f, 1f))
            }

            for (i in 0 until segs) {
                val b0 = base + i * 2
                val t0 = b0 + 1
                val b1 = b0 + 2
                val t1 = b0 + 3
                idx.add(b0); idx.add(t0); idx.add(t1)
                idx.add(b0); idx.add(t1); idx.add(b1)
            }

            if (capTop && radiusTop > 1e-4f) {
                val centerIdx = verts.size / 3
                val pc = rotateEuler(0f, hy, 0f, rotXDeg, rotYDeg, rotZDeg)
                verts.add(cx + pc[0]); verts.add(cy + pc[1]); verts.add(cz + pc[2])
                uvs.add(0.5f); uvs.add(0.5f)
                cols.add((r * 1.05f).coerceIn(0f, 1f)); cols.add((g * 1.05f).coerceIn(0f, 1f)); cols.add((b * 1.05f).coerceIn(0f, 1f))
                for (i in 0 until segs) {
                    val t0 = base + i * 2 + 1
                    val t1 = base + (i + 1) * 2 + 1
                    idx.add(centerIdx); idx.add(t1); idx.add(t0)
                }
            }

            if (capBottom && radiusBottom > 1e-4f) {
                val centerIdx = verts.size / 3
                val pc = rotateEuler(0f, -hy, 0f, rotXDeg, rotYDeg, rotZDeg)
                verts.add(cx + pc[0]); verts.add(cy + pc[1]); verts.add(cz + pc[2])
                uvs.add(0.5f); uvs.add(0.5f)
                cols.add((r * 0.84f).coerceIn(0f, 1f)); cols.add((g * 0.84f).coerceIn(0f, 1f)); cols.add((b * 0.84f).coerceIn(0f, 1f))
                for (i in 0 until segs) {
                    val b0 = base + i * 2
                    val b1 = base + (i + 1) * 2
                    idx.add(centerIdx); idx.add(b0); idx.add(b1)
                }
            }
        }

        fun addCone(
            cx: Float, cy: Float, cz: Float,
            radius: Float, height: Float,
            segments: Int = 10,
            colorHex: Long,
            rotXDeg: Float = 0f,
            rotYDeg: Float = 0f,
            rotZDeg: Float = 0f
        ) {
            addCylinder(cx, cy, cz, radius, 0.002f, height, segments, colorHex, rotXDeg, rotYDeg, rotZDeg, capTop = false, capBottom = true)
        }

        fun addSphere(
            cx: Float, cy: Float, cz: Float,
            rx: Float, ry: Float = rx, rz: Float = rx,
            stacks: Int = 7, slices: Int = 10,
            colorHex: Long
        ) {
            val st = stacks.coerceIn(4, 16)
            val sl = slices.coerceIn(6, 24)
            val r = red(colorHex); val g = green(colorHex); val b = blue(colorHex)
            val base = verts.size / 3
            for (i in 0..st) {
                val v = i.toFloat() / st.toFloat()
                val phi = v * PI.toFloat()
                val sp = sin(phi); val cp = cos(phi)
                val shade = 0.86f + 0.18f * (1f - v)
                for (j in 0..sl) {
                    val u = j.toFloat() / sl.toFloat()
                    val theta = u * 2f * PI.toFloat()
                    val x = sp * cos(theta) * rx
                    val y = cp * ry
                    val z = sp * sin(theta) * rz
                    verts.add(cx + x); verts.add(cy + y); verts.add(cz + z)
                    uvs.add(u); uvs.add(v)
                    cols.add((r * shade).coerceIn(0f, 1f))
                    cols.add((g * shade).coerceIn(0f, 1f))
                    cols.add((b * shade).coerceIn(0f, 1f))
                }
            }
            val stride = sl + 1
            for (i in 0 until st) {
                for (j in 0 until sl) {
                    val a = base + i * stride + j
                    val bIdx = a + 1
                    val c = a + stride
                    val d = c + 1
                    idx.add(a); idx.add(c); idx.add(bIdx)
                    idx.add(bIdx); idx.add(c); idx.add(d)
                }
            }
        }

        fun addTorus(
            cx: Float, cy: Float, cz: Float,
            majorR: Float, minorR: Float,
            majorSegs: Int = 18, minorSegs: Int = 8,
            colorHex: Long,
            rotXDeg: Float = 0f,
            rotYDeg: Float = 0f,
            rotZDeg: Float = 0f
        ) {
            val ma = majorSegs.coerceIn(8, 32)
            val mi = minorSegs.coerceIn(5, 16)
            val r = red(colorHex); val g = green(colorHex); val b = blue(colorHex)
            val base = verts.size / 3
            for (i in 0..ma) {
                val u = i.toFloat() / ma.toFloat()
                val theta = u * 2f * PI.toFloat()
                val ct = cos(theta); val st = sin(theta)
                for (j in 0..mi) {
                    val v = j.toFloat() / mi.toFloat()
                    val phi = v * 2f * PI.toFloat()
                    val cp = cos(phi); val sp = sin(phi)
                    val rr = majorR + minorR * cp
                    val lx = rr * ct
                    val ly = minorR * sp
                    val lz = rr * st
                    val p = rotateEuler(lx, ly, lz, rotXDeg, rotYDeg, rotZDeg)
                    verts.add(cx + p[0]); verts.add(cy + p[1]); verts.add(cz + p[2])
                    uvs.add(u); uvs.add(v)
                    val sh = 0.90f + 0.14f * (sp * 0.5f + 0.5f)
                    cols.add((r * sh).coerceIn(0f, 1f))
                    cols.add((g * sh).coerceIn(0f, 1f))
                    cols.add((b * sh).coerceIn(0f, 1f))
                }
            }
            val stride = mi + 1
            for (i in 0 until ma) {
                for (j in 0 until mi) {
                    val a = base + i * stride + j
                    val bIdx = a + 1
                    val c = a + stride
                    val d = c + 1
                    idx.add(a); idx.add(c); idx.add(d)
                    idx.add(a); idx.add(d); idx.add(bIdx)
                }
            }
        }

        fun addTubeSegment(
            x0: Float, y0: Float, z0: Float,
            x1: Float, y1: Float, z1: Float,
            radius: Float,
            colorHex: Long,
            sides: Int = 6
        ) {
            val dx = x1 - x0; val dy = y1 - y0; val dz = z1 - z0
            val len = sqrt(dx * dx + dy * dy + dz * dz)
            if (len < 1e-5f) return
            val dirX = dx / len; val dirY = dy / len; val dirZ = dz / len
            val refX = if (abs(dirY) < 0.9f) 0f else 1f
            val refY = if (abs(dirY) < 0.9f) 1f else 0f
            var ux = dirY * 0f - dirZ * refY
            var uy = dirZ * refX - dirX * 0f
            var uz = dirX * refY - dirY * refX
            val uLen = sqrt(ux * ux + uy * uy + uz * uz).coerceAtLeast(1e-5f)
            ux /= uLen; uy /= uLen; uz /= uLen
            val vx = dirY * uz - dirZ * uy
            val vy = dirZ * ux - dirX * uz
            val vz = dirX * uy - dirY * ux

            val r = red(colorHex); val g = green(colorHex); val b = blue(colorHex)
            val base = verts.size / 3
            val sCount = sides.coerceIn(4, 12)
            for (k in 0..sCount) {
                val t = k.toFloat() / sCount.toFloat()
                val ang = t * 2f * PI.toFloat()
                val c = cos(ang) * radius; val s = sin(ang) * radius
                val ox = ux * c + vx * s; val oy = uy * c + vy * s; val oz = uz * c + vz * s
                verts.add(x0 + ox); verts.add(y0 + oy); verts.add(z0 + oz)
                uvs.add(t); uvs.add(0f)
                cols.add(r); cols.add(g); cols.add(b)
                verts.add(x1 + ox); verts.add(y1 + oy); verts.add(z1 + oz)
                uvs.add(t); uvs.add(1f)
                cols.add(r); cols.add(g); cols.add(b)
            }
            for (k in 0 until sCount) {
                val b0 = base + k * 2
                val t0 = b0 + 1
                val b1 = b0 + 2
                val t1 = b0 + 3
                idx.add(b0); idx.add(t0); idx.add(t1)
                idx.add(b0); idx.add(t1); idx.add(b1)
            }
        }

        fun addWheel(cx: Float, cy: Float, cz: Float, radius: Float, width: Float, spokes: Int, tireHex: Long, rimHex: Long) {
            addTorus(cx, cy, cz, radius - width * 0.25f, width * 0.35f, 16, 7, tireHex, rotZDeg = 90f)
            addCylinder(cx, cy, cz, width * 0.35f, width * 0.35f, width * 0.7f, 10, rimHex, rotZDeg = 90f)
            val sp = spokes.coerceIn(4, 12)
            for (k in 0 until sp) {
                val a = (k.toFloat() / sp.toFloat()) * 2f * PI.toFloat()
                val ey = cy + cos(a) * (radius - width * 0.3f)
                val ez = cz + sin(a) * (radius - width * 0.3f)
                addTubeSegment(cx, cy, cz, cx, ey, ez, (width * 0.12f).coerceAtLeast(0.02f), rimHex, 5)
            }
        }

        fun addGableWall(
            cx: Float, baseY: Float, cz: Float,
            width: Float, peakHeight: Float,
            colorHex: Long,
            facingFront: Boolean = true
        ) {
            val hw = width * 0.5f
            val r = red(colorHex); val g = green(colorHex); val b = blue(colorHex)
            val shade = if (facingFront) 0.99f else 0.93f
            val cr = (r * shade).coerceIn(0f, 1f)
            val cg = (g * shade).coerceIn(0f, 1f)
            val cb = (b * shade).coerceIn(0f, 1f)
            val base = verts.size / 3
            if (facingFront) {
                verts.add(cx - hw); verts.add(baseY); verts.add(cz)
                verts.add(cx + hw); verts.add(baseY); verts.add(cz)
                verts.add(cx); verts.add(baseY + peakHeight); verts.add(cz)
            } else {
                verts.add(cx + hw); verts.add(baseY); verts.add(cz)
                verts.add(cx - hw); verts.add(baseY); verts.add(cz)
                verts.add(cx); verts.add(baseY + peakHeight); verts.add(cz)
            }
            uvs.add(0f); uvs.add(0f); uvs.add(1f); uvs.add(0f); uvs.add(0.5f); uvs.add(1f)
            for (k in 0 until 3) {
                cols.add(cr); cols.add(cg); cols.add(cb)
            }
            idx.add(base); idx.add(base + 1); idx.add(base + 2)
        }

        fun addCurvedGrassBlade(
            bx: Float, bz: Float,
            height: Float,
            baseHalfWidth: Float,
            yawRad: Float,
            bendDist: Float,
            colorHex: Long
        ) {
            // Right (blade width) and forward (blade curve) basis vectors on XZ plane
            val fx = cos(yawRad)
            val fz = sin(yawRad)
            val rx = -fz
            val rz = fx

            val r = red(colorHex); val g = green(colorHex); val b = blue(colorHex)
            val base = verts.size / 3

            // 3 height rings + sharp tip (7 vertices, 5 triangles per blade, ground-flush at Y=0)
            val levels = floatArrayOf(0.0f, 0.36f, 0.72f)
            val widths = floatArrayOf(1.0f, 0.78f, 0.44f)
            val shades = floatArrayOf(0.68f, 0.90f, 1.04f)
            for (lv in 0 until 3) {
                val t = levels[lv]
                val hw = baseHalfWidth * widths[lv]
                val curve = bendDist * t * t
                val cx = bx + fx * curve
                val cy = height * t
                val cz = bz + fz * curve
                val sh = shades[lv]
                val cr = (r * sh).coerceIn(0f, 1f)
                val cg = (g * sh).coerceIn(0f, 1f)
                val cb = (b * sh).coerceIn(0f, 1f)

                verts.add(cx - rx * hw); verts.add(cy); verts.add(cz - rz * hw)
                uvs.add(0f); uvs.add(t)
                cols.add(cr); cols.add(cg); cols.add(cb)

                verts.add(cx + rx * hw); verts.add(cy); verts.add(cz + rz * hw)
                uvs.add(1f); uvs.add(t)
                cols.add(cr); cols.add(cg); cols.add(cb)
            }
            // Curved tip vertex
            val tipCurve = bendDist
            verts.add(bx + fx * tipCurve); verts.add(height); verts.add(bz + fz * tipCurve)
            uvs.add(0.5f); uvs.add(1f)
            cols.add((r * 1.12f).coerceIn(0f, 1f))
            cols.add((g * 1.12f).coerceIn(0f, 1f))
            cols.add((b * 1.12f).coerceIn(0f, 1f))

            // 2 quads + 1 tip triangle
            idx.add(base); idx.add(base + 1); idx.add(base + 3)
            idx.add(base); idx.add(base + 3); idx.add(base + 2)
            idx.add(base + 2); idx.add(base + 3); idx.add(base + 5)
            idx.add(base + 2); idx.add(base + 5); idx.add(base + 4)
            idx.add(base + 4); idx.add(base + 5); idx.add(base + 6)
        }

        fun build(useVertexColors: Boolean = true): MeshData {
            val vArr = verts.toFloatArray()
            val iArr = idx.toIntArray()
            val nArr = MeshModifiersEngine.computeSmoothNormals(vArr, iArr)
            return MeshData(
                vertices = vArr,
                normals = nArr,
                uvs = uvs.toFloatArray(),
                indices = iArr,
                colors = cols.toFloatArray(),
                useVertexColors = useVertexColors
            )
        }
    }

    private fun wrapNode(
        name: String,
        mesh: MeshData,
        position: Vec3,
        scale: Float = 1f,
        baseColor: Long = 0xFFFFFFFF,
        roughness: Float = 0.65f,
        metallic: Float = 0.08f,
        cullMode: CullMode = CullMode.NONE
    ): SceneNode {
        val s = scale.coerceIn(0.1f, 50f)
        return SceneNode(
            name = name,
            nodeType = NodeType.MESH,
            primitiveKind = PrimitiveKind.CUSTOM,
            transform = Transform3D(position = position, scale = Vec3(s, s, s)),
            mesh = mesh,
            material = MaterialData(
                name = "$name Mat",
                baseColor = baseColor,
                roughness = roughness,
                metallic = metallic,
                cullMode = cullMode
            )
        )
    }

    // =========================================================================
    // A. ARCHITECTURE & VILLAGE PACK (21)
    // =========================================================================

    fun createStairs(
        name: String = "Stairs",
        steps: Int = 8,
        width: Float = 2.0f,
        height: Float = 2.2f,
        depth: Float = 3.0f,
        position: Vec3 = Vec3.ZERO,
        colorHex: Long = 0xFFCBD5E1
    ): SceneNode {
        val n = steps.coerceIn(2, 32)
        val w = width.coerceIn(0.4f, 20f)
        val h = height.coerceIn(0.3f, 20f)
        val d = depth.coerceIn(0.5f, 30f)
        val stepH = h / n
        val stepD = d / n
        val b = PolyBuilder()
        for (i in 0 until n) {
            val curH = stepH * (i + 1)
            val cz = -d * 0.5f + stepD * (i + 0.5f)
            b.addBox(0f, curH * 0.5f, cz, w, curH, stepD * 1.02f, colorHex)
        }
        // Subtle handrail posts on sides
        b.addBox(-w * 0.48f, h * 0.5f + 0.35f, 0f, 0.08f, 0.12f, d, darken(colorHex, 0.78f))
        b.addBox(w * 0.48f, h * 0.5f + 0.35f, 0f, 0.08f, 0.12f, d, darken(colorHex, 0.78f))
        return wrapNode(name, b.build(), position, roughness = 0.72f)
    }

    fun createArch(
        name: String = "Arch",
        width: Float = 3.0f,
        height: Float = 3.4f,
        thickness: Float = 0.45f,
        position: Vec3 = Vec3.ZERO,
        colorHex: Long = 0xFFD4B483
    ): SceneNode {
        val w = width.coerceIn(1.0f, 18f)
        val h = height.coerceIn(1.2f, 20f)
        val th = thickness.coerceIn(0.15f, 3f)
        val pillarH = h * 0.62f
        val halfSpan = w * 0.5f - th * 0.5f
        val b = PolyBuilder()
        val trim = darken(colorHex, 0.82f)
        // Left & right pillars + plinths + capitals
        for (sign in listOf(-1f, 1f)) {
            val px = sign * halfSpan
            b.addBox(px, 0.15f, 0f, th * 1.35f, 0.3f, th * 1.35f, trim)
            b.addBox(px, pillarH * 0.5f, 0f, th, pillarH, th, colorHex)
            b.addBox(px, pillarH, 0f, th * 1.3f, 0.22f, th * 1.3f, trim)
        }
        // Segmented arch ring
        val archRadius = halfSpan
        val segs = 12
        val segLen = (PI.toFloat() * archRadius / segs) * 1.15f
        for (i in 0 until segs) {
            val a = ((i + 0.5f) / segs.toFloat()) * PI.toFloat()
            val ax = cos(a) * archRadius
            val ay = pillarH + sin(a) * (h - pillarH).coerceAtLeast(archRadius * 0.5f)
            val rotZ = ((a - PI.toFloat() * 0.5f) * 180f / PI.toFloat())
            b.addBox(ax, ay, 0f, segLen, th * 0.92f, th, colorHex, rotZDeg = rotZ)
        }
        // Keystone crown
        b.addBox(0f, h + th * 0.18f, 0f, th * 0.8f, th * 0.8f, th * 1.15f, 0xFFF59E0B)
        return wrapNode(name, b.build(), position, roughness = 0.7f)
    }

    fun createHouse(
        name: String = "Village_House",
        width: Float = 3.6f,
        depth: Float = 3.2f,
        height: Float = 2.4f,
        position: Vec3 = Vec3.ZERO,
        wallColorHex: Long = 0xFFF5E6CA,
        roofColorHex: Long = 0xFFB45309
    ): SceneNode {
        val w = width.coerceIn(1.5f, 16f)
        val d = depth.coerceIn(1.5f, 16f)
        val h = height.coerceIn(1.4f, 10f)
        val b = PolyBuilder()

        val plinthH = 0.28f
        val verandaD = (d * 0.30f).coerceIn(0.65f, 1.6f)
        val stoneMain = 0xFF8C857B
        val stoneDark = 0xFF6B655D
        val dadoOchre = darken(wallColorHex, 0.86f)
        val timberDark = 0xFF5C3419
        val timberMid = 0xFF78350F
        val interiorDark = 0xFF2B221E
        val ridgeHex = darken(roofColorHex, 0.78f)
        val eaveHex = darken(roofColorHex, 0.66f)

        // 1. Stone plinth foundation flush at Y = 0 (extends forward for front veranda)
        b.addBox(0f, plinthH * 0.5f, verandaD * 0.5f, w + 0.36f, plinthH, d + verandaD + 0.32f, stoneMain)
        b.addBox(0f, 0.05f, verandaD * 0.5f, w + 0.44f, 0.10f, d + verandaD + 0.40f, stoneDark)
        // Two-tier front stone entrance steps leading to veranda
        val frontEdgeZ = d * 0.5f + verandaD + 0.16f
        b.addBox(0f, plinthH * 0.35f, frontEdgeZ + 0.18f, w * 0.34f, plinthH * 0.70f, 0.34f, stoneMain)
        b.addBox(0f, plinthH * 0.17f, frontEdgeZ + 0.44f, w * 0.38f, plinthH * 0.34f, 0.24f, stoneDark)

        // 2. Main house mud-plaster walls + warm lower dado band
        b.addBox(0f, plinthH + h * 0.5f, 0f, w, h, d, wallColorHex)
        b.addBox(0f, plinthH + h * 0.085f, 0f, w + 0.03f, h * 0.17f, d + 0.03f, dadoOchre)

        // 3. Front & back triangular gable fills under pitched roof
        val roofPeak = h * 0.46f
        val wallTopY = plinthH + h
        b.addGableWall(0f, wallTopY, d * 0.5f - 0.01f, w, roofPeak, wallColorHex, facingFront = true)
        b.addGableWall(0f, wallTopY, -d * 0.5f + 0.01f, w, roofPeak, wallColorHex, facingFront = false)

        // 4. Pitched terracotta roof with generous eaves overhang, ridge cap & subtle tile ribs
        val halfSpan = w * 0.59f
        val slopeW = sqrt(halfSpan * halfSpan + roofPeak * roofPeak)
        val slopeAngle = (kotlin.math.atan2(roofPeak, halfSpan) * 180.0 / PI).toFloat()
        val roofLen = d + 0.64f
        val roofCenterY = wallTopY + roofPeak * 0.46f
        b.addBox(-w * 0.285f, roofCenterY, 0f, slopeW, 0.16f, roofLen, roofColorHex, rotZDeg = slopeAngle)
        b.addBox(w * 0.285f, roofCenterY, 0f, slopeW, 0.16f, roofLen, roofColorHex, rotZDeg = -slopeAngle)
        // Eaves fascia trim boards
        b.addBox(-w * 0.57f, wallTopY - 0.02f, 0f, 0.07f, 0.14f, roofLen + 0.02f, eaveHex)
        b.addBox(w * 0.57f, wallTopY - 0.02f, 0f, 0.07f, 0.14f, roofLen + 0.02f, eaveHex)
        // Top terracotta ridge beam cap
        b.addBox(0f, wallTopY + roofPeak * 0.96f, 0f, 0.28f, 0.22f, roofLen + 0.08f, ridgeHex)
        // Subtle roof terracotta rib strips for architectural texture
        for (ri in -1..1) {
            val rz = ri * (roofLen * 0.30f)
            b.addBox(-w * 0.285f, roofCenterY + 0.07f, rz, slopeW * 0.96f, 0.05f, 0.09f, ridgeHex, rotZDeg = slopeAngle)
            b.addBox(w * 0.285f, roofCenterY + 0.07f, rz, slopeW * 0.96f, 0.05f, 0.09f, ridgeHex, rotZDeg = -slopeAngle)
        }

        // 5. Front veranda overhang awning + 2 wooden support pillars with plinth blocks
        val verandaZ = d * 0.5f + verandaD * 0.92f
        val pillarH = h * 0.78f
        val pillarX = w * 0.44f
        for (s in listOf(-1f, 1f)) {
            b.addBox(s * pillarX, plinthH + 0.08f, verandaZ, 0.20f, 0.16f, 0.20f, stoneDark)
            b.addBox(s * pillarX, plinthH + pillarH * 0.5f, verandaZ, 0.12f, pillarH, 0.12f, timberMid)
            b.addBox(s * pillarX, plinthH + pillarH - 0.05f, verandaZ, 0.22f, 0.10f, 0.18f, timberDark)
        }
        // Veranda horizontal lintel beam + sloped terracotta awning roof
        val verandaTopY = plinthH + pillarH
        b.addBox(0f, verandaTopY + 0.04f, verandaZ, w + 0.22f, 0.12f, 0.14f, timberDark)
        val awningDepth = verandaD + 0.38f
        b.addBox(
            0f,
            verandaTopY + 0.16f,
            d * 0.5f + verandaD * 0.52f,
            w + 0.52f,
            0.12f,
            awningDepth,
            darken(roofColorHex, 0.92f),
            rotXDeg = 14f
        )

        // 6. Recessed paneled wooden door with 3D timber frame & brass handle
        val doorW = w * 0.24f
        val doorH = h * 0.64f
        val doorZ = d * 0.5f
        val doorCenterY = plinthH + doorH * 0.5f
        val frameT = 0.075f
        b.addBox(0f, doorCenterY, doorZ + 0.015f, doorW, doorH, 0.04f, interiorDark)
        b.addBox(0f, doorCenterY, doorZ + 0.032f, doorW - 0.06f, doorH - 0.05f, 0.04f, timberMid)
        // Raised door jambs & lintel
        b.addBox(-doorW * 0.5f - frameT * 0.4f, doorCenterY, doorZ + 0.05f, frameT, doorH + frameT, 0.10f, timberDark)
        b.addBox(doorW * 0.5f + frameT * 0.4f, doorCenterY, doorZ + 0.05f, frameT, doorH + frameT, 0.10f, timberDark)
        b.addBox(0f, plinthH + doorH + frameT * 0.45f, doorZ + 0.055f, doorW + frameT * 2.4f, frameT * 1.15f, 0.12f, timberDark)
        // Brass doorknob
        b.addBox(doorW * 0.30f, plinthH + doorH * 0.46f, doorZ + 0.068f, 0.05f, 0.05f, 0.04f, 0xFFD97706)

        // 7. Front 3D wooden framed windows with mullions & angled open shutters (no flat blue slabs)
        val winW = w * 0.17f
        val winH = h * 0.25f
        val winY = plinthH + h * 0.50f
        val fThick = 0.055f
        for (s in listOf(-1f, 1f)) {
            val wx = s * w * 0.30f
            // Shaded warm-dark room opening
            b.addBox(wx, winY, doorZ + 0.018f, winW, winH, 0.04f, interiorDark)
            // 3D wooden frame (top lintel, bottom protruding sill, left & right jambs)
            b.addBox(wx, winY + winH * 0.5f + fThick * 0.4f, doorZ + 0.055f, winW + fThick * 2.2f, fThick, 0.11f, timberDark)
            b.addBox(wx, winY - winH * 0.5f - fThick * 0.45f, doorZ + 0.075f, winW + fThick * 2.8f, fThick * 1.1f, 0.15f, timberDark)
            b.addBox(wx - winW * 0.5f - fThick * 0.4f, winY, doorZ + 0.05f, fThick, winH, 0.10f, timberDark)
            b.addBox(wx + winW * 0.5f + fThick * 0.4f, winY, doorZ + 0.05f, fThick, winH, 0.10f, timberDark)
            // Cross wooden mullions
            b.addBox(wx, winY, doorZ + 0.042f, 0.032f, winH, 0.036f, timberMid)
            b.addBox(wx, winY, doorZ + 0.042f, winW, 0.032f, 0.036f, timberMid)
            // Open hinged wooden shutters angled outward
            val shW = winW * 0.48f
            b.addBox(wx - winW * 0.5f - shW * 0.42f, winY, doorZ + 0.10f, shW, winH * 0.96f, 0.04f, timberMid, rotYDeg = 42f)
            b.addBox(wx + winW * 0.5f + shW * 0.42f, winY, doorZ + 0.10f, shW, winH * 0.96f, 0.04f, timberMid, rotYDeg = -42f)
        }

        // 8. Left & right side framed wooden windows for 360-degree camera appeal
        val sideWinW = d * 0.18f
        val sideWinH = h * 0.24f
        for (s in listOf(-1f, 1f)) {
            val sx = s * (w * 0.5f)
            b.addBox(sx + s * 0.016f, winY, 0f, 0.04f, sideWinH, sideWinW, interiorDark)
            b.addBox(sx + s * 0.055f, winY + sideWinH * 0.5f + fThick * 0.4f, 0f, 0.11f, fThick, sideWinW + fThick * 2.2f, timberDark)
            b.addBox(sx + s * 0.07f, winY - sideWinH * 0.5f - fThick * 0.45f, 0f, 0.14f, fThick * 1.1f, sideWinW + fThick * 2.6f, timberDark)
            b.addBox(sx + s * 0.045f, winY, 0f, 0.04f, sideWinH, 0.036f, timberMid)
        }

        return wrapNode(name, VertexAoBaker.bakeCreviceAo(b.build(), strength = 0.34f), position, roughness = 0.86f, metallic = 0.0f)
    }

    fun createWater(
        name: String = "Pond",
        width: Float = 8.0f,
        depth: Float = 8.0f,
        position: Vec3 = Vec3(0f, 0.05f, 0f),
        colorHex: Long = 0xFF0EA5E9
    ): SceneNode {
        val w = width.coerceIn(1f, 80f)
        val d = depth.coerceIn(1f, 80f)
        val res = 14
        val grid = res + 1
        val vCount = grid * grid
        val verts = FloatArray(vCount * 3)
        val uvs = FloatArray(vCount * 2)
        val cols = FloatArray(vCount * 3)
        val r = red(colorHex); val g = green(colorHex); val b = blue(colorHex)

        for (rz in 0..res) {
            val vz = rz.toFloat() / res.toFloat()
            val z = (vz - 0.5f) * d
            for (rx in 0..res) {
                val vx = rx.toFloat() / res.toFloat()
                val x = (vx - 0.5f) * w
                val ripple = (sin(x * 1.7f) * cos(z * 1.5f)) * 0.04f
                val i = rz * grid + rx
                verts[i * 3] = x; verts[i * 3 + 1] = ripple; verts[i * 3 + 2] = z
                uvs[i * 2] = vx * 2f; uvs[i * 2 + 1] = vz * 2f
                val edge = max(abs(vx - 0.5f), abs(vz - 0.5f)) * 2f
                val tint = (0.78f + 0.28f * edge).coerceIn(0.6f, 1.12f)
                cols[i * 3] = (r * tint).coerceIn(0f, 1f)
                cols[i * 3 + 1] = (g * tint).coerceIn(0f, 1f)
                cols[i * 3 + 2] = (b * (tint + 0.05f)).coerceIn(0f, 1f)
            }
        }
        val idx = IntArray(res * res * 6)
        var p = 0
        for (rz in 0 until res) {
            for (rx in 0 until res) {
                val a = rz * grid + rx
                val bIdx = a + 1
                val c = a + grid
                val dIdx = c + 1
                idx[p++] = a; idx[p++] = c; idx[p++] = bIdx
                idx[p++] = bIdx; idx[p++] = c; idx[p++] = dIdx
            }
        }
        val norms = MeshModifiersEngine.computeSmoothNormals(verts, idx)
        val mesh = MeshData(verts, norms, uvs, idx, colors = cols, useVertexColors = true)
        return wrapNode(name, mesh, position, roughness = 0.14f, metallic = 0.22f)
    }

    fun createFence(
        name: String = "Fence",
        length: Float = 6.0f,
        height: Float = 1.1f,
        posts: Int = 6,
        position: Vec3 = Vec3.ZERO,
        colorHex: Long = 0xFF8B5A2B
    ): SceneNode {
        val len = length.coerceIn(1f, 40f)
        val h = height.coerceIn(0.4f, 5f)
        val count = posts.coerceIn(2, 24)
        val b = PolyBuilder()
        val railCol = darken(colorHex, 0.9f)
        for (i in 0 until count) {
            val t = i.toFloat() / (count - 1).toFloat()
            val px = (t - 0.5f) * len
            b.addBox(px, h * 0.5f, 0f, 0.12f, h, 0.12f, colorHex)
            b.addCone(px, h + 0.08f, 0f, 0.09f, 0.16f, 6, colorHex)
        }
        b.addBox(0f, h * 0.35f, 0.05f, len + 0.1f, 0.09f, 0.06f, railCol)
        b.addBox(0f, h * 0.75f, 0.05f, len + 0.1f, 0.09f, 0.06f, railCol)
        return wrapNode(name, b.build(), position, roughness = 0.82f)
    }

    fun createRoad(
        name: String = "Village_Road",
        length: Float = 12.0f,
        width: Float = 3.2f,
        position: Vec3 = Vec3(0f, 0.02f, 0f),
        colorHex: Long = 0xFF57534E
    ): SceneNode {
        val len = length.coerceIn(2f, 80f)
        val w = width.coerceIn(1f, 20f)
        val b = PolyBuilder()
        b.addBox(0f, 0.04f, 0f, w, 0.08f, len, colorHex)
        // Earthen curbs
        b.addBox(-w * 0.54f, 0.06f, 0f, 0.25f, 0.11f, len, 0xFF92400E)
        b.addBox(w * 0.54f, 0.06f, 0f, 0.25f, 0.11f, len, 0xFF92400E)
        // Dashed center stripes
        val dashes = (len / 1.8f).toInt().coerceIn(2, 24)
        for (i in 0 until dashes) {
            val z = -len * 0.45f + (i.toFloat() / dashes.toFloat()) * len * 0.9f
            b.addBox(0f, 0.085f, z, 0.14f, 0.02f, 0.7f, 0xFFF8FAFC)
        }
        return wrapNode(name, b.build(), position, roughness = 0.88f)
    }

    fun createGear(
        name: String = "Gear",
        teeth: Int = 12,
        radius: Float = 1.0f,
        thickness: Float = 0.25f,
        position: Vec3 = Vec3(0f, 1.0f, 0f),
        colorHex: Long = 0xFF94A3B8
    ): SceneNode {
        val n = teeth.coerceIn(6, 32)
        val r = radius.coerceIn(0.25f, 10f)
        val th = thickness.coerceIn(0.06f, 3f)
        val b = PolyBuilder()
        b.addTorus(0f, 0f, 0f, r * 0.74f, th * 0.45f, 20, 8, colorHex, rotXDeg = 90f)
        b.addCylinder(0f, 0f, 0f, r * 0.28f, r * 0.28f, th * 1.25f, 12, darken(colorHex, 0.8f), rotXDeg = 90f)
        for (k in 0 until 4) {
            val a = k * 45f
            b.addBox(0f, 0f, 0f, r * 1.4f, r * 0.12f, th * 0.55f, colorHex, rotZDeg = a)
        }
        val toothW = (2f * PI.toFloat() * r / n) * 0.46f
        val toothH = r * 0.24f
        for (i in 0 until n) {
            val deg = i * (360f / n)
            val rad = deg * PI.toFloat() / 180f
            val tx = cos(rad) * (r * 0.96f)
            val ty = sin(rad) * (r * 0.96f)
            b.addBox(tx, ty, 0f, toothH, toothW, th * 0.88f, colorHex, rotZDeg = deg)
        }
        return wrapNode(name, b.build(), position, roughness = 0.35f, metallic = 0.72f)
    }

    fun createTempleTower(
        name: String = "Mandir_Shikhara",
        height: Float = 6.5f,
        width: Float = 3.2f,
        position: Vec3 = Vec3.ZERO,
        colorHex: Long = 0xFFE6A15C
    ): SceneNode {
        val h = height.coerceIn(2.5f, 25f)
        val w = width.coerceIn(1.4f, 14f)
        val b = PolyBuilder()
        val stone = darken(colorHex, 0.82f)
        val gold = 0xFFF59E0B
        // Stepped plinth (Adhisthana)
        b.addBox(0f, h * 0.04f, 0f, w * 1.28f, h * 0.08f, w * 1.28f, stone)
        b.addBox(0f, h * 0.10f, 0f, w * 1.12f, h * 0.06f, w * 1.12f, colorHex)
        // Sanctum cube + doorway + front steps
        val baseH = h * 0.26f
        b.addBox(0f, h * 0.13f + baseH * 0.5f, 0f, w * 0.88f, baseH, w * 0.88f, colorHex)
        b.addBox(0f, h * 0.13f + baseH * 0.36f, w * 0.45f, w * 0.28f, baseH * 0.72f, 0.12f, 0xFF451A03)
        // 5 Tapering Rekha-Deula Shikhara tiers
        var curY = h * 0.13f + baseH
        val tierTotalH = h * 0.46f
        val tiers = 5
        val tierH = tierTotalH / tiers
        for (t in 0 until tiers) {
            val f = 1f - (t.toFloat() / tiers.toFloat()) * 0.62f
            val tw = w * 0.82f * f
            val tierCol = if (t % 2 == 0) colorHex else darken(colorHex, 0.91f)
            b.addBox(0f, curY + tierH * 0.5f, 0f, tw, tierH * 0.92f, tw, tierCol)
            b.addBox(0f, curY + tierH * 0.95f, 0f, tw * 1.07f, tierH * 0.16f, tw * 1.07f, stone)
            curY += tierH
        }
        // Ribbed Amalaka disc + Golden Kalash pinnacle
        b.addTorus(0f, curY + h * 0.04f, 0f, w * 0.16f, h * 0.035f, 14, 7, stone)
        b.addSphere(0f, curY + h * 0.095f, 0f, w * 0.11f, h * 0.045f, w * 0.11f, 6, 10, gold)
        b.addCone(0f, curY + h * 0.155f, 0f, w * 0.055f, h * 0.09f, 8, gold)
        return wrapNode(name, VertexAoBaker.bakeCreviceAo(b.build(), strength = 0.36f), position, roughness = 0.62f, metallic = 0.15f)
    }

    fun createWell(
        name: String = "Village_Well",
        radius: Float = 1.2f,
        height: Float = 1.1f,
        position: Vec3 = Vec3.ZERO,
        colorHex: Long = 0xFF9CA3AF
    ): SceneNode {
        val r = radius.coerceIn(0.6f, 5f)
        val h = height.coerceIn(0.5f, 3f)
        val b = PolyBuilder()
        // Outer stone rim wall + lip
        b.addCylinder(0f, h * 0.5f, 0f, r, r * 1.04f, h, 14, colorHex)
        b.addTorus(0f, h, 0f, r * 0.96f, 0.12f, 14, 7, darken(colorHex, 0.86f))
        // Water disc inside
        b.addCylinder(0f, h * 0.72f, 0f, r * 0.84f, r * 0.84f, 0.06f, 12, 0xFF0EA5E9)
        // Wooden pulley A-posts + crossbar + pulley wheel + rope + bucket
        val postH = h * 1.45f
        b.addBox(-r * 0.92f, h + postH * 0.5f, 0f, 0.12f, postH, 0.12f, 0xFF78350F)
        b.addBox(r * 0.92f, h + postH * 0.5f, 0f, 0.12f, postH, 0.12f, 0xFF78350F)
        b.addCylinder(0f, h + postH * 0.92f, 0f, 0.06f, 0.06f, r * 2.0f, 8, 0xFF92400E, rotZDeg = 90f)
        b.addTorus(0f, h + postH * 0.92f, 0f, 0.18f, 0.05f, 12, 6, 0xFF475569, rotZDeg = 90f)
        b.addCylinder(0f, h + postH * 0.52f, 0f, 0.025f, 0.025f, postH * 0.75f, 6, 0xFFD6B88A)
        b.addCylinder(0f, h + 0.15f, 0f, 0.14f, 0.19f, 0.28f, 10, 0xFFB45309)
        return wrapNode(name, b.build(), position, roughness = 0.78f)
    }

    fun createCampfire(
        name: String = "Campfire",
        radius: Float = 0.8f,
        position: Vec3 = Vec3.ZERO
    ): SceneNode {
        val r = radius.coerceIn(0.35f, 4f)
        val b = PolyBuilder()
        // Stone ring
        val stones = 10
        for (i in 0 until stones) {
            val a = (i.toFloat() / stones.toFloat()) * 2f * PI.toFloat()
            b.addSphere(cos(a) * r, 0.12f, sin(a) * r, r * 0.22f, r * 0.14f, r * 0.2f, 5, 7, 0xFF78716C)
        }
        // Criss-crossed firewood logs
        for (i in 0 until 5) {
            val deg = i * 36f
            b.addCylinder(0f, 0.18f, 0f, 0.08f * r, 0.07f * r, r * 1.45f, 7, 0xFF5C3A21, rotZDeg = 68f, rotYDeg = deg)
        }
        // Glowing ember bed + 3 layered flames
        b.addCylinder(0f, 0.08f, 0f, r * 0.65f, r * 0.55f, 0.1f, 10, 0xFFDC2626)
        b.addCone(0f, r * 0.55f, 0f, r * 0.42f, r * 1.05f, 8, 0xFFF97316)
        b.addCone(r * 0.12f, r * 0.42f, r * 0.08f, r * 0.26f, r * 0.75f, 7, 0xFFFACC15, rotZDeg = -10f)
        b.addCone(-r * 0.12f, r * 0.38f, -r * 0.08f, r * 0.22f, r * 0.65f, 7, 0xFFFEF08A, rotZDeg = 12f)
        return wrapNode(name, b.build(), position, roughness = 0.6f)
    }

    fun createBoat(
        name: String = "Desi_Boat",
        length: Float = 3.8f,
        width: Float = 1.2f,
        position: Vec3 = Vec3.ZERO,
        colorHex: Long = 0xFF92400E
    ): SceneNode {
        val len = length.coerceIn(1.5f, 16f)
        val w = width.coerceIn(0.6f, 6f)
        val b = PolyBuilder()
        val darkWood = darken(colorHex, 0.75f)
        // Tapered wooden hull segments
        val segs = 6
        val segL = len / segs
        for (i in 0 until segs) {
            val t = (i + 0.5f) / segs.toFloat()
            val taper = sin(t * PI.toFloat()).coerceAtLeast(0.28f)
            val cz = (t - 0.5f) * len
            val lift = (1f - taper) * 0.26f
            val sw = w * taper
            b.addBox(0f, 0.12f + lift, cz, sw, 0.12f, segL * 1.05f, darkWood)
            b.addBox(-sw * 0.48f, 0.36f + lift, cz, 0.08f, 0.42f, segL * 1.05f, colorHex, rotZDeg = 12f)
            b.addBox(sw * 0.48f, 0.36f + lift, cz, 0.08f, 0.42f, segL * 1.05f, colorHex, rotZDeg = -12f)
        }
        // Wooden bench seats
        b.addBox(0f, 0.42f, -len * 0.16f, w * 0.85f, 0.07f, 0.28f, 0xFFB45309)
        b.addBox(0f, 0.42f, len * 0.16f, w * 0.85f, 0.07f, 0.28f, 0xFFB45309)
        // Wooden oar resting along deck
        b.addTubeSegment(-w * 0.25f, 0.48f, -len * 0.35f, w * 0.32f, 0.56f, len * 0.35f, 0.035f, 0xFFD97706, 6)
        b.addBox(w * 0.34f, 0.56f, len * 0.38f, 0.16f, 0.04f, 0.48f, 0xFFD97706)
        return wrapNode(name, b.build(), position, roughness = 0.74f)
    }

    fun createGrassPatch(
        name: String = "Grass_Patch",
        radius: Float = 2.5f,
        blades: Int = 24,
        position: Vec3 = Vec3.ZERO,
        colorHex: Long = 0xFF22C55E
    ): SceneNode {
        val r = radius.coerceIn(0.4f, 16f)
        val count = blades.coerceIn(6, 64)
        val b = PolyBuilder()

        // 3 natural foliage green shades (olive shadow, fresh meadow, warm sunlit tip)
        val deepOlive = darken(colorHex, 0.66f)
        val midMeadow = darken(colorHex, 0.88f)
        val sunlitGreen = lighten(colorHex, 1.08f)
        val palette = longArrayOf(deepOlive, midMeadow, sunlitGreen)

        // Ground-flush (Y = 0) clusters of thin curved tapered blades — ZERO raised disc, ZERO spiky cones
        val tuftCount = (count / 2).coerceIn(4, 24)
        for (t in 0 until tuftCount) {
            val spiralAngle = t * 2.39996f
            val radialDist = sqrt((t + 0.45f) / tuftCount.toFloat()) * r * 0.88f
            val tx = cos(spiralAngle) * radialDist
            val tz = sin(spiralAngle) * radialDist
            val bladesInTuft = 3 + (t % 2) // 3–4 curved blades radiating naturally from each tuft

            for (k in 0 until bladesInTuft) {
                val seed = t * 31 + k * 17
                val yaw = (k.toFloat() / bladesInTuft.toFloat()) * 2f * PI.toFloat() + ((seed % 11) - 5) * 0.11f
                val jitterR = 0.02f + ((seed * 7) % 10) * 0.008f
                val bx = tx + cos(yaw) * jitterR
                val bz = tz + sin(yaw) * jitterR
                val bladeH = (0.14f + ((seed * 13) % 14) * 0.0185f).coerceIn(0.14f, 0.40f)
                val halfW = (0.016f + ((seed * 5) % 6) * 0.0022f)
                val bend = bladeH * (0.28f + ((seed * 19) % 10) * 0.032f)
                val col = palette[(t + k) % palette.size]
                b.addCurvedGrassBlade(
                    bx = bx,
                    bz = bz,
                    height = bladeH,
                    baseHalfWidth = halfW,
                    yawRad = yaw,
                    bendDist = bend,
                    colorHex = col
                )
            }
        }
        return wrapNode(
            name = name,
            mesh = b.build(),
            position = position,
            roughness = 0.88f,
            metallic = 0.0f,
            cullMode = CullMode.NONE
        )
    }

    fun createLampPost(
        name: String = "Lamp_Post",
        height: Float = 4.2f,
        position: Vec3 = Vec3.ZERO,
        addLight: Boolean = true,
        colorHex: Long = 0xFF334155
    ): GeneratedStoryResult {
        val h = height.coerceIn(1.5f, 12f)
        val b = PolyBuilder()
        // Pedestal + fluted pole + decorative collar
        b.addCylinder(0f, 0.25f, 0f, 0.26f, 0.16f, 0.5f, 10, colorHex)
        b.addCylinder(0f, h * 0.5f, 0f, 0.09f, 0.065f, h, 10, colorHex)
        b.addTorus(0f, h * 0.78f, 0f, 0.12f, 0.035f, 10, 6, 0xFFD4AF37)
        // Curved bracket arm + lantern cap + warm glowing glass
        val armOut = 0.65f
        b.addBox(armOut * 0.5f, h - 0.1f, 0f, armOut, 0.08f, 0.08f, colorHex)
        b.addCone(armOut, h - 0.08f, 0f, 0.26f, 0.2f, 8, colorHex)
        b.addCylinder(armOut, h - 0.3f, 0f, 0.15f, 0.19f, 0.34f, 8, 0xFFFEF08A)
        b.addCylinder(armOut, h - 0.49f, 0f, 0.12f, 0.15f, 0.06f, 8, colorHex)

        val primary = wrapNode(name, b.build(), position, roughness = 0.4f, metallic = 0.55f)
        val extras = if (addLight) {
            listOf(
                SceneNode(
                    name = "${name}_Light",
                    nodeType = NodeType.LIGHT,
                    primitiveKind = PrimitiveKind.CUSTOM,
                    parentId = primary.id,
                    transform = Transform3D(position = Vec3(armOut, h - 0.35f, 0f)),
                    light = LightData(
                        lightType = LightType.POINT,
                        color = 0xFFFFE4A3,
                        intensity = 1.65f,
                        range = 14f
                    )
                )
            )
        } else {
            emptyList()
        }
        return GeneratedStoryResult(primary, extras)
    }

    fun createCharpai(
        name: String = "Charpai",
        length: Float = 1.9f,
        width: Float = 0.95f,
        position: Vec3 = Vec3.ZERO,
        colorHex: Long = 0xFFA16207
    ): SceneNode {
        val len = length.coerceIn(1.0f, 4f)
        val w = width.coerceIn(0.5f, 2.5f)
        val h = 0.48f
        val b = PolyBuilder()
        // 4 turned wooden legs
        for (sx in listOf(-1f, 1f)) {
            for (sz in listOf(-1f, 1f)) {
                b.addCylinder(sx * (w * 0.46f), h * 0.5f, sz * (len * 0.46f), 0.045f, 0.055f, h, 8, colorHex)
            }
        }
        // Wooden frame rails
        b.addBox(-w * 0.46f, h, 0f, 0.08f, 0.09f, len, colorHex)
        b.addBox(w * 0.46f, h, 0f, 0.08f, 0.09f, len, colorHex)
        b.addBox(0f, h, -len * 0.46f, w, 0.09f, 0.08f, colorHex)
        b.addBox(0f, h, len * 0.46f, w, 0.09f, 0.08f, colorHex)
        // Woven jute rope mat
        b.addBox(0f, h + 0.01f, 0f, w * 0.86f, 0.05f, len * 0.86f, 0xFFD6B88A)
        // Decorative woven cross-bands
        for (k in -2..2) {
            b.addBox(0f, h + 0.04f, k * (len * 0.16f), w * 0.84f, 0.015f, 0.06f, 0xFFDC2626)
        }
        return wrapNode(name, b.build(), position, roughness = 0.85f)
    }

    fun createSignboard(
        name: String = "Signboard",
        width: Float = 1.6f,
        height: Float = 1.8f,
        position: Vec3 = Vec3.ZERO,
        colorHex: Long = 0xFFB45309
    ): SceneNode {
        val w = width.coerceIn(0.6f, 8f)
        val h = height.coerceIn(0.8f, 6f)
        val b = PolyBuilder()
        val postCol = darken(colorHex, 0.75f)
        b.addBox(-w * 0.38f, h * 0.5f, 0f, 0.11f, h, 0.11f, postCol)
        b.addBox(w * 0.38f, h * 0.5f, 0f, 0.11f, h, 0.11f, postCol)
        // Sign panel + inner light face + mini rain roof
        b.addBox(0f, h * 0.72f, 0f, w, h * 0.42f, 0.1f, colorHex)
        b.addBox(0f, h * 0.72f, 0.055f, w * 0.88f, h * 0.34f, 0.02f, 0xFFFEF3C7)
        b.addBox(0f, h * 0.96f, 0f, w * 1.12f, 0.08f, 0.34f, postCol, rotXDeg = 12f)
        return wrapNode(name, b.build(), position, roughness = 0.76f)
    }

    fun createHandpump(
        name: String = "Handpump",
        height: Float = 1.35f,
        position: Vec3 = Vec3.ZERO,
        colorHex: Long = 0xFF1D4ED8
    ): SceneNode {
        val h = height.coerceIn(0.7f, 3f)
        val b = PolyBuilder()
        // Concrete splash pad
        b.addCylinder(0f, 0.05f, 0f, 0.65f, 0.62f, 0.1f, 12, 0xFF9CA3AF)
        // Main cast-iron pump column & bulge cylinder
        b.addCylinder(0f, h * 0.35f, 0f, 0.12f, 0.11f, h * 0.65f, 10, colorHex)
        b.addCylinder(0f, h * 0.72f, 0f, 0.15f, 0.14f, h * 0.28f, 10, colorHex)
        b.addSphere(0f, h * 0.88f, 0f, 0.15f, 0.12f, 0.15f, 6, 10, darken(colorHex, 0.82f))
        // Front water spout nozzle
        b.addCylinder(0f, h * 0.62f, 0.22f, 0.055f, 0.045f, 0.32f, 8, darken(colorHex, 0.85f), rotXDeg = 72f)
        // Rear handle bar + counterweight knob
        b.addTubeSegment(0f, h * 0.86f, -0.05f, 0f, h * 0.56f, -0.78f, 0.035f, 0xFF1E293B, 6)
        b.addSphere(0f, h * 0.54f, -0.82f, 0.06f, 0.06f, 0.06f, 5, 8, 0xFFEF4444)
        return wrapNode(name, b.build(), position, roughness = 0.42f, metallic = 0.55f)
    }

    fun createHaystack(
        name: String = "Haystack",
        radius: Float = 1.4f,
        height: Float = 1.8f,
        position: Vec3 = Vec3.ZERO,
        colorHex: Long = 0xFFEAB308
    ): SceneNode {
        val r = radius.coerceIn(0.5f, 6f)
        val h = height.coerceIn(0.6f, 6f)
        val b = PolyBuilder()
        b.addCylinder(0f, h * 0.22f, 0f, r * 0.96f, r * 1.02f, h * 0.44f, 12, darken(colorHex, 0.88f))
        b.addCone(0f, h * 0.68f, 0f, r * 1.05f, h * 0.62f, 12, colorHex)
        b.addCone(0f, h * 0.92f, 0f, r * 0.55f, h * 0.36f, 10, lighten(colorHex, 1.08f))
        // Wooden center stake tip
        b.addCylinder(0f, h * 1.06f, 0f, 0.05f, 0.04f, 0.36f, 6, 0xFF78350F)
        return wrapNode(name, b.build(), position, roughness = 0.92f)
    }

    fun createTeaStall(
        name: String = "Chai_Stall",
        width: Float = 2.8f,
        depth: Float = 1.8f,
        height: Float = 2.5f,
        position: Vec3 = Vec3.ZERO,
        colorHex: Long = 0xFFD97706
    ): SceneNode {
        val w = width.coerceIn(1.4f, 8f)
        val d = depth.coerceIn(1.0f, 5f)
        val h = height.coerceIn(1.8f, 5f)
        val b = PolyBuilder()
        // 4 Bamboo corner posts
        for (sx in listOf(-1f, 1f)) {
            for (sz in listOf(-1f, 1f)) {
                b.addCylinder(sx * (w * 0.46f), h * 0.5f, sz * (d * 0.44f), 0.055f, 0.055f, h, 8, 0xFF78350F)
            }
        }
        // Wooden front serving counter
        b.addBox(0f, 0.48f, d * 0.34f, w * 0.94f, 0.96f, 0.58f, 0xFF92400E)
        b.addBox(0f, 0.98f, d * 0.34f, w * 1.0f, 0.08f, 0.68f, 0xFFCBD5E1)
        // Slanted corrugated canopy roof + bright signboard banner
        b.addBox(0f, h + 0.06f, 0f, w * 1.15f, 0.1f, d * 1.25f, colorHex, rotXDeg = -8f)
        b.addBox(0f, h - 0.14f, d * 0.48f, w * 0.92f, 0.32f, 0.06f, 0xFFDC2626)
        // Brass Chai Kettle & glasses on counter
        b.addCylinder(-w * 0.2f, 1.16f, d * 0.34f, 0.14f, 0.11f, 0.24f, 10, 0xFFF59E0B)
        b.addCylinder(w * 0.15f, 1.08f, d * 0.38f, 0.045f, 0.055f, 0.12f, 8, 0xFFE0F2FE)
        b.addCylinder(w * 0.28f, 1.08f, d * 0.38f, 0.045f, 0.055f, 0.12f, 8, 0xFFE0F2FE)
        return wrapNode(name, b.build(), position, roughness = 0.72f)
    }

    fun createTempleBell(
        name: String = "Temple_Bell",
        scale: Float = 1.0f,
        position: Vec3 = Vec3(0f, 2.6f, 0f),
        colorHex: Long = 0xFFF59E0B
    ): SceneNode {
        val b = PolyBuilder()
        // Suspension chain + crown loop
        b.addCylinder(0f, 0.92f, 0f, 0.03f, 0.03f, 0.55f, 8, darken(colorHex, 0.78f))
        b.addTorus(0f, 0.62f, 0f, 0.1f, 0.03f, 10, 6, colorHex, rotXDeg = 90f)
        // Flared bell body (3 stacked frustums + lip ring)
        b.addSphere(0f, 0.48f, 0f, 0.19f, 0.14f, 0.19f, 6, 12, colorHex)
        b.addCylinder(0f, 0.3f, 0f, 0.28f, 0.18f, 0.3f, 14, colorHex)
        b.addCylinder(0f, 0.08f, 0f, 0.42f, 0.28f, 0.18f, 14, colorHex, capBottom = false)
        b.addTorus(0f, 0.0f, 0f, 0.42f, 0.045f, 14, 7, lighten(colorHex, 1.08f))
        // Clapper ball
        b.addCylinder(0f, 0.12f, 0f, 0.025f, 0.025f, 0.38f, 6, darken(colorHex, 0.7f))
        b.addSphere(0f, -0.08f, 0f, 0.085f, 0.085f, 0.085f, 6, 8, darken(colorHex, 0.75f))
        return wrapNode(name, b.build(), position, scale = scale, roughness = 0.24f, metallic = 0.85f)
    }

    fun createChulha(
        name: String = "Mitti_Chulha",
        scale: Float = 1.0f,
        position: Vec3 = Vec3.ZERO,
        colorHex: Long = 0xFFA8A29E
    ): SceneNode {
        val b = PolyBuilder()
        // Clay base slab + U-shaped stove walls
        b.addBox(0f, 0.06f, 0f, 1.0f, 0.12f, 0.9f, colorHex)
        b.addBox(-0.32f, 0.28f, 0f, 0.18f, 0.38f, 0.72f, colorHex)
        b.addBox(0.32f, 0.28f, 0f, 0.18f, 0.38f, 0.72f, colorHex)
        b.addBox(0f, 0.28f, -0.28f, 0.72f, 0.38f, 0.18f, colorHex)
        // Glowing logs inside hearth
        b.addCylinder(0f, 0.16f, 0.12f, 0.05f, 0.05f, 0.56f, 6, 0xFF5C3A21, rotXDeg = 90f)
        b.addCone(0f, 0.28f, 0.02f, 0.14f, 0.24f, 7, 0xFFF97316)
        // Terracotta Handi cooking pot sitting on top
        b.addSphere(0f, 0.62f, -0.02f, 0.28f, 0.22f, 0.28f, 7, 12, 0xFFB45309)
        b.addTorus(0f, 0.82f, -0.02f, 0.16f, 0.035f, 12, 6, 0xFF92400E)
        return wrapNode(name, b.build(), position, scale = scale, roughness = 0.88f)
    }

    fun createSchoolDesk(
        name: String = "School_Desk",
        width: Float = 1.4f,
        position: Vec3 = Vec3.ZERO,
        colorHex: Long = 0xFF92400E
    ): SceneNode {
        val w = width.coerceIn(0.8f, 3.5f)
        val b = PolyBuilder()
        val frameCol = 0xFF334155
        // Desk side legs & base skids
        for (s in listOf(-1f, 1f)) {
            val lx = s * (w * 0.44f)
            b.addBox(lx, 0.04f, 0.12f, 0.06f, 0.06f, 1.05f, frameCol)
            b.addBox(lx, 0.42f, -0.24f, 0.06f, 0.76f, 0.06f, frameCol)
            b.addBox(lx, 0.26f, 0.46f, 0.06f, 0.46f, 0.06f, frameCol)
        }
        // Slanted desk top + book shelf
        b.addBox(0f, 0.8f, -0.24f, w, 0.05f, 0.5f, colorHex, rotXDeg = 8f)
        b.addBox(0f, 0.64f, -0.24f, w * 0.9f, 0.04f, 0.4f, darken(colorHex, 0.86f))
        // Attached bench seat + backrest
        b.addBox(0f, 0.48f, 0.46f, w, 0.05f, 0.34f, colorHex)
        b.addBox(0f, 0.76f, 0.62f, w, 0.22f, 0.05f, colorHex)
        return wrapNode(name, b.build(), position, roughness = 0.74f)
    }

    // =========================================================================
    // B. VEHICLES & ANIMALS PACK (9)
    // =========================================================================

    fun createBullockCart(
        name: String = "Bullock_Cart",
        position: Vec3 = Vec3.ZERO,
        scale: Float = 1.0f,
        colorHex: Long = 0xFF92400E
    ): SceneNode {
        val b = PolyBuilder()
        val dark = darken(colorHex, 0.78f)
        // Two large spoked wooden wheels + axle
        b.addWheel(-0.98f, 0.72f, 0f, 0.72f, 0.12f, 8, 0xFF451A03, colorHex)
        b.addWheel(0.98f, 0.72f, 0f, 0.72f, 0.12f, 8, 0xFF451A03, colorHex)
        b.addCylinder(0f, 0.72f, 0f, 0.07f, 0.07f, 2.15f, 8, dark, rotZDeg = 90f)
        // Cargo bed & side railings
        b.addBox(0f, 0.86f, -0.05f, 1.55f, 0.12f, 2.4f, colorHex)
        b.addBox(-0.74f, 1.14f, -0.05f, 0.08f, 0.46f, 2.3f, dark)
        b.addBox(0.74f, 1.14f, -0.05f, 0.08f, 0.46f, 2.3f, dark)
        // Arched woven bamboo canopy
        for (k in 0 until 7) {
            val a = (k.toFloat() / 6f) * PI.toFloat()
            val cx = cos(a) * 0.78f
            val cy = 1.38f + sin(a) * 0.68f
            val rotZ = (a - PI.toFloat() * 0.5f) * 180f / PI.toFloat()
            b.addBox(cx, cy, -0.2f, 0.44f, 0.07f, 1.95f, 0xFFD6B88A, rotZDeg = rotZ)
        }
        // Front pulling shafts + yoke bar
        b.addTubeSegment(-0.45f, 0.86f, 1.1f, -0.18f, 0.92f, 2.6f, 0.055f, dark, 6)
        b.addTubeSegment(0.45f, 0.86f, 1.1f, 0.18f, 0.92f, 2.6f, 0.055f, dark, 6)
        b.addCylinder(0f, 0.95f, 2.55f, 0.06f, 0.06f, 1.55f, 8, colorHex, rotZDeg = 90f)
        return wrapNode(name, VertexAoBaker.bakeCreviceAo(b.build(), strength = 0.34f), position, scale = scale, roughness = 0.82f)
    }

    fun createAutoRickshaw(
        name: String = "Auto_Rickshaw",
        position: Vec3 = Vec3.ZERO,
        scale: Float = 1.0f,
        colorHex: Long = 0xFF16A34A
    ): SceneNode {
        val b = PolyBuilder()
        val yellow = 0xFFFACC15
        val canopy = 0xFF1E293B
        // 3 Wheels (1 front + 2 rear)
        b.addWheel(0f, 0.28f, 1.15f, 0.28f, 0.14f, 6, 0xFF111827, 0xFFCBD5E1)
        b.addWheel(-0.66f, 0.28f, -0.82f, 0.28f, 0.14f, 6, 0xFF111827, 0xFFCBD5E1)
        b.addWheel(0.66f, 0.28f, -0.82f, 0.28f, 0.14f, 6, 0xFF111827, 0xFFCBD5E1)
        // Lower green chassis + nose cowl + yellow mid-stripe
        b.addBox(0f, 0.56f, -0.1f, 1.32f, 0.46f, 2.2f, colorHex)
        b.addBox(0f, 0.72f, 1.08f, 0.92f, 0.62f, 0.48f, colorHex)
        b.addBox(0f, 0.86f, -0.1f, 1.35f, 0.16f, 2.15f, yellow)
        // Front headlight + windshield
        b.addCylinder(0f, 0.72f, 1.33f, 0.13f, 0.13f, 0.08f, 10, 0xFFFEF08A, rotXDeg = 90f)
        b.addBox(0f, 1.24f, 0.96f, 0.98f, 0.46f, 0.06f, 0xFF93C5FD, rotXDeg = -14f)
        // Canopy pillars + soft top roof
        for (sx in listOf(-0.6f, 0.6f)) {
            b.addBox(sx, 1.28f, -1.05f, 0.07f, 0.82f, 0.07f, canopy)
            b.addBox(sx, 1.28f, 0.15f, 0.07f, 0.82f, 0.07f, canopy)
        }
        b.addBox(0f, 1.66f, -0.05f, 1.34f, 0.18f, 2.25f, yellow)
        b.addBox(0f, 1.18f, -1.12f, 1.26f, 0.68f, 0.12f, colorHex)
        // Driver seat & passenger bench
        b.addBox(0f, 0.86f, 0.35f, 0.46f, 0.18f, 0.38f, canopy)
        b.addBox(0f, 0.92f, -0.68f, 1.16f, 0.24f, 0.48f, canopy)
        return wrapNode(name, b.build(), position, scale = scale, roughness = 0.45f, metallic = 0.25f)
    }

    fun createTractor(
        name: String = "Village_Tractor",
        position: Vec3 = Vec3.ZERO,
        scale: Float = 1.0f,
        colorHex: Long = 0xFFDC2626
    ): SceneNode {
        val b = PolyBuilder()
        val rim = 0xFFFACC15
        val dark = 0xFF1F2937
        // Big rear wheels & smaller front wheels
        b.addWheel(-0.92f, 0.72f, -0.78f, 0.72f, 0.32f, 6, 0xFF111827, rim)
        b.addWheel(0.92f, 0.72f, -0.78f, 0.72f, 0.32f, 6, 0xFF111827, rim)
        b.addWheel(-0.78f, 0.38f, 1.15f, 0.38f, 0.18f, 5, 0xFF111827, rim)
        b.addWheel(0.78f, 0.38f, 1.15f, 0.38f, 0.18f, 5, 0xFF111827, rim)
        // Heavy engine chassis + red hood
        b.addBox(0f, 0.72f, 0.2f, 0.72f, 0.45f, 2.35f, dark)
        b.addBox(0f, 1.12f, 0.52f, 0.76f, 0.56f, 1.55f, colorHex)
        // Rear mudguards
        b.addBox(-0.88f, 1.32f, -0.78f, 0.44f, 0.12f, 1.05f, colorHex)
        b.addBox(0.88f, 1.32f, -0.78f, 0.44f, 0.12f, 1.05f, colorHex)
        // Vertical exhaust pipe + headlights
        b.addCylinder(0.42f, 1.65f, 0.85f, 0.05f, 0.05f, 0.85f, 8, dark)
        b.addSphere(-0.24f, 1.14f, 1.32f, 0.09f, 0.09f, 0.07f, 5, 8, 0xFFFEF08A)
        b.addSphere(0.24f, 1.14f, 1.32f, 0.09f, 0.09f, 0.07f, 5, 8, 0xFFFEF08A)
        // Steering column + wheel + driver seat
        b.addTubeSegment(0f, 1.1f, -0.18f, 0f, 1.58f, -0.42f, 0.04f, dark, 6)
        b.addTorus(0f, 1.6f, -0.44f, 0.2f, 0.035f, 12, 6, dark, rotXDeg = 35f)
        b.addBox(0f, 1.32f, -0.82f, 0.46f, 0.16f, 0.42f, dark)
        b.addBox(0f, 1.52f, -1.0f, 0.46f, 0.34f, 0.1f, dark)
        return wrapNode(name, b.build(), position, scale = scale, roughness = 0.42f, metallic = 0.35f)
    }

    fun createBicycle(
        name: String = "Desi_Bicycle",
        position: Vec3 = Vec3.ZERO,
        scale: Float = 1.0f,
        colorHex: Long = 0xFF1E293B
    ): SceneNode {
        val b = PolyBuilder()
        val chrome = 0xFFCBD5E1
        // Front & rear spoked wheels
        b.addWheel(0f, 0.38f, 0.62f, 0.38f, 0.06f, 8, 0xFF111827, chrome)
        b.addWheel(0f, 0.38f, -0.62f, 0.38f, 0.06f, 8, 0xFF111827, chrome)
        // Diamond tubular frame
        b.addTubeSegment(0f, 0.38f, -0.62f, 0f, 0.36f, -0.05f, 0.025f, colorHex, 6)
        b.addTubeSegment(0f, 0.38f, -0.62f, 0f, 0.84f, -0.18f, 0.025f, colorHex, 6)
        b.addTubeSegment(0f, 0.36f, -0.05f, 0f, 0.84f, -0.18f, 0.028f, colorHex, 6)
        b.addTubeSegment(0f, 0.36f, -0.05f, 0f, 0.82f, 0.46f, 0.028f, colorHex, 6)
        b.addTubeSegment(0f, 0.84f, -0.18f, 0f, 0.84f, 0.46f, 0.028f, colorHex, 6)
        // Front fork & handlebars
        b.addTubeSegment(0f, 0.38f, 0.62f, 0f, 0.98f, 0.44f, 0.026f, colorHex, 6)
        b.addTubeSegment(-0.28f, 0.98f, 0.42f, 0.28f, 0.98f, 0.42f, 0.024f, chrome, 6)
        // Saddle + rear carrier rack
        b.addBox(0f, 0.92f, -0.2f, 0.16f, 0.07f, 0.26f, 0xFF78350F)
        b.addBox(0f, 0.8f, -0.64f, 0.2f, 0.04f, 0.42f, chrome)
        return wrapNode(name, b.build(), position, scale = scale, roughness = 0.35f, metallic = 0.6f)
    }

    fun createJeep(
        name: String = "Village_Jeep",
        position: Vec3 = Vec3.ZERO,
        scale: Float = 1.0f,
        colorHex: Long = 0xFF3F6212
    ): SceneNode {
        val b = PolyBuilder()
        val dark = 0xFF1F2937
        // 4 Chunky wheels
        for (sx in listOf(-0.88f, 0.88f)) {
            for (sz in listOf(-1.05f, 1.05f)) {
                b.addWheel(sx, 0.42f, sz, 0.42f, 0.24f, 6, 0xFF111827, 0xFF94A3B8)
            }
        }
        // Main body tub + front engine hood + bumper + grille headlights
        b.addBox(0f, 0.78f, -0.12f, 1.56f, 0.56f, 2.95f, colorHex)
        b.addBox(0f, 1.08f, 0.92f, 1.38f, 0.36f, 1.08f, colorHex)
        b.addBox(0f, 0.62f, 1.56f, 1.66f, 0.16f, 0.18f, dark)
        b.addSphere(-0.44f, 1.04f, 1.48f, 0.11f, 0.11f, 0.06f, 5, 8, 0xFFFEF08A)
        b.addSphere(0.44f, 1.04f, 1.48f, 0.11f, 0.11f, 0.06f, 5, 8, 0xFFFEF08A)
        // Upright windshield + roll bar + seats + rear spare wheel
        b.addBox(0f, 1.48f, 0.38f, 1.44f, 0.56f, 0.08f, 0xFF93C5FD, rotXDeg = -8f)
        b.addTubeSegment(-0.72f, 1.06f, -1.35f, -0.72f, 1.76f, -1.35f, 0.045f, dark, 6)
        b.addTubeSegment(0.72f, 1.06f, -1.35f, 0.72f, 1.76f, -1.35f, 0.045f, dark, 6)
        b.addTubeSegment(-0.72f, 1.76f, -1.35f, 0.72f, 1.76f, -1.35f, 0.045f, dark, 6)
        b.addBox(-0.36f, 1.12f, -0.15f, 0.48f, 0.42f, 0.42f, 0xFF78350F)
        b.addBox(0.36f, 1.12f, -0.15f, 0.48f, 0.42f, 0.42f, 0xFF78350F)
        b.addTorus(0f, 0.92f, -1.66f, 0.34f, 0.12f, 12, 6, 0xFF111827, rotXDeg = 90f)
        return wrapNode(name, b.build(), position, scale = scale, roughness = 0.48f, metallic = 0.25f)
    }

    fun createCow(
        name: String = "Desi_Cow",
        position: Vec3 = Vec3.ZERO,
        scale: Float = 1.0f,
        colorHex: Long = 0xFFF8FAFC
    ): SceneNode {
        val b = PolyBuilder()
        val hornCol = 0xFFD6B88A
        val hoofCol = 0xFF334155
        // Barrel body + Zebu shoulder hump
        b.addSphere(0f, 1.02f, 0f, 0.46f, 0.42f, 0.88f, 8, 12, colorHex)
        b.addSphere(0f, 1.38f, 0.44f, 0.22f, 0.24f, 0.28f, 6, 10, colorHex)
        // Neck + head + snout + ears + curved horns
        b.addCylinder(0f, 1.18f, 0.84f, 0.22f, 0.18f, 0.46f, 8, colorHex, rotXDeg = 42f)
        b.addBox(0f, 1.34f, 1.14f, 0.34f, 0.32f, 0.48f, colorHex)
        b.addBox(0f, 1.24f, 1.42f, 0.26f, 0.2f, 0.2f, 0xFFFCA5A5)
        b.addBox(-0.24f, 1.38f, 1.06f, 0.2f, 0.08f, 0.12f, colorHex, rotZDeg = -22f)
        b.addBox(0.24f, 1.38f, 1.06f, 0.2f, 0.08f, 0.12f, colorHex, rotZDeg = 22f)
        b.addCone(-0.18f, 1.6f, 1.08f, 0.045f, 0.28f, 6, hornCol, rotZDeg = 25f)
        b.addCone(0.18f, 1.6f, 1.08f, 0.045f, 0.28f, 6, hornCol, rotZDeg = -25f)
        // 4 Legs + hooves + tail
        for (sx in listOf(-0.28f, 0.28f)) {
            for (sz in listOf(-0.56f, 0.56f)) {
                b.addCylinder(sx, 0.42f, sz, 0.075f, 0.095f, 0.82f, 8, colorHex)
                b.addCylinder(sx, 0.05f, sz, 0.08f, 0.075f, 0.1f, 8, hoofCol)
            }
        }
        b.addTubeSegment(0f, 1.06f, -0.84f, 0f, 0.55f, -0.98f, 0.032f, colorHex, 6)
        b.addSphere(0f, 0.5f, -1.0f, 0.065f, 0.09f, 0.065f, 5, 6, hoofCol)
        return wrapNode(name, VertexAoBaker.bakeCreviceAo(b.build(), strength = 0.32f), position, scale = scale, roughness = 0.8f)
    }

    fun createDog(
        name: String = "Village_Dog",
        position: Vec3 = Vec3.ZERO,
        scale: Float = 1.0f,
        colorHex: Long = 0xFFB45309
    ): SceneNode {
        val b = PolyBuilder()
        val dark = darken(colorHex, 0.65f)
        // Body + head + snout + perky ears + 4 legs + curved wagging tail
        b.addSphere(0f, 0.52f, 0f, 0.22f, 0.2f, 0.44f, 7, 10, colorHex)
        b.addSphere(0f, 0.72f, 0.46f, 0.16f, 0.15f, 0.18f, 6, 10, colorHex)
        b.addBox(0f, 0.68f, 0.64f, 0.12f, 0.1f, 0.18f, dark)
        b.addCone(-0.11f, 0.88f, 0.42f, 0.05f, 0.15f, 5, dark, rotZDeg = 14f)
        b.addCone(0.11f, 0.88f, 0.42f, 0.05f, 0.15f, 5, dark, rotZDeg = -14f)
        for (sx in listOf(-0.13f, 0.13f)) {
            for (sz in listOf(-0.28f, 0.28f)) {
                b.addCylinder(sx, 0.22f, sz, 0.042f, 0.052f, 0.44f, 7, colorHex)
            }
        }
        b.addTubeSegment(0f, 0.58f, -0.4f, 0f, 0.82f, -0.62f, 0.032f, colorHex, 6)
        return wrapNode(name, b.build(), position, scale = scale, roughness = 0.82f)
    }

    fun createBird(
        name: String = "Story_Bird",
        position: Vec3 = Vec3(0f, 2.5f, 0f),
        scale: Float = 1.0f,
        colorHex: Long = 0xFF0EA5E9
    ): SceneNode {
        val b = PolyBuilder()
        val wingCol = darken(colorHex, 0.82f)
        // Streamlined body + head + golden beak
        b.addSphere(0f, 0.18f, 0f, 0.14f, 0.13f, 0.3f, 7, 10, colorHex)
        b.addSphere(0f, 0.26f, 0.28f, 0.1f, 0.1f, 0.11f, 6, 8, colorHex)
        b.addCone(0f, 0.25f, 0.44f, 0.04f, 0.16f, 6, 0xFFF59E0B, rotXDeg = 90f)
        // Outstretched gliding wings
        b.addBox(-0.42f, 0.26f, 0.02f, 0.68f, 0.04f, 0.26f, wingCol, rotZDeg = -14f)
        b.addBox(0.42f, 0.26f, 0.02f, 0.68f, 0.04f, 0.26f, wingCol, rotZDeg = 14f)
        // Tail fan
        b.addBox(0f, 0.2f, -0.36f, 0.26f, 0.035f, 0.26f, wingCol, rotXDeg = 12f)
        return wrapNode(name, b.build(), position, scale = scale, roughness = 0.65f)
    }

    fun createElephant(
        name: String = "Temple_Elephant",
        position: Vec3 = Vec3.ZERO,
        scale: Float = 1.0f,
        colorHex: Long = 0xFF64748B
    ): SceneNode {
        val b = PolyBuilder()
        // Massive torso + festive red/gold temple saddle cloth (Jhul)
        b.addSphere(0f, 1.55f, 0f, 0.85f, 0.78f, 1.25f, 8, 12, colorHex)
        b.addBox(0f, 1.98f, 0.0f, 1.58f, 0.42f, 1.1f, 0xFFDC2626)
        b.addBox(0f, 2.2f, 0.0f, 1.2f, 0.12f, 0.86f, 0xFFF59E0B)
        // Head + broad ears + curved trunk + ivory tusks
        b.addSphere(0f, 1.88f, 1.28f, 0.56f, 0.54f, 0.58f, 7, 10, colorHex)
        b.addBox(-0.68f, 1.88f, 1.08f, 0.46f, 0.68f, 0.1f, darken(colorHex, 0.88f), rotYDeg = -22f)
        b.addBox(0.68f, 1.88f, 1.08f, 0.46f, 0.68f, 0.1f, darken(colorHex, 0.88f), rotYDeg = 22f)
        b.addTubeSegment(0f, 1.66f, 1.72f, 0f, 1.12f, 1.95f, 0.16f, colorHex, 8)
        b.addTubeSegment(0f, 1.12f, 1.95f, 0f, 0.65f, 1.78f, 0.12f, colorHex, 8)
        b.addCone(-0.24f, 1.48f, 1.92f, 0.065f, 0.56f, 7, 0xFFFEF3C7, rotXDeg = 68f)
        b.addCone(0.24f, 1.48f, 1.92f, 0.065f, 0.56f, 7, 0xFFFEF3C7, rotXDeg = 68f)
        // 4 Pillar legs + tail
        for (sx in listOf(-0.48f, 0.48f)) {
            for (sz in listOf(-0.74f, 0.74f)) {
                b.addCylinder(sx, 0.64f, sz, 0.24f, 0.26f, 1.28f, 10, colorHex)
            }
        }
        b.addTubeSegment(0f, 1.48f, -1.2f, 0f, 0.88f, -1.38f, 0.045f, colorHex, 6)
        return wrapNode(name, b.build(), position, scale = scale, roughness = 0.82f)
    }

    // =========================================================================
    // C. MYTHIC & STORY FX PACK (7)
    // =========================================================================

    fun createWeapon(
        name: String = "Divine_Weapon",
        kind: WeaponKind = WeaponKind.SWORD,
        position: Vec3 = Vec3(0f, 1.0f, 0f),
        scale: Float = 1.0f,
        colorHex: Long = 0xFFF59E0B
    ): SceneNode {
        val b = PolyBuilder()
        when (kind) {
            WeaponKind.SWORD -> {
                b.addCylinder(0f, 0.18f, 0f, 0.045f, 0.045f, 0.36f, 8, 0xFF78350F)
                b.addSphere(0f, 0.0f, 0f, 0.075f, 0.075f, 0.075f, 6, 8, colorHex)
                b.addBox(0f, 0.38f, 0f, 0.44f, 0.07f, 0.09f, colorHex)
                b.addBox(0f, 0.98f, 0f, 0.12f, 1.15f, 0.035f, 0xFFE2E8F0)
                b.addCone(0f, 1.66f, 0f, 0.08f, 0.24f, 4, 0xFFF8FAFC)
            }
            WeaponKind.BOW -> {
                // Curved golden Dhanush limbs + bowstring
                val pts = listOf(
                    floatArrayOf(0f, -0.95f, -0.25f),
                    floatArrayOf(0f, -0.5f, 0.22f),
                    floatArrayOf(0f, 0.0f, 0.34f),
                    floatArrayOf(0f, 0.5f, 0.22f),
                    floatArrayOf(0f, 0.95f, -0.25f)
                )
                for (i in 0 until pts.size - 1) {
                    b.addTubeSegment(
                        pts[i][0], pts[i][1] + 1.0f, pts[i][2],
                        pts[i + 1][0], pts[i + 1][1] + 1.0f, pts[i + 1][2],
                        0.045f, colorHex, 7
                    )
                }
                b.addTubeSegment(0f, 0.05f, -0.25f, 0f, 1.95f, -0.25f, 0.014f, 0xFFF8FAFC, 5)
            }
            WeaponKind.GADA -> {
                // Heavy fluted golden mace
                b.addCylinder(0f, 0.65f, 0f, 0.055f, 0.065f, 1.3f, 10, colorHex)
                b.addTorus(0f, 0.04f, 0f, 0.08f, 0.03f, 10, 6, darken(colorHex, 0.8f))
                b.addSphere(0f, 1.48f, 0f, 0.34f, 0.36f, 0.34f, 8, 12, colorHex)
                b.addCone(0f, 1.94f, 0f, 0.1f, 0.24f, 8, lighten(colorHex, 1.08f))
            }
            WeaponKind.STAFF -> {
                // Divine Trishul / Rishi Staff
                b.addCylinder(0f, 0.9f, 0f, 0.045f, 0.045f, 1.8f, 8, colorHex)
                b.addCone(0f, 2.04f, 0f, 0.065f, 0.44f, 6, lighten(colorHex, 1.08f))
                b.addTubeSegment(0f, 1.66f, 0f, -0.22f, 1.88f, 0f, 0.032f, colorHex, 6)
                b.addTubeSegment(0f, 1.66f, 0f, 0.22f, 1.88f, 0f, 0.032f, colorHex, 6)
                b.addCone(-0.22f, 2.02f, 0f, 0.045f, 0.28f, 6, lighten(colorHex, 1.08f))
                b.addCone(0.22f, 2.02f, 0f, 0.045f, 0.28f, 6, lighten(colorHex, 1.08f))
            }
        }
        return wrapNode(name, b.build(), position, scale = scale, roughness = 0.25f, metallic = 0.82f)
    }

    fun createThrone(
        name: String = "Royal_Throne",
        position: Vec3 = Vec3.ZERO,
        scale: Float = 1.0f,
        colorHex: Long = 0xFFD4AF37
    ): SceneNode {
        val b = PolyBuilder()
        val velvet = 0xFFB91C1C
        // Stepped royal dais
        b.addBox(0f, 0.12f, 0f, 2.4f, 0.24f, 2.2f, velvet)
        b.addBox(0f, 0.3f, -0.1f, 1.8f, 0.16f, 1.6f, colorHex)
        // Seat cushion + golden carved base & armrests
        b.addBox(0f, 0.72f, -0.1f, 1.24f, 0.56f, 1.05f, colorHex)
        b.addBox(0f, 1.04f, -0.05f, 1.06f, 0.16f, 0.92f, velvet)
        b.addBox(-0.62f, 1.24f, -0.06f, 0.18f, 0.42f, 1.04f, colorHex)
        b.addBox(0.62f, 1.24f, -0.06f, 0.18f, 0.42f, 1.04f, colorHex)
        // High backrest + royal sunburst crown
        b.addBox(0f, 1.85f, -0.56f, 1.32f, 1.65f, 0.18f, colorHex)
        b.addBox(0f, 1.82f, -0.45f, 1.04f, 1.35f, 0.08f, velvet)
        b.addTorus(0f, 2.68f, -0.56f, 0.42f, 0.08f, 14, 7, lighten(colorHex, 1.08f), rotXDeg = 90f)
        return wrapNode(name, b.build(), position, scale = scale, roughness = 0.3f, metallic = 0.75f)
    }

    fun createEmotionIcon(
        name: String = "Emotion_Icon",
        kind: EmotionIconKind = EmotionIconKind.HEART,
        position: Vec3 = Vec3(0f, 2.4f, 0f),
        scale: Float = 0.6f,
        colorHex: Long = 0xFFEF4444
    ): SceneNode {
        val b = PolyBuilder()
        when (kind) {
            EmotionIconKind.HEART -> {
                b.addSphere(-0.22f, 0.42f, 0f, 0.28f, 0.28f, 0.22f, 7, 10, colorHex)
                b.addSphere(0.22f, 0.42f, 0f, 0.28f, 0.28f, 0.22f, 7, 10, colorHex)
                b.addCone(0f, 0.08f, 0f, 0.42f, 0.56f, 8, colorHex, rotZDeg = 180f)
            }
            EmotionIconKind.IDEA -> {
                val bulbCol = if (colorHex == 0xFFEF4444) 0xFFFACC15 else colorHex
                b.addSphere(0f, 0.55f, 0f, 0.34f, 0.36f, 0.34f, 8, 12, bulbCol)
                b.addCylinder(0f, 0.16f, 0f, 0.16f, 0.2f, 0.26f, 10, 0xFF94A3B8)
            }
            EmotionIconKind.EXCLAMATION -> {
                b.addCylinder(0f, 0.68f, 0f, 0.08f, 0.14f, 0.72f, 10, colorHex)
                b.addSphere(0f, 0.14f, 0f, 0.12f, 0.12f, 0.12f, 6, 8, colorHex)
            }
            EmotionIconKind.QUESTION -> {
                b.addSphere(0f, 0.12f, 0f, 0.11f, 0.11f, 0.11f, 6, 8, colorHex)
                b.addTubeSegment(0f, 0.34f, 0f, 0f, 0.54f, 0f, 0.08f, colorHex, 7)
                b.addTubeSegment(0f, 0.54f, 0f, 0.22f, 0.72f, 0f, 0.08f, colorHex, 7)
                b.addTubeSegment(0.22f, 0.72f, 0f, 0.14f, 0.96f, 0f, 0.08f, colorHex, 7)
                b.addTubeSegment(0.14f, 0.96f, 0f, -0.14f, 0.96f, 0f, 0.08f, colorHex, 7)
                b.addTubeSegment(-0.14f, 0.96f, 0f, -0.22f, 0.78f, 0f, 0.08f, colorHex, 7)
            }
        }
        return wrapNode(name, b.build(), position, scale = scale, roughness = 0.28f, metallic = 0.15f)
    }

    fun createMagicAura(
        name: String = "Divine_Halo",
        radius: Float = 1.2f,
        position: Vec3 = Vec3(0f, 1.5f, 0f),
        colorHex: Long = 0xFFFACC15,
        rotate: Boolean = true
    ): GeneratedStoryResult {
        val r = radius.coerceIn(0.3f, 8f)
        val b = PolyBuilder()
        b.addTorus(0f, 0f, 0f, r * 0.78f, r * 0.075f, 20, 8, colorHex, rotXDeg = 90f)
        b.addTorus(0f, 0f, 0f, r * 0.52f, r * 0.045f, 18, 6, lighten(colorHex, 1.1f), rotXDeg = 90f)
        val rays = 12
        for (i in 0 until rays) {
            val deg = i * (360f / rays)
            val rad = deg * PI.toFloat() / 180f
            val rx = cos(rad) * (r * 0.98f)
            val ry = sin(rad) * (r * 0.98f)
            b.addCone(rx, ry, 0f, r * 0.07f, r * 0.38f, 5, colorHex, rotZDeg = deg - 90f)
        }
        val node = wrapNode(name, b.build(), position, roughness = 0.18f, metallic = 0.75f)
        val kfs = if (rotate) {
            listOf(
                Keyframe(
                    targetNodeId = node.id,
                    frame = 0,
                    property = KeyframeProperty.ROTATION,
                    vec3Value = Vec3(0f, 0f, 0f),
                    interpolation = InterpolationType.LINEAR
                ),
                Keyframe(
                    targetNodeId = node.id,
                    frame = 120,
                    property = KeyframeProperty.ROTATION,
                    vec3Value = Vec3(0f, 0f, 360f),
                    interpolation = InterpolationType.LINEAR
                )
            )
        } else {
            emptyList()
        }
        return GeneratedStoryResult(primaryNode = node, keyframes = kfs)
    }

    fun createLightning(
        name: String = "Lightning_Bolt",
        height: Float = 5.0f,
        position: Vec3 = Vec3.ZERO,
        seed: Int = 7,
        colorHex: Long = 0xFF38BDF8
    ): SceneNode {
        val h = height.coerceIn(1.0f, 20f)
        val b = PolyBuilder()
        val segs = 7
        var px = 0f; var py = h; var pz = 0f
        for (i in 1..segs) {
            val t = i.toFloat() / segs.toFloat()
            val ny = h * (1f - t)
            val jag = if (i == segs) 0f else (((i * 31 + seed * 17) % 11) - 5) * 0.12f
            val jagZ = if (i == segs) 0f else (((i * 19 + seed * 13) % 7) - 3) * 0.06f
            val thick = (0.11f * (1f - t * 0.55f)).coerceAtLeast(0.035f)
            val col = if (i % 2 == 0) 0xFFE0F2FE else colorHex
            b.addTubeSegment(px, py, pz, jag, ny, jagZ, thick, col, 5)
            // Occasional side fork branch
            if (i == 2 || i == 4) {
                val sign = if (i == 2) 1f else -1f
                b.addTubeSegment(jag, ny, jagZ, jag + sign * 0.72f, ny - 0.65f, jagZ + 0.15f, thick * 0.6f, colorHex, 5)
            }
            px = jag; py = ny; pz = jagZ
        }
        return wrapNode(name, b.build(), position, roughness = 0.15f, metallic = 0.1f)
    }

    fun createDustPuff(
        name: String = "Dust_Puff",
        radius: Float = 1.0f,
        position: Vec3 = Vec3(0f, 0.4f, 0f),
        seed: Int = 5,
        colorHex: Long = 0xFFD6D3D1
    ): SceneNode {
        val r = radius.coerceIn(0.25f, 8f)
        val b = PolyBuilder()
        val lobes = 7
        b.addSphere(0f, r * 0.36f, 0f, r * 0.55f, r * 0.45f, r * 0.55f, 6, 10, colorHex)
        for (i in 0 until lobes) {
            val a = (i.toFloat() / lobes.toFloat()) * 2f * PI.toFloat() + seed * 0.37f
            val dist = r * (0.42f + ((i + seed) % 3) * 0.12f)
            val lr = r * (0.28f + ((i * 7 + seed) % 4) * 0.06f)
            val ly = r * (0.24f + ((i * 5 + seed) % 3) * 0.12f)
            b.addSphere(cos(a) * dist, ly, sin(a) * dist, lr, lr * 0.85f, lr, 6, 8, darken(colorHex, 0.94f))
        }
        return wrapNode(name, b.build(), position, roughness = 0.92f)
    }

    fun createWaterfall(
        name: String = "Waterfall",
        width: Float = 2.2f,
        height: Float = 4.5f,
        position: Vec3 = Vec3.ZERO,
        colorHex: Long = 0xFF38BDF8
    ): SceneNode {
        val w = width.coerceIn(0.5f, 16f)
        val h = height.coerceIn(1.0f, 20f)
        val b = PolyBuilder()
        // Cascading curved waterfall stream bands
        val steps = 8
        for (i in 0 until steps) {
            val t = i.toFloat() / steps.toFloat()
            val y = h * (1f - t)
            val z = sin(t * PI.toFloat() * 0.5f) * 0.85f
            val col = if (i % 2 == 0) colorHex else 0xFF7DD3FC
            b.addBox(0f, y - h / (steps * 2f), z, w, h / steps * 1.15f, 0.16f, col, rotXDeg = -14f * (1f - t))
        }
        // Frothy white splash foam lobes at base
        for (k in -2..2) {
            b.addSphere(k * (w * 0.22f), 0.24f, 0.9f, 0.36f, 0.26f, 0.38f, 6, 8, 0xFFF0F9FF)
        }
        return wrapNode(name, b.build(), position, roughness = 0.18f, metallic = 0.12f)
    }

    /**
     * Convenience dispatcher used by the Categorized Story Packs UI (`ProStudioToolSheets`).
     */
    fun createFromPreset(preset: StoryGeneratorPreset, position: Vec3 = Vec3.ZERO): GeneratedStoryResult {
        return when (preset) {
            StoryGeneratorPreset.STAIRS -> GeneratedStoryResult(createStairs(position = position))
            StoryGeneratorPreset.ARCH -> GeneratedStoryResult(createArch(position = position))
            StoryGeneratorPreset.HOUSE -> GeneratedStoryResult(createHouse(position = position))
            StoryGeneratorPreset.WATER -> GeneratedStoryResult(createWater(position = position.copy(y = position.y + 0.05f)))
            StoryGeneratorPreset.FENCE -> GeneratedStoryResult(createFence(position = position))
            StoryGeneratorPreset.ROAD -> GeneratedStoryResult(createRoad(position = position.copy(y = position.y + 0.02f)))
            StoryGeneratorPreset.GEAR -> GeneratedStoryResult(createGear(position = position.copy(y = position.y + 1.0f)))
            StoryGeneratorPreset.TEMPLE_TOWER -> GeneratedStoryResult(createTempleTower(position = position))
            StoryGeneratorPreset.WELL -> GeneratedStoryResult(createWell(position = position))
            StoryGeneratorPreset.CAMPFIRE -> GeneratedStoryResult(createCampfire(position = position))
            StoryGeneratorPreset.BOAT -> GeneratedStoryResult(createBoat(position = position))
            StoryGeneratorPreset.GRASS_PATCH -> GeneratedStoryResult(createGrassPatch(position = position))
            StoryGeneratorPreset.LAMP_POST -> createLampPost(position = position, addLight = true)
            StoryGeneratorPreset.CHARPAI -> GeneratedStoryResult(createCharpai(position = position))
            StoryGeneratorPreset.SIGNBOARD -> GeneratedStoryResult(createSignboard(position = position))
            StoryGeneratorPreset.HANDPUMP -> GeneratedStoryResult(createHandpump(position = position))
            StoryGeneratorPreset.HAYSTACK -> GeneratedStoryResult(createHaystack(position = position))
            StoryGeneratorPreset.TEA_STALL -> GeneratedStoryResult(createTeaStall(position = position))
            StoryGeneratorPreset.TEMPLE_BELL -> GeneratedStoryResult(createTempleBell(position = position.copy(y = position.y + 2.4f)))
            StoryGeneratorPreset.CHULHA -> GeneratedStoryResult(createChulha(position = position))
            StoryGeneratorPreset.SCHOOL_DESK -> GeneratedStoryResult(createSchoolDesk(position = position))
            StoryGeneratorPreset.BULLOCK_CART -> GeneratedStoryResult(createBullockCart(position = position))
            StoryGeneratorPreset.AUTO_RICKSHAW -> GeneratedStoryResult(createAutoRickshaw(position = position))
            StoryGeneratorPreset.TRACTOR -> GeneratedStoryResult(createTractor(position = position))
            StoryGeneratorPreset.BICYCLE -> GeneratedStoryResult(createBicycle(position = position))
            StoryGeneratorPreset.JEEP -> GeneratedStoryResult(createJeep(position = position))
            StoryGeneratorPreset.COW -> GeneratedStoryResult(createCow(position = position))
            StoryGeneratorPreset.DOG -> GeneratedStoryResult(createDog(position = position))
            StoryGeneratorPreset.BIRD -> GeneratedStoryResult(createBird(position = position.copy(y = position.y + 2.2f)))
            StoryGeneratorPreset.ELEPHANT -> GeneratedStoryResult(createElephant(position = position))
            StoryGeneratorPreset.WEAPON_SWORD -> GeneratedStoryResult(createWeapon(kind = WeaponKind.SWORD, position = position.copy(y = position.y + 0.4f)))
            StoryGeneratorPreset.THRONE -> GeneratedStoryResult(createThrone(position = position))
            StoryGeneratorPreset.EMOTION_ICON -> GeneratedStoryResult(createEmotionIcon(kind = EmotionIconKind.HEART, position = position.copy(y = position.y + 2.2f)))
            StoryGeneratorPreset.MAGIC_AURA -> createMagicAura(position = position.copy(y = position.y + 1.5f), rotate = true)
            StoryGeneratorPreset.LIGHTNING -> GeneratedStoryResult(createLightning(position = position))
            StoryGeneratorPreset.DUST_PUFF -> GeneratedStoryResult(createDustPuff(position = position.copy(y = position.y + 0.35f)))
            StoryGeneratorPreset.WATERFALL -> GeneratedStoryResult(createWaterfall(position = position))
        }
    }

    // ---------- Math & Color Helpers ----------

    private fun rotateEuler(x: Float, y: Float, z: Float, rxDeg: Float, ryDeg: Float, rzDeg: Float): FloatArray {
        var px = x; var py = y; var pz = z
        if (rxDeg != 0f) {
            val r = (rxDeg * PI / 180.0).toFloat()
            val c = cos(r); val s = sin(r)
            val ny = py * c - pz * s
            val nz = py * s + pz * c
            py = ny; pz = nz
        }
        if (ryDeg != 0f) {
            val r = (ryDeg * PI / 180.0).toFloat()
            val c = cos(r); val s = sin(r)
            val nx = px * c + pz * s
            val nz = -px * s + pz * c
            px = nx; pz = nz
        }
        if (rzDeg != 0f) {
            val r = (rzDeg * PI / 180.0).toFloat()
            val c = cos(r); val s = sin(r)
            val nx = px * c - py * s
            val ny = px * s + py * c
            px = nx; py = ny
        }
        return floatArrayOf(px, py, pz)
    }

    private fun red(hex: Long): Float = ((hex shr 16) and 0xFF) / 255f
    private fun green(hex: Long): Float = ((hex shr 8) and 0xFF) / 255f
    private fun blue(hex: Long): Float = (hex and 0xFF) / 255f

    private fun darken(hex: Long, factor: Float): Long {
        val r = (((hex shr 16) and 0xFF) * factor).toInt().coerceIn(0, 255)
        val g = (((hex shr 8) and 0xFF) * factor).toInt().coerceIn(0, 255)
        val b = ((hex and 0xFF) * factor).toInt().coerceIn(0, 255)
        return 0xFF000000L or (r.toLong() shl 16) or (g.toLong() shl 8) or b.toLong()
    }

    private fun lighten(hex: Long, factor: Float): Long = darken(hex, factor)
}
