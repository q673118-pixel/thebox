package dev.thebox.core

/**
 * Stylized pump-and-pipe circulation for the sandbox.
 *
 * A pump needs an adjacent water cell and at least one adjacent pipe. It
 * activates the orthogonally connected pipe network. Pipe ages store only
 * the saved flow-active marker (0 = idle, 1 = flowing); they are not elapsed
 * time or physical flow measurements.
 */
class CoolingCirculationEngine(
    private val waterId: Int = 3,
    private val pipeId: Int = 178,
    private val pumpId: Int = 181
) {
    private var queue = IntArray(0)
    private var visited = BooleanArray(0)

    fun step(state: MaterialState) {
        if (queue.size != state.size) {
            queue = IntArray(state.size)
            visited = BooleanArray(state.size)
        } else {
            visited.fill(false)
        }

        var changed = false

        var head = 0
        var tail = 0
        for (chunkPosition in 0 until state.activeChunkCount) {
            val chunk = state.activeChunkIndexAt(chunkPosition)
            for (y in state.chunkStartY(chunk) until state.chunkEndY(chunk)) {
                val row = y * state.width
                for (x in state.chunkStartX(chunk) until state.chunkEndX(chunk)) {
                    val pump = row + x
                    if (state.materialIds[pump] != pumpId || !hasAdjacent(state, pump, waterId)) continue

                    forEachNeighbor(state, pump) { neighbor ->
                        if (state.materialIds[neighbor] == pipeId && !visited[neighbor]) {
                            visited[neighbor] = true
                            queue[tail++] = neighbor
                        }
                    }
                }
            }
        }

        // Breadth-first traversal follows only connected pipe cells.
        while (head < tail) {
            val pipe = queue[head++]
            forEachNeighbor(state, pipe) { neighbor ->
                if (state.materialIds[neighbor] == pipeId && !visited[neighbor]) {
                    visited[neighbor] = true
                    queue[tail++] = neighbor
                }
            }
        }

        // Apply only actual changes. A stable running pump must not invalidate
        // the full render bitmap on every simulation tick.
        for (chunkPosition in 0 until state.activeChunkCount) {
            val chunk = state.activeChunkIndexAt(chunkPosition)
            for (y in state.chunkStartY(chunk) until state.chunkEndY(chunk)) {
                val row = y * state.width
                for (x in state.chunkStartX(chunk) until state.chunkEndX(chunk)) {
                    val i = row + x
                    if (state.materialIds[i] != pipeId) continue
                    val nextFlow = if (visited[i]) 1 else 0
                    if (state.ages[i] != nextFlow) {
                        state.ages[i] = nextFlow
                        changed = true
                    }
                }
            }
        }

        if (changed) state.markDirty()
    }

    private fun hasAdjacent(state: MaterialState, index: Int, materialId: Int): Boolean {
        var found = false
        forEachNeighbor(state, index) { if (state.materialIds[it] == materialId) found = true }
        return found
    }

    private inline fun forEachNeighbor(state: MaterialState, index: Int, action: (Int) -> Unit) {
        val x = index % state.width
        val y = index / state.width
        if (x > 0) action(index - 1)
        if (x + 1 < state.width) action(index + 1)
        if (y > 0) action(index - state.width)
        if (y + 1 < state.height) action(index + state.width)
    }
}
