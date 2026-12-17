package com.example.basureroiot.data

import android.os.Handler
import android.os.Looper
import com.google.android.gms.tasks.Task
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.MetadataChanges
import java.text.SimpleDateFormat
import java.security.MessageDigest
import java.util.Date
import java.util.Locale

// Resultado de intentar iniciar sesión.
sealed class ResultadoLogin {
    object Ok : ResultadoLogin()
    object Credenciales : ResultadoLogin()      // correo o contraseña incorrectos
    object SinInternet : ResultadoLogin()
    object EsAdministrador : ResultadoLogin()   // la cuenta de administrador no se usa en la app
    class Otro(val mensaje: String) : ResultadoLogin()
}

// Toda la conversación con Firebase está en este archivo:
//  - Firebase Authentication: cuentas (correo y contraseña; Firebase guarda la contraseña cifrada).
//  - Cloud Firestore: base de datos en la nube. Si no hay internet, guarda en el celular
//    y sincroniza solo cuando vuelve la conexión.
object Repositorio {

    private val auth = FirebaseAuth.getInstance()
    private val bd = FirebaseFirestore.getInstance()

    // ---------- Cuentas ----------

    fun registrar(correo: String, clave: String, alTerminar: (String?) -> Unit) {
        auth.createUserWithEmailAndPassword(correo, clave)
            .addOnSuccessListener { res ->
                val uid = res.user?.uid
                if (uid == null) {
                    alTerminar("No se pudo crear la cuenta")
                    return@addOnSuccessListener
                }
                // El perfil siempre se crea con rol "cliente" (las reglas de Firestore no permiten otro).
                val perfil = hashMapOf(
                    "correo" to correo,
                    "rol" to "cliente",
                    "creado" to FieldValue.serverTimestamp()
                )
                bd.collection("usuarios").document(uid).set(perfil)
                    .addOnSuccessListener {
                        // Se anota el registro y recién después se cierra la sesión automática.
                        crearEvento(uid, correo, "REGISTRO", 0).addOnCompleteListener {
                            auth.signOut()
                            alTerminar(null)
                        }
                    }
                    .addOnFailureListener {
                        auth.signOut()
                        alTerminar("No se pudo guardar el perfil")
                    }
            }
            .addOnFailureListener { e ->
                alTerminar(
                    when (e) {
                        is FirebaseNetworkException -> "Sin internet. Conéctate para crear la cuenta"
                        is com.google.firebase.auth.FirebaseAuthUserCollisionException -> "Ese correo ya tiene una cuenta"
                        else -> "No se pudo crear la cuenta"
                    }
                )
            }
    }

    fun iniciarSesion(correo: String, clave: String, alTerminar: (ResultadoLogin) -> Unit) {
        auth.signInWithEmailAndPassword(correo, clave)
            .addOnSuccessListener { res ->
                val uid = res.user?.uid
                if (uid == null) {
                    alTerminar(ResultadoLogin.Otro("No se pudo iniciar sesión"))
                    return@addOnSuccessListener
                }
                // Se lee el perfil para saber el rol (cliente o admin).
                bd.collection("usuarios").document(uid).get()
                    .addOnSuccessListener { doc ->
                        val rol = doc.getString("rol") ?: ""
                        when {
                            !doc.exists() || rol.isEmpty() -> {
                                auth.signOut()
                                alTerminar(ResultadoLogin.Otro("La cuenta no tiene perfil. Avisa al administrador"))
                            }
                            rol == "admin" -> {
                                auth.signOut()
                                alTerminar(ResultadoLogin.EsAdministrador)
                            }
                            else -> {
                                Sesion.iniciar(uid, correo, rol)
                                evento("LOGIN", 0)
                                alTerminar(ResultadoLogin.Ok)
                            }
                        }
                    }
                    .addOnFailureListener {
                        auth.signOut()
                        alTerminar(ResultadoLogin.Otro("No se pudo leer el perfil"))
                    }
            }
            .addOnFailureListener { e ->
                alTerminar(
                    if (e is FirebaseNetworkException) ResultadoLogin.SinInternet
                    else ResultadoLogin.Credenciales
                )
            }
    }

    // Anota el cierre de sesión y luego cierra la cuenta (máximo 2 segundos de espera).
    fun cerrarSesion() {
        val uid = Sesion.uid
        var cerrado = false
        val cerrar = {
            if (!cerrado) {
                cerrado = true
                auth.signOut()
                Sesion.cerrar()
            }
        }
        if (uid == null) {
            cerrar()
            return
        }
        crearEvento(uid, Sesion.correo, "LOGOUT", 0).addOnCompleteListener { cerrar() }
        Handler(Looper.getMainLooper()).postDelayed({ cerrar() }, 2000)
    }



    // ---------- Sesión guardada (para trabajar sin internet) ----------

    // Firebase recuerda la cuenta en el celular mientras no se cierre la sesión.
    // Devuelve el correo de esa cuenta, o null si no hay sesión guardada.
    fun correoGuardado(): String? {
        return auth.currentUser?.email
    }

