package com.adoff.app.rules

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo

object RuleEngine {

    data class Target(
        val node: AccessibilityNodeInfo,
        val rule: AdRule,
        val selector: Selector
    )

    fun findTarget(
        root: AccessibilityNodeInfo,
        rules: List<AdRule>,
        activity: String?,
        width: Int,
        height: Int,
        splashOnly: Boolean = false
    ): Target? {
        if (rules.isEmpty() || width <= 0 || height <= 0) return null

        val active = rules.filter { rule ->
            val triggerOk = !splashOnly || rule.trigger == RuleTrigger.SPLASH
            triggerOk && (
                rule.activityRegex == null ||
                    activity == null ||
                    rule.activityRegex.containsMatchIn(activity)
                )
        }
        if (active.isEmpty()) return null

        val stack = ArrayDeque<AccessibilityNodeInfo>()
        stack.add(root)
        var visited = 0

        while (stack.isNotEmpty() && visited < 2_500) {
            val node = stack.removeLast()
            visited++
            if (!node.isVisibleToUser) continue

            for (rule in active) {
                for (selector in rule.selectors) {
                    if (matches(node, selector, width, height)) {
                        return Target(node, rule, selector)
                    }
                }
            }

            for (i in 0 until node.childCount) {
                val child = node.getChild(i) ?: continue
                stack.add(child)
            }
        }
        return null
    }

    fun click(service: AccessibilityService, target: Target): Boolean {
        var node: AccessibilityNodeInfo? = target.node
        var depth = 0
        while (node != null && depth < 5) {
            if (node.isEnabled && node.isClickable &&
                node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            ) {
                return true
            }
            node = node.parent
            depth++
        }

        val rect = Rect()
        target.node.getBoundsInScreen(rect)
        if (rect.width() <= 0 || rect.height() <= 0) return false

        return tap(service, rect.exactCenterX(), rect.exactCenterY())
    }

    /** 在屏幕指定坐标做一次短按手势。 */
    fun tap(service: AccessibilityService, x: Float, y: Float): Boolean {
        val path = Path().apply { moveTo(x, y) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 50))
            .build()
        return service.dispatchGesture(gesture, null, null)
    }

    /**
     * 按规则里的比例坐标兜底点击（coordX/coordY 为 0~1 的屏幕比例）。
     * 只应在选择器完全匹配不到节点、且确知该广告的跳过按钮固定在屏幕某处时使用。
     */
    fun tapRuleCoord(
        service: AccessibilityService,
        rule: AdRule,
        width: Int,
        height: Int
    ): Boolean {
        val x = rule.coordX ?: return false
        val y = rule.coordY ?: return false
        if (width <= 0 || height <= 0) return false
        return tap(service, width * x, height * y)
    }

    private fun matches(
        node: AccessibilityNodeInfo,
        selector: Selector,
        width: Int,
        height: Int
    ): Boolean {
        if (!node.isEnabled) return false

        val text = node.text?.toString().orEmpty()
        val desc = node.contentDescription?.toString().orEmpty()
        val viewId = node.viewIdResourceName.orEmpty()

        // 一条选择器里若写了多个条件，按 OR 匹配：文字 / 描述 / id 命中任意一个即可。
        // 这样一条选择器可以同时兜住"跳过"按钮在不同机型上的不同暴露方式，
        // 而不是要求 text 和 viewId 同时成立（那通常不会发生）。
        val hasCondition = selector.textRegex != null ||
            selector.descRegex != null ||
            selector.viewIdRegex != null
        if (!hasCondition) return false

        val matched = (selector.textRegex?.containsMatchIn(text) == true) ||
            (selector.descRegex?.containsMatchIn(desc) == true) ||
            (selector.viewIdRegex?.containsMatchIn(viewId) == true)
        if (!matched) return false
        if (!inRegion(node, selector.region, width, height)) return false

        return node.isClickable || hasClickableAncestor(node)
    }

    private fun inRegion(
        node: AccessibilityNodeInfo,
        region: Region,
        width: Int,
        height: Int
    ): Boolean {
        if (region == Region.ANY) return true

        val rect = Rect()
        node.getBoundsInScreen(rect)
        if (rect.width() <= 0 || rect.height() <= 0) return false

        val cx = rect.exactCenterX()
        val cy = rect.exactCenterY()
        return when (region) {
            Region.ANY -> true
            Region.TOP -> cy < height * 0.30f
            Region.TOP_RIGHT -> cx > width * 0.55f && cy < height * 0.35f
            Region.BOTTOM -> cy > height * 0.70f
        }
    }

    private fun hasClickableAncestor(node: AccessibilityNodeInfo): Boolean {
        var parent = node.parent
        var depth = 0
        while (parent != null && depth < 5) {
            if (parent.isEnabled && parent.isClickable) return true
            parent = parent.parent
            depth++
        }
        return false
    }
}
