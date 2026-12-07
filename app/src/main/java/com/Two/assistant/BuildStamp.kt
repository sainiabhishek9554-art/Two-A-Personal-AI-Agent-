package com.Two.assistant

import android.os.Build
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object BuildStamp {
    const val VERSION_NAME = "1.0.0"
    const val VERSION_CODE = 1
    const val ASSISTANT_NAME_DEFAULT = "Two"
    val BUILD_TIME: String = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date())
    
    // Configurable flavor state: direct (full Accessibility & Social) or play (Google Play safe stubs)
    var currentFlavor: String = "direct"
        private set

    fun setFlavor(flavor: String) {
        currentFlavor = if (flavor.equals("play", ignoreCase = true)) "play" else "direct"
    }

    val isDirect: Boolean get() = currentFlavor == "direct"

    val summary: String
        get() = "Two AI v$VERSION_NAME ($VERSION_CODE) • Flavor: ${currentFlavor.uppercase()} • Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"
}
