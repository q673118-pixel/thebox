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

        // Find a wall-bounded riser connected to a water supply at its base.
        // Shift its contiguous water column upward and refill the bottom from
        // the horizontal feed, conserving the number of water cells.
        var bestX = -1
        var bestTop = Int.MAX_VALUE
        var bestBottom = -1
        var bestSupply = -1
        for (position in 0 until tail) {
            val index = queue[position]
            val x = index % width
            val y = index / width
            if (y <= surfaceY || y >= bestTop || y == 0) continue
            val above = index - width
            if (state.materialIds[above] != 0) continue
            val leftBlocked = x == 0 || state.materialIds[above - 1] != 0
            val rightBlocked = x == width - 1 || state.materialIds[above + 1] != 0
            if (!leftBlocked || !rightBlocked) continue

            var bottom = y
            while (bottom + 1 < state.height &&
                state.materialIds[(bottom + 1) * width + x] == waterId) bottom++
            val leftSupply = if (x > 0 && state.materialIds[bottom * width + x - 1] == waterId)
                bottom * width + x - 1 else -1
            val rightSupply = if (x + 1 < width && state.materialIds[bottom * width + x + 1] == waterId)
                bottom * width + x + 1 else -1
            val supply = if (leftSupply >= 0) leftSupply else rightSupply
            if (supply >= 0) {
                bestX = x
                bestTop = y
                bestBottom = bottom
                bestSupply = supply
            }
        }

        if (bestX >= 0) {
            for (y in bestTop..bestBottom) {
                val from = y * width + bestX
                val to = from - width
                state.materialIds[to] = waterId
                state.temperatures[to] = state.temperatures[from]
                state.ages[to] = state.ages[from]
                state.markActive(to)
            }
            val bottom = bestBottom * width + bestX
            state.temperatures[bottom] = state.temperatures[bestSupply]
            state.ages[bottom] = state.ages[bestSupply]
            state.materialIds[bestSupply] = 0
            state.temperatures[bestSupply] = 20f
            state.ages[bestSupply] = 0
            state.markActive(bottom)
            state.markActive(bestSupply)

            // Feed the riser from the reservoir by shifting the bottom channel
            // one cell toward the shaft, then let the reservoir's water above
            // refill the far end. This preserves volume and keeps the hydraulic
            // connection from being severed after the first upward transfer.
            val supplyX = bestSupply % width
            val direction = if (supplyX < bestX) 1 else -1
            var edgeX = supplyX
            if (direction > 0) {
                for (targetX in supplyX downTo 1) {
                    val target = bestBottom * width + targetX
                    val source = target - 1
                    if (state.materialIds[target] != 0 || state.materialIds[source] != waterId) break
                    state.materialIds[target] = waterId
                    state.temperatures[target] = state.temperatures[source]
                    state.ages[target] = state.ages[source]
                    state.materialIds[source] = 0
                    state.temperatures[source] = 20f
                    state.ages[source] = 0
                    state.markActive(target)
                    state.markActive(source)
                    edgeX = targetX - 1
                }
            } else {
                for (targetX in supplyX until width - 1) {
                    val target = bestBottom * width + targetX
                    val source = target + 1
                    if (state.materialIds[target] != 0 || state.materialIds[source] != waterId) break
                    state.materialIds[target] = waterId
                    state.temperatures[target] = state.temperatures[source]
                    state.ages[target] = state.ages[source]
                    state.materialIds[source] = 0
                    state.temperatures[source] = 20f
                    state.ages[source] = 0
                    state.markActive(target)
                    state.markActive(source)
                    edgeX = targetX + 1
                }
            }
            val refill = bestBottom * width + edgeX
            val aboveRefill = refill - width
            if (state.materialIds[refill] == 0 && bestBottom > 0 &&
                state.materialIds[aboveRefill] == waterId) {
                state.materialIds[refill] = waterId
                state.temperatures[refill] = state.temperatures[aboveRefill]
                state.ages[refill] = state.ages[aboveRefill]
                state.materialIds[aboveRefill] = 0
                state.temperatures[aboveRefill] = 20f
                state.ages[aboveRefill] = 0
                state.markActive(refill)
                state.markActive(aboveRefill)
            }
            state.markDirty()
        }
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
