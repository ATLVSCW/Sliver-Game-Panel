package com.sliver.gamepanel.service

import android.view.KeyEvent
import com.sliver.gamepanel.data.model.Target

/**
 * Decides when the System buttons special (a [com.sliver.gamepanel.data.model.TargetAction.SYSTEM]
 * target) fires Android's Home, Recents, or Back. Free of Android services so it can be unit-tested;
 * the accessibility service performs the action it returns.
 *
 * Each of the three has its own input (a button or a combo); a row left empty is not used. One press
 * is one action: holding does nothing extra, and it can fire again only after a release.
 */
class SystemButtonsResolver {

    enum class SystemAction { HOME, RECENTS, BACK }

    /** [consume] is true when the input belongs to the system buttons; [fire] is the action to run now. */
    data class Decision(val consume: Boolean, val fire: SystemAction? = null)

    private val downKeys = HashSet<Int>()
    private val held = HashSet<SystemAction>()

    /** A press or release. [target] is the active profile's system target, or null when there is none. */
    fun onKey(target: Target?, keyCode: Int, action: Int): Decision {
        if (target == null) {
            reset()
            return NOT_OURS
        }
        val bindings = listOf(
            SystemAction.HOME to target.systemHome,
            SystemAction.RECENTS to target.systemRecents,
            SystemAction.BACK to target.systemBack,
        )
        if (bindings.none { keyCode in it.second }) return NOT_OURS
        var fire: SystemAction? = null
        if (action == KeyEvent.ACTION_DOWN) {
            downKeys.add(keyCode)
            for ((which, keys) in bindings) {
                if (which !in held && keys.isNotEmpty() && downKeys.containsAll(keys)) {
                    held.add(which)
                    if (fire == null) fire = which
                }
            }
        } else if (action == KeyEvent.ACTION_UP) {
            downKeys.remove(keyCode)
            for ((which, keys) in bindings) {
                if (keyCode in keys) held.remove(which)
            }
        }
        return Decision(consume = true, fire = fire)
    }

    fun reset() {
        downKeys.clear()
        held.clear()
    }

    private companion object {
        val NOT_OURS = Decision(consume = false)
    }
}
