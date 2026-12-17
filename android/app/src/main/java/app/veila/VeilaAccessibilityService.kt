package app.veila

import android.accessibilityservice.AccessibilityService
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.util.LruCache
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import java.util.concurrent.Executors

/**
 * The heart of Veila on the phone.
 *
 * On every screen change (debounced) it:
 *  1. reads the accessibility tree: text that matches the policy, blocked apps, blocked sites;
 *  2. takes a screenshot and runs the on-device image model on every visible image
 *     (or on the whole screen when the app exposes no image nodes, e.g. video/games);
 *  3. draws veils over whatever must be hidden.
 *
 * Images never leave the phone.
 */
class VeilaAccessibilityService : AccessibilityService(), SharedPreferences.OnSharedPreferenceChangeListener {

    private lateinit var overlay: VeilOverlay
    private var classifier: NsfwClassifier? = null
    private lateinit var policy: Policy

    private val main = Handler(Looper.getMainLooper())
    private val workerThread = HandlerThread("veila-scan").apply { start() }
    private val worker = Handler(workerThread.looper)
    private val screenshotExecutor = Executors.newSingleThreadExecutor()

    /** Scan cadence chosen by the user: battery saver .. maximum. */
    private data class Speed(val debounceMs: Long, val periodicMs: Long, val maxImages: Int)
    private var speed = speedFor(1)

    private var scanPending = false
    private var scanning = false
    private var lastScreenshotAt = 0L
    private var foregroundPackage: String? = null
    /** Which of our own screens is open (only the system check is scanned). */
    private var foregroundClass: String? = null

    /** dHash of a crop -> decided category ("" = clean). Saves re-running the model on repeats. */
    private val verdictCache = LruCache<Long, String>(800)

    override fun onServiceConnected() {
        overlay = VeilOverlay(this)
        policy = PolicyStore.load(this)
        speed = speedFor(PolicyStore.speed(this))
        PolicyStore.prefs(this).registerOnSharedPreferenceChangeListener(this)
        worker.post {
            classifier = runCatching { NsfwClassifier(this) }
                .onFailure { Log.e(TAG, "model failed to load", it) }
                .getOrNull()
        }
        running = true
        schedulePeriodic()
    }

