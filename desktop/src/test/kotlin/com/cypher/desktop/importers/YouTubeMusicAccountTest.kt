package com.cypher.desktop.importers

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class YouTubeMusicAccountTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `isYouTubeMusicUrl matches only music youtube com host`() {
        assertTrue(YouTubeMusicAccount.isYouTubeMusicUrl("https://music.youtube.com/"))
        assertTrue(YouTubeMusicAccount.isYouTubeMusicUrl("https://music.youtube.com/library/playlists"))
        assertFalse(
            YouTubeMusicAccount.isYouTubeMusicUrl(
                "https://accounts.google.com/ServiceLogin?continue=https%3A%2F%2Fmusic.youtube.com%2F"
            )
        )
        assertFalse(YouTubeMusicAccount.isYouTubeMusicUrl(null))
    }

    @Test
    fun `hasValidYouTubeCookies requires both SAPISID and session token`() {
        assertFalse(YouTubeMusicAccount.hasValidYouTubeCookies("SAPISID=abc"))
        assertFalse(YouTubeMusicAccount.hasValidYouTubeCookies("SID=xyz"))
        assertTrue(YouTubeMusicAccount.hasValidYouTubeCookies("SAPISID=abc; SID=xyz"))
        assertTrue(YouTubeMusicAccount.hasValidYouTubeCookies("__Secure-3PAPISID=abc; __Secure-3PSID=xyz"))
    }

    @Test
    fun `buildSapIsIdAuthHeader produces SAPISIDHASH format`() {
        val header = YouTubeMusicAccount.buildSapIsIdAuthHeader(
            cookie = "SAPISID=secret123; __Secure-3PAPISID=secret3p",
            fallbackSapisid = null,
            timestampSec = 1700000000L
        )
        assertNotNull(header)
        assertTrue(header!!.startsWith("SAPISIDHASH 1700000000_"))
        assertTrue(header.contains("SAPISID3PHASH 1700000000_"))
    }

    @Test
    fun `parsePlaylistsPage extracts playlists and continuation`() {
        val raw = """
            {
              "contents": {
                "singleColumnBrowseResultsRenderer": {
                  "tabs": [{
                    "tabRenderer": {
                      "content": {
                        "sectionListRenderer": {
                          "contents": [{
                            "gridRenderer": {
                              "items": [
                                {
                                  "musicTwoRowItemRenderer": {
                                    "title": {"runs": [{"text": "Mi Mix Nocturno"}]},
                                    "navigationEndpoint": {"browseEndpoint": {"browseId": "VLPL12345"}},
                                    "thumbnailRenderer": {"musicThumbnailRenderer": {"thumbnail": {"thumbnails": [{"url": "https://img/1.jpg"}]}}}
                                  }
                                },
                                {
                                  "musicTwoRowItemRenderer": {
                                    "title": {"runs": [{"text": "Nueva lista"}]},
                                    "navigationEndpoint": {"browseEndpoint": {"browseId": "VLNEW"}}
                                  }
                                }
                              ]
                            }
                          }],
                          "continuations": []
                        }
                      }
                    }
                  }]
                }
              }
            }
        """.trimIndent()
        val parsed = YouTubeMusicAccount.parsePlaylistsPage(json.parseToJsonElement(raw).jsonObject)
        assertEquals(1, parsed.items.size)
        assertEquals("VLPL12345", parsed.items[0].id)
        assertEquals("Mi Mix Nocturno", parsed.items[0].title)
        assertEquals("https://img/1.jpg", parsed.items[0].cover)
    }

    @Test
    fun `parseTracksPage extracts videoId title artist duration and continuation`() {
        val raw = """
            {
              "contents": {
                "singleColumnBrowseResultsRenderer": {
                  "tabs": [{
                    "tabRenderer": {
                      "content": {
                        "sectionListRenderer": {
                          "contents": [{
                            "musicPlaylistShelfRenderer": {
                              "contents": [
                                {
                                  "musicResponsiveListItemRenderer": {
                                    "playlistItemData": {"videoId": "Jb6gcoR266U"},
                                    "flexColumns": [
                                      {"musicResponsiveListItemFlexColumnRenderer": {"text": {"runs": [{"text": "Around the World"}]}}},
                                      {"musicResponsiveListItemFlexColumnRenderer": {"text": {"runs": [{"text": "Daft Punk"}, {"text": " • "}, {"text": "7:10"}]}}}
                                    ]
                                  }
                                },
                                {
                                  "continuationItemRenderer": {
                                    "continuationEndpoint": {"continuationCommand": {"token": "NEXT_PAGE_TOKEN"}}
                                  }
                                }
                              ]
                            }
                          }]
                        }
                      }
                    }
                  }]
                }
              }
            }
        """.trimIndent()
        val parsed = YouTubeMusicAccount.parseTracksPage(json.parseToJsonElement(raw).jsonObject)
        assertEquals(1, parsed.items.size)
        assertEquals("Jb6gcoR266U", parsed.items[0].videoId)
        assertEquals("Around the World", parsed.items[0].title)
        assertEquals("Daft Punk", parsed.items[0].artist)
        assertEquals(430_000L, parsed.items[0].durationMs)
        assertEquals("NEXT_PAGE_TOKEN", parsed.nextContinuation)
    }
}
