package com.example.engine.model

enum class SculptBrush(val id: Int, val label: String) {
    DRAW(0, "Draw"),
    CLAY(1, "Clay"),
    GRAB(2, "Grab"),
    INFLATE(3, "Inflate"),
    SMOOTH(4, "Smooth"),
    PINCH(5, "Pinch"),
    CREASE(6, "Crease"),
    FLATTEN(7, "Flatten");

    companion object {
        fun fromString(raw: String): SculptBrush = entries.firstOrNull {
            it.name.equals(raw.trim(), ignoreCase = true) ||
                it.label.equals(raw.trim(), ignoreCase = true)
        } ?: DRAW
    }
}

data class SculptResult(
    val ok: Boolean,
    val mesh: MeshData,
    val affectedVertices: Int,
    val message: String
)

/**
 * Pro Real-Time X/Y/Z Symmetry Sculpt facade backed by C++17 [NativeSculptBridge]
 * (with automatic pure-Kotlin parity fallback on JVM unit tests).
 * Supports all 8 brushes (DRAW, CLAY, GRAB, INFLATE, SMOOTH, PINCH, CREASE, FLATTEN)
 * up to [MAX_SCULPT_VERTICES] (250,000) vertices.
 */
object SymmetrySculptEngine {

    const val MAX_SCULPT_VERTICES = NativeSculptBridge.MAX_SCULPT_VERTICES

    fun applyBrush(
        mesh: MeshData,
        brush: SculptBrush,
        centerLocal: Vec3,
        deltaLocal: Vec3 = Vec3(0f, 0.04f, 0f),
        radius: Float = 0.35f,
        strength: Float = 0.45f,
        mirrorX: Boolean = true,
        subtract: Boolean = false,
        mirrorY: Boolean = false,
        mirrorZ: Boolean = false
    ): SculptResult = NativeSculptBridge.applyStroke(
        mesh = mesh,
        brush = brush,
        centerLocal = centerLocal,
        deltaLocal = deltaLocal,
        radius = radius,
        strength = strength,
        subtract = subtract,
        mirrorX = mirrorX,
        mirrorY = mirrorY,
        mirrorZ = mirrorZ
    )
}
