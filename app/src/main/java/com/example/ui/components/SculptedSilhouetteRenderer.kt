package com.example.ui.components

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.dp
import com.example.engine.animation.EyeblinkMode
import com.example.engine.animation.FacialExpressionProfile
import com.example.engine.animation.FullBodyAnimationSpec
import com.example.engine.animation.FullBodySilhouetteProjector
import com.example.engine.animation.ModularActionEngine
import com.example.engine.animation.ModularPreset
import com.example.engine.animation.SpeakingMode
import com.example.engine.model.Vec3
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Shared studio-grade color palette for all sculpted human silhouette preview cards.
 */
object SilhouettePalette {
    val CardSurface = Color(0xFF12141A)
    val CardBorder = Color(0xFF222630)
    val CardActiveBorder = Color(0xFF3B82F6)
    val FigureFront = Color(0xFFF8FAFC)
    val FigureBack = Color(0xFFD6DEE9)
    val OverlapOutline = Color(0xFF12151C)
    val FaceInk = Color(0xFF14171F)
    val MouthInterior = Color(0xFF1E222D)
    val TongueWarm = Color(0xFFD96B78)
    val GroundShadow = Color(0x46000000)
}

/**
 * Gesture styles for sculpted hands/palms so Talking, Namaskar, Fist, Pointing, and Carrying
 * read instantaneously on both Full-Body cards and Hand Part cards.
 */
enum class HandGestureStyle {
    RELAXED,
    OPEN_TALK,
    FIST,
    POINTING,
    NAMASKAR,
    GRIP_HOLD
}

/**
 * Pre-allocated reusable Path pool scoped to each visible Compose grid card (`remember { SilhouettePathPool() }`).
 * Guarantees ZERO Path allocations inside `Canvas` draw passes for silky 60fps scrolling.
 */
class SilhouettePathPool {
    val limb = Path()
    val torso = Path()
    val head = Path()
    val hair = Path()
    val detail = Path()
    val face = Path()
}

/**
 * Classifies a preset/animation ID & name into the most expressive sculpted hand silhouette.
 */
fun resolveHandGesture(id: String, name: String): HandGestureStyle {
    val key = "$id $name".lowercase()
    return when {
        key.contains("namaskar") || key.contains("pray") || key.contains("pranam") ||
            key.contains("begging") || key.contains("pleading") -> HandGestureStyle.NAMASKAR
        key.contains("point") || key.contains("scold") || key.contains("finger") ||
            key.contains("idea") || key.contains("wag") -> HandGestureStyle.POINTING
        key.contains("fight") || key.contains("angry") || key.contains("punch") ||
            key.contains("box") || key.contains("hammer") || key.contains("cheer") ||
            key.contains("victory") || key.contains("shield") -> HandGestureStyle.FIST
        key.contains("hold") || key.contains("carry") || key.contains("bori") ||
            key.contains("matka") || key.contains("chai") || key.contains("tea") ||
            key.contains("drink") || key.contains("lantern") || key.contains("umbrella") ||
            key.contains("sword") || key.contains("bow") || key.contains("rope") ||
            key.contains("book") || key.contains("laptop") || key.contains("jhadu") ||
            key.contains("sweep") || key.contains("drive") || key.contains("bicycle") ||
            key.contains("motorcycle") || key.contains("horse") || key.contains("water") ||
            key.contains("phone") || key.contains("plate") || key.contains("food") -> HandGestureStyle.GRIP_HOLD
        key.contains("talk") || key.contains("wave") || key.contains("bye") ||
            key.contains("clap") || key.contains("salute") || key.contains("stop") ||
            key.contains("shrug") || key.contains("facepalm") || key.contains("ashirwaad") ||
            key.contains("bless") || key.contains("dance") || key.contains("laugh") -> HandGestureStyle.OPEN_TALK
        else -> HandGestureStyle.RELAXED
    }
}

// =================================================================================================
// 1. FULL-BODY 5-ANGLE SCULPTED HUMAN SILHOUETTE RENDERER (166 Full-Body Animations)
// =================================================================================================

/**
 * Renders a depth-sorted 3D projected humanoid pose as a refined, anatomically sculpted white human
 * silhouette (~1:6.5 head-to-body proportion, sloped-shoulder kurta/tunic, tapered sleeves/trousers,
 * sculpted shoes, gesturing hands, wavy hair crown, perspective ears, and crisp dark overlap contours).
 * Zero allocations per frame.
 */
