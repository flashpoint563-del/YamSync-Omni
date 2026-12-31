package io.github.audiz.ui

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import io.github.audiz.util.AppLogger
import io.github.audiz.SearchViewModel
import io.github.audiz.player.hostDesktopPlayer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred

private class DesktopApproval(val code: String, val answer: CompletableDeferred<Boolean>)

@Composable
internal fun DesktopControlEffects(vm: SearchViewModel, devicesVisible: Boolean) {
    var approval by remember(vm) { mutableStateOf<DesktopApproval?>(null) }
    LaunchedEffect(vm) {
        try {
            hostDesktopPlayer(vm::desktopPlaybackState, vm::executeDesktopRequest) { code ->
                val request = DesktopApproval(code, CompletableDeferred())
                approval = request
                try {
                    request.answer.await()
                } finally {
                    if (approval === request) approval = null
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLogger.e("DesktopPlayback", "Could not start LAN playback service: ${e.message}")
        }
    }
    LaunchedEffect(vm, devicesVisible, vm.devices.generation) {
        if (devicesVisible) vm.discoverDesktops()
        else vm.desktops.endpoints = emptyList()
    }
    LaunchedEffect(vm) { vm.monitorDesktops() }
    approval?.let { request ->
        AlertDialog(
            onDismissRequest = { request.answer.complete(false) },
            title = { Text("Управление воспроизведением") },
            text = { Text("Сравните код с кодом на телефоне. Разрешите подключение, если они совпадают.\n\n${request.code}") },
            confirmButton = {
                TextButton(onClick = { request.answer.complete(true) }) { Text("Разрешить") }
            },
            dismissButton = {
                TextButton(onClick = { request.answer.complete(false) }) { Text("Отклонить") }
            }
        )
    }
}
