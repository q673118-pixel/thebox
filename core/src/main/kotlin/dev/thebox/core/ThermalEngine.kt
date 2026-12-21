package dev.thebox.core

class ThermalEngine(private val registry: MaterialRegistry, private val ambient: Float = 20f) {
    private var delta = FloatArray(0)
    private val definitions = registry.all()
    private val conductivity = FloatArray((definitions.maxOfOrNull { it.id } ?: 0) + 1)
    private val capacity = FloatArray(conductivity.size)

    init {
        definitions.forEach {
            conductivity[it.id] = it.conductivity
            capacity[it.id] = it.heatCapacity
        }
    }

    fun step(state: MaterialState) {
        if (delta.size != state.size) delta = FloatArray(state.size)
        val activeCount = state.activeChunkCount
        val ids = state.materialIds
        val temperatures = state.temperatures
        val w = state.width

        // Clear the complete active region before accumulating transfers.
        // Clearing inline with the transfer pass would erase energy received
        // earlier from a left/up neighbor.
        for (chunkPosition in 0 until activeCount) {
            val chunk = state.activeChunkIndexAt(chunkPosition)
            val startX = state.chunkStartX(chunk)
            val endX = state.chunkEndX(chunk)
            val startY = state.chunkStartY(chunk)
            val endY = state.chunkEndY(chunk)
            for (y in startY until endY) {
                val row = y * w
                for (x in startX until endX) delta[row + x] = 0f
            }
        }

        // Stale deltas in inactive chunks are harmless: each chunk is cleared
        // before it becomes thermally active.
        for (chunkPosition in 0 until activeCount) {
            val chunk = state.activeChunkIndexAt(chunkPosition)
            val startX = state.chunkStartX(chunk)
            val endX = state.chunkEndX(chunk)
            val startY = state.chunkStartY(chunk)
            val endY = state.chunkEndY(chunk)
            for (y in startY until endY) {
                val row = y * w
                for (x in startX until endX) {
                    val i = row + x
                    val id = ids[i]
                    if (id <= 0 || id >= conductivity.size) continue

                    if (x + 1 < w) transfer(i, i + 1, ids, temperatures)
                    if (y + 1 < state.height) transfer(i, i + w, ids, temperatures)

                    var exposedFaces = 0
                    if (x == 0 || ids[i - 1] == 0) exposedFaces++
                    if (x == w - 1 || ids[i + 1] == 0) exposedFaces++
                    if (y == 0 || ids[i - w] == 0) exposedFaces++
                    if (y == state.height - 1 || ids[i + w] == 0) exposedFaces++
                    if (exposedFaces > 0 && conductivity[id] > 0f) {
                        val coolingRate = conductivity[id] * exposedFaces * 0.0008f / capacity[id]
                        delta[i] += ((ambient - temperatures[i]) * coolingRate).coerceIn(-0.45f, 0.45f)
                    }
                }
            }
        }

        var changed = false
        for (chunkPosition in 0 until activeCount) {
            val chunk = state.activeChunkIndexAt(chunkPosition)
            val startX = state.chunkStartX(chunk)
            val endX = state.chunkEndX(chunk)
            val startY = state.chunkStartY(chunk)
            val endY = state.chunkEndY(chunk)
            for (y in startY until endY) {
                val row = y * w
                for (x in startX until endX) {
                    val i = row + x
                    if (ids[i] != 0 && delta[i] != 0f) {
                        val next = (temperatures[i] + delta[i]).coerceAtLeast(-273.15f)
                        if (next != temperatures[i]) {
                            temperatures[i] = next
                            changed = true
                        }
                    }
                }
            }
        }
        if (changed) state.markDirty()
    }

    private fun transfer(i: Int, j: Int, ids: IntArray, temperatures: FloatArray) {
        val a = ids[i]
        val b = ids[j]
        if (a <= 0 || b <= 0 || a >= conductivity.size || b >= conductivity.size) return
        val ka = conductivity[a]
        val kb = conductivity[b]
        if (ka <= 0f || kb <= 0f) return

        val interfaceConductivity = 2f * ka * kb / (ka + kb)
        val energy = ((temperatures[j] - temperatures[i]) * interfaceConductivity * 0.035f)
            .coerceIn(-1.5f, 1.5f)
        delta[i] += energy / capacity[a]
        delta[j] -= energy / capacity[b]
    }
}
