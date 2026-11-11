package app.clipforge.core.timeline

import app.clipforge.core.model.Project

/**
 * Reversible edit history. Each entry is a labelled command holding the immutable before/after project
 * (structural sharing makes this cheap). Continuous gestures (drag, slider) are coalesced via [coalesceKey].
 */
class EditHistory(private val limit: Int = 100) {
    private class Cmd(val label: String, val before: Project, var after: Project, val key: String?)
    private val undoStack = ArrayDeque<Cmd>()
    private val redoStack = ArrayDeque<Cmd>()

    val canUndo get() = undoStack.isNotEmpty()
    val canRedo get() = redoStack.isNotEmpty()
    val undoLabel get() = undoStack.lastOrNull()?.label
    val redoLabel get() = redoStack.lastOrNull()?.label

    fun record(label: String, before: Project, after: Project, coalesceKey: String? = null) {
        if (before == after) return
        val last = undoStack.lastOrNull()
        if (coalesceKey != null && last != null && last.key == coalesceKey && redoStack.isEmpty()) { last.after = after; return }
        undoStack.addLast(Cmd(label, before, after, coalesceKey))
        redoStack.clear()
        while (undoStack.size > limit) undoStack.removeFirst()
    }

    /** Ends coalescing so the next gesture makes a separate undo step. */
    fun breakCoalescing() { undoStack.lastOrNull()?.let { if (it.key != null) { undoStack.removeLast(); undoStack.addLast(Cmd(it.label, it.before, it.after, null)) } } }

    fun undo(): Project? { val c = undoStack.removeLastOrNull() ?: return null; redoStack.addLast(c); return c.before }
    fun redo(): Project? { val c = redoStack.removeLastOrNull() ?: return null; undoStack.addLast(c); return c.after }
    fun clear() { undoStack.clear(); redoStack.clear() }
}
