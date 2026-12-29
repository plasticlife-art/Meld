package com.meld.youtube

import com.metrolist.shared.model.isVideoSong
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class YouTubeVideosTest {
    /** Reduced from a WEB search response of December 2026. The last video is a live stream. */
    @Test
    fun videosAreReadFromASearchResponse() {
        val response =
            """
            {"contents":{"twoColumnSearchResultsRenderer":{"primaryContents":{"sectionListRenderer":{"contents":[
              {"itemSectionRenderer":{"contents":[
                {"videoRenderer":{"videoId":"fJ9rUzIMcZQ",
                  "title":{"runs":[{"text":"Queen – Bohemian Rhapsody (Official Video Remastered)"}]},
                  "lengthText":{"accessibility":{"accessibilityData":{"label":"6 minutes"}},"simpleText":"6:00"},
                  "ownerText":{"runs":[{"text":"Queen Official"}]}}},
                {"videoRenderer":{"videoId":"BZs-Uvjucno",
                  "title":{"runs":[{"text":"Sudno (Boris Ryzhy)"}]},
                  "lengthText":{"simpleText":"1:02:34"},
                  "longBylineText":{"runs":[{"text":"Molchat Doma - Topic"}]}}},
                {"videoRenderer":{"videoId":"jfKfPfyJRdk",
                  "title":{"runs":[{"text":"lofi radio"}]},
                  "ownerText":{"runs":[{"text":"Lofi"}]}}}
              ]}},
              {"continuationItemRenderer":{}}
            ]}}}}}
            """.trimIndent()

        val videos = parseYouTubeVideos(Json.parseToJsonElement(response))

        assertEquals(listOf("fJ9rUzIMcZQ", "BZs-Uvjucno"), videos.map { it.id })
        assertEquals("Queen – Bohemian Rhapsody (Official Video Remastered)", videos[0].title)
        assertEquals(listOf(360L, 3754L), videos.map { it.duration })
        assertEquals(listOf("Queen Official", "Molchat Doma"), videos.map { it.artists.single().name })
        assertTrue(videos.all { it.isVideoSong })
    }
}
