package com.adoff.app.util

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import android.view.accessibility.AccessibilityManager

object AccessibilityUtil {
    fun isEnabled(context: Context): Boolean {
        val expected = ComponentName(context, com.adoff.app.service.SkipAccessibilityService::class.java)

        val enabledList = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ).orEmpty()
        if (enabledList.split(':').any { ComponentName.unflattenFromString(it) == expected }) {
            return true
        }

        val manager = context.getSystemService(Context.ACCESSIBILITY_SERVICE)
            as? AccessibilityManager ?: return false
        return manager.getEnabledAccessibilityServiceList(
            AccessibilityServiceInfo.FEEDBACK_ALL_MASK
        ).any {
            it.resolveInfo?.serviceInfo?.packageName == context.packageName
        }
    }
}
