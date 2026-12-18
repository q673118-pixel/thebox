package dev.thebox.core

import kotlin.random.Random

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

        // Powders and liquids fall from top to bottom. Random scan direction avoids
        // a persistent left/right bias in piles and liquid surfaces.
        for (y in h - 2 downTo 0) {
            val leftFirst = random.nextBoolean()
            for (n in 0 until w) {
                val x = if (leftFirst) n else w - 1 - n
                val i = y * w + x
                val id = state.materialIds[i]
                if (id <= 0 || id >= phase.size) continue
                when (phase[id]) {
                    MaterialPhase.POWDER.ordinal -> if (random.nextFloat() < movementSpeed[id]) moveFalling(state, x, y, id)
                    MaterialPhase.LIQUID.ordinal -> if (random.nextFloat() < movementSpeed[id]) moveLiquid(state, x, y, id)
                }
            }
        }

        moveFlames(state)

        // Light gases rise; dense gases settle. Their sideways diffusion prevents
        // perfectly straight columns and lets gas fill open spaces.
        for (y in 1 until h) {
            val leftFirst = random.nextBoolean()
            for (n in 0 until w) {
                val x = if (leftFirst) n else w - 1 - n
                val i = y * w + x
                val id = state.materialIds[i]
                if (id > 0 && id < phase.size && phase[id] == MaterialPhase.GAS.ordinal &&
                    density[id] <= 0.0012f && random.nextFloat() < movementSpeed[id]) moveGas(state, x, y, -1)
            }
        }
        for (y in h - 2 downTo 0) {
            val leftFirst = random.nextBoolean()
            for (n in 0 until w) {
                val x = if (leftFirst) n else w - 1 - n
                val i = y * w + x
                val id = state.materialIds[i]
                if (id > 0 && id < phase.size && phase[id] == MaterialPhase.GAS.ordinal &&
                    density[id] > 0.0012f && random.nextFloat() < movementSpeed[id]) moveGas(state, x, y, 1)
            }
        }
    }

    private fun moveFlames(s: MaterialState) {
        // Fire is a buoyant particle plume: it rises, wavers sideways and
        // occasionally sheds a short-lived spark rather than staying as a block.
        for (y in 1 until s.height) {
            val leftFirst = random.nextBoolean()
            for (n in 0 until s.width) {
                val x = if (leftFirst) n else s.width - 1 - n
                val from = y * s.width + x
                if (s.materialIds[from] != 6) continue
                val side = if (random.nextBoolean()) -1 else 1
                val up = from - s.width
                val diagonal = up + side
                val target = when {
                    diagonal / s.width == y - 1 && diagonal % s.width in 0 until s.width &&
                        s.materialIds[diagonal] == 0 && random.nextFloat() < 0.62f -> diagonal
                    s.materialIds[up] == 0 -> up
                    x + side in 0 until s.width && s.materialIds[from + side] == 0 &&
                        random.nextFloat() < 0.35f -> from + side
                    else -> -1
                }
                if (target >= 0) s.swap(from, target)
            }
        }
    }

    private fun moveGas(s: MaterialState, x: Int, y: Int, verticalDirection: Int) {
        val from = y * s.width + x
        val targetY = y + verticalDirection
        if (targetY in 0 until s.height) {
            val firstSide = if (random.nextBoolean()) -1 else 1
            val diagonalX = x + firstSide
            if (diagonalX in 0 until s.width) {
                val diagonal = targetY * s.width + diagonalX
                if (s.materialIds[diagonal] == 0) {
                    s.swap(from, diagonal)
                    return
                }
            }
            val straight = targetY * s.width + x
            if (s.materialIds[straight] == 0) {
                s.swap(from, straight)
                return
            }
            val otherX = x - firstSide
            if (otherX in 0 until s.width) {
                val otherDiagonal = targetY * s.width + otherX
                if (s.materialIds[otherDiagonal] == 0 && random.nextFloat() < 0.55f) {
                    s.swap(from, otherDiagonal)
                    return
                }
            }
        }

        // When vertically blocked, gas still diffuses sideways, but more slowly.
        if (random.nextFloat() < 0.24f) {
            val side = if (random.nextBoolean()) -1 else 1
            val nextX = x + side
            if (nextX in 0 until s.width && s.materialIds[from + side] == 0) {
                s.swap(from, from + side)
                return
            }
            val otherX = x - side
            if (otherX in 0 until s.width && s.materialIds[from - side] == 0)
                s.swap(from, from - side)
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
        if (x2 in 0 until s.width && canDisplace(s.materialIds[below - first], id))
            s.swap(from, below - first)
    }

    private fun moveLiquid(s: MaterialState, x: Int, y: Int, id: Int) {
        val from = y * s.width + x
        moveFalling(s, x, y, id)
        if (s.materialIds[from] != id) return
        if (random.nextFloat() < viscosity[id] * 0.8f) return

        val direction = if (random.nextBoolean()) -1 else 1
        // Low-viscosity liquids spread more readily across flat surfaces.
        val spread = when {
            viscosity[id] < 0.12f -> 3
            viscosity[id] < 0.3f -> 2
            else -> 1
        }
        for (distance in 1..spread) {
            val dx = direction * distance
            val targetX = x + dx
            if (targetX !in 0 until s.width) break
            val target = from + dx
            if (s.materialIds[target] != 0) break
            if (distance == spread || random.nextFloat() < 0.72f) {
                s.swap(from, target)
                return
            }
        }
        val opposite = x - direction
        if (opposite in 0 until s.width && s.materialIds[from - direction] == 0)
            s.swap(from, from - direction)
    }

    private fun canDisplace(targetId: Int, moverId: Int): Boolean {
        if (targetId == 0) return true
        if (targetId !in phase.indices) return false
        return phase[targetId] == MaterialPhase.LIQUID.ordinal && density[moverId] > density[targetId]
    }
}
