package io.github.audiz.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.audiz.dsp.AudioVisualizer
import io.github.audiz.dsp.EqualizerEngine
import io.github.audiz.ui.dejavu.DejaVuColors
import io.github.audiz.ui.dejavu.DejaVuTypography
import io.github.audiz.ui.dejavu.WinampLcdBox
import io.github.audiz.ui.dejavu.WinampVerticalEqSlider
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EqualizerDialog(
    initialTab: Int = 0,
    @Suppress("UNUSED_PARAMETER") designStyle: AppDesignStyle = AppDesignStyle.LIQUID_GLASS,
    onDismissRequest: () -> Unit
) {
    val eqState by EqualizerEngine.state.collectAsState()
    var selectedTab by remember(initialTab) { mutableStateOf(initialTab) }
    var presetsMenuExpanded by remember { mutableStateOf(false) }
    var latencyAuto by remember { mutableStateOf(AudioVisualizer.isLatencyAuto) }
    var latencyMs by remember { mutableStateOf(AudioVisualizer.effectiveLatencyMs.toFloat()) }

    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        val isDarkTheme = isAppThemeDark()
        val eqScrollState = rememberScrollState()
        val containerContent: @Composable () -> Unit = {
            val headerBackdrop = remember { HeaderBackdropState() }
            val hpfActive = eqState.hpfHz > 21f
            val lpfActive = eqState.lpfHz < 19900f
            CompositionLocalProvider(LocalHeaderBackdrop provides headerBackdrop) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    FloatingBarsLayout(
                        modifier = Modifier.fillMaxWidth().weight(1f, fill = false),
                        wrapContentHeight = true,
                        topBar = {
                            GlassFloatingDialogHeader(
                                title = "Эквалайзер",
                                subtitle = if (eqState.isEnabled) "Включен" else "Выключен (Bypass)",
                                subtitleColor = if (eqState.isEnabled) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.60f),
                                icon = if (selectedTab == 0) Icons.Default.Tune else if (selectedTab == 1) Icons.Default.GraphicEq else Icons.Default.Waves,
                                iconTint = if (eqState.isEnabled) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.60f),
                                contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 14.dp, bottom = 10.dp),
                                trailingContent = {
                                    GlassToggle(
                                        checked = eqState.isEnabled,
                                        onCheckedChange = { EqualizerEngine.setEnabled(it) }
                                    )
                                },
                                onDismiss = onDismissRequest
                            ) {
                                Spacer(modifier = Modifier.height(10.dp))
                                GlassSegmentedControl(
                                    options = listOf(
                                        GlassSegmentOption("10 полос", icon = Icons.Default.Tune),
                                        GlassSegmentOption("Срезы", icon = Icons.Default.GraphicEq, showDot = hpfActive || lpfActive),
                                        GlassSegmentOption("ViPER DSP", icon = Icons.Default.Waves, showDot = eqState.viperBassEnabled || eqState.dynBassEnabled)
                                    ),
                                    selectedIndex = selectedTab,
                                    onSelect = { selectedTab = it }
                                )
                            }
                        }
                    ) { topHeight, _ ->
                        // ==================== 3. СКРОЛЛИРУЕМАЯ ОБЛАСТЬ ====================
                        TrackHeaderBackdrop(eqScrollState)
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .verticalScroll(eqScrollState)
                                .padding(start = 14.dp, end = 14.dp, top = topHeight + 8.dp, bottom = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                    if (selectedTab == 0) {
                        // ===== ВКЛАДКА 0: 10 ПОЛОС ЭКВАЛАЙЗЕРА =====
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .alpha(if (eqState.isEnabled) 1f else 0.42f),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(modifier = Modifier.weight(1f)) {
                                GlassSecondaryButton(
                                    onClick = { if (eqState.isEnabled) presetsMenuExpanded = true },
                                    enabled = eqState.isEnabled,
                                    cornerRadius = 12.dp,
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Icon(Icons.Default.MusicNote, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = eqState.presetName,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Icon(Icons.Default.ArrowDropDown, contentDescription = null)
                                }

                                AppDropdownMenu(
                                    expanded = presetsMenuExpanded,
                                    onDismissRequest = { presetsMenuExpanded = false }
                                ) {
                                    EqualizerEngine.PRESETS.forEach { preset ->
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    text = preset.name,
                                                    fontWeight = if (preset.name == eqState.presetName) FontWeight.Bold else FontWeight.Normal,
                                                    color = if (preset.name == eqState.presetName) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                                )
                                            },
                                            onClick = {
                                                EqualizerEngine.applyPreset(preset)
                                                presetsMenuExpanded = false
                                            }
                                        )
                                    }
                                }
                            }

                            Spacer(Modifier.width(8.dp))

                            GlassTextAction(
                                onClick = { EqualizerEngine.resetToFlat() },
                                enabled = eqState.isEnabled
                            ) {
                                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Сброс", maxLines = 1)
                            }
                        }

                        // 10 Полос
                        GlassSectionCard(
                            cornerRadius = 16.dp,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                            modifier = Modifier.alpha(if (eqState.isEnabled) 1f else 0.42f)
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = "+12 dB",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = "0 dB",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = "-12 dB",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }

                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    val freqLabels = listOf("31", "63", "125", "250", "500", "1k", "2k", "4k", "8k", "16k")
                                    for (i in 0..9) {
                                        VerticalBandSlider(
                                            gainDb = eqState.gains[i],
                                            freqLabel = freqLabels[i],
                                            enabled = eqState.isEnabled,
                                            onGainChange = { newGain ->
                                                EqualizerEngine.setBandGain(i, newGain)
                                            }
                                        )
                                    }
                                }
                            }
                        }

                        // Быстрая панель перехода к срезам
                        GlassSectionCard(
                            cornerRadius = 16.dp,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    modifier = Modifier.weight(1f).padding(end = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        Icons.Default.GraphicEq,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    val hpfLabel = if (eqState.hpfHz <= 21f) "Выкл" else "${eqState.hpfHz.roundToInt()} Гц"
                                    val lpfLabel = if (eqState.lpfHz >= 19900f) "Выкл" else "${(eqState.lpfHz / 1000f * 10).roundToInt() / 10f} кГц"
                                    Column {
                                        Text(
                                            text = "Срезы: $hpfLabel / $lpfLabel",
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "HPF и LPF фильтры 12 дБ/окт",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            fontSize = 11.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                GlassSecondaryButton(
                                    onClick = { selectedTab = 1 },
                                    cornerRadius = 10.dp,
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                    modifier = Modifier.heightIn(min = 32.dp)
                                ) {
                                    Text("Срезы →", fontSize = 11.5.sp)
                                }
                            }
                        }
                    } else if (selectedTab == 1) {
                        // ===== ВКЛАДКА 1: СРЕЗЫ ЧАСТОТ (HPF И LPF) =====
                        GlassSectionCard(
                            cornerRadius = 16.dp,
                            containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                            borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.34f),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                            modifier = Modifier.alpha(if (eqState.isEnabled) 1f else 0.42f)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                val hpfText = if (eqState.hpfHz <= 21f) "20 Гц" else "${eqState.hpfHz.roundToInt()} Гц"
                                val lpfText = if (eqState.lpfHz >= 19900f) "20 кГц" else "${(eqState.lpfHz / 1000f * 10).roundToInt() / 10f} кГц"
                                Column(modifier = Modifier.weight(1f).padding(end = 6.dp)) {
                                    Text(
                                        text = "Диапазон частот",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color.White.copy(alpha = 0.72f)
                                    )
                                    Text(
                                        text = "$hpfText  ➔  $lpfText",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }

                                GlassTextAction(
                                    onClick = { EqualizerEngine.resetCutoffs() },
                                    enabled = eqState.isEnabled
                                ) {
                                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(14.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Сброс", style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }

                        // 1. Срез НЧ (Low-Cut / HPF)
                        GlassSectionCard(
                            cornerRadius = 16.dp,
                            contentPadding = PaddingValues(12.dp),
                            modifier = Modifier.alpha(if (eqState.isEnabled) 1f else 0.42f)
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f).padding(end = 6.dp)) {
                                        Text(
                                            text = "Low-Cut (High-Pass / Срез НЧ)",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            text = "Отсекает саб-гул ниже выбранной частоты",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            fontSize = 11.sp
                                        )
                                    }
                                    ValueBadgePill(
                                        text = if (eqState.hpfHz <= 21f) "Выкл" else "${eqState.hpfHz.roundToInt()} Гц",
                                        active = eqState.hpfHz > 21f
                                    )
                                }

                                GlassSlider(
                                    value = eqState.hpfHz,
                                    onValueChange = { EqualizerEngine.setHpfCutoff(it) },
                                    valueRange = 20f..250f,
                                    enabled = eqState.isEnabled
                                )

                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    val hpfPresets = listOf(
                                        20f to "Выкл",
                                        30f to "30 Гц",
                                        50f to "50 Гц",
                                        80f to "80 Гц",
                                        120f to "120 Гц"
                                    )
                                    hpfPresets.forEach { (freq, label) ->
                                        GlassChip(
                                            label = label,
                                            selected = kotlin.math.abs(eqState.hpfHz - freq) < 2f,
                                            enabled = eqState.isEnabled,
                                            onClick = { EqualizerEngine.setHpfCutoff(freq) }
                                        )
                                    }
                                }
                            }
                        }

                        // 2. Срез ВЧ (High-Cut / LPF)
                        GlassSectionCard(
                            cornerRadius = 16.dp,
                            contentPadding = PaddingValues(12.dp),
                            modifier = Modifier.alpha(if (eqState.isEnabled) 1f else 0.42f)
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f).padding(end = 6.dp)) {
                                        Text(
                                            text = "High-Cut (Low-Pass / Срез ВЧ)",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            text = "Срезает избыточную резкость выше частоты",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            fontSize = 11.sp
                                        )
                                    }
                                    ValueBadgePill(
                                        text = if (eqState.lpfHz >= 19900f) "Выкл" else "${(eqState.lpfHz / 1000f * 10).roundToInt() / 10f} кГц",
                                        active = eqState.lpfHz < 19900f
                                    )
                                }

                                GlassSlider(
                                    value = eqState.lpfHz,
                                    onValueChange = { EqualizerEngine.setLpfCutoff(it) },
                                    valueRange = 4000f..20000f,
                                    enabled = eqState.isEnabled
                                )

                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    val lpfPresets = listOf(
                                        20000f to "Выкл",
                                        18000f to "18 кГц",
                                        16000f to "16 кГц",
                                        12000f to "12 кГц",
                                        8000f to "8 кГц"
                                    )
                                    lpfPresets.forEach { (freq, label) ->
                                        GlassChip(
                                            label = label,
                                            selected = kotlin.math.abs(eqState.lpfHz - freq) < 200f,
                                            enabled = eqState.isEnabled,
                                            onClick = { EqualizerEngine.setLpfCutoff(freq) }
                                        )
                                    }
                                }
                            }
                        }

                        // 3. Синхронизация спектра (Audio-Visual Sync)
                        GlassSectionCard(
                            cornerRadius = 16.dp,
                            contentPadding = PaddingValues(12.dp)
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f).padding(end = 6.dp)) {
                                        Text(
                                            text = "Синхронизация спектра (Задержка)",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            text = "Устраняет опережение эквалайзера перед звуком",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            fontSize = 11.sp
                                        )
                                    }
                                    ValueBadgePill(
                                        text = when {
                                            latencyAuto -> "Авто (${latencyMs.roundToInt()} мс)"
                                            latencyMs.roundToInt() <= 0 -> "Выкл (0 мс)"
                                            else -> "${latencyMs.roundToInt()} мс"
                                        },
                                        active = latencyAuto || latencyMs.roundToInt() > 0
                                    )
                                }

                                GlassSlider(
                                    value = latencyMs.coerceIn(0f, 600f),
                                    onValueChange = {
                                        val snapped = (it / 10f).roundToInt() * 10f
                                        latencyMs = snapped
                                        latencyAuto = false
                                        AudioVisualizer.latencyCompensationMs = snapped.toLong()
                                    },
                                    valueRange = 0f..600f,
                                    steps = 59
                                )

                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    val presets = listOf(
                                        0f to "0 мс (Выкл)",
                                        80f to "80 мс",
                                        140f to "140 мс",
                                        200f to "200 мс (BT)",
                                        280f to "280 мс"
                                    )
                                    GlassChip(
                                        label = "Авто",
                                        selected = latencyAuto,
                                        onClick = {
                                            latencyAuto = true
                                            AudioVisualizer.latencyCompensationMs = AudioVisualizer.LATENCY_AUTO
                                            latencyMs = AudioVisualizer.effectiveLatencyMs.toFloat()
                                        }
                                    )
                                    presets.forEach { (presetMs, label) ->
                                        GlassChip(
                                            label = label,
                                            selected = !latencyAuto && kotlin.math.abs(latencyMs - presetMs) < 5f,
                                            onClick = {
                                                latencyMs = presetMs
                                                latencyAuto = false
                                                AudioVisualizer.latencyCompensationMs = presetMs.toLong()
                                            }
                                        )
                                    }
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.Start
                        ) {
                            GlassSecondaryButton(
                                onClick = { selectedTab = 0 },
                                cornerRadius = 10.dp,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                modifier = Modifier.heightIn(min = 34.dp)
                            ) {
                                Text("← Назад к 10 полосам", fontSize = 12.sp)
                            }
                        }
                    } else if (selectedTab == 2) {
                        // ===== ВКЛАДКА 2: ViPER DSP =====
                        // 1. ViPER Bass
                        GlassSectionCard(
                            cornerRadius = 16.dp,
                            contentPadding = PaddingValues(12.dp)
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                GlassToggleRow(
                                    title = "ViPER Bass",
                                    subtitle = "Bass Exciter (психоакустическая обработка)",
                                    checked = eqState.viperBassEnabled,
                                    onCheckedChange = { EqualizerEngine.setViperBassEnabled(it) }
                                )

                                ListRowFold(visible = eqState.viperBassEnabled) {
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        GlassSegmentedControl(
                                            labels = listOf("Natural", "Pure", "Subwoofer"),
                                            selectedIndex = eqState.viperBassMode.coerceIn(0, 2),
                                            onSelect = { EqualizerEngine.setViperBassMode(it) },
                                            height = 36.dp
                                        )

                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = "Частота",
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.Medium
                                            )
                                            Text(
                                                text = "${eqState.viperBassCutoffHz.roundToInt()} Гц",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.primary,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                        GlassSlider(
                                            value = eqState.viperBassCutoffHz,
                                            onValueChange = { EqualizerEngine.setViperBassCutoff(it) },
                                            valueRange = 30f..120f
                                        )

                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = "Усиление",
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.Medium
                                            )
                                            Text(
                                                text = "${(eqState.viperBassGainDb * 10).roundToInt() / 10f} дБ",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.primary,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                        GlassSlider(
                                            value = eqState.viperBassGainDb,
                                            onValueChange = { EqualizerEngine.setViperBassGain(it) },
                                            valueRange = 0f..15f
                                        )
                                    }
                                }
                            }
                        }

                        // 2. Dynamic Bass
                        GlassSectionCard(
                            cornerRadius = 16.dp,
                            contentPadding = PaddingValues(12.dp)
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                GlassToggleRow(
                                    title = "Dynamic Bass",
                                    subtitle = "Динамическое усиление низких частот",
                                    checked = eqState.dynBassEnabled,
                                    onCheckedChange = { EqualizerEngine.setDynBassEnabled(it) }
                                )

                                ListRowFold(visible = eqState.dynBassEnabled) {
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        GlassSegmentedControl(
                                            labels = listOf("1", "2", "3", "4", "5"),
                                            selectedIndex = eqState.dynBassPreset.coerceIn(0, 4),
                                            onSelect = { EqualizerEngine.setDynBassPreset(it) },
                                            height = 36.dp
                                        )

                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = "Усиление",
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.Medium
                                            )
                                            Text(
                                                text = "${eqState.dynBassGainPct.roundToInt()} %",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.primary,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                        GlassSlider(
                                            value = eqState.dynBassGainPct,
                                            onValueChange = { EqualizerEngine.setDynBassGain(it) },
                                            valueRange = 0f..100f
                                        )
                                    }
                                }
                            }
                        }

                        // 3. Защита от перегруза (Peak Limiter)
                        GlassSectionCard(
                            cornerRadius = 16.dp,
                            contentPadding = PaddingValues(12.dp)
                        ) {
                            GlassToggleRow(
                                title = "Защита от перегруза (Limiter)",
                                subtitle = "Предотвращает клипинг и искажения динамиков",
                                checked = eqState.limiterEnabled,
                                onCheckedChange = { EqualizerEngine.setLimiterEnabled(it) }
                            )
                        }
                    }
                }
                }

                // ==================== 4. КНОПКА ЗАКРЫТИЯ (STICKY FOOTER) ====================
                GlassDivider()
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.End
                ) {
                    GlassPrimaryButton(
                        onClick = onDismissRequest,
                        contentPadding = PaddingValues(horizontal = 22.dp, vertical = 9.dp)
                    ) {
                        Text("Готово")
                    }
                }
                }
            }
        }
        AppDialogSurface(
            modifier = Modifier
                .contentColumn(LiquidGlassTokens.DialogMaxWidth)
                .padding(horizontal = 10.dp, vertical = 12.dp),
            isDarkTheme = isDarkTheme
        ) {
            containerContent()
        }
    }
}

