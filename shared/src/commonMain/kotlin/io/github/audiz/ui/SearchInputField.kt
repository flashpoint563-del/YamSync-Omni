package io.github.audiz.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import io.github.audiz.getPlatform
import io.github.audiz.search.SearchSuggestion
import io.github.audiz.ui.dejavu.DejaVuColors
import io.github.audiz.ui.dejavu.DejaVuShapes
import io.github.audiz.ui.dejavu.DejaVuTypography
import io.github.audiz.ui.dejavu.WinampSilverButton
import io.github.audiz.ui.dejavu.winampInsetLcd
import io.github.audiz.ui.dejavu.winampOutsetBevel

@Composable
fun SearchInputField(
    query: String,
    onQueryChange: (String) -> Unit,
    onSearchClick: () -> Unit,
    isLoading: Boolean,
    onClear: (() -> Unit)? = null,
    onSettingsClick: (() -> Unit)? = null,
    designStyle: AppDesignStyle = AppDesignStyle.LIQUID_GLASS,
    dockedInPanel: Boolean = false,
    modifier: Modifier = Modifier,
    loadSuggestions: suspend (String) -> List<SearchSuggestion> = { emptyList() },
    onSuggestionClick: (SearchSuggestion) -> Unit = {},
    enableBackToDismiss: Boolean = true
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val clipboardManager = androidx.compose.ui.platform.LocalClipboardManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val parsedTrackId = remember(query) { io.github.audiz.DeepLinkHandler.extractTrackId(query) }
    val isLink = parsedTrackId != null
    val isMobile = remember { getPlatform().isMobile }
    var suggestions by remember(query, isFocused, isLink, isLoading) {
        mutableStateOf<List<SearchSuggestion>>(emptyList())
    }
    var suggestionsDismissed by remember(query, isFocused) { mutableStateOf(false) }
    var selectedSuggestion by remember(query, suggestions) { mutableStateOf(-1) }
    val suggestionsExpanded = isFocused && !isLink && !isLoading && !suggestionsDismissed && suggestions.isNotEmpty()

    BackHandler(enabled = enableBackToDismiss && (suggestionsExpanded || isFocused)) {
        if (suggestionsExpanded) {
            suggestionsDismissed = true
        } else {
            keyboardController?.hide()
            focusManager.clearFocus()
        }
    }

    LaunchedEffect(query, isFocused, isLink, isLoading, suggestionsDismissed) {
        suggestions = emptyList()
        if (isFocused && query.isNotBlank() && !isLink && !isLoading && !suggestionsDismissed) {
            suggestions = loadSuggestions(query)
        }
    }

    val selectSuggestion: (SearchSuggestion) -> Unit = { suggestion ->
        suggestionsDismissed = true
        keyboardController?.hide()
        focusManager.clearFocus()
        onSuggestionClick(suggestion)
    }

    val handleSearch = {
        suggestionsDismissed = true
        keyboardController?.hide()
        focusManager.clearFocus()
        if (query.isNotBlank() && !isLoading) {
            onSearchClick()
        }
    }

    var isCompactState by remember { mutableStateOf(false) }

    val isDejaVu = designStyle == AppDesignStyle.DEJA_VU || LocalAppDesignStyle.current == AppDesignStyle.DEJA_VU
    val isDarkTheme = isAppThemeDark()
    val fieldShape = RoundedCornerShape(16.dp)
    val glassPrimaryText = if (isDarkTheme) androidx.compose.ui.graphics.Color.White else androidx.compose.ui.graphics.Color(0xFF0F172A)
    val glassSecondaryText = if (isDarkTheme) androidx.compose.ui.graphics.Color.White.copy(alpha = 0.72f) else androidx.compose.ui.graphics.Color(0xFF334155)

    val inputPrimaryText = if (isDejaVu) DejaVuColors.LcdGreenBright else glassPrimaryText
    val inputSecondaryText = if (isDejaVu) DejaVuColors.LcdGreenMuted else glassSecondaryText
    val inputIconTint = if (isDejaVu) {
        if (isLink || isFocused) DejaVuColors.LcdAmber else DejaVuColors.LcdGreenMuted
    } else {
        if (isLink || isFocused) MaterialTheme.colorScheme.primary else glassSecondaryText
    }
    val inputTextStyle = if (isDejaVu) {
        DejaVuTypography.LcdTicker.copy(color = inputPrimaryText)
    } else {
        MaterialTheme.typography.bodyMedium.copy(color = glassPrimaryText)
    }

    val inputField: @Composable RowScope.() -> Unit = {
        val boxModifier = if (isDejaVu) {
            Modifier
                .weight(1f)
                .height(44.dp)
                .clip(DejaVuShapes.LcdShape)
                .winampInsetLcd(
                    bevelWidth = 1.5.dp,
                    backgroundColor = DejaVuColors.LcdBackground,
                    showDotGrid = false
                )
                .then(
                    if (isFocused || isLink) {
                        Modifier.border(1.dp, DejaVuColors.LcdAmber.copy(alpha = 0.8f), DejaVuShapes.LcdShape)
                    } else Modifier
                )
                .padding(horizontal = 10.dp)
        } else {
            Modifier
                .weight(1f)
                .height(44.dp)
                .liquidGlassOpticalSurface(
                    cornerRadius = 16.dp,
                    variant = LiquidGlassVariant.OPTICAL_GLASS,
                    isDarkTheme = isDarkTheme
                )
                .then(
                    if (isFocused || isLink) {
                        Modifier.border(
                            1.25.dp,
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.78f),
                            fieldShape
                        )
                    } else Modifier
                )
                .padding(horizontal = 12.dp)
        }

        Row(
            modifier = boxModifier,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = if (isLink) Icons.Filled.Link else Icons.Filled.Search,
                contentDescription = if (isLink) "Ссылка на трек" else "Поиск",
                tint = inputIconTint,
                modifier = Modifier.size(18.dp)
            )

            Spacer(modifier = Modifier.width(8.dp))

            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterStart
            ) {
                if (query.isEmpty()) {
                    Text(
                        text = if (isDejaVu) "SEARCH: ТРЕК, АРТИСТ..." else "Поиск: трек, артист, альбом",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        softWrap = false,
                        style = if (isDejaVu) DejaVuTypography.LcdTicker else MaterialTheme.typography.bodyMedium,
                        color = inputSecondaryText
                    )
                }

                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    modifier = Modifier.fillMaxWidth().onPreviewKeyEvent { event ->
                        if (event.type != KeyEventType.KeyDown || !suggestionsExpanded) {
                            false
                        } else when (event.key) {
                            Key.DirectionDown -> {
                                selectedSuggestion = (selectedSuggestion + 1) % suggestions.size
                                true
                            }
                            Key.DirectionUp -> {
                                selectedSuggestion = if (selectedSuggestion <= 0) suggestions.lastIndex else selectedSuggestion - 1
                                true
                            }
                            Key.Enter, Key.NumPadEnter -> {
                                suggestions.getOrNull(selectedSuggestion)?.let(selectSuggestion) ?: handleSearch()
                                true
                            }
                            Key.Escape -> {
                                suggestionsDismissed = true
                                true
                            }
                            else -> false
                        }
                    },
                    singleLine = true,
                    textStyle = inputTextStyle,
                    cursorBrush = SolidColor(if (isDejaVu) DejaVuColors.LcdAmber else MaterialTheme.colorScheme.primary),
                    interactionSource = interactionSource,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(
                        onSearch = {
                            if (suggestionsExpanded && selectedSuggestion >= 0) {
                                suggestions.getOrNull(selectedSuggestion)?.let(selectSuggestion)
                            } else handleSearch()
                        }
                    )
                )
            }

            if (query.isEmpty()) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {
                                clipboardManager.getText()?.text?.let { text ->
                                    if (text.isNotBlank()) {
                                        onQueryChange(text)
                                    }
                                }
                            }
                        )
                        .pointerHoverIcon(PointerIcon.Hand),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.ContentPaste,
                        contentDescription = "Вставить из буфера",
                        tint = inputSecondaryText,
                        modifier = Modifier.size(16.dp)
                    )
                }
            } else if (onClear != null) {
                Spacer(modifier = Modifier.width(6.dp))
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {
                                onClear()
                                if (isCompactState) focusManager.clearFocus()
                            }
                        )
                        .pointerHoverIcon(PointerIcon.Hand),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = "Очистить поиск",
                        tint = inputPrimaryText,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }

    val searchButton: @Composable (Modifier) -> Unit = { buttonModifier ->
        val enabled = query.isNotBlank() && !isLoading
        if (isDejaVu) {
            WinampSilverButton(
                onClick = handleSearch,
                enabled = enabled,
                minHeight = 44.dp,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                modifier = buttonModifier
            ) {
                if (isLoading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(15.dp),
                        strokeWidth = 2.dp,
                        color = DejaVuColors.SilverGlyph
                    )
                } else {
                    Icon(
                        imageVector = if (isLink) Icons.Filled.PlayArrow else Icons.Filled.Search,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                }
                Spacer(modifier = Modifier.width(5.dp))
                Text(
                    text = when {
                        isLoading -> "..."
                        isLink -> "PLAY"
                        else -> "FIND"
                    }
                )
            }
        } else {
            val primaryTint = MaterialTheme.colorScheme.primary
            val pillShape = RoundedCornerShape(16.dp)
            val tintOverlay = primaryTint.copy(
                alpha = if (enabled) (if (isDarkTheme) 0.24f else 0.18f) else 0.06f
            )
            val pillBorderColor = if (enabled) {
                primaryTint.copy(alpha = if (isDarkTheme) 0.50f else 0.40f)
            } else {
                androidx.compose.ui.graphics.Color.White.copy(alpha = if (isDarkTheme) 0.12f else 0.35f)
            }
            val labelTint = if (enabled) glassPrimaryText else glassSecondaryText.copy(alpha = 0.55f)
            Box(
                modifier = buttonModifier
                    .height(44.dp)
                    .liquidGlassOpticalSurface(
                        cornerRadius = 16.dp,
                        variant = LiquidGlassVariant.OPTICAL_GLASS,
                        isDarkTheme = isDarkTheme
                    )
                    .background(tintOverlay, pillShape)
                    .border(0.85.dp, pillBorderColor, pillShape)
                    .clickable(enabled = enabled, role = Role.Button, onClick = handleSearch)
                    .pointerHoverIcon(if (enabled) PointerIcon.Hand else PointerIcon.Default)
                    .padding(horizontal = 15.dp),
                contentAlignment = Alignment.Center
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (isLoading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(15.dp),
                            strokeWidth = 2.dp,
                            color = primaryTint
                        )
                    } else {
                        Icon(
                            imageVector = if (isLink) Icons.Filled.PlayArrow else Icons.Filled.Search,
                            contentDescription = null,
                            tint = if (enabled) primaryTint else labelTint,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    Text(
                        text = when {
                            isLoading -> "Загрузка..."
                            isLink -> "Включить"
                            else -> "Найти"
                        },
                        style = MaterialTheme.typography.labelLarge,
                        color = labelTint
                    )
                }
            }
        }
    }

    val trailingButton: @Composable () -> Unit = {
        if (isFocused) {
            if (isDejaVu) {
                WinampSilverButton(
                    onClick = {
                        keyboardController?.hide()
                        focusManager.clearFocus()
                    },
                    minHeight = 44.dp,
                    contentPadding = PaddingValues(0.dp),
                    modifier = Modifier.size(44.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = "Скрыть клавиатуру",
                        modifier = Modifier.size(19.dp)
                    )
                }
            } else {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .liquidGlassOpticalSurface(
                            cornerRadius = 16.dp,
                            variant = LiquidGlassVariant.OPTICAL_GLASS,
                            isDarkTheme = isDarkTheme
                        )
                        .clickable(role = Role.Button) {
                            keyboardController?.hide()
                            focusManager.clearFocus()
                        }
                        .pointerHoverIcon(PointerIcon.Hand),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = "Скрыть клавиатуру",
                        tint = glassPrimaryText,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        } else if (onSettingsClick != null) {
            if (isDejaVu) {
                WinampSilverButton(
                    onClick = {
                        keyboardController?.hide()
                        focusManager.clearFocus()
                        onSettingsClick()
                    },
                    minHeight = 44.dp,
                    contentPadding = PaddingValues(0.dp),
                    modifier = Modifier.size(44.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Settings,
                        contentDescription = "Настройки",
                        modifier = Modifier.size(19.dp)
                    )
                }
            } else {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .liquidGlassOpticalSurface(
                            cornerRadius = 16.dp,
                            variant = LiquidGlassVariant.OPTICAL_GLASS,
                            isDarkTheme = isDarkTheme
                        )
                        .clickable(role = Role.Button) {
                            keyboardController?.hide()
                            focusManager.clearFocus()
                            onSettingsClick()
                        }
                        .pointerHoverIcon(PointerIcon.Hand),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.Settings,
                        contentDescription = "Настройки",
                        tint = glassPrimaryText,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }

    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val isCompact = maxWidth < 480.dp
        isCompactState = isCompact
        val barContent: @Composable () -> Unit = {
            // Одна и та же иерархия при любом состоянии, иначе поле теряет фокус при вводе первого символа
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                inputField()
                if (!isCompact) {
                    if (!isMobile || !isFocused || query.isNotBlank()) searchButton(Modifier)
                    trailingButton()
                } else if (query.isNotBlank()) {
                    val enabled = !isLoading
                    if (isDejaVu) {
                        WinampSilverButton(
                            onClick = handleSearch,
                            enabled = enabled,
                            minHeight = 44.dp,
                            contentPadding = PaddingValues(0.dp),
                            modifier = Modifier.size(44.dp)
                        ) {
                            if (isLoading) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = DejaVuColors.SilverGlyph
                                )
                            } else {
                                Icon(
                                    imageVector = if (isLink) Icons.Filled.PlayArrow else Icons.Filled.Search,
                                    contentDescription = if (isLink) "Включить" else "Найти",
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    } else {
                        val primaryTint = MaterialTheme.colorScheme.primary
                        val btnShape = RoundedCornerShape(16.dp)
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .liquidGlassOpticalSurface(
                                    cornerRadius = 16.dp,
                                    variant = LiquidGlassVariant.OPTICAL_GLASS,
                                    isDarkTheme = isDarkTheme
                                )
                                .background(
                                    primaryTint.copy(
                                        alpha = if (enabled) (if (isDarkTheme) 0.24f else 0.18f) else 0.08f
                                    ),
                                    btnShape
                                )
                                .border(
                                    0.85.dp,
                                    primaryTint.copy(alpha = if (enabled) (if (isDarkTheme) 0.50f else 0.40f) else 0.18f),
                                    btnShape
                                )
                                .clickable(enabled = enabled, role = Role.Button, onClick = handleSearch)
                                .pointerHoverIcon(if (enabled) PointerIcon.Hand else PointerIcon.Default),
                            contentAlignment = Alignment.Center
                        ) {
                            if (isLoading) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = primaryTint
                                )
                            } else {
                                Icon(
                                    imageVector = if (isLink) Icons.Filled.PlayArrow else Icons.Filled.Search,
                                    contentDescription = if (isLink) "Включить" else "Найти",
                                    tint = glassPrimaryText,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                } else {
                    trailingButton()
                }
            }
        }

        if (isDejaVu && !dockedInPanel) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(DejaVuShapes.WindowShape)
                    .winampOutsetBevel(bevelWidth = 1.5.dp, surfaceColor = DejaVuColors.ChassisSurface)
                    .padding(6.dp)
            ) {
                barContent()
            }
        } else {
            barContent()
        }
        SearchSuggestionsMenu(
            expanded = suggestionsExpanded,
            suggestions = suggestions,
            query = query,
            selectedIndex = selectedSuggestion,
            width = maxWidth,
            onDismiss = { suggestionsDismissed = true },
            onSelect = selectSuggestion
        )
    }
}
