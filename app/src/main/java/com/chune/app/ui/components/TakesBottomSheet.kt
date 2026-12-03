package com.chune.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chune.app.model.BuiltInPresets
import com.chune.app.model.CustomUserPreset
import com.chune.app.model.ExportFormat
import com.chune.app.model.RecordedTake
import com.chune.app.model.VocalPresetUi
import com.chune.app.ui.theme.ChuneBlack
import com.chune.app.ui.theme.ChuneCardBorder
import com.chune.app.ui.theme.ChuneCarbonSurface
import com.chune.app.ui.theme.ChuneCyberYellow
import com.chune.app.ui.theme.ChuneElevatedCard
import com.chune.app.ui.theme.ChuneGreenGlow
import com.chune.app.ui.theme.ChuneNeonGreen
import com.chune.app.ui.theme.ChuneTextPrimary
import com.chune.app.ui.theme.ChuneTextSecondary
import com.chune.app.ui.theme.ChuneYellowGlow
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TakesBottomSheet(
    takes: List<RecordedTake>,
    customPresets: List<CustomUserPreset>,
    studioKeyLabel: String,
    hasInstrumentalLoaded: Boolean,
    isProMode: Boolean = true,
    playingTakeId: String?,
    playingDryStem: Boolean,
    overdubTakeId: String?,
    processingTakeId: String?,
    onDismiss: () -> Unit,
    onTogglePlay: (RecordedTake) -> Unit,
    onTogglePlayDry: (RecordedTake) -> Unit,
    onRetuneWithLiveChain: (RecordedTake, Boolean, Boolean, Boolean) -> Unit,
    onRetuneWithPreset: (RecordedTake, VocalPresetUi, Boolean, Boolean, Boolean) -> Unit,
    onRetuneWithCustomPreset: (RecordedTake, CustomUserPreset, Boolean, Boolean, Boolean) -> Unit,
    onLoadChainToStudio: (RecordedTake) -> Unit = {},
    onToggleOverdubLayer: (RecordedTake) -> Unit,
    onDuplicateTake: (RecordedTake) -> Unit,
    onExportTake: (RecordedTake, ExportFormat) -> Unit,
    onRename: (RecordedTake, String) -> Unit,
    onDelete: (RecordedTake) -> Unit,
    onEdit: (RecordedTake) -> Unit = {}
) {
    var expandedRemixId by remember { mutableStateOf<String?>(null) }
    var retuneUseStudioKey by remember { mutableStateOf(false) }
    var retuneIncludeBeat by remember { mutableStateOf(true) }
    var retuneCleanDenoise by remember { mutableStateOf(false) }
    var renamingTake by remember { mutableStateOf<RecordedTake?>(null) }
    var renameDraft by remember { mutableStateOf("") }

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
                Column {
                    Text(
                        text = "Studio Takes & Post-Remix",
                        style = MaterialTheme.typography.headlineMedium,
                        color = ChuneNeonGreen
                    )
                    Text(
                        text = "Non-destructive re-tuning • Overdub • WAV / M4A / MP4 Export",
                        style = MaterialTheme.typography.labelSmall,
                        color = ChuneTextSecondary
                    )
                }
                Text(
                    text = "${takes.size} TAKES",
                    style = MaterialTheme.typography.labelSmall,
                    color = ChuneCyberYellow
                )
            }
            Spacer(Modifier.height(12.dp))

            if (takes.isEmpty()) {
                Text(
                    text = "No takes recorded yet. Tap RECORD on the main studio screen — Chune automatically saves both your live mix and a dry vocal stem so you can switch presets even after recording!",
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
                        val isPlaying = playingTakeId == take.id && !playingDryStem
                        val isPlayingDry = playingTakeId == take.id && playingDryStem
                        val isOverdub = overdubTakeId == take.id
                        val isProcessing = processingTakeId == take.id
                        val isExpanded = expandedRemixId == take.id

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(ChuneElevatedCard)
                                .border(
                                    width = 1.dp,
                                    color = when {
                                        isPlaying -> ChuneNeonGreen
                                        isPlayingDry || isOverdub -> ChuneCyberYellow
                                        else -> ChuneCardBorder
                                    },
                                    shape = RoundedCornerShape(16.dp)
                                )
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    if (isProcessing) {
                                        Box(
                                            modifier = Modifier.size(38.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            CircularProgressIndicator(
                                                color = ChuneCyberYellow,
                                                strokeWidth = 2.5.dp,
                                                modifier = Modifier.size(26.dp)
                                            )
                                        }
                                    } else {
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
                                        val presetName = take.effectivePresetLabel
                                        Text(
                                            text = "${formatDuration(take.durationSec)} • $presetName • ${take.keyBadgeLabel} • ${String.format(Locale.US, "%.1f MB", mb)}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = ChuneCyberYellow
                                        )
                                    }
                                }

                                Row {
                                    IconButton(
                                        onClick = {
                                            renamingTake = take
                                            renameDraft = take.title
                                        }
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Edit,
                                            contentDescription = "Rename Take",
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

                            // Action Chips: Post-Take Re-Tune | Overdub Ad-Lib Layer | Export Formats
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                if (take.hasNonDestructiveStem) {
                                    ActionChipPill(
                                        label = "EDIT VOCALS",
                                        active = false,
                                        accentYellow = false,
                                        icon = Icons.Default.Edit,
                                        onClick = { onEdit(take) }
                                    )
                                    ActionChipPill(
                                        label = if (isPlayingDry) "STOP DRY" else "PLAY DRY",
                                        active = isPlayingDry,
                                        accentYellow = true,
                                        icon = if (isPlayingDry) Icons.Default.Pause else Icons.Default.PlayArrow,
                                        onClick = { onTogglePlayDry(take) }
                                    )
                                    ActionChipPill(
                                        label = if (isExpanded) "CLOSE STYLES" else if (isProMode) "POST RE-TUNE" else "SWITCH STYLE",
                                        active = isExpanded,
                                        accentYellow = false,
                                        icon = Icons.Default.AutoFixHigh,
                                        onClick = {
                                            if (isExpanded) {
                                                expandedRemixId = null
                                            } else {
                                                expandedRemixId = take.id
                                                retuneCleanDenoise = take.offlineCleanDenoise
                                            }
                                        }
                                    )
                                }

                                if (isProMode) {
                                    ActionChipPill(
                                        label = if (isOverdub) "OVERDUB ACTIVE" else "OVERDUB AD-LIB",
                                        active = isOverdub,
                                        accentYellow = true,
                                        icon = Icons.Default.Layers,
                                        onClick = { onToggleOverdubLayer(take) }
                                    )

                                    ActionChipPill(
                                        label = "CLONE A/B",
                                        active = false,
                                        accentYellow = false,
                                        icon = Icons.Default.ContentCopy,
                                        onClick = { onDuplicateTake(take) }
                                    )

                                    ActionChipPill(
                                        label = "LOAD CHAIN",
                                        active = false,
                                        accentYellow = true,
                                        icon = Icons.Default.AutoFixHigh,
                                        onClick = { onLoadChainToStudio(take) }
                                    )
                                }

                                ActionChipPill(
                                    label = if (isProMode) "NEON .MP4" else "SHARE VIDEO",
                                    active = false,
                                    accentYellow = true,
                                    icon = Icons.Default.Movie,
                                    onClick = { onExportTake(take, ExportFormat.NEON_VIDEO_MP4) }
                                )

                                ActionChipPill(
                                    label = if (isProMode) "AAC .M4A" else "SHARE AUDIO",
                                    active = false,
                                    accentYellow = false,
                                    icon = Icons.Default.Share,
                                    onClick = { onExportTake(take, ExportFormat.M4A_AAC) }
                                )

                                if (isProMode) {
                                    ActionChipPill(
                                        label = "WAV",
                                        active = false,
                                        accentYellow = false,
                                        icon = Icons.Default.Share,
                                        onClick = { onExportTake(take, ExportFormat.WAV_16) }
                                    )

                                    if (take.hasNonDestructiveStem) {
                                        ActionChipPill(
                                            label = "MIDI .MID",
                                            active = false,
                                            accentYellow = true,
                                            icon = Icons.Default.MusicNote,
                                            onClick = { onExportTake(take, ExportFormat.VOCAL_MIDI_MID) }
                                        )
                                        ActionChipPill(
                                            label = "24-BIT STEM",
                                            active = false,
                                            accentYellow = false,
                                            icon = Icons.Default.Share,
                                            onClick = { onExportTake(take, ExportFormat.WAV_24_STEM) }
                                        )
                                        ActionChipPill(
                                            label = "STEMS .ZIP",
                                            active = false,
                                            accentYellow = true,
                                            icon = Icons.Default.Share,
                                            onClick = { onExportTake(take, ExportFormat.STEM_BUNDLE_ZIP) }
                                        )
                                    }
                                }
                            }

                            // Non-Destructive Post-Take Preset Switcher Strip
                            if (isExpanded && take.hasNonDestructiveStem) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(ChuneBlack)
                                        .padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = "RE-RENDER VOCAL STEM:",
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = ChuneCyberYellow
                                    )
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(if (retuneUseStudioKey) ChuneYellowGlow else ChuneCarbonSurface)
                                                .border(
                                                    1.dp,
                                                    if (retuneUseStudioKey) ChuneCyberYellow else ChuneCardBorder,
                                                    RoundedCornerShape(8.dp)
                                                )
                                                .clickable { retuneUseStudioKey = !retuneUseStudioKey }
                                                .padding(horizontal = 8.dp, vertical = 4.dp)
                                        ) {
                                            Text(
                                                text = if (retuneUseStudioKey) {
                                                    "KEY: STUDIO ($studioKeyLabel)"
                                                } else {
                                                    "KEY: TAKE (${take.keyBadgeLabel})"
                                                },
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = if (retuneUseStudioKey) ChuneCyberYellow else ChuneNeonGreen
                                            )
                                        }
                                        if (hasInstrumentalLoaded) {
                                            Box(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(8.dp))
                                                    .background(if (retuneIncludeBeat) ChuneGreenGlow else ChuneYellowGlow)
                                                    .border(
                                                        1.dp,
                                                        if (retuneIncludeBeat) ChuneNeonGreen else ChuneCyberYellow,
                                                        RoundedCornerShape(8.dp)
                                                    )
                                                    .clickable { retuneIncludeBeat = !retuneIncludeBeat }
                                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                                            ) {
                                                Text(
                                                    text = if (retuneIncludeBeat) "MIX: + BEAT" else "MIX: VOCAL ONLY",
                                                    fontSize = 10.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = if (retuneIncludeBeat) ChuneNeonGreen else ChuneCyberYellow
                                                )
                                            }
                                        }
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(if (retuneCleanDenoise) ChuneGreenGlow else ChuneCarbonSurface)
                                                .border(
                                                    1.dp,
                                                    if (retuneCleanDenoise) ChuneNeonGreen else ChuneCardBorder,
                                                    RoundedCornerShape(8.dp)
                                                )
                                                .clickable { retuneCleanDenoise = !retuneCleanDenoise }
                                                .padding(horizontal = 8.dp, vertical = 4.dp)
                                        ) {
                                            Text(
                                                text = if (retuneCleanDenoise) "NR CLEAN: ON" else "NR CLEAN: OFF",
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = if (retuneCleanDenoise) ChuneNeonGreen else ChuneTextSecondary
                                            )
                                        }
                                    }
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        item(key = "live_studio_chain") {
                                            Box(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .background(ChuneYellowGlow)
                                                    .border(
                                                        1.dp,
                                                        ChuneCyberYellow,
                                                        RoundedCornerShape(10.dp)
                                                    )
                                                    .clickable(enabled = !isProcessing) {
                                                        onRetuneWithLiveChain(
                                                            take,
                                                            retuneUseStudioKey,
                                                            retuneIncludeBeat,
                                                            retuneCleanDenoise
                                                        )
                                                    }
                                                    .padding(horizontal = 11.dp, vertical = 7.dp)
                                            ) {
                                                Text(
                                                    text = "⚡ LIVE STUDIO SLIDERS",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.Bold,
                                                    color = ChuneCyberYellow
                                                )
                                            }
                                        }
                                        items(customPresets, key = { it.id }) { custom ->
                                            val curCustom = take.customPresetLabel == custom.name
                                            Box(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .background(if (curCustom) ChuneCyberYellow else ChuneCarbonSurface)
                                                    .border(
                                                        1.dp,
                                                        if (curCustom) ChuneCyberYellow else ChuneCardBorder,
                                                        RoundedCornerShape(10.dp)
                                                    )
                                                    .clickable(enabled = !isProcessing) {
                                                        onRetuneWithCustomPreset(
                                                            take,
                                                            custom,
                                                            retuneUseStudioKey,
                                                            retuneIncludeBeat,
                                                            retuneCleanDenoise
                                                        )
                                                    }
                                                    .padding(horizontal = 10.dp, vertical = 7.dp)
                                            ) {
                                                Text(
                                                    text = "★ ${custom.name}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.Bold,
                                                    color = if (curCustom) ChuneBlack else ChuneCyberYellow
                                                )
                                            }
                                        }
                                        items(BuiltInPresets.all, key = { it.nativeOrdinal }) { p ->
                                            val cur = take.customPresetLabel == null && p.nativeOrdinal == take.presetOrdinal
                                            Box(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .background(if (cur) ChuneNeonGreen else ChuneCarbonSurface)
                                                    .border(
                                                        1.dp,
                                                        if (cur) ChuneNeonGreen else ChuneCardBorder,
                                                        RoundedCornerShape(10.dp)
                                                    )
                                                    .clickable(enabled = !isProcessing) {
                                                        onRetuneWithPreset(
                                                            take,
                                                            p,
                                                            retuneUseStudioKey,
                                                            retuneIncludeBeat,
                                                            retuneCleanDenoise
                                                        )
                                                    }
                                                    .padding(horizontal = 10.dp, vertical = 7.dp)
                                            ) {
                                                Text(
                                                    text = p.title,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.Bold,
                                                    color = if (cur) ChuneBlack else ChuneTextPrimary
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
        }

        val targetRename = renamingTake
        if (targetRename != null) {
            AlertDialog(
                onDismissRequest = { renamingTake = null },
                containerColor = ChuneCarbonSurface,
                title = {
                    Text(
                        text = "Rename Vocal Take",
                        style = MaterialTheme.typography.titleMedium,
                        color = ChuneNeonGreen
                    )
                },
                text = {
                    OutlinedTextField(
                        value = renameDraft,
                        onValueChange = { renameDraft = it.take(34) },
                        singleLine = true,
                        label = { Text("Take Title", color = ChuneTextSecondary) },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = ChuneNeonGreen,
                            unfocusedBorderColor = ChuneCardBorder,
                            focusedTextColor = ChuneTextPrimary,
                            unfocusedTextColor = ChuneTextPrimary,
                            cursorColor = ChuneNeonGreen
                        )
                    )
                },
                confirmButton = {
                    Button(
                        onClick = {
                            onRename(targetRename, renameDraft)
                            renamingTake = null
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ChuneNeonGreen,
                            contentColor = ChuneBlack
                        )
                    ) {
                        Text("RENAME", fontWeight = FontWeight.Bold)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { renamingTake = null }) {
                        Text("CANCEL", color = ChuneTextSecondary)
                    }
                }
            )
        }
    }
}

@Composable
private fun ActionChipPill(
    label: String,
    active: Boolean,
    accentYellow: Boolean,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit
) {
    val accent = if (accentYellow) ChuneCyberYellow else ChuneNeonGreen
    val bg = when {
        active && accentYellow -> ChuneYellowGlow
        active -> ChuneGreenGlow
        else -> ChuneBlack
    }
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(bg)
            .border(1.dp, if (active) accent else ChuneCardBorder, RoundedCornerShape(10.dp))
            .clickable { onClick() }
            .padding(horizontal = 9.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = accent,
            modifier = Modifier.size(13.dp)
        )
        Spacer(Modifier.width(5.dp))
        Text(
            text = label,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            color = if (active) accent else ChuneTextPrimary
        )
    }
}
