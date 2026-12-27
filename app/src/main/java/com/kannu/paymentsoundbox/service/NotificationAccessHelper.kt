package com.kannu.paymentsoundbox.service

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.speech.tts.TextToSpeech
import androidx.core.app.NotificationManagerCompat
import com.kannu.paymentsoundbox.domain.parser.PaymentNotificationParser

object NotificationAccessHelper {

    fun isNotificationAccessGranted(context: Context): Boolean {
        return NotificationManagerCompat
            .getEnabledListenerPackages(context)
            .contains(context.packageName)
    }

    fun isPackageInstalled(context: Context, packageName: String): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(
                    packageName,
                    PackageManager.PackageInfoFlags.of(0),
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(packageName, 0)
            }
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }
    }

    fun isPhonePeInstalled(context: Context): Boolean {
        return isPackageInstalled(context, PaymentNotificationParser.PACKAGE_PHONEPE) ||
            isPackageInstalled(context, PaymentNotificationParser.PACKAGE_PHONEPE_BUSINESS)
    }

    fun requestListenerRebindIfNeeded(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && isNotificationAccessGranted(context)) {
            try {
                val component = ComponentName(context, PaymentNotificationListenerService::class.java)
                NotificationListenerService.requestRebind(component)
            } catch (_: Exception) {
                // Safe ignore on OEM devices that restrict rebind
            }
        }
    }

    fun openNotificationAccessSettings(context: Context) {
        val intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        safeStartActivity(context, intent) {
            openAppInfoSettings(context)
        }
    }

    fun openAppInfoSettings(context: Context) {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", context.packageName, null)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        safeStartActivity(context, intent)
    }

    fun openBatterySettings(context: Context) {
        val intent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        safeStartActivity(context, intent) {
            openAppInfoSettings(context)
        }
    }

    fun openTtsSettings(context: Context) {
        val intent = Intent("com.android.settings.TTS_SETTINGS").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        safeStartActivity(context, intent) {
            val installIntent = Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            safeStartActivity(context, installIntent)
        }
    }

    fun openInstallTtsData(context: Context) {
        val intent = Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        safeStartActivity(context, intent) {
            openTtsSettings(context)
        }
    }

    private fun safeStartActivity(
        context: Context,
        intent: Intent,
        fallback: (() -> Unit)? = null,
    ) {
        try {
            context.startActivity(intent)
        } catch (_: Exception) {
            fallback?.invoke()
        }
    }
}
