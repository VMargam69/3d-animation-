package com.example.engine.scripting

/**
 * Clean-room PocketPy v2.2.0 compatibility pre-processor (exact parity with C++ `pk_compat_rewriter.hpp`).
 *
 * 1. Pass 1 — Comprehension & Generator Unpack Rewriter:
 *    Rewrites nested tuple/list unpacking inside `[...]`, `{...}`, `{k: v ...}`, and `(...)`
 *    comprehensions (including multi-`for`, `if` filters, multi-level nesting, and f-string `{...}`
 *    interpolations) using unique `_pk_c0..` temp variables with strict negative guards
 *    (never touches plain strings, `#` comments, `.attr` accesses, `kw=val` names, or partial ids).
 * 2. Pass 2 — Iterative Multi-Level `for` Loop & Standalone Assignment Flattener:
 *    Iteratively flattens arbitrarily deep nested tuple/list unpacking in `for` loops
 *    (multi-line, single-line, multi-line iterables, trailing commas, 1-element tuples) and
 *    standalone unpacking assignments (`a, (b, (c, d)) = row`) using unique `_pk_u0..` temp vars.
 */
object PythonSyntaxCompatRewriter {

    private const val MAX_NESTING_DEPTH = 16

    /** Full 11-rule CPython-to-PocketPy transpiler parity with exact Source Line Map & warnings (JVM fallback). */
    fun transpile(source: String): PythonTranspileResult = PythonJvmTranspilerParity.transpile(source)

    /** 16-entry LRU cached variant of [transpile] for pure-JVM parity testing. */
    fun transpileCached(source: String): PythonTranspileResult = PythonJvmTranspilerParity.transpileCached(source)

    private class IntRef(var value: Int)
    private class CharRef(var value: Char)

    private data class UnpackWorkItem(
        val tempName: String,
        val rawGroup: String,
        val depth: Int
    )

    private data class StringMatch(
        val quotePos: Int,
        val quoteChar: Char,
        val isTriple: Boolean,
        val isFString: Boolean
    )

    private data class CompClause(
        val rawTarget: String,
        val rawIter: String,
        val rawFilters: String
    )

    private val STATEMENT_KEYWORDS = setOf(
        "def", "class", "if", "elif", "else", "while", "return", "yield",
        "assert", "raise", "import", "from", "except", "with", "del", "global",
        "nonlocal", "try", "finally", "lambda", "async", "await"
    )

