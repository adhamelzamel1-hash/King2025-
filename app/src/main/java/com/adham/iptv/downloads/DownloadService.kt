package com.adham.iptv.downloads

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.adham.iptv.R
import com.adham.iptv.data.DState
import com.adham.iptv.data.DownloadDb
import com.adham.iptv.data.DownloadTask
import com.adham.iptv.ui.MainActivity
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlin.math.min

class DownloadService : Service() {

    companion object {
        const val ACTION_PUMP = "com.adham.iptv.action.PUMP"
        const val ACTION_PAUSE_ALL = "com.adham.iptv.action.PAUSE_ALL"

        private const val CHANNEL_ID = "downloads"
        private const val NOTIF_ID = 42
        private const val UA = "IPTVBox/1.0"

        fun start(context: Context) {
            val intent = Intent(context, DownloadService::class.java).setAction(ACTION_PUMP)
            ContextCompat.startForegroundService(context, intent)
        }
    }

    private class JobStopped : Exception()

    private lateinit var db: DownloadDb
    private val pool = Executors.newSingleThreadExecutor()
    private val activeIds: MutableSet<Long> = Collections.synchronizedSet(HashSet())
    private val connections = ConcurrentHashMap<Long, HttpURLConnection>()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var wakeLock: PowerManager.WakeLock? = null
    private var lastNotify = 0L
    private var stopping = false
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    @Volatile
    private var networkEpoch = 0L
    @Volatile
    private var currentSpeed = 0L

    override fun onCreate() {
        super.onCreate()
        db = DownloadDb(this)
        createChannel()
        registerNetworkCallback()
        db.requeueInterrupted()
    }

