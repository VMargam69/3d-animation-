package com.example.engine.scripting

/**
 * Clean-room PocketPy v2.2.0 compatibility pre-processor (exact parity with C++ `pk_compat_rewriter.hpp`).
 *
 * Automatically rewrites nested tuple/list unpacking in `for` loop targets
 * (e.g., `for idx, (cx, cz, ch) in enumerate(pts):`) into flat PocketPy-compatible
 * headers + indented unpacking assignments (`cx, cz, ch = _pk_u0`).
 *
 * Strictly preserves:
 * - Already-flat `for` loops (untouched)
 * - Triple-quoted strings, single/double-quoted strings, and `#` comments
 * - Single-line `for` loops (expanded cleanly onto indented lines)
 * - Multi-line iterables (`for idx, (x, y) in enumerate([\n ... \n]):`)
 * - CRLF / CR / LF line endings (normalized to LF)
 */
object PythonSyntaxCompatRewriter {

    private class IntRef(var value: Int)
    private class CharRef(var value: Char)

    fun rewrite(source: String): String {
        if (source.isEmpty()) return source

        val lines = splitNormalizedLines(source)
        val out = ArrayList<String>(lines.size + 16)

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
            val startsWithFor =
                contentStart + 4 <= line.length &&
                    line.regionMatches(contentStart, "for", 0, 3) &&
                    (line[contentStart + 3] == ' ' || line[contentStart + 3] == '\t')

            if (!startsWithFor) {
                out.add(line)
                advanceTripleQuoteState(line, tripleQuote)
                i++
                continue
            }

            val targetStart = contentStart + 3
            val inPos = findTopLevelInKeyword(line, targetStart)
            if (inPos < 0) {
                out.add(line)
                advanceTripleQuoteState(line, tripleQuote)
                i++
                continue
            }

            val rawTarget = trimHoriz(line.substring(targetStart, inPos))
            if (!containsGrouping(rawTarget)) {
                // Already flat `for` target — pass through untouched
                out.add(line)
                advanceTripleQuoteState(line, tripleQuote)
                i++
                continue
            }

            val savedCounter = tempCounter.value
            val unpackStmts = ArrayList<String>()
            val flatTarget = flattenTargetRecursive(rawTarget, tempCounter, unpackStmts)
            if (flatTarget == null) {
                tempCounter.value = savedCounter
                out.add(line)
                advanceTripleQuoteState(line, tripleQuote)
                i++
                continue
            }

            val bracketDepth = IntRef(0)
            val iterTripleQuote = CharRef('\u0000')
            val afterIn = inPos + 2
            val colonPos = findHeaderColonTrackingDepth(line, afterIn, bracketDepth, iterTripleQuote)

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
                    // Single-line loop: `for i, (x, y) in items: do_work(x, y)`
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

            // Multi-line iterable header (e.g., `for idx, (x, y) in enumerate([\n ... \n]):`)
            if (bracketDepth.value > 0 || iterTripleQuote.value != '\u0000') {
                val restFirstLine = trimHoriz(line.substring(afterIn))
                out.add("${indent}for $flatTarget in $restFirstLine")
                var k = i + 1
                var closed = false
                while (k < lines.size) {
                    val kColon = findHeaderColonTrackingDepth(lines[k], 0, bracketDepth, iterTripleQuote)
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
            out.add(line)
            advanceTripleQuoteState(line, tripleQuote)
            i++
        }

        return out.joinToString("\n")
    }

    private fun splitNormalizedLines(source: String): List<String> {
        val lines = ArrayList<String>()
        var start = 0
        var i = 0
        val n = source.length
        while (i < n) {
            val c = source[i]
            if (c == '\r') {
                lines.add(source.substring(start, i))
                if (i + 1 < n && source[i + 1] == '\n') i++
                start = i + 1
            } else if (c == '\n') {
                lines.add(source.substring(start, i))
                start = i + 1
            }
            i++
        }
        lines.add(source.substring(start))
        return lines
    }

    private fun isIdentChar(c: Char): Boolean = c.isLetterOrDigit() || c == '_'

    private fun trimHoriz(s: String): String {
        var start = 0
        while (start < s.length && (s[start] == ' ' || s[start] == '\t')) start++
        var end = s.length
        while (end > start && (s[end - 1] == ' ' || s[end - 1] == '\t')) end--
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
                    parts.add(trimHoriz(target.substring(start, i)))
                    start = i + 1
                }
            }
        }
        val tail = trimHoriz(target.substring(start))
        if (tail.isEmpty()) {
            if (parts.isNotEmpty()) hasTrailingComma = true
        } else {
            parts.add(tail)
        }
        return parts to hasTrailingComma
    }

    private fun flattenTargetRecursive(
        rawTarget: String,
        tempCounter: IntRef,
        outUnpackStmts: MutableList<String>
    ): String? {
        var target = trimHoriz(rawTarget)
        while (hasMatchingOuterGrouping(target)) {
            target = trimHoriz(target.substring(1, target.length - 1))
        }
        if (target.isEmpty()) return null

        val (items, hasTrailingComma) = splitTopLevelTarget(target)
        if (items.isEmpty()) return null

        val nestedTasks = ArrayList<Pair<String, String>>()
        val flat = StringBuilder()
        for (i in items.indices) {
            if (i > 0) flat.append(", ")
            val item = items[i]
            if (hasMatchingOuterGrouping(item)) {
                val tmp = "_pk_u${tempCounter.value++}"
                flat.append(tmp)
                nestedTasks.add(tmp to trimHoriz(item.substring(1, item.length - 1)))
            } else if (containsGrouping(item)) {
                return null
            } else {
                flat.append(item)
            }
        }
        if (hasTrailingComma && items.size == 1) {
            flat.append(',')
        }

        for ((tmp, inner) in nestedTasks) {
            val childUnpacks = ArrayList<String>()
            val childFlat = flattenTargetRecursive(inner, tempCounter, childUnpacks) ?: return null
            outUnpackStmts.add("$childFlat = $tmp")
            outUnpackStmts.addAll(childUnpacks)
        }
        return flat.toString()
    }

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
