package io.github.audiz.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Description
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.audiz.getLogFilePath
import io.github.audiz.ui.dejavu.DejaVuColors
import io.github.audiz.ui.dejavu.DejaVuShapes
import io.github.audiz.ui.dejavu.winampInsetLcd
import io.github.audiz.util.AppLogger

@Composable
fun LogsDialog(
    onDismiss: () -> Unit
) {
    val logs by AppLogger.logsFlow.collectAsState()
    val clipboardManager = LocalClipboardManager.current
    var copiedText by remember { mutableStateOf<String?>(null) }
    val listState = rememberLazyListState()

    LaunchedEffect(logs.size) {
        if (logs.isNotEmpty()) {
            listState.animateScrollToItem(logs.size - 1)
        }
    }

    val isDarkTheme = isAppThemeDark()

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        val bodyContent: @Composable () -> Unit = {
            val isDejaVu = LocalAppDesignStyle.current == AppDesignStyle.DEJA_VU
            val headerBackdrop = remember { HeaderBackdropState() }
            CompositionLocalProvider(LocalHeaderBackdrop provides headerBackdrop) {
                FloatingBarsLayout(
                    modifier = Modifier.fillMaxSize(),
                    topBar = {
                        GlassFloatingDialogHeader(
                            title = "Журнал логов",
                            subtitle = "Файл: ${getLogFilePath()}",
                            icon = Icons.Filled.Description,
                            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 10.dp),
                            onDismiss = onDismiss
                        ) {
                            Spacer(modifier = Modifier.height(10.dp))
                            if (isDejaVu) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    GlassPrimaryButton(
                                        onClick = {
                                            val text = AppLogger.getLogsText()
                                            clipboardManager.setText(AnnotatedString(text))
                                            copiedText = "Скопировано!"
                                        },
                                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                                    ) {
                                        Icon(
                                            imageVector = if (copiedText != null) Icons.Filled.Check else Icons.Filled.ContentCopy,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(copiedText ?: "Скопировать всё", fontSize = 12.sp)
                                    }

                                    GlassDangerButton(
                                        onClick = { AppLogger.clear() },
                                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.DeleteOutline,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Очистить", fontSize = 12.sp)
                                    }
                                }
                            } else {
                                ButtonGroupRow(modifier = Modifier.fillMaxWidth()) {
                                    val copyInteraction = remember { MutableInteractionSource() }
                                    val clearInteraction = remember { MutableInteractionSource() }
                                    GlassPrimaryButton(
                                        onClick = {
                                            val text = AppLogger.getLogsText()
                                            clipboardManager.setText(AnnotatedString(text))
                                            copiedText = "Скопировано!"
                                        },
                                        shape = ConnectedShapes.Pill.inRow(0, 2),
                                        interactionSource = copyInteraction,
                                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                                        modifier = Modifier.buttonGroupItem(copyInteraction)
                                    ) {
                                        Icon(
                                            imageVector = if (copiedText != null) Icons.Filled.Check else Icons.Filled.ContentCopy,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(copiedText ?: "Скопировать всё", fontSize = 12.sp, maxLines = 1)
                                    }

                                    GlassDangerButton(
                                        onClick = { AppLogger.clear() },
                                        shape = ConnectedShapes.Pill.inRow(1, 2),
                                        interactionSource = clearInteraction,
                                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                                        modifier = Modifier.buttonGroupItem(clearInteraction)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.DeleteOutline,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Очистить", fontSize = 12.sp, maxLines = 1)
                                    }
                                }
                            }
                        }
                    }
                ) { topHeight, _ ->
                    val logShape = if (isDejaVu) DejaVuShapes.LcdShape else RoundedCornerShape(16.dp)
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(start = 16.dp, end = 16.dp, top = topHeight + 4.dp, bottom = 16.dp)
                            .then(
                                if (isDejaVu) {
                                    Modifier.winampInsetLcd(bevelWidth = 1.5.dp, showDotGrid = false)
                                } else {
                                    Modifier
                                        .background(
                                            color = Color.Black.copy(alpha = 0.28f),
                                            shape = logShape
                                        )
                                        .border(0.75.dp, Color.White.copy(alpha = 0.13f), logShape)
                                }
                            )
                            .padding(10.dp)
                    ) {
                        TrackHeaderBackdrop(listState)
                        if (logs.isEmpty()) {
                            Text(
                                text = "Логов пока нет",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (isDejaVu) DejaVuColors.LcdGreenMuted else Color.White.copy(alpha = 0.60f),
                                modifier = Modifier.align(Alignment.Center)
                            )
                        } else {
                            LazyColumn(
                                state = listState,
                                modifier = Modifier.fillMaxSize()
                            ) {
                                items(logs) { logLine ->
                                    val color = when {
                                        logLine.startsWith("[ERROR]") -> MaterialTheme.colorScheme.error
                                        logLine.startsWith("[WARN]") -> Color(0xFFFFA000)
                                        logLine.startsWith("[INFO]") -> if (isDejaVu) DejaVuColors.LcdGreenBright else MaterialTheme.colorScheme.primary
                                        else -> if (isDejaVu) DejaVuColors.LcdGreen else Color.White.copy(alpha = 0.90f)
                                    }
                                    Text(
                                        text = logLine,
                                        color = color,
                                        fontSize = 11.sp,
                                        fontFamily = FontFamily.Monospace,
                                        modifier = Modifier.padding(vertical = 2.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        AppDialogSurface(
            modifier = Modifier
                .contentColumn(LiquidGlassTokens.WideContentMaxWidth)
                .padding(horizontal = 8.dp, vertical = 12.dp)
                .fillMaxHeight(0.92f),
            isDarkTheme = isDarkTheme
        ) {
            bodyContent()
        }
    }
}
