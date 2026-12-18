package com.sliver.gamepanel.overlay

import android.view.KeyEvent
import com.sliver.gamepanel.service.BindableKeys
import com.sliver.gamepanel.service.UnknownButtonNumbers
import com.sliver.gamepanel.service.StickKeys
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.fillMaxWidth
import com.sliver.gamepanel.data.model.TargetAction
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.sliver.gamepanel.ui.theme.Ink
import com.sliver.gamepanel.ui.theme.InkFaint
import com.sliver.gamepanel.ui.theme.MonoCaption
import com.sliver.gamepanel.ui.theme.MonoLabel
import com.sliver.gamepanel.ui.theme.Rose
import com.sliver.gamepanel.ui.theme.SansSmall
import com.sliver.gamepanel.ui.theme.Seam
import com.sliver.gamepanel.ui.theme.Silver
import com.sliver.gamepanel.ui.theme.SilverHi
import com.sliver.gamepanel.ui.theme.Spectral
import com.sliver.gamepanel.ui.theme.SpectralSoft
import com.sliver.gamepanel.ui.theme.VioletRich
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.sp
import com.sliver.gamepanel.ui.theme.SansBody
import com.sliver.gamepanel.ui.theme.DrawerDivider
import androidx.compose.foundation.Canvas
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import com.sliver.gamepanel.ui.theme.InkSoft
import kotlin.math.roundToInt

/** One-shot fade of the whole editor when it appears/leaves; disabled under reduced motion. */
private const val EDITOR_FADE_MILLIS = 180

// Editor text sizes, larger than the drawer's compact styles so labels and buttons are easy to
// read and tap on a tablet held at arm's length.
private val EditorTitle = SansBody.copy(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Bold)
private val EditorBody = SansBody.copy(fontSize = 15.sp, lineHeight = 20.sp)
private val EditorCaption = SansSmall.copy(fontSize = 12.sp, lineHeight = 16.sp)
private val EditorFieldText = SansSmall.copy(fontSize = 15.sp, lineHeight = 20.sp)
private val EditorSizeText = SansBody.copy(fontSize = 16.sp, lineHeight = 20.sp, fontWeight = FontWeight.Bold)
private val EditorSettingName = SansBody.copy(fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold)
private val EditorStepperSymbol = SansBody.copy(fontSize = 20.sp, lineHeight = 22.sp, fontWeight = FontWeight.Bold)
private val EditorToolCompact = SansBody.copy(fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.Bold)

/** "+ Add" and "Done" are wider than "+ Special", since they are used most. */
private const val TOOLBAR_MAIN_BUTTON_MIN_WIDTH_DP = 96

private val CircleGlyphText = MonoLabel.copy(fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.Bold)

/** Fill for plain buttons in the editor (for example the prompt's Cancel). */
private val EditorButtonFill = Color(0xFFD6D8E2)

/**
 * The placement editor (task P3, AC10 — the placement/editing half; capture during play is P4/P5).
 *
 * This is the "Screen adapter / Key adapter" placement editor from CONTEXT.md: a single fullscreen
 * overlay-window Compose surface, layered above the game, holding the dim scrim, the movable frosted
 * **mapping toolbar** (add + Done), the "move here to delete" zone, the add-button **prompt** bubble,
 * the translucent labeled **circles**, and the selected circle's stepper/label panel. It renders
 * only while an editor session is open — the always-present sliver/shelf windows draw no circles or
 * glyphs, so glyphs never show during play (spec: "glyphs appear only in edit mode, never during
 * play").
 *
 * All state and logic live in [PlacementEditorController]; this file is the "state in, pixels out"
 * view. Gestures:
 *  - **finger-place**: single-pointer drag on a circle moves it (via [controller].moveSelected).
 *  - **pinch resize**: a second pointer on the same circle scales its radius; released over the
 *    delete zone deletes it.
 *  - **stepper resize**: the selected circle's +/- panel adjusts the same radius (both, per spec).
 *  - **toolbar drag**: the dot handle repositions the whole toolbar.
 *
 * @param controller the session state holder (see its doc comment for the key-capture scope note).
 * @param reduceMotion AC9: when true the appearance fade is dropped (snaps straight to visible).
 * @param radiusResizable `Settings.tapRadiusResizable`. When false (the default), the selected
 *   circle's stepper is hidden and pinch-resize is a no-op — resize is dormant, off by default, with
 *   no UI to enable it. Dragging, selection, and label editing are unaffected.
 * @param onDone invoked when the toolbar's Done is tapped — the caller ([OverlayService]) persists
 *   [PlacementEditorController.buildTargets], tears down this window, and reopens the drawer.
 */
@Composable
fun PlacementEditor(
    controller: PlacementEditorController,
    reduceMotion: Boolean,
    radiusResizable: Boolean,
    onDone: () -> Unit,
) {
    val fade = remember { Animatable(0f) }
    LaunchedEffect(reduceMotion) {
        if (reduceMotion) fade.snapTo(1f) else fade.animateTo(1f, tween(EDITOR_FADE_MILLIS))
    }

    // The delete area's live bounds in window px, reported by the movable delete/label box each
    // time it is laid out (it moves when dragged). Circles are hit-tested against it on release.
    var deleteAreaBounds by remember { mutableStateOf<Rect?>(null) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .alpha(fade.value),
    ) {
        // Dim scrim over the dimmed game (mockup `.dim`). Tapping empty space cancels a pending
        // capture prompt; it never eats circle touches (circles are drawn above and consume first).
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0x6B0A0516))
                .pointerInput(Unit) {
                    awaitEachGesture {
                        awaitFirstDown()
                        val up = waitForUpOrCancellation()
                        if (up != null && controller.isCapturing) controller.cancelCapture()
                    }
                },
        )

        // Movable box: the delete area plus the selected circle's label field (and the dormant radius
        // stepper). Drawn under the circles so a circle dragged onto it stays visible.
        DeleteLabelBox(
            controller = controller,
            showStepper = radiusResizable,
            onDeleteAreaBounds = { deleteAreaBounds = it },
        )

        // Circles. Each reads its own snapshot-state geometry, so moving/resizing one recomposes
        // only it. Selection ring + glyph label render here; the label field is in the movable box.
        controller.circles.forEach { circle ->
            PlacedCircle(
                circle = circle,
                selected = controller.selectedId == circle.id,
                onSelect = { controller.select(circle.id) },
                onMove = { dx, dy -> controller.moveSelected(dx, dy) },
                // Pinch-resize is gated on the dormant tap-radius-resize setting (default off): when
                // disabled it's a no-op, so a second finger just co-drags rather than scaling.
                onPinch = if (radiusResizable) {
                    { zoom -> controller.pinchSelected(zoom) }
                } else {
                    {}
                },
                onRelease = {
                    deleteAreaBounds?.let { b ->
                        controller.deleteIfInZone(circle, b.left, b.top, b.right, b.bottom)
                    }
                },
            )
        }

        if (controller.isCapturing && !controller.isMouseMenuOpen && !controller.isSystemMenuOpen && !controller.isSwipeMenuOpen &&
            !controller.isVolumeMenuOpen
        ) {
            PromptBubble(onCancel = { controller.cancelCapture() })
        }

        if (controller.isMouseMenuOpen) {
            MouseMenu(controller)
        }

        if (controller.isSystemMenuOpen) {
            SystemMenu(controller)
        }

        if (controller.isSwipeMenuOpen) {
            SwipeMenu(controller)
        }

        if (controller.isVolumeMenuOpen) {
            VolumeMenu(controller)
        }

        if (controller.isSpecialPickerOpen) {
            SpecialPicker(
                onPick = { action -> controller.startSpecialCapture(action) },
                onCancel = { controller.closeSpecialPicker() },
            )
        }

        MappingToolbar(controller = controller, onDone = onDone)
    }
}

