package com.example.messageforwarder

enum class ChannelOption(val displayName: String) {
    GENERIC("通用 Webhook (JSON)"),
    SERVER_CHAN("Server酱·Turbo (微信)"),
    QMSG("Qmsg酱 (QQ)");

    companion object {
        fun fromDisplayName(displayName: String): ChannelOption {
            return entries.firstOrNull { it.displayName == displayName } ?: GENERIC
        }

        fun fromKey(key: String): ChannelOption {
            return entries.firstOrNull { it.name == key } ?: GENERIC
        }
    }
}
