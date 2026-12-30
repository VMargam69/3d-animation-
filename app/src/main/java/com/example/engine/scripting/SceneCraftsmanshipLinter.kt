package com.example.engine.scripting

import com.example.engine.model.Aabb3D
import com.example.engine.model.NodeType
import com.example.engine.model.PrimitiveKind
import com.example.engine.model.SceneDocument
import com.example.engine.model.SceneNode
import com.example.engine.model.Vec3
import java.util.ArrayDeque
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

enum class LintProfile { VISUAL, STRICT }

enum class ContactKind { INTERSECTING, CONTACT, NEAR_GAP, DISJOINT }

data class PartContact(
    val partA: String,
    val partB: String,
    val kind: ContactKind,
    val signedGapMeters: Float
)

data class LintFinding(
    val code: String,
    val severity: String,
    val target: String,
    val message: String,
    val fixHint: String
)

data class LintReport(
    val profile: LintProfile,
    val findings: List<LintFinding>,
    val contacts: List<PartContact>,
    val connectedComponents: Int
) {
    val hasErrors: Boolean get() = findings.any { it.severity == "ERROR" }

    /**
     * Zero-token clean guarantee: returns strictly empty string "" when there are zero findings.
     */
    fun critiqueText(): String {
        if (findings.isEmpty()) return ""
        val sb = StringBuilder(512)
        sb.appendLine("=== CRAFTSMANSHIP LINT (${profile.name}) ===")
        val shown = findings.take(8)
        for (f in shown) {
            sb.appendLine("[${f.code}] ${f.target}: ${f.message} -> Fix: ${f.fixHint}")
        }
        if (findings.size > shown.size) {
            sb.appendLine("... +${findings.size - shown.size} more finding(s)")
        }
        val activeContacts = contacts.filter { it.kind != ContactKind.DISJOINT }
        if (activeContacts.isNotEmpty()) {
            val inter = activeContacts.count { it.kind == ContactKind.INTERSECTING }
            val touch = activeContacts.count { it.kind == ContactKind.CONTACT }
            val near = activeContacts.count { it.kind == ContactKind.NEAR_GAP }
            sb.appendLine(
                "Contacts: intersecting=$inter contact=$touch near_gap=$near | Components: $connectedComponents"
            )
        }
        return sb.toString().trimEnd()
    }
}

/**
 * Fast, 100% universal, zero-ML geometric craftsmanship linter and pairwise AABB contact graph.
 * Broad-phase skips wide ground/environment planes and caps pairwise analysis to the top 64 nodes.
 */
object SceneCraftsmanshipLinter {

    const val MAX_PAIRWISE_NODES: Int = 64

    fun computeSignedAabbGap(aMin: Vec3, aMax: Vec3, bMin: Vec3, bMax: Vec3): Float {
        val gx = max(0f, max(aMin.x - bMax.x, bMin.x - aMax.x))
        val gy = max(0f, max(aMin.y - bMax.y, bMin.y - aMax.y))
        val gz = max(0f, max(aMin.z - bMax.z, bMin.z - aMax.z))
        if (gx > 0f || gy > 0f || gz > 0f) {
            return sqrt(gx * gx + gy * gy + gz * gz)
        }
        val ox = min(aMax.x, bMax.x) - max(aMin.x, bMin.x)
        val oy = min(aMax.y, bMax.y) - max(aMin.y, bMin.y)
        val oz = min(aMax.z, bMax.z) - max(aMin.z, bMin.z)
        return -min(ox, min(oy, oz))
    }

    fun classifyContact(signedGap: Float): ContactKind = when {
        signedGap < -0.005f -> ContactKind.INTERSECTING
        signedGap <= 0.008f -> ContactKind.CONTACT
        signedGap <= 0.05f -> ContactKind.NEAR_GAP
        else -> ContactKind.DISJOINT
    }

    private fun isWideEnvironmentNode(node: SceneNode, b: Aabb3D): Boolean {
        if (ProjectTelemetryBuilder.isCoreEnvironmentNode(node)) return true
        val sx = (b.max.x - b.min.x).coerceAtLeast(0f)
        val sy = (b.max.y - b.min.y).coerceAtLeast(0f)
        val sz = (b.max.z - b.min.z).coerceAtLeast(0f)
        return (sx > 15f || sz > 15f) && sy < 0.5f
    }

