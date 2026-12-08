package com.johankrs.pdfg.library

import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.johankrs.pdfg.data.AppStore
import com.johankrs.pdfg.data.DocFiles
import com.johankrs.pdfg.data.RecentDoc
import com.johankrs.pdfg.ui.DocBadge
import com.johankrs.pdfg.ui.Pd
import com.johankrs.pdfg.ui.PdButton
import com.johankrs.pdfg.ui.PdButtonStyle
import com.johankrs.pdfg.ui.PdCircleButton
import com.johankrs.pdfg.ui.PdLogo
import com.johankrs.pdfg.ui.PdProgress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.NumberFormat
import java.util.Locale

/** Larguras do layout: tablet deitado, tablet em pé e celular. */
private enum class LibSize { WIDE, MEDIUM, NARROW }

private enum class LibTab(val label: String) { RECENTES("Recentes"), MARCADORES("Marcadores"), AJUSTES("Ajustes") }

private val ptBR = Locale("pt", "BR")
fun fmtInt(n: Int): String = NumberFormat.getIntegerInstance(ptBR).format(n)

@Composable
fun LibraryScreen(onOpen: (String) -> Unit, onOpenSettings: () -> Unit) {
    val ctx = LocalContext.current
    val c = Pd.c
    val data by AppStore.data.collectAsState()
    var tab by rememberSaveable { mutableStateOf(LibTab.RECENTES) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                ctx.contentResolver.takePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            }.recoverCatching {
                ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            onOpen(uri.toString())
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(c.background).statusBarsPadding().navigationBarsPadding()) {
        val size = when {
            maxWidth >= 1000.dp -> LibSize.WIDE
            maxWidth >= 600.dp -> LibSize.MEDIUM
            else -> LibSize.NARROW
        }
        val wide = size == LibSize.WIDE
        Column(
            Modifier.align(Alignment.TopCenter).widthIn(max = 1100.dp).fillMaxWidth()
                .padding(horizontal = if (size == LibSize.NARROW) 16.dp else 28.dp),
        ) {
            // Cabeçalho: marca, abas, busca e "Abrir PDF"
            Row(Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                PdLogo()
                if (wide) {
                    Spacer(Modifier.width(28.dp))
                    Tabs(tab) { t -> if (t == LibTab.AJUSTES) onOpenSettings() else tab = t }
                }
                Spacer(Modifier.weight(1f))
                PdCircleButton(if (searching) Icons.Filled.Close else Icons.Filled.Search, "Procurar", onClick = {
                    searching = !searching; if (!searching) query = ""
                })
                Spacer(Modifier.width(10.dp))
                if (size == LibSize.NARROW) {
                    // Celular: só o "+" (o texto inteiro empurrava o botão para fora da tela).
                    PdCircleButton(
                        Icons.Filled.Add, "Abrir PDF", onClick = { picker.launch(arrayOf("application/pdf")) },
                        size = 46.dp, tint = Pd.c.onPrimary, background = Pd.c.primary,
                    )
                } else {
                    PdButton("Abrir PDF", onClick = { picker.launch(arrayOf("application/pdf")) }, leading = Icons.Filled.Add)
                }
            }
            if (!wide) {
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(bottom = 10.dp)) {
                    Tabs(tab, spacing = if (size == LibSize.NARROW) 18.dp else 24.dp) { t ->
                        if (t == LibTab.AJUSTES) onOpenSettings() else tab = t
                    }
                }
            }
            if (searching) {
                SearchField(query) { query = it }
                Spacer(Modifier.height(12.dp))
            }
            when (tab) {
                LibTab.MARCADORES -> BookmarksTab(query, onOpen)
                else -> RecentsTab(data.recents, query, size, onOpen, onOpenFile = { picker.launch(arrayOf("application/pdf")) })
            }
        }
    }
}

