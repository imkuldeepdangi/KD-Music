package echo.music.iad1tya.utils

import android.content.Context
import android.os.Build
import echo.music.iad1tya.BuildConfig
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * On-device crash / error log store for KD Music.
 *
 * Logs live in filesDir/crash_logs (not cache, so they survive until the user
 * shares or clears them from Settings > Troubleshoot). Only the newest
 * [MAX_FILES] logs are kept. Every log is sanitized before it is written, so
 * tokens, cookies and passwords never reach disk or a share sheet.
 */
object CrashLogStore {

  private const val DIR_NAME = "crash_logs"
  private const val MAX_FILES = 5
  private const val MAX_CHARS = 64_000

  // Non-fatal reports can fire in bursts (e.g. a failing network call retried
  // in a loop). Dedupe the same error for a minute and write at most one
  // non-fatal log every few seconds so the store is never flooded.
  private const val NON_FATAL_DEDUPE_MS = 60_000L
  private const val NON_FATAL_MIN_INTERVAL_MS = 5_000L

  private val lock = Any()
  @Volatile private var lastNonFatalKey: String? = null
  @Volatile private var lastNonFatalAtMs: Long = 0L
  @Volatile private var writing: Boolean = false

  private val sensitiveKeys =
    "token|access_token|refresh_token|id_token|poToken|visitorData|SAPISID|APISID|HSID|SSID|" +
      "password|passwd|secret|api[_-]?key|sp_dc|session[_-]?id|auth"

  private val keyValueRegex =
    Regex(
      "\\b($sensitiveKeys)\\b(\\s*[:=]\\s*)(\"[^\"]*\"|'[^']*'|[^\\s,;\\)\\]]+)",
      RegexOption.IGNORE_CASE,
    )
  private val authorizationRegex =
    Regex("(authorization\\s*[:=]\\s*)(bearer\\s+)?\\S+", RegexOption.IGNORE_CASE)
  private val bearerRegex =
    Regex("\\bbearer\\s+[A-Za-z0-9._~+/=-]+", RegexOption.IGNORE_CASE)
  private val cookieRegex =
    Regex(
      "^(\\s*(?:set-)?cookie\\s*[:=]).*" + '$',
      setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE),
    )
  private val urlParamRegex =
    Regex("([?&](?:$sensitiveKeys|key|sig|signature)=)[^&\\s]+", RegexOption.IGNORE_CASE)

  /** Remove anything that looks like a credential from [text]. */
  fun sanitize(text: String): String {
    var result = text
    result = authorizationRegex.replace(result) { "${it.groupValues[1]}[redacted]" }
    result = bearerRegex.replace(result, "Bearer [redacted]")
    result = cookieRegex.replace(result) { "${it.groupValues[1]} [redacted]" }
    result = keyValueRegex.replace(result) { "${it.groupValues[1]}${it.groupValues[2]}[redacted]" }
    result = urlParamRegex.replace(result) { "${it.groupValues[1]}[redacted]" }
    return result
  }

  private fun logDir(context: Context): File =
    File(context.applicationContext.filesDir, DIR_NAME).apply { mkdirs() }

  private fun timestamp(): String =
    SimpleDateFormat("yyyyMMdd-HHmmss-SSS", Locale.US).format(Date())

  private fun writeLog(context: Context, prefix: String, body: String): File? {
    if (writing) return null
    synchronized(lock) {
      if (writing) return null
      writing = true
      try {
        val dir = logDir(context)
        val file = File(dir, "$prefix-${timestamp()}.txt")
        file.writeText(sanitize(body).take(MAX_CHARS))
        prune(dir)
        return file
      } catch (e: Exception) {
        return null
      } finally {
        writing = false
      }
    }
  }

  private fun prune(dir: File) {
    try {
      val files =
        dir
          .listFiles { f -> f.isFile && f.name.startsWith("kd-music-") && f.name.endsWith(".txt") }
          ?.sortedByDescending { it.lastModified() }
          ?: return
      files.drop(MAX_FILES).forEach { runCatching { it.delete() } }
    } catch (e: Exception) {
      // Pruning is best-effort; never let it break crash handling.
    }
  }

  /** Save a fatal crash report. Called by CrashHandler before CrashActivity opens. */
  fun saveCrash(context: Context, crashLog: String): File? =
    writeLog(context, "kd-music-crash", crashLog)

  /**
   * Save a non-fatal error reported through reportException(). Throttled and
   * deduped; failures here are swallowed so reporting can never recurse or
   * crash the app.
   */
  fun appendNonFatal(context: Context, throwable: Throwable) {
    try {
      val now = System.currentTimeMillis()
      val key = "${throwable.javaClass.name}:${throwable.message}"
      if (key == lastNonFatalKey && now - lastNonFatalAtMs < NON_FATAL_DEDUPE_MS) return
      if (now - lastNonFatalAtMs < NON_FATAL_MIN_INTERVAL_MS) return
      lastNonFatalKey = key
      lastNonFatalAtMs = now

      val stackTrace =
        StringWriter().apply { throwable.printStackTrace(PrintWriter(this)) }.toString()
      val body = buildString {
        appendLine("KD Music Error Report (non-fatal)")
        appendLine("=".repeat(50))
        appendLine()
        appendLine("Time: ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(now))}")
        appendLine("Manufacturer: ${Build.MANUFACTURER}")
        appendLine("Device: ${Build.MODEL}")
        appendLine("Android version: ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
        appendLine("App version: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
        appendLine()
        appendLine("=".repeat(50))
        appendLine("Stacktrace:")
        appendLine("=".repeat(50))
        appendLine()
        append(stackTrace)
      }
      writeLog(context, "kd-music-error", body)
    } catch (e: Exception) {
      // Never let error reporting cause an error.
    }
  }

  /** All saved logs, newest first. */
  fun listLogs(context: Context): List<File> =
    try {
      logDir(context)
        .listFiles { f -> f.isFile && f.name.startsWith("kd-music-") && f.name.endsWith(".txt") }
        ?.sortedByDescending { it.lastModified() }
        ?: emptyList()
    } catch (e: Exception) {
      emptyList()
    }

  fun latestLog(context: Context): File? = listLogs(context).firstOrNull()

  /** Delete all saved logs. Returns how many were removed. */
  fun clearLogs(context: Context): Int {
    var removed = 0
    listLogs(context).forEach { if (runCatching { it.delete() }.getOrDefault(false)) removed++ }
    return removed
  }
}
