package io.github.audiz.ui.sync

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.audiz.isPlatformQrScannerSupported
import io.github.audiz.launchPlatformQrScanner
import io.github.audiz.sync.YamSyncConnectionState
import io.github.audiz.sync.YamSyncManager
import io.github.audiz.ui.GlassDangerButton
import io.github.audiz.ui.GlassDivider
import io.github.audiz.ui.GlassIconAction
import io.github.audiz.ui.GlassPrimaryButton
import io.github.audiz.ui.GlassSectionCard
import io.github.audiz.ui.GlassSectionHeader
import io.github.audiz.ui.GlassSegmentedControl
import io.github.audiz.ui.GlassTextAction
import io.github.audiz.ui.GlassTextField
import kotlinx.coroutines.delay

/**
 * 🔗 Вкладка «Связь»: раздача QR-кода, подключение по ссылке и сохранённые устройства
 */
@Composable
internal fun YamSyncPairingTab(
    syncManager: YamSyncManager,
    isCompact: Boolean
) {
    var subTab by remember { mutableIntStateOf(0) }
    val state = syncManager.connectionState

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (state is YamSyncConnectionState.Connected) {
            ConnectedBlock(state = state, onDisconnect = { syncManager.disconnect() })
            return@Column
        }

        GlassSegmentedControl(
            labels = listOf("Показать QR", "Подключиться"),
            selectedIndex = subTab,
            onSelect = { subTab = it }
        )

        Spacer(modifier = Modifier.height(16.dp))

        if (subTab == 0) {
            if (state is YamSyncConnectionState.Hosting) {
                HostingBlock(state = state, isCompact = isCompact, onStop = { syncManager.stopHosting() })
            } else {
                StartHostingBlock(onStart = { syncManager.startHosting() })
            }
        } else {
            JoinBlock(onConnect = { syncManager.connectToPeer(it) })
        }

        if (syncManager.knownDevices.isNotEmpty()) {
            Spacer(modifier = Modifier.height(18.dp))
            GlassSectionHeader(
                title = "Сохранённые устройства",
                trailing = {
                    Text(
                        text = "${syncManager.knownDevices.size}",
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White.copy(alpha = 0.62f)
                    )
                }
            )
            Spacer(modifier = Modifier.height(6.dp))
            GlassSectionCard(contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp)) {
                syncManager.knownDevices.forEachIndexed { index, dev ->
                    if (index > 0) GlassDivider()
                    KnownDeviceCard(
                        device = dev,
                        onConnect = { syncManager.connectToKnownDevice(dev) },
                        onRemove = { syncManager.removeKnownDevice(dev) }
                    )
                }
            }
        }
    }
}

@Composable
private fun HostingBlock(
    state: YamSyncConnectionState.Hosting,
    isCompact: Boolean,
    onStop: () -> Unit
) {
    val clipboardManager = LocalClipboardManager.current
    var isCopied by remember { mutableStateOf(false) }
    LaunchedEffect(isCopied) {
        if (isCopied) {
            delay(2000)
            isCopied = false
        }
    }

    QrCodeCanvas(matrix = state.qrMatrix, modifier = Modifier.size(if (isCompact) 200.dp else 230.dp))
    Spacer(modifier = Modifier.height(8.dp))
    Text(
        text = "Отсканируйте камерой другого устройства",
        style = MaterialTheme.typography.bodySmall,
        color = Color.White.copy(alpha = 0.65f),
        textAlign = TextAlign.Center
    )
    Spacer(modifier = Modifier.height(14.dp))

    GlassSectionCard(
        cornerRadius = 14.dp,
        contentPadding = PaddingValues(start = 12.dp, end = 8.dp, top = 8.dp, bottom = 8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${state.pairInfo.ip}:${state.pairInfo.port}",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${state.pairInfo.name} · токен ${state.pairInfo.token}",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.65f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            GlassIconAction(
                icon = if (isCopied) Icons.Default.Check else Icons.Default.ContentCopy,
                contentDescription = "Скопировать ссылку для подключения",
                size = 36.dp,
                tint = if (isCopied) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.90f),
                onClick = {
                    clipboardManager.setText(AnnotatedString(state.pairInfo.toUri()))
                    isCopied = true
                }
            )
        }
    }
    if (isCopied) {
        Text(
            text = "Ссылка скопирована",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(top = 6.dp)
        )
    }

    Spacer(modifier = Modifier.height(8.dp))
    GlassTextAction(
        onClick = onStop,
        contentColor = MaterialTheme.colorScheme.error
    ) {
        Text("Остановить раздачу")
    }
}

