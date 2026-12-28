package cz.fotometr.app.data

/** Bounded list of earlier states. States equal to the current one are skipped when going back. */
class UndoHistory<T>(private val limit: Int = 30) {

    private val states = ArrayDeque<T>()

    fun record(state: T) {
        if (states.lastOrNull() == state) return
        if (states.size == limit) states.removeFirst()
        states.addLast(state)
    }

    fun canUndo(current: T): Boolean = states.any { it != current }

    fun undo(current: T): T? {
        while (states.isNotEmpty()) {
            val state = states.removeLast()
            if (state != current) return state
        }
        return null
    }
}
