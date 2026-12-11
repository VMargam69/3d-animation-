#pragma once

#include <cstdint>
#include <string>
#include <vector>

namespace draftrig_py {

struct TranspileWarning {
    int originalLine = 1;
    std::string code;
    std::string message;
};

struct TranspileResult {
    std::string code;
    /** 1-based original source line for each 1-based transpiled line (index = transpiledLine - 1). */
    std::vector<int> lineMap;
    std::vector<TranspileWarning> warnings;
    bool cacheHit = false;
    int64_t elapsedUs = 0;
};

/**
 * Pure C++17 Single-Pass Lexer + Mini-AST Transpiler for CPython -> PocketPy v2.2.0.
 * Zero Android/JNI dependencies so it compiles identically on Android NDK and host C++17 tests.
 *
 * Implements all 11 CPython-to-PocketPy syntax compatibility rewrites while tracking an exact
 * 1-based Source Line Map (`transpiledLine -> originalLine`) and emitting structured warnings
 * for unsafe edge cases (such as nested try/finally containing an early return).
 */
TranspileResult transpile(const std::string& rawSource);

/**
 * Thread-safe FNV-1a64 16-entry LRU cached wrapper around `transpile(...)`.
 * Dry-Run -> Live Run on identical script hits the cache in < 0.01 ms.
 */
TranspileResult transpileCached(const std::string& rawSource);

/** Clears the 16-entry LRU transpiler cache (primarily for deterministic benchmarks/tests). */
void clearTranspileCache();

/** Maps a 1-based transpiled line number back to its 1-based original source line number. */
int mapTranspiledLineToOriginal(const std::vector<int>& lineMap, int transpiledLine);

/** Serializes a TranspileResult to compact UTF-8 JSON for JNI / diagnostics. */
std::string transpileResultToJson(const TranspileResult& result);

} // namespace draftrig_py
