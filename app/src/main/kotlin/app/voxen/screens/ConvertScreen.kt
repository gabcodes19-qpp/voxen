package app.voxen.screens

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.voxen.PauseIcon
import app.voxen.audio.AudioIO
import app.voxen.data.ConversionItem
import app.voxen.data.ModelManager
import app.voxen.data.Prefs
import app.voxen.data.Store
import app.voxen.data.Update
import app.voxen.engine.EngineId
import app.voxen.engine.KnnVcEngine
import app.voxen.engine.OpenVoiceEngine
import app.voxen.engine.VoxenEngine
import app.voxen.ui.GroupRow
import app.voxen.ui.GroupedSection
import app.voxen.ui.LargeTitle
import app.voxen.ui.ProgressRing
import app.voxen.ui.VoxButton
import app.voxen.ui.formatDuration
import app.voxen.ui.vox
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun queryDisplayName(context: Context, uri: Uri): String =
    runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull() ?: "audio"

@Composable
fun ConvertScreen(onGoVoices: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val p = vox()

    var voices by remember { mutableStateOf(Store.voices(context)) }
    var selectedVoiceId by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        voices = Store.voices(context)
        if (selectedVoiceId == null || voices.none { it.id == selectedVoiceId }) {
            selectedVoiceId = voices.firstOrNull()?.id
        }
    }
    val voice = voices.firstOrNull { it.id == selectedVoiceId }

    var sourceUri by remember { mutableStateOf<Uri?>(null) }
    var sourceName by remember { mutableStateOf("") }

    var busy by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf(0f) }
    var progressLabel by remember { mutableStateOf("") }
    var result by remember { mutableStateOf<ConversionItem?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var playingConverted by remember { mutableStateOf(false) }
    var playingOriginal by remember { mutableStateOf(false) }
    var convertJob by remember { mutableStateOf<Job?>(null) }
    var originalTemp by remember { mutableStateOf<File?>(null) }

    val pickSource = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            sourceUri = uri
            sourceName = queryDisplayName(context, uri)
            result = null
            originalTemp = null
        }
    }

    fun stopPreviews() {
        AudioIO.Preview.stop()
        playingConverted = false
        playingOriginal = false
    }

    fun startConversion() {
        val v = voice ?: return
        val uri = sourceUri ?: return
        stopPreviews()
        convertJob = scope.launch {
            try {
                busy = true
                progress = 0f
                progressLabel = "Preparing"
                val engineId = Prefs.engine
                val quality = Prefs.quality
                if (!ModelManager.isReady(context, engineId, quality)) {
                    progressLabel = "Downloading models"
                    val manifest = ModelManager.fetchManifest()
                        ?: throw Exception("Couldn't reach the model feed. Check your connection.")
                    ModelManager.download(context, engineId, quality, manifest) { i, n, done, total ->
                        progress = ((i - 1).toFloat() + if (total > 0) done.toFloat() / total else 0f) / n
                    }
                }
                progressLabel = "Loading engine"
                val out = withContext(Dispatchers.Default) {
                    val engine: VoxenEngine = when (engineId) {
                        EngineId.KNN_VC -> KnnVcEngine(context, quality)
                        EngineId.OPENVOICE -> OpenVoiceEngine(context, quality)
                    }
                    try {
                        val ref = AudioIO.readWav(Store.voiceFile(context, v)).first
                        progressLabel = "Reading audio"
                        val src = AudioIO.decodeToMono(context, uri, engineId.sampleRate)
                        val capped = if (src.size > engineId.sampleRate * 600) {
                            src.copyOf(engineId.sampleRate * 600) // cap at 10 minutes
                        } else src
                        progressLabel = "Converting with ${engineId.label}"
                        engine.convert(capped, ref, Prefs.k) { progress = it }
                    } finally {
                        (engine as? KnnVcEngine)?.close()
                        (engine as? OpenVoiceEngine)?.close()
                    }
                }
                AudioIO.normalizePeak(out)
                progressLabel = "Saving"
                val file = File(Store.conversionsDir(context), "${Store.newId()}.wav")
                AudioIO.writeWav(file, out, engineId.sampleRate)
                val item = ConversionItem(
                    id = Store.newId(),
                    name = sourceName.substringBeforeLast('.'),
                    createdMs = System.currentTimeMillis(),
                    voiceName = v.name,
                    engineId = engineId.id,
                    sourceName = sourceName,
                    durationMs = out.size * 1000L / engineId.sampleRate,
                    file = file.name,
                )
                Store.addConversion(context, item)
                result = item
                progress = 1f
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: "Something went wrong"
            } finally {
                busy = false
            }
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp).padding(top = 16.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        LargeTitle("Convert")

        // Step 1 — the voice to clone into.
        GroupedSection(title = "1 · My voice") {
            if (voice == null) {
                GroupRow(
                    title = "No voice yet",
                    subtitle = "Record 10 seconds of you to get started",
                    icon = app.voxen.MicIcon,
                )
                Box(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    VoxButton("Record a voice", onClick = onGoVoices)
                }
            } else {
                GroupRow(
                    title = voice.name,
                    subtitle = "Voice profile · ${formatDuration(voice.durationMs)}",
                    icon = app.voxen.WaveIcon,
                    onClick = onGoVoices,
                ) {
                    Text("Change", color = p.accent, fontSize = 15.sp)
                }
            }
        }

        // Step 2 — the audio to re-voice.
        GroupedSection(title = "2 · Audio to convert") {
            GroupRow(
                title = if (sourceUri == null) "Attach an audio file" else sourceName,
                subtitle = if (sourceUri == null) "mp3, m4a, wav — up to 10 minutes" else "Tap to choose a different file",
                icon = app.voxen.NoteIcon,
                onClick = { pickSource.launch(arrayOf("audio/*")) },
            )
        }

        // Engine choice.
        GroupedSection(title = "Engine") {
            EngineId.entries.forEach { e ->
                GroupRow(
                    title = e.label,
                    subtitle = e.description,
                    onClick = { if (!busy) Prefs.engine = e.also { Prefs.save(context) } },
                ) {
                    if (Prefs.engine == e) {
                        Icon(Icons.Default.Check, null, tint = p.accent)
                    }
                }
            }
        }

        // Go.
        if (busy) {
            GroupedSection {
                Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(contentAlignment = Alignment.Center) {
                        ProgressRing(progress.takeIf { it > 0f }, Modifier.size(84.dp))
                        Text("${(progress * 100).toInt()}%", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = p.text)
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(progressLabel, color = p.textMuted, fontSize = 14.sp, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(10.dp))
                    VoxButton("Cancel", primary = false) {
                        convertJob?.cancel()
                    }
                }
            }
        } else {
            VoxButton(
                text = "Make it sound like ${voice?.name ?: "me"}",
                enabled = voice != null && sourceUri != null,
                onClick = { startConversion() },
            )
        }

        // Result.
        result?.let { item ->
            val resultFile = Store.conversionFile(context, item)
            GroupedSection(title = "Done — tap to compare") {
                GroupRow(
                    title = "Original",
                    subtitle = item.sourceName,
                    onClick = {
                        stopPreviews()
                        val f = originalTemp ?: run {
                            val f2 = File(context.cacheDir, "original-preview.wav")
                            runCatching {
                                val decoded = AudioIO.decodeToMono(context, sourceUri!!, EngineId.entries.first { it.id == item.engineId }.sampleRate)
                                AudioIO.writeWav(f2, decoded, EngineId.entries.first { it.id == item.engineId }.sampleRate)
                                f2
                            }.getOrNull()
                            originalTemp = f2
                            f2
                        }
                        if (f != null && f.isFile) playingOriginal = AudioIO.Preview.toggle(context, f)
                    },
                ) {
                    Icon(if (playingOriginal) PauseIcon else Icons.Default.PlayArrow, null, tint = p.accent)
                }
                HorizontalDividerRow()
                GroupRow(
                    title = "Converted",
                    subtitle = "${item.voiceName} · ${item.engineId} · ${formatDuration(item.durationMs)}",
                    onClick = {
                        stopPreviews()
                        playingConverted = AudioIO.Preview.toggle(context, resultFile)
                    },
                ) {
                    Icon(if (playingConverted) PauseIcon else Icons.Default.PlayArrow, null, tint = p.success)
                }
                HorizontalDividerRow()
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    VoxButton("Save to Music", primary = true, onClick = {
                        runCatching { AudioIO.saveToMusic(context, resultFile, "Voxen ${item.name}.wav") }
                    }, modifier = Modifier.weight(1f))
                    VoxButton("Share", primary = false, onClick = {
                        val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                            type = "audio/wav"
                            putExtra(android.content.Intent.EXTRA_STREAM, AudioIO.shareUri(context, resultFile))
                            addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        context.startActivity(android.content.Intent.createChooser(send, "Share conversion"))
                    }, modifier = Modifier.weight(1f))
                }
            }
        }

        error?.let { msg ->
            AlertDialog(
                onDismissRequest = { error = null },
                title = { Text("Couldn't convert") },
                text = { Text(msg) },
                confirmButton = { TextButton(onClick = { error = null }) { Text("OK") } },
            )
        }
    }
}

@Composable
fun HorizontalDividerRow() {
    Box(
        Modifier.padding(start = 58.dp).fillMaxWidth().height(1.dp)
            .background(vox().border)
    )
}
