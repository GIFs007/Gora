package com.gora.vpn.ui.util

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object FormatUtils {

    fun formatDuration(totalSeconds: Long): String {
        val hours = totalSeconds / 3600
        val minutes = (totalSeconds % 3600) / 60
        val seconds = totalSeconds % 60
        return String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, seconds)
    }

    fun formatCountdown(totalSeconds: Long): String {
        val hours = totalSeconds / 3600
        val minutes = (totalSeconds % 3600) / 60
        val seconds = totalSeconds % 60
        return if (hours > 0) {
            String.format(Locale.US, "%dh %02dm", hours, minutes)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
    }

    fun formatBytes(bytes: Long): String {
        val b = bytes.coerceAtLeast(0L)
        return when {
            b < 1024L -> "$b B"
            b < 1024L * 1024L -> String.format(Locale.US, "%.1f KB", b / 1024.0)
            b < 1024L * 1024L * 1024L -> String.format(Locale.US, "%.2f MB", b / (1024.0 * 1024.0))
            else -> String.format(Locale.US, "%.2f GB", b / (1024.0 * 1024.0 * 1024.0))
        }
    }

    fun formatRate(bytesPerSec: Long): String = "${formatBytes(bytesPerSec)}/s"

    fun formatTimeAgo(timestampMs: Long): String {
        if (timestampMs <= 0L) return ""
        val format = SimpleDateFormat("HH:mm", Locale.getDefault())
        return format.format(Date(timestampMs))
    }

    fun countryCodeToFlag(countryCode: String): String {
        val code = countryCode.trim().uppercase(Locale.US)
        if (code.length != 2) return "🌐"
        val first = Character.codePointAt(code, 0) - 0x41 + 0x1F1E6
        val second = Character.codePointAt(code, 1) - 0x41 + 0x1F1E6
        return String(Character.toChars(first)) + String(Character.toChars(second))
    }

    fun countryName(countryCode: String): String {
        val code = countryCode.trim().uppercase(Locale.US)
        if (code.length != 2) return code
        return runCatching {
            Locale("", code).displayCountry.ifBlank { code }
        }.getOrDefault(code)
    }

    fun maskDeviceId(deviceId: String): String {
        if (deviceId.length <= 10) return deviceId
        return "${deviceId.take(6)}…${deviceId.takeLast(4)}"
    }
}
