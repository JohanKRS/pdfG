package com.johankrs.pdfg.data

import kotlinx.serialization.Serializable

@Serializable
data class RecentDoc(
    val uri: String,
    val name: String,
    val lastOpened: Long,
    val lastPage: Int = 0,
    val pageCount: Int = 0,
)

@Serializable
data class Bookmark(
    val page: Int,
    val label: String = "",
    val created: Long = System.currentTimeMillis(),
)

/** Um atalho de teclado: código de tecla do Android + modificadores. */
@Serializable
data class Shortcut(
    val keyCode: Int,
    val ctrl: Boolean = false,
    val shift: Boolean = false,
    val alt: Boolean = false,
)

/** Ações que podem receber atalho configurável. */
enum class ShortcutAction(val label: String) {
    TOGGLE_HIGHLIGHT("Marca-texto"),
    TOGGLE_UNDERLINE("Sublinhar"),
    TOGGLE_STRIKE("Riscar"),
    TOGGLE_PEN("Caneta"),
    TOGGLE_TEXT("Caixa de texto"),
    TOGGLE_SELECT("Selecionar"),
    NEXT_COLOR("Trocar cor"),
    UNDO("Desfazer"),
    REDO("Refazer"),
    SAVE("Salvar agora"),
    SEARCH("Buscar"),
    BOOKMARK("Marcar página"),
}

// Códigos de tecla do Android (android.view.KeyEvent), repetidos aqui para o padrão.
private const val K_B = 30
private const val K_C = 31
private const val K_F = 34
private const val K_H = 36
private const val K_K = 39
private const val K_P = 44
private const val K_S = 47
private const val K_T = 48
private const val K_U = 49
private const val K_V = 50
private const val K_Y = 53
private const val K_Z = 54

fun defaultShortcuts(): Map<String, Shortcut> = mapOf(
    ShortcutAction.TOGGLE_HIGHLIGHT.name to Shortcut(K_H),
    ShortcutAction.TOGGLE_UNDERLINE.name to Shortcut(K_U),
    ShortcutAction.TOGGLE_STRIKE.name to Shortcut(K_K),
    ShortcutAction.TOGGLE_PEN.name to Shortcut(K_P),
    ShortcutAction.TOGGLE_TEXT.name to Shortcut(K_T),
    ShortcutAction.TOGGLE_SELECT.name to Shortcut(K_V),
    ShortcutAction.NEXT_COLOR.name to Shortcut(K_C),
    ShortcutAction.UNDO.name to Shortcut(K_Z, ctrl = true),
    ShortcutAction.REDO.name to Shortcut(K_Y, ctrl = true),
    ShortcutAction.SAVE.name to Shortcut(K_S, ctrl = true),
    ShortcutAction.SEARCH.name to Shortcut(K_F, ctrl = true),
    ShortcutAction.BOOKMARK.name to Shortcut(K_B, ctrl = true),
)

@Serializable
data class Settings(
    /** Cores fixas do destaque (ARGB). */
    val highlightColors: List<Long> = listOf(0xFFFFD60A, 0xFF5BE08A, 0xFF6CB8FF, 0xFFFF9A6B),
    /** Cores fixas da caneta, formas, texto, sublinhado e tachado (ARGB). */
    val penColors: List<Long> = listOf(0xFF212121, 0xFFE53935, 0xFF1E88E5, 0xFF43A047, 0xFF8E24AA),
    val autosaveEnabled: Boolean = true,
    val autosaveMinutes: Int = 3,
    /** Tela acesa no leitor: 0 = segue o sistema; 10/15/20 = minutos sem tocar até apagar. */
    val screenOnMinutes: Int = 0,
    /** "dark" (D3 Contraste), "light" (Selva claro) ou "system". */
    val themeMode: String = "system",
    /** Se ligado, só a caneta (stylus) desenha; o dedo continua rolando a página. */
    val stylusOnly: Boolean = false,
    val shortcuts: Map<String, Shortcut> = defaultShortcuts(),
    val backupEnabled: Boolean = false,
    val backupHours: Int = 12,
    /** Arquivo de backup escolhido no seletor do Android (pode estar no Google Drive). */
    val backupFileUri: String? = null,
    val backupFileName: String = "",
    val lastBackupAt: Long = 0,
    val lastBackupStatus: String = "",
    /** Variações escolhidas segurando o ícone no dock (lembradas entre aberturas). */
    val arrowStyle: String = "OPEN",
    val shapeStyle: String = "OUTLINE",
    val underlineWavy: Boolean = false,
    /** Marca-texto livre (à mão, para páginas escaneadas) em vez de seguir o texto. */
    val highlightFree: Boolean = false,
    /** Números em sequência: 0 pequeno, 1 médio, 2 grande; letras (A, B, C) em vez de números. */
    val numberSize: Int = 1,
    val numberLetters: Boolean = false,
    /** Espessura por ferramenta (nome da ferramenta -> pontos). */
    val toolWidths: Map<String, Float> = emptyMap(),
    /** Tamanho da caixa de texto: 0 P, 1 M, 2 G, 3 GG (relativo à largura da página). */
    val textSizeIndex: Int = 1,
    /** A dica "segure o botão para ver as variações" já apareceu. */
    val toolOptionsHintShown: Boolean = false,
    /** A dica "arraste o item para mover" já apareceu. */
    val moveHintShown: Boolean = false,
)

@Serializable
data class AppData(
    val recents: List<RecentDoc> = emptyList(),
    val bookmarks: Map<String, List<Bookmark>> = emptyMap(),
    val settings: Settings = Settings(),
)
