package app.voxen.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.voxen.MicIcon
import app.voxen.PauseIcon
import app.voxen.RecBus
import app.voxen.audio.AudioIO
import app.voxen.audio.Recorder
import app.voxen.data.Store
import app.voxen.data.VoiceProfile
import app.voxen.ui.GroupRow
import app.voxen.ui.GroupedSection
import app.voxen.ui.HorizontalDividerRow
import app.voxen.ui.LargeTitle
import app.voxen.ui.LiveWaveform
import app.voxen.ui.ProgressRing
import app.voxen.ui.RecDot
import app.voxen.ui.VoxGradientButton
import app.voxen.ui.formatDuration
import app.voxen.ui.vox
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val RECORD_SECONDS = 10
private const val WAVE_SLOTS = 44

@Composable
fun VoicesScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val p = vox()
    val haptic = LocalHapticFeedback.current

    var voices by remember { mutableStateOf(Store.voices(context)) }
    fun refresh() { voices = Store.voices(context) }

    // Recording state.
    var recording by remember { mutableStateOf(false) }
    var recordedMs by remember { mutableStateOf(0) }
    var level by remember { mutableStateOf(0f) }
    val waveLevels = remember { mutableStateListOf<Float>() }
    var recordJob by remember { mutableStateOf<Job?>(null) }
    var pendingSamples by remember { mutableStateOf<FloatArray?>(null) }
    var namingSamples by remember { mutableStateOf(false) }
    var recordError by remember { mutableStateOf<String?>(null) }
    var previewPlaying by remember { mutableStateOf(false) }
    var previewFile by remember { mutableStateOf<File?>(null) }

    var renaming by remember { mutableStateOf<VoiceProfile?>(null) }
    var newName by remember { mutableStateOf("") }
    var deleting by remember { mutableStateOf<VoiceProfile?>(null) }
    var importBusy by remember { mutableStateOf(false) }

    fun finishRecordingUI() {
        recording = false
        RecBus.stop()
        AudioIO.Preview.stop()
        previewPlaying = false
    }

    fun stopAll() {
        recordJob?.cancel()
        recordJob = null
        finishRecordingUI()
    }

    fun beginRecording() {
        stopAll()
        recordError = null
        waveLevels.clear()
        recordedMs = 0
        level = 0f
        recording = true
        RecBus.start()
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        recordJob = scope.launch {
            try {
                // AudioRecord.read blocks, so the capture loop runs on IO. Compose
                // snapshot state is safe to write from other threads, which keeps
                // the ring/waveform moving while the mic fills the buffer.
                val samples = withContext(Dispatchers.IO) {
                    Recorder.record(RECORD_SECONDS) { lvl, ms ->
                        level = lvl
                        recordedMs = ms
                        RecBus.update(lvl, ms)
                        waveLevels.add(lvl)
                        while (waveLevels.size > WAVE_SLOTS) waveLevels.removeAt(0)
                    }
                }
                pendingSamples = samples
                previewFile = null
                namingSamples = true
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Recorder.RecordingException) {
                recordError = e.message
            } catch (e: Exception) {
                recordError = e.message ?: "Recording failed"
            } finally {
                finishRecordingUI()
            }
        }
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) beginRecording()
        else recordError = "Voxen needs microphone access to record your voice. Enable it in Android Settings → Apps → Voxen → Permissions."
    }

    fun requestRecord() {
        if (recording) return
        val granted = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (granted) beginRecording() else permission.launch(Manifest.permission.RECORD_AUDIO)
    }

    val importAudio = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            importBusy = true
            scope.launch {
                try {
                    val decoded = withContext(Dispatchers.IO) { AudioIO.decodeToMono(context, uri, Recorder.RATE) }
                    if (decoded.size < Recorder.RATE * 3) {
                        recordError = "That clip is too short — use at least 3 seconds of clear speech."
                        return@launch
                    }
                    val trimmed = if (decoded.size > Recorder.RATE * RECORD_SECONDS) {
                        decoded.copyOf(Recorder.RATE * RECORD_SECONDS)
                    } else decoded
                    pendingSamples = trimmed
                    previewFile = null
                    namingSamples = true
                } catch (e: Exception) {
                    recordError = "Couldn't read that audio file."
                } finally {
                    importBusy = false
                }
            }
        }
    }

    fun previewPending() {
        val samples = pendingSamples ?: return
        val file = previewFile ?: run {
            val f = File(context.cacheDir, "voice-preview.wav")
            AudioIO.writeWav(f, samples, Recorder.RATE)
            previewFile = f
            f
        }
        previewPlaying = AudioIO.Preview.toggle(context, file) { previewPlaying = false }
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
            previewFile = null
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
            Text(
                "Your voice, captured in ${RECORD_SECONDS} seconds. Everything stays on this phone.",
                color = p.textMuted, fontSize = 14.sp, lineHeight = 20.sp,
            )

            // Hero: the record action.
            GroupedSection {
                Column(
                    Modifier.fillMaxWidth().padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        Modifier.size(76.dp)
                            .background(
                                androidx.compose.ui.graphics.Brush.linearGradient(
                                    listOf(Color(0xFF0A84FF), Color(0xFF5E5CE6)),
                                ),
                                CircleShape,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(MicIcon, null, Modifier.size(34.dp), tint = Color.White)
                    }
                    Spacer(Modifier.height(12.dp))
                    Text("Record ${RECORD_SECONDS} seconds", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = p.text)
                    Text(
                        "Speak naturally — a few sentences is perfect.",
                        fontSize = 13.sp, color = p.textMuted, textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(14.dp))
                    VoxGradientButton("Start recording", onClick = { requestRecord() })
                }
            }

            GroupedSection(title = "Or") {
                GroupRow(
                    title = "Import audio instead",
                    subtitle = "Use the first ${RECORD_SECONDS}s of an existing clip",
                    icon = app.voxen.NoteIcon,
                    onClick = { if (!recording && !importBusy) importAudio.launch(arrayOf("audio/*")) },
                )
                if (importBusy) {
                    Row(
                        Modifier.fillMaxWidth().padding(16.dp),
                        horizontalArrangement = Arrangement.Center,
                    ) { CircularProgressIndicator() }
                }
            }

            GroupedSection(title = "My voices (${voices.size})") {
                if (voices.isEmpty()) {
                    Column(
                        Modifier.fillMaxWidth().padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(app.voxen.WaveIcon, null, Modifier.size(28.dp), tint = p.textMuted)
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "No voices yet — record one to get started.",
                            color = p.textMuted, fontSize = 14.sp,
                        )
                    }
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

        // ---- Live recording overlay ----
        if (recording) {
            val pulse by rememberInfiniteTransition(label = "pulse").animateFloat(
                initialValue = 0.35f, targetValue = 1f,
                animationSpec = infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "pulseA",
            )
            Box(
                Modifier.fillMaxSize().background(p.background.copy(alpha = 0.97f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) {},
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                    modifier = Modifier.padding(horizontal = 32.dp).fillMaxWidth(),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        RecDot(Modifier.size(10.dp))
                        Text("REC", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = p.danger, letterSpacing = 2.sp)
                    }
                    Box(contentAlignment = Alignment.Center) {
                        ProgressRing(recordedMs / (RECORD_SECONDS * 1000f), Modifier.size(210.dp), stroke = 10f)
                        Box(
                            Modifier.size(150.dp)
                                .graphicsLayer { scaleX = 1f + level * 0.14f; scaleY = 1f + level * 0.14f }
                                .background(p.danger.copy(alpha = 0.12f + 0.18f * level), CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(MicIcon, null, Modifier.size(60.dp), tint = p.danger.copy(alpha = pulse))
                        }
                    }
                    Text(
                        "%.1f s".format(recordedMs / 1000f) + " / ${RECORD_SECONDS} s",
                        fontSize = 24.sp, fontWeight = FontWeight.SemiBold, color = p.text,
                    )
                    LiveWaveform(
                        waveLevels.toList(),
                        Modifier.fillMaxWidth().height(56.dp),
                        color = p.danger,
                    )
                    Text(
                        "Say a few sentences — keep it animated.",
                        fontSize = 13.sp, color = p.textMuted, textAlign = TextAlign.Center,
                    )
                    TextButton(onClick = { stopAll() }) { Text("Cancel", color = p.textMuted) }
                }
            }
        }
    }

    // ---- Name the new voice ----
    if (namingSamples) {
        var name by remember { mutableStateOf("My voice") }
        AlertDialog(
            onDismissRequest = { namingSamples = false; pendingSamples = null; AudioIO.Preview.stop(); previewPlaying = false },
            title = { Text("Name this voice") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true)
                    Row(
                        Modifier.fillMaxWidth().clickable {
                            previewPending()
                        }.padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(if (previewPlaying) PauseIcon else Icons.Default.PlayArrow, null, tint = p.accent)
                        Text(if (previewPlaying) "Pause" else "Listen before saving", color = p.accent, fontSize = 14.sp)
                    }
                }
            },
            confirmButton = { TextButton(onClick = { saveVoice(name) }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { namingSamples = false; pendingSamples = null; AudioIO.Preview.stop(); previewPlaying = false }) { Text("Cancel") } },
        )
    }

    // ---- Errors ----
    recordError?.let { msg ->
        AlertDialog(
            onDismissRequest = { recordError = null },
            title = { Text("Recording") },
            text = { Text(msg) },
            confirmButton = { TextButton(onClick = { recordError = null }) { Text("OK") } },
        )
    }

    // ---- Rename ----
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

    // ---- Delete ----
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
