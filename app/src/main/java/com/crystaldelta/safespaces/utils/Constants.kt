package com.crystaldelta.safespaces.utils

object Constants {
    /** The login page — loaded when there is no valid session. */
    const val BASE_URL = "https://apps.clublearnhub.com/authn/login"

    /** The main dashboard URL — loaded when a valid session cookie is restored. */
    const val HOME_URL = "https://my.clublearnhub.com/dashboard"

    /**
     * The cookie domain shared by apps.clublearnhub.com and my.clublearnhub.com.
     * Cookies must be set on this domain so the WebView sends them to both hosts.
     */
    const val COOKIE_DOMAIN = ".clublearnhub.com"

    /** All origins that should receive the restored cookies. */
    val COOKIE_ORIGINS = listOf(
        "https://apps.clublearnhub.com",
        "https://my.clublearnhub.com"
    )

    const val SPLASH_TIME = 2000L
}

