package app.voxen

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.voxen.data.ModelManager
import app.voxen.data.Prefs
import app.voxen.data.Update
import app.voxen.screens.ConvertScreen
import app.voxen.screens.LibraryScreen
import app.voxen.screens.SettingsScreen
import app.voxen.screens.VoicesScreen
import app.voxen.ui.LiveWaveform
import app.voxen.ui.RecDot
import app.voxen.ui.VoxenTheme
import app.voxen.ui.vox
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private enum class Tab(val label: String, val icon: ImageVector) {
    CONVERT("Convert", SwapIcon),
    VOICES("Voices", WaveIcon),
    LIBRARY("Library", NoteIcon),
    SETTINGS("Settings", SettingsIcon),
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Prefs.load(this)
        setContent {
            VoxenTheme {
                VoxenApp()
            }
        }
    }
}

@Composable
private fun VoxenApp() {
    val context = LocalContext.current
    val p = vox()
    var tab by remember { mutableStateOf(Tab.CONVERT) }

    // Update check — same release feed that ships the models.
    var update by remember { mutableStateOf<Update.Latest?>(null) }
    LaunchedEffect(Unit) {
        // Drop the old, broken `_q8` model pack in the background.
        withContext(Dispatchers.IO) { ModelManager.purgeLegacy(context) }
        if (System.currentTimeMillis() - Prefs.lastUpdateCheckMs > 12 * 3600 * 1000L) {
            Prefs.lastUpdateCheckMs = System.currentTimeMillis()
            Prefs.save(context)
            val latest = Update.latest()
            if (latest != null && Update.isNewer(latest.tag, BuildConfig.VERSION_NAME)) update = latest
        }
    }

    Column(Modifier.fillMaxSize().background(p.background)) {
        Box(Modifier.weight(1f)) {
            Crossfade(targetState = tab, animationSpec = tween(220), label = "tab") { current ->
                when (current) {
                    Tab.CONVERT -> ConvertScreen(onGoVoices = { tab = Tab.VOICES })
                    Tab.VOICES -> VoicesScreen()
                    Tab.LIBRARY -> LibraryScreen()
                    Tab.SETTINGS -> SettingsScreen()
                }
            }
        }
        // iOS-style bottom tab bar, with an app-wide live work strip.
        val locked = RecBus.isRecording || WorkBus.isConverting
        Column(
            Modifier.fillMaxWidth()
                .background(p.card)
                .windowInsetsPadding(WindowInsets.navigationBars),
        ) {
            if (RecBus.isRecording) {
                Row(
                    Modifier.fillMaxWidth()
                        .background(p.danger.copy(alpha = 0.08f))
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    RecDot(Modifier.size(8.dp))
                    Text(
                        "Recording",
                        color = p.danger, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                        letterSpacing = 0.5.sp,
                    )
                    Text(
                        "%.1f s".format(RecBus.elapsedMs / 1000f),
                        color = p.danger, fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    LiveWaveform(
                        RecBus.recentLevels.toList(),
                        Modifier.weight(1f).height(18.dp),
                        color = p.danger,
                    )
                    Text("Stay here", color = p.textMuted, fontSize = 11.sp)
                }
            } else if (WorkBus.isConverting) {
                Row(
                    Modifier.fillMaxWidth()
                        .background(p.accent.copy(alpha = 0.08f))
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(14.dp),
                        strokeWidth = 2.dp,
                        color = p.accent,
                    )
                    Text(
                        "Converting",
                        color = p.accent, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                    )
                    Text(
                        "${(WorkBus.progress * 100).toInt()}%",
                        color = p.accent, fontSize = 12.sp, fontWeight = FontWeight.Medium,
                    )
                    Box(
                        Modifier.weight(1f).height(4.dp)
                            .background(p.accent.copy(alpha = 0.18f), RoundedCornerShape(2.dp)),
                    ) {
                        Box(
                            Modifier
                                .fillMaxWidth(WorkBus.progress.coerceIn(0.02f, 1f))
                                .fillMaxHeight()
                                .background(p.accent, RoundedCornerShape(2.dp)),
                        )
                    }
                    Text(WorkBus.label, color = p.textMuted, fontSize = 11.sp)
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 6.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                Tab.entries.forEach { t ->
                    val selected = tab == t
                    val tint = if (selected) p.accent else p.textMuted
                    Column(
                        Modifier
                            .weight(1f)
                            .clickable(enabled = !locked) { tab = t }
                            .padding(vertical = 2.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Box(
                            Modifier
                                .background(
                                    if (selected) p.accent.copy(alpha = 0.13f) else androidx.compose.ui.graphics.Color.Transparent,
                                    RoundedCornerShape(10.dp),
                                )
                                .padding(horizontal = 12.dp, vertical = 2.dp),
                        ) {
                            Icon(
                                t.icon, t.label,
                                Modifier.size(23.dp),
                                tint = tint,
                            )
                        }
                        Text(
                            t.label,
                            fontSize = 10.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            color = tint,
                        )
                    }
                }
            }
        }
    }

    update?.let { u ->
        AlertDialog(
            onDismissRequest = { update = null },
            title = { Text("Voxen ${u.tag} is out") },
            text = { Text("A new version is available on GitHub. Open the releases page to download it.") },
            confirmButton = {
                TextButton(onClick = {
                    context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(u.url)))
                    update = null
                }) { Text("Open Releases") }
            },
            dismissButton = { TextButton(onClick = { update = null }) { Text("Later") } },
        )
    }
}
