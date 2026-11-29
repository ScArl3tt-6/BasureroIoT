package com.example.basureroiot.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.basureroiot.bluetooth.ConexionBasurero
import com.example.basureroiot.bluetooth.EstadoConexion
import com.example.basureroiot.data.Energia
import com.example.basureroiot.data.Evento
import com.example.basureroiot.data.Repositorio
import com.example.basureroiot.data.Sesion
import com.example.basureroiot.data.rememberHayInternet
import kotlinx.coroutines.delay

// Panel en vivo: muestra lo que manda el basurero, permite enviarle órdenes, avisa si no hay internet
// (los datos quedan guardados en el celular y se suben solos) y muestra cuánta batería gasta la app.
@Composable
fun PantallaPanel(onVerHistorial: () -> Unit, onCerrarSesion: () -> Unit) {
    val c = ConexionBasurero
    val contexto = LocalContext.current
    val internet = rememberHayInternet()
    var eventos by remember { mutableStateOf(emptyList<Evento>()) }
    var sinSubir by remember { mutableStateOf(false) }

    // Batería: se anota el porcentaje y la hora al abrir el panel, y se revisa cada 30 segundos.
    val bateriaInicio = remember { Energia.nivel(contexto) }
    val horaInicio = remember { System.currentTimeMillis() }
    var bateriaAhora by remember { mutableStateOf(bateriaInicio) }
    var minutos by remember { mutableStateOf(0L) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            bateriaAhora = Energia.nivel(contexto)
            minutos = (System.currentTimeMillis() - horaInicio) / 60_000
        }
    }

    // Se queda escuchando Firebase mientras el panel está en pantalla.
    DisposableEffect(Unit) {
        val uid = Sesion.uid
        val escucha = if (uid != null) {
            Repositorio.escucharEventos(uid) { lista, pendientes ->
                eventos = lista
                sinSubir = pendientes
            }
        } else null
        onDispose { escucha?.remove() }
    }
    val pendientes = eventos.count { it.pendiente }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(text = "Panel en vivo", style = MaterialTheme.typography.headlineMedium)
        Text(text = "Cuenta: " + Sesion.correo)
        Text(text = "Conexión con el basurero: " + c.textoEstado())

        // Sin internet la app sigue funcionando por Bluetooth: solo cambia dónde se guardan los datos.
        if (!internet) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(text = "📴 Sin internet", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "El Bluetooth sigue funcionando. Los datos se guardan en el celular (" + pendientes +
                                " pendientes) y se suben solos cuando vuelva el internet.",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }

        // Si se perdió la conexión con el basurero, se ofrece reconectar a mano
        // (además de la reconexión automática).
        if (c.estado !is EstadoConexion.Conectado && !c.reconectando && c.hayDireccion()) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(text = "Sin conexión con el basurero", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "El basurero sigue abriendo la tapa solo, con su sensor, y cuenta los usos. La app no puede darle órdenes hasta reconectar; al volver recupera los usos que se perdió.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Button(onClick = { c.reconectarAhora() }) {
                        Text("Reconectar ahora")
                    }
                }
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(text = "Tapa", style = MaterialTheme.typography.labelLarge)
                Text(text = c.tapa, style = MaterialTheme.typography.headlineSmall)
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(text = "Usos", style = MaterialTheme.typography.labelLarge)
                Text(text = c.usos.toString(), style = MaterialTheme.typography.displayMedium)
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp)) {
                if (c.nivel < 0) {
                    Text(text = "Nivel de llenado: sin dato", style = MaterialTheme.typography.labelLarge)
                } else {
                    Text(text = "Nivel de llenado: " + c.nivel + " %", style = MaterialTheme.typography.labelLarge)
                    Spacer(modifier = Modifier.height(8.dp))
                    LinearProgressIndicator(
                        progress = { c.nivel / 100f },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        if (c.alerta) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
            ) {
                Text(
                    text = "⚠ Basurero casi lleno",
                    modifier = Modifier.padding(16.dp),
                    style = MaterialTheme.typography.titleMedium
                )
            }
        }

        // Cada botón envía una orden firmada al Arduino (por Bluetooth).
        Button(onClick = { c.abrirTapa() }, modifier = Modifier.fillMaxWidth()) {
            Text("Abrir tapa")
        }
        OutlinedButton(onClick = { c.reiniciarContador() }, modifier = Modifier.fillMaxWidth()) {
            Text("Reiniciar contador")
        }
        // Pide al basurero que informe AHORA sus usos y su nivel (vuelve a medir el nivel).
        OutlinedButton(onClick = { c.enviar("S") }, modifier = Modifier.fillMaxWidth()) {
            Text("Actualizar datos")
        }
        Text(
            text = "Última actualización: " + (if (c.ultimaActualizacion.isEmpty()) "-" else c.ultimaActualizacion),
            style = MaterialTheme.typography.bodySmall
        )

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(text = "Seguridad de la comunicación", style = MaterialTheme.typography.labelLarge)
                Text(text = "Mensajes firmados (HMAC-SHA256). Descartados por firma inválida: " + c.descartados, style = MaterialTheme.typography.bodySmall)
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(text = "Batería del celular", style = MaterialTheme.typography.labelLarge)
                if (bateriaAhora < 0) {
                    Text(text = "No se pudo leer la batería", style = MaterialTheme.typography.bodySmall)
                } else {
                    Text(
                        text = "Ahora: " + bateriaAhora + " %  (al abrir el panel: " + bateriaInicio + " %)",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    val bajo = bateriaInicio - bateriaAhora
                    Text(
                        text = "Bajó " + bajo + " % en " + minutos + " min" +
                                (if (Energia.cargando(contexto)) " (el celular está cargando: no sirve para medir)" else ""),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(text = "Últimos eventos (Firebase)", style = MaterialTheme.typography.labelLarge)
                Text(
                    text = if (sinSubir) "⏳ " + pendientes + " esperando internet para subir"
                    else "✔ Todo sincronizado con Firebase",
                    style = MaterialTheme.typography.bodySmall
                )
                if (eventos.isEmpty()) {
                    Text(text = "Todavía no hay eventos", style = MaterialTheme.typography.bodySmall)
                }
                eventos.take(5).forEach { e ->
                    Text(
                        text = (if (e.pendiente) "⏳ " else "") + e.fechaLocal.takeLast(8) + "  " + e.descripcion(),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }

        OutlinedButton(onClick = onVerHistorial, modifier = Modifier.fillMaxWidth()) {
            Text("Ver historial")
        }

        Text(text = "Último mensaje: " + c.ultimoMensaje, style = MaterialTheme.typography.bodySmall)

        TextButton(onClick = {
            // Se anota la batería de este momento para que el administrador la vea en Firebase.
            val nivel = Energia.nivel(contexto)
            if (nivel >= 0) Repositorio.evento("BATERIA", nivel)
            c.desconectar()
            onCerrarSesion()
        }) {
            Text("Cerrar sesión")
        }
    }
}
