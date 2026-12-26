package com.example.engine.scripting

/**
 * Pure-JVM parity fallback mirror of `draftrig_py_transpiler.cpp` (used ONLY in headless JVM /
 * Robolectric unit tests when `libdraftrig_native.so` cannot load).
 *
 * On Android devices, BOTH Dry-Run and Live Run route exclusively through the C++17 native
 * transpiler (`nativeExecuteDraftRigPythonWithActive` / `nativeTranspileDraftRigPython`) so
 * scripts are never double-rewritten and Source Line Maps remain 100% exact.
 */
object PythonJvmTranspilerParity {

    private data class TrackedLine(val text: String, val origLine: Int)

    private val genCallNames = setOf(
        "sum", "any", "all", "min", "max", "join", "tuple", "set", "list", "sorted", "len"
    )

    private val lruLock = Any()
    private val lruCache = object : LinkedHashMap<String, PythonTranspileResult>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, PythonTranspileResult>?): Boolean =
            size > 16
    }

    fun clearCache() {
        synchronized(lruLock) { lruCache.clear() }
    }

    fun transpileCached(rawSource: String): PythonTranspileResult {
        val t0 = System.nanoTime()
        synchronized(lruLock) {
            val hit = lruCache[rawSource]
            if (hit != null) {
                val us = ((System.nanoTime() - t0) / 1000L).coerceAtLeast(0L)
                return hit.copy(cacheHit = true, elapsedUs = us)
            }
        }
        val fresh = transpile(rawSource)
        synchronized(lruLock) { lruCache[rawSource] = fresh }
        return fresh
    }

    fun transpile(rawSource: String): PythonTranspileResult {
        val t0 = System.nanoTime()
        if (rawSource.isEmpty()) return PythonTranspileResult(code = "")

        val warnings = ArrayList<PythonTranspileWarning>()
        // Pass 0 (Rewrite 11): normalize CRLF, tabs -> 4 spaces (outside strings), raw escaped quotes, continuations
        var lines = normalizeLines(rawSource)

        // Pass 1 (Rewrites 9, 7, 10, 3 + comprehension unpack)
        var tq = '\u0000'
        lines = lines.map { tl ->
            if (tq != '\u0000') {
                tq = advanceTripleQuote(tl.text, tq)
                tl
            } else {
                var s = tl.text
                // Rewrite 12: Implicit adjacent string literal concatenation
                s = rewriteImplicitStringConcatInLine(s)
                if (s.contains('=') && (s.contains("f\"") || s.contains("f'") || s.contains("F\"") || s.contains("F'"))) {
                    s = rewriteDebugFStrings(s)
                }
                if (s.contains("match")) {
                    s = renameMatchVariable(s)
                }
                s = rewriteBoolArithAndBytesRepeat(s)
                if (s.contains("for")) {
                    s = rewriteGeneratorCalls(s)
                }
                tq = advanceTripleQuote(s, tq)
                TrackedLine(s, tl.origLine)
            }
        }

        // Pass 2 (Rewrites 1 & 2): required def params callable by keyword + non-literal defaults
        lines = rewriteDefParamsAndDefaults(lines)

        // Pass 3 (Rewrite 5): simple walrus operator
        lines = rewriteWalrus(lines)

        // Pass 4 (Rewrite 6): middle star unpacking & nested tuple unpacking
        lines = rewriteStarsAndNestedTuples(lines)

        // Pass 5 (Rewrite 8): with early-exit safety
        lines = rewriteWithBlocks(lines)

        // Pass 6 (Rewrite 4): try/except/else/finally + nested try/finally early-return warning
        lines = rewriteTryElseFinally(lines, 0, warnings)

        val sb = StringBuilder()
        val lineMap = ArrayList<Int>(lines.size)
        for (idx in lines.indices) {
            if (idx > 0) sb.append('\n')
            sb.append(lines[idx].text)
            lineMap.add(lines[idx].origLine)
        }
        val elapsedUs = ((System.nanoTime() - t0) / 1000L).coerceAtLeast(0L)
        return PythonTranspileResult(
            code = sb.toString(),
            lineMap = lineMap,
            warnings = warnings,
            cacheHit = false,
            elapsedUs = elapsedUs
        )
    }

    private fun isIdentStart(c: Char): Boolean = c.isLetter() || c == '_'
    private fun isIdentChar(c: Char): Boolean = c.isLetterOrDigit() || c == '_'

    private fun leadingIndent(line: String): String {
        var i = 0
        while (i < line.length && (line[i] == ' ' || line[i] == '\t')) i++
        return line.substring(0, i)
    }

    private fun isBlankOrComment(line: String): Boolean {
        val t = line.trimStart(' ', '\t')
        return t.isEmpty() || t.startsWith("#")
    }

    private fun matchKeyword(s: String, pos: Int, kw: String): Boolean {
        if (pos < 0 || pos + kw.length > s.length) return false
        if (!s.regionMatches(pos, kw, 0, kw.length)) return false
        if (pos > 0 && isIdentChar(s[pos - 1])) return false
        if (pos + kw.length < s.length && isIdentChar(s[pos + kw.length])) return false
        return true
    }

    private fun skipString(s: String, start: Int): Int {
        var q = start
        if (q < s.length && s[q].lowercaseChar() in charArrayOf('f', 'r', 'b', 'u')) {
            if (q + 1 < s.length && (s[q + 1] == '\'' || s[q + 1] == '"')) q += 1
            else if (q + 2 < s.length && s[q + 1].lowercaseChar() in charArrayOf('f', 'r', 'b') &&
                (s[q + 2] == '\'' || s[q + 2] == '"')
            ) q += 2
            else return -1
        }
        if (q >= s.length || (s[q] != '\'' && s[q] != '"')) return -1
        val qc = s[q]
        val triple = q + 2 < s.length && s[q + 1] == qc && s[q + 2] == qc
        var i = q + if (triple) 3 else 1
        while (i < s.length) {
            if (s[i] == '\\') {
                i += 2
                continue
            }
            if (triple) {
                if (s[i] == qc && i + 2 < s.length && s[i + 1] == qc && s[i + 2] == qc) return i + 3
            } else {
                if (s[i] == qc) return i + 1
                if (s[i] == '\n') return i
            }
            i++
        }
        return s.length
    }

    private fun advanceTripleQuote(line: String, initTq: Char): Char {
        var tq = initTq
        var i = 0
        while (i < line.length) {
            if (tq != '\u0000') {
                if (line[i] == '\\') {
                    i += 2
                    continue
                }
                if (line[i] == tq && i + 2 < line.length && line[i + 1] == tq && line[i + 2] == tq) {
                    tq = '\u0000'
                    i += 3
                    continue
                }
                i++
                continue
            }
            if (line[i] == '#') return '\u0000'
            val qStart = i
            val end = if ((line[i] == '\'' || line[i] == '"') ||
                (line[i].lowercaseChar() in charArrayOf('f', 'r', 'b', 'u') && (i == 0 || !isIdentChar(line[i - 1])))
            ) skipString(line, qStart) else -1
            if (end > qStart) {
                // Check if triple-quoted and unclosed on this line
                var qPos = qStart
                while (qPos < end && line[qPos] != '\'' && line[qPos] != '"') qPos++
                if (qPos + 2 < line.length && line[qPos + 1] == line[qPos] && line[qPos + 2] == line[qPos]) {
                    val qc = line[qPos]
                    val closed = end >= qPos + 6 &&
                        line[end - 1] == qc && line[end - 2] == qc && line[end - 3] == qc
                    if (!closed) return qc
                }
                i = end
                continue
            }
            i++
        }
        return tq
    }

    private fun stripComment(line: String): String {
        var i = 0
        while (i < line.length) {
            if (line[i] == '#') return line.substring(0, i)
            val end = if (line[i] == '\'' || line[i] == '"' ||
                (line[i].lowercaseChar() in charArrayOf('f', 'r', 'b', 'u') && (i == 0 || !isIdentChar(line[i - 1])))
            ) skipString(line, i) else -1
            if (end > i) {
                i = end
                continue
            }
            i++
        }
        return line
    }

    private fun bracketDelta(line: String): Int {
        var delta = 0
        var i = 0
        while (i < line.length) {
            if (line[i] == '#') break
            val end = if (line[i] == '\'' || line[i] == '"' ||
                (line[i].lowercaseChar() in charArrayOf('f', 'r', 'b', 'u') && (i == 0 || !isIdentChar(line[i - 1])))
            ) skipString(line, i) else -1
            if (end > i) {
                i = end
                continue
            }
            when (line[i]) {
                '(', '[', '{' -> delta++
                ')', ']', '}' -> delta--
            }
            i++
        }
        return delta
    }

    private fun normalizeLines(rawSource: String): List<TrackedLine> {
        val raw = rawSource.replace("\r\n", "\n").replace('\r', '\n').split('\n')
        val clean = ArrayList<TrackedLine>(raw.size)
        var tq = '\u0000'
        for (idx in raw.indices) {
            val orig = idx + 1
            val line = raw[idx]
            if (tq != '\u0000') {
                clean.add(TrackedLine(line, orig))
                tq = advanceTripleQuote(line, tq)
                continue
            }
            val ind = leadingIndent(line).replace("\t", "    ")
            val body = fixRawStringEscapedQuotes(line.substring(leadingIndent(line).length))
            val fixed = ind + body
            clean.add(TrackedLine(fixed, orig))
            tq = advanceTripleQuote(fixed, tq)
        }

        // Join explicit `\` continuations and implicit multi-line `() [] {}` lines
        val joined = ArrayList<TrackedLine>(clean.size)
        tq = '\u0000'
        var i = 0
        while (i < clean.size) {
            if (tq != '\u0000') {
                joined.add(clean[i])
                tq = advanceTripleQuote(clean[i].text, tq)
                i++
                continue
            }
            val startLine = clean[i].origLine
            var acc = clean[i].text
            val nextTq = advanceTripleQuote(acc, '\u0000')
            if (nextTq != '\u0000') {
                joined.add(clean[i])
                tq = nextTq
                i++
                continue
            }
            var depth = bracketDelta(acc)
            while ((depth > 0 || stripComment(acc).trimEnd().endsWith("\\")) && i + 1 < clean.size) {
                var noCmt = stripComment(acc)
                if (noCmt.trimEnd().endsWith("\\")) {
                    noCmt = noCmt.trimEnd().dropLast(1)
                }
                i++
                val nxt = stripComment(clean[i].text).trim()
                acc = if (nxt.isNotEmpty()) "$noCmt $nxt" else noCmt
                depth += bracketDelta(clean[i].text)
            }
            joined.add(TrackedLine(acc, startLine))
            i++
        }
        return joined
    }

    private fun fixRawStringEscapedQuotes(line: String): String {
        if (!line.contains("r\"") && !line.contains("r'") && !line.contains("R\"") && !line.contains("R'")) {
            return line
        }
        val sb = StringBuilder(line.length)
        var i = 0
        while (i < line.length) {
            if (line[i] == '#') {
                sb.append(line.substring(i))
                break
            }
            if ((line[i] == 'r' || line[i] == 'R') && (i == 0 || !isIdentChar(line[i - 1])) &&
                i + 1 < line.length && (line[i + 1] == '"' || line[i + 1] == '\'')
            ) {
                val end = skipString(line, i)
                val qc = line[i + 1]
                val triple = i + 3 < line.length && line[i + 2] == qc && line[i + 3] == qc
                if (!triple && end > i + 2) {
                    val inner = line.substring(i + 2, end - 1)
                    if (inner.contains("\\$qc")) {
                        sb.append(qc)
                        var k = 0
                        while (k < inner.length) {
                            if (inner[k] == '\\' && k + 1 < inner.length && inner[k + 1] == qc) {
                                sb.append("\\\\\\").append(qc)
                                k += 2
                            } else if (inner[k] == '\\') {
                                sb.append("\\\\")
                                k++
                            } else {
                                sb.append(inner[k])
                                k++
                            }
                        }
                        sb.append(qc)
                        i = end
                        continue
                    }
                }
                if (end > i) {
                    sb.append(line, i, end)
                    i = end
                    continue
                }
            }
            sb.append(line[i])
            i++
        }
        return sb.toString()
    }

    private data class StringTokenMatch(
        val prefixStart: Int,
        val quotePos: Int,
        val quoteChar: Char,
        val isTriple: Boolean,
        val isBytes: Boolean
    )

    private fun isStringPrefixChar(c: Char): Boolean {
        val lc = c.lowercaseChar()
        return lc == 'r' || lc == 'u' || lc == 'f' || lc == 'b'
    }

    private fun isValidTwoCharStringPrefix(a: Char, b: Char): Boolean {
        val la = a.lowercaseChar()
        val lb = b.lowercaseChar()
        return (la == 'r' && lb == 'f') || (la == 'f' && lb == 'r') ||
            (la == 'r' && lb == 'b') || (la == 'b' && lb == 'r')
    }

    private fun matchStringToken(s: String, pos: Int): StringTokenMatch? {
        val n = s.length
        if (pos < 0 || pos >= n) return null
        val q: Int
        val isBytes: Boolean
        val ch = s[pos]
        if (ch == '\'' || ch == '"') {
            q = pos
            isBytes = false
        } else if (isStringPrefixChar(ch) && (pos == 0 || !isIdentChar(s[pos - 1]))) {
            if (pos + 1 < n && (s[pos + 1] == '\'' || s[pos + 1] == '"')) {
                isBytes = ch.lowercaseChar() == 'b'
                q = pos + 1
            } else if (pos + 2 < n && isValidTwoCharStringPrefix(ch, s[pos + 1]) &&
                (s[pos + 2] == '\'' || s[pos + 2] == '"')
            ) {
                val la = ch.lowercaseChar()
                val lb = s[pos + 1].lowercaseChar()
                isBytes = (la == 'b' || lb == 'b')
                q = pos + 2
            } else {
                return null
            }
        } else {
            return null
        }
        val qc = s[q]
        val triple = q + 2 < n && s[q + 1] == qc && s[q + 2] == qc
        return StringTokenMatch(
            prefixStart = pos,
            quotePos = q,
            quoteChar = qc,
            isTriple = triple,
            isBytes = isBytes
        )
    }

    private fun skipMatchedString(s: String, sm: StringTokenMatch): Int {
        val n = s.length
        var i = sm.quotePos + if (sm.isTriple) 3 else 1
        while (i < n) {
            val c = s[i]
            if (c == '\\') {
                i += if (i + 1 < n) 2 else 1
                continue
            }
            if (sm.isTriple) {
                if (c == sm.quoteChar && i + 2 < n && s[i + 1] == sm.quoteChar && s[i + 2] == sm.quoteChar) {
                    return i + 3
                }
            } else {
                if (c == sm.quoteChar) return i + 1
                if (c == '\n') return i
            }
            i++
        }
        return n
    }

    private fun isStringLiteralClosed(s: String, sm: StringTokenMatch, endStr: Int): Boolean {
        if (sm.isTriple) {
            if (endStr < sm.quotePos + 6) return false
            if (s[endStr - 1] != sm.quoteChar ||
                s[endStr - 2] != sm.quoteChar ||
                s[endStr - 3] != sm.quoteChar
            ) {
                return false
            }
            var bs = 0
            var k = endStr - 3
            while (k > sm.quotePos + 3 && s[k - 1] == '\\') {
                bs++
                k--
            }
            return bs % 2 == 0
        }
        if (endStr < sm.quotePos + 2) return false
        if (s[endStr - 1] != sm.quoteChar) return false
        var bs = 0
        var k = endStr - 1
        while (k > sm.quotePos + 1 && s[k - 1] == '\\') {
            bs++
            k--
        }
        return bs % 2 == 0
    }

    // Rewrite 12: Implicit adjacent string literal concatenation (1:1 parity with draftrig_py_transpiler.cpp)
    private fun rewriteImplicitStringConcatInLine(line: String): String {
        if (!line.contains('\'') && !line.contains('"')) return line

        val n = line.length
        val out = StringBuilder(n + 16)
        var changed = false
        var i = 0

        while (i < n) {
            if (line[i] == '#') {
                out.append(line, i, n)
                break
            }

            val sm0 = matchStringToken(line, i)
            if (sm0 == null) {
                out.append(line[i])
                i++
                continue
            }

            val end0 = skipMatchedString(line, sm0)
            if (!isStringLiteralClosed(line, sm0, end0)) {
                out.append(line, i, n)
                break
            }

            val run = ArrayList<Pair<Int, Int>>(4)
            run.add(i to end0)
            val baseIsBytes = sm0.isBytes
            var cur = end0
            var hitUnclosedNext = false
            var unclosedStart = 0

            while (cur < n) {
                var peek = cur
                while (peek < n && (line[peek] == ' ' || line[peek] == '\t')) {
                    peek++
                }
                if (peek >= n || line[peek] == '#') break
                val smK = matchStringToken(line, peek) ?: break
                if (smK.isBytes != baseIsBytes) break
                val endK = skipMatchedString(line, smK)
                if (!isStringLiteralClosed(line, smK, endK)) {
                    hitUnclosedNext = true
                    unclosedStart = peek
                    break
                }
                run.add(peek to endK)
                cur = endK
            }

            if (run.size >= 2) {
                changed = true
                out.append('(')
                for (r in run.indices) {
                    if (r > 0) out.append(" + ")
                    out.append(line, run[r].first, run[r].second)
                }
                out.append(')')
            } else {
                out.append(line, run[0].first, run[0].second)
            }

            if (hitUnclosedNext) {
                out.append(line, cur, unclosedStart)
                out.append(line, unclosedStart, n)
                break
            }
            i = cur
        }

        return if (changed) out.toString() else line
    }

    private fun rewriteDebugFStrings(line: String): String {
        val sb = StringBuilder(line.length + 16)
        var i = 0
        while (i < line.length) {
            if (line[i] == '#') {
                sb.append(line.substring(i))
                break
            }
            if ((line[i] == 'f' || line[i] == 'F') && (i == 0 || !isIdentChar(line[i - 1])) &&
                i + 1 < line.length && (line[i + 1] == '"' || line[i + 1] == '\'')
            ) {
                val end = skipString(line, i)
                if (end > i + 2) {
                    val qc = line[i + 1]
                    val triple = i + 3 < line.length && line[i + 2] == qc && line[i + 3] == qc
                    val qLen = if (triple) 3 else 1
                    val contentStart = i + 1 + qLen
                    val contentEnd = (end - qLen).coerceAtLeast(contentStart)
                    sb.append(line, i, contentStart)
                    var j = contentStart
                    while (j < contentEnd) {
                        if (line[j] == '{' && j + 1 < contentEnd && line[j + 1] == '{') {
                            sb.append("{{")
                            j += 2
                            continue
                        }
                        if (line[j] == '{') {
                            var bd = 1
                            var pd = 0
                            var k = j + 1
                            var eqPos = -1
                            var specPos = -1
                            while (k < contentEnd && bd > 0) {
                                val ch = line[k]
                                when {
                                    ch == '(' || ch == '[' -> pd++
                                    ch == ')' || ch == ']' -> if (pd > 0) pd--
                                    ch == '{' -> bd++
                                    ch == '}' -> {
                                        bd--
                                        if (bd == 0) break
                                    }
                                    bd == 1 && pd == 0 && specPos < 0 -> {
                                        if (ch == ':' && !(k + 1 < contentEnd && line[k + 1] == '=')) {
                                            specPos = k
                                        } else if (ch == '!' && k + 1 < contentEnd && line[k + 1] in charArrayOf('r', 's', 'a')) {
                                            specPos = k
                                        } else if (ch == '=') {
                                            val prev = if (k > j + 1) line[k - 1] else ' '
                                            val next = if (k + 1 < contentEnd) line[k + 1] else ' '
                                            if (prev !in charArrayOf('=', '!', '<', '>', ':') && next != '=') {
                                                eqPos = k
                                            }
                                        }
                                    }
                                }
                                k++
                            }
                            if (bd == 0 && eqPos > j) {
                                val checkEnd = if (specPos >= 0) specPos else k
                                val afterEq = line.substring(eqPos + 1, checkEnd)
                                if (afterEq.isBlank()) {
                                    val rawExpr = line.substring(j + 1, eqPos)
                                    val spec = if (specPos >= 0) line.substring(specPos, k) else ""
                                    sb.append(rawExpr).append('=').append(afterEq)
                                        .append('{').append(rawExpr.trim()).append(spec).append('}')
                                    j = k + 1
                                    continue
                                }
                            }
                        }
                        sb.append(line[j])
                        j++
                    }
                    sb.append(line, contentEnd, end)
                    i = end
                    continue
                }
            }
            sb.append(line[i])
            i++
        }
        return sb.toString()
    }

    private fun renameMatchVariable(line: String): String {
        val indentLen = leadingIndent(line).length
        val codeTrim = stripComment(line).trim()
        val isMatchHeader = codeTrim.startsWith("match ") && codeTrim.endsWith(":") &&
            !codeTrim.removePrefix("match").trimStart().startsWith("=")

        val sb = StringBuilder(line.length + 8)
        var i = 0
        while (i < line.length) {
            if (line[i] == '#') {
                sb.append(line.substring(i))
                break
            }
            val strEnd = if (line[i] == '\'' || line[i] == '"' ||
                (line[i].lowercaseChar() in charArrayOf('f', 'r', 'b', 'u') && (i == 0 || !isIdentChar(line[i - 1])))
            ) skipString(line, i) else -1
            if (strEnd > i) {
                sb.append(line, i, strEnd)
                i = strEnd
                continue
            }
            if (isIdentStart(line[i])) {
                val st = i
                i++
                while (i < line.length && isIdentChar(line[i])) i++
                val id = line.substring(st, i)
                if (id == "match") {
                    val prevDot = line.substring(0, st).trimEnd().endsWith(".")
                    if ((isMatchHeader && st == indentLen) || prevDot) {
                        sb.append(id)
                    } else {
                        sb.append("_dpy_match")
                    }
                } else {
                    sb.append(id)
                }
                continue
            }
            sb.append(line[i])
            i++
        }
        return sb.toString()
    }

    private fun rewriteBoolArithAndBytesRepeat(line: String): String {
        if (!line.contains("True") && !line.contains("False") && !line.contains("*")) return line
        val code = stripComment(line)
        val cmt = line.substring(code.length)
        var out = code
        // Literal bytes * n (outside comments; simple safe regex for literal b"..." * expr)
        out = Regex("""(b"[^"\n]*"|b'[^'\n]*')\s*\*\s*([A-Za-z0-9_()+\-]+)""").replace(out) { m ->
            "_dpy_bytes_repeat(${m.groupValues[1]}, ${m.groupValues[2]})"
        }
        // Literal bool arithmetic (`True + 1`, `1 + True`, `False * x`)
        val arithRegex = Regex("""(?<!\w)(True|False)(?!\w)""")
        val sb = StringBuilder(out.length + 16)
        var i = 0
        while (i < out.length) {
            val strEnd = if (out[i] == '\'' || out[i] == '"' ||
                (out[i].lowercaseChar() in charArrayOf('f', 'r', 'b', 'u') && (i == 0 || !isIdentChar(out[i - 1])))
            ) skipString(out, i) else -1
            if (strEnd > i) {
                sb.append(out, i, strEnd)
                i = strEnd
                continue
            }
            if (isIdentStart(out[i])) {
                val st = i
                i++
                while (i < out.length && isIdentChar(out[i])) i++
                val id = out.substring(st, i)
                if (id == "True" || id == "False") {
                    val before = out.substring(0, st).trimEnd()
                    val after = out.substring(i).trimStart()
                    val alreadyInt = before.endsWith("int(") && after.startsWith(")")
                    val arithChars = charArrayOf('+', '-', '*', '/', '%')
                    val prevArith = before.isNotEmpty() && before.last() in arithChars
                    val nextArith = after.isNotEmpty() && after.first() in arithChars
                    if (!alreadyInt && (prevArith || nextArith)) {
                        sb.append("int(").append(id).append(')')
                        continue
                    }
                }
                sb.append(id)
                continue
            }
            sb.append(out[i])
            i++
        }
        return sb.toString() + cmt
    }

    private fun rewriteGeneratorCalls(line: String): String {
        // First apply existing nested comprehension rewrite if needed, then convert `fn(expr for ...)` -> `fn([expr for ...])`
        val afterNested = PythonSyntaxCompatRewriter.rewrite(line)
        val sb = StringBuilder(afterNested.length + 8)
        var i = 0
        while (i < afterNested.length) {
            if (afterNested[i] == '#') {
                sb.append(afterNested.substring(i))
                break
            }
            val strEnd = if (afterNested[i] == '\'' || afterNested[i] == '"' ||
                (afterNested[i].lowercaseChar() in charArrayOf('f', 'r', 'b', 'u') && (i == 0 || !isIdentChar(afterNested[i - 1])))
            ) skipString(afterNested, i) else -1
            if (strEnd > i) {
                sb.append(afterNested, i, strEnd)
                i = strEnd
                continue
            }
            if (afterNested[i] == '(') {
                val close = findMatchingClose(afterNested, i)
                if (close > i) {
                    val inner = afterNested.substring(i + 1, close)
                    if (isTopLevelComprehension(inner)) {
                        val before = afterNested.substring(0, i).trimEnd()
                        val callee = before.takeLastWhile { isIdentChar(it) }
                        if (callee in genCallNames || callee.isNotEmpty()) {
                            sb.append("([").append(inner.trim()).append("])")
                        } else {
                            sb.append('[').append(inner.trim()).append(']')
                        }
                        i = close + 1
                        continue
                    }
                }
            }
            sb.append(afterNested[i])
            i++
        }
        return sb.toString()
    }

    private fun findMatchingClose(s: String, openPos: Int): Int {
        val open = s[openPos]
        val close = when (open) {
            '(' -> ')'
            '[' -> ']'
            '{' -> '}'
            else -> return -1
        }
        var depth = 1
        var i = openPos + 1
        while (i < s.length) {
            val strEnd = if (s[i] == '\'' || s[i] == '"' ||
                (s[i].lowercaseChar() in charArrayOf('f', 'r', 'b', 'u') && (i == 0 || !isIdentChar(s[i - 1])))
            ) skipString(s, i) else -1
            if (strEnd > i) {
                i = strEnd
                continue
            }
            when (s[i]) {
                '(', '[', '{' -> depth++
                ')', ']', '}' -> {
                    depth--
                    if (depth == 0) return if (s[i] == close) i else -1
                }
            }
            i++
        }
        return -1
    }

    private fun isTopLevelComprehension(inner: String): Boolean {
        var depth = 0
        var seenFor = false
        var seenIn = false
        var i = 0
        while (i < inner.length) {
            val strEnd = if (inner[i] == '\'' || inner[i] == '"' ||
                (inner[i].lowercaseChar() in charArrayOf('f', 'r', 'b', 'u') && (i == 0 || !isIdentChar(inner[i - 1])))
            ) skipString(inner, i) else -1
            if (strEnd > i) {
                i = strEnd
                continue
            }
            when (inner[i]) {
                '(', '[', '{' -> depth++
                ')', ']', '}' -> if (depth > 0) depth--
                ',' -> if (depth == 0 && !seenFor) return false
                else -> if (depth == 0) {
                    if (!seenFor && matchKeyword(inner, i, "for")) {
                        seenFor = true
                        i += 3
                        continue
                    }
                    if (seenFor && !seenIn && matchKeyword(inner, i, "in")) {
                        seenIn = true
                        i += 2
                        continue
                    }
                }
            }
            i++
        }
        return seenFor && seenIn
    }

    private fun splitTopLevel(s: String, sep: Char): List<String> {
        val parts = ArrayList<String>()
        var depth = 0
        var start = 0
        var i = 0
        while (i < s.length) {
            val strEnd = if (s[i] == '\'' || s[i] == '"' ||
                (s[i].lowercaseChar() in charArrayOf('f', 'r', 'b', 'u') && (i == 0 || !isIdentChar(s[i - 1])))
            ) skipString(s, i) else -1
            if (strEnd > i) {
                i = strEnd
                continue
            }
            when (s[i]) {
                '(', '[', '{' -> depth++
                ')', ']', '}' -> if (depth > 0) depth--
                sep -> if (depth == 0) {
                    parts.add(s.substring(start, i).trim())
                    start = i + 1
                }
            }
            i++
        }
        parts.add(s.substring(start).trim())
        return parts
    }

    private fun isSafeLiteral(raw: String): Boolean {
        val s = raw.trim()
        if (s in setOf("None", "True", "False", "_DPY_REQ", "_DPY_DEF")) return true
        if (s.toLongOrNull() != null || s.toDoubleOrNull() != null) return true
        if ((s.startsWith("\"") && s.endsWith("\"") && skipString(s, 0) == s.length) ||
            (s.startsWith("'") && s.endsWith("'") && skipString(s, 0) == s.length)
        ) return true
        if (s.startsWith("(") && s.endsWith(")") && findMatchingClose(s, 0) == s.length - 1) {
            val inner = s.substring(1, s.length - 1).trim()
            if (inner.isEmpty()) return true
            return splitTopLevel(inner, ',').filter { it.isNotEmpty() }.all { isSafeLiteral(it) }
        }
        return false
    }

    private fun rewriteDefParamsAndDefaults(lines: List<TrackedLine>): List<TrackedLine> {
        val out = ArrayList<TrackedLine>(lines.size + 16)
        val classStack = ArrayList<Int>()
        var tq = '\u0000'
        for (i in lines.indices) {
            val tl = lines[i]
            if (tq != '\u0000') {
                out.add(tl)
                tq = advanceTripleQuote(tl.text, tq)
                continue
            }
            val nextTq = advanceTripleQuote(tl.text, tq)
            val ind = leadingIndent(tl.text)
            val cs = ind.length
            if (!isBlankOrComment(tl.text)) {
                while (classStack.isNotEmpty() && cs <= classStack.last()) classStack.removeAt(classStack.lastIndex)
                if (matchKeyword(tl.text, cs, "class")) {
                    classStack.add(cs)
                    out.add(tl)
                    tq = nextTq
                    continue
                }
            }
            if (!matchKeyword(tl.text, cs, "def")) {
                out.add(tl)
                tq = nextTq
                continue
            }
            val lparen = tl.text.indexOf('(', cs + 3)
            val rparen = if (lparen > 0) findMatchingClose(tl.text, lparen) else -1
            val colonPos = if (rparen > 0) tl.text.indexOf(':', rparen + 1) else -1
            if (lparen < 0 || rparen < 0 || colonPos < 0) {
                out.add(tl)
                tq = nextTq
                continue
            }
            val funcName = tl.text.substring(cs + 3, lparen).trim()
            val paramsRaw = tl.text.substring(lparen + 1, rparen).trim()
            if (paramsRaw.isEmpty()) {
                out.add(tl)
                tq = nextTq
                continue
            }
            val params = splitTopLevel(paramsRaw, ',').filter { it.isNotEmpty() }
            val rebuilt = ArrayList<String>()
            val checks = ArrayList<String>()
            var modified = false

            for (pIdx in params.indices) {
                val p = params[pIdx]
                if (p == "/" || p == "*" || p.startsWith("*")) {
                    rebuilt.add(p)
                    continue
                }
                val eqIdx = findTopLevelEq(p)
                val nameAndAnn = if (eqIdx >= 0) p.substring(0, eqIdx).trim() else p
                val defExpr = if (eqIdx >= 0) p.substring(eqIdx + 1).trim() else ""
                val paramName = nameAndAnn.substringBefore(':').trim()
                if (pIdx == 0 && (paramName == "self" || paramName == "cls") && (classStack.isNotEmpty() || eqIdx < 0)) {
                    rebuilt.add(p)
                    continue
                }
                if (eqIdx < 0) {
                    rebuilt.add("$nameAndAnn=\"__DPY_REQ_9f8e7d__\"")
                    checks.add("if $paramName == _DPY_REQ: raise TypeError(\"$funcName() missing required argument: '$paramName'\")")
                    modified = true
                } else if (!isSafeLiteral(defExpr)) {
                    rebuilt.add("$nameAndAnn=\"__DPY_DEF_9f8e7d__\"")
                    checks.add("if $paramName == _DPY_DEF: $paramName = $defExpr")
                    modified = true
                } else {
                    rebuilt.add(p)
                }
            }
            if (!modified) {
                out.add(tl)
                tq = nextTq
                continue
            }
            val retAndColon = tl.text.substring(rparen + 1, colonPos + 1)
            val afterColon = tl.text.substring(colonPos + 1)
            val bodyInd = determineBodyIndent(lines, i, ind)
            val header = "${ind}def $funcName(${rebuilt.joinToString(", ")})$retAndColon"
            if (afterColon.trim().isNotEmpty() && !afterColon.trim().startsWith("#")) {
                out.add(TrackedLine(header, tl.origLine))
                for (c in checks) out.add(TrackedLine("$ind    $c", tl.origLine))
                out.add(TrackedLine("$ind    ${afterColon.trim()}", tl.origLine))
            } else {
                out.add(TrackedLine(header + afterColon, tl.origLine))
                for (c in checks) out.add(TrackedLine("$bodyInd$c", tl.origLine))
            }
            tq = nextTq
        }
        return out
    }

    private fun findTopLevelEq(s: String): Int {
        var depth = 0
        var i = 0
        while (i < s.length) {
            val strEnd = if (s[i] == '\'' || s[i] == '"') skipString(s, i) else -1
            if (strEnd > i) {
                i = strEnd
                continue
            }
            when (s[i]) {
                '(', '[', '{' -> depth++
                ')', ']', '}' -> if (depth > 0) depth--
                '=' -> if (depth == 0) return i
            }
            i++
        }
        return -1
    }

    private fun determineBodyIndent(lines: List<TrackedLine>, afterIdx: Int, headerInd: String): String {
        for (j in (afterIdx + 1) until lines.size) {
            if (isBlankOrComment(lines[j].text)) continue
            val cand = leadingIndent(lines[j].text)
            if (cand.length > headerInd.length) return cand
            break
        }
        return "$headerInd    "
    }

    private data class WalrusMatch(
        val openParen: Int,
        val closeParen: Int,
        val varName: String,
        val rhs: String
    )

    private fun findBalancedWalrus(line: String): WalrusMatch? {
        val code = stripComment(line)
        var i = 0
        while (i < code.length) {
            val strEnd = if (code[i] == '\'' || code[i] == '"' ||
                (code[i].lowercaseChar() in charArrayOf('f', 'r', 'b', 'u') && (i == 0 || !isIdentChar(code[i - 1])))
            ) skipString(code, i) else -1
            if (strEnd > i) {
                i = strEnd
                continue
            }
            if (code[i] == '(') {
                val close = findMatchingClose(code, i)
                if (close > i + 4) {
                    val inner = code.substring(i + 1, close)
                    var j = 0
                    while (j < inner.length && inner[j].isWhitespace()) j++
                    val nameStart = j
                    if (j < inner.length && isIdentStart(inner[j])) {
                        while (j < inner.length && isIdentChar(inner[j])) j++
                        val varName = inner.substring(nameStart, j)
                        while (j < inner.length && inner[j].isWhitespace()) j++
                        if (j + 1 < inner.length && inner[j] == ':' && inner[j + 1] == '=') {
                            val rhs = inner.substring(j + 2).trim()
                            if (rhs.isNotEmpty()) {
                                return WalrusMatch(i, close, varName, rhs)
                            }
                        }
                    }
                }
            }
            i++
        }
        return null
    }

    private fun rewriteWalrus(lines: List<TrackedLine>): List<TrackedLine> {
        val out = ArrayList<TrackedLine>(lines.size)
        var tq = '\u0000'
        for (i in lines.indices) {
            val tl = lines[i]
            if (tq != '\u0000') {
                out.add(tl)
                tq = advanceTripleQuote(tl.text, tq)
                continue
            }
            tq = advanceTripleQuote(tl.text, tq)
            if (!tl.text.contains(":=")) {
                out.add(tl)
                continue
            }
            val ind = leadingIndent(tl.text)
            val trimmed = tl.text.trimStart()
            val m = findBalancedWalrus(tl.text)
            if (m != null && trimmed.startsWith("while ") && stripComment(trimmed).trimEnd().endsWith(":")) {
                val replacedLine = tl.text.substring(0, m.openParen) + "(" + m.varName + ")" + tl.text.substring(m.closeParen + 1)
                val cond = stripComment(replacedLine).trimStart().removePrefix("while ").trimEnd().removeSuffix(":").trim()
                val bodyInd = determineBodyIndent(lines, i, ind)
                out.add(TrackedLine("${ind}while True:", tl.origLine))
                out.add(TrackedLine("$bodyInd${m.varName} = ${m.rhs}", tl.origLine))
                out.add(TrackedLine("${bodyInd}if not ($cond): break", tl.origLine))
            } else if (m != null && !trimmed.startsWith("elif ")) {
                val replacedLine = tl.text.substring(0, m.openParen) + "(" + m.varName + ")" + tl.text.substring(m.closeParen + 1)
                out.add(TrackedLine("$ind${m.varName} = ${m.rhs}", tl.origLine))
                out.add(TrackedLine(replacedLine, tl.origLine))
            } else {
                out.add(tl)
            }
        }
        return out
    }

    private fun rewriteStarsAndNestedTuples(lines: List<TrackedLine>): List<TrackedLine> {
        val out = ArrayList<TrackedLine>(lines.size + 8)
        var starCounter = 0
        var tq = '\u0000'
        for (i in lines.indices) {
            val tl = lines[i]
            if (tq != '\u0000') {
                out.add(tl)
                tq = advanceTripleQuote(tl.text, tq)
                continue
            }
            tq = advanceTripleQuote(tl.text, tq)
            val ind = leadingIndent(tl.text)
            val codeOnly = stripComment(tl.text)
            val trimmed = codeOnly.trimStart()
            // Middle/general star unpacking `a, *mid, b = seq`
            val eqPos = findTopLevelEq(trimmed)
            if (eqPos > 0 && !trimmed.startsWith("def ") && !trimmed.startsWith("if ") &&
                !trimmed.startsWith("for ") && !trimmed.startsWith("while ") &&
                trimmed.substring(0, eqPos).contains('*') && !trimmed.substring(0, eqPos).contains('(')
            ) {
                val lhs = trimmed.substring(0, eqPos).trim()
                val rhs = trimmed.substring(eqPos + 1).trim()
                val items = splitTopLevel(lhs, ',').filter { it.isNotEmpty() }
                val starIdx = items.indexOfFirst { it.startsWith("*") }
                if (starIdx >= 0 && items.count { it.startsWith("*") } == 1) {
                    val tmp = "_dpy_st${starCounter++}"
                    val before = starIdx
                    val after = items.size - 1 - starIdx
                    out.add(TrackedLine("$ind$tmp = list($rhs)", tl.origLine))
                    for (k in 0 until before) {
                        out.add(TrackedLine("$ind${items[k]} = $tmp[$k]", tl.origLine))
                    }
                    val starName = items[starIdx].removePrefix("*").trim()
                    if (after == 0) {
                        out.add(TrackedLine("$ind$starName = $tmp[$before:]", tl.origLine))
                    } else {
                        out.add(TrackedLine("$ind$starName = $tmp[$before:len($tmp) - $after]", tl.origLine))
                    }
                    for (k in 0 until after) {
                        val neg = after - k
                        out.add(TrackedLine("$ind${items[before + 1 + k]} = $tmp[-$neg]", tl.origLine))
                    }
                    continue
                }
            }
            // Nested tuple for-loop / standalone assignment via battle-tested rewriter
            val rewritten = PythonSyntaxCompatRewriter.rewrite(tl.text)
            if (rewritten != tl.text) {
                for (sub in rewritten.split('\n')) {
                    out.add(TrackedLine(sub, tl.origLine))
                }
            } else {
                out.add(tl)
            }
        }
        return out
    }

    private fun findBlockEnd(lines: List<TrackedLine>, start: Int, parentIndent: Int): Int {
        var idx = start
        while (idx < lines.size) {
            if (!isBlankOrComment(lines[idx].text) && leadingIndent(lines[idx].text).length <= parentIndent) {
                break
            }
            idx++
        }
        return idx
    }

    private fun rewriteWithBlocks(lines: List<TrackedLine>): List<TrackedLine> {
        val out = ArrayList<TrackedLine>(lines.size)
        var cmCounter = 0
        var tq = '\u0000'
        var i = 0
        while (i < lines.size) {
            val tl = lines[i]
            if (tq != '\u0000') {
                out.add(tl)
                tq = advanceTripleQuote(tl.text, tq)
                i++
                continue
            }
            tq = advanceTripleQuote(tl.text, tq)
            val ind = leadingIndent(tl.text)
            val trimmed = stripComment(tl.text).trim()
            if (trimmed.startsWith("with ") && trimmed.endsWith(":")) {
                val bodySpec = trimmed.removePrefix("with ").removeSuffix(":").trim()
                val asIdx = bodySpec.indexOf(" as ")
                val ctxExpr = if (asIdx > 0) bodySpec.substring(0, asIdx).trim() else bodySpec
                val asVar = if (asIdx > 0) bodySpec.substring(asIdx + 4).trim() else ""
                val blockEnd = findBlockEnd(lines, i + 1, ind.length)
                val body = lines.subList(i + 1, blockEnd)
                val id = cmCounter++
                val cm = "_dpy_cm$id"
                val exited = "_dpy_cm_exited$id"
                out.add(TrackedLine("$ind$cm = $ctxExpr", tl.origLine))
                if (asVar.isNotEmpty()) out.add(TrackedLine("$ind$asVar = $cm.__enter__()", tl.origLine))
                else out.add(TrackedLine("$ind$cm.__enter__()", tl.origLine))
                out.add(TrackedLine("$ind$exited = False", tl.origLine))
                out.add(TrackedLine("${ind}try:", tl.origLine))
                for (bl in body) {
                    val bTrim = bl.text.trimStart()
                    if (bTrim.startsWith("return")) {
                        val bInd = leadingIndent(bl.text)
                        val retVal = bTrim.removePrefix("return").trim()
                        if (retVal.isEmpty()) {
                            out.add(TrackedLine("    $bInd$exited = True", bl.origLine))
                            out.add(TrackedLine("    $bInd$cm.__exit__(None, None, None)", bl.origLine))
                            out.add(TrackedLine("    ${bInd}return", bl.origLine))
                        } else {
                            out.add(TrackedLine("    ${bInd}_dpy_ret$id = $retVal", bl.origLine))
                            out.add(TrackedLine("    $bInd$exited = True", bl.origLine))
                            out.add(TrackedLine("    $bInd$cm.__exit__(None, None, None)", bl.origLine))
                            out.add(TrackedLine("    ${bInd}return _dpy_ret$id", bl.origLine))
                        }
                    } else {
                        out.add(TrackedLine("    ${bl.text}", bl.origLine))
                    }
                }
                out.add(TrackedLine("${ind}except Exception as _dpy_cm_e$id:", tl.origLine))
                out.add(TrackedLine("$ind    $exited = True", tl.origLine))
                out.add(TrackedLine("$ind    if not $cm.__exit__(type(_dpy_cm_e$id), _dpy_cm_e$id, None):", tl.origLine))
                out.add(TrackedLine("$ind        raise", tl.origLine))
                out.add(TrackedLine("${ind}if not $exited:", tl.origLine))
                out.add(TrackedLine("$ind    $cm.__exit__(None, None, None)", tl.origLine))
                i = blockEnd
                continue
            }
            out.add(tl)
            i++
        }
        return out
    }

    private fun rewriteTryElseFinally(
        lines: List<TrackedLine>,
        tryFinallyDepth: Int,
        warnings: MutableList<PythonTranspileWarning>
    ): List<TrackedLine> {
        val out = ArrayList<TrackedLine>(lines.size)
        var tryCounter = 0
        var tq = '\u0000'
        var i = 0
        while (i < lines.size) {
            val tl = lines[i]
            if (tq != '\u0000') {
                out.add(tl)
                tq = advanceTripleQuote(tl.text, tq)
                i++
                continue
            }
            tq = advanceTripleQuote(tl.text, tq)
            val ind = leadingIndent(tl.text)
            val trimmed = stripComment(tl.text).trim()
            if (trimmed != "try:") {
                out.add(tl)
                i++
                continue
            }
            val tryEnd = findBlockEnd(lines, i + 1, ind.length)
            var tryBody = lines.subList(i + 1, tryEnd)
            val excepts = ArrayList<Pair<TrackedLine, List<TrackedLine>>>()
            var elseBody: List<TrackedLine>? = null
            var finallyBody: List<TrackedLine>? = null
            var cursor = tryEnd
            while (cursor < lines.size) {
                var peek = cursor
                while (peek < lines.size && isBlankOrComment(lines[peek].text)) peek++
                if (peek >= lines.size || leadingIndent(lines[peek].text).length != ind.length) break
                val pt = stripComment(lines[peek].text).trim()
                if (elseBody == null && finallyBody == null && pt.startsWith("except")) {
                    val bEnd = findBlockEnd(lines, peek + 1, ind.length)
                    excepts.add(lines[peek] to lines.subList(peek + 1, bEnd))
                    cursor = bEnd
                } else if (elseBody == null && finallyBody == null && pt == "else:") {
                    val bEnd = findBlockEnd(lines, peek + 1, ind.length)
                    elseBody = lines.subList(peek + 1, bEnd)
                    cursor = bEnd
                } else if (finallyBody == null && pt == "finally:") {
                    val bEnd = findBlockEnd(lines, peek + 1, ind.length)
                    finallyBody = lines.subList(peek + 1, bEnd)
                    cursor = bEnd
                    break
                } else {
                    break
                }
            }

            val hasFinally = finallyBody != null
            if (hasFinally && tryFinallyDepth >= 1) {
                val retLine = tryBody.firstOrNull { stripComment(it.text).trim().startsWith("return") }
                if (retLine != null) {
                    warnings.add(
                        PythonTranspileWarning(
                            line = retLine.origLine,
                            code = "NESTED_TRY_FINALLY_RETURN",
                            message = "Nested try/finally with early return at line ${retLine.origLine}: store the return value in a variable and return after the outer finally block to guarantee deterministic cleanup."
                        )
                    )
                }
            }

            val nextDepth = tryFinallyDepth + if (hasFinally) 1 else 0
            tryBody = rewriteTryElseFinally(tryBody, nextDepth, warnings)
            val processedExcepts = excepts.map { (h, b) -> h to rewriteTryElseFinally(b, nextDepth, warnings) }
            val processedElse = elseBody?.let { rewriteTryElseFinally(it, nextDepth, warnings) }
            val processedFin = finallyBody?.let { rewriteTryElseFinally(it, tryFinallyDepth, warnings) }

            if (processedElse == null && processedFin == null) {
                out.add(tl)
                out.addAll(tryBody)
                for ((h, b) in processedExcepts) {
                    out.add(h)
                    out.addAll(b)
                }
                i = cursor
                continue
            }

            val id = tryCounter++
            val okVar = "_dpy_try_ok$id"
            val finDone = "_dpy_fin_done$id"
            if (processedFin != null) out.add(TrackedLine("$ind$finDone = False", tl.origLine))
            if (processedElse != null) out.add(TrackedLine("$ind$okVar = True", tl.origLine))
            out.add(tl)
            out.addAll(tryBody)
            for ((h, b) in processedExcepts) {
                out.add(h)
                if (processedElse != null) out.add(TrackedLine("$ind    $okVar = False", h.origLine))
                out.addAll(b)
            }
            if (processedElse != null) {
                out.add(TrackedLine("${ind}if $okVar:", tl.origLine))
                out.addAll(processedElse)
            }
            if (processedFin != null) {
                out.add(TrackedLine("${ind}if not $finDone:", tl.origLine))
                out.add(TrackedLine("$ind    $finDone = True", tl.origLine))
                for (fl in processedFin) out.add(TrackedLine("$ind    ${fl.text.trimStart()}", fl.origLine))
            }
            i = cursor
        }
        return out
    }
}
