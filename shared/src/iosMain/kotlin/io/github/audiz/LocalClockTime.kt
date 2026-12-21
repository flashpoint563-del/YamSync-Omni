package io.github.audiz

import platform.Foundation.NSDate
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSLocale
import platform.Foundation.dateWithTimeIntervalSince1970

internal actual fun localClockTime(epochMillis: Long): String =
    NSDateFormatter().apply {
        locale = NSLocale(localeIdentifier = "en_US_POSIX")
        dateFormat = "HH:mm"
    }.stringFromDate(NSDate.dateWithTimeIntervalSince1970(epochMillis / 1000.0))
