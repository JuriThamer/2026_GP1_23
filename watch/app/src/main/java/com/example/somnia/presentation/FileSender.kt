package com.example.somnia.presentation

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import com.google.android.gms.tasks.Tasks
import com.google.android.gms.wearable.PutDataRequest
import com.google.android.gms.wearable.Wearable
import java.io.DataOutputStream
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

object FileSender {

    private const val TAG = "SomniaFile"
    private const val SEND_MILLIS = 10 * 60 * 1000L
    private const val WAIT_SECONDS = 30L
    private const val OPEN_SECONDS = 120L

    private val sending = mutableSetOf<String>()

    fun send(context: Context, folder: File, onDone: (Boolean) -> Unit) {
        Thread {
            val ok = sendNow(context, folder)
            Handler(Looper.getMainLooper()).post { onDone(ok) }
        }.start()
    }

    private fun sendNow(context: Context, folder: File): Boolean {
        val name = folder.name
        synchronized(sending) {
            if (!sending.add(name)) return false
        }

        val power = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        val lock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "somnia:send")
        lock.acquire(SEND_MILLIS)

        val ok = runCatching { transfer(context, folder) }
            .onFailure { Log.d(TAG, "send failed $name ${it.message}") }
            .getOrDefault(false)
        synchronized(sending) { sending.remove(name) }
        if (lock.isHeld) lock.release()
        return ok
    }

    private fun clearOldItem(context: Context, name: String) {
        val uri = Uri.Builder()
            .scheme(PutDataRequest.WEAR_URI_SCHEME)
            .path("/somnia/session/$name")
            .build()
        runCatching {
            val removed = Tasks.await(Wearable.getDataClient(context).deleteDataItems(uri), WAIT_SECONDS, TimeUnit.SECONDS)
            Log.d(TAG, "cleared $name items=$removed")
        }.onFailure { Log.d(TAG, "clear failed $name ${it.message}") }
    }

    private fun transfer(context: Context, folder: File): Boolean {
        val name = folder.name
        val started = System.currentTimeMillis()
        clearOldItem(context, name)
        val zip = pack(context, folder)
        Log.d(TAG, "packed $name bytes=${zip.length()} ms=${System.currentTimeMillis() - started}")

        val nodes = Tasks.await(Wearable.getNodeClient(context).connectedNodes, WAIT_SECONDS, TimeUnit.SECONDS)
        val phone = nodes.firstOrNull { it.isNearby }
        if (phone == null) {
            Log.d(TAG, "no phone $name")
            return false
        }

        val client = Wearable.getChannelClient(context)
        val channel = Tasks.await(client.openChannel(phone.id, "/somnia/session/$name"), OPEN_SECONDS, TimeUnit.SECONDS)
        try {
            val output = Tasks.await(client.getOutputStream(channel), OPEN_SECONDS, TimeUnit.SECONDS)
            DataOutputStream(output.buffered()).use { data ->
                data.writeLong(zip.length())
                zip.inputStream().use { it.copyTo(data) }
            }
        } catch (e: Exception) {
            runCatching { client.close(channel) }
            throw e
        }
        Log.d(TAG, "sent $name bytes=${zip.length()} ms=${System.currentTimeMillis() - started}")
        return true
    }

    fun sendPending(context: Context, except: String?) {
        val root = File(context.filesDir, "sessions")
        val current = SensorReader.shared(context).sessionId
        val folders = root.listFiles()
            ?.filter { it.isDirectory && it.name != except && it.name != current }
            ?.filter { it.listFiles()?.isNotEmpty() == true }
            ?.sortedBy { it.lastModified() }
            ?: emptyList()
        if (folders.isEmpty()) return
        Thread {
            for (folder in folders) {
                Log.d(TAG, "resend ${folder.name}")
                sendNow(context, folder)
            }
        }.start()
    }

    private fun pack(context: Context, folder: File): File {
        val zip = File(context.cacheDir, "${folder.name}.zip")
        val files = folder.listFiles()?.filter { it.isFile }?.sortedBy { it.name } ?: emptyList()
        ZipOutputStream(zip.outputStream().buffered()).use { out ->
            for (file in files) {
                out.putNextEntry(ZipEntry(file.name))
                file.inputStream().use { it.copyTo(out) }
                out.closeEntry()
            }
        }
        return zip
    }
}