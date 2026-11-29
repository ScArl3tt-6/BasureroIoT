package com.example.basureroiot.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext

// ¿El celular tiene internet ahora? (sirve para avisar cuando los datos quedan guardados en el celular)
fun hayInternet(contexto: Context): Boolean {
    val cm = contexto.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    val red = cm.activeNetwork ?: return false
    val capacidades = cm.getNetworkCapabilities(red) ?: return false
    return capacidades.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            capacidades.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
}

// Devuelve true/false y se actualiza solo cuando el internet aparece o desaparece.
@Composable
fun rememberHayInternet(): Boolean {
    val contexto = LocalContext.current
    var hay by remember { mutableStateOf(hayInternet(contexto)) }

    DisposableEffect(Unit) {
        val cm = contexto.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val aviso = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                hay = hayInternet(contexto)
            }

            override fun onCapabilitiesChanged(network: Network, capacidades: NetworkCapabilities) {
                hay = hayInternet(contexto)
            }

            override fun onLost(network: Network) {
                hay = hayInternet(contexto)
            }
        }
        cm.registerDefaultNetworkCallback(aviso)
        onDispose { cm.unregisterNetworkCallback(aviso) }
    }
    return hay
}
