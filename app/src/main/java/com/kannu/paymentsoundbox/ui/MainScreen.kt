package com.kannu.paymentsoundbox.ui

import android.content.ActivityNotFoundException
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kannu.paymentsoundbox.R
import com.kannu.paymentsoundbox.service.NotificationAccessHelper
import com.kannu.paymentsoundbox.ui.components.PrivacyDisclosureDialog
import com.kannu.paymentsoundbox.ui.dashboard.DashboardScreen
import com.kannu.paymentsoundbox.ui.history.HistoryScreen
import com.kannu.paymentsoundbox.ui.settings.SettingsScreen
import com.kannu.paymentsoundbox.ui.theme.EmeraldContainer
import com.kannu.paymentsoundbox.ui.theme.EmeraldOnContainer
import com.kannu.paymentsoundbox.ui.theme.EmeraldPrimary
import com.kannu.paymentsoundbox.ui.theme.PureWhite
import com.kannu.paymentsoundbox.ui.theme.TextSecondary
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class SoundboxTab(
    val route: String,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String,
) {
    DASHBOARD(
        route = "dashboard",
        labelRes = R.string.nav_dashboard,
        selectedIcon = Icons.Rounded.Home,
        unselectedIcon = Icons.Outlined.Home,
        testTag = "nav_dashboard",
    ),
    HISTORY(
        route = "history",
        labelRes = R.string.nav_history,
        selectedIcon = Icons.Rounded.History,
        unselectedIcon = Icons.Outlined.History,
        testTag = "nav_history",
    ),
    SETTINGS(
        route = "settings",
        labelRes = R.string.nav_settings,
        selectedIcon = Icons.Rounded.Settings,
        unselectedIcon = Icons.Outlined.Settings,
        testTag = "nav_settings",
    ),
}

