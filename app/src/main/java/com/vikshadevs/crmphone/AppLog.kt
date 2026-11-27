package com.vikshadevs.crmphone

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Small in-memory log shown on the main screen, so a problem can be seen without a computer. */
object AppLog {
    private val lines = ArrayDeque<String>()

    @Synchronized
    fun add(s: String) {
        val t = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        lines.addFirst("$t  $s")
        while (lines.size > 60) lines.removeLast()
    }

    @Synchronized
    fun text(): String = lines.joinToString("\n")
}