fun DrawScope.drawSculptedFullBodySilhouette(
    b: FullBodySilhouetteProjector.SilhouetteBuffer,
    spec: FullBodyAnimationSpec,
    pool: SilhouettePathPool
) {
    val cx = size.width * 0.5f
    val cy = size.height * 0.53f
    val scale = minOf(size.width, size.height) * 0.44f
    val outlinePx = 1.25.dp.toPx().coerceIn(1.2f, 3.0f)
    val gesture = resolveHandGesture(spec.id, spec.name)

    fun px(idx: Int): Float = cx + b.sx[idx] * scale
    fun py(idx: Int): Float = cy + b.sy[idx] * scale

    // Soft grounded shadow ellipse anchored under lowest contact point
    var maxFootY = py(FullBodySilhouetteProjector.J_L_ANKLE)
    val rAnkY = py(FullBodySilhouetteProjector.J_R_ANKLE)
    if (rAnkY > maxFootY) maxFootY = rAnkY
    val lToeY = py(FullBodySilhouetteProjector.J_L_TOE)
    if (lToeY > maxFootY) maxFootY = lToeY
    val rToeY = py(FullBodySilhouetteProjector.J_R_TOE)
    if (rToeY > maxFootY) maxFootY = rToeY
    val pelY = py(FullBodySilhouetteProjector.J_PELVIS)
    if (pelY + scale * 0.22f > maxFootY) maxFootY = pelY + scale * 0.22f
    val groundY = (maxFootY + scale * 0.045f).coerceIn(cy + scale * 0.34f, size.height - 4f)
    drawOval(
        color = SilhouettePalette.GroundShadow,
        topLeft = Offset(cx - scale * 0.48f, groundY - 4.2f),
        size = Size(scale * 0.96f, 8.5f)
    )

    // Anatomical limb half-widths scaled cleanly to ~1:6.5 figure proportions
    val thighTopR = (scale * 0.098f).coerceIn(2.6f, 7.2f)
    val kneeR = (scale * 0.072f).coerceIn(2.0f, 5.4f)
    val ankleR = (scale * 0.048f).coerceIn(1.5f, 3.8f)
    val shoulderArmR = (scale * 0.076f).coerceIn(2.2f, 5.8f)
    val elbowR = (scale * 0.058f).coerceIn(1.8f, 4.5f)
    val wristR = (scale * 0.042f).coerceIn(1.4f, 3.4f)
    val torsoDepth = b.segDepth[FullBodySilhouetteProjector.SEG_TORSO]

    // Draw all 12 body segments in strict 3D back-to-front painter's order
    for (k in 0 until FullBodySilhouetteProjector.SEGMENT_COUNT) {
        val seg = b.segOrder[k]
        val depth = b.segDepth[seg]
        val isBack = depth < torsoDepth - 0.035f
        val fill = if (isBack) SilhouettePalette.FigureBack else SilhouettePalette.FigureFront
        val drawContour = !isBack || seg == FullBodySilhouetteProjector.SEG_TORSO || seg == FullBodySilhouetteProjector.SEG_HEAD

        when (seg) {
            FullBodySilhouetteProjector.SEG_L_THIGH -> {
                drawSculptedLimbSegment(
                    path = pool.limb,
                    ax = px(FullBodySilhouetteProjector.J_L_HIP),
                    ay = py(FullBodySilhouetteProjector.J_L_HIP),
                    bx = px(FullBodySilhouetteProjector.J_L_KNEE),
                    by = py(FullBodySilhouetteProjector.J_L_KNEE),
                    rStart = thighTopR,
                    rEnd = kneeR,
                    curveBulge = 0.08f,
                    fill = fill,
                    outlinePx = if (drawContour) outlinePx else outlinePx * 0.65f
                )
            }
            FullBodySilhouetteProjector.SEG_L_SHIN -> {
                drawSculptedLimbSegment(
                    path = pool.limb,
                    ax = px(FullBodySilhouetteProjector.J_L_KNEE),
                    ay = py(FullBodySilhouetteProjector.J_L_KNEE),
                    bx = px(FullBodySilhouetteProjector.J_L_ANKLE),
                    by = py(FullBodySilhouetteProjector.J_L_ANKLE),
                    rStart = kneeR * 0.96f,
                    rEnd = ankleR,
                    curveBulge = 0.14f,
                    fill = fill,
                    outlinePx = if (drawContour) outlinePx else outlinePx * 0.65f
                )
            }
            FullBodySilhouetteProjector.SEG_L_FOOT -> {
                drawSculptedShoe(
                    path = pool.detail,
                    ankleX = px(FullBodySilhouetteProjector.J_L_ANKLE),
                    ankleY = py(FullBodySilhouetteProjector.J_L_ANKLE),
                    toeX = px(FullBodySilhouetteProjector.J_L_TOE),
                    toeY = py(FullBodySilhouetteProjector.J_L_TOE),
                    footScale = ankleR * 1.32f,
                    fill = fill,
                    outlinePx = outlinePx * 0.85f
                )
            }
            FullBodySilhouetteProjector.SEG_R_THIGH -> {
                drawSculptedLimbSegment(
                    path = pool.limb,
                    ax = px(FullBodySilhouetteProjector.J_R_HIP),
                    ay = py(FullBodySilhouetteProjector.J_R_HIP),
                    bx = px(FullBodySilhouetteProjector.J_R_KNEE),
                    by = py(FullBodySilhouetteProjector.J_R_KNEE),
                    rStart = thighTopR,
                    rEnd = kneeR,
                    curveBulge = -0.08f,
                    fill = fill,
                    outlinePx = if (drawContour) outlinePx else outlinePx * 0.65f
                )
            }
            FullBodySilhouetteProjector.SEG_R_SHIN -> {
                drawSculptedLimbSegment(
                    path = pool.limb,
                    ax = px(FullBodySilhouetteProjector.J_R_KNEE),
                    ay = py(FullBodySilhouetteProjector.J_R_KNEE),
                    bx = px(FullBodySilhouetteProjector.J_R_ANKLE),
                    by = py(FullBodySilhouetteProjector.J_R_ANKLE),
                    rStart = kneeR * 0.96f,
                    rEnd = ankleR,
                    curveBulge = -0.14f,
                    fill = fill,
                    outlinePx = if (drawContour) outlinePx else outlinePx * 0.65f
                )
            }
            FullBodySilhouetteProjector.SEG_R_FOOT -> {
                drawSculptedShoe(
                    path = pool.detail,
                    ankleX = px(FullBodySilhouetteProjector.J_R_ANKLE),
                    ankleY = py(FullBodySilhouetteProjector.J_R_ANKLE),
                    toeX = px(FullBodySilhouetteProjector.J_R_TOE),
                    toeY = py(FullBodySilhouetteProjector.J_R_TOE),
                    footScale = ankleR * 1.32f,
                    fill = fill,
                    outlinePx = outlinePx * 0.85f
                )
            }
            FullBodySilhouetteProjector.SEG_TORSO -> {
                drawSculptedKurtaTorso(
                    pool = pool,
                    lShX = px(FullBodySilhouetteProjector.J_L_SHOULDER),
                    lShY = py(FullBodySilhouetteProjector.J_L_SHOULDER),
                    rShX = px(FullBodySilhouetteProjector.J_R_SHOULDER),
                    rShY = py(FullBodySilhouetteProjector.J_R_SHOULDER),
                    lHpX = px(FullBodySilhouetteProjector.J_L_HIP),
                    lHpY = py(FullBodySilhouetteProjector.J_L_HIP),
                    rHpX = px(FullBodySilhouetteProjector.J_R_HIP),
                    rHpY = py(FullBodySilhouetteProjector.J_R_HIP),
                    neckX = px(FullBodySilhouetteProjector.J_NECK),
                    neckY = py(FullBodySilhouetteProjector.J_NECK),
                    headX = px(FullBodySilhouetteProjector.J_HEAD),
                    headY = py(FullBodySilhouetteProjector.J_HEAD),
                    pelX = px(FullBodySilhouetteProjector.J_PELVIS),
                    pelY = py(FullBodySilhouetteProjector.J_PELVIS),
                    scale = scale,
                    headRightX = b.headRightX,
                    outlinePx = outlinePx
                )
            }
            FullBodySilhouetteProjector.SEG_HEAD -> {
                val hx = px(FullBodySilhouetteProjector.J_HEAD)
                val hy = py(FullBodySilhouetteProjector.J_HEAD)
                val hr = (b.headRadiusNorm * scale).coerceIn(4.8f, 12.2f)
                drawSculptedFullBodyHead(
                    pool = pool,
                    cx = hx,
                    cy = hy,
                    r = hr,
                    facingZ = b.headFacingZ,
                    rightX = b.headRightX,
                    tiltDeg = b.headTiltDeg,
                    blinkAmount = b.blinkAmount,
                    mouthOpen = b.mouthOpen,
                    mouthSmile = b.mouthSmile,
                    browTilt = b.browTilt,
                    browRaise = b.browRaise,
                    eyeWide = b.eyeWide,
                    outlinePx = outlinePx * 0.9f
                )
            }
            FullBodySilhouetteProjector.SEG_L_UPPER_ARM -> {
                drawSculptedLimbSegment(
                    path = pool.limb,
                    ax = px(FullBodySilhouetteProjector.J_L_SHOULDER),
                    ay = py(FullBodySilhouetteProjector.J_L_SHOULDER),
                    bx = px(FullBodySilhouetteProjector.J_L_ELBOW),
                    by = py(FullBodySilhouetteProjector.J_L_ELBOW),
                    rStart = shoulderArmR,
                    rEnd = elbowR,
                    curveBulge = 0.06f,
                    fill = fill,
                    outlinePx = outlinePx
                )
            }
            FullBodySilhouetteProjector.SEG_L_FOREARM -> {
                val ex = px(FullBodySilhouetteProjector.J_L_ELBOW)
                val ey = py(FullBodySilhouetteProjector.J_L_ELBOW)
                val wx = px(FullBodySilhouetteProjector.J_L_WRIST)
                val wy = py(FullBodySilhouetteProjector.J_L_WRIST)
                drawSculptedLimbSegment(
                    path = pool.limb,
                    ax = ex,
                    ay = ey,
                    bx = wx,
                    by = wy,
                    rStart = elbowR * 0.95f,
                    rEnd = wristR,
                    curveBulge = 0.05f,
                    fill = fill,
                    outlinePx = outlinePx
                )
                drawSculptedHand(
                    path = pool.detail,
                    elbowX = ex,
                    elbowY = ey,
                    wristX = wx,
                    wristY = wy,
                    handScale = wristR * 1.45f,
                    sideSign = -1f,
                    gesture = gesture,
                    fill = fill,
                    outlinePx = outlinePx * 0.85f
                )
            }
            FullBodySilhouetteProjector.SEG_R_UPPER_ARM -> {
                drawSculptedLimbSegment(
                    path = pool.limb,
                    ax = px(FullBodySilhouetteProjector.J_R_SHOULDER),
                    ay = py(FullBodySilhouetteProjector.J_R_SHOULDER),
                    bx = px(FullBodySilhouetteProjector.J_R_ELBOW),
                    by = py(FullBodySilhouetteProjector.J_R_ELBOW),
                    rStart = shoulderArmR,
                    rEnd = elbowR,
                    curveBulge = -0.06f,
                    fill = fill,
                    outlinePx = outlinePx
                )
            }
            FullBodySilhouetteProjector.SEG_R_FOREARM -> {
                val ex = px(FullBodySilhouetteProjector.J_R_ELBOW)
                val ey = py(FullBodySilhouetteProjector.J_R_ELBOW)
                val wx = px(FullBodySilhouetteProjector.J_R_WRIST)
                val wy = py(FullBodySilhouetteProjector.J_R_WRIST)
                drawSculptedLimbSegment(
                    path = pool.limb,
                    ax = ex,
                    ay = ey,
                    bx = wx,
                    by = wy,
                    rStart = elbowR * 0.95f,
                    rEnd = wristR,
                    curveBulge = -0.05f,
                    fill = fill,
                    outlinePx = outlinePx
                )
                drawSculptedHand(
                    path = pool.detail,
                    elbowX = ex,
                    elbowY = ey,
                    wristX = wx,
                    wristY = wy,
                    handScale = wristR * 1.45f,
                    sideSign = 1f,
                    gesture = gesture,
                    fill = fill,
                    outlinePx = outlinePx * 0.85f
                )
            }
        }
    }
}

/**
 * Draws a sculpted sloped-shoulder kurta/tunic torso that adapts seamlessly across FRONT (0°),
 * 3/4 FRONT (45°), SIDE (90°), 3/4 BACK (135°), and BACK (180°) viewing angles.
 */
