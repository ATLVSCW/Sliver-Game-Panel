package com.sliver.gamepanel.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.os.Handler
import android.os.SystemClock
import android.util.Log
import android.view.Choreographer
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import com.sliver.gamepanel.data.model.MouseStick
import com.sliver.gamepanel.data.model.Target
import com.sliver.gamepanel.foreground.AppState
import kotlin.math.hypot
import kotlin.math.min

/**
 * The stick mouse (a [com.sliver.gamepanel.data.model.TargetAction.MOUSE] target).
 *
 * Android does not let an app move the real mouse pointer without root, so Sliver draws its own
 * pointer (an arrow pointing to the top left) in a see-through overlay that never takes touches,
 * and sends touches where it is, the same way mapped buttons tap now.
 *
 * 1. Move: the chosen stick moves the pointer, using [PointerMath] once per screen frame.
 * 2. Left click: a quick press taps at the pointer. Holding it keeps a finger down, and moving the
 *    pointer drags that finger (pull pages, move things); letting go lifts it. Like a real finger,
 *    holding for a moment before moving picks an item up.
 * 3. Right click: a long press at the pointer.
 * 4. Back: Android's back action.
 * 5. Zoom in / Zoom out: one two-finger pinch around the pointer per press (see [PinchZoomMath]).
 *    Presses made while a pinch is playing wait in line, up to [PinchZoomMath.MAX_QUEUED].
 * 6. The pointer fades to about a third visible after [FADE_AFTER_MS] without movement, and comes
 *    back fully on any movement or click. It starts where it was last used and never leaves the
 *    screen. It is gone whenever the mouse is not active (see [setActive]).
 *
 * All calls happen on the main thread.
 */
