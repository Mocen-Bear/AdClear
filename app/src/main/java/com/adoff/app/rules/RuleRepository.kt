package com.adoff.app.rules

import android.content.Context
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class RuleRepository(private val context: Context) {

    @Volatile
    private var byPackage: Map<String, List<AdRule>> = emptyMap()

    @Volatile
    private var genericRules: List<AdRule> = emptyList()

    @Volatile
    var count: Int = 0
        private set

    @Volatile
    var version: Int = 0
        private set

    fun load() {
        val merged = LinkedHashMap<String, AdRule>()
        var maxVersion = 0

        readAsset()?.let { (v, rules) ->
            maxVersion = maxOf(maxVersion, v)
            rules.forEach { merged[it.id] = it }
        }
        readUserFile()?.let { (v, rules) ->
            maxVersion = maxOf(maxVersion, v)
            rules.forEach { merged[it.id] = it }
        }

        val grouped = merged.values.groupBy { it.packageName }
        byPackage = grouped.filterKeys { it != "*" }
        genericRules = grouped["*"].orEmpty()
        count = merged.size
        version = maxVersion
    }

    /**
     * 取该包可用规则：专属规则优先。
     * 有专属规则时不再附带 `*` 通用规则，避免通用规则的坐标兜底
     * 或宽泛选择器作用到已有专属规则的应用上。
     */
    fun forPackage(packageName: String): List<AdRule> {
        val dedicated = byPackage[packageName].orEmpty()
        return if (dedicated.isNotEmpty()) dedicated else genericRules
    }

    /** 只返回该包专属规则，不含 `*` 通用规则；用于开屏窗口计算。 */
    fun packageRules(packageName: String): List<AdRule> =
        byPackage[packageName].orEmpty()

    /** 只返回 `*` 通用规则。 */
    fun genericRules(): List<AdRule> = genericRules

    fun import(json: String): Int {
        require(json.length <= 500_000) { "规则文件太大" }
        val parsed = parse(json) ?: error("规则格式不正确")
        require(parsed.second.isNotEmpty()) { "没有解析到有效规则" }
        File(context.filesDir, USER_FILE).writeText(json)
        load()
        return parsed.second.size
    }

    fun reset() {
        File(context.filesDir, USER_FILE).delete()
        load()
    }

    private fun readAsset(): Pair<Int, List<AdRule>>? {
        return try {
            val text = context.assets.open("rules.json").bufferedReader().use { it.readText() }
            parse(text)
        } catch (e: Exception) {
            Log.w(TAG, "读取内置规则失败", e)
            null
        }
    }

    private fun readUserFile(): Pair<Int, List<AdRule>>? {
        return try {
            val file = File(context.filesDir, USER_FILE)
            if (!file.exists()) return null
            parse(file.readText())
        } catch (e: Exception) {
            Log.w(TAG, "读取用户规则失败", e)
            null
        }
    }

    private fun parse(json: String): Pair<Int, List<AdRule>>? {
        return runCatching {
            val root = JSONObject(json)
            val version = root.optInt("version", 0)
            val array = root.optJSONArray("rules") ?: JSONArray()
            val rules = ArrayList<AdRule>()

            for (i in 0 until array.length().coerceAtMost(500)) {
                val obj = array.optJSONObject(i) ?: continue
                val packageName = obj.optString("package").trim()
                if (packageName.isEmpty()) continue

                val id = obj.optString("id").trim()
                    .ifEmpty { "rule_${packageName}_$i" }
                val activity = obj.optString("activity")
                    .takeIf { it.isNotBlank() }
                    ?.let { safeRegex(it) }
                val windowMs = obj.optLong("windowMs", 8_000L)
                    .coerceIn(1_000L, 30_000L)
                val trigger = when (obj.optString("trigger").lowercase()) {
                    "anytime" -> RuleTrigger.ANYTIME
                    else -> RuleTrigger.SPLASH
                }

                val selectorsJson = obj.optJSONArray("selectors") ?: continue
                val selectors = ArrayList<Selector>()
                for (j in 0 until selectorsJson.length().coerceAtMost(20)) {
                    val s = selectorsJson.optJSONObject(j) ?: continue
                    val text = s.optString("text").takeIf { it.isNotBlank() }
                        ?.let { safeRegex(it) }
                    val viewId = s.optString("viewId").takeIf { it.isNotBlank() }
                        ?.let { safeRegex(it) }
                    val desc = s.optString("desc").takeIf { it.isNotBlank() }
                        ?.let { safeRegex(it) }
                    if (text == null && viewId == null && desc == null) continue

                    val region = when (s.optString("region").lowercase()) {
                        "top" -> Region.TOP
                        "topright" -> Region.TOP_RIGHT
                        "bottom" -> Region.BOTTOM
                        else -> Region.ANY
                    }
                    selectors += Selector(text, viewId, desc, region)
                }
                if (selectors.isEmpty()) continue

                val coordArr = obj.optJSONArray("coord")
                val coordX = coordArr?.optDouble(0)?.takeIf { !it.isNaN() }?.toFloat()
                    ?.takeIf { it in 0f..1f }
                val coordY = coordArr?.optDouble(1)?.takeIf { !it.isNaN() }?.toFloat()
                    ?.takeIf { it in 0f..1f }

                rules += AdRule(
                    id = id,
                    packageName = packageName,
                    activityRegex = activity,
                    windowMs = windowMs,
                    trigger = trigger,
                    selectors = selectors,
                    coordX = coordX,
                    coordY = coordY
                )
            }
            version to rules
        }.onFailure {
            Log.w(TAG, "解析规则失败", it)
        }.getOrNull()
    }

    private fun safeRegex(pattern: String): Regex? =
        runCatching { Regex(pattern, RegexOption.IGNORE_CASE) }.getOrNull()

    companion object {
        private const val TAG = "AdOffRules"
        private const val USER_FILE = "user_rules.json"
    }
}
