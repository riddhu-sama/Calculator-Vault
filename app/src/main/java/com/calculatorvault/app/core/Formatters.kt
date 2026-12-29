package com.calculatorvault.app.core

import java.text.DecimalFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object Formatters {
    private val oneDecimal = DecimalFormat("0.#")
    private val twoDecimal = DecimalFormat("0.##")

    fun formatBytes(bytes: Long): String {
        if (bytes <= 0L) return "0 B"
        val kb = 1024.0
        val mb = kb * 1024.0
        val gb = mb * 1024.0
        return when {
            bytes < kb -> "$bytes B"
            bytes < mb -> "${oneDecimal.format(bytes / kb)} KB"
            bytes < gb -> "${twoDecimal.format(bytes / mb)} MB"
            else -> "${twoDecimal.format(bytes / gb)} GB"
        }
    }

    fun formatDate(epochMs: Long): String {
        val fmt = SimpleDateFormat("MMM d, yyyy", Locale.getDefault())
        return fmt.format(Date(epochMs))
    }

    fun formatDateTime(epochMs: Long): String {
        val fmt = SimpleDateFormat("MMM d, yyyy • HH:mm", Locale.getDefault())
        return fmt.format(Date(epochMs))
    }

    fun formatDuration(durationMs: Long): String {
        if (durationMs <= 0L) return "0:00"
        val totalSeconds = durationMs / 1000L
        val minutes = totalSeconds / 60L
        val seconds = totalSeconds % 60L
        val hours = minutes / 60L
        return if (hours > 0) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes % 60L, seconds)
        } else {
            String.format(Locale.US, "%d:%02d", minutes, seconds)
        }
    }

    fun sanitizeDisplayName(rawName: String, fallback: String = "Untitled"): String {
        val cleaned = rawName
            .replace('/', '_')
            .replace('\\', '_')
            .replace(Regex("[\\u0000-\\u001F]"), "")
            .trim()
        return if (cleaned.isEmpty()) fallback else cleaned.take(120)
    }
}
