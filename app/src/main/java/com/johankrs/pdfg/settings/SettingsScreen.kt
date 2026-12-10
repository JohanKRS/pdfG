package com.johankrs.pdfg.settings

import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.johankrs.pdfg.data.AppStore
import com.johankrs.pdfg.data.Settings
import com.johankrs.pdfg.data.Shortcut
import com.johankrs.pdfg.data.ShortcutAction
import com.johankrs.pdfg.data.defaultShortcuts
import com.johankrs.pdfg.diag.DiagnosticsCard
import com.johankrs.pdfg.reader.ColorDot
import com.johankrs.pdfg.ui.AppIconSection
import com.johankrs.pdfg.ui.KeyCap
import com.johankrs.pdfg.ui.PRESET_COLORS
import com.johankrs.pdfg.ui.Pd
import com.johankrs.pdfg.ui.PdButton
import com.johankrs.pdfg.ui.PdButtonStyle
import com.johankrs.pdfg.ui.PdCard
import com.johankrs.pdfg.ui.PdCardHeader
import com.johankrs.pdfg.ui.PdChip
import com.johankrs.pdfg.ui.PdCircleButton
import com.johankrs.pdfg.ui.PdMuted
import com.johankrs.pdfg.ui.PdSwitch

/** Partes do atalho, uma por tecla: ["Ctrl", "Z"]. */
fun Shortcut.keyParts(): List<String> {
    val parts = mutableListOf<String>()
    if (ctrl) parts += "Ctrl"
    if (alt) parts += "Alt"
    if (shift) parts += "Shift"
    parts += when (keyCode) {
        KeyEvent.KEYCODE_FORWARD_DEL -> "Del"
        KeyEvent.KEYCODE_DEL -> "⌫"
        KeyEvent.KEYCODE_SPACE -> "Espaço"
        KeyEvent.KEYCODE_ENTER -> "Enter"
        KeyEvent.KEYCODE_ESCAPE -> "Esc"
        KeyEvent.KEYCODE_TAB -> "Tab"
        else -> KeyEvent.keyCodeToString(keyCode).removePrefix("KEYCODE_").replace('_', ' ')
    }
    return parts
}

fun Shortcut.describe(): String = keyParts().joinToString("+")

private val MODIFIER_KEYS = setOf(
    KeyEvent.KEYCODE_CTRL_LEFT, KeyEvent.KEYCODE_CTRL_RIGHT, KeyEvent.KEYCODE_SHIFT_LEFT,
    KeyEvent.KEYCODE_SHIFT_RIGHT, KeyEvent.KEYCODE_ALT_LEFT, KeyEvent.KEYCODE_ALT_RIGHT,
    KeyEvent.KEYCODE_META_LEFT, KeyEvent.KEYCODE_META_RIGHT, KeyEvent.KEYCODE_FUNCTION,
)

