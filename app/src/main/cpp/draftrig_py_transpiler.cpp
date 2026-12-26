#include "draftrig_py_transpiler.h"

#include <algorithm>
#include <cctype>
#include <chrono>
#include <cstdint>
#include <deque>
#include <list>
#include <mutex>
#include <sstream>
#include <unordered_map>
#include <unordered_set>
#include <utility>

namespace draftrig_py {

namespace {

constexpr int kMaxNestingDepth = 16;
constexpr size_t kLruCacheCapacity = 16;

struct TrackedLine {
    std::string text;
    int origLine = 1;
};

// ---------- Basic Character & String Helpers ----------

inline bool isIdentStart(char c) {
    const unsigned char uc = static_cast<unsigned char>(c);
    return std::isalpha(uc) != 0 || c == '_';
}

inline bool isIdentChar(char c) {
    const unsigned char uc = static_cast<unsigned char>(c);
    return std::isalnum(uc) != 0 || c == '_';
}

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

inline bool matchKeywordAt(const std::string& s, size_t pos, const char* kw, size_t kwLen) {
    if (pos + kwLen > s.size()) return false;
    if (s.compare(pos, kwLen, kw) != 0) return false;
    if (pos > 0 && isIdentChar(s[pos - 1])) return false;
    if (pos + kwLen < s.size() && isIdentChar(s[pos + kwLen])) return false;
    return true;
}

struct StringMatch {
    size_t prefixStart = 0;
    size_t quotePos = 0;
    char quoteChar = 0;
    bool isTriple = false;
    bool isRaw = false;
    bool isFString = false;
    bool isBytes = false;
};

inline bool matchStringStart(const std::string& s, size_t pos, StringMatch& out) {
    const size_t n = s.size();
    if (pos >= n) return false;

    out = StringMatch{};
    out.prefixStart = pos;
    size_t q = pos;

    if (s[pos] == '\'' || s[pos] == '"') {
        q = pos;
    } else if (isStringPrefixChar(s[pos]) && (pos == 0 || !isIdentChar(s[pos - 1]))) {
        if (pos + 1 < n && (s[pos + 1] == '\'' || s[pos + 1] == '"')) {
            const char lc = static_cast<char>(std::tolower(static_cast<unsigned char>(s[pos])));
            out.isFString = (lc == 'f');
            out.isRaw = (lc == 'r');
            out.isBytes = (lc == 'b');
            q = pos + 1;
        } else if (pos + 2 < n && isValidTwoCharPrefix(s[pos], s[pos + 1]) &&
                   (s[pos + 2] == '\'' || s[pos + 2] == '"')) {
            const char la = static_cast<char>(std::tolower(static_cast<unsigned char>(s[pos])));
            const char lb = static_cast<char>(std::tolower(static_cast<unsigned char>(s[pos + 1])));
            out.isFString = (la == 'f' || lb == 'f');
            out.isRaw = (la == 'r' || lb == 'r');
            out.isBytes = (la == 'b' || lb == 'b');
            q = pos + 2;
        } else {
            return false;
        }
    } else {
        return false;
    }

    out.quotePos = q;
    out.quoteChar = s[q];
    out.isTriple = (q + 2 < n && s[q + 1] == out.quoteChar && s[q + 2] == out.quoteChar);
    return true;
}

inline size_t skipStringLiteral(const std::string& s, const StringMatch& sm) {
    const size_t n = s.size();
    size_t i = sm.quotePos + (sm.isTriple ? 3 : 1);
    while (i < n) {
        const char c = s[i];
        if (c == '\\') {
            if (i + 1 < n) {
                i += 2;
            } else {
                ++i;
            }
            continue;
        }
        if (sm.isTriple) {
            if (c == sm.quoteChar && i + 2 < n && s[i + 1] == sm.quoteChar && s[i + 2] == sm.quoteChar) {
                return i + 3;
            }
        } else {
            if (c == sm.quoteChar) {
                return i + 1;
            }
            if (c == '\n') {
                return i;
            }
        }
        ++i;
    }
    return n;
}

inline void advanceTripleQuoteState(const std::string& line, char& tripleQuoteChar) {
    const size_t n = line.size();
    size_t i = 0;
    while (i < n) {
        if (tripleQuoteChar != 0) {
            if (line[i] == '\\' && i + 1 < n) {
                i += 2;
                continue;
            }
            if (line[i] == tripleQuoteChar && i + 2 < n &&
                line[i + 1] == tripleQuoteChar && line[i + 2] == tripleQuoteChar) {
                tripleQuoteChar = 0;
                i += 3;
                continue;
            }
            ++i;
            continue;
        }
        if (line[i] == '#') return;
        StringMatch sm;
        if (matchStringStart(line, i, sm)) {
            if (sm.isTriple) {
                const size_t endStr = skipStringLiteral(line, sm);
                if (endStr <= sm.quotePos + 3 ||
                    !(endStr >= 3 && line[endStr - 1] == sm.quoteChar &&
                      line[endStr - 2] == sm.quoteChar && line[endStr - 3] == sm.quoteChar)) {
                    tripleQuoteChar = sm.quoteChar;
                    return;
                }
                i = endStr;
            } else {
                i = skipStringLiteral(line, sm);
            }
            continue;
        }
        ++i;
    }
}

inline int netBracketDelta(const std::string& line, char& tripleQuoteChar) {
    const size_t n = line.size();
    int delta = 0;
    size_t i = 0;
    while (i < n) {
        if (tripleQuoteChar != 0) {
            if (line[i] == '\\' && i + 1 < n) {
                i += 2;
                continue;
            }
            if (line[i] == tripleQuoteChar && i + 2 < n &&
                line[i + 1] == tripleQuoteChar && line[i + 2] == tripleQuoteChar) {
                tripleQuoteChar = 0;
                i += 3;
                continue;
            }
            ++i;
            continue;
        }
        if (line[i] == '#') break;
        StringMatch sm;
        if (matchStringStart(line, i, sm)) {
            if (sm.isTriple) {
                const size_t endStr = skipStringLiteral(line, sm);
                if (endStr <= sm.quotePos + 3 ||
                    !(endStr >= 3 && line[endStr - 1] == sm.quoteChar &&
                      line[endStr - 2] == sm.quoteChar && line[endStr - 3] == sm.quoteChar)) {
                    tripleQuoteChar = sm.quoteChar;
                    break;
                }
                i = endStr;
            } else {
                i = skipStringLiteral(line, sm);
            }
            continue;
        }
        const char c = line[i];
        if (c == '(' || c == '[' || c == '{') {
            ++delta;
        } else if (c == ')' || c == ']' || c == '}') {
            --delta;
        }
        ++i;
    }
    return delta;
}

inline std::string stripTrailingComment(const std::string& line, std::string* outComment = nullptr) {
    const size_t n = line.size();
    size_t i = 0;
    while (i < n) {
        if (line[i] == '#') {
            if (outComment) *outComment = line.substr(i);
            return line.substr(0, i);
        }
        StringMatch sm;
        if (matchStringStart(line, i, sm)) {
            i = skipStringLiteral(line, sm);
            continue;
        }
        ++i;
    }
    if (outComment) outComment->clear();
    return line;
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
        StringMatch sm;
        if (matchStringStart(s, i, sm)) {
            i = skipStringLiteral(s, sm);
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

inline std::vector<std::string> splitTopLevel(const std::string& text, char sep) {
    std::vector<std::string> parts;
    int depth = 0;
    size_t start = 0;
    const size_t n = text.size();
    size_t i = 0;
    while (i < n) {
        const char c = text[i];
        if (c == '#') {
            while (i < n && text[i] != '\n') ++i;
            continue;
        }
        StringMatch sm;
        if (matchStringStart(text, i, sm)) {
            i = skipStringLiteral(text, sm);
            continue;
        }
        if (c == '(' || c == '[' || c == '{') {
            ++depth;
        } else if (c == ')' || c == ']' || c == '}') {
            if (depth > 0) --depth;
        } else if (c == sep && depth == 0) {
            parts.push_back(trimAllWs(text.substr(start, i - start)));
            start = i + 1;
        }
        ++i;
    }
    parts.push_back(trimAllWs(text.substr(start)));
    return parts;
}

inline std::string determineBodyIndent(
    const std::vector<TrackedLine>& lines,
    size_t afterLineIdx,
    const std::string& headerIndent
) {
    const int headerWidth = visualIndentWidth(headerIndent);
    for (size_t j = afterLineIdx + 1; j < lines.size(); ++j) {
        if (isBlankOrCommentLine(lines[j].text)) continue;
        const std::string cand = leadingIndent(lines[j].text);
        if (visualIndentWidth(cand) > headerWidth) {
            return cand;
        }
        break;
    }
    return headerIndent + "    ";
}

inline size_t findBlockEnd(
    const std::vector<TrackedLine>& lines,
    size_t bodyStart,
    int parentIndentWidth
) {
    size_t idx = bodyStart;
    char tq = 0;
    while (idx < lines.size()) {
        if (tq != 0) {
            advanceTripleQuoteState(lines[idx].text, tq);
            ++idx;
            continue;
        }
        if (isBlankOrCommentLine(lines[idx].text)) {
            ++idx;
            continue;
        }
        const int w = visualIndentWidth(leadingIndent(lines[idx].text));
        if (w <= parentIndentWidth) {
            break;
        }
        advanceTripleQuoteState(lines[idx].text, tq);
        ++idx;
    }
    // Trim trailing blank lines belonging to outer scope separation
    while (idx > bodyStart && lines[idx - 1].text.empty()) {
        --idx;
    }
    return idx;
}

inline size_t findHeaderColon(const std::string& line, size_t fromPos) {
    int depth = 0;
    const size_t n = line.size();
    size_t i = fromPos;
    while (i < n) {
        const char c = line[i];
        if (c == '#') return std::string::npos;
        StringMatch sm;
        if (matchStringStart(line, i, sm)) {
            i = skipStringLiteral(line, sm);
            continue;
        }
        if (c == '(' || c == '[' || c == '{') {
            ++depth;
        } else if (c == ')' || c == ']' || c == '}') {
            if (depth > 0) --depth;
        } else if (c == ':' && depth == 0) {
            // Skip walrus `:=`
            if (i + 1 < n && line[i + 1] == '=') {
                i += 2;
                continue;
            }
            return i;
        }
        ++i;
    }
    return std::string::npos;
}

// ---------- Rewrite 11: Line Endings, Indentation Tabs, Raw-String Escaped Quotes, Continuation ----------

inline std::string fixRawStringEscapedQuotesInLine(const std::string& line) {
    std::string out;
    out.reserve(line.size());
    const size_t n = line.size();
    size_t i = 0;
    while (i < n) {
        if (line[i] == '#') {
            out.append(line, i, n - i);
            break;
        }
        StringMatch sm;
        if (matchStringStart(line, i, sm)) {
            const size_t endStr = skipStringLiteral(line, sm);
            if (sm.isRaw && !sm.isTriple && !sm.isFString && endStr > sm.quotePos + 1) {
                const std::string inner = line.substr(sm.quotePos + 1, endStr - sm.quotePos - 2);
                // Check if raw string contains `\<quoteChar>` which PocketPy raw parser can mis-terminate
                bool hasEscapedQuote = false;
                for (size_t k = 0; k + 1 < inner.size(); ++k) {
                    if (inner[k] == '\\' && inner[k + 1] == sm.quoteChar) {
                        hasEscapedQuote = true;
                        break;
                    }
                }
                if (hasEscapedQuote) {
                    // Convert raw string to regular string preserving exact CPython characters
                    if (sm.isBytes) out.push_back('b');
                    out.push_back(sm.quoteChar);
                    for (size_t k = 0; k < inner.size(); ++k) {
                        const char ch = inner[k];
                        if (ch == '\\') {
                            if (k + 1 < inner.size() && inner[k + 1] == sm.quoteChar) {
                                // In Python `r"a\"b"` actually contains literal `\` followed by `"`!
                                out += "\\\\\\";
                                out.push_back(sm.quoteChar);
                                ++k;
                            } else {
                                out += "\\\\";
                            }
                        } else {
                            out.push_back(ch);
                        }
                    }
                    out.push_back(sm.quoteChar);
                    i = endStr;
                    continue;
                }
            }
            out.append(line, i, endStr - i);
            i = endStr;
            continue;
        }
        out.push_back(line[i]);
        ++i;
    }
    return out;
}

inline std::vector<TrackedLine> passNormalizeIndentRawAndContinuations(const std::string& rawSource) {
    // 1. Split normalized LF lines with 1-based origLine
    std::vector<TrackedLine> rawLines;
    {
        std::string cur;
        int lineNo = 1;
        for (size_t i = 0; i < rawSource.size(); ++i) {
            const char c = rawSource[i];
            if (c == '\r') {
                rawLines.push_back(TrackedLine{std::move(cur), lineNo++});
                cur.clear();
                if (i + 1 < rawSource.size() && rawSource[i + 1] == '\n') ++i;
            } else if (c == '\n') {
                rawLines.push_back(TrackedLine{std::move(cur), lineNo++});
                cur.clear();
            } else {
                cur.push_back(c);
            }
        }
        rawLines.push_back(TrackedLine{std::move(cur), lineNo});
    }

    // 2. Leading tab -> 4 spaces (outside triple-quoted strings) + raw-string escaped quote fix
    std::vector<TrackedLine> cleanLines;
    cleanLines.reserve(rawLines.size());
    char tq = 0;
    for (const auto& tl : rawLines) {
        if (tq != 0) {
            cleanLines.push_back(tl);
            advanceTripleQuoteState(tl.text, tq);
            continue;
        }
        std::string line = tl.text;
        // Expand leading tabs to 4 spaces
        size_t wsEnd = 0;
        while (wsEnd < line.size() && (line[wsEnd] == ' ' || line[wsEnd] == '\t')) ++wsEnd;
        if (wsEnd > 0) {
            std::string newIndent;
            newIndent.reserve(wsEnd * 4);
            for (size_t k = 0; k < wsEnd; ++k) {
                if (line[k] == '\t') {
                    newIndent += "    ";
                } else {
                    newIndent.push_back(' ');
                }
            }
            line = newIndent + line.substr(wsEnd);
        }
        line = fixRawStringEscapedQuotesInLine(line);
        cleanLines.push_back(TrackedLine{line, tl.origLine});
        advanceTripleQuoteState(line, tq);
    }

    // 3. Join explicit `\` continuations and implicit multi-line `() [] {}` statements
    // (joining ensures multi-line `def`, `for`, `with`, generator calls, and comprehensions
    //  are parsed accurately in a single logical line while preserving start origLine)
    std::vector<TrackedLine> joined;
    joined.reserve(cleanLines.size());
    tq = 0;
    size_t i = 0;
    while (i < cleanLines.size()) {
        if (tq != 0) {
            joined.push_back(cleanLines[i]);
            advanceTripleQuoteState(cleanLines[i].text, tq);
            ++i;
            continue;
        }

        const int startOrigLine = cleanLines[i].origLine;
        std::string acc = cleanLines[i].text;
        char localTq = 0;
        int depth = netBracketDelta(acc, localTq);

        // Explicit backslash continuation outside comments/strings
        auto endsWithBackslash = [](const std::string& s) -> bool {
            std::string codeOnly = stripTrailingComment(s);
            size_t e = codeOnly.size();
            while (e > 0 && (codeOnly[e - 1] == ' ' || codeOnly[e - 1] == '\t')) --e;
            return e > 0 && codeOnly[e - 1] == '\\';
        };

        if (localTq != 0) {
            // Line opened a triple-quoted string that continues across lines; do NOT flatten it
            joined.push_back(cleanLines[i]);
            tq = localTq;
            ++i;
            continue;
        }

        bool continued = false;
        while ((depth > 0 || endsWithBackslash(acc)) && i + 1 < cleanLines.size()) {
            // Strip comment from current part before appending next line
            std::string noComment = stripTrailingComment(acc);
            if (endsWithBackslash(noComment)) {
                size_t e = noComment.size();
                while (e > 0 && (noComment[e - 1] == ' ' || noComment[e - 1] == '\t')) --e;
                if (e > 0 && noComment[e - 1] == '\\') {
                    noComment.erase(e - 1);
                }
            }
            ++i;
            const std::string nextPart = trimHoriz(stripTrailingComment(cleanLines[i].text));
            char nextTq = 0;
            const int nextDelta = netBracketDelta(cleanLines[i].text, nextTq);
            if (nextTq != 0) {
                // Multi-line triple-quoted string inside parens — emit safely without corrupting
                acc = noComment + "\n" + cleanLines[i].text;
                depth += nextDelta;
                tq = nextTq;
                continued = true;
                break;
            }
            if (!nextPart.empty()) {
                acc = noComment + " " + nextPart;
            } else {
                acc = noComment;
            }
            depth += nextDelta;
            continued = true;
        }

        if (continued && tq != 0) {
            // Split back if we had an embedded multiline triple string
            joined.push_back(TrackedLine{acc, startOrigLine});
        } else {
            joined.push_back(TrackedLine{acc, startOrigLine});
        }
        ++i;
    }

    return joined;
}

// ---------- Rewrite 12: Implicit adjacent string literal concatenation ----------
// Converts CPython-style adjacent string literals (`'a' 'b'`, `f"{x}" 'y'`, `b'a' b'b'`,
// and Pass-0-joined multi-line parenthesized strings) into `('a' + 'b')` so PocketPy v2.2.0
// evaluates them with exact CPython precedence (tighter than `*`, `+`, etc.).

inline bool isStringLiteralClosed(const std::string& s, const StringMatch& sm, size_t endStr) {
    if (sm.isTriple) {
        if (endStr < sm.quotePos + 6) return false;
        if (s[endStr - 1] != sm.quoteChar ||
            s[endStr - 2] != sm.quoteChar ||
            s[endStr - 3] != sm.quoteChar) {
            return false;
        }
        size_t bs = 0;
        size_t k = endStr - 3;
        while (k > sm.quotePos + 3 && s[k - 1] == '\\') {
            ++bs;
            --k;
        }
        return (bs % 2 == 0);
    }
    if (endStr < sm.quotePos + 2) return false;
    if (s[endStr - 1] != sm.quoteChar) return false;
    size_t bs = 0;
    size_t k = endStr - 1;
    while (k > sm.quotePos + 1 && s[k - 1] == '\\') {
        ++bs;
        --k;
    }
    return (bs % 2 == 0);
}

inline std::string rewriteImplicitStringConcatInLine(const std::string& line) {
    if (line.find('\'') == std::string::npos && line.find('"') == std::string::npos) {
        return line;
    }

    const size_t n = line.size();
    std::string out;
    out.reserve(n + 16);
    bool changed = false;

    size_t i = 0;
    while (i < n) {
        if (line[i] == '#') {
            out.append(line, i, n - i);
            break;
        }

        StringMatch sm0;
        if (!matchStringStart(line, i, sm0)) {
            out.push_back(line[i]);
            ++i;
            continue;
        }

        const size_t end0 = skipStringLiteral(line, sm0);
        if (!isStringLiteralClosed(line, sm0, end0)) {
            out.append(line, i, n - i);
            break;
        }

        std::vector<std::pair<size_t, size_t>> run;
        run.emplace_back(i, end0);
        const bool baseIsBytes = sm0.isBytes;
        size_t cur = end0;
        bool hitUnclosedNext = false;
        size_t unclosedStart = 0;

        while (cur < n) {
            size_t peek = cur;
            while (peek < n && (line[peek] == ' ' || line[peek] == '\t')) {
                ++peek;
            }
            if (peek >= n || line[peek] == '#') {
                break;
            }
            StringMatch smK;
            if (!matchStringStart(line, peek, smK)) {
                break;
            }
            if (smK.isBytes != baseIsBytes) {
                break;
            }
            const size_t endK = skipStringLiteral(line, smK);
            if (!isStringLiteralClosed(line, smK, endK)) {
                hitUnclosedNext = true;
                unclosedStart = peek;
                break;
            }
            run.emplace_back(peek, endK);
            cur = endK;
        }

        if (run.size() >= 2) {
            changed = true;
            out.push_back('(');
            for (size_t r = 0; r < run.size(); ++r) {
                if (r > 0) {
                    out += " + ";
                }
                out.append(line, run[r].first, run[r].second - run[r].first);
            }
            out.push_back(')');
        } else {
            out.append(line, run[0].first, run[0].second - run[0].first);
        }

        if (hitUnclosedNext) {
            out.append(line, cur, unclosedStart - cur);
            out.append(line, unclosedStart, n - unclosedStart);
            break;
        }
        i = cur;
    }

    return changed ? out : line;
}

// ---------- Rewrite 9: Debug f-strings `f"{x=}"`, `f"{val=:.3f}"` ----------

inline std::string rewriteDebugFStringsInText(const std::string& text, int depth = 0) {
    if (text.empty() || depth > kMaxNestingDepth) return text;
    std::string out;
    out.reserve(text.size() + 16);
    const size_t n = text.size();
    size_t i = 0;

    while (i < n) {
        if (text[i] == '#') {
            out.append(text, i, n - i);
            break;
        }
        StringMatch sm;
        if (matchStringStart(text, i, sm)) {
            const size_t endStr = skipStringLiteral(text, sm);
            if (!sm.isFString) {
                out.append(text, i, endStr - i);
                i = endStr;
                continue;
            }
            const size_t qLen = sm.isTriple ? 3 : 1;
            const size_t contentStart = sm.quotePos + qLen;
            const size_t contentEnd = (endStr >= contentStart + qLen) ? (endStr - qLen) : endStr;
            out.append(text, i, contentStart - i);

            size_t j = contentStart;
            while (j < contentEnd) {
                const char fc = text[j];
                if (fc == '\\' && j + 1 < contentEnd) {
                    out.push_back(text[j]);
                    out.push_back(text[j + 1]);
                    j += 2;
                    continue;
                }
                if (fc == '{' && j + 1 < contentEnd && text[j + 1] == '{') {
                    out += "{{";
                    j += 2;
                    continue;
                }
                if (fc == '}' && j + 1 < contentEnd && text[j + 1] == '}') {
                    out += "}}";
                    j += 2;
                    continue;
                }
                if (fc == '{') {
                    int braceDepth = 1;
                    int parenDepth = 0;
                    size_t k = j + 1;
                    size_t eqPos = std::string::npos;
                    size_t specSplit = std::string::npos;
                    while (k < contentEnd && braceDepth > 0) {
                        const char ic = text[k];
                        StringMatch ism;
                        if (matchStringStart(text, k, ism)) {
                            k = skipStringLiteral(text, ism);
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
                        } else if (braceDepth == 1 && parenDepth == 0) {
                            if (specSplit == std::string::npos) {
                                if (ic == ':' && !(k + 1 < contentEnd && text[k + 1] == '=')) {
                                    specSplit = k;
                                } else if (ic == '!' && k + 1 < contentEnd &&
                                           (text[k + 1] == 'r' || text[k + 1] == 's' || text[k + 1] == 'a') &&
                                           !(k + 2 < contentEnd && isIdentChar(text[k + 2]))) {
                                    specSplit = k;
                                } else if (ic == '=') {
                                    const char prev = (k > j + 1) ? text[k - 1] : ' ';
                                    const char next = (k + 1 < contentEnd) ? text[k + 1] : ' ';
                                    if (prev != '=' && prev != '!' && prev != '<' && prev != '>' &&
                                        prev != ':' && next != '=') {
                                        eqPos = k;
                                    }
                                }
                            }
                        }
                        ++k;
                    }

                    if (braceDepth == 0 && eqPos != std::string::npos) {
                        // Verify only whitespace exists between eqPos+1 and specSplit (or k)
                        const size_t checkEnd = (specSplit != std::string::npos) ? specSplit : k;
                        bool onlyWsAfterEq = true;
                        for (size_t m = eqPos + 1; m < checkEnd; ++m) {
                            if (text[m] != ' ' && text[m] != '\t') {
                                onlyWsAfterEq = false;
                                break;
                            }
                        }
                        if (onlyWsAfterEq) {
                            const std::string rawExpr = text.substr(j + 1, eqPos - (j + 1));
                            const std::string trimmedExpr = trimAllWs(rawExpr);
                            const std::string afterEq = text.substr(eqPos + 1, checkEnd - (eqPos + 1));
                            const std::string spec = (specSplit != std::string::npos)
                                ? text.substr(specSplit, k - specSplit)
                                : std::string{};
                            // Escape any literal `{` / `}` inside the printed prefix label
                            for (char ch : rawExpr) {
                                if (ch == '{') out += "{{";
                                else if (ch == '}') out += "}}";
                                else out.push_back(ch);
                            }
                            out.push_back('=');
                            out += afterEq;
                            out.push_back('{');
                            out += rewriteDebugFStringsInText(trimmedExpr, depth + 1);
                            out += spec;
                            out.push_back('}');
                            j = k + 1;
                            continue;
                        }
                    }
                    if (braceDepth == 0) {
                        out.append(text, j, k - j + 1);
                        j = k + 1;
                        continue;
                    }
                }
                out.push_back(fc);
                ++j;
            }
            out.append(text, contentEnd, endStr - contentEnd);
            i = endStr;
            continue;
        }
        out.push_back(text[i]);
        ++i;
    }
    return out;
}

// ---------- Rewrite 7: `match` Variable Name Conflict ----------

inline bool isStructuralMatchHeaderLine(const std::string& line) {
    const std::string indent = leadingIndent(line);
    const size_t cs = indent.size();
    if (!matchKeywordAt(line, cs, "match", 5)) return false;
    // Must be followed by whitespace + expression + top-level `:`
    size_t after = cs + 5;
    if (after >= line.size() || (line[after] != ' ' && line[after] != '\t' && line[after] != '(')) {
        return false;
    }
    const std::string codeOnly = trimHoriz(stripTrailingComment(line.substr(after)));
    if (codeOnly.empty() || codeOnly.back() != ':') return false;
    // Ensure not `match = ...:` (impossible) or `match, a = ...`
    if (codeOnly[0] == '=' || codeOnly[0] == ',') return false;
    const size_t colonPos = findHeaderColon(line, after);
    return colonPos != std::string::npos;
}

inline std::string renameMatchIdentifierInLine(const std::string& line) {
    if (line.find("match") == std::string::npos) return line;
    const bool isMatchStmt = isStructuralMatchHeaderLine(line);
    const size_t indentLen = leadingIndent(line).size();

    std::string out;
    out.reserve(line.size() + 8);
    const size_t n = line.size();
    size_t i = 0;

    while (i < n) {
        if (line[i] == '#') {
            out.append(line, i, n - i);
            break;
        }
        StringMatch sm;
        if (matchStringStart(line, i, sm)) {
            const size_t endStr = skipStringLiteral(line, sm);
            // If f-string, rename inside `{...}` expressions too? Handle cleanly:
            if (!sm.isFString) {
                out.append(line, i, endStr - i);
                i = endStr;
                continue;
            }
            // For f-string, scan `{...}`
            const size_t qLen = sm.isTriple ? 3 : 1;
            const size_t contentStart = sm.quotePos + qLen;
            const size_t contentEnd = (endStr >= contentStart + qLen) ? (endStr - qLen) : endStr;
            out.append(line, i, contentStart - i);
            size_t j = contentStart;
            while (j < contentEnd) {
                if (line[j] == '{' && j + 1 < contentEnd && line[j + 1] == '{') {
                    out += "{{";
                    j += 2;
                    continue;
                }
                if (line[j] == '{') {
                    size_t k = j + 1;
                    int bd = 1;
                    while (k < contentEnd && bd > 0) {
                        if (line[k] == '{') ++bd;
                        else if (line[k] == '}') {
                            --bd;
                            if (bd == 0) break;
                        }
                        ++k;
                    }
                    if (bd == 0) {
                        out.push_back('{');
                        out += renameMatchIdentifierInLine(line.substr(j + 1, k - (j + 1)));
                        out.push_back('}');
                        j = k + 1;
                        continue;
                    }
                }
                out.push_back(line[j]);
                ++j;
            }
            out.append(line, contentEnd, endStr - contentEnd);
            i = endStr;
            continue;
        }
        if (isIdentStart(line[i])) {
            const size_t tokStart = i;
            ++i;
            while (i < n && isIdentChar(line[i])) ++i;
            const std::string ident = line.substr(tokStart, i - tokStart);
            if (ident == "match") {
                // Keep structural `match <expr>:` keyword at start of statement
                if (isMatchStmt && tokStart == indentLen) {
                    out += ident;
                    continue;
                }
                // Keep attribute access `.match` (e.g. `re.match(...)`)
                size_t p = tokStart;
                while (p > 0 && (line[p - 1] == ' ' || line[p - 1] == '\t')) --p;
                if (p > 0 && line[p - 1] == '.') {
                    out += ident;
                    continue;
                }
                out += "_dpy_match";
                continue;
            }
            out += ident;
            continue;
        }
        out.push_back(line[i]);
        ++i;
    }
    return out;
}

// ---------- Rewrite 10: Literal `bool` Arithmetic & Literal `bytes * n` ----------

struct SimpleTok {
    enum Kind { IDENT, NUMBER, STRING, BYTES, OP, LPAREN, RPAREN, OTHER };
    Kind kind = OTHER;
    std::string text;
    size_t start = 0;
    size_t end = 0;
};

inline bool isArithOpToken(const std::string& op) {
    return op == "+" || op == "-" || op == "*" || op == "/" || op == "//" || op == "%" || op == "**";
}

inline std::vector<SimpleTok> lexCodeSegment(const std::string& s) {
    std::vector<SimpleTok> toks;
    const size_t n = s.size();
    size_t i = 0;
    while (i < n) {
        if (s[i] == ' ' || s[i] == '\t') {
            ++i;
            continue;
        }
        if (s[i] == '#') break;
        StringMatch sm;
        if (matchStringStart(s, i, sm)) {
            const size_t endStr = skipStringLiteral(s, sm);
            toks.push_back(SimpleTok{
                sm.isBytes ? SimpleTok::BYTES : SimpleTok::STRING,
                s.substr(i, endStr - i),
                i,
                endStr
            });
            i = endStr;
            continue;
        }
        if (isIdentStart(s[i])) {
            const size_t st = i;
            ++i;
            while (i < n && isIdentChar(s[i])) ++i;
            toks.push_back(SimpleTok{SimpleTok::IDENT, s.substr(st, i - st), st, i});
            continue;
        }
        if (std::isdigit(static_cast<unsigned char>(s[i])) != 0) {
            const size_t st = i;
            ++i;
            while (i < n && (std::isalnum(static_cast<unsigned char>(s[i])) != 0 || s[i] == '.' || s[i] == '_')) {
                ++i;
            }
            toks.push_back(SimpleTok{SimpleTok::NUMBER, s.substr(st, i - st), st, i});
            continue;
        }
        // Multi-char operators
        if (i + 1 < n) {
            const std::string two = s.substr(i, 2);
            if (two == "**" || two == "//" || two == "==" || two == "!=" || two == "<=" ||
                two == ">=" || two == ":=" || two == "+=" || two == "-=" || two == "*=" ||
                two == "/=" || two == "%=" || two == "->") {
                toks.push_back(SimpleTok{SimpleTok::OP, two, i, i + 2});
                i += 2;
                continue;
            }
        }
        const char c = s[i];
        SimpleTok::Kind k = SimpleTok::OTHER;
        if (c == '(' || c == '[' || c == '{') k = SimpleTok::LPAREN;
        else if (c == ')' || c == ']' || c == '}') k = SimpleTok::RPAREN;
        else if (c == '+' || c == '-' || c == '*' || c == '/' || c == '%' || c == '=' ||
                 c == '<' || c == '>' || c == ',' || c == ':' || c == '.') {
            k = SimpleTok::OP;
        }
        toks.push_back(SimpleTok{k, std::string(1, c), i, i + 1});
        ++i;
    }
    return toks;
}

inline size_t findExprEndToken(const std::vector<SimpleTok>& toks, size_t startIdx) {
    if (startIdx >= toks.size()) return startIdx;
    size_t idx = startIdx;
    // Allow leading unary +/-
    while (idx < toks.size() && (toks[idx].text == "+" || toks[idx].text == "-")) ++idx;
    if (idx >= toks.size()) return startIdx;

    if (toks[idx].kind == SimpleTok::LPAREN) {
        int depth = 1;
        ++idx;
        while (idx < toks.size() && depth > 0) {
            if (toks[idx].kind == SimpleTok::LPAREN) ++depth;
            else if (toks[idx].kind == SimpleTok::RPAREN) --depth;
            ++idx;
        }
        return idx;
    }
    ++idx;
    // Follow attribute/call/index postfix chains: `obj.x`, `fn(a)`, `arr[0]`
    while (idx < toks.size()) {
        if (toks[idx].text == "." && idx + 1 < toks.size() && toks[idx + 1].kind == SimpleTok::IDENT) {
            idx += 2;
        } else if (toks[idx].kind == SimpleTok::LPAREN) {
            int depth = 1;
            ++idx;
            while (idx < toks.size() && depth > 0) {
                if (toks[idx].kind == SimpleTok::LPAREN) ++depth;
                else if (toks[idx].kind == SimpleTok::RPAREN) --depth;
                ++idx;
            }
        } else {
            break;
        }
    }
    return idx;
}

inline size_t findExprStartToken(const std::vector<SimpleTok>& toks, size_t endExclusive) {
    if (endExclusive == 0) return 0;
    size_t idx = endExclusive - 1;
    if (toks[idx].kind == SimpleTok::RPAREN) {
        int depth = 1;
        while (idx > 0 && depth > 0) {
            --idx;
            if (toks[idx].kind == SimpleTok::RPAREN) ++depth;
            else if (toks[idx].kind == SimpleTok::LPAREN) --depth;
        }
        // Include preceding call name if `fn(...)`
        if (idx > 0 && toks[idx - 1].kind == SimpleTok::IDENT) {
            --idx;
        }
    }
    while (idx >= 2 && toks[idx - 1].text == "." && toks[idx - 2].kind == SimpleTok::IDENT) {
        idx -= 2;
    }
    return idx;
}

inline std::string rewriteBoolArithAndBytesRepeatInLine(const std::string& line) {
    if (line.find("True") == std::string::npos && line.find("False") == std::string::npos &&
        line.find('*') == std::string::npos) {
        return line;
    }

    std::string comment;
    std::string code = stripTrailingComment(line, &comment);
    auto toks = lexCodeSegment(code);
    if (toks.empty()) return line;

    struct Patch {
        size_t start;
        size_t end;
        std::string replacement;
    };
    std::vector<Patch> patches;

    // 1. Literal bytes * n or n * literal bytes
    std::vector<bool> consumed(toks.size(), false);
    for (size_t i = 0; i < toks.size(); ++i) {
        if (consumed[i]) continue;
        if (toks[i].kind == SimpleTok::BYTES && i + 2 < toks.size() && toks[i + 1].text == "*") {
            const size_t rhsEnd = findExprEndToken(toks, i + 2);
            if (rhsEnd > i + 2) {
                const std::string bLit = code.substr(toks[i].start, toks[i].end - toks[i].start);
                const std::string nExpr = code.substr(toks[i + 2].start, toks[rhsEnd - 1].end - toks[i + 2].start);
                patches.push_back(Patch{
                    toks[i].start,
                    toks[rhsEnd - 1].end,
                    "_dpy_bytes_repeat(" + bLit + ", " + nExpr + ")"
                });
                for (size_t k = i; k < rhsEnd; ++k) consumed[k] = true;
            }
        } else if (toks[i].text == "*" && i + 1 < toks.size() && toks[i + 1].kind == SimpleTok::BYTES && i > 0) {
            const size_t lhsStart = findExprStartToken(toks, i);
            bool overlap = false;
            for (size_t k = lhsStart; k <= i + 1; ++k) {
                if (consumed[k]) overlap = true;
            }
            if (!overlap && lhsStart < i) {
                const std::string nExpr = code.substr(toks[lhsStart].start, toks[i - 1].end - toks[lhsStart].start);
                const std::string bLit = code.substr(toks[i + 1].start, toks[i + 1].end - toks[i + 1].start);
                patches.push_back(Patch{
                    toks[lhsStart].start,
                    toks[i + 1].end,
                    "_dpy_bytes_repeat(" + bLit + ", " + nExpr + ")"
                });
                for (size_t k = lhsStart; k <= i + 1; ++k) consumed[k] = true;
            }
        }
    }

    // 2. Literal True/False participating in arithmetic binary ops (+, -, *, /, //, %, **)
    for (size_t i = 0; i < toks.size(); ++i) {
        if (consumed[i]) continue;
        if (toks[i].kind == SimpleTok::IDENT && (toks[i].text == "True" || toks[i].text == "False")) {
            // Skip if already wrapped in `int(True)`
            if (i >= 2 && toks[i - 1].text == "(" && toks[i - 2].text == "int" &&
                i + 1 < toks.size() && toks[i + 1].text == ")") {
                continue;
            }
            const bool prevArith = (i > 0 && isArithOpToken(toks[i - 1].text));
            const bool nextArith = (i + 1 < toks.size() && isArithOpToken(toks[i + 1].text));
            // For `prevArith`, distinguish binary op from unary `+True`/`-True` (both benefit from `int(True)`!)
            if (prevArith || nextArith) {
                patches.push_back(Patch{
                    toks[i].start,
                    toks[i].end,
                    "int(" + toks[i].text + ")"
                });
            }
        }
    }

    if (patches.empty()) return line;
    std::sort(patches.begin(), patches.end(), [](const Patch& a, const Patch& b) {
        return a.start < b.start;
    });

    std::string rebuilt;
    rebuilt.reserve(code.size() + 32);
    size_t cursor = 0;
    for (const auto& p : patches) {
        if (p.start < cursor) continue;
        rebuilt.append(code, cursor, p.start - cursor);
        rebuilt += p.replacement;
        cursor = p.end;
    }
    rebuilt.append(code, cursor, code.size() - cursor);
    return rebuilt + comment;
}

// ---------- Rewrite 3 & 6 (Comprehensions + Generator-to-List) ----------

inline bool containsGrouping(const std::string& s) {
    return s.find('(') != std::string::npos || s.find('[') != std::string::npos;
}

inline bool hasMatchingOuterGrouping(const std::string& s) {
    if (s.size() < 2) return false;
    const char open = s.front();
    const char close = s.back();
    if (!((open == '(' && close == ')') || (open == '[' && close == ']'))) return false;
    int depth = 0;
    for (size_t i = 0; i < s.size(); ++i) {
        const char c = s[i];
        if (c == '(' || c == '[') ++depth;
        else if (c == ')' || c == ']') {
            --depth;
            if (depth == 0 && i + 1 < s.size()) return false;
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
        if (c == '(' || c == '[' || c == '{') ++depth;
        else if (c == ')' || c == ']' || c == '}') {
            if (depth > 0) --depth;
        } else if (c == ',' && depth == 0) {
            parts.push_back(trimAllWs(target.substr(start, i - start)));
            start = i + 1;
        }
    }
    const std::string tail = trimAllWs(target.substr(start));
    if (tail.empty()) {
        if (!parts.empty()) *hasTrailingComma = true;
    } else {
        parts.push_back(tail);
    }
    return parts;
}

inline bool isValidSimpleTarget(const std::string& raw) {
    std::string s = trimAllWs(raw);
    if (s.empty()) return false;
    if (s[0] == '*') {
        s = trimAllWs(s.substr(1));
        if (s.empty()) return false;
    }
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
    auto items = splitTopLevelTarget(target, &hasTrailingComma);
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
            if (!isIdentStart(item[0])) return false;
            for (char ch : item) {
                if (!isIdentChar(ch)) return false;
            }
            outMap[item] = idxExpr;
        }
    }
    return true;
}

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
        if (expr[i] == '#') {
            const size_t start = i;
            while (i < n && expr[i] != '\n') ++i;
            out.append(expr, start, i - start);
            continue;
        }
        StringMatch sm;
        if (matchStringStart(expr, i, sm)) {
            const size_t endStr = skipStringLiteral(expr, sm);
            if (!sm.isFString) {
                out.append(expr, i, endStr - i);
                i = endStr;
                continue;
            }
            const size_t qLen = sm.isTriple ? 3 : 1;
            const size_t contentStart = sm.quotePos + qLen;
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
                    int braceDepth = 1;
                    int parenDepth = 0;
                    size_t k = j + 1;
                    size_t specSplit = std::string::npos;
                    while (k < contentEnd && braceDepth > 0) {
                        const char ic = expr[k];
                        StringMatch ism;
                        if (matchStringStart(expr, k, ism)) {
                            k = skipStringLiteral(expr, ism);
                            continue;
                        }
                        if (ic == '(' || ic == '[') ++parenDepth;
                        else if (ic == ')' || ic == ']') {
                            if (parenDepth > 0) --parenDepth;
                        } else if (ic == '{') ++braceDepth;
                        else if (ic == '}') {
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
                        out += substituteIdentifiers(expr.substr(j + 1, exprEnd - (j + 1)), mapping, depth + 1);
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
        if (isIdentStart(expr[i])) {
            const size_t tokStart = i;
            ++i;
            while (i < n && isIdentChar(expr[i])) ++i;
            const std::string ident = expr.substr(tokStart, i - tokStart);
            auto it = mapping.find(ident);
            if (it == mapping.end()) {
                out += ident;
                continue;
            }
            size_t p = tokStart;
            while (p > 0 && (expr[p - 1] == ' ' || expr[p - 1] == '\t')) --p;
            const bool isAttr = (p > 0 && expr[p - 1] == '.');
            size_t q = i;
            while (q < n && (expr[q] == ' ' || expr[q] == '\t')) ++q;
            const bool isKw = (q < n && expr[q] == '=' && !(q + 1 < n && expr[q + 1] == '='));
            if (isAttr || isKw) out += ident;
            else out += it->second;
            continue;
        }
        out.push_back(expr[i]);
        ++i;
    }
    return out;
}

struct CompClause {
    std::string rawTarget;
    std::string rawIter;
    std::string rawFilters;
};

inline bool parseComprehensionInterior(
    const std::string& interior,
    std::string& outHead,
    std::vector<CompClause>& outClauses
) {
    outHead.clear();
    outClauses.clear();
    const size_t n = interior.size();
    std::vector<size_t> forPositions;
    bool hasInvalidHead = false;
    int depth = 0;
    size_t i = 0;
    while (i < n) {
        const char c = interior[i];
        if (c == '#') {
            while (i < n && interior[i] != '\n') ++i;
            continue;
        }
        StringMatch sm;
        if (matchStringStart(interior, i, sm)) {
            i = skipStringLiteral(interior, sm);
            continue;
        }
        if (c == '(' || c == '[' || c == '{') ++depth;
        else if (c == ')' || c == ']' || c == '}') {
            if (depth > 0) --depth;
        } else if (depth == 0) {
            if (matchKeywordAt(interior, i, "for", 3)) {
                forPositions.push_back(i);
                i += 3;
                continue;
            }
            if (forPositions.empty()) {
                if (c == ';' || c == ',') {
                    hasInvalidHead = true;
                } else if (c == '=' && !(i + 1 < n && interior[i + 1] == '=') &&
                           !(i > 0 && (interior[i - 1] == '=' || interior[i - 1] == '!' ||
                                       interior[i - 1] == '<' || interior[i - 1] == '>' ||
                                       interior[i - 1] == ':'))) {
                    hasInvalidHead = true;
                }
            }
        }
        ++i;
    }
    if (forPositions.empty() || hasInvalidHead) return false;
    outHead = trimAllWs(interior.substr(0, forPositions[0]));
    if (outHead.empty()) return false;

    for (size_t cIdx = 0; cIdx < forPositions.size(); ++cIdx) {
        const size_t clauseStart = forPositions[cIdx] + 3;
        const size_t clauseEnd = (cIdx + 1 < forPositions.size()) ? forPositions[cIdx + 1] : n;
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
            StringMatch sm;
            if (matchStringStart(interior, p, sm)) {
                p = skipStringLiteral(interior, sm);
                continue;
            }
            if (ch == '(' || ch == '[' || ch == '{') ++cDepth;
            else if (ch == ')' || ch == ']' || ch == '}') {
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
        }
        if (clause.rawTarget.empty() || clause.rawIter.empty()) return false;
        outClauses.push_back(std::move(clause));
    }
    return !outClauses.empty();
}

inline std::string tryRewriteComprehensionInterior(
    const std::string& interior,
    int& compCounter,
    bool* outIsComprehension = nullptr
) {
    std::string head;
    std::vector<CompClause> clauses;
    if (!parseComprehensionInterior(interior, head, clauses)) {
        if (outIsComprehension) *outIsComprehension = false;
        return interior;
    }
    if (outIsComprehension) *outIsComprehension = true;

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
        auto items = splitTopLevelTarget(target, &hasTrailingComma);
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
        if (hasTrailingComma && items.size() == 1) flatTarget += ",";
        for (const auto& nm : flatBoundNames) activeMap.erase(nm);
        for (const auto& kv : clauseMappings) activeMap[kv.first] = kv.second;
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

inline bool isGenCallName(const std::string& name) {
    static const std::unordered_set<std::string> kCalls = {
        "sum", "any", "all", "min", "max", "join", "tuple", "set", "list", "sorted", "len"
    };
    return kCalls.find(name) != kCalls.end();
}

inline std::string findPrecedingIdent(const std::string& text, size_t parenPos) {
    size_t p = parenPos;
    while (p > 0 && (text[p - 1] == ' ' || text[p - 1] == '\t')) --p;
    if (p == 0 || !isIdentChar(text[p - 1])) return {};
    size_t end = p;
    while (p > 0 && isIdentChar(text[p - 1])) --p;
    return text.substr(p, end - p);
}

inline std::string rewriteComprehensionsAndGeneratorsInSpan(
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
        StringMatch sm;
        if (matchStringStart(text, i, sm)) {
            const size_t endStr = skipStringLiteral(text, sm);
            out.append(text, i, endStr - i);
            i = endStr;
            continue;
        }
        if (c == '[' || c == '{' || c == '(') {
            const size_t closePos = findMatchingCloseBracket(text, i);
            if (closePos != std::string::npos) {
                const std::string inner = text.substr(i + 1, closePos - i - 1);
                const std::string innerProcessed = rewriteComprehensionsAndGeneratorsInSpan(inner, compCounter, depth + 1);
                bool isComp = false;
                const std::string finalInner = tryRewriteComprehensionInterior(innerProcessed, compCounter, &isComp);

                if (c == '(' && isComp) {
                    const std::string callee = findPrecedingIdent(text, i);
                    if (isGenCallName(callee)) {
                        // Direct call `sum(x for x in xs)` -> `sum([x for x in xs])`
                        out += "([";
                        out += finalInner;
                        out += "])";
                    } else if (callee.empty()) {
                        // Standalone generator expression `(x for x in xs)` -> `[x for x in xs]`
                        out.push_back('[');
                        out += finalInner;
                        out.push_back(']');
                    } else {
                        // Other call `fn(x for x in xs)` -> `fn([x for x in xs])`
                        out += "([";
                        out += finalInner;
                        out += "])";
                    }
                    i = closePos + 1;
                    continue;
                }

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

// ---------- Rewrite 1 & 2: Required `def` Params Callable By Keyword + Non-Literal Defaults ----------

inline bool isSafePocketPyLiteral(const std::string& rawExpr, int depth = 0) {
    if (depth > 8) return false;
    const std::string s = trimAllWs(rawExpr);
    if (s.empty()) return false;
    if (s == "None" || s == "True" || s == "False" || s == "_DPY_REQ" || s == "_DPY_DEF") {
        return true;
    }
    // Optional unary +/- followed by numeric literal (int/float/hex/scientific)
    {
        size_t p = 0;
        if (s[p] == '+' || s[p] == '-') ++p;
        while (p < s.size() && (s[p] == ' ' || s[p] == '\t')) ++p;
        if (p < s.size() && (std::isdigit(static_cast<unsigned char>(s[p])) != 0 || s[p] == '.')) {
            bool validNum = true;
            bool hasDigit = false;
            for (size_t k = p; k < s.size(); ++k) {
                const char ch = s[k];
                if (std::isdigit(static_cast<unsigned char>(ch)) != 0) {
                    hasDigit = true;
                } else if (ch == '.' || ch == '_' || ch == 'e' || ch == 'E' ||
                           ch == 'x' || ch == 'X' || ch == '+' || ch == '-' ||
                           (ch >= 'a' && ch <= 'f') || (ch >= 'A' && ch <= 'F')) {
                    // Reject `+`/`-` not immediately after `e`/`E`
                    if ((ch == '+' || ch == '-') && (k == p || (s[k - 1] != 'e' && s[k - 1] != 'E'))) {
                        validNum = false;
                        break;
                    }
                } else {
                    validNum = false;
                    break;
                }
            }
            if (validNum && hasDigit) return true;
        }
    }
    // Plain non-f string literal
    {
        StringMatch sm;
        if (matchStringStart(s, 0, sm) && !sm.isFString && !sm.isBytes) {
            if (skipStringLiteral(s, sm) == s.size()) return true;
        }
    }
    // Tuple of safe literals
    if (s.size() >= 2 && s.front() == '(' && s.back() == ')') {
        if (findMatchingCloseBracket(s, 0) == s.size() - 1) {
            const std::string inner = trimAllWs(s.substr(1, s.size() - 2));
            if (inner.empty()) return true;
            auto elems = splitTopLevel(inner, ',');
            for (size_t i = 0; i < elems.size(); ++i) {
                if (elems[i].empty() && i + 1 == elems.size()) continue;
                if (!isSafePocketPyLiteral(elems[i], depth + 1)) return false;
            }
            return true;
        }
    }
    return false;
}

inline size_t findTopLevelChar(const std::string& s, char target) {
    int depth = 0;
    const size_t n = s.size();
    size_t i = 0;
    while (i < n) {
        StringMatch sm;
        if (matchStringStart(s, i, sm)) {
            i = skipStringLiteral(s, sm);
            continue;
        }
        const char c = s[i];
        if (c == '(' || c == '[' || c == '{') ++depth;
        else if (c == ')' || c == ']' || c == '}') {
            if (depth > 0) --depth;
        } else if (c == target && depth == 0) {
            return i;
        }
        ++i;
    }
    return std::string::npos;
}

inline std::vector<TrackedLine> passRewriteDefParamsAndDefaults(const std::vector<TrackedLine>& lines) {
    std::vector<TrackedLine> out;
    out.reserve(lines.size() + 32);

    // Track enclosing `class` indent widths to skip `self`/`cls` first method parameter
    std::vector<int> classIndentStack;
    char tq = 0;

    for (size_t i = 0; i < lines.size(); ++i) {
        const TrackedLine& tl = lines[i];
        const std::string& line = tl.text;
        if (tq != 0) {
            out.push_back(tl);
            advanceTripleQuoteState(line, tq);
            continue;
        }

        const std::string indent = leadingIndent(line);
        const int indentW = visualIndentWidth(indent);
        const size_t cs = indent.size();

        if (!isBlankOrCommentLine(line)) {
            while (!classIndentStack.empty() && indentW <= classIndentStack.back()) {
                classIndentStack.pop_back();
            }
            if (matchKeywordAt(line, cs, "class", 5)) {
                classIndentStack.push_back(indentW);
                out.push_back(tl);
                advanceTripleQuoteState(line, tq);
                continue;
            }
        }

        if (!matchKeywordAt(line, cs, "def", 3)) {
            out.push_back(tl);
            advanceTripleQuoteState(line, tq);
            continue;
        }

        // Parse `def <funcName>(<params>) [-> <ret>]: [inlineBody]`
        size_t nameStart = cs + 3;
        while (nameStart < line.size() && (line[nameStart] == ' ' || line[nameStart] == '\t')) ++nameStart;
        size_t nameEnd = nameStart;
        while (nameEnd < line.size() && isIdentChar(line[nameEnd])) ++nameEnd;
        const std::string funcName = line.substr(nameStart, nameEnd - nameStart);

        size_t lparen = nameEnd;
        while (lparen < line.size() && (line[lparen] == ' ' || line[lparen] == '\t')) ++lparen;
        if (funcName.empty() || lparen >= line.size() || line[lparen] != '(') {
            out.push_back(tl);
            advanceTripleQuoteState(line, tq);
            continue;
        }
        const size_t rparen = findMatchingCloseBracket(line, lparen);
        if (rparen == std::string::npos) {
            out.push_back(tl);
            advanceTripleQuoteState(line, tq);
            continue;
        }
        const size_t colonPos = findHeaderColon(line, rparen + 1);
        if (colonPos == std::string::npos) {
            out.push_back(tl);
            advanceTripleQuoteState(line, tq);
            continue;
        }

        const std::string paramsRaw = trimAllWs(line.substr(lparen + 1, rparen - lparen - 1));
        if (paramsRaw.empty()) {
            out.push_back(tl);
            advanceTripleQuoteState(line, tq);
            continue;
        }

        const bool insideClass = !classIndentStack.empty();
        auto rawParams = splitTopLevel(paramsRaw, ',');
        std::vector<std::string> rebuiltParams;
        std::vector<std::string> injectedChecks;
        bool modified = false;
        bool seenStar = false;

        for (size_t pIdx = 0; pIdx < rawParams.size(); ++pIdx) {
            const std::string p = trimAllWs(rawParams[pIdx]);
            if (p.empty()) continue;

            // Positional-only `/` or keyword-only `*` separator or `*args` / `**kwargs`
            if (p == "/" || p == "*") {
                if (p == "*") seenStar = true;
                rebuiltParams.push_back(p);
                continue;
            }
            if (p[0] == '*') {
                seenStar = true;
                rebuiltParams.push_back(p);
                continue;
            }

            const size_t eqPos = findTopLevelChar(p, '=');
            std::string nameAndAnn = (eqPos != std::string::npos) ? trimAllWs(p.substr(0, eqPos)) : p;
            std::string defExpr = (eqPos != std::string::npos) ? trimAllWs(p.substr(eqPos + 1)) : std::string{};

            // Strip optional type annotation `param: float`
            const size_t annColon = findTopLevelChar(nameAndAnn, ':');
            const std::string paramName = (annColon != std::string::npos)
                ? trimAllWs(nameAndAnn.substr(0, annColon))
                : nameAndAnn;

            if (paramName.empty() || !isIdentStart(paramName[0])) {
                rebuiltParams.push_back(p);
                continue;
            }

            // Never rewrite first method parameter `self` or `cls` (or `self`/`cls` at index 0)
            if (pIdx == 0 && (paramName == "self" || paramName == "cls") && (insideClass || eqPos == std::string::npos)) {
                rebuiltParams.push_back(p);
                continue;
            }

            if (eqPos == std::string::npos) {
                // Rewrite 1: Required param -> compile-time literal sentinel so PocketPy v2.2.0 accepts
                // the signature AND allows calling required parameters by keyword!
                (void)seenStar;
                rebuiltParams.push_back(nameAndAnn + "=\"__DPY_REQ_9f8e7d__\"");
                injectedChecks.push_back(
                    "if isinstance(" + paramName + ", str) and " + paramName +
                    " == _DPY_REQ: raise TypeError(\"" + funcName +
                    "() missing required argument: '" + paramName + "'\")"
                );
                modified = true;
            } else {
                // Rewrite 2: Non-literal default -> compile-time literal sentinel evaluated at top of body
                if (!isSafePocketPyLiteral(defExpr)) {
                    rebuiltParams.push_back(nameAndAnn + "=\"__DPY_DEF_9f8e7d__\"");
                    injectedChecks.push_back(
                        "if isinstance(" + paramName + ", str) and " + paramName +
                        " == _DPY_DEF: " + paramName + " = " + defExpr
                    );
                    modified = true;
                } else {
                    rebuiltParams.push_back(p);
                }
            }
        }

        if (!modified) {
            out.push_back(tl);
            advanceTripleQuoteState(line, tq);
            continue;
        }

        // Rebuild def header
        std::string newParamStr;
        for (size_t k = 0; k < rebuiltParams.size(); ++k) {
            if (k > 0) newParamStr += ", ";
            newParamStr += rebuiltParams[k];
        }
        const std::string retAnnAndColon = line.substr(rparen + 1, colonPos - rparen);
        const std::string afterColon = line.substr(colonPos + 1);
        const std::string afterColonTrim = trimHoriz(afterColon);

        const std::string newHeader = indent + "def " + funcName + "(" + newParamStr + ")" + retAnnAndColon;

        if (!afterColonTrim.empty() && afterColonTrim[0] != '#') {
            // Single-line def `def f(x): return x * 2` -> expand cleanly to multi-line body
            out.push_back(TrackedLine{newHeader, tl.origLine});
            const std::string bodyIndent = indent + "    ";
            for (const auto& chk : injectedChecks) {
                out.push_back(TrackedLine{bodyIndent + chk, tl.origLine});
            }
            out.push_back(TrackedLine{bodyIndent + afterColonTrim, tl.origLine});
        } else {
            out.push_back(TrackedLine{newHeader + afterColon, tl.origLine});
            const std::string bodyIndent = determineBodyIndent(lines, i, indent);
            for (const auto& chk : injectedChecks) {
                out.push_back(TrackedLine{bodyIndent + chk, tl.origLine});
            }
        }
        advanceTripleQuoteState(line, tq);
    }

    return out;
}

// ---------- Rewrite 5: Simple Walrus Operator (`:=`) ----------

struct WalrusMatch {
    size_t openParen = std::string::npos;
    size_t closeParen = std::string::npos;
    std::string varName;
    std::string rhsExpr;
};

inline bool findFirstParenthesizedWalrus(const std::string& line, WalrusMatch& out) {
    const size_t n = line.size();
    size_t i = 0;
    while (i < n) {
        if (line[i] == '#') break;
        StringMatch sm;
        if (matchStringStart(line, i, sm)) {
            i = skipStringLiteral(line, sm);
            continue;
        }
        if (line[i] == '(') {
            const size_t closePos = findMatchingCloseBracket(line, i);
            if (closePos != std::string::npos) {
                const std::string inner = line.substr(i + 1, closePos - i - 1);
                // Find top-level `:=` inside inner
                int depth = 0;
                size_t p = 0;
                while (p + 1 < inner.size()) {
                    StringMatch ism;
                    if (matchStringStart(inner, p, ism)) {
                        p = skipStringLiteral(inner, ism);
                        continue;
                    }
                    if (inner[p] == '(' || inner[p] == '[' || inner[p] == '{') ++depth;
                    else if (inner[p] == ')' || inner[p] == ']' || inner[p] == '}') {
                        if (depth > 0) --depth;
                    } else if (depth == 0 && inner[p] == ':' && inner[p + 1] == '=') {
                        const std::string lhs = trimAllWs(inner.substr(0, p));
                        const std::string rhs = trimAllWs(inner.substr(p + 2));
                        if (!lhs.empty() && isIdentStart(lhs[0]) && !rhs.empty()) {
                            bool allIdent = true;
                            for (char ch : lhs) {
                                if (!isIdentChar(ch)) allIdent = false;
                            }
                            if (allIdent) {
                                out.openParen = i;
                                out.closeParen = closePos;
                                out.varName = lhs;
                                out.rhsExpr = rhs;
                                return true;
                            }
                        }
                    }
                    ++p;
                }
            }
        }
        ++i;
    }
    return false;
}

inline std::vector<TrackedLine> passRewriteWalrus(const std::vector<TrackedLine>& lines) {
    std::vector<TrackedLine> out;
    out.reserve(lines.size() + 16);
    char tq = 0;
    size_t i = 0;

    while (i < lines.size()) {
        const TrackedLine& tl = lines[i];
        const std::string& line = tl.text;
        if (tq != 0 || line.find(":=") == std::string::npos) {
            out.push_back(tl);
            advanceTripleQuoteState(line, tq);
            ++i;
            continue;
        }

        const std::string indent = leadingIndent(line);
        const size_t cs = indent.size();

        // Case 1: `while (n := expr) ...:` -> `while True:\n    n = expr\n    if not (...): break`
        if (matchKeywordAt(line, cs, "while", 5)) {
            const size_t colonPos = findHeaderColon(line, cs + 5);
            WalrusMatch wm;
            if (colonPos != std::string::npos && findFirstParenthesizedWalrus(line, wm) && wm.closeParen < colonPos) {
                std::string cond = line.substr(cs + 5, colonPos - (cs + 5));
                const size_t relOpen = wm.openParen - (cs + 5);
                const size_t relClose = wm.closeParen - (cs + 5);
                cond = trimHoriz(cond.substr(0, relOpen) + wm.varName + cond.substr(relClose + 1));

                const std::string afterColon = trimHoriz(line.substr(colonPos + 1));
                const std::string bodyIndent = (!afterColon.empty() && afterColon[0] != '#')
                    ? (indent + "    ")
                    : determineBodyIndent(lines, i, indent);

                out.push_back(TrackedLine{indent + "while True:", tl.origLine});
                out.push_back(TrackedLine{bodyIndent + wm.varName + " = " + wm.rhsExpr, tl.origLine});
                out.push_back(TrackedLine{bodyIndent + "if not (" + cond + "): break", tl.origLine});
                if (!afterColon.empty() && afterColon[0] != '#') {
                    out.push_back(TrackedLine{bodyIndent + afterColon, tl.origLine});
                }
                ++i;
                continue;
            }
        }

        // Case 2: `if (n := expr) ...:` or regular statement with `(n := expr)` (NOT `elif`)
        if (!matchKeywordAt(line, cs, "elif", 4)) {
            std::string curLine = line;
            std::vector<std::string> hoisted;
            WalrusMatch wm;
            int guard = 0;
            while (guard < 8 && findFirstParenthesizedWalrus(curLine, wm)) {
                hoisted.push_back(indent + wm.varName + " = " + wm.rhsExpr);
                curLine = curLine.substr(0, wm.openParen) + wm.varName + curLine.substr(wm.closeParen + 1);
                ++guard;
            }
            if (!hoisted.empty()) {
                for (const auto& h : hoisted) {
                    out.push_back(TrackedLine{h, tl.origLine});
                }
                out.push_back(TrackedLine{curLine, tl.origLine});
                ++i;
                continue;
            }
        }

        out.push_back(tl);
        advanceTripleQuoteState(line, tq);
        ++i;
    }
    return out;
}

// ---------- Rewrite 6: Middle Star Unpacking & Multi-Level Nested Tuple Unpacking ----------

struct UnpackWorkItem {
    std::string tempName;
    std::string rawGroup;
    int depth = 0;
};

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
        auto items = splitTopLevelTarget(target, &hasTrailingComma);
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
                work.push_back(UnpackWorkItem{tmp, trimAllWs(item.substr(1, item.size() - 2)), cur.depth + 1});
            } else if (containsGrouping(item) || !isValidSimpleTarget(item)) {
                tempCounter = savedCounter;
                return false;
            } else {
                flat += item;
            }
        }
        if (hasTrailingComma && items.size() == 1) flat += ",";
        if (cur.tempName.empty()) outFlatTarget = flat;
        else outUnpackStmts.push_back(flat + " = " + cur.tempName);
    }
    return !outFlatTarget.empty();
}

inline bool expandStarUnpack(
    const std::string& rawTarget,
    const std::string& rhsExpr,
    int& starCounter,
    std::vector<std::string>& outStmts
) {
    std::string target = trimAllWs(rawTarget);
    while (hasMatchingOuterGrouping(target)) {
        target = trimAllWs(target.substr(1, target.size() - 2));
    }
    bool hasTrailing = false;
    auto items = splitTopLevelTarget(target, &hasTrailing);
    int starIdx = -1;
    for (size_t i = 0; i < items.size(); ++i) {
        if (!items[i].empty() && items[i][0] == '*') {
            if (starIdx != -1) return false; // Multiple starred targets invalid
            starIdx = static_cast<int>(i);
        }
    }
    if (starIdx == -1) return false;
    for (const auto& it : items) {
        if (!isValidSimpleTarget(it)) return false;
    }

    const std::string tmp = "_dpy_st" + std::to_string(starCounter++);
    outStmts.clear();
    outStmts.push_back(tmp + " = list(" + rhsExpr + ")");
    const size_t beforeCount = static_cast<size_t>(starIdx);
    const size_t afterCount = items.size() - 1 - beforeCount;
    const size_t minLen = beforeCount + afterCount;
    if (minLen > 0) {
        outStmts.push_back(
            "if len(" + tmp + ") < " + std::to_string(minLen) +
            ": raise ValueError(\"not enough values to unpack\")"
        );
    }
    for (size_t k = 0; k < beforeCount; ++k) {
        outStmts.push_back(items[k] + " = " + tmp + "[" + std::to_string(k) + "]");
    }
    const std::string starName = trimAllWs(items[beforeCount].substr(1));
    if (afterCount == 0) {
        outStmts.push_back(starName + " = " + tmp + "[" + std::to_string(beforeCount) + ":]");
    } else {
        outStmts.push_back(
            starName + " = " + tmp + "[" + std::to_string(beforeCount) + ":len(" + tmp + ") - " +
            std::to_string(afterCount) + "]"
        );
    }
    for (size_t k = 0; k < afterCount; ++k) {
        const size_t negIdx = afterCount - k;
        outStmts.push_back(items[beforeCount + 1 + k] + " = " + tmp + "[-" + std::to_string(negIdx) + "]");
    }
    return true;
}

inline size_t findTopLevelInKeyword(const std::string& line, size_t fromPos) {
    int depth = 0;
    const size_t n = line.size();
    size_t i = fromPos;
    while (i < n) {
        const char c = line[i];
        if (c == '#') return std::string::npos;
        StringMatch sm;
        if (matchStringStart(line, i, sm)) {
            i = skipStringLiteral(line, sm);
            continue;
        }
        if (c == '(' || c == '[' || c == '{') ++depth;
        else if (c == ')' || c == ']' || c == '}') {
            if (depth > 0) --depth;
        } else if (depth == 0 && matchKeywordAt(line, i, "in", 2)) {
            return i;
        }
        ++i;
    }
    return std::string::npos;
}

inline size_t findTopLevelStandaloneAssignEq(const std::string& line, size_t fromPos) {
    int depth = 0;
    size_t foundPos = std::string::npos;
    const size_t n = line.size();
    size_t i = fromPos;
    while (i < n) {
        const char c = line[i];
        if (c == '#') break;
        StringMatch sm;
        if (matchStringStart(line, i, sm)) {
            i = skipStringLiteral(line, sm);
            continue;
        }
        if (c == '(' || c == '[' || c == '{') ++depth;
        else if (c == ')' || c == ']' || c == '}') {
            if (depth > 0) --depth;
        } else if (depth == 0) {
            if (c == ';') return std::string::npos;
            if (c == '=') {
                const char prev = (i > fromPos) ? line[i - 1] : ' ';
                const char next = (i + 1 < n) ? line[i + 1] : ' ';
                const bool isOther =
                    next == '=' || prev == '=' || prev == '!' || prev == '<' || prev == '>' ||
                    prev == '+' || prev == '-' || prev == '*' || prev == '/' || prev == '%' ||
                    prev == '&' || prev == '|' || prev == '^' || prev == ':';
                if (!isOther) {
                    if (foundPos != std::string::npos) return std::string::npos;
                    foundPos = i;
                }
            }
        }
        ++i;
    }
    return foundPos;
}

inline bool startsWithStatementKeyword(const std::string& line, size_t cs) {
    static const char* kKws[] = {
        "def", "class", "if", "elif", "else", "while", "return", "yield",
        "assert", "raise", "import", "from", "except", "with", "del", "global",
        "nonlocal", "try", "finally", "lambda", "async", "await", "for"
    };
    for (const char* kw : kKws) {
        size_t len = 0;
        while (kw[len] != '\0') ++len;
        if (matchKeywordAt(line, cs, kw, len)) return true;
    }
    return false;
}

inline std::vector<TrackedLine> passRewriteUnpackingAndStars(const std::vector<TrackedLine>& lines) {
    std::vector<TrackedLine> out;
    out.reserve(lines.size() + 32);
    char tq = 0;
    int tempCounter = 0;
    int starCounter = 0;

    for (size_t i = 0; i < lines.size(); ++i) {
        const TrackedLine& tl = lines[i];
        const std::string& line = tl.text;
        if (tq != 0) {
            out.push_back(tl);
            advanceTripleQuoteState(line, tq);
            continue;
        }

        const std::string indent = leadingIndent(line);
        const size_t cs = indent.size();
        if (cs >= line.size() || line[cs] == '#') {
            out.push_back(tl);
            continue;
        }

        // Case A: `for <target> in <iterable>:`
        if (matchKeywordAt(line, cs, "for", 3)) {
            const size_t inPos = findTopLevelInKeyword(line, cs + 3);
            if (inPos != std::string::npos) {
                const std::string rawTarget = trimHoriz(line.substr(cs + 3, inPos - (cs + 3)));
                const size_t colonPos = findHeaderColon(line, inPos + 2);
                if (colonPos != std::string::npos) {
                    const std::string iterPart = trimHoriz(line.substr(inPos + 2, colonPos - (inPos + 2)));
                    const std::string afterColon = line.substr(colonPos + 1);
                    const std::string afterColonTrim = trimHoriz(afterColon);

                    // Starred target in for-loop: `for a, *mid, b in rows:`
                    if (rawTarget.find('*') != std::string::npos && !containsGrouping(rawTarget)) {
                        const std::string rowTmp = "_dpy_row" + std::to_string(starCounter);
                        std::vector<std::string> starStmts;
                        if (expandStarUnpack(rawTarget, rowTmp, starCounter, starStmts)) {
                            if (afterColonTrim.empty() || afterColonTrim[0] == '#') {
                                out.push_back(TrackedLine{indent + "for " + rowTmp + " in " + iterPart + ":" + afterColon, tl.origLine});
                                const std::string bodyIndent = determineBodyIndent(lines, i, indent);
                                for (const auto& st : starStmts) {
                                    out.push_back(TrackedLine{bodyIndent + st, tl.origLine});
                                }
                            } else {
                                out.push_back(TrackedLine{indent + "for " + rowTmp + " in " + iterPart + ":", tl.origLine});
                                const std::string bodyIndent = indent + "    ";
                                for (const auto& st : starStmts) {
                                    out.push_back(TrackedLine{bodyIndent + st, tl.origLine});
                                }
                                out.push_back(TrackedLine{bodyIndent + afterColonTrim, tl.origLine});
                            }
                            continue;
                        }
                    }

                    // Nested tuple target in for-loop: `for i, (x, y, z) in ...:`
                    if (containsGrouping(rawTarget)) {
                        std::string flatTarget;
                        std::vector<std::string> unpackStmts;
                        if (flattenTargetIterative(rawTarget, tempCounter, flatTarget, unpackStmts)) {
                            if (afterColonTrim.empty() || afterColonTrim[0] == '#') {
                                out.push_back(TrackedLine{indent + "for " + flatTarget + " in " + iterPart + ":" + afterColon, tl.origLine});
                                const std::string bodyIndent = determineBodyIndent(lines, i, indent);
                                for (const auto& st : unpackStmts) {
                                    out.push_back(TrackedLine{bodyIndent + st, tl.origLine});
                                }
                            } else {
                                out.push_back(TrackedLine{indent + "for " + flatTarget + " in " + iterPart + ":", tl.origLine});
                                const std::string bodyIndent = indent + "    ";
                                for (const auto& st : unpackStmts) {
                                    out.push_back(TrackedLine{bodyIndent + st, tl.origLine});
                                }
                                out.push_back(TrackedLine{bodyIndent + afterColonTrim, tl.origLine});
                            }
                            continue;
                        }
                    }
                }
            }
        }

        // Case B: Standalone assignment unpacking (`a, *mid, b = seq` or `a, (b, c) = row`)
        if (!startsWithStatementKeyword(line, cs)) {
            const size_t eqPos = findTopLevelStandaloneAssignEq(line, cs);
            if (eqPos != std::string::npos) {
                const std::string lhs = trimHoriz(line.substr(cs, eqPos - cs));
                std::string comment;
                const std::string rhs = trimHoriz(stripTrailingComment(line.substr(eqPos + 1), &comment));

                if (lhs.find('*') != std::string::npos && !containsGrouping(lhs)) {
                    std::vector<std::string> starStmts;
                    if (expandStarUnpack(lhs, rhs, starCounter, starStmts)) {
                        for (size_t k = 0; k < starStmts.size(); ++k) {
                            const std::string suffix = (k == 0 && !comment.empty()) ? ("  " + comment) : "";
                            out.push_back(TrackedLine{indent + starStmts[k] + suffix, tl.origLine});
                        }
                        continue;
                    }
                }

                if (containsGrouping(lhs)) {
                    std::string flatTarget;
                    std::vector<std::string> unpackStmts;
                    if (flattenTargetIterative(lhs, tempCounter, flatTarget, unpackStmts)) {
                        const std::string rhsWithComment = line.substr(eqPos + 1);
                        out.push_back(TrackedLine{indent + flatTarget + " =" + rhsWithComment, tl.origLine});
                        for (const auto& st : unpackStmts) {
                            out.push_back(TrackedLine{indent + st, tl.origLine});
                        }
                        continue;
                    }
                }
            }
        }

        out.push_back(tl);
        advanceTripleQuoteState(line, tq);
    }
    return out;
}

// ---------- Rewrite 8: `with expr as v:` Early-Exit Safety ----------

inline std::vector<TrackedLine> injectCleanupBeforeExits(
    const std::vector<TrackedLine>& bodyLines,
    const std::vector<std::string>& cleanupStmts,
    const std::string& extraIndent,
    int& retCounter,
    bool interceptBreakContinue
) {
    std::vector<TrackedLine> res;
    res.reserve(bodyLines.size() + cleanupStmts.size() * 2);
    char tq = 0;
    int nestedDefOrClassIndent = -1;
    int nestedLoopIndent = -1;

    for (const auto& tl : bodyLines) {
        if (tq != 0) {
            res.push_back(TrackedLine{extraIndent + tl.text, tl.origLine});
            advanceTripleQuoteState(tl.text, tq);
            continue;
        }
        if (isBlankOrCommentLine(tl.text)) {
            res.push_back(TrackedLine{tl.text.empty() ? "" : (extraIndent + tl.text), tl.origLine});
            continue;
        }

        const std::string ind = leadingIndent(tl.text);
        const int indW = visualIndentWidth(ind);
        const size_t cs = ind.size();

        if (nestedDefOrClassIndent >= 0 && indW <= nestedDefOrClassIndent) {
            nestedDefOrClassIndent = -1;
        }
        if (nestedLoopIndent >= 0 && indW <= nestedLoopIndent) {
            nestedLoopIndent = -1;
        }

        if (nestedDefOrClassIndent < 0 &&
            (matchKeywordAt(tl.text, cs, "def", 3) || matchKeywordAt(tl.text, cs, "class", 5))) {
            nestedDefOrClassIndent = indW;
            res.push_back(TrackedLine{extraIndent + tl.text, tl.origLine});
            advanceTripleQuoteState(tl.text, tq);
            continue;
        }
        if (nestedDefOrClassIndent < 0 && nestedLoopIndent < 0 &&
            (matchKeywordAt(tl.text, cs, "for", 3) || matchKeywordAt(tl.text, cs, "while", 5))) {
            nestedLoopIndent = indW;
            res.push_back(TrackedLine{extraIndent + tl.text, tl.origLine});
            advanceTripleQuoteState(tl.text, tq);
            continue;
        }

        if (nestedDefOrClassIndent < 0) {
            const std::string lineIndent = extraIndent + ind;
            if (matchKeywordAt(tl.text, cs, "return", 6)) {
                const std::string rest = trimHoriz(stripTrailingComment(tl.text.substr(cs + 6)));
                if (rest.empty()) {
                    for (const auto& c : cleanupStmts) {
                        res.push_back(TrackedLine{lineIndent + c, tl.origLine});
                    }
                    res.push_back(TrackedLine{lineIndent + "return", tl.origLine});
                } else {
                    const std::string rv = "_dpy_ret" + std::to_string(retCounter++);
                    res.push_back(TrackedLine{lineIndent + rv + " = " + rest, tl.origLine});
                    for (const auto& c : cleanupStmts) {
                        res.push_back(TrackedLine{lineIndent + c, tl.origLine});
                    }
                    res.push_back(TrackedLine{lineIndent + "return " + rv, tl.origLine});
                }
                continue;
            }
            if (interceptBreakContinue && nestedLoopIndent < 0 &&
                (matchKeywordAt(tl.text, cs, "break", 5) || matchKeywordAt(tl.text, cs, "continue", 8))) {
                for (const auto& c : cleanupStmts) {
                    res.push_back(TrackedLine{lineIndent + c, tl.origLine});
                }
                res.push_back(TrackedLine{extraIndent + tl.text, tl.origLine});
                continue;
            }
        }

        res.push_back(TrackedLine{extraIndent + tl.text, tl.origLine});
        advanceTripleQuoteState(tl.text, tq);
    }
    return res;
}

inline std::vector<TrackedLine> passRewriteWithStatements(const std::vector<TrackedLine>& lines, int& cmCounter, int& retCounter) {
    std::vector<TrackedLine> out;
    out.reserve(lines.size() + 16);
    char tq = 0;
    size_t i = 0;

    while (i < lines.size()) {
        const TrackedLine& tl = lines[i];
        const std::string& line = tl.text;
        if (tq != 0) {
            out.push_back(tl);
            advanceTripleQuoteState(line, tq);
            ++i;
            continue;
        }
        const std::string indent = leadingIndent(line);
        const int indentW = visualIndentWidth(indent);
        const size_t cs = indent.size();

        if (!matchKeywordAt(line, cs, "with", 4)) {
            out.push_back(tl);
            advanceTripleQuoteState(line, tq);
            ++i;
            continue;
        }

        const size_t colonPos = findHeaderColon(line, cs + 4);
        if (colonPos == std::string::npos) {
            out.push_back(tl);
            advanceTripleQuoteState(line, tq);
            ++i;
            continue;
        }

        const std::string headerBody = trimHoriz(line.substr(cs + 4, colonPos - (cs + 4)));
        const std::string afterColon = trimHoriz(stripTrailingComment(line.substr(colonPos + 1)));

        // Handle simple single-item `with expr [as var]:` (skip comma-separated multi-context)
        auto ctxItems = splitTopLevel(headerBody, ',');
        if (ctxItems.size() != 1 || ctxItems[0].empty()) {
            out.push_back(tl);
            advanceTripleQuoteState(line, tq);
            ++i;
            continue;
        }

        // Split `expr as target` at top-level `as`
        const std::string item = ctxItems[0];
        size_t asPos = std::string::npos;
        {
            int d = 0;
            size_t p = 0;
            while (p < item.size()) {
                StringMatch sm;
                if (matchStringStart(item, p, sm)) {
                    p = skipStringLiteral(item, sm);
                    continue;
                }
                if (item[p] == '(' || item[p] == '[' || item[p] == '{') ++d;
                else if (item[p] == ')' || item[p] == ']' || item[p] == '}') {
                    if (d > 0) --d;
                } else if (d == 0 && matchKeywordAt(item, p, "as", 2)) {
                    asPos = p;
                    break;
                }
                ++p;
            }
        }

        const std::string ctxExpr = (asPos != std::string::npos)
            ? trimHoriz(item.substr(0, asPos))
            : item;
        const std::string asVar = (asPos != std::string::npos)
            ? trimHoriz(item.substr(asPos + 2))
            : std::string{};

        std::vector<TrackedLine> rawBody;
        size_t nextIdx = i + 1;
        if (!afterColon.empty()) {
            rawBody.push_back(TrackedLine{indent + "    " + afterColon, tl.origLine});
        } else {
            const size_t bodyEnd = findBlockEnd(lines, i + 1, indentW);
            for (size_t k = i + 1; k < bodyEnd; ++k) {
                rawBody.push_back(lines[k]);
            }
            nextIdx = bodyEnd;
        }

        // Recursively rewrite inner `with` statements first
        rawBody = passRewriteWithStatements(rawBody, cmCounter, retCounter);

        const int id = cmCounter++;
        const std::string cmVar = "_dpy_cm" + std::to_string(id);
        const std::string exitedVar = "_dpy_cm_exited" + std::to_string(id);
        const std::string excVar = "_dpy_cm_e" + std::to_string(id);
        const std::string bodyStep = "    ";

        out.push_back(TrackedLine{indent + cmVar + " = " + ctxExpr, tl.origLine});
        if (!asVar.empty()) {
            out.push_back(TrackedLine{indent + asVar + " = " + cmVar + ".__enter__()", tl.origLine});
        } else {
            out.push_back(TrackedLine{indent + cmVar + ".__enter__()", tl.origLine});
        }
        out.push_back(TrackedLine{indent + exitedVar + " = False", tl.origLine});
        out.push_back(TrackedLine{indent + "try:", tl.origLine});

        std::vector<std::string> exitCleanup = {
            exitedVar + " = True",
            cmVar + ".__exit__(None, None, None)"
        };
        auto guardedBody = injectCleanupBeforeExits(rawBody, exitCleanup, bodyStep, retCounter, true);
        if (guardedBody.empty()) {
            out.push_back(TrackedLine{indent + bodyStep + "pass", tl.origLine});
        } else {
            for (const auto& bl : guardedBody) {
                out.push_back(bl);
            }
        }

        out.push_back(TrackedLine{indent + "except Exception as " + excVar + ":", tl.origLine});
        out.push_back(TrackedLine{indent + bodyStep + exitedVar + " = True", tl.origLine});
        out.push_back(TrackedLine{indent + bodyStep + "if not " + cmVar + ".__exit__(type(" + excVar + "), " + excVar + ", None):", tl.origLine});
        out.push_back(TrackedLine{indent + bodyStep + bodyStep + "raise", tl.origLine});
        out.push_back(TrackedLine{indent + "if not " + exitedVar + ":", tl.origLine});
        out.push_back(TrackedLine{indent + bodyStep + cmVar + ".__exit__(None, None, None)", tl.origLine});

        i = nextIdx;
    }
    return out;
}

// ---------- Rewrite 4: `try / except / else / finally` + Nested Early-Return Warning ----------

inline bool blockContainsEarlyReturn(const std::vector<TrackedLine>& blockLines, int* outFirstReturnLine) {
    char tq = 0;
    int nestedDefIndent = -1;
    for (const auto& tl : blockLines) {
        if (tq != 0) {
            advanceTripleQuoteState(tl.text, tq);
            continue;
        }
        if (isBlankOrCommentLine(tl.text)) continue;
        const std::string ind = leadingIndent(tl.text);
        const int indW = visualIndentWidth(ind);
        const size_t cs = ind.size();
        if (nestedDefIndent >= 0 && indW <= nestedDefIndent) nestedDefIndent = -1;
        if (nestedDefIndent < 0 &&
            (matchKeywordAt(tl.text, cs, "def", 3) || matchKeywordAt(tl.text, cs, "class", 5))) {
            nestedDefIndent = indW;
            continue;
        }
        if (nestedDefIndent < 0 && matchKeywordAt(tl.text, cs, "return", 6)) {
            if (outFirstReturnLine) *outFirstReturnLine = tl.origLine;
            return true;
        }
        advanceTripleQuoteState(tl.text, tq);
    }
    return false;
}

inline std::vector<std::string> stripIndentFromBlock(
    const std::vector<TrackedLine>& blockLines,
    const std::string& targetBaseIndent
) {
    // Find minimum indent of non-blank lines in blockLines
    int minW = -1;
    for (const auto& tl : blockLines) {
        if (isBlankOrCommentLine(tl.text)) continue;
        const int w = visualIndentWidth(leadingIndent(tl.text));
        if (minW < 0 || w < minW) minW = w;
    }
    if (minW < 0) minW = 0;

    std::vector<std::string> stmts;
    for (const auto& tl : blockLines) {
        if (isBlankOrCommentLine(tl.text)) continue;
        const std::string ind = leadingIndent(tl.text);
        const int extra = std::max(0, visualIndentWidth(ind) - minW);
        stmts.push_back(targetBaseIndent + std::string(static_cast<size_t>(extra), ' ') + tl.text.substr(ind.size()));
    }
    return stmts;
}

inline std::vector<TrackedLine> passRewriteTryElseFinally(
    const std::vector<TrackedLine>& lines,
    int tryFinallyDepth,
    int& tryCounter,
    int& retCounter,
    std::vector<TranspileWarning>& warnings
) {
    std::vector<TrackedLine> out;
    out.reserve(lines.size() + 16);
    char tq = 0;
    size_t i = 0;

    while (i < lines.size()) {
        const TrackedLine& tl = lines[i];
        const std::string& line = tl.text;
        if (tq != 0) {
            out.push_back(tl);
            advanceTripleQuoteState(line, tq);
            ++i;
            continue;
        }

        const std::string indent = leadingIndent(line);
        const int indentW = visualIndentWidth(indent);
        const size_t cs = indent.size();

        if (!matchKeywordAt(line, cs, "try", 3) || trimHoriz(stripTrailingComment(line.substr(cs + 3))) != ":") {
            out.push_back(tl);
            advanceTripleQuoteState(line, tq);
            ++i;
            continue;
        }

        // Collect try body
        const size_t tryBodyStart = i + 1;
        const size_t tryBodyEnd = findBlockEnd(lines, tryBodyStart, indentW);
        std::vector<TrackedLine> tryBody(lines.begin() + static_cast<std::ptrdiff_t>(tryBodyStart),
                                         lines.begin() + static_cast<std::ptrdiff_t>(tryBodyEnd));

        struct ExceptClause {
            TrackedLine header;
            std::vector<TrackedLine> body;
        };
        std::vector<ExceptClause> excepts;
        bool hasElse = false;
        TrackedLine elseHeader;
        std::vector<TrackedLine> elseBody;
        bool hasFinally = false;
        TrackedLine finallyHeader;
        std::vector<TrackedLine> finallyBody;

        size_t cursor = tryBodyEnd;
        while (cursor < lines.size()) {
            // Skip blank lines between clauses if followed by except/else/finally at same indent
            size_t peek = cursor;
            while (peek < lines.size() && isBlankOrCommentLine(lines[peek].text)) ++peek;
            if (peek >= lines.size()) break;
            const std::string pInd = leadingIndent(lines[peek].text);
            if (visualIndentWidth(pInd) != indentW) break;
            const size_t pcs = pInd.size();

            if (!hasElse && !hasFinally && matchKeywordAt(lines[peek].text, pcs, "except", 6)) {
                const size_t bStart = peek + 1;
                const size_t bEnd = findBlockEnd(lines, bStart, indentW);
                excepts.push_back(ExceptClause{
                    lines[peek],
                    std::vector<TrackedLine>(lines.begin() + static_cast<std::ptrdiff_t>(bStart),
                                             lines.begin() + static_cast<std::ptrdiff_t>(bEnd))
                });
                cursor = bEnd;
            } else if (!hasElse && !hasFinally && matchKeywordAt(lines[peek].text, pcs, "else", 4) &&
                       trimHoriz(stripTrailingComment(lines[peek].text.substr(pcs + 4))) == ":") {
                hasElse = true;
                elseHeader = lines[peek];
                const size_t bStart = peek + 1;
                const size_t bEnd = findBlockEnd(lines, bStart, indentW);
                elseBody.assign(lines.begin() + static_cast<std::ptrdiff_t>(bStart),
                                lines.begin() + static_cast<std::ptrdiff_t>(bEnd));
                cursor = bEnd;
            } else if (!hasFinally && matchKeywordAt(lines[peek].text, pcs, "finally", 7) &&
                       trimHoriz(stripTrailingComment(lines[peek].text.substr(pcs + 7))) == ":") {
                hasFinally = true;
                finallyHeader = lines[peek];
                const size_t bStart = peek + 1;
                const size_t bEnd = findBlockEnd(lines, bStart, indentW);
                finallyBody.assign(lines.begin() + static_cast<std::ptrdiff_t>(bStart),
                                   lines.begin() + static_cast<std::ptrdiff_t>(bEnd));
                cursor = bEnd;
                break;
            } else {
                break;
            }
        }

        const int nextDepth = tryFinallyDepth + (hasFinally ? 1 : 0);

        // Detect nested `try/finally` containing an early `return` -> emit structured warning!
        if (hasFinally && tryFinallyDepth >= 1) {
            int retLine = tl.origLine;
            if (blockContainsEarlyReturn(tryBody, &retLine)) {
                warnings.push_back(TranspileWarning{
                    retLine,
                    "NESTED_TRY_FINALLY_RETURN",
                    "Nested try/finally with early return at line " + std::to_string(retLine) +
                        ": store the return value in a variable and return after the outer finally block to guarantee deterministic cleanup."
                });
            }
        }

        // Recursively process nested try blocks first
        tryBody = passRewriteTryElseFinally(tryBody, nextDepth, tryCounter, retCounter, warnings);
        for (auto& ex : excepts) {
            ex.body = passRewriteTryElseFinally(ex.body, nextDepth, tryCounter, retCounter, warnings);
        }
        if (hasElse) {
            elseBody = passRewriteTryElseFinally(elseBody, nextDepth, tryCounter, retCounter, warnings);
        }
        if (hasFinally) {
            finallyBody = passRewriteTryElseFinally(finallyBody, tryFinallyDepth, tryCounter, retCounter, warnings);
        }

        // If plain `try/except` with no `else` and no `finally`, emit directly!
        if (!hasElse && !hasFinally) {
            out.push_back(tl);
            for (const auto& b : tryBody) out.push_back(b);
            for (const auto& ex : excepts) {
                out.push_back(ex.header);
                for (const auto& b : ex.body) out.push_back(b);
            }
            i = cursor;
            continue;
        }

        const int id = tryCounter++;
        const std::string okVar = "_dpy_try_ok" + std::to_string(id);
        const std::string finDoneVar = "_dpy_fin_done" + std::to_string(id);
        const std::string finExcVar = "_dpy_fe" + std::to_string(id);
        const std::string step = "    ";

        // Build un-indented cleanup statements for `finally`
        std::vector<std::string> finCleanupStmts;
        if (hasFinally) {
            finCleanupStmts.push_back(finDoneVar + " = True");
            auto strippedFin = stripIndentFromBlock(finallyBody, "");
            for (auto& s : strippedFin) finCleanupStmts.push_back(std::move(s));
        }

        if (hasFinally) {
            out.push_back(TrackedLine{indent + finDoneVar + " = False", tl.origLine});
        }
        if (hasElse) {
            out.push_back(TrackedLine{indent + okVar + " = True", tl.origLine});
        }

        if (hasFinally && !excepts.empty()) {
            // Outer try catches any unhandled or re-raised exception to guarantee finally runs
            out.push_back(TrackedLine{indent + "try:", tl.origLine});
            const std::string innerInd = indent + step;
            out.push_back(TrackedLine{innerInd + "try:", tl.origLine});
            auto innerTry = injectCleanupBeforeExits(tryBody, finCleanupStmts, step, retCounter, true);
            if (innerTry.empty()) {
                out.push_back(TrackedLine{innerInd + step + "pass", tl.origLine});
            } else {
                for (const auto& b : innerTry) out.push_back(b);
            }
            for (const auto& ex : excepts) {
                out.push_back(TrackedLine{step + ex.header.text, ex.header.origLine});
                if (hasElse) {
                    out.push_back(TrackedLine{innerInd + step + okVar + " = False", ex.header.origLine});
                }
                auto innerEx = injectCleanupBeforeExits(ex.body, finCleanupStmts, step, retCounter, true);
                if (innerEx.empty()) {
                    out.push_back(TrackedLine{innerInd + step + "pass", ex.header.origLine});
                } else {
                    for (const auto& b : innerEx) out.push_back(b);
                }
            }
            if (hasElse) {
                out.push_back(TrackedLine{innerInd + "if " + okVar + ":", elseHeader.origLine});
                auto innerElse = injectCleanupBeforeExits(elseBody, finCleanupStmts, step, retCounter, true);
                if (innerElse.empty()) {
                    out.push_back(TrackedLine{innerInd + step + "pass", elseHeader.origLine});
                } else {
                    for (const auto& b : innerElse) out.push_back(b);
                }
            }
            out.push_back(TrackedLine{indent + "except Exception as " + finExcVar + ":", finallyHeader.origLine});
            out.push_back(TrackedLine{indent + step + "if not " + finDoneVar + ":", finallyHeader.origLine});
            out.push_back(TrackedLine{indent + step + step + finDoneVar + " = True", finallyHeader.origLine});
            for (const auto& s : stripIndentFromBlock(finallyBody, indent + step + step)) {
                out.push_back(TrackedLine{s, finallyHeader.origLine});
            }
            out.push_back(TrackedLine{indent + step + "raise", finallyHeader.origLine});
            out.push_back(TrackedLine{indent + "if not " + finDoneVar + ":", finallyHeader.origLine});
            out.push_back(TrackedLine{indent + step + finDoneVar + " = True", finallyHeader.origLine});
            for (const auto& s : stripIndentFromBlock(finallyBody, indent + step)) {
                out.push_back(TrackedLine{s, finallyHeader.origLine});
            }
        } else if (hasFinally) {
            // `try ... finally:` (no `except`)
            out.push_back(TrackedLine{indent + "try:", tl.origLine});
            auto innerTry = injectCleanupBeforeExits(tryBody, finCleanupStmts, "", retCounter, true);
            if (innerTry.empty()) {
                out.push_back(TrackedLine{indent + step + "pass", tl.origLine});
            } else {
                for (const auto& b : innerTry) out.push_back(b);
            }
            out.push_back(TrackedLine{indent + "except Exception as " + finExcVar + ":", finallyHeader.origLine});
            out.push_back(TrackedLine{indent + step + "if not " + finDoneVar + ":", finallyHeader.origLine});
            out.push_back(TrackedLine{indent + step + step + finDoneVar + " = True", finallyHeader.origLine});
            for (const auto& s : stripIndentFromBlock(finallyBody, indent + step + step)) {
                out.push_back(TrackedLine{s, finallyHeader.origLine});
            }
            out.push_back(TrackedLine{indent + step + "raise", finallyHeader.origLine});
            out.push_back(TrackedLine{indent + "if not " + finDoneVar + ":", finallyHeader.origLine});
            out.push_back(TrackedLine{indent + step + finDoneVar + " = True", finallyHeader.origLine});
            for (const auto& s : stripIndentFromBlock(finallyBody, indent + step)) {
                out.push_back(TrackedLine{s, finallyHeader.origLine});
            }
        } else {
            // `try / except / else` (no `finally`)
            out.push_back(tl);
            for (const auto& b : tryBody) out.push_back(b);
            for (const auto& ex : excepts) {
                out.push_back(ex.header);
                const std::string exBodyInd = determineBodyIndent(lines, i, indent);
                out.push_back(TrackedLine{exBodyInd + okVar + " = False", ex.header.origLine});
                for (const auto& b : ex.body) out.push_back(b);
            }
            out.push_back(TrackedLine{indent + "if " + okVar + ":", elseHeader.origLine});
            if (elseBody.empty()) {
                out.push_back(TrackedLine{indent + step + "pass", elseHeader.origLine});
            } else {
                for (const auto& b : elseBody) out.push_back(b);
            }
        }

        i = cursor;
    }

    return out;
}

// ---------- FNV-1a64 16-Entry LRU Cache ----------

struct CacheEntry {
    uint64_t hash = 0;
    std::string source;
    TranspileResult result;
};

std::mutex g_cacheMutex;
std::list<CacheEntry> g_lruCache;

inline uint64_t fnv1a64(const std::string& s) {
    uint64_t h = 14695981039346656037ULL;
    for (unsigned char c : s) {
        h ^= static_cast<uint64_t>(c);
        h *= 1099511628211ULL;
    }
    return h;
}

inline std::string jsonEscape(const std::string& s) {
    std::string out;
    out.reserve(s.size() + 16);
    out.push_back('"');
    for (unsigned char c : s) {
        switch (c) {
            case '"': out += "\\\""; break;
            case '\\': out += "\\\\"; break;
            case '\n': out += "\\n"; break;
            case '\r': out += "\\r"; break;
            case '\t': out += "\\t"; break;
            default:
                if (c < 0x20) {
                    char buf[8];
                    std::snprintf(buf, sizeof(buf), "\\u%04x", static_cast<unsigned int>(c));
                    out += buf;
                } else {
                    out.push_back(static_cast<char>(c));
                }
        }
    }
    out.push_back('"');
    return out;
}

} // namespace

// ---------- Public Entrypoints ----------

TranspileResult transpile(const std::string& rawSource) {
    const auto t0 = std::chrono::steady_clock::now();
    TranspileResult res;
    if (rawSource.empty()) {
        res.elapsedUs = 0;
        return res;
    }

    // Pass 0 (Rewrite 11): Line endings, leading tabs -> 4 spaces, raw-string escaped quotes, continuations
    std::vector<TrackedLine> lines = passNormalizeIndentRawAndContinuations(rawSource);

    // Line-level token-safe rewrites (Rewrites 9, 7, 10, 3) skipping multiline triple strings
    {
        char tq = 0;
        int compCounter = 0;
        for (auto& tl : lines) {
            if (tq != 0) {
                advanceTripleQuoteState(tl.text, tq);
                continue;
            }
            // Rewrite 12: Implicit adjacent string literal concatenation
            tl.text = rewriteImplicitStringConcatInLine(tl.text);
            // Rewrite 9: Debug f-strings `f"{x=}"`
            if (tl.text.find('=') != std::string::npos &&
                (tl.text.find("f\"") != std::string::npos || tl.text.find("f'") != std::string::npos ||
                 tl.text.find("F\"") != std::string::npos || tl.text.find("F'") != std::string::npos ||
                 tl.text.find("rf\"") != std::string::npos || tl.text.find("fr\"") != std::string::npos ||
                 tl.text.find("rf'") != std::string::npos || tl.text.find("fr'") != std::string::npos)) {
                tl.text = rewriteDebugFStringsInText(tl.text);
            }
            // Rewrite 7: `match` variable name conflict
            if (tl.text.find("match") != std::string::npos) {
                tl.text = renameMatchIdentifierInLine(tl.text);
            }
            // Rewrite 10: Literal bool arithmetic & literal bytes * n
            tl.text = rewriteBoolArithAndBytesRepeatInLine(tl.text);
            // Rewrite 3 + Comprehension nested tuple unpacking
            if (tl.text.find("for") != std::string::npos) {
                tl.text = rewriteComprehensionsAndGeneratorsInSpan(tl.text, compCounter, 0);
            }
            advanceTripleQuoteState(tl.text, tq);
        }
    }

    // Rewrite 1 & 2: Required `def` params callable by keyword + non-literal defaults
    lines = passRewriteDefParamsAndDefaults(lines);

    // Rewrite 5: Simple Walrus operator `:=`
    lines = passRewriteWalrus(lines);

    // Rewrite 6: Middle star unpacking (`a, *mid, b = seq`) & nested tuple unpacking
    lines = passRewriteUnpackingAndStars(lines);

    // Rewrite 8: `with expr as v:` early-exit safety
    int cmCounter = 0;
    int retCounter = 0;
    lines = passRewriteWithStatements(lines, cmCounter, retCounter);

    // Rewrite 4: `try / except / else / finally` + nested try/finally early-return warning
    int tryCounter = 0;
    lines = passRewriteTryElseFinally(lines, 0, tryCounter, retCounter, res.warnings);

    // Assemble final output and exact 1-based Source Line Map
    std::ostringstream oss;
    res.lineMap.reserve(lines.size());
    for (size_t i = 0; i < lines.size(); ++i) {
        if (i > 0) oss << '\n';
        oss << lines[i].text;
        res.lineMap.push_back(lines[i].origLine);
    }
    res.code = oss.str();

    const auto t1 = std::chrono::steady_clock::now();
    res.elapsedUs = std::chrono::duration_cast<std::chrono::microseconds>(t1 - t0).count();
    res.cacheHit = false;
    return res;
}

TranspileResult transpileCached(const std::string& rawSource) {
    const auto t0 = std::chrono::steady_clock::now();
    const uint64_t h = fnv1a64(rawSource);

    {
        std::lock_guard<std::mutex> lock(g_cacheMutex);
        for (auto it = g_lruCache.begin(); it != g_lruCache.end(); ++it) {
            if (it->hash == h && it->source == rawSource) {
                g_lruCache.splice(g_lruCache.begin(), g_lruCache, it);
                TranspileResult hit = it->result;
                hit.cacheHit = true;
                const auto t1 = std::chrono::steady_clock::now();
                hit.elapsedUs = std::chrono::duration_cast<std::chrono::microseconds>(t1 - t0).count();
                return hit;
            }
        }
    }

    TranspileResult fresh = transpile(rawSource);

    {
        std::lock_guard<std::mutex> lock(g_cacheMutex);
        if (g_lruCache.size() >= kLruCacheCapacity) {
            g_lruCache.pop_back();
        }
        g_lruCache.push_front(CacheEntry{h, rawSource, fresh});
    }

    return fresh;
}

void clearTranspileCache() {
    std::lock_guard<std::mutex> lock(g_cacheMutex);
    g_lruCache.clear();
}

int mapTranspiledLineToOriginal(const std::vector<int>& lineMap, int transpiledLine) {
    if (lineMap.empty() || transpiledLine <= 0) return transpiledLine;
    const size_t idx = static_cast<size_t>(transpiledLine - 1);
    if (idx < lineMap.size()) {
        return lineMap[idx];
    }
    return lineMap.back();
}

std::string transpileResultToJson(const TranspileResult& result) {
    std::ostringstream oss;
    oss << "{\"code\":" << jsonEscape(result.code) << ",\"lineMap\":[";
    for (size_t i = 0; i < result.lineMap.size(); ++i) {
        if (i > 0) oss << ',';
        oss << result.lineMap[i];
    }
    oss << "],\"warnings\":[";
    for (size_t i = 0; i < result.warnings.size(); ++i) {
        if (i > 0) oss << ',';
        oss << "{\"line\":" << result.warnings[i].originalLine
            << ",\"code\":" << jsonEscape(result.warnings[i].code)
            << ",\"message\":" << jsonEscape(result.warnings[i].message) << "}";
    }
    oss << "],\"cacheHit\":" << (result.cacheHit ? "true" : "false")
        << ",\"elapsedUs\":" << result.elapsedUs << "}";
    return oss.str();
}

} // namespace draftrig_py
