package io.github.audiz.player

import kotlinx.coroutines.flow.flowOf

internal actual fun discoverDesktopPlayers() = flowOf(emptyList<DesktopEndpoint>())

internal actual suspend fun openDesktopLink(endpoint: DesktopEndpoint, confirm: suspend (String) -> Boolean): DesktopLink =
    error("Desktop player control is available on Android")

internal actual suspend fun hostDesktopPlayer(
    state: () -> DesktopState,
    execute: suspend (DesktopRequest) -> Boolean,
    approve: suspend (String) -> Boolean
) = Unit
