package io.github.audiz.api

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

internal actual val stationControlSupported = false

internal actual fun Station.connect(token: String): Flow<SpeakerState> = emptyFlow()
