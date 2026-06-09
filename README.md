# MessageForwarder（安卓短信实时转发）

这个项目是一个安卓应用，用于监听本机短信并实时转发到其他设备可见的通道。

当前支持：

- 通用 `Webhook(JSON)`
- `Server酱·Turbo`（可推送到微信）
- `Qmsg酱`（可推送到 QQ）

## 功能点

- 监听短信广播（支持双卡，消息里包含 `subscriptionId`）
- 可开关转发
- 可选只转发疑似验证码短信（4-8 位数字）
- 可配置关键词过滤（逗号分隔）
- 手动发送测试消息
- 手动发送自定义消息（支持文字，支持附带图片）
- 本地显示最近一次转发状态

## 使用方式

1. 用 Android Studio 打开本项目。
2. 构建并安装到你的安卓手机。
3. 首次启动时授予短信权限。
4. 选择转发通道并填写地址/密钥：
   - 通用 Webhook：填完整 URL
   - Server酱：填 `SendKey`（或完整 API URL）
   - Qmsg：填 `Key`（或完整 API URL）
5. 点击“保存配置”，再点击“发送测试”验证通道。
6. 为保证稳定性，建议把应用加入电池优化白名单。

## 通道格式说明

### 1) 通用 Webhook

请求方式：`POST`

Content-Type：`application/json`

示例 JSON：

```json
{
  "type": "sms_forward",
  "title": "新短信 SIM:1",
  "body": "发件人: xxx ...",
  "from": "1069xxxx",
  "content": "短信正文",
  "subscriptionId": 1,
  "receivedAt": "2026-03-25 12:00:00",
  "device": "MyAndroid"
}
```

自定义消息发送图片时：

- 如果 URL 是 `ntfy.sh/<topic>`，应用会使用 `PUT` 原始文件并附带 `Title/Message/Filename` 头（适配 ntfy 附件消息）。
- 其他 Webhook 默认使用 `multipart/form-data`，字段包含文字信息 + `image` 文件字段。

### 2) Server酱·Turbo

默认请求 URL：

`https://sctapi.ftqq.com/<SendKey>.send`

表单字段：

- `title`
- `desp`

### 3) Qmsg酱

默认请求 URL：

`https://qmsg.zendee.cn/send/<Key>`

表单字段：

- `msg`

## 说明

- 由于微信/QQ 本身不开放“由第三方 App 直接代发消息”的稳定 API，本项目采用“推送通道中转”的方式（如 Server酱 / Qmsg / Webhook），可在你的 iPhone、iPad、Mac 上同步看到消息提醒。
- 本项目仅用于你自己的号码和设备管理，请遵守当地法律与运营商条款。
