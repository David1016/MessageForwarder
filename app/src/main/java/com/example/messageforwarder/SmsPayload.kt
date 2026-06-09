package com.example.messageforwarder

data class SmsPayload(
    val from: String,
    val body: String,
    val subscriptionId: Int,
    val simLabel: String,
    val receivedAtMillis: Long,
    val deviceAlias: String = ""
)
