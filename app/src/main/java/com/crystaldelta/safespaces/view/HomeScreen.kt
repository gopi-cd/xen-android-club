package com.crystaldelta.safespaces.view

import android.app.Activity
import android.util.Log
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.crystaldelta.safespaces.R
import com.crystaldelta.safespaces.utils.Constants
import com.crystaldelta.safespaces.utils.SecureCookieStore
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val TAG = "HomeScreen"

/** URLs that indicate the user has been logged out or the session has expired. */
private val LOGIN_URLS = listOf(
    "authn/login",
    "/login",
    "/signin"
)
private const val LOGOUT_URL = "https://my.clublearnhub.com/logout"

@Composable
fun HomeScreen() {
    var webView: WebView? by remember { mutableStateOf(null) }
    var backPressCount by remember { mutableIntStateOf(0) }
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    // Reset backPressCount after 2 seconds
    if (backPressCount > 0) {
        LaunchedEffect(key1 = backPressCount) {
            delay(2000)
            backPressCount = 0
        }
    }

    // Handle Back Button
    BackHandler {
        if (webView?.canGoBack() == true) {
            webView?.goBack()
        } else {
            if (backPressCount == 1) {
                (context as? Activity)?.finish()
            } else {
                backPressCount++
                Toast.makeText(context, R.string.exit_message, Toast.LENGTH_SHORT).show()
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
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
                    }
                    requestFocus()

                    // Enable cookies
                    val cookieManager = CookieManager.getInstance()
                    cookieManager.setAcceptCookie(true)
                    cookieManager.setAcceptThirdPartyCookies(this, true)

                    // Restore encrypted session cookies before loading
                    lifecycleOwner.lifecycleScope.launch {
                        val cookieList = SecureCookieStore.getCookieList(ctx)
                        if (cookieList.isNotEmpty()) {
                            // Set each cookie individually on ALL required origins
                            // so the WebView sends them to both apps. and my. subdomains
                            for (origin in Constants.COOKIE_ORIGINS) {
                                for (cookie in cookieList) {
                                    // Append Domain so the cookie is scoped correctly
                                    val fullCookie = "$cookie; Domain=${Constants.COOKIE_DOMAIN}; Path=/"
                                    cookieManager.setCookie(origin, fullCookie)
                                }
                            }
                            cookieManager.flush()
                            Log.d(TAG, "Session cookies restored (${cookieList.size} cookies)")
                        }
                        loadUrl(Constants.HOME_URL)
                    }

                    webChromeClient = WebChromeClient()
                    webViewClient = object : WebViewClient() {

                        override fun shouldOverrideUrlLoading(
                            view: WebView?,
                            request: WebResourceRequest?
                        ): Boolean {
                            val url = request?.url?.toString() ?: return false

                            // Detect explicit logout
                            if (url.equals(LOGOUT_URL, ignoreCase = true)) {
                                lifecycleOwner.lifecycleScope.launch {
                                    clearSession(ctx)
                                }
                            }
                            return false  // let the WebView handle navigation
                        }

                        override fun onPageFinished(view: WebView?, url: String?) {
                            super.onPageFinished(view, url)
                            if (url == null) return

                            val rawCookies = CookieManager.getInstance().getCookie(url) ?: ""
                            Log.d(TAG, "onPageFinished url=$url cookies=$rawCookies")

                            // If the page has landed on a login URL the session is gone
                            val isLoginPage = LOGIN_URLS.any { url.contains(it, ignoreCase = true) }
                            if (isLoginPage) {
                                lifecycleOwner.lifecycleScope.launch {
                                    clearSession(ctx)
                                }
                                return
                            }

                            // Save ALL cookies whenever we see the JWT auth cookie.
                            // This ensures session-id, csrf, user-info etc. are also persisted.
                            val hasJwt = rawCookies.split(";")
                                .map { it.trim() }
                                .any { it.startsWith("edx-jwt-cookie-header-payload=") }

                            if (hasJwt) {
                                Log.d(TAG, "JWT cookie found — saving full cookie string")
                                lifecycleOwner.lifecycleScope.launch {
                                    // Store the FULL raw cookie string (all cookies)
                                    SecureCookieStore.saveCookies(ctx, rawCookies.trim())
                                }
                            }
                        }
                    }

                    webView = this
                }
            },
            update = { webView = it },
            modifier = Modifier.matchParentSize()
        )
    }
}

/**
 * Clears stored cookies, purges WebView cookies, and forces a reload to the login page.
 */
private suspend fun clearSession(context: android.content.Context) {
    SecureCookieStore.clearCookies(context)
    CookieManager.getInstance().removeAllCookies(null)
    CookieManager.getInstance().flush()
    Log.d(TAG, "Session cleared")
}

