package com.example.core.search

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.example.core.security.SecureKeyStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

data class WebSearchResult(
    val index: Int,
    val title: String,
    val url: String,
    val domain: String,
    val snippet: String,
    val provider: String,
    val fetchedAt: Long,
    val extractedExcerpt: String = "",
    val pageBlockedReason: String? = null,
)

data class WebSearchResponse(
    val success: Boolean,
    val querySent: String,
    val providerUsed: String,
    val results: List<WebSearchResult>,
    val groundedSummary: String,
    val fetchedAt: Long,
    val cached: Boolean = false,
    val dataUsageBytes: Long = 0L,
    val errorMessage: String? = null,
    val errorKind: String? = null, // "disabled", "offline", "blocked", "empty"
    val note: String? = null,
)

/**
 * Owner-controlled opt-in Web Search engine (Addendums 7 & 10).
 * - Never sends requests when Online Mode toggle is OFF.
 * - Never invents results, URLs, or citations.
 * - Provider chain: optional keyed (Brave/Tavily/Serper) -> DuckDuckGo Lite -> Wikipedia API.
 * - Fetches top 3 pages to extract readable text; detects paywalls/login walls honestly.
 */
class WebSearchEngine(
    private val context: Context,
    private val keyStore: SecureKeyStore = SecureKeyStore(context),
) {

    fun isNetworkAvailable(): Boolean = runCatching {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }.getOrDefault(false)

    suspend fun search(
        rawQuery: String,
        onlineEnabled: Boolean,
        safeSearch: Boolean,
        preferredProvider: String,
        language: String,
        fetchPages: Boolean = true,
    ): WebSearchResponse = withContext(Dispatchers.IO) {
        val cleanQuery = sanitizeQueryPrivacy(rawQuery)
        val now = System.currentTimeMillis()
        if (!onlineEnabled) {
            return@withContext WebSearchResponse(
                success = false,
                querySent = cleanQuery,
                providerUsed = "NONE (OFFLINE)",
                results = emptyList(),
                groundedSummary = "",
                fetchedAt = now,
                errorKind = "disabled",
                errorMessage = when (language) {
                    "bn" -> "Online Search বন্ধ আছে (অফলাইন মোড)। CONFIG থেকে চালু করতে পারেন, অথবা ফোনের ফাইল সার্চ করতে বলুন।"
                    "banglish" -> "Online Search OFF ache (offline mode). CONFIG e ON kora jay, ba phone er file search korte bolo."
                    else -> "Online Search is OFF (offline mode). Enable it in CONFIG after reading the privacy notice, or ask me to search local files."
                },
            )
        }
        if (cleanQuery.isBlank()) {
            return@withContext WebSearchResponse(
                success = false,
                querySent = "",
                providerUsed = "NONE",
                results = emptyList(),
                groundedSummary = "",
                fetchedAt = now,
                errorKind = "empty",
                errorMessage = "Please provide a search query.",
            )
        }
        if (!isNetworkAvailable()) {
            return@withContext WebSearchResponse(
                success = false,
                querySent = cleanQuery,
                providerUsed = "NONE (NO NETWORK)",
                results = emptyList(),
                groundedSummary = "",
                fetchedAt = now,
                errorKind = "offline",
                errorMessage = when (language) {
                    "bn" -> "ইন্টারনেট নেই (অফলাইন / Airplane mode)। বিকল্প হিসেবে আপনার ফোনের ফাইল ও ডকুমেন্ট সার্চ করতে পারি।"
                    "banglish" -> "Internet nei (offline / airplane mode). Nearest alternative: phone er file/document search korte pari."
                    else -> "No internet connection detected (offline / airplane mode). Nearest alternative: I can search your local files and documents."
                },
            )
        }

        val providerOrder = buildProviderOrder(preferredProvider)
        val errors = mutableListOf<String>()
        var bytesTotal = 0L

        for (provider in providerOrder) {
            val attempt = when (provider) {
                "brave" -> keyStore.readKey("brave")?.let { queryBrave(cleanQuery, it, safeSearch, now) }
                "tavily" -> keyStore.readKey("tavily")?.let { queryTavily(cleanQuery, it, now) }
                "serper" -> keyStore.readKey("serper")?.let { querySerper(cleanQuery, it, now) }
                "duckduckgo" -> queryDuckDuckGoLite(cleanQuery, safeSearch, now)
                "wikipedia" -> queryWikipedia(cleanQuery, language, now)
                else -> null
            } ?: continue

            bytesTotal += attempt.bytes
            if (attempt.results.isNotEmpty()) {
                val enriched = if (fetchPages) {
                    attempt.results.mapIndexed { idx, r ->
                        if (idx < 3 && r.extractedExcerpt.isBlank()) {
                            val page = fetchReadableExcerpt(r.url)
                            bytesTotal += page.bytes
                            r.copy(extractedExcerpt = page.excerpt, pageBlockedReason = page.blockedReason)
                        } else r
                    }
                } else attempt.results

                val summary = buildGroundedSummary(cleanQuery, enriched, language)
                val note = if (cleanQuery.contains("google", ignoreCase = true) || rawQuery.contains("google", ignoreCase = true)) {
                    "Note: Provider used was ${attempt.providerName} (not Google, unless Serper returned Google index)."
                } else if (errors.isNotEmpty()) {
                    "Fallback used after: ${errors.joinToString("; ")}"
                } else null

                return@withContext WebSearchResponse(
                    success = true,
                    querySent = cleanQuery,
                    providerUsed = attempt.providerName,
                    results = enriched,
                    groundedSummary = summary,
                    fetchedAt = now,
                    cached = false,
                    dataUsageBytes = bytesTotal,
                    note = note,
                )
            } else if (!attempt.error.isNullOrBlank()) {
                errors.add("${attempt.providerName}: ${attempt.error}")
            }
        }

        WebSearchResponse(
            success = false,
            querySent = cleanQuery,
            providerUsed = providerOrder.joinToString(" → "),
            results = emptyList(),
            groundedSummary = "",
            fetchedAt = now,
            dataUsageBytes = bytesTotal,
            errorKind = "blocked",
            errorMessage = "Could not retrieve verified results right now (${errors.joinToString("; ").ifBlank { "empty response" }}). No results were invented.",
        )
    }

    private fun buildProviderOrder(preferred: String): List<String> {
        val all = listOf("brave", "tavily", "serper", "duckduckgo", "wikipedia")
        return when (preferred.lowercase(Locale.US)) {
            "duckduckgo" -> listOf("duckduckgo", "wikipedia")
            "wikipedia" -> listOf("wikipedia", "duckduckgo")
            "brave" -> listOf("brave", "duckduckgo", "wikipedia")
            "tavily" -> listOf("tavily", "duckduckgo", "wikipedia")
            "serper" -> listOf("serper", "duckduckgo", "wikipedia")
            else -> all
        }
    }

    private data class ProviderAttempt(
        val providerName: String,
        val results: List<WebSearchResult>,
        val bytes: Long,
        val error: String? = null,
    )

    private fun queryDuckDuckGoLite(query: String, safeSearch: Boolean, now: Long): ProviderAttempt {
        return runCatching {
            val encoded = URLEncoder.encode(query, "UTF-8")
            val kp = if (safeSearch) "1" else "-2"
            val url = URL("https://lite.duckduckgo.com/lite/?q=$encoded&kp=$kp")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 7000
                readTimeout = 8000
                setRequestProperty("User-Agent", "Mozilla/5.0 (Android) GHOST-WORKER/1.0")
            }
            val code = conn.responseCode
            val raw = readStream(if (code in 200..299) conn.inputStream else conn.errorStream)
            val bytes = raw.toByteArray(Charsets.UTF_8).size.toLong()
            if (code == 202 || code == 429 || raw.contains("anomaly", ignoreCase = true)) {
                return ProviderAttempt("DuckDuckGo Lite", emptyList(), bytes, "rate-limited/CAPTCHA (HTTP $code)")
            }
            if (code !in 200..299) {
                return ProviderAttempt("DuckDuckGo Lite", emptyList(), bytes, "HTTP $code")
            }
            val results = parseDuckDuckGoLiteHtml(raw, now)
            ProviderAttempt("DuckDuckGo Lite", results, bytes, if (results.isEmpty()) "no parsable results" else null)
        }.getOrElse { ProviderAttempt("DuckDuckGo Lite", emptyList(), 0L, it.message ?: "network error") }
    }

    private fun queryWikipedia(query: String, lang: String, now: Long): ProviderAttempt {
        return runCatching {
            val host = if (lang == "bn" || query.any { it in '\u0980'..'\u09FF' }) "bn.wikipedia.org" else "en.wikipedia.org"
            val encoded = URLEncoder.encode(query, "UTF-8")
            val url = URL("https://$host/w/api.php?action=query&list=search&srsearch=$encoded&srlimit=5&format=json")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 7000
                readTimeout = 8000
                setRequestProperty("User-Agent", "GHOST-WORKER/1.0 (Android offline-first assistant)")
            }
            val code = conn.responseCode
            val raw = readStream(if (code in 200..299) conn.inputStream else conn.errorStream)
            val bytes = raw.toByteArray(Charsets.UTF_8).size.toLong()
            if (code !in 200..299) {
                return ProviderAttempt("Wikipedia ($host)", emptyList(), bytes, "HTTP $code")
            }
            val arr = JSONObject(raw).optJSONObject("query")?.optJSONArray("search") ?: JSONArray()
            val results = mutableListOf<WebSearchResult>()
            for (i in 0 until arr.length().coerceAtMost(5)) {
                val obj = arr.getJSONObject(i)
                val title = obj.optString("title").trim()
                if (title.isBlank()) continue
                val snippet = stripHtml(obj.optString("snippet"))
                val pageUrl = "https://$host/wiki/" + URLEncoder.encode(title.replace(' ', '_'), "UTF-8")
                results.add(
                    WebSearchResult(
                        index = i + 1,
                        title = title,
                        url = pageUrl,
                        domain = host,
                        snippet = snippet,
                        provider = "Wikipedia API",
                        fetchedAt = now,
                    )
                )
            }
            ProviderAttempt("Wikipedia API", results, bytes, if (results.isEmpty()) "0 hits" else null)
        }.getOrElse { ProviderAttempt("Wikipedia API", emptyList(), 0L, it.message ?: "network error") }
    }

    private fun queryBrave(query: String, apiKey: String, safeSearch: Boolean, now: Long): ProviderAttempt {
        return runCatching {
            val encoded = URLEncoder.encode(query, "UTF-8")
            val safe = if (safeSearch) "moderate" else "off"
            val url = URL("https://api.search.brave.com/res/v1/web/search?q=$encoded&count=5&safesearch=$safe")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 7000
                readTimeout = 8000
                setRequestProperty("Accept", "application/json")
                setRequestProperty("X-Subscription-Token", apiKey)
            }
            val code = conn.responseCode
            val raw = readStream(if (code in 200..299) conn.inputStream else conn.errorStream)
            val bytes = raw.toByteArray(Charsets.UTF_8).size.toLong()
            if (code !in 200..299) return ProviderAttempt("Brave Search", emptyList(), bytes, "HTTP $code")
            val arr = JSONObject(raw).optJSONObject("web")?.optJSONArray("results") ?: JSONArray()
            val list = (0 until arr.length().coerceAtMost(5)).mapNotNull { i ->
                val o = arr.getJSONObject(i)
                val link = o.optString("url")
                if (!link.startsWith("http")) return@mapNotNull null
                WebSearchResult(
                    index = i + 1,
                    title = stripHtml(o.optString("title")),
                    url = link,
                    domain = extractDomain(link),
                    snippet = stripHtml(o.optString("description")),
                    provider = "Brave Search",
                    fetchedAt = now,
                )
            }
            ProviderAttempt("Brave Search", list, bytes)
        }.getOrElse { ProviderAttempt("Brave Search", emptyList(), 0L, it.message ?: "error") }
    }

    private fun queryTavily(query: String, apiKey: String, now: Long): ProviderAttempt {
        return runCatching {
            val url = URL("https://api.tavily.com/search")
            val payload = JSONObject()
                .put("api_key", apiKey)
                .put("query", query)
                .put("max_results", 5)
                .toString()
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 7000
                readTimeout = 8000
                setRequestProperty("Content-Type", "application/json")
            }
            conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val raw = readStream(if (code in 200..299) conn.inputStream else conn.errorStream)
            val bytes = raw.toByteArray(Charsets.UTF_8).size.toLong()
            if (code !in 200..299) return ProviderAttempt("Tavily", emptyList(), bytes, "HTTP $code")
            val arr = JSONObject(raw).optJSONArray("results") ?: JSONArray()
            val list = (0 until arr.length().coerceAtMost(5)).mapNotNull { i ->
                val o = arr.getJSONObject(i)
                val link = o.optString("url")
                if (!link.startsWith("http")) return@mapNotNull null
                WebSearchResult(
                    index = i + 1,
                    title = stripHtml(o.optString("title")),
                    url = link,
                    domain = extractDomain(link),
                    snippet = stripHtml(o.optString("content")).take(280),
                    provider = "Tavily",
                    fetchedAt = now,
                )
            }
            ProviderAttempt("Tavily", list, bytes)
        }.getOrElse { ProviderAttempt("Tavily", emptyList(), 0L, it.message ?: "error") }
    }

    private fun querySerper(query: String, apiKey: String, now: Long): ProviderAttempt {
        return runCatching {
            val url = URL("https://google.serper.dev/search")
            val payload = JSONObject().put("q", query).put("num", 5).toString()
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 7000
                readTimeout = 8000
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("X-API-KEY", apiKey)
            }
            conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val raw = readStream(if (code in 200..299) conn.inputStream else conn.errorStream)
            val bytes = raw.toByteArray(Charsets.UTF_8).size.toLong()
            if (code !in 200..299) return ProviderAttempt("Serper", emptyList(), bytes, "HTTP $code")
            val arr = JSONObject(raw).optJSONArray("organic") ?: JSONArray()
            val list = (0 until arr.length().coerceAtMost(5)).mapNotNull { i ->
                val o = arr.getJSONObject(i)
                val link = o.optString("link")
                if (!link.startsWith("http")) return@mapNotNull null
                WebSearchResult(
                    index = i + 1,
                    title = stripHtml(o.optString("title")),
                    url = link,
                    domain = extractDomain(link),
                    snippet = stripHtml(o.optString("snippet")),
                    provider = "Serper (Google index)",
                    fetchedAt = now,
                )
            }
            ProviderAttempt("Serper (Google index)", list, bytes)
        }.getOrElse { ProviderAttempt("Serper", emptyList(), 0L, it.message ?: "error") }
    }

    private data class PageFetchResult(val excerpt: String, val bytes: Long, val blockedReason: String?)

    private fun fetchReadableExcerpt(urlStr: String): PageFetchResult {
        return runCatching {
            val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 5000
                readTimeout = 6000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "GHOST-WORKER/1.0")
            }
            val code = conn.responseCode
            if (code == 401 || code == 403 || code == 402 || code == 429) {
                return PageFetchResult("", 0L, "page khula jay nai (HTTP $code)")
            }
            val raw = readStream(conn.inputStream, maxChars = 60_000)
            val bytes = raw.toByteArray(Charsets.UTF_8).size.toLong()
            if (raw.contains("paywall", ignoreCase = true) || raw.contains("sign in to continue", ignoreCase = true)) {
                return PageFetchResult("", bytes, "page khula jay nai (login/paywall)")
            }
            val cleaned = stripHtml(raw).take(450)
            PageFetchResult(cleaned, bytes, null)
        }.getOrElse { PageFetchResult("", 0L, "page khula jay nai") }
    }

    private fun readStream(stream: java.io.InputStream?, maxChars: Int = 100_000): String {
        if (stream == null) return ""
        val sb = StringBuilder()
        BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { br ->
            val buf = CharArray(2048)
            while (sb.length < maxChars) {
                val n = br.read(buf)
                if (n <= 0) break
                sb.append(buf, 0, n)
            }
        }
        return sb.toString()
    }

    companion object {
        fun sanitizeQueryPrivacy(raw: String): String {
            return raw.trim()
                .replace(Regex("[\\r\\n]+"), " ")
                .replace(Regex("\\s+"), " ")
                .take(180)
        }

        fun extractDomain(urlStr: String): String = runCatching {
            URL(urlStr).host.removePrefix("www.")
        }.getOrDefault(urlStr.take(28))

        fun stripHtml(html: String): String {
            var s = html
            s = s.replace(Regex("<script[^>]*>.*?</script>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), " ")
            s = s.replace(Regex("<style[^>]*>.*?</style>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), " ")
            s = s.replace(Regex("<nav[^>]*>.*?</nav>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), " ")
            s = s.replace(Regex("<[^>]+>"), " ")
            s = s.replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'").replace("&nbsp;", " ")
            return s.replace(Regex("\\s+"), " ").trim()
        }

        fun parseDuckDuckGoLiteHtml(html: String, fetchedAt: Long): List<WebSearchResult> {
            val linkRegex = Regex("<a[^>]*class=['\"]result-link['\"][^>]*href=['\"]([^'\"]+)['\"][^>]*>(.*?)</a>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
            val snippetRegex = Regex("<td[^>]*class=['\"]result-snippet['\"][^>]*>(.*?)</td>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
            val links = linkRegex.findAll(html).toList()
            val snippets = snippetRegex.findAll(html).map { stripHtml(it.groupValues[1]) }.toList()
            val results = mutableListOf<WebSearchResult>()
            for (i in links.indices.take(5)) {
                val rawHref = links[i].groupValues[1].replace("&amp;", "&")
                val url = if (rawHref.startsWith("//")) "https:$rawHref" else rawHref
                if (!url.startsWith("http")) continue
                val title = stripHtml(links[i].groupValues[2])
                if (title.isBlank()) continue
                results.add(
                    WebSearchResult(
                        index = results.size + 1,
                        title = title,
                        url = url,
                        domain = extractDomain(url),
                        snippet = snippets.getOrNull(i).orEmpty(),
                        provider = "DuckDuckGo Lite",
                        fetchedAt = fetchedAt,
                    )
                )
            }
            return results
        }

        /** Grounds summary strictly in fetched result snippets with [1][2][3] referencing real URLs only. */
        fun buildGroundedSummary(query: String, results: List<WebSearchResult>, language: String): String {
            if (results.isEmpty()) return "No verified online results found for '$query'."
            val header = when (language) {
                "bn" -> "'$query' এর জন্য প্রাপ্ত অনলাইন উৎস (${results.size}):"
                "banglish" -> "'$query' er jonno real online source (${results.size}):"
                else -> "Online sources found for '$query' (${results.size}):"
            }
            return buildString {
                appendLine(header)
                results.forEach { r ->
                    val body = r.snippet.ifBlank { r.extractedExcerpt.take(180) }.ifBlank { r.pageBlockedReason ?: "no snippet" }
                    appendLine("[${r.index}] ${r.title} (${r.domain}) — $body")
                }
            }.trim()
        }

        /** Ensures every [n] citation in a summary maps strictly to a real fetched result URL. */
        fun verifyCitationsOnlyRealUrls(summary: String, results: List<WebSearchResult>): Boolean {
            val validIndices = results.map { it.index }.toSet()
            val cited = Regex("\\[(\\d+)\\]").findAll(summary).mapNotNull { it.groupValues[1].toIntOrNull() }.toSet()
            if (cited.any { it !in validIndices }) return false
            val validUrls = results.map { it.url }.toSet()
            if (results.any { !it.url.startsWith("http://") && !it.url.startsWith("https://") }) return false
            val inlineUrls = Regex("https?://\\S+").findAll(summary).map { it.value.trimEnd('.', ',', ')') }.toList()
            return inlineUrls.all { it in validUrls }
        }

        fun serializeResults(results: List<WebSearchResult>): String {
            val arr = JSONArray()
            results.forEach { r ->
                arr.put(
                    JSONObject()
                        .put("index", r.index)
                        .put("title", r.title)
                        .put("url", r.url)
                        .put("domain", r.domain)
                        .put("snippet", r.snippet)
                        .put("provider", r.provider)
                        .put("fetchedAt", r.fetchedAt)
                        .put("extractedExcerpt", r.extractedExcerpt)
                        .put("pageBlockedReason", r.pageBlockedReason ?: JSONObject.NULL)
                )
            }
            return arr.toString()
        }

        fun deserializeResults(json: String): List<WebSearchResult> = runCatching {
            val arr = JSONArray(json)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                WebSearchResult(
                    index = o.optInt("index", i + 1),
                    title = o.optString("title"),
                    url = o.optString("url"),
                    domain = o.optString("domain"),
                    snippet = o.optString("snippet"),
                    provider = o.optString("provider"),
                    fetchedAt = o.optLong("fetchedAt", 0L),
                    extractedExcerpt = o.optString("extractedExcerpt"),
                    pageBlockedReason = if (o.isNull("pageBlockedReason")) null else o.optString("pageBlockedReason"),
                )
            }
        }.getOrDefault(emptyList())
    }
}
