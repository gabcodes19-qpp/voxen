package app.voxen.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.voxen.PauseIcon
import app.voxen.audio.AudioIO
import app.voxen.data.Store
import app.voxen.engine.EngineId
import app.voxen.ui.GroupRow
import app.voxen.ui.GroupedSection
import app.voxen.ui.HorizontalDividerRow
import app.voxen.ui.LargeTitle
import app.voxen.ui.formatDuration
import app.voxen.ui.vox
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun LibraryScreen() {
    val context = LocalContext.current
    val p = vox()
    var items by remember { mutableStateOf(Store.conversions(context)) }
    fun refresh() { items = Store.conversions(context) }

    var playingId by remember { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf<app.voxen.data.ConversionItem?>(null) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp).padding(top = 16.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        LargeTitle("Library")

        GroupedSection(title = "Conversions (${items.size})") {
            if (items.isEmpty()) {
                Text(
                    "Nothing here yet.\nConversions you make appear here — play them, save them, share them.",
                    Modifier.padding(16.dp), color = p.textMuted, fontSize = 14.sp, lineHeight = 20.sp,
                )
            }
            items.forEachIndexed { index, item ->
                if (index > 0) HorizontalDividerRow()
                val file = Store.conversionFile(context, item)
                GroupRow(
                    title = item.name,
                    subtitle = "${item.voiceName} · ${EngineId.entries.firstOrNull { it.id == item.engineId }?.label ?: item.engineId} · " +
                        formatDuration(item.durationMs) + " · " +
                        SimpleDateFormat("MMM d", Locale.getDefault()).format(Date(item.createdMs)),
                    onClick = {
                        if (file.isFile) {
                            playingId = if (AudioIO.Preview.toggle(context, file)) item.id else null
                        }
                    },
                ) {
                    IconButton(onClick = {
                        if (file.isFile) {
                            playingId = if (AudioIO.Preview.toggle(context, file)) item.id else null
                        }
                    }) {
                        Icon(if (playingId == item.id) PauseIcon else Icons.Default.PlayArrow, null, tint = p.accent)
                    }
                    IconButton(onClick = {
                        runCatching { AudioIO.saveToMusic(context, file, "Voxen ${item.name}.wav") }
                    }) {
                        Icon(app.voxen.DownloadIcon, "Save to Music", tint = p.textMuted)
                    }
                    IconButton(onClick = {
                        val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                            type = "audio/wav"
                            putExtra(android.content.Intent.EXTRA_STREAM, AudioIO.shareUri(context, file))
                            addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        context.startActivity(android.content.Intent.createChooser(send, "Share"))
                    }) {
                        Icon(Icons.Default.Share, "Share", tint = p.textMuted)
                    }
                    IconButton(onClick = { deleting = item }) {
                        Icon(Icons.Default.Delete, "Delete", tint = p.danger)
                    }
                }
            }
        }
    }

    deleting?.let { item ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete \"${item.name}\"?") },
            text = { Text("The converted audio will be removed.") },
            confirmButton = {
                TextButton(onClick = {
                    AudioIO.Preview.stop()
                    Store.removeConversion(context, item)
                    deleting = null
                    refresh()
                }) { Text("Delete", color = p.danger) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } },
        )
    }
}
