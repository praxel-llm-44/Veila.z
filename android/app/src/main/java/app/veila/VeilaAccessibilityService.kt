package app.veila

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import android.util.LruCache
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.telecom.TelecomManager
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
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
    private var objects: ObjectClassifier? = null
    private lateinit var policy: Policy

    private val main = SafeHandler(Looper.getMainLooper())
    private val workerThread = HandlerThread("veila-scan").apply { start() }
    private val worker = SafeHandler(workerThread.looper)
    private val screenshotExecutor = Executors.newSingleThreadExecutor()

    /** Scan cadence chosen by the user: battery saver .. maximum. */
    internal data class Speed(val debounceMs: Long, val periodicMs: Long, val maxImages: Int)
    private var speed = speedFor(2)

    private var scanPending = false
    private var scanning = false
    private var scanningSince = 0L
    private var lastScreenshotAt = 0L
    private var foregroundPackage: String? = null
    /** Which of our own screens is open (only the system check is scanned). */
    private var foregroundClass: String? = null

    /** dHash of a crop -> decided category ("" = clean). Saves re-running the model on repeats. */
    private val verdictCache = LruCache<Long, Verdicts.Hit>(800)

    override fun onServiceConnected() {
        overlay = VeilOverlay(this)
        policy = PolicyStore.load(this)
        speed = speedFor(PolicyStore.speed(this))
        PolicyStore.prefs(this).registerOnSharedPreferenceChangeListener(this)
        worker.post {
            classifier = runCatching { NsfwClassifier(this) }
                .onFailure { Log.e(TAG, "model failed to load", it) }
                .getOrNull()
            objects = runCatching { ObjectClassifier(this) }
                .onFailure { Log.e(TAG, "object model failed to load", it) }
                .getOrNull()
        }
        running = true
        schedulePeriodic()
        lastTick = SystemClock.uptimeMillis()
        tick()
        scheduleSync(5_000)
    }

    override fun onSharedPreferenceChanged(prefs: SharedPreferences?, key: String?) {
        if (key == PolicyStore.KEY_LOCK_UNTIL || key == PolicyStore.KEY_PASS_UNTIL || key == PolicyStore.KEY_PARENT_UNLOCK_UNTIL) {
            requestScan(0); return
        }
        if (key != PolicyStore.KEY_POLICY && key != PolicyStore.KEY_BLUR && key != PolicyStore.KEY_SPEED &&
            key != PolicyStore.KEY_FREE_UNTIL && key != PolicyStore.KEY_BLOCK_COLOR &&
            key != PolicyStore.KEY_PREVIEW_UNTIL && key != PolicyStore.KEY_PREVIEW_SETTINGS) return
        if (key == PolicyStore.KEY_PREVIEW_UNTIL) {
            // When the trial ends, go back to this phone's own settings.
            val left = PolicyStore.previewUntil(this) - System.currentTimeMillis()
            if (left > 0) main.postDelayed({ onSharedPreferenceChanged(null, PolicyStore.KEY_POLICY) }, left + 500)
        }
        policy = PolicyStore.load(this)
        speed = speedFor(PolicyStore.speed(this))
        verdictCache.evictAll()
        overlay.clear()
        requestScan(0)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        // One bad screen must never take the protection down: if the service crashed a few
        // times, Android would switch it off for good.
        try { handleEvent(event) } catch (t: Throwable) { Log.w(TAG, "event failed", t); scanPending = false }
    }

    private fun handleEvent(event: AccessibilityEvent) {
        when (event.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                // Fast path: a blocked app is covered on its very first event, before the window
                // list even catches up (that can take a frame or two).
                val ep = event.packageName?.toString()
                if (ep != null && ep != packageName && ep != foregroundPackage && isBlockedApp(ep, policy)) {
                    foregroundPackage = ep
                    overlay.clear(); confirmer.clear(); blockEpisode = null
                    HiddenCounter.count(this, "app:$ep")
                    fullScreenVeil("app", "${appLabel(ep)} חסומה במכשיר הזה", "app" to appLabel(ep))
                }
                // Our own activities tell us whether the system-check screen is open.
                if (event.packageName == packageName) {
                    val cls = event.className?.toString()
                    if (cls == MainActivity::class.java.name || cls == TestActivity::class.java.name) {
                        foregroundClass = cls
                    }
                }
                requestScan(0)
            }
            AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED -> {
                // A blocked word being typed is erased at once, as if it was never typed.
                runCatching { eraseBlockedTyping(event) }.onFailure { Log.w(TAG, "typing check failed", it) }
                requestScan(speed.debounceMs)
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

    /**
     * The words the parent blocked are removed from text fields while they are typed: the whole
     * word disappears and the cursor goes back to where it started. Passwords and Veila's own
     * screens (where a parent types the list itself) are left alone.
     */
    private fun eraseBlockedTyping(event: AccessibilityEvent) {
        if (PolicyStore.filterPaused(this)) return
        val node = event.source ?: rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: return
        if (!node.isEditable || node.isPassword || node.isShowingHintText) return
        val pkg = node.packageName?.toString()
        if (pkg == packageName && foregroundClass != TestActivity::class.java.name) return
        val text = node.text?.toString() ?: return
        val (clean, cursor) = Keywords.stripTyped(text, policy.blockedKeywords) ?: return
        node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, clean)
        })
        node.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, Bundle().apply {
            putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, cursor)
            putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, cursor)
        })
        HiddenCounter.count(this, "typed:$pkg:${text.length}:${clean.length}")
    }

    override fun onDestroy() {
        running = false
        PolicyStore.prefs(this).unregisterOnSharedPreferenceChangeListener(this)
        main.removeCallbacksAndMessages(null)
        if (::overlay.isInitialized) overlay.clear()
        UsageTracker.save(this)
        worker.post { classifier?.close(); objects?.close() }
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

    // ---------------------------------------------------------------- screen time & parent sync

    private var lastTick = 0L
    private val power by lazy { getSystemService(PowerManager::class.java) }

    /** Every 10 s: count screen time for the app in front. */
    private fun tick() {
        main.postDelayed({
            if (!running) return@postDelayed
            val now = SystemClock.uptimeMillis()
            val secs = ((now - lastTick) / 1000).toInt().coerceIn(0, 20)
            lastTick = now
            val pkg = foregroundPackage
            if (power.isInteractive && pkg != null && pkg !in uncounted) UsageTracker.add(this, pkg, secs)
            tick()
        }, 10_000)
    }

    private var lastSyncAt = 0L

    /**
     * Paired with a parent: fetch new settings and send screen time. Screen on: every few seconds,
     * so a parent's lock, extra time or new rule lands almost at once. Screen off: every few
     * minutes, to save battery (and at once when the screen comes back on).
     */
    private fun scheduleSync(delayMs: Long) {
        worker.postDelayed({
            if (!running) return@postDelayed
            val now = SystemClock.uptimeMillis()
            val due = if (power.isInteractive) SYNC_ACTIVE_MS else SYNC_INTERVAL_MS
            if (PolicyStore.isManaged(this) && now - lastSyncAt >= due - 500) {
                lastSyncAt = now
                runCatching { RemoteSync.sync(this) }.onFailure { Log.w(TAG, "sync failed", it) }
            }
            scheduleSync(SYNC_ACTIVE_MS)
        }, delayMs)
    }

    /** Home screens and system UI: not counted as screen time and never locked. */
    private val uncounted: Set<String> by lazy {
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        packageManager.queryIntentActivities(home, 0).map { it.activityInfo.packageName }.toSet() +
            setOf(packageName, "com.android.systemui")
    }

    /** Apps that always stay open: calls and emergency, home screen, and what the parent allowed. */
    private fun isEssential(pkg: String, p: Policy): Boolean {
        if (pkg in uncounted || pkg in CALL_APPS) return true
        if (pkg == runCatching { getSystemService(TelecomManager::class.java).defaultDialerPackage }.getOrNull()) return true
        // In self mode Settings stays open, so nobody can lock themselves out of their own phone.
        if (p.mode != "parent" && pkg == "com.android.settings") return true
        return Rules.anyAppMatches(p.alwaysAllowedApps, appLabel(pkg), pkg)
    }

    /** Lock now, bedtime, daily limit, per-app limit. Returns (kind, message) when the app must close. */
    private fun timeGate(pkg: String, p: Policy): Pair<String, String>? {
        if (isEssential(pkg, p)) return null
        // Trying a child's settings on the parent's phone: content, sites and apps only.
        if (PolicyStore.previewActive(this)) return null
        val now = System.currentTimeMillis()
        val lockUntil = PolicyStore.prefs(this).getLong(PolicyStore.KEY_LOCK_UNTIL, 0)
        if (lockUntil > now) {
            val until = SimpleDateFormat("HH:mm", Locale.US).format(Date(lockUntil))
            return "lock" to "🔒 ההורה נעל את המכשיר עד $until"
        }
        // Extra time from a parent pauses bedtime and the limits.
        if (PolicyStore.prefs(this).getLong(PolicyStore.KEY_PASS_UNTIL, 0) > now) return null
        val cal = Calendar.getInstance()
        val minute = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        if (p.bedtime.activeAt(cal.get(Calendar.DAY_OF_WEEK), minute)) {
            return "bedtime" to "🌙 זמן מנוחה. אפשר להמשיך ב-${Bedtime.fmt(p.bedtime.end)}"
        }
        if (p.dailyLimitMin > 0 && UsageTracker.total(this, uncounted) >= p.dailyLimitMin * 60) {
            return "daily" to "⏰ זמן המסך להיום נגמר. נתראה מחר!"
        }
        val label = appLabel(pkg)
        p.appLimits.entries.firstOrNull { Rules.appMatches(it.key, label, pkg) }?.let { (name, min) ->
            if (UsageTracker.secondsFor(this, pkg) >= min * 60) {
                return "applimit" to "⏰ הזמן היומי ל-$name נגמר ($min דקות). נתראה מחר!"
            }
        }
        return null
    }

    /**
     * On a child's device, the screens that would switch Veila off (its accessibility page, app
     * info, uninstall) are covered, unless a parent signed in on the device a few minutes ago.
     */
    private fun tamperGate(pkg: String): Boolean {
        if (!PolicyStore.isChildDevice(this) || PolicyStore.parentUnlocked(this)) return false
        val guarded = pkg == "com.android.settings" || pkg.contains("packageinstaller") ||
            pkg == "com.samsung.android.settings" || pkg == "com.google.android.permissioncontroller" ||
            pkg == "com.samsung.accessibility" ||
            // Samsung's Device care (force stop, sleeping apps) and the Play Store's uninstall button.
            pkg == "com.samsung.android.lool" || pkg == "com.android.vending"
        if (!guarded) return false
        val name = getString(R.string.app_name)
        var found = false
        for (w in windows) {
            if (w.type != AccessibilityWindowInfo.TYPE_APPLICATION) continue
            val root = w.root ?: continue
            if (root.packageName?.toString() != pkg) continue
            walk(root, 0) { n ->
                if (!found) {
                    val t = n.text?.toString() ?: n.contentDescription?.toString()
                    if (t != null && t.contains(name, ignoreCase = true)) found = true
                }
            }
            if (found) break
        }
        return found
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
        // A scan that never reported back (a lost screenshot callback) must not stop scanning for good.
        if (scanning && SystemClock.uptimeMillis() - scanningSince > 6_000) scanning = false
        if (scanning) { requestScan(speed.debounceMs); return }

        val pkg = activeAppPackage()
        if (pkg != null && pkg != foregroundPackage) {
            // Left a page we closed but could not confirm clean: its picture in "recent apps" may show it.
            if (blockEpisode != null && !blockEpisode!!.cleared) foregroundPackage?.let { tainted += it }
            blockEpisode = null
            overlay.clear()
            confirmer.clear()
            foregroundPackage = pkg
        }
        if (pkg != null && tainted.isNotEmpty() && pkg in uncounted && recentsOpen()) {
            fullScreenVeil("recents", "🛡 בחלון שנסגר היה תוכן חסום. אפשר לסגור את כל החלונות.", null)
            return
        }
        if (overlay.has("full:recents")) overlay.remove("full:recents")
        val testing = pkg == packageName && foregroundClass == TestActivity::class.java.name
        if (pkg == packageName && !testing) { overlay.clear(); return }

        val p = policy

        // Whole-app gates: tampering, time limits, parent lock, blocked apps.
        if (pkg != null && tamperGate(pkg)) {
            fullScreenVeil("guard", "🛡 ההגדרות של Veila מוגנות", null)
            return
        }
        if (pkg != null) {
            timeGate(pkg, p)?.let { (kind, message) ->
                fullScreenVeil(kind, message, "time" to if (kind == "applimit") appLabel(pkg) else "")
                return
            }
            if (isBlockedApp(pkg, p)) {
                HiddenCounter.count(this, "app:$pkg")
                fullScreenVeil("app", "${appLabel(pkg)} חסומה במכשיר הזה", "app" to appLabel(pkg))
                return
            }
        }
        // Blocked content stays covered until the child goes home or switches app.
        overlay.removeWhere { key, _ -> key.startsWith("full:") && key != "full:domain" && key != "full:content" && key != "full:search" }

        val appWindows = windows.filter {
            it.type == AccessibilityWindowInfo.TYPE_APPLICATION &&
                (testing || it.root?.packageName != packageName)
        }

        val screen = screenRect()
        val screenArea = screen.width().toLong() * screen.height()
        val nodes = ArrayList<ScreenRules.Node>(256)
        val imageNodes = mutableListOf<ImageCandidate>()
        val sig = StringBuilder()

        for (w in appWindows) {
            val root = w.root ?: continue
            walk(root, 0) { node ->
                val text = node.text?.toString() ?: node.contentDescription?.toString()
                if (!text.isNullOrBlank()) {
                    val r = Rect().also(node::getBoundsInScreen)
                    if (sig.length < 600) sig.append(text.take(40)).append('|')
                    nodes += ScreenRules.Node(
                        text, node.viewIdResourceName, node.packageName?.toString(), node.isEditable,
                        r.left, r.top, r.right, r.bottom, nearAd = { nearAdMarker(node) },
                    )
                }
                imageCandidate(node)?.let { imageNodes += it }
            }
        }
        val signature = sig.toString().hashCode()
        lastSignature = signature
        val d = ScreenRules.decide(nodes, p, screenArea)

        // Closing a blocked page: once the screen shows something else, the page is gone.
        blockEpisode?.let { e ->
            if (signature != e.signature) {
                e.cleared = true
                pkg?.let { tainted -= it }
            }
        }

        d.blockedDomain?.let {
            HiddenCounter.count(this, "site:$it")
            fullScreenVeil("domain", "האתר $it חסום במכשיר הזה", "site" to it, closePage = true, signature = signature)
            return
        }
        d.search?.let { (cat, q) ->
            val label = Policy.CATEGORY_LABELS[cat] ?: "מילה חסומה"
            HiddenCounter.count(this, "search:$pkg:$cat:${q.lowercase()}")
            fullScreenVeil("search", "חיפוש של $label חסום במכשיר הזה", "content" to label, category = cat, closePage = true, signature = signature)
            return
        }
        // The address bar hides while scrolling: a blocked site stays covered until the browser
        // shows another address or the child leaves the browser.
        if (d.sawAddress) overlay.remove("full:domain")
        if (d.sawAddress || d.sawSearch) overlay.remove("full:search")
        if (overlay.has("full:domain") || overlay.has("full:search")) return
        // A blocked picture's page was closed: lift the block and look again.
        if (overlay.has("full:content") && blockEpisode?.cleared == true) {
            overlay.remove("full:content")
            blockEpisode = null
        }
        val textHits = d.textHits.map { Rect(it.node.left, it.node.top, it.node.right, it.node.bottom) to it.category }
        if (pkg != null && blockEpisode == null && textHits.isEmpty()) tainted -= pkg

        // A parent paused content filtering (time limits and blocked apps/sites still apply).
        if (PolicyStore.filterPaused(this)) {
            overlay.removeWhere { key, _ -> key.startsWith("r:") || key == "full:content" }
            return
        }
        if (overlay.has("full:content")) {
            // Still on the blocked page: close it again (or go home after a few tries).
            if (blockEpisode?.cleared == false) closeBlockedPage(false, signature)
            return
        }

        // Drop veils whose content is gone (navigated away, list re-laid out, ...).
        val live = textHits.map { it.first } + imageNodes.map { it.rect } +
            (if (imageNodes.isEmpty()) listOf(screenRect()) else emptyList())
        overlay.removeWhere { key, rect ->
            key.startsWith("r:") && live.none { sameRegion(it, rect) }
        }

        for ((i, hit) in textHits.withIndex()) {
            val (r, cat) = hit
            HiddenCounter.count(this, "text:$pkg:$cat:${d.textHits[i].node.text.hashCode()}")
            overlay.showText("r:t:${r.flattenToString()}", r, cat, sampleBackground(r))
        }

        if (IMAGE_CATEGORIES.none(p::hides) || classifier == null) return

        val wait = SCREENSHOT_INTERVAL_MS - (SystemClock.uptimeMillis() - lastScreenshotAt)
        if (wait > 0) { requestScan(wait); return }

        scanning = true
        scanningSince = SystemClock.uptimeMillis()
        lastScreenshotAt = SystemClock.uptimeMillis()
        takeScreenshot(Display.DEFAULT_DISPLAY, screenshotExecutor, object : TakeScreenshotCallback {
            override fun onSuccess(result: ScreenshotResult) {
                // Runs on the screenshot thread: a failure here (e.g. low memory) would kill the app.
                val shot = try {
                    val hw = Bitmap.wrapHardwareBuffer(result.hardwareBuffer, result.colorSpace)
                    hw?.copy(Bitmap.Config.ARGB_8888, false).also { hw?.recycle() }
                } catch (t: Throwable) {
                    Log.w(TAG, "screenshot copy failed", t); null
                } finally {
                    runCatching { result.hardwareBuffer.close() }
                }
                if (shot == null) { main.post { scanning = false }; return }
                main.post {
                    rememberShot(shot)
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

        val decisions = mutableListOf<Pair<Rect, Verdicts.Hit>>()
        val pkgAtShot = foregroundPackage
        val now = SystemClock.uptimeMillis()
        var unconfirmed = false
        val t0 = now
        for (t in targets) {
            val r = Rect(t.rect)
            if (!r.intersect(screen) || r.width() < 8 || r.height() < 8) continue
            // A veil is already drawn here: the screenshot shows our veil, not the content.
            if (veiled.any { Rect.intersects(it, r) && overlapRatio(it, r) > 0.6f }) continue

            val crop = Bitmap.createBitmap(shot, r.left, r.top, r.width(), r.height())
            val hash = dHash(crop)
            // A whole screen (video, games) needs a clearer signal than one picture.
            val whole = nodes.isEmpty() || r.width().toLong() * r.height() >= screen.width().toLong() * screen.height() * 6 / 10
            val hit = verdictCache.get(hash) ?: run {
                fun ns(b: Bitmap) = c.classify(b).let { Verdicts.Nsfw(it.explicit, it.sexy) }
                val o = objects
                val views = mutableListOf<() -> Verdicts.Objects>()
                if (o != null) {
                    views += { o.classify(crop) }
                    if (whole && crop.width > 64 && crop.height > 64) views += {
                        val side = minOf(crop.width, crop.height)
                        val sq = Bitmap.createBitmap(crop, (crop.width - side) / 2, (crop.height - side) / 2, side, side)
                        o.classify(sq).also { sq.recycle() }
                    }
                }
                val h = Verdicts.image(
                    nsfw = { ns(crop) },
                    nsfwMirrored = {
                        val m = android.graphics.Matrix().apply { preScale(-1f, 1f) }
                        val flipped = Bitmap.createBitmap(crop, 0, 0, crop.width, crop.height, m, false)
                        ns(flipped).also { flipped.recycle() }
                    },
                    nsfwCentre = {
                        val dx = (crop.width * 0.075f).toInt(); val dy = (crop.height * 0.075f).toInt()
                        val centre = Bitmap.createBitmap(crop, dx, dy, crop.width - 2 * dx, crop.height - 2 * dy)
                        ns(centre).also { centre.recycle() }
                    },
                    objects = views, isAd = t.isAd, whole = whole, p = p, sharpness = sharpnessOf(crop),
                )
                (h ?: NO_HIT).also { verdictCache.put(hash, it) }
            }
            crop.recycle()
            if (hit === NO_HIT) continue
            if (confirmer.confirm(hit, r.left, r.top, r.right, r.bottom, now)) {
                decisions += r to hit
                HiddenCounter.count(this, "img:$hash")
            } else unconfirmed = true
        }
        Log.d(TAG, "classified ${targets.size} regions in ${SystemClock.uptimeMillis() - t0}ms")

        main.post {
            // "Block" closes the whole screen only when the model is sure; otherwise the picture is blurred.
            val block = decisions.firstOrNull { Verdicts.closesScreen(it.second, p) }
            if (block != null && foregroundPackage == pkgAtShot) {
                val cat = block.second.category
                fullScreenVeil("content", p.blockMessageHe, "content" to (Policy.CATEGORY_LABELS[cat] ?: cat), category = cat, closePage = true, signature = lastSignature)
            } else {
                for ((r, hit) in decisions) {
                    overlay.show("r:i:${r.flattenToString()}", r, hit.category, p.blockMessageHe, shot)
                }
            }
            scanning = false
            // Seen once: look again right away to confirm (or drop) it.
            if (unconfirmed) requestScan(SCREENSHOT_INTERVAL_MS)
        }
    }

    private val sharpPixels = IntArray(224 * 224)

    /** How sharp [crop] is, on the 224x224 picture the models see (see Verdicts.sharpness). */
    private fun sharpnessOf(crop: Bitmap): Float {
        val small = Bitmap.createScaledBitmap(crop, 224, 224, true)
        small.getPixels(sharpPixels, 0, 224, 0, 0, 224, 224)
        if (small !== crop) small.recycle()
        return Verdicts.sharpness(sharpPixels, 224, 224)
    }

    // ---------------------------------------------------------------- text veil colours

    /** A small copy of the last screenshot, to colour text veils like the page behind them. */
    private var lastShot: Bitmap? = null
    private var lastShotAt = 0L
    private var lastShotPkg: String? = null

    private fun rememberShot(shot: Bitmap) {
        lastShot?.recycle()
        lastShot = Bitmap.createScaledBitmap(shot, maxOf(1, shot.width / SHOT_SCALE), maxOf(1, shot.height / SHOT_SCALE), false)
        lastShotAt = SystemClock.uptimeMillis()
        lastShotPkg = foregroundPackage
        // Text veils drawn before this screenshot get the page's real colour now.
        overlay.recolorText { r -> sampleBackground(r) }
    }

    /**
     * The page colour right around [r] (just outside it, so our own veil is never sampled).
     * Falls back to the system light/dark surface colour.
     */
    private fun sampleBackground(r: Rect): Int? {
        val shot = lastShot
        if (shot == null || SystemClock.uptimeMillis() - lastShotAt > 4000 || lastShotPkg != foregroundPackage) return null
        val pts = listOf(
            r.left - 3 to r.centerY(), r.right + 3 to r.centerY(),
            r.centerX() to r.top - 3, r.centerX() to r.bottom + 3,
            r.left - 3 to r.top - 3, r.right + 3 to r.bottom + 3,
        )
        val colors = pts.mapNotNull { (x, y) ->
            val sx = x / SHOT_SCALE
            val sy = y / SHOT_SCALE
            if (sx in 0 until shot.width && sy in 0 until shot.height) shot.getPixel(sx, sy) else null
        }
        if (colors.isEmpty()) return null
        // The most common colour wins (the page background), ignoring neighbouring text or images.
        return colors.groupingBy { it and 0xF0F0F0 }.eachCount().maxBy { it.value }.key
            .let { key -> colors.first { (it and 0xF0F0F0) == key } } or (0xFF shl 24)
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

    private fun isBlockedApp(pkg: String, p: Policy): Boolean {
        if (p.blockedApps.isEmpty() || pkg == packageName) return false
        return Rules.anyAppMatches(p.blockedApps, appLabel(pkg), pkg)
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

    /**
     * The block screen. [request] is what the child can ask the parent for (kind, target).
     * "Back to the home screen" closes the block and goes home.
     */
    private fun fullScreenVeil(
        kind: String, message: String, request: Pair<String, String>?, category: String = kind,
        closePage: Boolean = false, signature: Int = 0,
    ) {
        val r = screenRect()
        overlay.removeWhere { key, _ -> key.startsWith("r:") || (key.startsWith("full:") && key != "full:$kind") }
        val fresh = !overlay.has("full:$kind")
        overlay.showFull("full:$kind", r, category, message, request) {
            if (kind == "recents") closeAllRecents()
            performGlobalAction(GLOBAL_ACTION_HOME)
            // Let the home screen come up before the block goes, so the content never flashes.
            main.postDelayed({ overlay.remove("full:$kind"); foregroundPackage = null; requestScan(0) }, 350)
        }
        if (closePage) closeBlockedPage(fresh, signature)
    }

    /**
     * Blocked content, site or search: the page under the block is closed at once (Back), so
     * it is not left open behind the block or in the "recent apps" picture. If Back does not
     * move away from it, Veila tries again, then goes to the home screen.
     */
    private fun closeBlockedPage(fresh: Boolean, signature: Int) {
        val now = SystemClock.uptimeMillis()
        val e = blockEpisode
        if (fresh || e == null) {
            blockEpisode = BlockEpisode(signature, now)
        } else {
            if (e.cleared) { e.signature = signature; e.cleared = false }
            if (now - e.lastBack < CLOSE_RETRY_MS) return
            if (e.backs >= CLOSE_TRIES) {
                if (!e.wentHome) {
                    e.wentHome = true
                    foregroundPackage?.let { tainted += it }
                    performGlobalAction(GLOBAL_ACTION_HOME)
                }
                return
            }
        }
        val ep = blockEpisode!!
        ep.backs++
        ep.lastBack = now
        performGlobalAction(GLOBAL_ACTION_BACK)
        main.postDelayed({ requestScan(0) }, CLOSE_RETRY_MS)
    }

    private class BlockEpisode(var signature: Int, var lastBack: Long) {
        var backs = 0
        var cleared = false
        var wentHome = false
    }

    private var blockEpisode: BlockEpisode? = null
    private var lastSignature = 0
    /** Apps left showing blocked content: their picture in "recent apps" is covered. */
    private val tainted = HashSet<String>()
    private val confirmer = Verdicts.Confirmer()

    private val RECENTS_WORDS = listOf("סגור הכל", "סגירת הכל", "נקה הכל", "close all", "clear all")

    /** The "recent apps" screen is open (it has a "close all" button). */
    private fun recentsOpen(): Boolean {
        for (w in windows) {
            val root = w.root ?: continue
            if (root.packageName?.toString() !in uncounted) continue
            var found = false
            walk(root, 0) { n ->
                if (found) return@walk
                val t = (n.text ?: n.contentDescription)?.toString()?.lowercase() ?: return@walk
                if (RECENTS_WORDS.any { it in t }) found = true
            }
            if (found) return true
        }
        return false
    }

    /** Presses "close all" on the recent apps screen, so the closed page's picture goes too. */
    private fun closeAllRecents() {
        for (w in windows) {
            val root = w.root ?: continue
            var target: AccessibilityNodeInfo? = null
            walk(root, 0) { n ->
                if (target != null) return@walk
                val t = (n.text ?: n.contentDescription)?.toString()?.lowercase() ?: return@walk
                if (RECENTS_WORDS.any { it in t }) target = n
            }
            var node = target
            while (node != null && !node.isClickable) node = node.parent
            if (node?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true) { tainted.clear(); return }
        }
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
        private const val SCREENSHOT_INTERVAL_MS = 340L // Android allows ~3 screenshots per second
        private const val SYNC_INTERVAL_MS = 3 * 60_000L
        internal const val SYNC_ACTIVE_MS = 10_000L
        private const val SHOT_SCALE = 4
        private const val CLOSE_RETRY_MS = 700L
        private const val CLOSE_TRIES = 3
        private val NO_HIT = Verdicts.Hit("", 0f, false)

        val IMAGE_CATEGORIES = setOf("nudity", "sexual_suggestive", "immodest_ads", "weapons", "drugs_alcohol", "gambling")

        private val CALL_APPS = setOf(
            "com.android.server.telecom", "com.android.incallui", "com.samsung.android.incallui",
            "com.google.android.dialer", "com.samsung.android.dialer", "com.android.dialer",
            "com.android.emergency", "com.samsung.android.emergency", "com.google.android.apps.safetyhub",
        )

        /** Reaction speed, chosen by the parent: battery saver, normal, fast (default), instant. */
        internal fun speedFor(level: Int) = when (level) {
            0 -> Speed(debounceMs = 300, periodicMs = 3000, maxImages = 4)
            1 -> Speed(debounceMs = 120, periodicMs = 1500, maxImages = 7)
            3 -> Speed(debounceMs = 0, periodicMs = 400, maxImages = 14)
            else -> Speed(debounceMs = 50, periodicMs = 800, maxImages = 10)
        }
        private const val MIN_IMAGE_DP = 72

        @Volatile
        var running = false
            private set
    }
}