    fun rewrite(source: String): String {
        if (source.isEmpty()) return source

        // Normalize CRLF / CR -> LF
        val normalized = normalizeLineEndings(source)

        // Pass 1: Comprehension & Generator Unpack Rewriter
        val compCounter = IntRef(0)
        val afterComps = rewriteComprehensionsInSpan(normalized, compCounter, 0)

        // Pass 2: Iterative Multi-Level `for` Loops & Standalone Assignments
        val lines = afterComps.split('\n')
        val out = ArrayList<String>(lines.size + 24)

        val tripleQuote = CharRef('\u0000')
        val tempCounter = IntRef(0)
        var i = 0

        while (i < lines.size) {
            val line = lines[i]

            if (tripleQuote.value != '\u0000') {
                out.add(line)
                advanceTripleQuoteState(line, tripleQuote)
                i++
                continue
            }

            val indent = leadingIndent(line)
            val contentStart = indent.length
            if (contentStart >= line.length || line[contentStart] == '#') {
                out.add(line)
                i++
                continue
            }

            // Case A: `for <target> in <iterable>:`
            val startsWithFor =
                contentStart + 4 <= line.length &&
                    line.regionMatches(contentStart, "for", 0, 3) &&
                    (line[contentStart + 3] == ' ' || line[contentStart + 3] == '\t')

            if (startsWithFor) {
                val targetStart = contentStart + 3
                val inPos = findTopLevelInKeyword(line, targetStart)
                if (inPos >= 0) {
                    val rawTarget = trimHoriz(line.substring(targetStart, inPos))
                    if (containsGrouping(rawTarget)) {
                        val savedCounter = tempCounter.value
                        val unpackStmts = ArrayList<String>()
                        val flatTarget = flattenTargetIterative(rawTarget, tempCounter, unpackStmts)
                        if (flatTarget != null) {
                            val bracketDepth = IntRef(0)
                            val iterTripleQuote = CharRef('\u0000')
                            val afterIn = inPos + 2
                            val colonPos = findHeaderColonTrackingDepth(
                                line, afterIn, bracketDepth, iterTripleQuote
                            )

                            if (colonPos >= 0) {
                                val iterablePart = trimHoriz(line.substring(afterIn, colonPos))
                                val afterColon = line.substring(colonPos + 1)
                                val afterColonTrimmed = trimHoriz(afterColon)

                                if (afterColonTrimmed.isEmpty() || afterColonTrimmed.startsWith("#")) {
                                    out.add("${indent}for $flatTarget in $iterablePart:$afterColon")
                                    if (unpackStmts.isNotEmpty()) {
                                        val bodyIndent = determineBodyIndent(lines, i, indent)
                                        for (stmt in unpackStmts) {
                                            out.add("$bodyIndent$stmt")
                                        }
                                    }
                                } else {
                                    out.add("${indent}for $flatTarget in $iterablePart:")
                                    val bodyIndent = "$indent    "
                                    for (stmt in unpackStmts) {
                                        out.add("$bodyIndent$stmt")
                                    }
                                    out.add("$bodyIndent$afterColonTrimmed")
                                }
                                i++
                                continue
                            }

                            if (bracketDepth.value > 0 || iterTripleQuote.value != '\u0000') {
                                val restFirstLine = trimHoriz(line.substring(afterIn))
                                out.add("${indent}for $flatTarget in $restFirstLine")
                                var k = i + 1
                                var closed = false
                                while (k < lines.size) {
                                    val kColon = findHeaderColonTrackingDepth(
                                        lines[k], 0, bracketDepth, iterTripleQuote
                                    )
                                    if (kColon >= 0) {
                                        val beforeC = lines[k].substring(0, kColon + 1)
                                        val afterC = lines[k].substring(kColon + 1)
                                        val afterCTrimmed = trimHoriz(afterC)
                                        if (afterCTrimmed.isEmpty() || afterCTrimmed.startsWith("#")) {
                                            out.add(lines[k])
                                            if (unpackStmts.isNotEmpty()) {
                                                val bodyIndent = determineBodyIndent(lines, k, indent)
                                                for (stmt in unpackStmts) {
                                                    out.add("$bodyIndent$stmt")
                                                }
                                            }
                                        } else {
                                            out.add(beforeC)
                                            val bodyIndent = "$indent    "
                                            for (stmt in unpackStmts) {
                                                out.add("$bodyIndent$stmt")
                                            }
                                            out.add("$bodyIndent$afterCTrimmed")
                                        }
                                        closed = true
                                        i = k + 1
                                        break
                                    }
                                    out.add(lines[k])
                                    k++
                                }
                                if (!closed) {
                                    i = k
                                    tripleQuote.value = iterTripleQuote.value
                                }
                                continue
                            }

                            tempCounter.value = savedCounter
                        }
                    }
                }
                out.add(line)
                advanceTripleQuoteState(line, tripleQuote)
                i++
                continue
            }

            // Case B: Standalone multi-level unpacking assignment (`a, (b, (c, d)) = row`)
            if (!startsWithStatementKeyword(line, contentStart)) {
                val eqPos = findTopLevelStandaloneAssignEq(line, contentStart)
                if (eqPos >= 0) {
                    val rawLhs = trimHoriz(line.substring(contentStart, eqPos))
                    if (containsGrouping(rawLhs)) {
                        val savedCounter = tempCounter.value
                        val unpackStmts = ArrayList<String>()
                        val flatLhs = flattenTargetIterative(rawLhs, tempCounter, unpackStmts)
                        if (flatLhs != null) {
                            val rhsRest = trimHoriz(line.substring(eqPos + 1))
                            if (rhsRest.isNotEmpty()) {
                                val rhsDepth = IntRef(0)
                                val rhsTriple = CharRef('\u0000')
                                trackDepthOnly(line, eqPos + 1, rhsDepth, rhsTriple)
                                out.add("$indent$flatLhs = $rhsRest")
                                if (rhsDepth.value == 0 && rhsTriple.value == '\u0000') {
                                    for (stmt in unpackStmts) {
                                        out.add("$indent$stmt")
                                    }
                                    i++
                                    continue
                                } else {
                                    var k = i + 1
                                    while (k < lines.size && (rhsDepth.value > 0 || rhsTriple.value != '\u0000')) {
                                        out.add(lines[k])
                                        trackDepthOnly(lines[k], 0, rhsDepth, rhsTriple)
                                        k++
                                    }
                                    if (rhsDepth.value == 0 && rhsTriple.value == '\u0000') {
                                        for (stmt in unpackStmts) {
                                            out.add("$indent$stmt")
                                        }
                                    }
                                    tripleQuote.value = rhsTriple.value
                                    i = k
                                    continue
                                }
                            }
                            tempCounter.value = savedCounter
                        }
                    }
                }
            }

            out.add(line)
            advanceTripleQuoteState(line, tripleQuote)
            i++
        }

        return out.joinToString("\n")
    }

    // ---------- Shared Lexing & Target Utilities ----------

    private fun normalizeLineEndings(source: String): String {
        val sb = StringBuilder(source.length)
        var i = 0
        val n = source.length
        while (i < n) {
            val c = source[i]
            if (c == '\r') {
                sb.append('\n')
                if (i + 1 < n && source[i + 1] == '\n') i++
            } else {
                sb.append(c)
            }
            i++
        }
        return sb.toString()
    }

    private fun isIdentStart(c: Char): Boolean = (c in 'a'..'z') || (c in 'A'..'Z') || c == '_'