    private fun assemblyPrefix(node: SceneNode): String? {
        val uIdx = node.name.indexOf('_')
        return if (uIdx >= 2) node.name.substring(0, uIdx).lowercase(Locale.US) else null
    }

    private fun hasNonFiniteVertex(node: SceneNode): Boolean {
        val verts = node.mesh?.vertices ?: return false
        for (v in verts) {
            if (!v.isFinite()) return true
        }
        return false
    }

    private fun fmt(v: Float): String = String.format(Locale.US, "%.3f", if (v.isFinite()) v else 0f)

    fun lint(
        scene: SceneDocument,
        profile: LintProfile = LintProfile.VISUAL,
        groundTol: Float = 0.05f
    ): LintReport {
        val candidates = ArrayList<Pair<SceneNode, Aabb3D>>()
        for (node in scene.nodes) {
            if (!node.visible || node.nodeType == NodeType.CAMERA || node.nodeType == NodeType.LIGHT) continue
            if (node.mesh == null) continue
            val b = ProjectTelemetryBuilder.computeNodeWorldBounds(node)
            if (isWideEnvironmentNode(node, b)) continue
            candidates.add(node to b)
        }

        if (candidates.isEmpty()) {
            return LintReport(
                profile = profile,
                findings = emptyList(),
                contacts = emptyList(),
                connectedComponents = 0
            )
        }

        val findings = ArrayList<LintFinding>()
        val validCandidates = ArrayList<Pair<SceneNode, Aabb3D>>(candidates.size)

        // 1. Per-node mesh, normal integrity & proportion checks
        for ((node, b) in candidates) {
            val mesh = node.mesh!!
            val vc = mesh.vertexCount
            val tc = mesh.triangleCount
            if (vc == 0 || tc == 0 || hasNonFiniteVertex(node)) {
                findings.add(
                    LintFinding(
                        code = "DEGENERATE_MESH",
                        severity = "ERROR",
                        target = node.name,
                        message = "mesh has invalid geometry (verts=$vc, tris=$tc)",
                        fixHint = "rebuild or remove '${node.name}' with valid finite vertices"
                    )
                )
                continue
            }
            validCandidates.add(node to b)

            // Check 1 — BAD_NORMALS (Per-Node Normal Integrity)
            val normals = mesh.normals
            val badNormalCount = if (normals.size < vc * 3) {
                vc
            } else {
                var bad = 0
                for (v in 0 until vc) {
                    val ni = v * 3
                    val nx = normals[ni]
                    val ny = normals[ni + 1]
                    val nz = normals[ni + 2]
                    if (!nx.isFinite() || !ny.isFinite() || !nz.isFinite() ||
                        (nx * nx + ny * ny + nz * nz) < 1e-6f
                    ) {
                        bad++
                    }
                }
                bad
            }
            if (badNormalCount * 10 > vc) {
                findings.add(
                    LintFinding(
                        code = "BAD_NORMALS",
                        severity = if (profile == LintProfile.STRICT) "ERROR" else "WARN",
                        target = node.name,
                        message = "mesh has degenerate/invalid normals ($badNormalCount/$vc)",
                        fixHint = "run dpy.repair('${node.name}', smooth_angle=60.0)"
                    )
                )
            }

            if (profile == LintProfile.STRICT) {
                val sx = abs(b.max.x - b.min.x)
                val sy = abs(b.max.y - b.min.y)
                val sz = abs(b.max.z - b.min.z)
                val maxDim = max(sx, max(sy, sz))
                val minDim = min(sx, min(sy, sz))
                if (minDim > 1e-4f && minDim >= 0.01f && maxDim / minDim > 40f) {
                    findings.add(
                        LintFinding(
                            code = "EXTREME_ASPECT",
                            severity = "WARN",
                            target = node.name,
                            message = "extreme aspect ratio ${fmt(maxDim / minDim)}:1",
                            fixHint = "widen thin axis or split '${node.name}' into proportioned segments"
                        )
                    )
                }
            }
        }

        // 2. Cap pairwise contact graph to top 64 non-environment nodes by bounding-box volume (stable order on ties)
        val graphNodes = validCandidates
            .withIndex()
            .sortedWith(
                compareByDescending<IndexedValue<Pair<SceneNode, Aabb3D>>> { iv ->
                    val b = iv.value.second
                    ((b.max.x - b.min.x) * (b.max.y - b.min.y) * (b.max.z - b.min.z)).coerceAtLeast(0f)
                }.thenBy { it.index }
            )
            .take(MAX_PAIRWISE_NODES)
            .map { it.value }

        val n = graphNodes.size
        val adj = Array(n) { ArrayList<Int>() }
        val idToGraphIdx = HashMap<String, Int>(n)
        for (i in 0 until n) {
            idToGraphIdx[graphNodes[i].first.id] = i
        }
        // Parent-child links count as connected edges
        for (i in 0 until n) {
            val pid = graphNodes[i].first.parentId ?: continue
            val pIdx = idToGraphIdx[pid] ?: continue
            adj[i].add(pIdx)
            adj[pIdx].add(i)
        }

        val contacts = ArrayList<PartContact>()
        val overlapThreshold = if (profile == LintProfile.VISUAL) 0.04f else 0.02f
        val overlapSeverity = if (profile == LintProfile.VISUAL) "WARN" else "ERROR"

        for (i in 0 until n) {
            val (na, ba) = graphNodes[i]
            val pa = assemblyPrefix(na)
            for (j in i + 1 until n) {
                val (nb, bb) = graphNodes[j]
                val gap = computeSignedAabbGap(ba.min, ba.max, bb.min, bb.max)
                val kind = classifyContact(gap)
                if (kind != ContactKind.DISJOINT) {
                    contacts.add(PartContact(na.name, nb.name, kind, gap))
                }
                if (kind == ContactKind.CONTACT || kind == ContactKind.INTERSECTING) {
                    adj[i].add(j)
                    adj[j].add(i)
                }
                if (kind == ContactKind.INTERSECTING) {
                    val parentLinked = na.parentId == nb.id || nb.parentId == na.id ||
                        (na.parentId != null && na.parentId == nb.parentId)
                    val pb = assemblyPrefix(nb)
                    val sameAssemblyPrefix = pa != null && pa == pb
                    val penetration = -gap
                    if (!parentLinked && !sameAssemblyPrefix && penetration > overlapThreshold) {
                        findings.add(
                            LintFinding(
                                code = "UNINTENDED_INTERSECTION",
                                severity = overlapSeverity,
                                target = "${na.name} <-> ${nb.name}",
                                message = "overlapping by ${fmt(penetration)}m",
                                fixHint = "separate or use dpy.on/dpy.align to keep clear contact"
                            )
                        )
                    }
                }
            }
        }

        // 3. Connected components via BFS
        val visited = BooleanArray(n)
        var components = 0
        val queue = ArrayDeque<Int>()
        for (start in 0 until n) {
            if (visited[start]) continue
            components++
            visited[start] = true
            queue.add(start)
            while (queue.isNotEmpty()) {
                val cur = queue.removeFirst()
                for (nxt in adj[cur]) {
                    if (!visited[nxt]) {
                        visited[nxt] = true
                        queue.add(nxt)
                    }
                }
            }
        }

        // 4. Floating part check (grounded assemblies & supported stacked props respected)
        val prefixGroups = HashMap<String, MutableList<Aabb3D>>()
        for ((node, b) in validCandidates) {
            if (node.parentId != null) continue
            val pfx = assemblyPrefix(node) ?: continue
            prefixGroups.getOrPut(pfx) { ArrayList() }.add(b)
        }
        val groundedPrefixes = prefixGroups
            .filterValues { group -> group.size >= 3 && group.minOf { it.min.y } <= groundTol + 0.02f }
            .keys

        val floatSeverity = if (profile == LintProfile.VISUAL) "WARN" else "ERROR"
        for ((node, b) in validCandidates) {
            if (b.min.y <= groundTol) continue
            if (node.parentId != null) continue
            val pfx = assemblyPrefix(node)
            if (pfx != null && pfx in groundedPrefixes) continue
            val supportedBelow = validCandidates.any { (other, ob) ->
                if (other.id == node.id) return@any false
                val overlapX = b.min.x < ob.max.x + 0.02f && ob.min.x < b.max.x + 0.02f
                val overlapZ = b.min.z < ob.max.z + 0.02f && ob.min.z < b.max.z + 0.02f
                overlapX && overlapZ && ob.max.y >= b.min.y - 0.06f && ob.min.y < b.min.y
            }
            if (!supportedBelow) {
                findings.add(
                    LintFinding(
                        code = "FLOATING_PART",
                        severity = floatSeverity,
                        target = node.name,
                        message = "elevated at min.y=${fmt(b.min.y)}m without support (tol=${fmt(groundTol)}m)",
                        fixHint = "apply dpy.align('${node.name}', 'y', dpy.MIN, 0.0) or dpy.on('${node.name}', support)"
                    )
                )
            }
        }

        // 5. Assembly-level craftsmanship QA checks (Checks 2–5)
        val assemblyGroups = HashMap<String, MutableList<Pair<SceneNode, Aabb3D>>>()
        val nodeBoundsById = HashMap<String, Aabb3D>(validCandidates.size)
        for (pair in validCandidates) {
            nodeBoundsById[pair.first.id] = pair.second
            val pfx = assemblyPrefix(pair.first) ?: continue
            assemblyGroups.getOrPut(pfx) { ArrayList() }.add(pair)
        }

        val detachedSeverity = if (profile == LintProfile.STRICT) "ERROR" else "WARN"
        val isStaticScene = scene.timeline.keyframes.isEmpty()

        for ((prefix, group) in assemblyGroups) {
            // Check 2 — DETACHED_ASSEMBLY_PART (subtle joint/cuff/accessory air-gap in 4+ part assemblies)
            if (group.size >= 4) {
                var detachedCount = 0
                for ((nodeA, bA) in group) {
                    if (detachedCount >= 3) break
                    val pid = nodeA.parentId
                    if (pid != null) {
                        val parentBounds = nodeBoundsById[pid]
                        if (parentBounds != null &&
                            computeSignedAabbGap(bA.min, bA.max, parentBounds.min, parentBounds.max) <= 0.015f
                        ) {
                            continue
                        }
                    }
                    var nearestGap = Float.POSITIVE_INFINITY
                    var nearestName = ""
                    for ((nodeB, bB) in group) {
                        if (nodeB.id == nodeA.id) continue
                        val g = computeSignedAabbGap(bA.min, bA.max, bB.min, bB.max)
                        if (g < nearestGap) {
                            nearestGap = g
                            nearestName = nodeB.name
                        }
                    }
                    if (nearestGap > 0.015f && nearestGap <= 0.25f) {
                        findings.add(
                            LintFinding(
                                code = "DETACHED_ASSEMBLY_PART",
                                severity = detachedSeverity,
                                target = nodeA.name,
                                message = "air-gap of ${(nearestGap * 1000f).toInt()}mm to nearest assembly part '$nearestName'",
                                fixHint = "overlap '${nodeA.name}' into '$nearestName' by 0.01-0.02m or align with dpy.place_relative"
                            )
                        )
                        detachedCount++
                    }
                }

                // Check 3 — UNIFORM_PLASTIC_ROUGHNESS
                val distinctColors = group.map { it.first.material.baseColor and 0x00FFFFFFL }.distinct().size
                val minRough = group.minOf { it.first.material.roughness }
                val maxRough = group.maxOf { it.first.material.roughness }
                val maxMetal = group.maxOf { it.first.material.metallic }
                val maxSss = group.maxOf { it.first.material.subsurface }
                if (distinctColors >= 2 && (maxRough - minRough) < 0.06f && maxMetal < 0.10f && maxSss < 0.05f) {
                    findings.add(
                        LintFinding(
                            code = "UNIFORM_PLASTIC_ROUGHNESS",
                            severity = "WARN",
                            target = "${prefix}_*",
                            message = "${group.size} multi-colored parts share uniform roughness (${fmt(minRough)}..${fmt(maxRough)}) with no metallic/SSS contrast",
                            fixHint = "vary materials with dpy.mat(..., surface='skin'|'fabric'|'leather'|'glossy'|'metal')"
                        )
                    )
                }

                // Check 5 — SYMMETRY_DRIFT (static, unrigged assemblies only)
                if (isStaticScene && group.none { it.first.skeleton != null }) {
                    val midX = (group.minOf { it.second.min.x } + group.maxOf { it.second.max.x }) * 0.5f
                    val leftByStem = LinkedHashMap<String, Pair<SceneNode, Aabb3D>>()
                    val rightByStem = HashMap<String, Pair<SceneNode, Aabb3D>>()
                    for (pair in group) {
                        val low = pair.first.name.lowercase(Locale.US)
                        if (low.length > 2 && low.endsWith("_l")) {
                            leftByStem[low.dropLast(2)] = pair
                        } else if (low.length > 2 && low.endsWith("_r")) {
                            rightByStem[low.dropLast(2)] = pair
                        }
                    }
                    var symCount = 0
                    for ((stem, leftPair) in leftByStem) {
                        if (symCount >= 2) break
                        val rightPair = rightByStem[stem] ?: continue
                        val (leftNode, bL) = leftPair
                        val (rightNode, bR) = rightPair
                        val sLx = abs(bL.max.x - bL.min.x); val sLy = abs(bL.max.y - bL.min.y); val sLz = abs(bL.max.z - bL.min.z)
                        val sRx = abs(bR.max.x - bR.min.x); val sRy = abs(bR.max.y - bR.min.y); val sRz = abs(bR.max.z - bR.min.z)
                        if (!axesWithinTolerance(sLx, sRx) || !axesWithinTolerance(sLy, sRy) || !axesWithinTolerance(sLz, sRz)) {
                            continue
                        }
                        val cLx = (bL.min.x + bL.max.x) * 0.5f
                        val cLy = (bL.min.y + bL.max.y) * 0.5f
                        val cRx = (bR.min.x + bR.max.x) * 0.5f
                        val cRy = (bR.min.y + bR.max.y) * 0.5f
                        val dy = abs(cLy - cRy)
                        val dxMirror = abs(abs(cLx - midX) - abs(cRx - midX))
                        if (dy > 0.08f || dxMirror > 0.08f) {
                            findings.add(
                                LintFinding(
                                    code = "SYMMETRY_DRIFT",
                                    severity = "WARN",
                                    target = "${leftNode.name} / ${rightNode.name}",
                                    message = "L/R pair misaligned (dy=${fmt(dy)}m, mirror_dx=${fmt(dxMirror)}m)",
                                    fixHint = "align paired parts symmetrically or use dpy.mirror('x')"
                                )
                            )
                            symCount++
                        }
                    }
                }
            }

            // Check 4 — PRIMITIVE_ONLY_ASSEMBLY (blocky raw-primitive silhouettes on 8+ part assemblies)
            if (group.size >= 8 && group.none { it.first.primitiveKind == PrimitiveKind.CUSTOM }) {
                val avgVerts = group.sumOf { it.first.mesh?.vertexCount ?: 0 }.toFloat() / group.size.toFloat()
                if (avgVerts < 120f) {
                    findings.add(
                        LintFinding(
                            code = "PRIMITIVE_ONLY_ASSEMBLY",
                            severity = "WARN",
                            target = "${prefix}_*",
                            message = "${group.size} parts use only raw primitives (avg ${avgVerts.toInt()} verts) with zero organic/lofted/curved meshes",
                            fixHint = "upgrade torso/limbs/details with dpy.add_loft_limb, dpy.add_curve_tube, dpy.subdivide_smooth, or dpy.boolean_remesh(..., smooth_k=0.025)"
                        )
                    )
                }
            }
        }

        return LintReport(
            profile = profile,
            findings = findings,
            contacts = contacts,
            connectedComponents = components
        )
    }

    private fun axesWithinTolerance(a: Float, b: Float, maxRatioDiff: Float = 0.30f): Boolean {
        val m = max(a, b)
        return if (m < 1e-4f) true else abs(a - b) / m <= maxRatioDiff
    }
}
