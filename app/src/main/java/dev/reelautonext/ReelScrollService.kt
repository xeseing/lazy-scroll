package dev.reelautonext

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.accessibilityservice.GestureDescription
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.widget.ImageView

const val TAG = "ReelAutoNext"
const val PREFS = "prefs"
const val KEY_ENABLED = "enabled" // master switch (app toggle + Quick Settings tile)
const val KEY_AUTO_SKIP = "auto_skip"
const val AUTO_SKIP_DEFAULT = true
const val KEY_OVERLAY = "overlay"
const val OVERLAY_DEFAULT = true

/** Same set as accessibility_service_config.xml; restored when the master switch goes back on. */
private const val EVENT_TYPES = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED or
    AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED or AccessibilityEvent.TYPE_VIEW_SCROLLED

private const val CHECK_THROTTLE_MS = 1000L
private const val POLL_MS = 500L // progress read: enough for YouTube's 1 s steps and IG's 300 ms end margin + wrap
private const val SWIPE_COOLDOWN_MS = 1200L
private const val TICK_LOG_THROTTLE_MS = 5000L
private const val STALE_MS = 3000L
private const val OVERLAY_SIZE_DP = 48
private const val OVERLAY_MARGIN_DP = 12
private const val OVERLAY_ICON_DP = 30
private const val TAP_DEBOUNCE_MS = 500L

class ReelScrollService : AccessibilityService() {
    private val handler = Handler(Looper.getMainLooper())
    private val progress = ProgressDetector()
    private val prefs by lazy { getSharedPreferences(PREFS, Context.MODE_PRIVATE) }
    // !! in case the SDK stub marks getSystemService(Class) @Nullable (would not compile otherwise).
    private val power by lazy { getSystemService(PowerManager::class.java)!! }
    private val wm by lazy { getSystemService(WindowManager::class.java)!! }

    private var master = false // KEY_ENABLED
    private var autoSkip = AUTO_SKIP_DEFAULT
    private var overlayOn = OVERLAY_DEFAULT // floating Next button
    private var running: Boolean? = null // detection on; null = not applied yet
    private var receiverOn = false
    private var active: AppProfile? = null // app whose reels/shorts player is on screen
    private var polling = false
    private var cooldownUntil = 0L
    private var lastCheck = 0L
    private var lastTickLog = 0L
    private var lastSwipeAt = 0L
    private var progressNode: AccessibilityNodeInfo? = null // bar the last reading came from
    private var stalePos = -1L
    private var stalePosSince = 0L
    private var lastStaleLog = 0L
    private val tracker = ActiveTracker()

    private var overlay: View? = null
    private var overlayShown = false
    private val windowBounds = Rect()

