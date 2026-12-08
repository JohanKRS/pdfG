package com.johankrs.pdfg.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.TextFieldColors
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Cartão do D3: superfície arredondada, sem sombra. */
@Composable
fun PdCard(
    modifier: Modifier = Modifier,
    padding: PaddingValues = PaddingValues(18.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(modifier = modifier, color = Pd.c.surface, shape = RoundedCornerShape(22.dp)) {
        Column(Modifier.padding(padding), content = content)
    }
}

enum class PdButtonStyle { PRIMARY, INVERSE, RAISED, DANGER }

/** Botão em pílula: primário (laranja/verde), inverso (branco/preto) ou elevado. */
@Composable
fun PdButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: PdButtonStyle = PdButtonStyle.PRIMARY,
    leading: ImageVector? = null,
    trailing: ImageVector? = null,
    enabled: Boolean = true,
    height: Dp = 46.dp,
) {
    val c = Pd.c
    // Desligado fica cinza de verdade (antes o fundo continuava laranja e só o texto
    // apagava, então o botão parecia escurecer justamente quando ligava).
    val (bg, fg) = when {
        !enabled -> c.raised to c.muted
        style == PdButtonStyle.PRIMARY -> c.primary to c.onPrimary
        style == PdButtonStyle.INVERSE -> c.inverse to c.onInverse
        style == PdButtonStyle.RAISED -> c.raised to c.text
        else -> c.danger to c.onPrimary
    }
    Row(
        modifier
            .height(height)
            .clip(CircleShape)
            .background(bg)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (leading != null) { Icon(leading, null, tint = fg, modifier = Modifier.size(20.dp)); Box(Modifier.width(8.dp)) }
        Text(text, color = fg, style = MaterialTheme.typography.labelLarge, maxLines = 1)
        if (trailing != null) { Box(Modifier.width(8.dp)); Icon(trailing, null, tint = fg, modifier = Modifier.size(20.dp)) }
    }
}

/** Botão redondo com ícone (fundo elevado, ou primário quando [active]). */
@Composable
fun PdCircleButton(
    icon: ImageVector,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    enabled: Boolean = true,
    size: Dp = 40.dp,
    tint: Color? = null,
    background: Color? = null,
) {
    val c = Pd.c
    Box(
        modifier
            .size(size)
            .clip(CircleShape)
            .background(background ?: if (active) c.primary else c.raised)
            .clickable(enabled = enabled, onClick = onClick)
            .alpha(if (enabled) 1f else 0.4f),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, description, tint = tint ?: if (active) c.onPrimary else c.text, modifier = Modifier.size(size * 0.5f))
    }
}

/** Chip de opção: o selecionado fica invertido (branco no escuro, preto no claro). */
@Composable
fun PdChip(text: String, selected: Boolean, onClick: () -> Unit, enabled: Boolean = true, modifier: Modifier = Modifier) {
    val c = Pd.c
    Box(
        modifier
            .height(36.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) c.inverse else c.raised)
            .clickable(enabled = enabled, onClick = onClick)
            .alpha(if (enabled) 1f else 0.45f)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = if (selected) c.onInverse else c.text, style = MaterialTheme.typography.labelMedium, maxLines = 1)
    }
}

@Composable
fun PdSwitch(checked: Boolean, onChange: (Boolean) -> Unit) {
    val c = Pd.c
    Switch(
        checked = checked, onCheckedChange = onChange,
        colors = SwitchDefaults.colors(
            checkedTrackColor = c.primary, checkedThumbColor = c.onPrimary, checkedBorderColor = c.primary,
            uncheckedTrackColor = c.raised, uncheckedThumbColor = c.muted, uncheckedBorderColor = c.track,
        ),
    )
}

/** Título de cartão + interruptor à direita, como no "Salvar sozinho" do mockup. */
@Composable
fun PdCardHeader(title: String, trailing: (@Composable RowScope.() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.titleLarge, color = Pd.c.text, modifier = Modifier.weight(1f))
        trailing?.invoke(this)
    }
}

@Composable
fun PdMuted(text: String, modifier: Modifier = Modifier) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = Pd.c.muted, modifier = modifier)
}

/** Tecla de atalho desenhada (H, Ctrl, Del…). */
@Composable
fun KeyCap(text: String) {
    val c = Pd.c
    Box(
        Modifier
            .padding(start = 4.dp)
            .height(22.dp)
            .clip(RoundedCornerShape(7.dp))
            .background(c.raised)
            .border(BorderStroke(1.dp, c.track), RoundedCornerShape(7.dp))
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = c.text, fontSize = 11.sp, style = MaterialTheme.typography.labelSmall, maxLines = 1)
    }
}

/** Marca do app: quadradinho arredondado + "pedefe". */
@Composable
fun PdLogo(size: Dp = 28.dp) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(size).clip(RoundedCornerShape(size * 0.28f)).background(Pd.c.primary))
        Box(Modifier.width(10.dp))
        Text("pedefe", style = MaterialTheme.typography.headlineMedium, color = Pd.c.text)
    }
}

/** Barra de progresso fina (trilho + preenchimento primário). */
@Composable
fun PdProgress(fraction: Float, modifier: Modifier = Modifier, height: Dp = 8.dp) {
    val c = Pd.c
    Box(modifier.height(height).clip(CircleShape).background(c.track)) {
        Box(
            Modifier
                .fillMaxWidth(fraction.coerceIn(0f, 1f))
                .height(height)
                .clip(CircleShape)
                .background(c.primary),
        )
    }
}

/** Selo com as iniciais de um documento ("Rc", "Lm"…). */
@Composable
fun DocBadge(name: String, index: Int, size: Dp = 34.dp) {
    val c = Pd.c
    val styles = listOf(c.secondary to c.onSecondary, c.primary to c.onPrimary, c.inverse to c.onInverse)
    val (bg, fg) = styles[index.mod(styles.size)]
    val words = name.substringBeforeLast('.').split(' ', '_', '-').filter { it.isNotBlank() && it.first().isLetterOrDigit() }
    val initials = when {
        words.size >= 2 -> "${words[0].first().uppercaseChar()}${words[1].first().lowercaseChar()}"
        words.size == 1 -> words[0].take(2).replaceFirstChar { it.uppercaseChar() }
        else -> "Pd"
    }
    Box(Modifier.size(size).clip(RoundedCornerShape(10.dp)).background(bg), contentAlignment = Alignment.Center) {
        Text(initials, color = fg, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Clip)
    }
}

/** Cores dos campos de texto no D3: fundo elevado, borda primária quando em foco. */
@Composable
fun pdFieldColors(): TextFieldColors {
    val c = Pd.c
    return OutlinedTextFieldDefaults.colors(
        focusedBorderColor = c.primary, unfocusedBorderColor = c.track,
        cursorColor = c.primary, focusedContainerColor = c.raised, unfocusedContainerColor = c.raised,
        focusedTextColor = c.text, unfocusedTextColor = c.text,
        focusedPlaceholderColor = c.muted, unfocusedPlaceholderColor = c.muted,
    )
}