@Composable
private fun Tabs(current: LibTab, spacing: Dp = 24.dp, onSelect: (LibTab) -> Unit) {
    val c = Pd.c
    Row(horizontalArrangement = Arrangement.spacedBy(spacing)) {
        LibTab.entries.forEach { t ->
            val sel = t == current
            Column(Modifier.clickable { onSelect(t) }.padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(t.label, style = MaterialTheme.typography.titleMedium, color = if (sel) c.text else c.muted)
                Spacer(Modifier.height(4.dp))
                Box(Modifier.width(if (sel) 60.dp else 0.dp).height(3.dp).background(if (sel) c.primary else Color.Transparent))
            }
        }
    }
}

@Composable
private fun SearchField(value: String, onChange: (String) -> Unit) {
    val c = Pd.c
    BasicTextField(
        value = value, onValueChange = onChange, singleLine = true,
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = c.text),
        cursorBrush = SolidColor(c.primary),
        modifier = Modifier.fillMaxWidth(),
        decorationBox = { inner ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(c.surface).padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.Search, null, tint = c.muted, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                Box(Modifier.weight(1f)) {
                    if (value.isEmpty()) Text("Procurar pelo nome do PDF", color = c.muted, style = MaterialTheme.typography.bodyLarge)
                    inner()
                }
            }
        },
    )
}

@Composable
private fun RecentsTab(recents: List<RecentDoc>, query: String, size: LibSize, onOpen: (String) -> Unit, onOpenFile: () -> Unit) {
    val ctx = LocalContext.current
    val c = Pd.c
    val list = if (query.isBlank()) recents else recents.filter { it.name.contains(query, ignoreCase = true) }
    var totalBytes by remember { mutableLongStateOf(0L) }
    LaunchedEffect(recents) {
        totalBytes = withContext(Dispatchers.IO) { recents.sumOf { DocFiles.workFile(ctx, it.uri).length() } }
    }

    if (recents.isEmpty()) {
        Column(Modifier.fillMaxWidth().padding(top = 80.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Nenhum PDF por aqui ainda", style = MaterialTheme.typography.headlineMedium, color = c.text)
            Spacer(Modifier.height(8.dp))
            Text("Abra um PDF para começar a estudar.", style = MaterialTheme.typography.bodyLarge, color = c.muted)
            Spacer(Modifier.height(20.dp))
            PdButton("Abrir PDF", onClick = onOpenFile, leading = Icons.Filled.Add)
        }
        return
    }

    LazyColumn(contentPadding = PaddingValues(bottom = 40.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (query.isBlank()) {
            item(key = "hero") { ContinueCard(recents.first(), size) { onOpen(recents.first().uri) } }
        }
        item(key = "header") {
            Row(Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 6.dp), verticalAlignment = Alignment.Bottom) {
                Text("Recentes", style = MaterialTheme.typography.headlineSmall, color = c.text, modifier = Modifier.weight(1f))
                Text(
                    "${recents.size} PDFs" + if (totalBytes > 0) " · ${humanSize(totalBytes)}" else "",
                    style = MaterialTheme.typography.labelMedium, color = c.muted,
                )
            }
        }
        itemsIndexed(list, key = { _, r -> r.uri }) { i, r -> RecentRow(r, i, size) { onOpen(r.uri) } }
    }
}

fun humanSize(bytes: Long): String {
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb >= 1024) String.format(ptBR, "%.1f GB", mb / 1024) else String.format(ptBR, "%.0f MB", mb)
}

private fun progressOf(r: RecentDoc): Float =
    if (r.pageCount <= 0) 0f else ((r.lastPage + 1).toFloat() / r.pageCount).coerceIn(0f, 1f)

