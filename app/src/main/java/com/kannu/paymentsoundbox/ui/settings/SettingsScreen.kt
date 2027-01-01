package com.kannu.paymentsoundbox.ui.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.outlined.BatteryChargingFull
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Sms
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kannu.paymentsoundbox.R
import com.kannu.paymentsoundbox.domain.formatter.AmountFormatter
import com.kannu.paymentsoundbox.domain.model.CustomAppEntry
import com.kannu.paymentsoundbox.domain.model.CustomBankSenderEntry
import com.kannu.paymentsoundbox.domain.model.SmsAppOption
import com.kannu.paymentsoundbox.domain.model.SoundboxLanguage
import com.kannu.paymentsoundbox.domain.model.TtsVoiceStatus
import com.kannu.paymentsoundbox.domain.model.UpiAppOption
import com.kannu.paymentsoundbox.ui.SoundboxUiState
import com.kannu.paymentsoundbox.ui.components.ClearHistoryConfirmDialog
import com.kannu.paymentsoundbox.ui.components.SectionHeader
import com.kannu.paymentsoundbox.ui.components.WhiteCard
import com.kannu.paymentsoundbox.ui.theme.AmberContainer
import com.kannu.paymentsoundbox.ui.theme.AmberWarning
import com.kannu.paymentsoundbox.ui.theme.DangerBorder
import com.kannu.paymentsoundbox.ui.theme.DangerContainer
import com.kannu.paymentsoundbox.ui.theme.DangerRed
import com.kannu.paymentsoundbox.ui.theme.EmeraldContainer
import com.kannu.paymentsoundbox.ui.theme.EmeraldOnContainer
import com.kannu.paymentsoundbox.ui.theme.EmeraldPrimary
import com.kannu.paymentsoundbox.ui.theme.PureWhite
import com.kannu.paymentsoundbox.ui.theme.SurfaceBorder
import com.kannu.paymentsoundbox.ui.theme.SurfaceMuted
import com.kannu.paymentsoundbox.ui.theme.TextSecondary
import com.kannu.paymentsoundbox.ui.theme.TextTertiary
import java.util.Locale
import kotlin.math.roundToInt

private val PRIMARY_UPI_APPS = listOf(
    UpiAppOption.PHONEPE,
    UpiAppOption.PHONEPE_BUSINESS,
    UpiAppOption.GPAY,
    UpiAppOption.PAYTM,
    UpiAppOption.FAMAPP,
)

private val MORE_UPI_APPS = listOf(
    UpiAppOption.GPAY_BUSINESS,
    UpiAppOption.PAYTM_BUSINESS,
    UpiAppOption.BHARATPE_BUSINESS,
    UpiAppOption.BHARATPE,
    UpiAppOption.BHIM,
    UpiAppOption.AMAZON_PAY,
)

