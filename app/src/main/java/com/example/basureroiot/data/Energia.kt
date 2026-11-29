package com.example.basureroiot.data

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager

// Lee el porcentaje de batería del celular, para evaluar cuánta carga gasta la app.
object Energia {

    // Porcentaje de batería (0 a 100), o -1 si no se puede leer.
    fun nivel(contexto: Context): Int {
        val intent = contexto.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return -1
        val nivel = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val escala = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        return if (nivel < 0 || escala <= 0) -1 else nivel * 100 / escala
    }

    // ¿El celular está enchufado cargando? (si lo está, la medición no sirve)
    fun cargando(contexto: Context): Boolean {
        val intent = contexto.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return false
        return intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
    }
}
