package app.voxen.data

import android.content.Context
import app.voxen.engine.EngineId
import app.voxen.engine.Quality
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * ONNX models live in our own GitHub release ("models-v2") so the app is
 * self-contained: one manifest + one download per file, verified by SHA-256.
 *
 * v2 replaces the upstream `_q8` files: those quantized the 1-D convolution
 * layers to ConvInteger, a kernel ONNX Runtime Android cannot execute
 * (ORT_NOT_IMPLEMENTED). The v2 "balanced" files only quantize MatMul/Gemm, so
 * every op in them has a phone kernel.
 */
object ModelManager {

    const val BASE_URL = "https://github.com/gabcodes19-qpp/voxen/releases/download/models-v2"
    const val MANIFEST = "manifest.json"

    @Serializable
    data class FileMeta(val size: Long = 0, val sha256: String = "")

    @Serializable
    data class Manifest(val version: Int = 1, val files: Map<String, FileMeta> = emptyMap())

    private val json = Json { ignoreUnknownKeys = true }

    fun modelsDir(context: Context): File = File(context.filesDir, "models")

    /** Target file for one model, e.g. models/knnvc/wavlm_layer6_q8.onnx. */
    fun file(context: Context, engine: EngineId, quality: Quality, filename: String): File =
        File(File(modelsDir(context), engine.id), filename)

    /** The files a given engine + quality needs, in download order. */
    fun filesFor(engine: EngineId, quality: Quality): List<String> = when (engine) {
        EngineId.KNN_VC -> listOf(
            "wavlm_layer6${quality.suffix}.onnx",
            "hifigan_knnvc${quality.suffix}.onnx",
        )
        EngineId.OPENVOICE -> listOf(
            "tone_ref_encoder${quality.suffix}.onnx",
            "tone_converter${quality.suffix}.onnx",
        )
    }

    fun isReady(context: Context, engine: EngineId, quality: Quality): Boolean =
        filesFor(engine, quality).all { file(context, engine, quality, it).isFile }

    suspend fun fetchManifest(): Manifest? = withContext(Dispatchers.IO) {
        runCatching {
            val conn = URL("$BASE_URL/$MANIFEST").openConnection() as HttpURLConnection
            conn.connectTimeout = 15_000
            conn.readTimeout = 30_000
            conn.setRequestProperty("User-Agent", "Voxen")
            if (conn.responseCode != 200) return@runCatching null
            json.decodeFromString<Manifest>(conn.inputStream.bufferedReader().use { it.readText() })
        }.getOrNull()
    }

    /**
     * Downloads any missing (or corrupt) model files for [engine] at [quality].
     * [onFile] reports (fileIndex, fileCount, bytesDone, bytesTotal).
     */
    suspend fun download(
        context: Context,
        engine: EngineId,
        quality: Quality,
        manifest: Manifest,
        onFile: (Int, Int, Long, Long) -> Unit,
    ): Unit = withContext(Dispatchers.IO) {
        val names = filesFor(engine, quality)
        names.forEachIndexed { index, name ->
            val key = "${engine.id}/$name"
            val meta = manifest.files[key]
            val target = file(context, engine, quality, name)
            target.parentFile?.mkdirs()
            if (target.isFile && meta != null && target.length() == meta.size && meta.sha256.isNotBlank() &&
                sha256(target) == meta.sha256
            ) {
                onFile(index + 1, names.size, meta.size, meta.size)
                return@forEachIndexed
            }
            // Release assets are flat — the engine prefix exists only in the
            // manifest keys and in the on-device folder layout.
            val url = "$BASE_URL/$name"
            val conn = URL(url).openConnection() as HttpURLConnection
            conn.connectTimeout = 15_000
            conn.readTimeout = 60_000
            conn.instanceFollowRedirects = true
            conn.setRequestProperty("User-Agent", "Voxen")
            if (conn.responseCode != 200) error("Download failed (${"HTTP " + conn.responseCode}): $url")
            val total = conn.contentLengthLong.takeIf { it > 0 } ?: meta?.size ?: -1L
            val tmp = File(target.absolutePath + ".part")
            val digest = MessageDigest.getInstance("SHA-256")
            var done = 0L
            conn.inputStream.use { input ->
                tmp.outputStream().use { out ->
                    val buf = ByteArray(1 shl 16)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        digest.update(buf, 0, n)
                        done += n
                        onFile(index + 1, names.size, done, total)
                    }
                }
            }
            val hash = digest.digest().joinToString("") { "%02x".format(it) }
            if (meta != null && meta.sha256.isNotBlank() && hash != meta.sha256) {
                tmp.delete()
                error("Checksum mismatch for $key")
            }
            if (!tmp.renameTo(target)) {
                target.delete()
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
        }
    }

    fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(1 shl 16)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                digest.update(buf, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /** Deletes model files that are not needed for the current engine + quality. */
    fun cleanup(context: Context, keepEngine: EngineId, keepQuality: Quality) {
        val dir = modelsDir(context)
        if (!dir.isDirectory) return
        EngineId.entries.forEach { engine ->
            Quality.entries.forEach { quality ->
                val wanted = engine == keepEngine && quality == keepQuality
                filesFor(engine, quality).forEach { name ->
                    val f = file(context, engine, quality, name)
                    if (f.isFile && !wanted) f.delete()
                }
            }
        }
    }

    /**
     * Removes leftovers from older model packs (the broken v1 `_q8.onnx` files
     * and interrupted `.part` downloads). Called once at app start, so an
     * updated app reclaims the space instead of keeping unusable models.
     */
    fun purgeLegacy(context: Context) {
        val dir = modelsDir(context)
        if (!dir.isDirectory) return
        val keep = HashSet<String>()
        EngineId.entries.forEach { engine ->
            Quality.entries.forEach { quality ->
                filesFor(engine, quality).forEach { name ->
                    keep.add(file(context, engine, quality, name).absolutePath)
                }
            }
        }
        dir.walkTopDown().forEach { f ->
            if (f.isFile && (f.name.endsWith(".part") || (f.extension == "onnx" && f.absolutePath !in keep))) {
                f.delete()
            }
        }
    }
}
