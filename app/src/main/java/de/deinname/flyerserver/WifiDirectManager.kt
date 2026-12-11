package de.deinname.flyerserver

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.wifi.WpsInfo // <-- HIER KORRIGIERT
import android.net.wifi.p2p.WifiP2pConfig
import android.net.wifi.p2p.WifiP2pInfo
import android.net.wifi.p2p.WifiP2pManager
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
    val networkPass = "flyer1234" // Mindestens 8 Zeichen!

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
                }
            }
        }
    }

    fun start() {
        channel = manager.initialize(context, Looper.getMainLooper(), null)
        val intentFilter = IntentFilter().apply {
            addAction(WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION)
            addAction(WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION)
        }
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(receiver, intentFilter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            context.registerReceiver(receiver, intentFilter)
        }
        isReceiverRegistered = true
    }

    @SuppressLint("MissingPermission")
    fun createGroup() {
        onStatusChanged("⏳ Erstelle Wi-Fi Direct Gruppe...")
        
        val config = WifiP2pConfig().apply {
            this.networkName = this@WifiDirectManager.networkName
            this.passphrase = this@WifiDirectManager.networkPass
            this.wps.setup = WpsInfo.PBC
        }

        channel?.let {
            manager.createGroup(it, config, object : WifiP2pManager.ActionListener {
                override fun onSuccess() {
                    onStatusChanged("✅ Gruppe erstellt: $networkName")
                }
                override fun onFailure(reason: Int) {
                    onStatusChanged("❌ Gruppe fehlgeschlagen (Code: $reason)")
                }
            })
        }
    }

    fun stop() {
        if (isReceiverRegistered) {
            try { context.unregisterReceiver(receiver) } catch (_: Exception) {}
            isReceiverRegistered = false
        }
        channel?.let { manager.removeGroup(it, null) }
        channel = null
    }
}