@Composable
fun SettingsScreen(
    state: SoundboxUiState,
    onLanguageChange: (SoundboxLanguage) -> Unit,
    onVoiceEnabledChange: (Boolean) -> Unit,
    onPlayChimeChange: (Boolean) -> Unit,
    onAnnouncePayerNameChange: (Boolean) -> Unit,
    onCustomMessageEnabledChange: (Boolean) -> Unit,
    onCustomMessageTextChange: (String) -> Unit,
    onSpeechSpeedChange: (Float) -> Unit,
    onVolumeChange: (Float) -> Unit,
    onTestAnnouncement: (Long) -> Unit,
    onDuplicateFilterChange: (Boolean) -> Unit,
    onDuplicateWindowChange: (Int) -> Unit,
    onDetectPhonePeConsumerChange: (Boolean) -> Unit,
    onDetectPhonePeBusinessChange: (Boolean) -> Unit,
    onRequireIncomingChange: (Boolean) -> Unit,
    onIgnoreWalletChange: (Boolean) -> Unit,
    onIgnoreOutgoingChange: (Boolean) -> Unit,
    onMinimumAmountChange: (Int) -> Unit,
    onCustomIgnoreKeywordsChange: (String) -> Unit,
    onOpenTtsSettings: () -> Unit,
    onInstallTtsData: () -> Unit,
    onOpenAppInfo: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    onOpenPrivacyDisclosure: () -> Unit,
    onClearHistory: () -> Unit,
    isBackupInProgress: Boolean = false,
    onExportBackup: () -> Unit = {},
    onImportBackup: () -> Unit = {},
    onUpiAppEnabledChange: (UpiAppOption, Boolean) -> Unit = { option, enabled ->
        when (option) {
            UpiAppOption.PHONEPE -> onDetectPhonePeConsumerChange(enabled)
            UpiAppOption.PHONEPE_BUSINESS -> onDetectPhonePeBusinessChange(enabled)
            else -> Unit
        }
    },
    onDetectBankSmsChange: (Boolean) -> Unit = {},
    onSmsAppEnabledChange: (SmsAppOption, Boolean) -> Unit = { _, _ -> },
    onBankSmsAllowAllHeadersChange: (Boolean) -> Unit = {},
    onAddCustomApp: (rawPackageOrPlayUrl: String, displayName: String, isSmsApp: Boolean) -> Boolean = { _, _, _ -> false },
    onCustomAppEnabledChange: (String, Boolean) -> Unit = { _, _ -> },
    onRemoveCustomApp: (String) -> Unit = {},
    onAddCustomBankSender: (rawSenderCode: String, displayName: String) -> Boolean = { _, _ -> false },
    onCustomBankSenderEnabledChange: (String, Boolean) -> Unit = { _, _ -> },
    onRemoveCustomBankSender: (String) -> Unit = {},
    onClearRecentDiscovery: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var showClearDialog by remember { mutableStateOf(false) }
    var vivoExpanded by remember { mutableStateOf(true) }
    var moreUpiExpanded by remember { mutableStateOf(false) }
    var showAddPaymentAppForm by remember { mutableStateOf(false) }
    var showAddSmsAppForm by remember { mutableStateOf(false) }
    var showAddBankForm by remember { mutableStateOf(false) }

    var customKeywordsDraft by remember(state.settings.customIgnoredKeywords) {
        mutableStateOf(state.settings.customIgnoredKeywords)
    }
    var customMessageDraft by remember(state.settings.customMessageText) {
        mutableStateOf(state.settings.customMessageText)
    }

    // Manual payment app input state
    var customAppNameDraft by remember { mutableStateOf("") }
    var customAppPkgDraft by remember { mutableStateOf("") }
    var customAppError by remember { mutableStateOf<String?>(null) }

    // Manual SMS app input state
    var customSmsAppNameDraft by remember { mutableStateOf("") }
    var customSmsAppPkgDraft by remember { mutableStateOf("") }
    var customSmsAppError by remember { mutableStateOf<String?>(null) }

    // Manual bank sender input state
    var customBankNameDraft by remember { mutableStateOf("") }
    var customBankCodeDraft by remember { mutableStateOf("") }
    var customBankError by remember { mutableStateOf<String?>(null) }

    val customPaymentApps = remember(state.settings.customApps) {
        state.settings.customApps.filterNot { it.isSmsApp }
    }
    val customSmsApps = remember(state.settings.customApps) {
        state.settings.customApps.filter { it.isSmsApp }
    }
    val existingCustomPackageSet = remember(state.settings.customApps) {
        state.settings.customApps.map { it.packageName }.toSet()
    }
    val unaddedRecentPackages = remember(state.recentNotificationPackages, existingCustomPackageSet) {
        state.recentNotificationPackages.filterNot { it in existingCustomPackageSet }
    }
    val existingBankCodeSet = remember(state.settings.customBankSenders) {
        state.settings.customBankSenders.map { it.senderCode.uppercase(Locale.ROOT) }.toSet()
    }
    val unaddedRecentSenders = remember(state.recentSmsSenders, existingBankCodeSet) {
        state.recentSmsSenders.filterNot { it.uppercase(Locale.ROOT) in existingBankCodeSet }
    }
    val enabledMoreUpiCount = MORE_UPI_APPS.count { state.settings.isUpiAppEnabled(it) }

    if (showClearDialog) {
        ClearHistoryConfirmDialog(
            onConfirm = {
                onClearHistory()
                showClearDialog = false
            },
            onDismiss = { showClearDialog = false },
        )
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 640.dp),
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Text(
                    text = stringResource(R.string.settings_title),
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                )
            }

            // 1. Voice & Language
            item {
                SectionHeader(
                    title = stringResource(R.string.section_voice),
                    icon = Icons.Outlined.RecordVoiceOver,
                )
            }

            item {
                WhiteCard {
                    Text(
                        text = stringResource(R.string.setting_language),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    LanguageSelectorRow(
                        selected = state.settings.language,
                        onSelect = onLanguageChange,
                    )

                    if (state.voiceStatus is TtsVoiceStatus.HindiVoiceMissing) {
                        Spacer(modifier = Modifier.height(12.dp))
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = AmberContainer,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Warning,
                                        contentDescription = null,
                                        tint = AmberWarning,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Text(
                                        text = "Hindi offline voice is not installed on this device.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = AmberWarning,
                                        fontWeight = FontWeight.Medium,
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(
                                        onClick = onInstallTtsData,
                                        modifier = Modifier.height(48.dp),
                                    ) {
                                        Text("Install Voice")
                                    }
                                    OutlinedButton(
                                        onClick = onOpenTtsSettings,
                                        modifier = Modifier.height(48.dp),
                                    ) {
                                        Text("TTS Settings")
                                    }
                                }
                            }
                        }
                    }

                    SettingsDivider()

                    ToggleSettingRow(
                        title = stringResource(R.string.setting_voice_enabled),
                        subtitle = stringResource(R.string.setting_voice_enabled_desc),
                        checked = state.settings.voiceEnabled,
                        onCheckedChange = onVoiceEnabledChange,
                        testTag = "voice_enabled_switch",
                    )

                    SettingsDivider()

                    ToggleSettingRow(
                        title = stringResource(R.string.setting_chime),
                        subtitle = stringResource(R.string.setting_chime_desc),
                        checked = state.settings.playChimeBeforeSpeech,
                        onCheckedChange = onPlayChimeChange,
                        testTag = "chime_switch",
                    )

                    SettingsDivider()

                    ToggleSettingRow(
                        title = "Announce Payer Name",
                        subtitle = "Speak sender's name if available in the notification (never stored).",
                        checked = state.settings.announcePayerName,
                        onCheckedChange = onAnnouncePayerNameChange,
                        testTag = "announce_payer_name_switch",
                    )

                    SettingsDivider()

                    ToggleSettingRow(
                        title = "Custom End Message",
                        subtitle = "Speak a custom message at the end of every announcement.",
                        checked = state.settings.customMessageEnabled,
                        onCheckedChange = onCustomMessageEnabledChange,
                        testTag = "custom_message_switch",
                    )

                    AnimatedVisibility(visible = state.settings.customMessageEnabled) {
                        Column(
                            modifier = Modifier.padding(top = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            OutlinedTextField(
                                value = customMessageDraft,
                                onValueChange = { updated ->
                                    customMessageDraft = updated
                                    onCustomMessageTextChange(updated)
                                },
                                placeholder = {
                                    Text("e.g. धन्यवाद / Thank you for visiting")
                                },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("custom_message_input"),
                            )
                            Text(
                                text = "Spoken right after the received amount.",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextTertiary,
                            )
                        }
                    }

                    SettingsDivider()

                    SliderSettingRow(
                        title = stringResource(R.string.setting_speed),
                        valueLabel = "${((state.settings.speechSpeed * 100).roundToInt() / 100f)}x",
                        value = state.settings.speechSpeed,
                        valueRange = 0.5f..1.6f,
                        onValueChange = onSpeechSpeedChange,
                        testTag = "speech_speed_slider",
                    )

                    SettingsDivider()

                    SliderSettingRow(
                        title = stringResource(R.string.setting_volume),
                        valueLabel = "${(state.settings.volume * 100).roundToInt()}%",
                        value = state.settings.volume,
                        valueRange = 0.1f..1.0f,
                        onValueChange = onVolumeChange,
                        testTag = "volume_slider",
                    )

                    SettingsDivider()

                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = stringResource(R.string.setting_test_announcement),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        val samplePayer = if (state.settings.announcePayerName) {
                            if (state.settings.language == SoundboxLanguage.HINDI) "राहुल" else "Rahul"
                        } else {
                            null
                        }
                        val sampleCustom = if (state.settings.customMessageEnabled) {
                            state.settings.customMessageText
                        } else {
                            null
                        }
                        val samplePreview = AmountFormatter.formatSpokenAnnouncement(
                            amountPaise = 5000L,
                            language = state.settings.language,
                            payerName = samplePayer,
                            customMessage = sampleCustom,
                        )
                        Text(
                            text = "Sample: \"$samplePreview\"",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Button(
                                onClick = { onTestAnnouncement(50L) },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("settings_test_50_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Test ₹50")
                            }
                            OutlinedButton(
                                onClick = { onTestAnnouncement(500L) },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("settings_test_500_button"),
                            ) {
                                Text("Test ₹500")
                            }
                        }
                    }
                }
            }

            // 2. Notification Filters (Multi-UPI + Manual Apps)
            item {
                SectionHeader(
                    title = stringResource(R.string.section_filters),
                    icon = Icons.Outlined.FilterList,
                )
            }

            item {
                WhiteCard {
                    Text(
                        text = "Payment Apps (Multi-UPI)",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "Turn ON the UPI apps you receive payments on.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                    )
                    Spacer(modifier = Modifier.height(10.dp))

                    PRIMARY_UPI_APPS.forEachIndexed { index, option ->
                        if (index > 0) SettingsDivider()
                        ToggleSettingRow(
                            title = option.displayName,
                            subtitle = option.packageName,
                            checked = state.settings.isUpiAppEnabled(option),
                            onCheckedChange = { enabled -> onUpiAppEnabledChange(option, enabled) },
                            testTag = "filter_upi_${option.name.lowercase(Locale.ROOT)}_switch",
                        )
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(SurfaceMuted)
                            .clickable { moreUpiExpanded = !moreUpiExpanded }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = if (enabledMoreUpiCount > 0) {
                                "More UPI Apps (${MORE_UPI_APPS.size}) • $enabledMoreUpiCount ON"
                            } else {
                                "More UPI Apps (${MORE_UPI_APPS.size})"
                            },
                            style = MaterialTheme.typography.labelLarge,
                            color = EmeraldPrimary,
                        )
                        Icon(
                            imageVector = if (moreUpiExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = null,
                            tint = EmeraldPrimary,
                        )
                    }

                    AnimatedVisibility(visible = moreUpiExpanded) {
                        Column(modifier = Modifier.padding(top = 10.dp)) {
                            MORE_UPI_APPS.forEachIndexed { index, option ->
                                if (index > 0) SettingsDivider()
                                ToggleSettingRow(
                                    title = option.displayName,
                                    subtitle = option.packageName,
                                    checked = state.settings.isUpiAppEnabled(option),
                                    onCheckedChange = { enabled -> onUpiAppEnabledChange(option, enabled) },
                                    testTag = "filter_upi_${option.name.lowercase(Locale.ROOT)}_switch",
                                )
                            }
                        }
                    }

                    if (customPaymentApps.isNotEmpty()) {
                        SettingsDivider()
                        Text(
                            text = "Custom Payment Apps",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        customPaymentApps.forEachIndexed { index, entry ->
                            if (index > 0) SettingsDivider()
                            CustomAppRow(
                                entry = entry,
                                onToggle = { enabled -> onCustomAppEnabledChange(entry.packageName, enabled) },
                                onRemove = { onRemoveCustomApp(entry.packageName) },
                            )
                        }
                    }

                    SettingsDivider()

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showAddPaymentAppForm = !showAddPaymentAppForm }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Add,
                                contentDescription = null,
                                tint = EmeraldPrimary,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = "Add Another Payment App",
                                style = MaterialTheme.typography.titleSmall,
                                color = EmeraldPrimary,
                            )
                        }
                        Icon(
                            imageVector = if (showAddPaymentAppForm) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = null,
                            tint = EmeraldPrimary,
                        )
                    }

                    AnimatedVisibility(visible = showAddPaymentAppForm) {
                        Column(
                            modifier = Modifier.padding(top = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (unaddedRecentPackages.isNotEmpty()) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "Recent Notification Apps (1-tap add)",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TextSecondary,
                                    )
                                    TextButton(
                                        onClick = onClearRecentDiscovery,
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                    ) {
                                        Text("Clear")
                                    }
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    unaddedRecentPackages.forEach { pkg ->
                                        FilterChip(
                                            selected = false,
                                            onClick = {
                                                onAddCustomApp(pkg, suggestDisplayName(pkg), false)
                                                customAppError = null
                                            },
                                            leadingIcon = {
                                                Icon(
                                                    imageVector = Icons.Rounded.Add,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(16.dp),
                                                )
                                            },
                                            label = {
                                                Text(
                                                    text = pkg,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            },
                                        )
                                    }
                                }
                            }

                            OutlinedTextField(
                                value = customAppNameDraft,
                                onValueChange = { customAppNameDraft = it },
                                label = { Text("App Name (optional)") },
                                placeholder = { Text("e.g. Navi, super.money, Slice") },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth(),
                            )
                            OutlinedTextField(
                                value = customAppPkgDraft,
                                onValueChange = {
                                    customAppPkgDraft = it
                                    customAppError = null
                                },
                                label = { Text("Package Name or Play Store Link") },
                                placeholder = { Text("e.g. com.naviapp or play.google.com/...") },
                                singleLine = true,
                                isError = customAppError != null,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("custom_app_package_input"),
                            )
                            if (customAppError != null) {
                                Text(
                                    text = customAppError.orEmpty(),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = DangerRed,
                                )
                            } else {
                                Text(
                                    text = "Only package names are recorded in RAM for quick add — raw notifications stay unread.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextTertiary,
                                )
                            }
                            Button(
                                onClick = {
                                    val added = onAddCustomApp(
                                        customAppPkgDraft,
                                        customAppNameDraft,
                                        false,
                                    )
                                    if (added) {
                                        customAppNameDraft = ""
                                        customAppPkgDraft = ""
                                        customAppError = null
                                    } else {
                                        customAppError = "Enter a valid package name (e.g. com.example.app) or Play Store link."
                                    }
                                },
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = EmeraldPrimary,
                                    contentColor = PureWhite,
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("add_custom_app_button"),
                            ) {
                                Text("Add Payment App")
                            }
                        }
                    }
                }
            }

            // 2B. Bank SMS Alerts (Notification Mode - Option A)
            item {
                SectionHeader(
                    title = "Bank SMS Alerts (No SMS Permission)",
                    icon = Icons.Outlined.Sms,
                )
            }

            item {
                WhiteCard {
                    ToggleSettingRow(
                        title = "Enable Bank SMS Alerts",
                        subtitle = "Reads credit alerts from SMS app notifications only. Tip: Keep OFF when using UPI app alerts.",
                        checked = state.settings.detectBankSms,
                        onCheckedChange = onDetectBankSmsChange,
                        testTag = "filter_bank_sms_switch",
                    )

                    AnimatedVisibility(visible = state.settings.detectBankSms) {
                        Column(modifier = Modifier.padding(top = 12.dp)) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = AmberContainer,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.Top,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Warning,
                                        contentDescription = null,
                                        tint = AmberWarning,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Text(
                                        text = "From Jan 1, 2027, banks must send instant SMS alerts only above ₹500 (SMS for ₹500 or less is optional). Keep UPI app alerts ON for small payments.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = AmberWarning,
                                    )
                                }
                            }

                            SettingsDivider()

                            Text(
                                text = "SMS Apps",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Spacer(modifier = Modifier.height(8.dp))

                            SmsAppOption.entries.forEachIndexed { index, option ->
                                if (index > 0) SettingsDivider()
                                ToggleSettingRow(
                                    title = option.displayName,
                                    subtitle = option.packageName,
                                    checked = state.settings.isSmsAppEnabled(option),
                                    onCheckedChange = { enabled -> onSmsAppEnabledChange(option, enabled) },
                                    testTag = "filter_sms_${option.name.lowercase(Locale.ROOT)}_switch",
                                )
                            }

                            if (customSmsApps.isNotEmpty()) {
                                SettingsDivider()
                                customSmsApps.forEachIndexed { index, entry ->
                                    if (index > 0) SettingsDivider()
                                    CustomAppRow(
                                        entry = entry,
                                        onToggle = { enabled -> onCustomAppEnabledChange(entry.packageName, enabled) },
                                        onRemove = { onRemoveCustomApp(entry.packageName) },
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(6.dp))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { showAddSmsAppForm = !showAddSmsAppForm }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = "+ Add Another SMS App",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = EmeraldPrimary,
                                )
                                Icon(
                                    imageVector = if (showAddSmsAppForm) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                    contentDescription = null,
                                    tint = EmeraldPrimary,
                                )
                            }

                            AnimatedVisibility(visible = showAddSmsAppForm) {
                                Column(
                                    modifier = Modifier.padding(top = 8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    OutlinedTextField(
                                        value = customSmsAppNameDraft,
                                        onValueChange = { customSmsAppNameDraft = it },
                                        label = { Text("SMS App Name (optional)") },
                                        placeholder = { Text("e.g. Textra, Pulse SMS") },
                                        singleLine = true,
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                    OutlinedTextField(
                                        value = customSmsAppPkgDraft,
                                        onValueChange = {
                                            customSmsAppPkgDraft = it
                                            customSmsAppError = null
                                        },
                                        label = { Text("Package Name or Play Store Link") },
                                        placeholder = { Text("e.g. com.textra") },
                                        singleLine = true,
                                        isError = customSmsAppError != null,
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                    if (customSmsAppError != null) {
                                        Text(
                                            text = customSmsAppError.orEmpty(),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = DangerRed,
                                        )
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            val added = onAddCustomApp(
                                                customSmsAppPkgDraft,
                                                customSmsAppNameDraft,
                                                true,
                                            )
                                            if (added) {
                                                customSmsAppNameDraft = ""
                                                customSmsAppPkgDraft = ""
                                                customSmsAppError = null
                                            } else {
                                                customSmsAppError = "Enter a valid SMS app package name."
                                            }
                                        },
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp),
                                    ) {
                                        Text("Add SMS App")
                                    }
                                }
                            }

                            SettingsDivider()

                            ToggleSettingRow(
                                title = "Allow All Bank Headers",
                                subtitle = "Auto-accept valid Indian alphanumeric headers (-T / -S). Personal mobile numbers & promo (-P) SMS stay ignored.",
                                checked = state.settings.bankSmsAllowAllHeaders,
                                onCheckedChange = onBankSmsAllowAllHeadersChange,
                                testTag = "bank_sms_all_headers_switch",
                            )

                            if (state.settings.customBankSenders.isNotEmpty()) {
                                SettingsDivider()
                                Text(
                                    text = "Custom Bank Rules",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = "Turn OFF a sender to mute it even in Allow All mode.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextTertiary,
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                state.settings.customBankSenders.forEachIndexed { index, entry ->
                                    if (index > 0) SettingsDivider()
                                    CustomBankSenderRow(
                                        entry = entry,
                                        onToggle = { enabled ->
                                            onCustomBankSenderEnabledChange(entry.senderCode, enabled)
                                        },
                                        onRemove = { onRemoveCustomBankSender(entry.senderCode) },
                                    )
                                }
                            }

                            SettingsDivider()

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { showAddBankForm = !showAddBankForm }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Add,
                                        contentDescription = null,
                                        tint = EmeraldPrimary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Text(
                                        text = "Add Bank Sender ID Manually",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = EmeraldPrimary,
                                    )
                                }
                                Icon(
                                    imageVector = if (showAddBankForm) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                    contentDescription = null,
                                    tint = EmeraldPrimary,
                                )
                            }

                            AnimatedVisibility(visible = showAddBankForm) {
                                Column(
                                    modifier = Modifier.padding(top = 10.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    if (unaddedRecentSenders.isNotEmpty()) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(
                                                text = "Recent SMS Senders (1-tap add)",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = TextSecondary,
                                            )
                                            TextButton(
                                                onClick = onClearRecentDiscovery,
                                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                            ) {
                                                Text("Clear")
                                            }
                                        }
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .horizontalScroll(rememberScrollState()),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            unaddedRecentSenders.forEach { senderCode ->
                                                FilterChip(
                                                    selected = false,
                                                    onClick = {
                                                        onAddCustomBankSender(senderCode, senderCode)
                                                        customBankError = null
                                                    },
                                                    leadingIcon = {
                                                        Icon(
                                                            imageVector = Icons.Rounded.Add,
                                                            contentDescription = null,
                                                            modifier = Modifier.size(16.dp),
                                                        )
                                                    },
                                                    label = { Text(senderCode) },
                                                )
                                            }
                                        }
                                    }

                                    OutlinedTextField(
                                        value = customBankNameDraft,
                                        onValueChange = { customBankNameDraft = it },
                                        label = { Text("Bank Name (optional)") },
                                        placeholder = { Text("e.g. HDFC Bank, SBI, PNB") },
                                        singleLine = true,
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                    OutlinedTextField(
                                        value = customBankCodeDraft,
                                        onValueChange = {
                                            customBankCodeDraft = it
                                            customBankError = null
                                        },
                                        label = { Text("Sender Code / Header") },
                                        placeholder = { Text("e.g. HDFCBK or VM-SBIUPI-S") },
                                        singleLine = true,
                                        isError = customBankError != null,
                                        keyboardOptions = KeyboardOptions(
                                            capitalization = KeyboardCapitalization.Characters,
                                        ),
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("custom_bank_sender_input"),
                                    )
                                    if (customBankError != null) {
                                        Text(
                                            text = customBankError.orEmpty(),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = DangerRed,
                                        )
                                    } else {
                                        Text(
                                            text = "Prefix (VM-) and suffix (-T / -S) are cleaned automatically. Phone numbers are blocked.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = TextTertiary,
                                        )
                                    }
                                    Button(
                                        onClick = {
                                            val added = onAddCustomBankSender(
                                                customBankCodeDraft,
                                                customBankNameDraft,
                                            )
                                            if (added) {
                                                customBankNameDraft = ""
                                                customBankCodeDraft = ""
                                                customBankError = null
                                            } else {
                                                customBankError = "Enter a valid bank header (e.g. HDFCBK). Mobile numbers are not allowed."
                                            }
                                        },
                                        shape = RoundedCornerShape(12.dp),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = EmeraldPrimary,
                                            contentColor = PureWhite,
                                        ),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp)
                                            .testTag("add_custom_bank_button"),
                                    ) {
                                        Text("Add Bank Sender")
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 2C. Content & Safety Filters
            item {
                WhiteCard {
                    ToggleSettingRow(
                        title = stringResource(R.string.setting_incoming_keywords),
                        subtitle = stringResource(R.string.setting_incoming_keywords_desc),
                        checked = state.settings.requireIncomingKeywords,
                        onCheckedChange = onRequireIncomingChange,
                        testTag = "filter_incoming_switch",
                    )
                    SettingsDivider()
                    ToggleSettingRow(
                        title = stringResource(R.string.setting_ignore_wallet),
                        subtitle = stringResource(R.string.setting_ignore_wallet_desc),
                        checked = state.settings.ignoreBalanceAndWallet,
                        onCheckedChange = onIgnoreWalletChange,
                        testTag = "filter_wallet_switch",
                    )
                    SettingsDivider()
                    ToggleSettingRow(
                        title = stringResource(R.string.setting_ignore_outgoing),
                        subtitle = stringResource(R.string.setting_ignore_outgoing_desc),
                        checked = state.settings.ignoreOutgoingPayments,
                        onCheckedChange = onIgnoreOutgoingChange,
                        testTag = "filter_outgoing_switch",
                    )
                    SettingsDivider()
                    ToggleSettingRow(
                        title = stringResource(R.string.setting_duplicate_filter),
                        subtitle = stringResource(R.string.setting_duplicate_filter_desc),
                        checked = state.settings.duplicateFilterEnabled,
                        onCheckedChange = onDuplicateFilterChange,
                        testTag = "duplicate_filter_switch",
                    )

                    AnimatedVisibility(visible = state.settings.duplicateFilterEnabled) {
                        Column(modifier = Modifier.padding(top = 10.dp)) {
                            Text(
                                text = stringResource(R.string.setting_duplicate_window),
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary,
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                listOf(10, 15, 30, 60).forEach { seconds ->
                                    val selected = state.settings.duplicateWindowSeconds == seconds
                                    FilterChip(
                                        selected = selected,
                                        onClick = { onDuplicateWindowChange(seconds) },
                                        label = { Text("${seconds}s") },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = EmeraldContainer,
                                            selectedLabelColor = EmeraldOnContainer,
                                        ),
                                    )
                                }
                            }
                        }
                    }

                    SettingsDivider()

                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = stringResource(R.string.setting_min_amount),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(1, 10, 50, 100).forEach { amount ->
                                val selected = state.settings.minimumAmountRupees == amount
                                FilterChip(
                                    selected = selected,
                                    onClick = { onMinimumAmountChange(amount) },
                                    label = { Text("₹$amount+") },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = EmeraldContainer,
                                        selectedLabelColor = EmeraldOnContainer,
                                    ),
                                )
                            }
                        }
                    }

                    SettingsDivider()

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = stringResource(R.string.setting_custom_ignore),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        OutlinedTextField(
                            value = customKeywordsDraft,
                            onValueChange = { updated ->
                                customKeywordsDraft = updated
                                onCustomIgnoreKeywordsChange(updated)
                            },
                            placeholder = {
                                Text(stringResource(R.string.setting_custom_ignore_hint))
                            },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("custom_ignore_keywords_input"),
                        )
                        Text(
                            text = "Comma-separated words skipped immediately in memory.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextTertiary,
                        )
                    }
                }
            }

            // 3. Vivo Battery & Autostart Setup Guide
            item {
                SectionHeader(
                    title = stringResource(R.string.section_device),
                    icon = Icons.Outlined.BatteryChargingFull,
                )
            }

            item {
                WhiteCard {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { vivoExpanded = !vivoExpanded }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.vivo_guide_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = stringResource(R.string.vivo_guide_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary,
                            )
                        }
                        Icon(
                            imageVector = if (vivoExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = null,
                            tint = TextSecondary,
                        )
                    }

                    AnimatedVisibility(visible = vivoExpanded) {
                        Column(
                            modifier = Modifier.padding(top = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            VivoStep(
                                number = "1",
                                text = "Open iManager → App Manager → Autostart Manager → enable Kannu Payment Soundbox.",
                            )
                            VivoStep(
                                number = "2",
                                text = "Go to Settings → Battery → Background power consumption management → Kannu Payment Soundbox → select High background power usage (or Don't restrict).",
                            )
                            VivoStep(
                                number = "3",
                                text = "Open App Info → Battery → select Unrestricted so Funtouch OS / OriginOS does not kill the listener when the screen is off.",
                            )
                            VivoStep(
                                number = "4",
                                text = "In Recents view, tap the dropdown above Kannu Payment Soundbox and choose Lock to prevent accidental swipe-kill.",
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                OutlinedButton(
                                    onClick = onOpenAppInfo,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp),
                                ) {
                                    Text(stringResource(R.string.action_open_app_info))
                                }
                                OutlinedButton(
                                    onClick = onOpenBatterySettings,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp),
                                ) {
                                    Text(stringResource(R.string.action_open_battery_settings))
                                }
                            }
                        }
                    }
                }
            }

            // 4. Privacy & Transparency
            item {
                SectionHeader(
                    title = stringResource(R.string.section_privacy),
                    icon = Icons.Outlined.Shield,
                )
            }

            item {
                WhiteCard {
                    PrivacyCheckRow(stringResource(R.string.privacy_badge_no_internet))
                    Spacer(modifier = Modifier.height(8.dp))
                    PrivacyCheckRow(stringResource(R.string.privacy_badge_no_cloud))
                    Spacer(modifier = Modifier.height(8.dp))
                    PrivacyCheckRow(stringResource(R.string.privacy_badge_no_raw))
                    Spacer(modifier = Modifier.height(8.dp))
                    PrivacyCheckRow(stringResource(R.string.privacy_badge_not_processor))
                    Spacer(modifier = Modifier.height(14.dp))
                    OutlinedButton(
                        onClick = onOpenPrivacyDisclosure,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("settings_disclosure_button"),
                    ) {
                        Text(stringResource(R.string.action_view_disclosure))
                    }
                }
            }

            // 5. Local Data (Backup/Restore + Clear)
            item {
                SectionHeader(
                    title = stringResource(R.string.section_data),
                    icon = Icons.Outlined.FolderOpen,
                )
            }

            item {
                WhiteCard {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "Offline JSON Backup & Restore",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = "Save or restore payment history as a local .json file. Duplicates are skipped automatically during restore.",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary,
                            )
                        }

                        if (isBackupInProgress) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    color = EmeraldPrimary,
                                    strokeWidth = 2.dp,
                                )
                                Text(
                                    text = "Processing backup file...",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = EmeraldPrimary,
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Button(
                                onClick = onExportBackup,
                                enabled = !isBackupInProgress && state.stats.totalStoredCount > 0,
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = EmeraldPrimary,
                                    contentColor = PureWhite,
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("settings_export_backup_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.FileDownload,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Export JSON",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }

                            OutlinedButton(
                                onClick = onImportBackup,
                                enabled = !isBackupInProgress,
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("settings_import_backup_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.FileUpload,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Restore JSON",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }

            item {
                WhiteCard(
                    borderColor = DangerBorder,
                    containerColor = DangerContainer.copy(alpha = 0.35f),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.action_clear_history),
                                style = MaterialTheme.typography.titleSmall,
                                color = DangerRed,
                            )
                            Text(
                                text = "${state.stats.totalStoredCount} record${if (state.stats.totalStoredCount == 1) "" else "s"} stored locally",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary,
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Button(
                            onClick = { showClearDialog = true },
                            enabled = !isBackupInProgress && state.stats.totalStoredCount > 0,
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = DangerRed,
                                contentColor = PureWhite,
                            ),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("settings_clear_history_button"),
                        ) {
                            Text(stringResource(R.string.action_clear))
                        }
                    }
                }
            }

            item {
                Spacer(modifier = Modifier.height(8.dp))
            }
        }
    }
}