// ---- circle ----

/**
 * A single translucent labeled circle (mockup `.circle`). Its geometry comes from the [circle]'s
 * snapshot state; a single hand-rolled [awaitEachGesture] loop disambiguates finger-place (one
 * pointer -> pan) from pinch-resize (two pointers -> zoom) and fires [onRelease] on finger-lift for
 * the delete-zone hit-test. The loop is inlined directly inside `awaitEachGesture` (not a wrapper
 * suspend fn) to avoid the `@RestrictsSuspension` compile error task 8 documented hitting.
 */
@Composable
private fun PlacedCircle(
    circle: EditorCircle,
    selected: Boolean,
    onSelect: () -> Unit,
    onMove: (Float, Float) -> Unit,
    onPinch: (Float) -> Unit,
    onRelease: () -> Unit,
) {
    val density = LocalDensity.current
    val diameterDp = with(density) { (circle.radiusPx * 2f).toDp() }
    val topLeftX = (circle.centerXPx - circle.radiusPx).roundToInt()
    val topLeftY = (circle.centerYPx - circle.radiusPx).roundToInt()

    Box(
        modifier = Modifier
            .offsetPx(topLeftX, topLeftY)
            .size(diameterDp)
            .background(
                brush = if (circle.action == TargetAction.MOUSE) {
                    // The mouse circle is mint so it stands out from the violet circles.
                    Brush.radialGradient(colors = listOf(MouseMint, MouseMint))
                } else {
                    Brush.radialGradient(
                        colors = listOf(SpectralSoft.copy(alpha = 0.75f), VioletRich.copy(alpha = 0.75f)),
                    )
                },
                shape = CircleShape,
            )
            .border(
                width = if (selected) 2.dp else 1.5.dp,
                color = if (selected) SpectralSoft else SilverHi.copy(alpha = 0.85f),
                shape = CircleShape,
            )
            .pointerInput(circle.id) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    onSelect()
                    var prevDistance = 0f
                    while (true) {
                        val event = awaitPointerEvent()
                        val pressed = event.changes.filter { it.pressed }
                        if (pressed.isEmpty()) break
                        var sumX = 0f
                        var sumY = 0f
                        pressed.forEach { ch ->
                            val pc = ch.positionChange()
                            sumX += pc.x
                            sumY += pc.y
                        }
                        if (sumX != 0f || sumY != 0f) onMove(sumX / pressed.size, sumY / pressed.size)
                        if (pressed.size >= 2) {
                            val a = pressed[0].position
                            val b = pressed[1].position
                            val d = PlacementEditorMath.distance(a.x, a.y, b.x, b.y)
                            if (prevDistance > 0f && d > 0f) onPinch(d / prevDistance)
                            prevDistance = d
                        } else {
                            prevDistance = 0f
                        }
                        pressed.forEach { it.consume() }
                    }
                    onRelease()
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        if (circle.action == TargetAction.MOUSE && circle.label.isBlank()) {
            // Mouse circle: a black pointer arrow (white is too hard to see on mint).
            MousePointerIcon(fill = Color.Black, modifier = Modifier.size(diameterDp * 0.55f))
        } else if (circle.action.isScroll && circle.label.isBlank()) {
            // Special scroll button: a drawn arrow instead of the key name.
            ScrollArrowIcon(
                up = circle.action == TargetAction.SCROLL_UP,
                color = Color.White,
                modifier = Modifier.size(diameterDp * 0.6f),
            )
        } else if (circle.action == TargetAction.SYSTEM && circle.label.isBlank()) {
            // System buttons circle: a drawn house, since it has no single key name.
            HomeIcon(color = Color.White, modifier = Modifier.size(diameterDp * 0.55f))
        } else if (circle.action == TargetAction.SWIPE && circle.label.isBlank()) {
            // Swipe circle: a drawn two-way arrow, since it has no single key name.
            SwipeIcon(color = Color.White, modifier = Modifier.size(diameterDp * 0.6f))
        } else if (circle.action == TargetAction.VOLUME && circle.label.isBlank()) {
            // Media volume circle: a drawn speaker, since it has no single key name.
            SpeakerIcon(color = Color.White, modifier = Modifier.size(diameterDp * 0.6f))
        } else if (circle.action == TargetAction.TURBO_TAP || circle.action == TargetAction.SCREENSHOT) {
            // Turbo tap: a small bolt over the key name, so it can be told from a plain tap button.
            // Screenshot: a small camera, the same way.
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                if (circle.action == TargetAction.SCREENSHOT) {
                    CameraIcon(color = Color.White, modifier = Modifier.size(diameterDp * 0.3f))
                } else {
                    BoltIcon(color = Color.White, modifier = Modifier.size(diameterDp * 0.3f))
                }
                Text(
                    text = circleGlyph(circle.label, circle.keycodes),
                    style = CircleGlyphText,
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                )
            }
        } else {
            Text(
                text = circleGlyph(circle.label, circle.keycodes),
                style = CircleGlyphText,
                color = Color.White,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/** A house for the system buttons, drawn in code on a 24 x 24 grid. */
@Composable
private fun HomeIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val u = size.minDimension / 24f
        val house = Path().apply {
            moveTo(12f * u, 3f * u)
            lineTo(2.5f * u, 11.5f * u)
            lineTo(5.5f * u, 11.5f * u)
            lineTo(5.5f * u, 21f * u)
            lineTo(10f * u, 21f * u)
            lineTo(10f * u, 15f * u)
            lineTo(14f * u, 15f * u)
            lineTo(14f * u, 21f * u)
            lineTo(18.5f * u, 21f * u)
            lineTo(18.5f * u, 11.5f * u)
            lineTo(21.5f * u, 11.5f * u)
            close()
        }
        drawPath(house, color)
    }
}

/** A camera for the screenshot button, drawn in code on a 24 x 24 grid. */
@Composable
private fun CameraIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val u = size.minDimension / 24f
        val w = 2.2f * u
        val body = Path().apply {
            moveTo(3f * u, 7.5f * u)
            lineTo(8.5f * u, 7.5f * u)
            lineTo(10f * u, 4.5f * u)
            lineTo(14f * u, 4.5f * u)
            lineTo(15.5f * u, 7.5f * u)
            lineTo(21f * u, 7.5f * u)
            lineTo(21f * u, 19.5f * u)
            lineTo(3f * u, 19.5f * u)
            close()
        }
        drawPath(body, color, style = Stroke(width = w, join = StrokeJoin.Round))
        drawCircle(color, radius = 3.2f * u, center = Offset(12f * u, 13.5f * u), style = Stroke(width = w))
    }
}