private fun DrawScope.drawSculptedKurtaTorso(
    pool: SilhouettePathPool,
    lShX: Float,
    lShY: Float,
    rShX: Float,
    rShY: Float,
    lHpX: Float,
    lHpY: Float,
    rHpX: Float,
    rHpY: Float,
    neckX: Float,
    neckY: Float,
    headX: Float,
    headY: Float,
    pelX: Float,
    pelY: Float,
    scale: Float,
    headRightX: Float,
    outlinePx: Float
) {
    // Axis along torso (from pelvis toward neck) and perpendicular width axis
    val spDx = neckX - pelX
    val spDy = neckY - pelY
    val spLen = hypot(spDx, spDy).coerceAtLeast(1f)
    val upX = spDx / spLen
    val upY = spDy / spLen
    val rtX = -upY
    val rtY = upX

    // Determine projected shoulder span vs minimum natural side-profile chest depth
    val shSpan = hypot(rShX - lShX, rShY - lShY)
    val minSideHalfW = (scale * 0.135f).coerceIn(3.8f, 10.5f)
    val shHalfW = maxOf(shSpan * 0.56f, minSideHalfW)
    val waistHalfW = maxOf(shHalfW * 0.72f, minSideHalfW * 0.84f)
    val hemHalfW = maxOf(shHalfW * 0.88f, minSideHalfW * 0.98f)
    val collarHalfW = (scale * 0.068f).coerceIn(2.0f, 5.2f)

    // Subtle chest-forward / back-curve offset in SIDE & 3/4 views
    val profileSign = if (abs(headRightX) > 0.25f) (if (headRightX > 0f) 1f else -1f) else 0f
    val chestBias = profileSign * (1f - (shSpan / (scale * 0.42f)).coerceIn(0f, 1f)) * scale * 0.045f

    val shMidX = (lShX + rShX) * 0.5f
    val shMidY = (lShY + rShY) * 0.5f
    val waistX = pelX + upX * (spLen * 0.34f)
    val waistY = pelY + upY * (spLen * 0.34f)
    // Soft kurta/tunic hem extends gently past hip joint line
    val hemX = pelX - upX * (spLen * 0.18f)
    val hemY = pelY - upY * (spLen * 0.18f)

    // 1. Sculpted neck column bridging collar to head base
    val neckR = (scale * 0.056f).coerceIn(1.7f, 4.4f)
    drawSculptedLimbSegment(
        path = pool.limb,
        ax = neckX - upX * (spLen * 0.08f),
        ay = neckY - upY * (spLen * 0.08f),
        bx = headX,
        by = headY,
        rStart = neckR * 1.12f,
        rEnd = neckR * 0.88f,
        curveBulge = 0f,
        fill = SilhouettePalette.FigureFront,
        outlinePx = outlinePx * 0.75f
    )

    // 2. Sculpted sloped-shoulder kurta/tunic silhouette
    val p = pool.torso
    p.reset()
    val collarLX = neckX - rtX * collarHalfW
    val collarLY = neckY - rtY * collarHalfW
    val collarRX = neckX + rtX * collarHalfW
    val collarRY = neckY + rtY * collarHalfW

    val topShLX = shMidX - rtX * shHalfW + rtX * chestBias * 0.4f
    val topShLY = shMidY - rtY * shHalfW + rtY * chestBias * 0.4f
    val topShRX = shMidX + rtX * shHalfW + rtX * chestBias * 0.4f
    val topShRY = shMidY + rtY * shHalfW + rtY * chestBias * 0.4f

    val waistLX = waistX - rtX * waistHalfW
    val waistLY = waistY - rtY * waistHalfW
    val waistRX = waistX + rtX * waistHalfW
    val waistRY = waistY + rtY * waistHalfW

    val hemLX = hemX - rtX * hemHalfW
    val hemLY = hemY - rtY * hemHalfW
    val hemRX = hemX + rtX * hemHalfW
    val hemRY = hemY + rtY * hemHalfW

    p.moveTo(collarLX, collarLY)
    // Neckline dip
    p.quadraticTo(
        neckX - upX * (scale * 0.03f),
        neckY - upY * (scale * 0.03f),
        collarRX,
        collarRY
    )
    // Right sloped trapezius -> shoulder cap
    p.quadraticTo(
        (collarRX + topShRX) * 0.52f + upX * (scale * 0.025f),
        (collarRY + topShRY) * 0.52f + upY * (scale * 0.025f),
        topShRX,
        topShRY
    )
    // Right chest -> tapered waist -> soft tunic hem flare
    p.cubicTo(
        topShRX + rtX * (chestBias * 0.55f) - upX * (spLen * 0.28f),
        topShRY + rtY * (chestBias * 0.55f) - upY * (spLen * 0.28f),
        waistRX,
        waistRY,
        hemRX,
        hemRY
    )
    // Soft curved kurta bottom hem
    p.quadraticTo(
        hemX - upX * (scale * 0.045f),
        hemY - upY * (scale * 0.045f),
        hemLX,
        hemLY
    )
    // Left tunic hem -> tapered waist -> left shoulder cap
    p.cubicTo(
        waistLX,
        waistLY,
        topShLX - rtX * (chestBias * 0.35f) - upX * (spLen * 0.28f),
        topShLY - rtY * (chestBias * 0.35f) - upY * (spLen * 0.28f),
        topShLX,
        topShLY
    )
    // Left sloped trapezius -> collar
    p.quadraticTo(
        (collarLX + topShLX) * 0.52f + upX * (scale * 0.025f),
        (collarLY + topShLY) * 0.52f + upY * (scale * 0.025f),
        collarLX,
        collarLY
    )
    p.close()

    // Crisp dark separator outline behind & around torso/hem, then crisp white fill
    drawPath(
        path = p,
        color = SilhouettePalette.OverlapOutline,
        style = Stroke(width = outlinePx * 2f, join = StrokeJoin.Round, cap = StrokeCap.Round)
    )
    drawPath(path = p, color = SilhouettePalette.FigureFront)

    // Subtle trouser hip bridge so seated/wide stances never show a gap under the kurta hem
    val hipBridgeMidX = (lHpX + rHpX) * 0.5f
    val hipBridgeMidY = (lHpY + rHpY) * 0.5f
    drawLine(
        color = SilhouettePalette.FigureFront,
        start = Offset(lHpX, lHpY),
        end = Offset(rHpX, rHpY),
        strokeWidth = (scale * 0.09f).coerceIn(2.5f, 6.5f),
        cap = StrokeCap.Round
    )
    drawCircle(
        color = SilhouettePalette.FigureFront,
        radius = (scale * 0.055f).coerceIn(1.8f, 4.2f),
        center = Offset(hipBridgeMidX, hipBridgeMidY)
    )
}

/**
 * Draws the sculpted human head for Full-Body 5-angle cards:
 * tapered human jawline/chin, textured short wavy hair crown, perspective-accurate ears,
 * and subtle refined facial features ONLY on FRONT and 3/4 FRONT views.
 */
private fun DrawScope.drawSculptedFullBodyHead(
    pool: SilhouettePathPool,
    cx: Float,
    cy: Float,
    r: Float,
    facingZ: Float,
    rightX: Float,
    tiltDeg: Float,
    blinkAmount: Float,
    mouthOpen: Float,
    mouthSmile: Float,
    browTilt: Float,
    browRaise: Float,
    eyeWide: Float,
    outlinePx: Float
) {
    rotate(degrees = tiltDeg.coerceIn(-180f, 180f), pivot = Offset(cx, cy)) {
        val jawShiftX = rightX * r * 0.16f
        val frontness = abs(facingZ).coerceIn(0f, 1f)
        val widthFactor = 0.80f + 0.06f * frontness

        // 1. Perspective-accurate ears (both ears on FRONT/BACK; near ear prominently on SIDE/3-4)
        val earY = cy + r * 0.06f
        val earRx = r * 0.17f
        val earRy = r * 0.25f
        val showLeftEar = rightX >= -0.35f
        val showRightEar = rightX <= 0.35f
        if (showLeftEar) {
            val ex = cx - r * widthFactor * (0.94f - (rightX.coerceAtLeast(0f) * 0.42f))
            drawOval(
                color = SilhouettePalette.OverlapOutline,
                topLeft = Offset(ex - earRx - outlinePx * 0.6f, earY - earRy - outlinePx * 0.6f),
                size = Size(earRx * 2f + outlinePx * 1.2f, earRy * 2f + outlinePx * 1.2f)
            )
            drawOval(
                color = SilhouettePalette.FigureFront,
                topLeft = Offset(ex - earRx, earY - earRy),
                size = Size(earRx * 2f, earRy * 2f)
            )
        }
        if (showRightEar) {
            val ex = cx + r * widthFactor * (0.94f - ((-rightX).coerceAtLeast(0f) * 0.42f))
            drawOval(
                color = SilhouettePalette.OverlapOutline,
                topLeft = Offset(ex - earRx - outlinePx * 0.6f, earY - earRy - outlinePx * 0.6f),
                size = Size(earRx * 2f + outlinePx * 1.2f, earRy * 2f + outlinePx * 1.2f)
            )
            drawOval(
                color = SilhouettePalette.FigureFront,
                topLeft = Offset(ex - earRx, earY - earRy),
                size = Size(earRx * 2f, earRy * 2f)
            )
        }

        // 2. Sculpted human head contour (broad cranium -> smooth cheeks -> tapered jawline & chin)
        buildSculptedHeadContour(pool.head, cx, cy, r, widthFactor, jawShiftX)
        drawPath(
            path = pool.head,
            color = SilhouettePalette.OverlapOutline,
            style = Stroke(width = outlinePx * 1.8f, join = StrokeJoin.Round)
        )
        drawPath(path = pool.head, color = SilhouettePalette.FigureFront)

        // 3. Textured short wavy hair crown silhouette on top (never a bald egg)
        buildSculptedWavyHairCrown(pool.hair, cx, cy, r, widthFactor, rightX, isBackView = facingZ < -0.18f)
        drawPath(
            path = pool.hair,
            color = SilhouettePalette.OverlapOutline,
            style = Stroke(width = outlinePx * 1.3f, join = StrokeJoin.Round)
        )
        drawPath(path = pool.hair, color = SilhouettePalette.FigureFront)

        // 4. Refined subtle face details ONLY when facing toward viewer (FRONT & 3/4 FRONT)
        if (facingZ > 0.24f && r >= 5.2f) {
            val fx = cx + rightX * r * 0.34f
            val fy = cy + r * 0.04f
            val eyeSpread = r * 0.30f * facingZ.coerceIn(0.35f, 1f)
            val eyeY = fy - r * 0.03f
            val eyeW = (r * 0.135f * facingZ.coerceIn(0.45f, 1f)).coerceAtLeast(1.1f)
            val eyeH = (r * (0.115f + eyeWide * 0.045f)).coerceAtLeast(1.0f)

            // Refined mini eyebrows matching mood (Angry, Happy, Sad, Fear)
            val browY = eyeY - r * (0.21f + browRaise * 0.08f)
            val browHalf = eyeW * 1.25f
            val browDy = browTilt * r * 0.09f
            val browStroke = (r * 0.085f).coerceIn(0.95f, 2.0f)
            drawLine(
                color = SilhouettePalette.FaceInk,
                start = Offset(fx - eyeSpread - browHalf, browY + browDy),
                end = Offset(fx - eyeSpread + browHalf, browY - browDy),
                strokeWidth = browStroke,
                cap = StrokeCap.Round
            )
            drawLine(
                color = SilhouettePalette.FaceInk,
                start = Offset(fx + eyeSpread - browHalf, browY - browDy),
                end = Offset(fx + eyeSpread + browHalf, browY + browDy),
                strokeWidth = browStroke,
                cap = StrokeCap.Round
            )

            // Mini eyes (eyelid close on blink, crisp dark eye oval when open)
            if (blinkAmount > 0.55f) {
                val closeStroke = (r * 0.085f).coerceIn(0.95f, 1.8f)
                drawLine(
                    color = SilhouettePalette.FaceInk,
                    start = Offset(fx - eyeSpread - eyeW, eyeY),
                    end = Offset(fx - eyeSpread + eyeW, eyeY),
                    strokeWidth = closeStroke,
                    cap = StrokeCap.Round
                )
                drawLine(
                    color = SilhouettePalette.FaceInk,
                    start = Offset(fx + eyeSpread - eyeW, eyeY),
                    end = Offset(fx + eyeSpread + eyeW, eyeY),
                    strokeWidth = closeStroke,
                    cap = StrokeCap.Round
                )
            } else {
                val squash = (1f - blinkAmount * 0.7f).coerceIn(0.3f, 1f)
                drawOval(
                    color = SilhouettePalette.FaceInk,
                    topLeft = Offset(fx - eyeSpread - eyeW * 0.72f, eyeY - eyeH * squash * 0.72f),
                    size = Size(eyeW * 1.44f, eyeH * squash * 1.44f)
                )
                drawOval(
                    color = SilhouettePalette.FaceInk,
                    topLeft = Offset(fx + eyeSpread - eyeW * 0.72f, eyeY - eyeH * squash * 0.72f),
                    size = Size(eyeW * 1.44f, eyeH * squash * 1.44f)
                )
            }

            // Subtle refined mouth (never a giant cartoon ":)")
            val mouthY = fy + r * 0.42f
            val mouthHalfW = r * 0.22f * facingZ.coerceIn(0.4f, 1f)
            if (mouthOpen > 0.22f) {
                val mh = (r * (0.10f + mouthOpen * 0.20f)).coerceAtLeast(1.4f)
                drawOval(
                    color = SilhouettePalette.FaceInk,
                    topLeft = Offset(fx - mouthHalfW * 0.92f, mouthY - mh * 0.48f),
                    size = Size(mouthHalfW * 1.84f, mh)
                )
            } else {
                val curveDy = mouthSmile * r * 0.13f
                pool.face.reset()
                pool.face.moveTo(fx - mouthHalfW, mouthY - curveDy * 0.15f)
                pool.face.quadraticTo(fx, mouthY + curveDy, fx + mouthHalfW, mouthY - curveDy * 0.15f)
                drawPath(
                    path = pool.face,
                    color = SilhouettePalette.FaceInk,
                    style = Stroke(width = (r * 0.085f).coerceIn(0.95f, 1.8f), cap = StrokeCap.Round)
                )
            }
        }
    }
}

