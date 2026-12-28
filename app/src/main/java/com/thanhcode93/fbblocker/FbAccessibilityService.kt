package com.thanhcode93.fbblocker

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.graphics.Path
import android.os.Build
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import java.text.Normalizer
import java.util.ArrayDeque

/**
 * Reads the on-screen content of the Facebook app (via the Accessibility API) and:
 *  - auto-scrolls past feed items that look like Reels or "People You May Know" blocks
 *  - auto-presses Back if the user opens the full-screen Reels tab/player
 *
 * This does NOT modify the Facebook app. It only reacts to what is already drawn on
 * screen, the same way a screen reader would. Facebook changes its UI text/labels from
 * time to time, so the keyword lists are editable from the app's main screen instead of
 * being hard-coded only.
 */
class FbAccessibilityService : AccessibilityService() {

    companion object {
        private const val TAG = "FbBlocker"
        private const val MONITORED_PACKAGES_PREFIX = "com.facebook."
        private val TIKTOK_PACKAGES = setOf(
            "com.zhiliaoapp.musically",
            "com.ss.android.ugc.trill"
        )
        private const val MIN_ACTION_INTERVAL_MS = 700L
        private const val MIN_TIKTOK_ACTION_INTERVAL_MS = 1100L
        private const val MIN_SCAN_INTERVAL_MS = 200L
        private const val MIN_TIKTOK_DUMP_INTERVAL_MS = 2500L
        private const val MAX_NODES_TO_SCAN = 1200

        /**
         * How long (after normalization) a keyword can be before we stop requiring the
         * WHOLE field to equal it and fall back to a substring search. Short labels like
         * "Reels" or "Sponsored" are exactly what Facebook prints as a standalone
         * header/attribution line, so requiring an exact match avoids hitting that same
         * word mentioned inside a long post caption or hashtag (e.g. a page's own post
         * ending in "...#Reels"). Longer, distinctive phrases ("People You May Know") are
         * safe to substring-match since they essentially never occur inside unrelated text.
         */
        private const val EXACT_MATCH_MAX_LENGTH = 20

        private const val STATUS_CHANNEL_ID = "fbblocker_status"
        private const val STATUS_NOTIFICATION_ID = 1001
    }

    private var lastActionAtMs = 0L
    private var lastScanAtMs = 0L
    private var lastTikTokDumpAtMs = 0L

    /**
     * Called by Android the moment the system actually turns this service ON — whether the
     * user flipped "Use FB Blocker" in Settings, or used the Accessibility Button/shortcut
     * (the floating icon). This is the OS's own real on/off switch, not something the app
     * can fake, so confirming it with a visible status lets the user see the true current
     * state without having to open Settings to check.
     *
     * We show BOTH a Toast and a short auto-dismissing Notification: MIUI/HyperOS and some
     * other OEM ROMs silently swallow Toasts from an app/service that isn't in the
     * foreground unless the user has separately granted "Display pop-up windows while
     * running in the background" — a notification is not subject to that restriction, so it
     * is the reliable one.
     */
    override fun onServiceConnected() {
        super.onServiceConnected()
        DebugLog.log(this, "SERVICE connected")
        showStatusToast("FB Blocker: Đã bật")
        showStatusNotification("FB Blocker: Đã bật")
    }

    /** Called when the system turns this service OFF (Settings toggle or the shortcut). */
    override fun onUnbind(intent: Intent?): Boolean {
        DebugLog.log(this, "SERVICE unbound")
        showStatusToast("FB Blocker: Đã tắt")
        showStatusNotification("FB Blocker: Đã tắt")
        return super.onUnbind(intent)
    }

