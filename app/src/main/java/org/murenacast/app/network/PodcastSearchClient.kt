package org.murenacast.app.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder

data class PodcastSearchResult(
    val title: String,
    val author: String,
    val feedUrl: String,
    val artworkUrl: String
)

class PodcastSearchClient(private val client: OkHttpClient) {

    suspend fun search(query: String): List<PodcastSearchResult> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return@withContext emptyList()

        val encoded = URLEncoder.encode(trimmed, "UTF-8")
        val url = "https://itunes.apple.com/search?media=podcast&limit=25&term=$encoded"
        val request = Request.Builder().url(url).build()

        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@withContext emptyList()
            val body = response.body?.string() ?: return@withContext emptyList()
            val json = JSONObject(body)
            val results = json.optJSONArray("results") ?: return@withContext emptyList()

            buildList {
                for (i in 0 until results.length()) {
                    val item = results.optJSONObject(i) ?: continue
                    val feedUrl = item.optString("feedUrl", "")
                    if (feedUrl.isBlank()) continue
                    add(
                        PodcastSearchResult(
                            title = item.optString("collectionName", "Unknown Podcast"),
                            author = item.optString("artistName", ""),
                            feedUrl = feedUrl,
                            artworkUrl = item.optString("artworkUrl600", item.optString("artworkUrl100", ""))
                        )
                    )
                }
            }
        }
    }
}
