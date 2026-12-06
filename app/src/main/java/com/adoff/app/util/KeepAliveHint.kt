package com.adoff.app.util

import android.content.Context
import android.os.Build
import com.adoff.app.R

/** 按手机品牌返回后台保活提示；子品牌归到主品牌，未识别的品牌给通用提示。 */
object KeepAliveHint {
    fun text(context: Context): String {
        val manufacturer = Build.MANUFACTURER.orEmpty().lowercase()
        val brand = Build.BRAND.orEmpty().lowercase()
        val key = when {
            manufacturer.contains("vivo") || brand.contains("vivo") ||
                manufacturer.contains("iqoo") || brand.contains("iqoo") ->
                R.string.keepalive_vivo

            manufacturer.contains("xiaomi") || brand.contains("xiaomi") ||
                manufacturer.contains("redmi") || brand.contains("redmi") ||
                manufacturer.contains("poco") || brand.contains("poco") ->
                R.string.keepalive_xiaomi

            manufacturer.contains("oppo") || brand.contains("oppo") ||
                manufacturer.contains("realme") || brand.contains("realme") ||
                manufacturer.contains("oneplus") || brand.contains("oneplus") ->
                R.string.keepalive_oppo

            manufacturer.contains("huawei") || brand.contains("huawei") ||
                manufacturer.contains("honor") || brand.contains("honor") ->
                R.string.keepalive_huawei

            manufacturer.contains("samsung") || brand.contains("samsung") ->
                R.string.keepalive_samsung

            else -> R.string.keepalive_generic
        }
        return context.getString(key)
    }
}
