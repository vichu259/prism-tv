package tv.prism.app.data

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import java.net.URLEncoder
import java.util.Locale
import java.util.zip.GZIPInputStream
import okhttp3.Request
import org.json.JSONArray

/** One cue parsed from an .srt file. */
data class SrtCue(val startMs: Long, val endMs: Long, val text: String)

/** Surrounding cues around the current playback timestamp, for the live sync radar. */
data class NearbyCues(val prev: SrtCue?, val current: SrtCue?, val next: SrtCue?)

/** A downloaded local .srt track ready to render without reloading ExoPlayer. */
data class ExternalSubtitleTrack(
    val id: String,
    val label: String,
    val language: String,
    val cues: List<SrtCue>,
    val fps: Float = 0f,
)

/** One downloadable subtitle result found online for a movie or episode. */
data class RemoteSubtitle(
    val id: String,
    val url: String,
    val language: String,
    val langCode: String,
    val release: String,
    val fps: Float = 0f,
    val format: String = "",
)

/**
 * Searches OpenSubtitles (via the public Cinemeta + OpenSubtitles v3 endpoints, no API key needed)
 * and downloads .srt files into the app's cache so ExoPlayer can attach them directly.
 */
object SubtitleSearch {
    private const val CINEMETA = "https://v3-cinemeta.strem.io/catalog"
    private const val OPENSUBTITLES = "https://opensubtitles-v3.strem.io/subtitles"
    private const val OPENSUBTITLES_REST = "https://rest.opensubtitles.org/search"
    private val HEADERS = mapOf("User-Agent" to "PrismTV/0.5.0")
    private val REST_HEADERS = mapOf("User-Agent" to "TemporaryUserAgent")

    val SEASON_LANGUAGES = listOf(
        "en" to "English",
        "te" to "Telugu",
        "hi" to "Hindi",
        "ta" to "Tamil",
        "ml" to "Malayalam",
        "kn" to "Kannada",
        "es" to "Spanish",
        "fr" to "French",
    )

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

    suspend fun lookupImdbId(title: String, year: String = "", isSeries: Boolean = false): String? {
        val (clean, parsedYear) = cleanTitle(title, year)
        val type = if (isSeries) "series" else "movie"
        val encoded = withContext(Dispatchers.IO) { URLEncoder.encode(clean, "UTF-8").replace("+", "%20") }
        val metaJson = JSONObject(Http.get(Http.client, "$CINEMETA/$type/top/search=$encoded.json", HEADERS))
        val metas = metaJson.optJSONArray("metas") ?: return null
        if (metas.length() == 0) return null
        return pickBestImdbId(metas, clean, parsedYear)
    }

    suspend fun searchByImdbId(
        imdbId: String,
        season: Int? = null,
        episode: Int? = null,
        videoFps: Float = 0f,
    ): List<RemoteSubtitle> {
        val isSeries = season != null && episode != null && season > 0 && episode > 0
        val subPath = if (isSeries) "series/$imdbId:$season:$episode.json" else "movie/$imdbId.json"
        val seen = HashSet<String>()
        val all = mutableListOf<RemoteSubtitle>()

        // 1) Primary: OpenSubtitles v3 (fast Stremio mirror; .srt only)
        runCatching {
            val subJson = JSONObject(Http.get(Http.client, "$OPENSUBTITLES/$subPath", HEADERS))
            val arr = subJson.optJSONArray("subtitles") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val url = o.optString("url").trim()
                if (url.isEmpty()) continue
                val rawLang = o.optString("lang").trim().lowercase()
                val (code, display) = mapLanguage(rawLang)
                val release = o.optString("movieReleaseName").ifBlank { o.optString("subtitleFileName") }
                    .removeSuffix(".srt").ifBlank { display }
                val fpsMilli = o.optInt("fpsMilli", 0)
                val fps = if (fpsMilli > 0) fpsMilli / 1000f else 0f
                val format = o.optString("releaseFormat").trim()
                val dedupKey = "$code|${release.lowercase()}|$fpsMilli"
                if (!seen.add(dedupKey)) continue
                all += RemoteSubtitle(
                    id = o.optString("id").ifBlank { "$i" },
                    url = url,
                    language = display,
                    langCode = code,
                    release = release,
                    fps = fps,
                    format = format,
                )
            }
        }