/**
 * Ajustes no layout D3: cartões arredondados. Em tela larga (tablet deitado)
 * ficam em três colunas, como no mockup; no estreito, uma coluna só.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val ctx = LocalContext.current
    val c = Pd.c
    val data by AppStore.data.collectAsState()
    val s = data.settings
    var addColorFor by remember { mutableStateOf<String?>(null) }
    var captureFor by remember { mutableStateOf<ShortcutAction?>(null) }
    val version = remember {
        runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull().orEmpty()
    }

    // Surface opaca por cima do leitor: bloqueia toques no documento por baixo.
    Surface(Modifier.fillMaxSize(), color = c.background) {
        BoxWithConstraints(Modifier.fillMaxSize().statusBarsPadding()) {
            // Tablet deitado: 3 colunas. Tablet em pé: cartões empilhados, alguns lado a lado. Celular: 1 coluna.
            val wide = maxWidth >= 1100.dp
            val medium = !wide && maxWidth >= 600.dp
            Column(
                Modifier
                    .align(Alignment.TopCenter)
                    .widthIn(max = 1200.dp)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = if (wide || medium) 28.dp else 16.dp)
                    .navigationBarsPadding()
                    .padding(bottom = 32.dp),
            ) {
                Row(Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                    PdCircleButton(Icons.AutoMirrored.Filled.ArrowBack, "Voltar", onClick = onBack, size = 44.dp)
                    Spacer(Modifier.width(14.dp))
                    Text("Ajustes", style = MaterialTheme.typography.displaySmall, color = c.text, modifier = Modifier.weight(1f))
                    if (version.isNotBlank()) {
                        Box(Modifier.size(10.dp).clip(RoundedCornerShape(3.dp)).background(c.primary))
                        Spacer(Modifier.width(8.dp))
                        Text("pedefe $version", style = MaterialTheme.typography.labelLarge, color = c.muted)
                    }
                }

                val autosave: @Composable () -> Unit = { AutosaveCard(s) }
                val screen: @Composable () -> Unit = { ScreenOnCard(s) }
                val stylus: @Composable () -> Unit = {
                    SwitchCard("Desenhar só com a caneta", "O dedo continua rolando a página; só a caneta desenha e marca.", s.stylusOnly) { v ->
                        AppStore.updateSettings { it.copy(stylusOnly = v) }
                    }
                }
                val appearance: @Composable () -> Unit = { AppearanceCard(s) }
                val colors: @Composable () -> Unit = { ColorsCard(s) { addColorFor = it } }
                val backup: @Composable () -> Unit = { PdCard(Modifier.fillMaxWidth()) { BackupSection() } }
                val shortcuts: @Composable () -> Unit = { ShortcutsCard(s, columns = if (medium) 2 else 1) { captureFor = it } }
                val diag: @Composable () -> Unit = { DiagnosticsCard() }
                val defaultApp: @Composable () -> Unit = { DefaultAppCard() }

                when {
                    wide -> Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        CardColumn(Modifier.weight(1f)) { defaultApp(); autosave(); screen(); stylus(); appearance() }
                        CardColumn(Modifier.weight(1f)) { backup(); colors() }
                        CardColumn(Modifier.weight(1f)) { shortcuts(); diag() }
                    }
                    medium -> CardColumn(Modifier.fillMaxWidth()) {
                        Row(Modifier.height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            Box(Modifier.weight(1f).fillMaxHeight()) { autosave() }
                            Box(Modifier.weight(1f).fillMaxHeight()) { screen() }
                        }
                        defaultApp(); appearance(); backup()
                        Row(Modifier.height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            Box(Modifier.weight(1f).fillMaxHeight()) { colors() }
                            Box(Modifier.weight(1f).fillMaxHeight()) { stylus() }
                        }
                        shortcuts(); diag()
                    }
                    else -> CardColumn(Modifier.fillMaxWidth()) {
                        defaultApp(); autosave(); screen(); appearance(); backup(); colors(); stylus(); shortcuts(); diag()
                    }
                }
            }
        }
    }

    addColorFor?.let { which ->
        AlertDialog(
            onDismissRequest = { addColorFor = null },
            containerColor = c.surface,
            shape = RoundedCornerShape(24.dp),
            title = { Text("Escolher cor", style = MaterialTheme.typography.titleLarge, color = c.text) },
            text = {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    PRESET_COLORS.forEach { col ->
                        ColorDot(col, selected = false, size = 40) {
                            AppStore.updateSettings {
                                if (which == "highlight") it.copy(highlightColors = (it.highlightColors + col).distinct())
                                else it.copy(penColors = (it.penColors + col).distinct())
                            }
                            addColorFor = null
                        }
                    }
                }
            },
            confirmButton = { PdButton("Fechar", style = PdButtonStyle.RAISED, onClick = { addColorFor = null }) },
        )
    }

    captureFor?.let { action -> ShortcutCaptureDialog(action) { captureFor = null } }
}

@Composable
private fun CardColumn(modifier: Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(16.dp), content = content)
}

@Composable
private fun SwitchCard(title: String, text: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    PdCard(Modifier.fillMaxWidth().fillMaxHeight().clip(RoundedCornerShape(22.dp)).clickable { onChange(!checked) }) {
        PdCardHeader(title) { PdSwitch(checked, onChange) }
        PdMuted(text, Modifier.padding(top = 6.dp))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AutosaveCard(s: Settings) {
    PdCard(Modifier.fillMaxWidth().fillMaxHeight()) {
        PdCardHeader("Salvar sozinho") {
            PdSwitch(s.autosaveEnabled) { v -> AppStore.updateSettings { it.copy(autosaveEnabled = v) } }
        }
        PdMuted("Grava suas anotações sem você precisar lembrar.", Modifier.padding(top = 6.dp))
        Text("A cada", style = MaterialTheme.typography.labelMedium, color = Pd.c.text, modifier = Modifier.padding(top = 14.dp, bottom = 8.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(1, 3, 5, 10).forEach { m ->
                PdChip(
                    "$m min", selected = s.autosaveMinutes == m, enabled = s.autosaveEnabled,
                    onClick = { AppStore.updateSettings { it.copy(autosaveMinutes = m) } },
                )
            }
        }
    }
}

/** Quanto tempo a tela fica acesa no leitor sem tocar nela (ou o tempo do próprio Android). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ScreenOnCard(s: Settings) {
    PdCard(Modifier.fillMaxWidth().fillMaxHeight()) {
        PdCardHeader("Tela acesa")
        PdMuted("Com um PDF aberto, quanto tempo a tela fica acesa sem você tocar nela.", Modifier.padding(top = 6.dp))
        Spacer(Modifier.height(14.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(0 to "Sistema", 10 to "10 min", 15 to "15 min", 20 to "20 min").forEach { (m, label) ->
                PdChip(label, selected = s.screenOnMinutes == m, onClick = { AppStore.updateSettings { it.copy(screenOnMinutes = m) } })
            }
        }
    }
}

/** "Aparência": tema (escuro, claro ou igual ao sistema) e cor do ícone do app. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AppearanceCard(s: Settings) {
    PdCard(Modifier.fillMaxWidth()) {
        PdCardHeader("Aparência")
        PdMuted("Escuro (Contraste) ou claro com detalhes em verde (Selva).", Modifier.padding(top = 6.dp, bottom = 12.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("dark" to "Escuro", "light" to "Claro", "system" to "Sistema").forEach { (mode, label) ->
                PdChip(label, selected = s.themeMode == mode, onClick = { AppStore.updateSettings { it.copy(themeMode = mode) } })
            }
        }
        Spacer(Modifier.height(16.dp))
        AppIconSection(showHeader = false)
    }
}

@Composable
private fun ColorsCard(s: Settings, onAdd: (String) -> Unit) {
    PdCard(Modifier.fillMaxWidth().fillMaxHeight()) {
        PdCardHeader("Cores fixas")
        PdMuted("Ficam sempre à mão na barra do leitor. Toque no × para tirar.", Modifier.padding(top = 6.dp))
        Text("Marca-texto", style = MaterialTheme.typography.labelMedium, color = Pd.c.text, modifier = Modifier.padding(top = 14.dp, bottom = 8.dp))
        Palette(s.highlightColors, onRemove = { col -> AppStore.updateSettings { it.copy(highlightColors = it.highlightColors - col) } }) { onAdd("highlight") }
        Text("Caneta, texto e formas", style = MaterialTheme.typography.labelMedium, color = Pd.c.text, modifier = Modifier.padding(top = 14.dp, bottom = 8.dp))
        Palette(s.penColors, onRemove = { col -> AppStore.updateSettings { it.copy(penColors = it.penColors - col) } }) { onAdd("pen") }
    }
}

@Composable
private fun ShortcutsCard(s: Settings, columns: Int, onEdit: (ShortcutAction) -> Unit) {
    val c = Pd.c
    PdCard(Modifier.fillMaxWidth()) {
        PdCardHeader("Atalhos")
        PdMuted("Para teclado físico. Toque numa linha para trocar a tecla. Setas, Page Up/Down e espaço sempre rolam.", Modifier.padding(top = 6.dp, bottom = 8.dp))
        val all = ShortcutAction.entries
        val perColumn = (all.size + columns - 1) / columns
        Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            all.chunked(perColumn).forEach { chunk ->
                Column(Modifier.weight(1f)) {
                    chunk.forEachIndexed { i, a ->
                        if (i > 0) HorizontalDivider(color = c.track)
                        Row(
                            Modifier.fillMaxWidth().clickable { onEdit(a) }.padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(a.label, style = MaterialTheme.typography.titleSmall, color = c.text, modifier = Modifier.weight(1f))
                            val sc = s.shortcuts[a.name]
                            if (sc == null) Text("—", style = MaterialTheme.typography.labelLarge, color = c.muted)
                            else sc.keyParts().forEach { KeyCap(it) }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        PdButton(
            "Restaurar atalhos padrão", style = PdButtonStyle.RAISED, height = 40.dp,
            onClick = { AppStore.updateSettings { it.copy(shortcuts = defaultShortcuts()) } },
        )
    }
}

@Composable
private fun ShortcutCaptureDialog(action: ShortcutAction, onDone: () -> Unit) {
    val c = Pd.c
    val focus = remember { FocusRequester() }
    var captured by remember { mutableStateOf<Shortcut?>(AppStore.settings.shortcuts[action.name]) }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    AlertDialog(
        onDismissRequest = onDone,
        containerColor = c.surface,
        shape = RoundedCornerShape(24.dp),
        title = { Text(action.label, style = MaterialTheme.typography.titleLarge, color = c.text) },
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
                PdMuted("Aperte no teclado físico a tecla ou combinação que você quer (ex.: H, Ctrl+H).")
                Row(Modifier.padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    val cap = captured
                    if (cap == null) Text("Nenhum atalho", style = MaterialTheme.typography.titleMedium, color = c.muted)
                    else cap.keyParts().forEach { KeyCap(it) }
                }
            }
        },
        confirmButton = {
            PdButton("Salvar", onClick = {
                val cap = captured
                AppStore.updateSettings { st ->
                    // Uma combinação só pode pertencer a uma ação.
                    val cleaned = st.shortcuts.filterValues { it != cap }
                    st.copy(shortcuts = if (cap == null) cleaned - action.name else cleaned + (action.name to cap))
                }
                onDone()
            })
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PdButton("Remover", style = PdButtonStyle.RAISED, onClick = { captured = null })
                PdButton("Cancelar", style = PdButtonStyle.RAISED, onClick = onDone)
            }
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Palette(colors: List<Long>, onRemove: (Long) -> Unit, onAdd: () -> Unit) {
    val c = Pd.c
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        colors.forEach { col ->
            Box(contentAlignment = Alignment.TopEnd) {
                ColorDot(col, selected = false, size = 40) {}
                if (colors.size > 1) {
                    Box(
                        Modifier.size(20.dp).clip(CircleShape).background(c.inverse).clickable { onRemove(col) },
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Filled.Close, "Remover cor", Modifier.size(13.dp), tint = c.onInverse) }
                }
            }
        }
        PdCircleButton(Icons.Filled.Add, "Adicionar cor", onClick = onAdd, size = 40.dp)
    }
}
