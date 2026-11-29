package com.example.basureroiot.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.basureroiot.data.Repositorio
import com.example.basureroiot.data.ResultadoLogin
import com.example.basureroiot.seguridad.Intentos

private const val MENSAJE_BLOQUEO =
    "Ya alcanzaste el límite de intentos. Tu cuenta quedó bloqueada: solo el administrador puede restablecerla."

// Pantalla de login con Firebase Authentication y bloqueo por intentos:
// después de 3 contraseñas incorrectas seguidas, la cuenta queda bloqueada y aparece
// "Ya alcanzaste el límite de intentos". Solo el administrador puede restablecerla.
@Composable
fun PantallaLogin(
    onIngresar: () -> Unit,
    onCrearCuenta: () -> Unit
) {
    val contexto = LocalContext.current

    var correo by rememberSaveable { mutableStateOf("") }
    // La contraseña usa remember a propósito: no queremos que quede guardada en el estado de la app.
    var clave by remember { mutableStateOf("") }
    var error by rememberSaveable { mutableStateOf("") }
    var cargando by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(text = "Basurero IoT", style = MaterialTheme.typography.headlineMedium)
        Text(text = "Monitoreo en vivo", style = MaterialTheme.typography.titleMedium)

        Spacer(modifier = Modifier.height(24.dp))

        OutlinedTextField(
            value = correo,
            onValueChange = { correo = it },
            label = { Text("Correo") },
            singleLine = true
        )

        Spacer(modifier = Modifier.height(8.dp))

        OutlinedTextField(
            value = clave,
            onValueChange = { clave = it },
            label = { Text("Contraseña") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation()
        )

        Spacer(modifier = Modifier.height(8.dp))

        if (error.isNotEmpty()) {
            Text(text = error, color = MaterialTheme.colorScheme.error)
            Spacer(modifier = Modifier.height(8.dp))
        }

        Button(
            enabled = !cargando,
            onClick = {
                val mail = correo.trim()
                if (mail.isBlank() || clave.isBlank()) {
                    error = "Completa correo y contraseña"
                } else {
                    cargando = true
                    error = ""
                    // 1) Se pregunta a Firebase si la cuenta está bloqueada (no se revisa nada más, ni con la contraseña correcta).
                    Repositorio.consultarBloqueo(mail) { bloqueada ->
                        if (bloqueada) {
                            cargando = false
                            error = MENSAJE_BLOQUEO
                            clave = ""
                        } else {
                            // 2) Si no está bloqueada, Firebase valida el correo y la contraseña.
                            Repositorio.iniciarSesion(mail, clave) { resultado ->
                                cargando = false
                                when (resultado) {
                                    is ResultadoLogin.Ok -> {
                                        Intentos.reiniciar(contexto, mail)
                                        clave = ""
                                        onIngresar()
                                    }
                                    is ResultadoLogin.Credenciales -> {
                                        val quedan = Intentos.registrarFallo(contexto, mail)
                                        Repositorio.intentoFallido(mail, Intentos.MAXIMO - quedan)
                                        if (quedan == 0) {
                                            // Llegó al máximo: la cuenta queda bloqueada en Firebase.
                                            Repositorio.bloquearCuenta(mail)
                                            error = MENSAJE_BLOQUEO
                                        } else {
                                            // Mensaje igual para correo o contraseña incorrectos (no se da pistas)
                                            error = "Correo o contraseña incorrectos. Te quedan " + quedan + " intentos."
                                        }
                                        clave = ""
                                    }
                                    is ResultadoLogin.SinInternet -> {
                                        error = "Sin internet. Conéctate a Wi-Fi o datos para iniciar sesión."
                                    }
                                    is ResultadoLogin.EsAdministrador -> {
                                        error = "Las cuentas de administrador se usan desde el computador (Firebase), no desde la app."
                                        clave = ""
                                    }
                                    is ResultadoLogin.Otro -> {
                                        error = resultado.mensaje
                                    }
                                }
                            }
                        }
                    }
                }
            }
        ) {
            Text(if (cargando) "Ingresando..." else "Ingresar")
        }

        // Si la sesión quedó abierta en el celular, se puede continuar SIN internet y sin escribir la contraseña.
        val guardado = remember { Repositorio.correoGuardado() }
        if (guardado != null) {
            OutlinedButton(
                enabled = !cargando,
                onClick = {
                    cargando = true
                    error = ""
                    Repositorio.reanudarSesion { resultado ->
                        cargando = false
                        when (resultado) {
                            is ResultadoLogin.Ok -> onIngresar()
                            is ResultadoLogin.EsAdministrador -> {
                                error = "Las cuentas de administrador se usan desde el computador (Firebase), no desde la app."
                            }
                            is ResultadoLogin.Otro -> error = resultado.mensaje
                            else -> error = "No se pudo continuar la sesión"
                        }
                    }
                }
            ) {
                Text("Continuar como " + guardado)
            }
        }

        TextButton(onClick = onCrearCuenta) {
            Text("¿No tienes cuenta? Crear cuenta")
        }
    }
}