// =================================================================================================
// 2. ACTION CONTROL SHEET — EXPRESSIONS HEAD RENDERER (45 Modular Expressions)
// =================================================================================================

/**
 * Draws an expressive, studio-grade sculpted human cartoon head silhouette with textured short wavy
 * hair crown, symmetrical both ears, tapered jawline/chin, curved expressive eyebrows, detailed eyes
 * (upper eyelid arc, crisp iris/pupil + catchlight, lower lid, smooth Eyeblink, eyeWide boost),
 * subtle nose contour, and expressive lips/mouth. Zero per-frame Path allocations.
 */
fun DrawScope.drawSculptedExpressionHead(
    profile: FacialExpressionProfile,
    phase: Float,
    timeSec: Float,
    speakingMode: SpeakingMode,
    eyeblinkMode: EyeblinkMode,
    pool: SilhouettePathPool
) {
    val tau = (2.0 * PI).toFloat()
    val cycleF = ModularActionEngine.harmonicFreq(profile.cycleFreq)
    val shakeF = ModularActionEngine.harmonicFreq(profile.cycleFreq * 0.5f)
    val rollF = ModularActionEngine.harmonicFreq(profile.cycleFreq * 0.7f)
    val nod = profile.headPitchX + sin(phase * tau * cycleF) * profile.headNodAmp
    val yaw = profile.headYawY + sin(phase * tau * shakeF) * profile.headShakeAmp
    val roll = profile.headTiltZ + cos(phase * tau * rollF) * profile.headRollAmp

    val cx = size.width * 0.5f
    val cy = size.height * 0.54f
    val r = minOf(size.width, size.height) * 0.38f
    val yawNorm = (yaw / 50f).coerceIn(-0.48f, 0.48f)
    val pitchNorm = (nod / 38f).coerceIn(-0.42f, 0.42f)
    val shiftX = yawNorm * r * 0.38f
    val shiftY = pitchNorm * r * 0.28f
    val outlinePx = 1.15.dp.toPx().coerceIn(1.1f, 2.4f)

    val blink = ModularActionEngine.evaluateEyeblink(eyeblinkMode, timeSec)
    val (spkOpen, spkWidth) = ModularActionEngine.evaluateSpeaking(speakingMode, timeSec, phase)
    val exprPulse = if (profile.talkingPulse > 0.01f) (0.5f + 0.5f * sin(phase * tau * 3f)) * profile.talkingPulse else 0f
    val mouthOpen = when (speakingMode) {
        SpeakingMode.NO -> (profile.mouthOpenBase + exprPulse).coerceIn(0f, 1f)
        SpeakingMode.YES -> (profile.mouthOpenBase * 0.25f + spkOpen * 0.85f).coerceIn(0f, 1f)
        SpeakingMode.AUTO_LIP_SYNC -> (profile.mouthOpenBase * 0.3f + spkOpen * 0.78f).coerceIn(0f, 1f)
    }
    val mouthW = (profile.mouthWidth * spkWidth).coerceIn(0.55f, 1.32f)

    translate(left = shiftX * 0.32f, top = shiftY * 0.40f) {
        rotate(degrees = roll.coerceIn(-20f, 20f), pivot = Offset(cx, cy)) {
            val widthFactor = 0.83f

            // Subtle tapered neck base anchoring the portrait head cleanly
            val neckTopW = r * 0.30f
            val neckBotW = r * 0.36f
            pool.detail.reset()
            pool.detail.moveTo(cx - neckTopW, cy + r * 0.72f)
            pool.detail.lineTo(cx + neckTopW, cy + r * 0.72f)
            pool.detail.lineTo(cx + neckBotW, cy + r * 1.14f)
            pool.detail.quadraticTo(cx, cy + r * 1.22f, cx - neckBotW, cy + r * 1.14f)
            pool.detail.close()
            drawPath(pool.detail, color = SilhouettePalette.FigureBack)

            // 1. Symmetrical sculpted human ears with subtle inner ear crease
            val earY = cy + r * 0.05f
            val earRx = r * 0.17f
            val earRy = r * 0.25f
            for (side in -1..1 step 2) {
                val s = side.toFloat()
                val ex = cx + s * r * widthFactor * 0.96f
                drawOval(
                    color = SilhouettePalette.OverlapOutline,
                    topLeft = Offset(ex - earRx - outlinePx * 0.55f, earY - earRy - outlinePx * 0.55f),
                    size = Size(earRx * 2f + outlinePx * 1.1f, earRy * 2f + outlinePx * 1.1f)
                )
                drawOval(
                    color = SilhouettePalette.FigureFront,
                    topLeft = Offset(ex - earRx, earY - earRy),
                    size = Size(earRx * 2f, earRy * 2f)
                )
                // Inner ear helix ink cue
                pool.face.reset()
                pool.face.moveTo(ex - s * earRx * 0.25f, earY - earRy * 0.40f)
                pool.face.quadraticTo(ex + s * earRx * 0.35f, earY, ex - s * earRx * 0.15f, earY + earRy * 0.38f)
                drawPath(
                    path = pool.face,
                    color = SilhouettePalette.FaceInk.copy(alpha = 0.38f),
                    style = Stroke(width = (r * 0.048f).coerceAtLeast(0.85f), cap = StrokeCap.Round)
                )
            }

            // 2. Sculpted human head silhouette with tapered cheeks & jawline/chin
            buildSculptedHeadContour(pool.head, cx, cy, r, widthFactor, yawNorm * r * 0.14f)
            drawPath(
                path = pool.head,
                color = SilhouettePalette.OverlapOutline,
                style = Stroke(width = outlinePx * 1.5f, join = StrokeJoin.Round)
            )
            drawPath(path = pool.head, color = SilhouettePalette.FigureFront)

            // 3. Textured short wavy hair crown silhouette (hugging temples + organic wave tufts)
            buildSculptedWavyHairCrown(pool.hair, cx, cy, r, widthFactor, yawNorm * 0.65f, isBackView = false)
            drawPath(
                path = pool.hair,
                color = SilhouettePalette.OverlapOutline,
                style = Stroke(width = outlinePx * 1.2f, join = StrokeJoin.Round)
            )
            drawPath(path = pool.hair, color = SilhouettePalette.FigureFront)
            // Subtle crisp hairline wave groove separating hair crown from forehead
            pool.face.reset()
            pool.face.moveTo(cx - r * widthFactor * 0.80f, cy - r * 0.44f)
            pool.face.cubicTo(
                cx - r * 0.28f, cy - r * 0.60f,
                cx + r * 0.18f, cy - r * 0.46f,
                cx + r * widthFactor * 0.80f, cy - r * 0.45f
            )
            drawPath(
                path = pool.face,
                color = SilhouettePalette.FaceInk.copy(alpha = 0.24f),
                style = Stroke(width = (r * 0.048f).coerceAtLeast(0.9f), cap = StrokeCap.Round)
            )

            // 4. Refined Facial Art (#14171F) on crisp white face
            val fx = cx + shiftX * 0.68f
            val fy = cy + shiftY * 0.56f
            val eyeSpacing = r * 0.33f
            val eyeY = fy + r * 0.01f

            // 4a. Sculpted arched eyebrows (curved and angled for Angry, Happy, Sad, Doubt, Fear, Fed Up)
            val browY = eyeY - r * (0.24f + profile.browRaise * 0.10f)
            val browHalf = r * 0.19f
            val browTiltDy = profile.browTilt * r * 0.105f
            val browArch = (0.075f + profile.browRaise * 0.055f - profile.browTilt * 0.03f) * r
            val browStroke = (r * 0.095f).coerceIn(1.5f, 3.2f)

            // Left brow
            pool.face.reset()
            pool.face.moveTo(fx - eyeSpacing - browHalf, browY + browTiltDy + r * 0.02f)
            pool.face.quadraticTo(
                fx - eyeSpacing,
                browY - browArch,
                fx - eyeSpacing + browHalf,
                browY - browTiltDy
            )
            drawPath(pool.face, color = SilhouettePalette.FaceInk, style = Stroke(width = browStroke, cap = StrokeCap.Round))

            // Right brow
            pool.face.reset()
            pool.face.moveTo(fx + eyeSpacing - browHalf, browY - browTiltDy)
            pool.face.quadraticTo(
                fx + eyeSpacing,
                browY - browArch,
                fx + eyeSpacing + browHalf,
                browY + browTiltDy + r * 0.02f
            )
            drawPath(pool.face, color = SilhouettePalette.FaceInk, style = Stroke(width = browStroke, cap = StrokeCap.Round))

            // 4b. Detailed Eyes: upper eyelid arc, iris/pupil + catchlight, subtle lower lid, smooth Eyeblink, eyeWide
            val glanceX = profile.eyeLookX * r * 0.085f
            val glanceY = -profile.eyeLookY * r * 0.055f
            val eyeHalfW = r * (0.145f + profile.eyeWide * 0.035f)
            val eyeHalfH = r * (0.118f + profile.eyeWide * 0.055f)
            val closedFactor = maxOf(blink, profile.eyeSquint * 0.72f).coerceIn(0f, 1f)
            val lidStroke = (r * 0.082f).coerceIn(1.3f, 2.5f)

            for (side in -1..1 step 2) {
                val ex = fx + side * eyeSpacing
                val ey = eyeY
                if (closedFactor > 0.64f) {
                    // Smooth curved eyelid blink / happy squint arc
                    val arcDir = if (profile.mouthSmile > 0.25f) -1f else 1f
                    pool.face.reset()
                    pool.face.moveTo(ex - eyeHalfW * 1.05f, ey)
                    pool.face.quadraticTo(ex, ey + arcDir * eyeHalfH * 0.95f, ex + eyeHalfW * 1.05f, ey)
                    drawPath(pool.face, color = SilhouettePalette.FaceInk, style = Stroke(width = lidStroke, cap = StrokeCap.Round))
                } else {
                    val openY = (1f - closedFactor * 0.72f).coerceIn(0.28f, 1f)
                    val curH = eyeHalfH * openY
                    // Crisp white sclera when wide-eyed (Fear / Idea) with subtle upper+lower lid framing
                    if (profile.eyeWide > 0.35f) {
                        drawOval(
                            color = Color.White,
                            topLeft = Offset(ex - eyeHalfW, ey - curH),
                            size = Size(eyeHalfW * 2f, curH * 2f)
                        )
                    }
                    // Upper eyelid arc (thicker studio ink line)
                    pool.face.reset()
                    pool.face.moveTo(ex - eyeHalfW * 1.06f, ey + curH * 0.15f)
                    pool.face.quadraticTo(ex, ey - curH * 1.25f, ex + eyeHalfW * 1.06f, ey + curH * 0.15f)
                    drawPath(pool.face, color = SilhouettePalette.FaceInk, style = Stroke(width = lidStroke, cap = StrokeCap.Round))

                    // Subtle lower eyelid contour
                    pool.face.reset()
                    pool.face.moveTo(ex - eyeHalfW * 0.78f, ey + curH * 0.55f)
                    pool.face.quadraticTo(ex, ey + curH * 1.02f, ex + eyeHalfW * 0.78f, ey + curH * 0.55f)
                    drawPath(
                        pool.face,
                        color = SilhouettePalette.FaceInk.copy(alpha = 0.45f),
                        style = Stroke(width = (lidStroke * 0.58f).coerceAtLeast(0.8f), cap = StrokeCap.Round)
                    )

                    // Crisp iris/pupil centered with glance direction + micro catchlight sparkle
                    val irisR = (minOf(eyeHalfW * 0.62f, curH * 0.86f) * (1f - profile.eyeWide * 0.14f)).coerceAtLeast(1.4f)
                    val pxCenter = ex + glanceX * 0.65f
                    val pyCenter = ey + glanceY * 0.65f + curH * 0.05f
                    drawCircle(
                        color = SilhouettePalette.FaceInk,
                        radius = irisR,
                        center = Offset(pxCenter, pyCenter)
                    )
                    if (irisR >= 1.9f) {
                        drawCircle(
                            color = Color.White,
                            radius = (irisR * 0.30f).coerceAtLeast(0.65f),
                            center = Offset(pxCenter - irisR * 0.28f, pyCenter - irisR * 0.28f)
                        )
                    }
                }
            }

            // 4c. Subtle nose bridge & tip contour
            val noseTopY = eyeY + r * 0.08f
            val noseBotY = fy + r * 0.27f
            val noseShift = yawNorm * r * 0.10f
            pool.face.reset()
            pool.face.moveTo(fx + noseShift * 0.4f, noseTopY)
            pool.face.quadraticTo(
                fx + noseShift + r * 0.055f,
                (noseTopY + noseBotY) * 0.55f,
                fx + noseShift * 0.6f - r * 0.025f,
                noseBotY
            )
            drawPath(
                path = pool.face,
                color = SilhouettePalette.FaceInk.copy(alpha = 0.52f),
                style = Stroke(width = (r * 0.055f).coerceAtLeast(0.95f), cap = StrokeCap.Round)
            )

            // 4d. Expressive sculpted mouth (upper/lower lip contours, dark interior, teeth/tongue highlights)
            val my = fy + r * 0.49f
            val mHalfW = r * 0.25f * mouthW
            val lipStroke = (r * 0.075f).coerceIn(1.2f, 2.3f)

            if (mouthOpen > 0.12f) {
                val mh = r * (0.11f + mouthOpen * 0.30f)
                val cornerLift = profile.mouthSmile * r * 0.085f
                pool.face.reset()
                // Upper lip arc
                pool.face.moveTo(fx - mHalfW, my - cornerLift)
                pool.face.quadraticTo(fx, my - mh * 0.58f + cornerLift * 0.35f, fx + mHalfW, my - cornerLift)
                // Lower lip arc
                pool.face.quadraticTo(fx, my + mh * 0.85f + cornerLift * 0.2f, fx - mHalfW, my - cornerLift)
                pool.face.close()

                drawPath(pool.face, color = SilhouettePalette.MouthInterior)

                // Subtle upper-teeth white highlight bar for open laugh / talk / angry shout
                if (mouthOpen > 0.24f && mh >= 3.2f) {
                    val teethW = mHalfW * 1.24f
                    val teethH = (mh * 0.24f).coerceIn(1.1f, 3.0f)
                    drawOval(
                        color = SilhouettePalette.FigureFront,
                        topLeft = Offset(fx - teethW * 0.5f, my - mh * 0.34f),
                        size = Size(teethW, teethH)
                    )
                }
                // Warm tongue highlight inside open happy/laughing/talking mouth
                if (mouthOpen > 0.30f && profile.mouthSmile > 0.05f && mh >= 3.6f) {
                    drawOval(
                        color = SilhouettePalette.TongueWarm,
                        topLeft = Offset(fx - mHalfW * 0.48f, my + mh * 0.10f),
                        size = Size(mHalfW * 0.96f, mh * 0.32f)
                    )
                }
                // Crisp outer lip contour
                drawPath(
                    pool.face,
                    color = SilhouettePalette.FaceInk,
                    style = Stroke(width = lipStroke * 0.85f, join = StrokeJoin.Round, cap = StrokeCap.Round)
                )
            } else {
                val curveOffset = profile.mouthSmile * r * 0.21f
                pool.face.reset()
                pool.face.moveTo(fx - mHalfW, my - curveOffset * 0.22f)
                pool.face.quadraticTo(fx, my + curveOffset, fx + mHalfW, my - curveOffset * 0.22f)
                drawPath(
                    path = pool.face,
                    color = SilhouettePalette.FaceInk,
                    style = Stroke(width = lipStroke, cap = StrokeCap.Round)
                )
                // Subtle lower lip shadow accent directly beneath center
                val lowerLipW = mHalfW * 0.46f
                val lowerLipY = my + curveOffset * 0.45f + r * 0.095f
                drawLine(
                    color = SilhouettePalette.FaceInk.copy(alpha = 0.36f),
                    start = Offset(fx - lowerLipW, lowerLipY),
                    end = Offset(fx + lowerLipW, lowerLipY),
                    strokeWidth = (lipStroke * 0.65f).coerceAtLeast(0.85f),
                    cap = StrokeCap.Round
                )
            }
        }
    }
}

