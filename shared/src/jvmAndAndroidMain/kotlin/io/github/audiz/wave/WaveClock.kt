package io.github.audiz.wave

import java.util.Calendar

internal actual fun localWaveHour(): Int = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
