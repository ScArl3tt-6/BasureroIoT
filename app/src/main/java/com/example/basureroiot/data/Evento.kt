package com.example.basureroiot.data

// data class: un dato guardado en Firestore (la base de datos en la nube).
// tipo: LOGIN, REGISTRO, BT_CONECTADO, BT_PERDIDO, USO, NIVEL, ALERTA, VACIADO, ABRIR_APP...
// pendiente = true significa que se guardó en el celular y todavía no llega a Firebase (sin internet).
data class Evento(
    val id: String,
    val tipo: String,
    val valor: Int,
    val fechaLocal: String,
    val pendiente: Boolean
) {
    // Texto fácil de leer para mostrar al usuario.
    fun descripcion(): String {
        return when (tipo) {
            "LOGIN" -> "Inicio de sesión"
            "LOGOUT" -> "Cierre de sesión"
            "REGISTRO" -> "Cuenta creada"
            "BT_CONECTADO" -> "Conectado al basurero"
            "BT_PERDIDO" -> "Se perdió la conexión con el basurero"
            "USO" -> "Uso número " + valor
            "NIVEL" -> "Nivel de llenado: " + valor + " %"
            "ALERTA" -> "Alerta: basurero casi lleno"
            "VACIADO" -> "Vaciado registrado"
            "ABRIR_APP" -> "Tapa abierta desde la app"
            "REINICIO" -> "Contador reiniciado desde la app"
            "BATERIA" -> "Batería del celular: " + valor + " %"
            else -> tipo + ": " + valor
        }
    }
}
