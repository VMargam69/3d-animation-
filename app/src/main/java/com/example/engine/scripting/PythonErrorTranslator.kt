package com.example.engine.scripting

import androidx.annotation.Keep

@Keep
data class PythonTranspileWarning(
    val line: Int,
    val code: String,
    val message: String
)

@Keep
data class PythonTranspileResult(
    val code: String,
    val lineMap: List<Int> = emptyList(),
    val warnings: List<PythonTranspileWarning> = emptyList(),
    val cacheHit: Boolean = false,
    val elapsedUs: Long = 0L
) {
    fun mapLineToOriginal(transpiledLine: Int): Int {
        if (lineMap.isEmpty() || transpiledLine <= 0) return transpiledLine
        val idx = transpiledLine - 1
        return if (idx < lineMap.size) lineMap[idx] else lineMap.last()
    }
}

/**
 * Translates raw PocketPy / fallback Python errors into clear, line-accurate diagnostics
 * with actionable fix hints and explicit explanations of non-transpilable CPython limits
 * (multiple inheritance, async/await, __slots__, external C-extension libraries).
 */
object PythonErrorTranslator {

    private val tracebackLineRegex = Regex("""(File "draftrig_script\.py", line )(\d+)""")
    private val fallbackLineRegex = Regex("""(at line )(\d+)""")
    private val importModRegex = Regex("""(?:No module named|module)\s+['"]([A-Za-z0-9_.\-]+)['"]""")
    private val attrRegex = Regex("""has no attribute ['"]([A-Za-z0-9_]+)['"]""")
    private val nameRegex = Regex("""name ['"]([A-Za-z0-9_]+)['"] is not defined""")

    private val externalCExtensions = setOf(
        "numpy", "np", "scipy", "pandas", "torch", "tensorflow", "cv2", "PIL", "Pillow",
        "matplotlib", "sklearn", "trimesh", "open3d", "requests", "urllib3"
    )

    private val blockedSandboxModules = setOf(
        "os", "sys", "subprocess", "socket", "shutil", "pathlib", "ctypes", "multiprocessing", "threading"
    )

    fun translate(
        rawError: String,
        lineMap: List<Int> = emptyList(),
        originalSource: String = "",
        alreadyRemapped: Boolean = false
    ): String {
        val trimmed = rawError.trim()
        if (trimmed.isEmpty()) return ""

        var mapped = trimmed
        var detectedOrigLine: Int? = null

        if (!alreadyRemapped && lineMap.isNotEmpty()) {
            mapped = tracebackLineRegex.replace(mapped) { m ->
                val tLine = m.groupValues[2].toIntOrNull() ?: 1
                val orig = mapLine(lineMap, tLine)
                detectedOrigLine = orig
                "${m.groupValues[1]}$orig"
            }
            mapped = fallbackLineRegex.replace(mapped) { m ->
                val tLine = m.groupValues[2].toIntOrNull() ?: 1
                val orig = mapLine(lineMap, tLine)
                detectedOrigLine = orig
                "${m.groupValues[1]}$orig"
            }
        } else {
            val tbMatch = tracebackLineRegex.findAll(mapped).lastOrNull()
            if (tbMatch != null) {
                detectedOrigLine = tbMatch.groupValues[2].toIntOrNull()
            } else {
                val fbMatch = fallbackLineRegex.findAll(mapped).lastOrNull()
                if (fbMatch != null) {
                    detectedOrigLine = fbMatch.groupValues[2].toIntOrNull()
                }
            }
        }

        val hint = buildActionableHint(mapped, originalSource, detectedOrigLine)
        return if (hint.isNotEmpty() && !mapped.contains("Hint:")) {
            "$mapped\nHint: $hint"
        } else {
            mapped
        }
    }

    fun mapLine(lineMap: List<Int>, transpiledLine: Int): Int {
        if (lineMap.isEmpty() || transpiledLine <= 0) return transpiledLine
        val idx = transpiledLine - 1
        return if (idx < lineMap.size) lineMap[idx] else lineMap.last()
    }

