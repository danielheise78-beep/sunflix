package androidx.compose.ui.platform

import android.content.AppContext
import android.content.Context
import android.content.res.Configuration
import androidx.compose.runtime.staticCompositionLocalOf

/** Unter Windows: die App-Instanz bzw. die Fenstergröße in dp. */
val LocalContext = staticCompositionLocalOf<Context> { AppContext }
val LocalConfiguration = staticCompositionLocalOf { Configuration() }
