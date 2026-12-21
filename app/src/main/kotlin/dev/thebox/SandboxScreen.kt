package dev.thebox

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.key
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import android.widget.Toast
import java.io.File
import dev.thebox.core.FsboxCodec
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.thebox.core.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicLong

private const val MAX_SCENE_CELLS = 500_000

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SandboxScreen(restoreAutosave: Boolean = true) {
    val context = LocalContext.current
    var state by remember {
        mutableStateOf(
            if (restoreAutosave) runCatching {
                FsboxCodec.decode(File(context.filesDir, "autosave.fsbox").readBytes(), MAX_SCENE_CELLS)
            }.getOrElse { MaterialState(144, 224, MAX_SCENE_CELLS) }
            else MaterialState(144, 224, MAX_SCENE_CELLS)
        )
    }
    val lock = remember { Any() }
    val revision = remember { AtomicLong(0L) }
    val surfaceViewRef = remember { mutableStateOf<SandboxSurfaceView?>(null) }
    val rustHandle = remember(state) {
        val handle = RustEngine.nativeCreateWorld(state.width, state.height)
        check(handle != 0L) { "Не удалось создать Rust world" }
        check(RustEngine.nativeReplaceState(handle, state.materialIds, state.temperatures, state.ages) == 1) {
            RustEngine.nativeDestroyWorld(handle)
            "Не удалось передать сцену в Rust"
        }
        handle
    }
    DisposableEffect(rustHandle) {
        onDispose {
            surfaceViewRef.value?.setNativePixels(null)
            RustEngine.nativeDestroyWorld(rustHandle)
        }
    }
    val registry = remember { MaterialRegistry.DEFAULT }
    var selected by remember { mutableIntStateOf(2) }
    var playing by remember { mutableStateOf(true) }
    var brush by remember { mutableIntStateOf(4) }
    var speed by remember { mutableIntStateOf(1) }
    var timeScale by remember { mutableFloatStateOf(1f) }
    var tool by remember { mutableStateOf(PaintTool.BRUSH) }
    var showMaterials by remember { mutableStateOf(false) }
    var showMenu by remember { mutableStateOf(false) }
    var showSaveProject by remember { mutableStateOf(false) }
    var showProjects by remember { mutableStateOf(false) }
    var showCanvasSettings by remember { mutableStateOf(false) }
    var canvasWidthInput by remember { mutableStateOf(state.width.toString()) }
    var canvasHeightInput by remember { mutableStateOf(state.height.toString()) }
    var projectName by remember { mutableStateOf("Моя сцена") }
    val projectFiles = remember { mutableStateListOf<File>() }
    val scope = rememberCoroutineScope()
    var search by remember { mutableStateOf("") }
    var phaseFilter by remember { mutableStateOf<MaterialPhase?>(null) }
    var palettePhase by remember { mutableStateOf<MaterialPhase?>(null) }
    var specialFilter by remember { mutableStateOf<String?>(null) }
    val lifecycleOwner = LocalLifecycleOwner.current
    var foreground by remember { mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) }
    val allMaterials = remember(registry) { registry.all() }
    val selectedMaterial = registry[selected] ?: registry.require(2)

    fun loadIntoCurrent(loaded: MaterialState) {
        state = loaded
        playing = false
        revision.incrementAndGet()
    }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) runCatching {
            val bytes = synchronized(lock) { FsboxCodec.encode(state) }
            context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                ?: error("Не удалось открыть файл")
            Toast.makeText(context, "Сцена экспортирована", Toast.LENGTH_SHORT).show()
        }.onFailure { Toast.makeText(context, "Ошибка экспорта: ${it.message}", Toast.LENGTH_LONG).show() }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: error("Не удалось прочитать файл")
                    FsboxCodec.decode(bytes, MAX_SCENE_CELLS)
                }
            }.onSuccess { loaded ->
                loadIntoCurrent(loaded)
                Toast.makeText(context, "Сцена импортирована: ${loaded.width}×${loaded.height}",
                    Toast.LENGTH_SHORT).show()
            }.onFailure {
                Toast.makeText(context, "Ошибка импорта: ${it.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    val visibleMaterials = remember(allMaterials, search, phaseFilter, specialFilter) {
        allMaterials.filter {
            val specialMatch = when (specialFilter) {
                "Химия" -> it.id in 125..140 || it.id == 151 || it.id == 155
                "Радиоактивные" -> it.id in 121..124
                "Промышленные" -> it.id in 171..178 || it.id == 181
                else -> true
            }
            specialMatch && (phaseFilter == null || it.phase == phaseFilter) &&
                (search.isBlank() || it.name.contains(search, ignoreCase = true))
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START, Lifecycle.Event.ON_RESUME -> foreground = true
                Lifecycle.Event.ON_STOP, Lifecycle.Event.ON_PAUSE -> foreground = false
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }


    LaunchedEffect(foreground, state) {
        suspend fun persistScene() {
            withContext(Dispatchers.IO) {
                val bytes = synchronized(lock) { FsboxCodec.encode(state) }
                File(context.filesDir, "autosave.fsbox").writeBytes(bytes)
            }
        }
        if (!foreground) {
            runCatching { persistScene() }
        } else {
            while (true) {
                delay(5_000)
                runCatching { persistScene() }
            }
        }
    }

    LaunchedEffect(playing, speed, timeScale, foreground, state) {
        var nextTick = System.nanoTime()
        var simulationStep = 0
        while (playing && foreground) {
            val now = System.nanoTime()
            if (now >= nextTick) {
                val stateChanged = withContext(Dispatchers.Default) {
                    synchronized(lock) {
                        val versionBefore = state.mutationVersion
                        check(RustEngine.nativeReplaceState(
                            rustHandle, state.materialIds, state.temperatures, state.ages
                        ) == 1) { "Rust world rejected state snapshot" }
                        repeat(speed) {
                            check(RustEngine.nativeStep(rustHandle) >= 0L) { "Rust simulation step failed" }
                            simulationStep++
                        }
                        val ids = checkNotNull(RustEngine.nativeSnapshotIds(rustHandle))
                        val temperatures = checkNotNull(RustEngine.nativeSnapshotTemperatures(rustHandle))
                        val ages = checkNotNull(RustEngine.nativeSnapshotAges(rustHandle))
                        System.arraycopy(ids, 0, state.materialIds, 0, state.size)
                        System.arraycopy(temperatures, 0, state.temperatures, 0, state.size)
                        System.arraycopy(ages, 0, state.ages, 0, state.size)
                        state.markDirty()
                        val rgba = RustEngine.nativeSnapshotRgba(rustHandle)
                        if (rgba != null) surfaceViewRef.value?.setNativePixels(rgba)
                        state.mutationVersion != versionBefore
                    }
                }
                if (stateChanged) revision.incrementAndGet()
                nextTick += (50_000_000.0 / timeScale.toDouble()).toLong().coerceAtLeast(1L)
                val afterStep = System.nanoTime()
                if (afterStep - nextTick > 200_000_000L) nextTick = afterStep
            } else {
                // Sleep until the next 20 Hz simulation tick instead of waking
                // the coroutine 250 times per second to poll a deadline.
                val waitMillis = ((nextTick - now) / 1_000_000L).coerceIn(1L, 50L)
                delay(waitMillis)
            }
        }
    }

    Column(Modifier.fillMaxSize().background(Color.Black)) {
        key(state) {
        AndroidView(
            factory = { viewContext -> SandboxSurfaceView(viewContext, state, registry, lock, revision).apply {
                surfaceViewRef.value = this
                setBrush(selected, brush, tool)
                setAnimating(playing && foreground)
            } },
            update = { surfaceViewRef.value = it; it.setBrush(selected, brush, tool); it.setAnimating(playing && foreground) },
            modifier = Modifier.weight(1f).fillMaxWidth()
        )
        }

        // Material dock: phase filters keep the full catalog reachable without
        // forcing the user to swipe through unrelated materials.
        Column(
            modifier = Modifier.fillMaxWidth().background(Color(0xFF151B25))
                .padding(top = 5.dp, bottom = 4.dp)
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("МАТЕРИАЛЫ", color = Color(0xFFE8EDF5), style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.weight(1f))
                Text("${allMaterials.size} · ${palettePhase?.let { phase -> allMaterials.count { it.phase == phase } } ?: "все"}",
                    color = Color(0xFF9BA8BA), style = MaterialTheme.typography.labelSmall)
            }
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                    .padding(horizontal = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                FilterChip(selected = palettePhase == null, onClick = { palettePhase = null }, label = { Text("Все") })
                FilterChip(selected = palettePhase == MaterialPhase.POWDER, onClick = { palettePhase = MaterialPhase.POWDER }, label = { Text("Порошки") })
                FilterChip(selected = palettePhase == MaterialPhase.LIQUID, onClick = { palettePhase = MaterialPhase.LIQUID }, label = { Text("Жидкости") })
                FilterChip(selected = palettePhase == MaterialPhase.SOLID, onClick = { palettePhase = MaterialPhase.SOLID }, label = { Text("Твёрдые") })
                FilterChip(selected = palettePhase == MaterialPhase.GAS, onClick = { palettePhase = MaterialPhase.GAS }, label = { Text("Газы") })
                FilterChip(selected = palettePhase == MaterialPhase.ENERGY, onClick = { palettePhase = MaterialPhase.ENERGY }, label = { Text("Энергия") })
            }
            val paletteMaterials = if (palettePhase == null) allMaterials else allMaterials.filter { it.phase == palettePhase }
            LazyRow(
                modifier = Modifier.fillMaxWidth().height(80.dp),
                contentPadding = PaddingValues(horizontal = 5.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                items(paletteMaterials, key = { it.id }) { material ->
                    MaterialPaletteTile(
                        material = material,
                        selected = selected == material.id,
                        onClick = { selected = material.id; tool = PaintTool.BRUSH }
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().background(Color(0xFF242424)).padding(2.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SandboxToolTile("Пуск", if (playing) "Ⅱ" else "▶", false, Modifier.weight(1f), tileTint = Color(0xFF858585)) { playing = !playing }
            SandboxToolTile("Шаг", "›", false, Modifier.weight(1f), tileTint = Color(0xFF858585)) {
                playing = false
                synchronized(lock) { physics.step(state); mixing.step(state); thermal.step(state); cooling.step(state); reactions.step(state) }
                revision.incrementAndGet()
            }
            SandboxToolTile("Кисть", "✎", tool == PaintTool.BRUSH, Modifier.weight(1f), tileTint = Color(0xFFB9C7CD)) { tool = PaintTool.BRUSH }
            SandboxToolTile("Ластик", "▱", tool == PaintTool.ERASER, Modifier.weight(1f), tileTint = Color(0xFFB9C7CD)) { tool = PaintTool.ERASER }
            SandboxToolTile("−", "−", false, Modifier.weight(0.7f), tileTint = Color(0xFF858585)) { brush = (brush - 1).coerceAtLeast(1) }
            SandboxToolTile("$brush", "●", false, Modifier.weight(1f), tileTint = Color(0xFFF2F2F2)) { brush = if (brush >= 14) 1 else brush + 1 }
            SandboxToolTile("+", "+", false, Modifier.weight(0.7f), tileTint = Color(0xFF858585)) { brush = (brush + 1).coerceAtMost(14) }
            Box(Modifier.weight(1f)) {
                SandboxToolTile("Меню", "⚙", false, Modifier.fillMaxWidth(), tileTint = Color(0xFF858585)) { showMenu = true }
                DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                    DropdownMenuItem(text = { Text("Размер холста / настройки") }, onClick = {
                        showMenu = false
                        canvasWidthInput = state.width.toString()
                        canvasHeightInput = state.height.toString()
                        showCanvasSettings = true
                    })
                    DropdownMenuItem(text = { Text("Новая сцена") }, onClick = {
                        showMenu = false; playing = false
                        synchronized(lock) { state.clear() }; revision.incrementAndGet()
                    })
                    DropdownMenuItem(text = { Text("Один шаг") }, onClick = {
                        showMenu = false; playing = false
                        synchronized(lock) { physics.step(state); mixing.step(state); thermal.step(state); cooling.step(state); reactions.step(state) }
                        revision.incrementAndGet()
                    })
                    DropdownMenuItem(text = { Text("Все материалы и поиск") }, onClick = { showMenu = false; showMaterials = true })
                    DropdownMenuItem(text = { Text("Импортировать .fsbox") }, onClick = { showMenu = false; importLauncher.launch(arrayOf("*/*")) })
                    DropdownMenuItem(text = { Text("Экспортировать .fsbox") }, onClick = { showMenu = false; exportLauncher.launch("TheBox-scene.fsbox") })
                    DropdownMenuItem(text = { Text("Сохранить проект") }, onClick = { showMenu = false; showSaveProject = true })
                    DropdownMenuItem(text = { Text("Мои проекты") }, onClick = {
                        showMenu = false; projectFiles.clear(); projectFiles.addAll(SceneProjectStore.list(context)); showProjects = true
                    })
                }
            }
        }
    }


    if (showCanvasSettings) {
        AlertDialog(
            onDismissRequest = { showCanvasSettings = false },
            title = { Text("Настройки сцены") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Задайте ширину и высоту в клетках. Будет создан новый пустой холст.",
                        style = MaterialTheme.typography.bodyMedium)
                    OutlinedTextField(
                        value = canvasWidthInput,
                        onValueChange = { canvasWidthInput = it.filter(Char::isDigit).take(5) },
                        label = { Text("Ширина") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = canvasHeightInput,
                        onValueChange = { canvasHeightInput = it.filter(Char::isDigit).take(5) },
                        label = { Text("Высота") },
                        singleLine = true
                    )
                    Text("Скорость времени: ${"%.2f".format(java.util.Locale.US, timeScale)}×",
                        style = MaterialTheme.typography.titleSmall)
                    Slider(
                        value = timeScale,
                        onValueChange = { timeScale = it },
                        valueRange = 0.25f..4f,
                        steps = 14
                    )
                    Text("0,25× — медленно · 1× — обычно · 4× — быстро",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall)
                    Text("Лимит: $MAX_SCENE_CELLS клеток суммарно.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val newWidth = canvasWidthInput.toIntOrNull()
                    val newHeight = canvasHeightInput.toIntOrNull()
                    val valid = newWidth != null && newHeight != null &&
                        newWidth in 1..4096 && newHeight in 1..4096 &&
                        newWidth.toLong() * newHeight.toLong() <= MAX_SCENE_CELLS
                    if (!valid) {
                        Toast.makeText(context,
                            "Недопустимый размер. Максимум $MAX_SCENE_CELLS клеток.",
                            Toast.LENGTH_LONG).show()
                    } else {
                        playing = false
                        state = MaterialState(newWidth!!, newHeight!!, MAX_SCENE_CELLS)
                        revision.incrementAndGet()
                        showCanvasSettings = false
                    }
                }) { Text("Создать холст") }
            },
            dismissButton = {
                TextButton(onClick = { showCanvasSettings = false }) { Text("Отмена") }
            }
        )
    }

    if (showSaveProject) {
        AlertDialog(
            onDismissRequest = { showSaveProject = false },
            title = { Text("Сохранить проект") },
            text = {
                OutlinedTextField(value = projectName, onValueChange = { projectName = it },
                    singleLine = true, label = { Text("Название") })
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        runCatching {
                            withContext(Dispatchers.IO) {
                                synchronized(lock) { SceneProjectStore.save(context, projectName, state) }
                            }
                        }.onSuccess {
                            showSaveProject = false
                            projectFiles.clear()
                            projectFiles.addAll(SceneProjectStore.list(context))
                            Toast.makeText(context, "Проект сохранён", Toast.LENGTH_SHORT).show()
                        }.onFailure {
                            Toast.makeText(context, it.message ?: "Ошибка сохранения", Toast.LENGTH_LONG).show()
                        }
                    }
                }) { Text("Сохранить") }
            },
            dismissButton = { TextButton(onClick = { showSaveProject = false }) { Text("Отмена") } }
        )
    }

    if (showProjects) {
        ModalBottomSheet(onDismissRequest = { showProjects = false },
            containerColor = Color(0xFF151B25), contentColor = Color.White) {
            Column(Modifier.fillMaxWidth().fillMaxHeight(0.72f).padding(16.dp)) {
                Text("Мои проекты", style = MaterialTheme.typography.titleLarge)
                if (projectFiles.isEmpty()) {
                    Text("Сохранённых проектов пока нет", color = Color(0xFF9AA6B8),
                        modifier = Modifier.padding(vertical = 24.dp))
                } else {
                    androidx.compose.foundation.lazy.LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(projectFiles.size) { index ->
                            val file = projectFiles[index]
                            Surface(color = Color(0xFF1B222E), shape = RoundedCornerShape(12.dp)) {
                                Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text(file.nameWithoutExtension, modifier = Modifier.weight(1f), color = Color.White)
                                    TextButton(onClick = {
                                        scope.launch {
                                            runCatching { withContext(Dispatchers.IO) { SceneProjectStore.load(file) } }
                                                .onSuccess { loaded ->
                                                    runCatching { loadIntoCurrent(loaded) }
                                                        .onSuccess { showProjects = false }
                                                        .onFailure { Toast.makeText(context, it.message ?: "Размер сцены не поддерживается", Toast.LENGTH_LONG).show() }
                                                }.onFailure {
                                                    Toast.makeText(context, it.message ?: "Ошибка загрузки", Toast.LENGTH_LONG).show()
                                                }
                                        }
                                    }) { Text("Открыть") }
                                    TextButton(onClick = {
                                        if (SceneProjectStore.delete(file)) projectFiles.remove(file)
                                    }) { Text("Удалить") }
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(20.dp))
            }
        }
    }

    if (showMaterials) {
        ModalBottomSheet(onDismissRequest = { showMaterials = false },
            containerColor = Color(0xFF151B25), contentColor = Color.White) {
            Column(Modifier.fillMaxWidth().fillMaxHeight(0.82f).padding(horizontal = 16.dp)) {
                Text("Материалы", style = MaterialTheme.typography.titleLarge)
                OutlinedTextField(value = search, onValueChange = { search = it },
                    modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                    placeholder = { Text("Найти материал") }, singleLine = true)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                    FilterChip(selected = specialFilter == null && phaseFilter == null, onClick = { specialFilter = null; phaseFilter = null }, label = { Text("Все") })
                    FilterChip(selected = specialFilter == "Химия", onClick = { specialFilter = if (specialFilter == "Химия") null else "Химия"; phaseFilter = null }, label = { Text("Химия") })
                    FilterChip(selected = specialFilter == "Радиоактивные", onClick = { specialFilter = if (specialFilter == "Радиоактивные") null else "Радиоактивные"; phaseFilter = null }, label = { Text("Радиоактивные") })
                    FilterChip(selected = specialFilter == "Промышленные", onClick = { specialFilter = if (specialFilter == "Промышленные") null else "Промышленные"; phaseFilter = null }, label = { Text("Промышленные") })
                    FilterChip(selected = phaseFilter == MaterialPhase.POWDER, onClick = { phaseFilter = MaterialPhase.POWDER }, label = { Text("Порошки") })
                    FilterChip(selected = phaseFilter == MaterialPhase.LIQUID, onClick = { phaseFilter = MaterialPhase.LIQUID }, label = { Text("Жидкости") })
                    FilterChip(selected = phaseFilter == MaterialPhase.SOLID, onClick = { phaseFilter = MaterialPhase.SOLID }, label = { Text("Твёрдые") })
                    FilterChip(selected = phaseFilter == MaterialPhase.GAS, onClick = { phaseFilter = MaterialPhase.GAS }, label = { Text("Газы") })
                }
                Text("${visibleMaterials.size} найдено", color = Color(0xFF8B93A4),
                    style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(vertical = 8.dp))
                androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
                    columns = androidx.compose.foundation.lazy.grid.GridCells.Adaptive(92.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp),
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    items(visibleMaterials.size) { index ->
                        val material = visibleMaterials[index]
                        Surface(
                            onClick = { selected = material.id; tool = PaintTool.BRUSH; showMaterials = false },
                            color = if (selected == material.id) Color(0xFF29364A) else Color(0xFF1B222E),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Column(Modifier.padding(9.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                MaterialIcon(material)
                                Spacer(Modifier.height(5.dp))
                                Text(material.name, color = Color.White, style = MaterialTheme.typography.labelMedium,
                                    maxLines = 2, minLines = 2)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}


@Composable
private fun MaterialPaletteTile(
    material: MaterialDefinition,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        modifier = Modifier.width(66.dp).height(76.dp),
        color = if (selected) Color(0xFF36566A) else Color(0xFFE7E7E7),
        shape = RoundedCornerShape(2.dp),
        border = androidx.compose.foundation.BorderStroke(
            if (selected) 2.dp else 1.dp,
            if (selected) Color(0xFF58D8FF) else Color(0xFF353535)
        )
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.fillMaxSize().padding(horizontal = 2.dp, vertical = 3.dp)
        ) {
            MaterialIcon(material)
            Text(
                material.name,
                color = if (selected) Color.White else Color(0xFF20252A),
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun MaterialIcon(material: MaterialDefinition) {
    val base = Color(material.color)
    Canvas(Modifier.size(39.dp)) {
        val w = size.width
        val h = size.height
        val cx = w * 0.5f
        val cy = h * 0.52f
        val dark = Color(0xFF17212B).copy(alpha = 0.30f)
        val shine = Color.White.copy(alpha = 0.55f)
        when (material.phase) {
            MaterialPhase.POWDER -> {
                drawCircle(base, radius = w * 0.27f, center = androidx.compose.ui.geometry.Offset(cx, cy))
                drawCircle(shine, radius = w * 0.08f, center = androidx.compose.ui.geometry.Offset(cx - w * 0.08f, cy - h * 0.09f))
                drawCircle(base.copy(alpha = 0.8f), radius = w * 0.07f, center = androidx.compose.ui.geometry.Offset(cx - w * 0.30f, cy + h * 0.18f))
                drawCircle(base.copy(alpha = 0.8f), radius = w * 0.06f, center = androidx.compose.ui.geometry.Offset(cx + w * 0.29f, cy + h * 0.12f))
            }
            MaterialPhase.LIQUID -> {
                val path = androidx.compose.ui.graphics.Path().apply {
                    moveTo(w * 0.18f, h * 0.38f)
                    cubicTo(w * 0.34f, h * 0.22f, w * 0.66f, h * 0.22f, w * 0.82f, h * 0.38f)
                    lineTo(w * 0.76f, h * 0.70f)
                    quadraticTo(cx, h * 0.88f, w * 0.24f, h * 0.70f)
                    close()
                }
                drawPath(path, dark)
                drawCircle(base, radius = w * 0.30f, center = androidx.compose.ui.geometry.Offset(cx, cy))
                drawOval(shine, topLeft = androidx.compose.ui.geometry.Offset(w * 0.31f, h * 0.30f), size = androidx.compose.ui.geometry.Size(w * 0.18f, h * 0.07f))
            }
            MaterialPhase.SOLID -> {
                val path = androidx.compose.ui.graphics.Path().apply {
                    moveTo(w * 0.18f, h * 0.72f)
                    lineTo(w * 0.27f, h * 0.30f)
                    lineTo(w * 0.53f, h * 0.14f)
                    lineTo(w * 0.83f, h * 0.34f)
                    lineTo(w * 0.78f, h * 0.76f)
                    lineTo(w * 0.43f, h * 0.88f)
                    close()
                }
                drawPath(path, dark)
                drawPath(path, base)
                drawLine(shine, androidx.compose.ui.geometry.Offset(w * 0.27f, h * 0.31f), androidx.compose.ui.geometry.Offset(w * 0.53f, h * 0.17f), strokeWidth = w * 0.07f)
                drawLine(base.copy(red = (base.red * 0.72f).coerceIn(0f,1f), green = (base.green * 0.72f).coerceIn(0f,1f), blue = (base.blue * 0.72f).coerceIn(0f,1f)),
                    androidx.compose.ui.geometry.Offset(w * 0.53f, h * 0.17f), androidx.compose.ui.geometry.Offset(w * 0.78f, h * 0.35f), strokeWidth = w * 0.08f)
            }
            MaterialPhase.GAS -> {
                drawCircle(base.copy(alpha = 0.35f), radius = w * 0.29f, center = androidx.compose.ui.geometry.Offset(w * 0.39f, h * 0.55f))
                drawCircle(base.copy(alpha = 0.65f), radius = w * 0.23f, center = androidx.compose.ui.geometry.Offset(w * 0.61f, h * 0.48f))
                drawCircle(shine, radius = w * 0.08f, center = androidx.compose.ui.geometry.Offset(w * 0.35f, h * 0.43f))
            }
            MaterialPhase.ENERGY -> {
                val path = androidx.compose.ui.graphics.Path().apply {
                    moveTo(cx, h * 0.08f); lineTo(w * 0.30f, h * 0.55f)
                    lineTo(w * 0.48f, h * 0.52f); lineTo(w * 0.40f, h * 0.91f)
                    lineTo(w * 0.75f, h * 0.39f); lineTo(w * 0.55f, h * 0.43f); close()
                }
                drawPath(path, base)
                drawPath(path, shine, style = androidx.compose.ui.graphics.drawscope.Stroke(width = w * 0.035f))
            }
        }
    }
}

@Composable
private fun SandboxToolTile(
    label: String,
    glyph: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    swatch: Color? = null,
    tileTint: Color = Color(0xFFF2F2F2),
    onClick: () -> Unit
) {
    val tileColor by animateColorAsState(
        targetValue = if (selected) Color(0xFF70D9F2) else tileTint,
        animationSpec = tween(durationMillis = 160),
        label = "toolTileColor"
    )
    val strokeColor by animateColorAsState(
        targetValue = Color(0xFF292929),
        animationSpec = tween(durationMillis = 160),
        label = "toolTileBorder"
    )
    Surface(
        onClick = onClick,
        modifier = modifier.height(62.dp),
        color = tileColor,
        contentColor = Color(0xFFF0F1F6),
        shape = RoundedCornerShape(0.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, strokeColor)
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.fillMaxSize().padding(horizontal = 2.dp)
        ) {
            Text(glyph, color = swatch ?: Color(0xFF20252A), style = MaterialTheme.typography.titleLarge)
            Text(label, color = Color(0xFF20252A), style = MaterialTheme.typography.labelSmall, maxLines = 1)
        }
    }
}
