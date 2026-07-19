package com.peteybytes.sliver.overlay

import android.view.KeyEvent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.setValue
import com.peteybytes.sliver.data.model.Placement
import com.peteybytes.sliver.data.model.Profile
import com.peteybytes.sliver.data.model.Target
import java.util.UUID

/**
 * A single circle being edited in the placement editor (task P3). Its mutable geometry is backed by
 * Compose snapshot state so the [PlacementEditor] UI recomposes live as the user finger-places,
 * pinches/steppers, or relabels it.
 *
 * Geometry is held in **px in the editor window's top-left-origin screen space** (not normalized) —
 * that's the space every gesture delta and the delete-zone rect live in — and only converted to the
 * normalized, per-orientation [Placement] on Done (see [PlacementEditorController.buildTargets]).
 *
 * [keycodes] is fixed once captured (from the add-button prompt); [otherOrientationPlacement] is the
 * saved placement for the *non-current* orientation, carried untouched so Done preserves it (P6's
 * data), per the task's "placing in portrait writes Target.portrait, leaving landscape null" note.
 */
class EditorCircle(
    val id: String,
    centerXPx: Float,
    centerYPx: Float,
    radiusPx: Float,
    val keycodes: Set<Int>,
    label: String?,
    val otherOrientationPlacement: Placement?,
) {
    var centerXPx by mutableStateOf(centerXPx)
    var centerYPx by mutableStateOf(centerYPx)
    var radiusPx by mutableStateOf(radiusPx)
    var label by mutableStateOf(label ?: "")
}

/**
 * State holder + logic for one placement-editor session (task P3). Constructed by [OverlayService]
 * each time the Key adapter is pressed, seeded with the active profile's existing targets, and
 * handed to both the editor's Compose content (which reads its snapshot state) and the editor
 * window's root view (which forwards raw controller key events to [onKeyEvent] while the add-button
 * prompt is up). Pure geometry lives in [PlacementEditorMath]; this class is the Android/Compose
 * glue around it.
 *
 * ## Physical-button capture and its scope boundary vs. P4
 *
 * The add-button prompt captures the next physical controller button (or combo) via [onKeyEvent],
 * which the editor window's **focusable** root view feeds from its `dispatchKeyEvent` override —
 * **only while [isCapturing] is true**. This is a deliberately narrow, editor-local mechanism: it
 * exists solely to *read* a keycode/combo into a new circle's [Target.keycodes], and it is only live
 * during this one modal prompt, over a window that is intentionally focusable because the game is
 * dimmed and not expected to receive input while a mapping is being placed.
 *
 * This is architecturally **separate** from P4's capture layer (ADR-0003): P4 is a persistent,
 * always-on `AccessibilityService.onKeyEvent` filter that runs during *play* (mapping ON, editor
 * closed), over `FLAG_NOT_FOCUSABLE` overlay windows, consuming only bound buttons and passing
 * everything else through to the emulator. This editor-local listener does neither of those things:
 * it is not always-on, it does not pass through to a game (there's a modal editor on top), and it
 * never touches `SliverAccessibilityService`. The two must not be conflated.
 *
 * @param initialProfile the active profile whose targets seed the editor (null-safe: empty if null).
 * @param screenWidthPx / screenHeightPx / densityPx window dimensions at editor-open time.
 * @param isLandscape the orientation live at editor-open time — decides which [Placement] slot
 *   (portrait/landscape) circles load from and save to (the other slot is preserved untouched).
 */
