package com.example.engine.filament

import android.content.Context
import android.os.Build
import java.io.File
import java.io.FileOutputStream
import java.io.PrintWriter
import java.io.StringWriter
import java.nio.charset.StandardCharsets
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 100% offline, zero-permission on-device crash breadcrumb logger and safe-shader circuit breaker
 * for Google Filament 1.82.0.
 *
 * Writes every milestone synchronously with [java.io.FileDescriptor.sync] so even a hard native
 * C++ `SIGABRT`/`SIGSEGV` inside vendor GPU drivers leaves behind the exact last step executed.
 */
object FilamentCrashDiagnostics {

    internal const val DIAG_FILE_NAME = "draftrig_viewport_diag.txt"
    internal const val SAFE_SHADER_FLAG_NAME = "draftrig_safe_shader.flag"
    private const val MAX_STACK_FRAMES = 12

    private val handlerInstalled = AtomicBoolean(false)

    internal fun diagFile(context: Context): File = File(context.filesDir, DIAG_FILE_NAME)

    internal fun safeShaderFlagFile(context: Context): File = File(context.filesDir, SAFE_SHADER_FLAG_NAME)

    fun buildDeviceSummary(): String = buildString {
        append("abi=").append(Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown")
        append(" sdk=").append(Build.VERSION.SDK_INT)
        append(" hw=").append(Build.HARDWARE ?: "unknown")
        append(" model=").append(Build.MANUFACTURER ?: "unknown").append(' ').append(Build.MODEL ?: "unknown")
    }

    private fun writeSync(file: File, text: String, append: Boolean) {
        try {
            file.parentFile?.mkdirs()
            FileOutputStream(file, append).use { fos ->
                fos.write(text.toByteArray(StandardCharsets.UTF_8))
                fos.flush()
                try {
                    fos.fd.sync()
                } catch (_: Throwable) {
                    // Best-effort fsync on filesystems that disallow fd.sync()
                }
            }
        } catch (_: Throwable) {
            // Diagnostics must never crash the host application
        }
    }

    /**
     * Starts a fresh viewport diagnostic session file, truncating any previous session.
     */
    fun beginViewportSession(context: Context, deviceSummary: String = buildDeviceSummary()) {
        val header = buildString {
            append("SESSION_START=").append(System.currentTimeMillis()).append('\n')
            append("DEVICE=").append(deviceSummary).append('\n')
            append("STEP=EDITOR_ENTER\n")
        }
        writeSync(diagFile(context), header, append = false)
    }

    /**
     * Appends a single synchronous breadcrumb milestone.
     */
    fun markStep(context: Context?, step: String) {
        val ctx = context ?: return
        writeSync(diagFile(ctx), "STEP=$step\n", append = true)
    }

    /**
     * Marks graceful screen teardown so subsequent launches know the session ended cleanly.
     */
    fun markCleanDispose(context: Context?) {
        markStep(context, "CLEAN_DISPOSE")
    }

    /**
     * Idempotently chains onto the existing default uncaught exception handler so fatal Kotlin/Java
     * exceptions are flushed synchronously before process death.
     */
    fun installUncaughtExceptionHandler(context: Context) {
        if (!handlerInstalled.compareAndSet(false, true)) return
        val appCtx = context.applicationContext ?: context
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                val sw = StringWriter()
                val pw = PrintWriter(sw)
                throwable.printStackTrace(pw)
                val traceLines = sw.toString().lineSequence().take(MAX_STACK_FRAMES + 1).joinToString("\n")
                val entry = buildString {
                    append("THREAD=").append(thread.name).append('\n')
                    append("UNCAUGHT_EXCEPTION=").append(throwable.javaClass.name)
                        .append(": ").append(throwable.message ?: "").append('\n')
                    append(traceLines).append('\n')
                }
                writeSync(diagFile(appCtx), entry, append = true)
                recordShaderCompileCrashIfNeeded(appCtx)
            } catch (_: Throwable) {
                // Never mask original exception
            } finally {
                previous?.uncaughtException(thread, throwable)
            }
        }
    }

    /**
     * Inspects raw diagnostic text for an interrupted `SHADER_COMPILE_START(...)` without matching
     * `SHADER_COMPILE_OK(...)`.
     */
    internal fun didCrashDuringShaderCompile(rawLog: String): Boolean {
        var lastStartKind: String? = null
        var lastOkKind: String? = null
        for (line in rawLog.lineSequence()) {
            val trimmed = line.trim()
            if (trimmed.startsWith("STEP=SHADER_COMPILE_START(") && trimmed.endsWith(")")) {
                lastStartKind = trimmed.removePrefix("STEP=SHADER_COMPILE_START(").removeSuffix(")")
            } else if (trimmed.startsWith("STEP=SHADER_COMPILE_OK(") && trimmed.endsWith(")")) {
                lastOkKind = trimmed.removePrefix("STEP=SHADER_COMPILE_OK(").removeSuffix(")")
            }
        }
        return lastStartKind != null && lastStartKind != lastOkKind
    }

    /**
     * Self-healing circuit breaker: if the previous session crashed during `MaterialBuilder`
     * offline shader compilation, writes [SAFE_SHADER_FLAG_NAME] so future launches stay safely
     * on `UbershaderProvider` without re-triggering the compiler abort.
     */
    fun recordShaderCompileCrashIfNeeded(context: Context): Boolean {
        val file = diagFile(context)
        if (!file.exists()) return false
        val raw = try { file.readText(StandardCharsets.UTF_8) } catch (_: Throwable) { return false }
        if (didCrashDuringShaderCompile(raw)) {
            writeSync(safeShaderFlagFile(context), "SAFE_UBERSHADER_ONLY=1\n", append = false)
            return true
        }
        return false
    }

    /**
     * Returns true if the safe-shader circuit breaker flag is active on disk.
     */
    fun shouldUseSafeUbershaderOnly(context: Context?): Boolean {
        val ctx = context ?: return false
        return try {
            safeShaderFlagFile(ctx).exists()
        } catch (_: Throwable) {
            false
        }
    }

    /**
     * Reads and formats the previous crash diagnostic report if and only if the last session
     * started without reaching `STEP=FRAME1_RENDER_OK`, recorded an `UNCAUGHT_EXCEPTION=`, or
     * aborted during `SHADER_COMPILE_START(...)` without `SHADER_COMPILE_OK(...)`.
     * Returns `null` on missing files or clean sessions.
     */
    fun readLastCrashReport(context: Context): String? {
        val file = diagFile(context)
        if (!file.exists()) return null
        val raw = try { file.readText(StandardCharsets.UTF_8) } catch (_: Throwable) { return null }
        if (!raw.contains("SESSION_START=")) return null

        val hasFrame1Ok = raw.contains("STEP=FRAME1_RENDER_OK")
        val hasUncaught = raw.contains("UNCAUGHT_EXCEPTION=")
        val crashedInShader = didCrashDuringShaderCompile(raw)
        if (hasFrame1Ok && !hasUncaught && !crashedInShader) {
            return null
        }

        val lastStep = raw.lineSequence()
            .map { it.trim() }
            .lastOrNull { it.startsWith("STEP=") }
            ?.removePrefix("STEP=")
            ?: "UNKNOWN"
        val deviceLine = raw.lineSequence()
            .map { it.trim() }
            .firstOrNull { it.startsWith("DEVICE=") }
            ?.removePrefix("DEVICE=")
            ?: "unknown"

        return buildString {
            append("Last step: ").append(lastStep).append('\n')
            append("Device: ").append(deviceLine).append('\n')
            if (crashedInShader) {
                append("Safe Mode: Ubershader circuit breaker enabled.\n")
            }
            append('\n')
            append(raw.trim().take(2400))
        }
    }

    /**
     * Clears the saved viewport diagnostic log after the user dismisses the report.
     */
    fun clearCrashReport(context: Context) {
        try {
            val file = diagFile(context)
            if (file.exists()) file.delete()
        } catch (_: Throwable) {
            // Non-fatal
        }
    }
}
