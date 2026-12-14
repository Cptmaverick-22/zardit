package io.github.cptmaverick_22.zardit.data

import android.content.Context
import android.os.Build
import com.yausername.youtubedl_android.YoutubeDL
import io.github.cptmaverick_22.zardit.BuildConfig
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object DiagnosticLog {
    private const val MAX_LINES = 80
    private val lines = ArrayDeque<String>(MAX_LINES)
    private val fmt = SimpleDateFormat("HH:mm:ss", Locale.US)

    @Synchronized
    fun log(tag: String, message: String) {
        val clean = redact(message).replace("\n", " | ").take(400)
        val entry = "[${fmt.format(Date())}] [$tag] $clean"
        if (lines.size >= MAX_LINES) {
            lines.removeFirst()
        }
        lines.addLast(entry)
    }

    @Synchronized
    fun buildReport(context: Context): String {
        val engineVer = runCatching { YoutubeDL.getInstance().version(context) }.getOrNull() ?: "unknown"
        val igConnected = InstagramAuth.hasSession(context)
        val fbConnected = FacebookAuth.hasSession(context)
        val abis = Build.SUPPORTED_ABIS.joinToString(", ")
        val shortCommit = BuildConfig.GIT_COMMIT.take(7).ifBlank { "" }
        val appLine = if (shortCommit.isNotEmpty()) {
            "App: v${BuildConfig.VERSION_NAME} ($shortCommit, code ${BuildConfig.VERSION_CODE})"
        } else {
            "App: v${BuildConfig.VERSION_NAME} (code ${BuildConfig.VERSION_CODE})"
        }
        return buildString {
            appendLine("=== Zardit Android Diagnostics ===")
            appendLine(appLine)
            appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE}, SDK ${Build.VERSION.SDK_INT})")
            appendLine("ABIs: $abis")
            appendLine("Engine: $engineVer")
            appendLine("IG Connected: $igConnected | FB Connected: $fbConnected")
            appendLine("--- Recent Log ---")
            if (lines.isEmpty()) {
                appendLine("(no entries yet)")
            } else {
                lines.forEach { appendLine(it) }
            }
        }
    }

    internal fun redact(text: String): String = text
        .replace(
            Regex(
                """\b(sessionid|csrftoken|ds_user_id|c_user|xs|datr|sb|ig_did|mid|rur|ig_nrcb)=[^;\s"'&<>]+""",
                RegexOption.IGNORE_CASE,
            ),
            "$1=<redacted>",
        )
        .replace(
            Regex("""\b(Cookie|Set-Cookie|Authorization)\s*:\s*[^\r\n]+""", RegexOption.IGNORE_CASE),
            "$1: <redacted>",
        )
        .replace(
            Regex(
                """([?&](?:si|pp|feature|igsh|ig_rid|xmt|slof|utm_[A-Za-z0-9_]+|token|auth|access_token|secret|password|sig|signature)=)[^&\s]+""",
                RegexOption.IGNORE_CASE,
            ),
            "$1<redacted>",
        )
        .replace(Regex("""\bBearer\s+[A-Za-z0-9\-._~+/]{20,}=*""", RegexOption.IGNORE_CASE), "Bearer <redacted>")
}
