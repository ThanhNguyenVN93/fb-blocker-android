package com.thanhcode93.fbblocker

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * App-private rolling file logger stored in [Context.getFilesDir] so the user can
 * inspect Accessibility node dumps and match/gesture events on-device without ADB.
 */
object DebugLog {
    private const val FILE_NAME = "fbblocker_debug.log"
    private const val MAX_LINES = 300
    private val timeFormat = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

    @Synchronized
    fun log(ctx: Context, message: String) {
        if (!Prefs.isDebugLogEnabled(ctx)) return
        val file = File(ctx.filesDir, FILE_NAME)
        val ts = timeFormat.format(Date())
        val line = "[$ts] $message"
        try {
            val existing = if (file.exists()) file.readLines() else emptyList()
            val updated = (existing + line).takeLast(MAX_LINES)
            file.writeText(updated.joinToString("\n") + "\n")
        } catch (_: Exception) {
            // Ignore I/O failures in background logging.
        }
    }

    @Synchronized
    fun readAll(ctx: Context): String {
        val file = File(ctx.filesDir, FILE_NAME)
        if (!file.exists()) return "(Chưa có log)"
        return try {
            val text = file.readText().trim()
            if (text.isEmpty()) "(Chưa có log)" else text
        } catch (_: Exception) {
            "(Không đọc được log)"
        }
    }

    @Synchronized
    fun clear(ctx: Context) {
        val file = File(ctx.filesDir, FILE_NAME)
        if (file.exists()) {
            file.delete()
        }
    }
}