@Composable
private fun ContinueCard(r: RecentDoc, size: LibSize, onContinue: () -> Unit) {
    val ctx = LocalContext.current
    val c = Pd.c
    val thumbVersion by DocFiles.thumbsVersion.collectAsState()
    val thumb by produceState<ImageBitmap?>(null, r.uri, r.lastOpened, thumbVersion) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val f = DocFiles.thumbFile(ctx, r.uri)
                if (f.exists()) BitmapFactory.decodeFile(f.absolutePath)?.asImageBitmap() else null
            }.getOrNull()
        }
    }
    val pct = progressOf(r)
    val wide = size == LibSize.WIDE
    val thumbnail: @Composable () -> Unit = {
        Box(
            Modifier.rotate(-6f).size(width = 76.dp, height = 96.dp)
                .shadow(6.dp, RoundedCornerShape(6.dp)).clip(RoundedCornerShape(6.dp)).background(Color.White),
        ) {
            thumb?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        }
    }
    Box(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(c.surface).clickable(onClick = onContinue),
    ) {
        if (!c.dark && size != LibSize.NARROW) Leaves(Modifier.align(Alignment.CenterEnd).size(width = 180.dp, height = 150.dp))
        Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 22.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("CONTINUAR LENDO", style = MaterialTheme.typography.labelMedium, color = c.primaryText, letterSpacing = 0.6.sp)
                Spacer(Modifier.height(4.dp))
                Text(
                    r.name.removeSuffix(".pdf"),
                    style = if (size == LibSize.NARROW) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.displaySmall,
                    color = c.text, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Pág. ${fmtInt(r.lastPage + 1)}", style = MaterialTheme.typography.titleMedium, color = c.text)
                    if (r.pageCount > 0) Text(" / ${fmtInt(r.pageCount)}", style = MaterialTheme.typography.titleMedium, color = c.muted)
                    if (r.pageCount > 0) {
                        Spacer(Modifier.width(14.dp))
                        PdProgress(pct, Modifier.weight(1f, fill = false).widthIn(max = 260.dp).fillMaxWidth())
                        Spacer(Modifier.width(14.dp))
                        Text("${(pct * 100).toInt()}%", style = MaterialTheme.typography.titleMedium, color = c.primaryText)
                    }
                }
                if (!wide) {
                    Spacer(Modifier.height(16.dp))
                    PdButton("Continuar", onClick = onContinue, style = PdButtonStyle.INVERSE, trailing = Icons.AutoMirrored.Filled.ArrowForward, height = 48.dp)
                }
            }
            if (wide) {
                Spacer(Modifier.width(20.dp))
                PdButton("Continuar", onClick = onContinue, style = PdButtonStyle.INVERSE, trailing = Icons.AutoMirrored.Filled.ArrowForward, height = 52.dp)
            }
            if (size != LibSize.NARROW) {
                Spacer(Modifier.width(24.dp))
                thumbnail()
            }
        }
    }
}

/** Folhagem decorativa do tema claro (atrás da miniatura do "Continuar lendo"). */
@Composable
private fun Leaves(modifier: Modifier) {
    val c = Pd.c
    Canvas(modifier) {
        fun leaf(cx: Float, cy: Float, len: Float, wid: Float, angle: Float, color: Color) {
            rotate(angle, pivot = Offset(cx, cy)) {
                val p = Path().apply {
                    moveTo(cx, cy)
                    quadraticTo(cx + len * 0.5f, cy - wid, cx + len, cy)
                    quadraticTo(cx + len * 0.5f, cy + wid, cx, cy)
                    close()
                }
                drawPath(p, color)
                drawLine(Color.White.copy(alpha = 0.35f), Offset(cx, cy), Offset(cx + len * 0.95f, cy), strokeWidth = 2f)
            }
        }
        val w = size.width; val h = size.height
        leaf(w * 0.55f, h * 0.15f, w * 0.55f, h * 0.22f, -35f, Color(0xFF1D7A45))
        leaf(w * 0.45f, h * 0.55f, w * 0.6f, h * 0.2f, 10f, Color(0xFF14532F))
        leaf(w * 0.5f, h * 0.95f, w * 0.55f, h * 0.22f, -20f, c.secondary)
    }
}

