package net.thirteenpoints.tapertv

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import net.thirteenpoints.tapertv.data.Archive
import net.thirteenpoints.tapertv.data.Favorites
import net.thirteenpoints.tapertv.data.History
import net.thirteenpoints.tapertv.data.LiveCams
import net.thirteenpoints.tapertv.data.Recording
import net.thirteenpoints.tapertv.playback.PlayerConnection
import net.thirteenpoints.tapertv.ui.App
import net.thirteenpoints.tapertv.ui.HomeSignal
import net.thirteenpoints.tapertv.ui.Idle
import net.thirteenpoints.tapertv.ui.Loads
import net.thirteenpoints.tapertv.ui.OpenSignal
import net.thirteenpoints.tapertv.ui.Screen
import net.thirteenpoints.tapertv.ui.Specs

class MainActivity : ComponentActivity() {
    private lateinit var player: PlayerConnection
    private var backHeld = false

    // Back, tapped, goes back one screen as usual. Back, held, jumps straight Home.
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            if (event.repeatCount == 0) {
                backHeld = false
                event.startTracking()
            }
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyLongPress(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            backHeld = true
            HomeSignal.fire()
            return true
        }
        return super.onKeyLongPress(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            if (!backHeld && !event.isCanceled) onBackPressedDispatcher.onBackPressed()
            backHeld = false
            return true
        }
        return super.onKeyUp(keyCode, event)
    }

    // Every remote press counts as activity. While the screensaver is up, any press just closes it.
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (Idle.saver) {
            if (event.action == KeyEvent.ACTION_UP && android.os.SystemClock.elapsedRealtime() > Idle.ignoreUntil) {
                Idle.stop()
            }
            return true
        }
        Idle.touch()
        return super.dispatchKeyEvent(event)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Archive.init(this)
        // Start on Home's band list now, while the first frame is still being built.
        Loads.warm(Specs.topArtists())
        Favorites.init(this)
        History.init(this)
        LiveCams.init(this)
        History.publish()
        player = PlayerConnection(applicationContext)
        // A fresh start from a home-screen card; a restore after the system closed the app keeps its own screens.
        if (savedInstanceState == null) route(intent)
        setContent { App(player) }
    }

    // The app was already open and a home-screen card brought it forward.
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        route(intent)
    }

    /** Opens the screen a home-screen card asked for. A plain launch from the app tile asks for nothing. */
    private fun route(intent: Intent) {
        val screen = when (intent.action) {
            ACTION_NOW_PLAYING -> Screen.NowPlaying
            ACTION_RECENTS -> Screen.History
            ACTION_SHOW -> intent.getStringExtra(EXTRA_RECORDING)?.takeIf { it.isNotBlank() }?.let { id ->
                // The page loads everything else by id, so a bare id is enough if the show has left the list.
                Screen.RecordingPage(History.find(id) ?: Recording(id, "", "", "", "", "", "", "", "", 0.0, 0L))
            }
            else -> null
        } ?: return
        if (Idle.saver) Idle.stop() else Idle.touch()
        OpenSignal.open(screen)
    }

    override fun onStart() {
        super.onStart()
        player.connect()
    }

    override fun onStop() {
        // Only the UI's handle goes away; the service keeps the music playing.
        player.release()
        super.onStop()
    }

    companion object {
        private const val ACTION_NOW_PLAYING = "net.thirteenpoints.tapertv.action.NOW_PLAYING"
        private const val ACTION_RECENTS = "net.thirteenpoints.tapertv.action.RECENTS"
        private const val ACTION_SHOW = "net.thirteenpoints.tapertv.action.SHOW"
        private const val EXTRA_RECORDING = "recording"

        /** What the launcher's Now Playing card opens. */
        fun nowPlayingIntent(context: Context): Intent = open(context, ACTION_NOW_PLAYING)

        /** What the Recently Played row's title opens. */
        fun recentsIntent(context: Context): Intent = open(context, ACTION_RECENTS)

        /** What a card on the Recently Played row opens: that show's page. */
        fun showIntent(context: Context, recordingId: String): Intent =
            open(context, ACTION_SHOW).putExtra(EXTRA_RECORDING, recordingId)

        // Bring the running app forward if there is one, rather than stacking a second copy on top.
        private fun open(context: Context, action: String): Intent =
            Intent(context, MainActivity::class.java)
                .setAction(action)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    }
}