    private fun showStatusToast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    private fun showStatusNotification(message: String) {
        val manager = getSystemService(NotificationManager::class.java)
        if (manager != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val existing = manager.getNotificationChannel(STATUS_CHANNEL_ID)
            if (existing == null) {
                val channel = NotificationChannel(
                    STATUS_CHANNEL_ID,
                    "Trạng thái FB Blocker",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Báo khi FB Blocker được bật/tắt"
                    setSound(null, null)
                }
                manager.createNotificationChannel(channel)
            }
        }

        val notification = NotificationCompat.Builder(this, STATUS_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_lock)
            .setContentTitle(message)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setAutoCancel(true)
            .setTimeoutAfter(4000L)
            .build()

        try {
            NotificationManagerCompat.from(this).notify(STATUS_NOTIFICATION_ID, notification)
        } catch (e: SecurityException) {
            // POST_NOTIFICATIONS not granted on Android 13+ — the Toast above is the fallback.
            Log.d(TAG, "Notification permission not granted, skipping status notification")
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString() ?: return
        when {
            pkg.startsWith(MONITORED_PACKAGES_PREFIX) -> {
                when (event.eventType) {
                    AccessibilityEvent.TYPE_VIEW_CLICKED -> handleClick(event)
                    AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED,
                    AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED,
                    AccessibilityEvent.TYPE_VIEW_SCROLLED -> scanAndSkip()
                }
            }
            pkg in TIKTOK_PACKAGES -> {
                when (event.eventType) {
                    AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED,
                    AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED,
                    AccessibilityEvent.TYPE_VIEW_SCROLLED -> scanAndSkipTikTok()
                }
            }
        }
    }

    override fun onInterrupt() {}

    /**
     * If the user just tapped the bottom-nav "Reels" tab, bounce them straight back out.
     * The nav icon is usually an ImageView/Button with only a contentDescription (no
     * visible text), so we must check event.contentDescription AND the clicked node's own
     * text/contentDescription — event.text alone (the old check) is empty for icon buttons
     * and silently missed every tap.
     */
    private fun handleClick(event: AccessibilityEvent) {
        if (!Prefs.isReelsTabBlocked(this)) return

        val source = event.source
        try {
            val candidates = listOfNotNull(
                event.text?.joinToString(" "),
                event.contentDescription?.toString(),
                source?.text?.toString(),
                source?.contentDescription?.toString()
            )

            if (candidates.any { matchesKeyword(it, "Reels") }) {
                if (isActionThrottled()) return
                recordAction()
                Log.d(TAG, "Reels tab tapped -> back ($candidates)")
                performGlobalAction(GLOBAL_ACTION_BACK)
            }
        } finally {
            safeRecycle(source)
        }
    }

    /** Walks the visible node tree; if a target block is found, scroll (or back) past it. */
    private fun scanAndSkip() {
        if (isActionThrottled() || isScanThrottled()) return

        val root = rootInActiveWindow ?: return
        try {
            // Click-event detection (handleClick) is unreliable: some OEM ROMs / FB builds
            // don't fire a usable click event for the bottom-nav icon, or the "Reels" label
            // lives on a CHILD view, not the clicked node itself, so the old check silently
            // missed it. This is a much sturdier, state-based check instead: whenever the
            // screen content changes, look for whichever bottom-nav tab is currently marked
            // "selected" — if its label is "Reels", we are now ON the Reels tab, so just
            // press Back immediately, regardless of whether/how the click was detected.
            if (Prefs.isReelsTabBlocked(this) && isReelsTabSelected(root)) {
                recordAction()
                Log.d(TAG, "Reels tab is the active tab -> back")
                performGlobalAction(GLOBAL_ACTION_BACK)
                return
            }

            val reelsOn = Prefs.isReelsFeedBlocked(this)
            val friendOn = Prefs.isFriendSuggestBlocked(this)
            val adsOn = Prefs.isAdsBlocked(this)
            if (!reelsOn && !friendOn && !adsOn) return

            val reelsKeywords = Prefs.getReelsKeywords(this)
            val friendKeywords = Prefs.getFriendKeywords(this)
            val adKeywords = Prefs.getAdKeywords(this)

            val hit = findFirstMatch(
                root, reelsOn, friendOn, adsOn, reelsKeywords, friendKeywords, adKeywords
            )
            if (hit != null) {
                var closeButton: AccessibilityNodeInfo? = null
                try {
                    // Prefer Facebook's own "Close/Hide" button for this section (it genuinely
                    // removes the whole block) over scrolling, which can land on a nested
                    // horizontal carousel inside the block and just slide its thumbnails sideways
                    // while the section itself stays fully visible.
                    val candidate = findCloseButtonNear(hit)
                    if (candidate != null && isNearOnScreen(hit, candidate)) {
                        closeButton = candidate
                    } else {
                        safeRecycle(candidate)
                    }
                    val acted = if (closeButton != null) {
                        closeButton.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                    } else if (scrollNearestAncestor(hit)) {
                        true
                    } else if (adsOn && isInStoryViewer(root, hit)) {
                        val swiped = performSwipeLeftGesture()
                        DebugLog.log(this, "FB STORY_AD swipeLeft=$swiped")
                        swiped
                    } else {
                        false
                    }
                    if (acted) {
                        recordAction()
                    }
                    Log.d(TAG, "Match found, usedCloseButton=${closeButton != null}, acted=$acted")
                } finally {
                    safeRecycle(closeButton)
                    if (hit !== root) safeRecycle(hit)
                }
            }
        } finally {
            safeRecycle(root)
        }
    }

    /** Scans TikTok's active window for ad labels and swipes up past the sponsored video. */
    private fun scanAndSkipTikTok() {
        if (!Prefs.isTikTokAdsBlocked(this)) return
        if (System.currentTimeMillis() - lastActionAtMs < MIN_TIKTOK_ACTION_INTERVAL_MS) return
        if (isScanThrottled()) return

        val root = rootInActiveWindow ?: return
        try {
            val adKeywords = Prefs.getTikTokAdKeywords(this)
            val hit = findFirstMatch(
                root,
                reelsOn = false,
                friendOn = false,
                adsOn = true,
                reelsKeywords = emptyList(),
                friendKeywords = emptyList(),
                adKeywords = adKeywords
            )
            if (hit != null) {
                val hitText = hit.text?.toString()?.take(40)
                val hitDesc = hit.contentDescription?.toString()?.take(40)
                val hitBounds = android.graphics.Rect().also { hit.getBoundsInScreen(it) }
                val vis = hit.isVisibleToUser
                if (hit !== root) safeRecycle(hit)
                val dispatched = performSwipeUpGesture()
                if (dispatched) {
                    recordAction()
                }
                DebugLog.log(
                    this,
                    "TT HIT text=\"$hitText\" desc=\"$hitDesc\" vis=$vis bounds=${hitBounds.toShortString()} swipe=$dispatched"
                )
                Log.d(TAG, "TikTok ad match found, swipeDispatched=$dispatched")
            } else if (Prefs.isDebugLogEnabled(this)) {
                val now = System.currentTimeMillis()
                if (now - lastTikTokDumpAtMs >= MIN_TIKTOK_DUMP_INTERVAL_MS) {
                    lastTikTokDumpAtMs = now
                    val samples = collectNodeSamples(root, limit = 20)
                    DebugLog.log(this, "TT NO_HIT samples=[${samples.joinToString(" | ")}]")
                }
            }
        } finally {
            safeRecycle(root)
        }
    }

    /** Collects short distinct text/desc snippets from the tree for on-device debugging. */
    private fun collectNodeSamples(root: AccessibilityNodeInfo, limit: Int): List<String> {
        val out = LinkedHashSet<String>()
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var scanned = 0
        while (queue.isNotEmpty() && scanned < 300 && out.size < limit) {
            val node = queue.poll() ?: continue
            scanned++
            val t = node.text?.toString()?.trim()
            val d = node.contentDescription?.toString()?.trim()
            if (!t.isNullOrEmpty() && t.length <= 50) out.add("T:$t")
            if (!d.isNullOrEmpty() && d.length <= 50) out.add("D:$d")
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { queue.add(it) }
            }
            if (node !== root) safeRecycle(node)
        }
        while (queue.isNotEmpty()) {
            val rem = queue.poll()
            if (rem !== root) safeRecycle(rem)
        }
        return out.toList()
    }

