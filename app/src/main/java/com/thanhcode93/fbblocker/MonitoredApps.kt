package com.thanhcode93.fbblocker

/**
 * The set of packages that count as "inside Facebook or TikTok" for the purpose of the
 * auto on/off Accessibility feature. Kept in sync with the `packageNames` list in
 * res/xml/accessibility_service_config.xml (that list controls which apps the
 * Accessibility Service itself receives events for; this one controls which foreground
 * app should trigger ForegroundAppWatcherService to turn the service ON).
 */
object MonitoredApps {
    val PACKAGES = setOf(
        "com.facebook.katana",
        "com.facebook.lite",
        "com.facebook.mlite",
        "com.zhiliaoapp.musically",
        "com.ss.android.ugc.trill"
    )
}
