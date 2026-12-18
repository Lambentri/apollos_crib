package io.neiam.apolloscrib.screenshots

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterViewFlipper
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.RemoteViewsService
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasText
import androidx.activity.compose.setContent
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import io.neiam.apolloscrib.R
import io.neiam.apolloscrib.data.Settings
import io.neiam.apolloscrib.data.VisionStore
import io.neiam.apolloscrib.data.WallClock
import io.neiam.apolloscrib.feed.FeedPage
import io.neiam.apolloscrib.mqtt.AnkyraClient
import io.neiam.apolloscrib.mqtt.AnkyraService
import io.neiam.apolloscrib.ui.ConfigurationActivity
import io.neiam.apolloscrib.ui.MainActivity
import io.neiam.apolloscrib.widget.BoardWidget
import io.neiam.apolloscrib.widget.BoardWidgetService
import io.neiam.apolloscrib.widget.RichBoardWidget
import io.neiam.apolloscrib.widget.RichBoardWidgetService
import java.io.File
import java.util.Locale
import java.util.TimeZone
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The app's screens on the board in src/test/resources/prod_board.json,
 * captured as PNGs: recorded, not compared. Run by
 * `./gradlew :app:testDebugUnitTest -Pscreenshots` (the
 * android-screenshots stage of clients/android/Dockerfile); without
 * -Pscreenshots this package is left out (app/build.gradle.kts).
 *
 * Each screen at each device in each theme of [THEMES]:
 * `app/build/outputs/roborazzi/<device>/<NN>-<screen>-<theme>.png`, with
 * `<device>` phone or tablet, named the same every run so the forge can
 * match them across runs:
 *
 *   01-setup          the connection form, half filled in
 *   02-board          the board, connected, two minutes after it landed
 *   03-feed           the launcher's feed page (the same board, read-only)
 *   04-configuration  the query picker Smartspacer opens for a Target
 *   05-widget         the home screen widget, its first card
 *   06-rich-widget    the detailed widget, its first card
 *
 * The clock is fixed ([WallClock], and the zone and locale), so a card's
 * age and "Last board" read the same every run. Nothing connects: the
 * service is never started (the connection has never worked, so
 * MainActivity does not resume it) and its state is set by hand.
 *
 * The widgets are RemoteViews, not Glance: drawn here by Robolectric's
 * AppWidgetManager from the providers' own onUpdate, with the flipper's
 * cards taken from the providers' own RemoteViewsService factories (a
 * collection adapter is bound by the launcher, which there isn't one of).
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
@OptIn(ExperimentalRoborazziApi::class)
abstract class Screenshots(private val device: String, private val themeKey: String) {
    // Empty: every screen is its own activity, launched once the fixtures
    // are in place; one launched by the rule first would sit over it.
    @get:Rule
    val compose = createEmptyComposeRule()

    private val app get() = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var settings: Settings

    @Before
    fun fixtures() {
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        Locale.setDefault(Locale.US)
        WallClock.source = { NOW }

        app.getSharedPreferences("apollos_crib", Context.MODE_PRIVATE).edit()
            .clear()
            .putString("client_id", "smartspacer-5c1e7a02")
            .commit()
        settings = Settings(app)
        settings.themeKey = themeKey

        val board = javaClass.getResourceAsStream("/prod_board.json")!!.bufferedReader().readText()
        VisionStore(app).save(board)
        File(app.filesDir, "vision.json").setLastModified(NOW - 2 * 60_000)
    }

    @After
    fun clock() {
        WallClock.source = System::currentTimeMillis
    }

    private fun connect() {
        settings.host = "crib.example"
        settings.port = 8883
        settings.useTls = true
        settings.username = "kitchen"
        settings.password = "hunter22"
        settings.topic = "vision/kitchen"
        AnkyraService.state.value = AnkyraClient.State.Connected
    }

    private fun await(text: String) {
        compose.waitUntil(10_000) {
            compose.onAllNodes(hasText(text, substring = true), useUnmergedTree = true)
                .fetchSemanticsNodes().isNotEmpty()
        }
        compose.waitForIdle()
    }

    private fun capture(screen: String) {
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        captureScreenRoboImage(path(screen))
    }

    private fun path(screen: String) = "build/outputs/roborazzi/$device/$screen-$themeKey.png"

