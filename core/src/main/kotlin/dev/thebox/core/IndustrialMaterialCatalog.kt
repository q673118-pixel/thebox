package dev.thebox.core

/**
 * Additional general-purpose industrial construction materials.
 * These are ordinary building-material entries; the sandbox does not model
 * nuclear fuel processing, criticality, or radioactive-material handling.
 */
object IndustrialMaterialCatalog {
    val definitions = listOf(
        MaterialDefinition(171, "Железобетон", MaterialPhase.SOLID, 2.50f,
            color = 0xFF777B82.toInt(), heatCapacity = 0.88f, conductivity = 0.34f),
        MaterialDefinition(172, "Нержавеющая сталь", MaterialPhase.SOLID, 8.00f,
            color = 0xFFADB6BF.toInt(), heatCapacity = 0.50f, conductivity = 0.48f),
        MaterialDefinition(173, "Медный кабель", MaterialPhase.SOLID, 8.96f,
            color = 0xFFB96F45.toInt(), heatCapacity = 0.39f, conductivity = 0.92f),
        MaterialDefinition(174, "Никелевый сплав", MaterialPhase.SOLID, 8.40f,
            color = 0xFF858E98.toInt(), heatCapacity = 0.46f, conductivity = 0.52f),
        MaterialDefinition(175, "Минеральная вата", MaterialPhase.SOLID, 0.12f,
            color = 0xFFB8A98D.toInt(), heatCapacity = 0.84f, conductivity = 0.035f),
        MaterialDefinition(176, "Огнеупорная керамика", MaterialPhase.SOLID, 2.70f,
            color = 0xFFB66F50.toInt(), heatCapacity = 0.82f, conductivity = 0.18f),
        MaterialDefinition(177, "Промышленное стекло", MaterialPhase.SOLID, 2.50f,
            color = 0xFF9ABBCB.toInt(), heatCapacity = 0.84f, conductivity = 0.62f),
        MaterialDefinition(178, "Труба", MaterialPhase.SOLID, 7.80f,
            color = 0xFF788A9A.toInt(), heatCapacity = 0.50f, conductivity = 0.44f),
        MaterialDefinition(181, "Насос охлаждения", MaterialPhase.SOLID, 7.20f,
            color = 0xFF3C86A8.toInt(), heatCapacity = 0.62f, conductivity = 0.38f),
        MaterialDefinition(182, "Парогенератор", MaterialPhase.SOLID, 7.60f,
            color = 0xFFB8794C.toInt(), heatCapacity = 0.72f, conductivity = 0.42f),
        MaterialDefinition(183, "Турбина", MaterialPhase.SOLID, 6.90f,
            color = 0xFF8998A8.toInt(), heatCapacity = 0.58f, conductivity = 0.36f),
        MaterialDefinition(184, "Генератор", MaterialPhase.SOLID, 7.10f,
            color = 0xFF4D9E85.toInt(), heatCapacity = 0.64f, conductivity = 0.40f),
        MaterialDefinition(185, "Конденсатор", MaterialPhase.SOLID, 7.30f,
            color = 0xFF5B9CB8.toInt(), heatCapacity = 0.76f, conductivity = 0.44f),
        MaterialDefinition(186, "Энергетическая частица", MaterialPhase.ENERGY, 0.001f,
            color = 0xFFFFC75A.toInt(), heatCapacity = 0.1f, conductivity = 0.01f)
    )
}
