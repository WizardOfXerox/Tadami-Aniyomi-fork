package eu.kanade.tachiyomi.takami.report

import android.content.Context
import java.io.File
import java.util.UUID

/**
 * Local-only diagnostics ledger for Takami Forge & Fetcher (no remote upload).
 */
object TakamiReports {

    private const val DIR = "takami"
    private const val INSTALL_FILE = "install-id"

    @Volatile
    private var dir: File? = null

    @Volatile
    private var reporter: Reporter? = null

    fun start(context: Context) {
        if (reporter != null) return
        synchronized(this) {
            if (reporter != null) return
            val app = context.applicationContext
            val home = File(app.filesDir, DIR).apply { mkdirs() }
            dir = home
            val active = Reporter(
                dir = home,
                endpoint = "",
                appVersion = "",
            )
            reporter = active
            installParseSink(active) { installId() }
        }
    }

    fun noteFailure(
        host: String,
        step: String,
        error: String,
        health: String,
        code: Int?,
        durationMs: Long,
        specVersion: Int,
    ) {
        val active = reporter ?: return
        val cleanHost = Sanitizer.hostOf(host)
        if (cleanHost.isBlank()) return
        runCatching {
            active.note(
                ReportEvent(
                    host = cleanHost,
                    step = Sanitizer.field(step),
                    error = Sanitizer.field(error),
                    health = Sanitizer.field(health),
                    code = code,
                    durationMs = durationMs.coerceIn(0L, 600_000L),
                    appVersion = "",
                    specVersion = specVersion,
                    installId = installId(),
                    at = System.currentTimeMillis(),
                ),
            )
        }
    }

    fun noteHealth(host: String, health: String) {
        noteFailure(
            host = host,
            step = "health",
            error = "state",
            health = health,
            code = null,
            durationMs = 0L,
            specVersion = 0,
        )
    }

    fun noteSpecCheck(host: String, passed: Boolean, failed: Int) {
        noteFailure(
            host = host,
            step = "spec-check",
            error = if (passed) "ok" else "checks-failed",
            health = if (passed) "healthy" else "degraded",
            code = null,
            durationMs = failed.toLong(),
            specVersion = 0,
        )
    }

    fun status(): ReportStatus = reporter?.status() ?: ReportStatus(active = false, enabled = false)

    fun setEnabled(value: Boolean) {
        reporter?.setEnabled(value)
    }

    fun clearQueue() {
        reporter?.clearQueue()
    }

    private fun installId(): String {
        return runCatching { Sanitizer.installIdHash(readInstall()) }.getOrDefault("")
    }

    private fun readInstall(): String {
        val home = dir ?: return ""
        val file = File(home, INSTALL_FILE)
        if (file.exists()) {
            val stored = runCatching { file.readText().trim() }.getOrDefault("")
            if (stored.isNotBlank()) return stored
        }
        val fresh = UUID.randomUUID().toString()
        runCatching { file.writeText(fresh) }
        return fresh
    }
}
