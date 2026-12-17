package dev.thebox

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SandboxScreen(restoreAutosave: Boolean = true) {
    val context = LocalContext.current
    val width = 144
    val height = 224
    val state = remember {
        if (restoreAutosave) runCatching { FsboxCodec.decode(File(context.filesDir, "autosave.fsbox").readBytes(), 50_000) }
            .getOrElse { MaterialState(width, height, 50_000) }
        else MaterialState(width, height, 50_000)
    }
    val lock = remember { Any() }
    val revision = remember { AtomicLong(0L) }
    val registry = remember { MaterialRegistry.DEFAULT }
    val physics = remember { PhysicsEngine(registry) }
    val thermal = remember { ThermalEngine(registry) }
    val reactions = remember { ReactionEngine(registry) }
    val mixing = remember { MaterialMixingEngine(registry) }
    var selected by remember { mutableIntStateOf(2) }
    var playing by remember { mutableStateOf(true) }
    var brush by remember { mutableIntStateOf(4) }
    var speed by remember { mutableIntStateOf(1) }
    var tool by remember { mutableStateOf(PaintTool.BRUSH) }
    var showMaterials by remember { mutableStateOf(false) }
    var showMenu by remember { mutableStateOf(false) }
    var showSaveProject by remember { mutableStateOf(false) }
    var showProjects by remember { mutableStateOf(false) }
    var projectName by remember { mutableStateOf("Моя сцена") }
    val projectFiles = remember { mutableStateListOf<File>() }
    val scope = rememberCoroutineScope()
    var search by remember { mutableStateOf("") }
    var phaseFilter by remember { mutableStateOf<MaterialPhase?>(null) }
    var specialFilter by remember { mutableStateOf<String?>(null) }
    val lifecycleOwner = LocalLifecycleOwner.current
    var foreground by remember { mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) }
    val allMaterials = remember(registry) { registry.all() }
    val selectedMaterial = registry[selected] ?: registry.require(2)

    fun loadIntoCurrent(loaded: MaterialState) {
        state.copyFromCentered(loaded)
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
        if (uri != null) runCatching {
            val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: error("Не удалось прочитать файл")
            val loaded = FsboxCodec.decode(bytes, 50_000)
            loadIntoCurrent(loaded)
            Toast.makeText(context, "Сцена импортирована", Toast.LENGTH_SHORT).show()
        }.onFailure { Toast.makeText(context, "Ошибка импорта: ${it.message}", Toast.LENGTH_LONG).show() }
    }

    val visibleMaterials = remember(allMaterials, search, phaseFilter, specialFilter) {
        allMaterials.filter {
            val specialMatch = when (specialFilter) {
                "Химия" -> it.id in 125..140 || it.id == 151 || it.id == 155
                "Радиоактивные" -> it.id in 121..124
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


    LaunchedEffect(foreground) {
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

    LaunchedEffect(playing, speed, foreground) {
        var nextTick = System.nanoTime()
        var simulationStep = 0
        while (playing && foreground) {
            val now = System.nanoTime()
            if (now >= nextTick) {
                withContext(Dispatchers.Default) {
                    synchronized(lock) {
                        repeat(speed) {
                            physics.step(state)
                            if (simulationStep % 3 == 0) mixing.step(state)
                            if (simulationStep % 4 == 0) thermal.step(state)
                            reactions.step(state)
                            simulationStep++
                        }
                    }
                }
                revision.incrementAndGet()
                nextTick += 50_000_000L
                if (now - nextTick > 200_000_000L) nextTick = now
            }
            delay(4)
        }
    }

    Column(Modifier.fillMaxSize().background(Color(0xFF0B0D12)).padding(horizontal = 10.dp, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.weight(1f)) {
                Text("TheBox", style = MaterialTheme.typography.titleLarge, color = Color(0xFFF2F3F7))
                Text("${state.width} × ${state.height}  ·  ${if (playing) "СИМУЛЯЦИЯ" else "ПАУЗА"}",
                    style = MaterialTheme.typography.labelSmall, color = Color(0xFF8B93A4))
            }
            FilledTonalButton(onClick = { playing = !playing }, contentPadding = PaddingValues(horizontal = 13.dp, vertical = 7.dp)) {
                Text(if (playing && foreground) "Ⅱ" else "▶")
            }
            Spacer(Modifier.width(6.dp))
            OutlinedButton(onClick = { showMenu = true }, contentPadding = PaddingValues(horizontal = 13.dp, vertical = 7.dp)) {
                Text("⋮")
            }
            DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                DropdownMenuItem(text = { Text("Один шаг") }, onClick = {
                    showMenu = false
                    playing = false
                    synchronized(lock) { physics.step(state); mixing.step(state); thermal.step(state); reactions.step(state) }
                    revision.incrementAndGet()
                })
                DropdownMenuItem(text = { Text("Очистить поле") }, onClick = {
                    showMenu = false
                    synchronized(lock) { state.clear() }
                    revision.incrementAndGet()
                })
                DropdownMenuItem(text = { Text("Импортировать .fsbox") }, onClick = {
                    showMenu = false
                    importLauncher.launch(arrayOf("*/*"))
                })
                DropdownMenuItem(text = { Text("Экспортировать .fsbox") }, onClick = {
                    showMenu = false
                    exportLauncher.launch("TheBox-scene.fsbox")
                })
                DropdownMenuItem(text = { Text("Сохранить проект") }, onClick = { showMenu = false; showSaveProject = true })
                DropdownMenuItem(text = { Text("Мои проекты") }, onClick = {
                    showMenu = false
                    projectFiles.clear()
                    projectFiles.addAll(SceneProjectStore.list(context))
                    showProjects = true
                })
            }
        }

        Spacer(Modifier.height(7.dp))
        Surface(
            Modifier.weight(1f).fillMaxWidth(),
            color = Color(0xFF111722),
            shape = RoundedCornerShape(16.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF283344))
        ) {
            AndroidView(
                factory = { viewContext -> SandboxSurfaceView(viewContext, state, registry, lock, revision).apply {
                    setBrush(selected, brush, tool)
                    setAnimating(playing && foreground)
                } },
                update = { it.setBrush(selected, brush, tool); it.setAnimating(playing && foreground) },
                modifier = Modifier.fillMaxSize().padding(3.dp)
            )
        }

        Spacer(Modifier.height(6.dp))
        Column(verticalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.fillMaxWidth()) {
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.fillMaxWidth()) {
                SandboxToolTile("Материалы", "▦", showMaterials, Modifier.weight(1f)) { showMaterials = true }
                SandboxToolTile(if (playing) "Пауза" else "Пуск", if (playing) "Ⅱ" else "▶", false, Modifier.weight(1f)) { playing = !playing }
                SandboxToolTile("Шаг", "›", false, Modifier.weight(1f)) {
                    playing = false
                    synchronized(lock) { physics.step(state); mixing.step(state); thermal.step(state); reactions.step(state) }
                    revision.incrementAndGet()
                }
                SandboxToolTile("Очистить", "⌫", false, Modifier.weight(1f)) {
                    playing = false
                    synchronized(lock) { state.clear() }
                    revision.incrementAndGet()
                }
                SandboxToolTile("Импорт", "⇩", false, Modifier.weight(1f)) { importLauncher.launch(arrayOf("*/*")) }
                SandboxToolTile("Экспорт", "⇧", false, Modifier.weight(1f)) { exportLauncher.launch("TheBox-scene.fsbox") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.fillMaxWidth()) {
                listOf(2 to "Песок", 3 to "Вода", 1 to "Камень", 6 to "Огонь", 55 to "Лёд", 88 to "Дым").forEach { (id, label) ->
                    val material = registry[id]
                    SandboxToolTile(label, "●", selected == id, Modifier.weight(1f),
                        swatch = material?.color?.let { Color(it) }) {
                        selected = id
                        tool = PaintTool.BRUSH
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.fillMaxWidth()) {
                SandboxToolTile("Кисть", "✎", tool == PaintTool.BRUSH, Modifier.weight(1f)) { tool = PaintTool.BRUSH }
                SandboxToolTile("Ластик", "⌁", tool == PaintTool.ERASER, Modifier.weight(1f)) { tool = PaintTool.ERASER }
                SandboxToolTile("−", "−", false, Modifier.weight(0.7f)) { brush = (brush - 1).coerceAtLeast(1) }
                SandboxToolTile("Размер $brush", "●", false, Modifier.weight(1.4f)) { brush = if (brush >= 14) 1 else brush + 1 }
                SandboxToolTile("+", "+", false, Modifier.weight(0.7f)) { brush = (brush + 1).coerceAtMost(14) }
                SandboxToolTile("Проекты", "▤", false, Modifier.weight(1f)) {
                    projectFiles.clear()
                    projectFiles.addAll(SceneProjectStore.list(context))
                    showProjects = true
                }
            }
        }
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
                                Box(Modifier.size(28.dp).background(Color(material.color), RoundedCornerShape(8.dp)))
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
private fun SandboxToolTile(
    label: String,
    glyph: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    swatch: Color? = null,
    onClick: () -> Unit
) {
    val tileColor by animateColorAsState(
        targetValue = if (selected) Color(0xFF39445D) else Color(0xFF1B222E),
        animationSpec = tween(durationMillis = 160),
        label = "toolTileColor"
    )
    val strokeColor by animateColorAsState(
        targetValue = if (selected) Color(0xFF9B8CFF) else Color(0xFF303746),
        animationSpec = tween(durationMillis = 160),
        label = "toolTileBorder"
    )
    Surface(
        onClick = onClick,
        modifier = modifier.height(54.dp),
        color = tileColor,
        contentColor = Color(0xFFF0F1F6),
        shape = RoundedCornerShape(9.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, strokeColor)
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.fillMaxSize().padding(horizontal = 2.dp)
        ) {
            Text(glyph, color = swatch ?: Color(0xFFE7E8EF), style = MaterialTheme.typography.titleMedium)
            Text(label, color = Color(0xFFCFD3DE), style = MaterialTheme.typography.labelSmall, maxLines = 1)
        }
    }
}
