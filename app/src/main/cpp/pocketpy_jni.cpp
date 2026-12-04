#ifndef DRAFTRIG_HOST_TEST
#include <jni.h>
#endif
#include <pocketpy.h>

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

// ---------- Sandbox Callbacks ----------

char* sandboxImportFile(const char* /*path*/) {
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
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readFloatArg(py_arg(1), &x)) return false;
    if (!readFloatArg(py_arg(2), &y)) return false;
    if (!readFloatArg(py_arg(3), &z)) return false;
    if (!readFloatArg(py_arg(4), &fov)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"add_camera\""
        << ",\"name\":" << jsonQuoted(name)
        << ",\"x\":" << jsonNum(x) << ",\"y\":" << jsonNum(y) << ",\"z\":" << jsonNum(z)
        << ",\"fov\":" << jsonNum(fov) << "}";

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
    double sx, sy, sz;
    if (!readStringArg(py_arg(0), &name)) return false;
    if (!readFloatArg(py_arg(1), &sx)) return false;
    if (!readFloatArg(py_arg(2), &sy)) return false;
    if (!readFloatArg(py_arg(3), &sz)) return false;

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
    if (!readStringArg(py_arg(0), &camName)) return false;
    if (!readStringArg(py_arg(1), &targetName)) return false;
    if (!readBoolArg(py_arg(2), &follow)) return false;

    std::ostringstream oss;
    oss << "{\"op\":\"camera_look_at\",\"camName\":" << jsonQuoted(camName)
        << ",\"targetName\":" << jsonQuoted(targetName)
        << ",\"follow\":" << (follow ? "true" : "false") << "}";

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
    // NOTE: PocketPy v2.1.6 `py_newfunction()` only allows literal defaults (num, str, bool, None, tuple).
    // NEVER use `[]` or `{}` in signatures — PocketPy aborts with SIGABRT on invalid signature syntax!
    // Every function includes at least one default so PocketPy compiles it as FuncType_NORMAL (supports kwargs).
    py_bind(dpy, "add_primitive(kind='cube', name='', x=0.0, y=0.0, z=0.0, rx=0.0, ry=0.0, rz=0.0, sx=1.0, sy=1.0, sz=1.0, color='#38BDF8')", dpy_add_primitive);
    py_bind(dpy, "add_camera(name='Script Cam', x=0.0, y=2.0, z=6.0, fov=45.0)", dpy_add_camera);
    py_bind(dpy, "create_mesh(name='CustomMesh', vertices=None, faces=None, color='#38BDF8')", dpy_create_mesh);
    py_bind(dpy, "add_terrain(name='Terrain', size=16.0, height=3.5, seed=42, resolution=24, color='#4D7C52')", dpy_add_terrain);
    py_bind(dpy, "array_linear(kind='cube', prefix='Item', count=5, startX=0.0, startY=0.5, startZ=0.0, stepX=1.5, stepY=0.0, stepZ=0.0, rotStepY=0.0, sx=1.0, sy=1.0, sz=1.0, color='#38BDF8')", dpy_array_linear);
    py_bind(dpy, "array_radial(kind='cylinder', prefix='Pillar', count=8, radius=5.0, centerX=0.0, centerY=0.0, centerZ=0.0, sx=0.5, sy=2.5, sz=0.5, color='#D4AF37')", dpy_array_radial);
    py_bind(dpy, "scatter(kind='cone', prefix='Prop', count=20, radius=10.0, seed=7, minScale=0.7, maxScale=1.6, color='#2E7D32')", dpy_scatter);
    py_bind(dpy, "move(name='', x=0.0, y=0.0, z=0.0)", dpy_move);
    py_bind(dpy, "rotate(name='', rx=0.0, ry=0.0, rz=0.0)", dpy_rotate);
    py_bind(dpy, "scale(name='', sx=1.0, sy=1.0, sz=1.0)", dpy_scale);
    py_bind(dpy, "delete(name='')", dpy_delete);
    py_bind(dpy, "set_material(name='', color='#38BDF8', metallic=0.1, roughness=0.45)", dpy_set_material);
    py_bind(dpy, "set_physics(name='', dynamic=True, mass=1.0, bounciness=0.45)", dpy_set_physics);
    py_bind(dpy, "add_cloth(preset='flag', name='Cloth', x=0.0, y=2.5, z=0.0, wind=4.0)", dpy_add_cloth);
    py_bind(dpy, "keyframe(name='', frame=0, x=0.0, y=0.0, z=0.0)", dpy_keyframe);
    py_bind(dpy, "animate_orbit(name='', centerX=0.0, centerY=1.5, centerZ=0.0, radius=6.0, startFrame=0, endFrame=120, loops=1.0)", dpy_animate_orbit);
    py_bind(dpy, "camera_look_at(camName='', targetName='', follow=False)", dpy_camera_look_at);
    py_bind(dpy, "camera_shake(camName='', preset='handheld', intensity=0.5)", dpy_camera_shake);
    py_bind(dpy, "camera_cut(frame=0, camName='Camera 1', blendFrames=0)", dpy_camera_cut);

    // Expose `dpy` directly in __main__ globals as well as via `import dpy`
    py_setglobal(py_name("dpy"), dpy);
}

std::string buildResponseJson(
    bool ok,
    const std::string& error,
    const std::vector<std::string>& logs,
    const std::vector<std::string>& commands,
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
    oss << "],\"elapsedMs\":" << elapsedMs << "}";
    return oss.str();
}

std::string executeDraftRigPythonUtf8(
    const std::string& rawCode,
    int maxCommands,
    int64_t timeoutMs
) {
    if (rawCode.empty()) {
        return "{\"ok\":false,\"error\":\"Script source is empty\",\"logs\":[],\"commands\":[],\"elapsedMs\":0}";
    }

    const std::string code = sanitizeUtf8(rawCode);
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
    ctx.timeoutMs = std::clamp<int64_t>(timeoutMs, 50, 5000);
    ctx.startTime = std::chrono::steady_clock::now();

    py_setvmctx(&ctx);
    hardenSandboxAndRegisterDpy();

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
                errorMsg = sanitizeUtf8(formatted);
                py_free(formatted);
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

    return buildResponseJson(ok, errorMsg, ctx.logs, ctx.commands, elapsedMs);
}

} // namespace draftrig_py

#ifndef DRAFTRIG_HOST_TEST
extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_example_engine_scripting_NativePythonBridge_nativeExecuteDraftRigPython(
    JNIEnv* env,
    jclass /*clazz*/,
    jbyteArray sourceUtf8,
    jint maxCommands,
    jlong timeoutMs
) {
    std::string rawCode;
    if (sourceUtf8 != nullptr) {
        const jsize len = env->GetArrayLength(sourceUtf8);
        if (len > 0) {
            rawCode.resize(static_cast<size_t>(len));
            env->GetByteArrayRegion(
                sourceUtf8,
                0,
                len,
                reinterpret_cast<jbyte*>(rawCode.data())
            );
        }
    }

    const std::string response = draftrig_py::executeDraftRigPythonUtf8(
        rawCode,
        static_cast<int>(maxCommands),
        static_cast<int64_t>(timeoutMs)
    );

    const jsize outLen = static_cast<jsize>(response.size());
    jbyteArray outArr = env->NewByteArray(outLen);
    if (outArr != nullptr && outLen > 0) {
        env->SetByteArrayRegion(
            outArr,
            0,
            outLen,
            reinterpret_cast<const jbyte*>(response.data())
        );
    }
    return outArr;
}
#endif
