package com.example.messageforwarder

import android.content.Context
import android.net.Uri
import android.os.Build
import org.json.JSONObject
import java.io.BufferedReader
import java.io.DataOutputStream
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object Forwarder {
    private data class HttpResult(val success: Boolean, val message: String)

    fun sendTest(context: Context): Boolean {
        val config = ConfigStore.load(context)
        val payload = SmsPayload(
            from = "TEST",
            body = "这是一条测试短信，验证码 123456。",
            subscriptionId = -1,
            simLabel = "SIM:测试",
            receivedAtMillis = System.currentTimeMillis(),
            deviceAlias = config.deviceAlias
        )
        return dispatch(context, payload, isTest = true)
    }

    fun forwardSms(context: Context, payload: SmsPayload): Boolean {
        return dispatch(context, payload, isTest = false)
    }

    fun sendCustomMessage(
        context: Context,
        message: String,
        imageUri: Uri? = null,
        imageName: String? = null
    ): Boolean {
        val config = ConfigStore.load(context)
        val content = message.trim()
        val hasImage = imageUri != null
        if (content.isEmpty() && !hasImage) {
            writeStatus(context, false, "自定义消息和图片不能同时为空")
            return false
        }
        if (config.endpointOrKey.isBlank()) {
            writeStatus(context, false, "未配置转发地址/密钥")
            return false
        }

        val channel = ChannelOption.fromKey(config.channel)
        if (hasImage && channel != ChannelOption.GENERIC) {
            writeStatus(context, false, "当前通道不支持图片上传，请切换到通用 Webhook")
            return false
        }
        val now = System.currentTimeMillis()
        val device = config.deviceAlias.ifBlank { "${Build.MANUFACTURER} ${Build.MODEL}".trim() }
        val title = if (hasImage) "自定义图片消息" else "自定义消息"
        val displayContent = if (content.isNotEmpty()) content else "(无文字内容)"
        val bodyText = """
            时间: ${formatTime(now)}
            设备: $device

            内容:
            $displayContent
        """.trimIndent()

        val result = runCatching {
            when (channel) {
                ChannelOption.GENERIC -> sendGenericCustom(
                    context = context,
                    endpoint = config.endpointOrKey,
                    title = title,
                    bodyText = bodyText,
                    content = content,
                    device = device,
                    sentAtMillis = now,
                    imageUri = imageUri,
                    imageName = imageName
                )
                ChannelOption.SERVER_CHAN -> sendServerChan(config.endpointOrKey, title, bodyText)
                ChannelOption.QMSG -> sendQmsg(config.endpointOrKey, "$title\n$bodyText")
            }
        }.getOrElse {
            HttpResult(false, "异常: ${it.message ?: "未知错误"}")
        }

        writeStatus(
            context = context,
            success = result.success,
            detail = "${channel.displayName} ${result.message}"
        )
        return result.success
    }

    private fun dispatch(context: Context, payload: SmsPayload, isTest: Boolean): Boolean {
        val config = ConfigStore.load(context)
        if (!config.enabled) {
            writeStatus(context, false, "已禁用")
            return false
        }
        if (config.endpointOrKey.isBlank()) {
            writeStatus(context, false, "未配置转发地址/密钥")
            return false
        }

        val channel = ChannelOption.fromKey(config.channel)
        val formattedTime = formatTime(payload.receivedAtMillis)
        val simTag = payload.simLabel.ifBlank {
            if (payload.subscriptionId >= 0) "SUB:${payload.subscriptionId}" else "SIM:未知"
        }
        val device = payload.deviceAlias.ifBlank { "${Build.MANUFACTURER} ${Build.MODEL}".trim() }
        val title = if (isTest) "短信转发测试" else "新短信 $simTag"
        val bodyText = """
            发件人: ${payload.from}
            时间: $formattedTime
            设备: $device
            卡槽: $simTag

            内容:
            ${payload.body}
        """.trimIndent()

        val result = runCatching {
            when (channel) {
                ChannelOption.GENERIC -> sendGeneric(config.endpointOrKey, title, bodyText, payload, device)
                ChannelOption.SERVER_CHAN -> sendServerChan(config.endpointOrKey, title, bodyText)
                ChannelOption.QMSG -> sendQmsg(config.endpointOrKey, "$title\n$bodyText")
            }
        }.getOrElse {
            HttpResult(false, "异常: ${it.message ?: "未知错误"}")
        }

        writeStatus(
            context = context,
            success = result.success,
            detail = "${channel.displayName} ${result.message}"
        )
        return result.success
    }

    private fun sendGeneric(
        endpoint: String,
        title: String,
        bodyText: String,
        payload: SmsPayload,
        device: String
    ): HttpResult {
        val json = JSONObject().apply {
            put("type", "sms_forward")
            put("title", title)
            put("body", bodyText)
            put("from", payload.from)
            put("content", payload.body)
            put("subscriptionId", payload.subscriptionId)
            put("simLabel", payload.simLabel)
            put("receivedAt", formatTime(payload.receivedAtMillis))
            put("device", device)
        }
        return postJson(endpoint, json.toString())
    }

    private fun sendGenericCustom(
        context: Context,
        endpoint: String,
        title: String,
        bodyText: String,
        content: String,
        device: String,
        sentAtMillis: Long,
        imageUri: Uri?,
        imageName: String?
    ): HttpResult {
        if (imageUri != null) {
            return if (isNtfyEndpoint(endpoint)) {
                sendNtfyAttachment(
                    context = context,
                    endpoint = endpoint,
                    title = title,
                    message = content,
                    imageUri = imageUri,
                    imageName = imageName
                )
            } else {
                sendGenericMultipartWithImage(
                    context = context,
                    endpoint = endpoint,
                    title = title,
                    bodyText = bodyText,
                    content = content,
                    device = device,
                    sentAtMillis = sentAtMillis,
                    imageUri = imageUri,
                    imageName = imageName
                )
            }
        }

        val json = JSONObject().apply {
            put("type", "custom_forward")
            put("title", title)
            put("body", bodyText)
            put("content", content)
            put("sentAt", formatTime(sentAtMillis))
            put("device", device)
        }
        return postJson(endpoint, json.toString())
    }

    private fun sendNtfyAttachment(
        context: Context,
        endpoint: String,
        title: String,
        message: String,
        imageUri: Uri,
        imageName: String?
    ): HttpResult {
        val resolver = context.contentResolver
        val mimeType = resolver.getType(imageUri).orEmpty().ifBlank { "application/octet-stream" }
        val filename = imageName.orEmpty().ifBlank { "image_${System.currentTimeMillis()}.jpg" }
        val input = resolver.openInputStream(imageUri)
            ?: return HttpResult(false, "无法读取图片数据")

        val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15000
            readTimeout = 15000
            requestMethod = "PUT"
            doOutput = true
            setChunkedStreamingMode(0)
            setRequestProperty("Content-Type", mimeType)
            setRequestProperty("X-Filename", filename)
            setRequestProperty("X-Title", title)
            if (message.isNotBlank()) {
                setRequestProperty("X-Message", message)
            }
            setRequestProperty("Accept", "application/json, text/plain, */*")
        }

        return try {
            var uploadedBytes = 0L
            input.use { source ->
                conn.outputStream.use { sink ->
                    uploadedBytes = source.copyTo(sink)
                    sink.flush()
                }
            }
            if (uploadedBytes <= 0) {
                return HttpResult(false, "图片内容为空，未发送")
            }

            val code = conn.responseCode
            val response = readResponse(conn)
            if (code in 200..299) {
                val attachmentUrl = parseNtfyAttachmentUrl(response)
                if (attachmentUrl.isBlank()) {
                    HttpResult(
                        false,
                        "HTTP $code，但未识别到附件字段（可能客户端不支持显示）"
                    )
                } else {
                    HttpResult(true, "图片已发送 HTTP $code")
                }
            } else {
                HttpResult(false, "HTTP $code ${response.take(160)}")
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun sendGenericMultipartWithImage(
        context: Context,
        endpoint: String,
        title: String,
        bodyText: String,
        content: String,
        device: String,
        sentAtMillis: Long,
        imageUri: Uri,
        imageName: String?
    ): HttpResult {
        val resolver = context.contentResolver
        val mimeType = resolver.getType(imageUri).orEmpty().ifBlank { "application/octet-stream" }
        val filename = imageName.orEmpty().ifBlank { "image_${System.currentTimeMillis()}.jpg" }
        val input = resolver.openInputStream(imageUri)
            ?: return HttpResult(false, "无法读取图片数据")
        val boundary = "----MessageForwarder${System.currentTimeMillis()}"
        val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15000
            readTimeout = 15000
            requestMethod = "POST"
            doOutput = true
            setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
            setRequestProperty("Accept", "application/json, text/plain, */*")
        }

        return try {
            conn.outputStream.use { rawOut ->
                DataOutputStream(rawOut).use { out ->
                    fun writeTextPart(name: String, value: String) {
                        out.writeBytes("--$boundary\r\n")
                        out.writeBytes("Content-Disposition: form-data; name=\"$name\"\r\n")
                        out.writeBytes("Content-Type: text/plain; charset=UTF-8\r\n\r\n")
                        out.write(value.toByteArray(Charsets.UTF_8))
                        out.writeBytes("\r\n")
                    }

                    writeTextPart("type", "custom_forward_with_image")
                    writeTextPart("title", title)
                    writeTextPart("body", bodyText)
                    writeTextPart("content", content)
                    writeTextPart("sentAt", formatTime(sentAtMillis))
                    writeTextPart("device", device)

                    out.writeBytes("--$boundary\r\n")
                    out.writeBytes(
                        "Content-Disposition: form-data; name=\"image\"; filename=\"$filename\"\r\n"
                    )
                    out.writeBytes("Content-Type: $mimeType\r\n\r\n")
                    input.use { source ->
                        source.copyTo(out)
                    }
                    out.writeBytes("\r\n--$boundary--\r\n")
                    out.flush()
                }
            }

            val code = conn.responseCode
            val response = readResponse(conn)
            if (code in 200..299) {
                HttpResult(true, "图片已发送 HTTP $code")
            } else {
                HttpResult(false, "HTTP $code ${response.take(160)}")
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun sendServerChan(endpointOrKey: String, title: String, bodyText: String): HttpResult {
        val url = if (endpointOrKey.startsWith("http://") || endpointOrKey.startsWith("https://")) {
            endpointOrKey
        } else {
            "https://sctapi.ftqq.com/${endpointOrKey.trim()}.send"
        }
        val payload = mapOf("title" to title, "desp" to bodyText)
        return postForm(url, payload)
    }

    private fun sendQmsg(endpointOrKey: String, msg: String): HttpResult {
        val url = if (endpointOrKey.startsWith("http://") || endpointOrKey.startsWith("https://")) {
            endpointOrKey
        } else {
            "https://qmsg.zendee.cn/send/${endpointOrKey.trim()}"
        }
        val payload = mapOf("msg" to msg)
        return postForm(url, payload)
    }

    private fun postForm(urlString: String, params: Map<String, String>): HttpResult {
        val body = params.entries.joinToString("&") { (k, v) ->
            "${encode(k)}=${encode(v)}"
        }
        return sendHttp(urlString, "application/x-www-form-urlencoded; charset=UTF-8", body)
    }

    private fun postJson(urlString: String, json: String): HttpResult {
        return sendHttp(urlString, "application/json; charset=UTF-8", json)
    }

    private fun sendHttp(urlString: String, contentType: String, body: String): HttpResult {
        val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8000
            readTimeout = 8000
            requestMethod = "POST"
            doOutput = true
            setRequestProperty("Content-Type", contentType)
            setRequestProperty("Accept", "application/json, text/plain, */*")
        }

        return try {
            DataOutputStream(conn.outputStream).use { os ->
                os.write(body.toByteArray(Charsets.UTF_8))
                os.flush()
            }
            val code = conn.responseCode
            val response = readResponse(conn)
            if (code in 200..299) {
                HttpResult(true, "HTTP $code")
            } else {
                val preview = response.take(120)
                HttpResult(false, "HTTP $code $preview")
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun readResponse(conn: HttpURLConnection): String {
        val stream = if (conn.responseCode in 200..299) conn.inputStream else conn.errorStream
        if (stream == null) return ""
        return BufferedReader(InputStreamReader(stream)).use { it.readText() }
    }

    private fun encode(value: String): String {
        return URLEncoder.encode(value, Charsets.UTF_8.name())
    }

    private fun isNtfyEndpoint(endpoint: String): Boolean {
        val host = runCatching { URL(endpoint).host.orEmpty() }.getOrDefault("")
        return host == "ntfy.sh" || host.endsWith(".ntfy.sh")
    }

    private fun parseNtfyAttachmentUrl(response: String): String {
        if (response.isBlank()) return ""
        return runCatching {
            JSONObject(response)
                .optJSONObject("attachment")
                ?.optString("url")
                .orEmpty()
        }.getOrDefault("")
    }

    private fun formatTime(millis: Long): String {
        return SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date(millis))
    }

    private fun writeStatus(context: Context, success: Boolean, detail: String) {
        val now = formatTime(System.currentTimeMillis())
        val status = "[$now] ${if (success) "成功" else "失败"}: $detail"
        ConfigStore.saveStatus(context, status)
    }
}
