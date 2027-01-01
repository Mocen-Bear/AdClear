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
    val selectors: List<Selector>,
    /**
     * 可选：按屏幕比例的位置兜底点击，仅用于无障碍节点完全读不到“跳过”的开屏广告。
     * 值为 x/y 相对屏幕的 0~1 比例，比如 0.9/0.08 表示靠右上角。
     * 只有在选择器全部匹配失败、且仍处于开屏窗口内时才会使用，默认 null 不启用。
     */
    val coordX: Float? = null,
    val coordY: Float? = null
) {
    /** 是否配置了坐标兜底。 */
    val hasCoordFallback: Boolean
        get() = coordX != null && coordY != null
}
