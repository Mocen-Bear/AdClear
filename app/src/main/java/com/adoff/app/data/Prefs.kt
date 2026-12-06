package com.adoff.app.data

import android.content.Context
import android.content.SharedPreferences

class Prefs(context: Context) {
    private val sp: SharedPreferences =
        context.getSharedPreferences("adoff", Context.MODE_PRIVATE)

    var masterEnabled: Boolean
        get() = sp.getBoolean(KEY_MASTER, true)
        set(value) = sp.edit().putBoolean(KEY_MASTER, value).apply()

    var dnsEnabled: Boolean
        get() = sp.getBoolean(KEY_DNS, false)
        set(value) = sp.edit().putBoolean(KEY_DNS, value).apply()

    /** 界面语言代码，null 表示跟随系统；"zh" / "en" 为手动选择。 */
    var language: String?
        get() = sp.getString(KEY_LANGUAGE, null)
        set(value) = sp.edit().putString(KEY_LANGUAGE, value).apply()

    val skippedCount: Int
        get() = sp.getInt(KEY_SKIPPED, 0)

    val blockedCount: Int
        get() = sp.getInt(KEY_BLOCKED, 0)

    @Synchronized
    fun incSkipped() {
        sp.edit().putInt(KEY_SKIPPED, skippedCount + 1).apply()
    }

    @Synchronized
    fun addBlocked(count: Int) {
        if (count <= 0) return
        sp.edit().putInt(KEY_BLOCKED, blockedCount + count).apply()
    }

    fun resetStats() {
        sp.edit().putInt(KEY_SKIPPED, 0).putInt(KEY_BLOCKED, 0).apply()
    }

    fun enabledPackages(): Set<String> {
        ensureDefaults()
        return sp.getStringSet(KEY_PACKAGES, emptySet())?.toSet() ?: emptySet()
    }

    fun isAppEnabled(packageName: String): Boolean =
        enabledPackages().contains(packageName)

    fun setAppEnabled(packageName: String, enabled: Boolean) {
        val current = enabledPackages().toMutableSet()
        if (enabled) current.add(packageName) else current.remove(packageName)
        sp.edit().putStringSet(KEY_PACKAGES, current).apply()
    }

    /** 一键把全部已安装的第三方应用加入保护名单。 */
    fun enableAll(packageNames: Collection<String>) {
        val current = enabledPackages().toMutableSet()
        current.addAll(packageNames)
        sp.edit().putStringSet(KEY_PACKAGES, current).apply()
    }

    /** 一键清空保护名单，只保留总开关状态。 */
    fun disableAll() {
        sp.edit().putStringSet(KEY_PACKAGES, emptySet()).apply()
    }

    fun ensureDefaults() {
        if (sp.getBoolean(KEY_DEFAULTS, false)) return
        val current = sp.getStringSet(KEY_PACKAGES, emptySet())?.toMutableSet()
            ?: mutableSetOf()
        current.addAll(DEFAULT_PACKAGES)
        sp.edit()
            .putStringSet(KEY_PACKAGES, current)
            .putBoolean(KEY_DEFAULTS, true)
            .apply()
    }

    companion object {
        private const val KEY_MASTER = "master_enabled"
        private const val KEY_DNS = "dns_enabled"
        private const val KEY_LANGUAGE = "language"
        private const val KEY_SKIPPED = "skipped_count"
        private const val KEY_BLOCKED = "blocked_count"
        private const val KEY_PACKAGES = "enabled_packages"
        private const val KEY_DEFAULTS = "defaults_initialized"

        /** 默认保护的应用：哔哩哔哩、菜鸟驿站；无 mock 应用。 */
        val DEFAULT_PACKAGES = setOf(
            "tv.danmaku.bili",
            "com.cainiao.wireless"
        )
    }
}
