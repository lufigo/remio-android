package cz.remio.android

import android.annotation.SuppressLint
import android.os.Bundle
import android.graphics.Color
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import cz.remio.android.ui.RemioApp
import cz.remio.android.ui.RemioTheme
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @javax.inject.Inject lateinit var settings: cz.remio.android.auth.SettingsStore

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val dynamic by settings.dynamicColors.collectAsStateWithLifecycle()
            val mode by settings.theme.collectAsStateWithLifecycle()
            // the system bars follow the theme chosen in the settings, not only the system's: dark icons would vanish on a dark screen
            val dark = when (mode) { "dark" -> true; "light" -> false; else -> isSystemInDarkTheme() }
            DisposableEffect(dark) {
                val bars = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark }
                enableEdgeToEdge(bars, bars)
                onDispose {}
            }
            RemioTheme(dynamic, mode) {
                // without a Surface the text keeps the default black, unreadable on the dark background
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { RemioApp() }
            }
        }
    }

    /** Ctrl+K opens the global search from anywhere (D-111), whatever has the focus. */
    @SuppressLint("RestrictedApi") // lint false positive: overriding Activity.dispatchKeyEvent is public API
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        if (event.keyCode == android.view.KeyEvent.KEYCODE_K && event.isCtrlPressed && !event.isAltPressed && !event.isShiftPressed) {
            if (event.action == android.view.KeyEvent.ACTION_DOWN && event.repeatCount == 0) cz.remio.android.ui.SearchShortcut.presses.tryEmit(Unit)
            return true
        }
        return super.dispatchKeyEvent(event)
    }
}
