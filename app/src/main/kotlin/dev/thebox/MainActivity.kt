package dev.thebox

import android.os.Bundle
import java.io.File
import androidx.compose.ui.platform.LocalContext
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { TheBoxTheme { TheBoxRoot() } }
    }
}

@Composable
private fun TheBoxRoot() {
    val context = LocalContext.current
    val hasAutosave = remember { File(context.filesDir, "autosave.fsbox").exists() }
    var opened by remember { mutableStateOf(false) }
    var restoreExisting by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    if (opened) {
        SandboxScreen(restoreAutosave = restoreExisting)
    } else {
        StartMenu(
            onNew = { restoreExisting = false; opened = true },
            onContinue = { restoreExisting = true; opened = true },
            canContinue = hasAutosave,
            onSettings = { showSettings = true }
        )
    }
    if (showSettings) {
        AlertDialog(
            onDismissRequest = { showSettings = false },
            title = { Text("Настройки") },
            text = { Text("Оптимизация и параметры симуляции настраиваются внутри сцены. Дополнительные параметры будут добавлены отдельным обновлением.") },
            confirmButton = { TextButton(onClick = { showSettings = false }) { Text("Закрыть") } }
        )
    }
}

@Composable
private fun TheBoxTheme(content: @Composable () -> Unit) {
    val artegra = FontFamily(Font(R.font.artegra_soft_global_bold_rounded))
    val base = Typography()
    val roundedTypography = base.copy(
        displayLarge = base.displayLarge.copy(fontFamily = artegra),
        displayMedium = base.displayMedium.copy(fontFamily = artegra),
        displaySmall = base.displaySmall.copy(fontFamily = artegra),
        headlineLarge = base.headlineLarge.copy(fontFamily = artegra),
        headlineMedium = base.headlineMedium.copy(fontFamily = artegra),
        headlineSmall = base.headlineSmall.copy(fontFamily = artegra),
        titleLarge = base.titleLarge.copy(fontFamily = artegra),
        titleMedium = base.titleMedium.copy(fontFamily = artegra),
        titleSmall = base.titleSmall.copy(fontFamily = artegra),
        bodyLarge = base.bodyLarge.copy(fontFamily = artegra),
        bodyMedium = base.bodyMedium.copy(fontFamily = artegra),
        bodySmall = base.bodySmall.copy(fontFamily = artegra),
        labelLarge = base.labelLarge.copy(fontFamily = artegra),
        labelMedium = base.labelMedium.copy(fontFamily = artegra),
        labelSmall = base.labelSmall.copy(fontFamily = artegra)
    )
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Color(0xFF9B8CFF),
            secondary = Color(0xFF42C8FF),
            background = Color(0xFF090A10),
            surface = Color(0xFF151722),
            onSurface = Color(0xFFE8E9F2)
        ),
        typography = roundedTypography,
        content = content
    )
}

@Composable
private fun StartMenu(onNew: () -> Unit, onContinue: () -> Unit, onSettings: () -> Unit, canContinue: Boolean) {
    Column(
        Modifier.fillMaxSize().background(Color(0xFF0B0D12)).padding(24.dp),
        verticalArrangement = Arrangement.Center
    ) {
        Text("THEBOX", color = Color.White, style = MaterialTheme.typography.displaySmall)
        Text("PHYSICS SANDBOX", color = Color(0xFF8B93A4), style = MaterialTheme.typography.labelMedium)
        Spacer(Modifier.height(42.dp))
        Surface(
            modifier = Modifier.fillMaxWidth().height(190.dp),
            color = Color(0xFF151D2A),
            shape = RoundedCornerShape(26.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text("170 MATERIALS  ·  SANDBOX", color = Color(0xFFB9C5D8),
                    style = MaterialTheme.typography.titleMedium)
            }
        }
        Spacer(Modifier.height(28.dp))
        Button(onClick = onNew, modifier = Modifier.fillMaxWidth().height(54.dp),
            shape = RoundedCornerShape(16.dp)) { Text("Новая симуляция") }
        Spacer(Modifier.height(10.dp))
        OutlinedButton(onClick = onContinue, enabled = canContinue, modifier = Modifier.fillMaxWidth().height(54.dp),
            shape = RoundedCornerShape(16.dp)) { Text(if (canContinue) "Продолжить" else "Нет сохранённой сцены") }
        Spacer(Modifier.height(10.dp))
        TextButton(onClick = onSettings, modifier = Modifier.fillMaxWidth()) { Text("Настройки") }
        Spacer(Modifier.height(30.dp))
        Text("TheBox · версия 0.4", color = Color(0xFF697487),
            style = MaterialTheme.typography.labelSmall, modifier = Modifier.align(Alignment.CenterHorizontally))
    }
}
