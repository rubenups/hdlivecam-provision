package com.hdlivecam.provision.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.hdlivecam.provision.ProvisionResult
import com.hdlivecam.provision.ProvisionViewModel
import com.hdlivecam.provision.Screen
import com.hdlivecam.provision.Step
import com.hdlivecam.provision.UiState

@Composable
fun AppScreens(vm: ProvisionViewModel) {
    val state by vm.state.collectAsState()
    val context = LocalContext.current

    // Permiso para conectar a la cámara (WifiNetworkSpecifier necesita NEARBY_WIFI_DEVICES en 33+).
    val connectPerm = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> if (granted) vm.start() else vm.failPermission() }

    // Permiso para el escaneo opcional de redes.
    val scanPerm = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> if (granted) vm.scan2g() }

    fun requestConnect() {
        if (Build.VERSION.SDK_INT >= 33) {
            val p = Manifest.permission.NEARBY_WIFI_DEVICES
            if (ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED) {
                vm.start()
            } else {
                connectPerm.launch(p)
            }
        } else {
            vm.start()
        }
    }

    fun requestScan() {
        val p = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.NEARBY_WIFI_DEVICES
        else Manifest.permission.ACCESS_FINE_LOCATION
        if (ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED) {
            vm.scan2g()
        } else {
            scanPerm.launch(p)
        }
    }

    when (state.screen) {
        Screen.HOME_WIFI -> HomeWifiScreen(state, vm, ::requestScan)
        Screen.CONNECT_CAMERA -> ConnectCameraScreen(vm, ::requestConnect)
        Screen.PROGRESS -> ProgressScreen(state, vm, ::requestConnect)
    }
}

@Composable
private fun HomeWifiScreen(
    state: UiState,
    vm: ProvisionViewModel,
    onScan: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("Tu Wi-Fi", style = MaterialTheme.typography.headlineSmall)
        Text(
            "Escribe el nombre y la contraseña de tu Wi-Fi de casa. La cámara entrará en esta red.",
            style = MaterialTheme.typography.bodyMedium
        )

        Card(
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.secondaryContainer
            )
        ) {
            Text(
                "⚠  Tiene que ser una red de 2,4 GHz. La cámara no ve las redes de 5 GHz.",
                modifier = Modifier.padding(14.dp),
                style = MaterialTheme.typography.bodyMedium
            )
        }

        OutlinedTextField(
            value = state.ssid,
            onValueChange = vm::setSsid,
            label = { Text("Nombre de la red (SSID)") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(
                autoCorrect = false,
                capitalization = KeyboardCapitalization.None
            ),
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = state.password,
            onValueChange = vm::setPassword,
            label = { Text("Contraseña") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Password,
                autoCorrect = false,
                capitalization = KeyboardCapitalization.None
            ),
            visualTransformation = if (state.showPassword) VisualTransformation.None
            else PasswordVisualTransformation(),
            trailingIcon = {
                TextButton(onClick = vm::togglePassword) {
                    Text(if (state.showPassword) "Ocultar" else "Ver")
                }
            },
            modifier = Modifier.fillMaxWidth()
        )

        TextButton(onClick = onScan) { Text("Escanear redes 2,4 GHz cercanas") }
        if (state.scanned.isNotEmpty()) {
            Card {
                Column(Modifier.padding(vertical = 4.dp)) {
                    state.scanned.forEach { s ->
                        TextButton(
                            onClick = { vm.setSsid(s) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(s, modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
            }
        }

        val ssidBytes = state.ssid.trim().toByteArray()
        val passBytes = state.password.toByteArray()
        val ssidOk = ssidBytes.size in 1..32
        val passOk = passBytes.size <= 31

        if (!passOk) {
            Text(
                "La contraseña es demasiado larga (máx. 31 caracteres).",
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall
            )
        }
        if (state.ssid.isNotEmpty() && !ssidOk) {
            Text(
                "El nombre de la red no es válido (1 a 32 caracteres).",
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall
            )
        }

        Spacer(Modifier.height(4.dp))
        Button(
            onClick = { vm.goTo(Screen.CONNECT_CAMERA) },
            enabled = ssidOk && passOk,
            modifier = Modifier.fillMaxWidth()
        ) { Text("Siguiente") }
    }
}

@Composable
private fun ConnectCameraScreen(
    vm: ProvisionViewModel,
    onConnect: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("Conecta con la cámara", style = MaterialTheme.typography.headlineSmall)

        Text(
            "1)  Resetea la cámara: mantén pulsado el botón de reset hasta que avise de que está " +
                "lista (suele decir que ha creado una Wi-Fi de configuración).",
            style = MaterialTheme.typography.bodyMedium
        )
        Text(
            "2)  Pulsa el botón de abajo. Android te preguntará si quieres conectar a la red " +
                "«Care-AP…» de la cámara. Acepta.",
            style = MaterialTheme.typography.bodyMedium
        )
        Text(
            "Tu móvil se conectará a la Wi-Fi de la cámara sólo durante la configuración. Esa red " +
                "no tiene Internet; es normal.",
            style = MaterialTheme.typography.bodySmall
        )

        Spacer(Modifier.height(4.dp))
        Button(onClick = onConnect, modifier = Modifier.fillMaxWidth()) {
            Text("Conectar con la cámara")
        }
        OutlinedButton(
            onClick = { vm.goTo(Screen.HOME_WIFI) },
            modifier = Modifier.fillMaxWidth()
        ) { Text("Volver") }
    }
}

private val STEPS = listOf(
    Step.CONNECT to "Conectar a la Wi-Fi de la cámara",
    Step.DISCOVER to "Buscar la cámara",
    Step.AUTH to "Autenticar",
    Step.SEND_WIFI to "Enviar tu Wi-Fi",
    Step.ACK to "Confirmación de la cámara",
)

@Composable
private fun ProgressScreen(
    state: UiState,
    vm: ProvisionViewModel,
    onRetry: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("Configurando…", style = MaterialTheme.typography.headlineSmall)

        val result = state.result
        val failedStep = (result as? ProvisionResult.Failure)?.step
        val success = result is ProvisionResult.Success && result.resultCode == 0
        val currentIdx = STEPS.indexOfFirst { it.first == state.currentStep }

        Spacer(Modifier.height(4.dp))
        STEPS.forEachIndexed { idx, (step, label) ->
            val status = when {
                success -> StepStatus.DONE
                failedStep != null -> when {
                    idx < STEPS.indexOfFirst { it.first == failedStep } -> StepStatus.DONE
                    step == failedStep -> StepStatus.ERROR
                    else -> StepStatus.PENDING
                }
                else -> when {
                    currentIdx < 0 -> StepStatus.PENDING
                    idx < currentIdx -> StepStatus.DONE
                    idx == currentIdx -> StepStatus.ACTIVE
                    else -> StepStatus.PENDING
                }
            }
            StepRow(label, status)
        }

        Spacer(Modifier.height(8.dp))

        when (result) {
            null -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.width(22.dp).height(22.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(12.dp))
                    Text("Trabajando… no cierres la app.")
                }
            }

            is ProvisionResult.Success -> {
                if (result.resultCode == 0) {
                    ResultCard(
                        ok = true,
                        title = "Datos enviados",
                        body = "La cámara ha recibido tu Wi-Fi y está intentando conectarse.\n\n" +
                            "Compruébalo: si su red «Care-AP…» DESAPARECE en ~30 s, ha entrado " +
                            "(ya puedes cerrar la app). Si «Care-AP…» sigue en el aire tras ~1 min, " +
                            "no pudo entrar: revisa el nombre y la contraseña y pulsa Reintentar."
                    )
                    RetryRow(vm, onRetry)
                } else {
                    ResultCard(
                        ok = false,
                        title = "La cámara respondió con un código distinto de 0",
                        body = "Recibió los datos pero devolvió el código ${result.resultCode}. " +
                            "Revisa el nombre y la contraseña de tu Wi-Fi y reinténtalo."
                    )
                    RetryRow(vm, onRetry)
                }
            }

            is ProvisionResult.Failure -> {
                ResultCard(
                    ok = false,
                    title = failureTitle(result.step),
                    body = result.message
                )
                RetryRow(vm, onRetry)
            }
        }
    }
}

