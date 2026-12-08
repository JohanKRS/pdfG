package com.johankrs.pdfg.reader

import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PostAdd
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.SaveAs
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.johankrs.pdfg.KeyRouter
import com.johankrs.pdfg.data.AppStore
import com.johankrs.pdfg.data.Shortcut
import com.johankrs.pdfg.data.ShortcutAction
import com.johankrs.pdfg.pdf.PtF
import com.johankrs.pdfg.ui.findActivity
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date
import kotlin.math.roundToInt

fun Shortcut.matches(e: KeyEvent) =
    keyCode == e.keyCode && ctrl == e.isCtrlPressed && shift == e.isShiftPressed && alt == e.isAltPressed

@OptIn(ExperimentalMaterial3Api::class, FlowPreview::class)
@Composable
fun ReaderScreen(vm: ReaderViewModel, onBack: () -> Unit, onOpenSettings: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val data by AppStore.data.collectAsState()
    val settings = data.settings
    val snackbar = remember { SnackbarHostState() }
    val listState = rememberLazyListState()
    val hScroll = rememberScrollState()

    var zoom by remember { mutableFloatStateOf(1f) }
    var settledZoom by remember { mutableFloatStateOf(1f) }
    LaunchedEffect(Unit) {
        snapshotFlow { zoom }.debounce(250).collect { settledZoom = it }
    }

    var searchOpen by remember { mutableStateOf(false) }
    var showBookmarks by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var textRequest by remember { mutableStateOf<Pair<Int, PtF>?>(null) }
    val searchFocus = remember { FocusRequester() }

    val goBack = {
        vm.saveIfDirty()
        onBack()
    }
    BackHandler {
        when {
            searchOpen -> { searchOpen = false; vm.clearSearch(); KeyRouter.textFieldFocused = false }
            else -> goBack()
        }
    }

    // Tela sempre ligada enquanto o documento está aberto (se ativado).
    DisposableEffect(settings.keepScreenOn) {
        val window = ctx.findActivity()?.window
        if (settings.keepScreenOn) window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }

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
            }
        }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs); vm.rememberPage(currentPage) }
    }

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
                if (e.keyCode == KeyEvent.KEYCODE_ESCAPE) {
                    searchOpen = false; vm.clearSearch(); KeyRouter.textFieldFocused = false; return@handler true
                }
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
                    ShortcutAction.SEARCH -> { searchOpen = true; scope.launch { runCatching { searchFocus.requestFocus() } } }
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
                KeyEvent.KEYCODE_ESCAPE -> {
                    when {
                        vm.selection != null -> { vm.clearSelection(); true }
                        vm.tool != null -> { vm.tool = null; true }
                        else -> false
                    }
                }
                else -> false
            }
        }
        onDispose { KeyRouter.handler = null; KeyRouter.textFieldFocused = false }
    }

    val bookmarks = data.bookmarks[if (vm.state == LoadState.Ready) vm.uri.toString() else ""].orEmpty()
    val pageBookmarked = bookmarks.any { it.page == currentPage }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            Column {
                TopAppBar(
                    navigationIcon = { IconButton(onClick = goBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Voltar") } },
                    title = {
                        Column {
                            Text(vm.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                            if (vm.state == LoadState.Ready) {
                                val status = when {
                                    vm.saving -> "Salvando…"
                                    vm.dirty -> "Alterações não salvas"
                                    vm.lastSavedAt > 0 -> "Salvo às " + DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(vm.lastSavedAt))
                                    else -> ""
                                }
                                Text(
                                    "Página ${currentPage + 1} de ${vm.pages.size}" + if (status.isNotEmpty()) " · $status" else "",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    },
                    actions = {
                        if (vm.state == LoadState.Ready) {
                            IconButton(onClick = { searchOpen = !searchOpen; if (!searchOpen) { vm.clearSearch(); KeyRouter.textFieldFocused = false } }) {
                                Icon(Icons.Filled.Search, "Procurar")
                            }
                            IconButton(onClick = { AppStore.toggleBookmark(vm.uri.toString(), currentPage) }) {
                                Icon(if (pageBookmarked) Icons.Filled.Bookmark else Icons.Filled.BookmarkBorder, "Marcar página")
                            }
                            IconButton(onClick = { showBookmarks = true }) { Icon(Icons.Filled.Bookmarks, "Bookmarks") }
                            IconButton(onClick = { vm.undo() }, enabled = vm.canUndo) { Icon(Icons.AutoMirrored.Filled.Undo, "Desfazer") }
                            IconButton(onClick = { vm.redo() }, enabled = vm.canRedo) { Icon(Icons.AutoMirrored.Filled.Redo, "Refazer") }
                            Box {
                                IconButton(onClick = { menuOpen = true }) { Icon(Icons.Filled.MoreVert, "Mais") }
                                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                    DropdownMenuItem(text = { Text("Salvar agora") }, leadingIcon = { Icon(Icons.Filled.Save, null) },
                                        onClick = { menuOpen = false; vm.saveNow() })
                                    DropdownMenuItem(text = { Text("Salvar como…") }, leadingIcon = { Icon(Icons.Filled.SaveAs, null) },
                                        onClick = { menuOpen = false; saveAsLauncher.launch(vm.title) })
                                    DropdownMenuItem(text = { Text("Inserir página em branco depois desta") },
                                        leadingIcon = { Icon(Icons.Filled.PostAdd, null) },
                                        onClick = { menuOpen = false; vm.insertBlankPage(currentPage) })
                                    HorizontalDivider()
                                    DropdownMenuItem(text = { Text("Configurações") }, leadingIcon = { Icon(Icons.Filled.Settings, null) },
                                        onClick = { menuOpen = false; vm.saveIfDirty(); onOpenSettings() })
                                }
                            }
                        }
                    },
                )
                AnimatedVisibility(searchOpen) {
                    SearchBar(vm, searchFocus) { searchOpen = false; vm.clearSearch(); KeyRouter.textFieldFocused = false }
                }
            }
        },
    ) { pad ->
        Box(Modifier.fillMaxSize().padding(pad)) {
            when (val st = vm.state) {
                LoadState.Loading -> Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator()
                    Text("Abrindo…", Modifier.padding(top = 12.dp))
                }
                is LoadState.Failed -> Column(Modifier.align(Alignment.Center).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Não foi possível abrir o documento", style = MaterialTheme.typography.titleMedium)
                    Text(st.message, Modifier.padding(vertical = 8.dp))
                    Button(onClick = onBack) { Text("Voltar") }
                }
                LoadState.Ready -> {
                    PagesArea(
                        vm = vm,
                        listState = listState,
                        hScroll = hScroll,
                        zoom = zoom,
                        settledZoom = settledZoom,
                        stylusOnly = settings.stylusOnly,
                        onZoom = { zoom = it },
                        onTextRequest = { p, pt -> textRequest = p to pt },
                    )
                    AnnotationToolbar(
                        vm,
                        Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(12.dp),
                    )
                }
            }
        }
    }

    textRequest?.let { (page, pt) ->
        TextBlockDialog(
            initialColor = vm.penColor,
            onDismiss = { textRequest = null },
            onConfirm = { choice ->
                textRequest = null
                vm.pages.getOrNull(page)?.let { geom ->
                    vm.addText(page, textRect(geom, pt, choice), choice.text, choice.size, choice.color, choice.bold, choice.italic)
                }
            },
        )
    }

    if (showBookmarks) {
        BookmarksSheet(
            uri = vm.uri.toString(),
            onDismiss = { showBookmarks = false },
            onGo = { p -> showBookmarks = false; scope.launch { listState.scrollToItem(p.coerceIn(0, (vm.pages.size - 1).coerceAtLeast(0))) } },
        )
    }
}

