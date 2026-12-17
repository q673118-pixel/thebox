package dev.thebox.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class CoreSimulationTest {
    @Test fun registryRejectsDuplicateIds() {
        val m = MaterialDefinition(1, "A", MaterialPhase.SOLID, 1f)
        assertFailsWith<IllegalArgumentException> { MaterialRegistry(listOf(m, m)) }
    }
    @Test fun sandFallsOneCell() {
        val s = MaterialState(3, 4); s.set(1, 0, 2)
        PhysicsEngine(MaterialRegistry.DEFAULT).step(s)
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
    @Test fun gridEnforcesCellLimit() {
        assertFailsWith<IllegalArgumentException> { MaterialState(500, 500) }
    }
}