/** A speaker with two sound waves for the media volume circle, drawn in code on a 24 x 24 grid. */
@Composable
private fun SpeakerIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val u = size.minDimension / 24f
        val w = 2.2f * u
        val body = Path().apply {
            moveTo(3f * u, 9.5f * u)
            lineTo(7f * u, 9.5f * u)
            lineTo(12f * u, 5f * u)
            lineTo(12f * u, 19f * u)
            lineTo(7f * u, 14.5f * u)
            lineTo(3f * u, 14.5f * u)
            close()
        }
        drawPath(body, color)
        val waves = Path().apply {
            moveTo(15f * u, 9f * u)
            cubicTo(16.7f * u, 11f * u, 16.7f * u, 13f * u, 15f * u, 15f * u)
            moveTo(17.5f * u, 6f * u)
            cubicTo(20.8f * u, 10f * u, 20.8f * u, 14f * u, 17.5f * u, 18f * u)
        }
        drawPath(waves, color, style = Stroke(width = w, cap = StrokeCap.Round))
    }
}

/** A two-way sideways arrow for the swipe left and swipe right circle, drawn in code on a 24 x 24 grid. */
@Composable
private fun SwipeIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val u = size.minDimension / 24f
        val w = 2.8f * u
        drawLine(color, Offset(3.5f * u, 12f * u), Offset(20.5f * u, 12f * u), strokeWidth = w, cap = StrokeCap.Round)
        val heads = Path().apply {
            moveTo(8.5f * u, 7f * u)
            lineTo(3.5f * u, 12f * u)
            lineTo(8.5f * u, 17f * u)
            moveTo(15.5f * u, 7f * u)
            lineTo(20.5f * u, 12f * u)
            lineTo(15.5f * u, 17f * u)
        }
        drawPath(heads, color, style = Stroke(width = w, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

/** A lightning bolt for turbo tap, drawn in code on a 24 x 24 grid so it looks the same everywhere. */
@Composable
private fun BoltIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val u = size.minDimension / 24f
        val bolt = Path().apply {
            moveTo(14f * u, 2f * u)
            lineTo(5f * u, 14f * u)
            lineTo(11f * u, 14f * u)
            lineTo(10f * u, 22f * u)
            lineTo(19f * u, 10f * u)
            lineTo(13f * u, 10f * u)
            close()
        }
        drawPath(bolt, color)
    }
}