@Composable
private fun PagesArea(
    vm: ReaderViewModel,
    listState: androidx.compose.foundation.lazy.LazyListState,
    hScroll: androidx.compose.foundation.ScrollState,
    zoom: Float,
    settledZoom: Float,
    stylusOnly: Boolean,
    onZoom: (Float) -> Unit,
    onTextRequest: (Int, PtF) -> Unit,
) {
    val density = LocalDensity.current
    val zoomState = rememberUpdatedState(zoom)
    BoxWithConstraints(
        Modifier.fillMaxSize()
            // Gesto com dois dedos: zoom + rolagem (funciona com qualquer ferramenta ativa).
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    do {
                        val ev = awaitPointerEvent(PointerEventPass.Initial)
                        if (ev.changes.count { it.pressed } >= 2) {
                            val z = ev.calculateZoom()
                            val pan = ev.calculatePan()
                            val c = ev.calculateCentroid(useCurrent = true)
                            val old = zoomState.value
                            val nz = (old * z).coerceIn(0.5f, 5f)
                            val f = nz / old
                            if (f != 1f) {
                                onZoom(nz)
                                listState.dispatchRawDelta((listState.firstVisibleItemScrollOffset + c.y) * (f - 1f))
                                hScroll.dispatchRawDelta((hScroll.value + c.x) * (f - 1f))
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
        Box(Modifier.fillMaxSize().horizontalScroll(hScroll)) {
            LazyColumn(
                state = listState,
                modifier = Modifier.width(with(density) { contentW.toDp() }).fillMaxHeight(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(top = 8.dp, bottom = 120.dp),
            ) {
                itemsIndexed(vm.pages, key = { i, _ -> "${vm.globalVersion}:$i" }) { i, geom ->
                    Surface(shadowElevation = 2.dp) {
                        PageView(vm, i, geom, pageW, renderW, stylusOnly, onTextRequest)
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchBar(vm: ReaderViewModel, focus: FocusRequester, onClose: () -> Unit) {
    var q by remember { mutableStateOf(vm.searchQuery) }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Surface(tonalElevation = 3.dp) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            TextField(
                value = q, onValueChange = { q = it },
                modifier = Modifier.weight(1f).focusRequester(focus).onFocusChanged { KeyRouter.textFieldFocused = it.isFocused },
                singleLine = true,
                placeholder = { Text("Procurar no documento") },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = {
                    if (q == vm.searchQuery && vm.searchHits.isNotEmpty()) vm.nextHit(true) else vm.runSearch(q)
                }),
            )
            val total = vm.searchHits.size
            Text(
                when {
                    vm.searching && total == 0 -> "Procurando…"
                    total > 0 -> "${vm.searchIndex + 1}/$total" + if (vm.searching) "…" else ""
                    else -> ""
                },
                Modifier.padding(horizontal = 8.dp),
            )
            IconButton(onClick = { vm.nextHit(false) }, enabled = total > 0) { Icon(Icons.Filled.KeyboardArrowUp, "Anterior") }
            IconButton(onClick = { vm.nextHit(true) }, enabled = total > 0) { Icon(Icons.Filled.KeyboardArrowDown, "Próximo") }
            IconButton(onClick = onClose) { Icon(Icons.Filled.Close, "Fechar busca") }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BookmarksSheet(uri: String, onDismiss: () -> Unit, onGo: (Int) -> Unit) {
    val data by AppStore.data.collectAsState()
    val list = data.bookmarks[uri].orEmpty()
    var editing by remember { mutableStateOf<Int?>(null) }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Text("Bookmarks", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
        if (list.isEmpty()) {
            Text(
                "Nenhuma página marcada. Use o ícone de marcador no topo (ou Ctrl+B) para marcar a página atual.",
                Modifier.padding(24.dp),
            )
        }
        androidx.compose.foundation.lazy.LazyColumn(contentPadding = PaddingValues(bottom = 32.dp)) {
            items(list.size) { idx ->
                val b = list[idx]
                ListItem(
                    modifier = Modifier.padding(horizontal = 8.dp).clickable { onGo(b.page) },
                    leadingContent = { Icon(Icons.Filled.Bookmark, null, tint = MaterialTheme.colorScheme.primary) },
                    headlineContent = { Text(b.label.ifBlank { "Página ${b.page + 1}" }) },
                    supportingContent = { if (b.label.isNotBlank()) Text("Página ${b.page + 1}") },
                    trailingContent = {
                        Row {
                            IconButton(onClick = { editing = b.page }) { Icon(Icons.Filled.Edit, "Renomear") }
                            IconButton(onClick = { AppStore.toggleBookmark(uri, b.page) }) { Icon(Icons.Filled.Delete, "Remover") }
                        }
                    },
                )
            }
        }
    }
    editing?.let { page ->
        var label by remember(page) { mutableStateOf(list.firstOrNull { it.page == page }?.label ?: "") }
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text("Nome do bookmark") },
            text = { OutlinedTextField(label, { label = it }, singleLine = true, placeholder = { Text("Página ${page + 1}") }) },
            confirmButton = { TextButton(onClick = { AppStore.renameBookmark(uri, page, label.trim()); editing = null }) { Text("Salvar") } },
            dismissButton = { TextButton(onClick = { editing = null }) { Text("Cancelar") } },
        )
    }
}