@Composable
private fun CustomAppRow(
    entry: CustomAppEntry,
    onToggle: (Boolean) -> Unit,
    onRemove: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
            Text(
                text = entry.displayName,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = entry.packageName,
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Switch(
                checked = entry.enabled,
                onCheckedChange = onToggle,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = PureWhite,
                    checkedTrackColor = EmeraldPrimary,
                ),
            )
            IconButton(onClick = onRemove) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Remove ${entry.displayName}",
                    tint = DangerRed,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@Composable
private fun CustomBankSenderRow(
    entry: CustomBankSenderEntry,
    onToggle: (Boolean) -> Unit,
    onRemove: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
            Text(
                text = entry.displayName,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "Header: ${entry.senderCode}",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Switch(
                checked = entry.enabled,
                onCheckedChange = onToggle,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = PureWhite,
                    checkedTrackColor = EmeraldPrimary,
                ),
            )
            IconButton(onClick = onRemove) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Remove ${entry.displayName}",
                    tint = DangerRed,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

private fun suggestDisplayName(packageName: String): String {
    val tail = packageName.substringAfterLast('.').trim()
    val chosen = if (tail.equals("android", true) || tail.equals("app", true) || tail.length < 3) {
        packageName.split('.').getOrNull(1).orEmpty().ifBlank { tail }
    } else {
        tail
    }
    return chosen.replaceFirstChar { ch ->
        if (ch.isLowerCase()) ch.titlecase(Locale.ROOT) else ch.toString()
    }
}

@Composable
private fun LanguageSelectorRow(
    selected: SoundboxLanguage,
    onSelect: (SoundboxLanguage) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(SurfaceMuted)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        SoundboxLanguage.entries.forEach { language ->
            val isSelected = selected == language
            Surface(
                onClick = { onSelect(language) },
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("lang_${language.name.lowercase()}_button"),
                shape = RoundedCornerShape(11.dp),
                color = if (isSelected) PureWhite else SurfaceMuted,
                border = if (isSelected) BorderStroke(1.dp, SurfaceBorder) else null,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = language.displayLabel,
                        style = MaterialTheme.typography.labelLarge,
                        color = if (isSelected) EmeraldPrimary else TextSecondary,
                    )
                }
            }
        }
    }
}