// =================================================================================================
// 3. ACTION CONTROL SHEET — SCULPTED HAND PARTS RENDERER (83 Hand Parts)
// =================================================================================================

/**
 * Renders paired anatomically sculpted white arms/sleeves, wrist cuffs, and gesturing hands/palms
 * projected from the preset's 3D bone curves. Replaces thin wire sticks completely, with dark overlap
 * contours whenever arms cross in front of each other.
 */
fun DrawScope.drawSculptedHandPart(
    preset: ModularPreset,
    phase: Float,
    pool: SilhouettePathPool
) {
    val lUpper = preset.boneCurves["l_upper_arm"]?.let { ModularActionEngine.evaluateCurve(it, phase) } ?: Vec3.ZERO
    val lFore = preset.boneCurves["l_forearm"]?.let { ModularActionEngine.evaluateCurve(it, phase) } ?: Vec3.ZERO
    val rUpper = preset.boneCurves["r_upper_arm"]?.let { ModularActionEngine.evaluateCurve(it, phase) } ?: Vec3.ZERO
    val rFore = preset.boneCurves["r_forearm"]?.let { ModularActionEngine.evaluateCurve(it, phase) } ?: Vec3.ZERO

    val cx = size.width * 0.5f
    val cy = size.height * 0.39f
    val unit = minOf(size.width, size.height) * 0.35f
    val shoulderSpan = unit * 0.68f
    val upperLen = unit * 0.94f
    val foreLen = unit * 0.86f
    val upperR = (unit * 0.23f).coerceIn(3.4f, 6.8f)
    val elbowR = (unit * 0.18f).coerceIn(2.8f, 5.4f)
    val wristR = (unit * 0.135f).coerceIn(2.2f, 4.2f)
    val outlinePx = 1.25.dp.toPx().coerceIn(1.3f, 2.8f)
    val gesture = resolveHandGesture(preset.id, preset.name)

    // Subtle dark-tinted shoulder silhouette bridge so the floating sleeves feel anchored to a torso
    val shY = cy - unit * 0.10f
    pool.torso.reset()
    pool.torso.moveTo(cx - shoulderSpan * 1.15f, shY + upperR * 0.5f)
    pool.torso.quadraticTo(cx, shY - upperR * 1.1f, cx + shoulderSpan * 1.15f, shY + upperR * 0.5f)
    pool.torso.lineTo(cx + shoulderSpan * 0.88f, shY + unit * 0.72f)
    pool.torso.quadraticTo(cx, shY + unit * 0.82f, cx - shoulderSpan * 0.88f, shY + unit * 0.72f)
    pool.torso.close()
    drawPath(pool.torso, color = Color(0xFF1B1F29))

    // Project both arms to compute natural 3D depth order
    val lUDir = rotateDownVec(lUpper)
    val lFDir = rotateDownVec(lUpper + lFore)
    val rUDir = rotateDownVec(rUpper)
    val rFDir = rotateDownVec(rUpper + rFore)

    val lDepth = lUDir.z + lFDir.z
    val rDepth = rUDir.z + rFDir.z
    val drawRightFirst = rDepth < lDepth

    fun paintArm(side: Float, uDir: Vec3, fDir: Vec3, isFront: Boolean) {
        val fill = if (isFront) SilhouettePalette.FigureFront else SilhouettePalette.FigureBack
        val sx = cx + side * shoulderSpan
        val sy = shY
        val ex = sx + (uDir.x * 0.92f + uDir.z * 0.42f * -side) * upperLen
        val ey = sy - (uDir.y * 0.94f - uDir.z * 0.14f) * upperLen
        val wx = ex + (fDir.x * 0.92f + fDir.z * 0.46f * -side) * foreLen
        val wy = ey - (fDir.y * 0.94f - fDir.z * 0.16f) * foreLen

        // 1. Sculpted tapered upper-arm sleeve
        drawSculptedLimbSegment(
            path = pool.limb,
            ax = sx,
            ay = sy,
            bx = ex,
            by = ey,
            rStart = upperR,
            rEnd = elbowR,
            curveBulge = -side * 0.08f,
            fill = fill,
            outlinePx = outlinePx
        )
        // 2. Contoured tapered forearm
        drawSculptedLimbSegment(
            path = pool.limb,
            ax = ex,
            ay = ey,
            bx = wx,
            by = wy,
            rStart = elbowR * 0.96f,
            rEnd = wristR,
            curveBulge = -side * 0.06f,
            fill = fill,
            outlinePx = outlinePx
        )
        // 3. Subtle wrist cuff crease line for studio clothing clarity
        val fdx = wx - ex
        val fdy = wy - ey
        val flen = hypot(fdx, fdy).coerceAtLeast(1f)
        val cuffX = wx - (fdx / flen) * (wristR * 0.65f)
        val cuffY = wy - (fdy / flen) * (wristR * 0.65f)
        val perpX = -fdy / flen
        val perpY = fdx / flen
        drawLine(
            color = SilhouettePalette.OverlapOutline.copy(alpha = 0.55f),
            start = Offset(cuffX - perpX * wristR * 0.85f, cuffY - perpY * wristR * 0.85f),
            end = Offset(cuffX + perpX * wristR * 0.85f, cuffY + perpY * wristR * 0.85f),
            strokeWidth = (outlinePx * 0.65f).coerceAtLeast(1f),
            cap = StrokeCap.Round
        )
        // 4. Anatomically clear gesturing palm & fingers
        drawSculptedHand(
            path = pool.detail,
            elbowX = ex,
            elbowY = ey,
            wristX = wx,
            wristY = wy,
            handScale = wristR * 1.55f,
            sideSign = side,
            gesture = gesture,
            fill = fill,
            outlinePx = outlinePx * 0.9f
        )
    }

    if (drawRightFirst) {
        paintArm(1f, rUDir, rFDir, isFront = false)
        paintArm(-1f, lUDir, lFDir, isFront = true)
    } else {
        paintArm(-1f, lUDir, lFDir, isFront = false)
        paintArm(1f, rUDir, rFDir, isFront = true)
    }
}

