package com.adoff.app.service

import android.accessibilityservice.AccessibilityService
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import com.adoff.app.data.Prefs
import com.adoff.app.rules.RuleEngine
import com.adoff.app.rules.RuleRepository

/**
 * 广告自动处理服务。
 *
 * 开屏路径（SPLASH 规则）：只在本包首次进入前台后的 [_WINDOW_MS] 内扫描，
 * 且期间一旦命中点击或用户主动操作即停止，绝不因应用内窗口切换而重开。
 * 这样点进任何子界面都不会被当成开屏，避免误点导致界面回退。
 *
 * 常驻路径（ANYTIME 规则）：窗口内容变化或滚动时各检查一次，
 * 只匹配带专属广告 id 的规则（如 Wakeup 底部广告 id_ad_close）。
 */
class SkipAccessibilityService : AccessibilityService() {

    private lateinit var prefs: Prefs
    private lateinit var rules: RuleRepository

    private val handler = Handler(Looper.getMainLooper())

    /** 每个包的开屏扫描起点。 */
    private val launchAt = HashMap<String, Long>()
    private val lastActivity = HashMap<String, String>()

    /** 每个包本轮是否已经结束开屏扫描（用户已操作或已到窗口末尾）。 */
    private val splashDone = HashSet<String>()

    private var lastPackage = ""
    private var lastClickAt = 0L
    private var clicksThisLaunch = 0

    private var polling = false
    private var pollingPackage = ""

    override fun onServiceConnected() {
        super.onServiceConnected()
        prefs = Prefs(this)
        rules = RuleRepository(this)
        rules.load()
        Log.d(TAG, "service connected, rules=${rules.count}")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val e = event ?: return
        if (!::prefs.isInitialized || !::rules.isInitialized) return

        val pkg = e.packageName?.toString().orEmpty()
        if (pkg.isBlank() || pkg == packageName) return

        val now = SystemClock.elapsedRealtime()
        if (pkg != lastPackage) {
            lastPackage = pkg
            launchAt[pkg] = now
            clicksThisLaunch = 0
            splashDone.remove(pkg)
        }

        if (!prefs.masterEnabled || !prefs.isAppEnabled(pkg)) return

        // 常驻广告：任何内容变化、滚动、点击都检查一次，与开屏窗口无关。
        when (e.eventType) {
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED,
            AccessibilityEvent.TYPE_VIEW_SCROLLED,
            AccessibilityEvent.TYPE_VIEW_CLICKED -> scanAnytime(pkg)
        }

        when (e.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                val activity = e.className?.toString().orEmpty()
                if (activity.isNotBlank()) lastActivity[pkg] = activity
                // 只在启动窗口内继续扫描，绝不因窗口切换重开。
                if (inSplashWindow(pkg, now)) startPolling(pkg)
            }

            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED -> {
                if (inSplashWindow(pkg, now)) {
                    scanSplash(pkg)
                    startPolling(pkg)
                }
            }

            AccessibilityEvent.TYPE_VIEW_CLICKED,
            AccessibilityEvent.TYPE_VIEW_SCROLLED -> {
                // 用户已经动手，开屏阶段结束，不再扫开屏，避免误点。
                splashDone.add(pkg)
            }
        }
    }

    private fun inSplashWindow(pkg: String, now: Long): Boolean {
        if (pkg in splashDone) return false
        val start = launchAt[pkg] ?: return false
        return now - start < WINDOW_MS
    }

    private fun startPolling(pkg: String) {
        if (polling && pollingPackage == pkg) return
        polling = true
        pollingPackage = pkg
        loop(pkg)
    }

    private fun loop(pkg: String) {
        if (!prefs.masterEnabled || !prefs.isAppEnabled(pkg)) {
            stopPolling()
            return
        }

        val now = SystemClock.elapsedRealtime()
        if (!inSplashWindow(pkg, now)) {
            stopPolling()
            return
        }

        scanSplash(pkg)
        handler.postDelayed({ loop(pkg) }, POLL_MS)
    }

    private fun stopPolling() {
        polling = false
        pollingPackage = ""
    }

    /** 开屏扫描：只匹配 SPLASH 规则。 */
    private fun scanSplash(pkg: String) {
        if (!prefs.masterEnabled || !prefs.isAppEnabled(pkg)) return
        if (!inSplashWindow(pkg, SystemClock.elapsedRealtime())) return
        if (clicksThisLaunch >= MAX_CLICKS) return

        val now = SystemClock.elapsedRealtime()
        if (now - lastClickAt < CLICK_GAP_MS) return

        val found = scan(pkg, splashOnly = true) ?: return
        clicksThisLaunch++
        lastClickAt = now
        // 点中之后本包开屏阶段结束，不再继续扫。
        splashDone.add(pkg)
        Log.d(TAG, "clicked ${found} in $pkg")
    }

    /** 常驻扫描：只匹配 ANYTIME 规则。 */
    private fun scanAnytime(pkg: String) {
        if (!prefs.masterEnabled || !prefs.isAppEnabled(pkg)) return
        val now = SystemClock.elapsedRealtime()
        if (now - lastClickAt < CLICK_GAP_MS) return

        val found = scan(pkg, splashOnly = false) ?: return
        lastClickAt = now
        Log.d(TAG, "clicked anytime $found in $pkg")
    }

    private fun scan(pkg: String, splashOnly: Boolean): String? {
        val root = rootInActiveWindow ?: return null
        if (root.packageName?.toString() != pkg) return null

        val packageRules = rules.forPackage(pkg)
        if (packageRules.isEmpty()) return null

        val (width, height) = screenSize()
        val target = RuleEngine.findTarget(
            root = root,
            rules = packageRules,
            activity = lastActivity[pkg],
            width = width,
            height = height,
            splashOnly = splashOnly
        ) ?: return null

        return if (RuleEngine.click(this, target)) {
            prefs.incSkipped()
            target.rule.id
        } else {
            null
        }
    }

    private fun screenSize(): Pair<Int, Int> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val wm = getSystemService(WindowManager::class.java)
            val bounds = wm.currentWindowMetrics.bounds
            bounds.width() to bounds.height()
        } else {
            val metrics = resources.displayMetrics
            metrics.widthPixels to metrics.heightPixels
        }
    }

    override fun onInterrupt() {
        // no-op
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        stopPolling()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "AdOffAccessibility"

        private const val WINDOW_MS = 6_000L
        private const val POLL_MS = 100L
        private const val MAX_CLICKS = 3
        private const val CLICK_GAP_MS = 400L
    }
}
