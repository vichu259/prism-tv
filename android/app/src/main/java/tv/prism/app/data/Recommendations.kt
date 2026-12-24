package tv.prism.app.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

/** One trending movie or series recommended from a major streaming platform. */
data class RecommendedTitle(
    val id: String,
    val title: String,
    val year: String,
    val rating: String,
    val description: String,
    val posterUrl: String?,
    val backdropUrl: String?,
    val isSeries: Boolean,
    val platformBadge: String,
    val accentHex: Long,
)

/** One horizontal Home rail (e.g. "Trending on Netflix"). */
data class RecommendationRow(
    val id: String,
    val title: String,
    val platformBadge: String,
    val accentHex: Long,
    val items: List<RecommendedTitle>,
)

/**
 * Fetches live trending catalogs across Netflix, Prime Video, Apple TV+, Max, and Disney+
 * via JustWatch's public GraphQL endpoint (no API key), with a Cinemeta fallback.
 * Never touches the user's IPTV portal; cached in memory for 6 hours.
 */
object RecommendationCatalog {
    private const val JW_URL = "https://apis.justwatch.com/graphql"
    private const val JW_IMG = "https://images.justwatch.com"
    private const val TTL_MS = 6L * 60 * 60 * 1000
    private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()

    private data class PlatformSpec(
        val code: String,
        val rowTitle: String,
        val badge: String,
        val accentHex: Long,
        val objectType: String, // "MOVIE" or "SHOW"
    )

    private val PLATFORMS = listOf(
        PlatformSpec("nfx", "Netflix · Top Movies", "NETFLIX", 0xFFE50914L, "MOVIE"),
        PlatformSpec("nfx", "Netflix · Top Series", "NETFLIX", 0xFFE50914L, "SHOW"),
        PlatformSpec("amp", "Prime Video · Top Movies", "PRIME VIDEO", 0xFF00A8E1L, "MOVIE"),
        PlatformSpec("amp", "Prime Video · Top Series", "PRIME VIDEO", 0xFF00A8E1L, "SHOW"),
        PlatformSpec("atp", "Apple TV+ · Top Movies", "APPLE TV+", 0xFFE5E5EAL, "MOVIE"),
        PlatformSpec("atp", "Apple TV+ · Top Series", "APPLE TV+", 0xFFE5E5EAL, "SHOW"),
        PlatformSpec("mxx", "Max · Top Movies", "MAX", 0xFF7C5CFFL, "MOVIE"),
        PlatformSpec("mxx", "Max · Top Series", "MAX", 0xFF7C5CFFL, "SHOW"),
        PlatformSpec("dnp", "Disney+ · Top Movies", "DISNEY+", 0xFF00E5FFL, "MOVIE"),
        PlatformSpec("dnp", "Disney+ · Top Series", "DISNEY+", 0xFF00E5FFL, "SHOW"),
    )

    private const val JW_QUERY = """
        query(${"$"}pkg: [String!]!, ${"$"}types: [ObjectType!]) {
          popularTitles(country: "US", first: 14, filter: {packages: ${"$"}pkg, objectTypes: ${"$"}types}) {
            edges {
              node {
                id
                objectType
                content(country: "US", language: "en") {
                  title
                  originalReleaseYear
                  shortDescription
                  posterUrl
                  backdrops { backdropUrl }
                  scoring { imdbScore }
                }
              }
            }
          }
        }
    """

    @Volatile private var cached: List<RecommendationRow> = emptyList()
    @Volatile private var fetchedAtMs: Long = 0L

    suspend fun load(force: Boolean = false): List<RecommendationRow> {
        val now = System.currentTimeMillis()
        if (!force && cached.isNotEmpty() && now - fetchedAtMs < TTL_MS) return cached

        val rows = coroutineScope {
            PLATFORMS.map { spec ->
                async(Dispatchers.IO) {
                    runCatching { fetchJustWatchRow(spec) }.getOrNull()
                }
            }.awaitAll().filterNotNull().filter { it.items.isNotEmpty() }
        }

        val finalRows = if (rows.isNotEmpty()) rows else fetchCinemetaFallback()
        if (finalRows.isNotEmpty()) {
            cached = finalRows
            fetchedAtMs = now
        }
        return finalRows
    }

