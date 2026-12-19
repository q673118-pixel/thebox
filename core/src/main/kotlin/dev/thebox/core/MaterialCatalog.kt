package dev.thebox.core

object MaterialCatalog {
    private fun m(
        id: Int, name: String, phase: MaterialPhase, density: Float, color: Long,
        heat: Float = 1f, conductivity: Float = 0.1f, viscosity: Float = 0.5f,
        ignition: Float = Float.POSITIVE_INFINITY, flammable: Boolean = false,
        movementSpeed: Float? = null
    ) = MaterialDefinition(id, name, phase, density, heat, conductivity, ignition, flammable,
        color.toInt(), viscosity, movementSpeed ?: when (phase) {
            MaterialPhase.LIQUID -> (0.995f - viscosity * 0.24f).coerceIn(0.42f, 0.995f)
            else -> when (phase) {
                MaterialPhase.POWDER -> (0.96f - density * 0.055f).coerceIn(0.55f, 0.96f)
                MaterialPhase.GAS -> (0.98f - density * 24f).coerceIn(0.35f, 0.99f)
                else -> 0f
            }
        })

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
        // Bulk densities are relative to water; thermal values are tuned game parameters.
        val powderDensity = floatArrayOf(
            1.75f, 0.42f, 0.12f, 1.20f, 0.85f, 0.55f, 0.08f, 1.25f,
            1.35f, 0.72f, 2.07f, 3.10f, 3.35f, 1.20f, 2.50f, 1.65f,
            1.10f, 1.44f, 0.82f, 0.55f, 0.24f, 0.68f, 1.05f, 2.90f
        )
        val powderHeat = floatArrayOf(
            0.84f, 0.75f, 0.80f, 2.10f, 1.25f, 1.35f, 0.90f, 1.10f,
            0.92f, 0.71f, 0.71f, 0.45f, 0.39f, 0.13f, 0.84f, 0.80f,
            0.95f, 0.75f, 1.30f, 1.60f, 1.70f, 0.71f, 0.65f, 0.50f
        )
        powders.forEachIndexed { i, n ->
            val ignition = when (n) {
                "Опилки" -> 280f
                "Семена" -> 300f
                "Древесный уголь", "Уголь" -> 340f
                "Сера" -> 230f
                else -> Float.POSITIVE_INFINITY
            }
            add(m(7 + i, n, MaterialPhase.POWDER, powderDensity[i], powderColors[i],
                heat = powderHeat[i], conductivity = if (n == "Железный порошок" || n == "Медный порошок") 0.42f else 0.035f + (i % 3) * 0.012f,
                ignition = ignition, flammable = ignition.isFinite()))
        }

