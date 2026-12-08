package com.johankrs.pdfg.settings

import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import com.johankrs.pdfg.data.AppStore
import com.johankrs.pdfg.data.Shortcut
import com.johankrs.pdfg.data.ShortcutAction
import com.johankrs.pdfg.data.defaultShortcuts
import com.johankrs.pdfg.reader.ColorDot
import com.johankrs.pdfg.ui.PRESET_COLORS

fun Shortcut.describe(): String {
    val parts = mutableListOf<String>()
    if (ctrl) parts += "Ctrl"
    if (alt) parts += "Alt"
    if (shift) parts += "Shift"
    parts += KeyEvent.keyCodeToString(keyCode).removePrefix("KEYCODE_").replace('_', ' ')
    return parts.joinToString("+")
}

private val MODIFIER_KEYS = setOf(
    KeyEvent.KEYCODE_CTRL_LEFT, KeyEvent.KEYCODE_CTRL_RIGHT, KeyEvent.KEYCODE_SHIFT_LEFT,
    KeyEvent.KEYCODE_SHIFT_RIGHT, KeyEvent.KEYCODE_ALT_LEFT, KeyEvent.KEYCODE_ALT_RIGHT,
    KeyEvent.KEYCODE_META_LEFT, KeyEvent.KEYCODE_META_RIGHT, KeyEvent.KEYCODE_FUNCTION,
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(onBack: () -> Unit, extraSections: @Composable () -> Unit = {}) {
    BackHandler(onBack = onBack)
    val data by AppStore.data.collectAsState()
    val s = data.settings
    var addColorFor by remember { mutableStateOf<String?>(null) }
    var captureFor by remember { mutableStateOf<ShortcutAction?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Configurações") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Voltar") } },
            )
        },
    ) { pad ->
        Box(Modifier.fillMaxSize().padding(pad), contentAlignment = Alignment.TopCenter) {
            LazyColumn(Modifier.widthIn(max = 900.dp).fillMaxWidth(), contentPadding = PaddingValues(bottom = 48.dp)) {
                item { Section("Leitura") }
                item {
                    SwitchRow("Tela sempre ligada", "Mantém a tela acesa enquanto um PDF está aberto.", s.keepScreenOn) { v ->
                        AppStore.updateSettings { it.copy(keepScreenOn = v) }
                    }
                }
                item {
                    SwitchRow("Desenhar só com a caneta", "O dedo continua rolando a página; só a caneta (stylus) desenha e marca.", s.stylusOnly) { v ->
                        AppStore.updateSettings { it.copy(stylusOnly = v) }
                    }
                }

                item { Section("Salvamento") }
                item {
                    SwitchRow("Salvar automaticamente", "Grava as alterações no arquivo periodicamente.", s.autosaveEnabled) { v ->
                        AppStore.updateSettings { it.copy(autosaveEnabled = v) }
                    }
                }
                item {
                    Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("A cada", Modifier.padding(end = 4.dp))
                        listOf(1, 3, 5, 10).forEach { m ->
                            FilterChip(
                                selected = s.autosaveMinutes == m, enabled = s.autosaveEnabled,
                                onClick = { AppStore.updateSettings { it.copy(autosaveMinutes = m) } },
                                label = { Text("$m min") },
                            )
                        }
                    }
                }

                item { Section("Cores fixas do destaque") }
                item { Palette(s.highlightColors, onRemove = { c -> AppStore.updateSettings { it.copy(highlightColors = it.highlightColors - c) } }) { addColorFor = "highlight" } }
                item { Section("Cores fixas da caneta, texto e formas") }
                item { Palette(s.penColors, onRemove = { c -> AppStore.updateSettings { it.copy(penColors = it.penColors - c) } }) { addColorFor = "pen" } }

                item { Section("Atalhos de teclado") }
                item {
                    Text(
                        "Toque numa ação para definir a tecla. As setas, Page Up/Down e espaço sempre rolam o documento.",
                        Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                ShortcutAction.entries.forEach { a ->
                    item(key = a.name) {
                        ListItem(
                            modifier = Modifier.clickable { captureFor = a },
                            headlineContent = { Text(a.label) },
                            trailingContent = { Text(s.shortcuts[a.name]?.describe() ?: "—", style = MaterialTheme.typography.labelLarge) },
                        )
                    }
                }
                item {
                    TextButton(onClick = { AppStore.updateSettings { it.copy(shortcuts = defaultShortcuts()) } }, modifier = Modifier.padding(horizontal = 8.dp)) {
                        Text("Restaurar atalhos padrão")
                    }
                }
                item { Section("Backup no Google Drive") }
                item { BackupSection() }
                item { extraSections() }
            }
        }
    }

    addColorFor?.let { which ->
        AlertDialog(
            onDismissRequest = { addColorFor = null },
            title = { Text("Escolher cor") },
            text = {
                FlowRow {
                    PRESET_COLORS.forEach { c ->
                        ColorDot(c, selected = false, size = 40) {
                            AppStore.updateSettings {
                                if (which == "highlight") it.copy(highlightColors = (it.highlightColors + c).distinct())
                                else it.copy(penColors = (it.penColors + c).distinct())
                            }
                            addColorFor = null
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { addColorFor = null }) { Text("Fechar") } },
        )
    }

    captureFor?.let { action -> ShortcutCaptureDialog(action) { captureFor = null } }
}

@Composable
private fun ShortcutCaptureDialog(action: ShortcutAction, onDone: () -> Unit) {
    val focus = remember { FocusRequester() }
    var captured by remember { mutableStateOf<Shortcut?>(AppStore.settings.shortcuts[action.name]) }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text(action.label) },
        text = {
            Column(
                Modifier.fillMaxWidth().focusRequester(focus).focusable()
                    .onPreviewKeyEvent { ev ->
                        if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent true
                        val n = ev.nativeKeyEvent
                        if (n.keyCode !in MODIFIER_KEYS) {
                            captured = Shortcut(n.keyCode, n.isCtrlPressed, n.isShiftPressed, n.isAltPressed)
                        }
                        true
                    },
            ) {
                Text("Pressione no teclado físico a tecla ou combinação desejada (ex.: H, Ctrl+H).")
                Text(
                    captured?.describe() ?: "Nenhum atalho",
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.padding(top = 16.dp),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val c = captured
                AppStore.updateSettings { st ->
                    // Uma combinação só pode pertencer a uma ação.
                    val cleaned = st.shortcuts.filterValues { it != c }
                    st.copy(shortcuts = if (c == null) cleaned - action.name else cleaned + (action.name to c))
                }
                onDone()
            }) { Text("Salvar") }
        },
        dismissButton = {
            Row {
                TextButton(onClick = { captured = null }) { Text("Remover") }
                TextButton(onClick = onDone) { Text("Cancelar") }
            }
        },
    )
}

@Composable
fun Section(title: String) {
    Column {
        HorizontalDivider(Modifier.padding(top = 12.dp))
        Text(
            title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp),
        )
    }
}

@Composable
fun SwitchRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    ListItem(
        modifier = Modifier.clickable { onChange(!checked) },
        headlineContent = { Text(title) },
        supportingContent = { Text(subtitle) },
        trailingContent = { Switch(checked = checked, onCheckedChange = onChange) },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Palette(colors: List<Long>, onRemove: (Long) -> Unit, onAdd: () -> Unit) {
    FlowRow(Modifier.padding(horizontal = 12.dp), verticalArrangement = Arrangement.Center) {
        colors.forEach { c ->
            Box(contentAlignment = Alignment.TopEnd) {
                ColorDot(c, selected = false, size = 40) {}
                if (colors.size > 1) {
                    Box(
                        Modifier.size(18.dp).clickable { onRemove(c) },
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Filled.Close, "Remover cor", Modifier.size(14.dp)) }
                }
            }
        }
        OutlinedIconButton(onClick = onAdd, modifier = Modifier.padding(3.dp).size(40.dp), shape = CircleShape) {
            Icon(Icons.Filled.Add, "Adicionar cor")
        }
    }
}
