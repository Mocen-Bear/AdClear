package com.adoff.app.service

import android.accessibilityservice.AccessibilityService
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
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

    /** 每个包的实际开屏窗口长度：有专属规则时只按专属规则，没有时才用 `*` 通用规则。 */
    private val splashWindowMs = HashMap<String, Long>()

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
        resetState()
        Log.d(TAG, "service connected, rules=${rules.count}")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val e = event ?: return
        if (!::prefs.isInitialized || !::rules.isInitialized) return

        val pkg = e.packageName?.toString().orEmpty()
        if (pkg.isBlank() || pkg == packageName) return

        val now = SystemClock.elapsedRealtime()
        if (pkg != lastPackage) {
            // 只有从系统桌面 / 启动器切进来，才算一次真正的应用启动。
            // 应用内部活动切换（如广告页 → 首页）不应重开扫描窗口，否则会误点子页面。
            val fromLauncher = lastPackage.isBlank() || lastPackage == launcherPackage()
            // 切到新包：清掉旧包的轮询和过期状态。
            if (polling && pollingPackage != pkg) stopPolling()
            lastPackage = pkg
            launchAt.clear()
            splashDone.clear()
            clicksThisLaunch = 0
            // 只有从桌面 / 启动器进入本包时才开启新一轮扫描窗口；
            // 包内页面切换（如广告页 → 首页）不重开，避免误点子页面。
            if (fromLauncher) {
                launchAt[pkg] = now
            }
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
                // 不再因任意一次用户触摸就永久结束开屏扫描。
                // 只处理真正的页面切换：若窗口类名变化，说明广告页可能已离开。
                val activity = e.className?.toString().orEmpty()
                if (activity.isNotBlank() && activity != lastActivity[pkg]) {
                    lastActivity[pkg] = activity
                }
            }
        }
    }

    private fun inSplashWindow(pkg: String, now: Long): Boolean {
        if (pkg in splashDone) return false
        val start = launchAt[pkg] ?: return false
        return now - start < windowFor(pkg)
    }

    /**
     * 取该包的开屏窗口长度。
     *
     * 专属规则优先：该包有专属规则时只按专属规则的最大 windowMs 计算，
     * 不混用 `*` 通用规则，避免通用规则把不该扫的包撑长窗口造成误点。
     * 只有该包完全没有专属规则时，才退回 `*` 通用规则。
     * 都没有时以内置 6 秒兜底。
     */
    private fun windowFor(pkg: String): Long {
        splashWindowMs[pkg]?.let { return it }
        val dedicated = rules.packageRules(pkg)
        val candidates = if (dedicated.isNotEmpty()) dedicated else rules.genericRules()
        var max = WINDOW_MS
        candidates.forEach { rule ->
            if (rule.trigger == com.adoff.app.rules.RuleTrigger.SPLASH && rule.windowMs > max) {
                max = rule.windowMs
            }
        }
        splashWindowMs[pkg] = max
        return max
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
            // 窗口结束：清掉本轮状态，避免切包后残留脏数据。
            launchAt.remove(pkg)
            splashDone.remove(pkg)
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

    /** 系统桌面 / 启动器包名，用来区分"从桌面进入应用"和"应用内部页面切换"。 */
    private fun launcherPackage(): String {
        val intent = android.content.Intent(android.content.Intent.ACTION_MAIN)
            .addCategory(android.content.Intent.CATEGORY_HOME)
        val resolved = packageManager.resolveActivity(intent, 0) ?: return ""
        return resolved.activityInfo?.packageName.orEmpty()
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
        // 点中后不结束整轮扫描：保留窗口，靠 MAX_CLICKS 和 CLICK_GAP_MS 防连点，
        // 这样换图、第一次没点到真正可点节点时还有重试机会。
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

    /** 清理状态，服务重连或规则重载后调用。 */
    private fun resetState() {
        handler.removeCallbacksAndMessages(null)
        stopPolling()
        launchAt.clear()
        splashDone.clear()
        splashWindowMs.clear()
        lastActivity.clear()
        lastPackage = ""
        clicksThisLaunch = 0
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
        )

        if (target != null) {
            return if (RuleEngine.click(this, target)) {
                prefs.incSkipped()
                target.rule.id
            } else {
                null
            }
        }

        // 选择器全没命中：如果开屏窗口内，尝试用规则里配置的坐标兜底。
        // 这是最后手段，只在规则显式写了 coord 时才启用；
        // 并且先确认当前屏幕确实像是开屏广告，避免在子页面误点。
        if (!splashOnly) return null
        val coordRule = packageRules.firstOrNull {
            it.trigger == com.adoff.app.rules.RuleTrigger.SPLASH && it.hasCoordFallback
        } ?: return null
        if (!looksLikeSplash(root, pkg)) return null
        if (!RuleEngine.tapRuleCoord(this, coordRule, width, height)) return null
        prefs.incSkipped()
        Log.d(TAG, "coord-clicked ${coordRule.id} in $pkg")
        return coordRule.id
    }

    /**
     * 粗略判断当前界面是否还在开屏广告：
     * 开屏页通常整屏是广告图的少数节点，可点击节点极少（只有“跳过”）。
     * 只是给坐标兜底加一道保险，宁可漏点也不在子页面乱点。
     */
    private fun looksLikeSplash(root: AccessibilityNodeInfo, pkg: String): Boolean {
        if (root.packageName?.toString() != pkg) return false
        return countClickable(root) <= 1
    }

    /** 统计可见的、可点击的节点数量。 */
    private fun countClickable(root: AccessibilityNodeInfo): Int {
        val stack = ArrayDeque<AccessibilityNodeInfo>()
        stack.add(root)
        var count = 0
        var visited = 0
        while (stack.isNotEmpty() && visited < 1_500) {
            val node = stack.removeLast()
            visited++
            if (!node.isVisibleToUser) continue
            if (node.isClickable) count++
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { stack.add(it) }
            }
            if (count > 1) return count
        }
        return count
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
