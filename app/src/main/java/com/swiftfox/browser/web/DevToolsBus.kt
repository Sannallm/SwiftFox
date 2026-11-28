package com.swiftfox.browser.web

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object DevToolsBus {
    private val consoleLines = ArrayDeque<String>()
    private val networkLines = ArrayDeque<String>()
    private val time = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
    const val MAX = 400

    @Synchronized
    fun addConsole(level: String, message: String) {
        if (consoleLines.size >= MAX) consoleLines.removeFirst()
        consoleLines.addLast("${time.format(Date())}  [$level]  $message")
    }

    @Synchronized
    fun addNetwork(message: String) {
        if (networkLines.size >= MAX) networkLines.removeFirst()
        networkLines.addLast("${time.format(Date())}  $message")
    }

    @Synchronized
    fun consoleText(): String = consoleLines.joinToString("\n")

    @Synchronized
    fun networkText(): String = networkLines.joinToString("\n")

    @Synchronized
    fun clearConsole() = consoleLines.clear()

    @Synchronized
    fun clearNetwork() = networkLines.clear()
}