    private fun isIdentChar(c: Char): Boolean = isIdentStart(c) || (c in '0'..'9')

    private fun trimHoriz(s: String): String {
        var start = 0
        while (start < s.length && (s[start] == ' ' || s[start] == '\t')) start++
        var end = s.length
        while (end > start && (s[end - 1] == ' ' || s[end - 1] == '\t')) end--
        return s.substring(start, end)
    }

    private fun trimAllWs(s: String): String {
        var start = 0
        while (start < s.length && (s[start] == ' ' || s[start] == '\t' || s[start] == '\n' || s[start] == '\r')) start++
        var end = s.length
        while (end > start && (s[end - 1] == ' ' || s[end - 1] == '\t' || s[end - 1] == '\n' || s[end - 1] == '\r')) end--
        return s.substring(start, end)
    }

    private fun leadingIndent(line: String): String {
        var i = 0
        while (i < line.length && (line[i] == ' ' || line[i] == '\t')) i++
        return line.substring(0, i)
    }

    private fun visualIndentWidth(indent: String): Int {
        var w = 0
        for (c in indent) w += if (c == '\t') 4 else 1
        return w
    }

    private fun isBlankOrCommentLine(line: String): Boolean {
        var i = 0
        while (i < line.length && (line[i] == ' ' || line[i] == '\t')) i++
        return i >= line.length || line[i] == '#'
    }

    private fun containsGrouping(s: String): Boolean = s.indexOf('(') >= 0 || s.indexOf('[') >= 0

    private fun isValidSimpleTarget(raw: String): Boolean {
        var s = trimAllWs(raw)
        if (s.isEmpty()) return false
        if (s[0] == '*') {
            s = trimAllWs(s.substring(1))
            if (s.isEmpty()) return false
        }
        var i = 0
        while (i < s.length) {
            if (!isIdentStart(s[i])) return false
            i++
            while (i < s.length && isIdentChar(s[i])) i++
            if (i < s.length) {
                if (s[i] != '.') return false
                i++
                if (i >= s.length) return false
            }
        }
        return true
    }

    private fun hasMatchingOuterGrouping(s: String): Boolean {
        if (s.length < 2) return false
        val open = s.first()
        val close = s.last()
        if (!((open == '(' && close == ')') || (open == '[' && close == ']'))) return false
        var depth = 0
        for (i in s.indices) {
            when (s[i]) {
                '(', '[' -> depth++
                ')', ']' -> {
                    depth--
                    if (depth == 0 && i + 1 < s.length) return false
                    if (depth < 0) return false
                }
            }
        }
        return depth == 0
    }

    private fun splitTopLevelTarget(target: String): Pair<List<String>, Boolean> {
        val parts = ArrayList<String>()
        var hasTrailingComma = false
        var depth = 0
        var start = 0
        for (i in target.indices) {
            when (target[i]) {
                '(', '[', '{' -> depth++
                ')', ']', '}' -> if (depth > 0) depth--
                ',' -> if (depth == 0) {
                    parts.add(trimAllWs(target.substring(start, i)))
                    start = i + 1
                }
            }
        }
        val tail = trimAllWs(target.substring(start))
        if (tail.isEmpty()) {
            if (parts.isNotEmpty()) hasTrailingComma = true
        } else {
            parts.add(tail)
        }
        return parts to hasTrailingComma
    }

    // ---------- Stage 1: Iterative Multi-Level Flattening ----------

    private fun flattenTargetIterative(
        rawTarget: String,
        tempCounter: IntRef,
        outUnpackStmts: MutableList<String>
    ): String? {
        val savedCounter = tempCounter.value
        outUnpackStmts.clear()

        val work = ArrayDeque<UnpackWorkItem>()
        work.addLast(UnpackWorkItem("", trimAllWs(rawTarget), 0))
        var rootFlat: String? = null

        while (work.isNotEmpty()) {
            val cur = work.removeFirst()
            if (cur.depth > MAX_NESTING_DEPTH) {
                tempCounter.value = savedCounter
                return null
            }

            var target = trimAllWs(cur.rawGroup)
            var unwrapGuard = 0
            while (hasMatchingOuterGrouping(target)) {
                if (++unwrapGuard > MAX_NESTING_DEPTH) {
                    tempCounter.value = savedCounter
                    return null
                }
                target = trimAllWs(target.substring(1, target.length - 1))
            }
            if (target.isEmpty()) {
                tempCounter.value = savedCounter
                return null
            }

            val (items, hasTrailingComma) = splitTopLevelTarget(target)
            if (items.isEmpty()) {
                tempCounter.value = savedCounter
                return null
            }

            val flat = StringBuilder()
            for (i in items.indices) {
                if (i > 0) flat.append(", ")
                val item = items[i]
                if (item.isEmpty()) {
                    tempCounter.value = savedCounter
                    return null
                }
                if (hasMatchingOuterGrouping(item)) {
                    if (cur.depth + 1 > MAX_NESTING_DEPTH) {
                        tempCounter.value = savedCounter
                        return null
                    }
                    val tmp = "_pk_u${tempCounter.value++}"
                    flat.append(tmp)
                    work.addLast(
                        UnpackWorkItem(
                            tempName = tmp,
                            rawGroup = trimAllWs(item.substring(1, item.length - 1)),
                            depth = cur.depth + 1
                        )
                    )
                } else if (containsGrouping(item) || !isValidSimpleTarget(item)) {
                    tempCounter.value = savedCounter
                    return null
                } else {
                    flat.append(item)
                }
            }
            if (hasTrailingComma && items.size == 1) {
                flat.append(',')
            }

            if (cur.tempName.isEmpty()) {
                rootFlat = flat.toString()
            } else {
                outUnpackStmts.add("$flat = ${cur.tempName}")
            }
        }

        return rootFlat?.takeIf { it.isNotEmpty() }
    }

