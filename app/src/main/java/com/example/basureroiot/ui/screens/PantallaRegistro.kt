package com.example.basureroiot.ui.screens

import android.util.Patterns
import android.widget.Toast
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

// Pantalla de registro: valida los datos y crea la cuenta en Firebase Authentication.
// Firebase guarda la contraseña cifrada (nosotros nunca la guardamos).
// Toda cuenta creada aquí es de tipo "cliente".
@Composable
fun PantallaRegistro(onVolver: () -> Unit) {
    val contexto = LocalContext.current

    var correo by rememberSaveable { mutableStateOf("") }
    var clave by remember { mutableStateOf("") }
    var repetir by remember { mutableStateOf("") }
    var mensaje by rememberSaveable { mutableStateOf("") }
    var cargando by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(text = "Crear cuenta", style = MaterialTheme.typography.headlineMedium)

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
            label = { Text("Contraseña (8 o más caracteres)") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation()
        )
        Spacer(modifier = Modifier.height(8.dp))
        OutlinedTextField(
            value = repetir,
            onValueChange = { repetir = it },
            label = { Text("Repetir contraseña") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation()
        )

        Spacer(modifier = Modifier.height(8.dp))

        if (mensaje.isNotEmpty()) {
            Text(text = mensaje, color = MaterialTheme.colorScheme.error)
            Spacer(modifier = Modifier.height(8.dp))
        }

        Button(
            enabled = !cargando,
            onClick = {
                val mail = correo.trim()
                // when sin argumento: se revisa cada condición en orden
                when {
                    !Patterns.EMAIL_ADDRESS.matcher(mail).matches() -> {
                        mensaje = "Escribe un correo válido"
                    }
                    clave.length < 8 -> {
                        mensaje = "La contraseña debe tener al menos 8 caracteres"
                    }
                    clave != repetir -> {
                        mensaje = "Las contraseñas no coinciden"
                    }
                    else -> {
                        cargando = true
                        mensaje = ""
                        Repositorio.registrar(mail, clave) { error ->
                            cargando = false
                            if (error == null) {
                                Toast.makeText(contexto, "Cuenta creada. Ya puedes iniciar sesión", Toast.LENGTH_LONG).show()
                                onVolver()
                            } else {
                                mensaje = error
                            }
                        }
                    }
                }
            }
        ) {
            Text(if (cargando) "Creando..." else "Registrar")
        }

        TextButton(onClick = onVolver) {
            Text("Volver al login")
        }
    }
}
