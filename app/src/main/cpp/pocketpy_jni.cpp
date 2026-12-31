#ifndef DRAFTRIG_HOST_TEST
#include <jni.h>
#endif
#include <pocketpy.h>
#include "draftrig_py_transpiler.h"

#include <algorithm>
#include <chrono>
#include <cmath>
#include <cstdint>
#include <cstdio>
#include <mutex>
#include <sstream>
#include <string>
#include <vector>

static_assert(sizeof(py_TValue) == 24, "PocketPy py_TValue ABI mismatch");

namespace draftrig_py {

constexpr int kMaxLogLines = 200;
constexpr size_t kMaxLogLineChars = 512;
constexpr int kMaxCustomVertices = 12000;
constexpr int kMaxCustomFaces = 20000;

struct ScriptRunContext {
    int maxCommands = 500;
    int64_t timeoutMs = 2000;
    std::chrono::steady_clock::time_point startTime;
    std::vector<std::string> logs;
    std::string pendingLine;
    std::vector<std::string> commands;
    bool timedOut = false;
};

std::mutex g_pocketpyMutex;
bool g_pocketpyInitialized = false;

/**
 * Validates and sanitizes raw input bytes into strictly valid standard UTF-8 with no embedded NULs.
 * Prevents PocketPy's `c11__u8_header` from aborting on malformed UTF-8 or surrogate bytes.
 */
std::string sanitizeUtf8(const std::string& input) {
    std::string out;
    out.reserve(input.size());
    const size_t n = input.size();
    size_t i = 0;
    while (i < n) {
        const unsigned char b0 = static_cast<unsigned char>(input[i]);
        if (b0 == 0x00) {
            ++i;
            continue;
        }
        if (b0 <= 0x7F) {
            out.push_back(static_cast<char>(b0));
            ++i;
        } else if (b0 >= 0xC2 && b0 <= 0xDF) {
            if (i + 1 < n) {
                const unsigned char b1 = static_cast<unsigned char>(input[i + 1]);
                if ((b1 & 0xC0) == 0x80) {
                    out.push_back(static_cast<char>(b0));
                    out.push_back(static_cast<char>(b1));
                    i += 2;
                    continue;
                }
            }
            out.push_back('?');
            ++i;
        } else if (b0 >= 0xE0 && b0 <= 0xEF) {
            if (i + 2 < n) {
                const unsigned char b1 = static_cast<unsigned char>(input[i + 1]);
                const unsigned char b2 = static_cast<unsigned char>(input[i + 2]);
                const bool validLead =
                    (b0 == 0xE0 && b1 >= 0xA0 && b1 <= 0xBF) ||
                    (b0 == 0xED && b1 >= 0x80 && b1 <= 0x9F) ||
                    (b0 != 0xE0 && b0 != 0xED && (b1 & 0xC0) == 0x80);
                if (validLead && (b2 & 0xC0) == 0x80) {
                    out.push_back(static_cast<char>(b0));
                    out.push_back(static_cast<char>(b1));
                    out.push_back(static_cast<char>(b2));
                    i += 3;
                    continue;
                }
            }
            out.push_back('?');
            ++i;
        } else if (b0 >= 0xF0 && b0 <= 0xF4) {
            if (i + 3 < n) {
                const unsigned char b1 = static_cast<unsigned char>(input[i + 1]);
                const unsigned char b2 = static_cast<unsigned char>(input[i + 2]);
                const unsigned char b3 = static_cast<unsigned char>(input[i + 3]);
                const bool validLead =
                    (b0 == 0xF0 && b1 >= 0x90 && b1 <= 0xBF) ||
                    (b0 == 0xF4 && b1 >= 0x80 && b1 <= 0x8F) ||
                    (b0 >= 0xF1 && b0 <= 0xF3 && (b1 & 0xC0) == 0x80);
                if (validLead && (b2 & 0xC0) == 0x80 && (b3 & 0xC0) == 0x80) {
                    out.push_back(static_cast<char>(b0));
                    out.push_back(static_cast<char>(b1));
                    out.push_back(static_cast<char>(b2));
                    out.push_back(static_cast<char>(b3));
                    i += 4;
                    continue;
                }
            }
            out.push_back('?');
            ++i;
        } else {
            out.push_back('?');
            ++i;
        }
    }
    return out;
}

std::string jsonEscape(const std::string& input) {
    std::string out;
    out.reserve(input.size() + 8);
    for (unsigned char c : input) {
        switch (c) {
            case '"':  out += "\\\""; break;
            case '\\': out += "\\\\"; break;
            case '\b': out += "\\b"; break;
            case '\f': out += "\\f"; break;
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
                break;
        }
    }
    return out;
}

std::string jsonQuoted(const std::string& s) {
    return "\"" + jsonEscape(s) + "\"";
}

std::string jsonNum(double v) {
    if (!std::isfinite(v)) return "0";
    char buf[48];
    std::snprintf(buf, sizeof(buf), "%.6g", v);
    return std::string(buf);
}

ScriptRunContext* activeCtx() {
    return static_cast<ScriptRunContext*>(py_getvmctx());
}

bool checkGuardsAndPush(ScriptRunContext* ctx, const std::string& commandJson) {
    if (ctx == nullptr) {
        return RuntimeError("Internal scripting context unavailable");
    }
    const auto elapsed = std::chrono::duration_cast<std::chrono::milliseconds>(
        std::chrono::steady_clock::now() - ctx->startTime
    ).count();
    if (elapsed >= ctx->timeoutMs) {
        ctx->timedOut = true;
        return TimeoutError("Script timed out (infinite loop protection)");
    }
    if (static_cast<int>(ctx->commands.size()) >= ctx->maxCommands) {
        return RuntimeError("Command limit exceeded (max %d ops)", ctx->maxCommands);
    }
    ctx->commands.push_back(commandJson);
    return true;
}

bool readFloatArg(py_Ref ref, double* out) {
    if (!py_castfloat(ref, out)) return false;
    if (!std::isfinite(*out)) *out = 0.0;
    return true;
}

bool readIntArg(py_Ref ref, int64_t* out) {
    if (py_isint(ref)) {
        *out = py_toint(ref);
        return true;
    }
    if (py_isfloat(ref)) {
        double d = py_tofloat(ref);
        *out = std::isfinite(d) ? static_cast<int64_t>(d) : 0;
        return true;
    }
    return TypeError("expected int argument");
}

bool readStringArg(py_Ref ref, std::string* out) {
    if (!py_isstr(ref)) {
        return TypeError("expected str argument");
    }
    const char* s = py_tostr(ref);
    *out = (s != nullptr) ? std::string(s) : std::string();
    return true;
}

bool readBoolArg(py_Ref ref, bool* out) {
    const int b = py_bool(ref);
    if (b < 0) return false;
    *out = (b != 0);
    return true;
}

bool readSeqLength(py_Ref seq, int* outLen, bool* isTuple) {
    if (py_islist(seq)) {
        *outLen = py_list_len(seq);
        *isTuple = false;
        return true;
    }
    if (py_istuple(seq)) {
        *outLen = py_tuple_len(seq);
        *isTuple = true;
        return true;
    }
    return TypeError("expected list or tuple");
}

py_Ref getSeqItem(py_Ref seq, bool isTuple, int idx) {
    return isTuple ? py_tuple_getitem(seq, idx) : py_list_getitem(seq, idx);
}

bool readVec3Arg(py_Ref ref, double* ox, double* oy, double* oz) {
    if (py_isnone(ref)) {
        return true;
    }
    if (py_islist(ref) || py_istuple(ref)) {
        int len = 0;
        bool isTuple = false;
        if (!readSeqLength(ref, &len, &isTuple)) return false;
        if (len < 3) return TypeError("expected 3-element vec3 tuple or list");
        if (!readFloatArg(getSeqItem(ref, isTuple, 0), ox)) return false;
        if (!readFloatArg(getSeqItem(ref, isTuple, 1), oy)) return false;
        if (!readFloatArg(getSeqItem(ref, isTuple, 2), oz)) return false;
        return true;
    }
    if (py_isstr(ref)) {
        const char* s = py_tostr(ref);
        if (s == nullptr || s[0] == '\0') return true;
        std::istringstream ss(s);
        std::string tok;
        double vals[3] = {*ox, *oy, *oz};
        int idx = 0;
        while (idx < 3 && std::getline(ss, tok, ',')) {
            char* endPtr = nullptr;
            double v = std::strtod(tok.c_str(), &endPtr);
            if (endPtr != tok.c_str() && std::isfinite(v)) {
                vals[idx] = v;
            }
            ++idx;
        }
        *ox = vals[0];
        *oy = vals[1];
        *oz = vals[2];
        return true;
    }
    return TypeError("expected vec3 tuple/list or 'x,y,z' string");
}

bool readBatchSpecsArg(py_Ref ref, std::string* out) {
    if (py_isnone(ref)) {
        out->clear();
        return true;
    }
    if (py_isstr(ref)) {
        const char* s = py_tostr(ref);
        *out = (s != nullptr) ? std::string(s) : std::string();
        return true;
    }
    if (py_islist(ref) || py_istuple(ref)) {
        int rowCount = 0;
        bool outerTuple = false;
        if (!readSeqLength(ref, &rowCount, &outerTuple)) return false;
        if (rowCount > 64) rowCount = 64;
        std::ostringstream oss;
        for (int i = 0; i < rowCount; ++i) {
            py_Ref row = getSeqItem(ref, outerTuple, i);
            if (py_isstr(row)) {
                const char* rs = py_tostr(row);
                if (rs != nullptr && rs[0] != '\0') {
                    if (i > 0) oss << ';';
                    oss << rs;
                }
                continue;
            }
            int cols = 0;
            bool innerTuple = false;
            if (!readSeqLength(row, &cols, &innerTuple)) return false;
            if (i > 0) oss << ';';
            const int lim = (cols < 8) ? cols : 8;
            for (int c = 0; c < lim; ++c) {
                if (c > 0) oss << ',';
                py_Ref cell = getSeqItem(row, innerTuple, c);
                if (py_isstr(cell)) {
                    const char* cs = py_tostr(cell);
                    if (cs != nullptr) oss << cs;
                } else {
                    double dv = 0.0;
                    if (!readFloatArg(cell, &dv)) return false;
                    oss << jsonNum(dv);
                }
            }
        }
        *out = oss.str();
        return true;
    }
    return TypeError("expected specs str or list of tuples");
}

// ---------- Sandbox Callbacks ----------

char* sandboxImportFile(const char* /*path*/, int* data_size) {
    if (data_size != nullptr) *data_size = 0;
    return nullptr; // Zero filesystem module loading
}

int sandboxGetChr() {
    return EOF; // Prevent input() blocking
}

void sandboxPrint(const char* text) {
    ScriptRunContext* ctx = activeCtx();
    if (ctx == nullptr || text == nullptr) return;
    if (static_cast<int>(ctx->logs.size()) >= kMaxLogLines) return;

    for (const char* p = text; *p != '\0'; ++p) {
        const char ch = *p;
        if (ch == '\n') {
            if (static_cast<int>(ctx->logs.size()) < kMaxLogLines) {
                ctx->logs.push_back(ctx->pendingLine);
            }
            ctx->pendingLine.clear();
        } else if (ch != '\r') {
            if (ctx->pendingLine.size() < kMaxLogLineChars) {
                ctx->pendingLine.push_back(ch);
            }
        }
    }
}

void sandboxFlush() {
    // No-op; pendingLine is flushed at end of execution
}

// ---------- dpy Module Bindings ----------

static bool dpy_add_primitive(int /*argc*/, py_StackRef argv) {
    std::string kind, name, color;
    double x, y, z, rx, ry, rz, sx, sy, sz;
    if (!readStringArg(py_arg(0), &kind)) return false;
    if (!readStringArg(py_arg(1), &name)) return false;
    if (!readFloatArg(py_arg(2), &x)) return false;
    if (!readFloatArg(py_arg(3), &y)) return false;
    if (!readFloatArg(py_arg(4), &z)) return false;
    if (!readFloatArg(py_arg(5), &rx)) return false;
    if (!readFloatArg(py_arg(6), &ry)) return false;
    if (!readFloatArg(py_arg(7), &rz)) return false;
    if (!readFloatArg(py_arg(8), &sx)) return false;
    if (!readFloatArg(py_arg(9), &sy)) return false;
    if (!readFloatArg(py_arg(10), &sz)) return false;
    if (!readStringArg(py_arg(11), &color)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"add_primitive\""
        << ",\"kind\":" << jsonQuoted(kind)
        << ",\"name\":" << jsonQuoted(name)
        << ",\"x\":" << jsonNum(x) << ",\"y\":" << jsonNum(y) << ",\"z\":" << jsonNum(z)
        << ",\"rx\":" << jsonNum(rx) << ",\"ry\":" << jsonNum(ry) << ",\"rz\":" << jsonNum(rz)
        << ",\"sx\":" << jsonNum(sx) << ",\"sy\":" << jsonNum(sy) << ",\"sz\":" << jsonNum(sz)
        << ",\"color\":" << jsonQuoted(color) << "}";

    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), name.c_str());
    return true;
}

static bool dpy_add_camera(int /*argc*/, py_StackRef argv) {
    std::string name;
    double x, y, z, fov;
    bool makeActive = true;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readFloatArg(py_arg(1), &x)) return false;
    if (!readFloatArg(py_arg(2), &y)) return false;
    if (!readFloatArg(py_arg(3), &z)) return false;
    if (!readFloatArg(py_arg(4), &fov)) return false;
    if (!readBoolArg(py_arg(5), &makeActive)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"add_camera\""
        << ",\"name\":" << jsonQuoted(name)
        << ",\"x\":" << jsonNum(x) << ",\"y\":" << jsonNum(y) << ",\"z\":" << jsonNum(z)
        << ",\"fov\":" << jsonNum(fov)
        << ",\"make_active\":" << (makeActive ? "true" : "false") << "}";

    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), name.c_str());
    return true;
}

static bool dpy_create_mesh(int /*argc*/, py_StackRef argv) {
    std::string name, color;
    if (!readStringArg(py_arg(0), &name)) return false;
    py_Ref vertsRef = py_arg(1);
    py_Ref facesRef = py_arg(2);
    if (!readStringArg(py_arg(3), &color)) return false;

    if (py_isnone(vertsRef) || py_isnone(facesRef)) {
        return ValueError("create_mesh requires vertices and faces lists");
    }

    int vCount = 0;
    bool vTuple = false;
    if (!readSeqLength(vertsRef, &vCount, &vTuple)) return false;
    if (vCount <= 0 || vCount > kMaxCustomVertices) {
        return ValueError("create_mesh vertices count must be in 1..%d", kMaxCustomVertices);
    }

    int fCount = 0;
    bool fTuple = false;
    if (!readSeqLength(facesRef, &fCount, &fTuple)) return false;
    if (fCount <= 0 || fCount > kMaxCustomFaces) {
        return ValueError("create_mesh faces count must be in 1..%d", kMaxCustomFaces);
    }

    std::ostringstream oss;
    oss << "{\"op\":\"create_mesh\",\"name\":" << jsonQuoted(name) << ",\"vertices\":[";
    for (int i = 0; i < vCount; ++i) {
        py_Ref vItem = getSeqItem(vertsRef, vTuple, i);
        int compLen = 0;
        bool compTuple = false;
        if (!readSeqLength(vItem, &compLen, &compTuple)) return false;
        if (compLen < 3) {
            return ValueError("each vertex must be a 3-number tuple/list [x, y, z]");
        }
        double vx = 0.0, vy = 0.0, vz = 0.0;
        if (!readFloatArg(getSeqItem(vItem, compTuple, 0), &vx)) return false;
        if (!readFloatArg(getSeqItem(vItem, compTuple, 1), &vy)) return false;
        if (!readFloatArg(getSeqItem(vItem, compTuple, 2), &vz)) return false;
        if (i > 0) oss << ",";
        oss << "[" << jsonNum(vx) << "," << jsonNum(vy) << "," << jsonNum(vz) << "]";
    }
    oss << "],\"faces\":[";
    for (int i = 0; i < fCount; ++i) {
        py_Ref fItem = getSeqItem(facesRef, fTuple, i);
        int idxLen = 0;
        bool idxTuple = false;
        if (!readSeqLength(fItem, &idxLen, &idxTuple)) return false;
        if (idxLen < 3) {
            return ValueError("each face must have at least 3 vertex indices");
        }
        if (i > 0) oss << ",";
        oss << "[";
        for (int j = 0; j < idxLen; ++j) {
            int64_t idx = 0;
            if (!readIntArg(getSeqItem(fItem, idxTuple, j), &idx)) return false;
            if (j > 0) oss << ",";
            oss << idx;
        }
        oss << "]";
    }
    oss << "],\"color\":" << jsonQuoted(color) << "}";

    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), name.c_str());
    return true;
}

static bool dpy_add_terrain(int /*argc*/, py_StackRef argv) {
    std::string name, color;
    double size, height;
    int64_t seed, resolution;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readFloatArg(py_arg(1), &size)) return false;
    if (!readFloatArg(py_arg(2), &height)) return false;
    if (!readIntArg(py_arg(3), &seed)) return false;
    if (!readIntArg(py_arg(4), &resolution)) return false;
    if (!readStringArg(py_arg(5), &color)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"add_terrain\""
        << ",\"name\":" << jsonQuoted(name)
        << ",\"size\":" << jsonNum(size)
        << ",\"height\":" << jsonNum(height)
        << ",\"seed\":" << seed
        << ",\"resolution\":" << resolution
        << ",\"color\":" << jsonQuoted(color) << "}";

    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), name.c_str());
    return true;
}

static bool dpy_array_linear(int /*argc*/, py_StackRef argv) {
    std::string kind, prefix, color;
    int64_t count;
    double startX, startY, startZ, stepX, stepY, stepZ, rotStepY, sx, sy, sz;
    if (!readStringArg(py_arg(0), &kind)) return false;
    if (!readStringArg(py_arg(1), &prefix)) return false;
    if (!readIntArg(py_arg(2), &count)) return false;
    if (!readFloatArg(py_arg(3), &startX)) return false;
    if (!readFloatArg(py_arg(4), &startY)) return false;
    if (!readFloatArg(py_arg(5), &startZ)) return false;
    if (!readFloatArg(py_arg(6), &stepX)) return false;
    if (!readFloatArg(py_arg(7), &stepY)) return false;
    if (!readFloatArg(py_arg(8), &stepZ)) return false;
    if (!readFloatArg(py_arg(9), &rotStepY)) return false;
    if (!readFloatArg(py_arg(10), &sx)) return false;
    if (!readFloatArg(py_arg(11), &sy)) return false;
    if (!readFloatArg(py_arg(12), &sz)) return false;
    if (!readStringArg(py_arg(13), &color)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"array_linear\""
        << ",\"kind\":" << jsonQuoted(kind)
        << ",\"prefix\":" << jsonQuoted(prefix)
        << ",\"count\":" << count
        << ",\"startX\":" << jsonNum(startX) << ",\"startY\":" << jsonNum(startY) << ",\"startZ\":" << jsonNum(startZ)
        << ",\"stepX\":" << jsonNum(stepX) << ",\"stepY\":" << jsonNum(stepY) << ",\"stepZ\":" << jsonNum(stepZ)
        << ",\"rotStepY\":" << jsonNum(rotStepY)
        << ",\"sx\":" << jsonNum(sx) << ",\"sy\":" << jsonNum(sy) << ",\"sz\":" << jsonNum(sz)
        << ",\"color\":" << jsonQuoted(color) << "}";

    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_array_radial(int /*argc*/, py_StackRef argv) {
    std::string kind, prefix, color;
    int64_t count;
    double radius, centerX, centerY, centerZ, sx, sy, sz;
    if (!readStringArg(py_arg(0), &kind)) return false;
    if (!readStringArg(py_arg(1), &prefix)) return false;
    if (!readIntArg(py_arg(2), &count)) return false;
    if (!readFloatArg(py_arg(3), &radius)) return false;
    if (!readFloatArg(py_arg(4), &centerX)) return false;
    if (!readFloatArg(py_arg(5), &centerY)) return false;
    if (!readFloatArg(py_arg(6), &centerZ)) return false;
    if (!readFloatArg(py_arg(7), &sx)) return false;
    if (!readFloatArg(py_arg(8), &sy)) return false;
    if (!readFloatArg(py_arg(9), &sz)) return false;
    if (!readStringArg(py_arg(10), &color)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"array_radial\""
        << ",\"kind\":" << jsonQuoted(kind)
        << ",\"prefix\":" << jsonQuoted(prefix)
        << ",\"count\":" << count
        << ",\"radius\":" << jsonNum(radius)
        << ",\"centerX\":" << jsonNum(centerX) << ",\"centerY\":" << jsonNum(centerY) << ",\"centerZ\":" << jsonNum(centerZ)
        << ",\"sx\":" << jsonNum(sx) << ",\"sy\":" << jsonNum(sy) << ",\"sz\":" << jsonNum(sz)
        << ",\"color\":" << jsonQuoted(color) << "}";

    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_scatter(int /*argc*/, py_StackRef argv) {
    std::string kind, prefix, color;
    int64_t count, seed;
    double radius, minScale, maxScale;
    if (!readStringArg(py_arg(0), &kind)) return false;
    if (!readStringArg(py_arg(1), &prefix)) return false;
    if (!readIntArg(py_arg(2), &count)) return false;
    if (!readFloatArg(py_arg(3), &radius)) return false;
    if (!readIntArg(py_arg(4), &seed)) return false;
    if (!readFloatArg(py_arg(5), &minScale)) return false;
    if (!readFloatArg(py_arg(6), &maxScale)) return false;
    if (!readStringArg(py_arg(7), &color)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"scatter\""
        << ",\"kind\":" << jsonQuoted(kind)
        << ",\"prefix\":" << jsonQuoted(prefix)
        << ",\"count\":" << count
        << ",\"radius\":" << jsonNum(radius)
        << ",\"seed\":" << seed
        << ",\"minScale\":" << jsonNum(minScale)
        << ",\"maxScale\":" << jsonNum(maxScale)
        << ",\"color\":" << jsonQuoted(color) << "}";

    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_move(int /*argc*/, py_StackRef argv) {
    std::string name;
    double x, y, z;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readFloatArg(py_arg(1), &x)) return false;
    if (!readFloatArg(py_arg(2), &y)) return false;
    if (!readFloatArg(py_arg(3), &z)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"move\",\"name\":" << jsonQuoted(name)
        << ",\"x\":" << jsonNum(x) << ",\"y\":" << jsonNum(y) << ",\"z\":" << jsonNum(z) << "}";

    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_rotate(int /*argc*/, py_StackRef argv) {
    std::string name;
    double rx, ry, rz;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readFloatArg(py_arg(1), &rx)) return false;
    if (!readFloatArg(py_arg(2), &ry)) return false;
    if (!readFloatArg(py_arg(3), &rz)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"rotate\",\"name\":" << jsonQuoted(name)
        << ",\"rx\":" << jsonNum(rx) << ",\"ry\":" << jsonNum(ry) << ",\"rz\":" << jsonNum(rz) << "}";

    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_scale(int /*argc*/, py_StackRef argv) {
    std::string name;
    double sx = 1.0, sy = 1.0, sz = 1.0;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readFloatArg(py_arg(1), &sx)) return false;
    if (py_isnone(py_arg(2))) {
        sy = sx;
    } else if (!readFloatArg(py_arg(2), &sy)) {
        return false;
    }
    if (py_isnone(py_arg(3))) {
        sz = sx;
    } else if (!readFloatArg(py_arg(3), &sz)) {
        return false;
    }

    std::ostringstream oss;
    oss << "{\"op\":\"scale\",\"name\":" << jsonQuoted(name)
        << ",\"sx\":" << jsonNum(sx) << ",\"sy\":" << jsonNum(sy) << ",\"sz\":" << jsonNum(sz) << "}";

    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_delete(int /*argc*/, py_StackRef argv) {
    std::string name;
    if (!readStringArg(py_arg(0), &name)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"delete\",\"name\":" << jsonQuoted(name) << "}";

    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_set_material(int /*argc*/, py_StackRef argv) {
    std::string name, color;
    double metallic, roughness;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readStringArg(py_arg(1), &color)) return false;
    if (!readFloatArg(py_arg(2), &metallic)) return false;
    if (!readFloatArg(py_arg(3), &roughness)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"set_material\",\"name\":" << jsonQuoted(name)
        << ",\"color\":" << jsonQuoted(color)
        << ",\"metallic\":" << jsonNum(metallic)
        << ",\"roughness\":" << jsonNum(roughness) << "}";

    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_set_physics(int /*argc*/, py_StackRef argv) {
    std::string name;
    bool dynamic = true;
    double mass, bounciness;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readBoolArg(py_arg(1), &dynamic)) return false;
    if (!readFloatArg(py_arg(2), &mass)) return false;
    if (!readFloatArg(py_arg(3), &bounciness)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"set_physics\",\"name\":" << jsonQuoted(name)
        << ",\"dynamic\":" << (dynamic ? "true" : "false")
        << ",\"mass\":" << jsonNum(mass)
        << ",\"bounciness\":" << jsonNum(bounciness) << "}";

    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_add_cloth(int /*argc*/, py_StackRef argv) {
    std::string preset, name;
    double x, y, z, wind;
    if (!readStringArg(py_arg(0), &preset)) return false;
    if (!readStringArg(py_arg(1), &name)) return false;
    if (!readFloatArg(py_arg(2), &x)) return false;
    if (!readFloatArg(py_arg(3), &y)) return false;
    if (!readFloatArg(py_arg(4), &z)) return false;
    if (!readFloatArg(py_arg(5), &wind)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"add_cloth\",\"preset\":" << jsonQuoted(preset)
        << ",\"name\":" << jsonQuoted(name)
        << ",\"x\":" << jsonNum(x) << ",\"y\":" << jsonNum(y) << ",\"z\":" << jsonNum(z)
        << ",\"wind\":" << jsonNum(wind) << "}";

    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), name.c_str());
    return true;
}

static bool dpy_keyframe(int /*argc*/, py_StackRef argv) {
    std::string name;
    int64_t frame;
    double x, y, z;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readIntArg(py_arg(1), &frame)) return false;
    if (!readFloatArg(py_arg(2), &x)) return false;
    if (!readFloatArg(py_arg(3), &y)) return false;
    if (!readFloatArg(py_arg(4), &z)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"keyframe\",\"name\":" << jsonQuoted(name)
        << ",\"frame\":" << frame
        << ",\"x\":" << jsonNum(x) << ",\"y\":" << jsonNum(y) << ",\"z\":" << jsonNum(z) << "}";

    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_animate_orbit(int /*argc*/, py_StackRef argv) {
    std::string name;
    double centerX, centerY, centerZ, radius, loops;
    int64_t startFrame, endFrame;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readFloatArg(py_arg(1), &centerX)) return false;
    if (!readFloatArg(py_arg(2), &centerY)) return false;
    if (!readFloatArg(py_arg(3), &centerZ)) return false;
    if (!readFloatArg(py_arg(4), &radius)) return false;
    if (!readIntArg(py_arg(5), &startFrame)) return false;
    if (!readIntArg(py_arg(6), &endFrame)) return false;
    if (!readFloatArg(py_arg(7), &loops)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"animate_orbit\",\"name\":" << jsonQuoted(name)
        << ",\"centerX\":" << jsonNum(centerX) << ",\"centerY\":" << jsonNum(centerY) << ",\"centerZ\":" << jsonNum(centerZ)
        << ",\"radius\":" << jsonNum(radius)
        << ",\"startFrame\":" << startFrame
        << ",\"endFrame\":" << endFrame
        << ",\"loops\":" << jsonNum(loops) << "}";

    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_camera_look_at(int /*argc*/, py_StackRef argv) {
    std::string camName, targetName;
    bool follow = false;
    double heightOffset = 1.15;
    if (!readStringArg(py_arg(0), &camName)) return false;
    if (!readStringArg(py_arg(1), &targetName)) return false;
    if (!readBoolArg(py_arg(2), &follow)) return false;
    if (!readFloatArg(py_arg(3), &heightOffset)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"camera_look_at\",\"camName\":" << jsonQuoted(camName)
        << ",\"targetName\":" << jsonQuoted(targetName)
        << ",\"follow\":" << (follow ? "true" : "false")
        << ",\"height_offset\":" << jsonNum(heightOffset) << "}";

    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_camera_shake(int /*argc*/, py_StackRef argv) {
    std::string camName, preset;
    double intensity;
    if (!readStringArg(py_arg(0), &camName)) return false;
    if (!readStringArg(py_arg(1), &preset)) return false;
    if (!readFloatArg(py_arg(2), &intensity)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"camera_shake\",\"camName\":" << jsonQuoted(camName)
        << ",\"preset\":" << jsonQuoted(preset)
        << ",\"intensity\":" << jsonNum(intensity) << "}";

    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_camera_cut(int /*argc*/, py_StackRef argv) {
    int64_t frame, blendFrames;
    std::string camName;
    if (!readIntArg(py_arg(0), &frame)) return false;
    if (!readStringArg(py_arg(1), &camName)) return false;
    if (!readIntArg(py_arg(2), &blendFrames)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"camera_cut\",\"frame\":" << frame
        << ",\"camName\":" << jsonQuoted(camName)
        << ",\"blendFrames\":" << blendFrames << "}";

    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

// ---------- Blender-Style Modifiers (9) ----------

static bool dpy_mirror(int /*argc*/, py_StackRef argv) {
    std::string name, axis;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readStringArg(py_arg(1), &axis)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"mirror\",\"name\":" << jsonQuoted(name)
        << ",\"axis\":" << jsonQuoted(axis) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_subdivide(int /*argc*/, py_StackRef argv) {
    std::string name;
    int64_t iterations;
    double smooth;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readIntArg(py_arg(1), &iterations)) return false;
    if (!readFloatArg(py_arg(2), &smooth)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"subdivide\",\"name\":" << jsonQuoted(name)
        << ",\"iterations\":" << iterations
        << ",\"smooth\":" << jsonNum(smooth) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_deform(int /*argc*/, py_StackRef argv) {
    std::string name, mode, axis;
    double factor;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readStringArg(py_arg(1), &mode)) return false;
    if (!readFloatArg(py_arg(2), &factor)) return false;
    if (!readStringArg(py_arg(3), &axis)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"deform\",\"name\":" << jsonQuoted(name)
        << ",\"mode\":" << jsonQuoted(mode)
        << ",\"factor\":" << jsonNum(factor)
        << ",\"axis\":" << jsonQuoted(axis) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_solidify(int /*argc*/, py_StackRef argv) {
    std::string name;
    double thickness;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readFloatArg(py_arg(1), &thickness)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"solidify\",\"name\":" << jsonQuoted(name)
        << ",\"thickness\":" << jsonNum(thickness) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_decimate(int /*argc*/, py_StackRef argv) {
    std::string name;
    double ratio;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readFloatArg(py_arg(1), &ratio)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"decimate\",\"name\":" << jsonQuoted(name)
        << ",\"ratio\":" << jsonNum(ratio) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_merge(int /*argc*/, py_StackRef argv) {
    py_Ref namesRef = py_arg(0);
    std::string outName;
    if (!readStringArg(py_arg(1), &outName)) return false;
    if (py_isnone(namesRef)) {
        return ValueError("merge requires a list of node names");
    }
    int count = 0;
    bool isTuple = false;
    if (!readSeqLength(namesRef, &count, &isTuple)) return false;
    if (count < 2 || count > 200) {
        return ValueError("merge requires between 2 and 200 node names");
    }
    std::ostringstream oss;
    oss << "{\"op\":\"merge\",\"out_name\":" << jsonQuoted(outName) << ",\"names\":[";
    for (int i = 0; i < count; ++i) {
        std::string itemName;
        if (!readStringArg(getSeqItem(namesRef, isTuple, i), &itemName)) return false;
        if (i > 0) oss << ",";
        oss << jsonQuoted(itemName);
    }
    oss << "]}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), outName.c_str());
    return true;
}

static bool dpy_bevel(int /*argc*/, py_StackRef argv) {
    std::string name;
    double amount;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readFloatArg(py_arg(1), &amount)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"bevel\",\"name\":" << jsonQuoted(name)
        << ",\"amount\":" << jsonNum(amount) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_displace(int /*argc*/, py_StackRef argv) {
    std::string name;
    double strength, freq;
    int64_t seed;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readFloatArg(py_arg(1), &strength)) return false;
    if (!readFloatArg(py_arg(2), &freq)) return false;
    if (!readIntArg(py_arg(3), &seed)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"displace\",\"name\":" << jsonQuoted(name)
        << ",\"strength\":" << jsonNum(strength)
        << ",\"freq\":" << jsonNum(freq)
        << ",\"seed\":" << seed << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_auto_uv(int /*argc*/, py_StackRef argv) {
    std::string name, mode;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readStringArg(py_arg(1), &mode)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"auto_uv\",\"name\":" << jsonQuoted(name)
        << ",\"mode\":" << jsonQuoted(mode) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

// ---------- Geometry Nodes & Spline Path (7) ----------

static bool dpy_create_lathe(int /*argc*/, py_StackRef argv) {
    std::string name, color;
    int64_t segments;
    if (!readStringArg(py_arg(0), &name)) return false;
    py_Ref ptsRef = py_arg(1);
    if (!readIntArg(py_arg(2), &segments)) return false;
    if (!readStringArg(py_arg(3), &color)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"create_lathe\",\"name\":" << jsonQuoted(name)
        << ",\"segments\":" << segments
        << ",\"color\":" << jsonQuoted(color);

    if (py_isnone(ptsRef)) {
        oss << ",\"preset\":\"kalash\"";
    } else if (py_isstr(ptsRef)) {
        std::string preset;
        if (!readStringArg(ptsRef, &preset)) return false;
        oss << ",\"preset\":" << jsonQuoted(preset);
    } else {
        int count = 0;
        bool isTuple = false;
        if (!readSeqLength(ptsRef, &count, &isTuple)) return false;
        if (count < 2 || count > 256) {
            return ValueError("create_lathe points count must be in 2..256");
        }
        oss << ",\"points\":[";
        for (int i = 0; i < count; ++i) {
            py_Ref pairRef = getSeqItem(ptsRef, isTuple, i);
            int pLen = 0;
            bool pTuple = false;
            if (!readSeqLength(pairRef, &pLen, &pTuple)) return false;
            if (pLen < 2) {
                return ValueError("each lathe profile point must be [radius, y]");
            }
            double pr = 0.0, py = 0.0;
            if (!readFloatArg(getSeqItem(pairRef, pTuple, 0), &pr)) return false;
            if (!readFloatArg(getSeqItem(pairRef, pTuple, 1), &py)) return false;
            if (i > 0) oss << ",";
            oss << "[" << jsonNum(pr) << "," << jsonNum(py) << "]";
        }
        oss << "]";
    }
    oss << "}";

    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), name.c_str());
    return true;
}

static bool serializeVec3List(py_Ref seqRef, const char* fnName, std::ostringstream& oss) {
    if (py_isnone(seqRef)) {
        return ValueError("%s requires a list of [x, y, z] points", fnName);
    }
    int count = 0;
    bool isTuple = false;
    if (!readSeqLength(seqRef, &count, &isTuple)) return false;
    if (count < 2 || count > 256) {
        return ValueError("%s points count must be in 2..256", fnName);
    }
    oss << "[";
    for (int i = 0; i < count; ++i) {
        py_Ref item = getSeqItem(seqRef, isTuple, i);
        int compLen = 0;
        bool compTuple = false;
        if (!readSeqLength(item, &compLen, &compTuple)) return false;
        if (compLen < 3) {
            return ValueError("%s: each point must be [x, y, z]", fnName);
        }
        double px = 0.0, py = 0.0, pz = 0.0;
        if (!readFloatArg(getSeqItem(item, compTuple, 0), &px)) return false;
        if (!readFloatArg(getSeqItem(item, compTuple, 1), &py)) return false;
        if (!readFloatArg(getSeqItem(item, compTuple, 2), &pz)) return false;
        if (i > 0) oss << ",";
        oss << "[" << jsonNum(px) << "," << jsonNum(py) << "," << jsonNum(pz) << "]";
    }
    oss << "]";
    return true;
}

static bool dpy_create_tube(int /*argc*/, py_StackRef argv) {
    std::string name, color;
    double radius;
    int64_t radialSegments, steps;
    if (!readStringArg(py_arg(0), &name)) return false;
    py_Ref ptsRef = py_arg(1);
    if (!readFloatArg(py_arg(2), &radius)) return false;
    if (!readStringArg(py_arg(3), &color)) return false;
    if (!readIntArg(py_arg(4), &radialSegments)) return false;
    if (!readIntArg(py_arg(5), &steps)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"create_tube\",\"name\":" << jsonQuoted(name)
        << ",\"radius\":" << jsonNum(radius)
        << ",\"color\":" << jsonQuoted(color)
        << ",\"radial_segments\":" << radialSegments
        << ",\"steps\":" << steps
        << ",\"points\":";
    if (!serializeVec3List(ptsRef, "create_tube", oss)) return false;
    oss << "}";

    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), name.c_str());
    return true;
}

static bool dpy_add_tree(int /*argc*/, py_StackRef argv) {
    std::string name, style;
    double x, y, z, height;
    int64_t seed;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readStringArg(py_arg(1), &style)) return false;
    if (!readFloatArg(py_arg(2), &x)) return false;
    if (!readFloatArg(py_arg(3), &y)) return false;
    if (!readFloatArg(py_arg(4), &z)) return false;
    if (!readIntArg(py_arg(5), &seed)) return false;
    if (!readFloatArg(py_arg(6), &height)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"add_tree\",\"name\":" << jsonQuoted(name)
        << ",\"style\":" << jsonQuoted(style)
        << ",\"x\":" << jsonNum(x) << ",\"y\":" << jsonNum(y) << ",\"z\":" << jsonNum(z)
        << ",\"seed\":" << seed
        << ",\"height\":" << jsonNum(height) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), name.c_str());
    return true;
}

static bool dpy_add_cloud(int /*argc*/, py_StackRef argv) {
    std::string name;
    double x, y, z, radius;
    int64_t seed;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readFloatArg(py_arg(1), &x)) return false;
    if (!readFloatArg(py_arg(2), &y)) return false;
    if (!readFloatArg(py_arg(3), &z)) return false;
    if (!readFloatArg(py_arg(4), &radius)) return false;
    if (!readIntArg(py_arg(5), &seed)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"add_cloud\",\"name\":" << jsonQuoted(name)
        << ",\"x\":" << jsonNum(x) << ",\"y\":" << jsonNum(y) << ",\"z\":" << jsonNum(z)
        << ",\"radius\":" << jsonNum(radius)
        << ",\"seed\":" << seed << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), name.c_str());
    return true;
}

static bool dpy_add_rock(int /*argc*/, py_StackRef argv) {
    std::string name;
    double x, y, z, radius;
    int64_t seed;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readFloatArg(py_arg(1), &x)) return false;
    if (!readFloatArg(py_arg(2), &y)) return false;
    if (!readFloatArg(py_arg(3), &z)) return false;
    if (!readFloatArg(py_arg(4), &radius)) return false;
    if (!readIntArg(py_arg(5), &seed)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"add_rock\",\"name\":" << jsonQuoted(name)
        << ",\"x\":" << jsonNum(x) << ",\"y\":" << jsonNum(y) << ",\"z\":" << jsonNum(z)
        << ",\"radius\":" << jsonNum(radius)
        << ",\"seed\":" << seed << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), name.c_str());
    return true;
}

static bool dpy_emit_particles(int /*argc*/, py_StackRef argv) {
    std::string preset;
    int64_t count, startFrame, endFrame, seed;
    double radius;
    if (!readStringArg(py_arg(0), &preset)) return false;
    if (!readIntArg(py_arg(1), &count)) return false;
    if (!readFloatArg(py_arg(2), &radius)) return false;
    if (!readIntArg(py_arg(3), &startFrame)) return false;
    if (!readIntArg(py_arg(4), &endFrame)) return false;
    if (!readIntArg(py_arg(5), &seed)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"emit_particles\",\"preset\":" << jsonQuoted(preset)
        << ",\"count\":" << count
        << ",\"radius\":" << jsonNum(radius)
        << ",\"start_frame\":" << startFrame
        << ",\"end_frame\":" << endFrame
        << ",\"seed\":" << seed << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_animate_along_path(int /*argc*/, py_StackRef argv) {
    std::string name;
    int64_t startFrame, endFrame;
    bool autoOrient = true;
    if (!readStringArg(py_arg(0), &name)) return false;
    py_Ref ptsRef = py_arg(1);
    if (!readIntArg(py_arg(2), &startFrame)) return false;
    if (!readIntArg(py_arg(3), &endFrame)) return false;
    if (!readBoolArg(py_arg(4), &autoOrient)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"animate_along_path\",\"name\":" << jsonQuoted(name)
        << ",\"start_frame\":" << startFrame
        << ",\"end_frame\":" << endFrame
        << ",\"auto_orient\":" << (autoOrient ? "true" : "false")
        << ",\"points\":";
    if (!serializeVec3List(ptsRef, "animate_along_path", oss)) return false;
    oss << "}";

    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

// ---------- A-to-Z Full Director API (18 new ops) ----------

static bool dpy_clear_scene(int /*argc*/, py_StackRef /*argv*/) {
    if (!checkGuardsAndPush(activeCtx(), "{\"op\":\"clear_scene\"}")) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_set_timeline(int /*argc*/, py_StackRef argv) {
    int64_t totalFrames, fps;
    if (!readIntArg(py_arg(0), &totalFrames)) return false;
    if (!readIntArg(py_arg(1), &fps)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"set_timeline\",\"total_frames\":" << totalFrames
        << ",\"fps\":" << fps << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_set_sky(int /*argc*/, py_StackRef argv) {
    std::string preset;
    if (!readStringArg(py_arg(0), &preset)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"set_sky\",\"preset\":" << jsonQuoted(preset) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_set_green_screen(int /*argc*/, py_StackRef argv) {
    bool enabled = true;
    if (!readBoolArg(py_arg(0), &enabled)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"set_green_screen\",\"enabled\":" << (enabled ? "true" : "false") << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_add_light(int /*argc*/, py_StackRef argv) {
    std::string kind, name, color;
    double x, y, z, intensity;
    if (!readStringArg(py_arg(0), &kind)) return false;
    if (!readStringArg(py_arg(1), &name)) return false;
    if (!readFloatArg(py_arg(2), &x)) return false;
    if (!readFloatArg(py_arg(3), &y)) return false;
    if (!readFloatArg(py_arg(4), &z)) return false;
    if (!readStringArg(py_arg(5), &color)) return false;
    if (!readFloatArg(py_arg(6), &intensity)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"add_light\",\"kind\":" << jsonQuoted(kind)
        << ",\"name\":" << jsonQuoted(name)
        << ",\"x\":" << jsonNum(x) << ",\"y\":" << jsonNum(y) << ",\"z\":" << jsonNum(z)
        << ",\"color\":" << jsonQuoted(color)
        << ",\"intensity\":" << jsonNum(intensity) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), name.c_str());
    return true;
}

static bool dpy_add_text3d(int /*argc*/, py_StackRef argv) {
    std::string text, name, color;
    double x, y, z, scale;
    if (!readStringArg(py_arg(0), &text)) return false;
    if (!readStringArg(py_arg(1), &name)) return false;
    if (!readFloatArg(py_arg(2), &x)) return false;
    if (!readFloatArg(py_arg(3), &y)) return false;
    if (!readFloatArg(py_arg(4), &z)) return false;
    if (!readStringArg(py_arg(5), &color)) return false;
    if (!readFloatArg(py_arg(6), &scale)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"add_text3d\",\"text\":" << jsonQuoted(text)
        << ",\"name\":" << jsonQuoted(name)
        << ",\"x\":" << jsonNum(x) << ",\"y\":" << jsonNum(y) << ",\"z\":" << jsonNum(z)
        << ",\"color\":" << jsonQuoted(color)
        << ",\"scale\":" << jsonNum(scale) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), name.c_str());
    return true;
}

static bool dpy_add_character(int /*argc*/, py_StackRef argv) {
    std::string name, style;
    double x, y, z, rotY;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readStringArg(py_arg(1), &style)) return false;
    if (!readFloatArg(py_arg(2), &x)) return false;
    if (!readFloatArg(py_arg(3), &y)) return false;
    if (!readFloatArg(py_arg(4), &z)) return false;
    if (!readFloatArg(py_arg(5), &rotY)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"add_character\",\"name\":" << jsonQuoted(name)
        << ",\"style\":" << jsonQuoted(style)
        << ",\"x\":" << jsonNum(x) << ",\"y\":" << jsonNum(y) << ",\"z\":" << jsonNum(z)
        << ",\"rot_y\":" << jsonNum(rotY) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), name.c_str());
    return true;
}

static bool dpy_apply_preset(int /*argc*/, py_StackRef argv) {
    std::string name, presetId;
    int64_t startFrame, duration;
    bool loop = true;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readStringArg(py_arg(1), &presetId)) return false;
    if (!readIntArg(py_arg(2), &startFrame)) return false;
    if (!readIntArg(py_arg(3), &duration)) return false;
    if (!readBoolArg(py_arg(4), &loop)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"apply_preset\",\"name\":" << jsonQuoted(name)
        << ",\"preset_id\":" << jsonQuoted(presetId)
        << ",\"start_frame\":" << startFrame
        << ",\"duration\":" << duration
        << ",\"loop\":" << (loop ? "true" : "false") << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_pose_bone(int /*argc*/, py_StackRef argv) {
    std::string name, bone;
    double rx, ry, rz;
    int64_t frame;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readStringArg(py_arg(1), &bone)) return false;
    if (!readFloatArg(py_arg(2), &rx)) return false;
    if (!readFloatArg(py_arg(3), &ry)) return false;
    if (!readFloatArg(py_arg(4), &rz)) return false;
    if (!readIntArg(py_arg(5), &frame)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"pose_bone\",\"name\":" << jsonQuoted(name)
        << ",\"bone\":" << jsonQuoted(bone)
        << ",\"rx\":" << jsonNum(rx) << ",\"ry\":" << jsonNum(ry) << ",\"rz\":" << jsonNum(rz)
        << ",\"frame\":" << frame << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_set_expression(int /*argc*/, py_StackRef argv) {
    std::string name, mood;
    int64_t startFrame, duration;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readStringArg(py_arg(1), &mood)) return false;
    if (!readIntArg(py_arg(2), &startFrame)) return false;
    if (!readIntArg(py_arg(3), &duration)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"set_expression\",\"name\":" << jsonQuoted(name)
        << ",\"mood\":" << jsonQuoted(mood)
        << ",\"start_frame\":" << startFrame
        << ",\"duration\":" << duration << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_set_speaker(int /*argc*/, py_StackRef argv) {
    std::string name = "ALL";
    if (!py_isnone(py_arg(0))) {
        if (!readStringArg(py_arg(0), &name)) return false;
    }
    std::ostringstream oss;
    oss << "{\"op\":\"set_speaker\",\"name\":" << jsonQuoted(name) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_set_camera_fov(int /*argc*/, py_StackRef argv) {
    std::string name;
    double fov;
    int64_t frame;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readFloatArg(py_arg(1), &fov)) return false;
    if (!readIntArg(py_arg(2), &frame)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"set_camera_fov\",\"name\":" << jsonQuoted(name)
        << ",\"fov\":" << jsonNum(fov)
        << ",\"frame\":" << frame << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_camera_roll(int /*argc*/, py_StackRef argv) {
    std::string name;
    double deg;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readFloatArg(py_arg(1), &deg)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"camera_roll\",\"name\":" << jsonQuoted(name)
        << ",\"deg\":" << jsonNum(deg) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_parent(int /*argc*/, py_StackRef argv) {
    std::string childName, parentName, boneName;
    if (!readStringArg(py_arg(0), &childName)) return false;
    if (!py_isnone(py_arg(1))) {
        if (!readStringArg(py_arg(1), &parentName)) return false;
    }
    if (!py_isnone(py_arg(2))) {
        if (!readStringArg(py_arg(2), &boneName)) return false;
    }
    std::ostringstream oss;
    oss << "{\"op\":\"parent\",\"child_name\":" << jsonQuoted(childName)
        << ",\"parent_name\":" << jsonQuoted(parentName)
        << ",\"bone_name\":" << jsonQuoted(boneName) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_set_visibility(int /*argc*/, py_StackRef argv) {
    std::string name;
    bool visible = true;
    int64_t frame;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readBoolArg(py_arg(1), &visible)) return false;
    if (!readIntArg(py_arg(2), &frame)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"set_visibility\",\"name\":" << jsonQuoted(name)
        << ",\"visible\":" << (visible ? "true" : "false")
        << ",\"frame\":" << frame << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_keyframe_transform(int /*argc*/, py_StackRef argv) {
    std::string name;
    int64_t frame;
    double x, y, z, rx, ry, rz, sx, sy, sz;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readIntArg(py_arg(1), &frame)) return false;
    if (!readFloatArg(py_arg(2), &x)) return false;
    if (!readFloatArg(py_arg(3), &y)) return false;
    if (!readFloatArg(py_arg(4), &z)) return false;
    if (!readFloatArg(py_arg(5), &rx)) return false;
    if (!readFloatArg(py_arg(6), &ry)) return false;
    if (!readFloatArg(py_arg(7), &rz)) return false;
    if (!readFloatArg(py_arg(8), &sx)) return false;
    if (!readFloatArg(py_arg(9), &sy)) return false;
    if (!readFloatArg(py_arg(10), &sz)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"keyframe_transform\",\"name\":" << jsonQuoted(name)
        << ",\"frame\":" << frame
        << ",\"x\":" << jsonNum(x) << ",\"y\":" << jsonNum(y) << ",\"z\":" << jsonNum(z)
        << ",\"rx\":" << jsonNum(rx) << ",\"ry\":" << jsonNum(ry) << ",\"rz\":" << jsonNum(rz)
        << ",\"sx\":" << jsonNum(sx) << ",\"sy\":" << jsonNum(sy) << ",\"sz\":" << jsonNum(sz) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_bake_physics(int /*argc*/, py_StackRef argv) {
    int64_t startFrame, endFrame;
    if (!readIntArg(py_arg(0), &startFrame)) return false;
    if (!readIntArg(py_arg(1), &endFrame)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"bake_physics\",\"start_frame\":" << startFrame
        << ",\"end_frame\":" << endFrame << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_bake_ragdoll(int /*argc*/, py_StackRef argv) {
    std::string name;
    double impulse;
    int64_t startFrame, endFrame;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readFloatArg(py_arg(1), &impulse)) return false;
    if (!readIntArg(py_arg(2), &startFrame)) return false;
    if (!readIntArg(py_arg(3), &endFrame)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"bake_ragdoll\",\"name\":" << jsonQuoted(name)
        << ",\"impulse\":" << jsonNum(impulse)
        << ",\"start_frame\":" << startFrame
        << ",\"end_frame\":" << endFrame << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

// ---------- 18 Pro Mesh Modifiers ----------

static bool dpy_wireframe(int /*argc*/, py_StackRef argv) {
    std::string name;
    double thickness;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readFloatArg(py_arg(1), &thickness)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"wireframe\",\"name\":" << jsonQuoted(name)
        << ",\"thickness\":" << jsonNum(thickness) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_voxel_remesh(int /*argc*/, py_StackRef argv) {
    std::string name;
    double voxelSize;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readFloatArg(py_arg(1), &voxelSize)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"voxel_remesh\",\"name\":" << jsonQuoted(name)
        << ",\"voxel_size\":" << jsonNum(voxelSize) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_low_poly_facet(int /*argc*/, py_StackRef argv) {
    std::string name;
    double jitter;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readFloatArg(py_arg(1), &jitter)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"low_poly_facet\",\"name\":" << jsonQuoted(name)
        << ",\"jitter\":" << jsonNum(jitter) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_cast_sphere(int /*argc*/, py_StackRef argv) {
    std::string name;
    double factor;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readFloatArg(py_arg(1), &factor)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"cast_sphere\",\"name\":" << jsonQuoted(name)
        << ",\"factor\":" << jsonNum(factor) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_inflate(int /*argc*/, py_StackRef argv) {
    std::string name;
    double amount;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readFloatArg(py_arg(1), &amount)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"inflate\",\"name\":" << jsonQuoted(name)
        << ",\"amount\":" << jsonNum(amount) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_ground_snap(int /*argc*/, py_StackRef argv) {
    std::string name;
    if (!readStringArg(py_arg(0), &name)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"ground_snap\",\"name\":" << jsonQuoted(name) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_explode_pieces(int /*argc*/, py_StackRef argv) {
    std::string name;
    int64_t pieces;
    double spread;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readIntArg(py_arg(1), &pieces)) return false;
    if (!readFloatArg(py_arg(2), &spread)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"explode_pieces\",\"name\":" << jsonQuoted(name)
        << ",\"pieces\":" << pieces
        << ",\"spread\":" << jsonNum(spread) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_squash_stretch(int /*argc*/, py_StackRef argv) {
    std::string name, axis;
    double amount;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readFloatArg(py_arg(1), &amount)) return false;
    if (!readStringArg(py_arg(2), &axis)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"squash_stretch\",\"name\":" << jsonQuoted(name)
        << ",\"amount\":" << jsonNum(amount)
        << ",\"axis\":" << jsonQuoted(axis) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_snap_to_terrain(int /*argc*/, py_StackRef argv) {
    std::string name, terrainName;
    bool alignSlope = false;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readStringArg(py_arg(1), &terrainName)) return false;
    if (!readBoolArg(py_arg(2), &alignSlope)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"snap_to_terrain\",\"name\":" << jsonQuoted(name)
        << ",\"terrain_name\":" << jsonQuoted(terrainName)
        << ",\"align_slope\":" << (alignSlope ? "true" : "false") << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_auto_smooth(int /*argc*/, py_StackRef argv) {
    std::string name;
    double angleDeg;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readFloatArg(py_arg(1), &angleDeg)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"auto_smooth\",\"name\":" << jsonQuoted(name)
        << ",\"angle_deg\":" << jsonNum(angleDeg) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_clean_mesh(int /*argc*/, py_StackRef argv) {
    std::string name;
    double mergeDist;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readFloatArg(py_arg(1), &mergeDist)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"clean_mesh\",\"name\":" << jsonQuoted(name)
        << ",\"merge_dist\":" << jsonNum(mergeDist) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_screw_helix(int /*argc*/, py_StackRef argv) {
    std::string name;
    double turns, height;
    int64_t steps;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readFloatArg(py_arg(1), &turns)) return false;
    if (!readFloatArg(py_arg(2), &height)) return false;
    if (!readIntArg(py_arg(3), &steps)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"screw_helix\",\"name\":" << jsonQuoted(name)
        << ",\"turns\":" << jsonNum(turns)
        << ",\"height\":" << jsonNum(height)
        << ",\"steps\":" << steps << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_shear(int /*argc*/, py_StackRef argv) {
    std::string name, axis, along;
    double amount;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readFloatArg(py_arg(1), &amount)) return false;
    if (!readStringArg(py_arg(2), &axis)) return false;
    if (!readStringArg(py_arg(3), &along)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"shear\",\"name\":" << jsonQuoted(name)
        << ",\"amount\":" << jsonNum(amount)
        << ",\"axis\":" << jsonQuoted(axis)
        << ",\"along\":" << jsonQuoted(along) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_flip_normals(int /*argc*/, py_StackRef argv) {
    std::string name;
    if (!readStringArg(py_arg(0), &name)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"flip_normals\",\"name\":" << jsonQuoted(name) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_bulge(int /*argc*/, py_StackRef argv) {
    std::string name, axis;
    double strength;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readFloatArg(py_arg(1), &strength)) return false;
    if (!readStringArg(py_arg(2), &axis)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"bulge\",\"name\":" << jsonQuoted(name)
        << ",\"strength\":" << jsonNum(strength)
        << ",\"axis\":" << jsonQuoted(axis) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_paint_gradient(int /*argc*/, py_StackRef argv) {
    std::string name, bottomColor, topColor, axis;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readStringArg(py_arg(1), &bottomColor)) return false;
    if (!readStringArg(py_arg(2), &topColor)) return false;
    if (!readStringArg(py_arg(3), &axis)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"paint_gradient\",\"name\":" << jsonQuoted(name)
        << ",\"bottom_color\":" << jsonQuoted(bottomColor)
        << ",\"top_color\":" << jsonQuoted(topColor)
        << ",\"axis\":" << jsonQuoted(axis) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_uv_transform(int /*argc*/, py_StackRef argv) {
    std::string name;
    double scaleU, scaleV, offsetU, offsetV, rotateDeg;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readFloatArg(py_arg(1), &scaleU)) return false;
    if (!readFloatArg(py_arg(2), &scaleV)) return false;
    if (!readFloatArg(py_arg(3), &offsetU)) return false;
    if (!readFloatArg(py_arg(4), &offsetV)) return false;
    if (!readFloatArg(py_arg(5), &rotateDeg)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"uv_transform\",\"name\":" << jsonQuoted(name)
        << ",\"scale_u\":" << jsonNum(scaleU)
        << ",\"scale_v\":" << jsonNum(scaleV)
        << ",\"offset_u\":" << jsonNum(offsetU)
        << ",\"offset_v\":" << jsonNum(offsetV)
        << ",\"rotate_deg\":" << jsonNum(rotateDeg) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_normalize_scale(int /*argc*/, py_StackRef argv) {
    std::string name;
    double targetSize;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readFloatArg(py_arg(1), &targetSize)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"normalize_scale\",\"name\":" << jsonQuoted(name)
        << ",\"target_size\":" << jsonNum(targetSize) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

// ---------- 37 Indian Story & Architecture Generators ----------

static bool pushPosScaleColorOp(const char* opName, py_StackRef argv) {
    std::string name, color;
    double x, y, z, scale;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readFloatArg(py_arg(1), &x)) return false;
    if (!readFloatArg(py_arg(2), &y)) return false;
    if (!readFloatArg(py_arg(3), &z)) return false;
    if (!readFloatArg(py_arg(4), &scale)) return false;
    if (!readStringArg(py_arg(5), &color)) return false;
    std::ostringstream oss;
    oss << "{\"op\":" << jsonQuoted(opName)
        << ",\"name\":" << jsonQuoted(name)
        << ",\"x\":" << jsonNum(x) << ",\"y\":" << jsonNum(y) << ",\"z\":" << jsonNum(z)
        << ",\"scale\":" << jsonNum(scale)
        << ",\"color\":" << jsonQuoted(color) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), name.c_str());
    return true;
}

static bool pushScalePosColorOp(const char* opName, py_StackRef argv) {
    std::string name, color;
    double scale, x, y, z;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readFloatArg(py_arg(1), &scale)) return false;
    if (!readFloatArg(py_arg(2), &x)) return false;
    if (!readFloatArg(py_arg(3), &y)) return false;
    if (!readFloatArg(py_arg(4), &z)) return false;
    if (!readStringArg(py_arg(5), &color)) return false;
    std::ostringstream oss;
    oss << "{\"op\":" << jsonQuoted(opName)
        << ",\"name\":" << jsonQuoted(name)
        << ",\"scale\":" << jsonNum(scale)
        << ",\"x\":" << jsonNum(x) << ",\"y\":" << jsonNum(y) << ",\"z\":" << jsonNum(z)
        << ",\"color\":" << jsonQuoted(color) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), name.c_str());
    return true;
}

static bool pushKindPosScaleColorOp(const char* opName, py_StackRef argv) {
    std::string name, kind, color;
    double x, y, z, scale;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readStringArg(py_arg(1), &kind)) return false;
    if (!readFloatArg(py_arg(2), &x)) return false;
    if (!readFloatArg(py_arg(3), &y)) return false;
    if (!readFloatArg(py_arg(4), &z)) return false;
    if (!readFloatArg(py_arg(5), &scale)) return false;
    if (!readStringArg(py_arg(6), &color)) return false;
    std::ostringstream oss;
    oss << "{\"op\":" << jsonQuoted(opName)
        << ",\"name\":" << jsonQuoted(name)
        << ",\"kind\":" << jsonQuoted(kind)
        << ",\"x\":" << jsonNum(x) << ",\"y\":" << jsonNum(y) << ",\"z\":" << jsonNum(z)
        << ",\"scale\":" << jsonNum(scale)
        << ",\"color\":" << jsonQuoted(color) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), name.c_str());
    return true;
}

static bool dpy_add_stairs(int /*argc*/, py_StackRef argv) {
    std::string name, color;
    int64_t steps;
    double width, height, depth, x, y, z;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readIntArg(py_arg(1), &steps)) return false;
    if (!readFloatArg(py_arg(2), &width)) return false;
    if (!readFloatArg(py_arg(3), &height)) return false;
    if (!readFloatArg(py_arg(4), &depth)) return false;
    if (!readFloatArg(py_arg(5), &x)) return false;
    if (!readFloatArg(py_arg(6), &y)) return false;
    if (!readFloatArg(py_arg(7), &z)) return false;
    if (!readStringArg(py_arg(8), &color)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"add_stairs\",\"name\":" << jsonQuoted(name)
        << ",\"steps\":" << steps << ",\"width\":" << jsonNum(width)
        << ",\"height\":" << jsonNum(height) << ",\"depth\":" << jsonNum(depth)
        << ",\"x\":" << jsonNum(x) << ",\"y\":" << jsonNum(y) << ",\"z\":" << jsonNum(z)
        << ",\"color\":" << jsonQuoted(color) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), name.c_str());
    return true;
}

static bool dpy_add_arch(int /*argc*/, py_StackRef argv) {
    std::string name, color;
    double width, height, thickness, x, y, z;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readFloatArg(py_arg(1), &width)) return false;
    if (!readFloatArg(py_arg(2), &height)) return false;
    if (!readFloatArg(py_arg(3), &thickness)) return false;
    if (!readFloatArg(py_arg(4), &x)) return false;
    if (!readFloatArg(py_arg(5), &y)) return false;
    if (!readFloatArg(py_arg(6), &z)) return false;
    if (!readStringArg(py_arg(7), &color)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"add_arch\",\"name\":" << jsonQuoted(name)
        << ",\"width\":" << jsonNum(width) << ",\"height\":" << jsonNum(height)
        << ",\"thickness\":" << jsonNum(thickness)
        << ",\"x\":" << jsonNum(x) << ",\"y\":" << jsonNum(y) << ",\"z\":" << jsonNum(z)
        << ",\"color\":" << jsonQuoted(color) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), name.c_str());
    return true;
}

static bool dpy_add_house(int /*argc*/, py_StackRef argv) {
    std::string name, wallColor, roofColor;
    double width, depth, height, x, y, z;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readFloatArg(py_arg(1), &width)) return false;
    if (!readFloatArg(py_arg(2), &depth)) return false;
    if (!readFloatArg(py_arg(3), &height)) return false;
    if (!readFloatArg(py_arg(4), &x)) return false;
    if (!readFloatArg(py_arg(5), &y)) return false;
    if (!readFloatArg(py_arg(6), &z)) return false;
    if (!readStringArg(py_arg(7), &wallColor)) return false;
    if (!readStringArg(py_arg(8), &roofColor)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"add_house\",\"name\":" << jsonQuoted(name)
        << ",\"width\":" << jsonNum(width) << ",\"depth\":" << jsonNum(depth)
        << ",\"height\":" << jsonNum(height)
        << ",\"x\":" << jsonNum(x) << ",\"y\":" << jsonNum(y) << ",\"z\":" << jsonNum(z)
        << ",\"wall_color\":" << jsonQuoted(wallColor)
        << ",\"roof_color\":" << jsonQuoted(roofColor) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), name.c_str());
    return true;
}

static bool dpy_add_water(int /*argc*/, py_StackRef argv) {
    std::string name, color;
    double width, depth, x, y, z;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readFloatArg(py_arg(1), &width)) return false;
    if (!readFloatArg(py_arg(2), &depth)) return false;
    if (!readFloatArg(py_arg(3), &x)) return false;
    if (!readFloatArg(py_arg(4), &y)) return false;
    if (!readFloatArg(py_arg(5), &z)) return false;
    if (!readStringArg(py_arg(6), &color)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"add_water\",\"name\":" << jsonQuoted(name)
        << ",\"width\":" << jsonNum(width) << ",\"depth\":" << jsonNum(depth)
        << ",\"x\":" << jsonNum(x) << ",\"y\":" << jsonNum(y) << ",\"z\":" << jsonNum(z)
        << ",\"color\":" << jsonQuoted(color) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), name.c_str());
    return true;
}

static bool dpy_add_fence(int /*argc*/, py_StackRef argv) {
    std::string name, color;
    double length, height, x, y, z;
    int64_t posts;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readFloatArg(py_arg(1), &length)) return false;
    if (!readFloatArg(py_arg(2), &height)) return false;
    if (!readIntArg(py_arg(3), &posts)) return false;
    if (!readFloatArg(py_arg(4), &x)) return false;
    if (!readFloatArg(py_arg(5), &y)) return false;
    if (!readFloatArg(py_arg(6), &z)) return false;
    if (!readStringArg(py_arg(7), &color)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"add_fence\",\"name\":" << jsonQuoted(name)
        << ",\"length\":" << jsonNum(length) << ",\"height\":" << jsonNum(height)
        << ",\"posts\":" << posts
        << ",\"x\":" << jsonNum(x) << ",\"y\":" << jsonNum(y) << ",\"z\":" << jsonNum(z)
        << ",\"color\":" << jsonQuoted(color) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), name.c_str());
    return true;
}

static bool dpy_add_road(int /*argc*/, py_StackRef argv) {
    std::string name, color;
    double length, width, x, y, z;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readFloatArg(py_arg(1), &length)) return false;
    if (!readFloatArg(py_arg(2), &width)) return false;
    if (!readFloatArg(py_arg(3), &x)) return false;
    if (!readFloatArg(py_arg(4), &y)) return false;
    if (!readFloatArg(py_arg(5), &z)) return false;
    if (!readStringArg(py_arg(6), &color)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"add_road\",\"name\":" << jsonQuoted(name)
        << ",\"length\":" << jsonNum(length) << ",\"width\":" << jsonNum(width)
        << ",\"x\":" << jsonNum(x) << ",\"y\":" << jsonNum(y) << ",\"z\":" << jsonNum(z)
        << ",\"color\":" << jsonQuoted(color) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), name.c_str());
    return true;
}

static bool dpy_add_gear(int /*argc*/, py_StackRef argv) {
    std::string name, color;
    int64_t teeth;
    double radius, thickness, x, y, z;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readIntArg(py_arg(1), &teeth)) return false;
    if (!readFloatArg(py_arg(2), &radius)) return false;
    if (!readFloatArg(py_arg(3), &thickness)) return false;
    if (!readFloatArg(py_arg(4), &x)) return false;
    if (!readFloatArg(py_arg(5), &y)) return false;
    if (!readFloatArg(py_arg(6), &z)) return false;
    if (!readStringArg(py_arg(7), &color)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"add_gear\",\"name\":" << jsonQuoted(name)
        << ",\"teeth\":" << teeth << ",\"radius\":" << jsonNum(radius)
        << ",\"thickness\":" << jsonNum(thickness)
        << ",\"x\":" << jsonNum(x) << ",\"y\":" << jsonNum(y) << ",\"z\":" << jsonNum(z)
        << ",\"color\":" << jsonQuoted(color) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), name.c_str());
    return true;
}

static bool dpy_add_temple_tower(int /*argc*/, py_StackRef argv) {
    std::string name, color;
    double height, width, x, y, z;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readFloatArg(py_arg(1), &height)) return false;
    if (!readFloatArg(py_arg(2), &width)) return false;
    if (!readFloatArg(py_arg(3), &x)) return false;
    if (!readFloatArg(py_arg(4), &y)) return false;
    if (!readFloatArg(py_arg(5), &z)) return false;
    if (!readStringArg(py_arg(6), &color)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"add_temple_tower\",\"name\":" << jsonQuoted(name)
        << ",\"height\":" << jsonNum(height) << ",\"width\":" << jsonNum(width)
        << ",\"x\":" << jsonNum(x) << ",\"y\":" << jsonNum(y) << ",\"z\":" << jsonNum(z)
        << ",\"color\":" << jsonQuoted(color) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), name.c_str());
    return true;
}

static bool dpy_add_well(int /*argc*/, py_StackRef argv) {
    std::string name, color;
    double radius, height, x, y, z;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readFloatArg(py_arg(1), &radius)) return false;
    if (!readFloatArg(py_arg(2), &height)) return false;
    if (!readFloatArg(py_arg(3), &x)) return false;
    if (!readFloatArg(py_arg(4), &y)) return false;
    if (!readFloatArg(py_arg(5), &z)) return false;
    if (!readStringArg(py_arg(6), &color)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"add_well\",\"name\":" << jsonQuoted(name)
        << ",\"radius\":" << jsonNum(radius) << ",\"height\":" << jsonNum(height)
        << ",\"x\":" << jsonNum(x) << ",\"y\":" << jsonNum(y) << ",\"z\":" << jsonNum(z)
        << ",\"color\":" << jsonQuoted(color) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), name.c_str());
    return true;
}

static bool dpy_add_campfire(int /*argc*/, py_StackRef argv) {
    std::string name;
    double radius, x, y, z;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readFloatArg(py_arg(1), &radius)) return false;
    if (!readFloatArg(py_arg(2), &x)) return false;
    if (!readFloatArg(py_arg(3), &y)) return false;
    if (!readFloatArg(py_arg(4), &z)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"add_campfire\",\"name\":" << jsonQuoted(name)
        << ",\"radius\":" << jsonNum(radius)
        << ",\"x\":" << jsonNum(x) << ",\"y\":" << jsonNum(y) << ",\"z\":" << jsonNum(z) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), name.c_str());
    return true;
}

static bool dpy_add_boat(int /*argc*/, py_StackRef argv) {
    std::string name, color;
    double length, width, x, y, z;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readFloatArg(py_arg(1), &length)) return false;
    if (!readFloatArg(py_arg(2), &width)) return false;
    if (!readFloatArg(py_arg(3), &x)) return false;
    if (!readFloatArg(py_arg(4), &y)) return false;
    if (!readFloatArg(py_arg(5), &z)) return false;
    if (!readStringArg(py_arg(6), &color)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"add_boat\",\"name\":" << jsonQuoted(name)
        << ",\"length\":" << jsonNum(length) << ",\"width\":" << jsonNum(width)
        << ",\"x\":" << jsonNum(x) << ",\"y\":" << jsonNum(y) << ",\"z\":" << jsonNum(z)
        << ",\"color\":" << jsonQuoted(color) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), name.c_str());
    return true;
}

static bool dpy_add_grass_patch(int /*argc*/, py_StackRef argv) {
    std::string name, color;
    double radius, x, y, z;
    int64_t blades;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readFloatArg(py_arg(1), &radius)) return false;
    if (!readIntArg(py_arg(2), &blades)) return false;
    if (!readFloatArg(py_arg(3), &x)) return false;
    if (!readFloatArg(py_arg(4), &y)) return false;
    if (!readFloatArg(py_arg(5), &z)) return false;
    if (!readStringArg(py_arg(6), &color)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"add_grass_patch\",\"name\":" << jsonQuoted(name)
        << ",\"radius\":" << jsonNum(radius) << ",\"blades\":" << blades
        << ",\"x\":" << jsonNum(x) << ",\"y\":" << jsonNum(y) << ",\"z\":" << jsonNum(z)
        << ",\"color\":" << jsonQuoted(color) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), name.c_str());
    return true;
}

static bool dpy_add_lamp_post(int /*argc*/, py_StackRef argv) {
    std::string name, color;
    double height, x, y, z;
    bool addLight = true;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readFloatArg(py_arg(1), &height)) return false;
    if (!readFloatArg(py_arg(2), &x)) return false;
    if (!readFloatArg(py_arg(3), &y)) return false;
    if (!readFloatArg(py_arg(4), &z)) return false;
    if (!readBoolArg(py_arg(5), &addLight)) return false;
    if (!readStringArg(py_arg(6), &color)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"add_lamp_post\",\"name\":" << jsonQuoted(name)
        << ",\"height\":" << jsonNum(height)
        << ",\"x\":" << jsonNum(x) << ",\"y\":" << jsonNum(y) << ",\"z\":" << jsonNum(z)
        << ",\"add_light\":" << (addLight ? "true" : "false")
        << ",\"color\":" << jsonQuoted(color) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), name.c_str());
    return true;
}

static bool dpy_add_charpai(int /*argc*/, py_StackRef argv) {
    std::string name, color;
    double length, width, x, y, z;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readFloatArg(py_arg(1), &length)) return false;
    if (!readFloatArg(py_arg(2), &width)) return false;
    if (!readFloatArg(py_arg(3), &x)) return false;
    if (!readFloatArg(py_arg(4), &y)) return false;
    if (!readFloatArg(py_arg(5), &z)) return false;
    if (!readStringArg(py_arg(6), &color)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"add_charpai\",\"name\":" << jsonQuoted(name)
        << ",\"length\":" << jsonNum(length) << ",\"width\":" << jsonNum(width)
        << ",\"x\":" << jsonNum(x) << ",\"y\":" << jsonNum(y) << ",\"z\":" << jsonNum(z)
        << ",\"color\":" << jsonQuoted(color) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), name.c_str());
    return true;
}

static bool dpy_add_signboard(int /*argc*/, py_StackRef argv) {
    std::string name, color;
    double width, height, x, y, z;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readFloatArg(py_arg(1), &width)) return false;
    if (!readFloatArg(py_arg(2), &height)) return false;
    if (!readFloatArg(py_arg(3), &x)) return false;
    if (!readFloatArg(py_arg(4), &y)) return false;
    if (!readFloatArg(py_arg(5), &z)) return false;
    if (!readStringArg(py_arg(6), &color)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"add_signboard\",\"name\":" << jsonQuoted(name)
        << ",\"width\":" << jsonNum(width) << ",\"height\":" << jsonNum(height)
        << ",\"x\":" << jsonNum(x) << ",\"y\":" << jsonNum(y) << ",\"z\":" << jsonNum(z)
        << ",\"color\":" << jsonQuoted(color) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), name.c_str());
    return true;
}

static bool dpy_add_handpump(int /*argc*/, py_StackRef argv) {
    std::string name, color;
    double height, x, y, z;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readFloatArg(py_arg(1), &height)) return false;
    if (!readFloatArg(py_arg(2), &x)) return false;
    if (!readFloatArg(py_arg(3), &y)) return false;
    if (!readFloatArg(py_arg(4), &z)) return false;
    if (!readStringArg(py_arg(5), &color)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"add_handpump\",\"name\":" << jsonQuoted(name)
        << ",\"height\":" << jsonNum(height)
        << ",\"x\":" << jsonNum(x) << ",\"y\":" << jsonNum(y) << ",\"z\":" << jsonNum(z)
        << ",\"color\":" << jsonQuoted(color) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), name.c_str());
    return true;
}

static bool dpy_add_haystack(int /*argc*/, py_StackRef argv) {
    std::string name, color;
    double radius, height, x, y, z;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readFloatArg(py_arg(1), &radius)) return false;
    if (!readFloatArg(py_arg(2), &height)) return false;
    if (!readFloatArg(py_arg(3), &x)) return false;
    if (!readFloatArg(py_arg(4), &y)) return false;
    if (!readFloatArg(py_arg(5), &z)) return false;
    if (!readStringArg(py_arg(6), &color)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"add_haystack\",\"name\":" << jsonQuoted(name)
        << ",\"radius\":" << jsonNum(radius) << ",\"height\":" << jsonNum(height)
        << ",\"x\":" << jsonNum(x) << ",\"y\":" << jsonNum(y) << ",\"z\":" << jsonNum(z)
        << ",\"color\":" << jsonQuoted(color) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), name.c_str());
    return true;
}

static bool dpy_add_tea_stall(int /*argc*/, py_StackRef argv) {
    std::string name, color;
    double width, depth, height, x, y, z;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readFloatArg(py_arg(1), &width)) return false;
    if (!readFloatArg(py_arg(2), &depth)) return false;
    if (!readFloatArg(py_arg(3), &height)) return false;
    if (!readFloatArg(py_arg(4), &x)) return false;
    if (!readFloatArg(py_arg(5), &y)) return false;
    if (!readFloatArg(py_arg(6), &z)) return false;
    if (!readStringArg(py_arg(7), &color)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"add_tea_stall\",\"name\":" << jsonQuoted(name)
        << ",\"width\":" << jsonNum(width) << ",\"depth\":" << jsonNum(depth)
        << ",\"height\":" << jsonNum(height)
        << ",\"x\":" << jsonNum(x) << ",\"y\":" << jsonNum(y) << ",\"z\":" << jsonNum(z)
        << ",\"color\":" << jsonQuoted(color) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), name.c_str());
    return true;
}

static bool dpy_add_temple_bell(int /*argc*/, py_StackRef argv) { return pushScalePosColorOp("add_temple_bell", argv); }
static bool dpy_add_chulha(int /*argc*/, py_StackRef argv) { return pushScalePosColorOp("add_chulha", argv); }

static bool dpy_add_school_desk(int /*argc*/, py_StackRef argv) {
    std::string name, color;
    double width, x, y, z;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readFloatArg(py_arg(1), &width)) return false;
    if (!readFloatArg(py_arg(2), &x)) return false;
    if (!readFloatArg(py_arg(3), &y)) return false;
    if (!readFloatArg(py_arg(4), &z)) return false;
    if (!readStringArg(py_arg(5), &color)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"add_school_desk\",\"name\":" << jsonQuoted(name)
        << ",\"width\":" << jsonNum(width)
        << ",\"x\":" << jsonNum(x) << ",\"y\":" << jsonNum(y) << ",\"z\":" << jsonNum(z)
        << ",\"color\":" << jsonQuoted(color) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), name.c_str());
    return true;
}

static bool dpy_add_bullock_cart(int /*argc*/, py_StackRef argv) { return pushPosScaleColorOp("add_bullock_cart", argv); }
static bool dpy_add_auto_rickshaw(int /*argc*/, py_StackRef argv) { return pushPosScaleColorOp("add_auto_rickshaw", argv); }
static bool dpy_add_tractor(int /*argc*/, py_StackRef argv) { return pushPosScaleColorOp("add_tractor", argv); }
static bool dpy_add_bicycle(int /*argc*/, py_StackRef argv) { return pushPosScaleColorOp("add_bicycle", argv); }
static bool dpy_add_jeep(int /*argc*/, py_StackRef argv) { return pushPosScaleColorOp("add_jeep", argv); }
static bool dpy_add_cow(int /*argc*/, py_StackRef argv) { return pushPosScaleColorOp("add_cow", argv); }
static bool dpy_add_dog(int /*argc*/, py_StackRef argv) { return pushPosScaleColorOp("add_dog", argv); }
static bool dpy_add_bird(int /*argc*/, py_StackRef argv) { return pushPosScaleColorOp("add_bird", argv); }
static bool dpy_add_elephant(int /*argc*/, py_StackRef argv) { return pushPosScaleColorOp("add_elephant", argv); }
static bool dpy_add_weapon(int /*argc*/, py_StackRef argv) { return pushKindPosScaleColorOp("add_weapon", argv); }
static bool dpy_add_throne(int /*argc*/, py_StackRef argv) { return pushPosScaleColorOp("add_throne", argv); }
static bool dpy_add_emotion_icon(int /*argc*/, py_StackRef argv) { return pushKindPosScaleColorOp("add_emotion_icon", argv); }

static bool dpy_add_magic_aura(int /*argc*/, py_StackRef argv) {
    std::string name, color;
    double radius, x, y, z;
    bool rotate = true;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readFloatArg(py_arg(1), &radius)) return false;
    if (!readFloatArg(py_arg(2), &x)) return false;
    if (!readFloatArg(py_arg(3), &y)) return false;
    if (!readFloatArg(py_arg(4), &z)) return false;
    if (!readStringArg(py_arg(5), &color)) return false;
    if (!readBoolArg(py_arg(6), &rotate)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"add_magic_aura\",\"name\":" << jsonQuoted(name)
        << ",\"radius\":" << jsonNum(radius)
        << ",\"x\":" << jsonNum(x) << ",\"y\":" << jsonNum(y) << ",\"z\":" << jsonNum(z)
        << ",\"color\":" << jsonQuoted(color)
        << ",\"rotate\":" << (rotate ? "true" : "false") << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), name.c_str());
    return true;
}

static bool dpy_add_lightning(int /*argc*/, py_StackRef argv) {
    std::string name, color;
    double height, x, y, z;
    int64_t seed;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readFloatArg(py_arg(1), &height)) return false;
    if (!readFloatArg(py_arg(2), &x)) return false;
    if (!readFloatArg(py_arg(3), &y)) return false;
    if (!readFloatArg(py_arg(4), &z)) return false;
    if (!readIntArg(py_arg(5), &seed)) return false;
    if (!readStringArg(py_arg(6), &color)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"add_lightning\",\"name\":" << jsonQuoted(name)
        << ",\"height\":" << jsonNum(height)
        << ",\"x\":" << jsonNum(x) << ",\"y\":" << jsonNum(y) << ",\"z\":" << jsonNum(z)
        << ",\"seed\":" << seed
        << ",\"color\":" << jsonQuoted(color) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), name.c_str());
    return true;
}

static bool dpy_add_dust_puff(int /*argc*/, py_StackRef argv) {
    std::string name, color;
    double radius, x, y, z;
    int64_t seed;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readFloatArg(py_arg(1), &radius)) return false;
    if (!readFloatArg(py_arg(2), &x)) return false;
    if (!readFloatArg(py_arg(3), &y)) return false;
    if (!readFloatArg(py_arg(4), &z)) return false;
    if (!readIntArg(py_arg(5), &seed)) return false;
    if (!readStringArg(py_arg(6), &color)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"add_dust_puff\",\"name\":" << jsonQuoted(name)
        << ",\"radius\":" << jsonNum(radius)
        << ",\"x\":" << jsonNum(x) << ",\"y\":" << jsonNum(y) << ",\"z\":" << jsonNum(z)
        << ",\"seed\":" << seed
        << ",\"color\":" << jsonQuoted(color) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), name.c_str());
    return true;
}

static bool dpy_add_waterfall(int /*argc*/, py_StackRef argv) {
    std::string name, color;
    double width, height, x, y, z;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readFloatArg(py_arg(1), &width)) return false;
    if (!readFloatArg(py_arg(2), &height)) return false;
    if (!readFloatArg(py_arg(3), &x)) return false;
    if (!readFloatArg(py_arg(4), &y)) return false;
    if (!readFloatArg(py_arg(5), &z)) return false;
    if (!readStringArg(py_arg(6), &color)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"add_waterfall\",\"name\":" << jsonQuoted(name)
        << ",\"width\":" << jsonNum(width) << ",\"height\":" << jsonNum(height)
        << ",\"x\":" << jsonNum(x) << ",\"y\":" << jsonNum(y) << ",\"z\":" << jsonNum(z)
        << ",\"color\":" << jsonQuoted(color) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), name.c_str());
    return true;
}

// ---------- Phase 1: Universal Studio, Layers, PBR, World Atmosphere & Export Pro (15 ops) ----------

static bool dpy_begin_layer(int /*argc*/, py_StackRef argv) {
    std::string name;
    if (!readStringArg(py_arg(0), &name)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"begin_layer\",\"name\":" << jsonQuoted(name) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), name.c_str());
    return true;
}

static bool dpy_set_layer_visible(int /*argc*/, py_StackRef argv) {
    std::string name;
    bool visible = true;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readBoolArg(py_arg(1), &visible)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"set_layer_visible\",\"name\":" << jsonQuoted(name)
        << ",\"visible\":" << (visible ? "true" : "false") << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_clear_layer(int /*argc*/, py_StackRef argv) {
    std::string name;
    if (!readStringArg(py_arg(0), &name)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"clear_layer\",\"name\":" << jsonQuoted(name) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_duplicate_linked(int /*argc*/, py_StackRef argv) {
    std::string sourceName, newName;
    double x, y, z;
    if (!readStringArg(py_arg(0), &sourceName)) return false;
    if (!readStringArg(py_arg(1), &newName)) return false;
    if (!readFloatArg(py_arg(2), &x)) return false;
    if (!readFloatArg(py_arg(3), &y)) return false;
    if (!readFloatArg(py_arg(4), &z)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"duplicate_linked\",\"source_name\":" << jsonQuoted(sourceName)
        << ",\"new_name\":" << jsonQuoted(newName)
        << ",\"x\":" << jsonNum(x) << ",\"y\":" << jsonNum(y) << ",\"z\":" << jsonNum(z) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), newName.empty() ? sourceName.c_str() : newName.c_str());
    return true;
}

static bool dpy_set_cast_shadow(int /*argc*/, py_StackRef argv) {
    std::string name;
    bool enabled = true;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readBoolArg(py_arg(1), &enabled)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"set_cast_shadow\",\"name\":" << jsonQuoted(name)
        << ",\"enabled\":" << (enabled ? "true" : "false") << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_set_emission(int /*argc*/, py_StackRef argv) {
    std::string name, colorHex;
    double strength;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readFloatArg(py_arg(1), &strength)) return false;
    if (!readStringArg(py_arg(2), &colorHex)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"set_emission\",\"name\":" << jsonQuoted(name)
        << ",\"strength\":" << jsonNum(strength)
        << ",\"color_hex\":" << jsonQuoted(colorHex) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_set_wetness(int /*argc*/, py_StackRef argv) {
    std::string name;
    double wetness;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readFloatArg(py_arg(1), &wetness)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"set_wetness\",\"name\":" << jsonQuoted(name)
        << ",\"wetness\":" << jsonNum(wetness) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_set_pivot(int /*argc*/, py_StackRef argv) {
    std::string name, mode;
    double x, y, z;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readStringArg(py_arg(1), &mode)) return false;
    if (!readFloatArg(py_arg(2), &x)) return false;
    if (!readFloatArg(py_arg(3), &y)) return false;
    if (!readFloatArg(py_arg(4), &z)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"set_pivot\",\"name\":" << jsonQuoted(name)
        << ",\"mode\":" << jsonQuoted(mode)
        << ",\"x\":" << jsonNum(x) << ",\"y\":" << jsonNum(y) << ",\"z\":" << jsonNum(z) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_set_sun_angles(int /*argc*/, py_StackRef argv) {
    double azimuthDeg, elevationDeg;
    if (!readFloatArg(py_arg(0), &azimuthDeg)) return false;
    if (!readFloatArg(py_arg(1), &elevationDeg)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"set_sun_angles\",\"azimuth_deg\":" << jsonNum(azimuthDeg)
        << ",\"elevation_deg\":" << jsonNum(elevationDeg) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_set_sky_panorama(int /*argc*/, py_StackRef argv) {
    std::string imagePath;
    double rotationDeg, exposure;
    if (!readStringArg(py_arg(0), &imagePath)) return false;
    if (!readFloatArg(py_arg(1), &rotationDeg)) return false;
    if (!readFloatArg(py_arg(2), &exposure)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"set_sky_panorama\",\"image_path\":" << jsonQuoted(imagePath)
        << ",\"rotation_deg\":" << jsonNum(rotationDeg)
        << ",\"exposure\":" << jsonNum(exposure) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_add_backdrop_plane(int /*argc*/, py_StackRef argv) {
    std::string name, imagePath;
    double width, height, emission;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readStringArg(py_arg(1), &imagePath)) return false;
    if (!readFloatArg(py_arg(2), &width)) return false;
    if (!readFloatArg(py_arg(3), &height)) return false;
    if (!readFloatArg(py_arg(4), &emission)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"add_backdrop_plane\",\"name\":" << jsonQuoted(name)
        << ",\"image_path\":" << jsonQuoted(imagePath)
        << ",\"width\":" << jsonNum(width)
        << ",\"height\":" << jsonNum(height)
        << ",\"emission\":" << jsonNum(emission) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), name.c_str());
    return true;
}

static bool dpy_set_height_fog(int /*argc*/, py_StackRef argv) {
    double density, height;
    std::string colorHex;
    if (!readFloatArg(py_arg(0), &density)) return false;
    if (!readFloatArg(py_arg(1), &height)) return false;
    if (!readStringArg(py_arg(2), &colorHex)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"set_height_fog\",\"density\":" << jsonNum(density)
        << ",\"height\":" << jsonNum(height)
        << ",\"color_hex\":" << jsonQuoted(colorHex) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_set_bloom(int /*argc*/, py_StackRef argv) {
    double intensity;
    if (!readFloatArg(py_arg(0), &intensity)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"set_bloom\",\"intensity\":" << jsonNum(intensity) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_set_light_mask(int /*argc*/, py_StackRef argv) {
    std::string lightName, maskMode;
    if (!readStringArg(py_arg(0), &lightName)) return false;
    if (!readStringArg(py_arg(1), &maskMode)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"set_light_mask\",\"light_name\":" << jsonQuoted(lightName)
        << ",\"mask_mode\":" << jsonQuoted(maskMode) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_set_aspect_ratio(int /*argc*/, py_StackRef argv) {
    std::string preset;
    if (!readStringArg(py_arg(0), &preset)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"set_aspect_ratio\",\"preset\":" << jsonQuoted(preset) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

// ---------- Phase 2: Parametric Landscapes, 3D Clouds, God Rays, Ambient Particles & Pro Motion (9 ops) ----------

static bool dpy_add_landscape(int /*argc*/, py_StackRef argv) {
    std::string name, preset, noise;
    double size, height, seaLevel, erosion;
    int64_t seed;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readStringArg(py_arg(1), &preset)) return false;
    if (!readStringArg(py_arg(2), &noise)) return false;
    if (!readFloatArg(py_arg(3), &size)) return false;
    if (!readFloatArg(py_arg(4), &height)) return false;
    if (!readIntArg(py_arg(5), &seed)) return false;
    if (!readFloatArg(py_arg(6), &seaLevel)) return false;
    if (!readFloatArg(py_arg(7), &erosion)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"add_landscape\",\"name\":" << jsonQuoted(name)
        << ",\"preset\":" << jsonQuoted(preset)
        << ",\"noise\":" << jsonQuoted(noise)
        << ",\"size\":" << jsonNum(size)
        << ",\"height\":" << jsonNum(height)
        << ",\"seed\":" << seed
        << ",\"sea_level\":" << jsonNum(seaLevel)
        << ",\"erosion\":" << jsonNum(erosion) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), name.c_str());
    return true;
}

static bool dpy_paint_terrain_biomes(int /*argc*/, py_StackRef argv) {
    std::string name;
    double snowLine, cliffSlope, seaLevel;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readFloatArg(py_arg(1), &snowLine)) return false;
    if (!readFloatArg(py_arg(2), &cliffSlope)) return false;
    if (!readFloatArg(py_arg(3), &seaLevel)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"paint_terrain_biomes\",\"name\":" << jsonQuoted(name)
        << ",\"snow_line\":" << jsonNum(snowLine)
        << ",\"cliff_slope\":" << jsonNum(cliffSlope)
        << ",\"sea_level\":" << jsonNum(seaLevel) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_add_cloud_cluster(int /*argc*/, py_StackRef argv) {
    std::string name;
    int64_t puffs, seed;
    double scale, roughness, storminess;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readIntArg(py_arg(1), &puffs)) return false;
    if (!readFloatArg(py_arg(2), &scale)) return false;
    if (!readFloatArg(py_arg(3), &roughness)) return false;
    if (!readFloatArg(py_arg(4), &storminess)) return false;
    if (!readIntArg(py_arg(5), &seed)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"add_cloud_cluster\",\"name\":" << jsonQuoted(name)
        << ",\"puffs\":" << puffs
        << ",\"scale\":" << jsonNum(scale)
        << ",\"roughness\":" << jsonNum(roughness)
        << ",\"storminess\":" << jsonNum(storminess)
        << ",\"seed\":" << seed << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), name.c_str());
    return true;
}

static bool dpy_add_light_beam(int /*argc*/, py_StackRef argv) {
    std::string name, colorHex;
    double length, radius, intensity, softness;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readFloatArg(py_arg(1), &length)) return false;
    if (!readFloatArg(py_arg(2), &radius)) return false;
    if (!readStringArg(py_arg(3), &colorHex)) return false;
    if (!readFloatArg(py_arg(4), &intensity)) return false;
    if (!readFloatArg(py_arg(5), &softness)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"add_light_beam\",\"name\":" << jsonQuoted(name)
        << ",\"length\":" << jsonNum(length)
        << ",\"radius\":" << jsonNum(radius)
        << ",\"color_hex\":" << jsonQuoted(colorHex)
        << ",\"intensity\":" << jsonNum(intensity)
        << ",\"softness\":" << jsonNum(softness) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), name.c_str());
    return true;
}

static bool dpy_add_particles(int /*argc*/, py_StackRef argv) {
    std::string name, preset;
    int64_t count, seed;
    double area, speed;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readStringArg(py_arg(1), &preset)) return false;
    if (!readIntArg(py_arg(2), &count)) return false;
    if (!readFloatArg(py_arg(3), &area)) return false;
    if (!readFloatArg(py_arg(4), &speed)) return false;
    if (!readIntArg(py_arg(5), &seed)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"add_particles\",\"name\":" << jsonQuoted(name)
        << ",\"preset\":" << jsonQuoted(preset)
        << ",\"count\":" << count
        << ",\"area\":" << jsonNum(area)
        << ",\"speed\":" << jsonNum(speed)
        << ",\"seed\":" << seed << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), name.c_str());
    return true;
}

static bool dpy_set_keyframe_easing(int /*argc*/, py_StackRef argv) {
    std::string name, easing;
    int64_t frame;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readIntArg(py_arg(1), &frame)) return false;
    if (!readStringArg(py_arg(2), &easing)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"set_keyframe_easing\",\"name\":" << jsonQuoted(name)
        << ",\"frame\":" << frame
        << ",\"easing\":" << jsonQuoted(easing) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_animate_sway(int /*argc*/, py_StackRef argv) {
    std::string name, axis;
    double amplitudeDeg, speed, phase;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readStringArg(py_arg(1), &axis)) return false;
    if (!readFloatArg(py_arg(2), &amplitudeDeg)) return false;
    if (!readFloatArg(py_arg(3), &speed)) return false;
    if (!readFloatArg(py_arg(4), &phase)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"animate_sway\",\"name\":" << jsonQuoted(name)
        << ",\"axis\":" << jsonQuoted(axis)
        << ",\"amplitude_deg\":" << jsonNum(amplitudeDeg)
        << ",\"speed\":" << jsonNum(speed)
        << ",\"phase\":" << jsonNum(phase) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_animate_spin(int /*argc*/, py_StackRef argv) {
    std::string name, axis;
    double degPerSec;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readStringArg(py_arg(1), &axis)) return false;
    if (!readFloatArg(py_arg(2), &degPerSec)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"animate_spin\",\"name\":" << jsonQuoted(name)
        << ",\"axis\":" << jsonQuoted(axis)
        << ",\"deg_per_sec\":" << jsonNum(degPerSec) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_animate_flicker(int /*argc*/, py_StackRef argv) {
    std::string lightName;
    double minIntensity, maxIntensity, speed;
    int64_t seed;
    if (!readStringArg(py_arg(0), &lightName)) return false;
    if (!readFloatArg(py_arg(1), &minIntensity)) return false;
    if (!readFloatArg(py_arg(2), &maxIntensity)) return false;
    if (!readFloatArg(py_arg(3), &speed)) return false;
    if (!readIntArg(py_arg(4), &seed)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"animate_flicker\",\"light_name\":" << jsonQuoted(lightName)
        << ",\"min_intensity\":" << jsonNum(minIntensity)
        << ",\"max_intensity\":" << jsonNum(maxIntensity)
        << ",\"speed\":" << jsonNum(speed)
        << ",\"seed\":" << seed << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

// ---------- Phase 3: Heightmap Terrain, Valley Carve, PCG Scatter, Weather, Cull Distance & Terrain-Follow (6 new ops) ----------

static bool dpy_import_heightmap_terrain(int /*argc*/, py_StackRef argv) {
    std::string name, imagePath;
    double size, height;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readStringArg(py_arg(1), &imagePath)) return false;
    if (!readFloatArg(py_arg(2), &size)) return false;
    if (!readFloatArg(py_arg(3), &height)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"import_heightmap_terrain\",\"name\":" << jsonQuoted(name)
        << ",\"image_path\":" << jsonQuoted(imagePath)
        << ",\"size\":" << jsonNum(size)
        << ",\"height\":" << jsonNum(height) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), name.c_str());
    return true;
}

static bool dpy_carve_terrain_path(int /*argc*/, py_StackRef argv) {
    std::string terrainName;
    double width, depth, valleySmooth;
    int64_t seed;
    if (!readStringArg(py_arg(0), &terrainName)) return false;
    if (!readFloatArg(py_arg(1), &width)) return false;
    if (!readFloatArg(py_arg(2), &depth)) return false;
    if (!readFloatArg(py_arg(3), &valleySmooth)) return false;
    if (!readIntArg(py_arg(4), &seed)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"carve_terrain_path\",\"terrain_name\":" << jsonQuoted(terrainName)
        << ",\"width\":" << jsonNum(width)
        << ",\"depth\":" << jsonNum(depth)
        << ",\"valley_smooth\":" << jsonNum(valleySmooth)
        << ",\"seed\":" << seed << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_scatter_on_terrain(int /*argc*/, py_StackRef argv) {
    std::string terrainName, sourceName;
    int64_t count, seed;
    double minHeight, maxHeight, maxSlopeDeg, minScale, maxScale;
    if (!readStringArg(py_arg(0), &terrainName)) return false;
    if (!readStringArg(py_arg(1), &sourceName)) return false;
    if (!readIntArg(py_arg(2), &count)) return false;
    if (!readFloatArg(py_arg(3), &minHeight)) return false;
    if (!readFloatArg(py_arg(4), &maxHeight)) return false;
    if (!readFloatArg(py_arg(5), &maxSlopeDeg)) return false;
    if (!readFloatArg(py_arg(6), &minScale)) return false;
    if (!readFloatArg(py_arg(7), &maxScale)) return false;
    if (!readIntArg(py_arg(8), &seed)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"scatter_on_terrain\",\"terrain_name\":" << jsonQuoted(terrainName)
        << ",\"source_name\":" << jsonQuoted(sourceName)
        << ",\"count\":" << count
        << ",\"min_height\":" << jsonNum(minHeight)
        << ",\"max_height\":" << jsonNum(maxHeight)
        << ",\"max_slope_deg\":" << jsonNum(maxSlopeDeg)
        << ",\"min_scale\":" << jsonNum(minScale)
        << ",\"max_scale\":" << jsonNum(maxScale)
        << ",\"seed\":" << seed << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_set_weather_preset(int /*argc*/, py_StackRef argv) {
    std::string preset;
    double intensity;
    if (!readStringArg(py_arg(0), &preset)) return false;
    if (!readFloatArg(py_arg(1), &intensity)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"set_weather_preset\",\"preset\":" << jsonQuoted(preset)
        << ",\"intensity\":" << jsonNum(intensity) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_set_cull_distance(int /*argc*/, py_StackRef argv) {
    std::string layerName;
    double maxDistance;
    if (!readStringArg(py_arg(0), &layerName)) return false;
    if (!readFloatArg(py_arg(1), &maxDistance)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"set_cull_distance\",\"layer_name\":" << jsonQuoted(layerName)
        << ",\"max_distance\":" << jsonNum(maxDistance) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_animate_terrain_follow(int /*argc*/, py_StackRef argv) {
    std::string objectName, terrainName;
    double startX, startZ, endX, endZ;
    int64_t startFrame, endFrame;
    bool alignSlope = true;
    if (!readStringArg(py_arg(0), &objectName)) return false;
    if (!readStringArg(py_arg(1), &terrainName)) return false;
    if (!readFloatArg(py_arg(2), &startX)) return false;
    if (!readFloatArg(py_arg(3), &startZ)) return false;
    if (!readFloatArg(py_arg(4), &endX)) return false;
    if (!readFloatArg(py_arg(5), &endZ)) return false;
    if (!readIntArg(py_arg(6), &startFrame)) return false;
    if (!readIntArg(py_arg(7), &endFrame)) return false;
    if (!readBoolArg(py_arg(8), &alignSlope)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"animate_terrain_follow\",\"object_name\":" << jsonQuoted(objectName)
        << ",\"terrain_name\":" << jsonQuoted(terrainName)
        << ",\"start_x\":" << jsonNum(startX)
        << ",\"start_z\":" << jsonNum(startZ)
        << ",\"end_x\":" << jsonNum(endX)
        << ",\"end_z\":" << jsonNum(endZ)
        << ",\"start_frame\":" << startFrame
        << ",\"end_frame\":" << endFrame
        << ",\"align_slope\":" << (alignSlope ? "true" : "false") << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_auto_rig_mesh(int /*argc*/, py_StackRef argv) {
    std::string meshName, tmpl;
    if (!readStringArg(py_arg(0), &meshName)) return false;
    if (!readStringArg(py_arg(1), &tmpl)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"auto_rig_mesh\",\"mesh_name\":" << jsonQuoted(meshName)
        << ",\"template\":" << jsonQuoted(tmpl) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_list_bones(int /*argc*/, py_StackRef argv) {
    std::string nodeName;
    if (!readStringArg(py_arg(0), &nodeName)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"list_bones\",\"node_name\":" << jsonQuoted(nodeName) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_reset_pose(int /*argc*/, py_StackRef argv) {
    std::string nodeName;
    int64_t frame = 0;
    if (!readStringArg(py_arg(0), &nodeName)) return false;
    if (!readIntArg(py_arg(1), &frame)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"reset_pose\",\"node_name\":" << jsonQuoted(nodeName)
        << ",\"frame\":" << frame << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_attach_to_bone(int /*argc*/, py_StackRef argv) {
    std::string propName, charName, boneName;
    double ox = 0.0, oy = 0.0, oz = 0.0;
    if (!readStringArg(py_arg(0), &propName)) return false;
    if (!readStringArg(py_arg(1), &charName)) return false;
    if (!readStringArg(py_arg(2), &boneName)) return false;
    if (!readFloatArg(py_arg(3), &ox)) return false;
    if (!readFloatArg(py_arg(4), &oy)) return false;
    if (!readFloatArg(py_arg(5), &oz)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"attach_to_bone\",\"prop_name\":" << jsonQuoted(propName)
        << ",\"char_name\":" << jsonQuoted(charName)
        << ",\"bone_name\":" << jsonQuoted(boneName)
        << ",\"ox\":" << jsonNum(ox)
        << ",\"oy\":" << jsonNum(oy)
        << ",\"oz\":" << jsonNum(oz) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_animate_bone_wave(int /*argc*/, py_StackRef argv) {
    std::string nodeName, bonePrefix, axis;
    double amplitudeDeg = 18.0, speed = 1.5, phaseLag = 0.6;
    int64_t startFrame = 0, endFrame = 90;
    if (!readStringArg(py_arg(0), &nodeName)) return false;
    if (!readStringArg(py_arg(1), &bonePrefix)) return false;
    if (!readStringArg(py_arg(2), &axis)) return false;
    if (!readFloatArg(py_arg(3), &amplitudeDeg)) return false;
    if (!readFloatArg(py_arg(4), &speed)) return false;
    if (!readFloatArg(py_arg(5), &phaseLag)) return false;
    if (!readIntArg(py_arg(6), &startFrame)) return false;
    if (!readIntArg(py_arg(7), &endFrame)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"animate_bone_wave\",\"node_name\":" << jsonQuoted(nodeName)
        << ",\"bone_prefix\":" << jsonQuoted(bonePrefix)
        << ",\"axis\":" << jsonQuoted(axis)
        << ",\"amplitude_deg\":" << jsonNum(amplitudeDeg)
        << ",\"speed\":" << jsonNum(speed)
        << ",\"phase_lag\":" << jsonNum(phaseLag)
        << ",\"start_frame\":" << startFrame
        << ",\"end_frame\":" << endFrame << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_animate_wing_flap(int /*argc*/, py_StackRef argv) {
    std::string nodeName, leftPrefix, rightPrefix;
    double amplitudeDeg = 35.0, speed = 2.0;
    int64_t startFrame = 0, endFrame = 90;
    if (!readStringArg(py_arg(0), &nodeName)) return false;
    if (!readStringArg(py_arg(1), &leftPrefix)) return false;
    if (!readStringArg(py_arg(2), &rightPrefix)) return false;
    if (!readFloatArg(py_arg(3), &amplitudeDeg)) return false;
    if (!readFloatArg(py_arg(4), &speed)) return false;
    if (!readIntArg(py_arg(5), &startFrame)) return false;
    if (!readIntArg(py_arg(6), &endFrame)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"animate_wing_flap\",\"node_name\":" << jsonQuoted(nodeName)
        << ",\"left_prefix\":" << jsonQuoted(leftPrefix)
        << ",\"right_prefix\":" << jsonQuoted(rightPrefix)
        << ",\"amplitude_deg\":" << jsonNum(amplitudeDeg)
        << ",\"speed\":" << jsonNum(speed)
        << ",\"start_frame\":" << startFrame
        << ",\"end_frame\":" << endFrame << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_animate_quadruped_walk(int /*argc*/, py_StackRef argv) {
    std::string nodeName;
    double speed = 1.0, strideDeg = 24.0, bodyWeight = 0.5;
    int64_t startFrame = 0, endFrame = 90;
    if (!readStringArg(py_arg(0), &nodeName)) return false;
    if (!readFloatArg(py_arg(1), &speed)) return false;
    if (!readFloatArg(py_arg(2), &strideDeg)) return false;
    if (!readFloatArg(py_arg(3), &bodyWeight)) return false;
    if (!readIntArg(py_arg(4), &startFrame)) return false;
    if (!readIntArg(py_arg(5), &endFrame)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"animate_quadruped_walk\",\"node_name\":" << jsonQuoted(nodeName)
        << ",\"speed\":" << jsonNum(speed)
        << ",\"stride_deg\":" << jsonNum(strideDeg)
        << ",\"body_weight\":" << jsonNum(bodyWeight)
        << ",\"start_frame\":" << startFrame
        << ",\"end_frame\":" << endFrame << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

// Phase 4B: Animated Water Lake, Surface Foliage/Moss, Hanging Vines, Match Real Height & Cinematic Vignette
static bool dpy_add_water_lake(int /*argc*/, py_StackRef argv) {
    std::string name, deepColorHex;
    double width = 20.0, length = 20.0, y = 0.0, waveSpeed = 1.0;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readFloatArg(py_arg(1), &width)) return false;
    if (!readFloatArg(py_arg(2), &length)) return false;
    if (!readFloatArg(py_arg(3), &y)) return false;
    if (!readFloatArg(py_arg(4), &waveSpeed)) return false;
    if (!readStringArg(py_arg(5), &deepColorHex)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"add_water_lake\",\"name\":" << jsonQuoted(name)
        << ",\"width\":" << jsonNum(width)
        << ",\"length\":" << jsonNum(length)
        << ",\"y\":" << jsonNum(y)
        << ",\"wave_speed\":" << jsonNum(waveSpeed)
        << ",\"deep_color_hex\":" << jsonQuoted(deepColorHex) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), name.c_str());
    return true;
}

static bool dpy_scatter_on_mesh(int /*argc*/, py_StackRef argv) {
    std::string targetMesh, sourceProp, mode;
    int64_t count = 40, seed = 42;
    double minScale = 0.6, maxScale = 1.2;
    if (!readStringArg(py_arg(0), &targetMesh)) return false;
    if (!readStringArg(py_arg(1), &sourceProp)) return false;
    if (!readIntArg(py_arg(2), &count)) return false;
    if (!readStringArg(py_arg(3), &mode)) return false;
    if (!readFloatArg(py_arg(4), &minScale)) return false;
    if (!readFloatArg(py_arg(5), &maxScale)) return false;
    if (!readIntArg(py_arg(6), &seed)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"scatter_on_mesh\",\"target_mesh\":" << jsonQuoted(targetMesh)
        << ",\"source_prop\":" << jsonQuoted(sourceProp)
        << ",\"count\":" << count
        << ",\"mode\":" << jsonQuoted(mode)
        << ",\"min_scale\":" << jsonNum(minScale)
        << ",\"max_scale\":" << jsonNum(maxScale)
        << ",\"seed\":" << seed << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_add_hanging_vines(int /*argc*/, py_StackRef argv) {
    std::string targetMesh;
    int64_t count = 24, seed = 17;
    double minLength = 0.8, maxLength = 2.4;
    if (!readStringArg(py_arg(0), &targetMesh)) return false;
    if (!readIntArg(py_arg(1), &count)) return false;
    if (!readFloatArg(py_arg(2), &minLength)) return false;
    if (!readFloatArg(py_arg(3), &maxLength)) return false;
    if (!readIntArg(py_arg(4), &seed)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"add_hanging_vines\",\"target_mesh\":" << jsonQuoted(targetMesh)
        << ",\"count\":" << count
        << ",\"min_length\":" << jsonNum(minLength)
        << ",\"max_length\":" << jsonNum(maxLength)
        << ",\"seed\":" << seed << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_set_real_height(int /*argc*/, py_StackRef argv) {
    std::string name;
    double targetHeightMeters = 1.75;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readFloatArg(py_arg(1), &targetHeightMeters)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"set_real_height\",\"name\":" << jsonQuoted(name)
        << ",\"target_height_meters\":" << jsonNum(targetHeightMeters) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_set_cinematic_vignette(int /*argc*/, py_StackRef argv) {
    double strength = 0.35;
    if (!readFloatArg(py_arg(0), &strength)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"set_cinematic_vignette\",\"strength\":" << jsonNum(strength) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

// ---------- Phase 4C: 10-Style Locomotion Director, Walk-to-Target, Smart Interactions, Action Duel & Crowd Surround (5 new) ----------

static bool dpy_set_locomotion_style(int /*argc*/, py_StackRef argv) {
    std::string name, style;
    double speed = 1.0;
    int64_t blendFrames = 10;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readStringArg(py_arg(1), &style)) return false;
    if (!readFloatArg(py_arg(2), &speed)) return false;
    if (!readIntArg(py_arg(3), &blendFrames)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"set_locomotion_style\",\"name\":" << jsonQuoted(name)
        << ",\"style\":" << jsonQuoted(style)
        << ",\"speed\":" << jsonNum(speed)
        << ",\"blend_frames\":" << blendFrames << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_walk_to_target(int /*argc*/, py_StackRef argv) {
    std::string name, style;
    double targetX = 0.0, targetZ = 0.0;
    int64_t startFrame = 0, endFrame = 90;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readFloatArg(py_arg(1), &targetX)) return false;
    if (!readFloatArg(py_arg(2), &targetZ)) return false;
    if (!readStringArg(py_arg(3), &style)) return false;
    if (!readIntArg(py_arg(4), &startFrame)) return false;
    if (!readIntArg(py_arg(5), &endFrame)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"walk_to_target\",\"name\":" << jsonQuoted(name)
        << ",\"target_x\":" << jsonNum(targetX)
        << ",\"target_z\":" << jsonNum(targetZ)
        << ",\"style\":" << jsonQuoted(style)
        << ",\"start_frame\":" << startFrame
        << ",\"end_frame\":" << endFrame << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_interact_with_object(int /*argc*/, py_StackRef argv) {
    std::string character, prop, action;
    int64_t startFrame = 0;
    if (!readStringArg(py_arg(0), &character)) return false;
    if (!readStringArg(py_arg(1), &prop)) return false;
    if (!readStringArg(py_arg(2), &action)) return false;
    if (!readIntArg(py_arg(3), &startFrame)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"interact_with_object\",\"character\":" << jsonQuoted(character)
        << ",\"prop\":" << jsonQuoted(prop)
        << ",\"action\":" << jsonQuoted(action)
        << ",\"start_frame\":" << startFrame << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_choreograph_duel(int /*argc*/, py_StackRef argv) {
    std::string fighterA, fighterB, style;
    int64_t startFrame = 0;
    bool slowmoImpact = true;
    if (!readStringArg(py_arg(0), &fighterA)) return false;
    if (!readStringArg(py_arg(1), &fighterB)) return false;
    if (!readStringArg(py_arg(2), &style)) return false;
    if (!readIntArg(py_arg(3), &startFrame)) return false;
    if (!readBoolArg(py_arg(4), &slowmoImpact)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"choreograph_duel\",\"fighter_a\":" << jsonQuoted(fighterA)
        << ",\"fighter_b\":" << jsonQuoted(fighterB)
        << ",\"style\":" << jsonQuoted(style)
        << ",\"start_frame\":" << startFrame
        << ",\"slowmo_impact\":" << (slowmoImpact ? "true" : "false") << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_choreograph_crowd_surround(int /*argc*/, py_StackRef argv) {
    std::string hero, attackersCsv;
    double radius = 3.0;
    int64_t startFrame = 0;
    if (!readStringArg(py_arg(0), &hero)) return false;
    if (!readStringArg(py_arg(1), &attackersCsv)) return false;
    if (!readFloatArg(py_arg(2), &radius)) return false;
    if (!readIntArg(py_arg(3), &startFrame)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"choreograph_crowd_surround\",\"hero\":" << jsonQuoted(hero)
        << ",\"attackers_csv\":" << jsonQuoted(attackersCsv)
        << ",\"radius\":" << jsonNum(radius)
        << ",\"start_frame\":" << startFrame << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

// Phase 4D: Anime/Toon Cel Shader, Curve Hair Builder, Outfit Fit & Weight Transfer, Spring Bones, Facial Expressions & Pro Color Grading (6 new)
static bool dpy_set_toon_shader(int /*argc*/, py_StackRef argv) {
    std::string name;
    bool enabled = true;
    int64_t steps = 3;
    double outlineWidth = 0.015, rimStrength = 0.4;
    bool smoothFaceNormals = true;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readBoolArg(py_arg(1), &enabled)) return false;
    if (!readIntArg(py_arg(2), &steps)) return false;
    if (!readFloatArg(py_arg(3), &outlineWidth)) return false;
    if (!readFloatArg(py_arg(4), &rimStrength)) return false;
    if (!readBoolArg(py_arg(5), &smoothFaceNormals)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"set_toon_shader\",\"name\":" << jsonQuoted(name)
        << ",\"enabled\":" << (enabled ? "true" : "false")
        << ",\"steps\":" << steps
        << ",\"outline_width\":" << jsonNum(outlineWidth)
        << ",\"rim_strength\":" << jsonNum(rimStrength)
        << ",\"smooth_face_normals\":" << (smoothFaceNormals ? "true" : "false") << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_create_hair_strand(int /*argc*/, py_StackRef argv) {
    std::string targetHead, style, color;
    int64_t count = 8;
    double length = 0.45, taper = 0.15;
    if (!readStringArg(py_arg(0), &targetHead)) return false;
    if (!readStringArg(py_arg(1), &style)) return false;
    if (!readIntArg(py_arg(2), &count)) return false;
    if (!readFloatArg(py_arg(3), &length)) return false;
    if (!readFloatArg(py_arg(4), &taper)) return false;
    if (!readStringArg(py_arg(5), &color)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"create_hair_strand\",\"target_head\":" << jsonQuoted(targetHead)
        << ",\"style\":" << jsonQuoted(style)
        << ",\"count\":" << count
        << ",\"length\":" << jsonNum(length)
        << ",\"taper\":" << jsonNum(taper)
        << ",\"color\":" << jsonQuoted(color) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_fit_and_transfer_weights(int /*argc*/, py_StackRef argv) {
    std::string outfitName, bodyName;
    double offset = 0.012, thickness = 0.008;
    if (!readStringArg(py_arg(0), &outfitName)) return false;
    if (!readStringArg(py_arg(1), &bodyName)) return false;
    if (!readFloatArg(py_arg(2), &offset)) return false;
    if (!readFloatArg(py_arg(3), &thickness)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"fit_and_transfer_weights\",\"outfit_name\":" << jsonQuoted(outfitName)
        << ",\"body_name\":" << jsonQuoted(bodyName)
        << ",\"offset\":" << jsonNum(offset)
        << ",\"thickness\":" << jsonNum(thickness) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_add_spring_bone(int /*argc*/, py_StackRef argv) {
    std::string nodeName, boneName;
    double stiffness = 0.45, damping = 0.25, gravity = 0.3;
    if (!readStringArg(py_arg(0), &nodeName)) return false;
    if (!readStringArg(py_arg(1), &boneName)) return false;
    if (!readFloatArg(py_arg(2), &stiffness)) return false;
    if (!readFloatArg(py_arg(3), &damping)) return false;
    if (!readFloatArg(py_arg(4), &gravity)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"add_spring_bone\",\"node_name\":" << jsonQuoted(nodeName)
        << ",\"bone_name\":" << jsonQuoted(boneName)
        << ",\"stiffness\":" << jsonNum(stiffness)
        << ",\"damping\":" << jsonNum(damping)
        << ",\"gravity\":" << jsonNum(gravity) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_set_facial_expression(int /*argc*/, py_StackRef argv) {
    std::string nodeName, preset;
    double weight = 1.0;
    bool autoBlink = true;
    if (!readStringArg(py_arg(0), &nodeName)) return false;
    if (!readStringArg(py_arg(1), &preset)) return false;
    if (!readFloatArg(py_arg(2), &weight)) return false;
    if (!readBoolArg(py_arg(3), &autoBlink)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"set_facial_expression\",\"node_name\":" << jsonQuoted(nodeName)
        << ",\"preset\":" << jsonQuoted(preset)
        << ",\"weight\":" << jsonNum(weight)
        << ",\"auto_blink\":" << (autoBlink ? "true" : "false") << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_set_color_grading(int /*argc*/, py_StackRef argv) {
    std::string preset;
    double exposure = 0.0, contrast = 1.0, saturation = 1.0, temperature = 0.0;
    if (!readStringArg(py_arg(0), &preset)) return false;
    if (!readFloatArg(py_arg(1), &exposure)) return false;
    if (!readFloatArg(py_arg(2), &contrast)) return false;
    if (!readFloatArg(py_arg(3), &saturation)) return false;
    if (!readFloatArg(py_arg(4), &temperature)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"set_color_grading\",\"preset\":" << jsonQuoted(preset)
        << ",\"exposure\":" << jsonNum(exposure)
        << ",\"contrast\":" << jsonNum(contrast)
        << ",\"saturation\":" << jsonNum(saturation)
        << ",\"temperature\":" << jsonNum(temperature) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

// ---------- Phase 5: Unified AI Telemetry, Vault Spawning & Modular 3D Modeling (9 new; 161 -> 170) ----------

static bool dpy_get_scene_summary(int /*argc*/, py_StackRef /*argv*/) {
    if (!checkGuardsAndPush(activeCtx(), "{\"op\":\"get_scene_summary\"}")) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_spawn_vault_asset(int /*argc*/, py_StackRef argv) {
    std::string assetName, nodeName;
    double x = 0.0, y = 0.0, z = 0.0, scale = 1.0;
    if (!readStringArg(py_arg(0), &assetName)) return false;
    if (!readStringArg(py_arg(1), &nodeName)) return false;
    if (!readFloatArg(py_arg(2), &x)) return false;
    if (!readFloatArg(py_arg(3), &y)) return false;
    if (!readFloatArg(py_arg(4), &z)) return false;
    if (!readFloatArg(py_arg(5), &scale)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"spawn_vault_asset\""
        << ",\"asset_name\":" << jsonQuoted(assetName)
        << ",\"node_name\":" << jsonQuoted(nodeName)
        << ",\"x\":" << jsonNum(x)
        << ",\"y\":" << jsonNum(y)
        << ",\"z\":" << jsonNum(z)
        << ",\"scale\":" << jsonNum(scale) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    std::string retName = nodeName.empty() ? assetName : nodeName;
    py_newstr(py_retval(), retName.c_str());
    return true;
}

static bool dpy_add_camera_shot(int /*argc*/, py_StackRef argv) {
    int64_t startFrame = 0, endFrame = 60;
    double camX = 0.0, camY = 2.0, camZ = 6.0;
    double targetX = 0.0, targetY = 1.0, targetZ = 0.0, fov = 45.0;
    if (!readIntArg(py_arg(0), &startFrame)) return false;
    if (!readIntArg(py_arg(1), &endFrame)) return false;
    if (!readFloatArg(py_arg(2), &camX)) return false;
    if (!readFloatArg(py_arg(3), &camY)) return false;
    if (!readFloatArg(py_arg(4), &camZ)) return false;
    if (!readFloatArg(py_arg(5), &targetX)) return false;
    if (!readFloatArg(py_arg(6), &targetY)) return false;
    if (!readFloatArg(py_arg(7), &targetZ)) return false;
    if (!readFloatArg(py_arg(8), &fov)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"add_camera_shot\""
        << ",\"start_frame\":" << startFrame
        << ",\"end_frame\":" << endFrame
        << ",\"cam_x\":" << jsonNum(camX)
        << ",\"cam_y\":" << jsonNum(camY)
        << ",\"cam_z\":" << jsonNum(camZ)
        << ",\"target_x\":" << jsonNum(targetX)
        << ",\"target_y\":" << jsonNum(targetY)
        << ",\"target_z\":" << jsonNum(targetZ)
        << ",\"fov\":" << jsonNum(fov) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    std::string camLabel = "ShotCam_" + std::to_string(startFrame);
    py_newstr(py_retval(), camLabel.c_str());
    return true;
}

static bool dpy_add_loft_limb(int /*argc*/, py_StackRef argv) {
    std::string name, ringsCsv, color, parent;
    int64_t segments = 12;
    bool mirrorX = false, smooth = true;
    double px = 0.0, py = 0.0, pz = 0.0;
    double rx = 0.0, ry = 0.0, rz = 0.0;
    double roughness = 0.5, metallic = 0.0;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readStringArg(py_arg(1), &ringsCsv)) return false;
    if (!readIntArg(py_arg(2), &segments)) return false;
    if (!readBoolArg(py_arg(3), &mirrorX)) return false;
    if (!readBoolArg(py_arg(4), &smooth)) return false;
    if (!readStringArg(py_arg(5), &color)) return false;
    if (!readVec3Arg(py_arg(6), &px, &py, &pz)) return false;
    if (!readVec3Arg(py_arg(7), &rx, &ry, &rz)) return false;
    if (!readFloatArg(py_arg(8), &roughness)) return false;
    if (!readFloatArg(py_arg(9), &metallic)) return false;
    if (!readStringArg(py_arg(10), &parent)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"add_loft_limb\""
        << ",\"name\":" << jsonQuoted(name)
        << ",\"rings_csv\":" << jsonQuoted(ringsCsv)
        << ",\"segments\":" << segments
        << ",\"mirror_x\":" << (mirrorX ? "true" : "false")
        << ",\"smooth\":" << (smooth ? "true" : "false")
        << ",\"color\":" << jsonQuoted(color)
        << ",\"px\":" << jsonNum(px) << ",\"py\":" << jsonNum(py) << ",\"pz\":" << jsonNum(pz)
        << ",\"rx\":" << jsonNum(rx) << ",\"ry\":" << jsonNum(ry) << ",\"rz\":" << jsonNum(rz)
        << ",\"roughness\":" << jsonNum(roughness)
        << ",\"metallic\":" << jsonNum(metallic)
        << ",\"parent\":" << jsonQuoted(parent) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), name.c_str());
    return true;
}

static bool dpy_mirror_part(int /*argc*/, py_StackRef argv) {
    std::string sourceName, newName, axis;
    if (!readStringArg(py_arg(0), &sourceName)) return false;
    if (!readStringArg(py_arg(1), &newName)) return false;
    if (!readStringArg(py_arg(2), &axis)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"mirror_part\""
        << ",\"source_name\":" << jsonQuoted(sourceName)
        << ",\"new_name\":" << jsonQuoted(newName)
        << ",\"axis\":" << jsonQuoted(axis) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    std::string retName = newName.empty() ? (sourceName + "_Mirror") : newName;
    py_newstr(py_retval(), retName.c_str());
    return true;
}

static bool dpy_add_limb_between(int /*argc*/, py_StackRef argv) {
    std::string name, color;
    double x1 = 0.0, y1 = 0.0, z1 = 0.0;
    double x2 = 0.0, y2 = 0.5, z2 = 0.0;
    double r1 = 0.08, r2 = 0.06;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readFloatArg(py_arg(1), &x1)) return false;
    if (!readFloatArg(py_arg(2), &y1)) return false;
    if (!readFloatArg(py_arg(3), &z1)) return false;
    if (!readFloatArg(py_arg(4), &x2)) return false;
    if (!readFloatArg(py_arg(5), &y2)) return false;
    if (!readFloatArg(py_arg(6), &z2)) return false;
    if (!readFloatArg(py_arg(7), &r1)) return false;
    if (!readFloatArg(py_arg(8), &r2)) return false;
    if (!readStringArg(py_arg(9), &color)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"add_limb_between\""
        << ",\"name\":" << jsonQuoted(name)
        << ",\"x1\":" << jsonNum(x1) << ",\"y1\":" << jsonNum(y1) << ",\"z1\":" << jsonNum(z1)
        << ",\"x2\":" << jsonNum(x2) << ",\"y2\":" << jsonNum(y2) << ",\"z2\":" << jsonNum(z2)
        << ",\"r1\":" << jsonNum(r1) << ",\"r2\":" << jsonNum(r2)
        << ",\"color\":" << jsonQuoted(color) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), name.c_str());
    return true;
}

static bool dpy_get_bounds(int /*argc*/, py_StackRef argv) {
    std::string name;
    if (!readStringArg(py_arg(0), &name)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"get_bounds\",\"name\":" << jsonQuoted(name) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_verify_assembly(int /*argc*/, py_StackRef argv) {
    std::string prefix;
    if (!readStringArg(py_arg(0), &prefix)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"verify_assembly\",\"prefix\":" << jsonQuoted(prefix) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_animate_assembly(int /*argc*/, py_StackRef argv) {
    std::string prefix;
    int64_t startFrame = 0, endFrame = 90;
    double explodeDist = 2.5;
    if (!readStringArg(py_arg(0), &prefix)) return false;
    if (!readIntArg(py_arg(1), &startFrame)) return false;
    if (!readIntArg(py_arg(2), &endFrame)) return false;
    if (!readFloatArg(py_arg(3), &explodeDist)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"animate_assembly\""
        << ",\"prefix\":" << jsonQuoted(prefix)
        << ",\"start_frame\":" << startFrame
        << ",\"end_frame\":" << endFrame
        << ",\"explode_dist\":" << jsonNum(explodeDist) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_solve_ik(int /*argc*/, py_StackRef argv) {
    std::string nodeName, chain;
    double targetX = 0.0, targetY = 1.2, targetZ = 0.5;
    double poleX = 0.0, poleY = 0.0, poleZ = 0.0;
    int64_t frame = 0;
    if (!readStringArg(py_arg(0), &nodeName)) return false;
    if (!readStringArg(py_arg(1), &chain)) return false;
    if (!readFloatArg(py_arg(2), &targetX)) return false;
    if (!readFloatArg(py_arg(3), &targetY)) return false;
    if (!readFloatArg(py_arg(4), &targetZ)) return false;
    if (!readFloatArg(py_arg(5), &poleX)) return false;
    if (!readFloatArg(py_arg(6), &poleY)) return false;
    if (!readFloatArg(py_arg(7), &poleZ)) return false;
    if (!readIntArg(py_arg(8), &frame)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"solve_ik\""
        << ",\"node_name\":" << jsonQuoted(nodeName)
        << ",\"chain\":" << jsonQuoted(chain)
        << ",\"target_x\":" << jsonNum(targetX)
        << ",\"target_y\":" << jsonNum(targetY)
        << ",\"target_z\":" << jsonNum(targetZ)
        << ",\"pole_x\":" << jsonNum(poleX)
        << ",\"pole_y\":" << jsonNum(poleY)
        << ",\"pole_z\":" << jsonNum(poleZ)
        << ",\"frame\":" << frame << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_pin_limb(int /*argc*/, py_StackRef argv) {
    std::string nodeName, chain;
    double pinX = 0.0, pinY = 0.0, pinZ = 0.0;
    int64_t startFrame = 0, endFrame = 60;
    if (!readStringArg(py_arg(0), &nodeName)) return false;
    if (!readStringArg(py_arg(1), &chain)) return false;
    if (!readFloatArg(py_arg(2), &pinX)) return false;
    if (!readFloatArg(py_arg(3), &pinY)) return false;
    if (!readFloatArg(py_arg(4), &pinZ)) return false;
    if (!readIntArg(py_arg(5), &startFrame)) return false;
    if (!readIntArg(py_arg(6), &endFrame)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"pin_limb\""
        << ",\"node_name\":" << jsonQuoted(nodeName)
        << ",\"chain\":" << jsonQuoted(chain)
        << ",\"pin_x\":" << jsonNum(pinX)
        << ",\"pin_y\":" << jsonNum(pinY)
        << ",\"pin_z\":" << jsonNum(pinZ)
        << ",\"start_frame\":" << startFrame
        << ",\"end_frame\":" << endFrame << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_inbetween_pose(int /*argc*/, py_StackRef argv) {
    std::string nodeName, style;
    int64_t startFrame = 0, endFrame = 30;
    double arcHeight = 0.15;
    if (!readStringArg(py_arg(0), &nodeName)) return false;
    if (!readIntArg(py_arg(1), &startFrame)) return false;
    if (!readIntArg(py_arg(2), &endFrame)) return false;
    if (!readStringArg(py_arg(3), &style)) return false;
    if (!readFloatArg(py_arg(4), &arcHeight)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"inbetween_pose\""
        << ",\"node_name\":" << jsonQuoted(nodeName)
        << ",\"start_frame\":" << startFrame
        << ",\"end_frame\":" << endFrame
        << ",\"style\":" << jsonQuoted(style)
        << ",\"arc_height\":" << jsonNum(arcHeight) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_verify_rig(int /*argc*/, py_StackRef argv) {
    std::string nodeName;
    if (!readStringArg(py_arg(0), &nodeName)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"verify_rig\",\"node_name\":" << jsonQuoted(nodeName) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

// ---------- Phase 6: Procedural Physical HDRI, AgX/ACES Tonemap, 13 Triplanar PBR Textures, Skin/Clearcoat & 1-Click Auto-Fit (5 new; 174 -> 179) ----------

static bool dpy_set_procedural_hdri(int /*argc*/, py_StackRef argv) {
    std::string preset, tonemap;
    double sunElevation = 18.0, turbidity = 2.5, ozone = 1.0, exposure = 1.0;
    if (!readStringArg(py_arg(0), &preset)) return false;
    if (!readFloatArg(py_arg(1), &sunElevation)) return false;
    if (!readFloatArg(py_arg(2), &turbidity)) return false;
    if (!readFloatArg(py_arg(3), &ozone)) return false;
    if (!readFloatArg(py_arg(4), &exposure)) return false;
    if (!readStringArg(py_arg(5), &tonemap)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"set_procedural_hdri\""
        << ",\"preset\":" << jsonQuoted(preset)
        << ",\"sun_elevation\":" << jsonNum(sunElevation)
        << ",\"turbidity\":" << jsonNum(turbidity)
        << ",\"ozone\":" << jsonNum(ozone)
        << ",\"exposure\":" << jsonNum(exposure)
        << ",\"tonemap\":" << jsonQuoted(tonemap) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_set_procedural_pbr(int /*argc*/, py_StackRef argv) {
    std::string name, materialType, colorTint;
    double scale = 1.0, bumpStrength = 0.45, wear = 0.2;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readStringArg(py_arg(1), &materialType)) return false;
    if (!readFloatArg(py_arg(2), &scale)) return false;
    if (!readFloatArg(py_arg(3), &bumpStrength)) return false;
    if (!readFloatArg(py_arg(4), &wear)) return false;
    if (!readStringArg(py_arg(5), &colorTint)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"set_procedural_pbr\""
        << ",\"name\":" << jsonQuoted(name)
        << ",\"material_type\":" << jsonQuoted(materialType)
        << ",\"scale\":" << jsonNum(scale)
        << ",\"bump_strength\":" << jsonNum(bumpStrength)
        << ",\"wear\":" << jsonNum(wear)
        << ",\"color_tint\":" << jsonQuoted(colorTint) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_set_advanced_skin_mat(int /*argc*/, py_StackRef argv) {
    std::string name, sssColor;
    double sssStrength = 0.35, clearcoat = 0.0, clearcoatRoughness = 0.1, aoStrength = 0.35;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readFloatArg(py_arg(1), &sssStrength)) return false;
    if (!readStringArg(py_arg(2), &sssColor)) return false;
    if (!readFloatArg(py_arg(3), &clearcoat)) return false;
    if (!readFloatArg(py_arg(4), &clearcoatRoughness)) return false;
    if (!readFloatArg(py_arg(5), &aoStrength)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"set_advanced_skin_mat\""
        << ",\"name\":" << jsonQuoted(name)
        << ",\"sss_strength\":" << jsonNum(sssStrength)
        << ",\"sss_color\":" << jsonQuoted(sssColor)
        << ",\"clearcoat\":" << jsonNum(clearcoat)
        << ",\"clearcoat_roughness\":" << jsonNum(clearcoatRoughness)
        << ",\"ao_strength\":" << jsonNum(aoStrength) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_auto_fit_asset(int /*argc*/, py_StackRef argv) {
    std::string name, category, targetSurface;
    bool avoidOverlap = true;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readStringArg(py_arg(1), &category)) return false;
    if (!readStringArg(py_arg(2), &targetSurface)) return false;
    if (!readBoolArg(py_arg(3), &avoidOverlap)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"auto_fit_asset\""
        << ",\"name\":" << jsonQuoted(name)
        << ",\"category\":" << jsonQuoted(category)
        << ",\"target_surface\":" << jsonQuoted(targetSurface)
        << ",\"avoid_overlap\":" << (avoidOverlap ? "true" : "false") << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_apply_studio_lookdev(int /*argc*/, py_StackRef argv) {
    std::string preset;
    if (!readStringArg(py_arg(0), &preset)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"apply_studio_lookdev\",\"preset\":" << jsonQuoted(preset) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

struct VaultMaterialMeta {
    const char* id;
    const char* name;
    const char* category;
    const char* condition;
    const char* thumbnailStyle;
};

static const VaultMaterialMeta kVaultCatalog[64] = {
    {"crimson_woven_cotton", "Crimson Woven Cotton", "TEXTILES_LEATHER", "CLEAN", "DRAPED_CLOTH"},
    {"raw_burlap_sackcloth", "Raw Burlap Sackcloth", "TEXTILES_LEATHER", "WORN", "DRAPED_CLOTH"},
    {"denim_indigo", "Denim Indigo", "TEXTILES_LEATHER", "CLEAN", "DRAPED_CLOTH"},
    {"faded_vintage_denim", "Faded Vintage Denim", "TEXTILES_LEATHER", "WORN", "DRAPED_CLOTH"},
    {"warm_waffle_knit", "Warm Waffle Knit", "TEXTILES_LEATHER", "CLEAN", "DRAPED_CLOTH"},
    {"soft_charcoal_wool", "Soft Charcoal Wool", "TEXTILES_LEATHER", "CLEAN", "DRAPED_CLOTH"},
    {"golden_silk_satin", "Golden Silk Satin", "TEXTILES_LEATHER", "CLEAN", "DRAPED_CLOTH"},
    {"boucle_fleece", "Boucle Fleece", "TEXTILES_LEATHER", "CLEAN", "DRAPED_CLOTH"},
    {"heritage_plaid_tartan", "Heritage Plaid Tartan", "TEXTILES_LEATHER", "CLEAN", "DRAPED_CLOTH"},
    {"windowpane_linen", "Windowpane Linen", "TEXTILES_LEATHER", "CLEAN", "DRAPED_CLOTH"},
    {"deep_teal_velvet", "Deep Teal Velvet", "TEXTILES_LEATHER", "CLEAN", "DRAPED_CLOTH"},
    {"rust_suede", "Rust Suede", "TEXTILES_LEATHER", "WORN", "DRAPED_CLOTH"},
    {"smooth_saddle_leather", "Smooth Saddle Leather", "TEXTILES_LEATHER", "CLEAN", "DRAPED_CLOTH"},
    {"worn_espresso_leather", "Worn Espresso Leather", "TEXTILES_LEATHER", "WORN", "DRAPED_CLOTH"},
    {"forest_floor_loam", "Forest Floor Loam", "GROUND_TERRAIN", "WEATHERED", "LIT_SPHERE"},
    {"mossy_grass_turf", "Mossy Grass Turf", "GROUND_TERRAIN", "MOSSY", "LIT_SPHERE"},
    {"river_gravel_pebbles", "River Gravel & Pebbles", "GROUND_TERRAIN", "WEATHERED", "LIT_SPHERE"},
    {"rocky_mountain_ground", "Rocky Mountain Ground", "GROUND_TERRAIN", "CRACKED", "LIT_SPHERE"},
    {"rippled_desert_sand", "Rippled Desert Sand", "GROUND_TERRAIN", "CLEAN", "LIT_SPHERE"},
    {"fresh_powder_snow", "Fresh Powder Snow", "GROUND_TERRAIN", "CLEAN", "LIT_SPHERE"},
    {"wet_dark_mud", "Wet Dark Mud", "GROUND_TERRAIN", "WEATHERED", "LIT_SPHERE"},
    {"cracked_dry_earth", "Cracked Dry Earth", "GROUND_TERRAIN", "CRACKED", "LIT_SPHERE"},
    {"classic_red_brick", "Classic Red Brick", "BRICK_BLOCK", "CLEAN", "LIT_SPHERE"},
    {"weathered_old_brick", "Weathered Old Brick", "BRICK_BLOCK", "WEATHERED", "LIT_SPHERE"},
    {"cinder_concrete_block", "Cinder Concrete Block", "BRICK_BLOCK", "CLEAN", "LIT_SPHERE"},
    {"herringbone_paver", "Herringbone Paver", "BRICK_BLOCK", "WORN", "LIT_SPHERE"},
    {"cobblestone_street", "Cobblestone Street", "BRICK_BLOCK", "WORN", "LIT_SPHERE"},
    {"smooth_architectural_concrete", "Smooth Architectural Concrete", "CONCRETE", "CLEAN", "LIT_SPHERE"},
    {"weathered_brutalist_concrete", "Weathered Brutalist Concrete", "CONCRETE", "WEATHERED", "LIT_SPHERE"},
    {"cracked_sidewalk_concrete", "Cracked Sidewalk Concrete", "CONCRETE", "CRACKED", "LIT_SPHERE"},
    {"troweled_plaster_stucco", "Troweled Plaster Stucco", "CONCRETE", "CLEAN", "LIT_SPHERE"},
    {"exposed_aggregate_concrete", "Exposed Aggregate Concrete", "CONCRETE", "WORN", "LIT_SPHERE"},
    {"fresh_dark_asphalt", "Fresh Dark Asphalt", "ASPHALT_BITUMEN", "CLEAN", "LIT_SPHERE"},
    {"worn_road_asphalt", "Worn Road Asphalt", "ASPHALT_BITUMEN", "WORN", "LIT_SPHERE"},
    {"cracked_tar_bitumen", "Cracked Tar Bitumen", "ASPHALT_BITUMEN", "CRACKED", "LIT_SPHERE"},
    {"polished_white_marble", "Polished White Marble", "STONE", "CLEAN", "LIT_SPHERE"},
    {"dark_nero_marble", "Dark Nero Marble", "STONE", "CLEAN", "LIT_SPHERE"},
    {"speckled_grey_granite", "Speckled Grey Granite", "STONE", "CLEAN", "LIT_SPHERE"},
    {"layered_dark_slate", "Layered Dark Slate", "STONE", "WEATHERED", "LIT_SPHERE"},
    {"mossy_ruin_stone", "Mossy Ruin Stone", "STONE", "MOSSY", "LIT_SPHERE"},
    {"rough_limestone", "Rough Limestone", "STONE", "WEATHERED", "LIT_SPHERE"},
    {"warm_oak_planks", "Warm Oak Planks", "WOOD", "CLEAN", "LIT_SPHERE"},
    {"dark_walnut_grain", "Dark Walnut Grain", "WOOD", "CLEAN", "LIT_SPHERE"},
    {"weathered_barn_wood", "Weathered Barn Wood", "WOOD", "WEATHERED", "LIT_SPHERE"},
    {"rough_pine_bark", "Rough Pine Bark", "WOOD", "WEATHERED", "LIT_SPHERE"},
    {"polished_parquet_wood", "Polished Parquet Wood", "WOOD", "CLEAN", "LIT_SPHERE"},
    {"charred_cedar", "Charred Cedar", "WOOD", "CRACKED", "LIT_SPHERE"},
    {"terracotta_roof_tile", "Terracotta Roof Tile", "CERAMIC", "WEATHERED", "LIT_SPHERE"},
    {"glazed_subway_ceramic", "Glazed Subway Ceramic", "CERAMIC", "CLEAN", "LIT_SPHERE"},
    {"porcelain_mosaic_tile", "Porcelain Mosaic Tile", "CERAMIC", "CLEAN", "LIT_SPHERE"},
    {"matte_clay_ceramic", "Matte Clay Ceramic", "CERAMIC", "CLEAN", "LIT_SPHERE"},
    {"brushed_stainless_steel", "Brushed Stainless Steel", "METAL", "CLEAN", "LIT_SPHERE"},
    {"corroded_rusty_iron", "Corroded Rusty Iron", "METAL", "WEATHERED", "LIT_SPHERE"},
    {"hammered_copper", "Hammered Copper", "METAL", "WORN", "LIT_SPHERE"},
    {"polished_24k_gold", "Polished 24K Gold", "METAL", "CLEAN", "LIT_SPHERE"},
    {"anodized_gunmetal", "Anodized Gunmetal", "METAL", "CLEAN", "LIT_SPHERE"},
    {"human_skin_micro_pores", "Human Skin Micro-Pores", "ORGANIC_SKIN", "CLEAN", "LIT_SPHERE"},
    {"reptile_armor_scales", "Reptile Armor Scales", "ORGANIC_SKIN", "CLEAN", "LIT_SPHERE"},
    {"soft_wool_fur", "Soft Wool Fur", "ORGANIC_SKIN", "CLEAN", "LIT_SPHERE"},
    {"matte_polymer_plastic", "Matte Polymer Plastic", "PLASTIC_RUBBER", "CLEAN", "LIT_SPHERE"},
    {"treaded_tire_rubber", "Treaded Tire Rubber", "PLASTIC_RUBBER", "WORN", "LIT_SPHERE"},
    {"corrugated_cardboard", "Corrugated Cardboard", "PAPER_CARD", "WORN", "LIT_SPHERE"},
    {"textured_craft_paper", "Textured Craft Paper", "PAPER_CARD", "CLEAN", "LIT_SPHERE"},
    {"woven_carbon_fiber", "Woven Carbon Fiber", "TECHNICAL_SPECIAL", "CLEAN", "LIT_SPHERE"}
};

static std::string toLowerAscii(const std::string& s) {
    std::string out = s;
    for (char& c : out) {
        if (c >= 'A' && c <= 'Z') c = static_cast<char>(c - 'A' + 'a');
    }
    return out;
}

static bool dpy_list_vault_materials(int /*argc*/, py_StackRef argv) {
    std::string category, condition, search;
    if (!readStringArg(py_arg(0), &category)) return false;
    if (!readStringArg(py_arg(1), &condition)) return false;
    if (!readStringArg(py_arg(2), &search)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"list_vault_materials\",\"category\":" << jsonQuoted(category)
        << ",\"condition\":" << jsonQuoted(condition)
        << ",\"search\":" << jsonQuoted(search) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;

    const std::string catLow = toLowerAscii(category);
    const std::string condLow = toLowerAscii(condition);
    const std::string searchLow = toLowerAscii(search);

    py_newlist(py_r0());
    for (const VaultMaterialMeta& m : kVaultCatalog) {
        const std::string mCat = toLowerAscii(m.category);
        const std::string mCond = toLowerAscii(m.condition);
        const std::string mId = toLowerAscii(m.id);
        const std::string mName = toLowerAscii(m.name);

        if (!catLow.empty() && catLow != "all" && mCat.find(catLow) == std::string::npos) continue;
        if (!condLow.empty() && condLow != "all" && mCond != condLow) continue;
        if (!searchLow.empty() &&
            mId.find(searchLow) == std::string::npos &&
            mName.find(searchLow) == std::string::npos &&
            mCat.find(searchLow) == std::string::npos) continue;

        py_newdict(py_r1());
        py_newstr(py_r2(), m.id);
        if (!py_dict_setitem_by_str(py_r1(), "id", py_r2())) return false;
        py_newstr(py_r2(), m.name);
        if (!py_dict_setitem_by_str(py_r1(), "name", py_r2())) return false;
        py_newstr(py_r2(), m.category);
        if (!py_dict_setitem_by_str(py_r1(), "category", py_r2())) return false;
        py_newstr(py_r2(), m.thumbnailStyle);
        if (!py_dict_setitem_by_str(py_r1(), "thumbnail_style", py_r2())) return false;
        py_list_append(py_r0(), py_r1());
    }
    py_assign(py_retval(), py_r0());
    return true;
}

static bool dpy_apply_vault_material(int /*argc*/, py_StackRef argv) {
    std::string objectName, materialId, tintHex;
    double scale = 1.0, wear = 0.0;
    if (!readStringArg(py_arg(0), &objectName)) return false;
    if (!readStringArg(py_arg(1), &materialId)) return false;
    if (!readFloatArg(py_arg(2), &scale)) return false;
    if (!readFloatArg(py_arg(3), &wear)) return false;
    if (!readStringArg(py_arg(4), &tintHex)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"apply_vault_material\",\"object_name\":" << jsonQuoted(objectName)
        << ",\"material_id\":" << jsonQuoted(materialId)
        << ",\"scale\":" << jsonNum(scale)
        << ",\"wear\":" << jsonNum(wear)
        << ",\"tint_hex\":" << jsonQuoted(tintHex) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_customize_vault_material(int /*argc*/, py_StackRef argv) {
    std::string objectName;
    double roughness = -1.0, metallic = -1.0, bump = -1.0, clearcoat = -1.0, sss = -1.0;
    if (!readStringArg(py_arg(0), &objectName)) return false;
    if (!readFloatArg(py_arg(1), &roughness)) return false;
    if (!readFloatArg(py_arg(2), &metallic)) return false;
    if (!readFloatArg(py_arg(3), &bump)) return false;
    if (!readFloatArg(py_arg(4), &clearcoat)) return false;
    if (!readFloatArg(py_arg(5), &sss)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"customize_vault_material\",\"object_name\":" << jsonQuoted(objectName)
        << ",\"roughness\":" << jsonNum(roughness)
        << ",\"metallic\":" << jsonNum(metallic)
        << ",\"bump\":" << jsonNum(bump)
        << ",\"clearcoat\":" << jsonNum(clearcoat)
        << ",\"sss\":" << jsonNum(sss) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_build_body_colliders(int /*argc*/, py_StackRef argv) {
    std::string characterName;
    double padding = 0.015;
    if (!readStringArg(py_arg(0), &characterName)) return false;
    if (!readFloatArg(py_arg(1), &padding)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"build_body_colliders\",\"character_name\":" << jsonQuoted(characterName)
        << ",\"padding\":" << jsonNum(padding) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_attach_character_cloth(int /*argc*/, py_StackRef argv) {
    std::string garmentName, characterName, preset;
    double pinRatio = 0.25;
    int64_t layerIndex = 0;
    if (!readStringArg(py_arg(0), &garmentName)) return false;
    if (!readStringArg(py_arg(1), &characterName)) return false;
    if (!readStringArg(py_arg(2), &preset)) return false;
    if (!readFloatArg(py_arg(3), &pinRatio)) return false;
    if (!readIntArg(py_arg(4), &layerIndex)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"attach_character_cloth\",\"garment_name\":" << jsonQuoted(garmentName)
        << ",\"character_name\":" << jsonQuoted(characterName)
        << ",\"preset\":" << jsonQuoted(preset)
        << ",\"pin_ratio\":" << jsonNum(pinRatio)
        << ",\"layer_index\":" << layerIndex << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_set_cloth_material(int /*argc*/, py_StackRef argv) {
    std::string garmentName, preset;
    double thickness = 0.012, tearThreshold = 0.0;
    bool selfCollision = true;
    if (!readStringArg(py_arg(0), &garmentName)) return false;
    if (!readStringArg(py_arg(1), &preset)) return false;
    if (!readFloatArg(py_arg(2), &thickness)) return false;
    if (!readBoolArg(py_arg(3), &selfCollision)) return false;
    if (!readFloatArg(py_arg(4), &tearThreshold)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"set_cloth_material\",\"garment_name\":" << jsonQuoted(garmentName)
        << ",\"preset\":" << jsonQuoted(preset)
        << ",\"thickness\":" << jsonNum(thickness)
        << ",\"self_collision\":" << (selfCollision ? "true" : "false")
        << ",\"tear_threshold\":" << jsonNum(tearThreshold) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_extrude_physics_chain(int /*argc*/, py_StackRef argv) {
    std::string characterName, parentBone, chainName;
    int64_t boneCount = 3;
    bool mirror = true, stripParentWeights = true;
    if (!readStringArg(py_arg(0), &characterName)) return false;
    if (!readStringArg(py_arg(1), &parentBone)) return false;
    if (!readStringArg(py_arg(2), &chainName)) return false;
    if (!readIntArg(py_arg(3), &boneCount)) return false;
    if (!readBoolArg(py_arg(4), &mirror)) return false;
    if (!readBoolArg(py_arg(5), &stripParentWeights)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"extrude_physics_chain\",\"character_name\":" << jsonQuoted(characterName)
        << ",\"parent_bone\":" << jsonQuoted(parentBone)
        << ",\"chain_name\":" << jsonQuoted(chainName)
        << ",\"bone_count\":" << boneCount
        << ",\"mirror\":" << (mirror ? "true" : "false")
        << ",\"strip_parent_weights\":" << (stripParentWeights ? "true" : "false") << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_tune_physics_chain(int /*argc*/, py_StackRef argv) {
    std::string characterName, chainName;
    double swingLimitDeg = 45.0, twistLimitDeg = 25.0;
    double rootMass = 3.0, tipMass = 1.0, damping = 0.35, returnStrength = 0.45;
    if (!readStringArg(py_arg(0), &characterName)) return false;
    if (!readStringArg(py_arg(1), &chainName)) return false;
    if (!readFloatArg(py_arg(2), &swingLimitDeg)) return false;
    if (!readFloatArg(py_arg(3), &twistLimitDeg)) return false;
    if (!readFloatArg(py_arg(4), &rootMass)) return false;
    if (!readFloatArg(py_arg(5), &tipMass)) return false;
    if (!readFloatArg(py_arg(6), &damping)) return false;
    if (!readFloatArg(py_arg(7), &returnStrength)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"tune_physics_chain\",\"character_name\":" << jsonQuoted(characterName)
        << ",\"chain_name\":" << jsonQuoted(chainName)
        << ",\"swing_limit_deg\":" << jsonNum(swingLimitDeg)
        << ",\"twist_limit_deg\":" << jsonNum(twistLimitDeg)
        << ",\"root_mass\":" << jsonNum(rootMass)
        << ",\"tip_mass\":" << jsonNum(tipMass)
        << ",\"damping\":" << jsonNum(damping)
        << ",\"return_strength\":" << jsonNum(returnStrength) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_bake_character_physics(int /*argc*/, py_StackRef argv) {
    std::string characterName;
    int64_t startFrame = 0, endFrame = 60;
    if (!readStringArg(py_arg(0), &characterName)) return false;
    if (!readIntArg(py_arg(1), &startFrame)) return false;
    if (!readIntArg(py_arg(2), &endFrame)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"bake_character_physics\",\"character_name\":" << jsonQuoted(characterName)
        << ",\"start_frame\":" << startFrame
        << ",\"end_frame\":" << endFrame << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_place_rig_landmarks(int /*argc*/, py_StackRef argv) {
    std::string characterName, shoulderXyz, wristXyz;
    double chinY = 0.0, neckY = 0.0, hipY = 0.0, ankleY = 0.0;
    bool mirror = true;
    if (!readStringArg(py_arg(0), &characterName)) return false;
    if (!readFloatArg(py_arg(1), &chinY)) return false;
    if (!readFloatArg(py_arg(2), &neckY)) return false;
    if (!readStringArg(py_arg(3), &shoulderXyz)) return false;
    if (!readStringArg(py_arg(4), &wristXyz)) return false;
    if (!readFloatArg(py_arg(5), &hipY)) return false;
    if (!readFloatArg(py_arg(6), &ankleY)) return false;
    if (!readBoolArg(py_arg(7), &mirror)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"place_rig_landmarks\",\"character_name\":" << jsonQuoted(characterName)
        << ",\"chin_y\":" << jsonNum(chinY)
        << ",\"neck_y\":" << jsonNum(neckY)
        << ",\"shoulder_xyz\":" << jsonQuoted(shoulderXyz)
        << ",\"wrist_xyz\":" << jsonQuoted(wristXyz)
        << ",\"hip_y\":" << jsonNum(hipY)
        << ",\"ankle_y\":" << jsonNum(ankleY)
        << ",\"mirror\":" << (mirror ? "true" : "false") << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_add_rig_limb(int /*argc*/, py_StackRef argv) {
    std::string characterName, limbType, parentBone;
    int64_t boneCount = 3;
    bool mirror = true;
    if (!readStringArg(py_arg(0), &characterName)) return false;
    if (!readStringArg(py_arg(1), &limbType)) return false;
    if (!readStringArg(py_arg(2), &parentBone)) return false;
    if (!readIntArg(py_arg(3), &boneCount)) return false;
    if (!readBoolArg(py_arg(4), &mirror)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"add_rig_limb\",\"character_name\":" << jsonQuoted(characterName)
        << ",\"limb_type\":" << jsonQuoted(limbType)
        << ",\"parent_bone\":" << jsonQuoted(parentBone)
        << ",\"bone_count\":" << boneCount
        << ",\"mirror\":" << (mirror ? "true" : "false") << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_match_rebuild_rig(int /*argc*/, py_StackRef argv) {
    std::string characterName;
    bool keepAnimation = true;
    if (!readStringArg(py_arg(0), &characterName)) return false;
    if (!readBoolArg(py_arg(1), &keepAnimation)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"match_rebuild_rig\",\"character_name\":" << jsonQuoted(characterName)
        << ",\"keep_animation\":" << (keepAnimation ? "true" : "false") << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_solve_3bone_ik(int /*argc*/, py_StackRef argv) {
    std::string characterName, limbName;
    double x = 0.0, y = 0.0, z = 0.0, influence = 0.75;
    int64_t frame = -1;
    if (!readStringArg(py_arg(0), &characterName)) return false;
    if (!readStringArg(py_arg(1), &limbName)) return false;
    if (!readFloatArg(py_arg(2), &x)) return false;
    if (!readFloatArg(py_arg(3), &y)) return false;
    if (!readFloatArg(py_arg(4), &z)) return false;
    if (!readFloatArg(py_arg(5), &influence)) return false;
    if (!readIntArg(py_arg(6), &frame)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"solve_3bone_ik\",\"character_name\":" << jsonQuoted(characterName)
        << ",\"limb_name\":" << jsonQuoted(limbName)
        << ",\"x\":" << jsonNum(x)
        << ",\"y\":" << jsonNum(y)
        << ",\"z\":" << jsonNum(z)
        << ",\"influence\":" << jsonNum(influence)
        << ",\"frame\":" << frame << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_smart_bind_rig(int /*argc*/, py_StackRef argv) {
    std::string characterName;
    bool splitParts = true, lockEyeballs = true;
    int64_t smoothPasses = 2;
    if (!readStringArg(py_arg(0), &characterName)) return false;
    if (!readBoolArg(py_arg(1), &splitParts)) return false;
    if (!readBoolArg(py_arg(2), &lockEyeballs)) return false;
    if (!readIntArg(py_arg(3), &smoothPasses)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"smart_bind_rig\",\"character_name\":" << jsonQuoted(characterName)
        << ",\"split_parts\":" << (splitParts ? "true" : "false")
        << ",\"lock_eyeballs\":" << (lockEyeballs ? "true" : "false")
        << ",\"smooth_passes\":" << smoothPasses << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_toggle_facial_rig(int /*argc*/, py_StackRef argv) {
    std::string characterName;
    bool enabled = true;
    double blinkValue = 0.0;
    if (!readStringArg(py_arg(0), &characterName)) return false;
    if (!readBoolArg(py_arg(1), &enabled)) return false;
    if (!readFloatArg(py_arg(2), &blinkValue)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"toggle_facial_rig\",\"character_name\":" << jsonQuoted(characterName)
        << ",\"enabled\":" << (enabled ? "true" : "false")
        << ",\"blink_value\":" << jsonNum(blinkValue) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_rig_hand_fingers(int /*argc*/, py_StackRef argv) {
    std::string characterName;
    int64_t fingerCount = 5;
    bool mirror = true;
    double thumbAngleDeg = 35.0;
    if (!readStringArg(py_arg(0), &characterName)) return false;
    if (!readIntArg(py_arg(1), &fingerCount)) return false;
    if (!readBoolArg(py_arg(2), &mirror)) return false;
    if (!readFloatArg(py_arg(3), &thumbAngleDeg)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"rig_hand_fingers\",\"character_name\":" << jsonQuoted(characterName)
        << ",\"finger_count\":" << fingerCount
        << ",\"mirror\":" << (mirror ? "true" : "false")
        << ",\"thumb_angle_deg\":" << jsonNum(thumbAngleDeg) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_snap_rig_joint(int /*argc*/, py_StackRef argv) {
    std::string characterName, jointName, placement;
    bool snapToCenter = false, mirror = true;
    if (!readStringArg(py_arg(0), &characterName)) return false;
    if (!readStringArg(py_arg(1), &jointName)) return false;
    if (!readStringArg(py_arg(2), &placement)) return false;
    if (!readBoolArg(py_arg(3), &snapToCenter)) return false;
    if (!readBoolArg(py_arg(4), &mirror)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"snap_rig_joint\",\"character_name\":" << jsonQuoted(characterName)
        << ",\"joint_name\":" << jsonQuoted(jointName)
        << ",\"placement\":" << jsonQuoted(placement)
        << ",\"snap_to_center\":" << (snapToCenter ? "true" : "false")
        << ",\"mirror\":" << (mirror ? "true" : "false") << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_calibrate_pose_offset(int /*argc*/, py_StackRef argv) {
    std::string characterName, bodyPart;
    double offsetX = 0.0, offsetY = 0.0, offsetZ = 0.0;
    bool mirror = true;
    if (!readStringArg(py_arg(0), &characterName)) return false;
    if (!readStringArg(py_arg(1), &bodyPart)) return false;
    if (!readFloatArg(py_arg(2), &offsetX)) return false;
    if (!readFloatArg(py_arg(3), &offsetY)) return false;
    if (!readFloatArg(py_arg(4), &offsetZ)) return false;
    if (!readBoolArg(py_arg(5), &mirror)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"calibrate_pose_offset\",\"character_name\":" << jsonQuoted(characterName)
        << ",\"body_part\":" << jsonQuoted(bodyPart)
        << ",\"offset_x\":" << jsonNum(offsetX)
        << ",\"offset_y\":" << jsonNum(offsetY)
        << ",\"offset_z\":" << jsonNum(offsetZ)
        << ",\"mirror\":" << (mirror ? "true" : "false") << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_paint_bone_weight(int /*argc*/, py_StackRef argv) {
    std::string characterName, boneName, brush;
    double cx = 0.0, cy = 0.0, cz = 0.0;
    double radius = 0.15, strength = 0.5, weight = 1.0;
    bool autoNormalize = true, mirror = true;
    if (!readStringArg(py_arg(0), &characterName)) return false;
    if (!readStringArg(py_arg(1), &boneName)) return false;
    if (!readStringArg(py_arg(2), &brush)) return false;
    if (!readFloatArg(py_arg(3), &cx)) return false;
    if (!readFloatArg(py_arg(4), &cy)) return false;
    if (!readFloatArg(py_arg(5), &cz)) return false;
    if (!readFloatArg(py_arg(6), &radius)) return false;
    if (!readFloatArg(py_arg(7), &strength)) return false;
    if (!readFloatArg(py_arg(8), &weight)) return false;
    if (!readBoolArg(py_arg(9), &autoNormalize)) return false;
    if (!readBoolArg(py_arg(10), &mirror)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"paint_bone_weight\",\"character_name\":" << jsonQuoted(characterName)
        << ",\"bone_name\":" << jsonQuoted(boneName)
        << ",\"brush\":" << jsonQuoted(brush)
        << ",\"center_x\":" << jsonNum(cx)
        << ",\"center_y\":" << jsonNum(cy)
        << ",\"center_z\":" << jsonNum(cz)
        << ",\"radius\":" << jsonNum(radius)
        << ",\"strength\":" << jsonNum(strength)
        << ",\"weight\":" << jsonNum(weight)
        << ",\"auto_normalize\":" << (autoNormalize ? "true" : "false")
        << ",\"mirror\":" << (mirror ? "true" : "false") << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_set_weight_heatmap_mode(int /*argc*/, py_StackRef argv) {
    std::string characterName, boneName;
    bool enabled = true;
    if (!readStringArg(py_arg(0), &characterName)) return false;
    if (!readStringArg(py_arg(1), &boneName)) return false;
    if (!readBoolArg(py_arg(2), &enabled)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"set_weight_heatmap_mode\",\"character_name\":" << jsonQuoted(characterName)
        << ",\"bone_name\":" << jsonQuoted(boneName)
        << ",\"enabled\":" << (enabled ? "true" : "false") << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

// Phase D2: Auto-UV Packer, 3D Texture Paint, Mesh Edit Ops, High-to-Low Map Baker, Proportional Edit & Collection Outliner (6 new; 199 -> 205)
static bool dpy_auto_uv_pack(int /*argc*/, py_StackRef argv) {
    std::string objectName;
    int64_t resolution = 1024;
    int64_t padding = 8;
    int64_t preRotateDeg = 90;
    if (!readStringArg(py_arg(0), &objectName)) return false;
    if (!readIntArg(py_arg(1), &resolution)) return false;
    if (!readIntArg(py_arg(2), &padding)) return false;
    if (!readIntArg(py_arg(3), &preRotateDeg)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"auto_uv_pack\",\"object_name\":" << jsonQuoted(objectName)
        << ",\"resolution\":" << resolution
        << ",\"padding\":" << padding
        << ",\"pre_rotate_deg\":" << preRotateDeg << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_paint_texture_3d(int /*argc*/, py_StackRef argv) {
    std::string objectName, brush, colorHex;
    double x = 0.0, y = 0.0, z = 0.0, radius = 0.15, strength = 0.8;
    bool mirror = true;
    if (!readStringArg(py_arg(0), &objectName)) return false;
    if (!readStringArg(py_arg(1), &brush)) return false;
    if (!readStringArg(py_arg(2), &colorHex)) return false;
    if (!readFloatArg(py_arg(3), &x)) return false;
    if (!readFloatArg(py_arg(4), &y)) return false;
    if (!readFloatArg(py_arg(5), &z)) return false;
    if (!readFloatArg(py_arg(6), &radius)) return false;
    if (!readFloatArg(py_arg(7), &strength)) return false;
    if (!readBoolArg(py_arg(8), &mirror)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"paint_texture_3d\",\"object_name\":" << jsonQuoted(objectName)
        << ",\"brush\":" << jsonQuoted(brush)
        << ",\"color_hex\":" << jsonQuoted(colorHex)
        << ",\"x\":" << jsonNum(x)
        << ",\"y\":" << jsonNum(y)
        << ",\"z\":" << jsonNum(z)
        << ",\"radius\":" << jsonNum(radius)
        << ",\"strength\":" << jsonNum(strength)
        << ",\"mirror\":" << (mirror ? "true" : "false") << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_mesh_edit_op(int /*argc*/, py_StackRef argv) {
    std::string objectName, opKind, falloff;
    double amount = 0.1, proportionalRadius = 0.0;
    bool mirror = false;
    if (!readStringArg(py_arg(0), &objectName)) return false;
    if (!readStringArg(py_arg(1), &opKind)) return false;
    if (!readFloatArg(py_arg(2), &amount)) return false;
    if (!readFloatArg(py_arg(3), &proportionalRadius)) return false;
    if (!readStringArg(py_arg(4), &falloff)) return false;
    if (!readBoolArg(py_arg(5), &mirror)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"mesh_edit_op\",\"object_name\":" << jsonQuoted(objectName)
        << ",\"edit_op\":" << jsonQuoted(opKind)
        << ",\"amount\":" << jsonNum(amount)
        << ",\"proportional_radius\":" << jsonNum(proportionalRadius)
        << ",\"falloff\":" << jsonQuoted(falloff)
        << ",\"mirror\":" << (mirror ? "true" : "false") << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_bake_high_to_low(int /*argc*/, py_StackRef argv) {
    std::string highMeshName, lowMeshName;
    int64_t resolution = 512;
    bool bakeNormal = true, bakeAo = true, bakeAlbedo = true;
    if (!readStringArg(py_arg(0), &highMeshName)) return false;
    if (!readStringArg(py_arg(1), &lowMeshName)) return false;
    if (!readIntArg(py_arg(2), &resolution)) return false;
    if (!readBoolArg(py_arg(3), &bakeNormal)) return false;
    if (!readBoolArg(py_arg(4), &bakeAo)) return false;
    if (!readBoolArg(py_arg(5), &bakeAlbedo)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"bake_high_to_low\",\"high_mesh_name\":" << jsonQuoted(highMeshName)
        << ",\"low_mesh_name\":" << jsonQuoted(lowMeshName)
        << ",\"resolution\":" << resolution
        << ",\"bake_normal\":" << (bakeNormal ? "true" : "false")
        << ",\"bake_ao\":" << (bakeAo ? "true" : "false")
        << ",\"bake_albedo\":" << (bakeAlbedo ? "true" : "false") << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_set_proportional_edit(int /*argc*/, py_StackRef argv) {
    bool enabled = true, connectedOnly = false, mirror = false;
    double radius = 0.15;
    std::string falloff;
    if (!readBoolArg(py_arg(0), &enabled)) return false;
    if (!readFloatArg(py_arg(1), &radius)) return false;
    if (!readStringArg(py_arg(2), &falloff)) return false;
    if (!readBoolArg(py_arg(3), &connectedOnly)) return false;
    if (!readBoolArg(py_arg(4), &mirror)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"set_proportional_edit\",\"enabled\":" << (enabled ? "true" : "false")
        << ",\"radius\":" << jsonNum(radius)
        << ",\"falloff\":" << jsonQuoted(falloff)
        << ",\"connected_only\":" << (connectedOnly ? "true" : "false")
        << ",\"mirror\":" << (mirror ? "true" : "false") << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_organize_collection(int /*argc*/, py_StackRef argv) {
    std::string collectionName, objectName;
    bool visible = true, renderEnabled = true;
    if (!readStringArg(py_arg(0), &collectionName)) return false;
    if (!readStringArg(py_arg(1), &objectName)) return false;
    if (!readBoolArg(py_arg(2), &visible)) return false;
    if (!readBoolArg(py_arg(3), &renderEnabled)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"organize_collection\",\"collection_name\":" << jsonQuoted(collectionName)
        << ",\"object_name\":" << jsonQuoted(objectName)
        << ",\"visible\":" << (visible ? "true" : "false")
        << ",\"render_enabled\":" << (renderEnabled ? "true" : "false") << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

// Phase E: Pro Character Modeling & Modifier Engine (8 new; 205 -> 213)
static bool dpy_subdivide_smooth(int /*argc*/, py_StackRef argv) {
    std::string objectName;
    int64_t levels = 2;
    if (!readStringArg(py_arg(0), &objectName)) return false;
    if (!readIntArg(py_arg(1), &levels)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"subdivide_smooth\",\"object_name\":" << jsonQuoted(objectName)
        << ",\"levels\":" << levels << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_add_solidify(int /*argc*/, py_StackRef argv) {
    std::string objectName;
    double thickness = 0.02, offset = 0.0;
    if (!readStringArg(py_arg(0), &objectName)) return false;
    if (!readFloatArg(py_arg(1), &thickness)) return false;
    if (!readFloatArg(py_arg(2), &offset)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"add_solidify\",\"object_name\":" << jsonQuoted(objectName)
        << ",\"thickness\":" << jsonNum(thickness)
        << ",\"offset\":" << jsonNum(offset) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_apply_mirror_weld(int /*argc*/, py_StackRef argv) {
    std::string objectName, axis;
    double mergeThreshold = 0.002;
    if (!readStringArg(py_arg(0), &objectName)) return false;
    if (!readStringArg(py_arg(1), &axis)) return false;
    if (!readFloatArg(py_arg(2), &mergeThreshold)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"apply_mirror_weld\",\"object_name\":" << jsonQuoted(objectName)
        << ",\"axis\":" << jsonQuoted(axis)
        << ",\"merge_threshold\":" << jsonNum(mergeThreshold) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_skin_from_bones(int /*argc*/, py_StackRef argv) {
    std::string name, pointsCsv;
    double smoothness = 0.12;
    int64_t resolution = 36;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readStringArg(py_arg(1), &pointsCsv)) return false;
    if (!readFloatArg(py_arg(2), &smoothness)) return false;
    if (!readIntArg(py_arg(3), &resolution)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"skin_from_bones\",\"name\":" << jsonQuoted(name)
        << ",\"points_csv\":" << jsonQuoted(pointsCsv)
        << ",\"smoothness\":" << jsonNum(smoothness)
        << ",\"resolution\":" << resolution << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), name.c_str());
    return true;
}

static bool dpy_shrinkwrap_to(int /*argc*/, py_StackRef argv) {
    std::string objectName, targetName;
    double offset = 0.008;
    if (!readStringArg(py_arg(0), &objectName)) return false;
    if (!readStringArg(py_arg(1), &targetName)) return false;
    if (!readFloatArg(py_arg(2), &offset)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"shrinkwrap_to\",\"object_name\":" << jsonQuoted(objectName)
        << ",\"target_name\":" << jsonQuoted(targetName)
        << ",\"offset\":" << jsonNum(offset) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_add_curve_tube(int /*argc*/, py_StackRef argv) {
    std::string name, pointsCsv, profile;
    int64_t segments = 16, radialSides = 10;
    bool taper = true;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readStringArg(py_arg(1), &pointsCsv)) return false;
    if (!readIntArg(py_arg(2), &segments)) return false;
    if (!readIntArg(py_arg(3), &radialSides)) return false;
    if (!readBoolArg(py_arg(4), &taper)) return false;
    if (!readStringArg(py_arg(5), &profile)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"add_curve_tube\",\"name\":" << jsonQuoted(name)
        << ",\"points_csv\":" << jsonQuoted(pointsCsv)
        << ",\"segments\":" << segments
        << ",\"radial_sides\":" << radialSides
        << ",\"taper\":" << (taper ? "true" : "false")
        << ",\"profile\":" << jsonQuoted(profile) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), name.c_str());
    return true;
}

static bool dpy_boolean_remesh(int /*argc*/, py_StackRef argv) {
    std::string targetName, cutterName, mode;
    double smoothK = 0.05;
    int64_t resolution = 40;
    if (!readStringArg(py_arg(0), &targetName)) return false;
    if (!readStringArg(py_arg(1), &cutterName)) return false;
    if (!readStringArg(py_arg(2), &mode)) return false;
    if (!readFloatArg(py_arg(3), &smoothK)) return false;
    if (!readIntArg(py_arg(4), &resolution)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"boolean_remesh\",\"target_name\":" << jsonQuoted(targetName)
        << ",\"cutter_name\":" << jsonQuoted(cutterName)
        << ",\"mode\":" << jsonQuoted(mode)
        << ",\"smooth_k\":" << jsonNum(smoothK)
        << ",\"resolution\":" << resolution << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_deform_and_clean(int /*argc*/, py_StackRef argv) {
    std::string objectName, deformType, axis, subOp;
    double amount = 0.0, smoothingAngleDeg = 60.0;
    if (!readStringArg(py_arg(0), &objectName)) return false;
    if (!readStringArg(py_arg(1), &deformType)) return false;
    if (!readFloatArg(py_arg(2), &amount)) return false;
    if (!readStringArg(py_arg(3), &axis)) return false;
    if (!readFloatArg(py_arg(4), &smoothingAngleDeg)) return false;
    if (!readStringArg(py_arg(5), &subOp)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"deform_and_clean\",\"object_name\":" << jsonQuoted(objectName)
        << ",\"deform_type\":" << jsonQuoted(deformType)
        << ",\"amount\":" << jsonNum(amount)
        << ",\"axis\":" << jsonQuoted(axis)
        << ",\"smoothing_angle_deg\":" << jsonNum(smoothingAngleDeg)
        << ",\"sub_op\":" << jsonQuoted(subOp) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_set_timeline_duration(int /*argc*/, py_StackRef argv) {
    double seconds = 30.0;
    int64_t fps = 30;
    if (!readFloatArg(py_arg(0), &seconds)) return false;
    if (!readIntArg(py_arg(1), &fps)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"set_timeline_duration\",\"seconds\":" << jsonNum(seconds)
        << ",\"fps\":" << fps << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_optimize_mesh_lod(int /*argc*/, py_StackRef argv) {
    std::string objectName;
    int64_t targetTris = 60000;
    if (!readStringArg(py_arg(0), &objectName)) return false;
    if (!readIntArg(py_arg(1), &targetTris)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"optimize_mesh_lod\",\"object_name\":" << jsonQuoted(objectName)
        << ",\"target_tris\":" << targetTris << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_import_large_scene(int /*argc*/, py_StackRef argv) {
    std::string filePath;
    std::string preset;
    double lodDistance = 80.0;
    double farCull = 400.0;
    bool dedupTextures = true;
    if (!readStringArg(py_arg(0), &filePath)) return false;
    if (!readStringArg(py_arg(1), &preset)) return false;
    if (!readFloatArg(py_arg(2), &lodDistance)) return false;
    if (!readFloatArg(py_arg(3), &farCull)) return false;
    if (!readBoolArg(py_arg(4), &dedupTextures)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"import_large_scene\",\"file_path\":" << jsonQuoted(filePath)
        << ",\"preset\":" << jsonQuoted(preset)
        << ",\"lod_distance\":" << jsonNum(lodDistance)
        << ",\"far_cull\":" << jsonNum(farCull)
        << ",\"dedup_textures\":" << (dedupTextures ? "true" : "false") << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_set_scene_lod(int /*argc*/, py_StackRef argv) {
    std::string layerName;
    double lodDistance = 80.0;
    double farCull = 400.0;
    bool enabled = true;
    if (!readStringArg(py_arg(0), &layerName)) return false;
    if (!readFloatArg(py_arg(1), &lodDistance)) return false;
    if (!readFloatArg(py_arg(2), &farCull)) return false;
    if (!readBoolArg(py_arg(3), &enabled)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"set_scene_lod\",\"layer_name\":" << jsonQuoted(layerName)
        << ",\"lod_distance\":" << jsonNum(lodDistance)
        << ",\"far_cull\":" << jsonNum(farCull)
        << ",\"enabled\":" << (enabled ? "true" : "false") << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_set_cloth_v2_solver(int /*argc*/, py_StackRef argv) {
    std::string objectName;
    bool ccdFilter = true;
    bool andersonAccel = true;
    bool adaptiveIters = true;
    int64_t minIters = 5;
    int64_t maxIters = 20;
    int64_t layer = 0;
    if (!readStringArg(py_arg(0), &objectName)) return false;
    if (!readBoolArg(py_arg(1), &ccdFilter)) return false;
    if (!readBoolArg(py_arg(2), &andersonAccel)) return false;
    if (!readBoolArg(py_arg(3), &adaptiveIters)) return false;
    if (!readIntArg(py_arg(4), &minIters)) return false;
    if (!readIntArg(py_arg(5), &maxIters)) return false;
    if (!readIntArg(py_arg(6), &layer)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"set_cloth_v2_solver\",\"object_name\":" << jsonQuoted(objectName)
        << ",\"ccd_filter\":" << (ccdFilter ? "true" : "false")
        << ",\"anderson_accel\":" << (andersonAccel ? "true" : "false")
        << ",\"adaptive_iters\":" << (adaptiveIters ? "true" : "false")
        << ",\"min_iters\":" << minIters
        << ",\"max_iters\":" << maxIters
        << ",\"layer\":" << layer << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_add_cloth_seam_or_softbody(int /*argc*/, py_StackRef argv) {
    std::string objectName;
    std::string mode = "softbody";
    double stiffness = 0.8;
    double plasticity = 0.0;
    if (!readStringArg(py_arg(0), &objectName)) return false;
    if (!readStringArg(py_arg(1), &mode)) return false;
    if (!readFloatArg(py_arg(2), &stiffness)) return false;
    if (!readFloatArg(py_arg(3), &plasticity)) return false;

    std::vector<int64_t> flatSeams;
    py_Ref seamRef = py_arg(4);
    if (!py_isnone(seamRef)) {
        int outerLen = 0;
        bool outerIsTuple = false;
        if (!readSeqLength(seamRef, &outerLen, &outerIsTuple)) return false;
        for (int i = 0; i < outerLen; ++i) {
            py_Ref item = getSeqItem(seamRef, outerIsTuple, i);
            if (py_islist(item) || py_istuple(item)) {
                int innerLen = 0;
                bool innerIsTuple = false;
                if (!readSeqLength(item, &innerLen, &innerIsTuple)) return false;
                if (innerLen >= 2) {
                    int64_t u = 0, v = 0;
                    if (!readIntArg(getSeqItem(item, innerIsTuple, 0), &u)) return false;
                    if (!readIntArg(getSeqItem(item, innerIsTuple, 1), &v)) return false;
                    flatSeams.push_back(u);
                    flatSeams.push_back(v);
                }
            } else {
                int64_t idxVal = 0;
                if (!readIntArg(item, &idxVal)) return false;
                flatSeams.push_back(idxVal);
            }
        }
    }

    std::ostringstream oss;
    oss << "{\"op\":\"add_cloth_seam_or_softbody\",\"object_name\":" << jsonQuoted(objectName)
        << ",\"mode\":" << jsonQuoted(mode)
        << ",\"stiffness\":" << jsonNum(stiffness)
        << ",\"plasticity\":" << jsonNum(plasticity)
        << ",\"seam_pairs\":[";
    for (size_t i = 0; i < flatSeams.size(); ++i) {
        if (i > 0) oss << ",";
        oss << flatSeams[i];
    }
    oss << "]}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_export_uv_paint_kit(int /*argc*/, py_StackRef argv) {
    std::string objectName;
    int64_t resolution = 1024;
    int64_t gutterPx = 4;
    if (!readStringArg(py_arg(0), &objectName)) return false;
    if (!readIntArg(py_arg(1), &resolution)) return false;
    if (!readIntArg(py_arg(2), &gutterPx)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"export_uv_paint_kit\",\"object_name\":" << jsonQuoted(objectName)
        << ",\"resolution\":" << resolution
        << ",\"gutter_px\":" << gutterPx << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_generate_pbr_from_albedo(int /*argc*/, py_StackRef argv) {
    std::string objectName;
    double bumpStrength = 1.2;
    double roughnessBias = 0.5;
    if (!readStringArg(py_arg(0), &objectName)) return false;
    if (!readFloatArg(py_arg(1), &bumpStrength)) return false;
    if (!readFloatArg(py_arg(2), &roughnessBias)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"generate_pbr_from_albedo\",\"object_name\":" << jsonQuoted(objectName)
        << ",\"bump_strength\":" << jsonNum(bumpStrength)
        << ",\"roughness_bias\":" << jsonNum(roughnessBias) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_set_material_flipbook_and_cutout(int /*argc*/, py_StackRef argv) {
    std::string objectName;
    int64_t rows = 1;
    int64_t cols = 1;
    double fps = 12.0;
    std::string loopMode = "LOOP";
    bool alphaCutout = false;
    double alphaCutoff = 0.5;
    bool doubleSided = false;
    double emissiveIntensity = 0.0;
    if (!readStringArg(py_arg(0), &objectName)) return false;
    if (!readIntArg(py_arg(1), &rows)) return false;
    if (!readIntArg(py_arg(2), &cols)) return false;
    if (!readFloatArg(py_arg(3), &fps)) return false;
    if (!readStringArg(py_arg(4), &loopMode)) return false;
    if (!readBoolArg(py_arg(5), &alphaCutout)) return false;
    if (!readFloatArg(py_arg(6), &alphaCutoff)) return false;
    if (!readBoolArg(py_arg(7), &doubleSided)) return false;
    if (!readFloatArg(py_arg(8), &emissiveIntensity)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"set_material_flipbook_and_cutout\",\"object_name\":" << jsonQuoted(objectName)
        << ",\"rows\":" << rows
        << ",\"cols\":" << cols
        << ",\"fps\":" << jsonNum(fps)
        << ",\"loop_mode\":" << jsonQuoted(loopMode)
        << ",\"alpha_cutout\":" << (alphaCutout ? "true" : "false")
        << ",\"alpha_cutoff\":" << jsonNum(alphaCutoff)
        << ",\"double_sided\":" << (doubleSided ? "true" : "false")
        << ",\"emissive_intensity\":" << jsonNum(emissiveIntensity) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_import_audio_and_lipsync(int /*argc*/, py_StackRef argv) {
    std::string characterName;
    std::string audioUri;
    int64_t startFrame = 0;
    double sensitivity = 1.0;
    if (!readStringArg(py_arg(0), &characterName)) return false;
    if (!readStringArg(py_arg(1), &audioUri)) return false;
    if (!readIntArg(py_arg(2), &startFrame)) return false;
    if (!readFloatArg(py_arg(3), &sensitivity)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"import_audio_and_lipsync\",\"character_name\":" << jsonQuoted(characterName)
        << ",\"audio_uri\":" << jsonQuoted(audioUri)
        << ",\"start_frame\":" << startFrame
        << ",\"sensitivity\":" << jsonNum(sensitivity) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_set_keyframe_curve(int /*argc*/, py_StackRef argv) {
    std::string objectName;
    int64_t frame = 0;
    std::string easing = "ease_in_out";
    double outX = 0.42;
    double outY = 0.0;
    double inX = 0.58;
    double inY = 1.0;
    if (!readStringArg(py_arg(0), &objectName)) return false;
    if (!readIntArg(py_arg(1), &frame)) return false;
    if (!readStringArg(py_arg(2), &easing)) return false;
    if (!readFloatArg(py_arg(3), &outX)) return false;
    if (!readFloatArg(py_arg(4), &outY)) return false;
    if (!readFloatArg(py_arg(5), &inX)) return false;
    if (!readFloatArg(py_arg(6), &inY)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"set_keyframe_curve\",\"object_name\":" << jsonQuoted(objectName)
        << ",\"frame\":" << frame
        << ",\"easing\":" << jsonQuoted(easing)
        << ",\"out_x\":" << jsonNum(outX)
        << ",\"out_y\":" << jsonNum(outY)
        << ",\"in_x\":" << jsonNum(inX)
        << ",\"in_y\":" << jsonNum(inY) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_set_onion_skinning(int /*argc*/, py_StackRef argv) {
    bool enabled = true;
    int64_t prevFrames = 2;
    int64_t nextFrames = 2;
    double opacity = 0.3;
    if (!readBoolArg(py_arg(0), &enabled)) return false;
    if (!readIntArg(py_arg(1), &prevFrames)) return false;
    if (!readIntArg(py_arg(2), &nextFrames)) return false;
    if (!readFloatArg(py_arg(3), &opacity)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"set_onion_skinning\",\"enabled\":" << (enabled ? "true" : "false")
        << ",\"prev_frames\":" << prevFrames
        << ",\"next_frames\":" << nextFrames
        << ",\"opacity\":" << jsonNum(opacity) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_add_vfx_particle_emitter(int /*argc*/, py_StackRef argv) {
    std::string name;
    std::string preset = "fire";
    double x = 0.0;
    double y = 0.0;
    double z = 0.0;
    int64_t count = 400;
    double scale = 1.0;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readStringArg(py_arg(1), &preset)) return false;
    if (!readFloatArg(py_arg(2), &x)) return false;
    if (!readFloatArg(py_arg(3), &y)) return false;
    if (!readFloatArg(py_arg(4), &z)) return false;
    if (!readIntArg(py_arg(5), &count)) return false;
    if (!readFloatArg(py_arg(6), &scale)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"add_vfx_particle_emitter\",\"name\":" << jsonQuoted(name)
        << ",\"preset\":" << jsonQuoted(preset)
        << ",\"x\":" << jsonNum(x)
        << ",\"y\":" << jsonNum(y)
        << ",\"z\":" << jsonNum(z)
        << ",\"count\":" << count
        << ",\"scale\":" << jsonNum(scale) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

// ---------- Compact High-Level Recipe Helpers (5 new ops; 226 -> 231) ----------

static bool dpy_setup_stage(int /*argc*/, py_StackRef argv) {
    std::string sky = "NIGHT_MOON", aspect = "16:9", fogColor = "#1E3A4C", keyLightColor;
    double seconds = 5.0, fogDensity = 0.0, fogHeight = 6.0, bloom = 0.0, vignette = 0.0;
    double exposure = 0.0, contrast = 1.0, saturation = 1.0, temperature = 0.0, keyLightIntensity = 1.0;
    int64_t fps = 30;
    bool clear = true;
    if (!readStringArg(py_arg(0), &sky)) return false;
    if (!readFloatArg(py_arg(1), &seconds)) return false;
    if (!readIntArg(py_arg(2), &fps)) return false;
    if (!readStringArg(py_arg(3), &aspect)) return false;
    if (!readFloatArg(py_arg(4), &fogDensity)) return false;
    if (!readFloatArg(py_arg(5), &fogHeight)) return false;
    if (!readStringArg(py_arg(6), &fogColor)) return false;
    if (!readFloatArg(py_arg(7), &bloom)) return false;
    if (!readFloatArg(py_arg(8), &vignette)) return false;
    if (!readFloatArg(py_arg(9), &exposure)) return false;
    if (!readFloatArg(py_arg(10), &contrast)) return false;
    if (!readFloatArg(py_arg(11), &saturation)) return false;
    if (!readFloatArg(py_arg(12), &temperature)) return false;
    if (!readStringArg(py_arg(13), &keyLightColor)) return false;
    if (!readFloatArg(py_arg(14), &keyLightIntensity)) return false;
    if (!readBoolArg(py_arg(15), &clear)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"setup_stage\",\"sky\":" << jsonQuoted(sky)
        << ",\"seconds\":" << jsonNum(seconds)
        << ",\"fps\":" << fps
        << ",\"aspect\":" << jsonQuoted(aspect)
        << ",\"fog_density\":" << jsonNum(fogDensity)
        << ",\"fog_height\":" << jsonNum(fogHeight)
        << ",\"fog_color\":" << jsonQuoted(fogColor)
        << ",\"bloom\":" << jsonNum(bloom)
        << ",\"vignette\":" << jsonNum(vignette)
        << ",\"exposure\":" << jsonNum(exposure)
        << ",\"contrast\":" << jsonNum(contrast)
        << ",\"saturation\":" << jsonNum(saturation)
        << ",\"temperature\":" << jsonNum(temperature)
        << ",\"key_light_color\":" << jsonQuoted(keyLightColor)
        << ",\"key_light_intensity\":" << jsonNum(keyLightIntensity)
        << ",\"clear\":" << (clear ? "true" : "false") << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newnone(py_retval());
    return true;
}

static bool dpy_add_part(int /*argc*/, py_StackRef argv) {
    std::string name, kind = "cube", color = "#94A3B8", emissionColor, parent;
    double px = 0.0, py = 0.5, pz = 0.0;
    double sx = 1.0, sy = 1.0, sz = 1.0;
    double rx = 0.0, ry = 0.0, rz = 0.0;
    double metallic = 0.0, roughness = 0.5, emission = 0.0, facet = 0.0;
    bool mirrorX = false;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readStringArg(py_arg(1), &kind)) return false;
    if (!readVec3Arg(py_arg(2), &px, &py, &pz)) return false;
    if (!readVec3Arg(py_arg(3), &sx, &sy, &sz)) return false;
    if (!readVec3Arg(py_arg(4), &rx, &ry, &rz)) return false;
    if (!readStringArg(py_arg(5), &color)) return false;
    if (!readFloatArg(py_arg(6), &metallic)) return false;
    if (!readFloatArg(py_arg(7), &roughness)) return false;
    if (!readFloatArg(py_arg(8), &emission)) return false;
    if (!readStringArg(py_arg(9), &emissionColor)) return false;
    if (!readFloatArg(py_arg(10), &facet)) return false;
    bool ground = false;
    double emissive = 0.0;
    if (!readBoolArg(py_arg(11), &mirrorX)) return false;
    if (!readStringArg(py_arg(12), &parent)) return false;
    if (!readBoolArg(py_arg(13), &ground)) return false;
    if (!readFloatArg(py_arg(14), &emissive)) return false;
    if (emissive > emission) emission = emissive;

    std::ostringstream oss;
    oss << "{\"op\":\"add_part\",\"name\":" << jsonQuoted(name)
        << ",\"kind\":" << jsonQuoted(kind)
        << ",\"px\":" << jsonNum(px) << ",\"py\":" << jsonNum(py) << ",\"pz\":" << jsonNum(pz)
        << ",\"sx\":" << jsonNum(sx) << ",\"sy\":" << jsonNum(sy) << ",\"sz\":" << jsonNum(sz)
        << ",\"rx\":" << jsonNum(rx) << ",\"ry\":" << jsonNum(ry) << ",\"rz\":" << jsonNum(rz)
        << ",\"color\":" << jsonQuoted(color)
        << ",\"metallic\":" << jsonNum(metallic)
        << ",\"roughness\":" << jsonNum(roughness)
        << ",\"emission\":" << jsonNum(emission)
        << ",\"emission_color\":" << jsonQuoted(emissionColor)
        << ",\"facet\":" << jsonNum(facet)
        << ",\"mirror_x\":" << (mirrorX ? "true" : "false")
        << ",\"parent\":" << jsonQuoted(parent)
        << ",\"ground\":" << (ground ? "true" : "false") << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), name.c_str());
    return true;
}

static bool dpy_add_batch_parts(int /*argc*/, py_StackRef argv) {
    std::string prefix = "Part", specs, kind = "cube";
    double facet = 0.0, metallic = 0.0, roughness = 0.6;
    if (!readStringArg(py_arg(0), &prefix)) return false;
    if (!readBatchSpecsArg(py_arg(1), &specs)) return false;
    if (!readStringArg(py_arg(2), &kind)) return false;
    if (!readFloatArg(py_arg(3), &facet)) return false;
    if (!readFloatArg(py_arg(4), &metallic)) return false;
    if (!readFloatArg(py_arg(5), &roughness)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"add_batch_parts\",\"prefix\":" << jsonQuoted(prefix)
        << ",\"specs\":" << jsonQuoted(specs)
        << ",\"kind\":" << jsonQuoted(kind)
        << ",\"facet\":" << jsonNum(facet)
        << ",\"metallic\":" << jsonNum(metallic)
        << ",\"roughness\":" << jsonNum(roughness) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), prefix.c_str());
    return true;
}

static bool dpy_add_styled_row(int /*argc*/, py_StackRef argv) {
    std::string prefix = "Row", kind = "cube", color = "#94A3B8";
    int64_t count = 5;
    double stx = 0.0, sty = 0.5, stz = 0.0;
    double spx = 1.0, spy = 0.0, spz = 0.0;
    double sx = 1.0, sy = 1.0, sz = 1.0;
    double rx = 0.0, ry = 0.0, rz = 0.0;
    double metallic = 0.0, roughness = 0.5, jitter = 0.0, scaleVar = 0.0, rotVar = 0.0;
    int64_t seed = 42;
    if (!readStringArg(py_arg(0), &prefix)) return false;
    if (!readIntArg(py_arg(1), &count)) return false;
    if (!readVec3Arg(py_arg(2), &stx, &sty, &stz)) return false;
    if (!readVec3Arg(py_arg(3), &spx, &spy, &spz)) return false;
    if (!readStringArg(py_arg(4), &kind)) return false;
    if (!readVec3Arg(py_arg(5), &sx, &sy, &sz)) return false;
    if (!readVec3Arg(py_arg(6), &rx, &ry, &rz)) return false;
    if (!readStringArg(py_arg(7), &color)) return false;
    if (!readFloatArg(py_arg(8), &metallic)) return false;
    if (!readFloatArg(py_arg(9), &roughness)) return false;
    if (!readFloatArg(py_arg(10), &jitter)) return false;
    if (!readFloatArg(py_arg(11), &scaleVar)) return false;
    if (!readFloatArg(py_arg(12), &rotVar)) return false;
    if (!readIntArg(py_arg(13), &seed)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"add_styled_row\",\"prefix\":" << jsonQuoted(prefix)
        << ",\"count\":" << count
        << ",\"start_x\":" << jsonNum(stx) << ",\"start_y\":" << jsonNum(sty) << ",\"start_z\":" << jsonNum(stz)
        << ",\"step_x\":" << jsonNum(spx) << ",\"step_y\":" << jsonNum(spy) << ",\"step_z\":" << jsonNum(spz)
        << ",\"kind\":" << jsonQuoted(kind)
        << ",\"sx\":" << jsonNum(sx) << ",\"sy\":" << jsonNum(sy) << ",\"sz\":" << jsonNum(sz)
        << ",\"rx\":" << jsonNum(rx) << ",\"ry\":" << jsonNum(ry) << ",\"rz\":" << jsonNum(rz)
        << ",\"color\":" << jsonQuoted(color)
        << ",\"metallic\":" << jsonNum(metallic)
        << ",\"roughness\":" << jsonNum(roughness)
        << ",\"jitter\":" << jsonNum(jitter)
        << ",\"scale_var\":" << jsonNum(scaleVar)
        << ",\"rot_var\":" << jsonNum(rotVar)
        << ",\"seed\":" << seed << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), prefix.c_str());
    return true;
}

static bool dpy_add_camera_move(int /*argc*/, py_StackRef argv) {
    std::string name = "Shot_Cam", target, easing = "EASE_IN_OUT";
    double sx = 0.0, sy = 2.2, sz = 7.0;
    double ex = 0.0, ey = 2.2, ez = 5.5;
    int64_t startFrame = 0, endFrame = 90, blendFrames = 0;
    double fov = 44.0;
    bool makeActive = true;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readVec3Arg(py_arg(1), &sx, &sy, &sz)) return false;
    if (!readVec3Arg(py_arg(2), &ex, &ey, &ez)) return false;
    if (!readStringArg(py_arg(3), &target)) return false;
    if (!readIntArg(py_arg(4), &startFrame)) return false;
    if (!readIntArg(py_arg(5), &endFrame)) return false;
    if (!readFloatArg(py_arg(6), &fov)) return false;
    if (!readStringArg(py_arg(7), &easing)) return false;
    if (!readIntArg(py_arg(8), &blendFrames)) return false;
    if (!readBoolArg(py_arg(9), &makeActive)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"add_camera_move\",\"name\":" << jsonQuoted(name)
        << ",\"sx\":" << jsonNum(sx) << ",\"sy\":" << jsonNum(sy) << ",\"sz\":" << jsonNum(sz)
        << ",\"ex\":" << jsonNum(ex) << ",\"ey\":" << jsonNum(ey) << ",\"ez\":" << jsonNum(ez)
        << ",\"target\":" << jsonQuoted(target)
        << ",\"start_frame\":" << startFrame
        << ",\"end_frame\":" << endFrame
        << ",\"fov\":" << jsonNum(fov)
        << ",\"easing\":" << jsonQuoted(easing)
        << ",\"blend_frames\":" << blendFrames
        << ",\"make_active\":" << (makeActive ? "true" : "false") << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), name.c_str());
    return true;
}

static bool dpy_audit_scene(int /*argc*/, py_StackRef argv) {
    double groundTol = 0.05;
    int64_t maxLights = 8;
    bool autoFixFloating = false;
    bool fixFlatRoughness = false;
    std::string directive;
    if (!readFloatArg(py_arg(0), &groundTol)) return false;
    if (!readIntArg(py_arg(1), &maxLights)) return false;
    if (!readBoolArg(py_arg(2), &autoFixFloating)) return false;
    if (!readBoolArg(py_arg(3), &fixFlatRoughness)) return false;
    if (!readStringArg(py_arg(4), &directive)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"audit_scene\",\"ground_tol\":" << jsonNum(groundTol)
        << ",\"max_lights\":" << maxLights
        << ",\"auto_fix_floating\":" << (autoFixFloating ? "true" : "false")
        << ",\"fix_flat_roughness\":" << (fixFlatRoughness ? "true" : "false");
    if (!directive.empty()) {
        oss << ",\"directive\":\"" << jsonEscape(directive) << "\"";
    }
    oss << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), "{\"meshes\":0,\"tris\":0,\"lights\":0,\"light_overflow\":false,\"floating\":[],\"elevated\":[],\"overlaps\":[],\"z_fighting\":[],\"auto_fixed\":0,\"roughness_fixed\":0}");
    return true;
}

static bool dpy_animate_prop_loop(int /*argc*/, py_StackRef argv) {
    std::string name, mode = "spin", axis = "y";
    double amplitude = 0.35, speed = 1.0, cycles = 2.0;
    int64_t startFrame = 0, endFrame = 120;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readStringArg(py_arg(1), &mode)) return false;
    if (!readStringArg(py_arg(2), &axis)) return false;
    if (!readFloatArg(py_arg(3), &amplitude)) return false;
    if (!readFloatArg(py_arg(4), &speed)) return false;
    if (!readIntArg(py_arg(5), &startFrame)) return false;
    if (!readIntArg(py_arg(6), &endFrame)) return false;
    if (!readFloatArg(py_arg(7), &cycles)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"animate_prop_loop\",\"name\":" << jsonQuoted(name)
        << ",\"mode\":" << jsonQuoted(mode)
        << ",\"axis\":" << jsonQuoted(axis)
        << ",\"amplitude\":" << jsonNum(amplitude)
        << ",\"speed\":" << jsonNum(speed)
        << ",\"start_frame\":" << startFrame
        << ",\"end_frame\":" << endFrame
        << ",\"cycles\":" << jsonNum(cycles) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), name.c_str());
    return true;
}

static bool dpy_setup_turntable(int /*argc*/, py_StackRef argv) {
    std::string name = "Turntable_Cam", target;
    double radius = 6.0, height = 2.2, startAngleDeg = 0.0, sweepDeg = 360.0, fov = 44.0;
    int64_t startFrame = 0, endFrame = 120;
    bool makeActive = true;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readStringArg(py_arg(1), &target)) return false;
    if (!readFloatArg(py_arg(2), &radius)) return false;
    if (!readFloatArg(py_arg(3), &height)) return false;
    if (!readIntArg(py_arg(4), &startFrame)) return false;
    if (!readIntArg(py_arg(5), &endFrame)) return false;
    if (!readFloatArg(py_arg(6), &startAngleDeg)) return false;
    if (!readFloatArg(py_arg(7), &sweepDeg)) return false;
    if (!readFloatArg(py_arg(8), &fov)) return false;
    if (!readBoolArg(py_arg(9), &makeActive)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"setup_turntable\",\"name\":" << jsonQuoted(name)
        << ",\"target\":" << jsonQuoted(target)
        << ",\"radius\":" << jsonNum(radius)
        << ",\"height\":" << jsonNum(height)
        << ",\"start_frame\":" << startFrame
        << ",\"end_frame\":" << endFrame
        << ",\"start_angle_deg\":" << jsonNum(startAngleDeg)
        << ",\"sweep_deg\":" << jsonNum(sweepDeg)
        << ",\"fov\":" << jsonNum(fov)
        << ",\"make_active\":" << (makeActive ? "true" : "false") << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), name.c_str());
    return true;
}

static bool dpy_prepare_game_ready(int /*argc*/, py_StackRef argv) {
    std::string name;
    int64_t targetTris = 40000, uvRes = 1024;
    double targetHeight = 0.0;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readIntArg(py_arg(1), &targetTris)) return false;
    if (!readIntArg(py_arg(2), &uvRes)) return false;
    if (!readFloatArg(py_arg(3), &targetHeight)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"prepare_game_ready\",\"name\":" << jsonQuoted(name)
        << ",\"target_tris\":" << targetTris
        << ",\"uv_res\":" << uvRes
        << ",\"target_height\":" << jsonNum(targetHeight) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), name.c_str());
    return true;
}

static bool dpy_place_relative(int /*argc*/, py_StackRef argv) {
    std::string child, target, relation = "on_top";
    double gap = 0.0, offsetX = 0.0, offsetZ = 0.0;
    bool faceTarget = false;
    if (!readStringArg(py_arg(0), &child)) return false;
    if (!readStringArg(py_arg(1), &target)) return false;
    if (!readStringArg(py_arg(2), &relation)) return false;
    if (!readFloatArg(py_arg(3), &gap)) return false;
    if (!readFloatArg(py_arg(4), &offsetX)) return false;
    if (!readFloatArg(py_arg(5), &offsetZ)) return false;
    if (!readBoolArg(py_arg(6), &faceTarget)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"place_relative\",\"child\":" << jsonQuoted(child)
        << ",\"target\":" << jsonQuoted(target)
        << ",\"relation\":" << jsonQuoted(relation)
        << ",\"gap\":" << jsonNum(gap)
        << ",\"offset_x\":" << jsonNum(offsetX)
        << ",\"offset_z\":" << jsonNum(offsetZ)
        << ",\"face_target\":" << (faceTarget ? "true" : "false") << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), child.c_str());
    return true;
}

static bool dpy_frame_camera(int /*argc*/, py_StackRef argv) {
    std::string name = "Frame_Cam", target;
    double angleDeg = 30.0, elevationDeg = 18.0, fill = 0.65, fov = 44.0;
    bool makeActive = true;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readStringArg(py_arg(1), &target)) return false;
    if (!readFloatArg(py_arg(2), &angleDeg)) return false;
    if (!readFloatArg(py_arg(3), &elevationDeg)) return false;
    if (!readFloatArg(py_arg(4), &fill)) return false;
    if (!readFloatArg(py_arg(5), &fov)) return false;
    if (!readBoolArg(py_arg(6), &makeActive)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"frame_camera\",\"name\":" << jsonQuoted(name)
        << ",\"target\":" << jsonQuoted(target)
        << ",\"angle_deg\":" << jsonNum(angleDeg)
        << ",\"elevation_deg\":" << jsonNum(elevationDeg)
        << ",\"fill\":" << jsonNum(fill)
        << ",\"fov\":" << jsonNum(fov)
        << ",\"make_active\":" << (makeActive ? "true" : "false") << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), name.c_str());
    return true;
}

static bool dpy_add_radial_ring(int /*argc*/, py_StackRef argv) {
    std::string prefix = "Ring", kind = "cube", color = "#94A3B8";
    int64_t count = 8;
    double cx = 0.0, cy = 0.5, cz = 0.0, radius = 3.0;
    double sx = 0.5, sy = 1.0, sz = 0.5, metallic = 0.0, roughness = 0.5;
    double startAngleDeg = 0.0, sweepDeg = 360.0;
    bool faceCenter = true;
    if (!readStringArg(py_arg(0), &prefix)) return false;
    if (!readIntArg(py_arg(1), &count)) return false;
    if (!readVec3Arg(py_arg(2), &cx, &cy, &cz)) return false;
    if (!readFloatArg(py_arg(3), &radius)) return false;
    if (!readStringArg(py_arg(4), &kind)) return false;
    if (!readVec3Arg(py_arg(5), &sx, &sy, &sz)) return false;
    if (!readStringArg(py_arg(6), &color)) return false;
    if (!readFloatArg(py_arg(7), &metallic)) return false;
    if (!readFloatArg(py_arg(8), &roughness)) return false;
    if (!readBoolArg(py_arg(9), &faceCenter)) return false;
    if (!readFloatArg(py_arg(10), &startAngleDeg)) return false;
    if (!readFloatArg(py_arg(11), &sweepDeg)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"add_radial_ring\",\"prefix\":" << jsonQuoted(prefix)
        << ",\"count\":" << count
        << ",\"cx\":" << jsonNum(cx) << ",\"cy\":" << jsonNum(cy) << ",\"cz\":" << jsonNum(cz)
        << ",\"radius\":" << jsonNum(radius)
        << ",\"kind\":" << jsonQuoted(kind)
        << ",\"sx\":" << jsonNum(sx) << ",\"sy\":" << jsonNum(sy) << ",\"sz\":" << jsonNum(sz)
        << ",\"color\":" << jsonQuoted(color)
        << ",\"metallic\":" << jsonNum(metallic)
        << ",\"roughness\":" << jsonNum(roughness)
        << ",\"face_center\":" << (faceCenter ? "true" : "false")
        << ",\"start_angle_deg\":" << jsonNum(startAngleDeg)
        << ",\"sweep_deg\":" << jsonNum(sweepDeg) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), prefix.c_str());
    return true;
}

static bool dpy_add_lighting_rig(int /*argc*/, py_StackRef argv) {
    std::string preset = "STUDIO_3PT", target;
    std::string keyColor = "#FFF5E4", fillColor = "#B9D8FF", rimColor = "#FFE4B5";
    double radius = 6.0, height = 4.0, keyI = 1.2, fillI = 0.45, rimI = 0.6;
    if (!readStringArg(py_arg(0), &preset)) return false;
    if (!readStringArg(py_arg(1), &target)) return false;
    if (!readFloatArg(py_arg(2), &radius)) return false;
    if (!readFloatArg(py_arg(3), &height)) return false;
    if (!readFloatArg(py_arg(4), &keyI)) return false;
    if (!readFloatArg(py_arg(5), &fillI)) return false;
    if (!readFloatArg(py_arg(6), &rimI)) return false;
    if (!readStringArg(py_arg(7), &keyColor)) return false;
    if (!readStringArg(py_arg(8), &fillColor)) return false;
    if (!readStringArg(py_arg(9), &rimColor)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"add_lighting_rig\",\"preset\":" << jsonQuoted(preset)
        << ",\"target\":" << jsonQuoted(target)
        << ",\"radius\":" << jsonNum(radius)
        << ",\"height\":" << jsonNum(height)
        << ",\"key_intensity\":" << jsonNum(keyI)
        << ",\"fill_intensity\":" << jsonNum(fillI)
        << ",\"rim_intensity\":" << jsonNum(rimI)
        << ",\"key_color\":" << jsonQuoted(keyColor)
        << ",\"fill_color\":" << jsonQuoted(fillColor)
        << ",\"rim_color\":" << jsonQuoted(rimColor) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), preset.c_str());
    return true;
}

static bool dpy_add_arch_or_frame(int /*argc*/, py_StackRef argv) {
    std::string prefix = "Arch", color = "#CBD5E1";
    double width = 3.0, height = 3.2, depth = 0.4, thickness = 0.35;
    double px = 0.0, py = 0.0, pz = 0.0, rotY = 0.0, roughness = 0.6;
    int64_t archSegs = 0;
    if (!readStringArg(py_arg(0), &prefix)) return false;
    if (!readFloatArg(py_arg(1), &width)) return false;
    if (!readFloatArg(py_arg(2), &height)) return false;
    if (!readFloatArg(py_arg(3), &depth)) return false;
    if (!readFloatArg(py_arg(4), &thickness)) return false;
    if (!readVec3Arg(py_arg(5), &px, &py, &pz)) return false;
    if (!readFloatArg(py_arg(6), &rotY)) return false;
    if (!readStringArg(py_arg(7), &color)) return false;
    if (!readFloatArg(py_arg(8), &roughness)) return false;
    if (!readIntArg(py_arg(9), &archSegs)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"add_arch_or_frame\",\"prefix\":" << jsonQuoted(prefix)
        << ",\"width\":" << jsonNum(width)
        << ",\"height\":" << jsonNum(height)
        << ",\"depth\":" << jsonNum(depth)
        << ",\"thickness\":" << jsonNum(thickness)
        << ",\"px\":" << jsonNum(px) << ",\"py\":" << jsonNum(py) << ",\"pz\":" << jsonNum(pz)
        << ",\"rot_y\":" << jsonNum(rotY)
        << ",\"color\":" << jsonQuoted(color)
        << ",\"roughness\":" << jsonNum(roughness)
        << ",\"arch_segments\":" << archSegs << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), prefix.c_str());
    return true;
}

static bool dpy_add_scatter_zone(int /*argc*/, py_StackRef argv) {
    std::string prefix = "Prop", kind = "rock", color = "#64748B";
    int64_t count = 16, seed = 42;
    double cx = 0.0, cy = 0.0, cz = 0.0, radiusX = 8.0, radiusZ = 8.0;
    double minScale = 0.4, maxScale = 1.2, roughness = 0.75, clearRadius = 1.5;
    if (!readStringArg(py_arg(0), &prefix)) return false;
    if (!readIntArg(py_arg(1), &count)) return false;
    if (!readVec3Arg(py_arg(2), &cx, &cy, &cz)) return false;
    if (!readFloatArg(py_arg(3), &radiusX)) return false;
    if (!readFloatArg(py_arg(4), &radiusZ)) return false;
    if (!readStringArg(py_arg(5), &kind)) return false;
    if (!readFloatArg(py_arg(6), &minScale)) return false;
    if (!readFloatArg(py_arg(7), &maxScale)) return false;
    if (!readStringArg(py_arg(8), &color)) return false;
    if (!readFloatArg(py_arg(9), &roughness)) return false;
    if (!readIntArg(py_arg(10), &seed)) return false;
    if (!readFloatArg(py_arg(11), &clearRadius)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"add_scatter_zone\",\"prefix\":" << jsonQuoted(prefix)
        << ",\"count\":" << count
        << ",\"cx\":" << jsonNum(cx) << ",\"cy\":" << jsonNum(cy) << ",\"cz\":" << jsonNum(cz)
        << ",\"radius_x\":" << jsonNum(radiusX) << ",\"radius_z\":" << jsonNum(radiusZ)
        << ",\"kind\":" << jsonQuoted(kind)
        << ",\"min_scale\":" << jsonNum(minScale) << ",\"max_scale\":" << jsonNum(maxScale)
        << ",\"color\":" << jsonQuoted(color)
        << ",\"roughness\":" << jsonNum(roughness)
        << ",\"seed\":" << seed
        << ",\"clear_radius\":" << jsonNum(clearRadius) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), prefix.c_str());
    return true;
}

static bool dpy_add_building_block(int /*argc*/, py_StackRef argv) {
    std::string prefix = "Bldg", wallColor = "#64748B", windowColor = "#FDE68A", style = "modern", roof = "flat";
    double px = 0.0, py = 0.0, pz = 0.0, width = 6.0, depth = 6.0, floorH = 3.0, litRatio = 0.5;
    int64_t floors = 4, seed = 42;
    bool grouped = true;
    if (!readStringArg(py_arg(0), &prefix)) return false;
    if (!readVec3Arg(py_arg(1), &px, &py, &pz)) return false;
    if (!readFloatArg(py_arg(2), &width)) return false;
    if (!readFloatArg(py_arg(3), &depth)) return false;
    if (!readIntArg(py_arg(4), &floors)) return false;
    if (!readFloatArg(py_arg(5), &floorH)) return false;
    if (!readStringArg(py_arg(6), &wallColor)) return false;
    if (!readStringArg(py_arg(7), &windowColor)) return false;
    if (!readFloatArg(py_arg(8), &litRatio)) return false;
    if (!readIntArg(py_arg(9), &seed)) return false;
    if (!readStringArg(py_arg(10), &style)) return false;
    if (!readStringArg(py_arg(11), &roof)) return false;
    if (!readBoolArg(py_arg(12), &grouped)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"add_building_block\",\"prefix\":" << jsonQuoted(prefix)
        << ",\"px\":" << jsonNum(px) << ",\"py\":" << jsonNum(py) << ",\"pz\":" << jsonNum(pz)
        << ",\"width\":" << jsonNum(width) << ",\"depth\":" << jsonNum(depth)
        << ",\"floors\":" << floors << ",\"floor_height\":" << jsonNum(floorH)
        << ",\"wall_color\":" << jsonQuoted(wallColor)
        << ",\"window_color\":" << jsonQuoted(windowColor)
        << ",\"lit_ratio\":" << jsonNum(litRatio)
        << ",\"seed\":" << seed
        << ",\"style\":" << jsonQuoted(style)
        << ",\"roof\":" << jsonQuoted(roof)
        << ",\"grouped\":" << (grouped ? "true" : "false") << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), prefix.c_str());
    return true;
}

static bool dpy_add_street_segment(int /*argc*/, py_StackRef argv) {
    std::string prefix = "Street";
    double px = 0.0, py = 0.0, pz = 0.0, length = 24.0, roadW = 6.0, sidewalkW = 2.0, rotY = 0.0, wetRough = 0.25;
    int64_t lampCount = 4;
    bool grouped = true;
    if (!readStringArg(py_arg(0), &prefix)) return false;
    if (!readVec3Arg(py_arg(1), &px, &py, &pz)) return false;
    if (!readFloatArg(py_arg(2), &length)) return false;
    if (!readFloatArg(py_arg(3), &roadW)) return false;
    if (!readFloatArg(py_arg(4), &sidewalkW)) return false;
    if (!readIntArg(py_arg(5), &lampCount)) return false;
    if (!readFloatArg(py_arg(6), &rotY)) return false;
    if (!readFloatArg(py_arg(7), &wetRough)) return false;
    if (!readBoolArg(py_arg(8), &grouped)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"add_street_segment\",\"prefix\":" << jsonQuoted(prefix)
        << ",\"px\":" << jsonNum(px) << ",\"py\":" << jsonNum(py) << ",\"pz\":" << jsonNum(pz)
        << ",\"length\":" << jsonNum(length)
        << ",\"road_width\":" << jsonNum(roadW)
        << ",\"sidewalk_width\":" << jsonNum(sidewalkW)
        << ",\"lamp_count\":" << lampCount
        << ",\"rot_y\":" << jsonNum(rotY)
        << ",\"wet_roughness\":" << jsonNum(wetRough)
        << ",\"grouped\":" << (grouped ? "true" : "false") << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), prefix.c_str());
    return true;
}

static bool dpy_add_storyboard_shots(int /*argc*/, py_StackRef argv) {
    std::string target, shots = "wide,closeup,orbit", trackingMode = "STATIC";
    double secPerShot = 2.5, radius = 6.0, height = 2.2, fov = 44.0;
    if (!readStringArg(py_arg(0), &target)) return false;
    if (!readStringArg(py_arg(1), &shots)) return false;
    if (!readFloatArg(py_arg(2), &secPerShot)) return false;
    if (!readFloatArg(py_arg(3), &radius)) return false;
    if (!readFloatArg(py_arg(4), &height)) return false;
    if (!readFloatArg(py_arg(5), &fov)) return false;
    if (!readStringArg(py_arg(6), &trackingMode)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"add_storyboard_shots\",\"target\":" << jsonQuoted(target)
        << ",\"shots\":" << jsonQuoted(shots)
        << ",\"seconds_per_shot\":" << jsonNum(secPerShot)
        << ",\"radius\":" << jsonNum(radius)
        << ",\"height\":" << jsonNum(height)
        << ",\"fov\":" << jsonNum(fov)
        << ",\"tracking_mode\":" << jsonQuoted(trackingMode) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), shots.c_str());
    return true;
}

static bool dpy_sculpt_stroke(int /*argc*/, py_StackRef argv) {
    std::string name, brush = "CLAY";
    double px = 0.0, py = 0.0, pz = 0.0;
    double dx = 0.0, dy = 0.0, dz = 0.0;
    double radius = 0.4, strength = 0.35;
    bool subtract = false, mirrorX = true, mirrorY = false, mirrorZ = false;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readStringArg(py_arg(1), &brush)) return false;
    if (!readVec3Arg(py_arg(2), &px, &py, &pz)) return false;
    if (!readVec3Arg(py_arg(3), &dx, &dy, &dz)) return false;
    if (!readFloatArg(py_arg(4), &radius)) return false;
    if (!readFloatArg(py_arg(5), &strength)) return false;
    if (!readBoolArg(py_arg(6), &subtract)) return false;
    if (!readBoolArg(py_arg(7), &mirrorX)) return false;
    if (!readBoolArg(py_arg(8), &mirrorY)) return false;
    if (!readBoolArg(py_arg(9), &mirrorZ)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"sculpt_stroke\",\"name\":" << jsonQuoted(name)
        << ",\"brush\":" << jsonQuoted(brush)
        << ",\"px\":" << jsonNum(px) << ",\"py\":" << jsonNum(py) << ",\"pz\":" << jsonNum(pz)
        << ",\"dx\":" << jsonNum(dx) << ",\"dy\":" << jsonNum(dy) << ",\"dz\":" << jsonNum(dz)
        << ",\"radius\":" << jsonNum(radius) << ",\"strength\":" << jsonNum(strength)
        << ",\"subtract\":" << (subtract ? "true" : "false")
        << ",\"mirror_x\":" << (mirrorX ? "true" : "false")
        << ",\"mirror_y\":" << (mirrorY ? "true" : "false")
        << ",\"mirror_z\":" << (mirrorZ ? "true" : "false") << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), name.c_str());
    return true;
}

static bool dpy_sculpt_path(int /*argc*/, py_StackRef argv) {
    std::string name, brush = "CREASE", points;
    double radius = 0.3, strength = 0.4;
    bool subtract = false, mirrorX = true;
    int64_t steps = 12;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readStringArg(py_arg(1), &brush)) return false;
    if (!readStringArg(py_arg(2), &points)) return false;
    if (!readFloatArg(py_arg(3), &radius)) return false;
    if (!readFloatArg(py_arg(4), &strength)) return false;
    if (!readBoolArg(py_arg(5), &subtract)) return false;
    if (!readBoolArg(py_arg(6), &mirrorX)) return false;
    if (!readIntArg(py_arg(7), &steps)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"sculpt_path\",\"name\":" << jsonQuoted(name)
        << ",\"brush\":" << jsonQuoted(brush)
        << ",\"points\":" << jsonQuoted(points)
        << ",\"radius\":" << jsonNum(radius) << ",\"strength\":" << jsonNum(strength)
        << ",\"subtract\":" << (subtract ? "true" : "false")
        << ",\"mirror_x\":" << (mirrorX ? "true" : "false")
        << ",\"steps\":" << steps << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), name.c_str());
    return true;
}

static bool dpy_sdf_sculpt(int /*argc*/, py_StackRef argv) {
    std::string name = "Sculpt", opsCsv, roiCsv, color = "#EAB89B";
    int64_t resolution = 48;
    double smoothK = 0.05, noiseAmp = 0.0, noiseFreq = 4.0, roughness = 0.45, metallic = 0.0;
    double px = 0.0, py = 0.0, pz = 0.0;
    bool bakeCreviceAo = true;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readStringArg(py_arg(1), &opsCsv)) return false;
    if (!readIntArg(py_arg(2), &resolution)) return false;
    if (!readFloatArg(py_arg(3), &smoothK)) return false;
    if (!readFloatArg(py_arg(4), &noiseAmp)) return false;
    if (!readFloatArg(py_arg(5), &noiseFreq)) return false;
    if (!readStringArg(py_arg(6), &roiCsv)) return false;
    if (!readStringArg(py_arg(7), &color)) return false;
    if (!readFloatArg(py_arg(8), &roughness)) return false;
    if (!readFloatArg(py_arg(9), &metallic)) return false;
    if (!readVec3Arg(py_arg(10), &px, &py, &pz)) return false;
    if (!readBoolArg(py_arg(11), &bakeCreviceAo)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"sdf_sculpt\",\"name\":" << jsonQuoted(name)
        << ",\"ops_csv\":" << jsonQuoted(opsCsv)
        << ",\"resolution\":" << resolution
        << ",\"smooth_k\":" << jsonNum(smoothK)
        << ",\"noise_amp\":" << jsonNum(noiseAmp)
        << ",\"noise_freq\":" << jsonNum(noiseFreq)
        << ",\"roi_csv\":" << jsonQuoted(roiCsv)
        << ",\"color\":" << jsonQuoted(color)
        << ",\"roughness\":" << jsonNum(roughness)
        << ",\"metallic\":" << jsonNum(metallic)
        << ",\"px\":" << jsonNum(px) << ",\"py\":" << jsonNum(py) << ",\"pz\":" << jsonNum(pz)
        << ",\"bake_crevice_ao\":" << (bakeCreviceAo ? "true" : "false") << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), name.c_str());
    return true;
}

static bool dpy_bake_pbr_atlas(int /*argc*/, py_StackRef argv) {
    std::string name, preset = "skin_pro", color, secondaryColor, highPolyName;
    int64_t resolution = 1024;
    double wear = 0.35, aoStrength = 0.5, detailScale = 4.0, stitch = 0.4;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readStringArg(py_arg(1), &preset)) return false;
    if (!readIntArg(py_arg(2), &resolution)) return false;
    if (!readStringArg(py_arg(3), &color)) return false;
    if (!readStringArg(py_arg(4), &secondaryColor)) return false;
    if (!readFloatArg(py_arg(5), &wear)) return false;
    if (!readFloatArg(py_arg(6), &aoStrength)) return false;
    if (!readFloatArg(py_arg(7), &detailScale)) return false;
    if (!readFloatArg(py_arg(8), &stitch)) return false;
    if (!readStringArg(py_arg(9), &highPolyName)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"bake_pbr_atlas\",\"name\":" << jsonQuoted(name)
        << ",\"preset\":" << jsonQuoted(preset)
        << ",\"resolution\":" << resolution
        << ",\"color\":" << jsonQuoted(color)
        << ",\"secondary_color\":" << jsonQuoted(secondaryColor)
        << ",\"wear\":" << jsonNum(wear)
        << ",\"ao_strength\":" << jsonNum(aoStrength)
        << ",\"detail_scale\":" << jsonNum(detailScale)
        << ",\"stitch\":" << jsonNum(stitch)
        << ",\"high_poly_name\":" << jsonQuoted(highPolyName) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), name.c_str());
    return true;
}

static bool dpy_erode_terrain(int /*argc*/, py_StackRef argv) {
    std::string name = "Eroded_Terrain";
    double size = 24.0, height = 5.5, talusDeg = 42.0, px = 0.0, py = 0.0, pz = 0.0;
    int64_t grid = 64, droplets = 25000, thermalSteps = 8, seed = 42;
    bool bakeBiomePbr = false;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readFloatArg(py_arg(1), &size)) return false;
    if (!readFloatArg(py_arg(2), &height)) return false;
    if (!readIntArg(py_arg(3), &grid)) return false;
    if (!readIntArg(py_arg(4), &droplets)) return false;
    if (!readIntArg(py_arg(5), &thermalSteps)) return false;
    if (!readFloatArg(py_arg(6), &talusDeg)) return false;
    if (!readIntArg(py_arg(7), &seed)) return false;
    if (!readVec3Arg(py_arg(8), &px, &py, &pz)) return false;
    if (!readBoolArg(py_arg(9), &bakeBiomePbr)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"erode_terrain\",\"name\":" << jsonQuoted(name)
        << ",\"size\":" << jsonNum(size)
        << ",\"height\":" << jsonNum(height)
        << ",\"grid\":" << grid
        << ",\"droplets\":" << droplets
        << ",\"thermal_steps\":" << thermalSteps
        << ",\"talus_deg\":" << jsonNum(talusDeg)
        << ",\"seed\":" << seed
        << ",\"px\":" << jsonNum(px) << ",\"py\":" << jsonNum(py) << ",\"pz\":" << jsonNum(pz)
        << ",\"bake_biome_pbr\":" << (bakeBiomePbr ? "true" : "false") << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), name.c_str());
    return true;
}

static bool dpy_grow_tree_pro(int /*argc*/, py_StackRef argv) {
    std::string name = "Hero_Tree", species = "oak";
    double height = 5.5, crownRadius = 2.4, trunkRadius = 0.28, leafDensity = 0.85, px = 0.0, py = 0.0, pz = 0.0;
    int64_t attractors = 220, seed = 42;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readStringArg(py_arg(1), &species)) return false;
    if (!readFloatArg(py_arg(2), &height)) return false;
    if (!readFloatArg(py_arg(3), &crownRadius)) return false;
    if (!readFloatArg(py_arg(4), &trunkRadius)) return false;
    if (!readIntArg(py_arg(5), &attractors)) return false;
    if (!readFloatArg(py_arg(6), &leafDensity)) return false;
    if (!readIntArg(py_arg(7), &seed)) return false;
    if (!readVec3Arg(py_arg(8), &px, &py, &pz)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"grow_tree_pro\",\"name\":" << jsonQuoted(name)
        << ",\"species\":" << jsonQuoted(species)
        << ",\"height\":" << jsonNum(height)
        << ",\"crown_radius\":" << jsonNum(crownRadius)
        << ",\"trunk_radius\":" << jsonNum(trunkRadius)
        << ",\"attractors\":" << attractors
        << ",\"leaf_density\":" << jsonNum(leafDensity)
        << ",\"seed\":" << seed
        << ",\"px\":" << jsonNum(px) << ",\"py\":" << jsonNum(py) << ",\"pz\":" << jsonNum(pz) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), name.c_str());
    return true;
}

static bool dpy_add_wind_grass(int /*argc*/, py_StackRef argv) {
    std::string name = "Wind_Grass", terrainName;
    double width = 14.0, depth = 14.0, height = 0.35, windLean = 0.35, px = 0.0, py = 0.0, pz = 0.0;
    int64_t blades = 2000, seed = 42;
    bool animateWind = true;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readStringArg(py_arg(1), &terrainName)) return false;
    if (!readFloatArg(py_arg(2), &width)) return false;
    if (!readFloatArg(py_arg(3), &depth)) return false;
    if (!readIntArg(py_arg(4), &blades)) return false;
    if (!readFloatArg(py_arg(5), &height)) return false;
    if (!readFloatArg(py_arg(6), &windLean)) return false;
    if (!readIntArg(py_arg(7), &seed)) return false;
    if (!readVec3Arg(py_arg(8), &px, &py, &pz)) return false;
    if (!readBoolArg(py_arg(9), &animateWind)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"add_wind_grass\",\"name\":" << jsonQuoted(name)
        << ",\"terrain_name\":" << jsonQuoted(terrainName)
        << ",\"width\":" << jsonNum(width)
        << ",\"depth\":" << jsonNum(depth)
        << ",\"blades\":" << blades
        << ",\"height\":" << jsonNum(height)
        << ",\"wind_lean\":" << jsonNum(windLean)
        << ",\"seed\":" << seed
        << ",\"px\":" << jsonNum(px) << ",\"py\":" << jsonNum(py) << ",\"pz\":" << jsonNum(pz)
        << ",\"animate_wind\":" << (animateWind ? "true" : "false") << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), name.c_str());
    return true;
}

// Phase 4A+4B Ultimate 1-Line Recipes & Universal Builders (15 new; 246 -> 261)
static bool dpy_add_room_shell(int /*argc*/, py_StackRef argv) {
    std::string prefix = "Room", doorWall = "front", windowWall = "right", wallColor = "#E2E8F0", floorColor = "#8B5A2B";
    double w = 6.0, d = 5.0, h = 3.0, t = 0.2, px = 0.0, py = 0.0, pz = 0.0, rotY = 0.0;
    if (!readStringArg(py_arg(0), &prefix)) return false;
    if (!readFloatArg(py_arg(1), &w)) return false;
    if (!readFloatArg(py_arg(2), &d)) return false;
    if (!readFloatArg(py_arg(3), &h)) return false;
    if (!readFloatArg(py_arg(4), &t)) return false;
    if (!readVec3Arg(py_arg(5), &px, &py, &pz)) return false;
    if (!readFloatArg(py_arg(6), &rotY)) return false;
    if (!readStringArg(py_arg(7), &doorWall)) return false;
    if (!readStringArg(py_arg(8), &windowWall)) return false;
    if (!readStringArg(py_arg(9), &wallColor)) return false;
    if (!readStringArg(py_arg(10), &floorColor)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"add_room_shell\",\"prefix\":" << jsonQuoted(prefix)
        << ",\"width\":" << jsonNum(w) << ",\"depth\":" << jsonNum(d)
        << ",\"height\":" << jsonNum(h) << ",\"wall_thick\":" << jsonNum(t)
        << ",\"px\":" << jsonNum(px) << ",\"py\":" << jsonNum(py) << ",\"pz\":" << jsonNum(pz)
        << ",\"rot_y\":" << jsonNum(rotY)
        << ",\"door_wall\":" << jsonQuoted(doorWall) << ",\"window_wall\":" << jsonQuoted(windowWall)
        << ",\"wall_color\":" << jsonQuoted(wallColor) << ",\"floor_color\":" << jsonQuoted(floorColor) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), prefix.c_str());
    return true;
}

static bool dpy_add_furniture_prop(int /*argc*/, py_StackRef argv) {
    std::string name = "Prop", kind = "sofa", color = "#475569", accent = "#94A3B8";
    double px = 0.0, py = 0.0, pz = 0.0, rotY = 0.0, scale = 1.0, rough = 0.65;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readStringArg(py_arg(1), &kind)) return false;
    if (!readVec3Arg(py_arg(2), &px, &py, &pz)) return false;
    if (!readFloatArg(py_arg(3), &rotY)) return false;
    if (!readFloatArg(py_arg(4), &scale)) return false;
    if (!readStringArg(py_arg(5), &color)) return false;
    if (!readStringArg(py_arg(6), &accent)) return false;
    if (!readFloatArg(py_arg(7), &rough)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"add_furniture_prop\",\"name\":" << jsonQuoted(name)
        << ",\"kind\":" << jsonQuoted(kind)
        << ",\"px\":" << jsonNum(px) << ",\"py\":" << jsonNum(py) << ",\"pz\":" << jsonNum(pz)
        << ",\"rot_y\":" << jsonNum(rotY) << ",\"scale\":" << jsonNum(scale)
        << ",\"color\":" << jsonQuoted(color) << ",\"accent_color\":" << jsonQuoted(accent)
        << ",\"roughness\":" << jsonNum(rough) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), name.c_str());
    return true;
}

static bool dpy_add_vehicle(int /*argc*/, py_StackRef argv) {
    std::string name = "Car", kind = "sedan", color = "#DC2626", glass = "#1E293B";
    double px = 0.0, py = 0.0, pz = 0.0, rotY = 0.0, scale = 1.0, wheelSpin = 0.0;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readStringArg(py_arg(1), &kind)) return false;
    if (!readVec3Arg(py_arg(2), &px, &py, &pz)) return false;
    if (!readFloatArg(py_arg(3), &rotY)) return false;
    if (!readFloatArg(py_arg(4), &scale)) return false;
    if (!readStringArg(py_arg(5), &color)) return false;
    if (!readStringArg(py_arg(6), &glass)) return false;
    if (!readFloatArg(py_arg(7), &wheelSpin)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"add_vehicle\",\"name\":" << jsonQuoted(name)
        << ",\"kind\":" << jsonQuoted(kind)
        << ",\"px\":" << jsonNum(px) << ",\"py\":" << jsonNum(py) << ",\"pz\":" << jsonNum(pz)
        << ",\"rot_y\":" << jsonNum(rotY) << ",\"scale\":" << jsonNum(scale)
        << ",\"color\":" << jsonQuoted(color) << ",\"glass_color\":" << jsonQuoted(glass)
        << ",\"wheel_spin_fps\":" << jsonNum(wheelSpin) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), name.c_str());
    return true;
}

static bool dpy_choreograph_character(int /*argc*/, py_StackRef argv) {
    std::string name, action = "walk", points;
    int64_t startF = 0, endF = 60;
    double speed = 1.0;
    bool loop = false;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readStringArg(py_arg(1), &action)) return false;
    if (!readStringArg(py_arg(2), &points)) return false;
    if (!readIntArg(py_arg(3), &startF)) return false;
    if (!readIntArg(py_arg(4), &endF)) return false;
    if (!readFloatArg(py_arg(5), &speed)) return false;
    if (!readBoolArg(py_arg(6), &loop)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"choreograph_character\",\"name\":" << jsonQuoted(name)
        << ",\"action\":" << jsonQuoted(action) << ",\"points\":" << jsonQuoted(points)
        << ",\"start_frame\":" << startF << ",\"end_frame\":" << endF
        << ",\"speed\":" << jsonNum(speed) << ",\"loop\":" << (loop ? "true" : "false") << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), name.c_str());
    return true;
}

static bool dpy_apply_palette_theme(int /*argc*/, py_StackRef argv) {
    std::string theme = "cyberpunk", prefixFilter;
    double strength = 1.0;
    if (!readStringArg(py_arg(0), &theme)) return false;
    if (!readStringArg(py_arg(1), &prefixFilter)) return false;
    if (!readFloatArg(py_arg(2), &strength)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"apply_palette_theme\",\"theme\":" << jsonQuoted(theme)
        << ",\"prefix_filter\":" << jsonQuoted(prefixFilter)
        << ",\"strength\":" << jsonNum(strength) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), theme.c_str());
    return true;
}

static bool dpy_add_nature_cluster(int /*argc*/, py_StackRef argv) {
    std::string prefix = "Nature", kind = "pine", color = "#2F6F4E";
    int64_t count = 5, seed = 42;
    double cx = 0.0, cy = 0.0, cz = 0.0, radius = 4.0, minS = 0.7, maxS = 1.3;
    if (!readStringArg(py_arg(0), &prefix)) return false;
    if (!readStringArg(py_arg(1), &kind)) return false;
    if (!readIntArg(py_arg(2), &count)) return false;
    if (!readVec3Arg(py_arg(3), &cx, &cy, &cz)) return false;
    if (!readFloatArg(py_arg(4), &radius)) return false;
    if (!readFloatArg(py_arg(5), &minS)) return false;
    if (!readFloatArg(py_arg(6), &maxS)) return false;
    if (!readIntArg(py_arg(7), &seed)) return false;
    if (!readStringArg(py_arg(8), &color)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"add_nature_cluster\",\"prefix\":" << jsonQuoted(prefix)
        << ",\"kind\":" << jsonQuoted(kind) << ",\"count\":" << count
        << ",\"cx\":" << jsonNum(cx) << ",\"cy\":" << jsonNum(cy) << ",\"cz\":" << jsonNum(cz)
        << ",\"radius\":" << jsonNum(radius) << ",\"min_scale\":" << jsonNum(minS)
        << ",\"max_scale\":" << jsonNum(maxS) << ",\"seed\":" << seed
        << ",\"color\":" << jsonQuoted(color) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), prefix.c_str());
    return true;
}

static bool dpy_add_loft_profile(int /*argc*/, py_StackRef argv) {
    std::string name = "Loft", profile = "0.5,0;0.7,0.6;0.3,1.4;0.45,1.8", color = "#CBD5E1";
    double px = 0.0, py = 0.0, pz = 0.0, twist = 0.0, tx = 1.0, tz = 1.0, rough = 0.4;
    int64_t segs = 20;
    bool capB = true, capT = true;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readStringArg(py_arg(1), &profile)) return false;
    if (!readVec3Arg(py_arg(2), &px, &py, &pz)) return false;
    if (!readIntArg(py_arg(3), &segs)) return false;
    if (!readFloatArg(py_arg(4), &twist)) return false;
    if (!readFloatArg(py_arg(5), &tx)) return false;
    if (!readFloatArg(py_arg(6), &tz)) return false;
    if (!readBoolArg(py_arg(7), &capB)) return false;
    if (!readBoolArg(py_arg(8), &capT)) return false;
    if (!readStringArg(py_arg(9), &color)) return false;
    if (!readFloatArg(py_arg(10), &rough)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"add_loft_profile\",\"name\":" << jsonQuoted(name)
        << ",\"profile\":" << jsonQuoted(profile)
        << ",\"px\":" << jsonNum(px) << ",\"py\":" << jsonNum(py) << ",\"pz\":" << jsonNum(pz)
        << ",\"segments\":" << segs << ",\"twist_deg\":" << jsonNum(twist)
        << ",\"taper_x\":" << jsonNum(tx) << ",\"taper_z\":" << jsonNum(tz)
        << ",\"cap_bottom\":" << (capB ? "true" : "false") << ",\"cap_top\":" << (capT ? "true" : "false")
        << ",\"color\":" << jsonQuoted(color) << ",\"roughness\":" << jsonNum(rough) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), name.c_str());
    return true;
}

static bool dpy_connect_points_beam(int /*argc*/, py_StackRef argv) {
    std::string name = "Beam", shape = "cylinder", color = "#94A3B8", parent;
    double x1 = 0.0, y1 = 0.0, z1 = 0.0, x2 = 0.0, y2 = 2.0, z2 = 0.0;
    double thick = 0.12, sag = 0.0, rough = 0.45, metal = 0.3, emissive = 0.0;
    int64_t segs = 1;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readVec3Arg(py_arg(1), &x1, &y1, &z1)) return false;
    if (!readVec3Arg(py_arg(2), &x2, &y2, &z2)) return false;
    if (!readFloatArg(py_arg(3), &thick)) return false;
    if (!readStringArg(py_arg(4), &shape)) return false;
    if (!readFloatArg(py_arg(5), &sag)) return false;
    if (!readIntArg(py_arg(6), &segs)) return false;
    if (!readStringArg(py_arg(7), &color)) return false;
    if (!readFloatArg(py_arg(8), &rough)) return false;
    if (!readFloatArg(py_arg(9), &metal)) return false;
    if (!readFloatArg(py_arg(10), &emissive)) return false;
    if (!readStringArg(py_arg(11), &parent)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"connect_points_beam\",\"name\":" << jsonQuoted(name)
        << ",\"x1\":" << jsonNum(x1) << ",\"y1\":" << jsonNum(y1) << ",\"z1\":" << jsonNum(z1)
        << ",\"x2\":" << jsonNum(x2) << ",\"y2\":" << jsonNum(y2) << ",\"z2\":" << jsonNum(z2)
        << ",\"thickness\":" << jsonNum(thick) << ",\"shape\":" << jsonQuoted(shape)
        << ",\"sag\":" << jsonNum(sag) << ",\"segments\":" << segs
        << ",\"color\":" << jsonQuoted(color) << ",\"roughness\":" << jsonNum(rough)
        << ",\"metallic\":" << jsonNum(metal) << ",\"emissive\":" << jsonNum(emissive)
        << ",\"parent\":" << jsonQuoted(parent) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), name.c_str());
    return true;
}

static bool dpy_add_grid_surface(int /*argc*/, py_StackRef argv) {
    std::string name = "Surface", kind = "wave", color = "#38BDF8";
    double w = 8.0, d = 8.0, amp = 0.6, freq = 1.5, px = 0.0, py = 0.0, pz = 0.0, rough = 0.5;
    int64_t nx = 20, nz = 20, seed = 42;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readStringArg(py_arg(1), &kind)) return false;
    if (!readFloatArg(py_arg(2), &w)) return false;
    if (!readFloatArg(py_arg(3), &d)) return false;
    if (!readFloatArg(py_arg(4), &amp)) return false;
    if (!readFloatArg(py_arg(5), &freq)) return false;
    if (!readIntArg(py_arg(6), &nx)) return false;
    if (!readIntArg(py_arg(7), &nz)) return false;
    if (!readVec3Arg(py_arg(8), &px, &py, &pz)) return false;
    if (!readStringArg(py_arg(9), &color)) return false;
    if (!readFloatArg(py_arg(10), &rough)) return false;
    if (!readIntArg(py_arg(11), &seed)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"add_grid_surface\",\"name\":" << jsonQuoted(name)
        << ",\"kind\":" << jsonQuoted(kind) << ",\"width\":" << jsonNum(w) << ",\"depth\":" << jsonNum(d)
        << ",\"amplitude\":" << jsonNum(amp) << ",\"freq\":" << jsonNum(freq)
        << ",\"nx\":" << nx << ",\"nz\":" << nz
        << ",\"px\":" << jsonNum(px) << ",\"py\":" << jsonNum(py) << ",\"pz\":" << jsonNum(pz)
        << ",\"color\":" << jsonQuoted(color) << ",\"roughness\":" << jsonNum(rough)
        << ",\"seed\":" << seed << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), name.c_str());
    return true;
}

static bool dpy_apply_surface_recipe(int /*argc*/, py_StackRef argv) {
    std::string name, recipe = "brick_weathered", tint;
    double roughBias = 0.0, wear = 0.35;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readStringArg(py_arg(1), &recipe)) return false;
    if (!readStringArg(py_arg(2), &tint)) return false;
    if (!readFloatArg(py_arg(3), &roughBias)) return false;
    if (!readFloatArg(py_arg(4), &wear)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"apply_surface_recipe\",\"name\":" << jsonQuoted(name)
        << ",\"recipe\":" << jsonQuoted(recipe) << ",\"tint\":" << jsonQuoted(tint)
        << ",\"roughness_bias\":" << jsonNum(roughBias) << ",\"wear\":" << jsonNum(wear) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), name.c_str());
    return true;
}

static bool dpy_add_secondary_overlap(int /*argc*/, py_StackRef argv) {
    std::string name, parentName, axis = "x";
    int64_t lag = 3, startF = 0, endF = 90;
    double damping = 0.65, amp = 12.0;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readStringArg(py_arg(1), &parentName)) return false;
    if (!readIntArg(py_arg(2), &lag)) return false;
    if (!readFloatArg(py_arg(3), &damping)) return false;
    if (!readFloatArg(py_arg(4), &amp)) return false;
    if (!readStringArg(py_arg(5), &axis)) return false;
    if (!readIntArg(py_arg(6), &startF)) return false;
    if (!readIntArg(py_arg(7), &endF)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"add_secondary_overlap\",\"name\":" << jsonQuoted(name)
        << ",\"parent_name\":" << jsonQuoted(parentName)
        << ",\"lag_frames\":" << lag << ",\"damping\":" << jsonNum(damping)
        << ",\"amplitude\":" << jsonNum(amp) << ",\"axis\":" << jsonQuoted(axis)
        << ",\"start_frame\":" << startF << ",\"end_frame\":" << endF << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), name.c_str());
    return true;
}

static bool dpy_add_product_studio(int /*argc*/, py_StackRef argv) {
    std::string prefix = "Studio", target, bg = "#0F172A", ped = "#1E293B", preset = "PRODUCT_SOFT";
    double w = 10.0, h = 5.0;
    bool frameHero = true;
    if (!readStringArg(py_arg(0), &prefix)) return false;
    if (!readStringArg(py_arg(1), &target)) return false;
    if (!readStringArg(py_arg(2), &bg)) return false;
    if (!readStringArg(py_arg(3), &ped)) return false;
    if (!readFloatArg(py_arg(4), &w)) return false;
    if (!readFloatArg(py_arg(5), &h)) return false;
    if (!readStringArg(py_arg(6), &preset)) return false;
    if (!readBoolArg(py_arg(7), &frameHero)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"add_product_studio\",\"prefix\":" << jsonQuoted(prefix)
        << ",\"target\":" << jsonQuoted(target)
        << ",\"backdrop_color\":" << jsonQuoted(bg) << ",\"pedestal_color\":" << jsonQuoted(ped)
        << ",\"width\":" << jsonNum(w) << ",\"height\":" << jsonNum(h)
        << ",\"preset\":" << jsonQuoted(preset) << ",\"frame_hero\":" << (frameHero ? "true" : "false") << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), prefix.c_str());
    return true;
}

static bool dpy_add_title_card_3d(int /*argc*/, py_StackRef argv) {
    std::string prefix = "Title", text = "DRAFTRIG", plate = "#0F172A", accent = "#38BDF8";
    double px = 0.0, py = 2.0, pz = 0.0, w = 4.5, h = 1.4;
    bool animIn = true;
    int64_t startF = 0, endF = 36;
    if (!readStringArg(py_arg(0), &prefix)) return false;
    if (!readStringArg(py_arg(1), &text)) return false;
    if (!readVec3Arg(py_arg(2), &px, &py, &pz)) return false;
    if (!readFloatArg(py_arg(3), &w)) return false;
    if (!readFloatArg(py_arg(4), &h)) return false;
    if (!readStringArg(py_arg(5), &plate)) return false;
    if (!readStringArg(py_arg(6), &accent)) return false;
    if (!readBoolArg(py_arg(7), &animIn)) return false;
    if (!readIntArg(py_arg(8), &startF)) return false;
    if (!readIntArg(py_arg(9), &endF)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"add_title_card_3d\",\"prefix\":" << jsonQuoted(prefix)
        << ",\"text\":" << jsonQuoted(text)
        << ",\"px\":" << jsonNum(px) << ",\"py\":" << jsonNum(py) << ",\"pz\":" << jsonNum(pz)
        << ",\"width\":" << jsonNum(w) << ",\"height\":" << jsonNum(h)
        << ",\"plate_color\":" << jsonQuoted(plate) << ",\"accent_color\":" << jsonQuoted(accent)
        << ",\"animate_in\":" << (animIn ? "true" : "false")
        << ",\"start_frame\":" << startF << ",\"end_frame\":" << endF << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), prefix.c_str());
    return true;
}

static bool dpy_add_vfx_setpiece(int /*argc*/, py_StackRef argv) {
    std::string prefix = "Vfx", kind = "portal_ring", c1 = "#38BDF8", c2 = "#A855F7";
    double px = 0.0, py = 0.0, pz = 0.0, scale = 1.0;
    int64_t startF = 0, endF = 90;
    if (!readStringArg(py_arg(0), &prefix)) return false;
    if (!readStringArg(py_arg(1), &kind)) return false;
    if (!readVec3Arg(py_arg(2), &px, &py, &pz)) return false;
    if (!readFloatArg(py_arg(3), &scale)) return false;
    if (!readStringArg(py_arg(4), &c1)) return false;
    if (!readStringArg(py_arg(5), &c2)) return false;
    if (!readIntArg(py_arg(6), &startF)) return false;
    if (!readIntArg(py_arg(7), &endF)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"add_vfx_setpiece\",\"prefix\":" << jsonQuoted(prefix)
        << ",\"kind\":" << jsonQuoted(kind)
        << ",\"px\":" << jsonNum(px) << ",\"py\":" << jsonNum(py) << ",\"pz\":" << jsonNum(pz)
        << ",\"scale\":" << jsonNum(scale)
        << ",\"color\":" << jsonQuoted(c1) << ",\"secondary_color\":" << jsonQuoted(c2)
        << ",\"start_frame\":" << startF << ",\"end_frame\":" << endF << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), prefix.c_str());
    return true;
}

static bool dpy_add_stairs_or_bridge(int /*argc*/, py_StackRef argv) {
    std::string prefix = "Struct", kind = "straight_stairs", color = "#94A3B8";
    double px = 0.0, py = 0.0, pz = 0.0, rotY = 0.0, length = 5.0, width = 1.8, height = 2.6;
    int64_t steps = 12;
    bool handrails = true;
    if (!readStringArg(py_arg(0), &prefix)) return false;
    if (!readStringArg(py_arg(1), &kind)) return false;
    if (!readVec3Arg(py_arg(2), &px, &py, &pz)) return false;
    if (!readFloatArg(py_arg(3), &rotY)) return false;
    if (!readFloatArg(py_arg(4), &length)) return false;
    if (!readFloatArg(py_arg(5), &width)) return false;
    if (!readFloatArg(py_arg(6), &height)) return false;
    if (!readIntArg(py_arg(7), &steps)) return false;
    if (!readBoolArg(py_arg(8), &handrails)) return false;
    if (!readStringArg(py_arg(9), &color)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"add_stairs_or_bridge\",\"prefix\":" << jsonQuoted(prefix)
        << ",\"kind\":" << jsonQuoted(kind)
        << ",\"px\":" << jsonNum(px) << ",\"py\":" << jsonNum(py) << ",\"pz\":" << jsonNum(pz)
        << ",\"rot_y\":" << jsonNum(rotY) << ",\"length\":" << jsonNum(length)
        << ",\"width\":" << jsonNum(width) << ",\"height\":" << jsonNum(height)
        << ",\"steps\":" << steps << ",\"handrails\":" << (handrails ? "true" : "false")
        << ",\"color\":" << jsonQuoted(color) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), prefix.c_str());
    return true;
}

// Phase 5 Token-Efficiency, Motion Graphics & Pro Cinema Recipes (9 new; 261 -> 270)
static bool dpy_spawn_preset_scene(int /*argc*/, py_StackRef argv) {
    std::string preset = "cyberpunk_street";
    int64_t seed = 42, fps = 30;
    double seconds = 6.0;
    if (!readStringArg(py_arg(0), &preset)) return false;
    if (!readIntArg(py_arg(1), &seed)) return false;
    if (!readFloatArg(py_arg(2), &seconds)) return false;
    if (!readIntArg(py_arg(3), &fps)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"spawn_preset_scene\",\"preset\":" << jsonQuoted(preset)
        << ",\"seed\":" << seed << ",\"seconds\":" << jsonNum(seconds) << ",\"fps\":" << fps << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), preset.c_str());
    return true;
}

static bool dpy_add_camera_shake_rig(int /*argc*/, py_StackRef argv) {
    std::string camera = "", preset = "handheld";
    double intensity = 0.5, speed = 1.0;
    int64_t startFrame = 0, endFrame = 90, blendIn = 8, blendOut = 8;
    if (!readStringArg(py_arg(0), &camera)) return false;
    if (!readStringArg(py_arg(1), &preset)) return false;
    if (!readFloatArg(py_arg(2), &intensity)) return false;
    if (!readFloatArg(py_arg(3), &speed)) return false;
    if (!readIntArg(py_arg(4), &startFrame)) return false;
    if (!readIntArg(py_arg(5), &endFrame)) return false;
    if (!readIntArg(py_arg(6), &blendIn)) return false;
    if (!readIntArg(py_arg(7), &blendOut)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"add_camera_shake_rig\",\"camera\":" << jsonQuoted(camera)
        << ",\"preset\":" << jsonQuoted(preset)
        << ",\"intensity\":" << jsonNum(intensity) << ",\"speed\":" << jsonNum(speed)
        << ",\"start_frame\":" << startFrame << ",\"end_frame\":" << endFrame
        << ",\"blend_in\":" << blendIn << ",\"blend_out\":" << blendOut << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), camera.c_str());
    return true;
}

static bool dpy_animate_exploded_view(int /*argc*/, py_StackRef argv) {
    std::string rootName = "", mode = "spherical";
    double distance = 1.5, spinDeg = 35.0;
    int64_t startFrame = 0, holdFrame = 30, endFrame = 60;
    bool reverse = false;
    if (!readStringArg(py_arg(0), &rootName)) return false;
    if (!readStringArg(py_arg(1), &mode)) return false;
    if (!readFloatArg(py_arg(2), &distance)) return false;
    if (!readFloatArg(py_arg(3), &spinDeg)) return false;
    if (!readIntArg(py_arg(4), &startFrame)) return false;
    if (!readIntArg(py_arg(5), &holdFrame)) return false;
    if (!readIntArg(py_arg(6), &endFrame)) return false;
    if (!readBoolArg(py_arg(7), &reverse)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"animate_exploded_view\",\"root_name\":" << jsonQuoted(rootName)
        << ",\"mode\":" << jsonQuoted(mode)
        << ",\"distance\":" << jsonNum(distance) << ",\"spin_deg\":" << jsonNum(spinDeg)
        << ",\"start_frame\":" << startFrame << ",\"hold_frame\":" << holdFrame
        << ",\"end_frame\":" << endFrame << ",\"reverse\":" << (reverse ? "true" : "false") << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), rootName.c_str());
    return true;
}

static bool dpy_add_data_chart_3d(int /*argc*/, py_StackRef argv) {
    std::string prefix = "Chart", kind = "bar", values = "12,28,19,42,35", color = "#38BDF8";
    double px = 0.0, py = 0.0, pz = 0.0, width = 6.0, maxHeight = 3.5;
    bool animateGrow = true;
    int64_t startFrame = 0, endFrame = 45;
    if (!readStringArg(py_arg(0), &prefix)) return false;
    if (!readStringArg(py_arg(1), &kind)) return false;
    if (!readStringArg(py_arg(2), &values)) return false;
    if (!readVec3Arg(py_arg(3), &px, &py, &pz)) return false;
    if (!readFloatArg(py_arg(4), &width)) return false;
    if (!readFloatArg(py_arg(5), &maxHeight)) return false;
    if (!readStringArg(py_arg(6), &color)) return false;
    if (!readBoolArg(py_arg(7), &animateGrow)) return false;
    if (!readIntArg(py_arg(8), &startFrame)) return false;
    if (!readIntArg(py_arg(9), &endFrame)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"add_data_chart_3d\",\"prefix\":" << jsonQuoted(prefix)
        << ",\"kind\":" << jsonQuoted(kind) << ",\"values\":" << jsonQuoted(values)
        << ",\"px\":" << jsonNum(px) << ",\"py\":" << jsonNum(py) << ",\"pz\":" << jsonNum(pz)
        << ",\"width\":" << jsonNum(width) << ",\"max_height\":" << jsonNum(maxHeight)
        << ",\"color\":" << jsonQuoted(color) << ",\"animate_grow\":" << (animateGrow ? "true" : "false")
        << ",\"start_frame\":" << startFrame << ",\"end_frame\":" << endFrame << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), prefix.c_str());
    return true;
}

static bool dpy_animate_beat_sync(int /*argc*/, py_StackRef argv) {
    std::string filter = "", mode = "pulse_scale";
    double bpm = 120.0, amplitude = 0.25;
    int64_t startFrame = 0, endFrame = 120, stagger = 2;
    if (!readStringArg(py_arg(0), &filter)) return false;
    if (!readFloatArg(py_arg(1), &bpm)) return false;
    if (!readStringArg(py_arg(2), &mode)) return false;
    if (!readFloatArg(py_arg(3), &amplitude)) return false;
    if (!readIntArg(py_arg(4), &startFrame)) return false;
    if (!readIntArg(py_arg(5), &endFrame)) return false;
    if (!readIntArg(py_arg(6), &stagger)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"animate_beat_sync\",\"prefix_filter\":" << jsonQuoted(filter)
        << ",\"bpm\":" << jsonNum(bpm) << ",\"mode\":" << jsonQuoted(mode)
        << ",\"amplitude\":" << jsonNum(amplitude)
        << ",\"start_frame\":" << startFrame << ",\"end_frame\":" << endFrame
        << ",\"stagger_frames\":" << stagger << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), filter.c_str());
    return true;
}

static bool dpy_add_flock_formation(int /*argc*/, py_StackRef argv) {
    std::string prefix = "Flock", kind = "birds", formation = "v_wedge", points = "0,4,0;8,6,-4;16,5,2", color = "#F8FAFC";
    int64_t count = 9, startFrame = 0, endFrame = 120;
    if (!readStringArg(py_arg(0), &prefix)) return false;
    if (!readStringArg(py_arg(1), &kind)) return false;
    if (!readStringArg(py_arg(2), &formation)) return false;
    if (!readIntArg(py_arg(3), &count)) return false;
    if (!readStringArg(py_arg(4), &points)) return false;
    if (!readIntArg(py_arg(5), &startFrame)) return false;
    if (!readIntArg(py_arg(6), &endFrame)) return false;
    if (!readStringArg(py_arg(7), &color)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"add_flock_formation\",\"prefix\":" << jsonQuoted(prefix)
        << ",\"kind\":" << jsonQuoted(kind) << ",\"formation\":" << jsonQuoted(formation)
        << ",\"count\":" << count << ",\"points\":" << jsonQuoted(points)
        << ",\"start_frame\":" << startFrame << ",\"end_frame\":" << endFrame
        << ",\"color\":" << jsonQuoted(color) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), prefix.c_str());
    return true;
}

static bool dpy_add_gear_mechanism(int /*argc*/, py_StackRef argv) {
    std::string prefix = "Gears", color = "#94A3B8";
    int64_t teethA = 12, teethB = 18, startFrame = 0, endFrame = 120;
    double moduleVal = 0.12, thickness = 0.25, px = 0.0, py = 1.0, pz = 0.0, rpm = 20.0;
    if (!readStringArg(py_arg(0), &prefix)) return false;
    if (!readIntArg(py_arg(1), &teethA)) return false;
    if (!readIntArg(py_arg(2), &teethB)) return false;
    if (!readFloatArg(py_arg(3), &moduleVal)) return false;
    if (!readFloatArg(py_arg(4), &thickness)) return false;
    if (!readVec3Arg(py_arg(5), &px, &py, &pz)) return false;
    if (!readFloatArg(py_arg(6), &rpm)) return false;
    if (!readIntArg(py_arg(7), &startFrame)) return false;
    if (!readIntArg(py_arg(8), &endFrame)) return false;
    if (!readStringArg(py_arg(9), &color)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"add_gear_mechanism\",\"prefix\":" << jsonQuoted(prefix)
        << ",\"teeth_a\":" << teethA << ",\"teeth_b\":" << teethB
        << ",\"module\":" << jsonNum(moduleVal) << ",\"thickness\":" << jsonNum(thickness)
        << ",\"px\":" << jsonNum(px) << ",\"py\":" << jsonNum(py) << ",\"pz\":" << jsonNum(pz)
        << ",\"rpm\":" << jsonNum(rpm) << ",\"start_frame\":" << startFrame
        << ",\"end_frame\":" << endFrame << ",\"color\":" << jsonQuoted(color) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), prefix.c_str());
    return true;
}

static bool dpy_add_neon_sign(int /*argc*/, py_StackRef argv) {
    std::string prefix = "Neon", style = "frame_bar", color = "#F43F5E", accent = "#38BDF8";
    double px = 0.0, py = 3.0, pz = 0.0, rotY = 0.0, width = 3.2, height = 1.2;
    bool flicker = true;
    int64_t startFrame = 0, endFrame = 120;
    if (!readStringArg(py_arg(0), &prefix)) return false;
    if (!readStringArg(py_arg(1), &style)) return false;
    if (!readVec3Arg(py_arg(2), &px, &py, &pz)) return false;
    if (!readFloatArg(py_arg(3), &rotY)) return false;
    if (!readFloatArg(py_arg(4), &width)) return false;
    if (!readFloatArg(py_arg(5), &height)) return false;
    if (!readStringArg(py_arg(6), &color)) return false;
    if (!readStringArg(py_arg(7), &accent)) return false;
    if (!readBoolArg(py_arg(8), &flicker)) return false;
    if (!readIntArg(py_arg(9), &startFrame)) return false;
    if (!readIntArg(py_arg(10), &endFrame)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"add_neon_sign\",\"prefix\":" << jsonQuoted(prefix)
        << ",\"style\":" << jsonQuoted(style)
        << ",\"px\":" << jsonNum(px) << ",\"py\":" << jsonNum(py) << ",\"pz\":" << jsonNum(pz)
        << ",\"rot_y\":" << jsonNum(rotY) << ",\"width\":" << jsonNum(width) << ",\"height\":" << jsonNum(height)
        << ",\"color\":" << jsonQuoted(color) << ",\"accent_color\":" << jsonQuoted(accent)
        << ",\"flicker\":" << (flicker ? "true" : "false")
        << ",\"start_frame\":" << startFrame << ",\"end_frame\":" << endFrame << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), prefix.c_str());
    return true;
}

static bool dpy_add_dialogue_cameras(int /*argc*/, py_StackRef argv) {
    std::string spA = "", spB = "";
    int64_t startFrame = 0, cuts = 4;
    double secPerCut = 2.5, fov = 42.0;
    if (!readStringArg(py_arg(0), &spA)) return false;
    if (!readStringArg(py_arg(1), &spB)) return false;
    if (!readIntArg(py_arg(2), &startFrame)) return false;
    if (!readFloatArg(py_arg(3), &secPerCut)) return false;
    if (!readIntArg(py_arg(4), &cuts)) return false;
    if (!readFloatArg(py_arg(5), &fov)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"add_dialogue_cameras\",\"speaker_a\":" << jsonQuoted(spA)
        << ",\"speaker_b\":" << jsonQuoted(spB)
        << ",\"start_frame\":" << startFrame << ",\"seconds_per_cut\":" << jsonNum(secPerCut)
        << ",\"cuts\":" << cuts << ",\"fov\":" << jsonNum(fov) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    std::string ret = spA + "<->" + spB;
    py_newstr(py_retval(), ret.c_str());
    return true;
}

static bool dpy_set_realism_pass(int /*argc*/, py_StackRef argv) {
    bool ssao = true, softShadows = true, glassRefraction = true;
    double ssaoStrength = 0.45, ssaoRadius = 0.6, shadowSoftness = 1.2;
    if (!readBoolArg(py_arg(0), &ssao)) return false;
    if (!readFloatArg(py_arg(1), &ssaoStrength)) return false;
    if (!readFloatArg(py_arg(2), &ssaoRadius)) return false;
    if (!readBoolArg(py_arg(3), &softShadows)) return false;
    if (!readFloatArg(py_arg(4), &shadowSoftness)) return false;
    if (!readBoolArg(py_arg(5), &glassRefraction)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"set_realism_pass\",\"ssao\":" << (ssao ? "true" : "false")
        << ",\"ssao_strength\":" << jsonNum(ssaoStrength)
        << ",\"ssao_radius\":" << jsonNum(ssaoRadius)
        << ",\"soft_shadows\":" << (softShadows ? "true" : "false")
        << ",\"shadow_softness\":" << jsonNum(shadowSoftness)
        << ",\"glass_refraction\":" << (glassRefraction ? "true" : "false") << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), "realism_pass");
    return true;
}

static bool dpy_set_glass_water_material(int /*argc*/, py_StackRef argv) {
    std::string name = "", kind = "glass", tint = "#BAE6FD";
    double ior = 1.45, opacity = 0.32, reflection = 0.75, ripple = 0.0;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readStringArg(py_arg(1), &kind)) return false;
    if (!readFloatArg(py_arg(2), &ior)) return false;
    if (!readFloatArg(py_arg(3), &opacity)) return false;
    if (!readStringArg(py_arg(4), &tint)) return false;
    if (!readFloatArg(py_arg(5), &reflection)) return false;
    if (!readFloatArg(py_arg(6), &ripple)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"set_glass_water_material\",\"name\":" << jsonQuoted(name)
        << ",\"kind\":" << jsonQuoted(kind)
        << ",\"ior\":" << jsonNum(ior)
        << ",\"opacity\":" << jsonNum(opacity)
        << ",\"tint\":" << jsonQuoted(tint)
        << ",\"reflection\":" << jsonNum(reflection)
        << ",\"ripple\":" << jsonNum(ripple) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), name.empty() ? kind.c_str() : name.c_str());
    return true;
}

static bool dpy_set_director_reel_mode(int /*argc*/, py_StackRef argv) {
    std::string preset = "9:16_REELS", pipCorner = "TOP_RIGHT";
    bool cameraPip = true, showSafeFrame = true, showCutTrack = true;
    if (!readStringArg(py_arg(0), &preset)) return false;
    if (!readBoolArg(py_arg(1), &cameraPip)) return false;
    if (!readStringArg(py_arg(2), &pipCorner)) return false;
    if (!readBoolArg(py_arg(3), &showSafeFrame)) return false;
    if (!readBoolArg(py_arg(4), &showCutTrack)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"set_director_reel_mode\",\"preset\":" << jsonQuoted(preset)
        << ",\"camera_pip\":" << (cameraPip ? "true" : "false")
        << ",\"pip_corner\":" << jsonQuoted(pipCorner)
        << ",\"show_safe_frame\":" << (showSafeFrame ? "true" : "false")
        << ",\"show_cut_track\":" << (showCutTrack ? "true" : "false") << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), preset.c_str());
    return true;
}

static bool dpy_optimize_mesh_pro(int /*argc*/, py_StackRef argv) {
    std::string name = "";
    int64_t targetTris = 0;
    double targetError = 0.01, weldEps = 0.0001;
    bool cacheOpt = true, overdrawOpt = true;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readIntArg(py_arg(1), &targetTris)) return false;
    if (!readFloatArg(py_arg(2), &targetError)) return false;
    if (!readBoolArg(py_arg(3), &cacheOpt)) return false;
    if (!readBoolArg(py_arg(4), &overdrawOpt)) return false;
    if (!readFloatArg(py_arg(5), &weldEps)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"optimize_mesh_pro\",\"name\":" << jsonQuoted(name)
        << ",\"target_tris\":" << targetTris
        << ",\"target_error\":" << jsonNum(targetError)
        << ",\"cache_optimize\":" << (cacheOpt ? "true" : "false")
        << ",\"overdraw_optimize\":" << (overdrawOpt ? "true" : "false")
        << ",\"weld_eps\":" << jsonNum(weldEps) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), name.empty() ? "optimize_mesh_pro" : name.c_str());
    return true;
}

static bool dpy_unwrap_uv_xatlas(int /*argc*/, py_StackRef argv) {
    std::string name = "";
    int64_t resolution = 1024, padding = 4;
    double maxChartArea = 0.0, normalSeamWeight = 4.0;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readIntArg(py_arg(1), &resolution)) return false;
    if (!readIntArg(py_arg(2), &padding)) return false;
    if (!readFloatArg(py_arg(3), &maxChartArea)) return false;
    if (!readFloatArg(py_arg(4), &normalSeamWeight)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"unwrap_uv_xatlas\",\"name\":" << jsonQuoted(name)
        << ",\"resolution\":" << resolution
        << ",\"padding\":" << padding
        << ",\"max_chart_area\":" << jsonNum(maxChartArea)
        << ",\"normal_seam_weight\":" << jsonNum(normalSeamWeight) << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), name.empty() ? "unwrap_uv_xatlas" : name.c_str());
    return true;
}

static bool dpy_boolean_manifold(int /*argc*/, py_StackRef argv) {
    std::string targetName = "", cutterName = "", mode = "DIFFERENCE";
    bool deleteCutter = false;
    if (!readStringArg(py_arg(0), &targetName)) return false;
    if (!readStringArg(py_arg(1), &cutterName)) return false;
    if (!readStringArg(py_arg(2), &mode)) return false;
    if (!readBoolArg(py_arg(3), &deleteCutter)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"boolean_manifold\",\"target_name\":" << jsonQuoted(targetName)
        << ",\"cutter_name\":" << jsonQuoted(cutterName)
        << ",\"mode\":" << jsonQuoted(mode)
        << ",\"delete_cutter\":" << (deleteCutter ? "true" : "false") << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), targetName.empty() ? mode.c_str() : targetName.c_str());
    return true;
}

static bool dpy_add_aaa_vfx(int /*argc*/, py_StackRef argv) {
    std::string prefix = "Vfx", kind = "energy_wave", color = "#38BDF8", deepColor = "#0C4A6E";
    double px = 0.0, py = 1.0, pz = 0.0, tx = 0.0, ty = 1.0, tz = -8.0;
    double scale = 1.0, erosion = 0.45;
    int64_t startFrame = 0, endFrame = 60;
    bool ground = true, impactFrames = false;
    if (!readStringArg(py_arg(0), &prefix)) return false;
    if (!readStringArg(py_arg(1), &kind)) return false;
    if (!readVec3Arg(py_arg(2), &px, &py, &pz)) return false;
    if (!readVec3Arg(py_arg(3), &tx, &ty, &tz)) return false;
    if (!readFloatArg(py_arg(4), &scale)) return false;
    if (!readStringArg(py_arg(5), &color)) return false;
    if (!readStringArg(py_arg(6), &deepColor)) return false;
    if (!readIntArg(py_arg(7), &startFrame)) return false;
    if (!readIntArg(py_arg(8), &endFrame)) return false;
    if (!readFloatArg(py_arg(9), &erosion)) return false;
    if (!readBoolArg(py_arg(10), &ground)) return false;
    if (!readBoolArg(py_arg(11), &impactFrames)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"add_aaa_vfx\",\"prefix\":" << jsonQuoted(prefix)
        << ",\"kind\":" << jsonQuoted(kind)
        << ",\"pos\":[" << px << "," << py << "," << pz << "]"
        << ",\"target\":[" << tx << "," << ty << "," << tz << "]"
        << ",\"scale\":" << scale
        << ",\"color\":" << jsonQuoted(color)
        << ",\"deep_color\":" << jsonQuoted(deepColor)
        << ",\"start_frame\":" << startFrame
        << ",\"end_frame\":" << endFrame
        << ",\"erosion\":" << erosion
        << ",\"ground\":" << (ground ? "true" : "false")
        << ",\"impact_frames\":" << (impactFrames ? "true" : "false") << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), prefix.c_str());
    return true;
}

static bool dpy_fuse_aaa_vfx(int /*argc*/, py_StackRef argv) {
    std::string prefix = "Fusion", kindA = "energy_wave", kindB = "violet_void", mode = "HYBRID_CORE_SHELL";
    std::string colorA = "#38BDF8", colorB = "#A855F7";
    double px = 0.0, py = 1.0, pz = 0.0, tx = 0.0, ty = 1.0, tz = -8.0, scale = 1.0;
    int64_t startFrame = 0, endFrame = 90;
    bool impactFrames = true;
    if (!readStringArg(py_arg(0), &prefix)) return false;
    if (!readStringArg(py_arg(1), &kindA)) return false;
    if (!readStringArg(py_arg(2), &kindB)) return false;
    if (!readStringArg(py_arg(3), &mode)) return false;
    if (!readVec3Arg(py_arg(4), &px, &py, &pz)) return false;
    if (!readVec3Arg(py_arg(5), &tx, &ty, &tz)) return false;
    if (!readFloatArg(py_arg(6), &scale)) return false;
    if (!readStringArg(py_arg(7), &colorA)) return false;
    if (!readStringArg(py_arg(8), &colorB)) return false;
    if (!readIntArg(py_arg(9), &startFrame)) return false;
    if (!readIntArg(py_arg(10), &endFrame)) return false;
    if (!readBoolArg(py_arg(11), &impactFrames)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"fuse_aaa_vfx\",\"prefix\":" << jsonQuoted(prefix)
        << ",\"kind_a\":" << jsonQuoted(kindA)
        << ",\"kind_b\":" << jsonQuoted(kindB)
        << ",\"mode\":" << jsonQuoted(mode)
        << ",\"pos\":[" << px << "," << py << "," << pz << "]"
        << ",\"target\":[" << tx << "," << ty << "," << tz << "]"
        << ",\"scale\":" << scale
        << ",\"color_a\":" << jsonQuoted(colorA)
        << ",\"color_b\":" << jsonQuoted(colorB)
        << ",\"start_frame\":" << startFrame
        << ",\"end_frame\":" << endFrame
        << ",\"impact_frames\":" << (impactFrames ? "true" : "false") << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), prefix.c_str());
    return true;
}

static bool dpy_set_vfx_erosion(int /*argc*/, py_StackRef argv) {
    std::string name = "", coreColor = "#FFFFFF", midColor = "#38BDF8", deepColor = "#0C4A6E";
    bool enabled = true;
    int64_t bands = 3, startFrame = 0, endFrame = 60;
    double erosion = 0.45, scrollSpeed = 1.8, edgeHardness = 0.85, dissolveStart = 0.65;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readBoolArg(py_arg(1), &enabled)) return false;
    if (!readIntArg(py_arg(2), &bands)) return false;
    if (!readFloatArg(py_arg(3), &erosion)) return false;
    if (!readFloatArg(py_arg(4), &scrollSpeed)) return false;
    if (!readFloatArg(py_arg(5), &edgeHardness)) return false;
    if (!readStringArg(py_arg(6), &coreColor)) return false;
    if (!readStringArg(py_arg(7), &midColor)) return false;
    if (!readStringArg(py_arg(8), &deepColor)) return false;
    if (!readFloatArg(py_arg(9), &dissolveStart)) return false;
    if (!readIntArg(py_arg(10), &startFrame)) return false;
    if (!readIntArg(py_arg(11), &endFrame)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"set_vfx_erosion\",\"name\":" << jsonQuoted(name)
        << ",\"enabled\":" << (enabled ? "true" : "false")
        << ",\"bands\":" << bands
        << ",\"erosion\":" << erosion
        << ",\"scroll_speed\":" << scrollSpeed
        << ",\"edge_hardness\":" << edgeHardness
        << ",\"core_color\":" << jsonQuoted(coreColor)
        << ",\"mid_color\":" << jsonQuoted(midColor)
        << ",\"deep_color\":" << jsonQuoted(deepColor)
        << ",\"dissolve_start\":" << dissolveStart
        << ",\"start_frame\":" << startFrame
        << ",\"end_frame\":" << endFrame << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    py_newstr(py_retval(), name.c_str());
    return true;
}

static bool dpy_add_impact_frames(int /*argc*/, py_StackRef argv) {
    int64_t frame = 24, dimFrames = 1, flashFrames = 2;
    double hitX = 0.5, hitY = 0.5, shakeAmp = 0.18;
    bool radialLines = true, safeMode = false;
    if (!readIntArg(py_arg(0), &frame)) return false;
    if (!readIntArg(py_arg(1), &dimFrames)) return false;
    if (!readIntArg(py_arg(2), &flashFrames)) return false;
    if (!readFloatArg(py_arg(3), &hitX)) return false;
    if (!readFloatArg(py_arg(4), &hitY)) return false;
    if (!readBoolArg(py_arg(5), &radialLines)) return false;
    if (!readBoolArg(py_arg(6), &safeMode)) return false;
    if (!readFloatArg(py_arg(7), &shakeAmp)) return false;
    std::ostringstream oss;
    oss << "{\"op\":\"add_impact_frames\",\"frame\":" << frame
        << ",\"dim_frames\":" << dimFrames
        << ",\"flash_frames\":" << flashFrames
        << ",\"hit_x\":" << hitX
        << ",\"hit_y\":" << hitY
        << ",\"radial_lines\":" << (radialLines ? "true" : "false")
        << ",\"safe_mode\":" << (safeMode ? "true" : "false")
        << ",\"shake_amp\":" << shakeAmp << "}";
    if (!checkGuardsAndPush(activeCtx(), oss.str())) return false;
    std::string label = "impact_" + std::to_string(frame);
    py_newstr(py_retval(), label.c_str());
    return true;
}

static int levenshteinDist(const std::string& a, const std::string& b) {
    const size_t n = a.size();
    const size_t m = b.size();
    if (n == 0) return static_cast<int>(m);
    if (m == 0) return static_cast<int>(n);
    std::vector<int> prev(m + 1), curr(m + 1);
    for (size_t j = 0; j <= m; ++j) prev[j] = static_cast<int>(j);
    for (size_t i = 1; i <= n; ++i) {
        curr[0] = static_cast<int>(i);
        for (size_t j = 1; j <= m; ++j) {
            int cost = (a[i - 1] == b[j - 1]) ? 0 : 1;
            curr[j] = std::min({prev[j] + 1, curr[j - 1] + 1, prev[j - 1] + cost});
        }
        std::swap(prev, curr);
    }
    return prev[m];
}

static const char* kDpyPythonHelpers = R"PY(
_active_name = ''
_pipe_seq = 0
_pipe_tmp_seq = 0

TOP = 'top'
BOTTOM = 'bottom'
SIDES = 'sides'
VERTICAL = 'vertical'
RIM = 'rim'
MIN = 'min'
CENTER = 'center'
MAX = 'max'

def _next_pipe_name():
    global _pipe_seq
    _pipe_seq = _pipe_seq + 1
    return '_pipe_' + str(_pipe_seq)

def _next_pipe_tmp_name():
    global _pipe_tmp_seq
    _pipe_tmp_seq = _pipe_tmp_seq + 1
    return '_pipe_tmp_' + str(_pipe_tmp_seq)

def _clamp_seg(n):
    v = int(n)
    if v < 6:
        return 6
    if v > 48:
        return 48
    return v

def _clamp_smooth(n):
    v = int(n)
    if v < 1:
        return 1
    if v > 3:
        return 3
    return v

def _clamp_sdf_res(n):
    v = int(n)
    if v < 16:
        return 16
    if v > 80:
        return 80
    return v

def _clamp_smooth_k(k):
    v = float(k)
    if v < 0.0:
        return 0.0
    if v > 0.35:
        return 0.35
    return v

def _clamp_unit(v):
    f = float(v)
    if f < 0.0:
        return 0.0
    if f > 1.0:
        return 1.0
    return f

_DPY_SURFACE_PRESETS = {
    'matte':         {'roughness': 0.82, 'metallic': 0.00, 'bump': 0.05, 'clearcoat': 0.00, 'sss': 0.00},
    'glossy':        {'roughness': 0.14, 'metallic': 0.00, 'bump': 0.00, 'clearcoat': 0.65, 'sss': 0.00},
    'skin':          {'roughness': 0.48, 'metallic': 0.00, 'bump': 0.08, 'clearcoat': 0.08, 'sss': 0.45},
    'fabric':        {'roughness': 0.86, 'metallic': 0.00, 'bump': 0.22, 'clearcoat': 0.00, 'sss': 0.08},
    'leather':       {'roughness': 0.46, 'metallic': 0.00, 'bump': 0.25, 'clearcoat': 0.18, 'sss': 0.00},
    'wood':          {'roughness': 0.58, 'metallic': 0.00, 'bump': 0.28, 'clearcoat': 0.12, 'sss': 0.00},
    'metal':         {'roughness': 0.22, 'metallic': 0.95, 'bump': 0.05, 'clearcoat': 0.00, 'sss': 0.00},
    'brushed_metal': {'roughness': 0.34, 'metallic': 0.92, 'bump': 0.18, 'clearcoat': 0.00, 'sss': 0.00},
    'ceramic':       {'roughness': 0.16, 'metallic': 0.00, 'bump': 0.02, 'clearcoat': 0.75, 'sss': 0.05},
    'glass':         {'roughness': 0.06, 'metallic': 0.00, 'bump': 0.00, 'clearcoat': 0.90, 'sss': 0.10},
    'rubber':        {'roughness': 0.76, 'metallic': 0.00, 'bump': 0.15, 'clearcoat': 0.00, 'sss': 0.00},
    'stone':         {'roughness': 0.84, 'metallic': 0.00, 'bump': 0.35, 'clearcoat': 0.00, 'sss': 0.00},
}

def _dpy_build_mat_args(col, roughness, metallic, em, surface, sss, clearcoat, bump):
    _surf_key = str(surface).strip().lower() if surface is not None else ''
    _preset = _DPY_SURFACE_PRESETS.get(_surf_key) if _surf_key else None
    if _preset is not None:
        _rgh = _clamp_unit(roughness) if roughness is not None else float(_preset['roughness'])
        _met = _clamp_unit(metallic) if metallic is not None else float(_preset['metallic'])
        _bmp = _clamp_unit(bump) if bump is not None else float(_preset['bump'])
        _ct = _clamp_unit(clearcoat) if clearcoat is not None else float(_preset['clearcoat'])
        _ss = _clamp_unit(sss) if sss is not None else float(_preset['sss'])
        return {
            'color': str(col),
            'metallic': _met,
            'roughness': _rgh,
            'emission': float(em),
            'use_pbr': True,
            'pbr_roughness': _rgh,
            'pbr_metallic': _met,
            'bump': _bmp,
            'clearcoat': _ct,
            'sss': _ss,
        }
    _rgh = _clamp_unit(roughness) if roughness is not None else 0.45
    _met = _clamp_unit(metallic) if metallic is not None else 0.1
    _has_pbr = (sss is not None) or (clearcoat is not None) or (bump is not None)
    return {
        'color': str(col),
        'metallic': _met,
        'roughness': _rgh,
        'emission': float(em),
        'use_pbr': _has_pbr,
        'pbr_roughness': _clamp_unit(roughness) if (_has_pbr and roughness is not None) else -1.0,
        'pbr_metallic': _clamp_unit(metallic) if (_has_pbr and metallic is not None) else -1.0,
        'bump': _clamp_unit(bump) if bump is not None else -1.0,
        'clearcoat': _clamp_unit(clearcoat) if clearcoat is not None else -1.0,
        'sss': _clamp_unit(sss) if sss is not None else -1.0,
    }

def _dpy_node_name(x):
    if isinstance(x, _DpyHandle):
        return x.name
    return str(x)

def _dpy_vec3(val, default_x=0.0, default_y=0.0, default_z=0.0):
    if val is None:
        return (float(default_x), float(default_y), float(default_z))
    if isinstance(val, (int, float)):
        v = float(val)
        return (v, v, v)
    return (float(val[0]), float(val[1]), float(val[2]))

def _dpy_resolve_keep_tool(keep_tool=False, delete_cutter=None):
    if delete_cutter is not None:
        return not bool(delete_cutter)
    return bool(keep_tool)

def _dpy_fmt_curve_points(points_csv, radius=None):
    raw = str(points_csv).strip()
    if radius is None or not raw:
        return raw
    _r = str(float(radius))
    parts = raw.split(';')
    out = []
    for seg in parts:
        st = seg.strip()
        if not st:
            continue
        cols = st.split(',')
        if len(cols) == 3:
            out.append(cols[0].strip() + ',' + cols[1].strip() + ',' + cols[2].strip() + ',' + _r)
        else:
            out.append(st)
    return ';'.join(out)

class _DpyPipeOp:
    def __init__(self, op, args=None):
        self.op = str(op)
        self.args = args if args is not None else {}

def _dpy_exec_bool(target_h, tool_obj, mode, at=None, keep_tool=False, smooth_k=0.0, resolution=40):
    _tn = target_h.name
    _dc = not bool(keep_tool)
    _sk = _clamp_smooth_k(smooth_k)
    _res = _clamp_sdf_res(resolution)
    _is_h = isinstance(tool_obj, _DpyHandle)
    _tool_name = _dpy_node_name(tool_obj)
    if at is not None and len(at) > 0:
        _meta = tool_obj._meta if _is_h else None
        for idx, off in enumerate(at):
            _ox, _oy, _oz = _dpy_vec3(off, 0.0, 0.0, 0.0)
            if _meta is not None:
                _tmp_nm = _next_pipe_tmp_name()
                add_part(
                    name=_tmp_nm,
                    kind=_meta['kind'],
                    pos=(_ox, _oy, _oz),
                    size=_meta['size'],
                    rot=_meta['rot'],
                    color=_meta['color'],
                    metallic=_meta['metallic'],
                    roughness=_meta['roughness'],
                    emission=_meta['emission']
                )
                if _sk > 0.0:
                    boolean_remesh(target_name=_tn, cutter_name=_tmp_nm, mode=mode, smooth_k=_sk, resolution=_res)
                    if _dc:
                        delete(name=_tmp_nm)
                else:
                    boolean_manifold(target_name=_tn, cutter_name=_tmp_nm, mode=mode, delete_cutter=_dc)
            else:
                move(_tool_name, _ox, _oy, _oz)
                _last = (idx == len(at) - 1)
                if _sk > 0.0:
                    boolean_remesh(target_name=_tn, cutter_name=_tool_name, mode=mode, smooth_k=_sk, resolution=_res)
                    if _dc and _last and _tool_name:
                        delete(name=_tool_name)
                else:
                    boolean_manifold(target_name=_tn, cutter_name=_tool_name, mode=mode, delete_cutter=(_dc and _last))
        if _meta is not None and _dc and _tool_name:
            delete(name=_tool_name)
    else:
        if _sk > 0.0:
            boolean_remesh(target_name=_tn, cutter_name=_tool_name, mode=mode, smooth_k=_sk, resolution=_res)
            if _dc and _tool_name:
                delete(name=_tool_name)
        else:
            boolean_manifold(target_name=_tn, cutter_name=_tool_name, mode=mode, delete_cutter=_dc)
    return target_h

def _dpy_exec_pipe_op(target_h, op, a):
    if op == 'cut':
        return _dpy_exec_bool(
            target_h, a['tool'], 'DIFFERENCE',
            at=a['at'], keep_tool=a['keep_tool'],
            smooth_k=a['smooth_k'], resolution=a['resolution']
        )
    elif op == 'join':
        return _dpy_exec_bool(
            target_h, a['tool'], 'UNION',
            at=a['at'], keep_tool=a['keep_tool'],
            smooth_k=a['smooth_k'], resolution=a['resolution']
        )
    elif op == 'intersect':
        return _dpy_exec_bool(
            target_h, a['tool'], 'INTERSECTION',
            at=None, keep_tool=a['keep_tool'],
            smooth_k=a['smooth_k'], resolution=a['resolution']
        )
    elif op == 'on':
        _base = a['base']
        _gap = float(a['gap'])
        if _base is None or str(_base) == '':
            _hy = target_h._half[1] * target_h._scl[1]
            _ny = _gap + _hy
            target_h._loc = (target_h._loc[0], _ny, target_h._loc[2])
            move(target_h.name, target_h._loc[0], _ny, target_h._loc[2])
        else:
            _tn = _dpy_node_name(_base)
            place_relative(
                child=target_h.name,
                target=_tn,
                relation=str(a['relation']),
                gap=_gap,
                offset_x=float(a['offset_x']),
                offset_z=float(a['offset_z']),
                face_target=bool(a['face_target'])
            )
            if isinstance(_base, _DpyHandle):
                _base_top = _base._loc[1] + (_base._half[1] * _base._scl[1])
                _child_hy = target_h._half[1] * target_h._scl[1]
                target_h._loc = (
                    _base._loc[0] + float(a['offset_x']),
                    _base_top + _gap + _child_hy,
                    _base._loc[2] + float(a['offset_z'])
                )
    elif op == 'align':
        _axis = str(a['axis']).strip().lower()
        _anchor = str(a['anchor']).strip().lower()
        _val = float(a['value'])
        _idx = 1
        if _axis == 'x':
            _idx = 0
        elif _axis == 'z':
            _idx = 2
        _h = target_h._half[_idx] * target_h._scl[_idx]
        if _anchor == 'min' or _anchor == 'bottom':
            _c = _val + _h
        elif _anchor == 'max' or _anchor == 'top':
            _c = _val - _h
        else:
            _c = _val
        _loc = [target_h._loc[0], target_h._loc[1], target_h._loc[2]]
        _loc[_idx] = _c
        target_h._loc = (_loc[0], _loc[1], _loc[2])
        move(target_h.name, _loc[0], _loc[1], _loc[2])
    elif op == 'mat':
        _col = str(a['color'])
        _met = float(a['metallic'])
        _rgh = float(a['roughness'])
        _em = float(a['emission'])
        if _em > 0.0:
            set_material(name=target_h.name, color=_col, metallic=_met, roughness=_rgh, emission=_em)
        else:
            set_material(name=target_h.name, color=_col, metallic=_met, roughness=_rgh)
        if a.get('use_pbr', False):
            customize_vault_material(
                object_name=target_h.name,
                roughness=float(a['pbr_roughness']),
                metallic=float(a['pbr_metallic']),
                bump=float(a['bump']),
                clearcoat=float(a['clearcoat']),
                sss=float(a['sss'])
            )
    elif op == 'repair':
        _ang = float(a['smooth_angle'])
        if _ang < 0.0:
            _ang = 0.0
        if _ang > 180.0:
            _ang = 180.0
        deform_and_clean(
            object_name=target_h.name,
            deform_type='NONE',
            amount=0.0,
            axis='Y',
            smoothing_angle_deg=_ang,
            op='NONE'
        )
    elif op == 'bevel_region':
        _p9e_emit({
            'k': 'bevel_region',
            'name': target_h.name,
            'region': str(a['region']),
            'amount': float(a['amount'])
        })
    elif op == 'inset_region':
        _p9e_emit({
            'k': 'inset_region',
            'name': target_h.name,
            'region': str(a['region']),
            'amount': float(a['amount']),
            'depth': float(a['depth'])
        })
    elif op == 'subdiv_crease':
        _p10c_emit({
            'k': 'subdiv_crease',
            'name': target_h.name,
            'levels': int(a['levels']),
            'crease': float(a['crease']),
            'angle_deg': float(a['angle_deg']),
            'region': str(a['region']),
            'limit_surface': bool(a['limit_surface'])
        })
    elif op == 'array_linear':
        _p11a_emit({
            'k': 'array_linear',
            'name': target_h.name,
            'count': int(a['count']),
            'offset': [float(a['offset'][0]), float(a['offset'][1]), float(a['offset'][2])],
            'rot_step': [float(a['rot_step'][0]), float(a['rot_step'][1]), float(a['rot_step'][2])],
            'scale_step': [float(a['scale_step'][0]), float(a['scale_step'][1]), float(a['scale_step'][2])],
            'merge': bool(a['merge'])
        })
    elif op == 'array_radial':
        _p11a_emit({
            'k': 'array_radial',
            'name': target_h.name,
            'count': int(a['count']),
            'radius': float(a['radius']),
            'axis': str(a['axis']),
            'sweep_deg': float(a['sweep_deg']),
            'align_radial': bool(a['align_radial']),
            'merge': bool(a['merge'])
        })
    elif op == 'array_grid':
        _p11a_emit({
            'k': 'array_grid',
            'name': target_h.name,
            'nx': int(a['nx']),
            'ny': int(a['ny']),
            'nz': int(a['nz']),
            'spacing': [float(a['spacing'][0]), float(a['spacing'][1]), float(a['spacing'][2])],
            'centered': bool(a['centered']),
            'merge': bool(a['merge'])
        })
    elif op == 'bend' or op == 'taper' or op == 'twist':
        _p11a_emit({
            'k': 'deform',
            'name': target_h.name,
            'mode': str(op),
            'amount': float(a['amount']),
            'axis': str(a['axis'])
        })
    elif op == 'turntable':
        _p11b_emit({
            'k': 'turntable',
            'name': target_h.name,
            'seconds': float(a['seconds']),
            'turns': float(a['turns']),
            'axis': str(a['axis']),
            'ease': str(a['ease']),
            'fps': int(a['fps']),
            'start_frame': int(a['start_frame'])
        })
    elif op == 'squash_stretch':
        _p12a_emit({
            'k': 'squash_stretch',
            'name': target_h.name,
            'seconds': float(a['seconds']),
            'squash': float(a['squash']),
            'stretch': float(a['stretch']),
            'anticipation': float(a['anticipation']),
            'cycles': int(a['cycles']),
            'fps': int(a['fps']),
            'start_frame': int(a['start_frame']),
            'ground_lock': bool(a['ground_lock'])
        })
    elif op == 'animate_arc':
        _p12a_emit({
            'k': 'animate_arc',
            'name': target_h.name,
            'to': a['to'],
            'delta': a['delta'],
            'seconds': float(a['seconds']),
            'arc_height': float(a['arc_height']),
            'anticipation': float(a['anticipation']),
            'overshoot': float(a['overshoot']),
            'bank_deg': float(a['bank_deg']),
            'auto_squash': bool(a['auto_squash']),
            'fps': int(a['fps']),
            'start_frame': int(a['start_frame'])
        })
    elif op == 'living_idle':
        _p12a_emit({
            'k': 'living_idle',
            'name': target_h.name,
            'seconds': float(a['seconds']),
            'breath_amp': float(a['breath_amp']),
            'sway_deg': float(a['sway_deg']),
            'cycle_sec': float(a['cycle_sec']),
            'seed': int(a['seed']),
            'fps': int(a['fps']),
            'start_frame': int(a['start_frame'])
        })
    elif op == 'mirror':
        _ax = str(a['axis']).upper()
        _nn = str(a['new_name'])
        _weld = bool(a['weld'])
        if _nn:
            mirror_part(source_name=target_h.name, new_name=_nn, axis=_ax)
        elif _weld:
            apply_mirror_weld(object_name=target_h.name, axis=_ax)
        else:
            mirror_part(source_name=target_h.name, new_name=target_h.name + '_Mirror', axis=_ax)
    elif op == 'smooth':
        _lvl = _clamp_smooth(a['levels'])
        target_h._smooth_levels = _lvl
        subdivide_smooth(object_name=target_h.name, levels=_lvl)
    elif op == 'shift':
        _nx = target_h._loc[0] + float(a['x'])
        _ny = target_h._loc[1] + float(a['y'])
        _nz = target_h._loc[2] + float(a['z'])
        target_h._loc = (_nx, _ny, _nz)
        move(target_h.name, _nx, _ny, _nz)
    elif op == 'turn':
        _rx = target_h._rot[0] + float(a['rx'])
        _ry = target_h._rot[1] + float(a['ry'])
        _rz = target_h._rot[2] + float(a['rz'])
        target_h._rot = (_rx, _ry, _rz)
        rotate(target_h.name, _rx, _ry, _rz)
    elif op == 'resize':
        _sx = target_h._scl[0] * float(a['sx'])
        _sy = target_h._scl[1] * float(a['sy'])
        _sz = target_h._scl[2] * float(a['sz'])
        target_h._scl = (_sx, _sy, _sz)
        scale(target_h.name, _sx, _sy, _sz)
    else:
        raise ValueError('Unknown dpy pipe op: ' + op)
    return target_h

class _DpyHandle:
    def __init__(self, name='', loc=None, rot=None, scl=None, half=None, segments=None, meta=None):
        self.name = str(name)
        self._loc = _dpy_vec3(loc, 0.0, 0.0, 0.0)
        self._rot = _dpy_vec3(rot, 0.0, 0.0, 0.0)
        self._scl = _dpy_vec3(scl, 1.0, 1.0, 1.0)
        self._half = _dpy_vec3(half, 0.5, 0.5, 0.5)
        self._segments = segments
        self._smooth_levels = 0
        self._meta = meta

    def __str__(self):
        return self.name

    def __or__(self, other):
        if not isinstance(other, _DpyPipeOp):
            raise TypeError('Expected a dpy pipe op on right side of |')
        return _dpy_exec_pipe_op(self, other.op, other.args)

    @property
    def location(self):
        return self._loc

    @location.setter
    def location(self, val):
        if isinstance(val, (int, float)):
            t = (float(val), float(val), float(val))
        else:
            t = (float(val[0]), float(val[1]), float(val[2]))
        self._loc = t
        move(self.name, t[0], t[1], t[2])

    @property
    def rotation(self):
        return self._rot

    @rotation.setter
    def rotation(self, val):
        if isinstance(val, (int, float)):
            t = (float(val), float(val), float(val))
        else:
            t = (float(val[0]), float(val[1]), float(val[2]))
        self._rot = t
        rotate(self.name, t[0], t[1], t[2])

    @property
    def scale(self):
        return self._scl

    @scale.setter
    def scale(self, val):
        if isinstance(val, (int, float)):
            s = float(val)
            t = (s, s, s)
        else:
            t = (float(val[0]), float(val[1]), float(val[2]))
        self._scl = t
        scale(self.name, t[0], t[1], t[2])

    def keyframe(self, frame=0):
        keyframe_transform(
            self.name, int(frame),
            self._loc[0], self._loc[1], self._loc[2],
            self._rot[0], self._rot[1], self._rot[2],
            self._scl[0], self._scl[1], self._scl[2]
        )

    @property
    def pos(self):
        return self._loc

    @pos.setter
    def pos(self, val):
        self.location = val

    @property
    def position(self):
        return self._loc

    @position.setter
    def position(self, val):
        self.location = val

    @property
    def rot(self):
        return self._rot

    @rot.setter
    def rot(self, val):
        self.rotation = val

def get(name=''):
    return _DpyHandle(name)

def active():
    return _DpyHandle(_active_name)

def _dpy_norm_kw(kw, rules):
    for src, dst in rules:
        if src in kw:
            v = kw[src]
            del kw[src]
            if dst not in kw:
                kw[dst] = v
    return kw

_orig_add_part = add_part
def add_part(*args, **kwargs):
    _dpy_norm_kw(kwargs, (('metalness', 'metallic'), ('position', 'pos'), ('location', 'pos'), ('rotation', 'rot')))
    if 'emissive' in kwargs:
        _ev = kwargs['emissive']
        del kwargs['emissive']
        if 'emission' in kwargs:
            if _ev > kwargs['emission']:
                kwargs['emission'] = _ev
        elif len(args) < 9:
            kwargs['emission'] = _ev
        else:
            kwargs['emissive'] = _ev
    return _orig_add_part(*args, **kwargs)

def _dpy_spawn_pipe(name, kind, size=(1.0, 1.0, 1.0), pos=(0.0, 0.0, 0.0), rot=(0.0, 0.0, 0.0), color=None, metallic=None, roughness=None, emission=0.0, parent='', ground=False, segments=None):
    _nm = str(name) if name is not None and str(name) else _next_pipe_name()
    _p = _dpy_vec3(pos, 0.0, 0.0, 0.0)
    _s = _dpy_vec3(size, 1.0, 1.0, 1.0)
    _r = _dpy_vec3(rot, 0.0, 0.0, 0.0)
    _col = str(color) if color is not None else '#94A3B8'
    _met = float(metallic) if metallic is not None else 0.0
    _rgh = float(roughness) if roughness is not None else 0.5
    _em = float(emission) if emission is not None else 0.0
    _seg = _clamp_seg(segments) if segments is not None else None
    _res = add_part(
        name=_nm,
        kind=kind,
        pos=_p,
        size=_s,
        rot=_r,
        color=_col,
        metallic=_met,
        roughness=_rgh,
        emission=_em,
        parent=str(parent),
        ground=bool(ground)
    )
    _out_name = str(_res) if _res is not None and str(_res) else _nm
    _meta = {
        'kind': kind,
        'size': _s,
        'rot': _r,
        'color': _col,
        'metallic': _met,
        'roughness': _rgh,
        'emission': _em
    }
    return _DpyHandle(_out_name, loc=_p, rot=_r, scl=(1.0, 1.0, 1.0), half=(_s[0] * 0.5, _s[1] * 0.5, _s[2] * 0.5), segments=_seg, meta=_meta)

def box(w=1.0, h=1.0, d=1.0, name=None, pos=(0.0, 0.0, 0.0), rot=(0.0, 0.0, 0.0), color=None, roughness=None, metallic=None, emission=0.0, size=None, parent='', ground=False):
    if isinstance(w, str):
        _nm = w
        _sz = size if size is not None else (1.0, 1.0, 1.0)
    else:
        _nm = name
        _sz = size if size is not None else (float(w), float(h), float(d))
    return _dpy_spawn_pipe(_nm, 'cube', size=_sz, pos=pos, rot=rot, color=color, metallic=metallic, roughness=roughness, emission=emission, parent=parent, ground=ground)

def sphere(r=0.5, segments=24, name=None, pos=(0.0, 0.0, 0.0), rot=(0.0, 0.0, 0.0), color=None, roughness=None, metallic=None, emission=0.0, size=None, parent='', ground=False):
    if isinstance(r, str):
        _nm = r
        _sz = size if size is not None else (1.0, 1.0, 1.0)
        _seg = _clamp_seg(segments if isinstance(segments, (int, float)) else 24)
    else:
        _nm = name
        _rad = float(r)
        _sz = size if size is not None else (_rad * 2.0, _rad * 2.0, _rad * 2.0)
        _seg = _clamp_seg(segments)
    return _dpy_spawn_pipe(_nm, 'sphere', size=_sz, pos=pos, rot=rot, color=color, metallic=metallic, roughness=roughness, emission=emission, parent=parent, ground=ground, segments=_seg)

def cyl(r=0.5, h=1.0, segments=24, name=None, pos=(0.0, 0.0, 0.0), rot=(0.0, 0.0, 0.0), color=None, roughness=None, metallic=None, emission=0.0, size=None, parent='', ground=False):
    if isinstance(r, str):
        _nm = r
        _sz = size if size is not None else (1.0, 1.0, 1.0)
        _seg = _clamp_seg(segments)
    else:
        _nm = name
        _rad = float(r)
        _sz = size if size is not None else (_rad * 2.0, float(h), _rad * 2.0)
        _seg = _clamp_seg(segments)
    return _dpy_spawn_pipe(_nm, 'cylinder', size=_sz, pos=pos, rot=rot, color=color, metallic=metallic, roughness=roughness, emission=emission, parent=parent, ground=ground, segments=_seg)

def cone(r=0.5, h=1.0, segments=24, name=None, pos=(0.0, 0.0, 0.0), rot=(0.0, 0.0, 0.0), color=None, roughness=None, metallic=None, emission=0.0, size=None, parent='', ground=False):
    if isinstance(r, str):
        _nm = r
        _sz = size if size is not None else (1.0, 1.0, 1.0)
        _seg = _clamp_seg(segments)
    else:
        _nm = name
        _rad = float(r)
        _sz = size if size is not None else (_rad * 2.0, float(h), _rad * 2.0)
        _seg = _clamp_seg(segments)
    return _dpy_spawn_pipe(_nm, 'cone', size=_sz, pos=pos, rot=rot, color=color, metallic=metallic, roughness=roughness, emission=emission, parent=parent, ground=ground, segments=_seg)

def torus(r=0.5, tube=0.15, segments=24, name=None, pos=(0.0, 0.0, 0.0), rot=(0.0, 0.0, 0.0), color=None, roughness=None, metallic=None, emission=0.0, size=None, parent='', ground=False):
    if isinstance(r, str):
        _nm = r
        _sz = size if size is not None else (1.0, 0.3, 1.0)
        _seg = _clamp_seg(segments)
    else:
        _nm = name
        _outer = (float(r) + float(tube)) * 2.0
        _sz = size if size is not None else (_outer, float(tube) * 2.0, _outer)
        _seg = _clamp_seg(segments)
    return _dpy_spawn_pipe(_nm, 'torus', size=_sz, pos=pos, rot=rot, color=color, metallic=metallic, roughness=roughness, emission=emission, parent=parent, ground=ground, segments=_seg)

def pipe(points_csv='', radius=None, segments=16, name=None, color=None, roughness=None, radial_sides=10, taper=False, profile='ROUND'):
    if isinstance(points_csv, _DpyHandle):
        return points_csv
    _raw = str(points_csv)
    if radius is None and color is None and roughness is None and ',' not in _raw and ';' not in _raw:
        return _DpyHandle(_raw)
    _nm = str(name) if name is not None and str(name) else _next_pipe_name()
    _seg = _clamp_seg(segments)
    _pts = _dpy_fmt_curve_points(_raw, radius)
    _res = add_curve_tube(name=_nm, points_csv=_pts, segments=_seg, radial_sides=int(radial_sides), taper=bool(taper), profile=str(profile))
    _out_name = str(_res) if _res is not None and str(_res) else _nm
    if color is not None or roughness is not None:
        set_material(
            name=_out_name,
            color=str(color) if color is not None else '#94A3B8',
            metallic=0.0,
            roughness=float(roughness) if roughness is not None else 0.5
        )
    _rad = float(radius) if radius is not None else 0.1
    return _DpyHandle(_out_name, half=(_rad, _rad, _rad), segments=_seg)

def cut(tool_or_target, tool=None, at=None, keep_tool=False, delete_cutter=None, smooth_k=0.0, resolution=40):
    _kt = _dpy_resolve_keep_tool(keep_tool, delete_cutter)
    if tool is not None:
        _tgt = tool_or_target if isinstance(tool_or_target, _DpyHandle) else _DpyHandle(str(tool_or_target))
        return _dpy_exec_bool(_tgt, tool, 'DIFFERENCE', at=at, keep_tool=_kt, smooth_k=smooth_k, resolution=resolution)
    return _DpyPipeOp('cut', {'tool': tool_or_target, 'at': at, 'keep_tool': _kt, 'smooth_k': float(smooth_k), 'resolution': int(resolution)})

def join(tool_or_target, tool=None, at=None, keep_tool=False, delete_cutter=None, smooth_k=0.0, resolution=40):
    _kt = _dpy_resolve_keep_tool(keep_tool, delete_cutter)
    if tool is not None:
        _tgt = tool_or_target if isinstance(tool_or_target, _DpyHandle) else _DpyHandle(str(tool_or_target))
        return _dpy_exec_bool(_tgt, tool, 'UNION', at=at, keep_tool=_kt, smooth_k=smooth_k, resolution=resolution)
    return _DpyPipeOp('join', {'tool': tool_or_target, 'at': at, 'keep_tool': _kt, 'smooth_k': float(smooth_k), 'resolution': int(resolution)})

def intersect(tool_or_target, tool=None, keep_tool=False, delete_cutter=None, smooth_k=0.0, resolution=40):
    _kt = _dpy_resolve_keep_tool(keep_tool, delete_cutter)
    if tool is not None:
        _tgt = tool_or_target if isinstance(tool_or_target, _DpyHandle) else _DpyHandle(str(tool_or_target))
        return _dpy_exec_bool(_tgt, tool, 'INTERSECTION', at=None, keep_tool=_kt, smooth_k=smooth_k, resolution=resolution)
    return _DpyPipeOp('intersect', {'tool': tool_or_target, 'keep_tool': _kt, 'smooth_k': float(smooth_k), 'resolution': int(resolution)})

def on(base_or_target=None, base=None, gap=0.0, relation='on_top', offset_x=0.0, offset_z=0.0, face_target=False):
    if base is not None:
        _tgt = base_or_target if isinstance(base_or_target, _DpyHandle) else _DpyHandle(str(base_or_target))
        return _dpy_exec_pipe_op(_tgt, 'on', {'base': base, 'gap': float(gap), 'relation': str(relation), 'offset_x': float(offset_x), 'offset_z': float(offset_z), 'face_target': bool(face_target)})
    return _DpyPipeOp('on', {'base': base_or_target, 'gap': float(gap), 'relation': str(relation), 'offset_x': float(offset_x), 'offset_z': float(offset_z), 'face_target': bool(face_target)})

def align(axis_or_target, anchor='center', value=0.0, value_opt=None):
    if isinstance(axis_or_target, _DpyHandle) or value_opt is not None:
        _tgt = axis_or_target if isinstance(axis_or_target, _DpyHandle) else _DpyHandle(str(axis_or_target))
        _v = float(value_opt) if value_opt is not None else 0.0
        return _dpy_exec_pipe_op(_tgt, 'align', {'axis': anchor, 'anchor': value, 'value': _v})
    return _DpyPipeOp('align', {'axis': axis_or_target, 'anchor': anchor, 'value': float(value)})

def mat(color_or_target='#38BDF8', color=None, roughness=None, metallic=None, emission=0.0, emissive=0.0, surface='', sss=None, clearcoat=None, bump=None):
    _em = float(emission)
    _ev = float(emissive)
    if _ev > _em:
        _em = _ev
    if isinstance(color_or_target, _DpyHandle):
        _col = str(color) if color is not None else '#38BDF8'
        _args = _dpy_build_mat_args(_col, roughness, metallic, _em, surface, sss, clearcoat, bump)
        return _dpy_exec_pipe_op(color_or_target, 'mat', _args)
    if isinstance(color_or_target, str) and not color_or_target.startswith('#') and color is not None:
        _args = _dpy_build_mat_args(str(color), roughness, metallic, _em, surface, sss, clearcoat, bump)
        return _dpy_exec_pipe_op(_DpyHandle(color_or_target), 'mat', _args)
    _col = str(color) if color is not None else str(color_or_target)
    _args = _dpy_build_mat_args(_col, roughness, metallic, _em, surface, sss, clearcoat, bump)
    return _DpyPipeOp('mat', _args)

def repair(target=None, smooth_angle=60.0):
    _ang = float(smooth_angle)
    if _ang < 0.0:
        _ang = 0.0
    if _ang > 180.0:
        _ang = 180.0
    if isinstance(target, _DpyHandle):
        return _dpy_exec_pipe_op(target, 'repair', {'smooth_angle': _ang})
    if isinstance(target, str) and target:
        return _dpy_exec_pipe_op(_DpyHandle(target), 'repair', {'smooth_angle': _ang})
    return _DpyPipeOp('repair', {'smooth_angle': _ang})

def smooth(levels_or_target=1, levels=None):
    if isinstance(levels_or_target, _DpyHandle):
        _lvl = _clamp_smooth(levels if levels is not None else 1)
        return _dpy_exec_pipe_op(levels_or_target, 'smooth', {'levels': _lvl})
    if isinstance(levels_or_target, str) and levels is not None:
        return _dpy_exec_pipe_op(_DpyHandle(levels_or_target), 'smooth', {'levels': _clamp_smooth(levels)})
    _lvl = _clamp_smooth(levels if levels is not None else levels_or_target)
    return _DpyPipeOp('smooth', {'levels': _lvl})

def shift(x=0.0, y=0.0, z=0.0, z_opt=None):
    if isinstance(x, _DpyHandle):
        if isinstance(y, (tuple, list)):
            _dx, _dy, _dz = _dpy_vec3(y, 0.0, 0.0, 0.0)
        else:
            _dx, _dy, _dz = (float(y), float(z), float(z_opt if z_opt is not None else 0.0))
        return _dpy_exec_pipe_op(x, 'shift', {'x': _dx, 'y': _dy, 'z': _dz})
    if isinstance(x, (tuple, list)):
        _dx, _dy, _dz = _dpy_vec3(x, 0.0, 0.0, 0.0)
    else:
        _dx, _dy, _dz = (float(x), float(y), float(z))
    return _DpyPipeOp('shift', {'x': _dx, 'y': _dy, 'z': _dz})

def turn(rx=0.0, ry=0.0, rz=0.0, rz_opt=None):
    if isinstance(rx, _DpyHandle):
        if isinstance(ry, (tuple, list)):
            _drx, _dry, _drz = _dpy_vec3(ry, 0.0, 0.0, 0.0)
        else:
            _drx, _dry, _drz = (float(ry), float(rz), float(rz_opt if rz_opt is not None else 0.0))
        return _dpy_exec_pipe_op(rx, 'turn', {'rx': _drx, 'ry': _dry, 'rz': _drz})
    if isinstance(rx, (tuple, list)):
        _drx, _dry, _drz = _dpy_vec3(rx, 0.0, 0.0, 0.0)
    else:
        _drx, _dry, _drz = (float(rx), float(ry), float(rz))
    return _DpyPipeOp('turn', {'rx': _drx, 'ry': _dry, 'rz': _drz})

def resize(sx=1.0, sy=None, sz=None, sz_opt=None):
    if isinstance(sx, _DpyHandle):
        if isinstance(sy, (tuple, list)):
            _dsx, _dsy, _dsz = _dpy_vec3(sy, 1.0, 1.0, 1.0)
        else:
            _dsx = float(sy) if sy is not None else 1.0
            _dsy = _dsx if sz is None else float(sz)
            _dsz = _dsx if sz_opt is None else float(sz_opt)
        return _dpy_exec_pipe_op(sx, 'resize', {'sx': _dsx, 'sy': _dsy, 'sz': _dsz})
    if isinstance(sx, (tuple, list)):
        _dsx, _dsy, _dsz = _dpy_vec3(sx, 1.0, 1.0, 1.0)
    else:
        _dsx = float(sx)
        _dsy = _dsx if sy is None else float(sy)
        _dsz = _dsx if sz is None else float(sz)
    return _DpyPipeOp('resize', {'sx': _dsx, 'sy': _dsy, 'sz': _dsz})

_orig_mirror = mirror
def mirror(axis_or_target='x', axis=None, weld=True, new_name=''):
    if isinstance(axis_or_target, _DpyHandle):
        _ax = str(axis if axis is not None else 'x')
        return _dpy_exec_pipe_op(axis_or_target, 'mirror', {'axis': _ax, 'weld': bool(weld), 'new_name': str(new_name)})
    if new_name:
        _ax = str(axis if axis is not None else (axis_or_target if str(axis_or_target).lower() in ('x', 'y', 'z') else 'x'))
        return _DpyPipeOp('mirror', {'axis': _ax, 'weld': bool(weld), 'new_name': str(new_name)})
    _s = str(axis_or_target)
    if axis is None and _s.lower() in ('x', 'y', 'z'):
        return _DpyPipeOp('mirror', {'axis': _s, 'weld': bool(weld), 'new_name': ''})
    if axis is not None and _s:
        _orig_mirror(_s, str(axis))
        return _DpyPipeOp('mirror', {'axis': str(axis), 'weld': False, 'new_name': _s})
    return _DpyPipeOp('mirror', {'axis': str(axis if axis is not None else 'x'), 'weld': bool(weld), 'new_name': _s})

_orig_add_loft_limb = add_loft_limb
def add_loft_limb(*args, **kwargs):
    _dpy_norm_kw(kwargs, (('metalness', 'metallic'), ('position', 'pos'), ('location', 'pos'), ('rotation', 'rot')))
    return _orig_add_loft_limb(*args, **kwargs)

_orig_add_loft_profile = add_loft_profile
def add_loft_profile(*args, **kwargs):
    _dpy_norm_kw(kwargs, (('position', 'pos'), ('location', 'pos')))
    return _orig_add_loft_profile(*args, **kwargs)

_orig_add_grid_surface = add_grid_surface
def add_grid_surface(*args, **kwargs):
    _dpy_norm_kw(kwargs, (('position', 'pos'), ('location', 'pos')))
    return _orig_add_grid_surface(*args, **kwargs)

_orig_set_material = set_material
def set_material(*args, **kwargs):
    _dpy_norm_kw(kwargs, (('metalness', 'metallic'),))
    _em = None
    if 'emissive' in kwargs:
        _em = kwargs['emissive']
        del kwargs['emissive']
    if 'emission' in kwargs:
        if _em is None or kwargs['emission'] > _em:
            _em = kwargs['emission']
        del kwargs['emission']
    _res = _orig_set_material(*args, **kwargs)
    if _em is not None and _em > 0.0:
        _nm = args[0] if len(args) > 0 else (kwargs['name'] if 'name' in kwargs else '')
        _col = args[1] if len(args) > 1 else (kwargs['color'] if 'color' in kwargs else '#FFFFFF')
        set_emission(name=_nm, strength=_em, color_hex=_col)
    return _res

def checkpoint(tag='default'):
    _t = str(tag) if tag is not None and str(tag) else 'default'
    audit_scene(directive='checkpoint:' + _t)
    return _t

def rollback(tag='default'):
    _t = str(tag) if tag is not None and str(tag) else 'default'
    audit_scene(directive='rollback:' + _t)
    return _t

def lint_scene(profile='visual', fail_on_error=False):
    _p = 'strict' if str(profile).lower() == 'strict' else 'visual'
    _f = '1' if bool(fail_on_error) else '0'
    return audit_scene(directive='lint:' + _p + ':' + _f)

def assert_grounded(name='', tol=0.05, rollback_tag='default'):
    _nm = _dpy_node_name(name)
    _rb = str(rollback_tag) if rollback_tag is not None and str(rollback_tag) else 'default'
    return audit_scene(ground_tol=float(tol), directive='assert_grounded:' + _nm + ':' + _rb)

def assert_clearance(a='', b='', min_gap=0.0, rollback_tag='default'):
    _an = _dpy_node_name(a)
    _bn = _dpy_node_name(b)
    _rb = str(rollback_tag) if rollback_tag is not None and str(rollback_tag) else 'default'
    return audit_scene(ground_tol=float(min_gap), directive='assert_clearance:' + _an + '|' + _bn + '|' + _rb)

def assert_connected(rollback_tag='default'):
    _rb = str(rollback_tag) if rollback_tag is not None and str(rollback_tag) else 'default'
    return audit_scene(directive='assert_connected:' + _rb)

def _p9e_clamp_int(v, lo, hi):
    n = int(v)
    if n < lo:
        return lo
    if n > hi:
        return hi
    return n

def _p9e_clamp_float(v, lo, hi):
    f = float(v)
    if f < lo:
        return lo
    if f > hi:
        return hi
    return f

def _p9e_esc_str(s):
    out = []
    for ch in str(s):
        if ch == '\\':
            out.append('\\\\')
        elif ch == '"':
            out.append('\\"')
        elif ch == '\n':
            out.append('\\n')
        elif ch == '\r':
            out.append('\\r')
        elif ch == '\t':
            out.append('\\t')
        else:
            out.append(ch)
    return '"' + ''.join(out) + '"'

def _p9e_json(obj):
    if obj is None:
        return 'null'
    if isinstance(obj, bool):
        return 'true' if obj else 'false'
    if isinstance(obj, int):
        return str(obj)
    if isinstance(obj, float):
        if obj != obj:
            return '0.0'
        return str(round(obj, 5))
    if isinstance(obj, str):
        return _p9e_esc_str(obj)
    if isinstance(obj, (list, tuple)):
        return '[' + ','.join([_p9e_json(x) for x in obj]) + ']'
    if isinstance(obj, dict):
        items = []
        for k in obj:
            items.append(_p9e_esc_str(str(k)) + ':' + _p9e_json(obj[k]))
        return '{' + ','.join(items) + '}'
    return _p9e_esc_str(str(obj))

def _p9e_emit(payload):
    return audit_scene(directive='p9e:' + _p9e_json(payload))

def _p9e_pairs(pts):
    out = []
    if pts is None:
        return out
    for i, p in enumerate(pts):
        if i >= 256:
            break
        out.append([round(float(p[0]), 5), round(float(p[1]), 5)])
    return out

def _p9e_vec3_list(pts):
    out = []
    if pts is None:
        return out
    for i, p in enumerate(pts):
        if i >= 256:
            break
        out.append([round(float(p[0]), 5), round(float(p[1]), 5), round(float(p[2]), 5)])
    return out

def _p9e_bounds2d(pairs):
    if not pairs:
        return (0.5, 0.5)
    min_x = pairs[0][0]
    max_x = pairs[0][0]
    min_z = pairs[0][1]
    max_z = pairs[0][1]
    for p in pairs:
        if p[0] < min_x:
            min_x = p[0]
        if p[0] > max_x:
            max_x = p[0]
        if p[1] < min_z:
            min_z = p[1]
        if p[1] > max_z:
            max_z = p[1]
    return (max(0.01, (max_x - min_x) * 0.5), max(0.01, (max_z - min_z) * 0.5))

def rect2d(w=1.0, d=1.0, cx=0.0, cz=0.0):
    hw = float(w) * 0.5
    hd = float(d) * 0.5
    ox = float(cx)
    oz = float(cz)
    return [(ox - hw, oz + hd), (ox + hw, oz + hd), (ox + hw, oz - hd), (ox - hw, oz - hd)]

def circle2d(r=0.5, segments=24, cx=0.0, cz=0.0):
    import math as _p9e_m
    seg = _p9e_clamp_int(segments, 8, 48)
    rad = float(r)
    ox = float(cx)
    oz = float(cz)
    out = []
    for i in range(seg):
        a = (2.0 * _p9e_m.pi * i) / float(seg)
        out.append((ox + _p9e_m.cos(a) * rad, oz - _p9e_m.sin(a) * rad))
    return out

def slot2d(length=1.0, width=0.3, segments=16):
    import math as _p9e_m
    seg = _p9e_clamp_int(segments, 8, 48)
    half_seg = max(4, seg // 2)
    r = max(0.002, float(width) * 0.5)
    straight = max(0.0, float(length) * 0.5 - r)
    out = []
    for i in range(half_seg + 1):
        a = -_p9e_m.pi * 0.5 + (_p9e_m.pi * i) / float(half_seg)
        out.append((straight + _p9e_m.cos(a) * r, -_p9e_m.sin(a) * r))
    for i in range(half_seg + 1):
        a = _p9e_m.pi * 0.5 + (_p9e_m.pi * i) / float(half_seg)
        out.append((-straight + _p9e_m.cos(a) * r, -_p9e_m.sin(a) * r))
    return out

def poly2d(sides=6, r=0.5, cx=0.0, cz=0.0):
    import math as _p9e_m
    n = _p9e_clamp_int(sides, 3, 48)
    rad = float(r)
    ox = float(cx)
    oz = float(cz)
    out = []
    for i in range(n):
        a = (2.0 * _p9e_m.pi * i) / float(n)
        out.append((ox + _p9e_m.cos(a) * rad, oz - _p9e_m.sin(a) * rad))
    return out

def extrude2d(points_2d, depth=0.2, holes=None, bevel=0.0, name=None, pos=(0, 0, 0), color='#94A3B8', roughness=0.5, metallic=0.0, surface=''):
    _nm = str(name) if name is not None and str(name) else _next_pipe_tmp_name()
    _pts = _p9e_pairs(points_2d)
    _holes = []
    if holes is not None:
        for h in holes:
            _hp = _p9e_pairs(h)
            if len(_hp) >= 3:
                _holes.append(_hp)
    _d = max(0.004, float(depth))
    _px, _py, _pz = _dpy_vec3(pos, 0.0, 0.0, 0.0)
    _p9e_emit({
        'k': 'extrude2d',
        'name': _nm,
        'pts': _pts,
        'holes': _holes,
        'depth': _d,
        'bevel': max(0.0, float(bevel)),
        'pos': [_px, _py, _pz],
        'color': str(color),
        'roughness': float(roughness),
        'metallic': float(metallic),
        'surface': str(surface)
    })
    _hx, _hz = _p9e_bounds2d(_pts)
    return _DpyHandle(_nm, loc=(_px, _py, _pz), half=(_hx, _d * 0.5, _hz))

def revolve(profile_rz, segments=24, name=None, pos=(0, 0, 0), color='#94A3B8', roughness=0.5, metallic=0.0, surface=''):
    _nm = str(name) if name is not None and str(name) else _next_pipe_tmp_name()
    _prof = _p9e_pairs(profile_rz)
    _seg = _p9e_clamp_int(segments, 8, 48)
    _px, _py, _pz = _dpy_vec3(pos, 0.0, 0.0, 0.0)
    _p9e_emit({
        'k': 'revolve',
        'name': _nm,
        'profile': _prof,
        'segments': _seg,
        'pos': [_px, _py, _pz],
        'color': str(color),
        'roughness': float(roughness),
        'metallic': float(metallic),
        'surface': str(surface)
    })
    _max_r = 0.25
    _min_y = 0.0
    _max_y = 0.5
    if _prof:
        _max_r = max(0.01, max([abs(p[0]) for p in _prof]))
        _min_y = min([p[1] for p in _prof])
        _max_y = max([p[1] for p in _prof])
    _hy = max(0.01, (_max_y - _min_y) * 0.5)
    return _DpyHandle(_nm, loc=(_px, _py, _pz), half=(_max_r, _hy, _max_r))

def sweep(profile_2d, path_3d, closed=False, name=None, pos=(0, 0, 0), color='#94A3B8', roughness=0.5, metallic=0.0, surface=''):
    _nm = str(name) if name is not None and str(name) else _next_pipe_tmp_name()
    _prof = _p9e_pairs(profile_2d)
    _path = _p9e_vec3_list(path_3d)
    _px, _py, _pz = _dpy_vec3(pos, 0.0, 0.0, 0.0)
    _p9e_emit({
        'k': 'sweep',
        'name': _nm,
        'profile': _prof,
        'path': _path,
        'closed': bool(closed),
        'pos': [_px, _py, _pz],
        'color': str(color),
        'roughness': float(roughness),
        'metallic': float(metallic),
        'surface': str(surface)
    })
    _hx, _hz = _p9e_bounds2d(_prof)
    _hy = 0.5
    if _path:
        _ys = [p[1] for p in _path]
        _hy = max(0.01, (max(_ys) - min(_ys)) * 0.5 + _hz)
    return _DpyHandle(_nm, loc=(_px, _py, _pz), half=(_hx, _hy, _hz))

def gear(teeth=16, module=0.05, height=0.12, bore=0.0, name=None, pos=(0, 0, 0), color='#94A3B8', roughness=0.35, metallic=0.85, surface=''):
    _nm = str(name) if name is not None and str(name) else _next_pipe_tmp_name()
    _z = _p9e_clamp_int(teeth, 6, 96)
    _m = max(0.002, float(module))
    _h = max(0.005, float(height))
    _px, _py, _pz = _dpy_vec3(pos, 0.0, 0.0, 0.0)
    _p9e_emit({
        'k': 'gear',
        'name': _nm,
        'teeth': _z,
        'module': _m,
        'height': _h,
        'bore': max(0.0, float(bore)),
        'pos': [_px, _py, _pz],
        'color': str(color),
        'roughness': float(roughness),
        'metallic': float(metallic),
        'surface': str(surface)
    })
    _ro = (_m * _z * 0.5) + _m
    return _DpyHandle(_nm, loc=(_px, _py, _pz), half=(_ro, _h * 0.5, _ro))

def thread(r_minor=0.08, r_major=0.10, pitch=0.04, turns=6, segments=24, name=None, pos=(0, 0, 0), color='#94A3B8', roughness=0.30, metallic=0.90, surface=''):
    _nm = str(name) if name is not None and str(name) else _next_pipe_tmp_name()
    _t = _p9e_clamp_int(turns, 1, 24)
    _seg = _p9e_clamp_int(segments, 8, 48)
    _rmin = max(0.002, float(r_minor))
    _rmaj = max(_rmin + 0.002, float(r_major))
    _p = max(0.004, float(pitch))
    _px, _py, _pz = _dpy_vec3(pos, 0.0, 0.0, 0.0)
    _p9e_emit({
        'k': 'thread',
        'name': _nm,
        'r_minor': _rmin,
        'r_major': _rmaj,
        'pitch': _p,
        'turns': _t,
        'segments': _seg,
        'pos': [_px, _py, _pz],
        'color': str(color),
        'roughness': float(roughness),
        'metallic': float(metallic),
        'surface': str(surface)
    })
    _hy = (_t * _p) * 0.5
    return _DpyHandle(_nm, loc=(_px, _py, _pz), half=(_rmaj, _hy, _rmaj))

def bevel_region(region_or_target='top', amount=0.02, region=None):
    if isinstance(amount, str):
        _tgt = region_or_target if isinstance(region_or_target, _DpyHandle) else _DpyHandle(str(region_or_target))
        _amt = float(region) if isinstance(region, (int, float)) else 0.02
        return _dpy_exec_pipe_op(_tgt, 'bevel_region', {'region': str(amount), 'amount': _p9e_clamp_float(_amt, 0.002, 0.45)})
    if isinstance(region_or_target, _DpyHandle):
        _reg = str(region if region is not None else 'top')
        return _dpy_exec_pipe_op(region_or_target, 'bevel_region', {'region': _reg, 'amount': _p9e_clamp_float(amount, 0.002, 0.45)})
    if region is not None and isinstance(region_or_target, str):
        return _dpy_exec_pipe_op(_DpyHandle(region_or_target), 'bevel_region', {'region': str(region), 'amount': _p9e_clamp_float(amount, 0.002, 0.45)})
    return _DpyPipeOp('bevel_region', {'region': str(region_or_target), 'amount': _p9e_clamp_float(amount, 0.002, 0.45)})

def inset_region(region_or_target='top', amount=0.05, depth=0.0, region=None):
    if isinstance(amount, str):
        _tgt = region_or_target if isinstance(region_or_target, _DpyHandle) else _DpyHandle(str(region_or_target))
        _amt = float(depth) if (isinstance(depth, (int, float)) and float(depth) > 0.0) else 0.05
        _dep = float(region) if isinstance(region, (int, float)) else 0.0
        return _dpy_exec_pipe_op(_tgt, 'inset_region', {'region': str(amount), 'amount': _p9e_clamp_float(_amt, 0.002, 0.45), 'depth': _p9e_clamp_float(_dep, -0.5, 0.5)})
    if isinstance(region_or_target, _DpyHandle):
        _reg = str(region if region is not None else 'top')
        return _dpy_exec_pipe_op(region_or_target, 'inset_region', {'region': _reg, 'amount': _p9e_clamp_float(amount, 0.002, 0.45), 'depth': _p9e_clamp_float(depth, -0.5, 0.5)})
    if region is not None and isinstance(region_or_target, str):
        return _dpy_exec_pipe_op(_DpyHandle(region_or_target), 'inset_region', {'region': str(region), 'amount': _p9e_clamp_float(amount, 0.002, 0.45), 'depth': _p9e_clamp_float(depth, -0.5, 0.5)})
    return _DpyPipeOp('inset_region', {'region': str(region_or_target), 'amount': _p9e_clamp_float(amount, 0.002, 0.45), 'depth': _p9e_clamp_float(depth, -0.5, 0.5)})

def _p9f_emit(payload):
    return audit_scene(directive='p9f:' + _p9e_json(payload))

def studio_lighting(preset='three_point', intensity=1.0, replace_all=False):
    _p = str(preset) if preset is not None and str(preset) else 'three_point'
    _s = _p9e_clamp_float(intensity, 0.2, 3.0)
    return _p9f_emit({'k': 'studio_lighting', 'preset': _p, 'intensity': _s, 'replace_all': bool(replace_all)})

def auto_frame(target=None, angle='three_quarter', lens_mm=50.0, fill=0.72):
    _tgt = ''
    if isinstance(target, _DpyHandle):
        _tgt = target.name
    elif isinstance(target, str):
        _tgt = target
    _ang = str(angle) if angle is not None and str(angle) else 'three_quarter'
    _lens = _p9e_clamp_float(lens_mm, 18.0, 135.0)
    _fill = _p9e_clamp_float(fill, 0.45, 0.90)
    return _p9f_emit({'k': 'auto_frame', 'target': _tgt, 'angle': _ang, 'lens_mm': _lens, 'fill': _fill})

def lookdev_audit():
    return _p9f_emit({'k': 'lookdev_audit'})

def _p10a_emit(payload):
    return audit_scene(directive='p10a:' + _p9e_json(payload))

def render_pathtrace(width=640, height=360, samples=24, bounces=4, denoise=True, exposure=1.0, out=''):
    _w = int(_p9e_clamp_float(width, 64.0, 1280.0))
    _h = int(_p9e_clamp_float(height, 64.0, 1280.0))
    _spp = int(_p9e_clamp_float(samples, 4.0, 64.0))
    _bnc = int(_p9e_clamp_float(bounces, 1.0, 6.0))
    _exp = _p9e_clamp_float(exposure, 0.1, 8.0)
    _out = str(out) if out is not None else ''
    return _p10a_emit({
        'k': 'render_pathtrace',
        'width': _w,
        'height': _h,
        'samples': _spp,
        'bounces': _bnc,
        'denoise': bool(denoise),
        'exposure': _exp,
        'out': _out
    })

def _p10b_emit(payload):
    return audit_scene(directive='p10b:' + _p9e_json(payload))

def import_fbx(path='', scale=1.0, name_prefix=''):
    _s = _p9e_clamp_float(scale, 0.0001, 1000.0)
    return _p10b_emit({
        'k': 'import_fbx',
        'path': str(path) if path is not None else '',
        'scale': _s,
        'name_prefix': str(name_prefix) if name_prefix is not None else ''
    })

def export_usdz(path=''):
    return _p10b_emit({
        'k': 'export_usdz',
        'path': str(path) if path is not None else ''
    })

def export_3mf(path='', unit='millimeter'):
    _u = str(unit) if unit is not None and str(unit) else 'millimeter'
    return _p10b_emit({
        'k': 'export_3mf',
        'path': str(path) if path is not None else '',
        'unit': _u
    })

def _p10c_emit(payload):
    return audit_scene(directive='p10c:' + _p9e_json(payload))

def subdiv_crease(target_or_levels=None, levels=None, crease=None, angle_deg=None, region='', limit_surface=True):
    _reg = str(region) if region is not None else ''
    _lim = bool(limit_surface)
    _is_target = isinstance(target_or_levels, _DpyHandle) or isinstance(target_or_levels, str)
    if _is_target:
        _tgt = target_or_levels if isinstance(target_or_levels, _DpyHandle) else _DpyHandle(str(target_or_levels))
        _lvl = int(_p9e_clamp_float(levels if levels is not None else 2, 1.0, 3.0))
        _crs = _p9e_clamp_float(crease if crease is not None else 0.75, 0.0, 1.0)
        _ang = _p9e_clamp_float(angle_deg if angle_deg is not None else 35.0, 5.0, 175.0)
        return _dpy_exec_pipe_op(_tgt, 'subdiv_crease', {
            'levels': _lvl,
            'crease': _crs,
            'angle_deg': _ang,
            'region': _reg,
            'limit_surface': _lim
        })
    if target_or_levels is not None and levels is not None and crease is None:
        _lvl = int(_p9e_clamp_float(target_or_levels, 1.0, 3.0))
        _crs = _p9e_clamp_float(levels, 0.0, 1.0)
        _ang = _p9e_clamp_float(angle_deg if angle_deg is not None else 35.0, 5.0, 175.0)
    elif target_or_levels is not None and levels is not None and crease is not None and angle_deg is None:
        _lvl = int(_p9e_clamp_float(target_or_levels, 1.0, 3.0))
        _crs = _p9e_clamp_float(levels, 0.0, 1.0)
        _ang = _p9e_clamp_float(crease, 5.0, 175.0)
    else:
        _lvl = int(_p9e_clamp_float(levels if levels is not None else (target_or_levels if target_or_levels is not None else 2), 1.0, 3.0))
        _crs = _p9e_clamp_float(crease if crease is not None else 0.75, 0.0, 1.0)
        _ang = _p9e_clamp_float(angle_deg if angle_deg is not None else 35.0, 5.0, 175.0)
    return _DpyPipeOp('subdiv_crease', {
        'levels': _lvl,
        'crease': _crs,
        'angle_deg': _ang,
        'region': _reg,
        'limit_surface': _lim
    })

def _p11a_emit(payload):
    return audit_scene(directive='p11a:' + _p9e_json(payload))

def _p11a_vec3(v, dx=0.0, dy=0.0, dz=0.0):
    if v is None:
        return (float(dx), float(dy), float(dz))
    if isinstance(v, (int, float)):
        _f = float(v)
        return (_f, _f, _f)
    return (float(v[0]), float(v[1]), float(v[2]))

_p11a_orig_array_linear = array_linear
_p11a_orig_array_radial = array_radial
_p11a_legacy_kinds = ('cube', 'sphere', 'uv_sphere', 'cylinder', 'cone', 'pyramid', 'plane', 'torus', 'capsule', 'circle')

def array_linear(target_or_count=None, count=None, offset=None, rot_step=None, scale_step=None, merge=True, kind=None, prefix=None, startX=None, startY=None, startZ=None, stepX=None, stepY=None, stepZ=None, rotStepY=None, sx=None, sy=None, sz=None, color=None):
    _is_legacy = (kind is not None or prefix is not None or startX is not None or startY is not None or startZ is not None or stepX is not None or stepY is not None or stepZ is not None or rotStepY is not None or sx is not None or sy is not None or sz is not None or color is not None)
    if not _is_legacy and isinstance(target_or_count, str) and target_or_count.strip().lower() in _p11a_legacy_kinds:
        _is_legacy = True
    if _is_legacy:
        return _p11a_orig_array_linear(
            kind=kind if kind is not None else (target_or_count if isinstance(target_or_count, str) else 'cube'),
            prefix=prefix if prefix is not None else 'Item',
            count=int(count if count is not None else 5),
            startX=float(startX if startX is not None else 0.0),
            startY=float(startY if startY is not None else 0.5),
            startZ=float(startZ if startZ is not None else 0.0),
            stepX=float(stepX if stepX is not None else 1.5),
            stepY=float(stepY if stepY is not None else 0.0),
            stepZ=float(stepZ if stepZ is not None else 0.0),
            rotStepY=float(rotStepY if rotStepY is not None else 0.0),
            sx=float(sx if sx is not None else 1.0),
            sy=float(sy if sy is not None else 1.0),
            sz=float(sz if sz is not None else 1.0),
            color=color if color is not None else '#38BDF8'
        )
    _off = _p11a_vec3(offset, 1.0, 0.0, 0.0)
    _rot = _p11a_vec3(rot_step, 0.0, 0.0, 0.0)
    _scl = _p11a_vec3(scale_step, 1.0, 1.0, 1.0)
    if isinstance(target_or_count, _DpyHandle) or isinstance(target_or_count, str):
        _tgt = target_or_count if isinstance(target_or_count, _DpyHandle) else _DpyHandle(str(target_or_count))
        _cnt = int(_p9e_clamp_float(count if count is not None else 4, 1.0, 200.0))
        return _dpy_exec_pipe_op(_tgt, 'array_linear', {'count': _cnt, 'offset': _off, 'rot_step': _rot, 'scale_step': _scl, 'merge': bool(merge)})
    _cnt = int(_p9e_clamp_float(count if count is not None else (target_or_count if target_or_count is not None else 4), 1.0, 200.0))
    return _DpyPipeOp('array_linear', {'count': _cnt, 'offset': _off, 'rot_step': _rot, 'scale_step': _scl, 'merge': bool(merge)})

def array_radial(target_or_count=None, count=None, radius=0.5, axis='y', sweep_deg=360.0, align_radial=True, merge=True, kind=None, prefix=None, centerX=None, centerY=None, centerZ=None, sx=None, sy=None, sz=None, color=None):
    _is_legacy = (kind is not None or prefix is not None or centerX is not None or centerY is not None or centerZ is not None or sx is not None or sy is not None or sz is not None or color is not None)
    if not _is_legacy and isinstance(target_or_count, str) and target_or_count.strip().lower() in _p11a_legacy_kinds:
        _is_legacy = True
    if _is_legacy:
        return _p11a_orig_array_radial(
            kind=kind if kind is not None else (target_or_count if isinstance(target_or_count, str) else 'cylinder'),
            prefix=prefix if prefix is not None else 'Pillar',
            count=int(count if count is not None else 8),
            radius=float(radius),
            centerX=float(centerX if centerX is not None else 0.0),
            centerY=float(centerY if centerY is not None else 0.0),
            centerZ=float(centerZ if centerZ is not None else 0.0),
            sx=float(sx if sx is not None else 0.5),
            sy=float(sy if sy is not None else 2.5),
            sz=float(sz if sz is not None else 0.5),
            color=color if color is not None else '#D4AF37'
        )
    _rad = _p9e_clamp_float(radius, 0.0, 100.0)
    _ax = str(axis).strip().lower() if axis is not None else 'y'
    _swp = _p9e_clamp_float(sweep_deg, 1.0, 360.0)
    if isinstance(target_or_count, _DpyHandle) or isinstance(target_or_count, str):
        _tgt = target_or_count if isinstance(target_or_count, _DpyHandle) else _DpyHandle(str(target_or_count))
        _cnt = int(_p9e_clamp_float(count if count is not None else 6, 1.0, 200.0))
        return _dpy_exec_pipe_op(_tgt, 'array_radial', {'count': _cnt, 'radius': _rad, 'axis': _ax, 'sweep_deg': _swp, 'align_radial': bool(align_radial), 'merge': bool(merge)})
    _cnt = int(_p9e_clamp_float(count if count is not None else (target_or_count if target_or_count is not None else 6), 1.0, 200.0))
    return _DpyPipeOp('array_radial', {'count': _cnt, 'radius': _rad, 'axis': _ax, 'sweep_deg': _swp, 'align_radial': bool(align_radial), 'merge': bool(merge)})

def array_grid(target_or_nx=None, nx=None, ny=None, nz=None, spacing=(1.0, 1.0, 1.0), centered=True, merge=True):
    _spc = _p11a_vec3(spacing, 1.0, 1.0, 1.0)
    if isinstance(target_or_nx, _DpyHandle) or isinstance(target_or_nx, str):
        _tgt = target_or_nx if isinstance(target_or_nx, _DpyHandle) else _DpyHandle(str(target_or_nx))
        _nx = int(_p9e_clamp_float(nx if nx is not None else 2, 1.0, 20.0))
        _ny = int(_p9e_clamp_float(ny if ny is not None else 1, 1.0, 20.0))
        _nz = int(_p9e_clamp_float(nz if nz is not None else 2, 1.0, 20.0))
        return _dpy_exec_pipe_op(_tgt, 'array_grid', {'nx': _nx, 'ny': _ny, 'nz': _nz, 'spacing': _spc, 'centered': bool(centered), 'merge': bool(merge)})
    if target_or_nx is not None and nx is not None and nz is None:
        _nx = int(_p9e_clamp_float(target_or_nx, 1.0, 20.0))
        _ny = int(_p9e_clamp_float(nx, 1.0, 20.0))
        _nz = int(_p9e_clamp_float(ny if ny is not None else 1, 1.0, 20.0))
    else:
        _nx = int(_p9e_clamp_float(nx if nx is not None else (target_or_nx if target_or_nx is not None else 2), 1.0, 20.0))
        _ny = int(_p9e_clamp_float(ny if ny is not None else 1, 1.0, 20.0))
        _nz = int(_p9e_clamp_float(nz if nz is not None else 2, 1.0, 20.0))
    return _DpyPipeOp('array_grid', {'nx': _nx, 'ny': _ny, 'nz': _nz, 'spacing': _spc, 'centered': bool(centered), 'merge': bool(merge)})

def scatter_surface(host, instance, count=24, min_dist=0.0, max_slope_deg=90.0, align_normal=True, scale_range=(1.0, 1.0), seed=42, merge=True, name=''):
    _hn = _dpy_node_name(host)
    _in = _dpy_node_name(instance)
    _sr = (float(scale_range[0]), float(scale_range[1])) if isinstance(scale_range, (list, tuple)) and len(scale_range) >= 2 else (float(scale_range), float(scale_range))
    _nm = str(name) if name is not None and str(name) else (_in + '_Scatter')
    _p11a_emit({
        'k': 'scatter_surface',
        'host': _hn,
        'instance': _in,
        'count': int(_p9e_clamp_float(count, 1.0, 250.0)),
        'min_dist': _p9e_clamp_float(min_dist, 0.0, 100.0),
        'max_slope_deg': _p9e_clamp_float(max_slope_deg, 0.0, 180.0),
        'align_normal': bool(align_normal),
        'scale_range': [_sr[0], _sr[1]],
        'seed': int(seed),
        'merge': bool(merge),
        'name': _nm
    })
    return _DpyHandle(_nm)

def _p11a_deform(op, target_or_amount, amount, axis, default_amt):
    _ax = str(axis).strip().lower() if axis is not None else 'y'
    if isinstance(target_or_amount, _DpyHandle) or isinstance(target_or_amount, str):
        _tgt = target_or_amount if isinstance(target_or_amount, _DpyHandle) else _DpyHandle(str(target_or_amount))
        _amt = float(amount if amount is not None else default_amt)
        return _dpy_exec_pipe_op(_tgt, op, {'amount': _amt, 'axis': _ax})
    _amt = float(amount if amount is not None else (target_or_amount if target_or_amount is not None else default_amt))
    return _DpyPipeOp(op, {'amount': _amt, 'axis': _ax})

def bend(target_or_amount=None, amount=None, axis='y'):
    return _p11a_deform('bend', target_or_amount, amount, axis, 45.0)

def taper(target_or_amount=None, amount=None, axis='y'):
    return _p11a_deform('taper', target_or_amount, amount, axis, 0.3)

def twist(target_or_amount=None, amount=None, axis='y'):
    return _p11a_deform('twist', target_or_amount, amount, axis, 90.0)

def _p11b_emit(payload):
    return audit_scene(directive='p11b:' + _p9e_json(payload))

def turntable(target_or_seconds=None, seconds=None, turns=1.0, axis='y', ease='linear', fps=30, start_frame=0):
    _ax = str(axis).strip().lower() if axis is not None else 'y'
    _ez = str(ease).strip().lower() if ease is not None else 'linear'
    _trn = _p9e_clamp_float(turns, -10.0, 10.0)
    _fps = int(_p9e_clamp_float(fps, 12.0, 60.0))
    _sf = int(start_frame) if int(start_frame) >= 0 else 0
    if isinstance(target_or_seconds, _DpyHandle) or isinstance(target_or_seconds, str):
        _tgt = target_or_seconds if isinstance(target_or_seconds, _DpyHandle) else _DpyHandle(str(target_or_seconds))
        _sec = _p9e_clamp_float(seconds if seconds is not None else 4.0, 0.5, 30.0)
        return _dpy_exec_pipe_op(_tgt, 'turntable', {
            'seconds': _sec,
            'turns': _trn,
            'axis': _ax,
            'ease': _ez,
            'fps': _fps,
            'start_frame': _sf
        })
    _sec = _p9e_clamp_float(seconds if seconds is not None else (target_or_seconds if target_or_seconds is not None else 4.0), 0.5, 30.0)
    return _DpyPipeOp('turntable', {
        'seconds': _sec,
        'turns': _trn,
        'axis': _ax,
        'ease': _ez,
        'fps': _fps,
        'start_frame': _sf
    })

def camera_orbit(target=None, seconds=5.0, sweep_deg=360.0, elevation_deg=22.0, lens_mm=50.0, fill=0.72, dolly_zoom=0.0, fps=30, start_frame=0):
    _tgt = _dpy_node_name(target) if target is not None else ''
    _sec = _p9e_clamp_float(seconds, 0.5, 30.0)
    _swp = _p9e_clamp_float(sweep_deg, -720.0, 720.0)
    _elv = _p9e_clamp_float(elevation_deg, -15.0, 80.0)
    _lns = _p9e_clamp_float(lens_mm, 18.0, 135.0)
    _fll = _p9e_clamp_float(fill, 0.45, 0.90)
    _dly = _p9e_clamp_float(dolly_zoom, -0.5, 0.8)
    _fps = int(_p9e_clamp_float(fps, 12.0, 60.0))
    _sf = int(start_frame) if int(start_frame) >= 0 else 0
    _p11b_emit({
        'k': 'camera_orbit',
        'target': _tgt,
        'seconds': _sec,
        'sweep_deg': _swp,
        'elevation_deg': _elv,
        'lens_mm': _lns,
        'fill': _fll,
        'dolly_zoom': _dly,
        'fps': _fps,
        'start_frame': _sf
    })
    return _DpyHandle('Studio_Hero_Cam')

def spring_follow(leader, follower, stiffness=18.0, damping=4.5, seconds=4.0, fps=24, start_frame=0):
    _ld = _dpy_node_name(leader)
    _fl = _dpy_node_name(follower)
    _stf = _p9e_clamp_float(stiffness, 1.0, 200.0)
    _dmp = _p9e_clamp_float(damping, 0.2, 50.0)
    _sec = _p9e_clamp_float(seconds, 0.5, 30.0)
    _fps = int(_p9e_clamp_float(fps, 12.0, 60.0))
    _sf = int(start_frame) if int(start_frame) >= 0 else 0
    _p11b_emit({
        'k': 'spring_follow',
        'leader': _ld,
        'follower': _fl,
        'stiffness': _stf,
        'damping': _dmp,
        'seconds': _sec,
        'fps': _fps,
        'start_frame': _sf
    })
    return _DpyHandle(_fl)

def _p12a_emit(payload):
    return audit_scene(directive='p12a:' + _p9e_json(payload))

def _p12a_vec3_opt(v):
    if v is None:
        return None
    return [float(v[0]), float(v[1]), float(v[2])]

def shot_list(shots, fps=24, start_frame=0, clear_existing=True):
    _norm = []
    if shots is not None:
        for _s in shots:
            if not isinstance(_s, dict):
                continue
            _item = {}
            for _k in _s:
                _v = _s[_k]
                if _k == 'target' and _v is not None:
                    _item[_k] = _dpy_node_name(_v)
                elif (_k == 'cam_start' or _k == 'cam_end' or _k == 'look_start' or _k == 'look_end') and _v is not None:
                    _item[_k] = [float(_v[0]), float(_v[1]), float(_v[2])]
                else:
                    _item[_k] = _v
            _norm.append(_item)
    _fps = int(_p9e_clamp_float(fps, 12.0, 60.0))
    _sf = int(start_frame) if int(start_frame) >= 0 else 0
    return _p12a_emit({
        'k': 'shot_list',
        'shots': _norm,
        'fps': _fps,
        'start_frame': _sf,
        'clear_existing': bool(clear_existing)
    })

def squash_stretch(obj=None, seconds=1.0, squash=0.75, stretch=1.28, anticipation=0.18, cycles=1, fps=24, start_frame=0, ground_lock=True):
    _args = {
        'seconds': _p9e_clamp_float(seconds, 0.2, 20.0),
        'squash': _p9e_clamp_float(squash, 0.45, 0.98),
        'stretch': _p9e_clamp_float(stretch, 1.02, 1.85),
        'anticipation': _p9e_clamp_float(anticipation, 0.0, 0.35),
        'cycles': int(_p9e_clamp_float(cycles, 1.0, 10.0)),
        'fps': int(_p9e_clamp_float(fps, 12.0, 60.0)),
        'start_frame': int(start_frame) if int(start_frame) >= 0 else 0,
        'ground_lock': bool(ground_lock)
    }
    if obj is None:
        return _DpyPipeOp('squash_stretch', _args)
    _tgt = obj if isinstance(obj, _DpyHandle) else _DpyHandle(_dpy_node_name(obj))
    return _dpy_exec_pipe_op(_tgt, 'squash_stretch', _args)

def animate_arc(obj=None, to=None, delta=None, seconds=1.5, arc_height=1.2, anticipation=0.15, overshoot=0.12, bank_deg=10.0, auto_squash=True, fps=24, start_frame=0):
    _args = {
        'to': _p12a_vec3_opt(to),
        'delta': _p12a_vec3_opt(delta),
        'seconds': _p9e_clamp_float(seconds, 0.25, 20.0),
        'arc_height': _p9e_clamp_float(arc_height, -10.0, 25.0),
        'anticipation': _p9e_clamp_float(anticipation, 0.0, 0.35),
        'overshoot': _p9e_clamp_float(overshoot, 0.0, 0.30),
        'bank_deg': _p9e_clamp_float(bank_deg, -45.0, 45.0),
        'auto_squash': bool(auto_squash),
        'fps': int(_p9e_clamp_float(fps, 12.0, 60.0)),
        'start_frame': int(start_frame) if int(start_frame) >= 0 else 0
    }
    if obj is None:
        return _DpyPipeOp('animate_arc', _args)
    _tgt = obj if isinstance(obj, _DpyHandle) else _DpyHandle(_dpy_node_name(obj))
    return _dpy_exec_pipe_op(_tgt, 'animate_arc', _args)

def living_idle(obj=None, seconds=4.0, breath_amp=0.025, sway_deg=2.5, cycle_sec=2.6, seed=1, fps=24, start_frame=0):
    _args = {
        'seconds': _p9e_clamp_float(seconds, 0.5, 30.0),
        'breath_amp': _p9e_clamp_float(breath_amp, 0.002, 0.15),
        'sway_deg': _p9e_clamp_float(sway_deg, 0.0, 20.0),
        'cycle_sec': _p9e_clamp_float(cycle_sec, 0.6, 10.0),
        'seed': int(seed),
        'fps': int(_p9e_clamp_float(fps, 12.0, 60.0)),
        'start_frame': int(start_frame) if int(start_frame) >= 0 else 0
    }
    if obj is None:
        return _DpyPipeOp('living_idle', _args)
    _tgt = obj if isinstance(obj, _DpyHandle) else _DpyHandle(_dpy_node_name(obj))
    return _dpy_exec_pipe_op(_tgt, 'living_idle', _args)

def _p12m_str_list(items):
    if items is None:
        return None
    if isinstance(items, str):
        return [items] if len(items) > 0 else None
    if isinstance(items, _DpyHandle):
        return [_dpy_node_name(items)]
    _out = []
    for _x in items:
        if _x is not None:
            _out.append(_dpy_node_name(_x) if isinstance(_x, _DpyHandle) else str(_x))
    return _out if len(_out) > 0 else None

def join_parts(parts=None, prefix=None, name='Joined_Mesh', exclude=None, keep_originals=False, weld_tol=0.0, center_pivot_ground=True, bake_crevice_ao=True):
    _nm = str(name) if name is not None and len(str(name)) > 0 else 'Joined_Mesh'
    _pfx = str(prefix) if prefix is not None and len(str(prefix)) > 0 else None
    _p12a_emit({
        'k': 'join_parts',
        'parts': _p12m_str_list(parts),
        'prefix': _pfx,
        'name': _nm,
        'exclude': _p12m_str_list(exclude),
        'keep_originals': bool(keep_originals),
        'weld_tol': _p9e_clamp_float(weld_tol, 0.0, 0.25),
        'center_pivot_ground': bool(center_pivot_ground),
        'bake_crevice_ao': bool(bake_crevice_ao)
    })
    return _DpyHandle(_nm)

def auto_rig_assembly(parts=None, prefix=None, name='Rigged_Model', template='HUMAN', voxel_res=40, exclude=None, keep_originals=False, weld_tol=0.0, bake_crevice_ao=True):
    _nm = str(name) if name is not None and len(str(name)) > 0 else 'Rigged_Model'
    _pfx = str(prefix) if prefix is not None and len(str(prefix)) > 0 else None
    _tpl = str(template) if template is not None and len(str(template)) > 0 else 'HUMAN'
    _vr = int(_p9e_clamp_float(voxel_res, 16.0, 64.0))
    _p12a_emit({
        'k': 'auto_rig_assembly',
        'parts': _p12m_str_list(parts),
        'prefix': _pfx,
        'name': _nm,
        'template': _tpl,
        'voxel_res': _vr,
        'exclude': _p12m_str_list(exclude),
        'keep_originals': bool(keep_originals),
        'weld_tol': _p9e_clamp_float(weld_tol, 0.0, 0.25),
        'center_pivot_ground': True,
        'bake_crevice_ao': bool(bake_crevice_ao)
    })
    return _DpyHandle(_nm)
)PY";

void hardenSandboxAndRegisterDpy() {
    py_Callbacks* cb = py_callbacks();
    cb->importfile = sandboxImportFile;
    cb->lazyimport = nullptr;
    cb->print = sandboxPrint;
    cb->flush = sandboxFlush;
    cb->getchr = sandboxGetChr;

    // Strip any IO, raw-memory, watchdog-bypass, sleep, or recursion-limit hooks
    if (py_GlobalRef builtins = py_getmodule("builtins")) {
        py_deldict(builtins, py_name("open"));
        py_deldict(builtins, py_name("input"));
    }
    if (py_GlobalRef pkpyMod = py_getmodule("pkpy")) {
        py_deldict(pkpyMod, py_name("watchdog_begin"));
        py_deldict(pkpyMod, py_name("watchdog_end"));
        py_deldict(pkpyMod, py_name("set_output_handler"));
    }
    if (py_GlobalRef stdcMod = py_getmodule("stdc")) {
        py_cleardict(stdcMod);
        py_newstr(py_emplacedict(stdcMod, py_name("__name__")), "stdc");
    }
    if (py_GlobalRef timeMod = py_getmodule("time")) {
        py_deldict(timeMod, py_name("sleep"));
    }
    if (py_GlobalRef sysMod = py_getmodule("sys")) {
        py_deldict(sysMod, py_name("setrecursionlimit"));
    }
    if (py_GlobalRef importlibMod = py_getmodule("importlib")) {
        py_deldict(importlibMod, py_name("reload"));
    }

    py_GlobalRef dpy = py_newmodule("dpy");
    // NOTE: PocketPy v2.2.0 `py_newfunction()` only allows literal defaults (num, str, bool, None, tuple).
    // NEVER use `[]` or `{}` in signatures — PocketPy aborts with SIGABRT on invalid signature syntax!
    // Every function includes at least one default so PocketPy compiles it as FuncType_NORMAL (supports kwargs).
    py_bind(dpy, "add_primitive(kind='cube', name='', x=0.0, y=0.0, z=0.0, rx=0.0, ry=0.0, rz=0.0, sx=1.0, sy=1.0, sz=1.0, color='#38BDF8')", dpy_add_primitive);
    py_bind(dpy, "add_camera(name='Script Cam', x=0.0, y=2.0, z=6.0, fov=45.0, make_active=True)", dpy_add_camera);
    py_bind(dpy, "create_mesh(name='CustomMesh', vertices=None, faces=None, color='#38BDF8')", dpy_create_mesh);
    py_bind(dpy, "add_terrain(name='Terrain', size=16.0, height=3.5, seed=42, resolution=24, color='#4D7C52')", dpy_add_terrain);
    py_bind(dpy, "array_linear(kind='cube', prefix='Item', count=5, startX=0.0, startY=0.5, startZ=0.0, stepX=1.5, stepY=0.0, stepZ=0.0, rotStepY=0.0, sx=1.0, sy=1.0, sz=1.0, color='#38BDF8')", dpy_array_linear);
    py_bind(dpy, "array_radial(kind='cylinder', prefix='Pillar', count=8, radius=5.0, centerX=0.0, centerY=0.0, centerZ=0.0, sx=0.5, sy=2.5, sz=0.5, color='#D4AF37')", dpy_array_radial);
    py_bind(dpy, "scatter(kind='cone', prefix='Prop', count=20, radius=10.0, seed=7, minScale=0.7, maxScale=1.6, color='#2E7D32')", dpy_scatter);
    py_bind(dpy, "move(name='', x=0.0, y=0.0, z=0.0)", dpy_move);
    py_bind(dpy, "rotate(name='', rx=0.0, ry=0.0, rz=0.0)", dpy_rotate);
    py_bind(dpy, "scale(name='', sx=1.0, sy=None, sz=None)", dpy_scale);
    py_bind(dpy, "delete(name='')", dpy_delete);
    py_bind(dpy, "set_material(name='', color='#38BDF8', metallic=0.1, roughness=0.45)", dpy_set_material);
    py_bind(dpy, "set_physics(name='', dynamic=True, mass=1.0, bounciness=0.45)", dpy_set_physics);
    py_bind(dpy, "add_cloth(preset='flag', name='Cloth', x=0.0, y=2.5, z=0.0, wind=4.0)", dpy_add_cloth);
    py_bind(dpy, "keyframe(name='', frame=0, x=0.0, y=0.0, z=0.0)", dpy_keyframe);
    py_bind(dpy, "animate_orbit(name='', centerX=0.0, centerY=1.5, centerZ=0.0, radius=6.0, startFrame=0, endFrame=120, loops=1.0)", dpy_animate_orbit);
    py_bind(dpy, "camera_look_at(camName='', targetName='', follow=False, height_offset=1.15)", dpy_camera_look_at);
    py_bind(dpy, "camera_shake(camName='', preset='handheld', intensity=0.5)", dpy_camera_shake);
    py_bind(dpy, "camera_cut(frame=0, camName='Camera 1', blendFrames=0)", dpy_camera_cut);

    // Blender-Style Modifiers (9)
    py_bind(dpy, "mirror(name='', axis='X')", dpy_mirror);
    py_bind(dpy, "subdivide(name='', iterations=1, smooth=0.45)", dpy_subdivide);
    py_bind(dpy, "deform(name='', mode='twist', factor=1.0, axis='Y')", dpy_deform);
    py_bind(dpy, "solidify(name='', thickness=0.12)", dpy_solidify);
    py_bind(dpy, "decimate(name='', ratio=0.5)", dpy_decimate);
    py_bind(dpy, "merge(names=None, out_name='MergedMesh')", dpy_merge);
    py_bind(dpy, "bevel(name='', amount=0.08)", dpy_bevel);
    py_bind(dpy, "displace(name='', strength=0.15, freq=2.5, seed=42)", dpy_displace);
    py_bind(dpy, "auto_uv(name='', mode='box')", dpy_auto_uv);

    // Geometry Nodes & Follow-Path Animation (7)
    py_bind(dpy, "create_lathe(name='Lathe', points=None, segments=24, color='#D97706')", dpy_create_lathe);
    py_bind(dpy, "create_tube(name='Tube', points=None, radius=0.12, color='#38BDF8', radial_segments=12, steps=24)", dpy_create_tube);
    py_bind(dpy, "add_tree(name='Tree', style='mango', x=0.0, y=0.0, z=0.0, seed=7, height=3.2)", dpy_add_tree);
    py_bind(dpy, "add_cloud(name='Cloud', x=0.0, y=3.5, z=0.0, radius=1.2, seed=11)", dpy_add_cloud);
    py_bind(dpy, "add_rock(name='Rock', x=0.0, y=0.0, z=0.0, radius=1.0, seed=11)", dpy_add_rock);
    py_bind(dpy, "emit_particles(preset='flower_petals', count=24, radius=4.0, start_frame=0, end_frame=90, seed=13)", dpy_emit_particles);
    py_bind(dpy, "animate_along_path(name='', points=None, start_frame=0, end_frame=90, auto_orient=True)", dpy_animate_along_path);

    // A-to-Z Full Director API (18 new ops)
    py_bind(dpy, "clear_scene()", dpy_clear_scene);
    py_bind(dpy, "set_timeline(total_frames=180, fps=30)", dpy_set_timeline);
    py_bind(dpy, "set_sky(preset='VILLAGE_SUNSET')", dpy_set_sky);
    py_bind(dpy, "set_green_screen(enabled=True)", dpy_set_green_screen);
    py_bind(dpy, "add_light(kind='POINT', name='Key_Light', x=4.0, y=6.0, z=4.0, color='#FFF8E7', intensity=1.6)", dpy_add_light);
    py_bind(dpy, "add_text3d(text='TITLE', name='Title_3D', x=0.0, y=3.2, z=0.0, color='#F59E0B', scale=1.0)", dpy_add_text3d);
    py_bind(dpy, "add_character(name='Aarav', style='desi_hero', x=0.0, y=0.0, z=0.0, rot_y=0.0)", dpy_add_character);
    py_bind(dpy, "apply_preset(name='', preset_id='fb_walk', start_frame=0, duration=60, loop=True)", dpy_apply_preset);
    py_bind(dpy, "pose_bone(name='', bone='head', rx=0.0, ry=0.0, rz=0.0, frame=0)", dpy_pose_bone);
    py_bind(dpy, "set_expression(name='', mood='HAPPY', start_frame=0, duration=90)", dpy_set_expression);
    py_bind(dpy, "set_speaker(name='')", dpy_set_speaker);
    py_bind(dpy, "set_camera_fov(name='', fov=45.0, frame=-1)", dpy_set_camera_fov);
    py_bind(dpy, "camera_roll(name='', deg=0.0)", dpy_camera_roll);
    py_bind(dpy, "parent(child_name='', parent_name='', bone_name='')", dpy_parent);
    py_bind(dpy, "set_visibility(name='', visible=True, frame=0)", dpy_set_visibility);
    py_bind(dpy, "keyframe_transform(name='', frame=0, x=0.0, y=0.0, z=0.0, rx=0.0, ry=0.0, rz=0.0, sx=1.0, sy=1.0, sz=1.0)", dpy_keyframe_transform);
    py_bind(dpy, "bake_physics(start_frame=0, end_frame=120)", dpy_bake_physics);
    py_bind(dpy, "bake_ragdoll(name='', impulse=3.5, start_frame=0, end_frame=120)", dpy_bake_ragdoll);

    // 18 Pro Mesh Modifiers
    py_bind(dpy, "wireframe(name='', thickness=0.04)", dpy_wireframe);
    py_bind(dpy, "voxel_remesh(name='', voxel_size=0.22)", dpy_voxel_remesh);
    py_bind(dpy, "low_poly_facet(name='', jitter=0.0)", dpy_low_poly_facet);
    py_bind(dpy, "cast_sphere(name='', factor=0.8)", dpy_cast_sphere);
    py_bind(dpy, "inflate(name='', amount=0.12)", dpy_inflate);
    py_bind(dpy, "ground_snap(name='')", dpy_ground_snap);
    py_bind(dpy, "explode_pieces(name='', pieces=8, spread=1.2)", dpy_explode_pieces);
    py_bind(dpy, "squash_stretch(name='', amount=0.35, axis='Y')", dpy_squash_stretch);
    py_bind(dpy, "snap_to_terrain(name='', terrain_name='', align_slope=False)", dpy_snap_to_terrain);
    py_bind(dpy, "auto_smooth(name='', angle_deg=35.0)", dpy_auto_smooth);
    py_bind(dpy, "clean_mesh(name='', merge_dist=0.001)", dpy_clean_mesh);
    py_bind(dpy, "screw_helix(name='', turns=2.0, height=2.5, steps=24)", dpy_screw_helix);
    py_bind(dpy, "shear(name='', amount=0.4, axis='X', along='Y')", dpy_shear);
    py_bind(dpy, "flip_normals(name='')", dpy_flip_normals);
    py_bind(dpy, "bulge(name='', strength=0.35, axis='Y')", dpy_bulge);
    py_bind(dpy, "paint_gradient(name='', bottom_color='#1E3A8A', top_color='#F59E0B', axis='Y')", dpy_paint_gradient);
    py_bind(dpy, "uv_transform(name='', scale_u=2.0, scale_v=2.0, offset_u=0.0, offset_v=0.0, rotate_deg=0.0)", dpy_uv_transform);
    py_bind(dpy, "normalize_scale(name='', target_size=2.0)", dpy_normalize_scale);

    // 37 Indian Story & Architecture Generators
    py_bind(dpy, "add_stairs(name='Stairs', steps=8, width=2.0, height=2.2, depth=3.0, x=0.0, y=0.0, z=0.0, color='#CBD5E1')", dpy_add_stairs);
    py_bind(dpy, "add_arch(name='Arch', width=3.0, height=3.4, thickness=0.45, x=0.0, y=0.0, z=0.0, color='#D4B483')", dpy_add_arch);
    py_bind(dpy, "add_house(name='Village_House', width=3.6, depth=3.2, height=2.4, x=0.0, y=0.0, z=0.0, wall_color='#F5E6CA', roof_color='#B45309')", dpy_add_house);
    py_bind(dpy, "add_water(name='Pond', width=8.0, depth=8.0, x=0.0, y=0.05, z=0.0, color='#0EA5E9')", dpy_add_water);
    py_bind(dpy, "add_fence(name='Fence', length=6.0, height=1.1, posts=6, x=0.0, y=0.0, z=0.0, color='#8B5A2B')", dpy_add_fence);
    py_bind(dpy, "add_road(name='Village_Road', length=12.0, width=3.2, x=0.0, y=0.02, z=0.0, color='#57534E')", dpy_add_road);
    py_bind(dpy, "add_gear(name='Gear', teeth=12, radius=1.0, thickness=0.25, x=0.0, y=1.0, z=0.0, color='#94A3B8')", dpy_add_gear);
    py_bind(dpy, "add_temple_tower(name='Mandir_Shikhara', height=6.5, width=3.2, x=0.0, y=0.0, z=0.0, color='#E6A15C')", dpy_add_temple_tower);
    py_bind(dpy, "add_well(name='Village_Well', radius=1.2, height=1.1, x=0.0, y=0.0, z=0.0, color='#9CA3AF')", dpy_add_well);
    py_bind(dpy, "add_campfire(name='Campfire', radius=0.8, x=0.0, y=0.0, z=0.0)", dpy_add_campfire);
    py_bind(dpy, "add_boat(name='Desi_Boat', length=3.8, width=1.2, x=0.0, y=0.0, z=0.0, color='#92400E')", dpy_add_boat);
    py_bind(dpy, "add_grass_patch(name='Grass_Patch', radius=2.5, blades=24, x=0.0, y=0.0, z=0.0, color='#22C55E')", dpy_add_grass_patch);
    py_bind(dpy, "add_lamp_post(name='Lamp_Post', height=4.2, x=0.0, y=0.0, z=0.0, add_light=True, color='#334155')", dpy_add_lamp_post);
    py_bind(dpy, "add_charpai(name='Charpai', length=1.9, width=0.95, x=0.0, y=0.0, z=0.0, color='#A16207')", dpy_add_charpai);
    py_bind(dpy, "add_signboard(name='Signboard', width=1.6, height=1.8, x=0.0, y=0.0, z=0.0, color='#B45309')", dpy_add_signboard);
    py_bind(dpy, "add_handpump(name='Handpump', height=1.35, x=0.0, y=0.0, z=0.0, color='#1D4ED8')", dpy_add_handpump);
    py_bind(dpy, "add_haystack(name='Haystack', radius=1.4, height=1.8, x=0.0, y=0.0, z=0.0, color='#EAB308')", dpy_add_haystack);
    py_bind(dpy, "add_tea_stall(name='Chai_Stall', width=2.8, depth=1.8, height=2.5, x=0.0, y=0.0, z=0.0, color='#D97706')", dpy_add_tea_stall);
    py_bind(dpy, "add_temple_bell(name='Temple_Bell', scale=1.0, x=0.0, y=2.6, z=0.0, color='#F59E0B')", dpy_add_temple_bell);
    py_bind(dpy, "add_chulha(name='Mitti_Chulha', scale=1.0, x=0.0, y=0.0, z=0.0, color='#A8A29E')", dpy_add_chulha);
    py_bind(dpy, "add_school_desk(name='School_Desk', width=1.4, x=0.0, y=0.0, z=0.0, color='#92400E')", dpy_add_school_desk);
    py_bind(dpy, "add_bullock_cart(name='Bullock_Cart', x=0.0, y=0.0, z=0.0, scale=1.0, color='#92400E')", dpy_add_bullock_cart);
    py_bind(dpy, "add_auto_rickshaw(name='Auto_Rickshaw', x=0.0, y=0.0, z=0.0, scale=1.0, color='#16A34A')", dpy_add_auto_rickshaw);
    py_bind(dpy, "add_tractor(name='Village_Tractor', x=0.0, y=0.0, z=0.0, scale=1.0, color='#DC2626')", dpy_add_tractor);
    py_bind(dpy, "add_bicycle(name='Desi_Bicycle', x=0.0, y=0.0, z=0.0, scale=1.0, color='#1E293B')", dpy_add_bicycle);
    py_bind(dpy, "add_jeep(name='Village_Jeep', x=0.0, y=0.0, z=0.0, scale=1.0, color='#3F6212')", dpy_add_jeep);
    py_bind(dpy, "add_cow(name='Desi_Cow', x=0.0, y=0.0, z=0.0, scale=1.0, color='#F8FAFC')", dpy_add_cow);
    py_bind(dpy, "add_dog(name='Village_Dog', x=0.0, y=0.0, z=0.0, scale=1.0, color='#B45309')", dpy_add_dog);
    py_bind(dpy, "add_bird(name='Story_Bird', x=0.0, y=2.5, z=0.0, scale=1.0, color='#0EA5E9')", dpy_add_bird);
    py_bind(dpy, "add_elephant(name='Temple_Elephant', x=0.0, y=0.0, z=0.0, scale=1.0, color='#64748B')", dpy_add_elephant);
    py_bind(dpy, "add_weapon(name='Divine_Weapon', kind='SWORD', x=0.0, y=1.0, z=0.0, scale=1.0, color='#F59E0B')", dpy_add_weapon);
    py_bind(dpy, "add_throne(name='Royal_Throne', x=0.0, y=0.0, z=0.0, scale=1.0, color='#D4AF37')", dpy_add_throne);
    py_bind(dpy, "add_emotion_icon(name='Emotion_Icon', kind='HEART', x=0.0, y=2.4, z=0.0, scale=0.6, color='#EF4444')", dpy_add_emotion_icon);
    py_bind(dpy, "add_magic_aura(name='Divine_Halo', radius=1.2, x=0.0, y=1.5, z=0.0, color='#FACC15', rotate=True)", dpy_add_magic_aura);
    py_bind(dpy, "add_lightning(name='Lightning_Bolt', height=5.0, x=0.0, y=0.0, z=0.0, seed=7, color='#38BDF8')", dpy_add_lightning);
    py_bind(dpy, "add_dust_puff(name='Dust_Puff', radius=1.0, x=0.0, y=0.4, z=0.0, seed=5, color='#D6D3D1')", dpy_add_dust_puff);
    py_bind(dpy, "add_waterfall(name='Waterfall', width=2.2, height=4.5, x=0.0, y=0.0, z=0.0, color='#38BDF8')", dpy_add_waterfall);

    // Phase 1: Universal Studio, Layers, PBR, World Atmosphere & Export Pro (15)
    py_bind(dpy, "begin_layer(name='Default')", dpy_begin_layer);
    py_bind(dpy, "set_layer_visible(name='Default', visible=True)", dpy_set_layer_visible);
    py_bind(dpy, "clear_layer(name='Default')", dpy_clear_layer);
    py_bind(dpy, "duplicate_linked(source_name='', new_name='', x=0.0, y=0.0, z=0.0)", dpy_duplicate_linked);
    py_bind(dpy, "set_cast_shadow(name='', enabled=True)", dpy_set_cast_shadow);
    py_bind(dpy, "set_emission(name='', strength=1.0, color_hex='#FFFFFF')", dpy_set_emission);
    py_bind(dpy, "set_wetness(name='', wetness=0.5)", dpy_set_wetness);
    py_bind(dpy, "set_pivot(name='', mode='BOTTOM_CENTER', x=0.0, y=0.0, z=0.0)", dpy_set_pivot);
    py_bind(dpy, "set_sun_angles(azimuth_deg=35.0, elevation_deg=42.0)", dpy_set_sun_angles);
    py_bind(dpy, "set_sky_panorama(image_path='', rotation_deg=0.0, exposure=1.0)", dpy_set_sky_panorama);
    py_bind(dpy, "add_backdrop_plane(name='Backdrop', image_path='', width=16.0, height=9.0, emission=1.0)", dpy_add_backdrop_plane);
    py_bind(dpy, "set_height_fog(density=0.25, height=4.0, color_hex='#B8C9DC')", dpy_set_height_fog);
    py_bind(dpy, "set_bloom(intensity=0.35)", dpy_set_bloom);
    py_bind(dpy, "set_light_mask(light_name='', mask_mode='ALL')", dpy_set_light_mask);
    py_bind(dpy, "set_aspect_ratio(preset='16:9')", dpy_set_aspect_ratio);

    // Phase 2: Parametric Landscapes, 3D Clouds, God Rays, Ambient Particles & Pro Motion (9)
    py_bind(dpy, "add_landscape(name='Mountain', preset='ALPINE', noise='RIDGED', size=24.0, height=6.0, seed=42, sea_level=0.0, erosion=0.35)", dpy_add_landscape);
    py_bind(dpy, "paint_terrain_biomes(name='', snow_line=0.72, cliff_slope=0.68, sea_level=0.05)", dpy_paint_terrain_biomes);
    py_bind(dpy, "add_cloud_cluster(name='Cloud_Cluster', puffs=10, scale=4.0, roughness=0.45, storminess=0.4, seed=7)", dpy_add_cloud_cluster);
    py_bind(dpy, "add_light_beam(name='Light_Beam', length=12.0, radius=2.5, color_hex='#FFE8B0', intensity=0.55, softness=1.6)", dpy_add_light_beam);
    py_bind(dpy, "add_particles(name='Particles', preset='DUST', count=80, area=12.0, speed=1.0, seed=11)", dpy_add_particles);
    py_bind(dpy, "set_keyframe_easing(name='', frame=0, easing='EASE_IN_OUT')", dpy_set_keyframe_easing);
    py_bind(dpy, "animate_sway(name='', axis='Z', amplitude_deg=6.0, speed=1.5, phase=0.0)", dpy_animate_sway);
    py_bind(dpy, "animate_spin(name='', axis='Y', deg_per_sec=45.0)", dpy_animate_spin);
    py_bind(dpy, "animate_flicker(light_name='', min_intensity=0.6, max_intensity=1.2, speed=6.0, seed=3)", dpy_animate_flicker);

    // Phase 3: Open-World PCG Biome Scatter, Dynamic Weather, Heightmap + Carve, Cull Distance & Terrain-Follow (6 new)
    py_bind(dpy, "import_heightmap_terrain(name='Heightmap_Terrain', image_path='', size=30.0, height=8.0)", dpy_import_heightmap_terrain);
    py_bind(dpy, "carve_terrain_path(terrain_name='', width=3.0, depth=1.2, valley_smooth=0.45, seed=7)", dpy_carve_terrain_path);
    py_bind(dpy, "scatter_on_terrain(terrain_name='', source_name='', count=60, min_height=0.05, max_height=0.65, max_slope_deg=28.0, min_scale=0.8, max_scale=1.35, seed=42)", dpy_scatter_on_terrain);
    py_bind(dpy, "set_weather_preset(preset='SNOWY_ALPS', intensity=0.8)", dpy_set_weather_preset);
    py_bind(dpy, "set_cull_distance(layer_name='Scatter', max_distance=45.0)", dpy_set_cull_distance);
    py_bind(dpy, "animate_terrain_follow(object_name='', terrain_name='', start_x=-8.0, start_z=-8.0, end_x=8.0, end_z=8.0, start_frame=0, end_frame=90, align_slope=True)", dpy_animate_terrain_follow);

    // Phase 4A: Offline Auto-Rig (6 Species), AI Bone Control, Socket Attachment & Creature Motion (7 new; pose_bone upgraded)
    py_bind(dpy, "auto_rig_mesh(mesh_name='', template='HUMAN')", dpy_auto_rig_mesh);
    py_bind(dpy, "list_bones(node_name='')", dpy_list_bones);
    py_bind(dpy, "reset_pose(node_name='', frame=0)", dpy_reset_pose);
    py_bind(dpy, "attach_to_bone(prop_name='', char_name='', bone_name='RightHand', ox=0.0, oy=0.0, oz=0.0)", dpy_attach_to_bone);
    py_bind(dpy, "animate_bone_wave(node_name='', bone_prefix='Spine', axis='Y', amplitude_deg=18.0, speed=1.5, phase_lag=0.6, start_frame=0, end_frame=90)", dpy_animate_bone_wave);
    py_bind(dpy, "animate_wing_flap(node_name='', left_prefix='L_Wing', right_prefix='R_Wing', amplitude_deg=35.0, speed=2.0, start_frame=0, end_frame=90)", dpy_animate_wing_flap);
    py_bind(dpy, "animate_quadruped_walk(node_name='', speed=1.0, stride_deg=24.0, body_weight=0.5, start_frame=0, end_frame=90)", dpy_animate_quadruped_walk);

    // Phase 4B: Animated Water Lake, Surface Foliage/Moss, Hanging Vines, Match Real Height & Cinematic Vignette (5 new)
    py_bind(dpy, "add_water_lake(name='Water_Lake', width=20.0, length=20.0, y=0.0, wave_speed=1.0, deep_color_hex='#0E4D64')", dpy_add_water_lake);
    py_bind(dpy, "scatter_on_mesh(target_mesh='', source_prop='', count=40, mode='TOP_MOSS', min_scale=0.6, max_scale=1.2, seed=42)", dpy_scatter_on_mesh);
    py_bind(dpy, "add_hanging_vines(target_mesh='', count=24, min_length=0.8, max_length=2.4, seed=17)", dpy_add_hanging_vines);
    py_bind(dpy, "set_real_height(name='', target_height_meters=1.75)", dpy_set_real_height);
    py_bind(dpy, "set_cinematic_vignette(strength=0.35)", dpy_set_cinematic_vignette);

    // Phase 4C: 10-Style Locomotion Director, Walk-to-Target, Smart Interactions, Action Duel & Crowd Surround (5 new)
    py_bind(dpy, "set_locomotion_style(name='', style='NORMAL', speed=1.0, blend_frames=10)", dpy_set_locomotion_style);
    py_bind(dpy, "walk_to_target(name='', target_x=0.0, target_z=0.0, style='NORMAL', start_frame=0, end_frame=90)", dpy_walk_to_target);
    py_bind(dpy, "interact_with_object(character='', prop='', action='WALK_SIT', start_frame=0)", dpy_interact_with_object);
    py_bind(dpy, "choreograph_duel(fighter_a='', fighter_b='', style='SINGLE_SWORD', start_frame=0, slowmo_impact=True)", dpy_choreograph_duel);
    py_bind(dpy, "choreograph_crowd_surround(hero='', attackers_csv='', radius=3.0, start_frame=0)", dpy_choreograph_crowd_surround);

    // Phase 4D: Anime/Toon Cel Shader, Curve Hair Builder, Outfit Fit & Weight Transfer, Spring Bones, Facial Expressions & Pro Color Grading (6 new)
    py_bind(dpy, "set_toon_shader(name='', enabled=True, steps=3, outline_width=0.015, rim_strength=0.4, smooth_face_normals=True)", dpy_set_toon_shader);
    py_bind(dpy, "create_hair_strand(target_head='', style='PONYTAIL', count=8, length=0.45, taper=0.15, color='#2B1D14')", dpy_create_hair_strand);
    py_bind(dpy, "fit_and_transfer_weights(outfit_name='', body_name='', offset=0.012, thickness=0.008)", dpy_fit_and_transfer_weights);
    py_bind(dpy, "add_spring_bone(node_name='', bone_name='', stiffness=0.45, damping=0.25, gravity=0.3)", dpy_add_spring_bone);
    py_bind(dpy, "set_facial_expression(node_name='', preset='SMILE', weight=1.0, auto_blink=True)", dpy_set_facial_expression);
    py_bind(dpy, "set_color_grading(preset='NEUTRAL', exposure=0.0, contrast=1.0, saturation=1.0, temperature=0.0)", dpy_set_color_grading);

    // Phase 5: Unified AI Telemetry, Vault Spawning & Modular 3D Modeling (9 new; 161 -> 170)
    py_bind(dpy, "get_scene_summary()", dpy_get_scene_summary);
    py_bind(dpy, "spawn_vault_asset(asset_name='', node_name='', x=0.0, y=0.0, z=0.0, scale=1.0)", dpy_spawn_vault_asset);
    py_bind(dpy, "add_camera_shot(start_frame=0, end_frame=60, cam_x=0.0, cam_y=2.0, cam_z=6.0, target_x=0.0, target_y=1.0, target_z=0.0, fov=45.0)", dpy_add_camera_shot);
    py_bind(dpy, "add_loft_limb(name='Loft_Limb', rings_csv='0.0,0.12,0.10;0.5,0.08,0.07', segments=12, mirror_x=False, smooth=True, color='#E0AC69', pos=(0,0,0), rot=(0,0,0), roughness=0.5, metallic=0.0, parent='')", dpy_add_loft_limb);
    py_bind(dpy, "mirror_part(source_name='', new_name='', axis='X')", dpy_mirror_part);
    py_bind(dpy, "add_limb_between(name='Limb', x1=0.0, y1=0.0, z1=0.0, x2=0.0, y2=0.5, z2=0.0, r1=0.08, r2=0.06, color='#E0AC69')", dpy_add_limb_between);
    py_bind(dpy, "get_bounds(name='')", dpy_get_bounds);
    py_bind(dpy, "verify_assembly(prefix='')", dpy_verify_assembly);
    py_bind(dpy, "animate_assembly(prefix='', start_frame=0, end_frame=90, explode_dist=2.5)", dpy_animate_assembly);

    // Phase 5B: Scriptable 2-Bone & FABRIK IK, Limb Pinning, Smart In-Betweening & Auto-Rig Audit (4 new; 170 -> 174)
    py_bind(dpy, "solve_ik(node_name='', chain='R_ARM', target_x=0.0, target_y=1.2, target_z=0.5, pole_x=0.0, pole_y=0.0, pole_z=0.0, frame=0)", dpy_solve_ik);
    py_bind(dpy, "pin_limb(node_name='', chain='L_LEG', pin_x=0.0, pin_y=0.0, pin_z=0.0, start_frame=0, end_frame=60)", dpy_pin_limb);
    py_bind(dpy, "inbetween_pose(node_name='', start_frame=0, end_frame=30, style='SMOOTH', arc_height=0.15)", dpy_inbetween_pose);
    py_bind(dpy, "verify_rig(node_name='')", dpy_verify_rig);

    // Phase 6: Procedural Physical HDRI, AgX/ACES Tonemap, 13 Triplanar PBR Textures, Skin/Clearcoat & 1-Click Auto-Fit (5 new; 174 -> 179)
    py_bind(dpy, "set_procedural_hdri(preset='GOLDEN_HOUR', sun_elevation=18.0, turbidity=2.5, ozone=1.0, exposure=1.0, tonemap='AGX')", dpy_set_procedural_hdri);
    py_bind(dpy, "set_procedural_pbr(name='', material_type='WOOD_PLANK', scale=1.0, bump_strength=0.45, wear=0.2, color_tint='#FFFFFF')", dpy_set_procedural_pbr);
    py_bind(dpy, "set_advanced_skin_mat(name='', sss_strength=0.35, sss_color='#FF6B4A', clearcoat=0.0, clearcoat_roughness=0.1, ao_strength=0.35)", dpy_set_advanced_skin_mat);
    py_bind(dpy, "auto_fit_asset(name='', category='PROP', target_surface='AUTO', avoid_overlap=True)", dpy_auto_fit_asset);
    py_bind(dpy, "apply_studio_lookdev(preset='GOLDEN_HOUR')", dpy_apply_studio_lookdev);

    // Phase 7: Offline Studio Material Vault (64 Seamless Procedural PBR; 3 new; 179 -> 182)
    py_bind(dpy, "list_vault_materials(category='', condition='', search='')", dpy_list_vault_materials);
    py_bind(dpy, "apply_vault_material(object_name='', material_id='crimson_woven_cotton', scale=1.0, wear=0.0, tint_hex='')", dpy_apply_vault_material);
    py_bind(dpy, "customize_vault_material(object_name='', roughness=-1.0, metallic=-1.0, bump=-1.0, clearcoat=-1.0, sss=-1.0)", dpy_customize_vault_material);

    // Phase B: VBD+DAT Character Cloth, Body Colliders & Helper Bone Chains (6 new; 182 -> 188)
    py_bind(dpy, "build_body_colliders(character_name='', padding=0.015)", dpy_build_body_colliders);
    py_bind(dpy, "attach_character_cloth(garment_name='', character_name='', preset='COTTON', pin_ratio=0.25, layer_index=0)", dpy_attach_character_cloth);
    py_bind(dpy, "set_cloth_material(garment_name='', preset='SILK', thickness=0.012, self_collision=True, tear_threshold=0.0)", dpy_set_cloth_material);
    py_bind(dpy, "extrude_physics_chain(character_name='', parent_bone='Head', chain_name='HairRibbon', bone_count=3, mirror=True, strip_parent_weights=True)", dpy_extrude_physics_chain);
    py_bind(dpy, "tune_physics_chain(character_name='', chain_name='', swing_limit_deg=45.0, twist_limit_deg=25.0, root_mass=3.0, tip_mass=1.0, damping=0.35, return_strength=0.45)", dpy_tune_physics_chain);
    py_bind(dpy, "bake_character_physics(character_name='', start_frame=0, end_frame=60)", dpy_bake_character_physics);

    // Phase C: Modular Pro Auto-Rig, 6-Pin Smart Landmarks, 3-Bone Animal IK & Split-Part Smart Bind (6 new; 188 -> 194)
    py_bind(dpy, "place_rig_landmarks(character_name='', chin_y=0.0, neck_y=0.0, shoulder_xyz='', wrist_xyz='', hip_y=0.0, ankle_y=0.0, mirror=True)", dpy_place_rig_landmarks);
    py_bind(dpy, "add_rig_limb(character_name='', limb_type='ARM', parent_bone='Spine', bone_count=3, mirror=True)", dpy_add_rig_limb);
    py_bind(dpy, "match_rebuild_rig(character_name='', keep_animation=True)", dpy_match_rebuild_rig);
    py_bind(dpy, "solve_3bone_ik(character_name='', limb_name='L_HIND_LEG', x=0.0, y=0.0, z=0.0, influence=0.75, frame=-1)", dpy_solve_3bone_ik);
    py_bind(dpy, "smart_bind_rig(character_name='', split_parts=True, lock_eyeballs=True, smooth_passes=2)", dpy_smart_bind_rig);
    py_bind(dpy, "toggle_facial_rig(character_name='', enabled=True, blink_value=0.0)", dpy_toggle_facial_rig);

    // Phase D1: Guided Body + 5-Finger Hand Rig, Calibrate Pose Offset & 3D Weight Paint (5 new; 194 -> 199)
    py_bind(dpy, "rig_hand_fingers(character_name='', finger_count=5, mirror=True, thumb_angle_deg=35.0)", dpy_rig_hand_fingers);
    py_bind(dpy, "snap_rig_joint(character_name='', joint_name='Pelvis', placement='MIDPOINT', snap_to_center=False, mirror=True)", dpy_snap_rig_joint);
    py_bind(dpy, "calibrate_pose_offset(character_name='', body_part='UpperArms', offset_x=0.0, offset_y=0.0, offset_z=0.0, mirror=True)", dpy_calibrate_pose_offset);
    py_bind(dpy, "paint_bone_weight(character_name='', bone_name='UpperArm_R', brush='BLUR', center_x=0.0, center_y=0.0, center_z=0.0, radius=0.15, strength=0.5, weight=1.0, auto_normalize=True, mirror=True)", dpy_paint_bone_weight);
    py_bind(dpy, "set_weight_heatmap_mode(character_name='', bone_name='', enabled=True)", dpy_set_weight_heatmap_mode);

    // Phase D2: Auto-UV Packer, 3D Texture Paint, Mesh Edit Ops, High-to-Low Baker, Proportional Edit & Collection Outliner (6 new; 199 -> 205)
    py_bind(dpy, "auto_uv_pack(object_name='', resolution=1024, padding=8, pre_rotate_deg=90)", dpy_auto_uv_pack);
    py_bind(dpy, "paint_texture_3d(object_name='', brush='BRUSH', color_hex='#FFFFFF', x=0.0, y=0.0, z=0.0, radius=0.15, strength=0.8, mirror=True)", dpy_paint_texture_3d);
    py_bind(dpy, "mesh_edit_op(object_name='', op='EXTRUDE', amount=0.1, proportional_radius=0.0, falloff='SMOOTH', mirror=False)", dpy_mesh_edit_op);
    py_bind(dpy, "bake_high_to_low(high_mesh_name='', low_mesh_name='', resolution=512, bake_normal=True, bake_ao=True, bake_albedo=True)", dpy_bake_high_to_low);
    py_bind(dpy, "set_proportional_edit(enabled=True, radius=0.15, falloff='SMOOTH', connected_only=False, mirror=False)", dpy_set_proportional_edit);
    py_bind(dpy, "organize_collection(collection_name='Props', object_name='', visible=True, render_enabled=True)", dpy_organize_collection);

    // Phase E: Pro Character Modeling & Modifier Engine (8 new; 205 -> 213)
    py_bind(dpy, "subdivide_smooth(object_name='', levels=2)", dpy_subdivide_smooth);
    py_bind(dpy, "add_solidify(object_name='', thickness=0.02, offset=0.0)", dpy_add_solidify);
    py_bind(dpy, "apply_mirror_weld(object_name='', axis='X', merge_threshold=0.002)", dpy_apply_mirror_weld);
    py_bind(dpy, "skin_from_bones(name='OrganicCharacter', points_csv='', smoothness=0.12, resolution=36)", dpy_skin_from_bones);
    py_bind(dpy, "shrinkwrap_to(object_name='', target_name='', offset=0.008)", dpy_shrinkwrap_to);
    py_bind(dpy, "add_curve_tube(name='CurveTube', points_csv='', segments=16, radial_sides=10, taper=True, profile='ROUND')", dpy_add_curve_tube);
    py_bind(dpy, "boolean_remesh(target_name='', cutter_name='', mode='UNION', smooth_k=0.05, resolution=40)", dpy_boolean_remesh);
    py_bind(dpy, "deform_and_clean(object_name='', deform_type='NONE', amount=0.0, axis='Y', smoothing_angle_deg=60.0, op='NONE')", dpy_deform_and_clean);

    // High-Capacity Studio Limits Upgrade: 5-Minute Timeline & UV-Preserving QEM LOD (2 new; 213 -> 215)
    py_bind(dpy, "set_timeline_duration(seconds=30.0, fps=30)", dpy_set_timeline_duration);
    py_bind(dpy, "optimize_mesh_lod(object_name='', target_tris=60000)", dpy_optimize_mesh_lod);

    // C++ Turbo V2 & 500 MB 3D City Streaming Upgrade (2 new; 215 -> 217)
    py_bind(dpy, "import_large_scene(file_path='', preset='SMART_CITY_60FPS', lod_distance=80.0, far_cull=400.0, dedup_textures=True)", dpy_import_large_scene);
    py_bind(dpy, "set_scene_lod(layer_name='', lod_distance=80.0, far_cull=400.0, enabled=True)", dpy_set_scene_lod);

    // Zero-Clip Cloth & Soft-Body Engine V2 (2 new; 217 -> 219)
    py_bind(dpy, "set_cloth_v2_solver(object_name='', ccd_filter=True, anderson_accel=True, adaptive_iters=True, min_iters=5, max_iters=20, layer=0)", dpy_set_cloth_v2_solver);
    py_bind(dpy, "add_cloth_seam_or_softbody(object_name='', mode='softbody', stiffness=0.8, plasticity=0.0, seam_pairs=None)", dpy_add_cloth_seam_or_softbody);

    // UV Paint Kit, C++17+NEON Auto-PBR, Flipbook & Alpha-Cutout (3 new; 219 -> 222)
    py_bind(dpy, "export_uv_paint_kit(object_name='', resolution=1024, gutter_px=4)", dpy_export_uv_paint_kit);
    py_bind(dpy, "generate_pbr_from_albedo(object_name='', bump_strength=1.2, roughness_bias=0.5)", dpy_generate_pbr_from_albedo);
    py_bind(dpy, "set_material_flipbook_and_cutout(object_name='', rows=1, cols=1, fps=12.0, loop_mode='LOOP', alpha_cutout=False, alpha_cutoff=0.5, double_sided=False, emissive_intensity=0.0)", dpy_set_material_flipbook_and_cutout);

    // Phase F: Audio Lip-Sync, Graph Editor Curves, Onion Skinning & GPU VFX Particles (4 new; 222 -> 226)
    py_bind(dpy, "import_audio_and_lipsync(character_name='', audio_uri='', start_frame=0, sensitivity=1.0)", dpy_import_audio_and_lipsync);
    py_bind(dpy, "set_keyframe_curve(object_name='', frame=0, easing='ease_in_out', out_x=0.42, out_y=0.0, in_x=0.58, in_y=1.0)", dpy_set_keyframe_curve);
    py_bind(dpy, "set_onion_skinning(enabled=True, prev_frames=2, next_frames=2, opacity=0.3)", dpy_set_onion_skinning);
    py_bind(dpy, "add_vfx_particle_emitter(name='', preset='fire', x=0.0, y=0.0, z=0.0, count=400, scale=1.0)", dpy_add_vfx_particle_emitter);

    // Compact High-Level Recipe Helpers (5 new; 226 -> 231)
    py_bind(dpy, "setup_stage(sky='NIGHT_MOON',seconds=5,fps=30,aspect='16:9',fog_density=0,fog_height=6,fog_color='#1E3A4C',bloom=0,vignette=0,exposure=0,contrast=1,saturation=1,temperature=0,key_light_color='',key_light_intensity=1,clear=True)", dpy_setup_stage);
    py_bind(dpy, "add_part(name='', kind='cube', pos=(0,0.5,0), size=(1,1,1), rot=(0,0,0), color='#94A3B8', metallic=0.0, roughness=0.5, emission=0.0, emission_color='', facet=0.0, mirror_x=False, parent='', ground=False, emissive=0.0)", dpy_add_part);
    py_bind(dpy, "add_batch_parts(prefix='Part', specs='', kind='cube', facet=0.0, metallic=0.0, roughness=0.6)", dpy_add_batch_parts);
    py_bind(dpy, "add_styled_row(prefix='Row', count=5, start=(0,0.5,0), step=(1,0,0), kind='cube', size=(1,1,1), rot=(0,0,0), color='#94A3B8', metallic=0.0, roughness=0.5, jitter=0.0, scale_var=0.0, rot_var=0.0, seed=42)", dpy_add_styled_row);
    py_bind(dpy, "add_camera_move(name='Shot_Cam', start_pos=(0,2.2,7), end_pos=(0,2.2,5.5), target='', start_frame=0, end_frame=90, fov=44.0, easing='EASE_IN_OUT', blend_frames=0, make_active=True)", dpy_add_camera_move);

    // Phase 2 AI Skills & High-Level Automation Helpers (4 new; 231 -> 235)
    py_bind(dpy, "audit_scene(ground_tol=0.05, max_lights=8, auto_fix_floating=False, fix_flat_roughness=False, directive='')", dpy_audit_scene);
    py_bind(dpy, "animate_prop_loop(name='', mode='spin', axis='y', amplitude=0.35, speed=1.0, start_frame=0, end_frame=120, cycles=2.0)", dpy_animate_prop_loop);
    py_bind(dpy, "setup_turntable(name='Turntable_Cam', target='', radius=6.0, height=2.2, start_frame=0, end_frame=120, start_angle_deg=0.0, sweep_deg=360.0, fov=44.0, make_active=True)", dpy_setup_turntable);
    py_bind(dpy, "prepare_game_ready(name='', target_tris=40000, uv_res=1024, target_height=0.0)", dpy_prepare_game_ready);

    // Phase 3 Ultimate 1-Line Recipes (9 new; 235 -> 244)
    py_bind(dpy, "place_relative(child='', target='', relation='on_top', gap=0.0, offset_x=0.0, offset_z=0.0, face_target=False)", dpy_place_relative);
    py_bind(dpy, "frame_camera(name='Frame_Cam', target='', angle_deg=30.0, elevation_deg=18.0, fill=0.65, fov=44.0, make_active=True)", dpy_frame_camera);
    py_bind(dpy, "add_radial_ring(prefix='Ring', count=8, center=(0,0.5,0), radius=3.0, kind='cube', size=(0.5,1,0.5), color='#94A3B8', metallic=0.0, roughness=0.5, face_center=True, start_angle_deg=0.0, sweep_deg=360.0)", dpy_add_radial_ring);
    py_bind(dpy, "add_lighting_rig(preset='STUDIO_3PT', target='', radius=6.0, height=4.0, key_intensity=1.2, fill_intensity=0.45, rim_intensity=0.6, key_color='#FFF5E4', fill_color='#B9D8FF', rim_color='#FFE4B5')", dpy_add_lighting_rig);
    py_bind(dpy, "add_arch_or_frame(prefix='Arch', width=3.0, height=3.2, depth=0.4, thickness=0.35, pos=(0,0,0), rot_y=0.0, color='#CBD5E1', roughness=0.6, arch_segments=0)", dpy_add_arch_or_frame);
    py_bind(dpy, "add_scatter_zone(prefix='Prop', count=16, center=(0,0,0), radius_x=8.0, radius_z=8.0, kind='rock', min_scale=0.4, max_scale=1.2, color='#64748B', roughness=0.75, seed=42, clear_radius=1.5)", dpy_add_scatter_zone);
    py_bind(dpy, "add_building_block(prefix='Bldg', pos=(0,0,0), width=6.0, depth=6.0, floors=4, floor_height=3.0, wall_color='#64748B', window_color='#FDE68A', lit_ratio=0.5, seed=42, style='modern', roof='flat', grouped=True)", dpy_add_building_block);
    py_bind(dpy, "add_street_segment(prefix='Street', pos=(0,0,0), length=24.0, road_width=6.0, sidewalk_width=2.0, lamp_count=4, rot_y=0.0, wet_roughness=0.25, grouped=True)", dpy_add_street_segment);
    py_bind(dpy, "add_storyboard_shots(target='', shots='wide,closeup,orbit', seconds_per_shot=2.5, radius=6.0, height=2.2, fov=44.0, tracking_mode='STATIC')", dpy_add_storyboard_shots);

    // Pro C++17 Real-Time Sculpting APIs (2 new; 244 -> 246)
    py_bind(dpy, "sculpt_stroke(name='', brush='CLAY', pos=(0,0,0), delta=(0,0,0), radius=0.4, strength=0.35, subtract=False, mirror_x=True, mirror_y=False, mirror_z=False)", dpy_sculpt_stroke);
    py_bind(dpy, "sculpt_path(name='', brush='CREASE', points='', radius=0.3, strength=0.4, subtract=False, mirror_x=True, steps=12)", dpy_sculpt_path);

    // Phase 4A+4B Ultimate 1-Line Recipes & Universal Builders (15 new; 246 -> 261)
    py_bind(dpy, "add_room_shell(prefix='Room', width=6.0, depth=5.0, height=3.0, wall_thick=0.2, pos=(0,0,0), rot_y=0.0, door_wall='front', window_wall='right', wall_color='#E2E8F0', floor_color='#8B5A2B')", dpy_add_room_shell);
    py_bind(dpy, "add_furniture_prop(name='Prop', kind='sofa', pos=(0,0,0), rot_y=0.0, scale=1.0, color='#475569', accent_color='#94A3B8', roughness=0.65)", dpy_add_furniture_prop);
    py_bind(dpy, "add_vehicle(name='Car', kind='sedan', pos=(0,0,0), rot_y=0.0, scale=1.0, color='#DC2626', glass_color='#1E293B', wheel_spin_fps=0.0)", dpy_add_vehicle);
    py_bind(dpy, "choreograph_character(name='', action='walk', points='', start_frame=0, end_frame=60, speed=1.0, loop=False)", dpy_choreograph_character);
    py_bind(dpy, "apply_palette_theme(theme='cyberpunk', prefix_filter='', strength=1.0)", dpy_apply_palette_theme);
    py_bind(dpy, "add_nature_cluster(prefix='Nature', kind='pine', count=5, center=(0,0,0), radius=4.0, min_scale=0.7, max_scale=1.3, seed=42, color='#2F6F4E')", dpy_add_nature_cluster);
    py_bind(dpy, "add_loft_profile(name='Loft', profile='0.5,0;0.7,0.6;0.3,1.4;0.45,1.8', pos=(0,0,0), segments=20, twist_deg=0.0, taper_x=1.0, taper_z=1.0, cap_bottom=True, cap_top=True, color='#CBD5E1', roughness=0.4)", dpy_add_loft_profile);
    py_bind(dpy, "connect_points_beam(name='Beam', p1=(0,0,0), p2=(0,2,0), thickness=0.12, shape='cylinder', sag=0.0, segments=1, color='#94A3B8', roughness=0.45, metallic=0.3, emissive=0.0, parent='')", dpy_connect_points_beam);
    py_bind(dpy, "add_grid_surface(name='Surface', kind='wave', width=8.0, depth=8.0, amplitude=0.6, freq=1.5, nx=20, nz=20, pos=(0,0,0), color='#38BDF8', roughness=0.5, seed=42)", dpy_add_grid_surface);
    py_bind(dpy, "apply_surface_recipe(name='', recipe='brick_weathered', tint='', roughness_bias=0.0, wear=0.35)", dpy_apply_surface_recipe);
    py_bind(dpy, "add_secondary_overlap(name='', parent_name='', lag_frames=3, damping=0.65, amplitude=12.0, axis='x', start_frame=0, end_frame=90)", dpy_add_secondary_overlap);
    py_bind(dpy, "add_product_studio(prefix='Studio', target='', backdrop_color='#0F172A', pedestal_color='#1E293B', width=10.0, height=5.0, preset='PRODUCT_SOFT', frame_hero=True)", dpy_add_product_studio);
    py_bind(dpy, "add_title_card_3d(prefix='Title', text='DRAFTRIG', pos=(0,2,0), width=4.5, height=1.4, plate_color='#0F172A', accent_color='#38BDF8', animate_in=True, start_frame=0, end_frame=36)", dpy_add_title_card_3d);
    py_bind(dpy, "add_vfx_setpiece(prefix='Vfx', kind='portal_ring', pos=(0,0,0), scale=1.0, color='#38BDF8', secondary_color='#A855F7', start_frame=0, end_frame=90)", dpy_add_vfx_setpiece);
    py_bind(dpy, "add_stairs_or_bridge(prefix='Struct', kind='straight_stairs', pos=(0,0,0), rot_y=0.0, length=5.0, width=1.8, height=2.6, steps=12, handrails=True, color='#94A3B8')", dpy_add_stairs_or_bridge);

    // Phase 5 Token-Efficiency, Motion Graphics & Pro Cinema Recipes (9 new; 261 -> 270)
    py_bind(dpy, "spawn_preset_scene(preset='cyberpunk_street', seed=42, seconds=6, fps=30)", dpy_spawn_preset_scene);
    py_bind(dpy, "add_camera_shake_rig(camera='', preset='handheld', intensity=0.5, speed=1.0, start_frame=0, end_frame=90, blend_in=8, blend_out=8)", dpy_add_camera_shake_rig);
    py_bind(dpy, "animate_exploded_view(root_name='', mode='spherical', distance=1.5, spin_deg=35.0, start_frame=0, hold_frame=30, end_frame=60, reverse=False)", dpy_animate_exploded_view);
    py_bind(dpy, "add_data_chart_3d(prefix='Chart', kind='bar', values='12,28,19,42,35', pos=(0,0,0), width=6.0, max_height=3.5, color='#38BDF8', animate_grow=True, start_frame=0, end_frame=45)", dpy_add_data_chart_3d);
    py_bind(dpy, "animate_beat_sync(prefix_filter='', bpm=120.0, mode='pulse_scale', amplitude=0.25, start_frame=0, end_frame=120, stagger_frames=2)", dpy_animate_beat_sync);
    py_bind(dpy, "add_flock_formation(prefix='Flock', kind='birds', formation='v_wedge', count=9, points='0,4,0;8,6,-4;16,5,2', start_frame=0, end_frame=120, color='#F8FAFC')", dpy_add_flock_formation);
    py_bind(dpy, "add_gear_mechanism(prefix='Gears', teeth_a=12, teeth_b=18, module=0.12, thickness=0.25, pos=(0,1,0), rpm=20.0, start_frame=0, end_frame=120, color='#94A3B8')", dpy_add_gear_mechanism);
    py_bind(dpy, "add_neon_sign(prefix='Neon', style='frame_bar', pos=(0,3,0), rot_y=0.0, width=3.2, height=1.2, color='#F43F5E', accent_color='#38BDF8', flicker=True, start_frame=0, end_frame=120)", dpy_add_neon_sign);
    py_bind(dpy, "add_dialogue_cameras(speaker_a='', speaker_b='', start_frame=0, seconds_per_cut=2.5, cuts=4, fov=42.0)", dpy_add_dialogue_cameras);

    // Phase 6A Pro Realism Pass, Glass/Water & Social Reel Director UX (3 new; 270 -> 273)
    py_bind(dpy, "set_realism_pass(ssao=True, ssao_strength=0.45, ssao_radius=0.6, soft_shadows=True, shadow_softness=1.2, glass_refraction=True)", dpy_set_realism_pass);
    py_bind(dpy, "set_glass_water_material(name='', kind='glass', ior=1.45, opacity=0.32, tint='#BAE6FD', reflection=0.75, ripple=0.0)", dpy_set_glass_water_material);
    py_bind(dpy, "set_director_reel_mode(preset='9:16_REELS', camera_pip=True, pip_corner='TOP_RIGHT', show_safe_frame=True, show_cut_track=True)", dpy_set_director_reel_mode);

    // Phase 6B Pro C++17 Mesh & UV Engine (meshoptimizer + xatlas + manifold; 3 new; 273 -> 276)
    py_bind(dpy, "optimize_mesh_pro(name='', target_tris=0, target_error=0.01, cache_optimize=True, overdraw_optimize=True, weld_eps=0.0001)", dpy_optimize_mesh_pro);
    py_bind(dpy, "unwrap_uv_xatlas(name='', resolution=1024, padding=4, max_chart_area=0.0, normal_seam_weight=4.0)", dpy_unwrap_uv_xatlas);
    py_bind(dpy, "boolean_manifold(target_name='', cutter_name='', mode='DIFFERENCE', delete_cutter=False)", dpy_boolean_manifold);

    // Phase 7A Compositional AAA Stylized VFX & 2-Effect Fusion Engine (4 new; 276 -> 280)
    py_bind(dpy, "add_aaa_vfx(prefix='Vfx', kind='energy_wave', pos=(0,1,0), target=(0,1,-8), scale=1.0, color='#38BDF8', deep_color='#0C4A6E', start_frame=0, end_frame=60, erosion=0.45, ground=True, impact_frames=False)", dpy_add_aaa_vfx);
    py_bind(dpy, "fuse_aaa_vfx(prefix='Fusion',kind_a='energy_wave',kind_b='violet_void',mode='HYBRID_CORE_SHELL',pos=(0,1,0),target=(0,1,-8),scale=1.0,color_a='#38BDF8',color_b='#A855F7',start_frame=0,end_frame=90,impact_frames=True)", dpy_fuse_aaa_vfx);
    py_bind(dpy, "set_vfx_erosion(name='', enabled=True, bands=3, erosion=0.45, scroll_speed=1.8, edge_hardness=0.85, core_color='#FFFFFF', mid_color='#38BDF8', deep_color='#0C4A6E', dissolve_start=0.65, start_frame=0, end_frame=60)", dpy_set_vfx_erosion);
    py_bind(dpy, "add_impact_frames(frame=24, dim_frames=1, flash_frames=2, hit_x=0.5, hit_y=0.5, radial_lines=True, safe_mode=False, shake_amp=0.18)", dpy_add_impact_frames);

    // Phase 14A SculptField Pro Hybrid Surface Nets + Selective QEF SDF Engine (1 new; 280 -> 281)
    py_bind(dpy, "sdf_sculpt(name='Sculpt', ops_csv='', resolution=48, smooth_k=0.05, noise_amp=0.0, noise_freq=4.0, roi_csv='', color='#EAB89B', roughness=0.45, metallic=0.0, pos=(0,0,0), bake_crevice_ao=True)", dpy_sdf_sculpt);

    // Phase 14B 2K Smart PBR Atlas Baker Pro (1 new; 281 -> 282)
    py_bind(dpy, "bake_pbr_atlas(name='', preset='skin_pro', resolution=1024, color='', secondary_color='', wear=0.35, ao_strength=0.5, detail_scale=4.0, stitch=0.4, high_poly_name='')", dpy_bake_pbr_atlas);

    // Phase 14C World & Nature Pro (3 new; 282 -> 285)
    py_bind(dpy, "erode_terrain(name='Eroded_Terrain', size=24.0, height=5.5, grid=64, droplets=25000, thermal_steps=8, talus_deg=42.0, seed=42, pos=(0,0,0), bake_biome_pbr=False)", dpy_erode_terrain);
    py_bind(dpy, "grow_tree_pro(name='Hero_Tree', species='oak', height=5.5, crown_radius=2.4, trunk_radius=0.28, attractors=220, leaf_density=0.85, seed=42, pos=(0,0,0))", dpy_grow_tree_pro);
    py_bind(dpy, "add_wind_grass(name='Wind_Grass', terrain_name='', width=14.0, depth=14.0, blades=2000, height=0.35, wind_lean=0.35, seed=42, pos=(0,0,0), animate_wind=True)", dpy_add_wind_grass);

    // Attach Pythonic _DpyHandle, dpy.get(name), and dpy.active() helpers inside `dpy`
    if (!py_exec(kDpyPythonHelpers, "<dpy_helpers>", EXEC_MODE, dpy)) {
        py_clearexc(nullptr);
    }

    // Expose `dpy` directly in __main__ globals as well as via `import dpy`
    py_setglobal(py_name("dpy"), dpy);
}

// ---------- VM-Start CPython Runtime Compatibility Shim (loaded once per VM init/reset) ----------

static const char* kCpythonBuiltinsShim = R"PY(
_DPY_REQ = "__DPY_REQ_9f8e7d__"
_DPY_DEF = "__DPY_DEF_9f8e7d__"

def _dpy_bytes_repeat(buf, count):
    n = int(count)
    if n <= 0 or len(buf) == 0:
        return b""
    chunks = []
    acc = buf
    while n > 0:
        if n & 1:
            chunks.append(acc)
        n >>= 1
        if n > 0:
            acc = acc + acc
    out = chunks[0]
    for i in range(1, len(chunks)):
        out = out + chunks[i]
    return out

_dpy_orig_sum = sum
def sum(iterable, start=0):
    acc = int(start) if isinstance(start, bool) else start
    for item in iterable:
        acc = acc + (int(item) if isinstance(item, bool) else item)
    return acc
)PY";

static const char* kColorsysShim = R"PY(
def rgb_to_hsv(r, g, b):
    hi = max(r, g, b)
    lo = min(r, g, b)
    span = hi - lo
    if span == 0.0:
        return (0.0, 0.0, hi)
    s = span / hi
    if r == hi:
        h = (g - b) / span
    elif g == hi:
        h = 2.0 + (b - r) / span
    else:
        h = 4.0 + (r - g) / span
    h = (h / 6.0) % 1.0
    return (h, s, hi)

def hsv_to_rgb(h, s, v):
    if s == 0.0:
        return (v, v, v)
    hf = (h % 1.0) * 6.0
    sector = int(hf) % 6
    frac = hf - int(hf)
    p = v * (1.0 - s)
    q = v * (1.0 - s * frac)
    t = v * (1.0 - s * (1.0 - frac))
    if sector == 0:
        return (v, t, p)
    if sector == 1:
        return (q, v, p)
    if sector == 2:
        return (p, v, t)
    if sector == 3:
        return (p, q, v)
    if sector == 4:
        return (t, p, v)
    return (v, p, q)

def rgb_to_hls(r, g, b):
    hi = max(r, g, b)
    lo = min(r, g, b)
    lum = 0.5 * (hi + lo)
    span = hi - lo
    if span == 0.0:
        return (0.0, lum, 0.0)
    sat = span / (hi + lo) if lum <= 0.5 else span / (2.0 - hi - lo)
    if r == hi:
        hue = (g - b) / span
    elif g == hi:
        hue = 2.0 + (b - r) / span
    else:
        hue = 4.0 + (r - g) / span
    hue = (hue / 6.0) % 1.0
    return (hue, lum, sat)

def _hls_channel(m1, m2, hue):
    h = hue % 1.0
    if h < 1.0 / 6.0:
        return m1 + (m2 - m1) * 6.0 * h
    if h < 0.5:
        return m2
    if h < 2.0 / 3.0:
        return m1 + (m2 - m1) * (2.0 / 3.0 - h) * 6.0
    return m1

def hls_to_rgb(h, l, s):
    if s == 0.0:
        return (l, l, l)
    m2 = l * (1.0 + s) if l <= 0.5 else (l + s - l * s)
    m1 = 2.0 * l - m2
    return (
        _hls_channel(m1, m2, h + 1.0 / 3.0),
        _hls_channel(m1, m2, h),
        _hls_channel(m1, m2, h - 1.0 / 3.0),
    )
)PY";

static const char* kMathExtrasShim = R"PY(
import math as _m

def _dpy_dist(p, q):
    if len(p) != len(q):
        raise ValueError("math.dist() points must have identical dimensions")
    total = 0.0
    for i in range(len(p)):
        d = p[i] - q[i]
        total += d * d
    return _m.sqrt(total)

def _dpy_hypot(*coords):
    total = 0.0
    for v in coords:
        total += v * v
    return _m.sqrt(total)

def _dpy_prod(values, start=1):
    res = start
    for v in values:
        res *= v
    return res

def _dpy_comb(n, k):
    ni = int(n)
    ki = int(k)
    if ni < 0 or ki < 0:
        raise ValueError("math.comb() requires non-negative integers")
    if ki > ni:
        return 0
    if ki > ni - ki:
        ki = ni - ki
    num = 1
    for i in range(1, ki + 1):
        num = (num * (ni - ki + i)) // i
    return num

if not hasattr(_m, "dist"):
    _m.dist = _dpy_dist
_m.hypot = _dpy_hypot
if not hasattr(_m, "prod"):
    _m.prod = _dpy_prod
if not hasattr(_m, "comb"):
    _m.comb = _dpy_comb
)PY";

static const char* kItertoolsShim = R"PY(
def product(*iterables, **kw):
    rep = int(kw.get("repeat", 1))
    pools = [list(it) for it in iterables] * rep
    out = [[]]
    for pool in pools:
        next_out = []
        for prefix in out:
            for item in pool:
                next_out.append(prefix + [item])
        out = next_out
    return [tuple(row) for row in out]

class _ChainFn:
    def __call__(self, *iterables):
        for it in iterables:
            for item in it:
                yield item
    def from_iterable(self, iterables):
        for it in iterables:
            for item in it:
                yield item

chain = _ChainFn()

def combinations(iterable, r):
    items = list(iterable)
    n = len(items)
    k = int(r)
    if k < 0 or k > n:
        return
    idx = list(range(k))
    yield tuple([items[i] for i in idx])
    while True:
        pos = k - 1
        while pos >= 0 and idx[pos] == pos + n - k:
            pos -= 1
        if pos < 0:
            return
        idx[pos] += 1
        for j in range(pos + 1, k):
            idx[j] = idx[j - 1] + 1
        yield tuple([items[i] for i in idx])

def permutations(iterable, r=None):
    items = list(iterable)
    n = len(items)
    k = n if r is None else int(r)
    if k < 0 or k > n:
        return
    used = [False] * n
    cur = []
    out = []
    def _dfs():
        if len(cur) == k:
            out.append(tuple(cur))
            return
        for i in range(n):
            if not used[i]:
                used[i] = True
                cur.append(items[i])
                _dfs()
                cur.pop()
                used[i] = False
    _dfs()
    for row in out:
        yield row

def islice(iterable, *args):
    nargs = len(args)
    if nargs == 1:
        start, stop, step = 0, args[0], 1
    elif nargs == 2:
        start, stop, step = args[0], args[1], 1
    elif nargs == 3:
        start, stop, step = args[0], args[1], args[2]
    else:
        raise TypeError("islice expected 2 to 4 arguments")
    start = 0 if start is None else int(start)
    step = 1 if step is None else int(step)
    if step <= 0:
        raise ValueError("islice step must be positive")
    idx = 0
    next_emit = start
    for item in iterable:
        if stop is not None and idx >= stop:
            break
        if idx == next_emit:
            yield item
            next_emit += step
        idx += 1

def repeat(obj, times=None):
    if times is None:
        while True:
            yield obj
    else:
        for _ in range(int(times)):
            yield obj

def cycle(iterable):
    saved = []
    for item in iterable:
        yield item
        saved.append(item)
    if len(saved) == 0:
        return
    while True:
        for item in saved:
            yield item

def count(start=0, step=1):
    cur = start
    while True:
        yield cur
        cur += step

def zip_longest(*iterables, **kw):
    fillvalue = kw.get("fillvalue", None)
    lists = [list(it) for it in iterables]
    if len(lists) == 0:
        return
    max_len = 0
    for lst in lists:
        if len(lst) > max_len:
            max_len = len(lst)
    for i in range(max_len):
        row = []
        for lst in lists:
            row.append(lst[i] if i < len(lst) else fillvalue)
        yield tuple(row)
)PY";

static const char* kStatisticsShim = R"PY(
import math as _m

def mean(data):
    vals = list(data)
    if len(vals) == 0:
        raise ValueError("mean requires at least one data point")
    total = 0.0
    for v in vals:
        total += v
    return total / len(vals)

def median(data):
    vals = sorted(list(data))
    n = len(vals)
    if n == 0:
        raise ValueError("no median for empty data")
    mid = n // 2
    if n % 2 == 1:
        return vals[mid]
    return 0.5 * (vals[mid - 1] + vals[mid])

def variance(data, xbar=None):
    vals = list(data)
    n = len(vals)
    if n < 2:
        raise ValueError("variance requires at least two data points")
    avg = mean(vals) if xbar is None else xbar
    acc = 0.0
    for v in vals:
        d = v - avg
        acc += d * d
    return acc / (n - 1)

def stdev(data, xbar=None):
    return _m.sqrt(variance(data, xbar))
)PY";

void installCpythonCompatShim() {
    // 1. Install transpiler sentinels, _dpy_bytes_repeat, and bool-safe sum into builtins
    if (py_GlobalRef builtins = py_getmodule("builtins")) {
        if (!py_exec(kCpythonBuiltinsShim, "<dpy_builtins_shim>", EXEC_MODE, builtins)) {
            py_clearexc(nullptr);
        }
        // Mirror sentinels in __main__ globals for direct fast lookup
        if (py_ItemRef req = py_getdict(builtins, py_name("_DPY_REQ"))) {
            py_setglobal(py_name("_DPY_REQ"), req);
        }
        if (py_ItemRef def = py_getdict(builtins, py_name("_DPY_DEF"))) {
            py_setglobal(py_name("_DPY_DEF"), def);
        }
        if (py_ItemRef br = py_getdict(builtins, py_name("_dpy_bytes_repeat"))) {
            py_setglobal(py_name("_dpy_bytes_repeat"), br);
        }
    }

    // 2. Extend `math` module with dist, N-D hypot, prod, comb
    if (py_GlobalRef mathMod = py_getmodule("math")) {
        if (!py_exec(kMathExtrasShim, "<dpy_math_shim>", EXEC_MODE, mathMod)) {
            py_clearexc(nullptr);
        }
    }

    // 3. Register missing 3D stdlib modules ONLY if absent
    if (py_getmodule("colorsys") == nullptr) {
        py_GlobalRef cs = py_newmodule("colorsys");
        if (!py_exec(kColorsysShim, "<dpy_colorsys_shim>", EXEC_MODE, cs)) {
            py_clearexc(nullptr);
        }
    }
    if (py_getmodule("itertools") == nullptr) {
        py_GlobalRef it = py_newmodule("itertools");
        if (!py_exec(kItertoolsShim, "<dpy_itertools_shim>", EXEC_MODE, it)) {
            py_clearexc(nullptr);
        }
    }
    if (py_getmodule("statistics") == nullptr) {
        py_GlobalRef st = py_newmodule("statistics");
        if (!py_exec(kStatisticsShim, "<dpy_statistics_shim>", EXEC_MODE, st)) {
            py_clearexc(nullptr);
        }
    }
}

std::string remapTracebackLines(const std::string& rawError, const std::vector<int>& lineMap) {
    if (rawError.empty() || lineMap.empty()) return rawError;
    const std::string marker = "File \"draftrig_script.py\", line ";
    std::string out;
    out.reserve(rawError.size() + 16);
    size_t pos = 0;
    while (pos < rawError.size()) {
        const size_t found = rawError.find(marker, pos);
        if (found == std::string::npos) {
            out.append(rawError, pos, rawError.size() - pos);
            break;
        }
        out.append(rawError, pos, (found + marker.size()) - pos);
        size_t numStart = found + marker.size();
        size_t numEnd = numStart;
        while (numEnd < rawError.size() && std::isdigit(static_cast<unsigned char>(rawError[numEnd])) != 0) {
            ++numEnd;
        }
        if (numEnd > numStart) {
            const int transpiledLine = std::atoi(rawError.substr(numStart, numEnd - numStart).c_str());
            const int origLine = mapTranspiledLineToOriginal(lineMap, transpiledLine);
            out += std::to_string(origLine);
            pos = numEnd;
        } else {
            pos = numStart;
        }
    }
    return out;
}

std::string buildResponseJson(
    bool ok,
    const std::string& error,
    const std::vector<std::string>& logs,
    const std::vector<std::string>& commands,
    const std::vector<TranspileWarning>& warnings,
    const std::vector<int>& lineMap,
    bool cacheHit,
    int64_t transpileUs,
    int64_t elapsedMs
) {
    std::ostringstream oss;
    oss << "{\"ok\":" << (ok ? "true" : "false")
        << ",\"error\":" << jsonQuoted(error)
        << ",\"logs\":[";
    for (size_t i = 0; i < logs.size(); ++i) {
        if (i > 0) oss << ",";
        oss << jsonQuoted(logs[i]);
    }
    oss << "],\"commands\":[";
    for (size_t i = 0; i < commands.size(); ++i) {
        if (i > 0) oss << ",";
        oss << commands[i];
    }
    oss << "],\"warnings\":[";
    for (size_t i = 0; i < warnings.size(); ++i) {
        if (i > 0) oss << ",";
        oss << "{\"line\":" << warnings[i].originalLine
            << ",\"code\":" << jsonQuoted(warnings[i].code)
            << ",\"message\":" << jsonQuoted(warnings[i].message) << "}";
    }
    oss << "],\"lineMap\":[";
    for (size_t i = 0; i < lineMap.size(); ++i) {
        if (i > 0) oss << ",";
        oss << lineMap[i];
    }
    oss << "],\"cacheHit\":" << (cacheHit ? "true" : "false")
        << ",\"transpileUs\":" << transpileUs
        << ",\"elapsedMs\":" << elapsedMs << "}";
    return oss.str();
}

std::string executeDraftRigPythonUtf8(
    const std::string& rawCode,
    int maxCommands,
    int64_t timeoutMs,
    const std::string& activeNodeName = ""
) {
    if (rawCode.empty()) {
        return "{\"ok\":false,\"error\":\"Script source is empty\",\"logs\":[],\"commands\":[],\"warnings\":[],\"lineMap\":[],\"cacheHit\":false,\"transpileUs\":0,\"elapsedMs\":0}";
    }

    const TranspileResult transpiled = transpileCached(sanitizeUtf8(rawCode));
    const std::string& code = transpiled.code;
    std::lock_guard<std::mutex> lock(g_pocketpyMutex);

    if (!g_pocketpyInitialized) {
        py_initialize();
        g_pocketpyInitialized = true;
    } else {
        // CRITICAL: PocketPy stores `pk_current_vm` in `_Thread_local` TLS!
        // Kotlin coroutines (`Dispatchers.Default`) execute across multiple worker threads,
        // so we MUST bind the calling thread's TLS VM pointer to VM 0 before `py_resetvm()`.
        py_switchvm(0);
        py_resetvm();
    }

    ScriptRunContext ctx;
    ctx.maxCommands = std::clamp<int>(maxCommands, 1, 500);
    ctx.timeoutMs = std::clamp<int64_t>(timeoutMs, 50, 30000);
    ctx.startTime = std::chrono::steady_clock::now();

    py_setvmctx(&ctx);
    hardenSandboxAndRegisterDpy();
    installCpythonCompatShim();

    // Set `dpy._active_name` directly in C++ so ZERO lines are prepended to user code
    if (!activeNodeName.empty()) {
        if (py_GlobalRef dpyMod = py_getmodule("dpy")) {
            const std::string cleanActive = sanitizeUtf8(activeNodeName);
            py_newstr(py_emplacedict(dpyMod, py_name("_active_name")), cleanActive.c_str());
        }
    }

    // Surface structured transpiler warnings into script logs
    for (const auto& w : transpiled.warnings) {
        if (static_cast<int>(ctx.logs.size()) < kMaxLogLines) {
            ctx.logs.push_back("[Transpiler Warning L" + std::to_string(w.originalLine) + "] " + w.message);
        }
    }

    bool ok = false;
    std::string errorMsg;

    py_watchdog_begin(ctx.timeoutMs);
    ok = py_exec(code.c_str(), "draftrig_script.py", EXEC_MODE, nullptr);
    py_watchdog_end();

    if (!ctx.pendingLine.empty() && static_cast<int>(ctx.logs.size()) < kMaxLogLines) {
        ctx.logs.push_back(ctx.pendingLine);
        ctx.pendingLine.clear();
    }

    if (!ok) {
        if (ctx.timedOut || py_matchexc(tp_TimeoutError)) {
            errorMsg = "Script timed out (infinite loop protection)";
            py_clearexc(nullptr);
        } else {
            char* formatted = py_formatexc();
            if (formatted != nullptr) {
                errorMsg = remapTracebackLines(sanitizeUtf8(formatted), transpiled.lineMap);
                py_free(formatted);
                // Helpful Levenshtein hint if user mistyped a `dpy.<fn>` attribute
                const size_t attrPos = errorMsg.find("has no attribute '");
                if (attrPos != std::string::npos && errorMsg.find("dpy") != std::string::npos) {
                    const size_t start = attrPos + 18;
                    const size_t end = errorMsg.find('\'', start);
                    if (end != std::string::npos && end > start) {
                        const std::string badAttr = errorMsg.substr(start, end - start);
                        static const char* kCommonOps[] = {
                            "add_primitive", "add_camera", "add_camera_shot", "add_character", "add_loft_limb",
                            "add_limb_between", "mirror_part", "get_bounds", "verify_assembly", "animate_assembly",
                            "get_scene_summary", "spawn_vault_asset", "move", "rotate", "scale", "keyframe",
                            "keyframe_transform", "set_material", "set_toon_shader", "set_real_height",
                            "auto_rig_mesh", "pose_bone", "solve_ik", "pin_limb", "inbetween_pose", "verify_rig",
                            "walk_to_target", "set_locomotion_style",
                            "create_hair_strand", "add_spring_bone", "set_facial_expression", "set_color_grading",
                            "set_procedural_hdri", "set_procedural_pbr", "set_advanced_skin_mat", "auto_fit_asset", "apply_studio_lookdev",
                            "list_vault_materials", "apply_vault_material", "customize_vault_material",
                            "build_body_colliders", "attach_character_cloth", "set_cloth_material",
                            "extrude_physics_chain", "tune_physics_chain", "bake_character_physics",
                            "place_rig_landmarks", "add_rig_limb", "match_rebuild_rig",
                            "solve_3bone_ik", "smart_bind_rig", "toggle_facial_rig",
                            "rig_hand_fingers", "snap_rig_joint", "calibrate_pose_offset",
                            "paint_bone_weight", "set_weight_heatmap_mode",
                            "auto_uv_pack", "paint_texture_3d", "mesh_edit_op",
                            "bake_high_to_low", "set_proportional_edit", "organize_collection",
                            "subdivide_smooth", "add_solidify", "apply_mirror_weld", "skin_from_bones",
                            "shrinkwrap_to", "add_curve_tube", "boolean_remesh", "deform_and_clean",
                            "set_timeline_duration", "optimize_mesh_lod",
                            "import_large_scene", "set_scene_lod",
                            "set_cloth_v2_solver", "add_cloth_seam_or_softbody",
                            "export_uv_paint_kit", "generate_pbr_from_albedo", "set_material_flipbook_and_cutout",
                            "import_audio_and_lipsync", "set_keyframe_curve", "set_onion_skinning", "add_vfx_particle_emitter",
                            "setup_stage", "add_part", "add_batch_parts", "add_styled_row", "add_camera_move",
                            "audit_scene", "animate_prop_loop", "setup_turntable", "prepare_game_ready",
                            "place_relative", "frame_camera", "add_radial_ring", "add_lighting_rig",
                            "add_arch_or_frame", "add_scatter_zone", "add_building_block",
                            "add_street_segment", "add_storyboard_shots",
                            "sculpt_stroke", "sculpt_path", "sdf_sculpt", "bake_pbr_atlas",
                            "erode_terrain", "grow_tree_pro", "add_wind_grass",
                            "add_room_shell", "add_furniture_prop", "add_vehicle",
                            "choreograph_character", "apply_palette_theme", "add_nature_cluster",
                            "add_loft_profile", "connect_points_beam", "add_grid_surface",
                            "apply_surface_recipe", "add_secondary_overlap", "add_product_studio",
                            "add_title_card_3d", "add_vfx_setpiece", "add_stairs_or_bridge",
                            "spawn_preset_scene", "add_camera_shake_rig", "animate_exploded_view",
                            "add_data_chart_3d", "animate_beat_sync", "add_flock_formation",
                            "add_gear_mechanism", "add_neon_sign", "add_dialogue_cameras",
                            "set_realism_pass", "set_glass_water_material", "set_director_reel_mode",
                            "optimize_mesh_pro", "unwrap_uv_xatlas", "boolean_manifold",
                            "add_aaa_vfx", "fuse_aaa_vfx", "set_vfx_erosion", "add_impact_frames",
                            "add_water_lake", "add_landscape", "set_weather_preset", "clear_scene"
                        };
                        std::string best = "add_primitive";
                        int bestDist = 999;
                        for (const char* cand : kCommonOps) {
                            int d = levenshteinDist(badAttr, cand);
                            if (d < bestDist) {
                                bestDist = d;
                                best = cand;
                            }
                        }
                        if (bestDist <= 6) {
                            errorMsg += " Did you mean dpy." + best + "()?";
                        }
                    }
                }
            } else {
                errorMsg = "Python execution error";
            }
            py_clearexc(nullptr);
        }
        // Atomic safety: clear partial commands on error so scene is never partially mutated
        ctx.commands.clear();
    }

    py_setvmctx(nullptr);

    const int64_t elapsedMs = std::chrono::duration_cast<std::chrono::milliseconds>(
        std::chrono::steady_clock::now() - ctx.startTime
    ).count();

    return buildResponseJson(
        ok,
        errorMsg,
        ctx.logs,
        ctx.commands,
        transpiled.warnings,
        transpiled.lineMap,
        transpiled.cacheHit,
        transpiled.elapsedUs,
        elapsedMs
    );
}

} // namespace draftrig_py

#ifndef DRAFTRIG_HOST_TEST
namespace {

std::string jbyteArrayToStdString(JNIEnv* env, jbyteArray arr) {
    std::string out;
    if (arr != nullptr) {
        const jsize len = env->GetArrayLength(arr);
        if (len > 0) {
            out.resize(static_cast<size_t>(len));
            env->GetByteArrayRegion(arr, 0, len, reinterpret_cast<jbyte*>(out.data()));
        }
    }
    return out;
}

jbyteArray stdStringToJbyteArray(JNIEnv* env, const std::string& s) {
    const jsize outLen = static_cast<jsize>(s.size());
    jbyteArray outArr = env->NewByteArray(outLen);
    if (outArr != nullptr && outLen > 0) {
        env->SetByteArrayRegion(outArr, 0, outLen, reinterpret_cast<const jbyte*>(s.data()));
    }
    return outArr;
}

} // namespace

extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_example_engine_scripting_NativePythonBridge_nativeExecuteDraftRigPython(
    JNIEnv* env,
    jclass /*clazz*/,
    jbyteArray sourceUtf8,
    jint maxCommands,
    jlong timeoutMs
) {
    const std::string rawCode = jbyteArrayToStdString(env, sourceUtf8);
    const std::string response = draftrig_py::executeDraftRigPythonUtf8(
        rawCode,
        static_cast<int>(maxCommands),
        static_cast<int64_t>(timeoutMs),
        ""
    );
    return stdStringToJbyteArray(env, response);
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_example_engine_scripting_NativePythonBridge_nativeExecuteDraftRigPythonWithActive(
    JNIEnv* env,
    jclass /*clazz*/,
    jbyteArray sourceUtf8,
    jint maxCommands,
    jlong timeoutMs,
    jbyteArray activeNodeNameUtf8
) {
    const std::string rawCode = jbyteArrayToStdString(env, sourceUtf8);
    const std::string activeName = jbyteArrayToStdString(env, activeNodeNameUtf8);
    const std::string response = draftrig_py::executeDraftRigPythonUtf8(
        rawCode,
        static_cast<int>(maxCommands),
        static_cast<int64_t>(timeoutMs),
        activeName
    );
    return stdStringToJbyteArray(env, response);
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_example_engine_scripting_NativePythonBridge_nativeTranspileDraftRigPython(
    JNIEnv* env,
    jclass /*clazz*/,
    jbyteArray sourceUtf8
) {
    const std::string rawCode = jbyteArrayToStdString(env, sourceUtf8);
    const draftrig_py::TranspileResult res = draftrig_py::transpileCached(draftrig_py::sanitizeUtf8(rawCode));
    return stdStringToJbyteArray(env, draftrig_py::transpileResultToJson(res));
}
#endif
