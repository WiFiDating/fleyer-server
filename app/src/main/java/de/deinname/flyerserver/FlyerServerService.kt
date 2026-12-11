package de.deinname.flyerserver

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import androidx.core.app.NotificationCompat
import fi.iki.elonen.NanoHTTPD
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket

class FlyerServerService : Service() {

    private var server: FlyerHttpServer? = null
    private val handler = Handler(Looper.getMainLooper())
    private val notificationUpdater = object : Runnable {
        override fun run() {
            if (isRunning) {
                getSystemService(NotificationManager::class.java)
                    .notify(NOTIFICATION_ID, buildNotification())
                handler.postDelayed(this, 3000)
            }
        }
    }

    inner class FlyerHttpServer(port: Int) : NanoHTTPD(port) {
        override fun serve(session: IHTTPSession): Response {
            val uri = session.uri.removePrefix("/").ifEmpty { "index.html" }
            
            if (uri == "index.html") {
                hits++
            }

            return try {
                val inputStream = assets.open(uri)
                val mime = when {
                    uri.endsWith(".html") -> "text/html; charset=utf-8"
                    uri.endsWith(".css")  -> "text/css"
                    uri.endsWith(".js")   -> "application/javascript"
                    uri.endsWith(".png")  -> "image/png"
                    uri.endsWith(".jpg") || uri.endsWith(".jpeg") -> "image/jpeg"
                    uri.endsWith(".svg")  -> "image/svg+xml"
                    else -> "application/octet-stream"
                }

                if (uri == "index.html") {
                    var content = inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
                    content = content.replace("{{SSID}}", AppConfig.WIFI_SSID)
                    content = content.replace("{{PASSWORT}}", AppConfig.WIFI_PASS)
                    newFixedLengthResponse(Response.Status.OK, mime, content)
                } else {
                    val bytes = inputStream.use { it.readBytes() }
                    newFixedLengthResponse(Response.Status.OK, mime, bytes.inputStream(), bytes.size.toLong())
                }
            } catch (e: IOException) {
                newFixedLengthResponse(Response.Status.NOT_FOUND, "text/plain", "404 – Nicht gefunden")
            }
        }
    }

    companion object {
        private const val CHANNEL_ID = "flyer_server_channel"
        private const val NOTIFICATION_ID = 42

        @Volatile var hits: Int = 0
            private set
        @Volatile var isRunning: Boolean = false
            private set
        @Volatile var lastError: String? = null

        fun resetHits() { hits = 0 }
        
        // NEU: Prüft, ob der Server wirklich noch antwortet
        fun isServerActuallyRunning(): Boolean {
            return try {
                val socket = Socket()
                socket.connect(InetSocketAddress("127.0.0.1", AppConfig.PORT), 200)
                socket.close()
                true
            } catch (e: Exception) {
                false
            }
        }
        
        fun markAsStopped() {
            isRunning = false
            lastError = null
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "STOP") {
            stopSelf()
            return START_NOT_STICKY
        }

        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MANIFEST)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        if (server == null) {
            try {
                server = FlyerHttpServer(AppConfig.PORT).also {
                    it.start(NanoHTTPD.SOCKET_READ_TIMEOUT, false)
                }
                isRunning = true
                lastError = null
                handler.post(notificationUpdater)
            } catch (e: IOException) {
                lastError = "Port ${AppConfig.PORT} belegt (${e.message})"
                isRunning = false
                stopSelf()
                return START_NOT_STICKY
            }
        }
        return START_STICKY
    }

    private fun buildNotification(): Notification {
        val openIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopIntent = PendingIntent.getService(
            this, 1,
            Intent(this, FlyerServerService::class.java).setAction("STOP"),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Flyer-Server läuft")
            .setContentText("Port ${AppConfig.PORT} · Aufrufe: $hits")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentIntent(openIntent)
            .addAction(android.R.drawable.ic_media_pause, "Stoppen", stopIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID, "Flyer-Server", NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    override fun onDestroy() {
        handler.removeCallbacks(notificationUpdater)
        try { server?.stop() } catch (_: Exception) {}
        server = null
        isRunning = false
        super.onDestroy()
    }
}