/** Bold arrow for the mouse's "Up direction" setting, turned [quarterTurns] clockwise from up. */
@Composable
private fun UpDirectionArrow(quarterTurns: Int, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.rotate(90f * quarterTurns)) {
        val u = size.minDimension / 24f
        val w = 3.4f * u
        drawLine(Ink, Offset(12f * u, 20f * u), Offset(12f * u, 5f * u), strokeWidth = w, cap = StrokeCap.Round)
        val head = Path().apply {
            moveTo(5.5f * u, 11f * u)
            lineTo(12f * u, 4.5f * u)
            lineTo(18.5f * u, 11f * u)
        }
        drawPath(head, Ink, style = Stroke(width = w, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

/** Mint for the mouse circle. */
private val MouseMint = Color(0xFF30FFC4)

/** A mouse pointer arrow pointing to the top left, drawn in code. */
@Composable
private fun MousePointerIcon(fill: Color, modifier: Modifier = Modifier, outline: Color? = null) {
    Canvas(modifier = modifier) {
        val u = size.minDimension / 19f
        val left = (size.width - 12f * u) / 2f
        val top = (size.height - 19f * u) / 2f
        fun p(x: Float, y: Float) = Offset(left + x * u, top + y * u)
        val arrow = Path().apply {
            val pts = listOf(p(0f, 0f), p(0f, 16f), p(4f, 12.5f), p(7f, 19f), p(9.5f, 18f), p(6.5f, 11.5f), p(11.5f, 11.5f))
            moveTo(pts[0].x, pts[0].y)
            pts.drop(1).forEach { lineTo(it.x, it.y) }
            close()
        }
        drawPath(arrow, fill)
        if (outline != null) drawPath(arrow, outline, style = Stroke(width = 1.2f * u, join = StrokeJoin.Round))
    }
}

/** Up or down arrow for scroll buttons, drawn in code so it looks the same on every device. */
@Composable
private fun ScrollArrowIcon(up: Boolean, color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val u = size.minDimension / 24f
        val w = 2.8f * u
        fun p(x: Float, y: Float) = Offset(x * u, (if (up) 24f - y else y) * u)
        drawLine(color, p(12f, 4f), p(12f, 20f), strokeWidth = w, cap = StrokeCap.Round)
        val head = Path().apply {
            val a = p(6f, 14f)
            val b = p(12f, 20f)
            val c = p(18f, 14f)
            moveTo(a.x, a.y)
            lineTo(b.x, b.y)
            lineTo(c.x, c.y)
        }
        drawPath(head, color, style = Stroke(width = w, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

// ---- movable delete/label box ----

private const val DELETE_AREA_HEIGHT_DP = 52
private const val DELETE_BOX_TOP_DP = 16

/** Text color for the delete area: a deeper rose that stays readable on the silver box. */
private val DeleteAreaText = Color(0xFFD23A6E)

/**
 * One movable box holding the "Drag here to delete" drop area and, under it, the selected circle's
 * label field (plus the radius stepper when tap-radius resize is on). It starts top-center and can
 * be dragged anywhere by its handle, the same way as the toolbar, so it never blocks a spot where a
 * circle needs to go. The drop area reports its live bounds through [onDeleteAreaBounds] so the
 * circle release hit-test always matches where the area is drawn.
 */
@Composable
private fun DeleteLabelBox(
    controller: PlacementEditorController,
    showStepper: Boolean,
    onDeleteAreaBounds: (Rect) -> Unit,
) {
    val density = LocalDensity.current
    var boxSize by remember { mutableStateOf(IntSize.Zero) }
    val topMarginPx = with(density) { DELETE_BOX_TOP_DP.dp.toPx() }

    Box(modifier = Modifier.fillMaxSize()) {
        // Layout (approved mock): the delete area runs edge to edge on top; the drag handle sits in
        // the middle row beside a shorter label field; Size, Distance, and Speed share the bottom row.
        Column(
            modifier = Modifier
                .offsetPx(controller.deleteBoxXPx, controller.deleteBoxYPx)
                .onSizeChanged { size ->
                    boxSize = size
                    controller.initDeleteBoxPosition(size.width.toFloat(), size.height.toFloat(), topMarginPx)
                }
                .frostedPill(cornerDp = 18)
                .padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .width(BOX_CONTENT_WIDTH_DP.dp)
                    .height(DELETE_AREA_HEIGHT_DP.dp)
                    .onGloballyPositioned { coords -> onDeleteAreaBounds(coords.boundsInRoot()) }
                    .background(Rose.copy(alpha = 0.16f), RoundedCornerShape(12.dp))
                    .border(1.5.dp, Rose.copy(alpha = 0.75f), RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "Drag here to delete",
                    style = EditorBody,
                    color = DeleteAreaText,
                    textAlign = TextAlign.Center,
                )
            }
            val sel = controller.selected
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                DragHandle { dx, dy ->
                    controller.onDeleteBoxDrag(dx, dy, boxSize.width.toFloat(), boxSize.height.toFloat())
                }
                if (sel != null) {
                    OutlinedTextField(
                        value = sel.label,
                        onValueChange = { controller.setSelectedLabel(it) },
                        singleLine = true,
                        placeholder = { Text(text = "Label (optional)", style = EditorFieldText, color = InkFaint) },
                        textStyle = EditorFieldText,
                        modifier = Modifier.width(LABEL_FIELD_WIDTH_DP.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = Ink,
                            unfocusedTextColor = Ink,
                            focusedBorderColor = Spectral,
                            unfocusedBorderColor = Seam,
                        ),
                    )
                }
            }
            val hasEditButtons = sel != null &&
                (
                    sel.action == TargetAction.MOUSE || sel.action == TargetAction.SYSTEM ||
                        sel.action == TargetAction.SWIPE || sel.action == TargetAction.VOLUME
                    )
            if (sel != null && (showStepper || hasEditButtons || sel.action.isScroll || sel.action == TargetAction.TURBO_TAP)) {
                Row(
                    modifier = Modifier.width(BOX_CONTENT_WIDTH_DP.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    // Left side: Size (only when tap-radius resize is enabled) and, under it for the
                    // mouse and system buttons circles, "Edit buttons" to reopen their setup menu.
                    if (showStepper || hasEditButtons) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (showStepper) {
                                val radiusDp = with(density) { sel.radiusPx.toDp().value }.roundToInt()
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Text(text = "Size", style = EditorSettingName, color = Ink)
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        StepperButton(symbol = "−", onClick = { controller.stepSelected(false) })
                                        StepperValue("$radiusDp")
                                        StepperButton(symbol = "+", onClick = { controller.stepSelected(true) })
                                    }
                                }
                            }
                            if (hasEditButtons) {
                                EditButtonsButton(
                                    onClick = {
                                        when (sel.action) {
                                            TargetAction.MOUSE -> controller.editMouseButtons()
                                            TargetAction.SWIPE -> controller.editSwipeButtons()
                                            TargetAction.VOLUME -> controller.editVolumeButtons()
                                            else -> controller.editSystemButtons()
                                        }
                                    },
                                )
                            }
                        }
                    }
                    // Mouse only: pointer Speed (1 to 10). Size above sets the pointer's size.
                    if (sel.action == TargetAction.MOUSE) {
                        if (showStepper || hasEditButtons) {
                            Box(
                                modifier = Modifier
                                    .width(1.dp)
                                    .height(64.dp)
                                    .background(Seam),
                            )
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            horizontalAlignment = Alignment.End,
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            CompactSetting(
                                name = "Speed",
                                valueText = "${sel.mouseSpeed}",
                                onMinus = { controller.stepSelectedMouseSpeed(false) },
                                onPlus = { controller.stepSelectedMouseSpeed(true) },
                            )
                            // Dead zone: how far the stick must be pushed before the pointer moves.
                            CompactSetting(
                                name = "Dead zone",
                                valueText = "${sel.mouseDeadZone}%",
                                onMinus = { controller.stepSelectedMouseDeadZone(false) },
                                onPlus = { controller.stepSelectedMouseDeadZone(true) },
                            )
                            // "Up direction": the bold arrow shows which way to push the stick for
                            // up; the turn button turns it a quarter turn clockwise.
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                UpDirectionArrow(quarterTurns = sel.mouseUpDirection, modifier = Modifier.size(24.dp))
                                Text(text = "Up direction", style = EditorSettingName, color = Ink)
                                StepperButton(symbol = "↻", onClick = { controller.turnSelectedMouseUp() })
                            }
                        }
                    }
                    // Turbo tap only: Speed, in taps per second (1 to 11).
                    if (sel.action == TargetAction.TURBO_TAP) {
                        if (showStepper) {
                            Box(
                                modifier = Modifier
                                    .width(1.dp)
                                    .height(64.dp)
                                    .background(Seam),
                            )
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            horizontalAlignment = Alignment.End,
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            CompactSetting(
                                name = "Speed",
                                valueText = "${sel.turboTapsPerSecond}",
                                onMinus = { controller.stepSelectedTurboSpeed(false) },
                                onPlus = { controller.stepSelectedTurboSpeed(true) },
                            )
                            Text(text = "taps a second", style = EditorCaption, color = Ink)
                        }
                    }
                    // Swipe circle only: Distance (how long one swipe is) and Speed.
                    if (sel.action == TargetAction.SWIPE) {
                        Box(
                            modifier = Modifier
                                .width(1.dp)
                                .height(64.dp)
                                .background(Seam),
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            horizontalAlignment = Alignment.End,
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            CompactSetting(
                                name = "Distance",
                                valueText = "${sel.swipeDistance}",
                                onMinus = { controller.stepSelectedSwipeDistance(false) },
                                onPlus = { controller.stepSelectedSwipeDistance(true) },
                            )
                            CompactSetting(
                                name = "Speed",
                                valueText = "${sel.swipeSpeed}",
                                onMinus = { controller.stepSelectedSwipeSpeed(false) },
                                onPlus = { controller.stepSelectedSwipeSpeed(true) },
                            )
                        }
                    }
                    // Scroll buttons only: Distance and Speed, each right beside its buttons.
                    if (sel.action.isScroll) {
                        if (showStepper) {
                            Box(
                                modifier = Modifier
                                    .width(1.dp)
                                    .height(64.dp)
                                    .background(Seam),
                            )
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            horizontalAlignment = Alignment.End,
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            CompactSetting(
                                name = "Distance",
                                valueText = "${sel.scrollDistancePercent}",
                                onMinus = { controller.stepSelectedScrollDistance(false) },
                                onPlus = { controller.stepSelectedScrollDistance(true) },
                            )
                            CompactSetting(
                                name = "Speed",
                                valueText = "${sel.scrollSpeed}",
                                onMinus = { controller.stepSelectedScrollSpeed(false) },
                                onPlus = { controller.stepSelectedScrollSpeed(true) },
                            )
                        }
                    }
                }
            }
            // Mouse only: the pinch zoom settings get their own row under a thin line, since there
            // is no room for them beside Size.
            if (sel != null && sel.action == TargetAction.MOUSE) {
                Column(
                    modifier = Modifier.width(BOX_CONTENT_WIDTH_DP.dp),
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(1.dp)
                            .background(Seam),
                    )
                    CompactSetting(
                        name = "Zoom distance",
                        valueText = "${sel.mouseZoomDistance}",
                        onMinus = { controller.stepSelectedZoomDistance(false) },
                        onPlus = { controller.stepSelectedZoomDistance(true) },
                    )
                    CompactSetting(
                        name = "Zoom speed",
                        valueText = "${sel.mouseZoomSpeed}",
                        onMinus = { controller.stepSelectedZoomSpeed(false) },
                        onPlus = { controller.stepSelectedZoomSpeed(true) },
                    )
                }
            }
        }
    }
}

/** Box content width: drag handle (48) + gap (8) + label field. The delete area spans all of it. */
private const val LABEL_FIELD_WIDTH_DP = 280
private const val BOX_CONTENT_WIDTH_DP = 48 + 8 + LABEL_FIELD_WIDTH_DP

