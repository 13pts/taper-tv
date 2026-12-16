package net.thirteenpoints.tapertv.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * Lets one card take focus by itself each time a screen opens. After that the remote decides, so a
 * list that reloads, re-sorts or scrolls a card back into view can't pull focus out from under you.
 */
class FocusClaim(private val once: Boolean = true) {
    private var taken = false

    fun take(): Boolean {
        if (!once) return true
        if (taken) return false
        taken = true
        return true
    }
}

/** Each screen gets its own claim (see App). Outside a screen, a card may always take focus. */
val LocalFocusClaim = staticCompositionLocalOf { FocusClaim(once = false) }

/**
 * Remembers which card on a screen last had focus, so pressing Back lands on the row you left rather
 * than the top of the list. Each card names itself with a key; the one named when the screen opens
 * takes focus. With nothing remembered yet, [FIRST] means the first card, [NONE] means none.
 */
class FocusMemory private constructor(private var last: String, default: String) {
    private val restore = last.ifEmpty { default }

    /** Whether this card should take focus when the screen opens. Pass [index] to let the first card stand in. */
    fun wants(key: String, index: Int = -1): Boolean = if (restore == FIRST) index == 0 else key == restore

    /** Call when a card gains focus. */
    fun mark(key: String) {
        last = key
    }

    companion object {
        const val FIRST = "\u0001first"
        const val NONE = "\u0001none"

        fun saver(default: String): Saver<FocusMemory, String> =
            Saver(save = { it.last }, restore = { FocusMemory(it, default) })

        fun new(default: String) = FocusMemory("", default)
    }
}

/** A screen's [FocusMemory]. It survives the trip to another screen and back. */
@Composable
fun rememberFocusMemory(default: String = FocusMemory.FIRST): FocusMemory =
    rememberSaveable(saver = FocusMemory.saver(default)) { FocusMemory.new(default) }
