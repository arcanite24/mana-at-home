package studio.deimos.mana

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

class ManaWorkerService : Service() {

    companion object {
        const val CHANNEL_ID = "mana_worker_channel"
        const val NOTIF_ID = 17195
        const val ACTION_START = "studio.deimos.mana.START"
        const val ACTION_STOP = "studio.deimos.mana.STOP"
        const val EXTRA_COORDINATOR = "coordinator"
        const val EXTRA_NAME = "name"
        const val EXTRA_TOKEN = "token"
        const val EXTRA_JOBS = "jobs"
        const val EXTRA_CHARGING_ONLY = "charging_only"
        const val EXTRA_WIFI_ONLY = "wifi_only"

        val isRunning = AtomicBoolean(false)
        val logs = CopyOnWriteArrayList<String>()

        fun appendLog(line: String) {
            logs.add(0, line)
            while (logs.size > 120) {
                logs.removeAt(logs.size - 1)
            }
        }
    }

    private var workerThread: Thread? = null
    @Volatile private var process: Process? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopWorker()
            stopSelf()
            return START_NOT_STICKY
        }
        val coordinator = intent?.getStringExtra(EXTRA_COORDINATOR) ?: "https://mana.deimos.studio"
        val name = intent?.getStringExtra(EXTRA_NAME) ?: "android-${Build.MODEL.replace(" ", "-")}"
        val token = intent?.getStringExtra(EXTRA_TOKEN)?.trim().orEmpty()
        val jobs = (intent?.getIntExtra(EXTRA_JOBS, 2) ?: 2).coerceIn(1, 8)
        val chargingOnly = intent?.getBooleanExtra(EXTRA_CHARGING_ONLY, true) ?: true
        val wifiOnly = intent?.getBooleanExtra(EXTRA_WIFI_ONLY, true) ?: true

        if (token.isEmpty()) {
            appendLog("Missing worker token; service not started.")
            stopSelf()
            return START_NOT_STICKY
        }

        startForeground(NOTIF_ID, buildNotification("Starting Mana@Home worker..."))
        if (isRunning.compareAndSet(false, true)) {
            workerThread = Thread {
                runLoop(coordinator, name, token, jobs, chargingOnly, wifiOnly)
            }.apply {
                isDaemon = true
                start()
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        stopWorker()
        super.onDestroy()
    }

    private fun stopWorker() {
        isRunning.set(false)
        process?.destroy()
        process = null
        workerThread?.interrupt()
    }

    private fun isCharging(): Boolean {
        val statusIntent = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val status = statusIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        return status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
    }

    private fun isUnmeteredWifi(): Boolean {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val active = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(active) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }

    private fun constraintsSatisfied(chargingOnly: Boolean, wifiOnly: Boolean): String? {
        if (chargingOnly && !isCharging()) return "Paused: waiting for charger"
        if (wifiOnly && !isUnmeteredWifi()) return "Paused: waiting for unmetered Wi-Fi"
        return null
    }

    private fun extractAssetsDir(assetPath: String, dstDir: File) {
        val list = assets.list(assetPath) ?: return
        if (list.isEmpty()) {
            dstDir.parentFile?.mkdirs()
            if (!dstDir.exists()) {
                assets.open(assetPath).use { input ->
                    dstDir.outputStream().use { output -> input.copyTo(output) }
                }
            }
        } else {
            dstDir.mkdirs()
            for (child in list) {
                extractAssetsDir("$assetPath/$child", File(dstDir, child))
            }
        }
    }

    private fun runLoop(
        coordinator: String,
        name: String,
        token: String,
        jobs: Int,
        chargingOnly: Boolean,
        wifiOnly: Boolean,
    ) {
        val bin = File(applicationInfo.nativeLibraryDir, "libplaymat_worker.so")
        if (!bin.exists()) {
            appendLog("Bundled strict worker binary not found at ${bin.absolutePath}")
            updateNotification("Missing native worker binary")
            isRunning.set(false)
            return
        }
        val repoDir = File(filesDir, "repo").apply { mkdirs() }
        extractAssetsDir("repo", repoDir)
        val workDir = File(filesDir, "mana-work").apply { mkdirs() }
        val tokenFile = File(filesDir, "worker.token").apply {
            writeText(token + "\n")
            setReadable(true, true)
        }

        while (isRunning.get()) {
            val blockReason = constraintsSatisfied(chargingOnly, wifiOnly)
            if (blockReason != null) {
                updateNotification(blockReason)
                appendLog(blockReason)
                try {
                    Thread.sleep(15_000)
                } catch (_: InterruptedException) {
                    break
                }
                continue
            }

            updateNotification("Contributing ($jobs threads, strict-1)")
            appendLog("Launching strict worker ($name, $jobs threads) -> $coordinator")
            try {
                val pb = ProcessBuilder(
                    bin.absolutePath,
                    "run",
                    "--coordinator", coordinator,
                    "--name", name,
                    "--token-file", tokenFile.absolutePath,
                    "--jobs", jobs.toString(),
                    "--work", workDir.absolutePath,
                    "--repo", repoDir.absolutePath,
                    "--when", "always",
                )
                pb.redirectErrorStream(true)
                val proc = pb.start()
                process = proc

                val guard = Thread {
                    while (isRunning.get() && proc.isAlive) {
                        if (constraintsSatisfied(chargingOnly, wifiOnly) != null) {
                            appendLog("Constraints no longer met; stopping active worker process")
                            proc.destroy()
                            break
                        }
                        try {
                            Thread.sleep(10_000)
                        } catch (_: InterruptedException) {
                            break
                        }
                    }
                }.apply {
                    isDaemon = true
                    start()
                }

                BufferedReader(InputStreamReader(proc.inputStream)).use { reader ->
                    var line: String?
                    while (reader.readLine().also { line = it } != null) {
                        val l = line ?: continue
                        appendLog(l)
                        if (l.startsWith("LEASE ") || l.startsWith("DONE ") || l.startsWith("WAIT ")) {
                            updateNotification(l.take(80))
                        }
                    }
                }
                val code = proc.waitFor()
                guard.interrupt()
                appendLog("Worker exited with code $code")
            } catch (e: Exception) {
                appendLog("Worker error: ${e.message}")
            } finally {
                process = null
            }

            if (isRunning.get()) {
                try {
                    Thread.sleep(10_000)
                } catch (_: InterruptedException) {
                    break
                }
            }
        }
        isRunning.set(false)
    }

    private fun createChannel() {
        val mgr = getSystemService(NotificationManager::class.java)
        val ch = NotificationChannel(CHANNEL_ID, "Mana@Home Worker", NotificationManager.IMPORTANCE_LOW)
        mgr.createNotificationChannel(ch)
    }

    private fun buildNotification(text: String): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Mana@Home")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setOngoing(true)
            .build()

    private fun updateNotification(text: String) {
        val mgr = getSystemService(NotificationManager::class.java)
        mgr.notify(NOTIF_ID, buildNotification(text))
    }
}