        // 25 liquids
        add(m(3, "Вода", MaterialPhase.LIQUID, 1f, 0xFF238DFF, heat = 4.18f, conductivity = 0.6f, viscosity = 0.10f, movementSpeed = 1f))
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
        val liquidDensity = floatArrayOf(
            0.91f, 2.80f, 1.02f, 0.98f, 1.42f, 1.03f, 1.04f, 1.05f,
            1.08f, 1.12f, 1.10f, 1.01f, 1.18f, 1.32f, 1.01f, 0.90f,
            1.12f, 1.00f, 1.04f, 2.50f, 1.00f, 1.08f, 1.15f, 1.02f
        )
        val liquidViscosity = floatArrayOf(
            0.30f, 0.82f, 0.24f, 0.20f, 0.92f, 0.42f, 0.38f, 0.34f,
            0.25f, 0.56f, 0.88f, 0.72f, 0.62f, 0.90f, 0.18f, 0.86f,
            0.94f, 0.28f, 0.22f, 0.98f, 0.82f, 0.52f, 0.78f, 0.20f
        )
        val liquidHeat = floatArrayOf(
            1.97f, 0.84f, 3.80f, 3.90f, 2.50f, 3.90f, 3.70f, 2.00f,
            3.30f, 1.10f, 3.80f, 2.00f, 2.20f, 2.40f, 3.80f, 2.10f,
            1.70f, 3.90f, 3.90f, 0.84f, 3.80f, 2.40f, 3.60f, 3.50f
        )
        liquids.forEachIndexed { i, n ->
            val ignition = when (n) {
                "Масло" -> 260f
                "Мягкий воск" -> 210f
                "Смола" -> 280f
                else -> Float.POSITIVE_INFINITY
            }
            add(m(31 + i, n, MaterialPhase.LIQUID, liquidDensity[i], liquidColors[i],
                heat = liquidHeat[i], conductivity = when (n) {
                    "Лава", "Текучее стекло" -> 0.72f
                    "Масло", "Смола" -> 0.08f
                    else -> 0.16f + (i % 4) * 0.045f
                }, viscosity = liquidViscosity[i], ignition = ignition, flammable = ignition.isFinite()))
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
        val solidDensity = floatArrayOf(
            0.92f, 2.50f, 7.85f, 8.96f, 7.87f, 19.32f, 1.90f, 2.40f,
            1.10f, 0.95f, 2.30f, 2.60f, 3.00f, 2.20f, 2.70f, 2.75f,
            0.55f, 1.40f, 0.30f, 0.70f, 0.80f, 1.85f, 2.70f, 3.51f,
            4.50f, 8.00f, 2.70f, 0.35f, 0.65f, 0.45f, 0.30f, 2.65f, 2.20f
        )
        val solidConductivity = floatArrayOf(
            0.55f, 0.80f, 0.92f, 0.95f, 0.92f, 0.72f, 0.45f, 0.70f,
            0.16f, 0.12f, 0.40f, 0.65f, 0.72f, 0.35f, 0.62f, 0.68f,
            0.12f, 0.24f, 0.08f, 0.06f, 0.05f, 0.18f, 0.20f, 0.75f,
            0.88f, 0.78f, 0.85f, 0.04f, 0.16f, 0.10f, 0.06f, 0.65f, 0.48f
        )
        solids.forEachIndexed { i, n ->
            val ignition = when (n) {
                "Картон", "Бумага" -> 230f
                "Ткань", "Листья", "Мох" -> 250f
                "Кора" -> 270f
                "Резина", "Пластик" -> 320f
                "Угольный блок" -> 340f
                else -> Float.POSITIVE_INFINITY
            }
            add(m(55 + i, n, MaterialPhase.SOLID, solidDensity[i], solidColors[i],
                heat = if (n == "Лёд") 2.1f else if (n == "Стекло" || n == "Керамика") 0.84f else 0.46f + (i % 4) * 0.16f,
                conductivity = solidConductivity[i], ignition = ignition, flammable = ignition.isFinite()))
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
        val gasDensity = floatArrayOf(
            0.00120f, 0.00125f, 0.00075f, 0.00100f, 0.00115f, 0.00110f,
            0.00105f, 0.00100f, 0.00110f, 0.00130f, 0.00118f, 0.00112f,
            0.00105f, 0.00120f, 0.00115f, 0.00108f, 0.00080f, 0.00100f, 0.00135f
        )
        gases.forEachIndexed { i, n ->
            add(m(88 + i, n, MaterialPhase.GAS, gasDensity[i], gasColors[i],
                heat = if (n.contains("Арктический") || n.contains("Холодный")) 1.02f else 1.0f,
                conductivity = 0.012f + (i % 3) * 0.003f))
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

        // 50 additional materials (IDs 121..170). Properties are game-simulation parameters.
        add(m(121, "Уран", MaterialPhase.SOLID, 19.1f, 0xFF8DAD45, heat = 0.12f, conductivity = 0.28f))
        add(m(179, "Ядерный расплав", MaterialPhase.LIQUID, 8.5f, 0xFFFFC84A, heat = 0.18f, conductivity = 0.35f, viscosity = 0.72f))
        add(m(180, "Застывший уран", MaterialPhase.SOLID, 18.0f, 0xFFB9A77A, heat = 0.16f, conductivity = 0.25f))
        add(m(122, "Плутоний", MaterialPhase.SOLID, 19.8f, 0xFF7C9B3D, heat = 0.13f, conductivity = 0.25f))
        add(m(123, "Радий", MaterialPhase.SOLID, 5.5f, 0xFFB8D66A, heat = 0.14f, conductivity = 0.18f))
        add(m(124, "Торий", MaterialPhase.SOLID, 11.7f, 0xFF9DAA55, heat = 0.13f, conductivity = 0.2f))
        add(m(125, "Ртуть", MaterialPhase.LIQUID, 13.5f, 0xFFB7C0CA, heat = 0.14f, conductivity = 0.42f, viscosity = 0.12f))
        add(m(126, "Нефть", MaterialPhase.LIQUID, 0.82f, 0xFF342B26, heat = 1.8f, conductivity = 0.08f, viscosity = 0.42f, ignition = 250f, flammable = true))
        add(m(127, "Бензин", MaterialPhase.LIQUID, 0.74f, 0xFFD6B94D, heat = 2.1f, conductivity = 0.07f, viscosity = 0.08f, ignition = 230f, flammable = true))
        add(m(128, "Спирт", MaterialPhase.LIQUID, 0.79f, 0xFFB8DCEB, heat = 2.4f, conductivity = 0.12f, viscosity = 0.1f, ignition = 260f, flammable = true))
        add(m(129, "Кислота", MaterialPhase.LIQUID, 1.2f, 0xFFB9E64A, heat = 2.8f, conductivity = 0.2f, viscosity = 0.16f))
        add(m(130, "Щёлочь", MaterialPhase.LIQUID, 1.1f, 0xFF70C9B4, heat = 3f, conductivity = 0.18f, viscosity = 0.18f))
        add(m(131, "Аммиак", MaterialPhase.GAS, 0.0008f, 0xFFC8D6DF, conductivity = 0.02f))
        add(m(132, "Хлор", MaterialPhase.GAS, 0.003f, 0xFFC4D84A, conductivity = 0.018f))
        add(m(133, "Водород", MaterialPhase.GAS, 0.00009f, 0xFFE6F3FF, conductivity = 0.025f))
        add(m(134, "Кислород", MaterialPhase.GAS, 0.0013f, 0xFF9CCBFF, conductivity = 0.025f))
        add(m(135, "Углекислый газ", MaterialPhase.GAS, 0.0018f, 0xFF9BA5B0, conductivity = 0.016f))
        add(m(136, "Метан", MaterialPhase.GAS, 0.0007f, 0xFFB6C3B5, conductivity = 0.018f, ignition = 300f, flammable = true))
        add(m(137, "Пропан", MaterialPhase.GAS, 0.0018f, 0xFFB8B5A8, conductivity = 0.02f, ignition = 290f, flammable = true))
        add(m(138, "Гелий", MaterialPhase.GAS, 0.00018f, 0xFFFFD9A8, conductivity = 0.04f))
        add(m(139, "Азот", MaterialPhase.GAS, 0.0012f, 0xFFB8C7DB, conductivity = 0.018f))
        add(m(140, "Озон", MaterialPhase.GAS, 0.002f, 0xFF8D9BEA, conductivity = 0.02f))
        add(m(141, "Литий", MaterialPhase.SOLID, 0.53f, 0xFFB9BBC2, conductivity = 0.84f))
        add(m(142, "Натрий", MaterialPhase.SOLID, 0.97f, 0xFFC7C9CF, conductivity = 0.9f))
        add(m(143, "Калий", MaterialPhase.SOLID, 0.86f, 0xFFC2C4CA, conductivity = 0.7f))
        add(m(144, "Цинк", MaterialPhase.SOLID, 7.1f, 0xFF9EA8B4, conductivity = 0.3f))
        add(m(145, "Свинец", MaterialPhase.SOLID, 11.3f, 0xFF68727F, conductivity = 0.22f))
        add(m(146, "Никель", MaterialPhase.SOLID, 8.9f, 0xFF9FA6A8, conductivity = 0.45f))
        add(m(147, "Олово", MaterialPhase.SOLID, 7.3f, 0xFFB8C1C7, conductivity = 0.32f))
        add(m(148, "Бронза", MaterialPhase.SOLID, 8.8f, 0xFFB17A4B, conductivity = 0.24f))
        add(m(149, "Латунь", MaterialPhase.SOLID, 8.4f, 0xFFD0AA55, conductivity = 0.26f))
        add(m(150, "Графит", MaterialPhase.SOLID, 2.2f, 0xFF343941, conductivity = 0.65f))
        add(m(151, "Кокс", MaterialPhase.POWDER, 0.8f, 0xFF28272B, ignition = 310f, flammable = true))
        add(m(152, "Пороховой пепел", MaterialPhase.POWDER, 0.5f, 0xFF77716D))
        add(m(153, "Известняк", MaterialPhase.POWDER, 1.4f, 0xFFD6D0C2))
        add(m(154, "Тальк", MaterialPhase.POWDER, 0.7f, 0xFFE2DED8))
        add(m(155, "Пищевая сода", MaterialPhase.POWDER, 1.1f, 0xFFE7E5DC))
        add(m(156, "Сухой лёд", MaterialPhase.SOLID, 1.5f, 0xFFD7E2E9))
        add(m(157, "Парафин", MaterialPhase.SOLID, 0.9f, 0xFFE5D8B8, ignition = 220f, flammable = true))
        add(m(158, "Воск", MaterialPhase.SOLID, 0.95f, 0xFFE9D29B, ignition = 210f, flammable = true))
        add(m(159, "Кожа", MaterialPhase.SOLID, 0.9f, 0xFF956B50, ignition = 280f, flammable = true))
        add(m(160, "Шерсть", MaterialPhase.SOLID, 0.35f, 0xFFD8D0C3, ignition = 250f, flammable = true))
        add(m(161, "Бамбук", MaterialPhase.SOLID, 0.6f, 0xFF8CA65B, ignition = 260f, flammable = true))
        add(m(162, "Бумажная масса", MaterialPhase.POWDER, 0.45f, 0xFFC8B99E, ignition = 230f, flammable = true))
        add(m(163, "Пена", MaterialPhase.LIQUID, 0.08f, 0xFFDDEAF0, viscosity = 0.65f))
        add(m(164, "Морская вода", MaterialPhase.LIQUID, 1.03f, 0xFF287FC0, heat = 4f, conductivity = 0.55f, viscosity = 0.2f))
        add(m(165, "Расплавленный металл", MaterialPhase.LIQUID, 7.5f, 0xFFFF8748, heat = 0.5f, conductivity = 0.7f, viscosity = 0.7f))
        add(m(166, "Жидкий азот", MaterialPhase.LIQUID, 0.8f, 0xFF9EDBFF, heat = 2f, conductivity = 0.12f, viscosity = 0.08f))
        add(m(167, "Соляная взвесь", MaterialPhase.LIQUID, 1.15f, 0xFFB6C7D2, viscosity = 0.3f))
        add(m(168, "Токсичный туман", MaterialPhase.GAS, 0.0015f, 0xFF9CBF65, conductivity = 0.012f))
        add(m(169, "Инертный газ", MaterialPhase.GAS, 0.0011f, 0xFFC1C8D2, conductivity = 0.01f))
        add(m(170, "Искусственный дым", MaterialPhase.GAS, 0.001f, 0xFF858B99, conductivity = 0.01f))

    }

    init { check(definitions.size == 172) { "Expected 172 materials, got ${definitions.size}" } }
}
