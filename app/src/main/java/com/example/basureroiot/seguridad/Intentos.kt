package com.example.basureroiot.seguridad

import android.content.Context

// Bloqueo por intentos fallidos de contraseña.
// Después de MAXIMO errores seguidos con el mismo correo, la cuenta queda bloqueada MINUTOS_BLOQUEO minutos.
// El contador se guarda en el celular (SharedPreferences), así que no se reinicia al cerrar la app.
object Intentos {
    const val MAXIMO = 3             // para cambiar a 5 intentos, cambia solo este número
    private const val MINUTOS_BLOQUEO = 5

    private fun prefs(c: Context) = c.getSharedPreferences("intentos_login", Context.MODE_PRIVATE)
    private fun clave(correo: String) = correo.trim().lowercase()

    // Minutos que faltan para poder intentar de nuevo (0 = no está bloqueado).
    fun minutosRestantes(c: Context, correo: String): Int {
        val hasta = prefs(c).getLong("hasta_" + clave(correo), 0L)
        val resto = hasta - System.currentTimeMillis()
        return if (resto <= 0) 0 else ((resto + 59_999) / 60_000).toInt()
    }

    // Anota un fallo. Devuelve cuántos intentos quedan (0 = recién se bloqueó).
    fun registrarFallo(c: Context, correo: String): Int {
        val k = clave(correo)
        val p = prefs(c)
        val n = p.getInt("n_" + k, 0) + 1
        return if (n >= MAXIMO) {
            p.edit()
                .putInt("n_" + k, 0)
                .putLong("hasta_" + k, System.currentTimeMillis() + MINUTOS_BLOQUEO * 60_000L)
                .apply()
            0
        } else {
            p.edit().putInt("n_" + k, n).apply()
            MAXIMO - n
        }
    }

    // Cuando entra bien, el contador vuelve a cero.
    fun reiniciar(c: Context, correo: String) {
        val k = clave(correo)
        prefs(c).edit().remove("n_" + k).remove("hasta_" + k).apply()
    }
}