// =================================================================================================
// 4. ACTION CONTROL SHEET — SCULPTED LEG PARTS RENDERER (31 Leg Parts)
// =================================================================================================

/**
 * Renders solid filled white anatomically sculpted thighs, contoured trouser calves, and distinct
 * angled shoes with crisp dark overlap contours wherever front and back legs cross — completely
 * eliminating thin stick-figure X-intersections.
 */
fun DrawScope.drawSculptedLegPart(
    preset: ModularPreset,
    phase: Float,
    pool: SilhouettePathPool
) {
    val lThigh = preset.boneCurves["l_thigh"]?.let { ModularActionEngine.evaluateCurve(it, phase) } ?: Vec3.ZERO
    val lShin = preset.boneCurves["l_shin"]?.let { ModularActionEngine.evaluateCurve(it, phase) } ?: Vec3.ZERO
    val rThigh = preset.boneCurves["r_thigh"]?.let { ModularActionEngine.evaluateCurve(it, phase) } ?: Vec3.ZERO
    val rShin = preset.boneCurves["r_shin"]?.let { ModularActionEngine.evaluateCurve(it, phase) } ?: Vec3.ZERO

    val tau = (2.0 * PI).toFloat()
    val bobHalfFreq = ModularActionEngine.harmonicFreq(preset.hipBobFreq * 0.5f)
    val bob = preset.hipOffsetY + abs(sin(phase * tau * bobHalfFreq)) * preset.hipBobAmp
    val sway = sin(phase * tau) * preset.hipSwayX

    val cx = size.width * 0.5f + sway * size.width * 0.28f
    val unit = minOf(size.width, size.height) * 0.31f
    val hipY = size.height * 0.21f - (bob.coerceIn(-0.42f, 0.42f)) * unit * 1.0f
    val hipSpan = unit * 0.38f
    val thighLen = unit * 1.04f
    val shinLen = unit * 0.98f

    val thighTopR = (unit * 0.275f).coerceIn(4.2f, 8.2f)
    val kneeR = (unit * 0.205f).coerceIn(3.2f, 6.2f)
    val ankleR = (unit * 0.140f).coerceIn(2.4f, 4.4f)
    val outlinePx = 1.3.dp.toPx().coerceIn(1.4f, 3.0f)

    // Soft grounded shadow ellipse beneath feet
    val groundY = size.height * 0.91f
    drawOval(
        color = SilhouettePalette.GroundShadow,
        topLeft = Offset(cx - unit * 1.05f, groundY - 3.5f),
        size = Size(unit * 2.10f, 7.2f)
    )

    // Subtle contoured trouser-waist pelvis anchor at top
    pool.torso.reset()
    val pelvisW = hipSpan + thighTopR * 0.92f
    pool.torso.moveTo(cx - pelvisW * 0.88f, hipY - thighTopR * 0.82f)
    pool.torso.lineTo(cx + pelvisW * 0.88f, hipY - thighTopR * 0.82f)
    pool.torso.quadraticTo(cx + pelvisW, hipY + thighTopR * 0.18f, cx + hipSpan, hipY + thighTopR * 0.42f)
    pool.torso.quadraticTo(cx, hipY + thighTopR * 0.65f, cx - hipSpan, hipY + thighTopR * 0.42f)
    pool.torso.quadraticTo(cx - pelvisW, hipY + thighTopR * 0.18f, cx - pelvisW * 0.88f, hipY - thighTopR * 0.82f)
    pool.torso.close()
    drawPath(
        pool.torso,
        color = SilhouettePalette.OverlapOutline,
        style = Stroke(width = outlinePx * 1.8f, join = StrokeJoin.Round)
    )
    drawPath(pool.torso, color = SilhouettePalette.FigureBack)

    val lTDir = rotateDownVec(lThigh)
    val lSDir = rotateDownVec(lThigh + lShin)
    val rTDir = rotateDownVec(rThigh)
    val rSDir = rotateDownVec(rThigh + rShin)

    // Natural 3/4 side-stride depth ordering: near leg always renders cleanly on top with crisp contour
    val lForwardScore = lTDir.z + lSDir.z
    val rForwardScore = rTDir.z + rSDir.z
    val rightIsFront = rForwardScore >= lForwardScore - 0.15f

    fun paintLeg(side: Float, tDir: Vec3, sDir: Vec3, isFront: Boolean) {
        val fill = if (isFront) SilhouettePalette.FigureFront else SilhouettePalette.FigureBack
        val hx = cx + side * hipSpan
        val hy = hipY

        // 3/4 stride projection so forward/back leg swing and wide stances both read vividly
        val kx = hx + (tDir.z * 0.84f + tDir.x * 0.48f) * thighLen
        val ky = hy - tDir.y * thighLen
        val ax = kx + (sDir.z * 0.84f + sDir.x * 0.48f) * shinLen
        val ay = ky - sDir.y * shinLen
        // Forward-pointing shoe direction following shin/stride angle
        val toeX = ax + unit * 0.42f + sDir.z * unit * 0.12f
        val toeY = ay + unit * 0.08f

        // 1. Sculpted tapered thigh/trouser upper leg
        drawSculptedLimbSegment(
            path = pool.limb,
            ax = hx,
            ay = hy,
            bx = kx,
            by = ky,
            rStart = thighTopR,
            rEnd = kneeR,
            curveBulge = 0.10f,
            fill = fill,
            outlinePx = outlinePx
        )
        // 2. Contoured calf/lower trouser leg
        drawSculptedLimbSegment(
            path = pool.limb,
            ax = kx,
            ay = ky,
            bx = ax,
            by = ay,
            rStart = kneeR * 0.96f,
            rEnd = ankleR,
            curveBulge = -0.14f,
            fill = fill,
            outlinePx = outlinePx
        )
        // 3. Sculpted angled shoe/foot
        drawSculptedShoe(
            path = pool.detail,
            ankleX = ax,
            ankleY = ay,
            toeX = toeX,
            toeY = toeY,
            footScale = ankleR * 1.42f,
            fill = fill,
            outlinePx = outlinePx * 0.9f
        )
    }

    if (rightIsFront) {
        paintLeg(-1f, lTDir, lSDir, isFront = false)
        paintLeg(1f, rTDir, rSDir, isFront = true)
    } else {
        paintLeg(1f, rTDir, rSDir, isFront = false)
        paintLeg(-1f, lTDir, lSDir, isFront = true)
    }
}

// =================================================================================================
// SHARED ZERO-ALLOCATION ANATOMICAL BEZIER PATH BUILDERS
// =================================================================================================

/**
 * Builds and paints an anatomically tapered, gently curved Bezier limb silhouette (thigh, calf,
 * upper-arm sleeve, or forearm) with a crisp dark separator outline (#12151C) so overlapping limbs
 * always separate cleanly against the torso or back limbs.
 */
