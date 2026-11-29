package com.example.basureroiot.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.basureroiot.data.Evento
import com.example.basureroiot.data.Repositorio
import com.example.basureroiot.data.Sesion

// Historial: lee de Firebase (Firestore) los usos por día y los últimos eventos.
// Se actualiza en vivo. Si no hay internet, muestra también lo que está esperando para subir (⏳).
@Composable
fun PantallaHistorial(onVolver: () -> Unit) {
    var eventos by remember { mutableStateOf(emptyList<Evento>()) }
    var sinSubir by remember { mutableStateOf(false) }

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

    // Usos por día: se cuentan los eventos de tipo USO agrupados por la fecha (los primeros 10 caracteres).
    val usosPorDia = eventos
        .filter { it.tipo == "USO" }
        .groupingBy { it.fechaLocal.take(10) }
        .eachCount()
        .toList()
        .sortedByDescending { it.first }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp)
    ) {
        Text(text = "Historial", style = MaterialTheme.typography.headlineMedium)
        Text(text = "Datos guardados en Firebase (Firestore)", style = MaterialTheme.typography.bodyMedium)
        Text(
            text = if (sinSubir) "⏳ Hay datos esperando internet para subir" else "✔ Todo sincronizado",
            style = MaterialTheme.typography.bodySmall
        )

        Spacer(modifier = Modifier.height(12.dp))

        Text(text = "Usos por día", style = MaterialTheme.typography.titleMedium)
        if (usosPorDia.isEmpty()) {
            Text("Todavía no hay usos registrados")
        }
        usosPorDia.forEach { (dia, cantidad) ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(text = dia)
                Text(text = cantidad.toString())
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        Text(text = "Eventos", style = MaterialTheme.typography.titleMedium)
        // LazyColumn: lista que se desplaza y solo dibuja lo que se ve en pantalla.
        LazyColumn(modifier = Modifier.weight(1f)) {
            items(eventos.take(50)) { e ->
                Text(
                    text = (if (e.pendiente) "⏳ " else "") + e.fechaLocal + "  " + e.descripcion(),
                    modifier = Modifier.padding(vertical = 4.dp)
                )
                HorizontalDivider()
            }
        }

        Button(onClick = onVolver, modifier = Modifier.fillMaxWidth()) {
            Text("Volver al panel")
        }
    }
}