    // ---------- Stage 2: Comprehension & Generator Rewriter (with f-Strings) ----------

    private fun isStringPrefixChar(c: Char): Boolean {
        val lc = c.lowercaseChar()
        return lc == 'f' || lc == 'r' || lc == 'b' || lc == 'u'
    }

    private fun isValidTwoCharPrefix(a: Char, b: Char): Boolean {
        val la = a.lowercaseChar()
        val lb = b.lowercaseChar()
        return (la == 'f' && lb == 'r') || (la == 'r' && lb == 'f') ||
            (la == 'b' && lb == 'r') || (la == 'r' && lb == 'b')
    }

    private fun matchStringStart(s: String, pos: Int): StringMatch? {
        val n = s.length
        if (pos >= n) return null

        var isFString = false
        val q: Int
        if (s[pos] == '\'' || s[pos] == '"') {
            q = pos
        } else if (isStringPrefixChar(s[pos]) && (pos == 0 || !isIdentChar(s[pos - 1]))) {
            if (pos + 1 < n && (s[pos + 1] == '\'' || s[pos + 1] == '"')) {
                isFString = s[pos].lowercaseChar() == 'f'
                q = pos + 1
            } else if (pos + 2 < n && isValidTwoCharPrefix(s[pos], s[pos + 1]) &&
                (s[pos + 2] == '\'' || s[pos + 2] == '"')
            ) {
                isFString = s[pos].lowercaseChar() == 'f' || s[pos + 1].lowercaseChar() == 'f'
                q = pos + 2
            } else {
                return null
            }
        } else {
            return null
        }

        val qChar = s[q]
        val isTriple = q + 2 < n && s[q + 1] == qChar && s[q + 2] == qChar
        return StringMatch(q, qChar, isTriple, isFString)
    }

    private fun skipStringLiteral(s: String, m: StringMatch): Int {
        val n = s.length
        var i = m.quotePos + if (m.isTriple) 3 else 1
        while (i < n) {
            val c = s[i]
            if (c == '\\') {
                i += 2
                continue
            }
            if (m.isTriple) {
                if (c == m.quoteChar && i + 2 < n && s[i + 1] == m.quoteChar && s[i + 2] == m.quoteChar) {
                    return i + 3
                }
            } else {
                if (c == m.quoteChar) return i + 1
                if (c == '\n') return i
            }
            i++
        }
        return n
    }

    private fun findMatchingCloseBracket(s: String, openPos: Int): Int {
        val n = s.length
        if (openPos >= n) return -1
        val open = s[openPos]
        val close = when (open) {
            '(' -> ')'
            '[' -> ']'
            else -> '}'
        }
        var depth = 1
        var i = openPos + 1
        while (i < n) {
            val c = s[i]
            if (c == '#') {
                while (i < n && s[i] != '\n') i++
                continue
            }
            val sm = matchStringStart(s, i)
            if (sm != null) {
                i = skipStringLiteral(s, sm)
                continue
            }
            when (c) {
                '(', '[', '{' -> depth++
                ')', ']', '}' -> {
                    depth--
                    if (depth == 0) return if (c == close) i else -1
                }
            }
            i++
        }
        return -1
    }

    private fun mapNestedGroupIndices(
        rawGroup: String,
        baseExpr: String,
        outMap: MutableMap<String, String>,
        depth: Int
    ): Boolean {
        if (depth > MAX_NESTING_DEPTH) return false
        var target = trimAllWs(rawGroup)
        var unwrapGuard = 0
        while (hasMatchingOuterGrouping(target)) {
            if (++unwrapGuard > MAX_NESTING_DEPTH) return false
            target = trimAllWs(target.substring(1, target.length - 1))
        }
        if (target.isEmpty()) return false

        val (items, _) = splitTopLevelTarget(target)
        if (items.isEmpty()) return false

        for (idx in items.indices) {
            val item = items[idx]
            if (item.isEmpty()) return false
            val idxExpr = "$baseExpr[$idx]"
            if (hasMatchingOuterGrouping(item)) {
                if (!mapNestedGroupIndices(item.substring(1, item.length - 1), idxExpr, outMap, depth + 1)) {
                    return false
                }
            } else if (containsGrouping(item)) {
                return false
            } else {
                if (!isIdentStart(item[0]) || item.any { !isIdentChar(it) }) return false
                outMap[item] = idxExpr
            }
        }
        return true
    }