/** Drag handle shared by the toolbar and the delete/label box: a 36 x 48 dp "⋮⋮" grip. */
@Composable
private fun DragHandle(onDrag: (Float, Float) -> Unit) {
    Box(
        modifier = Modifier
            .size(width = 48.dp, height = 56.dp)
            .pointerInput(Unit) {
                detectDragGestures { change, drag ->
                    change.consume()
                    onDrag(drag.x, drag.y)
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .background(InkSoft.copy(alpha = 0.08f), RoundedCornerShape(12.dp))
                .border(1.dp, InkSoft.copy(alpha = 0.18f), RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center,
        ) {
            MoveArrowIcon(color = InkSoft, modifier = Modifier.size(30.dp))
        }
    }
}

/**
 * Four-way "move" arrow, drawn on a 24 x 24 grid and scaled to [modifier]'s size: a plus with an
 * arrowhead at each end. Drawn in code (not a font glyph) so it looks the same on every device.
 */
@Composable
private fun MoveArrowIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val u = size.minDimension / 24f
        val stroke = Stroke(width = 2.4f * u, cap = StrokeCap.Round, join = StrokeJoin.Round)
        fun p(x: Float, y: Float) = Offset(x * u, y * u)
        drawLine(color, p(12f, 3f), p(12f, 21f), strokeWidth = stroke.width, cap = StrokeCap.Round)
        drawLine(color, p(3f, 12f), p(21f, 12f), strokeWidth = stroke.width, cap = StrokeCap.Round)
        listOf(
            listOf(p(9f, 6f), p(12f, 3f), p(15f, 6f)),
            listOf(p(9f, 18f), p(12f, 21f), p(15f, 18f)),
            listOf(p(6f, 9f), p(3f, 12f), p(6f, 15f)),
            listOf(p(18f, 9f), p(21f, 12f), p(18f, 15f)),
        ).forEach { (a, b, c) ->
            val head = Path().apply {
                moveTo(a.x, a.y)
                lineTo(b.x, b.y)
                lineTo(c.x, c.y)
            }
            drawPath(head, color, style = stroke)
        }
    }
}

/** "Edit buttons": reopens a mouse or system buttons circle's setup menu with its buttons filled in. */
@Composable
private fun EditButtonsButton(onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .height(40.dp)
            .background(EditorButtonFill, RoundedCornerShape(10.dp))
            .border(1.dp, DrawerDivider, RoundedCornerShape(10.dp))
            .tapGesture(onClick)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text = "Edit buttons", style = EditorBody, color = VioletRich, maxLines = 1, softWrap = false)
    }
}

@Composable
private fun StepperButton(symbol: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(36.dp)
            .background(Spectral.copy(alpha = 0.1f), CircleShape)
            .border(1.5.dp, Spectral.copy(alpha = 0.45f), CircleShape)
            .tapGesture(onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(text = symbol, style = EditorStepperSymbol, color = Spectral)
    }
}

/** One setting (Distance, Speed): its name right beside "−" value "+". */
@Composable
private fun CompactSetting(name: String, valueText: String, onMinus: () -> Unit, onPlus: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(text = name, style = EditorSettingName, color = Ink)
        StepperButton(symbol = "−", onClick = onMinus)
        StepperValue(valueText)
        StepperButton(symbol = "+", onClick = onPlus)
    }
}

@Composable
private fun StepperValue(text: String) {
    Text(
        text = text,
        style = EditorSizeText,
        color = Ink,
        textAlign = TextAlign.Center,
        modifier = Modifier.widthIn(min = 34.dp),
    )
}

// ---- mouse setup menu ----

/**
 * Mouse setup menu (approved mock): tap a row, then push a stick (Move) or press any input (the
 * others). Done places the mouse circle; rows left empty are not used.
 */
@Composable
private fun MouseMenu(controller: PlacementEditorController) {
    val waiting = controller.mouseWaitingRow
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            modifier = Modifier
                .width(320.dp)
                .frostedPill()
                .border(1.dp, Spectral.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
                .padding(horizontal = 18.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MousePointerIcon(fill = InkSoft, modifier = Modifier.size(20.dp))
                Text(text = "Mouse", style = EditorTitle, color = Ink)
            }
            // Caveat, shown every time the menu opens (Android's rule; see refreshStickListening).
            Text(
                text = "Caveat: while the mouse is on, the sticks and D-pad only work in Sliver. " +
                    "They won't reach your game or emulator. This is Android's rule.",
                style = EditorCaption,
                color = Ink,
            )
            val stickText = when (controller.draftMouseStick) {
                com.sliver.gamepanel.data.model.MouseStick.LEFT -> "Left stick"
                com.sliver.gamepanel.data.model.MouseStick.RIGHT -> "Right stick"
                null -> null
            }
            MouseMenuRow("Move", stickText, waiting == PlacementEditorController.MouseRow.MOVE, "Push a stick…") {
                controller.tapMouseRow(PlacementEditorController.MouseRow.MOVE)
            }
            MouseMenuRow("Left click", controller.draftLeftClick.glyphOrNull(), waiting == PlacementEditorController.MouseRow.LEFT_CLICK) {
                controller.tapMouseRow(PlacementEditorController.MouseRow.LEFT_CLICK)
            }
            MouseMenuRow("Right click", controller.draftRightClick.glyphOrNull(), waiting == PlacementEditorController.MouseRow.RIGHT_CLICK) {
                controller.tapMouseRow(PlacementEditorController.MouseRow.RIGHT_CLICK)
            }
            MouseMenuRow("Back", controller.draftBack.glyphOrNull(), waiting == PlacementEditorController.MouseRow.BACK) {
                controller.tapMouseRow(PlacementEditorController.MouseRow.BACK)
            }
            MouseMenuRow("Zoom in", controller.draftZoomIn.glyphOrNull(), waiting == PlacementEditorController.MouseRow.ZOOM_IN) {
                controller.tapMouseRow(PlacementEditorController.MouseRow.ZOOM_IN)
            }
            MouseMenuRow("Zoom out", controller.draftZoomOut.glyphOrNull(), waiting == PlacementEditorController.MouseRow.ZOOM_OUT) {
                controller.tapMouseRow(PlacementEditorController.MouseRow.ZOOM_OUT)
            }
            Row(
                modifier = Modifier.padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .background(EditorButtonFill, RoundedCornerShape(10.dp))
                        .border(1.dp, DrawerDivider, RoundedCornerShape(10.dp))
                        .tapGesture { controller.cancelMouseMenu() },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(text = "Cancel", style = EditorBody, color = VioletRich)
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .background(Spectral, RoundedCornerShape(10.dp))
                        .tapGesture { controller.finishMouseMenu() },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(text = "Done", style = EditorTitle, color = Color.White)
                }
            }
        }
    }
}

private fun Set<Int>.glyphOrNull(): String? = if (isEmpty()) null else circleGlyph("", this)

// ---- system buttons setup menu ----

/**
 * System buttons setup menu: tap a row, then press the input for it. Done places the circle; rows
 * left empty are not used.
 */
