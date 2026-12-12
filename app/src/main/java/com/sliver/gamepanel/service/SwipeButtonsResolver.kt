package com.sliver.gamepanel.service

import android.view.KeyEvent
import com.sliver.gamepanel.data.model.Target

/**
 * Decides when a Swipe left and swipe right special (a
 * [com.sliver.gamepanel.data.model.TargetAction.SWIPE] target) swipes. Free of Android services so
 * it can be unit-tested; the accessibility service sends the swipe it returns.
 *
 * Each direction has its own input (a button or a combo); a row left empty is not used. One press
 * is one swipe: holding does nothing extra, and it can fire again only after a release. A profile
 * can have more than one swipe circle; each swipes at its own spot.
 */
class SwipeButtonsResolver {

    /** One swipe to send now: [target]'s spot, to the left when [toLeft], else to the right. */
    data class Fire(val target: Target, val toLeft: Boolean)

    /** [consume] is true when the input belongs to a swipe circle; [fire] lists the swipes to send now. */
    data class Decision(val consume: Boolean, val fire: List<Fire> = emptyList())

    private val downKeys = HashSet<Int>()

    /** Directions whose input is held, as "target id" plus direction, so each press fires once. */
    private val held = HashSet<Pair<String, Boolean>>()

    /** A press or release. [targets] are the active profile's swipe targets (empty when there are none). */
    fun onKey(targets: List<Target>, keyCode: Int, action: Int): Decision {
        if (targets.isEmpty()) {
            reset()
            return NOT_OURS
        }
        if (targets.none { keyCode in it.swipeLeft || keyCode in it.swipeRight }) return NOT_OURS
        val fire = ArrayList<Fire>()
        if (action == KeyEvent.ACTION_DOWN) {
            downKeys.add(keyCode)
            for (target in targets) {
                for ((toLeft, keys) in listOf(true to target.swipeLeft, false to target.swipeRight)) {
                    val key = target.id to toLeft
                    if (key !in held && keys.isNotEmpty() && downKeys.containsAll(keys)) {
                        held.add(key)
                        fire.add(Fire(target, toLeft))
                    }
                }
            }
        } else if (action == KeyEvent.ACTION_UP) {
            downKeys.remove(keyCode)
            for (target in targets) {
                if (keyCode in target.swipeLeft) held.remove(target.id to true)
                if (keyCode in target.swipeRight) held.remove(target.id to false)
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