    // Entra con la sesión guardada, SIN pedir la contraseña ni internet.
    // Si hay internet, antes revisa que la cuenta no esté bloqueada.
    fun reanudarSesion(alTerminar: (ResultadoLogin) -> Unit) {
        val usuario = auth.currentUser
        val correo = usuario?.email
        if (usuario == null || correo == null) {
            alTerminar(ResultadoLogin.Otro("No hay una sesión guardada"))
            return
        }
        consultarBloqueo(correo) { bloqueada ->
            if (bloqueada) {
                auth.signOut()
                alTerminar(ResultadoLogin.Otro("Tu cuenta está bloqueada. Solo el administrador puede restablecerla."))
            } else {
                bd.collection("usuarios").document(usuario.uid).get()
                    .addOnSuccessListener { doc ->
                        val rol = doc.getString("rol") ?: ""
                        when {
                            rol.isEmpty() -> {
                                alTerminar(ResultadoLogin.Otro("No se pudo leer el perfil. Inicia sesión con internet una vez"))
                            }
                            rol == "admin" -> {
                                auth.signOut()
                                alTerminar(ResultadoLogin.EsAdministrador)
                            }
                            else -> {
                                Sesion.iniciar(usuario.uid, correo, rol)
                                evento("LOGIN", 0)
                                alTerminar(ResultadoLogin.Ok)
                            }
                        }
                    }
                    .addOnFailureListener {
                        alTerminar(ResultadoLogin.Otro("No se pudo leer el perfil. Inicia sesión con internet una vez"))
                    }
            }
        }
    }

    // ---------- Bloqueo de cuentas (solo el administrador puede quitarlo) ----------

    // El id del documento es una huella SHA-256 del correo (no se ve el correo).
    private fun idBloqueo(correo: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(correo.trim().lowercase().toByteArray())
            .joinToString("") { "%02x".format(it) }

    // Pregunta a Firebase si esa cuenta está bloqueada. Si no hay internet responde false:
    // en ese caso el login igualmente falla con el aviso "Sin internet".
    fun consultarBloqueo(correo: String, alTerminar: (Boolean) -> Unit) {
        bd.collection("bloqueos").document(idBloqueo(correo)).get()
            .addOnSuccessListener { doc -> alTerminar(doc.exists()) }
            .addOnFailureListener { alTerminar(false) }
    }

    // Se llama al llegar al máximo de intentos. Para desbloquear, el administrador borra este
    // documento en Firebase Console (Firestore > bloqueos).
    fun bloquearCuenta(correo: String) {
        val datos = hashMapOf(
            "correo" to correo.trim().lowercase(),
            "fecha" to FieldValue.serverTimestamp()
        )
        bd.collection("bloqueos").document(idBloqueo(correo)).set(datos)
    }

    // ---------- Eventos (lo que pasa en la app) ----------

    private fun crearEvento(uid: String, correo: String, tipo: String, valor: Int): Task<DocumentReference> {
        val datos = hashMapOf(
            "uid" to uid,
            "correo" to correo,
            "tipo" to tipo,
            "valor" to valor,
            "fecha" to FieldValue.serverTimestamp(),   // hora oficial del servidor
            "fechaLocal" to ahora()                    // hora del celular (se ve aunque no haya internet)
        )
        return bd.collection("eventos").add(datos)
    }

    // Guarda un evento del usuario que tiene la sesión iniciada.
    // Sin internet NO se pierde: Firestore lo guarda en el celular y lo sube solo al volver la conexión.
    fun evento(tipo: String, valor: Int) {
        val uid = Sesion.uid ?: return
        crearEvento(uid, Sesion.correo, tipo, valor)
    }

    // Se llama cuando falla una contraseña. Así el administrador ve los intentos fallidos.
    fun intentoFallido(correo: String, numero: Int) {
        val datos = hashMapOf(
            "correo" to idBloqueo(correo),   // huella SHA-256, ya no se guarda el correo en claro
            "intento" to numero,
            "fecha" to FieldValue.serverTimestamp()
        )
        bd.collection("intentosFallidos").add(datos)
    }

    // Escucha en vivo los eventos del usuario. Cada vez que algo cambia, llama a alCambiar
    // con la lista (la más nueva primero) y un aviso de si quedan datos sin subir.
    fun escucharEventos(uid: String, alCambiar: (List<Evento>, Boolean) -> Unit): ListenerRegistration {
        return bd.collection("eventos").whereEqualTo("uid", uid)
            .addSnapshotListener(MetadataChanges.INCLUDE) { snap, _ ->
                if (snap == null) return@addSnapshotListener
                val lista = snap.documents.map { d ->
                    Evento(
                        id = d.id,
                        tipo = d.getString("tipo") ?: "",
                        valor = d.getLong("valor")?.toInt() ?: 0,
                        fechaLocal = d.getString("fechaLocal") ?: "",
                        pendiente = d.metadata.hasPendingWrites()
                    )
                }.sortedByDescending { it.fechaLocal }
                alCambiar(lista, snap.metadata.hasPendingWrites())
            }
    }

    private fun ahora(): String {
        return SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date())
    }
}
