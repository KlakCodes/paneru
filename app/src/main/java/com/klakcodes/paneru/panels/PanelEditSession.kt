package com.klakcodes.paneru.panels

/** What a tap or drag on the page does while editing panels. */
enum class EditTool { Select, Add, SplitAcross, SplitDown, Order }

/**
 * The state of "Edit panels" on one page: the working panels, the selection, the current tool and the
 * undo history. Immutable: every action returns a new session, which the ViewModel keeps in its state.
 *
 * Pure Kotlin with no Android imports, so it runs in plain JVM unit tests.
 *
 * @property panels the working panels, in reading order.
 * @property detected what the detector found, for Reset. Empty when it found a whole-page splash.
 * @property initial the panels the session started with, to tell whether anything changed.
 * @property ordered with the [EditTool.Order] tool, how many panels have been tapped into place so far.
 */
data class PanelEditSession(
    val panels: List<PanelRect>,
    val direction: ReadingDirection,
    val detected: List<PanelRect>,
    val initial: List<PanelRect> = panels,
    val selection: Set<Int> = emptySet(),
    val tool: EditTool = EditTool.Select,
    val ordered: Int = 0,
    val history: List<List<PanelRect>> = emptyList(),
) {
    val isDirty: Boolean get() = panels != initial
    val canUndo: Boolean get() = history.isNotEmpty()
    val canMerge: Boolean get() = selection.size >= 2
    val canDelete: Boolean get() = selection.isNotEmpty()
    val canOrder: Boolean get() = panels.size >= 2
    val canReset: Boolean get() = panels != detected

    /** The selected panel, if exactly one is selected. */
    val selected: Int? get() = selection.singleOrNull()

    /** Picks a tool. Picking the current tool again goes back to [EditTool.Select]. */
    fun withTool(newTool: EditTool): PanelEditSession {
        val t = if (newTool == tool) EditTool.Select else newTool
        return when (t) {
            EditTool.Order -> if (canOrder) copy(tool = t, ordered = 0, selection = emptySet()) else this
            EditTool.Add -> copy(tool = t, ordered = 0, selection = emptySet())
            else -> copy(tool = t, ordered = 0)
        }
    }

    fun select(index: Int): PanelEditSession = if (index in panels.indices) copy(selection = setOf(index)) else this

    /** A tap on the page at [p]. */
    fun tap(p: PagePoint): PanelEditSession {
        val hit = PanelEdits.panelAt(panels, p)
        return when (tool) {
            EditTool.Select, EditTool.Add -> copy(selection = setOfNotNull(hit))
            EditTool.SplitAcross, EditTool.SplitDown -> {
                val sel = selected
                if (sel != null && hit == sel) splitAt(sel, p) else copy(selection = setOfNotNull(hit))
            }
            EditTool.Order -> if (hit != null) placeNext(hit) else this
        }
    }

    /** A long press adds the panel under [p] to the selection, or takes it out again. */
    fun longPress(p: PagePoint): PanelEditSession {
        if (tool != EditTool.Select) return tap(p)
        val hit = PanelEdits.panelAt(panels, p) ?: return this
        return copy(selection = if (hit in selection) selection - hit else selection + hit)
    }

    /** Adds a drawn panel at the end of the reading order and selects it. Too-small panels are ignored. */
    fun add(rect: PanelRect): PanelEditSession {
        val r = PanelEdits.clamp(rect)
        if (PanelEdits.isTooSmall(r)) return copy(tool = EditTool.Select)
        return change(panels + r, selection = setOf(panels.size), tool = EditTool.Select)
    }

    /** Replaces panel [index] after a move or resize. A result that's too small is ignored. */
    fun replace(index: Int, rect: PanelRect): PanelEditSession {
        val r = PanelEdits.clamp(rect)
        if (index !in panels.indices || r == panels[index] || PanelEdits.isTooSmall(r)) return this
        return change(panels.toMutableList().also { it[index] = r }, selection = setOf(index))
    }

    fun mergeSelected(): PanelEditSession {
        val (merged, at) = PanelEdits.merge(panels, selection) ?: return this
        return change(merged, selection = setOf(at), tool = EditTool.Select)
    }

    fun deleteSelected(): PanelEditSession {
        if (selection.isEmpty()) return this
        return change(PanelEdits.delete(panels, selection), tool = EditTool.Select)
    }

    /** Sorts the panels by the same rules as the detector, for this session's reading direction. */
    fun autoOrder(): PanelEditSession {
        val sorted = ReadingOrder.sort(panels, direction)
        if (sorted == panels) return copy(tool = EditTool.Select, ordered = 0)
        return change(sorted, tool = EditTool.Select)
    }

    /** Goes back to what the detector found. */
    fun reset(): PanelEditSession {
        if (panels == detected) return this
        return change(detected, tool = EditTool.Select)
    }

    fun undo(): PanelEditSession {
        val previous = history.lastOrNull() ?: return this
        // While ordering, every step in the history since the tool was picked is one placed panel.
        val stillOrdering = tool == EditTool.Order && ordered > 0
        return copy(
            panels = previous,
            history = history.dropLast(1),
            selection = emptySet(),
            tool = if (stillOrdering) EditTool.Order else EditTool.Select,
            ordered = if (stillOrdering) ordered - 1 else 0,
        )
    }

    private fun splitAt(index: Int, p: PagePoint): PanelEditSession {
        val axis = if (tool == EditTool.SplitAcross) SplitAxis.Across else SplitAxis.Down
        val at = if (axis == SplitAxis.Across) p.y else p.x
        val split = PanelEdits.split(panels, index, axis, at, direction) ?: return this
        return change(split, tool = EditTool.Select)
    }

    /** With the Order tool: the tapped panel becomes the next one read. */
    private fun placeNext(index: Int): PanelEditSession {
        if (index < ordered) return this // already placed
        val next = change(PanelEdits.moveInOrder(panels, index, ordered), tool = EditTool.Order).copy(ordered = ordered + 1)
        // Once only one panel is left, it has to be the last: ordering is done.
        return if (next.ordered >= panels.size - 1) next.copy(tool = EditTool.Select, ordered = 0) else next
    }

    private fun change(
        newPanels: List<PanelRect>,
        selection: Set<Int> = emptySet(),
        tool: EditTool = this.tool,
    ) = copy(
        panels = newPanels,
        history = (history + listOf(panels)).takeLast(MAX_UNDO),
        selection = selection,
        tool = tool,
        ordered = 0,
    )

    companion object {
        const val MAX_UNDO = 50
    }
}
