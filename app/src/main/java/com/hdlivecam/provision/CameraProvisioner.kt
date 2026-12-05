package com.hdlivecam.provision

import android.net.Network
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException

/** Pasos del aprovisionamiento, en orden. */
enum class Step { CONNECT, DISCOVER, AUTH, SEND_WIFI, ACK }

sealed class ProvisionResult {
    /** resultCode 0 = la cámara aceptó el mensaje de Wi-Fi. */
    data class Success(val resultCode: Int) : ProvisionResult()
    data class Failure(val step: Step, val message: String) : ProvisionResult()
}

/**
 * Orquesta el aprovisionamiento contra la cámara en 192.168.66.1. Todo corre en
 * Dispatchers.IO. El beacon UDP se mantiene en marcha durante TODA la sesión (la cámara
 * sólo contesta y mantiene la sesión mientras nos «ve» descubriendo).
 *
 * @param network red de la cámara, para enlazar los sockets a ella además del enlace del
 *                proceso que hace WifiConnector (cinturón y tirantes).
 */
class CameraProvisioner(private val network: Network?) {

    suspend fun provision(
        ssid: String,
        password: String,
        onStep: (Step) -> Unit
    ): ProvisionResult = withContext(Dispatchers.IO) {
        var udp: DatagramSocket? = null
        try {
            udp = DatagramSocket()
            bindSocketQuietly(udp)
            val localPort = udp.localPort
            val beaconBytes = CameraProtocol.buildDiscovery(0x2121, localPort)
            val camAddr = InetAddress.getByName(CameraProtocol.CAM_IP)
            val sock = udp

            coroutineScope {
                // Beacon ~1/s en su propio hilo, durante toda la sesión.
                val beaconJob = launch(Dispatchers.IO) {
                    val pkt = DatagramPacket(
                        beaconBytes, beaconBytes.size, camAddr, CameraProtocol.DISC_PORT
                    )
                    while (isActive) {
                        try {
                            sock.send(pkt)
                        } catch (_: Exception) {
                        }
                        delay(1000)
                    }
                }

                try {
                    // 1) Descubrir
                    onStep(Step.DISCOVER)
                    val announce = discover(sock)
                        ?: return@coroutineScope ProvisionResult.Failure(
                            Step.DISCOVER,
                            "No se encuentra la cámara. ¿Está reseteada y el móvil conectado a su Wi-Fi Care-AP…?"
                        )

                    // 2+3) Slot TCP: auth + poner Wi-Fi. Reintenta una vez si falla la autenticación.
                    var last: ProvisionResult =
                        ProvisionResult.Failure(Step.AUTH, "Sin intentar.")
                    for (attempt in 1..2) {
                        last = handshake(announce, ssid, password, onStep)
                        if (last is ProvisionResult.Success) break
                        val f = last as ProvisionResult.Failure
                        if (f.step != Step.AUTH) break   // sólo reintenta auth/conexión
                        if (attempt == 1) delay(500)
                    }
                    last
                } finally {
                    beaconJob.cancel()
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ProvisionResult.Failure(Step.CONNECT, e.message ?: "Error de red.")
        } finally {
            try {
                udp?.close()
            } catch (_: Exception) {
            }
        }
    }

    /** Escucha announces durante ~5 s. Timeout de recepción corto para no ahogar el beacon. */
    private fun discover(udp: DatagramSocket): CameraProtocol.Announce? {
        udp.soTimeout = 300
        val buf = ByteArray(2048)
        val deadline = System.currentTimeMillis() + 5000
        while (System.currentTimeMillis() < deadline) {
            try {
                val pkt = DatagramPacket(buf, buf.size)
                udp.receive(pkt)
                val a = CameraProtocol.parseAnnounce(pkt.data, pkt.length)
                if (a != null) return a
            } catch (_: SocketTimeoutException) {
                // sigue intentando
            } catch (_: Exception) {
                // sigue intentando
            }
        }
        return null
    }

    private suspend fun handshake(
        announce: CameraProtocol.Announce,
        ssid: String,
        password: String,
        onStep: (Step) -> Unit
    ): ProvisionResult {
        var tcp: Socket? = null
        try {
            tcp = Socket()
            bindSocketQuietly(tcp)
            tcp.tcpNoDelay = true
            tcp.connect(InetSocketAddress(CameraProtocol.CAM_IP, announce.tcpPort), 5000)
            tcp.soTimeout = 1000

            val input = tcp.getInputStream()
            val output = tcp.getOutputStream()
            val parser = FrameParser()
            val rbuf = ByteArray(4096)

            // Espera ~1 s: tiene que llegar un beacon antes del auth.
            delay(1000)

            // 2) Autenticar
            onStep(Step.AUTH)
            output.write(CameraProtocol.buildAuth(announce.did))
            output.flush()

            var authed = false
            var t0 = System.currentTimeMillis()
            while (System.currentTimeMillis() - t0 < 10_000 && !authed) {
                val n = readQuietly(input, rbuf)
                if (n > 0) {
                    parser.append(rbuf, n)
                    for (f in parser.drain()) {
                        if (f.cat == 0 && f.sub == 2) authed = true
                    }
                } else if (n < 0) {
                    break
                }
            }
            if (!authed) {
                return ProvisionResult.Failure(
                    Step.AUTH, "La cámara no aceptó la sesión (autenticación)."
                )
            }

            // 3) Poner Wi-Fi
            onStep(Step.SEND_WIFI)
            val setWifi = try {
                CameraProtocol.buildSetWifi(CameraProtocol.SET_WIFI_REQID, ssid, password)
            } catch (e: IllegalArgumentException) {
                return ProvisionResult.Failure(
                    Step.SEND_WIFI, e.message ?: "SSID o contraseña no válidos."
                )
            }
            output.write(setWifi)
            output.flush()

            // 5) Leer el acuse (cat==4, sub==0x16, resultado en cuerpo[5]).
            onStep(Step.ACK)
            var result: Int? = null
            t0 = System.currentTimeMillis()
            loop@ while (System.currentTimeMillis() - t0 < 8_000) {
                val n = readQuietly(input, rbuf)
                if (n > 0) {
                    parser.append(rbuf, n)
                    for (f in parser.drain()) {
                        if (f.cat == 4 && f.sub == 0x16 && f.body.size >= 6) {
                            result = f.body[5].toInt() and 0xFF
                        }
                    }
                    if (result != null) break@loop
                } else if (n < 0) {
                    break@loop
                }
            }

            return if (result == null) {
                ProvisionResult.Failure(Step.ACK, "No llegó el acuse de recibo (tiempo agotado).")
            } else {
                ProvisionResult.Success(result)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Fallo de conexión/handshake -> se trata como AUTH para que se reintente una vez.
            return ProvisionResult.Failure(
                Step.AUTH, e.message ?: "Error en la conexión con la cámara."
            )
        } finally {
            try {
                tcp?.close()
            } catch (_: Exception) {
            }
        }
    }

    private fun readQuietly(input: java.io.InputStream, rbuf: ByteArray): Int = try {
        input.read(rbuf)
    } catch (_: SocketTimeoutException) {
        0
    }

    /** Enlaza el socket a la red de la cámara. El enlace del proceso ya lo garantiza; esto es extra. */
    private fun bindSocketQuietly(socket: DatagramSocket) {
        try {
            network?.bindSocket(socket)
        } catch (_: Exception) {
        }
    }

    private fun bindSocketQuietly(socket: Socket) {
        try {
            network?.bindSocket(socket)
        } catch (_: Exception) {
        }
    }
}
