package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.DspParameters
import com.example.model.DspPreset
import com.example.ui.theme.StudioAmber
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.StudioEmerald
import com.example.ui.theme.StudioMagenta
import com.example.ui.theme.StudioRackBorder
import com.example.ui.theme.StudioRackElevated
import com.example.ui.theme.StudioRackSurface
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.StudioTextSecondary
import kotlin.math.roundToInt

@Composable
fun PresetRack(
    activePreset: DspPreset?,
    onSelectPreset: (DspPreset) -> Unit,
    modifier: Modifier = Modifier
) {
    val presets = listOf(DspPreset.POP_BALLAD, DspPreset.DANGDUT_KOPLO, DspPreset.MC_TALK)

    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = "PRESET KARAOKE SEKALI SENTUH",
            style = MaterialTheme.typography.labelMedium,
            color = StudioTextSecondary
        )
        Spacer(modifier = Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            presets.forEach { preset ->
                val isSelected = activePreset == preset
                val accent = when (preset) {
                    DspPreset.POP_BALLAD -> StudioCyan
                    DspPreset.DANGDUT_KOPLO -> StudioMagenta
                    DspPreset.MC_TALK -> StudioEmerald
                    DspPreset.CUSTOM -> StudioAmber
                }

                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable { onSelectPreset(preset) }
                        .testTag("preset_card_${preset.name.lowercase()}"),
                    shape = RoundedCornerShape(14.dp),
                    color = if (isSelected) accent.copy(alpha = 0.16f) else StudioRackSurface,
                    border = BorderStroke(
                        width = if (isSelected) 1.5.dp else 1.dp,
                        color = if (isSelected) accent else StudioRackBorder
                    )
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp)
                    ) {
                        Text(
                            text = preset.displayName,
                            style = MaterialTheme.typography.titleMedium,
                            color = if (isSelected) accent else StudioTextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = preset.subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = StudioTextSecondary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun DspSignalChainBadges(
    noiseGateEnabled: Boolean,
    bypass: Boolean,
    onToggleNoiseGate: () -> Unit,
    onToggleBypass: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        FilterChip(
            selected = noiseGateEnabled && !bypass,
            onClick = onToggleNoiseGate,
            modifier = Modifier.testTag("chip_noise_gate"),
            label = {
                Text(
                    text = if (noiseGateEnabled) "Gate -45dB ON" else "Gate OFF",
                    style = MaterialTheme.typography.labelSmall
                )
            },
            colors = FilterChipDefaults.filterChipColors(
                selectedContainerColor = StudioEmerald.copy(alpha = 0.18f),
                selectedLabelColor = StudioEmerald,
                containerColor = StudioRackSurface,
                labelColor = StudioTextSecondary
            ),
            border = FilterChipDefaults.filterChipBorder(
                enabled = true,
                selected = noiseGateEnabled && !bypass,
                borderColor = StudioRackBorder,
                selectedBorderColor = StudioEmerald.copy(alpha = 0.6f)
            )
        )

        StaticDspChip(label = "HPF 80Hz", active = !bypass)
        StaticDspChip(label = "7-Band EQ", active = !bypass)
        StaticDspChip(label = "M/S Widener", active = !bypass)
        StaticDspChip(label = "Limiter -1dB", active = true)

        FilterChip(
            selected = bypass,
            onClick = onToggleBypass,
            modifier = Modifier.testTag("chip_bypass_dsp"),
            label = {
                Text(
                    text = if (bypass) "DSP BYPASSED" else "DSP ACTIVE",
                    style = MaterialTheme.typography.labelSmall
                )
            },
            colors = FilterChipDefaults.filterChipColors(
                selectedContainerColor = StudioAmber.copy(alpha = 0.2f),
                selectedLabelColor = StudioAmber,
                containerColor = StudioRackSurface,
                labelColor = StudioCyan
            ),
            border = FilterChipDefaults.filterChipBorder(
                enabled = true,
                selected = bypass,
                borderColor = StudioCyan.copy(alpha = 0.5f),
                selectedBorderColor = StudioAmber
            )
        )
    }
}

@Composable
private fun StaticDspChip(label: String, active: Boolean) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = StudioRackSurface,
        border = BorderStroke(1.dp, if (active) StudioRackBorder else StudioRackBorder.copy(alpha = 0.4f)),
        modifier = Modifier.height(32.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = if (active) StudioTextSecondary else StudioTextSecondary.copy(alpha = 0.4f)
            )
        }
    }
}