    private fun fetchJustWatchRow(spec: PlatformSpec): RecommendationRow {
        val rowId = "${spec.code}_${spec.objectType.lowercase()}"
        val payload = JSONObject().apply {
            put("query", JW_QUERY)
            put(
                "variables",
                JSONObject()
                    .put("pkg", JSONArray().put(spec.code))
                    .put("types", JSONArray().put(spec.objectType)),
            )
        }.toString()

        val req = Request.Builder()
            .url(JW_URL)
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 14; TV) AppleWebKit/537.36")
            .header("Accept", "application/json")
            .post(payload.toRequestBody(JSON_MEDIA))
            .build()

        val body = Http.client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return RecommendationRow(rowId, spec.rowTitle, spec.badge, spec.accentHex, emptyList())
            resp.body?.string().orEmpty()
        }

        val edges = JSONObject(body)
            .optJSONObject("data")
            ?.optJSONObject("popularTitles")
            ?.optJSONArray("edges")
            ?: JSONArray()

        val seen = HashSet<String>()
        val items = ArrayList<RecommendedTitle>(edges.length())
        for (i in 0 until edges.length()) {
            val node = edges.optJSONObject(i)?.optJSONObject("node") ?: continue
            val content = node.optJSONObject("content") ?: continue
            val title = content.optString("title").trim()
            if (title.isBlank() || !seen.add(title.lowercase())) continue

            val id = node.optString("id").ifBlank { "${spec.code}_$i" }
            val isSeries = node.optString("objectType").equals("SHOW", ignoreCase = true)
            val year = content.optInt("originalReleaseYear", 0).takeIf { it > 1900 }?.toString().orEmpty()
            val imdb = content.optJSONObject("scoring")?.optDouble("imdbScore", 0.0) ?: 0.0
            val rating = if (imdb > 0.0) "%.1f".format(java.util.Locale.US, imdb) else ""
            val desc = content.optString("shortDescription").trim()
            val poster = formatJwImage(content.optString("posterUrl"), "s332")
            val backdrop = content.optJSONArray("backdrops")
                ?.optJSONObject(0)
                ?.optString("backdropUrl")
                ?.let { formatJwImage(it, "s1440") }
                ?: poster

            items += RecommendedTitle(
                id = "$rowId:$id",
                title = title,
                year = year,
                rating = rating,
                description = desc,
                posterUrl = poster,
                backdropUrl = backdrop,
                isSeries = isSeries,
                platformBadge = spec.badge,
                accentHex = spec.accentHex,
            )
        }
        return RecommendationRow(rowId, spec.rowTitle, spec.badge, spec.accentHex, items)
    }

    private fun formatJwImage(template: String?, profile: String): String? {
        if (template.isNullOrBlank()) return null
        val path = template.replace("{profile}", profile).replace("{format}", "jpg")
        return if (path.startsWith("http")) path else JW_IMG + path
    }

    private suspend fun fetchCinemetaFallback(): List<RecommendationRow> = withContext(Dispatchers.IO) {
        listOf(
            "movie" to Triple("cm_movies", "Trending Movies", 0xFF00E5FFL),
            "series" to Triple("cm_series", "Trending Series", 0xFF7C5CFFL),
        ).mapNotNull { (type, meta) ->
            runCatching {
                val raw = Http.get(Http.client, "https://v3-cinemeta.strem.io/catalog/$type/top.json")
                val arr = JSONObject(raw).optJSONArray("metas") ?: JSONArray()
                val items = (0 until minOf(arr.length(), 16)).mapNotNull { i ->
                    val m = arr.optJSONObject(i) ?: return@mapNotNull null
                    val title = m.optString("name").trim()
                    if (title.isBlank()) return@mapNotNull null
                    RecommendedTitle(
                        id = "${meta.first}:${m.optString("id", i.toString())}",
                        title = title,
                        year = m.optString("releaseInfo").take(4),
                        rating = m.optString("imdbRating").takeIf { it.isNotBlank() && it != "0" }.orEmpty(),
                        description = m.optString("description").trim(),
                        posterUrl = m.optString("poster").takeIf { it.startsWith("http") },
                        backdropUrl = m.optString("background").takeIf { it.startsWith("http") }
                            ?: m.optString("poster").takeIf { it.startsWith("http") },
                        isSeries = type == "series",
                        platformBadge = "TRENDING",
                        accentHex = meta.third,
                    )
                }
                if (items.isEmpty()) null else RecommendationRow(meta.first, meta.second, "TRENDING", meta.third, items)
            }.getOrNull()
        }
    }
}
