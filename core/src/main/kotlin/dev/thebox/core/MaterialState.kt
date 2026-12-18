package dev.thebox.core

import kotlin.math.min

class MaterialState(val width: Int, val height: Int, maxCells: Int = 200_000) {
    val size: Int
    val materialIds: IntArray
    val temperatures: FloatArray
    val ages: IntArray

    // Sparse-world acceleration: simulation engines visit only chunks that
    // contain material. A periodic rebuild removes chunks that became empty.
    val chunkSize: Int = 16
    val chunkColumns: Int
    val chunkRows: Int
    private val activeChunkFlags: BooleanArray
    private val activeChunkIndices: IntArray
    private var activeCount = 0
    private var ticksSinceChunkRebuild = 0

    val activeChunkCount: Int get() = activeCount

    init {
        require(width > 0 && height > 0 && maxCells > 0)
        val count = width.toLong() * height
        require(count <= maxCells) { "Grid exceeds cell limit ($maxCells)" }
        size = count.toInt()
        materialIds = IntArray(size)
        temperatures = FloatArray(size) { 20f }
        ages = IntArray(size)
        chunkColumns = (width + chunkSize - 1) / chunkSize
        chunkRows = (height + chunkSize - 1) / chunkSize
        val chunkCount = chunkColumns * chunkRows
        activeChunkFlags = BooleanArray(chunkCount)
        activeChunkIndices = IntArray(chunkCount)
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
        markActive(i)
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
        rebuildActiveChunks()
    }

    fun clear() {
        materialIds.fill(0)
        temperatures.fill(20f)
        ages.fill(0)
        activeChunkFlags.fill(false)
        activeCount = 0
        ticksSinceChunkRebuild = 0
    }

    fun swap(a: Int, b: Int) {
        require(a in 0 until size && b in 0 until size)
        val id = materialIds[a]; materialIds[a] = materialIds[b]; materialIds[b] = id
        val t = temperatures[a]; temperatures[a] = temperatures[b]; temperatures[b] = t
        val age = ages[a]; ages[a] = ages[b]; ages[b] = age
        markActive(a)
        markActive(b)
    }

    fun markActive(index: Int) {
        if (index !in 0 until size) return
        val x = index % width
        val y = index / width
        val chunk = (y / chunkSize) * chunkColumns + x / chunkSize
        if (!activeChunkFlags[chunk]) {
            activeChunkFlags[chunk] = true
            // Keep the compact list in descending chunk order. Reaction and
            // thermal passes can traverse it without allocating or sorting.
            var insertAt = activeCount
            while (insertAt > 0 && activeChunkIndices[insertAt - 1] < chunk) {
                activeChunkIndices[insertAt] = activeChunkIndices[insertAt - 1]
                insertAt--
            }
            activeChunkIndices[insertAt] = chunk
            activeCount++
        }
    }

    fun isChunkActive(chunkX: Int, chunkY: Int): Boolean {
        if (chunkX !in 0 until chunkColumns || chunkY !in 0 until chunkRows) return false
        return activeChunkFlags[chunkY * chunkColumns + chunkX]
    }

    fun activeChunkIndexAt(position: Int): Int {
        require(position in 0 until activeCount)
        return activeChunkIndices[position]
    }

    fun chunkStartX(chunkIndex: Int): Int = (chunkIndex % chunkColumns) * chunkSize
    fun chunkEndX(chunkIndex: Int): Int = min(width, chunkStartX(chunkIndex) + chunkSize)
    fun chunkStartY(chunkIndex: Int): Int = (chunkIndex / chunkColumns) * chunkSize
    fun chunkEndY(chunkIndex: Int): Int = min(height, chunkStartY(chunkIndex) + chunkSize)

    /** Called once per simulation tick; stale empty chunks are pruned every 60 ticks. */
    fun beginPhysicsTick() {
        ticksSinceChunkRebuild++
        if (ticksSinceChunkRebuild >= 60) rebuildActiveChunks()
    }

    /** Rebuild after bulk loads or when periodic pruning is due. */
    fun rebuildActiveChunks() {
        activeChunkFlags.fill(false)
        activeCount = 0
        for (i in materialIds.indices) {
            if (materialIds[i] != 0) markActive(i)
        }
        ticksSinceChunkRebuild = 0
    }
}
