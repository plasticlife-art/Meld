package com.meld.youtube

import com.metrolist.innertubex.InnerTubeHttpException
import com.metrolist.innertubex.models.YouTubeClient
import com.metrolist.shared.api.FEED_RESPONSE_LIMIT
import com.metrolist.shared.api.YouTubeResponseParser.findAllObjects
import com.metrolist.shared.api.YouTubeResponseParser.runText
import com.metrolist.shared.api.bodyLimited
import com.metrolist.shared.api.parseDurationSeconds
import com.metrolist.shared.model.ArtistTiny
import com.metrolist.shared.model.SearchFilter
import com.metrolist.shared.model.SearchResultPage
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.settings.BlockedContent
import com.metrolist.shared.state.GlobalInnerTube
import com.metrolist.shared.youtube.logging.YtLogger
import com.metrolist.shared.youtube.playback.PlaybackNetworkStateStore
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

/**
 * Regular YouTube, for what YouTube Music does not have. In a country YouTube Music does not serve, that is
 * everything: it answers every search with no results and withholds the title of every video asked for by id.
 */
object YouTubeVideos {
    private const val TAG = "MeldYouTubeVideos"

    // "Type: Video" of YouTube's own search filters.
    private const val VIDEOS_ONLY = "EgIQAQ%3D%3D"
    private const val MAX_KNOWN = 500
    private const val CONCURRENT_LOOKUPS = 4

    // Videos seen since the app started, so that playing one that was just found costs no lookup.
    private val known = LinkedHashMap<String, SongItem>()
    private val knownLock = Mutex()

    /** Videos for [query], best first. Throws when YouTube cannot be reached. */
    suspend fun search(query: String): List<SongItem> = BlockedContent.filterItems(request(query)).filterIsInstance<SongItem>()

    /** [loaded], what YouTube Music returned for [ids], completed with the videos only regular YouTube describes. */
    suspend fun complete(
        ids: List<String>,
        loaded: List<SongItem>,
    ): List<SongItem> {
        val missing = ids.distinct() - loaded.mapTo(mutableSetOf()) { it.id }
        if (missing.isEmpty() || !PlaybackNetworkStateStore.current.connected) return loaded
        return loaded +
            missing.chunked(CONCURRENT_LOOKUPS).flatMap { ids ->
                coroutineScope { ids.map { async { byId(it) } }.awaitAll() }.filterNotNull()
            }
    }

    /** [page], or the videos of regular YouTube when YouTube Music found no song and no video for [query]. */
    suspend fun orVideos(
        page: SearchResultPage,
        query: String,
        filter: SearchFilter,
    ): SearchResultPage {
        if (page.items.isNotEmpty() || (filter != SearchFilter.SONG && filter != SearchFilter.VIDEO)) return page
        val videos = quietly { search(query) }.orEmpty()
        return if (videos.isEmpty()) page else SearchResultPage(videos)
    }

    /** Searching for a video's id lists that video first; one that was removed is not listed at all. */
    private suspend fun byId(id: String): SongItem? =
        knownLock.withLock { known[id] } ?: quietly { request(id) }?.firstOrNull { it.id == id }

    private suspend fun request(query: String): List<SongItem> {
        val response = GlobalInnerTube.instance.search(YouTubeClient.WEB, query = query, params = VIDEOS_ONLY, setLogin = false)
        if (!response.status.isSuccess()) throw InnerTubeHttpException("video search", response.status)
        val videos = parseYouTubeVideos(response.bodyLimited<JsonObject>(FEED_RESPONSE_LIMIT))
        knownLock.withLock {
            videos.forEach { known[it.id] = it }
            while (known.size > MAX_KNOWN) known.remove(known.keys.first())
        }
        return videos
    }

    private suspend fun <T> quietly(block: suspend () -> T): T? =
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            YtLogger.w(TAG, "YouTube could not be searched: ${e::class.simpleName}")
            null
        }
}

/** The videos of a regular YouTube search response. Live streams have no length and are left out. */
internal fun parseYouTubeVideos(response: JsonElement): List<SongItem> =
    response
        .findAllObjects("videoRenderer")
        .mapNotNull { video ->
            val id = video["videoId"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val title = (video["title"] as? JsonObject).runText() ?: return@mapNotNull null
            val duration = parseDurationSeconds((video["lengthText"] as? JsonObject).runText()) ?: return@mapNotNull null
            val channel = ((video["ownerText"] ?: video["longBylineText"]) as? JsonObject).runText()
            SongItem(
                id = id,
                title = title,
                thumbnail = "https://i.ytimg.com/vi/$id/mqdefault.jpg",
                // Label uploads come from generated channels named "Artist - Topic".
                artists = listOfNotNull(channel?.removeSuffix(" - Topic")?.let { ArtistTiny(id = null, name = it) }),
                album = null,
                duration = duration,
                musicVideoType = "MUSIC_VIDEO_TYPE_UGC",
            )
        }.distinctBy { it.id }
