package com.example.basureroiot.seguridad

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

// Firma de mensajes entre la app y el Arduino (HMAC-SHA256).
// - Cada mensaje del Arduino llega como  TEXTO*firma. Si el texto cambió en el camino, la firma no coincide
//   y el mensaje se descarta (integridad).
// - Cada orden de la app sale como  ACCION:RETO*firma. Solo quien conoce la CLAVE puede firmarla (autenticidad).
//
// CORRECCIÓN: la clave YA NO está escrita en el código ni dentro del APK.
// La persona la escribe una vez en la pantalla "Conectar". La app la guarda CIFRADA (AES-256-GCM) con una
// llave que vive dentro del Android Keystore (esa llave no se puede sacar del celular).
// La CLAVE debe ser IGUAL a la del Arduino (constante CLAVE de basurero_iot.ino).
object Seguridad {

    private const val ALIAS = "basurero_llave_clave"
    private const val PREFS = "seguridad_basurero"
    private const val CAMPO = "clave_cifrada"

    private var contexto: Context? = null
    @Volatile
    private var clave: ByteArray? = null

    // Se llama una vez al abrir la app (MainActivity). Carga la clave guardada, si existe.
    fun iniciar(c: Context) {
        contexto = c.applicationContext
        clave = leerClaveGuardada()
    }

    fun hayClave(): Boolean = clave != null

    // Guarda la clave cifrada. Devuelve true si se pudo.
    fun guardarClave(texto: String): Boolean {
        val c = contexto ?: return false
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, llaveKeystore())
            val cifrado = cipher.iv + cipher.doFinal(texto.toByteArray(Charsets.UTF_8))
            c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(CAMPO, Base64.encodeToString(cifrado, Base64.NO_WRAP))
                .apply()
            clave = texto.toByteArray(Charsets.UTF_8)
            true
        } catch (e: Exception) {
            false
        }
    }

    private fun leerClaveGuardada(): ByteArray? {
        val c = contexto ?: return null
        return try {
            val guardado = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(CAMPO, null)
                ?: return null
            val datos = Base64.decode(guardado, Base64.NO_WRAP)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, llaveKeystore(), GCMParameterSpec(128, datos.copyOfRange(0, 12)))
            cipher.doFinal(datos.copyOfRange(12, datos.size))
        } catch (e: Exception) {
            null
        }
    }

    // Llave AES dentro del Android Keystore. Si no existe, se crea.
    private fun llaveKeystore(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore")
        ks.load(null)
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }

    // Los primeros 4 bytes del HMAC-SHA256, escritos como 8 caracteres hexadecimales.
    // Sin clave guardada devuelve null (no se puede firmar ni verificar).
    private fun calcular(texto: String): String? {
        val k = clave ?: return null
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(k, "HmacSHA256"))
        val h = mac.doFinal(texto.toByteArray(Charsets.UTF_8))
        val sb = StringBuilder()
        for (i in 0 until 4) {
            sb.append(String.format("%02x", h[i]))
        }
        return sb.toString()
    }

    // Agrega la firma a un texto: "A:12345678" pasa a "A:12345678*3042a15c".
    fun firmar(texto: String): String {
        return texto + "*" + (calcular(texto) ?: "00000000")
    }

    // Revisa la firma de una línea recibida. Devuelve el texto sin la firma, o null si no es válida.
    fun verificar(linea: String): String? {
        val i = linea.lastIndexOf('*')
        if (i < 0) return null
        val texto = linea.substring(0, i)
        val recibida = linea.substring(i + 1).lowercase()
        val esperada = calcular(texto) ?: return null
        // isEqual compara siempre completo (no se detiene en el primer error)
        val ok = MessageDigest.isEqual(esperada.toByteArray(), recibida.toByteArray())
        return if (ok) texto else null
    }
}
