package com.cypher.music.network

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import android.webkit.CookieManager
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.net.URI
import java.security.GeneralSecurityException
import java.security.MessageDigest

data class YouTubeAccountSession(
    val isLoggedIn: Boolean = false,
    val accountEmail: String? = null,
    val cookie: String? = null,
    val sapisid: String? = null,
    val authUser: String = "0",
    val pageId: String? = null,
    val lastSyncTimestamp: Long = 0L
)

class YouTubeAccountManager(private val context: Context) {
    companion object {
        private const val TAG = "YouTubeAccountManager"

        const val YOUTUBE_SIGNIN_BOUNCE_URL =
            "https://www.youtube.com/signin?action_handle_signin=true&app=desktop&hl=es&next=https%3A%2F%2Fmusic.youtube.com%2F"

        const val YOUTUBE_MUSIC_LOGIN_URL =
            "https://accounts.google.com/ServiceLogin?ltmpl=music&service=youtube&uilel=3&passive=true" +
                "&continue=https%3A%2F%2Fwww.youtube.com%2Fsignin%3Faction_handle_signin%3Dtrue%26app%3Ddesktop%26hl%3Des%26next%3Dhttps%253A%252F%252Fmusic.youtube.com%252F&hl=es"

        fun extractHost(url: String?): String? {
            if (url.isNullOrBlank()) return null
            return try {
                val uri = URI(url.trim())
                val scheme = uri.scheme?.lowercase() ?: return null
                if (scheme != "https" && scheme != "http") return null
                uri.host?.lowercase()?.removePrefix(".")
            } catch (_: Exception) {
                null
            }
        }

        /**
         * True only when the navigated document itself lives on `music.youtube.com` over HTTP(S).
         * Google login pages carry `continue=https%3A%2F%2Fmusic.youtube.com%2F` in their query
         * string, so substring checks falsely match while the user is still on `accounts.google.com`
         * or `gds.google.com`.
         */
        fun isYouTubeMusicUrl(url: String?): Boolean =
            extractHost(url) == "music.youtube.com"

        /**
         * Detects when Google finishes authentication on `myaccount.google.com` instead of
         * following the `continue` parameter back to YouTube Music.
         */
        fun isGoogleAccountLandingUrl(url: String?): Boolean =
            extractHost(url) == "myaccount.google.com"

        fun isAllowedLoginNavigation(scheme: String?, host: String?): Boolean {
            val cleanScheme = scheme?.lowercase() ?: return false
            if (cleanScheme != "https" && cleanScheme != "http") return false
            val cleanHost = host?.lowercase() ?: return false
            return cleanHost == "google.com" || cleanHost.endsWith(".google.com") ||
                cleanHost == "youtube.com" || cleanHost.endsWith(".youtube.com") ||
                cleanHost.endsWith(".gstatic.com") ||
                cleanHost.endsWith(".googleusercontent.com")
        }

        fun extractSapisid(cookies: String?): String? {
            if (cookies.isNullOrBlank()) return null
            return extractCookieValue(cookies, "SAPISID")
                ?: extractCookieValue(cookies, "__Secure-3PAPISID")
                ?: extractCookieValue(cookies, "__Secure-1PAPISID")
        }

        /**
         * Verifies that `.youtube.com` / `music.youtube.com` cookies carry a real authenticated
         * YouTube session (both an API-hash token and a YouTube session identifier).
         */
        fun hasValidYouTubeCookies(youtubeCookies: String?): Boolean {
            if (youtubeCookies.isNullOrBlank()) return false
            val sapisid = extractSapisid(youtubeCookies)
            if (sapisid.isNullOrBlank()) return false

            val hasSessionToken = !extractCookieValue(youtubeCookies, "LOGIN_INFO").isNullOrBlank() ||
                !extractCookieValue(youtubeCookies, "__Secure-3PSID").isNullOrBlank() ||
                !extractCookieValue(youtubeCookies, "__Secure-1PSID").isNullOrBlank() ||
                !extractCookieValue(youtubeCookies, "SID").isNullOrBlank()
            return hasSessionToken
        }

        fun extractCookieValue(cookies: String, key: String): String? {
            val parts = cookies.split(";")
            for (part in parts) {
                val trimmed = part.trim()
                if (trimmed.startsWith("$key=")) {
                    return trimmed.substring(key.length + 1).trim()
                }
            }
            return null
        }

        fun mergeCookies(vararg cookieStrings: String?): String {
            val map = linkedMapOf<String, String>()
            for (cs in cookieStrings) {
                if (cs.isNullOrBlank()) continue
                val parts = cs.split(";")
                for (part in parts) {
                    val trimmed = part.trim()
                    val eqIdx = trimmed.indexOf('=')
                    if (eqIdx > 0) {
                        val k = trimmed.substring(0, eqIdx).trim()
                        val v = trimmed.substring(eqIdx + 1).trim()
                        map[k] = v
                    }
                }
            }
            return map.entries.joinToString("; ") { "${it.key}=${it.value}" }
        }

        fun injectConsentCookies() {
            try {
                val cm = CookieManager.getInstance()
                cm.setCookie("https://youtube.com", "SOCS=CAESEwgDEgk2OTg1MjY2NzMaAmVzIAEaBgiA_LuuBg; domain=.youtube.com; path=/")
                cm.setCookie("https://music.youtube.com", "SOCS=CAESEwgDEgk2OTg1MjY2NzMaAmVzIAEaBgiA_LuuBg; domain=.youtube.com; path=/")
                cm.setCookie("https://www.youtube.com", "SOCS=CAESEwgDEgk2OTg1MjY2NzMaAmVzIAEaBgiA_LuuBg; domain=.youtube.com; path=/")
                cm.setCookie("https://youtube.com", "CONSENT=YES+; domain=.youtube.com; path=/")
                cm.setCookie("https://music.youtube.com", "CONSENT=YES+; domain=.youtube.com; path=/")
                cm.flush()
            } catch (e: Exception) {
                // Ignore
            }
        }

        /**
         * Collects cookies strictly from YouTube domains (`youtube.com` and `music.youtube.com`).
         * Never merge `accounts.google.com` cookies here: Google sets its own `SAPISID`/`SID`
         * right after password submission before YouTube's session is established, which would
         * both trigger premature login detection and send invalid cookies to InnerTube.
         */
        fun collectAllYouTubeCookies(): String {
            val cm = CookieManager.getInstance()
            injectConsentCookies()
            try {
                cm.flush()
            } catch (_: Exception) {
                // Ignore
            }
            val yt = cm.getCookie("https://youtube.com")
            val mYt = cm.getCookie("https://m.youtube.com")
            val wwwYt = cm.getCookie("https://www.youtube.com")
            val music = cm.getCookie("https://music.youtube.com")
            var merged = mergeCookies(yt, mYt, wwwYt, music)
            if (merged.isNotBlank() && !merged.contains("SOCS=")) {
                merged += "; SOCS=CAESEwgDEgk2OTg1MjY2NzMaAmVzIAEaBgiA_LuuBg; CONSENT=YES+"
            }
            return merged
        }

        fun buildSapIsIdAuthHeader(
            cookie: String?,
            fallbackSapisid: String?,
            origin: String = "https://music.youtube.com",
            timestampSec: Long = System.currentTimeMillis() / 1000
        ): String? {
            val sapisid = cookie?.let { extractCookieValue(it, "SAPISID") } ?: fallbackSapisid
            val sapisid1p = cookie?.let { extractCookieValue(it, "__Secure-1PAPISID") }
            val sapisid3p = cookie?.let { extractCookieValue(it, "__Secure-3PAPISID") }

            val primary = sapisid ?: sapisid3p ?: sapisid1p ?: return null
            fun hashToken(secret: String): String {
                val payload = "$timestampSec $secret $origin"
                val md = MessageDigest.getInstance("SHA-1")
                val digest = md.digest(payload.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
                return "${timestampSec}_$digest"
            }

            val parts = mutableListOf("SAPISIDHASH ${hashToken(primary)}")
            if (!sapisid1p.isNullOrBlank()) {
                parts.add("SAPISID1PHASH ${hashToken(sapisid1p)}")
            }
            if (!sapisid3p.isNullOrBlank()) {
                parts.add("SAPISID3PHASH ${hashToken(sapisid3p)}")
            }
            return parts.joinToString(" ")
        }
    }

    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val prefsLock = Any()

    @Volatile
    private var activeUserId: String = "default"
    @Volatile
    private var prefs: SharedPreferences = context.getSharedPreferences("yt_account_default", Context.MODE_PRIVATE)

    private val _session = MutableStateFlow(YouTubeAccountSession())
    val session: StateFlow<YouTubeAccountSession> = _session.asStateFlow()

    init {
        ioScope.launch {
            val resolved = synchronized(prefsLock) {
                createEncryptedPrefs(activeUserId).also { prefs = it }
            }
            _session.value = loadSession(resolved)
        }
    }

    private fun buildEncryptedPrefs(userId: String): SharedPreferences {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()

        return EncryptedSharedPreferences.create(
            context,
            "yt_secure_account_$userId",
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    private fun createEncryptedPrefs(userId: String): SharedPreferences {
        return try {
            val securePrefs = try {
                buildEncryptedPrefs(userId)
            } catch (ge: GeneralSecurityException) {
                Log.w(TAG, "Corrupt EncryptedSharedPreferences for $userId (${ge.javaClass.simpleName}), recreating...", ge)
                runCatching { context.deleteSharedPreferences("yt_secure_account_$userId") }
                buildEncryptedPrefs(userId)
            }

            // Migrate legacy plain text prefs if exists
            val legacyPrefs = context.getSharedPreferences("yt_account_$userId", Context.MODE_PRIVATE)
            val legacyCookie = legacyPrefs.getString("cookie", null)
            if (!legacyCookie.isNullOrBlank() && !securePrefs.contains("cookie")) {
                securePrefs.edit()
                    .putString("cookie", legacyCookie)
                    .putString("sapisid", legacyPrefs.getString("sapisid", null))
                    .putString("email", legacyPrefs.getString("email", null))
                    .putLong("last_sync", legacyPrefs.getLong("last_sync", 0L))
                    .apply()
                legacyPrefs.edit().clear().apply()
                Log.d(TAG, "Migrated legacy YouTube account credentials to EncryptedSharedPreferences for user $userId")
            }
            securePrefs
        } catch (e: Exception) {
            Log.w(TAG, "EncryptedSharedPreferences initialization failed (${e.message}), using fallback private prefs", e)
            context.getSharedPreferences("yt_account_$userId", Context.MODE_PRIVATE)
        }
    }

    fun setUserId(userId: String) {
        val normalized = userId.trim().lowercase().ifEmpty { "default" }
        activeUserId = normalized
        ioScope.launch {
            val resolved = synchronized(prefsLock) {
                createEncryptedPrefs(normalized).also { prefs = it }
            }
            _session.value = loadSession(resolved)
        }
    }

    private fun loadSession(targetPrefs: SharedPreferences = prefs): YouTubeAccountSession {
        val cookie = targetPrefs.getString("cookie", null)
        val sapisid = targetPrefs.getString("sapisid", null)
        val email = targetPrefs.getString("email", null)
        val authUser = targetPrefs.getString("auth_user", "0").orEmpty().ifBlank { "0" }
        val pageId = targetPrefs.getString("page_id", null)?.takeIf { it.isNotBlank() }
        val syncTime = targetPrefs.getLong("last_sync", 0L)
        val isLoggedIn = !cookie.isNullOrBlank() && !sapisid.isNullOrBlank()
        return YouTubeAccountSession(
            isLoggedIn = isLoggedIn,
            accountEmail = email,
            cookie = cookie,
            sapisid = sapisid,
            authUser = authUser,
            pageId = pageId,
            lastSyncTimestamp = syncTime
        )
    }

    fun saveCookies(
        rawCookie: String,
        accountEmail: String? = null,
        authUser: String = "0",
        pageId: String? = null
    ) {
        var cleanCookie = rawCookie
        if (!cleanCookie.contains("SOCS=")) {
            cleanCookie = "$cleanCookie; SOCS=CAESEwgDEgk2OTg1MjY2NzMaAmVzIAEaBgiA_LuuBg; CONSENT=YES+"
        }

        val sapisid = extractSapisid(cleanCookie)
            ?: extractCookieValue(cleanCookie, "APISID")
        val normalizedAuthUser = authUser.trim().ifEmpty { "0" }
        val normalizedPageId = pageId?.trim()?.takeIf { it.isNotEmpty() }

        prefs.edit()
            .putString("cookie", cleanCookie)
            .putString("sapisid", sapisid)
            .putString("email", accountEmail ?: "Cuenta de Google vinculada")
            .putString("auth_user", normalizedAuthUser)
            .putString("page_id", normalizedPageId)
            .apply()

        _session.value = YouTubeAccountSession(
            isLoggedIn = !sapisid.isNullOrBlank(),
            accountEmail = accountEmail ?: "Cuenta de Google vinculada",
            cookie = cleanCookie,
            sapisid = sapisid,
            authUser = normalizedAuthUser,
            pageId = normalizedPageId,
            lastSyncTimestamp = prefs.getLong("last_sync", 0L)
        )
    }

    fun updateSyncTimestamp() {
        val now = System.currentTimeMillis()
        prefs.edit().putLong("last_sync", now).apply()
        _session.value = _session.value.copy(lastSyncTimestamp = now)
    }

    fun logout() {
        try {
            CookieManager.getInstance().removeAllCookies(null)
            CookieManager.getInstance().flush()
        } catch (e: Exception) {
            // Ignore
        }
        prefs.edit().clear().apply()
        _session.value = YouTubeAccountSession()
    }

    fun getInnerTubeAuthHeader(): String? {
        val current = _session.value
        return buildSapIsIdAuthHeader(current.cookie, current.sapisid)
    }
}
