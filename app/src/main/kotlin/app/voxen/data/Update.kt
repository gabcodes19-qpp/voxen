package app.voxen.data

import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Update checks against our GitHub releases (same pattern as the model feed). */
object Update {

    const val REPO = "gabcodes19-qpp/voxen"
    private const val API = "https://api.github.com/repos/$REPO/releases/latest"
    const val RELEASES_URL = "https://github.com/$REPO/releases"

    data class Latest(val tag: String, val url: String)

    suspend fun latest(): Latest? = withContext(Dispatchers.IO) {
        runCatching {
            val conn = URL(API).openConnection() as HttpURLConnection
            conn.connectTimeout = 10_000
            conn.readTimeout = 15_000
            conn.setRequestProperty("User-Agent", "Voxen")
            conn.setRequestProperty("Accept", "application/vnd.github+json")
            if (conn.responseCode != 200) return@runCatching null
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val tag = Regex("\"tag_name\"\\s*:\\s*\"([^\"]+)\"").find(body)?.groupValues?.get(1) ?: return@runCatching null
            val url = Regex("\"html_url\"\\s*:\\s*\"([^\"]+)\"").find(body)?.groupValues?.get(1) ?: RELEASES_URL
            Latest(tag, url)
        }.getOrNull()
    }

    /** True if [tag] (e.g. "v0.2.0") is newer than [current] (e.g. "0.1.0"). */
    fun isNewer(tag: String, current: String): Boolean {
        val t = tag.removePrefix("v").split('.').map { it.toIntOrNull() ?: 0 }
        val c = current.split('.').map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(t.size, c.size)) {
            val a = t.getOrElse(i) { 0 }
            val b = c.getOrElse(i) { 0 }
            if (a != b) return a > b
        }
        return false
    }
}
