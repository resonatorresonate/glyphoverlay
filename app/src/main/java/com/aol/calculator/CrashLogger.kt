package com.aol.calculator

import android.content.Context
import android.os.Build
import com.aol.calculator.config.ActiveDeviceConfig
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.system.exitProcess

object CrashLogger {
    private const val LOG_FILE_NAME = "glyphoverlay_crash.log"
    private const val MAX_LOG_BYTES = 256 * 1024
    private var installed = false

    @Synchronized
    fun install(context: Context) {
        if (installed) return
        installed = true
        val appContext = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()

        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            writeCrash(appContext, thread, throwable)
            previous?.uncaughtException(thread, throwable) ?: run {
                android.os.Process.killProcess(android.os.Process.myPid())
                exitProcess(10)
            }
        }

        event(appContext, "CrashLogger installed")

        event(appContext, "Device info:\n" + deviceBlock(appContext))
    }

    fun event(context: Context, message: String) {
        append(context.applicationContext, "EVENT", message)
    }

    fun warning(context: Context, message: String) {
        append(context.applicationContext, "WARN", message)
    }

    fun error(context: Context, message: String, throwable: Throwable? = null) {
        append(context.applicationContext, "ERROR", buildString {
            append(message)
            if (throwable != null) {
                append('\n')
                append(stackTraceToString(throwable))
            }
        })
    }

    fun read(context: Context): String {
        val file = logFile(context.applicationContext)
        return if (file.exists()) file.readText() else ""
    }

    fun clear(context: Context) {
        val file = logFile(context.applicationContext)
        if (file.exists()) file.delete()
        event(context, "Crash log cleared")
    }

    private fun writeCrash(context: Context, thread: Thread, throwable: Throwable) {
        append(context, "CRASH", buildString {
            appendLine("Uncaught exception on thread '${thread.name}'")
            appendLine(deviceBlock(context))
            append(stackTraceToString(throwable))
        })
    }

    @Synchronized
    private fun append(context: Context, level: String, message: String) {
        val file = logFile(context)
        val line = buildString {
            append(timestamp())
            append(" [")
            append(level)
            append("] ")
            appendLine(message)
        }

        file.parentFile?.mkdirs()
        file.appendText(line)
        trimIfNeeded(file)
    }

    private fun trimIfNeeded(file: File) {
        if (!file.exists() || file.length() <= MAX_LOG_BYTES.toLong()) return
        val text = file.readText()
        val keepFrom = (text.length - MAX_LOG_BYTES / 2).coerceAtLeast(0)
        file.writeText("${timestamp()} [INFO] Log trimmed to latest entries\n" + text.substring(keepFrom))
    }

    private fun deviceBlock(context: Context): String {
        val activeConfig = runCatching { ActiveDeviceConfig.nameOrNull(context) ?: "none (no profile file)" }
            .getOrElse { "unknown" }
        return """
Device: ${Build.MANUFACTURER} ${Build.MODEL}
Android: ${Build.VERSION.RELEASE} SDK ${Build.VERSION.SDK_INT}
App: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})
Package: ${context.packageName}
BuildType: ${BuildConfig.BUILD_TYPE}
ActiveDeviceConfig: $activeConfig
GlyphA11yFeature: ${BuildConfig.FEATURE_GLYPH_A11Y}
DevToolsFeature: ${BuildConfig.FEATURE_DEV_TOOLS}
""".trimIndent()
    }

    private fun stackTraceToString(throwable: Throwable): String {
        val writer = StringWriter()
        throwable.printStackTrace(PrintWriter(writer))
        return writer.toString()
    }

    private fun timestamp(): String = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(Date())

    private fun logFile(context: Context): File = File(context.filesDir, LOG_FILE_NAME)
}
