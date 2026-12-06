package com.adoff.app.rules

enum class Region {
    ANY,
    TOP,
    TOP_RIGHT,
    BOTTOM
}

/**
 * 规则触发时机。
 *
 * SPLASH  —— 只在前台启动窗口 / 用户操作窗口内生效，用于开屏广告。
 * ANYTIME —— 任何窗口内容变化或滚动后都检查，用于页面内常驻广告（如底部横幅）。
 */
enum class RuleTrigger {
    SPLASH,
    ANYTIME
}

data class Selector(
    val textRegex: Regex? = null,
    val viewIdRegex: Regex? = null,
    val descRegex: Regex? = null,
    val region: Region = Region.ANY
)

data class AdRule(
    val id: String,
    val packageName: String,
    val activityRegex: Regex? = null,
    val windowMs: Long = 8_000L,
    val trigger: RuleTrigger = RuleTrigger.SPLASH,
    val selectors: List<Selector>
)