    private fun substituteIdentifiers(
        expr: String,
        mapping: Map<String, String>,
        depth: Int = 0
    ): String {
        if (mapping.isEmpty() || expr.isEmpty() || depth > MAX_NESTING_DEPTH) return expr

        val out = StringBuilder(expr.length + 32)
        val n = expr.length
        var i = 0

        while (i < n) {
            val c = expr[i]

            if (c == '#') {
                val start = i
                while (i < n && expr[i] != '\n') i++
                out.append(expr, start, i)
                continue
            }

            val sm = matchStringStart(expr, i)
            if (sm != null) {
                val endStr = skipStringLiteral(expr, sm)
                if (!sm.isFString) {
                    out.append(expr, i, endStr)
                    i = endStr
                    continue
                }
                val qLen = if (sm.isTriple) 3 else 1
                val contentStart = sm.quotePos + qLen
                val contentEnd = if (endStr >= contentStart + qLen) endStr - qLen else endStr
                out.append(expr, i, contentStart)

                var j = contentStart
                while (j < contentEnd) {
                    val fc = expr[j]
                    if (fc == '\\' && j + 1 < contentEnd) {
                        out.append(expr[j]).append(expr[j + 1])
                        j += 2
                        continue
                    }
                    if (fc == '{' && j + 1 < contentEnd && expr[j + 1] == '{') {
                        out.append("{{")
                        j += 2
                        continue
                    }
                    if (fc == '}' && j + 1 < contentEnd && expr[j + 1] == '}') {
                        out.append("}}")
                        j += 2
                        continue
                    }
                    if (fc == '{') {
                        var braceDepth = 1
                        var parenDepth = 0
                        var k = j + 1
                        var specSplit = -1
                        while (k < contentEnd && braceDepth > 0) {
                            val ic = expr[k]
                            val ism = matchStringStart(expr, k)
                            if (ism != null) {
                                k = skipStringLiteral(expr, ism)
                                continue
                            }
                            when (ic) {
                                '(', '[' -> parenDepth++
                                ')', ']' -> if (parenDepth > 0) parenDepth--
                                '{' -> braceDepth++
                                '}' -> {
                                    braceDepth--
                                    if (braceDepth == 0) break
                                }
                                else -> if (braceDepth == 1 && parenDepth == 0 && specSplit < 0) {
                                    if (ic == ':' && !(k + 1 < contentEnd && expr[k + 1] == '=')) {
                                        specSplit = k
                                    } else if (ic == '!' && k + 1 < contentEnd &&
                                        (expr[k + 1] == 'r' || expr[k + 1] == 's' || expr[k + 1] == 'a') &&
                                        !(k + 2 < contentEnd && isIdentChar(expr[k + 2]))
                                    ) {
                                        specSplit = k
                                    }
                                }
                            }
                            k++
                        }
                        if (braceDepth == 0) {
                            out.append('{')
                            val exprEnd = if (specSplit >= 0) specSplit else k
                            val innerExpr = expr.substring(j + 1, exprEnd)
                            out.append(substituteIdentifiers(innerExpr, mapping, depth + 1))
                            if (specSplit >= 0) {
                                out.append(expr, specSplit, k)
                            }
                            out.append('}')
                            j = k + 1
                            continue
                        }
                    }
                    out.append(fc)
                    j++
                }
                out.append(expr, contentEnd, endStr)
                i = endStr
                continue
            }

            if (isIdentStart(c)) {
                val tokStart = i
                i++
                while (i < n && isIdentChar(expr[i])) i++
                val ident = expr.substring(tokStart, i)

                val replacement = mapping[ident]
                if (replacement == null) {
                    out.append(ident)
                    continue
                }

                // Negative Guard 1: attribute access (`.x`)
                var p = tokStart
                while (p > 0 && (expr[p - 1] == ' ' || expr[p - 1] == '\t')) p--
                val isAttribute = p > 0 && expr[p - 1] == '.'

                // Negative Guard 2: keyword argument name (`x=val`, NOT `x==val`)
                var q = i
                while (q < n && (expr[q] == ' ' || expr[q] == '\t')) q++
                val isKwargName = q < n && expr[q] == '=' && !(q + 1 < n && expr[q + 1] == '=')

                if (isAttribute || isKwargName) {
                    out.append(ident)
                } else {
                    out.append(replacement)
                }
                continue
            }

            out.append(c)
            i++
        }

        return out.toString()
    }

