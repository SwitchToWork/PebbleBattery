package com.pebble.battery

import android.Manifest
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat

/**
 * Battery levels of paired Bluetooth devices. Android has no public call for this, so the level comes from the hidden BluetoothDevice.getBatteryLevel
 * (read by reflection) and from the system's battery-level broadcast. Phones and Android versions differ in whether they give a number, so a device
 * may show "battery not reported". Nothing here is sent anywhere.
 */
object BtBattery {
    var list: List<BtDevice> by mutableStateOf(emptyList())

    private val levels = HashMap<String, Int>()
    private val acl = HashSet<String>()
    private var receiver: BroadcastReceiver? = null

    fun hasPermission(ctx: Context): Boolean = Build.VERSION.SDK_INT < 31 || ctx.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    @Synchronized
    fun start(ctx: Context) {
        if (receiver != null || !hasPermission(ctx)) return
        val app = ctx.applicationContext
        val r = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                val d: BluetoothDevice? = if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java) else @Suppress("DEPRECATION") i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
                try {
                    when (i.action) {
                        BluetoothDevice.ACTION_ACL_CONNECTED -> d?.address?.let { acl.add(it) }
                        BluetoothDevice.ACTION_ACL_DISCONNECTED -> d?.address?.let { acl.remove(it) }
                        ACTION_LEVEL -> { val lv = i.getIntExtra(EXTRA_LEVEL, -1); if (d != null && lv in 0..100) levels[d.address] = lv }
                    }
                } catch (e: Exception) { }
                refresh(c)
            }
        }
        val f = IntentFilter().apply { addAction(BluetoothDevice.ACTION_ACL_CONNECTED); addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED); addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED); addAction(ACTION_LEVEL) }
        try { ContextCompat.registerReceiver(app, r, f, ContextCompat.RECEIVER_NOT_EXPORTED); receiver = r } catch (e: Exception) { }
    }

    @Synchronized
    fun stop(ctx: Context) {
        val r = receiver ?: return
        receiver = null
        try { ctx.applicationContext.unregisterReceiver(r) } catch (e: Exception) { }
    }

    /** Reads the paired devices again. Does nothing without the permission. */
    fun refresh(ctx: Context) {
        if (!hasPermission(ctx)) { list = emptyList(); return }
        try {
            val adapter = (ctx.applicationContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
            if (adapter == null || !adapter.isEnabled) { list = emptyList(); return }
            val out = adapter.bondedDevices.map { d ->
                val addr = d.address
                val reflected = try { BluetoothDevice::class.java.getMethod("getBatteryLevel").invoke(d) as? Int } catch (e: Throwable) { null }
                val level = (reflected?.takeIf { it in 0..100 } ?: levels[addr] ?: -1).also { if (it >= 0) levels[addr] = it }
                val connected = try { BluetoothDevice::class.java.getMethod("isConnected").invoke(d) as? Boolean } catch (e: Throwable) { null } ?: acl.contains(addr)
                val name = try { (if (Build.VERSION.SDK_INT >= 30) d.alias else null) ?: d.name } catch (e: Exception) { null } ?: addr
                BtDevice(name, addr, level, connected, typeOf(d))
            }
            list = out.sortedWith(compareByDescending<BtDevice> { it.connected }.thenBy { it.name.lowercase() })
        } catch (e: Exception) { }
    }

    private fun typeOf(d: BluetoothDevice): String = try {
        when (d.bluetoothClass?.majorDeviceClass) {
            BluetoothClass.Device.Major.AUDIO_VIDEO -> "Audio"
            BluetoothClass.Device.Major.PHONE -> "Phone"
            BluetoothClass.Device.Major.WEARABLE -> "Wearable"
            BluetoothClass.Device.Major.PERIPHERAL -> "Input"
            BluetoothClass.Device.Major.COMPUTER -> "Computer"
            else -> ""
        }
    } catch (e: Exception) { "" }

    // the system's own (hidden) battery-level broadcast
    private const val ACTION_LEVEL = "android.bluetooth.device.action.BATTERY_LEVEL_CHANGED"
    private const val EXTRA_LEVEL = "android.bluetooth.device.extra.BATTERY_LEVEL"
}
