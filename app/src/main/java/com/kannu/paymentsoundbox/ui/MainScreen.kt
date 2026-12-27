package com.kannu.paymentsoundbox.ui

import android.widget.Toast
import androidx.activity.compose.BackHandler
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
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var currentTab by rememberSaveable { mutableStateOf(SoundboxTab.DASHBOARD) }
    var showDisclosureDialog by remember { mutableStateOf(false) }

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
                                        context,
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
                                        context,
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
                        )
                    }
                }
            }
        }
    }
}