    private fun buildActionableHint(
        error: String,
        originalSource: String,
        origLine: Int?
    ): String {
        val linePrefix = if (origLine != null) "Line $origLine: " else ""
        val sourceLine = if (origLine != null && originalSource.isNotEmpty()) {
            val allLines = originalSource.replace("\r\n", "\n").replace('\r', '\n').split('\n')
            allLines.getOrNull(origLine - 1)?.trim().orEmpty()
        } else {
            ""
        }

        // 1. Explicit non-transpilable CPython limits detection
        if (sourceLine.contains("async ") || sourceLine.contains("await ") ||
            error.contains("async") || error.contains("await")
        ) {
            return "${linePrefix}DraftRig's offline PocketPy sandbox does not support async/await coroutines. Rewrite as standard synchronous functions."
        }
        if (sourceLine.contains("__slots__") || error.contains("__slots__")) {
            return "${linePrefix}__slots__ is not supported in PocketPy v2.2.0. Remove __slots__ and assign instance attributes inside __init__."
        }
        if (Regex("""^class\s+[A-Za-z_][A-Za-z0-9_]*\s*\([^)]*,[^)]*\)\s*:""").containsMatchIn(sourceLine) ||
            error.contains("multiple inheritance", ignoreCase = true)
        ) {
            return "${linePrefix}Multiple inheritance is not supported in PocketPy v2.2.0. Use single inheritance or composition instead."
        }

        // 2. ImportError / ModuleNotFoundError
        if (error.contains("ImportError") || error.contains("ModuleNotFoundError")) {
            val mod = importModRegex.find(error)?.groupValues?.getOrNull(1).orEmpty()
            val rootMod = mod.substringBefore('.')
            return when {
                rootMod in externalCExtensions ->
                    "${linePrefix}External C-extension '$mod' is unavailable in this 100% offline sandbox. Use built-in 'dpy', 'math', 'colorsys', 'itertools', and 'statistics' instead."
                rootMod in blockedSandboxModules ->
                    "${linePrefix}Module '$mod' is blocked for offline sandbox security. Use 'dpy', 'math', 'colorsys', 'itertools', or 'statistics'."
                mod.isNotEmpty() ->
                    "${linePrefix}Module '$mod' is not bundled offline. Supported modules: dpy, math, colorsys, itertools, statistics, random, json, functools."
                else ->
                    "${linePrefix}Only offline built-in modules (dpy, math, colorsys, itertools, statistics, random, json) can be imported."
            }
        }

        // 3. AttributeError (with dpy command suggestion if not already included)
        if (error.contains("AttributeError")) {
            val badAttr = attrRegex.find(error)?.groupValues?.getOrNull(1).orEmpty()
            if (badAttr.isNotEmpty() && error.contains("dpy") && !error.contains("Did you mean")) {
                val best = suggestClosestDpyCommand(badAttr)
                if (best != null) {
                    return "${linePrefix}Unknown dpy command '$badAttr'. Did you mean dpy.$best()?"
                }
            }
            if (badAttr.isNotEmpty()) {
                return "${linePrefix}Attribute '$badAttr' does not exist on this object. Check spelling or verify the object type."
            }
            return "${linePrefix}Verify the attribute or dpy.* method name against the DraftRig API list."
        }

        // 4. TypeError
        if (error.contains("TypeError")) {
            return when {
                error.contains("missing required argument") ->
                    "${linePrefix}Pass all required positional or keyword arguments to the function call."
                error.contains("unexpected keyword argument") ->
                    "${linePrefix}Check parameter names in the function signature or dpy.* API."
                error.contains("not iterable") ->
                    "${linePrefix}Loop or unpacking target expects a list, tuple, or range()."
                else ->
                    "${linePrefix}Check argument count and value types (e.g., float vs str vs tuple)."
            }
        }

        // 5. NameError
        if (error.contains("NameError")) {
            val sym = nameRegex.find(error)?.groupValues?.getOrNull(1).orEmpty()
            if (sym in setOf("math", "colorsys", "itertools", "statistics", "dpy", "random", "json")) {
                return "${linePrefix}Add 'import $sym' at the top of your script."
            }
            return if (sym.isNotEmpty()) {
                "${linePrefix}Define '$sym' before using it, or check for a typo."
            } else {
                "${linePrefix}Ensure every variable and helper function is defined before use."
            }
        }

        // 6. SyntaxError / IndentationError
        if (error.contains("SyntaxError") || error.contains("IndentationError")) {
            return "${linePrefix}Check matching parentheses/brackets, colons after def/for/if, and consistent 4-space indentation."
        }

        return ""
    }

    private fun suggestClosestDpyCommand(badName: String): String? {
        var best: String? = null
        var bestDist = Int.MAX_VALUE
        for (spec in DpyApiRegistry.allCommands) {
            val d = levenshtein(badName, spec.op)
            if (d < bestDist) {
                bestDist = d
                best = spec.op
            }
        }
        return if (bestDist <= 6) best else null
    }

    private fun levenshtein(a: String, b: String): Int {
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
}
