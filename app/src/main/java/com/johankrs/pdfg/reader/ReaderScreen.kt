package com.johankrs.pdfg.reader

import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PostAdd
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.SaveAs
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableLongState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.johankrs.pdfg.KeyRouter
import com.johankrs.pdfg.data.AppStore
import com.johankrs.pdfg.data.Shortcut
import com.johankrs.pdfg.data.ShortcutAction
import com.johankrs.pdfg.library.fmtInt
import com.johankrs.pdfg.pdf.PtF
import com.johankrs.pdfg.ui.Pd
import com.johankrs.pdfg.ui.findActivity
import com.johankrs.pdfg.ui.PdButton
import com.johankrs.pdfg.ui.PdButtonStyle
import com.johankrs.pdfg.ui.PdCircleButton
import com.johankrs.pdfg.ui.pdFieldColors
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

fun Shortcut.matches(e: KeyEvent) =
    keyCode == e.keyCode && ctrl == e.isCtrlPressed && shift == e.isShiftPressed && alt == e.isAltPressed

@OptIn(FlowPreview::class)
@Composable
fun ReaderScreen(vm: ReaderViewModel, onBack: () -> Unit, onOpenSettings: () -> Unit) {
    val c = Pd.c
    val scope = rememberCoroutineScope()
    val data by AppStore.data.collectAsState()
    val settings = data.settings
    val snackbar = remember { SnackbarHostState() }
    val listState = rememberLazyListState()
    val hScroll = rememberScrollState()

    var zoom by remember { mutableFloatStateOf(1f) }
    var settledZoom by remember { mutableFloatStateOf(1f) }
    LaunchedEffect(Unit) { snapshotFlow { zoom }.debounce(250).collect { settledZoom = it } }

    var panelOpen by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var goToOpen by remember { mutableStateOf(false) }
    var textRequest by remember { mutableStateOf<Pair<Int, PtF>?>(null) }
    val searchFocus = remember { FocusRequester() }

    val closePanel = {
        panelOpen = false
        vm.clearSearch()
        KeyRouter.textFieldFocused = false
    }
    val openSearch = {
        panelOpen = true
        scope.launch { runCatching { searchFocus.requestFocus() } }
        Unit
    }
    val goBack = {
        vm.saveIfDirty()
        onBack()
    }
    BackHandler { if (panelOpen) closePanel() else goBack() }


    val currentPage by remember {
        derivedStateOf {
            val info = listState.layoutInfo
            val vh = info.viewportEndOffset
            info.visibleItemsInfo.maxByOrNull { item ->
                minOf(item.offset + item.size, vh) - maxOf(item.offset, 0)
            }?.index ?: listState.firstVisibleItemIndex
        }
    }

    // Salva ao sair do app (troca de app, tela desligada, etc.).
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val obs = LifecycleEventObserver { _, ev ->
            if (ev == Lifecycle.Event.ON_STOP) {
                vm.rememberPage(currentPage)
                vm.saveIfDirty()
                vm.saveThumbnail()
            }
        }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs); vm.rememberPage(currentPage) }
    }
    LaunchedEffect(currentPage) { vm.rememberPage(currentPage) }

    LaunchedEffect(Unit) { vm.messageFlow.collect { snackbar.showSnackbar(it) } }
    LaunchedEffect(Unit) {
        for (p in vm.scrollRequests) runCatching { listState.scrollToItem(p.coerceIn(0, (vm.pages.size - 1).coerceAtLeast(0))) }
    }

    val saveAsLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { u ->
        if (u != null) vm.saveAs(u)
    }

    // ---------- Teclado físico ----------
    val currentPageState = rememberUpdatedState(currentPage)
    DisposableEffect(vm) {
        KeyRouter.handler = handler@{ e ->
            if (vm.state != LoadState.Ready) return@handler false
            if (KeyRouter.textFieldFocused) {
                if (e.keyCode == KeyEvent.KEYCODE_ESCAPE) { closePanel(); return@handler true }
                return@handler false
            }
            val shortcuts = AppStore.settings.shortcuts
            val action = ShortcutAction.entries.firstOrNull { a -> shortcuts[a.name]?.matches(e) == true }
            if (action != null) {
                when (action) {
                    ShortcutAction.TOGGLE_HIGHLIGHT -> vm.selectTool(Tool.HIGHLIGHT)
                    ShortcutAction.TOGGLE_UNDERLINE -> vm.selectTool(Tool.UNDERLINE)
                    ShortcutAction.TOGGLE_STRIKE -> vm.selectTool(Tool.STRIKE)
                    ShortcutAction.TOGGLE_PEN -> vm.selectTool(Tool.PEN)
                    ShortcutAction.TOGGLE_TEXT -> vm.selectTool(Tool.TEXT)
                    ShortcutAction.TOGGLE_SELECT -> vm.selectTool(Tool.SELECT)
                    ShortcutAction.NEXT_COLOR -> vm.cycleColor()
                    ShortcutAction.UNDO -> vm.undo()
                    ShortcutAction.REDO -> vm.redo()
                    ShortcutAction.SAVE -> vm.saveNow()
                    ShortcutAction.SEARCH -> openSearch()
                    ShortcutAction.BOOKMARK -> AppStore.toggleBookmark(vm.uri.toString(), currentPageState.value)
                }
                return@handler true
            }
            val vh = listState.layoutInfo.viewportSize.height.toFloat().coerceAtLeast(1f)
            val repeat = e.repeatCount > 0
            fun scrollV(d: Float) {
                scope.launch { if (repeat) listState.scrollBy(d) else listState.animateScrollBy(d) }
            }
            when (e.keyCode) {
                KeyEvent.KEYCODE_DPAD_DOWN -> { scrollV(vh * 0.15f); true }
                KeyEvent.KEYCODE_DPAD_UP -> { scrollV(-vh * 0.15f); true }
                KeyEvent.KEYCODE_PAGE_DOWN -> { scrollV(vh * 0.9f); true }
                KeyEvent.KEYCODE_PAGE_UP -> { scrollV(-vh * 0.9f); true }
                KeyEvent.KEYCODE_SPACE -> { scrollV(if (e.isShiftPressed) -vh * 0.9f else vh * 0.9f); true }
                KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_LEFT -> {
                    val fwd = e.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT
                    if (hScroll.maxValue > 0 && zoom > 1.01f) {
                        scope.launch { hScroll.animateScrollBy(if (fwd) 120f else -120f) }
                    } else {
                        val target = (currentPageState.value + if (fwd) 1 else -1).coerceIn(0, (vm.pages.size - 1).coerceAtLeast(0))
                        scope.launch { listState.animateScrollToItem(target) }
                    }
                    true
                }
                KeyEvent.KEYCODE_MOVE_HOME -> { scope.launch { listState.scrollToItem(0) }; true }
                KeyEvent.KEYCODE_MOVE_END -> { scope.launch { listState.scrollToItem((vm.pages.size - 1).coerceAtLeast(0)) }; true }
                KeyEvent.KEYCODE_DEL, KeyEvent.KEYCODE_FORWARD_DEL -> {
                    if (vm.selection != null) { vm.deleteSelection(); true } else false
                }
                KeyEvent.KEYCODE_ESCAPE -> when {
                    vm.selection != null -> { vm.clearSelection(); true }
                    vm.tool != null -> { vm.tool = null; true }
                    panelOpen -> { closePanel(); true }
                    else -> false
                }
                else -> false
            }
        }
        onDispose { KeyRouter.handler = null; KeyRouter.textFieldFocused = false }
    }

    val uriKey = if (vm.state == LoadState.Ready) vm.uri.toString() else ""
    val bookmarks = data.bookmarks[uriKey].orEmpty()
    val pageBookmarked = bookmarks.any { it.page == currentPage }

    // Tela acesa: conta o tempo desde o último toque (lido só em KeepScreenOn, sem recompor a tela toda).
    val lastTouch = remember { mutableLongStateOf(System.currentTimeMillis()) }
    KeepScreenOn(settings.screenOnMinutes, lastTouch)

    Column(
        Modifier.fillMaxSize().background(c.readerBackground).statusBarsPadding().navigationBarsPadding()
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent(PointerEventPass.Initial)
                        val now = System.currentTimeMillis()
                        if (now - lastTouch.longValue > 5_000L) lastTouch.longValue = now
                    }
                }
            },
    ) {
        // ---------- Barra do topo (compacta: 54dp) ----------
        Row(
            Modifier.fillMaxWidth().height(54.dp).padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PdCircleButton(Icons.AutoMirrored.Filled.ArrowBack, "Voltar", onClick = goBack, size = 36.dp)
            Spacer(Modifier.width(12.dp))
            Text(
                vm.title.removeSuffix(".pdf"), style = MaterialTheme.typography.titleMedium, color = c.text,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
            )
            if (vm.state == LoadState.Ready) {
                Row(
                    Modifier.height(32.dp).clip(CircleShape).background(c.raised).clickable { goToOpen = true }.padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(fmtInt(currentPage + 1), style = MaterialTheme.typography.labelLarge, color = c.text)
                    Text(" / ${fmtInt(vm.pages.size)}", style = MaterialTheme.typography.labelLarge, color = c.muted)
                }
                Spacer(Modifier.width(10.dp))
                SaveStatus(vm, compact = LocalConfiguration.current.screenWidthDp < 600)
                Spacer(Modifier.width(10.dp))
                PdCircleButton(Icons.Filled.Search, "Procurar", onClick = { if (panelOpen) closePanel() else openSearch() }, active = panelOpen, size = 36.dp)
                Spacer(Modifier.width(6.dp))
                PdCircleButton(
                    if (pageBookmarked) Icons.Filled.Bookmark else Icons.Filled.BookmarkBorder, "Marcar página",
                    onClick = { AppStore.toggleBookmark(vm.uri.toString(), currentPage) }, active = pageBookmarked, size = 36.dp,
                )
                Spacer(Modifier.width(6.dp))
                Box {
                    PdCircleButton(Icons.Filled.MoreVert, "Mais", onClick = { menuOpen = true }, size = 36.dp)
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(text = { Text("Salvar agora") }, leadingIcon = { Icon(Icons.Filled.Save, null) },
                            onClick = { menuOpen = false; vm.saveNow() })
                        DropdownMenuItem(text = { Text("Salvar como…") }, leadingIcon = { Icon(Icons.Filled.SaveAs, null) },
                            onClick = { menuOpen = false; saveAsLauncher.launch(vm.title) })
                        DropdownMenuItem(text = { Text("Inserir página em branco depois desta") },
                            leadingIcon = { Icon(Icons.Filled.PostAdd, null) },
                            onClick = { menuOpen = false; vm.insertBlankPage(currentPage) })
                        HorizontalDivider()
                        DropdownMenuItem(text = { Text("Ajustes") }, leadingIcon = { Icon(Icons.Filled.Settings, null) },
                            onClick = { menuOpen = false; vm.saveIfDirty(); onOpenSettings() })
                    }
                }
            }
        }

        // ---------- Corpo: dock | páginas | painel ----------
        when (val st = vm.state) {
            LoadState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = c.primary)
                    Text("Abrindo…", Modifier.padding(top = 12.dp), color = c.text, style = MaterialTheme.typography.titleMedium)
                }
            }
            is LoadState.Failed -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Não foi possível abrir o documento", style = MaterialTheme.typography.headlineSmall, color = c.text)
                    Text(st.message, Modifier.padding(vertical = 8.dp), color = c.muted)
                    PdButton("Voltar", onClick = onBack)
                }
            }
            LoadState.Ready -> BoxWithConstraints(Modifier.fillMaxSize()) {
                // Em pé: ferramentas numa barra embaixo e busca/marcadores numa folha que sobe.
                // Deitado: dock à esquerda e painel à direita.
                val portrait = maxHeight > maxWidth
                val wide = maxWidth >= 840.dp
                val goTo: (Int) -> Unit = { p ->
                    scope.launch { listState.scrollToItem(p.coerceIn(0, (vm.pages.size - 1).coerceAtLeast(0))) }
                }
                val pagesArea: @Composable () -> Unit = {
                    PagesArea(
                        vm = vm, listState = listState, hScroll = hScroll, zoom = zoom, settledZoom = settledZoom,
                        stylusOnly = settings.stylusOnly, onZoom = { zoom = it },
                        onTextRequest = { p, pt -> textRequest = p to pt },
                    )
                }
                if (portrait) {
                    Column(Modifier.fillMaxSize()) {
                        Box(Modifier.weight(1f).fillMaxWidth()) {
                            pagesArea()
                            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter)) { d ->
                                Snackbar(d, containerColor = c.inverse, contentColor = c.onInverse)
                            }
                        }
                        BottomToolbar(vm, Modifier.padding(start = 8.dp, end = 8.dp, top = 6.dp, bottom = 8.dp))
                    }
                    if (panelOpen) {
                        SearchSheet(
                            vm, searchFocus,
                            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                                .height(minOf(520.dp, maxHeight * 0.62f)),
                            onClose = closePanel, onGo = goTo,
                        )
                    }
                } else {
                    Row(Modifier.fillMaxSize().padding(start = 8.dp, end = 8.dp, bottom = 8.dp)) {
                        Dock(vm)
                        Spacer(Modifier.width(8.dp))
                        Box(Modifier.weight(1f).fillMaxHeight()) {
                            pagesArea()
                            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter)) { d ->
                                Snackbar(d, containerColor = c.inverse, contentColor = c.onInverse)
                            }
                        }
                        if (panelOpen && wide) {
                            Spacer(Modifier.width(8.dp))
                            SidePanel(vm, searchFocus, Modifier.width(300.dp).fillMaxHeight(), onClose = closePanel, onGo = goTo)
                        }
                    }
                    if (panelOpen && !wide) {
                        SidePanel(
                            vm, searchFocus,
                            Modifier.align(Alignment.CenterEnd).padding(end = 8.dp, bottom = 8.dp)
                                .widthIn(max = 300.dp).fillMaxWidth(0.85f).fillMaxHeight()
                                .shadow(12.dp, RoundedCornerShape(18.dp)),
                            onClose = closePanel, onGo = goTo,
                        )
                    }
                }
            }
        }
    }

    textRequest?.let { (page, pt) ->
        TextBlockDialog(
            pageWidth = vm.pages.getOrNull(page)?.w ?: 595f,
            initialColor = vm.penColor,
            initialBold = vm.textBold,
            initialItalic = vm.textItalic,
            onDismiss = { textRequest = null },
            onConfirm = { choice ->
                textRequest = null
                vm.textBold = choice.bold
                vm.textItalic = choice.italic
                vm.pages.getOrNull(page)?.let { geom ->
                    vm.addText(page, textRect(geom, pt, choice), choice.text, choice.size, choice.color, choice.bold, choice.italic)
                }
            },
        )
    }

    if (goToOpen) {
        GoToPageDialog(vm.pages.size, onDismiss = { goToOpen = false }) { p ->
            goToOpen = false
            scope.launch { listState.scrollToItem(p) }
        }
    }
}

