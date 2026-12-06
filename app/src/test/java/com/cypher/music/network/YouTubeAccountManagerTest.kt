package com.cypher.music.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class YouTubeAccountManagerTest {

    @Test
    fun `google login urls with music youtube continue param never match youtube music host`() {
        assertFalse(
            YouTubeAccountManager.isYouTubeMusicUrl(
                "https://accounts.google.com/ServiceLogin?service=youtube&continue=https%3A%2F%2Fmusic.youtube.com%2F&hl=es"
            )
        )
        assertFalse(
            YouTubeAccountManager.isYouTubeMusicUrl(
                "https://accounts.google.com/v3/signin/challenge/pwd?continue=https%3A%2F%2Fmusic.youtube.com%2F"
            )
        )
        assertFalse(
            YouTubeAccountManager.isYouTubeMusicUrl(
                "https://gds.google.com/web/chip?continue=https://music.youtube.com/"
            )
        )
        assertFalse(
            YouTubeAccountManager.isYouTubeMusicUrl(
                "https://accounts.youtube.com/accounts/SetSID?ssdc=1&continue=https%3A%2F%2Fmusic.youtube.com%2F"
            )
        )
        assertFalse(
            YouTubeAccountManager.isYouTubeMusicUrl(
                "intent://music.youtube.com/#Intent;scheme=https;package=com.google.android.apps.youtube.music;end"
            )
        )
    }

    @Test
    fun `actual music youtube urls match youtube music host`() {
        assertTrue(YouTubeAccountManager.isYouTubeMusicUrl("https://music.youtube.com/"))
        assertTrue(YouTubeAccountManager.isYouTubeMusicUrl("https://music.youtube.com/library/playlists"))
        assertTrue(YouTubeAccountManager.isYouTubeMusicUrl("https://MUSIC.YOUTUBE.COM/?cbrd=1"))
    }

    @Test
    fun `myaccount google landing url is detected accurately`() {
        assertTrue(YouTubeAccountManager.isGoogleAccountLandingUrl("https://myaccount.google.com/?utm_source=sign_in_no_continue"))
        assertFalse(YouTubeAccountManager.isGoogleAccountLandingUrl("https://accounts.google.com/v3/signin/identifier"))
        assertFalse(YouTubeAccountManager.isGoogleAccountLandingUrl("https://music.youtube.com/"))
    }

    @Test
    fun `login navigation blocks intent scheme and third party domains`() {
        assertFalse(YouTubeAccountManager.isAllowedLoginNavigation("intent", "music.youtube.com"))
        assertFalse(YouTubeAccountManager.isAllowedLoginNavigation("market", "details"))
        assertFalse(YouTubeAccountManager.isAllowedLoginNavigation("https", "evil-youtube.com"))
        assertTrue(YouTubeAccountManager.isAllowedLoginNavigation("https", "accounts.google.com"))
        assertTrue(YouTubeAccountManager.isAllowedLoginNavigation("https", "gds.google.com"))
        assertTrue(YouTubeAccountManager.isAllowedLoginNavigation("https", "www.youtube.com"))
        assertTrue(YouTubeAccountManager.isAllowedLoginNavigation("https", "music.youtube.com"))
    }

    @Test
    fun `cookie validation rejects anonymous or incomplete cookies and accepts real youtube session`() {
        val loggedOutYoutube = "VISITOR_INFO1_LIVE=xyz; YSC=abc; SOCS=CAES; CONSENT=YES+"
        assertFalse(YouTubeAccountManager.hasValidYouTubeCookies(loggedOutYoutube))

        val sapisidOnlyWithoutSession = "SAPISID=abc123/def456; SOCS=CAES; CONSENT=YES+"
        assertFalse(YouTubeAccountManager.hasValidYouTubeCookies(sapisidOnlyWithoutSession))

        val validClassicSession = "SID=sid_tok; HSID=h; SSID=s; SAPISID=sap_tok; LOGIN_INFO=AFmmF2sw"
        assertTrue(YouTubeAccountManager.hasValidYouTubeCookies(validClassicSession))

        val validSecure3PSession = "__Secure-3PSID=sec_sid; __Secure-3PAPISID=sec_sap; SOCS=CAES"
        assertTrue(YouTubeAccountManager.hasValidYouTubeCookies(validSecure3PSession))
    }

    @Test
    fun `sapisid auth header includes 1p and 3p hashes when present`() {
        val cookies = "SAPISID=sap0; __Secure-1PAPISID=sap1; __Secure-3PAPISID=sap3"
        val header = YouTubeAccountManager.buildSapIsIdAuthHeader(
            cookie = cookies,
            fallbackSapisid = null,
            timestampSec = 1700000000L
        )
        assertNotNull(header)
        assertTrue(header!!.contains("SAPISIDHASH 1700000000_"))
        assertTrue(header.contains("SAPISID1PHASH 1700000000_"))
        assertTrue(header.contains("SAPISID3PHASH 1700000000_"))
        assertEquals(3, header.split(" ").count { it.startsWith("SAPISID") })

        assertNull(YouTubeAccountManager.buildSapIsIdAuthHeader(null, null))
    }
}
