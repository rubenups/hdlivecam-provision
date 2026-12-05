package com.hdlivecam.provision

import android.app.Application
import android.content.Context
import android.net.wifi.WifiManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class Screen { HOME_WIFI, CONNECT_CAMERA, PROGRESS }

data class UiState(
    val screen: Screen = Screen.HOME_WIFI,
    val ssid: String = "",
    val password: String = "",
    val showPassword: Boolean = false,
    val currentStep: Step? = null,
    val result: ProvisionResult? = null,
    val scanned: List<String> = emptyList(),
)

class ProvisionViewModel(app: Application) : AndroidViewModel(app) {

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    private var connector: WifiConnector? = null
    private var job: Job? = null

    fun setSsid(v: String) = _state.update { it.copy(ssid = v) }
    fun setPassword(v: String) = _state.update { it.copy(password = v) }
    fun togglePassword() = _state.update { it.copy(showPassword = !it.showPassword) }
    fun goTo(screen: Screen) = _state.update { it.copy(screen = screen) }

    /** Conecta a la cámara y le manda la Wi-Fi. Cancela cualquier intento anterior. */
    fun start() {
        cancel()
        _state.update {
            it.copy(screen = Screen.PROGRESS, currentStep = Step.CONNECT, result = null)
        }
        job = viewModelScope.launch {
            val c = WifiConnector(getApplication())
            connector = c
            val res = try {
                val network = c.connect()
                CameraProvisioner(network).provision(
                    state.value.ssid.trim(),
                    state.value.password
                ) { step -> _state.update { it.copy(currentStep = step) } }
            } catch (e: Exception) {
                ProvisionResult.Failure(
                    Step.CONNECT,
                    e.message ?: "No se pudo conectar a la Wi-Fi de la cámara (Care-AP…)."
                )
            } finally {
                c.close()
                if (connector === c) connector = null
            }
            _state.update { it.copy(result = res) }
        }
    }

    /** El usuario denegó el permiso necesario para conectar. */
    fun failPermission() {
        cancel()
        _state.update {
            it.copy(
                screen = Screen.PROGRESS,
                currentStep = Step.CONNECT,
                result = ProvisionResult.Failure(
                    Step.CONNECT,
                    "Hace falta el permiso de «dispositivos Wi-Fi cercanos» para conectar con la cámara."
                )
            )
        }
    }

    fun cancel() {
        job?.cancel()
        job = null
        connector?.close()
        connector = null
    }

    /** Escaneo opcional de redes 2,4 GHz cercanas para rellenar el SSID. */
    fun scan2g() {
        val wifi = getApplication<Application>().applicationContext
            .getSystemService(Context.WIFI_SERVICE) as WifiManager
        try {
            @Suppress("DEPRECATION")
            wifi.startScan()
            @Suppress("DEPRECATION")
            val results = wifi.scanResults
            val list = results
                .filter { it.SSID != null && it.SSID.isNotBlank() && it.frequency in 2400..2500 }
                .map { it.SSID }
                .distinct()
                .sorted()
            _state.update { it.copy(scanned = list) }
        } catch (e: Exception) {
            _state.update { it.copy(scanned = emptyList()) }
        }
    }

    override fun onCleared() {
        cancel()
    }
}