    override fun onSharedPreferenceChanged(prefs: SharedPreferences?, key: String?) {
        if (key == PolicyStore.KEY_BLOCKED_COUNT) return
        policy = PolicyStore.load(this)
        speed = speedFor(PolicyStore.speed(this))
        verdictCache.evictAll()
        overlay.clear()
        requestScan(0)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        when (event.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                // Our own activities tell us whether the system-check screen is open.
                if (event.packageName == packageName) {
                    val cls = event.className?.toString()
                    if (cls == MainActivity::class.java.name || cls == TestActivity::class.java.name) {
                        foregroundClass = cls
                    }
                }
                requestScan(0)
            }
            AccessibilityEvent.TYPE_VIEW_SCROLLED -> {
                // Content moved under the veils: drop region veils and rescan right away.
                overlay.removeWhere { key, _ -> key.startsWith("r:") }
                requestScan(0)
            }
            else -> requestScan(speed.debounceMs)
        }
    }

    override fun onInterrupt() {}

    override fun onDestroy() {
        running = false
        PolicyStore.prefs(this).unregisterOnSharedPreferenceChangeListener(this)
        main.removeCallbacksAndMessages(null)
        if (::overlay.isInitialized) overlay.clear()
        worker.post { classifier?.close() }
        workerThread.quitSafely()
        screenshotExecutor.shutdown()
        super.onDestroy()
    }

    // ---------------------------------------------------------------- scheduling

    private fun requestScan(delayMs: Long) {
        if (scanPending) return
        scanPending = true
        main.postDelayed({
            scanPending = false
            scan()
        }, delayMs)
    }

    /** Video and auto-playing feeds change without accessibility events: re-check periodically. */
    private fun schedulePeriodic() {
        main.postDelayed({
            if (running) {
                requestScan(0)
                schedulePeriodic()
            }
        }, speed.periodicMs)
    }

    // ---------------------------------------------------------------- scanning

    /**
     * The app the user is looking at: the active application window. Toasts, keyboards
     * and system bars are other window types, so they never count as "switching apps".
     */
    private fun activeAppPackage(): String? =
        windows.firstOrNull { it.type == AccessibilityWindowInfo.TYPE_APPLICATION && it.isActive }
            ?.root?.packageName?.toString()
            ?: windows.firstOrNull { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
                ?.root?.packageName?.toString()

    private fun scan() {
        if (scanning) { requestScan(speed.debounceMs); return }

        val pkg = activeAppPackage()
        if (pkg != null && pkg != foregroundPackage) {
            overlay.clear()
            foregroundPackage = pkg
        }
        val testing = pkg == packageName && foregroundClass == TestActivity::class.java.name
        if (pkg == packageName && !testing) { overlay.clear(); return }

        val p = policy

        // App-level block.
        if (pkg != null && isBlockedApp(pkg, p)) {
            fullScreenVeil("app", " (${appLabel(pkg)})", p)
            return
        } else {
            overlay.remove("full:app")
        }

        val appWindows = windows.filter {
            it.type == AccessibilityWindowInfo.TYPE_APPLICATION &&
                (testing || it.root?.packageName != packageName)
        }

        val screenArea = screenRect().let { it.width().toFloat() * it.height() }
        val textHits = mutableListOf<Pair<Rect, String>>()
        val imageNodes = mutableListOf<ImageCandidate>()
        var blockedDomain: String? = null

        for (w in appWindows) {
            val root = w.root ?: continue
            walk(root, 0) { node ->
                val text = node.text?.toString() ?: node.contentDescription?.toString()
                if (!text.isNullOrBlank()) {
                    val urlBar = isUrlBar(node)
                    if (blockedDomain == null && urlBar) blockedDomain = matchDomain(text, p)
                    // Never hide what the user is typing: inputs, search boxes, the address bar.
                    if (!urlBar && !node.isEditable) {
                        Keywords.match(text, p)?.let { cat ->
                            val r = Rect().also(node::getBoundsInScreen)
                            val fair = !r.isEmpty && r.width() * r.height() <= screenArea * MAX_TEXT_VEIL_SHARE
                            // Built-in words only count inside ads, unless the user asked for everywhere.
                            val applies = cat in Keywords.ALWAYS || p.textEverywhere || nearAdMarker(node)
                            if (fair && applies) textHits += r to cat
                        }
                    }
                }
                imageCandidate(node)?.let { imageNodes += it }
            }
        }

        blockedDomain?.let {
            fullScreenVeil("domain", " ($it)", p)
            return
        }
        overlay.remove("full:domain")

        // Drop veils whose content is gone (navigated away, list re-laid out, ...).
        val live = textHits.map { it.first } + imageNodes.map { it.rect } +
            (if (imageNodes.isEmpty()) listOf(screenRect()) else emptyList())
        overlay.removeWhere { key, veil ->
            key.startsWith("r:") && live.none { sameRegion(it, veil.rect) }
        }

        for ((r, cat) in textHits) {
            overlay.show("r:t:${r.flattenToString()}", r, cat, "", p.blockMessageHe, null)
        }

        val needImages = p.hides("nudity") || p.hides("sexual_suggestive") || p.hides("immodest_ads")
        if (!needImages || classifier == null) return

        val wait = SCREENSHOT_INTERVAL_MS - (SystemClock.uptimeMillis() - lastScreenshotAt)
        if (wait > 0) { requestScan(wait); return }

        scanning = true
        lastScreenshotAt = SystemClock.uptimeMillis()
        takeScreenshot(Display.DEFAULT_DISPLAY, screenshotExecutor, object : TakeScreenshotCallback {
            override fun onSuccess(result: ScreenshotResult) {
                val hw = Bitmap.wrapHardwareBuffer(result.hardwareBuffer, result.colorSpace)
                val shot = hw?.copy(Bitmap.Config.ARGB_8888, false)
                hw?.recycle()
                result.hardwareBuffer.close()
                if (shot == null) { scanning = false; return }
                main.post {
                    val veiled = overlay.activeRects
                    worker.post { classifyImages(shot, imageNodes, veiled, p) }
                }
            }

            override fun onFailure(errorCode: Int) {
                scanning = false
                if (errorCode == ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT) requestScan(SCREENSHOT_INTERVAL_MS)
            }
        })
    }

    private data class ImageCandidate(val rect: Rect, val isAd: Boolean)

    private fun classifyImages(shot: Bitmap, nodes: List<ImageCandidate>, veiled: List<Rect>, p: Policy) {
        val c = classifier ?: run { main.post { scanning = false }; return }
        try {
            classifyImagesInner(c, shot, nodes, veiled, p)
        } catch (t: Throwable) {
            Log.e(TAG, "image scan failed", t)
            main.post { scanning = false }
        }
    }

    private fun classifyImagesInner(
        c: NsfwClassifier,
        shot: Bitmap,
        nodes: List<ImageCandidate>,
        veiled: List<Rect>,
        p: Policy,
    ) {
        val screen = Rect(0, 0, shot.width, shot.height)

        // Apps that draw everything themselves (video, games, some browsers) expose no image
        // nodes: fall back to checking the whole screen.
        val targets = nodes.ifEmpty { listOf(ImageCandidate(screen, false)) }
            .sortedByDescending { it.rect.width() * it.rect.height() }
            .take(speed.maxImages)

        val decisions = mutableListOf<Triple<Rect, String, String>>()
        val t0 = SystemClock.uptimeMillis()
        for (t in targets) {
            val r = Rect(t.rect)
            if (!r.intersect(screen) || r.width() < 8 || r.height() < 8) continue
            // A veil is already drawn here: the screenshot shows our veil, not the content.
            if (veiled.any { Rect.intersects(it, r) && overlapRatio(it, r) > 0.6f }) continue

            val crop = Bitmap.createBitmap(shot, r.left, r.top, r.width(), r.height())
            val hash = dHash(crop)
            val cached = verdictCache.get(hash)
            val category: String
            var detail = ""
            if (cached != null) {
                category = cached
            } else {
                val s = c.classify(crop)
                category = decide(s, t.isAd, p)
                detail = " · ${(maxOf(s.explicit, s.sexy) * 100).toInt()}%"
                verdictCache.put(hash, category)
            }
            crop.recycle()
            if (category.isNotEmpty()) decisions += Triple(r, category, detail)
        }
        Log.d(TAG, "classified ${targets.size} regions in ${SystemClock.uptimeMillis() - t0}ms")

        main.post {
            for ((r, cat, detail) in decisions) {
                overlay.show("r:i:${r.flattenToString()}", r, cat, detail, p.blockMessageHe, shot)
            }
            scanning = false
        }
    }

    /** Thresholds per sensitivity. Returns the category to hide, or "" when the image is fine. */
    private fun decide(s: NsfwClassifier.Scores, isAd: Boolean, p: Policy): String {
        val (explicitT, sexyT) = when (p.sensitivity) {
            "strict" -> 0.30f to 0.40f
            "relaxed" -> 0.75f to 0.85f
            else -> 0.50f to 0.60f
        }
        if (s.explicit >= explicitT && p.hides("nudity")) return "nudity"
        val suggestive = s.sexy + s.explicit
        if (suggestive >= sexyT) {
            if (isAd && p.hides("immodest_ads")) return "immodest_ads"
            if (p.hides("sexual_suggestive")) return "sexual_suggestive"
            if (p.hides("nudity") && s.explicit >= explicitT * 0.8f) return "nudity"
        }
        return ""
    }

    // ---------------------------------------------------------------- tree helpers

    private fun walk(node: AccessibilityNodeInfo, depth: Int, visit: (AccessibilityNodeInfo) -> Unit) {
        if (depth > 60 || !node.isVisibleToUser) return
        visit(node)
        for (i in 0 until node.childCount) {
            node.getChild(i)?.let { walk(it, depth + 1, visit) }
        }
    }

    private fun imageCandidate(node: AccessibilityNodeInfo): ImageCandidate? {
        val r = Rect().also(node::getBoundsInScreen)
        val minSide = (MIN_IMAGE_DP * resources.displayMetrics.density).toInt()
        if (r.width() < minSide || r.height() < minSide) return null
        val cls = node.className?.toString() ?: ""
        val id = node.viewIdResourceName?.lowercase() ?: ""
        val isVideo = "SurfaceView" in cls || "TextureView" in cls || "VideoView" in cls ||
            "player" in id || "video" in id
        val looksLikeImage = isVideo || "Image" in cls ||
            (node.childCount == 0 && node.text.isNullOrEmpty() && !node.isEditable &&
                ("View" == cls.substringAfterLast('.') || "FrameLayout" in cls))
        if (!looksLikeImage) return null
        return ImageCandidate(r, nearAdMarker(node))
    }

    /** Looks a few levels up for "Sponsored" / "ממומן" labels around the image. */
    private fun nearAdMarker(node: AccessibilityNodeInfo): Boolean {
        var parent = node.parent
        var level = 0
        while (parent != null && level < 4) {
            var found = false
            walk(parent, 56) { n ->
                val t = (n.text ?: n.contentDescription)?.toString()?.lowercase() ?: return@walk
                if (Keywords.AD_MARKERS.any { it in t }) found = true
            }
            if (found) return true
            parent = parent.parent
            level++
        }
        return false
    }

    private fun isUrlBar(node: AccessibilityNodeInfo): Boolean {
        val id = node.viewIdResourceName ?: return false
        return id.endsWith(":id/url_bar") || id.endsWith(":id/location_bar_edit_text") ||
            id.endsWith(":id/url_field") || id.endsWith(":id/mozac_browser_toolbar_url_view") ||
            id.endsWith(":id/url")
    }

    private fun matchDomain(url: String, p: Policy): String? {
        val host = url.lowercase().removePrefix("https://").removePrefix("http://")
            .substringBefore('/').removePrefix("www.")
        if (p.allowedDomains.any { host == it || host.endsWith(".$it") }) return null
        return p.blockedDomains.map { it.lowercase().removePrefix("www.") }
            .firstOrNull { host == it || host.endsWith(".$it") }
    }

    private fun isBlockedApp(pkg: String, p: Policy): Boolean {
        if (p.blockedApps.isEmpty() || pkg == packageName) return false
        val label = appLabel(pkg).lowercase()
        return p.blockedApps.any { b ->
            val n = b.lowercase().trim()
            n.isNotEmpty() && (label == n || label.contains(n) || pkg.lowercase().contains(n.replace(" ", "")))
        }
    }

    private val labelCache = HashMap<String, String>()
    private fun appLabel(pkg: String): String = labelCache.getOrPut(pkg) {
        runCatching {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, PackageManager.ApplicationInfoFlags.of(0))).toString()
        }.getOrDefault(pkg)
    }

    /** The full physical screen, the same size as the screenshots. */
    private fun screenRect(): Rect =
        Rect(getSystemService(android.view.WindowManager::class.java).maximumWindowMetrics.bounds)

    private fun fullScreenVeil(kind: String, detail: String, p: Policy) {
        val r = screenRect()
        overlay.removeWhere { key, _ -> key.startsWith("r:") }
        overlay.show("full:$kind", r, kind, detail, p.blockMessageHe, null, fullScreen = true)
    }

    // ---------------------------------------------------------------- image helpers

    /** Same on-screen region, allowing a few pixels of jitter. */
    private fun sameRegion(a: Rect, b: Rect): Boolean {
        val tol = (8 * resources.displayMetrics.density).toInt()
        return Math.abs(a.left - b.left) <= tol && Math.abs(a.top - b.top) <= tol &&
            Math.abs(a.right - b.right) <= tol && Math.abs(a.bottom - b.bottom) <= tol
    }

    private fun overlapRatio(a: Rect, b: Rect): Float {
        val i = Rect()
        if (!i.setIntersect(a, b)) return 0f
        return (i.width() * i.height()).toFloat() / (b.width() * b.height()).coerceAtLeast(1)
    }

    /** 64-bit difference hash: identical ads/images map to the same key. */
    private fun dHash(bmp: Bitmap): Long {
        val small = Bitmap.createScaledBitmap(bmp, 9, 8, true)
        var h = 0L
        for (y in 0 until 8) for (x in 0 until 8) {
            val a = small.getPixel(x, y)
            val b = small.getPixel(x + 1, y)
            if (luma(a) > luma(b)) h = h or (1L shl (y * 8 + x))
        }
        small.recycle()
        return h
    }

    private fun luma(c: Int) = ((c shr 16) and 0xFF) * 299 + ((c shr 8) and 0xFF) * 587 + (c and 0xFF) * 114

    companion object {
        private const val TAG = "Veila"
        /** A text match never veils more than this share of the screen. */
        private const val MAX_TEXT_VEIL_SHARE = 0.25f
        private const val SCREENSHOT_INTERVAL_MS = 340L // Android allows ~3 screenshots per second

        private fun speedFor(level: Int) = when (level) {
            0 -> Speed(debounceMs = 350, periodicMs = 4000, maxImages = 4)   // battery saver
            2 -> Speed(debounceMs = 80, periodicMs = 900, maxImages = 10)    // fast
            3 -> Speed(debounceMs = 30, periodicMs = 500, maxImages = 14)    // maximum
            else -> Speed(debounceMs = 150, periodicMs = 1800, maxImages = 7) // normal
        }
        private const val MIN_IMAGE_DP = 72

        @Volatile
        var running = false
            private set
    }
}
