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

    private lateinit var statusText: TextView
    private lateinit var ipListText: TextView
    private lateinit var hitsText: TextView
    private lateinit var qrImage: ImageView
    private val handler = Handler(Looper.getMainLooper())
    
    private var wifiDirectManager: WifiDirectManager? = null
    private var wifiDirectIp: String? = null

    private val poller = object : Runnable {
        override fun run() {
            refreshStatus()
            handler.postDelayed(this, 1500)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        statusText = findViewById(R.id.statusText)
        ipListText = findViewById(R.id.ipListText)
        hitsText   = findViewById(R.id.hitsText)
        qrImage    = findViewById(R.id.qrImage)

        findViewById<TextView>(R.id.instructionText).text =
            "1. Starte den Server\n2. Wi-Fi Direct Gruppe erstellen\n3. Andere verbinden sich mit WLAN 'Flyer-Server' (PW: flyer1234)\n4. Adresse/QR am anderen Handy öffnen"

        wifiDirectManager = WifiDirectManager(
            context = this,
            onStatusChanged = { status -> runOnUiThread { statusText.text = status } },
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
            statusText.text = "⏳ starte Server…"
            handler.postDelayed({ updateIpListAndQr() }, 500)
        }

        findViewById<Button>(R.id.stopButton).setOnClickListener {
            stopService(Intent(this, FlyerServerService::class.java))
            FlyerServerService.resetHits()
            statusText.text = "⏹ Server gestoppt"
            qrImage.setImageBitmap(null)
            ipListText.text = "Server nicht aktiv"
            hitsText.text = ""
        }

        findViewById<Button>(R.id.wifiDirectButton).setOnClickListener {
            checkWifiPermissionsAndStart()
        }
    }

    private fun refreshStatus() {
        val err = FlyerServerService.lastError
        if (err != null) {
            statusText.text = "❌ Server-Fehler: $err"
        } else if (FlyerServerService.isRunning) {
            if (!statusText.text.contains("Wi-Fi")) {
                statusText.text = "✅ Server läuft"
            }
            hitsText.text = "Aufrufe: ${FlyerServerService.hits}"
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

    // NEU: Reagiert auf die Berechtigungs-Dialoge
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 2) {
            if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                wifiDirectManager?.start()
                wifiDirectManager?.createGroup()
            } else {
                statusText.text = "❌ Berechtigung verweigert"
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
            ipListText.text = "Keine IPv4-Adresse gefunden. Hotspot/Wi-Fi Direct aktiv?"
            qrImage.setImageBitmap(null)
            return
        }

        val urls = ips.map { "http://$it:${FlyerServerService.PORT}" }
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

    override fun onResume() { super.onResume(); handler.post(poller) }
    override fun onPause()  { super.onPause(); handler.removeCallbacks(poller) }
    override fun onDestroy() { wifiDirectManager?.stop(); super.onDestroy() }
}
