package dev.asl.devices

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbManager
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import dev.asl.SettingsInfoRow
import dev.asl.files.AssociationRow
import dev.asl.files.OpenFileActivity
import java.util.Locale
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.extra.SuperSwitch

@Composable
internal fun HostDevelopmentSetting() {
    val context = LocalContext.current
    var hostDevelopment by remember(context) { mutableStateOf(AndroidDevices.hostDevelopmentEnabled(context)) }
    Card(modifier = Modifier.fillMaxWidth()) {
        Column {
            SuperSwitch(title = "Android 宿主开发调试",
                summary = "允许 Ubuntu 枚举本机 Android。ADB 配对由 Android 无线调试授权。",
                checked = hostDevelopment,
                onCheckedChange = { enabled ->
                    hostDevelopment = enabled
                    runCatching { AndroidDevices.setHostDevelopmentEnabled(context, enabled) }.onFailure {
                        Toast.makeText(context, "无法更新 Ubuntu 设备清单", Toast.LENGTH_SHORT).show()
                    }
                })
            if (hostDevelopment) {
                AssociationRow("打开 Android 开发者选项", "›",
                    subtitle = "可在无线调试中授权 Ubuntu 的 ADB。断开或撤销配对请在系统设置中操作。") {
                    context.startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS))
                }
            }
        }
    }
}

@Composable
internal fun SensorSettings() {
    val context = LocalContext.current
    var sensorSampling by remember(context) { mutableStateOf(AndroidDevices.sensorSamplingEnabled(context)) }
    var showSensors by remember { mutableStateOf(false) }
    val sensors = remember(context, showSensors) {
        if (showSensors) AndroidDevices.sensors(context) else emptyList()
    }
    Card(modifier = Modifier.fillMaxWidth()) {
        Column {
            AssociationRow("Android 传感器", if (showSensors) "${sensors.size} 项" else "›",
                subtitle = "查看设备可枚举的传感器。") { showSensors = !showSensors }
            SuperSwitch(title = "传感器采样",
                summary = "允许 Ubuntu 前台会话按需读取加速度计和陀螺仪。",
                checked = sensorSampling, onCheckedChange = {
                    AndroidDevices.setSensorSamplingEnabled(context, it)
                    sensorSampling = it
                })
            if (showSensors) sensors.forEach { sensor ->
                SettingsInfoRow(sensor.name, sensor.stringType)
            }
        }
    }
}

@Composable
internal fun UsbStorageSetting() {
    val context = LocalContext.current
    var devices by remember(context) { mutableStateOf(AndroidDevices.usb(context)) }
    var showUsb by remember { mutableStateOf(false) }
    val choose = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            context.startActivity(Intent(context, OpenFileActivity::class.java)
                .setAction(Intent.ACTION_VIEW).setData(uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        }
    }
    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                devices = AndroidDevices.usb(context)
                runCatching { AndroidDevices.publish(context, devices) }.onFailure {
                    android.util.Log.w("ASL", "Could not refresh the Android device inventory", it)
                }
            }
        }
        ContextCompat.registerReceiver(context, receiver, IntentFilter().apply {
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }, ContextCompat.RECEIVER_NOT_EXPORTED)
        devices = AndroidDevices.usb(context)
        onDispose { context.unregisterReceiver(receiver) }
    }
    Card(modifier = Modifier.fillMaxWidth()) {
        Column {
            AssociationRow("USB 外设", if (devices.isEmpty()) "未连接" else "${devices.size} 台",
                subtitle = "通过 USB 主机模式查看已连接的手机和外设。") {
                showUsb = !showUsb
                devices = AndroidDevices.usb(context)
                runCatching { AndroidDevices.publish(context, devices) }.onFailure {
                    android.util.Log.w("ASL", "Could not refresh the Android device inventory", it)
                }
            }
            if (showUsb) devices.forEach { device ->
                val id = String.format(Locale.ROOT, "%04x:%04x", device.vendorId, device.productId)
                SettingsInfoRow(device.productName ?: "USB 设备", id)
            }
            AssociationRow("从外部存储导入文件", "›",
                subtitle = "选择 Android 文件选择器中可见的 USB 存储或其他位置。") {
                choose.launch(arrayOf("*/*"))
            }
        }
    }
}
