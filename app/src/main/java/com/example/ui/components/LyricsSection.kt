package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.LyricsState
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.StudioObsidian
import com.example.ui.theme.StudioRackBorder
import com.example.ui.theme.StudioRackElevated
import com.example.ui.theme.StudioRackSurface
import com.example.ui.theme.StudioTextMuted
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.StudioTextSecondary

@Composable
fun LyricsTeleprompterCard(
    lyrics: LyricsState,
    onPickFile: () -> Unit,
    onTogglePlay: () -> Unit,
    onPrevLine: () -> Unit,
    onNextLine: () -> Unit,
    onRestart: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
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
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "LIRIK KARAOKE (.LRC / .TXT)",
                        style = MaterialTheme.typography.labelMedium,
                        color = StudioTextSecondary
                    )
                    Text(
                        text = lyrics.fileName ?: "Belum ada file lirik dipilih",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (lyrics.fileName != null) StudioCyan else StudioTextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(modifier = Modifier.width(8.dp))

                FilledTonalButton(
                    onClick = onPickFile,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("pick_lyrics_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.FolderOpen,
                        contentDescription = null
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Muat Lirik")
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(StudioObsidian)
                    .padding(14.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (lyrics.lines.isEmpty()) {
                    Icon(
                        imageVector = Icons.Rounded.MusicNote,
                        contentDescription = null,
                        tint = StudioTextMuted
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Pilih file .lrc atau .txt lokal untuk ditampilkan di jendela mengambang saat live di TikTok.",
                        style = MaterialTheme.typography.bodySmall,
                        color = StudioTextSecondary,
                        textAlign = TextAlign.Center
                    )
                } else {
                    Text(
                        text = lyrics.currentLineText,
                        style = MaterialTheme.typography.titleMedium,
                        color = StudioCyan,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (lyrics.nextLineText.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = lyrics.nextLineText,
                            style = MaterialTheme.typography.bodySmall,
                            color = StudioTextSecondary,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Baris ${lyrics.currentIndex + 1} / ${lyrics.lines.size}" +
                            if (lyrics.isSyncedLrc) " • LRC Sinkron" else " • Mode Teks",
                        style = MaterialTheme.typography.labelSmall,
                        color = StudioTextMuted
                    )
                }
            }

            if (lyrics.lines.isNotEmpty()) {
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = onRestart,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("lyrics_restart_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Replay,
                            contentDescription = "Ulangi lirik dari awal",
                            tint = StudioTextSecondary
                        )
                    }

                    IconButton(
                        onClick = onPrevLine,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("lyrics_prev_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SkipPrevious,
                            contentDescription = stringResource(R.string.cd_lyrics_prev),
                            tint = StudioTextPrimary
                        )
                    }

                    Surface(
                        shape = RoundedCornerShape(50),
                        color = StudioRackElevated,
                        border = BorderStroke(1.dp, StudioCyan.copy(alpha = 0.5f))
                    ) {
                        IconButton(
                            onClick = onTogglePlay,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("lyrics_play_pause_button")
                        ) {
                            Icon(
                                imageVector = if (lyrics.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = stringResource(R.string.cd_lyrics_play_pause),
                                tint = StudioCyan
                            )
                        }
                    }

                    IconButton(
                        onClick = onNextLine,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("lyrics_next_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SkipNext,
                            contentDescription = stringResource(R.string.cd_lyrics_next),
                            tint = StudioTextPrimary
                        )
                    }
                }
            }
        }
    }
}
