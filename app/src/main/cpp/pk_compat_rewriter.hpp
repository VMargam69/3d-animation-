#pragma once

#include <cctype>
#include <deque>
#include <string>
#include <unordered_map>
#include <utility>
#include <vector>

namespace draftrig_py {

namespace detail {

constexpr int kMaxNestingDepth = 16;

inline bool isIdentStart(char c) {
    const unsigned char uc = static_cast<unsigned char>(c);
    return std::isalpha(uc) != 0 || c == '_';
}

inline bool isIdentChar(char c) {
    const unsigned char uc = static_cast<unsigned char>(c);
    return std::isalnum(uc) != 0 || c == '_';
}

inline std::string trimHoriz(const std::string& s) {
    size_t start = 0;
    while (start < s.size() && (s[start] == ' ' || s[start] == '\t')) ++start;
    size_t end = s.size();
    while (end > start && (s[end - 1] == ' ' || s[end - 1] == '\t')) --end;
    return s.substr(start, end - start);
}

inline std::string trimAllWs(const std::string& s) {
    size_t start = 0;
    while (start < s.size() && (s[start] == ' ' || s[start] == '\t' || s[start] == '\n' || s[start] == '\r')) ++start;
    size_t end = s.size();
    while (end > start && (s[end - 1] == ' ' || s[end - 1] == '\t' || s[end - 1] == '\n' || s[end - 1] == '\r')) --end;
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

inline bool containsGrouping(const std::string& s) {
    return s.find('(') != std::string::npos || s.find('[') != std::string::npos;
}

inline bool isValidSimpleTarget(const std::string& raw) {
    std::string s = trimAllWs(raw);
    if (s.empty()) return false;
    if (s[0] == '*') {
        s = trimAllWs(s.substr(1));
        if (s.empty()) return false;
    }
    // Allow simple identifier or dotted attribute (e.g., `x`, `self.x`), disallow calls/subscripts/operators
    size_t i = 0;
    while (i < s.size()) {
        if (!isIdentStart(s[i])) return false;
        ++i;
        while (i < s.size() && isIdentChar(s[i])) ++i;
        if (i < s.size()) {
            if (s[i] != '.') return false;
            ++i;
            if (i >= s.size()) return false;
        }
    }
    return true;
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
            parts.push_back(trimAllWs(target.substr(start, i - start)));
            start = i + 1;
        }
    }
    const std::string tail = trimAllWs(target.substr(start));
    if (tail.empty()) {
        if (!parts.empty()) {
            *hasTrailingComma = true;
        }
    } else {
        parts.push_back(tail);
    }
    return parts;
}

// ---------- Stage 1: Iterative Multi-Level Unpack Target Flattener ----------

struct UnpackWorkItem {
    std::string tempName; // empty for the root target
    std::string rawGroup;
    int depth = 0;
};

/**
 * Iteratively flattens arbitrarily deep nested tuple/list unpacking targets
 * (guarded by `kMaxNestingDepth = 16`).
 * Guarantees `outFlatTarget` and every statement in `outUnpackStmts` contain
 * strictly flat comma-separated targets (zero nested `(...)` or `[...]`).
 */
inline bool flattenTargetIterative(
    const std::string& rawTarget,
    int& tempCounter,
    std::string& outFlatTarget,
    std::vector<std::string>& outUnpackStmts
) {
    const int savedCounter = tempCounter;
    outFlatTarget.clear();
    outUnpackStmts.clear();

    std::deque<UnpackWorkItem> work;
    work.push_back(UnpackWorkItem{"", trimAllWs(rawTarget), 0});

    while (!work.empty()) {
        UnpackWorkItem cur = std::move(work.front());
        work.pop_front();

        if (cur.depth > kMaxNestingDepth) {
            tempCounter = savedCounter;
            return false;
        }

        std::string target = trimAllWs(cur.rawGroup);
        int unwrapGuard = 0;
        while (hasMatchingOuterGrouping(target)) {
            if (++unwrapGuard > kMaxNestingDepth) {
                tempCounter = savedCounter;
                return false;
            }
            target = trimAllWs(target.substr(1, target.size() - 2));
        }
        if (target.empty()) {
            tempCounter = savedCounter;
            return false;
        }

        bool hasTrailingComma = false;
        std::vector<std::string> items = splitTopLevelTarget(target, &hasTrailingComma);
        if (items.empty()) {
            tempCounter = savedCounter;
            return false;
        }

        std::string flat;
        for (size_t i = 0; i < items.size(); ++i) {
            if (i > 0) flat += ", ";
            const std::string& item = items[i];
            if (item.empty()) {
                tempCounter = savedCounter;
                return false;
            }
            if (hasMatchingOuterGrouping(item)) {
                if (cur.depth + 1 > kMaxNestingDepth) {
                    tempCounter = savedCounter;
                    return false;
                }
                const std::string tmp = "_pk_u" + std::to_string(tempCounter++);
                flat += tmp;
                work.push_back(UnpackWorkItem{
                    tmp,
                    trimAllWs(item.substr(1, item.size() - 2)),
                    cur.depth + 1
                });
            } else if (containsGrouping(item)) {
                // Reject partial grouping like `arr[0]` or `fn(a)` so we never corrupt code
                tempCounter = savedCounter;
                return false;
            } else if (!isValidSimpleTarget(item)) {
                tempCounter = savedCounter;
                return false;
            } else {
                flat += item;
            }
        }
        if (hasTrailingComma && items.size() == 1) {
            flat += ",";
        }

        if (cur.tempName.empty()) {
            outFlatTarget = flat;
        } else {
            outUnpackStmts.push_back(flat + " = " + cur.tempName);
        }
    }

    return !outFlatTarget.empty();
}

// ---------- Stage 2: Comprehension & Generator Unpack Rewriter (with f-Strings) ----------

inline bool isStringPrefixChar(char c) {
    const char lc = static_cast<char>(std::tolower(static_cast<unsigned char>(c)));
    return lc == 'f' || lc == 'r' || lc == 'b' || lc == 'u';
}

inline bool isValidTwoCharPrefix(char a, char b) {
    const char la = static_cast<char>(std::tolower(static_cast<unsigned char>(a)));
    const char lb = static_cast<char>(std::tolower(static_cast<unsigned char>(b)));
    return (la == 'f' && lb == 'r') || (la == 'r' && lb == 'f') ||
           (la == 'b' && lb == 'r') || (la == 'r' && lb == 'b');
}

/**
 * Checks if position `pos` in `s` begins a Python string literal (with optional prefix).
 * If true, sets `quotePos`, `quoteChar`, `isTriple`, `isFString` and returns true.
 */
inline bool matchStringStart(
    const std::string& s,
    size_t pos,
    size_t& quotePos,
    char& quoteChar,
    bool& isTriple,
    bool& isFString
) {
    const size_t n = s.size();
    if (pos >= n) return false;

    isFString = false;
    size_t q = pos;

    if (s[pos] == '\'' || s[pos] == '"') {
        q = pos;
    } else if (isStringPrefixChar(s[pos]) && (pos == 0 || !isIdentChar(s[pos - 1]))) {
        if (pos + 1 < n && (s[pos + 1] == '\'' || s[pos + 1] == '"')) {
            const char lc = static_cast<char>(std::tolower(static_cast<unsigned char>(s[pos])));
            isFString = (lc == 'f');
            q = pos + 1;
        } else if (pos + 2 < n && isValidTwoCharPrefix(s[pos], s[pos + 1]) &&
                   (s[pos + 2] == '\'' || s[pos + 2] == '"')) {
            const char la = static_cast<char>(std::tolower(static_cast<unsigned char>(s[pos])));
            const char lb = static_cast<char>(std::tolower(static_cast<unsigned char>(s[pos + 1])));
            isFString = (la == 'f' || lb == 'f');
            q = pos + 2;
        } else {
            return false;
        }
    } else {
        return false;
    }

    quotePos = q;
    quoteChar = s[q];
    isTriple = (q + 2 < n && s[q + 1] == quoteChar && s[q + 2] == quoteChar);
    return true;
}

/**
 * Advances past a Python string literal starting at `quotePos`, returning the index immediately
 * AFTER the closing quote(s) (or `s.size()` if unterminated).
 */
inline size_t skipStringLiteral(const std::string& s, size_t quotePos, char quoteChar, bool isTriple) {
    const size_t n = s.size();
    size_t i = quotePos + (isTriple ? 3 : 1);
    while (i < n) {
        const char c = s[i];
        if (c == '\\') {
            i += 2;
            continue;
        }
        if (isTriple) {
            if (c == quoteChar && i + 2 < n && s[i + 1] == quoteChar && s[i + 2] == quoteChar) {
                return i + 3;
            }
        } else {
            if (c == quoteChar) {
                return i + 1;
            }
            if (c == '\n') {
                return i; // Unterminated single-line string — stop safely at EOL
            }
        }
        ++i;
    }
    return n;
}

inline size_t findMatchingCloseBracket(const std::string& s, size_t openPos) {
    const size_t n = s.size();
    if (openPos >= n) return std::string::npos;
    const char open = s[openPos];
    const char close = (open == '(') ? ')' : (open == '[') ? ']' : '}';

    int depth = 1;
    size_t i = openPos + 1;
    while (i < n) {
        const char c = s[i];
        if (c == '#') {
            while (i < n && s[i] != '\n') ++i;
            continue;
        }
        size_t qPos = 0;
        char qChar = 0;
        bool isTriple = false, isFStr = false;
        if (matchStringStart(s, i, qPos, qChar, isTriple, isFStr)) {
            i = skipStringLiteral(s, qPos, qChar, isTriple);
            continue;
        }
        if (c == '(' || c == '[' || c == '{') {
            ++depth;
        } else if (c == ')' || c == ']' || c == '}') {
            --depth;
            if (depth == 0) {
                return (c == close) ? i : std::string::npos;
            }
        }
        ++i;
    }
    return std::string::npos;
}

/**
 * Recursively maps nested comprehension tuple targets to index chains:
 * e.g. `(a, (b, c))` with base `_pk_c0` -> `a: _pk_c0[0]`, `b: _pk_c0[1][0]`, `c: _pk_c0[1][1]`.
 */
inline bool mapNestedGroupIndices(
    const std::string& rawGroup,
    const std::string& baseExpr,
    std::unordered_map<std::string, std::string>& outMap,
    int depth
) {
    if (depth > kMaxNestingDepth) return false;

    std::string target = trimAllWs(rawGroup);
    int unwrapGuard = 0;
    while (hasMatchingOuterGrouping(target)) {
        if (++unwrapGuard > kMaxNestingDepth) return false;
        target = trimAllWs(target.substr(1, target.size() - 2));
    }
    if (target.empty()) return false;

    bool hasTrailingComma = false;
    std::vector<std::string> items = splitTopLevelTarget(target, &hasTrailingComma);
    if (items.empty()) return false;

    for (size_t i = 0; i < items.size(); ++i) {
        const std::string& item = items[i];
        if (item.empty()) return false;
        const std::string idxExpr = baseExpr + "[" + std::to_string(i) + "]";
        if (hasMatchingOuterGrouping(item)) {
            if (!mapNestedGroupIndices(item.substr(1, item.size() - 2), idxExpr, outMap, depth + 1)) {
                return false;
            }
        } else if (containsGrouping(item)) {
            return false;
        } else {
            // Must be a simple identifier (not starred `*rest`, not attribute)
            if (item.empty() || !isIdentStart(item[0])) return false;
            for (char ch : item) {
                if (!isIdentChar(ch)) return false;
            }
            outMap[item] = idxExpr;
        }
    }
    return true;
}

/**
 * Token-safe identifier substitution inside a comprehension expression/filter/iterable,
 * including f-string `{...}` interpolation expressions while preserving literal text,
 * format specs (`:.1f`), plain strings, `#` comments, `.attr` accesses, and `kw=val` names.
 */
inline std::string substituteIdentifiers(
    const std::string& expr,
    const std::unordered_map<std::string, std::string>& mapping,
    int depth = 0
) {
    if (mapping.empty() || expr.empty() || depth > kMaxNestingDepth) return expr;

    std::string out;
    out.reserve(expr.size() + 32);
    const size_t n = expr.size();
    size_t i = 0;

    while (i < n) {
        const char c = expr[i];

        // 1. Line comment — copy verbatim to EOL
        if (c == '#') {
            const size_t start = i;
            while (i < n && expr[i] != '\n') ++i;
            out.append(expr, start, i - start);
            continue;
        }

        // 2. String literal (plain or f-string)
        size_t qPos = 0;
        char qChar = 0;
        bool isTriple = false, isFStr = false;
        if (matchStringStart(expr, i, qPos, qChar, isTriple, isFStr)) {
            const size_t endStr = skipStringLiteral(expr, qPos, qChar, isTriple);
            if (!isFStr) {
                // Plain string — NEVER substitute
                out.append(expr, i, endStr - i);
                i = endStr;
                continue;
            }
            // f-string: copy prefix + opening quote(s), then substitute ONLY inside `{...}` expressions
            const size_t qLen = isTriple ? 3 : 1;
            const size_t contentStart = qPos + qLen;
            const size_t contentEnd = (endStr >= contentStart + qLen) ? (endStr - qLen) : endStr;
            out.append(expr, i, contentStart - i);

            size_t j = contentStart;
            while (j < contentEnd) {
                const char fc = expr[j];
                if (fc == '\\' && j + 1 < contentEnd) {
                    out.push_back(expr[j]);
                    out.push_back(expr[j + 1]);
                    j += 2;
                    continue;
                }
                if (fc == '{' && j + 1 < contentEnd && expr[j + 1] == '{') {
                    out += "{{";
                    j += 2;
                    continue;
                }
                if (fc == '}' && j + 1 < contentEnd && expr[j + 1] == '}') {
                    out += "}}";
                    j += 2;
                    continue;
                }
                if (fc == '{') {
                    // Find matching `}` for this interpolation field
                    int braceDepth = 1;
                    int parenDepth = 0;
                    size_t k = j + 1;
                    size_t specSplit = std::string::npos;
                    while (k < contentEnd && braceDepth > 0) {
                        const char ic = expr[k];
                        size_t iqPos = 0;
                        char iqChar = 0;
                        bool iTriple = false, iFStr = false;
                        if (matchStringStart(expr, k, iqPos, iqChar, iTriple, iFStr)) {
                            k = skipStringLiteral(expr, iqPos, iqChar, iTriple);
                            continue;
                        }
                        if (ic == '(' || ic == '[') {
                            ++parenDepth;
                        } else if (ic == ')' || ic == ']') {
                            if (parenDepth > 0) --parenDepth;
                        } else if (ic == '{') {
                            ++braceDepth;
                        } else if (ic == '}') {
                            --braceDepth;
                            if (braceDepth == 0) break;
                        } else if (braceDepth == 1 && parenDepth == 0 && specSplit == std::string::npos) {
                            if (ic == ':' && !(k + 1 < contentEnd && expr[k + 1] == '=')) {
                                specSplit = k;
                            } else if (ic == '!' && k + 1 < contentEnd &&
                                       (expr[k + 1] == 'r' || expr[k + 1] == 's' || expr[k + 1] == 'a') &&
                                       !(k + 2 < contentEnd && isIdentChar(expr[k + 2]))) {
                                specSplit = k;
                            }
                        }
                        ++k;
                    }
                    if (braceDepth == 0) {
                        out.push_back('{');
                        const size_t exprEnd = (specSplit != std::string::npos) ? specSplit : k;
                        const std::string innerExpr = expr.substr(j + 1, exprEnd - (j + 1));
                        out += substituteIdentifiers(innerExpr, mapping, depth + 1);
                        if (specSplit != std::string::npos) {
                            out.append(expr, specSplit, k - specSplit);
                        }
                        out.push_back('}');
                        j = k + 1;
                        continue;
                    }
                }
                out.push_back(fc);
                ++j;
            }
            out.append(expr, contentEnd, endStr - contentEnd);
            i = endStr;
            continue;
        }

        // 3. Identifier token
        if (isIdentStart(c)) {
            const size_t tokStart = i;
            ++i;
            while (i < n && isIdentChar(expr[i])) ++i;
            const std::string ident = expr.substr(tokStart, i - tokStart);

            auto it = mapping.find(ident);
            if (it == mapping.end()) {
                out += ident;
                continue;
            }

            // Negative Guard 1: attribute access (`.x`)
            bool isAttribute = false;
            {
                size_t p = tokStart;
                while (p > 0 && (expr[p - 1] == ' ' || expr[p - 1] == '\t')) --p;
                if (p > 0 && expr[p - 1] == '.') {
                    isAttribute = true;
                }
            }

            // Negative Guard 2: keyword argument name (`x=val`, NOT `x==val`)
            bool isKwargName = false;
            {
                size_t q = i;
                while (q < n && (expr[q] == ' ' || expr[q] == '\t')) ++q;
                if (q < n && expr[q] == '=' && !(q + 1 < n && expr[q + 1] == '=')) {
                    isKwargName = true;
                }
            }

            if (isAttribute || isKwargName) {
                out += ident;
            } else {
                out += it->second;
            }
            continue;
        }

        out.push_back(c);
        ++i;
    }

    return out;
}

struct CompClause {
    std::string rawTarget;
    std::string rawIter;
    std::string rawFilters; // starts with "if ..." or empty
};

inline bool matchKeywordAt(const std::string& s, size_t pos, const char* kw, size_t kwLen) {
    if (pos + kwLen > s.size()) return false;
    if (s.compare(pos, kwLen, kw) != 0) return false;
    if (pos > 0 && isIdentChar(s[pos - 1])) return false;
    if (pos + kwLen < s.size() && isIdentChar(s[pos + kwLen])) return false;
    return true;
}

/**
 * Parses a comprehension interior (`expr for t1 in it1 [if ...] [for t2 in it2 ...]`).
 * Returns false if the interior is not a valid comprehension.
 */
inline bool parseComprehensionInterior(
    const std::string& interior,
    std::string& outHead,
    std::vector<CompClause>& outClauses
) {
    outHead.clear();
    outClauses.clear();

    const size_t n = interior.size();
    std::vector<size_t> forPositions;
    bool hasInvalidHeadToken = false;

    int depth = 0;
    size_t i = 0;
    while (i < n) {
        const char c = interior[i];
        if (c == '#') {
            while (i < n && interior[i] != '\n') ++i;
            continue;
        }
        size_t qPos = 0;
        char qChar = 0;
        bool isTriple = false, isFStr = false;
        if (matchStringStart(interior, i, qPos, qChar, isTriple, isFStr)) {
            i = skipStringLiteral(interior, qPos, qChar, isTriple);
            continue;
        }
        if (c == '(' || c == '[' || c == '{') {
            ++depth;
        } else if (c == ')' || c == ']' || c == '}') {
            if (depth > 0) --depth;
        } else if (depth == 0) {
            if (matchKeywordAt(interior, i, "for", 3)) {
                forPositions.push_back(i);
                i += 3;
                continue;
            }
            if (forPositions.empty()) {
                if (c == ';' || c == ',') {
                    hasInvalidHeadToken = true;
                } else if (c == '=' && !(i + 1 < n && interior[i + 1] == '=') &&
                           !(i > 0 && (interior[i - 1] == '=' || interior[i - 1] == '!' ||
                                       interior[i - 1] == '<' || interior[i - 1] == '>' ||
                                       interior[i - 1] == ':'))) {
                    hasInvalidHeadToken = true;
                }
            }
        }
        ++i;
    }

    if (forPositions.empty() || hasInvalidHeadToken) return false;
    outHead = trimAllWs(interior.substr(0, forPositions[0]));
    if (outHead.empty()) return false;

    for (size_t cIdx = 0; cIdx < forPositions.size(); ++cIdx) {
        const size_t clauseStart = forPositions[cIdx] + 3;
        const size_t clauseEnd = (cIdx + 1 < forPositions.size()) ? forPositions[cIdx + 1] : n;

        // Find top-level `in` inside [clauseStart..clauseEnd)
        size_t inPos = std::string::npos;
        size_t ifPos = std::string::npos;
        int cDepth = 0;
        size_t p = clauseStart;
        while (p < clauseEnd) {
            const char ch = interior[p];
            if (ch == '#') {
                while (p < clauseEnd && interior[p] != '\n') ++p;
                continue;
            }
            size_t qPos = 0;
            char qChar = 0;
            bool isTriple = false, isFStr = false;
            if (matchStringStart(interior, p, qPos, qChar, isTriple, isFStr)) {
                p = skipStringLiteral(interior, qPos, qChar, isTriple);
                continue;
            }
            if (ch == '(' || ch == '[' || ch == '{') {
                ++cDepth;
            } else if (ch == ')' || ch == ']' || ch == '}') {
                if (cDepth > 0) --cDepth;
            } else if (cDepth == 0) {
                if (inPos == std::string::npos && matchKeywordAt(interior, p, "in", 2)) {
                    inPos = p;
                    p += 2;
                    continue;
                }
                if (inPos != std::string::npos && ifPos == std::string::npos &&
                    matchKeywordAt(interior, p, "if", 2)) {
                    ifPos = p;
                    break;
                }
            }
            ++p;
        }

        if (inPos == std::string::npos) return false;
        CompClause clause;
        clause.rawTarget = trimAllWs(interior.substr(clauseStart, inPos - clauseStart));
        if (ifPos != std::string::npos) {
            clause.rawIter = trimAllWs(interior.substr(inPos + 2, ifPos - (inPos + 2)));
            clause.rawFilters = trimAllWs(interior.substr(ifPos, clauseEnd - ifPos));
        } else {
            clause.rawIter = trimAllWs(interior.substr(inPos + 2, clauseEnd - (inPos + 2)));
            clause.rawFilters.clear();
        }
        if (clause.rawTarget.empty() || clause.rawIter.empty()) return false;
        outClauses.push_back(std::move(clause));
    }

    return !outClauses.empty();
}

inline std::string tryRewriteComprehensionInterior(
    const std::string& interior,
    int& compCounter
) {
    std::string head;
    std::vector<CompClause> clauses;
    if (!parseComprehensionInterior(interior, head, clauses)) {
        return interior;
    }

    bool anyNested = false;
    for (const auto& cl : clauses) {
        if (containsGrouping(cl.rawTarget)) {
            anyNested = true;
            break;
        }
    }
    if (!anyNested) return interior;

    const int savedCounter = compCounter;
    std::unordered_map<std::string, std::string> activeMap;
    std::vector<std::string> rebuiltClauses;
    rebuiltClauses.reserve(clauses.size());

    for (const auto& cl : clauses) {
        // Rewrite iterable using PREVIOUS clauses' mapping (before binding this clause's targets)
        const std::string rewrittenIter = substituteIdentifiers(cl.rawIter, activeMap);

        std::string target = trimAllWs(cl.rawTarget);
        int unwrapGuard = 0;
        while (hasMatchingOuterGrouping(target)) {
            if (++unwrapGuard > kMaxNestingDepth) {
                compCounter = savedCounter;
                return interior;
            }
            target = trimAllWs(target.substr(1, target.size() - 2));
        }

        bool hasTrailingComma = false;
        std::vector<std::string> items = splitTopLevelTarget(target, &hasTrailingComma);
        if (items.empty()) {
            compCounter = savedCounter;
            return interior;
        }

        std::string flatTarget;
        std::unordered_map<std::string, std::string> clauseMappings;
        std::vector<std::string> flatBoundNames;

        for (size_t idx = 0; idx < items.size(); ++idx) {
            if (idx > 0) flatTarget += ", ";
            const std::string& item = items[idx];
            if (item.empty()) {
                compCounter = savedCounter;
                return interior;
            }
            if (hasMatchingOuterGrouping(item)) {
                const std::string tmp = "_pk_c" + std::to_string(compCounter++);
                flatTarget += tmp;
                if (!mapNestedGroupIndices(item.substr(1, item.size() - 2), tmp, clauseMappings, 1)) {
                    compCounter = savedCounter;
                    return interior;
                }
            } else if (containsGrouping(item)) {
                compCounter = savedCounter;
                return interior;
            } else {
                flatTarget += item;
                flatBoundNames.push_back(item);
            }
        }
        if (hasTrailingComma && items.size() == 1) {
            flatTarget += ",";
        }

        // Update activeMap: flat targets shadow previous clause bindings, then add new nested mappings
        for (const auto& nm : flatBoundNames) {
            activeMap.erase(nm);
        }
        for (const auto& kv : clauseMappings) {
            activeMap[kv.first] = kv.second;
        }

        std::string built = "for " + flatTarget + " in " + rewrittenIter;
        if (!cl.rawFilters.empty()) {
            built += " " + substituteIdentifiers(cl.rawFilters, activeMap);
        }
        rebuiltClauses.push_back(std::move(built));
    }

    const std::string rewrittenHead = substituteIdentifiers(head, activeMap);
    std::string result = rewrittenHead;
    for (const auto& rc : rebuiltClauses) {
        result += " " + rc;
    }
    return result;
}

inline std::string rewriteComprehensionsInSpan(
    const std::string& text,
    int& compCounter,
    int depth
) {
    if (text.empty() || depth > kMaxNestingDepth) return text;

    std::string out;
    out.reserve(text.size() + 32);
    const size_t n = text.size();
    size_t i = 0;

    while (i < n) {
        const char c = text[i];
        if (c == '#') {
            const size_t start = i;
            while (i < n && text[i] != '\n') ++i;
            out.append(text, start, i - start);
            continue;
        }
        size_t qPos = 0;
        char qChar = 0;
        bool isTriple = false, isFStr = false;
        if (matchStringStart(text, i, qPos, qChar, isTriple, isFStr)) {
            const size_t endStr = skipStringLiteral(text, qPos, qChar, isTriple);
            out.append(text, i, endStr - i);
            i = endStr;
            continue;
        }
        if (c == '[' || c == '{' || c == '(') {
            const size_t closePos = findMatchingCloseBracket(text, i);
            if (closePos != std::string::npos) {
                const std::string inner = text.substr(i + 1, closePos - i - 1);
                // Innermost-first so nested comprehensions handle shadowing cleanly
                const std::string innerProcessed = rewriteComprehensionsInSpan(inner, compCounter, depth + 1);
                const std::string finalInner = tryRewriteComprehensionInterior(innerProcessed, compCounter);
                out.push_back(c);
                out += finalInner;
                out.push_back(text[closePos]);
                i = closePos + 1;
                continue;
            }
        }
        out.push_back(c);
        ++i;
    }
    return out;
}

// ---------- Stage 1 Helpers: Line-Level for-Loop & Standalone Assignment Parsing ----------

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
            if (c == '#') return;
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
            if (prevOk && nextOk) return i;
        }
    }
    return std::string::npos;
}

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

