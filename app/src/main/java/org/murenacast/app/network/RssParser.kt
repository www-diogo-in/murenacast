package org.murenacast.app.network

import android.util.Xml
import org.murenacast.app.data.EpisodeEntity
import org.murenacast.app.data.PodcastEntity
import org.xmlpull.v1.XmlPullParser
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Locale

data class ParsedFeed(
    val podcast: PodcastEntity,
    val episodes: List<EpisodeEntity>
)

object RssParser {

    private val dateFormats = listOf(
        SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss Z", Locale.US),
        SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", Locale.US),
        SimpleDateFormat("EEE, d MMM yyyy HH:mm:ss Z", Locale.US),
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
    )

    fun parse(feedUrl: String, inputStream: InputStream): ParsedFeed {
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(inputStream, null)

        var channelTitle = feedUrl
        var channelAuthor = ""
        var channelDescription = ""
        var channelArtwork = ""

        val episodes = mutableListOf<EpisodeEntity>()

        var inItem = false
        var itemTitle = ""
        var itemGuid = ""
        var itemDescription = ""
        var itemAudioUrl = ""
        var itemArtwork = ""
        var itemPubDate = System.currentTimeMillis()
        var itemDuration = 0L

        var eventType = parser.eventType
        while (eventType != XmlPullParser.END_DOCUMENT) {
            when (eventType) {
                XmlPullParser.START_TAG -> {
                    val tag = parser.name.lowercase(Locale.ROOT)
                    if (tag == "item") {
                        inItem = true
                        itemTitle = ""
                        itemGuid = ""
                        itemDescription = ""
                        itemAudioUrl = ""
                        itemArtwork = ""
                        itemPubDate = System.currentTimeMillis()
                        itemDuration = 0L
                    } else if (inItem) {
                        when (tag) {
                            "title" -> itemTitle = parser.nextText().trim()
                            "guid" -> itemGuid = parser.nextText().trim()
                            "description", "itunes:summary" -> {
                                val text = parser.nextText().trim()
                                if (itemDescription.isEmpty()) itemDescription = text
                            }
                            "pubdate" -> itemPubDate = parseDate(parser.nextText().trim())
                            "itunes:duration" -> itemDuration = parseDuration(parser.nextText().trim())
                            "enclosure" -> {
                                val type = parser.getAttributeValue(null, "type") ?: ""
                                val url = parser.getAttributeValue(null, "url") ?: ""
                                if (url.isNotBlank() && (type.startsWith("audio") || type.isEmpty() || url.endsWith(".mp3") || url.endsWith(".m4a"))) {
                                    itemAudioUrl = url
                                }
                            }
                            "itunes:image" -> {
                                val href = parser.getAttributeValue(null, "href") ?: ""
                                if (href.isNotBlank()) itemArtwork = href
                            }
                        }
                    } else {
                        when (tag) {
                            "title" -> if (channelTitle == feedUrl) channelTitle = parser.nextText().trim()
                            "itunes:author", "author" -> if (channelAuthor.isEmpty()) channelAuthor = parser.nextText().trim()
                            "description" -> if (channelDescription.isEmpty()) channelDescription = parser.nextText().trim()
                            "itunes:image" -> {
                                val href = parser.getAttributeValue(null, "href") ?: ""
                                if (href.isNotBlank()) channelArtwork = href
                            }
                        }
                    }
                }

                XmlPullParser.END_TAG -> {
                    if (parser.name.equals("item", ignoreCase = true) && inItem) {
                        if (itemAudioUrl.isNotBlank()) {
                            val guid = itemGuid.ifBlank { itemAudioUrl }
                            episodes.add(
                                EpisodeEntity(
                                    guid = guid,
                                    feedUrl = feedUrl,
                                    podcastTitle = channelTitle,
                                    title = itemTitle.ifBlank { "Untitled Episode" },
                                    description = itemDescription,
                                    audioUrl = itemAudioUrl,
                                    artworkUrl = itemArtwork.ifBlank { channelArtwork },
                                    publishedAtMillis = itemPubDate,
                                    durationSeconds = itemDuration
                                )
                            )
                        }
                        inItem = false
                    }
                }
            }
            eventType = parser.next()
        }

        val podcast = PodcastEntity(
            feedUrl = feedUrl,
            title = channelTitle,
            author = channelAuthor,
            description = channelDescription,
            artworkUrl = channelArtwork
        )
        return ParsedFeed(podcast = podcast, episodes = episodes)
    }

    private fun parseDate(raw: String): Long {
        for (fmt in dateFormats) {
            try {
                val parsed = fmt.parse(raw)
                if (parsed != null) return parsed.time
            } catch (_: Exception) {
            }
        }
        return System.currentTimeMillis()
    }

    private fun parseDuration(raw: String): Long {
        if (raw.isBlank()) return 0L
        raw.toLongOrNull()?.let { return it }
        val parts = raw.split(":").mapNotNull { it.toLongOrNull() }
        return when (parts.size) {
            3 -> parts[0] * 3600 + parts[1] * 60 + parts[2]
            2 -> parts[0] * 60 + parts[1]
            1 -> parts[0]
            else -> 0L
        }
    }
}
