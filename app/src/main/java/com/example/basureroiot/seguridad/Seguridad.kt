package com.example.basureroiot.seguridad

import java.security.MessageDigest
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

// Firma de mensajes entre la app y el Arduino (HMAC-SHA256).
// - Cada mensaje del Arduino llega como  TEXTO*firma. Si el texto cambió en el camino, la firma no coincide
//   y el mensaje se descarta (integridad).
// - Cada orden de la app sale como  ACCION:RETO*firma. Solo quien conoce la CLAVE puede firmarla (autenticidad).
// La CLAVE debe ser IGUAL a la del Arduino (constante CLAVE de basurero_iot.ino).
object Seguridad {

    private const val CLAVE = "Bsr!IoT-26-k3y-Eva3"

    // Los primeros 4 bytes del HMAC-SHA256, escritos como 8 caracteres hexadecimales.
    private fun calcular(texto: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(CLAVE.toByteArray(Charsets.UTF_8), "HmacSHA256"))
        val h = mac.doFinal(texto.toByteArray(Charsets.UTF_8))
        val sb = StringBuilder()
        for (i in 0 until 4) {
            sb.append(String.format("%02x", h[i]))
        }
        return sb.toString()
    }

    // Agrega la firma a un texto: "A:12345678" pasa a "A:12345678*3042a15c".
    fun firmar(texto: String): String {
        return texto + "*" + calcular(texto)
    }

    // Revisa la firma de una línea recibida. Devuelve el texto sin la firma, o null si no es válida.
    fun verificar(linea: String): String? {
        val i = linea.lastIndexOf('*')
        if (i < 0) return null
        val texto = linea.substring(0, i)
        val recibida = linea.substring(i + 1).lowercase()
        val esperada = calcular(texto)
        // isEqual compara siempre completo (no se detiene en el primer error)
        val ok = MessageDigest.isEqual(esperada.toByteArray(), recibida.toByteArray())
        return if (ok) texto else null
    }
}
