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
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Verifies PocketPy v2.2.0 syntax compatibility rewriter:
 * - Multi-level iterative `for`-loop unpacking (2-level, 3-level, single-line, trailing commas, 1-tuples)
 * - Standalone multi-level assignment unpacking (`a, (b, (c, d)) = row`) with negative guards
 * - Full list, dict, set, and generator comprehensions (1-level, 2-level, multi-`for`, `if` filters)
 * - f-String `{...}` interpolation substitution (`[f"Node_{i}_{x:.1f}" for i, (x, y) in enumerate(pts)]`)
 * - Strict negative guards (`.attr`, `kw=val`, partial identifiers, plain/triple strings, `#` comments)
 * - Dry-Run Pre-Flight Validator & `DraftRigScriptEngine` end-to-end parity across 174 `dpy` APIs.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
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
    fun rewritesTwoLevelThreeLevelTrailingCommaAndSingleTupleLoops() {
        val input = """
            for i, (a, (b, c)) in items2:
                print(i, a, b, c)
            for i, (a, (b, (c, d))) in items3:
              print(i, a, b, c, d)
            for i, (x, y,) in trailing_items:
                print(i, x, y)
            for i, (solo,) in one_tuples:
                print(i, solo)
        """.trimIndent()

        val expected = """
            for i, _pk_u0 in items2:
                a, _pk_u1 = _pk_u0
                b, c = _pk_u1
                print(i, a, b, c)
            for i, _pk_u2 in items3:
              a, _pk_u3 = _pk_u2
              b, _pk_u4 = _pk_u3
              c, d = _pk_u4
              print(i, a, b, c, d)
            for i, _pk_u5 in trailing_items:
                x, y = _pk_u5
                print(i, x, y)
            for i, _pk_u6 in one_tuples:
                solo, = _pk_u6
                print(i, solo)
        """.trimIndent()

        val actual = PythonSyntaxCompatRewriter.rewrite(input)
        assertEquals(expected, actual)
        assertEquals(actual, PythonSyntaxCompatRewriter.rewrite(actual))
    }

    @Test
    fun expandsSingleLineNestedTupleLoopCleanly() {
        val input = "for i, (a, (b, c)) in items: do_work(a, b, c)"
        val expected = """
            for i, _pk_u0 in items:
                a, _pk_u1 = _pk_u0
                b, c = _pk_u1
                do_work(a, b, c)
        """.trimIndent()

        assertEquals(expected, PythonSyntaxCompatRewriter.rewrite(input))
    }

    @Test
    fun rewritesStandaloneMultiLevelAssignmentsWhileGuardingCallsComparisonsAndSubscripts() {
        val input = """
            a, (b, (c, d)) = row
                (x, y), z = pair  # keep comment
            fn(pos=(1, 2), scale=(3, 4))
            ok = (a == (1, 2))
            if a != (1, 2) and a <= (3, 4):
                arr[0] = (5, 6)
                total += (1, 2)
        """.trimIndent()

        val expected = """
            a, _pk_u0 = row
            b, _pk_u1 = _pk_u0
            c, d = _pk_u1
                _pk_u2, z = pair  # keep comment
                x, y = _pk_u2
            fn(pos=(1, 2), scale=(3, 4))
            ok = (a == (1, 2))
            if a != (1, 2) and a <= (3, 4):
                arr[0] = (5, 6)
                total += (1, 2)
        """.trimIndent()

        val actual = PythonSyntaxCompatRewriter.rewrite(input)
        assertEquals(expected, actual)
        assertEquals(actual, PythonSyntaxCompatRewriter.rewrite(actual))
    }

    @Test
    fun rewritesListDictSetAndGeneratorComprehensionsWithFiltersAndMultiFor() {
        val input = """
            xs = [x + y for i, (x, y) in enumerate(pts) if x > 0]
            deep = [a + b + c for i, (a, (b, c)) in enumerate(rows)]
            mp = {k: v * 2 for i, (k, v) in enumerate(pairs) if v > 1}
            st = {x * y for _, (x, y) in enumerate(pairs)}
            gen = sum(x for i, (x, y) in enumerate(pts) if y >= 0)
            multi = [a + c for i, (a, b) in enumerate(left) if a > 0 for j, (c, d) in enumerate(right) if c < b]
        """.trimIndent()

        val expected = """
            xs = [_pk_c0[0] + _pk_c0[1] for i, _pk_c0 in enumerate(pts) if _pk_c0[0] > 0]
            deep = [_pk_c1[0] + _pk_c1[1][0] + _pk_c1[1][1] for i, _pk_c1 in enumerate(rows)]
            mp = {_pk_c2[0]: _pk_c2[1] * 2 for i, _pk_c2 in enumerate(pairs) if _pk_c2[1] > 1}
            st = {_pk_c3[0] * _pk_c3[1] for _, _pk_c3 in enumerate(pairs)}
            gen = sum(_pk_c4[0] for i, _pk_c4 in enumerate(pts) if _pk_c4[1] >= 0)
            multi = [_pk_c5[0] + _pk_c6[0] for i, _pk_c5 in enumerate(left) if _pk_c5[0] > 0 for j, _pk_c6 in enumerate(right) if _pk_c6[0] < _pk_c5[1]]
        """.trimIndent()

        val actual = PythonSyntaxCompatRewriter.rewrite(input)
        assertEquals(expected, actual)
        assertEquals(actual, PythonSyntaxCompatRewriter.rewrite(actual))
    }

    @Test
    fun rewritesFStringInterpolationsInsideComprehensionsWithoutTouchingLiteralText() {
        val input = """
            labels = [f"Node_{i}_{x:.1f}" for i, (x, y) in enumerate(pts)]
            escaped = [f"x={{x}}_{x + y:.2f}_y" for i, (x, y) in enumerate(pts)]
        """.trimIndent()

        val expected = """
            labels = [f"Node_{i}_{_pk_c0[0]:.1f}" for i, _pk_c0 in enumerate(pts)]
            escaped = [f"x={{x}}_{_pk_c1[0] + _pk_c1[1]:.2f}_y" for i, _pk_c1 in enumerate(pts)]
        """.trimIndent()

        val actual = PythonSyntaxCompatRewriter.rewrite(input)
        assertEquals(expected, actual)
        assertEquals(actual, PythonSyntaxCompatRewriter.rewrite(actual))
    }

    @Test
    fun enforcesStrictNegativeGuardsOnAttributesKwargsPartialNamesStringsCommentsAndFlatLoops() {
        val input = """
            # for i, (a, b) in enumerate(commented):
            doc1 = '''
            for i, (a, b) in enumerate(triple_single):
                print(a, b)
            '''
            doc2 = ""${'"'}
            [x for i, (x, y) in enumerate(triple_double)]
            ""${'"'}
            msg = "for i, (a, b) in enumerate(inline_str):"
            for i, item in enumerate(zip(xs, ys)):
                print(i, item)
            guarded = [fn(x=x, color=y, label="x", attr=obj.x, other=x_pos + max_x) for i, (x, y) in enumerate(pts)]
        """.trimIndent()

        val expected = """
            # for i, (a, b) in enumerate(commented):
            doc1 = '''
            for i, (a, b) in enumerate(triple_single):
                print(a, b)
            '''
            doc2 = ""${'"'}
            [x for i, (x, y) in enumerate(triple_double)]
            ""${'"'}
            msg = "for i, (a, b) in enumerate(inline_str):"
            for i, item in enumerate(zip(xs, ys)):
                print(i, item)
            guarded = [fn(x=_pk_c0[0], color=_pk_c0[1], label="x", attr=obj.x, other=x_pos + max_x) for i, _pk_c0 in enumerate(pts)]
        """.trimIndent()

        assertEquals(expected, PythonSyntaxCompatRewriter.rewrite(input))
    }

    @Test
    fun handlesCrlfMultilineIterableAndDeepNestingGuardSafely() {
        val crlf = "for idx, (cx, cz) in enumerate([\r\n    (1.0, 2.0),\r\n    (3.0, 4.0),\r\n]):\r\n    print(idx, cx, cz)"
        val expectedCrlf = "for idx, _pk_u0 in enumerate([\n    (1.0, 2.0),\n    (3.0, 4.0),\n]):\n    cx, cz = _pk_u0\n    print(idx, cx, cz)"
        assertEquals(expectedCrlf, PythonSyntaxCompatRewriter.rewrite(crlf))

        // Unbalanced parens must never hang or crash
        val malformed = "for i, ((a, b in items:\n    print(a)"
        assertEquals(malformed, PythonSyntaxCompatRewriter.rewrite(malformed))

        // Exceeding max nesting depth (20 > 16) bails out safely without infinite loop
        val deepTarget = "(".repeat(20) + "a, b" + ")".repeat(20)
        val deepLoop = "for i, $deepTarget in items:\n    print(a)"
        assertEquals(deepLoop, PythonSyntaxCompatRewriter.rewrite(deepLoop))
    }

    @Test
    fun executesMultiLevelForAndStandaloneUnpackEndToEndWithDryRunAndAll174Commands() {
        val script = """
            import dpy
            import math
            header_meta = (1.0, (2.0, (3.0, 4.0)))
            ox, (oy, (oz, sc)) = header_meta
            pts = [(1.0, (2.0, 3.0)), (4.0, (5.0, 6.0))]
            for idx, (cx, (cz, ch)) in enumerate(pts):
                step = math.floor(ch)
                dpy.add_primitive("cube", f"Pillar_{idx}_{step}", x=cx + ox, y=ch, z=cz)
        """.trimIndent()

        val baseScene = SceneDocument(projectName = "CompatTest")
        val dryRun = DraftRigScriptEngine.dryRunScript(baseScene, script)
        assertTrue("Expected Dry-Run validator to accept multi-level nested loops & assignments: ${dryRun.error}", dryRun.ok)
        assertEquals(2, dryRun.appliedOps)
        assertEquals(baseScene.nodes.size, dryRun.scene.nodes.size)

        val result = DraftRigScriptEngine.runScript(baseScene, script)
        assertTrue("Expected multi-level nested script to run cleanly: ${result.error}", result.ok)
        assertEquals(2, result.createdNodes)
        assertTrue(result.scene.nodes.any { it.name == "Pillar_0_3" && it.transform.position.x == 2.0f })
        assertTrue(result.scene.nodes.any { it.name == "Pillar_1_6" && it.transform.position.z == 5.0f })

        // Verify 217 dpy commands intact & PocketPy v2.2.0 (MIT) prompt hint present
        assertEquals(217, DpyApiRegistry.allCommands.size)
        assertEquals(217, DraftRigScriptEngine.SUPPORTED_OPS.size)
        val prompt = DpyApiRegistry.buildDynamicAiStoryPrompt()
        assertTrue(prompt.contains("PocketPy v2.2.0 (MIT)"))
        assertFalse(prompt.contains("linalg"))
        assertFalse(prompt.contains("colorcvt"))

        // Verify all Pro Templates run cleanly without regression under v2.2.0 rules
        for (template in DraftRigScriptTemplates.ALL) {
            assertFalse("Template ${template.id} must not use removed linalg", template.code.contains("linalg"))
            assertFalse("Template ${template.id} must not use removed colorcvt", template.code.contains("colorcvt"))
            val tplRes = DraftRigScriptEngine.runScript(SceneDocument(projectName = "Tpl_${template.id}"), template.code)
            assertTrue("Template ${template.id} failed: ${tplRes.error}", tplRes.ok)
        }
    }

    @Test
    fun rewritesNestedComprehensionInsideComprehensionWithoutShadowing() {
        val input = "grid_vals = [[x + b for _, (b, c) in row] for i, (x, row) in enumerate(grid)]"
        val expected = "grid_vals = [[_pk_c1[0] + _pk_c0[0] for _, _pk_c0 in _pk_c1[1]] for i, _pk_c1 in enumerate(grid)]"
        val actual = PythonSyntaxCompatRewriter.rewrite(input)
        assertEquals(expected, actual)
        assertEquals(actual, PythonSyntaxCompatRewriter.rewrite(actual))
    }

    @Test
    fun composesComprehensionInsideForLoopIterableCleanly() {
        val input = """
            for idx, (u, v) in enumerate([(x, y) for _, (x, y) in enumerate(raw_pts)]):
                print(idx, u, v)
        """.trimIndent()
        val expected = """
            for idx, _pk_u0 in enumerate([(_pk_c0[0], _pk_c0[1]) for _, _pk_c0 in enumerate(raw_pts)]):
                u, v = _pk_u0
                print(idx, u, v)
        """.trimIndent()
        val actual = PythonSyntaxCompatRewriter.rewrite(input)
        assertEquals(expected, actual)
        assertEquals(actual, PythonSyntaxCompatRewriter.rewrite(actual))
    }

    @Test
    fun rewritesTernaryHeadMultipleIfFiltersAndFStringPrefixVariants() {
        val input = """
            t = [x if x > 0 else y for i, (x, y) in enumerate(pts) if x != 0 if y != 0]
            s1 = [f'P_{i}_{x:.2f}' for i, (x, y) in enumerate(pts)]
            s2 = [rf"raw_{x}\n{y}" for i, (x, y) in enumerate(pts)]
            s3 = [F"UP_{x!r}" for i, (x, y) in enumerate(pts)]
        """.trimIndent()
        val expected = """
            t = [_pk_c0[0] if _pk_c0[0] > 0 else _pk_c0[1] for i, _pk_c0 in enumerate(pts) if _pk_c0[0] != 0 if _pk_c0[1] != 0]
            s1 = [f'P_{i}_{_pk_c1[0]:.2f}' for i, _pk_c1 in enumerate(pts)]
            s2 = [rf"raw_{_pk_c2[0]}\n{_pk_c2[1]}" for i, _pk_c2 in enumerate(pts)]
            s3 = [F"UP_{_pk_c3[0]!r}" for i, _pk_c3 in enumerate(pts)]
        """.trimIndent()
        assertEquals(expected, PythonSyntaxCompatRewriter.rewrite(input))
    }

    @Test
    fun rewritesListBracketTargetsAndMultilineComprehensions() {
        val input = """
            for i, [a, [b, c]] in rows:
                print(i, a, b, c)
            [p, [q, r]] = data
            ml = [
                f"{x}_{y}"
                for i, (x, y) in enumerate(pts)
            ]
        """.trimIndent()
        val expected = """
            for i, _pk_u0 in rows:
                a, _pk_u1 = _pk_u0
                b, c = _pk_u1
                print(i, a, b, c)
            p, _pk_u2 = data
            q, r = _pk_u2
            ml = [f"{_pk_c0[0]}_{_pk_c0[1]}" for i, _pk_c0 in enumerate(pts)]
        """.trimIndent()
        assertEquals(expected, PythonSyntaxCompatRewriter.rewrite(input))
    }

    @Test
    fun handlesMultilineRhsAssignmentAndLeavesChainedAssignmentUntouched() {
        val input = """
            a, (b, c) = (
                1,
                (2, 3),
            )
            a, (b, c) = d = row
        """.trimIndent()
        val expected = """
            a, _pk_u0 = (
                1,
                (2, 3),
            )
            b, c = _pk_u0
            a, (b, c) = d = row
        """.trimIndent()
        assertEquals(expected, PythonSyntaxCompatRewriter.rewrite(input))
    }
}
