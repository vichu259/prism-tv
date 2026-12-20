package tv.prism.app.data

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.util.Locale

/** One downloadable subtitle result found online for a movie or episode. */
data class RemoteSubtitle(
    val id: String,
    val url: String,
    val language: String,
    val langCode: String,
    val release: String,
)

/**
 * Searches OpenSubtitles (via the public Cinemeta + OpenSubtitles v3 endpoints, no API key needed)
 * and downloads .srt files into the app's cache so ExoPlayer can attach them directly.
 */
object SubtitleSearch {
    private const val CINEMETA = "https://v3-cinemeta.strem.io/catalog"
    private const val OPENSUBTITLES = "https://opensubtitles-v3.strem.io/subtitles"
    private val HEADERS = mapOf("User-Agent" to "PrismTV/0.3.0")

    /**
     * Strip provider clutter from IPTV VOD titles:
     * "RRR (2022) [4K] TELUGU" -> ("RRR", 2022)
     */
    fun cleanTitle(raw: String, fallbackYear: String = ""): Pair<String, Int?> {
        var s = TitleParts.split(raw).second
        val yearFromText = Regex("""\b(19\d{2}|20\d{2})\b""").find(s)?.groupValues?.get(1)?.toIntOrNull()
        val year = fallbackYear.trim().take(4).toIntOrNull() ?: yearFromText
        // Drop bracketed tags like [4K], (2022), (HD), (TELUGU)
        s = s.replace(Regex("""[\(\[\{][^\)\]\}]*[\)\]\}]"""), " ")
        // Drop trailing year and common IPTV quality/language suffixes
        s = s.replace(
            Regex(
                """\b(19\d{2}|20\d{2}|4k|uhd|2160p|1080p|720p|480p|hd|fhd|sd|cam|hdrip|webrip|web-dl|bluray|brrip|x264|x265|hevc|hdr|10bit|dual\s*audio|multi|esub|esubs|sub|subs|dubbed|telugu|hindi|tamil|malayalam|kannada|english|eng|punjabi|marathi|bengali)\b""",
                RegexOption.IGNORE_CASE,
            ),
            " ",
        )
        s = s.replace(Regex("""[._|]+"""), " ").replace(Regex("""\s*[-–—:]\s*$"""), "").replace(Regex("""\s+"""), " ").trim()
        return (s.ifBlank { raw.trim() }) to year
    }

    suspend fun search(
        title: String,
        year: String = "",
        season: Int? = null,
        episode: Int? = null,
    ): List<RemoteSubtitle> {
        val (clean, parsedYear) = cleanTitle(title, year)
        val isSeries = season != null && episode != null && season > 0 && episode > 0
        val type = if (isSeries) "series" else "movie"
        val encoded = withContext(Dispatchers.IO) { URLEncoder.encode(clean, "UTF-8").replace("+", "%20") }
        val metaJson = JSONObject(Http.get(Http.client, "$CINEMETA/$type/top/search=$encoded.json", HEADERS))
        val metas = metaJson.optJSONArray("metas") ?: return emptyList()
        if (metas.length() == 0) return emptyList()

        val imdbId = pickBestImdbId(metas, clean, parsedYear) ?: return emptyList()
        val subPath = if (isSeries) "series/$imdbId:$season:$episode.json" else "movie/$imdbId.json"
        val subJson = JSONObject(Http.get(Http.client, "$OPENSUBTITLES/$subPath", HEADERS))
        val arr = subJson.optJSONArray("subtitles") ?: return emptyList()

        val seen = HashSet<String>()
        val all = mutableListOf<RemoteSubtitle>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val url = o.optString("url").trim()
            if (url.isEmpty()) continue
            val rawLang = o.optString("lang").trim().lowercase()
            val (code, display) = mapLanguage(rawLang)
            val release = o.optString("movieReleaseName").ifBlank { o.optString("subtitleFileName") }
                .removeSuffix(".srt").ifBlank { display }
            val dedupKey = "$code|${release.lowercase()}"
            if (!seen.add(dedupKey)) continue
            all += RemoteSubtitle(
                id = o.optString("id").ifBlank { "$i" },
                url = url,
                language = display,
                langCode = code,
                release = release,
            )
        }

