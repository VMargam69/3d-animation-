package com.example

import com.example.engine.model.SceneDocument
import com.example.engine.scripting.DpyApiRegistry
import com.example.engine.scripting.DraftRigScriptEngine
import com.example.engine.scripting.DraftRigScriptTemplates
import com.example.engine.scripting.PythonSyntaxCompatRewriter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Verifies PocketPy v2.2.0 syntax compatibility rewriter (nested tuple `for`-loop flattening),
 * string/comment safety, multi-line & single-line loop edge cases, and regression across
 * all 170 `dpy` commands and Pro Templates.
 */
class PythonSyntaxCompatTest {

    @Test
    fun rewritesEnumerateNestedTupleWithExactBodyIndentation() {
        val input = """
            pts = [(1.0, 2.0, 3.0), (4.0, 5.0, 6.0)]
            for idx, (cx, cz, ch) in enumerate(pts):  # spawn columns
                # keep body comment
                dpy.add_primitive("cube", f"Col_{idx}", x=cx, y=ch, z=cz)
        """.trimIndent()

        val expected = """
            pts = [(1.0, 2.0, 3.0), (4.0, 5.0, 6.0)]
            for idx, _pk_u0 in enumerate(pts):  # spawn columns
                cx, cz, ch = _pk_u0
                # keep body comment
                dpy.add_primitive("cube", f"Col_{idx}", x=cx, y=ch, z=cz)
        """.trimIndent()

        val actual = PythonSyntaxCompatRewriter.rewrite(input)
        assertEquals(expected, actual)
        // Idempotency: running a second time must be a no-op
        assertEquals(actual, PythonSyntaxCompatRewriter.rewrite(actual))
    }

    @Test
    fun rewritesMultipleNestedGroupsAndDeepNesting() {
        val input = """
            for (a, b), (c, d) in pairs:
              print(a, b, c, d)
            for idx, (p, (qx, qy)) in nested_items:
                print(idx, p, qx, qy)
        """.trimIndent()

        val expected = """
            for _pk_u0, _pk_u1 in pairs:
              a, b = _pk_u0
              c, d = _pk_u1
              print(a, b, c, d)
            for idx, _pk_u2 in nested_items:
                p, _pk_u3 = _pk_u2
                qx, qy = _pk_u3
                print(idx, p, qx, qy)
        """.trimIndent()

        assertEquals(expected, PythonSyntaxCompatRewriter.rewrite(input))
    }

    @Test
    fun expandsSingleLineNestedTupleLoopCleanly() {
        val input = "for i, (x, y) in items: print(i, x, y)"
        val expected = """
            for i, _pk_u0 in items:
                x, y = _pk_u0
                print(i, x, y)
        """.trimIndent()

        assertEquals(expected, PythonSyntaxCompatRewriter.rewrite(input))
    }

    @Test
    fun leavesStringsCommentsAndFlatLoopsUntouched() {
        val input = """
            # for i, (a, b) in enumerate(commented):
            doc1 = '''
            for i, (a, b) in enumerate(triple_single):
                print(a, b)
            '''
            doc2 = ""${'"'}
            for (x, y), z in triple_double:
                print(x, y, z)
            ""${'"'}
            msg = "for i, (a, b) in enumerate(inline_str):"
            for i, item in enumerate(zip(xs, ys)):
                print(i, item)
        """.trimIndent()

        assertEquals(input, PythonSyntaxCompatRewriter.rewrite(input))
    }

    @Test
    fun handlesCrlfAndMultilineIterableHeaderSafely() {
        val input = "for idx, (cx, cz) in enumerate([\r\n    (1.0, 2.0),\r\n    (3.0, 4.0),\r\n]):\r\n    print(idx, cx, cz)"
        val expected = "for idx, _pk_u0 in enumerate([\n    (1.0, 2.0),\n    (3.0, 4.0),\n]):\n    cx, cz = _pk_u0\n    print(idx, cx, cz)"
        assertEquals(expected, PythonSyntaxCompatRewriter.rewrite(input))
    }

    @Test
    fun executesNestedTupleLoopEndToEndAndPreservesAll170CommandsAndTemplates() {
        val script = """
            import dpy
            import math
            pts = [(1.0, 2.0, 3.0), (4.0, 5.0, 6.0)]
            for idx, (cx, cz, ch) in enumerate(pts):
                step = math.floor(ch)
                dpy.add_primitive("cube", f"Pillar_{idx}_{step}", x=cx, y=ch, z=cz)
        """.trimIndent()

        val result = DraftRigScriptEngine.runScript(SceneDocument.defaultScene(), script)
        assertTrue("Expected nested-tuple script to run cleanly: ${result.error}", result.ok)
        assertEquals(2, result.createdNodes)
        assertTrue(result.scene.nodes.any { it.name == "Pillar_0_3" && it.transform.position.x == 1.0f })
        assertTrue(result.scene.nodes.any { it.name == "Pillar_1_6" && it.transform.position.z == 5.0f })

        // Verify 170 dpy commands intact & PocketPy v2.2.0 prompt hint present
        assertEquals(170, DpyApiRegistry.allCommands.size)
        assertEquals(170, DraftRigScriptEngine.SUPPORTED_OPS.size)
        val prompt = DpyApiRegistry.buildDynamicAiStoryPrompt()
        assertTrue(prompt.contains("PocketPy v2.2.0"))
        assertFalse(prompt.contains("linalg"))
        assertFalse(prompt.contains("colorcvt"))

        // Verify all Pro Templates run cleanly without regression under v2.2.0 rules
        for (template in DraftRigScriptTemplates.ALL) {
            assertFalse("Template ${template.id} must not use removed linalg", template.code.contains("linalg"))
            assertFalse("Template ${template.id} must not use removed colorcvt", template.code.contains("colorcvt"))
            val tplRes = DraftRigScriptEngine.runScript(SceneDocument.defaultScene(), template.code)
            assertTrue("Template ${template.id} failed: ${tplRes.error}", tplRes.ok)
        }
    }
}