    @Test
    fun setup() {
        settings.host = "crib.example"
        settings.username = "kitchen"
        AnkyraService.state.value = AnkyraClient.State.Disconnected
        ActivityScenario.launch(MainActivity::class.java).use {
            await("Save and connect")
            capture("01-setup")
        }
    }

    @Test
    fun board() {
        connect()
        ActivityScenario.launch(MainActivity::class.java).use {
            await("Broadway @ Curtis St")
            capture("02-board")
        }
    }

    @Test
    fun feed() {
        connect()
        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            scenario.onActivity { it.setContent { FeedPage() } }
            await("Broadway @ Curtis St")
            capture("03-feed")
        }
    }

    @Test
    fun configuration() {
        connect()
        val intent = Intent(app, ConfigurationActivity::class.java)
            .putExtra(ConfigurationActivity.EXTRA_SMARTSPACER_ID, "target-1")
        settings.bind("target-1", "gtfs-3")
        ActivityScenario.launch<ConfigurationActivity>(intent).use {
            await("showing now")
            capture("04-configuration")
        }
    }

    @Test
    fun widget() = widget(
        BoardWidget::class.java, R.layout.widget_board, R.id.board_flipper,
        BoardWidgetService::class.java, "05-widget", 300, 180,
    )

    @Test
    fun richWidget() = widget(
        RichBoardWidget::class.java, R.layout.widget_rich_board, R.id.rich_flipper,
        RichBoardWidgetService::class.java, "06-rich-widget", 340, 250,
    )

    /**
     * A widget as a launcher would hold it: the provider's own RemoteViews,
     * and in its flipper the first card from its own factory, at the size
     * the widget asks for ([width] x [height] dp: about the cells its
     * metadata targets), on a neutral wallpaper.
     */
    private fun <S : RemoteViewsService> widget(
        provider: Class<out android.appwidget.AppWidgetProvider>,
        layout: Int,
        flipperId: Int,
        service: Class<S>,
        screen: String,
        width: Int,
        height: Int,
    ) {
        connect()
        val manager = shadowOf(AppWidgetManager.getInstance(app))
        val id = manager.createWidget(provider, layout)
        val frame = manager.getViewFor(id)

        val factory = Robolectric.buildService(service).create().get()
            .onGetViewFactory(Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
        factory.onCreate()
        factory.onDataSetChanged()
        val flipper = frame.findViewById<AdapterViewFlipper>(flipperId)
        flipper.adapter = object : BaseAdapter() {
            override fun getCount() = factory.count
            override fun getItem(position: Int) = position
            override fun getItemId(position: Int) = position.toLong()
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View =
                factory.getViewAt(position).apply(app, parent)
        }
        flipper.stopFlipping()

        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            lateinit var wallpaper: FrameLayout
            scenario.onActivity { activity ->
                val density = activity.resources.displayMetrics.density
                wallpaper = FrameLayout(activity).apply {
                    setBackgroundColor(WALLPAPER)
                    val pad = (24 * density).toInt()
                    setPadding(pad, pad, pad, pad)
                    (frame.parent as? ViewGroup)?.removeView(frame)
                    addView(frame, FrameLayout.LayoutParams((width * density).toInt(), (height * density).toInt()))
                }
                activity.setContentView(
                    wallpaper,
                    ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT),
                )
            }
            shadowOf(android.os.Looper.getMainLooper()).idle()
            wallpaper.captureRoboImage(path(screen))
        }
    }

    companion object {
        /** A light one, a dark one, and the neiam red. */
        val THEMES = listOf("light", "dark", "her")

        const val PHONE = "w411dp-h891dp-port-xxhdpi"
        const val TABLET = "w1280dp-h800dp-land-xhdpi"

        /** 2026-06-21 16:40 UTC: the afternoon the board in the fixture is from. */
        const val NOW = 1_782_060_000_000L

        /** A mid grey, neither theme's ground, to show the widget's edge. */
        const val WALLPAPER = 0xFF6B7280.toInt()
    }
}

@Config(qualifiers = Screenshots.PHONE)
class PhoneScreenshots(theme: String) : Screenshots("phone", theme) {
    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun themes() = THEMES
    }
}

@Config(qualifiers = Screenshots.TABLET)
class TabletScreenshots(theme: String) : Screenshots("tablet", theme) {
    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun themes() = THEMES
    }
}