@Composable
private fun ToggleSettingRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag),
            colors = SwitchDefaults.colors(
                checkedThumbColor = PureWhite,
                checkedTrackColor = EmeraldPrimary,
            ),
        )
    }
}

@Composable
private fun SliderSettingRow(
    title: String,
    valueLabel: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    testTag: String,
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = valueLabel,
                style = MaterialTheme.typography.labelLarge,
                color = EmeraldPrimary,
            )
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
            modifier = Modifier.testTag(testTag),
            colors = SliderDefaults.colors(
                thumbColor = EmeraldPrimary,
                activeTrackColor = EmeraldPrimary,
                inactiveTrackColor = SurfaceMuted,
            ),
        )
    }
}

@Composable
private fun VivoStep(
    number: String,
    text: String,
) {
    Row(
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Surface(
            modifier = Modifier.size(24.dp),
            shape = RoundedCornerShape(8.dp),
            color = EmeraldContainer,
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(
                    text = number,
                    style = MaterialTheme.typography.labelSmall,
                    color = EmeraldPrimary,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun PrivacyCheckRow(label: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(
            imageVector = Icons.Rounded.CheckCircle,
            contentDescription = null,
            tint = EmeraldPrimary,
            modifier = Modifier.size(18.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun SettingsDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(vertical = 12.dp),
        color = SurfaceBorder.copy(alpha = 0.8f),
    )
}