@Composable
private fun SaveStatus(vm: ReaderViewModel, compact: Boolean) {
    val c = Pd.c
    when {
        vm.saving -> Text(if (compact) "…" else "Salvando…", style = MaterialTheme.typography.labelMedium, color = c.muted)
        vm.dirty -> Text(if (compact) "•" else "• Não salvo", style = MaterialTheme.typography.labelMedium, color = c.muted)
        else -> Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Check, "Salvo", tint = c.success, modifier = Modifier.size(16.dp))
            if (!compact) Text(" Salvo", style = MaterialTheme.typography.labelMedium, color = c.success)
        }
    }
}

@Composable
private fun GoToPageDialog(total: Int, onDismiss: () -> Unit, onGo: (Int) -> Unit) {
    var text by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    val n = text.toIntOrNull()
    val valid = n != null && n in 1..total
    val c = Pd.c
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = c.surface,
        shape = RoundedCornerShape(24.dp),
        title = { Text("Ir para a página", style = MaterialTheme.typography.titleLarge, color = c.text) },
        text = {
            OutlinedTextField(
                value = text, onValueChange = { v -> text = v.filter { it.isDigit() }.take(6) },
                singleLine = true, placeholder = { Text("1 a ${fmtInt(total)}") },
                textStyle = MaterialTheme.typography.titleMedium,
                shape = RoundedCornerShape(14.dp), colors = pdFieldColors(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { if (valid) onGo(n!! - 1) }),
                modifier = Modifier.focusRequester(focus),
            )
        },
        confirmButton = { PdButton("Ir", enabled = valid, onClick = { onGo(n!! - 1) }) },
        dismissButton = { PdButton("Cancelar", style = PdButtonStyle.RAISED, onClick = onDismiss) },
    )
}

