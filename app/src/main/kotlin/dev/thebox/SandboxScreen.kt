package dev.thebox

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import dev.thebox.core.MaterialRegistry
import dev.thebox.core.MaterialPhase
import dev.thebox.core.MaterialMixingEngine
import dev.thebox.core.MaterialState
import dev.thebox.core.PhysicsEngine
import dev.thebox.core.ReactionEngine
import dev.thebox.core.ThermalEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SandboxScreen() {
    val width = 144
    val height = 224
    val state = remember { MaterialState(width, height, 50_000) }
    val lock = remember { Any() }
    val registry = remember { MaterialRegistry.DEFAULT }
    val physics = remember { PhysicsEngine(registry) }
    val thermal = remember { ThermalEngine(registry) }
    val reactions = remember { ReactionEngine(registry) }
    val mixing = remember { MaterialMixingEngine(registry) }
    val bitmap = remember { Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888) }
    val pixels = remember { IntArray(width * height) }
    var selected by remember { mutableIntStateOf(2) }
    var playing by remember { mutableStateOf(true) }
    var frame by remember { mutableIntStateOf(0) }
    var brush by remember { mutableIntStateOf(4) }
    var speed by remember { mutableFloatStateOf(1f) }
    var tool by remember { mutableStateOf("Кисть") }
    var showMaterials by remember { mutableStateOf(false) }
    var search by remember { mutableStateOf("") }
    var phaseFilter by remember { mutableStateOf<MaterialPhase?>(null) }
    val allMaterials = remember(registry) { registry.all() }
    val selectedMaterial = registry[selected] ?: registry.require(2)
    val visibleMaterials = allMaterials.filter { material ->
        (phaseFilter == null || material.phase == phaseFilter) &&
            (search.isBlank() || material.name.contains(search, ignoreCase = true))
    }

    LaunchedEffect(playing, speed) {
        while (true) {
            if (playing) {
                withContext(Dispatchers.Default) {
                    synchronized(lock) {
                        repeat(speed.toInt().coerceAtLeast(1)) {
                            physics.step(state)
                            mixing.step(state)
                            thermal.step(state)
                            reactions.step(state)
                        }
                    }
                }
                frame++
            }
            delay(50)
        }
    }

    Column(
        Modifier.fillMaxSize().background(Color(0xFF090A10)).padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.weight(1f)) {
                Text("THEBOX", style = MaterialTheme.typography.titleLarge, color = Color.White)
                Text("PHYSICS SANDBOX  •  0.1.0", style = MaterialTheme.typography.labelSmall, color = Color(0xFF85899A))
            }
            Text("${state.size / 1000}K CELLS", color = Color(0xFF8C91A5), style = MaterialTheme.typography.labelSmall)
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ControlButton(if (playing) "Ⅱ" else "▶", Modifier.weight(1f)) { playing = !playing }
            ControlButton("Шаг", Modifier.weight(1f)) {
                synchronized(lock) {
                    physics.step(state); mixing.step(state); thermal.step(state); reactions.step(state)
                }
                frame++
            }
            ControlButton("Очистить", Modifier.weight(1.4f)) {
                synchronized(lock) { state.clear() }
                frame++
            }
        }
        Spacer(Modifier.height(10.dp))
        BoxWithConstraints(
            Modifier.weight(1f).fillMaxWidth().background(Color(0xFF10131D), RoundedCornerShape(14.dp)).padding(6.dp),
            contentAlignment = androidx.compose.ui.Alignment.Center
        ) {
            Canvas(
                Modifier.fillMaxSize()
                    .pointerInput(selected, tool, brush) {
                        detectTapGestures { p ->
                            synchronized(lock) { paintAt(state, width, height, size.width.toFloat(), size.height.toFloat(), p, selected, brush, tool) }
                            frame++
                        }
                    }
                    .pointerInput(selected, tool, brush) {
                        detectDragGestures { change, _ ->
                            synchronized(lock) { paintAt(state, width, height, size.width.toFloat(), size.height.toFloat(), change.position, selected, brush, tool) }
                            frame++
                        }
                    }
            ) {
                @Suppress("UNUSED_VARIABLE") val drawRevision = frame
                synchronized(lock) {
                    for (i in pixels.indices) {
                        val id = state.materialIds[i]
                        pixels[i] = if (id == 0) 0xFF111522.toInt() else registry[id]?.color ?: 0xFFFFFFFF.toInt()
                    }
                }
                bitmap.setPixels(pixels, 0, width, 0, 0, width, height)
                drawIntoCanvas { canvas ->
                    val dst = android.graphics.RectF(0f, 0f, size.width, size.height)
                    canvas.nativeCanvas.drawBitmap(bitmap, null, dst, android.graphics.Paint().apply { isFilterBitmap = false })
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("ВЫБРАНО", color = Color(0xFF8E93A8), style = MaterialTheme.typography.labelSmall)
                Text(selectedMaterial.name, color = Color(selectedMaterial.color), style = MaterialTheme.typography.titleMedium)
            }
            FilledTonalButton(onClick = { showMaterials = true }) {
                Text("Все материалы · ${allMaterials.size}")
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = tool == "Кисть", onClick = { tool = "Кисть" }, label = { Text("Кисть") })
            FilterChip(selected = tool == "Ластик", onClick = { tool = "Ластик" }, label = { Text("Ластик") })
            Text("Размер", color = Color(0xFF9CA1B2), style = MaterialTheme.typography.labelSmall)
            Slider(value = brush.toFloat(), onValueChange = { brush = it.toInt().coerceIn(1, 14) }, valueRange = 1f..14f, modifier = Modifier.weight(1f))
        }
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text("Скорость", color = Color(0xFF9CA1B2), style = MaterialTheme.typography.labelSmall)
            Slider(value = speed, onValueChange = { speed = it }, valueRange = 1f..5f, steps = 3, modifier = Modifier.weight(1f))
            Text("${speed.toInt()}×", color = Color.White)
        }
        Text("Касайся поля, чтобы добавлять материал", color = Color(0xFF62697E), style = MaterialTheme.typography.labelSmall)
    }

    if (showMaterials) {
        ModalBottomSheet(
            onDismissRequest = { showMaterials = false },
            containerColor = Color(0xFF151722),
            contentColor = Color.White
        ) {
            Column(Modifier.fillMaxWidth().fillMaxHeight(0.82f).padding(horizontal = 16.dp)) {
                Text("Каталог материалов", style = MaterialTheme.typography.titleLarge)
                TextField(
                    value = search,
                    onValueChange = { search = it },
                    modifier = Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 8.dp),
                    placeholder = { Text("Поиск материала") },
                    singleLine = true
                )
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(selected = phaseFilter == null, onClick = { phaseFilter = null }, label = { Text("Все") })
                    FilterChip(selected = phaseFilter == MaterialPhase.POWDER, onClick = { phaseFilter = MaterialPhase.POWDER }, label = { Text("Сыпучие") })
                    FilterChip(selected = phaseFilter == MaterialPhase.LIQUID, onClick = { phaseFilter = MaterialPhase.LIQUID }, label = { Text("Жидкости") })
                    FilterChip(selected = phaseFilter == MaterialPhase.SOLID, onClick = { phaseFilter = MaterialPhase.SOLID }, label = { Text("Твёрдые") })
                    FilterChip(selected = phaseFilter == MaterialPhase.GAS, onClick = { phaseFilter = MaterialPhase.GAS }, label = { Text("Газы") })
                    FilterChip(selected = phaseFilter == MaterialPhase.ENERGY, onClick = { phaseFilter = MaterialPhase.ENERGY }, label = { Text("Энергия") })
                }
                Text("${visibleMaterials.size} материалов", color = Color(0xFF9CA1B2), style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(vertical = 8.dp))
                LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(visibleMaterials, key = { it.id }) { material ->
                        FilterChip(
                            selected = selected == material.id,
                            onClick = {
                                selected = material.id
                                tool = "Кисть"
                                showMaterials = false
                            },
                            label = { Text(material.name, maxLines = 1) },
                            leadingIcon = {
                                Box(Modifier.size(11.dp).background(Color(material.color), RoundedCornerShape(50)))
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
                Spacer(Modifier.height(20.dp))
            }
        }
    }
}

@Composable
private fun ControlButton(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    FilledTonalButton(onClick = onClick, modifier = modifier.height(44.dp), shape = RoundedCornerShape(12.dp)) {
        Text(label)
    }
}

private fun paintAt(
    state: MaterialState, width: Int, height: Int, viewW: Float, viewH: Float,
    p: Offset, material: Int, radius: Int, tool: String
) {
    val cx = (p.x / viewW * width).toInt().coerceIn(0, width - 1)
    val cy = (p.y / viewH * height).toInt().coerceIn(0, height - 1)
    val id = if (tool == "Ластик") 0 else material
    for (dy in -radius..radius) for (dx in -radius..radius) {
        if (dx * dx + dy * dy > radius * radius) continue
        val x = cx + dx; val y = cy + dy
        if (x in 0 until width && y in 0 until height) state.set(x, y, id)
    }
}
