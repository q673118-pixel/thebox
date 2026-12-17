package dev.thebox.core

object MaterialCatalog {
    private fun m(
        id: Int, name: String, phase: MaterialPhase, density: Float, color: Long,
        heat: Float = 1f, conductivity: Float = 0.1f, viscosity: Float = 0.5f,
        ignition: Float = Float.POSITIVE_INFINITY, flammable: Boolean = false
    ) = MaterialDefinition(id, name, phase, density, heat, conductivity, ignition, flammable, color.toInt(), viscosity)

    val definitions: List<MaterialDefinition> = buildList {
        // 25 powders
        add(m(2, "Песок", MaterialPhase.POWDER, 1.6f, 0xFFFFC15A))
        val powders = listOf(
            "Гравий", "Пепел", "Снег", "Соль", "Сахар", "Мука", "Пыль", "Почва",
            "Глина", "Уголь", "Сера", "Железный порошок", "Медный порошок", "Золотая пыль",
            "Стеклянная крошка", "Галька", "Мел", "Цемент", "Рис", "Семена",
            "Опилки", "Древесный уголь", "Кристаллическая пыль", "Метеоритная крошка"
        )
        val powderColors = longArrayOf(
            0xFF858B9B,0xFF777783,0xFFE4F0FF,0xFFF3F0E6,0xFFFFF5D6,0xFFE8DCC4,
            0xFF77716B,0xFF76543A,0xFF9C7657,0xFF33343A,0xFFD5D1A0,0xFF9B9EA5,
            0xFFB66D45,0xFFFFD45C,0xFFB7C4D2,0xFF777B84,0xFFE5E1D7,0xFF9D9B91,
            0xFFF4E6C4,0xFF8C9D52,0xFFB77B4C,0xFF333039,0xFF9E8DCC,0xFF9B8792
        )
        powders.forEachIndexed { i, n ->
            val flammable = n in setOf("Опилки", "Семена", "Древесный уголь")
            add(m(7 + i, n, MaterialPhase.POWDER, 0.7f + (i % 6) * 0.35f, powderColors[i],
                conductivity = 0.04f + (i % 4) * 0.02f, ignition = if (flammable) 280f else Float.POSITIVE_INFINITY, flammable = flammable))
        }

        // 25 liquids
        add(m(3, "Вода", MaterialPhase.LIQUID, 1f, 0xFF238DFF, heat = 4.18f, conductivity = 0.6f, viscosity = 0.18f))
        val liquids = listOf(
            "Масло", "Лава", "Светящийся гель", "Лунная роса", "Мёд", "Молоко", "Сок", "Чернила",
            "Рассол", "Жидкий кристалл", "Слизь", "Морозный эликсир", "Краска", "Сироп",
            "Мыльный раствор", "Мягкий воск", "Смола", "Кофе", "Газировка",
            "Текучее стекло", "Криогель", "Эссенция", "Болотная жижа", "Светящаяся жидкость"
        )
        val liquidColors = longArrayOf(
            0xFFB98B35,0xFFFF5A18,0xFF9BE34A,0xFFB9C5CF,0xFFFFC85A,0xFFE8E5D8,
            0xFFED5A42,0xFF373B86,0xFF8CAFC4,0xFF9BA8B5,0xFF6ACB9B,0xFF9BE8FF,
            0xFFCE5C9B,0xFFFFA53A,0xFF8BD9D0,0xFFFFD18B,0xFF5C473B,0xFF6B4836,
            0xFF8CDAF4,0xFFFF8D4F,0xFFB6F3FF,0xFF9A76E8,0xFF586C40,0xFF6CF5D0
        )
        liquids.forEachIndexed { i, n ->
            val viscosity = when (n) {
                "Мёд", "Сироп", "Смола", "Текучее стекло" -> 0.88f
                "Масло", "Краска", "Слизь" -> 0.48f
                else -> 0.22f + (i % 3) * 0.08f
            }
            add(m(31 + i, n, MaterialPhase.LIQUID, 0.65f + (i % 8) * 0.3f, liquidColors[i],
                heat = if (n == "Морозный эликсир") 2.0f else 2.5f, conductivity = 0.12f + (i % 5) * 0.08f, viscosity = viscosity))
        }

        // 35 solids; ids 1 and 5 retain stable meaning
        add(m(1, "Камень", MaterialPhase.SOLID, 2.6f, 0xFF858B9B, conductivity = 0.22f))
        add(m(5, "Дерево", MaterialPhase.SOLID, 0.7f, 0xFF9A623D, ignition = 300f, flammable = true))
        val solids = listOf(
            "Лёд", "Стекло", "Сталь", "Медь", "Железо", "Золото", "Кирпич", "Бетон",
            "Резина", "Пластик", "Керамика", "Обсидиан", "Базальт", "Песчаник", "Мрамор",
            "Гранит", "Снежный блок", "Угольный блок", "Губка", "Картон", "Бумага",
            "Кость", "Кристалл", "Алмаз", "Титан", "Тяжёлый сплав", "Алюминий", "Ткань",
            "Кора", "Листья", "Мох", "Кварц", "Глина обожжённая"
        )
        val solidColors = longArrayOf(
            0xFF9BDCF4,0xFFB8D5E8,0xFF8B929E,0xFFB66D45,0xFF737D89,0xFFFFD45C,
            0xFFB85C46,0xFF777A80,0xFF555C65,0xFFB5A1D5,0xFFE1D8C8,0xFF29263D,
            0xFF555A65,0xFFB78C65,0xFFD1C7BB,0xFF777E89,0xFFF0F6FF,0xFF353238,
            0xFFB8D8C7,0xFFBCA58A,0xFFE5D9C8,0xFFE4D6C4,0xFF8E75CC,0xFF75D9FF,
            0xFF7F8790,0xFF6D7078,0xFFB6C1CB,0xFFB9A4A1,0xFF76533C,0xFF6D9A50,
            0xFF527D55,0xFFE7E0D1,0xFFB86F4F
        )
        solids.forEachIndexed { i, n ->
            val flammable = n in setOf("Картон", "Бумага", "Ткань", "Кора", "Листья", "Мох")
            add(m(55 + i, n, MaterialPhase.SOLID, 0.6f + (i % 9) * 0.45f, solidColors[i],
                conductivity = 0.05f + (i % 5) * 0.12f, ignition = if (flammable) 240f else Float.POSITIVE_INFINITY, flammable = flammable))
        }

        // 20 gases
        add(m(4, "Пар", MaterialPhase.GAS, 0.001f, 0xFFB7C6E5, conductivity = 0.02f))
        val gases = listOf(
            "Дым", "Северный воздух", "Лунный газ", "Облачный газ", "Серебристый газ", "Голубой газ", "Неоновое облако",
            "Облако", "Туман", "Пыльное облако", "Сумеречный газ", "Арктический туман", "Мятный пар", "Цветной газ",
            "Искристый пар", "Холодный туман", "Пузырьки", "Эфир", "Пепельный дым"
        )
        val gasColors = longArrayOf(
            0xFF777783,0xFFB9D9F0,0xFFB5C3D1,0xFF9DA8B7,0xFFD9C8FF,0xFFB7E9FF,
            0xFF9D75FF,0xFFE5EAF2,0xFFC4D2E3,0xFF9A928B,0xFFB8C7A0,0xFFC6C9D4,
            0xFF9CC7C5,0xFFCC8BE8,0xFFFFC56B,0xFFB9EDFF,0xFF7ED9F4,0xFFB7A2E8,0xFF706A70
        )
        gases.forEachIndexed { i, n ->
            add(m(88 + i, n, MaterialPhase.GAS, 0.0005f + (i % 5) * 0.0008f, gasColors[i], conductivity = 0.01f))
        }

        // 15 energy/special cells
        add(m(6, "Огонь", MaterialPhase.ENERGY, 0f, 0xFFFF6338))
        val energy = listOf(
            "Плазма", "Искровой импульс", "Искра", "Звёздное сияние", "Световой импульс", "Тепло",
            "Холод", "Свет", "Тень", "Магнитное поле", "Энергетическая волна",
            "Вспышка", "Сияющий разряд", "Сияние"
        )
        val energyColors = longArrayOf(
            0xFFFF4BCE,0xFF69D9FF,0xFFFFE36E,0xFF9AFF76,0xFFFF3434,0xFFFF8B35,
            0xFF75D9FF,0xFFFFF4B8,0xFF77718E,0xFF8A9DFF,0xFFB48BFF,0xFFFFC66D,
            0xFF9BE8FF,0xFF7DFFD5
        )
        energy.forEachIndexed { i, n ->
            add(m(107 + i, n, MaterialPhase.ENERGY, 0f, energyColors[i], conductivity = 0f))
        }
    }

    init { check(definitions.size == 120) { "Expected 120 materials, got ${definitions.size}" } }
}