@Composable
private fun SystemMenu(controller: PlacementEditorController) {
    val waiting = controller.systemWaitingRow
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            modifier = Modifier
                .width(320.dp)
                .frostedPill()
                .border(1.dp, Spectral.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
                .padding(horizontal = 18.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HomeIcon(color = InkSoft, modifier = Modifier.size(20.dp))
                Text(text = "System buttons", style = EditorTitle, color = Ink)
            }
            Text(text = "Set one, two, or all three.", style = EditorCaption, color = Ink)
            MouseMenuRow("Home", controller.draftSystemHome.glyphOrNull(), waiting == PlacementEditorController.SystemRow.HOME) {
                controller.tapSystemRow(PlacementEditorController.SystemRow.HOME)
            }
            MouseMenuRow("Recents", controller.draftSystemRecents.glyphOrNull(), waiting == PlacementEditorController.SystemRow.RECENTS) {
                controller.tapSystemRow(PlacementEditorController.SystemRow.RECENTS)
            }
            MouseMenuRow("Back", controller.draftSystemBack.glyphOrNull(), waiting == PlacementEditorController.SystemRow.BACK) {
                controller.tapSystemRow(PlacementEditorController.SystemRow.BACK)
            }
            Row(
                modifier = Modifier.padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .background(EditorButtonFill, RoundedCornerShape(10.dp))
                        .border(1.dp, DrawerDivider, RoundedCornerShape(10.dp))
                        .tapGesture { controller.cancelSystemMenu() },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(text = "Cancel", style = EditorBody, color = VioletRich)
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .background(Spectral, RoundedCornerShape(10.dp))
                        .tapGesture { controller.finishSystemMenu() },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(text = "Done", style = EditorTitle, color = Color.White)
                }
            }
        }
    }
}

// ---- swipe left and swipe right setup menu ----

/**
 * Swipe setup menu: tap a row, then press the input for it. Done places the circle (or, from
 * "Edit buttons", updates it); a row left empty is not used, so one row is enough.
 */
@Composable
private fun SwipeMenu(controller: PlacementEditorController) {
    val waiting = controller.swipeWaitingRow
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            modifier = Modifier
                .width(320.dp)
                .frostedPill()
                .border(1.dp, Spectral.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
                .padding(horizontal = 18.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SwipeIcon(color = InkSoft, modifier = Modifier.size(20.dp))
                Text(text = "Swipe left and right", style = EditorTitle, color = Ink)
            }
            Text(text = "Set one or both. It swipes where you place the circle.", style = EditorCaption, color = Ink)
            MouseMenuRow("Swipe left", controller.draftSwipeLeft.glyphOrNull(), waiting == PlacementEditorController.SwipeRow.LEFT) {
                controller.tapSwipeRow(PlacementEditorController.SwipeRow.LEFT)
            }
            MouseMenuRow("Swipe right", controller.draftSwipeRight.glyphOrNull(), waiting == PlacementEditorController.SwipeRow.RIGHT) {
                controller.tapSwipeRow(PlacementEditorController.SwipeRow.RIGHT)
            }
            Row(
                modifier = Modifier.padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .background(EditorButtonFill, RoundedCornerShape(10.dp))
                        .border(1.dp, DrawerDivider, RoundedCornerShape(10.dp))
                        .tapGesture { controller.cancelSwipeMenu() },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(text = "Cancel", style = EditorBody, color = VioletRich)
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .background(Spectral, RoundedCornerShape(10.dp))
                        .tapGesture { controller.finishSwipeMenu() },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(text = "Done", style = EditorTitle, color = Color.White)
                }
            }
        }
    }
}

// ---- media volume setup menu ----

/**
 * Media volume setup menu: tap a row, then press the input for it. Done places the circle (or, from
 * "Edit buttons", updates it); a row left empty is not used, so one row is enough.
 */
@Composable
private fun VolumeMenu(controller: PlacementEditorController) {
    val waiting = controller.volumeWaitingRow
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            modifier = Modifier
                .width(320.dp)
                .frostedPill()
                .border(1.dp, Spectral.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
                .padding(horizontal = 18.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SpeakerIcon(color = InkSoft, modifier = Modifier.size(20.dp))
                Text(text = "Media volume", style = EditorTitle, color = Ink)
            }
            Text(text = "Set one or both. Hold to keep changing it.", style = EditorCaption, color = Ink)
            MouseMenuRow("Volume up", controller.draftVolumeUp.glyphOrNull(), waiting == PlacementEditorController.VolumeRow.UP) {
                controller.tapVolumeRow(PlacementEditorController.VolumeRow.UP)
            }
            MouseMenuRow("Volume down", controller.draftVolumeDown.glyphOrNull(), waiting == PlacementEditorController.VolumeRow.DOWN) {
                controller.tapVolumeRow(PlacementEditorController.VolumeRow.DOWN)
            }
            Row(
                modifier = Modifier.padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .background(EditorButtonFill, RoundedCornerShape(10.dp))
                        .border(1.dp, DrawerDivider, RoundedCornerShape(10.dp))
                        .tapGesture { controller.cancelVolumeMenu() },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(text = "Cancel", style = EditorBody, color = VioletRich)
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .background(Spectral, RoundedCornerShape(10.dp))
                        .tapGesture { controller.finishVolumeMenu() },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(text = "Done", style = EditorTitle, color = Color.White)
                }
            }
        }
    }
}

@Composable
private fun MouseMenuRow(
    name: String,
    valueText: String?,
    waiting: Boolean,
    waitingText: String = "Press a button…",
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .border(
                if (waiting) 2.dp else 1.dp,
                if (waiting) Spectral else DrawerDivider,
                RoundedCornerShape(10.dp),
            )
            .tapGesture(onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(text = name, style = EditorBody, color = Ink)
        when {
            waiting -> Text(text = waitingText, style = EditorCaption, color = Spectral)
            valueText != null -> Text(
                text = valueText,
                style = EditorCaption,
                color = VioletRich,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .background(Spectral.copy(alpha = 0.1f), RoundedCornerShape(6.dp))
                    .padding(horizontal = 7.dp, vertical = 3.dp),
            )
            else -> Text(text = "Tap to set", style = EditorCaption, color = InkFaint)
        }
    }
}

// ---- special pick list ----

/** The "+ Special" pick list: pick a special button, then press the button to assign to it. */
@Composable
private fun SpecialPicker(onPick: (TargetAction) -> Unit, onCancel: () -> Unit) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            modifier = Modifier
                .width(300.dp)
                .frostedPill()
                .border(1.dp, Spectral.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
                .padding(horizontal = 18.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(text = "Special buttons", style = EditorTitle, color = Ink)
            SpecialPickRow(text = "Scroll screen up", up = true, onClick = { onPick(TargetAction.SCROLL_UP) })
            SpecialPickRow(text = "Scroll screen down", up = false, onClick = { onPick(TargetAction.SCROLL_DOWN) })
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .border(1.dp, DrawerDivider, RoundedCornerShape(10.dp))
                    .tapGesture { onPick(TargetAction.MOUSE) }
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                MousePointerIcon(fill = InkSoft, modifier = Modifier.size(22.dp))
                Text(text = "Mouse", style = EditorBody, color = Ink)
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .border(1.dp, DrawerDivider, RoundedCornerShape(10.dp))
                    .tapGesture { onPick(TargetAction.TURBO_TAP) }
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                BoltIcon(color = InkSoft, modifier = Modifier.size(22.dp))
                Text(text = "Turbo tap", style = EditorBody, color = Ink)
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .border(1.dp, DrawerDivider, RoundedCornerShape(10.dp))
                    .tapGesture { onPick(TargetAction.SYSTEM) }
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                HomeIcon(color = InkSoft, modifier = Modifier.size(22.dp))
                Text(text = "Home, Recents, Back", style = EditorBody, color = Ink)
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .border(1.dp, DrawerDivider, RoundedCornerShape(10.dp))
                    .tapGesture { onPick(TargetAction.SWIPE) }
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                SwipeIcon(color = InkSoft, modifier = Modifier.size(22.dp))
                Text(text = "Swipe left and right", style = EditorBody, color = Ink)
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .border(1.dp, DrawerDivider, RoundedCornerShape(10.dp))
                    .tapGesture { onPick(TargetAction.VOLUME) }
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                SpeakerIcon(color = InkSoft, modifier = Modifier.size(22.dp))
                Text(text = "Media volume", style = EditorBody, color = Ink)
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .border(1.dp, DrawerDivider, RoundedCornerShape(10.dp))
                    .tapGesture { onPick(TargetAction.SCREENSHOT) }
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                CameraIcon(color = InkSoft, modifier = Modifier.size(22.dp))
                Text(text = "Screenshot", style = EditorBody, color = Ink)
            }
            Text(text = "Pick one, then press the button for it.", style = EditorCaption, color = InkFaint)
            Box(
                modifier = Modifier
                    .padding(top = 4.dp)
                    .fillMaxWidth()
                    .height(48.dp)
                    .background(EditorButtonFill, RoundedCornerShape(10.dp))
                    .border(1.dp, DrawerDivider, RoundedCornerShape(10.dp))
                    .tapGesture(onCancel),
                contentAlignment = Alignment.Center,
            ) {
                Text(text = "Cancel", style = EditorBody, color = VioletRich)
            }
        }
    }
}

