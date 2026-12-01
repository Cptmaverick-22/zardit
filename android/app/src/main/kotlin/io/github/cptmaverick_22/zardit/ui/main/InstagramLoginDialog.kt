package io.github.cptmaverick_22.zardit.ui.main

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import io.github.cptmaverick_22.zardit.data.InstagramAuth

@Composable
fun InstagramLoginDialog(
    onConnected: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    SocialWebLoginDialog(
        title = "Connect Instagram",
        subtitle = "Encrypted on device · Keep open only until login finishes",
        loadErrorLabel = "Instagram",
        loginUrl = "https://www.instagram.com/accounts/login/",
        enableDomDatabase = true,
        onCheckFinished = { cm, url ->
            val raw = cm.getCookie("https://www.instagram.com")
            val minimal = InstagramAuth.extractMinimalCookies(raw)
            val onLoginPage = url?.contains("/accounts/login") == true ||
                url?.contains("/challenge/") == true ||
                url?.contains("/two_factor") == true
            val settled = "ds_user_id" in minimal && !onLoginPage
            if (minimal.isNotEmpty() && (settled || "mid" in minimal)) {
                InstagramAuth.saveCookies(context, minimal)
                true
            } else {
                false
            }
        },
        onConnected = onConnected,
        onDismiss = onDismiss,
    )
}
