package io.github.audiz.wave

import platform.Foundation.NSDate
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSLocale

internal actual fun localWaveHour(): Int = NSDateFormatter().apply {
    locale = NSLocale(localeIdentifier = "en_US_POSIX")
    dateFormat = "HH"
}.stringFromDate(NSDate()).toInt()