        // Prioritize English first, then common Indian languages, then others; prefer HD/WEB releases over CAM/TS.
        val grouped = all.groupBy { it.langCode }
        val langOrder = grouped.keys.sortedWith(
            compareBy<String>({ langPriority(it) }, { grouped[it]?.firstOrNull()?.language ?: it }),
        )
        val out = mutableListOf<RemoteSubtitle>()
        for (lang in langOrder) {
            val items = grouped[lang].orEmpty()
                .sortedBy { releasePenalty(it.release) }
                .take(if (lang == "en") 12 else 6)
            out += items
            if (out.size >= 40) break
        }
        return out
    }

    suspend fun download(context: Context, sub: RemoteSubtitle, key: String): SubtitleFile = withContext(Dispatchers.IO) {
        val body = Http.get(Http.client, sub.url, HEADERS)
        val dir = File(context.cacheDir, "subtitles").apply { mkdirs() }
        val safeKey = key.replace(Regex("[^A-Za-z0-9_-]"), "_")
        val file = File(dir, "$safeKey.srt")
        file.writeText(body, Charsets.UTF_8)
        val label = "${sub.language} (Downloaded)"
        File(dir, "$safeKey.meta").writeText("${sub.langCode}\n$label", Charsets.UTF_8)
        pruneCache(dir, maxFiles = 15)
        SubtitleFile(url = Uri.fromFile(file).toString(), language = sub.langCode, label = label)
    }

    private fun pruneCache(dir: File, maxFiles: Int) {
        val srts = dir.listFiles { f -> f.extension == "srt" }?.sortedByDescending { it.lastModified() } ?: return
        srts.drop(maxFiles).forEach { srt ->
            srt.delete()
            File(dir, "${srt.nameWithoutExtension}.meta").delete()
        }
    }

    fun cached(context: Context, key: String): SubtitleFile? {
        val dir = File(context.cacheDir, "subtitles")
        val safeKey = key.replace(Regex("[^A-Za-z0-9_-]"), "_")
        val file = File(dir, "$safeKey.srt")
        if (!file.exists() || file.length() == 0L) return null
        val meta = runCatching { File(dir, "$safeKey.meta").readLines(Charsets.UTF_8) }.getOrDefault(emptyList())
        val lang = meta.getOrNull(0)?.ifBlank { "en" } ?: "en"
        val label = meta.getOrNull(1)?.ifBlank { "Downloaded" } ?: "Downloaded"
        return SubtitleFile(url = Uri.fromFile(file).toString(), language = lang, label = label)
    }

    private fun pickBestImdbId(metas: org.json.JSONArray, query: String, year: Int?): String? {
        var bestId: String? = null
        var bestScore = Int.MIN_VALUE
        val qNorm = query.lowercase().replace(Regex("[^a-z0-9]"), "")
        val limit = minOf(metas.length(), 10)
        for (i in 0 until limit) {
            val m = metas.optJSONObject(i) ?: continue
            val id = m.optString("id").takeIf { it.startsWith("tt") } ?: continue
            val name = m.optString("name")
            val nNorm = name.lowercase().replace(Regex("[^a-z0-9]"), "")
            val relYear = m.optString("releaseInfo").take(4).toIntOrNull()
            var score = 10 - i
            if (nNorm == qNorm) score += 20
            else if (nNorm.contains(qNorm) || qNorm.contains(nNorm)) score += 8
            if (year != null && relYear != null) {
                score += when (kotlin.math.abs(year - relYear)) {
                    0 -> 25
                    1 -> 12
                    else -> -5
                }
            }
            if (score > bestScore) {
                bestScore = score
                bestId = id
            }
        }
        return bestId
    }

    private fun langPriority(code: String): Int = when (code) {
        "en" -> 0
        "te" -> 1
        "hi" -> 2
        "ta" -> 3
        "ml" -> 4
        "kn" -> 5
        "es" -> 6
        "fr" -> 7
        else -> 10
    }

    private fun releasePenalty(release: String): Int {
        val r = release.lowercase()
        return when {
            "cam" in r || "hdts" in r || ".ts." in r || "telesync" in r -> 3
            "web-dl" in r || "webrip" in r || "bluray" in r || "brrip" in r -> 0
            else -> 1
        }
    }

    private fun mapLanguage(iso3: String): Pair<String, String> = when (iso3) {
        "eng", "en" -> "en" to "English"
        "tel", "te" -> "te" to "Telugu"
        "hin", "hi" -> "hi" to "Hindi"
        "tam", "ta" -> "ta" to "Tamil"
        "mal", "ml" -> "ml" to "Malayalam"
        "kan", "kn" -> "kn" to "Kannada"
        "spa", "es" -> "es" to "Spanish"
        "fre", "fra", "fr" -> "fr" to "French"
        "ger", "deu", "de" -> "de" to "German"
        "ita", "it" -> "it" to "Italian"
        "por", "pob", "pt" -> "pt" to "Portuguese"
        "ara", "ar" -> "ar" to "Arabic"
        "rus", "ru" -> "ru" to "Russian"
        "jpn", "ja" -> "ja" to "Japanese"
        "kor", "ko" -> "ko" to "Korean"
        "chi", "zho", "zh" -> "zh" to "Chinese"
        "dut", "nld", "nl" -> "nl" to "Dutch"
        "pol", "pl" -> "pl" to "Polish"
        "tur", "tr" -> "tr" to "Turkish"
        else -> {
            val code = iso3.take(2).ifBlank { "en" }
            val name = Locale(iso3).displayLanguage.takeIf { it.isNotBlank() && it != iso3 }
                ?.replaceFirstChar(Char::uppercase) ?: iso3.uppercase().ifBlank { "Unknown" }
            code to name
        }
    }
}
