package com.example.diagnostics

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class CrashDiagnosticReport(
    val crashType: String,
    val summary: String,
    val fullReport: String,
    val timestampMs: Long
)

/**
 * TAREFA 2: Sistema leve de captura de crashes Java/Kotlin e crashes nativos C/C++ (API 30+),
 * persistido em SharedPreferences dedicado ("dexrecorder_crash_prefs") com gravação síncrona (commit()).
 */
object CrashDiagnosticsStore {

    private const val TAG = "CrashDiagnosticsStore"
    internal const val PREFS_NAME = "dexrecorder_crash_prefs"
    private const val KEY_CRASH_TYPE = "crash_type"
    private const val KEY_CRASH_SUMMARY = "crash_summary"
    private const val KEY_CRASH_FULL_REPORT = "crash_full_report"
    private const val KEY_CRASH_TIMESTAMP = "crash_timestamp"
    private const val KEY_LAST_CLEARED_TIMESTAMP = "last_cleared_timestamp"

    private const val MAX_STACK_LINES = 25
    internal const val MAX_NATIVE_TRACE_BYTES = 4096
    internal const val MAX_NATIVE_TRACE_LINES = 40
    internal const val JAVA_CRASH_TYPE = "Exceção Java/Kotlin"
    internal const val NATIVE_CRASH_TYPE = "Crash Nativo (C/C++ / .so)"
    internal const val PROCESS_CRASH_TYPE = "Crash do Processo (Android)"
    internal const val JAVA_EXIT_INFO_DEDUP_WINDOW_MS = 15_000L

    private val _latestCrash = MutableStateFlow<CrashDiagnosticReport?>(null)
    val latestCrash: StateFlow<CrashDiagnosticReport?> = _latestCrash.asStateFlow()

    @Volatile
    private var handlerInstalled = false

    fun installAndInspect(context: Context) {
        val appCtx = context.applicationContext ?: context
        installUncaughtExceptionHandler(appCtx)
        refreshFromDiskAndSystem(appCtx)
    }

