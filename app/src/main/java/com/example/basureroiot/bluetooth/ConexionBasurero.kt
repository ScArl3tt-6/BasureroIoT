package com.example.basureroiot.bluetooth

import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.example.basureroiot.data.Repositorio
import com.example.basureroiot.seguridad.Seguridad
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// "object" = existe UNA sola copia para toda la app. Así todas las pantallas ven
// la misma conexión y los mismos datos. Cuando un valor cambia, la pantalla se actualiza sola.
// Novedades de esta versión:
//  - ya no existe el simulador: solo se conecta al basurero real por Bluetooth;
//  - si se pierde la conexión, la app intenta reconectar sola (hasta 5 veces);
//  - lo que llega del basurero se guarda en Firebase (con respaldo en el celular si no hay internet);
//  - los mensajes van firmados (HMAC): se descartan los que no tienen firma válida, y cada orden
//    se envía con un RETO de un solo uso que da el Arduino (nadie puede copiar y repetir una orden).
object ConexionBasurero {

    private const val MAX_REINTENTOS = 5

    var estado by mutableStateOf<EstadoConexion>(EstadoConexion.Desconectado)
        private set
    var reconectando by mutableStateOf(false)
        private set
    var intentoActual by mutableStateOf(0)
        private set
    var tapa by mutableStateOf("SIN DATO")
        private set
    var usos by mutableStateOf(0)
        private set
    var nivel by mutableStateOf(-1)          // -1 = todavía no hay dato
        private set
    var alerta by mutableStateOf(false)
        private set
    var ultimoMensaje by mutableStateOf("")
        private set
    var ultimaActualizacion by mutableStateOf("")   // hora del último dato recibido
        private set
    var descartados by mutableStateOf(0)    // mensajes recibidos con firma inválida (ignorados)
        private set

    // Lista de lo que ha llegado en esta sesión (hora + mensaje).
    val registros = mutableStateListOf<String>()

    private var dispositivo: DispositivoBasurero? = null
    private var generacion = 0              // sirve para ignorar avisos de una conexión vieja
    private var ultimaDireccion: String? = null
    private var quiereConexion = false      // true mientras el usuario quiere estar conectado
    private var usosConocido = false        // el primer dato de usos solo se toma como referencia
    private val principal = Handler(Looper.getMainLooper())
    private val cola = ArrayDeque<String>()     // órdenes esperando su RETO
    private var esperandoReto = false
    private val vencimientoReto = Runnable {
        if (esperandoReto) {
            esperandoReto = false
            cola.clear()
            ultimoMensaje = "El basurero no respondió. Reintenta."
        }
    }

    // Abre la conexión con el basurero (la dirección del HC-05 ya emparejado).
    fun conectar(direccion: String) {
        quiereConexion = true
        ultimaDireccion = direccion
        intentoActual = 0
        reconectando = false
        abrir(direccion)
    }

    // Botón "Reconectar ahora": vuelve a intentar con la última dirección usada.
    fun reconectarAhora() {
        val direccion = ultimaDireccion ?: return
        conectar(direccion)
    }

    fun hayDireccion(): Boolean = ultimaDireccion != null

    private fun abrir(direccion: String) {
        generacion++
        dispositivo?.desconectar()
        val miGeneracion = generacion
        val alEstado: (EstadoConexion) -> Unit = { if (miGeneracion == generacion) cambiarEstado(it) }
        val alLinea: (String) -> Unit = { if (miGeneracion == generacion) procesar(it) }
        val nuevo = BasureroBt(alEstado, alLinea)
        dispositivo = nuevo
        nuevo.conectar(direccion)
    }

    // El usuario se desconecta a propósito (por ejemplo, al cerrar sesión): no se reconecta.
    fun desconectar() {
        quiereConexion = false
        reconectando = false
        intentoActual = 0
        principal.removeCallbacksAndMessages(null)
        cola.clear()
        esperandoReto = false
        generacion++
        dispositivo?.desconectar()
        dispositivo = null
        estado = EstadoConexion.Desconectado
        // Se borran los datos en pantalla para que el próximo usuario no vea los del anterior.
        tapa = "SIN DATO"
        usos = 0
        nivel = -1
        alerta = false
        ultimoMensaje = ""
        ultimaActualizacion = ""
        descartados = 0
        usosConocido = false
        registros.clear()
    }

    // accion: "A" = abrir tapa, "R" = reiniciar contador, "S" = pedir estado.
    // Las órdenes no salen sueltas: primero se pide un RETO al Arduino (HOLA) y, cuando llega,
    // se envía la orden firmada con ese RETO.
    fun enviar(accion: String) {
        if (dispositivo == null || estado !is EstadoConexion.Conectado) return
        cola.addLast(accion)
        pedirReto()
    }

    private fun pedirReto() {
        if (esperandoReto) return
        esperandoReto = true
        dispositivo?.enviar("HOLA")
        principal.removeCallbacks(vencimientoReto)
        principal.postDelayed(vencimientoReto, 3000)
    }