    // Field = strong reference; SharedPreferences only keeps listeners weakly.
    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == KEY_ENABLED || key == KEY_AUTO_SKIP || key == KEY_OVERLAY) applyPrefs()
    }

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_SCREEN_OFF) {
                hideOverlay()
                updatePolling()
            } else {
                scheduleCheck(SystemClock.uptimeMillis()) // screen on / unlocked: re-detect, re-place overlay
            }
        }
    }

    private val checkRunnable = Runnable { checkReels() }

    private val tick = object : Runnable {
        override fun run() {
            // packageNames filter hides other apps' events, so detect leaving the app here. Leaving needs two misses
            // ≥ 1 s apart (ActiveTracker), so a PiP taking focus or a transient null root doesn't reset the detector.
            val now = SystemClock.uptimeMillis()
            val app = findAppRoot()
            if (app == null || app.first !== active) applyTracker(null, now, app)
            updatePolling()
            if (!polling) return
            val p = active
            val r = app?.second?.takeIf { app.first === p }
            if (p != null && r != null && now >= cooldownUntil) { // app window not readable this tick: skip, don't guess
                // Only the video's own progress bar; no progress readable = no auto-skip (the Next button still works).
                val prog = p.readProgress(r)
                if (prog != null) {
                    // A different bar = a different video (e.g. a manual swipe with the same whole-second duration).
                    if (prog.node != progressNode) {
                        if (progressNode != null) Log.d(TAG, "progress bar changed -> reset")
                        resetProgress()
                        progressNode = prog.node
                    }
                    val pos = prog.posMs
                    val dur = prog.durMs
                    logIfStale(pos, now)
                    tickLog(now) { "path=progress pos/dur=$pos/$dur" }
                    if (progress.onProgress(pos, dur)) swipe("progress")
                } else {
                    tickLog(now) { "path=none (progress not readable)" }
                }
            }
            handler.postDelayed(this, POLL_MS)
        }
    }

    private inline fun tickLog(now: Long, msg: () -> String) {
        if (now - lastTickLog < TICK_LOG_THROTTLE_MS) return
        lastTickLog = now
        Log.d(TAG, msg())
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        prefs.registerOnSharedPreferenceChangeListener(prefListener)
        Log.d(TAG, "service connected")
        applyPrefs()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (running != true) return // events are switched off while idle; this only guards in-flight ones
        val pkg = event.packageName?.toString()
        if (PROFILES.none { it.pkg == pkg }) return
        val now = SystemClock.uptimeMillis()
        if (event.eventType == AccessibilityEvent.TYPE_VIEW_SCROLLED && now >= cooldownUntil) {
            Log.d(TAG, "manual scroll -> reset")
            resetProgress()
        }
        scheduleCheck(now)
    }

    override fun onInterrupt() {
        stopAll()
    }

    override fun onDestroy() {
        prefs.unregisterOnSharedPreferenceChangeListener(prefListener)
        setReceiver(false)
        stopAll()
        super.onDestroy()
    }

    private fun stopAll() {
        handler.removeCallbacksAndMessages(null)
        polling = false
        hideOverlay()
    }

    /**
     * Master switch. Off (or both options off) = completely idle: no overlay, no handler callbacks, no screen
     * receiver, and eventTypes = 0 so the system stops delivering events. The service stays bound, so turning it
     * back on needs no trip to Accessibility settings.
     */
    private fun applyPrefs() {
        master = prefs.getBoolean(KEY_ENABLED, false)
        autoSkip = prefs.getBoolean(KEY_AUTO_SKIP, AUTO_SKIP_DEFAULT)
        overlayOn = prefs.getBoolean(KEY_OVERLAY, OVERLAY_DEFAULT)
        val run = master && (autoSkip || overlayOn)
        Log.d(TAG, "master=$master autoSkip=$autoSkip overlay=$overlayOn -> running=$run")
        if (run != running) {
            running = run
            setEventTypes(if (run) EVENT_TYPES else 0)
            setReceiver(run)
            if (!run) {
                stopAll()
                tracker.clear()
                active = null
                resetProgress()
                return
            }
        }
        if (!run) return
        updatePolling()
        if (!overlayOn) hideOverlay()
        scheduleCheck(SystemClock.uptimeMillis())
    }

    private fun setEventTypes(types: Int) {
        val info: AccessibilityServiceInfo = serviceInfo ?: return
        info.eventTypes = types
        serviceInfo = info
    }

    private fun setReceiver(on: Boolean) {
        if (on == receiverOn) return
        receiverOn = on
        if (on) {
            registerReceiver(screenReceiver, IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_USER_PRESENT)
            })
        } else {
            unregisterReceiver(screenReceiver)
        }
    }

    private fun resetProgress() {
        progress.reset()
        progressNode = null
    }

    /** Diagnostic: the same position read for > 3 s while polling (a stale node, or simply paused). */
    private fun logIfStale(pos: Long, now: Long) {
        if (pos != stalePos) {
            stalePos = pos
            stalePosSince = now
        } else if (now - stalePosSince > STALE_MS && now - lastStaleLog >= TICK_LOG_THROTTLE_MS) {
            lastStaleLog = now
            Log.d(TAG, "stale pos=$pos for ${now - stalePosSince}ms")
        }
    }

    /** Trailing throttle: at most one check per CHECK_THROTTLE_MS, and the latest state is always checked. */
    private fun scheduleCheck(now: Long) {
        handler.removeCallbacks(checkRunnable)
        handler.postDelayed(checkRunnable, (lastCheck + CHECK_THROTTLE_MS - now).coerceAtLeast(0))
    }

    private fun checkReels() {
        val now = SystemClock.uptimeMillis()
        lastCheck = now
        if (running != true) return
        val app = findAppRoot()
        val seen = app?.takeIf { (p, root) ->
            p.screenIds.any { id -> root.findAccessibilityNodeInfosByViewId(id).any { it.isVisibleToUser } }
        }
        applyTracker(seen?.first, now, app)
        // Shown in this same pass as the player is confirmed; hidden during a pending leave until re-confirmed.
        val p = active
        if (p != null && app?.first === p && overlayOn && power.isInteractive) showOverlay(p) else hideOverlay()
        // Keep re-checking while a player is (or may still be) up: other apps' events are filtered out, so this is
        // how we confirm a pending leave and notice the user left (also retries a null root).
        if (active != null || overlayShown) scheduleCheck(now)
    }

    /**
     * Root of a profile app: the focused window if it is one; else a profile app's full-screen application window
     * that is still there (focus can sit on a PiP, e.g. a WhatsApp call, or another overlay).
     */
    private fun findAppRoot(): Pair<AppProfile, AccessibilityNodeInfo>? {
        val focused = rootInActiveWindow
        if (focused != null) profileOf(focused)?.let { return it to focused }
        val screen = wm.currentWindowMetrics.bounds
        for (w in windows) {
            if (w.type != AccessibilityWindowInfo.TYPE_APPLICATION) continue
            w.getBoundsInScreen(windowBounds)
            if (windowBounds.width() < screen.width() * 0.9f || windowBounds.height() < screen.height() * 0.7f) continue
            val root = w.root ?: continue
            profileOf(root)?.let { return it to root }
        }
        return null
    }

    private fun profileOf(root: AccessibilityNodeInfo): AppProfile? {
        val pkg = root.packageName?.toString()
        return PROFILES.firstOrNull { it.pkg == pkg }
    }

    /** [seen] = profile whose player was just confirmed on screen, or null for a miss. */
    private fun applyTracker(seen: AppProfile?, now: Long, app: Pair<AppProfile, AccessibilityNodeInfo>?) {
        val pkg = tracker.update(seen?.pkg, now)
        setActive(PROFILES.firstOrNull { it.pkg == pkg }) {
            if (seen != null) "player visible"
            else "left: focused=${rootInActiveWindow?.packageName} appWindow=${app?.first?.pkg}"
        }
    }

    private fun setActive(profile: AppProfile?, reason: () -> String) {
        if (profile !== active) {
            Log.d(TAG, "active=${profile?.pkg} (${reason()})")
            active = profile
            resetProgress()
            hideOverlay() // re-shown at the new profile's height in the same check
        }
        updatePolling()
    }

    private fun updatePolling() {
        val should = running == true && autoSkip && active != null && power.isInteractive
        if (should == polling) return
        polling = should
        handler.removeCallbacks(tick)
        if (should) {
            resetProgress() // stale position from before must not look like a wrap
            handler.post(tick)
        }
        Log.d(TAG, "polling=$should")
    }

    /** Static spot: left edge, level with the profile's like button. Computed once per show, never moved. */
    private fun showOverlay(profile: AppProfile) {
        if (overlayShown) return
        val view = overlay ?: createOverlay().also { overlay = it }
        val screen = wm.currentWindowMetrics.bounds
        val density = resources.displayMetrics.density
        val size = (OVERLAY_SIZE_DP * density).toInt()
        val lp = overlayParams(size).apply {
            x = (OVERLAY_MARGIN_DP * density).toInt()
            y = (screen.height() * profile.nextButtonCenterYFrac - size / 2f).toInt()
                .coerceIn(0, maxOf(0, screen.height() - size))
        }
        try {
            wm.addView(view, lp)
            overlayShown = true
        } catch (e: RuntimeException) { // e.g. BadTokenException; never let the overlay crash the service
            Log.w(TAG, "overlay failed", e)
            try {
                wm.removeViewImmediate(view) // start clean so the next check re-adds it
            } catch (ignored: RuntimeException) {
                // was not attached
            }
        }
    }

    /** Removed (not just GONE) so the empty window cannot swallow touches meant for the app. */
    private fun hideOverlay() {
        val view = overlay ?: return
        if (!overlayShown) return
        overlayShown = false
        try {
            wm.removeView(view)
        } catch (e: RuntimeException) {
            Log.w(TAG, "overlay remove failed", e)
        }
    }

    private fun overlayParams(size: Int) = WindowManager.LayoutParams(
        size,
        size,
        // Accessibility overlay: added from this service's context, needs no SYSTEM_ALERT_WINDOW permission.
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP or Gravity.START
        // x/y are raw screen pixels: no inset or cutout offsets.
        fitInsetsTypes = 0
        layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
    }

    private fun createOverlay(): View = ImageView(this).apply {
        // Plain icon like the apps' own action icons: ~30dp glyph centred in the 48dp touch target, no background.
        setImageResource(R.drawable.ic_next_plain)
        val pad = ((OVERLAY_SIZE_DP - OVERLAY_ICON_DP) / 2 * resources.displayMetrics.density).toInt()
        setPadding(pad, pad, pad, pad)
        contentDescription = getString(R.string.next_cd)
        setOnClickListener { v ->
            // Stale button (app no longer on screen): just remove it.
            val app = findAppRoot()
            if (app == null || app.first !== active) {
                hideOverlay()
                return@setOnClickListener
            }
            val now = SystemClock.uptimeMillis()
            if (now - lastSwipeAt < TAP_DEBOUNCE_MS) return@setOnClickListener
            lastSwipeAt = now // also blocks a second tap during the press animation
            v.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
            v.animate().scaleX(0.85f).scaleY(0.85f).alpha(0.6f).setDuration(70).withEndAction {
                v.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(90).start()
                swipe("button")
            }.start()
        }
    }


    private fun swipe(reason: String) {
        val bounds = wm.currentWindowMetrics.bounds
        val x = bounds.width() * 0.5f
        val path = Path().apply {
            moveTo(x, bounds.height() * 0.72f)
            lineTo(x, bounds.height() * 0.28f)
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 200))
            .build()
        val now = SystemClock.uptimeMillis()
        lastSwipeAt = now
        cooldownUntil = now + SWIPE_COOLDOWN_MS
        resetProgress()
        Log.d(TAG, "swipe ($reason)")
        dispatchGesture(gesture, null, null)
    }
}