    /** Dispatches a vertical swipe-up gesture to advance past a TikTok video. */
    private fun performSwipeUpGesture(): Boolean {
        val dm = resources?.displayMetrics ?: return false
        val x = dm.widthPixels / 2f
        val startY = dm.heightPixels * 0.78f
        val endY = dm.heightPixels * 0.22f
        val path = Path().apply {
            moveTo(x, startY)
            lineTo(x, endY)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 260L)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return dispatchGesture(
            gesture,
            object : GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) {
                    DebugLog.log(this@FbAccessibilityService, "TT GESTURE completed")
                }

                override fun onCancelled(gestureDescription: GestureDescription?) {
                    DebugLog.log(this@FbAccessibilityService, "TT GESTURE cancelled")
                }
            },
            null
        )
    }

    /**
     * Checks whether [hit] is inside a full-screen Facebook Story viewer (has a pager
     * ancestor and no bottom navigation bar visible at the bottom of the screen).
     */
    private fun isInStoryViewer(root: AccessibilityNodeInfo, hit: AccessibilityNodeInfo): Boolean {
        if (!hasPagerAncestor(hit)) return false
        return !hasBottomNavBar(root)
    }

    private fun hasPagerAncestor(node: AccessibilityNodeInfo): Boolean {
        var current: AccessibilityNodeInfo? = node.parent
        var hops = 0
        while (current != null && hops < 15) {
            val className = current.className?.toString()?.lowercase() ?: ""
            val isPager = className.contains("pager")
            val next = current.parent
            safeRecycle(current)
            if (isPager) {
                safeRecycle(next)
                return true
            }
            current = next
            hops++
        }
        safeRecycle(current)
        return false
    }

    private fun hasBottomNavBar(root: AccessibilityNodeInfo): Boolean {
        val dm = resources?.displayMetrics ?: return false
        val bottomThreshold = (dm.heightPixels * 0.85f).toInt()
        val bounds = android.graphics.Rect()
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var scanned = 0
        while (queue.isNotEmpty() && scanned < 250) {
            val node = queue.poll() ?: continue
            scanned++
            val label = node.contentDescription?.toString() ?: node.text?.toString()
            if (label != null && (matchesKeyword(label, "Home") || matchesKeyword(label, "Reels") ||
                    matchesKeyword(label, "Trang chủ") || matchesKeyword(label, "Menu"))
            ) {
                node.getBoundsInScreen(bounds)
                if (bounds.top >= bottomThreshold) {
                    if (node !== root) safeRecycle(node)
                    while (queue.isNotEmpty()) {
                        val rem = queue.poll()
                        if (rem !== root) safeRecycle(rem)
                    }
                    return true
                }
            }
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { queue.add(it) }
            }
            if (node !== root) safeRecycle(node)
        }
        while (queue.isNotEmpty()) {
            val rem = queue.poll()
            if (rem !== root) safeRecycle(rem)
        }
        return false
    }

    /** Dispatches a horizontal swipe-left gesture to skip a Facebook Story ad. */
    private fun performSwipeLeftGesture(): Boolean {
        val dm = resources?.displayMetrics ?: return false
        val y = dm.heightPixels * 0.50f
        val startX = dm.widthPixels * 0.82f
        val endX = dm.widthPixels * 0.18f
        val path = Path().apply {
            moveTo(startX, y)
            lineTo(endX, y)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 220L)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return dispatchGesture(
            gesture,
            object : GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) {
                    DebugLog.log(this@FbAccessibilityService, "FB STORY_GESTURE completed")
                }

                override fun onCancelled(gestureDescription: GestureDescription?) {
                    DebugLog.log(this@FbAccessibilityService, "FB STORY_GESTURE cancelled")
                }
            },
            null
        )
    }

    /**
     * Sanity check so climbing up 6 ancestor levels (findCloseButtonNear) can't grab a
     * "Close/Hide" button that actually belongs to a completely different, unrelated post
     * that just happens to share a distant common ancestor in the feed's view tree. A
     * button that truly belongs to the matched module/post sits right next to it on screen
     * (same card); one that's a large fraction of the screen height away is almost
     * certainly a different item that got swept up by the broad ancestor search.
     */
    private fun isNearOnScreen(matchNode: AccessibilityNodeInfo, button: AccessibilityNodeInfo): Boolean {
        val matchBounds = android.graphics.Rect()
        val buttonBounds = android.graphics.Rect()
        matchNode.getBoundsInScreen(matchBounds)
        button.getBoundsInScreen(buttonBounds)

        if (buttonBounds.width() <= 0 || buttonBounds.height() <= 0) return false

        val screenHeight = resources?.displayMetrics?.heightPixels ?: 1920
        val verticalDistance = kotlin.math.abs(matchBounds.centerY() - buttonBounds.centerY())
        val tooFar = verticalDistance > screenHeight / 3

        if (tooFar) {
            Log.d(TAG, "Close button too far from match ($verticalDistance px) — refusing to click it")
        }
        return !tooFar
    }

    private val exactCloseButtonLabels = setOf(
        "close", "dong", "hide", "an", "remove", "dismiss",
        "hide post", "an bai viet", "hide ad", "an quang cao",
        "hide all", "an tat ca"
    )

    /**
     * Facebook puts a "Close"/"X" control on most dismissible feed modules (Reels carousel,
     * "People You May Know", etc.) that hides the whole section. We climb a few levels up
     * from the matched text, then search each ancestor's subtree (bounded) for that button.
     * This is tried before falling back to scrolling, since it is far more reliable.
     */
    private fun findCloseButtonNear(matchNode: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var container: AccessibilityNodeInfo? = matchNode
        var hops = 0
        while (container != null && hops < 6) {
            val found = searchForCloseButton(container, 0)
            if (found != null) {
                if (container !== matchNode) safeRecycle(container)
                return found
            }
            val nextParent = container.parent
            if (container !== matchNode) safeRecycle(container)
            container = nextParent
            hops++
        }
        if (container != null && container !== matchNode) safeRecycle(container)
        return null
    }

    private fun searchForCloseButton(node: AccessibilityNodeInfo, depth: Int): AccessibilityNodeInfo? {
        if (depth > 8) return null
        val desc = node.contentDescription?.toString()
        if (node.isClickable && desc != null && normalize(desc.trim()) in exactCloseButtonLabels) {
            return node
        }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            val res = searchForCloseButton(child, depth + 1)
            if (res != null) {
                if (child !== res) safeRecycle(child)
                return res
            }
            safeRecycle(child)
        }
        return null
    }

    private fun isActionThrottled(): Boolean {
        return System.currentTimeMillis() - lastActionAtMs < MIN_ACTION_INTERVAL_MS
    }

    private fun recordAction() {
        lastActionAtMs = System.currentTimeMillis()
    }

    private fun isScanThrottled(): Boolean {
        val now = System.currentTimeMillis()
        if (now - lastScanAtMs < MIN_SCAN_INTERVAL_MS) return true
        lastScanAtMs = now
        return false
    }

    @Suppress("DEPRECATION")
    private fun safeRecycle(node: AccessibilityNodeInfo?) {
        if (node != null && Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            try {
                node.recycle()
            } catch (_: IllegalStateException) {
                // Already recycled.
            }
        }
    }

    /** Breadth-first search bounded by MAX_NODES_TO_SCAN to avoid jank on huge trees. */
    private fun findFirstMatch(
        root: AccessibilityNodeInfo,
        reelsOn: Boolean,
        friendOn: Boolean,
        adsOn: Boolean,
        reelsKeywords: List<String>,
        friendKeywords: List<String>,
        adKeywords: List<String>
    ): AccessibilityNodeInfo? {
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var scanned = 0

        while (queue.isNotEmpty() && scanned < MAX_NODES_TO_SCAN) {
            val node = queue.poll() ?: continue
            scanned++

            // Ignore off-screen or invisible nodes (e.g. ViewPager2 preloaded/previous
            // pages on TikTok that stay in the Accessibility tree outside the viewport).
            val isOnScreen = isNodeVisibleOnScreen(node)

            val text = if (isOnScreen) node.text?.toString() else null
            val desc = if (isOnScreen) node.contentDescription?.toString() else null

            val matched = isOnScreen && (
                (reelsOn && (matchesAny(text, reelsKeywords) || matchesAny(desc, reelsKeywords))) ||
                (friendOn && (matchesAny(text, friendKeywords) || matchesAny(desc, friendKeywords))) ||
                (adsOn && (matchesAny(text, adKeywords) || matchesAny(desc, adKeywords)))
            )

            if (matched) {
                while (queue.isNotEmpty()) {
                    val remaining = queue.poll()
                    if (remaining !== root) safeRecycle(remaining)
                }
                return node
            }

            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { queue.add(it) }
            }
            if (node !== root) safeRecycle(node)
        }
        while (queue.isNotEmpty()) {
            val remaining = queue.poll()
            if (remaining !== root) safeRecycle(remaining)
        }
        return null
    }

    private fun isNodeVisibleOnScreen(node: AccessibilityNodeInfo): Boolean {
        if (!node.isVisibleToUser) return false
        val dm = resources?.displayMetrics ?: return true
        val bounds = android.graphics.Rect()
        node.getBoundsInScreen(bounds)
        if (bounds.width() <= 0 || bounds.height() <= 0) return false
        return bounds.right > 0 &&
            bounds.left < dm.widthPixels &&
            bounds.bottom > 0 &&
            bounds.top < dm.heightPixels
    }

    /**
     * Class name fragments that indicate a top-level tab/page switcher rather than a feed
     * list. Facebook's bottom nav bar (Home/Reels/Marketplace/Notifications/Menu) sits
     * inside one of these, and it is ALSO where the literal word "Reels" lives (the tab
     * label), so a naive "find nearest scrollable ancestor" can grab the tab pager instead
     * of the feed and "scroll forward" = switch to the Reels tab. We refuse to act on these.
     */
    private val unsafeScrollableClassFragments = listOf(
        "pager", "tabhost", "bottomnavigation", "tablayout"
    )

    /** Walks up from the matched node to find a scrollable container and scroll it forward. */
    private fun scrollNearestAncestor(node: AccessibilityNodeInfo): Boolean {
        var current: AccessibilityNodeInfo? = node
        var hops = 0
        while (current != null && hops < 15) {
            if (current.isScrollable) {
                val className = current.className?.toString()?.lowercase() ?: ""
                if (unsafeScrollableClassFragments.any { className.contains(it) }) {
                    Log.d(TAG, "Refusing to scroll unsafe container: $className")
                    if (current !== node) safeRecycle(current)
                    return false
                }
                val scrolled = current.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
                if (current !== node) safeRecycle(current)
                return scrolled
            }
            val nextParent = current.parent
            if (current !== node) safeRecycle(current)
            current = nextParent
            hops++
        }
        if (current != null && current !== node) safeRecycle(current)
        return false
    }

    /**
     * BFS for any node that is currently marked "selected" (how Android marks the active
     * item in a tab bar / bottom nav) whose own label — or an immediate child's label, since
     * the icon and its "Reels" text are often separate views inside the same tab item — is
     * exactly "Reels".
     */
    private fun isReelsTabSelected(root: AccessibilityNodeInfo): Boolean {
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var scanned = 0
        while (queue.isNotEmpty() && scanned < MAX_NODES_TO_SCAN) {
            val node = queue.poll() ?: continue
            scanned++
            if (node.isSelected && labelOrChildLabelMatches(node, "Reels")) {
                if (node !== root) safeRecycle(node)
                while (queue.isNotEmpty()) {
                    val remaining = queue.poll()
                    if (remaining !== root) safeRecycle(remaining)
                }
                return true
            }
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { queue.add(it) }
            }
            if (node !== root) safeRecycle(node)
        }
        while (queue.isNotEmpty()) {
            val remaining = queue.poll()
            if (remaining !== root) safeRecycle(remaining)
        }
        return false
    }

    private fun labelOrChildLabelMatches(node: AccessibilityNodeInfo, keyword: String): Boolean {
        if (matchesKeyword(node.text?.toString(), keyword) ||
            matchesKeyword(node.contentDescription?.toString(), keyword)
        ) {
            return true
        }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            val matched = matchesKeyword(child.text?.toString(), keyword) ||
                matchesKeyword(child.contentDescription?.toString(), keyword)
            safeRecycle(child)
            if (matched) return true
        }
        return false
    }

    private fun matchesAny(field: String?, needles: List<String>): Boolean {
        if (field.isNullOrBlank()) return false
        return needles.any { matchesKeyword(field, it) }
    }

    private fun matchesKeyword(field: String?, needle: String): Boolean {
        if (field.isNullOrBlank() || needle.isBlank()) return false
        val trimmedNeedle = needle.trim()
        val forceContains = trimmedNeedle.startsWith("*")
        val cleanNeedle = if (forceContains) trimmedNeedle.removePrefix("*").trim() else trimmedNeedle
        if (cleanNeedle.isEmpty()) return false
        val normalizedField = normalize(field.trim())
        val normalizedNeedle = normalize(cleanNeedle)
        return if (!forceContains && normalizedNeedle.length <= EXACT_MATCH_MAX_LENGTH) {
            normalizedField == normalizedNeedle
        } else {
            normalizedField.contains(normalizedNeedle)
        }
    }

    /** Lower-cases and strips Vietnamese diacritics so "Có thể bạn biết" ~ "co the ban biet". */
    private fun normalize(input: String): String {
        val lower = input.lowercase()
        val decomposed = Normalizer.normalize(lower, Normalizer.Form.NFD)
        return decomposed.replace(Regex("\\p{Mn}+"), "")
    }
}
