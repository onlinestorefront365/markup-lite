package com.markuplite.app

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.isTertiaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import android.graphics.RectF
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

private enum class Mode { None, Create, TextTap, Move, Resize, Erase, Pan }

private val SelectionBlue = Color(0xFF1565C0)

@Composable
fun MarkupCanvas(vm: MarkupViewModel, modifier: Modifier = Modifier) {
    val base = vm.base
    var scale by remember { mutableFloatStateOf(1f) }
    var fitScale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var viewSize by remember { mutableStateOf(IntSize.Zero) }
    var hover by remember { mutableStateOf<Offset?>(null) }

    // Fit the image to the view whenever a new image arrives or the view is first measured/resized.
    LaunchedEffect(vm.imageGeneration, viewSize) {
        val b = vm.base ?: return@LaunchedEffect
        if (viewSize.width == 0 || viewSize.height == 0) return@LaunchedEffect
        val s = min(viewSize.width.toFloat() / b.width, viewSize.height.toFloat() / b.height) * 0.96f
        fitScale = s
        scale = s
        offset = Offset((viewSize.width - b.width * s) / 2f, (viewSize.height - b.height * s) / 2f)
    }

    val bitmapPaint = remember { Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG) }

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged { viewSize = it }
            .pointerInput(Unit) {
                val cornerSlop = 26.dp.toPx()
                val hitSlop = 10.dp.toPx()
                val moveThreshold = 6.dp.toPx()

                fun toImg(p: Offset) = (p - offset) / scale

                fun hitTest(imgPos: Offset): Annotation? {
                    val w = vm.base?.width ?: return null
                    val slop = hitSlop / scale
                    for (a in vm.annotations.asReversed()) {
                        val r = RectF(Renderer.bounds(a, w))
                        r.inset(-slop, -slop)
                        if (r.contains(imgPos.x, imgPos.y)) return a
                    }
                    return null
                }

                fun cornerIndex(r: RectF, screen: Offset): Int {
                    val pts = listOf(
                        Offset(r.left, r.top), Offset(r.right, r.top),
                        Offset(r.right, r.bottom), Offset(r.left, r.bottom),
                    )
                    var best = -1
                    var bestD = cornerSlop
                    pts.forEachIndexed { i, p ->
                        val sp = p * scale + offset
                        val d = hypot(sp.x - screen.x, sp.y - screen.y)
                        if (d <= bestD) { bestD = d; best = i }
                    }
                    return best
                }

                fun moved(a: Annotation, dx: Float, dy: Float): Annotation = when (a) {
                    is HighlightBox -> a.copy(rect = RectF(a.rect).apply { offset(dx, dy) })
                    is TextBox -> a.copy(x = a.x + dx, y = a.y + dy)
                }

                fun replace(updated: Annotation) =
                    vm.set(vm.annotations.map { if (it.id == updated.id) updated else it })

                awaitPointerEventScope {
                    var mode = Mode.None
                    var drawing = false
                    var committed = false
                    var startScreen = Offset.Zero
                    var startImg = Offset.Zero
                    var created: HighlightBox? = null
                    var origin: Annotation? = null
                    var corner = -1
                    var wasSelected = false
                    var movedFar = false
                    var lastPan = Offset.Zero
                    var stylusLastSeen = -100_000L
                    var stylusExited = true

                    fun cancelDraw() {
                        if (drawing && mode == Mode.Create && created != null) {
                            // A second finger arrived mid-create: drop the half-drawn box.
                            vm.set(vm.annotations.filterNot { it.id == created!!.id })
                        }
                        drawing = false; mode = Mode.None; created = null; origin = null
                    }

                    fun start(pos: Offset, erase: Boolean, isStylus: Boolean) {
                        drawing = true; committed = false; movedFar = false
                        startScreen = pos; startImg = toImg(pos); created = null; origin = null
                        val img = startImg
                        if (erase) {
                            mode = Mode.Erase
                            hitTest(img)?.let { h ->
                                vm.commit(); committed = true
                                vm.set(vm.annotations.filterNot { it.id == h.id })
                                if (vm.selectedId == h.id) vm.select(null)
                            }
                            return
                        }
                        when (vm.tool) {
                            Tool.Select -> {
                                val sel = vm.selected
                                if (sel is HighlightBox) {
                                    val c = cornerIndex(sel.rect, pos)
                                    if (c >= 0) {
                                        mode = Mode.Resize; corner = c; origin = sel
                                        return
                                    }
                                }
                                val h = hitTest(img)
                                if (h != null) {
                                    wasSelected = vm.selectedId == h.id
                                    vm.select(h.id)
                                    mode = Mode.Move; origin = h
                                } else {
                                    vm.select(null)
                                    // finger on empty space pans; pen on empty space just deselects
                                    mode = if (isStylus) Mode.None else Mode.Pan
                                    lastPan = pos
                                }
                            }
                            Tool.Highlight -> { mode = Mode.Create; vm.select(null) }
                            Tool.Text -> mode = Mode.TextTap
                        }
                    }

                    fun drag(pos: Offset) {
                        if (!movedFar && hypot(pos.x - startScreen.x, pos.y - startScreen.y) > moveThreshold) movedFar = true
                        val img = toImg(pos)
                        when (mode) {
                            Mode.Create -> {
                                if (!movedFar) return
                                val r = RectF(
                                    min(startImg.x, img.x), min(startImg.y, img.y),
                                    max(startImg.x, img.x), max(startImg.y, img.y),
                                )
                                val c = created
                                if (c == null) {
                                    val box = HighlightBox(vm.newId(), r, vm.color)
                                    created = box
                                    vm.add(box)
                                } else {
                                    val upd = c.copy(rect = r)
                                    created = upd
                                    replace(upd)
                                }
                            }
                            Mode.Move -> {
                                if (!movedFar) return
                                val o = origin ?: return
                                if (!committed) { vm.commit(); committed = true }
                                replace(moved(o, img.x - startImg.x, img.y - startImg.y))
                            }
                            Mode.Resize -> {
                                val o = origin as? HighlightBox ?: return
                                if (!committed) { vm.commit(); committed = true }
                                val r = o.rect
                                val fixed = when (corner) {
                                    0 -> Offset(r.right, r.bottom)
                                    1 -> Offset(r.left, r.bottom)
                                    2 -> Offset(r.left, r.top)
                                    else -> Offset(r.right, r.top)
                                }
                                replace(
                                    o.copy(
                                        rect = RectF(
                                            min(fixed.x, img.x), min(fixed.y, img.y),
                                            max(fixed.x, img.x), max(fixed.y, img.y),
                                        )
                                    )
                                )
                            }
                            Mode.Erase -> {
                                val h = hitTest(img) ?: return
                                if (!committed) { vm.commit(); committed = true }
                                vm.set(vm.annotations.filterNot { it.id == h.id })
                                if (vm.selectedId == h.id) vm.select(null)
                            }
                            Mode.Pan -> {
                                offset += pos - lastPan
                                lastPan = pos
                            }
                            else -> Unit
                        }
                    }

                    fun finish() {
                        val m = mode
                        val img = startImg
                        if (m == Mode.TextTap && !movedFar) {
                            val hit = hitTest(img)
                            if (hit is TextBox) {
                                vm.select(hit.id)
                                vm.beginEditText(hit.id, isNew = false)
                            } else {
                                val w = vm.base?.width ?: 1000
                                val size = w * 0.035f
                                val tb = TextBox(vm.newId(), img.x, img.y, "", vm.color, size)
                                vm.add(tb)
                                vm.beginEditText(tb.id, isNew = true)
                            }
                        } else if (m == Mode.Move && !movedFar && wasSelected && origin is TextBox) {
                            vm.beginEditText(origin!!.id, isNew = false)
                        }
                        drawing = false; mode = Mode.None; created = null; origin = null
                    }

                    while (true) {
                        val event = awaitPointerEvent()
                        val changes = event.changes

                        val stylus: PointerInputChange? =
                            changes.firstOrNull { it.type == PointerType.Stylus || it.type == PointerType.Eraser }
                        if (stylus != null) {
                            stylusLastSeen = stylus.uptimeMillis
                            stylusExited = event.type == PointerEventType.Exit
                            if (!vm.stylusSeen) {
                                vm.stylusSeen = true
                                vm.penOnly = true
                                vm.message = "S Pen detected: pen draws, fingers pan & zoom"
                            }
                            hover = if (stylusExited) null else stylus.position
                        }
                        val stylusNear = !stylusExited &&
                            (changes.first().uptimeMillis - stylusLastSeen) < 1500

                        val stylusDown = stylus?.pressed == true
                        val touches = changes.filter {
                            (it.type == PointerType.Touch || it.type == PointerType.Mouse) && it.pressed
                        }

                        when {
                            stylusDown -> {
                                if (mode == Mode.Pan) cancelDraw()
                                // The framework reports the S Pen barrel button as a secondary/tertiary button.
                                val buttonDown = event.buttons.isSecondaryPressed || event.buttons.isTertiaryPressed
                                val erase = buttonDown || stylus!!.type == PointerType.Eraser
                                if (!drawing) start(stylus!!.position, erase, true)
                                else drag(stylus!!.position)
                                changes.forEach { it.consume() }
                            }
                            touches.size >= 2 || (touches.size == 1 && (vm.penOnly || stylusNear)) -> {
                                if (drawing) cancelDraw()
                                if (touches.size >= 2) {
                                    val zoom = event.calculateZoom()
                                    val pan = event.calculatePan()
                                    val c = event.calculateCentroid(useCurrent = true)
                                    val newScale = (scale * zoom).coerceIn(fitScale * 0.4f, fitScale * 25f)
                                    val prevC = c - pan
                                    val ip = (prevC - offset) / scale
                                    scale = newScale
                                    offset = c - ip * newScale
                                } else {
                                    offset += event.calculatePan()
                                }
                                changes.forEach { it.consume() }
                            }
                            touches.size == 1 -> {
                                val t = touches[0]
                                if (!drawing) start(t.position, false, false) else drag(t.position)
                                changes.forEach { it.consume() }
                            }
                            else -> {
                                if (drawing) finish()
                            }
                        }
                        if (stylus == null && changes.none { it.pressed } && !drawing) hover = null
                    }
                }
            },
    ) {
        val bmp = base ?: return@Canvas
        drawIntoCanvas { c ->
            val nc = c.nativeCanvas
            nc.save()
            nc.translate(offset.x, offset.y)
            nc.scale(scale, scale)
            nc.drawBitmap(bmp, 0f, 0f, bitmapPaint)
            Renderer.drawAnnotations(nc, vm.annotations, bmp.width)
            nc.restore()
        }
        // page outline
        drawRect(
            Color(0x33000000),
            topLeft = offset,
            size = Size(bmp.width * scale, bmp.height * scale),
            style = Stroke(1.dp.toPx()),
        )
        // selection overlay (screen space)
        vm.selected?.let { sel ->
            val r = Renderer.bounds(sel, bmp.width)
            val tl = Offset(r.left, r.top) * scale + offset
            val sz = Size(r.width() * scale, r.height() * scale)
            drawRect(
                SelectionBlue, tl, sz,
                style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 10f))),
            )
            if (sel is HighlightBox) {
                listOf(
                    tl, Offset(tl.x + sz.width, tl.y),
                    Offset(tl.x + sz.width, tl.y + sz.height), Offset(tl.x, tl.y + sz.height),
                ).forEach {
                    drawCircle(Color.White, 8.dp.toPx(), it)
                    drawCircle(SelectionBlue, 8.dp.toPx(), it, style = Stroke(2.dp.toPx()))
                }
            }
        }
        // S Pen hover indicator
        hover?.let {
            drawCircle(Color(vm.color), 7.dp.toPx(), it, style = Stroke(2.dp.toPx()))
            drawCircle(Color.Black, 7.dp.toPx() + 1.dp.toPx(), it, alpha = 0.35f, style = Stroke(1.dp.toPx()))
        }
    }
}
