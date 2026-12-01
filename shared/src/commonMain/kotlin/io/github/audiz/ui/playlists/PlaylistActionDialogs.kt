package io.github.audiz.ui.playlists

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.audiz.SearchViewModel
import io.github.audiz.getPlatformPresetDirectories
import io.github.audiz.isPlatformPickerSupported
import io.github.audiz.launchAudioOrPlaylistFilePicker
import io.github.audiz.launchDirectoryPicker
import io.github.audiz.models.LocalPlaylist
import io.github.audiz.models.PlaylistInfo
import io.github.audiz.ui.AppAlertDialog
import io.github.audiz.ui.GlassChip
import io.github.audiz.ui.GlassDangerButton
import io.github.audiz.ui.GlassPrimaryButton
import io.github.audiz.ui.GlassSecondaryButton
import io.github.audiz.ui.GlassTextField

/**
 * 📁 Диалог добавления локального источника музыки (папка, аудиофайл или M3U).
 */
@Composable
internal fun AddSourceDialog(
    viewModel: SearchViewModel,
    onDismiss: () -> Unit
) {
    var sourcePathInput by remember { mutableStateOf("") }
    var sourceCustomName by remember { mutableStateOf("") }
    var sourceError by remember { mutableStateOf<String?>(null) }
    val clipboardManager = LocalClipboardManager.current

    AppAlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Filled.CreateNewFolder,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        title = {
            Text("Источник музыки", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Укажите папку с музыкой, отдельный файл (.mp3, .flac, .m4a) или плейлист (.m3u / .m3u8):",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                val presets = remember { getPlatformPresetDirectories() }
                if (presets.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        presets.forEach { (label, path) ->
                            GlassChip(
                                label = label,
                                selected = sourcePathInput == path,
                                onClick = {
                                    sourcePathInput = path
                                    val folderName = path.trimEnd('/', '\\').substringAfterLast('/').substringAfterLast('\\')
                                    sourceCustomName = if (folderName.isNotBlank()) folderName else label.substringAfter(' ').trim()
                                    sourceError = null
                                }
                            )
                        }
                    }
                }

                if (isPlatformPickerSupported) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        GlassSecondaryButton(
                            onClick = {
                                launchDirectoryPicker { picked ->
                                    if (!picked.isNullOrBlank()) {
                                        sourcePathInput = picked
                                        val folderName = picked.trimEnd('/', '\\').substringAfterLast('/').substringAfterLast('\\')
                                        sourceCustomName = folderName
                                        sourceError = null
                                    }
                                }
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Выбрать папку", maxLines = 1, style = MaterialTheme.typography.labelMedium)
                        }

                        GlassSecondaryButton(
                            onClick = {
                                launchAudioOrPlaylistFilePicker { picked ->
                                    if (!picked.isNullOrBlank()) {
                                        sourcePathInput = picked
                                        val fileName = picked.substringAfterLast('/').substringAfterLast('\\').substringBeforeLast('.')
                                        sourceCustomName = fileName
                                        sourceError = null
                                    }
                                }
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Filled.Audiotrack, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Выбрать файл", maxLines = 1, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }

                GlassTextField(
                    value = sourcePathInput,
                    onValueChange = {
                        sourcePathInput = it
                        sourceError = null
                    },
                    label = "Путь к папке или файлу",
                    placeholder = "/home/user/Music или C:\\Music\\song.mp3",
                    singleLine = true,
                    trailingIcon = {
                        IconButton(
                            onClick = {
                                val clipText = clipboardManager.getText()?.text
                                if (!clipText.isNullOrBlank()) {
                                    sourcePathInput = clipText.trim()
                                    sourceError = null
                                }
                            },
                            modifier = Modifier.size(28.dp).pointerHoverIcon(PointerIcon.Hand)
                        ) {
                            Icon(Icons.Filled.ContentPaste, contentDescription = "Вставить из буфера", modifier = Modifier.size(18.dp))
                        }
                    }
                )

                GlassTextField(
                    value = sourceCustomName,
                    onValueChange = { sourceCustomName = it },
                    label = "Название источника (необязательно)",
                    placeholder = "Моя папка, Любимый альбом...",
                    singleLine = true
                )

                val error = sourceError ?: viewModel.localMediaStatusMessage
                if (!error.isNullOrBlank() && (error.startsWith("❌") || error.startsWith("⚠️"))) {
                    Text(
                        text = error,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            GlassPrimaryButton(
                onClick = {
                    val path = sourcePathInput.trim()
                    if (path.isNotBlank()) {
                        val added = viewModel.addCustomSource(
                            path = path,
                            customName = sourceCustomName.trim().ifBlank { null }
                        )
                        if (added != null) {
                            onDismiss()
                        } else {
                            sourceError = viewModel.localMediaStatusMessage ?: "Не удалось добавить источник"
                        }
                    }
                },
                enabled = sourcePathInput.isNotBlank()
            ) {
                Text("Добавить")
            }
        },
        dismissButton = {
            GlassSecondaryButton(onClick = onDismiss) {
                Text("Отмена")
            }
        }
    )
}

/**
 * ➕ Диалог создания нового локального плейлиста.
 */
@Composable
internal fun CreatePlaylistDialog(
    onDismiss: () -> Unit,
    onCreate: (title: String, desc: String) -> Unit
) {
    var title by remember { mutableStateOf("") }
    var desc by remember { mutableStateOf("") }

    AppAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Новый локальный плейлист") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                GlassTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = "Название",
                    placeholder = "Например: В дорогу, Любимый рок...",
                    singleLine = true
                )
                GlassTextField(
                    value = desc,
                    onValueChange = { desc = it },
                    label = "Описание (необязательно)",
                    placeholder = "Заметка о коллекции",
                    singleLine = false,
                    maxLines = 3
                )
            }
        },
        confirmButton = {
            GlassPrimaryButton(
                onClick = {
                    if (title.isNotBlank()) {
                        onCreate(title.trim(), desc.trim())
                    }
                },
                enabled = title.isNotBlank()
            ) {
                Text("Создать")
            }
        },
        dismissButton = {
            GlassSecondaryButton(onClick = onDismiss) {
                Text("Отмена")
            }
        }
    )
}