/** Painel da direita (300dp, tela deitada): busca e marcadores, um sobre o outro. */
@Composable
private fun SidePanel(
    vm: ReaderViewModel,
    focus: FocusRequester,
    modifier: Modifier,
    onClose: () -> Unit,
    onGo: (Int) -> Unit,
) {
    val c = Pd.c
    val marks = rememberMarks(vm)
    var q by remember { mutableStateOf(vm.searchQuery) }
    var renaming by remember { mutableStateOf<Int?>(null) }

    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(
            Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(c.surface).padding(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Buscar", style = MaterialTheme.typography.titleMedium, color = c.text, modifier = Modifier.weight(1f))
                Icon(Icons.Filled.Close, "Fechar", tint = c.muted, modifier = Modifier.size(22.dp).clip(CircleShape).clickable(onClick = onClose))
            }
            Spacer(Modifier.height(8.dp))
            SearchField(vm, focus, q) { q = it }
            Spacer(Modifier.height(8.dp))
            SearchResults(vm, onGo, Modifier.weight(1f))
        }
        Column(
            Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(c.surface).padding(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Marcadores", style = MaterialTheme.typography.titleMedium, color = c.text, modifier = Modifier.weight(1f))
                Text("${marks.size}", style = MaterialTheme.typography.labelMedium, color = c.muted)
            }
            Spacer(Modifier.height(6.dp))
            BookmarkList(vm, marks, onGo, onRename = { renaming = it }, modifier = Modifier.weight(1f))
        }
    }
    renaming?.let { page -> RenameBookmarkDialog(vm, marks, page) { renaming = null } }
}

