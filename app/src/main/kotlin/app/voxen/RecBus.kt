package app.voxen

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * App-wide live recording state.
 *
 * The Voices screen feeds this while the microphone is open, so every tab can
 * show a live "REC" strip with the elapsed time and the current level — and the
 * tab bar can lock navigation instead of silently killing a running recording.
 */
object RecBus {

    var isRecording by mutableStateOf(false)
        private set

    /** Milliseconds captured so far. */
    var elapsedMs by mutableIntStateOf(0)
        private set

    /** Current mic level, 0..1. */
    var level by mutableFloatStateOf(0f)
        private set

    private val levels = mutableStateListOf<Float>()

    /** Most recent levels, oldest first — used for the mini live waveform. */
    val recentLevels: List<Float> get() = levels

    fun start() {
        levels.clear()
        elapsedMs = 0
        level = 0f
        isRecording = true
    }

    fun update(newLevel: Float, ms: Int) {
        level = newLevel
        elapsedMs = ms
        levels.add(newLevel)
        while (levels.size > 36) levels.removeAt(0)
    }

    fun stop() {
        isRecording = false
        level = 0f
    }
}
