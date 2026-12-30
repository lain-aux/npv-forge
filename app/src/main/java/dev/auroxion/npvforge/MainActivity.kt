package dev.auroxion.npvforge

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import dev.auroxion.npvforge.ui.ForgeApp
import dev.auroxion.npvforge.ui.NpvForgeTheme

class MainActivity : ComponentActivity() {

    /** Text handed to the app by another one (share sheet, or a tapped npvt:// link). */
    private var incoming: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        incoming = textFrom(intent)
        setContent {
            NpvForgeTheme {
                ForgeApp(initialText = incoming.orEmpty())
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
    }

    private fun textFrom(intent: Intent?): String? {
        if (intent == null) return null
        return when (intent.action) {
            Intent.ACTION_SEND -> intent.getStringExtra(Intent.EXTRA_TEXT)
            Intent.ACTION_VIEW -> intent.dataString
            else -> null
        }
    }
}
