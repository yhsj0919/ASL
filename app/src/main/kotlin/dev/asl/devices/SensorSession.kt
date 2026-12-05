package dev.asl.devices

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.net.LocalServerSocket
import android.net.LocalSocket
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.util.Log
import java.io.IOException
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import org.json.JSONArray
import org.json.JSONObject

internal class SensorSession(private val context: Context) : AutoCloseable {
    private val manager = context.getSystemService(SensorManager::class.java)
    private val socket = LocalServerSocket("${context.packageName}-motion-sensors")
    private val handler = Handler(Looper.getMainLooper())
    @Volatile private var client: LocalSocket? = null
    private val worker = thread(isDaemon = true, name = "asl-motion-sensors") {
        try {
            while (!Thread.currentThread().isInterrupted) {
                socket.accept().use { connection ->
                    client = connection
                    try {
                        if (!Thread.currentThread().isInterrupted &&
                            connection.peerCredentials.uid == Process.myUid()) {
                            serve(connection)
                        }
                    } catch (_: IOException) {
                        // The Ubuntu reader can disconnect during sampling.
                    } finally {
                        client = null
                    }
                }
            }
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        } catch (_: IOException) {
            // Closing the server interrupts accept.
        }
    }

    private fun serve(connection: LocalSocket) {
        connection.soTimeout = 1000
        val input = connection.inputStream
        val header = StringBuilder()
        repeat(32) {
            val byte = input.read()
            if (byte == 10) {
                sample(connection, header.toString())
                return
            }
            if (byte !in 32..126) return
            header.append(byte.toChar())
        }
    }

    private fun sample(connection: LocalSocket, request: String) {
        val parts = request.split(' ')
        val type = when (parts.firstOrNull()) {
            "accelerometer" -> Sensor.TYPE_ACCELEROMETER
            "gyroscope" -> Sensor.TYPE_GYROSCOPE
            else -> return
        }
        val count = parts.getOrNull(1)?.toIntOrNull()?.takeIf { it in 1..100 } ?: return
        val writer = connection.outputStream.bufferedWriter()
        fun reply(value: JSONObject) {
            writer.write(value.toString())
            writer.newLine()
            writer.flush()
        }
        if (!AndroidDevices.sensorSamplingEnabled(context)) {
            reply(JSONObject().put("error", "Enable sensor sampling in ASL device integration settings"))
            return
        }
        val sensor = manager?.getDefaultSensor(type)
        if (sensor == null) {
            reply(JSONObject().put("error", "Sensor unavailable"))
            return
        }
        val samples = ArrayBlockingQueue<JSONObject>(4)
        val listener = object : SensorEventListener {
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
            override fun onSensorChanged(event: SensorEvent) {
                samples.offer(JSONObject()
                    .put("sensor", event.sensor.stringType)
                    .put("timestampNs", event.timestamp)
                    .put("values", JSONArray(event.values.map { it.toDouble() })))
            }
        }
        if (!manager.registerListener(listener, sensor, 50_000, handler)) {
            reply(JSONObject().put("error", "Sensor registration failed"))
            return
        }
        try {
            repeat(count) {
                if (Thread.currentThread().isInterrupted || !AndroidDevices.sensorSamplingEnabled(context)) return
                val value = samples.poll(1, TimeUnit.SECONDS)
                if (value == null) {
                    reply(JSONObject().put("error", "Timed out waiting for sensor sample"))
                    return
                }
                reply(value)
            }
        } finally {
            manager.unregisterListener(listener)
        }
    }

    override fun close() {
        worker.interrupt()
        try {
            socket.close()
            client?.close()
        } catch (error: IOException) {
            Log.w("ASL", "Could not close sensor session", error)
        }
    }
}
