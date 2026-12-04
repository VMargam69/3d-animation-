package com.example.engine.scripting

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToLong
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

data class PythonExecutionResult(
    val ok: Boolean,
    val error: String = "",
    val logs: List<String> = emptyList(),
    val commands: List<JSONObject> = emptyList(),
    val elapsedMs: Long = 0L,
    val usedNativePocketPy: Boolean = false
)

/**
 * Sandboxed JNI bridge to PocketPy v2.1.6 (`libdraftrig_native.so`) with a deterministic
 * pure-Kotlin fallback interpreter for JVM Robolectric unit tests when `.so` is absent.
 */
object NativePythonBridge {

    const val MAX_SCRIPT_COMMANDS: Int = 500
    const val DEFAULT_TIMEOUT_MS: Long = 2000L

    private const val MAX_LOG_LINES = 200
    private const val MAX_FALLBACK_STEPS = 50_000

    val isPocketPyAvailable: Boolean = try {
        System.loadLibrary("draftrig_native")
        true
    } catch (_: Throwable) {
        false
    }

    @JvmStatic
    private external fun nativeExecuteDraftRigPython(
        sourceUtf8: ByteArray,
        maxCommands: Int,
        timeoutMs: Long
    ): ByteArray

    fun execute(
        sourceCode: String,
        maxCommands: Int = MAX_SCRIPT_COMMANDS,
        timeoutMs: Long = DEFAULT_TIMEOUT_MS
    ): PythonExecutionResult {
        val safeMax = maxCommands.coerceIn(1, MAX_SCRIPT_COMMANDS)
        val safeTimeout = timeoutMs.coerceIn(50L, 5000L)
        if (sourceCode.isBlank()) {
            return PythonExecutionResult(
                ok = false,
                error = "Script is empty. Enter Python code or tap a template.",
                usedNativePocketPy = isPocketPyAvailable
            )
        }

        if (isPocketPyAvailable) {
            try {
                val rawBytes = nativeExecuteDraftRigPython(
                    sourceCode.toByteArray(Charsets.UTF_8),
                    safeMax,
                    safeTimeout
                )
                return parseNativeJsonResponse(String(rawBytes, Charsets.UTF_8))
            } catch (_: UnsatisfiedLinkError) {
                // Fall back cleanly on JVM or partial native linkage
            } catch (t: Throwable) {
                return PythonExecutionResult(
                    ok = false,
                    error = t.message ?: "Native PocketPy execution failed",
                    usedNativePocketPy = true
                )
            }
        }
        return evaluateKotlinFallback(sourceCode, safeMax, safeTimeout)
    }

    private fun parseNativeJsonResponse(rawJson: String): PythonExecutionResult {
        val root = JSONObject(rawJson)
        val ok = root.optBoolean("ok", false)
        val error = root.optString("error", "")
        val elapsedMs = root.optLong("elapsedMs", 0L)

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

        return PythonExecutionResult(
            ok = ok,
            error = error,
            logs = logs,
            commands = if (ok) commands else emptyList(),
            elapsedMs = elapsedMs,
            usedNativePocketPy = true
        )
    }

    // ---------- Pure-Kotlin Deterministic Fallback Interpreter (JVM Tests) ----------

    private data class LogicalLine(val lineNo: Int, val indent: Int, val text: String)

    private class ScriptAbortException(message: String) : RuntimeException(message)

