package com.example.engine.scripting

import androidx.annotation.Keep
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToLong
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan
import kotlin.math.truncate

data class PythonExecutionResult(
    val ok: Boolean,
    val error: String = "",
    val logs: List<String> = emptyList(),
    val commands: List<JSONObject> = emptyList(),
    val elapsedMs: Long = 0L,
    val usedNativePocketPy: Boolean = false,
    val warnings: List<PythonTranspileWarning> = emptyList(),
    val transpileCacheHit: Boolean = false,
    val transpileUs: Long = 0L
)

/**
 * Sandboxed JNI bridge to PocketPy v2.2.0 (`libdraftrig_native.so`) backed by the C++17
 * Single-Pass Lexer + Mini-AST Transpiler (`draftrig_py_transpiler.cpp`), with a deterministic
 * pure-Kotlin fallback interpreter for headless JVM Robolectric unit tests when `.so` is absent.
 */
@Keep
object NativePythonBridge {

    const val MAX_SCRIPT_COMMANDS: Int = 500
    const val DEFAULT_TIMEOUT_MS: Long = 2000L
    const val MAX_TIMEOUT_MS: Long = 30_000L

    private const val MAX_LOG_LINES = 200
    private const val MAX_FALLBACK_STEPS = 50_000

    private const val DPY_REQ_SENTINEL = "__DPY_REQ_9f8e7d__"
    private const val DPY_DEF_SENTINEL = "__DPY_DEF_9f8e7d__"

    private val ALLOWED_MODULES = setOf(
        "dpy", "math", "colorsys", "itertools", "statistics", "random", "json", "functools"
    )

    val isPocketPyAvailable: Boolean = try {
        System.loadLibrary("draftrig_native")
        true
    } catch (_: Throwable) {
        false
    }

    @Keep
    @JvmStatic
    private external fun nativeExecuteDraftRigPython(
        sourceUtf8: ByteArray,
        maxCommands: Int,
        timeoutMs: Long
    ): ByteArray

    @Keep
    @JvmStatic
    private external fun nativeExecuteDraftRigPythonWithActive(
        sourceUtf8: ByteArray,
        maxCommands: Int,
        timeoutMs: Long,
        activeNodeNameUtf8: ByteArray
    ): ByteArray

    @Keep
    @JvmStatic
    private external fun nativeTranspileDraftRigPython(
        sourceUtf8: ByteArray
    ): ByteArray

    /**
     * Transpiles CPython 3 source for PocketPy v2.2.0 via the C++17 native transpiler on Android
     * (with 16-entry FNV-1a64 LRU cache), or pure-JVM parity fallback on headless Robolectric.
     */
    fun transpile(sourceCode: String): PythonTranspileResult {
        if (sourceCode.isEmpty()) return PythonTranspileResult(code = "")
        if (isPocketPyAvailable) {
            try {
                val rawBytes = nativeTranspileDraftRigPython(sourceCode.toByteArray(Charsets.UTF_8))
                return parseTranspileJson(String(rawBytes, Charsets.UTF_8))
            } catch (_: UnsatisfiedLinkError) {
                // Fall back cleanly on JVM or partial native linkage
            }
        }
        return PythonSyntaxCompatRewriter.transpileCached(sourceCode)
    }

    fun execute(
        sourceCode: String,
        maxCommands: Int = MAX_SCRIPT_COMMANDS,
        timeoutMs: Long = DEFAULT_TIMEOUT_MS,
        activeNodeName: String = ""
    ): PythonExecutionResult {
        val safeMax = maxCommands.coerceIn(1, MAX_SCRIPT_COMMANDS)
        val safeTimeout = timeoutMs.coerceIn(50L, MAX_TIMEOUT_MS)
        if (sourceCode.isBlank()) {
            return PythonExecutionResult(
                ok = false,
                error = "Script is empty. Enter Python code or tap a template.",
                usedNativePocketPy = isPocketPyAvailable
            )
        }

        // Single Source of Truth: On Android native, pass RAW unmodified `sourceCode` straight to
        // C++17 `draftrig_py_transpiler` (ZERO Kotlin double-rewriting & ZERO line-offset prefix).
        if (isPocketPyAvailable) {
            try {
                val rawBytes = nativeExecuteDraftRigPythonWithActive(
                    sourceCode.toByteArray(Charsets.UTF_8),
                    safeMax,
                    safeTimeout,
                    activeNodeName.toByteArray(Charsets.UTF_8)
                )
                return parseNativeJsonResponse(String(rawBytes, Charsets.UTF_8), sourceCode)
            } catch (_: UnsatisfiedLinkError) {
                // Fall back cleanly on JVM or partial native linkage
            } catch (t: Throwable) {
                return PythonExecutionResult(
                    ok = false,
                    error = PythonErrorTranslator.translate(
                        rawError = t.message ?: "Native PocketPy execution failed",
                        originalSource = sourceCode
                    ),
                    usedNativePocketPy = true
                )
            }
        }
        return evaluateKotlinFallback(sourceCode, safeMax, safeTimeout, activeNodeName)
    }

    private fun parseTranspileJson(rawJson: String): PythonTranspileResult {
        val root = JSONObject(rawJson)
        val code = root.optString("code", "")
        val lineMapArr = root.optJSONArray("lineMap")
        val lineMap = ArrayList<Int>(lineMapArr?.length() ?: 0)
        if (lineMapArr != null) {
            for (i in 0 until lineMapArr.length()) {
                lineMap.add(lineMapArr.optInt(i, i + 1))
            }
        }
        val warnArr = root.optJSONArray("warnings")
        val warnings = ArrayList<PythonTranspileWarning>(warnArr?.length() ?: 0)
        if (warnArr != null) {
            for (i in 0 until warnArr.length()) {
                warnArr.optJSONObject(i)?.let { w ->
                    warnings.add(
                        PythonTranspileWarning(
                            line = w.optInt("line", 1),
                            code = w.optString("code", ""),
                            message = w.optString("message", "")
                        )
                    )
                }
            }
        }
        return PythonTranspileResult(
            code = code,
            lineMap = lineMap,
            warnings = warnings,
            cacheHit = root.optBoolean("cacheHit", false),
            elapsedUs = root.optLong("elapsedUs", 0L)
        )
    }

    private fun parseNativeJsonResponse(rawJson: String, originalSource: String): PythonExecutionResult {
        val root = JSONObject(rawJson)
        val ok = root.optBoolean("ok", false)
        val rawError = root.optString("error", "")
        val elapsedMs = root.optLong("elapsedMs", 0L)
        val cacheHit = root.optBoolean("cacheHit", false)
        val transpileUs = root.optLong("transpileUs", 0L)

        val logsArr = root.optJSONArray("logs")
        val logs = ArrayList<String>(logsArr?.length() ?: 0)
        if (logsArr != null) {
            for (i in 0 until logsArr.length()) {
                logs.add(logsArr.optString(i, ""))
            }
        }

        val cmdArr = root.optJSONArray("commands")
        val commands = ArrayList<JSONObject>(cmdArr?.length() ?: 0)
        if (cmdArr != null) {
            for (i in 0 until cmdArr.length()) {
                cmdArr.optJSONObject(i)?.let { commands.add(it) }
            }
        }

        val lineMapArr = root.optJSONArray("lineMap")
        val lineMap = ArrayList<Int>(lineMapArr?.length() ?: 0)
        if (lineMapArr != null) {
            for (i in 0 until lineMapArr.length()) {
                lineMap.add(lineMapArr.optInt(i, i + 1))
            }
        }

        val warnArr = root.optJSONArray("warnings")
        val warnings = ArrayList<PythonTranspileWarning>(warnArr?.length() ?: 0)
        if (warnArr != null) {
            for (i in 0 until warnArr.length()) {
                warnArr.optJSONObject(i)?.let { w ->
                    warnings.add(
                        PythonTranspileWarning(
                            line = w.optInt("line", 1),
                            code = w.optString("code", ""),
                            message = w.optString("message", "")
                        )
                    )
                }
            }
        }

        val friendlyError = if (!ok && rawError.isNotBlank()) {
            PythonErrorTranslator.translate(
                rawError = rawError,
                lineMap = lineMap,
                originalSource = originalSource,
                alreadyRemapped = true
            )
        } else {
            rawError
        }

        return PythonExecutionResult(
            ok = ok,
            error = friendlyError,
            logs = logs,
            commands = if (ok) commands else emptyList(),
            elapsedMs = elapsedMs,
            usedNativePocketPy = true,
            warnings = warnings,
            transpileCacheHit = cacheHit,
            transpileUs = transpileUs
        )
    }

    // ---------- Pure-Kotlin Deterministic Fallback Interpreter (JVM Tests) ----------

    private data class LogicalLine(val lineNo: Int, val indent: Int, val text: String)

    private data class FallbackParam(val name: String, val defaultExpr: String?)

    private data class FallbackFunction(
        val name: String,
        val params: List<FallbackParam>,
        val bodyLines: List<LogicalLine>
    )

    private class ReturnSignal(val value: Any?) : RuntimeException()

    private class ScriptAbortException(message: String) : RuntimeException(message)

    private data class PipePrimMeta(
        val kind: String,
        val size: Triple<Double, Double, Double>,
        val rot: Triple<Double, Double, Double>,
        val color: String,
        val metallic: Double,
        val roughness: Double,
        val emission: Double
    )

    private class FallbackNodeHandle(
        val name: String,
        var loc: Triple<Double, Double, Double> = Triple(0.0, 0.0, 0.0),
        var rot: Triple<Double, Double, Double> = Triple(0.0, 0.0, 0.0),
        var scl: Triple<Double, Double, Double> = Triple(1.0, 1.0, 1.0),
        var half: Triple<Double, Double, Double> = Triple(0.5, 0.5, 0.5),
        var segments: Int? = null,
        var smoothLevels: Int = 0,
        var meta: PipePrimMeta? = null
    )

    private class DpyPipeOp(
        val op: String,
        val args: Map<String, Any?>
    )

    private class FallbackEnv(
        val maxCommands: Int,
        val deadlineNs: Long,
        var activeNodeName: String = ""
    ) {
        val vars = LinkedHashMap<String, Any?>().apply {
            put("_DPY_REQ", DPY_REQ_SENTINEL)
            put("_DPY_DEF", DPY_DEF_SENTINEL)
        }
        val functions = LinkedHashMap<String, FallbackFunction>()
        val logs = ArrayList<String>()
        val commands = ArrayList<JSONObject>()
        var steps = 0
        var pipeSeq = 0
        var pipeTmpSeq = 0

        fun nextPipeName(): String {
            pipeSeq++
            return "_pipe_$pipeSeq"
        }

        fun nextPipeTmpName(): String {
            pipeTmpSeq++
            return "_pipe_tmp_$pipeTmpSeq"
        }

        fun tick() {
            steps++
            if (steps > MAX_FALLBACK_STEPS || System.nanoTime() > deadlineNs) {
                throw ScriptAbortException("Script timed out (infinite loop protection)")
            }
        }

        fun pushCommand(cmd: JSONObject) {
            tick()
            if (commands.size >= maxCommands) {
                throw ScriptAbortException("Command limit exceeded (max $maxCommands ops)")
            }
            commands.add(cmd)
        }
    }

    internal fun evaluateKotlinFallback(
        sourceCode: String,
        maxCommands: Int = MAX_SCRIPT_COMMANDS,
        timeoutMs: Long = DEFAULT_TIMEOUT_MS,
        activeNodeName: String = ""
    ): PythonExecutionResult {
        val startNs = System.nanoTime()
        val deadlineNs = startNs + timeoutMs * 1_000_000L
        val env = FallbackEnv(
            maxCommands = maxCommands,
            deadlineNs = deadlineNs,
            activeNodeName = activeNodeName
        )

        val transpiled = PythonSyntaxCompatRewriter.transpileCached(sourceCode)
        for (w in transpiled.warnings) {
            if (env.logs.size < MAX_LOG_LINES) {
                env.logs.add("[Transpiler Warning L${w.line}] ${w.message}")
            }
        }

        return try {
            val lines = tokenizeLogicalLines(transpiled.code)
            execBlock(lines, 0, lines.size, env)
            val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(0L)
            PythonExecutionResult(
                ok = true,
                logs = env.logs,
                commands = env.commands,
                elapsedMs = elapsedMs,
                usedNativePocketPy = false,
                warnings = transpiled.warnings,
                transpileCacheHit = transpiled.cacheHit,
                transpileUs = transpiled.elapsedUs
            )
        } catch (e: ScriptAbortException) {
            val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(0L)
            PythonExecutionResult(
                ok = false,
                error = PythonErrorTranslator.translate(
                    rawError = e.message ?: "Script error",
                    lineMap = transpiled.lineMap,
                    originalSource = sourceCode,
                    alreadyRemapped = false
                ),
                logs = env.logs,
                commands = emptyList(),
                elapsedMs = elapsedMs,
                usedNativePocketPy = false,
                warnings = transpiled.warnings,
                transpileCacheHit = transpiled.cacheHit,
                transpileUs = transpiled.elapsedUs
            )
        } catch (t: Throwable) {
            val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(0L)
            PythonExecutionResult(
                ok = false,
                error = PythonErrorTranslator.translate(
                    rawError = t.message ?: "Syntax or runtime error",
                    lineMap = transpiled.lineMap,
                    originalSource = sourceCode,
                    alreadyRemapped = false
                ),
                logs = env.logs,
                commands = emptyList(),
                elapsedMs = elapsedMs,
                usedNativePocketPy = false,
                warnings = transpiled.warnings,
                transpileCacheHit = transpiled.cacheHit,
                transpileUs = transpiled.elapsedUs
            )
        }
    }

    private fun stripInlineComment(line: String): String {
        var inSingle = false
        var inDouble = false
        var escaped = false
        for (i in line.indices) {
            val c = line[i]
            if (escaped) {
                escaped = false
                continue
            }
            if (c == '\\' && (inSingle || inDouble)) {
                escaped = true
                continue
            }
            if (c == '\'' && !inDouble) inSingle = !inSingle
            else if (c == '"' && !inSingle) inDouble = !inDouble
            else if (c == '#' && !inSingle && !inDouble) {
                return line.substring(0, i)
            }
        }
        return line
    }

    private fun bracketDelta(text: String): Int {
        var delta = 0
        var inSingle = false
        var inDouble = false
        var escaped = false
        for (c in text) {
            if (escaped) {
                escaped = false
                continue
            }
            if (c == '\\' && (inSingle || inDouble)) {
                escaped = true
                continue
            }
            if (c == '\'' && !inDouble) inSingle = !inSingle
            else if (c == '"' && !inSingle) inDouble = !inDouble
            else if (!inSingle && !inDouble) {
                when (c) {
                    '(', '[', '{' -> delta++
                    ')', ']', '}' -> delta--
                }
            }
        }
        return delta
    }

    private fun tokenizeLogicalLines(source: String): List<LogicalLine> {
        val rawLines = source.replace("\r\n", "\n").replace('\r', '\n').split('\n')
        val result = ArrayList<LogicalLine>()
        var i = 0
        while (i < rawLines.size) {
            val stripped = stripInlineComment(rawLines[i])
            if (stripped.isBlank()) {
                i++
                continue
            }
            val startLineNo = i + 1
            val indent = countIndent(stripped)
            val sb = StringBuilder(stripped.trim())
            var depth = bracketDelta(stripped)
            while (depth > 0 && i + 1 < rawLines.size) {
                i++
                val nextStripped = stripInlineComment(rawLines[i]).trim()
                if (nextStripped.isNotEmpty()) {
                    sb.append(' ').append(nextStripped)
                    depth += bracketDelta(nextStripped)
                }
            }
            if (depth != 0) {
                throw ScriptAbortException("SyntaxError at line $startLineNo: unmatched brackets")
            }
            result.add(LogicalLine(startLineNo, indent, sb.toString()))
            i++
        }
        return result
    }

    private fun countIndent(line: String): Int {
        var count = 0
        for (c in line) {
            when (c) {
                ' ' -> count++
                '\t' -> count += 4
                else -> break
            }
        }
        return count
    }

    private fun findBlockEnd(lines: List<LogicalLine>, bodyStart: Int, parentIndent: Int): Int {
        var idx = bodyStart
        while (idx < lines.size && lines[idx].indent > parentIndent) {
            idx++
        }
        return idx
    }

    private fun execBlock(lines: List<LogicalLine>, start: Int, end: Int, env: FallbackEnv) {
        var idx = start
        while (idx < end) {
            env.tick()
            val line = lines[idx]
            val stmt = line.text

            when {
                stmt == "pass" -> idx++

                stmt.startsWith("import ") -> {
                    val mods = stmt.removePrefix("import ").split(',').map { it.trim().substringBefore(" as ").trim() }
                    for (m in mods) {
                        if (m !in ALLOWED_MODULES) {
                            throw ScriptAbortException("ImportError at line ${line.lineNo}: module '$m' is disabled in DraftRig sandbox")
                        }
                    }
                    idx++
                }

                stmt.startsWith("from ") -> {
                    val mod = stmt.removePrefix("from ").substringBefore(" import ").trim()
                    if (mod !in ALLOWED_MODULES) {
                        throw ScriptAbortException("ImportError at line ${line.lineNo}: module '$mod' is disabled in DraftRig sandbox")
                    }
                    idx++
                }

                stmt.startsWith("def ") && stmt.endsWith(":") -> {
                    val header = stmt.removePrefix("def ").removeSuffix(":").trim()
                    val lp = header.indexOf('(')
                    val rp = header.lastIndexOf(')')
                    if (lp <= 0 || rp <= lp) {
                        throw ScriptAbortException("SyntaxError at line ${line.lineNo}: invalid def header")
                    }
                    val fnName = header.substring(0, lp).trim()
                    val paramsRaw = header.substring(lp + 1, rp).trim()
                    val params = if (paramsRaw.isEmpty()) emptyList() else splitTopLevel(paramsRaw, ',')
                        .filter { it.isNotEmpty() && !it.startsWith("*") && it != "/" }
                        .map { rawP ->
                            val eq = findTopLevelAssignment(rawP)
                            if (eq > 0) {
                                FallbackParam(
                                    name = rawP.substring(0, eq).substringBefore(':').trim(),
                                    defaultExpr = rawP.substring(eq + 1).trim()
                                )
                            } else {
                                FallbackParam(name = rawP.substringBefore(':').trim(), defaultExpr = null)
                            }
                        }
                    val bodyStart = idx + 1
                    val bodyEnd = findBlockEnd(lines, bodyStart, line.indent)
                    env.functions[fnName] = FallbackFunction(fnName, params, lines.subList(bodyStart, bodyEnd))
                    idx = bodyEnd
                }

                stmt == "return" || stmt.startsWith("return ") -> {
                    val expr = stmt.removePrefix("return").trim()
                    val value = if (expr.isEmpty()) null else evalExpr(expr, env, line.lineNo)
                    throw ReturnSignal(value)
                }

                stmt.startsWith("raise ") -> {
                    val msg = stmt.removePrefix("raise ").trim()
                    throw ScriptAbortException("$msg at line ${line.lineNo}")
                }

                stmt.startsWith("for ") && stmt.endsWith(":") -> {
                    val header = stmt.removePrefix("for ").removeSuffix(":").trim()
                    val inPos = header.indexOf(" in ")
                    if (inPos <= 0) throw ScriptAbortException("SyntaxError at line ${line.lineNo}: invalid for loop")
                    val targetExpr = header.substring(0, inPos).trim()
                    val iterExpr = header.substring(inPos + 4).trim()
                    val bodyStart = idx + 1
                    val bodyEnd = findBlockEnd(lines, bodyStart, line.indent)
                    val iterable = evalIterable(iterExpr, env, line.lineNo)
                    for (item in iterable) {
                        env.tick()
                        assignFlatTarget(targetExpr, item, env, line.lineNo)
                        execBlock(lines, bodyStart, bodyEnd, env)
                    }
                    idx = bodyEnd
                }

                stmt.startsWith("while ") && stmt.endsWith(":") -> {
                    val condExpr = stmt.removePrefix("while ").removeSuffix(":").trim()
                    val bodyStart = idx + 1
                    val bodyEnd = findBlockEnd(lines, bodyStart, line.indent)
                    while (toBool(evalExpr(condExpr, env, line.lineNo))) {
                        env.tick()
                        execBlock(lines, bodyStart, bodyEnd, env)
                    }
                    idx = bodyEnd
                }

                stmt.startsWith("if ") && stmt.endsWith(":") -> {
                    val condExpr = stmt.removePrefix("if ").removeSuffix(":").trim()
                    val bodyStart = idx + 1
                    val bodyEnd = findBlockEnd(lines, bodyStart, line.indent)
                    if (toBool(evalExpr(condExpr, env, line.lineNo))) {
                        execBlock(lines, bodyStart, bodyEnd, env)
                    }
                    idx = bodyEnd
                }

                stmt.startsWith("if ") && findTopLevelColon(stmt) > 0 -> {
                    val colon = findTopLevelColon(stmt)
                    val condExpr = stmt.substring(3, colon).trim()
                    val inlineBody = stmt.substring(colon + 1).trim()
                    if (toBool(evalExpr(condExpr, env, line.lineNo))) {
                        execBlock(listOf(LogicalLine(line.lineNo, line.indent, inlineBody)), 0, 1, env)
                    }
                    idx++
                }

                else -> {
                    val assignIdx = findTopLevelAssignment(stmt)
                    if (assignIdx > 0) {
                        val lhs = stmt.substring(0, assignIdx).trim()
                        val rhs = stmt.substring(assignIdx + 1).trim()
                        val rhsVal = evalExpr(rhs, env, line.lineNo)
                        val lastDot = findLastTopLevelDot(lhs)
                        if (lastDot > 0 && lastDot < lhs.length - 1 && !hasTopLevelComma(lhs)) {
                            val targetExpr = lhs.substring(0, lastDot).trim()
                            val propName = lhs.substring(lastDot + 1).trim()
                            val handleObj = if (env.vars.containsKey(targetExpr)) {
                                env.vars[targetExpr]
                            } else {
                                evalExpr(targetExpr, env, line.lineNo)
                            }
                            val handle = handleObj as? FallbackNodeHandle
                                ?: throw ScriptAbortException("AttributeError at line ${line.lineNo}: cannot set attribute '$propName' on '$targetExpr'")
                            applyHandleProperty(handle, propName, rhsVal, env, line.lineNo)
                        } else {
                            assignFlatTarget(lhs, rhsVal, env, line.lineNo)
                        }
                    } else {
                        evalExpr(stmt, env, line.lineNo)
                    }
                    idx++
                }
            }
        }
    }

    private fun assignFlatTarget(lhsRaw: String, value: Any?, env: FallbackEnv, lineNo: Int) {
        val lhs = lhsRaw.trim()
        val identRegex = Regex("[A-Za-z_][A-Za-z0-9_]*")
        if (!lhs.contains(',')) {
            if (!lhs.matches(identRegex)) {
                throw ScriptAbortException("SyntaxError at line $lineNo: invalid assignment target '$lhs'")
            }
            env.vars[lhs] = value
            return
        }
        val names = splitTopLevel(lhs, ',').filter { it.isNotEmpty() }
        val seq = value as? List<*>
            ?: throw ScriptAbortException("TypeError at line $lineNo: cannot unpack non-sequence into $lhs")
        if (seq.size != names.size) {
            throw ScriptAbortException("ValueError at line $lineNo: expected ${names.size} values to unpack, got ${seq.size}")
        }
        for (i in names.indices) {
            val name = names[i]
            if (!name.matches(identRegex)) {
                throw ScriptAbortException("SyntaxError at line $lineNo: invalid assignment target '$name'")
            }
            env.vars[name] = seq[i]
        }
    }

    private fun evalIterable(expr: String, env: FallbackEnv, lineNo: Int): List<Any?> {
        val trimmed = expr.trim()
        if (trimmed.startsWith("range(") && trimmed.endsWith(")")) {
            val inner = trimmed.substring(6, trimmed.length - 1)
            val args = splitTopLevel(inner, ',').filter { it.isNotBlank() }.map { toLong(evalExpr(it, env, lineNo), lineNo) }
            val (start, stop, step) = when (args.size) {
                1 -> Triple(0L, args[0], 1L)
                2 -> Triple(args[0], args[1], 1L)
                3 -> Triple(args[0], args[1], args[2])
                else -> throw ScriptAbortException("TypeError at line $lineNo: range() expects 1..3 int arguments")
            }
            if (step == 0L) throw ScriptAbortException("ValueError at line $lineNo: range() step must not be 0")
            val out = ArrayList<Any?>()
            var cur = start
            while ((step > 0 && cur < stop) || (step < 0 && cur > stop)) {
                env.tick()
                out.add(cur)
                cur += step
                if (out.size > 20_000) throw ScriptAbortException("Script timed out (infinite loop protection)")
            }
            return out
        }
        val value = evalExpr(trimmed, env, lineNo)
        if (value is List<*>) return value
        throw ScriptAbortException("TypeError at line $lineNo: object is not iterable")
    }

    private fun findTopLevelAssignment(stmt: String): Int {
        var depth = 0
        var inSingle = false
        var inDouble = false
        for (i in stmt.indices) {
            val c = stmt[i]
            if (c == '\'' && !inDouble) inSingle = !inSingle
            else if (c == '"' && !inSingle) inDouble = !inDouble
            else if (!inSingle && !inDouble) {
                when (c) {
                    '(', '[', '{' -> depth++
                    ')', ']', '}' -> depth--
                    '=' -> if (depth == 0) {
                        val prev = if (i > 0) stmt[i - 1] else ' '
                        val next = if (i + 1 < stmt.length) stmt[i + 1] else ' '
                        if (prev != '=' && prev != '!' && prev != '<' && prev != '>' && next != '=') {
                            return i
                        }
                    }
                }
            }
        }
        return -1
    }

    private fun splitTopLevel(text: String, sep: Char): List<String> {
        val parts = ArrayList<String>()
        var depth = 0
        var inSingle = false
        var inDouble = false
        var start = 0
        for (i in text.indices) {
            val c = text[i]
            if (c == '\'' && !inDouble) inSingle = !inSingle
            else if (c == '"' && !inSingle) inDouble = !inDouble
            else if (!inSingle && !inDouble) {
                when (c) {
                    '(', '[', '{' -> depth++
                    ')', ']', '}' -> depth--
                    sep -> if (depth == 0) {
                        parts.add(text.substring(start, i).trim())
                        start = i + 1
                    }
                }
            }
        }
        val tail = text.substring(start).trim()
        if (tail.isNotEmpty() || parts.isNotEmpty()) parts.add(tail)
        return parts
    }

    private fun evalExpr(raw: String, env: FallbackEnv, lineNo: Int): Any? {
        val s = raw.trim()
        if (s.isEmpty()) return null
        if (s == "True") return true
        if (s == "False") return false
        if (s == "None") return null

        // Outer matching parentheses
        if (s.startsWith("(") && s.endsWith(")") && matchingClose(s, 0) == s.length - 1) {
            val inner = s.substring(1, s.length - 1).trim()
            val tupleParts = splitTopLevel(inner, ',')
            return if (tupleParts.size > 1) {
                tupleParts.filter { it.isNotEmpty() }.map { evalExpr(it, env, lineNo) }
            } else {
                evalExpr(inner, env, lineNo)
            }
        }

        // List literal
        if (s.startsWith("[") && s.endsWith("]") && matchingClose(s, 0) == s.length - 1) {
            val inner = s.substring(1, s.length - 1).trim()
            if (inner.isEmpty()) return emptyList<Any?>()
            return splitTopLevel(inner, ',').filter { it.isNotEmpty() }.map { evalExpr(it, env, lineNo) }
        }

        // Dict literal
        if (s.startsWith("{") && s.endsWith("}") && matchingClose(s, 0) == s.length - 1) {
            val inner = s.substring(1, s.length - 1).trim()
            if (inner.isEmpty()) return emptyMap<Any?, Any?>()
            val map = LinkedHashMap<Any?, Any?>()
            for (entry in splitTopLevel(inner, ',')) {
                val trimmed = entry.trim()
                if (trimmed.isEmpty()) continue
                val colonParts = splitTopLevel(trimmed, ':')
                if (colonParts.size >= 2) {
                    val kExpr = colonParts[0].trim()
                    val vExpr = trimmed.substring(trimmed.indexOf(':') + 1).trim()
                    map[evalExpr(kExpr, env, lineNo)] = evalExpr(vExpr, env, lineNo)
                }
            }
            return map
        }

        // f-string literal
        if ((s.startsWith("f\"") && s.endsWith("\"")) || (s.startsWith("f'") && s.endsWith("'"))) {
            val body = s.substring(2, s.length - 1)
            return evalFString(body, env, lineNo)
        }

        // Plain string literal
        if ((s.startsWith("\"") && s.endsWith("\"") && isSingleStringLiteral(s)) ||
            (s.startsWith("'") && s.endsWith("'") && isSingleStringLiteral(s))
        ) {
            return unescapeString(s.substring(1, s.length - 1))
        }

        // Boolean logic (lowest precedence, exact Python short-circuit semantics)
        val orPos = findTopLevelOperator(s, " or ", rightToLeft = false)
        if (orPos > 0) {
            val l = evalExpr(s.substring(0, orPos), env, lineNo)
            return if (toBool(l)) l else evalExpr(s.substring(orPos + 4), env, lineNo)
        }
        val andPos = findTopLevelOperator(s, " and ", rightToLeft = false)
        if (andPos > 0) {
            val l = evalExpr(s.substring(0, andPos), env, lineNo)
            return if (!toBool(l)) l else evalExpr(s.substring(andPos + 5), env, lineNo)
        }
        if (s.startsWith("not ")) {
            return !toBool(evalExpr(s.substring(4), env, lineNo))
        }

        // Identity comparison (`is` / `is not`) for `_DPY_REQ` / `_DPY_DEF` / `None`
        val isNotPos = findTopLevelOperator(s, " is not ", rightToLeft = false)
        if (isNotPos > 0) {
            val l = evalExpr(s.substring(0, isNotPos), env, lineNo)
            val r = evalExpr(s.substring(isNotPos + 8), env, lineNo)
            return l !== r
        }
        val isPos = findTopLevelOperator(s, " is ", rightToLeft = false)
        if (isPos > 0) {
            val l = evalExpr(s.substring(0, isPos), env, lineNo)
            val r = evalExpr(s.substring(isPos + 4), env, lineNo)
            return l === r
        }

        // Comparisons (lowest precedence)
        for (op in listOf("==", "!=", "<=", ">=", "<", ">")) {
            val pos = findTopLevelOperator(s, op, rightToLeft = false)
            if (pos > 0) {
                val l = evalExpr(s.substring(0, pos), env, lineNo)
                val r = evalExpr(s.substring(pos + op.length), env, lineNo)
                return evalComparison(op, l, r, lineNo)
            }
        }

        // Bitwise OR / Fluent Pipe | (left-associative => split right-to-left)
        val pipePos = findTopLevelOperator(s, "|", rightToLeft = true)
        if (pipePos > 0) {
            val l = evalExpr(s.substring(0, pipePos), env, lineNo)
            val rhsRaw = s.substring(pipePos + 1).trim()
            val rhsParen = rhsRaw.indexOf('(')
            val r = if (
                rhsParen > 0 && rhsRaw.endsWith(")") && matchingClose(rhsRaw, rhsParen) == rhsRaw.length - 1 &&
                rhsRaw.substring(0, rhsParen).trim() == "dpy.mirror"
            ) {
                evalCall("dpy.mirror", rhsRaw.substring(rhsParen + 1, rhsRaw.length - 1).trim(), env, lineNo, pipeRhs = true)
            } else {
                evalExpr(rhsRaw, env, lineNo)
            }
            if (l is FallbackNodeHandle && r is DpyPipeOp) {
                return applyPipeOp(l, r, env, lineNo)
            }
            if (l is Number && r is Number && l !is Double && l !is Float && r !is Double && r !is Float) {
                return l.toLong() or r.toLong()
            }
            if (l is Boolean && r is Boolean) {
                return l || r
            }
            if (l is Set<*> && r is Set<*>) {
                return l union r
            }
            if (l is Map<*, *> && r is Map<*, *>) {
                return l + r
            }
            throw ScriptAbortException("TypeError at line $lineNo: unsupported operand types for |")
        }

        // Addition / Subtraction
        val addSub = findTopLevelAddSub(s)
        if (addSub != null) {
            val (pos, op) = addSub
            val l = evalExpr(s.substring(0, pos), env, lineNo)
            val r = evalExpr(s.substring(pos + 1), env, lineNo)
            if (op == '+' && (l is String || r is String)) {
                return "${formatPythonValue(l)}${formatPythonValue(r)}"
            }
            val ld = toDouble(l, lineNo)
            val rd = toDouble(r, lineNo)
            val res = if (op == '+') ld + rd else ld - rd
            return if (l is Long && r is Long) res.toLong() else res
        }

        // Multiplication / Division / Modulo
        val mulDiv = findTopLevelMulDiv(s)
        if (mulDiv != null) {
            val (pos, op) = mulDiv
            val l = evalExpr(s.substring(0, pos), env, lineNo)
            val r = evalExpr(s.substring(pos + op.length), env, lineNo)
            val ld = toDouble(l, lineNo)
            val rd = toDouble(r, lineNo)
            return when (op) {
                "*" -> if (l is Long && r is Long) (l * r) else (ld * rd)
                "/" -> {
                    if (rd == 0.0) throw ScriptAbortException("ZeroDivisionError at line $lineNo")
                    ld / rd
                }
                "//" -> {
                    if (rd == 0.0) throw ScriptAbortException("ZeroDivisionError at line $lineNo")
                    floor(ld / rd).toLong()
                }
                "%" -> {
                    if (rd == 0.0) throw ScriptAbortException("ZeroDivisionError at line $lineNo")
                    if (l is Long && r is Long) l % r else ld % rd
                }
                else -> 0.0
            }
        }

        // Unary minus/plus
        if (s.startsWith("-")) {
            val v = evalExpr(s.substring(1), env, lineNo)
            return if (v is Long) -v else -toDouble(v, lineNo)
        }
        if (s.startsWith("+")) {
            return evalExpr(s.substring(1), env, lineNo)
        }

        // Exponentiation (**)
        val powPos = findTopLevelOperator(s, "**", rightToLeft = false)
        if (powPos > 0) {
            val ld = toDouble(evalExpr(s.substring(0, powPos), env, lineNo), lineNo)
            val rd = toDouble(evalExpr(s.substring(powPos + 2), env, lineNo), lineNo)
            return ld.pow(rd)
        }

        // Function call
        val parenIdx = s.indexOf('(')
        if (parenIdx > 0 && s.endsWith(")") && matchingClose(s, parenIdx) == s.length - 1) {
            val fnName = s.substring(0, parenIdx).trim()
            val argText = s.substring(parenIdx + 1, s.length - 1).trim()
            return evalCall(fnName, argText, env, lineNo)
        }

        // Numeric literal
        s.toLongOrNull()?.let { return it }
        s.toDoubleOrNull()?.let { return it }

        // Constants & variables
        when (s) {
            "math.pi", "pi" -> return PI
            "math.tau", "tau" -> return PI * 2.0
            "dpy.TOP" -> return "top"
            "dpy.BOTTOM" -> return "bottom"
            "dpy.SIDES" -> return "sides"
            "dpy.VERTICAL" -> return "vertical"
            "dpy.RIM" -> return "rim"
            "dpy.MIN" -> return "min"
            "dpy.CENTER" -> return "center"
            "dpy.MAX" -> return "max"
        }
        if (env.vars.containsKey(s)) return env.vars[s]

        // Handle attribute reads (e.g., obj.name, obj.location, dpy.get('X').location)
        val dotIdx = findLastTopLevelDot(s)
        if (dotIdx > 0 && dotIdx < s.length - 1) {
            val targetExpr = s.substring(0, dotIdx).trim()
            val attr = s.substring(dotIdx + 1).trim()
            val handle = (env.vars[targetExpr] ?: runCatching {
                if (targetExpr.startsWith("dpy.get(") || targetExpr.startsWith("dpy.active(")) {
                    evalExpr(targetExpr, env, lineNo)
                } else null
            }.getOrNull()) as? FallbackNodeHandle
            if (handle != null) {
                return when (attr) {
                    "name" -> handle.name
                    "location", "pos", "position" -> listOf(handle.loc.first, handle.loc.second, handle.loc.third)
                    "rotation", "rot" -> listOf(handle.rot.first, handle.rot.second, handle.rot.third)
                    "scale" -> listOf(handle.scl.first, handle.scl.second, handle.scl.third)
                    "_segments" -> handle.segments?.toLong()
                    "_smooth_levels" -> handle.smoothLevels.toLong()
                    else -> throw ScriptAbortException("AttributeError at line $lineNo: handle '${handle.name}' has no attribute '$attr'")
                }
            }
        }

        throw ScriptAbortException("NameError at line $lineNo: name '$s' is not defined")
    }

    private fun parseVec3OrScalar(value: Any?, lineNo: Int): Triple<Double, Double, Double> {
        return when (value) {
            is Number -> {
                val d = value.toDouble()
                Triple(d, d, d)
            }
            is List<*> -> {
                if (value.size >= 3) {
                    Triple(
                        toDouble(value[0], lineNo),
                        toDouble(value[1], lineNo),
                        toDouble(value[2], lineNo)
                    )
                } else if (value.size == 1) {
                    val d = toDouble(value[0], lineNo)
                    Triple(d, d, d)
                } else {
                    throw ScriptAbortException("ValueError at line $lineNo: expected 3-element tuple/list or scalar")
                }
            }
            else -> {
                val d = toDouble(value, lineNo)
                Triple(d, d, d)
            }
        }
    }

    private fun applyHandleProperty(
        handle: FallbackNodeHandle,
        prop: String,
        value: Any?,
        env: FallbackEnv,
        lineNo: Int
    ) {
        val v = parseVec3OrScalar(value, lineNo)
        when (prop) {
            "location", "pos", "position" -> {
                handle.loc = v
                env.pushCommand(
                    JSONObject()
                        .put("op", "move")
                        .put("name", handle.name)
                        .put("x", v.first)
                        .put("y", v.second)
                        .put("z", v.third)
                )
            }
            "rotation", "rot" -> {
                handle.rot = v
                env.pushCommand(
                    JSONObject()
                        .put("op", "rotate")
                        .put("name", handle.name)
                        .put("rx", v.first)
                        .put("ry", v.second)
                        .put("rz", v.third)
                )
            }
            "scale" -> {
                handle.scl = v
                env.pushCommand(
                    JSONObject()
                        .put("op", "scale")
                        .put("name", handle.name)
                        .put("sx", v.first)
                        .put("sy", v.second)
                        .put("sz", v.third)
                )
            }
            else -> throw ScriptAbortException("AttributeError at line $lineNo: handle '${handle.name}' has no writable property '$prop'")
        }
    }

    private fun evalFString(body: String, env: FallbackEnv, lineNo: Int): String {
        val out = StringBuilder()
        var i = 0
        while (i < body.length) {
            val c = body[i]
            if (c == '{') {
                val close = body.indexOf('}', i + 1)
                if (close < 0) throw ScriptAbortException("SyntaxError at line $lineNo: unclosed '{' in f-string")
                val expr = body.substring(i + 1, close).substringBefore(':').trim()
                out.append(formatPythonValue(evalExpr(expr, env, lineNo)))
                i = close + 1
            } else {
                out.append(c)
                i++
            }
        }
        return out.toString()
    }

    private fun clampPipeSegments(raw: Long): Int = raw.toInt().coerceIn(6, 48)

    private fun clampSmoothLevels(raw: Long): Int = raw.toInt().coerceIn(1, 3)

    private fun clampSdfResolution(raw: Long): Int = raw.toInt().coerceIn(16, 80)

    private fun clampSmoothK(raw: Double): Double = raw.coerceIn(0.0, 0.35)

    private fun clampUnit(raw: Double): Double = raw.coerceIn(0.0, 1.0)

    private data class PipeSurfacePreset(
        val roughness: Double,
        val metallic: Double,
        val bump: Double,
        val clearcoat: Double,
        val sss: Double
    )

    private val dpySurfacePresets: Map<String, PipeSurfacePreset> = mapOf(
        "matte"         to PipeSurfacePreset(0.82, 0.00, 0.05, 0.00, 0.00),
        "glossy"        to PipeSurfacePreset(0.14, 0.00, 0.00, 0.65, 0.00),
        "skin"          to PipeSurfacePreset(0.48, 0.00, 0.08, 0.08, 0.45),
        "fabric"        to PipeSurfacePreset(0.86, 0.00, 0.22, 0.00, 0.08),
        "leather"       to PipeSurfacePreset(0.46, 0.00, 0.25, 0.18, 0.00),
        "wood"          to PipeSurfacePreset(0.58, 0.00, 0.28, 0.12, 0.00),
        "metal"         to PipeSurfacePreset(0.22, 0.95, 0.05, 0.00, 0.00),
        "brushed_metal" to PipeSurfacePreset(0.34, 0.92, 0.18, 0.00, 0.00),
        "ceramic"       to PipeSurfacePreset(0.16, 0.00, 0.02, 0.75, 0.05),
        "glass"         to PipeSurfacePreset(0.06, 0.00, 0.00, 0.90, 0.10),
        "rubber"        to PipeSurfacePreset(0.76, 0.00, 0.15, 0.00, 0.00),
        "stone"         to PipeSurfacePreset(0.84, 0.00, 0.35, 0.00, 0.00)
    )

    private fun buildPipeMatArgs(
        col: String,
        roughness: Double?,
        metallic: Double?,
        emission: Double,
        surface: String,
        sss: Double?,
        clearcoat: Double?,
        bump: Double?
    ): Map<String, Any> {
        val preset = dpySurfacePresets[surface.trim().lowercase()]
        if (preset != null) {
            val rgh = roughness?.let { clampUnit(it) } ?: preset.roughness
            val met = metallic?.let { clampUnit(it) } ?: preset.metallic
            val bmp = bump?.let { clampUnit(it) } ?: preset.bump
            val ct = clearcoat?.let { clampUnit(it) } ?: preset.clearcoat
            val ss = sss?.let { clampUnit(it) } ?: preset.sss
            return mapOf(
                "color" to col,
                "metallic" to met,
                "roughness" to rgh,
                "emission" to emission,
                "use_pbr" to true,
                "pbr_roughness" to rgh,
                "pbr_metallic" to met,
                "bump" to bmp,
                "clearcoat" to ct,
                "sss" to ss
            )
        }
        val rgh = roughness?.let { clampUnit(it) } ?: 0.45
        val met = metallic?.let { clampUnit(it) } ?: 0.1
        val hasPbr = sss != null || clearcoat != null || bump != null
        return mapOf(
            "color" to col,
            "metallic" to met,
            "roughness" to rgh,
            "emission" to emission,
            "use_pbr" to hasPbr,
            "pbr_roughness" to (if (hasPbr && roughness != null) clampUnit(roughness) else -1.0),
            "pbr_metallic" to (if (hasPbr && metallic != null) clampUnit(metallic) else -1.0),
            "bump" to (bump?.let { clampUnit(it) } ?: -1.0),
            "clearcoat" to (clearcoat?.let { clampUnit(it) } ?: -1.0),
            "sss" to (sss?.let { clampUnit(it) } ?: -1.0)
        )
    }

    private fun formatCurvePointsWithRadius(pointsCsv: String, radius: Double?): String {
        val raw = pointsCsv.trim()
        if (radius == null || raw.isEmpty()) return raw
        val rStr = radius.toString()
        return raw.split(';').mapNotNull { seg ->
            val st = seg.trim()
            if (st.isEmpty()) return@mapNotNull null
            val cols = st.split(',')
            if (cols.size == 3) {
                "${cols[0].trim()},${cols[1].trim()},${cols[2].trim()},$rStr"
            } else st
        }.joinToString(";")
    }

    private fun pushAddPartCommand(
        env: FallbackEnv,
        name: String,
        kind: String,
        pos: Triple<Double, Double, Double>,
        size: Triple<Double, Double, Double>,
        rot: Triple<Double, Double, Double>,
        color: String,
        metallic: Double,
        roughness: Double,
        emission: Double,
        parent: String = "",
        ground: Boolean = false
    ) {
        env.pushCommand(
            JSONObject()
                .put("op", "add_part")
                .put("name", name)
                .put("kind", kind)
                .put("px", pos.first).put("py", pos.second).put("pz", pos.third)
                .put("sx", size.first).put("sy", size.second).put("sz", size.third)
                .put("rx", rot.first).put("ry", rot.second).put("rz", rot.third)
                .put("color", color)
                .put("metallic", metallic)
                .put("roughness", roughness)
                .put("emission", emission)
                .put("emission_color", "")
                .put("facet", 0.0)
                .put("mirror_x", false)
                .put("parent", parent)
                .put("ground", ground)
        )
    }

    private fun execPipeBoolean(
        target: FallbackNodeHandle,
        toolObj: Any?,
        mode: String,
        atOffsets: List<*>?,
        keepTool: Boolean,
        smoothK: Double,
        resolution: Int,
        env: FallbackEnv,
        lineNo: Int
    ): FallbackNodeHandle {
        val dc = !keepTool
        val clampedSmoothK = clampSmoothK(smoothK)
        val clampedResolution = clampSdfResolution(resolution.toLong())
        val toolHandle = toolObj as? FallbackNodeHandle
        val toolName = when (toolObj) {
            is FallbackNodeHandle -> toolObj.name
            null -> ""
            else -> formatPythonValue(toolObj)
        }
        fun applyOne(cutterName: String, deleteNow: Boolean) {
            if (clampedSmoothK > 0.0) {
                env.pushCommand(
                    JSONObject()
                        .put("op", "boolean_remesh")
                        .put("target_name", target.name)
                        .put("cutter_name", cutterName)
                        .put("mode", mode)
                        .put("smooth_k", clampedSmoothK)
                        .put("resolution", clampedResolution)
                )
                if (deleteNow && cutterName.isNotEmpty()) {
                    env.pushCommand(JSONObject().put("op", "delete").put("name", cutterName))
                }
            } else {
                env.pushCommand(
                    JSONObject()
                        .put("op", "boolean_manifold")
                        .put("target_name", target.name)
                        .put("cutter_name", cutterName)
                        .put("mode", mode)
                        .put("delete_cutter", deleteNow)
                )
            }
        }
        if (atOffsets != null && atOffsets.isNotEmpty()) {
            val meta = toolHandle?.meta
            atOffsets.forEachIndexed { idx, off ->
                val p = parseVec3OrScalar(off, lineNo)
                if (meta != null) {
                    val tmpName = env.nextPipeTmpName()
                    pushAddPartCommand(
                        env = env,
                        name = tmpName,
                        kind = meta.kind,
                        pos = p,
                        size = meta.size,
                        rot = meta.rot,
                        color = meta.color,
                        metallic = meta.metallic,
                        roughness = meta.roughness,
                        emission = meta.emission
                    )
                    applyOne(tmpName, dc)
                } else {
                    env.pushCommand(
                        JSONObject()
                            .put("op", "move")
                            .put("name", toolName)
                            .put("x", p.first)
                            .put("y", p.second)
                            .put("z", p.third)
                    )
                    applyOne(toolName, dc && idx == atOffsets.lastIndex)
                }
            }
            if (meta != null && dc && toolName.isNotEmpty()) {
                env.pushCommand(JSONObject().put("op", "delete").put("name", toolName))
            }
        } else {
            applyOne(toolName, dc)
        }
        return target
    }

    private fun applyPipeOp(
        handle: FallbackNodeHandle,
        pipeOp: DpyPipeOp,
        env: FallbackEnv,
        lineNo: Int
    ): FallbackNodeHandle {
        val a = pipeOp.args
        fun nodeName(v: Any?): String = when (v) {
            is FallbackNodeHandle -> v.name
            null -> ""
            else -> formatPythonValue(v)
        }
        when (pipeOp.op) {
            "cut" -> execPipeBoolean(
                target = handle,
                toolObj = a["tool"],
                mode = "DIFFERENCE",
                atOffsets = a["at"] as? List<*>,
                keepTool = a["keep_tool"] as? Boolean ?: false,
                smoothK = (a["smooth_k"] as? Double) ?: 0.0,
                resolution = (a["resolution"] as? Long)?.toInt() ?: 40,
                env = env,
                lineNo = lineNo
            )
            "join" -> execPipeBoolean(
                target = handle,
                toolObj = a["tool"],
                mode = "UNION",
                atOffsets = a["at"] as? List<*>,
                keepTool = a["keep_tool"] as? Boolean ?: false,
                smoothK = (a["smooth_k"] as? Double) ?: 0.0,
                resolution = (a["resolution"] as? Long)?.toInt() ?: 40,
                env = env,
                lineNo = lineNo
            )
            "intersect" -> execPipeBoolean(
                target = handle,
                toolObj = a["tool"],
                mode = "INTERSECTION",
                atOffsets = null,
                keepTool = a["keep_tool"] as? Boolean ?: false,
                smoothK = (a["smooth_k"] as? Double) ?: 0.0,
                resolution = (a["resolution"] as? Long)?.toInt() ?: 40,
                env = env,
                lineNo = lineNo
            )
            "on" -> {
                val base = a["base"]
                val gap = (a["gap"] as? Double) ?: 0.0
                if (base == null || nodeName(base).isEmpty()) {
                    val ny = gap + (handle.half.second * handle.scl.second)
                    handle.loc = Triple(handle.loc.first, ny, handle.loc.third)
                    env.pushCommand(
                        JSONObject()
                            .put("op", "move")
                            .put("name", handle.name)
                            .put("x", handle.loc.first)
                            .put("y", ny)
                            .put("z", handle.loc.third)
                    )
                } else {
                    val offX = (a["offset_x"] as? Double) ?: 0.0
                    val offZ = (a["offset_z"] as? Double) ?: 0.0
                    env.pushCommand(
                        JSONObject()
                            .put("op", "place_relative")
                            .put("child", handle.name)
                            .put("target", nodeName(base))
                            .put("relation", (a["relation"] as? String) ?: "on_top")
                            .put("gap", gap)
                            .put("offset_x", offX)
                            .put("offset_z", offZ)
                            .put("face_target", (a["face_target"] as? Boolean) ?: false)
                    )
                    if (base is FallbackNodeHandle) {
                        val baseTop = base.loc.second + (base.half.second * base.scl.second)
                        val childHy = handle.half.second * handle.scl.second
                        handle.loc = Triple(
                            base.loc.first + offX,
                            baseTop + gap + childHy,
                            base.loc.third + offZ
                        )
                    }
                }
            }
            "align" -> {
                val axis = ((a["axis"] as? String) ?: "y").trim().lowercase()
                val anchor = ((a["anchor"] as? String) ?: "center").trim().lowercase()
                val value = (a["value"] as? Double) ?: 0.0
                val (nx, ny, nz) = when (axis) {
                    "x" -> {
                        val hx = handle.half.first * handle.scl.first
                        val cx = when (anchor) {
                            "min", "bottom" -> value + hx
                            "max", "top" -> value - hx
                            else -> value
                        }
                        Triple(cx, handle.loc.second, handle.loc.third)
                    }
                    "z" -> {
                        val hz = handle.half.third * handle.scl.third
                        val cz = when (anchor) {
                            "min", "bottom" -> value + hz
                            "max", "top" -> value - hz
                            else -> value
                        }
                        Triple(handle.loc.first, handle.loc.second, cz)
                    }
                    else -> {
                        val hy = handle.half.second * handle.scl.second
                        val cy = when (anchor) {
                            "min", "bottom" -> value + hy
                            "max", "top" -> value - hy
                            else -> value
                        }
                        Triple(handle.loc.first, cy, handle.loc.third)
                    }
                }
                handle.loc = Triple(nx, ny, nz)
                env.pushCommand(
                    JSONObject()
                        .put("op", "move")
                        .put("name", handle.name)
                        .put("x", nx)
                        .put("y", ny)
                        .put("z", nz)
                )
            }
            "mat" -> {
                val colHex = (a["color"] as? String) ?: "#38BDF8"
                env.pushCommand(
                    JSONObject()
                        .put("op", "set_material")
                        .put("name", handle.name)
                        .put("color", colHex)
                        .put("metallic", (a["metallic"] as? Double) ?: 0.1)
                        .put("roughness", (a["roughness"] as? Double) ?: 0.45)
                )
                val emVal = (a["emission"] as? Double) ?: 0.0
                if (emVal > 0.0) {
                    env.pushCommand(
                        JSONObject()
                            .put("op", "set_emission")
                            .put("name", handle.name)
                            .put("strength", emVal)
                            .put("color_hex", colHex)
                    )
                }
                if (a["use_pbr"] == true) {
                    env.pushCommand(
                        JSONObject()
                            .put("op", "customize_vault_material")
                            .put("object_name", handle.name)
                            .put("roughness", (a["pbr_roughness"] as? Double) ?: -1.0)
                            .put("metallic", (a["pbr_metallic"] as? Double) ?: -1.0)
                            .put("bump", (a["bump"] as? Double) ?: -1.0)
                            .put("clearcoat", (a["clearcoat"] as? Double) ?: -1.0)
                            .put("sss", (a["sss"] as? Double) ?: -1.0)
                    )
                }
            }
            "repair" -> {
                val angle = ((a["smooth_angle"] as? Double) ?: 60.0).coerceIn(0.0, 180.0)
                env.pushCommand(
                    JSONObject()
                        .put("op", "deform_and_clean")
                        .put("object_name", handle.name)
                        .put("deform_type", "NONE")
                        .put("amount", 0.0)
                        .put("axis", "Y")
                        .put("smoothing_angle_deg", angle)
                        .put("sub_op", "NONE")
                )
            }
            "bevel_region" -> {
                val reg = (a["region"] as? String) ?: "top"
                val amt = ((a["amount"] as? Double) ?: 0.02).coerceIn(0.002, 0.45)
                val p = JSONObject()
                    .put("k", "bevel_region")
                    .put("name", handle.name)
                    .put("region", reg)
                    .put("amount", amt)
                env.pushCommand(
                    JSONObject()
                        .put("op", "audit_scene")
                        .put("ground_tol", 0.05)
                        .put("max_lights", 8L)
                        .put("auto_fix_floating", false)
                        .put("fix_flat_roughness", false)
                        .put("directive", "p9e:$p")
                )
            }
            "inset_region" -> {
                val reg = (a["region"] as? String) ?: "top"
                val amt = ((a["amount"] as? Double) ?: 0.05).coerceIn(0.002, 0.45)
                val dep = ((a["depth"] as? Double) ?: 0.0).coerceIn(-0.5, 0.5)
                val p = JSONObject()
                    .put("k", "inset_region")
                    .put("name", handle.name)
                    .put("region", reg)
                    .put("amount", amt)
                    .put("depth", dep)
                env.pushCommand(
                    JSONObject()
                        .put("op", "audit_scene")
                        .put("ground_tol", 0.05)
                        .put("max_lights", 8L)
                        .put("auto_fix_floating", false)
                        .put("fix_flat_roughness", false)
                        .put("directive", "p9e:$p")
                )
            }
            "subdiv_crease" -> {
                val lvl = ((a["levels"] as? Long) ?: 2L).coerceIn(1L, 3L).toInt()
                val crs = ((a["crease"] as? Double) ?: 0.75).coerceIn(0.0, 1.0)
                val ang = ((a["angle_deg"] as? Double) ?: 35.0).coerceIn(5.0, 175.0)
                val reg = (a["region"] as? String).orEmpty()
                val lim = (a["limit_surface"] as? Boolean) ?: true
                val p = JSONObject()
                    .put("k", "subdiv_crease")
                    .put("name", handle.name)
                    .put("levels", lvl)
                    .put("crease", crs)
                    .put("angle_deg", ang)
                    .put("region", reg)
                    .put("limit_surface", lim)
                env.pushCommand(
                    JSONObject()
                        .put("op", "audit_scene")
                        .put("ground_tol", 0.05)
                        .put("max_lights", 8L)
                        .put("auto_fix_floating", false)
                        .put("fix_flat_roughness", false)
                        .put("directive", "p10c:$p")
                )
            }
            "array_linear" -> {
                val off = (a["offset"] as? List<*>) ?: listOf(1.0, 0.0, 0.0)
                val rot = (a["rot_step"] as? List<*>) ?: listOf(0.0, 0.0, 0.0)
                val scl = (a["scale_step"] as? List<*>) ?: listOf(1.0, 1.0, 1.0)
                val p = JSONObject()
                    .put("k", "array_linear")
                    .put("name", handle.name)
                    .put("count", ((a["count"] as? Long) ?: 4L).coerceIn(1L, 200L).toInt())
                    .put("offset", org.json.JSONArray(off))
                    .put("rot_step", org.json.JSONArray(rot))
                    .put("scale_step", org.json.JSONArray(scl))
                    .put("merge", (a["merge"] as? Boolean) ?: true)
                env.pushCommand(
                    JSONObject()
                        .put("op", "audit_scene")
                        .put("ground_tol", 0.05)
                        .put("max_lights", 8L)
                        .put("auto_fix_floating", false)
                        .put("fix_flat_roughness", false)
                        .put("directive", "p11a:$p")
                )
            }
            "array_radial" -> {
                val p = JSONObject()
                    .put("k", "array_radial")
                    .put("name", handle.name)
                    .put("count", ((a["count"] as? Long) ?: 6L).coerceIn(1L, 200L).toInt())
                    .put("radius", ((a["radius"] as? Double) ?: 0.5).coerceIn(0.0, 100.0))
                    .put("axis", (a["axis"] as? String) ?: "y")
                    .put("sweep_deg", ((a["sweep_deg"] as? Double) ?: 360.0).coerceIn(1.0, 360.0))
                    .put("align_radial", (a["align_radial"] as? Boolean) ?: true)
                    .put("merge", (a["merge"] as? Boolean) ?: true)
                env.pushCommand(
                    JSONObject()
                        .put("op", "audit_scene")
                        .put("ground_tol", 0.05)
                        .put("max_lights", 8L)
                        .put("auto_fix_floating", false)
                        .put("fix_flat_roughness", false)
                        .put("directive", "p11a:$p")
                )
            }
            "array_grid" -> {
                val spc = (a["spacing"] as? List<*>) ?: listOf(1.0, 1.0, 1.0)
                val p = JSONObject()
                    .put("k", "array_grid")
                    .put("name", handle.name)
                    .put("nx", ((a["nx"] as? Long) ?: 2L).coerceIn(1L, 20L).toInt())
                    .put("ny", ((a["ny"] as? Long) ?: 1L).coerceIn(1L, 20L).toInt())
                    .put("nz", ((a["nz"] as? Long) ?: 2L).coerceIn(1L, 20L).toInt())
                    .put("spacing", org.json.JSONArray(spc))
                    .put("centered", (a["centered"] as? Boolean) ?: true)
                    .put("merge", (a["merge"] as? Boolean) ?: true)
                env.pushCommand(
                    JSONObject()
                        .put("op", "audit_scene")
                        .put("ground_tol", 0.05)
                        .put("max_lights", 8L)
                        .put("auto_fix_floating", false)
                        .put("fix_flat_roughness", false)
                        .put("directive", "p11a:$p")
                )
            }
            "bend", "taper", "twist" -> {
                val p = JSONObject()
                    .put("k", "deform")
                    .put("name", handle.name)
                    .put("mode", pipeOp.op)
                    .put("amount", (a["amount"] as? Double) ?: 0.0)
                    .put("axis", (a["axis"] as? String) ?: "y")
                env.pushCommand(
                    JSONObject()
                        .put("op", "audit_scene")
                        .put("ground_tol", 0.05)
                        .put("max_lights", 8L)
                        .put("auto_fix_floating", false)
                        .put("fix_flat_roughness", false)
                        .put("directive", "p11a:$p")
                )
            }
            "turntable" -> {
                val p = JSONObject()
                    .put("k", "turntable")
                    .put("name", handle.name)
                    .put("seconds", ((a["seconds"] as? Double) ?: 4.0).coerceIn(0.5, 30.0))
                    .put("turns", ((a["turns"] as? Double) ?: 1.0).coerceIn(-10.0, 10.0))
                    .put("axis", (a["axis"] as? String) ?: "y")
                    .put("ease", (a["ease"] as? String) ?: "linear")
                    .put("fps", ((a["fps"] as? Long) ?: 30L).coerceIn(12L, 60L).toInt())
                    .put("start_frame", ((a["start_frame"] as? Long) ?: 0L).coerceAtLeast(0L).toInt())
                env.pushCommand(
                    JSONObject()
                        .put("op", "audit_scene")
                        .put("ground_tol", 0.05)
                        .put("max_lights", 8L)
                        .put("auto_fix_floating", false)
                        .put("fix_flat_roughness", false)
                        .put("directive", "p11b:$p")
                )
            }
            "squash_stretch" -> {
                val p = JSONObject()
                    .put("k", "squash_stretch")
                    .put("name", handle.name)
                    .put("seconds", ((a["seconds"] as? Double) ?: 1.0).coerceIn(0.2, 20.0))
                    .put("squash", ((a["squash"] as? Double) ?: 0.75).coerceIn(0.45, 0.98))
                    .put("stretch", ((a["stretch"] as? Double) ?: 1.28).coerceIn(1.02, 1.85))
                    .put("anticipation", ((a["anticipation"] as? Double) ?: 0.18).coerceIn(0.0, 0.35))
                    .put("cycles", ((a["cycles"] as? Long) ?: 1L).coerceIn(1L, 10L).toInt())
                    .put("fps", ((a["fps"] as? Long) ?: 24L).coerceIn(12L, 60L).toInt())
                    .put("start_frame", ((a["start_frame"] as? Long) ?: 0L).coerceAtLeast(0L).toInt())
                    .put("ground_lock", (a["ground_lock"] as? Boolean) ?: true)
                env.pushCommand(
                    JSONObject()
                        .put("op", "audit_scene")
                        .put("ground_tol", 0.05)
                        .put("max_lights", 8L)
                        .put("auto_fix_floating", false)
                        .put("fix_flat_roughness", false)
                        .put("directive", "p12a:$p")
                )
            }
            "animate_arc" -> {
                val p = JSONObject()
                    .put("k", "animate_arc")
                    .put("name", handle.name)
                    .put("seconds", ((a["seconds"] as? Double) ?: 1.5).coerceIn(0.25, 20.0))
                    .put("arc_height", ((a["arc_height"] as? Double) ?: 1.2).coerceIn(-10.0, 25.0))
                    .put("anticipation", ((a["anticipation"] as? Double) ?: 0.15).coerceIn(0.0, 0.35))
                    .put("overshoot", ((a["overshoot"] as? Double) ?: 0.12).coerceIn(0.0, 0.30))
                    .put("bank_deg", ((a["bank_deg"] as? Double) ?: 10.0).coerceIn(-45.0, 45.0))
                    .put("auto_squash", (a["auto_squash"] as? Boolean) ?: true)
                    .put("fps", ((a["fps"] as? Long) ?: 24L).coerceIn(12L, 60L).toInt())
                    .put("start_frame", ((a["start_frame"] as? Long) ?: 0L).coerceAtLeast(0L).toInt())
                (a["to"] as? List<*>)?.let { p.put("to", org.json.JSONArray(it)) }
                (a["delta"] as? List<*>)?.let { p.put("delta", org.json.JSONArray(it)) }
                env.pushCommand(
                    JSONObject()
                        .put("op", "audit_scene")
                        .put("ground_tol", 0.05)
                        .put("max_lights", 8L)
                        .put("auto_fix_floating", false)
                        .put("fix_flat_roughness", false)
                        .put("directive", "p12a:$p")
                )
            }
            "living_idle" -> {
                val p = JSONObject()
                    .put("k", "living_idle")
                    .put("name", handle.name)
                    .put("seconds", ((a["seconds"] as? Double) ?: 4.0).coerceIn(0.5, 30.0))
                    .put("breath_amp", ((a["breath_amp"] as? Double) ?: 0.025).coerceIn(0.002, 0.15))
                    .put("sway_deg", ((a["sway_deg"] as? Double) ?: 2.5).coerceIn(0.0, 20.0))
                    .put("cycle_sec", ((a["cycle_sec"] as? Double) ?: 2.6).coerceIn(0.6, 10.0))
                    .put("seed", ((a["seed"] as? Long) ?: 1L).toInt())
                    .put("fps", ((a["fps"] as? Long) ?: 24L).coerceIn(12L, 60L).toInt())
                    .put("start_frame", ((a["start_frame"] as? Long) ?: 0L).coerceAtLeast(0L).toInt())
                env.pushCommand(
                    JSONObject()
                        .put("op", "audit_scene")
                        .put("ground_tol", 0.05)
                        .put("max_lights", 8L)
                        .put("auto_fix_floating", false)
                        .put("fix_flat_roughness", false)
                        .put("directive", "p12a:$p")
                )
            }
            "mirror" -> {
                val axis = ((a["axis"] as? String) ?: "X").uppercase()
                val newNameRaw = (a["new_name"] as? String).orEmpty()
                val weld = a["weld"] as? Boolean ?: true
                if (newNameRaw.isNotBlank()) {
                    env.pushCommand(
                        JSONObject()
                            .put("op", "mirror_part")
                            .put("source_name", handle.name)
                            .put("new_name", newNameRaw)
                            .put("axis", axis)
                    )
                } else if (weld) {
                    env.pushCommand(
                        JSONObject()
                            .put("op", "apply_mirror_weld")
                            .put("object_name", handle.name)
                            .put("axis", axis)
                            .put("merge_threshold", 0.002)
                    )
                } else {
                    env.pushCommand(
                        JSONObject()
                            .put("op", "mirror_part")
                            .put("source_name", handle.name)
                            .put("new_name", "${handle.name}_Mirror")
                            .put("axis", axis)
                    )
                }
            }
            "smooth" -> {
                val lvl = clampSmoothLevels((a["levels"] as? Long) ?: 1L)
                handle.smoothLevels = lvl
                env.pushCommand(
                    JSONObject()
                        .put("op", "subdivide_smooth")
                        .put("object_name", handle.name)
                        .put("levels", lvl)
                )
            }
            "shift" -> {
                val nx = handle.loc.first + ((a["x"] as? Double) ?: 0.0)
                val ny = handle.loc.second + ((a["y"] as? Double) ?: 0.0)
                val nz = handle.loc.third + ((a["z"] as? Double) ?: 0.0)
                handle.loc = Triple(nx, ny, nz)
                env.pushCommand(
                    JSONObject()
                        .put("op", "move")
                        .put("name", handle.name)
                        .put("x", nx)
                        .put("y", ny)
                        .put("z", nz)
                )
            }
            "turn" -> {
                val rx = handle.rot.first + ((a["rx"] as? Double) ?: 0.0)
                val ry = handle.rot.second + ((a["ry"] as? Double) ?: 0.0)
                val rz = handle.rot.third + ((a["rz"] as? Double) ?: 0.0)
                handle.rot = Triple(rx, ry, rz)
                env.pushCommand(
                    JSONObject()
                        .put("op", "rotate")
                        .put("name", handle.name)
                        .put("rx", rx)
                        .put("ry", ry)
                        .put("rz", rz)
                )
            }
            "resize" -> {
                val sx = handle.scl.first * ((a["sx"] as? Double) ?: 1.0)
                val sy = handle.scl.second * ((a["sy"] as? Double) ?: 1.0)
                val sz = handle.scl.third * ((a["sz"] as? Double) ?: 1.0)
                handle.scl = Triple(sx, sy, sz)
                env.pushCommand(
                    JSONObject()
                        .put("op", "scale")
                        .put("name", handle.name)
                        .put("sx", sx)
                        .put("sy", sy)
                        .put("sz", sz)
                )
            }
            else -> throw ScriptAbortException("ValueError at line $lineNo: unknown dpy pipe op '${pipeOp.op}'")
        }
        return handle
    }

    private fun evalCall(
        fnName: String,
        argText: String,
        env: FallbackEnv,
        lineNo: Int,
        pipeRhs: Boolean = false
    ): Any? {
        val rawArgs = if (argText.isBlank()) emptyList() else splitTopLevel(argText, ',').filter { it.isNotBlank() }
        val posArgs = ArrayList<Any?>()
        val kwArgs = LinkedHashMap<String, Any?>()
        for (arg in rawArgs) {
            val eqIdx = findTopLevelAssignment(arg)
            if (eqIdx > 0) {
                val k = arg.substring(0, eqIdx).trim()
                val v = evalExpr(arg.substring(eqIdx + 1).trim(), env, lineNo)
                kwArgs[k] = v
            } else {
                posArgs.add(evalExpr(arg, env, lineNo))
            }
        }

        when (fnName) {
            "print" -> {
                if (env.logs.size < MAX_LOG_LINES) {
                    env.logs.add(posArgs.joinToString(" ") { formatPythonValue(it) })
                }
                return null
            }
            "math.sin", "sin" -> return sin(toDouble(posArgs.firstOrNull(), lineNo))
            "math.cos", "cos" -> return cos(toDouble(posArgs.firstOrNull(), lineNo))
            "math.tan", "tan" -> return tan(toDouble(posArgs.firstOrNull(), lineNo))
            "math.sqrt", "sqrt" -> return sqrt(toDouble(posArgs.firstOrNull(), lineNo).coerceAtLeast(0.0))
            "math.fabs", "abs" -> return abs(toDouble(posArgs.firstOrNull(), lineNo))
            "math.floor" -> return floor(toDouble(posArgs.firstOrNull(), lineNo)).toLong()
            "math.ceil" -> return ceil(toDouble(posArgs.firstOrNull(), lineNo)).toLong()
            "math.trunc" -> return truncate(toDouble(posArgs.firstOrNull(), lineNo)).toLong()
            "math.dist" -> {
                val p = (posArgs.getOrNull(0) as? List<*>) ?: emptyList<Any?>()
                val q = (posArgs.getOrNull(1) as? List<*>) ?: emptyList<Any?>()
                var acc = 0.0
                for (i in 0 until min(p.size, q.size)) {
                    val d = toDouble(p[i], lineNo) - toDouble(q[i], lineNo)
                    acc += d * d
                }
                return sqrt(acc)
            }
            "math.hypot" -> {
                var acc = 0.0
                for (a in posArgs) {
                    val v = toDouble(a, lineNo)
                    acc += v * v
                }
                return sqrt(acc)
            }
            "math.prod" -> {
                val seq = posArgs.firstOrNull() as? List<*> ?: emptyList<Any?>()
                var acc = kwArgs["start"]?.let { toDouble(it, lineNo) } ?: posArgs.getOrNull(1)?.let { toDouble(it, lineNo) } ?: 1.0
                for (item in seq) acc *= toDouble(item, lineNo)
                return acc
            }
            "math.comb" -> {
                val nVal = toLong(posArgs.getOrNull(0), lineNo)
                var kVal = toLong(posArgs.getOrNull(1), lineNo)
                if (kVal < 0L || kVal > nVal) return 0L
                if (kVal > nVal - kVal) kVal = nVal - kVal
                var num = 1L
                for (i in 1L..kVal) num = (num * (nVal - kVal + i)) / i
                return num
            }
            "colorsys.rgb_to_hsv" -> {
                val r = toDouble(posArgs.getOrNull(0), lineNo)
                val g = toDouble(posArgs.getOrNull(1), lineNo)
                val b = toDouble(posArgs.getOrNull(2), lineNo)
                val hi = max(r, max(g, b))
                val lo = min(r, min(g, b))
                val span = hi - lo
                if (span == 0.0) return listOf(0.0, 0.0, hi)
                val s = span / hi
                val rawH = when (hi) {
                    r -> (g - b) / span
                    g -> 2.0 + (b - r) / span
                    else -> 4.0 + (r - g) / span
                }
                val h = ((rawH / 6.0) % 1.0 + 1.0) % 1.0
                return listOf(h, s, hi)
            }
            "colorsys.hsv_to_rgb" -> {
                val h = ((toDouble(posArgs.getOrNull(0), lineNo) % 1.0) + 1.0) % 1.0
                val s = toDouble(posArgs.getOrNull(1), lineNo)
                val v = toDouble(posArgs.getOrNull(2), lineNo)
                if (s == 0.0) return listOf(v, v, v)
                val hf = h * 6.0
                val sec = floor(hf).toInt() % 6
                val f = hf - floor(hf)
                val p = v * (1.0 - s)
                val q = v * (1.0 - s * f)
                val t = v * (1.0 - s * (1.0 - f))
                return when (sec) {
                    0 -> listOf(v, t, p)
                    1 -> listOf(q, v, p)
                    2 -> listOf(p, v, t)
                    3 -> listOf(p, q, v)
                    4 -> listOf(t, p, v)
                    else -> listOf(v, p, q)
                }
            }
            "statistics.mean" -> {
                val vals = (posArgs.firstOrNull() as? List<*>).orEmpty().map { toDouble(it, lineNo) }
                if (vals.isEmpty()) throw ScriptAbortException("ValueError at line $lineNo: mean requires data")
                return vals.sum() / vals.size
            }
            "statistics.median" -> {
                val vals = (posArgs.firstOrNull() as? List<*>).orEmpty().map { toDouble(it, lineNo) }.sorted()
                if (vals.isEmpty()) throw ScriptAbortException("ValueError at line $lineNo: median requires data")
                val mid = vals.size / 2
                return if (vals.size % 2 == 1) vals[mid] else 0.5 * (vals[mid - 1] + vals[mid])
            }
            "statistics.variance" -> {
                val vals = (posArgs.firstOrNull() as? List<*>).orEmpty().map { toDouble(it, lineNo) }
                if (vals.size < 2) throw ScriptAbortException("ValueError at line $lineNo: variance requires >=2 values")
                val avg = vals.sum() / vals.size
                return vals.sumOf { (it - avg) * (it - avg) } / (vals.size - 1)
            }
            "statistics.stdev" -> {
                val vals = (posArgs.firstOrNull() as? List<*>).orEmpty().map { toDouble(it, lineNo) }
                if (vals.size < 2) throw ScriptAbortException("ValueError at line $lineNo: stdev requires >=2 values")
                val avg = vals.sum() / vals.size
                return sqrt(vals.sumOf { (it - avg) * (it - avg) } / (vals.size - 1))
            }
            "itertools.chain" -> {
                val out = ArrayList<Any?>()
                for (a in posArgs) {
                    (a as? List<*>)?.let { out.addAll(it) }
                }
                return out
            }
            "itertools.product" -> {
                val rep = kwArgs["repeat"]?.let { toLong(it, lineNo).toInt() } ?: 1
                val pools = ArrayList<List<Any?>>()
                repeat(rep.coerceAtLeast(0)) {
                    for (a in posArgs) pools.add((a as? List<*>) ?: emptyList<Any?>())
                }
                var out: List<List<Any?>> = listOf(emptyList())
                for (pool in pools) {
                    val next = ArrayList<List<Any?>>()
                    for (pref in out) for (item in pool) next.add(pref + item)
                    out = next
                }
                return out
            }
            "sum" -> {
                val seq = posArgs.firstOrNull() as? List<*> ?: emptyList<Any?>()
                var acc = kwArgs["start"]?.let { toDouble(it, lineNo) } ?: posArgs.getOrNull(1)?.let { toDouble(it, lineNo) } ?: 0.0
                for (item in seq) {
                    acc += when (item) {
                        is Boolean -> if (item) 1.0 else 0.0
                        else -> toDouble(item, lineNo)
                    }
                }
                return acc
            }
            "_dpy_bytes_repeat" -> {
                val s = formatPythonValue(posArgs.getOrNull(0))
                val n = toLong(posArgs.getOrNull(1), lineNo).toInt().coerceAtLeast(0)
                return s.repeat(n)
            }
            "enumerate" -> {
                val seq = posArgs.firstOrNull() as? List<*>
                    ?: throw ScriptAbortException("TypeError at line $lineNo: enumerate() expects a sequence")
                val startIdx = kwArgs["start"]?.let { toLong(it, lineNo) }
                    ?: posArgs.getOrNull(1)?.let { toLong(it, lineNo) }
                    ?: 0L
                return seq.mapIndexed { idx, v -> listOf(startIdx + idx.toLong(), v) }
            }
            "zip" -> {
                val lists = posArgs.map {
                    it as? List<*> ?: throw ScriptAbortException("TypeError at line $lineNo: zip() expects sequences")
                }
                if (lists.isEmpty()) return emptyList<Any?>()
                val minLen = lists.minOf { it.size }
                return (0 until minLen).map { i -> lists.map { it[i] } }
            }
            "list", "tuple" -> {
                val seq = posArgs.firstOrNull() as? List<*> ?: emptyList<Any?>()
                return seq.toList()
            }
            "round" -> return toDouble(posArgs.firstOrNull(), lineNo).roundToLong()
            "int" -> {
                val a = posArgs.firstOrNull()
                return if (a is Boolean) (if (a) 1L else 0L) else toLong(a, lineNo)
            }
            "float" -> return toDouble(posArgs.firstOrNull(), lineNo)
            "str" -> return formatPythonValue(posArgs.firstOrNull())
            "len" -> return when (val a = posArgs.firstOrNull()) {
                is List<*> -> a.size.toLong()
                is String -> a.length.toLong()
                else -> 0L
            }
            "min" -> return posArgs.map { toDouble(it, lineNo) }.minOrNull() ?: 0.0
            "max" -> return posArgs.map { toDouble(it, lineNo) }.maxOrNull() ?: 0.0
        }

        // User-defined Python functions (`def foo(...):`) with positional + keyword arg binding
        env.functions[fnName]?.let { fn ->
            val savedVars = LinkedHashMap(env.vars)
            try {
                for (i in fn.params.indices) {
                    val p = fn.params[i]
                    val value = when {
                        i < posArgs.size -> posArgs[i]
                        kwArgs.containsKey(p.name) -> kwArgs[p.name]
                        p.defaultExpr != null -> evalExpr(p.defaultExpr, env, lineNo)
                        else -> throw ScriptAbortException("TypeError at line $lineNo: ${fn.name}() missing required argument: '${p.name}'")
                    }
                    env.vars[p.name] = value
                }
                return try {
                    execBlock(fn.bodyLines, 0, fn.bodyLines.size, env)
                    null
                } catch (ret: ReturnSignal) {
                    ret.value
                }
            } finally {
                env.vars.clear()
                env.vars.putAll(savedVars)
            }
        }

        if (fnName.startsWith("dpy.")) {
            val op = fnName.removePrefix("dpy.")
            if (op == "get") {
                val targetName = kwArgs["name"]?.let { formatPythonValue(it) }
                    ?: posArgs.firstOrNull()?.let { formatPythonValue(it) }
                    ?: ""
                return FallbackNodeHandle(targetName)
            }
            if (op == "active") {
                return FallbackNodeHandle(env.activeNodeName)
            }
            if (op == "pipe") {
                val first = kwArgs["points_csv"] ?: kwArgs["name"] ?: posArgs.getOrNull(0)
                if (first is FallbackNodeHandle) return first
                val raw = first?.let { formatPythonValue(it) }.orEmpty()
                val radiusVal = kwArgs["radius"] ?: posArgs.getOrNull(1)
                val segVal = kwArgs["segments"] ?: posArgs.getOrNull(2)
                val colorVal = kwArgs["color"] ?: posArgs.getOrNull(4)
                val roughVal = kwArgs["roughness"] ?: posArgs.getOrNull(5)
                if (radiusVal == null && colorVal == null && roughVal == null && !raw.contains(',') && !raw.contains(';')) {
                    return FallbackNodeHandle(raw)
                }
                val nm = (kwArgs["name"] ?: posArgs.getOrNull(3))?.let { formatPythonValue(it) }?.takeIf { it.isNotBlank() }
                    ?: env.nextPipeName()
                val seg = clampPipeSegments(segVal?.let { toLong(it, lineNo) } ?: 16L)
                val radius = radiusVal?.let { toDouble(it, lineNo) }
                val pts = formatCurvePointsWithRadius(raw, radius)
                val radialSides = (kwArgs["radial_sides"] ?: posArgs.getOrNull(6))?.let { toLong(it, lineNo) } ?: 10L
                val taper = (kwArgs["taper"] ?: posArgs.getOrNull(7))?.let { toBool(it) } ?: false
                val profile = (kwArgs["profile"] ?: posArgs.getOrNull(8))?.let { formatPythonValue(it) } ?: "ROUND"
                env.pushCommand(
                    JSONObject()
                        .put("op", "add_curve_tube")
                        .put("name", nm)
                        .put("points_csv", pts)
                        .put("segments", seg)
                        .put("radial_sides", radialSides)
                        .put("taper", taper)
                        .put("profile", profile)
                )
                if (colorVal != null || roughVal != null) {
                    env.pushCommand(
                        JSONObject()
                            .put("op", "set_material")
                            .put("name", nm)
                            .put("color", colorVal?.let { formatPythonValue(it) } ?: "#94A3B8")
                            .put("metallic", 0.0)
                            .put("roughness", roughVal?.let { toDouble(it, lineNo) } ?: 0.5)
                    )
                }
                env.activeNodeName = nm
                val r = radius ?: 0.1
                return FallbackNodeHandle(nm, half = Triple(r, r, r), segments = seg)
            }
            if (op == "box" || op == "sphere" || op == "cyl" || op == "cone" || op == "torus") {
                val kind = when (op) {
                    "box" -> "cube"
                    "cyl" -> "cylinder"
                    else -> op
                }
                val first = posArgs.getOrNull(0)
                val isLegacyNameFirst = first is String
                val nm = kwArgs["name"]?.let { formatPythonValue(it) }?.takeIf { it.isNotBlank() }
                    ?: (if (isLegacyNameFirst) first as String else "").takeIf { it.isNotBlank() }
                    ?: env.nextPipeName()
                val seg: Int? = if (op == "box") {
                    null
                } else {
                    val segRaw = kwArgs["segments"] ?: when {
                        isLegacyNameFirst -> null
                        op == "sphere" -> posArgs.getOrNull(1)
                        else -> posArgs.getOrNull(2)
                    }
                    clampPipeSegments(segRaw?.let { toLong(it, lineNo) } ?: 24L)
                }
                val sizeVal = kwArgs["size"] ?: if (isLegacyNameFirst) posArgs.getOrNull(1) else null
                val s = if (sizeVal != null) {
                    parseVec3OrScalar(sizeVal, lineNo)
                } else if (isLegacyNameFirst) {
                    if (op == "torus") Triple(1.0, 0.3, 1.0) else Triple(1.0, 1.0, 1.0)
                } else {
                    when (op) {
                        "box" -> {
                            val w = (kwArgs["w"] ?: posArgs.getOrNull(0))?.let { toDouble(it, lineNo) } ?: 1.0
                            val h = (kwArgs["h"] ?: posArgs.getOrNull(1))?.let { toDouble(it, lineNo) } ?: 1.0
                            val d = (kwArgs["d"] ?: posArgs.getOrNull(2))?.let { toDouble(it, lineNo) } ?: 1.0
                            Triple(w, h, d)
                        }
                        "sphere" -> {
                            val r = (kwArgs["r"] ?: posArgs.getOrNull(0))?.let { toDouble(it, lineNo) } ?: 0.5
                            Triple(r * 2.0, r * 2.0, r * 2.0)
                        }
                        "cyl", "cone" -> {
                            val r = (kwArgs["r"] ?: posArgs.getOrNull(0))?.let { toDouble(it, lineNo) } ?: 0.5
                            val h = (kwArgs["h"] ?: posArgs.getOrNull(1))?.let { toDouble(it, lineNo) } ?: 1.0
                            Triple(r * 2.0, h, r * 2.0)
                        }
                        "torus" -> {
                            val r = (kwArgs["r"] ?: posArgs.getOrNull(0))?.let { toDouble(it, lineNo) } ?: 0.5
                            val tube = (kwArgs["tube"] ?: posArgs.getOrNull(1))?.let { toDouble(it, lineNo) } ?: 0.15
                            val outer = (r + tube) * 2.0
                            Triple(outer, tube * 2.0, outer)
                        }
                        else -> Triple(1.0, 1.0, 1.0)
                    }
                }
                val posVal = kwArgs["pos"] ?: kwArgs["position"] ?: kwArgs["location"] ?: if (isLegacyNameFirst) posArgs.getOrNull(2) else null
                val rotVal = kwArgs["rot"] ?: kwArgs["rotation"] ?: if (isLegacyNameFirst) posArgs.getOrNull(3) else null
                val p = if (posVal != null) parseVec3OrScalar(posVal, lineNo) else Triple(0.0, 0.0, 0.0)
                val r = if (rotVal != null) parseVec3OrScalar(rotVal, lineNo) else Triple(0.0, 0.0, 0.0)
                val col = kwArgs["color"]?.let { formatPythonValue(it) }
                    ?: (if (isLegacyNameFirst) posArgs.getOrNull(4)?.let { formatPythonValue(it) } else null)
                    ?: "#94A3B8"
                val met = (kwArgs["metallic"] ?: kwArgs["metalness"] ?: if (isLegacyNameFirst) posArgs.getOrNull(5) else null)?.let { toDouble(it, lineNo) } ?: 0.0
                val rgh = (kwArgs["roughness"] ?: if (isLegacyNameFirst) posArgs.getOrNull(6) else null)?.let { toDouble(it, lineNo) } ?: 0.5
                val em = maxOf(
                    (kwArgs["emission"] ?: if (isLegacyNameFirst) posArgs.getOrNull(7) else null)?.let { toDouble(it, lineNo) } ?: 0.0,
                    kwArgs["emissive"]?.let { toDouble(it, lineNo) } ?: 0.0
                )
                val parent = kwArgs["parent"]?.let { formatPythonValue(it) }
                    ?: (if (isLegacyNameFirst) posArgs.getOrNull(8)?.let { formatPythonValue(it) } else null)
                    ?: ""
                val ground = (kwArgs["ground"] ?: if (isLegacyNameFirst) posArgs.getOrNull(9) else null)?.let { toBool(it) } ?: false
                pushAddPartCommand(env, nm, kind, p, s, r, col, met, rgh, em, parent, ground)
                env.activeNodeName = nm
                val meta = PipePrimMeta(kind, s, r, col, met, rgh, em)
                return FallbackNodeHandle(
                    name = nm,
                    loc = p,
                    rot = r,
                    scl = Triple(1.0, 1.0, 1.0),
                    half = Triple(s.first * 0.5, s.second * 0.5, s.third * 0.5),
                    segments = seg,
                    meta = meta
                )
            }
            if (op == "cut" || op == "join" || op == "intersect") {
                val first = kwArgs["tool_or_target"] ?: kwArgs["target"] ?: posArgs.getOrNull(0)
                val second = kwArgs["tool"] ?: kwArgs["other"] ?: kwArgs["cutter"] ?: if (first != null && posArgs.size >= 2) posArgs.getOrNull(1) else null
                val atList = kwArgs["at"] as? List<*>
                val deleteCutterRaw = kwArgs["delete_cutter"]
                val keepTool = if (deleteCutterRaw != null) !toBool(deleteCutterRaw) else (kwArgs["keep_tool"]?.let { toBool(it) } ?: false)
                val smoothK = clampSmoothK((kwArgs["smooth_k"])?.let { toDouble(it, lineNo) } ?: 0.0)
                val resolution = clampSdfResolution((kwArgs["resolution"])?.let { toLong(it, lineNo) } ?: 40L).toLong()
                val isFunctional = second != null
                if (isFunctional) {
                    val targetH = first as? FallbackNodeHandle ?: FallbackNodeHandle(first?.let { formatPythonValue(it) }.orEmpty())
                    val mode = when (op) {
                        "cut" -> "DIFFERENCE"
                        "join" -> "UNION"
                        else -> "INTERSECTION"
                    }
                    return execPipeBoolean(targetH, second, mode, atList, keepTool, smoothK, resolution.toInt(), env, lineNo)
                }
                val toolObj = kwArgs["cutter"] ?: kwArgs["other"] ?: kwArgs["tool"] ?: first ?: ""
                return DpyPipeOp(
                    op,
                    mapOf(
                        "tool" to toolObj,
                        "at" to atList,
                        "keep_tool" to keepTool,
                        "smooth_k" to smoothK,
                        "resolution" to resolution
                    )
                )
            }
            if (op == "on") {
                val baseExplicit = kwArgs["base"] ?: kwArgs["target"]
                val first = kwArgs["base_or_target"] ?: posArgs.getOrNull(0)
                val isFunctional = (baseExplicit != null && posArgs.isNotEmpty() && !kwArgs.containsKey("target")) || posArgs.size >= 2
                val gap = (kwArgs["gap"])?.let { toDouble(it, lineNo) } ?: 0.0
                val relation = (kwArgs["relation"])?.let { formatPythonValue(it) } ?: "on_top"
                val offX = (kwArgs["offset_x"])?.let { toDouble(it, lineNo) } ?: 0.0
                val offZ = (kwArgs["offset_z"])?.let { toDouble(it, lineNo) } ?: 0.0
                val faceTarget = (kwArgs["face_target"])?.let { toBool(it) } ?: false
                if (isFunctional) {
                    val targetH = first as? FallbackNodeHandle ?: FallbackNodeHandle(first?.let { formatPythonValue(it) }.orEmpty())
                    val baseObj = baseExplicit ?: posArgs.getOrNull(1)
                    return applyPipeOp(
                        targetH,
                        DpyPipeOp("on", mapOf("base" to baseObj, "gap" to gap, "relation" to relation, "offset_x" to offX, "offset_z" to offZ, "face_target" to faceTarget)),
                        env,
                        lineNo
                    )
                }
                val baseObj = baseExplicit ?: first
                return DpyPipeOp("on", mapOf("base" to baseObj, "gap" to gap, "relation" to relation, "offset_x" to offX, "offset_z" to offZ, "face_target" to faceTarget))
            }
            if (op == "align") {
                val first = posArgs.getOrNull(0)
                val isFunctional = first is FallbackNodeHandle || posArgs.size >= 4
                if (isFunctional) {
                    val targetH = first as? FallbackNodeHandle ?: FallbackNodeHandle(first?.let { formatPythonValue(it) }.orEmpty())
                    val axis = (kwArgs["axis"] ?: posArgs.getOrNull(1))?.let { formatPythonValue(it) } ?: "y"
                    val anchor = (kwArgs["anchor"] ?: posArgs.getOrNull(2))?.let { formatPythonValue(it) } ?: "center"
                    val value = (kwArgs["value"] ?: posArgs.getOrNull(3))?.let { toDouble(it, lineNo) } ?: 0.0
                    return applyPipeOp(targetH, DpyPipeOp("align", mapOf("axis" to axis, "anchor" to anchor, "value" to value)), env, lineNo)
                }
                val axis = (kwArgs["axis"] ?: first)?.let { formatPythonValue(it) } ?: "y"
                val anchor = (kwArgs["anchor"] ?: posArgs.getOrNull(1))?.let { formatPythonValue(it) } ?: "center"
                val value = (kwArgs["value"] ?: posArgs.getOrNull(2))?.let { toDouble(it, lineNo) } ?: 0.0
                return DpyPipeOp("align", mapOf("axis" to axis, "anchor" to anchor, "value" to value))
            }
            if (op == "mat") {
                val first = posArgs.getOrNull(0)
                val em = maxOf(
                    (kwArgs["emission"])?.let { toDouble(it, lineNo) } ?: 0.0,
                    (kwArgs["emissive"])?.let { toDouble(it, lineNo) } ?: 0.0
                )
                val surf = (kwArgs["surface"])?.let { formatPythonValue(it) } ?: ""
                val sss = kwArgs["sss"]?.let { toDouble(it, lineNo) }
                val clearcoat = kwArgs["clearcoat"]?.let { toDouble(it, lineNo) }
                val bump = kwArgs["bump"]?.let { toDouble(it, lineNo) }
                val rghOpt = kwArgs["roughness"]?.let { toDouble(it, lineNo) }
                val metOpt = (kwArgs["metallic"] ?: kwArgs["metalness"])?.let { toDouble(it, lineNo) }
                val isFunctionalHandle = first is FallbackNodeHandle
                val isFunctionalName = first is String && !first.startsWith("#") && (kwArgs.containsKey("color") || (posArgs.getOrNull(1) is String))
                if (isFunctionalHandle || isFunctionalName) {
                    val targetH = first as? FallbackNodeHandle ?: FallbackNodeHandle(first.toString())
                    val col = (kwArgs["color"] ?: posArgs.getOrNull(1))?.let { formatPythonValue(it) } ?: "#38BDF8"
                    val matArgs = buildPipeMatArgs(col, rghOpt, metOpt, em, surf, sss, clearcoat, bump)
                    return applyPipeOp(targetH, DpyPipeOp("mat", matArgs), env, lineNo)
                }
                val col = (kwArgs["color"] ?: first)?.let { formatPythonValue(it) } ?: "#38BDF8"
                val matArgs = buildPipeMatArgs(col, rghOpt, metOpt, em, surf, sss, clearcoat, bump)
                return DpyPipeOp("mat", matArgs)
            }
            if (op == "repair") {
                val first = kwArgs["target"] ?: posArgs.getOrNull(0)
                val smoothAngle = ((kwArgs["smooth_angle"] ?: posArgs.getOrNull(1))?.let { toDouble(it, lineNo) } ?: 60.0).coerceIn(0.0, 180.0)
                if (first is FallbackNodeHandle) {
                    return applyPipeOp(first, DpyPipeOp("repair", mapOf("smooth_angle" to smoothAngle)), env, lineNo)
                }
                if (first is String && first.isNotEmpty()) {
                    return applyPipeOp(FallbackNodeHandle(first), DpyPipeOp("repair", mapOf("smooth_angle" to smoothAngle)), env, lineNo)
                }
                return DpyPipeOp("repair", mapOf("smooth_angle" to smoothAngle))
            }
            if (op == "smooth") {
                val first = posArgs.getOrNull(0)
                if (first is FallbackNodeHandle || (first is String && (posArgs.size >= 2 || kwArgs.containsKey("levels")))) {
                    val targetH = first as? FallbackNodeHandle ?: FallbackNodeHandle(first.toString())
                    val lvl = clampSmoothLevels((kwArgs["levels"] ?: posArgs.getOrNull(1))?.let { toLong(it, lineNo) } ?: 1L).toLong()
                    return applyPipeOp(targetH, DpyPipeOp("smooth", mapOf("levels" to lvl)), env, lineNo)
                }
                val lvl = clampSmoothLevels((kwArgs["levels"] ?: first)?.let { toLong(it, lineNo) } ?: 1L).toLong()
                return DpyPipeOp("smooth", mapOf("levels" to lvl))
            }
            if (op == "shift") {
                val first = kwArgs["x"] ?: posArgs.getOrNull(0)
                if (first is FallbackNodeHandle) {
                    val second = posArgs.getOrNull(1)
                    val (dx, dy, dz) = if (second is List<*>) {
                        parseVec3OrScalar(second, lineNo)
                    } else {
                        Triple(
                            second?.let { toDouble(it, lineNo) } ?: 0.0,
                            posArgs.getOrNull(2)?.let { toDouble(it, lineNo) } ?: 0.0,
                            posArgs.getOrNull(3)?.let { toDouble(it, lineNo) } ?: 0.0
                        )
                    }
                    return applyPipeOp(first, DpyPipeOp("shift", mapOf("x" to dx, "y" to dy, "z" to dz)), env, lineNo)
                }
                val (dx, dy, dz) = if (first is List<*>) {
                    parseVec3OrScalar(first, lineNo)
                } else {
                    Triple(
                        first?.let { toDouble(it, lineNo) } ?: 0.0,
                        (kwArgs["y"] ?: posArgs.getOrNull(1))?.let { toDouble(it, lineNo) } ?: 0.0,
                        (kwArgs["z"] ?: posArgs.getOrNull(2))?.let { toDouble(it, lineNo) } ?: 0.0
                    )
                }
                return DpyPipeOp("shift", mapOf("x" to dx, "y" to dy, "z" to dz))
            }
            if (op == "turn") {
                val first = kwArgs["rx"] ?: posArgs.getOrNull(0)
                if (first is FallbackNodeHandle) {
                    val second = posArgs.getOrNull(1)
                    val (drx, dry, drz) = if (second is List<*>) {
                        parseVec3OrScalar(second, lineNo)
                    } else {
                        Triple(
                            second?.let { toDouble(it, lineNo) } ?: 0.0,
                            posArgs.getOrNull(2)?.let { toDouble(it, lineNo) } ?: 0.0,
                            posArgs.getOrNull(3)?.let { toDouble(it, lineNo) } ?: 0.0
                        )
                    }
                    return applyPipeOp(first, DpyPipeOp("turn", mapOf("rx" to drx, "ry" to dry, "rz" to drz)), env, lineNo)
                }
                val (drx, dry, drz) = if (first is List<*>) {
                    parseVec3OrScalar(first, lineNo)
                } else {
                    Triple(
                        first?.let { toDouble(it, lineNo) } ?: 0.0,
                        (kwArgs["ry"] ?: posArgs.getOrNull(1))?.let { toDouble(it, lineNo) } ?: 0.0,
                        (kwArgs["rz"] ?: posArgs.getOrNull(2))?.let { toDouble(it, lineNo) } ?: 0.0
                    )
                }
                return DpyPipeOp("turn", mapOf("rx" to drx, "ry" to dry, "rz" to drz))
            }
            if (op == "resize") {
                val first = kwArgs["sx"] ?: posArgs.getOrNull(0)
                if (first is FallbackNodeHandle) {
                    val second = posArgs.getOrNull(1)
                    val (dsx, dsy, dsz) = if (second is List<*>) {
                        parseVec3OrScalar(second, lineNo)
                    } else {
                        val sx = second?.let { toDouble(it, lineNo) } ?: 1.0
                        val sy = posArgs.getOrNull(2)?.let { toDouble(it, lineNo) } ?: sx
                        val sz = posArgs.getOrNull(3)?.let { toDouble(it, lineNo) } ?: sx
                        Triple(sx, sy, sz)
                    }
                    return applyPipeOp(first, DpyPipeOp("resize", mapOf("sx" to dsx, "sy" to dsy, "sz" to dsz)), env, lineNo)
                }
                val (dsx, dsy, dsz) = if (first is List<*>) {
                    parseVec3OrScalar(first, lineNo)
                } else {
                    val sx = first?.let { toDouble(it, lineNo) } ?: 1.0
                    val sy = (kwArgs["sy"] ?: posArgs.getOrNull(1))?.let { toDouble(it, lineNo) } ?: sx
                    val sz = (kwArgs["sz"] ?: posArgs.getOrNull(2))?.let { toDouble(it, lineNo) } ?: sx
                    Triple(sx, sy, sz)
                }
                return DpyPipeOp("resize", mapOf("sx" to dsx, "sy" to dsy, "sz" to dsz))
            }
            if (op == "mirror") {
                val first = posArgs.getOrNull(0)
                val weld = kwArgs["weld"]?.let { toBool(it) } ?: true
                if (first is FallbackNodeHandle) {
                    val axis = (kwArgs["axis"] ?: posArgs.getOrNull(1))?.let { formatPythonValue(it) } ?: "x"
                    val newName = kwArgs["new_name"]?.let { formatPythonValue(it) }.orEmpty()
                    return applyPipeOp(first, DpyPipeOp("mirror", mapOf("axis" to axis, "weld" to weld, "new_name" to newName)), env, lineNo)
                }
                if (pipeRhs || kwArgs.containsKey("new_name")) {
                    val firstStr = first?.let { formatPythonValue(it) }.orEmpty()
                    val isAxisFirst = firstStr.lowercase() in listOf("x", "y", "z")
                    val axis = (kwArgs["axis"] ?: if (isAxisFirst) firstStr else posArgs.getOrNull(1)?.let { formatPythonValue(it) } ?: "x")
                    val newName = kwArgs["new_name"]?.let { formatPythonValue(it) }
                        ?: kwArgs["name"]?.let { formatPythonValue(it) }
                        ?: if (!isAxisFirst) firstStr else ""
                    return DpyPipeOp("mirror", mapOf("axis" to axis, "weld" to weld, "new_name" to newName))
                }
            }
            if (op == "checkpoint") {
                val tag = (kwArgs["tag"] ?: posArgs.getOrNull(0))?.let { formatPythonValue(it) }?.ifBlank { "default" } ?: "default"
                env.pushCommand(
                    JSONObject()
                        .put("op", "audit_scene")
                        .put("ground_tol", 0.05)
                        .put("max_lights", 8L)
                        .put("auto_fix_floating", false)
                        .put("fix_flat_roughness", false)
                        .put("directive", "checkpoint:$tag")
                )
                return tag
            }
            if (op == "rollback") {
                val tag = (kwArgs["tag"] ?: posArgs.getOrNull(0))?.let { formatPythonValue(it) }?.ifBlank { "default" } ?: "default"
                env.pushCommand(
                    JSONObject()
                        .put("op", "audit_scene")
                        .put("ground_tol", 0.05)
                        .put("max_lights", 8L)
                        .put("auto_fix_floating", false)
                        .put("fix_flat_roughness", false)
                        .put("directive", "rollback:$tag")
                )
                return tag
            }
            if (op == "rect2d") {
                val w = (kwArgs["w"] ?: posArgs.getOrNull(0))?.let { toDouble(it, lineNo) } ?: 1.0
                val d = (kwArgs["d"] ?: posArgs.getOrNull(1))?.let { toDouble(it, lineNo) } ?: 1.0
                val cx = (kwArgs["cx"] ?: posArgs.getOrNull(2))?.let { toDouble(it, lineNo) } ?: 0.0
                val cz = (kwArgs["cz"] ?: posArgs.getOrNull(3))?.let { toDouble(it, lineNo) } ?: 0.0
                val hw = w * 0.5
                val hd = d * 0.5
                return listOf(
                    listOf(cx - hw, cz + hd),
                    listOf(cx + hw, cz + hd),
                    listOf(cx + hw, cz - hd),
                    listOf(cx - hw, cz - hd)
                )
            }
            if (op == "circle2d") {
                val r = (kwArgs["r"] ?: posArgs.getOrNull(0))?.let { toDouble(it, lineNo) } ?: 0.5
                val seg = ((kwArgs["segments"] ?: posArgs.getOrNull(1))?.let { toLong(it, lineNo) } ?: 24L).toInt().coerceIn(8, 48)
                val cx = (kwArgs["cx"] ?: posArgs.getOrNull(2))?.let { toDouble(it, lineNo) } ?: 0.0
                val cz = (kwArgs["cz"] ?: posArgs.getOrNull(3))?.let { toDouble(it, lineNo) } ?: 0.0
                return (0 until seg).map { i ->
                    val a = 2.0 * Math.PI * i.toDouble() / seg.toDouble()
                    listOf(cx + kotlin.math.cos(a) * r, cz - kotlin.math.sin(a) * r)
                }
            }
            if (op == "slot2d") {
                val len = (kwArgs["length"] ?: posArgs.getOrNull(0))?.let { toDouble(it, lineNo) } ?: 1.0
                val wid = (kwArgs["width"] ?: posArgs.getOrNull(1))?.let { toDouble(it, lineNo) } ?: 0.3
                val seg = ((kwArgs["segments"] ?: posArgs.getOrNull(2))?.let { toLong(it, lineNo) } ?: 16L).toInt().coerceIn(8, 48)
                val halfSeg = maxOf(4, seg / 2)
                val r = maxOf(0.002, wid * 0.5)
                val straight = maxOf(0.0, len * 0.5 - r)
                val out = ArrayList<List<Double>>()
                for (i in 0..halfSeg) {
                    val a = -Math.PI * 0.5 + Math.PI * i.toDouble() / halfSeg.toDouble()
                    out.add(listOf(straight + kotlin.math.cos(a) * r, -kotlin.math.sin(a) * r))
                }
                for (i in 0..halfSeg) {
                    val a = Math.PI * 0.5 + Math.PI * i.toDouble() / halfSeg.toDouble()
                    out.add(listOf(-straight + kotlin.math.cos(a) * r, -kotlin.math.sin(a) * r))
                }
                return out
            }
            if (op == "poly2d") {
                val sides = ((kwArgs["sides"] ?: posArgs.getOrNull(0))?.let { toLong(it, lineNo) } ?: 6L).toInt().coerceIn(3, 48)
                val r = (kwArgs["r"] ?: posArgs.getOrNull(1))?.let { toDouble(it, lineNo) } ?: 0.5
                val cx = (kwArgs["cx"] ?: posArgs.getOrNull(2))?.let { toDouble(it, lineNo) } ?: 0.0
                val cz = (kwArgs["cz"] ?: posArgs.getOrNull(3))?.let { toDouble(it, lineNo) } ?: 0.0
                return (0 until sides).map { i ->
                    val a = 2.0 * Math.PI * i.toDouble() / sides.toDouble()
                    listOf(cx + kotlin.math.cos(a) * r, cz - kotlin.math.sin(a) * r)
                }
            }
            if (op == "extrude2d" || op == "revolve" || op == "sweep" || op == "gear" || op == "thread") {
                fun toPairArray(raw: Any?): org.json.JSONArray {
                    val arr = org.json.JSONArray()
                    val list = raw as? List<*> ?: return arr
                    for (item in list.take(256)) {
                        val pt = item as? List<*> ?: continue
                        if (pt.size >= 2) {
                            arr.put(org.json.JSONArray().put(toDouble(pt[0], lineNo)).put(toDouble(pt[1], lineNo)))
                        }
                    }
                    return arr
                }
                fun toVec3Array(raw: Any?): org.json.JSONArray {
                    val arr = org.json.JSONArray()
                    val list = raw as? List<*> ?: return arr
                    for (item in list.take(256)) {
                        val pt = item as? List<*> ?: continue
                        if (pt.size >= 3) {
                            arr.put(
                                org.json.JSONArray()
                                    .put(toDouble(pt[0], lineNo))
                                    .put(toDouble(pt[1], lineNo))
                                    .put(toDouble(pt[2], lineNo))
                            )
                        }
                    }
                    return arr
                }
                fun pushP9e(payload: JSONObject) {
                    env.pushCommand(
                        JSONObject()
                            .put("op", "audit_scene")
                            .put("ground_tol", 0.05)
                            .put("max_lights", 8L)
                            .put("auto_fix_floating", false)
                            .put("fix_flat_roughness", false)
                            .put("directive", "p9e:$payload")
                    )
                }
                fun bounds2dOf(arr: org.json.JSONArray): Pair<Double, Double> {
                    if (arr.length() == 0) return 0.5 to 0.5
                    var minX = Double.POSITIVE_INFINITY; var maxX = Double.NEGATIVE_INFINITY
                    var minZ = Double.POSITIVE_INFINITY; var maxZ = Double.NEGATIVE_INFINITY
                    for (i in 0 until arr.length()) {
                        val p = arr.getJSONArray(i)
                        val x = p.getDouble(0); val z = p.getDouble(1)
                        if (x < minX) minX = x; if (x > maxX) maxX = x
                        if (z < minZ) minZ = z; if (z > maxZ) maxZ = z
                    }
                    return maxOf(0.01, (maxX - minX) * 0.5) to maxOf(0.01, (maxZ - minZ) * 0.5)
                }
                val nm = kwArgs["name"]?.let { formatPythonValue(it) }?.takeIf { it.isNotBlank() } ?: env.nextPipeTmpName()
                val posRaw = kwArgs["pos"] ?: kwArgs["position"]
                val pos = if (posRaw != null) parseVec3OrScalar(posRaw, lineNo) else Triple(0.0, 0.0, 0.0)
                val col = kwArgs["color"]?.let { formatPythonValue(it) } ?: "#94A3B8"
                val surf = kwArgs["surface"]?.let { formatPythonValue(it) } ?: ""
                val defaultRgh = when (op) {
                    "gear" -> 0.35
                    "thread" -> 0.30
                    else -> 0.5
                }
                val defaultMet = when (op) {
                    "gear" -> 0.85
                    "thread" -> 0.90
                    else -> 0.0
                }
                val rgh = kwArgs["roughness"]?.let { toDouble(it, lineNo) } ?: defaultRgh
                val met = (kwArgs["metallic"] ?: kwArgs["metalness"])?.let { toDouble(it, lineNo) } ?: defaultMet
                val basePayload = JSONObject()
                    .put("k", op)
                    .put("name", nm)
                    .put("pos", org.json.JSONArray().put(pos.first).put(pos.second).put(pos.third))
                    .put("color", col)
                    .put("roughness", rgh)
                    .put("metallic", met)
                    .put("surface", surf)
                when (op) {
                    "extrude2d" -> {
                        val pts = toPairArray(kwArgs["points_2d"] ?: posArgs.getOrNull(0))
                        val holesRaw = kwArgs["holes"] ?: posArgs.getOrNull(2)
                        val holesArr = org.json.JSONArray()
                        if (holesRaw is List<*>) {
                            for (h in holesRaw) {
                                val hp = toPairArray(h)
                                if (hp.length() >= 3) holesArr.put(hp)
                            }
                        }
                        val depth = maxOf(0.004, (kwArgs["depth"] ?: posArgs.getOrNull(1))?.let { toDouble(it, lineNo) } ?: 0.2)
                        val bevel = maxOf(0.0, (kwArgs["bevel"] ?: posArgs.getOrNull(3))?.let { toDouble(it, lineNo) } ?: 0.0)
                        basePayload.put("pts", pts).put("holes", holesArr).put("depth", depth).put("bevel", bevel)
                        pushP9e(basePayload)
                        val (hx, hz) = bounds2dOf(pts)
                        return FallbackNodeHandle(nm, loc = pos, half = Triple(hx, depth * 0.5, hz))
                    }
                    "revolve" -> {
                        val prof = toPairArray(kwArgs["profile_rz"] ?: posArgs.getOrNull(0))
                        val segs = ((kwArgs["segments"] ?: posArgs.getOrNull(1))?.let { toLong(it, lineNo) } ?: 24L).toInt().coerceIn(8, 48)
                        basePayload.put("profile", prof).put("segments", segs)
                        pushP9e(basePayload)
                        var maxR = 0.25
                        var minY = 0.0; var maxY = 0.5
                        if (prof.length() > 0) {
                            maxR = 0.01; minY = Double.POSITIVE_INFINITY; maxY = Double.NEGATIVE_INFINITY
                            for (i in 0 until prof.length()) {
                                val p = prof.getJSONArray(i)
                                maxR = maxOf(maxR, kotlin.math.abs(p.getDouble(0)))
                                minY = minOf(minY, p.getDouble(1))
                                maxY = maxOf(maxY, p.getDouble(1))
                            }
                        }
                        return FallbackNodeHandle(nm, loc = pos, half = Triple(maxR, maxOf(0.01, (maxY - minY) * 0.5), maxR))
                    }
                    "sweep" -> {
                        val prof = toPairArray(kwArgs["profile_2d"] ?: posArgs.getOrNull(0))
                        val path = toVec3Array(kwArgs["path_3d"] ?: posArgs.getOrNull(1))
                        val closed = (kwArgs["closed"] ?: posArgs.getOrNull(2))?.let { toBool(it) } ?: false
                        basePayload.put("profile", prof).put("path", path).put("closed", closed)
                        pushP9e(basePayload)
                        val (hx, hz) = bounds2dOf(prof)
                        var hy = 0.5
                        if (path.length() > 0) {
                            var minY = Double.POSITIVE_INFINITY; var maxY = Double.NEGATIVE_INFINITY
                            for (i in 0 until path.length()) {
                                val y = path.getJSONArray(i).getDouble(1)
                                minY = minOf(minY, y); maxY = maxOf(maxY, y)
                            }
                            hy = maxOf(0.01, (maxY - minY) * 0.5 + hz)
                        }
                        return FallbackNodeHandle(nm, loc = pos, half = Triple(hx, hy, hz))
                    }
                    "gear" -> {
                        val teeth = ((kwArgs["teeth"] ?: posArgs.getOrNull(0))?.let { toLong(it, lineNo) } ?: 16L).toInt().coerceIn(6, 96)
                        val mod = maxOf(0.002, (kwArgs["module"] ?: posArgs.getOrNull(1))?.let { toDouble(it, lineNo) } ?: 0.05)
                        val h = maxOf(0.005, (kwArgs["height"] ?: posArgs.getOrNull(2))?.let { toDouble(it, lineNo) } ?: 0.12)
                        val bore = maxOf(0.0, (kwArgs["bore"] ?: posArgs.getOrNull(3))?.let { toDouble(it, lineNo) } ?: 0.0)
                        basePayload.put("teeth", teeth).put("module", mod).put("height", h).put("bore", bore)
                        pushP9e(basePayload)
                        val ro = mod * teeth * 0.5 + mod
                        return FallbackNodeHandle(nm, loc = pos, half = Triple(ro, h * 0.5, ro))
                    }
                    else -> {
                        val rMin = maxOf(0.002, (kwArgs["r_minor"] ?: posArgs.getOrNull(0))?.let { toDouble(it, lineNo) } ?: 0.08)
                        val rMaj = maxOf(rMin + 0.002, (kwArgs["r_major"] ?: posArgs.getOrNull(1))?.let { toDouble(it, lineNo) } ?: 0.10)
                        val pitch = maxOf(0.004, (kwArgs["pitch"] ?: posArgs.getOrNull(2))?.let { toDouble(it, lineNo) } ?: 0.04)
                        val turns = ((kwArgs["turns"] ?: posArgs.getOrNull(3))?.let { toLong(it, lineNo) } ?: 6L).toInt().coerceIn(1, 24)
                        val segs = ((kwArgs["segments"] ?: posArgs.getOrNull(4))?.let { toLong(it, lineNo) } ?: 24L).toInt().coerceIn(8, 48)
                        basePayload.put("r_minor", rMin).put("r_major", rMaj).put("pitch", pitch).put("turns", turns).put("segments", segs)
                        pushP9e(basePayload)
                        return FallbackNodeHandle(nm, loc = pos, half = Triple(rMaj, (turns * pitch) * 0.5, rMaj))
                    }
                }
            }
            if (op == "bevel_region") {
                val first = posArgs.getOrNull(0)
                val second = posArgs.getOrNull(1)
                if (first is FallbackNodeHandle) {
                    val reg = (kwArgs["region"] ?: second)?.let { formatPythonValue(it) } ?: "top"
                    val amt = ((kwArgs["amount"] ?: posArgs.getOrNull(2))?.let { toDouble(it, lineNo) } ?: 0.02).coerceIn(0.002, 0.45)
                    return applyPipeOp(first, DpyPipeOp("bevel_region", mapOf("region" to reg, "amount" to amt)), env, lineNo)
                }
                if (first is String && second is String) {
                    val reg = (kwArgs["region"] ?: second).let { formatPythonValue(it) }
                    val amt = ((kwArgs["amount"] ?: posArgs.getOrNull(2))?.let { toDouble(it, lineNo) } ?: 0.02).coerceIn(0.002, 0.45)
                    return applyPipeOp(FallbackNodeHandle(first), DpyPipeOp("bevel_region", mapOf("region" to reg, "amount" to amt)), env, lineNo)
                }
                val reg = (kwArgs["region"] ?: first)?.let { formatPythonValue(it) } ?: "top"
                val amt = ((kwArgs["amount"] ?: second)?.let { toDouble(it, lineNo) } ?: 0.02).coerceIn(0.002, 0.45)
                return DpyPipeOp("bevel_region", mapOf("region" to reg, "amount" to amt))
            }
            if (op == "inset_region") {
                val first = posArgs.getOrNull(0)
                val second = posArgs.getOrNull(1)
                if (first is FallbackNodeHandle) {
                    val reg = (kwArgs["region"] ?: second)?.let { formatPythonValue(it) } ?: "top"
                    val amt = ((kwArgs["amount"] ?: posArgs.getOrNull(2))?.let { toDouble(it, lineNo) } ?: 0.05).coerceIn(0.002, 0.45)
                    val dep = ((kwArgs["depth"] ?: posArgs.getOrNull(3))?.let { toDouble(it, lineNo) } ?: 0.0).coerceIn(-0.5, 0.5)
                    return applyPipeOp(first, DpyPipeOp("inset_region", mapOf("region" to reg, "amount" to amt, "depth" to dep)), env, lineNo)
                }
                if (first is String && second is String) {
                    val reg = (kwArgs["region"] ?: second).let { formatPythonValue(it) }
                    val amtRaw = kwArgs["amount"] ?: posArgs.getOrNull(2)
                    val amt = (amtRaw?.let { toDouble(it, lineNo) }?.takeIf { it > 0.0 } ?: 0.05).coerceIn(0.002, 0.45)
                    val dep = ((kwArgs["depth"] ?: posArgs.getOrNull(3))?.let { toDouble(it, lineNo) } ?: 0.0).coerceIn(-0.5, 0.5)
                    return applyPipeOp(FallbackNodeHandle(first), DpyPipeOp("inset_region", mapOf("region" to reg, "amount" to amt, "depth" to dep)), env, lineNo)
                }
                val reg = (kwArgs["region"] ?: first)?.let { formatPythonValue(it) } ?: "top"
                val amt = ((kwArgs["amount"] ?: second)?.let { toDouble(it, lineNo) } ?: 0.05).coerceIn(0.002, 0.45)
                val dep = ((kwArgs["depth"] ?: posArgs.getOrNull(2))?.let { toDouble(it, lineNo) } ?: 0.0).coerceIn(-0.5, 0.5)
                return DpyPipeOp("inset_region", mapOf("region" to reg, "amount" to amt, "depth" to dep))
            }
            if (op == "studio_lighting") {
                val preset = (kwArgs["preset"] ?: posArgs.getOrNull(0))?.let { formatPythonValue(it) }?.ifBlank { "three_point" } ?: "three_point"
                val intensity = ((kwArgs["intensity"] ?: posArgs.getOrNull(1))?.let { toDouble(it, lineNo) } ?: 1.0).coerceIn(0.2, 3.0)
                val replaceAll = (kwArgs["replace_all"] ?: posArgs.getOrNull(2))?.let { toBool(it) } ?: false
                val payload = JSONObject()
                    .put("k", "studio_lighting")
                    .put("preset", preset)
                    .put("intensity", intensity)
                    .put("replace_all", replaceAll)
                env.pushCommand(
                    JSONObject()
                        .put("op", "audit_scene")
                        .put("ground_tol", 0.05)
                        .put("max_lights", 8L)
                        .put("auto_fix_floating", false)
                        .put("fix_flat_roughness", false)
                        .put("directive", "p9f:$payload")
                )
                return ""
            }
            if (op == "auto_frame") {
                val targetRaw = kwArgs["target"] ?: posArgs.getOrNull(0)
                val target = when (targetRaw) {
                    is FallbackNodeHandle -> targetRaw.name
                    is String -> targetRaw
                    null -> ""
                    else -> formatPythonValue(targetRaw)
                }
                val angle = (kwArgs["angle"] ?: posArgs.getOrNull(1))?.let { formatPythonValue(it) }?.ifBlank { "three_quarter" } ?: "three_quarter"
                val lensMm = ((kwArgs["lens_mm"] ?: posArgs.getOrNull(2))?.let { toDouble(it, lineNo) } ?: 50.0).coerceIn(18.0, 135.0)
                val fill = ((kwArgs["fill"] ?: posArgs.getOrNull(3))?.let { toDouble(it, lineNo) } ?: 0.72).coerceIn(0.45, 0.90)
                val payload = JSONObject()
                    .put("k", "auto_frame")
                    .put("target", target)
                    .put("angle", angle)
                    .put("lens_mm", lensMm)
                    .put("fill", fill)
                env.pushCommand(
                    JSONObject()
                        .put("op", "audit_scene")
                        .put("ground_tol", 0.05)
                        .put("max_lights", 8L)
                        .put("auto_fix_floating", false)
                        .put("fix_flat_roughness", false)
                        .put("directive", "p9f:$payload")
                )
                return ""
            }
            if (op == "lookdev_audit") {
                val payload = JSONObject().put("k", "lookdev_audit")
                env.pushCommand(
                    JSONObject()
                        .put("op", "audit_scene")
                        .put("ground_tol", 0.05)
                        .put("max_lights", 8L)
                        .put("auto_fix_floating", false)
                        .put("fix_flat_roughness", false)
                        .put("directive", "p9f:$payload")
                )
                return ""
            }
            if (op == "render_pathtrace") {
                val w = ((kwArgs["width"] ?: posArgs.getOrNull(0))?.let { toDouble(it, lineNo) } ?: 640.0).toInt().coerceIn(64, 1280)
                val h = ((kwArgs["height"] ?: posArgs.getOrNull(1))?.let { toDouble(it, lineNo) } ?: 360.0).toInt().coerceIn(64, 1280)
                val spp = ((kwArgs["samples"] ?: posArgs.getOrNull(2))?.let { toDouble(it, lineNo) } ?: 24.0).toInt().coerceIn(4, 64)
                val bnc = ((kwArgs["bounces"] ?: posArgs.getOrNull(3))?.let { toDouble(it, lineNo) } ?: 4.0).toInt().coerceIn(1, 6)
                val denoise = (kwArgs["denoise"] ?: posArgs.getOrNull(4))?.let { toBool(it) } ?: true
                val exposure = ((kwArgs["exposure"] ?: posArgs.getOrNull(5))?.let { toDouble(it, lineNo) } ?: 1.0).coerceIn(0.1, 8.0)
                val out = (kwArgs["out"] ?: posArgs.getOrNull(6))?.let { formatPythonValue(it) }.orEmpty()
                val payload = JSONObject()
                    .put("k", "render_pathtrace")
                    .put("width", w)
                    .put("height", h)
                    .put("samples", spp)
                    .put("bounces", bnc)
                    .put("denoise", denoise)
                    .put("exposure", exposure)
                    .put("out", out)
                env.pushCommand(
                    JSONObject()
                        .put("op", "audit_scene")
                        .put("ground_tol", 0.05)
                        .put("max_lights", 8L)
                        .put("auto_fix_floating", false)
                        .put("fix_flat_roughness", false)
                        .put("directive", "p10a:$payload")
                )
                return ""
            }
            if (op == "import_fbx") {
                val path = (kwArgs["path"] ?: posArgs.getOrNull(0))?.let { formatPythonValue(it) }.orEmpty()
                val scale = ((kwArgs["scale"] ?: posArgs.getOrNull(1))?.let { toDouble(it, lineNo) } ?: 1.0).coerceIn(0.0001, 1000.0)
                val prefix = (kwArgs["name_prefix"] ?: posArgs.getOrNull(2))?.let { formatPythonValue(it) }.orEmpty()
                val payload = JSONObject()
                    .put("k", "import_fbx")
                    .put("path", path)
                    .put("scale", scale)
                    .put("name_prefix", prefix)
                env.pushCommand(
                    JSONObject()
                        .put("op", "audit_scene")
                        .put("ground_tol", 0.05)
                        .put("max_lights", 8L)
                        .put("auto_fix_floating", false)
                        .put("fix_flat_roughness", false)
                        .put("directive", "p10b:$payload")
                )
                return ""
            }
            if (op == "export_usdz") {
                val path = (kwArgs["path"] ?: posArgs.getOrNull(0))?.let { formatPythonValue(it) }.orEmpty()
                val payload = JSONObject()
                    .put("k", "export_usdz")
                    .put("path", path)
                env.pushCommand(
                    JSONObject()
                        .put("op", "audit_scene")
                        .put("ground_tol", 0.05)
                        .put("max_lights", 8L)
                        .put("auto_fix_floating", false)
                        .put("fix_flat_roughness", false)
                        .put("directive", "p10b:$payload")
                )
                return ""
            }
            if (op == "export_3mf") {
                val path = (kwArgs["path"] ?: posArgs.getOrNull(0))?.let { formatPythonValue(it) }.orEmpty()
                val unit = (kwArgs["unit"] ?: posArgs.getOrNull(1))?.let { formatPythonValue(it) }?.ifBlank { "millimeter" } ?: "millimeter"
                val payload = JSONObject()
                    .put("k", "export_3mf")
                    .put("path", path)
                    .put("unit", unit)
                env.pushCommand(
                    JSONObject()
                        .put("op", "audit_scene")
                        .put("ground_tol", 0.05)
                        .put("max_lights", 8L)
                        .put("auto_fix_floating", false)
                        .put("fix_flat_roughness", false)
                        .put("directive", "p10b:$payload")
                )
                return ""
            }
            if (op == "subdiv_crease") {
                val first = posArgs.getOrNull(0)
                val targetKw = kwArgs["target_or_levels"]
                val isTarget = first is FallbackNodeHandle || first is String || targetKw is FallbackNodeHandle || targetKw is String
                val reg = (kwArgs["region"] ?: posArgs.getOrNull(if (isTarget) 4 else 3))?.let { formatPythonValue(it) }.orEmpty()
                val lim = (kwArgs["limit_surface"] ?: posArgs.getOrNull(if (isTarget) 5 else 4))?.let { toBool(it) } ?: true
                if (isTarget) {
                    val tRaw = first ?: targetKw
                    val targetH = when (tRaw) {
                        is FallbackNodeHandle -> tRaw
                        else -> FallbackNodeHandle(formatPythonValue(tRaw ?: ""))
                    }
                    val lvl = ((kwArgs["levels"] ?: posArgs.getOrNull(1))?.let { toDouble(it, lineNo) } ?: 2.0).coerceIn(1.0, 3.0).toLong()
                    val crs = ((kwArgs["crease"] ?: posArgs.getOrNull(2))?.let { toDouble(it, lineNo) } ?: 0.75).coerceIn(0.0, 1.0)
                    val ang = ((kwArgs["angle_deg"] ?: posArgs.getOrNull(3))?.let { toDouble(it, lineNo) } ?: 35.0).coerceIn(5.0, 175.0)
                    return applyPipeOp(
                        targetH,
                        DpyPipeOp(
                            "subdiv_crease",
                            mapOf("levels" to lvl, "crease" to crs, "angle_deg" to ang, "region" to reg, "limit_surface" to lim)
                        ),
                        env,
                        lineNo
                    )
                }
                val p0 = posArgs.getOrNull(0)
                val p1 = posArgs.getOrNull(1)
                val p2 = posArgs.getOrNull(2)
                val lvlRaw = when {
                    kwArgs.containsKey("levels") -> kwArgs["levels"]
                    kwArgs.containsKey("target_or_levels") -> kwArgs["target_or_levels"]
                    else -> p0
                }
                val crsRaw = when {
                    kwArgs.containsKey("crease") -> kwArgs["crease"]
                    !kwArgs.containsKey("levels") && p1 != null -> p1
                    else -> null
                }
                val angRaw = when {
                    kwArgs.containsKey("angle_deg") -> kwArgs["angle_deg"]
                    !kwArgs.containsKey("crease") && !kwArgs.containsKey("levels") && p2 != null -> p2
                    else -> null
                }
                val lvl = (lvlRaw?.let { toDouble(it, lineNo) } ?: 2.0).coerceIn(1.0, 3.0).toLong()
                val crs = (crsRaw?.let { toDouble(it, lineNo) } ?: 0.75).coerceIn(0.0, 1.0)
                val ang = (angRaw?.let { toDouble(it, lineNo) } ?: 35.0).coerceIn(5.0, 175.0)
                return DpyPipeOp(
                    "subdiv_crease",
                    mapOf("levels" to lvl, "crease" to crs, "angle_deg" to ang, "region" to reg, "limit_surface" to lim)
                )
            }
            if (op == "array_linear") {
                val legacyKinds = setOf("cube", "sphere", "uv_sphere", "cylinder", "cone", "pyramid", "plane", "torus", "capsule", "circle")
                val first = posArgs.getOrNull(0)
                val isLegacy = listOf("kind", "prefix", "startX", "startY", "startZ", "stepX", "stepY", "stepZ", "rotStepY", "sx", "sy", "sz", "color").any { kwArgs.containsKey(it) } ||
                    (first is String && first.trim().lowercase() in legacyKinds)
                if (!isLegacy) {
                    val isTarget = first is FallbackNodeHandle || first is String
                    val offT = (kwArgs["offset"] ?: posArgs.getOrNull(if (isTarget) 2 else 1))?.let { parseVec3OrScalar(it, lineNo) } ?: Triple(1.0, 0.0, 0.0)
                    val rotT = (kwArgs["rot_step"] ?: posArgs.getOrNull(if (isTarget) 3 else 2))?.let { parseVec3OrScalar(it, lineNo) } ?: Triple(0.0, 0.0, 0.0)
                    val sclT = (kwArgs["scale_step"] ?: posArgs.getOrNull(if (isTarget) 4 else 3))?.let { parseVec3OrScalar(it, lineNo) } ?: Triple(1.0, 1.0, 1.0)
                    val merge = (kwArgs["merge"] ?: posArgs.getOrNull(if (isTarget) 5 else 4))?.let { toBool(it) } ?: true
                    val cnt = ((kwArgs["count"] ?: posArgs.getOrNull(if (isTarget) 1 else 0))?.let { toDouble(it, lineNo) } ?: 4.0).coerceIn(1.0, 200.0).toLong()
                    val pipeOp = DpyPipeOp(
                        "array_linear",
                        mapOf(
                            "count" to cnt,
                            "offset" to listOf(offT.first, offT.second, offT.third),
                            "rot_step" to listOf(rotT.first, rotT.second, rotT.third),
                            "scale_step" to listOf(sclT.first, sclT.second, sclT.third),
                            "merge" to merge
                        )
                    )
                    if (isTarget) {
                        val h = first as? FallbackNodeHandle ?: FallbackNodeHandle(formatPythonValue(first))
                        return applyPipeOp(h, pipeOp, env, lineNo)
                    }
                    return pipeOp
                }
            }
            if (op == "array_radial") {
                val legacyKinds = setOf("cube", "sphere", "uv_sphere", "cylinder", "cone", "pyramid", "plane", "torus", "capsule", "circle")
                val first = posArgs.getOrNull(0)
                val isLegacy = listOf("kind", "prefix", "centerX", "centerY", "centerZ", "sx", "sy", "sz", "color").any { kwArgs.containsKey(it) } ||
                    (first is String && first.trim().lowercase() in legacyKinds)
                if (!isLegacy) {
                    val isTarget = first is FallbackNodeHandle || first is String
                    val cnt = ((kwArgs["count"] ?: posArgs.getOrNull(if (isTarget) 1 else 0))?.let { toDouble(it, lineNo) } ?: 6.0).coerceIn(1.0, 200.0).toLong()
                    val rad = ((kwArgs["radius"] ?: posArgs.getOrNull(if (isTarget) 2 else 1))?.let { toDouble(it, lineNo) } ?: 0.5).coerceIn(0.0, 100.0)
                    val ax = ((kwArgs["axis"] ?: posArgs.getOrNull(if (isTarget) 3 else 2))?.let { formatPythonValue(it) } ?: "y").trim().lowercase()
                    val swp = ((kwArgs["sweep_deg"] ?: posArgs.getOrNull(if (isTarget) 4 else 3))?.let { toDouble(it, lineNo) } ?: 360.0).coerceIn(1.0, 360.0)
                    val align = (kwArgs["align_radial"] ?: posArgs.getOrNull(if (isTarget) 5 else 4))?.let { toBool(it) } ?: true
                    val merge = (kwArgs["merge"] ?: posArgs.getOrNull(if (isTarget) 6 else 5))?.let { toBool(it) } ?: true
                    val pipeOp = DpyPipeOp(
                        "array_radial",
                        mapOf("count" to cnt, "radius" to rad, "axis" to ax, "sweep_deg" to swp, "align_radial" to align, "merge" to merge)
                    )
                    if (isTarget) {
                        val h = first as? FallbackNodeHandle ?: FallbackNodeHandle(formatPythonValue(first))
                        return applyPipeOp(h, pipeOp, env, lineNo)
                    }
                    return pipeOp
                }
            }
            if (op == "array_grid") {
                val first = posArgs.getOrNull(0)
                val isTarget = first is FallbackNodeHandle || first is String
                val baseIdx = if (isTarget) 1 else 0
                val nx = ((kwArgs["nx"] ?: posArgs.getOrNull(baseIdx))?.let { toDouble(it, lineNo) } ?: 2.0).coerceIn(1.0, 20.0).toLong()
                val ny = ((kwArgs["ny"] ?: posArgs.getOrNull(baseIdx + 1))?.let { toDouble(it, lineNo) } ?: 1.0).coerceIn(1.0, 20.0).toLong()
                val nz = ((kwArgs["nz"] ?: posArgs.getOrNull(baseIdx + 2))?.let { toDouble(it, lineNo) } ?: 2.0).coerceIn(1.0, 20.0).toLong()
                val spcT = (kwArgs["spacing"] ?: posArgs.getOrNull(baseIdx + 3))?.let { parseVec3OrScalar(it, lineNo) } ?: Triple(1.0, 1.0, 1.0)
                val centered = (kwArgs["centered"] ?: posArgs.getOrNull(baseIdx + 4))?.let { toBool(it) } ?: true
                val merge = (kwArgs["merge"] ?: posArgs.getOrNull(baseIdx + 5))?.let { toBool(it) } ?: true
                val pipeOp = DpyPipeOp(
                    "array_grid",
                    mapOf("nx" to nx, "ny" to ny, "nz" to nz, "spacing" to listOf(spcT.first, spcT.second, spcT.third), "centered" to centered, "merge" to merge)
                )
                if (isTarget) {
                    val h = first as? FallbackNodeHandle ?: FallbackNodeHandle(formatPythonValue(first))
                    return applyPipeOp(h, pipeOp, env, lineNo)
                }
                return pipeOp
            }
            if (op == "scatter_surface") {
                val hostRaw = kwArgs["host"] ?: posArgs.getOrNull(0)
                val instRaw = kwArgs["instance"] ?: posArgs.getOrNull(1)
                val hn = if (hostRaw is FallbackNodeHandle) hostRaw.name else formatPythonValue(hostRaw ?: "")
                val instName = if (instRaw is FallbackNodeHandle) instRaw.name else formatPythonValue(instRaw ?: "")
                val count = ((kwArgs["count"] ?: posArgs.getOrNull(2))?.let { toDouble(it, lineNo) } ?: 24.0).coerceIn(1.0, 250.0).toInt()
                val minDist = ((kwArgs["min_dist"] ?: posArgs.getOrNull(3))?.let { toDouble(it, lineNo) } ?: 0.0).coerceIn(0.0, 100.0)
                val maxSlope = ((kwArgs["max_slope_deg"] ?: posArgs.getOrNull(4))?.let { toDouble(it, lineNo) } ?: 90.0).coerceIn(0.0, 180.0)
                val alignNormal = (kwArgs["align_normal"] ?: posArgs.getOrNull(5))?.let { toBool(it) } ?: true
                val srRaw = kwArgs["scale_range"] ?: posArgs.getOrNull(6)
                val srList = when (srRaw) {
                    is List<*> -> listOf(srRaw.getOrNull(0)?.let { toDouble(it, lineNo) } ?: 1.0, srRaw.getOrNull(1)?.let { toDouble(it, lineNo) } ?: 1.0)
                    null -> listOf(1.0, 1.0)
                    else -> { val v = toDouble(srRaw, lineNo); listOf(v, v) }
                }
                val seed = ((kwArgs["seed"] ?: posArgs.getOrNull(7))?.let { toDouble(it, lineNo) } ?: 42.0).toInt()
                val merge = (kwArgs["merge"] ?: posArgs.getOrNull(8))?.let { toBool(it) } ?: true
                val outName = ((kwArgs["name"] ?: posArgs.getOrNull(9))?.let { formatPythonValue(it) }).orEmpty().ifBlank { "${instName}_Scatter" }
                val payload = JSONObject()
                    .put("k", "scatter_surface")
                    .put("host", hn)
                    .put("instance", instName)
                    .put("count", count)
                    .put("min_dist", minDist)
                    .put("max_slope_deg", maxSlope)
                    .put("align_normal", alignNormal)
                    .put("scale_range", org.json.JSONArray(srList))
                    .put("seed", seed)
                    .put("merge", merge)
                    .put("name", outName)
                env.pushCommand(
                    JSONObject()
                        .put("op", "audit_scene")
                        .put("ground_tol", 0.05)
                        .put("max_lights", 8L)
                        .put("auto_fix_floating", false)
                        .put("fix_flat_roughness", false)
                        .put("directive", "p11a:$payload")
                )
                return FallbackNodeHandle(outName)
            }
            if (op == "bend" || op == "taper" || op == "twist") {
                val defaultAmt = when (op) { "bend" -> 45.0; "taper" -> 0.3; else -> 90.0 }
                val first = posArgs.getOrNull(0)
                val isTarget = first is FallbackNodeHandle || first is String
                val amt = ((kwArgs["amount"] ?: posArgs.getOrNull(if (isTarget) 1 else 0))?.let { toDouble(it, lineNo) } ?: defaultAmt)
                val ax = ((kwArgs["axis"] ?: posArgs.getOrNull(if (isTarget) 2 else 1))?.let { formatPythonValue(it) } ?: "y").trim().lowercase()
                val pipeOp = DpyPipeOp(op, mapOf("amount" to amt, "axis" to ax))
                if (isTarget) {
                    val h = first as? FallbackNodeHandle ?: FallbackNodeHandle(formatPythonValue(first))
                    return applyPipeOp(h, pipeOp, env, lineNo)
                }
                return pipeOp
            }
            if (op == "turntable") {
                val first = posArgs.getOrNull(0)
                val isTarget = first is FallbackNodeHandle || first is String
                val sec = ((kwArgs["seconds"] ?: posArgs.getOrNull(if (isTarget) 1 else 0))?.let { toDouble(it, lineNo) } ?: 4.0).coerceIn(0.5, 30.0)
                val turns = ((kwArgs["turns"] ?: posArgs.getOrNull(if (isTarget) 2 else 1))?.let { toDouble(it, lineNo) } ?: 1.0).coerceIn(-10.0, 10.0)
                val ax = ((kwArgs["axis"] ?: posArgs.getOrNull(if (isTarget) 3 else 2))?.let { formatPythonValue(it) } ?: "y").trim().lowercase()
                val ease = ((kwArgs["ease"] ?: posArgs.getOrNull(if (isTarget) 4 else 3))?.let { formatPythonValue(it) } ?: "linear").trim().lowercase()
                val fps = ((kwArgs["fps"] ?: posArgs.getOrNull(if (isTarget) 5 else 4))?.let { toDouble(it, lineNo) } ?: 30.0).coerceIn(12.0, 60.0).toLong()
                val sf = ((kwArgs["start_frame"] ?: posArgs.getOrNull(if (isTarget) 6 else 5))?.let { toDouble(it, lineNo) } ?: 0.0).coerceAtLeast(0.0).toLong()
                val pipeOp = DpyPipeOp(
                    "turntable",
                    mapOf("seconds" to sec, "turns" to turns, "axis" to ax, "ease" to ease, "fps" to fps, "start_frame" to sf)
                )
                if (isTarget) {
                    val h = first as? FallbackNodeHandle ?: FallbackNodeHandle(formatPythonValue(first))
                    return applyPipeOp(h, pipeOp, env, lineNo)
                }
                return pipeOp
            }
            if (op == "camera_orbit") {
                val tgtRaw = kwArgs["target"] ?: posArgs.getOrNull(0)
                val tgtName = when (tgtRaw) {
                    null -> ""
                    is FallbackNodeHandle -> tgtRaw.name
                    else -> formatPythonValue(tgtRaw)
                }
                val sec = ((kwArgs["seconds"] ?: posArgs.getOrNull(1))?.let { toDouble(it, lineNo) } ?: 5.0).coerceIn(0.5, 30.0)
                val swp = ((kwArgs["sweep_deg"] ?: posArgs.getOrNull(2))?.let { toDouble(it, lineNo) } ?: 360.0).coerceIn(-720.0, 720.0)
                val elv = ((kwArgs["elevation_deg"] ?: posArgs.getOrNull(3))?.let { toDouble(it, lineNo) } ?: 22.0).coerceIn(-15.0, 80.0)
                val lens = ((kwArgs["lens_mm"] ?: posArgs.getOrNull(4))?.let { toDouble(it, lineNo) } ?: 50.0).coerceIn(18.0, 135.0)
                val fill = ((kwArgs["fill"] ?: posArgs.getOrNull(5))?.let { toDouble(it, lineNo) } ?: 0.72).coerceIn(0.45, 0.90)
                val dolly = ((kwArgs["dolly_zoom"] ?: posArgs.getOrNull(6))?.let { toDouble(it, lineNo) } ?: 0.0).coerceIn(-0.5, 0.8)
                val fps = ((kwArgs["fps"] ?: posArgs.getOrNull(7))?.let { toDouble(it, lineNo) } ?: 30.0).coerceIn(12.0, 60.0).toInt()
                val sf = ((kwArgs["start_frame"] ?: posArgs.getOrNull(8))?.let { toDouble(it, lineNo) } ?: 0.0).coerceAtLeast(0.0).toInt()
                val payload = JSONObject()
                    .put("k", "camera_orbit")
                    .put("target", tgtName)
                    .put("seconds", sec)
                    .put("sweep_deg", swp)
                    .put("elevation_deg", elv)
                    .put("lens_mm", lens)
                    .put("fill", fill)
                    .put("dolly_zoom", dolly)
                    .put("fps", fps)
                    .put("start_frame", sf)
                env.pushCommand(
                    JSONObject()
                        .put("op", "audit_scene")
                        .put("ground_tol", 0.05)
                        .put("max_lights", 8L)
                        .put("auto_fix_floating", false)
                        .put("fix_flat_roughness", false)
                        .put("directive", "p11b:$payload")
                )
                return FallbackNodeHandle("Studio_Hero_Cam")
            }
            if (op == "spring_follow") {
                val ldRaw = kwArgs["leader"] ?: posArgs.getOrNull(0)
                val flRaw = kwArgs["follower"] ?: posArgs.getOrNull(1)
                val ldName = if (ldRaw is FallbackNodeHandle) ldRaw.name else formatPythonValue(ldRaw ?: "")
                val flName = if (flRaw is FallbackNodeHandle) flRaw.name else formatPythonValue(flRaw ?: "")
                val stiff = ((kwArgs["stiffness"] ?: posArgs.getOrNull(2))?.let { toDouble(it, lineNo) } ?: 18.0).coerceIn(1.0, 200.0)
                val damp = ((kwArgs["damping"] ?: posArgs.getOrNull(3))?.let { toDouble(it, lineNo) } ?: 4.5).coerceIn(0.2, 50.0)
                val sec = ((kwArgs["seconds"] ?: posArgs.getOrNull(4))?.let { toDouble(it, lineNo) } ?: 4.0).coerceIn(0.5, 30.0)
                val fps = ((kwArgs["fps"] ?: posArgs.getOrNull(5))?.let { toDouble(it, lineNo) } ?: 24.0).coerceIn(12.0, 60.0).toInt()
                val sf = ((kwArgs["start_frame"] ?: posArgs.getOrNull(6))?.let { toDouble(it, lineNo) } ?: 0.0).coerceAtLeast(0.0).toInt()
                val payload = JSONObject()
                    .put("k", "spring_follow")
                    .put("leader", ldName)
                    .put("follower", flName)
                    .put("stiffness", stiff)
                    .put("damping", damp)
                    .put("seconds", sec)
                    .put("fps", fps)
                    .put("start_frame", sf)
                env.pushCommand(
                    JSONObject()
                        .put("op", "audit_scene")
                        .put("ground_tol", 0.05)
                        .put("max_lights", 8L)
                        .put("auto_fix_floating", false)
                        .put("fix_flat_roughness", false)
                        .put("directive", "p11b:$payload")
                )
                return FallbackNodeHandle(flName)
            }
            if (op == "shot_list") {
                val shotsRaw = (kwArgs["shots"] ?: posArgs.getOrNull(0)) as? List<*>
                val fps = ((kwArgs["fps"] ?: posArgs.getOrNull(1))?.let { toDouble(it, lineNo) } ?: 24.0).coerceIn(12.0, 60.0).toInt()
                val sf = ((kwArgs["start_frame"] ?: posArgs.getOrNull(2))?.let { toDouble(it, lineNo) } ?: 0.0).coerceAtLeast(0.0).toInt()
                val clearExisting = (kwArgs["clear_existing"] ?: posArgs.getOrNull(3))?.let { toBool(it) } ?: true
                val shotsArr = org.json.JSONArray()
                shotsRaw?.forEach { entry ->
                    val map = entry as? Map<*, *> ?: return@forEach
                    val sObj = JSONObject()
                    map.forEach { (kAny, vAny) ->
                        val key = kAny?.toString() ?: return@forEach
                        when {
                            vAny == null -> {}
                            key == "target" -> sObj.put(key, if (vAny is FallbackNodeHandle) vAny.name else formatPythonValue(vAny))
                            key == "cam_start" || key == "cam_end" || key == "look_start" || key == "look_end" -> {
                                val t = parseVec3OrScalar(vAny, lineNo)
                                sObj.put(key, org.json.JSONArray(listOf(t.first, t.second, t.third)))
                            }
                            vAny is Boolean -> sObj.put(key, vAny)
                            vAny is Number -> sObj.put(key, vAny.toDouble())
                            else -> sObj.put(key, formatPythonValue(vAny))
                        }
                    }
                    shotsArr.put(sObj)
                }
                val payload = JSONObject()
                    .put("k", "shot_list")
                    .put("shots", shotsArr)
                    .put("fps", fps)
                    .put("start_frame", sf)
                    .put("clear_existing", clearExisting)
                env.pushCommand(
                    JSONObject()
                        .put("op", "audit_scene")
                        .put("ground_tol", 0.05)
                        .put("max_lights", 8L)
                        .put("auto_fix_floating", false)
                        .put("fix_flat_roughness", false)
                        .put("directive", "p12a:$payload")
                )
                return "SHOT_LIST_QUEUED"
            }
            if (op == "squash_stretch") {
                val objRaw = kwArgs["obj"] ?: posArgs.getOrNull(0)
                val sec = ((kwArgs["seconds"] ?: posArgs.getOrNull(1))?.let { toDouble(it, lineNo) } ?: 1.0).coerceIn(0.2, 20.0)
                val sq = ((kwArgs["squash"] ?: posArgs.getOrNull(2))?.let { toDouble(it, lineNo) } ?: 0.75).coerceIn(0.45, 0.98)
                val st = ((kwArgs["stretch"] ?: posArgs.getOrNull(3))?.let { toDouble(it, lineNo) } ?: 1.28).coerceIn(1.02, 1.85)
                val ant = ((kwArgs["anticipation"] ?: posArgs.getOrNull(4))?.let { toDouble(it, lineNo) } ?: 0.18).coerceIn(0.0, 0.35)
                val cyc = ((kwArgs["cycles"] ?: posArgs.getOrNull(5))?.let { toDouble(it, lineNo) } ?: 1.0).coerceIn(1.0, 10.0).toLong()
                val fps = ((kwArgs["fps"] ?: posArgs.getOrNull(6))?.let { toDouble(it, lineNo) } ?: 24.0).coerceIn(12.0, 60.0).toLong()
                val sf = ((kwArgs["start_frame"] ?: posArgs.getOrNull(7))?.let { toDouble(it, lineNo) } ?: 0.0).coerceAtLeast(0.0).toLong()
                val gl = (kwArgs["ground_lock"] ?: posArgs.getOrNull(8))?.let { toBool(it) } ?: true
                val pipeOp = DpyPipeOp(
                    "squash_stretch",
                    mapOf("seconds" to sec, "squash" to sq, "stretch" to st, "anticipation" to ant, "cycles" to cyc, "fps" to fps, "start_frame" to sf, "ground_lock" to gl)
                )
                if (objRaw != null) {
                    val h = objRaw as? FallbackNodeHandle ?: FallbackNodeHandle(formatPythonValue(objRaw))
                    return applyPipeOp(h, pipeOp, env, lineNo)
                }
                return pipeOp
            }
            if (op == "animate_arc") {
                val objRaw = kwArgs["obj"] ?: posArgs.getOrNull(0)
                val toList = (kwArgs["to"] ?: posArgs.getOrNull(1))?.let { parseVec3OrScalar(it, lineNo) }?.let { listOf(it.first, it.second, it.third) }
                val deltaList = (kwArgs["delta"] ?: posArgs.getOrNull(2))?.let { parseVec3OrScalar(it, lineNo) }?.let { listOf(it.first, it.second, it.third) }
                val sec = ((kwArgs["seconds"] ?: posArgs.getOrNull(3))?.let { toDouble(it, lineNo) } ?: 1.5).coerceIn(0.25, 20.0)
                val arcH = ((kwArgs["arc_height"] ?: posArgs.getOrNull(4))?.let { toDouble(it, lineNo) } ?: 1.2).coerceIn(-10.0, 25.0)
                val ant = ((kwArgs["anticipation"] ?: posArgs.getOrNull(5))?.let { toDouble(it, lineNo) } ?: 0.15).coerceIn(0.0, 0.35)
                val over = ((kwArgs["overshoot"] ?: posArgs.getOrNull(6))?.let { toDouble(it, lineNo) } ?: 0.12).coerceIn(0.0, 0.30)
                val bank = ((kwArgs["bank_deg"] ?: posArgs.getOrNull(7))?.let { toDouble(it, lineNo) } ?: 10.0).coerceIn(-45.0, 45.0)
                val autoSq = (kwArgs["auto_squash"] ?: posArgs.getOrNull(8))?.let { toBool(it) } ?: true
                val fps = ((kwArgs["fps"] ?: posArgs.getOrNull(9))?.let { toDouble(it, lineNo) } ?: 24.0).coerceIn(12.0, 60.0).toLong()
                val sf = ((kwArgs["start_frame"] ?: posArgs.getOrNull(10))?.let { toDouble(it, lineNo) } ?: 0.0).coerceAtLeast(0.0).toLong()
                val argsMap = mutableMapOf<String, Any?>(
                    "seconds" to sec, "arc_height" to arcH, "anticipation" to ant, "overshoot" to over,
                    "bank_deg" to bank, "auto_squash" to autoSq, "fps" to fps, "start_frame" to sf
                )
                if (toList != null) argsMap["to"] = toList
                if (deltaList != null) argsMap["delta"] = deltaList
                val pipeOp = DpyPipeOp("animate_arc", argsMap)
                if (objRaw != null) {
                    val h = objRaw as? FallbackNodeHandle ?: FallbackNodeHandle(formatPythonValue(objRaw))
                    return applyPipeOp(h, pipeOp, env, lineNo)
                }
                return pipeOp
            }
            if (op == "living_idle") {
                val objRaw = kwArgs["obj"] ?: posArgs.getOrNull(0)
                val sec = ((kwArgs["seconds"] ?: posArgs.getOrNull(1))?.let { toDouble(it, lineNo) } ?: 4.0).coerceIn(0.5, 30.0)
                val amp = ((kwArgs["breath_amp"] ?: posArgs.getOrNull(2))?.let { toDouble(it, lineNo) } ?: 0.025).coerceIn(0.002, 0.15)
                val sway = ((kwArgs["sway_deg"] ?: posArgs.getOrNull(3))?.let { toDouble(it, lineNo) } ?: 2.5).coerceIn(0.0, 20.0)
                val cyc = ((kwArgs["cycle_sec"] ?: posArgs.getOrNull(4))?.let { toDouble(it, lineNo) } ?: 2.6).coerceIn(0.6, 10.0)
                val seed = ((kwArgs["seed"] ?: posArgs.getOrNull(5))?.let { toDouble(it, lineNo) } ?: 1.0).toLong()
                val fps = ((kwArgs["fps"] ?: posArgs.getOrNull(6))?.let { toDouble(it, lineNo) } ?: 24.0).coerceIn(12.0, 60.0).toLong()
                val sf = ((kwArgs["start_frame"] ?: posArgs.getOrNull(7))?.let { toDouble(it, lineNo) } ?: 0.0).coerceAtLeast(0.0).toLong()
                val pipeOp = DpyPipeOp(
                    "living_idle",
                    mapOf("seconds" to sec, "breath_amp" to amp, "sway_deg" to sway, "cycle_sec" to cyc, "seed" to seed, "fps" to fps, "start_frame" to sf)
                )
                if (objRaw != null) {
                    val h = objRaw as? FallbackNodeHandle ?: FallbackNodeHandle(formatPythonValue(objRaw))
                    return applyPipeOp(h, pipeOp, env, lineNo)
                }
                return pipeOp
            }
            if (op == "join_parts" || op == "auto_rig_assembly") {
                fun parseNameList(raw: Any?): org.json.JSONArray? {
                    if (raw == null) return null
                    val arr = org.json.JSONArray()
                    when (raw) {
                        is FallbackNodeHandle -> if (raw.name.isNotBlank()) arr.put(raw.name)
                        is String -> if (raw.isNotBlank()) arr.put(raw)
                        is List<*> -> {
                            for (item in raw) {
                                when (item) {
                                    null -> Unit
                                    is FallbackNodeHandle -> if (item.name.isNotBlank()) arr.put(item.name)
                                    else -> {
                                        val s = formatPythonValue(item)
                                        if (s.isNotBlank()) arr.put(s)
                                    }
                                }
                            }
                        }
                        else -> {
                            val s = formatPythonValue(raw)
                            if (s.isNotBlank()) arr.put(s)
                        }
                    }
                    return if (arr.length() > 0) arr else null
                }
                val isRig = op == "auto_rig_assembly"
                val defaultName = if (isRig) "Rigged_Model" else "Joined_Mesh"
                val partsArr = parseNameList(kwArgs["parts"] ?: posArgs.getOrNull(0))
                val prefixRaw = (kwArgs["prefix"] ?: posArgs.getOrNull(1))?.let { formatPythonValue(it) }?.trim()?.ifEmpty { null }
                val nm = ((kwArgs["name"] ?: posArgs.getOrNull(2))?.let { formatPythonValue(it) }?.trim() ?: defaultName).ifEmpty { defaultName }
                val payload = JSONObject()
                    .put("k", op)
                    .put("name", nm)
                if (partsArr != null) payload.put("parts", partsArr)
                if (prefixRaw != null) payload.put("prefix", prefixRaw)
                if (isRig) {
                    val tpl = ((kwArgs["template"] ?: posArgs.getOrNull(3))?.let { formatPythonValue(it) }?.trim() ?: "HUMAN").ifEmpty { "HUMAN" }
                    val vr = ((kwArgs["voxel_res"] ?: posArgs.getOrNull(4))?.let { toDouble(it, lineNo) } ?: 40.0).coerceIn(16.0, 64.0).toLong()
                    val exclArr = parseNameList(kwArgs["exclude"] ?: posArgs.getOrNull(5))
                    val keep = (kwArgs["keep_originals"] ?: posArgs.getOrNull(6))?.let { toBool(it) } ?: false
                    val weld = ((kwArgs["weld_tol"] ?: posArgs.getOrNull(7))?.let { toDouble(it, lineNo) } ?: 0.0).coerceIn(0.0, 0.25)
                    val bakeAo = (kwArgs["bake_crevice_ao"] ?: posArgs.getOrNull(8))?.let { toBool(it) } ?: true
                    payload.put("template", tpl)
                        .put("voxel_res", vr)
                        .put("keep_originals", keep)
                        .put("weld_tol", weld)
                        .put("center_pivot_ground", true)
                        .put("bake_crevice_ao", bakeAo)
                    if (exclArr != null) payload.put("exclude", exclArr)
                } else {
                    val exclArr = parseNameList(kwArgs["exclude"] ?: posArgs.getOrNull(3))
                    val keep = (kwArgs["keep_originals"] ?: posArgs.getOrNull(4))?.let { toBool(it) } ?: false
                    val weld = ((kwArgs["weld_tol"] ?: posArgs.getOrNull(5))?.let { toDouble(it, lineNo) } ?: 0.0).coerceIn(0.0, 0.25)
                    val cpg = (kwArgs["center_pivot_ground"] ?: posArgs.getOrNull(6))?.let { toBool(it) } ?: true
                    val bakeAo = (kwArgs["bake_crevice_ao"] ?: posArgs.getOrNull(7))?.let { toBool(it) } ?: true
                    payload.put("keep_originals", keep)
                        .put("weld_tol", weld)
                        .put("center_pivot_ground", cpg)
                        .put("bake_crevice_ao", bakeAo)
                    if (exclArr != null) payload.put("exclude", exclArr)
                }
                env.pushCommand(
                    JSONObject()
                        .put("op", "audit_scene")
                        .put("ground_tol", 0.05)
                        .put("max_lights", 8L)
                        .put("auto_fix_floating", false)
                        .put("fix_flat_roughness", false)
                        .put("directive", "p12a:$payload")
                )
                return FallbackNodeHandle(nm)
            }
            if (op == "lint_scene") {
                val profileRaw = (kwArgs["profile"] ?: posArgs.getOrNull(0))?.let { formatPythonValue(it) } ?: "visual"
                val p = if (profileRaw.lowercase() == "strict") "strict" else "visual"
                val failOnErr = (kwArgs["fail_on_error"] ?: posArgs.getOrNull(1))?.let { toBool(it) } ?: false
                val f = if (failOnErr) "1" else "0"
                env.pushCommand(
                    JSONObject()
                        .put("op", "audit_scene")
                        .put("ground_tol", 0.05)
                        .put("max_lights", 8L)
                        .put("auto_fix_floating", false)
                        .put("fix_flat_roughness", false)
                        .put("directive", "lint:$p:$f")
                )
                return "{\"meshes\":0,\"tris\":0,\"lights\":0,\"light_overflow\":false,\"floating\":[],\"elevated\":[],\"overlaps\":[],\"z_fighting\":[],\"auto_fixed\":0,\"roughness_fixed\":0}"
            }
            if (op == "assert_grounded") {
                val nmRaw = kwArgs["name"] ?: posArgs.getOrNull(0)
                val nm = if (nmRaw is FallbackNodeHandle) nmRaw.name else nmRaw?.let { formatPythonValue(it) }.orEmpty()
                val tol = (kwArgs["tol"] ?: posArgs.getOrNull(1))?.let { toDouble(it, lineNo) } ?: 0.05
                val rb = (kwArgs["rollback_tag"] ?: posArgs.getOrNull(2))?.let { formatPythonValue(it) }?.ifBlank { "default" } ?: "default"
                env.pushCommand(
                    JSONObject()
                        .put("op", "audit_scene")
                        .put("ground_tol", tol)
                        .put("max_lights", 8L)
                        .put("auto_fix_floating", false)
                        .put("fix_flat_roughness", false)
                        .put("directive", "assert_grounded:$nm:$rb")
                )
                return "{\"meshes\":0,\"tris\":0,\"lights\":0,\"light_overflow\":false,\"floating\":[],\"elevated\":[],\"overlaps\":[],\"z_fighting\":[],\"auto_fixed\":0,\"roughness_fixed\":0}"
            }
            if (op == "assert_clearance") {
                val aRaw = kwArgs["a"] ?: posArgs.getOrNull(0)
                val bRaw = kwArgs["b"] ?: posArgs.getOrNull(1)
                val aName = if (aRaw is FallbackNodeHandle) aRaw.name else aRaw?.let { formatPythonValue(it) }.orEmpty()
                val bName = if (bRaw is FallbackNodeHandle) bRaw.name else bRaw?.let { formatPythonValue(it) }.orEmpty()
                val minGap = (kwArgs["min_gap"] ?: posArgs.getOrNull(2))?.let { toDouble(it, lineNo) } ?: 0.0
                val rb = (kwArgs["rollback_tag"] ?: posArgs.getOrNull(3))?.let { formatPythonValue(it) }?.ifBlank { "default" } ?: "default"
                env.pushCommand(
                    JSONObject()
                        .put("op", "audit_scene")
                        .put("ground_tol", minGap)
                        .put("max_lights", 8L)
                        .put("auto_fix_floating", false)
                        .put("fix_flat_roughness", false)
                        .put("directive", "assert_clearance:$aName|$bName|$rb")
                )
                return "{\"meshes\":0,\"tris\":0,\"lights\":0,\"light_overflow\":false,\"floating\":[],\"elevated\":[],\"overlaps\":[],\"z_fighting\":[],\"auto_fixed\":0,\"roughness_fixed\":0}"
            }
            if (op == "assert_connected") {
                val rb = (kwArgs["rollback_tag"] ?: posArgs.getOrNull(0))?.let { formatPythonValue(it) }?.ifBlank { "default" } ?: "default"
                env.pushCommand(
                    JSONObject()
                        .put("op", "audit_scene")
                        .put("ground_tol", 0.05)
                        .put("max_lights", 8L)
                        .put("auto_fix_floating", false)
                        .put("fix_flat_roughness", false)
                        .put("directive", "assert_connected:$rb")
                )
                return "{\"meshes\":0,\"tris\":0,\"lights\":0,\"light_overflow\":false,\"floating\":[],\"elevated\":[],\"overlaps\":[],\"z_fighting\":[],\"auto_fixed\":0,\"roughness_fixed\":0}"
            }
            return evalDpyCommand(op, posArgs, kwArgs, env, lineNo)
        }

        val dotIdx = fnName.indexOf('.')
        if (dotIdx > 0) {
            val varName = fnName.substring(0, dotIdx).trim()
            val method = fnName.substring(dotIdx + 1).trim()
            val handle = env.vars[varName] as? FallbackNodeHandle
            if (handle != null && method == "keyframe") {
                val frame = kwArgs["frame"]?.let { toLong(it, lineNo) }
                    ?: posArgs.firstOrNull()?.let { toLong(it, lineNo) }
                    ?: 0L
                env.pushCommand(
                    JSONObject()
                        .put("op", "keyframe_transform")
                        .put("name", handle.name)
                        .put("frame", frame)
                        .put("x", handle.loc.first)
                        .put("y", handle.loc.second)
                        .put("z", handle.loc.third)
                        .put("rx", handle.rot.first)
                        .put("ry", handle.rot.second)
                        .put("rz", handle.rot.third)
                        .put("sx", handle.scl.first)
                        .put("sy", handle.scl.second)
                        .put("sz", handle.scl.third)
                )
                return null
            }
        }

        throw ScriptAbortException("NameError at line $lineNo: unknown function '$fnName'")
    }

    private fun findTopLevelColon(stmt: String): Int {
        var depth = 0
        var inS = false
        var inD = false
        for (i in stmt.indices) {
            val c = stmt[i]
            if (c == '\'' && !inD) inS = !inS
            else if (c == '"' && !inS) inD = !inD
            else if (!inS && !inD) {
                when (c) {
                    '(', '[', '{' -> depth++
                    ')', ']', '}' -> depth--
                    ':' -> if (depth == 0) return i
                }
            }
        }
        return -1
    }

    private fun findLastTopLevelDot(s: String): Int {
        var depth = 0
        var inS = false
        var inD = false
        var lastDot = -1
        for (i in s.indices) {
            val c = s[i]
            if (c == '\\' && (inS || inD)) continue
            if (c == '\'' && !inD) inS = !inS
            else if (c == '"' && !inS) inD = !inD
            else if (!inS && !inD) {
                when (c) {
                    '(', '[', '{' -> depth++
                    ')', ']', '}' -> if (depth > 0) depth--
                    '.' -> if (depth == 0) lastDot = i
                }
            }
        }
        return lastDot
    }

    private fun hasTopLevelComma(s: String): Boolean {
        var depth = 0
        var inS = false
        var inD = false
        for (i in s.indices) {
            val c = s[i]
            if (c == '\\' && (inS || inD)) continue
            if (c == '\'' && !inD) inS = !inS
            else if (c == '"' && !inS) inD = !inD
            else if (!inS && !inD) {
                when (c) {
                    '(', '[', '{' -> depth++
                    ')', ']', '}' -> if (depth > 0) depth--
                    ',' -> if (depth == 0) return true
                }
            }
        }
        return false
    }

    private fun normalizeDpyKwargs(op: String, raw: Map<String, Any?>): Map<String, Any?> {
        if (raw.isEmpty()) return raw
        val out = LinkedHashMap<String, Any?>(raw)
        fun alias(src: String, dst: String) {
            if (out.containsKey(src)) {
                val v = out.remove(src)
                if (!out.containsKey(dst)) out[dst] = v
            }
        }
        when (op) {
            "add_part" -> {
                alias("metalness", "metallic")
                alias("position", "pos")
                alias("location", "pos")
                alias("rotation", "rot")
            }
            "add_loft_limb" -> {
                alias("metalness", "metallic")
                alias("position", "pos")
                alias("location", "pos")
                alias("rotation", "rot")
            }
            "add_loft_profile", "add_grid_surface" -> {
                alias("position", "pos")
                alias("location", "pos")
            }
            "set_material" -> {
                alias("metalness", "metallic")
            }
        }
        return out
    }

    private fun evalDpyCommand(
        op: String,
        pos: List<Any?>,
        kwRaw: Map<String, Any?>,
        env: FallbackEnv,
        lineNo: Int
    ): Any? {
        val kw = normalizeDpyKwargs(op, kwRaw)
        fun strArg(idx: Int, key: String, def: String): String {
            val v = kw[key] ?: pos.getOrNull(idx) ?: return def
            return formatPythonValue(v)
        }
        fun numArg(idx: Int, key: String, def: Double): Double {
            val v = kw[key] ?: pos.getOrNull(idx) ?: return def
            return toDouble(v, lineNo)
        }
        fun intArg(idx: Int, key: String, def: Long): Long {
            val v = kw[key] ?: pos.getOrNull(idx) ?: return def
            return toLong(v, lineNo)
        }
        fun boolArg(idx: Int, key: String, def: Boolean): Boolean {
            val v = kw[key] ?: pos.getOrNull(idx) ?: return def
            return toBool(v)
        }
        fun vec3Arg(idx: Int, key: String, defX: Double, defY: Double, defZ: Double): Triple<Double, Double, Double> {
            val v = kw[key] ?: pos.getOrNull(idx) ?: return Triple(defX, defY, defZ)
            return when (v) {
                is List<*> -> {
                    if (v.size >= 3) {
                        Triple(
                            toDouble(v[0], lineNo),
                            toDouble(v[1], lineNo),
                            toDouble(v[2], lineNo)
                        )
                    } else Triple(defX, defY, defZ)
                }
                is String -> {
                    val parts = v.split(',')
                    Triple(
                        parts.getOrNull(0)?.trim()?.toDoubleOrNull() ?: defX,
                        parts.getOrNull(1)?.trim()?.toDoubleOrNull() ?: defY,
                        parts.getOrNull(2)?.trim()?.toDoubleOrNull() ?: defZ
                    )
                }
                else -> Triple(defX, defY, defZ)
            }
        }
        fun batchSpecsArg(idx: Int, key: String): String {
            val v = kw[key] ?: pos.getOrNull(idx) ?: return ""
            return when (v) {
                is String -> v
                is List<*> -> v.take(64).mapNotNull { row ->
                    when (row) {
                        is String -> row.takeIf { it.isNotBlank() }
                        is List<*> -> row.take(8).joinToString(",") { cell ->
                            if (cell == null) "" else formatPythonValue(cell)
                        }
                        else -> null
                    }
                }.joinToString(";")
                else -> formatPythonValue(v)
            }
        }

        val cmd = JSONObject().put("op", op)
        var retVal: Any? = null

        when (op) {
            "add_primitive" -> {
                val name = strArg(1, "name", "")
                cmd.put("kind", strArg(0, "kind", "cube"))
                    .put("name", name)
                    .put("x", numArg(2, "x", 0.0))
                    .put("y", numArg(3, "y", 0.0))
                    .put("z", numArg(4, "z", 0.0))
                    .put("rx", numArg(5, "rx", 0.0))
                    .put("ry", numArg(6, "ry", 0.0))
                    .put("rz", numArg(7, "rz", 0.0))
                    .put("sx", numArg(8, "sx", 1.0))
                    .put("sy", numArg(9, "sy", 1.0))
                    .put("sz", numArg(10, "sz", 1.0))
                    .put("color", strArg(11, "color", "#38BDF8"))
                retVal = name
            }
            "add_camera" -> {
                val name = strArg(0, "name", "Script Cam")
                val makeActiveRaw = kw["make_active"] ?: kw["makeActive"] ?: pos.getOrNull(5)
                val makeActive = if (makeActiveRaw != null) toBool(makeActiveRaw) else true
                cmd.put("name", name)
                    .put("x", numArg(1, "x", 0.0))
                    .put("y", numArg(2, "y", 2.0))
                    .put("z", numArg(3, "z", 6.0))
                    .put("fov", numArg(4, "fov", 45.0))
                    .put("make_active", makeActive)
                retVal = name
            }
            "create_mesh" -> {
                val name = strArg(0, "name", "CustomMesh")
                val vertsAny = kw["vertices"] ?: pos.getOrNull(1)
                val facesAny = kw["faces"] ?: pos.getOrNull(2)
                val vertsList = vertsAny as? List<*>
                    ?: throw ScriptAbortException("ValueError at line $lineNo: create_mesh requires vertices list")
                val facesList = facesAny as? List<*>
                    ?: throw ScriptAbortException("ValueError at line $lineNo: create_mesh requires faces list")
                val vertsJson = JSONArray()
                for (v in vertsList) {
                    val triple = v as? List<*>
                        ?: throw ScriptAbortException("ValueError at line $lineNo: each vertex must be [x, y, z]")
                    if (triple.size < 3) throw ScriptAbortException("ValueError at line $lineNo: vertex needs 3 coords")
                    vertsJson.put(JSONArray().apply {
                        put(toDouble(triple[0], lineNo))
                        put(toDouble(triple[1], lineNo))
                        put(toDouble(triple[2], lineNo))
                    })
                }
                val facesJson = JSONArray()
                for (f in facesList) {
                    val poly = f as? List<*>
                        ?: throw ScriptAbortException("ValueError at line $lineNo: each face must be a list of indices")
                    if (poly.size < 3) throw ScriptAbortException("ValueError at line $lineNo: face needs >= 3 indices")
                    facesJson.put(JSONArray().apply {
                        for (idxVal in poly) put(toLong(idxVal, lineNo))
                    })
                }
                cmd.put("name", name)
                    .put("vertices", vertsJson)
                    .put("faces", facesJson)
                    .put("color", strArg(3, "color", "#38BDF8"))
                retVal = name
            }
            "add_terrain" -> {
                val name = strArg(0, "name", "Terrain")
                cmd.put("name", name)
                    .put("size", numArg(1, "size", 16.0))
                    .put("height", numArg(2, "height", 3.5))
                    .put("seed", intArg(3, "seed", 42L))
                    .put("resolution", intArg(4, "resolution", 24L))
                    .put("color", strArg(5, "color", "#4D7C52"))
                retVal = name
            }
            "array_linear" -> {
                cmd.put("kind", strArg(0, "kind", "cube"))
                    .put("prefix", strArg(1, "prefix", "Item"))
                    .put("count", intArg(2, "count", 5L))
                    .put("startX", numArg(3, "startX", 0.0))
                    .put("startY", numArg(4, "startY", 0.5))
                    .put("startZ", numArg(5, "startZ", 0.0))
                    .put("stepX", numArg(6, "stepX", 1.5))
                    .put("stepY", numArg(7, "stepY", 0.0))
                    .put("stepZ", numArg(8, "stepZ", 0.0))
                    .put("rotStepY", numArg(9, "rotStepY", 0.0))
                    .put("sx", numArg(10, "sx", 1.0))
                    .put("sy", numArg(11, "sy", 1.0))
                    .put("sz", numArg(12, "sz", 1.0))
                    .put("color", strArg(13, "color", "#38BDF8"))
            }
            "array_radial" -> {
                cmd.put("kind", strArg(0, "kind", "cylinder"))
                    .put("prefix", strArg(1, "prefix", "Pillar"))
                    .put("count", intArg(2, "count", 8L))
                    .put("radius", numArg(3, "radius", 5.0))
                    .put("centerX", numArg(4, "centerX", 0.0))
                    .put("centerY", numArg(5, "centerY", 0.0))
                    .put("centerZ", numArg(6, "centerZ", 0.0))
                    .put("sx", numArg(7, "sx", 0.5))
                    .put("sy", numArg(8, "sy", 2.5))
                    .put("sz", numArg(9, "sz", 0.5))
                    .put("color", strArg(10, "color", "#D4AF37"))
            }
            "scatter" -> {
                cmd.put("kind", strArg(0, "kind", "cone"))
                    .put("prefix", strArg(1, "prefix", "Prop"))
                    .put("count", intArg(2, "count", 20L))
                    .put("radius", numArg(3, "radius", 10.0))
                    .put("seed", intArg(4, "seed", 7L))
                    .put("minScale", numArg(5, "minScale", 0.7))
                    .put("maxScale", numArg(6, "maxScale", 1.6))
                    .put("color", strArg(7, "color", "#2E7D32"))
            }
            "move" -> {
                cmd.put("name", strArg(0, "name", ""))
                    .put("x", numArg(1, "x", 0.0))
                    .put("y", numArg(2, "y", 0.0))
                    .put("z", numArg(3, "z", 0.0))
            }
            "rotate" -> {
                cmd.put("name", strArg(0, "name", ""))
                    .put("rx", numArg(1, "rx", 0.0))
                    .put("ry", numArg(2, "ry", 0.0))
                    .put("rz", numArg(3, "rz", 0.0))
            }
            "scale" -> {
                val sx = numArg(1, "sx", 1.0)
                val syRaw = kw["sy"] ?: pos.getOrNull(2)
                val szRaw = kw["sz"] ?: pos.getOrNull(3)
                val sy = if (syRaw != null) toDouble(syRaw, lineNo) else sx
                val sz = if (szRaw != null) toDouble(szRaw, lineNo) else sx
                cmd.put("name", strArg(0, "name", ""))
                    .put("sx", sx)
                    .put("sy", sy)
                    .put("sz", sz)
            }
            "delete" -> {
                cmd.put("name", strArg(0, "name", ""))
            }
            "set_material" -> {
                val targetName = strArg(0, "name", "")
                val colHex = strArg(1, "color", "#38BDF8")
                cmd.put("name", targetName)
                    .put("color", colHex)
                    .put("metallic", numArg(2, "metallic", 0.1))
                    .put("roughness", numArg(3, "roughness", 0.45))
                val emRaw = kw["emissive"] ?: kw["emission"]
                if (emRaw != null) {
                    val emVal = toDouble(emRaw, lineNo)
                    if (emVal > 0.0) {
                        env.pushCommand(
                            JSONObject()
                                .put("op", "set_emission")
                                .put("name", targetName)
                                .put("strength", emVal)
                                .put("color_hex", colHex)
                        )
                    }
                }
            }
            "set_physics" -> {
                cmd.put("name", strArg(0, "name", ""))
                    .put("dynamic", boolArg(1, "dynamic", true))
                    .put("mass", numArg(2, "mass", 1.0))
                    .put("bounciness", numArg(3, "bounciness", 0.45))
            }
            "add_cloth" -> {
                val name = strArg(1, "name", "Cloth")
                cmd.put("preset", strArg(0, "preset", "flag"))
                    .put("name", name)
                    .put("x", numArg(2, "x", 0.0))
                    .put("y", numArg(3, "y", 2.5))
                    .put("z", numArg(4, "z", 0.0))
                    .put("wind", numArg(5, "wind", 4.0))
                retVal = name
            }
            "keyframe" -> {
                cmd.put("name", strArg(0, "name", ""))
                    .put("frame", intArg(1, "frame", 0L))
                    .put("x", numArg(2, "x", 0.0))
                    .put("y", numArg(3, "y", 0.0))
                    .put("z", numArg(4, "z", 0.0))
            }
            "animate_orbit" -> {
                cmd.put("name", strArg(0, "name", ""))
                    .put("centerX", numArg(1, "centerX", 0.0))
                    .put("centerY", numArg(2, "centerY", 1.5))
                    .put("centerZ", numArg(3, "centerZ", 0.0))
                    .put("radius", numArg(4, "radius", 6.0))
                    .put("startFrame", intArg(5, "startFrame", 0L))
                    .put("endFrame", intArg(6, "endFrame", 120L))
                    .put("loops", numArg(7, "loops", 1.0))
            }
            "camera_look_at" -> {
                val camNameVal = kw["camName"] ?: kw["cam"] ?: pos.getOrNull(0)
                val targetNameVal = kw["targetName"] ?: kw["target"] ?: pos.getOrNull(1)
                val heightOffsetVal = kw["height_offset"] ?: kw["heightOffset"] ?: pos.getOrNull(3)
                cmd.put("camName", if (camNameVal != null) formatPythonValue(camNameVal) else "")
                    .put("targetName", if (targetNameVal != null) formatPythonValue(targetNameVal) else "")
                    .put("follow", boolArg(2, "follow", false))
                    .put("height_offset", if (heightOffsetVal != null) toDouble(heightOffsetVal, lineNo) else 1.15)
            }
            "camera_shake" -> {
                cmd.put("camName", strArg(0, "camName", ""))
                    .put("preset", strArg(1, "preset", "handheld"))
                    .put("intensity", numArg(2, "intensity", 0.5))
            }
            "camera_cut" -> {
                cmd.put("frame", intArg(0, "frame", 0L))
                    .put("camName", strArg(1, "camName", ""))
                    .put("blendFrames", intArg(2, "blendFrames", 0L))
            }
            "mirror" -> {
                cmd.put("name", strArg(0, "name", ""))
                    .put("axis", strArg(1, "axis", "X"))
            }
            "subdivide" -> {
                cmd.put("name", strArg(0, "name", ""))
                    .put("iterations", intArg(1, "iterations", 1L))
                    .put("smooth", numArg(2, "smooth", 0.45))
            }
            "deform" -> {
                cmd.put("name", strArg(0, "name", ""))
                    .put("mode", strArg(1, "mode", "twist"))
                    .put("factor", numArg(2, "factor", 1.0))
                    .put("axis", strArg(3, "axis", "Y"))
            }
            "solidify" -> {
                cmd.put("name", strArg(0, "name", ""))
                    .put("thickness", numArg(1, "thickness", 0.12))
            }
            "decimate" -> {
                cmd.put("name", strArg(0, "name", ""))
                    .put("ratio", numArg(1, "ratio", 0.5))
            }
            "merge" -> {
                val namesAny = kw["names"] ?: pos.getOrNull(0)
                val namesList = namesAny as? List<*>
                    ?: throw ScriptAbortException("ValueError at line $lineNo: merge requires a list of node names")
                val namesJson = JSONArray()
                for (n in namesList) namesJson.put(formatPythonValue(n))
                val outName = strArg(1, "out_name", "MergedMesh")
                cmd.put("names", namesJson).put("out_name", outName)
                retVal = outName
            }
            "bevel" -> {
                cmd.put("name", strArg(0, "name", ""))
                    .put("amount", numArg(1, "amount", 0.08))
            }
            "displace" -> {
                cmd.put("name", strArg(0, "name", ""))
                    .put("strength", numArg(1, "strength", 0.15))
                    .put("freq", numArg(2, "freq", 2.5))
                    .put("seed", intArg(3, "seed", 42L))
            }
            "auto_uv" -> {
                cmd.put("name", strArg(0, "name", ""))
                    .put("mode", strArg(1, "mode", "box"))
            }
            "create_lathe" -> {
                val name = strArg(0, "name", "Lathe")
                val ptsAny = kw["points"] ?: pos.getOrNull(1)
                cmd.put("name", name)
                    .put("segments", intArg(2, "segments", 24L))
                    .put("color", strArg(3, "color", "#D97706"))
                when (ptsAny) {
                    null -> cmd.put("preset", "kalash")
                    is String -> cmd.put("preset", ptsAny)
                    is List<*> -> {
                        val ptsJson = JSONArray()
                        for (p in ptsAny) {
                            val pair = p as? List<*>
                                ?: throw ScriptAbortException("ValueError at line $lineNo: lathe point must be [r, y]")
                            if (pair.size < 2) throw ScriptAbortException("ValueError at line $lineNo: lathe point needs 2 values")
                            ptsJson.put(JSONArray().put(toDouble(pair[0], lineNo)).put(toDouble(pair[1], lineNo)))
                        }
                        cmd.put("points", ptsJson)
                    }
                    else -> throw ScriptAbortException("TypeError at line $lineNo: create_lathe points must be preset str or list")
                }
                retVal = name
            }
            "create_tube" -> {
                val name = strArg(0, "name", "Tube")
                val ptsAny = kw["points"] ?: pos.getOrNull(1)
                val ptsList = ptsAny as? List<*>
                    ?: throw ScriptAbortException("ValueError at line $lineNo: create_tube requires points list")
                val ptsJson = JSONArray()
                for (p in ptsList) {
                    val triple = p as? List<*>
                        ?: throw ScriptAbortException("ValueError at line $lineNo: tube point must be [x, y, z]")
                    if (triple.size < 3) throw ScriptAbortException("ValueError at line $lineNo: tube point needs 3 coords")
                    ptsJson.put(JSONArray().put(toDouble(triple[0], lineNo)).put(toDouble(triple[1], lineNo)).put(toDouble(triple[2], lineNo)))
                }
                cmd.put("name", name)
                    .put("points", ptsJson)
                    .put("radius", numArg(2, "radius", 0.12))
                    .put("color", strArg(3, "color", "#38BDF8"))
                    .put("radial_segments", intArg(4, "radial_segments", 12L))
                    .put("steps", intArg(5, "steps", 24L))
                retVal = name
            }
            "add_tree" -> {
                val name = strArg(0, "name", "Tree")
                cmd.put("name", name)
                    .put("style", strArg(1, "style", "mango"))
                    .put("x", numArg(2, "x", 0.0))
                    .put("y", numArg(3, "y", 0.0))
                    .put("z", numArg(4, "z", 0.0))
                    .put("seed", intArg(5, "seed", 7L))
                    .put("height", numArg(6, "height", 3.2))
                retVal = name
            }
            "add_cloud" -> {
                val name = strArg(0, "name", "Cloud")
                cmd.put("name", name)
                    .put("x", numArg(1, "x", 0.0))
                    .put("y", numArg(2, "y", 3.5))
                    .put("z", numArg(3, "z", 0.0))
                    .put("radius", numArg(4, "radius", 1.2))
                    .put("seed", intArg(5, "seed", 11L))
                retVal = name
            }
            "add_rock" -> {
                val name = strArg(0, "name", "Rock")
                cmd.put("name", name)
                    .put("x", numArg(1, "x", 0.0))
                    .put("y", numArg(2, "y", 0.0))
                    .put("z", numArg(3, "z", 0.0))
                    .put("radius", numArg(4, "radius", 1.0))
                    .put("seed", intArg(5, "seed", 11L))
                retVal = name
            }
            "emit_particles" -> {
                cmd.put("preset", strArg(0, "preset", "flower_petals"))
                    .put("count", intArg(1, "count", 24L))
                    .put("radius", numArg(2, "radius", 4.0))
                    .put("start_frame", intArg(3, "start_frame", 0L))
                    .put("end_frame", intArg(4, "end_frame", 90L))
                    .put("seed", intArg(5, "seed", 13L))
            }
            "animate_along_path" -> {
                val ptsAny = kw["points"] ?: pos.getOrNull(1)
                val ptsList = ptsAny as? List<*>
                    ?: throw ScriptAbortException("ValueError at line $lineNo: animate_along_path requires points list")
                val ptsJson = JSONArray()
                for (p in ptsList) {
                    val triple = p as? List<*>
                        ?: throw ScriptAbortException("ValueError at line $lineNo: path point must be [x, y, z]")
                    if (triple.size < 3) throw ScriptAbortException("ValueError at line $lineNo: path point needs 3 coords")
                    ptsJson.put(JSONArray().put(toDouble(triple[0], lineNo)).put(toDouble(triple[1], lineNo)).put(toDouble(triple[2], lineNo)))
                }
                cmd.put("name", strArg(0, "name", ""))
                    .put("points", ptsJson)
                    .put("start_frame", intArg(2, "start_frame", 0L))
                    .put("end_frame", intArg(3, "end_frame", 90L))
                    .put("auto_orient", boolArg(4, "auto_orient", true))
            }
            "clear_scene" -> {
                // No parameters
            }
            "set_timeline" -> {
                val totalRaw = kw["total_frames"] ?: kw["totalFrames"] ?: pos.getOrNull(0)
                cmd.put("total_frames", if (totalRaw != null) toLong(totalRaw, lineNo) else 180L)
                    .put("fps", intArg(1, "fps", 30L))
            }
            "set_sky" -> {
                cmd.put("preset", strArg(0, "preset", "VILLAGE_SUNSET"))
            }
            "set_green_screen" -> {
                cmd.put("enabled", boolArg(0, "enabled", true))
            }
            "add_light" -> {
                val name = strArg(1, "name", "Key_Light")
                cmd.put("kind", strArg(0, "kind", "POINT"))
                    .put("name", name)
                    .put("x", numArg(2, "x", 4.0))
                    .put("y", numArg(3, "y", 6.0))
                    .put("z", numArg(4, "z", 4.0))
                    .put("color", strArg(5, "color", "#FFF8E7"))
                    .put("intensity", numArg(6, "intensity", 1.6))
                retVal = name
            }
            "add_text3d" -> {
                val name = strArg(1, "name", "Title_3D")
                cmd.put("text", strArg(0, "text", "TITLE"))
                    .put("name", name)
                    .put("x", numArg(2, "x", 0.0))
                    .put("y", numArg(3, "y", 3.2))
                    .put("z", numArg(4, "z", 0.0))
                    .put("color", strArg(5, "color", "#F59E0B"))
                    .put("scale", numArg(6, "scale", 1.0))
                retVal = name
            }
            "add_character" -> {
                val name = strArg(0, "name", "Aarav")
                val rotYRaw = kw["rot_y"] ?: kw["rotY"] ?: pos.getOrNull(5)
                cmd.put("name", name)
                    .put("style", strArg(1, "style", "desi_hero"))
                    .put("x", numArg(2, "x", 0.0))
                    .put("y", numArg(3, "y", 0.0))
                    .put("z", numArg(4, "z", 0.0))
                    .put("rot_y", if (rotYRaw != null) toDouble(rotYRaw, lineNo) else 0.0)
                retVal = name
            }
            "apply_preset" -> {
                val presetRaw = kw["preset_id"] ?: kw["presetId"] ?: kw["preset"] ?: pos.getOrNull(1)
                val startRaw = kw["start_frame"] ?: kw["startFrame"] ?: pos.getOrNull(2)
                cmd.put("name", strArg(0, "name", ""))
                    .put("preset_id", if (presetRaw != null) formatPythonValue(presetRaw) else "fb_walk")
                    .put("start_frame", if (startRaw != null) toLong(startRaw, lineNo) else 0L)
                    .put("duration", intArg(3, "duration", 60L))
                    .put("loop", boolArg(4, "loop", true))
            }
            "pose_bone" -> {
                val nVal = kw["name"] ?: kw["node_name"] ?: pos.getOrNull(0)
                val bVal = kw["bone"] ?: kw["bone_name"] ?: pos.getOrNull(1)
                cmd.put("name", if (nVal != null) formatPythonValue(nVal) else "")
                    .put("bone", if (bVal != null) formatPythonValue(bVal) else "head")
                    .put("rx", numArg(2, "rx", 0.0))
                    .put("ry", numArg(3, "ry", 0.0))
                    .put("rz", numArg(4, "rz", 0.0))
                    .put("frame", intArg(5, "frame", 0L))
            }
            "set_expression" -> {
                val startRaw = kw["start_frame"] ?: kw["startFrame"] ?: pos.getOrNull(2)
                cmd.put("name", strArg(0, "name", ""))
                    .put("mood", strArg(1, "mood", "HAPPY"))
                    .put("start_frame", if (startRaw != null) toLong(startRaw, lineNo) else 0L)
                    .put("duration", intArg(3, "duration", 90L))
            }
            "set_speaker" -> {
                val raw = kw["name"] ?: pos.getOrNull(0)
                val target = if (raw == null) "ALL" else formatPythonValue(raw)
                cmd.put("name", target)
            }
            "set_camera_fov" -> {
                cmd.put("name", strArg(0, "name", ""))
                    .put("fov", numArg(1, "fov", 45.0))
                    .put("frame", intArg(2, "frame", -1L))
            }
            "camera_roll" -> {
                cmd.put("name", strArg(0, "name", ""))
                    .put("deg", numArg(1, "deg", 0.0))
            }
            "parent" -> {
                val childRaw = kw["child_name"] ?: kw["child"] ?: pos.getOrNull(0)
                val parentRaw = kw["parent_name"] ?: kw["parent"] ?: pos.getOrNull(1)
                val boneRaw = kw["bone_name"] ?: kw["bone"] ?: pos.getOrNull(2)
                cmd.put("child_name", if (childRaw != null) formatPythonValue(childRaw) else "")
                    .put("parent_name", if (parentRaw != null) formatPythonValue(parentRaw) else "")
                    .put("bone_name", if (boneRaw != null) formatPythonValue(boneRaw) else "")
            }
            "set_visibility" -> {
                cmd.put("name", strArg(0, "name", ""))
                    .put("visible", boolArg(1, "visible", true))
                    .put("frame", intArg(2, "frame", 0L))
            }
            "keyframe_transform" -> {
                cmd.put("name", strArg(0, "name", ""))
                    .put("frame", intArg(1, "frame", 0L))
                    .put("x", numArg(2, "x", 0.0))
                    .put("y", numArg(3, "y", 0.0))
                    .put("z", numArg(4, "z", 0.0))
                    .put("rx", numArg(5, "rx", 0.0))
                    .put("ry", numArg(6, "ry", 0.0))
                    .put("rz", numArg(7, "rz", 0.0))
                    .put("sx", numArg(8, "sx", 1.0))
                    .put("sy", numArg(9, "sy", 1.0))
                    .put("sz", numArg(10, "sz", 1.0))
            }
            "bake_physics" -> {
                val startRaw = kw["start_frame"] ?: kw["startFrame"] ?: pos.getOrNull(0)
                val endRaw = kw["end_frame"] ?: kw["endFrame"] ?: pos.getOrNull(1)
                cmd.put("start_frame", if (startRaw != null) toLong(startRaw, lineNo) else 0L)
                    .put("end_frame", if (endRaw != null) toLong(endRaw, lineNo) else 120L)
            }
            "bake_ragdoll" -> {
                val startRaw = kw["start_frame"] ?: kw["startFrame"] ?: pos.getOrNull(2)
                val endRaw = kw["end_frame"] ?: kw["endFrame"] ?: pos.getOrNull(3)
                cmd.put("name", strArg(0, "name", ""))
                    .put("impulse", numArg(1, "impulse", 3.5))
                    .put("start_frame", if (startRaw != null) toLong(startRaw, lineNo) else 0L)
                    .put("end_frame", if (endRaw != null) toLong(endRaw, lineNo) else 120L)
            }
            "wireframe" -> {
                cmd.put("name", strArg(0, "name", ""))
                    .put("thickness", numArg(1, "thickness", 0.04))
            }
            "voxel_remesh" -> {
                val vsRaw = kw["voxel_size"] ?: kw["voxelSize"] ?: pos.getOrNull(1)
                cmd.put("name", strArg(0, "name", ""))
                    .put("voxel_size", if (vsRaw != null) toDouble(vsRaw, lineNo) else 0.22)
            }
            "low_poly_facet" -> {
                cmd.put("name", strArg(0, "name", ""))
                    .put("jitter", numArg(1, "jitter", 0.0))
            }
            "cast_sphere" -> {
                cmd.put("name", strArg(0, "name", ""))
                    .put("factor", numArg(1, "factor", 0.8))
            }
            "inflate" -> {
                cmd.put("name", strArg(0, "name", ""))
                    .put("amount", numArg(1, "amount", 0.12))
            }
            "ground_snap" -> {
                cmd.put("name", strArg(0, "name", ""))
            }
            "explode_pieces" -> {
                cmd.put("name", strArg(0, "name", ""))
                    .put("pieces", intArg(1, "pieces", 8L))
                    .put("spread", numArg(2, "spread", 1.2))
            }
            "squash_stretch" -> {
                cmd.put("name", strArg(0, "name", ""))
                    .put("amount", numArg(1, "amount", 0.35))
                    .put("axis", strArg(2, "axis", "Y"))
            }
            "snap_to_terrain" -> {
                val objRaw = kw["name"] ?: kw["object_name"] ?: pos.getOrNull(0)
                val tRaw = kw["terrain_name"] ?: kw["terrainName"] ?: kw["terrain"] ?: pos.getOrNull(1)
                val alignRaw = kw["align_slope"] ?: kw["alignSlope"] ?: pos.getOrNull(2)
                cmd.put("name", if (objRaw != null) formatPythonValue(objRaw) else "")
                    .put("terrain_name", if (tRaw != null) formatPythonValue(tRaw) else "")
                    .put("align_slope", if (alignRaw != null) toBool(alignRaw) else false)
            }
            "auto_smooth" -> {
                val angRaw = kw["angle_deg"] ?: kw["angleDeg"] ?: kw["angle"] ?: pos.getOrNull(1)
                cmd.put("name", strArg(0, "name", ""))
                    .put("angle_deg", if (angRaw != null) toDouble(angRaw, lineNo) else 35.0)
            }
            "clean_mesh" -> {
                val mdRaw = kw["merge_dist"] ?: kw["mergeDist"] ?: pos.getOrNull(1)
                cmd.put("name", strArg(0, "name", ""))
                    .put("merge_dist", if (mdRaw != null) toDouble(mdRaw, lineNo) else 0.001)
            }
            "screw_helix" -> {
                cmd.put("name", strArg(0, "name", ""))
                    .put("turns", numArg(1, "turns", 2.0))
                    .put("height", numArg(2, "height", 2.5))
                    .put("steps", intArg(3, "steps", 24L))
            }
            "shear" -> {
                cmd.put("name", strArg(0, "name", ""))
                    .put("amount", numArg(1, "amount", 0.4))
                    .put("axis", strArg(2, "axis", "X"))
                    .put("along", strArg(3, "along", "Y"))
            }
            "flip_normals" -> {
                cmd.put("name", strArg(0, "name", ""))
            }
            "bulge" -> {
                cmd.put("name", strArg(0, "name", ""))
                    .put("strength", numArg(1, "strength", 0.35))
                    .put("axis", strArg(2, "axis", "Y"))
            }
            "paint_gradient" -> {
                val bRaw = kw["bottom_color"] ?: kw["bottomColor"] ?: pos.getOrNull(1)
                val tRaw = kw["top_color"] ?: kw["topColor"] ?: pos.getOrNull(2)
                cmd.put("name", strArg(0, "name", ""))
                    .put("bottom_color", if (bRaw != null) formatPythonValue(bRaw) else "#1E3A8A")
                    .put("top_color", if (tRaw != null) formatPythonValue(tRaw) else "#F59E0B")
                    .put("axis", strArg(3, "axis", "Y"))
            }
            "uv_transform" -> {
                val suRaw = kw["scale_u"] ?: kw["scaleU"] ?: pos.getOrNull(1)
                val svRaw = kw["scale_v"] ?: kw["scaleV"] ?: pos.getOrNull(2)
                val ouRaw = kw["offset_u"] ?: kw["offsetU"] ?: pos.getOrNull(3)
                val ovRaw = kw["offset_v"] ?: kw["offsetV"] ?: pos.getOrNull(4)
                val rotRaw = kw["rotate_deg"] ?: kw["rotateDeg"] ?: pos.getOrNull(5)
                cmd.put("name", strArg(0, "name", ""))
                    .put("scale_u", if (suRaw != null) toDouble(suRaw, lineNo) else 2.0)
                    .put("scale_v", if (svRaw != null) toDouble(svRaw, lineNo) else 2.0)
                    .put("offset_u", if (ouRaw != null) toDouble(ouRaw, lineNo) else 0.0)
                    .put("offset_v", if (ovRaw != null) toDouble(ovRaw, lineNo) else 0.0)
                    .put("rotate_deg", if (rotRaw != null) toDouble(rotRaw, lineNo) else 0.0)
            }
            "normalize_scale" -> {
                val tsRaw = kw["target_size"] ?: kw["targetSize"] ?: pos.getOrNull(1)
                cmd.put("name", strArg(0, "name", ""))
                    .put("target_size", if (tsRaw != null) toDouble(tsRaw, lineNo) else 2.0)
            }
            "add_stairs" -> {
                val name = strArg(0, "name", "Stairs")
                cmd.put("name", name).put("steps", intArg(1, "steps", 8L))
                    .put("width", numArg(2, "width", 2.0)).put("height", numArg(3, "height", 2.2))
                    .put("depth", numArg(4, "depth", 3.0))
                    .put("x", numArg(5, "x", 0.0)).put("y", numArg(6, "y", 0.0)).put("z", numArg(7, "z", 0.0))
                    .put("color", strArg(8, "color", "#CBD5E1"))
                retVal = name
            }
            "add_arch" -> {
                val name = strArg(0, "name", "Arch")
                cmd.put("name", name).put("width", numArg(1, "width", 3.0))
                    .put("height", numArg(2, "height", 3.4)).put("thickness", numArg(3, "thickness", 0.45))
                    .put("x", numArg(4, "x", 0.0)).put("y", numArg(5, "y", 0.0)).put("z", numArg(6, "z", 0.0))
                    .put("color", strArg(7, "color", "#D4B483"))
                retVal = name
            }
            "add_house" -> {
                val name = strArg(0, "name", "Village_House")
                val wColRaw = kw["wall_color"] ?: kw["wallColor"] ?: pos.getOrNull(7)
                val rColRaw = kw["roof_color"] ?: kw["roofColor"] ?: pos.getOrNull(8)
                cmd.put("name", name).put("width", numArg(1, "width", 3.6))
                    .put("depth", numArg(2, "depth", 3.2)).put("height", numArg(3, "height", 2.4))
                    .put("x", numArg(4, "x", 0.0)).put("y", numArg(5, "y", 0.0)).put("z", numArg(6, "z", 0.0))
                    .put("wall_color", if (wColRaw != null) formatPythonValue(wColRaw) else "#F5E6CA")
                    .put("roof_color", if (rColRaw != null) formatPythonValue(rColRaw) else "#B45309")
                retVal = name
            }
            "add_water" -> {
                val name = strArg(0, "name", "Pond")
                cmd.put("name", name).put("width", numArg(1, "width", 8.0)).put("depth", numArg(2, "depth", 8.0))
                    .put("x", numArg(3, "x", 0.0)).put("y", numArg(4, "y", 0.05)).put("z", numArg(5, "z", 0.0))
                    .put("color", strArg(6, "color", "#0EA5E9"))
                retVal = name
            }
            "add_fence" -> {
                val name = strArg(0, "name", "Fence")
                cmd.put("name", name).put("length", numArg(1, "length", 6.0))
                    .put("height", numArg(2, "height", 1.1)).put("posts", intArg(3, "posts", 6L))
                    .put("x", numArg(4, "x", 0.0)).put("y", numArg(5, "y", 0.0)).put("z", numArg(6, "z", 0.0))
                    .put("color", strArg(7, "color", "#8B5A2B"))
                retVal = name
            }
            "add_road" -> {
                val name = strArg(0, "name", "Village_Road")
                cmd.put("name", name).put("length", numArg(1, "length", 12.0)).put("width", numArg(2, "width", 3.2))
                    .put("x", numArg(3, "x", 0.0)).put("y", numArg(4, "y", 0.02)).put("z", numArg(5, "z", 0.0))
                    .put("color", strArg(6, "color", "#57534E"))
                retVal = name
            }
            "add_gear" -> {
                val name = strArg(0, "name", "Gear")
                cmd.put("name", name).put("teeth", intArg(1, "teeth", 12L))
                    .put("radius", numArg(2, "radius", 1.0)).put("thickness", numArg(3, "thickness", 0.25))
                    .put("x", numArg(4, "x", 0.0)).put("y", numArg(5, "y", 1.0)).put("z", numArg(6, "z", 0.0))
                    .put("color", strArg(7, "color", "#94A3B8"))
                retVal = name
            }
            "add_temple_tower" -> {
                val name = strArg(0, "name", "Mandir_Shikhara")
                cmd.put("name", name).put("height", numArg(1, "height", 6.5)).put("width", numArg(2, "width", 3.2))
                    .put("x", numArg(3, "x", 0.0)).put("y", numArg(4, "y", 0.0)).put("z", numArg(5, "z", 0.0))
                    .put("color", strArg(6, "color", "#E6A15C"))
                retVal = name
            }
            "add_well" -> {
                val name = strArg(0, "name", "Village_Well")
                cmd.put("name", name).put("radius", numArg(1, "radius", 1.2)).put("height", numArg(2, "height", 1.1))
                    .put("x", numArg(3, "x", 0.0)).put("y", numArg(4, "y", 0.0)).put("z", numArg(5, "z", 0.0))
                    .put("color", strArg(6, "color", "#9CA3AF"))
                retVal = name
            }
            "add_campfire" -> {
                val name = strArg(0, "name", "Campfire")
                cmd.put("name", name).put("radius", numArg(1, "radius", 0.8))
                    .put("x", numArg(2, "x", 0.0)).put("y", numArg(3, "y", 0.0)).put("z", numArg(4, "z", 0.0))
                retVal = name
            }
            "add_boat" -> {
                val name = strArg(0, "name", "Desi_Boat")
                cmd.put("name", name).put("length", numArg(1, "length", 3.8)).put("width", numArg(2, "width", 1.2))
                    .put("x", numArg(3, "x", 0.0)).put("y", numArg(4, "y", 0.0)).put("z", numArg(5, "z", 0.0))
                    .put("color", strArg(6, "color", "#92400E"))
                retVal = name
            }
            "add_grass_patch" -> {
                val name = strArg(0, "name", "Grass_Patch")
                cmd.put("name", name).put("radius", numArg(1, "radius", 2.5)).put("blades", intArg(2, "blades", 24L))
                    .put("x", numArg(3, "x", 0.0)).put("y", numArg(4, "y", 0.0)).put("z", numArg(5, "z", 0.0))
                    .put("color", strArg(6, "color", "#22C55E"))
                retVal = name
            }
            "add_lamp_post" -> {
                val name = strArg(0, "name", "Lamp_Post")
                val lightRaw = kw["add_light"] ?: kw["addLight"] ?: pos.getOrNull(5)
                cmd.put("name", name).put("height", numArg(1, "height", 4.2))
                    .put("x", numArg(2, "x", 0.0)).put("y", numArg(3, "y", 0.0)).put("z", numArg(4, "z", 0.0))
                    .put("add_light", if (lightRaw != null) toBool(lightRaw) else true)
                    .put("color", strArg(6, "color", "#334155"))
                retVal = name
            }
            "add_charpai" -> {
                val name = strArg(0, "name", "Charpai")
                cmd.put("name", name).put("length", numArg(1, "length", 1.9)).put("width", numArg(2, "width", 0.95))
                    .put("x", numArg(3, "x", 0.0)).put("y", numArg(4, "y", 0.0)).put("z", numArg(5, "z", 0.0))
                    .put("color", strArg(6, "color", "#A16207"))
                retVal = name
            }
            "add_signboard" -> {
                val name = strArg(0, "name", "Signboard")
                cmd.put("name", name).put("width", numArg(1, "width", 1.6)).put("height", numArg(2, "height", 1.8))
                    .put("x", numArg(3, "x", 0.0)).put("y", numArg(4, "y", 0.0)).put("z", numArg(5, "z", 0.0))
                    .put("color", strArg(6, "color", "#B45309"))
                retVal = name
            }
            "add_handpump" -> {
                val name = strArg(0, "name", "Handpump")
                cmd.put("name", name).put("height", numArg(1, "height", 1.35))
                    .put("x", numArg(2, "x", 0.0)).put("y", numArg(3, "y", 0.0)).put("z", numArg(4, "z", 0.0))
                    .put("color", strArg(5, "color", "#1D4ED8"))
                retVal = name
            }
            "add_haystack" -> {
                val name = strArg(0, "name", "Haystack")
                cmd.put("name", name).put("radius", numArg(1, "radius", 1.4)).put("height", numArg(2, "height", 1.8))
                    .put("x", numArg(3, "x", 0.0)).put("y", numArg(4, "y", 0.0)).put("z", numArg(5, "z", 0.0))
                    .put("color", strArg(6, "color", "#EAB308"))
                retVal = name
            }
            "add_tea_stall" -> {
                val name = strArg(0, "name", "Chai_Stall")
                cmd.put("name", name).put("width", numArg(1, "width", 2.8))
                    .put("depth", numArg(2, "depth", 1.8)).put("height", numArg(3, "height", 2.5))
                    .put("x", numArg(4, "x", 0.0)).put("y", numArg(5, "y", 0.0)).put("z", numArg(6, "z", 0.0))
                    .put("color", strArg(7, "color", "#D97706"))
                retVal = name
            }
            "add_temple_bell" -> {
                val name = strArg(0, "name", "Temple_Bell")
                cmd.put("name", name).put("scale", numArg(1, "scale", 1.0))
                    .put("x", numArg(2, "x", 0.0)).put("y", numArg(3, "y", 2.6)).put("z", numArg(4, "z", 0.0))
                    .put("color", strArg(5, "color", "#F59E0B"))
                retVal = name
            }
            "add_chulha" -> {
                val name = strArg(0, "name", "Mitti_Chulha")
                cmd.put("name", name).put("scale", numArg(1, "scale", 1.0))
                    .put("x", numArg(2, "x", 0.0)).put("y", numArg(3, "y", 0.0)).put("z", numArg(4, "z", 0.0))
                    .put("color", strArg(5, "color", "#A8A29E"))
                retVal = name
            }
            "add_school_desk" -> {
                val name = strArg(0, "name", "School_Desk")
                cmd.put("name", name).put("width", numArg(1, "width", 1.4))
                    .put("x", numArg(2, "x", 0.0)).put("y", numArg(3, "y", 0.0)).put("z", numArg(4, "z", 0.0))
                    .put("color", strArg(5, "color", "#92400E"))
                retVal = name
            }
            "add_bullock_cart", "add_auto_rickshaw", "add_tractor", "add_bicycle", "add_jeep",
            "add_cow", "add_dog", "add_bird", "add_elephant", "add_throne" -> {
                val defaultY = if (op == "add_bird") 2.5 else 0.0
                val name = strArg(0, "name", op.removePrefix("add_"))
                cmd.put("name", name)
                    .put("x", numArg(1, "x", 0.0)).put("y", numArg(2, "y", defaultY)).put("z", numArg(3, "z", 0.0))
                    .put("scale", numArg(4, "scale", 1.0))
                    .put("color", strArg(5, "color", ""))
                retVal = name
            }
            "add_weapon" -> {
                val name = strArg(0, "name", "Divine_Weapon")
                cmd.put("name", name).put("kind", strArg(1, "kind", "SWORD"))
                    .put("x", numArg(2, "x", 0.0)).put("y", numArg(3, "y", 1.0)).put("z", numArg(4, "z", 0.0))
                    .put("scale", numArg(5, "scale", 1.0)).put("color", strArg(6, "color", "#F59E0B"))
                retVal = name
            }
            "add_emotion_icon" -> {
                val name = strArg(0, "name", "Emotion_Icon")
                cmd.put("name", name).put("kind", strArg(1, "kind", "HEART"))
                    .put("x", numArg(2, "x", 0.0)).put("y", numArg(3, "y", 2.4)).put("z", numArg(4, "z", 0.0))
                    .put("scale", numArg(5, "scale", 0.6)).put("color", strArg(6, "color", "#EF4444"))
                retVal = name
            }
            "add_magic_aura" -> {
                val name = strArg(0, "name", "Divine_Halo")
                cmd.put("name", name).put("radius", numArg(1, "radius", 1.2))
                    .put("x", numArg(2, "x", 0.0)).put("y", numArg(3, "y", 1.5)).put("z", numArg(4, "z", 0.0))
                    .put("color", strArg(5, "color", "#FACC15")).put("rotate", boolArg(6, "rotate", true))
                retVal = name
            }
            "add_lightning" -> {
                val name = strArg(0, "name", "Lightning_Bolt")
                cmd.put("name", name).put("height", numArg(1, "height", 5.0))
                    .put("x", numArg(2, "x", 0.0)).put("y", numArg(3, "y", 0.0)).put("z", numArg(4, "z", 0.0))
                    .put("seed", intArg(5, "seed", 7L)).put("color", strArg(6, "color", "#38BDF8"))
                retVal = name
            }
            "add_dust_puff" -> {
                val name = strArg(0, "name", "Dust_Puff")
                cmd.put("name", name).put("radius", numArg(1, "radius", 1.0))
                    .put("x", numArg(2, "x", 0.0)).put("y", numArg(3, "y", 0.4)).put("z", numArg(4, "z", 0.0))
                    .put("seed", intArg(5, "seed", 5L)).put("color", strArg(6, "color", "#D6D3D1"))
                retVal = name
            }
            "add_waterfall" -> {
                val name = strArg(0, "name", "Waterfall")
                cmd.put("name", name).put("width", numArg(1, "width", 2.2)).put("height", numArg(2, "height", 4.5))
                    .put("x", numArg(3, "x", 0.0)).put("y", numArg(4, "y", 0.0)).put("z", numArg(5, "z", 0.0))
                    .put("color", strArg(6, "color", "#38BDF8"))
                retVal = name
            }
            "begin_layer" -> {
                val name = strArg(0, "name", "Default")
                cmd.put("name", name)
                retVal = name
            }
            "set_layer_visible" -> {
                cmd.put("name", strArg(0, "name", "Default"))
                    .put("visible", boolArg(1, "visible", true))
            }
            "clear_layer" -> {
                cmd.put("name", strArg(0, "name", "Default"))
            }
            "duplicate_linked" -> {
                val sourceName = strArg(0, "source_name", "")
                val newName = strArg(1, "new_name", "")
                cmd.put("source_name", sourceName)
                    .put("new_name", newName)
                    .put("x", numArg(2, "x", 0.0))
                    .put("y", numArg(3, "y", 0.0))
                    .put("z", numArg(4, "z", 0.0))
                retVal = newName.ifEmpty { sourceName }
            }
            "set_cast_shadow" -> {
                cmd.put("name", strArg(0, "name", ""))
                    .put("enabled", boolArg(1, "enabled", true))
            }
            "set_emission" -> {
                val colorHex = kw["color_hex"]?.let { formatPythonValue(it) }
                    ?: kw["color"]?.let { formatPythonValue(it) }
                    ?: strArg(2, "color_hex", "#FFFFFF")
                cmd.put("name", strArg(0, "name", ""))
                    .put("strength", numArg(1, "strength", 1.0))
                    .put("color_hex", colorHex)
            }
            "set_wetness" -> {
                cmd.put("name", strArg(0, "name", ""))
                    .put("wetness", numArg(1, "wetness", 0.5))
            }
            "set_pivot" -> {
                cmd.put("name", strArg(0, "name", ""))
                    .put("mode", strArg(1, "mode", "BOTTOM_CENTER"))
                    .put("x", numArg(2, "x", 0.0))
                    .put("y", numArg(3, "y", 0.0))
                    .put("z", numArg(4, "z", 0.0))
            }
            "set_sun_angles" -> {
                val az = kw["azimuth_deg"] ?: kw["azimuth"] ?: pos.getOrNull(0)
                val el = kw["elevation_deg"] ?: kw["elevation"] ?: pos.getOrNull(1)
                cmd.put("azimuth_deg", if (az != null) toDouble(az, lineNo) else 35.0)
                    .put("elevation_deg", if (el != null) toDouble(el, lineNo) else 42.0)
            }
            "set_sky_panorama" -> {
                val pathVal = kw["image_path"] ?: kw["path"] ?: pos.getOrNull(0)
                val rotVal = kw["rotation_deg"] ?: kw["rotation"] ?: pos.getOrNull(1)
                cmd.put("image_path", if (pathVal != null) formatPythonValue(pathVal) else "")
                    .put("rotation_deg", if (rotVal != null) toDouble(rotVal, lineNo) else 0.0)
                    .put("exposure", numArg(2, "exposure", 1.0))
            }
            "add_backdrop_plane" -> {
                val name = strArg(0, "name", "Backdrop")
                val pathVal = kw["image_path"] ?: kw["path"] ?: pos.getOrNull(1)
                cmd.put("name", name)
                    .put("image_path", if (pathVal != null) formatPythonValue(pathVal) else "")
                    .put("width", numArg(2, "width", 16.0))
                    .put("height", numArg(3, "height", 9.0))
                    .put("emission", numArg(4, "emission", 1.0))
                retVal = name
            }
            "set_height_fog" -> {
                val colorHex = kw["color_hex"]?.let { formatPythonValue(it) }
                    ?: kw["color"]?.let { formatPythonValue(it) }
                    ?: strArg(2, "color_hex", "#B8C9DC")
                cmd.put("density", numArg(0, "density", 0.25))
                    .put("height", numArg(1, "height", 4.0))
                    .put("color_hex", colorHex)
            }
            "set_bloom" -> {
                cmd.put("intensity", numArg(0, "intensity", 0.35))
            }
            "set_light_mask" -> {
                val lightName = kw["light_name"] ?: kw["name"] ?: pos.getOrNull(0)
                val maskMode = kw["mask_mode"] ?: kw["mode"] ?: pos.getOrNull(1)
                cmd.put("light_name", if (lightName != null) formatPythonValue(lightName) else "")
                    .put("mask_mode", if (maskMode != null) formatPythonValue(maskMode) else "ALL")
            }
            "set_aspect_ratio" -> {
                cmd.put("preset", strArg(0, "preset", "16:9"))
            }
            // Phase 2: Parametric Landscapes, 3D Clouds, God Rays, Ambient Particles & Pro Motion (9)
            "add_landscape" -> {
                val name = strArg(0, "name", "Mountain")
                val seaVal = kw["sea_level"] ?: kw["seaLevel"] ?: pos.getOrNull(6)
                cmd.put("name", name)
                    .put("preset", strArg(1, "preset", "ALPINE"))
                    .put("noise", strArg(2, "noise", "RIDGED"))
                    .put("size", numArg(3, "size", 24.0))
                    .put("height", numArg(4, "height", 6.0))
                    .put("seed", intArg(5, "seed", 42L))
                    .put("sea_level", if (seaVal != null) toDouble(seaVal, lineNo) else 0.0)
                    .put("erosion", numArg(7, "erosion", 0.35))
                retVal = name
            }
            "paint_terrain_biomes" -> {
                val snowVal = kw["snow_line"] ?: kw["snowLine"] ?: pos.getOrNull(1)
                val cliffVal = kw["cliff_slope"] ?: kw["cliffSlope"] ?: pos.getOrNull(2)
                val seaVal = kw["sea_level"] ?: kw["seaLevel"] ?: pos.getOrNull(3)
                cmd.put("name", strArg(0, "name", ""))
                    .put("snow_line", if (snowVal != null) toDouble(snowVal, lineNo) else 0.72)
                    .put("cliff_slope", if (cliffVal != null) toDouble(cliffVal, lineNo) else 0.68)
                    .put("sea_level", if (seaVal != null) toDouble(seaVal, lineNo) else 0.05)
            }
            "add_cloud_cluster" -> {
                val name = strArg(0, "name", "Cloud_Cluster")
                cmd.put("name", name)
                    .put("puffs", intArg(1, "puffs", 10L))
                    .put("scale", numArg(2, "scale", 4.0))
                    .put("roughness", numArg(3, "roughness", 0.45))
                    .put("storminess", numArg(4, "storminess", 0.4))
                    .put("seed", intArg(5, "seed", 7L))
                retVal = name
            }
            "add_light_beam" -> {
                val name = strArg(0, "name", "Light_Beam")
                val colorHex = kw["color_hex"]?.let { formatPythonValue(it) }
                    ?: kw["color"]?.let { formatPythonValue(it) }
                    ?: strArg(3, "color_hex", "#FFE8B0")
                cmd.put("name", name)
                    .put("length", numArg(1, "length", 12.0))
                    .put("radius", numArg(2, "radius", 2.5))
                    .put("color_hex", colorHex)
                    .put("intensity", numArg(4, "intensity", 0.55))
                    .put("softness", numArg(5, "softness", 1.6))
                retVal = name
            }
            "add_particles" -> {
                val name = strArg(0, "name", "Particles")
                cmd.put("name", name)
                    .put("preset", strArg(1, "preset", "DUST"))
                    .put("count", intArg(2, "count", 80L))
                    .put("area", numArg(3, "area", 12.0))
                    .put("speed", numArg(4, "speed", 1.0))
                    .put("seed", intArg(5, "seed", 11L))
                retVal = name
            }
            "set_keyframe_easing" -> {
                cmd.put("name", strArg(0, "name", ""))
                    .put("frame", intArg(1, "frame", 0L))
                    .put("easing", strArg(2, "easing", "EASE_IN_OUT"))
            }
            "animate_sway" -> {
                val ampVal = kw["amplitude_deg"] ?: kw["amplitude"] ?: pos.getOrNull(2)
                cmd.put("name", strArg(0, "name", ""))
                    .put("axis", strArg(1, "axis", "Z"))
                    .put("amplitude_deg", if (ampVal != null) toDouble(ampVal, lineNo) else 6.0)
                    .put("speed", numArg(3, "speed", 1.5))
                    .put("phase", numArg(4, "phase", 0.0))
            }
            "animate_spin" -> {
                val dpsVal = kw["deg_per_sec"] ?: kw["speed"] ?: pos.getOrNull(2)
                cmd.put("name", strArg(0, "name", ""))
                    .put("axis", strArg(1, "axis", "Y"))
                    .put("deg_per_sec", if (dpsVal != null) toDouble(dpsVal, lineNo) else 45.0)
            }
            "animate_flicker" -> {
                val lightVal = kw["light_name"] ?: kw["name"] ?: pos.getOrNull(0)
                val minVal = kw["min_intensity"] ?: kw["min"] ?: pos.getOrNull(1)
                val maxVal = kw["max_intensity"] ?: kw["max"] ?: pos.getOrNull(2)
                cmd.put("light_name", if (lightVal != null) formatPythonValue(lightVal) else "")
                    .put("min_intensity", if (minVal != null) toDouble(minVal, lineNo) else 0.6)
                    .put("max_intensity", if (maxVal != null) toDouble(maxVal, lineNo) else 1.2)
                    .put("speed", numArg(3, "speed", 6.0))
                    .put("seed", intArg(4, "seed", 3L))
            }
            // Phase 3: Heightmap Terrain, Valley Carve, PCG Biome Scatter, Dynamic Weather, Cull Distance & Terrain-Follow (6 new)
            "import_heightmap_terrain" -> {
                val name = strArg(0, "name", "Heightmap_Terrain")
                val pathVal = kw["image_path"] ?: kw["path"] ?: pos.getOrNull(1)
                cmd.put("name", name)
                    .put("image_path", if (pathVal != null) formatPythonValue(pathVal) else "")
                    .put("size", numArg(2, "size", 30.0))
                    .put("height", numArg(3, "height", 8.0))
                retVal = name
            }
            "carve_terrain_path" -> {
                val tVal = kw["terrain_name"] ?: kw["name"] ?: pos.getOrNull(0)
                val vsVal = kw["valley_smooth"] ?: kw["valleySmooth"] ?: pos.getOrNull(3)
                cmd.put("terrain_name", if (tVal != null) formatPythonValue(tVal) else "")
                    .put("width", numArg(1, "width", 3.0))
                    .put("depth", numArg(2, "depth", 1.2))
                    .put("valley_smooth", if (vsVal != null) toDouble(vsVal, lineNo) else 0.45)
                    .put("seed", intArg(4, "seed", 7L))
            }
            "scatter_on_terrain" -> {
                val tVal = kw["terrain_name"] ?: kw["terrain"] ?: pos.getOrNull(0)
                val sVal = kw["source_name"] ?: kw["source"] ?: pos.getOrNull(1)
                val minH = kw["min_height"] ?: kw["minHeight"] ?: pos.getOrNull(3)
                val maxH = kw["max_height"] ?: kw["maxHeight"] ?: pos.getOrNull(4)
                val maxSlope = kw["max_slope_deg"] ?: kw["maxSlopeDeg"] ?: pos.getOrNull(5)
                val minS = kw["min_scale"] ?: kw["minScale"] ?: pos.getOrNull(6)
                val maxS = kw["max_scale"] ?: kw["maxScale"] ?: pos.getOrNull(7)
                val layerVal = kw["layer_name"] ?: kw["layer"]
                cmd.put("terrain_name", if (tVal != null) formatPythonValue(tVal) else "")
                    .put("source_name", if (sVal != null) formatPythonValue(sVal) else "")
                    .put("count", intArg(2, "count", 60L))
                    .put("min_height", if (minH != null) toDouble(minH, lineNo) else 0.05)
                    .put("max_height", if (maxH != null) toDouble(maxH, lineNo) else 0.65)
                    .put("max_slope_deg", if (maxSlope != null) toDouble(maxSlope, lineNo) else 28.0)
                    .put("min_scale", if (minS != null) toDouble(minS, lineNo) else 0.8)
                    .put("max_scale", if (maxS != null) toDouble(maxS, lineNo) else 1.35)
                    .put("seed", intArg(8, "seed", 42L))
                    .put("layer_name", if (layerVal != null) formatPythonValue(layerVal) else "Scatter")
            }
            "set_weather_preset" -> {
                cmd.put("preset", strArg(0, "preset", "SNOWY_ALPS"))
                    .put("intensity", numArg(1, "intensity", 0.8))
            }
            "set_cull_distance" -> {
                val layerVal = kw["layer_name"] ?: kw["name"] ?: pos.getOrNull(0)
                val distVal = kw["max_distance"] ?: kw["distance"] ?: pos.getOrNull(1)
                cmd.put("layer_name", if (layerVal != null) formatPythonValue(layerVal) else "Scatter")
                    .put("max_distance", if (distVal != null) toDouble(distVal, lineNo) else 45.0)
            }
            "animate_terrain_follow" -> {
                val objVal = kw["object_name"] ?: kw["name"] ?: pos.getOrNull(0)
                val tVal = kw["terrain_name"] ?: kw["terrain"] ?: pos.getOrNull(1)
                val sx = kw["start_x"] ?: pos.getOrNull(2)
                val sz = kw["start_z"] ?: pos.getOrNull(3)
                val ex = kw["end_x"] ?: pos.getOrNull(4)
                val ez = kw["end_z"] ?: pos.getOrNull(5)
                val sf = kw["start_frame"] ?: pos.getOrNull(6)
                val ef = kw["end_frame"] ?: pos.getOrNull(7)
                val al = kw["align_slope"] ?: pos.getOrNull(8)
                cmd.put("object_name", if (objVal != null) formatPythonValue(objVal) else "")
                    .put("terrain_name", if (tVal != null) formatPythonValue(tVal) else "")
                    .put("start_x", if (sx != null) toDouble(sx, lineNo) else -8.0)
                    .put("start_z", if (sz != null) toDouble(sz, lineNo) else -8.0)
                    .put("end_x", if (ex != null) toDouble(ex, lineNo) else 8.0)
                    .put("end_z", if (ez != null) toDouble(ez, lineNo) else 8.0)
                    .put("start_frame", if (sf != null) toLong(sf, lineNo) else 0L)
                    .put("end_frame", if (ef != null) toLong(ef, lineNo) else 90L)
                    .put("align_slope", if (al != null) toBool(al) else true)
            }
            "auto_rig_mesh" -> {
                val mVal = kw["mesh_name"] ?: kw["name"] ?: pos.getOrNull(0)
                val tVal = kw["template"] ?: kw["species"] ?: pos.getOrNull(1)
                cmd.put("mesh_name", if (mVal != null) formatPythonValue(mVal) else "")
                    .put("template", if (tVal != null) formatPythonValue(tVal) else "HUMAN")
            }
            "list_bones" -> {
                val nVal = kw["node_name"] ?: kw["name"] ?: pos.getOrNull(0)
                cmd.put("node_name", if (nVal != null) formatPythonValue(nVal) else "")
            }
            "reset_pose" -> {
                val nVal = kw["node_name"] ?: kw["name"] ?: pos.getOrNull(0)
                val fVal = kw["frame"] ?: pos.getOrNull(1)
                cmd.put("node_name", if (nVal != null) formatPythonValue(nVal) else "")
                    .put("frame", if (fVal != null) toLong(fVal, lineNo) else 0L)
            }
            "attach_to_bone" -> {
                val pVal = kw["prop_name"] ?: kw["prop"] ?: pos.getOrNull(0)
                val cVal = kw["char_name"] ?: kw["target"] ?: pos.getOrNull(1)
                val bVal = kw["bone_name"] ?: kw["bone"] ?: pos.getOrNull(2)
                cmd.put("prop_name", if (pVal != null) formatPythonValue(pVal) else "")
                    .put("char_name", if (cVal != null) formatPythonValue(cVal) else "")
                    .put("bone_name", if (bVal != null) formatPythonValue(bVal) else "RightHand")
                    .put("ox", numArg(3, "ox", 0.0))
                    .put("oy", numArg(4, "oy", 0.0))
                    .put("oz", numArg(5, "oz", 0.0))
            }
            "animate_bone_wave" -> {
                val nVal = kw["node_name"] ?: kw["name"] ?: pos.getOrNull(0)
                val bpVal = kw["bone_prefix"] ?: kw["prefix"] ?: pos.getOrNull(1)
                val axVal = kw["axis"] ?: pos.getOrNull(2)
                val ampVal = kw["amplitude_deg"] ?: kw["amplitude"] ?: pos.getOrNull(3)
                val spdVal = kw["speed"] ?: pos.getOrNull(4)
                val lagVal = kw["phase_lag"] ?: kw["lag"] ?: pos.getOrNull(5)
                val sfVal = kw["start_frame"] ?: pos.getOrNull(6)
                val efVal = kw["end_frame"] ?: pos.getOrNull(7)
                cmd.put("node_name", if (nVal != null) formatPythonValue(nVal) else "")
                    .put("bone_prefix", if (bpVal != null) formatPythonValue(bpVal) else "Spine")
                    .put("axis", if (axVal != null) formatPythonValue(axVal) else "Y")
                    .put("amplitude_deg", if (ampVal != null) toDouble(ampVal, lineNo) else 18.0)
                    .put("speed", if (spdVal != null) toDouble(spdVal, lineNo) else 1.5)
                    .put("phase_lag", if (lagVal != null) toDouble(lagVal, lineNo) else 0.6)
                    .put("start_frame", if (sfVal != null) toLong(sfVal, lineNo) else 0L)
                    .put("end_frame", if (efVal != null) toLong(efVal, lineNo) else 90L)
            }
            "animate_wing_flap" -> {
                val nVal = kw["node_name"] ?: kw["name"] ?: pos.getOrNull(0)
                val lVal = kw["left_prefix"] ?: pos.getOrNull(1)
                val rVal = kw["right_prefix"] ?: pos.getOrNull(2)
                val ampVal = kw["amplitude_deg"] ?: kw["amplitude"] ?: pos.getOrNull(3)
                val spdVal = kw["speed"] ?: pos.getOrNull(4)
                val sfVal = kw["start_frame"] ?: pos.getOrNull(5)
                val efVal = kw["end_frame"] ?: pos.getOrNull(6)
                cmd.put("node_name", if (nVal != null) formatPythonValue(nVal) else "")
                    .put("left_prefix", if (lVal != null) formatPythonValue(lVal) else "L_Wing")
                    .put("right_prefix", if (rVal != null) formatPythonValue(rVal) else "R_Wing")
                    .put("amplitude_deg", if (ampVal != null) toDouble(ampVal, lineNo) else 35.0)
                    .put("speed", if (spdVal != null) toDouble(spdVal, lineNo) else 2.0)
                    .put("start_frame", if (sfVal != null) toLong(sfVal, lineNo) else 0L)
                    .put("end_frame", if (efVal != null) toLong(efVal, lineNo) else 90L)
            }
            "animate_quadruped_walk" -> {
                val nVal = kw["node_name"] ?: kw["name"] ?: pos.getOrNull(0)
                val spdVal = kw["speed"] ?: pos.getOrNull(1)
                val strVal = kw["stride_deg"] ?: kw["stride"] ?: pos.getOrNull(2)
                val bwVal = kw["body_weight"] ?: kw["weight"] ?: pos.getOrNull(3)
                val sfVal = kw["start_frame"] ?: pos.getOrNull(4)
                val efVal = kw["end_frame"] ?: pos.getOrNull(5)
                cmd.put("node_name", if (nVal != null) formatPythonValue(nVal) else "")
                    .put("speed", if (spdVal != null) toDouble(spdVal, lineNo) else 1.0)
                    .put("stride_deg", if (strVal != null) toDouble(strVal, lineNo) else 24.0)
                    .put("body_weight", if (bwVal != null) toDouble(bwVal, lineNo) else 0.5)
                    .put("start_frame", if (sfVal != null) toLong(sfVal, lineNo) else 0L)
                    .put("end_frame", if (efVal != null) toLong(efVal, lineNo) else 90L)
            }
            "add_water_lake" -> {
                val nVal = kw["name"] ?: pos.getOrNull(0)
                val name = if (nVal != null) formatPythonValue(nVal) else "Water_Lake"
                val wVal = kw["width"] ?: pos.getOrNull(1)
                val lVal = kw["length"] ?: pos.getOrNull(2)
                val yVal = kw["y"] ?: pos.getOrNull(3)
                val wsVal = kw["wave_speed"] ?: kw["speed"] ?: pos.getOrNull(4)
                val colVal = kw["deep_color_hex"] ?: kw["color"] ?: pos.getOrNull(5)
                cmd.put("name", name)
                    .put("width", if (wVal != null) toDouble(wVal, lineNo) else 20.0)
                    .put("length", if (lVal != null) toDouble(lVal, lineNo) else 20.0)
                    .put("y", if (yVal != null) toDouble(yVal, lineNo) else 0.0)
                    .put("wave_speed", if (wsVal != null) toDouble(wsVal, lineNo) else 1.0)
                    .put("deep_color_hex", if (colVal != null) formatPythonValue(colVal) else "#0E4D64")
                retVal = name
            }
            "scatter_on_mesh" -> {
                val tmVal = kw["target_mesh"] ?: kw["target"] ?: pos.getOrNull(0)
                val spVal = kw["source_prop"] ?: kw["source"] ?: pos.getOrNull(1)
                val cntVal = kw["count"] ?: pos.getOrNull(2)
                val modeVal = kw["mode"] ?: pos.getOrNull(3)
                val minSVal = kw["min_scale"] ?: pos.getOrNull(4)
                val maxSVal = kw["max_scale"] ?: pos.getOrNull(5)
                val seedVal = kw["seed"] ?: pos.getOrNull(6)
                cmd.put("target_mesh", if (tmVal != null) formatPythonValue(tmVal) else "")
                    .put("source_prop", if (spVal != null) formatPythonValue(spVal) else "")
                    .put("count", if (cntVal != null) toLong(cntVal, lineNo) else 40L)
                    .put("mode", if (modeVal != null) formatPythonValue(modeVal) else "TOP_MOSS")
                    .put("min_scale", if (minSVal != null) toDouble(minSVal, lineNo) else 0.6)
                    .put("max_scale", if (maxSVal != null) toDouble(maxSVal, lineNo) else 1.2)
                    .put("seed", if (seedVal != null) toLong(seedVal, lineNo) else 42L)
            }
            "add_hanging_vines" -> {
                val tmVal = kw["target_mesh"] ?: kw["target"] ?: pos.getOrNull(0)
                val cntVal = kw["count"] ?: pos.getOrNull(1)
                val minLVal = kw["min_length"] ?: pos.getOrNull(2)
                val maxLVal = kw["max_length"] ?: pos.getOrNull(3)
                val seedVal = kw["seed"] ?: pos.getOrNull(4)
                cmd.put("target_mesh", if (tmVal != null) formatPythonValue(tmVal) else "")
                    .put("count", if (cntVal != null) toLong(cntVal, lineNo) else 24L)
                    .put("min_length", if (minLVal != null) toDouble(minLVal, lineNo) else 0.8)
                    .put("max_length", if (maxLVal != null) toDouble(maxLVal, lineNo) else 2.4)
                    .put("seed", if (seedVal != null) toLong(seedVal, lineNo) else 17L)
            }
            "set_real_height" -> {
                val nVal = kw["name"] ?: kw["node_name"] ?: pos.getOrNull(0)
                val hVal = kw["target_height_meters"] ?: kw["height"] ?: pos.getOrNull(1)
                cmd.put("name", if (nVal != null) formatPythonValue(nVal) else "")
                    .put("target_height_meters", if (hVal != null) toDouble(hVal, lineNo) else 1.75)
            }
            "set_cinematic_vignette" -> {
                val sVal = kw["strength"] ?: pos.getOrNull(0)
                cmd.put("strength", if (sVal != null) toDouble(sVal, lineNo) else 0.35)
            }
            "set_locomotion_style" -> {
                val nVal = kw["name"] ?: kw["node_name"] ?: pos.getOrNull(0)
                val stVal = kw["style"] ?: pos.getOrNull(1)
                val spdVal = kw["speed"] ?: pos.getOrNull(2)
                val bfVal = kw["blend_frames"] ?: pos.getOrNull(3)
                cmd.put("name", if (nVal != null) formatPythonValue(nVal) else "")
                    .put("style", if (stVal != null) formatPythonValue(stVal) else "NORMAL")
                    .put("speed", if (spdVal != null) toDouble(spdVal, lineNo) else 1.0)
                    .put("blend_frames", if (bfVal != null) toLong(bfVal, lineNo) else 10L)
            }
            "walk_to_target" -> {
                val nVal = kw["name"] ?: kw["node_name"] ?: pos.getOrNull(0)
                val txVal = kw["target_x"] ?: kw["x"] ?: pos.getOrNull(1)
                val tzVal = kw["target_z"] ?: kw["z"] ?: pos.getOrNull(2)
                val stVal = kw["style"] ?: pos.getOrNull(3)
                val sfVal = kw["start_frame"] ?: pos.getOrNull(4)
                val efVal = kw["end_frame"] ?: pos.getOrNull(5)
                cmd.put("name", if (nVal != null) formatPythonValue(nVal) else "")
                    .put("target_x", if (txVal != null) toDouble(txVal, lineNo) else 0.0)
                    .put("target_z", if (tzVal != null) toDouble(tzVal, lineNo) else 0.0)
                    .put("style", if (stVal != null) formatPythonValue(stVal) else "NORMAL")
                    .put("start_frame", if (sfVal != null) toLong(sfVal, lineNo) else 0L)
                    .put("end_frame", if (efVal != null) toLong(efVal, lineNo) else 90L)
            }
            "interact_with_object" -> {
                val cVal = kw["character"] ?: kw["char_name"] ?: pos.getOrNull(0)
                val pVal = kw["prop"] ?: kw["prop_name"] ?: pos.getOrNull(1)
                val aVal = kw["action"] ?: pos.getOrNull(2)
                val sfVal = kw["start_frame"] ?: pos.getOrNull(3)
                cmd.put("character", if (cVal != null) formatPythonValue(cVal) else "")
                    .put("prop", if (pVal != null) formatPythonValue(pVal) else "")
                    .put("action", if (aVal != null) formatPythonValue(aVal) else "WALK_SIT")
                    .put("start_frame", if (sfVal != null) toLong(sfVal, lineNo) else 0L)
            }
            "choreograph_duel" -> {
                val aVal = kw["fighter_a"] ?: pos.getOrNull(0)
                val bVal = kw["fighter_b"] ?: pos.getOrNull(1)
                val stVal = kw["style"] ?: pos.getOrNull(2)
                val sfVal = kw["start_frame"] ?: pos.getOrNull(3)
                val smVal = kw["slowmo_impact"] ?: pos.getOrNull(4)
                cmd.put("fighter_a", if (aVal != null) formatPythonValue(aVal) else "")
                    .put("fighter_b", if (bVal != null) formatPythonValue(bVal) else "")
                    .put("style", if (stVal != null) formatPythonValue(stVal) else "SINGLE_SWORD")
                    .put("start_frame", if (sfVal != null) toLong(sfVal, lineNo) else 0L)
                    .put("slowmo_impact", if (smVal != null) toBool(smVal) else true)
            }
            "choreograph_crowd_surround" -> {
                val hVal = kw["hero"] ?: pos.getOrNull(0)
                val csvVal = kw["attackers_csv"] ?: kw["attackers"] ?: pos.getOrNull(1)
                val rVal = kw["radius"] ?: pos.getOrNull(2)
                val sfVal = kw["start_frame"] ?: pos.getOrNull(3)
                cmd.put("hero", if (hVal != null) formatPythonValue(hVal) else "")
                    .put("attackers_csv", if (csvVal != null) formatPythonValue(csvVal) else "")
                    .put("radius", if (rVal != null) toDouble(rVal, lineNo) else 3.0)
                    .put("start_frame", if (sfVal != null) toLong(sfVal, lineNo) else 0L)
            }
            "set_toon_shader" -> {
                val nVal = kw["name"] ?: pos.getOrNull(0)
                val enVal = kw["enabled"] ?: pos.getOrNull(1)
                val stVal = kw["steps"] ?: pos.getOrNull(2)
                val owVal = kw["outline_width"] ?: pos.getOrNull(3)
                val rsVal = kw["rim_strength"] ?: pos.getOrNull(4)
                val sfVal = kw["smooth_face_normals"] ?: pos.getOrNull(5)
                cmd.put("name", if (nVal != null) formatPythonValue(nVal) else "")
                    .put("enabled", if (enVal != null) toBool(enVal) else true)
                    .put("steps", if (stVal != null) toLong(stVal, lineNo) else 3L)
                    .put("outline_width", if (owVal != null) toDouble(owVal, lineNo) else 0.015)
                    .put("rim_strength", if (rsVal != null) toDouble(rsVal, lineNo) else 0.4)
                    .put("smooth_face_normals", if (sfVal != null) toBool(sfVal) else true)
            }
            "create_hair_strand" -> {
                val thVal = kw["target_head"] ?: pos.getOrNull(0)
                val stVal = kw["style"] ?: pos.getOrNull(1)
                val cVal = kw["count"] ?: pos.getOrNull(2)
                val lVal = kw["length"] ?: pos.getOrNull(3)
                val tVal = kw["taper"] ?: pos.getOrNull(4)
                val colVal = kw["color"] ?: pos.getOrNull(5)
                cmd.put("target_head", if (thVal != null) formatPythonValue(thVal) else "")
                    .put("style", if (stVal != null) formatPythonValue(stVal) else "PONYTAIL")
                    .put("count", if (cVal != null) toLong(cVal, lineNo) else 8L)
                    .put("length", if (lVal != null) toDouble(lVal, lineNo) else 0.45)
                    .put("taper", if (tVal != null) toDouble(tVal, lineNo) else 0.15)
                    .put("color", if (colVal != null) formatPythonValue(colVal) else "#2B1D14")
            }
            "fit_and_transfer_weights" -> {
                val oVal = kw["outfit_name"] ?: pos.getOrNull(0)
                val bVal = kw["body_name"] ?: pos.getOrNull(1)
                val offVal = kw["offset"] ?: pos.getOrNull(2)
                val thVal = kw["thickness"] ?: pos.getOrNull(3)
                cmd.put("outfit_name", if (oVal != null) formatPythonValue(oVal) else "")
                    .put("body_name", if (bVal != null) formatPythonValue(bVal) else "")
                    .put("offset", if (offVal != null) toDouble(offVal, lineNo) else 0.012)
                    .put("thickness", if (thVal != null) toDouble(thVal, lineNo) else 0.008)
            }
            "add_spring_bone" -> {
                val nVal = kw["node_name"] ?: pos.getOrNull(0)
                val bVal = kw["bone_name"] ?: pos.getOrNull(1)
                val stVal = kw["stiffness"] ?: pos.getOrNull(2)
                val dVal = kw["damping"] ?: pos.getOrNull(3)
                val gVal = kw["gravity"] ?: pos.getOrNull(4)
                cmd.put("node_name", if (nVal != null) formatPythonValue(nVal) else "")
                    .put("bone_name", if (bVal != null) formatPythonValue(bVal) else "")
                    .put("stiffness", if (stVal != null) toDouble(stVal, lineNo) else 0.45)
                    .put("damping", if (dVal != null) toDouble(dVal, lineNo) else 0.25)
                    .put("gravity", if (gVal != null) toDouble(gVal, lineNo) else 0.3)
            }
            "set_facial_expression" -> {
                val nVal = kw["node_name"] ?: pos.getOrNull(0)
                val pVal = kw["preset"] ?: pos.getOrNull(1)
                val wVal = kw["weight"] ?: pos.getOrNull(2)
                val abVal = kw["auto_blink"] ?: pos.getOrNull(3)
                cmd.put("node_name", if (nVal != null) formatPythonValue(nVal) else "")
                    .put("preset", if (pVal != null) formatPythonValue(pVal) else "SMILE")
                    .put("weight", if (wVal != null) toDouble(wVal, lineNo) else 1.0)
                    .put("auto_blink", if (abVal != null) toBool(abVal) else true)
            }
            "set_color_grading" -> {
                val pVal = kw["preset"] ?: pos.getOrNull(0)
                val exVal = kw["exposure"] ?: pos.getOrNull(1)
                val coVal = kw["contrast"] ?: pos.getOrNull(2)
                val saVal = kw["saturation"] ?: pos.getOrNull(3)
                val teVal = kw["temperature"] ?: pos.getOrNull(4)
                cmd.put("preset", if (pVal != null) formatPythonValue(pVal) else "NEUTRAL")
                    .put("exposure", if (exVal != null) toDouble(exVal, lineNo) else 0.0)
                    .put("contrast", if (coVal != null) toDouble(coVal, lineNo) else 1.0)
                    .put("saturation", if (saVal != null) toDouble(saVal, lineNo) else 1.0)
                    .put("temperature", if (teVal != null) toDouble(teVal, lineNo) else 0.0)
            }
            "get_scene_summary" -> {
                // No parameters; emits summary telemetry into logs during DraftRigScriptEngine.applyCommands
            }
            "spawn_vault_asset" -> {
                val assetName = strArg(0, "asset_name", "")
                val nodeName = strArg(1, "node_name", "")
                cmd.put("asset_name", assetName)
                    .put("node_name", nodeName)
                    .put("x", numArg(2, "x", 0.0))
                    .put("y", numArg(3, "y", 0.0))
                    .put("z", numArg(4, "z", 0.0))
                    .put("scale", numArg(5, "scale", 1.0))
                retVal = nodeName.ifBlank { assetName }
            }
            "add_camera_shot" -> {
                val startFrame = intArg(0, "start_frame", 0L)
                cmd.put("start_frame", startFrame)
                    .put("end_frame", intArg(1, "end_frame", 60L))
                    .put("cam_x", numArg(2, "cam_x", 0.0))
                    .put("cam_y", numArg(3, "cam_y", 2.0))
                    .put("cam_z", numArg(4, "cam_z", 6.0))
                    .put("target_x", numArg(5, "target_x", 0.0))
                    .put("target_y", numArg(6, "target_y", 1.0))
                    .put("target_z", numArg(7, "target_z", 0.0))
                    .put("fov", numArg(8, "fov", 45.0))
                retVal = "ShotCam_$startFrame"
            }
            "add_loft_limb" -> {
                val name = strArg(0, "name", "Loft_Limb")
                val (px, py, pz) = vec3Arg(6, "pos", 0.0, 0.0, 0.0)
                val (rx, ry, rz) = vec3Arg(7, "rot", 0.0, 0.0, 0.0)
                cmd.put("name", name)
                    .put("rings_csv", strArg(1, "rings_csv", "0.0,0.12,0.10;0.5,0.08,0.07"))
                    .put("segments", intArg(2, "segments", 12L))
                    .put("mirror_x", boolArg(3, "mirror_x", false))
                    .put("smooth", boolArg(4, "smooth", true))
                    .put("color", strArg(5, "color", "#E0AC69"))
                    .put("px", px).put("py", py).put("pz", pz)
                    .put("rx", rx).put("ry", ry).put("rz", rz)
                    .put("roughness", numArg(8, "roughness", 0.5))
                    .put("metallic", numArg(9, "metallic", 0.0))
                    .put("parent", strArg(10, "parent", ""))
                retVal = name
            }
            "mirror_part" -> {
                val srcName = strArg(0, "source_name", "")
                val newName = strArg(1, "new_name", "")
                cmd.put("source_name", srcName)
                    .put("new_name", newName)
                    .put("axis", strArg(2, "axis", "X"))
                retVal = newName.ifBlank { "${srcName}_Mirror" }
            }
            "add_limb_between" -> {
                val name = strArg(0, "name", "Limb")
                cmd.put("name", name)
                    .put("x1", numArg(1, "x1", 0.0))
                    .put("y1", numArg(2, "y1", 0.0))
                    .put("z1", numArg(3, "z1", 0.0))
                    .put("x2", numArg(4, "x2", 0.0))
                    .put("y2", numArg(5, "y2", 0.5))
                    .put("z2", numArg(6, "z2", 0.0))
                    .put("r1", numArg(7, "r1", 0.08))
                    .put("r2", numArg(8, "r2", 0.06))
                    .put("color", strArg(9, "color", "#E0AC69"))
                retVal = name
            }
            "get_bounds" -> {
                cmd.put("name", strArg(0, "name", ""))
            }
            "verify_assembly" -> {
                cmd.put("prefix", strArg(0, "prefix", ""))
            }
            "animate_assembly" -> {
                cmd.put("prefix", strArg(0, "prefix", ""))
                    .put("start_frame", intArg(1, "start_frame", 0L))
                    .put("end_frame", intArg(2, "end_frame", 90L))
                    .put("explode_dist", numArg(3, "explode_dist", 2.5))
            }
            "solve_ik" -> {
                val nVal = kw["node_name"] ?: kw["name"] ?: pos.getOrNull(0)
                cmd.put("node_name", if (nVal != null) formatPythonValue(nVal) else "")
                    .put("chain", strArg(1, "chain", "R_ARM"))
                    .put("target_x", numArg(2, "target_x", 0.0))
                    .put("target_y", numArg(3, "target_y", 1.2))
                    .put("target_z", numArg(4, "target_z", 0.5))
                    .put("pole_x", numArg(5, "pole_x", 0.0))
                    .put("pole_y", numArg(6, "pole_y", 0.0))
                    .put("pole_z", numArg(7, "pole_z", 0.0))
                    .put("frame", intArg(8, "frame", 0L))
            }
            "pin_limb" -> {
                val nVal = kw["node_name"] ?: kw["name"] ?: pos.getOrNull(0)
                cmd.put("node_name", if (nVal != null) formatPythonValue(nVal) else "")
                    .put("chain", strArg(1, "chain", "L_LEG"))
                    .put("pin_x", numArg(2, "pin_x", 0.0))
                    .put("pin_y", numArg(3, "pin_y", 0.0))
                    .put("pin_z", numArg(4, "pin_z", 0.0))
                    .put("start_frame", intArg(5, "start_frame", 0L))
                    .put("end_frame", intArg(6, "end_frame", 60L))
            }
            "inbetween_pose" -> {
                val nVal = kw["node_name"] ?: kw["name"] ?: pos.getOrNull(0)
                cmd.put("node_name", if (nVal != null) formatPythonValue(nVal) else "")
                    .put("start_frame", intArg(1, "start_frame", 0L))
                    .put("end_frame", intArg(2, "end_frame", 30L))
                    .put("style", strArg(3, "style", "SMOOTH"))
                    .put("arc_height", numArg(4, "arc_height", 0.15))
            }
            "verify_rig" -> {
                val nVal = kw["node_name"] ?: kw["name"] ?: pos.getOrNull(0)
                cmd.put("node_name", if (nVal != null) formatPythonValue(nVal) else "")
            }
            "set_procedural_hdri" -> {
                cmd.put("preset", strArg(0, "preset", "GOLDEN_HOUR"))
                    .put("sun_elevation", numArg(1, "sun_elevation", 18.0))
                    .put("turbidity", numArg(2, "turbidity", 2.5))
                    .put("ozone", numArg(3, "ozone", 1.0))
                    .put("exposure", numArg(4, "exposure", 1.0))
                    .put("tonemap", strArg(5, "tonemap", "AGX"))
            }
            "set_procedural_pbr" -> {
                val nVal = kw["name"] ?: kw["node_name"] ?: pos.getOrNull(0)
                cmd.put("name", if (nVal != null) formatPythonValue(nVal) else "")
                    .put("material_type", strArg(1, "material_type", "WOOD_PLANK"))
                    .put("scale", numArg(2, "scale", 1.0))
                    .put("bump_strength", numArg(3, "bump_strength", 0.45))
                    .put("wear", numArg(4, "wear", 0.2))
                    .put("color_tint", strArg(5, "color_tint", "#FFFFFF"))
            }
            "set_advanced_skin_mat" -> {
                val nVal = kw["name"] ?: kw["node_name"] ?: pos.getOrNull(0)
                cmd.put("name", if (nVal != null) formatPythonValue(nVal) else "")
                    .put("sss_strength", numArg(1, "sss_strength", 0.35))
                    .put("sss_color", strArg(2, "sss_color", "#FF6B4A"))
                    .put("clearcoat", numArg(3, "clearcoat", 0.0))
                    .put("clearcoat_roughness", numArg(4, "clearcoat_roughness", 0.1))
                    .put("ao_strength", numArg(5, "ao_strength", 0.35))
            }
            "auto_fit_asset" -> {
                val nVal = kw["name"] ?: kw["node_name"] ?: pos.getOrNull(0)
                cmd.put("name", if (nVal != null) formatPythonValue(nVal) else "")
                    .put("category", strArg(1, "category", "PROP"))
                    .put("target_surface", strArg(2, "target_surface", "AUTO"))
                    .put("avoid_overlap", boolArg(3, "avoid_overlap", true))
            }
            "apply_studio_lookdev" -> {
                cmd.put("preset", strArg(0, "preset", "GOLDEN_HOUR"))
            }
            "list_vault_materials" -> {
                val catStr = strArg(0, "category", "")
                val condStr = strArg(1, "condition", "")
                val searchStr = strArg(2, "search", "")
                cmd.put("category", catStr)
                    .put("condition", condStr)
                    .put("search", searchStr)
                val catEnum = com.example.engine.model.StudioMaterialCategory.fromStringOrNull(catStr)
                val condEnum = com.example.engine.model.MaterialCondition.fromStringOrNull(condStr)
                val matches = com.example.engine.model.StudioMaterialVaultCatalog.filter(
                    category = catEnum,
                    condition = condEnum,
                    search = searchStr
                )
                retVal = matches.map { m ->
                    mapOf(
                        "id" to m.id,
                        "name" to m.displayName,
                        "category" to m.category.name,
                        "thumbnail_style" to m.thumbnailStyle.name
                    )
                }
            }
            "apply_vault_material" -> {
                val nVal = kw["object_name"] ?: kw["name"] ?: kw["node_name"] ?: pos.getOrNull(0)
                cmd.put("object_name", if (nVal != null) formatPythonValue(nVal) else "")
                    .put("material_id", strArg(1, "material_id", "crimson_woven_cotton"))
                    .put("scale", numArg(2, "scale", 1.0))
                    .put("wear", numArg(3, "wear", 0.0))
                    .put("tint_hex", strArg(4, "tint_hex", ""))
            }
            "customize_vault_material" -> {
                val nVal = kw["object_name"] ?: kw["name"] ?: kw["node_name"] ?: pos.getOrNull(0)
                cmd.put("object_name", if (nVal != null) formatPythonValue(nVal) else "")
                    .put("roughness", numArg(1, "roughness", -1.0))
                    .put("metallic", numArg(2, "metallic", -1.0))
                    .put("bump", numArg(3, "bump", -1.0))
                    .put("clearcoat", numArg(4, "clearcoat", -1.0))
                    .put("sss", numArg(5, "sss", -1.0))
            }
            "build_body_colliders" -> {
                val cVal = kw["character_name"] ?: kw["name"] ?: kw["node_name"] ?: pos.getOrNull(0)
                cmd.put("character_name", if (cVal != null) formatPythonValue(cVal) else "")
                    .put("padding", numArg(1, "padding", 0.015))
            }
            "attach_character_cloth" -> {
                val gVal = kw["garment_name"] ?: kw["name"] ?: pos.getOrNull(0)
                val cVal = kw["character_name"] ?: kw["character"] ?: pos.getOrNull(1)
                cmd.put("garment_name", if (gVal != null) formatPythonValue(gVal) else "")
                    .put("character_name", if (cVal != null) formatPythonValue(cVal) else "")
                    .put("preset", strArg(2, "preset", "COTTON"))
                    .put("pin_ratio", numArg(3, "pin_ratio", 0.25))
                    .put("layer_index", numArg(4, "layer_index", 0.0).toInt())
            }
            "set_cloth_material" -> {
                val gVal = kw["garment_name"] ?: kw["name"] ?: pos.getOrNull(0)
                cmd.put("garment_name", if (gVal != null) formatPythonValue(gVal) else "")
                    .put("preset", strArg(1, "preset", "SILK"))
                    .put("thickness", numArg(2, "thickness", 0.012))
                    .put("self_collision", boolArg(3, "self_collision", true))
                    .put("tear_threshold", numArg(4, "tear_threshold", 0.0))
            }
            "extrude_physics_chain" -> {
                val cVal = kw["character_name"] ?: kw["name"] ?: pos.getOrNull(0)
                cmd.put("character_name", if (cVal != null) formatPythonValue(cVal) else "")
                    .put("parent_bone", strArg(1, "parent_bone", "Head"))
                    .put("chain_name", strArg(2, "chain_name", "HairRibbon"))
                    .put("bone_count", numArg(3, "bone_count", 3.0).toInt())
                    .put("mirror", boolArg(4, "mirror", true))
                    .put("strip_parent_weights", boolArg(5, "strip_parent_weights", true))
            }
            "tune_physics_chain" -> {
                val cVal = kw["character_name"] ?: kw["name"] ?: pos.getOrNull(0)
                cmd.put("character_name", if (cVal != null) formatPythonValue(cVal) else "")
                    .put("chain_name", strArg(1, "chain_name", ""))
                    .put("swing_limit_deg", numArg(2, "swing_limit_deg", 45.0))
                    .put("twist_limit_deg", numArg(3, "twist_limit_deg", 25.0))
                    .put("root_mass", numArg(4, "root_mass", 3.0))
                    .put("tip_mass", numArg(5, "tip_mass", 1.0))
                    .put("damping", numArg(6, "damping", 0.35))
                    .put("return_strength", numArg(7, "return_strength", 0.45))
            }
            "bake_character_physics" -> {
                val cVal = kw["character_name"] ?: kw["name"] ?: pos.getOrNull(0)
                cmd.put("character_name", if (cVal != null) formatPythonValue(cVal) else "")
                    .put("start_frame", numArg(1, "start_frame", 0.0).toInt())
                    .put("end_frame", numArg(2, "end_frame", 60.0).toInt())
            }
            "place_rig_landmarks" -> {
                val cVal = kw["character_name"] ?: kw["name"] ?: pos.getOrNull(0)
                cmd.put("character_name", if (cVal != null) formatPythonValue(cVal) else "")
                    .put("chin_y", numArg(1, "chin_y", 0.0))
                    .put("neck_y", numArg(2, "neck_y", 0.0))
                    .put("shoulder_xyz", strArg(3, "shoulder_xyz", ""))
                    .put("wrist_xyz", strArg(4, "wrist_xyz", ""))
                    .put("hip_y", numArg(5, "hip_y", 0.0))
                    .put("ankle_y", numArg(6, "ankle_y", 0.0))
                    .put("mirror", boolArg(7, "mirror", true))
            }
            "add_rig_limb" -> {
                val cVal = kw["character_name"] ?: kw["name"] ?: pos.getOrNull(0)
                cmd.put("character_name", if (cVal != null) formatPythonValue(cVal) else "")
                    .put("limb_type", strArg(1, "limb_type", "ARM"))
                    .put("parent_bone", strArg(2, "parent_bone", "Spine"))
                    .put("bone_count", numArg(3, "bone_count", 3.0).toInt())
                    .put("mirror", boolArg(4, "mirror", true))
            }
            "match_rebuild_rig" -> {
                val cVal = kw["character_name"] ?: kw["name"] ?: pos.getOrNull(0)
                cmd.put("character_name", if (cVal != null) formatPythonValue(cVal) else "")
                    .put("keep_animation", boolArg(1, "keep_animation", true))
            }
            "solve_3bone_ik" -> {
                val cVal = kw["character_name"] ?: kw["name"] ?: pos.getOrNull(0)
                cmd.put("character_name", if (cVal != null) formatPythonValue(cVal) else "")
                    .put("limb_name", strArg(1, "limb_name", "L_HIND_LEG"))
                    .put("x", numArg(2, "x", 0.0))
                    .put("y", numArg(3, "y", 0.0))
                    .put("z", numArg(4, "z", 0.0))
                    .put("influence", numArg(5, "influence", 0.75))
                    .put("frame", numArg(6, "frame", -1.0).toInt())
            }
            "smart_bind_rig" -> {
                val cVal = kw["character_name"] ?: kw["name"] ?: pos.getOrNull(0)
                cmd.put("character_name", if (cVal != null) formatPythonValue(cVal) else "")
                    .put("split_parts", boolArg(1, "split_parts", true))
                    .put("lock_eyeballs", boolArg(2, "lock_eyeballs", true))
                    .put("smooth_passes", numArg(3, "smooth_passes", 2.0).toInt())
            }
            "toggle_facial_rig" -> {
                val cVal = kw["character_name"] ?: kw["name"] ?: pos.getOrNull(0)
                cmd.put("character_name", if (cVal != null) formatPythonValue(cVal) else "")
                    .put("enabled", boolArg(1, "enabled", true))
                    .put("blink_value", numArg(2, "blink_value", 0.0))
            }
            "rig_hand_fingers" -> {
                val cVal = kw["character_name"] ?: kw["name"] ?: pos.getOrNull(0)
                cmd.put("character_name", if (cVal != null) formatPythonValue(cVal) else "")
                    .put("finger_count", numArg(1, "finger_count", 5.0).toInt())
                    .put("mirror", boolArg(2, "mirror", true))
                    .put("thumb_angle_deg", numArg(3, "thumb_angle_deg", 35.0))
            }
            "snap_rig_joint" -> {
                val cVal = kw["character_name"] ?: kw["name"] ?: pos.getOrNull(0)
                cmd.put("character_name", if (cVal != null) formatPythonValue(cVal) else "")
                    .put("joint_name", strArg(1, "joint_name", "Pelvis"))
                    .put("placement", strArg(2, "placement", "MIDPOINT"))
                    .put("snap_to_center", boolArg(3, "snap_to_center", false))
                    .put("mirror", boolArg(4, "mirror", true))
            }
            "calibrate_pose_offset" -> {
                val cVal = kw["character_name"] ?: kw["name"] ?: pos.getOrNull(0)
                cmd.put("character_name", if (cVal != null) formatPythonValue(cVal) else "")
                    .put("body_part", strArg(1, "body_part", "UpperArms"))
                    .put("offset_x", numArg(2, "offset_x", 0.0))
                    .put("offset_y", numArg(3, "offset_y", 0.0))
                    .put("offset_z", numArg(4, "offset_z", 0.0))
                    .put("mirror", boolArg(5, "mirror", true))
            }
            "paint_bone_weight" -> {
                val cVal = kw["character_name"] ?: kw["name"] ?: pos.getOrNull(0)
                cmd.put("character_name", if (cVal != null) formatPythonValue(cVal) else "")
                    .put("bone_name", strArg(1, "bone_name", "UpperArm_R"))
                    .put("brush", strArg(2, "brush", "BLUR"))
                    .put("center_x", numArg(3, "center_x", 0.0))
                    .put("center_y", numArg(4, "center_y", 0.0))
                    .put("center_z", numArg(5, "center_z", 0.0))
                    .put("radius", numArg(6, "radius", 0.15))
                    .put("strength", numArg(7, "strength", 0.5))
                    .put("weight", numArg(8, "weight", 1.0))
                    .put("auto_normalize", boolArg(9, "auto_normalize", true))
                    .put("mirror", boolArg(10, "mirror", true))
            }
            "set_weight_heatmap_mode" -> {
                val cVal = kw["character_name"] ?: kw["name"] ?: pos.getOrNull(0)
                cmd.put("character_name", if (cVal != null) formatPythonValue(cVal) else "")
                    .put("bone_name", strArg(1, "bone_name", ""))
                    .put("enabled", boolArg(2, "enabled", true))
            }
            "auto_uv_pack" -> {
                val objVal = kw["object_name"] ?: kw["name"] ?: pos.getOrNull(0)
                cmd.put("object_name", if (objVal != null) formatPythonValue(objVal) else "")
                    .put("resolution", intArg(1, "resolution", 1024))
                    .put("padding", intArg(2, "padding", 8))
                    .put("pre_rotate_deg", intArg(3, "pre_rotate_deg", 90))
            }
            "paint_texture_3d" -> {
                val objVal = kw["object_name"] ?: kw["name"] ?: pos.getOrNull(0)
                cmd.put("object_name", if (objVal != null) formatPythonValue(objVal) else "")
                    .put("brush", strArg(1, "brush", "BRUSH"))
                    .put("color_hex", strArg(2, "color_hex", "#FFFFFF"))
                    .put("x", numArg(3, "x", 0.0))
                    .put("y", numArg(4, "y", 0.0))
                    .put("z", numArg(5, "z", 0.0))
                    .put("radius", numArg(6, "radius", 0.15))
                    .put("strength", numArg(7, "strength", 0.8))
                    .put("mirror", boolArg(8, "mirror", true))
            }
            "mesh_edit_op" -> {
                val objVal = kw["object_name"] ?: kw["name"] ?: pos.getOrNull(0)
                cmd.put("object_name", if (objVal != null) formatPythonValue(objVal) else "")
                    .put("edit_op", strArg(1, "op", "EXTRUDE"))
                    .put("amount", numArg(2, "amount", 0.1))
                    .put("proportional_radius", numArg(3, "proportional_radius", 0.0))
                    .put("falloff", strArg(4, "falloff", "SMOOTH"))
                    .put("mirror", boolArg(5, "mirror", false))
            }
            "bake_high_to_low" -> {
                val hiVal = kw["high_mesh_name"] ?: pos.getOrNull(0)
                val loVal = kw["low_mesh_name"] ?: pos.getOrNull(1)
                cmd.put("high_mesh_name", if (hiVal != null) formatPythonValue(hiVal) else "")
                    .put("low_mesh_name", if (loVal != null) formatPythonValue(loVal) else "")
                    .put("resolution", intArg(2, "resolution", 512))
                    .put("bake_normal", boolArg(3, "bake_normal", true))
                    .put("bake_ao", boolArg(4, "bake_ao", true))
                    .put("bake_albedo", boolArg(5, "bake_albedo", true))
            }
            "set_proportional_edit" -> {
                cmd.put("enabled", boolArg(0, "enabled", true))
                    .put("radius", numArg(1, "radius", 0.15))
                    .put("falloff", strArg(2, "falloff", "SMOOTH"))
                    .put("connected_only", boolArg(3, "connected_only", false))
                    .put("mirror", boolArg(4, "mirror", false))
            }
            "organize_collection" -> {
                cmd.put("collection_name", strArg(0, "collection_name", "Props"))
                    .put("object_name", strArg(1, "object_name", ""))
                    .put("visible", boolArg(2, "visible", true))
                    .put("render_enabled", boolArg(3, "render_enabled", true))
            }
            // Phase E: Pro Character Modeling & Modifier Engine (8 new; 205 -> 213)
            "subdivide_smooth" -> {
                cmd.put("object_name", strArg(0, "object_name", ""))
                    .put("levels", intArg(1, "levels", 2))
            }
            "add_solidify" -> {
                cmd.put("object_name", strArg(0, "object_name", ""))
                    .put("thickness", numArg(1, "thickness", 0.02))
                    .put("offset", numArg(2, "offset", 0.0))
            }
            "apply_mirror_weld" -> {
                cmd.put("object_name", strArg(0, "object_name", ""))
                    .put("axis", strArg(1, "axis", "X"))
                    .put("merge_threshold", numArg(2, "merge_threshold", 0.002))
            }
            "skin_from_bones" -> {
                val nm = strArg(0, "name", "OrganicCharacter")
                cmd.put("name", nm)
                    .put("points_csv", strArg(1, "points_csv", ""))
                    .put("smoothness", numArg(2, "smoothness", 0.12))
                    .put("resolution", intArg(3, "resolution", 36))
                retVal = nm
            }
            "shrinkwrap_to" -> {
                cmd.put("object_name", strArg(0, "object_name", ""))
                    .put("target_name", strArg(1, "target_name", ""))
                    .put("offset", numArg(2, "offset", 0.008))
            }
            "add_curve_tube" -> {
                val nm = strArg(0, "name", "CurveTube")
                cmd.put("name", nm)
                    .put("points_csv", strArg(1, "points_csv", ""))
                    .put("segments", intArg(2, "segments", 16))
                    .put("radial_sides", intArg(3, "radial_sides", 10))
                    .put("taper", boolArg(4, "taper", true))
                    .put("profile", strArg(5, "profile", "ROUND"))
                retVal = nm
            }
            "boolean_remesh" -> {
                cmd.put("target_name", strArg(0, "target_name", ""))
                    .put("cutter_name", strArg(1, "cutter_name", ""))
                    .put("mode", strArg(2, "mode", "UNION"))
                    .put("smooth_k", numArg(3, "smooth_k", 0.05))
                    .put("resolution", intArg(4, "resolution", 40))
            }
            "deform_and_clean" -> {
                cmd.put("object_name", strArg(0, "object_name", ""))
                    .put("deform_type", strArg(1, "deform_type", "NONE"))
                    .put("amount", numArg(2, "amount", 0.0))
                    .put("axis", strArg(3, "axis", "Y"))
                    .put("smoothing_angle_deg", numArg(4, "smoothing_angle_deg", 60.0))
                    .put("sub_op", strArg(5, "op", "NONE"))
            }
            "set_timeline_duration" -> {
                cmd.put("seconds", numArg(0, "seconds", 30.0))
                    .put("fps", intArg(1, "fps", 30L))
            }
            "optimize_mesh_lod" -> {
                cmd.put("object_name", strArg(0, "object_name", ""))
                    .put("target_tris", intArg(1, "target_tris", 60000L))
            }
            "import_large_scene" -> {
                cmd.put("file_path", strArg(0, "file_path", ""))
                    .put("preset", strArg(1, "preset", "SMART_CITY_60FPS"))
                    .put("lod_distance", numArg(2, "lod_distance", 80.0))
                    .put("far_cull", numArg(3, "far_cull", 400.0))
                    .put("dedup_textures", boolArg(4, "dedup_textures", true))
            }
            "set_scene_lod" -> {
                cmd.put("layer_name", strArg(0, "layer_name", ""))
                    .put("lod_distance", numArg(1, "lod_distance", 80.0))
                    .put("far_cull", numArg(2, "far_cull", 400.0))
                    .put("enabled", boolArg(3, "enabled", true))
            }
            "set_cloth_v2_solver" -> {
                cmd.put("object_name", strArg(0, "object_name", ""))
                    .put("ccd_filter", boolArg(1, "ccd_filter", true))
                    .put("anderson_accel", boolArg(2, "anderson_accel", true))
                    .put("adaptive_iters", boolArg(3, "adaptive_iters", true))
                    .put("min_iters", intArg(4, "min_iters", 5L))
                    .put("max_iters", intArg(5, "max_iters", 20L))
                    .put("layer", intArg(6, "layer", 0L))
            }
            "add_cloth_seam_or_softbody" -> {
                cmd.put("object_name", strArg(0, "object_name", ""))
                    .put("mode", strArg(1, "mode", "softbody"))
                    .put("stiffness", numArg(2, "stiffness", 0.8))
                    .put("plasticity", numArg(3, "plasticity", 0.0))
                val seamRaw = kw["seam_pairs"] ?: pos.getOrNull(4)
                val seamJson = org.json.JSONArray()
                if (seamRaw is List<*>) {
                    for (item in seamRaw) {
                        if (item is List<*> && item.size >= 2) {
                            seamJson.put(toLong(item[0], lineNo).toInt())
                            seamJson.put(toLong(item[1], lineNo).toInt())
                        } else if (item != null) {
                            seamJson.put(toLong(item, lineNo).toInt())
                        }
                    }
                }
                cmd.put("seam_pairs", seamJson)
            }
            "export_uv_paint_kit" -> {
                cmd.put("object_name", strArg(0, "object_name", ""))
                    .put("resolution", intArg(1, "resolution", 1024L))
                    .put("gutter_px", intArg(2, "gutter_px", 4L))
            }
            "generate_pbr_from_albedo" -> {
                cmd.put("object_name", strArg(0, "object_name", ""))
                    .put("bump_strength", numArg(1, "bump_strength", 1.2))
                    .put("roughness_bias", numArg(2, "roughness_bias", 0.5))
            }
            "set_material_flipbook_and_cutout" -> {
                cmd.put("object_name", strArg(0, "object_name", ""))
                    .put("rows", intArg(1, "rows", 1L))
                    .put("cols", intArg(2, "cols", 1L))
                    .put("fps", numArg(3, "fps", 12.0))
                    .put("loop_mode", strArg(4, "loop_mode", "LOOP"))
                    .put("alpha_cutout", boolArg(5, "alpha_cutout", false))
                    .put("alpha_cutoff", numArg(6, "alpha_cutoff", 0.5))
                    .put("double_sided", boolArg(7, "double_sided", false))
                    .put("emissive_intensity", numArg(8, "emissive_intensity", 0.0))
            }
            "import_audio_and_lipsync" -> {
                cmd.put("character_name", strArg(0, "character_name", ""))
                    .put("audio_uri", strArg(1, "audio_uri", ""))
                    .put("start_frame", intArg(2, "start_frame", 0L))
                    .put("sensitivity", numArg(3, "sensitivity", 1.0))
            }
            "set_keyframe_curve" -> {
                cmd.put("object_name", strArg(0, "object_name", ""))
                    .put("frame", intArg(1, "frame", 0L))
                    .put("easing", strArg(2, "easing", "ease_in_out"))
                    .put("out_x", numArg(3, "out_x", 0.42))
                    .put("out_y", numArg(4, "out_y", 0.0))
                    .put("in_x", numArg(5, "in_x", 0.58))
                    .put("in_y", numArg(6, "in_y", 1.0))
            }
            "set_onion_skinning" -> {
                cmd.put("enabled", boolArg(0, "enabled", true))
                    .put("prev_frames", intArg(1, "prev_frames", 2L))
                    .put("next_frames", intArg(2, "next_frames", 2L))
                    .put("opacity", numArg(3, "opacity", 0.3))
            }
            "add_vfx_particle_emitter" -> {
                cmd.put("name", strArg(0, "name", ""))
                    .put("preset", strArg(1, "preset", "fire"))
                    .put("x", numArg(2, "x", 0.0))
                    .put("y", numArg(3, "y", 0.0))
                    .put("z", numArg(4, "z", 0.0))
                    .put("count", intArg(5, "count", 400L))
                    .put("scale", numArg(6, "scale", 1.0))
            }
            "setup_stage" -> {
                cmd.put("sky", strArg(0, "sky", "NIGHT_MOON"))
                    .put("seconds", numArg(1, "seconds", 5.0))
                    .put("fps", intArg(2, "fps", 30L))
                    .put("aspect", strArg(3, "aspect", "16:9"))
                    .put("fog_density", numArg(4, "fog_density", 0.0))
                    .put("fog_height", numArg(5, "fog_height", 6.0))
                    .put("fog_color", strArg(6, "fog_color", "#1E3A4C"))
                    .put("bloom", numArg(7, "bloom", 0.0))
                    .put("vignette", numArg(8, "vignette", 0.0))
                    .put("exposure", numArg(9, "exposure", 0.0))
                    .put("contrast", numArg(10, "contrast", 1.0))
                    .put("saturation", numArg(11, "saturation", 1.0))
                    .put("temperature", numArg(12, "temperature", 0.0))
                    .put("key_light_color", strArg(13, "key_light_color", ""))
                    .put("key_light_intensity", numArg(14, "key_light_intensity", 1.0))
                    .put("clear", boolArg(15, "clear", true))
            }
            "add_part" -> {
                val name = strArg(0, "name", "")
                val (px, py, pz) = vec3Arg(2, "pos", 0.0, 0.5, 0.0)
                val (sx, sy, sz) = vec3Arg(3, "size", 1.0, 1.0, 1.0)
                val (rx, ry, rz) = vec3Arg(4, "rot", 0.0, 0.0, 0.0)
                val effEmission = maxOf(numArg(8, "emission", 0.0), numArg(14, "emissive", 0.0))
                cmd.put("name", name)
                    .put("kind", strArg(1, "kind", "cube"))
                    .put("px", px).put("py", py).put("pz", pz)
                    .put("sx", sx).put("sy", sy).put("sz", sz)
                    .put("rx", rx).put("ry", ry).put("rz", rz)
                    .put("color", strArg(5, "color", "#94A3B8"))
                    .put("metallic", numArg(6, "metallic", 0.0))
                    .put("roughness", numArg(7, "roughness", 0.5))
                    .put("emission", effEmission)
                    .put("emission_color", strArg(9, "emission_color", ""))
                    .put("facet", numArg(10, "facet", 0.0))
                    .put("mirror_x", boolArg(11, "mirror_x", false))
                    .put("parent", strArg(12, "parent", ""))
                    .put("ground", boolArg(13, "ground", false))
                retVal = name
            }
            "add_batch_parts" -> {
                val prefix = strArg(0, "prefix", "Part")
                cmd.put("prefix", prefix)
                    .put("specs", batchSpecsArg(1, "specs"))
                    .put("kind", strArg(2, "kind", "cube"))
                    .put("facet", numArg(3, "facet", 0.0))
                    .put("metallic", numArg(4, "metallic", 0.0))
                    .put("roughness", numArg(5, "roughness", 0.6))
                retVal = prefix
            }
            "add_styled_row" -> {
                val prefix = strArg(0, "prefix", "Row")
                val (stx, sty, stz) = vec3Arg(2, "start", 0.0, 0.5, 0.0)
                val (spx, spy, spz) = vec3Arg(3, "step", 1.0, 0.0, 0.0)
                val (sx, sy, sz) = vec3Arg(5, "size", 1.0, 1.0, 1.0)
                val (rx, ry, rz) = vec3Arg(6, "rot", 0.0, 0.0, 0.0)
                cmd.put("prefix", prefix)
                    .put("count", intArg(1, "count", 5L))
                    .put("start_x", stx).put("start_y", sty).put("start_z", stz)
                    .put("step_x", spx).put("step_y", spy).put("step_z", spz)
                    .put("kind", strArg(4, "kind", "cube"))
                    .put("sx", sx).put("sy", sy).put("sz", sz)
                    .put("rx", rx).put("ry", ry).put("rz", rz)
                    .put("color", strArg(7, "color", "#94A3B8"))
                    .put("metallic", numArg(8, "metallic", 0.0))
                    .put("roughness", numArg(9, "roughness", 0.5))
                    .put("jitter", numArg(10, "jitter", 0.0))
                    .put("scale_var", numArg(11, "scale_var", 0.0))
                    .put("rot_var", numArg(12, "rot_var", 0.0))
                    .put("seed", intArg(13, "seed", 42L))
                retVal = prefix
            }
            "add_camera_move" -> {
                val name = strArg(0, "name", "Shot_Cam")
                val (sx, sy, sz) = vec3Arg(1, "start_pos", 0.0, 2.2, 7.0)
                val (ex, ey, ez) = vec3Arg(2, "end_pos", 0.0, 2.2, 5.5)
                cmd.put("name", name)
                    .put("sx", sx).put("sy", sy).put("sz", sz)
                    .put("ex", ex).put("ey", ey).put("ez", ez)
                    .put("target", strArg(3, "target", ""))
                    .put("start_frame", intArg(4, "start_frame", 0L))
                    .put("end_frame", intArg(5, "end_frame", 90L))
                    .put("fov", numArg(6, "fov", 44.0))
                    .put("easing", strArg(7, "easing", "EASE_IN_OUT"))
                    .put("blend_frames", intArg(8, "blend_frames", 0L))
                    .put("make_active", boolArg(9, "make_active", true))
                retVal = name
            }
            "audit_scene" -> {
                val directive = strArg(4, "directive", "")
                cmd.put("ground_tol", numArg(0, "ground_tol", 0.05))
                    .put("max_lights", intArg(1, "max_lights", 8L))
                    .put("auto_fix_floating", boolArg(2, "auto_fix_floating", false))
                    .put("fix_flat_roughness", boolArg(3, "fix_flat_roughness", false))
                if (directive.isNotEmpty()) {
                    cmd.put("directive", directive)
                }
                retVal = "{\"meshes\":0,\"tris\":0,\"lights\":0,\"light_overflow\":false,\"floating\":[],\"elevated\":[],\"overlaps\":[],\"z_fighting\":[],\"auto_fixed\":0,\"roughness_fixed\":0}"
            }
            "animate_prop_loop" -> {
                val name = strArg(0, "name", "")
                cmd.put("name", name)
                    .put("mode", strArg(1, "mode", "spin"))
                    .put("axis", strArg(2, "axis", "y"))
                    .put("amplitude", numArg(3, "amplitude", 0.35))
                    .put("speed", numArg(4, "speed", 1.0))
                    .put("start_frame", intArg(5, "start_frame", 0L))
                    .put("end_frame", intArg(6, "end_frame", 120L))
                    .put("cycles", numArg(7, "cycles", 2.0))
                retVal = name
            }
            "setup_turntable" -> {
                val name = strArg(0, "name", "Turntable_Cam")
                cmd.put("name", name)
                    .put("target", strArg(1, "target", ""))
                    .put("radius", numArg(2, "radius", 6.0))
                    .put("height", numArg(3, "height", 2.2))
                    .put("start_frame", intArg(4, "start_frame", 0L))
                    .put("end_frame", intArg(5, "end_frame", 120L))
                    .put("start_angle_deg", numArg(6, "start_angle_deg", 0.0))
                    .put("sweep_deg", numArg(7, "sweep_deg", 360.0))
                    .put("fov", numArg(8, "fov", 44.0))
                    .put("make_active", boolArg(9, "make_active", true))
                retVal = name
            }
            "prepare_game_ready" -> {
                val name = strArg(0, "name", "")
                cmd.put("name", name)
                    .put("target_tris", intArg(1, "target_tris", 40000L))
                    .put("uv_res", intArg(2, "uv_res", 1024L))
                    .put("target_height", numArg(3, "target_height", 0.0))
                retVal = name
            }
            "place_relative" -> {
                val child = strArg(0, "child", "")
                cmd.put("child", child)
                    .put("target", strArg(1, "target", ""))
                    .put("relation", strArg(2, "relation", "on_top"))
                    .put("gap", numArg(3, "gap", 0.0))
                    .put("offset_x", numArg(4, "offset_x", 0.0))
                    .put("offset_z", numArg(5, "offset_z", 0.0))
                    .put("face_target", boolArg(6, "face_target", false))
                retVal = child
            }
            "frame_camera" -> {
                val name = strArg(0, "name", "Frame_Cam")
                cmd.put("name", name)
                    .put("target", strArg(1, "target", ""))
                    .put("angle_deg", numArg(2, "angle_deg", 30.0))
                    .put("elevation_deg", numArg(3, "elevation_deg", 18.0))
                    .put("fill", numArg(4, "fill", 0.65))
                    .put("fov", numArg(5, "fov", 44.0))
                    .put("make_active", boolArg(6, "make_active", true))
                retVal = name
            }
            "add_radial_ring" -> {
                val prefix = strArg(0, "prefix", "Ring")
                val (cx, cy, cz) = vec3Arg(2, "center", 0.0, 0.5, 0.0)
                val (sx, sy, sz) = vec3Arg(5, "size", 0.5, 1.0, 0.5)
                cmd.put("prefix", prefix)
                    .put("count", intArg(1, "count", 8L))
                    .put("cx", cx).put("cy", cy).put("cz", cz)
                    .put("radius", numArg(3, "radius", 3.0))
                    .put("kind", strArg(4, "kind", "cube"))
                    .put("sx", sx).put("sy", sy).put("sz", sz)
                    .put("color", strArg(6, "color", "#94A3B8"))
                    .put("metallic", numArg(7, "metallic", 0.0))
                    .put("roughness", numArg(8, "roughness", 0.5))
                    .put("face_center", boolArg(9, "face_center", true))
                    .put("start_angle_deg", numArg(10, "start_angle_deg", 0.0))
                    .put("sweep_deg", numArg(11, "sweep_deg", 360.0))
                retVal = prefix
            }
            "add_lighting_rig" -> {
                val preset = strArg(0, "preset", "STUDIO_3PT")
                cmd.put("preset", preset)
                    .put("target", strArg(1, "target", ""))
                    .put("radius", numArg(2, "radius", 6.0))
                    .put("height", numArg(3, "height", 4.0))
                    .put("key_intensity", numArg(4, "key_intensity", 1.2))
                    .put("fill_intensity", numArg(5, "fill_intensity", 0.45))
                    .put("rim_intensity", numArg(6, "rim_intensity", 0.6))
                    .put("key_color", strArg(7, "key_color", "#FFF5E4"))
                    .put("fill_color", strArg(8, "fill_color", "#B9D8FF"))
                    .put("rim_color", strArg(9, "rim_color", "#FFE4B5"))
                retVal = preset
            }
            "add_arch_or_frame" -> {
                val prefix = strArg(0, "prefix", "Arch")
                val (px, py, pz) = vec3Arg(5, "pos", 0.0, 0.0, 0.0)
                cmd.put("prefix", prefix)
                    .put("width", numArg(1, "width", 3.0))
                    .put("height", numArg(2, "height", 3.2))
                    .put("depth", numArg(3, "depth", 0.4))
                    .put("thickness", numArg(4, "thickness", 0.35))
                    .put("px", px).put("py", py).put("pz", pz)
                    .put("rot_y", numArg(6, "rot_y", 0.0))
                    .put("color", strArg(7, "color", "#CBD5E1"))
                    .put("roughness", numArg(8, "roughness", 0.6))
                    .put("arch_segments", intArg(9, "arch_segments", 0L))
                retVal = prefix
            }
            "add_scatter_zone" -> {
                val prefix = strArg(0, "prefix", "Prop")
                val (cx, cy, cz) = vec3Arg(2, "center", 0.0, 0.0, 0.0)
                cmd.put("prefix", prefix)
                    .put("count", intArg(1, "count", 16L))
                    .put("cx", cx).put("cy", cy).put("cz", cz)
                    .put("radius_x", numArg(3, "radius_x", 8.0))
                    .put("radius_z", numArg(4, "radius_z", 8.0))
                    .put("kind", strArg(5, "kind", "rock"))
                    .put("min_scale", numArg(6, "min_scale", 0.4))
                    .put("max_scale", numArg(7, "max_scale", 1.2))
                    .put("color", strArg(8, "color", "#64748B"))
                    .put("roughness", numArg(9, "roughness", 0.75))
                    .put("seed", intArg(10, "seed", 42L))
                    .put("clear_radius", numArg(11, "clear_radius", 1.5))
                retVal = prefix
            }
            "add_building_block" -> {
                val prefix = strArg(0, "prefix", "Bldg")
                val (px, py, pz) = vec3Arg(1, "pos", 0.0, 0.0, 0.0)
                cmd.put("prefix", prefix)
                    .put("px", px).put("py", py).put("pz", pz)
                    .put("width", numArg(2, "width", 6.0))
                    .put("depth", numArg(3, "depth", 6.0))
                    .put("floors", intArg(4, "floors", 4L))
                    .put("floor_height", numArg(5, "floor_height", 3.0))
                    .put("wall_color", strArg(6, "wall_color", "#64748B"))
                    .put("window_color", strArg(7, "window_color", "#FDE68A"))
                    .put("lit_ratio", numArg(8, "lit_ratio", 0.5))
                    .put("seed", intArg(9, "seed", 42L))
                    .put("style", strArg(10, "style", "modern"))
                    .put("roof", strArg(11, "roof", "flat"))
                    .put("grouped", boolArg(12, "grouped", true))
                retVal = prefix
            }
            "add_street_segment" -> {
                val prefix = strArg(0, "prefix", "Street")
                val (px, py, pz) = vec3Arg(1, "pos", 0.0, 0.0, 0.0)
                cmd.put("prefix", prefix)
                    .put("px", px).put("py", py).put("pz", pz)
                    .put("length", numArg(2, "length", 24.0))
                    .put("road_width", numArg(3, "road_width", 6.0))
                    .put("sidewalk_width", numArg(4, "sidewalk_width", 2.0))
                    .put("lamp_count", intArg(5, "lamp_count", 4L))
                    .put("rot_y", numArg(6, "rot_y", 0.0))
                    .put("wet_roughness", numArg(7, "wet_roughness", 0.25))
                    .put("grouped", boolArg(8, "grouped", true))
                retVal = prefix
            }
            "add_storyboard_shots" -> {
                val shots = strArg(1, "shots", "wide,closeup,orbit")
                cmd.put("target", strArg(0, "target", ""))
                    .put("shots", shots)
                    .put("seconds_per_shot", numArg(2, "seconds_per_shot", 2.5))
                    .put("radius", numArg(3, "radius", 6.0))
                    .put("height", numArg(4, "height", 2.2))
                    .put("fov", numArg(5, "fov", 44.0))
                    .put("tracking_mode", strArg(6, "tracking_mode", "STATIC"))
                retVal = shots
            }
            "sculpt_stroke" -> {
                val targetName = strArg(0, "name", "")
                val (px, py, pz) = vec3Arg(2, "pos", 0.0, 0.0, 0.0)
                val (dx, dy, dz) = vec3Arg(3, "delta", 0.0, 0.0, 0.0)
                cmd.put("name", targetName)
                    .put("brush", strArg(1, "brush", "CLAY"))
                    .put("px", px).put("py", py).put("pz", pz)
                    .put("dx", dx).put("dy", dy).put("dz", dz)
                    .put("radius", numArg(4, "radius", 0.4))
                    .put("strength", numArg(5, "strength", 0.35))
                    .put("subtract", boolArg(6, "subtract", false))
                    .put("mirror_x", boolArg(7, "mirror_x", true))
                    .put("mirror_y", boolArg(8, "mirror_y", false))
                    .put("mirror_z", boolArg(9, "mirror_z", false))
                retVal = targetName
            }
            "sculpt_path" -> {
                val targetName = strArg(0, "name", "")
                cmd.put("name", targetName)
                    .put("brush", strArg(1, "brush", "CREASE"))
                    .put("points", strArg(2, "points", ""))
                    .put("radius", numArg(3, "radius", 0.3))
                    .put("strength", numArg(4, "strength", 0.4))
                    .put("subtract", boolArg(5, "subtract", false))
                    .put("mirror_x", boolArg(6, "mirror_x", true))
                    .put("steps", intArg(7, "steps", 12L))
                retVal = targetName
            }
            "sdf_sculpt" -> {
                val targetName = strArg(0, "name", "Sculpt")
                val (px, py, pz) = vec3Arg(10, "pos", 0.0, 0.0, 0.0)
                cmd.put("name", targetName)
                    .put("ops_csv", strArg(1, "ops_csv", ""))
                    .put("resolution", intArg(2, "resolution", 48L))
                    .put("smooth_k", numArg(3, "smooth_k", 0.05))
                    .put("noise_amp", numArg(4, "noise_amp", 0.0))
                    .put("noise_freq", numArg(5, "noise_freq", 4.0))
                    .put("roi_csv", strArg(6, "roi_csv", ""))
                    .put("color", strArg(7, "color", "#EAB89B"))
                    .put("roughness", numArg(8, "roughness", 0.45))
                    .put("metallic", numArg(9, "metallic", 0.0))
                    .put("px", px).put("py", py).put("pz", pz)
                    .put("bake_crevice_ao", boolArg(11, "bake_crevice_ao", true))
                retVal = targetName
            }
            "bake_pbr_atlas" -> {
                val targetName = strArg(0, "name", "")
                cmd.put("name", targetName)
                    .put("preset", strArg(1, "preset", "skin_pro"))
                    .put("resolution", intArg(2, "resolution", 1024L))
                    .put("color", strArg(3, "color", ""))
                    .put("secondary_color", strArg(4, "secondary_color", ""))
                    .put("wear", numArg(5, "wear", 0.35))
                    .put("ao_strength", numArg(6, "ao_strength", 0.5))
                    .put("detail_scale", numArg(7, "detail_scale", 4.0))
                    .put("stitch", numArg(8, "stitch", 0.4))
                    .put("high_poly_name", strArg(9, "high_poly_name", ""))
                retVal = targetName
            }
            "erode_terrain" -> {
                val targetName = strArg(0, "name", "Eroded_Terrain")
                val (px, py, pz) = vec3Arg(8, "pos", 0.0, 0.0, 0.0)
                cmd.put("name", targetName)
                    .put("size", numArg(1, "size", 24.0))
                    .put("height", numArg(2, "height", 5.5))
                    .put("grid", intArg(3, "grid", 64L))
                    .put("droplets", intArg(4, "droplets", 25000L))
                    .put("thermal_steps", intArg(5, "thermal_steps", 8L))
                    .put("talus_deg", numArg(6, "talus_deg", 42.0))
                    .put("seed", intArg(7, "seed", 42L))
                    .put("px", px).put("py", py).put("pz", pz)
                    .put("bake_biome_pbr", boolArg(9, "bake_biome_pbr", false))
                retVal = targetName
            }
            "grow_tree_pro" -> {
                val targetName = strArg(0, "name", "Hero_Tree")
                val (px, py, pz) = vec3Arg(8, "pos", 0.0, 0.0, 0.0)
                cmd.put("name", targetName)
                    .put("species", strArg(1, "species", "oak"))
                    .put("height", numArg(2, "height", 5.5))
                    .put("crown_radius", numArg(3, "crown_radius", 2.4))
                    .put("trunk_radius", numArg(4, "trunk_radius", 0.28))
                    .put("attractors", intArg(5, "attractors", 220L))
                    .put("leaf_density", numArg(6, "leaf_density", 0.85))
                    .put("seed", intArg(7, "seed", 42L))
                    .put("px", px).put("py", py).put("pz", pz)
                retVal = targetName
            }
            "add_wind_grass" -> {
                val targetName = strArg(0, "name", "Wind_Grass")
                val (px, py, pz) = vec3Arg(8, "pos", 0.0, 0.0, 0.0)
                cmd.put("name", targetName)
                    .put("terrain_name", strArg(1, "terrain_name", ""))
                    .put("width", numArg(2, "width", 14.0))
                    .put("depth", numArg(3, "depth", 14.0))
                    .put("blades", intArg(4, "blades", 2000L))
                    .put("height", numArg(5, "height", 0.35))
                    .put("wind_lean", numArg(6, "wind_lean", 0.35))
                    .put("seed", intArg(7, "seed", 42L))
                    .put("px", px).put("py", py).put("pz", pz)
                    .put("animate_wind", boolArg(9, "animate_wind", true))
                retVal = targetName
            }
            "add_room_shell" -> {
                val prefix = strArg(0, "prefix", "Room")
                val (px, py, pz) = vec3Arg(5, "pos", 0.0, 0.0, 0.0)
                cmd.put("prefix", prefix)
                    .put("width", numArg(1, "width", 6.0))
                    .put("depth", numArg(2, "depth", 5.0))
                    .put("height", numArg(3, "height", 3.0))
                    .put("wall_thick", numArg(4, "wall_thick", 0.2))
                    .put("px", px).put("py", py).put("pz", pz)
                    .put("rot_y", numArg(6, "rot_y", 0.0))
                    .put("door_wall", strArg(7, "door_wall", "front"))
                    .put("window_wall", strArg(8, "window_wall", "right"))
                    .put("wall_color", strArg(9, "wall_color", "#E2E8F0"))
                    .put("floor_color", strArg(10, "floor_color", "#8B5A2B"))
                retVal = prefix
            }
            "add_furniture_prop" -> {
                val name = strArg(0, "name", "Prop")
                val (px, py, pz) = vec3Arg(2, "pos", 0.0, 0.0, 0.0)
                cmd.put("name", name)
                    .put("kind", strArg(1, "kind", "sofa"))
                    .put("px", px).put("py", py).put("pz", pz)
                    .put("rot_y", numArg(3, "rot_y", 0.0))
                    .put("scale", numArg(4, "scale", 1.0))
                    .put("color", strArg(5, "color", "#475569"))
                    .put("accent_color", strArg(6, "accent_color", "#94A3B8"))
                    .put("roughness", numArg(7, "roughness", 0.65))
                retVal = name
            }
            "add_vehicle" -> {
                val name = strArg(0, "name", "Car")
                val (px, py, pz) = vec3Arg(2, "pos", 0.0, 0.0, 0.0)
                cmd.put("name", name)
                    .put("kind", strArg(1, "kind", "sedan"))
                    .put("px", px).put("py", py).put("pz", pz)
                    .put("rot_y", numArg(3, "rot_y", 0.0))
                    .put("scale", numArg(4, "scale", 1.0))
                    .put("color", strArg(5, "color", "#DC2626"))
                    .put("glass_color", strArg(6, "glass_color", "#1E293B"))
                    .put("wheel_spin_fps", numArg(7, "wheel_spin_fps", 0.0))
                retVal = name
            }
            "choreograph_character" -> {
                val name = strArg(0, "name", "")
                cmd.put("name", name)
                    .put("action", strArg(1, "action", "walk"))
                    .put("points", strArg(2, "points", ""))
                    .put("start_frame", intArg(3, "start_frame", 0L))
                    .put("end_frame", intArg(4, "end_frame", 60L))
                    .put("speed", numArg(5, "speed", 1.0))
                    .put("loop", boolArg(6, "loop", false))
                retVal = name
            }
            "apply_palette_theme" -> {
                val theme = strArg(0, "theme", "cyberpunk")
                cmd.put("theme", theme)
                    .put("prefix_filter", strArg(1, "prefix_filter", ""))
                    .put("strength", numArg(2, "strength", 1.0))
                retVal = theme
            }
            "add_nature_cluster" -> {
                val prefix = strArg(0, "prefix", "Nature")
                val (cx, cy, cz) = vec3Arg(3, "center", 0.0, 0.0, 0.0)
                cmd.put("prefix", prefix)
                    .put("kind", strArg(1, "kind", "pine"))
                    .put("count", intArg(2, "count", 5L))
                    .put("cx", cx).put("cy", cy).put("cz", cz)
                    .put("radius", numArg(4, "radius", 4.0))
                    .put("min_scale", numArg(5, "min_scale", 0.7))
                    .put("max_scale", numArg(6, "max_scale", 1.3))
                    .put("seed", intArg(7, "seed", 42L))
                    .put("color", strArg(8, "color", "#2F6F4E"))
                retVal = prefix
            }
            "add_loft_profile" -> {
                val name = strArg(0, "name", "Loft")
                val (px, py, pz) = vec3Arg(2, "pos", 0.0, 0.0, 0.0)
                cmd.put("name", name)
                    .put("profile", strArg(1, "profile", "0.5,0;0.7,0.6;0.3,1.4;0.45,1.8"))
                    .put("px", px).put("py", py).put("pz", pz)
                    .put("segments", intArg(3, "segments", 20L))
                    .put("twist_deg", numArg(4, "twist_deg", 0.0))
                    .put("taper_x", numArg(5, "taper_x", 1.0))
                    .put("taper_z", numArg(6, "taper_z", 1.0))
                    .put("cap_bottom", boolArg(7, "cap_bottom", true))
                    .put("cap_top", boolArg(8, "cap_top", true))
                    .put("color", strArg(9, "color", "#CBD5E1"))
                    .put("roughness", numArg(10, "roughness", 0.4))
                retVal = name
            }
            "connect_points_beam" -> {
                val name = strArg(0, "name", "Beam")
                val (x1, y1, z1) = vec3Arg(1, "p1", 0.0, 0.0, 0.0)
                val (x2, y2, z2) = vec3Arg(2, "p2", 0.0, 2.0, 0.0)
                cmd.put("name", name)
                    .put("x1", x1).put("y1", y1).put("z1", z1)
                    .put("x2", x2).put("y2", y2).put("z2", z2)
                    .put("thickness", numArg(3, "thickness", 0.12))
                    .put("shape", strArg(4, "shape", "cylinder"))
                    .put("sag", numArg(5, "sag", 0.0))
                    .put("segments", intArg(6, "segments", 1L))
                    .put("color", strArg(7, "color", "#94A3B8"))
                    .put("roughness", numArg(8, "roughness", 0.45))
                    .put("metallic", numArg(9, "metallic", 0.3))
                    .put("emissive", numArg(10, "emissive", 0.0))
                    .put("parent", strArg(11, "parent", ""))
                retVal = name
            }
            "add_grid_surface" -> {
                val name = strArg(0, "name", "Surface")
                val (px, py, pz) = vec3Arg(8, "pos", 0.0, 0.0, 0.0)
                cmd.put("name", name)
                    .put("kind", strArg(1, "kind", "wave"))
                    .put("width", numArg(2, "width", 8.0))
                    .put("depth", numArg(3, "depth", 8.0))
                    .put("amplitude", numArg(4, "amplitude", 0.6))
                    .put("freq", numArg(5, "freq", 1.5))
                    .put("nx", intArg(6, "nx", 20L))
                    .put("nz", intArg(7, "nz", 20L))
                    .put("px", px).put("py", py).put("pz", pz)
                    .put("color", strArg(9, "color", "#38BDF8"))
                    .put("roughness", numArg(10, "roughness", 0.5))
                    .put("seed", intArg(11, "seed", 42L))
                retVal = name
            }
            "apply_surface_recipe" -> {
                val name = strArg(0, "name", "")
                cmd.put("name", name)
                    .put("recipe", strArg(1, "recipe", "brick_weathered"))
                    .put("tint", strArg(2, "tint", ""))
                    .put("roughness_bias", numArg(3, "roughness_bias", 0.0))
                    .put("wear", numArg(4, "wear", 0.35))
                retVal = name
            }
            "add_secondary_overlap" -> {
                val name = strArg(0, "name", "")
                cmd.put("name", name)
                    .put("parent_name", strArg(1, "parent_name", ""))
                    .put("lag_frames", intArg(2, "lag_frames", 3L))
                    .put("damping", numArg(3, "damping", 0.65))
                    .put("amplitude", numArg(4, "amplitude", 12.0))
                    .put("axis", strArg(5, "axis", "x"))
                    .put("start_frame", intArg(6, "start_frame", 0L))
                    .put("end_frame", intArg(7, "end_frame", 90L))
                retVal = name
            }
            "add_product_studio" -> {
                val prefix = strArg(0, "prefix", "Studio")
                cmd.put("prefix", prefix)
                    .put("target", strArg(1, "target", ""))
                    .put("backdrop_color", strArg(2, "backdrop_color", "#0F172A"))
                    .put("pedestal_color", strArg(3, "pedestal_color", "#1E293B"))
                    .put("width", numArg(4, "width", 10.0))
                    .put("height", numArg(5, "height", 5.0))
                    .put("preset", strArg(6, "preset", "PRODUCT_SOFT"))
                    .put("frame_hero", boolArg(7, "frame_hero", true))
                retVal = prefix
            }
            "add_title_card_3d" -> {
                val prefix = strArg(0, "prefix", "Title")
                val (px, py, pz) = vec3Arg(2, "pos", 0.0, 2.0, 0.0)
                cmd.put("prefix", prefix)
                    .put("text", strArg(1, "text", "DRAFTRIG"))
                    .put("px", px).put("py", py).put("pz", pz)
                    .put("width", numArg(3, "width", 4.5))
                    .put("height", numArg(4, "height", 1.4))
                    .put("plate_color", strArg(5, "plate_color", "#0F172A"))
                    .put("accent_color", strArg(6, "accent_color", "#38BDF8"))
                    .put("animate_in", boolArg(7, "animate_in", true))
                    .put("start_frame", intArg(8, "start_frame", 0L))
                    .put("end_frame", intArg(9, "end_frame", 36L))
                retVal = prefix
            }
            "add_vfx_setpiece" -> {
                val prefix = strArg(0, "prefix", "Vfx")
                val (px, py, pz) = vec3Arg(2, "pos", 0.0, 0.0, 0.0)
                cmd.put("prefix", prefix)
                    .put("kind", strArg(1, "kind", "portal_ring"))
                    .put("px", px).put("py", py).put("pz", pz)
                    .put("scale", numArg(3, "scale", 1.0))
                    .put("color", strArg(4, "color", "#38BDF8"))
                    .put("secondary_color", strArg(5, "secondary_color", "#A855F7"))
                    .put("start_frame", intArg(6, "start_frame", 0L))
                    .put("end_frame", intArg(7, "end_frame", 90L))
                retVal = prefix
            }
            "add_stairs_or_bridge" -> {
                val prefix = strArg(0, "prefix", "Struct")
                val (px, py, pz) = vec3Arg(2, "pos", 0.0, 0.0, 0.0)
                cmd.put("prefix", prefix)
                    .put("kind", strArg(1, "kind", "straight_stairs"))
                    .put("px", px).put("py", py).put("pz", pz)
                    .put("rot_y", numArg(3, "rot_y", 0.0))
                    .put("length", numArg(4, "length", 5.0))
                    .put("width", numArg(5, "width", 1.8))
                    .put("height", numArg(6, "height", 2.6))
                    .put("steps", intArg(7, "steps", 12L))
                    .put("handrails", boolArg(8, "handrails", true))
                    .put("color", strArg(9, "color", "#94A3B8"))
                retVal = prefix
            }
            "spawn_preset_scene" -> {
                val preset = strArg(0, "preset", "cyberpunk_street")
                cmd.put("preset", preset)
                    .put("seed", intArg(1, "seed", 42L))
                    .put("seconds", numArg(2, "seconds", 6.0))
                    .put("fps", intArg(3, "fps", 30L))
                retVal = preset
            }
            "add_camera_shake_rig" -> {
                val camera = strArg(0, "camera", "")
                cmd.put("camera", camera)
                    .put("preset", strArg(1, "preset", "handheld"))
                    .put("intensity", numArg(2, "intensity", 0.5))
                    .put("speed", numArg(3, "speed", 1.0))
                    .put("start_frame", intArg(4, "start_frame", 0L))
                    .put("end_frame", intArg(5, "end_frame", 90L))
                    .put("blend_in", intArg(6, "blend_in", 8L))
                    .put("blend_out", intArg(7, "blend_out", 8L))
                retVal = camera
            }
            "animate_exploded_view" -> {
                val rootName = strArg(0, "root_name", "")
                cmd.put("root_name", rootName)
                    .put("mode", strArg(1, "mode", "spherical"))
                    .put("distance", numArg(2, "distance", 1.5))
                    .put("spin_deg", numArg(3, "spin_deg", 35.0))
                    .put("start_frame", intArg(4, "start_frame", 0L))
                    .put("hold_frame", intArg(5, "hold_frame", 30L))
                    .put("end_frame", intArg(6, "end_frame", 60L))
                    .put("reverse", boolArg(7, "reverse", false))
                retVal = rootName
            }
            "add_data_chart_3d" -> {
                val prefix = strArg(0, "prefix", "Chart")
                val (px, py, pz) = vec3Arg(3, "pos", 0.0, 0.0, 0.0)
                cmd.put("prefix", prefix)
                    .put("kind", strArg(1, "kind", "bar"))
                    .put("values", strArg(2, "values", "12,28,19,42,35"))
                    .put("px", px).put("py", py).put("pz", pz)
                    .put("width", numArg(4, "width", 6.0))
                    .put("max_height", numArg(5, "max_height", 3.5))
                    .put("color", strArg(6, "color", "#38BDF8"))
                    .put("animate_grow", boolArg(7, "animate_grow", true))
                    .put("start_frame", intArg(8, "start_frame", 0L))
                    .put("end_frame", intArg(9, "end_frame", 45L))
                retVal = prefix
            }
            "animate_beat_sync" -> {
                val filter = strArg(0, "prefix_filter", "")
                cmd.put("prefix_filter", filter)
                    .put("bpm", numArg(1, "bpm", 120.0))
                    .put("mode", strArg(2, "mode", "pulse_scale"))
                    .put("amplitude", numArg(3, "amplitude", 0.25))
                    .put("start_frame", intArg(4, "start_frame", 0L))
                    .put("end_frame", intArg(5, "end_frame", 120L))
                    .put("stagger_frames", intArg(6, "stagger_frames", 2L))
                retVal = filter
            }
            "add_flock_formation" -> {
                val prefix = strArg(0, "prefix", "Flock")
                cmd.put("prefix", prefix)
                    .put("kind", strArg(1, "kind", "birds"))
                    .put("formation", strArg(2, "formation", "v_wedge"))
                    .put("count", intArg(3, "count", 9L))
                    .put("points", strArg(4, "points", "0,4,0;8,6,-4;16,5,2"))
                    .put("start_frame", intArg(5, "start_frame", 0L))
                    .put("end_frame", intArg(6, "end_frame", 120L))
                    .put("color", strArg(7, "color", "#F8FAFC"))
                retVal = prefix
            }
            "add_gear_mechanism" -> {
                val prefix = strArg(0, "prefix", "Gears")
                val (px, py, pz) = vec3Arg(5, "pos", 0.0, 1.0, 0.0)
                cmd.put("prefix", prefix)
                    .put("teeth_a", intArg(1, "teeth_a", 12L))
                    .put("teeth_b", intArg(2, "teeth_b", 18L))
                    .put("module", numArg(3, "module", 0.12))
                    .put("thickness", numArg(4, "thickness", 0.25))
                    .put("px", px).put("py", py).put("pz", pz)
                    .put("rpm", numArg(6, "rpm", 20.0))
                    .put("start_frame", intArg(7, "start_frame", 0L))
                    .put("end_frame", intArg(8, "end_frame", 120L))
                    .put("color", strArg(9, "color", "#94A3B8"))
                retVal = prefix
            }
            "add_neon_sign" -> {
                val prefix = strArg(0, "prefix", "Neon")
                val (px, py, pz) = vec3Arg(2, "pos", 0.0, 3.0, 0.0)
                cmd.put("prefix", prefix)
                    .put("style", strArg(1, "style", "frame_bar"))
                    .put("px", px).put("py", py).put("pz", pz)
                    .put("rot_y", numArg(3, "rot_y", 0.0))
                    .put("width", numArg(4, "width", 3.2))
                    .put("height", numArg(5, "height", 1.2))
                    .put("color", strArg(6, "color", "#F43F5E"))
                    .put("accent_color", strArg(7, "accent_color", "#38BDF8"))
                    .put("flicker", boolArg(8, "flicker", true))
                    .put("start_frame", intArg(9, "start_frame", 0L))
                    .put("end_frame", intArg(10, "end_frame", 120L))
                retVal = prefix
            }
            "add_dialogue_cameras" -> {
                val spA = strArg(0, "speaker_a", "")
                val spB = strArg(1, "speaker_b", "")
                cmd.put("speaker_a", spA)
                    .put("speaker_b", spB)
                    .put("start_frame", intArg(2, "start_frame", 0L))
                    .put("seconds_per_cut", numArg(3, "seconds_per_cut", 2.5))
                    .put("cuts", intArg(4, "cuts", 4L))
                    .put("fov", numArg(5, "fov", 42.0))
                retVal = "$spA<->$spB"
            }
            "set_realism_pass" -> {
                cmd.put("ssao", boolArg(0, "ssao", true))
                    .put("ssao_strength", numArg(1, "ssao_strength", 0.45))
                    .put("ssao_radius", numArg(2, "ssao_radius", 0.6))
                    .put("soft_shadows", boolArg(3, "soft_shadows", true))
                    .put("shadow_softness", numArg(4, "shadow_softness", 1.2))
                    .put("glass_refraction", boolArg(5, "glass_refraction", true))
                retVal = "realism_pass"
            }
            "set_glass_water_material" -> {
                val targetName = strArg(0, "name", "")
                val kind = strArg(1, "kind", "glass")
                cmd.put("name", targetName)
                    .put("kind", kind)
                    .put("ior", numArg(2, "ior", 1.45))
                    .put("opacity", numArg(3, "opacity", 0.32))
                    .put("tint", strArg(4, "tint", "#BAE6FD"))
                    .put("reflection", numArg(5, "reflection", 0.75))
                    .put("ripple", numArg(6, "ripple", 0.0))
                retVal = targetName.ifBlank { kind }
            }
            "set_director_reel_mode" -> {
                val preset = strArg(0, "preset", "9:16_REELS")
                cmd.put("preset", preset)
                    .put("camera_pip", boolArg(1, "camera_pip", true))
                    .put("pip_corner", strArg(2, "pip_corner", "TOP_RIGHT"))
                    .put("show_safe_frame", boolArg(3, "show_safe_frame", true))
                    .put("show_cut_track", boolArg(4, "show_cut_track", true))
                retVal = preset
            }
            "optimize_mesh_pro" -> {
                val targetName = strArg(0, "name", "")
                cmd.put("name", targetName)
                    .put("target_tris", intArg(1, "target_tris", 0L))
                    .put("target_error", numArg(2, "target_error", 0.01))
                    .put("cache_optimize", boolArg(3, "cache_optimize", true))
                    .put("overdraw_optimize", boolArg(4, "overdraw_optimize", true))
                    .put("weld_eps", numArg(5, "weld_eps", 0.0001))
                retVal = targetName.ifBlank { "optimize_mesh_pro" }
            }
            "unwrap_uv_xatlas" -> {
                val targetName = strArg(0, "name", "")
                cmd.put("name", targetName)
                    .put("resolution", intArg(1, "resolution", 1024L))
                    .put("padding", intArg(2, "padding", 4L))
                    .put("max_chart_area", numArg(3, "max_chart_area", 0.0))
                    .put("normal_seam_weight", numArg(4, "normal_seam_weight", 4.0))
                retVal = targetName.ifBlank { "unwrap_uv_xatlas" }
            }
            "boolean_manifold" -> {
                val targetName = strArg(0, "target_name", "")
                val cutterName = strArg(1, "cutter_name", "")
                val mode = strArg(2, "mode", "DIFFERENCE")
                cmd.put("target_name", targetName)
                    .put("cutter_name", cutterName)
                    .put("mode", mode)
                    .put("delete_cutter", boolArg(3, "delete_cutter", false))
                retVal = targetName.ifBlank { mode }
            }
            "add_aaa_vfx" -> {
                val prefix = strArg(0, "prefix", "Vfx")
                val p = vec3Arg(2, "pos", 0.0, 1.0, 0.0)
                val t = vec3Arg(3, "target", 0.0, 1.0, -8.0)
                cmd.put("prefix", prefix)
                    .put("kind", strArg(1, "kind", "energy_wave"))
                    .put("pos", JSONArray().put(p.first).put(p.second).put(p.third))
                    .put("target", JSONArray().put(t.first).put(t.second).put(t.third))
                    .put("scale", numArg(4, "scale", 1.0))
                    .put("color", strArg(5, "color", "#38BDF8"))
                    .put("deep_color", strArg(6, "deep_color", "#0C4A6E"))
                    .put("start_frame", intArg(7, "start_frame", 0L))
                    .put("end_frame", intArg(8, "end_frame", 60L))
                    .put("erosion", numArg(9, "erosion", 0.45))
                    .put("ground", boolArg(10, "ground", true))
                    .put("impact_frames", boolArg(11, "impact_frames", false))
                retVal = prefix
            }
            "fuse_aaa_vfx" -> {
                val prefix = strArg(0, "prefix", "Fusion")
                val p = vec3Arg(4, "pos", 0.0, 1.0, 0.0)
                val t = vec3Arg(5, "target", 0.0, 1.0, -8.0)
                cmd.put("prefix", prefix)
                    .put("kind_a", strArg(1, "kind_a", "energy_wave"))
                    .put("kind_b", strArg(2, "kind_b", "violet_void"))
                    .put("mode", strArg(3, "mode", "HYBRID_CORE_SHELL"))
                    .put("pos", JSONArray().put(p.first).put(p.second).put(p.third))
                    .put("target", JSONArray().put(t.first).put(t.second).put(t.third))
                    .put("scale", numArg(6, "scale", 1.0))
                    .put("color_a", strArg(7, "color_a", "#38BDF8"))
                    .put("color_b", strArg(8, "color_b", "#A855F7"))
                    .put("start_frame", intArg(9, "start_frame", 0L))
                    .put("end_frame", intArg(10, "end_frame", 90L))
                    .put("impact_frames", boolArg(11, "impact_frames", true))
                retVal = prefix
            }
            "set_vfx_erosion" -> {
                val targetName = strArg(0, "name", "")
                cmd.put("name", targetName)
                    .put("enabled", boolArg(1, "enabled", true))
                    .put("bands", intArg(2, "bands", 3L))
                    .put("erosion", numArg(3, "erosion", 0.45))
                    .put("scroll_speed", numArg(4, "scroll_speed", 1.8))
                    .put("edge_hardness", numArg(5, "edge_hardness", 0.85))
                    .put("core_color", strArg(6, "core_color", "#FFFFFF"))
                    .put("mid_color", strArg(7, "mid_color", "#38BDF8"))
                    .put("deep_color", strArg(8, "deep_color", "#0C4A6E"))
                    .put("dissolve_start", numArg(9, "dissolve_start", 0.65))
                    .put("start_frame", intArg(10, "start_frame", 0L))
                    .put("end_frame", intArg(11, "end_frame", 60L))
                retVal = targetName
            }
            "add_impact_frames" -> {
                val frame = intArg(0, "frame", 24L)
                cmd.put("frame", frame)
                    .put("dim_frames", intArg(1, "dim_frames", 1L))
                    .put("flash_frames", intArg(2, "flash_frames", 2L))
                    .put("hit_x", numArg(3, "hit_x", 0.5))
                    .put("hit_y", numArg(4, "hit_y", 0.5))
                    .put("radial_lines", boolArg(5, "radial_lines", true))
                    .put("safe_mode", boolArg(6, "safe_mode", false))
                    .put("shake_amp", numArg(7, "shake_amp", 0.18))
                retVal = "impact_$frame"
            }
            else -> {
                val closest = DraftRigScriptEngine.suggestClosestDpyCommand(op) ?: findClosestDpyOp(op)
                val hint = if (closest != null) " Did you mean dpy.$closest()?" else ""
                throw ScriptAbortException("AttributeError at line $lineNo: module 'dpy' has no function '$op'.$hint")
            }
        }

        env.pushCommand(cmd)
        return retVal
    }

    private fun findClosestDpyOp(query: String): String? {
        if (query.isBlank()) return null
        val q = query.lowercase()
        var best: String? = null
        var bestDist = Int.MAX_VALUE
        for (candidate in DpyApiRegistry.allOps) {
            val d = levenshteinDistance(q, candidate.lowercase())
            if (d < bestDist) {
                bestDist = d
                best = candidate
            }
        }
        return if (best != null && bestDist <= max(3, q.length / 2 + 2)) best else null
    }

    private fun levenshteinDistance(a: String, b: String): Int {
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        var prev = IntArray(b.length + 1) { it }
        var curr = IntArray(b.length + 1)
        for (i in 1..a.length) {
            curr[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                curr[j] = min(min(prev[j] + 1, curr[j - 1] + 1), prev[j - 1] + cost)
            }
            val tmp = prev
            prev = curr
            curr = tmp
        }
        return prev[b.length]
    }

    private fun matchingClose(s: String, openIdx: Int): Int {
        val openCh = s[openIdx]
        val closeCh = when (openCh) {
            '(' -> ')'
            '[' -> ']'
            '{' -> '}'
            else -> return -1
        }
        var depth = 0
        var inSingle = false
        var inDouble = false
        for (i in openIdx until s.length) {
            val c = s[i]
            if (c == '\'' && !inDouble) inSingle = !inSingle
            else if (c == '"' && !inSingle) inDouble = !inDouble
            else if (!inSingle && !inDouble) {
                if (c == openCh) depth++
                else if (c == closeCh) {
                    depth--
                    if (depth == 0) return i
                }
            }
        }
        return -1
    }

    private fun isSingleStringLiteral(s: String): Boolean {
        val quote = s.first()
        var escaped = false
        for (i in 1 until s.length - 1) {
            val c = s[i]
            if (escaped) {
                escaped = false
            } else if (c == '\\') {
                escaped = true
            } else if (c == quote) {
                return false
            }
        }
        return true
    }

    private fun unescapeString(raw: String): String {
        val sb = StringBuilder(raw.length)
        var i = 0
        while (i < raw.length) {
            val c = raw[i]
            if (c == '\\' && i + 1 < raw.length) {
                when (val n = raw[i + 1]) {
                    'n' -> sb.append('\n')
                    't' -> sb.append('\t')
                    '\\' -> sb.append('\\')
                    '\'' -> sb.append('\'')
                    '"' -> sb.append('"')
                    else -> sb.append(n)
                }
                i += 2
            } else {
                sb.append(c)
                i++
            }
        }
        return sb.toString()
    }

    private fun findTopLevelOperator(s: String, op: String, rightToLeft: Boolean): Int {
        var depth = 0
        var inSingle = false
        var inDouble = false
        var found = -1
        for (i in 0..(s.length - op.length)) {
            val c = s[i]
            if (c == '\'' && !inDouble) inSingle = !inSingle
            else if (c == '"' && !inSingle) inDouble = !inDouble
            else if (!inSingle && !inDouble) {
                when (c) {
                    '(', '[', '{' -> depth++
                    ')', ']', '}' -> depth--
                }
                if (depth == 0 && s.startsWith(op, i)) {
                    val prev = if (i > 0) s[i - 1] else ' '
                    val after = if (i + op.length < s.length) s[i + op.length] else ' '
                    val isPartOfLonger = (op == "<" || op == ">") && after == '=' ||
                        (op == "*" && (prev == '*' || after == '*')) ||
                        (op == "|" && (prev == '|' || after == '|' || after == '='))
                    if (!isPartOfLonger) {
                        found = i
                        if (!rightToLeft) return found
                    }
                }
            }
        }
        return found
    }

    private fun findTopLevelAddSub(s: String): Pair<Int, Char>? {
        var depth = 0
        var inSingle = false
        var inDouble = false
        var lastPos = -1
        var lastOp = '+'
        for (i in s.indices) {
            val c = s[i]
            if (c == '\'' && !inDouble) inSingle = !inSingle
            else if (c == '"' && !inSingle) inDouble = !inDouble
            else if (!inSingle && !inDouble) {
                when (c) {
                    '(', '[', '{' -> depth++
                    ')', ']', '}' -> depth--
                    '+', '-' -> if (depth == 0 && i > 0) {
                        val prevNonWs = s.substring(0, i).trimEnd().lastOrNull()
                        val isUnary = prevNonWs == null || prevNonWs in charArrayOf('+', '-', '*', '/', '%', '(', '[', ',', '=', '<', '>', '!', 'e', 'E')
                        if (!isUnary) {
                            lastPos = i
                            lastOp = c
                        }
                    }
                }
            }
        }
        return if (lastPos > 0) lastPos to lastOp else null
    }

    private fun findTopLevelMulDiv(s: String): Pair<Int, String>? {
        var depth = 0
        var inSingle = false
        var inDouble = false
        var lastPos = -1
        var lastOp = ""
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\'' && !inDouble) inSingle = !inSingle
            else if (c == '"' && !inSingle) inDouble = !inDouble
            else if (!inSingle && !inDouble) {
                when (c) {
                    '(', '[', '{' -> depth++
                    ')', ']', '}' -> depth--
                    '*' -> if (depth == 0) {
                        if (i + 1 < s.length && s[i + 1] == '*') {
                            i += 2
                            continue
                        }
                        lastPos = i
                        lastOp = "*"
                    }
                    '/' -> if (depth == 0) {
                        if (i + 1 < s.length && s[i + 1] == '/') {
                            lastPos = i
                            lastOp = "//"
                            i += 2
                            continue
                        }
                        lastPos = i
                        lastOp = "/"
                    }
                    '%' -> if (depth == 0) {
                        lastPos = i
                        lastOp = "%"
                    }
                }
            }
            i++
        }
        return if (lastPos > 0) lastPos to lastOp else null
    }

    private fun evalComparison(op: String, l: Any?, r: Any?, lineNo: Int): Boolean {
        if (op == "==" || op == "!=") {
            val eq = if (l is Number && r is Number) l.toDouble() == r.toDouble() else l == r
            return if (op == "==") eq else !eq
        }
        val ld = toDouble(l, lineNo)
        val rd = toDouble(r, lineNo)
        return when (op) {
            "<" -> ld < rd
            "<=" -> ld <= rd
            ">" -> ld > rd
            ">=" -> ld >= rd
            else -> false
        }
    }

    private fun toDouble(v: Any?, lineNo: Int): Double = when (v) {
        is Double -> if (v.isFinite()) v else 0.0
        is Float -> if (v.isFinite()) v.toDouble() else 0.0
        is Long -> v.toDouble()
        is Int -> v.toDouble()
        is Boolean -> if (v) 1.0 else 0.0
        is String -> v.toDoubleOrNull()
            ?: throw ScriptAbortException("ValueError at line $lineNo: cannot convert '$v' to float")
        else -> throw ScriptAbortException("TypeError at line $lineNo: expected number")
    }

    private fun toLong(v: Any?, lineNo: Int): Long = when (v) {
        is Long -> v
        is Int -> v.toLong()
        is Double -> v.toLong()
        is Float -> v.toLong()
        is Boolean -> if (v) 1L else 0L
        is String -> v.toLongOrNull()
            ?: throw ScriptAbortException("ValueError at line $lineNo: cannot convert '$v' to int")
        else -> throw ScriptAbortException("TypeError at line $lineNo: expected int")
    }

    private fun toBool(v: Any?): Boolean = when (v) {
        null -> false
        is Boolean -> v
        is Long -> v != 0L
        is Int -> v != 0
        is Double -> v != 0.0
        is String -> v.isNotEmpty()
        is List<*> -> v.isNotEmpty()
        else -> true
    }

    private fun formatPythonValue(v: Any?): String = when (v) {
        null -> "None"
        is FallbackNodeHandle -> v.name
        is Boolean -> if (v) "True" else "False"
        is Double -> if (v == floor(v) && abs(v) < 1e12) v.toLong().toString() else "%.4f".format(v).trimEnd('0').trimEnd('.')
        else -> v.toString()
    }
}
