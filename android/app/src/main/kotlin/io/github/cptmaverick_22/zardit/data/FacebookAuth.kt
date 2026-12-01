package io.github.cptmaverick_22.zardit.data

import android.content.Context
import io.github.cptmaverick_22.zardit.downloader.ZarditParser
import java.io.File

object FacebookAuth {
    private val store = EncryptedCookieStore(
        keyAlias = "zardit_fb_session_key",
        sessionFileName = "fb_session.bin",
        cookieDomain = ".facebook.com",
        tempPrefix = "fb",
        emptyErrorMessage = "No Facebook session saved.",
        allowedCookieNames = setOf("c_user", "xs", "datr", "sb"),
        requiredCookieNames = setOf("c_user", "xs"),
        cookieOrigins = listOf("https://m.facebook.com", "https://www.facebook.com", "https://facebook.com"),
    )

    fun hasSession(context: Context): Boolean = store.hasSession(context)

    fun extractMinimalCookies(rawCookieHeader: String?): Map<String, String> =
        ZarditParser.extractMinimalFacebookCookies(rawCookieHeader)

    fun saveCookies(context: Context, cookies: Map<String, String>) =
        store.saveCookies(context, cookies)

    fun getCookieMap(context: Context): Map<String, String> =
        store.getCookieMap(context)

    fun getCookieHeader(context: Context): String? =
        store.getCookieHeader(context)

    fun <T> withTempCookieFile(context: Context, block: (File) -> T): T =
        store.withTempCookieFile(context, block)

    fun clearSession(context: Context) =
        store.clearSession(context)
}
