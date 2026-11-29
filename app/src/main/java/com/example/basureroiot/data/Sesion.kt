package com.example.basureroiot.data

// object: una sola copia para toda la app. Guarda quién inició sesión (la cuenta de Firebase).
// Si uid es null, nadie ha iniciado sesión.
object Sesion {
    var uid: String? = null
        private set
    var correo: String = ""
        private set
    var rol: String = ""
        private set

    fun iniciar(nuevoUid: String, nuevoCorreo: String, nuevoRol: String) {
        uid = nuevoUid
        correo = nuevoCorreo
        rol = nuevoRol
    }

    fun cerrar() {
        uid = null
        correo = ""
        rol = ""
    }
}
