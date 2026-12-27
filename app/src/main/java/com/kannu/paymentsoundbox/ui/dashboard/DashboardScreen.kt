package com.kannu.paymentsoundbox.ui.dashboard

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kannu.paymentsoundbox.R
import com.kannu.paymentsoundbox.domain.formatter.AmountFormatter
import com.kannu.paymentsoundbox.domain.model.ListenerConnectionState
import com.kannu.paymentsoundbox.domain.model.PaymentRecord
import com.kannu.paymentsoundbox.domain.model.TtsVoiceStatus
import com.kannu.paymentsoundbox.ui.SoundboxUiState
import com.kannu.paymentsoundbox.ui.components.PrivacyShieldStrip
import com.kannu.paymentsoundbox.ui.components.StatusPill
import com.kannu.paymentsoundbox.ui.components.WhiteCard
import com.kannu.paymentsoundbox.ui.theme.AmberBorder
import com.kannu.paymentsoundbox.ui.theme.AmberContainer
import com.kannu.paymentsoundbox.ui.theme.AmberWarning
import com.kannu.paymentsoundbox.ui.theme.DangerBorder
import com.kannu.paymentsoundbox.ui.theme.DangerContainer
import com.kannu.paymentsoundbox.ui.theme.DangerRed
import com.kannu.paymentsoundbox.ui.theme.EmeraldContainer
import com.kannu.paymentsoundbox.ui.theme.EmeraldOnContainer
import com.kannu.paymentsoundbox.ui.theme.EmeraldPrimary
import com.kannu.paymentsoundbox.ui.theme.EmeraldPrimaryBright
import com.kannu.paymentsoundbox.ui.theme.EmeraldPrimaryDeep
import com.kannu.paymentsoundbox.ui.theme.PureWhite
import com.kannu.paymentsoundbox.ui.theme.SurfaceBorder
import com.kannu.paymentsoundbox.ui.theme.SurfaceMuted
import com.kannu.paymentsoundbox.ui.theme.TextSecondary
import com.kannu.paymentsoundbox.ui.theme.TextTertiary