    private fun matchKeywordAt(s: String, pos: Int, kw: String): Boolean {
        if (pos + kw.length > s.length) return false
        if (!s.regionMatches(pos, kw, 0, kw.length)) return false
        if (pos > 0 && isIdentChar(s[pos - 1])) return false
        if (pos + kw.length < s.length && isIdentChar(s[pos + kw.length])) return false
        return true
    }

    private fun parseComprehensionInterior(interior: String): Pair<String, List<CompClause>>? {
        val n = interior.length
        val forPositions = ArrayList<Int>()
        var hasInvalidHeadToken = false

        var depth = 0
        var i = 0
        while (i < n) {
            val c = interior[i]
            if (c == '#') {
                while (i < n && interior[i] != '\n') i++
                continue
            }
            val sm = matchStringStart(interior, i)
            if (sm != null) {
                i = skipStringLiteral(interior, sm)
                continue
            }
            when (c) {
                '(', '[', '{' -> depth++
                ')', ']', '}' -> if (depth > 0) depth--
                else -> if (depth == 0) {
                    if (matchKeywordAt(interior, i, "for")) {
                        forPositions.add(i)
                        i += 3
                        continue
                    }
                    if (forPositions.isEmpty()) {
                        if (c == ';' || c == ',') {
                            hasInvalidHeadToken = true
                        } else if (c == '=' && !(i + 1 < n && interior[i + 1] == '=') &&
                            !(i > 0 && (interior[i - 1] == '=' || interior[i - 1] == '!' ||
                                interior[i - 1] == '<' || interior[i - 1] == '>' ||
                                interior[i - 1] == ':'))
                        ) {
                            hasInvalidHeadToken = true
                        }
                    }
                }
            }
            i++
        }

        if (forPositions.isEmpty() || hasInvalidHeadToken) return null
        val head = trimAllWs(interior.substring(0, forPositions[0]))
        if (head.isEmpty()) return null

        val clauses = ArrayList<CompClause>(forPositions.size)
        for (cIdx in forPositions.indices) {
            val clauseStart = forPositions[cIdx] + 3
            val clauseEnd = if (cIdx + 1 < forPositions.size) forPositions[cIdx + 1] else n

            var inPos = -1
            var ifPos = -1
            var cDepth = 0
            var p = clauseStart
            while (p < clauseEnd) {
                val ch = interior[p]
                if (ch == '#') {
                    while (p < clauseEnd && interior[p] != '\n') p++
                    continue
                }
                val sm = matchStringStart(interior, p)
                if (sm != null) {
                    p = skipStringLiteral(interior, sm)
                    continue
                }
                when (ch) {
                    '(', '[', '{' -> cDepth++
                    ')', ']', '}' -> if (cDepth > 0) cDepth--
                    else -> if (cDepth == 0) {
                        if (inPos < 0 && matchKeywordAt(interior, p, "in")) {
                            inPos = p
                            p += 2
                            continue
                        }
                        if (inPos >= 0 && ifPos < 0 && matchKeywordAt(interior, p, "if")) {
                            ifPos = p
                            break
                        }
                    }
                }
                p++
            }

            if (inPos < 0) return null
            val rawTarget = trimAllWs(interior.substring(clauseStart, inPos))
            val rawIter: String
            val rawFilters: String
            if (ifPos >= 0) {
                rawIter = trimAllWs(interior.substring(inPos + 2, ifPos))
                rawFilters = trimAllWs(interior.substring(ifPos, clauseEnd))
            } else {
                rawIter = trimAllWs(interior.substring(inPos + 2, clauseEnd))
                rawFilters = ""
            }
            if (rawTarget.isEmpty() || rawIter.isEmpty()) return null
            clauses.add(CompClause(rawTarget, rawIter, rawFilters))
        }

        return if (clauses.isEmpty()) null else (head to clauses)
    }