@Composable
private fun StartHostingBlock(onStart: () -> Unit) {
    GlassSectionCard(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 18.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            val accent = MaterialTheme.colorScheme.primary
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(CircleShape)
                    .background(accent.copy(alpha = 0.16f), CircleShape)
                    .border(0.75.dp, accent.copy(alpha = 0.35f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.QrCode2,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(28.dp)
                )
            }
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = "Связать с другим устройством",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Покажем QR-код, который нужно отсканировать на втором устройстве в той же сети Wi-Fi",
                style = MaterialTheme.typography.bodySmall,
                color = Color.White.copy(alpha = 0.65f),
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 8.dp)
            )
            Spacer(modifier = Modifier.height(16.dp))
            GlassPrimaryButton(
                onClick = onStart,
                modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp)
            ) {
                Text("Показать QR-код")
            }
        }
    }
}

@Composable
private fun JoinBlock(onConnect: (String) -> Unit) {
    val clipboardManager = LocalClipboardManager.current
    var inputUri by remember { mutableStateOf("") }

    GlassSectionCard(
        contentPadding = PaddingValues(14.dp)
    ) {
        if (isPlatformQrScannerSupported) {
            GlassPrimaryButton(
                onClick = {
                    launchPlatformQrScanner { scanned ->
                        inputUri = scanned.trim()
                        onConnect(inputUri)
                    }
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp)
            ) {
                Icon(Icons.Default.QrCodeScanner, contentDescription = null, modifier = Modifier.size(19.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Сканировать QR-код")
            }
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = "или вставьте ссылку",
                style = MaterialTheme.typography.bodySmall,
                color = Color.White.copy(alpha = 0.62f),
                modifier = Modifier.align(Alignment.CenterHorizontally)
            )
            Spacer(modifier = Modifier.height(8.dp))
        }

        GlassTextField(
            value = inputUri,
            onValueChange = { inputUri = it },
            placeholder = "yamsync://pair…",
            singleLine = true,
            trailingIcon = {
                GlassIconAction(
                    icon = Icons.Default.ContentPaste,
                    contentDescription = "Вставить из буфера",
                    size = 28.dp,
                    onClick = {
                        clipboardManager.getText()?.text?.takeIf { it.isNotBlank() }?.let { inputUri = it.trim() }
                    }
                )
            }
        )
        Spacer(modifier = Modifier.height(10.dp))
        GlassPrimaryButton(
            onClick = { onConnect(inputUri) },
            enabled = inputUri.isNotBlank(),
            modifier = Modifier.fillMaxWidth().heightIn(min = 42.dp)
        ) {
            Text("Подключиться")
        }
    }

    Spacer(modifier = Modifier.height(12.dp))
    Text(
        text = "На втором устройстве откройте «Устройства» → «Показать QR». Ссылку можно скопировать там же кнопкой рядом с адресом.",
        style = MaterialTheme.typography.bodySmall,
        color = Color.White.copy(alpha = 0.62f),
        textAlign = TextAlign.Center
    )
}

@Composable
private fun ConnectedBlock(
    state: YamSyncConnectionState.Connected,
    onDisconnect: () -> Unit
) {
    GlassSectionCard(
        cornerRadius = 16.dp,
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = state.peer.name,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = listOf(state.peer.platform, "${state.pairInfo.ip}:${state.pairInfo.port}")
                        .filter { it.isNotBlank() }.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.65f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            GlassDangerButton(
                onClick = onDisconnect,
                cornerRadius = 12.dp,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 7.dp),
                modifier = Modifier.heightIn(min = 34.dp)
            ) {
                Text("Отключиться", style = MaterialTheme.typography.labelMedium)
            }
        }
    }
    Spacer(modifier = Modifier.height(10.dp))
    Text(
        text = "Устройство останется в сохранённых, повторно связаться можно одной кнопкой",
        style = MaterialTheme.typography.bodySmall,
        color = Color.White.copy(alpha = 0.62f),
        textAlign = TextAlign.Center
    )
}