@Composable
fun DashboardScreen(
    state: SoundboxUiState,
    onToggleService: () -> Unit,
    onTestAnnouncement: () -> Unit,
    onReplayLastPayment: () -> Unit,
    onReplayPayment: (PaymentRecord) -> Unit,
    onReannounceActiveNotification: () -> Unit,
    onOpenNotificationAccess: () -> Unit,
    onOpenTtsSettings: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenPrivacyDisclosure: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isLive = state.settings.isServiceActive && state.isNotificationAccessGranted

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 640.dp),
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                DashboardHeader(
                    state = state,
                    isLive = isLive,
                )
            }

            item {
                HeroSoundboxCard(
                    state = state,
                    isLive = isLive,
                    onToggleService = onToggleService,
                    onTestAnnouncement = onTestAnnouncement,
                    onReplayLastPayment = onReplayLastPayment,
                    onReannounceActiveNotification = onReannounceActiveNotification,
                )
            }

            if (!state.isNotificationAccessGranted) {
                item {
                    NotificationAccessOnboardingCard(
                        onGrantAccess = onOpenNotificationAccess,
                        onOpenDisclosure = onOpenPrivacyDisclosure,
                    )
                }
            }

            if (state.isMediaVolumeMuted) {
                item {
                    WarningBannerCard(
                        icon = Icons.AutoMirrored.Rounded.VolumeOff,
                        title = stringResource(R.string.muted_volume_title),
                        body = stringResource(R.string.muted_volume_body),
                        actionLabel = null,
                        onAction = null,
                    )
                }
            }

            if (state.voiceStatus is TtsVoiceStatus.HindiVoiceMissing) {
                item {
                    WarningBannerCard(
                        icon = Icons.Rounded.Warning,
                        title = stringResource(R.string.hindi_missing_title),
                        body = stringResource(R.string.hindi_missing_body),
                        actionLabel = stringResource(R.string.action_tts_settings),
                        onAction = onOpenTtsSettings,
                    )
                }
            }

            item {
                QuickStatusStrip(
                    state = state,
                    onOpenNotificationAccess = onOpenNotificationAccess,
                    onOpenVoiceSettings = onOpenSettings,
                )
            }

            item {
                RecentAnnouncementsSection(
                    recentPayments = state.payments.take(4),
                    onReplayPayment = onReplayPayment,
                    onViewAll = onOpenHistory,
                )
            }

            item {
                PrivacyShieldStrip(onLearnMore = onOpenPrivacyDisclosure)
            }

            item {
                Text(
                    text = stringResource(R.string.footer_disclaimer),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextTertiary,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun DashboardHeader(
    state: SoundboxUiState,
    isLive: Boolean,
) {
    val (pillLabel, dotColor, bgColor, textColor) = when {
        !state.isNotificationAccessGranted -> StatusTuple(
            label = stringResource(R.string.status_access_needed),
            dot = AmberWarning,
            bg = AmberContainer,
            fg = AmberWarning,
        )
        !state.settings.isServiceActive -> StatusTuple(
            label = stringResource(R.string.status_paused),
            dot = DangerRed,
            bg = DangerContainer,
            fg = DangerRed,
        )
        state.listenerState == ListenerConnectionState.CONNECTED -> StatusTuple(
            label = stringResource(R.string.status_listening),
            dot = EmeraldPrimary,
            bg = EmeraldContainer,
            fg = EmeraldOnContainer,
        )
        else -> StatusTuple(
            label = stringResource(R.string.status_reconnecting),
            dot = AmberWarning,
            bg = AmberContainer,
            fg = AmberWarning,
        )
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(
            modifier = Modifier.size(44.dp),
            shape = RoundedCornerShape(14.dp),
            color = EmeraldPrimaryDeep,
        ) {
            Image(
                painter = painterResource(id = R.drawable.kannu_soundbox_icon_1798385035690),
                contentDescription = stringResource(R.string.cd_app_icon),
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.brand_short),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = if (isLive) {
                    "PhonePe • ${state.settings.language.shortLabel}"
                } else {
                    stringResource(R.string.brand_subtitle)
                },
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        StatusPill(
            label = pillLabel,
            dotColor = dotColor,
            containerColor = bgColor,
            contentColor = textColor,
            modifier = Modifier.testTag("service_status_pill"),
        )
    }
}

private data class StatusTuple(
    val label: String,
    val dot: Color,
    val bg: Color,
    val fg: Color,
)

@Composable
private fun HeroSoundboxCard(
    state: SoundboxUiState,
    isLive: Boolean,
    onToggleService: () -> Unit,
    onTestAnnouncement: () -> Unit,
    onReplayLastPayment: () -> Unit,
    onReannounceActiveNotification: () -> Unit,
) {
    val activeAlpha by animateFloatAsState(
        targetValue = if (isLive) 1f else 0.92f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "hero_alpha",
    )

    val heroBrush = if (state.settings.isServiceActive) {
        Brush.linearGradient(
            colors = listOf(EmeraldPrimaryDeep, EmeraldPrimary, EmeraldPrimaryBright),
            start = Offset(0f, 0f),
            end = Offset(900f, 700f),
        )
    } else {
        Brush.linearGradient(
            colors = listOf(Color(0xFF283732), Color(0xFF394D46)),
            start = Offset(0f, 0f),
            end = Offset(900f, 700f),
        )
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(26.dp))
            .background(heroBrush),
    ) {
        Canvas(modifier = Modifier.matchParentSize()) {
            val center = Offset(size.width * 0.92f, size.height * 0.22f)
            drawCircle(
                color = Color.White.copy(alpha = 0.06f * activeAlpha),
                radius = size.minDimension * 0.42f,
                center = center,
            )
            drawCircle(
                color = Color.White.copy(alpha = 0.05f * activeAlpha),
                radius = size.minDimension * 0.68f,
                center = center,
            )
            drawCircle(
                color = Color.White.copy(alpha = 0.04f * activeAlpha),
                radius = size.minDimension * 0.95f,
                center = center,
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(22.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.GraphicEq,
                        contentDescription = null,
                        tint = PureWhite.copy(alpha = 0.85f),
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = stringResource(R.string.today_received_label),
                        style = MaterialTheme.typography.labelLarge,
                        color = PureWhite.copy(alpha = 0.88f),
                    )
                }

                Surface(
                    shape = RoundedCornerShape(50.dp),
                    color = PureWhite.copy(alpha = 0.14f),
                ) {
                    Text(
                        text = if (state.settings.voiceEnabled) {
                            state.settings.language.shortLabel
                        } else {
                            "Muted"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = PureWhite,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Text(
                text = AmountFormatter.formatRupees(state.stats.todayTotalPaise),
                style = MaterialTheme.typography.displayMedium,
                color = PureWhite,
                modifier = Modifier.testTag("today_total_amount"),
            )

            Spacer(modifier = Modifier.height(16.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(PureWhite.copy(alpha = 0.12f))
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.payments_today_label),
                        style = MaterialTheme.typography.labelSmall,
                        color = PureWhite.copy(alpha = 0.78f),
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = state.stats.todayCount.toString(),
                        style = MaterialTheme.typography.headlineSmall,
                        color = PureWhite,
                        modifier = Modifier.testTag("today_payment_count"),
                    )
                }

                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .height(34.dp)
                        .background(PureWhite.copy(alpha = 0.22f)),
                )

                Spacer(modifier = Modifier.width(14.dp))

                Column(modifier = Modifier.weight(1.3f)) {
                    Text(
                        text = stringResource(R.string.last_payment_label),
                        style = MaterialTheme.typography.labelSmall,
                        color = PureWhite.copy(alpha = 0.78f),
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    val latest = state.stats.lastPayment
                    Text(
                        text = if (latest != null) {
                            "${AmountFormatter.formatRupees(latest.amountPaise)} • ${AmountFormatter.formatRelativeShort(latest.timestamp)}"
                        } else {
                            stringResource(R.string.no_payment_yet)
                        },
                        style = MaterialTheme.typography.titleMedium,
                        color = PureWhite,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("last_payment_amount"),
                    )
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(
                    onClick = onToggleService,
                    modifier = Modifier
                        .weight(1.35f)
                        .height(50.dp)
                        .testTag("toggle_service_button"),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = PureWhite,
                        contentColor = if (state.settings.isServiceActive) EmeraldPrimaryDeep else TextSecondary,
                    ),
                ) {
                    Icon(
                        imageVector = if (state.settings.isServiceActive) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = stringResource(R.string.cd_toggle_service),
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(
                            if (state.settings.isServiceActive) {
                                R.string.action_stop_announcing
                            } else {
                                R.string.action_start_announcing
                            },
                        ),
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                    )
                }

                OutlinedButton(
                    onClick = onTestAnnouncement,
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                        .testTag("quick_test_sound_button"),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, PureWhite.copy(alpha = 0.45f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = PureWhite),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                        contentDescription = stringResource(R.string.cd_test_sound),
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.action_test_sound),
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = onReplayLastPayment,
                    enabled = state.stats.lastPayment != null,
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                        .testTag("replay_last_payment_button"),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(
                        1.dp,
                        PureWhite.copy(alpha = if (state.stats.lastPayment != null) 0.40f else 0.18f),
                    ),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = PureWhite,
                        disabledContentColor = PureWhite.copy(alpha = 0.45f),
                    ),
                    contentPadding = PaddingValues(horizontal = 10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Replay,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Replay Last",
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                OutlinedButton(
                    onClick = onReannounceActiveNotification,
                    enabled = state.isNotificationAccessGranted,
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                        .testTag("reannounce_active_notification_button"),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(
                        1.dp,
                        PureWhite.copy(alpha = if (state.isNotificationAccessGranted) 0.40f else 0.18f),
                    ),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = PureWhite,
                        disabledContentColor = PureWhite.copy(alpha = 0.45f),
                    ),
                    contentPadding = PaddingValues(horizontal = 10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.NotificationsActive,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Active Notif",
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun NotificationAccessOnboardingCard(
    onGrantAccess: () -> Unit,
    onOpenDisclosure: () -> Unit,
) {
    WhiteCard(
        borderColor = AmberBorder,
        containerColor = AmberContainer.copy(alpha = 0.6f),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(AmberContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.NotificationsOff,
                    contentDescription = null,
                    tint = AmberWarning,
                    modifier = Modifier.size(22.dp),
                )
            }
            Text(
                text = stringResource(R.string.access_onboarding_title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = stringResource(R.string.access_onboarding_body),
            style = MaterialTheme.typography.bodyMedium,
            color = TextSecondary,
        )
        Spacer(modifier = Modifier.height(14.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Button(
                onClick = onGrantAccess,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("grant_notification_access_button"),
            ) {
                Text(
                    text = stringResource(R.string.action_grant_access),
                    maxLines = 1,
                )
            }
            TextButton(
                onClick = onOpenDisclosure,
                modifier = Modifier.height(48.dp),
            ) {
                Text("Details")
            }
        }
    }
}

@Composable
private fun WarningBannerCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    body: String,
    actionLabel: String?,
    onAction: (() -> Unit)?,
) {
    WhiteCard(
        borderColor = DangerBorder,
        containerColor = DangerContainer.copy(alpha = 0.55f),
    ) {
        Row(
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = DangerRed,
                modifier = Modifier
                    .padding(top = 2.dp)
                    .size(20.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = body,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                )
                AnimatedVisibility(visible = actionLabel != null && onAction != null) {
                    TextButton(
                        onClick = { onAction?.invoke() },
                        contentPadding = PaddingValues(horizontal = 0.dp, vertical = 4.dp),
                        modifier = Modifier.padding(top = 4.dp),
                    ) {
                        Text(
                            text = actionLabel.orEmpty(),
                            color = DangerRed,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickStatusStrip(
    state: SoundboxUiState,
    onOpenNotificationAccess: () -> Unit,
    onOpenVoiceSettings: () -> Unit,
) {
    val voiceValue = when (val status = state.voiceStatus) {
        is TtsVoiceStatus.Initializing -> "Loading..."
        is TtsVoiceStatus.Ready -> {
            val offlineTag = if (status.isOfflineVoice) "Offline" else "Standard"
            "${status.language.shortLabel} • $offlineTag"
        }
        is TtsVoiceStatus.HindiVoiceMissing -> "English fallback"
        is TtsVoiceStatus.Unavailable -> "Unavailable"
    }

    val voiceOk = state.voiceStatus is TtsVoiceStatus.Ready

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        StatusMiniCard(
            icon = if (state.isNotificationAccessGranted) {
                Icons.Rounded.NotificationsActive
            } else {
                Icons.Outlined.NotificationsActive
            },
            title = stringResource(R.string.card_notification_access),
            value = stringResource(
                if (state.isNotificationAccessGranted) {
                    R.string.access_granted
                } else {
                    R.string.access_required
                },
            ),
            isHealthy = state.isNotificationAccessGranted,
            onClick = onOpenNotificationAccess,
            modifier = Modifier
                .weight(1f)
                .testTag("notification_access_status_card"),
        )

        StatusMiniCard(
            icon = Icons.Outlined.RecordVoiceOver,
            title = stringResource(R.string.card_voice_engine),
            value = voiceValue,
            isHealthy = voiceOk,
            onClick = onOpenVoiceSettings,
            modifier = Modifier
                .weight(1f)
                .testTag("voice_status_card"),
        )
    }
}

@Composable
private fun StatusMiniCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    value: String,
    isHealthy: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = MaterialTheme.shapes.large,
        color = PureWhite,
        border = BorderStroke(1.dp, SurfaceBorder),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (isHealthy) EmeraldContainer else AmberContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = if (isHealthy) EmeraldPrimary else AmberWarning,
                        modifier = Modifier.size(18.dp),
                    )
                }
                if (isHealthy) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = EmeraldPrimary,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = value,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun RecentAnnouncementsSection(
    recentPayments: List<PaymentRecord>,
    onReplayPayment: (PaymentRecord) -> Unit,
    onViewAll: () -> Unit,
) {
    WhiteCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.recent_announcements),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (recentPayments.isNotEmpty()) {
                TextButton(
                    onClick = onViewAll,
                    modifier = Modifier.testTag("view_all_history_button"),
                ) {
                    Text(stringResource(R.string.action_view_all))
                    Spacer(modifier = Modifier.width(4.dp))
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }

        if (recentPayments.isEmpty()) {
            Spacer(modifier = Modifier.height(12.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(SurfaceMuted.copy(alpha = 0.7f))
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(PureWhite),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.GraphicEq,
                        contentDescription = null,
                        tint = EmeraldPrimary,
                        modifier = Modifier.size(20.dp),
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.no_recent_title),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = stringResource(R.string.no_recent_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                    )
                }
            }
        } else {
            Spacer(modifier = Modifier.height(8.dp))
            recentPayments.forEachIndexed { index, payment ->
                PaymentPreviewRow(
                    payment = payment,
                    onReplay = { onReplayPayment(payment) },
                )
                if (index < recentPayments.lastIndex) {
                    Spacer(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp)
                            .height(1.dp)
                            .background(SurfaceBorder.copy(alpha = 0.7f)),
                    )
                }
            }
        }
    }
}

@Composable
private fun PaymentPreviewRow(
    payment: PaymentRecord,
    onReplay: () -> Unit,
) {
    val displayTitle = payment.payerName?.takeIf { it.isNotBlank() }
        ?: stringResource(R.string.label_payment_received)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(EmeraldContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.ArrowDownward,
                contentDescription = null,
                tint = EmeraldPrimary,
                modifier = Modifier.size(18.dp),
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = displayTitle,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "${AmountFormatter.formatDateGroupLabel(payment.timestamp)} • ${AmountFormatter.formatTime(payment.timestamp)}",
                style = MaterialTheme.typography.bodySmall,
                color = TextTertiary,
            )
        }
        Text(
            text = AmountFormatter.formatRupees(payment.amountPaise, showPlus = true),
            style = MaterialTheme.typography.titleMedium,
            color = EmeraldPrimaryDeep,
        )
        IconButton(
            onClick = onReplay,
            modifier = Modifier
                .size(34.dp)
                .testTag("replay_recent_${payment.id}"),
        ) {
            Icon(
                imageVector = Icons.Rounded.Replay,
                contentDescription = "Replay announcement",
                tint = EmeraldPrimary,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}
