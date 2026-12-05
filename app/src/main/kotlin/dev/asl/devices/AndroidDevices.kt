package dev.asl.devices

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorManager
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import android.util.AtomicFile
import java.io.File
import org.json.JSONArray
import org.json.JSONObject

internal object AndroidDevices {
    private fun settings(context: Context) = context.getSharedPreferences("host_development", Context.MODE_PRIVATE)

    fun hostDevelopmentEnabled(context: Context) = settings(context).getBoolean("enabled", false)

    fun setHostDevelopmentEnabled(context: Context, enabled: Boolean) {
        settings(context).edit().putBoolean("enabled", enabled).apply()
        publish(context)
    }
    fun sensorSamplingEnabled(context: Context) = settings(context).getBoolean("sensor_sampling", false)

    fun setSensorSamplingEnabled(context: Context, enabled: Boolean) {
        settings(context).edit().putBoolean("sensor_sampling", enabled).apply()
    }

    fun usb(context: Context): List<UsbDevice> =
        context.getSystemService(UsbManager::class.java)?.deviceList?.values.orEmpty()
            .sortedWith(compareBy({ it.vendorId }, { it.productId }, { it.deviceId }))

    fun sensors(context: Context): List<Sensor> =
        context.getSystemService(SensorManager::class.java)?.getSensorList(Sensor.TYPE_ALL).orEmpty()
            .sortedWith(compareBy({ it.stringType }, { it.name }))

    fun publish(context: Context, devices: List<UsbDevice> = usb(context)) {
        val enabled = hostDevelopmentEnabled(context)
        val data = JSONObject()
            .put("updatedAtMs", System.currentTimeMillis())
            .put("hostDevelopmentEnabled", enabled)
        if (enabled) {
            data.put("host", JSONObject()
                .put("manufacturer", Build.MANUFACTURER)
                .put("model", Build.MODEL)
                .put("android", Build.VERSION.RELEASE)
                .put("sdk", Build.VERSION.SDK_INT)
                .put("usbHostSupported", context.packageManager.hasSystemFeature("android.hardware.usb.host")))
        }
        data
            .put("usb", JSONArray(devices.map { device ->
                JSONObject().put("vendorId", device.vendorId).put("productId", device.productId)
                    .put("name", device.productName)
                    .put("interfaces", JSONArray((0 until device.interfaceCount).map { index ->
                        val iface = device.getInterface(index)
                        JSONObject().put("class", iface.interfaceClass).put("subclass", iface.interfaceSubclass)
                            .put("protocol", iface.interfaceProtocol)
                    }))
            }))
            .put("sensors", JSONArray(sensors(context).map {
                JSONObject().put("name", it.name).put("type", it.stringType).put("vendor", it.vendor)
            }))
        val target = AtomicFile(File(context.filesDir, "ubuntu/run/asl-devices.json"))
        synchronized(this) {
            val stream = target.startWrite()
            try {
                stream.write(data.toString(2).toByteArray(Charsets.UTF_8))
                target.finishWrite(stream)
            } catch (error: java.io.IOException) {
                target.failWrite(stream)
                throw error
            }
        }
    }
}
