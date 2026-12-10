package com.johankrs.pdfg.pdf

import android.graphics.Bitmap
import com.artifex.mupdf.fitz.ColorSpace
import com.artifex.mupdf.fitz.DrawDevice
import com.artifex.mupdf.fitz.Pixmap

typealias AndroidDrawDevice = DrawDevice

/** Igual ao AndroidDrawDevice, mas desenhando num Pixmap (desktop). */
fun AndroidDrawDevice(bmp: Bitmap, xo: Int, yo: Int, px0: Int, py0: Int, px1: Int, py1: Int, clear: Boolean = true): DrawDevice {
    val pix = Pixmap(ColorSpace.DeviceBGR, xo + px0, yo + py0, px1 - px0, py1 - py0, true)
    if (clear) pix.clear(255) else pix.clear()
    val dev = DrawDevice(pix)
    // Como o AndroidDrawDevice guarda o Bitmap: o pixmap vive enquanto o device viver.
    keep[dev] = pix
    return dev
}

private val keep = java.util.Collections.synchronizedMap(java.util.WeakHashMap<DrawDevice, Pixmap>())
