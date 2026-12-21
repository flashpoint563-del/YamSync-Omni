package io.github.audiz

internal actual fun localClockTime(epochMillis: Long): String =
    java.text.SimpleDateFormat("HH:mm", java.util.Locale.ROOT).format(java.util.Date(epochMillis))