@Composable
private fun SpecialPickRow(text: String, up: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp)
            .border(1.dp, DrawerDivider, RoundedCornerShape(10.dp))
            .tapGesture(onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        ScrollArrowIcon(up = up, color = InkSoft, modifier = Modifier.size(22.dp))
        Text(text = text, style = EditorBody, color = Ink)
    }
}

// ---- prompt bubble ----

/** "press a controller button or keyboard key" prompt (mockup `.prompt`), with a cancel affordance. */
@Composable
private fun PromptBubble(onCancel: () -> Unit) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            modifier = Modifier
                .frostedPill()
                .border(1.dp, Spectral.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
                .padding(horizontal = 22.dp, vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(text = "Press a controller button or keyboard key", style = EditorTitle, color = Ink)
            Text(text = "Hold several at once for a combo", style = EditorCaption, color = InkFaint)
            Box(
                modifier = Modifier
                    .padding(top = 6.dp)
                    .width(160.dp)
                    .height(48.dp)
                    .background(EditorButtonFill, RoundedCornerShape(10.dp))
                    .border(1.dp, DrawerDivider, RoundedCornerShape(10.dp))
                    .tapGesture(onCancel),
                contentAlignment = Alignment.Center,
            ) {
                Text(text = "Cancel", style = EditorBody, color = VioletRich)
            }
        }
    }
}

// ---- mapping toolbar ----

/**
 * The movable floating **mapping toolbar** (mockup `.bar`, CONTEXT.md "Mapping toolbar"): a small
 * frosted bar with a drag handle, the profile title, an **add** button (starts key capture), and a
 * **Done** button. Draggable anywhere on screen by its dot handle. "Disappears when editing ends"
 * (the whole editor window is torn down on Done).
 */
@Composable
private fun MappingToolbar(controller: PlacementEditorController, onDone: () -> Unit) {
    var toolbarSize by remember { mutableStateOf(IntSize.Zero) }

    Box(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .offsetPx(controller.toolbarXPx.roundToInt(), controller.toolbarYPx.roundToInt())
                .onSizeChanged { s ->
                    toolbarSize = s
                    controller.initToolbarPosition(s.width.toFloat(), s.height.toFloat())
                }
                .frostedPill(cornerDp = 18)
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Drag handle (mockup `.drag`) — repositions the whole toolbar.
            DragHandle { dx, dy ->
                controller.onToolbarDrag(dx, dy, toolbarSize.width.toFloat(), toolbarSize.height.toFloat())
            }

            Column {
                Text(text = controller.profileName, style = EditorTitle, color = Ink)
                Text(text = "Editing map", style = EditorCaption, color = InkFaint)
            }

            // Same height and color as "+ Add", but narrower, with smaller text.
            ToolButton(
                label = "+ Special",
                labelColor = Spectral,
                background = Spectral.copy(alpha = 0.12f),
                borderColor = Spectral.copy(alpha = 0.5f),
                compact = true,
                onClick = { controller.openSpecialPicker() },
            )
            ToolButton(
                label = "+ Add",
                labelColor = Spectral,
                background = Spectral.copy(alpha = 0.12f),
                borderColor = Spectral.copy(alpha = 0.5f),
                minWidth = TOOLBAR_MAIN_BUTTON_MIN_WIDTH_DP.dp,
                onClick = { controller.startAddCapture() },
            )
            ToolButton(
                label = "Done",
                labelColor = Color.White,
                background = Spectral,
                borderColor = Color.Transparent,
                gradientDone = true,
                minWidth = TOOLBAR_MAIN_BUTTON_MIN_WIDTH_DP.dp,
                onClick = onDone,
            )
        }
    }
}

@Composable
private fun ToolButton(
    label: String,
    labelColor: Color,
    background: Color,
    borderColor: Color,
    gradientDone: Boolean = false,
    compact: Boolean = false,
    minWidth: androidx.compose.ui.unit.Dp = 0.dp,
    onClick: () -> Unit,
) {
    val base = Modifier
        .height(48.dp)
        .widthIn(min = minWidth)
        .then(
            if (gradientDone) {
                Modifier.background(
                    Brush.linearGradient(listOf(VioletRich, Spectral)),
                    RoundedCornerShape(10.dp),
                )
            } else {
                Modifier.background(background, RoundedCornerShape(10.dp))
            },
        )
        .border(1.dp, borderColor, RoundedCornerShape(10.dp))
        .tapGesture(onClick)
        .padding(horizontal = if (compact) 10.dp else 16.dp)
    Box(modifier = base, contentAlignment = Alignment.Center) {
        Text(text = label, style = if (compact) EditorToolCompact else EditorTitle, color = labelColor)
    }
}

// ---- helpers ----

/** Frosted silver pill/card matching FrostedSurface's recipe, used by the toolbar/panels/prompt. */
private fun Modifier.frostedPill(cornerDp: Int = 12): Modifier = this
    .background(
        brush = Brush.linearGradient(listOf(SilverHi.copy(alpha = 0.96f), Silver.copy(alpha = 0.97f))),
        shape = RoundedCornerShape(cornerDp.dp),
    )
    .border(1.dp, Seam, RoundedCornerShape(cornerDp.dp))

/** Absolute px offset (top-left origin), the placement primitive for circles/toolbar/zones. */
private fun Modifier.offsetPx(xPx: Int, yPx: Int): Modifier =
    this.offset { IntOffset(xPx, yPx) }

private fun Modifier.offsetPx(xPx: Float, yPx: Float): Modifier =
    this.offset { IntOffset(xPx.roundToInt(), yPx.roundToInt()) }

/** Minimal tap gesture matching this codebase's inline `awaitEachGesture` style (no ripple). */
private fun Modifier.tapGesture(onClick: () -> Unit): Modifier = this.pointerInput(onClick) {
    tapDetector(onClick)
}

private suspend fun PointerInputScope.tapDetector(onClick: () -> Unit) {
    awaitEachGesture {
        awaitFirstDown()
        val up = waitForUpOrCancellation()
        if (up != null) onClick()
    }
}

/**
 * The short glyph shown inside a circle in edit mode: the user's [label] if set, else a compact
 * name for the bound [keycodes] (combos joined with "+"). Glyphs render only here in the editor —
 * never during play — satisfying the spec's "glyphs only in edit mode".
 */