/**
 * ✏️ Диалог переименования локального плейлиста.
 */
@Composable
internal fun RenameLocalPlaylistDialog(
    playlist: LocalPlaylist,
    onDismiss: () -> Unit,
    onConfirm: (newTitle: String) -> Unit
) {
    var title by remember { mutableStateOf(playlist.title) }

    AppAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Переименовать плейлист") },
        text = {
            GlassTextField(
                value = title,
                onValueChange = { title = it },
                label = "Новое название",
                singleLine = true
            )
        },
        confirmButton = {
            GlassPrimaryButton(
                onClick = {
                    if (title.isNotBlank()) {
                        onConfirm(title.trim())
                    }
                },
                enabled = title.isNotBlank()
            ) {
                Text("Сохранить")
            }
        },
        dismissButton = {
            GlassSecondaryButton(onClick = onDismiss) {
                Text("Отмена")
            }
        }
    )
}

/**
 * 🗑️ Диалог подтверждения удаления локального плейлиста.
 */
@Composable
internal fun DeletePlaylistConfirmDialog(
    playlist: LocalPlaylist,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    AppAlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Filled.DeleteForever,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(26.dp)
            )
        },
        title = {
            Text(
                text = "Удалить плейлист?",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Вы действительно хотите удалить плейлист «${playlist.title}»?",
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(
                    text = "Скачанные треки этого плейлиста также будут удалены с устройства. Файлы из вашей личной медиатеки устройства затронуты не будут.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            GlassDangerButton(
                solid = true,
                onClick = onConfirm
            ) {
                Text("Удалить")
            }
        },
        dismissButton = {
            GlassSecondaryButton(onClick = onDismiss) {
                Text("Отмена")
            }
        }
    )
}

/**
 * ☁️ Диалог переименования плейлиста Яндекс Музыки.
 */
@Composable
internal fun RenameYandexPlaylistDialog(
    playlist: PlaylistInfo,
    onDismiss: () -> Unit,
    onConfirm: (newTitle: String) -> Unit
) {
    var title by remember { mutableStateOf(playlist.title) }
    var isRenaming by remember { mutableStateOf(false) }

    AppAlertDialog(
        onDismissRequest = {
            if (!isRenaming) onDismiss()
        },
        title = { Text("Переименовать плейлист Яндекс") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = "Новое название",
                    singleLine = true,
                    enabled = !isRenaming
                )
                if (isRenaming) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(top = 4.dp)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        Text(
                            text = "Сохранение в Яндекс Музыке...",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        },
        confirmButton = {
            GlassPrimaryButton(
                onClick = {
                    if (title.isNotBlank()) {
                        isRenaming = true
                        onConfirm(title.trim())
                    }
                },
                enabled = title.isNotBlank() && !isRenaming
            ) {
                Text("Сохранить")
            }
        },
        dismissButton = {
            GlassSecondaryButton(
                onClick = onDismiss,
                enabled = !isRenaming
            ) {
                Text("Отмена")
            }
        }
    )
}
