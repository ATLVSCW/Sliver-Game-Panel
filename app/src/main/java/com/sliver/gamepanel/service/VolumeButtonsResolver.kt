package com.sliver.gamepanel.service

import android.view.KeyEvent
import com.sliver.gamepanel.data.model.Target

/**
 * Decides when the Media volume special (a [com.sliver.gamepanel.data.model.TargetAction.VOLUME]
 * target) is turning the volume up or down. Free of Android services so it can be unit-tested; the
 * accessibility service changes the volume.
 *
 * Each direction has its own input (a button or a combo); a row left empty is not used. A direction
 * is on for as long as its whole input is held, so the service can step once on the press and keep
 * stepping while it stays held.
 */
class VolumeButtonsResolver {

    /**
     * [consume] is true when the input belongs to a volume circle. [up] and [down] say which
     * directions are held right now, after this press or release.
     */
    data class Decision(val consume: Boolean, val up: Boolean = false, val down: Boolean = false)

    private val downKeys = HashSet<Int>()

    /** A press or release. [targets] are the active profile's volume targets (empty when there are none). */
    fun onKey(targets: List<Target>, keyCode: Int, action: Int): Decision {
        if (targets.isEmpty()) {
            reset()
            return NOT_OURS
        }
        if (targets.none { keyCode in it.volumeUp || keyCode in it.volumeDown }) {
            return Decision(consume = false, up = isHeld(targets) { it.volumeUp }, down = isHeld(targets) { it.volumeDown })
        }
        if (action == KeyEvent.ACTION_DOWN) {
            downKeys.add(keyCode)
        } else if (action == KeyEvent.ACTION_UP) {
            downKeys.remove(keyCode)
        }
        return Decision(
            consume = true,
            up = isHeld(targets) { it.volumeUp },
            down = isHeld(targets) { it.volumeDown },
        )
    }

    private inline fun isHeld(targets: List<Target>, keys: (Target) -> Set<Int>): Boolean =
        targets.any { t -> keys(t).let { it.isNotEmpty() && downKeys.containsAll(it) } }

    fun reset() {
        downKeys.clear()
    }

    private companion object {
        val NOT_OURS = Decision(consume = false)
    }
}