class MouseController(
    private val service: AccessibilityService,
    private val mainHandler: Handler,
    /**
     * Called with true just before a pinch plays and false once it is over. While true the service
     * stops reading controller movement: Android cancels a touch Sliver is sending as soon as any
     * stick or trigger movement passes through, and a pinch is long enough for that to happen.
     */
    private val onPinchPause: (Boolean) -> Unit,
    /** Called before Sliver sends its own touch, since that cancels any held tap pointers. */
    private val onTakeOverTouch: () -> Unit,
) {
    private val windowManager = service.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val density = service.resources.displayMetrics.density

    private var target: Target? = null
    private var pointerView: PointerView? = null
    private val math = PointerMath()

    private var stickX = 0f
    private var stickY = 0f
    private var lastFrameNanos = 0L
    private var frameLoopRunning = false

    /** Inputs held right now that belong to a mouse binding, for matching combos. */
    private val downKeys = HashSet<Int>()
    private var leftHeld = false
    private var rightHeld = false
    private var backHeld = false
    private var zoomInHeld = false
    private var zoomOutHeld = false

    // ---- left click finger ----
    /** True while a left-click finger is down (or about to be). */
    private var fingerDown = false
    /** The last spot the finger was sent to, and the stroke to continue from. */
    private var fingerX = 0f
    private var fingerY = 0f
    private var fingerStroke: GestureDescription.StrokeDescription? = null
    private var lastFingerSentAt = 0L

    /**
     * Turns the mouse on (pointer shown) for [newTarget], or off when it is null. Off also lifts any
     * finger still down.
     */
    fun setActive(newTarget: Target?) {
        target = newTarget
        if (newTarget == null) {
            removePointer()
            releaseEverything()
            return
        }
        addPointerIfNeeded()
        pointerView?.setPointerHeight(pointerHeightPx(newTarget))
        wake()
    }

    /** True if [keyCode] is one of the mouse's inputs (so it should be consumed, not passed on). */
    fun ownsKey(keyCode: Int): Boolean {
        val t = target ?: return false
        return keyCode in t.mouseLeftClick || keyCode in t.mouseRightClick || keyCode in t.mouseBack ||
            keyCode in t.mouseZoomIn || keyCode in t.mouseZoomOut
    }

    /** A press or release. Returns true if it belonged to the mouse and was used. */
    fun onKey(keyCode: Int, action: Int): Boolean {
        val t = target ?: return false
        if (!ownsKey(keyCode)) return false
        if (action == KeyEvent.ACTION_DOWN) {
            downKeys.add(keyCode)
            if (!leftHeld && t.mouseLeftClick.isNotEmpty() && downKeys.containsAll(t.mouseLeftClick)) {
                leftHeld = true
                leftDown()
            }
            if (!rightHeld && t.mouseRightClick.isNotEmpty() && downKeys.containsAll(t.mouseRightClick)) {
                rightHeld = true
                rightClick()
            }
            if (!backHeld && t.mouseBack.isNotEmpty() && downKeys.containsAll(t.mouseBack)) {
                backHeld = true
                service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
            }
            // A "held" left over from a pinch pause is forgotten after a moment, so a fresh press
            // always zooms.
            if (zoomHeldStaleAt != 0L && SystemClock.uptimeMillis() - zoomHeldStaleAt > ZOOM_HELD_STALE_MS) {
                zoomHeldStaleAt = 0L
                zoomInHeld = false
                zoomOutHeld = false
            }
            if (!zoomInHeld && t.mouseZoomIn.isNotEmpty() && downKeys.containsAll(t.mouseZoomIn)) {
                zoomInHeld = true
                requestZoom(zoomIn = true)
            }
            if (!zoomOutHeld && t.mouseZoomOut.isNotEmpty() && downKeys.containsAll(t.mouseZoomOut)) {
                zoomOutHeld = true
                requestZoom(zoomIn = false)
            }
        } else if (action == KeyEvent.ACTION_UP) {
            downKeys.remove(keyCode)
            if (leftHeld && keyCode in t.mouseLeftClick) {
                leftHeld = false
                leftUp()
            }
            if (rightHeld && keyCode in t.mouseRightClick) rightHeld = false
            if (backHeld && keyCode in t.mouseBack) backHeld = false
            // A release made up by the pinch pause (the stick may still be held): keep zoom "held"
            // so a held stick direction does not zoom again when reading starts back up.
            if (keepZoomHeld && (keyCode in t.mouseZoomIn || keyCode in t.mouseZoomOut)) {
                downKeys.add(keyCode)
                zoomHeldStaleAt = SystemClock.uptimeMillis()
                return true
            }
            if (zoomInHeld && keyCode in t.mouseZoomIn) zoomInHeld = false
            if (zoomOutHeld && keyCode in t.mouseZoomOut) zoomOutHeld = false
        }
        return true
    }

    /** Controller movement: reads the mouse's stick and keeps the pointer moving while pushed. */
    fun onMotion(event: MotionEvent) {
        val t = target ?: return
        val stick = t.mouseStick ?: return
        if (event.action != MotionEvent.ACTION_MOVE) return
        when (stick) {
            MouseStick.LEFT -> {
                stickX = event.getAxisValue(MotionEvent.AXIS_X)
                stickY = event.getAxisValue(MotionEvent.AXIS_Y)
            }
            MouseStick.RIGHT -> {
                val (xAxis, yAxis) = rightStickAxes(event.device)
                stickX = if (xAxis >= 0) event.getAxisValue(xAxis) else 0f
                stickY = if (yAxis >= 0) event.getAxisValue(yAxis) else 0f
            }
        }
        if (PointerMath.pushAmount(hypot(stickX, stickY)) > 0f) startFrameLoop()
    }

    // ---- pointer movement ----

    private fun startFrameLoop() {
        if (frameLoopRunning) return
        frameLoopRunning = true
        lastFrameNanos = 0L
        Choreographer.getInstance().postFrameCallback(frameCallback)
    }

    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            val t = target
            val view = pointerView
            if (t == null || view == null) {
                frameLoopRunning = false
                return
            }
            val dt = if (lastFrameNanos == 0L) 0f else (frameTimeNanos - lastFrameNanos) / 1_000_000_000f
            lastFrameNanos = frameTimeNanos
            val (w, h) = screenSize()
            val (sx, sy) = PointerMath.turnStick(stickX, stickY, t.mouseUpDirection)
            val step = math.step(sx, sy, dt, w, t.mouseSpeed)
            if (step.dxPx == 0f && step.dyPx == 0f && dt > 0f) {
                frameLoopRunning = false
                math.reset()
                edgePushStartedAt = 0L
                return
            }
            lastX = (lastX + step.dxPx).coerceIn(0f, w - 1f)
            lastY = (lastY + step.dyPx).coerceIn(0f, h - 1f)
            view.moveTo(lastX, lastY)
            checkEdgeFlip(sx, w, h)
            wake()
            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    // ---- edge flip ----

    /** When the pointer started pushing into the left or right edge (0 = not pushing). */
    private var edgePushStartedAt = 0L
    private var lastFlipAt = 0L

    /**
     * Edge flip: pushing the pointer into the left or right edge for [EDGE_FLIP_DELAY_MS] swipes the
     * screen one page that way (home screen pages, photos, e-books); keep pushing to flip again every
     * [EDGE_FLIP_REPEAT_MS]. The swipe starts well inside the edge so Android's back swipe never
     * triggers.
     */
    private fun checkEdgeFlip(turnedStickX: Float, w: Float, h: Float) {
        val atRight = lastX >= w - 1f && turnedStickX > EDGE_PUSH_MIN
        val atLeft = lastX <= 0f && turnedStickX < -EDGE_PUSH_MIN
        if (!atRight && !atLeft) {
            edgePushStartedAt = 0L
            return
        }
        val now = SystemClock.uptimeMillis()
        if (edgePushStartedAt == 0L) {
            edgePushStartedAt = now
            return
        }
        if (now - edgePushStartedAt < EDGE_FLIP_DELAY_MS) return
        if (now - lastFlipAt < EDGE_FLIP_REPEAT_MS) return
        lastFlipAt = now
        flipPage(towardRight = atRight, w = w, h = h)
    }

    /** One page swipe: at the right edge the finger moves right to left (next page), and the reverse. */
    private fun flipPage(towardRight: Boolean, w: Float, h: Float) {
        onTakeOverTouch()
        val y = lastY.coerceIn(h * 0.2f, h * 0.8f)
        val (fromX, toX) = if (towardRight) w * 0.85f to w * 0.25f else w * 0.15f to w * 0.75f
        val path = Path().apply {
            moveTo(fromX, y)
            lineTo(toX, y)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, EDGE_FLIP_SWIPE_MS)
        service.dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, mainHandler)
    }

    // ---- fade ----

    private val fadeRunnable = Runnable { pointerView?.animate()?.alpha(FADED_ALPHA)?.setDuration(400L)?.start() }

    /** Shows the pointer fully and restarts the fade timer. */
    private fun wake() {
        val view = pointerView ?: return
        view.animate().cancel()
        view.alpha = 1f
        mainHandler.removeCallbacks(fadeRunnable)
        mainHandler.postDelayed(fadeRunnable, FADE_AFTER_MS)
    }

    // ---- clicks ----

    /**
     * Left click pressed: put a finger down at the pointer, the same way held tap buttons do (a
     * short stroke that stays down). While the button is held, a timer moves the finger to follow
     * the pointer every [DRAG_STEP_MS]; letting go lifts it right away.
     *
     * Build 11 chained each step off the last one's "finished" callback. On device the finger stayed
     * down too long, so every click turned into a long press. Each step is now sent on a timer,
     * only after the previous one has had time to finish, like the working tap buttons.
     */
    private fun leftDown() {
        wake()
        flash()
        onTakeOverTouch()
        mainHandler.removeCallbacks(dragStep)
        fingerDown = true
        fingerX = lastX
        fingerY = lastY
        val down = GestureDescription.StrokeDescription(pathAt(fingerX, fingerY), 0L, DOWN_MS, true)
        if (sendFinger(down)) {
            fingerStroke = down
            lastFingerSentAt = SystemClock.uptimeMillis()
            mainHandler.postDelayed(dragStep, DOWN_MS + STEP_MARGIN_MS)
        } else {
            fingerDown = false
        }
    }

    /** Left click let go: lift the finger (after the last step has finished). */
    private fun leftUp() {
        fingerDown = false
        mainHandler.removeCallbacks(dragStep)
        if (fingerStroke == null) return
        val wait = (lastFingerSentAt + MIN_STEP_GAP_MS - SystemClock.uptimeMillis()).coerceAtLeast(0L)
        mainHandler.postDelayed(liftFinger, wait)
    }

    /** While held: move the finger to the pointer if it has moved. */
    private val dragStep = object : Runnable {
        override fun run() {
            val prev = fingerStroke ?: return
            if (!fingerDown) return
            if (lastX != fingerX || lastY != fingerY) {
                val next = prev.continueStroke(segment(fingerX, fingerY, lastX, lastY), 0L, MOVE_MS, true)
                if (sendFinger(next)) {
                    fingerStroke = next
                    fingerX = lastX
                    fingerY = lastY
                    lastFingerSentAt = SystemClock.uptimeMillis()
                } else {
                    fingerStroke = null
                    fingerDown = false
                    return
                }
            }
            mainHandler.postDelayed(this, DRAG_STEP_MS)
        }
    }

    private val liftFinger = Runnable {
        val prev = fingerStroke ?: return@Runnable
        fingerStroke = null
        val last = prev.continueStroke(segment(fingerX, fingerY, lastX, lastY), 0L, MOVE_MS, false)
        sendFinger(last)
    }

    private fun sendFinger(stroke: GestureDescription.StrokeDescription): Boolean {
        val started = service.dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
        if (!started) Log.w(TAG, "Mouse finger dispatchGesture returned false")
        return started
    }

    private fun segment(fromX: Float, fromY: Float, toX: Float, toY: Float) = Path().apply {
        moveTo(fromX, fromY)
        lineTo(toX, toY)
    }

    /** Right click: a long press at the pointer. */
    private fun rightClick() {
        wake()
        flash()
        onTakeOverTouch()
        val stroke = GestureDescription.StrokeDescription(pathAt(lastX, lastY), 0L, LONG_PRESS_MS)
        service.dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, mainHandler)
    }

    // ---- pinch zoom ----

    /** True while a pinch is playing (until it has finished and the fingers are up). */
    private var pinchRunning = false

    /** Set by the service while it lets go of stick directions for a pinch pause. */
    var keepZoomHeld: Boolean = false

    /** When a zoom input was kept "held" through a pinch pause (0 = none). */
    private var zoomHeldStaleAt = 0L

    /** Zoom presses waiting for the current pinch to finish (true = zoom in). */
    private val queuedZooms = ArrayDeque<Boolean>()

    /**
     * A zoom press. One press is one pinch; holding does nothing extra. If a pinch is already
     * playing, the press waits in line (at most [PinchZoomMath.MAX_QUEUED]; more are dropped) so
     * two quick taps give two zooms, one after the other. Ignored while left click is held, since
     * a pinch would cancel that finger.
     */
    private fun requestZoom(zoomIn: Boolean) {
        if (fingerDown || fingerStroke != null) return
        if (pinchRunning) {
            if (queuedZooms.size < PinchZoomMath.MAX_QUEUED) queuedZooms.addLast(zoomIn)
            return
        }
        playPinch(zoomIn)
    }

    /** Plays one pinch around the pointer where it is right now. */
    private fun playPinch(zoomIn: Boolean) {
        val t = target ?: return
        wake()
        onTakeOverTouch()
        val (w, h) = screenSize()
        val minSpan = ViewConfiguration.get(service).scaledMinimumScalingSpan * MIN_SPAN_MARGIN
        val travel = PinchZoomMath.travelPx(
            t.mouseZoomDistance,
            PinchZoomMath.MIN_TRAVEL_DP * density,
            min(w, h),
        )
        val p = PinchZoomMath.pinch(
            pointerX = lastX,
            pointerY = lastY,
            zoomIn = zoomIn,
            screenWidthPx = w,
            screenHeightPx = h,
            edgeMarginPx = PinchZoomMath.EDGE_MARGIN_DP * density,
            minSpanPx = minSpan,
            travelPx = travel,
        )
        val duration = PinchZoomMath.durationMs(t.mouseZoomSpeed)
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(line(p.aFrom, p.aTo), 0L, duration))
            .addStroke(GestureDescription.StrokeDescription(line(p.bFrom, p.bTo), 0L, duration))
            .build()
        // Stop the pointer and stop reading controller movement, then send the pinch a moment
        // later, so no stick or trigger movement can cancel it.
        stickX = 0f
        stickY = 0f
        pinchRunning = true
        onPinchPause(true)
        pendingPinch = Runnable {
            pendingPinch = null
            val started = service.dispatchGesture(gesture, null, mainHandler)
            if (!started) {
                Log.w(TAG, "Pinch zoom dispatchGesture returned false")
                queuedZooms.clear()
                pinchDone.run()
            } else {
                mainHandler.postDelayed(pinchDone, duration + PINCH_GAP_MS)
            }
        }.also { mainHandler.postDelayed(it, PINCH_PAUSE_LEAD_MS) }
    }

    /** The pinch waiting for the pause to take hold, if any. */
    private var pendingPinch: Runnable? = null

    /** The pinch has finished: play the next waiting zoom, if any. */
    private val pinchDone = Runnable {
        pinchRunning = false
        val next = queuedZooms.removeFirstOrNull()
        if (next != null && target != null) {
            playPinch(next)
        } else {
            queuedZooms.clear()
            onPinchPause(false)
        }
    }

    private fun line(from: PinchZoomMath.Point, to: PinchZoomMath.Point) = Path().apply {
        moveTo(from.x, from.y)
        lineTo(to.x, to.y)
    }

    private fun flash() {
        val t = target ?: return
        if (flashEnabled) AppState.emitTapFlash(lastX, lastY, pointerHeightPx(t) / 2f)
    }

    /** Set by the service from `Settings.confirmationFlashEnabled`. */
    var flashEnabled: Boolean = false

    private fun releaseEverything() {
        downKeys.clear()
        leftHeld = false
        rightHeld = false
        backHeld = false
        zoomInHeld = false
        zoomOutHeld = false
        queuedZooms.clear()
        zoomHeldStaleAt = 0L
        mainHandler.removeCallbacks(pinchDone)
        pendingPinch?.let { mainHandler.removeCallbacks(it) }
        pendingPinch = null
        if (pinchRunning) {
            pinchRunning = false
            onPinchPause(false)
        }
        fingerDown = false
        mainHandler.removeCallbacks(dragStep)
        mainHandler.removeCallbacks(liftFinger)
        if (fingerStroke != null) liftFinger.run()
        stickX = 0f
        stickY = 0f
        math.reset()
    }

    // ---- overlay ----

    private fun addPointerIfNeeded() {
        if (pointerView != null) return
        val (w, h) = screenSize()
        if (lastX < 0f || lastY < 0f) {
            lastX = w / 2f
            lastY = h / 2f
        }
        lastX = lastX.coerceIn(0f, w - 1f)
        lastY = lastY.coerceIn(0f, h - 1f)
        val view = PointerView(service)
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        )
        runCatching { windowManager.addView(view, params) }
            .onSuccess {
                pointerView = view
                view.moveTo(lastX, lastY)
            }
            .onFailure { Log.w(TAG, "Could not add the mouse pointer", it) }
    }

    private fun removePointer() {
        mainHandler.removeCallbacks(fadeRunnable)
        val view = pointerView ?: return
        pointerView = null
        runCatching { windowManager.removeView(view) }
    }

    private fun screenSize(): Pair<Float, Float> {
        val bounds = windowManager.currentWindowMetrics.bounds
        return bounds.width().toFloat() to bounds.height().toFloat()
    }

    private fun pointerHeightPx(t: Target): Float {
        val (w, h) = screenSize()
        val placement = t.portrait ?: t.landscape
        val fromSize = placement?.let { it.radius * min(w, h) } ?: 0f
        return fromSize.takeIf { it > 0f } ?: (DEFAULT_POINTER_DP * density)
    }

    private fun pathAt(x: Float, y: Float) = Path().apply {
        moveTo(x, y)
        lineTo(x, y)
    }

    /** The pointer: an arrow with its tip at the pointer spot, pointing to the top left. */
    private class PointerView(context: Context) : View(context) {
        private var tipX = 0f
        private var tipY = 0f
        private var heightPx = 24f * context.resources.displayMetrics.density
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; style = Paint.Style.FILL }
        private val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            style = Paint.Style.STROKE
            strokeJoin = Paint.Join.ROUND
        }
        private val arrow = Path()

        fun moveTo(x: Float, y: Float) {
            tipX = x
            tipY = y
            invalidate()
        }

        fun setPointerHeight(px: Float) {
            heightPx = px
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            // Classic arrow shape on a 12 x 19 grid, tip at (0, 0).
            val u = heightPx / 19f
            outline.strokeWidth = (1.2f * u).coerceAtLeast(1.5f)
            arrow.reset()
            arrow.moveTo(tipX, tipY)
            arrow.lineTo(tipX, tipY + 16f * u)
            arrow.lineTo(tipX + 4f * u, tipY + 12.5f * u)
            arrow.lineTo(tipX + 7f * u, tipY + 19f * u)
            arrow.lineTo(tipX + 9.5f * u, tipY + 18f * u)
            arrow.lineTo(tipX + 6.5f * u, tipY + 11.5f * u)
            arrow.lineTo(tipX + 11.5f * u, tipY + 11.5f * u)
            arrow.close()
            canvas.drawPath(arrow, fill)
            canvas.drawPath(arrow, outline)
        }
    }

    companion object {
        private const val TAG = "SliverMouse"
        const val FADE_AFTER_MS = 5_000L
        const val FADED_ALPHA = 0.33f
        const val DEFAULT_POINTER_DP = 24f
        const val LONG_PRESS_MS = 650L
        const val EDGE_PUSH_MIN = 0.5f
        const val EDGE_FLIP_DELAY_MS = 800L
        const val EDGE_FLIP_REPEAT_MS = 1_000L
        const val EDGE_FLIP_SWIPE_MS = 250L
        /** Fingers stay a little wider than Android's minimum pinch span, to be safe. */
        private const val MIN_SPAN_MARGIN = 1.1f
        /** Pause after a pinch before the next one, so apps see the fingers lift in between. */
        private const val PINCH_GAP_MS = 80L
        /** Wait after pausing controller movement before the pinch is sent, so the pause is in effect. */
        private const val PINCH_PAUSE_LEAD_MS = 50L
        /** How long a zoom input kept "held" through a pinch pause still counts as held. */
        private const val ZOOM_HELD_STALE_MS = 400L
        /** First touch of a left click: same length as a tap button's touch. */
        private const val DOWN_MS = 60L
        /**
         * Each drag step's length, and how often a step is sent while held. The step fills most of
         * the gap (40 of every 50 ms) so the finger glides instead of jumping (Build 12 used a
         * 20 ms move every 70 ms, which felt bumpy). The 10 ms left over makes sure each step has
         * finished before the next one is sent, which is what keeps clicks working.
         */
        private const val MOVE_MS = 40L
        private const val DRAG_STEP_MS = 50L
        private const val STEP_MARGIN_MS = 10L
        /** Never send the lift until the last step (or the first touch) has had time to finish. */
        private const val MIN_STEP_GAP_MS = DOWN_MS + STEP_MARGIN_MS

        /** Where the pointer was last, kept for the life of the app so it starts there next time. */
        private var lastX = -1f
        private var lastY = -1f
    }
}