    // Llegó un RETO: se envía la primera orden de la cola, firmada.
    private fun responderReto(reto: String) {
        principal.removeCallbacks(vencimientoReto)
        esperandoReto = false
        val accion = cola.removeFirstOrNull() ?: return
        if (reto.length != 8) return
        dispositivo?.enviar(Seguridad.firmar(accion + ":" + reto))
        if (cola.isNotEmpty()) pedirReto()
    }

    fun abrirTapa() {
        enviar("A")
        Repositorio.evento("ABRIR_APP", 0)
    }

    fun reiniciarContador() {
        enviar("R")
        Repositorio.evento("REINICIO", 0)
    }

    // Marca un vaciado: guarda el registro y reinicia el contador del Arduino.
    fun marcarVaciado() {
        enviar("R")
        guardar("VACIADO")
        Repositorio.evento("VACIADO", 0)
    }

    fun textoEstado(): String {
        if (reconectando) return "Reconectando (intento " + intentoActual + " de " + MAX_REINTENTOS + ")..."
        return when (val e = estado) {
            is EstadoConexion.Desconectado -> "Desconectado"
            is EstadoConexion.Conectando -> "Conectando..."
            is EstadoConexion.Conectado -> "Conectado"
            is EstadoConexion.Error -> "Error: " + e.mensaje
        }
    }

    private fun cambiarEstado(nuevo: EstadoConexion) {
        val habiaConexion = estado is EstadoConexion.Conectado
        estado = nuevo
        when (nuevo) {
            is EstadoConexion.Conectado -> {
                reconectando = false
                intentoActual = 0
                Repositorio.evento("BT_CONECTADO", 0)
                enviar("S")   // al conectar, pide usos y nivel
            }
            is EstadoConexion.Error -> {
                if (habiaConexion) Repositorio.evento("BT_PERDIDO", 0)
                if (quiereConexion) programarReintento()
            }
            else -> {}
        }
    }

    // Reconexión automática: espera un poco más cada vez (3, 6, 9, 12 y 15 segundos).
    private fun programarReintento() {
        val direccion = ultimaDireccion ?: return
        if (intentoActual >= MAX_REINTENTOS) {
            reconectando = false   // se rindió: queda el error y el botón "Reconectar ahora"
            return
        }
        intentoActual++
        reconectando = true
        val miGeneracion = generacion
        principal.postDelayed({
            if (quiereConexion && miGeneracion == generacion) abrir(direccion)
        }, 3000L * intentoActual)
    }

    // Interpreta cada mensaje que llega del Arduino.
    // Se validan la firma, el largo y los rangos: lo raro se ignora.
    private fun procesar(cruda: String) {
        // 1) Se comprueba la firma. Sin firma válida, el mensaje se descarta.
        val linea = if (cruda.length > 60) null else Seguridad.verificar(cruda)
        if (linea == null) {
            descartados++
            guardar("DESCARTADO (firma inválida)")
            return
        }
        // 2) Si es un RETO, se responde la orden que estaba esperando.
        if (linea.startsWith("RETO:")) {
            responderReto(linea.removePrefix("RETO:"))
            return
        }
        ultimoMensaje = linea
        ultimaActualizacion = horaActual()
        when {
            linea.startsWith("ESTADO:") -> tapa = linea.removePrefix("ESTADO:")
            linea.startsWith("USOS:") -> {
                val nuevo = linea.removePrefix("USOS:").toIntOrNull()
                if (nuevo != null && nuevo >= 0) {
                    // Si el contador subió (y ya teníamos un dato de referencia), hubo usos nuevos.
                    // Si la conexión estuvo caída, el Arduino siguió contando: aquí se recuperan los usos
                    // que ocurrieron sin conexión (máximo 50) y se guardan uno por uno.
                    if (usosConocido && nuevo > usos) {
                        for (n in (usos + 1)..minOf(nuevo, usos + 50)) Repositorio.evento("USO", n)
                    }
                    usos = nuevo
                    usosConocido = true
                }
            }
            linea.startsWith("NIVEL:") -> {
                val nuevoNivel = linea.removePrefix("NIVEL:").toIntOrNull()
                if (nuevoNivel != null && nuevoNivel in 0..100) {
                    // Solo se guarda si el nivel cambió (así no se repite el mismo valor)
                    if (nuevoNivel != nivel) Repositorio.evento("NIVEL", nuevoNivel)
                    nivel = nuevoNivel
                    val llenoAhora = nuevoNivel >= 80
                    if (llenoAhora && !alerta) Repositorio.evento("ALERTA", 1)
                    alerta = llenoAhora
                }
            }
            linea.startsWith("ALERTA:LLENO") -> alerta = true
        }
        guardar(linea)
    }

    private fun horaActual(): String {
        return SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
    }

    private fun guardar(linea: String) {
        registros.add(horaActual() + "  " + linea)
        if (registros.size > 100) registros.removeAt(0)
    }
}
