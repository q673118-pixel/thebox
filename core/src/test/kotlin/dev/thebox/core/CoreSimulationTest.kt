package dev.thebox.core

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class CoreSimulationTest {
    @Test fun registryRejectsDuplicateIds() {
        val m = MaterialDefinition(1, "A", MaterialPhase.SOLID, 1f)
        assertFailsWith<IllegalArgumentException> { MaterialRegistry(listOf(m, m)) }
    }

    @Test fun defaultCatalogContains120UniqueMaterials() {
        val all = MaterialRegistry.DEFAULT.all()
        assertEquals(120, all.size)
        assertEquals(120, all.map { it.id }.toSet().size)
        assertTrue(all.any { it.phase == MaterialPhase.POWDER })
        assertTrue(all.any { it.phase == MaterialPhase.LIQUID })
        assertTrue(all.any { it.phase == MaterialPhase.GAS })
        assertTrue(all.any { it.phase == MaterialPhase.ENERGY })
    }

    @Test fun sandFallsOneCell() {
        val s = MaterialState(3, 4); s.set(1, 0, 2)
        PhysicsEngine(MaterialRegistry.DEFAULT, Random(1)).step(s)
        assertEquals(2, s.materialAt(1, 1))
    }

    @Test fun waterEvaporatesAboveThreshold() {
        val s = MaterialState(2, 2); s.set(0, 0, 3, 120f)
        ReactionEngine(MaterialRegistry.DEFAULT).step(s)
        assertEquals(4, s.materialAt(0, 0))
    }

    @Test fun heatFlowsFromHotToCold() {
        val s = MaterialState(2, 1)
        s.set(0, 0, 1, 100f); s.set(1, 0, 1, 20f)
        ThermalEngine(MaterialRegistry.DEFAULT).step(s)
        assertTrue(s.temperatures[0] < 100f)
        assertTrue(s.temperatures[1] > 20f)
    }

    @Test fun gasMovesUpward() {
        val s = MaterialState(5, 5); s.set(2, 3, 4)
        PhysicsEngine(MaterialRegistry.DEFAULT, Random(7)).step(s)
        assertTrue((0 until 3).any { y -> (0 until 5).any { x -> s.materialAt(x, y) == 4 } })
    }

    @Test fun clearResetsCellsAndTemperature() {
        val s = MaterialState(2, 2); s.set(1, 1, 2, 80f); s.clear()
        assertEquals(0, s.materialAt(1, 1))
        assertEquals(20f, s.temperatures[s.index(1, 1)])
    }

    @Test fun gridEnforcesCellLimit() {
        assertFailsWith<IllegalArgumentException> { MaterialState(500, 500) }
    }
}
