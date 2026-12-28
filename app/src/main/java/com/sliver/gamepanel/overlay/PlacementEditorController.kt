package com.sliver.gamepanel.overlay

import android.view.KeyEvent
import com.sliver.gamepanel.service.BindableKeys
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.setValue
import com.sliver.gamepanel.data.model.Placement
import com.sliver.gamepanel.data.model.Profile
import com.sliver.gamepanel.data.model.MouseSettings
import com.sliver.gamepanel.data.model.MouseStick
import com.sliver.gamepanel.data.model.ScrollSettings
import com.sliver.gamepanel.data.model.SwipeSettings
import com.sliver.gamepanel.service.StickKeys
import com.sliver.gamepanel.data.model.TargetAction
import com.sliver.gamepanel.data.model.Target
import com.sliver.gamepanel.data.model.TurboSettings
import com.sliver.gamepanel.data.model.ZoomSettings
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
    val action: TargetAction = TargetAction.TAP,
    scrollDistancePercent: Int = ScrollSettings.DEFAULT_DISTANCE_PERCENT,
    scrollSpeed: Int = ScrollSettings.DEFAULT_SPEED,
    mouseStick: MouseStick? = null,
    mouseLeftClick: Set<Int> = emptySet(),
    mouseRightClick: Set<Int> = emptySet(),
    mouseBack: Set<Int> = emptySet(),
    mouseSpeed: Int = MouseSettings.DEFAULT_SPEED,
    mouseDeadZone: Int = MouseSettings.DEFAULT_DEAD_ZONE,
    mouseUpDirection: Int = 0,
    mouseZoomIn: Set<Int> = emptySet(),
    mouseZoomOut: Set<Int> = emptySet(),
    mouseZoomDistance: Int = ZoomSettings.DEFAULT_DISTANCE,
    mouseZoomSpeed: Int = ZoomSettings.DEFAULT_SPEED,
    turboTapsPerSecond: Int = TurboSettings.DEFAULT_TAPS_PER_SECOND,
    systemHome: Set<Int> = emptySet(),
    systemRecents: Set<Int> = emptySet(),
    systemBack: Set<Int> = emptySet(),
    swipeLeft: Set<Int> = emptySet(),
    swipeRight: Set<Int> = emptySet(),
    swipeDistance: Int = SwipeSettings.DEFAULT_DISTANCE,
    swipeSpeed: Int = SwipeSettings.DEFAULT_SPEED,
    volumeUp: Set<Int> = emptySet(),
    volumeDown: Set<Int> = emptySet(),
) {
    var turboTapsPerSecond by mutableStateOf(turboTapsPerSecond)
    // Button bindings of a mouse or system buttons circle; changed by "Edit buttons".
    var mouseStick by mutableStateOf(mouseStick)
    var mouseLeftClick by mutableStateOf(mouseLeftClick)
    var mouseRightClick by mutableStateOf(mouseRightClick)
    var mouseBack by mutableStateOf(mouseBack)
    var mouseZoomIn by mutableStateOf(mouseZoomIn)
    var mouseZoomOut by mutableStateOf(mouseZoomOut)
    var systemHome by mutableStateOf(systemHome)
    var systemRecents by mutableStateOf(systemRecents)
    var systemBack by mutableStateOf(systemBack)
    var swipeLeft by mutableStateOf(swipeLeft)
    var swipeRight by mutableStateOf(swipeRight)
    var swipeDistance by mutableStateOf(swipeDistance)
    var swipeSpeed by mutableStateOf(swipeSpeed)
    var volumeUp by mutableStateOf(volumeUp)
    var volumeDown by mutableStateOf(volumeDown)
    var mouseSpeed by mutableStateOf(mouseSpeed)
    var mouseDeadZone by mutableStateOf(mouseDeadZone)
    var mouseUpDirection by mutableStateOf(mouseUpDirection)
    var mouseZoomDistance by mutableStateOf(mouseZoomDistance)
    var mouseZoomSpeed by mutableStateOf(mouseZoomSpeed)
    var scrollDistancePercent by mutableStateOf(scrollDistancePercent)
    var scrollSpeed by mutableStateOf(scrollSpeed)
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

    /** True while the "Special buttons" pick list is open. */
    var isSpecialPickerOpen: Boolean by mutableStateOf(false)
        private set

    /**
     * What the next captured button will add. Set by the special pick list; goes back to
     * [TargetAction.TAP] after each capture ends, so "+ Add" is back to normal.
     */
    private var pendingAction: TargetAction = TargetAction.TAP

    // ---- mouse setup menu ----

    /** The rows of the mouse setup menu. */
    enum class MouseRow { MOVE, LEFT_CLICK, RIGHT_CLICK, BACK, ZOOM_IN, ZOOM_OUT }

    /** True while the mouse setup menu is open. */
    var isMouseMenuOpen: Boolean by mutableStateOf(false)
        private set

    /** The row waiting for its input, or null. */
    var mouseWaitingRow: MouseRow? by mutableStateOf(null)
        private set

    var draftMouseStick: MouseStick? by mutableStateOf(null)
        private set
    var draftLeftClick: Set<Int> by mutableStateOf(emptySet())
        private set
    var draftRightClick: Set<Int> by mutableStateOf(emptySet())
        private set
    var draftBack: Set<Int> by mutableStateOf(emptySet())
        private set
    var draftZoomIn: Set<Int> by mutableStateOf(emptySet())
        private set
    var draftZoomOut: Set<Int> by mutableStateOf(emptySet())
        private set

    /** Id of the mouse circle whose buttons are being edited, or null when placing a new one. */
    var editingMouseId: String? by mutableStateOf(null)
        private set

    /** "Edit buttons" on a selected mouse circle: reopen the setup menu filled with its buttons. */
    fun editMouseButtons() {
        val c = selected?.takeIf { it.action == TargetAction.MOUSE } ?: return
        if (isCapturing) cancelCapture()
        draftMouseStick = c.mouseStick
        draftLeftClick = c.mouseLeftClick
        draftRightClick = c.mouseRightClick
        draftBack = c.mouseBack
        draftZoomIn = c.mouseZoomIn
        draftZoomOut = c.mouseZoomOut
        mouseWaitingRow = null
        editingMouseId = c.id
        isMouseMenuOpen = true
    }

    /** "Mouse" picked from the Special list: open the setup menu with every row empty. */
    fun openMouseMenu() {
        editingMouseId = null
        isSpecialPickerOpen = false
        if (isCapturing) cancelCapture()
        draftMouseStick = null
        draftLeftClick = emptySet()
        draftRightClick = emptySet()
        draftBack = emptySet()
        draftZoomIn = emptySet()
        draftZoomOut = emptySet()
        mouseWaitingRow = null
        isMouseMenuOpen = true
    }

    /** A row was tapped: wait for its input (a stick for Move, any input for the others). */
    fun tapMouseRow(row: MouseRow) {
        capturePending.clear()
        captureDown.clear()
        mouseWaitingRow = row
        isCapturing = true
    }

    /** Cancel: close the menu, nothing added. */
    fun cancelMouseMenu() {
        cancelCapture()
        mouseWaitingRow = null
        isMouseMenuOpen = false
        editingMouseId = null
    }

    /** Done: place the mouse circle with whatever rows were set, and close the menu. */
    fun finishMouseMenu() {
        cancelCapture()
        mouseWaitingRow = null
        isMouseMenuOpen = false
        val editing = editingMouseId?.let { id -> circles.firstOrNull { it.id == id } }
        editingMouseId = null
        if (editing != null) {
            editing.mouseStick = draftMouseStick
            editing.mouseLeftClick = draftLeftClick
            editing.mouseRightClick = draftRightClick
            editing.mouseBack = draftBack
            editing.mouseZoomIn = draftZoomIn
            editing.mouseZoomOut = draftZoomOut
            return
        }
        addCircle(
            keycodes = emptySet(),
            action = TargetAction.MOUSE,
            mouseStick = draftMouseStick,
            mouseLeftClick = draftLeftClick,
            mouseRightClick = draftRightClick,
            mouseBack = draftBack,
            mouseZoomIn = draftZoomIn,
            mouseZoomOut = draftZoomOut,
        )
    }

    /** True while the mouse menu is waiting for a row's input (the menu shows it; no prompt bubble). */
    val isCapturingForMouseRow: Boolean get() = isCapturing && mouseWaitingRow != null

    private fun finishMouseRow(keycodes: Set<Int>) {
        when (mouseWaitingRow) {
            MouseRow.LEFT_CLICK -> draftLeftClick = keycodes
            MouseRow.RIGHT_CLICK -> draftRightClick = keycodes
            MouseRow.BACK -> draftBack = keycodes
            MouseRow.ZOOM_IN -> draftZoomIn = keycodes
            MouseRow.ZOOM_OUT -> draftZoomOut = keycodes
            MouseRow.MOVE, null -> Unit
        }
        capturePending.clear()
        captureDown.clear()
        isCapturing = false
        mouseWaitingRow = null
    }

    // ---- system buttons setup menu ----

    /** The rows of the system buttons setup menu. */
    enum class SystemRow { HOME, RECENTS, BACK }

    /** True while the system buttons setup menu is open. */
    var isSystemMenuOpen: Boolean by mutableStateOf(false)
        private set

    /** The row waiting for its input, or null. */
    var systemWaitingRow: SystemRow? by mutableStateOf(null)
        private set

    var draftSystemHome: Set<Int> by mutableStateOf(emptySet())
        private set
    var draftSystemRecents: Set<Int> by mutableStateOf(emptySet())
        private set
    var draftSystemBack: Set<Int> by mutableStateOf(emptySet())
        private set

    /** Id of the system buttons circle being edited, or null when placing a new one. */
    var editingSystemId: String? by mutableStateOf(null)
        private set

    /** "Edit buttons" on a selected system buttons circle: reopen the menu filled with its buttons. */
    fun editSystemButtons() {
        val c = selected?.takeIf { it.action == TargetAction.SYSTEM } ?: return
        if (isCapturing) cancelCapture()
        draftSystemHome = c.systemHome
        draftSystemRecents = c.systemRecents
        draftSystemBack = c.systemBack
        systemWaitingRow = null
        editingSystemId = c.id
        isSystemMenuOpen = true
    }

    /** "System buttons" picked from the Special list: open the setup menu with every row empty. */
    fun openSystemMenu() {
        editingSystemId = null
        isSpecialPickerOpen = false
        if (isCapturing) cancelCapture()
        draftSystemHome = emptySet()
        draftSystemRecents = emptySet()
        draftSystemBack = emptySet()
        systemWaitingRow = null
        isSystemMenuOpen = true
    }

    /** A row was tapped: wait for its input (any button, key, or direction). */
    fun tapSystemRow(row: SystemRow) {
        capturePending.clear()
        captureDown.clear()
        systemWaitingRow = row
        isCapturing = true
    }

    /** Cancel: close the menu, nothing added. */
    fun cancelSystemMenu() {
        cancelCapture()
        isSystemMenuOpen = false
        editingSystemId = null
    }

    /** Done: place the system buttons circle with whatever rows were set, and close the menu. */
    fun finishSystemMenu() {
        cancelCapture()
        isSystemMenuOpen = false
        val editing = editingSystemId?.let { id -> circles.firstOrNull { it.id == id } }
        editingSystemId = null
        if (editing != null) {
            // An edit that clears every row keeps the old buttons: delete the circle to remove it.
            if (draftSystemHome.isEmpty() && draftSystemRecents.isEmpty() && draftSystemBack.isEmpty()) return
            editing.systemHome = draftSystemHome
            editing.systemRecents = draftSystemRecents
            editing.systemBack = draftSystemBack
            return
        }
        if (draftSystemHome.isEmpty() && draftSystemRecents.isEmpty() && draftSystemBack.isEmpty()) return
        addCircle(
            keycodes = emptySet(),
            action = TargetAction.SYSTEM,
            systemHome = draftSystemHome,
            systemRecents = draftSystemRecents,
            systemBack = draftSystemBack,
        )
    }

    private fun finishSystemRow(keycodes: Set<Int>) {
        when (systemWaitingRow) {
            SystemRow.HOME -> draftSystemHome = keycodes
            SystemRow.RECENTS -> draftSystemRecents = keycodes
            SystemRow.BACK -> draftSystemBack = keycodes
            null -> Unit
        }
        capturePending.clear()
        captureDown.clear()
        isCapturing = false
        systemWaitingRow = null
    }

    // ---- swipe left and swipe right setup menu ----

    /** The rows of the swipe setup menu. */
    enum class SwipeRow { LEFT, RIGHT }

    /** True while the swipe setup menu is open. */
    var isSwipeMenuOpen: Boolean by mutableStateOf(false)
        private set

    /** The row waiting for its input, or null. */
    var swipeWaitingRow: SwipeRow? by mutableStateOf(null)
        private set

    var draftSwipeLeft: Set<Int> by mutableStateOf(emptySet())
        private set
    var draftSwipeRight: Set<Int> by mutableStateOf(emptySet())
        private set

    /** Id of the swipe circle being edited, or null when placing a new one. */
    var editingSwipeId: String? by mutableStateOf(null)
        private set

    /** "Edit buttons" on a selected swipe circle: reopen the menu filled with its buttons. */
    fun editSwipeButtons() {
        val c = selected?.takeIf { it.action == TargetAction.SWIPE } ?: return
        if (isCapturing) cancelCapture()
        draftSwipeLeft = c.swipeLeft
        draftSwipeRight = c.swipeRight
        swipeWaitingRow = null
        editingSwipeId = c.id
        isSwipeMenuOpen = true
    }

    /** "Swipe left and right" picked from the Special list: open the setup menu with both rows empty. */
    fun openSwipeMenu() {
        editingSwipeId = null
        isSpecialPickerOpen = false
        if (isCapturing) cancelCapture()
        draftSwipeLeft = emptySet()
        draftSwipeRight = emptySet()
        swipeWaitingRow = null
        isSwipeMenuOpen = true
    }

    /** A row was tapped: wait for its input (any button, key, or direction). */
    fun tapSwipeRow(row: SwipeRow) {
        capturePending.clear()
        captureDown.clear()
        swipeWaitingRow = row
        isCapturing = true
    }

    /** Cancel: close the menu, nothing added or changed. */
    fun cancelSwipeMenu() {
        cancelCapture()
        isSwipeMenuOpen = false
        editingSwipeId = null
    }

    /** Done: place the swipe circle with whichever rows were set (one is enough), and close the menu. */
    fun finishSwipeMenu() {
        cancelCapture()
        isSwipeMenuOpen = false
        val editing = editingSwipeId?.let { id -> circles.firstOrNull { it.id == id } }
        editingSwipeId = null
        // Both rows empty: nothing to place; an edit keeps the old buttons (delete the circle to remove it).
        if (draftSwipeLeft.isEmpty() && draftSwipeRight.isEmpty()) return
        if (editing != null) {
            editing.swipeLeft = draftSwipeLeft
            editing.swipeRight = draftSwipeRight
            return
        }
        addCircle(
            keycodes = emptySet(),
            action = TargetAction.SWIPE,
            swipeLeft = draftSwipeLeft,
            swipeRight = draftSwipeRight,
        )
    }

    private fun finishSwipeRow(keycodes: Set<Int>) {
        when (swipeWaitingRow) {
            SwipeRow.LEFT -> draftSwipeLeft = keycodes
            SwipeRow.RIGHT -> draftSwipeRight = keycodes
            null -> Unit
        }
        capturePending.clear()
        captureDown.clear()
        isCapturing = false
        swipeWaitingRow = null
    }

    // ---- media volume setup menu ----

    /** The rows of the media volume setup menu. */
    enum class VolumeRow { UP, DOWN }

    /** True while the media volume setup menu is open. */
    var isVolumeMenuOpen: Boolean by mutableStateOf(false)
        private set

    /** The row waiting for its input, or null. */
    var volumeWaitingRow: VolumeRow? by mutableStateOf(null)
        private set

    var draftVolumeUp: Set<Int> by mutableStateOf(emptySet())
        private set
    var draftVolumeDown: Set<Int> by mutableStateOf(emptySet())
        private set

    /** Id of the media volume circle being edited, or null when placing a new one. */
    var editingVolumeId: String? by mutableStateOf(null)
        private set

    /** "Edit buttons" on a selected media volume circle: reopen the menu filled with its buttons. */
    fun editVolumeButtons() {
        val c = selected?.takeIf { it.action == TargetAction.VOLUME } ?: return
        if (isCapturing) cancelCapture()
        draftVolumeUp = c.volumeUp
        draftVolumeDown = c.volumeDown
        volumeWaitingRow = null
        editingVolumeId = c.id
        isVolumeMenuOpen = true
    }

    /** "Media volume" picked from the Special list: open the setup menu with both rows empty. */
    fun openVolumeMenu() {
        editingVolumeId = null
        isSpecialPickerOpen = false
        if (isCapturing) cancelCapture()
        draftVolumeUp = emptySet()
        draftVolumeDown = emptySet()
        volumeWaitingRow = null
        isVolumeMenuOpen = true
    }

    /** A row was tapped: wait for its input (any button, key, or direction). */
    fun tapVolumeRow(row: VolumeRow) {
        capturePending.clear()
        captureDown.clear()
        volumeWaitingRow = row
        isCapturing = true
    }

    /** Cancel: close the menu, nothing added or changed. */
    fun cancelVolumeMenu() {
        cancelCapture()
        isVolumeMenuOpen = false
        editingVolumeId = null
    }

    /** Done: place the media volume circle with whichever rows were set (one is enough), and close the menu. */
    fun finishVolumeMenu() {
        cancelCapture()
        isVolumeMenuOpen = false
        val editing = editingVolumeId?.let { id -> circles.firstOrNull { it.id == id } }
        editingVolumeId = null
        // Both rows empty: nothing to place; an edit keeps the old buttons (delete the circle to remove it).
        if (draftVolumeUp.isEmpty() && draftVolumeDown.isEmpty()) return
        if (editing != null) {
            editing.volumeUp = draftVolumeUp
            editing.volumeDown = draftVolumeDown
            return
        }
        addCircle(
            keycodes = emptySet(),
            action = TargetAction.VOLUME,
            volumeUp = draftVolumeUp,
            volumeDown = draftVolumeDown,
        )
    }

    private fun finishVolumeRow(keycodes: Set<Int>) {
        when (volumeWaitingRow) {
            VolumeRow.UP -> draftVolumeUp = keycodes
            VolumeRow.DOWN -> draftVolumeDown = keycodes
            null -> Unit
        }
        capturePending.clear()
        captureDown.clear()
        isCapturing = false
        volumeWaitingRow = null
    }

    /** Live toolbar top-left position in px, finger-draggable by its handle. */
    var toolbarXPx: Float by mutableStateOf(0f)
        private set
    var toolbarYPx: Float by mutableStateOf(0f)
        private set
    private var toolbarInitialized = false

    /**
     * Live top-left position in px of the movable delete/label box (the "Drag here to delete" area
     * plus the selected circle's label field), finger-draggable by its own handle, so it can be
     * moved off any spot where a circle needs to go.
     */
    var deleteBoxXPx: Float by mutableStateOf(0f)
        private set
    var deleteBoxYPx: Float by mutableStateOf(0f)
        private set
    private var deleteBoxInitialized = false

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

    /** Positions the delete/label box the first time its measured size is known (top-center). */
    fun initDeleteBoxPosition(boxWidthPx: Float, boxHeightPx: Float, topMarginPx: Float) {
        if (deleteBoxInitialized) return
        deleteBoxInitialized = true
        deleteBoxXPx = PlacementEditorMath.clampToolbarOffset(
            (screenWidthPx - boxWidthPx) / 2f, boxWidthPx, screenWidthPx,
        )
        deleteBoxYPx = PlacementEditorMath.clampToolbarOffset(topMarginPx, boxHeightPx, screenHeightPx)
    }

    fun onDeleteBoxDrag(deltaXPx: Float, deltaYPx: Float, boxWidthPx: Float, boxHeightPx: Float) {
        deleteBoxXPx = PlacementEditorMath.clampToolbarOffset(deleteBoxXPx + deltaXPx, boxWidthPx, screenWidthPx)
        deleteBoxYPx = PlacementEditorMath.clampToolbarOffset(deleteBoxYPx + deltaYPx, boxHeightPx, screenHeightPx)
    }

    /** Add-button tapped: begin listening for the next physical button/combo. */
    fun startAddCapture() {
        isSpecialPickerOpen = false
        pendingAction = TargetAction.TAP
        capturePending.clear()
        captureDown.clear()
        isCapturing = true
    }

    /** "+ Special": opens the pick list. */
    fun openSpecialPicker() {
        if (isCapturing) cancelCapture()
        isSpecialPickerOpen = true
    }

    fun closeSpecialPicker() {
        isSpecialPickerOpen = false
    }

    /** A special button was picked from the list: wait for the button to assign to it. */
    fun startSpecialCapture(action: TargetAction) {
        if (action == TargetAction.MOUSE) {
            openMouseMenu()
            return
        }
        if (action == TargetAction.SYSTEM) {
            openSystemMenu()
            return
        }
        if (action == TargetAction.SWIPE) {
            openSwipeMenu()
            return
        }
        if (action == TargetAction.VOLUME) {
            openVolumeMenu()
            return
        }
        isSpecialPickerOpen = false
        pendingAction = action
        capturePending.clear()
        captureDown.clear()
        isCapturing = true
    }

    /** Cancels an in-progress capture (e.g. the prompt is dismissed) without adding a circle. */
    fun cancelCapture() {
        capturePending.clear()
        captureDown.clear()
        isCapturing = false
        pendingAction = TargetAction.TAP
        mouseWaitingRow = null
        systemWaitingRow = null
        swipeWaitingRow = null
        volumeWaitingRow = null
    }

    /**
     * Forwarded from the focusable editor window's `dispatchKeyEvent` **only while [isCapturing]**.
     * Accumulates bindable keycodes ([isBindableKey]) across a press (supporting combos: hold several,
     * release all), and finalizes into a new circle once every captured key is released. Returns
     * true to consume the event (so it does nothing else in the editor), false to let a non-bindable
     * key (BACK, volume, ...) pass through normally.
     *
     * Combos: chords are detected by tracking the currently-down keycode set across ACTION_DOWN /
     * ACTION_UP and finalizing the accumulated set the moment the last held key comes up — the same
     * down-set tracking the P4 spike sketch describes, but scoped to this one editor prompt.
     */
    fun onKeyEvent(event: KeyEvent): Boolean {
        if (!isCapturing) return false
        // Arrow presses that Android made up from stick or D-pad movement: swallow them. The
        // movement itself is captured through [onStickChange], so the right direction is assigned.
        if ((event.flags and KeyEvent.FLAG_FALLBACK) != 0) return true
        val keyCode = BindableKeys.resolveKeyCode(event.keyCode, event.scanCode)
        // Listed keys, plus any other key from a controller or keyboard (Android's system keys
        // excepted), so buttons with no standard name can be mapped too.
        val fromExternalDevice = event.device?.isExternal == true
        if (!isBindableKey(keyCode) &&
            !BindableKeys.isMappableUnlisted(keyCode, fromExternalDevice)
        ) return false
        // Move takes only a stick: swallow button presses while it waits.
        if (mouseWaitingRow == MouseRow.MOVE) return true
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

    /**
     * A stick or D-pad direction was pushed or let go while capturing (from the editor window's
     * controller movement). Works like a button press and release, so directions can be combined
     * with buttons the same way.
     */
    fun onStickChange(code: Int, pressed: Boolean) {
        if (!isCapturing) return
        // Move row: the first stick pushed is the mouse's stick (D-pad directions do not count).
        if (mouseWaitingRow == MouseRow.MOVE) {
            if (!pressed) return
            val stick = when (code) {
                StickKeys.LEFT_STICK_UP, StickKeys.LEFT_STICK_DOWN,
                StickKeys.LEFT_STICK_LEFT, StickKeys.LEFT_STICK_RIGHT -> MouseStick.LEFT
                StickKeys.RIGHT_STICK_UP, StickKeys.RIGHT_STICK_DOWN,
                StickKeys.RIGHT_STICK_LEFT, StickKeys.RIGHT_STICK_RIGHT -> MouseStick.RIGHT
                else -> null
            } ?: return
            draftMouseStick = stick
            isCapturing = false
            mouseWaitingRow = null
            return
        }
        if (pressed) {
            capturePending.add(code)
            captureDown.add(code)
        } else {
            captureDown.remove(code)
            if (captureDown.isEmpty() && capturePending.isNotEmpty()) {
                finalizeCapture(capturePending.toSet())
            }
        }
    }

    private fun finalizeCapture(keycodes: Set<Int>) {
        if (mouseWaitingRow != null) {
            finishMouseRow(keycodes)
            return
        }
        if (systemWaitingRow != null) {
            finishSystemRow(keycodes)
            return
        }
        if (swipeWaitingRow != null) {
            finishSwipeRow(keycodes)
            return
        }
        if (volumeWaitingRow != null) {
            finishVolumeRow(keycodes)
            return
        }
        capturePending.clear()
        captureDown.clear()
        isCapturing = false
        val action = pendingAction
        pendingAction = TargetAction.TAP
        addCircle(keycodes, action)
    }

    private fun addCircle(
        keycodes: Set<Int>,
        action: TargetAction,
        mouseStick: MouseStick? = null,
        mouseLeftClick: Set<Int> = emptySet(),
        mouseRightClick: Set<Int> = emptySet(),
        mouseBack: Set<Int> = emptySet(),
        mouseZoomIn: Set<Int> = emptySet(),
        mouseZoomOut: Set<Int> = emptySet(),
        systemHome: Set<Int> = emptySet(),
        systemRecents: Set<Int> = emptySet(),
        systemBack: Set<Int> = emptySet(),
        swipeLeft: Set<Int> = emptySet(),
        swipeRight: Set<Int> = emptySet(),
        volumeUp: Set<Int> = emptySet(),
        volumeDown: Set<Int> = emptySet(),
    ) {
        val circle = EditorCircle(
            id = UUID.randomUUID().toString(),
            centerXPx = screenWidthPx / 2f,
            centerYPx = screenHeightPx / 2f,
            radiusPx = defaultRadiusPx.coerceIn(minRadiusPx, maxRadiusPx),
            keycodes = keycodes,
            label = null,
            otherOrientationPlacement = null,
            action = action,
            mouseStick = mouseStick,
            mouseLeftClick = mouseLeftClick,
            mouseRightClick = mouseRightClick,
            mouseBack = mouseBack,
            mouseZoomIn = mouseZoomIn,
            mouseZoomOut = mouseZoomOut,
            systemHome = systemHome,
            systemRecents = systemRecents,
            systemBack = systemBack,
            swipeLeft = swipeLeft,
            swipeRight = swipeRight,
            volumeUp = volumeUp,
            volumeDown = volumeDown,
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

    /** Scroll targets: Distance stepper. */
    fun stepSelectedScrollDistance(grow: Boolean) {
        val c = selected?.takeIf { it.action.isScroll } ?: return
        c.scrollDistancePercent = ScrollSettings.nextDistance(c.scrollDistancePercent, if (grow) 1 else -1)
    }

    /** Mouse target: Speed stepper (1 to 10). */
    fun stepSelectedMouseSpeed(faster: Boolean) {
        val c = selected?.takeIf { it.action == TargetAction.MOUSE } ?: return
        c.mouseSpeed = MouseSettings.nextSpeed(c.mouseSpeed, if (faster) 1 else -1)
    }

    /** Mouse target: Dead zone stepper (5% to 30%). */
    fun stepSelectedMouseDeadZone(grow: Boolean) {
        val c = selected?.takeIf { it.action == TargetAction.MOUSE } ?: return
        c.mouseDeadZone = MouseSettings.nextDeadZone(c.mouseDeadZone, if (grow) 1 else -1)
    }

    /** Turbo tap target: Speed stepper (taps per second, 1 to 11). */
    fun stepSelectedTurboSpeed(faster: Boolean) {
        val c = selected?.takeIf { it.action == TargetAction.TURBO_TAP } ?: return
        c.turboTapsPerSecond = TurboSettings.nextSpeed(c.turboTapsPerSecond, if (faster) 1 else -1)
    }

    /** Mouse target: Zoom distance stepper (1 to 100, same steps as scroll Distance). */
    fun stepSelectedZoomDistance(grow: Boolean) {
        val c = selected?.takeIf { it.action == TargetAction.MOUSE } ?: return
        c.mouseZoomDistance = ZoomSettings.nextDistance(c.mouseZoomDistance, if (grow) 1 else -1)
    }

    /** Mouse target: Zoom speed stepper (1 to 5). */
    fun stepSelectedZoomSpeed(faster: Boolean) {
        val c = selected?.takeIf { it.action == TargetAction.MOUSE } ?: return
        c.mouseZoomSpeed = ZoomSettings.nextSpeed(c.mouseZoomSpeed, if (faster) 1 else -1)
    }

    /** Mouse target: "Up direction" turn button, a quarter turn clockwise each tap. */
    fun turnSelectedMouseUp() {
        val c = selected?.takeIf { it.action == TargetAction.MOUSE } ?: return
        c.mouseUpDirection = (c.mouseUpDirection + 1) % 4
    }

    /** Swipe targets: Distance stepper. */
    fun stepSelectedSwipeDistance(grow: Boolean) {
        val c = selected?.takeIf { it.action == TargetAction.SWIPE } ?: return
        c.swipeDistance = SwipeSettings.nextDistance(c.swipeDistance, if (grow) 1 else -1)
    }

    /** Swipe targets: Speed stepper. */
    fun stepSelectedSwipeSpeed(grow: Boolean) {
        val c = selected?.takeIf { it.action == TargetAction.SWIPE } ?: return
        c.swipeSpeed = SwipeSettings.nextSpeed(c.swipeSpeed, if (grow) 1 else -1)
    }

    /** Scroll targets: Speed stepper. */
    fun stepSelectedScrollSpeed(faster: Boolean) {
        val c = selected?.takeIf { it.action.isScroll } ?: return
        c.scrollSpeed = ScrollSettings.nextSpeed(c.scrollSpeed, if (faster) 1 else -1)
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
            action = c.action,
            scrollDistancePercent = c.scrollDistancePercent,
            scrollSpeed = c.scrollSpeed,
            mouseStick = c.mouseStick,
            mouseLeftClick = c.mouseLeftClick,
            mouseRightClick = c.mouseRightClick,
            mouseBack = c.mouseBack,
            mouseSpeed = c.mouseSpeed,
            mouseDeadZone = c.mouseDeadZone,
            mouseUpDirection = c.mouseUpDirection,
            mouseZoomIn = c.mouseZoomIn,
            mouseZoomOut = c.mouseZoomOut,
            mouseZoomDistance = c.mouseZoomDistance,
            mouseZoomSpeed = c.mouseZoomSpeed,
            turboTapsPerSecond = c.turboTapsPerSecond,
            systemHome = c.systemHome,
            systemRecents = c.systemRecents,
            systemBack = c.systemBack,
            swipeLeft = c.swipeLeft,
            swipeRight = c.swipeRight,
            swipeDistance = c.swipeDistance,
            swipeSpeed = c.swipeSpeed,
            volumeUp = c.volumeUp,
            volumeDown = c.volumeDown,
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
            action = action,
            scrollDistancePercent = scrollDistancePercent,
            scrollSpeed = scrollSpeed,
            mouseStick = mouseStick,
            mouseLeftClick = mouseLeftClick,
            mouseRightClick = mouseRightClick,
            mouseBack = mouseBack,
            mouseSpeed = mouseSpeed,
            mouseDeadZone = mouseDeadZone,
            mouseUpDirection = mouseUpDirection,
            mouseZoomIn = mouseZoomIn,
            mouseZoomOut = mouseZoomOut,
            mouseZoomDistance = mouseZoomDistance,
            mouseZoomSpeed = mouseZoomSpeed,
            turboTapsPerSecond = turboTapsPerSecond,
            systemHome = systemHome,
            systemRecents = systemRecents,
            systemBack = systemBack,
            swipeLeft = swipeLeft,
            swipeRight = swipeRight,
            swipeDistance = swipeDistance,
            swipeSpeed = swipeSpeed,
            volumeUp = volumeUp,
            volumeDown = volumeDown,
        )
    }

    companion object {
        /**
         * Which keycodes the editor will bind: controller buttons, the D-pad, and the common
         * keyboard keys, as listed in [BindableKeys] (the same list the play-time filter uses).
         * BACK, volume, modifier keys and other system keys pass through the focusable editor
         * window normally instead of being swallowed as a "binding".
         */
        fun isBindableKey(keyCode: Int): Boolean = BindableKeys.isBindable(keyCode)
    }
}
