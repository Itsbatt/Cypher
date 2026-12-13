package com.cypher.music.ui.components

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.cypher.music.network.YouTubeAccountManager

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun YouTubeLoginDialog(
    accountManager: YouTubeAccountManager,
    accentColor: Color,
    onDismiss: () -> Unit,
    onLoginSuccess: () -> Unit
) {
    var isLoading by remember { mutableStateOf(true) }
    var currentUrl by remember { mutableStateOf(YouTubeAccountManager.YOUTUBE_MUSIC_LOGIN_URL) }
    var webViewInstance by remember { mutableStateOf<WebView?>(null) }
    var isSessionDetected by remember { mutableStateOf(false) }
    var currentDisplayUrl by remember { mutableStateOf("") }
    var completionTriggered by remember { mutableStateOf(false) }
    var bouncedToYouTube by remember { mutableStateOf(false) }

    fun checkAndSaveSession(authUser: String = "0", pageId: String? = null): Boolean {
        val allCookies = YouTubeAccountManager.collectAllYouTubeCookies()
        if (YouTubeAccountManager.hasValidYouTubeCookies(allCookies)) {
            isSessionDetected = true
            accountManager.saveCookies(
                rawCookie = allCookies,
                authUser = authUser,
                pageId = pageId
            )
            return true
        }
        return false
    }

    fun completeWithWebContext(view: WebView?) {
        if (completionTriggered) return
        if (view == null) {
            if (checkAndSaveSession()) {
                completionTriggered = true
                onLoginSuccess()
            }
            return
        }
        val script = """
            (function() {
                try {
                    var c = window.ytcfg;
                    if (!c || typeof c.get !== 'function') return '';
                    return JSON.stringify({
                        loggedIn: !!c.get('LOGGED_IN'),
                        authUser: String(c.get('SESSION_INDEX') || '0'),
                        pageId: String(c.get('DELEGATED_SESSION_ID') || '')
                    });
                } catch (e) {
                    return '';
                }
            })();
        """.trimIndent()

        view.evaluateJavascript(script) { rawResult ->
            if (completionTriggered) return@evaluateJavascript
            var authUser = "0"
            var pageId: String? = null
            var explicitlyLoggedOut = false
            try {
                val unquoted = rawResult?.trim()?.removeSurrounding("\"")
                    ?.replace("\\\"", "\"")
                    ?.replace("\\\\", "\\")
                if (!unquoted.isNullOrBlank() && unquoted.startsWith("{")) {
                    val obj = org.json.JSONObject(unquoted)
                    if (obj.has("loggedIn") && !obj.optBoolean("loggedIn", true)) {
                        explicitlyLoggedOut = true
                    }
                    authUser = obj.optString("authUser", "0").ifBlank { "0" }
                    pageId = obj.optString("pageId", "").takeIf { it.isNotBlank() }
                }
            } catch (_: Exception) {
                // Ignore JS parse errors and rely on cookie check
            }

            val ytCookies = YouTubeAccountManager.collectAllYouTubeCookies()
            val hasLoginInfo = !YouTubeAccountManager.extractCookieValue(ytCookies, "LOGIN_INFO").isNullOrBlank()
            if (explicitlyLoggedOut && !hasLoginInfo) {
                return@evaluateJavascript
            }

            if (checkAndSaveSession(authUser = authUser, pageId = pageId)) {
                completionTriggered = true
                onLoginSuccess()
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .padding(12.dp)
                .clip(RoundedCornerShape(24.dp))
                .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(24.dp)),
            color = Color(0xFF121214)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Header Bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF18181B))
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.08f))
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = "Cerrar",
                                tint = Color.White,
                                modifier = Modifier.size(18.dp)
                            )
                        }

                        Spacer(modifier = Modifier.width(12.dp))

                        Column {
                            Text(
                                text = "Iniciar sesión con Google",
                                color = Color.White,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = if (isSessionDetected) "✓ Sesión lista para sincronizar" else "YouTube Music & InnerTube Sync",
                                color = if (isSessionDetected) accentColor else Color.White.copy(alpha = 0.5f),
                                fontSize = 12.sp,
                                fontWeight = if (isSessionDetected) FontWeight.Bold else FontWeight.Normal
                            )
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (isLoading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                color = accentColor,
                                strokeWidth = 2.dp
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                        }

                        IconButton(
                            onClick = {
                                webViewInstance?.reload()
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Refresh,
                                contentDescription = "Recargar",
                                tint = Color.White.copy(alpha = 0.7f),
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }

                // WebView Container
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .background(Color(0xFF000000))
                ) {
                    AndroidView(
                        factory = { ctx ->
                            WebView(ctx).apply {
                                layoutParams = ViewGroup.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT
                                )
                                settings.apply {
                                    javaScriptEnabled = true
                                    domStorageEnabled = true
                                    userAgentString = "Mozilla/5.0 (Linux; Android 14; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Mobile Safari/537.36"
                                }

                                val cookieManager = CookieManager.getInstance()
                                cookieManager.setAcceptCookie(true)
                                cookieManager.setAcceptThirdPartyCookies(this, true)
                                YouTubeAccountManager.injectConsentCookies()

                                webChromeClient = WebChromeClient()
                                webViewClient = object : WebViewClient() {
                                    override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                        super.onPageStarted(view, url, favicon)
                                        isLoading = true
                                        currentDisplayUrl = view?.url ?: url ?: ""
                                    }

                                    override fun onPageFinished(view: WebView?, url: String?) {
                                        super.onPageFinished(view, url)
                                        isLoading = false
                                        val activeUrl = view?.url ?: url ?: ""
                                        currentDisplayUrl = activeUrl

                                        // If Google completed account login on MyAccount instead of continuing
                                        // to YouTube, bounce through YouTube's sign-in cookie exchange once.
                                        if (YouTubeAccountManager.isGoogleAccountLandingUrl(activeUrl) && !bouncedToYouTube) {
                                            bouncedToYouTube = true
                                            view?.loadUrl(YouTubeAccountManager.YOUTUBE_SIGNIN_BOUNCE_URL)
                                            return
                                        }

                                        // Strict host check: never trigger on `accounts.google.com` or `gds.google.com`
                                        // even when their query string contains `continue=...music.youtube.com`.
                                        if (YouTubeAccountManager.isYouTubeMusicUrl(activeUrl)) {
                                            val ytCookies = YouTubeAccountManager.collectAllYouTubeCookies()
                                            if (YouTubeAccountManager.hasValidYouTubeCookies(ytCookies)) {
                                                isSessionDetected = true
                                                if (!completionTriggered) {
                                                    // Let passive Set-Cookie headers & ytcfg settle before closing
                                                    view?.postDelayed({
                                                        if (!completionTriggered && YouTubeAccountManager.isYouTubeMusicUrl(view.url)) {
                                                            completeWithWebContext(view)
                                                        }
                                                    }, 1500)
                                                }
                                            } else if (!bouncedToYouTube) {
                                                val googleCookies = try {
                                                    CookieManager.getInstance().getCookie("https://accounts.google.com")
                                                } catch (_: Exception) {
                                                    null
                                                }
                                                if (!YouTubeAccountManager.extractSapisid(googleCookies).isNullOrBlank()) {
                                                    bouncedToYouTube = true
                                                    view?.loadUrl(YouTubeAccountManager.YOUTUBE_SIGNIN_BOUNCE_URL)
                                                }
                                            }
                                        }
                                    }

                                    // Keep the login surface restricted to HTTP(S) Google/YouTube hosts and block
                                    // `intent://` or third-party redirects from breaking the WebView session.
                                    override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                                        val reqUrl = request?.url ?: return false
                                        return !YouTubeAccountManager.isAllowedLoginNavigation(reqUrl.scheme, reqUrl.host)
                                    }
                                }

                                loadUrl(currentUrl)
                                webViewInstance = this
                            }
                        },
                        modifier = Modifier.fillMaxSize()
                    )

                    androidx.compose.runtime.DisposableEffect(Unit) {
                        onDispose {
                            completionTriggered = true
                            webViewInstance?.apply {
                                handler?.removeCallbacksAndMessages(null)
                                stopLoading()
                                destroy()
                            }
                            webViewInstance = null
                        }
                    }
                }

                // Bottom Action Bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF18181B))
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (isSessionDetected) "Sesión identificada" else "Accede a tu cuenta",
                        color = Color.White.copy(alpha = 0.6f),
                        fontSize = 12.sp
                    )

                    Button(
                        onClick = {
                            val web = webViewInstance
                            val cur = web?.url ?: currentDisplayUrl
                            if (!YouTubeAccountManager.isYouTubeMusicUrl(cur) && web != null) {
                                // Exchange Google session cookies into .youtube.com and continue to YouTube Music
                                bouncedToYouTube = true
                                web.loadUrl(YouTubeAccountManager.YOUTUBE_SIGNIN_BOUNCE_URL)
                            } else if (YouTubeAccountManager.hasValidYouTubeCookies(YouTubeAccountManager.collectAllYouTubeCookies())) {
                                completeWithWebContext(web)
                            } else {
                                bouncedToYouTube = true
                                web?.loadUrl(YouTubeAccountManager.YOUTUBE_SIGNIN_BOUNCE_URL)
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = accentColor),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(
                            text = if (isSessionDetected || YouTubeAccountManager.isYouTubeMusicUrl(currentDisplayUrl)) "Completar sincronización" else "Ir a YouTube Music",
                            color = Color.Black,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        )
                    }
                }
            }
        }
    }
}