    private fun installUncaughtExceptionHandler(appContext: Context) {
        if (handlerInstalled) return
        synchronized(this) {
            if (handlerInstalled) return
            val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
                try {
                    recordUncaughtException(appContext, thread.name, throwable)
                } catch (e: Throwable) {
                    Log.e(TAG, "Erro ao persistir diagnóstico de crash", e)
                } finally {
                    previousHandler?.uncaughtException(thread, throwable)
                }
            }
            handlerInstalled = true
        }
    }

    fun recordUncaughtException(
        context: Context,
        threadName: String,
        throwable: Throwable,
        timestampMs: Long = System.currentTimeMillis()
    ): CrashDiagnosticReport {
        val rootCause = unwrapRootCause(throwable)
        val exceptionName = throwable.javaClass.name
        val rootName = rootCause.javaClass.simpleName
        val message = (throwable.message ?: rootCause.message).orEmpty().take(240)
        val summary = buildString {
            append("Java/Kotlin (")
            append(threadName)
            append("): ")
            append(rootName)
            if (message.isNotBlank()) {
                append(" — ")
                append(message.take(140))
            }
        }

        val stackLines = buildStackTraceExcerpt(throwable, MAX_STACK_LINES)
        val fullReport = buildString {
            appendLine("=== DexRecorder Crash Diagnostic ===")
            appendLine("Data/Hora: ${formatTimestamp(timestampMs)}")
            appendLine("Tipo: Exceção Java/Kotlin")
            appendLine("Dispositivo: ${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE} / API ${Build.VERSION.SDK_INT})")
            appendLine("Thread: $threadName")
            appendLine("Exceção: $exceptionName")
            if (message.isNotBlank()) {
                appendLine("Mensagem: $message")
            }
            if (rootCause !== throwable) {
                appendLine("Causa raiz: ${rootCause.javaClass.name}: ${rootCause.message.orEmpty().take(240)}")
            }
            appendLine("--- Stack Trace (primeiras $MAX_STACK_LINES linhas) ---")
            append(stackLines)
        }.trim()

        val report = CrashDiagnosticReport(
            crashType = JAVA_CRASH_TYPE,
            summary = summary,
            fullReport = fullReport,
            timestampMs = timestampMs
        )
        saveReportSync(context, report)
        return report
    }

    internal fun hasDetailedJavaStackTrace(report: CrashDiagnosticReport?): Boolean {
        if (report == null) return false
        return report.crashType == JAVA_CRASH_TYPE &&
            (report.fullReport.contains("Stack Trace") || report.fullReport.contains("  at "))
    }

    /**
     * Decide se um registro de ApplicationExitInfo (REASON_CRASH / REASON_CRASH_NATIVE)
     * deve substituir o relatório atualmente salvo em SharedPreferences:
     * - REASON_CRASH_NATIVE nunca passa pelo UncaughtExceptionHandler -> aceito sempre que mais recente.
     * - REASON_CRASH genérico dentro de ~15s de um stack trace Java/Kotlin já salvo NÃO pode sobrescrever
     *   o stack trace detalhado (pois o ActivityManager registra o exit alguns ms/s após o handler Java).
     */
    internal fun shouldAcceptProcessExitReason(
        exitReason: Int,
        exitTimestampMs: Long,
        lastClearedTs: Long,
        currentSaved: CrashDiagnosticReport?
    ): Boolean {
        val isNative = exitReason == ApplicationExitInfo.REASON_CRASH_NATIVE
        val isGenericCrash = exitReason == ApplicationExitInfo.REASON_CRASH
        if (!isNative && !isGenericCrash) return false
        if (exitTimestampMs <= lastClearedTs) return false

        val currentTs = currentSaved?.timestampMs ?: 0L
        if (currentSaved == null || currentTs <= 0L) {
            return true
        }

        if (isNative) {
            return exitTimestampMs > currentTs
        }

        if (hasDetailedJavaStackTrace(currentSaved) &&
            kotlin.math.abs(exitTimestampMs - currentTs) <= JAVA_EXIT_INFO_DEDUP_WINDOW_MS
        ) {
            return false
        }

        return exitTimestampMs > currentTs
    }

    fun refreshFromDiskAndSystem(context: Context): CrashDiagnosticReport? {
        val appCtx = context.applicationContext ?: context
        var current = loadSavedReport(appCtx)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val nativeOrProcessReport = inspectHistoricalProcessExitReasons(appCtx, current)
            if (nativeOrProcessReport != null) {
                saveReportSync(appCtx, nativeOrProcessReport)
                current = nativeOrProcessReport
            }
        }

        _latestCrash.value = current
        return current
    }

    fun loadSavedReport(context: Context): CrashDiagnosticReport? {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val ts = prefs.getLong(KEY_CRASH_TIMESTAMP, 0L)
        val lastCleared = prefs.getLong(KEY_LAST_CLEARED_TIMESTAMP, 0L)
        if (ts <= 0L || ts <= lastCleared) {
            return null
        }
        val type = prefs.getString(KEY_CRASH_TYPE, null) ?: return null
        val summary = prefs.getString(KEY_CRASH_SUMMARY, null) ?: return null
        val fullReport = prefs.getString(KEY_CRASH_FULL_REPORT, null) ?: summary
        return CrashDiagnosticReport(
            crashType = type,
            summary = summary,
            fullReport = fullReport,
            timestampMs = ts
        )
    }

    fun saveReportSync(context: Context, report: CrashDiagnosticReport) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putString(KEY_CRASH_TYPE, report.crashType)
            .putString(KEY_CRASH_SUMMARY, report.summary)
            .putString(KEY_CRASH_FULL_REPORT, report.fullReport)
            .putLong(KEY_CRASH_TIMESTAMP, report.timestampMs)
            .commit()
        _latestCrash.value = report
    }

    fun clear(context: Context, clearedAtMs: Long = System.currentTimeMillis()) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val existingTs = prefs.getLong(KEY_CRASH_TIMESTAMP, 0L)
        val effectiveClearedTs = maxOf(clearedAtMs, existingTs)
        prefs.edit()
            .remove(KEY_CRASH_TYPE)
            .remove(KEY_CRASH_SUMMARY)
            .remove(KEY_CRASH_FULL_REPORT)
            .remove(KEY_CRASH_TIMESTAMP)
            .putLong(KEY_LAST_CLEARED_TIMESTAMP, effectiveClearedTs)
            .commit()
        _latestCrash.value = null
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun inspectHistoricalProcessExitReasons(
        context: Context,
        currentSaved: CrashDiagnosticReport?
    ): CrashDiagnosticReport? {
        return try {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val lastClearedTs = prefs.getLong(KEY_LAST_CLEARED_TIMESTAMP, 0L)

            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return null
            val reasons = am.getHistoricalProcessExitReasons(context.packageName, 0, 5)
            val candidate = reasons.firstOrNull { info ->
                shouldAcceptProcessExitReason(
                    exitReason = info.reason,
                    exitTimestampMs = info.timestamp,
                    lastClearedTs = lastClearedTs,
                    currentSaved = currentSaved
                )
            } ?: return null

            val isNative = candidate.reason == ApplicationExitInfo.REASON_CRASH_NATIVE
            val crashType = if (isNative) NATIVE_CRASH_TYPE else PROCESS_CRASH_TYPE
            val reasonLabel = if (isNative) "REASON_CRASH_NATIVE" else "REASON_CRASH"
            val description = candidate.description?.trim().orEmpty().take(300)
            val statusCode = candidate.status
            val traceExcerpt = readBoundedTraceSafe(candidate)

            val summary = buildString {
                append(if (isNative) "Nativo ($reasonLabel, status=$statusCode)" else "Processo ($reasonLabel, status=$statusCode)")
                if (description.isNotBlank()) {
                    append(" — ")
                    append(description.take(140))
                }
            }

            val fullReport = buildString {
                appendLine("=== DexRecorder Process Exit Diagnostic ===")
                appendLine("Data/Hora: ${formatTimestamp(candidate.timestamp)}")
                appendLine("Tipo: $crashType")
                appendLine("Dispositivo: ${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE} / API ${Build.VERSION.SDK_INT})")
                appendLine("Processo: ${candidate.processName} (pid=${candidate.pid})")
                appendLine("Motivo: $reasonLabel (code=${candidate.reason}, status=$statusCode)")
                if (description.isNotBlank()) {
                    appendLine("Descrição: $description")
                }
                if (traceExcerpt.isNotBlank()) {
                    appendLine("--- Trecho do Trace (máx. $MAX_NATIVE_TRACE_LINES linhas / ~4 KB) ---")
                    append(traceExcerpt)
                }
            }.trim()

            CrashDiagnosticReport(
                crashType = crashType,
                summary = summary,
                fullReport = fullReport,
                timestampMs = candidate.timestamp
            )
        } catch (t: Throwable) {
            Log.w(TAG, "Não foi possível consultar getHistoricalProcessExitReasons", t)
            null
        }
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun readBoundedTraceSafe(exitInfo: ApplicationExitInfo): String {
        return try {
            exitInfo.traceInputStream?.use { stream ->
                readBoundedTrace(stream)
            }.orEmpty()
        } catch (t: Throwable) {
            Log.w(TAG, "Falha ao ler traceInputStream do ApplicationExitInfo", t)
            ""
        }
    }

    /**
     * Lê de forma segura no máximo ~4 KB ou ~40 linhas do stream de trace para nunca atrasar
     * a abertura do app nem inflar o SharedPreferences.
     */
    internal fun readBoundedTrace(
        inputStream: InputStream,
        maxBytes: Int = MAX_NATIVE_TRACE_BYTES,
        maxLines: Int = MAX_NATIVE_TRACE_LINES
    ): String {
        return try {
            val buffer = ByteArray(maxBytes)
            var totalRead = 0
            while (totalRead < maxBytes) {
                val read = inputStream.read(buffer, totalRead, maxBytes - totalRead)
                if (read <= 0) break
                totalRead += read
            }
            if (totalRead <= 0) return ""
            val reader = BufferedReader(InputStreamReader(buffer.inputStream(0, totalRead), Charsets.UTF_8))
            val out = StringBuilder()
            var lineCount = 0
            while (lineCount < maxLines) {
                val line = reader.readLine() ?: break
                if (lineCount > 0) out.append('\n')
                out.append(line)
                lineCount++
            }
            out.toString().trim()
        } catch (t: Throwable) {
            ""
        }
    }

    private fun unwrapRootCause(throwable: Throwable): Throwable {
        var current: Throwable = throwable
        var depth = 0
        while (current.cause != null && current.cause !== current && depth < 8) {
            current = current.cause!!
            depth++
        }
        return current
    }

    private fun buildStackTraceExcerpt(throwable: Throwable, maxLines: Int): String {
        val sb = StringBuilder()
        var lines = 0
        var current: Throwable? = throwable
        var depth = 0
        while (current != null && lines < maxLines && depth < 4) {
            if (depth > 0) {
                sb.append("Caused by: ")
            }
            sb.append(current.javaClass.name)
            if (!current.message.isNullOrBlank()) {
                sb.append(": ").append(current.message?.take(200))
            }
            sb.append('\n')
            lines++

            for (element in current.stackTrace) {
                if (lines >= maxLines) break
                sb.append("  at ").append(element.toString()).append('\n')
                lines++
            }
            current = if (current.cause !== current) current.cause else null
            depth++
        }
        return sb.toString().trimEnd()
    }

    fun formatTimestamp(timestampMs: Long): String {
        return runCatching {
            SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.getDefault()).format(Date(timestampMs))
        }.getOrDefault(timestampMs.toString())
    }
}
