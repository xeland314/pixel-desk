package com.xeland314.pixeldesk

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.view.WindowManager

/**
 * Modo escritorio: con el inicio a la vista y el móvil cargando, la pantalla no
 * se apaga, y la habitación hace de reloj, calendario y tocadiscos. Solo toca la
 * ventana del inicio: al abrir otra app, desenchufar o pulsar el botón de
 * encendido, todo vuelve a ser como siempre.
 */
class DeskMode(private val activity: Activity) {
    private var listening = false
    private val battery = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = keepAwake(plugged(intent))
    }

    /** Al quedar a la vista: si está encendido, sigue el cargador. */
    fun start() {
        if (!enabled(activity)) return keepAwake(false)
        if (listening) return
        listening = true
        val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        // Es un aviso del sistema: llega aunque el receptor no sea exportado.
        val sticky = if (Build.VERSION.SDK_INT >= 33) activity.registerReceiver(battery, filter, Context.RECEIVER_NOT_EXPORTED)
        else activity.registerReceiver(battery, filter)
        keepAwake(plugged(sticky))
    }

    fun stop() {
        if (listening) activity.unregisterReceiver(battery)
        listening = false
        keepAwake(false)
    }

    private fun keepAwake(on: Boolean) {
        val flag = WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        if (on) activity.window.addFlags(flag) else activity.window.clearFlags(flag)
    }

    private fun plugged(battery: Intent?) = (battery?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0

    companion object {
        fun enabled(context: Context) = prefs(context).getBoolean(ON, false)

        fun setEnabled(context: Context, on: Boolean) = prefs(context).edit().putBoolean(ON, on).apply()

        private fun prefs(context: Context) = context.getSharedPreferences("home", Context.MODE_PRIVATE)

        private const val ON = "desk_mode"
    }
}