@Composable
private fun ValueBadgePill(
    text: String,
    active: Boolean
) {
    if (LocalAppDesignStyle.current == AppDesignStyle.DEJA_VU) {
        WinampLcdBox(showDotGrid = false) {
            Text(
                text = text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = DejaVuTypography.LcdBadge,
                color = if (active) DejaVuColors.LcdGreenBright else DejaVuColors.LcdGreenMuted,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }
        return
    }
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = if (active) MaterialTheme.colorScheme.primary.copy(alpha = 0.20f) else Color.White.copy(alpha = 0.08f)
    ) {
        Text(
            text = text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = if (active) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.72f),
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

/**
 * 🎚 Вертикальный слайдер одной полосы эквалайзера (компактный для любых экранов).
 */
@Composable
private fun VerticalBandSlider(
    gainDb: Float,
    freqLabel: String,
    enabled: Boolean,
    onGainChange: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    if (LocalAppDesignStyle.current == AppDesignStyle.DEJA_VU) {
        WinampVerticalEqSlider(
            gainDb = gainDb,
            freqLabel = freqLabel,
            enabled = enabled,
            onGainChange = onGainChange,
            modifier = modifier
        )
        return
    }
    val trackHeight = 120.dp
    val trackWidth = 6.dp
    val thumbSize = 16.dp

    Column(
        modifier = modifier.width(34.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        val gainText = when {
            gainDb > 0.05f -> "+${(gainDb * 10).roundToInt() / 10f}"
            gainDb < -0.05f -> "${(gainDb * 10).roundToInt() / 10f}"
            else -> "0"
        }
        Text(
            text = gainText,
            style = MaterialTheme.typography.labelSmall,
            fontSize = 10.sp,
            fontWeight = if (kotlin.math.abs(gainDb) > 0.5f) FontWeight.Bold else FontWeight.Normal,
            color = if (kotlin.math.abs(gainDb) > 0.5f) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.65f),
            textAlign = TextAlign.Center,
            maxLines = 1
        )

        Box(
            modifier = Modifier
                .height(trackHeight)
                .width(28.dp)
                .pointerInput(enabled) {
                    if (!enabled) return@pointerInput
                    detectTapGestures { offset ->
                        val fraction = (1f - (offset.y / size.height)).coerceIn(0f, 1f)
                        val newGain = (fraction * 24f - 12f).coerceIn(-12f, 12f)
                        onGainChange((newGain * 2).roundToInt() / 2f)
                    }
                }
                .pointerInput(enabled) {
                    if (!enabled) return@pointerInput
                    detectDragGestures { change, _ ->
                        change.consume()
                        val fraction = (1f - (change.position.y / size.height)).coerceIn(0f, 1f)
                        val newGain = (fraction * 24f - 12f).coerceIn(-12f, 12f)
                        onGainChange((newGain * 2).roundToInt() / 2f)
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .width(trackWidth)
                    .clip(RoundedCornerShape(trackWidth / 2))
                    .background(Color.White.copy(alpha = 0.16f))
            )

            Box(
                modifier = Modifier
                    .width(14.dp)
                    .height(2.dp)
                    .background(Color.White.copy(alpha = 0.28f))
            )

            val normalizedGain = ((gainDb + 12f) / 24f).coerceIn(0f, 1f)
            val fillHeightFraction = kotlin.math.abs(gainDb) / 24f
            val isPositive = gainDb >= 0f

            Box(
                modifier = Modifier
                    .width(trackWidth)
                    .fillMaxHeight()
            ) {
                if (fillHeightFraction > 0.005f) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .offset(y = if (isPositive) (-trackHeight / 4) * (gainDb / 12f) else (trackHeight / 4) * (-gainDb / 12f))
                            .fillMaxWidth()
                            .fillMaxHeight(fillHeightFraction)
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.72f))
                    )
                }
            }

            val thumbOffsetY = ((1f - normalizedGain) * (trackHeight.value - thumbSize.value)).dp
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .offset(y = thumbOffsetY)
                    .size(thumbSize)
                    .clip(CircleShape)
                    .background(if (kotlin.math.abs(gainDb) > 0.5f) MaterialTheme.colorScheme.primary else Color.White)
            )
        }

        Text(
            text = freqLabel,
            style = MaterialTheme.typography.labelSmall,
            fontSize = 10.sp,
            color = Color.White.copy(alpha = 0.72f),
            textAlign = TextAlign.Center,
            maxLines = 1
        )
    }
}
