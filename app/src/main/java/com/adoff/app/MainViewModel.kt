package com.adoff.app

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.adoff.app.data.AppEntry
import com.adoff.app.data.InstalledApps
import com.adoff.app.data.Prefs
import com.adoff.app.rules.RuleRepository
import com.adoff.app.service.AdVpnService
import com.adoff.app.util.AccessibilityUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class UiState(
    val loading: Boolean = true,
    val masterEnabled: Boolean = true,
    val accessibilityEnabled: Boolean = false,
    val dnsEnabled: Boolean = false,
    val skipped: Int = 0,
    val blocked: Int = 0,
    val enabled: Set<String> = emptySet(),
    val apps: List<AppEntry> = emptyList(),
    val showSystem: Boolean = false,
    val ruleCount: Int = 0,
    val rulesVersion: Int = 0
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val prefs = Prefs(application)
    private val repository = RuleRepository(application)
    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    init {
        prefs.ensureDefaults()
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            val current = _state.value
            val apps = withContext(Dispatchers.IO) {
                InstalledApps.load(getApplication(), current.showSystem)
            }
            withContext(Dispatchers.IO) { repository.load() }

            _state.update {
                it.copy(
                    loading = false,
                    apps = apps,
                    enabled = prefs.enabledPackages(),
                    masterEnabled = prefs.masterEnabled,
                    dnsEnabled = AdVpnService.isRunning,
                    accessibilityEnabled = AccessibilityUtil.isEnabled(getApplication()),
                    skipped = prefs.skippedCount,
                    blocked = prefs.blockedCount,
                    ruleCount = repository.count,
                    rulesVersion = repository.version
                )
            }
        }
    }

    fun setShowSystem(show: Boolean) {
        if (_state.value.showSystem == show) return
        _state.update { it.copy(showSystem = show, loading = true) }
        refresh()
    }

    fun setMasterEnabled(enabled: Boolean) {
        prefs.masterEnabled = enabled
        if (!enabled) {
            prefs.dnsEnabled = false
            AdVpnService.stop(getApplication())
        }
        _state.update {
            it.copy(
                masterEnabled = enabled,
                dnsEnabled = if (enabled) it.dnsEnabled else false
            )
        }
    }

    fun setAppEnabled(packageName: String, enabled: Boolean) {
        prefs.setAppEnabled(packageName, enabled)
        _state.update { it.copy(enabled = prefs.enabledPackages()) }
    }

    /** 一键把当前列表里的全部第三方应用加入保护名单。 */
    fun enableAllApps() {
        val packages = _state.value.apps
            .filter { !isSelf(it.packageName) }
            .map { it.packageName }
        prefs.enableAll(packages)
        _state.update { it.copy(enabled = prefs.enabledPackages()) }
    }

    /** 一键清空保护名单。 */
    fun disableAllApps() {
        prefs.disableAll()
        _state.update { it.copy(enabled = emptySet()) }
    }

    private fun isSelf(packageName: String): Boolean =
        packageName == getApplication<Application>().packageName

    fun setDnsEnabled(enabled: Boolean) {
        prefs.dnsEnabled = enabled
        _state.update { it.copy(dnsEnabled = enabled) }
    }

    fun importRules(json: String): Result<Int> = runCatching {
        val count = repository.import(json)
        refresh()
        count
    }

    fun resetRules() {
        repository.reset()
        refresh()
    }

    fun resetStats() {
        prefs.resetStats()
        refresh()
    }
}
