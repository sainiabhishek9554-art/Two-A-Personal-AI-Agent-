package com.Two.assistant.web

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.Two.assistant.action.ToolExecutionResult
import com.Two.assistant.data.KeyVault
import com.Two.assistant.engine.EngineError
import com.Two.assistant.engine.ModelManager
import com.Two.assistant.engine.ModelNormalizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

object WebTools {
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(18, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val POPULAR_SITES = mapOf(
        "youtube" to "https://www.youtube.com",
        "google" to "https://www.google.com",
        "amazon" to "https://www.amazon.in",
        "flipkart" to "https://www.flipkart.com",
        "wikipedia" to "https://www.wikipedia.org",
        "twitter" to "https://www.twitter.com",
        "x" to "https://www.x.com",
        "reddit" to "https://www.reddit.com",
        "instagram" to "https://www.instagram.com",
        "linkedin" to "https://www.linkedin.com"
    )

    suspend fun webSearch(query: String): ToolExecutionResult = withContext(Dispatchers.IO) {
        val cleanQuery = query.trim()
        if (cleanQuery.isBlank()) {
            return@withContext ToolExecutionResult(status = "error", detail = "Search query cannot be empty.")
        }

        val todayStr = SimpleDateFormat("EEEE, MMMM dd, yyyy, hh:mm a z", Locale.US).format(Date())
        val geminiKey = KeyVault.get(KeyVault.SLOT_GEMINI)

        if (!geminiKey.isNullOrBlank()) {
            val groundedResult = tryGeminiGroundedSearch(geminiKey, cleanQuery, todayStr)
            if (groundedResult != null) {
                return@withContext groundedResult
            }
        }

        // Live HTTP fallback: DuckDuckGo HTML + Google News RSS (works even with Groq-only or no Gemini grounding)
        val liveFallback = tryDirectWebSearch(cleanQuery, todayStr)
        if (liveFallback != null) {
            return@withContext liveFallback
        }

        ToolExecutionResult(
            status = "error",
            detail = "Could not reach the live internet right now for '$cleanQuery'. Please verify Wi-Fi or mobile data."
        )
    }

    suspend fun getLiveUpdates(topic: String = "", category: String = "top"): ToolExecutionResult = withContext(Dispatchers.IO) {
        val todayStr = SimpleDateFormat("EEEE, MMMM dd, yyyy, hh:mm a z", Locale.US).format(Date())
        val cleanTopic = topic.trim()
        val cleanCategory = category.trim().lowercase(Locale.ROOT)

        val geminiKey = KeyVault.get(KeyVault.SLOT_GEMINI)
        if (!geminiKey.isNullOrBlank() && cleanTopic.isNotBlank()) {
            val grounded = tryGeminiGroundedSearch(
                geminiKey,
                "Latest live updates and news today about: $cleanTopic",
                todayStr
            )
            if (grounded != null) return@withContext grounded
        }

        val rssUrl = when {
            cleanTopic.isNotBlank() -> {
                val enc = URLEncoder.encode(cleanTopic, "UTF-8")
                "https://news.google.com/rss/search?q=$enc&hl=en-IN&gl=IN&ceid=IN:en"
            }
            cleanCategory.contains("tech") -> "https://news.google.com/rss/headlines/section/topic/TECHNOLOGY?hl=en-IN&gl=IN&ceid=IN:en"
            cleanCategory.contains("sport") || cleanCategory.contains("cricket") -> "https://news.google.com/rss/headlines/section/topic/SPORTS?hl=en-IN&gl=IN&ceid=IN:en"
            cleanCategory.contains("business") || cleanCategory.contains("finance") -> "https://news.google.com/rss/headlines/section/topic/BUSINESS?hl=en-IN&gl=IN&ceid=IN:en"
            cleanCategory.contains("entertain") -> "https://news.google.com/rss/headlines/section/topic/ENTERTAINMENT?hl=en-IN&gl=IN&ceid=IN:en"
            cleanCategory.contains("world") -> "https://news.google.com/rss/headlines/section/topic/WORLD?hl=en-IN&gl=IN&ceid=IN:en"
            else -> "https://news.google.com/rss?hl=en-IN&gl=IN&ceid=IN:en"
        }

        val headlines = fetchGoogleNewsRss(rssUrl, limit = 8)
        if (headlines.isNotEmpty()) {
            val header = if (cleanTopic.isNotBlank()) "Live updates for '$cleanTopic' ($todayStr):" else "Live top headlines ($todayStr):"
            return@withContext ToolExecutionResult(
                status = "done_verified",
                detail = "$header\n" + headlines.joinToString("\n")
            )
        }

        if (!geminiKey.isNullOrBlank()) {
            val grounded = tryGeminiGroundedSearch(geminiKey, "Top breaking news and live updates today", todayStr)
            if (grounded != null) return@withContext grounded
        }

        ToolExecutionResult(
            status = "error",
            detail = "Unable to fetch live updates right now. Please check your internet connection."
        )
    }

    private suspend fun tryGeminiGroundedSearch(
        geminiKey: String,
        query: String,
        todayStr: String
    ): ToolExecutionResult? {
        val model = ModelManager.resolveModel(ModelManager.Role.GEMINI_TEXT)
        val formattedModel = ModelNormalizer.forGeminiApi(model)

        val reqJson = JSONObject().apply {
            put("contents", JSONArray().put(JSONObject().apply {
                put("parts", JSONArray().put(
                    JSONObject().put(
                        "text",
                        "Current date/time: $todayStr.\nSearch the live internet and provide an accurate, up-to-date factual answer with key figures and sources for: $query"
                    )
                ))
            }))
            put("tools", JSONArray().put(JSONObject().apply {
                put("google_search", JSONObject())
            }))
            put("generationConfig", JSONObject().apply {
                put("maxOutputTokens", 1200)
            })
        }

        return try {
            val request = Request.Builder()
                .url("https://generativelanguage.googleapis.com/v1beta/$formattedModel:generateContent")
                .header("x-goog-api-key", geminiKey)
                .post(reqJson.toString().toRequestBody("application/json".toMediaType()))
                .build()

            httpClient.newCall(request).execute().use { response ->
                val body = response.body?.string() ?: ""
                if (!response.isSuccessful) return null

                val respObj = JSONObject(body)
                val candidates = respObj.optJSONArray("candidates") ?: return null
                if (candidates.length() == 0) return null

                val candidate = candidates.getJSONObject(0)
                val parts = candidate.optJSONObject("content")?.optJSONArray("parts") ?: JSONArray()
                var textAnswer = ""
                for (i in 0 until parts.length()) {
                    val p = parts.getJSONObject(i)
                    if (p.has("text") && !p.optBoolean("thought", false)) {
                        textAnswer += p.getString("text")
                    }
                }
                if (textAnswer.isBlank()) return null

                val sources = mutableListOf<String>()
                val groundingMetadata = candidate.optJSONObject("groundingMetadata")
                val chunks = groundingMetadata?.optJSONArray("groundingChunks")
                if (chunks != null) {
                    for (j in 0 until minOf(chunks.length(), 4)) {
                        val web = chunks.getJSONObject(j).optJSONObject("web")
                        val title = web?.optString("title")
                        val uri = web?.optString("uri")
                        if (!title.isNullOrBlank() && !uri.isNullOrBlank()) {
                            sources.add("$title: $uri")
                        }
                    }
                }

                val detailText = if (sources.isNotEmpty()) {
                    "$textAnswer\n\nSources:\n" + sources.joinToString("\n") { "• $it" }
                } else {
                    textAnswer
                }

                ToolExecutionResult(
                    status = "done_verified",
                    detail = detailText
                )
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun tryDirectWebSearch(query: String, todayStr: String): ToolExecutionResult? {
        val results = mutableListOf<String>()
        val encoded = URLEncoder.encode(query, "UTF-8")

        // 1. DuckDuckGo HTML live search
        try {
            val ddgReq = Request.Builder()
                .url("https://html.duckduckgo.com/html/?q=$encoded")
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0 Mobile Safari/537.36")
                .get()
                .build()
            httpClient.newCall(ddgReq).execute().use { resp ->
                if (resp.isSuccessful) {
                    val html = resp.body?.string() ?: ""
                    val doc = Jsoup.parse(html)
                    val items = doc.select("div.result")
                    for (item in items.take(6)) {
                        val titleEl = item.selectFirst("a.result__a")
                        val snippetEl = item.selectFirst("a.result__snippet, div.result__snippet")
                        val title = titleEl?.text()?.trim().orEmpty()
                        val href = titleEl?.attr("href")?.trim().orEmpty()
                        val snippet = snippetEl?.text()?.trim().orEmpty()
                        if (title.isNotBlank()) {
                            val line = buildString {
                                append("• ").append(title)
                                if (snippet.isNotBlank()) append(" — ").append(snippet)
                                if (href.isNotBlank()) append(" (").append(href).append(")")
                            }
                            results.add(line)
                        }
                    }
                }
            }
        } catch (_: Exception) {}

        // 2. Google News RSS live check for fresh news/current events
        val newsItems = fetchGoogleNewsRss(
            "https://news.google.com/rss/search?q=$encoded&hl=en-IN&gl=IN&ceid=IN:en",
            limit = 4
        )
        if (newsItems.isNotEmpty()) {
            results.add("\nRecent News:")
            results.addAll(newsItems)
        }

        if (results.isEmpty()) return null
        return ToolExecutionResult(
            status = "done_verified",
            detail = "Live web search results for '$query' ($todayStr):\n" + results.joinToString("\n")
        )
    }

    private fun fetchGoogleNewsRss(rssUrl: String, limit: Int): List<String> {
        return try {
            val req = Request.Builder()
                .url(rssUrl)
                .header("User-Agent", "Mozilla/5.0 (Android; Mobile)")
                .get()
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return emptyList()
                val xml = resp.body?.string() ?: return emptyList()
                val doc = Jsoup.parse(xml, "", Parser.xmlParser())
                doc.select("item").take(limit).mapNotNull { item ->
                    val title = item.selectFirst("title")?.text()?.trim().orEmpty()
                    val pubDate = item.selectFirst("pubDate")?.text()?.trim().orEmpty()
                    val link = item.selectFirst("link")?.text()?.trim().orEmpty()
                    if (title.isBlank()) null
                    else buildString {
                        append("• ").append(title)
                        if (pubDate.isNotBlank()) append(" [").append(pubDate).append("]")
                        if (link.isNotBlank()) append(" (").append(link).append(")")
                    }
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun openUrl(context: Context, rawUrl: String): ToolExecutionResult {
        var cleanUrl = rawUrl.trim()
        if (!cleanUrl.startsWith("http://") && !cleanUrl.startsWith("https://")) {
            cleanUrl = "https://$cleanUrl"
        }

        // Scheme security filter: forbid dangerous schemes
        val lower = cleanUrl.lowercase()
        if (lower.startsWith("file:") || lower.startsWith("content:") ||
            lower.startsWith("intent:") || lower.startsWith("javascript:")) {
            return ToolExecutionResult(
                status = "blocked",
                detail = "Restricted URL scheme. Only HTTP and HTTPS addresses are allowed."
            )
        }

        return try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(cleanUrl)).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            context.startActivity(intent)
            ToolExecutionResult(
                status = "done_verified",
                detail = "Opened web page: $cleanUrl"
            )
        } catch (e: Exception) {
            ToolExecutionResult(status = "error", detail = "Could not open URL: ${e.message}")
        }
    }

    fun openWebsite(context: Context, siteName: String): ToolExecutionResult {
        val lower = siteName.trim().lowercase()
        val targetUrl = POPULAR_SITES[lower] ?: "https://www.$lower.com"
        return openUrl(context, targetUrl)
    }

    suspend fun fetchPage(url: String): ToolExecutionResult = withContext(Dispatchers.IO) {
        val lower = url.lowercase().trim()
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) {
            return@withContext ToolExecutionResult(status = "error", detail = "Invalid URL protocol.")
        }

        try {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", "Mozilla/5.0 (Android; Mobile)")
                .get()
                .build()

            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext ToolExecutionResult(status = "error", detail = "HTTP ${response.code} downloading page.")
                }

                // Cap at 1.5MB to avoid memory pressure
                val bytes = response.body?.byteStream()?.readNBytes(1_500_000) ?: ByteArray(0)
                val html = String(bytes, Charsets.UTF_8)
                val doc = Jsoup.parse(html)
                val title = doc.title().trim()
                val text = doc.body().text().take(4500)

                val summary = if (title.isNotBlank()) "Title: $title\n\n$text" else text
                ToolExecutionResult(
                    status = "done_verified",
                    detail = "Extracted page content:\n$summary"
                )
            }
        } catch (e: Exception) {
            ToolExecutionResult(status = "error", detail = "Failed reading page: ${e.message}")
        }
    }
}