/** Folha que sobe de baixo (tela em pé), com as abas Buscar e Marcadores. */
@Composable
private fun SearchSheet(
    vm: ReaderViewModel,
    focus: FocusRequester,
    modifier: Modifier,
    onClose: () -> Unit,
    onGo: (Int) -> Unit,
) {
    val c = Pd.c
    val marks = rememberMarks(vm)
    var q by remember { mutableStateOf(vm.searchQuery) }
    var renaming by remember { mutableStateOf<Int?>(null) }
    var tab by remember { mutableStateOf(0) }

    Column(
        modifier
            .shadow(16.dp, RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
            .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
            .background(c.surface)
            .padding(horizontal = 14.dp),
    ) {
        Box(
            Modifier.align(Alignment.CenterHorizontally).padding(top = 8.dp, bottom = 6.dp)
                .width(40.dp).height(4.dp).clip(CircleShape).background(c.track),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            SheetTab("Buscar", tab == 0) { tab = 0 }
            Spacer(Modifier.width(18.dp))
            SheetTab("Marcadores ${marks.size}", tab == 1) { tab = 1 }
            Spacer(Modifier.weight(1f))
            PdCircleButton(Icons.Filled.Close, "Fechar", onClick = onClose, size = 32.dp)
        }
        Spacer(Modifier.height(10.dp))
        if (tab == 0) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { SearchField(vm, focus, q) { q = it } }
                Spacer(Modifier.width(8.dp))
                PdCircleButton(Icons.Filled.KeyboardArrowUp, "Resultado anterior", onClick = { vm.nextHit(false) }, enabled = vm.searchHits.isNotEmpty(), size = 36.dp)
                Spacer(Modifier.width(6.dp))
                PdCircleButton(Icons.Filled.KeyboardArrowDown, "Próximo resultado", onClick = { vm.nextHit(true) }, enabled = vm.searchHits.isNotEmpty(), size = 36.dp)
            }
            Spacer(Modifier.height(8.dp))
            SearchResults(vm, onGo, Modifier.weight(1f))
        } else {
            BookmarkList(vm, marks, onGo, onRename = { renaming = it }, modifier = Modifier.weight(1f))
        }
    }
    renaming?.let { page -> RenameBookmarkDialog(vm, marks, page) { renaming = null } }
}

