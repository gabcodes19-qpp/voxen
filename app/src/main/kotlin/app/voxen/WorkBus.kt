package app.voxen

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * App-wide conversion state. Lets the tab bar show a live "Converting 42%"
 * strip on every screen and blocks navigation while a job is running, so a
 * stray tap can't cancel minutes of on-device work.
 */
object WorkBus {

    var isConverting by mutableStateOf(false)
        private set

    var progress by mutableFloatStateOf(0f)
        private set

    var label by mutableStateOf("")
        private set

    fun update(active: Boolean, progressValue: Float, text: String) {
        isConverting = active
        progress = progressValue.coerceIn(0f, 1f)
        label = text
    }
}
