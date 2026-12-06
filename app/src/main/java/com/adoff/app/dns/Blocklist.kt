package com.adoff.app.dns

import android.content.Context
import android.util.Log
import java.io.File

class Blocklist private constructor(private val domains: Set<String>) {

    fun isBlocked(host: String): Boolean {
        var current = host.trim().trimEnd('.').lowercase()
        if (current.isEmpty()) return false

        while (current.isNotEmpty()) {
            if (domains.contains(current)) return true
            val dot = current.indexOf('.')
            if (dot < 0) return false
            current = current.substring(dot + 1)
        }
        return false
    }

    companion object {
        private const val TAG = "AdOffBlocklist"

        fun load(context: Context): Blocklist {
            val set = HashSet<String>(1_024)
            runCatching {
                context.assets.open("blocklist.txt").bufferedReader().useLines { lines ->
                    lines.forEach { addLine(set, it) }
                }
            }.onFailure { Log.w(TAG, "读取内置域名列表失败", it) }

            val userFile = File(context.filesDir, "user_blocklist.txt")
            if (userFile.exists()) {
                runCatching {
                    userFile.bufferedReader().useLines { lines ->
                        lines.forEach { addLine(set, it) }
                    }
                }.onFailure { Log.w(TAG, "读取用户域名列表失败", it) }
            }
            return Blocklist(set)
        }

        private fun addLine(set: MutableSet<String>, raw: String) {
            val line = raw.substringBefore('#').trim()
            if (line.isEmpty()) return
            val token = line.split(Regex("\\s+")).lastOrNull()?.trim().orEmpty()
            val domain = token.trimEnd('.').lowercase()
            if (domain.isNotEmpty() && domain.contains('.') && !domain.contains('/')) {
                set.add(domain)
            }
        }
    }
}
