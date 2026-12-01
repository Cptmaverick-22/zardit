package io.github.cptmaverick_22.zardit.ui.main

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import io.github.cptmaverick_22.zardit.data.FacebookAuth

@Composable
fun FacebookLoginDialog(
    onConnected: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    SocialWebLoginDialog(
        title = "Connect Facebook",
        subtitle = "Encrypted locally on your device · Never shared",
        loadErrorLabel = "Facebook",
        loginUrl = "https://m.facebook.com/login/",
        onCheckFinished = { cm, _ ->
            val combined = listOfNotNull(
                cm.getCookie("https://m.facebook.com"),
                cm.getCookie("https://www.facebook.com"),
            ).joinToString("; ")
            val minimal = FacebookAuth.extractMinimalCookies(combined)
            if (minimal.isNotEmpty()) {
                FacebookAuth.saveCookies(context, minimal)
                true
            } else {
                false
            }
        },
        onConnected = onConnected,
        onDismiss = onDismiss,
    )
}
