package com.johankrs.pdfg

import android.view.KeyEvent

/**
 * Teclado físico: a Activity entrega cada tecla pressionada aqui antes do resto
 * da interface. Assim as setas sempre rolam o documento, independente do foco.
 */
object KeyRouter {
    @Volatile var handler: ((KeyEvent) -> Boolean)? = null
    /** Verdadeiro enquanto um campo de texto (ex.: busca) está com foco. */
    @Volatile var textFieldFocused: Boolean = false

    fun dispatch(event: KeyEvent): Boolean {
        if (event.action != KeyEvent.ACTION_DOWN) return false
        return handler?.invoke(event) ?: false
    }
}