    private class FallbackEnv(
        val maxCommands: Int,
        val deadlineNs: Long
    ) {
        val vars = LinkedHashMap<String, Any?>()
        val logs = ArrayList<String>()
        val commands = ArrayList<JSONObject>()
        var steps = 0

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
        timeoutMs: Long = DEFAULT_TIMEOUT_MS
    ): PythonExecutionResult {
        val startNs = System.nanoTime()
        val deadlineNs = startNs + timeoutMs * 1_000_000L
        val env = FallbackEnv(maxCommands = maxCommands, deadlineNs = deadlineNs)

        return try {
            val lines = tokenizeLogicalLines(sourceCode)
            execBlock(lines, 0, lines.size, env)
            val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(0L)
            PythonExecutionResult(
                ok = true,
                logs = env.logs,
                commands = env.commands,
                elapsedMs = elapsedMs,
                usedNativePocketPy = false
            )
        } catch (e: ScriptAbortException) {
            val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(0L)
            PythonExecutionResult(
                ok = false,
                error = e.message ?: "Script error",
                logs = env.logs,
                commands = emptyList(),
                elapsedMs = elapsedMs,
                usedNativePocketPy = false
            )
        } catch (t: Throwable) {
            val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(0L)
            PythonExecutionResult(
                ok = false,
                error = t.message ?: "Syntax or runtime error",
                logs = env.logs,
                commands = emptyList(),
                elapsedMs = elapsedMs,
                usedNativePocketPy = false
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
                        if (m != "dpy" && m != "math") {
                            throw ScriptAbortException("ImportError at line ${line.lineNo}: module '$m' is disabled in DraftRig sandbox")
                        }
                    }
                    idx++
                }

                stmt.startsWith("from ") -> {
                    val mod = stmt.removePrefix("from ").substringBefore(" import ").trim()
                    if (mod != "dpy" && mod != "math") {
                        throw ScriptAbortException("ImportError at line ${line.lineNo}: module '$mod' is disabled in DraftRig sandbox")
                    }
                    idx++
                }

                stmt.startsWith("for ") && stmt.endsWith(":") -> {
                    val header = stmt.removePrefix("for ").removeSuffix(":").trim()
                    val inPos = header.indexOf(" in ")
                    if (inPos <= 0) throw ScriptAbortException("SyntaxError at line ${line.lineNo}: invalid for loop")
                    val varName = header.substring(0, inPos).trim()
                    val iterExpr = header.substring(inPos + 4).trim()
                    val bodyStart = idx + 1
                    val bodyEnd = findBlockEnd(lines, bodyStart, line.indent)
                    val iterable = evalIterable(iterExpr, env, line.lineNo)
                    for (item in iterable) {
                        env.tick()
                        env.vars[varName] = item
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

                else -> {
                    val assignIdx = findTopLevelAssignment(stmt)
                    if (assignIdx > 0) {
                        val lhs = stmt.substring(0, assignIdx).trim()
                        val rhs = stmt.substring(assignIdx + 1).trim()
                        if (!lhs.matches(Regex("[A-Za-z_][A-Za-z0-9_]*"))) {
                            throw ScriptAbortException("SyntaxError at line ${line.lineNo}: invalid assignment target '$lhs'")
                        }
                        env.vars[lhs] = evalExpr(rhs, env, line.lineNo)
                    } else {
                        evalExpr(stmt, env, line.lineNo)
                    }
                    idx++
                }
            }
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

        // Comparisons (lowest precedence)
        for (op in listOf("==", "!=", "<=", ">=", "<", ">")) {
            val pos = findTopLevelOperator(s, op, rightToLeft = false)
            if (pos > 0) {
                val l = evalExpr(s.substring(0, pos), env, lineNo)
                val r = evalExpr(s.substring(pos + op.length), env, lineNo)
                return evalComparison(op, l, r, lineNo)
            }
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
        }
        if (env.vars.containsKey(s)) return env.vars[s]

        throw ScriptAbortException("NameError at line $lineNo: name '$s' is not defined")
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

    private fun evalCall(fnName: String, argText: String, env: FallbackEnv, lineNo: Int): Any? {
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
            "round" -> return toDouble(posArgs.firstOrNull(), lineNo).roundToLong()
            "int" -> return toLong(posArgs.firstOrNull(), lineNo)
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

        if (fnName.startsWith("dpy.")) {
            val op = fnName.removePrefix("dpy.")
            return evalDpyCommand(op, posArgs, kwArgs, env, lineNo)
        }

        throw ScriptAbortException("NameError at line $lineNo: unknown function '$fnName'")
    }

    private fun evalDpyCommand(
        op: String,
        pos: List<Any?>,
        kw: Map<String, Any?>,
        env: FallbackEnv,
        lineNo: Int
    ): Any? {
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
                cmd.put("name", name)
                    .put("x", numArg(1, "x", 0.0))
                    .put("y", numArg(2, "y", 2.0))
                    .put("z", numArg(3, "z", 6.0))
                    .put("fov", numArg(4, "fov", 45.0))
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
                cmd.put("name", strArg(0, "name", ""))
                    .put("sx", numArg(1, "sx", 1.0))
                    .put("sy", numArg(2, "sy", 1.0))
                    .put("sz", numArg(3, "sz", 1.0))
            }
            "delete" -> {
                cmd.put("name", strArg(0, "name", ""))
            }
            "set_material" -> {
                cmd.put("name", strArg(0, "name", ""))
                    .put("color", strArg(1, "color", "#38BDF8"))
                    .put("metallic", numArg(2, "metallic", 0.1))
                    .put("roughness", numArg(3, "roughness", 0.45))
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
                cmd.put("camName", strArg(0, "camName", ""))
                    .put("targetName", strArg(1, "targetName", ""))
                    .put("follow", boolArg(2, "follow", false))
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
            else -> throw ScriptAbortException("AttributeError at line $lineNo: module 'dpy' has no function '$op'")
        }

        env.pushCommand(cmd)
        return retVal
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
                        (op == "*" && (prev == '*' || after == '*'))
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
        is Boolean -> if (v) "True" else "False"
        is Double -> if (v == floor(v) && abs(v) < 1e12) v.toLong().toString() else "%.4f".format(v).trimEnd('0').trimEnd('.')
        else -> v.toString()
    }
}
