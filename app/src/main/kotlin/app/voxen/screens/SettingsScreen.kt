package app.voxen.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.voxen.BuildConfig
import app.voxen.DownloadIcon
import app.voxen.data.ModelManager
import app.voxen.data.Prefs
import app.voxen.data.Update
import app.voxen.engine.EngineId
import app.voxen.engine.Quality
import app.voxen.ui.GroupRow
import app.voxen.ui.GroupedSection
import app.voxen.ui.HorizontalDividerRow
import app.voxen.ui.LargeTitle
import app.voxen.ui.VoxButton
import app.voxen.ui.vox
import kotlinx.coroutines.launch

private fun fmtBytes(bytes: Long): String = when {
    bytes >= 1 shl 30 -> "%.1f GB".format(bytes.toDouble() / (1 shl 30))
    bytes >= 1 shl 20 -> "%.0f MB".format(bytes.toDouble() / (1 shl 20))
    else -> "%.0f KB".format(bytes.toDouble() / (1 shl 10))
}

@Composable
fun SettingsScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val p = vox()

    // Model state: manifest + per-engine readiness, reloaded after downloads.
    var manifest by remember { mutableStateOf<ModelManager.Manifest?>(null) }
    var readyTick by remember { mutableStateOf(0) }
    var downloadingEngine by remember { mutableStateOf<EngineId?>(null) }
    var downloadProgress by remember { mutableStateOf(0f) }
    var modelError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        if (manifest == null) manifest = ModelManager.fetchManifest()
    }

    fun missingBytes(engine: EngineId, quality: Quality): Long {
        val m = manifest ?: return 0L
        return ModelManager.filesFor(engine, quality)
            .filterNot { ModelManager.file(context, engine, quality, it).isFile }
            .sumOf { m.files["${engine.id}/$it"]?.size ?: 0L }
    }

    var updateInfo by remember { mutableStateOf<String?>(null) }
    var checkingUpdate by remember { mutableStateOf(false) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp).padding(top = 16.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        LargeTitle("Settings")

        // ---- Engines ----
        GroupedSection(title = "Default engine") {
            EngineId.entries.forEachIndexed { index, e ->
                if (index > 0) HorizontalDividerRow()
                val ready = readyTick >= 0 && ModelManager.isReady(context, e, Prefs.quality)
                GroupRow(
                    title = e.label,
                    subtitle = e.description + if (ready) "" else " · models not downloaded yet",
                    onClick = { Prefs.engine = e; Prefs.save(context) },
                ) {
                    if (Prefs.engine == e) Icon(Icons.Default.Check, null, tint = p.accent)
                }
            }
        }

        // ---- Models ----
        GroupedSection(title = "Voice models (downloaded once, runs offline)") {
            EngineId.entries.forEachIndexed { index, e ->
                if (index > 0) HorizontalDividerRow()
                val missing = missingBytes(e, Prefs.quality)
                val ready = ModelManager.isReady(context, e, Prefs.quality)
                if (downloadingEngine == e) {
                    Column(Modifier.fillMaxWidth().padding(16.dp)) {
                        Text("Downloading ${e.label}… ${(downloadProgress * 100).toInt()}%",
                            fontSize = 14.sp, color = p.text)
                        Spacer(Modifier.height(8.dp))
                        Box(Modifier.fillMaxWidth().height(6.dp).background(p.border)) {
                            Box(Modifier.fillMaxWidth(downloadProgress).fillMaxHeight().background(p.accent))
                        }
                    }
                } else if (!ready) {
                    GroupRow(
                        title = "${e.label} · ${Prefs.quality.label}",
                        subtitle = if (missing > 0) "${fmtBytes(missing)} to download" else "Tap to download",
                        icon = DownloadIcon,
                        onClick = {
                            if (downloadingEngine == null) {
                                downloadingEngine = e
                                downloadProgress = 0f
                                scope.launch {
                                    try {
                                        val m = manifest ?: ModelManager.fetchManifest() ?: throw Exception("No model feed")
                                        manifest = m
                                        ModelManager.download(context, e, Prefs.quality, m) { i, n, done, total ->
                                            downloadProgress = ((i - 1).toFloat() + if (total > 0) done.toFloat() / total else 0f) / n
                                        }
                                        readyTick++
                                    } catch (e2: Exception) {
                                        modelError = e2.message ?: "Download failed"
                                    } finally {
                                        downloadingEngine = null
                                    }
                                }
                            }
                        },
                    )
                } else {
                    GroupRow(
                        title = "${e.label} · ready",
                        subtitle = "Phone-optimized · nothing to do",
                    ) {
                        Icon(Icons.Default.Check, null, tint = p.success)
                    }
                }
            }
        }

        // ---- Preferences ----
        GroupedSection(title = "kNN-VC settings") {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text("Neighbours (k = ${Prefs.k})", fontSize = 15.sp, color = p.text)
                Text("Higher = smoother, more target voice. Lower = sharper consonants.",
                    fontSize = 12.sp, color = p.textMuted)
                Slider(
                    value = Prefs.k.toFloat(),
                    onValueChange = { Prefs.k = it.toInt().coerceIn(2, 10); Prefs.save(context) },
                    valueRange = 2f..10f,
                    steps = 7,
                )
            }
        }

        // ---- About ----
        GroupedSection(title = "About") {
            GroupRow(title = "Version", subtitle = BuildConfig.VERSION_NAME)
            HorizontalDividerRow()
            GroupRow(title = "Dev · Gab", subtitle = "Made with Voxen — voice cloning, offline") {
                Icon(app.voxen.WaveIcon, null, tint = p.accent)
            }
            HorizontalDividerRow()
            GroupRow(
                title = "Releases",
                subtitle = Update.RELEASES_URL.removePrefix("https://"),
                onClick = {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(Update.RELEASES_URL)))
                },
            )
            HorizontalDividerRow()
            GroupRow(
                title = "Check for updates",
                subtitle = updateInfo ?: "Against github.com/${Update.REPO}",
                onClick = {
                    if (!checkingUpdate) {
                        checkingUpdate = true
                        scope.launch {
                            val latest = Update.latest()
                            updateInfo = when {
                                latest == null -> "Couldn't reach GitHub"
                                Update.isNewer(latest.tag, BuildConfig.VERSION_NAME) ->
                                    "Update available: ${latest.tag} — open Releases to install"
                                else -> "You're up to date (${latest.tag})"
                            }
                            checkingUpdate = false
                        }
                    }
                },
            )
            HorizontalDividerRow()
            GroupRow(
                title = "Credits",
                subtitle = "kNN-VC (MIT) · OpenVoice v2 (MIT) · ONNX exports by voiceclonnx (Apache-2.0) · ONNX Runtime (MIT)",
            )
        }
    }

    modelError?.let { msg ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { modelError = null },
            title = { Text("Download failed") },
            text = { Text(msg) },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = { modelError = null }) { Text("OK") }
            },
        )
    }
}