@Composable
fun DspSlidersCard(
    parameters: DspParameters,
    onMasterGainChange: (Float) -> Unit,
    onEqBandChange: (Int, Float) -> Unit,
    onResetEqFlat: () -> Unit,
    onReverbMixChange: (Float) -> Unit,
    onStereoWidthChange: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val eqBands = listOf(
        Triple(0, "63 Hz (Sub Bass)", parameters.eq63HzDb),
        Triple(1, "160 Hz (Bass)", parameters.eq160HzDb),
        Triple(2, "400 Hz (Low Mid)", parameters.eq400HzDb),
        Triple(3, "1 kHz (Vocal Body)", parameters.eq1kHzDb),
        Triple(4, "2.5 kHz (Presence)", parameters.eq2_5kHzDb),
        Triple(5, "6.3 kHz (Clarity)", parameters.eq6_3kHzDb),
        Triple(6, "16 kHz (Air/Treble)", parameters.eq16kHzDb)
    )

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = StudioRackSurface,
        border = BorderStroke(1.dp, StudioRackBorder)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "KONTROL DSP & EFEK VOKAL",
                style = MaterialTheme.typography.labelMedium,
                color = StudioTextSecondary
            )

            DspParameterSlider(
                label = "Master Gain",
                valueText = "${(parameters.masterGain * 100f).roundToInt()}%",
                value = parameters.masterGain,
                valueRange = 0f..2.0f,
                accentColor = StudioCyan,
                testTag = "slider_master_gain",
                onValueChange = onMasterGainChange
            )

            DspParameterSlider(
                label = "Stereo Reverb + Echo",
                valueText = "${(parameters.reverbMix * 100f).roundToInt()}%",
                value = parameters.reverbMix,
                valueRange = 0f..0.85f,
                accentColor = StudioMagenta,                testTag = "slider_reverb_mix",
                onValueChange = onReverbMixChange
            )            DspParameterSlider(
                label = "M/S Stereo Width",
                valueText = String.format("%.2fx", parameters.stereoWidth),
                value = parameters.stereoWidth,
                valueRange = 1.0f..1.50f,
                accentColor = StudioCyan,
                testTag = "slider_stereo_width",
                onValueChange = onStereoWidthChange
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "7-BAND GRAPHIC EQUALIZER",
                    style = MaterialTheme.typography.labelMedium,
                    color = StudioEmerald
                )
                OutlinedButton(
                    onClick = onResetEqFlat,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    border = BorderStroke(1.dp, StudioEmerald.copy(alpha = 0.5f)),
                    modifier = Modifier.height(30.dp)
                ) {
                    Text(
                        text = "Reset Flat",
                        style = MaterialTheme.typography.labelSmall,
                        color = StudioEmerald
                    )
                }
            }

            eqBands.forEach { (index, label, valueDb) ->
                DspParameterSlider(
                    label = label,
                    valueText = formatDbSigned(valueDb),
                    value = valueDb,
                    valueRange = -12f..12f,
                    accentColor = StudioEmerald,
                    testTag = "slider_eq_band_$index",
                    onValueChange = { newDb -> onEqBandChange(index, newDb) }
                )
            }

        }
    }
}

@Composable
private fun DspParameterSlider(
    label: String,
    valueText: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    accentColor: Color,
    testTag: String,
    onValueChange: (Float) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = StudioTextPrimary
            )
            Text(
                text = valueText,
                style = MaterialTheme.typography.labelMedium,
                color = accentColor
            )
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
            modifier = Modifier
                .fillMaxWidth()
                .testTag(testTag),
            colors = SliderDefaults.colors(
                thumbColor = accentColor,
                activeTrackColor = accentColor,
                inactiveTrackColor = StudioRackElevated
            )
        )
    }
}

private fun formatDbSigned(db: Float): String {
    val rounded = (db * 10f).roundToInt() / 10f
    return if (rounded >= 0f) "+$rounded dB" else "$rounded dB"
}
