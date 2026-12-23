package com.example.core.ai

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import java.text.SimpleDateFormat
import java.util.Date

data class SearchResultItem(
    val title: String,
    val snippet: String,
    val domain: String,
    val url: String,
    val fetchedAt: String,
)

data class OnlineSearchResult(
    val query: String,
    val provider: String,
    val items: List<SearchResultItem>,
    val error: String? = null,
)

object OnlineSearchEngine {
    private const val TAG = "OnlineSearchEngine"

    suspend fun searchWeb(query: String): OnlineSearchResult = withContext(Dispatchers.IO) {
        val q = query.trim()
        if (q.isBlank()) {
            return@withContext OnlineSearchResult(q, "None", emptyList(), "Empty query")
        }
        val timestamp = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date())

        // Try DuckDuckGo HTML / Lite endpoint first
        try {
            val encoded = URLEncoder.encode(q, "UTF-8")
            val urlStr = "https://html.duckduckgo.com/html/?q=$encoded"
            val url = URL(urlStr)
            val conn = url.openConnection() as HttpURLConnection
            conn.requestMethod = "GET"
            conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) GHOST-WORKER/1.0")
            conn.connectTimeout = 8000
            conn.readTimeout = 8000
            
            if (conn.responseCode == 200) {
                val html = conn.inputStream.bufferedReader().readText()
                val items = parseDuckDuckGoHtml(html, timestamp)
                if (items.isNotEmpty()) {
                    return@withContext OnlineSearchResult(q, "DuckDuckGo HTML", items)
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "DuckDuckGo search failed: ${e.message}")
        }

        // Fallback to Wikipedia API for encyclopedic queries
        try {
            val encoded = URLEncoder.encode(q, "UTF-8")
            val urlStr = "https://en.wikipedia.org/w/api.php?action=query&list=search&srsearch=$encoded&format=json"
            val url = URL(urlStr)
            val conn = url.openConnection() as HttpURLConnection
            conn.requestMethod = "GET"
            conn.setRequestProperty("User-Agent", "GHOST-WORKER/1.0")
            conn.connectTimeout = 6000
            conn.readTimeout = 6000

            if (conn.responseCode == 200) {
                val json = conn.inputStream.bufferedReader().readText()
                val items = parseWikipediaJson(json, timestamp)
                if (items.isNotEmpty()) {
                    return@withContext OnlineSearchResult(q, "Wikipedia API", items)
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Wikipedia search failed: ${e.message}")
        }

        OnlineSearchResult(q, "None", emptyList(), "Network unavailable or query blocked in region.")
    }

    private fun parseDuckDuckGoHtml(html: String, timestamp: String): List<SearchResultItem> {
        val list = mutableListOf<SearchResultItem>()
        try {
            val resultRegex = Regex("<a class=\"result__snippet\"[^>]*>(.*?)</a>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
            val titleRegex = Regex("<a class=\"result__url\"[^>]*>(.*?)</a>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
            
            val snippets = resultRegex.findAll(html).map { cleanHtml(it.groupValues[1]) }.toList()
            val urls = titleRegex.findAll(html).map { cleanHtml(it.groupValues[1]) }.toList()

            for (i in 0 until minOf(snippets.size, urls.size, 5)) {
                val u = urls[i]
                val domain = extractDomain(u)
                list.add(
                    SearchResultItem(
                        title = domain,
                        snippet = snippets[i],
                        domain = domain,
                        url = if (u.startsWith("http")) u else "https://$u",
                        fetchedAt = timestamp,
                    )
                )
            }
        } catch (e: Exception) {
            Log.w(TAG, "Error parsing DDG HTML: ${e.message}")
        }
        return list
    }

    private fun parseWikipediaJson(json: String, timestamp: String): List<SearchResultItem> {
        val list = mutableListOf<SearchResultItem>()
        try {
            val searchRegex = Regex("\"title\":\"([^\"]+)\".*?\"snippet\":\"([^\"]+)\"", RegexOption.IGNORE_CASE)
            searchRegex.findAll(json).take(4).forEach { match ->
                val title = unescapeJson(match.groupValues[1])
                val snippet = cleanHtml(unescapeJson(match.groupValues[2]))
                val urlTitle = URLEncoder.encode(title.replace(' ', '_'), "UTF-8")
                list.add(
                    SearchResultItem(
                        title = title,
                        snippet = snippet,
                        domain = "en.wikipedia.org",
                        url = "https://en.wikipedia.org/wiki/$urlTitle",
                        fetchedAt = timestamp,
                    )
                )
            }
        } catch (e: Exception) {
            Log.w(TAG, "Error parsing Wikipedia JSON: ${e.message}")
        }
        return list
    }

    private fun cleanHtml(raw: String): String {
        return raw.replace(Regex("<[^>]*>"), "").replace("&quot;", "\"").replace("&amp;", "&").replace("&#39;", "'").trim()
    }

    private fun unescapeJson(s: String): String {
        return s.replace("\\u0026", "&").replace("\\\"", "\"").replace("\\\\", "\\")
    }

    private fun extractDomain(url: String): String {
        return try {
            val host = URL(if (url.startsWith("http")) url else "https://$url").host
            host.removePrefix("www.")
        } catch (e: Exception) {
            "web.search"
        }
    }
}
