#pragma once

#include <cctype>
#include <string>
#include <utility>
#include <vector>

namespace draftrig_py {

namespace detail {

inline bool isIdentChar(char c) {
    const unsigned char uc = static_cast<unsigned char>(c);
    return std::isalnum(uc) != 0 || c == '_';
}

inline std::string trimView(const std::string& s) {
    size_t start = 0;
    while (start < s.size() && (s[start] == ' ' || s[start] == '\t')) ++start;
    size_t end = s.size();
    while (end > start && (s[end - 1] == ' ' || s[end - 1] == '\t')) --end;
    return s.substr(start, end - start);
}

inline std::string leadingIndent(const std::string& line) {
    size_t i = 0;
    while (i < line.size() && (line[i] == ' ' || line[i] == '\t')) ++i;
    return line.substr(0, i);
}

inline int visualIndentWidth(const std::string& indent) {
    int w = 0;
    for (char c : indent) {
        w += (c == '\t') ? 4 : 1;
    }
    return w;
}

inline bool isBlankOrCommentLine(const std::string& line) {
    size_t i = 0;
    while (i < line.size() && (line[i] == ' ' || line[i] == '\t')) ++i;
    return i >= line.size() || line[i] == '#';
}

inline bool hasMatchingOuterGrouping(const std::string& s) {
    if (s.size() < 2) return false;
    const char open = s.front();
    const char close = s.back();
    if (!((open == '(' && close == ')') || (open == '[' && close == ']'))) {
        return false;
    }
    int depth = 0;
    for (size_t i = 0; i < s.size(); ++i) {
        const char c = s[i];
        if (c == '(' || c == '[') {
            ++depth;
        } else if (c == ')' || c == ']') {
            --depth;
            if (depth == 0 && i + 1 < s.size()) {
                return false;
            }
            if (depth < 0) return false;
        }
    }
    return depth == 0;
}

inline std::vector<std::string> splitTopLevelTarget(const std::string& target, bool* hasTrailingComma) {
    std::vector<std::string> parts;
    *hasTrailingComma = false;
    int depth = 0;
    size_t start = 0;
    for (size_t i = 0; i < target.size(); ++i) {
        const char c = target[i];
        if (c == '(' || c == '[' || c == '{') {
            ++depth;
        } else if (c == ')' || c == ']' || c == '}') {
            if (depth > 0) --depth;
        } else if (c == ',' && depth == 0) {
            parts.push_back(trimView(target.substr(start, i - start)));
            start = i + 1;
        }
    }
    const std::string tail = trimView(target.substr(start));
    if (tail.empty()) {
        if (!parts.empty()) {
            *hasTrailingComma = true;
        }
    } else {
        parts.push_back(tail);
    }
    return parts;
}

inline bool containsGrouping(const std::string& s) {
    return s.find('(') != std::string::npos || s.find('[') != std::string::npos;
}

inline bool flattenTargetRecursive(
    const std::string& rawTarget,
    int& tempCounter,
    std::string& outFlatTarget,
    std::vector<std::string>& outUnpackStmts
) {
    std::string target = trimView(rawTarget);
    while (hasMatchingOuterGrouping(target)) {
        target = trimView(target.substr(1, target.size() - 2));
    }
    if (target.empty()) return false;

    bool hasTrailingComma = false;
    std::vector<std::string> items = splitTopLevelTarget(target, &hasTrailingComma);
    if (items.empty()) return false;

    std::vector<std::pair<std::string, std::string>> nestedTasks;
    std::string flat;
    for (size_t i = 0; i < items.size(); ++i) {
        if (i > 0) flat += ", ";
        const std::string& item = items[i];
        if (hasMatchingOuterGrouping(item)) {
            const std::string tmp = "_pk_u" + std::to_string(tempCounter++);
            flat += tmp;
            nestedTasks.emplace_back(tmp, trimView(item.substr(1, item.size() - 2)));
        } else if (containsGrouping(item)) {
            // Malformed or partial grouping — bail out safely without corrupting code
            return false;
        } else {
            flat += item;
        }
    }
    if (hasTrailingComma && items.size() == 1) {
        flat += ",";
    }
    outFlatTarget = flat;

    for (const auto& task : nestedTasks) {
        std::string childFlat;
        std::vector<std::string> childUnpacks;
        if (!flattenTargetRecursive(task.second, tempCounter, childFlat, childUnpacks)) {
            return false;
        }
        outUnpackStmts.push_back(childFlat + " = " + task.first);
        for (const auto& stmt : childUnpacks) {
            outUnpackStmts.push_back(stmt);
        }
    }
    return true;
}

/**
 * Advances triple-quote state across a full line (respecting single/double strings and # comments).
 */
inline void advanceTripleQuoteState(const std::string& line, char& tripleQuoteChar) {
    const size_t n = line.size();
    char singleLineQuote = 0;
    size_t i = 0;
    while (i < n) {
        const char c = line[i];
        if (tripleQuoteChar != 0) {
            if (c == '\\') {
                i += 2;
                continue;
            }
            if (c == tripleQuoteChar && i + 2 < n &&
                line[i + 1] == tripleQuoteChar && line[i + 2] == tripleQuoteChar) {
                tripleQuoteChar = 0;
                i += 3;
                continue;
            }
            ++i;
        } else if (singleLineQuote != 0) {
            if (c == '\\') {
                i += 2;
                continue;
            }
            if (c == singleLineQuote) {
                singleLineQuote = 0;
            }
            ++i;
        } else {
            if (c == '#') {
                return;
            }
            if ((c == '\'' || c == '"') && i + 2 < n &&
                line[i + 1] == c && line[i + 2] == c) {
                tripleQuoteChar = c;
                i += 3;
                continue;
            }
            if (c == '\'' || c == '"') {
                singleLineQuote = c;
                ++i;
                continue;
            }
            ++i;
        }
    }
}

/**
 * Finds the top-level `in` keyword starting from `fromPos` on a `for` header line,
 * skipping strings, comments, and parenthesized/bracketed groups.
 */
inline size_t findTopLevelInKeyword(const std::string& line, size_t fromPos) {
    int depth = 0;
    char quote = 0;
    const size_t n = line.size();
    for (size_t i = fromPos; i < n; ++i) {
        const char c = line[i];
        if (quote != 0) {
            if (c == '\\') {
                ++i;
                continue;
            }
            if (c == quote) quote = 0;
            continue;
        }
        if (c == '#') return std::string::npos;
        if (c == '\'' || c == '"') {
            quote = c;
            continue;
        }
        if (c == '(' || c == '[' || c == '{') {
            ++depth;
        } else if (c == ')' || c == ']' || c == '}') {
            if (depth > 0) --depth;
        } else if (depth == 0 && c == 'i' && i + 1 < n && line[i + 1] == 'n') {
            const bool prevOk = (i == fromPos) || !isIdentChar(line[i - 1]);
            const bool nextOk = (i + 2 < n) && !isIdentChar(line[i + 2]);
            if (prevOk && nextOk) {
                return i;
            }
        }
    }
    return std::string::npos;
}

/**
 * Scans `line` from `fromPos`, updating `bracketDepth` and `tripleQuoteChar`, and returns
 * the index of the first `:` at `bracketDepth == 0` outside strings/comments (or npos).
 */
inline size_t findHeaderColonTrackingDepth(
    const std::string& line,
    size_t fromPos,
    int& bracketDepth,
    char& tripleQuoteChar
) {
    const size_t n = line.size();
    char singleQuote = 0;
    size_t i = fromPos;
    while (i < n) {
        const char c = line[i];
        if (tripleQuoteChar != 0) {
            if (c == '\\') {
                i += 2;
                continue;
            }
            if (c == tripleQuoteChar && i + 2 < n &&
                line[i + 1] == tripleQuoteChar && line[i + 2] == tripleQuoteChar) {
                tripleQuoteChar = 0;
                i += 3;
                continue;
            }
            ++i;
        } else if (singleQuote != 0) {
            if (c == '\\') {
                i += 2;
                continue;
            }
            if (c == singleQuote) singleQuote = 0;
            ++i;
        } else {
            if (c == '#') return std::string::npos;
            if ((c == '\'' || c == '"') && i + 2 < n &&
                line[i + 1] == c && line[i + 2] == c) {
                tripleQuoteChar = c;
                i += 3;
                continue;
            }
            if (c == '\'' || c == '"') {
                singleQuote = c;
                ++i;
                continue;
            }
            if (c == '(' || c == '[' || c == '{') {
                ++bracketDepth;
            } else if (c == ')' || c == ']' || c == '}') {
                if (bracketDepth > 0) --bracketDepth;
            } else if (c == ':' && bracketDepth == 0) {
                return i;
            }
            ++i;
        }
    }
    return std::string::npos;
}

inline std::string determineBodyIndent(
    const std::vector<std::string>& lines,
    size_t afterLineIdx,
    const std::string& headerIndent
) {
    const int headerWidth = visualIndentWidth(headerIndent);
    for (size_t j = afterLineIdx + 1; j < lines.size(); ++j) {
        if (isBlankOrCommentLine(lines[j])) continue;
        const std::string cand = leadingIndent(lines[j]);
        if (visualIndentWidth(cand) > headerWidth) {
            return cand;
        }
        break;
    }
    return headerIndent + "    ";
}

} // namespace detail

/**
 * Clean-room PocketPy compatibility pre-processor:
 * Automatically rewrites nested tuple/list unpacking in `for` loop targets
 * (e.g., `for idx, (cx, cz, ch) in enumerate(pts):`) into flat PocketPy-compatible
 * headers + indented unpacking assignments (`cx, cz, ch = _pk_u0`).
 *
 * Strictly preserves:
 * - Already-flat `for` loops (untouched)
 * - Triple-quoted strings, single/double-quoted strings, and `#` comments
 * - Single-line `for` loops (expanded cleanly to indented lines)
 * - Multi-line iterables (`for idx, (x, y) in enumerate([\n ... \n]):`)
 * - CRLF/LF line endings (normalized to LF)
 */
inline std::string rewriteNestedTupleForLoops(const std::string& source) {
    if (source.empty()) return source;

    // Split into lines normalizing \r\n and \r -> \n
    std::vector<std::string> lines;
    {
        size_t start = 0;
        const size_t n = source.size();
        for (size_t i = 0; i < n; ++i) {
            if (source[i] == '\r') {
                lines.push_back(source.substr(start, i - start));
                if (i + 1 < n && source[i + 1] == '\n') ++i;
                start = i + 1;
            } else if (source[i] == '\n') {
                lines.push_back(source.substr(start, i - start));
                start = i + 1;
            }
        }
        lines.push_back(source.substr(start));
    }

    std::vector<std::string> out;
    out.reserve(lines.size() + 16);

    char tripleQuoteChar = 0;
    int tempCounter = 0;
    size_t i = 0;
    while (i < lines.size()) {
        const std::string& line = lines[i];

        if (tripleQuoteChar != 0) {
            out.push_back(line);
            detail::advanceTripleQuoteState(line, tripleQuoteChar);
            ++i;
            continue;
        }

        const std::string indent = detail::leadingIndent(line);
        const size_t contentStart = indent.size();
        const bool startsWithFor =
            contentStart + 4 <= line.size() &&
            line.compare(contentStart, 3, "for") == 0 &&
            (line[contentStart + 3] == ' ' || line[contentStart + 3] == '\t');

        if (!startsWithFor) {
            out.push_back(line);
            detail::advanceTripleQuoteState(line, tripleQuoteChar);
            ++i;
            continue;
        }

        const size_t targetStart = contentStart + 3;
        const size_t inPos = detail::findTopLevelInKeyword(line, targetStart);
        if (inPos == std::string::npos) {
            out.push_back(line);
            detail::advanceTripleQuoteState(line, tripleQuoteChar);
            ++i;
            continue;
        }

        const std::string rawTarget = detail::trimView(line.substr(targetStart, inPos - targetStart));
        if (!detail::containsGrouping(rawTarget)) {
            // Already flat `for` target — leave 100% untouched
            out.push_back(line);
            detail::advanceTripleQuoteState(line, tripleQuoteChar);
            ++i;
            continue;
        }

        int savedCounter = tempCounter;
        std::string flatTarget;
        std::vector<std::string> unpackStmts;
        if (!detail::flattenTargetRecursive(rawTarget, tempCounter, flatTarget, unpackStmts)) {
            tempCounter = savedCounter;
            out.push_back(line);
            detail::advanceTripleQuoteState(line, tripleQuoteChar);
            ++i;
            continue;
        }

        // Track bracket depth across iterable (handles both single-line and multi-line iterables)
        int bracketDepth = 0;
        char iterTripleQuote = 0;
        const size_t afterIn = inPos + 2;
        size_t colonPos = detail::findHeaderColonTrackingDepth(line, afterIn, bracketDepth, iterTripleQuote);

        if (colonPos != std::string::npos) {
            const std::string iterablePart = detail::trimView(line.substr(afterIn, colonPos - afterIn));
            const std::string afterColon = line.substr(colonPos + 1);
            const std::string afterColonTrimmed = detail::trimView(afterColon);

            if (afterColonTrimmed.empty() || afterColonTrimmed[0] == '#') {
                // Multi-line loop body
                out.push_back(indent + "for " + flatTarget + " in " + iterablePart + ":" + afterColon);
                if (!unpackStmts.empty()) {
                    const std::string bodyIndent = detail::determineBodyIndent(lines, i, indent);
                    for (const auto& stmt : unpackStmts) {
                        out.push_back(bodyIndent + stmt);
                    }
                }
            } else {
                // Single-line loop: `for i, (x, y) in items: do_work(x, y)`
                out.push_back(indent + "for " + flatTarget + " in " + iterablePart + ":");
                const std::string bodyIndent = indent + "    ";
                for (const auto& stmt : unpackStmts) {
                    out.push_back(bodyIndent + stmt);
                }
                out.push_back(bodyIndent + afterColonTrimmed);
            }
            ++i;
            continue;
        }

        // Multi-line iterable header (e.g., `for idx, (x, y) in enumerate([\n ... \n]):`)
        if (bracketDepth > 0 || iterTripleQuote != 0) {
            const std::string restFirstLine = detail::trimView(line.substr(afterIn));
            out.push_back(indent + "for " + flatTarget + " in " + restFirstLine);
            size_t k = i + 1;
            bool closed = false;
            while (k < lines.size()) {
                size_t kColon = detail::findHeaderColonTrackingDepth(lines[k], 0, bracketDepth, iterTripleQuote);
                if (kColon != std::string::npos) {
                    const std::string beforeC = lines[k].substr(0, kColon + 1);
                    const std::string afterC = lines[k].substr(kColon + 1);
                    const std::string afterCTrimmed = detail::trimView(afterC);
                    if (afterCTrimmed.empty() || afterCTrimmed[0] == '#') {
                        out.push_back(lines[k]);
                        if (!unpackStmts.empty()) {
                            const std::string bodyIndent = detail::determineBodyIndent(lines, k, indent);
                            for (const auto& stmt : unpackStmts) {
                                out.push_back(bodyIndent + stmt);
                            }
                        }
                    } else {
                        out.push_back(beforeC);
                        const std::string bodyIndent = indent + "    ";
                        for (const auto& stmt : unpackStmts) {
                            out.push_back(bodyIndent + stmt);
                        }
                        out.push_back(bodyIndent + afterCTrimmed);
                    }
                    closed = true;
                    i = k + 1;
                    break;
                }
                out.push_back(lines[k]);
                ++k;
            }
            if (!closed) {
                i = k;
                tripleQuoteChar = iterTripleQuote;
            }
            continue;
        }

        // No colon found and no open brackets — leave original untouched
        tempCounter = savedCounter;
        out.push_back(line);
        detail::advanceTripleQuoteState(line, tripleQuoteChar);
        ++i;
    }

    std::string result;
    result.reserve(source.size() + 64);
    for (size_t idx = 0; idx < out.size(); ++idx) {
        if (idx > 0) result.push_back('\n');
        result += out[idx];
    }
    return result;
}

} // namespace draftrig_py
