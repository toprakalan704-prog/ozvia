package dev.ozvia.app.data

import android.content.Context
import android.os.Build
import android.os.Looper
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Local crash recorder. Nothing is uploaded: the report is written to the app's private storage and
 * shown on the next launch, where the user can read it, share it themselves, or dismiss it.
 *
 * A crash on a background thread is recorded and the thread ends without killing the app. A crash
 * on the main thread is recorded and then handed to Android as usual.
 */
object CrashLog {
    private const val FILE = "last-crash.txt"
    @Volatile private var installed = false
    private lateinit var dir: File

    fun install(context: Context) {
        if (installed) return
        installed = true
        dir = context.applicationContext.filesDir
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching { write(thread, error) }
            val isMain = thread === Looper.getMainLooper().thread
            if (isMain) previous?.uncaughtException(thread, error)
            else runCatching { Shield.log(2, "Background error in ${thread.name}: ${error.javaClass.simpleName}") }
        }
    }

    private fun write(thread: Thread, error: Throwable) {
        val sw = StringWriter()
        error.printStackTrace(PrintWriter(sw))
        val header = buildString {
            appendLine("Ozvia ${appVersion()} crash report")
            appendLine("Time: ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())}")
            appendLine("Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            appendLine("Thread: ${thread.name}")
            appendLine()
        }
        File(dir, FILE).writeText(header + sw.toString().take(12_000))
    }

    private fun appVersion(): String = runCatching {
        val ctx = Shield.appContext ?: return "?"
        ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "?"
    }.getOrDefault("?")

    fun read(context: Context): String? = runCatching {
        File(context.filesDir, FILE).takeIf { it.exists() }?.readText()
    }.getOrNull()

    fun clear(context: Context) { runCatching { File(context.filesDir, FILE).delete() } }
}