private fun DrawScope.drawSculptedLimbSegment(
    path: Path,
    ax: Float,
    ay: Float,
    bx: Float,
    by: Float,
    rStart: Float,
    rEnd: Float,
    curveBulge: Float,
    fill: Color,
    outlinePx: Float
) {
    val dx = bx - ax
    val dy = by - ay
    val len = hypot(dx, dy)
    if (len < 0.75f) {
        val avgR = (rStart + rEnd) * 0.5f
        drawCircle(SilhouettePalette.OverlapOutline, radius = avgR + outlinePx, center = Offset(ax, ay))
        drawCircle(fill, radius = avgR, center = Offset(ax, ay))
        return
    }

    val ux = dx / len
    val uy = dy / len
    val nx = -uy
    val ny = ux

    val aLx = ax + nx * rStart
    val aLy = ay + ny * rStart
    val aRx = ax - nx * rStart
    val aRy = ay - ny * rStart

    val bLx = bx + nx * rEnd
    val bLy = by + ny * rEnd
    val bRx = bx - nx * rEnd
    val bRy = by - ny * rEnd

    // Organic muscle/sleeve mid-curve contour (subtle calf/bicep taper instead of rigid straight sides)
    val midX = ax + dx * 0.42f
    val midY = ay + dy * 0.42f
    val midR = (rStart * 0.62f + rEnd * 0.38f) * 1.06f
    val bulgeShift = len * curveBulge * 0.30f

    val cLx = midX + nx * (midR + bulgeShift)
    val cLy = midY + ny * (midR + bulgeShift)
    val cRx = midX - nx * (midR - bulgeShift * 0.55f)
    val cRy = midY - ny * (midR - bulgeShift * 0.55f)

    path.reset()
    path.moveTo(aLx, aLy)
    path.quadraticTo(cLx, cLy, bLx, bLy)
    // Smooth rounded distal joint cap
    path.quadraticTo(
        bx + ux * (rEnd * 0.92f),
        by + uy * (rEnd * 0.92f),
        bRx,
        bRy
    )
    path.quadraticTo(cRx, cRy, aRx, aRy)
    // Smooth rounded proximal joint cap
    path.quadraticTo(
        ax - ux * (rStart * 0.88f),
        ay - uy * (rStart * 0.88f),
        aLx,
        aLy
    )
    path.close()

    if (outlinePx > 0.2f) {
        drawPath(
            path = path,
            color = SilhouettePalette.OverlapOutline,
            style = Stroke(width = outlinePx * 2f, join = StrokeJoin.Round, cap = StrokeCap.Round)
        )
    }
    drawPath(path = path, color = fill)
}

/**
 * Draws a distinct, anatomically shaped angled shoe/foot silhouette (heel counter, arched instep,
 * tapered toe box, and flat sole).
 */
private fun DrawScope.drawSculptedShoe(
    path: Path,
    ankleX: Float,
    ankleY: Float,
    toeX: Float,
    toeY: Float,
    footScale: Float,
    fill: Color,
    outlinePx: Float
) {
    val rawDx = toeX - ankleX
    val rawDy = toeY - ankleY
    val rawLen = hypot(rawDx, rawDy)
    val dirX: Float
    val dirY: Float
    val footLen: Float
    if (rawLen < footScale * 0.55f) {
        // Front-facing foreshortened shoe: draw clean grounded rounded shoe silhouette facing viewer
        dirX = 0f
        dirY = 1f
        footLen = footScale * 1.15f
        val halfW = footScale * 0.72f
        path.reset()
        path.moveTo(ankleX - halfW * 0.72f, ankleY - footScale * 0.20f)
        path.quadraticTo(ankleX, ankleY - footScale * 0.45f, ankleX + halfW * 0.72f, ankleY - footScale * 0.20f)
        path.cubicTo(
            ankleX + halfW * 1.05f, ankleY + footLen * 0.45f,
            ankleX + halfW * 0.88f, ankleY + footLen * 0.95f,
            ankleX, ankleY + footLen
        )
        path.cubicTo(
            ankleX - halfW * 0.88f, ankleY + footLen * 0.95f,
            ankleX - halfW * 1.05f, ankleY + footLen * 0.45f,
            ankleX - halfW * 0.72f, ankleY - footScale * 0.20f
        )
        path.close()
    } else {
        dirX = rawDx / rawLen
        dirY = rawDy / rawLen
        footLen = maxOf(rawLen * 1.18f, footScale * 1.65f)
        // Normal pointing "up" from sole (preferring screen-upwards -Y)
        var upX = -dirY
        var upY = dirX
        if (upY > 0f) {
            upX = -upX
            upY = -upY
        }
        val heelBack = footScale * 0.58f
        val soleDrop = footScale * 0.52f
        val instepH = footScale * 0.50f
        val toeH = footScale * 0.34f

        val heelTopX = ankleX - dirX * heelBack + upX * (instepH * 0.45f)
        val heelTopY = ankleY - dirY * heelBack + upY * (instepH * 0.45f)
        val heelBotX = ankleX - dirX * heelBack - upX * soleDrop
        val heelBotY = ankleY - dirY * heelBack - upY * soleDrop
        val toeTipX = ankleX + dirX * footLen - upX * (soleDrop * 0.68f)
        val toeTipY = ankleY + dirY * footLen - upY * (soleDrop * 0.68f)
        val toeTopX = ankleX + dirX * (footLen * 0.78f) + upX * toeH
        val toeTopY = ankleY + dirY * (footLen * 0.78f) + upY * toeH
        val instepX = ankleX + dirX * (footLen * 0.22f) + upX * instepH
        val instepY = ankleY + dirY * (footLen * 0.22f) + upY * instepH

        path.reset()
        path.moveTo(heelTopX, heelTopY)
        path.quadraticTo(instepX, instepY, toeTopX, toeTopY)
        path.quadraticTo(
            ankleX + dirX * (footLen * 1.06f) + upX * (toeH * 0.2f),
            ankleY + dirY * (footLen * 1.06f) + upY * (toeH * 0.2f),
            toeTipX,
            toeTipY
        )
        // Clean flat sole line back to heel
        path.lineTo(heelBotX + dirX * (footLen * 0.08f), heelBotY + dirY * (footLen * 0.08f))
        path.quadraticTo(
            heelBotX - dirX * (heelBack * 0.25f),
            heelBotY + upY * (soleDrop * 0.45f),
            heelTopX,
            heelTopY
        )
        path.close()
    }

    drawPath(
        path = path,
        color = SilhouettePalette.OverlapOutline,
        style = Stroke(width = outlinePx * 1.9f, join = StrokeJoin.Round)
    )
    drawPath(path = path, color = fill)
}

/**
 * Draws an anatomically expressive sculpted hand/palm silhouette matched to the preset's gesture
 * (Open Talking palm with splayed thumb/fingers, Clenched Fist, Pointing Finger, Namaskar prayer palm,
 * Holding Grip, or Relaxed tapered hand).
 */
