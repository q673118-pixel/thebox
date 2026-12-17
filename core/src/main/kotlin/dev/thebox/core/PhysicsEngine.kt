package dev.thebox.core

import kotlin.random.Random

class PhysicsEngine(private val registry: MaterialRegistry, private val random: Random = Random.Default) {
    private val definitions = registry.all()
    private val phase = IntArray((definitions.maxOfOrNull { it.id } ?: 0) + 1)
    private val density = FloatArray(phase.size)
    private val viscosity = FloatArray(phase.size)
    init {
        definitions.forEach { phase[it.id] = it.phase.ordinal; density[it.id] = it.density; viscosity[it.id] = it.viscosity }
    }

    fun step(state: MaterialState) {
        val w = state.width
        val h = state.height
        for (y in h - 2 downTo 0) {
            val leftFirst = random.nextBoolean()
            for (n in 0 until w) {
                val x = if (leftFirst) n else w - 1 - n
                val i = y * w + x
                val id = state.materialIds[i]
                if (id <= 0 || id >= phase.size) continue
                when (phase[id]) {
                    MaterialPhase.POWDER.ordinal -> moveFalling(state, x, y, id)
                    MaterialPhase.LIQUID.ordinal -> moveLiquid(state, x, y, id)
                }
            }
        }
        for (y in 1 until h) {
            val leftFirst = random.nextBoolean()
            for (n in 0 until w) {
                val x = if (leftFirst) n else w - 1 - n
                val i = y * w + x
                val id = state.materialIds[i]
                if (id <= 0 || id >= phase.size || phase[id] != MaterialPhase.GAS.ordinal) continue
                val nx = (x + if (random.nextBoolean()) 1 else -1).coerceIn(0, w - 1)
                val target = (y - 1) * w + nx
                if (state.materialIds[target] == 0) state.swap(i, target)
                else {
                    val straight = (y - 1) * w + x
                    if (state.materialIds[straight] == 0) state.swap(i, straight)
                }
            }
        }
    }

    private fun moveFalling(s: MaterialState, x: Int, y: Int, id: Int) {
        val from = y * s.width + x
        val below = from + s.width
        if (canDisplace(s.materialIds[below], id)) { s.swap(from, below); return }
        val first = if (random.nextBoolean()) -1 else 1
        val x1 = x + first
        if (x1 in 0 until s.width && canDisplace(s.materialIds[below + first], id)) {
            s.swap(from, below + first); return
        }
        val x2 = x - first
        if (x2 in 0 until s.width && canDisplace(s.materialIds[below - first], id))
            s.swap(from, below - first)
    }

    private fun moveLiquid(s: MaterialState, x: Int, y: Int, id: Int) {
        val from = y * s.width + x
        moveFalling(s, x, y, id)
        if (s.materialIds[from] != id) return
        if (random.nextFloat() < viscosity[id] * 0.8f) return
        val direction = if (random.nextBoolean()) -1 else 1
        if (x + direction in 0 until s.width && canDisplace(s.materialIds[from + direction], id)) {
            s.swap(from, from + direction); return
        }
        if (x - direction in 0 until s.width && canDisplace(s.materialIds[from - direction], id))
            s.swap(from, from - direction)
    }

    private fun canDisplace(targetId: Int, moverId: Int): Boolean {
        if (targetId == 0) return true
        if (targetId !in phase.indices) return false
        return phase[targetId] == MaterialPhase.LIQUID.ordinal && density[moverId] > density[targetId]
    }
}