@Composable
fun MainScreen(
    viewModel: SoundboxViewModel,
) {
    val context = LocalContext.current
    val appContext = context.applicationContext
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val isBackupInProgress by viewModel.isBackupInProgress.collectAsStateWithLifecycle()
    var currentTab by rememberSaveable { mutableStateOf(SoundboxTab.DASHBOARD) }
    var showDisclosureDialog by remember { mutableStateOf(false) }

    val pickChimeAudioLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        viewModel.importCustomChimeAudio(uri) { result ->
            result.onSuccess { displayName ->
                Toast.makeText(
                    appContext,
                    "Custom chime saved: $displayName",
                    Toast.LENGTH_SHORT,
                ).show()
            }.onFailure { error ->
                Toast.makeText(
                    appContext,
                    error.message ?: "Failed to save custom chime audio",
                    Toast.LENGTH_LONG,
                ).show()
            }
        }
    }

    val pickEndAudioLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        viewModel.importCustomEndAudio(uri) { result ->
            result.onSuccess { displayName ->
                Toast.makeText(
                    appContext,
                    "Custom end audio saved: $displayName",
                    Toast.LENGTH_SHORT,
                ).show()
            }.onFailure { error ->
                Toast.makeText(
                    appContext,
                    error.message ?: "Failed to save custom end audio",
                    Toast.LENGTH_LONG,
                ).show()
            }
        }
    }

    val exportBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        viewModel.exportBackupToUri(uri) { result ->
            result.onSuccess {
                Toast.makeText(
                    appContext,
                    "Full backup saved (payments + settings + audio)",
                    Toast.LENGTH_SHORT,
                ).show()
            }.onFailure { error ->
                Toast.makeText(
                    appContext,
                    error.message ?: "Failed to save backup",
                    Toast.LENGTH_LONG,
                ).show()
            }
        }
    }

    val importBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        viewModel.importBackupFromUri(uri) { result ->
            result.onSuccess { summary ->
                val restoredParts = buildList {
                    if (summary.importedCount > 0) {
                        add("${summary.importedCount} ${if (summary.importedCount == 1) "entry" else "entries"}")
                    }
                    if (summary.settingsRestored) {
                        add("settings")
                    }
                    val audioCount = (if (summary.chimeAudioRestored) 1 else 0) +
                        (if (summary.customEndAudioRestored) 1 else 0)
                    if (audioCount > 0) {
                        add("$audioCount audio ${if (audioCount == 1) "clip" else "clips"}")
                    }
                }

                val message = when {
                    restoredParts.isEmpty() && summary.skippedDuplicates > 0 && summary.skippedInvalid == 0 ->
                        "All ${summary.skippedDuplicates} entries already exist"
                    restoredParts.isEmpty() && summary.skippedInvalid > 0 ->
                        "No valid entries found (${summary.skippedInvalid} skipped)"
                    restoredParts.isEmpty() ->
                        "No restorable data found in backup"
                    else -> buildString {
                        append("Restored ")
                        append(restoredParts.joinToString(" + "))
                        if (summary.skippedDuplicates > 0) {
                            append(" • ${summary.skippedDuplicates} duplicates skipped")
                        }
                        if (summary.skippedInvalid > 0) {
                            append(" • ${summary.skippedInvalid} invalid skipped")
                        }
                    }
                }
                Toast.makeText(appContext, message, Toast.LENGTH_LONG).show()
            }.onFailure { error ->
                Toast.makeText(
                    appContext,
                    error.message ?: "Failed to restore backup",
                    Toast.LENGTH_LONG,
                ).show()
            }
        }
    }

    // Ensure hardware back button returns to Dashboard from secondary tabs.
    BackHandler(enabled = currentTab != SoundboxTab.DASHBOARD) {
        currentTab = SoundboxTab.DASHBOARD
    }

    if (showDisclosureDialog) {
        PrivacyDisclosureDialog(
            onDismiss = { showDisclosureDialog = false },
        )
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = WindowInsets.safeDrawing,
            bottomBar = {
                if (!useRail) {
                    NavigationBar(
                        containerColor = PureWhite,
                        tonalElevation = 0.dp,
                        windowInsets = WindowInsets.navigationBars,
                    ) {
                        SoundboxTab.entries.forEach { tab ->
                            val selected = currentTab == tab
                            NavigationBarItem(
                                selected = selected,
                                onClick = { currentTab = tab },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = stringResource(tab.labelRes),
                                    )
                                },
                                label = { Text(stringResource(tab.labelRes)) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = EmeraldPrimary,
                                    selectedTextColor = EmeraldOnContainer,
                                    indicatorColor = EmeraldContainer,
                                    unselectedIconColor = TextSecondary,
                                    unselectedTextColor = TextSecondary,
                                ),
                                modifier = Modifier.testTag(tab.testTag),
                            )
                        }
                    }
                }
            },
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                if (useRail) {
                    NavigationRail(
                        containerColor = PureWhite,
                        modifier = Modifier.windowInsetsPadding(WindowInsets.navigationBars),
                    ) {
                        SoundboxTab.entries.forEach { tab ->
                            val selected = currentTab == tab
                            NavigationRailItem(
                                selected = selected,
                                onClick = { currentTab = tab },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = stringResource(tab.labelRes),
                                    )
                                },
                                label = { Text(stringResource(tab.labelRes)) },
                                colors = NavigationRailItemDefaults.colors(
                                    selectedIconColor = EmeraldPrimary,
                                    selectedTextColor = EmeraldOnContainer,
                                    indicatorColor = EmeraldContainer,
                                    unselectedIconColor = TextSecondary,
                                    unselectedTextColor = TextSecondary,
                                ),
                                modifier = Modifier.testTag(tab.testTag),
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f)) {
                    when (currentTab) {
                        SoundboxTab.DASHBOARD -> DashboardScreen(
                            state = state,
                            onToggleService = viewModel::toggleServiceActive,
                            onTestAnnouncement = { viewModel.playTestAnnouncement(50L) },
                            onReplayLastPayment = {
                                val replayed = viewModel.replayLastPayment()
                                if (!replayed) {
                                    Toast.makeText(
                                        appContext,
                                        "No previous payment to replay",
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                }
                            },
                            onReplayPayment = viewModel::replayPayment,
                            onReannounceActiveNotification = {
                                val found = viewModel.reannounceActiveNotification()
                                if (!found) {
                                    Toast.makeText(
                                        appContext,
                                        "No active payment notification found",
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                }
                            },
                            onOpenNotificationAccess = {
                                NotificationAccessHelper.openNotificationAccessSettings(context)
                            },
                            onOpenTtsSettings = {
                                NotificationAccessHelper.openTtsSettings(context)
                            },
                            onOpenHistory = { currentTab = SoundboxTab.HISTORY },
                            onOpenSettings = { currentTab = SoundboxTab.SETTINGS },
                            onOpenPrivacyDisclosure = { showDisclosureDialog = true },
                        )

                        SoundboxTab.HISTORY -> HistoryScreen(
                            state = state,
                            onReplayPayment = viewModel::replayPayment,
                            onAddManualPayment = { amountPaise, payerName, announceNow ->
                                viewModel.addManualPayment(amountPaise, payerName, announceNow)
                                Toast.makeText(
                                    appContext,
                                    "Manual payment saved",
                                    Toast.LENGTH_SHORT,
                                ).show()
                            },
                            onDeletePayment = { paymentId ->
                                viewModel.deletePayment(paymentId)
                                Toast.makeText(
                                    appContext,
                                    "Entry deleted",
                                    Toast.LENGTH_SHORT,
                                ).show()
                            },
                            onClearHistory = viewModel::clearHistory,
                        )

                        SoundboxTab.SETTINGS -> SettingsScreen(
                            state = state,
                            onLanguageChange = viewModel::setLanguage,
                            onVoiceEnabledChange = viewModel::setVoiceEnabled,
                            onPlayChimeChange = viewModel::setPlayChime,
                            onAnnouncePayerNameChange = viewModel::setAnnouncePayerName,
                            onCustomMessageEnabledChange = viewModel::setCustomMessageEnabled,
                            onCustomMessageTextChange = viewModel::setCustomMessageText,
                            onSpeechSpeedChange = viewModel::setSpeechSpeed,
                            onVolumeChange = viewModel::setVolume,
                            onTestAnnouncement = viewModel::playTestAnnouncement,
                            onDuplicateFilterChange = viewModel::setDuplicateFilterEnabled,
                            onDuplicateWindowChange = viewModel::setDuplicateWindowSeconds,
                            onDetectPhonePeConsumerChange = viewModel::setDetectPhonePeConsumer,
                            onDetectPhonePeBusinessChange = viewModel::setDetectPhonePeBusiness,
                            onRequireIncomingChange = viewModel::setRequireIncomingKeywords,
                            onIgnoreWalletChange = viewModel::setIgnoreBalanceAndWallet,
                            onIgnoreOutgoingChange = viewModel::setIgnoreOutgoingPayments,
                            onMinimumAmountChange = viewModel::setMinimumAmountRupees,
                            onCustomIgnoreKeywordsChange = viewModel::setCustomIgnoredKeywords,
                            onOpenTtsSettings = {
                                NotificationAccessHelper.openTtsSettings(context)
                            },
                            onInstallTtsData = {
                                NotificationAccessHelper.openInstallTtsData(context)
                            },
                            onOpenAppInfo = {
                                NotificationAccessHelper.openAppInfoSettings(context)
                            },
                            onOpenBatterySettings = {
                                NotificationAccessHelper.openBatterySettings(context)
                            },
                            onOpenPrivacyDisclosure = { showDisclosureDialog = true },
                            onClearHistory = viewModel::clearHistory,
                            isBackupInProgress = isBackupInProgress,
                            onExportBackup = {
                                try {
                                    exportBackupLauncher.launch(defaultBackupFileName())
                                } catch (_: ActivityNotFoundException) {
                                    Toast.makeText(
                                        appContext,
                                        "No file manager app found to save backup",
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                }
                            },
                            onImportBackup = {
                                try {
                                    importBackupLauncher.launch(
                                        arrayOf(
                                            "application/json",
                                            "text/plain",
                                            "application/octet-stream",
                                        ),
                                    )
                                } catch (_: ActivityNotFoundException) {
                                    Toast.makeText(
                                        appContext,
                                        "No file manager app found to open backup",
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                }
                            },
                            onUpiAppEnabledChange = viewModel::setUpiAppEnabled,
                            onDetectBankSmsChange = viewModel::setDetectBankSms,
                            onSmsAppEnabledChange = viewModel::setSmsAppEnabled,
                            onBankSmsAllowAllHeadersChange = viewModel::setBankSmsAllowAllHeaders,
                            onAddCustomApp = { rawPackageOrPlayUrl, displayName, isSmsApp ->
                                val added = viewModel.addCustomApp(
                                    rawPackageOrPlayUrl = rawPackageOrPlayUrl,
                                    displayName = displayName,
                                    isSmsApp = isSmsApp,
                                )
                                if (added) {
                                    Toast.makeText(
                                        appContext,
                                        if (isSmsApp) "SMS app saved & enabled" else "Payment app saved & enabled",
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                }
                                added
                            },
                            onCustomAppEnabledChange = viewModel::setCustomAppEnabled,
                            onRemoveCustomApp = { packageName ->
                                viewModel.removeCustomApp(packageName)
                                Toast.makeText(
                                    appContext,
                                    "App removed",
                                    Toast.LENGTH_SHORT,
                                ).show()
                            },
                            onAddCustomBankSender = { rawSenderCode, displayName ->
                                val added = viewModel.addCustomBankSender(
                                    rawSenderCode = rawSenderCode,
                                    displayName = displayName,
                                )
                                if (added) {
                                    Toast.makeText(
                                        appContext,
                                        "Bank sender saved & enabled",
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                }
                                added
                            },
                            onCustomBankSenderEnabledChange = viewModel::setCustomBankSenderEnabled,
                            onRemoveCustomBankSender = { senderCode ->
                                viewModel.removeCustomBankSender(senderCode)
                                Toast.makeText(
                                    appContext,
                                    "Bank sender removed",
                                    Toast.LENGTH_SHORT,
                                ).show()
                            },
                            onClearRecentDiscovery = {
                                viewModel.clearRecentDiscoveryLists()
                                Toast.makeText(
                                    appContext,
                                    "Recent list cleared",
                                    Toast.LENGTH_SHORT,
                                ).show()
                            },
                            onChimeModeChange = viewModel::setChimeMode,
                            onPickCustomChimeAudio = {
                                try {
                                    pickChimeAudioLauncher.launch(arrayOf("audio/*", "application/ogg"))
                                } catch (_: ActivityNotFoundException) {
                                    Toast.makeText(
                                        appContext,
                                        "No file manager app found to pick audio",
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                }
                            },
                            onPreviewCustomChime = {
                                val started = viewModel.previewCustomChime()
                                if (!started) {
                                    Toast.makeText(
                                        appContext,
                                        "No chime audio uploaded or announcement is playing",
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                }
                            },
                            onRemoveCustomChimeAudio = {
                                viewModel.removeCustomChimeAudio()
                                Toast.makeText(
                                    appContext,
                                    "Custom chime removed (back to default beep)",
                                    Toast.LENGTH_SHORT,
                                ).show()
                            },
                            onCustomEndMessageModeChange = viewModel::setCustomEndMessageMode,
                            onPickCustomEndAudio = {
                                try {
                                    pickEndAudioLauncher.launch(arrayOf("audio/*", "application/ogg"))
                                } catch (_: ActivityNotFoundException) {
                                    Toast.makeText(
                                        appContext,
                                        "No file manager app found to pick audio",
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                }
                            },
                            onPreviewCustomEndAudio = {
                                val started = viewModel.previewCustomEndAudio()
                                if (!started) {
                                    Toast.makeText(
                                        appContext,
                                        "No end audio uploaded or announcement is playing",
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                }
                            },
                            onRemoveCustomEndAudio = {
                                viewModel.removeCustomEndAudio()
                                Toast.makeText(
                                    appContext,
                                    "Custom end audio removed",
                                    Toast.LENGTH_SHORT,
                                ).show()
                            },
                            onSaveFormatRule = { id, rawPkg, label, pattern, field, enabled ->
                                val saved = viewModel.saveNotificationFormatRule(
                                    id = id,
                                    rawPackageOrPlayUrl = rawPkg,
                                    label = label,
                                    pattern = pattern,
                                    matchField = field,
                                    enabled = enabled,
                                )
                                if (saved) {
                                    Toast.makeText(
                                        appContext,
                                        if (id != null) "Format rule updated" else "Format rule saved",
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                }
                                saved
                            },
                            onToggleFormatRule = viewModel::setNotificationFormatRuleEnabled,
                            onRemoveFormatRule = { ruleId ->
                                viewModel.removeNotificationFormatRule(ruleId)
                                Toast.makeText(
                                    appContext,
                                    "Format rule removed",
                                    Toast.LENGTH_SHORT,
                                ).show()
                            },
                            onStartSampleCapture = { rawPkg ->
                                val started = viewModel.startSampleCapture(rawPkg)
                                if (started) {
                                    Toast.makeText(
                                        appContext,
                                        "Listening for 60s (RAM only)",
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                }
                                started
                            },
                            onStopSampleCapture = viewModel::stopSampleCapture,
                            onClearCapturedSample = viewModel::clearCapturedSample,
                        )
                    }
                }
            }
        }
    }
}

private fun defaultBackupFileName(): String {
    val dateStamp = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
    return "kannu-soundbox-backup-$dateStamp.json"
}
