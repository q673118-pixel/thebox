package dev.thebox.core

/**
 * Lightweight hydrostatic equalisation for connected water cells.
 *
 * This is a cellular-game approximation: it finds connected water bodies and
 * lets pressure lift water through narrow, wall-bounded risers until their
 * surface approaches the highest free surface in the same connected body.
 */
class HydrostaticPressureEngine(
    private val waterId: Int = 3
) {
    fun step(state: MaterialState) {
        val visited = BooleanArray(state.size)
        val queue = IntArray(state.size)
        val width = state.width

        for (start in state.materialIds.indices) {
            if (visited[start] || state.materialIds[start] != waterId) continue

            var head = 0
            var tail = 0
            queue[tail++] = start
            visited[start] = true
            var surfaceY = start / width
            while (head < tail) {
                val current = queue[head++]
                val x = current % width
                val y = current / width
                if (y < surfaceY) surfaceY = y

                if (x > 0) tail = enqueue(state, current - 1, tail, queue, visited)
                if (x + 1 < width) tail = enqueue(state, current + 1, tail, queue, visited)
                if (y > 0) tail = enqueue(state, current - width, tail, queue, visited)
                if (y + 1 < state.height) tail = enqueue(state, current + width, tail, queue, visited)
            }

            // Lift only one cell per connected body per tick. Select the
            // uppermost pressurised water cell in a narrow vertical riser.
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
    }

    private fun enqueue(
        state: MaterialState,
        index: Int,
        tail: Int,
        queue: IntArray,
        visited: BooleanArray
    ): Int {
        if (!visited[index] && state.materialIds[index] == waterId) {
            visited[index] = true
            queue[tail] = index
            return tail + 1
        }
        return tail
    }
}
