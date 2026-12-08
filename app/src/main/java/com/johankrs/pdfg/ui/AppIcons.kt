package com.johankrs.pdfg.ui

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.johankrs.pdfg.MainActivity
import com.johankrs.pdfg.R

/**
 * Cores do ícone "Pilha" (pe/de/fe). Cada uma é um <activity-alias> no AndroidManifest,
 * e só uma fica ativa por vez. A primeira é a padrão (enabled="true" no manifest).
 * Os arquivos de ícone são gerados a partir do mesmo desenho; mudar aqui exige mudar o manifest.
 */
enum class AppIcon(val alias: String, val label: String, @DrawableRes val bg: Int, @DrawableRes val fg: Int) {
    CONTRASTE("IconContraste", "Contraste", R.drawable.ic_launcher_bg_contraste, R.drawable.ic_launcher_fg_contraste),
    LARANJA("IconLaranja", "Laranja", R.drawable.ic_launcher_bg_laranja, R.drawable.ic_launcher_fg_laranja),
    AMARELO("IconAmarelo", "Amarelo", R.drawable.ic_launcher_bg_amarelo, R.drawable.ic_launcher_fg_amarelo),
    BRANCO("IconBranco", "Branco", R.drawable.ic_launcher_bg_branco, R.drawable.ic_launcher_fg_branco),
    SELVA("IconSelva", "Selva", R.drawable.ic_launcher_bg_selva, R.drawable.ic_launcher_fg_selva),
    FOLHA("IconFolha", "Folha", R.drawable.ic_launcher_bg_folha, R.drawable.ic_launcher_fg_folha),
    AZUL("IconAzul", "Azul", R.drawable.ic_launcher_bg_azul, R.drawable.ic_launcher_fg_azul);

    companion object { val DEFAULT = entries.first() }
}

object AppIconSwitcher {
    // Os aliases são declarados relativos ao namespace (o pacote da MainActivity),
    // que pode ser diferente do applicationId.
    private val NAMESPACE = MainActivity::class.java.name.substringBeforeLast('.')

    private fun component(ctx: Context, icon: AppIcon) = ComponentName(ctx.packageName, "$NAMESPACE.${icon.alias}")

    fun current(ctx: Context): AppIcon {
        val pm = ctx.packageManager
        return AppIcon.entries.firstOrNull { icon ->
            when (pm.getComponentEnabledSetting(component(ctx, icon))) {
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
                PackageManager.COMPONENT_ENABLED_STATE_DEFAULT -> icon == AppIcon.DEFAULT
                else -> false
            }
        } ?: AppIcon.DEFAULT
    }

    /** Ativa o ícone escolhido antes de desativar os outros, para o app nunca ficar sem ícone. */
    fun set(ctx: Context, icon: AppIcon) {
        if (current(ctx) == icon) return
        val pm = ctx.packageManager
        runCatching {
            pm.setComponentEnabledSetting(component(ctx, icon), PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP)
            AppIcon.entries.filter { it != icon }.forEach {
                pm.setComponentEnabledSetting(component(ctx, it), PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP)
            }
        }
    }
}

/** Seção "Ícone do app" para a tela de Configurações. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AppIconSection(modifier: Modifier = Modifier, showHeader: Boolean = true) {
    val ctx = LocalContext.current
    var current by remember { mutableStateOf(AppIconSwitcher.current(ctx)) }
    Column(modifier.fillMaxWidth()) {
        if (showHeader) {
            Text("Ícone do app", style = MaterialTheme.typography.titleLarge, color = Pd.c.text)
            Text(
                "Escolha a cor do ícone na tela inicial. A troca pode levar alguns segundos para aparecer.",
                style = MaterialTheme.typography.bodyMedium, color = Pd.c.muted,
                modifier = Modifier.padding(top = 4.dp, bottom = 12.dp),
            )
        } else {
            Text(
                "Ícone do app", style = MaterialTheme.typography.labelMedium, color = Pd.c.text,
                modifier = Modifier.padding(bottom = 8.dp),
            )
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            AppIcon.entries.forEach { icon ->
                val selected = icon == current
                Column(
                    Modifier.width(76.dp).selectable(selected = selected, role = Role.RadioButton) {
                        AppIconSwitcher.set(ctx, icon)
                        current = AppIconSwitcher.current(ctx)
                    },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    AppIconPreview(icon, selected)
                    Text(
                        icon.label, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        }
    }
}

/** Prévia do ícone adaptável: mostra a área visível (72 de 108) num quadrado arredondado. */
@Composable
fun AppIconPreview(icon: AppIcon, selected: Boolean = false, size: Dp = 56.dp) {
    val ring = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent
    val shape = RoundedCornerShape(30)
    Box(Modifier.size(size + 10.dp).border(3.dp, ring, RoundedCornerShape(34)), contentAlignment = Alignment.Center) {
        Box(Modifier.size(size).clip(shape)) {
            listOf(icon.bg, icon.fg).forEach { res ->
                Image(
                    painterResource(res), contentDescription = null, contentScale = ContentScale.FillBounds,
                    modifier = Modifier.fillMaxSize().graphicsLayer { scaleX = 1.5f; scaleY = 1.5f },
                )
            }
        }
    }
}