    private fun tryRewriteComprehensionInterior(interior: String, compCounter: IntRef): String {
        val parsed = parseComprehensionInterior(interior) ?: return interior
        val (head, clauses) = parsed
        if (clauses.none { containsGrouping(it.rawTarget) }) return interior

        val savedCounter = compCounter.value
        val activeMap = HashMap<String, String>()
        val rebuiltClauses = ArrayList<String>(clauses.size)

        for (cl in clauses) {
            val rewrittenIter = substituteIdentifiers(cl.rawIter, activeMap)

            var target = trimAllWs(cl.rawTarget)
            var unwrapGuard = 0
            while (hasMatchingOuterGrouping(target)) {
                if (++unwrapGuard > MAX_NESTING_DEPTH) {
                    compCounter.value = savedCounter
                    return interior
                }
                target = trimAllWs(target.substring(1, target.length - 1))
            }

            val (items, hasTrailingComma) = splitTopLevelTarget(target)
            if (items.isEmpty()) {
                compCounter.value = savedCounter
                return interior
            }

            val flatTarget = StringBuilder()
            val clauseMappings = HashMap<String, String>()
            val flatBoundNames = ArrayList<String>()

            for (idx in items.indices) {
                if (idx > 0) flatTarget.append(", ")
                val item = items[idx]
                if (item.isEmpty()) {
                    compCounter.value = savedCounter
                    return interior
                }
                if (hasMatchingOuterGrouping(item)) {
                    val tmp = "_pk_c${compCounter.value++}"
                    flatTarget.append(tmp)
                    if (!mapNestedGroupIndices(item.substring(1, item.length - 1), tmp, clauseMappings, 1)) {
                        compCounter.value = savedCounter
                        return interior
                    }
                } else if (containsGrouping(item)) {
                    compCounter.value = savedCounter
                    return interior
                } else {
                    flatTarget.append(item)
                    flatBoundNames.add(item)
                }
            }
            if (hasTrailingComma && items.size == 1) {
                flatTarget.append(',')
            }

            for (nm in flatBoundNames) activeMap.remove(nm)
            activeMap.putAll(clauseMappings)

            val built = StringBuilder()
            built.append("for ").append(flatTarget).append(" in ").append(rewrittenIter)
            if (cl.rawFilters.isNotEmpty()) {
                built.append(' ').append(substituteIdentifiers(cl.rawFilters, activeMap))
            }
            rebuiltClauses.add(built.toString())
        }

        val rewrittenHead = substituteIdentifiers(head, activeMap)
        val result = StringBuilder(rewrittenHead)
        for (rc in rebuiltClauses) {
            result.append(' ').append(rc)
        }
        return result.toString()
    }

    private fun rewriteComprehensionsInSpan(text: String, compCounter: IntRef, depth: Int): String {
        if (text.isEmpty() || depth > MAX_NESTING_DEPTH) return text

        val out = StringBuilder(text.length + 32)
        val n = text.length
        var i = 0

        while (i < n) {
            val c = text[i]
            if (c == '#') {
                val start = i
                while (i < n && text[i] != '\n') i++
                out.append(text, start, i)
                continue
            }
            val sm = matchStringStart(text, i)
            if (sm != null) {
                val endStr = skipStringLiteral(text, sm)
                out.append(text, i, endStr)
                i = endStr
                continue
            }
            if (c == '[' || c == '{' || c == '(') {
                val closePos = findMatchingCloseBracket(text, i)
                if (closePos >= 0) {
                    val inner = text.substring(i + 1, closePos)
                    val innerProcessed = rewriteComprehensionsInSpan(inner, compCounter, depth + 1)
                    val finalInner = tryRewriteComprehensionInterior(innerProcessed, compCounter)
                    out.append(c).append(finalInner).append(text[closePos])
                    i = closePos + 1
                    continue
                }
            }
            out.append(c)
            i++
        }
        return out.toString()
    }

    // ---------- Pass 2 Line-Level Helpers ----------

    private fun advanceTripleQuoteState(line: String, tripleQuote: CharRef) {
        val n = line.length
        var singleQuote = '\u0000'
        var i = 0
        while (i < n) {
            val c = line[i]
            if (tripleQuote.value != '\u0000') {
                if (c == '\\') {
                    i += 2
                    continue
                }
                if (c == tripleQuote.value && i + 2 < n &&
                    line[i + 1] == tripleQuote.value && line[i + 2] == tripleQuote.value
                ) {
                    tripleQuote.value = '\u0000'
                    i += 3
                    continue
                }
                i++
            } else if (singleQuote != '\u0000') {
                if (c == '\\') {
                    i += 2
                    continue
                }
                if (c == singleQuote) singleQuote = '\u0000'
                i++
            } else {
                if (c == '#') return
                if ((c == '\'' || c == '"') && i + 2 < n &&
                    line[i + 1] == c && line[i + 2] == c
                ) {
                    tripleQuote.value = c
                    i += 3
                    continue
                }
                if (c == '\'' || c == '"') {
                    singleQuote = c
                    i++
                    continue
                }
                i++
            }
        }
    }

    private fun findTopLevelInKeyword(line: String, fromPos: Int): Int {
        var depth = 0
        var quote = '\u0000'
        val n = line.length
        var i = fromPos
        while (i < n) {
            val c = line[i]
            if (quote != '\u0000') {
                if (c == '\\') {
                    i += 2
                    continue
                }
                if (c == quote) quote = '\u0000'
                i++
                continue
            }
            if (c == '#') return -1
            if (c == '\'' || c == '"') {
                quote = c
                i++
                continue
            }
            when (c) {
                '(', '[', '{' -> depth++
                ')', ']', '}' -> if (depth > 0) depth--
                'i' -> if (depth == 0 && i + 1 < n && line[i + 1] == 'n') {
                    val prevOk = (i == fromPos) || !isIdentChar(line[i - 1])
                    val nextOk = (i + 2 < n) && !isIdentChar(line[i + 2])
                    if (prevOk && nextOk) return i
                }
            }
            i++
        }
        return -1
    }

