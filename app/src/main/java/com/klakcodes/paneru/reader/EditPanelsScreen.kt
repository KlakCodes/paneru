package com.klakcodes.paneru.reader

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.klakcodes.paneru.R
import com.klakcodes.paneru.panels.EditTool
import com.klakcodes.paneru.panels.Handle
import com.klakcodes.paneru.panels.PagePoint
import com.klakcodes.paneru.panels.PanelEditSession
import com.klakcodes.paneru.panels.PanelEdits
import com.klakcodes.paneru.panels.PanelRect
import com.klakcodes.paneru.ui.theme.PaneruColours
import kotlin.math.roundToInt

private val EditBarColour = PaneruColours.ReaderBar
private val SelectedColour = Color(0xFFFFC94D)
private val PlacedColour = Color(0xFF5BD68A)

/**
 * "Edit panels" for one page: the whole page fitted to the screen, every panel outlined and numbered,
 * and a toolbar of editing tools. All editing state lives in [editor] (held by the ViewModel); this
 * screen only turns gestures into [ReaderViewModel.edit] calls.
 */
@Composable
fun EditPanelsScreen(page: Bitmap, editor: PanelEditSession, viewModel: ReaderViewModel) {
    var confirmDiscard by remember { mutableStateOf(false) }
    val cancel = { if (editor.isDirty) confirmDiscard = true else viewModel.cancelEditing() }
    BackHandler(onBack = cancel)

    Column(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            // Full screen, but the page and toolbar stay clear of the system bars (even swiped in briefly)
            // and of the cutout.
            .windowInsetsPadding(WindowInsets.controlsOverPage),
    ) {
        EditCanvas(page, editor, viewModel, Modifier.weight(1f).fillMaxWidth())
        EditToolbar(editor, viewModel, onCancel = cancel)
    }

    if (confirmDiscard) {
        AlertDialog(
            onDismissRequest = { confirmDiscard = false },
            title = { Text("Discard your changes?") },
            text = { Text("The panels on this page will go back to how they were before you started editing.") },
            confirmButton = {
                TextButton(onClick = { confirmDiscard = false; viewModel.cancelEditing() }) { Text("Discard") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDiscard = false }) { Text("Keep editing") }
            },
        )
    }
}

/** A drag in progress: what it does and where the finger is now (in page fractions). */
private data class DragState(val op: DragOp, val current: PagePoint)

private sealed interface DragOp {
    val start: PagePoint

    data class Move(val index: Int, val base: PanelRect, override val start: PagePoint) : DragOp
    data class Resize(val index: Int, val handle: Handle, val base: PanelRect, override val start: PagePoint) : DragOp
    data class Draw(override val start: PagePoint) : DragOp
}

/** Where a drag that starts at [p] goes: a handle of the selected panel, inside a panel, or drawing a new one. */
private fun dragFor(editor: PanelEditSession, p: PagePoint, reachX: Float, reachY: Float): DragOp? = when (editor.tool) {
    EditTool.Add -> DragOp.Draw(p)
    EditTool.Select -> {
        val sel = editor.selected?.let { it to editor.panels[it] }
        val handle = sel?.let { (_, r) -> PanelEdits.handleAt(r, p, reachX, reachY) }
        when {
            sel != null && handle != null -> DragOp.Resize(sel.first, handle, sel.second, p)
            sel != null && PanelEdits.contains(sel.second, p) -> DragOp.Move(sel.first, sel.second, p)
            else -> PanelEdits.panelAt(editor.panels, p)?.let { DragOp.Move(it, editor.panels[it], p) }
        }
    }
    else -> null
}

/** The rectangle a drag would give if the finger lifted now. Null for a drawn panel that's still too small. */
private fun DragState.result(): PanelRect? {
    val dx = current.x - op.start.x
    val dy = current.y - op.start.y
    return when (val o = op) {
        is DragOp.Move -> PanelEdits.move(o.base, dx, dy)
        is DragOp.Resize -> PanelEdits.resize(o.base, o.handle, dx, dy)
        is DragOp.Draw -> PanelEdits.rectBetween(o.start, current)
    }
}

/** How the whole page is fitted into a view of [viewW] × [viewH] pixels, with [margin] around it. */
private class PageFit(pageW: Int, pageH: Int, viewW: Float, viewH: Float, margin: Float) {
    val scale = minOf((viewW - 2 * margin) / pageW, (viewH - 2 * margin) / pageH).coerceAtLeast(0.0001f)
    val width = pageW * scale
    val height = pageH * scale
    val left = (viewW - width) / 2
    val top = (viewH - height) / 2

