package app.voxen.data

import android.content.Context
import app.voxen.engine.EngineId
import app.voxen.engine.Quality
import java.io.File
import java.util.UUID
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class VoiceProfile(
    val id: String,
    val name: String,
    val createdMs: Long,
    val durationMs: Long,
    /** File name inside voices/, always 16 kHz mono WAV. */
    val file: String,
)

@Serializable
data class ConversionItem(
    val id: String,
    val name: String,
    val createdMs: Long,
    val voiceName: String,
    val engineId: String,
    val sourceName: String,
    val durationMs: Long,
    /** File name inside conversions/, WAV at the engine's sample rate. */
    val file: String,
)

private val json = Json { ignoreUnknownKeys = true; prettyPrint = false }

/** Tiny JSON-file store — profiles, history and settings. */
object Store {

    fun newId(): String = UUID.randomUUID().toString().replace("-", "").take(10)

    private fun dataDir(context: Context): File = File(context.filesDir, "data").apply { mkdirs() }
    fun voicesDir(context: Context): File = File(context.filesDir, "voices").apply { mkdirs() }
    fun conversionsDir(context: Context): File = File(context.filesDir, "conversions").apply { mkdirs() }

    // ---- voices ----

    fun voices(context: Context): List<VoiceProfile> {
        val f = File(dataDir(context), "voices.json")
        if (!f.isFile) return emptyList()
        return runCatching { json.decodeFromString<List<VoiceProfile>>(f.readText()) }.getOrDefault(emptyList())
    }

    fun saveVoices(context: Context, items: List<VoiceProfile>) {
        File(dataDir(context), "voices.json").writeText(json.encodeToString(items))
    }

    fun voiceFile(context: Context, profile: VoiceProfile): File = File(voicesDir(context), profile.file)

    fun addVoice(context: Context, profile: VoiceProfile) {
        saveVoices(context, voices(context) + profile)
    }

    fun removeVoice(context: Context, profile: VoiceProfile) {
        saveVoices(context, voices(context).filterNot { it.id == profile.id })
        voiceFile(context, profile).delete()
    }

    // ---- conversions ----

    fun conversions(context: Context): List<ConversionItem> {
        val f = File(dataDir(context), "conversions.json")
        if (!f.isFile) return emptyList()
        return runCatching { json.decodeFromString<List<ConversionItem>>(f.readText()) }.getOrDefault(emptyList())
    }

    fun saveConversions(context: Context, items: List<ConversionItem>) {
        File(dataDir(context), "conversions.json").writeText(json.encodeToString(items))
    }

    fun conversionFile(context: Context, item: ConversionItem): File = File(conversionsDir(context), item.file)

    fun addConversion(context: Context, item: ConversionItem) {
        saveConversions(context, listOf(item) + conversions(context))
    }

    fun removeConversion(context: Context, item: ConversionItem) {
        saveConversions(context, conversions(context).filterNot { it.id == item.id })
        conversionFile(context, item).delete()
    }
}

/** Simple settings (SharedPreferences): selected engine, quality, k. */
object Prefs {
    private const val NAME = "voxen"

    var engine: EngineId = EngineId.KNN_VC
    var quality: Quality = Quality.INT8
    var k: Int = 4
    var lastUpdateCheckMs: Long = 0

    fun load(context: Context) {
        val p = context.getSharedPreferences(NAME, Context.MODE_PRIVATE)
        engine = runCatching { EngineId.valueOf(p.getString("engine", EngineId.KNN_VC.name)!!) }.getOrDefault(EngineId.KNN_VC)
        quality = runCatching { Quality.valueOf(p.getString("quality", Quality.INT8.name)!!) }.getOrDefault(Quality.INT8)
        k = p.getInt("k", 4).coerceIn(2, 10)
        lastUpdateCheckMs = p.getLong("lastUpdateCheck", 0)
    }

    fun save(context: Context) {
        context.getSharedPreferences(NAME, Context.MODE_PRIVATE).edit()
            .putString("engine", engine.name)
            .putString("quality", quality.name)
            .putInt("k", k)
            .putLong("lastUpdateCheck", lastUpdateCheckMs)
            .apply()
    }
}
