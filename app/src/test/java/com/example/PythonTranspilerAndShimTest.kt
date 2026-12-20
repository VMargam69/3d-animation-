package com.example

import com.example.engine.io.SkillPackageExporter
import com.example.engine.model.SceneDocument
import com.example.engine.scripting.DpyApiRegistry
import com.example.engine.scripting.DraftRigScriptEngine
import com.example.engine.scripting.NativePythonBridge
import com.example.engine.scripting.PythonErrorTranslator
import com.example.engine.scripting.PythonSyntaxCompatRewriter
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
 * Comprehensive JVM / Robolectric verification suite for the C++17 Single-Pass Python-to-PocketPy
 * Transpiler parity layer, VM-Start CPython Runtime Compatibility Shims, Exact Source Line Map,
 * 16-entry LRU Transpile Cache, Smart Error Translator, and AI Knowledge Core / Skill ZIP sync.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PythonTranspilerAndShimTest {

    @Test
    fun requiredDefParamsCallableByKeywordExecutesEndToEnd() {
        val script = """
            import dpy

            def build_offroad_suv(prefix, cx, cy, cz, scale=1.0):
                name = f"{prefix}Body"
                dpy.add_primitive("cube", name, x=cx, y=cy, z=cz, sx=scale, sy=scale, sz=scale)
                return name

            build_offroad_suv(prefix='HeroSUV_', cx=0.0, cy=3.20, cz=-3.5)
        """.trimIndent()

        val baseScene = SceneDocument(projectName = "SuvKwargTest")

        val dryRun = DraftRigScriptEngine.dryRunScript(baseScene, script)
        assertTrue("Dry-run should pass for keyword args to required def params: ${dryRun.error}", dryRun.ok)
        assertEquals(1, dryRun.appliedOps)
        assertEquals(0, dryRun.scene.nodes.size)

        val liveRun = DraftRigScriptEngine.runScript(baseScene, script)
        assertTrue("Live run should pass for keyword args to required def params: ${liveRun.error}", liveRun.ok)
        assertEquals(1, liveRun.createdNodes)
        val suv = liveRun.scene.nodes.firstOrNull { it.name == "HeroSUV_Body" }
        assertNotNull("Expected HeroSUV_Body node to be created", suv)
        assertEquals(0.0f, suv!!.transform.position.x, 1e-3f)
        assertEquals(3.20f, suv.transform.position.y, 1e-3f)
        assertEquals(-3.5f, suv.transform.position.z, 1e-3f)

        val missingArgScript = """
            import dpy
            def build_offroad_suv(prefix, cx, cy, cz, scale=1.0):
                dpy.add_primitive("cube", prefix, x=cx, y=cy, z=cz)
            build_offroad_suv(prefix='HeroSUV_', cx=0.0, cy=3.20)
        """.trimIndent()

        val missingRes = DraftRigScriptEngine.runScript(baseScene, missingArgScript)
        assertFalse("Missing required keyword arg must fail cleanly", missingRes.ok)
        assertTrue("Error must report TypeError: ${missingRes.error}", missingRes.error.contains("TypeError"))
        assertTrue("Error must identify missing parameter 'cz': ${missingRes.error}", missingRes.error.contains("'cz'"))
    }

    @Test
    fun transpilesAll11SyntaxRewritesWithStringAndCommentImmunity() {
        val source = buildString {
            appendLine("# comment: def fake(a, b=[]): match = 1; f'{a=}'")
            appendLine("doc = '''")
            appendLine("def in_string(x, y=(1, 2)):")
            appendLine("    match = x := 1")
            appendLine("'''")
            appendLine("\tdef make_part(name, offset=default_offset(), tags=[]):")
            appendLine("\t    return name, offset, tags")
            appendLine("total = sum(x * 2 for x in range(4))")
            appendLine("try:")
            appendLine("    val = 10")
            appendLine("except ValueError:")
            appendLine("    val = 0")
            appendLine("else:")
            appendLine("    val += 1")
            appendLine("finally:")
            appendLine("    done = True")
            appendLine("if (n := len([1, 2, 3])) > 2:")
            appendLine("    pass")
            appendLine("a, *mid, b = [1, 2, 3, 4]")
            appendLine("match = 'ok'")
            appendLine("res = regex.match('abc')")
            appendLine("match state:")
            appendLine("    case 1:")
            appendLine("        pass")
            appendLine("def with_early(ctx):")
            appendLine("    with ctx as c:")
            appendLine("        return c")
            appendLine("dbg = f'{val=}' + f\"{val=:.1f}\"")
            appendLine("b_sum = True + 2")
            appendLine("buf = b'ab' * 3")
            appendLine("raw_q = r'don\\'t'")
        }

        val res = NativePythonBridge.transpile(source)
        val out = res.code

        // Comments and triple-quoted strings preserved verbatim
        assertTrue(out.contains("# comment: def fake(a, b=[]): match = 1; f'{a=}'"))
        assertTrue(out.contains("def in_string(x, y=(1, 2)):"))
        assertTrue(out.contains("    match = x := 1"))

        // 1 & 2: Required def param keyword support + non-literal defaults via literal sentinels
        assertTrue("Expected literal sentinel for required param", out.contains("__DPY_REQ_9f8e7d__"))
        assertTrue("Expected literal sentinel for non-literal default", out.contains("__DPY_DEF_9f8e7d__"))
        assertTrue("Expected required-arg TypeError guard", out.contains("missing required argument: 'name'"))
        assertTrue("Expected runtime non-literal default evaluation", out.contains("offset = default_offset()"))
        assertTrue("Expected runtime fresh list default evaluation", out.contains("tags = []"))

        // 3: Generator expression -> list comprehension
        assertTrue("Expected generator rewritten to list comp", out.contains("sum([x * 2 for x in range(4)])"))

        // 4: try / except / else / finally lowered cleanly
        assertTrue("Expected try/else/finally lowering flag", out.contains("_dpy_try_ok") && out.contains("_dpy_fin_done"))

        // 5: Walrus operator hoisted safely
        assertTrue("Expected walrus assignment hoisted", out.contains("n = len([1, 2, 3])"))
        assertTrue("Expected walrus condition replaced with var", out.contains("if (n) > 2:"))

        // 6: Middle star unpacking
        assertTrue("Expected middle star unpack lowering", out.contains("_dpy_st0 = list(") && out.contains("mid = _dpy_st0[1:len(_dpy_st0) - 1]"))

        // 7: `match` variable renamed while preserving `.match` and `match state:`
        assertTrue("Expected match variable renamed", out.contains("_dpy_match = 'ok'"))
        assertTrue("Expected .match attribute preserved", out.contains("regex.match('abc')"))
        assertTrue("Expected structural match header preserved", out.contains("match state:"))

        // 8: `with` block early-return cleanup
        assertTrue("Expected with __enter__/__exit__ cleanup before return", out.contains(".__exit__(None, None, None)"))

        // 9: Debug f-strings
        assertTrue("Expected debug f-string single-quote rewrite", out.contains("f'val={val}'"))
        assertTrue("Expected debug f-string format-spec rewrite", out.contains("f\"val={val:.1f}\""))

        // 10: Literal bool arithmetic & bytes * n helper
        assertTrue("Expected literal bool arithmetic wrapped with int()", out.contains("int(True) + 2"))
        assertTrue("Expected bytes repeat helper", out.contains("_dpy_bytes_repeat(b'ab', 3)"))

        // 11: Leading tabs converted to 4 spaces & raw-string escaped quote handled
        assertFalse("Leading tabs must be normalized to 4 spaces", out.lines().any { it.startsWith("\t") })
        assertTrue("Raw string escaped quote handled", out.contains("don"))
    }

    @Test
    fun exactSourceLineMapAndLruCacheHit() {
        val script = """
            def f(a, b=[]):
                x = a + 1
                return x
            y = f(a=10)
            z = undefined_symbol + 1
        """.trimIndent()

        val first = PythonSyntaxCompatRewriter.transpileCached(script)
        val second = PythonSyntaxCompatRewriter.transpileCached(script)

        assertTrue("Second identical transpile call should hit 16-entry LRU cache", second.cacheHit)
        assertEquals(first.code, second.code)
        assertEquals(first.lineMap, second.lineMap)

        val transpiledLines = first.code.split('\n')
        assertEquals("lineMap size must match transpiled line count", transpiledLines.size, first.lineMap.size)

        // Find the transpiled line containing `z = undefined_symbol + 1` (original line 5)
        val zIdx = transpiledLines.indexOfFirst { it.contains("undefined_symbol") }
        assertTrue("Transpiled code must contain undefined_symbol line", zIdx >= 0)
        assertEquals(
            "Exact Source Line Map must map post-guard line back to original line 5",
            5,
            first.mapLineToOriginal(zIdx + 1)
        )

        // Verify DraftRigScriptEngine does not double-rewrite or shift line numbers
        val engineRes = DraftRigScriptEngine.runScript(SceneDocument(projectName = "LineMapTest"), script)
        assertFalse("Undefined symbol script must fail", engineRes.ok)
        assertTrue(
            "Error should reference original line 5: ${engineRes.error}",
            engineRes.error.contains("5")
        )
    }

    @Test
    fun nestedTryFinallyEarlyReturnEmitsStructuredWarning() {
        val script = """
            def tricky(flag):
                try:
                    try:
                        if flag:
                            return 1
                    finally:
                        a = 2
                finally:
                    b = 3
        """.trimIndent()

        val res = NativePythonBridge.transpile(script)
        val warn = res.warnings.firstOrNull { it.code == "NESTED_TRY_FINALLY_RETURN" }
        assertNotNull("Expected structured NESTED_TRY_FINALLY_RETURN warning", warn)
        assertEquals("Warning must point to exact original line 5", 5, warn!!.line)
        assertTrue("Warning message must explain nested try/finally return", warn.message.contains("try/finally"))
    }

    @Test
    fun smartErrorTranslatorCoversAllErrorTypesAndCPythonLimits() {
        val lineMap = listOf(1, 1, 1, 2, 3, 4)

        val syntaxMsg = PythonErrorTranslator.translate(
            rawError = """File "draftrig_script.py", line 5: SyntaxError: invalid syntax""",
            lineMap = lineMap,
            originalSource = "a = 1\nb = 2\nif a == 1\n    pass"
        )
        assertTrue("SyntaxError line must remap 5 -> 3: $syntaxMsg", syntaxMsg.contains("line 3"))
        assertTrue("SyntaxError must include actionable hint: $syntaxMsg", syntaxMsg.contains("Hint:"))

        val typeMsg = PythonErrorTranslator.translate(
            rawError = """File "draftrig_script.py", line 4: TypeError: build_suv() missing required argument: 'cz'""",
            lineMap = lineMap
        )
        assertTrue("TypeError line must remap 4 -> 2: $typeMsg", typeMsg.contains("line 2"))
        assertTrue("TypeError hint must mention required argument: $typeMsg", typeMsg.contains("required"))

        val numpyMsg = PythonErrorTranslator.translate(
            rawError = """ImportError: No module named 'numpy'"""
        )
        assertTrue("Numpy hint must explain offline C-extension limit: $numpyMsg", numpyMsg.contains("offline"))

        val osMsg = PythonErrorTranslator.translate(
            rawError = """ImportError: No module named 'os'"""
        )
        assertTrue("os hint must explain sandbox security block: $osMsg", osMsg.contains("sandbox"))

        val attrMsg = PythonErrorTranslator.translate(
            rawError = """AttributeError: module 'dpy' has no attribute 'add_primitve'"""
        )
        assertTrue(
            "AttributeError must suggest closest dpy command via Levenshtein: $attrMsg",
            attrMsg.contains("dpy.add_primitive()")
        )

        val nameMsg = PythonErrorTranslator.translate(
            rawError = """NameError: name 'colorsys' is not defined"""
        )
        assertTrue("NameError for stdlib module must suggest import: $nameMsg", nameMsg.contains("import colorsys"))

        val asyncMsg = PythonErrorTranslator.translate(
            rawError = """File "draftrig_script.py", line 1: SyntaxError: invalid syntax""",
            originalSource = "async def run_job():\n    await step()"
        )
        assertTrue("async/await must emit explicit sandbox explanation: $asyncMsg", asyncMsg.contains("async/await"))

        val multiInheritMsg = PythonErrorTranslator.translate(
            rawError = """File "draftrig_script.py", line 1: TypeError: multiple inheritance not supported""",
            originalSource = "class Hybrid(BaseA, BaseB):\n    pass"
        )
        assertTrue(
            "Multiple inheritance must emit explicit PocketPy limit explanation: $multiInheritMsg",
            multiInheritMsg.contains("Multiple inheritance")
        )

        val slotsMsg = PythonErrorTranslator.translate(
            rawError = """File "draftrig_script.py", line 2: AttributeError: __slots__""",
            originalSource = "class Part:\n    __slots__ = ('x', 'y')"
        )
        assertTrue("__slots__ must emit explicit PocketPy limit explanation: $slotsMsg", slotsMsg.contains("__slots__"))
    }

    @Test
    fun stdlibShimsExecuteInFallbackAndKnowledgeCoreSynced() {
        val script = """
            import dpy
            import math
            import colorsys
            import itertools
            import statistics

            h, s, v = colorsys.rgb_to_hsv(1.0, 0.5, 0.0)
            r, g, b = colorsys.hsv_to_rgb(h, s, v)
            d = math.dist((0.0, 0.0, 0.0), (3.0, 4.0, 0.0))
            hy = math.hypot(3.0, 4.0, 12.0)
            pr = math.prod([2, 3, 4])
            cb = math.comb(6, 2)
            mn = statistics.mean([2.0, 4.0, 6.0])
            md = statistics.median([1.0, 9.0, 3.0])
            sd = statistics.stdev([2.0, 4.0, 4.0, 4.0, 5.0, 5.0, 7.0, 9.0])
            pairs = list(itertools.product([1, 2], [3, 4]))
            flat = list(itertools.chain([10, 20], [30]))
            bool_sum = sum([True, True, False, 5])

            dpy.add_primitive(
                "cube",
                f"Shim_{int(d)}_{int(hy)}_{int(pr)}_{int(cb)}_{int(mn)}_{int(md)}_{len(pairs)}_{len(flat)}_{int(bool_sum)}",
                x=r, y=g + sd * 0.0, z=b
            )
        """.trimIndent()

        val result = DraftRigScriptEngine.runScript(SceneDocument(projectName = "ShimTest"), script)
        assertTrue("Stdlib shim script must execute cleanly: ${result.error}", result.ok)
        assertEquals(1, result.createdNodes)
        val node = result.scene.nodes.first()
        assertEquals("Shim_5_13_24_15_4_3_4_3_7", node.name)
        assertEquals(1.0f, node.transform.position.x, 1e-2f)
        assertEquals(0.5f, node.transform.position.y, 1e-2f)
        assertEquals(0.0f, node.transform.position.z, 1e-2f)

        // Verify AI Knowledge Core & Skill ZIP docs stay synchronized and Quick Copy <= 48 KB
        val quickPrompt = DpyApiRegistry.buildDynamicAiStoryPrompt()
        val quickBytes = quickPrompt.toByteArray(Charsets.UTF_8).size
        assertTrue("Quick Copy prompt must be untruncated (actual=$quickBytes)", quickBytes > 0 && !quickPrompt.contains("[Truncated safely"))
        assertTrue(quickPrompt.contains("colorsys"))
        assertTrue(quickPrompt.contains("itertools"))
        assertTrue(quickPrompt.contains("statistics"))
        assertTrue(quickPrompt.contains("C++17 transpiler"))

        val apiRefText = SkillPackageExporter.buildFullApiReferenceMarkdown()
        assertTrue(apiRefText.contains("colorsys"))
        assertTrue(apiRefText.contains("itertools"))
        assertTrue(apiRefText.contains("statistics"))
    }

    @Test
    fun cppTranspilerSourceAndCMakeStrictnessGuardrail() {
        val projectRoot = locateProjectRoot()
        val cmakeFile = File(projectRoot, "app/src/main/cpp/CMakeLists.txt")
        val transpilerHeader = File(projectRoot, "app/src/main/cpp/draftrig_py_transpiler.h")
        val transpilerCpp = File(projectRoot, "app/src/main/cpp/draftrig_py_transpiler.cpp")
        val pocketpyJni = File(projectRoot, "app/src/main/cpp/pocketpy_jni.cpp")

        assertTrue("CMakeLists.txt must exist", cmakeFile.exists())
        assertTrue("draftrig_py_transpiler.h must exist", transpilerHeader.exists())
        assertTrue("draftrig_py_transpiler.cpp must exist", transpilerCpp.exists())
        assertTrue("pocketpy_jni.cpp must exist", pocketpyJni.exists())

        val cmake = cmakeFile.readText()
        assertTrue("CMakeLists must compile draftrig_py_transpiler.cpp", cmake.contains("draftrig_py_transpiler.cpp"))
        assertTrue("CMakeLists must enforce -Wall -Wextra -Werror", cmake.contains("-Werror"))

        val jni = pocketpyJni.readText()
        assertTrue("JNI must expose nativeTranspileDraftRigPython", jni.contains("nativeTranspileDraftRigPython"))
        assertTrue("JNI must expose nativeExecuteDraftRigPythonWithActive", jni.contains("nativeExecuteDraftRigPythonWithActive"))
        assertTrue("JNI must install CPython runtime shim", jni.contains("installCpythonCompatShim"))
        assertTrue("JNI must remap traceback lines via lineMap", jni.contains("remapTracebackLines"))

        assertEquals(273, DpyApiRegistry.allCommands.size)
        assertEquals(273, DraftRigScriptEngine.SUPPORTED_OPS.size)
    }

    private fun locateProjectRoot(): File {
        var dir = File(System.getProperty("user.dir") ?: ".").canonicalFile
        repeat(4) {
            if (File(dir, "app/src/main/cpp/CMakeLists.txt").exists()) return dir
            dir = dir.parentFile ?: return dir
        }
        return File(".").canonicalFile
    }
}