@Composable
private fun SheetTab(text: String, selected: Boolean, onClick: () -> Unit) {
    val c = Pd.c
    Column(Modifier.width(IntrinsicSize.Max).clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick).padding(vertical = 4.dp)) {
        Text(text, style = MaterialTheme.typography.titleMedium, color = if (selected) c.text else c.muted)
        Spacer(Modifier.height(4.dp))
        Box(Modifier.fillMaxWidth().height(3.dp).background(if (selected) c.primary else androidx.compose.ui.graphics.Color.Transparent))
    }
}

@Composable
private fun rememberMarks(vm: ReaderViewModel): List<com.johankrs.pdfg.data.Bookmark> {
    val data by AppStore.data.collectAsState()
    return data.bookmarks[vm.uri.toString()].orEmpty()
}

@Composable
private fun SearchField(vm: ReaderViewModel, focus: FocusRequester, q: String, onQ: (String) -> Unit) {
    val c = Pd.c
    BasicTextField(
        value = q, onValueChange = onQ, singleLine = true,
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = c.text),
        cursorBrush = SolidColor(c.primary),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = {
            if (q == vm.searchQuery && vm.searchHits.isNotEmpty()) vm.nextHit(true) else vm.runSearch(q)
        }),
        modifier = Modifier.fillMaxWidth().focusRequester(focus).onFocusChanged { KeyRouter.textFieldFocused = it.isFocused },
        decorationBox = { inner ->
            Row(
                Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(12.dp))
                    .border(BorderStroke(2.dp, c.primary), RoundedCornerShape(12.dp)).padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.Search, null, tint = c.muted, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Box(Modifier.weight(1f)) {
                    if (q.isEmpty()) Text("Procurar no PDF", color = c.muted, style = MaterialTheme.typography.bodyLarge)
                    inner()
                }
                val total = vm.searchHits.size
                if (total > 0 || vm.searching) {
                    Box(Modifier.clip(RoundedCornerShape(8.dp)).background(c.primary).padding(horizontal = 7.dp, vertical = 2.dp)) {
                        Text(
                            if (total == 0) "…" else "${vm.searchIndex + 1}/$total" + if (vm.searching) "+" else "",
                            style = MaterialTheme.typography.labelSmall, color = c.onPrimary,
                        )
                    }
                }
            }
        },
    )
}