class PlacementEditorController(
    initialProfile: Profile?,
    val screenWidthPx: Float,
    val screenHeightPx: Float,
    densityPx: Float,
    private val isLandscape: Boolean,
) {
    val profileName: String = initialProfile?.name ?: "—"

    private val minScreenDimPx: Float = minOf(screenWidthPx, screenHeightPx)
    val minRadiusPx: Float = PlacementEditorMath.MIN_RADIUS_DP * densityPx
    val maxRadiusPx: Float = PlacementEditorMath.MAX_RADIUS_DP * densityPx
    private val defaultRadiusPx: Float = PlacementEditorMath.DEFAULT_RADIUS_DP * densityPx
    val stepRadiusPx: Float = PlacementEditorMath.STEP_RADIUS_DP * densityPx

    /** The circles currently on screen, backed by snapshot state so the UI tracks add/delete live. */
    val circles: MutableList<EditorCircle> = mutableStateListOf<EditorCircle>().apply {
        initialProfile?.targets?.forEach { target -> add(target.toEditorCircle()) }
    }

    /** The currently selected circle's id (shows its stepper/label panel + selection ring), or null. */
    var selectedId: String? by mutableStateOf(circles.lastOrNull()?.id)
        private set

    /** True while the add-button prompt is up and [onKeyEvent] is listening for a physical button. */
    var isCapturing: Boolean by mutableStateOf(false)
        private set

    /** Live toolbar top-left position in px, finger-draggable by its handle. */
    var toolbarXPx: Float by mutableStateOf(0f)
        private set
    var toolbarYPx: Float by mutableStateOf(0f)
        private set
    private var toolbarInitialized = false

    // Keycodes seen down since the current capture began (for combos), and the subset still held.
    private val capturePending = linkedSetOf<Int>()
    private val captureDown = linkedSetOf<Int>()

    val selected: EditorCircle?
        get() = circles.firstOrNull { it.id == selectedId }

    fun select(id: String) {
        selectedId = id
    }

    /** Positions the toolbar the first time its measured size is known (bottom-center of screen). */
    fun initToolbarPosition(toolbarWidthPx: Float, toolbarHeightPx: Float) {
        if (toolbarInitialized) return
        toolbarInitialized = true
        toolbarXPx = PlacementEditorMath.clampToolbarOffset(
            (screenWidthPx - toolbarWidthPx) / 2f, toolbarWidthPx, screenWidthPx,
        )
        toolbarYPx = PlacementEditorMath.clampToolbarOffset(
            screenHeightPx * 0.72f, toolbarHeightPx, screenHeightPx,
        )
    }

    fun onToolbarDrag(deltaXPx: Float, deltaYPx: Float, toolbarWidthPx: Float, toolbarHeightPx: Float) {
        toolbarXPx = PlacementEditorMath.clampToolbarOffset(toolbarXPx + deltaXPx, toolbarWidthPx, screenWidthPx)
        toolbarYPx = PlacementEditorMath.clampToolbarOffset(toolbarYPx + deltaYPx, toolbarHeightPx, screenHeightPx)
    }

    /** Add-button tapped: begin listening for the next physical button/combo. */
    fun startAddCapture() {
        capturePending.clear()
        captureDown.clear()
        isCapturing = true
    }

    /** Cancels an in-progress capture (e.g. the prompt is dismissed) without adding a circle. */
    fun cancelCapture() {
        capturePending.clear()
        captureDown.clear()
        isCapturing = false
    }

    /**
     * Forwarded from the focusable editor window's `dispatchKeyEvent` **only while [isCapturing]**.
     * Accumulates gamepad-button/D-pad keycodes across a press (supporting combos: hold several,
     * release all), and finalizes into a new circle once every captured key is released. Returns
     * true to consume the event (so it does nothing else in the editor), false to let a non-gamepad
     * key (BACK, volume, ...) pass through normally.
     *
     * Combos: chords are detected by tracking the currently-down keycode set across ACTION_DOWN /
     * ACTION_UP and finalizing the accumulated set the moment the last held key comes up — the same
     * down-set tracking the P4 spike sketch describes, but scoped to this one editor prompt.
     */
    fun onKeyEvent(event: KeyEvent): Boolean {
        if (!isCapturing) return false
        val keyCode = event.keyCode
        if (!isBindableKey(keyCode)) return false
        when (event.action) {
            KeyEvent.ACTION_DOWN -> {
                capturePending.add(keyCode)
                captureDown.add(keyCode)
            }
            KeyEvent.ACTION_UP -> {
                captureDown.remove(keyCode)
                if (captureDown.isEmpty() && capturePending.isNotEmpty()) {
                    finalizeCapture(capturePending.toSet())
                }
            }
        }
        return true
    }

    private fun finalizeCapture(keycodes: Set<Int>) {
        capturePending.clear()
        captureDown.clear()
        isCapturing = false
        addCircle(keycodes)
    }

    private fun addCircle(keycodes: Set<Int>) {
        val circle = EditorCircle(
            id = UUID.randomUUID().toString(),
            centerXPx = screenWidthPx / 2f,
            centerYPx = screenHeightPx / 2f,
            radiusPx = defaultRadiusPx.coerceIn(minRadiusPx, maxRadiusPx),
            keycodes = keycodes,
            label = null,
            otherOrientationPlacement = null,
        )
        circles.add(circle)
        selectedId = circle.id
    }

    /** Finger-place: move the selected circle by a raw px drag delta, clamped to the screen. */
    fun moveSelected(deltaXPx: Float, deltaYPx: Float) {
        val c = selected ?: return
        c.centerXPx = PlacementEditorMath.clampCenter(c.centerXPx + deltaXPx, screenWidthPx)
        c.centerYPx = PlacementEditorMath.clampCenter(c.centerYPx + deltaYPx, screenHeightPx)
    }

    /** Pinch-resize the selected circle by a two-pointer zoom factor (>1 grow, <1 shrink). */
    fun pinchSelected(zoomFactor: Float) {
        val c = selected ?: return
        c.radiusPx = PlacementEditorMath.pinchScaledRadiusPx(c.radiusPx, zoomFactor, minRadiusPx, maxRadiusPx)
    }

    /** Stepper-resize the selected circle: [grow] true = +step, false = -step. */
    fun stepSelected(grow: Boolean) {
        val c = selected ?: return
        val step = if (grow) stepRadiusPx else -stepRadiusPx
        c.radiusPx = PlacementEditorMath.steppedRadiusPx(c.radiusPx, step, minRadiusPx, maxRadiusPx)
    }

    fun setSelectedLabel(label: String) {
        selected?.label = label
    }

    /**
     * "Move here to delete": if [circle]'s current center sits within the delete-zone rect (px, in
     * screen space), remove it and return true; otherwise a no-op returning false. Called on
     * finger-lift by the per-circle gesture detector.
     */
    fun deleteIfInZone(
        circle: EditorCircle,
        zoneLeftPx: Float,
        zoneTopPx: Float,
        zoneRightPx: Float,
        zoneBottomPx: Float,
    ): Boolean {
        val hit = PlacementEditorMath.isInDeleteZone(
            circle.centerXPx, circle.centerYPx, zoneLeftPx, zoneTopPx, zoneRightPx, zoneBottomPx,
        )
        if (hit) {
            circles.remove(circle)
            if (selectedId == circle.id) selectedId = circles.lastOrNull()?.id
        }
        return hit
    }

    /**
     * Converts the current editor state into the [Target] list to persist on Done. Each circle's
     * live px geometry becomes the [Placement] for the *current* orientation; the other orientation's
     * slot is the untouched [EditorCircle.otherOrientationPlacement] (null for circles added this
     * session), so placing in one orientation never fabricates a placement for the other.
     */
    fun buildTargets(): List<Target> = circles.map { c ->
        val placement = Placement(
            centerX = PlacementEditorMath.normalize(c.centerXPx, screenWidthPx),
            centerY = PlacementEditorMath.normalize(c.centerYPx, screenHeightPx),
            radius = PlacementEditorMath.normalizeRadius(c.radiusPx, minScreenDimPx),
        )
        Target(
            id = c.id,
            portrait = if (isLandscape) c.otherOrientationPlacement else placement,
            landscape = if (isLandscape) placement else c.otherOrientationPlacement,
            keycodes = c.keycodes,
            label = c.label.trim().takeIf { it.isNotBlank() },
        )
    }

    private fun Target.toEditorCircle(): EditorCircle {
        val current = if (isLandscape) landscape else portrait
        val other = if (isLandscape) portrait else landscape
        // Re-entry shows existing circles: prefer this orientation's placement; fall back to the
        // other orientation's (as a visual starting point) or screen center if neither exists.
        val visual = current ?: other
        val cx = visual?.let { PlacementEditorMath.denormalize(it.centerX, screenWidthPx) } ?: (screenWidthPx / 2f)
        val cy = visual?.let { PlacementEditorMath.denormalize(it.centerY, screenHeightPx) } ?: (screenHeightPx / 2f)
        val r = visual?.let { PlacementEditorMath.denormalizeRadius(it.radius, minScreenDimPx) } ?: defaultRadiusPx
        return EditorCircle(
            id = id,
            centerXPx = PlacementEditorMath.clampCenter(cx, screenWidthPx),
            centerYPx = PlacementEditorMath.clampCenter(cy, screenHeightPx),
            radiusPx = r.coerceIn(minRadiusPx, maxRadiusPx),
            keycodes = keycodes,
            label = label,
            otherOrientationPlacement = other,
        )
    }

    companion object {
        private val DPAD_KEYCODES = setOf(
            KeyEvent.KEYCODE_DPAD_UP,
            KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_LEFT,
            KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_DPAD_CENTER,
        )

        /**
         * Which keycodes the editor will bind: gamepad buttons + D-pad only (matching the P0 spike's
         * `onKeyEventSketch` filter), so BACK/volume/keyboard keys pass through the focusable editor
         * window normally instead of being swallowed as a "binding".
         */
        fun isBindableKey(keyCode: Int): Boolean =
            KeyEvent.isGamepadButton(keyCode) || keyCode in DPAD_KEYCODES
    }
}
