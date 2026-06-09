package com.example.messageforwarder

import android.content.Context

data class ForwardConfig(
    val enabled: Boolean = true,
    val channel: String = ChannelOption.GENERIC.name,
    val endpointOrKey: String = "",
    val otpOnly: Boolean = false,
    val keywordsCsv: String = "",
    val deviceAlias: String = ""
)

object ConfigStore {
    private const val PREFS_NAME = "message_forwarder_prefs"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_CHANNEL = "channel"
    private const val KEY_ENDPOINT = "endpoint"
    private const val KEY_OTP_ONLY = "otp_only"
    private const val KEY_KEYWORDS = "keywords"
    private const val KEY_DEVICE_ALIAS = "device_alias"
    private const val KEY_LAST_STATUS = "last_status"

    fun save(context: Context, config: ForwardConfig) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_ENABLED, config.enabled)
            .putString(KEY_CHANNEL, config.channel)
            .putString(KEY_ENDPOINT, config.endpointOrKey)
            .putBoolean(KEY_OTP_ONLY, config.otpOnly)
            .putString(KEY_KEYWORDS, config.keywordsCsv)
            .putString(KEY_DEVICE_ALIAS, config.deviceAlias)
            .apply()
    }

    fun load(context: Context): ForwardConfig {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return ForwardConfig(
            enabled = prefs.getBoolean(KEY_ENABLED, true),
            channel = prefs.getString(KEY_CHANNEL, ChannelOption.GENERIC.name).orEmpty(),
            endpointOrKey = prefs.getString(KEY_ENDPOINT, "").orEmpty(),
            otpOnly = prefs.getBoolean(KEY_OTP_ONLY, false),
            keywordsCsv = prefs.getString(KEY_KEYWORDS, "").orEmpty(),
            deviceAlias = prefs.getString(KEY_DEVICE_ALIAS, "").orEmpty()
        )
    }

    fun saveStatus(context: Context, status: String) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_LAST_STATUS, status)
            .apply()
    }

    fun loadStatus(context: Context): String {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_LAST_STATUS, "暂无转发记录")
            .orEmpty()
    }
}