inline void trackDepthOnly(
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
            if (c == '#') return;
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
            }
            ++i;
        }
    }
}

/**
 * Finds a single top-level assignment `=` on a statement line (skipping `==`, `!=`, `<=`, `>=`,
 * `+=`, `-=`, `*=`, `/=`, `%=`, `&=`, `|=`, `^=`, `:=`, strings, comments, and `(...)`/`[...]`/`{...}`).
 * Returns `std::string::npos` if none or if there is a chained top-level `=` or top-level `;`.
 */
inline size_t findTopLevelStandaloneAssignEq(const std::string& line, size_t fromPos) {
    int depth = 0;
    char quote = 0;
    size_t foundPos = std::string::npos;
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
        if (c == '#') break;
        if (c == '\'' || c == '"') {
            quote = c;
            continue;
        }
        if (c == '(' || c == '[' || c == '{') {
            ++depth;
        } else if (c == ')' || c == ']' || c == '}') {
            if (depth > 0) --depth;
        } else if (depth == 0) {
            if (c == ';') return std::string::npos;
            if (c == '=') {
                const char prev = (i > fromPos) ? line[i - 1] : ' ';
                const char next = (i + 1 < n) ? line[i + 1] : ' ';
                const bool isCompoundOrCmp =
                    next == '=' || prev == '=' || prev == '!' || prev == '<' || prev == '>' ||
                    prev == '+' || prev == '-' || prev == '*' || prev == '/' || prev == '%' ||
                    prev == '&' || prev == '|' || prev == '^' || prev == ':';
                if (!isCompoundOrCmp) {
                    if (foundPos != std::string::npos) {
                        // Chained assignment `a = b = c` — skip safely
                        return std::string::npos;
                    }
                    foundPos = i;
                }
            }
        }
    }
    return foundPos;
}