    fun toPage(o: Offset) = PagePoint((o.x - left) / width, (o.y - top) / height)
    fun toScreen(p: PagePoint) = Offset(left + p.x * width, top + p.y * height)
    fun toScreen(r: PanelRect) = Rect(left + r.left * width, top + r.top * height, left + r.right * width, top + r.bottom * height)
}

@Composable
private fun EditCanvas(page: Bitmap, editor: PanelEditSession, viewModel: ReaderViewModel, modifier: Modifier) {
    val image = remember(page) { page.asImageBitmap() }
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val margin = with(density) { 12.dp.toPx() }
    // Handles are drawn small but answer to touches 48dp across.
    val handleReach = with(density) { 24.dp.toPx() }
    val latest by rememberUpdatedState(editor)
    var dragState by remember { mutableStateOf<DragState?>(null) }

    Canvas(
        modifier
            .pointerInput(image) {
                detectTapGestures(
                    onTap = { o ->
                        val p = PageFit(image.width, image.height, size.width.toFloat(), size.height.toFloat(), margin).toPage(o)
                        viewModel.edit { it.tap(p) }
                    },
                    onLongPress = { o ->
                        val p = PageFit(image.width, image.height, size.width.toFloat(), size.height.toFloat(), margin).toPage(o)
                        viewModel.edit { it.longPress(p) }
                    },
                )
            }
            .pointerInput(image) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val fit = PageFit(image.width, image.height, size.width.toFloat(), size.height.toFloat(), margin)
                    val op = dragFor(latest, fit.toPage(down.position), handleReach / fit.width, handleReach / fit.height)
                        ?: return@awaitEachGesture
                    val moved = awaitTouchSlopOrCancellation(down.id) { change, _ -> change.consume() }
                        ?: return@awaitEachGesture
                    when (op) {
                        is DragOp.Move -> viewModel.edit { it.select(op.index) }
                        is DragOp.Resize -> viewModel.edit { it.select(op.index) }
                        is DragOp.Draw -> Unit
                    }
                    dragState = DragState(op, fit.toPage(moved.position))
                    val finished = drag(moved.id) { change ->
                        dragState = dragState?.copy(current = fit.toPage(change.position))
                        change.consume()
                    }
                    val done = dragState
                    dragState = null
                    if (!finished || done == null) return@awaitEachGesture
                    val rect = done.result() ?: return@awaitEachGesture
                    when (val o = done.op) {
                        is DragOp.Move -> viewModel.edit { it.replace(o.index, rect) }
                        is DragOp.Resize -> viewModel.edit { it.replace(o.index, rect) }
                        is DragOp.Draw -> viewModel.edit { it.add(rect) }
                    }
                }
            },
    ) {
        val fit = PageFit(image.width, image.height, size.width, size.height, margin)
        drawImage(
            image = image,
            srcOffset = IntOffset.Zero,
            srcSize = IntSize(image.width, image.height),
            dstOffset = IntOffset(fit.left.roundToInt(), fit.top.roundToInt()),
            dstSize = IntSize(fit.width.roundToInt(), fit.height.roundToInt()),
            filterQuality = FilterQuality.High,
        )

        val active = dragState
        val dragIndex = when (val o = active?.op) {
            is DragOp.Move -> o.index
            is DragOp.Resize -> o.index
            else -> -1
        }
        val ordering = editor.tool == EditTool.Order

        editor.panels.forEachIndexed { i, p ->
            val shown = if (i == dragIndex) active?.result() ?: p else p
            val r = fit.toScreen(shown)
            val selected = i in editor.selection
            val colour = when {
                ordering && i < editor.ordered -> PlacedColour
                selected -> SelectedColour
                else -> OutlineColour
            }
            if (selected) drawRect(SelectedColour.copy(alpha = 0.18f), r.topLeft, r.size)
            drawPanelOutline(r, i + 1, textMeasurer, colour)
        }

        // Handles on the one selected panel.
        val sel = editor.selected
        if (editor.tool == EditTool.Select && sel != null) {
            val shown = if (sel == dragIndex) active?.result() ?: editor.panels[sel] else editor.panels[sel]
            for (h in Handle.entries) {
                val c = fit.toScreen(PanelEdits.handlePoint(shown, h))
                drawCircle(Color.White, radius = 8.dp.toPx(), center = c)
                drawCircle(SelectedColour, radius = 8.dp.toPx(), center = c, style = Stroke(width = 3.dp.toPx()))
            }
        }

        // The panel being drawn: dashed, and grey while it's still too small to keep.
        if (active != null && active.op is DragOp.Draw) {
            val start = active.op.start
            val r = fit.toScreen(PanelEdits.clamp(PanelRect(start.x, start.y, active.current.x, active.current.y)))
            val dash = PathEffect.dashPathEffect(floatArrayOf(12.dp.toPx(), 8.dp.toPx()))
            val colour = if (active.result() != null) Color.White else Color.Gray
            drawRect(colour, r.topLeft, r.size, style = Stroke(width = 3.dp.toPx(), pathEffect = dash))
        }

        if (editor.panels.isEmpty()) {
            val label = textMeasurer.measure("No panels: shown as a whole page")
            drawText(label, color = Color.White, topLeft = Offset((size.width - label.size.width) / 2, fit.top + 16.dp.toPx()))
        }
    }
}

