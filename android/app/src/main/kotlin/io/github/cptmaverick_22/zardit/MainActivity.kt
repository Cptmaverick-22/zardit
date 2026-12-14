package io.github.cptmaverick_22.zardit

import android.Manifest
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color as AndroidColor
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.content.ContextCompat
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import io.github.cptmaverick_22.zardit.ui.main.MainScreen
import io.github.cptmaverick_22.zardit.ui.main.MainScreenViewModel
import io.github.cptmaverick_22.zardit.ui.theme.ZarditTheme
import io.github.cptmaverick_22.zardit.ui.theme.resolveDarkTheme

class MainActivity : ComponentActivity() {

    private val viewModel: MainScreenViewModel by viewModels()
    private val legacyStoragePermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.WRITE_EXTERNAL_STORAGE,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                legacyStoragePermLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            }
        }
        handleShareIntent(intent)

        enableEdgeToEdge()
        setContent {
            val uiState by viewModel.uiState.collectAsState()
            val darkTheme = resolveDarkTheme(uiState.themeMode)
            DisposableEffect(darkTheme) {
                enableEdgeToEdge(
                    statusBarStyle = SystemBarStyle.auto(
                        AndroidColor.TRANSPARENT,
                        AndroidColor.TRANSPARENT,
                    ) { darkTheme },
                    navigationBarStyle = if (darkTheme) {
                        SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(
                            AndroidColor.TRANSPARENT,
                            AndroidColor.argb(0x80, 0x1b, 0x1b, 0x1b),
                        )
                    },
                )
                onDispose {}
            }
            ZarditTheme(
                themeMode = uiState.themeMode,
                accentColor = uiState.accentColor,
            ) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                ) {
                    MainScreen(viewModel = viewModel)
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshFfmpegAddonState()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) return
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        val text = runCatching {
            if (!clipboard.hasPrimaryClip()) return@runCatching null
            clipboard.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString()?.take(2048)
        }.getOrNull()
        viewModel.onClipboardTextObserved(text)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleShareIntent(intent)
    }

    private fun handleShareIntent(intent: Intent?) {
        if (intent?.action != Intent.ACTION_SEND) return
        val mime = intent.type?.substringBefore(';')?.trim()?.lowercase()
        if (mime != "text/plain") return
        val rawShared = intent.getStringExtra(Intent.EXTRA_TEXT)?.take(4096) ?: return
        viewModel.handleSharedUrl(rawShared)
    }
}
