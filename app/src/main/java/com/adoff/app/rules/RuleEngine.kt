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

        val path = Path().apply {
            moveTo(rect.exactCenterX(), rect.exactCenterY())
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 50))
            .build()
        return service.dispatchGesture(gesture, null, null)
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

        var checked = false
        selector.textRegex?.let {
            checked = true
            if (!it.containsMatchIn(text)) return false
        }
        selector.descRegex?.let {
            checked = true
            if (!it.containsMatchIn(desc)) return false
        }
        selector.viewIdRegex?.let {
            checked = true
            if (!it.containsMatchIn(viewId)) return false
        }
        if (!checked) return false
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
