package dev.thebox.core

class MaterialState(val width: Int, val height: Int, maxCells: Int = 200_000) {
    val size: Int
    val materialIds: IntArray
    val temperatures: FloatArray
    val ages: IntArray

    init {
        require(width > 0 && height > 0 && maxCells > 0)
        val count = width.toLong() * height
        require(count <= maxCells) { "Grid exceeds cell limit ($maxCells)" }
        size = count.toInt()
        materialIds = IntArray(size)
        temperatures = FloatArray(size) { 20f }
        ages = IntArray(size)
    }

    fun index(x: Int, y: Int): Int {
        require(x in 0 until width && y in 0 until height)
        return y * width + x
    }

    fun materialAt(x: Int, y: Int): Int = materialIds[index(x, y)]

    fun set(x: Int, y: Int, materialId: Int, temperature: Float = 20f) {
        require(materialId >= 0 && temperature.isFinite())
        val i = index(x, y)
        materialIds[i] = materialId
        temperatures[i] = temperature
        ages[i] = 0
    }

    fun copyFromCentered(source: MaterialState) {
        require(source.width <= width && source.height <= height) {
            "Scene ${source.width}×${source.height} exceeds target ${width}×${height}"
        }
        clear()
        val offsetX = (width - source.width) / 2
        val offsetY = (height - source.height) / 2
        for (y in 0 until source.height) {
            for (x in 0 until source.width) {
                val from = y * source.width + x
                val to = (y + offsetY) * width + (x + offsetX)
                materialIds[to] = source.materialIds[from]
                temperatures[to] = source.temperatures[from]
                ages[to] = source.ages[from]
            }
        }
    }

    fun clear() {
        materialIds.fill(0)
        temperatures.fill(20f)
        ages.fill(0)
    }

    fun swap(a: Int, b: Int) {
        require(a in 0 until size && b in 0 until size)
        val id = materialIds[a]; materialIds[a] = materialIds[b]; materialIds[b] = id
        val t = temperatures[a]; temperatures[a] = temperatures[b]; temperatures[b] = t
        val age = ages[a]; ages[a] = ages[b]; ages[b] = age
    }
}