@Composable
private fun SearchResults(vm: ReaderViewModel, onGo: (Int) -> Unit, modifier: Modifier) {
    val c = Pd.c
    val resultsState = rememberLazyListState()
    LaunchedEffect(vm.searchIndex) { if (vm.searchIndex >= 0) runCatching { resultsState.animateScrollToItem(vm.searchIndex) } }
    LazyColumn(state = resultsState, modifier = modifier) {
        itemsIndexed(vm.searchHits) { i, hit ->
            val current = i == vm.searchIndex
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                    .background(if (current) c.currentHit else androidx.compose.ui.graphics.Color.Transparent)
                    .clickable { vm.searchIndex = i; onGo(hit.page) }
                    .padding(horizontal = 6.dp, vertical = 8.dp),
            ) {
                Text(fmtInt(hit.page + 1), style = MaterialTheme.typography.labelMedium, color = c.primaryText, modifier = Modifier.width(44.dp))
                Text(
                    hit.snippet.ifBlank { "Página ${fmtInt(hit.page + 1)}" }, style = MaterialTheme.typography.bodySmall,
                    color = c.text, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BookmarkList(
    vm: ReaderViewModel,
    marks: List<com.johankrs.pdfg.data.Bookmark>,
    onGo: (Int) -> Unit,
    onRename: (Int) -> Unit,
    modifier: Modifier,
) {
    val c = Pd.c
    val uri = vm.uri.toString()
    Column(modifier) {
        if (marks.isEmpty()) {
            Text("Toque no marcador do topo (ou Ctrl+B) para marcar a página atual.", style = MaterialTheme.typography.bodySmall, color = c.muted)
        }
        LazyColumn(Modifier.weight(1f)) {
            itemsIndexed(marks, key = { _, b -> b.page }) { _, b ->
                var menu by remember { mutableStateOf(false) }
                Box {
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                            .combinedClickable(onClick = { onGo(b.page) }, onLongClick = { menu = true })
                            .padding(horizontal = 6.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Filled.Bookmark, null, tint = c.primary, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            b.label.ifBlank { "Página ${fmtInt(b.page + 1)}" }, style = MaterialTheme.typography.labelLarge,
                            color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                        )
                        Text("p. ${fmtInt(b.page + 1)}", style = MaterialTheme.typography.labelSmall, color = c.muted)
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text("Renomear") }, onClick = { menu = false; onRename(b.page) })
                        DropdownMenuItem(text = { Text("Remover") }, onClick = { menu = false; AppStore.toggleBookmark(uri, b.page) })
                    }
                }
            }
        }
    }
}

@Composable
private fun RenameBookmarkDialog(vm: ReaderViewModel, marks: List<com.johankrs.pdfg.data.Bookmark>, page: Int, onDone: () -> Unit) {
    val c = Pd.c
    val uri = vm.uri.toString()
    var label by remember(page) { mutableStateOf(marks.firstOrNull { it.page == page }?.label ?: "") }
    AlertDialog(
        onDismissRequest = onDone,
        containerColor = c.surface,
        shape = RoundedCornerShape(24.dp),
        title = { Text("Nome do marcador", style = MaterialTheme.typography.titleLarge, color = c.text) },
        text = {
            OutlinedTextField(
                label, { label = it }, singleLine = true, placeholder = { Text("Página ${page + 1}") },
                shape = RoundedCornerShape(14.dp), colors = pdFieldColors(),
            )
        },
        confirmButton = { PdButton("Salvar", onClick = { AppStore.renameBookmark(uri, page, label.trim()); onDone() }) },
        dismissButton = { PdButton("Cancelar", style = PdButtonStyle.RAISED, onClick = onDone) },
    )
}

@Composable
private fun PagesArea(
    vm: ReaderViewModel,
    listState: LazyListState,
    hScroll: ScrollState,
    zoom: Float,
    settledZoom: Float,
    stylusOnly: Boolean,
    onZoom: (Float) -> Unit,
    onTextRequest: (Int, PtF) -> Unit,
) {
    val density = LocalDensity.current
    val zoomState = rememberUpdatedState(zoom)
    val scope = rememberCoroutineScope()
    // Página encaixada na altura pelo toque duplo (null = largura ou zoom livre).
    var fitHeightPage by remember { mutableStateOf<Int?>(null) }
    // Animação do toque duplo em andamento (a pinça cancela).
    val zoomJob = remember { arrayOfNulls<Job>(1) }
    BoxWithConstraints(
        Modifier.fillMaxSize()
            // Gesto com dois dedos: zoom + rolagem (funciona com qualquer ferramenta ativa).
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    do {
                        val ev = awaitPointerEvent(PointerEventPass.Initial)
                        if (ev.changes.count { it.pressed } >= 2) {
                            zoomJob[0]?.cancel()
                            val z = ev.calculateZoom()
                            val pan = ev.calculatePan()
                            val cen = ev.calculateCentroid(useCurrent = true)
                            val old = zoomState.value
                            val nz = (old * z).coerceIn(0.5f, 5f)
                            val f = nz / old
                            if (f != 1f) {
                                fitHeightPage = null
                                onZoom(nz)
                                listState.dispatchRawDelta((listState.firstVisibleItemScrollOffset + cen.y) * (f - 1f))
                                hScroll.dispatchRawDelta((hScroll.value + cen.x) * (f - 1f))
                            }
                            listState.dispatchRawDelta(-pan.y)
                            hScroll.dispatchRawDelta(-pan.x)
                            ev.changes.forEach { it.consume() }
                        }
                    } while (ev.changes.any { it.pressed })
                }
            },
    ) {
        val viewportW = constraints.maxWidth.toFloat()
        val sidePad = with(density) { 8.dp.toPx() }
        val pageW = ((viewportW - 2 * sidePad) * zoom).coerceAtLeast(100f)
        val settledW = ((viewportW - 2 * sidePad) * settledZoom).coerceAtLeast(100f)
        // Resolução de renderização: arredondada e limitada (memória sob controle em PDFs pesados).
        val renderW = ((settledW.coerceAtMost(2400f) / 64f).roundToInt() * 64).coerceAtLeast(64)
        val contentW = maxOf(viewportW, pageW + 2 * sidePad)
        val viewportH = constraints.maxHeight.toFloat()
        val baseW = viewportW - 2 * sidePad
        val topPad = with(density) { 4.dp.toPx() }

        /** Zoom em que a página [p] inteira cabe na altura da tela (com uma folga). */
        fun heightZoom(p: Int): Float {
            val g = vm.pages.getOrNull(p) ?: return 1f
            val avail = viewportH - with(density) { 16.dp.toPx() }
            return (avail * (g.w / g.h) / baseW).coerceIn(0.5f, 5f)
        }

        fun centerHorizontally(nz: Float) = scope.launch {
            // Espera a página nova ser medida para saber até onde dá para rolar.
            withFrameNanos {}; withFrameNanos {}
            val w = (baseW * nz).coerceAtLeast(100f) + 2 * sidePad
            hScroll.scrollTo(((w - viewportW) / 2f).roundToInt().coerceAtLeast(0))
        }

        val spacing = with(density) { 10.dp.toPx() }
        fun widthAt(z: Float) = (baseW * z).coerceAtLeast(100f)
        fun itemH(i: Int, z: Float) = vm.pages.getOrNull(i)?.let { it.h * widthAt(z) / it.w } ?: 0f

        /** Pede à lista a posição em que a página [p] fica com o topo em [top] (px, a partir do topo da área). */
        fun place(p: Int, top: Float, z: Float) {
            var i = p
            var off = topPad - top
            // Topo abaixo do começo da tela: conta a partir das páginas de cima.
            while (off < 0f && i > 0) {
                i--
                off += itemH(i, z) + spacing
            }
            listState.requestScrollToItem(i, off.roundToInt().coerceAtLeast(0))
        }

        // Toque duplo sem ferramenta: primeiro a página na largura da tela, depois a
        // página tocada inteira na altura (só ela, não o documento todo), e assim alternando.
        // A troca é animada: rápida, mas suave.
        val onDoubleTap: (Int, Offset) -> Unit = { p, o ->
            val info = listState.layoutInfo
            val item = info.visibleItemsInfo.firstOrNull { it.index == p }
            if (p in vm.pages.indices && item != null) {
                val z0 = zoomState.value
                val toHeight = fitHeightPage != p && kotlin.math.abs(z0 - 1f) < 0.02f
                val z1 = if (toHeight) heightZoom(p) else 1f
                val w0 = widthAt(z0)
                val top0 = (item.offset - info.viewportStartOffset).toFloat()
                // Na largura, o ponto tocado fica parado embaixo do dedo durante todo o zoom;
                // na altura, a página desliza até ficar inteira no meio da tela.
                fun topFor(z: Float, e: Float) =
                    if (toHeight) top0 + ((viewportH - itemH(p, z1)) / 2f - top0) * e
                    else top0 + o.y - o.y * widthAt(z) / w0
                val h0 = hScroll.value.toFloat()
                val h1 = ((widthAt(z1) + 2 * sidePad - viewportW) / 2f).coerceAtLeast(0f)
                fitHeightPage = if (toHeight) p else null
                zoomJob[0]?.cancel()
                zoomJob[0] = scope.launch {
                    Animatable(0f).animateTo(1f, tween(DOUBLE_TAP_ZOOM_MS, easing = FastOutSlowInEasing)) {
                        val e = value
                        val z = z0 + (z1 - z0) * e
                        onZoom(z)
                        place(p, topFor(z, e), z)
                        hScroll.dispatchRawDelta(h0 + (h1 - h0) * e - hScroll.value)
                    }
                    // A largura final só vale depois de medida: acerta a rolagem lateral.
                    withFrameNanos {}
                    hScroll.scrollTo(h1.roundToInt())
                }
            }
        }
        // Girou a tela (ou abriu o painel ao lado) com a página encaixada na altura:
        // encaixa de novo. Só a largura conta: o teclado subindo não mexe no zoom.
        LaunchedEffect(viewportW) {
            val p = fitHeightPage ?: return@LaunchedEffect
            val nz = heightZoom(p)
            onZoom(nz)
            centerHorizontally(nz)
        }
        Box(Modifier.fillMaxSize().horizontalScroll(hScroll)) {
            LazyColumn(
                state = listState,
                modifier = Modifier.width(with(density) { contentW.toDp() }).fillMaxHeight(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(top = 4.dp, bottom = 96.dp),
            ) {
                itemsIndexed(vm.pages, key = { i, _ -> "${vm.globalVersion}:$i" }) { i, geom ->
                    Surface(shadowElevation = 3.dp, shape = RoundedCornerShape(4.dp)) {
                        PageView(vm, i, geom, pageW, renderW, stylusOnly, onTextRequest, onDoubleTap)
                    }
                }
            }
        }
    }
}

/** Duração da animação do toque duplo (largura ⇄ altura). */
private const val DOUBLE_TAP_ZOOM_MS = 280

/**
 * Com um PDF aberto, mantém a tela acesa por [minutes] minutos desde o último toque;
 * depois disso (ou com 0, "Sistema"), quem decide é o tempo de tela do Android.
 */
@Composable
private fun KeepScreenOn(minutes: Int, lastTouch: MutableLongState) {
    val window = LocalContext.current.findActivity()?.window
    val touched = lastTouch.longValue
    LaunchedEffect(minutes, touched, window) {
        if (window == null) return@LaunchedEffect
        if (minutes <= 0) {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            return@LaunchedEffect
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        delay(minutes * 60_000L)
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }
    DisposableEffect(window) {
        onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }
}
