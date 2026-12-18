package dev.thebox.core

import kotlin.random.Random

/**
 * Grid-based powder, liquid and gas movement.
 *
 * Density is relative to water. The rules below are a lightweight cellular
 * approximation: buoyant phases exchange cells instead of treating every
 * occupied cell as an immovable wall.
 */
class PhysicsEngine(private val registry: MaterialRegistry, private val random: Random = Random.Default) {
    private val definitions = registry.all()
    private val phase = IntArray((definitions.maxOfOrNull { it.id } ?: 0) + 1)
    private val density = FloatArray(phase.size)
    private val viscosity = FloatArray(phase.size)
    private val movementSpeed = FloatArray(phase.size)

    init {
        definitions.forEach {
            phase[it.id] = it.phase.ordinal
            density[it.id] = it.density
            viscosity[it.id] = it.viscosity
            movementSpeed[it.id] = it.movementSpeed
        }
    }

    fun step(state: MaterialState) {
        val w = state.width
        val h = state.height

        // Bottom-up traversal prevents a particle from cascading multiple cells
        // in one tick. Alternating scan direction reduces directional bias.
        for (y in h - 2 downTo 0) {
            val leftFirst = random.nextBoolean()
            for (n in 0 until w) {
                val x = if (leftFirst) n else w - 1 - n
                val i = y * w + x
                val id = state.materialIds[i]
                if (id <= 0 || id >= phase.size) continue
                when (phase[id]) {
                    MaterialPhase.POWDER.ordinal ->
                        if (random.nextFloat() < movementSpeed[id]) moveFalling(state, x, y, id)
                    MaterialPhase.LIQUID.ordinal ->
                        if (random.nextFloat() < movementSpeed[id]) moveLiquid(state, x, y, id)
                }
            }
        }

        moveFlames(state)

        // Light gases rise and dense gases settle. Gas can exchange with
        // buoyantly heavier liquids/powders, creating a simple bubble effect.
        for (y in 1 until h) {
            val leftFirst = random.nextBoolean()
            for (n in 0 until w) {
                val x = if (leftFirst) n else w - 1 - n
                val i = y * w + x
                val id = state.materialIds[i]
                if (id > 0 && id < phase.size && phase[id] == MaterialPhase.GAS.ordinal &&
                    density[id] <= 0.0012f && random.nextFloat() < movementSpeed[id]) {
                    moveGas(state, x, y, -1, id)
                }
            }
        }
        for (y in h - 2 downTo 0) {
            val leftFirst = random.nextBoolean()
            for (n in 0 until w) {
                val x = if (leftFirst) n else w - 1 - n
                val i = y * w + x
                val id = state.materialIds[i]
                if (id > 0 && id < phase.size && phase[id] == MaterialPhase.GAS.ordinal &&
                    density[id] > 0.0012f && random.nextFloat() < movementSpeed[id]) {
                    moveGas(state, x, y, 1, id)
                }
            }
        }
    }

    private fun moveFlames(s: MaterialState) {
        for (y in 1 until s.height) {
            val leftFirst = random.nextBoolean()
            for (n in 0 until s.width) {
                val x = if (leftFirst) n else s.width - 1 - n
                val from = y * s.width + x
                if (s.materialIds[from] != 6) continue
                val side = if (random.nextBoolean()) -1 else 1
                val up = from - s.width
                val diagonalX = x + side
                val target = when {
                    diagonalX in 0 until s.width &&
                        s.materialIds[up + side] == 0 && random.nextFloat() < 0.62f -> up + side
                    s.materialIds[up] == 0 -> up
                    x + side in 0 until s.width && s.materialIds[from + side] == 0 &&
                        random.nextFloat() < 0.35f -> from + side
                    else -> -1
                }
                if (target >= 0) s.swap(from, target)
            }
        }
    }