    private fun registerNetworkCallback() {
        if (networkCallback != null) return
        val cm = getSystemService(ConnectivityManager::class.java) ?: return
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                networkEpoch++
                mainHandler.post { pump() }
            }

            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                networkEpoch++
                mainHandler.post { pump() }
            }

            override fun onLost(network: Network) {
                networkEpoch++
                mainHandler.post { pump() }
            }
        }
        runCatching { cm.registerDefaultNetworkCallback(cb) }
            .onSuccess { networkCallback = cb }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(NOTIF_ID, buildNotification("جارٍ تجهيز التحميلات…", 0, true))
        if (intent?.action == ACTION_PAUSE_ALL) db.pauseAll()
        stopping = false
        networkEpoch++
        pump()
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        networkCallback?.let {
            runCatching { getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(it) }
        }
        networkCallback = null
        pool.shutdownNow()
        releaseWake()
        super.onDestroy()
    }

    private fun pump() {
        mainHandler.post {
            if (!networkUp()) {
                connections.values.forEach { it.disconnect() }
            }
            for ((id, conn) in connections) {
                if (db.state(id) != DState.DOWNLOADING) conn.disconnect()
            }
            // ملف واحد نشط فقط: الباقي يظل في الانتظار حتى ينتهي الحالي ثم يبدأ التالي تلقائياً
            if (activeIds.isEmpty() && networkUp()) {
                val next = db.queued().firstOrNull()
                if (next != null && activeIds.add(next.id)) {
                    pool.execute { runTask(next.id) }
                }
            }
            updateNotification(force = true)
            if (activeIds.isEmpty() && db.pending().isEmpty()) stopService()
        }
    }

    private fun stopService() {
        if (stopping) return
        stopping = true
        val nm = getSystemService(NotificationManager::class.java)
        nm.cancel(NOTIF_ID)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun runTask(id: Long) {
        val task = db.get(id)
        if (task == null || task.state != DState.QUEUED) {
            activeIds.remove(id)
            mainHandler.post { pump() }
            return
        }
        db.setState(id, DState.DOWNLOADING, "")
        currentSpeed = 0L
        acquireWake()
        try {
            downloadLoop(id)
        } catch (_: Throwable) {
        } finally {
            connections.remove(id)
            activeIds.remove(id)
            releaseWake()
            mainHandler.post { pump() }
        }
    }

    private fun downloadLoop(taskId: Long) {
        var attempt = 0
        while (true) {
            val task = db.get(taskId) ?: return
            if (task.state != DState.DOWNLOADING) return
            if (Downloads.isContentPath(task.path) && !Downloads.isWritable(this, task.path)) {
                db.setState(taskId, DState.PAUSED, "مجلد التحميل غير متاح، اختر المجلد مرة أخرى")
                return
            }
            val partFile = Downloads.partFile(this, task)
            partFile.parentFile?.mkdirs()
            var conn: HttpURLConnection? = null
            var out: RandomAccessFile? = null
            try {
                if (!networkUp()) throw IOException(networkStatusMessage())
                var existing = if (partFile.exists()) partFile.length() else 0L
                if (task.total > 0 && existing >= task.total) {
                    finish(task, partFile, task.total)
                    return
                }
                val c = openRange(task.url, existing)
                conn = c
                connections[taskId] = c
                val code = c.responseCode
                if (code == HttpURLConnection.HTTP_NOT_FOUND) throw IOException("الملف غير موجود على السيرفر (404)")
                if (code == 416) {
                    val size = remoteSize(task.url)
                    if (size > 0 && partFile.length() >= size) {
                        finish(task, partFile, size)
                        return
                    }
                    partFile.delete()
                    throw IOException("تعذر استكمال الملف، سيُعاد من البداية")
                }
                if (code !in 200..299) throw IOException("السيرفر رجع خطأ HTTP $code")
                if (code == 200) existing = 0L
                val len = c.contentLengthLong
                val total = when {
                    code == 206 && len > 0 -> existing + len
                    len > 0 -> len
                    else -> 0L
                }
                val raf = RandomAccessFile(partFile, "rw")
                out = raf
                if (existing == 0L) raf.setLength(0)
                raf.seek(existing)
                db.updateProgress(taskId, existing, total)
                updateNotification(force = true)
                var done = existing
                var lastDb = 0L
                var lastCheck = 0L
                var lastSpeedDone = existing
                var lastSpeedTime = 0L
                val buffer = ByteArray(1024 * 1024)
                c.inputStream.use { input ->
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        raf.write(buffer, 0, n)
                        done += n
                        val now = System.currentTimeMillis()
                        if (now - lastCheck > 2000) {
                            lastCheck = now
                            if (db.state(taskId) != DState.DOWNLOADING) throw JobStopped()
                            if (!networkUp()) throw IOException(networkStatusMessage())
                        }
                        if (now - lastDb > 800) {
                            lastDb = now
                            if (lastSpeedTime > 0 && now > lastSpeedTime) {
                                currentSpeed =
                                    ((done - lastSpeedDone) * 1000L) / (now - lastSpeedTime)
                            }
                            lastSpeedDone = done
                            lastSpeedTime = now
                            db.updateProgress(taskId, done, total)
                            updateNotification(force = false)
                        }
                    }
                }
                raf.close()
                out = null
                val finalLen = partFile.length()
                if (total > 0 && finalLen < total) {
                    throw IOException("اكتمل الاتصال قبل نهاية الملف ($finalLen/$total)")
                }
                if (total <= 0L) {
                    val size = remoteSize(task.url)
                    if (size > 0 && finalLen < size) {
                        throw IOException("الملف غير مكتمل ($finalLen/$size)")
                    }
                }
                finish(task, partFile, finalLen)
                return
            } catch (e: JobStopped) {
                return
            } catch (e: InterruptedException) {
                return
            } catch (e: SecurityException) {
                if (db.state(taskId) == DState.DOWNLOADING) {
                    db.setState(taskId, DState.PAUSED, "تعذر الوصول إلى مجلد التحميل، اختر المجلد مرة أخرى")
                }
                return
            } catch (e: Exception) {
                if (db.state(taskId) != DState.DOWNLOADING) return
                attempt++
                currentSpeed = 0L
                val delay = backoffMs(attempt)
                db.setState(
                    taskId,
                    DState.DOWNLOADING,
                    "إعادة المحاولة بعد ${delay / 1000} ثانية: ${e.message ?: "خطأ في الشبكة"}"
                )
                updateNotification(force = true)
                val epochAtFailure = networkEpoch
                var slept = 0L
                while (slept < delay) {
                    if (db.state(taskId) != DState.DOWNLOADING) return
                    // الشبكة رجعت؟ نعيد المحاولة فوراً بدل انتظار بقية المهلة
                    if (networkEpoch != epochAtFailure) break
                    try {
                        Thread.sleep(500)
                    } catch (ie: InterruptedException) {
                        return
                    }
                    slept += 500
                }
            } finally {
                connections.remove(taskId)
                try {
                    out?.close()
                } catch (_: Exception) {
                }
                conn?.disconnect()
            }
        }
    }

    private fun finish(task: DownloadTask, partFile: File, total: Long) {
        val stored = Downloads.storeCompleted(this, task, partFile, total)
        db.updateProgress(task.id, stored.size, if (total > 0) total else stored.size)
        db.setState(task.id, DState.COMPLETED, "")
        updateNotification(force = true)
    }

    private fun backoffMs(attempt: Int): Long {
        val steps = longArrayOf(5_000L, 10_000L, 20_000L, 40_000L, 60_000L)
        return steps[min(attempt - 1, steps.lastIndex)]
    }

    private fun openRange(urlStr: String, existing: Long): HttpURLConnection {
        var current = urlStr
        var redirects = 0
        while (true) {
            val conn = URL(current).openConnection() as HttpURLConnection
            try {
                conn.connectTimeout = 20000
                conn.readTimeout = 30000
                conn.requestMethod = "GET"
                conn.instanceFollowRedirects = false
                conn.setRequestProperty("User-Agent", UA)
                conn.setRequestProperty("Accept-Encoding", "identity")
                if (existing > 0) conn.setRequestProperty("Range", "bytes=$existing-")
                val code = conn.responseCode
                if (code in 300..399) {
                    val location = conn.getHeaderField("Location")
                    conn.disconnect()
                    if (location.isNullOrEmpty()) throw IOException("تحويل غير صالح من السيرفر")
                    current = URL(URL(current), location).toString()
                    redirects++
                    if (redirects > 6) throw IOException("عدد تحويلات كبير من السيرفر")
                    continue
                }
                return conn
            } catch (e: Exception) {
                conn.disconnect()
                throw e
            }
        }
    }

    private fun remoteSize(urlStr: String): Long {
        var current = urlStr
        var redirects = 0
        while (true) {
            var conn: HttpURLConnection? = null
            try {
                conn = (URL(current).openConnection() as HttpURLConnection).apply {
                    requestMethod = "HEAD"
                    connectTimeout = 15000
                    readTimeout = 15000
                    instanceFollowRedirects = false
                    setRequestProperty("User-Agent", UA)
                }
                val code = conn.responseCode
                if (code in 300..399) {
                    val location = conn.getHeaderField("Location")
                    conn.disconnect()
                    if (location.isNullOrEmpty() || redirects++ > 6) return -1L
                    current = URL(URL(current), location).toString()
                    continue
                }
                return if (code in 200..299) conn.contentLengthLong else -1L
            } catch (_: Exception) {
                return -1L
            } finally {
                conn?.disconnect()
            }
        }
    }

    private fun networkUp(): Boolean {
        val cm = getSystemService(ConnectivityManager::class.java) ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) return false
        if (com.adham.iptv.data.Prefs(this).downloadWifiOnly) {
            val isWifi = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
            if (!isWifi) return false
        }
        return true
    }

    private fun networkStatusMessage(): String {
        val cm = getSystemService(ConnectivityManager::class.java) ?: return "لا يوجد اتصال بالإنترنت"
        val network = cm.activeNetwork ?: return "لا يوجد اتصال بالإنترنت"
        val caps = cm.getNetworkCapabilities(network) ?: return "لا يوجد اتصال بالإنترنت"
        if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) return "لا يوجد اتصال بالإنترنت"
        if (com.adham.iptv.data.Prefs(this).downloadWifiOnly) {
            val isWifi = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
            if (!isWifi) return "في انتظار شبكة Wi-Fi للتحميل…"
        }
        return "لا يوجد اتصال بالإنترنت"
    }

    private fun acquireWake() {
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(PowerManager::class.java) ?: return
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "IPTVBox:downloads").apply {
            setReferenceCounted(false)
            acquire()
        }
    }

    private fun releaseWake() {
        if (activeIds.isNotEmpty()) return
        try {
            wakeLock?.takeIf { it.isHeld }?.release()
        } catch (_: Exception) {
        }
        wakeLock = null
    }

    private fun createChannel() {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "التحميلات",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "تحميل الأفلام والحلقات في الخلفية"
            setShowBadge(false)
        }
        nm.createNotificationChannel(channel)
    }

    private fun buildNotification(text: String, progress: Int, indeterminate: Boolean): Notification {
        val openIntent = Intent(this, MainActivity::class.java)
            .putExtra("tab", 3)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val openPi = PendingIntent.getActivity(
            this, 0, openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val pausePi = PendingIntent.getService(
            this, 1,
            Intent(this, DownloadService::class.java).setAction(ACTION_PAUSE_ALL),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_download)
            .setContentTitle("King 2025 — التحميلات")
            .setContentText(text)
            .setContentIntent(openPi)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(100, progress, indeterminate)
            .addAction(0, "إيقاف الكل", pausePi)
            .build()
    }

    private fun updateNotification(force: Boolean) {
        val now = System.currentTimeMillis()
        if (!force && now - lastNotify < 1000) return
        lastNotify = now
        val pending = db.pending()
        if (pending.isEmpty()) return
        val active = pending.firstOrNull { it.state == DState.DOWNLOADING }
        val waiting = pending.count { it.state == DState.QUEUED }
        val known = pending.filter { it.total > 0 }
        val total = known.sumOf { it.total }
        val done = known.sumOf { it.done }
        val percent = if (total > 0) ((done * 100) / total).toInt() else 0
        val speed = speedText(currentSpeed)
        val text = when {
            active != null && total > 0 -> {
                val name = active.title.take(30)
                "$name • $percent%${if (speed.isNotEmpty()) " • $speed" else ""}" +
                    if (waiting > 0) " • $waiting في الانتظار" else ""
            }

            active != null -> "${active.title.take(40)}" +
                if (waiting > 0) " • $waiting في الانتظار" else ""
            else -> "$waiting ملف في الانتظار"
        }
        val nm = getSystemService(NotificationManager::class.java) ?: return
        nm.notify(NOTIF_ID, buildNotification(text, percent, total <= 0))
    }

    private fun speedText(bps: Long): String = when {
        bps >= 1_048_576 -> String.format(java.util.Locale.US, "%.1f MB/s", bps / 1_048_576.0)
        bps >= 1024 -> String.format(java.util.Locale.US, "%.0f KB/s", bps / 1024.0)
        bps > 0 -> "$bps B/s"
        else -> ""
    }
}
