package com.example

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.pow

/**
 * Verifies exact AgX `agxOutset * agxInset == I` neutral grey preservation across all 3 AgX
 * functions in `ShaderLibrary.kt` and verifies the idle-gap FPS reset in `GlSceneRenderer.kt`.
 */
class AgxColorBalanceTest {

    private fun resolveProjectFile(relative: String): File {
        val candidates = listOf(File(relative), File("..", relative), File("../..", relative))
        return candidates.firstOrNull { it.exists() }
            ?: error("Could not locate $relative from ${File(".").absolutePath}")
    }

    private fun parseMat3ColumnMajor(block: String): DoubleArray {
        val nums = Regex("""-?\d+\.\d+""").findAll(block).map { it.value.toDouble() }.toList()
        assertEquals("Expected 9 entries in mat3 block", 9, nums.size)
        return nums.toDoubleArray()
    }

    private fun mulMat3Vec3(m: DoubleArray, v: DoubleArray): DoubleArray = doubleArrayOf(
        m[0] * v[0] + m[3] * v[1] + m[6] * v[2],
        m[1] * v[0] + m[4] * v[1] + m[7] * v[2],
        m[2] * v[0] + m[5] * v[1] + m[8] * v[2]
    )

    private fun mulMat3(a: DoubleArray, b: DoubleArray): DoubleArray {
        val out = DoubleArray(9)
        for (col in 0..2) {
            for (row in 0..2) {
                var sum = 0.0
                for (k in 0..2) {
                    sum += a[k * 3 + row] * b[col * 3 + k]
                }
                out[col * 3 + row] = sum
            }
        }
        return out
    }

    @Test
    fun verifyAgxOutsetInverseAndNeutralGreyPreservation() {
        val shaderText = resolveProjectFile("app/src/main/java/com/example/engine/gl/ShaderLibrary.kt").readText()

        // 1. Zero occurrences of the corrupted old matrix constant
        assertFalse("Old corrupted agxOutset constant 1.35384649 must not remain", shaderText.contains("1.35384649"))

        // 2. Exactly 3 agxInset and 3 agxOutset definitions matching the exact true inverse
        val insetMatches = Regex("""const mat3 agxInset = mat3\((.*?)\);""", RegexOption.DOT_MATCHES_ALL).findAll(shaderText).toList()
        val outsetMatches = Regex("""const mat3 agxOutset = mat3\((.*?)\);""", RegexOption.DOT_MATCHES_ALL).findAll(shaderText).toList()
        assertEquals("Expected exactly 3 agxInset definitions", 3, insetMatches.size)
        assertEquals("Expected exactly 3 agxOutset definitions", 3, outsetMatches.size)

        for (i in 0 until 3) {
            val outBlock = outsetMatches[i].groupValues[1]
            assertTrue("agxOutset[$i] missing 1.19687901", outBlock.contains("1.19687901"))
            assertTrue("agxOutset[$i] missing 1.15190313", outBlock.contains("1.15190313"))
            assertTrue("agxOutset[$i] missing 1.15107368", outBlock.contains("1.15107368"))
        }

        // 3. Matrix product agxOutset * agxInset == I within 1e-3
        val agxInset = parseMat3ColumnMajor(insetMatches[0].groupValues[1])
        val agxOutset = parseMat3ColumnMajor(outsetMatches[0].groupValues[1])
        val prod = mulMat3(agxOutset, agxInset)
        for (col in 0..2) {
            for (row in 0..2) {
                val expected = if (col == row) 1.0 else 0.0
                val actual = prod[col * 3 + row]
                assertTrue(
                    "agxOutset * agxInset [$row,$col] expected $expected got $actual",
                    abs(actual - expected) < 1e-3
                )
            }
        }

        // 4. Full AgX pipeline on neutral linear greys produces neutral output (spread < 0.005)
        val greys = doubleArrayOf(0.05, 0.18, 0.5, 1.0, 4.0)
        for (g in greys) {
            val c0 = mulMat3Vec3(agxInset, doubleArrayOf(g, g, g))
            val c1 = DoubleArray(3) { i ->
                val lg = log2(max(c0[i], 1e-4)).coerceIn(-12.47393, 4.026069)
                val x = (lg + 12.47393) / 16.5
                val x2 = x * x
                val x4 = x2 * x2
                15.5 * x4 * x2 - 40.14 * x4 * x + 31.96 * x4 - 6.868 * x2 * x + 0.4298 * x2 + 0.1191 * x - 0.00232
            }
            val c2 = mulMat3Vec3(agxOutset, c1)
            val linOut = DoubleArray(3) { i -> c2[i].coerceIn(0.0, 1.0).pow(2.2) }
            val spread = linOut.maxOrNull()!! - linOut.minOrNull()!!
            assertTrue(
                "Neutral grey $g produced color cast (r=${linOut[0]}, g=${linOut[1]}, b=${linOut[2]}, spread=$spread)",
                spread < 0.005
            )
        }
    }

    @Test
    fun verifySampleFpsResetsOnIdleGap() {
        val rendererText = resolveProjectFile("app/src/main/java/com/example/engine/gl/GlSceneRenderer.kt").readText()
        assertTrue("GlSceneRenderer must declare lastFrameDrawNs", rendererText.contains("private var lastFrameDrawNs = 0L"))
        val start = rendererText.indexOf("private fun sampleFps(")
        assertTrue("sampleFps method not found", start >= 0)
        val snippet = rendererText.substring(start, (start + 900).coerceAtMost(rendererText.length))
        assertTrue("sampleFps must reset FPS window on idle gap > 250_000_000L", snippet.contains("250_000_000L"))
        assertTrue("sampleFps must require >= 4 frames before emitting", snippet.contains("fpsFrameAcc >= 4"))
    }
}
