package io.github.cptmaverick_22.zardit.data

import android.content.Context
import io.github.cptmaverick_22.zardit.downloader.ZarditParser
import java.io.File

object InstagramAuth {
    private val store = EncryptedCookieStore(
        keyAlias = "zardit_ig_session_key",
        sessionFileName = "ig_session.bin",
        cookieDomain = ".instagram.com",
        tempPrefix = "ig",
        emptyErrorMessage = "No Instagram session saved.",
        allowedCookieNames = setOf("sessionid", "csrftoken", "ds_user_id", "mid", "ig_did", "datr", "rur", "ig_nrcb"),
        requiredCookieNames = setOf("sessionid"),
        cookieOrigins = listOf("https://www.instagram.com", "https://instagram.com"),
    )

    fun hasSession(context: Context): Boolean = store.hasSession(context)

    fun extractMinimalCookies(rawCookieHeader: String?): Map<String, String> =
        ZarditParser.extractMinimalInstagramCookies(rawCookieHeader)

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
