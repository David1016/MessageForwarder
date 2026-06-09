package com.example.messageforwarder

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Telephony
import android.telephony.SubscriptionManager
import androidx.core.content.ContextCompat
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class SmsReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return

        val messages = Telephony.Sms.Intents.getMessagesFromIntent(intent)
        if (messages.isEmpty()) return

        val firstMessage = messages.firstOrNull() ?: return
        val config = ConfigStore.load(context)
        val body = messages.joinToString(separator = "") { it.messageBody.orEmpty() }
        val sender = firstMessage.displayOriginatingAddress?.ifBlank { "Unknown" } ?: "Unknown"
        val subscriptionId = resolveSubscriptionId(intent)

        if (!shouldForward(config, sender, body)) return

        val payload = SmsPayload(
            from = sender,
            body = body,
            subscriptionId = subscriptionId,
            simLabel = resolveSimLabel(context, subscriptionId),
            receivedAtMillis = firstMessage.timestampMillis,
            deviceAlias = config.deviceAlias
        )

        val pendingResult = goAsync()
        WORKER.execute {
            try {
                Forwarder.forwardSms(context.applicationContext, payload)
            } finally {
                pendingResult.finish()
            }
        }
    }

    private fun shouldForward(config: ForwardConfig, sender: String, body: String): Boolean {
        if (!config.enabled) return false

        if (config.otpOnly && !OTP_REGEX.containsMatchIn(body)) {
            return false
        }

        val keywords = config.keywordsCsv
            .split(",", "，", "\n")
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        if (keywords.isEmpty()) return true

        val text = "$sender $body".lowercase(Locale.getDefault())
        return keywords.any { keyword ->
            text.contains(keyword.lowercase(Locale.getDefault()))
        }
    }

    private companion object {
        val WORKER: ExecutorService = Executors.newSingleThreadExecutor()
        val OTP_REGEX = Regex("""\b\d{4,8}\b""")
    }

    private fun resolveSubscriptionId(intent: Intent): Int {
        val extras = intent.extras ?: return -1
        val keys = listOf(
            "subscription",
            "subscription_id",
            "android.telephony.extra.SUBSCRIPTION_INDEX",
            "sub_id",
            "simId",
            "slot"
        )
        for (key in keys) {
            if (extras.containsKey(key)) {
                return extras.getInt(key, -1)
            }
        }
        return -1
    }

    private fun resolveSimLabel(context: Context, subscriptionId: Int): String {
        if (subscriptionId < 0) return "SIM:未知"
        val defaultLabel = "SUB:$subscriptionId"
        val hasPhoneStatePermission = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_PHONE_STATE
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasPhoneStatePermission) return defaultLabel

        return runCatching {
            val manager = context.getSystemService(SubscriptionManager::class.java)
            val info = manager?.activeSubscriptionInfoList
                ?.firstOrNull { it.subscriptionId == subscriptionId }
            if (info != null && info.simSlotIndex >= 0) {
                "SIM:${info.simSlotIndex + 1}"
            } else {
                defaultLabel
            }
        }.getOrDefault(defaultLabel)
    }
}