    private fun moveGas(s: MaterialState, x: Int, y: Int, verticalDirection: Int, id: Int) {
        val from = y * s.width + x
        val targetY = y + verticalDirection
        if (targetY in 0 until s.height) {
            val firstSide = if (random.nextBoolean()) -1 else 1
            val diagonalX = x + firstSide
            if (diagonalX in 0 until s.width) {
                val diagonal = targetY * s.width + diagonalX
                if (canGasDisplace(s.materialIds[diagonal], id, verticalDirection)) {
                    s.swap(from, diagonal)
                    return
                }
            }
            val straight = targetY * s.width + x
            if (canGasDisplace(s.materialIds[straight], id, verticalDirection)) {
                s.swap(from, straight)
                return
            }
            val otherX = x - firstSide
            if (otherX in 0 until s.width) {
                val otherDiagonal = targetY * s.width + otherX
                if (canGasDisplace(s.materialIds[otherDiagonal], id, verticalDirection) && random.nextFloat() < 0.55f) {
                    s.swap(from, otherDiagonal)
                    return
                }
            }
        }

        // Sideways diffusion is slower than buoyant movement.
        if (random.nextFloat() < 0.24f) {
            val side = if (random.nextBoolean()) -1 else 1
            val nextX = x + side
            if (nextX in 0 until s.width && canGasDisplace(s.materialIds[from + side], id, 0)) {
                s.swap(from, from + side)
                return
            }
            val otherX = x - side
            if (otherX in 0 until s.width && canGasDisplace(s.materialIds[from - side], id, 0)) {
                s.swap(from, from - side)
            }
        }
    }

    private fun moveFalling(s: MaterialState, x: Int, y: Int, id: Int) {
        val from = y * s.width + x
        val below = from + s.width
        if (canDisplace(s.materialIds[below], id)) {
            s.swap(from, below)
            return
        }
        val first = if (random.nextBoolean()) -1 else 1
        val x1 = x + first
        if (x1 in 0 until s.width && canDisplace(s.materialIds[below + first], id)) {
            s.swap(from, below + first)
            return
        }
        val x2 = x - first
        if (x2 in 0 until s.width && canDisplace(s.materialIds[below - first], id)) {
            s.swap(from, below - first)
        }
    }

    private fun moveLiquid(s: MaterialState, x: Int, y: Int, id: Int) {
        val from = y * s.width + x
        moveFalling(s, x, y, id)
        if (s.materialIds[from] != id) return

        // One-cell lateral motion avoids teleporting across a basin. Viscosity
        // controls how readily a liquid spreads when gravity cannot move it.
        val firstDirection = if (random.nextBoolean()) -1 else 1
        val lateralChance = (0.82f - viscosity[id] * 0.58f).coerceIn(0.18f, 0.82f)
        for (pass in 0..1) {
            val direction = if (pass == 0) firstDirection else -firstDirection
            val targetX = x + direction
            if (targetX !in 0 until s.width) continue
            val target = from + direction
            val targetId = s.materialIds[target]
            if (canDisplace(targetId, id) &&
                (targetId != 0 || random.nextFloat() < lateralChance)) {
                s.swap(from, target)
                return
            }
        }
    }

    /**
     * A powder or liquid can move into gas. It can also sink through a less
     * dense liquid/powder, but cannot overwrite a solid or an energy cell.
     */
    private fun canDisplace(targetId: Int, moverId: Int): Boolean {
        if (targetId == 0) return true
        if (targetId !in phase.indices || moverId !in phase.indices) return false
        val targetPhase = phase[targetId]
        val moverPhase = phase[moverId]
        if (targetPhase == MaterialPhase.GAS.ordinal) {
            return moverPhase == MaterialPhase.POWDER.ordinal ||
                moverPhase == MaterialPhase.LIQUID.ordinal
        }
        if (targetPhase == MaterialPhase.LIQUID.ordinal ||
            targetPhase == MaterialPhase.POWDER.ordinal) {
            return (moverPhase == MaterialPhase.POWDER.ordinal ||
                moverPhase == MaterialPhase.LIQUID.ordinal) && density[moverId] > density[targetId]
        }
        return false
    }

    /**
     * Low-density gas rises through liquids/powders and can stratify above
     * denser gases. Solids and energy cells are not displaced.
     */
    private fun canGasDisplace(targetId: Int, gasId: Int, verticalDirection: Int): Boolean {
        if (targetId == 0) return true
        if (targetId !in phase.indices || gasId !in phase.indices) return false
        return when (phase[targetId]) {
            MaterialPhase.GAS.ordinal -> when (verticalDirection) {
                1 -> density[gasId] > density[targetId]
                else -> density[gasId] < density[targetId]
            }
            MaterialPhase.LIQUID.ordinal,
            MaterialPhase.POWDER.ordinal -> verticalDirection == -1 &&
                density[gasId] < density[targetId]
            else -> false
        }
    }
}
