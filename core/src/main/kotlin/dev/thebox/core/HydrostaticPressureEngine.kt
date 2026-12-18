package dev.thebox.core

/**
 * Lightweight hydrostatic equalisation for connected water cells.
 * This is a cellular-game approximation, not a CFD solver.
 */
class HydrostaticPressureEngine(private val waterId: Int = 3) {
    private var visitMarks = IntArray(0)
    private var queue = IntArray(0)
    private var stamp = 0

    fun step(state: MaterialState) {
        if (visitMarks.size != state.size) {
            visitMarks = IntArray(state.size)
            queue = IntArray(state.size)
            stamp = 0
        }
        stamp++
        if (stamp == Int.MAX_VALUE) {
            visitMarks.fill(0)
            stamp = 1
        }
        val width = state.width
        val activeCount = state.activeChunkCount

        for (chunkPosition in activeCount - 1 downTo 0) {
            val chunk = state.activeChunkIndexAt(chunkPosition)
            for (y in state.chunkStartY(chunk) until state.chunkEndY(chunk)) {
                val row = y * width
                for (x in state.chunkStartX(chunk) until state.chunkEndX(chunk)) {
                    val start = row + x
                    if (state.materialIds[start] != waterId || visitMarks[start] == stamp) continue
                    equaliseComponent(state, start, width)
                }
            }
        }
    }

    private fun equaliseComponent(state: MaterialState, start: Int, width: Int) {
        var head = 0
        var tail = 0
        queue[tail++] = start
        visitMarks[start] = stamp
        var surfaceY = start / width

        while (head < tail) {
            val current = queue[head++]
            val x = current % width
            val y = current / width
            if (y < surfaceY) surfaceY = y
            if (x > 0) tail = enqueue(state, current - 1, tail)
            if (x + 1 < width) tail = enqueue(state, current + 1, tail)
            if (y > 0) tail = enqueue(state, current - width, tail)
            if (y + 1 < state.height) tail = enqueue(state, current + width, tail)
        }

        // One cell per connected body per tick avoids artificial pressure
        // spikes. Only narrow, wall-bounded risers can lift water.
        var candidate = -1
        var candidateY = Int.MAX_VALUE
        for (position in 0 until tail) {
            val index = queue[position]
            val x = index % width
            val y = index / width
            if (y <= surfaceY || y >= candidateY || y == 0) continue
            val above = index - width
            if (state.materialIds[above] != 0) continue
            val leftBlocked = x == 0 || state.materialIds[above - 1] != 0
            val rightBlocked = x == width - 1 || state.materialIds[above + 1] != 0
            if (leftBlocked && rightBlocked) {
                candidate = index
                candidateY = y
            }
        }
        if (candidate >= 0) state.swap(candidate, candidate - width)
    }

    private fun enqueue(state: MaterialState, index: Int, tail: Int): Int {
        if (visitMarks[index] != stamp && state.materialIds[index] == waterId) {
            visitMarks[index] = stamp
            queue[tail] = index
            return tail + 1
        }
        return tail
    }
}
