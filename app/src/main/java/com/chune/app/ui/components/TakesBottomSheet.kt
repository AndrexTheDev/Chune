package com.chune.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.chune.app.model.RecordedTake
import com.chune.app.ui.theme.ChuneBlack
import com.chune.app.ui.theme.ChuneCardBorder
import com.chune.app.ui.theme.ChuneCarbonSurface
import com.chune.app.ui.theme.ChuneCyberYellow
import com.chune.app.ui.theme.ChuneElevatedCard
import com.chune.app.ui.theme.ChuneNeonGreen
import com.chune.app.ui.theme.ChuneTextPrimary
import com.chune.app.ui.theme.ChuneTextSecondary

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TakesBottomSheet(
    takes: List<RecordedTake>,
    playingTakeId: String?,
    onDismiss: () -> Unit,
    onTogglePlay: (RecordedTake) -> Unit,
    onShare: (RecordedTake) -> Unit,
    onDelete: (RecordedTake) -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = ChuneCarbonSurface,
        contentColor = ChuneTextPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Recorded Studio Takes",
                    style = MaterialTheme.typography.headlineMedium,
                    color = ChuneNeonGreen
                )
                Text(
                    text = "${takes.size} WAV",
                    style = MaterialTheme.typography.labelSmall,
                    color = ChuneCyberYellow
                )
            }
            Spacer(Modifier.height(12.dp))

            if (takes.isEmpty()) {
                Text(
                    text = "No takes recorded yet. Tap the central Record button on the studio screen to capture your tuned vocals!",
                    style = MaterialTheme.typography.bodyMedium,
                    color = ChuneTextSecondary,
                    modifier = Modifier.padding(vertical = 28.dp)
                )
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(bottom = 28.dp)
                ) {
                    items(takes, key = { it.id }) { take ->
                        val isPlaying = playingTakeId == take.id
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(ChuneElevatedCard)
                                .border(
                                    width = 1.dp,
                                    color = if (isPlaying) ChuneNeonGreen else ChuneCardBorder,
                                    shape = RoundedCornerShape(14.dp)
                                )
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                IconButton(
                                    onClick = { onTogglePlay(take) },
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(CircleShape)
                                        .background(if (isPlaying) ChuneCyberYellow else ChuneNeonGreen)
                                ) {
                                    Icon(
                                        imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                        contentDescription = if (isPlaying) "Stop Preview" else "Play Take",
                                        tint = ChuneBlack
                                    )
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = take.title,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = ChuneTextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val mb = take.sizeBytes.toFloat() / (1024f * 1024f)
                                    Text(
                                        text = "${formatDuration(take.durationSec)} • ${String.format(java.util.Locale.US, "%.1f MB", mb)} Stereo WAV",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = ChuneTextSecondary
                                    )
                                }
                            }

                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(onClick = { onShare(take) }) {
                                    Icon(
                                        imageVector = Icons.Default.Share,
                                        contentDescription = "Export / Share WAV",
                                        tint = ChuneNeonGreen
                                    )
                                }
                                IconButton(onClick = { onDelete(take) }) {
                                    Icon(
                                        imageVector = Icons.Default.DeleteOutline,
                                        contentDescription = "Delete Take",
                                        tint = ChuneTextSecondary
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
