package app.voxen

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.AlertDialog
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
import app.voxen.data.Prefs
import app.voxen.data.Update
import app.voxen.screens.ConvertScreen
import app.voxen.screens.LibraryScreen
import app.voxen.screens.SettingsScreen
import app.voxen.screens.VoicesScreen
import app.voxen.ui.VoxenTheme
import app.voxen.ui.vox

private enum class Tab(val label: String, val icon: ImageVector) {
    CONVERT("Convert", SwapIcon),
    VOICES("Voices", WaveIcon),
    LIBRARY("Library", NoteIcon),
    SETTINGS("Settings", androidx.compose.material.icons.Icons.Default.Settings),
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
        if (System.currentTimeMillis() - Prefs.lastUpdateCheckMs > 12 * 3600 * 1000L) {
            Prefs.lastUpdateCheckMs = System.currentTimeMillis()
            Prefs.save(context)
            val latest = Update.latest()
            if (latest != null && Update.isNewer(latest.tag, BuildConfig.VERSION_NAME)) update = latest
        }
    }

    Column(Modifier.fillMaxSize().background(p.background)) {
        Box(Modifier.weight(1f)) {
            when (tab) {
                Tab.CONVERT -> ConvertScreen(onGoVoices = { tab = Tab.VOICES })
                Tab.VOICES -> VoicesScreen()
                Tab.LIBRARY -> LibraryScreen()
                Tab.SETTINGS -> SettingsScreen()
            }
        }
        // iOS-style bottom tab bar.
        Row(
            Modifier.fillMaxWidth()
                .background(p.card)
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            Tab.entries.forEach { t ->
                val selected = tab == t
                Column(
                    Modifier.weight(1f).clickable { tab = t },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Icon(
                        t.icon, t.label,
                        Modifier.size(24.dp),
                        tint = if (selected) p.accent else p.textMuted,
                    )
                    Text(
                        t.label,
                        fontSize = 10.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (selected) p.accent else p.textMuted,
                    )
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
