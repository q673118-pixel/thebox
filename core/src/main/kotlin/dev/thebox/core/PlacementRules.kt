package dev.thebox.core

/**
 * Painting rules are deliberately separate from simulation collision rules.
 * Empty cells accept every material; erasing clears every cell; only a solid
 * material may replace another solid material.
 */
object PlacementRules {
    fun canPlace(incomingId: Int, existingId: Int, registry: MaterialRegistry): Boolean {
        if (incomingId == 0) return true
        if (existingId == 0) return true
        val incoming = registry[incomingId] ?: return false
        val existing = registry[existingId] ?: return false
        return incoming.phase == MaterialPhase.SOLID &&
            existing.phase == MaterialPhase.SOLID
    }
}
