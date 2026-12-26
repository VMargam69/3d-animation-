package com.example

import com.example.engine.model.SceneDocument
import com.example.engine.scripting.DraftRigScriptEngine
import com.example.engine.scripting.PythonJvmTranspilerParity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * Phase 8D verification suite for Rewrite 12: implicit adjacent string literal concatenation
 * in both the native C++17 PocketPy transpiler (`draftrig_py_transpiler.cpp`) and its 1:1
 * pure-JVM parity mirror (`PythonJvmTranspilerParity.kt`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase8DImplicitStringConcatTest {

    @Test
    fun workerHeadMultiLineRingsCsvTranspilesAndExecutes() {
        val script = """
            import dpy

            dpy.add_loft_limb(
                name='Worker_Head',
                rings_csv=(
                    '0.875,0.046,0.042;'
                    '0.905,0.106,0.098;'
                    '0.955,0.145,0.136;'
                ),
                segments=12,
                color='#E0AC69'
            )
        """.trimIndent()

        val transpiled = PythonJvmTranspilerParity.transpile(script).code
        assertTrue(
            "Expected implicit concat rewrite for rings_csv, got:\n$transpiled",
            transpiled.contains("('0.875,0.046,0.042;' + '0.905,0.106,0.098;' + '0.955,0.145,0.136;')")
        )

        val baseScene = SceneDocument(projectName = "Phase8DWorkerHead")
        val res = DraftRigScriptEngine.runScript(baseScene, script)
        assertTrue("Expected Worker_Head script to succeed, got error: ${res.error}", res.ok)
        val headNode = res.scene.nodes.firstOrNull { it.name == "Worker_Head" }
        assertNotNull("Expected Worker_Head node in scene", headNode)
        val headMesh = headNode!!.mesh
        assertNotNull("Expected Worker_Head to have mesh data", headMesh)
        assertTrue("Expected Worker_Head to contain geometry vertices", headMesh!!.vertices.isNotEmpty())
    }

    @Test
    fun precedencePrefixesAndContinuationsMatchCPython() {
        assertEquals(
            "x = (\"a\" + \"b\") * 3",
            PythonJvmTranspilerParity.transpile("x = \"a\" \"b\" * 3").code
        )
        assertEquals(
            "x = ('a' + \"b\")",
            PythonJvmTranspilerParity.transpile("x = 'a' \"b\"").code
        )
        assertEquals(
            "x = (f\"{x}\" + 'y')",
            PythonJvmTranspilerParity.transpile("x = f\"{x}\" 'y'").code
        )
        assertEquals(
            "x = (r'a\\b' + 'c')",
            PythonJvmTranspilerParity.transpile("x = r'a\\b' 'c'").code
        )
        assertEquals(
            "x = (b'a' + b'b')",
            PythonJvmTranspilerParity.transpile("x = b'a' b'b'").code
        )
        assertEquals(
            "x = (b'a' + rb'b')",
            PythonJvmTranspilerParity.transpile("x = b'a' rb'b'").code
        )
        assertEquals(
            "x = ('a' + 'b')",
            PythonJvmTranspilerParity.transpile("x = 'a' \\\n    'b'").code
        )
        assertEquals(
            "x = ('a' + 'b')",
            PythonJvmTranspilerParity.transpile("x = 'a''b'").code
        )
        assertEquals(
            "x = (\"\"\"a\"\"\" + \"\"\"b\"\"\")",
            PythonJvmTranspilerParity.transpile("x = \"\"\"a\"\"\" \"\"\"b\"\"\"").code
        )

        val unclosedTriple = "x = \"\"\"\nline1 'a' 'b'\n\"\"\""
        val unclosedOut = PythonJvmTranspilerParity.transpile(unclosedTriple).code
        assertTrue(
            "Content inside multiline triple-quoted string must remain untouched, got:\n$unclosedOut",
            unclosedOut.contains("line1 'a' 'b'")
        )

        val trailingUnclosedTriple = "x = 'a' 'b' \"\"\"\ninside 'c' 'd'\n\"\"\""
        val trailingOut = PythonJvmTranspilerParity.transpile(trailingUnclosedTriple).code
        assertTrue(
            "Adjacent closed literals before unclosed triple quote should merge cleanly, got:\n$trailingOut",
            trailingOut.contains("('a' + 'b') \"\"\"")
        )
        assertTrue(
            "Unclosed triple quote body must stay untouched, got:\n$trailingOut",
            trailingOut.contains("inside 'c' 'd'")
        )
    }

    @Test
    fun inlineCommentsBetweenMultiLineStringsAreStrippedAndMerged() {
        val script = """
            x = (
                "part1" # comment
                "part2"
            )
        """.trimIndent()

        val out = PythonJvmTranspilerParity.transpile(script).code
        assertFalse("Inline comment should be stripped on join, got:\n$out", out.contains("# comment"))
        assertTrue(
            "Expected merged string literals across inline comment, got:\n$out",
            out.contains("(\"part1\" + \"part2\")")
        )
    }

    @Test
    fun negativeGuardsLeaveNonAdjacentAndInvalidPairsUntouched() {
        val unchangedCases = listOf(
            "t = ('a', 'b')",
            "d = {'a': 'b'}",
            "s = 'a' + 'b'",
            "s = \"inside 'a' 'b'\"",
            "# comment 'a' 'b'",
            "bad = b'a' 'b'",
            "cond = x in'abc'",
            "single = 'hello'",
            "doc = \"\"\"single triple\"\"\""
        )
        for (line in unchangedCases) {
            assertEquals(
                "Case should remain verbatim: $line",
                line,
                PythonJvmTranspilerParity.transpile(line).code
            )
        }
    }

    @Test
    fun cppAndJvmTranspilersMaintainRewrite12ParityAndPassOrder() {
        val projectRoot = generateSequence(File(System.getProperty("user.dir") ?: ".")) { it.parentFile }
            .firstOrNull { File(it, "app/src/main/cpp/draftrig_py_transpiler.cpp").exists() }
            ?: error("Could not locate project root containing draftrig_py_transpiler.cpp")

        val cppSource = File(projectRoot, "app/src/main/cpp/draftrig_py_transpiler.cpp").readText()
        val jvmSource = File(projectRoot, "app/src/main/java/com/example/engine/scripting/PythonJvmTranspilerParity.kt").readText()

        assertTrue("C++17 transpiler must define isStringLiteralClosed", cppSource.contains("isStringLiteralClosed("))
        assertTrue("C++17 transpiler must define rewriteImplicitStringConcatInLine", cppSource.contains("inline std::string rewriteImplicitStringConcatInLine("))
        assertTrue("JVM transpiler must define isStringLiteralClosed", jvmSource.contains("fun isStringLiteralClosed("))
        assertTrue("JVM transpiler must define rewriteImplicitStringConcatInLine", jvmSource.contains("fun rewriteImplicitStringConcatInLine("))

        val cppCallIdx = cppSource.indexOf("tl.text = rewriteImplicitStringConcatInLine(tl.text);")
        val cppRewrite9Idx = cppSource.indexOf("tl.text = rewriteDebugFStringsInText(tl.text);", startIndex = cppCallIdx.coerceAtLeast(0))
        assertTrue("C++17 Pass 1 must call Rewrite 12 before Rewrite 9", cppCallIdx in 0 until cppRewrite9Idx)

        val jvmCallIdx = jvmSource.indexOf("s = rewriteImplicitStringConcatInLine(s)")
        val jvmRewrite9Idx = jvmSource.indexOf("s = rewriteDebugFStrings(s)", startIndex = jvmCallIdx.coerceAtLeast(0))
        assertTrue("JVM Pass 1 must call Rewrite 12 before Rewrite 9", jvmCallIdx in 0 until jvmRewrite9Idx)
    }
}