inline bool startsWithStatementKeyword(const std::string& line, size_t contentStart) {
    static const char* kKeywords[] = {
        "def", "class", "if", "elif", "else", "while", "return", "yield",
        "assert", "raise", "import", "from", "except", "with", "del", "global",
        "nonlocal", "try", "finally", "lambda", "async", "await"
    };
    for (const char* kw : kKeywords) {
        size_t len = 0;
        while (kw[len] != '\0') ++len;
        if (contentStart + len <= line.size() &&
            line.compare(contentStart, len, kw) == 0 &&
            (contentStart + len == line.size() || !isIdentChar(line[contentStart + len]))) {
            return true;
        }
    }
    return false;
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
 * Clean-room PocketPy v2.2.0 compatibility pre-processor:
 * 1. Pass 1 — Comprehension & Generator Unpack Rewriter:
 *    Rewrites nested tuple/list unpacking inside `[...]`, `{...}`, `{k: v ...}`, and `(...)`
 *    comprehensions (including multi-`for`, `if` filters, multi-level nesting, and f-string `{...}`
 *    interpolations) using unique `_pk_c0..` temp variables with strict negative guards.
 * 2. Pass 2 — Iterative Multi-Level `for` Loop & Standalone Assignment Flattener:
 *    Iteratively flattens arbitrarily deep nested tuple/list unpacking in `for` loops
 *    (multi-line, single-line, multi-line iterables, trailing commas, 1-element tuples) and
 *    standalone unpacking assignments (`a, (b, (c, d)) = row`) using unique `_pk_u0..` temp vars.
 */
inline std::string rewriteNestedTupleForLoops(const std::string& source) {
    if (source.empty()) return source;

    // Normalize line endings (\r\n and \r -> \n)
    std::string normalized;
    normalized.reserve(source.size());
    for (size_t i = 0; i < source.size(); ++i) {
        if (source[i] == '\r') {
            normalized.push_back('\n');
            if (i + 1 < source.size() && source[i + 1] == '\n') ++i;
        } else {
            normalized.push_back(source[i]);
        }
    }

    // Pass 1: Comprehension & Generator Unpack Rewriter
    int compCounter = 0;
    const std::string afterComps = detail::rewriteComprehensionsInSpan(normalized, compCounter, 0);

    // Split into lines for Pass 2
    std::vector<std::string> lines;
    {
        size_t start = 0;
        const size_t n = afterComps.size();
        for (size_t i = 0; i < n; ++i) {
            if (afterComps[i] == '\n') {
                lines.push_back(afterComps.substr(start, i - start));
                start = i + 1;
            }
        }
        lines.push_back(afterComps.substr(start));
    }

    std::vector<std::string> out;
    out.reserve(lines.size() + 24);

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
        if (contentStart >= line.size() || line[contentStart] == '#') {
            out.push_back(line);
            ++i;
            continue;
        }

        // Case A: `for <target> in <iterable>:`
        const bool startsWithFor =
            contentStart + 4 <= line.size() &&
            line.compare(contentStart, 3, "for") == 0 &&
            (line[contentStart + 3] == ' ' || line[contentStart + 3] == '\t');

        if (startsWithFor) {
            const size_t targetStart = contentStart + 3;
            const size_t inPos = detail::findTopLevelInKeyword(line, targetStart);
            if (inPos != std::string::npos) {
                const std::string rawTarget = detail::trimHoriz(line.substr(targetStart, inPos - targetStart));
                if (detail::containsGrouping(rawTarget)) {
                    int savedCounter = tempCounter;
                    std::string flatTarget;
                    std::vector<std::string> unpackStmts;
                    if (detail::flattenTargetIterative(rawTarget, tempCounter, flatTarget, unpackStmts)) {
                        int bracketDepth = 0;
                        char iterTripleQuote = 0;
                        const size_t afterIn = inPos + 2;
                        const size_t colonPos = detail::findHeaderColonTrackingDepth(
                            line, afterIn, bracketDepth, iterTripleQuote
                        );

                        if (colonPos != std::string::npos) {
                            const std::string iterablePart = detail::trimHoriz(line.substr(afterIn, colonPos - afterIn));
                            const std::string afterColon = line.substr(colonPos + 1);
                            const std::string afterColonTrimmed = detail::trimHoriz(afterColon);

                            if (afterColonTrimmed.empty() || afterColonTrimmed[0] == '#') {
                                out.push_back(indent + "for " + flatTarget + " in " + iterablePart + ":" + afterColon);
                                if (!unpackStmts.empty()) {
                                    const std::string bodyIndent = detail::determineBodyIndent(lines, i, indent);
                                    for (const auto& stmt : unpackStmts) {
                                        out.push_back(bodyIndent + stmt);
                                    }
                                }
                            } else {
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

                        if (bracketDepth > 0 || iterTripleQuote != 0) {
                            const std::string restFirstLine = detail::trimHoriz(line.substr(afterIn));
                            out.push_back(indent + "for " + flatTarget + " in " + restFirstLine);
                            size_t k = i + 1;
                            bool closed = false;
                            while (k < lines.size()) {
                                const size_t kColon = detail::findHeaderColonTrackingDepth(
                                    lines[k], 0, bracketDepth, iterTripleQuote
                                );
                                if (kColon != std::string::npos) {
                                    const std::string beforeC = lines[k].substr(0, kColon + 1);
                                    const std::string afterC = lines[k].substr(kColon + 1);
                                    const std::string afterCTrimmed = detail::trimHoriz(afterC);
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

                        tempCounter = savedCounter;
                    }
                }
            }
            out.push_back(line);
            detail::advanceTripleQuoteState(line, tripleQuoteChar);
            ++i;
            continue;
        }

        // Case B: Standalone multi-level unpacking assignment (`a, (b, (c, d)) = row`)
        if (!detail::startsWithStatementKeyword(line, contentStart)) {
            const size_t eqPos = detail::findTopLevelStandaloneAssignEq(line, contentStart);
            if (eqPos != std::string::npos) {
                const std::string rawLhs = detail::trimHoriz(line.substr(contentStart, eqPos - contentStart));
                if (detail::containsGrouping(rawLhs)) {
                    int savedCounter = tempCounter;
                    std::string flatLhs;
                    std::vector<std::string> unpackStmts;
                    if (detail::flattenTargetIterative(rawLhs, tempCounter, flatLhs, unpackStmts)) {
                        const std::string rhsRest = detail::trimHoriz(line.substr(eqPos + 1));
                        if (!rhsRest.empty()) {
                            int rhsDepth = 0;
                            char rhsTriple = 0;
                            detail::trackDepthOnly(line, eqPos + 1, rhsDepth, rhsTriple);
                            out.push_back(indent + flatLhs + " = " + rhsRest);
                            if (rhsDepth == 0 && rhsTriple == 0) {
                                for (const auto& stmt : unpackStmts) {
                                    out.push_back(indent + stmt);
                                }
                                ++i;
                                continue;
                            } else {
                                // Multi-line RHS: emit continuation lines until depth closes, then unpack
                                size_t k = i + 1;
                                while (k < lines.size() && (rhsDepth > 0 || rhsTriple != 0)) {
                                    out.push_back(lines[k]);
                                    detail::trackDepthOnly(lines[k], 0, rhsDepth, rhsTriple);
                                    ++k;
                                }
                                if (rhsDepth == 0 && rhsTriple == 0) {
                                    for (const auto& stmt : unpackStmts) {
                                        out.push_back(indent + stmt);
                                    }
                                }
                                tripleQuoteChar = rhsTriple;
                                i = k;
                                continue;
                            }
                        }
                        tempCounter = savedCounter;
                    }
                }
            }
        }

        out.push_back(line);
        detail::advanceTripleQuoteState(line, tripleQuoteChar);
        ++i;
    }

    std::string result;
    result.reserve(afterComps.size() + 64);
    for (size_t idx = 0; idx < out.size(); ++idx) {
        if (idx > 0) result.push_back('\n');
        result += out[idx];
    }
    return result;
}

} // namespace draftrig_py
