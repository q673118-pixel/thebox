package dev.thebox.core

import kotlin.random.Random

/**
 * Grid-based powder, liquid and gas movement.
 *
 * Density is relative to water. This is a lightweight cellular approximation:
 * buoyant phases exchange cells instead of treating every occupied cell as
 * an immovable wall. Empty regions are skipped using MaterialState's active
 * 16×16 chunks.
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
        state.beginPhysicsTick()
        val w = state.width
        val h = state.height
        val chunkColumns = state.chunkColumns
        val chunkSize = state.chunkSize

        // Bottom-up traversal prevents falling particles from cascading through
        // multiple rows in one tick. Inactive chunks are skipped per row.
        for (y in h - 2 downTo 0) {
            val chunkY = y / chunkSize
            val leftFirst = random.nextBoolean()
            if (leftFirst) {
                for (chunkX in 0 until chunkColumns) {
                    if (!state.isChunkActive(chunkX, chunkY)) continue
                    val startX = chunkX * chunkSize
                    val endX = minOf(w, startX + chunkSize)
                    for (x in startX until endX) {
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
            } else {
                for (chunkX in chunkColumns - 1 downTo 0) {
                    if (!state.isChunkActive(chunkX, chunkY)) continue
                    val startX = chunkX * chunkSize
                    val endX = minOf(w, startX + chunkSize)
                    for (x in endX - 1 downTo startX) {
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
            }
        }

        moveFlames(state)

        // Light gases rise; dense gases settle. Direction-aware density checks
        // let gas exchange with heavier/lighter gases and buoyant liquid layers.
        for (y in 1 until h) {
            val chunkY = y / chunkSize
            val leftFirst = random.nextBoolean()
            if (leftFirst) {
                for (chunkX in 0 until chunkColumns) {
                    if (!state.isChunkActive(chunkX, chunkY)) continue
                    val startX = chunkX * chunkSize
                    val endX = minOf(w, startX + chunkSize)
                    for (x in startX until endX) {
                        val i = y * w + x
                        val id = state.materialIds[i]
                        if (id > 0 && id < phase.size && phase[id] == MaterialPhase.GAS.ordinal &&
                            density[id] <= 0.0012f && random.nextFloat() < movementSpeed[id]) {
                            moveGas(state, x, y, -1, id)
                        }
                    }
                }
            } else {
                for (chunkX in chunkColumns - 1 downTo 0) {
                    if (!state.isChunkActive(chunkX, chunkY)) continue
                    val startX = chunkX * chunkSize
                    val endX = minOf(w, startX + chunkSize)
                    for (x in endX - 1 downTo startX) {
                        val i = y * w + x
                        val id = state.materialIds[i]
                        if (id > 0 && id < phase.size && phase[id] == MaterialPhase.GAS.ordinal &&
                            density[id] <= 0.0012f && random.nextFloat() < movementSpeed[id]) {
                            moveGas(state, x, y, -1, id)
                        }
                    }
                }
            }
        }

        for (y in h - 2 downTo 0) {
            val chunkY = y / chunkSize
            val leftFirst = random.nextBoolean()
            if (leftFirst) {
                for (chunkX in 0 until chunkColumns) {
                    if (!state.isChunkActive(chunkX, chunkY)) continue
                    val startX = chunkX * chunkSize
                    val endX = minOf(w, startX + chunkSize)
                    for (x in startX until endX) {
                        val i = y * w + x
                        val id = state.materialIds[i]
                        if (id > 0 && id < phase.size && phase[id] == MaterialPhase.GAS.ordinal &&
                            density[id] > 0.0012f && random.nextFloat() < movementSpeed[id]) {
                            moveGas(state, x, y, 1, id)
                        }
                    }
                }
            } else {
                for (chunkX in chunkColumns - 1 downTo 0) {
                    if (!state.isChunkActive(chunkX, chunkY)) continue
                    val startX = chunkX * chunkSize
                    val endX = minOf(w, startX + chunkSize)
                    for (x in endX - 1 downTo startX) {
                        val i = y * w + x
                        val id = state.materialIds[i]
                        if (id > 0 && id < phase.size && phase[id] == MaterialPhase.GAS.ordinal &&
                            density[id] > 0.0012f && random.nextFloat() < movementSpeed[id]) {
                            moveGas(state, x, y, 1, id)
                        }
                    }
                }
            }
        }
    }

    private fun moveFlames(s: MaterialState) {
        val chunkSize = s.chunkSize
        for (y in 1 until s.height) {
            val chunkY = y / chunkSize
            val leftFirst = random.nextBoolean()
            if (leftFirst) {
                for (chunkX in 0 until s.chunkColumns) {
                    if (!s.isChunkActive(chunkX, chunkY)) continue
                    val startX = chunkX * chunkSize
                    val endX = minOf(s.width, startX + chunkSize)
                    for (x in startX until endX) moveFlameCell(s, x, y)
                }
            } else {
                for (chunkX in s.chunkColumns - 1 downTo 0) {
                    if (!s.isChunkActive(chunkX, chunkY)) continue
                    val startX = chunkX * chunkSize
                    val endX = minOf(s.width, startX + chunkSize)
                    for (x in endX - 1 downTo startX) moveFlameCell(s, x, y)
                }
            }
        }
    }

    private fun moveFlameCell(s: MaterialState, x: Int, y: Int) {
        val from = y * s.width + x
        if (s.materialIds[from] != 6) return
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
        // Buoyancy correction: a lighter liquid trapped below a denser liquid
        // exchanges upward instead of remaining in an inverted layer.
        if (y > 0) {
            val above = from - s.width
            val aboveId = s.materialIds[above]
            if (aboveId in phase.indices &&
                phase[aboveId] == MaterialPhase.LIQUID.ordinal &&
                density[id] < density[aboveId]) {
                s.swap(from, above)
                return
            }
        }
        moveFalling(s, x, y, id)
        if (s.materialIds[from] != id) return

        // Sequential lateral flow: low-viscosity liquids spread farther per
        // tick, while viscous fluids advance fewer cells and resist spreading.
        // Every intermediate cell is checked, so fluid cannot teleport through
        // walls or occupied cells.
        val firstDirection = if (random.nextBoolean()) -1 else 1
        val maxSpread = (1 + ((1f - viscosity[id]) * 3.5f).toInt()).coerceIn(1, 4)
        val lateralChance = (0.96f - viscosity[id] * 0.72f).coerceIn(0.16f, 0.96f)
        for (pass in 0..1) {
            val direction = if (pass == 0) firstDirection else -firstDirection
            var currentX = x
            for (distance in 1..maxSpread) {
                val targetX = currentX + direction
                if (targetX !in 0 until s.width) break
                val current = y * s.width + currentX
                val target = y * s.width + targetX
                val targetId = s.materialIds[target]
                if (!canDisplace(targetId, id)) break
                if (targetId == 0 && random.nextFloat() > lateralChance) break
                s.swap(current, target)
                currentX = targetX
                if (targetId != 0) break
            }
            if (currentX != x) return
        }
    }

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