        // 2) Secondary: OpenSubtitles REST API — includes .ass/.ssa subtitles (essential for anime like Jujutsu Kaisen)
        // Always query when English results are sparse or missing.
        if (all.count { it.langCode == "en" } < 3) {
            val numImdb = imdbId.removePrefix("tt").trimStart('0').ifBlank { imdbId.removePrefix("tt") }
            val restUrl = if (isSeries) {
                "$OPENSUBTITLES_REST/episode-$episode/imdbid-$numImdb/season-$season/sublanguageid-eng"
            } else {
                "$OPENSUBTITLES_REST/imdbid-$numImdb/sublanguageid-eng"
            }
            runCatching {
                val arr = JSONArray(Http.get(Http.client, restUrl, REST_HEADERS))
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val dlUrl = o.optString("SubDownloadLink").trim()
                    if (dlUrl.isEmpty()) continue
                    val fmt = o.optString("SubFormat").trim().lowercase()
                    if (fmt !in setOf("srt", "ass", "ssa", "vtt", "")) continue
                    val release = o.optString("MovieReleaseName").ifBlank { o.optString("SubFileName") }
                        .replace(Regex("""\.(srt|ass|ssa|vtt)$""", RegexOption.IGNORE_CASE), "")
                        .ifBlank { "English" }
                    val fps = o.optString("MovieFPS").toFloatOrNull() ?: 0f
                    val fpsMilli = (fps * 1000f).toInt()
                    val dedupKey = "en|${release.lowercase()}|$fpsMilli"
                    if (!seen.add(dedupKey)) continue
                    all += RemoteSubtitle(
                        id = "osr_" + o.optString("IDSubtitleFile").ifBlank { "$i" },
                        url = dlUrl,
                        language = "English",
                        langCode = "en",
                        release = release,
                        fps = fps,
                        format = fmt.uppercase(),
                    )
                }
            }
        }

        // Prioritize English first, then common Indian languages; within each language, prefer FPS match + HD/WEB releases.
        val grouped = all.groupBy { it.langCode }
        val langOrder = grouped.keys.sortedWith(
            compareBy<String>({ langPriority(it) }, { grouped[it]?.firstOrNull()?.language ?: it }),
        )
        val out = mutableListOf<RemoteSubtitle>()
        for (lang in langOrder) {
            val items = grouped[lang].orEmpty()
                .sortedWith(compareBy<RemoteSubtitle>({ fpsPenalty(it.fps, videoFps) }, { releasePenalty(it.release) }))
                .take(if (lang == "en") 16 else 6)
            out += items
            if (out.size >= 45) break
        }
        return out
    }

    suspend fun search(
        title: String,
        year: String = "",
        season: Int? = null,
        episode: Int? = null,
        videoFps: Float = 0f,
    ): List<RemoteSubtitle> {
        val isSeries = season != null && episode != null && season > 0 && episode > 0
        val imdbId = lookupImdbId(title, year, isSeries) ?: return emptyList()
        return searchByImdbId(imdbId, season, episode, videoFps)
    }

    fun fpsMatches(subFps: Float, videoFps: Float): Boolean =
        subFps > 0f && videoFps > 0f && kotlin.math.abs(subFps - videoFps) <= 0.15f

    private fun fpsPenalty(subFps: Float, videoFps: Float): Int = when {
        videoFps <= 0f -> 0
        fpsMatches(subFps, videoFps) -> 0
        subFps <= 0f -> 1
        else -> 2
    }

    suspend fun download(context: Context, sub: RemoteSubtitle, key: String): ExternalSubtitleTrack = withContext(Dispatchers.IO) {
        val ua = if (sub.id.startsWith("osr_")) "TemporaryUserAgent" else "PrismTV/0.5.0"
        val req = Request.Builder().url(sub.url).header("User-Agent", ua).build()
        val rawBytes = Http.client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw java.io.IOException("HTTP ${resp.code} downloading subtitle")
            resp.body?.bytes() ?: throw java.io.IOException("Empty subtitle download")
        }
        // Transparently gunzip .gz subtitle downloads from rest.opensubtitles.org
        val isGzip = rawBytes.size >= 2 && rawBytes[0] == 0x1F.toByte() && rawBytes[1] == 0x8B.toByte()
        val body = if (isGzip) {
            GZIPInputStream(ByteArrayInputStream(rawBytes)).bufferedReader(Charsets.UTF_8).use { it.readText() }
        } else {
            String(rawBytes, Charsets.UTF_8)
        }
        val dir = File(context.cacheDir, "subtitles").apply { mkdirs() }
        val safeKey = sanitize(key)
        val safeId = sanitize(sub.id).ifBlank { "sub" }
        val baseName = "${safeKey}__${safeId}"
        val file = File(dir, "$baseName.srt")
        file.writeText(body, Charsets.UTF_8)
        val shortRel = sub.release.take(26).trimEnd('.', '-', '_', ' ')
        val label = if (shortRel.isNotBlank() && !shortRel.equals(sub.language, ignoreCase = true)) {
            "${sub.language} · $shortRel"
        } else {
            "${sub.language} (Downloaded)"
        }
        File(dir, "$baseName.meta").writeText("${sub.langCode}\n$label\n${sub.id}\n${sub.fps}", Charsets.UTF_8)
        pruneCache(dir, maxFiles = 50)
        ExternalSubtitleTrack(id = baseName, label = label, language = sub.langCode, cues = parseSrt(body), fps = sub.fps)
    }

    /** Load all cached downloaded .srt tracks for a movie/episode key, newest first. */
    suspend fun loadCachedTracks(context: Context, key: String): List<ExternalSubtitleTrack> = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "subtitles")
        if (!dir.exists()) return@withContext emptyList()
        val safeKey = sanitize(key)
        val files = dir.listFiles { f ->
            f.extension == "srt" && !f.name.startsWith("_sync_") && f.length() > 0L &&
                (f.nameWithoutExtension == safeKey || f.nameWithoutExtension.startsWith("${safeKey}__"))
        }?.sortedByDescending { it.lastModified() } ?: return@withContext emptyList()
        files.mapNotNull { file ->
            runCatching {
                val meta = runCatching { File(dir, "${file.nameWithoutExtension}.meta").readLines(Charsets.UTF_8) }.getOrDefault(emptyList())
                val lang = meta.getOrNull(0)?.ifBlank { "en" } ?: "en"
                val label = meta.getOrNull(1)?.ifBlank { "Downloaded" } ?: "Downloaded"
                val fps = meta.getOrNull(3)?.toFloatOrNull() ?: 0f
                val cues = parseSrt(file.readText(Charsets.UTF_8))
                if (cues.isEmpty()) null else ExternalSubtitleTrack(file.nameWithoutExtension, label, lang, cues, fps)
            }.getOrNull()
        }
    }

    /** All cached downloaded subtitles for a given movie/episode key, newest first. */
    fun cachedAll(context: Context, key: String): List<SubtitleFile> {
        val dir = File(context.cacheDir, "subtitles")
        if (!dir.exists()) return emptyList()
        val safeKey = sanitize(key)
        val files = dir.listFiles { f ->
            f.extension == "srt" && f.length() > 0L && (f.nameWithoutExtension == safeKey || f.nameWithoutExtension.startsWith("${safeKey}__"))
        }?.sortedByDescending { it.lastModified() } ?: return emptyList()
        return files.map { file ->
            val meta = runCatching { File(dir, "${file.nameWithoutExtension}.meta").readLines(Charsets.UTF_8) }.getOrDefault(emptyList())
            val lang = meta.getOrNull(0)?.ifBlank { "en" } ?: "en"
            val label = meta.getOrNull(1)?.ifBlank { "Downloaded" } ?: "Downloaded"
            SubtitleFile(url = Uri.fromFile(file).toString(), language = lang, label = label)
        }
    }

    /** IDs of remote subtitles already downloaded for a given movie/episode key. */
    fun cachedIds(context: Context, key: String): Set<String> {
        val dir = File(context.cacheDir, "subtitles")
        if (!dir.exists()) return emptySet()
        val safeKey = sanitize(key)
        val metas = dir.listFiles { f ->
            f.extension == "meta" && (f.nameWithoutExtension == safeKey || f.nameWithoutExtension.startsWith("${safeKey}__"))
        } ?: return emptySet()
        return metas.mapNotNull { m ->
            runCatching { m.readLines(Charsets.UTF_8).getOrNull(2)?.takeIf { it.isNotBlank() } }.getOrNull()
        }.toSet()
    }

    fun cached(context: Context, key: String): SubtitleFile? = cachedAll(context, key).firstOrNull()

    fun deleteCached(context: Context, trackId: String) {
        val dir = File(context.cacheDir, "subtitles")
        File(dir, "$trackId.srt").delete()
        File(dir, "$trackId.meta").delete()
    }

    private val SRT_TIME = Regex("""(\d{1,2}):(\d{2}):(\d{2})[,.](\d{3})\s*-->\s*(\d{1,2}):(\d{2}):(\d{2})[,.](\d{3})""")
    private val ASS_TIME = Regex("""(\d{1,2}):(\d{2}):(\d{2})[.,](\d{2})""")
    private val HTML_TAG = Regex("""<[^>]+>""")
    private val ASS_TAG = Regex("""\{[^}]*\}""")

    /** Parse an .srt or .ass/.ssa subtitle file into sorted [SrtCue] entries. */
    fun parseSrt(raw: String): List<SrtCue> {
        val text = raw.removePrefix("\uFEFF").replace("\r\n", "\n").replace('\r', '\n')
        if (text.contains("[Events]", ignoreCase = true) && text.contains("Dialogue:", ignoreCase = true)) {
            val assCues = parseAss(text)
            if (assCues.isNotEmpty()) return assCues
        }
        val blocks = text.split(Regex("""\n\s*\n"""))
        val cues = ArrayList<SrtCue>(blocks.size)
        for (block in blocks) {
            val lines = block.lines().map { it.trim() }.filter { it.isNotEmpty() }
            if (lines.isEmpty()) continue
            val timeIdx = lines.indexOfFirst { "-->" in it }
            if (timeIdx < 0) continue
            val m = SRT_TIME.find(lines[timeIdx]) ?: continue
            val start = toMs(m.groupValues[1], m.groupValues[2], m.groupValues[3], m.groupValues[4])
            val end = toMs(m.groupValues[5], m.groupValues[6], m.groupValues[7], m.groupValues[8])
            val body = lines.drop(timeIdx + 1)
                .joinToString("\n")
                .replace(HTML_TAG, "")
                .replace(ASS_TAG, "")
                .trim()
            if (body.isNotEmpty() && end > start) {
                cues += SrtCue(start, end, body)
            }
        }
        cues.sortBy { it.startMs }
        return cues
    }

    /** Parse SubStation Alpha (.ass / .ssa) Dialogue lines commonly used for anime subtitles. */
    private fun parseAss(text: String): List<SrtCue> {
        val cues = ArrayList<SrtCue>()
        for (line in text.lineSequence()) {
            if (!line.startsWith("Dialogue:", ignoreCase = true)) continue
            val payload = line.substringAfter(':')
            val parts = payload.split(',', limit = 10)
            if (parts.size < 10) continue
            val start = parseAssTime(parts[1].trim()) ?: continue
            val end = parseAssTime(parts[2].trim()) ?: continue
            val body = parts[9]
                .replace(ASS_TAG, "")
                .replace("\\N", "\n")
                .replace("\\n", "\n")
                .replace("\\h", " ")
                .replace(HTML_TAG, "")
                .trim()
            if (body.isNotEmpty() && end > start) {
                cues += SrtCue(start, end, body)
            }
        }
        cues.sortBy { it.startMs }
        return cues
    }

    private fun parseAssTime(s: String): Long? {
        val m = ASS_TIME.find(s) ?: return null
        val cs = m.groupValues[4].toLongOrNull() ?: 0L
        return toMs(m.groupValues[1], m.groupValues[2], m.groupValues[3], (cs * 10L).toString())
    }

    /**
     * Auto FPS conversion ratio between film (23.976/24 fps) and PAL (25 fps).
     * When a 25fps subtitle plays on a 23.976fps video, timestamps scale by 25/23.976 (~1.0427)
     * so they stay locked in sync across the whole movie.
     */
    fun fpsScale(subFps: Float, videoFps: Float): Double {
        if (subFps !in 23.5f..25.5f || videoFps !in 23.5f..25.5f) return 1.0
        if (kotlin.math.abs(subFps - videoFps) <= 0.15f) return 1.0
        return subFps.toDouble() / videoFps.toDouble()
    }

    /** Active subtitle text at [positionMs], shifted by [offsetMs] and scaled by [fpsScale]. */
    fun activeText(cues: List<SrtCue>, positionMs: Long, offsetMs: Long, fpsScale: Double = 1.0): String? {
        if (cues.isEmpty()) return null
        val t = ((positionMs - offsetMs) / fpsScale).toLong()
        if (t < 0L) return null
        // Binary search for the first cue whose startMs > t, then scan a short window backwards.
        var lo = 0
        var hi = cues.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (cues[mid].startMs <= t) lo = mid + 1 else hi = mid
        }
        val active = mutableListOf<String>()
        var i = lo - 1
        var checked = 0
        while (i >= 0 && checked < 12) {
            val c = cues[i]
            if (t <= c.endMs) active += c.text
            if (t - c.startMs > 30_000L) break
            i--
            checked++
        }
        return if (active.isEmpty()) null else active.asReversed().joinToString("\n")
    }

    /** Find the previous, active, and next cue around [positionMs] shifted by [offsetMs] and scaled by [fpsScale]. */
    fun nearbyCues(cues: List<SrtCue>, positionMs: Long, offsetMs: Long, fpsScale: Double = 1.0): NearbyCues {
        if (cues.isEmpty()) return NearbyCues(null, null, null)
        val t = ((positionMs - offsetMs) / fpsScale).toLong()
        var lo = 0
        var hi = cues.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (cues[mid].startMs <= t) lo = mid + 1 else hi = mid
        }
        // lo is the first cue with startMs > t; lo - 1 is the last cue with startMs <= t.
        val lastStartedIdx = lo - 1
        val currentIdx = if (lastStartedIdx >= 0 && t <= cues[lastStartedIdx].endMs) lastStartedIdx else -1
        val prevIdx = if (currentIdx >= 0) currentIdx - 1 else lastStartedIdx
        val nextIdx = lo
        return NearbyCues(
            prev = cues.getOrNull(prevIdx),
            current = cues.getOrNull(currentIdx),
            next = cues.getOrNull(nextIdx),
        )
    }

    private fun toMs(h: String, m: String, s: String, ms: String): Long =
        h.toLong() * 3_600_000L + m.toLong() * 60_000L + s.toLong() * 1_000L + ms.toLong()

    private fun fromMs(total: Long): String {
        val h = total / 3_600_000L
        val m = (total % 3_600_000L) / 60_000L
        val s = (total % 60_000L) / 1_000L
        val ms = total % 1_000L
        return "%02d:%02d:%02d,%03d".format(Locale.US, h, m, s, ms)
    }

    private fun sanitize(raw: String) = raw.replace(Regex("[^A-Za-z0-9_-]"), "_")

    private fun pruneCache(dir: File, maxFiles: Int) {
        val srts = dir.listFiles { f -> f.extension == "srt" && !f.name.startsWith("_sync_") }
            ?.sortedByDescending { it.lastModified() } ?: return
        srts.drop(maxFiles).forEach { srt ->
            srt.delete()
            File(dir, "${srt.nameWithoutExtension}.meta").delete()
        }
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
