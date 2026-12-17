package dev.thebox

import androidx.compose.foundation.background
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
            require(loaded.width == state.width && loaded.height == state.height) {
                "Размер сцены должен быть ${state.width}×${state.height}"
            }
            synchronized(lock) {
                loaded.materialIds.copyInto(state.materialIds)
                loaded.temperatures.copyInto(state.temperatures)
                loaded.ages.copyInto(state.ages)
            }
            revision.incrementAndGet()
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

    Column(Modifier.fillMaxSize().background(Color(0xFF0B0D12)).padding(horizontal = 16.dp, vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.weight(1f)) {
                Text("TheBox", style = MaterialTheme.typography.headlineSmall, color = Color(0xFFF2F3F7))
                Text("PHYSICS SANDBOX", style = MaterialTheme.typography.labelSmall, color = Color(0xFF8B93A4))
            }
            Surface(color = Color(0xFF1A202B), shape = RoundedCornerShape(20.dp)) {
                Text("144 × 224", modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                    color = Color(0xFFB7C0D0), style = MaterialTheme.typography.labelMedium)
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            FilledTonalButton(onClick = { playing = !playing }, modifier = Modifier.weight(1f)) {
                Text(if (playing && foreground) "Ⅱ Пауза" else "▶ Старт")
            }
            OutlinedButton(onClick = {
                synchronized(lock) {
                    physics.step(state); mixing.step(state); thermal.step(state); reactions.step(state)
                }
                revision.incrementAndGet()
            }, modifier = Modifier.weight(1f)) { Text("Шаг") }
            OutlinedButton(onClick = { synchronized(lock) { state.clear() }; revision.incrementAndGet() },
                modifier = Modifier.weight(1f)) { Text("Очистить") }
        }
        Spacer(Modifier.height(12.dp))
        Surface(Modifier.weight(1f).fillMaxWidth(), color = Color(0xFF111722),
            shape = RoundedCornerShape(18.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF283344))) {
            AndroidView(
                factory = { viewContext -> SandboxSurfaceView(viewContext, state, registry, lock, revision).apply { setBrush(selected, brush, tool); setAnimating(playing && foreground) } },
                update = { it.setBrush(selected, brush, tool); it.setAnimating(playing && foreground) },
                modifier = Modifier.fillMaxSize().padding(5.dp)
            )
        }
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("МАТЕРИАЛ", style = MaterialTheme.typography.labelSmall, color = Color(0xFF8B93A4))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(12.dp).background(Color(selectedMaterial.color), RoundedCornerShape(4.dp)))
                    Spacer(Modifier.width(8.dp))
                    Text(selectedMaterial.name, color = Color(0xFFF0F2F7), style = MaterialTheme.typography.titleMedium)
                }
            }
            FilledTonalButton(onClick = { showMaterials = true }) { Text("Материалы · ${allMaterials.size}") }
        }
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(onClick = { exportLauncher.launch("TheBox-scene.fsbox") }, modifier = Modifier.weight(1f)) { Text("Экспорт .fsbox") }
            OutlinedButton(onClick = { importLauncher.launch(arrayOf("application/octet-stream", "application/*")) }, modifier = Modifier.weight(1f)) { Text("Импорт .fsbox") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            FilledTonalButton(onClick = { showSaveProject = true }, modifier = Modifier.weight(1f)) { Text("Сохранить проект") }
            OutlinedButton(onClick = { projectFiles.clear(); projectFiles.addAll(SceneProjectStore.list(context)); showProjects = true }, modifier = Modifier.weight(1f)) { Text("Мои проекты") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically) {
            FilterChip(selected = tool == PaintTool.BRUSH, onClick = { tool = PaintTool.BRUSH }, label = { Text("Кисть") })
            FilterChip(selected = tool == PaintTool.ERASER, onClick = { tool = PaintTool.ERASER }, label = { Text("Ластик") })
            Spacer(Modifier.weight(1f))
            Text("Размер: $brush", color = Color(0xFFB8C0CE), style = MaterialTheme.typography.labelMedium)
        }
        Slider(value = brush.toFloat(), onValueChange = { brush = it.toInt().coerceIn(1, 14) },
            valueRange = 1f..14f, modifier = Modifier.height(34.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Скорость", color = Color(0xFFB8C0CE), style = MaterialTheme.typography.labelMedium)
            Slider(value = speed.toFloat(), onValueChange = { speed = it.toInt().coerceIn(1, 5) },
                valueRange = 1f..5f, steps = 3, modifier = Modifier.weight(1f))
            Text("${speed}×", color = Color.White, style = MaterialTheme.typography.labelMedium)
        }
        Text("Два пальца — масштаб · один палец — рисование", color = Color(0xFF697487),
            style = MaterialTheme.typography.labelSmall)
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
                                                    if (loaded.width == state.width && loaded.height == state.height) {
                                                        synchronized(lock) {
                                                            loaded.materialIds.copyInto(state.materialIds)
                                                            loaded.temperatures.copyInto(state.temperatures)
                                                            loaded.ages.copyInto(state.ages)
                                                        }
                                                        revision.incrementAndGet()
                                                        showProjects = false
                                                    } else Toast.makeText(context, "Размер сцены не поддерживается", Toast.LENGTH_LONG).show()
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
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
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
                androidx.compose.foundation.lazy.LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    items(visibleMaterials.size) { index ->
                        val material = visibleMaterials[index]
                        Surface(onClick = {
                            selected = material.id; tool = PaintTool.BRUSH; showMaterials = false
                        }, color = if (selected == material.id) Color(0xFF29364A) else Color(0xFF1B222E),
                            shape = RoundedCornerShape(12.dp)) {
                            Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(18.dp).background(Color(material.color), RoundedCornerShape(5.dp)))
                                Spacer(Modifier.width(12.dp))
                                Text(material.name, modifier = Modifier.weight(1f), color = Color.White)
                                Text(material.phase.name.lowercase(), color = Color(0xFF9AA6B8),
                                    style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}