/** Um PDF da lista. Segurar o item (ou tocar no ⋮) abre as opções, como tirar da lista. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RecentRow(r: RecentDoc, index: Int, size: LibSize, onClick: () -> Unit) {
    val c = Pd.c
    var menu by remember { mutableStateOf(false) }
    val pct = progressOf(r)
    val wide = size == LibSize.WIDE
    Box {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.surface)
                .combinedClickable(onLongClickLabel = "Opções", onLongClick = { menu = true }, onClick = onClick)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DocBadge(r.name, index)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(r.name.removeSuffix(".pdf"), style = MaterialTheme.typography.titleMedium, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (!wide) Text(meta(r), style = MaterialTheme.typography.bodySmall, color = c.muted, maxLines = 1)
            }
            if (wide) {
                Text(meta(r), style = MaterialTheme.typography.bodyMedium, color = c.muted, maxLines = 1)
                Spacer(Modifier.width(24.dp))
            }
            if (size != LibSize.NARROW) {
                Spacer(Modifier.width(12.dp))
                PdProgress(pct, Modifier.width(52.dp), height = 5.dp)
                Spacer(Modifier.width(12.dp))
            }
            Text(
                "${(pct * 100).toInt()}%", style = MaterialTheme.typography.labelLarge, color = c.text,
                modifier = Modifier.width(44.dp), textAlign = TextAlign.End,
            )
            Spacer(Modifier.width(4.dp))
            Box {
                Box(
                    Modifier.size(40.dp).clip(CircleShape).clickable(onClickLabel = "Mais opções") { menu = true },
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Filled.MoreVert, "Mais opções", tint = c.text, modifier = Modifier.size(24.dp)) }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text("Abrir", style = MaterialTheme.typography.titleSmall) },
                        leadingIcon = { Icon(Icons.AutoMirrored.Filled.ArrowForward, null) },
                        onClick = { menu = false; onClick() },
                    )
                    DropdownMenuItem(
                        text = {
                            Column {
                                Text("Tirar da lista", style = MaterialTheme.typography.titleSmall)
                                Text("O arquivo continua no aparelho.", style = MaterialTheme.typography.bodySmall, color = c.muted)
                            }
                        },
                        leadingIcon = { Icon(Icons.Filled.Close, null) },
                        onClick = { menu = false; AppStore.removeRecent(r.uri) },
                    )
                }
            }
        }
    }
}

private fun meta(r: RecentDoc): String {
    val pages = if (r.pageCount > 0) "${fmtInt(r.pageCount)} págs · " else ""
    val ago = DateUtils.getRelativeTimeSpanString(r.lastOpened, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString()
    return pages + ago.lowercase(ptBR)
}

@Composable
private fun BookmarksTab(query: String, onOpen: (String) -> Unit) {
    val c = Pd.c
    val data by AppStore.data.collectAsState()
    val groups = data.recents.mapNotNull { r ->
        val marks = data.bookmarks[r.uri].orEmpty().filter {
            query.isBlank() || it.label.contains(query, true) || r.name.contains(query, true)
        }
        if (marks.isEmpty()) null else r to marks
    }
    if (groups.isEmpty()) {
        Column(Modifier.fillMaxWidth().padding(top = 80.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Nenhum marcador ainda", style = MaterialTheme.typography.headlineMedium, color = c.text)
            Spacer(Modifier.height(8.dp))
            Text("No leitor, toque no marcador do topo (ou Ctrl+B) para marcar a página.", style = MaterialTheme.typography.bodyLarge, color = c.muted)
        }
        return
    }
    LazyColumn(contentPadding = PaddingValues(bottom = 40.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        groups.forEach { (r, marks) ->
            item(key = "h:" + r.uri) {
                Text(r.name.removeSuffix(".pdf"), style = MaterialTheme.typography.titleLarge, color = c.text,
                    modifier = Modifier.padding(top = 14.dp, bottom = 4.dp))
            }
            marks.forEach { m ->
                item(key = "m:" + r.uri + ":" + m.page) {
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(c.surface)
                            .clickable {
                                AppStore.setLastPage(r.uri, m.page)
                                onOpen(r.uri)
                            }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Filled.Bookmark, null, tint = c.primary, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(10.dp))
                        Text(m.label.ifBlank { "Página ${fmtInt(m.page + 1)}" }, style = MaterialTheme.typography.titleSmall, color = c.text, modifier = Modifier.weight(1f))
                        Text("p. ${fmtInt(m.page + 1)}", style = MaterialTheme.typography.labelMedium, color = c.muted)
                    }
                }
            }
        }
    }
}
