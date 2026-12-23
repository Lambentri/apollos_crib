package io.neiam.apolloscrib.introducer

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureScreenRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.neiam.theme.NeiamTheme
import org.neiam.theme.appThemeForKey
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The introducer's screens as PNGs, recorded and not compared, as :app's are:
 * `./gradlew :introducer:testDebugUnitTest -Pscreenshots`, into
 * `introducer/build/outputs/roborazzi/introducer/<NN>-<screen>-<theme>.png`.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-420dpi")
@OptIn(ExperimentalRoborazziApi::class)
class Screenshots(private val theme: String) {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val signedIn = UiState(
        server = "https://crib.example",
        signedIn = true,
        ankyra = listOf("Hallway-Panel" to true, "Iodized-Nutritious-Xenoposeidon" to false)
            .mapIndexed { i, (topic, auto) ->
                Ankyra(
                    i + 1L, topic, auto,
                    "apolloscrib://ankyra?host=crib.example&pass=hunter22&port=1883&tls=0" +
                        "&topic=$topic&user=dff93bf2-12dd-4680-b4b0-77254b95fe48"
                )
            }
    )

    private fun show(ui: UiState) = compose.setContent {
        NeiamTheme(theme = appThemeForKey(theme)) { IntroducerApp(ui, Actions()) }
    }

    private fun capture(name: String) {
        compose.waitForIdle()
        captureScreenRoboImage("build/outputs/roborazzi/introducer/$name-$theme.png")
    }

    @Test
    fun signIn() {
        show(
            UiState(
                server = "https://crib.example",
                methods = Methods(true, "/auth/oidc/neiam/login", "Sign in with NEIAM")
            )
        )
        capture("01-sign-in")
    }

    @Test
    fun ankyra() {
        show(signedIn)
        capture("02-ankyra")
    }

    @Test
    fun introduce() {
        show(signedIn)
        compose.onNodeWithText("Iodized-Nutritious-Xenoposeidon").performClick()
        capture("03-introduce")
    }

    @Test
    fun broker() {
        show(signedIn)
        compose.onNodeWithText("Hallway-Panel").performClick()
        compose.onNodeWithText("Change").performClick()
        capture("04-broker")
    }

    @Test
    fun install() {
        show(signedIn)
        compose.onNodeWithText("Get the app").performClick()
        capture("05-install")
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun themes() = listOf("light", "dark", "her")
    }
}