    private fun findHeaderColonTrackingDepth(
        line: String,
        fromPos: Int,
        bracketDepth: IntRef,
        tripleQuote: CharRef
    ): Int {
        val n = line.length
        var singleQuote = '\u0000'
        var i = fromPos
        while (i < n) {
            val c = line[i]
            if (tripleQuote.value != '\u0000') {
                if (c == '\\') {
                    i += 2
                    continue
                }
                if (c == tripleQuote.value && i + 2 < n &&
                    line[i + 1] == tripleQuote.value && line[i + 2] == tripleQuote.value
                ) {
                    tripleQuote.value = '\u0000'
                    i += 3
                    continue
                }
                i++
            } else if (singleQuote != '\u0000') {
                if (c == '\\') {
                    i += 2
                    continue
                }
                if (c == singleQuote) singleQuote = '\u0000'
                i++
            } else {
                if (c == '#') return -1
                if ((c == '\'' || c == '"') && i + 2 < n &&
                    line[i + 1] == c && line[i + 2] == c
                ) {
                    tripleQuote.value = c
                    i += 3
                    continue
                }
                if (c == '\'' || c == '"') {
                    singleQuote = c
                    i++
                    continue
                }
                when (c) {
                    '(', '[', '{' -> bracketDepth.value++
                    ')', ']', '}' -> if (bracketDepth.value > 0) bracketDepth.value--
                    ':' -> if (bracketDepth.value == 0) return i
                }
                i++
            }
        }
        return -1
    }

    private fun trackDepthOnly(
        line: String,
        fromPos: Int,
        bracketDepth: IntRef,
        tripleQuote: CharRef
    ) {
        val n = line.length
        var singleQuote = '\u0000'
        var i = fromPos
        while (i < n) {
            val c = line[i]
            if (tripleQuote.value != '\u0000') {
                if (c == '\\') {
                    i += 2
                    continue
                }
                if (c == tripleQuote.value && i + 2 < n &&
                    line[i + 1] == tripleQuote.value && line[i + 2] == tripleQuote.value
                ) {
                    tripleQuote.value = '\u0000'
                    i += 3
                    continue
                }
                i++
            } else if (singleQuote != '\u0000') {
                if (c == '\\') {
                    i += 2
                    continue
                }
                if (c == singleQuote) singleQuote = '\u0000'
                i++
            } else {
                if (c == '#') return
                if ((c == '\'' || c == '"') && i + 2 < n &&
                    line[i + 1] == c && line[i + 2] == c
                ) {
                    tripleQuote.value = c
                    i += 3
                    continue
                }
                if (c == '\'' || c == '"') {
                    singleQuote = c
                    i++
                    continue
                }
                when (c) {
                    '(', '[', '{' -> bracketDepth.value++
                    ')', ']', '}' -> if (bracketDepth.value > 0) bracketDepth.value--
                }
                i++
            }
        }
    }

    private fun findTopLevelStandaloneAssignEq(line: String, fromPos: Int): Int {
        var depth = 0
        var quote = '\u0000'
        var foundPos = -1
        val n = line.length
        var i = fromPos
        while (i < n) {
            val c = line[i]
            if (quote != '\u0000') {
                if (c == '\\') {
                    i += 2
                    continue
                }
                if (c == quote) quote = '\u0000'
                i++
                continue
            }
            if (c == '#') break
            if (c == '\'' || c == '"') {
                quote = c
                i++
                continue
            }
            when (c) {
                '(', '[', '{' -> depth++
                ')', ']', '}' -> if (depth > 0) depth--
                else -> if (depth == 0) {
                    if (c == ';') return -1
                    if (c == '=') {
                        val prev = if (i > fromPos) line[i - 1] else ' '
                        val next = if (i + 1 < n) line[i + 1] else ' '
                        val isCompoundOrCmp =
                            next == '=' || prev == '=' || prev == '!' || prev == '<' || prev == '>' ||
                                prev == '+' || prev == '-' || prev == '*' || prev == '/' || prev == '%' ||
                                prev == '&' || prev == '|' || prev == '^' || prev == ':'
                        if (!isCompoundOrCmp) {
                            if (foundPos >= 0) return -1
                            foundPos = i
                        }
                    }
                }
            }
            i++
        }
        return foundPos
    }

    private fun startsWithStatementKeyword(line: String, contentStart: Int): Boolean {
        var i = contentStart
        while (i < line.length && isIdentChar(line[i])) i++
        if (i == contentStart) return false
        val firstWord = line.substring(contentStart, i)
        return firstWord in STATEMENT_KEYWORDS
    }

    private fun determineBodyIndent(
        lines: List<String>,
        afterLineIdx: Int,
        headerIndent: String
    ): String {
        val headerWidth = visualIndentWidth(headerIndent)
        for (j in (afterLineIdx + 1) until lines.size) {
            if (isBlankOrCommentLine(lines[j])) continue
            val cand = leadingIndent(lines[j])
            if (visualIndentWidth(cand) > headerWidth) {
                return cand
            }
            break
        }
        return "$headerIndent    "
    }
}
