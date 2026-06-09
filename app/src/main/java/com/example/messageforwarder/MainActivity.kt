package com.example.messageforwarder

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.widget.ArrayAdapter
import android.widget.AutoCompleteTextView
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.switchmaterial.SwitchMaterial
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {
    private lateinit var switchEnabled: SwitchMaterial
    private lateinit var inputChannel: AutoCompleteTextView
    private lateinit var inputEndpoint: TextInputEditText
    private lateinit var inputEndpointLayout: TextInputLayout
    private lateinit var switchOtpOnly: SwitchMaterial
    private lateinit var inputKeywords: TextInputEditText
    private lateinit var inputDeviceAlias: TextInputEditText
    private lateinit var inputCustomMessage: TextInputEditText
    private lateinit var tvSelectedImage: TextView
    private lateinit var tvPermissionStatus: TextView
    private lateinit var tvLastStatus: TextView

    private var selectedImageUri: Uri? = null
    private var selectedImageName: String? = null

    private val executor = Executors.newSingleThreadExecutor()

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            refreshPermissionStatus()
        }

    private val imagePickerLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri == null) return@registerForActivityResult
            runCatching {
                contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            selectedImageUri = uri
            selectedImageName = queryDisplayName(uri)
            updateSelectedImageUi()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        bindViews()
        updateSelectedImageUi()
        setupChannelSelector()
        loadConfig()
        setupActions()
        requestPermissionsIfNeeded()
        refreshStatus()
    }

    override fun onDestroy() {
        executor.shutdown()
        super.onDestroy()
    }

    private fun bindViews() {
        switchEnabled = findViewById(R.id.switchEnabled)
        inputChannel = findViewById(R.id.inputChannel)
        inputEndpoint = findViewById(R.id.inputEndpoint)
        inputEndpointLayout = findViewById(R.id.inputEndpointLayout)
        switchOtpOnly = findViewById(R.id.switchOtpOnly)
        inputKeywords = findViewById(R.id.inputKeywords)
        inputDeviceAlias = findViewById(R.id.inputDeviceAlias)
        inputCustomMessage = findViewById(R.id.inputCustomMessage)
        tvSelectedImage = findViewById(R.id.tvSelectedImage)
        tvPermissionStatus = findViewById(R.id.tvPermissionStatus)
        tvLastStatus = findViewById(R.id.tvLastStatus)
    }

    private fun setupChannelSelector() {
        val items = ChannelOption.entries.map { it.displayName }
        val adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, items)
        inputChannel.setAdapter(adapter)
        inputChannel.setOnItemClickListener { _, _, _, _ ->
            updateEndpointHint(selectedChannel())
        }
    }

    private fun setupActions() {
        findViewById<Button>(R.id.btnSave).setOnClickListener {
            saveConfig()
        }

        findViewById<Button>(R.id.btnTest).setOnClickListener {
            val current = readConfigFromUi()
            if (current.endpointOrKey.isBlank()) {
                Toast.makeText(this, "请先填写地址/密钥并保存", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            saveConfig(showToast = false)
            executor.execute {
                val ok = Forwarder.sendTest(applicationContext)
                runOnUiThread {
                    Toast.makeText(
                        this,
                        if (ok) "测试发送成功" else "测试发送失败，请看状态",
                        Toast.LENGTH_SHORT
                    ).show()
                    refreshStatus()
                }
            }
        }

        findViewById<Button>(R.id.btnRefresh).setOnClickListener {
            refreshStatus()
            refreshPermissionStatus()
        }

        findViewById<Button>(R.id.btnPickImage).setOnClickListener {
            imagePickerLauncher.launch(arrayOf("image/*"))
        }

        findViewById<Button>(R.id.btnClearImage).setOnClickListener {
            clearSelectedImage()
        }

        findViewById<Button>(R.id.btnSendCustom).setOnClickListener {
            val message = inputCustomMessage.text?.toString()?.trim().orEmpty()
            if (message.isBlank() && selectedImageUri == null) {
                Toast.makeText(this, "请输入文字或选择一张图片", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            val current = readConfigFromUi()
            if (current.endpointOrKey.isBlank()) {
                Toast.makeText(this, "请先填写地址/密钥并保存", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            saveConfig(showToast = false)
            executor.execute {
                val ok = Forwarder.sendCustomMessage(
                    context = applicationContext,
                    message = message,
                    imageUri = selectedImageUri,
                    imageName = selectedImageName
                )
                runOnUiThread {
                    Toast.makeText(
                        this,
                        if (ok) "自定义消息已发送" else "发送失败，请看状态",
                        Toast.LENGTH_SHORT
                    ).show()
                    if (ok) {
                        inputCustomMessage.setText("")
                        clearSelectedImage()
                    }
                    refreshStatus()
                }
            }
        }
    }

    private fun loadConfig() {
        val config = ConfigStore.load(this)
        switchEnabled.isChecked = config.enabled
        inputChannel.setText(ChannelOption.fromKey(config.channel).displayName, false)
        inputEndpoint.setText(config.endpointOrKey)
        switchOtpOnly.isChecked = config.otpOnly
        inputKeywords.setText(config.keywordsCsv)
        inputDeviceAlias.setText(config.deviceAlias)
        updateEndpointHint(ChannelOption.fromKey(config.channel))
    }

    private fun saveConfig(showToast: Boolean = true) {
        ConfigStore.save(this, readConfigFromUi())
        if (showToast) {
            Toast.makeText(this, "配置已保存", Toast.LENGTH_SHORT).show()
        }
    }

    private fun readConfigFromUi(): ForwardConfig {
        return ForwardConfig(
            enabled = switchEnabled.isChecked,
            channel = selectedChannel().name,
            endpointOrKey = inputEndpoint.text?.toString()?.trim().orEmpty(),
            otpOnly = switchOtpOnly.isChecked,
            keywordsCsv = inputKeywords.text?.toString()?.trim().orEmpty(),
            deviceAlias = inputDeviceAlias.text?.toString()?.trim().orEmpty()
        )
    }

    private fun selectedChannel(): ChannelOption {
        return ChannelOption.fromDisplayName(inputChannel.text?.toString().orEmpty())
    }

    private fun refreshStatus() {
        tvLastStatus.text = ConfigStore.loadStatus(this)
    }

    private fun clearSelectedImage() {
        selectedImageUri = null
        selectedImageName = null
        updateSelectedImageUi()
    }

    private fun updateSelectedImageUi() {
        val label = selectedImageName
        tvSelectedImage.text = if (selectedImageUri == null) {
            "未选择图片"
        } else {
            "已选择图片: ${label ?: "image"}"
        }
    }

    private fun queryDisplayName(uri: Uri): String? {
        val cursor = contentResolver.query(uri, null, null, null, null) ?: return null
        cursor.use {
            val index = it.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (index < 0 || !it.moveToFirst()) return null
            return it.getString(index)
        }
    }

    private fun updateEndpointHint(channel: ChannelOption) {
        val hint = when (channel) {
            ChannelOption.GENERIC -> "Webhook URL（例如 ntfy/Bark/自建接口）"
            ChannelOption.SERVER_CHAN -> "SendKey（或完整 URL）"
            ChannelOption.QMSG -> "Qmsg Key（或完整 URL）"
        }
        inputEndpointLayout.hint = hint
    }

    private fun requestPermissionsIfNeeded() {
        val wanted = mutableListOf(Manifest.permission.RECEIVE_SMS)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            wanted.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        val missing = wanted.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isNotEmpty()) {
            permissionLauncher.launch(missing.toTypedArray())
        } else {
            refreshPermissionStatus()
        }
    }

    private fun refreshPermissionStatus() {
        val smsGranted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECEIVE_SMS
        ) == PackageManager.PERMISSION_GRANTED

        val notificationGranted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED

        tvPermissionStatus.text = if (smsGranted && notificationGranted) {
            "权限状态: 已授权"
        } else {
            "权限状态: 未完整授权（请允许短信权限）"
        }
    }
}
