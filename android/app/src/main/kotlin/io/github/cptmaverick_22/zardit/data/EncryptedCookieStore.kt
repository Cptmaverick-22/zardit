package io.github.cptmaverick_22.zardit.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.webkit.CookieManager
import java.io.File
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Shared AES-GCM Android Keystore persistence for platform session cookies.
 */
internal class EncryptedCookieStore(
    private val keyAlias: String,
    private val sessionFileName: String,
    private val cookieDomain: String,
    private val tempPrefix: String,
    private val emptyErrorMessage: String,
    private val allowedCookieNames: Set<String>,
    private val requiredCookieNames: Set<String>,
    private val cookieOrigins: List<String>,
) {
    fun hasSession(context: Context): Boolean =
        File(context.applicationContext.filesDir, sessionFileName).isFile && getCookieHeader(context) != null

    fun saveCookies(context: Context, cookies: Map<String, String>) {
        if (!requiredCookieNames.all { it in cookies }) return
        val netscape = buildString {
            appendLine("# Netscape HTTP Cookie File")
            val expiry = (System.currentTimeMillis() / 1000L) + 86400L * 90L
            cookies.forEach { (name, value) ->
                if (name in allowedCookieNames && value.isNotBlank()) {
                    appendLine("$cookieDomain\tTRUE\t/\tTRUE\t$expiry\t$name\t$value")
                }
            }
        }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateSecretKey())
        val iv = cipher.iv
        val encrypted = cipher.doFinal(netscape.toByteArray(Charsets.UTF_8))

        val outFile = File(context.applicationContext.filesDir, sessionFileName)
        outFile.outputStream().use { out ->
            out.write(iv)
            out.write(encrypted)
        }
    }

    fun getCookieMap(context: Context): Map<String, String> {
        val file = File(context.applicationContext.filesDir, sessionFileName)
        if (!file.isFile) return emptyMap()
        return runCatching {
            val allBytes = file.readBytes()
            if (allBytes.size <= GCM_IV_LEN) return emptyMap()
            val iv = allBytes.copyOfRange(0, GCM_IV_LEN)
            val ciphertext = allBytes.copyOfRange(GCM_IV_LEN, allBytes.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateSecretKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
            val plaintext = cipher.doFinal(ciphertext)
            try {
                val map = linkedMapOf<String, String>()
                plaintext.toString(Charsets.UTF_8).lineSequence().forEach { line ->
                    if (line.startsWith("#") || line.isBlank()) return@forEach
                    val cols = line.split("\t")
                    if (cols.size >= 7 && cols[5] in allowedCookieNames && cols[6].isNotBlank()) {
                        map[cols[5]] = cols[6]
                    }
                }
                map
            } finally {
                plaintext.fill(0)
            }
        }.getOrDefault(emptyMap())
    }

    fun getCookieHeader(context: Context): String? {
        val map = getCookieMap(context)
        if (!requiredCookieNames.all { it in map }) return null
        return map.entries.joinToString("; ") { "${it.key}=${it.value}" }
    }

    fun <T> withTempCookieFile(context: Context, block: (File) -> T): T {
        val file = File(context.applicationContext.filesDir, sessionFileName)
        require(file.isFile) { emptyErrorMessage }
        val allBytes = file.readBytes()
        require(allBytes.size > GCM_IV_LEN) { "Corrupted session data." }

        val iv = allBytes.copyOfRange(0, GCM_IV_LEN)
        val ciphertext = allBytes.copyOfRange(GCM_IV_LEN, allBytes.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateSecretKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
        val plaintext = cipher.doFinal(ciphertext)

        val temp = File(context.applicationContext.cacheDir, "${tempPrefix}_${UUID.randomUUID()}.txt")
        return try {
            temp.writeBytes(plaintext)
            block(temp)
        } finally {
            plaintext.fill(0)
            if (temp.exists()) {
                runCatching { temp.writeBytes(ByteArray(temp.length().toInt().coerceAtMost(4096))) }
                temp.delete()
            }
        }
    }

    fun clearSession(context: Context) {
        runCatching { File(context.applicationContext.filesDir, sessionFileName).delete() }
        runCatching {
            val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            if (ks.containsAlias(keyAlias)) ks.deleteEntry(keyAlias)
        }
        runCatching {
            val cm = CookieManager.getInstance()
            val namesToExpire = linkedSetOf<String>().apply {
                addAll(allowedCookieNames)
                for (origin in cookieOrigins) {
                    cm.getCookie(origin)
                        ?.split(';')
                        ?.mapNotNull { part -> part.substringBefore('=').trim().takeIf { it.isNotEmpty() } }
                        ?.let(::addAll)
                }
            }
            for (origin in cookieOrigins) {
                for (name in namesToExpire) {
                    cm.setCookie(
                        origin,
                        "$name=; Domain=$cookieDomain; Path=/; Max-Age=0; Expires=Thu, 01 Jan 1970 00:00:00 GMT",
                    )
                    cm.setCookie(
                        origin,
                        "$name=; Path=/; Max-Age=0; Expires=Thu, 01 Jan 1970 00:00:00 GMT",
                    )
                }
            }
            cm.flush()
        }
    }

    private fun getOrCreateSecretKey(): SecretKey {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (ks.getKey(keyAlias, null) as? SecretKey)?.let { return it }

        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            keyAlias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        gen.init(spec)
        return gen.generateKey()
    }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val GCM_IV_LEN = 12
        const val GCM_TAG_BITS = 128
    }
}
