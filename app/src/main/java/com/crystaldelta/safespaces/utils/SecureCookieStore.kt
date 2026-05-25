package com.crystaldelta.safespaces.utils

import android.content.Context
import android.util.Base64
import android.util.Log
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first
import org.json.JSONObject

private val Context.dataStore by preferencesDataStore(name = "secure_cookie_store")

object SecureCookieStore {

    private val COOKIE_KEY = stringPreferencesKey("cookies")
    private val IV_KEY = stringPreferencesKey("iv")

    private const val TAG = "SecureCookieStore"

    /**
     * Save the **full** raw cookie header that the WebView returns for a page.
     * This preserves every cookie (session-id, csrf, jwt, user-info, etc.)
     * as a single semicolon-separated string, e.g.:
     *   "edx-jwt-cookie-header-payload=<v>; csrftoken=<v>; sessionid=<v>; …"
     *
     * The string is encrypted with AES/GCM via the Android Keystore.
     */
    suspend fun saveCookies(context: Context, cookieString: String) {
        val cipher = CryptoManager.getEncryptCipher()
        val encrypted = cipher.doFinal(cookieString.toByteArray())

        context.dataStore.edit { prefs ->
            prefs[COOKIE_KEY] = Base64.encodeToString(encrypted, Base64.DEFAULT)
            prefs[IV_KEY] = Base64.encodeToString(cipher.iv, Base64.DEFAULT)
        }
        Log.d(TAG, "Cookies saved (${cookieString.length} chars)")
    }

    /**
     * Returns the stored cookie string if it exists, or null if nothing is stored.
     * Does NOT check expiry here — call [isSessionValid] for that.
     */
    suspend fun getCookies(context: Context): String? {
        val prefs = context.dataStore.data.first()
        val encrypted = prefs[COOKIE_KEY] ?: return null
        val iv = prefs[IV_KEY] ?: return null
        return try {
            val cipher = CryptoManager.getDecryptCipher(Base64.decode(iv, Base64.DEFAULT))
            val decryptedBytes = cipher.doFinal(Base64.decode(encrypted, Base64.DEFAULT))
            String(decryptedBytes)
        } catch (e: Exception) {
            Log.e(TAG, "Decryption failed, clearing session", e)
            clearCookies(context)
            null
        }
    }

    /**
     * Returns a list of individual "key=value" cookie pairs from the stored string.
     */
    suspend fun getCookieList(context: Context): List<String> {
        val raw = getCookies(context) ?: return emptyList()
        return raw.split(";").map { it.trim() }.filter { it.isNotEmpty() }
    }

    /**
     * Checks whether the stored JWT session is still valid (i.e., not expired).
     *
     * The stored string may contain multiple cookies separated by ";".
     * We find the edx-jwt-cookie-header-payload cookie, decode the JWT payload
     * and read the "exp" claim.
     *
     * Returns true if a valid, non-expired JWT is stored; false otherwise.
     */
    suspend fun isSessionValid(context: Context): Boolean {
        val cookieString = getCookies(context) ?: return false

        // Extract the JWT cookie from the full cookie string
        val jwtCookie = cookieString.split(";")
            .map { it.trim() }
            .find { it.startsWith("edx-jwt-cookie-header-payload=") }

        // If we have cookies but no JWT cookie, the session might still work
        // (some pages use sessionid only). Consider valid.
        val jwtValue = if (jwtCookie != null) {
            jwtCookie.substringAfter("=")
        } else {
            // Fall back: maybe the whole string is a single JWT cookie
            if (cookieString.contains("=")) {
                cookieString.substringAfter("=")
            } else {
                cookieString
            }
        }

        return try {
            // JWT format: header.payload.signature  (signature absent in header-payload cookie)
            val parts = jwtValue.split(".")
            if (parts.size < 2) return false

            // Base64 decode payload (pad to multiple of 4)
            val payloadBase64 = parts[1].let { raw ->
                val padded = raw + "=".repeat((4 - raw.length % 4) % 4)
                padded
            }
            val payloadJson = String(Base64.decode(payloadBase64, Base64.URL_SAFE or Base64.NO_WRAP))
            val payload = JSONObject(payloadJson)

            if (!payload.has("exp")) return true  // no expiry claim → assume valid

            val expSeconds = payload.getLong("exp")
            val nowSeconds = System.currentTimeMillis() / 1000
            val valid = expSeconds > nowSeconds
            if (!valid) {
                Log.d(TAG, "JWT expired at $expSeconds, now=$nowSeconds")
            }
            valid
        } catch (e: Exception) {
            Log.e(TAG, "Failed to parse JWT expiry", e)
            false
        }
    }

    suspend fun clearCookies(context: Context) {
        context.dataStore.edit { it.clear() }
        Log.d(TAG, "Cookies cleared")
    }
}
