package de.deinname.flyerserver

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.wifi.WpsInfo
import android.net.wifi.p2p.WifiP2pConfig
import android.net.wifi.p2p.WifiP2pInfo
import android.net.wifi.p2p.WifiP2pManager
import android.os.Build
import android.os.Looper

class WifiDirectManager(
    private val context: Context,
    private val onStatusChanged: (String) -> Unit,
    private val onIpFound: (String) -> Unit
) {
    private val manager = context.getSystemService(Context.WIFI_P2P_SERVICE) as WifiP2pManager
    private var channel: WifiP2pManager.Channel? = null
    private var isReceiverRegistered = false

    // FESTE ZUGANGSDATEN
    val networkName = "Flyer-Server"
    val networkPass = "flyer1234"

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context, intent: Intent) {
            when (intent.action) {
                WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION -> {
                    val state = intent.getIntExtra(WifiP2pManager.EXTRA_WIFI_STATE, -1)
                    if (state == WifiP2pManager.WIFI_P2P_STATE_ENABLED) {
                        onStatusChanged("Wi-Fi Direct ist bereit")
                    } else {
                        onStatusChanged("❌ Wi-Fi Direct ist deaktiviert")
                    }
                }
                WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION -> {
                    if (channel == null) return
                    try {
                        manager.requestConnectionInfo(channel) { info: WifiP2pInfo? ->
                            if (info?.groupFormed == true) {
                                val ip = info.groupOwnerAddress?.hostAddress
                                if (ip != null) {
                                    onStatusChanged("✅ Wi-Fi Direct verbunden")
                                    onIpFound(ip)
                                }
                            } else {
                                onStatusChanged("⏳ Warte auf Verbindung...")
                            }
                        }
                    } catch (e: Exception) {
                        onStatusChanged("❌ Fehler bei Verbindung: ${e.message}")
                    }
                }
            }
        }
    }

    fun start() {
        try {
            channel = manager.initialize(context, Looper.getMainLooper(), null)
            val intentFilter = IntentFilter().apply {
                addAction(WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION)
                addAction(WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.registerReceiver(receiver, intentFilter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                context.registerReceiver(receiver, intentFilter)
            }
            isReceiverRegistered = true
        } catch (e: Exception) {
            onStatusChanged("❌ Init-Fehler: ${e.message}")
        }
    }

    @SuppressLint("MissingPermission")
    fun createGroup() {
        onStatusChanged("⏳ Erstelle Wi-Fi Direct Gruppe...")
        
        try {
            val config = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                WifiP2pConfig.Builder()
                    .setNetworkName(networkName)
                    .setPassphrase(networkPass)
                    .build()
            } else {
                WifiP2pConfig().apply {
                    try {
                        val nameField = WifiP2pConfig::class.java.getField("networkName")
                        nameField.set(this, networkName)
                        val passField = WifiP2pConfig::class.java.getField("passphrase")
                        passField.set(this, networkPass)
                    } catch (_: Exception) { }
                }
            }
            
            config.wps.setup = WpsInfo.PBC

            channel?.let {
                manager.createGroup(it, config, object : WifiP2pManager.ActionListener {
                    override fun onSuccess() {
                        onStatusChanged("✅ Gruppe erstellt: $networkName")
                    }
                    override fun onFailure(reason: Int) {
                        onStatusChanged("❌ Gruppe fehlgeschlagen (Code: $reason). WLAN an?")
                    }
                })
            } ?: run {
                onStatusChanged("❌ Kanal nicht initialisiert")
            }
        } catch (e: Exception) {
            onStatusChanged("❌ Crash verhindert: ${e.message}")
        }
    }

    fun stop() {
        if (isReceiverRegistered) {
            try { context.unregisterReceiver(receiver) } catch (_: Exception) {}
            isReceiverRegistered = false
        }
        try {
            channel?.let { manager.removeGroup(it, null) }
        } catch (_: Exception) {}
        channel = null
    }
}
