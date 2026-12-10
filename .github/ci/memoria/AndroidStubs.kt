package android.graphics

class Bitmap private constructor(val width: Int, val height: Int) {
    enum class Config { ARGB_8888 }
    enum class CompressFormat { JPEG, PNG }
    companion object {
        @JvmStatic fun createBitmap(w: Int, h: Int, c: Config): Bitmap = Bitmap(w, h)
    }
    var erase = 0
    fun eraseColor(c: Int) { erase = c }
}

object Color {
    const val WHITE: Int = -1
    const val TRANSPARENT: Int = 0
}
