package dev.auroxion.npvforge

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import dev.auroxion.npvforge.ui.ForgeApp
import dev.auroxion.npvforge.ui.NpvForgeTheme
import java.io.File
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Renders the screen on the JVM and writes PNGs.
 *
 * There is no emulator on the build machine, so this is how the layout gets
 * looked at before the APK reaches a phone: Robolectric draws the real Compose
 * tree with native graphics, and the bitmaps are the evidence. The second test
 * drives the app the way a person would — type a link, press Convert — so the
 * picture is of the conversion actually having run, not of a mock state.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xhdpi")
class ScreenshotTest {

    @get:Rule
    val compose = createComposeRule()

    private fun capture(name: String) {
        val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
        File("/tmp/$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun homeScreen() {
        compose.setContent {
            NpvForgeTheme(dynamicColour = false, darkTheme = false) { ForgeApp() }
        }
        compose.waitForIdle()
        // The empty state fades in on a short delay; the test clock has to be
        // advanced past it, or the picture is of a screen that has not settled.
        compose.mainClock.advanceTimeBy(900)
        compose.waitForIdle()
        capture("npv-forge-home")
    }

    @Test
    fun convertedLinks() {
        compose.setContent {
            NpvForgeTheme(dynamicColour = false, darkTheme = false) { ForgeApp() }
        }
        compose.onNodeWithText("Paste a link or a config").performTextInput(
            "vless://11111111-2222-3333-4444-555555555555@sg1.example.net:443" +
                "?encryption=none&security=tls&type=ws&path=%2Fws&sni=sg1.example.net#SG%20premium\n" +
                "vmess://eyJ2IjoiMiIsInBzIjoiSlAgbm9kZSIsImFkZCI6ImpwLmV4YW1wbGUubmV0IiwicG9ydCI6IjQ0MyIsImlkIjoiYWJjZC0xMjM0IiwibmV0Ijoid3MiLCJob3N0IjoianAuZXhhbXBsZS5uZXQiLCJwYXRoIjoiL3ZtZXNzIiwidGxzIjoidGxzIiwic25pIjoianAuZXhhbXBsZS5uZXQifQ=="
        )
        compose.onNodeWithText("Convert").performClick()
        compose.waitUntil(10_000) {
            compose.onAllNodesWithText("2 configs").fetchSemanticsNodes().isNotEmpty()
        }
        compose.waitForIdle()
        capture("npv-forge-results")
    }
}
