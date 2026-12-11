package de.deinname.flyerserver

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.Button
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import java.net.Inet4Address
import java.net.NetworkInterface

class MainActivity : AppCompatActivity() {

    private lateinit var serverStatusText: TextView
    private lateinit var wifiStatusText: TextView
    private lateinit var ipListText: TextView
    private lateinit var hitsText: TextView
    private lateinit var qrImage: ImageView
    private val handler = Handler(Looper.getMainLooper())
    
    private var wifiDirectManager: WifiDirectManager? = null
    private var wifiDirectIp: String? = null

    private val poller = object : Runnable {
        override fun run() {
            refreshServerStatus()
            handler.postDelayed(this, 1500)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        serverStatusText = findViewById(R.id.serverStatusText)
        wifiStatusText = findViewById(R.id.wifiStatusText)
        ipListText = findViewById(R.id.ipListText)
        hitsText   = findViewById(R.id.hitsText)
        qrImage    = findViewById(R.id.qrImage)

        findViewById<TextView>(R.id.instructionText).text =
            "1. Starte den Server\n2. Wi-Fi Direct Gruppe erstellen\n3. Verbinde das andere Handy mit WLAN '${AppConfig.WIFI_SSID}' (PW: ${AppConfig.WIFI_PASS})\n4. Öffne den QR-Code am anderen Handy"

        // WICHTIG: applicationContext statt this (Activity), damit der Manager 
        // auch überlebt, wenn die Activity weggewischt wird.
        wifiDirectManager = WifiDirectManager(
            context = applicationContext,
            onStatusChanged = { status -> runOnUiThread { wifiStatusText.text = status } },
            onIpFound = { ip ->
                wifiDirectIp = ip
                runOnUiThread { updateIpListAndQr() }
            }
        )

        findViewById<Button>(R.id.startButton).setOnClickListener {
            requestServerPermissions()
            ContextCompat.startForegroundService(
                this, Intent(this, FlyerServerService::class.java)
            )
            handler.postDelayed({ updateIpListAndQr() }, 500)
        }

        findViewById<Button>(R.id.stopButton).setOnClickListener {
            // Hier beenden wir beides explizit, weil der Nutzer es will
            stopService(Intent(this, FlyerServerService::class.java))
            wifiDirectManager?.stop()
            FlyerServerService.resetHits()
            
            serverStatusText.text = "⏹ Server gestoppt"
            wifiStatusText.text = "⏹ Gruppe beendet"
            qrImage.setImageBitmap(null)
            ipListText.text = "Nicht aktiv"
            hitsText.text = ""
            wifiDirectIp = null
        }

        findViewById<Button>(R.id.wifiDirectButton).setOnClickListener {
            checkWifiPermissionsAndStart()
        }
    }

    private fun refreshServerStatus() {
        val err = FlyerServerService.lastError
        if (err != null) {
            serverStatusText.text = "❌ Server-Fehler: $err"
        } else if (FlyerServerService.isRunning) {
            serverStatusText.text = "✅ Server läuft"
            hitsText.text = "Aufrufe: ${FlyerServerService.hits}"
        } else {
            serverStatusText.text = "⏹ Server nicht aktiv"
        }
    }

    private fun requestServerPermissions() {
        val perms = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            perms.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        val missing = perms.filter { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty()) {
            ActivityCompat.requestPermissions(this, missing.toTypedArray(), 1)
        }
    }

    private fun checkWifiPermissionsAndStart() {
        val perms = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            arrayOf(Manifest.permission.NEARBY_WIFI_DEVICES)
        } else {
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }

        if (perms.all { ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED }) {
            wifiDirectManager?.start()
            wifiDirectManager?.createGroup()
        } else {
            ActivityCompat.requestPermissions(this, perms, 2)
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 2) {
            if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                wifiDirectManager?.start()
                wifiDirectManager?.createGroup()
            } else {
                wifiStatusText.text = "❌ Berechtigung verweigert"
            }
        }
    }

    private fun getAllIpv4Addresses(): List<String> {
        val result = mutableListOf<String>()
        try {
            val ifaces = NetworkInterface.getNetworkInterfaces()
            while (ifaces.hasMoreElements()) {
                val iface = ifaces.nextElement()
                if (!iface.isUp || iface.isLoopback) continue
                val addrs = iface.inetAddresses
                while (addrs.hasMoreElements()) {
                    val a = addrs.nextElement()
                    if (a is Inet4Address && !a.isLoopbackAddress) {
                        a.hostAddress?.let { result.add(it) }
                    }
                }
            }
        } catch (_: Exception) {}
        return result.distinct()
    }

    private fun updateIpListAndQr() {
        val ips = mutableListOf<String>()
        wifiDirectIp?.let { ips.add(it) }
        
        if (ips.isEmpty()) {
            ips.addAll(getAllIpv4Addresses())
        }

        if (ips.isEmpty()) {
            ipListText.text = "Keine IPv4-Adresse gefunden."
            qrImage.setImageBitmap(null)
            return
        }

        val urls = ips.map { "http://$it:${AppConfig.PORT}" }
        ipListText.text = urls.joinToString("\n")
        qrImage.setImageBitmap(generateQrCode(urls.first()))
    }

    private fun generateQrCode(content: String, size: Int = 512): Bitmap? = try {
        val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, size, size)
        val pixels = IntArray(size * size)
        for (y in 0 until size) for (x in 0 until size) {
            pixels[y * size + x] = if (matrix.get(x, y)) Color.BLACK else Color.WHITE
        }
        Bitmap.createBitmap(pixels, size, size, Bitmap.Config.RGB_565)
    } catch (_: Exception) { null }

    override fun onResume() { 
        super.onResume() 
        
        Thread {
            val actuallyRunning = FlyerServerService.isServerActuallyRunning()
            runOnUiThread {
                if (!actuallyRunning) {
                    FlyerServerService.markAsStopped()
                    serverStatusText.text = "⏹ Server nicht aktiv"
                }
            }
        }.start()
        
        handler.post(poller) 
    }
    
    override fun onPause()  { super.onPause(); handler.removeCallbacks(poller) }
    
    // WICHTIG: Hier steht jetzt KEIN wifiDirectManager?.stop() mehr drin!
    // Das Beenden der Gruppe passiert nur noch, wenn der Nutzer auf "Alles stoppen" drückt
    // oder wenn der Service (und damit der Prozess) komplett vom System beendet wird.
    override fun onDestroy() { 
        super.onDestroy() 
    }
}
