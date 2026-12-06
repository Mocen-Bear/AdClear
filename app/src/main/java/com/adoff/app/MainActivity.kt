package com.adoff.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.adoff.app.data.Prefs
import com.adoff.app.service.AdVpnService
import com.adoff.app.ui.AdOffScreen
import com.adoff.app.ui.AdOffTheme

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    private lateinit var vpnPermissionLauncher: ActivityResultLauncher<Intent>
    private lateinit var notificationPermissionLauncher: ActivityResultLauncher<String>

    /** 当前界面语言："zh" 或 "en"，手动切换后立即触发重组。 */
    private var language by mutableStateOf("zh")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        language = Prefs(this).language ?: "zh"

        vpnPermissionLauncher = registerForActivityResult(
            ActivityResultContracts.StartActivityForResult()
        ) { result ->
            if (result.resultCode == RESULT_OK) {
                startVpn()
            } else {
                viewModel.setDnsEnabled(false)
            }
        }

        notificationPermissionLauncher = registerForActivityResult(
            ActivityResultContracts.RequestPermission()
        ) { }

        requestNotificationPermission()

        setContent {
            AdOffTheme(language = language) {
                val state = viewModel.state.collectAsStateWithLifecycle().value
                AdOffScreen(
                    language = language,
                    state = state,
                    onRefresh = viewModel::refresh,
                    onToggleMaster = viewModel::setMasterEnabled,
                    onToggleApp = viewModel::setAppEnabled,
                    onEnableAllApps = viewModel::enableAllApps,
                    onDisableAllApps = viewModel::disableAllApps,
                    onToggleDns = ::toggleDns,
                    onOpenAccessibility = {
                        startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                    },
                    onOpenAppSettings = {
                        startActivity(
                            Intent(
                                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.parse("package:$packageName")
                            )
                        )
                    },
                    onToggleLanguage = ::toggleLanguage,
                    onImportRules = viewModel::importRules,
                    onResetRules = viewModel::resetRules,
                    onResetStats = viewModel::resetStats,
                    onShowSystem = viewModel::setShowSystem
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.refresh()
    }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private fun toggleDns(enable: Boolean) {
        if (!enable) {
            viewModel.setDnsEnabled(false)
            AdVpnService.stop(this)
            return
        }

        val prepare = VpnService.prepare(this)
        if (prepare != null) {
            vpnPermissionLauncher.launch(prepare)
        } else {
            startVpn()
        }
    }

    /**
     * 不依赖系统应用级语言设置（部分机型对未声明 localeConfig 的应用支持不好），
     * 直接把语言状态写进 Compose 状态，界面立即用对应语言重建。
     */
    private fun toggleLanguage() {
        val next = if (language == "zh") "en" else "zh"
        language = next
        Prefs(this).language = next
    }

    private fun startVpn() {
        viewModel.setDnsEnabled(true)
        ContextCompat.startForegroundService(
            this,
            Intent(this, AdVpnService::class.java)
                .setAction(AdVpnService.ACTION_START)
        )
    }
}