private fun circleGlyph(label: String, keycodes: Set<Int>): String {
    if (label.isNotBlank()) return label
    if (keycodes.isEmpty()) return "?"
    return keycodes.joinToString("+") { keycodeGlyph(it) }
}

private fun keycodeGlyph(keyCode: Int): String = when (keyCode) {
    KeyEvent.KEYCODE_BUTTON_A -> "A"
    KeyEvent.KEYCODE_BUTTON_B -> "B"
    KeyEvent.KEYCODE_BUTTON_X -> "X"
    KeyEvent.KEYCODE_BUTTON_Y -> "Y"
    KeyEvent.KEYCODE_BUTTON_L1 -> "L1"
    KeyEvent.KEYCODE_BUTTON_R1 -> "R1"
    KeyEvent.KEYCODE_BUTTON_L2 -> "L2"
    KeyEvent.KEYCODE_BUTTON_R2 -> "R2"
    KeyEvent.KEYCODE_BUTTON_THUMBL -> "LS"
    KeyEvent.KEYCODE_BUTTON_THUMBR -> "RS"
    KeyEvent.KEYCODE_BUTTON_START -> "ST"
    KeyEvent.KEYCODE_BUTTON_SELECT -> "SE"
    KeyEvent.KEYCODE_BUTTON_MODE -> "M"
    KeyEvent.KEYCODE_DPAD_UP -> "↑"
    KeyEvent.KEYCODE_DPAD_DOWN -> "↓"
    KeyEvent.KEYCODE_DPAD_LEFT -> "←"
    KeyEvent.KEYCODE_DPAD_RIGHT -> "→"
    KeyEvent.KEYCODE_DPAD_CENTER -> "●"
    else -> StickKeys.glyph(keyCode)
        ?: when {
            BindableKeys.isKeyboardKey(keyCode) -> "⌨" + keyboardKeyName(keyCode)
            BindableKeys.isBindable(keyCode) -> keyCode.toString()
            else -> "Unknown " + UnknownButtonNumbers.numberFor(keyCode)
        }
}

/**
 * Short name for a keyboard key, shown after a "⌨" mark so a keyboard letter (for example "⌨A")
 * is never confused with the controller button of the same letter ("A").
 */
private fun keyboardKeyName(keyCode: Int): String = when (keyCode) {
    in KeyEvent.KEYCODE_A..KeyEvent.KEYCODE_Z -> ('A' + (keyCode - KeyEvent.KEYCODE_A)).toString()
    in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> ('0' + (keyCode - KeyEvent.KEYCODE_0)).toString()
    in KeyEvent.KEYCODE_NUMPAD_0..KeyEvent.KEYCODE_NUMPAD_9 -> "Num" + (keyCode - KeyEvent.KEYCODE_NUMPAD_0)
    in KeyEvent.KEYCODE_F1..KeyEvent.KEYCODE_F12 -> "F" + (keyCode - KeyEvent.KEYCODE_F1 + 1)
    KeyEvent.KEYCODE_SPACE -> "Space"
    KeyEvent.KEYCODE_ENTER -> "Enter"
    KeyEvent.KEYCODE_NUMPAD_ENTER -> "NumEnter"
    KeyEvent.KEYCODE_TAB -> "Tab"
    KeyEvent.KEYCODE_ESCAPE -> "Esc"
    KeyEvent.KEYCODE_MINUS -> "-"
    KeyEvent.KEYCODE_EQUALS -> "="
    KeyEvent.KEYCODE_LEFT_BRACKET -> "["
    KeyEvent.KEYCODE_RIGHT_BRACKET -> "]"
    KeyEvent.KEYCODE_BACKSLASH -> "\\"
    KeyEvent.KEYCODE_SEMICOLON -> ";"
    KeyEvent.KEYCODE_APOSTROPHE -> "'"
    KeyEvent.KEYCODE_COMMA -> ","
    KeyEvent.KEYCODE_PERIOD -> "."
    KeyEvent.KEYCODE_SLASH -> "/"
    KeyEvent.KEYCODE_GRAVE -> "`"
    KeyEvent.KEYCODE_NUMPAD_ADD -> "Num+"
    KeyEvent.KEYCODE_NUMPAD_SUBTRACT -> "Num-"
    KeyEvent.KEYCODE_NUMPAD_MULTIPLY -> "Num*"
    KeyEvent.KEYCODE_NUMPAD_DIVIDE -> "Num/"
    KeyEvent.KEYCODE_NUMPAD_DOT -> "Num."
    KeyEvent.KEYCODE_INSERT -> "Ins"
    KeyEvent.KEYCODE_FORWARD_DEL -> "Del"
    KeyEvent.KEYCODE_MOVE_HOME -> "Home"
    KeyEvent.KEYCODE_MOVE_END -> "End"
    KeyEvent.KEYCODE_PAGE_UP -> "PgUp"
    KeyEvent.KEYCODE_PAGE_DOWN -> "PgDn"
    KeyEvent.KEYCODE_DEL -> "Bksp"
    KeyEvent.KEYCODE_NUMPAD_EQUALS -> "Num="
    KeyEvent.KEYCODE_NUMPAD_COMMA -> "Num,"
    KeyEvent.KEYCODE_NUMPAD_LEFT_PAREN -> "Num("
    KeyEvent.KEYCODE_NUMPAD_RIGHT_PAREN -> "Num)"
    KeyEvent.KEYCODE_SHIFT_LEFT, KeyEvent.KEYCODE_SHIFT_RIGHT -> "Shift"
    KeyEvent.KEYCODE_CTRL_LEFT, KeyEvent.KEYCODE_CTRL_RIGHT -> "Ctrl"
    KeyEvent.KEYCODE_ALT_LEFT, KeyEvent.KEYCODE_ALT_RIGHT -> "Alt"
    KeyEvent.KEYCODE_META_LEFT, KeyEvent.KEYCODE_META_RIGHT -> "Win"
    KeyEvent.KEYCODE_FUNCTION -> "Fn"
    KeyEvent.KEYCODE_CAPS_LOCK -> "Caps"
    KeyEvent.KEYCODE_NUM_LOCK -> "NumLk"
    KeyEvent.KEYCODE_SCROLL_LOCK -> "ScrLk"
    KeyEvent.KEYCODE_SYSRQ -> "PrtSc"
    KeyEvent.KEYCODE_BREAK -> "Pause"
    KeyEvent.KEYCODE_MENU -> "Menu"
    KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> "Play"
    KeyEvent.KEYCODE_MEDIA_PLAY -> "Play"
    KeyEvent.KEYCODE_MEDIA_PAUSE -> "Pause"
    KeyEvent.KEYCODE_MEDIA_STOP -> "Stop"
    KeyEvent.KEYCODE_MEDIA_NEXT -> "Next"
    KeyEvent.KEYCODE_MEDIA_PREVIOUS -> "Prev"
    KeyEvent.KEYCODE_MEDIA_REWIND -> "Rew"
    KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> "FF"
    KeyEvent.KEYCODE_VOLUME_UP -> "Vol+"
    KeyEvent.KEYCODE_VOLUME_DOWN -> "Vol-"
    KeyEvent.KEYCODE_VOLUME_MUTE, KeyEvent.KEYCODE_MUTE -> "Mute"
    else -> keyCode.toString()
}
