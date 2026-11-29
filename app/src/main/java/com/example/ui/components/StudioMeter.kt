package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Headset
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.AudioMetrics
import com.example.model.SoundcardStatus
import com.example.ui.theme.StudioAmber
import com.example.ui.theme.StudioCrimson
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.StudioEmerald
import com.example.ui.theme.StudioMagenta
import com.example.ui.theme.StudioObsidian
import com.example.ui.theme.StudioRackBorder
import com.example.ui.theme.StudioRackElevated
import com.example.ui.theme.StudioRackSurface
import com.example.ui.theme.StudioTextMuted
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.StudioTextSecondary
import kotlin.math.log10

@Composable
fun SoundcardStatusBanner(
    status: SoundcardStatus,
    isEngineRunning: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier
) {
    val accentColor by animateColorAsState(
        targetValue = if (status.isExternalConnected) StudioCyan else StudioAmber,
        label = "soundcardAccent"
    )

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("soundcard_status_card"),
        shape = RoundedCornerShape(18.dp),
        color = StudioRackSurface,
        border = BorderStroke(1.dp, if (status.isExternalConnected) StudioCyan.copy(alpha = 0.45f) else StudioRackBorder)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(accentColor.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = when {
                        status.deviceTypeLabel.contains("USB", ignoreCase = true) -> Icons.Rounded.Usb
                        status.isExternalConnected -> Icons.Rounded.Headset
                        else -> Icons.Rounded.Mic
                    },
                    contentDescription = stringResource(R.string.cd_soundcard_status),
                    tint = accentColor,
                    modifier = Modifier.size(24.dp)
                )
            }

            Spacer(modifier = Modifier.width(14.dp))

            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(if (status.isExternalConnected) StudioEmerald else StudioAmber)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (status.isExternalConnected) {
                            "${status.deviceTypeLabel} Terhubung"
                        } else {
                            "Menunggu Soundcard Eksternal"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = accentColor
                    )
                }

                Spacer(modifier = Modifier.height(2.dp))

                Text(
                    text = status.deviceName,
                    style = MaterialTheme.typography.titleMedium,
                    color = StudioTextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Text(
                    text = if (isEngineRunning) {
                        "48.000 Hz • 32-bit Float • Full-Duplex Oboe Aktif"
                    } else {
                        "48.000 Hz Stereo • InputPreset Unprocessed"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = StudioTextSecondary
                )
            }

            IconButton(
                onClick = onRefresh,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("refresh_soundcard_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = "Segarkan deteksi soundcard",
                    tint = StudioTextSecondary
                )
            }
        }
    }
}

@Composable
fun StudioStereoMeter(
    metrics: AudioMetrics,
    bypass: Boolean,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("stereo_level_meter"),
        shape = RoundedCornerShape(18.dp),
        color = StudioRackSurface,
        border = BorderStroke(1.dp, StudioRackBorder)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "STEREO LEVEL METER (L / R)",
                    style = MaterialTheme.typography.labelMedium,
                    color = StudioTextSecondary
                )

                val peakDb = linearToDb(maxOf(metrics.leftPeak, metrics.rightPeak))
                Text(
                    text = when {
                        !metrics.isEngineRunning -> "STANDBY"
                        bypass -> "BYPASS • ${formatDb(peakDb)}"
                        else -> "LIMITER -1.0 dB • ${formatDb(peakDb)}"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = when {
                        !metrics.isEngineRunning -> StudioTextMuted
                        bypass -> StudioAmber
                        peakDb > -2.0f -> StudioMagenta
                        else -> StudioEmerald
                    }
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            MeterChannelBar(label = "L", linearLevel = metrics.leftPeak)
            Spacer(modifier = Modifier.height(8.dp))
            MeterChannelBar(label = "R", linearLevel = metrics.rightPeak)

            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 24.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                listOf("-48", "-36", "-24", "-12", "-6", "-1 dB").forEach { tick ->
                    Text(
                        text = tick,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (tick == "-1 dB") StudioMagenta else StudioTextMuted
                    )
                }
            }
        }
    }
}

@Composable
private fun MeterChannelBar(
    label: String,
    linearLevel: Float
) {
    val db = linearToDb(linearLevel)
    // Map -48 dB .. 0 dB onto 0f .. 1f
    val normalized = ((db + 48f) / 48f).coerceIn(0f, 1f)

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = StudioTextSecondary,
            modifier = Modifier.width(20.dp)
        )

        Spacer(modifier = Modifier.width(4.dp))

        Canvas(
            modifier = Modifier
                .weight(1f)
                .height(16.dp)
        ) {
            val segments = 28
            val gap = 3.dp.toPx()
            val segWidth = (size.width - gap * (segments - 1)) / segments
            val activeSegments = (normalized * segments).toInt()
            val limiterSegment = ((47f / 48f) * segments).toInt()

            for (i in 0 until segments) {
                val x = i * (segWidth + gap)
                val fraction = i.toFloat() / segments.toFloat()
                val segColor = when {
                    i >= activeSegments -> StudioRackElevated
                    fraction >= 0.88f -> StudioMagenta
                    fraction >= 0.72f -> StudioAmber
                    fraction >= 0.45f -> StudioCyan
                    else -> StudioEmerald
                }
                drawRoundRect(
                    color = segColor,
                    topLeft = Offset(x, 2.dp.toPx()),
                    size = Size(segWidth, size.height - 4.dp.toPx()),
                    cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx())
                )
            }

            // Draw -1.0 dB Hard Limiter threshold line
            val limitX = limiterSegment * (segWidth + gap)
            drawLine(
                color = StudioCrimson.copy(alpha = 0.85f),
                start = Offset(limitX, 0f),
                end = Offset(limitX, size.height),
                strokeWidth = 1.5.dp.toPx()
            )
        }
    }
}

private fun linearToDb(linear: Float): Float {
    if (linear <= 0.0001f) return -48f
    return (20f * log10(linear)).coerceIn(-48f, 0f)
}

private fun formatDb(db: Float): String {
    return if (db <= -47.5f) "-∞ dB" else String.format("%.1f dB", db)
}
