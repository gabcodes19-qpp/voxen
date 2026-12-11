package app.voxen.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.voxen.MicIcon
import app.voxen.audio.AudioIO
import app.voxen.audio.Recorder
import app.voxen.data.Store
import app.voxen.data.VoiceProfile
import app.voxen.ui.GroupRow
import app.voxen.ui.GroupedSection
import app.voxen.ui.LargeTitle
import app.voxen.ui.ProgressRing
import app.voxen.ui.VoxButton
import app.voxen.ui.formatDuration
import app.voxen.ui.vox
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val RECORD_SECONDS = 10

@Composable
fun VoicesScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val p = vox()

    var voices by remember { mutableStateOf(Store.voices(context)) }
    fun refresh() { voices = Store.voices(context) }

    // Recording state.
    var recording by remember { mutableStateOf(false) }
    var recordedMs by remember { mutableStateOf(0) }
    var level by remember { mutableStateOf(0f) }
    var recordJob by remember { mutableStateOf<Job?>(null) }
    var pendingSamples by remember { mutableStateOf<FloatArray?>(null) }
    var namingSamples by remember { mutableStateOf(false) }

    var renaming by remember { mutableStateOf<VoiceProfile?>(null) }
    var newName by remember { mutableStateOf("") }
    var deleting by remember { mutableStateOf<VoiceProfile?>(null) }
    var importBusy by remember { mutableStateOf(false) }

    fun stopAll() {
        recordJob?.cancel()
        recordJob = null
        recording = false
    }

    fun beginRecording() {
        stopAll()
        recording = true
        recordedMs = 0
        level = 0f
        recordJob = scope.launch {
            try {
                val samples = Recorder.record(RECORD_SECONDS) { lvl, ms ->
                    level = lvl
                    recordedMs = ms
                }
                pendingSamples = samples
                recording = false
                namingSamples = true
            } catch (e: Exception) {
                recording = false
            }
        }
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) beginRecording()
    }

    fun requestRecord() {
        val granted = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (granted) beginRecording() else permission.launch(Manifest.permission.RECORD_AUDIO)
    }

    val importAudio = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            importBusy = true
            scope.launch {
                try {
                    val decoded = withContext(Dispatchers.IO) { AudioIO.decodeToMono(context, uri, Recorder.RATE) }
                    val trimmed = if (decoded.size > Recorder.RATE * RECORD_SECONDS) {
                        decoded.copyOf(Recorder.RATE * RECORD_SECONDS)
                    } else decoded
                    if (trimmed.size < Recorder.RATE * 3) {
                        importBusy = false
                        return@launch
                    }
                    pendingSamples = trimmed
                    namingSamples = true
                } catch (e: Exception) {
                    // ignore malformed files
                } finally {
                    importBusy = false
                }
            }
        }
    }

    fun saveVoice(name: String) {
        val samples = pendingSamples ?: return
        scope.launch {
            val id = Store.newId()
            val file = File(Store.voicesDir(context), "$id.wav")
            withContext(Dispatchers.IO) { AudioIO.writeWav(file, samples, Recorder.RATE) }
            Store.addVoice(
                context,
                VoiceProfile(
                    id = id,
                    name = name.ifBlank { "My voice" },
                    createdMs = System.currentTimeMillis(),
                    durationMs = samples.size * 1000L / Recorder.RATE,
                    file = file.name,
                ),
            )
            pendingSamples = null
            namingSamples = false
            refresh()
        }
    }

    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp).padding(top = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            LargeTitle("Voices")

            GroupedSection(title = "New voice") {
                GroupRow(
                    title = "Record ${RECORD_SECONDS} seconds",
                    subtitle = "Speak naturally — a few sentences is perfect",
                    icon = MicIcon,
                    onClick = { if (!recording && !importBusy) requestRecord() },
                )
                HorizontalDividerRow()
                GroupRow(
                    title = "Import audio instead",
                    subtitle = "Use the first ${RECORD_SECONDS}s of an audio file",
                    icon = app.voxen.NoteIcon,
                    onClick = { if (!recording && !importBusy) importAudio.launch(arrayOf("audio/*")) },
                )
                if (importBusy) {
                    Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                        androidx.compose.material3.CircularProgressIndicator()
                    }
                }
            }

            GroupedSection(title = "My voices (${voices.size})") {
                if (voices.isEmpty()) {
                    Text(
                        "No voices yet.\nRecord ${RECORD_SECONDS} seconds to create your first one.",
                        Modifier.padding(16.dp), color = p.textMuted, fontSize = 14.sp, lineHeight = 20.sp,
                    )
                }
                voices.forEachIndexed { index, v ->
                    if (index > 0) HorizontalDividerRow()
                    GroupRow(
                        title = v.name,
                        subtitle = "${formatDuration(v.durationMs)} · " +
                            SimpleDateFormat("MMM d", Locale.getDefault()).format(Date(v.createdMs)),
                        icon = app.voxen.WaveIcon,
                        onClick = { renaming = v; newName = v.name },
                    ) {
                        IconButton(onClick = { renaming = v; newName = v.name }) {
                            Icon(Icons.Default.Edit, "Rename", tint = p.textMuted)
                        }
                        IconButton(onClick = { deleting = v }) {
                            Icon(Icons.Default.Delete, "Delete", tint = p.danger)
                        }
                    }
                }
            }
        }

        // Recording overlay.
        if (recording) {
            Box(
                Modifier.fillMaxSize().background(p.background.copy(alpha = 0.96f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) {},
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(24.dp)) {
                    Box(contentAlignment = Alignment.Center) {
                        ProgressRing(recordedMs / (RECORD_SECONDS * 1000f), Modifier.size(200.dp), stroke = 10f)
                        Box(
                            Modifier.size(140.dp).background(p.danger.copy(alpha = 0.15f), CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(MicIcon, null, Modifier.size(56.dp), tint = p.danger)
                        }
                    }
                    Text(
                        "%.1f s / ${RECORD_SECONDS} s".format(recordedMs / 1000f),
                        fontSize = 24.sp, fontWeight = FontWeight.SemiBold, color = p.text,
                    )
                    // Level meter.
                    Box(
                        Modifier.size(width = 200.dp, height = 8.dp).background(p.border, CircleShape),
                    ) {
                        Box(
                            Modifier.fillMaxHeight().fillMaxWidth(level.coerceIn(0.02f, 1f))
                                .background(p.accent, CircleShape),
                        )
                    }
                    TextButton(onClick = { stopAll() }) { Text("Cancel", color = p.textMuted) }
                }
            }
        }
    }

    // Name the new voice.
    if (namingSamples) {
        var name by remember { mutableStateOf("My voice") }
        AlertDialog(
            onDismissRequest = { namingSamples = false; pendingSamples = null },
            title = { Text("Name this voice") },
            text = {
                OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true)
            },
            confirmButton = { TextButton(onClick = { saveVoice(name) }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { namingSamples = false; pendingSamples = null }) { Text("Cancel") } },
        )
    }

    // Rename.
    renaming?.let { v ->
        AlertDialog(
            onDismissRequest = { renaming = null },
            title = { Text("Rename voice") },
            text = { OutlinedTextField(value = newName, onValueChange = { newName = it }, singleLine = true) },
            confirmButton = {
                TextButton(onClick = {
                    Store.saveVoices(context, voices.map { if (it.id == v.id) it.copy(name = newName.ifBlank { it.name }) else it })
                    renaming = null
                    refresh()
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { renaming = null }) { Text("Cancel") } },
        )
    }

    // Delete.
    deleting?.let { v ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete \"${v.name}\"?") },
            text = { Text("The recording will be removed from Voxen.") },
            confirmButton = {
                TextButton(onClick = { Store.removeVoice(context, v); deleting = null; refresh() }) { Text("Delete", color = p.danger) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } },
        )
    }
}
