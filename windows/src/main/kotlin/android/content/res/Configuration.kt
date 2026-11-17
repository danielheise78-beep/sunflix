package android.content.res

class Configuration {
    companion object {
        const val UI_MODE_TYPE_MASK = 0x0f
        const val UI_MODE_TYPE_NORMAL = 0x01
        const val UI_MODE_TYPE_TELEVISION = 0x04
        const val UI_MODE_NIGHT_MASK = 0x30
        const val UI_MODE_NIGHT_YES = 0x20
        const val ORIENTATION_LANDSCAPE = 2
    }
    var uiMode: Int = UI_MODE_TYPE_NORMAL or UI_MODE_NIGHT_YES
    var screenWidthDp: Int = 1600
    var screenHeightDp: Int = 900
    var smallestScreenWidthDp: Int = 900
    var densityDpi: Int = 160
    var orientation: Int = ORIENTATION_LANDSCAPE
    var fontScale: Float = 1f
}

class DisplayMetrics {
    var density: Float = 1f
    var widthPixels: Int = 1920
    var heightPixels: Int = 1080
}

class Resources {
    companion object { val instance = Resources() }
    val configuration = Configuration()
    val displayMetrics = DisplayMetrics()
}