@Composable
private fun RetryRow(vm: ProvisionViewModel, onRetry: () -> Unit) {
    Spacer(Modifier.height(4.dp))
    Button(onClick = onRetry, modifier = Modifier.fillMaxWidth()) { Text("Reintentar") }
    OutlinedButton(
        onClick = { vm.cancel(); vm.goTo(Screen.HOME_WIFI) },
        modifier = Modifier.fillMaxWidth()
    ) { Text("Volver al principio") }
}

private enum class StepStatus { DONE, ACTIVE, ERROR, PENDING }

@Composable
private fun StepRow(label: String, status: StepStatus) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        val (glyph, color) = when (status) {
            StepStatus.DONE -> "✓" to MaterialTheme.colorScheme.primary
            StepStatus.ACTIVE -> "●" to MaterialTheme.colorScheme.primary
            StepStatus.ERROR -> "✕" to MaterialTheme.colorScheme.error
            StepStatus.PENDING -> "○" to MaterialTheme.colorScheme.outline
        }
        Text(glyph, color = color, style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.width(12.dp))
        Text(
            label,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = if (status == StepStatus.ACTIVE) FontWeight.SemiBold else FontWeight.Normal,
            color = if (status == StepStatus.PENDING) MaterialTheme.colorScheme.outline
            else MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun ResultCard(ok: Boolean, title: String, body: String) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (ok) MaterialTheme.colorScheme.primaryContainer
            else MaterialTheme.colorScheme.errorContainer
        )
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(body, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

private fun failureTitle(step: Step): String = when (step) {
    Step.CONNECT -> "No se pudo conectar a la Wi-Fi de la cámara"
    Step.DISCOVER -> "No se encontró la cámara"
    Step.AUTH -> "La cámara no aceptó la sesión"
    Step.SEND_WIFI -> "No se pudo enviar la Wi-Fi"
    Step.ACK -> "No llegó la confirmación"
}