private fun DrawScope.drawSculptedHand(
    path: Path,
    elbowX: Float,
    elbowY: Float,
    wristX: Float,
    wristY: Float,
    handScale: Float,
    sideSign: Float,
    gesture: HandGestureStyle,
    fill: Color,
    outlinePx: Float
) {
    val dx = wristX - elbowX
    val dy = wristY - elbowY
    val len = hypot(dx, dy)
    val ux = if (len > 0.5f) dx / len else 0f
    val uy = if (len > 0.5f) dy / len else 1f
    // Perpendicular axis pointing toward thumb side
    val tx = (-uy) * sideSign
    val ty = (ux) * sideSign

    path.reset()
    when (gesture) {
        HandGestureStyle.FIST -> {
            // Compact sculpted clenched fist with curled thumb bump
            val r = handScale * 0.62f
            val fx = wristX + ux * (r * 0.72f)
            val fy = wristY + uy * (r * 0.72f)
            path.moveTo(wristX - tx * r * 0.68f, wristY - ty * r * 0.68f)
            path.cubicTo(
                fx - tx * r * 1.05f, fy - ty * r * 1.05f,
                fx + ux * r * 0.95f - tx * r * 0.4f, fy + uy * r * 0.95f - ty * r * 0.4f,
                fx + ux * r * 0.85f + tx * r * 0.65f, fy + uy * r * 0.85f + ty * r * 0.65f
            )
            // Thumb knuckle contour
            path.quadraticTo(
                fx + tx * r * 1.15f, fy + ty * r * 1.15f,
                wristX + tx * r * 0.72f, wristY + ty * r * 0.72f
            )
            path.close()
        }
        HandGestureStyle.POINTING -> {
            // Sculpted curled palm + extended index finger tip
            val palmLen = handScale * 0.78f
            val fingerLen = handScale * 1.55f
            val w = handScale * 0.50f
            path.moveTo(wristX - tx * w * 0.75f, wristY - ty * w * 0.75f)
            path.quadraticTo(
                wristX + ux * palmLen - tx * w * 0.95f,
                wristY + uy * palmLen - ty * w * 0.95f,
                wristX + ux * (palmLen * 0.95f) + tx * w * 0.12f,
                wristY + uy * (palmLen * 0.95f) + ty * w * 0.12f
            )
            // Extended index finger
            path.lineTo(wristX + ux * fingerLen + tx * w * 0.18f, wristY + uy * fingerLen + ty * w * 0.18f)
            path.quadraticTo(
                wristX + ux * (fingerLen + w * 0.35f) + tx * w * 0.36f,
                wristY + uy * (fingerLen + w * 0.35f) + ty * w * 0.36f,
                wristX + ux * fingerLen + tx * w * 0.56f,
                wristY + uy * fingerLen + ty * w * 0.56f
            )
            path.lineTo(wristX + ux * (palmLen * 0.65f) + tx * w * 0.65f, wristY + uy * (palmLen * 0.65f) + ty * w * 0.65f)
            // Thumb tuck
            path.quadraticTo(
                wristX + ux * (palmLen * 0.45f) + tx * w * 1.15f,
                wristY + uy * (palmLen * 0.45f) + ty * w * 1.15f,
                wristX + tx * w * 0.70f,
                wristY + ty * w * 0.70f
            )
            path.close()
        }
        HandGestureStyle.NAMASKAR -> {
            // Graceful elongated prayer palm angled together
            val hLen = handScale * 1.48f
            val w = handScale * 0.46f
            path.moveTo(wristX - tx * w * 0.65f, wristY - ty * w * 0.65f)
            path.cubicTo(
                wristX + ux * (hLen * 0.45f) - tx * w * 0.95f,
                wristY + uy * (hLen * 0.45f) - ty * w * 0.95f,
                wristX + ux * (hLen * 0.85f) - tx * w * 0.50f,
                wristY + uy * (hLen * 0.85f) - ty * w * 0.50f,
                wristX + ux * hLen,
                wristY + uy * hLen
            )
            path.cubicTo(
                wristX + ux * (hLen * 0.82f) + tx * w * 0.55f,
                wristY + uy * (hLen * 0.82f) + ty * w * 0.55f,
                wristX + ux * (hLen * 0.40f) + tx * w * 0.88f,
                wristY + uy * (hLen * 0.40f) + ty * w * 0.88f,
                wristX + tx * w * 0.65f,
                wristY + ty * w * 0.65f
            )
            path.close()
        }
        HandGestureStyle.OPEN_TALK -> {
            // Expressive open gesturing hand with splayed thumb and sculpted fanned finger contour
            val hLen = handScale * 1.38f
            val w = handScale * 0.60f
            path.moveTo(wristX - tx * w * 0.58f, wristY - ty * w * 0.58f)
            // Pinky / outer palm contour
            path.quadraticTo(
                wristX + ux * (hLen * 0.46f) - tx * w * 0.92f,
                wristY + uy * (hLen * 0.46f) - ty * w * 0.92f,
                wristX + ux * (hLen * 0.84f) - tx * w * 0.62f,
                wristY + uy * (hLen * 0.84f) - ty * w * 0.62f
            )
            // Gently fanned fingertip crown (middle + index peaks)
            path.quadraticTo(
                wristX + ux * (hLen * 1.08f) - tx * w * 0.12f,
                wristY + uy * (hLen * 1.08f) - ty * w * 0.12f,
                wristX + ux * (hLen * 0.92f) + tx * w * 0.42f,
                wristY + uy * (hLen * 0.92f) + ty * w * 0.42f
            )
            // Valley into splayed thumb
            path.lineTo(wristX + ux * (hLen * 0.52f) + tx * w * 0.58f, wristY + uy * (hLen * 0.52f) + ty * w * 0.58f)
            path.quadraticTo(
                wristX + ux * (hLen * 0.60f) + tx * w * 1.25f,
                wristY + uy * (hLen * 0.60f) + ty * w * 1.25f,
                wristX + ux * (hLen * 0.25f) + tx * w * 1.02f,
                wristY + uy * (hLen * 0.25f) + ty * w * 1.02f
            )
            path.lineTo(wristX + tx * w * 0.58f, wristY + ty * w * 0.58f)
            path.close()
        }
        HandGestureStyle.GRIP_HOLD -> {
            // Sculpted curved holding grip with opposing thumb
            val hLen = handScale * 1.15f
            val w = handScale * 0.56f
            path.moveTo(wristX - tx * w * 0.62f, wristY - ty * w * 0.62f)
            path.cubicTo(
                wristX + ux * (hLen * 0.55f) - tx * w * 1.02f,
                wristY + uy * (hLen * 0.55f) - ty * w * 1.02f,
                wristX + ux * (hLen * 1.05f) - tx * w * 0.35f,
                wristY + uy * (hLen * 1.05f) - ty * w * 0.35f,
                wristX + ux * (hLen * 0.88f) + tx * w * 0.48f,
                wristY + uy * (hLen * 0.88f) + ty * w * 0.48f
            )
            path.quadraticTo(
                wristX + ux * (hLen * 0.58f) + tx * w * 1.12f,
                wristY + uy * (hLen * 0.58f) + ty * w * 1.12f,
                wristX + tx * w * 0.64f,
                wristY + ty * w * 0.64f
            )
            path.close()
        }
        HandGestureStyle.RELAXED -> {
            // Natural tapered human palm & fingers with subtle thumb contour
            val hLen = handScale * 1.25f
            val w = handScale * 0.50f
            path.moveTo(wristX - tx * w * 0.58f, wristY - ty * w * 0.58f)
            path.cubicTo(
                wristX + ux * (hLen * 0.45f) - tx * w * 0.88f,
                wristY + uy * (hLen * 0.45f) - ty * w * 0.88f,
                wristX + ux * (hLen * 0.92f) - tx * w * 0.45f,
                wristY + uy * (hLen * 0.92f) - ty * w * 0.45f,
                wristX + ux * hLen + tx * w * 0.08f,
                wristY + uy * hLen + ty * w * 0.08f
            )
            path.cubicTo(
                wristX + ux * (hLen * 0.82f) + tx * w * 0.62f,
                wristY + uy * (hLen * 0.82f) + ty * w * 0.62f,
                wristX + ux * (hLen * 0.42f) + tx * w * 1.02f,
                wristY + uy * (hLen * 0.42f) + ty * w * 1.02f,
                wristX + tx * w * 0.60f,
                wristY + ty * w * 0.60f
            )
            path.close()
        }
    }

    drawPath(
        path = path,
        color = SilhouettePalette.OverlapOutline,
        style = Stroke(width = outlinePx * 1.85f, join = StrokeJoin.Round, cap = StrokeCap.Round)
    )
    drawPath(path = path, color = fill)
}

/**
 * Builds an anatomically sculpted human head contour (rounded cranium -> soft cheekbones ->
 * tapered jawline and defined rounded chin — never a flat bean oval).
 */
private fun buildSculptedHeadContour(
    path: Path,
    cx: Float,
    cy: Float,
    r: Float,
    widthFactor: Float,
    jawShiftX: Float
) {
    val hw = r * widthFactor
    path.reset()
    // Top of cranium
    path.moveTo(cx, cy - r * 0.94f)
    // Right temple & cheek
    path.cubicTo(
        cx + hw * 0.92f, cy - r * 0.94f,
        cx + hw * 1.04f, cy - r * 0.34f,
        cx + hw * 0.95f, cy + r * 0.16f
    )
    // Right tapered jawline -> chin
    path.cubicTo(
        cx + hw * 0.88f, cy + r * 0.64f,
        cx + hw * 0.44f + jawShiftX, cy + r * 0.98f,
        cx + jawShiftX, cy + r * 1.02f
    )
    // Chin -> left tapered jawline
    path.cubicTo(
        cx - hw * 0.44f + jawShiftX, cy + r * 0.98f,
        cx - hw * 0.88f, cy + r * 0.64f,
        cx - hw * 0.95f, cy + r * 0.16f
    )
    // Left cheek & temple -> top of cranium
    path.cubicTo(
        cx - hw * 1.04f, cy - r * 0.34f,
        cx - hw * 0.92f, cy - r * 0.94f,
        cx, cy - r * 0.94f
    )
    path.close()
}

/**
 * Builds a textured short wavy hair crown silhouette with natural sideburn taper and organic top wave
 * tufts (works cleanly on FRONT, 3/4, SIDE, and BACK views).
 */
private fun buildSculptedWavyHairCrown(
    path: Path,
    cx: Float,
    cy: Float,
    r: Float,
    widthFactor: Float,
    yawBias: Float,
    isBackView: Boolean
) {
    val hw = r * widthFactor
    val partShift = yawBias * r * 0.18f
    path.reset()
    // Left sideburn / temple base
    path.moveTo(cx - hw * 0.96f, cy - r * 0.06f)
    // Left side volume rising into wavy crown
    path.cubicTo(
        cx - hw * 1.12f, cy - r * 0.56f,
        cx - hw * 0.96f, cy - r * 1.04f,
        cx - hw * 0.42f + partShift, cy - r * 1.12f
    )
    // First textured wave peak
    path.quadraticTo(
        cx - hw * 0.12f + partShift, cy - r * 1.24f,
        cx + hw * 0.14f + partShift, cy - r * 1.14f
    )
    // Second wavy hair tuft sweeping toward right crown
    path.quadraticTo(
        cx + hw * 0.58f + partShift * 0.5f, cy - r * 1.22f,
        cx + hw * 0.88f, cy - r * 0.94f
    )
    // Right temple curve down to right sideburn
    path.cubicTo(
        cx + hw * 1.12f, cy - r * 0.58f,
        cx + hw * 1.06f, cy - r * 0.24f,
        cx + hw * 0.96f, cy - r * 0.06f
    )
    if (isBackView) {
        // On BACK / 3-4 BACK views, hair covers smoothly down toward the nape of the neck
        path.cubicTo(
            cx + hw * 0.72f, cy + r * 0.58f,
            cx - hw * 0.72f, cy + r * 0.58f,
            cx - hw * 0.96f, cy - r * 0.06f
        )
    } else {
        // Sculpted forehead fringe line across temples & brow
        path.quadraticTo(
            cx + hw * 0.78f, cy - r * 0.46f,
            cx + hw * 0.36f + partShift, cy - r * 0.52f
        )
        path.quadraticTo(
            cx - hw * 0.06f + partShift, cy - r * 0.66f,
            cx - hw * 0.56f, cy - r * 0.48f
        )
        path.quadraticTo(
            cx - hw * 0.86f, cy - r * 0.40f,
            cx - hw * 0.96f, cy - r * 0.06f
        )
    }
    path.close()
}

/**
 * Rotates a bone's rest downward vector (0, -1, 0) by Euler XYZ degrees (matching DraftRig 3D).
 */
private fun rotateDownVec(eulerDeg: Vec3): Vec3 {
    val rx = Math.toRadians(eulerDeg.x.toDouble()).toFloat()
    val ry = Math.toRadians(eulerDeg.y.toDouble()).toFloat()
    val rz = Math.toRadians(eulerDeg.z.toDouble()).toFloat()

    var x = 0f
    var y = -1f
    var z = 0f

    val cx = cos(rx); val sx = sin(rx)
    val y1 = y * cx - z * sx
    val z1 = y * sx + z * cx
    y = y1; z = z1

    val cy = cos(ry); val sy = sin(ry)
    val x2 = x * cy + z * sy
    val z2 = -x * sy + z * cy
    x = x2; z = z2

    val cz = cos(rz); val sz = sin(rz)
    val x3 = x * cz - y * sz
    val y3 = x * sz + y * cz
    return Vec3(x3, y3, z)
}
