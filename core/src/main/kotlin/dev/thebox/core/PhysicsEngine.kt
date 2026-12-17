package dev.thebox.core

import kotlin.random.Random

class PhysicsEngine(private val registry: MaterialRegistry, private val random: Random = Random.Default) {
    fun step(state: MaterialState) {
        for (y in state.height - 2 downTo 0) {
            val leftFirst = random.nextBoolean()
            for (n in 0 until state.width) {
                val x = if (leftFirst) n else state.width - 1 - n
                val i = y * state.width + x
                val material = registry[state.materialIds[i]] ?: continue
                when (material.phase) {
                    MaterialPhase.POWDER -> moveFalling(state, x, y, material, diagonal = true)
                    MaterialPhase.LIQUID -> moveLiquid(state, x, y, material)
                    else -> Unit
                }
            }
        }
        // Gas moves upward at most one row per simulation tick.
        for (y in 1 until state.height) {
            val leftFirst = random.nextBoolean()
            for (n in 0 until state.width) {
                val x = if (leftFirst) n else state.width - 1 - n
                val i = y * state.width + x
                if (registry[state.materialIds[i]]?.phase != MaterialPhase.GAS) continue
                val dx = if (random.nextBoolean()) 1 else -1
                val nx = (x + dx).coerceIn(0, state.width - 1)
                val above = state.index(nx, y - 1)
                if (state.materialIds[above] == 0) state.swap(i, above)
                else {
                    val straight = state.index(x, y - 1)
                    if (state.materialIds[straight] == 0) state.swap(i, straight)
                }
            }
        }
    }

    private fun moveFalling(s: MaterialState, x: Int, y: Int, m: MaterialDefinition, diagonal: Boolean) {
        val from = s.index(x, y)
        val below = s.index(x, y + 1)
        if (canDisplace(s, below, m)) { s.swap(from, below); return }
        if (!diagonal) return
        val first = if (random.nextBoolean()) -1 else 1
        for (dx in intArrayOf(first, -first)) {
            val nx = x + dx
            if (nx in 0 until s.width && canDisplace(s, s.index(nx, y + 1), m)) {
                s.swap(from, s.index(nx, y + 1)); return
            }
        }
    }

    private fun moveLiquid(s: MaterialState, x: Int, y: Int, m: MaterialDefinition) {
        val from = s.index(x, y)
        moveFalling(s, x, y, m, diagonal = true)
        if (s.materialIds[from] != m.id) return
        val first = if (random.nextBoolean()) -1 else 1
        for (dx in intArrayOf(first, -first)) {
            val nx = x + dx
            if (nx in 0 until s.width && canDisplace(s, s.index(nx, y), m)) {
                s.swap(from, s.index(nx, y))
                break
            }
        }
    }

    private fun canDisplace(s: MaterialState, target: Int, mover: MaterialDefinition): Boolean {
        val id = s.materialIds[target]
        if (id == 0) return true
        val other = registry[id] ?: return false
        return other.phase == MaterialPhase.LIQUID && mover.density > other.density
    }
}