/** One line telling the reader what a tap or drag does right now. */
private fun hint(editor: PanelEditSession): String = when (editor.tool) {
    EditTool.Add -> "Drag on the page to draw a new panel."
    EditTool.SplitAcross, EditTool.SplitDown -> {
        val way = if (editor.tool == EditTool.SplitAcross) "across" else "down"
        if (editor.selected != null) "Tap where to cut the selected panel $way." else "Tap a panel to choose it, then tap where to cut it $way."
    }
    EditTool.Order -> "Tap the panels in the order they're read. Next: panel ${editor.ordered + 1} of ${editor.panels.size}."
    EditTool.Select -> when (editor.selection.size) {
        0 -> if (editor.panels.isEmpty()) "No panels. Use Add to draw some, or Save to show the page whole." else "Tap a panel to select it. Long-press to select more than one."
        1 -> "Drag the panel or its handles. Long-press another panel to select it too."
        else -> "${editor.selection.size} panels selected."
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EditToolbar(editor: PanelEditSession, viewModel: ReaderViewModel, onCancel: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(EditBarColour)
            .padding(horizontal = 8.dp, vertical = 8.dp),
    ) {
        Text(
            hint(editor),
            color = MaterialTheme.colorScheme.onSurface,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            ToolButton(R.drawable.ic_add, "Add", selected = editor.tool == EditTool.Add) {
                viewModel.edit { it.withTool(EditTool.Add) }
            }
            ToolButton(R.drawable.ic_split_across, "Split across", selected = editor.tool == EditTool.SplitAcross, enabled = editor.panels.isNotEmpty()) {
                viewModel.edit { it.withTool(EditTool.SplitAcross) }
            }
            ToolButton(R.drawable.ic_split_down, "Split down", selected = editor.tool == EditTool.SplitDown, enabled = editor.panels.isNotEmpty()) {
                viewModel.edit { it.withTool(EditTool.SplitDown) }
            }
            ToolButton(R.drawable.ic_merge, "Merge", enabled = editor.canMerge) {
                viewModel.edit { it.mergeSelected() }
            }
            ToolButton(R.drawable.ic_delete, "Delete", enabled = editor.canDelete) {
                viewModel.edit { it.deleteSelected() }
            }
            ToolButton(R.drawable.ic_order, "Order", selected = editor.tool == EditTool.Order, enabled = editor.canOrder) {
                viewModel.edit { it.withTool(EditTool.Order) }
            }
            ToolButton(R.drawable.ic_auto_order, "Auto order", enabled = editor.canOrder) {
                viewModel.edit { it.autoOrder() }
            }
            ToolButton(R.drawable.ic_undo, "Undo", enabled = editor.canUndo) {
                viewModel.edit { it.undo() }
            }
            ToolButton(R.drawable.ic_reset, "Reset", enabled = editor.canReset) {
                viewModel.edit { it.reset() }
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(top = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = onCancel) {
                Icon(painterResource(R.drawable.ic_close), contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
                Spacer(Modifier.size(ButtonDefaults.IconSpacing))
                Text("Cancel")
            }
            Button(onClick = viewModel::saveEdits) {
                Icon(painterResource(R.drawable.ic_check), contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
                Spacer(Modifier.size(ButtonDefaults.IconSpacing))
                Text("Save")
            }
        }
    }
}

/** An icon with a label under it. The label doubles as the accessibility name. */
@Composable
private fun ToolButton(
    @DrawableRes icon: Int,
    label: String,
    selected: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val tint = MaterialTheme.colorScheme.onSurface.let { if (enabled) it else it.copy(alpha = 0.38f) }
    Column(
        Modifier
            .widthIn(min = 64.dp)
            .heightIn(min = 56.dp)
            .clip(MaterialTheme.shapes.small)
            .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
            .semantics { this.selected = selected }
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(painterResource(icon), contentDescription = null, tint = tint)
        Text(label, color = tint, style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center, maxLines = 1)
    }
}
