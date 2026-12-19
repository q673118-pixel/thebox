package dev.thebox.core

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class CoreSimulationTest {
    @Test fun registryRejectsDuplicateIds() {
        val m = MaterialDefinition(1, "A", MaterialPhase.SOLID, 1f)
        assertFailsWith<IllegalArgumentException> { MaterialRegistry(listOf(m, m)) }
    }

    @Test fun defaultCatalogContains186UniqueMaterials() {
        val all = MaterialRegistry.DEFAULT.all()
        assertEquals(186, all.size)
        assertEquals(186, all.map { it.id }.toSet().size)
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

    @Test fun everyMovableMaterialHasItsOwnPhaseBasedMovementRate() {
        val materials = MaterialRegistry.DEFAULT.all()
        val powders = materials.filter { it.phase == MaterialPhase.POWDER }
        val liquids = materials.filter { it.phase == MaterialPhase.LIQUID }
        val gases = materials.filter { it.phase == MaterialPhase.GAS }
        assertTrue(powders.all { it.movementSpeed > 0f })
        assertTrue(liquids.all { it.movementSpeed > 0f })
        assertTrue(gases.all { it.movementSpeed > 0f })
        assertTrue(powders.map { it.movementSpeed }.distinct().size > 1)
        assertTrue(liquids.map { it.movementSpeed }.distinct().size > 1)
        assertTrue(gases.map { it.movementSpeed }.distinct().size > 1)
        assertTrue(materials.filter { it.phase == MaterialPhase.SOLID }.all { it.movementSpeed == 0f })
    }

    @Test fun zeroMobilityPowderRemainsInPlace() {
        val stillSand = MaterialDefinition(
            id = 2, name = "Still sand", phase = MaterialPhase.POWDER,
            density = 1.6f, movementSpeed = 0f
        )
        val registry = MaterialRegistry(listOf(stillSand))
        val state = MaterialState(3, 3)
        state.set(1, 0, 2)
        repeat(20) { PhysicsEngine(registry, Random(it)).step(state) }
        assertEquals(2, state.materialAt(1, 0))
        assertEquals(0, state.materialAt(1, 1))
    }


    @Test fun thermalConductionHeatsWaterThroughSteamGeneratorBody() {
        val s = MaterialState(3, 1)
        s.set(0, 0, 121, 220f)
        s.set(1, 0, 182, 20f)
        s.set(2, 0, 3, 20f)
        val thermal = ThermalEngine(MaterialRegistry.DEFAULT)
        repeat(200) { thermal.step(s) }
        assertTrue(s.temperatures[s.index(1, 0)] > 20f)
        assertTrue(s.temperatures[s.index(2, 0)] > 20f)
    }

    @Test fun powerCycleTurnsGameHeatAndWaterIntoStoredGeneratorOutput() {
        val s = MaterialState(5, 3)
        s.set(0, 1, 121, 220f)
        s.set(1, 1, 182, 180f)
        s.set(2, 1, 3, 150f)
        s.set(3, 1, 183)
        s.set(4, 1, 184)
        s.set(3, 0, 185)
        s.set(4, 0, 3) // coolant reservoir absorbs condenser heat
        s.set(2, 0, 3)
        s.set(2, 2, 172) // closed working-fluid channel prevents surface evaporation
        val power = PowerPlantEngine()
        val thermal = ThermalEngine(MaterialRegistry.DEFAULT)
        val reactions = ReactionEngine(MaterialRegistry.DEFAULT)

        var sawSteam = false
        var sawTurbine = false
        var sawCondensate = false
        repeat(1_600) { tick ->
            if (tick % 4 == 0) thermal.step(s)
            power.step(s)
            reactions.step(s)
            if (s.materialAt(2, 1) == 4) sawSteam = true
            if (s.ages[s.index(3, 1)] > 0) sawTurbine = true
            if (s.materialAt(2, 1) == 3 && s.temperatures[s.index(2, 1)] <= 45f)
                sawCondensate = true
        }

        assertTrue(sawSteam, "Working water never reached steam phase")
        assertTrue(sawTurbine, "Turbine never received steam")
        assertTrue(sawCondensate, "Condenser never returned water")
        assertEquals(121, s.materialAt(0, 1))
        assertTrue(s.temperatures[s.index(4, 0)] > 20f) // coolant absorbed heat
    }


    @Test fun miniPlant25x50CompletesHeatSteamTurbineAndCoolingLoop() {
        val s = MaterialState(25, 50, 500_000)
        s.set(7, 20, 121, 220f)
        s.set(8, 20, 182, 180f)
        s.set(9, 20, 3, 150f)
        s.set(10, 20, 183)
        s.set(10, 19, 184)
        s.set(9, 19, 172) // seal the working-water channel from ambient gas
        s.set(10, 21, 185)
        // Three direct coolant contacts plus a larger water reservoir.
        s.set(9, 21, 172) // keep coolant off the working-steam cell
        s.set(11, 21, 3)
        s.set(10, 22, 3)
        for (y in 22..25) for (x in 11..15) s.set(x, y, 3)
        for (x in 11..16) s.set(x, 26, 171)
        for (y in 21..25) s.set(16, y, 171)
        for (x in 11..16) s.set(x, 20, 171)
        // Pump and a connected decorative cooling-pipe loop.
        s.set(14, 24, 181)
        s.set(13, 24, 178)
        s.set(12, 24, 178)
        s.set(11, 24, 178)

        val power = PowerPlantEngine()
        val thermal = ThermalEngine(MaterialRegistry.DEFAULT)
        val reactions = ReactionEngine(MaterialRegistry.DEFAULT)
        var sawSteam = false
        var sawTurbine = false
        var sawCondensate = false
        repeat(1_600) { tick ->
            if (tick % 4 == 0) thermal.step(s)
            power.step(s)
            reactions.step(s)
            if (s.materialAt(9, 20) == 4) sawSteam = true
            if (s.ages[s.index(10, 19)] > 0) sawTurbine = true
            if (s.materialAt(9, 20) == 3 && s.temperatures[s.index(9, 20)] <= 45f)
                sawCondensate = true
        }

        assertTrue(s.ages[s.index(10, 19)] > 0, "Generator did not accumulate output")
        assertTrue(sawSteam, "Working water never reached steam phase")
        assertTrue(sawTurbine, "Turbine never received steam")
        assertTrue(sawCondensate, "Condenser never returned water")
        assertEquals(121, s.materialAt(7, 20), "Fuel cell did not remain stable")
        assertTrue(s.temperatures[s.index(10, 21)] <= 45f, "Condenser exceeded its operating game-temperature")
        assertTrue(s.temperatures[s.index(11, 21)] > 20f, "Coolant reservoir did not absorb condenser heat")
    }

    @Test fun condenserReturnsSteamToWaterInTheGameCycle() {
        val s = MaterialState(2, 1)
        s.set(0, 0, 4, 100f)
        s.set(1, 0, 185, 20f)
        PowerPlantEngine().step(s)
        assertEquals(3, s.materialAt(0, 0))
        assertEquals(35f, s.temperatures[0])
    }

    @Test fun pumpActivatesOnlyItsConnectedPipeNetworkWhenWaterIsAvailable() {
        val s = MaterialState(5, 3)
        s.set(0, 1, 3)
        s.set(1, 1, 181)
        s.set(2, 1, 178)
        s.set(3, 1, 178)
        val engine = CoolingCirculationEngine()

        engine.step(s)
        assertEquals(1, s.ages[s.index(2, 1)])
        assertEquals(1, s.ages[s.index(3, 1)])

        s.set(0, 1, 0)
        engine.step(s)
        assertEquals(0, s.ages[s.index(2, 1)])
        assertEquals(0, s.ages[s.index(3, 1)])
    }

    @Test fun activeCoolingPipePreventsUraniumOverheat() {
        val s = MaterialState(4, 3)
        s.set(0, 1, 3)
        s.set(1, 1, 181)
        s.set(2, 1, 178)
        s.set(2, 2, 121)
        val cooling = CoolingCirculationEngine()
        val reactions = ReactionEngine(MaterialRegistry.DEFAULT)

        repeat(350) {
            cooling.step(s)
            reactions.step(s)
        }

        assertEquals(121, s.materialAt(2, 2))
        assertEquals(0, s.ages[s.index(2, 2)])
        assertTrue(s.ages[s.index(2, 1)] > 0)
    }

    @Test fun activeCoolingPipeSolidifiesMoltenUranium() {
        val s = MaterialState(4, 3)
        s.set(0, 1, 3)
        s.set(1, 1, 181)
        s.set(2, 1, 178)
        s.set(2, 2, 179)
        CoolingCirculationEngine().step(s)
        ReactionEngine(MaterialRegistry.DEFAULT).step(s)
        assertEquals(180, s.materialAt(2, 2))
    }

    @Test fun adjacentWaterKeepsUraniumCooledAndResetsOverheatProgress() {
        val s = MaterialState(2, 1)
        s.set(0, 0, 121)
        s.set(1, 0, 3)
        val engine = ReactionEngine(MaterialRegistry.DEFAULT)
        repeat(350) { engine.step(s) }
        assertEquals(121, s.materialAt(0, 0))
        assertEquals(3, s.materialAt(1, 0))
        assertEquals(0, s.ages[0])
    }

    @Test fun uraniumMeltsAfterFiveSecondsWithoutCooling() {
        val s = MaterialState(3, 3); s.set(1, 1, 121)
        val engine = ReactionEngine(MaterialRegistry.DEFAULT)
        repeat(99) { engine.step(s) }
        assertEquals(121, s.materialAt(1, 1))
        engine.step(s)
        assertEquals(179, s.materialAt(1, 1))
    }

    @Test fun waterResetsUraniumOverheatCountdown() {
        val s = MaterialState(2, 1); s.set(0, 0, 121); s.set(1, 0, 3)
        val engine = ReactionEngine(MaterialRegistry.DEFAULT)
        repeat(350) { engine.step(s) }
        assertEquals(121, s.materialAt(0, 0))
        assertEquals(0, s.ages[0])
    }

    @Test fun moltenUraniumEmitsParticlesInsteadOfClearingTimedRings() {
        val s = MaterialState(15, 15)
        for (y in 0 until 15) for (x in 0 until 15) s.set(x, y, 1)
        s.set(7, 7, 179)
        s.ages[s.index(7, 7)] = 99
        val engine = ReactionEngine(MaterialRegistry.DEFAULT, random = Random(7))

        engine.step(s)
        assertEquals(179, s.materialAt(7, 7))
        repeat(2) { engine.step(s) }

        assertTrue((0 until s.size).any { s.materialIds[it] == 186 })
        assertTrue((0 until s.size).any { s.materialIds[it] == 1 })
    }

    @Test fun uraniumEventEmitsMovingDestructiveParticlesThatFadeOut() {
        val s = MaterialState(31, 31)
        for (y in 0 until 31) for (x in 0 until 31) s.set(x, y, 1)
        s.set(15, 15, 179)
        s.ages[s.index(15, 15)] = 99
        val engine = ReactionEngine(MaterialRegistry.DEFAULT, random = Random(23))

        engine.step(s)
        assertTrue((0 until s.size).any { s.materialIds[it] == 186 })

        repeat(8) { engine.step(s) }
        assertTrue((0 until s.size).any { s.materialIds[it] == 186 })
        assertTrue((0 until s.size).any { s.materialIds[it] == 0 })

        repeat(420) { engine.step(s) }
        assertTrue((0 until s.size).none { s.materialIds[it] == 186 })
        assertEquals(0, s.materialAt(15, 15))
    }


    @Test fun uraniumParticleLivesFiveSecondsAtDefaultSimulationRate() {
        val s = MaterialState(3, 3)
        s.set(1, 1, 186)
        val engine = ReactionEngine(MaterialRegistry.DEFAULT)
        repeat(100) { engine.step(s) }
        assertTrue((0 until s.size).any { s.materialIds[it] == 186 })
        repeat(2) { engine.step(s) }
        assertTrue((0 until s.size).none { s.materialIds[it] == 186 })
    }

    @Test fun hydrostaticPressureRaisesWaterInAConnectedRiser() {
        val s = MaterialState(7, 8)
        // Outer walls and floor.
        for (y in 1..6) {
            s.set(0, y, 1)
            s.set(6, y, 1)
        }
        for (x in 0..6) s.set(x, 7, 1)
        // Divider has a bottom connection; the right-hand riser is narrow.
        for (y in 1..6) {
            s.set(5, y, 1)
        }
        for (y in 1..5) s.set(3, y, 1)
        // Left reservoir and the connecting bottom channel.
        for (y in 3..6) {
            s.set(1, y, 3)
            s.set(2, y, 3)
        }
        s.set(3, 6, 3)
        s.set(4, 6, 3)

        val waterBefore = s.materialIds.count { it == 3 }
        val pressure = HydrostaticPressureEngine()
        repeat(3) { pressure.step(s) }
        assertEquals(3, s.materialAt(4, 4))
        assertEquals(3, s.materialAt(4, 5))
        assertEquals(waterBefore, s.materialIds.count { it == 3 })
    }

    @Test fun waterSolidifiesMoltenUranium() {
        val s = MaterialState(2, 1); s.set(0, 0, 179); s.set(1, 0, 3)
        ReactionEngine(MaterialRegistry.DEFAULT).step(s)
        assertEquals(180, s.materialAt(0, 0))
    }

    @Test fun boilingWaterTransitionsToSteamAfterAHeatHold() {
        val s = MaterialState(2, 2); s.set(0, 0, 3, 120f)
        val engine = ReactionEngine(MaterialRegistry.DEFAULT)
        repeat(4) { engine.step(s) }
        assertEquals(3, s.materialAt(0, 0))
        engine.step(s)
        assertEquals(4, s.materialAt(0, 0))
        assertEquals(100f, s.temperatures[0])
    }

    @Test fun warmSurfaceWaterEvaporatesGradually() {
        val s = MaterialState(3, 3)
        s.set(1, 1, 3, 60f)
        val engine = ReactionEngine(MaterialRegistry.DEFAULT)
        repeat(99) { engine.step(s) }
        assertEquals(3, s.materialAt(1, 1))
        engine.step(s)
        assertEquals(4, s.materialAt(1, 1))
    }

    @Test fun enclosedWarmWaterDoesNotEvaporateAsIfItWereExposed() {
        val s = MaterialState(3, 3)
        for (y in 0 until 3) for (x in 0 until 3) s.set(x, y, 1, 20f)
        s.set(1, 1, 3, 80f)
        val engine = ReactionEngine(MaterialRegistry.DEFAULT)
        repeat(200) { engine.step(s) }
        assertEquals(3, s.materialAt(1, 1))
    }

    @Test fun steamCondensesOnColdMaterialSurface() {
        val s = MaterialState(3, 3)
        s.set(1, 1, 4, 80f)
        s.set(1, 0, 1, 5f)
        ReactionEngine(MaterialRegistry.DEFAULT).step(s)
        assertEquals(3, s.materialAt(1, 1))
    }

    @Test fun reactionPassProcessesMaterialInDistantActiveChunk() {
        val s = MaterialState(48, 48)
        s.set(35, 33, 3, 120f)
        val engine = ReactionEngine(MaterialRegistry.DEFAULT)
        repeat(5) { engine.step(s) }
        assertEquals(4, s.materialAt(35, 33))
    }

    @Test fun waterFreezesAndIceMelts() {
        val engine = ReactionEngine(MaterialRegistry.DEFAULT)
        val s = MaterialState(2, 2)
        s.set(0, 0, 3, -5f); engine.step(s)
        assertEquals(55, s.materialAt(0, 0))
        s.set(0, 0, 55, 5f); engine.step(s)
        assertEquals(3, s.materialAt(0, 0))
    }

    @Test fun miscibleLiquidsBlendIntoOneResult() {
        val s = MaterialState(2, 1)
        s.set(0, 0, 3, 20f); s.set(1, 0, 37, 40f)
        MaterialMixingEngine(MaterialRegistry.DEFAULT).step(s)
        assertEquals(37, s.materialAt(0, 0))
        assertEquals(37, s.materialAt(1, 0))
        assertTrue(s.temperatures[0] > 20f && s.temperatures[0] < 40f)
    }

    @Test fun flammableMaterialIgnitesNearFire() {
        val s = MaterialState(3, 1)
        s.set(0, 0, 6); s.set(1, 0, 5)
        ReactionEngine(MaterialRegistry.DEFAULT).step(s)
        assertEquals(5, s.materialAt(1, 0))
        assertTrue(s.temperatures[1] > 20f)
    }

    @Test fun paintedFireActsAsAHeatSource() {
        val s = MaterialState(3, 1)
        s.set(0, 0, 6)
        s.set(1, 0, 1, 20f)
        ReactionEngine(MaterialRegistry.DEFAULT).step(s)
        assertTrue(s.temperatures[0] >= 800f)
        assertTrue(s.temperatures[1] > 20f)
    }

    @Test fun fireDiesIntoSmokeButNeverCreatesAshByItself() {
        val s = MaterialState(3, 3)
        s.set(1, 1, 6)
        val engine = ReactionEngine(MaterialRegistry.DEFAULT)
        repeat(60) { engine.step(s) }
        assertEquals(88, s.materialAt(1, 1))
        assertTrue((0 until s.size).any { s.materialIds[it] == 88 })
        assertTrue((0 until s.size).none { s.materialIds[it] == 8 })
    }

    @Test fun woodPassesThroughCharBeforeAsh() {
        val s = MaterialState(5, 5)
        s.set(2, 2, 5, 900f)
        val engine = ReactionEngine(MaterialRegistry.DEFAULT, random = Random(4))
        repeat(34) { engine.step(s) }
        assertEquals(28, s.materialAt(2, 2)) // charcoal stage
        repeat(100) { engine.step(s) }
        assertEquals(8, s.materialAt(2, 2)) // final ash residue
        assertTrue(s.temperatures[s.index(2, 2)] > 20f)
    }

    @Test fun gaseousFuelBurnsAwayWithoutAsh() {
        val s = MaterialState(3, 3)
        s.set(1, 1, 136, 900f) // methane
        val engine = ReactionEngine(MaterialRegistry.DEFAULT, random = Random(9))
        repeat(35) { engine.step(s) }
        assertEquals(0, s.materialAt(1, 1))
        assertTrue((0 until s.size).none { s.materialIds[it] == 8 })
    }

    @Test fun plasticDoesNotTurnIntoSmokeBeforeItsCombustionProfileRuns() {
        val s = MaterialState(3, 3)
        s.set(1, 1, 64, 900f)
        val engine = ReactionEngine(MaterialRegistry.DEFAULT, random = Random(2))
        repeat(90) { engine.step(s) }
        assertEquals(0, s.materialAt(1, 1))
    }

    @Test fun fireHeatsFuelBeforeItIsConsumed() {
        val s = MaterialState(3, 1)
        s.set(0, 0, 6)
        s.set(1, 0, 5)
        val engine = ReactionEngine(MaterialRegistry.DEFAULT)
        repeat(4) { engine.step(s) }
        assertEquals(5, s.materialAt(1, 0))
        assertTrue(s.temperatures[1] > 20f)
    }

    @Test fun oilIsMarkedAsCombustible() {
        val oil = MaterialRegistry.DEFAULT.require(31)
        assertTrue(oil.flammable)
        assertTrue(oil.ignitionTemperature.isFinite())
    }

    @Test fun waterExtinguishesAdjacentFireIntoSteamAndSmoke() {
        val s = MaterialState(2, 1)
        s.set(0, 0, 6)
        s.set(1, 0, 3, 20f)
        ReactionEngine(MaterialRegistry.DEFAULT).step(s)
        assertEquals(88, s.materialAt(0, 0))
        assertEquals(4, s.materialAt(1, 0))
        assertTrue(s.temperatures[1] >= 100f)
    }

    @Test fun acidAndAlkaliNeutralizeIntoWarmWater() {
        val s = MaterialState(2, 1)
        s.set(0, 0, 129); s.set(1, 0, 130)
        ReactionEngine(MaterialRegistry.DEFAULT).step(s)
        assertEquals(3, s.materialAt(0, 0))
        assertEquals(3, s.materialAt(1, 0))
        assertTrue(s.temperatures[0] >= 45f)
    }

    @Test fun lavaAndWaterProduceSteamAndSolidifiedLava() {
        val s = MaterialState(2, 1)
        s.set(0, 0, 32, 900f); s.set(1, 0, 3, 20f)
        ReactionEngine(MaterialRegistry.DEFAULT).step(s)
        assertEquals(66, s.materialAt(0, 0))
        assertEquals(4, s.materialAt(1, 0))
    }

    @Test fun waterDissolvesSaltAndSugarAndMakesMudWithSoil() {
        val engine = ReactionEngine(MaterialRegistry.DEFAULT)
        val saltWater = MaterialState(2, 1)
        saltWater.set(0, 0, 3); saltWater.set(1, 0, 10)
        engine.step(saltWater)
        assertEquals(39, saltWater.materialAt(0, 0))
        assertEquals(39, saltWater.materialAt(1, 0))

        val sugarWater = MaterialState(2, 1)
        sugarWater.set(0, 0, 3); sugarWater.set(1, 0, 11)
        engine.step(sugarWater)
        assertEquals(44, sugarWater.materialAt(0, 0))
        assertEquals(44, sugarWater.materialAt(1, 0))

        val wetSoil = MaterialState(2, 1)
        wetSoil.set(0, 0, 3); wetSoil.set(1, 0, 14)
        engine.step(wetSoil)
        assertEquals(53, wetSoil.materialAt(0, 0))
        assertEquals(53, wetSoil.materialAt(1, 0))
    }

    @Test fun heatedGlassMeltsAndCoolsBackToSolid() {
        val s = MaterialState(1, 1)
        val engine = ReactionEngine(MaterialRegistry.DEFAULT)
        s.set(0, 0, 56, 1450f)
        engine.step(s)
        assertEquals(50, s.materialAt(0, 0))
        s.temperatures[0] = 800f
        engine.step(s)
        assertEquals(56, s.materialAt(0, 0))
    }

    @Test fun metalsHaveDifferentMeltingThresholds() {
        val engine = ReactionEngine(MaterialRegistry.DEFAULT)
        val s = MaterialState(2, 1)
        s.set(0, 0, 81, 700f) // aluminium
        s.set(1, 0, 57, 700f) // steel
        engine.step(s)
        assertEquals(165, s.materialAt(0, 0))
        assertEquals(57, s.materialAt(1, 0))
    }

    @Test fun snowBlockMeltsIntoWater() {
        val s = MaterialState(1, 1)
        s.set(0, 0, 71, 2f)
        ReactionEngine(MaterialRegistry.DEFAULT).step(s)
        assertEquals(3, s.materialAt(0, 0))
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

    @Test fun denseCarbonDioxideSettles() {
        val s = MaterialState(3, 4)
        s.set(1, 1, 135)
        PhysicsEngine(MaterialRegistry.DEFAULT, Random(3)).step(s)
        assertTrue((0 until 3).any { x -> s.materialAt(x, 2) == 135 })
    }


    @Test fun placementOnlyReplacesSolidWithSolid() {
        val registry = MaterialRegistry.DEFAULT
        assertTrue(PlacementRules.canPlace(1, 5, registry))
        assertTrue(PlacementRules.canPlace(3, 0, registry))
        assertTrue(PlacementRules.canPlace(0, 1, registry))
        assertTrue(!PlacementRules.canPlace(3, 1, registry))
        assertTrue(!PlacementRules.canPlace(1, 3, registry))
        assertTrue(!PlacementRules.canPlace(2, 3, registry))
    }

    @Test fun waterDisplacesSmokeInsteadOfBeingBlocked() {
        val s = MaterialState(1, 2)
        s.set(0, 0, 3)
        s.set(0, 1, 88)
        PhysicsEngine(MaterialRegistry.DEFAULT, Random(2)).step(s)
        assertEquals(88, s.materialAt(0, 0))
        assertEquals(3, s.materialAt(0, 1))
    }

    @Test fun powderCanFallThroughGas() {
        val s = MaterialState(1, 2)
        s.set(0, 0, 2)
        s.set(0, 1, 88)
        PhysicsEngine(MaterialRegistry.DEFAULT, Random(2)).step(s)
        assertEquals(88, s.materialAt(0, 0))
        assertEquals(2, s.materialAt(0, 1))
    }


    @Test fun lighterOilRisesAboveWaterWhenLayersAreInverted() {
        val s = MaterialState(3, 4)
        for (y in 1..3) { s.set(0, y, 1); s.set(2, y, 1) }
        for (x in 0..2) s.set(x, 3, 1)
        s.set(1, 1, 3)   // water, density 1.0
        s.set(1, 2, 31)  // oil, density 0.91
        val engine = PhysicsEngine(MaterialRegistry.DEFAULT, Random(9))
        repeat(8) { engine.step(s) }
        assertEquals(31, s.materialAt(1, 1))
        assertEquals(3, s.materialAt(1, 2))
    }

    @Test fun lowViscosityWaterSpreadsLaterallyFasterThanThickResin() {
        fun spread(materialId: Int): Int {
            val s = MaterialState(15, 5)
            for (x in 0 until 15) s.set(x, 3, 1)
            s.set(7, 2, materialId)
            val engine = PhysicsEngine(MaterialRegistry.DEFAULT, Random(41))
            repeat(12) { engine.step(s) }
            val occupied = (0 until s.size).filter { s.materialIds[it] == materialId }
            return if (occupied.isEmpty()) 0 else
                occupied.maxOf { it % s.width } - occupied.minOf { it % s.width }
        }
        assertTrue(spread(3) >= spread(47))
    }

    @Test fun lightGasCanRiseThroughLiquid() {
        val water = MaterialDefinition(
            id = 3, name = "Water", phase = MaterialPhase.LIQUID,
            density = 1f, movementSpeed = 0f
        )
        val steam = MaterialDefinition(
            id = 4, name = "Steam", phase = MaterialPhase.GAS,
            density = 0.001f, movementSpeed = 1f
        )
        val registry = MaterialRegistry(listOf(water, steam))
        val s = MaterialState(1, 3)
        s.set(0, 1, 3)
        s.set(0, 2, 4)
        PhysicsEngine(registry, Random(1)).step(s)
        assertEquals(4, s.materialAt(0, 1))
        assertEquals(3, s.materialAt(0, 2))
    }

    @Test fun industrialConstructionMaterialsAreRegistered() {
        val registry = MaterialRegistry.DEFAULT
        assertEquals(14, IndustrialMaterialCatalog.definitions.size)
        assertTrue((171..178).all { registry[it]?.phase == MaterialPhase.SOLID })
        assertEquals("Насос охлаждения", registry.require(181).name)
    }


    @Test fun activeChunksTrackPaintedCellsAndPruneEmptyRegions() {
        val s = MaterialState(40, 40)
        assertEquals(0, s.activeChunkCount)
        s.set(1, 1, 2)
        s.set(20, 20, 3)
        assertEquals(2, s.activeChunkCount)
        s.set(1, 1, 0)
        assertEquals(2, s.activeChunkCount) // stale chunks are pruned periodically
        s.rebuildActiveChunks()
        assertEquals(1, s.activeChunkCount)
    }

    @Test fun fallingParticleActivatesChunkAcrossBoundary() {
        val s = MaterialState(32, 32)
        s.set(15, 15, 2)
        PhysicsEngine(MaterialRegistry.DEFAULT, Random(1)).step(s)
        assertEquals(2, s.materialAt(15, 16))
        assertEquals(2, s.activeChunkCount)
    }

    @Test fun decodedSceneRebuildsItsActiveChunkIndex() {
        val source = MaterialState(40, 40)
        source.set(20, 20, 2)
        val decoded = FsboxCodec.decode(FsboxCodec.encode(source), 2_000)
        assertEquals(1, decoded.activeChunkCount)
        assertTrue(decoded.isChunkActive(1, 1))
    }

    @Test fun heatTransfersAcrossActiveChunkBoundary() {
        val s = MaterialState(17, 1)
        s.set(15, 0, 1, 100f)
        s.set(16, 0, 1, 20f)
        ThermalEngine(MaterialRegistry.DEFAULT).step(s)
        assertTrue(s.temperatures[15] < 100f)
        assertTrue(s.temperatures[16] > 20f)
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
