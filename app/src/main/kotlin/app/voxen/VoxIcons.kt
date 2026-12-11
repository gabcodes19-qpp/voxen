package app.voxen

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/**
 * Material Symbols path data (Apache-2.0, fonts.google.com/icons), wrapped as
 * ImageVectors so we don't need the full icons-extended dependency.
 */
private fun icon(name: String, path: String): ImageVector = ImageVector.Builder(
    name = name,
    defaultWidth = 24.dp,
    defaultHeight = 24.dp,
    viewportWidth = 24f,
    viewportHeight = 24f,
).apply {
    addPath(pathData = PathParser().parsePathString(path).toNodes(), fill = SolidColor(Color.Black))
}.build()

val MicIcon: ImageVector = icon("mic",
    "M12 14c1.66 0 3-1.34 3-3V5c0-1.66-1.34-3-3-3S9 3.34 9 5v6c0 1.66 1.34 3 3 3zm5.91-3c-.49 0-.9.36-.98.85C16.52 14.2 14.47 16 12 16s-4.52-1.8-4.93-4.15c-.08-.49-.49-.85-.98-.85-.61 0-1.09.54-1 1.14.49 3 2.89 5.35 5.91 5.78V20c0 .55.45 1 1 1s1-.45 1-1v-2.08c3.02-.43 5.42-2.78 5.91-5.78.1-.6-.39-1.14-1-1.14z")

val PauseIcon: ImageVector = icon("pause",
    "M6 19h4V5H6v14zm8-14v14h4V5h-4z")

val DownloadIcon: ImageVector = icon("download",
    "M19 9h-4V3H9v6H5l7 7 7-7zM5 18v2h14v-2H5z")

val WaveIcon: ImageVector = icon("graphic_eq",
    "M7 18h2V6H7v12zm4 4h2V2h-2v20zm-8-8h2v-4H3v4zm12 4h2V6h-2v12zm4-8v4h2v-4h-2z")

val SwapIcon: ImageVector = icon("swap_horiz",
    "M6.99 11 3 15l3.99 4v-3H14v-2H6.99v3zM21 9l-3.99-4v3H10v2h7.01V7L21 9z")

val NoteIcon: ImageVector = icon("music_note",
    "M12 3v10.55c-.59-.34-1.27-.55-2-.55-2.21 0-4 1.79-4 4s1.79 4 4 4 4-1.79 4-4V7h4V3h-6z")
